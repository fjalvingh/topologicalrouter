package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.LineString;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** The skew of a pair tuned by a meander on the shorter trace ({@link PairTune}). */
class PairTuneTest {
  /**
   * P (net 0) at y = 10 from x = 3 to 20, N (net 1) at y = 10.4 from x = 2 to 20: P is 1 mm short.
   * A pad of net 2 stands below P at x = 6 to 9, where a bump outward (down, away from N) would
   * run into it. P is lengthened by exactly 1 mm, its bumps down and clear of the pad and of N.
   */
  @Test
  void theShorterTraceGetsAMeanderWhereItHasRoom() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 7.5, 9.2, 3.0, 0.4, 2, 0.0, "X1-1", Set.of(0)));
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    Map<Integer, Integer> wireNet = new HashMap<>();
    Map<Integer, Integer> wireLayer = new HashMap<>();
    lines.put(1, new ArrayList<>(List.of(new double[] {3, 10}, new double[] {20, 10})));
    wireNet.put(1, 0);
    wireLayer.put(1, 0);
    lines.put(2, new ArrayList<>(List.of(new double[] {2, 10.4}, new double[] {20, 10.4})));
    wireNet.put(2, 1);
    wireLayer.put(2, 0);
    double before = PairTune.length(List.of(1), lines);
    double added =
        PairTune.lengthen(board, 0, 1, 0.2, 0.2, 1.0, List.of(1), List.of(2), lines, wireNet, wireLayer, Map.of(), Map.of(), List.of());
    assertEquals(1.0, added, 1e-9);
    assertEquals(before + 1.0, PairTune.length(List.of(1), lines), 1e-9);
    assertEquals(PairTune.length(List.of(2), lines), PairTune.length(List.of(1), lines), 1e-9);
    LineString p = Geo.line(lines.get(1));
    LineString n = Geo.line(lines.get(2));
    assertTrue(p.distance(n) >= 0.2 + 0.2 - 1e-6, "P to N " + p.distance(n));
    assertTrue(p.distance(board.pads.get(0).shape) >= 0.1 + 0.2 - 1e-3, "P to the pad " + p.distance(board.pads.get(0).shape));
    for (double[] q : lines.get(1)) {
      assertTrue(q[1] <= 10 + 1e-9, "a bump toward N");
    }
    assertTrue(lines.get(1).size() > 2, "no bumps");
    if (PairTune.ROUND) {
      // rounded: no turn between two pieces sharper than one piece of a quarter circle
      List<double[]> l = lines.get(1);
      for (int i = 1; i + 1 < l.size(); i++) {
        double a = Math.atan2(l.get(i)[1] - l.get(i - 1)[1], l.get(i)[0] - l.get(i - 1)[0]);
        double b = Math.atan2(l.get(i + 1)[1] - l.get(i)[1], l.get(i + 1)[0] - l.get(i)[0]);
        double turn = Math.abs(Math.IEEEremainder(b - a, 2 * Math.PI));
        assertTrue(turn <= Math.PI / 2 / PairTune.ARC_PIECES + 1e-6, "a sharp turn at " + l.get(i)[0] + ", " + l.get(i)[1] + ": " + Math.toDegrees(turn));
      }
    }
  }

  /** Where no stretch has room for the bumps, nothing changes. */
  @Test
  void withNoRoomNothingChanges() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    // a pad of net 2 the whole length below P, 0.25 mm from its copper: room for no bump of 0.1 mm or more
    board.pads.add(Pad.rect(0, 11, 9.5, 20.0, 0.3, 2, 0.0, "X1-1", Set.of(0)));
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    lines.put(1, new ArrayList<>(List.of(new double[] {3, 10}, new double[] {20, 10})));
    lines.put(2, new ArrayList<>(List.of(new double[] {2, 10.4}, new double[] {20, 10.4})));
    Map<Integer, Integer> wireNet = Map.of(1, 0, 2, 1);
    Map<Integer, Integer> wireLayer = Map.of(1, 0, 2, 0);
    double added =
        PairTune.lengthen(board, 0, 1, 0.2, 0.2, 1.0, List.of(1), List.of(2), lines, wireNet, wireLayer, Map.of(), Map.of(), List.of());
    assertEquals(0.0, added);
    assertEquals(2, lines.get(1).size());
  }
}
