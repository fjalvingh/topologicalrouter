package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A way out cut where its routes join it ({@link Router#cutAt}). */
class CutBoneTest {
  // a ball at (0, 0), its way out diagonal to (0.5, 0.5) and on up to (0.5, 2)
  private static final List<double[]> WAY = List.of(new double[] {0, 0}, new double[] {0.5, 0.5}, new double[] {0.5, 2});

  @Test
  void aRouteJoiningPartWayLeavesNoTailBeyondIt() {
    // the route ends beside the way out, 0.09 off it, at y 1.0
    List<double[]> got = Router.cutAt(WAY, List.of(new double[] {0.59, 1.0}));
    assertEquals(3, got.size());
    assertArrayEquals(new double[] {0.5, 1.0}, got.get(2), 1e-9);
  }

  @Test
  void aRouteAtTheEndOrNoneKeepsItWhole() {
    assertSame(WAY, Router.cutAt(WAY, List.of(new double[] {0.5, 2})));
    assertSame(WAY, Router.cutAt(WAY, List.of()));
    // the farthest join counts
    assertArrayEquals(new double[] {0.5, 1.5}, Router.cutAt(WAY, List.of(new double[] {0.4, 0.6}, new double[] {0.5, 1.5})).get(2), 1e-9);
  }

  @Test
  void aRouteJoiningOnlyAtTheBallLeavesNoneOfIt() {
    assertEquals(0, Router.cutAt(WAY, List.of(new double[] {0, 0})).size());
  }
}
