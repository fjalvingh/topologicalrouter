package to.etc.rr.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import to.etc.rr.TestBoards;
import to.etc.rr.util.Rng;

/**
 * The search for one connection's way through the map ({@link Search}): against brute force, the
 * blockers the relaxed search names, corridors and capacity.
 */
class SearchTest {
  static PlanarMap grid() {
    return PlanarMap.build(TestBoards.gridBoard(), 0);
  }

  static List<Integer> pads(PlanarMap pmap) {
    return new ArrayList<>(new TreeSet<>(pmap.padEdges.keySet()));
  }

  /**
   * Brute-force oracle: plain graph search over (half-edge, slot) states with the rules of going
   * from gate to gate written out from the raw tables.
   */
  static boolean reachable(PlanarMap pmap, TopoState state, int src, int dst) {
    Set<List<Integer>> seen = new HashSet<>();
    ArrayDeque<int[]> stack = new ArrayDeque<>();
    for (int e : pmap.padEdges.get(src)) {
      int t = pmap.edgeT[2 * e];
      for (int p = 0; p <= state.usage(e); p++) {
        stack.push(new int[] {e, t, p});
      }
    }
    while (!stack.isEmpty()) {
      int[] node = stack.pop();
      if (!seen.add(List.of(node[0], node[1], node[2]))) {
        continue;
      }
      int a = node[0];
      int t = node[1];
      int p = node[2];
      for (int k = 0; k < 3; k++) {
        int b = pmap.triE[3 * t + k];
        if (b == a || pmap.edgeKind[b] == 1) {
          continue;
        }
        int c = pmap.sharedVertex(a, b);
        int r = c == pmap.edgeV[2 * a] ? p : state.usage(a) - p;
        if (r > state.corner[3 * t + pmap.localVertex(t, c)]) {
          continue;
        }
        if (pmap.edgeKind[b] == PlanarMap.TERMINAL) {
          if (pmap.edgeOwner[b] == dst) {
            return true;
          }
          continue;
        }
        int pb = c == pmap.edgeV[2 * b] ? r : state.usage(b) - r;
        int ta = pmap.edgeT[2 * b];
        int tb = pmap.edgeT[2 * b + 1];
        stack.push(new int[] {b, ta == t ? tb : ta, pb});
      }
    }
    return false;
  }

  @Test
  void routeIsPlanarAndEndsOnTheRightPads() {
    PlanarMap pmap = grid();
    TopoState state = new TopoState(pmap);
    Search.Route r = Search.route(pmap, state, 0, 24);
    assertEquals(0, pmap.edgeOwner[r.steps.get(0).edge()]);
    assertEquals(24, pmap.edgeOwner[r.steps.getLast().edge()]);
    for (Step s : r.steps.subList(1, r.steps.size() - 1)) {
      assertEquals(0, pmap.edgeKind[s.edge()]);
    }
    int[] gates = r.gates();
    assertEquals(gates.length, Arrays.stream(gates).distinct().count());
    // consecutive gates share the triangle named in the step
    for (int i = 0; i + 1 < r.steps.size(); i++) {
      int a = r.steps.get(i).edge();
      Step s = r.steps.get(i + 1);
      assertTrue(pmap.localEdge(s.tri(), a) >= 0 && pmap.localEdge(s.tri(), s.edge()) >= 0);
      assertEquals(pmap.sharedVertex(a, s.edge()), pmap.triV[3 * s.tri() + s.corner()]);
    }
  }

  /**
   * The search against brute force on small boards.
   *
   * <p>The oracle allows a path to cross a gate twice; the router must not. So: no path found
   * by the oracle means none from the search, every path from the search is one the oracle agrees
   * exists, and the cases where only the oracle finds one (paths that need a repeat crossing) stay
   * rare.
   */
  @Test
  void tinyBoardOracle() {
    Rng rng = new Rng(3);
    int blocked = 0;
    int found = 0;
    int onlyOracle = 0;
    for (int seed = 0; seed < 6; seed++) {
      PlanarMap pmap = PlanarMap.build(TestBoards.gridBoard(3, 10.0, seed, 1.0), 0);
      TopoState state = new TopoState(pmap);
      List<Integer> pads = pads(pmap);
      for (int wire = 1; wire < 30; wire++) {
        List<Integer> ab = rng.sample(pads, 2);
        Search.Route r = Search.route(pmap, state, ab.get(0), ab.get(1));
        boolean exists = reachable(pmap, state, ab.get(0), ab.get(1));
        if (r == null) {
          blocked += exists ? 0 : 1;
          onlyOracle += exists ? 1 : 0;
        } else {
          assertTrue(exists);
          found++;
          state.insert(wire, r.steps);
        }
      }
      assertTrue(state.checkInvariants());
    }
    assertTrue(blocked > 0 && found > 50, blocked + " " + found);
    assertTrue(onlyOracle <= 0.05 * (found + blocked + onlyOracle));
  }

  /** Ripping up the blocking set of the relaxed path makes the connection routable. */
  @Test
  void relaxedSearchNamesTheBlockers() {
    Rng rng = new Rng(11);
    int checked = 0;
    for (int seed = 0; seed < 8; seed++) {
      PlanarMap pmap = PlanarMap.build(TestBoards.gridBoard(3, 10.0, seed, 1.0), 0);
      TopoState state = new TopoState(pmap);
      CostParams params = CostParams.forMap(pmap);
      List<Integer> pads = pads(pmap);
      for (int wire = 1; wire < 40; wire++) {
        List<Integer> ab = rng.sample(pads, 2);
        int a = ab.get(0);
        int b = ab.get(1);
        Search.Route r = Search.route(pmap, state, a, b, params);
        if (r != null) {
          state.insert(wire, r.steps);
          continue;
        }
        Search.Route relaxed = Search.route(pmap, state, a, b, Search.options().params(params).mode("relaxed"));
        if (relaxed == null || relaxed.blocking.isEmpty()) {
          continue; // blocked only by the no-repeat-crossing rule, not by wires
        }
        TopoState.Snapshot snap = state.snapshot();
        for (int w : relaxed.blocking) {
          state.remove(w);
        }
        if (Search.route(pmap, state, a, b, params) == null) {
          // The cheapest way is now one that crosses a gate twice, which is no route; but
          // no wire stands in the way any more: the relaxed search has nothing left to name.
          Search.Route again =
              Search.route(pmap, state, a, b, Search.options().params(params).mode("relaxed"));
          assertNotNull(again);
          assertTrue(again.blocking.isEmpty(), again.blocking.toString());
        }
        state.restore(snap);
        checked++;
      }
    }
    assertTrue(checked > 0);
  }

  @Test
  void corridorAndHardCapacity() {
    PlanarMap pmap = grid();
    TopoState state = new TopoState(pmap);
    Search.Route r = Search.route(pmap, state, 0, 24);
    Set<Integer> gates = new HashSet<>();
    for (int g : r.gates()) {
      gates.add(g);
    }
    Search.Route replay = Search.route(pmap, state, 0, 24, Search.options().mode("corridor").corridor(gates));
    assertTrue(Arrays.equals(r.gates(), replay.gates()));
    Set<Integer> fewer = new HashSet<>();
    int[] rg = r.gates();
    for (int i = 0; i < rg.length - 1; i++) {
      fewer.add(rg[i]);
    }
    assertNull(Search.route(pmap, state, 0, 24, Search.options().mode("corridor").corridor(fewer)));
    for (int i = 1; i < rg.length - 1; i++) {
      state.cap[rg[i]] = 0;
    }
    Search.Route blocked = Search.route(pmap, state, 0, 24, Search.options().hardCap(true));
    if (blocked != null) {
      Set<Integer> inner = new HashSet<>();
      for (int i = 1; i < rg.length - 1; i++) {
        inner.add(rg[i]);
      }
      int[] bg = blocked.gates();
      for (int i = 1; i < bg.length - 1; i++) {
        assertFalse(inner.contains(bg[i]));
      }
    }
  }
}
