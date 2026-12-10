package to.etc.rr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.io.Ses;
import to.etc.rr.plan.Connection;
import to.etc.rr.plan.Diagnosis;
import to.etc.rr.plan.Escape;
import to.etc.rr.plan.Layer;
import to.etc.rr.plan.Pairs;
import to.etc.rr.realize.Drc;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.TopoState;

/** What {@link Router#routeBoard} gives. */
public final class RoutingResult implements Ses.Routed {
  /** Working copy of the input, with the vias added as pads. */
  public final Board board;

  public final List<Layer> layers;
  public final Map<Integer, Connection> connections;
  public final Map<Integer, List<double[]>> polylines;
  public final Map<Integer, Integer> wireNet;
  public final Map<Integer, Integer> wireLayer;

  /**
   * Wire id -> the width its trace is at most, for a trace that is not simply as wide as its net's
   * are (a stub to a plane, no wider than its pad: {@code Rules.cappedIn}).
   */
  public Map<Integer, Double> wireCap = Map.of();

  /** Wire id -> the width it is drawn and written at where not its net's ({@link Ses.Routed#wireWidth}). */
  public Map<Integer, Double> wireWidth = Map.of();

  /** Wire id -> the net it is drawn as where not its own ({@link Ses.Routed#widthNet}). */
  public Map<Integer, Integer> widthNet = Map.of();
  public final List<Drc.Violation> violations;
  public final List<Integer> unrouted;
  public final List<Pad> vias;
  public final Map<Integer, List<List<double[]>>> teardrops;
  public final Stats stats;

  /** Wire -> the two pads it joins. */
  public Map<Integer, int[]> wirePads = new LinkedHashMap<>();

  /** The routing itself, to go on from ({@code Router.args().resume(...)}). */
  public Router.Kept kept;

  /**
   * Why each open connection is open, and each pad of a plane net left without its plane: what
   * stands in its way ({@code plan.Diagnosis}). The connections in order of wire id, then the pads.
   */
  public List<Diagnosis.Open> why = List.of();

  /**
   * T1 experiment ({@code -Dwe.t1.viaBlame}, else empty): per open connection and routed via at an
   * end of its tight gates, whether it goes in with the via's connections lifted, and they back
   * after it; the last line sums them up ({@code plan.ViaBlame}).
   */
  public List<String> viaBlame = List.of();

  /**
   * What became of each differential pair of the board, in the board's order: whether its two nets
   * are routed, how long, on which layers, with how many vias ({@code plan.Pairs}). The pairs are
   * not routed as pairs: this is a report.
   */
  public List<Pairs.Report> pairs = List.of();

  /** The names of the pairs routed as one wide net that are not routed in full ({@code PairNets.lost}). */
  public java.util.Set<String> lostPairs = java.util.Set.of();

  /**
   * T24: what the routing leaves of each plane net that has a pour, counted as the CAD tool will
   * (its fill cut by the traces and vias, the groups its pads then fall into; {@code plan.Planes}).
   * A report: the routing does not act on it yet.
   */
  public List<to.etc.rr.plan.Planes.Count> planes = List.of();

  /**
   * The ways out of area arrays drawn for connections that stay open ({@code plan.Escape}): each a
   * trace from a ball to a via outside its array, where routing by hand starts.
   */
  public List<Escape.Made> escapes = List.of();

  /** The balls of open connections that have no such way out, and why. */
  public List<Escape.Left> stuck = List.of();

  /** The numbers of a routing. */
  public static final class Stats {
    public int connections;
    public int routed;
    public double completion;
    public int wires;
    public int vias;
    public double length;

    /** Shared trunks once. */
    public double copper;

    public double airwireLength;
    public double lengthRatio;
    public int ripupRounds;
    public int cornersRounded;
    public int cornersLeftSharp;
    public int viaSites;
    public List<Integer> buriedPads = List.of();

    /** Net -> the width its traces were narrowed to, to reach its pads ({@link Router#reach}). */
    public Map<Integer, Double> narrowed = Map.of();

    /** The parts inside which every trace was necked down, and to what ({@link Router#neck}; "": none). */
    public String necked = "";

    /** What became of the differential pairs routed as pairs ({@code plan.PairNets}; "": not asked). */
    public String paired = "";

    /** The plane pads joined to their plane by a trace, and those meant to be ({@link Router#branches}; "": none). */
    public String branched = "";

    /** What the pours on layers that carry traces were taken for ({@code plan.Pours}; "": none). */
    public String poured = "";

    /** The power nets whose balls in an area array are each joined from outside it ("": none). */
    public String powered = "";

    /** More vias where a wide trace changes layer ({@code plan.Stitch}), "" for none. */
    public String stitched = "";

    /** Dog-bone vias put under area arrays before routing and kept ({@code plan.Dogbone}). */
    public int dogbones;

    /** Where they were put ("": nowhere). */
    public String dogboned = "";

    /** The ways out of area arrays laid before routing, and where ({@code plan.Breakout}; "": none). */
    public String brokenOut = "";

    /** Vias placed to join pads to their net's plane ({@code plan.Fanout}). */
    public int fanout;

    /** T10's trial: plane pads joined by a stub with a via laid in the maps ({@code plan.PlaneStubs}). */
    public int stubbed;

    /** Pads of a plane net it does not reach, with no room for a via. */
    public List<Integer> planeLeft = List.of();

    /** Connections of those pads, counted as open. */
    public int unreachable;

    public Map<String, Integer> wiresPerLayer = new LinkedHashMap<>();
    public double timeRoute;
    public double timeTotal;
    public int triangles;
    public int edges;

    /**
     * Null: routed from nothing; else whether going on from the earlier routing gained anything.
     */
    public Boolean improved;

    /** The variants raced for the routing, in their order ({@link Router.Raced}); empty if none. */
    public List<Router.Raced> race = List.of();

    /**
     * A line for each variant of the race that failed with an exception and was left out (which,
     * and what it failed with); empty when none did.
     */
    public List<String> dropped = List.of();
  }

  public RoutingResult(
      Board board,
      List<Layer> layers,
      Map<Integer, Connection> connections,
      Map<Integer, List<double[]>> polylines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Drc.Violation> violations,
      List<Integer> unrouted,
      List<Pad> vias,
      Map<Integer, List<List<double[]>>> teardrops,
      Stats stats) {
    this.board = board;
    this.layers = layers;
    this.connections = connections;
    this.polylines = polylines;
    this.wireNet = wireNet;
    this.wireLayer = wireLayer;
    this.violations = violations;
    this.unrouted = unrouted;
    this.vias = vias;
    this.teardrops = teardrops;
    this.stats = stats;
  }

  /**
   * The same result without the maps and states: all a front end needs to draw and export.
   */
  public RoutingResult summary() {
    Map<Integer, Connection> open = new LinkedHashMap<>();
    for (int w : unrouted) {
      open.put(w, connections.get(w));
    }
    RoutingResult r =
        new RoutingResult(
            board,
            new ArrayList<>(),
            open,
            polylines,
            wireNet,
            wireLayer,
            violations,
            unrouted,
            vias,
            teardrops,
            stats);
    Map<Integer, int[]> pads = new LinkedHashMap<>();
    for (var e : connections.entrySet()) {
      if (polylines.containsKey(e.getKey())) {
        pads.put(e.getKey(), new int[] {e.getValue().src, e.getValue().dst});
      }
    }
    r.wirePads = pads;
    r.kept = kept;
    r.wireCap = wireCap;
    r.wireWidth = wireWidth;
    r.widthNet = widthNet;
    r.why = why;
    r.pairs = pairs;
    r.lostPairs = lostPairs;
    r.planes = planes;
    r.escapes = escapes;
    r.stuck = stuck;
    return r;
  }

  public boolean complete() {
    return unrouted.isEmpty() && violations.isEmpty();
  }

  public PlanarMap pmap() {
    return layers.get(0).pmap;
  }

  public TopoState state() {
    return layers.get(0).state;
  }

  // ---- Ses.Routed ----

  @Override
  public Board board() {
    return board;
  }

  @Override
  public Map<Integer, List<double[]>> polylines() {
    return polylines;
  }

  @Override
  public Map<Integer, Integer> wireNet() {
    return wireNet;
  }

  @Override
  public Map<Integer, Integer> wireLayer() {
    return wireLayer;
  }

  @Override
  public Map<Integer, Double> wireCap() {
    return wireCap;
  }

  @Override
  public Map<Integer, Double> wireWidth() {
    return wireWidth;
  }

  @Override
  public Map<Integer, Integer> widthNet() {
    return widthNet;
  }

  @Override
  public List<Pad> vias() {
    return vias;
  }

  @Override
  public Map<Integer, List<List<double[]>>> teardrops() {
    return teardrops;
  }
}
