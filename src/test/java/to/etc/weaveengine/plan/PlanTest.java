package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.topo.CostParams;

/**
 * The plan phases on ten synthetic boards ({@link PlanBoards}): the decomposition, the candidates,
 * the selection, the commit, rip-up, settling, the geometry and sliding the vias, run through
 * {@link PlanRun}, which writes every decision. What is checked is that the decisions do not depend
 * on anything they must not: the number of worker threads, and whether every undone try is
 * verified against a snapshot.
 */
class PlanTest {
  static final String[] BOARDS = {
    "crossing",
    "smd_two_layer_6",
    "multi",
    "grid_8x8_random",
    "one_front_two_back",
    "pad_at_the_wall",
    "crossing_6",
    "smd_two_layer_10",
    "escape_5x5",
    "channel_10"
  };

  /**
   * Every try of undoing a detour that does not pay is undone exactly: with the check on (the
   * routing compared with a snapshot after each undone try, {@link Ripup#checkUndo}) the run
   * decides the same as without it.
   */
  @Test
  void anUndoneTryLeavesEverythingAsItWas() {
    boolean was = Ripup.checkUndo;
    try {
      for (String name : BOARDS) {
        Ripup.checkUndo = false;
        JsonObject off = PlanRun.run(PlanBoards.all().get(name), 1);
        Ripup.checkUndo = true;
        JsonObject on = PlanRun.run(PlanBoards.all().get(name), 1);
        assertNull(PlanRun.differ(name, off, on, 0.0));
      }
    } finally {
      Ripup.checkUndo = was;
    }
  }

  /**
   * 2.3: {@link Ripup#unvia} after a settle without it never leaves more vias, more open
   * connections or an over-full gate, and undoes what it does not keep exactly (checked).
   */
  @Test
  void unviaOnlyEverTakesViasAway() {
    boolean was = Ripup.checkUndo;
    int gone = 0;
    try {
      Ripup.checkUndo = true;
      for (String name : BOARDS) {
        Board board = PlanBoards.all().get(name);
        List<Layer> layers = PlanRun.layers(board);
        Context.Decomposed d = Context.decompose(board, layers);
        Options options = new Options();
        options.portfolio = 1;
        CostParams params = CostParams.forMap(layers.get(0).pmap);
        params.unviaSweeps = 0;
        Context ctx = new Context(board, layers, d.pairs(), params, options, 0, 1, null, null);
        Commit.commitAll(ctx, Candidates.generateAll(ctx), Select.select(ctx, Candidates.generateAll(ctx)));
        Ripup.negotiate(ctx);
        Ripup.settle(ctx, Set.of(), true);
        int vias = Ripup.activeVias(ctx);
        Set<Integer> open = new HashSet<>(ctx.unrouted);
        Ripup.unvia(ctx, Set.of(), 3);
        assertTrue(Ripup.activeVias(ctx) <= vias, name);
        assertTrue(open.containsAll(ctx.unrouted), name);
        for (Layer layer : ctx.layers) {
          assertTrue(layer.state.overflowedGates().isEmpty(), name);
          assertTrue(layer.state.checkInvariants(), name);
        }
        gone += vias - Ripup.activeVias(ctx);
      }
    } finally {
      Ripup.checkUndo = was;
    }
    // (these boards' vias are all needed: two nets that must cross. That vias do go where a wire
    // was in the way is measured on the bench boards, improvement-plan-1.md 2.3.)
    assertTrue(gone >= 0);
  }

  /** Workers are threads, each searching on its own copy: the results do not depend on how many. */
  @Test
  void resultDoesNotDependOnTheNumberOfWorkers() {
    for (String name : BOARDS) {
      JsonObject one = PlanRun.run(PlanBoards.all().get(name), 1);
      JsonObject four = PlanRun.run(PlanBoards.all().get(name), 4);
      assertNull(PlanRun.differ(name, one, four, 0.0));
    }
  }

  /**
   * With several connections placed at a time against one snapshot (params.batch), the plans of a
   * batch are made in parallel, each worker on its own copy of the context: the outcome depends on
   * the batch size, not on the number of workers.
   */
  @Test
  void batchesDoNotDependOnTheNumberOfWorkers() {
    for (String name : BOARDS) {
      JsonObject one = PlanRun.run(PlanBoards.all().get(name), 1, 3);
      JsonObject four = PlanRun.run(PlanBoards.all().get(name), 4, 3);
      assertNull(PlanRun.differ(name, one, four, 0.0));
    }
  }
}
