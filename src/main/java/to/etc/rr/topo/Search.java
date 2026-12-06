package to.etc.rr.topo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import to.etc.rr.geom.Edt;
import to.etc.rr.geom.Geo;

/**
 * The slot-aware topological search (topo/search.py, design section 8): one A*, in {@link Kernel}.
 *
 * <p>This class prepares its arguments and reads its answer. A search runs on one layer. It may
 * start from a pad or from seeds, points a via could come through from another layer, and it
 * reports what it reached besides the goal, so that a route across layers is a chain of these
 * searches ({@code plan/path.py}).
 */
public final class Search {
  /**
   * T21 ({@code -Dwe.wideNarrow=K}, 0 off): a wire wider than a base trace pays K times the most an
   * over-full gate is ever charged ({@link CostParams#presCap}) for each gate that takes a base trace
   * and not it ({@link Kernel.Query#wideNarrow}). 4 is more than two vias cost: such a gate leaves
   * the connection open whatever is ripped, so a way round on another layer is the better one.
   * (PCBWorld 0044: a 0.5 mm trace laid through seven such gates by the first search, which prices
   * no room, and never moved off them: the negotiation stalls before its price reaches a detour's.)
   */
  static final double WIDE_NARROW = Double.parseDouble(System.getProperty("we.wideNarrow", "0"));

  private Search() {}

  /** Node id is half_edge * 16 + slot; a gate with 15 wires is full. */
  public static final int SLOT_CAP = 15;

  /** Along the board's longer side: the coarse map of how far a net's copper is. */
  public static final int FAR_CELLS = 64;

  private static final CostParams DEFAULT = new CostParams();

  /** A route the search found. */
  public static final class Route {
    public List<Step> steps;
    public double cost;

    /** Midpoint-to-midpoint estimate. */
    public double length;

    /** Relaxed mode: wires it would cross. (in order of id) */
    public Set<Integer> blocking = new TreeSet<>();

    /** Set by the planner. */
    public int layer;

    /** The seed it starts from; -1 = it starts on a pad. */
    public int seed = -1;

    /** The pieces before this one: it came through pads of its net (11). */
    public List<Route> lead = new ArrayList<>();

    /** The pad its last step ends on (-1: it ends in a triangle). */
    public int pad = -1;

    public Route(List<Step> steps, double cost, double length) {
      this.steps = steps;
      this.cost = cost;
      this.length = length;
    }

    public int[] gates() {
      int[] out = new int[steps.size()];
      for (int i = 0; i < out.length; i++) {
        out[i] = steps.get(i).edge();
      }
      return out;
    }
  }

  /** Seeds: points in the middle cells of {@code tris}, each at its cost so far. */
  public record Seeds(int[] tris, double[] costs, double[] xs, double[] ys) {}

  /** What a pad of the net was reached at. */
  public record PadReach(double cost, int node) {}

  /**
   * A route (or null) and, if asked for, what the search reached (or null). {@code none}: the goal
   * was not reached at all (the search could not start, or ran out), as against a way that was
   * found and could not be read as a route; a search of the same start with fewer moves allowed
   * (without {@code through}) then finds nothing either.
   */
  public record Found(Route route, Reach reach, boolean none) {}

  /**
   * What a search reached on the way to its goal: per triangle, the cost of getting to its middle
   * cell (the part no wire has cut off, where a via site would go; infinity = not reached), and how
   * to get there.
   */
  public static final class Reach {
    public final double[] best;
    private final int[] node;

    /** Pad of the wire's net that was reached -> (cost, node). */
    public final Map<Integer, PadReach> pads;

    private final PlanarMap pmap;
    private final TopoState state;
    private final boolean relaxed;
    private final int[] touched;
    private final int[] parent;
    private final byte[] parentTr;
    private int[] at;

    Reach(PlanarMap pmap, TopoState state, boolean relaxed, double[] best, int[] node, int[] touched,
        int[] parent, byte[] parentTr, Map<Integer, PadReach> pads) {
      this.best = best;
      this.node = node;
      this.pads = pads;
      this.pmap = pmap;
      this.state = state;
      this.relaxed = relaxed;
      this.touched = touched;
      this.parent = parent;
      this.parentTr = parentTr;
    }

    /** The node at which the middle of triangle t was reached (-1: not; -2 - i: seed i itself). */
    public int node(int t) {
      return node[t];
    }

    /**
     * The way to the middle of triangle {@code t} (its last step crosses into {@code t}), or null
     * if there is none that could be inserted.
     */
    public Route routeTo(int t) {
      return back(node[t], best[t]);
    }

    /** The way to a pad of the wire's net that the search reached. */
    public Route routeToPad(int pad) {
      PadReach r = pads.get(pad);
      return back(r.node(), r.cost());
    }

    private Route back(int n0, double cost) {
      if (n0 < 0) {
        return null;
      }
      if (X_CATCHUP) {
        pmap.catchUp(); // (the transitions are read below, and only a search brings them up to date)
      }
      if (at == null) { // where each node the search touched stands in its record
        int max = 0;
        for (int t : touched) {
          max = Math.max(max, t);
        }
        at = new int[max + 1];
        for (int i = 0; i < touched.length; i++) {
          at[touched[i]] = i;
        }
      }
      int[] where = at;
      return read(pmap, state, n0, new Parents() {
        @Override
        public int parent(int n) {
          return parent[where[n]];
        }

        @Override
        public int how(int n) {
          return parentTr[where[n]];
        }
      }, cost, relaxed);
    }
  }

  /** How the search led to a node: its parent, and which transition (or {@link Kernel#THROUGH}). */
  interface Parents {
    int parent(int node);

    int how(int node);
  }

  /** What a search is asked besides its pads (the Python's keyword arguments, with their defaults). */
  public static final class Options {
    public CostParams params;

    /**
     * "normal" - only crossing-free slots are explored; "relaxed" - crossings allowed at {@code
     * cross_penalty} each, reported in {@link Route#blocking} (the result cannot be inserted);
     * "corridor" - like normal, restricted to the edge set {@code corridor}.
     */
    public String mode = "normal";

    public Set<Integer> corridor;

    /** Adds a per-gate cost (candidate diversification). */
    public Map<Integer, Double> penalty;

    public boolean congestion = true;

    /** Forbids exceeding capacity instead of pricing it. */
    public boolean hardCap;

    /** The load the wire puts on a gate (1 for a base-width trace). */
    public double weight = 1.0;

    public Seeds seeds;

    /** Report what was reached ({@link Found#reach}). */
    public boolean reach;

    /** Where the goal is, for a search on a layer the pad itself is not on. */
    public double[] target;

    /** Nothing dearer than this is of interest. */
    public double bound = Double.POSITIVE_INFINITY;

    /** The wire's net (-1: none). */
    public int net = -1;

    /** It may also run into a pad of its net that is on its way and go on from there. */
    public boolean through;

    /** Pads it may start from besides the source: pad -> cost so far. */
    public Map<Integer, Double> starts;

    public Options params(CostParams p) {
      params = p;
      return this;
    }

    public Options mode(String m) {
      mode = m;
      return this;
    }

    public Options corridor(Set<Integer> c) {
      corridor = c;
      return this;
    }

    public Options penalty(Map<Integer, Double> p) {
      penalty = p;
      return this;
    }

    public Options congestion(boolean c) {
      congestion = c;
      return this;
    }

    public Options hardCap(boolean h) {
      hardCap = h;
      return this;
    }

    public Options weight(double w) {
      weight = w;
      return this;
    }

    public Options seeds(Seeds s) {
      seeds = s;
      return this;
    }

    public Options reach(boolean r) {
      reach = r;
      return this;
    }

    public Options target(double[] t) {
      target = t;
      return this;
    }

    public Options bound(double b) {
      bound = b;
      return this;
    }

    public Options net(int n) {
      net = n;
      return this;
    }

    public Options through(boolean t) {
      through = t;
      return this;
    }

    public Options starts(Map<Integer, Double> s) {
      starts = s;
      return this;
    }
  }

  public static Options options() {
    return new Options();
  }

  // ---- the coarse distance map (search.py ``_far``, ``_own``) ----

  /** The coarse map of how far a net's copper is: (map, x0, y0, cell), nx by ny cells. */
  public record Far(double[] map, int nx, int ny, double x0, double y0, double cell) {}

  private static final Far NOWHERE = new Far(new double[] {Double.POSITIVE_INFINITY}, 1, 1, 0.0, 0.0, 1.0);

  private record Extent(double x0, double y0, double cell, int nx, int ny) {}

  /**
   * A coarse map of the board: how far each cell is, at the least, from the middle of the nearest
   * of {@code edges} ({@link Kernel#estimate}).
   */
  static Far far(PlanarMap pmap, int[] edges) {
    Extent extent = (Extent) pmap.attached.get("_extent");
    if (extent == null) {
      double x0 = Double.POSITIVE_INFINITY;
      double x1 = Double.NEGATIVE_INFINITY;
      double y0 = Double.POSITIVE_INFINITY;
      double y1 = Double.NEGATIVE_INFINITY;
      for (int v = 0; v < pmap.numVertices; v++) {
        if (pmap.vx[v] < 0.5 * Sites.FAR) { // not the parked slots of via sites
          x0 = Math.min(x0, pmap.vx[v]);
          x1 = Math.max(x1, pmap.vx[v]);
          y0 = Math.min(y0, pmap.vy[v]);
          y1 = Math.max(y1, pmap.vy[v]);
        }
      }
      double cell = Math.max(Math.max(x1 - x0, y1 - y0), 1e-6) / FAR_CELLS;
      extent = new Extent(x0, y0, cell, (int) ((x1 - x0) / cell) + 1, (int) ((y1 - y0) / cell) + 1);
      pmap.attached.put("_extent", extent);
    }
    double x0 = extent.x0();
    double y0 = extent.y0();
    double cell = extent.cell();
    int nx = extent.nx();
    int ny = extent.ny();
    boolean[] clear = new boolean[nx * ny];
    Arrays.fill(clear, true);
    for (int e : edges) {
      long i = (long) ((pmap.edgeMid[2 * e] - x0) / cell);
      long j = (long) ((pmap.edgeMid[2 * e + 1] - y0) / cell);
      i = Math.min(Math.max(i, 0), nx - 1);
      j = Math.min(Math.max(j, 0), ny - 1);
      clear[(int) i * ny + (int) j] = false;
    }
    // Between two points in cells whose middles are d apart there is at least d less a cell's
    // diagonal.
    double[] d = Edt.transform(clear, nx, ny);
    double diag = Math.sqrt(2.0) * cell;
    for (int c = 0; c < d.length; c++) {
      d[c] = Math.max(d[c] * cell - diag, 0.0);
    }
    return new Far(d, nx, ny, x0, y0, cell);
  }

  /**
   * Being judged (review of 2026-12-06, T5; {@code -Dwe.x.catchUp=true}): a route read back from an
   * earlier search's reach first brings the map's transitions up to date.
   */
  static final boolean X_CATCHUP = Boolean.getBoolean("we.x.catchUp");

  private record OwnKey(int net, long epoch, int changes) {}

  private record Own(OwnKey key, int[] rideAt, long[] ridePlaces, List<Integer> pads, Far far) {}

  /** The pads of every net on the map, each list in order of pad: those of the board, and the via sites as they are at {@code changes}. */
  private record NetPads(int changes, Map<Integer, List<Integer>> byNet) {}

  /**
   * What a search for a wire of {@code net} reads about its net: the places beside the net's wires
   * (gates, and the places on each), the net's pads on this layer (if the wire may go {@code
   * through} them) and how far its wires are from everywhere. Kept while neither the wires nor the
   * map change: a connection is searched several times over before anything moves. (As in the
   * Python, the key does not name the state: two states on one map at one epoch share it.)
   */
  private static Own own(PlanarMap pmap, TopoState state, int net, boolean through) {
    // (through or not, the places and the distances are the same: one entry serves both, and a
    // connection's searches go from the one to the other)
    OwnKey key = new OwnKey(net, state.epoch, pmap.changes);
    Own kept = (Own) pmap.attached.get("_own");
    if (kept == null || !kept.key().equals(key)) {
      Map<Integer, Long> riding = state.beside(net);
      int[] at = new int[riding.size()];
      long[] places = new long[riding.size()];
      int i = 0;
      for (var e : riding.entrySet()) {
        at[i] = e.getKey();
        places[i] = e.getValue();
        i++;
      }
      kept = new Own(key, at, places, netPads(pmap, net), riding.isEmpty() ? NOWHERE : far(pmap, at));
      pmap.attached.put("_own", kept);
    }
    return through ? kept : new Own(kept.key(), kept.rideAt(), kept.ridePlaces(), List.of(), kept.far());
  }

  /**
   * The pads of {@code net} on this layer, in order of pad. The board's pads never change on a map
   * and are sorted by net once; the via sites change with the map and are few: only they are
   * gathered again when it has changed (measured 2026-12-06: sorting all pads again after every
   * change of a via was 1.6 % of km11g-big).
   */
  private static List<Integer> netPads(PlanarMap pmap, int net) {
    NetPads sites = (NetPads) pmap.attached.get("_net_pads");
    if (sites == null || sites.changes() != pmap.changes) {
      Map<Integer, List<Integer>> m = new HashMap<>();
      for (int p : new TreeSet<>(pmap.sites.keySet())) {
        m.computeIfAbsent(pmap.padNet.getOrDefault(p, -1), k -> new ArrayList<>()).add(p);
      }
      sites = new NetPads(pmap.changes, m);
      pmap.attached.put("_net_pads", sites);
    }
    NetPads board = (NetPads) pmap.attached.get("_board_pads");
    if (board == null) {
      Map<Integer, List<Integer>> m = new HashMap<>();
      for (int p : new TreeSet<>(pmap.padEdges.keySet())) {
        if (!pmap.sites.containsKey(p)) {
          m.computeIfAbsent(pmap.padNet.getOrDefault(p, -1), k -> new ArrayList<>()).add(p);
        }
      }
      board = new NetPads(0, m);
      pmap.attached.put("_board_pads", board);
    }
    List<Integer> a = board.byNet().getOrDefault(net, List.of());
    List<Integer> b = sites.byNet().getOrDefault(net, List.of());
    if (b.isEmpty()) {
      return a;
    }
    if (a.isEmpty()) {
      return b;
    }
    List<Integer> out = new ArrayList<>(a.size() + b.size());
    int i = 0;
    int j = 0;
    while (i < a.size() || j < b.size()) {
      if (j >= b.size() || (i < a.size() && a.get(i) < b.get(j))) {
        out.add(a.get(i++));
      } else {
        out.add(b.get(j++));
      }
    }
    return out;
  }

  private static final Own NO_OWN = new Own(null, new int[0], new long[0], List.of(), NOWHERE);

  // ---- the search ----

  /** Cheapest planar path from {@code srcPad} to {@code dstPad} on this layer, or null. */
  public static Route route(PlanarMap pmap, TopoState state, Integer srcPad, int dstPad) {
    return search(pmap, state, srcPad, dstPad, new Options()).route();
  }

  public static Route route(PlanarMap pmap, TopoState state, Integer srcPad, int dstPad, CostParams params) {
    return search(pmap, state, srcPad, dstPad, new Options().params(params)).route();
  }

  public static Route route(PlanarMap pmap, TopoState state, Integer srcPad, int dstPad, Options o) {
    return search(pmap, state, srcPad, dstPad, o).route();
  }

  /**
   * Cheapest planar path to {@code dstPad} on this layer (the Python's {@code route}): the route
   * (null if none) and, with {@code o.reach}, what was reached.
   *
   * <p>It starts from {@code srcPad} (null: none), from the pads {@code o.starts} (pad -> cost so
   * far) and from {@code o.seeds}: points in the middle cells of those triangles, each at its cost
   * so far.
   *
   * <p>{@code penalty} adds a per-gate cost (candidate diversification). {@code hardCap} forbids
   * exceeding capacity instead of pricing it. {@code weight} is the load the wire puts on a gate (1
   * for a base-width trace). {@code net}: the wire's net; beside a wire of the same net it is the
   * same trace and costs no room and next to no length (11). {@code through}: it may also run into a
   * pad of its net that is on its way and go on from there; the route then has a {@code lead}, the
   * pieces before the last.
   *
   * <p>With {@code reach}, the result also says what was reached. {@code target}: where the goal
   * is, for a search on a layer the pad itself is not on (it then cannot end there, only say what it
   * reached). {@code bound}: nothing dearer than this is of interest.
   */
  public static Found search(PlanarMap pmap, TopoState state, Integer srcPad, int dstPad, Options o) {
    if (!o.mode.equals("normal") && !o.mode.equals("relaxed") && !o.mode.equals("corridor")) {
      throw new IllegalArgumentException("unknown search mode '" + o.mode + "'");
    }
    if (o.mode.equals("corridor") && o.corridor == null) {
      throw new IllegalArgumentException("corridor mode needs a corridor");
    }
    CostParams params = o.params != null ? o.params : DEFAULT;
    boolean relaxed = o.mode.equals("relaxed");
    Map<Integer, Double> start = new LinkedHashMap<>();
    if (srcPad != null) {
      start.put(srcPad, 0.0);
    }
    if (o.starts != null) {
      start.putAll(o.starts);
    }
    int nFrom = 0;
    for (int pad : start.keySet()) {
      nFrom += pmap.padEdges.getOrDefault(pad, List.of()).size();
    }
    int[] fromEdges = new int[nFrom];
    double[] fromCosts = new double[nFrom];
    int fi = 0;
    for (var se : start.entrySet()) {
      for (int e : pmap.padEdges.getOrDefault(se.getKey(), List.of())) {
        fromEdges[fi] = e;
        fromCosts[fi] = se.getValue();
        fi++;
      }
    }
    Seeds seeds = o.seeds != null ? o.seeds : new Seeds(new int[0], new double[0], new double[0], new double[0]);
    boolean here = pmap.padEdges.containsKey(dstPad);
    if (!(here || (o.reach && o.target != null))
        || Objects.equals(srcPad, dstPad)
        || !(nFrom > 0 || seeds.tris().length > 0)) {
      return new Found(null, null, true);
    }
    Kernel.Query q = new Kernel.Query();
    if (o.penalty != null && !o.penalty.isEmpty()) {
      q.penalty = new double[pmap.numEdges];
      for (var e : o.penalty.entrySet()) {
        q.penalty[e.getKey()] = e.getValue();
      }
    }
    if (o.mode.equals("corridor")) {
      q.corridor = new boolean[pmap.numEdges];
      for (int e : o.corridor) {
        q.corridor[e] = true;
      }
    }
    double[] t = here ? pmap.padCentre.get(dstPad) : o.target;
    q.tx = t[0];
    q.ty = t[1];
    q.rad = here ? pmap.padRadius.get(dstPad) : 0.0;
    pmap.catchUp();
    Own own = o.net >= 0 ? own(pmap, state, o.net, o.through) : NO_OWN;
    List<Integer> pads = new ArrayList<>();
    for (int p : own.pads()) {
      if (p != dstPad && !start.containsKey(p)) {
        pads.add(p);
      }
    }
    int[] ownPtr = new int[pads.size() + 1];
    for (int k = 0; k < pads.size(); k++) {
      ownPtr[k + 1] = ownPtr[k] + pmap.padEdges.get(pads.get(k)).size();
    }
    int[] ownEdge = new int[ownPtr[pads.size()]];
    for (int k = 0, i = 0; k < pads.size(); k++) {
      for (int e : pmap.padEdges.get(pads.get(k))) {
        ownEdge[i++] = e;
      }
    }
    double[] ownCost = new double[pads.size()];
    Arrays.fill(ownCost, Double.POSITIVE_INFINITY);
    int[] ownNode = new int[pads.size()];
    Arrays.fill(ownNode, -1);

    q.starts = fromEdges;
    q.startCost = fromCosts;
    q.seedTri = seeds.tris();
    q.seedCost = seeds.costs();
    q.seedX = seeds.xs();
    q.seedY = seeds.ys();
    q.dstPad = dstPad;
    q.relaxed = relaxed;
    q.pres = o.congestion ? params.presFac : 0.0;
    q.useHist = o.congestion;
    q.crossPen = params.crossPenalty;
    q.hardCap = o.hardCap;
    q.wideNarrow = WIDE_NARROW * params.presCap();
    q.weight = o.weight;
    q.share = pmap.shares(o.net);
    q.net = o.net;
    q.vertexNet = o.net >= 0 ? pmap.vertexNets() : null;
    q.ownPtr = ownPtr;
    q.ownEdge = ownEdge;
    q.ownCost = ownCost;
    q.ownNode = ownNode;
    q.hw = params.hWeight;
    Far far = own.far();
    q.far = far.map();
    q.farNx = far.nx();
    q.farNy = far.ny();
    q.fx0 = far.x0();
    q.fy0 = far.y0();
    q.fcell = far.cell();
    q.bound = o.bound;

    Kernel.Workspace w = Kernel.get();
    w.ensure(pmap.edgeRoom(), pmap.numTriangles);
    Route found = null;
    Reach seen = null;
    boolean none = true;
    try {
      for (int i = 0; i < own.rideAt().length; i++) {
        w.ride[own.rideAt()[i]] = own.ridePlaces()[i];
      }
      for (int k = 0; k < pads.size(); k++) {
        for (int e : pmap.padEdges.get(pads.get(k))) {
          w.own[e] = k + 1;
        }
      }
      Arrays.fill(w.best, 0, pmap.numTriangles, Double.POSITIVE_INFINITY);
      Arrays.fill(w.bestNode, 0, pmap.numTriangles, -1);
      Kernel.astar(pmap, state, q, w);
      int goal = w.goal;
      if (goal >= 0) {
        none = false;
        int[] parent = w.parent;
        byte[] parentTr = w.parentTr;
        found = read(pmap, state, goal, new Parents() {
          @Override
          public int parent(int nd) {
            return parent[nd];
          }

          @Override
          public int how(int nd) {
            return parentTr[nd];
          }
        }, w.cost, relaxed);
      }
      if (o.reach) {
        int nt = w.nTouched;
        int[] idx = Arrays.copyOf(w.touched, nt);
        int[] par = new int[nt];
        byte[] ptr = new byte[nt];
        for (int i = 0; i < nt; i++) {
          par[i] = w.parent[idx[i]];
          ptr[i] = w.parentTr[idx[i]];
        }
        Map<Integer, PadReach> reached = new LinkedHashMap<>();
        for (int k = 0; k < pads.size(); k++) {
          if (ownNode[k] >= 0) {
            reached.put(pads.get(k), new PadReach(ownCost[k], ownNode[k]));
          }
        }
        seen = new Reach(pmap, state, relaxed, Arrays.copyOf(w.best, pmap.numTriangles),
            Arrays.copyOf(w.bestNode, pmap.numTriangles), idx, par, ptr, reached);
      }
    } finally {
      w.reset();
      for (int e : own.rideAt()) {
        w.ride[e] = 0;
      }
      for (int e : ownEdge) {
        w.own[e] = 0;
      }
    }
    return new Found(found, o.reach ? seen : null, none);
  }

  /**
   * The route that ends at {@code node}. {@code parents} gives its parent and how it led here
   * (which transition, or {@link Kernel#THROUGH}); a parent below zero ends the walk: -1 at a pad
   * edge, -2 - i at seed i. A route that came through pads of its net is returned as its last
   * piece, with the pieces before it as its {@code lead}.
   *
   * <p>null if a piece crosses a gate twice. Such a route runs along one side of a wire, round its
   * end and back along the other: it cannot be inserted (7.3), and what it says is that the wire is
   * in the way. No other route is looked for: the next cheapest go round by the same wire, further
   * out (8.4).
   */
  static Route read(PlanarMap pmap, TopoState state, int node, Parents parents, double cost, boolean relaxed) {
    double[] mids = pmap.edgeMid;
    List<Route> pieces = new ArrayList<>();
    List<Step> rev = new ArrayList<>();
    Set<Integer> blocking = new TreeSet<>();
    int prev;
    while (true) {
      prev = parents.parent(node);
      int j = parents.how(node);
      if (prev < 0 || j == Kernel.THROUGH) { // where this piece starts: on the edge of a pad
        rev.add(new Step((node >> 4) >> 1, -1, -1, node & 15));
        int n = rev.size();
        if (!relaxed) {
          Set<Integer> seen = new HashSet<>();
          for (Step s : rev) {
            if (!seen.add(s.edge())) {
              return null;
            }
          }
        }
        double length = 0.0;
        for (int i = 0; i + 1 < n; i++) {
          int a = rev.get(i).edge();
          int b = rev.get(i + 1).edge();
          length += Geo.hypot(mids[2 * b] - mids[2 * a], mids[2 * b + 1] - mids[2 * a + 1]);
        }
        List<Step> steps = new ArrayList<>(rev.reversed());
        Route piece = new Route(steps, 0.0, length);
        piece.pad = pmap.edgeOwner[rev.get(0).edge()];
        pieces.add(piece);
        rev = new ArrayList<>();
        if (prev < 0) {
          break;
        }
      } else {
        int he = prev >> 4;
        int o = (2 * he + j) * PlanarMap.TR;
        int t = pmap.tr[o + 2];
        int k = pmap.tr[o + 3];
        rev.add(new Step((node >> 4) >> 1, t, k, node & 15));
        if (relaxed) {
          int e = he >> 1;
          int p = prev & 15;
          var wires = state.gateOrder.get(e);
          int len = wires.size();
          boolean reversed = pmap.triV[3 * t + k] != pmap.edgeV[2 * e];
          if (reversed) {
            p = len - p;
          }
          int from = state.corner[3 * t + k];
          for (int i = from; i < Math.min(p, len); i++) {
            blocking.add(reversed ? wires.get(len - 1 - i) : wires.get(i));
          }
        }
      }
      node = prev;
    }
    Route last = pieces.get(0);
    last.cost = cost;
    last.blocking = blocking;
    last.seed = prev == -1 ? -1 : -2 - prev;
    List<Route> lead = new ArrayList<>();
    for (int i = pieces.size() - 1; i >= 1; i--) {
      lead.add(pieces.get(i));
    }
    last.lead = lead;
    return last;
  }
}
