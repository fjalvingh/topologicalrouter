package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A pair's side bent round the other net's via ({@link PairNets#wrapped}). */
class PairWrapTest {
  private static double nearest(List<double[]> line, double[] c) {
    double best = Double.POSITIVE_INFINITY;
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      double dx = b[0] - a[0];
      double dy = b[1] - a[1];
      double t = Math.max(0, Math.min(1, ((c[0] - a[0]) * dx + (c[1] - a[1]) * dy) / (dx * dx + dy * dy)));
      best = Math.min(best, Math.hypot(a[0] + t * dx - c[0], a[1] + t * dy - c[1]));
    }
    return best;
  }

  @Test
  void aSideThatPassesTooNearGoesRoundAtTheDistance() {
    List<double[]> line = List.of(new double[] {-2, 0}, new double[] {2, 0});
    double[] via = {0.3, -0.4};
    List<double[]> w = PairNets.wrapped(line, via, 0.5);
    assertTrue(nearest(w, via) >= 0.5 - 1e-9, "" + nearest(w, via));
    assertEquals(-2.0, w.get(0)[0], 1e-12);
    assertEquals(2.0, w.get(w.size() - 1)[0], 1e-12);
    for (double[] q : w) {
      assertTrue(q[1] >= -1e-12, "bent away from the via, not round its far side: " + q[1]);
    }
  }

  @Test
  void aSideClearOfTheViaOrEndingInsideItIsLeftAsItIs() {
    List<double[]> line = List.of(new double[] {-2, 0}, new double[] {2, 0});
    assertSame(line, PairNets.wrapped(line, new double[] {0, -0.6}, 0.5));
    List<double[]> ends = List.of(new double[] {-2, 0}, new double[] {0.1, -0.1});
    assertSame(ends, PairNets.wrapped(ends, new double[] {0, -0.4}, 0.5));
  }

  @Test
  void aPiecesPointsInsideItsViaAreDroppedSoItLeavesStraightFromTheCentre() {
    // a relaxed arc a few um long at the via, then the piece runs north
    List<double[]> line = new java.util.ArrayList<>(List.of(new double[] {0, 0}, new double[] {0.001, 0.001}, new double[] {0.0012, 0.003}, new double[] {0, 2}));
    PairNets.trimmed(line, 0.225, true);
    assertEquals(2, line.size());
    assertEquals(0.0, line.get(0)[1], 1e-12);
    assertEquals(2.0, line.get(1)[1], 1e-12);
    List<double[]> end = new java.util.ArrayList<>(List.of(new double[] {0, 2}, new double[] {0, 1}, new double[] {0.0012, 0.003}, new double[] {0, 0}));
    PairNets.trimmed(end, 0.225, false);
    assertEquals(3, end.size()); // (the point 1 mm out stays)
    assertEquals(1.0, end.get(1)[1], 1e-12);
  }
}
