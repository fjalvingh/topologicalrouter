package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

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
