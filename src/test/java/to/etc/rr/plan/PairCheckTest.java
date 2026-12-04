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
import to.etc.rr.board.Rules;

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
    return PairCheck.breaks(rules, ours, Set.of(1, 2), pads, List.of(), 1, lines, wireNet, wireLayer, Map.of(), Map.of(), Map.of(), Map.of(3, "X", 4, "Y"));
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
