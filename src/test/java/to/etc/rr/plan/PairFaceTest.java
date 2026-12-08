package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Ends of two pairs that face each other ({@link PairNets#facingOthers}, {@code -Dwe.pairs.faceApart}). */
class PairFaceTest {
  // J1603 on the mainboard: two columns of pins 3.08 mm apart, pins 0.4 mm apart down each column;
  // a pair's end on two pins of a column has its normal across, along x
  private static final double ACROSS = 0.613;

  private static PairNets.Nominal end(String pair, double x, double y) {
    return new PairNets.Nominal(new double[] {x, y}, new double[] {1, 0}, pair, ACROSS);
  }

  /** The count for pair "A" with one end at (x, y) facing f, its other end far away facing nowhere near. */
  private static int faces(double x, double y, double[] f, List<PairNets.Nominal> all) {
    return PairNets.facingOthers("A", ACROSS, new double[] {x, y}, f, new double[] {500, 500}, new double[] {0, 1}, all, 8.0);
  }

  @Test
  void anEndStraightAcrossAChannelIsFacedOneWayAndNotTheOther() {
    List<PairNets.Nominal> all = List.of(end("A", 111.5, 83.8), end("B", 108.42, 83.8));
    assertEquals(1, faces(111.5, 83.8, new double[] {-1, 0}, all), "west, into the channel, towards B");
    assertEquals(0, faces(111.5, 83.8, new double[] {1, 0}, all), "east, out of the connector");
  }

  @Test
  void aNeighbourInARowOfPinsIsNotFaced() {
    // the magjack: two rows 2.54 mm apart, the pairs of one row 1.01 mm to the side of the other's
    List<PairNets.Nominal> all = List.of(new PairNets.Nominal(new double[] {48.553, 73.68}, new double[] {0, 1}, "B", ACROSS));
    assertEquals(0, faces(47.537, 71.14, new double[] {0, 1}, all));
  }

  @Test
  void anEndFartherThanKWidthsOrTurnedAcrossIsNotFaced() {
    assertEquals(0, faces(111.5, 83.8, new double[] {-1, 0}, List.of(end("B", 111.5 - 8.0 * ACROSS - 0.01, 83.8))));
    List<PairNets.Nominal> along = List.of(new PairNets.Nominal(new double[] {108.42, 83.8}, new double[] {0, 1}, "B", ACROSS));
    assertEquals(0, faces(111.5, 83.8, new double[] {-1, 0}, along), "its pads in line with the facing: it cannot face back");
  }

  @Test
  void anEndOfTheSamePairDoesNotCount() {
    assertEquals(0, faces(111.5, 83.8, new double[] {-1, 0}, List.of(end("A", 108.42, 83.8))));
  }
}
