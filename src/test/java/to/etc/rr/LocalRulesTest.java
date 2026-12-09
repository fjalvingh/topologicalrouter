package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.io.Check;
import to.etc.rr.io.Design;
import to.etc.rr.io.Dru;
import to.etc.rr.io.Dsn;
import to.etc.rr.io.Ses;
import to.etc.rr.realize.Drc;

/**
 * Design rules that hold in places or for some items: KiCad's custom rules ({@code .kicad_dru})
 * read beside a board, as KiCad checks them, and the neck-downs inside fine-pitch parts.
 */
class LocalRulesTest {
  @TempDir Path tmp;

  @Test
  void theRulesFileIsReadWithItsUnitsAndConditions() {
    List<Dru.Rule> rules =
        Dru.parse(
            """
            (version 1)
            # a comment
            (rule "a"
              (layer outer)
              (condition "A.intersectsArea('X') && !B.hasNetclass('Power')")
              (constraint clearance (min 0.1mm)))
            (rule "b" (constraint track_width (min 4mil) (opt 0.15mm) (max 0.3)))
            """);
    assertEquals(2, rules.size());
    assertEquals(List.of("outer"), rules.get(0).layers());
    assertEquals(0.1, rules.get(0).constraints().get("clearance").min(), 1e-12);
    Dru.Limits w = rules.get(1).constraints().get("track_width");
    assertEquals(0.1016, w.min(), 1e-12);
    assertEquals(0.15, w.opt(), 1e-12);
    assertTrue(Double.isNaN(w.max())); // no unit: KiCad ignores it, and says nothing
    assertEquals(1, rules.get(1).unitless().size());

    assertTrue(Dru.parseCondition("A.Type == 'Track' || (B.NetName != '/x*' && A.Layer == 'F.Cu')") != null);
    assertThrows(IllegalArgumentException.class, () -> Dru.parseCondition("A.Width > 0.2mm"));
    assertThrows(IllegalArgumentException.class, () -> Dru.parseCondition("A.isPlated()"));
    assertTrue(Dru.matches("PCIE_*", "pcie_rx_p"));
    assertTrue(Dru.matches("/mpu/ETH_TRD?_N", "/mpu/ETH_TRD3_N"));
    assertFalse(Dru.matches("PCIE_*", "/PCIE_RX"));
    // a net of several classes has each of them (its class is written as one name, joined by commas)
    assertTrue(Dru.hasClass("Power", "Power,Default"));
    assertTrue(Dru.hasClass("default", "Power,Default"));
    assertTrue(Dru.hasClass("Power,Default", "Power,Default"));
    assertTrue(Dru.hasClass("Pow*", "Signal,Power"));
    assertFalse(Dru.hasClass("Power", "PowerHigh,Default"));
    assertFalse(Dru.matches("Power", "Power,Default"));
  }

  /**
   * The check of a session holds a trace to an area's rule where its copper is in the area, as
   * KiCad does, not only where its centre line is. On the mainboard a pair's trace 0.205 wide runs
   * along the top edge of NECK_JACK (y = -68.88), 0.105 from a trace of another net above it: with
   * its centre line 0.01 outside the area its copper is 0.09 inside, and the area's 0.1 holds; 0.12
   * outside its copper is clear of the area and its class's 0.2 holds.
   */
  @Test
  void theCheckTakesATracesAreasFromItsCopper() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    for (double out : new double[] {0.01, 0.12}) {
      double y = -68.88 + out;
      Path ses = tmp.resolve("edge" + out + ".ses");
      Files.writeString(
          ses,
          String.format(
              java.util.Locale.ROOT,
              """
              (session edge
                (routes
                  (resolution um 10)
                  (network_out
                    (net /mpu/ETH_TRD1_N
                      (wire (path F.Cu 2050 400000 %1$d 410000 %1$d)))
                    (net "Net-(J1601-MXCT2)"
                      (wire (path F.Cu 2000 400000 %2$d 410000 %2$d))))))
              """,
              Math.round(y * 10000),
              Math.round((y + 0.105 + 0.2025) * 10000)),
          StandardCharsets.UTF_8);
      Check.Measured m = Check.measure(design, ses.toString());
      // (given as against the default class's 0.15: the gap less what is asked beyond it)
      assertEquals(out < 0.1 ? 0.105 + 0.05 : 0.105 - 0.05, m.trackToTrack, 1e-6, "centre line " + out + " outside");
      assertEquals("/mpu/ETH_TRD1_N and Net-(J1601-MXCT2) on F.Cu at (40.000, " + to.etc.rr.util.Num.fixed(y, 3) + ")", m.where.get("trace-trace"));
    }
  }

  /** The omnibone mainboard's own rules: clearances relaxed in the FPGA's courtyard and escape area. */
  @Test
  void theMainboardsRulesHoldWhereTheySay() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    Rules rules = design.board.rules;
    assertTrue(rules.local());
    assertTrue(design.kicad.contains("6 custom rules"), design.kicad);
    int power = design.netIds.get("+1V8");
    int pair = design.netIds.get("/mpu/ETH_TRD0_N");
    int plain = design.netIds.get("/+15");
    int five = design.netIds.get("+5V");
    long u1 = rules.maskAt(139.5, -137.5, 0); // ball A1 of the FPGA: its courtyard and escape area
    long none = rules.maskAt(10, -10, 0);
    assertEquals(0.15, rules.pair(Rules.track(power, 0, u1), Rules.track(plain, 0, u1)), 1e-9);
    assertEquals(0.2, rules.pair(Rules.track(power, 0, none), Rules.track(plain, 0, none)), 1e-9);
    assertEquals(0.15, rules.pair(Rules.track(plain, 0, none), Rules.track(plain + 1, 0, none)), 1e-9);
    // In the escape area (not the courtyard) a pair keeps its class against a power net.
    long escape = rules.maskAt(130, -165, 0);
    assertEquals(0.2, rules.pair(Rules.track(pair, 0, escape), Rules.track(power, 0, escape)), 1e-9);
    assertEquals(0.15, rules.pair(Rules.track(plain, 0, escape), Rules.track(power, 0, escape)), 1e-9);
    // A pair necks down to 0.1 / 0.1 at the FPGA's pins, and keeps its width away from them.
    long neck = rules.maskAt(144, -140, 0);
    assertEquals(0.1, rules.widthIn(pair, 0, neck), 1e-9);
    assertEquals(0.1, rules.pair(Rules.track(pair, 0, neck), Rules.track(plain, 0, neck)), 1e-9);
    assertEquals(0.205, rules.widthIn(pair, 0, none), 1e-9);
    // +5V may not be narrower than 0.5 mm, wherever it may be (but in a NECK_PWR area).
    assertEquals(2.0, rules.widthIn(five, 0, none), 1e-9);
    assertEquals(0.5, rules.locals.leastWidth(five), 1e-9);
    assertEquals(0.0, rules.locals.leastWidth(plain), 1e-9);
    // A stub no wider than its pad: down to the pad's width, but not below a rule's minimum there
    // or the board's.
    assertEquals(0.5, rules.leastIn(five, 0, none), 1e-9);
    assertEquals(rules.minWidth, rules.leastIn(power, 0, none), 1e-9);
    assertEquals(0.5, rules.cappedIn(five, 0, none, 0.3), 1e-9);
    assertEquals(1.0, rules.cappedIn(five, 0, none, 1.0), 1e-9);
    assertEquals(2.0, rules.cappedIn(five, 0, none, 3.0), 1e-9);
    assertEquals(0.3, rules.cappedIn(power, 0, none, 0.3), 1e-9);
    assertEquals(rules.minWidth, rules.cappedIn(power, 0, none, 0.01), 1e-9);
  }

  /**
   * A net made after the rules were read (a differential pair's lead or wide net) and given its
   * pair's class in the copy of the rules the routing uses is of that class to the custom rules:
   * in the mainboard's escape area it keeps the pairs' 0.2, not the 0.15 of every other net.
   */
  @Test
  void aNetMadeAfterTheRulesIsOfTheClassItIsGiven() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    Rules rules = design.board.rules.copy();
    int pair = design.netIds.get("/mpu/ETH_TRD0_N");
    int power = design.netIds.get("+1V8");
    int made = 100000;
    rules.netClearance.put(made, rules.clearance(pair));
    long escape = rules.maskAt(130, -165, 0);
    assertEquals(0.15, rules.pair(Rules.track(made, 0, escape), Rules.track(power, 0, escape)), 1e-9);
    rules.locals.netClass.put(made, rules.locals.classOf(pair));
    assertEquals(0.2, rules.pair(Rules.track(made, 0, escape), Rules.track(power, 0, escape)), 1e-9);
    // (the rules as read do not know it)
    assertEquals("Default", design.board.rules.locals.classOf(made));
  }

  /**
   * What a fixed item is inflated by ({@code Locals.View.owed}): all it asks where the class
   * clearances hold; where a rule lets the differential pairs closer (the neck-down at the FPGA's
   * pins), only the pairs' clearance: every other net carries the rest itself, and inflating the
   * item by all it asks counted that twice.
   */
  @Test
  void whereARuleLetsSomeNetsCloserAnItemIsInflatedForThem() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    Rules rules = design.board.rules;
    Locals.View view = rules.view(design.board.nets().keySet());
    int gnd = design.netIds.get("GND");
    int plain = design.netIds.get("/+15");
    Locals.Place neck = rules.locals.placeAt(144, -140, 0);
    Locals.Place ball = rules.locals.placeAt(150.5, -150.5, 0); // in the FPGA's courtyard, no neck-down
    Locals.Place none = rules.locals.placeAt(10, -10, 0);
    assertEquals(0.15, view.ask(gnd, Locals.VIA, neck), 1e-9);
    assertEquals(0.1, view.baseClearance(neck), 1e-9);
    assertEquals(0.1, view.owed(gnd, Locals.VIA, neck), 1e-9);
    assertEquals(0.1, view.owed(plain, Locals.PAD, neck), 1e-9);
    for (Locals.Place p : new Locals.Place[] {ball, none}) {
      assertEquals(view.ask(gnd, Locals.VIA, p), view.owed(gnd, Locals.VIA, p), 1e-9);
      assertEquals(view.ask(plain, Locals.PAD, p), view.owed(plain, Locals.PAD, p), 1e-9);
    }
  }

  /**
   * A plan near the edge of an area keeps what either side of it asks: where a vertex may be in the
   * area or not, a power trace there may be held to its class.
   */
  @Test
  void aPlaceNearTheEdgeOfAnAreaAsksTheLargerClearance() throws Exception {
    Design design = Dsn.readDsn("boards-large/omnibone-mainboard.dsn");
    Rules rules = design.board.rules;
    Locals.View view = rules.view(design.board.nets().keySet());
    int power = design.netIds.get("+1V8");
    Locals.Place deep = rules.locals.placeAt(150, -148, 0);
    Locals.Place edge = rules.locals.placeAt(126, -148, 0); // on the escape area's edge
    Locals.Place out = rules.locals.placeAt(100, -60, 0);
    assertEquals(0.15, view.ask(power, Locals.TRACK, deep), 1e-9);
    assertEquals(0.2, view.ask(power, Locals.TRACK, edge), 1e-9); // the area's rule may not hold
    assertEquals(0.2, view.ask(power, Locals.TRACK, out), 1e-9);
    assertEquals(1.0, view.scale(out), 1e-12); // nothing changed there
    assertTrue(view.scale(deep) <= 1.0);
  }

  /** The traces checked as KiCad does: the rule of the place each stretch is in. */
  @Test
  void theCheckOfTracesKeepsTheRuleOfThePlaceTheyAreIn() throws Exception {
    Design design = gapBoard(true);
    Rules rules = design.board.rules;
    assertTrue(rules.local());
    // A trace through the gap, 0.175 from each wall: clean in the area, where 0.15 holds.
    List<double[]> through = List.of(new double[] {2, -5}, new double[] {18, -5});
    assertTrue(Drc.check(design.board, java.util.Map.of(1, through), java.util.Map.of(1, 0), 0).isEmpty());
    // The same trace without the rules is too close to the walls.
    design = gapBoard(false);
    assertFalse(Drc.check(design.board, java.util.Map.of(1, through), java.util.Map.of(1, 0), 0).isEmpty());
  }

  /** A gap only the area's rule lets a trace through: routed with it, not without. */
  @Test
  void anAreaThatRelaxesTheClearanceLetsATraceThrough() throws Exception {
    for (boolean withRules : new boolean[] {false, true}) {
      Design design = gapBoard(withRules);
      RoutingResult result = Router.routeBoard(design.board);
      assertEquals(withRules ? 0 : 1, result.unrouted.size(), "with the rules " + withRules);
      assertTrue(result.violations.isEmpty(), result.violations::toString);
      if (withRules) {
        Path ses = tmp.resolve("gap.ses");
        Ses.writeSes(design, result, ses.toString());
        Check.Measured m = Check.measure(design, ses.toString());
        assertTrue(m.ok(), m::toString);
      }
    }
  }

  /**
   * A ball field at 1.0 mm with 0.5 mm balls, the clearance 0.16: a 0.2 mm trace cannot pass
   * between two balls, so the middle ball (two rings in) is unreachable on one layer. Necked down inside the
   * part's courtyard, its trace passes, and is written narrower there and at its width outside.
   */
  @Test
  void aTraceNecksDownBetweenTheBallsOfAFinePitchPart() throws Exception {
    Design design = ballBoard(true);
    Router.Necked n = Router.neck(design.board);
    // (0.14 while a ball's 16-gon had a corner on each axis: two corners faced each other across a gap)
    assertTrue(n.said().contains("U1 to 0.15 mm"), n.said());
    // Only the nets that end on the part are necked in there: a trace of another net keeps its
    // width, so none narrows in the courtyard, passes through and widens again.
    to.etc.rr.board.Pad ball = null;
    for (to.etc.rr.board.Component c : n.board().components) {
      if (c.reference.equals("U1")) {
        for (to.etc.rr.board.Pad p : n.board().pads) {
          if (p.padId == c.pads.get(0)) {
            ball = p;
          }
        }
      }
    }
    assertTrue(ball != null && ball.netId >= 0);
    Rules necked = n.board().rules;
    long inside = necked.maskAt(ball.centre()[0], ball.centre()[1], 0);
    assertEquals(0.15, necked.widthIn(ball.netId, 0, inside), 1e-9);
    assertEquals(0.2, necked.widthIn(987654, 0, inside), 1e-9); // a net with no pad on U1
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(0, result.unrouted.size(), result.stats.necked);
    assertTrue(result.violations.isEmpty(), result.violations::toString);
    Path ses = tmp.resolve("balls.ses");
    Ses.writeSes(design, result, ses.toString(), false);
    String text = Files.readString(ses);
    Matcher m = Pattern.compile("\\(wire \\(path F\\.Cu (\\d+) ").matcher(text);
    java.util.Set<String> widths = new java.util.TreeSet<>();
    while (m.find()) {
      widths.add(m.group(1));
    }
    assertEquals(java.util.Set.of("1500", "2000"), widths, text); // 0.1 um units
    Check.Measured measured = Check.measure(design, ses.toString());
    assertTrue(measured.ok(), measured::toString);

    // Without the board's minimum width (no KiCad files), nothing is necked: unreachable.
    Design plain = ballBoard(false);
    assertNull(plain.board.rules.locals);
    assertEquals("", Router.neck(plain.board).said());
    assertEquals(1, Router.routeBoard(plain.board).unrouted.size());
  }

  /**
   * One net of the board is narrower than the rest (a class of its own here; a net narrowed to
   * reach a fine-pitch pad is the same to the maps). Every other net then weighs more than the
   * narrowest trace, by its class; but inside the ball field it is necked down like any other, and
   * the gap between two balls that has room for one necked trace must take it. (It took none: the
   * whole class weight was put on the gate, and on a board with one such net no trace passed
   * between two balls of any fine-pitch part.)
   */
  @Test
  void aNarrowerNetElsewhereDoesNotCloseTheGapsBetweenTheBalls() throws Exception {
    Design design = ballBoard(true, true);
    Rules rules = design.board.rules;
    int mid = design.netIds.get("MID");
    assertEquals(0.127, rules.baseWidth(), 1e-9);
    assertEquals(0.2, rules.width(mid), 1e-9);
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(0, result.unrouted.size(), "the middle ball's trace passes between the balls");
    assertTrue(result.violations.isEmpty(), result.violations::toString);
    Path ses = tmp.resolve("balls-thin.ses");
    Ses.writeSes(design, result, ses.toString(), false);
    Check.Measured measured = Check.measure(design, ses.toString());
    assertTrue(measured.ok(), measured::toString);

    // What a wire puts on a gate: inside the part less than its weight, outside all of it.
    Board necked = Router.neck(design.board).board();
    Locals.View view = necked.rules.view(necked.nets().keySet());
    double[] inside = view.shares(necked.rules.locals.placeAt(10.5, -5.5, 0));
    double[] outside = view.shares(necked.rules.locals.placeAt(2.0, -5.0, 0));
    assertSame(Locals.View.WHOLE, outside);
    assertTrue(inside[view.kind(mid)] < 0.9, java.util.Arrays.toString(inside));
    assertEquals(1.0, inside[view.kind(design.netIds.get("THIN"))], 1e-12);
  }

  /**
   * A net of a 1.0 mm class between two 0.4 mm pads, with pads of another net 0.4 mm either side of
   * the first: at its full width the trace cannot leave that pad (it would come 0.1 mm from them).
   * Near the pads it ends on it is no wider than they are, and at its width between; with that
   * switched off the whole net is narrowed to reach the pad ({@code Router.reach}).
   */
  @Test
  void aWideTraceIsNoWiderThanThePadItEndsOn() throws Exception {
    Design design = endsBoard();
    Router.Necked n = Router.ends(design.board);
    assertEquals("1 net ends no wider than the pads they end on", n.said());
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(0, result.unrouted.size(), result.stats.necked);
    assertTrue(result.violations.isEmpty(), result.violations::toString);
    Path ses = tmp.resolve("ends.ses");
    Ses.writeSes(design, result, ses.toString(), false);
    String text = Files.readString(ses);
    Matcher m = Pattern.compile("\\(wire \\(path F\\.Cu (\\d+) ").matcher(text);
    java.util.Set<String> widths = new java.util.TreeSet<>();
    while (m.find()) {
      widths.add(m.group(1));
    }
    assertEquals(java.util.Set.of("10000", "2000", "4000"), widths, text); // 0.1 um units
    Check.Measured measured = Check.measure(design, ses.toString());
    assertTrue(measured.ok(), measured::toString);

    // with that off the pad cannot be left at the net's width, and is left,
    to.etc.rr.plan.Options off = new to.etc.rr.plan.Options();
    off.ends = false;
    RoutingResult none = Router.routeBoard(endsBoard().board, Router.args().options(off));
    assertFalse(none.stats.buriedPads.isEmpty());
    assertTrue(none.stats.narrowed.isEmpty());
    // unless whole nets may be narrowed: then all of it is
    off.narrowNets = true;
    Design plain = endsBoard();
    RoutingResult without = Router.routeBoard(plain.board, Router.args().options(off));
    assertEquals(0, without.unrouted.size());
    assertFalse(without.stats.narrowed.isEmpty());
    Path other = tmp.resolve("ends-off.ses");
    Ses.writeSes(plain, without, other.toString(), false);
    String narrowed = Files.readString(other);
    assertTrue(narrowed.contains("(path F.Cu "), narrowed);
    assertFalse(narrowed.contains("(path F.Cu 10000 "), "the whole net is narrowed");
  }

  /**
   * A pad that stands nearer to the pads beside it than a trace of its net may come to them leaves
   * a trace as wide as itself no room: the end on it is narrower than the pad by twice what is
   * short, and a step.
   */
  @Test
  void theEndOnAPadPinchedByItsNeighboursIsNarrowerThanThePad() throws Exception {
    Design design = endsBoard();
    to.etc.rr.board.Pad first = null;
    for (to.etc.rr.board.Pad p : design.board.pads) {
      double[] c = p.centre();
      if (Math.abs(c[0] - 4.0) < 1e-6 && Math.abs(c[1] + 5.0) < 1e-6) {
        first = p;
      }
    }
    assertTrue(first != null);
    // the pads beside it are 0.4 mm away and 0.2 is asked: nothing is short
    assertEquals(0.0, Math.max(0.0, Router.pinched(design.board, first)), 1e-9);
    assertEquals(0.4, Router.endWidth(design.board, first, 0.4), 1e-9);
    design.board.rules.addMargin(0.21); // now 0.41 is asked
    assertEquals(0.01, Router.pinched(design.board, first), 1e-9);
    assertEquals(0.375, Router.endWidth(design.board, first, 0.4), 1e-9);
  }

  /**
   * An end area is made whatever the trace's width against the pad's where the trace would stand
   * out of the pad by more than the routing margin (or the pad is pinched): the 0.4 mm pad with a
   * margin of 0.01 needs one for a 0.43 mm trace, not for a 0.42 mm one. (Before, this went by
   * the 5 um rounding of the end's width: a 0.561 mm pad got one, a 0.56 mm pad not.)
   */
  @Test
  void anEndAreaWhereTheTraceStandsOutOfThePadByMoreThanTheMargin() throws Exception {
    Design design = endsBoard();
    to.etc.rr.board.Pad first = null;
    for (to.etc.rr.board.Pad p : design.board.pads) {
      double[] c = p.centre();
      if (Math.abs(c[0] - 4.0) < 1e-6 && Math.abs(c[1] + 5.0) < 1e-6) {
        first = p;
      }
    }
    assertTrue(first != null);
    design.board.rules.margin = 0.01;
    assertFalse(Router.squeezed(design.board, first, 0.4, 0.42));
    assertTrue(Router.squeezed(design.board, first, 0.4, 0.43));
    assertFalse(Router.squeezed(design.board, first, 0.4, 0.4));
    design.board.rules.addMargin(0.21); // pinched now (0.41 is asked beside it)
    assertTrue(Router.squeezed(design.board, first, 0.4, 0.4));
  }

  /**
   * The area in which a wide trace stays as narrow as the pad it ends on reaches over the foreign
   * pads beside that pad, as far as the trace at its full width keeps from them: where the full
   * width begins it is clear of them.
   */
  @Test
  void theAreaOfANarrowedEndReachesOverThePadsBesideIt() throws Exception {
    Design design = endsBoard();
    to.etc.rr.board.Pad first = null;
    for (to.etc.rr.board.Pad p : design.board.pads) {
      double[] c = p.centre();
      if (Math.abs(c[0] - 4.0) < 1e-6 && Math.abs(c[1] + 5.0) < 1e-6) {
        first = p;
      }
    }
    assertTrue(first != null);
    org.locationtech.jts.geom.Geometry zone = Router.endZone(design.board, first, 1.0);
    // the pad is 0.4 across at (4, -5): grown by the trace's width it reaches y = -3.8; the pad of
    // the other net beside it ends at y = -4.0, and a 1.0 mm trace keeps 0.5 + 0.2 from it
    assertTrue(zone.contains(to.etc.rr.geom.Geo.point(4.0, -3.9)));
    assertTrue(zone.contains(to.etc.rr.geom.Geo.point(4.0, -3.35)));
    assertFalse(zone.contains(to.etc.rr.geom.Geo.point(4.0, -3.2)));
    // away from the pads beside it, the trace's width from the pad and no more
    assertTrue(zone.contains(to.etc.rr.geom.Geo.point(5.15, -5.0)));
    assertFalse(zone.contains(to.etc.rr.geom.Geo.point(5.3, -5.0)));
  }

  /**
   * Net W (1.0 mm) ends on a 0.4 mm pad between two pads of B, on a 0.6 mm pad with nothing beside
   * it, and on a row of four 0.4 mm pins of one part: an end area at 0.4 round the first, one of
   * its own at 0.6 round the second (6 mm away: not as narrow as the first), and none over the
   * row, which the trace lies across as on one pad 1.2 mm wide (the user, 2026-11-22, of BUS_5V_F
   * on Q2's pins 5 to 8). Routed with no violation.
   */
  @Test
  void eachEndAreaHasItsOwnWidthAndARowOfPinsIsOnePad() throws Exception {
    Design design = rowsBoard();
    Router.Necked n = Router.ends(design.board);
    to.etc.rr.board.Locals l = n.board().rules.locals;
    java.util.Map<String, to.etc.rr.board.Pad> pads = new java.util.HashMap<>();
    for (to.etc.rr.board.Pad p : design.board.pads) {
      pads.put(p.name, p);
    }
    List<Double> widths = new java.util.ArrayList<>();
    for (var e : l.ends.entrySet()) {
      to.etc.rr.board.Locals.Area area = l.areas.get(e.getKey());
      if (!area.name.equals("ends of W")) {
        continue;
      }
      widths.add(e.getValue().width());
      for (int k = 1; k <= 4; k++) {
        assertFalse(area.shape.intersects(pads.get("Q1-" + k).shape), "the row is not narrowed: Q1-" + k);
      }
      if (area.shape.intersects(pads.get("P1-1").shape)) {
        assertEquals(0.4, e.getValue().width(), 1e-9);
        assertFalse(area.shape.intersects(pads.get("P3-1").shape));
      } else {
        assertTrue(area.shape.intersects(pads.get("P3-1").shape));
        assertEquals(0.6, e.getValue().width(), 1e-9);
      }
    }
    assertEquals(2, widths.size(), widths::toString);
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(0, result.unrouted.size(), result.stats.necked);
    assertTrue(result.violations.isEmpty(), result.violations::toString);
  }

  // -- boards ------------------------------------------------------------------------------

  /**
   * As {@link #endsBoard}, with W's far pad replaced: a 0.6 mm pad P3 at (10, -2) and a part Q1 of
   * four 1.2 x 0.4 mm pins of W at x 16, y -8 to -6.2 (0.6 mm apart).
   */
  private Design rowsBoard() throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("rows"));
    String dsn =
        """
        (pcb rows
          (parser (host_cad weaveengine))
          (resolution um 10)
          (unit um)
          (structure
            (layer F.Cu (type signal))
            (boundary (path pcb 0 0 0 20000 0 20000 -10000 0 -10000 0 0))
            (rule (width 200) (clearance 200))
          )
          (placement
            (component IMG (place P1 4000 -5000 front 0) (place X1 4000 -4200 front 0) (place X2 4000 -5800 front 0))
            (component IMG6 (place P3 10000 -2000 front 0))
            (component ROW (place Q1 16000 -8000 front 0))
          )
          (library
            (image IMG (pin SQ 1 0 0))
            (image IMG6 (pin SQ6 1 0 0))
            (image ROW (pin BAR 1 0 0) (pin BAR 2 0 600) (pin BAR 3 0 1200) (pin BAR 4 0 1800))
            (padstack SQ (shape (polygon F.Cu 0 -200 -200 200 -200 200 200 -200 200 -200 -200)) (attach off))
            (padstack SQ6 (shape (polygon F.Cu 0 -300 -300 300 -300 300 300 -300 300 -300 -300)) (attach off))
            (padstack BAR (shape (polygon F.Cu 0 -600 -200 600 -200 600 200 -600 200 -600 -200)) (attach off))
          )
          (network
            (net W (pins P1-1 P3-1 Q1-1 Q1-2 Q1-3 Q1-4))
            (net B (pins X1-1 X2-1))
            (class kicad_default B (rule (width 200) (clearance 200)))
            (class wide W (rule (width 1000) (clearance 200)))
          )
          (wiring)
        )
        """;
    Files.writeString(dir.resolve("rows.dsn"), dsn, StandardCharsets.UTF_8);
    Files.writeString(
        dir.resolve("rows.kicad_pcb"),
        """
        (kicad_pcb (version 20240108) (generator "test")
          (layers (0 "F.Cu" signal))
          (footprint "IMG6" (layer "F.Cu") (at 10 2)
            (property "Reference" "P3" (at 0 0) (layer "F.SilkS"))
            (fp_rect (start -0.5 -0.5) (end 0.5 0.5) (stroke (width 0.05) (type solid)) (fill none) (layer "F.CrtYd")))
        )
        """,
        StandardCharsets.UTF_8);
    return Dsn.readDsn(dir.resolve("rows.dsn").toString());
  }

  /**
   * The map notes, per vertex, the base width the copper it stands on was grown for ({@code
   * PlanarMap.vBase}): a pad just outside a neck's area is grown for the board's base, though a
   * point of its grown outline may be in the area, where the place's own base is the neck's; a
   * pad deep in the area is grown for the neck's.
   */
  @Test
  void theMapKnowsTheBaseItsCopperWasGrownFor() throws Exception {
    Design design = endsBoard();
    to.etc.rr.board.Board board = design.board;
    to.etc.rr.board.Locals l = new to.etc.rr.board.Locals();
    int bit =
        l.area(
            "neck",
            to.etc.rr.geom.Geo.F.toGeometry(new org.locationtech.jts.geom.Envelope(4.3, 19.0, -8.0, -2.0)),
            null);
    l.necks.put(bit, 0.1);
    l.prepare(to.etc.rr.io.Kicad.reach(board.rules, l));
    board.rules.locals = l;
    to.etc.rr.topo.PlanarMap m = to.etc.rr.topo.PlanarMap.build(board, 0);
    assertTrue(m.vBase != null);
    int outside = 0;
    int maybe = 0;
    int inside = 0;
    for (int v = 0; v < m.numVertices; v++) {
      if (Math.hypot(m.vx[v] - 4.0, m.vy[v] + 5.0) < 0.75) { // on P1, 0.1 mm outside the area
        assertEquals(0.2, m.vBase[v], 1e-12);
        outside++;
        if (m.view.baseWidth(l.placeAt(m.vx[v], m.vy[v], 0)) < 0.15) {
          maybe++;
        }
      } else if (Math.hypot(m.vx[v] - 16.0, m.vy[v] + 5.0) < 0.75) { // on P2, 2.8 mm inside it
        assertEquals(0.1, m.vBase[v], 1e-12);
        inside++;
      }
    }
    assertTrue(outside >= 4, "vertices on P1: " + outside);
    assertTrue(maybe >= 1, "a vertex of P1's grown outline whose place may be the neck's");
    assertTrue(inside >= 4, "vertices on P2: " + inside);
    // a gate's capacity with no base known for its ends is the place's own
    to.etc.rr.board.Locals.Place p = l.placeAt(4.6, -5.0, 0);
    assertEquals(m.view.capacity(0.3, p, m.pitch), m.view.capacity(0.3, p, m.pitch, Double.NaN, Double.NaN), 0.0);
  }

  /**
   * 20 x 10 mm, one layer; a net W of a class 1.0 mm wide between 0.4 mm pads at (4, -5) and (16,
   * -5); pads of a net B at (4, -4.2) and (4, -5.8), 0.4 mm from the first pad of W. With a KiCad
   * board beside it (for the minimum width).
   */
  private Design endsBoard() throws Exception {
    Path dir = Files.createDirectories(tmp.resolve("ends"));
    String dsn =
        """
        (pcb ends
          (parser (host_cad weaveengine))
          (resolution um 10)
          (unit um)
          (structure
            (layer F.Cu (type signal))
            (boundary (path pcb 0 0 0 20000 0 20000 -10000 0 -10000 0 0))
            (rule (width 200) (clearance 200))
          )
          (placement
            (component IMG (place P1 4000 -5000 front 0) (place P2 16000 -5000 front 0)
              (place X1 4000 -4200 front 0) (place X2 4000 -5800 front 0))
          )
          (library
            (image IMG (pin SQ 1 0 0))
            (padstack SQ (shape (polygon F.Cu 0 -200 -200 200 -200 200 200 -200 200 -200 -200)) (attach off))
          )
          (network
            (net W (pins P1-1 P2-1))
            (net B (pins X1-1 X2-1))
            (class kicad_default B (rule (width 200) (clearance 200)))
            (class wide W (rule (width 1000) (clearance 200)))
          )
          (wiring)
        )
        """;
    Files.writeString(dir.resolve("ends.dsn"), dsn, StandardCharsets.UTF_8);
    Files.writeString(
        dir.resolve("ends.kicad_pcb"),
        """
        (kicad_pcb (version 20240108) (generator "test")
          (layers (0 "F.Cu" signal))
          (footprint "IMG" (layer "F.Cu") (at 16 5)
            (property "Reference" "P2" (at 0 0) (layer "F.SilkS"))
            (fp_rect (start -0.5 -0.5) (end 0.5 0.5) (stroke (width 0.05) (type solid)) (fill none) (layer "F.CrtYd")))
        )
        """,
        StandardCharsets.UTF_8);
    return Dsn.readDsn(dir.resolve("ends.dsn").toString());
  }

  /**
   * 20 x 10 mm, one layer, pads of net A at x 2 and 18; a wall across at x 10 with a gap of 0.55 mm
   * round y -5: a 0.2 mm trace at the clearance of 0.2 needs 0.6. With the rules, a rule area GAP
   * over the gap where the clearance is 0.15.
   */
  private Design gapBoard(boolean withRules) throws Exception {
    Path dir = Files.createDirectories(tmp.resolve(withRules ? "gap-rules" : "gap"));
    String dsn =
        """
        (pcb gap
          (parser (host_cad weaveengine))
          (resolution um 10)
          (unit um)
          (structure
            (layer F.Cu (type signal))
            (boundary (path pcb 0 0 0 20000 0 20000 -10000 0 -10000 0 0))
            (keepout "" (polygon F.Cu 0 9500 1000 10500 1000 10500 -4725 9500 -4725))
            (keepout "" (polygon F.Cu 0 9500 -5275 10500 -5275 10500 -11000 9500 -11000))
            (rule (width 200) (clearance 200))
          )
          (placement
            (component IMG (place P1 2000 -5000 front 0) (place P2 18000 -5000 front 0))
          )
          (library
            (image IMG (pin SQ 1 0 0))
            (padstack SQ (shape (polygon F.Cu 0 -400 -400 400 -400 400 400 -400 400 -400 -400)) (attach off))
          )
          (network
            (net A (pins P1-1 P2-1))
            (class kicad_default A (rule (width 200) (clearance 200)))
          )
          (wiring)
        )
        """;
    Files.writeString(dir.resolve("gap.dsn"), dsn, StandardCharsets.UTF_8);
    if (withRules) {
      Files.writeString(
          dir.resolve("gap.kicad_pcb"),
          """
          (kicad_pcb (version 20240108) (generator "test")
            (layers (0 "F.Cu" signal))
            (zone (net 0) (net_name "") (layers "F.Cu") (name "GAP")
              (keepout (tracks allowed) (vias allowed) (pads allowed) (copperpour allowed) (footprints allowed))
              (polygon (pts (xy 9 4) (xy 11 4) (xy 11 6) (xy 9 6))))
          )
          """,
          StandardCharsets.UTF_8);
      Files.writeString(
          dir.resolve("gap.kicad_dru"),
          """
          (version 1)
          (rule "gap"
            (condition "A.intersectsArea('GAP') && B.intersectsArea('GAP')")
            (constraint clearance (min 0.15mm)))
          """,
          StandardCharsets.UTF_8);
    }
    return Dsn.readDsn(dir.resolve("gap.dsn").toString());
  }

  /**
   * One layer; a part U1 of 25 0.5 mm balls at 1.0 mm round (10, -5), each of its own net but the
   * middle one, which goes to a pad at (18, -5); the clearance 0.16, the width 0.2. With the KiCad
   * board, U1's courtyard (6 x 6 mm) and the board's minimum width (0.127).
   */
  private Design ballBoard(boolean withKicad) throws Exception {
    return ballBoard(withKicad, false);
  }

  /**
   * The same, and with {@code thin} a net THIN of a 0.127 mm class between two pads at the left
   * edge, well away from the part.
   */
  private Design ballBoard(boolean withKicad, boolean thin) throws Exception {
    Path dir = Files.createDirectories(tmp.resolve((withKicad ? "balls-kicad" : "balls") + (thin ? "-thin" : "")));
    StringBuilder pins = new StringBuilder();
    StringBuilder nets = new StringBuilder();
    int k = 0;
    for (int i = -2; i <= 2; i++) {
      for (int j = -2; j <= 2; j++) {
        k++;
        pins.append("(pin RND ").append(k).append(' ').append(i * 1000).append(' ').append(j * 1000).append(") ");
        if (i != 0 || j != 0) {
          nets.append("(net N").append(k).append(" (pins U1-").append(k).append(")) ");
        }
      }
    }
    String dsn =
        """
        (pcb balls
          (parser (host_cad weaveengine))
          (resolution um 10)
          (unit um)
          (structure
            (layer F.Cu (type signal))
            (boundary (path pcb 0 0 0 20000 0 20000 -10000 0 -10000 0 0))
            (rule (width 200) (clearance 160))
          )
          (placement
            (component BGA (place U1 10000 -5000 front 0))
            (component PADS (place P1 18000 -5000 front 0)%s)
          )
          (library
            (image BGA %s)
            (image PADS (pin SQ 1 0 0))
            (padstack RND (shape (circle F.Cu 500)) (attach off))
            (padstack SQ (shape (polygon F.Cu 0 -400 -400 400 -400 400 400 -400 400 -400 -400)) (attach off))
          )
          (network
            (net MID (pins U1-13 P1-1))
            %s
            (class kicad_default MID (rule (width 200) (clearance 160)))
            %s
          )
          (wiring)
        )
        """
            .formatted(
                thin ? " (place P2 2000 -2000 front 0) (place P3 2000 -8000 front 0)" : "",
                pins,
                nets,
                thin ? "(net THIN (pins P2-1 P3-1)) (class thin THIN (rule (width 127) (clearance 160)))" : "");
    Files.writeString(dir.resolve("balls.dsn"), dsn, StandardCharsets.UTF_8);
    if (withKicad) {
      Files.writeString(
          dir.resolve("balls.kicad_pcb"),
          """
          (kicad_pcb (version 20240108) (generator "test")
            (layers (0 "F.Cu" signal))
            (footprint "BGA" (layer "F.Cu") (at 10 5)
              (property "Reference" "U1" (at 0 0) (layer "F.SilkS"))
              (fp_rect (start -3 -3) (end 3 3) (stroke (width 0.05) (type solid)) (fill none) (layer "F.CrtYd")))
          )
          """,
          StandardCharsets.UTF_8);
    }
    Design d = Dsn.readDsn(dir.resolve("balls.dsn").toString());
    for (Pad p : d.board.pads) {
      assertTrue(p.radius == null || Math.abs(p.radius - 0.25) < 1e-9);
    }
    return d;
  }
}
