package to.etc.rr.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.util.IntList;
import to.etc.rr.util.Rng;

/**
 * The wires on the map's gates ({@link TopoState}): putting in and taking out, the invariants,
 * snapshot and restore, and how wires of one net on a gate count.
 */
class TopoStateTest {
  @Test
  void insertRemoveCounts() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    Search.Route r = Search.route(pmap, state, 0, 24);
    state.insert(1, r.steps);
    assertTrue(state.checkInvariants());
    for (int g : r.gates()) {
      assertEquals(1, state.usage(g));
    }
    int sum = 0;
    for (int c : state.corner) {
      sum += c;
    }
    assertEquals(r.steps.size() - 1, sum);
    assertThrows(IllegalArgumentException.class, () -> state.insert(1, r.steps));
    state.remove(1);
    for (IntList o : state.gateOrder) {
      assertTrue(o.isEmpty());
    }
    for (int c : state.corner) {
      assertEquals(0, c);
    }
  }

  @Test
  void pathMayNotCrossAGateTwice() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    Search.Route r = Search.route(pmap, state, 0, 24);
    List<Step> twice = new ArrayList<>(r.steps);
    twice.add(r.steps.get(1));
    assertThrows(IllegalArgumentException.class, () -> state.insert(1, twice));
  }

  @Test
  void invariantsDetectACrossing() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    int[][] pairs = {{0, 24}, {1, 23}};
    for (int wire = 1; wire <= 2; wire++) {
      state.insert(wire, Search.route(pmap, state, pairs[wire - 1][0], pairs[wire - 1][1]).steps);
    }
    int shared = -1;
    for (int g = 0; g < state.gateOrder.size(); g++) {
      if (state.gateOrder.get(g).size() == 2) {
        shared = g;
        break;
      }
    }
    IntList row = state.gateOrder.get(shared); // swap two wires on one gate only
    int a = row.get(0);
    row.set(0, row.get(1));
    row.set(1, a);
    assertFalse(state.checkInvariants());
  }

  @Test
  void snapshotRestore() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    state.insert(1, Search.route(pmap, state, 0, 24).steps);
    TopoState.Snapshot snap = state.snapshot();
    state.insert(2, Search.route(pmap, state, 4, 20).steps);
    state.restore(snap);
    assertEquals(Set.of(1), state.wirePath.keySet());
    assertTrue(state.checkInvariants());
  }

  /** Random inserts and removes via the search, invariants after every one. */
  @Test
  void randomInsertRemoveKeepsInvariants() {
    PlanarMap pmap = SearchTest.grid();
    TopoState state = new TopoState(pmap);
    Rng rng = new Rng(7);
    List<Integer> pads = SearchTest.pads(pmap);
    List<Integer> live = new ArrayList<>();
    int wire = 0;
    int ops = 0;
    int peak = 0;
    while (ops < 3000) {
      if (!live.isEmpty() && (rng.random() < 0.45 || live.size() > 30)) {
        state.remove(live.remove(rng.randrange(live.size())));
      } else {
        List<Integer> ab = rng.sample(pads, 2);
        Search.Route r = Search.route(pmap, state, ab.get(0), ab.get(1));
        if (r == null) {
          continue;
        }
        wire++;
        state.insert(wire, r.steps);
        live.add(wire);
      }
      ops++;
      assertEquals(List.of(), state.invariantErrors(), "after " + ops + " operations");
      for (IntList o : state.gateOrder) {
        peak = Math.max(peak, o.size());
      }
    }
    assertTrue(peak > 2); // the test did exercise shared gates
  }

  /**
   * Neighbours of one net on a gate are one trace and count once; a foreign wire put in between
   * makes them two, and the load has to say so.
   */
  @Test
  void aWireBetweenTwoOfOneNetSplitsTheirRun() {
    Board board = Board.rectangle(10, 10);
    board.pads.add(Pad.circle(0, 2, 5, 0.3, -1));
    board.pads.add(Pad.circle(1, 8, 5, 0.3, -1));
    PlanarMap pmap = PlanarMap.build(board, 0);
    TopoState state = new TopoState(pmap);
    int e = 0;
    while (pmap.edgeKind[e] != 0) {
      e++;
    }
    state.insert(1, List.of(new Step(e, -1, -1, 0)), 1.0, 7);
    state.insert(2, List.of(new Step(e, -1, -1, 1)), 1.0, 7);
    assertEquals(1.0, state.load[e]); // one trace
    assertEquals(1.0, state.tally(e));
    state.insert(3, List.of(new Step(e, -1, -1, 1)), 1.0, 8); // between them
    assertEquals(3.0, state.load[e]); // now three
    assertEquals(3.0, state.tally(e));
    state.remove(3);
    assertEquals(1.0, state.load[e]);
    assertEquals(1.0, state.tally(e));
  }

  /**
   * A pad's own edge with nothing on it but wires of its net is never over-full, however many and
   * however wide: they all end in the pad's copper (T1: MPU_3V3's pads joined by several of its
   * connections stayed over-full in every round when a second wire came onto the edge).
   */
  @Test
  void aPadEdgeTakesEveryWireOfItsNet() {
    Board board = Board.rectangle(10, 10);
    board.pads.add(Pad.circle(0, 2, 5, 0.3, 7));
    board.pads.add(Pad.circle(1, 8, 5, 0.3, -1));
    PlanarMap pmap = PlanarMap.build(board, 0);
    TopoState state = new TopoState(pmap);
    int e = pmap.padEdges.get(0).get(0);
    assertEquals(PlanarMap.TERMINAL, pmap.edgeKind[e]);
    double wide = state.cap[e] + 2.0;
    state.insert(1, List.of(new Step(e, -1, -1, 0)), wide, 7);
    assertTrue(state.fits(e, wide, 7));
    state.insert(2, List.of(new Step(e, -1, -1, 1)), wide, 7);
    assertTrue(state.load[e] > state.cap[e]);
    assertEquals(0, state.overflow(e));
    assertTrue(state.overflowedGates().isEmpty());
    assertTrue(state.fits(e, wide, 7));
    assertFalse(state.fits(e, wide, 8));
  }
}
