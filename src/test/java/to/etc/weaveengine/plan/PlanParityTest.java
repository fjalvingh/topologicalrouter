package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertNull;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import to.etc.weaveengine.board.Board;

/**
 * The plan phases of tools/dump_plan.py against the Python's: on the maps of ten synthetic boards,
 * built from the Python's own triangulation, the decomposition, the candidates, the selection, the
 * commit, rip-up, settling, the geometry and sliding the vias must decide the same: every
 * connection's layer, pieces and vias, every wire's steps, the via sites, what is open, every cost
 * and length (to 1e-9), and the progress events sent on the way.
 */
class PlanParityTest {
  private static JsonObject want;

  static synchronized JsonObject want() throws Exception {
    if (want == null) {
      try (var in = PlanParityTest.class.getResourceAsStream("/parity/plan_synthetic.json")) {
        want =
            JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                .getAsJsonObject();
      }
    }
    return want;
  }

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

  /** A board of the dump, and "name@batch3": the same with three connections placed at a time. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "crossing", "smd_two_layer_6", "multi", "grid_8x8_random", "one_front_two_back",
            "pad_at_the_wall",
        "crossing_6", "smd_two_layer_10", "escape_5x5", "channel_10", "smd_two_layer_6@batch3",
            "multi@batch3"
      })
  void sameAsPython(String name) throws Exception {
    JsonObject w = want().getAsJsonObject(name);
    String[] parts = name.split("@batch");
    Board board = PlanBoards.all().get(parts[0]);
    int batch = parts.length > 1 ? Integer.parseInt(parts[1]) : 1;
    JsonObject got = PlanRun.run(board, w.getAsJsonArray("maps"), 1, batch);
    w = w.deepCopy();
    w.remove("maps");
    // phase by phase, so that the first that differs is named
    for (String phase :
        new String[] {
          "pairs",
          "buried",
          "setup",
          "candidates",
          "selection",
          "commit",
          "negotiate",
          "settle",
          "realize",
          "slide",
          "events"
        }) {
      if (w.has(phase) || got.has(phase)) {
        assertNull(PlanRun.differ(name + "." + phase, w.get(phase), got.get(phase), 1e-9));
      }
    }
  }

  /**
   * Every try of undoing a detour that does not pay is undone exactly (WEAVEENGINE_CHECK_UNDO: the
   * routing compared with a snapshot after each).
   */
  @Test
  void anUndoneTryLeavesEverythingAsItWas() throws Exception {
    boolean was = Ripup.checkUndo;
    Ripup.checkUndo = true;
    try {
      for (String name : BOARDS) {
        JsonObject w = want().getAsJsonObject(name);
        JsonObject got = PlanRun.run(PlanBoards.all().get(name), w.getAsJsonArray("maps"), 1);
        assertNull(PlanRun.differ(name, w.get("settle"), got.get("settle"), 1e-9));
      }
    } finally {
      Ripup.checkUndo = was;
    }
  }

  /** Workers are threads, each searching on its own copy: the results do not depend on how many. */
  @Test
  void resultDoesNotDependOnTheNumberOfWorkers() throws Exception {
    for (String name : BOARDS) {
      JsonObject w = want().getAsJsonObject(name);
      JsonObject one = PlanRun.run(PlanBoards.all().get(name), w.getAsJsonArray("maps"), 1);
      JsonObject four = PlanRun.run(PlanBoards.all().get(name), w.getAsJsonArray("maps"), 4);
      assertNull(PlanRun.differ(name, one, four, 0.0));
    }
  }

  /**
   * With several connections placed at a time against one snapshot (params.batch), the plans of a
   * batch are made in parallel, each worker on its own copy of the context: the outcome depends on
   * the batch size, not on the number of workers.
   */
  @Test
  void batchesDoNotDependOnTheNumberOfWorkers() throws Exception {
    for (String name : BOARDS) {
      JsonObject w = want().getAsJsonObject(name);
      JsonObject one = PlanRun.run(PlanBoards.all().get(name), w.getAsJsonArray("maps"), 1, 3);
      JsonObject four = PlanRun.run(PlanBoards.all().get(name), w.getAsJsonArray("maps"), 4, 3);
      assertNull(PlanRun.differ(name, one, four, 0.0));
    }
  }
}
