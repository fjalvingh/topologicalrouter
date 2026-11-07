package to.etc.weaveengine.geom;

/**
 * The exact Euclidean distance transform of a grid (scipy's {@code
 * ndimage.distance_transform_edt}, used by topo/search.py ``_far``).
 *
 * <p>For every cell that is set, the distance (in cells) to the nearest cell that is not set; 0 for
 * a cell that is not set. scipy works out the nearest feature and then takes the square root of
 * the integer squared distance to it; this works out the squared distance exactly (Felzenszwalb
 * and Huttenlocher, "Distance transforms of sampled functions", two passes of the lower envelope
 * of parabolas) and takes its square root, so the values are the same.
 */
public final class Edt {
  private Edt() {}

  /** Stands for "no feature cell in this line" (an integer larger than any squared distance here). */
  private static final double FAR = 1e20;

  /**
   * The distance transform of {@code set}, a grid of {@code nx} by {@code ny} cells indexed {@code
   * [i * ny + j]}. A grid with no cell that is not set gives infinity everywhere (scipy gives
   * nonsense there; the Python never asks).
   */
  public static double[] transform(boolean[] set, int nx, int ny) {
    int n = nx * ny;
    double[] sq = new double[n];
    int m = Math.max(nx, ny);
    double[] f = new double[m];
    double[] d = new double[m];
    int[] v = new int[m];
    double[] z = new double[m + 1];
    // Along j, per row i.
    for (int i = 0; i < nx; i++) {
      for (int j = 0; j < ny; j++) {
        f[j] = set[i * ny + j] ? FAR : 0.0;
      }
      line(f, ny, d, v, z);
      for (int j = 0; j < ny; j++) {
        sq[i * ny + j] = d[j];
      }
    }
    // Along i, per column j.
    for (int j = 0; j < ny; j++) {
      for (int i = 0; i < nx; i++) {
        f[i] = sq[i * ny + j];
      }
      line(f, nx, d, v, z);
      for (int i = 0; i < nx; i++) {
        sq[i * ny + j] = d[i];
      }
    }
    double[] out = new double[n];
    for (int c = 0; c < n; c++) {
      out[c] = sq[c] >= FAR / 2 ? Double.POSITIVE_INFINITY : Math.sqrt(sq[c]);
    }
    return out;
  }

  /** One-dimensional squared distance transform of f[0..n) into d (Felzenszwalb-Huttenlocher). */
  private static void line(double[] f, int n, double[] d, int[] v, double[] z) {
    int k = 0;
    v[0] = 0;
    z[0] = Double.NEGATIVE_INFINITY;
    z[1] = Double.POSITIVE_INFINITY;
    for (int q = 1; q < n; q++) {
      double s = intersect(f, q, v[k]);
      while (s <= z[k]) {
        k--;
        s = intersect(f, q, v[k]);
      }
      k++;
      v[k] = q;
      z[k] = s;
      z[k + 1] = Double.POSITIVE_INFINITY;
    }
    k = 0;
    for (int q = 0; q < n; q++) {
      while (z[k + 1] < q) {
        k++;
      }
      double dq = q - v[k];
      // An entry of FAR stays at least FAR: no feature cell on this line, whatever is added.
      d[q] = f[v[k]] >= FAR ? FAR : dq * dq + f[v[k]];
    }
  }

  private static double intersect(double[] f, int q, int p) {
    return ((f[q] + (double) q * q) - (f[p] + (double) p * p)) / (2.0 * q - 2.0 * p);
  }
}
