package to.etc.weaveengine.realize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/** Corner smoothing and the design-rule check on hand-made cases, against the Python. */
class SmoothDrcParityTest {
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

  @Test
  void smoothSameAsPython() throws Exception {
    JsonObject f = Fixtures.load("realize_smooth.json").getAsJsonObject();
    int i = 0;
    for (JsonElement e : f.getAsJsonArray("cases")) {
      JsonObject c = e.getAsJsonObject();
      String what = "smooth case " + i++ + " (" + c.get("board").getAsString() + ")";
      Smooth.Result r =
          Smooth.smooth(
              cornerBoard(c.get("board").getAsString()),
              Fixtures.lines(c.getAsJsonObject("lines")),
              Fixtures.intMap(c.getAsJsonObject("nets")),
              0,
              c.get("min_turn").getAsDouble());
      Fixtures.assertLines(c.getAsJsonObject("out"), r.polylines(), what);
      assertEquals(c.get("rounded").getAsInt(), r.rounded(), what);
      assertEquals(c.get("kept").getAsInt(), r.kept(), what);
    }
    i = 0;
    for (JsonElement e : f.getAsJsonArray("arcs")) {
      JsonObject c = e.getAsJsonObject();
      List<double[]> got =
          Smooth.arc(Fixtures.point(c.get("a")), Fixtures.point(c.get("b")), Fixtures.point(c.get("c")), c.get("d").getAsDouble());
      if (c.get("out").isJsonNull()) {
        assertNull(got, "arc " + i);
      } else {
        Fixtures.assertPolyline(Fixtures.polyline(c.get("out")), got, "arc " + i);
      }
      i++;
    }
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

  @Test
  void drcSameAsPython() throws Exception {
    JsonObject f = Fixtures.load("realize_drc.json").getAsJsonObject();
    Board board = TestBoards.demoBoard();
    board.obstacles.get(0).clearance = 0.5;
    board.rules.netWidth.put(2, 1.4);
    List<Drc.Violation> got =
        Drc.check(board, Fixtures.lines(f.getAsJsonObject("lines")), Fixtures.intMap(f.getAsJsonObject("wire_net")), 0);
    assertTrue(got.size() > 5);
    Fixtures.assertViolations(f.getAsJsonArray("violations"), got, "drc");
  }
}
