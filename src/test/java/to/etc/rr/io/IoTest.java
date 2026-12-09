package to.etc.rr.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import to.etc.rr.bench.Generators;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.Num;

/**
 * Reading and writing: the DSN, the session, what a KiCad board and its rules add, and the check
 * of a session against its DSN.
 *
 * <p>The tests that need the router, the command line or the settings are at the end.
 */
class IoTest {
  static final String KICAD_STYLE =
      """
      (pcb demo.dsn
        (parser (string_quote ") (space_in_quoted_tokens on) (host_cad "KiCad's Pcbnew"))
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal) (property (index 0)))
          (layer B.Cu (type signal) (property (index 1)))
          (boundary (path pcb 0  0 0  20000 0  20000 -10000  0 -10000  0 0))
          (keepout "" (rect F.Cu 9000 -6000 11000 -4000))
          (via "Via[0-1]_800:400_um")
          (rule (width 250) (clearance 200.1) (clearance 50 (type smd_smd)))
        )
        (placement
          (component R_0805 (place R1 5000 -5000 front 0 (PN 10k)) (place R2 15000 -5000 front 90))
          (component TP (place TP1 10000 -8000 back 0))
        )
        (library
          (image R_0805 (pin Rect[T]Pad_1000x1300_um 1 -900 0) (pin Rect[T]Pad_1000x1300_um 2 900 0))
          (image TP (pin Round[A]Pad_1500_um 1 0 0))
          (padstack Round[A]Pad_1500_um (shape (circle F.Cu 1500)) (shape (circle B.Cu 1500)) (attach off))
          (padstack Rect[T]Pad_1000x1300_um (shape (rect F.Cu -500 -650 500 650)) (attach off))
        )
        (network
          (net "Net-(R1-Pad2)" (pins R1-2 R2-1))
          (net GND (pins R1-1 TP1-1 R2-2))
          (class kicad_default "" GND "Net-(R1-Pad2)" (circuit (use_via Via[0-1]_800:400_um)) (rule (width 250) (clearance 200.1)))
        )
        (wiring)
      )
      """;

  @TempDir Path tmp;

  private Design load(String name, String text) throws Exception {
    Path path = tmp.resolve(name);
    Files.writeString(path, text, StandardCharsets.UTF_8);
    return Dsn.readDsn(path.toString());
  }

  private static double r3(double v) {
    return Math.rint(v * 1000) / 1000.0;
  }

  private static Map<String, Pad> byName(Board board) {
    Map<String, Pad> out = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      out.put(p.name, p);
    }
    return out;
  }

  @Test
  void sexprReader() {
    assertEquals(
        List.of("a", List.of("b", "c d", "1"), "e"), Dsn.parseSexpr("(a (b \"c d\" 1) e)"));
  }

  /**
   * Of a boundary on "pcb" (the area the design lies in) and one on "signal" (where traces may
   * go), the second is the board, whichever is larger: blinkSP1 is a hexagon in a rectangle.
   */
  @Test
  void signalBoundaryIsTheBoard() throws Exception {
    String both =
        KICAD_STYLE.replace(
            "(boundary (path pcb 0  0 0  20000 0  20000 -10000  0 -10000  0 0))",
            "(boundary (rect pcb -5000 -15000 25000 5000))\n"
                + "(boundary (polygon signal 0  0 0  20000 0  20000 -10000  0 -10000  0 0))");
    assertTrue(both.contains("(boundary (rect pcb"));
    assertArrayEquals(
        new double[] {0.0, -10.0, 20.0, 0.0}, Geo.bounds(load("both.dsn", both).board.outline));
    Board blink = Dsn.readDsn("boards/blinkSP1.dsn").board;
    assertEquals(2.0 * 787.402 * 0.0254, Geo.bounds(blink.outline)[2] - Geo.bounds(blink.outline)[0], 1e-6);
    assertEquals(6, blink.outline.getNumPoints() - 1);
  }

  @Test
  void readKicadStyleDsn() throws Exception {
    Design design = load("demo.dsn", KICAD_STYLE);
    Board board = design.board;
    assertEquals(List.of("F.Cu", "B.Cu"), board.layers);
    assertTrue(
        design.viaPadstack.equals("Via[0-1]_800:400_um") || design.viaPadstack.isEmpty());
    assertTrue(Math.abs(board.rules.traceWidth - 0.25) < 1e-9);
    assertTrue(Math.abs(board.rules.clearance - 0.2001) < 1e-9);
    assertArrayEquals(new double[] {0.0, -10.0, 20.0, 0.0}, Geo.bounds(board.outline));
    Map<String, Pad> pads = byName(board);
    assertEquals(Set.of("R1-1", "R1-2", "R2-1", "R2-2", "TP1-1"), pads.keySet());
    assertEquals(4.1, r3(pads.get("R1-1").centre()[0]));
    assertEquals(-5.0, r3(pads.get("R1-1").centre()[1]));
    assertEquals(15.0, r3(pads.get("R2-2").centre()[0])); // rotated 90 degrees
    assertEquals(-4.1, r3(pads.get("R2-2").centre()[1]));
    double[] b = Geo.bounds(pads.get("R2-2").shape);
    assertEquals(1.3, r3(b[2] - b[0]));
    assertEquals(1.0, r3(b[3] - b[1]));
    int net = design.netIds.get("Net-(R1-Pad2)");
    assertEquals(net, pads.get("R1-2").netId);
    assertEquals(net, pads.get("R2-1").netId);
    assertEquals(3, board.nets().get(design.netIds.get("GND")).size());
    assertEquals(1, board.obstacles.size());
    // SMD pads are on the front only; the through-hole test point (placed on the back) is on both.
    assertEquals(Set.of(0), pads.get("R1-1").layers);
    assertNull(pads.get("TP1-1").layers);
    assertEquals(0.75, pads.get("TP1-1").radius);
    assertNull(pads.get("R1-1").radius);
    Design back = Dsn.readDsn(tmp.resolve("demo.dsn").toString(), List.of("B.Cu"));
    assertEquals(Set.of("TP1-1"), byName(back.board).keySet());
    assertEquals(Set.of(), board.powerLayers);
  }

  /** A layer of type power is a plane's: the board says which of its layers they are. */
  @Test
  void powerLayersAreReadAsSuch() throws Exception {
    String four =
        KICAD_STYLE.replace(
            "(layer B.Cu (type signal) (property (index 1)))",
            "(layer GND (type power) (property (index 1)))\n"
                + "(layer PWR\n (type power)\n (property (index 2)))\n"
                + "(layer B.Cu (type signal) (property (index 3)))");
    Board board = load("four.dsn", four).board;
    assertEquals(List.of("F.Cu", "GND", "PWR", "B.Cu"), board.layers);
    assertEquals(Set.of(1, 2), board.powerLayers);
    assertTrue(board.traces(0) && !board.traces(1) && !board.traces(2) && board.traces(3));
    // (the index is the one among the layers used)
    Board some =
        Dsn.readDsn(tmp.resolve("four.dsn").toString(), List.of("F.Cu", "PWR", "B.Cu")).board;
    assertEquals(Set.of(1), some.powerLayers);
  }

  /**
   * An area that forbids vias only is written once for each of its layers: it is one area, and no
   * obstacle to traces.
   */
  @Test
  void viaKeepoutsAreRead() throws Exception {
    Board plain = load("plain.dsn", KICAD_STYLE).board;
    assertTrue(plain.viaKeepouts.isEmpty());
    String with =
        KICAD_STYLE.replace(
            "(via \"Via[0-1]_800:400_um\")",
            "(via_keepout \"\" (polygon F.Cu 0  2000 -1000  8000 -1000  8000 -3000  2000 -3000  2000 -1000))\n"
                + "(via_keepout \"\" (polygon B.Cu 0  2000 -1000  8000 -1000  8000 -3000  2000 -3000  2000 -1000))\n"
                + "(via \"Via[0-1]_800:400_um\")");
    assertTrue(with.contains("via_keepout"));
    Board board = load("novias.dsn", with).board;
    assertEquals(1, board.viaKeepouts.size());
    assertArrayEquals(new double[] {2, -3, 8, -1}, Geo.bounds(board.viaKeepouts.get(0)), 1e-9);
    assertEquals(plain.obstacles.size(), board.obstacles.size());
    assertEquals(6.6 * 2.6, board.noVias(0.3).getEnvelopeInternal().getArea(), 1e-9);
  }

  /**
   * An area that forbids traces and not vias (KiCad 10's {@code wire_keepout}; CPArti has one under
   * its crystal) was not read at all, and traces were routed through it. On a layer traces are
   * routed on it is a keepout; on a power-plane layer, where no trace is routed, it is kept apart
   * and keeps no via out.
   */
  @Test
  void wireKeepoutsAreRead() throws Exception {
    Board plain = load("plain.dsn", KICAD_STYLE).board;
    String area = "(polygon B.Cu 0  2000 -1000  8000 -1000  8000 -3000  2000 -3000  2000 -1000))\n";
    String with =
        KICAD_STYLE.replace(
            "(via \"Via[0-1]_800:400_um\")",
            "(wire_keepout \"\" " + area + "(via \"Via[0-1]_800:400_um\")");
    assertTrue(with.contains("wire_keepout"));
    Board board = load("notraces.dsn", with).board;
    assertEquals(plain.obstacles.size() + 1, board.obstacles.size());
    Obstacle got = board.obstacles.get(board.obstacles.size() - 1);
    assertEquals(-1, got.netId);
    assertEquals(Set.of(1), got.layers);
    assertArrayEquals(new double[] {2, -3, 8, -1}, Geo.bounds(got.shape), 1e-9);
    assertEquals(1, board.traceKeepouts);
    assertTrue(got.tracesOnly); // (vias pass: T25)
    assertTrue(board.planeTraceKeepouts.isEmpty());
    // the same area on a power-plane layer: no obstacle, kept apart
    Board planes =
        load("planes.dsn", with.replace("(layer B.Cu (type signal)", "(layer B.Cu (type power)")).board;
    assertEquals(Set.of(1), planes.powerLayers);
    assertEquals(plain.obstacles.size(), planes.obstacles.size());
    assertEquals(0, planes.traceKeepouts);
    assertEquals(1, planes.planeTraceKeepouts.size());
    assertEquals(Set.of(1), planes.planeTraceKeepouts.get(0).layers);
    assertTrue(planes.planeTraceKeepouts.get(0).tracesOnly);
  }

  @Test
  void dsnRoundTrip() throws Exception {
    Board board = Generators.channel(6, 8);
    board.addKeepout(
        List.of(new double[] {1, 1}, new double[] {2, 1}, new double[] {2, 2}, new double[] {1, 2}),
        null);
    String path = tmp.resolve("board.dsn").toString();
    Dsn.writeDsn(board, path);
    // (the pads as the file gives them: a round trip compares them with what was written)
    Board again = Dsn.readDsn(path, null, false, Pad.FLAT_ON_AXES).board;
    assertTrue(Math.abs(again.rules.traceWidth - board.rules.traceWidth) < 1e-9);
    assertTrue(Geo.symDifference(again.outline, board.outline).getArea() < 1e-6);
    assertEquals(1, again.obstacles.size());
    Map<String, Pad> names = byName(again);
    for (Pad pad : board.pads) {
      Pad twin = names.get("P" + pad.padId + "-1");
      assertTrue(Geo.symDifference(pad.shape, twin.shape).getArea() < 1e-6);
    }
    BiFunction<Board, BiFunction<Board, Integer, String>, Set<Set<String>>> partner =
        (b, key) -> {
          Set<Set<String>> out = new HashSet<>();
          for (List<Integer> ps : b.nets().values()) {
            Set<String> s = new HashSet<>();
            for (int p : ps) {
              s.add(key.apply(b, p));
            }
            out.add(s);
          }
          return out;
        };
    Set<Set<String>> original = partner.apply(board, (b, p) -> "P" + p + "-1");
    Set<Set<String>> reread = partner.apply(again, (b, p) -> b.pad(p).name);
    assertEquals(original, reread);
  }

  /** A hand-made routing (these tests need no router). */
  record Routing(
      Board board,
      Map<Integer, List<double[]>> polylines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Pad> vias,
      Map<Integer, List<List<double[]>>> teardrops)
      implements Ses.Routed {}

  /**
   * KiCad writes UTF-8 (net names like "I_5µA" or "Ω_SENSE" are common). Read and written as UTF-8
   * whatever the platform's own encoding (cp1252 on Windows), the name reaches the SES as it was.
   */
  @Test
  void aNetNameBeyondAscii() throws Exception {
    Design design =
        load("b.dsn", KICAD_STYLE.replace("\"Net-(R1-Pad2)\"", "\"I_5µA→Ω\""));
    assertTrue(design.netIds.containsKey("I_5µA→Ω"));
    Map<String, Pad> pads = byName(design.board);
    int net = design.netIds.get("I_5µA→Ω");
    Routing routing =
        new Routing(
            design.board,
            Map.of(0, List.of(pads.get("R1-2").centre(), pads.get("R2-1").centre())),
            Map.of(0, net),
            Map.of(0, 0),
            List.of(),
            Map.of());
    Path ses = tmp.resolve("b.ses");
    Ses.writeSes(design, routing, ses.toString());
    assertTrue(Files.readString(ses, StandardCharsets.UTF_8).contains("I_5µA→Ω"));
  }

  /**
   * KiCad lets a layer be renamed ("In1(GND).Cu", as on CPArti). Written bare, the parentheses
   * open a list: the session's via padstack could not be read back, nor imported by KiCad. Such a
   * name is quoted; a plain name stays bare, as KiCad writes it.
   */
  @Test
  void aLayerNameWithParentheses() throws Exception {
    Design design = load("b.dsn", KICAD_STYLE.replace("B.Cu", "\"B(GND).Cu\""));
    assertEquals(List.of("F.Cu", "B(GND).Cu"), design.board.layers);
    Map<String, Pad> pads = byName(design.board);
    int net = design.netIds.get("Net-(R1-Pad2)");
    Routing routing =
        new Routing(
            design.board,
            Map.of(
                0, List.of(pads.get("R1-2").centre(), pads.get("R2-1").centre()),
                1, List.of(pads.get("R1-2").centre(), pads.get("R2-1").centre())),
            Map.of(0, net, 1, net),
            Map.of(0, 0, 1, 1),
            List.of(Pad.circle(900, 10.0, -5.0, 0.4, net)),
            Map.of());
    Path ses = tmp.resolve("b.ses");
    Ses.writeSes(design, routing, ses.toString());
    String text = Files.readString(ses, StandardCharsets.UTF_8);
    assertTrue(text.contains("(circle F.Cu ") && text.contains("(circle \"B(GND).Cu\" "), text);
    Check.Session read = Check.readSession(ses.toString());
    assertEquals(
        java.util.Set.of("F.Cu", "B(GND).Cu"),
        read.wires().stream().map(Check.Wire::layer).collect(java.util.stream.Collectors.toSet()));
    assertEquals(1, read.vias().size());
    assertTrue(read.vias().get(0).diameter() > 0.0); // read from the padstack's circles
  }

  /**
   * KiCad writes every zone as a plane, teardrops too (zones since KiCad 7). A net is left to its
   * pour only if the plane spreads over two of its pads and is larger than they are; a teardrop at
   * one pad leaves the net to be routed.
   */
  @Test
  void aPourIsLeftToItselfAndATeardropIsNot() throws Exception {
    String teardrop = "(plane GND (polygon F.Cu 0  4500 -5600  5200 -5000  4500 -4400))";
    String pour = "(plane GND (polygon B.Cu 0  0 0  20000 0  20000 -10000  0 -10000))";
    Map<String, Boolean> found = new LinkedHashMap<>();
    String[][] cases = {{"teardrop", teardrop}, {"pour", pour}, {"both", teardrop + " " + pour}};
    for (String[] c : cases) {
      Design design =
          load(
              c[0] + ".dsn",
              KICAD_STYLE.replace(
                  "    (via \"Via[0-1]_800:400_um\")",
                  "    " + c[1] + "\n    (via \"Via[0-1]_800:400_um\")"));
      found.put(c[0], design.board.planeNets.contains(design.netIds.get("GND")));
    }
    assertEquals(Map.of("teardrop", false, "pour", true, "both", true), found);
  }

  /** KiCad writes a pin of a reference containing '-' as "Out-I"-1. */
  @Test
  void joinedQuotedPinReferences() {
    assertEquals(
        List.of("pins", "Out-I-1", "D6-11-2", "D7-1", "/In 4"),
        Dsn.parseSexpr("(pins \"Out-I\"-1 \"D6-11\"-2 D7-1 \"/In 4\")"));
  }

  @Test
  void netClassWidthsAndTypedClearance() throws Exception {
    String text =
        KICAD_STYLE
            .replace(
                "(class kicad_default \"\" GND \"Net-(R1-Pad2)\"",
                "(class kicad_default \"\" \"Net-(R1-Pad2)\"")
            .replace(
                "  (wiring)",
                "    (class Power GND (rule (width 500) (clearance 200.1)))\n  (wiring)");
    // the extra class has to sit inside (network ...): move the closing parenthesis
    text =
        text.replace(
                "(rule (width 250) (clearance 200.1)))\n  )\n    (class Power",
                "(rule (width 250) (clearance 200.1)))\n    (class Power")
            .replace("(clearance 200.1)))\n  (wiring)", "(clearance 200.1)))\n  )\n  (wiring)");
    Design design = load("classes.dsn", text);
    Rules rules = design.board.rules;
    int gnd = design.netIds.get("GND");
    assertEquals(Map.of(gnd, 0.5), rules.netWidth);
    assertEquals(0.5, rules.width(gnd));
    assertEquals(0.25, rules.width(design.netIds.get("Net-(R1-Pad2)")));
    assertTrue(Math.abs(rules.clearance - 0.2001) < 1e-9); // the 50 um smd_smd clearance is ignored
    assertEquals(0.25, rules.baseWidth());
    assertTrue(Math.abs(rules.extra(gnd) - 0.125) < 1e-9);
  }

  /**
   * Two nets whose names differ only in a trailing _P/_N or +/- are a differential pair, as KiCad
   * takes them; a net with no partner is none, whatever its name ends in.
   */
  @Test
  void pairsAreKnownByTheNamesOfTheirNets() {
    Map<Integer, String> names = new LinkedHashMap<>();
    String[] all = {
      "GND", "/usb/D-", "PCIE_TX_N", "/usb/D+", "PCIE_PERST_N", "PCIE_TX_P", "/level/F1OFF_N",
      "clk_p", "clk_n", "_P", "_N", "+", "-", "RX_P", "RX_Q", "/eth/TRD0_P", "/eth/TRD1_N",
      "/eth/TRD0_N"
    };
    for (int i = 0; i < all.length; i++) {
      names.put(i, all[i]);
    }
    List<Pair> pairs = Pair.named(names);
    // (in the order of their positive nets; the case is as written; an ending alone is no name)
    assertEquals(
        List.of("/usb/D:3:1", "PCIE_TX:5:2", "/eth/TRD0:15:17"),
        pairs.stream().map(p -> p.name() + ":" + p.p() + ":" + p.n()).toList());
    for (Pair p : pairs) { // nothing but the names is known
      assertTrue(Double.isNaN(p.gap()) && Double.isNaN(p.width()) && Double.isNaN(p.skew()));
      assertTrue(p.areaGap().isEmpty());
    }
    assertTrue(Pair.named(Map.of(0, "A_P", 1, "B_N")).isEmpty());
    assertEquals(
        "3 differential pairs (WARNING: none has a skew limit in the input, the default 0.13 mm is"
            + " taken): not routed as pairs, each net by itself; reported on after the routing",
        to.etc.rr.cli.Cli.pairsNote(pairs));
    assertEquals("", to.etc.rr.cli.Cli.pairsNote(List.of()));
  }

  /**
   * The omnibone mainboard's nine pairs, and what its project and custom rules ask of them: the gap
   * and width of their net class, the gap of the neck-down rule inside its four rule areas, and
   * the skew limits, which go by the nets' names.
   */
  @Test
  void theMainboardsPairsAndWhatItsRulesAskOfThem() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    List<Pair> pairs = design.board.pairs;
    assertEquals(
        new TreeSet<>(
            List.of(
                "/mpu/ETH_TRD0",
                "/mpu/ETH_TRD1",
                "/mpu/ETH_TRD2",
                "/mpu/ETH_TRD3",
                "/mpu/MPU_PCIE_CLK",
                "/mpu/MPU_PCIE_RX",
                "PCIE_FPGA_TX",
                "PCIE_MPU_TX",
                "PCIE_REFCLK")),
        new TreeSet<>(pairs.stream().map(Pair::name).toList()));
    assertEquals(9, pairs.size());
    Set<Integer> paired = new HashSet<>();
    for (Pair p : pairs) {
      assertEquals(p.name() + "_P", design.board.netNames.get(p.p()));
      assertEquals(p.name() + "_N", design.board.netNames.get(p.n()));
      assertEquals("DiffPair-100", design.board.rules.netClass.get(p.p()));
      paired.add(p.p());
      paired.add(p.n());
      assertEquals(0.203, p.gap(), 1e-12);
      assertEquals(0.205, p.width(), 1e-12);
      assertEquals(
          List.of("NECK_M1_ETH", "NECK_M1_PCIE", "NECK_U1", "NECK_JACK"),
          List.copyOf(p.areaGap().keySet()));
      for (double gap : p.areaGap().values()) {
        assertEquals(0.1, gap, 1e-12);
      }
      assertEquals(p.name().startsWith("/mpu/ETH_TRD") ? 0.15 : 0.13, p.skew(), 1e-12, p.name());
    }
    for (String alone : List.of("PCIE_PERST_N", "/level/F1OFF_N", "/level/FCPU_SET_N")) {
      assertFalse(paired.contains(design.netIds.get(alone)), alone);
    }
    assertEquals(
        "9 differential pairs (gap 0.203 mm, 0.1 mm in 4 rule areas; width 0.205 mm; skew limit"
            + " 0.13 to 0.15 mm): not routed as pairs, each net by itself; reported on after"
            + " the routing",
        to.etc.rr.cli.Cli.pairsNote(pairs));
    assertTrue(
        design.kicad.contains(
            "what 9 differential pairs ask (gap, width, skew limit) from their net classes and 3"
                + " custom rules (Diff-pair neck-down at the pins, PCIe intra-pair skew, Ethernet"
                + " intra-pair skew)"),
        design.kicad);
    // The rules that are read for the pairs are no local rules: those are as they were.
    assertTrue(design.kicad.contains("6 custom rules for clearances and track widths"), design.kicad);
    List<Dru.Rule> rules =
        Dru.parse(Files.readString(Path.of("boards-large/omnibone-mainboard.kicad_dru")));
    Dru.Rule skew = rules.stream().filter(r -> r.name().equals("PCIe intra-pair skew")).findFirst().get();
    assertEquals(List.of("skew within_diff_pairs"), skew.flags());
    assertEquals(0.13, skew.constraints().get("skew").max(), 1e-12);
  }

  /**
   * A DSN alone gives the pairs by name and nothing of their rules; routed from the command line,
   * the pairs are said with the rules and each is reported on after the routing.
   */
  @Test
  void theCommandLineReportsOnThePairsOfADsn() throws Exception {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    String[] names = {"/a/TX_P", "/a/TX_N", "CLK+", "CLK-", "RESET_N"};
    double[] ys = {3, 6, 9, 12, 15};
    for (int i = 0; i < names.length; i++) {
      board.netNames.put(i, names[i]);
      board.pads.add(Pad.circle(i, 5, ys[i], 0.5, i));
      board.pads.add(Pad.circle(10 + i, i == 3 ? 20 : 25, ys[i], 0.5, i));
    }
    String dsn = tmp.resolve("pairs.dsn").toString();
    Dsn.writeDsn(board, dsn);
    Design design = Dsn.readDsn(dsn);
    assertEquals(
        List.of("/a/TX", "CLK"), design.board.pairs.stream().map(Pair::name).toList());
    for (Pair p : design.board.pairs) {
      assertEquals(p.name().equals("CLK") ? "CLK+" : "/a/TX_P", design.board.netNames.get(p.p()));
      assertTrue(Double.isNaN(p.gap()) && Double.isNaN(p.width()) && Double.isNaN(p.skew()));
    }
    Ran ran = cli(dsn, "--quiet", "--workers", "1", "-o", tmp.resolve("pairs.ses").toString());
    assertEquals(0, ran.status(), ran.out() + ran.err());
    assertTrue(
        ran.out().contains("\n2 differential pairs (WARNING: none has a skew limit in the input, the default 0.13 mm is taken): not routed as pairs"),
        ran.out());
    assertTrue(
        ran.out().contains("\n  differential pairs, each net routed by itself:\n    /a/TX: P 20.000 mm on ")
            && ran.out().contains("\n    CLK: P 20.000 mm on ")
            && ran.out().contains("; N 15.000 mm on "),
        ran.out());
    Matcher m = Pattern.compile("CLK: .*; lengths differ by (\\S+) mm").matcher(ran.out());
    assertTrue(m.find(), ran.out());
    assertEquals(5.0, Double.parseDouble(m.group(1)), 1e-3);
  }

  /** The first half of test_kicad_project_rules (the second needs the CLI). */
  @Test
  void kicadProjectRules() throws Exception {
    Path pro = tmp.resolve("b.kicad_pro");
    Files.writeString(
        pro,
        "{\"board\": {\"design_settings\": {\"rules\": {\"min_copper_edge_clearance\": 0.5,"
            + " \"min_hole_clearance\": 0.25}}}}",
        StandardCharsets.UTF_8);
    assertEquals(
        Map.of(
            "edge_clearance", 0.5, "hole_clearance", 0.25, "min_clearance", 0.0, "min_track_width",
            0.0),
        Check.kicadProjectRules(pro.toString()));
  }

  /** Part outlines, references and values come from the DSN, for display and selection. */
  @Test
  void componentsOutlinesAndValuesAreRead() throws Exception {
    String text =
        KICAD_STYLE.replace(
            "(image R_0805 (pin",
            "(image R_0805 (outline (path signal 100 -1000 -500 1000 -500)) (outline (rect signal"
                + " -1000 -500 1000 500)) (pin");
    Board board = load("parts.dsn", text).board;
    Map<String, to.etc.rr.board.Component> parts = new LinkedHashMap<>();
    for (var c : board.components) {
      parts.put(c.reference, c);
    }
    assertEquals(Set.of("R1", "R2", "TP1"), parts.keySet());
    var r1 = parts.get("R1");
    var r2 = parts.get("R2");
    assertEquals("10k", r1.value);
    assertEquals("", r2.value);
    assertEquals("R_0805", r1.footprint);
    assertEquals("front", r1.side);
    List<String> names = new ArrayList<>();
    for (int i : r1.pads) {
      names.add(board.pads.get(i).name);
    }
    assertEquals(List.of("R1-1", "R1-2"), names);
    // 2 x 1 mm about (5, -5)
    assertArrayEquals(new double[] {4.0, -5.5, 6.0, -4.5}, round3(r1.bounds()));
    // the same, turned 90 degrees
    assertArrayEquals(new double[] {14.5, -6.0, 15.5, -4.0}, round3(r2.bounds()));
    assertEquals(2, r1.outlines.size());
    assertTrue(parts.get("TP1").outlines.isEmpty());
  }

  private static double[] round3(double[] v) {
    double[] out = new double[v.length];
    for (int i = 0; i < v.length; i++) {
      out[i] = r3(v[i]);
    }
    return out;
  }

  /** {@code text} with every (name ...) list removed. */
  static String without(String text, String name) {
    StringBuilder out = new StringBuilder();
    Pattern p = Pattern.compile("\\(" + name + "\\s");
    int i = 0;
    while (true) {
      Matcher found = p.matcher(text);
      if (!found.find(i)) {
        break;
      }
      int start = found.start();
      int depth = 0;
      int j = start;
      while (true) {
        char c = text.charAt(j);
        depth += c == '(' ? 1 : c == ')' ? -1 : 0;
        j++;
        if (depth == 0) {
          break;
        }
      }
      out.append(text, i, start);
      i = j;
    }
    return out + text.substring(i);
  }

  /**
   * A DSN need not carry rules; each missing value is defaulted on its own and reported. (The
   * part on Settings: {@link #aRuleSetInTheSettingsIsNotReportedAsDefaulted}.)
   */
  @Test
  void missingRulesTakeDefaults() throws Exception {
    // KICAD_STYLE names a via padstack its library does not define: the via size is defaulted.
    assertEquals(
        Set.of("via_diameter", "via_drill"), load("board.dsn", KICAD_STYLE).defaulted.keySet());
    String complete =
        KICAD_STYLE.replaceFirst(
            Pattern.quote("    (padstack Round"),
            Matcher.quoteReplacement(
                "    (padstack \"Via[0-1]_800:400_um\" (shape (circle F.Cu 800)) "
                    + "(shape (circle B.Cu 800)) (attach off))\n    (padstack Round"));
    Design full = load("board.dsn", complete);
    assertTrue(full.defaulted.isEmpty());
    assertEquals(0.8, full.board.rules.viaDiameter);
    assertEquals(0.4, full.board.rules.viaDrill);
    Design bare = load("board.dsn", without(without(KICAD_STYLE, "rule"), "via"));
    Rules rules = bare.board.rules;
    assertEquals(0.2, rules.traceWidth);
    assertEquals(0.2, rules.clearance);
    assertEquals(0.6, rules.viaDiameter);
    assertEquals(0.3, rules.viaDrill);
    assertEquals(
        Set.of("trace_width", "clearance", "via_diameter", "via_drill"), bare.defaulted.keySet());
    assertEquals(full.board.pads.size(), bare.board.pads.size());
    // (the messages, word for word)
    assertEquals("trace width 0.2 mm", bare.defaulted.get("trace_width"));
    assertEquals("clearance 0.2 mm", bare.defaulted.get("clearance"));
    assertEquals("via diameter 0.6 mm", bare.defaulted.get("via_diameter"));
    assertEquals("via drill 0.3 mm", bare.defaulted.get("via_drill"));
    Design widthOnly = load("board.dsn", without(complete, "clearance"));
    assertEquals(Set.of("clearance"), widthOnly.defaulted.keySet());
    assertEquals(full.board.rules.traceWidth, widthOnly.board.rules.traceWidth);
    Design clearanceOnly = load("board.dsn", without(complete, "width"));
    assertEquals(Set.of("trace_width"), clearanceOnly.defaulted.keySet());
    assertEquals(full.board.rules.clearance, clearanceOnly.board.rules.clearance);
    // What cannot be assumed is still refused, readably.
    for (String name : new String[] {"boundary", "layer", "structure"}) {
      IllegalArgumentException e =
          assertThrows(
              IllegalArgumentException.class, () -> load("board.dsn", without(KICAD_STYLE, name)));
      assertTrue(e.getMessage().contains("DSN has no"), e.getMessage());
    }
  }

  static final String KICAD_CUTOUT =
      """
      (pcb cut.dsn
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal)) (layer B.Cu (type signal))
          (boundary (path pcb 0  0 0  30000 0  30000 -20000  0 -20000  0 0))
          (keepout "" (polygon signal 0  13000 -8000  17000 -8000  17000 -12000  13000 -12000  13000 -8000))
          (rule (width 200) (clearance 200))
        )
        (placement
          (component J (place J1 5000 -10000 front 0) (place J2 25000 -10000 back 90))
        )
        (library
          (image J (pin Oval[A]Pad_1700x1700_um 1 0 0) (pin Oval[A]Pad_1700x1700_um 2 0 -2540)
            (keepout "" (circle F.Cu 1600 2540 0)) (keepout "" (circle B.Cu 1600 2540 0)))
          (padstack Oval[A]Pad_1700x1700_um (shape (path F.Cu 1700 0 0 0 0)) (shape (path B.Cu 1700 0 0 0 0)) (attach off))
        )
        (network (net A (pins J1-1 J2-1)) (net B (pins J1-2 J2-2)))
        (wiring)
      )
      """;

  /**
   * KiCad writes a cutout in the board as a keepout on every layer ("signal"), a hole without
   * copper as a keepout of the part on each layer, and a round pad as an oval of equal sides (a
   * path of no length).
   */
  @Test
  void cutoutsHolesAndRoundPaths() throws Exception {
    Board board = load("cut.dsn", KICAD_CUTOUT).board;
    assertEquals(1, board.outline.getNumInteriorRing()); // board edge, not a keepout
    assertTrue(Math.abs(board.outline.getArea() - (600 - 16)) < 1e-6);
    List<String> holes = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      double[] c = Geo.centroid(o.shape);
      holes.add(r3(c[0]) + " " + r3(c[1]) + " " + new TreeSet<>(o.layers));
    }
    holes.sort(null);
    // placed, rotated, flipped
    assertEquals(
        List.of("25.0 -12.54 [0]", "25.0 -12.54 [1]", "7.54 -10.0 [0]", "7.54 -10.0 [1]"), holes);
    Pad pad = byName(board).get("J1-1");
    assertEquals(0.85, pad.radius);
    assertTrue(
        Geo.buffer(pad.shape, 1e-9)
            .contains(Geo.buffer(Geo.point(pad.centre()[0], pad.centre()[1]), 0.85, 64)));
    Dsn.writeDsn(board, tmp.resolve("again.dsn").toString());
    assertEquals(
        1, Dsn.readDsn(tmp.resolve("again.dsn").toString()).board.outline.getNumInteriorRing());
  }

  /**
   * KiCad's DSN export writes a custom pad as the convex hull of its copper. A bent one (a
   * reversible part's jumper strip, round another pin) then covers copper it does not: the board
   * beside the DSN gives its real shape, and its anchor is where traces join it (its centroid is
   * off its copper).
   */
  @Test
  void aCustomPadIsItsOwnCopperNotTheHullTheDsnGives() throws Exception {
    Geometry strip =
        Geo.union(
            List.of(
                Geo.buffer(Geo.point(0, 0), 0.125),
                Geo.buffer(
                    Geo.line(new double[] {0, 0}, new double[] {2, 0}, new double[] {2, -2}),
                    0.125))); // y up, mm
    List<String> hullPts = new ArrayList<>();
    for (Coordinate c : strip.convexHull().getCoordinates()) {
      hullPts.add(Num.roundToLong(c.x * 1000) + " " + Num.roundToLong(c.y * 1000));
    }
    String dsn =
        """
        (pcb strip.dsn
          (parser (string_quote ") (space_in_quoted_tokens on) (host_cad "KiCad's Pcbnew"))
          (resolution um 10)
          (unit um)
          (structure
            (layer F.Cu (type signal) (property (index 0)))
            (layer B.Cu (type signal) (property (index 1)))
            (boundary (path pcb 0  0 0  20000 0  20000 -10000  0 -10000  0 0))
            (via "Via[0-1]_600:300_um")
            (rule (width 200) (clearance 200))
          )
          (placement
            (component J (place J1 8000 -3000 front 0))
            (component TP (place TP1 16000 -3000 front 0) (place TP2 4000 -8000 front 0))
          )
          (library
            (image J (pin Cust[T]Strip 1 0 0) (pin Round[T]Pad_600_um 2 1000 -1000))
            (image TP (pin Round[T]Pad_600_um 1 0 0))
            (padstack Cust[T]Strip (shape (polygon F.Cu 0  HULL)) (attach off))
            (padstack Round[T]Pad_600_um (shape (circle F.Cu 600)) (attach off))
          )
          (network
            (net A (pins J1-1 TP1-1))
            (net B (pins J1-2 TP2-1))
          )
          (wiring)
        )
        """
            .replace("HULL", String.join(" ", hullPts));
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (footprint "J" (layer "F.Cu") (at 8 3)
            (property "Reference" "J1" (at 0 0 0) (layer "F.SilkS"))
            (pad "1" smd custom (at 0 0) (size 0.25 0.25) (layers "F.Cu") (net 1 "A")
              (options (clearance outline) (anchor circle))
              (primitives (gr_line (start 0 0) (end 2 0) (width 0.25)) (gr_line (start 2 0) (end 2 2) (width 0.25))))
            (pad "2" smd circle (at 1 1) (size 0.6 0.6) (layers "F.Cu") (net 2 "B")))
        )
        """;
    Map<String, Map<String, Pad>> found = new LinkedHashMap<>();
    Map<String, Design> designs = new LinkedHashMap<>();
    for (String name : new String[] {"alone", "beside"}) {
      Path folder = Files.createDirectory(tmp.resolve(name));
      Files.writeString(folder.resolve("strip.dsn"), dsn, StandardCharsets.UTF_8);
      if (name.equals("beside")) {
        Files.writeString(folder.resolve("strip.kicad_pcb"), pcb, StandardCharsets.UTF_8);
      }
      Design design = Dsn.readDsn(folder.resolve("strip.dsn").toString());
      designs.put(name, design);
      found.put(name, byName(design.board));
    }
    Pad hulled = found.get("alone").get("J1-1");
    Pad real = found.get("beside").get("J1-1");
    // the hull covers the other pin
    assertTrue(hulled.shape.intersects(found.get("alone").get("J1-2").shape));
    // the strip itself
    assertTrue(Math.abs(real.shape.getArea() - strip.getArea()) < 0.01 * strip.getArea());
    // well clear of it
    assertTrue(real.shape.distance(found.get("beside").get("J1-2").shape) > 0.5);
    assertEquals(8.0, real.centre()[0], 1e-9); // joined at its anchor, on its copper
    assertEquals(-3.0, real.centre()[1], 1e-9);
    Point centre = Geo.point(real.centre()[0], real.centre()[1]);
    assertTrue(real.shape.contains(centre));
    // (the message word for word, the shape to the last digit)
    assertEquals(
        "from strip.kicad_pcb/.kicad_pro: the shapes of 1 custom pads (a DSN has only their"
            + " outline's hull)",
        designs.get("beside").kicad);
    assertEquals(1.0451457670920805, real.shape.getArea(), 1e-12);
    assertEquals(27, real.shape.getNumPoints());
  }

  /** A DSN beside a KiCad board of the same name, which the reader takes in. */
  private Design withBoard(String name, String pcb) throws Exception {
    String dsn = KICAD_STYLE.replace("(pcb demo.dsn", "(pcb " + name + ".dsn");
    Files.writeString(tmp.resolve(name + ".dsn"), dsn, StandardCharsets.UTF_8);
    Files.writeString(tmp.resolve(name + ".kicad_pcb"), pcb, StandardCharsets.UTF_8);
    return Dsn.readDsn(tmp.resolve(name + ".dsn").toString());
  }

  /** The obstacles as text: net, layers, clearance, copper, area, vertices. */
  private static List<String> obstacles(Board board) {
    List<String> out = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      out.add(
          o.netId
              + " "
              + (o.layers == null ? "None" : new TreeSet<>(o.layers).toString())
              + " "
              + Num.round(o.clearance, 6)
              + " "
              + o.copper
              + " "
              + Num.round(o.shape.getArea(), 9)
              + " "
              + o.shape.getNumPoints());
    }
    return out;
  }

  /**
   * A hole is drawn as a polygon round its circle, not inside it: inside, a 3.4 mm switch hole came
   * 0.03 mm short, and traces passed it at 0.21 mm against a hole clearance of 0.25.
   */
  @Test
  void aHoleIsKeptClearOfAllOfItsCircle() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (footprint "SW" (layer "F.Cu") (at 10 3)
            (property "Reference" "SW1" (at 0 0 0) (layer "F.SilkS"))
            (pad "" np_thru_hole circle (at 0 0) (size 3.4 3.4) (drill 3.4) (layers "*.Cu" "*.Mask"))
            (pad "" np_thru_hole oval (at 5 0) (size 1.5 2) (drill oval 1.5 2) (layers "*.Cu" "*.Mask")))
        )
        """;
    Design design = withBoard("hole", pcb);
    Point at = Geo.point(10, -3);
    List<Obstacle> holes = new ArrayList<>();
    for (Obstacle o : design.board.obstacles) {
      if (o.copper && o.shape.distance(at) < 1e-9) {
        holes.add(o);
      }
    }
    assertFalse(holes.isEmpty());
    for (int a = 0; a < 629; a++) {
      Point p = Geo.point(10 + 1.7 * Math.cos(a / 100.0), -3 + 1.7 * Math.sin(a / 100.0));
      assertTrue(holes.get(0).shape.covers(p));
    }
    // An oval hole is a slot, a line with round ends, wider at its corners than an ellipse would
    // be.
    Point slotAt = Geo.point(15, -3);
    List<Obstacle> slots = new ArrayList<>();
    for (Obstacle o : design.board.obstacles) {
      if (o.copper && o.shape.distance(slotAt) < 1e-9) {
        slots.add(o);
      }
    }
    assertFalse(slots.isEmpty());
    for (int a = 0; a < 315; a++) {
      for (int s : new int[] {1, -1}) {
        Point p =
            Geo.point(
                15 + 0.75 * Math.cos(a / 100.0),
                -3 + s * (0.25 + 0.75 * Math.abs(Math.sin(a / 100.0))));
        assertTrue(slots.get(0).shape.covers(p));
      }
    }
    // (the message, word for word)
    assertEquals("from hole.kicad_pcb/.kicad_pro: 2 holes kept clear", design.kicad);
    assertEquals(
        List.of(
            "-1 [0] 0.0 false 4.0 5",
            "-1 None 0.0 true 9.197707868 17",
            "-1 None 0.0 true 2.554904675 19"),
        obstacles(design.board));
    assertEquals(0.127, design.board.rules.minWidth);
  }

  /**
   * A pin number written on copper ("4") is copper all the same, and a mounting hole's local
   * clearance holds its hole, not the board's.
   */
  @Test
  void copperTextThatIsANumberAndAMountingHolesOwnClearance() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (gr_text "4" (at 3 2 0) (layer "F.Cu") (effects (font (size 0.8 0.8) (thickness 0.2))))
          (footprint "MH" (layer "F.Cu") (at 16 8)
            (property "Reference" "MH1" (at 0 0 0) (layer "F.SilkS"))
            (pad "" np_thru_hole circle (at 0 0) (size 3 3) (drill 3) (layers "*.Cu" "*.Mask") (clearance 1.55)))
        )
        """;
    Design design = withBoard("text", pcb);
    List<Obstacle> texts = new ArrayList<>();
    List<Obstacle> holes = new ArrayList<>();
    for (Obstacle o : design.board.obstacles) {
      if (o.copper && o.shape.contains(Geo.point(3, -2))) {
        texts.add(o);
      }
      if (o.copper && o.shape.contains(Geo.point(16, -8))) {
        holes.add(o);
      }
    }
    assertFalse(texts.isEmpty());
    assertFalse(holes.isEmpty());
    assertEquals(1.55, holes.get(0).clearance, 1e-9);
    // (the message word for word, the obstacles one by one)
    assertEquals(
        "from text.kicad_pcb/.kicad_pro: 1 holes kept clear, 1 texts and drawings on copper",
        design.kicad);
    assertEquals(
        List.of(
            "-1 [0] 0.0 false 4.0 5",
            "-1 None 1.55 true 7.160845226 17",
            // (the text's box: '4' is 0.952 of the font width in KiCad's stroke font, Kicad.ADVANCE:
            // (0.952 x 0.8 + 2 x 0.2) x (1.8 x 0.8 + 2 x 0.2) = 1.1616 x 1.84)
            "-1 [0] 0.0 true 2.137344 5"),
        obstacles(design.board));
  }

  /**
   * A trace inside another net's solder-mask opening is bared beside it (KiCad's solder mask
   * bridge): a pad whose opening reaches past the clearance asks that of foreign copper, and mask
   * left open on purpose (drawn on a mask layer) keeps traces out on the copper below.
   */
  @Test
  void solderMaskOpeningsAreKeptClearOfOtherNets() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (setup (pad_to_mask_clearance 0.3))
          (gr_rect (start 1 1) (end 3 2) (layer "F.Mask") (fill yes))
          (footprint "R_0805" (layer "F.Cu") (at 5 5)
            (property "Reference" "R1" (at 0 0 0) (layer "F.SilkS"))
            (pad "1" smd rect (at -0.9 0) (size 1 1.3) (layers "F.Cu" "F.Mask"))
            (pad "2" smd rect (at 0.9 0) (size 1 1.3) (layers "F.Cu" "F.Mask") (solder_mask_margin 0.05)))
        )
        """;
    Design design = withBoard("mask", pcb);
    Map<String, Pad> pads = byName(design.board);
    // the board's opening, wider than the 0.2 clearance
    assertEquals(0.3, pads.get("R1-1").clearance, 1e-9);
    assertEquals(0.0, pads.get("R1-2").clearance); // its own, narrower: the clearance holds
    List<Obstacle> opened = new ArrayList<>();
    for (Obstacle o : design.board.obstacles) {
      if (o.shape.contains(Geo.point(2, -1.5))) {
        opened.add(o);
      }
    }
    assertFalse(opened.isEmpty());
    assertEquals(-1, opened.get(0).netId);
    assertFalse(opened.get(0).copper);
    assertEquals(Set.of(0), opened.get(0).layers);
    // (the message word for word, the obstacles one by one)
    assertEquals(
        "from mask.kicad_pcb/.kicad_pro: solder-mask openings wider than the clearance on 1 pads,"
            + " 1 openings in the solder mask",
        design.kicad);
    assertEquals(
        List.of("-1 [0] 0.0 false 4.0 5", "-1 [0] 0.0 false 2.0 5"), obstacles(design.board));
  }

  /**
   * T27: copper of a footprint is a net tie only where the footprint says so ({@code
   * net_tie_pad_groups}); a solder jumper's bridge (ulx3s RP1 to RP3) is not one, and KiCad measures
   * it whole. With {@code -Dwe.tieDeclared=true} it stays whole on the board.
   */
  @Test
  void onlyAFootprintThatDeclaresANetTieMakesItsCopperOne() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (footprint "R_0805" (layer "F.Cu") (at 5 5)
            (property "Reference" "R1" (at 0 0 0) (layer "F.SilkS"))
            (net_tie_pad_groups "1, 2")
            (fp_poly (pts (xy -0.9 -0.1) (xy 0.9 -0.1) (xy 0.9 0.1) (xy -0.9 0.1)) (stroke (width 0)) (fill yes) (layer "F.Cu")))
          (footprint "Jumper_NC" (layer "F.Cu") (at 9 5)
            (property "Reference" "JP1" (at 0 0 0) (layer "F.SilkS"))
            (fp_poly (pts (xy -0.4 -0.5) (xy 0.4 -0.5) (xy 0.4 0.5) (xy -0.4 0.5)) (stroke (width 0.1)) (fill yes) (layer "F.Cu")))
        )
        """;
    withBoard("ties", pcb);
    Kicad.KicadBoard k = Kicad.readKicad(tmp.resolve("ties.dsn").toString());
    List<String> got = new ArrayList<>();
    for (Kicad.Copper c : k.copper) {
      got.add(c.what() + " " + c.tie());
    }
    assertEquals(List.of("a drawing of R1 true", "a drawing of JP1 false"), got);
  }

  /**
   * Copper joining pads of two nets (a net tie) is of no net to KiCad: every trace keeps clear of
   * it, its pads apart.
   */
  @Test
  void aNetTieIsCopperOfNoNetBetweenItsPads() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (footprint "R_0805" (layer "F.Cu") (at 5 5)
            (property "Reference" "R1" (at 0 0 0) (layer "F.SilkS"))
            (net_tie_pad_groups "1, 2")
            (fp_poly (pts (xy -0.9 -0.1) (xy 0.9 -0.1) (xy 0.9 0.1) (xy -0.9 0.1)) (stroke (width 0)) (fill yes) (layer "F.Cu")))
        )
        """;
    Design design = withBoard("tie", pcb);
    List<Obstacle> ties = new ArrayList<>();
    for (Obstacle o : design.board.obstacles) {
      if (o.copper && o.shape.contains(Geo.point(5, -5))) {
        ties.add(o);
      }
    }
    assertFalse(ties.isEmpty());
    assertEquals(-1, ties.get(0).netId);
    for (Pad p : design.board.pads) {
      assertTrue(Geo.intersection(ties.get(0).shape, p.shape).getArea() < 1e-9);
    }
    // (the message word for word, the obstacles one by one)
    assertEquals("from tie.kicad_pcb/.kicad_pro: 1 texts and drawings on copper", design.kicad);
    assertEquals(
        List.of("-1 [0] 0.0 false 4.0 5", "-1 [0] 0.0 true 0.16 5"), obstacles(design.board));
    // it ties the nets of its two pads; their copper may touch it (as KiCad lets it: Glasgow's
    // NT1, a teardrop inside its pad 0.07 mm from where the tie leaves it), the check holds no
    // trace of them to it
    Set<Integer> nets = new TreeSet<>();
    for (Pad p : design.board.pads) {
      if (p.name.startsWith("R1-")) {
        nets.add(p.netId);
      }
    }
    assertEquals(2, nets.size());
    assertEquals(nets, new TreeSet<>(ties.get(0).tied));
    String ses = tmp.resolve("tie.ses").toString();
    Files.writeString(
        Path.of(ses),
        """
        (session tie.ses (routes (resolution um 10) (parser) (network_out
          (net GND (wire (path F.Cu 2500 41000 -50000 45500 -52000))))))
        """,
        StandardCharsets.UTF_8);
    Check.Measured m = Check.measure(design, ses);
    assertTrue(m.ok(), m::toString);
  }

  /**
   * The fill of a zone smoothed with a fillet does not reach the corners of its outline, which is
   * all a DSN gives.
   */
  @Test
  void aZoneWhoseFillHasRoundedCorners() throws Exception {
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (zone (net 1) (net_name "GND") (layer "F.Cu") (min_thickness 0.25)
            (fill yes (smoothing fillet) (radius 2))
            (polygon (pts (xy 0 0) (xy 10 0) (xy 10 10) (xy 0 10))))
          (zone (net 1) (net_name "GND") (layer "B.Cu") (fill yes)
            (polygon (pts (xy 0 0) (xy 10 0) (xy 10 10) (xy 0 10))))
        )
        """;
    Files.writeString(tmp.resolve("zone.kicad_pcb"), pcb, StandardCharsets.UTF_8);
    List<Kicad.Rounded> rounded = Kicad.readKicad(tmp.resolve("zone.kicad_pcb").toString()).rounded;
    assertEquals(1, rounded.size());
    Kicad.Rounded r = rounded.get(0);
    assertEquals("GND", r.net());
    assertEquals("F.Cu", r.layer());
    assertEquals(2.0, r.radius());
    assertFalse(r.chamfered());
    assertTrue(r.outline().contains(Geo.point(0.5, -0.5)));
  }

  /**
   * Where two zones overlap, KiCad fills the one of higher priority and keeps the other clear of
   * it; the DSN gives both outlines whole. The plane loses that area and the clearance round it,
   * so no via is put there for it. Zones of one priority, or the plane the higher one, change
   * nothing.
   */
  @Test
  void aZoneOfHigherPriorityIsTakenOutOfAPlane() throws Exception {
    String plane = "(plane GND (polygon B.Cu 0  0 0  20000 0  20000 -10000  0 -10000))";
    String dsn =
        KICAD_STYLE.replace(
            "    (via \"Via[0-1]_800:400_um\")",
            "    " + plane + "\n    (via \"Via[0-1]_800:400_um\")");
    String pcb =
        """
        (kicad_pcb (version 20240108) (generator "pcbnew")
          (layers (0 "F.Cu" signal) (31 "B.Cu" signal))
          (zone (net "GND") (layer "B.Cu") (priority PLANE) (connect_pads (clearance 0.2))
            (fill yes) (polygon (pts (xy 0 0) (xy 20 0) (xy 20 10) (xy 0 10))))
          (zone (net "Net-(R1-Pad2)") (layer "B.Cu") (priority 1) (connect_pads yes (clearance 0.3))
            (fill yes) (polygon (pts (xy 12 2) (xy 18 2) (xy 18 8) (xy 12 8))))
          (zone (net "Net-(R1-Pad2)") (layer "F.Cu") (priority 5) (attr (teardrop (type padvia)))
            (fill yes) (polygon (pts (xy 1 1) (xy 2 1) (xy 2 2))))
        )
        """;
    Map<String, Design> designs = new LinkedHashMap<>();
    for (String[] c : new String[][] {{"under", "0"}, {"level", "1"}, {"over", "2"}}) {
      Path folder = Files.createDirectory(tmp.resolve(c[0]));
      Files.writeString(folder.resolve("zones.dsn"), dsn, StandardCharsets.UTF_8);
      Files.writeString(
          folder.resolve("zones.kicad_pcb"), pcb.replace("PLANE", c[1]), StandardCharsets.UTF_8);
      designs.put(c[0], Dsn.readDsn(folder.resolve("zones.dsn").toString()));
    }
    List<Kicad.Zone> zones =
        Kicad.readKicad(tmp.resolve("under").resolve("zones.kicad_pcb").toString()).zones;
    assertEquals(3, zones.size());
    assertEquals("Net-(R1-Pad2)", zones.get(1).net());
    assertEquals("B.Cu", zones.get(1).layer());
    assertEquals(1, zones.get(1).priority());
    assertEquals(0.3, zones.get(1).clearance());
    assertFalse(zones.get(1).teardrop());
    assertTrue(zones.get(2).teardrop());

    Board under = designs.get("under").board;
    assertEquals(1, under.pours.size());
    Geometry left = under.pours.get(0).outline();
    assertTrue(left.contains(Geo.point(5, -5)));
    assertFalse(left.contains(Geo.point(15, -5))); // the other net's zone
    assertFalse(left.contains(Geo.point(11.8, -5))); // and the larger of the two clearances round it
    assertTrue(left.contains(Geo.point(11.6, -5)));
    assertEquals(200.0 - (36 + 4 * 6 * 0.3 + Math.PI * 0.09), left.getArea(), 0.01); // (round corners)
    assertEquals(
        "from zones.kicad_pcb/.kicad_pro: 1 planes without the area a zone of higher priority takes"
            + " from them",
        designs.get("under").kicad);
    assertTrue(under.planeNets.contains(designs.get("under").netIds.get("GND")));
    for (String same : new String[] {"level", "over"}) {
      Board board = designs.get(same).board;
      assertEquals(200.0, board.pours.get(0).outline().getArea(), 1e-9, same);
      assertEquals("", designs.get(same).kicad, same);
    }
  }

  /**
   * Each corner rounded to the radius, or cut back by it; never by more than half of a side, so a
   * zone narrower than its radius (lumen-mobo: 2.5 mm, radius 2) is rounded less instead of lost.
   */
  @Test
  void aZoneIsSmoothedAsKicadSmoothsIt() {
    Geometry square = Kicad.smoothed(Geo.box(0, 0, 10, 10), 2.0, false);
    // (arcs drawn as chords)
    assertTrue(Math.abs(square.getArea() - (100 - (4 - Math.PI) * 4)) < 0.1);
    assertFalse(square.contains(Geo.point(0.3, 0.3)));
    assertTrue(square.contains(Geo.point(2, 0.1)));
    Geometry cut = Kicad.smoothed(Geo.box(0, 0, 10, 10), 2.0, true);
    assertTrue(Math.abs(cut.getArea() - (100 - 4 * 2)) < 1e-6);
    Geometry narrow = Kicad.smoothed(Geo.box(0, 0, 2.5, 4), 2.0, false);
    // each corner at half the short side
    assertTrue(Math.abs(narrow.getArea() - (10 - (4 - Math.PI) * 1.25 * 1.25)) < 0.1);
    assertFalse(narrow.contains(Geo.point(0.1, 3.9)));
    assertTrue(narrow.contains(Geo.point(1.25, 3.9)));
    // (the shapes to the last digit)
    assertEquals(96.48578060903222, square.getArea(), 1e-9);
    assertEquals(37, square.getNumPoints());
    assertEquals(92.0, cut.getArea(), 1e-9);
    assertEquals(9, cut.getNumPoints());
    assertEquals(8.627258050403206, narrow.getArea(), 1e-9);
    assertEquals(36, narrow.getNumPoints());
  }

  /** The number formats and parsing the readers, writers and notes use. */
  @Test
  void numbers() {
    assertEquals("0.2", Num.g(0.2));
    assertEquals("0.2001", Num.g(0.2001));
    assertEquals("1e-05", Num.g(1e-5));
    assertEquals("1.23457e+06", Num.g(1234567));
    assertEquals("100", Num.g(100.0));
    assertEquals("-0", Num.g(-0.0));
    assertEquals("-0.0000", Num.fixed(-0.00001, 4));
    assertEquals("2.5000", Num.fixed(2.5, 4));
    assertEquals(1.5, Num.parse(" 15e-1 "));
    assertEquals(-0.25, Num.parse("-.25"));
    assertTrue(Num.isNumber("3."));
    assertFalse(Num.isNumber("1f"));
    assertThrows(NumberFormatException.class, () -> Num.parse("1f"));
    assertThrows(NumberFormatException.class, () -> Num.parse("0x10"));
    assertThrows(NumberFormatException.class, () -> Num.parse("inf"));
    assertThrows(NumberFormatException.class, () -> Num.parse(List.of("1")));
    assertEquals(0.123457, Num.round(0.12345678, 6));
    assertEquals(1234.57, Num.round(1234.5678, 2));
    assertEquals(2, Num.roundToLong(2.5));
    assertEquals(4, Num.roundToLong(3.5));
    assertEquals(1.0, Num.floorMod(-1.0, 2.0));
    assertEquals(-1.0, Num.floorMod(1.0, -2.0));
  }

  // ---- the tests that need the router, the command line or the settings ----

  /** The command line run in this process: its exit status and what it printed. */
  record Ran(int status, String out, String err) {}

  static Ran cli(String... argv) {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();
    int status =
        to.etc.rr.cli.Cli.main(
            List.of(argv),
            new java.io.PrintStream(out, true, StandardCharsets.UTF_8),
            new java.io.PrintStream(err, true, StandardCharsets.UTF_8));
    return new Ran(
        status, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
  }

  static List<?> sexprChild(List<?> node, String name) {
    for (Object c : node) {
      if (c instanceof List<?> l && !l.isEmpty() && name.equals(l.get(0))) {
        return l;
      }
    }
    throw new AssertionError("no " + name);
  }

  static List<List<?>> sesNets(String ses) throws Exception {
    List<Object> session = Dsn.parseSexpr(Files.readString(Path.of(ses)));
    List<?> routes = sexprChild(session, "routes");
    List<List<?>> nets = new ArrayList<>();
    for (Object c : sexprChild(routes, "network_out")) {
      if (c instanceof List<?> l) {
        nets.add(l);
      }
    }
    return nets;
  }

  @Test
  void cliWritesSesAndSvg() throws Exception {
    String dsn = tmp.resolve("b.dsn").toString();
    String ses = tmp.resolve("b.ses").toString();
    String svg = tmp.resolve("b.svg").toString();
    Dsn.writeDsn(Generators.channel(4, 1), dsn);
    Ran ran = cli(dsn, "-o", ses, "--svg", svg);
    assertEquals(0, ran.status(), ran.err());
    assertTrue(ran.out().contains("4/4 connections routed"), ran.out());
    List<Object> session = Dsn.parseSexpr(Files.readString(Path.of(ses)));
    assertEquals("session", session.get(0));
    List<List<?>> nets = sesNets(ses);
    assertEquals(4, nets.size());
    for (List<?> net : nets) {
      List<?> path = (List<?>) ((List<?>) net.get(2)).get(1);
      assertEquals("path", path.get(0));
      assertEquals("F.Cu", path.get(1));
      assertEquals(2000, Integer.parseInt((String) path.get(2))); // 0.2 mm at 0.1 um
      List<?> xy = path.subList(3, path.size());
      assertEquals(0, xy.size() % 2);
      for (Object v : xy) {
        double d = Double.parseDouble((String) v);
        assertEquals(Math.rint(d), d);
      }
    }
    assertTrue(Files.readString(Path.of(svg)).contains("<svg"));
  }

  /** The written SES is read back and its copper measured against the rules. */
  @Test
  void sessionMeasuredIndependently() throws Exception {
    String dsn = tmp.resolve("b.dsn").toString();
    String ses = tmp.resolve("b.ses").toString();
    Dsn.writeDsn(Generators.channel(6, 8), dsn);
    Ran ran = cli(dsn, "-o", ses, "--margin", "0", "--no-ses-teardrops");
    assertEquals(0, ran.status());
    assertTrue(ran.out().contains("-> OK"), ran.out());
    Design design = Dsn.readDsn(dsn);
    Check.Session read = Check.readSession(ses);
    assertEquals(6, read.wires().size());
    assertTrue(read.vias().isEmpty());
    Check.Measured m = Check.measure(design, ses);
    assertTrue(m.ok() && m.crossings == 0 && m.traces == 6);
    double least = Math.min(m.trackToPad, m.trackToTrack);
    assertTrue(
        0.2 - 1.1e-3 <= least && least < 0.25, "" + least); // tight, but never under the rule
    // A stricter rule than the board was routed for is reported as a violation.
    assertFalse(Check.measure(design, ses, 0.3, null).ok());
    assertFalse(Check.measure(design, ses, null, 5.0).ok());
    // The default safety margin leaves every gap strictly above the rule.
    ran = cli(dsn, "-o", ses, "--edge-clearance", "0.5");
    assertEquals(0, ran.status());
    assertTrue(ran.out().contains("-> OK") && ran.out().contains("rule 0.5"), ran.out());
    m = Check.measure(design, ses, null, 0.5);
    assertTrue(m.ok());
    assertTrue(Math.min(m.trackToPad, m.trackToTrack) >= 0.2 + 0.0009);
    assertTrue(m.trackToEdge >= 0.5 + 0.0009);
  }

  /** References and nets may contain '-', the pin separator: write them quoted, like KiCad does. */
  @Test
  void sessionNamesAreQuoted() throws Exception {
    String dsn = tmp.resolve("b.dsn").toString();
    String ses = tmp.resolve("b.ses").toString();
    Dsn.writeDsn(Generators.channel(4, 1), dsn);
    cli(dsn, "-o", ses);
    String text = Files.readString(Path.of(ses));
    assertTrue(text.contains("(net \"N0\""));
    // No components are listed (nothing is ever moved), so the CAD tool has no reference to
    // resolve.
    assertTrue(
        text.contains("(placement") && !text.contains("(component") && !text.contains("(place "));
    for (String line : text.split("\n")) {
      if (line.contains("(path ")) {
        String[] parts = line.split("\\(path ", 2)[1].replaceAll("\\)+$", "").trim().split("\\s+");
        List<String> pts = List.of(parts).subList(2, parts.length);
        for (int i = 2; i + 1 < pts.size(); i += 2) { // no zero-length segments
          assertFalse(
              pts.get(i).equals(pts.get(i - 2)) && pts.get(i + 1).equals(pts.get(i - 1)), line);
        }
      }
    }
  }

  /** The second half of test_kicad_project_rules: the project file next to the DSN is picked up. */
  @Test
  void kicadProjectBesideTheDsnIsRoutedWith() throws Exception {
    Files.writeString(
        tmp.resolve("b.kicad_pro"),
        "{\"board\": {\"design_settings\": {\"rules\": {\"min_copper_edge_clearance\": 0.5,"
            + " \"min_hole_clearance\": 0.25}}}}",
        StandardCharsets.UTF_8);
    String dsn = tmp.resolve("b.dsn").toString();
    String ses = tmp.resolve("b.ses").toString();
    Dsn.writeDsn(Generators.channel(4, 1), dsn);
    cli(dsn, "-o", ses);
    assertTrue(Check.measure(Dsn.readDsn(dsn), ses).trackToEdge >= 0.5);
  }

  /**
   * A KiCad file beside the DSN that is there and cannot be read is named, with what the board is
   * routed without; it is not passed over as if it were not there.
   */
  @Test
  void aKicadFileThatCannotBeReadIsSaid() throws Exception {
    String dsn = tmp.resolve("odd.dsn").toString();
    Dsn.writeDsn(to.etc.rr.TestBoards.demoBoard(), dsn);
    assertEquals(List.of(), Dsn.readDsn(dsn).kicadProblems); // (no KiCad file: nothing to say)
    Files.writeString(tmp.resolve("odd.kicad_pcb"), "(footprint \"not a board\")", StandardCharsets.UTF_8);
    List<String> said = Dsn.readDsn(dsn).kicadProblems;
    assertEquals(1, said.size(), "" + said);
    assertTrue(said.get(0).startsWith("odd.kicad_pcb is not a KiCad board file: the board is routed on the DSN alone"), said.get(0));
    Files.writeString(tmp.resolve("odd.kicad_pcb"), "(kicad_pcb (layers (0 \"F.Cu\" signal)))", StandardCharsets.UTF_8);
    Files.writeString(tmp.resolve("odd.kicad_pro"), "{ this is not json", StandardCharsets.UTF_8);
    said = Dsn.readDsn(dsn).kicadProblems;
    assertEquals(1, said.size(), "" + said);
    assertTrue(said.get(0).startsWith("odd.kicad_pro could not be read ("), said.get(0));
    // the settings' notes carry it as a warning, and the command line refuses the project
    List<String> notes = new to.etc.rr.Settings().applyRules(Dsn.readDsn(dsn), dsn).notes();
    assertTrue(notes.stream().anyMatch(n -> n.startsWith("WARNING: odd.kicad_pro could not be read (")), "" + notes);
    Ran ran = cli(dsn, "--quiet", "--workers", "1");
    assertEquals(1, ran.status(), ran.out() + ran.err());
    assertTrue(ran.err().contains("odd.kicad_pro could not be read as a KiCad project"), ran.err());
    assertTrue(ran.out().contains("WARNING: odd.kicad_pro could not be read ("), ran.out());
  }

  /** A project file named on the command line that is not there is an error, not passed over. */
  @Test
  void aProjectFileNamedThatIsNotThereIsAnError() throws Exception {
    String dsn = tmp.resolve("named.dsn").toString();
    Dsn.writeDsn(to.etc.rr.TestBoards.demoBoard(), dsn);
    Ran ran = cli(dsn, "--quiet", "--workers", "1", "--kicad-pro", tmp.resolve("nmaed.kicad_pro").toString());
    assertEquals(2, ran.status(), ran.out() + ran.err());
    assertTrue(ran.err().contains("--kicad-pro: there is no file"), ran.err());
  }

  /** The part of {@link #missingRulesTakeDefaults} on Settings: a setting made is not reported. */
  @Test
  void aRuleSetInTheSettingsIsNotReportedAsDefaulted() throws Exception {
    Design bare = load("board.dsn", without(without(KICAD_STYLE, "rule"), "via"));
    to.etc.rr.Settings settings = new to.etc.rr.Settings();
    settings.traceWidth = 0.3;
    List<String> notes = settings.applyRules(bare).notes();
    List<String> said = notes.stream().filter(n -> n.contains(" not detected: ")).toList();
    assertTrue(
        said.contains("WARNING: clearance not detected: the built-in 0.2 mm is used"), "" + said);
    assertTrue(said.stream().noneMatch(n -> n.contains("trace width")));
    assertEquals(0.3, bare.board.rules.traceWidth);
  }

  @Test
  void cliRoutesADsnWithoutRules() throws Exception {
    Path dsn = tmp.resolve("bare.dsn");
    Dsn.writeDsn(to.etc.rr.TestBoards.demoBoard(), dsn.toString());
    Files.writeString(dsn, without(Files.readString(dsn), "rule"), StandardCharsets.UTF_8);
    Ran ran = cli(dsn.toString(), "--quiet", "--workers", "1");
    assertEquals(0, ran.status(), ran.out() + ran.err());
    assertTrue(
        ran.out().contains("not in the DSN, defaults used: trace width 0.2 mm, clearance 0.2 mm")
            && ran.out().contains("-> OK"),
        ran.out());
  }

  /**
   * The settings editor shows what the board gives for each rule, and warns about what it does not:
   * a rule missing from the DSN, and the edge clearance, which no DSN carries, unless a KiCad
   * project is beside it.
   */
  @Test
  void rulesTheBoardGivesAndDoesNot() throws Exception {
    Path path = tmp.resolve("demo.dsn");
    Files.writeString(
        path,
        KICAD_STYLE.replace(
            "(rule (width 250) (clearance 200.1) (clearance 50 (type smd_smd)))", ""),
        StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(path.toString());
    var found = to.etc.rr.Settings.detectedRules(design, path.toString());
    // from the net class
    assertEquals(
        new to.etc.rr.Settings.Detected(0.25, "from the DSN"), found.get("trace_width"));
    assertNull(found.get("edge_clearance").value());
    assertTrue(found.get("edge_clearance").text().contains("no demo.kicad_pro"));
    // (its via padstack is not in the library, so the via is not given either)
    assertEquals(
        List.of("via diameter", "via drill", "copper to board edge clearance"),
        to.etc.rr.Settings.undetected(found).stream()
            .map(line -> line.split(" not detected")[0])
            .toList());
    to.etc.rr.Settings byHand = new to.etc.rr.Settings();
    byHand.edgeClearance = 0.4;
    byHand.viaDiameter = 0.6;
    byHand.viaDrill = 0.3;
    // set by hand: nothing to warn about
    assertEquals(List.of(), to.etc.rr.Settings.undetected(found, byHand));
    Files.writeString(
        tmp.resolve("demo.kicad_pro"),
        "{\"board\": {\"design_settings\": {\"rules\": {\"min_copper_edge_clearance\": 0.5}}}}",
        StandardCharsets.UTF_8);
    found = to.etc.rr.Settings.detectedRules(design, path.toString());
    assertEquals(
        new to.etc.rr.Settings.Detected(0.5, "from demo.kicad_pro"),
        found.get("edge_clearance"));
    assertEquals(
        0.5,
        new to.etc.rr.Settings()
            .applyRules(Dsn.readDsn(path.toString()), path.toString())
            .edge());
  }

  /** The version is the build's: the one build.gradle gives. */
  @Test
  void theVersionIsTheBuilds() throws Exception {
    Matcher m =
        Pattern.compile("(?m)^version = '([^']+)'")
            .matcher(Files.readString(Path.of("build.gradle")));
    assertTrue(m.find());
    assertEquals(m.group(1), to.etc.rr.Version.VERSION);
  }

  @Test
  void anUnreachablePadIsToldWhy() {
    Rules rules = new Rules(0.2, 0.2);
    rules.edgeClearance = 0.5;
    Board board = Board.rectangle(20, 10, rules, null);
    board.pads.add(Pad.rect(0, 25, 5, 1, 1, 0, 0.0, "C1-1", null)); // off the board
    board.pads.add(Pad.rect(1, 0.3, 5, 0.4, 1, 0, 0.0, "J1-1", null)); // over the edge clearance
    board.pads.add(Pad.rect(2, 10, 5, 1, 1, 0, 0.0, "U1-1", null)); // in a keepout
    board.obstacles.add(new Obstacle(Geo.box(9, 4, 11, 6), -1, null));
    Map<String, Pad> pads = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      pads.put(p.name, p);
    }
    assertEquals(
        List.of("outside", "edge", "keepout"),
        List.of("C1-1", "J1-1", "U1-1").stream()
            .map(n -> to.etc.rr.cli.Cli.whyBuried(board, pads.get(n)))
            .toList());
    String note = to.etc.rr.cli.Cli.unreachableNote(List.of(0, 1, 2), board);
    assertTrue(note.contains("outside the board edge (a part not yet placed on the board?): C1-1"));
    assertTrue(note.contains("keepout: U1-1"));
  }

  /**
   * Only the copper outside the keepouts counts for the edge: a gold finger that reaches the card's
   * edge inside a keepout is buried by the keepout.
   */
  @Test
  void aPadInAKeepoutNearTheEdgeIsToldItIsTheKeepout() {
    Rules rules = new Rules(0.2, 0.2);
    rules.edgeClearance = 0.5;
    Board board = Board.rectangle(20, 10, rules, null);
    // its lower end at the edge, all of it in the keepout
    board.pads.add(Pad.rect(0, 5, 2, 1, 3, 0, 0.0, "J1-1", null));
    // sticks out of the keepout, near the edge only inside it
    board.pads.add(Pad.rect(1, 10, 2.5, 1, 4, 0, 0.0, "J1-2", null));
    board.obstacles.add(new Obstacle(Geo.box(0, 0, 20, 4), -1, null));
    assertEquals(
        List.of("keepout", "keepout"),
        board.pads.stream().map(p -> to.etc.rr.cli.Cli.whyBuried(board, p)).toList());
    board.obstacles.clear();
    assertEquals(
        List.of("edge", "edge"),
        board.pads.stream().map(p -> to.etc.rr.cli.Cli.whyBuried(board, p)).toList());
  }

  /**
   * A DSN that quotes its strings with another character than the double quote ({@code
   * (string_quote ')}, blinkSP1): its names are read without the quotes, a quoted name with a space
   * in it is one name, and the session quotes its names the same way and says so, so that it reads
   * back with the same names.
   */
  @Test
  void theFilesOwnQuoteCharacterIsHonoured() throws Exception {
    List<Object> root = Dsn.parseSexpr("(pcb \"a b\" (parser (string_quote ') (host_cad 'PCB Layout')) (net 'CLK A' 'U1'-1) (net \"x\"))");
    assertEquals("a b", root.get(1)); // (before the file says it: the standard's)
    assertEquals(List.of("host_cad", "PCB Layout"), ((List<?>) ((List<?>) root.get(2)).get(1)));
    assertEquals(List.of("net", "CLK A", "U1-1"), root.get(3));
    assertEquals(List.of("net", "\"x\""), root.get(4));
    assertEquals('\'', Dsn.quoteOf("(pcb x (parser (string_quote ')))"));
    assertEquals('"', Dsn.quoteOf("(pcb x (parser (string_quote \")))"));
    assertEquals('"', Dsn.quoteOf("(pcb x)"));

    Design blink = Dsn.readDsn("boards/blinkSP1.dsn");
    assertEquals('\'', blink.quote);
    for (String name : blink.netNames().values()) {
      assertFalse(name.contains("'"), name);
    }
    assertTrue(blink.netNames().containsValue("IR-A1"), blink.netNames().values().toString());

    // a small board in single quotes, a net's name with a space in it: written and read back
    Design design = load("q.dsn", KICAD_STYLE.replace("\"Net-(R1-Pad2)\"", "\"CLK A\"").replace("KiCad's Pcbnew", "PCB Layout").replace('"', '\''));
    assertEquals('\'', design.quote);
    assertTrue(design.netIds.containsKey("CLK A"), design.netIds.keySet().toString());
    Map<String, Pad> pads = byName(design.board);
    int net = design.netIds.get("CLK A");
    Routing routing =
        new Routing(
            design.board,
            Map.of(0, List.of(pads.get("R1-2").centre(), pads.get("R2-1").centre())),
            Map.of(0, net),
            Map.of(0, 0),
            List.of(),
            Map.of());
    Path ses = tmp.resolve("q.ses");
    Ses.writeSes(design, routing, ses.toString());
    String text = Files.readString(ses, StandardCharsets.UTF_8);
    assertTrue(text.contains("(parser (string_quote ') (host_cad weaveengine))"), text);
    assertTrue(text.contains("(net 'CLK A'"), text);
    Check.Session back = Check.readSession(ses.toString());
    assertEquals(1, back.wires().size());
    assertEquals("CLK A", back.wires().get(0).net());
  }
}
