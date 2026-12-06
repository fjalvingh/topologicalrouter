package to.etc.rr.topo;

import java.util.Arrays;
import to.etc.rr.geom.Geo;

/**
 * The search kernel (topo/kernel.py, design sections 3, 8 and 19.7): the slot-aware A* on flat
 * arrays.
 *
 * <p>The Python compiles these functions with numba, and runs them as plain Python without it;
 * here they are plain Java (so {@link #AVAILABLE} is always true, and the fallback machinery of
 * accel.py has no counterpart). The Python's {@code Tables} copy of the map's transitions is not
 * needed: the search reads {@link PlanarMap#tr} itself. What is left of {@code Tables} is the
 * search's workspace ({@link Workspace}), one per thread.
 */
public final class Kernel {
  private Kernel() {}

  /** The compiled kernels are in use (always: there is nothing to compile). */
  public static final boolean AVAILABLE = true;

  /** Node id = half_edge * 16 + slot. */
  public static final int SLOTS = 16;

  /**
   * What a length costs beside a wire of the same net: next to nothing (11), but shorter is still
   * better.
   */
  public static final double RIDE = 0.05;

  /** {@code parentTr} of a node that goes on from a pad of the net the wire came to (0, 1: a transition). */
  public static final int THROUGH = 2;

  /**
   * The search workspace (what the Python keeps in {@code Tables}): per node its cost so far, its
   * parent and the transition that led to it, the nodes touched (to reset them), the heap, and per
   * edge the places beside the net's wires ({@code ride}) and which pad of the net it belongs to
   * ({@code own}). Between searches {@code g} is infinite, {@code parent} -1, {@code ride} and
   * {@code own} zero everywhere. Sized from {@link PlanarMap#edgeRoom}; it grows with the map.
   *
   * <p>Never shared between threads: {@link #get} gives each thread its own.
   */
  public static final class Workspace {
    public double[] g = new double[0];
    public int[] parent = new int[0];
    public byte[] parentTr = new byte[0];
    public int[] touched = new int[0];
    public double[] heapF = new double[1024];
    public double[] heapG = new double[1024];
    public int[] heapN = new int[1024];

    /** Per edge: the places beside a wire of the net being routed. */
    public long[] ride = new long[0];

    /** Per edge: 1 + which pad of that net it is an edge of (0: of none). */
    public int[] own = new int[0];

    /** Per triangle (filled by {@link #astar}). */
    public double[] best = new double[0];

    public int[] bestNode = new int[0];

    // ---- what astar returns ----

    /** The goal node, or -1 if none. */
    public int goal;

    /** Its cost. */
    public double cost;

    /** The number of nodes touched (the first entries of {@link #touched}). */
    public int nTouched;

    private int size;

    /** Makes room for a map with this many edges and triangles of room. */
    public void ensure(int edgeRoom, int triRoom) {
      int nodes = 2 * edgeRoom * SLOTS;
      if (g.length < nodes) {
        int was = g.length;
        g = Arrays.copyOf(g, nodes);
        Arrays.fill(g, was, nodes, Double.POSITIVE_INFINITY);
        parent = Arrays.copyOf(parent, nodes);
        Arrays.fill(parent, was, nodes, -1);
        parentTr = Arrays.copyOf(parentTr, nodes);
        touched = new int[nodes];
      }
      if (ride.length < edgeRoom) {
        ride = Arrays.copyOf(ride, edgeRoom);
        own = Arrays.copyOf(own, edgeRoom);
      }
      if (best.length < triRoom) {
        best = new double[triRoom];
        bestNode = new int[triRoom];
      }
    }

    private void push(double f, double cost, int node) {
      if (size >= heapF.length) {
        // (The Python gives up with -2 and searches again with a heap four times as large: the
        // same search, so growing in place gives the same result.)
        int n = 4 * heapF.length;
        heapF = Arrays.copyOf(heapF, n);
        heapG = Arrays.copyOf(heapG, n);
        heapN = Arrays.copyOf(heapN, n);
      }
      double[] hf = heapF;
      double[] hg = heapG;
      int[] hn = heapN;
      int i = size;
      size++;
      while (i > 0) {
        int up = (i - 1) >> 1;
        if (hf[up] <= f) {
          break;
        }
        hf[i] = hf[up];
        hg[i] = hg[up];
        hn[i] = hn[up];
        i = up;
      }
      hf[i] = f;
      hg[i] = cost;
      hn[i] = node;
    }

    /** Takes the root off the heap (the caller has read it). */
    private void pop() {
      size--;
      if (size > 0) {
        double[] hf = heapF;
        double[] hg = heapG;
        int[] hn = heapN;
        double f = hf[size];
        double c = hg[size];
        int nd = hn[size];
        int i = 0;
        while (true) {
          int child = 2 * i + 1;
          if (child >= size) {
            break;
          }
          if (child + 1 < size && hf[child + 1] < hf[child]) {
            child++;
          }
          if (hf[child] >= f) {
            break;
          }
          hf[i] = hf[child];
          hg[i] = hg[child];
          hn[i] = hn[child];
          i = child;
        }
        hf[i] = f;
        hg[i] = c;
        hn[i] = nd;
      }
    }

    /** Resets the nodes the last search touched. */
    public void reset() {
      for (int i = 0; i < nTouched; i++) {
        int n = touched[i];
        g[n] = Double.POSITIVE_INFINITY;
        parent[n] = -1;
      }
      nTouched = 0;
    }
  }

  private static final ThreadLocal<Workspace> WORKSPACE = ThreadLocal.withInitial(Workspace::new);

  /** This thread's workspace. */
  public static Workspace get() {
    return WORKSPACE.get();
  }

  /** What a search is asked (the arguments of the Python's {@code astar} that are not the map's or the state's). */
  public static final class Query {
    public int[] starts = new int[0];
    public double[] startCost = new double[0];
    public int[] seedTri = new int[0];
    public double[] seedCost = new double[0];
    public double[] seedX = new double[0];
    public double[] seedY = new double[0];
    public int dstPad;

    /** Per edge, or null: no penalty. */
    public double[] penalty;

    /** Per edge, or null: no corridor. */
    public boolean[] corridor;

    public boolean relaxed;
    public double pres;
    public boolean useHist;
    public double crossPen;
    public boolean hardCap;

    /**
     * What a wire wider than a base trace pays, once, for a gate that takes a base trace and not
     * it (0: nothing). No rip-up ever makes such a gate fit, so it is no matter of congestion: it
     * is charged whether congestion is priced or not, on top of the congestion price.
     */
    public double wideNarrow;

    public double weight = 1.0;

    /** The wire's net, and per vertex the net of the copper it is a corner of ({@code PlanarMap.vertexNets}); null: not asked. */
    public int net = -1;

    public int[] vertexNet;

    /**
     * By the mix of a gate ({@code PlanarMap.edgeMix}), how much of {@code weight} the wire puts on
     * it; null: all of it on every gate.
     */
    public double[] share;

    public int[] ownPtr = {0};
    public int[] ownEdge = new int[0];

    /** Per pad of the net it may go through: the cheapest arrival, and the node (filled). */
    public double[] ownCost = new double[0];

    public int[] ownNode = new int[0];
    public double tx;
    public double ty;
    public double rad;
    public double hw = 1.0;

    /** The coarse map of how far the net's copper is ({@code farNx} by {@code farNy}, [i*ny+j]). */
    public double[] far = {Double.POSITIVE_INFINITY};

    public int farNx = 1;
    public int farNy = 1;
    public double fx0;
    public double fy0;
    public double fcell = 1.0;
    public double bound = Double.POSITIVE_INFINITY;
  }

  /**
   * What it costs at least from x y to the goal at tx ty (radius {@code rad}): the straight line,
   * of which only the way to the nearest wire of the wire's own net has to be new. {@code far} is a
   * coarse map of that distance (cells of side {@code fcell} from fx0 fy0; one cell holding
   * infinity if the net has no wire here). Beside its own net a wire costs {@link #RIDE} of its
   * length, and the search has to know: an estimate that took every length in full would turn it
   * away from the detour that leads to its own trace.
   */
  public static double estimate(
      double x, double y, double tx, double ty, double rad, double hw, double[] far, int nx, int ny,
      double fx0, double fy0, double fcell) {
    double d = Geo.hypot(x - tx, y - ty) - rad;
    if (d <= 0.0) {
      return 0.0;
    }
    int i = Math.min(Math.max((int) ((x - fx0) / fcell), 0), nx - 1);
    int j = Math.min(Math.max((int) ((y - fy0) / fcell), 0), ny - 1);
    double fij = far[i * ny + j];
    if (fij < d) {
      d = RIDE * d + (1.0 - RIDE) * fij;
    }
    return d * hw;
  }

  /**
   * Starts a wire on edge e (node0: its first node) at each of the places first..last, at cost c:
   * from a pad, from a seed, or going on through a pad of its net. {@code over}: by how much the
   * edge is then over-full, which a place beside a wire of the net is not charged.
   */
  private static void enter(
      Workspace w, int node0, int first, int last, double c, double over, int e, int root, int how,
      double pres, boolean hardCap, boolean useHist, double[] hist, long[] ride, double h) {
    double apart = c;
    if (over > 1e-9) {
      apart = hardCap ? Double.POSITIVE_INFINITY : apart + pres * (over > 1.0 ? over : 1.0);
    }
    if (useHist) {
      apart += hist[e];
    }
    double[] g = w.g;
    for (int p = first; p <= last; p++) {
      int node = node0 + p;
      double cost = ((ride[e] >> p) & 1) != 0 ? c : apart;
      if (cost >= g[node]) {
        continue;
      }
      if (g[node] == Double.POSITIVE_INFINITY) {
        w.touched[w.nTouched++] = node;
      }
      g[node] = cost;
      w.parent[node] = root;
      w.parentTr[node] = (byte) how;
      w.push(cost + h, cost, node);
    }
  }

  /**
   * The one search (design section 8). Cheapest way to {@code q.dstPad}.
   *
   * <p>It starts from the pad edges {@code starts} (each at its {@code startCost}) and from seeds: a
   * point in the middle cell of triangle {@code seedTri[i]} at {@code seedCost[i]} (a via from
   * another layer; the middle cell is the part of a triangle no wire has cut off). {@code parent} of
   * a seed's first node is -2 - i.
   *
   * <p>Sets {@code w.goal} (the goal node, or -1 if none), {@code w.cost} and {@code w.nTouched}.
   * {@code g}/{@code parent} are left filled for the caller to read paths, which must then reset the
   * first {@code nTouched} entries ({@link Workspace#reset}). {@code w.best} and {@code w.bestNode}
   * are filled, per triangle, with the cheapest cost at which its middle cell was reached and the
   * node where (the caller sets them to infinity and -1 first): every triangle a via could usefully
   * go in has been reached by the time the goal is. The search gives up on anything that cannot cost
   * less than {@code bound}.
   *
   * <p>{@code w.ride[e]} has bit p set where place p on edge e is beside a wire of the net being
   * routed. A wire there is the same trace as its neighbour: it puts no load on the gate, and from
   * one such place to the next it adds next to no length.
   *
   * <p>{@code w.own[e]} is 1 + k on the edges of pad k of the net being routed, other than those the
   * wire starts and ends on (11). Such a pad is the net's copper: the wire may run into it and go on
   * from any of its edges ({@code ownEdge[ownPtr[k]:ownPtr[k + 1]]}), as a new piece. {@code
   * ownCost} and {@code ownNode} are filled, per pad, with the cheapest arrival.
   */
  public static void astar(PlanarMap m, TopoState s, Query q, Workspace w) {
    final int[] triE = m.triE;
    final int[] triV = m.triV;
    final int[] edgeV = m.edgeV;
    final int[] edgeT = m.edgeT;
    final int[] tr = m.tr;
    final double[] tlen = m.trLen;
    final int[] tn = m.trN;
    final int[] kind = m.edgeKind;
    final int[] owner = m.edgeOwner;
    final double[] mid = m.edgeMid;
    final int[] count = s.count;
    final int[] corner = s.corner;
    final double[] load = s.load;
    final double[] cap = s.cap;
    final double[] hist = s.hist;
    final double[] penalty = q.penalty;
    final boolean usePenalty = penalty != null;
    final boolean[] corridor = q.corridor;
    final boolean useCorridor = corridor != null;
    final boolean relaxed = q.relaxed;
    final double pres = q.pres;
    final boolean useHist = q.useHist;
    final double crossPen = q.crossPen;
    final boolean hardCap = q.hardCap;
    final double wideNarrow = q.wideNarrow;
    final double weight = q.weight;
    final double[] share = q.share;
    final int net = q.net;
    // (the layer rule: a trace of another net on a plane's only layer counts dearer)
    final double dear = m.dear != 1.0 && !m.dearFree.contains(net) ? m.dear : 1.0;
    // (a direction per layer: a step pays for its move across the layer's direction)
    final int dirAxis = m.dirAxis;
    final double dirK = dirAxis >= 0 ? m.dirK : 0.0;
    final int[] vertexNet = net >= 0 ? q.vertexNet : null;
    final int[] mix = m.edgeMix;
    final long[] ride = w.ride;
    final int[] own = w.own;
    final int[] ownPtr = q.ownPtr;
    final int[] ownEdge = q.ownEdge;
    final double[] ownCost = q.ownCost;
    final int[] ownNode = q.ownNode;
    final double tx = q.tx;
    final double ty = q.ty;
    final double rad = q.rad;
    final double hw = q.hw;
    final double[] far = q.far;
    final int fnx = q.farNx;
    final int fny = q.farNy;
    final double fx0 = q.fx0;
    final double fy0 = q.fy0;
    final double fcell = q.fcell;
    final double bound = q.bound;
    final int dstPad = q.dstPad;
    final double[] g = w.g;
    final int[] parent = w.parent;
    final byte[] parentTr = w.parentTr;
    final int[] touched = w.touched;
    final double[] best = w.best;
    final int[] bestNode = w.bestNode;
    w.nTouched = 0;
    w.size = 0;
    w.goal = -1;
    w.cost = 0.0;
    int nStarts = q.starts.length;
    int nSeeds = q.seedTri.length;
    for (int si = 0; si < nStarts + nSeeds * 3; si++) {
      int e;
      int n;
      int first;
      int last;
      int root;
      int node0;
      double c;
      double over;
      if (si < nStarts) {
        e = q.starts[si];
        n = count[e];
        first = 0;
        last = n;
        root = -1;
        c = q.startCost[si];
        node0 = (2 * e) * SLOTS;
        over = n > 0 ? load[e] + (share == null ? weight : weight * share[mix[e]]) - cap[e] : 0.0; // one wire always fits its own pad edge
      } else {
        int sj = (si - nStarts) / 3;
        int t = q.seedTri[sj];
        e = triE[3 * t + (si - nStarts) % 3];
        n = count[e];
        int side = edgeT[2 * e] == t ? 1 : 0;
        if (si - nStarts == 3 * sj && q.seedCost[sj] < best[t]) {
          best[t] = q.seedCost[sj];
          bestNode[t] = -2 - sj;
        }
        if (kind[e] != 0 || edgeT[2 * e + side] < 0) {
          continue;
        }
        int u = edgeV[2 * e];
        int ku = triV[3 * t] == u ? 0 : (triV[3 * t + 1] == u ? 1 : 2);
        first = last = corner[3 * t + ku]; // the middle of the gate, seen from inside the triangle
        root = -2 - sj;
        c = q.seedCost[sj] + Geo.hypot(mid[2 * e] - q.seedX[sj], mid[2 * e + 1] - q.seedY[sj]);
        node0 = (2 * e + side) * SLOTS;
        over = load[e] + (share == null ? weight : weight * share[mix[e]]) - cap[e];
      }
      if (n >= SLOTS - 1 || (useCorridor && !corridor[e])) {
        continue;
      }
      if (usePenalty) {
        c += penalty[e];
      }
      double h = estimate(mid[2 * e], mid[2 * e + 1], tx, ty, rad, hw, far, fnx, fny, fx0, fy0, fcell);
      enter(w, node0, first, last, c, over, e, root, 0, pres, hardCap, useHist, hist, ride, h);
    }

    while (w.size > 0) {
      if (w.heapF[0] >= bound) {
        break; // nothing left that could beat what the caller already has
      }
      double gn = w.heapG[0];
      int node = w.heapN[0];
      w.pop();
      if (gn > g[node]) {
        continue;
      }
      int he = node / SLOTS;
      int p = node - he * SLOTS;
      int e = he >> 1;
      if ((he & 1) == 1 && kind[e] == 2) {
        if (owner[e] == dstPad) {
          w.goal = node;
          w.cost = gn;
          return;
        }
        // A pad of its net on the way: it goes on from any edge of the pad. Across the pad it is
        // the pad's copper, like a wire it runs beside. (The estimate of what is left knows the
        // net's wires, not its pads: it can be too high by the width of a pad, and the route found
        // too dear by as much. Knowing the pads would blunt it over the whole board for a net with
        // many.)
        int k = own[e] - 1;
        if (gn < ownCost[k]) {
          ownCost[k] = gn;
          ownNode[k] = node;
        }
        for (int qi = ownPtr[k]; qi < ownPtr[k + 1]; qi++) {
          int b = ownEdge[qi];
          int nb = count[b];
          if (nb >= SLOTS - 1 || (useCorridor && !corridor[b])) {
            continue;
          }
          double c = gn + RIDE * Geo.hypot(mid[2 * b] - mid[2 * e], mid[2 * b + 1] - mid[2 * e + 1]);
          if (usePenalty) {
            c += penalty[b];
          }
          double h = estimate(mid[2 * b], mid[2 * b + 1], tx, ty, rad, hw, far, fnx, fny, fx0, fy0, fcell);
          enter(w, (2 * b) * SLOTS, 0, nb, c, nb > 0 ? load[b] + (share == null ? weight : weight * share[mix[b]]) - cap[b] : 0.0, b, node, THROUGH,
              pres, hardCap, useHist, hist, ride, h);
        }
        continue;
      }
      int ne = count[e];
      boolean here = ((ride[e] >> p) & 1) == 1;
      int ntr = tn[he];
      if (ntr > 0) {
        int o = (2 * he) * PlanarMap.TR;
        int t = tr[o + 2];
        int r = tr[o + 4] != 0 ? p : ne - p;
        if (r == corner[3 * t + tr[o + 3]] && gn < best[t]) {
          best[t] = gn;
          bestNode[t] = node;
        }
      }
      for (int j = 0; j < ntr; j++) {
        int o = (2 * he + j) * PlanarMap.TR;
        int b = tr[o];
        if (kind[b] == 2 && owner[b] != dstPad && own[b] == 0) {
          continue;
        }
        if (useCorridor && !corridor[b]) {
          continue;
        }
        int nb = count[b];
        if (nb >= SLOTS - 1) {
          continue;
        }
        int r = tr[o + 4] != 0 ? p : ne - p;
        int lim = corner[3 * tr[o + 2] + tr[o + 3]];
        double c = gn;
        if (r > lim) {
          if (!relaxed) {
            continue;
          }
          c += crossPen * (r - lim);
          r = lim;
        }
        int nxt = tr[o + 1];
        int pb = tr[o + 5] != 0 ? r : nb - r;
        double step = tlen[2 * he + j];
        if (dirK > 0.0) {
          step += dirK * Math.abs(mid[2 * b + 1 - dirAxis] - mid[2 * e + 1 - dirAxis]);
        }
        if (((ride[b] >> pb) & 1) != 0) {
          c += dear * step * (here ? RIDE : 1.0);
        } else {
          c += dear * step;
          double over = load[b] + (share == null ? weight : weight * share[mix[b]]) - cap[b];
          if (over > 1e-9
              && (nb > 0 || nxt >= 0)
              // (alone between two pads of its net it keeps no clearance, and needs no room)
              && !(vertexNet != null
                  && nb == 0
                  && kind[b] == 0
                  && vertexNet[edgeV[2 * b]] == net
                  && vertexNet[edgeV[2 * b + 1]] == net)) {
            if (hardCap) {
              continue;
            }
            c += pres * (over > 1.0 ? over : 1.0);
            if (wideNarrow > 0.0) {
              double mine = share == null ? weight : weight * share[mix[b]];
              if (mine > 1.0 + 1e-9 && cap[b] >= 1.0 - 1e-9 && mine - cap[b] > 1e-9) {
                c += wideNarrow;
              }
            }
          }
          if (useHist) {
            c += hist[b];
          }
        }
        if (usePenalty) {
          c += penalty[b];
        }
        int nn = (nxt >= 0 ? nxt : 2 * b + 1) * SLOTS + pb;
        if (c < g[nn]) {
          if (g[nn] == Double.POSITIVE_INFINITY) {
            touched[w.nTouched++] = nn;
          }
          g[nn] = c;
          parent[nn] = node;
          parentTr[nn] = (byte) j;
          w.push(c + estimate(mid[2 * b], mid[2 * b + 1], tx, ty, rad, hw, far, fnx, fny, fx0, fy0, fcell), c, nn);
        }
      }
    }
    w.goal = -1;
    w.cost = 0.0;
  }

  /**
   * The nodes from {@code node} back to where its search started, into {@code out}; returns how
   * many (the parent, below zero, of the last is {@code parent[out[n - 1]]} unless out was full).
   */
  public static int walkBack(int[] parent, int node, int[] out) {
    int n = 0;
    while (true) {
      out[n] = node;
      n++;
      int prev = parent[node];
      if (prev < 0 || n == out.length) {
        return n;
      }
      node = prev;
    }
  }

  // ---- locating points (plan/path.py uses these) ----

  /** T1 experiment: a via keeps room for at least this many wires from each corner (0: none). */
  static final int T1_VIA_ROOM = Integer.getInteger("we.t1.viaRoom", 0);

  /**
   * Whether the point x y really lies in the middle cell of triangle t: {@code least} clear of the
   * triangle's edges, and far enough from each corner for the via's keep-off and the wires that cut
   * that corner.
   */
  public static boolean roomy(
      int[] triV, double[] vx, double[] vy, int[] corner, double pitch, double keep, double least,
      int t, double x, double y) {
    for (int k = 0; k < 3; k++) {
      int a = triV[3 * t + k];
      int b = triV[3 * t + (k + 1) % 3];
      if (Geo.hypot(vx[a] - x, vy[a] - y) - keep < (Math.max(corner[3 * t + k], T1_VIA_ROOM) - 1) * pitch) {
        return false;
      }
      double ex = vx[b] - vx[a];
      double ey = vy[b] - vy[a];
      if ((ex * (y - vy[a]) - ey * (x - vx[a])) / Math.max(Geo.hypot(ex, ey), 1e-12) < least) {
        return false;
      }
    }
    return true;
  }

  /**
   * {@link #roomy} with the lengths of the triangle's sides given (l0 from its first corner to its
   * second, l1 from the second to the third, l2 from the third to the first), for a caller that
   * asks it of several points of one triangle: the same answer, without the three roots a point.
   */
  static boolean roomy(
      int[] triV, double[] vx, double[] vy, int[] corner, double pitch, double keep, double least,
      int t, double x, double y, double l0, double l1, double l2) {
    for (int k = 0; k < 3; k++) {
      int a = triV[3 * t + k];
      int b = triV[3 * t + (k + 1) % 3];
      if (Geo.hypot(vx[a] - x, vy[a] - y) - keep < (Math.max(corner[3 * t + k], T1_VIA_ROOM) - 1) * pitch) {
        return false;
      }
      double ex = vx[b] - vx[a];
      double ey = vy[b] - vy[a];
      if ((ex * (y - vy[a]) - ey * (x - vx[a])) / Math.max(k == 0 ? l0 : k == 1 ? l1 : l2, 1e-12) < least) {
        return false;
      }
    }
    return true;
  }

  /** {@link #roomy} for each point in its triangle. */
  public static boolean[] rooms(
      int[] triV, double[] vx, double[] vy, int[] corner, double pitch, double keep, double least,
      int[] tris, double[] px, double[] py) {
    boolean[] out = new boolean[tris.length];
    for (int i = 0; i < tris.length; i++) {
      out[i] = roomy(triV, vx, vy, corner, pitch, keep, least, tris[i], px[i], py[i]);
    }
    return out;
  }

  /** What {@link #viaPoints} keeps: per point x, y, cost, triangle. */
  public record ViaPoints(double[] x, double[] y, double[] cost, int[] tri) {}

  /**
   * Where a search may change layer (12.3). {@code best[t]} is the cost at which it reached the
   * middle of triangle t. Five points are tried in each triangle reached: the incentre, the
   * centroid, and one towards each corner. A point is kept if a via may be there ({@code legal}, a
   * grid of nx by ny cells from x0 y0, [i*ny+j]), it has room ({@link #roomy}), it is more than
   * {@code apart} from the vias there are (tx ty, in order of x; {@code less}, where given, is by
   * how much each of them may be nearer than that, being smaller than the largest), and its cost, {@code best[t] +
   * extra}, plus what the way on to gx gy costs at least ({@code onward} of the straight line: all
   * of it, or {@link #RIDE} of it for a wire whose net has copper it may run beside) stays under
   * {@code bound}.
   */
  public static ViaPoints viaPoints(
      double[] best, int nTri, double extra, double bound, double gx, double gy, double onward,
      int[] triV, double[] vx, double[] vy, int[] corner, double pitch, double keep, double least,
      boolean[] legal, int nx, int ny, double x0, double y0, double cell, double[] tx, double[] ty,
      double apart) {
    return viaPoints(
        best, nTri, extra, bound, gx, gy, onward, triV, vx, vy, corner, pitch, keep, least, legal, nx, ny, x0,
        y0, cell, tx, ty, null, apart);
  }

  public static ViaPoints viaPoints(
      double[] best, int nTri, double extra, double bound, double gx, double gy, double onward,
      int[] triV, double[] vx, double[] vy, int[] corner, double pitch, double keep, double least,
      boolean[] legal, int nx, int ny, double x0, double y0, double cell, double[] tx, double[] ty,
      double[] less, double apart) {
    int n = 0;
    for (int t = 0; t < nTri; t++) {
      if (best[t] + extra < bound) {
        n += 5;
      }
    }
    double[] px = new double[n];
    double[] py = new double[n];
    double[] cost = new double[n];
    int[] tri = new int[n];
    // Where the vias near a point begin in tx: by halving for a few vias (or all in one column),
    // else from a table of where each step of x begins. (Measured 2026-12-06: the halving, a miss
    // of the cache at every step for each of the points, was 4.5 % of km11g-big.)
    boolean plain = tx.length < 16 || !(tx[tx.length - 1] - tx[0] > 1e-6 * tx.length);
    int[] first = null;
    double perX = 0.0;
    n = 0;
    for (int t = 0; t < nTri; t++) {
      double c = best[t] + extra;
      if (!(c < bound)) {
        continue;
      }
      int a = triV[3 * t];
      int b = triV[3 * t + 1];
      int d = triV[3 * t + 2];
      // the side opposite each corner
      double sa = Math.sqrt((vx[b] - vx[d]) * (vx[b] - vx[d]) + (vy[b] - vy[d]) * (vy[b] - vy[d]));
      double sb = Math.sqrt((vx[d] - vx[a]) * (vx[d] - vx[a]) + (vy[d] - vy[a]) * (vy[d] - vy[a]));
      double sd = Math.sqrt((vx[a] - vx[b]) * (vx[a] - vx[b]) + (vy[a] - vy[b]) * (vy[a] - vy[b]));
      double ix = (vx[a] * sa + vx[b] * sb + vx[d] * sd) / (sa + sb + sd);
      double iy = (vy[a] * sa + vy[b] * sb + vy[d] * sd) / (sa + sb + sd);
      for (int k = 0; k < 5; k++) {
        double x;
        double y;
        if (k == 0) {
          x = ix;
          y = iy;
        } else if (k == 1) {
          x = (vx[a] + vx[b] + vx[d]) / 3.0;
          y = (vy[a] + vy[b] + vy[d]) / 3.0;
        } else {
          x = (vx[triV[3 * t + k - 2]] + ix) / 2.0;
          y = (vy[triV[3 * t + k - 2]] + iy) / 2.0;
        }
        int i = (int) ((x - x0) / cell);
        int j = (int) ((y - y0) / cell);
        i = Math.min(Math.max(i, 0), nx - 1);
        j = Math.min(Math.max(j, 0), ny - 1);
        if (!legal[i * ny + j] || !(c + onward * Geo.hypot(x - gx, y - gy) < bound)) {
          continue;
        }
        // (sd, sa, sb are the sides in roomy's order, to the bit: the same squares under the root)
        if (!roomy(triV, vx, vy, corner, pitch, keep, least, t, x, y, sd, sa, sb)) {
          continue;
        }
        boolean free = true;
        int q0;
        if (plain) {
          q0 = searchSorted(tx, x - apart);
        } else {
          if (first == null) { // (made at the first point that gets this far)
            first = firsts(tx);
            perX = first.length / (tx[tx.length - 1] - tx[0]);
          }
          q0 = searchSorted(tx, first, perX, x - apart);
        }
        for (int qi = q0; qi < tx.length; qi++) {
          if (tx[qi] > x + apart) {
            break;
          }
          if (Geo.hypot(tx[qi] - x, ty[qi] - y) <= (less == null ? apart : apart - less[qi])) {
            free = false;
            break;
          }
        }
        if (free) {
          px[n] = x;
          py[n] = y;
          cost[n] = c;
          tri[n] = t;
          n++;
        }
      }
    }
    return new ViaPoints(
        Arrays.copyOf(px, n), Arrays.copyOf(py, n), Arrays.copyOf(cost, n), Arrays.copyOf(tri, n));
  }

  /**
   * For {@link #searchSorted(double[], int[], double, double)}: the range of the sorted {@code a}
   * in as many equal steps as it has values, and for each step the first index whose value is not
   * below the step's start.
   */
  static int[] firsts(double[] a) {
    int n = a.length;
    int[] first = new int[n];
    double step = (a[n - 1] - a[0]) / n;
    int i = 0;
    for (int b = 0; b < n; b++) {
      double from = a[0] + b * step;
      while (i < n && a[i] < from) {
        i++;
      }
      first[b] = i;
    }
    return first;
  }

  /**
   * {@link #searchSorted(double[], double)} of a sorted array of some length, to the same answer:
   * it starts at the step before the one v falls in ({@link #firsts}; {@code perX}: steps per unit)
   * and walks to the first index whose value is not below v. The walk both ways makes the answer
   * right wherever it starts; the table makes the walk a step or two.
   */
  static int searchSorted(double[] a, int[] first, double perX, double v) {
    int n = a.length;
    double f = (v - a[0]) * perX;
    int b = f >= first.length ? first.length - 1 : f > 1.0 ? (int) f - 1 : 0; // (a NaN gives 0, as the halving does)
    int i = first[b];
    while (i > 0 && a[i - 1] >= v) {
      i--;
    }
    while (i < n && a[i] < v) {
      i++;
    }
    return i;
  }

  /** {@code np.searchsorted(a, v)} (side left): the first index whose value is not below v. */
  public static int searchSorted(double[] a, double v) {
    int lo = 0;
    int hi = a.length;
    while (lo < hi) {
      int m = (lo + hi) >>> 1;
      if (a[m] < v) {
        lo = m + 1;
      } else {
        hi = m;
      }
    }
    return lo;
  }
}
