package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** The last check of a differential pair's copper ({@link PairCheck}). */
class PairCheckTest {
  private static String check(double y, double width, Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireNet) {
    Rules rules = new Rules(0.2, 0.2);
    PairCheck.Copper ours = new PairCheck.Copper(rules);
    ours.line(List.of(new double[] {0, y}, new double[] {10, y}), 1, 0, width);
    List<Pad> pads = List.of(Pad.circle(0, 5, 0, 0.3, 3));
    Map<Integer, Integer> wireLayer = new LinkedHashMap<>();
    for (int w : lines.keySet()) {
      wireLayer.put(w, 0);
    }
    return PairCheck.breaks(rules, ours, Set.of(1, 2), pads, List.of(), 1, lines, wireNet, wireLayer, Map.of(), Map.of(), Map.of(), Map.of(3, "X", 4, "Y"), Map.of());
  }

  @Test
  void anotherPairsWideTraceCountsNarrowInItsNeck() {
    // another pair's wide net 5 along y = 3, 0.8 wide (half-pitch 0.3, sides 0.2), in its neck's
    // core (x 2 to 8) 0.3 (0.1, 0.1); ours 0.1 wide along y = 2.4 from x 3 to 7, its edge at 2.45
    Rules rules = new Rules(0.2, 0.2);
    PairCheck.Copper ours = new PairCheck.Copper(rules);
    ours.line(List.of(new double[] {3, 2.4}, new double[] {7, 2.4}), 1, 0, 0.1);
    PairNets.Neck k = new PairNets.Neck("NECK", Geo.box(1, 1, 9, 5), Geo.box(2, 2, 8, 4), null, 0.1, 0.1, 0.1);
    PairNets.Fat wide = new PairNets.Fat(new Pair("W", 6, 7), 5, null, null, 0.3, 0.2, 0.5, 0.4, 0.2, 0.2, Set.of(), 2, List.of(k));
    Map<Integer, List<double[]>> lines = Map.of(8, List.of(new double[] {0, 3.0}, new double[] {10, 3.0}));
    Map<Integer, Integer> wireNet = Map.of(8, 5);
    Map<Integer, Integer> wireLayer = Map.of(8, 0);
    Map<Integer, Double> widths = Map.of(8, 0.8);
    // at its full width its edge is at 2.6, 0.15 from ours
    String why = PairCheck.breaks(rules, ours, Set.of(1, 2), List.of(), List.of(), 1, lines, wireNet, wireLayer, widths, Map.of(), Map.of(), Map.of(), Map.of());
    assertNotNull(why);
    assertTrue(why.contains("0.1500 mm from a trace of ?"), why);
    // as it was routed, narrow in the core: its edge at 2.85, 0.4 from ours
    assertNull(PairCheck.breaks(rules, ours, Set.of(1, 2), List.of(), List.of(), 1, lines, wireNet, wireLayer, widths, Map.of(), Map.of(), Map.of(), Map.of(5, wide)));
  }

  @Test
  void copperAsDrawnMustKeepTheClearanceFromAPad() {
    // a trace 0.2 wide along y = 0.6: its edge 0.2 from the pad's (radius 0.3), as the rule asks
    assertNull(check(0.6, 0.2, Map.of(), Map.of()));
    // drawn 0.3 wide it comes 0.15 near
    String why = check(0.6, 0.3, Map.of(), Map.of());
    assertNotNull(why);
    assertTrue(why.contains("0.1500 mm from pad"), why);
  }

  @Test
  void copperMustKeepTheClearanceFromAnotherNetsTraceButNotItsOwn() {
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    lines.put(7, List.of(new double[] {0, 3.0}, new double[] {10, 3.0}));
    Map<Integer, Integer> wireNet = new LinkedHashMap<>();
    wireNet.put(7, 4);
    // 3.0 - 2.7 = 0.3 between centres, 0.1 between the copper of two 0.2 traces
    assertNotNull(check(2.7, 0.2, lines, wireNet));
    wireNet.put(7, 2); // (the pair's other net: not this check's)
    assertNull(check(2.7, 0.2, lines, wireNet));
  }
}
