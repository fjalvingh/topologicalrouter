package to.etc.weaveengine.topo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Gate-sequence paths and topological crossing counts (topo/runs.py, design section 9.4). */
public final class Runs {
  private Runs() {}

  /**
   * A path as the ordered gates it crosses. {@code uLeft[i]} says whether the u end of gate i lies
   * to the left of the path's direction of travel.
   */
  public static final class GatePath {
    public final int[] gates;
    public final boolean[] uLeft;

    /** Gate -> its index in the path (the last, should a gate come twice). */
    public final Map<Integer, Integer> pos;

    public GatePath(int[] gates, boolean[] uLeft) {
      this.gates = gates;
      this.uLeft = uLeft;
      this.pos = new HashMap<>();
      for (int i = 0; i < gates.length; i++) {
        pos.put(gates[i], i);
      }
    }
  }

  public static GatePath pathFromSteps(PlanarMap pmap, List<Step> steps) {
    int n = steps.size();
    int[] gates = new int[n];
    boolean[] uLeft = new boolean[n];
    for (int i = 0; i < n; i++) {
      Step s = steps.get(i);
      int e = s.edge();
      double mx = pmap.edgeMid[2 * e];
      double my = pmap.edgeMid[2 * e + 1];
      double dx;
      double dy;
      if (i == 0) {
        int t = steps.get(1).tri();
        dx = pmap.triCen[2 * t] - mx; // heading into the first triangle
        dy = pmap.triCen[2 * t + 1] - my;
      } else {
        int t = s.tri();
        dx = mx - pmap.triCen[2 * t]; // heading out of the triangle just crossed
        dy = my - pmap.triCen[2 * t + 1];
      }
      int u = pmap.edgeV[2 * e];
      uLeft[i] = dx * (pmap.vy[u] - my) - dy * (pmap.vx[u] - mx) > 0;
      gates[i] = e;
    }
    return new GatePath(gates, uLeft);
  }

  /** All edges (gates, walls and terminals) crossed by the straight segment p -> q, in order. */
  public static GatePath airwirePath(PlanarMap pmap, double[] p, double[] q) {
    double dx = q[0] - p[0];
    double dy = q[1] - p[1];
    int ne = pmap.numEdges;
    List<Integer> hit = new ArrayList<>();
    double[] tAt = new double[ne];
    boolean[] sideUPositive = new boolean[ne];
    for (int e = 0; e < ne; e++) {
      int u = pmap.edgeV[2 * e];
      int v = pmap.edgeV[2 * e + 1];
      double ux = pmap.vx[u] - p[0];
      double uy = pmap.vy[u] - p[1];
      double vx = pmap.vx[v] - p[0];
      double vy = pmap.vy[v] - p[1];
      double sideU = dx * uy - dy * ux;
      double sideV = dx * vy - dy * vx;
      double ex = vx - ux;
      double ey = vy - uy;
      double den = dx * ey - dy * ex;
      double t = (ux * ey - uy * ex) / den;
      if (sideU * sideV < 0 && t > 0 && t < 1) {
        hit.add(e);
        tAt[e] = t;
        sideUPositive[e] = sideU > 0;
      }
    }
    // (np.argsort is not stable; equal parameters along the segment would mean it passes through
    // a vertex, which the test of the sides excludes.)
    Integer[] idx = hit.toArray(new Integer[0]);
    Arrays.sort(idx, (a, b) -> Double.compare(tAt[a], tAt[b]));
    int[] gates = new int[idx.length];
    boolean[] uLeft = new boolean[idx.length];
    for (int i = 0; i < idx.length; i++) {
      gates[i] = idx[i];
      uLeft[i] = sideUPositive[idx[i]];
    }
    return new GatePath(gates, uLeft);
  }

  /**
   * Number of forced crossings between two paths, from gate sequences alone.
   *
   * <p>For each maximal shared run of gates, the pair's order is read at both ends (whichever path
   * leaves through the edge adjacent to an endpoint of the last shared gate is nearer that
   * endpoint). The run is one crossing when both ends are determined and the orders are opposite.
   */
  public static int crossCount(PlanarMap pmap, GatePath a, GatePath b) {
    int[] ga = a.gates;
    int na = ga.length;
    List<Integer> shared = new ArrayList<>();
    for (var e : a.pos.entrySet()) {
      if (b.pos.containsKey(e.getKey())) {
        shared.add(e.getValue());
      }
    }
    shared.sort(null);
    int count = 0;
    int done = -1;
    for (int i : shared) {
      if (i <= done) {
        continue; // within the run before
      }
      int j = b.pos.get(ga[i]);
      int iEnd = i;
      int jEnd = j;
      int step = 0;
      while (iEnd + 1 < na) {
        Integer jn = b.pos.get(ga[iEnd + 1]);
        if (jn == null || Math.abs(jn - jEnd) != 1 || (step != 0 && jn - jEnd != step)) {
          break;
        }
        step = jn - jEnd;
        iEnd++;
        jEnd = jn;
      }
      Boolean first = bLeft(pmap, a, b, i, j, -1);
      Boolean last = bLeft(pmap, a, b, iEnd, jEnd, +1);
      if (first != null && last != null && !first.equals(last)) {
        count++;
      }
      done = iEnd;
    }
    return count;
  }

  /** Is b to the left of a (in a's direction of travel) where the run ends? null = undetermined. */
  private static Boolean bLeft(PlanarMap pmap, GatePath a, GatePath b, int i, int j, int direction) {
    int[] ga = a.gates;
    int[] gb = b.gates;
    int ia = i + direction;
    if (!(0 <= ia && ia < ga.length)) {
      return null;
    }
    int g = ga[i];
    int ax = ga[ia];
    int t = pmap.commonTriangle(g, ax);
    if (t < 0) {
      return null;
    }
    int bx = -1;
    for (int jb : new int[] {j - 1, j + 1}) {
      if (0 <= jb && jb < gb.length && gb[jb] != g && pmap.localEdge(t, gb[jb]) >= 0) {
        bx = gb[jb];
      }
    }
    if (bx < 0 || bx == ax) {
      return null;
    }
    boolean aNearU = pmap.sharedVertex(g, ax) == pmap.edgeV[2 * g];
    return aNearU != a.uLeft[i];
  }
}
