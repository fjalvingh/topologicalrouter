package to.etc.weaveengine.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;

/** The synthetic boards (design section 17.2): their sizes, and that a seed gives one board. */
class GeneratorsTest {
  @Test
  void theSuiteHasItsBoards() {
    Map<String, Integer> pads =
        Map.of(
            "grid_6x6_solvable", 36,
            "grid_8x8_solvable", 64,
            "grid_6x6_random", 36,
            "grid_8x8_random", 64,
            "grid_10x10_random", 100,
            "escape_4x4", 32,
            "escape_5x5", 50,
            "channel_6", 12,
            "channel_10", 20,
            "smd_two_layer_6", 12);
    Map<String, Board> suite = Generators.syntheticSuite();
    assertEquals(pads.keySet(), suite.keySet());
    for (var e : suite.entrySet()) {
      Board b = e.getValue();
      assertEquals(pads.get(e.getKey()), b.pads.size(), e.getKey());
      assertTrue(b.pads.stream().mapToInt(p -> p.netId).distinct().count() >= 2, e.getKey());
      for (Pad p : b.pads) {
        assertTrue(b.outline.contains(p.shape), e.getKey() + ": a pad off the board");
      }
    }
  }

  /** The same seed gives the same board, pad for pad; another seed another board. */
  @Test
  void aSeedGivesOneBoard() {
    assertEquals(signature(Generators.randomGrid(6, 6, 10, 1, true)), signature(Generators.randomGrid(6, 6, 10, 1, true)));
    assertEquals(signature(Generators.escape(5, 7)), signature(Generators.escape(5, 7)));
    assertTrue(signature(Generators.randomGrid(6, 6, 10, 1, true)) != signature(Generators.randomGrid(6, 6, 10, 2, true)));
  }

  private static double signature(Board b) {
    double s = 0;
    for (Pad p : b.pads) {
      s += p.shape.getCentroid().getX() + 1.1 * p.shape.getCentroid().getY() + 7 * p.netId;
    }
    return s;
  }
}
