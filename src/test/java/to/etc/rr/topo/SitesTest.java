package to.etc.rr.topo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.TestBoards;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.plan.Paths;
import to.etc.rr.realize.Drc;
import to.etc.rr.realize.Relax;
import to.etc.rr.realize.Terminals;
import to.etc.rr.util.IntList;
import to.etc.rr.util.Num;
import to.etc.rr.util.Rng;

/**
 * Via sites created inside the map (design section 12.2; milestone M13).
 *
 * <p>The maps are Tinfour's triangulations of the test boards. Which site can be deleted, and how
 * many flips a site takes, depend on the map's detail, so {@link #deletingEverySiteGivesTheMapBack}
 * allows a deletion to be refused (a wire would cross a new edge twice) and checks that the rest
 * give the map back and leave the state sound. {@link #randomOperationsKeepTheInvariants} ends
 * with the crossing oracle of the realised geometry (design 17.1).
 */
class SitesTest {
  /** Checks the map's tables against each other after it has been changed. */
  static List<String> mapErrors(PlanarMap pmap) {
    List<String> errors = new ArrayList<>();
    pmap.catchUp();
    Set<Integer> idleEdges = new HashSet<>();
    Set<Integer> idleTris = new HashSet<>();
    for (Sites.Slot s : Sites.freeSlots(pmap)) {
      for (int e : s.edges()) {
        idleEdges.add(e);
      }
      for (int t : s.tris()) {
        idleTris.add(t);
      }
    }
    for (int t = 0; t < pmap.numTriangles; t++) {
      if (idleTris.contains(t)) {
        continue;
      }
      int a = pmap.triV[3 * t];
      int b = pmap.triV[3 * t + 1];
      int c = pmap.triV[3 * t + 2];
      if ((pmap.vx[b] - pmap.vx[a]) * (pmap.vy[c] - pmap.vy[a]) - (pmap.vy[b] - pmap.vy[a]) * (pmap.vx[c] - pmap.vx[a]) <= 0) {
        errors.add("triangle " + t + " is not counter-clockwise");
      }
      for (int k = 0; k < 3; k++) {
        int e = pmap.triE[3 * t + k];
        int n = pmap.triN[3 * t + k];
        Set<Integer> ends = Set.of(pmap.edgeV[2 * e], pmap.edgeV[2 * e + 1]);
        if (!ends.equals(new HashSet<>(List.of(pmap.triV[3 * t + (k + 1) % 3], pmap.triV[3 * t + (k + 2) % 3])))) {
          errors.add("triangle " + t + ": edge " + e + " is not opposite its vertex " + k);
        }
        boolean tIn = pmap.edgeT[2 * e] == t || pmap.edgeT[2 * e + 1] == t;
        boolean nIn = pmap.edgeT[2 * e] == n || pmap.edgeT[2 * e + 1] == n;
        if (!tIn || !nIn || (n >= 0 && pmap.triN[3 * n] != t && pmap.triN[3 * n + 1] != t && pmap.triN[3 * n + 2] != t)) {
          errors.add("triangle " + t + ": edge " + e + " and neighbour " + n + " disagree");
        }
      }
    }
    for (int e = 0; e < pmap.numEdges; e++) {
      if (idleEdges.contains(e)) {
        if (pmap.edgeKind[e] == PlanarMap.GATE || pmap.trN[2 * e] > 0 || pmap.trN[2 * e + 1] > 0) {
          errors.add("edge " + e + " of an unused slot can be crossed");
        }
        continue;
      }
      int u = pmap.edgeV[2 * e];
      int v = pmap.edgeV[2 * e + 1];
      if (Math.abs(pmap.edgeLen[e] - Math.hypot(pmap.vx[v] - pmap.vx[u], pmap.vy[v] - pmap.vy[u])) > 1e-9 || u >= v) {
        errors.add("edge " + e + ": stale length or endpoints out of order");
      }
      if ((pmap.edgeT[2 * e + 1] < 0) == (pmap.edgeKind[e] == PlanarMap.GATE)) {
        errors.add("edge " + e + ": a gate has two triangles, anything else one");
      }
    }
    PlanarMap fresh = pmap.copy();
    for (int h = 0; h < 2 * fresh.numEdges; h++) {
      fresh.transitions(h);
    }
    for (int h = 0; h < 2 * pmap.numEdges; h++) {
      boolean same = fresh.trN[h] == pmap.trN[h];
      for (int j = 0; same && j < pmap.trN[h]; j++) {
        for (int f = 0; f < PlanarMap.TR; f++) {
          same &= fresh.tr[(2 * h + j) * PlanarMap.TR + f] == pmap.tr[(2 * h + j) * PlanarMap.TR + f];
        }
        same &= fresh.trLen[2 * h + j] == pmap.trLen[2 * h + j];
      }
      if (!same) {
        errors.add("stale transitions");
        break;
      }
    }
    return errors;
  }

  /**
   * Everything in the map a site changes, in a form that can be compared. Slots that hold no site
   * are left out (the tables never shrink).
   */
  static String fingerprint(PlanarMap pmap) {
    pmap.catchUp();
    Set<Integer> idleEdges = new HashSet<>();
    Set<Integer> idleTris = new HashSet<>();
    for (Sites.Slot s : Sites.freeSlots(pmap)) {
      for (int e : s.edges()) {
        idleEdges.add(e);
      }
      for (int t : s.tris()) {
        idleTris.add(t);
      }
    }
    StringBuilder sb = new StringBuilder();
    for (int t = 0; t < pmap.numTriangles; t++) {
      if (!idleTris.contains(t)) {
        sb.append(t).append(Arrays.toString(Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3)))
            .append(Arrays.toString(Arrays.copyOfRange(pmap.triE, 3 * t, 3 * t + 3)))
            .append(Arrays.toString(Arrays.copyOfRange(pmap.triN, 3 * t, 3 * t + 3))).append(';');
      }
    }
    for (int e = 0; e < pmap.numEdges; e++) {
      if (!idleEdges.contains(e)) {
        sb.append(e).append(':').append(pmap.edgeV[2 * e]).append(',').append(pmap.edgeV[2 * e + 1])
            .append(',').append(pmap.edgeT[2 * e]).append(',').append(pmap.edgeT[2 * e + 1]).append(',')
            .append(pmap.edgeKind[e]).append(',').append(Num.round(pmap.edgeLen[e], 9));
        for (int h = 2 * e; h <= 2 * e + 1; h++) {
          sb.append('|');
          for (int j = 0; j < pmap.trN[h]; j++) {
            sb.append(Arrays.toString(Arrays.copyOfRange(pmap.tr, (2 * h + j) * PlanarMap.TR, (2 * h + j + 1) * PlanarMap.TR)))
                .append(pmap.trLen[2 * h + j]);
          }
        }
        sb.append(';');
      }
    }
    sb.append(new TreeSet<>(pmap.padEdges.keySet())).append(new TreeSet<>(pmap.sites.keySet()));
    Map<Integer, List<Integer>> spokes = new TreeMap<>();
    for (var e : pmap.sites.entrySet()) {
      List<Integer> s = new ArrayList<>(e.getValue().spokes);
      s.sort(null);
      spokes.put(e.getKey(), s);
    }
    return sb.append(spokes).toString();
  }

  /** The 6 by 6 grid board with seed 3, and its map. */
  static PlanarMap gridMap() {
    return gridMap(TestBoards.gridBoard(6, 10.0, 3, 1.0));
  }

  static PlanarMap gridMap(Board board) {
    return PlanarMap.build(board, 0);
  }

  /** The map of a grid board. */
  static PlanarMap grid(Board board) {
    return PlanarMap.build(board, 0);
  }

  static TopoState busyState(PlanarMap pmap, int[][] pairs) {
    TopoState state = new TopoState(pmap);
    for (int wire = 1; wire <= pairs.length; wire++) {
      Search.Route r = Search.route(pmap, state, pairs[wire - 1][0], pairs[wire - 1][1], Search.options().hardCap(true));
      if (r != null) {
        state.insert(wire, r.steps);
      }
    }
    return state;
  }

  static final int[][] PAIRS = {{0, 35}, {5, 30}, {2, 33}, {12, 17}, {6, 29}, {1, 34}, {18, 23}, {8, 27}};

  static List<Integer> roomyTriangles(PlanarMap pmap, int count, long seed) {
    Rng rng = new Rng(seed);
    List<Integer> order = new ArrayList<>();
    for (int t = 0; t < pmap.numTriangles; t++) {
      order.add(t);
    }
    rng.shuffle(order);
    List<Integer> out = new ArrayList<>();
    for (int t : order) {
      if (out.size() < count && Sites.room(pmap, t, Sites.incentre(pmap, t)) > 0.3) {
        out.add(t);
      }
    }
    return out;
  }

  private static Set<Integer> idleTris(PlanarMap pmap) {
    Set<Integer> out = new HashSet<>();
    for (Sites.Slot s : Sites.freeSlots(pmap)) {
      for (int t : s.tris()) {
        out.add(t);
      }
    }
    return out;
  }

  private static double cornerSum(TopoState state, int t) {
    return state.corner[3 * t] + state.corner[3 * t + 1] + state.corner[3 * t + 2];
  }

  private static List<Integer> gatesOf(List<Step> steps) {
    List<Integer> out = new ArrayList<>();
    for (Step s : steps) {
      out.add(s.edge());
    }
    return out;
  }

  @Test
  void siteCarriesTheWiresOfItsTriangle() {
    PlanarMap pmap = grid(TestBoards.gridBoard());
    TopoState state = new TopoState(pmap);
    int[][] pairs = {{0, 24}, {4, 20}, {2, 22}, {10, 14}};
    for (int wire = 1; wire <= pairs.length; wire++) {
      state.insert(wire, Search.route(pmap, state, pairs[wire - 1][0], pairs[wire - 1][1]).steps);
    }
    Map<Integer, List<Integer>> before = new LinkedHashMap<>();
    for (var e : state.wirePath.entrySet()) {
      before.put(e.getKey(), gatesOf(e.getValue()));
    }
    int oldEdges = pmap.numEdges;
    int busiest = 0; // the busiest triangle
    for (int t = 1; t < pmap.numTriangles; t++) {
      if (cornerSum(state, t) > cornerSum(state, busiest)) {
        busiest = t;
      }
    }
    Site site = Sites.create(pmap, state, busiest, Sites.incentre(pmap, busiest), 99);
    assertEquals(List.of(), state.invariantErrors());
    assertEquals(List.of(), mapErrors(pmap));
    assertTrue(!site.active() && pmap.padNet.get(99) == -1 && pmap.padEdges.get(99).size() == 3);
    assertTrue(site.spokes.size() >= 6 && pmap.numEdges == oldEdges + 9);
    // Every wire still crosses the gates it crossed, in the same order, apart from gates that were
    // turned round the site; and it now crosses spokes.
    Set<Integer> turned = new HashSet<>();
    for (int e : site.spokes) {
      if (e < oldEdges) {
        turned.add(e);
      }
    }
    for (var e : before.entrySet()) {
      List<Integer> now = new ArrayList<>(gatesOf(state.wirePath.get(e.getKey())));
      now.removeIf(g -> g >= oldEdges || turned.contains(g));
      List<Integer> was = new ArrayList<>(e.getValue());
      was.removeIf(turned::contains);
      assertEquals(was, now);
    }
    assertTrue(site.spokes.stream().anyMatch(e -> !state.gateOrder.get(e).isEmpty()));
    // The hole's edges are terminal edges of the site's own pad id, so they are walls to every
    // search that is not asked for that pad; asked for it, the search gets there.
    for (int e : site.hole) {
      assertTrue(pmap.edgeOwner[e] == 99 && pmap.edgeKind[e] == PlanarMap.TERMINAL);
    }
    assertNotNull(Search.route(pmap, state, 0, 99));
    int sliver = site.tris[3];
    assertThrows(IllegalArgumentException.class, // a sliver beside the hole has no room
        () -> Sites.create(pmap, state, sliver, new double[] {pmap.triCen[2 * sliver], pmap.triCen[2 * sliver + 1]}));
  }

  /**
   * The steps {@link Sites#leave} gives go by the triangles the site was made with. A second site
   * made in one of them splits it, and those steps no longer fit the map: the commit of a plan with
   * two new vias close together must see that (it found one on omnibone-mainboard).
   */
  @Test
  void leavingASiteGoesByTheTrianglesItWasMadeWith() {
    PlanarMap pmap = gridMap();
    TopoState state = new TopoState(pmap);
    int t = roomiest(pmap);
    Site a = Sites.create(pmap, state, t, Sites.incentre(pmap, t), 98, Sites.SITE_RADIUS, false);
    for (int k = 0; k < 3; k++) {
      Step first = new Step(a.outerEdges[k], -1, -1, 0);
      assertEquals(null, state.pathWrong(Sites.leave(pmap, state, a, first)), "fresh site, edge " + k);
    }
    int big = a.tris[0];
    for (int i = 1; i < 3; i++) {
      if (Sites.room(pmap, a.tris[i], Sites.incentre(pmap, a.tris[i])) > Sites.room(pmap, big, Sites.incentre(pmap, big))) {
        big = a.tris[i];
      }
    }
    Sites.create(pmap, state, big, Sites.incentre(pmap, big), 99, Sites.SITE_RADIUS, false);
    int misfits = 0;
    for (int k = 0; k < 3; k++) {
      Step first = new Step(a.outerEdges[k], -1, -1, 0);
      if (state.pathWrong(Sites.leave(pmap, state, a, first)) != null) {
        misfits++;
      }
    }
    assertTrue(misfits > 0, "a site made in one of its triangles leaves leave()'s steps stale");
  }

  private static int roomiest(PlanarMap pmap) {
    int best = 0;
    for (int t = 1; t < pmap.numTriangles; t++) {
      if (Sites.room(pmap, t, Sites.incentre(pmap, t)) > Sites.room(pmap, best, Sites.incentre(pmap, best))) {
        best = t;
      }
    }
    return best;
  }

  @Test
  void wakingASiteTakesItsKeepOffFromTheSpokes() {
    Board board = TestBoards.gridBoard();
    PlanarMap pmap = grid(board);
    TopoState state = new TopoState(pmap);
    int t = roomiest(pmap);
    Site site = Sites.create(pmap, state, t, Sites.incentre(pmap, t));
    List<Double> asleep = new ArrayList<>();
    for (int e : site.spokes) {
      asleep.add(state.cap[e]);
    }
    double keep = Sites.keepOff(board.rules, -1);
    Sites.setNet(pmap, state, site, 3, keep);
    assertTrue(site.active() && pmap.padNet.get(site.pad) == 3);
    // Asleep it already keeps half a pitch (wires pass it on both sides); awake, the via's keep-off
    // (less, with Rules.atRule, what of it a gate's capacity does not count: Sites.atRule).
    for (int i = 0; i < site.spokes.size(); i++) {
      assertEquals(
          0.0,
          asleep.get(i) - state.cap[site.spokes.get(i)] - (keep - Sites.atRule(pmap) - Sites.asleepKeep(pmap)) / pmap.pitch,
          // (with atRule a gate's width counts the margin while the site at its end sleeps, the
          // rule once it is awake: PlanarMap.atRule)
          2.0 * board.rules.mapShift() / pmap.pitch + 1e-9);
    }
    assertTrue(Sites.fits(pmap, state, site, keep) && !Sites.fits(pmap, state, site, 1e3));
    Search.Route r = Search.route(pmap, state, 0, site.pad);
    state.insert(1, r.steps);
    assertThrows(IllegalArgumentException.class, () -> Sites.setNet(pmap, state, site, -1)); // a via with a trace on it stays
    state.remove(1);
    Sites.setNet(pmap, state, site, -1);
    List<Double> now = new ArrayList<>();
    for (int e : site.spokes) {
      now.add(state.cap[e]);
    }
    assertEquals(asleep, now);
    assertEquals(List.of(), Sites.viaPads(pmap, board.rules));
  }

  /**
   * The via keeps its room clear for foreign traces; a trace of its own net that lies against it
   * is the via's copper (design section 11).
   */
  @Test
  void aTraceAgainstAViaOfItsNetTakesNoRoomThere() {
    Board board = TestBoards.gridBoard();
    PlanarMap pmap = grid(board);
    TopoState state = new TopoState(pmap);
    int t = roomiest(pmap);
    Site site = Sites.create(pmap, state, t, Sites.incentre(pmap, t));
    Sites.setNet(pmap, state, site, 3, Sites.keepOff(board.rules, -1));
    Search.Route r = Search.route(pmap, state, 0, site.pad, Search.options().net(3));
    state.insert(1, r.steps, 1.0, 3);
    List<Integer> spokes = new ArrayList<>();
    for (int e : r.gates()) {
      if (site.spokes.contains(e)) {
        spokes.add(e);
      }
    }
    assertFalse(spokes.isEmpty());
    for (int e : spokes) {
      assertEquals(0.0, state.load[e]);
    }
    int[] g = r.gates();
    for (int i = 1; i < g.length - 1; i++) {
      if (!site.spokes.contains(g[i])) {
        assertEquals(1.0, state.load[g[i]]); // everywhere else it counts
      }
    }
    // The place against the via is one beside the net's copper, for the next wire of the net.
    Map<Integer, Long> beside = state.beside(3);
    for (int e : site.spokes) {
      assertTrue(beside.getOrDefault(e, 0L) != 0);
    }
    // A second trace of the net comes to the via as well. Were they of another net, they would count.
    state.insert(2, Search.route(pmap, state, 1, site.pad, Search.options().net(3)).steps, 1.0, 3);
    List<Integer> mine = new ArrayList<>();
    for (int e : site.spokes) {
      if (!state.gateOrder.get(e).isEmpty()) {
        mine.add(e);
      }
    }
    for (int e : mine) {
      assertTrue(state.load[e] == 0.0 && state.tally(e) == 0.0);
    }
    state.net.put(1, 5);
    state.net.put(2, 5);
    for (int e : mine) {
      assertEquals(1.0, state.tally(e));
    }
    state.net.put(1, 3);
    state.net.put(2, 3);
    state.remove(2);
    state.remove(1);
    Sites.setNet(pmap, state, site, -1);
    for (int e : site.spokes) {
      assertEquals(0.0, state.load[e]);
    }
    assertTrue(state.checkInvariants());
  }

  /**
   * M13 acceptance: 10,000 random inserts, removes, new sites, and sites woken and put to sleep;
   * the invariant of 7.2 after every one, the map's own tables checked regularly, and no crossing
   * in the realised geometry at the end.
   */
  @Test
  void randomOperationsKeepTheInvariants() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap pmap = gridMap(board);
    int firstEdges = pmap.numEdges;
    TopoState state = new TopoState(pmap);
    Rng rng = new Rng(11);
    double keep = Sites.keepOff(board.rules, -1);
    List<Integer> pads = SearchTest.pads(pmap);
    Map<Integer, int[]> live = new LinkedHashMap<>();
    List<Site> made = new ArrayList<>();
    List<Site> kept = new ArrayList<>();
    int wire = 0;
    int ops = 0;
    int flips = 0;
    int carried = 0;
    Map<String, Integer> count = new LinkedHashMap<>();
    for (String k :
        new String[] {
          "insert",
          "remove",
          "site",
          "wake",
          "sleep",
          "delete",
          "delete refused",
          "site refused",
          "move",
          "move refused"
        }) {
      count.put(k, 0);
    }
    int peakEdges = 0;
    while (ops < 10_000) {
      double roll = rng.random();
      if (roll < 0.40 || live.isEmpty()) {
        List<Integer> ends = new ArrayList<>(pads);
        for (Site s : made) {
          if (s.active()) {
            ends.add(s.pad);
          }
        }
        List<Integer> ab = rng.sample(ends, 2);
        int a = ab.get(0);
        int b = ab.get(1);
        // A trace that ends on a via is of the via's net: against the via it takes no room
        // (TopoState.tally).
        Set<Integer> nets = new HashSet<>();
        for (int x : ab) {
          if (pmap.sites.containsKey(x)) {
            nets.add(pmap.padNet.get(x));
          }
        }
        if (nets.size() > 1) {
          continue;
        }
        int net = nets.isEmpty() ? -1 : nets.iterator().next();
        Search.Route r = Search.route(pmap, state, a, b, Search.options().hardCap(true).net(net));
        if (r == null) {
          continue;
        }
        wire++;
        state.insert(wire, r.steps, 1.0, net);
        live.put(wire, new int[] {a, b});
        count.merge("insert", 1, Integer::sum);
      } else if (roll < 0.78) {
        state.remove(rng.choice(new ArrayList<>(new TreeSet<>(live.keySet()))));
        live.keySet().removeIf(w -> !state.wirePath.containsKey(w));
        count.merge("remove", 1, Integer::sum);
      } else if (roll < 0.80 && !made.isEmpty()) {
        // Delete a sleeping site, whichever and whenever it was made (M14b).
        List<Site> asleep = new ArrayList<>();
        for (Site s : made) {
          if (!s.active()) {
            asleep.add(s);
          }
        }
        if (asleep.isEmpty()) {
          continue;
        }
        Site site = rng.choice(asleep);
        String fp = count.get("delete refused") < 3 ? fingerprint(pmap) : null;
        Map<Integer, List<Step>> paths = fp != null ? state.snapshot().paths() : null;
        if (Sites.delete(pmap, state, site)) {
          made.remove(site);
          assertTrue(!pmap.sites.containsKey(site.pad) && !pmap.padEdges.containsKey(site.pad));
          count.merge("delete", 1, Integer::sum);
        } else {
          count.merge("delete refused", 1, Integer::sum);
          if (fp != null) { // a refusal changes nothing
            assertEquals(fp, fingerprint(pmap));
            assertEquals(paths, state.snapshot().paths());
          }
        }
      } else if (roll < 0.84 && !made.isEmpty()) {
        // Move a site a little, awake or asleep, with whatever wires pass it (13.3).
        Site site = rng.choice(made);
        double reach = Double.POSITIVE_INFINITY;
        for (int e : site.spokes) {
          reach = Math.min(reach, pmap.edgeLen[e]);
        }
        double angle = rng.random() * 2 * Math.PI;
        double step = reach * rng.choice(List.of(0.02, 0.1, 0.3, 0.8));
        double[] point = {site.centre[0] + step * Math.cos(angle), site.centre[1] + step * Math.sin(angle)};
        boolean check = count.get("move refused") < 40;
        String fp = check ? fingerprint(pmap) : null;
        Map<Integer, List<Step>> paths = check ? state.snapshot().paths() : null;
        double[] caps = check ? state.cap.clone() : null;
        double[] centre = site.centre;
        List<int[]> orders = new ArrayList<>();
        for (IntList row : state.gateOrder) {
          orders.add(row.toArray());
        }
        if (Sites.move(pmap, state, site, point)) {
          assertArrayEquals(point, site.centre);
          assertArrayEquals(point, pmap.padCentre.get(site.pad));
          for (int e : site.spokes) {
            assertTrue(state.load[e] <= state.cap[e] + 1e-9);
          }
          count.merge("move", 1, Integer::sum);
        } else {
          count.merge("move refused", 1, Integer::sum);
          if (check) { // a refusal changes nothing
            assertEquals(fp, fingerprint(pmap));
            assertEquals(paths, state.snapshot().paths());
            assertArrayEquals(centre, site.centre);
            assertArrayEquals(caps, state.cap);
          }
        }
        for (int e = 0; e < orders.size(); e++) { // no wire's place on any gate changes
          assertArrayEquals(orders.get(e), state.gateOrder.get(e).toArray());
        }
      } else if (roll < 0.88 && made.size() < 60) {
        int t = rng.randrange(pmap.numTriangles);
        int va = pmap.triV[3 * t];
        int vb = pmap.triV[3 * t + 1];
        int vc = pmap.triV[3 * t + 2];
        double r1 = rng.random();
        double r2 = rng.random();
        double u = Math.min(r1, r2);
        double v = Math.max(r1, r2);
        double[] point = {
          u * pmap.vx[va] + (v - u) * pmap.vx[vb] + (1 - v) * pmap.vx[vc],
          u * pmap.vy[va] + (v - u) * pmap.vy[vb] + (1 - v) * pmap.vy[vc]
        };
        int edges = pmap.numEdges;
        Site site;
        try {
          site = Sites.create(pmap, state, t, point);
        } catch (IllegalArgumentException ex) {
          continue;
        }
        // A sleeping site keeps half a pitch on each spoke: put within a pitch of another one with
        // a wire between them, it leaves that wire no room. The router refuses such a plan (the
        // commit's check); so does the test, by taking the site away again. Where it cannot be
        // taken away (a wire would cross a new edge twice, or one would take 15 wires) it stays,
        // asleep, as in the router (Context: "if it cannot be, it stays, asleep").
        boolean shut = false;
        for (int e : site.spokes) {
          shut |= state.load[e] > state.cap[e] + 1e-9;
        }
        if (shut) {
          if (Sites.delete(pmap, state, site)) {
            count.merge("site refused", 1, Integer::sum);
          } else {
            kept.add(site);
            count.merge("site kept asleep, refused", 1, Integer::sum);
          }
          continue;
        }
        made.add(site);
        flips += site.spokes.size() - 6;
        for (int e : site.spokes) {
          carried += state.gateOrder.get(e).size();
        }
        assertTrue(pmap.numEdges == edges || pmap.numEdges == edges + 9); // a freed slot is used again before the tables grow
        peakEdges = Math.max(peakEdges, pmap.numEdges);
        count.merge("site", 1, Integer::sum);
      } else if (!made.isEmpty()) {
        Site site = rng.choice(made);
        Set<Integer> used = new HashSet<>();
        for (int[] ends : live.values()) {
          used.add(ends[0]);
          used.add(ends[1]);
        }
        if (site.active() && !used.contains(site.pad)) {
          Sites.setNet(pmap, state, site, -1);
          count.merge("sleep", 1, Integer::sum);
        } else if (!site.active() && Sites.fits(pmap, state, site, keep)) {
          Sites.setNet(pmap, state, site, 1000 + site.pad, keep);
          count.merge("wake", 1, Integer::sum);
        } else {
          continue;
        }
      } else {
        continue;
      }
      ops++;
      assertEquals(List.of(), state.invariantErrors(), "after " + ops + " operations");
      // (a site kept asleep leaves its own spokes over-full, as in the router, which negotiates them)
      Set<Integer> excused = new HashSet<>();
      for (Site k : kept) {
        if (pmap.sites.get(k.pad) == k) {
          excused.addAll(k.spokes);
        }
      }
      List<Integer> over = new ArrayList<>(state.overflowedGates());
      over.removeAll(excused);
      assertEquals(List.of(), over, "after " + ops + " operations");
      if (ops % 250 == 0) {
        assertEquals(List.of(), mapErrors(pmap), "after " + ops + " operations");
      }
    }
    assertEquals(List.of(), mapErrors(pmap));
    assertEquals(List.of(), state.overflowedGates());
    for (Site site : made) { // every gate at a hole vertex is listed as a spoke of its site, and nothing else is
      Set<Integer> atHole = new HashSet<>();
      for (int e = 0; e < pmap.numEdges; e++) {
        if (pmap.edgeKind[e] == PlanarMap.GATE && (site.hasVertex(pmap.edgeV[2 * e]) || site.hasVertex(pmap.edgeV[2 * e + 1]))) {
          atHole.add(e);
        }
      }
      assertEquals(atHole, new HashSet<>(site.spokes));
      assertEquals(atHole.size(), site.spokes.size());
    }
    int least = Integer.MAX_VALUE;
    for (var e : count.entrySet()) {
      if (!e.getKey().endsWith("refused")) {
        least = Math.min(least, e.getValue());
      }
    }
    assertTrue(least > 50 && flips > 100 && carried > 50, count + " " + flips + " " + carried);
    assertTrue(count.get("move refused") > 20, count.toString());
    assertTrue(count.get("delete refused") <= count.get("delete") / 20, count.toString());
    assertTrue(pmap.numEdges == peakEdges && peakEdges <= firstEdges + 9 * 62); // slots are reused: no growth without end
    System.out.println("random operations: " + count + " flips at creation " + flips);
    // Independent crossing oracle (17.1) on a well-filled board.
    List<Integer> ends = new ArrayList<>(pads);
    for (Site s : made) {
      if (s.active()) {
        ends.add(s.pad);
      }
    }
    for (int k = 0; k < 400; k++) {
      if (state.wirePath.size() >= 30) {
        break;
      }
      List<Integer> ab = rng.sample(ends, 2);
      Search.Route r =
          Search.route(pmap, state, ab.get(0), ab.get(1), Search.options().hardCap(true));
      if (r != null) {
        wire++;
        state.insert(wire, r.steps);
      }
    }
    assertEquals(List.of(), state.invariantErrors());
    Board withVias = board.shallowCopy();
    withVias.pads = new ArrayList<>(board.pads);
    withVias.pads.addAll(Sites.viaPads(pmap, board.rules));
    Relax.Realized realized = Relax.realize(state, withVias);
    // Wires ending on one pad are one net on a real board, free to merge on
    // the way in. Here their nets are arbitrary, so such a pair is no witness.
    Map<Integer, Set<Integer>> padOf = new HashMap<>();
    for (var e : state.wirePath.entrySet()) {
      List<Step> path = e.getValue();
      padOf.put(
          e.getKey(),
          Set.of(
              pmap.edgeOwner[path.get(0).edge()],
              pmap.edgeOwner[path.get(path.size() - 1).edge()]));
    }
    List<Drc.Violation> crossed = new ArrayList<>();
    for (Drc.Violation v : realized.violations()) {
      if (v.kind.equals("crossing")) {
        Set<Integer> both = new HashSet<>(padOf.get(v.wires[0]));
        both.retainAll(padOf.get(v.wires[1]));
        if (both.isEmpty()) {
          crossed.add(v);
        }
      }
    }
    assertTrue(realized.polylines().size() >= 20 && crossed.isEmpty(), crossed.toString());
  }

  /** What {@link #twoLayerCase} gives: the board, the maps and the states of its two layers. */
  record TwoLayers(Board board, List<PlanarMap> maps, List<TopoState> states) {}

  /**
   * A net that must change layers at {@code viaAt}, and on each layer {@code wraps} foreign traces
   * whose straight path the via's own trace cuts, so they have to go round the via.
   */
  static TwoLayers twoLayerCase(double[] viaAt, int wraps) {
    Board board = Board.rectangle(40.0, 30.0, new Rules(), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 5, 15, 1.5, 1.5, 1, 0.0, "", Set.of(0)));
    board.pads.add(Pad.rect(1, 35, 15, 1.5, 1.5, 1, 0.0, "", Set.of(1)));
    int padId = 2;
    List<int[]> plan = new ArrayList<>();
    for (int i = 0; i < wraps; i++) {
      double[][] at = {{0, 19.0 - 1.5 * i}, {1, 21.0 + 1.5 * i}};
      for (double[] lx : at) {
        board.pads.add(Pad.circle(padId, lx[1], 4, 0.6, padId));
        board.pads.add(Pad.circle(padId + 1, lx[1], 26, 0.6, padId));
        plan.add(new int[] {(int) lx[0], padId, padId + 1});
        padId += 2;
      }
    }
    List<PlanarMap> maps = new ArrayList<>();
    List<TopoState> states = new ArrayList<>();
    for (int i = 0; i < 2; i++) {
      PlanarMap m = PlanarMap.build(board, i);
      maps.add(m);
      states.add(new TopoState(m));
    }
    int via = 1000;
    for (int i = 0; i < 2; i++) {
      PlanarMap pmap = maps.get(i);
      int t = Paths.locate(pmap, viaAt[0], viaAt[1]);
      Site site = Sites.create(pmap, states.get(i), t, viaAt, via);
      Sites.setNet(pmap, states.get(i), site, 1, Sites.keepOff(board.rules, -1));
    }
    List<int[]> all = new ArrayList<>();
    all.add(new int[] {0, 0, via});
    all.add(new int[] {1, via, 1});
    all.addAll(plan);
    int wire = 1;
    for (int[] lab : all) {
      Search.Route r =
          Search.route(
              maps.get(lab[0]), states.get(lab[0]), lab[1], lab[2], Search.options().hardCap(true));
      assertNotNull(r);
      states.get(lab[0]).insert(wire, r.steps);
      wire++;
    }
    return new TwoLayers(board, maps, states);
  }

  static double gapToVia(
      Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireNet, Geometry copper) {
    double gap = Double.POSITIVE_INFINITY;
    for (var e : lines.entrySet()) {
      if (wireNet.get(e.getKey()) != 1) {
        gap = Math.min(gap, Geo.line(e.getValue()).distance(copper));
      }
    }
    return gap;
  }

  static List<double[]> viaCentres(Board board) {
    List<double[]> out = new ArrayList<>();
    for (Pad p : board.pads) {
      if (p.isVia) {
        out.add(p.centre());
      }
    }
    return out;
  }

  /**
   * M13 acceptance: a via put in by hand realises with no design-rule violation and no crossing, on
   * both layers, with foreign traces going round it. (On Tinfour's maps.)
   */
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "20.3, 15.2",
    "20.1, 9.0",
    "19.3, 20.4",
    "18.2, 12.6",
    "21.7, 17.3"
  })
  void handPlacedViaRealisesClean(double x, double y) {
    double[] viaAt = {x, y};
    TwoLayers c = twoLayerCase(viaAt, 2);
    Rules rules = c.board().rules;
    // the true circle, not the checker's polygon
    Geometry copper = Geo.buffer(Geo.point(x, y), rules.viaDiameter / 2.0, 64);
    for (int i = 0; i < 2; i++) {
      PlanarMap pmap = c.maps().get(i);
      TopoState state = c.states().get(i);
      Board withVia = c.board().shallowCopy();
      withVia.pads = new ArrayList<>(c.board().pads);
      withVia.pads.addAll(Sites.viaPads(pmap, rules));
      List<double[]> centres = viaCentres(withVia);
      assertEquals(1, centres.size());
      assertEquals(x, centres.get(0)[0], 1e-6);
      assertEquals(y, centres.get(0)[1], 1e-6);
      Terminals.straighten(state, withVia);
      assertEquals(List.of(), state.invariantErrors());
      assertEquals(List.of(), mapErrors(pmap));
      Relax.Realized r = Relax.realize(state, withVia);
      assertEquals(List.of(), r.violations());
      Site site = pmap.sites.get(1000);
      List<Integer> own = new ArrayList<>();
      for (int w : r.polylines().keySet()) {
        if (r.wireNet().get(w) == 1) {
          own.add(w);
        }
      }
      assertEquals(1, own.size());
      List<double[]> line = r.polylines().get(own.get(0));
      assertTrue(
          Math.min(
                  Geo.hypot(line.get(0)[0] - x, line.get(0)[1] - y),
                  Geo.hypot(line.get(line.size() - 1)[0] - x, line.get(line.size() - 1)[1] - y))
              < 1e-9);
      // Foreign traces do pass the via's spokes, and keep their clearance from its copper.
      boolean passes = false;
      for (int e : site.spokes) {
        for (int k = 0; k < state.gateOrder.get(e).size(); k++) {
          passes |= r.wireNet().get(state.gateOrder.get(e).get(k)) != 1;
        }
      }
      assertTrue(passes);
      double gap = gapToVia(r.polylines(), r.wireNet(), copper);
      assertTrue(gap >= rules.clearance + rules.traceWidth / 2.0 - 1e-3, "gap " + gap);
      // and it is the via they are bending round
      assertTrue(gap < rules.clearance + rules.traceWidth / 2.0 + 0.05, "gap " + gap);
    }
  }

  /**
   * M15: a via moved in the map realises with no violation, its own traces ending on it and the
   * others still going round it. (On Tinfour's maps.)
   */
  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "20.3, 15.2, 20.9, 15.6",
    "20.1, 9.0, 19.6, 9.5",
    "19.3, 20.4, 19.9, 19.9"
  })
  void aMovedViaRealisesClean(double x, double y, double tx, double ty) {
    TwoLayers c = twoLayerCase(new double[] {x, y}, 2);
    Rules rules = c.board().rules;
    double[] to = {tx, ty};
    Geometry copper = Geo.buffer(Geo.point(tx, ty), rules.viaDiameter / 2.0, 64);
    for (int i = 0; i < 2; i++) {
      PlanarMap pmap = c.maps().get(i);
      TopoState state = c.states().get(i);
      Site site = pmap.sites.get(1000);
      // in steps: a move is refused if it takes too much of a triangle at once
      while (Geo.hypot(site.centre[0] - tx, site.centre[1] - ty) > 1e-9) {
        double reach = Geo.hypot(site.centre[0] - tx, site.centre[1] - ty);
        boolean moved = false;
        for (double part : new double[] {1.0, 0.5, 0.25, 0.1, 0.03}) {
          double[] p =
              part < 1.0
                  ? new double[] {
                    site.centre[0] + part * (tx - site.centre[0]),
                    site.centre[1] + part * (ty - site.centre[1])
                  }
                  : to;
          if (Sites.move(pmap, state, site, p)) {
            moved = true;
            break;
          }
        }
        assertTrue(moved, "stuck " + reach + " mm from where it was to go");
      }
      Board withVia = c.board().shallowCopy();
      withVia.pads = new ArrayList<>(c.board().pads);
      withVia.pads.addAll(Sites.viaPads(pmap, rules));
      List<double[]> centres = viaCentres(withVia);
      assertEquals(1, centres.size());
      assertEquals(tx, centres.get(0)[0], 1e-6);
      assertEquals(ty, centres.get(0)[1], 1e-6);
      Terminals.straighten(state, withVia);
      assertEquals(List.of(), state.invariantErrors());
      assertEquals(List.of(), mapErrors(pmap));
      Relax.Realized r = Relax.realize(state, withVia);
      assertEquals(List.of(), r.violations());
      List<Integer> own = new ArrayList<>();
      for (int w : r.polylines().keySet()) {
        if (r.wireNet().get(w) == 1) {
          own.add(w);
        }
      }
      assertEquals(1, own.size());
      List<double[]> line = r.polylines().get(own.get(0));
      assertTrue(
          Math.min(
                  Geo.hypot(line.get(0)[0] - tx, line.get(0)[1] - ty),
                  Geo.hypot(line.get(line.size() - 1)[0] - tx, line.get(line.size() - 1)[1] - ty))
              < 1e-9);
      double gap = gapToVia(r.polylines(), r.wireNet(), copper);
      assertTrue(gap >= rules.clearance + rules.traceWidth / 2.0 - 1e-3, "gap " + gap);
    }
  }

  /** A site that turns out not to fit is undone: the map and every wire exactly as before (12.4). */
  @Test
  void aSiteCanBeTakenOutAgain() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap pmap = gridMap(board);
    TopoState state = busyState(pmap, PAIRS);
    Search.route(pmap, state, 0, 1); // the search's workspace exists and must follow
    String beforeMap = fingerprint(pmap);
    TopoState.Snapshot beforeState = state.snapshot();
    double[] caps = state.cap.clone();
    int logMark = Sites.log(pmap).size();
    int journalMark = Sites.journal(state).size();
    List<Site> made = new ArrayList<>();
    for (int t : roomyTriangles(pmap, 12, 0)) {
      if (t < pmap.numTriangles && Sites.room(pmap, t, Sites.incentre(pmap, t)) > 0.3) {
        made.add(Sites.create(pmap, state, t, Sites.incentre(pmap, t)));
        Site last = made.getLast();
        Sites.setNet(pmap, state, last, 500 + made.size(), Sites.fits(pmap, state, last, 0.5) ? Sites.keepOff(board.rules, -1) : 0.0);
      }
    }
    int spokes = 0;
    boolean carried = false;
    for (Site s : made) {
      spokes += s.spokes.size();
      for (int e : s.spokes) {
        carried |= !state.gateOrder.get(e).isEmpty();
      }
    }
    assertTrue(made.size() >= 8 && spokes > 6 * made.size()); // flips happened
    assertTrue(carried); // and wires were carried
    assertNotEquals(beforeMap, fingerprint(pmap));
    Set<Integer> moved = Sites.undo(pmap, state, logMark, journalMark);
    assertFalse(moved.isEmpty());
    assertEquals(beforeMap, fingerprint(pmap));
    assertEquals(List.of(), mapErrors(pmap));
    TopoState.Snapshot after = state.snapshot();
    int edges = beforeState.order().size();
    int tris = beforeState.corner().length / 3; // the tables have kept the room they gained, empty
    for (int e = 0; e < after.order().size(); e++) {
      if (e < edges) {
        assertArrayEquals(beforeState.order().get(e), after.order().get(e));
      } else {
        assertEquals(0, after.order().get(e).length);
      }
    }
    for (int i = 0; i < after.corner().length; i++) {
      assertEquals(i < 3 * tris ? beforeState.corner()[i] : 0, after.corner()[i]);
    }
    assertEquals(beforeState.paths(), after.paths());
    for (int e = 0; e < edges; e++) {
      assertEquals(beforeState.load()[e], after.load()[e], 1e-8);
      assertEquals(caps[e], state.cap[e], 1e-8);
    }
    assertEquals(List.of(), state.invariantErrors());
    assertNotNull(Search.route(pmap, state, 3, 32)); // and the search still works on it
  }

  /** A raced variant's sites are made again on the parent's maps from its log (12.5). */
  @Test
  void theLogRebuildsTheSameMapElsewhere() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap theirs = gridMap(board);
    PlanarMap mine = gridMap(board);
    TopoState state = busyState(theirs, PAIRS);
    for (int t : roomyTriangles(theirs, 10, 4)) {
      if (t < theirs.numTriangles && Sites.room(theirs, t, Sites.incentre(theirs, t)) > 0.3) {
        Sites.create(theirs, state, t, Sites.incentre(theirs, t));
      }
    }
    TopoState.Snapshot snap = state.snapshot();
    List<Sites.LogEntry> log = Sites.log(theirs);
    assertTrue(log.stream().filter(e -> e instanceof Sites.FlipEntry).count() > 10);
    Sites.replay(mine, log);
    assertEquals(fingerprint(theirs), fingerprint(mine));
    assertEquals(List.of(), mapErrors(mine));
    TopoState copyState = new TopoState(mine);
    copyState.restore(snap);
    assertEquals(List.of(), copyState.invariantErrors());
    // Rewinding part of the way leaves the map as it was after that many entries.
    int half = log.size() / 2;
    PlanarMap third = gridMap(board);
    Sites.replay(third, log.subList(0, half));
    Sites.rewind(mine, half);
    assertEquals(fingerprint(third), fingerprint(mine));
  }

  /**
   * 12.3: a search reports what it reached on the way, and another search can start from such a
   * point, as from a via. The way back costs what the way there did.
   */
  @Test
  void aSearchFromAViaPointMatchesTheSearchFromThePad() {
    PlanarMap pmap = gridMap();
    TopoState state = busyState(pmap, PAIRS);
    Search.Found f = Search.search(pmap, state, 7, 28, Search.options().hardCap(true).reach(true));
    Search.Route r = f.route();
    Search.Reach seen = f.reach();
    int finite = 0;
    int t = -1;
    for (int i = 0; i < seen.best.length; i++) {
      if (Double.isFinite(seen.best[i])) {
        finite++;
        if (t < 0 || seen.best[i] > seen.best[t]) {
          t = i;
        }
      }
    }
    assertTrue(r != null && r.seed == -1 && finite > 20);
    // The way to a triangle the search passed: an insertable route whose last step crosses into it.
    Search.Route there = seen.routeTo(t);
    assertNotNull(there);
    assertEquals(seen.best[t], there.cost, 1e-6 * Math.max(1.0, seen.best[t]));
    int lastEdge = there.steps.getLast().edge();
    assertTrue(pmap.localEdge(t, lastEdge) >= 0 && there.steps.getLast().tri() != t);
    // From a seed in the middle of that triangle, back to the pad.
    double x = pmap.triCen[2 * t];
    double y = pmap.triCen[2 * t + 1];
    Search.Route back = Search.route(pmap, state, null, 7,
        Search.options().hardCap(true).seeds(new Search.Seeds(new int[] {t}, new double[] {2.5}, new double[] {x}, new double[] {y})));
    assertTrue(back != null && back.seed == 0);
    double longest = 0;
    for (int k = 0; k < 3; k++) {
      longest = Math.max(longest, pmap.edgeLen[pmap.triE[3 * t + k]]);
    }
    assertEquals(seen.best[t] + 2.5, back.cost, 0.75 * longest);
    // ``bound`` cuts the search short: nothing dearer than it is reported.
    assertEquals(null, Search.route(pmap, state, 7, 28, Search.options().hardCap(true).bound(r.cost - 1.0)));
    assertEquals(r.cost, Search.route(pmap, state, 7, 28, Search.options().hardCap(true).bound(r.cost + 1.0)).cost, 1e-6 * r.cost);
  }

  /**
   * M14b: sites are deleted in an order that has nothing to do with the order they were made in,
   * with wires routed among them. What is left is the map there was before any site, up to which
   * diagonals its quadrilaterals have. A deletion may be refused (a wire passes the site's polygon
   * twice and would cross a new edge twice); the rest go, and the map and the state stay sound.
   */
  @Test
  void deletingEverySiteGivesTheMapBack() {
    deleteEverySite(gridMap(), false);
  }

  private static void deleteEverySite(PlanarMap pmap, boolean all) {
    int[] before = {pmap.numVertices, pmap.numEdges, pmap.numTriangles};
    Set<Integer> padsBefore = new TreeSet<>(pmap.padEdges.keySet());
    List<Integer> wallsBefore = new ArrayList<>();
    for (int e = 0; e < pmap.numEdges; e++) {
      if (pmap.edgeKind[e] != PlanarMap.GATE) {
        wallsBefore.add(e);
      }
    }
    TopoState state = busyState(pmap, PAIRS);
    List<Site> made = new ArrayList<>();
    for (int t : roomyTriangles(pmap, 14, 2)) {
      if (Sites.room(pmap, t, Sites.incentre(pmap, t)) > 0.3 && !idleTris(pmap).contains(t)) {
        made.add(Sites.create(pmap, state, t, Sites.incentre(pmap, t)));
      }
    }
    int wire = 100;
    for (int[] ab : new int[][] {{7, 28}, {3, 32}, {10, 25}, {14, 21}, {9, 26}, {4, 31}}) { // more wires, now passing the sites
      Search.Route r = Search.route(pmap, state, ab[0], ab[1], Search.options().hardCap(true));
      if (r != null) {
        wire++;
        state.insert(wire, r.steps);
      }
    }
    assertTrue(made.stream().anyMatch(s -> s.spokes.stream().anyMatch(e -> !state.gateOrder.get(e).isEmpty())));
    new Rng(5).shuffle(made);
    List<Site> refused = new ArrayList<>();
    for (Site s : made) {
      if (!Sites.delete(pmap, state, s)) {
        refused.add(s);
      }
    }
    assertEquals(List.of(), state.invariantErrors());
    assertEquals(List.of(), mapErrors(pmap));
    if (!all) {
      assertTrue(refused.size() <= 1, refused.size() + " refused");
      return;
    }
    assertEquals(List.of(), refused);
    List<Sites.Slot> idle = Sites.freeSlots(pmap);
    assertTrue(idle.size() == made.size() && pmap.sites.isEmpty());
    assertArrayEquals(before, new int[] {pmap.numVertices - 3 * idle.size(), pmap.numEdges - 9 * idle.size(), pmap.numTriangles - 5 * idle.size()});
    assertEquals(padsBefore, new TreeSet<>(pmap.padEdges.keySet()));
    List<Integer> walls = new ArrayList<>();
    for (int e = 0; e < before[1]; e++) {
      if (pmap.edgeKind[e] != PlanarMap.GATE) {
        walls.add(e);
      }
    }
    assertEquals(wallsBefore, walls); // no wall or pad edge was touched
    // Every wire can be taken out and the board routed again on the map that is left.
    for (int w : new ArrayList<>(state.wirePath.keySet())) {
      state.remove(w);
    }
    assertTrue(state.gateOrder.stream().allMatch(IntList::isEmpty) && Arrays.stream(state.corner).allMatch(c -> c == 0));
    TopoState again = busyState(pmap, PAIRS);
    assertEquals(PAIRS.length, again.wirePath.size());
    assertEquals(List.of(), again.invariantErrors());
  }

  /** Deletions rewind and replay with the rest of the map's log (12.2), so snapshots and raced variants still work. */
  @Test
  void aDeletionIsLoggedLikeEverythingElse() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap theirs = gridMap(board);
    PlanarMap mine = gridMap(board);
    TopoState state = busyState(theirs, PAIRS);
    List<Site> made = new ArrayList<>();
    for (int t : roomyTriangles(theirs, 6, 9)) {
      made.add(Sites.create(theirs, state, t, Sites.incentre(theirs, t)));
    }
    int middleLog = Sites.log(theirs).size();
    String middleMap = fingerprint(theirs);
    TopoState.Snapshot middleState = state.snapshot();
    assertTrue(Sites.delete(theirs, state, made.get(1)) && Sites.delete(theirs, state, made.get(4)));
    int t = -1;
    for (int c : roomyTriangles(theirs, 40, 1)) {
      if (!idleTris(theirs).contains(c)) {
        t = c;
        break;
      }
    }
    Site reused = Sites.create(theirs, state, t, Sites.incentre(theirs, t));
    Set<Integer> rv = new HashSet<>();
    for (int v : reused.verts) {
      rv.add(v);
    }
    Set<Integer> v1 = new HashSet<>();
    Set<Integer> v4 = new HashSet<>();
    for (int k = 0; k < 3; k++) {
      v1.add(made.get(1).verts[k]);
      v4.add(made.get(4).verts[k]);
    }
    assertTrue(rv.equals(v1) || rv.equals(v4)); // it took a freed slot
    assertEquals(List.of(), state.invariantErrors());
    assertEquals(List.of(), mapErrors(theirs));
    Sites.replay(mine, Sites.log(theirs));
    assertEquals(fingerprint(theirs), fingerprint(mine));
    assertEquals(List.of(), mapErrors(mine));
    Sites.rewind(theirs, middleLog);
    assertEquals(middleMap, fingerprint(theirs));
    assertEquals(List.of(), mapErrors(theirs));
    state.restore(middleState);
    state.resize();
    Sites.clearFree(theirs, state);
    assertEquals(List.of(), state.invariantErrors());
  }

  /** A site moved (13.3) rewinds exactly and replays on another copy of the map, wires and capacities with it. */
  @Test
  void aMoveIsLoggedLikeEverythingElse() {
    Board board = TestBoards.gridBoard(6, 10.0, 3, 1.0);
    PlanarMap theirs = gridMap(board);
    PlanarMap mine = gridMap(board);
    TopoState state = busyState(theirs, PAIRS);
    Search.route(theirs, state, 0, 1); // the search's workspace exists and must follow
    List<Site> made = new ArrayList<>();
    for (int t : roomyTriangles(theirs, 8, 5)) {
      made.add(Sites.create(theirs, state, t, Sites.incentre(theirs, t)));
    }
    for (int n = 0; n < made.size(); n++) {
      if (Sites.fits(theirs, state, made.get(n), Sites.keepOff(board.rules, -1))) {
        Sites.setNet(theirs, state, made.get(n), 700 + n, Sites.keepOff(board.rules, -1));
      }
    }
    assertTrue(made.stream().anyMatch(s -> s.spokes.stream().anyMatch(e -> !state.gateOrder.get(e).isEmpty()))); // wires pass the sites that move
    int logMark = Sites.log(theirs).size();
    int journalMark = Sites.journal(state).size();
    String middleMap = fingerprint(theirs);
    TopoState.Snapshot middleState = state.snapshot();
    double[] middleCap = Arrays.copyOf(state.cap, state.cap.length);
    double[] middleWidth = Arrays.copyOf(theirs.edgeWidth, theirs.numEdges);
    List<double[]> middleCentres = new ArrayList<>();
    for (Site s : made) {
      middleCentres.add(s.centre);
    }
    Rng rng = new Rng(2);
    int moved = 0;
    for (int round = 0; round < 6; round++) {
      for (Site site : made) {
        double reach = Double.POSITIVE_INFINITY;
        for (int e : site.spokes) {
          reach = Math.min(reach, theirs.edgeLen[e]);
        }
        double angle = rng.random() * 2 * Math.PI;
        double[] to = {site.centre[0] + 0.2 * reach * Math.cos(angle), site.centre[1] + 0.2 * reach * Math.sin(angle)};
        moved += Sites.move(theirs, state, site, to) ? 1 : 0;
      }
    }
    assertTrue(moved > 20);
    assertEquals(List.of(), state.invariantErrors());
    assertEquals(List.of(), mapErrors(theirs));
    assertEquals(List.of(), state.overflowedGates());
    assertEquals(middleState.paths(), state.snapshot().paths()); // no wire's path has changed
    assertNotNull(Search.route(theirs, state, 3, 32));
    // Done again from the log on another copy: the same map.
    Sites.replay(mine, Sites.log(theirs));
    assertEquals(fingerprint(theirs), fingerprint(mine));
    assertEquals(List.of(), mapErrors(mine));
    for (int e = 0; e < mine.numEdges; e++) {
      assertEquals(theirs.edgeWidth[e], mine.edgeWidth[e], 1e-8);
    }
    for (Site s : made) {
      assertArrayEquals(s.centre, mine.sites.get(s.pad).centre);
    }
    // Undone: the map, the widths and the capacities exactly as they were.
    Sites.undo(theirs, state, logMark, journalMark);
    assertEquals(middleMap, fingerprint(theirs));
    assertEquals(List.of(), mapErrors(theirs));
    for (int i = 0; i < made.size(); i++) {
      assertArrayEquals(middleCentres.get(i), made.get(i).centre);
    }
    assertArrayEquals(middleWidth, Arrays.copyOf(theirs.edgeWidth, middleWidth.length));
    assertArrayEquals(middleCap, Arrays.copyOf(state.cap, middleCap.length));
    assertEquals(middleState.paths(), state.snapshot().paths());
    assertEquals(List.of(), state.invariantErrors());
  }

  @Test
  void aMoveIsRefusedWhenItWouldTurnATriangleOrFillAGate() {
    PlanarMap pmap = gridMap();
    TopoState state = busyState(pmap, PAIRS);
    int t = roomyTriangles(pmap, 3, 5).get(0);
    Site site = Sites.create(pmap, state, t, Sites.incentre(pmap, t));
    String fp = fingerprint(pmap);
    Map<Integer, List<Step>> paths = state.snapshot().paths();
    double[] caps = state.cap.clone();
    double far = 0;
    for (int e : site.spokes) {
      far = Math.max(far, pmap.edgeLen[e]);
    }
    assertFalse(Sites.move(pmap, state, site, new double[] {site.centre[0] + 3 * far, site.centre[1]})); // out of its triangles
    assertEquals(fp, fingerprint(pmap));
    assertEquals(paths, state.snapshot().paths());
    assertArrayEquals(caps, state.cap);
    assertTrue(Sites.move(pmap, state, site, new double[] {site.centre[0] + 0.05 * far, site.centre[1]}, true));
    assertEquals(List.of(), mapErrors(pmap));
    assertEquals(List.of(), state.invariantErrors());
  }
}
