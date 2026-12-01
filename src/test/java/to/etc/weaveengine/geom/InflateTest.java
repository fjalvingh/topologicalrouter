package to.etc.weaveengine.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import to.etc.weaveengine.board.Pad;

/** The map's grown shapes ({@link Inflate}). */
class InflateTest {
  /**
   * T18: a round pad's polygon has a side, not a corner, on each axis and each diagonal
   * ({@link Pad#FLAT_ON_AXES}). Between two balls of a row, and of a diagonal, the polygons leave
   * the gap between the circles, and the shapes the map grows from them that gap less twice the
   * growth. (With a corner on each axis the grown corners of a row's two balls face each other and
   * each stands (radius + growth) (1 / cos(pi / 16) - 1) out.) The polygon holds its circle, and the
   * grown shape everything within the growth of the circle.
   */
  @Test
  void twoBallsOfARowLeaveTheGapBetweenTheirCircles() {
    double r = 0.2;
    double pitch = 0.8;
    double delta = 0.1915; // (clearance 0.127, half a 0.127 trace, a margin of 0.001)
    Pad a = Pad.circle(1, 10.0, 20.0, r, 1);
    Pad b = Pad.circle(2, 10.0 + pitch, 20.0, r, 2);
    Pad d = Pad.circle(3, 10.0 + pitch, 20.0 + pitch, r, 3);
    assertTrue(a.shape.isValid());
    assertEquals(17, a.shape.getNumPoints());
    assertEquals(pitch - 2.0 * r, a.shape.distance(b.shape), 1e-9);
    assertEquals(pitch * Math.sqrt(2.0) - 2.0 * r, a.shape.distance(d.shape), 1e-9);

    Geometry ga = Inflate.inflate(a.shape, delta);
    Geometry gb = Inflate.inflate(b.shape, delta);
    Geometry gd = Inflate.inflate(d.shape, delta);
    assertEquals(pitch - 2.0 * (r + delta), ga.distance(gb), 1e-9);
    assertEquals(pitch * Math.sqrt(2.0) - 2.0 * (r + delta), ga.distance(gd), 1e-9);

    for (int i = 0; i < 720; i++) {
      double t = Math.PI * i / 360.0;
      double cos = Math.cos(t);
      double sin = Math.sin(t);
      assertTrue(a.shape.contains(Geo.point(10.0 + (r - 1e-9) * cos, 20.0 + (r - 1e-9) * sin)), "angle " + i / 2.0);
      assertTrue(
          ga.contains(Geo.point(10.0 + (r + delta - 1e-9) * cos, 20.0 + (r + delta - 1e-9) * sin)),
          "angle " + i / 2.0);
    }
  }
}
