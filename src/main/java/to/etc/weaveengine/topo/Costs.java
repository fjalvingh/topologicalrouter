package to.etc.weaveengine.topo;

import java.util.Arrays;
import to.etc.weaveengine.geom.Spatial;

/** Cost model helpers (topo/costs.py, design sections 9 and 20). See {@link CostParams}. */
public final class Costs {
  private Costs() {}

  /** The median over the pads of the distance to the nearest other pad (1 if there is none). */
  public static double medianPadPitch(PlanarMap pmap) {
    double[][] pts = pmap.padCentre.values().toArray(new double[0][]);
    if (pts.length < 2) {
      return 1.0;
    }
    double[] dist = Spatial.nearestOther(pts);
    Arrays.sort(dist);
    int n = dist.length;
    // np.median: the middle value, or the mean of the two middle ones.
    double median = n % 2 == 1 ? dist[n / 2] : (dist[n / 2 - 1] + dist[n / 2]) / 2.0;
    return median != 0.0 ? median : 1.0;
  }
}
