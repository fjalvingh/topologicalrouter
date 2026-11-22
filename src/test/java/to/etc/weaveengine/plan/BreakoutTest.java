package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.geom.Geo;

/** The ways out of area arrays laid before routing ({@link Breakout}). */
public class BreakoutTest {
  /** The twelve balls of the second ring of a 6 x 6 array (ball i * 6 + j). */
  static Set<Integer> ringTwo() {
    Set<Integer> out = new HashSet<>();
    for (int i = 1; i < 5; i++) {
      for (int j = 1; j < 5; j++) {
        if (i == 1 || i == 4 || j == 1 || j == 4) {
          out.add(i * 6 + j);
        }
      }
    }
    return out;
  }

  /**
   * In a 6 x 6 array at depth 3 each ball of the second ring gets a stub half a step diagonally
   * into a channel between two balls of the outer row and straight out along it to a pitch past
   * that row, one stub to a channel, and each ball of the outer row a stub straight out to the
   * same line; the round at its end stands for the ball in its net's connections. The balls that
   * get a dog-bone get none, and the input board is not changed.
   */
  @Test
  void theBallsOfTheSecondRingGetAWayOutBetweenTheOuterBalls() {
    Board board = DogboneTest.bga(6, Set.of());
    int before = board.pads.size();
    Dogbone.Result r = Breakout.place(board, 3);
    assertEquals(before, board.pads.size());
    for (Pad p : board.pads) {
      assertEquals(-1, p.boned);
    }
    assertEquals("ways out laid before routing at U1 32 of 32", r.said());
    Map<Integer, Pad> pads = DogboneTest.byId(r.board());
    Set<Integer> got = new HashSet<>();
    Set<Integer> outer = new HashSet<>();
    Set<String> ends = new HashSet<>();
    for (Dogbone.Bone b : r.bones()) {
      assertTrue(got.add(b.ball()));
      Pad ball = pads.get(b.ball());
      Pad end = pads.get(b.via());
      Pad stub = pads.get(b.stub());
      assertEquals(b.via(), ball.boned);
      assertEquals(b.ball(), end.boneOf);
      assertEquals(b.ball(), stub.boneOf);
      assertTrue(end.stubEnd && !end.isVia && end.layers.equals(Set.of(0)));
      assertTrue(end.terminal());
      assertFalse(ball.terminal());
      assertFalse(stub.terminal());
      assertEquals(ball.netId, end.netId);
      assertEquals(ball.netId, stub.netId);
      // the second ring, three points: the ball, the middle of the four balls it leaves between,
      // the end; the outer row, two: the ball and the end
      boolean second = ringTwo().contains(b.ball());
      assertEquals(second ? 3 : 2, b.line().size());
      double[] from = b.line().get(0);
      double[] mid = b.line().get(second ? 1 : 0);
      double[] to = b.line().get(b.line().size() - 1);
      assertEquals(0.0, Math.hypot(from[0] - ball.centre()[0], from[1] - ball.centre()[1]), 1e-9);
      if (second) {
        assertEquals(0.5, Math.abs(mid[0] - from[0]), 1e-9);
        assertEquals(0.5, Math.abs(mid[1] - from[1]), 1e-9);
      } else {
        outer.add(b.ball());
        assertEquals(1.0, Math.hypot(to[0] - from[0], to[1] - from[1]), 1e-9);
      }
      // the balls span 17.5 to 22.5: the end is a pitch past the outer row, straight on from mid
      boolean alongX = Math.abs(to[1] - mid[1]) < 1e-9;
      double out = alongX ? to[0] : to[1];
      assertTrue(Math.abs(out - 16.5) < 1e-9 || Math.abs(out - 23.5) < 1e-9, "ends at " + out);
      assertTrue(alongX || Math.abs(to[0] - mid[0]) < 1e-9);
      assertEquals(0.0, Math.hypot(to[0] - end.centre()[0], to[1] - end.centre()[1]), 1e-9);
      assertTrue(ends.add(Math.round(to[0] * 100) + "," + Math.round(to[1] * 100)));
      // its copper keeps the clearance from every other ball
      for (Pad p : board.pads) {
        if (p.netId != ball.netId) {
          assertTrue(
              stub.shape.distance(p.shape) >= 0.15 - 1e-9,
              () -> "stub of " + ball.name + " is " + stub.shape.distance(p.shape) + " from " + p.name);
        }
      }
    }
    assertEquals(20, outer.size());
    got.removeAll(outer);
    assertEquals(ringTwo(), got);
    // at depth 2 the second ring gets dog-bones, and only the outer row a way out here
    assertEquals("ways out laid before routing at U1 20 of 20", Breakout.place(board, 2).said());
    // at depth 1 every ball gets a dog-bone
    assertSame(board, Breakout.place(board, 1).board());
  }

  /**
   * The via of a dog-bone gets a way out on the far layer, but not where its net has more to join
   * under the array (here a pad on the back, under the balls): that is joined from the via where
   * it stands.
   */
  @Test
  void aViaWhoseNetHasMoreToJoinUnderTheArrayGetsNoWayOut() {
    Board board = DogboneTest.bga(6, Set.of());
    Board laid = Dogbone.place(Breakout.place(board, 3).board(), 3).board();
    assertEquals("ways out from the dog-bone vias laid before routing at U1 4 of 4", Breakout.back(laid).said());
    // a pad of the net of ball 14 (one of the four in the middle) on the back, under ball 21
    board.pads.add(Pad.rect(500, 20.5, 20.5, 0.4, 0.4, 14, 0.0, "C1-1", Set.of(1)));
    laid = Dogbone.place(Breakout.place(board, 3).board(), 3).board();
    Dogbone.Result r = Breakout.back(laid);
    assertEquals("ways out from the dog-bone vias laid before routing at U1 3 of 3", r.said());
    Map<Integer, Pad> pads = DogboneTest.byId(r.board());
    for (Dogbone.Bone b : r.bones()) {
      assertTrue(pads.get(pads.get(b.ball()).boneOf).netId != 14);
    }
  }

  /**
   * A ball whose two channels are shut gets no way out and stays its net's end; the ball beside it
   * takes its other channel.
   */
  @Test
  void aBallWhoseChannelsAreShutGetsNone() {
    Board board = DogboneTest.bga(6, Set.of());
    // ball 8 (18.5, 19.5) leaves towards x = 16.5 along y = 19 or y = 20: a pad in each
    board.pads.add(Pad.rect(900, 16.9, 19.0, 0.3, 0.3, -1, 0, "X1", Set.of(0)));
    board.pads.add(Pad.rect(901, 16.9, 20.0, 0.3, 0.3, -1, 0, "X2", Set.of(0)));
    Dogbone.Result r = Breakout.place(board, 3);
    assertEquals("ways out laid before routing at U1 31 of 32", r.said());
    Map<Integer, Pad> pads = DogboneTest.byId(r.board());
    assertEquals(-1, pads.get(8).boned);
    assertTrue(pads.get(8).terminal());
    Pad end = pads.get(pads.get(9).boned); // ball 9 (18.5, 20.5): along y = 21
    assertEquals(16.5, end.centre()[0], 1e-9);
    assertEquals(21.0, end.centre()[1], 1e-9);
    for (Dogbone.Bone b : r.bones()) {
      assertTrue(Geo.line(b.line()).distance(pads.get(900).shape) > 0.15);
      assertTrue(Geo.line(b.line()).distance(pads.get(901).shape) > 0.15);
    }
  }

  /**
   * Of the two channels a ball may leave by, its stub takes the one that turns towards where its
   * net goes; a ball whose net has no pad outside the array gets no way out.
   */
  @Test
  void aWayOutTurnsTowardsWhereItsNetGoes() {
    for (double y : new double[] {5.0, 35.0}) {
      Board board = DogboneTest.bga(6, Set.of());
      // only ball 8 (18.5, 19.5) has a pad outside the array, far to the left, below or above
      board.pads.removeIf(p -> p.padId >= 36);
      board.pads.add(Pad.rect(36 + 8, 5.0, y, 0.8, 0.8, 8, 0, "P8", Set.of(0)));
      Dogbone.Result r = Breakout.place(board, 3);
      assertEquals("ways out laid before routing at U1 1 of 1", r.said());
      Dogbone.Bone b = r.bones().get(0);
      assertEquals(8, b.ball());
      assertEquals(16.5, b.line().get(2)[0], 1e-9);
      assertEquals(y < 20 ? 19.0 : 20.0, b.line().get(2)[1], 1e-9);
    }
  }
}
