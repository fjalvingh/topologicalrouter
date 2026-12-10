package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.cli.Cli;

/** What the pairs ask against the room among the pads they start at ({@link PairFit}), and the size given on the command line. */
class PairFitTest {
  private static final Set<Integer> FRONT = Set.of(0);

  /**
   * A grid of 6 x 6 balls of 0.32 mm at 0.8 mm (0.48 mm between two), U1, with the pair D on two
   * balls side by side inside it (row 2, columns 2 and 3) and at two pads of a connector 10 mm away;
   * a trace of 0.09 mm, a clearance of {@code clearance}, the pair {@code width} wide with a gap of
   * {@code gap}.
   */
  private static Board grid(double clearance, double width, double gap) {
    Board board = Board.rectangle(30, 20, new Rules(0.09, clearance), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    int id = 0;
    for (int r = 0; r < 6; r++) {
      for (int c = 0; c < 6; c++) {
        int net = r == 2 && c == 2 ? 0 : r == 2 && c == 3 ? 1 : -1;
        board.pads.add(Pad.circle(id++, 5 + 0.8 * c, 5 + 0.8 * r, 0.16, net, "U1-" + (char) ('A' + r) + (c + 1), FRONT, false));
      }
    }
    board.pads.add(Pad.rect(id++, 20, 9.75, 1.6, 0.3, 0, 0.0, "J1-1", FRONT));
    board.pads.add(Pad.rect(id++, 20, 10.25, 1.6, 0.3, 1, 0.0, "J1-2", FRONT));
    board.pairs = new ArrayList<>(List.of(new Pair("D", 0, 1, gap, width, Double.NaN, Map.of())));
    return board;
  }

  /** 0.2 + 0.25 + 0.2 and 0.1 on each side is 0.85 mm, and two balls stand 0.48 apart: said, with the figures. */
  @Test
  void aPairWiderThanTheBallsStandApartIsSaid() {
    Board board = grid(0.1, 0.2, 0.25);
    List<PairFit.Tight> tight = PairFit.tight(board);
    assertEquals(1, tight.size());
    PairFit.Tight t = tight.get(0);
    assertEquals("U1", t.part());
    assertEquals(List.of("D"), t.pairs());
    assertEquals(0.48, t.room(), 0.01);
    assertEquals(0.85, t.asks(), 1e-9);
    assertTrue(t.tooWide());
    List<String> notes = PairFit.notes(board);
    assertEquals(1, notes.size());
    assertTrue(notes.get(0).startsWith("WARNING: the pair D starts among the pads of U1"), notes.get(0));
    assertTrue(notes.get(0).contains("0.850 mm wide (traces of 0.2, a gap of 0.25, a clearance of 0.1 on each side)"), notes.get(0));
    assertTrue(notes.get(0).contains("--pair WIDTH GAP"), notes.get(0));
  }

  /** 0.09 + 0.1 + 0.09 and 0.09 on each side is 0.46 mm: it passes, and nothing is said. The connector's two pads are no array. */
  @Test
  void aPairThatPassesBetweenTheBallsIsNotSaid() {
    assertTrue(PairFit.tight(grid(0.09, 0.09, 0.1)).isEmpty());
    assertTrue(PairFit.notes(grid(0.09, 0.09, 0.1)).isEmpty());
  }

  /** The same wide pair at the pins of a part with one row of pads: no array, nothing said. */
  @Test
  void aRowOfPinsIsNoArray() {
    Board board = Board.rectangle(30, 20, new Rules(0.09, 0.1), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    for (int c = 0; c < 12; c++) {
      board.pads.add(Pad.rect(c, 5 + 0.5 * c, 5, 0.3, 1.6, c == 4 ? 0 : c == 5 ? 1 : -1, 0.0, "J1-" + (c + 1), FRONT));
    }
    board.pads.add(Pad.rect(12, 20, 9.75, 1.6, 0.3, 0, 0.0, "J2-1", FRONT));
    board.pads.add(Pad.rect(13, 20, 10.25, 1.6, 0.3, 1, 0.0, "J2-2", FRONT));
    board.pairs = new ArrayList<>(List.of(new Pair("D", 0, 1, 0.25, 0.2, Double.NaN, Map.of())));
    assertTrue(PairFit.tight(board).isEmpty());
  }

  /** {@code --pair WIDTH GAP} gives every pair that size in place of the input's. */
  @Test
  void thePairsSizeFromTheCommandLine() throws Exception {
    PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
    Cli.Prepared p = Cli.prepare(Cli.parse(List.of("boards/ulx3s.dsn", "--pair", "0.09", "0.1")), quiet);
    Cli.Prepared plain = Cli.prepare(Cli.parse(List.of("boards/ulx3s.dsn")), quiet);
    assertEquals(13, plain.design().board.pairs.size());
    assertEquals(13, p.design().board.pairs.size());
    assertTrue(Double.isNaN(plain.design().board.pairs.get(0).width())); // (the DSN alone says no size)
    for (Pair pair : p.design().board.pairs) {
      assertEquals(0.09, pair.width(), 0.0);
      assertEquals(0.1, pair.gap(), 0.0);
    }
    assertEquals(2, Cli.parse(List.of("boards/ulx3s.dsn", "--pair", "0.09", "0.1")).pair.length);
    assertThrows(RuntimeException.class, () -> Cli.parse(List.of("boards/ulx3s.dsn", "--pair", "0.09")));
  }
}
