package to.etc.weaveengine.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.util.PyRandom;

/** tests/test_runs.py. */
class RunsTest {
  private record Wire(int a, int b, Runs.GatePath path) {}

  /** 17.1: topological crossing count against geometric crossings in free space. */
  @Test
  void crossCountMatchesGeometry() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    PyRandom rng = new PyRandom(5);
    List<Integer> pads = SearchTest.pads(pmap);
    List<Wire> wires = new ArrayList<>();
    for (int wire = 0; wire < 40; wire++) {
      List<Integer> ab = rng.sample(pads, 2);
      Search.Route r = Search.route(pmap, state, ab.get(0), ab.get(1));
      if (r != null) {
        state.insert(wire, r.steps);
        wires.add(new Wire(ab.get(0), ab.get(1), Runs.pathFromSteps(pmap, r.steps)));
      }
    }
    Geometry free = Geo.buffer(pmap.freeSpace.free(), 1e-6);
    int checked = 0;
    int crossing = 0;
    for (Wire w : wires) {
      List<double[]> pts = new ArrayList<>();
      pts.add(pmap.padCentre.get(w.a()));
      for (int g : w.path().gates) {
        pts.add(new double[] {pmap.edgeMid[2 * g], pmap.edgeMid[2 * g + 1]});
      }
      pts.add(pmap.padCentre.get(w.b()));
      LineString line = Geo.line(pts);
      for (int k = 0; k < 30; k++) {
        List<Integer> xy = rng.sample(pads, 2);
        int x = xy.get(0);
        int y = xy.get(1);
        if (Set.of(w.a(), w.b()).contains(x) || Set.of(w.a(), w.b()).contains(y)) {
          continue; // a shared pad leaves the order free (undetermined)
        }
        Runs.GatePath air = Runs.airwirePath(pmap, pmap.padCentre.get(x), pmap.padCentre.get(y));
        boolean throughOwnPad = false;
        for (int g : w.path().gates) {
          throughOwnPad |= air.pos.containsKey(g) && pmap.edgeKind[g] == PlanarMap.TERMINAL;
        }
        if (throughOwnPad) {
          continue; // the airwire runs through one of the wire's own pads: order is free there too
        }
        Geometry hits = line.intersection(Geo.line(pmap.padCentre.get(x), pmap.padCentre.get(y))).intersection(free);
        int n = hits.isEmpty() ? 0 : hits.getNumGeometries();
        int c = Runs.crossCount(pmap, w.path(), air);
        assertEquals(c, Runs.crossCount(pmap, air, w.path()));
        assertTrue(c <= n && c % 2 == n % 2, c + " crossings counted, " + n + " in the geometry");
        checked++;
        crossing += c > 0 ? 1 : 0;
      }
    }
    assertTrue(checked > 200 && crossing > 20, checked + " " + crossing);
    // Committed wires never cross each other.
    int sum = 0;
    for (int i = 0; i < wires.size(); i++) {
      for (int j = i + 1; j < wires.size(); j++) {
        sum += Runs.crossCount(pmap, wires.get(i).path(), wires.get(j).path());
      }
    }
    assertEquals(0, sum);
  }

  /** 17.1: union-find closure detection against brute-force connectivity. */
  @Test
  void barrierClosureMatchesConnectivity() {
    PyRandom rng = new PyRandom(2);
    for (int round = 0; round < 50; round++) {
      Barrier barrier = new Barrier();
      List<int[]> edges = new ArrayList<>();
      for (int step = 0; step < 40; step++) {
        int a = rng.randrange(12);
        int b = rng.randrange(12);
        // brute force: is b reachable from a over the welds so far?
        Set<Integer> seen = new java.util.HashSet<>(List.of(a));
        List<Integer> todo = new ArrayList<>(List.of(a));
        while (!todo.isEmpty()) {
          int x = todo.remove(todo.size() - 1);
          for (int[] pq : edges) {
            for (int[] st : new int[][] {{pq[0], pq[1]}, {pq[1], pq[0]}}) {
              if (st[0] == x && seen.add(st[1])) {
                todo.add(st[1]);
              }
            }
          }
        }
        boolean connected = seen.contains(b);
        assertEquals(connected, barrier.loop(a, b) != null);
        List<Barrier.Loop> trial = barrier.trial(List.of(new Barrier.Weld(a, b, step)));
        assertEquals(connected, !trial.isEmpty());
        assertEquals(connected, barrier.weld(a, b, step));
        edges.add(new int[] {a, b});
        if (connected && a != b) {
          Barrier.Loop loop = trial.get(0);
          assertEquals(b, (int) loop.nodes().get(0));
          assertEquals(a, (int) loop.nodes().getLast());
          assertEquals(loop.nodes().size(), loop.elements().size());
        }
      }
    }
  }
}
