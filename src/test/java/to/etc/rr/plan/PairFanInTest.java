package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** Where a fanned-in end of a pair may meet ({@link PairNets#wayOn}). */
class PairFanInTest {
  private static final Set<Integer> FRONT = Set.of(0);

  /** Two pads of a pair at the middle of a board of 30 x 20; with {@code fence}, pads of other nets in a ring of 4 mm round them, {@code gap} apart. */
  private static Board board(boolean fence, double gap) {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.netNames.put(0, "D_P");
    board.netNames.put(1, "D_N");
    board.pads.add(Pad.circle(0, 14.6, 10, 0.15, 0, "U1-1", FRONT, false));
    board.pads.add(Pad.circle(1, 15.4, 10, 0.15, 1, "U1-2", FRONT, false));
    if (fence) {
      // (16 round pads on a circle of 4 mm: their centres 1.56 mm apart)
      double r = (2.0 * 4.0 * Math.sin(Math.PI / 16.0) - gap) / 2.0;
      for (int k = 0; k < 16; k++) {
        double a = Math.PI * 2.0 * k / 16.0;
        board.netNames.put(2 + k, "S" + k);
        board.pads.add(Pad.circle(2 + k, 15 + 4.0 * Math.cos(a), 10 + 4.0 * Math.sin(a), r, 2 + k, "U1-" + (3 + k), FRONT, false));
      }
    }
    return board;
  }

  private static Geometry wayOn(Board board) {
    // a pair of two traces of 0.2 with a gap of 0.2: 0.3 from its middle to each edge
    return PairNets.wayOn(board, board.pads, board.obstacles, board.pads.get(0), board.pads.get(1), FRONT, new double[] {15, 10}, 0.3, null);
  }

  /** On the open board the pair gets away from any place near its pads. */
  @Test
  void aPlaceOnTheOpenBoardHasAWayOn() {
    Geometry open = wayOn(board(false, 0));
    assertNotNull(open);
    assertTrue(open.covers(Geo.point(15, 10.5)));
  }

  /**
   * The ring's gaps are 0.9 mm and the pair with its clearance asks 1.0: a place inside the ring has
   * room for the pair to start and no way on; one outside it has.
   */
  @Test
  void aPlaceShutInByGapsThePairDoesNotPassHasNone() {
    Geometry open = wayOn(board(true, 0.9));
    assertNotNull(open);
    assertFalse(open.covers(Geo.point(15, 10.5)), "inside the ring");
    assertTrue(open.covers(Geo.point(15, 15.5)), "outside it");
  }

  /** Gaps of 1.1 mm let the pair through: the place inside the ring has a way on. */
  @Test
  void aPlaceWhoseGapsThePairPassesHasOne() {
    Geometry open = wayOn(board(true, 1.1));
    assertNotNull(open);
    assertTrue(open.covers(Geo.point(15, 10.5)));
  }

  /** A board smaller than the reach looked at: no room reaches that far, and nothing is refused. */
  @Test
  void aBoardSmallerThanTheReachRefusesNothing() {
    Board small = Board.rectangle(6, 6, new Rules(0.2, 0.2), List.of("F.Cu"));
    small.pads.add(Pad.circle(0, 2.6, 3, 0.15, 0, "U1-1", FRONT, false));
    small.pads.add(Pad.circle(1, 3.4, 3, 0.15, 1, "U1-2", FRONT, false));
    Geometry inside = small.outline.buffer(-0.2);
    assertNull(PairNets.wayOn(small, small.pads, small.obstacles, small.pads.get(0), small.pads.get(1), FRONT, new double[] {3, 3}, 0.3, inside));
  }

  /**
   * P's pad on the left of N's (x 14.6 and 15.4) and the other end below, where P is asked on the
   * right ({@code sigma} 1 facing down): straight leads would cross. Without the turn the only places
   * face up, away from the other end; with it the pair faces down and one lead goes round the other
   * net's pad, behind it (above), keeping its clearance from it ({@link PairNets#turned}).
   */
  @Test
  void aLeadTurnedRoundTheOtherPad() {
    Board board = board(false, 0);
    Pad p = board.pads.get(0);
    Pad n = board.pads.get(1);
    double[] down = {0, -1};
    PairNets.Fanned plain = PairNets.fanIn(board, p, n, FRONT, 1, false, down, 0.2, 0.2, 0.2, 0.2, false);
    assertTrue(plain == null || plain.end().facing()[1] >= 0.0, "without the turn no place faces the other end");
    PairNets.Fanned turned = PairNets.fanIn(board, p, n, FRONT, 1, false, down, 0.2, 0.2, 0.2, 0.2, true);
    assertNotNull(turned);
    assertTrue(turned.end().facing()[1] < 0.0, "the turned end faces the other end");
    boolean behind = false;
    for (List<double[]> lead : List.of(turned.end().pLead(), turned.end().nLead())) {
      for (double[] q : lead) {
        behind |= q[1] > 10.0 + 0.15 + 0.2;
      }
      Geometry line = Geo.buffer(Geo.line(lead), 0.1);
      Pad other = lead == turned.end().pLead() ? n : p;
      assertTrue(line.distance(other.shape) >= 0.2 - 1e-6, "a lead keeps its clearance from the other pad");
    }
    assertTrue(behind, "one lead goes round behind the other pad");
  }
}
