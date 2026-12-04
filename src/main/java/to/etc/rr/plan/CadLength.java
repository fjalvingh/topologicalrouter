package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.board.Pad;
import to.etc.rr.geom.Geo;

/**
 * The length of a net's traces as KiCad measures it for a pair's skew (its {@code
 * LENGTH_DELAY_CALCULATION}): the segments of a layer are chained where exactly two of their ends
 * meet, and a chain that ends inside a via of its net (anywhere in it), or at the position of a pad
 * of its net, counts from the via's or pad's centre straight to where the chain leaves its copper.
 * What a trace does inside its via (where a pair's side meets the via it turns there) then does not
 * count; tuned by the plain sum, the mainboard's PCIE_MPU_TX and ETH_TRD1 came out 0.39 and 0.46 mm
 * apart in KiCad. (Via heights and pad-to-die lengths are not counted: a pair's two nets have the
 * same vias, and the router does not know the pad-to-die lengths.)
 */
final class CadLength {
  private CadLength() {}

  /** One layer's segment, its two ends. */
  private record Seg(int layer, double[] a, double[] b) {}

  /**
   * mm: the length of {@code wires} ({@code lines}, on {@code wireLayer}) as KiCad counts it; {@code
   * own}: the vias and pads of their net.
   */
  static double of(List<Integer> wires, Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireLayer, List<Pad> own) {
    List<Seg> segs = new ArrayList<>();
    for (int w : wires) {
      List<double[]> l = lines.get(w);
      Integer layer = wireLayer.get(w);
      if (l == null || layer == null) {
        continue;
      }
      for (int i = 0; i + 1 < l.size(); i++) {
        if (!same(l.get(i), l.get(i + 1))) {
          segs.add(new Seg(layer, l.get(i), l.get(i + 1)));
        }
      }
    }
    Map<String, List<Integer>> ends = new HashMap<>();
    for (int i = 0; i < segs.size(); i++) {
      Seg s = segs.get(i);
      ends.computeIfAbsent(key(s.layer(), s.a()), k -> new ArrayList<>()).add(i);
      ends.computeIfAbsent(key(s.layer(), s.b()), k -> new ArrayList<>()).add(i);
    }
    boolean[] used = new boolean[segs.size()];
    double sum = 0.0;
    for (int i = 0; i < segs.size(); i++) {
      if (used[i]) {
        continue;
      }
      used[i] = true;
      Seg s = segs.get(i);
      List<double[]> chain = new ArrayList<>(List.of(s.a(), s.b()));
      for (int side = 0; side < 2; side++) {
        while (true) {
          double[] p = side == 0 ? chain.get(chain.size() - 1) : chain.get(0);
          List<Integer> at = ends.get(key(s.layer(), p));
          if (at.size() != 2) {
            break; // (a branch or an end)
          }
          int j = used[at.get(0)] ? at.get(1) : at.get(0);
          if (used[j]) {
            break;
          }
          used[j] = true;
          Seg t = segs.get(j);
          double[] q = same(t.a(), p) ? t.b() : t.a();
          if (side == 0) {
            chain.add(q);
          } else {
            chain.add(0, q);
          }
        }
      }
      sum += clipped(chain, s.layer(), own);
    }
    return sum;
  }

  /** The chain's length with each end inside its own copper counted straight from that copper's centre. */
  static double clipped(List<double[]> chain, int layer, List<Pad> own) {
    double len = length(chain, 0, chain.size() - 1);
    if (chain.size() < 2) {
      return len;
    }
    for (int end = 0; end < 2; end++) {
      double[] p = end == 0 ? chain.get(0) : chain.get(chain.size() - 1);
      for (Pad c : own) {
        if (!c.on(layer)) {
          continue;
        }
        double[] centre = c.centre();
        boolean in;
        if (c.isVia && c.radius != null) {
          in = Math.hypot(p[0] - centre[0], p[1] - centre[1]) <= c.radius;
        } else {
          in = same(p, centre); // (a pad: only a chain that ends at its position)
        }
        if (!in) {
          continue;
        }
        // the first vertex outside, from this end
        int n = chain.size();
        int k = 1;
        while (k < n && inside(c, chain.get(end == 0 ? k : n - 1 - k))) {
          k++;
        }
        if (k >= n) {
          break; // (all of it inside: as it is)
        }
        double[] last = chain.get(end == 0 ? k - 1 : n - k);
        double[] out = chain.get(end == 0 ? k : n - 1 - k);
        double[] exit = exit(c, last, out);
        double old = end == 0 ? length(chain, 0, k) : length(chain, n - 1 - k, n - 1);
        double now = Math.hypot(exit[0] - centre[0], exit[1] - centre[1]) + Math.hypot(out[0] - exit[0], out[1] - exit[1]);
        len += now - old;
        break;
      }
    }
    return len;
  }

  private static boolean inside(Pad c, double[] p) {
    if (c.isVia && c.radius != null) {
      double[] m = c.centre();
      return Math.hypot(p[0] - m[0], p[1] - m[1]) <= c.radius;
    }
    return c.shape.covers(Geo.point(p[0], p[1]));
  }

  /** Where the segment from {@code in} (inside) to {@code out} leaves the copper. */
  private static double[] exit(Pad c, double[] in, double[] out) {
    if (c.isVia && c.radius != null) {
      double[] m = c.centre();
      double dx = out[0] - in[0];
      double dy = out[1] - in[1];
      double fx = in[0] - m[0];
      double fy = in[1] - m[1];
      double a = dx * dx + dy * dy;
      double b = 2 * (fx * dx + fy * dy);
      double cc = fx * fx + fy * fy - c.radius * c.radius;
      double t = (-b + Math.sqrt(Math.max(0.0, b * b - 4 * a * cc))) / (2 * a);
      return new double[] {in[0] + t * dx, in[1] + t * dy};
    }
    Geometry x = Geo.line(List.of(in, out)).intersection(c.shape.getExteriorRing());
    double[] best = in;
    double bd = Double.POSITIVE_INFINITY;
    for (Coordinate k : x.getCoordinates()) {
      double d = Math.hypot(k.x - in[0], k.y - in[1]);
      if (d < bd) {
        bd = d;
        best = new double[] {k.x, k.y};
      }
    }
    return best;
  }

  private static double length(List<double[]> l, int from, int to) {
    double s = 0.0;
    for (int i = from; i < to; i++) {
      s += Math.hypot(l.get(i + 1)[0] - l.get(i)[0], l.get(i + 1)[1] - l.get(i)[1]);
    }
    return s;
  }

  private static boolean same(double[] a, double[] b) {
    return Math.abs(a[0] - b[0]) < 1e-6 && Math.abs(a[1] - b[1]) < 1e-6;
  }

  private static String key(int layer, double[] p) {
    return layer + ":" + Math.round(p[0] * 1e5) + ":" + Math.round(p[1] * 1e5);
  }
}
