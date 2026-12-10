package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;

/** A via's hole keeps the hole-to-hole distance from the holes of other nets' vias ({@link Legal#holesApart}). */
class HolesApartTest {
  /** A board of 20 x 10 with a clearance of 0.1, a net of two pads on the front and a via of another net at (10, 5). */
  private static Board board(double diameter, double drill) {
    Board board = Board.rectangle(20, 10, new Rules(0.09, 0.1), List.of("F.Cu", "B.Cu"));
    board.rules.viaDiameter = diameter;
    board.rules.viaDrill = drill;
    board.rules.holeToHole = 0.25;
    board.netNames.put(0, "A");
    board.netNames.put(1, "B");
    board.pads.add(Pad.rect(0, 3, 5, 0.4, 0.4, 0, 0.0, "J1-1", Set.of(0)));
    board.pads.add(Pad.rect(1, 17, 5, 0.4, 0.4, 0, 0.0, "J2-1", Set.of(0)));
    board.pads.add(Pad.circle(2, 10, 5, diameter / 2.0, 1, "V1", null, true));
    return board;
  }

  /** Rings of 0.05 and a clearance of 0.1 leave two holes 0.2 apart: the holes ask the centres 0.45 apart. Wider rings: the copper keeps them. */
  @Test
  void theHolesAskMoreOnlyWhereTheRingsAreNarrow() {
    Rules rules = new Rules(0.09, 0.1);
    rules.holeToHole = 0.25;
    assertEquals(0.45, Legal.holesApart(rules, 0.3, 0.2, 0.3, 0.2), 1e-12);
    assertEquals(0.0, Legal.holesApart(rules, 0.45, 0.3, 0.45, 0.3), 0.0); // (0.55 by the holes, 0.55 by the copper)
    assertEquals(0.0, Legal.holesApart(rules, 0.6, 0.3, 0.6, 0.3), 0.0);
  }

  /**
   * A via of 0.3 / 0.2 beside one of another net: at 0.43 mm between the centres the copper is 0.13
   * apart, which the clearance allows, and the holes 0.23, which the hole-to-hole rule does not.
   */
  @Test
  void aViaWithANarrowRingMayNotStandWhereItsHoleIsTooNearAnothers() {
    Context ctx = ContextTest.context(board(0.3, 0.2), new Options());
    Legal legal = ctx.legal(0);
    assertFalse(legal.exactly(10.43, 5), "0.43 mm from the via");
    assertFalse(legal.exactly(10, 5.44), "0.44 mm from the via");
    assertTrue(legal.exactly(10.47, 5), "0.47 mm from the via");
    assertTrue(legal.exactly(10, 5.47), "0.47 mm from the via");
  }

  /** With the ring of 0.075 the copper keeps the holes apart: the place is ruled by the copper, as before. */
  @Test
  void aViaWithAWiderRingIsKeptByItsCopper() {
    Context ctx = ContextTest.context(board(0.45, 0.3), new Options());
    Legal legal = ctx.legal(0);
    assertEquals(2, legal.regions.size(), "the two layers' free space, no region of holes");
    assertFalse(legal.exactly(10.5, 5));
    assertTrue(legal.exactly(10.62, 5));
  }
}
