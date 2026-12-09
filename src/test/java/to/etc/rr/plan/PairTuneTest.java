package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import to.etc.rr.board.Pair;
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

  /**
   * P turns back on itself: along y = 10 from x = 3 to 20, down to y = 9.3 and back to x = 3, N
   * above it at y = 10.4. Outward (away from N) points into the turn, and a pad under the way back
   * leaves that stretch no room. One bump of 0.5 mm would reach the way back (0.7 below); the
   * bumps stay a trace and its clearance from it, as their legs do from each other.
   */
  @Test
  void aBumpKeepsOffTheOtherStretchesOfItsOwnWire() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 11, 8.8, 20.0, 0.3, 2, 0.0, "X1-1", Set.of(0)));
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    lines.put(1, new ArrayList<>(List.of(new double[] {3, 10}, new double[] {20, 10}, new double[] {20, 9.3}, new double[] {3, 9.3})));
    lines.put(2, new ArrayList<>(List.of(new double[] {2, 10.4}, new double[] {20.4, 10.4})));
    Map<Integer, Integer> wireNet = Map.of(1, 0, 2, 1);
    Map<Integer, Integer> wireLayer = Map.of(1, 0, 2, 0);
    double added =
        PairTune.lengthen(board, 0, 1, 0.2, 0.2, 1.0, List.of(1), List.of(2), lines, wireNet, wireLayer, Map.of(), Map.of(), List.of());
    assertEquals(1.0, added, 1e-9);
    List<double[]> l = lines.get(1);
    assertTrue(l.size() > 4, "no bumps");
    LineString back = Geo.line(l.subList(l.size() - 2, l.size()));
    LineString bumps = Geo.line(l.subList(1, l.size() - 3));
    assertTrue(bumps.distance(back) >= 0.2 + 0.2 - 1e-6, "the bumps " + bumps.distance(back) + " from the way back");
  }

  /**
   * Another pair's wide net (5), not yet split, runs along y = 3: 0.8 wide (half-pitch 0.3, sides
   * 0.2), in its neck's core (x 2 to 8) 0.3 (0.1, 0.1). Copper of net 1, 0.1 wide along y = 2.4
   * from x = 3 to 7, has its edge at 2.45: 0.15 from the wide net drawn at its full width (edge at
   * 2.6) where 0.2 is asked, 0.4 from it as it was routed (edge at 2.85).
   */
  @Test
  void anotherPairsWideTraceCountsNarrowInItsNeck() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    PairNets.Neck k = new PairNets.Neck("NECK", Geo.box(1, 1, 9, 5), Geo.box(2, 2, 8, 4), null, 0.1, 0.1, 0.1);
    PairNets.Fat wide = new PairNets.Fat(new Pair("W", 6, 7), 5, null, null, 0.3, 0.2, 0.5, 0.4, 0.2, 0.2, Set.of(), 2, List.of(k));
    Map<Integer, List<double[]>> lines = Map.of(8, List.of(new double[] {0, 3.0}, new double[] {10, 3.0}));
    Map<Integer, Integer> wireNet = Map.of(8, 5);
    Map<Integer, Integer> wireLayer = Map.of(8, 0);
    Map<Integer, Double> widths = Map.of(8, 0.8);
    var ours = Geo.buffer(Geo.line(List.of(new double[] {3, 2.4}, new double[] {7, 2.4})), 0.05);
    assertFalse(PairTune.clear(board, ours, 1, 0, lines, wireNet, wireLayer, widths, Map.of(), Map.of(), List.of()));
    assertTrue(PairTune.clear(board, ours, 1, 0, lines, wireNet, wireLayer, widths, Map.of(5, wide), Map.of(), List.of()));
    // outside the core the wide net keeps its width: copper beside it at x = 8.5 to 9.5 is too near
    var beyond = Geo.buffer(Geo.line(List.of(new double[] {8.5, 2.4}, new double[] {9.5, 2.4})), 0.05);
    assertFalse(PairTune.clear(board, beyond, 1, 0, lines, wireNet, wireLayer, widths, Map.of(5, wide), Map.of(), List.of()));
  }

  /**
   * The spacing of a pair's two vias for a turn ({@code PairNets.viaTurn}): a number for every
   * pair, 0 where the two traces stand so far apart that the stub is clear at any spacing (there
   * the equation has no root; its square root gave no number, and the via no size).
   */
  @Test
  void theViasSpacingForATurnIsANumberForAWideGapToo() {
    // h 0.2, R 0.5: e^2 + 1.414 * 0.2 e + 0.04 = 0.25, e = 0.33816
    double e = PairNets.viaTurn(0.2, 0.5);
    assertEquals(0.33816, e, 1e-5);
    assertEquals(0.25, e * e + 2.0 * Math.sqrt(0.5) * 0.2 * e + 0.04, 1e-12);
    assertEquals(0.0, PairNets.viaTurn(1.0, 0.5), 0.0); // (h above R times the root of 2: no root)
  }
}
