package to.etc.rr.topo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pad;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.IntList;
import to.etc.rr.geom.Capacity;
import to.etc.rr.geom.Exits;
import to.etc.rr.geom.FreeSpace;
import to.etc.rr.geom.Inflate;
import to.etc.rr.geom.Triangulate;

/**
 * The planar map of one layer.
 *
 * <p>Built once. The only thing that changes it afterwards is the creation of via sites ({@code
 * topo.Sites}), which appends to it ({@link #appendRoom}).
 *
 * <p>Each table is one flat array, with room to grow: {@code numVertices}, {@code numEdges} and
 * {@code numTriangles} say how much of it is in use. Per triangle 3 entries ({@code
 * triV[3*t+k]}), per edge 2 ({@code edgeV[2*e+i]}), per vertex 1. A table is replaced by a larger
 * one when the map grows, so code must not hold on to an array across the creation of a site.
 */
public final class PlanarMap {
  public static final int GATE = 0;
  public static final int WALL_EDGE = 1;
  public static final int TERMINAL = 2;

  public int numVertices;
  public int numEdges;
  public int numTriangles;

  /** [T][3] vertex ids, CCW. */
  public int[] triV;

  /** [T][3] neighbour across the edge opposite local vertex i (-1 = wall). */
  public int[] triN;

  /** [T][3] edge id of the edge opposite local vertex i. */
  public int[] triE;

  /** [T][2] centroid. */
  public double[] triCen;

  public double[] vx;
  public double[] vy;

  /** [V] obstacle id (0 = outline, -1 = free). */
  public int[] vObs;

  /**
   * Per vertex, the base width the fixed copper it stands on was grown for ({@code Inflate.Bases});
   * NaN: not known (a vertex of the board's edge, of a via site). Null without local rules.
   */
  public double[] vBase;

  /**
   * The base a via site's vertices are grown for: the board's base width ({@code
   * Locals.View.GROWN_SITES}); NaN: not known, the place's own base counts.
   */
  public double siteBase = Double.NaN;

  /** [E][2] endpoints (u, v), u &lt; v. */
  public int[] edgeV;

  /** [E][2] incident triangles; boundary edges hold theirs in column 0. */
  public int[] edgeT;

  public double[] edgeLen;

  /** [E][2]. */
  public double[] edgeMid;

  public int[] edgeCap;

  /** 0 = gate, 1 = wall, 2 = pad terminal. */
  public int[] edgeKind;

  /** Owning pad id for terminals, else -1. */
  public int[] edgeOwner;

  /** [E] width estimate behind edgeCap. */
  public double[] edgeWidth;

  /**
   * Where local rules hold ({@code board.Locals}), the answers about places that scale a gate's
   * capacity ({@link #capacity}); null without.
   */
  public Locals.View view;

  /**
   * [E] where local rules hold, else null: the gate's mix, the row of {@link #mixes} that says how
   * much of its weight a wire of each kind of net puts on the gate ({@link Locals.View#shares}). 0:
   * the whole weight, whatever the net. Set whenever a gate's ends are ({@link #place}).
   */
  public int[] edgeMix;

  /** The distinct mixes of the map's gates, each by kind of net; row 0 is null (every share 1). */
  private List<double[]> mixes = new ArrayList<>();

  /** [kind][mix]: {@link #mixes} by kind, for the search (a row is replaced when a mix is added). */
  private double[][] kindShare;

  public Map<Integer, double[]> padCentre = new LinkedHashMap<>();

  /**
   * Where traces end on a pad whose centre lies in a keepout, if not at its centre ({@link
   * Exits#anchors}). {@link #padCentre} stays where the pad is (airwires, the search's estimates);
   * a trace ends at {@link #padEnd}.
   */
  public Map<Integer, double[]> padAnchor = new LinkedHashMap<>();

  public Map<Integer, Integer> padNet = new LinkedHashMap<>();

  /** Boundary neighbours of a vertex: {previous, next}. */
  public Map<Integer, int[]> vNbr = new LinkedHashMap<>();

  public FreeSpace freeSpace;

  /** Base trace width + clearance. */
  public double pitch = 1.0;

  /**
   * mm: how far inside the rule the map's grown copper stands ({@code Rules.mapOpen}; 0 unless
   * {@code Rules.AT_RULE}). A gate's capacity is counted without it ({@link #atRule}).
   */
  public double open = 0.0;

  /** mm: how much less than the clearance, the margin in it, the map's copper is grown ({@code Rules.mapShift}). */
  public double shift = 0.0;

  /**
   * mm: what a gate may be short of the rule and still count as at it: the resolution a board is
   * read at and a session written at (0.1 um; {@code Drc.GRID} is the same for a drawn trace). A
   * passage laid out exactly at the rule is that much short as often as not (ulx3s: four gaps on
   * B.Cu 0.1 um short), and the map's own vertices are snapped to a nanometre.
   */
  public static final double SNAP = 1e-4;

  public int layer;

  // ---- derived (worked out by derive()) ----

  /** Pad id -> its terminal edges, in edge order. */
  public Map<Integer, List<Integer>> padEdges = new LinkedHashMap<>();

  /** Heuristic radius per pad. */
  public Map<Integer, Double> padRadius = new LinkedHashMap<>();

  /** Obstacle group per pad. */
  public Map<Integer, Integer> padObs = new LinkedHashMap<>();

  /** Terminal edges touching each vertex (used by realisation keep-away). */
  public Map<Integer, List<Integer>> vertexTerminals = new LinkedHashMap<>();

  /** Via sites by pad id ({@code topo.Sites}). */
  public Map<Integer, Site> sites = new LinkedHashMap<>();

  /** The site each hole vertex belongs to. */
  public Map<Integer, Site> siteOfVertex = new LinkedHashMap<>();

  /**
   * Pad edge -> the part of it {from, to} (mm from its u end) a trace may leave through ({@link
   * Exits}).
   */
  public Map<Integer, double[]> exitWindow = new LinkedHashMap<>();

  // ---- transitions ----

  /** Fields per transition in {@link #tr}. */
  public static final int TR = 6;

  /** Per half-edge: how many transitions (0 to 2). */
  public int[] trN;

  /**
   * Per half-edge, its (up to two) transitions side by side: {@code tr[(2*h + j) * TR + f]}: exit
   * edge b, next half-edge (-1 at a boundary), triangle, corner local index, corner is u-end of e
   * (1/0), corner is u-end of b (1/0).
   */
  public int[] tr;

  /**
   * T24, the layer rule ({@code Router.PLANE_DEAR}; 1: none): what a millimetre of trace on this
   * layer counts in a search, for every net but those in {@link #dearFree}. A layer that carries a
   * plane net's only pour is the last choice for other nets' traces: each cuts the fill.
   */
  public double dear = 1.0;

  /** The nets a search on this layer counts at its plain length: the planes that are poured here. */
  public Set<Integer> dearFree = Set.of();

  /**
   * T26, a direction per layer ({@code Router.LAYER_DIR}; -1: none): 0 across (x), 1 up and down
   * (y). A step of a search on this layer costs {@link #dirK} times its move across that
   * direction on top of its length.
   */
  public int dirAxis = -1;

  /** What a millimetre moved across this layer's direction costs on top of its length. */
  public double dirK = 0.0;

  /** Midpoint-to-midpoint length of each transition, {@code trLen[2*h + j]}. */
  public double[] trLen;

  /** Edges changed since the transitions were last brought up to date. */
  public Set<Integer> stale = new HashSet<>();

  /** With {@code -Dwe.check.local=true}: edges changed since the wires on them were last checked. */
  public static final boolean TRACK = Boolean.getBoolean("we.check.local");

  public Set<Integer> touched = new HashSet<>();

  /** Triangles changed since the grid for locating points was filled. */
  public boolean moved = true;

  /** Counts the changes made to the map since it was built. */
  public int changes;

  /** Per edge: {@code changes} when it, or a triangle at it, last changed. */
  public long[] edgeChanged;

  /**
   * The edges changed since the grid for locating points last took them ({@code Paths.locate}),
   * while they are few; {@link #movedMany} once there are more than it is worth listing (the grid
   * then looks at every edge's {@link #edgeChanged}).
   */
  public final IntList movedEdges = new IntList();

  public boolean movedMany;

  /** How many changed edges are listed before {@link #movedMany} is set. */
  public static final int MOVED_LISTED = 4096;

  /**
   * Caches other modules attach to the map, each by its name.
   */
  public final Map<String, Object> attached = new LinkedHashMap<>();

  /**
   * Everything {@code topo.Sites} did to the map since it was built ({@code Sites.log}).
   */
  public List<Sites.LogEntry> siteLog = new ArrayList<>();

  /** Slots of the tables that hold no site at present ({@code Sites.freeSlots}). */
  public List<Sites.Slot> freeSlots = new ArrayList<>();

  /**
   * Wires whose paths a change to the map has rewritten since this was last emptied, in the order
   * they were moved.
   */
  public Set<Integer> movedWires = new LinkedHashSet<>();

  private PlanarMap() {}

  /**
   * A fully independent copy (for a worker thread, which changes its own copy).
   * Tables are cloned, maps and lists copied, and the sites copied with them: the copy's {@link
   * #sites}, {@link #siteOfVertex} and log point at its own {@link Site} objects. The free space's
   * geometries are shared (they are not changed; only its map of obstacle boundaries is, and that
   * is copied). Caches ({@link #attached}) are not copied: they are worked out again.
   */
  public PlanarMap copy() {
    PlanarMap m = new PlanarMap();
    m.numVertices = numVertices;
    m.numEdges = numEdges;
    m.numTriangles = numTriangles;
    m.triV = triV.clone();
    m.triN = triN.clone();
    m.triE = triE.clone();
    m.triCen = triCen.clone();
    m.vx = vx.clone();
    m.vy = vy.clone();
    m.vObs = vObs.clone();
    m.vBase = vBase == null ? null : vBase.clone();
    m.siteBase = siteBase;
    m.edgeV = edgeV.clone();
    m.edgeT = edgeT.clone();
    m.edgeLen = edgeLen.clone();
    m.edgeMid = edgeMid.clone();
    m.edgeCap = edgeCap.clone();
    m.edgeKind = edgeKind.clone();
    m.edgeOwner = edgeOwner.clone();
    m.edgeWidth = edgeWidth.clone();
    m.view = view;
    m.edgeMix = edgeMix == null ? null : edgeMix.clone();
    m.mixes = new ArrayList<>(mixes); // (a mix is never changed once made)
    if (kindShare != null) {
      m.kindShare = new double[kindShare.length][];
      for (int k = 0; k < kindShare.length; k++) {
        m.kindShare[k] = kindShare[k].clone();
      }
    }
    m.padCentre = copyArrays(padCentre);
    m.padAnchor = copyArrays(padAnchor);
    m.padNet = new LinkedHashMap<>(padNet);
    m.vNbr = new LinkedHashMap<>();
    for (var e : vNbr.entrySet()) {
      m.vNbr.put(e.getKey(), e.getValue().clone());
    }
    if (freeSpace != null) {
      m.freeSpace =
          new FreeSpace(freeSpace.free(), freeSpace.rings(), freeSpace.ringObs(), freeSpace.ringOwner(),
              new LinkedHashMap<>(freeSpace.obsGeom()), freeSpace.inflatedPads(), null);
    }
    m.pitch = pitch;
    m.open = open;
    m.shift = shift;
    m.layer = layer;
    m.padEdges = copyLists(padEdges);
    m.padRadius = new LinkedHashMap<>(padRadius);
    m.padObs = new LinkedHashMap<>(padObs);
    m.vertexTerminals = copyLists(vertexTerminals);
    m.exitWindow = copyArrays(exitWindow);
    m.trN = trN.clone();
    m.tr = tr.clone();
    m.trLen = trLen.clone();
    m.dear = dear;
    m.dearFree = dearFree;
    m.dirAxis = dirAxis;
    m.dirK = dirK;
    m.stale = new HashSet<>(stale);
    m.moved = moved;
    m.changes = changes;
    m.edgeChanged = edgeChanged.clone();
    m.movedMany = true; // (its grid is made afresh)
    // The sites, each once, wherever they are referred to.
    Map<Site, Site> twin = new IdentityHashMap<>();
    Function<Site, Site> of = s -> twin.computeIfAbsent(s, Site::copy);
    m.sites = new LinkedHashMap<>();
    for (var e : sites.entrySet()) {
      m.sites.put(e.getKey(), of.apply(e.getValue()));
    }
    m.siteOfVertex = new LinkedHashMap<>();
    for (var e : siteOfVertex.entrySet()) {
      m.siteOfVertex.put(e.getKey(), of.apply(e.getValue()));
    }
    m.siteLog = new ArrayList<>(siteLog.size());
    for (Sites.LogEntry entry : siteLog) {
      if (entry instanceof Sites.DeleteEntry d) {
        entry =
            new Sites.DeleteEntry(of.apply(d.site()), d.slot(), d.spokes(), d.holeXy(), d.edges(), d.tris(),
                d.outer(), d.nbrs(), d.claimed(), d.gained());
      }
      m.siteLog.add(entry); // (entries are not changed once logged)
    }
    m.freeSlots = new ArrayList<>(freeSlots);
    m.movedWires = new LinkedHashSet<>(movedWires);
    return m;
  }

  private static <K> Map<K, double[]> copyArrays(Map<K, double[]> in) {
    Map<K, double[]> out = new LinkedHashMap<>();
    for (var e : in.entrySet()) {
      out.put(e.getKey(), e.getValue().clone());
    }
    return out;
  }

  private static <K> Map<K, List<Integer>> copyLists(Map<K, List<Integer>> in) {
    Map<K, List<Integer>> out = new LinkedHashMap<>();
    for (var e : in.entrySet()) {
      out.put(e.getKey(), new ArrayList<>(e.getValue()));
    }
    return out;
  }

  // ---- accessors ----

  public int edgeU(int e) {
    return edgeV[2 * e];
  }

  public int edgeVv(int e) {
    return edgeV[2 * e + 1];
  }

  public int triVertex(int t, int k) {
    return triV[3 * t + k];
  }

  public int triEdge(int t, int k) {
    return triE[3 * t + k];
  }

  /** The local index of edge e in triangle t, or -1. */
  public int localEdge(int t, int e) {
    for (int k = 0; k < 3; k++) {
      if (triE[3 * t + k] == e) {
        return k;
      }
    }
    return -1;
  }

  /** The local index of vertex v in triangle t, or -1. */
  public int localVertex(int t, int v) {
    for (int k = 0; k < 3; k++) {
      if (triV[3 * t + k] == v) {
        return k;
      }
    }
    return -1;
  }

  /** Where a trace ends on {@code pad} on this layer: its anchor, else its centre. */
  public double[] padEnd(int pad) {
    double[] at = padAnchor.get(pad);
    return at == null ? padCentre.get(pad) : at;
  }

  /**
   * {@link #padEnd} of every pad, as a table ({@link #padCentre} itself where no pad has an
   * anchor): the centres, in their order, with the anchors in place of theirs.
   */
  public Map<Integer, double[]> padEnds() {
    if (padAnchor.isEmpty()) {
      return padCentre;
    }
    Map<Integer, double[]> out = new LinkedHashMap<>(padCentre);
    out.putAll(padAnchor);
    return out;
  }

  // ---- building ----

  /** Builds the map of one layer of a board. */
  public static PlanarMap build(Board board, int layer) {
    return build(board, layer, Triangulate::triangulate);
  }

  /** Builds the map with a triangulation of one's choice (a fixed one, for a test). */
  public static PlanarMap build(
      Board board, int layer, Function<FreeSpace, Triangulate.Result> triangulator) {
    FreeSpace fs = Inflate.preprocess(board, layer);
    Triangulate.Result tri = triangulator.apply(fs);
    Map<Integer, double[]> centres = new LinkedHashMap<>();
    Map<Integer, Integer> nets = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      centres.put(p.padId, p.centre());
      nets.put(p.padId, p.netId);
    }
    PlanarMap pmap =
        fromTriangles(
            tri.verts(), tri.tris(), tri.vObs(), tri.segs(), board.rules.pitch(), fs.obsGeom(),
            centres, nets, layer, tri.vNbr(), fs);
    pmap.view = board.rules.view(board.routedNets());
    pmap.open = board.rules.mapOpen();
    pmap.shift = board.rules.mapShift();
    if (pmap.view != null && fs.bases() != null) {
      pmap.vBase = new double[pmap.vx.length];
      for (int v = 0; v < pmap.vBase.length; v++) {
        pmap.vBase[v] = fs.bases().at(pmap.vx[v], pmap.vy[v]);
      }
      if (Locals.View.GROWN_SITES) {
        pmap.siteBase = board.rules.baseWidth();
      }
      if (pmap.freeSpace == fs) { // (read; the grown parts are not kept with the map)
        pmap.freeSpace =
            new FreeSpace(fs.free(), fs.rings(), fs.ringObs(), fs.ringOwner(), fs.obsGeom(), fs.inflatedPads(), null);
      }
    }
    if (pmap.view != null) {
      pmap.edgeMix = new int[pmap.edgeLen.length];
      pmap.mixes.add(null);
      pmap.kindShare = new double[pmap.view.kinds()][];
      for (int k = 0; k < pmap.kindShare.length; k++) {
        pmap.kindShare[k] = new double[] {1.0};
      }
      for (int e = 0; e < pmap.numEdges; e++) {
        pmap.edgeCap[e] = pmap.edgeKind[e] == WALL_EDGE ? 0 : pmap.capInt(e, pmap.edgeWidth[e]);
        pmap.place(e);
      }
    }
    if (pmap.open != 0.0) {
      // T18: a gate between two pieces of grown copper that is narrower than what the growth is
      // short of the rule is a passage under the rule. Grown by the rule itself the two would be
      // one shape; here it is a wall. (Left a gate it has room for all but a hundredth of a trace,
      // and the search, which prices what a gate lacks, is drawn into it: PCBWorld 0086.)
      boolean any = false;
      for (int e = 0; e < pmap.numEdges; e++) {
        if (pmap.edgeKind[e] == GATE
            && pmap.onCopper(pmap.edgeV[2 * e])
            && pmap.onCopper(pmap.edgeV[2 * e + 1])
            && pmap.atRule(e, pmap.edgeWidth[e]) < 0.0) {
          pmap.edgeKind[e] = WALL_EDGE;
          pmap.edgeCap[e] = 0;
          any = true;
        }
      }
      if (any) {
        pmap.derive();
      }
    }
    pmap.padAnchor = Exits.anchors(board, layer);
    Map<Integer, Integer> hadEdges = new LinkedHashMap<>(); // (for -Dwe.pairs.debug: a faced pad's edges before any is walled)
    if (Boolean.getBoolean("we.pairs.debug")) {
      for (Pad p : board.padsOn(layer)) {
        if (p.facing != null) {
          hadEdges.put(p.padId, pmap.padEdges.getOrDefault(p.padId, List.of()).size());
        }
      }
    }
    // A pad edge from which no trace can legally leave is a wall.
    Exits.Windows w = Exits.exitWindows(board, layer, pmap);
    if (!w.dead().isEmpty()) {
      for (int e : w.dead()) {
        pmap.edgeKind[e] = WALL_EDGE;
        pmap.edgeOwner[e] = -1;
        pmap.edgeCap[e] = 0;
      }
      pmap.derive();
    }
    pmap.exitWindow = w.windows();
    // A pad that faces one way (the end of a pair routed as one): only its front, where its anchor
    // is, stays open; its other edges are walls (a route leaving by a side would turn tighter than
    // the pair's pitch allows).
    boolean faced = false;
    for (Pad p : board.padsOn(layer)) {
      if (p.facing == null) {
        continue;
      }
      double[] c = p.anchor != null ? p.anchor : p.centre();
      double tol = p.anchor != null ? -0.01 : 1e-9;
      int behind = 0;
      List<Integer> live = new ArrayList<>(pmap.padEdges.getOrDefault(p.padId, List.of()));
      for (int e : live) {
        double dx = pmap.edgeMid[2 * e] - c[0];
        double dy = pmap.edgeMid[2 * e + 1] - c[1];
        if (dx * p.facing[0] + dy * p.facing[1] <= tol) {
          pmap.edgeKind[e] = WALL_EDGE;
          pmap.edgeOwner[e] = -1;
          pmap.edgeCap[e] = 0;
          faced = true;
          behind++;
        }
      }
      if (hadEdges.containsKey(p.padId) && behind == live.size()) {
        StringBuilder mids = new StringBuilder();
        for (int e : live) {
          mids.append(String.format(java.util.Locale.ROOT, " (%.3f, %.3f)", pmap.edgeMid[2 * e], pmap.edgeMid[2 * e + 1]));
        }
        System.out.println("pair end " + p.name + " on layer " + layer + " has no way out: " + hadEdges.get(p.padId) + " edges, "
            + live.size() + " a trace may leave by, none in front of its anchor" + mids + "; shape " + p.shape.getEnvelopeInternal());
      }
    }
    if (faced) {
      pmap.derive();
    }
    return pmap;
  }

  /** Assemble the map's tables from a triangle soup and its boundary classification. */
  public static PlanarMap fromTriangles(
      double[][] verts,
      int[][] tris,
      int[] vObs,
      Map<Long, Integer> segs,
      double pitch,
      Map<Integer, Geometry> obsGeom,
      Map<Integer, double[]> padCentre,
      Map<Integer, Integer> padNet,
      int layer,
      Map<Integer, int[]> vNbr,
      FreeSpace freeSpace) {
    int nt = tris.length;
    Map<Long, Integer> edgeId = new LinkedHashMap<>();
    List<int[]> edgeT = new ArrayList<>();
    int[] triE = new int[3 * nt];
    for (int t = 0; t < nt; t++) {
      int[] tri = tris[t];
      for (int k = 0; k < 3; k++) {
        int a = tri[(k + 1) % 3];
        int b = tri[(k + 2) % 3];
        long key = Triangulate.key(a, b);
        Integer e = edgeId.get(key);
        if (e == null) {
          e = edgeT.size();
          edgeId.put(key, e);
          edgeT.add(new int[] {t, -1});
        } else {
          edgeT.get(e)[1] = t;
        }
        triE[3 * t + k] = e;
      }
    }
    int ne = edgeT.size();
    int[] edgeV = new int[2 * ne];
    int i = 0;
    for (long key : edgeId.keySet()) {
      edgeV[2 * i] = Triangulate.keyU(key);
      edgeV[2 * i + 1] = Triangulate.keyV(key);
      i++;
    }
    int[] edgeTa = new int[2 * ne];
    for (int e = 0; e < ne; e++) {
      edgeTa[2 * e] = edgeT.get(e)[0];
      edgeTa[2 * e + 1] = edgeT.get(e)[1];
    }
    int[] triN = new int[3 * nt];
    for (int t = 0; t < nt; t++) {
      for (int k = 0; k < 3; k++) {
        int[] ab = edgeT.get(triE[3 * t + k]);
        triN[3 * t + k] = ab[0] == t ? ab[1] : ab[0];
      }
    }
    int[] edgeKind = new int[ne];
    int[] edgeOwner = new int[ne];
    Arrays.fill(edgeOwner, -1);
    for (var entry : edgeId.entrySet()) {
      int e = entry.getValue();
      if (edgeT.get(e)[1] < 0) {
        int owner = segs.getOrDefault(entry.getKey(), Inflate.WALL);
        if (owner == Inflate.WALL) {
          edgeKind[e] = WALL_EDGE;
        } else {
          edgeKind[e] = TERMINAL;
          edgeOwner[e] = owner;
        }
      }
    }
    double[] edgeLen = new double[ne];
    double[] edgeMid = new double[2 * ne];
    for (int e = 0; e < ne; e++) {
      double[] pu = verts[edgeV[2 * e]];
      double[] pv = verts[edgeV[2 * e + 1]];
      edgeLen[e] = Geo.hypot(pv[0] - pu[0], pv[1] - pu[1]);
      edgeMid[2 * e] = (pu[0] + pv[0]) / 2.0;
      edgeMid[2 * e + 1] = (pu[1] + pv[1]) / 2.0;
    }
    int[][] edgeV2 = new int[ne][];
    for (int e = 0; e < ne; e++) {
      edgeV2[e] = new int[] {edgeV[2 * e], edgeV[2 * e + 1]};
    }
    double[] width =
        obsGeom == null
            ? edgeLen.clone()
            : Capacity.edgeWidth(verts, edgeV2, edgeLen, edgeKind, vObs, obsGeom);
    int[] edgeCap = Capacity.capacityFromWidth(width, edgeKind, pitch);

    PlanarMap m = new PlanarMap();
    m.numVertices = verts.length;
    m.numEdges = ne;
    m.numTriangles = nt;
    m.triV = new int[3 * nt];
    for (int t = 0; t < nt; t++) {
      System.arraycopy(tris[t], 0, m.triV, 3 * t, 3);
    }
    m.triN = triN;
    m.triE = triE;
    m.vx = new double[verts.length];
    m.vy = new double[verts.length];
    for (int v = 0; v < verts.length; v++) {
      m.vx[v] = verts[v][0];
      m.vy[v] = verts[v][1];
    }
    m.vObs = vObs.clone();
    m.edgeV = edgeV;
    m.edgeT = edgeTa;
    m.edgeLen = edgeLen;
    m.edgeMid = edgeMid;
    m.edgeCap = edgeCap;
    m.edgeKind = edgeKind;
    m.edgeOwner = edgeOwner;
    m.edgeWidth = width;
    m.pitch = pitch;
    m.layer = layer;
    if (padCentre != null) {
      m.padCentre = new LinkedHashMap<>(padCentre);
    }
    if (padNet != null) {
      m.padNet = new LinkedHashMap<>(padNet);
    }
    if (vNbr != null) {
      m.vNbr = new LinkedHashMap<>(vNbr);
    }
    m.freeSpace = freeSpace;
    m.derive();
    return m;
  }

  /** Everything derived from the tables, worked out anew. */
  public void derive() {
    triCen = new double[2 * triV.length / 3];
    for (int t = 0; t < numTriangles; t++) {
      setCentroid(t);
    }
    padEdges = new LinkedHashMap<>();
    for (int e = 0; e < numEdges; e++) {
      if (edgeKind[e] == TERMINAL) {
        padEdges.computeIfAbsent(edgeOwner[e], k -> new ArrayList<>()).add(e);
      }
    }
    // Heuristic radius and obstacle group per pad.
    padRadius = new LinkedHashMap<>();
    padObs = new LinkedHashMap<>();
    for (var entry : padEdges.entrySet()) {
      int pad = entry.getKey();
      List<Integer> edges = entry.getValue();
      double[] c = padCentre.get(pad);
      if (c == null) {
        int e0 = edges.get(0);
        c = new double[] {edgeMid[2 * e0], edgeMid[2 * e0 + 1]};
        padCentre.put(pad, c);
      }
      double r = Double.NEGATIVE_INFINITY;
      for (int e : edges) {
        for (int j = 0; j < 2; j++) {
          int v = edgeV[2 * e + j];
          r = Math.max(r, Geo.hypot(vx[v] - c[0], vy[v] - c[1]));
        }
      }
      padRadius.put(pad, r);
      padObs.put(pad, vObs[edgeV[2 * edges.get(0)]]);
    }
    vertexTerminals = new LinkedHashMap<>();
    for (List<Integer> edges : padEdges.values()) {
      for (int e : edges) {
        for (int j = 0; j < 2; j++) {
          vertexTerminals.computeIfAbsent(edgeV[2 * e + j], k -> new ArrayList<>()).add(e);
        }
      }
    }
    sites = new LinkedHashMap<>();
    buildTransitions();
  }

  /** The centroid of triangle t into {@link #triCen}. */
  public void setCentroid(int t) {
    int a = triV[3 * t];
    int b = triV[3 * t + 1];
    int c = triV[3 * t + 2];
    // (the sum, then divided)
    triCen[2 * t] = (vx[a] + vx[b] + vx[c]) / 3.0;
    triCen[2 * t + 1] = (vy[a] + vy[b] + vy[c]) / 3.0;
  }

  /**
   * Per-half-edge successor tuples.
   *
   * <p>Half-edge {@code h = 2*e + side} means "just crossed e into edgeT[e][side]".
   */
  private void buildTransitions() {
    int room = edgeV.length; // 2 per edge: the half-edges
    trN = new int[room];
    tr = new int[room * 2 * TR];
    trLen = new double[room * 2];
    for (int h = 0; h < 2 * numEdges; h++) {
      transitions(h);
    }
    stale = new HashSet<>();
    moved = true;
    changes = 0;
    edgeChanged = new long[edgeV.length / 2];
  }

  /**
   * Brings the transitions up to date with the edges changed since ({@code stale}: a via site
   * coming or going changes a dozen edges several times over, and nothing reads the transitions in
   * between).
   */
  public void catchUp() {
    if (stale.isEmpty()) {
      return;
    }
    for (int e : stale) {
      transitions(2 * e);
      transitions(2 * e + 1);
    }
    stale.clear();
  }

  /** The successor tuples of one half-edge, from the tables as they stand, into {@link #tr}. */
  public void transitions(int h) {
    int e = h >> 1;
    int side = h & 1;
    int t = edgeT[2 * e + side];
    trN[h] = 0;
    if (t < 0) {
      return;
    }
    int entryLocal = localEdge(t, e);
    int n = 0;
    for (int outLocal = 0; outLocal < 3; outLocal++) {
      int b = triE[3 * t + outLocal];
      if (outLocal == entryLocal || edgeKind[b] == WALL_EDGE) {
        continue;
      }
      int k = 3 - entryLocal - outLocal;
      int c = triV[3 * t + k];
      int nxt;
      if (edgeT[2 * b + 1] < 0) {
        nxt = -1;
      } else {
        nxt = 2 * b + (edgeT[2 * b] == t ? 1 : 0);
      }
      double length = Geo.hypot(edgeMid[2 * b] - edgeMid[2 * e], edgeMid[2 * b + 1] - edgeMid[2 * e + 1]);
      int o = (2 * h + n) * TR;
      tr[o] = b;
      tr[o + 1] = nxt;
      tr[o + 2] = t;
      tr[o + 3] = k;
      tr[o + 4] = c == edgeV[2 * e] ? 1 : 0;
      tr[o + 5] = c == edgeV[2 * b] ? 1 : 0;
      trLen[2 * h + n] = length;
      n++;
    }
    trN[h] = n;
  }

  public int sharedVertex(int e1, int e2) {
    int a = edgeV[2 * e1];
    int b = edgeV[2 * e1 + 1];
    if (a == edgeV[2 * e2] || a == edgeV[2 * e2 + 1]) {
      return a;
    }
    if (b == edgeV[2 * e2] || b == edgeV[2 * e2 + 1]) {
      return b;
    }
    return -1;
  }

  public int commonTriangle(int e1, int e2) {
    for (int j = 0; j < 2; j++) {
      int t = edgeT[2 * e1 + j];
      if (t >= 0 && localEdge(t, e2) >= 0) {
        return t;
      }
    }
    return -1;
  }

  /**
   * Room for {@code nv} more vertices, {@code ne} more edges and {@code nt} more triangles, which
   * are then in use with empty contents (vertex (0, 0) of no obstacle, edge (0, 0) a wall of no
   * triangle, triangle (0, 0, 0)). Returns {v0, e0, t0}: the first new vertex, edge and triangle.
   */
  public int[] appendRoom(int nv, int ne, int nt) {
    int v0 = numVertices;
    int e0 = numEdges;
    int t0 = numTriangles;
    if (v0 + nv > vx.length) {
      int cap = Math.max(v0 + nv, vx.length + vx.length / 4 + 64);
      vx = Arrays.copyOf(vx, cap);
      vy = Arrays.copyOf(vy, cap);
      vObs = Arrays.copyOf(vObs, cap);
      if (vBase != null) {
        vBase = Arrays.copyOf(vBase, cap);
      }
    }
    if (e0 + ne > edgeLen.length) {
      int cap = Math.max(e0 + ne, edgeLen.length + edgeLen.length / 4 + 256);
      edgeV = Arrays.copyOf(edgeV, 2 * cap);
      edgeT = Arrays.copyOf(edgeT, 2 * cap);
      edgeLen = Arrays.copyOf(edgeLen, cap);
      edgeMid = Arrays.copyOf(edgeMid, 2 * cap);
      edgeCap = Arrays.copyOf(edgeCap, cap);
      edgeKind = Arrays.copyOf(edgeKind, cap);
      edgeOwner = Arrays.copyOf(edgeOwner, cap);
      edgeWidth = Arrays.copyOf(edgeWidth, cap);
      if (edgeMix != null) {
        edgeMix = Arrays.copyOf(edgeMix, cap);
      }
      edgeChanged = Arrays.copyOf(edgeChanged, cap);
      trN = Arrays.copyOf(trN, 2 * cap);
      tr = Arrays.copyOf(tr, 2 * cap * 2 * TR);
      trLen = Arrays.copyOf(trLen, 2 * cap * 2);
    }
    if (t0 + nt > triV.length / 3) {
      int cap = Math.max(t0 + nt, triV.length / 3 + triV.length / 12 + 128);
      triV = Arrays.copyOf(triV, 3 * cap);
      triE = Arrays.copyOf(triE, 3 * cap);
      triN = Arrays.copyOf(triN, 3 * cap);
      triCen = Arrays.copyOf(triCen, 2 * cap);
    }
    for (int v = v0; v < v0 + nv; v++) {
      vx[v] = 0.0;
      vy[v] = 0.0;
      vObs[v] = -1;
      if (vBase != null) {
        vBase[v] = Double.NaN;
      }
    }
    for (int e = e0; e < e0 + ne; e++) {
      edgeV[2 * e] = 0;
      edgeV[2 * e + 1] = 0;
      edgeT[2 * e] = -1;
      edgeT[2 * e + 1] = -1;
      edgeLen[e] = 0.0;
      edgeMid[2 * e] = 0.0;
      edgeMid[2 * e + 1] = 0.0;
      edgeCap[e] = 0;
      edgeKind[e] = WALL_EDGE;
      edgeOwner[e] = -1;
      edgeWidth[e] = 0.0;
      if (edgeMix != null) {
        edgeMix[e] = 0;
      }
      edgeChanged[e] = 0;
      trN[2 * e] = 0;
      trN[2 * e + 1] = 0;
    }
    for (int t = t0; t < t0 + nt; t++) {
      for (int k = 0; k < 3; k++) {
        triV[3 * t + k] = 0;
        triE[3 * t + k] = 0;
        triN[3 * t + k] = 0;
      }
      triCen[2 * t] = 0.0;
      triCen[2 * t + 1] = 0.0;
    }
    numVertices = v0 + nv;
    numEdges = e0 + ne;
    numTriangles = t0 + nt;
    return new int[] {v0, e0, t0};
  }

  /**
   * The capacity of gate e if it were {@code width} wide, in wires of weight 1: {@code width / pitch
   * + 1}, or where local rules hold, that for the base and the room of a wire where the gate is
   * ({@link Locals.View#capacity}).
   */
  public double capacity(int e, double width) {
    width = atRule(e, width);
    if (view == null) {
      return width / pitch + 1.0;
    }
    double[] u = {vx[edgeV[2 * e]], vy[edgeV[2 * e]]};
    double[] v = {vx[edgeV[2 * e + 1]], vy[edgeV[2 * e + 1]]};
    if (vBase == null) {
      return view.capacity(width, view.gate(u, v, layer), pitch);
    }
    return view.capacity(width, view.gate(u, v, layer), pitch, vBase[edgeV[2 * e]], vBase[edgeV[2 * e + 1]]);
  }

  /**
   * Notes where gate e is, for what a wire puts on it ({@link #edgeMix}): to be called whenever its
   * ends are set. Nothing without local rules.
   */
  public void place(int e) {
    if (edgeMix == null) {
      return;
    }
    double[] u = {vx[edgeV[2 * e]], vy[edgeV[2 * e]]};
    double[] v = {vx[edgeV[2 * e + 1]], vy[edgeV[2 * e + 1]]};
    double[] shares = view.shares(view.gate(u, v, layer));
    if (shares == Locals.View.WHOLE) {
      edgeMix[e] = 0;
      return;
    }
    for (int i = 1; i < mixes.size(); i++) {
      if (Arrays.equals(mixes.get(i), shares)) {
        edgeMix[e] = i;
        return;
      }
    }
    mixes.add(shares);
    for (int k = 0; k < kindShare.length; k++) {
      double[] row = Arrays.copyOf(kindShare[k], mixes.size());
      row[mixes.size() - 1] = shares[k];
      kindShare[k] = row;
    }
    edgeMix[e] = mixes.size() - 1;
  }

  /**
   * By mix ({@link #edgeMix}), how much of its weight a wire of {@code net} puts on a gate; null:
   * all of it everywhere (no local rules, or a net they do not know).
   */
  public double[] shares(int net) {
    if (edgeMix == null || mixes.size() == 1) {
      return null;
    }
    int k = view.kind(net);
    return k < 0 ? null : kindShare[k];
  }

  private record VertexNets(int changes, int[] net) {}

  /**
   * Per vertex, the net of the pad or via whose outline it is a corner of; -1: none, or copper of
   * no net. Worked out again when the map has changed.
   */
  public int[] vertexNets() {
    VertexNets kept = (VertexNets) attached.get("_vertex_nets");
    if (kept == null || kept.changes() != changes || kept.net().length < numVertices) {
      int[] net = new int[numVertices];
      Arrays.fill(net, -1);
      for (var e : padEdges.entrySet()) {
        int n = padNet.getOrDefault(e.getKey(), -1);
        if (n < 0) {
          continue;
        }
        for (int edge : e.getValue()) {
          net[edgeV[2 * edge]] = n;
          net[edgeV[2 * edge + 1]] = n;
        }
      }
      kept = new VertexNets(changes, net);
      attached.put("_vertex_nets", kept);
    }
    return kept.net();
  }

  /**
   * The net whose copper gate e lies between: both its ends are corners of pads or vias of that
   * net. -1: it is no such gate. A trace of the net needs no room there: it keeps no clearance
   * from either side ({@code TopoState.fits}, {@code TopoState.overflowedGates}, the search).
   */
  public int gapNet(int e) {
    if (edgeKind[e] != GATE) {
      return -1;
    }
    int[] net = vertexNets();
    int a = net[edgeV[2 * e]];
    return a >= 0 && a == net[edgeV[2 * e + 1]] ? a : -1;
  }

  /** What a wire of weight {@code w} and of {@code net} puts on gate e. */
  public double on(int e, double w, int net) {
    double[] s = shares(net);
    return s == null ? w : w * s[edgeMix[e]];
  }

  /**
   * The width of gate e as the rule itself leaves it (T18, {@code Rules.AT_RULE}): the map's copper
   * is grown {@link #open} less than the rule, so each end of the gate that stands on grown copper
   * (or the board's edge) has that much of the gate's width that no trace may use. A gate that is
   * exactly the rule then has the width 0, one trace, give or take {@link #SNAP}. A gate with a
   * sleeping via site at an end is counted with the margin as before (the drawing keeps the margin
   * whole there).
   */
  public double atRule(int e, double width) {
    if (open == 0.0) {
      return width;
    }
    int u = edgeV[2 * e];
    int v = edgeV[2 * e + 1];
    int ends = (onCopper(u) ? 1 : 0) + (onCopper(v) ? 1 : 0);
    if (ends == 0) {
      return width;
    }
    if (ends == 2) {
      return width - 2 * open + SNAP;
    }
    // (the other end: an active via site, which Sites.capacityOf counts at the rule as well, or a
    // sleeping one, where the margin stays)
    Site site = siteOfVertex.get(onCopper(u) ? v : u);
    return site != null && site.active() ? width - open + SNAP : width - shift;
  }

  /** Whether vertex v stands on the map's grown copper or the board's edge (and is no via site's). */
  public boolean onCopper(int v) {
    return v >= 0 && v < vObs.length && vObs[v] >= 0 && !siteOfVertex.containsKey(v);
  }

  /** {@link #capacity} whole: {@code floor(width / pitch) + 1} without local rules. */
  public int capInt(int e, double width) {
    if (view == null) {
      return (int) Math.floor(atRule(e, width) / pitch + 1e-9) + 1;
    }
    return (int) Math.floor(capacity(e, width) - 1.0 + 1e-9) + 1;
  }

  /** The room the tables have for edges (the kernel's workspace is sized by it). */
  public int edgeRoom() {
    return edgeLen.length;
  }
}
