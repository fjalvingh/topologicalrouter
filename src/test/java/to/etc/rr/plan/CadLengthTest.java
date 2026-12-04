package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Pad;

/** A trace's length as KiCad counts it for a pair's skew ({@link CadLength}). */
class CadLengthTest {
  private static Pad via(double x, double y) {
    Pad v = Pad.circle(1, x, y, 0.225, 5);
    v.isVia = true;
    return v;
  }

  @Test
  void aTraceTurningInsideItsViaCountsStraightFromTheCentre() {
    // from the via's centre 0.18 back, then out along x: inside the via it counts as centre to edge
    List<double[]> line = List.of(new double[] {0, 0}, new double[] {-0.18, 0}, new double[] {5, 0});
    double plain = 0.18 + 5.18;
    double got = CadLength.of(List.of(1), Map.of(1, line), Map.of(1, 0), List.of(via(0, 0)));
    // centre to (0.225, 0) and on to (5, 0): 5
    assertEquals(5.0, got, 1e-9);
    assertEquals(plain - 0.36, got, 1e-9);
  }

  @Test
  void segmentsAreChainedWhereTwoMeetAndAStraightTraceIsItsLength() {
    Map<Integer, List<double[]>> lines =
        Map.of(1, List.of(new double[] {0, 0}, new double[] {3, 0}), 2, List.of(new double[] {3, 0}, new double[] {3, 4}));
    assertEquals(7.0, CadLength.of(List.of(1, 2), lines, Map.of(1, 0, 2, 0), List.of(via(0, 0))), 1e-9);
    // a via of the other layer does not count
    assertEquals(7.0, CadLength.of(List.of(1, 2), lines, Map.of(1, 1, 2, 1), List.of(onlyOn(via(0, 0), 0))), 1e-9);
  }

  private static Pad onlyOn(Pad p, int layer) {
    p.layers = java.util.Set.of(layer);
    return p;
  }
}
