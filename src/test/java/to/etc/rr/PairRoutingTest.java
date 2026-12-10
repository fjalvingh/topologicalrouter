package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.LineString;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.plan.Options;
import to.etc.rr.plan.PairNets;
import to.etc.rr.plan.Pairs;

/** Differential pairs routed as pairs ({@link PairNets}). */
class PairRoutingTest {
  /**
   * The pair D (nets 0 and 1, gap 0.2) from two pads at x = 5 to two at x = 25, front only, pads
   * 0.6 x 0.4 at y = 9.6 and 10.4 (P below); {@code swapped}: at x = 25 N is below. With {@code
   * wall} a keepout across the front at x = 15. A single net beside it (net 2, y = 4).
   */
  static Board pairBoard(boolean swapped, boolean wall) {
    Set<Integer> front = Set.of(0);
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    board.netNames.put(2, "S");
    board.pads.add(Pad.rect(0, 5, 9.6, 0.6, 0.4, 0, 0.0, "J1-1", front));
    board.pads.add(Pad.rect(1, 5, 10.4, 0.6, 0.4, 1, 0.0, "J1-2", front));
    board.pads.add(Pad.rect(2, 25, swapped ? 10.4 : 9.6, 0.6, 0.4, 0, 0.0, "U1-1", front));
    board.pads.add(Pad.rect(3, 25, swapped ? 9.6 : 10.4, 0.6, 0.4, 1, 0.0, "U1-2", front));
    board.pads.add(Pad.rect(4, 5, 4, 0.6, 0.4, 2, 0.0, "J1-3", front));
    board.pads.add(Pad.rect(5, 25, 4, 0.6, 0.4, 2, 0.0, "U1-3", front));
    if (wall) {
      board.addKeepout(
          RouterTest.pts(new double[] {14.5, 0}, new double[] {15.5, 0}, new double[] {15.5, 20}, new double[] {14.5, 20}),
          front);
    }
    board.pairs = new ArrayList<>(List.of(new Pair("D", 0, 1, 0.2, 0.2, Double.NaN, Map.of())));
    return board;
  }

  static RoutingResult route(Board board) {
    Options o = new Options();
    o.pairs = true;
    return RouterTest.route(board, o);
  }

  /**
   * Every two traces of different nets on a layer are apart by the clearance at least, and none
   * comes nearer a pad of another net than that (the pads as given, not as routed).
   */
  static void assertApart(Board given, RoutingResult r) {
    Rules rules = given.rules;
    List<Integer> ids = new ArrayList<>(r.polylines.keySet());
    for (int i = 0; i < ids.size(); i++) {
      int a = ids.get(i);
      LineString la = Geo.line(r.polylines.get(a));
      int na = r.wireNet.get(a);
      for (int j = i + 1; j < ids.size(); j++) {
        int b = ids.get(j);
        if (!r.wireLayer.get(a).equals(r.wireLayer.get(b)) || na == r.wireNet.get(b)) {
          continue;
        }
        double gap = la.distance(Geo.line(r.polylines.get(b))) - rules.width(na) / 2.0 - rules.width(r.wireNet.get(b)) / 2.0;
        assertTrue(gap >= rules.clearance - 1e-6, "wires " + a + " and " + b + " " + gap + " apart");
      }
      for (Pad p : given.pads) {
        if (p.netId != na && p.on(r.wireLayer.get(a))) {
          double gap = la.distance(p.shape) - rules.width(na) / 2.0;
          assertTrue(gap >= rules.clearance - 1e-6, "wire " + a + " " + gap + " from pad " + p.name);
        }
      }
      for (Pad v : r.vias) {
        if (v.netId != na) {
          double gap = la.distance(v.shape) - rules.width(na) / 2.0;
          assertTrue(gap >= rules.clearance - 1e-6, "wire " + a + " " + gap + " from a via of net " + v.netId);
        }
      }
    }
  }

  /** On one layer: the pair is laid as a pair, its two traces at the gap nearly all the way, every clearance kept. */
  @Test
  void aPairIsRoutedAsAPair() {
    Board board = pairBoard(false, false);
    RoutingResult r = route(board);
    assertTrue(r.unrouted.isEmpty(), () -> "open " + r.unrouted);
    assertEquals(3, r.stats.connections); // (the pair's two and S)
    assertEquals(3, r.stats.routed);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.routed());
    assertEquals("routed as a pair", rep.how());
    assertTrue(rep.share() > 0.9, () -> "coupled " + rep.share());
    assertTrue(rep.differ() < 0.05, () -> "skew " + rep.differ());
    assertApart(board, r);
    // each net's trace runs from its pad to its pad
    for (int net : List.of(0, 1)) {
      List<double[]> ends = new ArrayList<>();
      for (var e : r.polylines.entrySet()) {
        if (r.wireNet.get(e.getKey()) == net) {
          ends.add(e.getValue().get(0));
          ends.add(e.getValue().get(e.getValue().size() - 1));
        }
      }
      for (Pad p : board.pads) {
        if (p.netId == net) {
          assertTrue(ends.stream().anyMatch(q -> RouterTest.dist(q, p.centre()) < 1e-6), "no trace ends on " + p.name);
        }
      }
    }
    assertTrue(r.stats.paired.startsWith("1 differential pair routed as pairs"), r.stats.paired);
  }

  /** Across a wall on the front: the pair changes layer through two vias side by side, and back. */
  @Test
  void aPairChangesLayerThroughAPairOfVias() {
    Board board = pairBoard(false, true);
    RoutingResult r = route(board);
    assertTrue(
        r.unrouted.isEmpty(),
        () -> "open " + r.unrouted + " " + r.connections.get(r.unrouted.get(0)).netId + " " + r.stats.paired + " " + r.pairs + " why " + r.why);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.routed());
    assertEquals(rep.p().vias(), rep.n().vias());
    assertTrue(rep.p().vias() >= 2);
    assertEquals(List.of(0, 1), rep.p().layers());
    assertTrue(rep.share() > 0.7, () -> "coupled " + rep.share());
    assertApart(board, r);
  }

  /**
   * At x = 25 N is where P would arrive: going straight the two would cross. Each end faces the side
   * that keeps P on the left (no swap of P and N), so with no vias the wide route must turn round
   * its own end, tighter than the pair's pitch, or arrive from the wrong side: its sides cannot be
   * laid. The pair is left open, both nets, and said why.
   */
  @Test
  void aPairWhoseNetsWouldCrossIsLeftOpen() {
    Board board = pairBoard(true, false);
    Options o = new Options();
    o.pairs = true;
    o.vias = false;
    RoutingResult r = RouterTest.route(board, o);
    Pairs.Report rep = r.pairs.get(0);
    assertFalse(rep.routed());
    assertTrue(rep.how().endsWith(": left open"), rep.how());
    assertEquals(3, r.stats.connections);
    assertEquals(1, r.stats.routed); // (the single net S)
    for (int net : r.wireNet.values()) {
      assertTrue(net == 2);
    }
  }

  /**
   * The same with P and N allowed to change places at a connector ({@code -Dwe.pairs.swap}): the
   * pair is laid, P's trace on the connector J1's N pin, and the report says to swap them there.
   */
  @Test
  void aPairWhoseNetsWouldCrossIsSwappedAtItsConnectorWhenAllowed() {
    boolean was = PairNets.SWAP;
    PairNets.SWAP = true;
    try {
      Board board = pairBoard(true, false);
      Options o = new Options();
      o.pairs = true;
      o.vias = false;
      RoutingResult r = RouterTest.route(board, o);
      Pairs.Report rep = r.pairs.get(0);
      assertTrue(rep.routed(), rep.how());
      assertTrue(rep.how().contains("P and N swapped at J1"), rep.how());
      // P's trace ends on J1-2 (5, 10.4), N's on J1-1 (5, 9.6)
      boolean pOnN = false;
      boolean nOnP = false;
      for (var e : r.polylines.entrySet()) {
        int net = r.wireNet.get(e.getKey());
        for (double[] q : List.of(e.getValue().get(0), e.getValue().get(e.getValue().size() - 1))) {
          if (Math.hypot(q[0] - 5, q[1] - 10.4) < 0.3) {
            pOnN |= net == 0;
            assertTrue(net != 1, "N's trace on its own pin at the connector");
          }
          if (Math.hypot(q[0] - 5, q[1] - 9.6) < 0.3) {
            nOnP |= net == 1;
            assertTrue(net != 0, "P's trace on its own pin at the connector");
          }
        }
      }
      assertTrue(pOnN && nOnP);
    } finally {
      PairNets.SWAP = was;
    }
  }

  /**
   * The pair's class asks 0.2 mm, the board 0.15 (mainboard: DiffPair-100 and kicad_default). Two
   * blocks across the board leave a gap of 0.95 mm at x = 15: room for the wide trace (0.6) at
   * 0.15 a side, not at 0.2. Whatever is laid keeps the class's 0.2 from them.
   */
  @Test
  void aPairKeepsItsClassClearanceNotTheBoards() {
    Board board = pairBoard(false, false);
    board.rules.clearance = 0.15;
    board.rules.netClearance.put(0, 0.2);
    board.rules.netClearance.put(1, 0.2);
    board.pads.add(Pad.rect(6, 15, 9.525 / 2.0, 1.0, 9.525, -1, 0.0, "B1-1", Set.of(0)));
    board.pads.add(Pad.rect(7, 15, 10.475 + 9.525 / 2.0, 1.0, 9.525, -1, 0.0, "B1-2", Set.of(0)));
    Options o = new Options();
    o.pairs = true;
    o.vias = false;
    RoutingResult r = RouterTest.route(board, o);
    for (var e : r.polylines.entrySet()) {
      int net = r.wireNet.get(e.getKey());
      if (net != 0 && net != 1) {
        continue;
      }
      LineString l = Geo.line(e.getValue());
      for (int k = 6; k <= 7; k++) {
        double gap = l.distance(board.pads.get(k).shape) - board.rules.width(net) / 2.0;
        assertTrue(gap >= 0.2 - 1e-6, "net " + net + " " + gap + " from " + board.pads.get(k).name + "; " + r.pairs.get(0).how());
      }
    }
  }

  /**
   * The same gap between two holes (copper obstacles of no net that ask 0.2 mm themselves, as a
   * connector's locating holes ask the hole clearance) on a board of 0.15, the pair's class 0.15
   * too: whatever is laid keeps the holes' 0.2.
   */
  @Test
  void aPairKeepsAHolesClearance() {
    Board board = pairBoard(false, false);
    board.rules.clearance = 0.15;
    board.rules.netClearance.put(0, 0.2);
    board.rules.netClearance.put(1, 0.2);
    List<org.locationtech.jts.geom.Polygon> holes = List.of(
        Geo.box(14.5, 0, 15.5, 9.525),
        Geo.box(14.5, 10.475, 15.5, 20));
    for (var h : holes) {
      Obstacle ob = new Obstacle(h, -1, null);
      ob.clearance = 0.2;
      ob.copper = true;
      board.obstacles.add(ob);
    }
    Options o = new Options();
    o.pairs = true;
    o.vias = false;
    RoutingResult r = RouterTest.route(board, o);
    for (var e : r.polylines.entrySet()) {
      int net = r.wireNet.get(e.getKey());
      if (net != 0 && net != 1) {
        continue;
      }
      LineString l = Geo.line(e.getValue());
      for (var h : holes) {
        double gap = l.distance(h) - board.rules.width(net) / 2.0;
        assertTrue(gap >= 0.2 - 1e-6, "net " + net + " " + gap + " from a hole; " + r.pairs.get(0).how());
      }
    }
  }

  /**
   * The via's ring is narrower than the hole clearance less the clearance (ring 0.15, hole clearance
   * 0.45, clearance 0.2: the via asks 0.3 of foreign copper): across the wall a side of the pair
   * keeps that from the other side's via, not the pair's own clearance. (Glasgow with its designers'
   * via of 0.3 / 0.2: a side passed the other side's via 6 um too near.)
   */
  @Test
  void aPairsSideKeepsWhatTheOtherSidesViaAsks() {
    Board board = pairBoard(false, true);
    board.rules.holeClearance = 0.45;
    board.rules.viaClearance = 0.45 - (board.rules.viaDiameter - board.rules.viaDrill) / 2.0;
    PairNets.Joined j = PairNets.join(board);
    assertEquals(1, j.fats().size());
    PairNets.Fat f = j.fats().get(0);
    assertEquals(0.3, f.viaClear(), 1e-9);
    assertTrue(2.0 * f.viaHalf() >= f.viaD() + 0.3, () -> "the two vias " + 2.0 * f.viaHalf() + " apart");
    RoutingResult r = route(board);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.routed(), rep.how());
    assertTrue(rep.p().vias() >= 2);
    for (Pad v : r.vias) {
      if (v.netId != 0 && v.netId != 1) {
        continue;
      }
      for (var e : r.polylines.entrySet()) {
        int net = r.wireNet.get(e.getKey());
        if (net == 1 - v.netId) {
          double gap = Geo.line(e.getValue()).distance(v.shape) - board.rules.width(net) / 2.0;
          assertTrue(gap >= 0.3 - 1e-6, "net " + net + " comes " + gap + " from the other side's via");
        }
      }
    }
  }

  /** A pair whose pads are not side by side is not routed, and reported with why. */
  @Test
  void aPairThatCannotBeLaidAsOneIsLeftOutAndReported() {
    Board board = pairBoard(false, false);
    // N's pad at x = 25 moved far from P's (9 mm: a port is no use there either)
    board.pads.set(3, Pad.rect(3, 25, 19, 0.6, 0.4, 1, 0.0, "U1-2", Set.of(0)));
    RoutingResult r = route(board);
    Pairs.Report rep = r.pairs.get(0);
    assertFalse(rep.routed());
    assertTrue(rep.how().startsWith("not routed: U1-1 and U1-2 are "), rep.how());
    assertEquals(3, r.stats.connections);
    assertEquals(1, r.stats.routed);
    PairNets.Joined loose = PairNets.join(board, true);
    assertTrue(loose.fats().isEmpty() && loose.left().size() == 1);
    assertTrue(loose.board() == board); // (nothing to change: the two nets routed as any two)
  }

  /**
   * A pair too short to be laid (its far end on the back, 1 mm away: no room for a pair of vias
   * between the two ways out), all its pads within {@code pairs.short} of each other: its two nets
   * are routed as two loose nets, and its report says so with a warning.
   */
  @Test
  void aPairTooShortToBeLaidIsRoutedAsTwoNetsWithAWarning() {
    Board board = pairBoard(false, false);
    Set<Integer> back = Set.of(1);
    board.pads.set(2, Pad.rect(2, 6, 9.6, 0.6, 0.4, 0, 0.0, "U1-1", back));
    board.pads.set(3, Pad.rect(3, 6, 10.4, 0.6, 0.4, 1, 0.0, "U1-2", back));
    RoutingResult r = route(board);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.how().startsWith("routed as two loose nets, a warning: "), rep.how());
    assertEquals(3, r.stats.connections);
    assertEquals(3, r.stats.routed);
  }

  /**
   * At x = 5 the pair's two pins have a third between them, of net G (a connector's ground pin,
   * pitch 0.5 mm): no straight way out of the two. The end is fanned in: each net leaves its pin by
   * a short lead of its own to a place where the pair meets at its pitch. The pair is laid, the
   * ground pin keeps its clearance and is routed too.
   */
  @Test
  void aPairWithAPinBetweenItsPadsIsFannedIn() {
    Set<Integer> front = Set.of(0);
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    board.netNames.put(2, "G");
    board.pads.add(Pad.rect(0, 5, 9.5, 1.9, 0.3, 0, 0.0, "J1-1", front));
    board.pads.add(Pad.rect(1, 5, 10.0, 1.9, 0.3, 2, 0.0, "J1-2", front));
    board.pads.add(Pad.rect(2, 5, 10.5, 1.9, 0.3, 1, 0.0, "J1-3", front));
    board.pads.add(Pad.rect(3, 25, 9.6, 0.6, 0.4, 0, 0.0, "U1-1", front));
    board.pads.add(Pad.rect(4, 25, 10.4, 0.6, 0.4, 1, 0.0, "U1-2", front));
    board.pads.add(Pad.rect(5, 2, 16, 0.6, 0.4, 2, 0.0, "J2-1", front));
    board.pairs = new ArrayList<>(List.of(new Pair("D", 0, 1, 0.2, 0.2, Double.NaN, Map.of())));
    PairNets.Joined j = PairNets.join(board);
    assertEquals(1, j.fats().size());
    assertTrue(j.fats().get(0).a().fanned() != j.fats().get(0).b().fanned(), "one end fanned");
    RoutingResult r = route(board);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.routed(), rep.how());
    assertTrue(rep.differ() < 0.05, () -> "skew " + rep.differ());
    assertTrue(r.unrouted.isEmpty(), () -> "open " + r.unrouted);
    assertApart(board, r);
  }

  /**
   * Each net of the pair has a third pad, a protection diode's (x = 21, 3 mm off the pair's line, P's
   * below and N's above): the end at x = 25 has more pads of its nets than the two side by side. The
   * pair starts at a port there: the pair is laid, each diode joined to its net, every connection
   * routed and every clearance kept.
   */
  @Test
  void aPairWithMorePadsStartsAtAPort() {
    Board board = pairBoard(false, false);
    board.pads.add(Pad.rect(6, 21, 6.5, 0.6, 0.4, 0, 0.0, "D1-1", Set.of(0)));
    board.pads.add(Pad.rect(7, 21, 13.5, 0.6, 0.4, 1, 0.0, "D2-1", Set.of(0)));
    PairNets.Joined j = PairNets.join(board);
    assertEquals(1, j.fats().size(), j.said());
    assertTrue(j.fats().get(0).a().port() || j.fats().get(0).b().port(), "a port");
    RoutingResult r = route(board);
    Pairs.Report rep = r.pairs.get(0);
    assertTrue(rep.routed(), () -> rep.how() + " buried " + r.stats.buriedPads + " why " + r.why);
    assertTrue(rep.how().contains("from a port"), rep.how());
    assertEquals(5, r.stats.connections); // (two each of the pair's nets, and S)
    assertTrue(r.unrouted.isEmpty(), () -> "open " + r.unrouted + " " + r.why);
    assertEquals(5, r.stats.routed);
    assertApart(board, r);
    // every pad of the pair's nets has a trace of its net ending on it
    for (Pad p : board.pads) {
      if (p.netId > 1) {
        continue;
      }
      boolean on = false;
      for (var e : r.polylines.entrySet()) {
        if (r.wireNet.get(e.getKey()) == p.netId) {
          List<double[]> l = e.getValue();
          on |= p.shape.distance(Geo.point(l.get(0)[0], l.get(0)[1])) < 1e-6
              || p.shape.distance(Geo.point(l.get(l.size() - 1)[0], l.get(l.size() - 1)[1])) < 1e-6;
        }
      }
      assertTrue(on, "no trace ends on " + p.name);
    }
  }
}
