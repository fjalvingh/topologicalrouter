package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/** {@link Planes}: what traces leave of a plane net whose pour they are routed through (T24). */
class PlanesTest {
  static final int PLANE = 5;
  static final int OTHER = 6;

  /** One layer, a pour of PLANE over the board, its pads A (left) and B (right). */
  static Board board(Pour.Fill fill) {
    Board b = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu"));
    b.netNames = Map.of(PLANE, "PLANE", OTHER, "OTHER");
    b.pads.add(Pad.rect(0, 5, 10, 1, 1, PLANE, 0, "A", Set.of(0)));
    b.pads.add(Pad.rect(1, 25, 10, 1, 1, PLANE, 0, "B", Set.of(0)));
    b.pours = new ArrayList<>(List.of(new Pour(PLANE, 0, Geo.box(1, 1, 29, 19), fill)));
    b.planeNets = new LinkedHashSet<>(Set.of(PLANE));
    return b;
  }

  /** The count with the given traces of OTHER on the one layer. */
  static Planes.Count count(Board b, double[][]... traces) {
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    Map<Integer, Integer> net = new LinkedHashMap<>();
    Map<Integer, Integer> layer = new LinkedHashMap<>();
    for (int i = 0; i < traces.length; i++) {
      lines.put(100 + i, List.of(traces[i]));
      net.put(100 + i, OTHER);
      layer.put(100 + i, 0);
    }
    List<Planes.Count> got = Planes.count(b, b, lines, net, layer, Map.of());
    assertEquals(1, got.size());
    return got.get(0);
  }

  /** A trace across the whole pour cuts it in two; one that stops halfway does not. */
  @Test
  void aTraceAcrossThePourCutsItsPadsApart() {
    Board b = board(null);
    Planes.Count whole = count(b);
    assertEquals(1, whole.groups());
    assertEquals(0, whole.open());
    assertEquals(1, (int) whole.pieces().get(0));

    Planes.Count cut = count(b, new double[][] {{15, 0.5}, {15, 19.5}});
    assertEquals(2, cut.groups());
    assertEquals(1, cut.open());
    assertEquals(2, cut.alone());
    assertEquals(2, (int) cut.pieces().get(0));
    assertEquals(1, cut.cut().size()); // (one group beside the largest)
    assertTrue(Planes.said(List.of(cut), b).get(0).contains("in 2 groups (1 open"), Planes.said(List.of(cut), b).get(0));

    Planes.Count round = count(b, new double[][] {{15, 0.5}, {15, 10}});
    assertEquals(1, round.groups());
  }

  /**
   * A gap in a wall of traces narrower than the fill's least width is no copper: the wall cuts
   * although the fill's outline would pass.
   */
  @Test
  void aGapNarrowerThanTheLeastWidthJoinsNothing() {
    // two traces in one line, their ends 0.9 apart: 0.2 of trace width and 2 x 0.2 of clearance
    // leave 0.3 of fill between them
    double[][] up = {{15, 0.5}, {15, 9.55}};
    double[][] down = {{15, 10.45}, {15, 19.5}};
    assertEquals(1, count(board(new Pour.Fill(0.0, 0.25, 0.0, 0.0, Pour.Join.SOLID)), up, down).groups());
    // (the traces' ends are round, so the gap widens at once: a least width a little over 0.3 still
    // passes, as it does in the CAD tool's fill)
    assertEquals(2, count(board(new Pour.Fill(0.0, 0.5, 0.0, 0.0, Pour.Join.SOLID)), up, down).groups());
    // the zone's own clearance, larger than the nets': 0.9 less 0.2 less 2 x 0.3 leaves 0.1
    assertEquals(2, count(board(new Pour.Fill(0.3, 0.25, 0.0, 0.0, Pour.Join.SOLID)), up, down).groups());
  }

  /**
   * Step two ({@code Options.planeJoin}): a signal routed across a plane net's pour cuts the net's
   * two pads apart; with the switch the group cut off is a connection, routed on the other layer,
   * and the net is whole again. Without it the routing calls itself complete and the count says
   * one open.
   */
  @Test
  void aGroupCutOffIsJoinedByATrace() {
    for (boolean join : new boolean[] {false, true}) {
      Board b = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
      b.netNames = Map.of(PLANE, "PLANE", OTHER, "OTHER");
      // the plane net's two pads go through the board; its pour is on the front only
      b.pads.add(Pad.rect(0, 5, 10, 1, 1, PLANE, 0, "A", null));
      b.pads.add(Pad.rect(1, 25, 10, 1, 1, PLANE, 0, "B", null));
      // a signal from the lower edge to the upper, on the front only: its trace cuts the pour
      b.pads.add(Pad.rect(2, 15, 1.5, 1, 2.6, OTHER, 0, "S1", Set.of(0)));
      b.pads.add(Pad.rect(3, 15, 18.5, 1, 2.6, OTHER, 0, "S2", Set.of(0)));
      b.pours = new ArrayList<>(List.of(new Pour(PLANE, 0, Geo.box(1, 1, 29, 19))));
      b.planeNets = new LinkedHashSet<>(Set.of(PLANE));
      Options options = new Options();
      options.planeJoin = join;
      options.sortPours = false; // (the pour is a plane as it stands)
      to.etc.weaveengine.RoutingResult r =
          to.etc.weaveengine.Router.routeBoard(b, to.etc.weaveengine.Router.args().options(options));
      assertTrue(r.unrouted.isEmpty(), () -> "open: " + r.why);
      assertTrue(r.violations.isEmpty(), () -> "violations: " + r.violations);
      assertEquals(1, r.planes.size());
      assertEquals(join ? 1 : 2, r.planes.get(0).groups(), "join " + join);
      assertEquals(join ? 2 : 1, r.stats.connections, "join " + join);
      assertEquals(join ? 2 : 1, r.stats.routed, "join " + join);
    }
  }

  /**
   * A pad joined through a thermal relief is joined by its spokes only: with a trace of another
   * net across the end of each, the pad is cut off although the fill comes up to it between them;
   * joined solid, it is not.
   */
  @Test
  void aPadWhoseSpokesAreAllCutIsCutOff() {
    // four short traces of OTHER, one square to each spoke of pad A, 0.5 from the pad's edge
    double[][][] ring = {
      {{4.0, 9.7}, {4.0, 10.3}}, {{6.0, 9.7}, {6.0, 10.3}}, {{4.7, 9.0}, {5.3, 9.0}}, {{4.7, 11.0}, {5.3, 11.0}}
    };
    Planes.Count solid = count(board(new Pour.Fill(0.0, 0.2, 0.5, 0.5, Pour.Join.SOLID)), ring);
    assertEquals(1, solid.groups());
    Planes.Count spoked = count(board(new Pour.Fill(0.0, 0.2, 0.5, 0.5, Pour.Join.SPOKES)), ring);
    assertEquals(2, spoked.groups());
    assertEquals(List.of(List.of(0)), spoked.cut()); // pad A, alone
    // with one of the four traces away its spoke is laid, and the pad joined
    Planes.Count three = count(board(new Pour.Fill(0.0, 0.2, 0.5, 0.5, Pour.Join.SPOKES)), ring[0], ring[1], ring[2]);
    assertEquals(1, three.groups());
  }
}
