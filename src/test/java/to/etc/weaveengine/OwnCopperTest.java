package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static to.etc.weaveengine.RouterTest.assertClean;
import static to.etc.weaveengine.RouterTest.copper;
import static to.etc.weaveengine.RouterTest.dist;
import static to.etc.weaveengine.RouterTest.netIsConnected;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.plan.Connection;
import to.etc.weaveengine.plan.Options;
import to.etc.weaveengine.plan.PlanBoards;

/**
 * A connection and the copper its net already has (design section 11): it joins a trace of its net
 * where that saves copper, runs through a pad of its net that is in its way, and changes layer
 * where its net already does (tests/test_own_copper.py: the tests that route a board; the others
 * are in {@code plan.ContextTest}).
 */
class OwnCopperTest {
  static Options plain() {
    Options o = new Options();
    o.portfolio = 1;
    return o;
  }

  @Test
  void aConnectionJoinsItsNetsTraceInsteadOfRunningBesideIt() {
    Board board = PlanBoards.wallBoard();
    RoutingResult result = Router.routeBoard(board);
    assertTrue(result.unrouted.isEmpty() && netIsConnected(result, 0));
    assertClean(board, result);
    // Along each side of the wall and across its end: 40 + 8 + 40. Before, the
    // connection 0 to 1 went round the wall and back beside the other: 120.
    assertTrue(copper(result) < 90, "copper " + copper(result));
    for (List<double[]> line : result.polylines.values()) {
      // nothing runs back between the wall and the trace along it
      assertTrue(Geo.line(line).distance(Geo.point(20, 17)) > 1.5);
    }
  }

  @Test
  void aTraceRunsThroughAPadOfItsNetThatIsInItsWay() {
    Board board = PlanBoards.padAtTheWall();
    RoutingResult result = Router.routeBoard(board);
    assertTrue(result.unrouted.isEmpty() && netIsConnected(result, 0) && netIsConnected(result, 1));
    assertClean(board, result);
    // The connection from 0 to 1 is in two pieces that end on pad 2 ...
    Connection whole =
        result.connections.values().stream()
            .filter(c -> c.parent == null && c.src == 0 && c.dst == 1)
            .findFirst()
            .orElseThrow();
    List<List<Integer>> pieces = new ArrayList<>();
    for (int w : whole.pieces) {
      pieces.add(List.of(result.connections.get(w).src, result.connections.get(w).dst));
    }
    assertEquals(List.of(List.of(0, 2), List.of(2, 1)), pieces);
    // ... and no trace goes round the far side of the pad.
    LineString beyond = Geo.line(new double[] {33.5, 0}, new double[] {33.5, 20});
    for (List<double[]> line : result.polylines.values()) {
      assertTrue(!Geo.line(line).intersects(beyond));
    }
    assertTrue(copper(result) < 70); // round the pad it was 87
    // The other net cannot do that: it keeps clear of the pad and goes round the wall's end.
    List<double[]> foreign =
        result.polylines.entrySet().stream()
            .filter(e -> result.wireNet.get(e.getKey()) == 1)
            .findFirst()
            .orElseThrow()
            .getValue();
    assertTrue(
        Geo.line(foreign).distance(board.pad(2).shape)
            >= board.rules.clearance + board.rules.traceWidth / 2 - 1e-3);
  }

  @Test
  void connectionsOfANetShareAVia() {
    Board board = PlanBoards.oneFrontTwoBack();
    RoutingResult result = Router.routeBoard(board, Router.args().options(plain()).workers(1));
    assertTrue(result.unrouted.isEmpty() && netIsConnected(result, 0));
    assertClean(board, result);
    assertEquals(1, result.vias.size()); // each connection had its own
    Pad via = result.vias.get(0);
    List<Integer> ends = RouterTest.ends(result, via);
    List<Integer> layers = new ArrayList<>();
    for (int w : ends) {
      layers.add(result.wireLayer.get(w));
    }
    // both back traces start from it
    assertEquals(2, layers.stream().filter(l -> l == 1).count());
    assertTrue(layers.contains(0));
    for (int w : ends) {
      Connection conn = result.connections.get(w);
      List<double[]> line = result.polylines.get(w);
      double[] p = conn.src == via.padId ? line.get(0) : line.get(line.size() - 1);
      assertTrue(dist(p, via.centre()) < 1e-6);
    }
  }

  /**
   * Front pad 0, back pad 2, and a through-hole pad 1 of their net beside 0: the tree joins 0 to 1
   * and 0 to 2, and the second needs no via.
   */
  @Test
  void aThroughHolePadOfTheNetIsTheLayerChange() {
    Board board = Board.rectangle(24, 24, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 10, 10, 1.2, 0.8, 0, 0.0, "", PlanBoards.FRONT));
    board.pads.add(Pad.circle(1, 13, 10, 0.6, 0));
    board.pads.add(Pad.rect(2, 10, 16, 1.2, 0.8, 0, 0.0, "", PlanBoards.BACK));
    RoutingResult result =
        Router.routeBoard(PlanBoards.filled(board, 4.0), Router.args().options(plain()).workers(1));
    assertTrue(result.unrouted.isEmpty() && result.vias.isEmpty() && netIsConnected(result, 0));
    assertClean(board, result);
    Connection whole =
        result.connections.values().stream()
            .filter(c -> c.parent == null && c.src == 0 && c.dst == 2)
            .findFirst()
            .orElseThrow();
    List<List<Integer>> pieces = new ArrayList<>();
    for (int w : whole.pieces) {
      Connection c = result.connections.get(w);
      pieces.add(List.of(c.src, c.dst, c.layer));
    }
    assertEquals(List.of(List.of(0, 1, 0), List.of(1, 2, 1)), pieces);
    // Its piece from 0 to 1 lies beside the wire that joins them already: one trace is drawn
    // there, not two.
    List<List<Integer>> drawn = new ArrayList<>();
    for (var e : result.connections.entrySet()) {
      if (result.polylines.containsKey(e.getKey())) {
        drawn.add(List.of(e.getValue().src, e.getValue().dst, result.wireLayer.get(e.getKey())));
      }
    }
    drawn.sort((a, b) -> a.toString().compareTo(b.toString()));
    assertEquals(List.of(List.of(0, 1, 0), List.of(1, 2, 1)), drawn);
  }
}
