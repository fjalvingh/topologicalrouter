package to.etc.rr.geom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;

/** {@link Spatial#apart} and the queries that use it give what the exact measure gives. */
class SpatialTest {
  private static LineString line(Random r, double size, int points, double step) {
    List<double[]> pts = new ArrayList<>();
    double x = r.nextDouble() * size;
    double y = r.nextDouble() * size;
    pts.add(new double[] {x, y});
    for (int i = 1; i < points; i++) {
      // (now and then a step along an axis, or none at all: the cases with zeros in them)
      int kind = r.nextInt(8);
      x += kind == 0 ? 0.0 : (r.nextDouble() - 0.5) * step;
      y += kind <= 1 ? 0.0 : (r.nextDouble() - 0.5) * step;
      pts.add(new double[] {x, y});
    }
    return Geo.line(pts);
  }

  /** Never "apart" where JTS says within; and for two lines always "apart" where they are clearly farther. */
  @Test
  void apartAgreesWithTheExactDistance() {
    Random r = new Random(20261206L);
    int ruledOut = 0;
    for (int n = 0; n < 20000; n++) {
      LineString a = line(r, 10.0, 2 + r.nextInt(6), 3.0);
      boolean other = r.nextInt(3) == 0;
      Geometry b =
          other
              ? Geo.buffer(Geo.point(r.nextDouble() * 10.0, r.nextDouble() * 10.0), 0.1 + r.nextDouble())
              : line(r, 10.0, 2 + r.nextInt(6), 3.0);
      double d = r.nextInt(10) == 0 ? 0.0 : r.nextDouble() * 2.0;
      boolean apart = Spatial.apart(a, b, d);
      if (apart) {
        ruledOut++;
        assertFalse(a.isWithinDistance(b, d), "ruled out, but within " + d + ": " + a + " " + b);
      } else if (!other) {
        assertTrue(a.distance(b) <= d + 1e-6, "not ruled out at " + a.distance(b) + " > " + d);
      }
    }
    assertTrue(ruledOut > 2000, "the test rules something out: " + ruledOut);
    // exactly at the distance, and touching: never ruled out
    LineString a = Geo.line(List.of(new double[] {0, 0}, new double[] {4, 0}));
    assertFalse(Spatial.apart(a, Geo.line(List.of(new double[] {1, 0.5}, new double[] {3, 0.5})), 0.5));
    assertFalse(Spatial.apart(a, Geo.line(List.of(new double[] {2, -1}, new double[] {2, 1})), 0.0));
    assertFalse(Spatial.apart(a, Geo.line(List.of(new double[] {4, 0}, new double[] {6, 3})), 0.0));
    assertFalse(Spatial.apart(a, Geo.line(List.of(new double[] {1, 0}, new double[] {3, 0})), 0.0));
    assertTrue(Spatial.apart(a, Geo.line(List.of(new double[] {1, 0.5}, new double[] {3, 0.5})), 0.4999));
    assertFalse(Spatial.apart(a, Geo.box(1, -1, 2, 1), 0.0)); // crosses the rectangle
    assertFalse(Spatial.apart(Geo.line(List.of(new double[] {1.2, 0}, new double[] {1.8, 0.1})), Geo.box(1, -1, 2, 1), 0.0)); // inside it
  }

  /** The index gives the same with the lines ruled out as the plain test of every candidate. */
  @Test
  void dwithinIsWhatEveryCandidateMeasuredGives() {
    Random r = new Random(7L);
    List<Geometry> geoms = new ArrayList<>();
    for (int i = 0; i < 300; i++) {
      geoms.add(i % 4 == 0 ? Geo.buffer(Geo.point(r.nextDouble() * 20.0, r.nextDouble() * 20.0), 0.3) : line(r, 20.0, 2 + r.nextInt(8), 2.0));
    }
    Spatial.Tree tree = new Spatial.Tree(geoms);
    for (int i = 0; i < 300; i++) {
      if (!(geoms.get(i) instanceof LineString l)) {
        continue;
      }
      double d = r.nextDouble();
      List<Integer> all = new ArrayList<>();
      List<Integer> after = new ArrayList<>();
      for (int j = 0; j < geoms.size(); j++) {
        if (l.isWithinDistance(geoms.get(j), d)) {
          all.add(j);
          if (j > i) {
            after.add(j);
          }
        }
      }
      assertArrayEquals(all.stream().mapToInt(Integer::intValue).toArray(), tree.dwithin(l, d));
      assertArrayEquals(after.stream().mapToInt(Integer::intValue).toArray(), tree.dwithin(l, d, i + 1));
    }
  }
}
