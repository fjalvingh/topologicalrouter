package to.etc.weaveengine.geom;

import java.util.HashMap;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.operation.distance.IndexedFacetDistance;

/** Gate width estimate and capacity (geom/capacity.py, design section 6.3). */
public final class Capacity {
  private Capacity() {}

  /**
   * Width estimate w(e) of every edge (6.3).
   *
   * <p>w(e) = min(|e|, dist(u, obstacle(v)), dist(v, obstacle(u))). The distance terms stop slanted
   * edges between parallel obstacles being overestimated. They are skipped when both ends lie on
   * the same obstacle (they would be 0).
   */
  public static double[] edgeWidth(
      double[][] verts, int[][] edgeV, double[] edgeLen, int[] edgeKind, int[] vObs, Map<Integer, Geometry> obsGeom) {
    double[] width = edgeLen.clone();
    Map<Integer, IndexedFacetDistance> dist = new HashMap<>();
    for (int e = 0; e < edgeV.length; e++) {
      int u = edgeV[e][0];
      int v = edgeV[e][1];
      if (vObs[u] != vObs[v] && vObs[u] >= 0 && vObs[v] >= 0 && edgeKind[e] == 0) {
        double dUv = distance(dist, obsGeom, vObs[v], verts[u]);
        double dVu = distance(dist, obsGeom, vObs[u], verts[v]);
        width[e] = Math.min(width[e], Math.min(dUv, dVu));
      }
    }
    return width;
  }

  private static double distance(Map<Integer, IndexedFacetDistance> cache, Map<Integer, Geometry> obsGeom, int obs, double[] p) {
    IndexedFacetDistance d = cache.computeIfAbsent(obs, o -> new IndexedFacetDistance(obsGeom.get(o)));
    return d.distance(Geo.point(p[0], p[1]));
  }

  /** cap(e) = floor(w(e) / (t + s)) + 1, with walls at 0. */
  public static int[] capacityFromWidth(double[] width, int[] edgeKind, double pitch) {
    int[] cap = new int[width.length];
    for (int e = 0; e < width.length; e++) {
      cap[e] = edgeKind[e] == 1 ? 0 : (int) Math.floor(width[e] / pitch + 1e-9) + 1;
    }
    return cap;
  }
}
