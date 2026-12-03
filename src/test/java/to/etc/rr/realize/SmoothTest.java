package to.etc.rr.realize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** Rounding a trace's corners ({@link Smooth}). */
class SmoothTest {
  static Board cornerBoard(String variant) {
    Board b = Board.rectangle(20, 20, new Rules(0.2, 0.2), null);
    b.pads.add(Pad.circle(0, 2, 2, 0.4, 0));
    b.pads.add(Pad.circle(1, 18, 18, 0.4, 0));
    switch (variant) {
      case "tight" -> b.pads.add(Pad.circle(2, 17.0, 3.0, 0.5, 1));
      case "stuck" -> b.pads.add(Pad.circle(2, 17.55, 2.45, 0.1, 1));
      default -> {}
    }
    return b;
  }

  /** tests/test_router.py, test_corner_is_left_alone_where_an_arc_would_break_a_rule. */
  @Test
  void cornerIsLeftAloneWhereAnArcWouldBreakARule() {
    List<double[]> corner = List.of(new double[] {2, 2}, new double[] {18, 2}, new double[] {18, 18});
    Board board = cornerBoard("open");
    Smooth.Result free = Smooth.smooth(board, Map.of(1, corner), Map.of(1, 0), 0);
    assertEquals(1, free.rounded());
    assertEquals(0, free.kept());
    assertTrue(free.polylines().get(1).size() > 10);
    var arc = Geo.line(free.polylines().get(1));
    assertTrue(arc.getLength() < Geo.line(corner).getLength() && arc.distance(Geo.point(18, 2)) > 2.0); // a generous arc
    // the same corner hugging a foreign pad: only a small arc fits, and it keeps its clearance
    board.pads.add(Pad.circle(2, 17.0, 3.0, 0.5, 1));
    Smooth.Result tight = Smooth.smooth(board, Map.of(1, corner), Map.of(1, 0), 0);
    assertEquals(1, tight.rounded());
    var line = Geo.line(tight.polylines().get(1));
    double gap = line.distance(board.pads.get(2).shape) - 0.1;
    assertTrue(gap >= board.rules.clearance && line.distance(Geo.point(18, 2)) < 0.5);
    // and with the foreign pad right in the corner, nothing fits: the corner stays
    board.pads.set(2, Pad.circle(2, 17.55, 2.45, 0.1, 1));
    Smooth.Result stuck = Smooth.smooth(board, Map.of(1, corner), Map.of(1, 0), 0);
    assertEquals(0, stuck.rounded());
    assertEquals(1, stuck.kept());
    assertEquals(corner, stuck.polylines().get(1));
  }
}
