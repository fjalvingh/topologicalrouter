package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.bench.Generators;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/** The boards of tools/dump_plan.py (from tests/test_router.py and tests/test_own_copper.py). */
public final class PlanBoards {
  private PlanBoards() {}

  public static final Set<Integer> FRONT = Set.of(0);
  public static final Set<Integer> BACK = Set.of(1);

  public static Map<String, Board> all() {
    Map<String, Board> out = new LinkedHashMap<>();
    out.put("crossing", crossingBoard(4));
    out.put("smd_two_layer_6", Generators.smdTwoLayer(6, 10));
    out.put("multi", multiBoard());
    out.put("grid_8x8_random", Generators.randomGrid(8, 8, 14, 4, false));
    out.put("one_front_two_back", oneFrontTwoBack());
    out.put("pad_at_the_wall", padAtTheWall());
    out.put("crossing_6", crossingBoard(6));
    out.put("smd_two_layer_10", Generators.smdTwoLayer(10, 3));
    out.put("escape_5x5", Generators.escape(5, 7));
    out.put("channel_10", Generators.channel(10, 9));
    return out;
  }

  /**
   * Through-hole pads against the top and bottom edges of the board, each top pad joined to the
   * bottom pad at the mirrored position. Every connection crosses every other and there is no way
   * round a pad that sits against the edge, so each layer holds one of them and the rest need vias.
   */
  public static Board crossingBoard(int pairs) {
    Board board = Board.rectangle(30, 24, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    for (int i = 0; i < pairs; i++) {
      double x = 1.1 + i * 27.8 / (pairs - 1);
      board.pads.add(Pad.circle(i, x, 22.9, 0.8, i));
      board.pads.add(Pad.circle(pairs + i, 30 - x, 1.1, 0.8, i));
    }
    return board;
  }

  /** tests/conftest.py's grid board, with nets of four or five pads. */
  public static Board multiBoard() {
    Board board = TestBoards.gridBoard(6, 10.0, 4, 1.0);
    for (Pad pad : board.pads) {
      pad.netId = pad.padId % 8;
    }
    return board;
  }

  /**
   * Pads 0 and 1 of net 0 either side of a wall, and a large pad 2 of the same net standing off its
   * end, where the way from 0 to 1 goes. Net 1 has to get round the wall's end as well, between the
   * wall and the pad.
   */
  public static Board padAtTheWall() {
    Board board = Board.rectangle(40, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 10, 8, 0.6, 0));
    board.pads.add(Pad.circle(1, 10, 12, 0.6, 0));
    board.pads.add(Pad.rect(2, 32, 10, 2.5, 5, 0));
    board.pads.add(Pad.circle(3, 20, 8, 0.5, 1));
    board.pads.add(Pad.circle(4, 20, 12, 0.5, 1));
    board.addKeepout(
        List.of(
            new double[] {0, 9.6},
            new double[] {30, 9.6},
            new double[] {30, 10.4},
            new double[] {0, 10.4}),
        null);
    return board;
  }

  /**
   * Pads 0 and 1 of a net left of a long wall's two sides, 2 and 3 beyond its end. The net's tree
   * joins 0 to 1, the nearest, which the wall sends all the way round; 1 to 3 runs straight along
   * the wall.
   */
  public static Board wallBoard() {
    Board board = Board.rectangle(50, 30, new Rules(0.2, 0.2), null);
    double[][] at = {{0, 5, 11}, {1, 5, 19}, {2, 45, 11}, {3, 45, 19}};
    for (double[] p : at) {
      board.pads.add(Pad.circle((int) p[0], p[1], p[2], 0.6, 0));
    }
    board.addKeepout(
        List.of(
            new double[] {0, 14.5},
            new double[] {40, 14.5},
            new double[] {40, 15.5},
            new double[] {0, 15.5}),
        null);
    return board;
  }

  /**
   * The board with unconnected through-hole pads on a grid, clear of its own pads: they keep the
   * triangles small, as on a real board.
   */
  public static Board filled(Board board, double step) {
    double[] b = Geo.bounds(board.outline);
    double width = b[2];
    double height = b[3];
    List<double[]> own = new ArrayList<>();
    for (Pad p : board.pads) {
      own.add(p.centre());
    }
    int n = 0;
    for (int i = 0; i < (int) (width / step); i++) {
      for (int j = 0; j < (int) (height / step); j++) {
        double x = step / 2 + i * step;
        double y = step / 2 + j * step;
        boolean clear = true;
        for (double[] c : own) {
          if (Geo.hypot(x - c[0], y - c[1]) <= 2.0) {
            clear = false;
          }
        }
        if (clear) {
          board.pads.add(Pad.circle(1000 + n, x, y, 0.3, -1));
          n++;
        }
      }
    }
    return board;
  }

  /** Front pad 0 is joined to back pads 1 and 2, which are further from each other than from it. */
  public static Board oneFrontTwoBack() {
    Board board = Board.rectangle(30, 24, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 10, 12, 1.2, 0.8, 0, 0.0, "", FRONT));
    board.pads.add(Pad.rect(1, 20, 6, 1.2, 0.8, 0, 0.0, "", BACK));
    board.pads.add(Pad.rect(2, 20, 18, 1.2, 0.8, 0, 0.0, "", BACK));
    return filled(board, 4.0);
  }
}
