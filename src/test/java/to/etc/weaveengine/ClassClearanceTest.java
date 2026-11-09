package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.io.Check;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.realize.Drc;

/**
 * Clearances per net class: two items of different nets keep the larger of their classes'
 * clearances apart, as KiCad checks it, and nets of a class that asks less route where the others
 * cannot.
 */
class ClassClearanceTest {
  @TempDir Path tmp;

  /** Default 0.15, net 1 in a class of 0.25. */
  private static Rules rules() {
    Rules rules = new Rules(0.2, 0.15);
    rules.netClearance.put(1, 0.25);
    return rules;
  }

  @Test
  void theRulesGiveEachNetItsClassAndEachPairTheLarger() {
    Rules rules = rules();
    assertEquals(0.15, rules.clearance(0), 1e-12);
    assertEquals(0.15, rules.clearance(-1), 1e-12); // no net: the default
    assertEquals(0.25, rules.clearance(1), 1e-12);
    assertEquals(0.15, rules.baseClearance(), 1e-12);
    assertEquals(0.25, rules.widestClearance(), 1e-12);
    assertEquals(0.10, rules.clearanceExtra(1), 1e-12);
    assertEquals(0.25, rules.between(0, 1), 1e-12);
    assertEquals(0.15, rules.between(0, 2), 1e-12);
    assertEquals(0.20, rules.against(0, 0.2), 1e-12);
    assertEquals(0.25, rules.against(1, 0.2), 1e-12);
    assertEquals(0.35, rules.pitch(), 1e-12); // the map is built for the base
    assertEquals(0.25, rules.apart(1, 0.0), 1e-12); // a pad of the class asks its clearance
    assertEquals(0.30, rules.apart(0, 0.3), 1e-12); // a local clearance that asks more
    assertEquals(0.25, rules.edgeClearanceOrDefault(), 1e-12); // none known: the largest

    Rules copy = rules.copy();
    copy.addMargin(0.01);
    assertEquals(0.16, copy.clearance(0), 1e-12);
    assertEquals(0.26, copy.clearance(1), 1e-12);
    assertEquals(0.25, rules.clearance(1), 1e-12); // the copy's own map
    assertEquals(0.31, copy.apart(0, 0.3), 1e-12);
    copy.setClearance(0.2);
    assertEquals(0.2, copy.clearance(1), 1e-12);
  }

  @Test
  void theDsnsClassesAreKeptPerNet() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    Rules rules = design.board.rules;
    assertEquals(0.15, rules.clearance, 1e-9); // kicad_default
    assertEquals(0.2, rules.widestClearance(), 1e-9);
    assertEquals(0.2, rules.clearance(design.netIds.get("+1V8")), 1e-9); // Power
    assertEquals(0.2, rules.clearance(design.netIds.get("/mpu/ETH_TRD0_N")), 1e-9); // DiffPair-100
    assertEquals(0.15, rules.clearance(design.netIds.get("/+15")), 1e-9); // kicad_default
  }

  @Test
  void theCheckOfTheRoutingKeepsTheLargerOfTwoClasses() {
    Rules rules = rules();
    Board board = Board.rectangle(20, 10, rules, null);
    board.pads.add(Pad.rect(0, 5, 5, 1, 1, 0)); // default
    board.pads.add(Pad.rect(1, 15, 5, 1, 1, 1)); // the class of 0.25
    double y = 5.5 + 0.1 + 0.2; // 0.2 from both pads' top edges, for a 0.2 mm trace
    Map<Integer, List<double[]>> lines =
        Map.of(
            10, List.of(new double[] {3, y}, new double[] {7, y}), // net 2 beside pad 0: clean
            11, List.of(new double[] {13, y}, new double[] {17, y})); // net 2 beside pad 1: not
    List<Drc.Violation> found = Drc.check(board, lines, Map.of(10, 2, 11, 2), 0);
    assertEquals(1, found.size(), found::toString);
    assertEquals(11, found.get(0).wires[0]);

    // A trace of the class keeps its clearance from a default pad too.
    found = Drc.check(board, Map.of(12, lines.get(10)), Map.of(12, 1), 0);
    assertEquals(1, found.size(), found::toString);

    // Two traces 0.2 apart: the larger of their classes.
    Map<Integer, List<double[]>> pair =
        Map.of(
            20, List.of(new double[] {3, 8}, new double[] {17, 8}),
            21, List.of(new double[] {3, 8 + 0.4}, new double[] {17, 8 + 0.4}));
    assertTrue(Drc.check(board, pair, Map.of(20, 0, 21, 2), 0).isEmpty());
    assertEquals(1, Drc.check(board, pair, Map.of(20, 1, 21, 2), 0).size());
  }

  @Test
  void theMeasureOfTheWrittenFileKeepsTheLargerOfTwoClasses() throws Exception {
    Path dsn = tmp.resolve("classes.dsn");
    Files.writeString(dsn, CLASSES_DSN, StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(dsn.toString());
    assertEquals(0.2, design.board.rules.clearance(design.netIds.get("B")), 1e-9);

    // 0.18 mm from the pad's edge: enough for a default pad, not for one of the class of 0.2.
    int y = 55000 + 1000 + 1800; // 0.1 um units: the pad's top, half the trace, the gap
    assertTrue(measure("C", 30000, 70000, y, "C", 30000, 70000, y + 3800).ok()); // and 0.18 apart
    assertFalse(measure("C", 130000, 170000, y, null, 0, 0, 0).ok()); // beside B's pad
    assertFalse(measure("B", 30000, 70000, y, null, 0, 0, 0).ok()); // B beside A's pad
    assertFalse(measure("C", 30000, 70000, y, "B", 30000, 70000, y + 3800).ok()); // B beside C
  }

  private Check.Measured measure(String n1, int x1, int x2, int y1, String n2, int u1, int u2, int y2)
      throws Exception {
    StringBuilder nets = new StringBuilder();
    nets.append(wire(n1, x1, x2, y1));
    if (n2 != null) {
      nets.append(wire(n2, u1, u2, y2));
    }
    Path ses = tmp.resolve("classes.ses");
    Files.writeString(
        ses,
        "(session \"classes\"\n  (base_design \"classes\")\n  (routes\n    (resolution um 10)\n"
            + "    (network_out\n"
            + nets
            + "    )\n  )\n)\n",
        StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(tmp.resolve("classes.dsn").toString());
    return Check.measure(design, ses.toString());
  }

  private static String wire(String net, int x1, int x2, int y) {
    return "      (net \"" + net + "\" (wire (path F.Cu 2000 " + x1 + " " + y + " " + x2 + " " + y + ")))\n";
  }

  /** Pads of nets A (default) and B (Power) 10 mm apart; net C, default, has none. */
  private static final String CLASSES_DSN =
      """
      (pcb classes
        (parser (host_cad weaveengine))
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal))
          (boundary (path pcb 0 20000 0 20000 10000 0 10000 0 0 20000 0))
          (rule (width 200) (clearance 150))
        )
        (placement
          (component IMG0 (place PA 5000 5000 front 0))
          (component IMG1 (place PB 15000 5000 front 0))
        )
        (library
          (image IMG0 (pin SQ 1 0 0))
          (image IMG1 (pin SQ 1 0 0))
          (padstack SQ (shape (polygon F.Cu 0 -500 -500 500 -500 500 500 -500 500 -500 -500)) (attach off))
        )
        (network
          (net A (pins PA-1))
          (net B (pins PB-1))
          (net C)
          (class kicad_default A C (rule (width 200) (clearance 150)))
          (class Power B (rule (width 200) (clearance 200)))
        )
        (wiring)
      )
      """;

  /**
   * A wall across the board with a gap of 0.6 mm: wide enough for a 0.2 mm trace at 0.15, not at
   * 0.25. The default net goes through, clean; the same net in the stricter class cannot.
   */
  @Test
  void aNetOfASmallerClearancePassesWhereAStricterOneCannot() {
    for (boolean strict : new boolean[] {false, true}) {
      Rules rules = new Rules(0.2, 0.15);
      if (strict) {
        rules.netClearance.put(0, 0.25);
      }
      rules.netClearance.put(7, 0.25); // a class no net here routes in: the base stays 0.15
      Board board = Board.rectangle(20, 10, rules, null);
      board.pads.add(Pad.circle(0, 2, 5, 0.4, 0));
      board.pads.add(Pad.circle(1, 18, 5, 0.4, 0));
      board.addKeepout(
          List.of(
              new double[] {9.5, -1},
              new double[] {10.5, -1},
              new double[] {10.5, 4.7},
              new double[] {9.5, 4.7}),
          null);
      board.addKeepout(
          List.of(
              new double[] {9.5, 5.3},
              new double[] {10.5, 5.3},
              new double[] {10.5, 11},
              new double[] {9.5, 11}),
          null);
      RoutingResult result = Router.routeBoard(board);
      assertEquals(strict ? 1 : 0, result.unrouted.size(), "strict " + strict);
      assertTrue(result.violations.isEmpty(), result.violations::toString);
    }
  }
}
