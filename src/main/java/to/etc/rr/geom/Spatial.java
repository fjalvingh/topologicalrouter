package to.etc.rr.geom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.locationtech.jts.geom.CoordinateSequence;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.index.strtree.STRtree;

/** The spatial queries the router needs: what is near, within a distance, or intersecting. */
public final class Spatial {
  private Spatial() {}

  /**
   * shapely ``STRtree``: geometries by index. Queries return the indices of the matching
   * geometries in ascending order, which is the order the Python relies on wherever the first match
   * wins.
   */
  public static final class Tree {
    private final List<? extends Geometry> geoms;
    private final STRtree tree = new STRtree();

    public Tree(List<? extends Geometry> geoms) {
      this.geoms = geoms;
      for (int i = 0; i < geoms.size(); i++) {
        Geometry g = geoms.get(i);
        if (g != null && !g.isEmpty()) {
          tree.insert(g.getEnvelopeInternal(), i);
        }
      }
      tree.build();
    }

    public Geometry geom(int i) {
      return geoms.get(i);
    }

    public int size() {
      return geoms.size();
    }

    /** Indices of the geometries whose envelopes meet the envelope of {@code g} grown by {@code d}. */
    public int[] candidates(Geometry g, double d) {
      Envelope env = new Envelope(g.getEnvelopeInternal());
      env.expandBy(d);
      return candidates(env);
    }

    public int[] candidates(Envelope env) {
      List<?> hits = tree.query(env);
      int[] out = new int[hits.size()];
      for (int i = 0; i < out.length; i++) {
        out[i] = (Integer) hits.get(i);
      }
      Arrays.sort(out);
      return out;
    }

    /** ``predicate="dwithin"``: geometries within {@code d} of {@code g}. */
    public int[] dwithin(Geometry g, double d) {
      return dwithin(g, d, 0);
    }

    /**
     * {@link #dwithin(Geometry, double)}, of the geometries from index {@code from} on only (a
     * caller that wants each pair once asks for those after its own). For a line, what {@link
     * Spatial#apart} rules out is not measured: the answer is the same.
     */
    public int[] dwithin(Geometry g, double d, int from) {
      int[] cand = candidates(g, d);
      int[] out = new int[cand.length];
      int n = 0;
      LineString line = g instanceof LineString l ? l : null;
      for (int i : cand) {
        if (i < from) {
          continue;
        }
        Geometry o = geoms.get(i);
        if (line != null && apart(line, o, d)) {
          continue;
        }
        if (g.isWithinDistance(o, d)) {
          out[n++] = i;
        }
      }
      return n == out.length ? out : Arrays.copyOf(out, n);
    }

    /** ``predicate="intersects"``. */
    public int[] intersects(Geometry g) {
      List<Integer> out = new ArrayList<>();
      for (int i : candidates(g, 0.0)) {
        if (g.intersects(geoms.get(i))) {
          out.add(i);
        }
      }
      return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** No predicate: envelopes that meet. */
    public int[] query(Geometry g) {
      return candidates(g, 0.0);
    }

    /** The index of the nearest geometry (shapely ``STRtree.nearest``), or -1 for an empty tree. */
    public int nearest(Geometry g) {
      int best = -1;
      double bestD = Double.POSITIVE_INFINITY;
      for (int i = 0; i < geoms.size(); i++) {
        Geometry o = geoms.get(i);
        if (o == null || o.isEmpty()) {
          continue;
        }
        double d = g.distance(o);
        if (d < bestD) {
          bestD = d;
          best = i;
        }
      }
      return best;
    }
  }

  /**
   * Whether line {@code a} is surely farther than {@code d} from {@code b}: true only when a lower
   * bound of their distance exceeds d by more than any rounding (1e-9), so that {@code
   * a.isWithinDistance(b, d)} is false; false says nothing. The bound is the least distance of a's
   * segments to b's segments (b a line) or to b's bounding rectangle (anything else), in plain
   * arithmetic with no allocation: the check of a drawing asks this of every pair of traces and of
   * every trace and pad whose bounds come near, and nearly all of them are far apart (measured
   * 2026-12-06: 15 to 20 % of a bench run was JTS measuring those in full).
   */
  public static boolean apart(LineString a, Geometry b, double d) {
    Envelope eb = b.getEnvelopeInternal();
    CoordinateSequence ca = a.getCoordinateSequence();
    int na = ca.size();
    if (na < 2 || eb.isNull() || !(d >= 0.0)) {
      return false;
    }
    double lim = d + 1e-9 + 1e-12 * d;
    double lim2 = lim * lim;
    double bx0 = eb.getMinX();
    double by0 = eb.getMinY();
    double bx1 = eb.getMaxX();
    double by1 = eb.getMaxY();
    CoordinateSequence cb = b instanceof LineString l && l.getNumPoints() >= 2 ? l.getCoordinateSequence() : null;
    int nb = cb == null ? 0 : cb.size();
    double px = ca.getX(0);
    double py = ca.getY(0);
    for (int i = 1; i < na; i++) {
      double qx = ca.getX(i);
      double qy = ca.getY(i);
      double x0 = Math.min(px, qx);
      double x1 = Math.max(px, qx);
      double y0 = Math.min(py, qy);
      double y1 = Math.max(py, qy);
      double gx = Math.max(0.0, Math.max(bx0 - x1, x0 - bx1));
      double gy = Math.max(0.0, Math.max(by0 - y1, y0 - by1));
      if (!(gx * gx + gy * gy > lim2)) { // this segment's bounds come near b's (or a NaN: not ruled out)
        if (cb == null) {
          if (!(segBox(px, py, qx, qy, bx0, by0, bx1, by1) > lim)) {
            return false;
          }
        } else {
          double rx = cb.getX(0);
          double ry = cb.getY(0);
          for (int j = 1; j < nb; j++) {
            double sx = cb.getX(j);
            double sy = cb.getY(j);
            double hx = Math.max(0.0, Math.max(Math.min(rx, sx) - x1, x0 - Math.max(rx, sx)));
            double hy = Math.max(0.0, Math.max(Math.min(ry, sy) - y1, y0 - Math.max(ry, sy)));
            if (!(hx * hx + hy * hy > lim2) && !(segSeg(px, py, qx, qy, rx, ry, sx, sy) > lim)) {
              return false;
            }
            rx = sx;
            ry = sy;
          }
        }
      }
      px = qx;
      py = qy;
    }
    return true;
  }

  /** The distance of segment pq to the rectangle (0 where it touches or enters it). */
  private static double segBox(
      double px, double py, double qx, double qy, double x0, double y0, double x1, double y1) {
    if ((px >= x0 && px <= x1 && py >= y0 && py <= y1) || (qx >= x0 && qx <= x1 && qy >= y0 && qy <= y1)) {
      return 0.0;
    }
    return Math.min(
        Math.min(segSeg(px, py, qx, qy, x0, y0, x1, y0), segSeg(px, py, qx, qy, x1, y0, x1, y1)),
        Math.min(segSeg(px, py, qx, qy, x1, y1, x0, y1), segSeg(px, py, qx, qy, x0, y1, x0, y0)));
  }

  /** The distance of segments pq and rs (0 where they cross). */
  private static double segSeg(
      double px, double py, double qx, double qy, double rx, double ry, double sx, double sy) {
    double o1 = (qx - px) * (ry - py) - (qy - py) * (rx - px);
    double o2 = (qx - px) * (sy - py) - (qy - py) * (sx - px);
    double o3 = (sx - rx) * (py - ry) - (sy - ry) * (px - rx);
    double o4 = (sx - rx) * (qy - ry) - (sy - ry) * (qx - rx);
    if (((o1 > 0 && o2 < 0) || (o1 < 0 && o2 > 0)) && ((o3 > 0 && o4 < 0) || (o3 < 0 && o4 > 0))) {
      return 0.0;
    }
    // (touching, or one end on the other's line: one of the four below is 0 or as good as)
    return Math.min(
        Math.min(pointSeg(rx, ry, px, py, qx, qy), pointSeg(sx, sy, px, py, qx, qy)),
        Math.min(pointSeg(px, py, rx, ry, sx, sy), pointSeg(qx, qy, rx, ry, sx, sy)));
  }

  /** The distance of point (x, y) to segment ab. */
  private static double pointSeg(double x, double y, double ax, double ay, double bx, double by) {
    double ex = bx - ax;
    double ey = by - ay;
    double len2 = ex * ex + ey * ey;
    double t = len2 <= 0.0 ? 0.0 : ((x - ax) * ex + (y - ay) * ey) / len2;
    t = t < 0.0 ? 0.0 : Math.min(t, 1.0);
    double dx = x - (ax + t * ex);
    double dy = y - (ay + t * ey);
    return Math.sqrt(dx * dx + dy * dy);
  }

  /**
   * scipy {@code cKDTree(pts).query(pts, k=2)[0][:, 1]}: for each point the distance to the
   * nearest other point (0 where two points coincide), measured as cKDTree does, the square root of
   * the sum of the squared differences. Exact (a sweep in x).
   */
  public static double[] nearestOther(double[][] pts) {
    int n = pts.length;
    Integer[] order = new Integer[n];
    for (int i = 0; i < n; i++) {
      order[i] = i;
    }
    Arrays.sort(order, (a, b) -> Double.compare(pts[a][0], pts[b][0]));
    double[] out = new double[n];
    Arrays.fill(out, Double.POSITIVE_INFINITY);
    for (int oi = 0; oi < n; oi++) {
      int i = order[oi];
      double best = Double.POSITIVE_INFINITY;
      for (int dir = -1; dir <= 1; dir += 2) {
        for (int oj = oi + dir; oj >= 0 && oj < n; oj += dir) {
          int j = order[oj];
          double dx = pts[j][0] - pts[i][0];
          if (dx * dx > best * best) {
            break;
          }
          double dy = pts[j][1] - pts[i][1];
          double d = Math.sqrt(dx * dx + dy * dy);
          if (d < best) {
            best = d;
          }
        }
      }
      out[i] = best;
    }
    return out;
  }
}
