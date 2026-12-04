package to.etc.rr.board;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.geom.Geo;

/** Internal board model (board.py ``Board``, design section 4). Units are millimetres. */
public final class Board {
  public Polygon outline;
  public Rules rules = new Rules();
  public List<Pad> pads = new ArrayList<>();
  public List<Obstacle> obstacles = new ArrayList<>();
  public Map<Integer, String> netNames = new LinkedHashMap<>();
  public List<String> layers = new ArrayList<>(List.of("F.Cu"));

  /**
   * Layers the design declares as power planes (indices into {@link #layers}): no trace is routed
   * on them. Vias pass through them, and the planes on them are joined to their pads by vias.
   */
  public Set<Integer> powerLayers = new LinkedHashSet<>();

  /** Nets connected by a copper plane: not routed as traces. */
  public Set<Integer> planeNets = new LinkedHashSet<>();

  /**
   * Plane nets with a pad no plane of its net reaches and no via can serve, which is joined by a
   * trace to a via of its net that stands in the plane ({@code Router.branches}).
   */
  public Set<Integer> branchNets = Set.of();

  /**
   * The references of the parts whose traces are necked in their courtyard because some of their
   * pads cannot be reached otherwise ({@code Router.neckShut}): the pads of one net on such a part
   * are each joined from outside it, not to each other ({@code Context.decompose}).
   */
  public Set<String> shutParts = Set.of();

  /** Each of those planes ({@code plan.Fanout}). */
  public List<Pour> pours = new ArrayList<>();

  /** Drawings on KiCad's Margin layer: kept clear of by {@code plan.Fanout} only. */
  public List<Geometry> margin = new ArrayList<>();

  /**
   * Areas no via may stand in, though traces may pass (a DSN's {@code via_keepout}; in KiCad a rule
   * area that forbids vias only). On whatever layer they are drawn: a via goes through them all.
   */
  public List<Geometry> viaKeepouts = new ArrayList<>();

  /**
   * How many areas that keep traces out and let vias through (a DSN's {@code wire_keepout}; in
   * KiCad a rule area that forbids tracks and not vias) are among the {@link #obstacles}: on a
   * layer traces are routed on such an area is a keepout, which keeps vias out of it too (more
   * than it asks).
   */
  public int traceKeepouts;

  /**
   * Those areas on power-plane layers: no trace is routed there, and as obstacles they would only
   * keep vias out. Not among the {@link #obstacles} unless the power layers are routed on.
   */
  public List<Obstacle> planeTraceKeepouts = new ArrayList<>();

  public List<Component> components = new ArrayList<>();

  /**
   * The differential pairs among the nets ({@link Pair}), as the reader of the board found them.
   * They are reported on after the routing, not routed as pairs.
   */
  public List<Pair> pairs = new ArrayList<>();

  /**
   * Nets the routing keeps before others where a gate has more than room for (a differential pair
   * routed as one: {@code plan.PairNets}; the user, 2026-12-03: a pair counts for more than a net).
   */
  public Set<Integer> prized = Set.of();

  public Board(Polygon outline) {
    this.outline = outline;
  }

  public Board(Polygon outline, Rules rules, List<String> layers) {
    this.outline = outline;
    this.rules = rules == null ? new Rules() : rules;
    if (layers != null) {
      this.layers = new ArrayList<>(layers);
    }
  }

  /**
   * {@code copy.copy(board)}: a new board with the same outline, rules and lists (the lists
   * themselves shared, as in the Python: replace one, do not change it).
   */
  public Board shallowCopy() {
    Board b = new Board(outline);
    b.rules = rules;
    b.pads = pads;
    b.obstacles = obstacles;
    b.netNames = netNames;
    b.layers = layers;
    b.powerLayers = powerLayers;
    b.planeNets = planeNets;
    b.branchNets = branchNets;
    b.shutParts = shutParts;
    b.pours = pours;
    b.margin = margin;
    b.viaKeepouts = viaKeepouts;
    b.traceKeepouts = traceKeepouts;
    b.planeTraceKeepouts = planeTraceKeepouts;
    b.components = components;
    b.pairs = pairs;
    b.prized = prized;
    return b;
  }

  public static Board rectangle(double width, double height) {
    return rectangle(width, height, null, null);
  }

  public static Board rectangle(double width, double height, Rules rules, List<String> layers) {
    return new Board(Geo.box(0.0, 0.0, width, height), rules, layers);
  }

  public void addKeepout(List<double[]> vertices, Set<Integer> layers) {
    obstacles.add(new Obstacle(Geo.polygon(vertices), -1, layers));
  }

  public void addViaKeepout(List<double[]> vertices) {
    viaKeepouts.add(Geo.polygon(vertices));
  }

  /**
   * Where the centre of a via of radius {@code r} may not be for the via keepouts (its copper stays
   * out of them by the rules' margin), or null if the board has none.
   */
  public Geometry noVias(double r) {
    if (viaKeepouts.isEmpty()) {
      return null;
    }
    return Geo.buffer(Geo.union(viaKeepouts), r + rules.margin);
  }

  /** Whether traces may be routed on a layer: not on a power plane's. */
  public boolean traces(int layer) {
    return !powerLayers.contains(layer);
  }

  public Pad pad(int padId) {
    Pad found = null;
    for (Pad p : pads) {
      if (p.padId == padId) {
        found = p; // (the Python's dict keeps the last of equal ids)
      }
    }
    if (found == null) {
      throw new java.util.NoSuchElementException("no pad " + padId);
    }
    return found;
  }

  public List<Pad> padsOn(int layer) {
    List<Pad> out = new ArrayList<>();
    for (Pad p : pads) {
      if (p.on(layer)) {
        out.add(p);
      }
    }
    return out;
  }

  public List<Obstacle> obstaclesOn(int layer) {
    List<Obstacle> out = new ArrayList<>();
    for (Obstacle o : obstacles) {
      if (o.on(layer)) {
        out.add(o);
      }
    }
    return out;
  }

  /**
   * The nets traces are routed for: those of {@link #nets}, and the plane nets a pad of which is
   * joined to its plane by a trace ({@link #branchNets}).
   */
  public Set<Integer> routedNets() {
    Set<Integer> out = new java.util.LinkedHashSet<>(nets().keySet());
    out.addAll(branchNets);
    return out;
  }

  /** net id -> pad ids, for nets with at least two pads (in the order the nets first appear). */
  public Map<Integer, List<Integer>> nets() {
    Map<Integer, List<Integer>> nets = new LinkedHashMap<>();
    for (Pad p : pads) {
      if (p.netId >= 0) {
        nets.computeIfAbsent(p.netId, k -> new ArrayList<>()).add(p.padId);
      }
    }
    nets.entrySet().removeIf(e -> e.getValue().size() < 2 || planeNets.contains(e.getKey()));
    return nets;
  }
}
