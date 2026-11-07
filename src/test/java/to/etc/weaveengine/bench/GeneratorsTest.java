package to.etc.weaveengine.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;

/** The synthetic boards are the Python's (bench/generators.py), pad for pad. */
class GeneratorsTest {
  @Test
  void sameBoardsAsPython() {
    // board -> {pads, sum of centroid x + 1.1 y, sum of nets}, from the Python
    Map<String, double[]> want =
        Map.of(
            "grid_6x6_solvable", new double[] {36, 671.3168187017684, 74},
            "grid_8x8_solvable", new double[] {64, 1537.3317486900426, 208},
            "grid_6x6_random", new double[] {36, 674.2857579747781, 36},
            "grid_8x8_random", new double[] {64, 1533.977656137772, 146},
            "grid_10x10_random", new double[] {100, 2937.772339435192, 320},
            "escape_4x4", new double[] {32, 604.8, 240},
            "escape_5x5", new double[] {50, 1090.0628571428572, 600},
            "channel_6", new double[] {12, 213.6, 30},
            "channel_10", new double[] {20, 436.0, 90},
            "smd_two_layer_6", new double[] {12, 213.6, 30});
    for (var e : Generators.syntheticSuite().entrySet()) {
      Board b = e.getValue();
      double s = 0;
      int nets = 0;
      for (Pad p : b.pads) {
        s += p.shape.getCentroid().getX() + p.shape.getCentroid().getY() * 1.1;
        nets += p.netId;
      }
      double[] w = want.get(e.getKey());
      assertEquals((int) w[0], b.pads.size(), e.getKey());
      assertEquals(w[1], s, 1e-9, e.getKey());
      assertEquals((int) w[2], nets, e.getKey());
    }
  }
}
