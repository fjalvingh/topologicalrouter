package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier;
import to.etc.rr.Parallel;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;
import to.etc.rr.topo.Barrier;
import to.etc.rr.topo.CostParams;
import to.etc.rr.topo.Kernel;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Runs;
import to.etc.rr.topo.Runs.GatePath;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Route;
import to.etc.rr.topo.Site;
import to.etc.rr.topo.Sites;
import to.etc.rr.topo.Step;
import to.etc.rr.topo.TopoState;
import to.etc.rr.util.IntList;
import to.etc.rr.util.Num;

/**
 * Shared routing context: layers, connections, demand map, airwire index, barrier (Phase 0).
 *
 * <p>Workers are threads: a worker that is to search on its own gets a {@link #copy()}, a snapshot
 * it may change freely.
 */
public final class Context {
  /** mm: how far a drawn trace may be from the real one. */
  public static final double DRAWN = 0.004;

  /** Of a pitch: the same for the rough picture while routing. */
  public static final double ROUGH = 0.5;

  /** null = all cores; 1 = this thread only. */
  public Integer workers;

  public Progress progress;

  /** Live events for a front end (see {@link Events}). */
  public Events events;

  /** Which raced variant this context is (0 = the plain one). */
  public int variant;

  /** Set when this variant's result is no longer wanted. */
  public Parallel.StopFlag stop;

  public int passIndex = 1;
  private double lastSnapshot = Double.NEGATIVE_INFINITY;

  public Board board;
  public List<Layer> layers;
  public CostParams params;
  public Options options;
  public long seed;
  public Map<Integer, Connection> conns = new LinkedHashMap<>();

  /** Nets of two pads: a trace of theirs has no copper of its net to share. */
  public Set<Integer> pairs;

  /** The connections not routed, in the order they became so. */
  public Set<Integer> unrouted;

  /**
   * Connections taken off because their trace broke a rule that no repair mended, each with that
   * violation: for the diagnosis of what is left open ({@link Diagnosis}). One routed again since
   * is no longer meant.
   */
  public Map<Integer, to.etc.rr.realize.Drc.Violation> broke = new LinkedHashMap<>();

  /**
   * A gate whose capacity was lowered after a rule was broken beside it ({@code Router.penalise}):
   * its layer, its ends as they were, and what its room was by its width then ({@code
   * Sites.capacityOf}).
   */
  public record Narrowed(int layer, int edge, int u, int v, double room) {}

  /** The gates narrowed so far, for {@code Router.giveBack}. Not part of a snapshot. */
  public List<Narrowed> narrowed = new ArrayList<>();

  public int rounds;

  /**
   * What stood after each stage of the routing and each round of the negotiation: open
   * connections, over-full gates (written out per raced variant; it changes nothing).
   */
  public List<String> stages = stageList(List.of());

  /** Debug ({@code -Dwe.stageTimes=true}): each stage line ends with the seconds since the JVM started. */
  public static final boolean STAGE_TIMES = Boolean.getBoolean("we.stageTimes");

  private static final long T0 = System.nanoTime();

  /** A list for {@link #stages}: plain, or with {@link #STAGE_TIMES} one that stamps each line it is given. */
  public static List<String> stageList(Collection<String> from) {
    if (!STAGE_TIMES) {
      return new ArrayList<>(from);
    }
    List<String> out =
        new ArrayList<>() {
          @Override
          public boolean add(String line) {
            return super.add(line + String.format(Locale.ROOT, " @%.1fs", (System.nanoTime() - T0) / 1e9));
          }
        };
    out.addAll(from);
    return out;
  }

  /** T9 tool: the settings of a replayed configuration ({@code Router.replay}); empty otherwise. */
  public Map<String, String> exp = Map.of();

  /**
   * T9 experiment: while the router's repair negotiates, the whole connections in a violation of
   * the drawing that round ({@code Router.afterDrawn}); null otherwise.
   */
  public java.util.Set<Integer> repairViolators;

  /**
   * T9 experiment ({@code repBlk=new}): while the router's repair negotiates, the connections that
   * were open when the routing was first drawn; their blockers are not ripped. Null otherwise.
   */
  public java.util.Set<Integer> repairOldOpen;

  /** Ids of the pieces of connections through vias; never reused. */
  public int nextWire;

  /** Pad ids of via sites. */
  public int nextPad;

  /** Where a via may be: made once, shared by the copies. */
  private final LegalHolder legal;

  /** While recording ({@link #record}): how to take out each commit, in order. */
  public List<Runnable> trail;

  /** {@link Ripup#alone}, once worked out (shared by the copies: the board does not change). */
  Map<Integer, Double> alone;

  /** A net's connections: (net, pad, pad). */
  public record NetPair(int net, int a, int b) {}

  /** What {@link #spanningPairs} gives: two pads to join and how far apart they are. */
  public record PadPair(int a, int b, double dist) {}

  /** What {@link #decompose} gives. */
  public record Decomposed(List<NetPair> pairs, List<Integer> buried) {}

  private static final class LegalHolder {
    private Legal legal;

    /** (diameter, what it asks beyond the clearance, drill) of a class's own via -> its region. */
    private final Map<List<Double>, Legal> sized = new HashMap<>();

    synchronized Legal get(Context ctx) {
      if (legal == null) {
        legal = new Legal(ctx);
      }
      return legal;
    }

    synchronized Legal get(Context ctx, int net) {
      Rules rules = ctx.board.rules;
      if (!rules.netVia.containsKey(net)) {
        return get(ctx);
      }
      return sized.computeIfAbsent(
          List.of(rules.viaDiameter(net), rules.viaClearance(net), rules.viaDrill(net)),
          k -> new Legal(ctx, k.get(0), k.get(1), k.get(2)));
    }
  }

  public Context(Board board, List<Layer> layers, List<NetPair> pairs) {
    this(board, layers, pairs, null, null, 0, null, null, null);
  }

  public Context(
      Board board,
      List<Layer> layers,
      List<NetPair> pairs,
      CostParams params,
      Options options,
      long seed,
      Integer workers,
      Progress progress,
      Events events) {
    this.workers = workers;
    this.progress = progress;
    this.events = events;
    this.board = board;
    this.layers = layers;
    this.params = params != null ? params : CostParams.forMap(layers.get(0).pmap);
    this.options = options != null ? options : new Options();
    this.seed = seed;
    this.legal = new LegalHolder();
    Rules rules = board.rules;
    Map<Integer, double[]> centre = new HashMap<>();
    for (Pad p : board.pads) {
      centre.put(p.padId, p.centre());
    }
    int i = 1;
    for (NetPair np : pairs) {
      conns.put(i, connection(i, np, centre.get(np.a()), centre.get(np.b())));
      i++;
    }
    Map<Integer, Integer> count = new HashMap<>();
    for (Connection c : conns.values()) {
      count.merge(c.netId, 1, Integer::sum);
    }
    Set<Integer> two = new HashSet<>();
    for (var e : count.entrySet()) {
      if (e.getValue() == 1) {
        two.add(e.getKey());
      }
    }
    this.pairs = Set.copyOf(two);
    this.unrouted = new LinkedHashSet<>(conns.keySet());
    this.nextWire = conns.size() + 1;
    int maxPad = -1;
    for (Pad p : board.pads) {
      maxPad = Math.max(maxPad, p.padId);
    }
    this.nextPad = maxPad + 1;
    setup();
  }

  private Context(Context o) {
    this.legal = o.legal;
  }

  /** A connection as it starts out: its length through the air, its weight, the layers it may use. */
  private Connection connection(int id, NetPair np, double[] a, double[] b) {
    Rules rules = board.rules;
    Connection c = new Connection(id, np.net(), np.a(), np.b());
    c.airLen = Geo.hypot(a[0] - b[0], a[1] - b[1]);
    c.weight = 1.0 + 2.0 * (rules.extra(np.net()) + rules.clearanceExtra(np.net())) / rules.pitch();
    IntList on = new IntList();
    for (Layer l : layers) {
      if (board.traces(l.index)
          && l.pmap.padEdges.containsKey(np.a())
          && l.pmap.padEdges.containsKey(np.b())) {
        on.add(l.index);
      }
    }
    c.layers = on.toArray();
    return c;
  }

  // ---- the joins of plane nets (T24): connections that wait until the routing shows them needed ----

  /** The board as read, with every pour (the routing's own board has only those it counts on). */
  public Board given;

  /**
   * Connections of plane nets that may be wanted: wire id -> the two pads. None is a connection
   * until {@link #activate} makes it one; their ids are set aside ({@link #reserve}) so that the
   * pieces of other connections, which take the ids after the last connection, never use them.
   */
  public Map<Integer, NetPair> joins = Map.of();

  /** The joins that have been made connections, in the order they were. */
  public Set<Integer> joined = new LinkedHashSet<>();

  /**
   * Sets ids aside for {@code pairs}, after those of the connections: to be called before anything
   * is routed. A pair whose two pads share no layer that carries traces is left out.
   */
  public void reserve(List<NetPair> pairs) {
    Map<Integer, NetPair> out = new LinkedHashMap<>();
    for (NetPair np : pairs) {
      boolean shared = false;
      for (Layer l : layers) {
        shared |=
            board.traces(l.index) && l.pmap.padEdges.containsKey(np.a()) && l.pmap.padEdges.containsKey(np.b());
      }
      if (shared) {
        out.put(nextWire++, np);
      }
    }
    joins = java.util.Collections.unmodifiableMap(out);
  }

  /** Makes the join {@code id} a connection, waiting to be routed (nothing if it is one). */
  public void activate(int id) {
    NetPair np = joins.get(id);
    if (np == null || conns.containsKey(id)) {
      return;
    }
    Connection c = connection(id, np, padCentre(np.a()), padCentre(np.b()));
    for (int li : c.layers) {
      Layer layer = layers.get(li);
      PlanarMap pmap = layer.pmap;
      GatePath air = Runs.airwirePath(pmap, pmap.padCentre.get(c.src), pmap.padCentre.get(c.dst));
      c.airwire.put(li, air);
      for (int g : air.gates) {
        layer.airIndex.computeIfAbsent(g, k -> new TreeSet<>());
      }
      c.demandGates.put(li, Set.of()); // (it comes when the others are routed: it asks no room ahead)
    }
    conns.put(id, c);
    joined.add(id);
    waiting(c, true);
  }

  /** Takes a join that is not routed out of the connections again (nothing if it is routed or none). */
  public void deactivate(int id) {
    Connection c = conns.get(id);
    if (c == null || !joins.containsKey(id) || c.routed() || c.pieces.length > 0) {
      return;
    }
    waiting(c, false);
    conns.remove(id);
    joined.remove(id);
    broke.remove(id);
  }

  /**
   * A copy that may be changed without touching this one: every layer's map and state, the
   * connections, the unrouted set, the parameters. What is only read is shared: the board, the
   * options, where a via may be, the sinks of progress and events (which must therefore be
   * thread-safe). A worker thread that is to change the state gets one.
   */
  public Context copy() {
    Context c = new Context(this);
    c.workers = workers;
    c.progress = progress;
    c.events = events;
    c.variant = variant;
    c.stop = stop;
    c.passIndex = passIndex;
    c.lastSnapshot = lastSnapshot;
    c.board = board;
    c.layers = new ArrayList<>(layers.size());
    for (Layer l : layers) {
      c.layers.add(l.copy());
    }
    c.params = params.copy();
    c.options = options;
    c.seed = seed;
    c.stages = stageList(stages);
    c.conns = new LinkedHashMap<>();
    for (var e : conns.entrySet()) {
      c.conns.put(e.getKey(), e.getValue().copy());
    }
    c.pairs = pairs;
    c.unrouted = new LinkedHashSet<>(unrouted);
    c.broke = new LinkedHashMap<>(broke);
    c.narrowed = new ArrayList<>(narrowed);
    c.rounds = rounds;
    c.nextWire = nextWire;
    c.nextPad = nextPad;
    c.given = given;
    c.joins = joins;
    c.joined = new LinkedHashSet<>(joined);
    c.trail = null; // (a copy records nothing of what went in before it)
    c.alone = alone;
    return c;
  }

  // ---- spanning pairs, decomposition ----

  /**
   * Minimum spanning tree over pad positions. Pads whose copper touches ({@code
   * touching}, pairs of indices into {@code pads}) are joined already: the tree is over the groups
   * they make, each pair of groups joined at its nearest two pads, and no connection is made inside
   * a group.
   */
  public static List<PadPair> spanningPairs(
      List<Integer> pads, Map<Integer, double[]> centre, Collection<int[]> touching) {
    return spanningPairs(pads, centre, touching, Set.of());
  }

  /**
   * {@link #spanningPairs(List, Map, Collection)}, with the pads in {@code hidden} never the end of
   * a connection where their group has another: no trace reaches them but through the copper of
   * their net that they touch (a pad that lies under a larger one of its net), or none gets away
   * from them ({@link #shutIn}).
   */
  public static List<PadPair> spanningPairs(
      List<Integer> pads, Map<Integer, double[]> centre, Collection<int[]> touching, Set<Integer> hidden) {
    return spanningPairs(pads, centre, touching, hidden, null);
  }

  /**
   * The same, with {@code apart} (per pad, the area array whose ball it stands for, -1 none; null
   * for none at all): two pads of one array are joined only where nothing else joins them (a power
   * net's balls each get their own way out of the array, {@link #powerBalls}).
   */
  public static List<PadPair> spanningPairs(
      List<Integer> pads, Map<Integer, double[]> centre, Collection<int[]> touching, Set<Integer> hidden, int[] apart) {
    int n = pads.size();
    double[][] dist = new double[n][n];
    double[][] real = dist;
    if (apart != null) {
      real = new double[n][n];
    }
    for (int i = 0; i < n; i++) {
      double[] p = centre.get(pads.get(i));
      for (int j = 0; j < n; j++) {
        double[] q = centre.get(pads.get(j));
        dist[i][j] = Geo.hypot(p[0] - q[0], p[1] - q[1]);
        if (apart != null) {
          real[i][j] = dist[i][j];
          if (i != j && apart[i] >= 0 && apart[i] == apart[j]) {
            dist[i][j] += APART;
          }
        }
      }
    }
    int[] group = new int[n];
    for (int i = 0; i < n; i++) {
      group[i] = i;
    }
    List<int[]> joined = new ArrayList<>(touching);
    joined.sort(
        (x, y) ->
            x[0] != y[0]
                ? Integer.compare(x[0], y[0])
                : Integer.compare(x[1], y[1]));
    for (int[] t : joined) {
      group[root(group, t[0])] = root(group, t[1]);
    }
    TreeSet<Integer> roots = new TreeSet<>();
    for (int i = 0; i < n; i++) {
      roots.add(root(group, i));
    }
    Map<Integer, Integer> label = new HashMap<>();
    for (int r : roots) {
      label.put(r, label.size());
    }
    int[] g = new int[n];
    for (int i = 0; i < n; i++) {
      g[i] = label.get(root(group, i));
    }
    int k = label.size();
    double[][] between = new double[k][k];
    for (double[] row : between) {
      Arrays.fill(row, Double.POSITIVE_INFINITY);
    }
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        between[g[i]][g[j]] = Math.min(between[g[i]][g[j]], dist[i][j]);
      }
    }
    for (int a = 0; a < k; a++) {
      for (int b = 0; b < k; b++) {
        if (a == b) {
          between[a][b] = 0.0;
        } else if (between[a][b] <= 0.0) {
          // (a weight of 0 would be no edge; a pad on each side of the board at one place)
          between[a][b] = 1e-6;
        }
      }
    }
    List<PadPair> out = new ArrayList<>();
    for (int[] edge : minimumSpanningTree(between)) {
      int a = edge[0];
      int b = edge[1];
      IntList ia = new IntList();
      IntList ib = new IntList();
      for (int i = 0; i < n; i++) {
        if (g[i] == a) {
          ia.add(i);
        }
        if (g[i] == b) {
          ib.add(i);
        }
      }
      if (!hidden.isEmpty()) {
        ia = shown(ia, pads, hidden);
        ib = shown(ib, pads, hidden);
      }
      int bx = 0;
      int by = 0;
      double least = Double.NaN;
      for (int x = 0; x < ia.size(); x++) {
        for (int y = 0; y < ib.size(); y++) {
          double d = dist[ia.get(x)][ib.get(y)];
          if (Double.isNaN(least) || d < least) { // (the first of the least)
            least = d;
            bx = x;
            by = y;
          }
        }
      }
      int i = Math.min(ia.get(bx), ib.get(by));
      int j = Math.max(ia.get(bx), ib.get(by));
      out.add(new PadPair(pads.get(i), pads.get(j), real[i][j]));
    }
    out.sort(
        (x, y) ->
            x.a() != y.a()
                ? Integer.compare(x.a(), y.a())
                : x.b() != y.b()
                    ? Integer.compare(x.b(), y.b())
                    : Double.compare(x.dist(), y.dist()));
    return out;
  }

  private static int root(int[] group, int i) {
    while (group[i] != i) {
      group[i] = group[group[i]];
      i = group[i];
    }
    return i;
  }

  /**
   * The minimum spanning tree of a dense matrix (0 and infinity: no edge), by Kruskal's method:
   * the entries in row-major order, stably sorted by weight, each kept if it joins two trees
   * (union by rank, paths compressed). Returns the kept entries (row, column) in row-major order.
   */
  static List<int[]> minimumSpanningTree(double[][] m) {
    int n = m.length;
    List<int[]> entries = new ArrayList<>();
    List<Double> data = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        double v = m[i][j];
        if (v != 0.0 && !Double.isInfinite(v)) {
          entries.add(new int[] {i, j});
          data.add(v);
        }
      }
    }
    Integer[] order = new Integer[entries.size()];
    for (int i = 0; i < order.length; i++) {
      order[i] = i;
    }
    Arrays.sort(order, (x, y) -> Double.compare(data.get(x), data.get(y))); // (stable)
    int[] pred = new int[n];
    int[] rank = new int[n];
    for (int i = 0; i < n; i++) {
      pred[i] = i;
    }
    boolean[] kept = new boolean[entries.size()];
    int inTree = 0;
    for (int q = 0; q < order.length && inTree < n - 1; q++) {
      int j = order[q];
      int v1 = entries.get(j)[0];
      int v2 = entries.get(j)[1];
      int r1 = v1;
      while (pred[r1] != r1) {
        r1 = pred[r1];
      }
      int r2 = v2;
      while (pred[r2] != r2) {
        r2 = pred[r2];
      }
      while (pred[v1] != r1) { // compress both paths
        int next = pred[v1];
        pred[v1] = r1;
        v1 = next;
      }
      while (pred[v2] != r2) {
        int next = pred[v2];
        pred[v2] = r2;
        v2 = next;
      }
      if (r1 != r2) {
        inTree++;
        kept[j] = true;
        if (rank[r1] > rank[r2]) {
          pred[r2] = r1;
        } else if (rank[r1] < rank[r2]) {
          pred[r1] = r2;
        } else {
          pred[r2] = r1;
          rank[r1]++;
        }
      }
    }
    List<int[]> out = new ArrayList<>();
    for (int j = 0; j < entries.size(); j++) {
      if (kept[j]) {
        out.add(entries.get(j));
      }
    }
    return out;
  }

  /**
   * Index pairs of the pads whose copper meets on some layer (one piece of a custom pad and
   * another, a pad drawn twice, front and back of one pin).
   */
  static List<int[]> touching(List<Pad> pads) {
    List<Geometry> shapes = new ArrayList<>();
    for (Pad p : pads) {
      shapes.add(p.shape);
    }
    Spatial.Tree tree = new Spatial.Tree(shapes);
    List<int[]> out = new ArrayList<>();
    for (int i = 0; i < pads.size(); i++) {
      for (int j : tree.intersects(shapes.get(i))) {
        if (i < j && sharesLayer(pads.get(i), pads.get(j))) {
          out.add(new int[] {i, j});
        }
      }
    }
    return out;
  }

  /**
   * Index pairs of the pads that the board's kept traces and vias of their net join ({@link
   * Obstacle#wired}): a pad and another are a pair when a chain of such copper, each piece meeting
   * the next on a layer they share, runs from the one to the other. One pair for each pad of a
   * group with the group's first. {@code stands} has, for each pad, the copper the trace would
   * touch: the pad itself, or the ball a dog-bone's via stands for.
   */
  static List<int[]> wired(List<Pad> pads, List<Pad> stands, List<Obstacle> copper) {
    int n = pads.size();
    List<Geometry> shapes = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      shapes.add(stands.get(i).shape);
    }
    for (Obstacle o : copper) {
      shapes.add(o.shape);
    }
    int[] group = new int[shapes.size()];
    for (int i = 0; i < group.length; i++) {
      group[i] = i;
    }
    Spatial.Tree tree = new Spatial.Tree(shapes);
    for (int i = n; i < shapes.size(); i++) { // (every piece of copper with what it meets)
      Obstacle o = copper.get(i - n);
      for (int j : tree.intersects(shapes.get(i))) {
        if (j == i) {
          continue;
        }
        boolean shared;
        if (j < n) {
          Pad p = stands.get(j);
          shared = p.layers == null || o.layers == null;
          if (!shared) {
            for (int l : p.layers) {
              shared |= o.layers.contains(l);
            }
          }
        } else {
          Obstacle q = copper.get(j - n);
          shared = q.layers == null || o.layers == null;
          if (!shared) {
            for (int l : q.layers) {
              shared |= o.layers.contains(l);
            }
          }
        }
        if (shared) {
          group[root(group, i)] = root(group, j);
        }
      }
    }
    Map<Integer, Integer> first = new HashMap<>();
    List<int[]> out = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      int r = root(group, i);
      Integer f = first.putIfAbsent(r, i);
      if (f != null) {
        out.add(new int[] {f, i});
      }
    }
    return out;
  }

  /** Those of a group (indices into {@code pads}) that are not hidden; all of it if all are. */
  private static IntList shown(IntList group, List<Integer> pads, Set<Integer> hidden) {
    IntList out = new IntList();
    for (int i = 0; i < group.size(); i++) {
      if (!hidden.contains(pads.get(group.get(i)))) {
        out.add(group.get(i));
      }
    }
    return out.isEmpty() ? group : out;
  }

  /** How many triangles a pad's surroundings must have for it to count as open ({@link #shutIn}). */
  static final int OPEN = 64;

  /**
   * Whether no trace gets away from the pad on any layer traces run on: from its edges, through
   * gaps with room for a base trace on the empty board, fewer than {@link #OPEN} triangles are
   * reached. (A via the router put down for a ball, standing on a pad of its net on the far side
   * and between the stubs of its neighbours on the near one.)
   */
  static boolean shutIn(Board board, List<Layer> layers, int pad) {
    for (Layer layer : layers) {
      PlanarMap pmap = layer.pmap;
      List<Integer> edges = board.traces(layer.index) ? pmap.padEdges.get(pad) : null;
      if (edges == null) {
        continue;
      }
      Set<Integer> seen = new HashSet<>();
      java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
      for (int e : edges) {
        for (int side = 0; side < 2; side++) {
          int t = pmap.edgeT[2 * e + side];
          if (t >= 0 && seen.add(t)) {
            todo.add(t);
          }
        }
      }
      while (!todo.isEmpty() && seen.size() < OPEN) {
        int t = todo.poll();
        for (int k = 0; k < 3; k++) {
          int e = pmap.triE[3 * t + k];
          if (pmap.edgeKind[e] != PlanarMap.GATE || pmap.capacity(e, pmap.edgeWidth[e]) < 1.0 - 1e-9) {
            continue;
          }
          for (int side = 0; side < 2; side++) {
            int t2 = pmap.edgeT[2 * e + side];
            if (t2 >= 0 && seen.add(t2)) {
              todo.add(t2);
            }
          }
        }
      }
      if (seen.size() >= OPEN) {
        return false;
      }
    }
    return true;
  }

  private static boolean sharesLayer(Pad a, Pad b) {
    if (a.layers == null || b.layers == null) {
      return true;
    }
    for (int l : a.layers) {
      if (b.layers.contains(l)) {
        return true;
      }
    }
    return false;
  }

  /** mm added to the length of a connection between two balls of one array of a power net. */
  static final double APART = 1e4;

  /**
   * Whether a net is a power net to the decomposition: its class's trace is wider than the board's
   * default.
   */
  public static boolean power(Board board, int net) {
    return board.rules.width(net) > board.rules.traceWidth + 1e-9;
  }

  /**
   * The balls of area arrays ({@code Dogbone.fields}): pad id -> the array's index. A power net's
   * balls in one array are not joined to each other where its pads outside the array can join them:
   * each ball's connection leaves the array, by its own short branch at the width the part allows,
   * to copper of the net at its class's width outside (the user's rule, 2026-11-22: power is not
   * fed to a row of balls through one thin trace from ball to ball).
   */
  public static Map<Integer, Integer> arrayBalls(Board board) {
    Map<Integer, Integer> out = new HashMap<>();
    List<Dogbone.Field> fields = Dogbone.fields(board);
    for (int f = 0; f < fields.size(); f++) {
      for (Pad b : fields.get(f).balls()) {
        out.put(b.padId, f);
      }
    }
    return out;
  }

  /**
   * The power nets with two or more balls in one array and pads outside it, and how many balls:
   * the nets whose balls are each joined from outside the array ({@link #decompose}).
   */
  public static Map<Integer, Integer> powerBalls(Board board) {
    Map<Integer, Integer> balls = arrayBalls(board);
    Map<Integer, Integer> out = new java.util.TreeMap<>();
    for (var e : board.nets().entrySet()) {
      if (!power(board, e.getKey())) {
        continue;
      }
      Map<Integer, Integer> per = new HashMap<>();
      int outside = 0;
      for (int id : e.getValue()) {
        Integer a = balls.get(id);
        if (a == null) {
          Pad p = board.pad(id);
          if (p != null && p.terminal() && p.boneOf < 0) {
            outside++;
          }
        } else {
          per.merge(a, 1, Integer::sum);
        }
      }
      int most = 0;
      for (int c : per.values()) {
        if (c >= 2) {
          most += c;
        }
      }
      if (most > 0 && outside > 0) {
        out.put(e.getKey(), most);
      }
    }
    return out;
  }

  /**
   * Multi-pin nets -> 2-pin connections (net, pad, pad). Also returns pads that cannot be reached
   * on any layer, other than through copper of their own net that they touch.
   */
  public static Decomposed decompose(Board board, List<Layer> layers) {
    Set<Integer> reachable = new HashSet<>();
    for (Layer layer : layers) {
      if (board.traces(layer.index)) {
        reachable.addAll(layer.pmap.padEdges.keySet());
      }
    }
    Map<Integer, double[]> centre = new HashMap<>();
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : board.pads) {
      centre.put(p.padId, p.centre());
      byId.put(p.padId, p);
    }
    List<NetPair> pairs = new ArrayList<>();
    List<Integer> buried = new ArrayList<>();
    Set<Integer> direct = Set.copyOf(reachable); // (the pads a trace reaches by itself)
    Map<Integer, Integer> balls = null; // (made when a power net needs it)
    Map<Integer, Integer> shutPart = null; // (pad -> its part, for the parts of Board.shutParts)
    Map<Integer, List<Obstacle>> wiredOf = new HashMap<>(); // (net -> the traces kept on the board)
    for (Obstacle o : board.obstacles) {
      if (o.wired && o.netId >= 0) {
        wiredOf.computeIfAbsent(o.netId, k -> new ArrayList<>()).add(o);
      }
    }
    for (var e : new TreeMap<>(board.nets()).entrySet()) {
      int netId = e.getKey();
      // (a ball's dog-bone via stands for it, and the stub between them is neither)
      List<Integer> pads = new ArrayList<>();
      for (int p : e.getValue()) {
        if (byId.get(p).terminal()) {
          pads.add(p);
        }
      }
      List<int[]> touching = List.of();
      if (pads.size() >= 2) {
        List<Pad> ps = new ArrayList<>();
        for (int p : pads) {
          ps.add(byId.get(p));
        }
        touching = touching(ps);
        List<Obstacle> copper = wiredOf.get(netId);
        if (copper != null) { // (traces kept on the board join pads too)
          touching = new ArrayList<>(touching);
          List<Pad> stands = new ArrayList<>();
          for (Pad p : ps) {
            stands.add(p.boneOf >= 0 && byId.containsKey(p.boneOf) ? byId.get(p.boneOf) : p);
          }
          touching.addAll(wired(ps, stands, copper));
        }
      }
      // A pad no trace reaches is joined all the same if its copper meets a pad that one does.
      for (int round = 0; round < pads.size(); round++) {
        Set<Integer> more = new HashSet<>();
        for (int[] t : touching) {
          if (reachable.contains(pads.get(t[0])) || reachable.contains(pads.get(t[1]))) {
            for (int k : t) {
              if (!reachable.contains(pads.get(k))) {
                more.add(pads.get(k));
              }
            }
          }
        }
        if (more.isEmpty()) {
          break;
        }
        reachable.addAll(more);
      }
      for (int p : pads) {
        if (!reachable.contains(p)) {
          buried.add(p);
        }
      }
      List<Integer> keep = new ArrayList<>();
      for (int k = 0; k < pads.size(); k++) {
        if (reachable.contains(pads.get(k))) {
          keep.add(k);
        }
      }
      Map<Integer, Integer> index = new HashMap<>();
      for (int k : keep) {
        index.put(k, index.size());
      }
      if (keep.size() >= 2) {
        List<int[]> near = new ArrayList<>();
        for (int[] t : touching) {
          if (index.containsKey(t[0]) && index.containsKey(t[1])) {
            near.add(new int[] {index.get(t[0]), index.get(t[1])});
          }
        }
        List<Integer> kept = new ArrayList<>();
        for (int k : keep) {
          kept.add(pads.get(k));
        }
        Set<Integer> hidden = new HashSet<>();
        if (!near.isEmpty()) { // (it matters only where a group has more than one pad)
          for (int p : kept) {
            if (!direct.contains(p) || shutIn(board, layers, p)) {
              hidden.add(p);
            }
          }
        }
        int[] apart = null; // (a power net's balls of one array: each joined from outside it)
        if (power(board, netId)) {
          if (balls == null) {
            balls = arrayBalls(board);
          }
          apart = new int[kept.size()];
          int within = 0;
          for (int k = 0; k < kept.size(); k++) {
            Pad p = byId.get(kept.get(k));
            Integer a = balls.get(p.boneOf >= 0 ? p.boneOf : p.padId);
            apart[k] = a == null ? -1 : a;
            within += a == null ? 0 : 1;
          }
          if (within < 2) {
            apart = null;
          }
        }
        if (apart == null && !board.shutParts.isEmpty()) {
          // (a part whose pads are shut in, Router.neckShut: its pads of one net each from outside it)
          if (shutPart == null) {
            shutPart = new HashMap<>();
            for (int ci = 0; ci < board.components.size(); ci++) {
              if (board.shutParts.contains(board.components.get(ci).reference)) {
                for (int id : board.components.get(ci).pads) {
                  shutPart.put(id, ci);
                }
              }
            }
          }
          apart = new int[kept.size()];
          int within = 0;
          for (int k = 0; k < kept.size(); k++) {
            Pad p = byId.get(kept.get(k));
            Integer a = shutPart.get(p.boneOf >= 0 ? p.boneOf : p.padId);
            apart[k] = a == null ? -1 : a;
            within += a == null ? 0 : 1;
          }
          if (within < 2) {
            apart = null;
          }
        }
        for (PadPair pp : spanningPairs(kept, centre, near, hidden, apart)) {
          pairs.add(new NetPair(netId, pp.a(), pp.b()));
        }
      }
    }
    return new Decomposed(pairs, buried);
  }

  // ---- vias ----

  public boolean vias() {
    return options.vias && layers.size() > 1;
  }

  /** Where a via may be ({@link Legal}); worked out once. */
  public Legal legal() {
    return legal.get(this);
  }

  /** Where a via of {@code net} may be: by the size of its class's via ({@link Rules#viaDiameter(int)}). */
  public Legal legal(int net) {
    return legal.get(this, net);
  }

  public double[] padCentre(int pad) {
    for (Layer layer : layers) {
      double[] c = layer.pmap.padCentre.get(pad);
      if (c != null) {
        return c;
      }
    }
    throw new IllegalArgumentException("no pad " + pad);
  }

  /** The board with the vias as pads (for realisation, DRC and output). */
  public Board boardWithVias() {
    Board b = board.shallowCopy();
    Set<Integer> have = new HashSet<>();
    for (Pad p : board.pads) {
      have.add(p.padId);
    }
    List<Pad> pads = new ArrayList<>(board.pads);
    for (Pad p : Sites.viaPads(layers.get(0).pmap, board.rules)) {
      if (!have.contains(p.padId)) {
        pads.add(p);
      }
    }
    b.pads = pads;
    return b;
  }

  public boolean moveVia(int pad, double[] point) {
    return moveVia(pad, point, false);
  }

  /**
   * Moves a via to {@code point} on every layer: nothing about any wire changes but where it
   * will be drawn. Returns false, with nothing changed, if the via may not stand there (fixed
   * copper, the board edge, another via) or a map refuses the move ({@link Sites#move}). {@code
   * sure}: no test, to put a via back where it was.
   */
  public boolean moveVia(int pad, double[] point, boolean sure) {
    checkTouched("before move of via " + pad);
    boolean done = moveViaTo(pad, point, sure);
    checkTouched((done ? "after move of via " : "after failed move of via ") + pad);
    return done;
  }

  private boolean moveViaTo(int pad, double[] point, boolean sure) {
    Rules rules = board.rules;
    if (!sure) {
      Site moved = layers.get(0).pmap.sites.get(pad);
      int net = moved == null ? -1 : moved.net;
      if (!legal(net).exactly(point[0], point[1])) {
        return false;
      }
      // (centre to centre: the two radii, the widest clearance and a little)
      double mine = rules.viaDiameter(net) / 2.0;
      List<double[]> others = new ArrayList<>();
      List<Double> radii = new ArrayList<>();
      for (Site s : layers.get(0).pmap.sites.values()) {
        if (s.active() && s.pad != pad) {
          others.add(s.centre);
          radii.add(rules.viaDiameter(s.net) / 2.0);
        }
      }
      for (Pad p : board.pads) {
        if (p.isVia) {
          others.add(p.centre());
          radii.add(p.radius != null ? p.radius : rules.viaDiameter(p.netId) / 2.0);
        }
      }
      double widest = rules.widestAny(); // (a walk over the classes and the local rules: once, not per via)
      for (int k = 0; k < others.size(); k++) {
        double[] c = others.get(k);
        if (Geo.hypot(point[0] - c[0], point[1] - c[1]) < mine + radii.get(k) + widest + 0.02) {
          return false;
        }
      }
    }
    List<int[]> marks = mark();
    for (int n = 0; n < layers.size(); n++) {
      Layer layer = layers.get(n);
      if (!Sites.move(layer.pmap, layer.state, layer.pmap.sites.get(pad), point, sure)) {
        for (int k = 0; k < n; k++) {
          Layer done = layers.get(k);
          Sites.undo(done.pmap, done.state, marks.get(k)[0], marks.get(k)[1]);
        }
        return false;
      }
    }
    return true;
  }

  /** How far each layer's log and journal have got. */
  private List<int[]> mark() {
    List<int[]> out = new ArrayList<>();
    for (Layer l : layers) {
      out.add(new int[] {Sites.log(l.pmap).size(), Sites.journal(l.state).size()});
    }
    return out;
  }

  private void backTo(List<int[]> marks) {
    backTo(marks, null);
  }

  /** {@code moved}: per layer, the wires whose paths the taking back put back are added to it (null: not kept). */
  private void backTo(List<int[]> marks, List<Set<Integer>> moved) {
    for (int i = 0; i < layers.size(); i++) {
      Layer l = layers.get(i);
      Set<Integer> wires = Sites.undo(l.pmap, l.state, marks.get(i)[0], marks.get(i)[1]);
      if (moved != null) {
        moved.get(i).addAll(wires);
      }
    }
  }

  /**
   * Being judged (review of 2026-12-06, C1; {@code -Dwe.x.paths=true}): undoing a commit that made
   * a via works out again the stored gate paths of the other wires that via had moved. Without it
   * they keep naming the spokes of a site that is gone.
   */
  static final boolean X_PATHS = Boolean.getBoolean("we.x.paths");

  /**
   * Being judged (review of 2026-12-06, C5; {@code -Dwe.x.restore=true}): a restore that gives a
   * via site another net counts as a change of the map, for the caches kept by that count.
   */
  static final boolean X_RESTORE = Boolean.getBoolean("we.x.restore");

  /**
   * After via sites came or went: sizes of the per-gate tables, and the stored gate paths of the
   * wires the change moved.
   */
  private void mapsChanged() {
    for (Layer layer : layers) {
      if (layer.demand.length < layer.pmap.numEdges) {
        layer.demand = Arrays.copyOf(layer.demand, layer.pmap.numEdges);
      }
      List<Integer> moved = new ArrayList<>(layer.pmap.movedWires);
      layer.pmap.movedWires.clear();
      for (int w : moved) {
        List<Step> steps = layer.state.wirePath.get(w);
        if (steps != null) {
          layer.paths.put(w, Runs.pathFromSteps(layer.pmap, steps));
        }
      }
    }
  }

  /** Phase 0: airwire paths and the demand map. */
  private void setup() {
    for (Connection c : conns.values()) {
      for (int li : c.layers) {
        Layer layer = layers.get(li);
        PlanarMap pmap = layer.pmap;
        GatePath air = Runs.airwirePath(pmap, pmap.padCentre.get(c.src), pmap.padCentre.get(c.dst));
        c.airwire.put(li, air);
        for (int g : air.gates) {
          layer.airIndex.computeIfAbsent(g, k -> new TreeSet<>()).add(c.wireId);
        }
        if (options.demand) {
          // Plain shortest path, congestion off. A connection that may use several layers spreads
          // its demand over them.
          Route r =
              Search.route(
                  pmap,
                  layer.state,
                  c.src,
                  c.dst,
                  Search.options().params(params).congestion(false).weight(c.weight).net(c.netId));
          Set<Integer> gates = new TreeSet<>();
          if (r != null) {
            for (int g : r.gates()) {
              gates.add(g);
            }
          }
          c.demandGates.put(li, Set.copyOf(gates));
          for (int g : gates) {
            layer.demand[g] += c.weight / c.layers.length;
          }
        }
      }
    }
  }

  // ---- bookkeeping shared by Phase 2 and 3 ----

  /**
   * Enters the connection among those still to be routed, or takes it out: the unrouted set, the
   * demand map and the airwire index.
   */
  void waiting(Connection conn, boolean waiting) {
    if (waiting) {
      unrouted.add(conn.wireId);
    } else {
      unrouted.remove(conn.wireId);
    }
    double sign = waiting ? 1.0 : -1.0;
    for (var e : conn.demandGates.entrySet()) {
      double[] demand = layers.get(e.getKey()).demand;
      for (int g : e.getValue()) {
        demand[g] += sign * conn.weight / conn.layers.length;
      }
    }
    for (var e : conn.airwire.entrySet()) {
      Map<Integer, Set<Integer>> index = layers.get(e.getKey()).airIndex;
      for (int g : e.getValue().gates) {
        if (waiting) {
          index.get(g).add(conn.wireId);
        } else {
          index.get(g).remove(conn.wireId);
        }
      }
    }
  }

  /** Puts one wire into a layer's state. */
  private void lay(Connection conn, int li, List<Step> steps) {
    Layer layer = layers.get(li);
    layer.state.insert(conn.wireId, steps, conn.weight, conn.netId);
    conn.layer = li;
  }

  /** Records a wire that is in its layer's state for good. */
  private void laid(Connection conn) {
    Layer layer = layers.get(conn.layer);
    GatePath path = Runs.pathFromSteps(layer.pmap, layer.state.wirePath.get(conn.wireId));
    layer.paths.put(conn.wireId, path);
    weld(layer, conn, path);
  }

  /**
   * With {@code -Dwe.check.local=true}: what {@link #commit} took for a refused plan that was not
   * thrown as one (an {@code IllegalArgumentException} from the map or the sites), by its message
   * with the numbers left out, and how often. Some are refusals in all but name (no room for a via
   * site at a point); one that says the map or a wire is not what the code believes is a fault
   * that passes for a refusal. Written to standard error when the program ends: a count to read,
   * not a part of the routing.
   */
  private static final Map<String, java.util.concurrent.atomic.LongAdder> TOOK = new java.util.concurrent.ConcurrentHashMap<>();

  static {
    if (PlanarMap.TRACK) {
      Runtime.getRuntime().addShutdownHook(new Thread(() -> System.err.print(tookReport())));
    }
  }

  private static void took(RuntimeException ex) {
    String key = String.valueOf(ex.getMessage()).replaceAll("-?[0-9]+(\\.[0-9]+)?", "#");
    TOOK.computeIfAbsent(key, k -> new java.util.concurrent.atomic.LongAdder()).increment();
  }

  /** The count of {@link #TOOK} as lines, the most frequent first (empty: none). */
  static String tookReport() {
    List<Map.Entry<String, java.util.concurrent.atomic.LongAdder>> all = new ArrayList<>(TOOK.entrySet());
    all.sort((a, b) -> a.getValue().sum() != b.getValue().sum() ? Long.compare(b.getValue().sum(), a.getValue().sum()) : a.getKey().compareTo(b.getKey()));
    StringBuilder out = new StringBuilder("local state check: commit took " + all.size() + " kinds of argument error for a refused plan\n");
    for (var e : all) {
      out.append("  ").append(e.getValue().sum()).append(" x ").append(e.getKey()).append('\n');
    }
    return out.toString();
  }

  /** A plan does not fit after all: thrown, and caught, while it is committed. */
  private static final class Refused extends RuntimeException {
    /** For a diagnosis: where the via was that did not fit, and what it did not fit beside. */
    final Refusal said;

    Refused(String why) {
      this(why, null);
    }

    Refused(String why, Refusal said) {
      super(why, null, false, false);
      this.said = said;
    }
  }

  /**
   * Why a commit was refused, for a diagnosis ({@link Diagnosis}): the reason; where the via was
   * that did not fit (null: no via was the matter); and if a gate beside the via would have been
   * over-full, the layer, the vertex of the map at the gate's other end and the wires on the gate
   * (else -1 and none).
   */
  public record Refusal(String why, double[] at, int layer, int vertex, int[] wires) {}

  /** Where refused commits are noted while a diagnosis asks (null: nobody asks). */
  public List<Refusal> refusals;

  /** Routes the connection on one layer as the search found it. */
  public boolean commit(Connection conn, Route how) {
    return commit(conn, new Plan(List.of(how), List.of(), how.cost, null), null);
  }

  public boolean commit(Connection conn, Plan how) {
    return commit(conn, how, null);
  }

  /**
   * Routes the connection as {@code how} says: a {@link Plan}, which may be in pieces joined at new
   * vias and at pads and vias its net already has. The new vias' sites are made in the maps of
   * every layer and the pieces put in as planned.
   *
   * <p>Returns false, with nothing changed, if a via turns out not to fit where it was planned: a
   * trace may over-fill a gate for the rip-up to sort out, but a via is copper that has to fit
   * among the wires beside it. {@code within}: asked, with the pieces in and the vias settled,
   * whether the result will do; if it says no, that too leaves nothing changed.
   */
  public boolean commit(Connection conn, Plan how, Predicate<List<Connection>> within) {
    if (NO_TURN_BACK && !board.prized.isEmpty() && board.prized.contains(conn.netId) && turnsBack(how)) {
      if (refusals != null) {
        // (said to a diagnosis: with nothing noted it would take the connection for one that has
        // room now, where every plan of it was refused here)
        refusals.add(new Refusal(TURNS_BACK, null, -1, -1, new int[0]));
      }
      return false; // (a pair routed as one cannot turn back at a via: Paths.place plans again without it)
    }
    checkTouched("before commit of " + conn.wireId);
    boolean done = commitPlan(conn, how, within);
    checkTouched((done ? "after commit of " : "after failed commit of ") + conn.wireId);
    return done;
  }

  /**
   * T8 ({@code -Dwe.pairs.noTurnBack}, on): a pair routed as one may not turn sharper than a quarter at
   * a via ({@link #turnsBack}). Mainboard, its nine pairs alone (three seeds): 19/23 against 17
   * (MPU_PCIE_RX laid; ETH_TRD3, which turned 115 degrees, open instead of laid badly); ulx3s's pairs
   * alone unchanged.
   */
  static final boolean NO_TURN_BACK = !"false".equals(System.getProperty("we.pairs.noTurnBack"));

  /** The reason a diagnosis is given for a plan refused by {@link #NO_TURN_BACK}. */
  static final String TURNS_BACK = "a pair routed as one would turn back at it";

  /**
   * Turns sharper than this (its cosine) at a new via are turning back: a quarter, the sharpest the
   * pair's two vias are spaced for ({@code PairNets}: their axis at most 45 degrees off each side).
   */
  static final double BACK = 0.0;

  /**
   * Whether the plan turns sharper than {@link #BACK} at a new via: the way into it and the way out
   * of it as the drawn trace will take them, the string through the gates pulled taut from the via
   * ({@link #leaves}). A differential pair routed as one wide net cannot be laid so (T8, {@code
   * PairNets}): its two vias stand along the way, and a side passes the other's via or comes back
   * along the other side. (The gates' middles do not show it: a long gate's middle may lie mm off
   * where the trace crosses it; ETH_TRD3 on the mainboard came in from the west, its gate's middle
   * 5 mm south.)
   */
  boolean turnsBack(Plan how) {
    for (int i = 0; i < how.joints.size() && i + 1 < how.routes.size(); i++) {
      Plan.Joint j = how.joints.get(i);
      if (!j.isVia()) {
        continue;
      }
      double[] v = j.point();
      double[] in = leaves(how.routes.get(i), v, true);
      double[] out = leaves(how.routes.get(i + 1), v, false);
      if (in == null || out == null) {
        continue;
      }
      double c = -(in[0] * out[0] + in[1] * out[1]); // (the way in is the reverse of leaving by it)
      if (Boolean.getBoolean("we.pairs.debug")) {
        System.out.println("turnsBack? via " + java.util.Arrays.toString(v) + " in " + java.util.Arrays.toString(in) + " out " + java.util.Arrays.toString(out) + " cos " + c);
      }
      if (c < BACK) {
        return true;
      }
    }
    return false;
  }

  /** mm: how far from a via the taut string is followed to see which way the trace leaves it. */
  static final double BACK_SEEN = 0.5;

  /**
   * The unit direction in which the taut string through the gates of {@code r} leaves {@code v}, from
   * its end ({@code last}) or its start; null if it has no gates. The string is pulled taut through
   * each gate (the funnel of its two corners); a corner nearer {@code v} than {@link #BACK_SEEN} is
   * passed and the string followed on from it.
   */
  double[] leaves(Route r, double[] v, boolean last) {
    if (r == null || r.steps == null || r.steps.isEmpty()) {
      return null;
    }
    PlanarMap m = layers.get(Math.max(0, Math.min(layers.size() - 1, indexOf(r.layer)))).pmap;
    List<double[][]> gates = new ArrayList<>();
    int n = r.steps.size();
    for (int k = 0; k < n; k++) {
      int e = r.steps.get(last ? n - 1 - k : k).edge();
      if (e < 0 || 2 * e + 1 >= m.edgeV.length) {
        continue;
      }
      int a = m.edgeV[2 * e];
      int b = m.edgeV[2 * e + 1];
      gates.add(new double[][] {{m.vx[a], m.vy[a]}, {m.vx[b], m.vy[b]}});
    }
    if (gates.isEmpty()) {
      return null;
    }
    double[] apex = v;
    int from = 0;
    while (true) {
      double[] corner = null;
      int at = gates.size();
      double[] lv = null; // (the funnel's left and right corners, from the apex)
      double[] rv = null;
      double[] lp = null;
      double[] rp = null;
      int li = from; // (the gates their corners came from)
      int ri = from;
      for (int k = from; k < gates.size() && corner == null; k++) {
        double[][] g = gates.get(k);
        if (same(g[0], apex) || same(g[1], apex)) {
          continue; // (a gate at the corner the string bends round)
        }
        double[] mid = {(g[0][0] + g[1][0]) / 2.0 - apex[0], (g[0][1] + g[1][1]) / 2.0 - apex[1]};
        double[] p0 = {g[0][0] - apex[0], g[0][1] - apex[1]};
        double[] p1 = {g[1][0] - apex[0], g[1][1] - apex[1]};
        boolean firstLeft = cross(mid, p0) > 0;
        double[] l = firstLeft ? p0 : p1;
        double[] rr = firstLeft ? p1 : p0;
        double[] lAt = firstLeft ? g[0] : g[1];
        double[] rAt = firstLeft ? g[1] : g[0];
        if (lv == null) {
          lv = l;
          rv = rr;
          lp = lAt;
          rp = rAt;
          li = k;
          ri = k;
          continue;
        }
        if (cross(rv, rr) >= 0) { // (the right side narrows)
          if (cross(lv, rr) > 0) {
            corner = lp; // (the whole gate left of the funnel: the string bends round its left corner)
            at = li + 1;
          } else {
            rv = rr;
            rp = rAt;
            ri = k;
          }
        }
        if (corner == null && cross(lv, l) <= 0) { // (the left side narrows)
          if (cross(rv, l) < 0) {
            corner = rp;
            at = ri + 1;
          } else {
            lv = l;
            lp = lAt;
            li = k;
          }
        }
      }
      double[] to;
      if (corner != null) {
        to = corner;
      } else {
        // (no corner: the string goes on through the last gate, within the funnel, as its middle shows)
        double[][] g = gates.get(gates.size() - 1);
        double[] mid = {(g[0][0] + g[1][0]) / 2.0 - apex[0], (g[0][1] + g[1][1]) / 2.0 - apex[1]};
        if (lv != null && cross(lv, mid) > 0) {
          to = lp;
        } else if (rv != null && cross(rv, mid) < 0) {
          to = rp;
        } else {
          to = new double[] {mid[0] + apex[0], mid[1] + apex[1]};
        }
      }
      double dx = to[0] - v[0];
      double dy = to[1] - v[1];
      double len = Math.hypot(dx, dy);
      if (corner == null || len >= BACK_SEEN || at >= gates.size() - 1) {
        double ax = to[0] - apex[0];
        double ay = to[1] - apex[1];
        double al = Math.hypot(ax, ay);
        if (apex == v) {
          return al < 1e-9 ? null : new double[] {ax / al, ay / al};
        }
        // (past a corner near the via: the way out seen from the via to where the string goes on)
        return len < 1e-9 ? null : new double[] {dx / len, dy / len};
      }
      apex = corner;
      from = at;
    }
  }

  private static boolean same(double[] a, double[] b) {
    return Math.abs(a[0] - b[0]) < 1e-9 && Math.abs(a[1] - b[1]) < 1e-9;
  }

  private static double cross(double[] a, double[] b) {
    return a[0] * b[1] - a[1] * b[0];
  }

  private int indexOf(int layerIndex) {
    for (int i = 0; i < layers.size(); i++) {
      if (layers.get(i).index == layerIndex) {
        return i;
      }
    }
    return 0;
  }

  private boolean commitPlan(Connection conn, Plan how, Predicate<List<Connection>> within) {
    List<Route> routes = how.routes;
    List<Plan.Joint> joints = how.joints;
    int nextsWire = nextWire;
    int nextsPad = nextPad;
    if (joints.isEmpty()) {
      lay(conn, routes.get(0).layer, routes.get(0).steps);
      laid(conn);
      waiting(conn, false);
      if (trail != null) {
        trail.add(
            () -> {
              Layer layer = layers.get(conn.layer);
              layer.state.remove(conn.wireId);
              layer.paths.remove(conn.wireId);
              conn.layer = null;
              waiting(conn, true);
            });
      }
      return true;
    }
    double keep = Sites.keepOff(board.rules, conn.netId);
    boolean[] isNew =
        new boolean[joints.size()]; // per joint: a via to be made (else copper that is there)
    int[] pads = new int[joints.size() + 2];
    pads[0] = conn.src;
    int made0 = 0;
    for (int n = 0; n < joints.size(); n++) {
      isNew[n] = joints.get(n).isVia();
      pads[n + 1] = isNew[n] ? nextPad + made0 : joints.get(n).pad();
      if (isNew[n]) {
        made0++;
      }
    }
    int newCount = made0;
    pads[pads.length - 1] = conn.dst;
    List<Connection> pieces = new ArrayList<>();
    for (int n = 0; n < routes.size(); n++) {
      Connection p = new Connection(nextWire + n, conn.netId, pads[n], pads[n + 1]);
      p.weight = conn.weight;
      p.parent = conn.wireId;
      pieces.add(p);
    }
    Map<Integer, List<int[]>> before =
        new HashMap<>(); // per new via, the mark before its site was made
    Map<Integer, List<Site>> made = new LinkedHashMap<>(); // per new via, its site on each layer
    List<Set<Integer>> split =
        new ArrayList<>(); // triangles that have had a site put in them, per layer
    List<Set<Integer>> used = new ArrayList<>(); // gates the pieces so far cross, per layer
    for (int i = 0; i < layers.size(); i++) {
      split.add(new HashSet<>());
      used.add(new HashSet<>());
    }
    List<Connection> laid = new ArrayList<>();
    List<int[]> settled = null;
    try {
      for (int n = 0; n < routes.size(); n++) {
        Route r = routes.get(n);
        if (n < joints.size() && isNew[n]) { // the via this piece ends on: its site, on every layer
          double[] point = joints.get(n).point();
          int[] where = new int[layers.size()];
          int least = Integer.MAX_VALUE;
          for (int i = 0; i < layers.size(); i++) {
            where[i] = Paths.locate(layers.get(i).pmap, point[0], point[1]);
            least = Math.min(least, where[i]);
          }
          if (least < 0 || !legal(conn.netId).exactly(point[0], point[1])) {
            throw new Refused("no via there", new Refusal("no via may stand there", point, -1, -1, new int[0]));
          }
          // The search keeps a via's copper off the routed vias that stand; where the rings are
          // narrow their holes ask more (Legal.holesApart; the board's own vias are out of the
          // region already).
          double dia = board.rules.viaDiameter(conn.netId);
          double drl = board.rules.viaDrill(conn.netId);
          for (Site s : layers.get(0).pmap.sites.values()) {
            if (!s.active()) {
              continue;
            }
            double apart = Legal.holesApart(board.rules, dia, drl, board.rules.viaDiameter(s.net), board.rules.viaDrill(s.net));
            if (apart > 0.0 && Geo.hypot(point[0] - s.centre[0], point[1] - s.centre[1]) < apart - 1e-9) {
              throw new Refused("a via's hole too near another's", new Refusal("its hole would be too near the hole of another via", point, -1, -1, new int[0]));
            }
          }
          // The search keeps a via off those that stand, not off the plan's own other new vias: two
          // of them (down and up again) can stand with their holes too close, even overlapping.
          if (OWN_VIAS) {
            double need = board.rules.viaDrill(conn.netId) + board.rules.holeToHole;
            for (int m = 0; m < n; m++) {
              if (m < joints.size() && isNew[m]) {
                double[] q = joints.get(m).point();
                if (Geo.hypot(point[0] - q[0], point[1] - q[1]) < need - 1e-9) {
                  throw new Refused("two of the plan's new vias too close", new Refusal("the holes of two of its vias would be too close", point, -1, -1, new int[0]));
                }
              }
            }
          }
          before.put(n, mark());
          List<Site> here = new ArrayList<>();
          for (int i = 0; i < layers.size(); i++) {
            Layer l = layers.get(i);
            here.add(
                Sites.create(
                    l.pmap, l.state, where[i], point, pads[n + 1], Sites.SITE_RADIUS, false));
          }
          for (int i = 0; i < layers.size(); i++) {
            Layer l = layers.get(i);
            Sites.setNet(l.pmap, l.state, here.get(i), conn.netId, keep);
            split.get(l.index).add(where[i]);
          }
          made.put(n, here);
          checkTouched("after making via " + pads[n + 1] + " in commit of " + conn.wireId);
        }
        Layer layer = layers.get(r.layer);
        List<Step> steps = new ArrayList<>(r.steps);
        for (Step step : steps) {
          if (split.get(r.layer).contains(step.tri())) {
            throw new Refused("the plan passes a triangle one of its own vias went into");
          }
        }
        int[] gates = r.gates();
        boolean common = false;
        for (int g : gates) {
          if (used.get(r.layer).contains(g)) {
            common = true;
            break;
          }
        }
        if (common) {
          // Each piece was planned as if the others were not there, so its places on the gates it
          // has in common with them are not known. Between copper that is there it is found
          // again, in those gates, beside the pieces that are in.
          if (made.containsKey(n - 1) || made.containsKey(n)) {
            throw new Refused("two pieces at a new via use a gate in common");
          }
          Set<Integer> corridor = new HashSet<>();
          for (int g : gates) {
            corridor.add(g);
          }
          Route again =
              Search.route(
                  layer.pmap,
                  layer.state,
                  pads[n],
                  pads[n + 1],
                  Search.options()
                      .params(params)
                      .mode("corridor")
                      .corridor(corridor)
                      .weight(conn.weight)
                      .net(conn.netId));
          if (again == null) {
            throw new Refused("the pieces do not fit together");
          }
          steps = new ArrayList<>(again.steps);
        }
        for (int g : gates) {
          used.get(r.layer).add(g);
        }
        if (made.containsKey(n - 1)) {
          List<Step> out =
              Sites.leave(layer.pmap, layer.state, made.get(n - 1).get(r.layer), steps.get(0));
          steps.remove(0);
          steps.addAll(0, out);
        }
        if (made.containsKey(n)) {
          steps.addAll(
              Sites.arrive(
                  layer.pmap, layer.state, made.get(n).get(r.layer), steps.get(steps.size() - 1)));
        }
        // (Leaving a via made for this plan goes by the triangles it was made with; a via made
        // since, close by, may have split one of them.)
        String misfit = layer.state.pathWrong(steps);
        if (misfit != null) {
          if (PlanarMap.TRACK) {
            System.err.println("commit of " + conn.wireId + " refused: piece " + n + " of " + routes.size()
                + " does not fit the map: " + misfit + "; " + r.steps.size() + " planned steps, "
                + steps.size() + " in all" + (made.containsKey(n - 1) ? ", leaves a new via (3 steps for 1)" : "")
                + (made.containsKey(n) ? ", arrives at a new via (2 steps added)" : "")
                + (common ? ", searched again beside the other pieces" : ""));
          }
          throw new Refused("a piece does not fit the map as it now is: " + misfit);
        }
        lay(pieces.get(n), r.layer, steps);
        laid.add(pieces.get(n));
        checkTouched("after laying piece " + n + " (wire " + pieces.get(n).wireId + ") in commit of " + conn.wireId);
      }
      settled = mark();
      for (List<Site> here : made.values()) {
        for (int i = 0; i < layers.size(); i++) {
          Layer l = layers.get(i);
          Sites.legalise(l.pmap, l.state, here.get(i));
          checkTouched("after settling via " + here.get(i).pad + " on layer " + i + " in commit of " + conn.wireId);
        }
      }
      for (List<Site> here : made.values()) {
        for (int i = 0; i < layers.size(); i++) {
          Layer l = layers.get(i);
          for (int e : here.get(i).spokes) {
            if (l.state.overflow(e) != 0) {
              Refusal said = null;
              if (refusals != null) { // (the gate goes with the via: what it lay between is kept)
                Site site = here.get(i);
                int u = l.pmap.edgeV[2 * e];
                int v = l.pmap.edgeV[2 * e + 1];
                boolean first = false;
                for (int p : site.verts) {
                  first |= p == u;
                }
                said =
                    new Refusal(
                        "no room beside the via",
                        site.centre,
                        i,
                        first ? v : u,
                        l.state.gateOrder.get(e).toArray());
              }
              throw new Refused("a gate beside the via would be over-full", said);
            }
          }
        }
      }
      if (within != null && !within.test(pieces)) {
        throw new Refused("not what was asked for");
      }
    } catch (Refused | IllegalArgumentException ex) {
      if (PlanarMap.TRACK && !(ex instanceof Refused)) {
        took(ex);
      }
      if (refusals != null) {
        refusals.add(
            ex instanceof Refused r && r.said != null
                ? r.said
                : new Refusal(String.valueOf(ex.getMessage()), null, -1, -1, new int[0]));
      }
      // Take everything out again, in the reverse of the order it went in: the settling of the
      // sites' edges, then each piece and the site made for it.
      unlay(settled, laid, before, routes.size());
      mapsChanged();
      return false;
    }
    mapsChanged();
    nextWire += pieces.size();
    nextPad += newCount;
    for (Connection piece : pieces) {
      double[] a = padCentre(piece.src);
      double[] b = padCentre(piece.dst);
      piece.airLen = Geo.hypot(a[0] - b[0], a[1] - b[1]);
      conns.put(piece.wireId, piece);
      laid(piece);
    }
    // The vias it ends pieces on, made for it or there already: they stay while any trace is on
    // them.
    int[] ids = new int[pieces.size()];
    for (int i = 0; i < ids.length; i++) {
      ids[i] = pieces.get(i).wireId;
    }
    IntList on = new IntList();
    for (int i = 1; i < pads.length - 1; i++) {
      if (layers.get(0).pmap.sites.containsKey(pads[i])) {
        on.add(pads[i]);
      }
    }
    conn.pieces = ids;
    conn.sites = on.toArray();
    waiting(conn, false);
    if (trail != null) {
      List<int[]> settledNow = settled;
      trail.add(
          () -> {
            for (Connection piece : pieces) {
              layers.get(piece.layer).paths.remove(piece.wireId);
              conns.remove(piece.wireId);
            }
            List<Set<Integer>> back = null;
            if (X_PATHS) {
              back = new ArrayList<>();
              for (int i = 0; i < layers.size(); i++) {
                back.add(new TreeSet<>());
              }
            }
            unlay(settledNow, laid, before, routes.size(), back);
            mapsChanged();
            if (back != null) {
              for (int i = 0; i < layers.size(); i++) {
                Layer layer = layers.get(i);
                for (int w : back.get(i)) {
                  List<Step> steps = layer.state.wirePath.get(w);
                  if (steps != null && layer.paths.containsKey(w)) {
                    layer.paths.put(w, Runs.pathFromSteps(layer.pmap, steps));
                  }
                }
              }
            }
            conn.pieces = new int[0];
            conn.sites = new int[0];
            nextWire = nextsWire;
            nextPad = nextsPad;
            waiting(conn, true);
          });
    }
    return true;
  }

  /**
   * Takes out what went in, in the reverse of the order it went in: the settling of the sites'
   * edges, then each piece and the site made for it.
   */
  private void unlay(
      List<int[]> settled, List<Connection> laid, Map<Integer, List<int[]>> before, int count) {
    unlay(settled, laid, before, count, null);
  }

  /** {@code moved}: as {@link #backTo(List, List)}. */
  private void unlay(
      List<int[]> settled, List<Connection> laid, Map<Integer, List<int[]>> before, int count,
      List<Set<Integer>> moved) {
    if (settled != null) {
      backTo(settled, moved);
    }
    for (int n = count - 1; n >= 0; n--) {
      if (n < laid.size()) {
        layers.get(laid.get(n).layer).state.remove(laid.get(n).wireId);
      }
      if (before.containsKey(n)) {
        backTo(before.get(n), moved);
      }
    }
  }

  private static final boolean CHECK = Boolean.getBoolean("we.check");

  private static final java.util.concurrent.atomic.AtomicBoolean TOLD = new java.util.concurrent.atomic.AtomicBoolean();

  /** Counts the checks of {@link #checkTouched}, to say how far a run had got. */
  private long checked;

  /**
   * Debug (-Dwe.check.vias): after every change {@link #checkTouched} sees, two vias of different
   * nets closer than their clearance are printed once, with the change that brought them there.
   */
  public static final boolean CHECK_VIAS = Boolean.getBoolean("we.check.vias");

  /**
   * A plan's new vias keep {@code rules.holeToHole} between their holes ({@code
   * -Dwe.t9.ownVias=false}: the old way, unchecked; on the mainboard one route went down and up
   * again with its two vias 0.176 mm apart, the holes overlapping).
   */
  public static final boolean OWN_VIAS = !"false".equals(System.getProperty("we.t9.ownVias"));

  private final Set<String> viaToldPairs = new HashSet<>();

  public void checkVias(String when) {
    record V(int pad, int net, double x, double y, double r, String what) {}
    List<V> vs = new ArrayList<>();
    for (Site s : layers.get(0).pmap.sites.values()) {
      if (s.active()) {
        vs.add(new V(s.pad, s.net, s.centre[0], s.centre[1], board.rules.viaDiameter(s.net) / 2.0, "site"));
      }
    }
    for (Pad p : board.pads) {
      if (p.isVia) {
        double[] c = p.centre();
        vs.add(new V(p.padId, p.netId, c[0], c[1], p.radius != null ? p.radius : board.rules.viaDiameter(p.netId) / 2.0, "fixed"));
      }
    }
    vs.sort((a, b) -> Double.compare(a.x(), b.x()));
    for (int i = 0; i < vs.size(); i++) {
      V a = vs.get(i);
      for (int j = i + 1; j < vs.size() && vs.get(j).x() - a.x() < 2.0; j++) {
        V b = vs.get(j);
        double gap;
        double want;
        if (a.net() == b.net()) {
          // of one net: the holes keep rules.holeToHole apart
          gap = Geo.hypot(a.x() - b.x(), a.y() - b.y()) - (board.rules.viaDrill(a.net()) + board.rules.viaDrill(b.net())) / 2.0;
          want = board.rules.holeToHole;
        } else {
          gap = Geo.hypot(a.x() - b.x(), a.y() - b.y()) - a.r() - b.r();
          want = Math.max(board.rules.clearance(a.net()), board.rules.clearance(b.net()));
        }
        if (gap < want - 0.005) {
          String key = Math.min(a.pad(), b.pad()) + "/" + Math.max(a.pad(), b.pad());
          if (viaToldPairs.add(key)) {
            System.err.printf(
                Locale.ROOT,
                "via-check variant %d %s: %s pad %d net %d (%.4f, %.4f) and %s pad %d net %d (%.4f, %.4f): gap %.4f, want %.4f%n",
                variant, when, a.what(), a.pad(), a.net(), a.x(), a.y(), b.what(), b.pad(), b.net(), b.x(), b.y(), gap, want);
          }
        }
      }
    }
  }

  /**
   * With {@code -Dwe.check.local=true}: the wires on every edge changed since the last call, and
   * those put in since, must still agree with the map; throws, saying after what, if one does not.
   */
  public void checkTouched(String when) {
    if (CHECK_VIAS) {
      checkVias(when);
    }
    if (!PlanarMap.TRACK) {
      return;
    }
    checked++;
    for (int i = 0; i < layers.size(); i++) {
      TopoState state = layers.get(i).state;
      PlanarMap pmap = layers.get(i).pmap;
      TreeSet<Integer> wires = new TreeSet<>(state.fresh);
      for (int e : pmap.touched) {
        if (e < state.gateOrder.size()) {
          for (int w : state.gateOrder.get(e).toArray()) {
            wires.add(w);
          }
        }
      }
      for (int w : wires) {
        if (state.wirePath.containsKey(w)) {
          String wrong = state.inconsistency(w);
          if (wrong != null) {
            throw new IllegalStateException(
                "check " + checked + ", " + when + ", layer " + i + ": " + wrong);
          }
        }
      }
      if (!wires.isEmpty() && !TOLD.getAndSet(true)) {
        System.err.println("local state check on: " + wires.size() + " wires checked at " + when);
      }
      state.fresh.clear();
      pmap.touched.clear();
    }
  }

  /** With {@code -Dwe.check=true}: throws if any layer's state has come apart from its map. */
  public void checkState(String when) {
    if (!CHECK) {
      return;
    }
    for (int i = 0; i < layers.size(); i++) {
      String wrong = layers.get(i).state.inconsistency();
      if (wrong != null) {
        throw new IllegalStateException(when + ", layer " + i + ": " + wrong);
      }
    }
  }

  /** From here on, every {@code commit} notes how to take it out again ({@link #undo}). */
  public void record() {
    trail = new ArrayList<>();
  }

  /**
   * Takes out every commit since {@link #record}, last first, exactly: the state and the maps are
   * as they were before it. (What was lifted before is then put back by {@link #putBack}.)
   */
  public void undo() {
    List<Runnable> t = trail;
    trail = null;
    for (int i = t.size() - 1; i >= 0; i--) {
      t.get(i).run();
    }    checkState("after undo");
    checkTouched("after undo");
  }

  /**
   * Removes the connection this wire belongs to: all its pieces, and from the maps the vias no
   * other connection has a trace on. The barrier is not updated (append-only); rebuild it per
   * round.
   */
  public void rip(int wireId) {
    checkState("before rip of " + wireId);
    checkTouched("before rip of " + wireId);
    Connection conn = conns.get(wireId);
    if (conn.parent != null) {
      conn = conns.get(conn.parent);
    }
    int[] wires = conn.pieces.length > 0 ? conn.pieces : new int[] {conn.wireId};
    for (int w : wires) {
      Layer layer = layers.get(conns.get(w).layer);
      layer.state.remove(w);
      if (layer.paths.remove(w) == null) {
        throw new IllegalStateException("wire " + w + " has no path");
      }
      if (w != conn.wireId) {
        conns.remove(w);
      }
    }
    for (int pad : conn.sites) {
      List<Layer> on = new ArrayList<>();
      for (Layer layer : layers) {
        if (layer.pmap.sites.containsKey(pad)) {
          on.add(layer);
        }
      }
      boolean busy = false;
      for (Layer layer : on) {
        for (int e : layer.pmap.sites.get(pad).hole) {
          if (!layer.state.gateOrder.get(e).isEmpty()) {
            busy = true;
          }
        }
      }
      if (busy) {
        continue; // a trace of another connection ends on it
      }
      for (Layer layer : on) {
        Site site = layer.pmap.sites.get(pad);
        Sites.setNet(layer.pmap, layer.state, site, -1);
        Sites.delete(layer.pmap, layer.state, site); // if it cannot be, it stays, asleep
      }
    }
    if (conn.sites.length > 0) {
      mapsChanged();
    }
    conn.layer = null;
    conn.pieces = new int[0];
    conn.sites = new int[0];
    checkState("after rip of " + wireId);
    checkTouched("after rip of " + wireId);
    waiting(conn, true);
  }

  /**
   * One piece of a lifted connection: the wire, its layer, and its steps with their present places.
   */
  public record LiftedPiece(Connection piece, int layer, List<Step> steps) {}

  /** A via of a lifted connection: its pad, net and keep-off. */
  public record LiftedVia(int pad, int net, double keep) {}

  /** What {@link #lift} returns and {@link #putBack} needs. */
  public record Lifted(
      List<LiftedPiece> pieces,
      Integer layer,
      int[] ofPieces,
      int[] ofSites,
      List<LiftedVia> vias,
      List<int[]> marks) {}

  /**
   * Takes a routed connection out ({@link #rip}) and returns what {@link #putBack} needs to have it
   * exactly as it was: its pieces with their places on every gate, its vias, and how far the maps'
   * logs had got.
   */
  public Lifted lift(Connection conn) {
    checkTouched("before lift of " + conn.wireId);
    List<LiftedPiece> pieces = new ArrayList<>();
    int[] wires = conn.pieces.length > 0 ? conn.pieces : new int[] {conn.wireId};
    for (int n = 0; n < wires.length; n++) {
      int w = wires[n];
      Connection piece = conns.get(w);
      TopoState state = layers.get(piece.layer).state;
      // Stored slots are those at insertion time; other wires have come and gone since, so read
      // the wire's present position on each gate: where it goes in once the pieces before it are
      // back, and not yet those after it.
      Set<Integer> later = new HashSet<>();
      for (int k = n + 1; k < wires.length; k++) {
        later.add(wires[k]);
      }
      List<Step> steps = new ArrayList<>();
      for (Step s : state.wirePath.get(w)) {
        IntList row = state.gateOrder.get(s.edge());
        int at = row.index(w);
        int slot = 0;
        for (int i = 0; i < at; i++) {
          if (!later.contains(row.get(i))) {
            slot++;
          }
        }
        steps.add(new Step(s.edge(), s.tri(), s.corner(), slot));
      }
      pieces.add(new LiftedPiece(piece, piece.layer, steps));
    }
    Map<Integer, Site> site = layers.get(0).pmap.sites;
    List<LiftedVia> vias = new ArrayList<>();
    for (int pad : conn.sites) {
      vias.add(new LiftedVia(pad, site.get(pad).net, site.get(pad).keep));
    }
    Lifted saved = new Lifted(pieces, conn.layer, conn.pieces, conn.sites, vias, mark());
    rip(conn.wireId);
    return saved;
  }

  /**
   * Undoes {@link #lift}: the connection, its vias and every other wire are as they were. Nothing
   * may have been put in since (searching is fine).
   */
  public void putBack(Connection conn, Lifted saved) {
    for (int i = 0; i < layers.size(); i++) {
      Layer layer = layers.get(i);
      int[] mark = saved.marks().get(i);
      for (int w : Sites.undo(layer.pmap, layer.state, mark[0], mark[1])) {
        List<Step> steps = layer.state.wirePath.get(w);
        if (steps != null) {
          layer.paths.put(w, Runs.pathFromSteps(layer.pmap, steps));
        }
      }
      layer.pmap.movedWires.clear();
    }
    for (LiftedPiece lp : saved.pieces()) {
      Connection piece = lp.piece();
      conns.put(piece.wireId, piece);
      piece.layer = lp.layer();
      Layer layer = layers.get(lp.layer());
      layer.state.insert(piece.wireId, lp.steps(), piece.weight, piece.netId);
      layer.paths.put(piece.wireId, Runs.pathFromSteps(layer.pmap, lp.steps()));
    }
    for (LiftedVia v : saved.vias()) {
      for (Layer layer : layers) {
        Sites.setNet(layer.pmap, layer.state, layer.pmap.sites.get(v.pad()), v.net(), v.keep());
      }
    }
    conn.layer = saved.layer();
    conn.pieces = saved.ofPieces();
    conn.sites = saved.ofSites();
    waiting(conn, false);
    checkTouched("after putBack of " + conn.wireId);
  }

  private void weld(Layer layer, Connection conn, GatePath path) {
    PlanarMap pmap = layer.pmap;
    TopoState state = layer.state;
    layer.barrier.weld(pmap.padObs.get(conn.src), pmap.padObs.get(conn.dst), path);
    for (int g : path.gates) {
      if (pmap.edgeKind[g] == PlanarMap.GATE && state.full(g)) {
        int u = pmap.edgeV[2 * g];
        int v = pmap.edgeV[2 * g + 1];
        layer.barrier.weld(pmap.vObs[u], pmap.vObs[v], g);
      }
    }
  }

  public void rebuildBarrier() {
    for (Layer layer : layers) {
      Sites.journal(layer.state).clear(); // nothing looks back past a round
      layer.barrier = new Barrier();
      for (var e : layer.paths.entrySet()) {
        weld(layer, conns.get(e.getKey()), e.getValue());
      }
    }
  }

  // ---- snapshots ----

  /** A via's net and keep-off. */
  public record ViaNet(int net, double keep) {}

  /** A connection routed in pieces: its pieces, its vias and the ends of each piece. */
  public record InPieces(int[] pieces, int[] sites, List<int[]> ends) {}

  /** What {@link #snapshot} takes. */
  public record Snapshot(
      List<TopoState.Snapshot> states,
      List<double[][]> caps,
      List<Integer> logs,
      Map<Integer, ViaNet> vias,
      Map<Integer, InPieces> pieces,
      int nextWire,
      int nextPad) {}

  /**
   * The routing as it stands: the states, how far each map's log of via sites had got, which sites
   * are vias of which net, and the connections that are routed in pieces.
   */
  public Snapshot snapshot() {
    List<TopoState.Snapshot> states = new ArrayList<>();
    List<double[][]> caps = new ArrayList<>();
    List<Integer> logs = new ArrayList<>();
    for (Layer layer : layers) {
      states.add(layer.state.snapshot());
      caps.add(new double[][] {layer.state.cap.clone(), layer.state.hist.clone()});
      logs.add(Sites.log(layer.pmap).size());
    }
    Map<Integer, ViaNet> vias = new LinkedHashMap<>();
    for (Site s : layers.get(0).pmap.sites.values()) {
      if (s.active()) {
        vias.put(s.pad, new ViaNet(s.net, s.keep));
      }
    }
    Map<Integer, InPieces> pieces = new LinkedHashMap<>();
    for (var e : conns.entrySet()) {
      Connection c = e.getValue();
      if (c.pieces.length > 0) {
        List<int[]> ends = new ArrayList<>();
        for (int p : c.pieces) {
          ends.add(new int[] {conns.get(p).src, conns.get(p).dst});
        }
        pieces.put(e.getKey(), new InPieces(c.pieces, c.sites, ends));
      }
    }
    return new Snapshot(states, caps, logs, vias, pieces, nextWire, nextPad);
  }

  public void restore(Snapshot snap) {
    restore(snap, null);
  }

  /**
   * Restore every layer and recompute everything derived from the states. The maps are taken back
   * to where they were (sites made since are removed, sites deleted since are put back). {@code
   * logs}, per layer, are log entries to do again first: those of another copy of the maps, on
   * which the snapshot was taken.
   */
  public void restore(Snapshot snap, List<List<Sites.LogEntry>> logs) {
    for (int i = 0; i < layers.size(); i++) {
      Layer layer = layers.get(i);
      if (logs != null) {
        List<Sites.LogEntry> more = logs.get(i);
        Sites.replay(
            layer.pmap,
            more.subList(Math.min(Sites.log(layer.pmap).size(), more.size()), more.size()));
      }
      Sites.rewind(layer.pmap, snap.logs().get(i));
      layer.pmap.movedWires.clear();
      Sites.journal(layer.state).clear();
      layer.state.restore(snap.states().get(i));
      layer.state.cap = snap.caps().get(i)[0].clone();
      layer.state.hist = snap.caps().get(i)[1].clone();
      layer.state
          .resize(); // the map's tables may have grown since the snapshot (they never shrink)
      Sites.clearFree(layer.pmap, layer.state);
      for (Site site : layer.pmap.sites.values()) {
        ViaNet v = snap.vias().getOrDefault(site.pad, new ViaNet(-1, 0.0));
        if (X_RESTORE && site.net != v.net()) {
          layer.pmap.changes++;
        }
        site.net = v.net();
        site.keep = v.keep();
        layer.pmap.padNet.put(site.pad, site.net);
      }
      layer.paths = new LinkedHashMap<>();
      for (var e : layer.state.wirePath.entrySet()) {
        layer.paths.put(e.getKey(), Runs.pathFromSteps(layer.pmap, e.getValue()));
      }
      layer.demand = new double[layer.pmap.numEdges];
      Map<Integer, Set<Integer>> air = new HashMap<>();
      for (int g : layer.airIndex.keySet()) {
        air.put(g, new TreeSet<>());
      }
      layer.airIndex = air;
    }
    Map<Integer, Connection> kept = new LinkedHashMap<>();
    for (var e : conns.entrySet()) {
      if (e.getValue().parent == null) {
        kept.put(e.getKey(), e.getValue());
      }
    }
    conns = kept;
    nextWire = snap.nextWire();
    nextPad = snap.nextPad();
    for (Connection c : new ArrayList<>(conns.values())) {
      InPieces ip = snap.pieces().get(c.wireId);
      c.pieces = ip == null ? new int[0] : ip.pieces();
      c.sites = ip == null ? new int[0] : ip.sites();
      if (ip != null) {
        for (int k = 0; k < c.pieces.length; k++) {
          int w = c.pieces[k];
          int src = ip.ends().get(k)[0];
          int dst = ip.ends().get(k)[1];
          Connection p = new Connection(w, c.netId, src, dst);
          p.weight = c.weight;
          p.parent = c.wireId;
          double[] a = padCentre(src);
          double[] b = padCentre(dst);
          p.airLen = Geo.hypot(a[0] - b[0], a[1] - b[1]);
          conns.put(w, p);
        }
      }
    }
    for (Connection c : conns.values()) {
      c.layer = null;
      for (Layer l : layers) {
        if (l.state.wirePath.containsKey(c.wireId)) {
          c.layer = l.index;
          break;
        }
      }
    }
    unrouted = new LinkedHashSet<>();
    for (Connection c : conns.values()) {
      if (c.parent == null && !c.routed()) {
        waiting(c, true);
      }
    }
    rebuildBarrier();
  }

  // ---- progress ----

  public void report(String phase) {
    report(phase, 0.0, 1.0, Map.of());
  }

  public void report(String phase, double done, double total) {
    report(phase, done, total, Map.of());
  }

  /**
   * Says where the work stands. {@code more} goes to the live events only: what an estimate of the
   * time left needs ({@code ProgressEstimate}). Throws {@link Parallel.Stopped} once this variant's
   * result is no longer wanted.
   */
  public void report(String phase, double done, double total, Map<String, Object> more) {
    if (stop != null && stop.isSet()) {
      throw new Parallel.Stopped();
    }
    if (progress != null) {
      progress.report(phase, done, total);
    }
    if (events != null) {
      Map<String, Object> e = new LinkedHashMap<>();
      e.put("type", "progress");
      e.put("pass", passIndex);
      e.put("variant", variant);
      e.put("phase", phase);
      e.put("done", done);
      e.put("total", total);
      e.putAll(more);
      events.send(e);
      emitSnapshot();
    }
  }

  public void emitSnapshot() {
    emitSnapshot(false, null);
  }

  /**
   * Sends the front end a picture of the routing as it stands: every wire as a rough polyline
   * through the middles of the gates it crosses (or, once geometry exists, the real {@code lines}),
   * with a few numbers. At most a couple a second unless forced.
   */
  public void emitSnapshot(boolean force, Map<Integer, List<double[]>> lines) {
    if (events == null) {
      return;
    }
    double now = System.nanoTime() / 1e9;
    if (!force && now - lastSnapshot < 0.4) {
      return;
    }
    lastSnapshot = now;
    List<int[]> wires = new ArrayList<>();
    List<List<double[]>> shapes = new ArrayList<>();
    for (Layer layer : layers) {
      for (var e : layer.paths.entrySet()) {
        int w = e.getKey();
        Connection conn = conns.get(w);
        List<double[]> pts;
        if (lines != null) {
          if (!lines.containsKey(w)) {
            continue; // not drawn: it would be a second trace (router._redundant)
          }
          pts = lines.get(w);
        } else {
          pts = new ArrayList<>();
          pts.add(layer.pmap.padCentre.get(conn.src));
          for (int g : e.getValue().gates) {
            pts.add(new double[] {layer.pmap.edgeMid[2 * g], layer.pmap.edgeMid[2 * g + 1]});
          }
          pts.add(layer.pmap.padCentre.get(conn.dst));
        }
        if (pts.size() > 1) {
          wires.add(new int[] {layer.index, conn.netId});
          shapes.add(pts);
        }
      }
    }
    // A picture needs far fewer points than a route has gates (or an arc has steps): drop those
    // that move the line by less than can be seen.
    List<List<double[]>> thinned =
        thin(shapes, lines != null ? DRAWN : ROUGH * board.rules.pitch());
    List<Events.Wire> out = new ArrayList<>();
    for (int i = 0; i < wires.size(); i++) {
      out.add(new Events.Wire(wires.get(i)[0], wires.get(i)[1], thinned.get(i)));
    }
    int total = 0;
    for (Connection c : conns.values()) {
      if (c.parent == null && c.escapeOf == null && !c.plane) {
        total++;
      }
    }
    List<double[][]> open = new ArrayList<>();
    for (int w : unrouted) {
      open.add(new double[][] {padCentre(conns.get(w).src), padCentre(conns.get(w).dst)});
    }
    List<double[]> vias = new ArrayList<>();
    for (Pad p : board.pads) {
      if (p.isVia) {
        vias.add(p.centre());
      }
    }
    for (Site s : layers.get(0).pmap.sites.values()) {
      if (s.active()) {
        vias.add(s.centre);
      }
    }
    int overflow = 0;
    Map<String, Object> perLayer = new LinkedHashMap<>();
    for (Layer l : layers) {
      overflow += l.state.overflowedGates().size();
      perLayer.put(l.name, l.paths.size());
    }
    Map<String, Object> e = new LinkedHashMap<>();
    e.put("type", "snapshot");
    e.put("pass", passIndex);
    e.put("variant", variant);
    e.put("final", lines != null);
    e.put("wires", out);
    e.put("open", open);
    e.put("vias", vias);
    e.put("routed", total - unrouted.size());
    e.put("total", total);
    e.put("overflow", overflow);
    e.put("rounds", rounds);
    e.put("length", estimatedLength());
    e.put("per_layer", perLayer);
    events.send(e);
  }

  /**
   * The polylines with the points left out that matter less than {@code tolerance} (for drawing
   * only): Douglas and Peucker's simplification, each line by itself, coordinates rounded to 3
   * decimals.
   */
  public static List<List<double[]>> thin(List<List<double[]>> lines, double tolerance) {
    List<List<double[]>> out = new ArrayList<>();
    for (List<double[]> line : lines) {
      Coordinate[] cs = new Coordinate[line.size()];
      for (int i = 0; i < cs.length; i++) {
        cs[i] = new Coordinate(line.get(i)[0], line.get(i)[1]);
      }
      Geometry g = DouglasPeuckerSimplifier.simplify(Geo.F.createLineString(cs), tolerance);
      List<double[]> pts = new ArrayList<>();
      for (Coordinate c : g.getCoordinates()) {
        pts.add(new double[] {Num.round(c.x, 3), Num.round(c.y, 3)});
      }
      out.add(pts);
    }
    return out;
  }

  // ---- metrics ----

  public int violations() {
    int n = unrouted.size();
    for (Layer l : layers) {
      for (int e : l.state.overflowedGates()) {
        n += l.state.overflow(e);
      }
    }
    return n;
  }

  public static double wireCopper(Layer layer, int w) {
    return wireCopper(layer, w, false);
  }

  /**
   * The copper one wire adds to its net's: its length through the middles of its gates, of which a
   * stretch beside another wire of its net counts as the search counts it ({@link Kernel#RIDE}):
   * next to nothing, for there it is the same trace. {@code first}: only beside a wire that came
   * before it (a lower id), so that over all wires a shared trunk is counted once.
   */
  public static double wireCopper(Layer layer, int w, boolean first) {
    double[] mids = layer.pmap.edgeMid;
    List<IntList> order = layer.state.gateOrder;
    Map<Integer, Integer> nets = layer.state.net;
    int net = nets.getOrDefault(w, -1);
    double total = 0.0;
    int last = -1;
    boolean rode = false;
    for (Step s : layer.state.wirePath.get(w)) {
      int e = s.edge();
      IntList row = order.get(e);
      int i = row.index(w);
      boolean rides = false;
      if (net >= 0) {
        for (int k = Math.max(i - 1, 0); k < Math.min(i + 2, row.size()); k++) {
          int x = row.get(k);
          if (x != w && nets.getOrDefault(x, -1) == net && (x < w || !first)) {
            rides = true;
            break;
          }
        }
      }
      if (last >= 0) {
        total +=
            Geo.hypot(mids[2 * last] - mids[2 * e], mids[2 * last + 1] - mids[2 * e + 1])
                * (rides && rode ? Kernel.RIDE : 1.0);
      }
      last = e;
      rode = rides;
    }
    return total;
  }

  /** {@link #wireCopper} of every routed connection, its pieces together. */
  public Map<Integer, Double> copper() {
    Map<Integer, Double> out = new LinkedHashMap<>();
    for (Layer layer : layers) {
      for (int w : layer.state.wirePath.keySet()) {
        int whole = conns.get(w).whole();
        out.put(whole, out.getOrDefault(whole, 0.0) + wireCopper(layer, w));
      }
    }
    return out;
  }

  /**
   * The copper of the routing as it stands, through the middles of the gates; a trunk wires of one
   * net share is counted once.
   */
  public double estimatedLength() {
    double s = 0.0;
    for (Layer layer : layers) {
      for (int w : layer.state.wirePath.keySet()) {
        s += wireCopper(layer, w, true);
      }
    }
    return s;
  }
}
