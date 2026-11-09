package to.etc.weaveengine.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.board.Board;

/**
 * {@link PlanarMap#copy} and {@link TopoState#copy}: a worker thread changes its own copy (the
 * Python forks its workers, each with a copy-on-write snapshot), and the original does not see it.
 */
class CopyTest {
  /** The map and the state as text: everything a site or a wire changes. */
  private static String all(PlanarMap pmap, TopoState state) {
    StringBuilder sb = new StringBuilder(SitesTest.fingerprint(pmap));
    sb.append(pmap.numVertices).append(pmap.numEdges).append(pmap.numTriangles).append(pmap.siteLog.size())
        .append(pmap.freeSlots.size()).append(pmap.padCentre.keySet()).append(pmap.siteOfVertex.keySet())
        .append(pmap.freeSpace.obsGeom().keySet()).append(pmap.changes);
    for (var e : pmap.padCentre.entrySet()) {
      sb.append(e.getValue()[0]).append(',').append(e.getValue()[1]);
    }
    for (var row : state.gateOrder) {
      sb.append(row);
    }
    for (int c : state.corner) {
      sb.append(c);
    }
    for (double c : state.cap) {
      sb.append(c).append(',');
    }
    for (double c : state.load) {
      sb.append(c).append(',');
    }
    sb.append(state.wirePath).append(state.net).append(state.byNet).append(state.epoch);
    return sb.toString();
  }

  @Test
  void aCopyChangesAloneAndTheOriginalStaysAsItWas() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap pmap = SitesTest.gridMap(board);
    TopoState state = SitesTest.busyState(pmap, SitesTest.PAIRS);
    // A site there already, awake, with a wire to it: the copy must have its own.
    int t0 = SitesTest.roomyTriangles(pmap, 1, 3).get(0);
    Site site0 = Sites.create(pmap, state, t0, Sites.incentre(pmap, t0));
    Sites.setNet(pmap, state, site0, 4, Sites.keepOff(board.rules, -1));
    state.insert(50, toSite(pmap, state, site0).steps, 1.0, 4);
    Sites.journal(state);
    Search.route(pmap, state, 0, 1, Search.options().net(4)); // caches attached to the original
    String before = all(pmap, state);

    PlanarMap mc = pmap.copy();
    TopoState sc = state.copy(mc);
    assertSame(mc, sc.map);
    assertEquals(before, all(mc, sc));
    assertTrue(mc.attached.isEmpty());
    Site twin = mc.sites.get(site0.pad);
    assertNotSame(site0, twin);
    for (int v : twin.verts) {
      assertSame(twin, mc.siteOfVertex.get(v));
    }
    assertNotSame(pmap.freeSpace.obsGeom(), mc.freeSpace.obsGeom());

    // Change the copy: new sites (with flips, and the old site's spokes changing), wires, a move, a delete.
    List<Site> made = new ArrayList<>();
    for (int t : SitesTest.roomyTriangles(mc, 4, 8)) {
      if (Sites.room(mc, t, Sites.incentre(mc, t)) > 0.3) {
        made.add(Sites.create(mc, sc, t, Sites.incentre(mc, t)));
      }
    }
    assertTrue(made.size() >= 2);
    Search.Route r = Search.route(mc, sc, 7, 28, Search.options().hardCap(true));
    assertNotNull(r);
    sc.insert(99, r.steps);
    sc.insert(100, toSite(mc, sc, twin).steps, 1.0, 4);
    Sites.move(mc, sc, twin, new double[] {twin.centre[0] + 0.01, twin.centre[1]});
    Sites.delete(mc, sc, made.get(0));
    sc.remove(1);
    assertEquals(List.of(), sc.invariantErrors());
    assertEquals(List.of(), SitesTest.mapErrors(mc));
    assertNotEquals(before, all(mc, sc));

    // The original is as it was, and still works.
    assertEquals(before, all(pmap, state));
    assertEquals(List.of(), state.invariantErrors());
    assertEquals(List.of(), SitesTest.mapErrors(pmap));
    assertNotNull(Search.route(pmap, state, 7, 28, Search.options().hardCap(true)));
    // Undoing the copy's journal on the copy touches only the copy.
    Sites.undo(mc, sc, 0, 0);
    assertEquals(before, all(pmap, state));
  }

  /** A route of the site's net from some pad to the site. */
  private static Search.Route toSite(PlanarMap pmap, TopoState state, Site site) {
    for (int p : SearchTest.pads(pmap)) {
      if (!pmap.sites.containsKey(p)) {
        Search.Route r = Search.route(pmap, state, p, site.pad, Search.options().net(site.net));
        if (r != null) {
          return r;
        }
      }
    }
    throw new AssertionError("no way to the site");
  }

  /** Searches on copies in threads give what the same searches give one after another. */
  @Test
  void searchesInThreadsOnCopies() throws Exception {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap pmap = SitesTest.gridMap(board);
    TopoState state = SitesTest.busyState(pmap, SitesTest.PAIRS);
    int[][] pairs = {{7, 28}, {3, 32}, {10, 25}, {14, 21}, {9, 26}, {4, 31}, {11, 24}, {13, 22}};
    List<String> serial = new ArrayList<>();
    for (int[] p : pairs) {
      PlanarMap mc = pmap.copy();
      serial.add(work(mc, state.copy(mc), p));
    }
    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      List<Future<String>> parallel = new ArrayList<>();
      for (int[] p : pairs) {
        PlanarMap mc = pmap.copy();
        TopoState sc = state.copy(mc);
        parallel.add(pool.submit(() -> work(mc, sc, p)));
      }
      for (int i = 0; i < pairs.length; i++) {
        assertEquals(serial.get(i), parallel.get(i).get());
      }
    } finally {
      pool.shutdown();
    }
  }

  /** A worker's lot: a site, then routes to it and past it. */
  private static String work(PlanarMap pmap, TopoState state, int[] pair) {
    StringBuilder sb = new StringBuilder();
    int t = SitesTest.roomyTriangles(pmap, 1, pair[0]).get(0);
    Site site = Sites.create(pmap, state, t, Sites.incentre(pmap, t));
    for (int k = 0; k < 20; k++) {
      Search.Route r = Search.route(pmap, state, pair[0], k % 2 == 0 ? pair[1] : site.pad, Search.options().hardCap(true));
      sb.append(r == null ? "none" : r.cost + " " + r.steps).append('\n');
      if (r != null && k % 5 == 0) {
        state.insert(1000 + k, r.steps);
      }
    }
    return sb.toString();
  }
}
