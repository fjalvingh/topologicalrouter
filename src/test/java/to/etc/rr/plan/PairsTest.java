package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;

/** How far a pair runs as a pair ({@link Pairs#report}): coupled at its gap, together, apart. */
class PairsTest {
  /**
   * A board with the pair D_P / D_N (gap 0.2, nets 0 and 1, traces 0.2 wide), and the report of
   * the lines given (wire -> points; wire 1, 3, ... of net 0, wire 2, 4, ... of net 1), each on
   * the layer given.
   */
  static Pairs.Report report(List<List<double[]>> lines, List<Integer> layers) {
    Board board = Board.rectangle(40, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    board.pads.add(Pad.circle(0, 1, 1, 0.3, 0, "", Set.of(0), false));
    board.pairs = new ArrayList<>(List.of(new Pair("D", 0, 1, 0.2, 0.2, Double.NaN, Map.of())));
    Map<Integer, List<double[]>> byWire = new java.util.HashMap<>();
    Map<Integer, Integer> net = new java.util.HashMap<>();
    Map<Integer, Integer> layer = new java.util.HashMap<>();
    for (int i = 0; i < lines.size(); i++) {
      byWire.put(i + 1, lines.get(i));
      net.put(i + 1, i % 2);
      layer.put(i + 1, layers.get(i));
    }
    return Pairs.report(board, Map.of(), List.of(), List.of(), byWire, net, layer, List.of()).get(0);
  }

  static List<double[]> line(double x0, double y0, double x1, double y1) {
    return List.of(new double[] {x0, y0}, new double[] {x1, y1});
  }

  /** Two traces 10 mm long at the gap (0.4 mm centre to centre): all of both is coupled. */
  @Test
  void twoTracesAtTheGapAreCoupled() {
    Pairs.Report r = report(List.of(line(5, 5, 15, 5), line(5, 5.4, 15, 5.4)), List.of(0, 0));
    assertEquals(20.0, r.p().length() + r.n().length(), 1e-9);
    assertEquals(20.0, r.coupled(), 1e-6);
    assertEquals(20.0, r.together(), 1e-6);
    assertEquals(1.0, r.share(), 1e-9);
    assertTrue(r.pair().skewDefault());
    assertEquals(Pair.DEFAULT_SKEW, r.pair().skewLimit(), 0.0);
  }

  /**
   * 0.6 mm of copper between (more than 1.5 gaps, within 5): together, not coupled; on two layers,
   * or 2 mm apart: neither. Half the length at the gap and half away: half coupled.
   */
  @Test
  void apartOrOnAnotherLayerIsNotCoupled() {
    Pairs.Report near = report(List.of(line(5, 5, 15, 5), line(5, 5.8, 15, 5.8)), List.of(0, 0));
    assertEquals(0.0, near.coupled(), 1e-9);
    assertEquals(20.0, near.together(), 1e-6);
    Pairs.Report layers = report(List.of(line(5, 5, 15, 5), line(5, 5.4, 15, 5.4)), List.of(0, 1));
    assertEquals(0.0, layers.coupled() + layers.together(), 1e-9);
    Pairs.Report far = report(List.of(line(5, 5, 15, 5), line(5, 7.2, 15, 7.2)), List.of(0, 0));
    assertEquals(0.0, far.coupled() + far.together(), 1e-9);
    Pairs.Report half =
        report(
            List.of(line(5, 5, 15, 5), List.of(new double[] {5, 5.4}, new double[] {10, 5.4}, new double[] {10, 9}, new double[] {15, 9})),
            List.of(0, 0));
    // (5 mm of each beside the other, and where the second turns away the stretches within 1.5 gaps of
    // copper: net 0 0.3 mm past the corner, net 1 0.1 mm up from it)
    assertEquals(10.4, half.coupled(), 0.06);
  }
}
