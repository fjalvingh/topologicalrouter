package to.etc.rr.realize;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Site;
import to.etc.rr.topo.Sites;
import to.etc.rr.topo.Step;
import to.etc.rr.topo.TopoState;
import to.etc.rr.util.IntList;
import to.etc.rr.util.Num;

/**
 * Geometry realisation (realize/relax.py, design section 13.1): the rubber band with thickness.
 *
 * <p>A polyline is a {@code List<double[]>} of {x, y} points.
 */
public final class Relax {
  /** An arc turns at most this much per segment (as in {@link Smooth}). */
  public static final double ARC_STEP = Math.toRadians(6.0);

  /**
   * A trace turns round a disc by more than the disc's limit where the string is held on it
   * ({@link RelaxKernel#held}); up to this much it is drawn as it turns, and beyond it as a hair's
   * turn the other way.
   */
  static final double HELD_MOST = 1.5 * Math.PI;

  /** mm: the most the corners of a drawn arc stand out from its circle (DRC allows a micron). */
  public static final double ARC_OUT = 4e-4;

  private Relax() {}

  // ---- what relax takes and gives ----

  /**
   * A disc a wire passes: centre, radius, on its left, the vertex (-1: none), the gate and the
   * wire's place on it, the angle its route sweeps there, and its place among the wire's own discs
   * (the Python's 9-tuple, compared field by field as the tuple is).
   */
  public record Disc(
      double x,
      double y,
      double r,
      boolean left,
      int vertex,
      int e,
      int k,
      double swept,
      int place) {}

  /**
   * A disc the repair gives a wire (13.2): (place of the disc the trace touched before the
   * trouble, of the one after, centre, radius, side, the foot of the trace there, its direction).
   * Compared field by field, as the Python's tuple.
   */
  public record Cut(
      int place,
      int until,
      double x,
      double y,
      double r,
      boolean left,
      double ox,
      double oy,
      double dx,
      double dy) {}

  /** The key of a cut: its centre to 5 decimals, and its side. */
  public record CutKey(double x, double y, boolean left) {}

  /**
   * A disc a trace touches: its place among the wire's discs, centre, radius, side (1 on its left,
   * -1 on its right, 0 for its two ends), where the trace comes on, where it goes off.
   */
  public record Touch(int place, double x, double y, double r, int on, double[] come, double[] go) {}

  /** An end pressed against a corner of its pad edge. */
  public record Clamped(int wire, boolean atStart, int vertex) {}

  /** The Python's {@code report} dict. */
  public static final class Report {
    /** In: only find the clamped ends ({@code report["detect_only"]}). */
    public boolean detectOnly;

    /** Out, with {@link #detectOnly}: {@code report["clamped"]}. */
    public List<Clamped> clamped;

    /** Out otherwise: {@code report["touched"]}. */
    public Map<Integer, List<Touch>> touched;

    /** Out: what two neighbouring wires keep from each other at a vertex ({@code Run.spacing}). */
    Spacing spacing;

    /** In: find the near discs ({@link #NEAR}). */
    boolean near;

    /** Out, with {@link #near}: per disc found, (wire, x and y on its trace, centre x and y, radius). */
    List<double[]> nearCuts;
  }

  /**
   * T9 experiment ({@code -Dwe.t1.near}): discs from the corners of the map near a trace that its
   * own triangles do not give it. 0: off; 1: these in place of the repair's discs from the check;
   * 2: both.
   */
  public static final int NEAR = Integer.getInteger("we.t1.near", 0);

  /**
   * T9 experiment ({@code -Dwe.t1.apex}): each wire also keeps clear of the far corner beyond the
   * side of each of its triangles that it does not cross ({@code Run.apex}).
   */
  public static final boolean APEX = Boolean.getBoolean("we.t1.apex");

  /**
   * T9 experiment ({@code -Dwe.t1.portal}): a trace the repair's discs push out of its own corridor
   * (across one of its gates outside the stretch its discs leave it) loses the nearest such disc.
   */
  public static final boolean PORTAL = Boolean.getBoolean("we.t1.portal");


  /** T9 experiment ({@code -Dwe.t1.nearExits}): the near discs also round where other traces leave their pads. */
  public static final boolean NEAR_EXITS = Boolean.getBoolean("we.t1.nearExits");

  /** The centreline distance two neighbouring wires keep at a vertex of the map. */
  interface Spacing {
    double of(int w1, int w2, int vertex);
  }

  /** What {@link #realize} returns: (polylines, violations, wire_net). */
  public record Realized(
      Map<Integer, List<double[]>> polylines,
      List<Drc.Violation> violations,
      Map<Integer, Integer> wireNet) {}

  // ---- Python's min and max of two floats (the first wins a tie) ----

  static double pyMax(double a, double b) {
    return b > a ? b : a;
  }

  static double pyMin(double a, double b) {
    return b < a ? b : a;
  }

  private static int cmp(double a, double b) {
    return a < b ? -1 : (a > b ? 1 : 0);
  }

  static final Comparator<Disc> DISC_ORDER =
      (a, b) -> {
        int c = cmp(a.x, b.x);
        if (c == 0) {
          c = cmp(a.y, b.y);
        }
        if (c == 0) {
          c = cmp(a.r, b.r);
        }
        if (c == 0) {
          c = Boolean.compare(a.left, b.left);
        }
        if (c == 0) {
          c = Integer.compare(a.vertex, b.vertex);
        }
        if (c == 0) {
          c = Integer.compare(a.e, b.e);
        }
        if (c == 0) {
          c = Integer.compare(a.k, b.k);
        }
        if (c == 0) {
          c = cmp(a.swept, b.swept);
        }
        if (c == 0) {
          c = Integer.compare(a.place, b.place);
        }
        return c;
      };

  static final Comparator<Cut> CUT_ORDER =
      (a, b) -> {
        int c = Integer.compare(a.place, b.place);
        if (c == 0) {
          c = Integer.compare(a.until, b.until);
        }
        if (c == 0) {
          c = cmp(a.x, b.x);
        }
        if (c == 0) {
          c = cmp(a.y, b.y);
        }
        if (c == 0) {
          c = cmp(a.r, b.r);
        }
        if (c == 0) {
          c = Boolean.compare(a.left, b.left);
        }
        if (c == 0) {
          c = cmp(a.ox, b.ox);
        }
        if (c == 0) {
          c = cmp(a.oy, b.oy);
        }
        if (c == 0) {
          c = cmp(a.dx, b.dx);
        }
        if (c == 0) {
          c = cmp(a.dy, b.dy);
        }
        return c;
      };

  /** {@code tuple(sorted(cuts.values()))}: the cuts of a wire in order, as a key. */
  private static List<Cut> sortedCuts(Map<CutKey, Cut> cuts) {
    if (cuts == null || cuts.isEmpty()) {
      return List.of();
    }
    List<Cut> out = new ArrayList<>(cuts.values());
    out.sort(CUT_ORDER);
    return List.copyOf(out);
  }

  // ---- relaxation ----

  /** {@link #relax(TopoState, Board, Map, Report)} with no cuts and no report. */
  public static Map<Integer, List<double[]>> relax(TopoState state, Board board) {
    return relax(state, board, null, null);
  }

  /**
   * Returns wire id -> polyline, from pad centre to pad centre (to a pad's anchor instead, where
   * its centre lies in a keepout: {@code PlanarMap.padEnd}).
   *
   * <p>A wire with some wires between it and a vertex must stay their combined spacing away from
   * that vertex: a disc round the vertex, whose radius depends only on the topology. Each wire is
   * pulled taut against the discs of the vertices it passes ({@link RelaxKernel#pull}),
   * independently of every other wire. Wires pulled against the same vertices then run side by
   * side at exactly the spacing they owe, as parallel lines and concentric arcs.
   *
   * <p>{@code cuts} gives a wire more discs to keep clear of than its own triangles tell it about
   * (13.2): wire id -> discs, as {@link #realize} collects them.
   *
   * <p>A wire leaves its pad anywhere in the window of its pad edge. Foreign wires passing that pad
   * keep their distance from the point it leaves through, so the wires near such points are pulled
   * again once the points are known, and a last time with every such point held where it is.
   *
   * <p>With {@code report.detectOnly} set, nothing is returned but {@code report.clamped}: the ends
   * that press against a corner of their pad edge, as (wire, is its start, corner). Otherwise
   * {@code report.touched} gets the discs each trace touches: (place among the wire's discs, x, y,
   * radius, side: 1 on its left, -1 on its right, 0 for its two ends, where it comes on, where it
   * goes off).
   */
  public static Map<Integer, List<double[]>> relax(
      TopoState state, Board board, Map<Integer, Map<CutKey, Cut>> cuts, Report report) {
    return new Run(state, board, cuts).relax(report);
  }

  /** The Python's closures of {@code relax}, over one run. */
  private static final class Run {
    final TopoState state;
    final Board board;
    final Map<Integer, Map<CutKey, Cut>> cuts;
    final PlanarMap pmap;
    final double d;
    final List<IntList> order;
    final Map<Integer, double[]> centre;
    final Map<Integer, double[]> exits;
    final Map<Integer, int[]> ends = new LinkedHashMap<>();
    final Map<Integer, Integer> wireNet = new LinkedHashMap<>();
    final Map<Integer, Double> half = new LinkedHashMap<>();

    /** Per wire: what its net's class asks beyond the base clearance ({@link Rules#clearanceExtra}). */
    final Map<Integer, Double> more = new LinkedHashMap<>();

    /** Where local rules hold: the answers about places, and each vertex's place (else null). */
    final Locals.View view;

    final Map<Integer, Locals.Place> placeV = new HashMap<>();
    final Map<Integer, Set<Integer>> ring = new LinkedHashMap<>();
    final Map<Integer, Set<Integer>> own = new HashMap<>();
    final Map<Integer, Sites.Keep> viaKeep;
    final Map<Integer, Site> hole = new HashMap<>();
    final Map<Long, double[]> kept = new HashMap<>();

    final Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    final Map<Integer, List<Touch>> touch = new LinkedHashMap<>();

    /** Per wire: where on its two pad edges it leaves. */
    final Map<Integer, double[]> where = new LinkedHashMap<>();

    Map<Integer, List<Disc>> sleeves = new LinkedHashMap<>();

    Run(TopoState state, Board board, Map<Integer, Map<CutKey, Cut>> cuts) {
      this.state = state;
      this.board = board;
      this.cuts = cuts;
      this.pmap = state.map;
      this.d = board.rules.pitch();
      this.open = board.rules.mapOpen();
      this.wish = Math.max(0.0, board.rules.margin);
      this.view = board.rules.view(board.routedNets());
      this.order = state.gateOrder;
      // Where each trace ends on its pad: the centre, or the anchor of a pad whose centre lies in a
      // keepout.
      this.centre = pmap.padEnds();
      this.exits = pmap.exitWindow;
      for (var e : state.wirePath.entrySet()) {
        List<Step> steps = e.getValue();
        ends.put(
            e.getKey(),
            new int[] {
              pmap.edgeOwner[steps.get(0).edge()], pmap.edgeOwner[steps.get(steps.size() - 1).edge()]
            });
      }
      for (var e : ends.entrySet()) {
        wireNet.put(e.getKey(), pmap.padNet.getOrDefault(e.getValue()[0], -1));
      }
      // Half of each wire's width beyond the base width the map was inflated for.
      for (var e : wireNet.entrySet()) {
        half.put(e.getKey(), board.rules.extra(e.getValue()));
        more.put(e.getKey(), board.rules.clearanceExtra(e.getValue()));
      }
      // Corners of each wire's own two pads. A wire owes its own pad no clearance, so it is not
      // held away from them (that would bend it right after the pad).
      for (var e : pmap.padEdges.entrySet()) {
        Set<Integer> vs = new HashSet<>();
        for (int edge : e.getValue()) {
          vs.add(pmap.edgeV[2 * edge]);
          vs.add(pmap.edgeV[2 * edge + 1]);
        }
        ring.put(e.getKey(), vs);
      }
      for (var e : ends.entrySet()) {
        Set<Integer> both = new HashSet<>(ring.get(e.getValue()[0]));
        both.addAll(ring.get(e.getValue()[1]));
        own.put(e.getKey(), both);
      }
      // Vertices of active via sites (12.2): a wire of another net keeps the via's keep-off from
      // them, whatever lies in between.
      viaKeep = Sites.keepAt(pmap);
      for (Site site : pmap.sites.values()) {
        for (int v : site.verts) {
          hole.put(v, site);
        }
      }
    }

    /**
     * Centreline distance two neighbouring wires must keep: the larger of their classes' clearances
     * and half of each one's width. Wires of one net owe each other nothing: side by side they merge
     * into one trace.
     */
    double spacing(int w1, int w2, int vertex) {
      return spacing(w1, w2, view == null ? null : place(vertex));
    }

    /** {@link #spacing(int, int, int)} at a place of the local rules (null: there are none). */
    double spacing(int w1, int w2, Locals.Place p) {
      int n1 = wireNet.get(w1);
      if (n1 == wireNet.get(w2) && n1 >= 0) {
        return 0.0;
      }
      if (view == null) {
        return d + half.get(w1) + half.get(w2) + pyMax(more.get(w1), more.get(w2));
      }
      // (where local rules hold: the two traces' widths there, and what the rules give the pair)
      int n2 = wireNet.get(w2);
      return (view.width(n1, p, true) + view.width(n2, p, true)) / 2.0 + view.between(n1, n2, p);
    }

    /** The place of a vertex of the map, for the local rules. */
    Locals.Place place(int vertex) {
      return placeV.computeIfAbsent(
          vertex, v -> board.rules.locals.placeAt(pmap.vx[v], pmap.vy[v], pmap.layer));
    }

    /**
     * What a wire keeps from a vertex of the map beyond the base trace there: its extra width, and
     * its class's extra clearance (in full: the copper the vertex is on was inflated for its own
     * clearance, which may be the base).
     */
    double beside(int w, Locals.Place p) {
      return beside(w, p, -1);
    }

    /**
     * {@link #beside(int, Locals.Place)} from {@code vertex} (-1: no vertex of the map): the base
     * trace there is the one the vertex's copper was grown for, where the map knows it ({@code
     * PlanarMap.vBase}, {@code Locals.View.GROWN_BASE}), as a gate's capacity counts it.
     */
    double beside(int w, Locals.Place p, int vertex) {
      if (view == null) {
        return half.get(w) + more.get(w);
      }
      int n = wireNet.get(w);
      double base = view.baseWidth(p);
      if (Locals.View.GROWN_BASE && vertex >= 0 && pmap.vBase != null && !Double.isNaN(pmap.vBase[vertex])) {
        base = pmap.vBase[vertex];
      }
      return (view.width(n, p, true) - base) / 2.0 + view.ask(n, Locals.TRACK, p) - view.baseClearance(p);
    }

    /**
     * Distance each wire of gate e must keep from {@code vertex}, one of the gate's ends: a spacing
     * for every wire in between, on top of what the innermost one keeps. Listed in the order of the
     * gate.
     */
    double[] keep(int e, int vertex) {
      long key = ((long) e << 32) | (vertex & 0xffffffffL);
      double[] got = kept.get(key);
      if (got == null) {
        got = keepWith(e, vertex, open == 0.0 ? 0.0 : marginAt(vertex));
        kept.put(key, got);
      }
      return got;
    }

    /**
     * T18 ({@code Rules.AT_RULE}; 0 without): how far inside the rule a vertex of the map's grown
     * copper stands, which a wire keeps from it before anything else.
     */
    final double open;

    /** With {@link #open}: the routing margin, which the wires keep where the gates have the room. */
    final double wish;

    /** With {@link #open}: per vertex, the margin its gates have room for ({@link #marginAt}). */
    double[] vMargin;

    /**
     * The margin the wires at {@code vertex} keep, from its copper and from each other: the routing
     * margin where every gate that ends there has the room for it, else what the gate with the
     * least room has for each of its gaps, down to none where a gate is exactly the rule. One figure
     * for all wires at a vertex, so that those that go round it together stay the rule apart. A
     * gate with a via site at an end keeps the margin whole (its capacity counts it so, {@code
     * PlanarMap.atRule}).
     */
    double marginAt(int vertex) {
      if (vMargin == null) {
        double[] m = new double[pmap.numVertices];
        java.util.Arrays.fill(m, wish);
        for (int e = 0; e < pmap.numEdges; e++) {
          if (pmap.edgeKind[e] != PlanarMap.GATE || e >= order.size() || order.get(e).size() == 0) {
            continue;
          }
          int u = pmap.edgeV[2 * e];
          int v = pmap.edgeV[2 * e + 1];
          if (!atRuleEnd(u) || !atRuleEnd(v)) {
            continue;
          }
          double room = roomOf(e, u, v);
          m[u] = Math.min(m[u], room);
          m[v] = Math.min(m[v], room);
        }
        vMargin = m;
      }
      return vertex >= 0 && vertex < vMargin.length ? vMargin[vertex] : wish;
    }

    /** Whether a gate's end at {@code v} is counted at the rule: grown copper, or an active via. */
    private boolean atRuleEnd(int v) {
      if (pmap.onCopper(v)) {
        return true;
      }
      Sites.Keep vk = viaKeep.get(v);
      return vk != null && vk.net() >= 0;
    }

    /** The margin gate e (from u to v, each on copper or an active via) has room for in each of its gaps, at most {@link #wish}. */
    private double roomOf(int e, int u, int v) {
      double width = pmap.edgeWidth[e];
      double[] ku = keepWith(e, u, wish);
      double[] kv = keepWith(e, v, wish);
      double worst = 0.0;
      for (int k = 0; k < ku.length; k++) {
        worst = Math.max(worst, ku[k] + kv[k] - width);
      }
      if (worst <= 1e-9) {
        return wish;
      }
      ku = keepWith(e, u, 0.0);
      kv = keepWith(e, v, 0.0);
      double slack = Double.POSITIVE_INFINITY;
      for (int k = 0; k < ku.length; k++) {
        slack = Math.min(slack, width - ku[k] - kv[k]);
      }
      return slack <= 0.0 ? 0.0 : Math.min(wish, slack / (ku.length + 1));
    }

    /** {@link #keep(int, int)} with the margin {@code mu} at the vertex (not remembered). */
    double[] keepWith(int e, int vertex, double mu) {
      double[] got;
      {
        IntList gate = order.get(e);
        int n = gate.size();
        boolean forward = vertex == pmap.edgeV[2 * e];
        int[] row = new int[n];
        for (int i = 0; i < n; i++) {
          row[i] = forward ? gate.get(i) : gate.get(n - 1 - i);
        }
        Sites.Keep vk = viaKeep.get(vertex);
        double via = vk == null ? 0.0 : vk.keep();
        int net = vk == null ? -1 : vk.net();
        Locals.Place p = view == null ? null : place(vertex);
        // (between two pads of its net a wire keeps nothing from either: PlanarMap.gapNet)
        boolean free = n > 0 && pmap.gapNet(e) >= 0 && pmap.gapNet(e) == wireNet.get(row[0]);
        double[] out = keep(row, vertex, via, net, p, free, mu);
        if (view != null) {
          // A wire that keeps r from the vertex runs up to r away from it, and other rules may hold
          // there than at the vertex (a via at the edge of a part's courtyard, the wires round its
          // far side): what the wires keep must do wherever within that they may be.
          for (int pass = 0; pass < 4; pass++) {
            double far = 0.0;
            for (double v : out) {
              far = Math.max(far, v);
            }
            Locals.Place q =
                Locals.join(p, board.rules.locals.placeWithin(pmap.vx[vertex], pmap.vy[vertex], far, pmap.layer));
            if (q.equals(p)) {
              break;
            }
            p = q;
            out = keep(row, vertex, via, net, p, free, mu);
          }
        }
        if (!forward) {
          for (int i = 0, j = n - 1; i < j; i++, j--) {
            double t = out[i];
            out[i] = out[j];
            out[j] = t;
          }
        }
        got = out;
      }
      return got;
    }

    /** {@link #keep(int, int)} for the wires of a gate, listed from the vertex on, at a place. */
    private double[] keep(int[] row, int vertex, double via, int net, Locals.Place p, boolean free, double mu) {
      double total = free || own.get(row[0]).contains(vertex) ? 0.0 : beside(row[0], p, vertex);
      if (open != 0.0 && !(free || own.get(row[0]).contains(vertex)) && pmap.onCopper(vertex)) {
        // (the copper here is grown `open` less than the rule: that first, then the margin there is room for)
        total += open + mu;
      }
      double[] out = new double[row.length];
      for (int i = 0; i < row.length; i++) {
        int w = row[i];
        if (i != 0) {
          double s = spacing(row[i - 1], w, p);
          // (a spacing has the whole margin in it: with AT_RULE only what there is room for)
          total += open != 0.0 && s > 0.0 ? s - (wish - mu) : s;
        }
        if (via != 0.0 && wireNet.get(w) != net && !own.get(w).contains(vertex)) {
          // (T18: an active via's keep-off is from its middle, where the wire is held from: without
          // the hole's radius, and with the margin there is room for)
          double off = open != 0.0 && net >= 0 ? via - Sites.SITE_RADIUS - (wish - mu) : via;
          total = pyMax(total, off + beside(w, p, vertex));
        }
        out[i] = total;
      }
      return out;
    }

    double[] point(int e, double s) {
      int u = pmap.edgeV[2 * e];
      int v = pmap.edgeV[2 * e + 1];
      double ux = pmap.vx[u];
      double uy = pmap.vy[u];
      double wx = pmap.vx[v];
      double wy = pmap.vy[v];
      double len = pmap.edgeLen[e];
      return new double[] {ux + s * (wx - ux) / len, uy + s * (wy - uy) / len};
    }

    double[] vxy(int v) {
      return new double[] {pmap.vx[v], pmap.vy[v]};
    }

    /** Angle at p between a and b. */
    static double angle(double[] p, double[] a, double[] b) {
      double ax = a[0] - p[0];
      double ay = a[1] - p[1];
      double bx = b[0] - p[0];
      double by = b[1] - p[1];
      return Math.abs(Math.atan2(ax * by - ay * bx, ax * bx + ay * by));
    }

    /**
     * Angle of triangle t at {@code vertex}; for a via gone round as one disc, the angle the
     * triangle takes up as seen from the via.
     */
    double corner(int t, int vertex, boolean roundVia) {
      int a = -1;
      int b = -1;
      for (int k = 0; k < 3; k++) {
        int q = pmap.triV[3 * t + k];
        if (q != vertex) {
          if (a < 0) {
            a = q;
          } else {
            b = q;
          }
        }
      }
      if (!roundVia) {
        return angle(vxy(vertex), vxy(a), vxy(b));
      }
      Site site = hole.get(vertex);
      return hole.get(a) == site || hole.get(b) == site ? 0.0 : angle(site.centre, vxy(a), vxy(b));
    }

    /** A disc of {@link #sleeve} while it is being made. */
    static final class Making {
      double x;
      double y;
      double r;
      boolean left;
      int vertex;
      int e;
      int k;
      double swept;
      boolean roundVia;

      Making(double[] p, double r, boolean left, int vertex, int e, int k, double swept, boolean roundVia) {
        this.x = p[0];
        this.y = p[1];
        this.r = r;
        this.left = left;
        this.vertex = vertex;
        this.e = e;
        this.k = k;
        this.swept = swept;
        this.roundVia = roundVia;
      }
    }

    /**
     * The discs wire w passes, in order: (x, y, radius, on its left, vertex, gate, place on the
     * gate, angle its route sweeps there), with as place their index. The first two and the last
     * two are the ends of the windows on its pad edges.
     */
    List<Disc> sleeve(int w) {
      List<Step> steps = state.wirePath.get(w);
      List<Making> out = new ArrayList<>();
      int[] was = {-1, -1};
      int[] at = {-1, -1};
      for (int i = 0; i < steps.size(); i++) {
        int e = steps.get(i).edge();
        int t = steps.get(i).tri();
        int u = pmap.edgeV[2 * e];
        int v = pmap.edgeV[2 * e + 1];
        double mx = pmap.edgeMid[2 * e];
        double my = pmap.edgeMid[2 * e + 1];
        double ux = pmap.vx[u];
        double uy = pmap.vy[u];
        double hx;
        double hy;
        if (i == 0) {
          int t1 = steps.get(1).tri();
          double cx = pmap.triCen[2 * t1];
          double cy = pmap.triCen[2 * t1 + 1];
          hx = cx - mx; // heading into the first triangle
          hy = cy - my;
        } else {
          double cx = pmap.triCen[2 * t];
          double cy = pmap.triCen[2 * t + 1];
          hx = mx - cx; // heading out of the triangle just crossed
          hy = my - cy;
          for (int side = 0; side < 2; side++) {
            if (at[side] >= 0) {
              Making m = out.get(at[side]);
              m.swept += corner(t, was[side], m.roundVia);
            }
          }
        }
        boolean uLeft = hx * (uy - my) - hy * (ux - mx) > 0;
        if (pmap.edgeKind[e] == PlanarMap.TERMINAL) {
          double[] win = exits.get(e);
          double a = win == null ? 0.0 : win[0];
          double b = win == null ? pmap.edgeLen[e] : win[1];
          out.add(new Making(point(e, uLeft ? a : b), 0.0, true, -1, e, 0, 0.0, false));
          out.add(new Making(point(e, uLeft ? b : a), 0.0, false, -1, e, 0, 0.0, false));
          for (int side = 0; side < 2; side++) {
            // round a corner of the pad it ends on, the wire can turn on into the pad
            if (at[side] >= 0 && (was[side] == u || was[side] == v)) {
              out.get(at[side]).swept +=
                  angle(vxy(was[side]), vxy(u + v - was[side]), centre.get(ends.get(w)[1]));
            }
          }
          continue;
        }
        int[] now = uLeft ? new int[] {u, v} : new int[] {v, u};
        int k = order.get(e).index(w);
        for (int side = 0; side < 2; side++) {
          int vertex = now[side];
          double r = keep(e, vertex)[k];
          if (vertex == was[side]) {
            continue;
          }
          if (APEX && i >= 1 && was[side] >= 0) {
            Making ap = apex(w, steps, i, e, k, was[side], vertex, side == 0);
            if (ap != null) {
              out.add(ap);
            }
          }
          boolean roundVia = r > 0.0 && hole.containsKey(vertex);
          if (roundVia
              && hole.get(was[side]) == hole.get(vertex)
              && at[side] >= 0
              && out.get(at[side]).roundVia) {
            out.get(at[side]).swept += corner(t, vertex, true); // the next corner of the same via's hole
            continue;
          }
          // A via is one round thing to go round, not the three corners of its hole.
          out.add(
              new Making(
                  roundVia ? hole.get(vertex).centre : vxy(vertex),
                  r,
                  side == 0,
                  vertex,
                  e,
                  k,
                  corner(t, vertex, roundVia),
                  roundVia));
          at[side] = out.size() - 1;
          int e0 = steps.get(0).edge();
          int a = pmap.edgeV[2 * e0];
          int b = pmap.edgeV[2 * e0 + 1];
          if (i == 1 && (vertex == a || vertex == b)) {
            // a corner of the pad it starts on: it can come out of the pad round it
            out.get(out.size() - 1).swept +=
                angle(vxy(vertex), vxy(a + b - vertex), centre.get(ends.get(w)[0]));
          }
        }
        was = now;
      }
      List<Disc> discs = new ArrayList<>(out.size());
      for (int i = 0; i < out.size(); i++) {
        Making m = out.get(i);
        discs.add(new Disc(m.x, m.y, m.r, m.left, m.vertex, m.e, m.k, m.swept, i));
      }
      return discs;
    }

    /**
     * T9 experiment ({@link #APEX}): the far corner of the triangle beyond the side of triangle t
     * (step i) that the wire does not cross, the side between {@code a} (on the wire's previous
     * gate) and {@code b} (on gate e). The wire passes it on that side, between a and b; it keeps
     * from it a spacing for every wire between: those beyond it towards that side on its two gates
     * (they cross the side) and those cutting the corner in the triangle beyond. Null if there is
     * no such corner (the side is copper) or it is the wire's own.
     */
    Making apex(int w, List<Step> steps, int i, int e, int k, int a, int b, boolean left) {
      int t = steps.get(i).tri();
      int ePrev = steps.get(i - 1).edge();
      if (t < 0) {
        return null;
      }
      int side = -1;
      for (int j = 0; j < 3; j++) {
        int ej = pmap.triE[3 * t + j];
        if (ej != e && ej != ePrev) {
          side = ej;
        }
      }
      if (side < 0 || pmap.edgeKind[side] != PlanarMap.GATE) {
        return null;
      }
      int sa = pmap.edgeV[2 * side];
      int sb = pmap.edgeV[2 * side + 1];
      if (!((sa == a && sb == b) || (sa == b && sb == a))) {
        return null;
      }
      int beyond = pmap.edgeT[2 * side] == t ? pmap.edgeT[2 * side + 1] : pmap.edgeT[2 * side];
      if (beyond < 0) {
        return null;
      }
      int apex = -1;
      int kApex = -1;
      for (int j = 0; j < 3; j++) {
        int q = pmap.triV[3 * beyond + j];
        if (q != sa && q != sb) {
          apex = q;
          kApex = j;
        }
      }
      if (apex < 0 || own.get(w).contains(apex) || Math.abs(pmap.vx[apex]) > 1e6) {
        return null;
      }
      int net = wireNet.get(w);
      Site site = hole.get(apex);
      if (site != null && (!site.active() || site.net == net)) {
        return null;
      }
      Locals.Place p = view == null ? null : place(apex);
      // What lies between: the wires cutting the same corner of t as w, further from it (between w
      // and the side), and those cutting the apex's corner beyond. (A wire that crosses the side
      // goes round one of its two ends, not between w and the apex.)
      int c = -1;
      int kc = -1;
      for (int j = 0; j < 3; j++) {
        int q = pmap.triV[3 * t + j];
        if (q != a && q != b) {
          c = q;
          kc = j;
        }
      }
      if (c < 0) {
        return null;
      }
      IntList gate = order.get(e);
      int fromC = c == pmap.edgeV[2 * e] ? k : gate.size() - 1 - k;
      int outer = Math.max(0, state.corner[3 * t + kc] - 1 - fromC);
      double r = beside(w, p, apex);
      for (int j = 1; j <= outer; j++) {
        int x = c == pmap.edgeV[2 * e] ? gate.get(k + j) : gate.get(k - j);
        r += spacing(x, w, p);
      }
      r += state.corner[3 * beyond + kApex] * d;
      double[] at = vxy(apex);
      if (site != null) {
        at = site.centre;
        Sites.Keep vk = viaKeep.get(apex);
        if (vk != null) {
          r = pyMax(r, vk.keep() + beside(w, p, apex));
        }
      }
      return new Making(at, r, left, -1, e, k, 1.5 * Math.PI, false);
    }

    /** The wires of gate e from place k (not included) towards its end {@code end}. */
    private void collect(int e, int k, int end, Set<Integer> into) {
      IntList gate = order.get(e);
      if (end == pmap.edgeV[2 * e]) {
        for (int j = k - 1; j >= 0; j--) {
          into.add(gate.get(j));
        }
      } else {
        for (int j = k + 1; j < gate.size(); j++) {
          into.add(gate.get(j));
        }
      }
    }

    /**
     * Distance the wire at place k of gate e keeps from where {@code other} leaves its pad at
     * {@code vertex}: a spacing for every wire in between.
     */
    double beside(int e, int vertex, int k, int other) {
      IntList gate = order.get(e);
      List<Integer> row = new ArrayList<>();
      if (vertex == pmap.edgeV[2 * e]) {
        for (int i = 0; i <= k && i < gate.size(); i++) {
          row.add(gate.get(i));
        }
      } else {
        for (int i = gate.size() - 1; i >= k; i--) {
          row.add(gate.get(i));
        }
      }
      int at = row.indexOf(other);
      if (at >= 0) {
        row = row.subList(at, row.size());
      } else {
        row.add(0, other);
      }
      double sum = 0.0; // (Python's sum(): compensated)
      for (int i = 0; i + 1 < row.size(); i++) {
        sum += spacing(row.get(i), row.get(i + 1), vertex);
      }
      return sum;
    }

    record Near(int wire, double px, double py, double[] centre) {}

    /**
     * T9 ({@code -Dwe.t9.guardOnward=false} the old way): a wire is kept off the point where a
     * foreign wire leaves its pad only where its own way goes by that point ({@link #guarded}).
     * (PCBWorld 0090: a trace up the channel beside a solder jumper, ending on the pad next door,
     * was given the point where another trace leaves the jumper's top, as lying after the jumper's
     * corner; the string wound 300 degrees round it, through the jumper's two pads.)
     */
    static final boolean GUARD_ONWARD = !"false".equals(System.getProperty("we.t9.guardOnward"));

    record Guard(int other, double px, double py) {}

    record Turned(double turn, Disc disc) {}

    static final Comparator<Turned> TURNED_ORDER =
        (a, b) -> {
          int c = cmp(a.turn, b.turn);
          return c != 0 ? c : DISC_ORDER.compare(a.disc, b.disc);
        };

    /**
     * {@code discs} with one more for every point near them where a foreign wire leaves its pad, or
     * null if there is no such point.
     */
    List<Disc> guarded(int w, List<Disc> discs, Map<Integer, List<Near>> near) {
      List<Disc> out = new ArrayList<>();
      boolean found = false;
      // per side: the points guarded since the wire came by them
      List<Set<Guard>> done = List.of(new HashSet<>(), new HashSet<>());
      for (int at = 0; at < discs.size(); at++) {
        Disc disc = discs.get(at);
        double x = disc.x();
        double y = disc.y();
        double r = disc.r();
        boolean left = disc.left();
        Set<Guard> mine = done.get(left ? 1 : 0);
        List<Turned> before = new ArrayList<>();
        List<Turned> after = new ArrayList<>();
        List<Near> there = near.get(disc.vertex());
        if (there == null) {
          mine.clear();
          there = List.of();
        }
        for (Near p : there) {
          int other = p.wire();
          Guard g = new Guard(other, p.px(), p.py());
          if (other == w
              || (wireNet.get(other) >= 0 && wireNet.get(other).equals(wireNet.get(w)))
              || mine.contains(g)) {
            continue;
          }
          mine.add(g);
          double room = beside(disc.e(), disc.vertex(), disc.k(), other);
          if (Geo.hypot(p.px() - x, p.py() - y) + room <= r + 1e-9) {
            continue; // the vertex keeps the wire further away already
          }
          // Round its pad, the point lies before the vertex or after it.
          double cx = p.centre()[0];
          double cy = p.centre()[1];
          double turn = (x - cx) * (p.py() - cy) - (y - cy) * (p.px() - cx);
          if (GUARD_ONWARD) {
            // The point lies after the vertex only for a wire that goes on round the pad, and before
            // it only for one that came round it: the wire's next disc on this side (the one before)
            // lies on the point's side of the vertex too, seen from the pad. A wire that turns away
            // at the vertex (to its own pad next door) does not pass the point; given it there, in
            // the row of what it passes, the string winds round it.
            boolean onward = (turn > 0) == left;
            Disc next = null;
            for (int j = onward ? at + 1 : at - 1; j >= 0 && j < discs.size(); j += onward ? 1 : -1) {
              Disc q = discs.get(j);
              if (q.left() == left && (cmp(q.x(), x) != 0 || cmp(q.y(), y) != 0)) {
                next = q;
                break;
              }
            }
            if (next != null && ((x - cx) * (next.y() - cy) - (y - cy) * (next.x() - cx)) * turn < 0) {
              mine.remove(g);
              continue;
            }
          }
          Turned item =
              new Turned(
                  Math.abs(turn),
                  new Disc(p.px(), p.py(), room, left, -1, disc.e(), disc.k(), disc.swept(), disc.place()));
          ((turn > 0) == left ? after : before).add(item);
        }
        found = found || !before.isEmpty() || !after.isEmpty();
        before.sort(TURNED_ORDER.reversed());
        after.sort(TURNED_ORDER);
        for (Turned t : before) {
          out.add(t.disc());
        }
        out.add(disc);
        for (Turned t : after) {
          out.add(t.disc());
        }
      }
      return found ? out : null;
    }

    /**
     * Pulls the wires of {@code todo} taut against their discs: fills {@code lines}, and {@code
     * where} unless the ends are held where they are.
     */
    void pull(Map<Integer, List<Disc>> todo, boolean held) {
      int total = 0;
      for (List<Disc> discs : todo.values()) {
        total += (held ? discs.size() - 4 : discs.size()) + 2;
      }
      if (total == 0) {
        return;
      }
      double[] x = new double[total];
      double[] y = new double[total];
      double[] r = new double[total];
      boolean[] left = new boolean[total];
      double[] most = new double[total];
      int[] places = new int[total];
      int[] ptr = new int[todo.size() + 1];
      int row = 0;
      int wi = 0;
      for (var entry : todo.entrySet()) {
        int w = entry.getKey();
        List<Disc> discs = entry.getValue();
        List<Step> path = state.wirePath.get(w);
        int src = path.get(0).edge();
        int dst = path.get(path.size() - 1).edge();
        double[] a;
        double[] b;
        if (held) {
          a = point(src, where.get(w)[0]);
          b = point(dst, where.get(w)[1]);
          discs = discs.subList(2, discs.size() - 2);
        } else {
          a = centre.get(ends.get(w)[0]);
          b = centre.get(ends.get(w)[1]);
        }
        x[row] = a[0];
        y[row] = a[1];
        r[row] = 0.0;
        left[row] = false;
        most[row] = Math.PI;
        places[row] = -1;
        row++;
        // A wire that passes a point straight has half a turn of its triangles there: what they
        // sweep beyond that is how far its trace can turn round the point. Round a disc, allow a
        // quarter turn more.
        for (Disc disc : discs) {
          x[row] = disc.x();
          y[row] = disc.y();
          r[row] = disc.left() ? disc.r() : -disc.r();
          left[row] = disc.left();
          most[row] = pyMax(0.0, disc.swept() - Math.PI) + Math.PI / 2.0;
          places[row] = disc.place();
          row++;
        }
        x[row] = b[0];
        y[row] = b[1];
        r[row] = 0.0;
        left[row] = false;
        most[row] = Math.PI;
        places[row] = sleeves.get(w).size();
        row++;
        ptr[++wi] = row;
      }
      int[] outPtr = new int[ptr.length];
      int[] touched = new int[total];
      double[] come = new double[2 * total];
      double[] go = new double[2 * total];
      RelaxKernel.pull(ptr, x, y, r, left, most, outPtr, touched, come, go);
      int i = 0;
      for (int w : todo.keySet()) {
        List<double[]> line = new ArrayList<>();
        List<Touch> tw = new ArrayList<>();
        int sleeveSize = sleeves.get(w).size();
        for (int j = outPtr[i]; j < outPtr[i + 1]; j++) {
          int q = touched[j];
          double[] cj = {come[2 * j], come[2 * j + 1]};
          double[] gj = {go[2 * j], go[2 * j + 1]};
          line.addAll(arc(x[q], y[q], r[q], most[q], cj, gj));
          int on = 0 <= places[q] && places[q] < sleeveSize ? (left[q] ? 1 : -1) : 0;
          tw.add(new Touch(places[q], x[q], y[q], Math.abs(r[q]), on, cj, gj));
        }
        i++;
        touch.put(w, tw);
        int[] pads = ends.get(w);
        if (held) {
          List<double[]> full = new ArrayList<>(line.size() + 2);
          full.add(centre.get(pads[0]));
          full.addAll(line);
          full.add(centre.get(pads[1]));
          lines.put(w, full);
          continue;
        }
        if (line.size() < 2) {
          // a piece between pads that touch, joined at one point (a custom pad on its pin's hole)
          line = new ArrayList<>(List.of(centre.get(pads[0]), centre.get(pads[1])));
        }
        lines.put(w, line);
        double[] wh = new double[2];
        List<Step> path = state.wirePath.get(w);
        for (int end = 0; end < 2; end++) {
          int e = end == 0 ? path.get(0).edge() : path.get(path.size() - 1).edge();
          double[] pa = end == 0 ? line.get(0) : line.get(line.size() - 1);
          double[] pb = end == 0 ? line.get(1) : line.get(line.size() - 2);
          // Where the first (last) run crosses the pad edge.
          int u = pmap.edgeV[2 * e];
          int v = pmap.edgeV[2 * e + 1];
          double ux = pmap.vx[u];
          double uy = pmap.vy[u];
          double wx = pmap.vx[v];
          double wy = pmap.vy[v];
          double len = pmap.edgeLen[e];
          double dx = (wx - ux) / len;
          double dy = (wy - uy) / len;
          double rx = pb[0] - pa[0];
          double ry = pb[1] - pa[1];
          double den = dx * ry - dy * rx;
          double[] win = exits.get(e);
          double lo = win == null ? 0.0 : win[0];
          double hi = win == null ? len : win[1];
          wh[end] =
              Math.abs(den) < 1e-12
                  ? (lo + hi) / 2.0
                  : pyMin(pyMax(((pa[0] - ux) * ry - (pa[1] - uy) * rx) / den, lo), hi);
        }
        where.put(w, wh);
      }
    }

    /**
     * Pad-boundary vertices near a point where a wire leaves that pad: vertex -> (wire, the point,
     * where the trace ends on the pad: its centre or anchor).
     */
    Map<Integer, List<Near>> leaving() {
      Map<Integer, List<Near>> near = new HashMap<>();
      double reach = 2.0 * d; // the corners of the pad near enough for the point to matter there
      for (var entry : where.entrySet()) {
        int w = entry.getKey();
        List<Step> path = state.wirePath.get(w);
        for (int end = 0; end < 2; end++) {
          int e = end == 0 ? path.get(0).edge() : path.get(path.size() - 1).edge();
          double s = entry.getValue()[end];
          int pad = ends.get(w)[end];
          double[] p = point(e, s);
          for (int v : ring.get(pad)) {
            if (Geo.hypot(pmap.vx[v] - p[0], pmap.vy[v] - p[1]) < reach) {
              near.computeIfAbsent(v, z -> new ArrayList<>()).add(new Near(w, p[0], p[1], centre.get(pad)));
            }
          }
        }
      }
      return near;
    }

    /**
     * The near discs ({@link #NEAR}): for each trace and each corner of the map (or via) within six
     * pitches of it that is not one of its own discs, the distance the trace has to keep from it by
     * what lies between them (the traces of other nets the straight line from the corner to the
     * trace crosses, as {@link #keep} counts them on a gate), where the trace comes nearer than
     * that and the line runs through free space. Each as (wire, foot x, y, centre x, y, radius).
     */
    List<double[]> nearCuts() {
      List<double[]> exitsNow = new ArrayList<>();
      for (var e : where.entrySet()) {
        List<Step> path = state.wirePath.get(e.getKey());
        if (path == null) {
          continue;
        }
        double[] a = point(path.get(0).edge(), e.getValue()[0]);
        double[] b = point(path.get(path.size() - 1).edge(), e.getValue()[1]);
        exitsNow.add(new double[] {e.getKey(), a[0], a[1]});
        exitsNow.add(new double[] {e.getKey(), b[0], b[1]});
      }
      exitPoints = exitsNow;
      double reach = 6.0 * d;
      double cell = reach;
      Map<Long, IntList> vgrid = new HashMap<>();
      for (int v = 0; v < pmap.numVertices; v++) {
        if (Math.abs(pmap.vx[v]) > 1e6) {
          continue;
        }
        vgrid.computeIfAbsent(key(pmap.vx[v], pmap.vy[v], cell), k -> new IntList(4)).add(v);
      }
      // the segments of the traces, and the sides of the copper (walls and pad edges)
      Map<Long, List<int[]>> sgrid = new HashMap<>();
      for (var e : lines.entrySet()) {
        List<double[]> line = e.getValue();
        for (int i = 0; i + 1 < line.size(); i++) {
          addBox(sgrid, line.get(i), line.get(i + 1), cell, new int[] {e.getKey(), i});
        }
      }
      Map<Long, List<int[]>> wgrid = new HashMap<>();
      for (int e = 0; e < pmap.numEdges; e++) {
        if (pmap.edgeKind[e] == PlanarMap.GATE || (pmap.edgeT[2 * e] < 0 && pmap.edgeT[2 * e + 1] < 0)) {
          continue;
        }
        int u = pmap.edgeV[2 * e];
        int v = pmap.edgeV[2 * e + 1];
        if (u < 0 || Math.abs(pmap.vx[u]) > 1e6 || Math.abs(pmap.vx[v]) > 1e6) {
          continue;
        }
        addBox(wgrid, vxy(u), vxy(v), cell, new int[] {e});
      }
      List<double[]> out = new ArrayList<>();
      for (var entry : lines.entrySet()) {
        int w = entry.getKey();
        List<double[]> line = entry.getValue();
        if (line.size() < 2) {
          continue;
        }
        int net = wireNet.get(w);
        Set<Integer> mine = new HashSet<>();
        for (Disc disc : sleeves.getOrDefault(w, List.of())) {
          if (disc.vertex() >= 0) {
            mine.add(disc.vertex());
            Site site = hole.get(disc.vertex());
            if (site != null) {
              for (int q : site.verts) {
                mine.add(q);
              }
            }
          }
        }
        Set<Integer> skip = own.getOrDefault(w, Set.of());
        Set<Site> sitesDone = new HashSet<>();
        double x0 = Double.POSITIVE_INFINITY, y0 = x0, x1 = -x0, y1 = -x0;
        for (double[] p : line) {
          x0 = Math.min(x0, p[0]);
          y0 = Math.min(y0, p[1]);
          x1 = Math.max(x1, p[0]);
          y1 = Math.max(y1, p[1]);
        }
        Set<Integer> cand = new java.util.TreeSet<>();
        for (long ix = (long) Math.floor((x0 - reach) / cell); ix <= (long) Math.floor((x1 + reach) / cell); ix++) {
          for (long iy = (long) Math.floor((y0 - reach) / cell); iy <= (long) Math.floor((y1 + reach) / cell); iy++) {
            IntList got = vgrid.get((ix << 32) ^ (iy & 0xffffffffL));
            if (got != null) {
              for (int i = 0; i < got.size(); i++) {
                cand.add(got.get(i));
              }
            }
          }
        }
        for (int v : cand) {
          if (mine.contains(v) || skip.contains(v)) {
            continue;
          }
          Site site = hole.get(v);
          double[] c;
          if (site != null) {
            if (!site.active() || site.net == net || !sitesDone.add(site)) {
              continue;
            }
            c = site.centre;
          } else {
            c = vxy(v);
          }
          double[] foot = nearestOn(line, c);
          double dist = Geo.hypot(foot[0] - c[0], foot[1] - c[1]);
          if (dist >= reach || dist < 1e-9) {
            continue;
          }
          Locals.Place p = view == null ? null : place(v);
          // what lies between: the traces of other nets crossing the line from the corner
          List<double[]> between = new ArrayList<>(); // (distance from c, wire)
          Set<Integer> seen = new HashSet<>();
          forCells(sgrid, c, foot, cell, item -> {
            int x = item[0];
            if (x == w || seen.contains(x)) {
              return;
            }
            Integer xn = wireNet.get(x);
            if (xn == null || (xn >= 0 && xn == net)) {
              return;
            }
            List<double[]> lx = lines.get(x);
            double[] a = lx.get(item[1]);
            double[] b = lx.get(item[1] + 1);
            double t = crossAt(c, foot, a, b);
            if (t >= 0) {
              seen.add(x);
              between.add(new double[] {t, x});
            }
          });
          between.sort((a, b) -> Double.compare(a[0], b[0]));
          double r;
          if (between.isEmpty()) {
            r = site != null ? 0.0 : beside(w, p, v);
          } else {
            int first = (int) between.get(0)[1];
            r = site != null ? 0.0 : beside(first, p, v);
            for (int i = 1; i < between.size(); i++) {
              r += spacing((int) between.get(i - 1)[1], (int) between.get(i)[1], p);
            }
            r += spacing((int) between.get(between.size() - 1)[1], w, p);
          }
          if (site != null) {
            Sites.Keep vk = viaKeep.get(v);
            if (vk != null) {
              r = pyMax(r, vk.keep() + beside(w, p, v));
            }
          }
          if (dist >= r - 1e-4) {
            continue;
          }
          // through free space only: no side of the copper between the corner and the trace
          boolean[] blocked = {false};
          int vv = v;
          Site vs = site;
          forCells(wgrid, c, foot, cell, item -> {
            if (blocked[0]) {
              return;
            }
            int e = item[0];
            int a = pmap.edgeV[2 * e];
            int b = pmap.edgeV[2 * e + 1];
            if (a == vv || b == vv || (vs != null && (hole.get(a) == vs || hole.get(b) == vs))) {
              return;
            }
            double t = crossAt(c, foot, vxy(a), vxy(b));
            if (t > 1e-6 && t < 1 - 1e-6) {
              blocked[0] = true;
            }
          });
          if (blocked[0]) {
            continue;
          }
          out.add(new double[] {w, foot[0], foot[1], c[0], c[1], r});
        }
        if (NEAR_EXITS) {
          // where the traces of other nets leave their pads nearby
          for (var ex : exitPoints) {
            int x = (int) ex[0];
            Integer xn = wireNet.get(x);
            if (x == w || xn == null || (xn >= 0 && xn == net)) {
              continue;
            }
            double[] c = {ex[1], ex[2]};
            if (c[0] < x0 - reach || c[0] > x1 + reach || c[1] < y0 - reach || c[1] > y1 + reach) {
              continue;
            }
            double[] foot = nearestOn(line, c);
            double dist = Geo.hypot(foot[0] - c[0], foot[1] - c[1]);
            if (dist >= reach || dist < 1e-9) {
              continue;
            }
            Locals.Place p = view == null ? null : board.rules.locals.placeAt(c[0], c[1], pmap.layer);
            List<double[]> between = new ArrayList<>();
            Set<Integer> seen = new HashSet<>();
            seen.add(x);
            forCells(sgrid, c, foot, cell, item -> {
              int y = item[0];
              if (y == w || seen.contains(y)) {
                return;
              }
              Integer yn = wireNet.get(y);
              if (yn == null || (yn >= 0 && yn == net)) {
                return;
              }
              List<double[]> ly = lines.get(y);
              double t = crossAt(c, foot, ly.get(item[1]), ly.get(item[1] + 1));
              if (t > 1e-6) {
                seen.add(y);
                between.add(new double[] {t, y});
              }
            });
            between.sort((a, b) -> Double.compare(a[0], b[0]));
            double r = 0.0;
            int prev = x;
            for (double[] b : between) {
              r += spacing(prev, (int) b[1], p);
              prev = (int) b[1];
            }
            r += spacing(prev, w, p);
            if (dist >= r - 1e-4) {
              continue;
            }
            out.add(new double[] {w, foot[0], foot[1], c[0], c[1], r});
          }
        }
      }
      return out;
    }

    /** Where each trace leaves its two pads: (wire, x, y). */
    List<double[]> exitPoints = List.of();

    private static long key(double x, double y, double cell) {
      long ix = (long) Math.floor(x / cell);
      long iy = (long) Math.floor(y / cell);
      return (ix << 32) ^ (iy & 0xffffffffL);
    }

    private static void addBox(Map<Long, List<int[]>> grid, double[] a, double[] b, double cell, int[] item) {
      for (long ix = (long) Math.floor(Math.min(a[0], b[0]) / cell); ix <= (long) Math.floor(Math.max(a[0], b[0]) / cell); ix++) {
        for (long iy = (long) Math.floor(Math.min(a[1], b[1]) / cell); iy <= (long) Math.floor(Math.max(a[1], b[1]) / cell); iy++) {
          grid.computeIfAbsent((ix << 32) ^ (iy & 0xffffffffL), k -> new ArrayList<>()).add(item);
        }
      }
    }

    private static void forCells(Map<Long, List<int[]>> grid, double[] a, double[] b, double cell, java.util.function.Consumer<int[]> f) {
      Set<int[]> done = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
      for (long ix = (long) Math.floor(Math.min(a[0], b[0]) / cell); ix <= (long) Math.floor(Math.max(a[0], b[0]) / cell); ix++) {
        for (long iy = (long) Math.floor(Math.min(a[1], b[1]) / cell); iy <= (long) Math.floor(Math.max(a[1], b[1]) / cell); iy++) {
          List<int[]> got = grid.get((ix << 32) ^ (iy & 0xffffffffL));
          if (got != null) {
            for (int[] item : got) {
              if (done.add(item)) {
                f.accept(item);
              }
            }
          }
        }
      }
    }

    /** Where segment a-b crosses segment c-d, as the fraction along c-d; -1 if it does not. */
    private static double crossAt(double[] c, double[] d, double[] a, double[] b) {
      double rx = d[0] - c[0];
      double ry = d[1] - c[1];
      double sx = b[0] - a[0];
      double sy = b[1] - a[1];
      double den = rx * sy - ry * sx;
      if (Math.abs(den) < 1e-15) {
        return -1;
      }
      double qx = a[0] - c[0];
      double qy = a[1] - c[1];
      double t = (qx * sy - qy * sx) / den;
      double u = (qx * ry - qy * rx) / den;
      return t >= 0 && t <= 1 && u >= 0 && u <= 1 ? t : -1;
    }

    private static double[] nearestOn(List<double[]> line, double[] c) {
      double best = Double.POSITIVE_INFINITY;
      double[] at = line.get(0);
      for (int i = 0; i + 1 < line.size(); i++) {
        double[] p = line.get(i);
        double[] q = line.get(i + 1);
        double dx = q[0] - p[0];
        double dy = q[1] - p[1];
        double l2 = dx * dx + dy * dy;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((c[0] - p[0]) * dx + (c[1] - p[1]) * dy) / l2));
        double x = p[0] + t * dx;
        double y = p[1] + t * dy;
        double g = Geo.hypot(x - c[0], y - c[1]);
        if (g < best) {
          best = g;
          at = new double[] {x, y};
        }
      }
      return at;
    }

    /**
     * {@code discs} with the repair's discs in: each between the two discs the trace touched either
     * side of the trouble, after the last one on its own side that the trace passes before it (and
     * never among the window ends, the first two and last two).
     */
    List<Disc> insertCuts(List<Disc> discs, List<Cut> mine) {
      for (int c = mine.size() - 1; c >= 0; c--) {
        Cut cut = mine.get(c);
        // A disc round a vertex of the wire's own route: the wire passes that on the side its
        // route says, and all the repair can ask there is more room. (By where the trace ran, a
        // disc of its own could come to stand on the other side of it, and the string went wild.)
        boolean own = false;
        for (int j = 0; j < discs.size(); j++) {
          Disc dj = discs.get(j);
          if (dj.vertex() >= 0 && Math.abs(dj.x() - cut.x()) < 1e-5 && Math.abs(dj.y() - cut.y()) < 1e-5) {
            own = true;
            if (dj.r() < cut.r()) {
              discs.set(j, new Disc(dj.x(), dj.y(), cut.r(), dj.left(), dj.vertex(), dj.e(), dj.k(), dj.swept(), dj.place()));
            }
          }
        }
        if (own) {
          continue;
        }
        int i = Math.min(Math.max(cut.place(), 1), discs.size() - 3);
        double far = (cut.x() - cut.ox()) * cut.dx() + (cut.y() - cut.oy()) * cut.dy();
        for (int j = i + 1; j < Math.min(cut.until(), discs.size() - 2); j++) {
          Disc dj = discs.get(j);
          if (dj.left() == cut.left()
              && (dj.x() - cut.ox()) * cut.dx() + (dj.y() - cut.oy()) * cut.dy() < far) {
            i = j;
          }
        }
        discs.add(
            i + 1,
            new Disc(cut.x(), cut.y(), cut.r(), cut.left(), -1, -1, 0, 1.5 * Math.PI, cut.place()));
      }
      return discs;
    }

    /**
     * T9 experiment ({@link #PORTAL}): where the trace of wire w crosses one of its gates outside the
     * stretch its own discs leave it there (or not at all), that point; else null.
     */
    double[] outOfCorridor(int w, List<double[]> line) {
      if (line == null || line.size() < 2) {
        return null;
      }
      for (Step st : state.wirePath.get(w)) {
        int e = st.edge();
        if (pmap.edgeKind[e] != PlanarMap.GATE) {
          continue;
        }
        int u = pmap.edgeV[2 * e];
        int v = pmap.edgeV[2 * e + 1];
        int k = order.get(e).index(w);
        if (k < 0) {
          continue;
        }
        double lo = keep(e, u)[k];
        double hi = pmap.edgeLen[e] - keep(e, v)[k];
        double[] a = vxy(u);
        double[] b = vxy(v);
        double best = Double.NaN;
        for (int i = 0; i + 1 < line.size(); i++) {
          double t = crossAt(a, b, line.get(i), line.get(i + 1));
          if (t >= 0) {
            best = t * pmap.edgeLen[e];
            break;
          }
        }
        if (Double.isNaN(best)) {
          return point(e, pmap.edgeLen[e] / 2.0);
        }
        if (best < lo - 1e-3 || best > hi + 1e-3) {
          return point(e, best);
        }
      }
      return null;
    }

    Map<Integer, List<double[]>> relax(Report report) {
      // A wire's discs, and its trace pulled against them, follow from the wires on its own gates
      // and from the map. Relaxation is run many times over a layer in which little has changed
      // between one run and the next (an end hopped round its pad, a disc added by the repair), so
      // both are kept while no wire has come or gone on any of the wire's gates.
      Map<Integer, Kept> memo = kept(state, board);
      long[] stamp = state.stamp;
      long[] changed = pmap.edgeChanged;
      Map<Integer, List<Disc>> first = new LinkedHashMap<>();
      Map<Integer, Kept> fresh = new LinkedHashMap<>();
      for (var entry : state.wirePath.entrySet()) {
        int w = entry.getKey();
        List<Step> steps = entry.getValue();
        Kept had = memo.get(w);
        if (had == null || had.stale(stamp, changed)) {
          int[] gates = new int[steps.size()];
          for (int i = 0; i < gates.length; i++) {
            gates[i] = steps.get(i).edge();
          }
          had = new Kept(state.epoch, pmap.changes, gates, sleeve(w));
          memo.put(w, had);
        }
        fresh.put(w, had);
        List<Cut> mine = sortedCuts(cuts == null ? null : cuts.get(w));
        List<Disc> discs = insertCuts(new ArrayList<>(had.discs), mine);
        sleeves.put(w, discs);
        Pulled pulled = had.pulled.get(mine);
        if (pulled == null) {
          first.put(w, discs);
        } else {
          lines.put(w, pulled.line());
          where.put(w, pulled.where());
          touch.put(w, pulled.touch());
        }
      }
      pull(first, false);
      if (PORTAL && cuts != null) {
        // A trace the repair's discs have pushed out of its own corridor (across a gate outside the
        // stretch its discs leave it) loses the disc nearest that gate, and is pulled again.
        for (int pass = 0; pass < 3; pass++) {
          Map<Integer, List<Disc>> again = new LinkedHashMap<>();
          for (int w : first.keySet()) {
            Map<CutKey, Cut> mine = cuts.get(w);
            if (mine == null || mine.isEmpty()) {
              continue;
            }
            double[] out = outOfCorridor(w, lines.get(w));
            if (out == null) {
              continue;
            }
            CutKey worst = null;
            double near = Double.POSITIVE_INFINITY;
            for (var e : mine.entrySet()) {
              double g = Geo.hypot(e.getValue().x() - out[0], e.getValue().y() - out[1]) - e.getValue().r();
              if (g < near) {
                near = g;
                worst = e.getKey();
              }
            }
            mine.remove(worst);
            // (this wire's discs again: its sleeve and the cuts it keeps)
            List<Disc> discs = insertCuts(new ArrayList<>(fresh.get(w).discs), sortedCuts(mine));
            sleeves.put(w, discs);
            again.put(w, discs);
          }
          if (again.isEmpty()) {
            break;
          }
          pull(again, false);
        }
      }
      for (int w : first.keySet()) {
        List<Cut> mine = sortedCuts(cuts == null ? null : cuts.get(w));
        fresh.get(w).pulled.put(mine, new Pulled(lines.get(w), where.get(w), touch.get(w)));
      }
      if (memo.size() > 2 * fresh.size() + 64) { // wires that are gone
        memo.clear();
        memo.putAll(fresh);
      }
      if (report != null && report.detectOnly) {
        report.clamped = clamped(state, lines, where, d);
        return new LinkedHashMap<>();
      }
      Map<Integer, List<Near>> near = leaving();
      Map<Integer, List<Disc>> again = new LinkedHashMap<>();
      for (var entry : sleeves.entrySet()) {
        List<Disc> g = guarded(entry.getKey(), entry.getValue(), near);
        if (g != null) {
          again.put(entry.getKey(), g);
        }
      }
      if (!again.isEmpty()) {
        pull(again, false);
        near = leaving();
        Map<Integer, List<Disc>> last = new LinkedHashMap<>();
        for (int w : again.keySet()) {
          List<Disc> g = guarded(w, sleeves.get(w), near);
          last.put(w, g != null ? g : sleeves.get(w));
        }
        pull(last, true);
      }

      if (report != null) {
        report.touched = touch;
        report.spacing = this::spacing;
        if (report.near) {
          report.nearCuts = nearCuts();
        }
      }
      Map<Integer, List<double[]>> result = new LinkedHashMap<>();
      List<Pressed> pressed = new ArrayList<>();
      for (var entry : lines.entrySet()) {
        int w = entry.getKey();
        List<double[]> line = entry.getValue();
        List<double[]> simple = simplify(line);
        if (simple.size() < 2) { // (a piece of no length: its one point twice)
          simple = new ArrayList<>(List.of(line.get(0), line.get(line.size() - 1)));
        }
        result.put(w, simple);
        // Ends pressed against a corner of their pad edge (they could not move round the pad
        // because another wire of the same pad is in the way).
        List<Step> path = state.wirePath.get(w);
        for (boolean atStart : new boolean[] {true, false}) {
          int e = atStart ? path.get(0).edge() : path.get(path.size() - 1).edge();
          double s = where.get(w)[atStart ? 0 : 1];
          if ((s < 1e-6 || s > pmap.edgeLen[e] - 1e-6) && simple.size() > 3) {
            pressed.add(new Pressed(w, atStart, point(e, s)));
          }
        }
      }
      if (!pressed.isEmpty()) {
        // What each of those wires keeps from foreign copper beyond the base trace, there.
        Map<Integer, Double> besides = new HashMap<>();
        for (Pressed pr : pressed) {
          double[] c = pr.corner();
          besides.put(
              pr.wire(),
              pyMax(
                  besides.getOrDefault(pr.wire(), 0.0),
                  beside(pr.wire(), view == null ? null : board.rules.locals.placeWithin(c[0], c[1], d, pmap.layer))));
        }
        mergePressedEnds(result, pressed, pmap, wireNet, half, besides, board);
      }
      return result;
    }
  }

  /** An end pressed against a corner of its pad edge: the wire, whether its start, the corner. */
  record Pressed(int wire, boolean atStart, double[] corner) {}

  /** The first pull of a wire by the discs the repair has added: its line, where, touched discs. */
  record Pulled(List<double[]> line, double[] where, List<Touch> touch) {}

  /** What {@link #relax} keeps of one wire from one run to the next ({@link #kept}). */
  static final class Kept {
    final long epoch;
    final long changes;
    final int[] gates;
    final List<Disc> discs;
    final Map<List<Cut>, Pulled> pulled = new HashMap<>();

    Kept(long epoch, long changes, int[] gates, List<Disc> discs) {
      this.epoch = epoch;
      this.changes = changes;
      this.gates = gates;
      this.discs = discs;
    }

    boolean stale(long[] stamp, long[] changed) {
      long s = Long.MIN_VALUE;
      long c = Long.MIN_VALUE;
      for (int g : gates) {
        s = Math.max(s, stamp[g]);
        c = Math.max(c, changed[g]);
      }
      return s > epoch || c > changes;
    }
  }

  private record RulesKey(
      double pitch,
      double clearance,
      TreeMap<Integer, Double> widths,
      TreeMap<Integer, Double> clearances,
      Object locals) {}

  private record KeptStore(RulesKey key, Map<Integer, Kept> kept) {}

  /**
   * What {@link #relax} keeps from one run to the next, per wire: (the state's and the map's count
   * of changes when it was worked out, the wire's gates, its discs, its first pull by the discs the
   * repair has added). A wire's entry holds while no wire has come or gone on any of its gates and
   * the map has not changed at any of them (a via made, moved, woken or taken out changes the edges
   * round it, and the wires that pass a via cross those). Emptied when the rules have changed.
   */
  static Map<Integer, Kept> kept(TopoState state, Board board) {
    Rules rules = board.rules;
    RulesKey key =
        new RulesKey(
            rules.pitch(),
            rules.clearance,
            new TreeMap<>(rules.netWidth),
            new TreeMap<>(rules.netClearance),
            rules.locals == null
                ? null
                : List.of(
                    new TreeMap<>(rules.locals.necks),
                    new TreeMap<>(rules.locals.ends),
                    List.copyOf(rules.locals.rules),
                    rules.locals.clearances));
    Object got = state.attached.get("_relaxed");
    KeptStore store = got instanceof KeptStore ks ? ks : null;
    if (store == null || !store.key().equals(key)) {
      store = new KeptStore(key, new LinkedHashMap<>());
      state.attached.put("_relaxed", store);
    }
    return store.kept();
  }

  /**
   * The part of a trace on one disc: from where it comes on to where it goes off, as a polyline
   * round the outside of the circle. ({@code r} signed, {@code most} the disc's limit.)
   */
  static List<double[]> arc(double cx, double cy, double r, double most, double[] come, double[] go) {
    if (Math.abs(r) < 1e-9) {
      List<double[]> one = new ArrayList<>(1);
      one.add(new double[] {cx, cy});
      return one;
    }
    double turn = r > 0 ? 1.0 : -1.0; // a disc on the left is passed counter-clockwise
    r = Math.abs(r);
    double start = Math.atan2(come[1] - cy, come[0] - cx);
    double span = Num.floorMod(turn * (Math.atan2(go[1] - cy, go[0] - cx) - start), 2.0 * Math.PI);
    if (span > pyMax(most, HELD_MOST)) {
      span = 0.0; // barely touched: a hair's turn the other way
    }
    int n = Math.max(1, (int) Math.ceil(span / pyMin(ARC_STEP, 2.0 * Math.acos(r / (r + ARC_OUT)))));
    double out = r / Math.cos(span / (2 * n));
    List<double[]> pts = new ArrayList<>(n + 2);
    pts.add(come);
    for (int j = 0; j < n; j++) {
      double a = start + turn * (j + 0.5) * span / n;
      pts.add(new double[] {cx + out * Math.cos(a), cy + out * Math.sin(a)});
    }
    pts.add(go);
    return pts;
  }

  /**
   * Ends pressed against a corner of their pad edge: the line from the pad centre to where the wire
   * is heading, once it has left the pad's surroundings, misses the edge.
   */
  static List<Clamped> clamped(
      TopoState state, Map<Integer, List<double[]>> lines, Map<Integer, double[]> where, double pitch) {
    PlanarMap pmap = state.map;
    List<Clamped> found = new ArrayList<>();
    for (var entry : lines.entrySet()) {
      int w = entry.getKey();
      List<double[]> line = entry.getValue();
      List<Step> path = state.wirePath.get(w);
      for (boolean first : new boolean[] {true, false}) {
        int e = first ? path.get(0).edge() : path.get(path.size() - 1).edge();
        int u = pmap.edgeV[2 * e];
        int v = pmap.edgeV[2 * e + 1];
        double ux = pmap.vx[u];
        double uy = pmap.vy[u];
        double wx = pmap.vx[v];
        double wy = pmap.vy[v];
        double len = pmap.edgeLen[e];
        double dx = (wx - ux) / len;
        double dy = (wy - uy) / len;
        double s = where.get(w)[first ? 0 : 1];
        double px = ux + s * dx;
        double py = uy + s * dy;
        double[] c0 = first ? line.get(0) : line.get(line.size() - 1);
        double cx = c0[0];
        double cy = c0[1];
        boolean atVia = pmap.sites.containsKey(pmap.edgeOwner[e]);
        // A via site's edge is microns long: look a trace width away at least.
        double ahead = atVia ? pyMax(0.5 * len, pitch) : 0.5 * len;
        double[] far = null;
        if (first) {
          for (int i = 1; i < line.size() && far == null; i++) {
            double[] q = line.get(i);
            if (Geo.hypot(q[0] - px, q[1] - py) > ahead) {
              far = q;
            }
          }
        } else {
          for (int i = line.size() - 2; i >= 0 && far == null; i--) {
            double[] q = line.get(i);
            if (Geo.hypot(q[0] - px, q[1] - py) > ahead) {
              far = q;
            }
          }
        }
        if (far == null) {
          continue;
        }
        double rx = far[0] - cx;
        double ry = far[1] - cy;
        double den = dx * ry - dy * rx;
        if (Math.abs(den) < 1e-12) {
          continue;
        }
        s = ((cx - ux) * ry - (cy - uy) * rx) / den;
        if (atVia && ((ux - cx) * dy - (uy - cy) * dx) / -den < 0.0) {
          // The wire heads away from this edge of the via's hole (any of the three may have been
          // the search's start): the line test above would name either end. Go round the nearer
          // way.
          s = (ux - cx) * rx + (uy - cy) * ry > (wx - cx) * rx + (wy - cy) * ry ? -1.0 : 2.0 * len;
        }
        if (s < -0.02 * len || s > 1.02 * len) {
          found.add(new Clamped(w, first, s < 0 ? u : v));
        }
      }
    }
    return found;
  }

  /**
   * Straightens wire ends that are pressed against a corner of their pad's keep-off ring: the
   * corner point is dropped, so the trace runs from the pad centre straight to its next vertex.
   * That takes it over the wires of its own net that held it there (which is fine: one net, one
   * piece of copper). It is only done where the new segment keeps its distance from every foreign
   * trace and stays in free space or over its own pad, by as much as the wire keeps from foreign
   * copper beyond the base trace ({@code besides}).
   */
  static void mergePressedEnds(
      Map<Integer, List<double[]>> result,
      List<Pressed> pressed,
      PlanarMap pmap,
      Map<Integer, Integer> wireNet,
      Map<Integer, Double> half,
      Map<Integer, Double> besides,
      Board board) {
    List<Integer> ids = new ArrayList<>(result.keySet());
    List<LineString> lines = new ArrayList<>();
    for (int w : ids) {
      lines.add(Geo.line(result.get(w)));
    }
    Spatial.Tree tree = new Spatial.Tree(lines);
    Rules rules = board.rules;
    List<Pad> vias = new ArrayList<>();
    Set<Integer> faced = new HashSet<>();
    for (Pad p : board.padsOn(pmap.layer)) {
      if (p.isVia) {
        vias.add(p);
      }
      if (p.facing != null) {
        faced.add(p.padId);
      }
    }
    double widestHalf = 0.0;
    boolean any = false;
    for (double h : half.values()) {
      widestHalf = any ? pyMax(widestHalf, h) : h;
      any = true;
    }
    for (Pressed pr : pressed) {
      int w = pr.wire();
      boolean first = pr.atStart();
      double[] corner = pr.corner();
      List<double[]> line = result.get(w);
      int i = -1;
      for (int j = 0; j < line.size(); j++) {
        double[] p = line.get(j);
        if (Geo.hypot(p[0] - corner[0], p[1] - corner[1]) < 1e-6) {
          i = j;
          break;
        }
      }
      if (i < 0
          || !(1 <= i && i <= line.size() - 2)
          || (first && i != 1)
          || (!first && i != line.size() - 2)) {
        continue;
      }
      List<double[]> fresh = new ArrayList<>(line.subList(0, i));
      fresh.addAll(line.subList(i + 1, line.size()));
      LineString seg = Geo.line(line.get(i - 1), line.get(i + 1));
      // The new segment must lie in free space, or over the wire's own pad. (The free-space shape
      // is large: prepare it once per map, and only test the part of the segment that is outside
      // the pad's keep-off ring.)
      PreparedGeometry free = (PreparedGeometry) pmap.attached.get("_free_prepared");
      if (free == null) {
        free = PreparedGeometryFactory.prepare(Geo.buffer(pmap.freeSpace.free(), 1e-6));
        pmap.attached.put("_free_prepared", free);
      }
      Integer pad = endPad(pmap, line, first);
      if (pad != null && faced.contains(pad)) {
        // (the end of a differential pair routed as one: the trace leaves it by its front, and the
        // pad holds the pair's pins and leads behind that, which its two sides may not cross)
        continue;
      }
      Geometry ownPad = pad == null ? null : pmap.freeSpace.inflatedPads().get(pad);
      // (A trace wider than the base one, or of a class that asks more clearance, keeps that much
      // more from the copper the free space was cut out for: the pad beside its own.)
      double more = besides.getOrDefault(w, 0.0);
      Geometry room = more > 1e-9 ? Geo.buffer(seg, more - 1e-6) : seg;
      Geometry outside = ownPad == null ? room : Geo.difference(room, ownPad);
      if (!outside.isEmpty() && !free.contains(outside)) {
        continue;
      }
      // ... and clear of the vias, which are not part of the free space.
      int net = wireNet.get(w);
      if (rules.local()) {
        if (clearHere(seg, w, net, vias, result, wireNet, rules, pmap.layer)) {
          result.put(w, simplify(fresh));
        }
        continue;
      }
      double halfWidth = rules.width(net) / 2.0;
      boolean ok = true;
      for (Pad p : vias) {
        if (!(p.netId == net
            || seg.distance(p.shape) >= rules.against(net, rules.apart(p.netId, p.clearance)) + halfWidth)) {
          ok = false;
          break;
        }
      }
      for (int j :
          tree.dwithin(
              seg,
              rules.pitch() + 2 * widestHalf + rules.widestClearance() - rules.baseClearance() + 1e-3)) {
        int other = ids.get(j);
        if (other != w && !wireNet.get(other).equals(wireNet.get(w))) {
          if (seg.distance(lines.get(j))
              < rules.between(net, wireNet.get(other))
                  + (rules.width(net) + rules.width(wireNet.get(other))) / 2.0
                  - 1e-6) {
            ok = false;
            break;
          }
        }
      }
      if (ok) {
        result.put(w, simplify(fresh));
      }
    }
  }

  /**
   * Where local rules hold: whether the segment, at the widths and clearances of the places it may
   * be in (its two ends), keeps clear of the vias and of the other traces, piece by piece.
   */
  static boolean clearHere(
      LineString seg,
      int w,
      int net,
      List<Pad> vias,
      Map<Integer, List<double[]>> result,
      Map<Integer, Integer> wireNet,
      Rules rules,
      int layer) {
    long in = -1L;
    long maybe = 0L;
    double half = 0.0;
    for (org.locationtech.jts.geom.Coordinate c : seg.getCoordinates()) {
      long m = rules.maskAt(c.x, c.y, layer);
      in &= m;
      maybe |= m;
      half = pyMax(half, rules.widthIn(net, layer, m) / 2.0);
    }
    Locals.Side side = new Locals.Side(net, Locals.TRACK, layer, in, in, maybe);
    for (Pad p : vias) {
      if (p.netId != net
          && seg.distance(p.shape)
              < Drc.need(rules, side, Rules.side(p.netId, Locals.VIA, layer, rules.maskOf(p.shape, layer)), p.clearance) + half) {
        return false;
      }
    }
    double reach = rules.widestAny() + 2 * half + 1.0;
    for (var e : result.entrySet()) {
      int other = e.getKey();
      if (other == w || wireNet.get(other).equals(net) || e.getValue().size() < 2) {
        continue;
      }
      if (Geo.line(e.getValue()).distance(seg) > reach) {
        continue;
      }
      for (Drc.Piece p : Drc.pieces(rules, other, wireNet.get(other), e.getValue(), layer)) {
        if (seg.distance(p.line()) < rules.pair(side, p.side()) + half + p.half() - 1e-6) {
          return false;
        }
      }
    }
    return true;
  }

  /** Pad whose centre (or anchor) the given end of the polyline sits on. */
  static Integer endPad(PlanarMap pmap, List<double[]> line, boolean first) {
    double[] p = first ? line.get(0) : line.get(line.size() - 1);
    for (var e : pmap.padEnds().entrySet()) {
      double[] c = e.getValue();
      if (Math.abs(c[0] - p[0]) < 1e-9 && Math.abs(c[1] - p[1]) < 1e-9) {
        return e.getKey();
      }
    }
    return null;
  }

  /** Drop duplicate and collinear points. */
  public static List<double[]> simplify(List<double[]> line) {
    return simplify(line, 1e-9);
  }

  public static List<double[]> simplify(List<double[]> line, double eps) {
    List<double[]> out = new ArrayList<>();
    for (double[] p : line) {
      if (!out.isEmpty()) {
        double[] q = out.get(out.size() - 1);
        if (Geo.hypot(p[0] - q[0], p[1] - q[1]) < eps) {
          continue;
        }
      }
      while (out.size() >= 2) {
        double[] a = out.get(out.size() - 2);
        double[] b = out.get(out.size() - 1);
        double x1 = a[0];
        double y1 = a[1];
        double x2 = b[0];
        double y2 = b[1];
        double cross = (x2 - x1) * (p[1] - y1) - (y2 - y1) * (p[0] - x1);
        double dot = (x2 - x1) * (p[0] - x2) + (y2 - y1) * (p[1] - y2);
        if (Math.abs(cross) < eps && dot > 0) {
          out.remove(out.size() - 1);
        } else {
          break;
        }
      }
      out.add(p);
    }
    return out;
  }

  public static double polylineLength(List<double[]> line) {
    double sum = 0.0; // (Python's sum(): compensated)
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      sum += Geo.hypot(b[0] - a[0], b[1] - a[1]);
    }
    return sum;
  }

  /**
   * Length of the copper the traces of one layer make: where traces coincide (wires of one net on
   * a shared trunk, 11; nearer than {@code within} counts) it is counted once.
   */
  public static double copperLength(List<List<double[]>> lines, double within) {
    List<Geometry> drawn = new ArrayList<>();
    for (List<double[]> line : lines) {
      if (line.size() > 1) {
        drawn.add(Geo.buffer(Geo.line(line), within, 2));
      }
    }
    return drawn.isEmpty() ? 0.0 : Geo.union(drawn).getArea() / (2.0 * within);
  }

  public static double copperLength(List<List<double[]>> lines) {
    return copperLength(lines, 0.01);
  }

  // ---- realisation with repair ----

  /** {@link #realize(TopoState, Board, int)} with four repair rounds. */
  public static Realized realize(TopoState state, Board board) {
    return realize(state, board, 4);
  }

  /**
   * Relax, check, and where a trace comes out too close to another or to a via, give it the discs
   * it did not know of and pull again (13.2). One layer.
   *
   * <p>Returns (polylines, violations, wire_net).
   */
  public static Realized realize(TopoState state, Board board, int repairRounds) {
    PlanarMap pmap = state.map;
    Map<Integer, Integer> wireNet = new LinkedHashMap<>();
    for (var e : state.wirePath.entrySet()) {
      wireNet.put(e.getKey(), pmap.padNet.getOrDefault(pmap.edgeOwner[e.getValue().get(0).edge()], -1));
    }
    List<Pad> vias = new ArrayList<>();
    for (Pad p : board.padsOn(pmap.layer)) {
      if (p.isVia) {
        vias.add(p);
      }
    }
    Map<Integer, Map<CutKey, Cut>> cuts = new LinkedHashMap<>();
    Map<Integer, List<double[]>> bestLines = null;
    List<Drc.Violation> bestViolations = null;
    int bestCount = 0;
    double bestSum = 0.0;
    int bestRound = 0;
    int rounds = 0;
    StringBuilder perRound = new StringBuilder();
    Map<Integer, Integer> lastPer = null;
    Map<Integer, Set<CutKey>> lastKeys = null;
    boolean withdrawn = false;
    BANNED.set(new HashMap<>());
    if (CORRIDOR) {
      CORRIDOR_CTX.set(new Object[] {state, board});
      java.util.Arrays.fill(CORRIDOR_COUNT.get(), 0L);
    }
    Map<Integer, List<double[]>> lastLines = null;
    List<Drc.Violation> lastViolations = null;
    for (int round = 0; round < repairRounds + 1; round++) {
      rounds = round + 1;
      Report report = new Report();
      report.near = NEAR > 0 && round < repairRounds;
      Map<Integer, List<double[]>> lines = board.rules.split(relax(state, board, cuts, report), pmap.layer);
      if (Exact.EARLY) { // T18: the little the drawing falls short mended before it is judged
        lines = new LinkedHashMap<>(Exact.mend(board, lines, wireNet, pmap.layer, Exact.EARLY_MOST).polylines());
      }
      List<Drc.Violation> violations = Drc.check(board, lines, wireNet, pmap.layer);
      if (WITHDRAW) {
        // A wire whose violations went up since the last round loses the discs the repair gave
        // it, and they are not given again.
        Map<Integer, Integer> per = new HashMap<>();
        for (Drc.Violation v : violations) {
          for (int w : v.wires) {
            per.merge(w, 1, Integer::sum);
          }
        }
        if (lastPer != null) {
          for (var e : per.entrySet()) {
            int w = e.getKey();
            Map<CutKey, Cut> mine = cuts.get(w);
            if (mine != null && !mine.isEmpty() && e.getValue() > lastPer.getOrDefault(w, 0)) {
              Set<CutKey> take = new java.util.HashSet<>(mine.keySet());
              if (WITHDRAW_LAST && lastKeys != null) {
                take.removeAll(lastKeys.getOrDefault(w, Set.of())); // (only what the last round added)
              }
              if (!take.isEmpty()) {
                BANNED.get().computeIfAbsent(w, k -> new java.util.HashSet<>()).addAll(take);
                mine.keySet().removeAll(take);
                withdrawn = true;
              }
            }
          }
        }
        lastPer = per;
        lastKeys = new HashMap<>();
        for (var e : cuts.entrySet()) {
          lastKeys.put(e.getKey(), new java.util.HashSet<>(e.getValue().keySet()));
        }
      }
      if (WHY || Boolean.getBoolean("we.t1.corridorDebug")) {
        int nc = 0, ns = 0, nx = 0;
        for (Drc.Violation v : violations) {
          if (v.kind.equals("crossing")) nx++;
          else if (v.kind.equals("spacing")) ns++;
          else nc++;
        }
        perRound.append(round == 0 ? "" : ",").append(violations.size())
            .append("(c").append(nc).append(" s").append(ns).append(" x").append(nx).append(")");
        lastLines = lines;
        lastViolations = violations;
      }
      double compensated = 0.0; // (Python's sum(): compensated)
      for (Drc.Violation v : violations) {
        compensated += v.required - v.distance;
      }
      double sum = compensated;
      if (bestLines == null
          || violations.size() < bestCount
          || (violations.size() == bestCount && sum < bestSum)) {
        bestLines = lines;
        bestViolations = violations;
        bestCount = violations.size();
        bestSum = sum;
        bestRound = round;
      }
      Map<Integer, List<Touch>> touched = report.touched == null ? Map.of() : report.touched;
      boolean more = false;
      if (report.nearCuts != null) {
        for (double[] nc : report.nearCuts) {
          int w = (int) nc[0];
          List<Touch> tw = touched.get(w);
          if (tw != null && !tw.isEmpty()) {
            more |= cut(cuts, w, tw, new double[] {nc[1], nc[2]}, nc[3], nc[4], nc[5]);
          }
        }
      }
      for (Drc.Violation v : NEAR == 1 ? List.<Drc.Violation>of() : violations) {
        if (v.kind.equals("spacing")) {
          // Each of the two keeps clear of what the other is pulled against there.
          for (int pass = 0; pass < 2; pass++) {
            int a = v.wires[pass];
            int b = v.wires[1 - pass];
            Foot fb = foot(touched.get(b), v.at);
            Foot fa = foot(touched.get(a), v.at);
            double[] mine = fa.foot();
            double[] footB = fb.foot();
            double[] along = fb.along();
            // which side of b the wire a is on
            double side = along[0] * (mine[1] - footB[1]) - along[1] * (mine[0] - footB[0]);
            List<Touch> tb = touched.get(b);
            for (int q = fb.i(); q < Math.min(fb.i() + 2, tb.size()); q++) {
              Touch t = tb.get(q);
              if (t.on() * side <= 0.0) { // only what lies on the far side of b (or is an end of b)
                more |= cutAll(state, report.spacing, cuts, touched, a, v.at, t.x(), t.y(), t.r() + v.required);
              }
            }
          }
        } else if (v.kind.equals("clearance")) {
          for (Pad p : vias) {
            // (T18: the via as its circle, as the check measures it then)
            double reach = p.radius / (board.rules.atRule ? 1.0 : Math.cos(Math.PI / 16.0)) + v.required;
            double[] c = p.centre();
            if (p.netId != wireNet.get(v.wires[0]) && Geo.hypot(c[0] - v.at[0], c[1] - v.at[1]) < reach) {
              more |= cutAll(state, report.spacing, cuts, touched, v.wires[0], v.at, c[0], c[1], reach);
            }
          }
        }
      }
      if (!more && !withdrawn) {
        break;
      }
      withdrawn = false;
    }
    if (CORRIDOR && Boolean.getBoolean("we.t1.corridorDebug")) {
      System.err.println("corridor-debug layer " + pmap.layer + " rounds " + perRound + " best " + bestRound
          + " left " + bestViolations + " counts " + java.util.Arrays.toString(CORRIDOR_COUNT.get()));
    }
    if (CORRIDOR) {
      CORRIDOR_CTX.remove();
      long[] cc = CORRIDOR_COUNT.get();
      perRound.append(" corridor ").append(cc[0]).append(" capped ").append(cc[1])
          .append(" dropped ").append(cc[2]).append(" outside ").append(cc[3])
          .append(" (in other triangles ").append(cc[10]).append(" in copper ").append(cc[11]).append(")")
          .append(" by gate-not-crossed ").append(cc[4]).append(" (with wires ").append(cc[8]).append(" empty ").append(cc[9])
          .append(") gate-beyond ").append(cc[5]).append(" copper ").append(cc[6]).append(" fit-if-nothing-kept ").append(cc[7]);
    }
    if (WHY && !bestViolations.isEmpty()) {
      why(state, cuts, lastLines, lastViolations, bestRound, rounds, perRound.toString());
    }
    return new Realized(bestLines, bestViolations, wireNet);
  }

  /** T9 measurement ({@code -Dwe.t1.relaxWhy}): why the repair left what it left. */
  public static final boolean WHY = Boolean.getBoolean("we.t1.relaxWhy");

  /** Per state, what {@link #why} found (read and removed by the router's stage log). */
  public static final Map<TopoState, List<String>> WHY_FOUND =
      java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

  private static void why(
      TopoState state, Map<Integer, Map<CutKey, Cut>> cuts, Map<Integer, List<double[]>> lines,
      List<Drc.Violation> violations, int bestRound, int rounds, String perRound) {
    Map<String, Integer> count = new java.util.TreeMap<>();
    count.put("best round " + bestRound + " of " + rounds + " [" + perRound + "]", 1);
    List<String> details = new ArrayList<>();
    for (Drc.Violation v : violations) {
      String verdict = "none";
      for (int w : v.wires) {
        Map<CutKey, Cut> mine = cuts.get(w);
        if (mine == null) {
          continue;
        }
        List<double[]> line = lines.get(w);
        for (Cut c : mine.values()) {
          double toAt = Geo.hypot(c.x() - v.at[0], c.y() - v.at[1]);
          if (toAt > c.r() + 0.5) {
            continue;
          }
          double gap = line == null ? Double.NaN : distanceTo(line, c.x(), c.y());
          String here = gap >= c.r() - 2e-3 ? "honoured" : "ignored";
          if (here.equals("ignored") && details.size() < 6) {
            details.add(String.format(java.util.Locale.ROOT,
                "ignored %s wire %d disc %.3f,%.3f r %.3f gap %.3f left %s place %d until %d of %d cuts",
                v.kind, w, c.x(), c.y(), c.r(), gap, c.left(), c.place(), c.until(), mine.size()));
          }
          if (verdict.equals("none") || here.equals("ignored")) {
            verdict = here;
          }
        }
      }
      count.merge(v.kind + "-" + verdict, 1, Integer::sum);
    }
    WHY_FOUND.computeIfAbsent(state, k -> new ArrayList<>()).add("relax why " + count);
    for (String dline : details) {
      WHY_FOUND.get(state).add("  " + dline);
    }
  }

  private static double distanceTo(List<double[]> line, double x, double y) {
    double best = Double.POSITIVE_INFINITY;
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] p = line.get(i);
      double[] q = line.get(i + 1);
      double dx = q[0] - p[0];
      double dy = q[1] - p[1];
      double l2 = dx * dx + dy * dy;
      double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((x - p[0]) * dx + (y - p[1]) * dy) / l2));
      best = Math.min(best, Geo.hypot(p[0] + t * dx - x, p[1] + t * dy - y));
    }
    return best;
  }

  /**
   * {@link #cut} for wire w, and for the wires that pass on its far side from the disc: they get
   * the same disc, wider by what they keep from w and from each other. (Pushing one wire of a
   * bundle out pushes the rest: left to themselves they found out a round at a time, one wire a
   * round, and the rounds ran out.) The far side is told at the gate of w nearest to the trouble.
   */
  static boolean cutAll(
      TopoState state,
      Spacing spacing,
      Map<Integer, Map<CutKey, Cut>> cuts,
      Map<Integer, List<Touch>> touched,
      int w,
      double[] at,
      double x,
      double y,
      double r) {
    boolean more = cut(cuts, w, touched.get(w), at, x, y, r);
    PlanarMap pmap = state.map;
    List<Step> steps = state.wirePath.get(w);
    if (steps == null || spacing == null) {
      return more;
    }
    int gate = -1;
    double nearest = Double.MAX_VALUE;
    for (Step step : steps) {
      int e = step.edge();
      if (pmap.edgeKind[e] != PlanarMap.GATE) {
        continue;
      }
      int u = pmap.edgeV[2 * e];
      int v = pmap.edgeV[2 * e + 1];
      double dx = pmap.vx[v] - pmap.vx[u];
      double dy = pmap.vy[v] - pmap.vy[u];
      double t = ((at[0] - pmap.vx[u]) * dx + (at[1] - pmap.vy[u]) * dy) / (dx * dx + dy * dy);
      t = pyMin(1.0, pyMax(0.0, t));
      double dist = Geo.hypot(at[0] - pmap.vx[u] - t * dx, at[1] - pmap.vy[u] - t * dy);
      if (dist < nearest) {
        nearest = dist;
        gate = e;
      }
    }
    if (gate < 0) {
      return more;
    }
    IntList row = state.gateOrder.get(gate);
    int k = row.index(w);
    if (k < 0) {
      return more;
    }
    // Along the gate, from its first end to its second, the wires stand in the order of the row:
    // the disc lies towards one end as seen from where w's trace is, the far side is the other.
    int u = pmap.edgeV[2 * gate];
    int v = pmap.edgeV[2 * gate + 1];
    double[] mine = foot(touched.get(w), at).foot();
    double towards = (x - mine[0]) * (pmap.vx[v] - pmap.vx[u]) + (y - mine[1]) * (pmap.vy[v] - pmap.vy[u]);
    if (Math.abs(towards) < 1e-9) {
      return more;
    }
    int step = towards < 0.0 ? 1 : -1;
    int vertex = towards < 0.0 ? u : v;
    double total = r;
    if (CUT_ROOM) {
      // A disc may not push w out through the far side of its corridor: from the disc's centre to
      // the gate's other end there must be room for the disc and for what w keeps from that end.
      Map<CutKey, Cut> wCuts = cuts.get(w);
      int opposite = towards < 0.0 ? v : u;
      if (!roomFor(pmap, row, k, -step, opposite, spacing, x, y, r)) {
        if (wCuts != null) {
          wCuts.remove(new CutKey(Num.round(x, 5), Num.round(y, 5), true));
          wCuts.remove(new CutKey(Num.round(x, 5), Num.round(y, 5), false));
        }
        return false;
      }
    }
    for (int i = k + step; 0 <= i && i < row.size(); i += step) {
      int other = row.get(i);
      total += spacing.of(row.get(i - step), other, vertex);
      List<Touch> theirs = touched.get(other);
      if (theirs != null && !theirs.isEmpty()) {
        if (CUT_CAP) {
          // only a wire that comes within the disc needs it; the ones beyond it are further still
          Foot f = foot(theirs, new double[] {x, y});
          if (Geo.hypot(f.foot()[0] - x, f.foot()[1] - y) >= total - 1e-9) {
            break;
          }
        }
        if (CUT_ROOM && !roomFor(pmap, row, i, -step, towards < 0.0 ? v : u, spacing, x, y, total)) {
          break;
        }
        more |= cut(cuts, other, theirs, at, x, y, total);
      }
    }
    return more;
  }

  /**
   * T9 ({@code -Dwe.t1.corridor}, on by default since 2026-11-25; false turns it off): every disc added to a wire (the repair's, the near
   * discs) is a wish, held only as far as the wire's corridor lets it move: from the disc's centre
   * through the trace, the trace may go up to the first side of its corridor it would cross (a wall,
   * a gate it does not cross, a gate it crosses but beyond the triangles of its way), less what it
   * keeps from that side. Gates it crosses are passed through.
   */
  public static final boolean CORRIDOR =
      Boolean.parseBoolean(System.getProperty("we.t1.corridor", "true"));

  /** With {@link #CORRIDOR} ({@code -Dwe.t1.corridorEmpty}, 3): how many empty triangles beyond its corridor a trace may bulge into. */
  public static final int CORRIDOR_EMPTY = Integer.getInteger("we.t1.corridorEmpty", 3);

  /** (state, board) of the layer being drawn, for {@link #CORRIDOR} (a layer is drawn on one thread). */
  static final ThreadLocal<Object[]> CORRIDOR_CTX = new ThreadLocal<>();

  /** Per thread: discs given, discs made smaller, discs dropped (no room), feet outside the corridor. */
  static final ThreadLocal<long[]> CORRIDOR_COUNT = ThreadLocal.withInitial(() -> new long[12]);

  /**
   * How far from (cx, cy) the trace of w, now at {@code foot}, can be pushed along the line from the
   * centre through the foot and stay in its corridor: at most r.
   */
  public static double corridorCap(TopoState state, Board board, int w, double[] foot, double cx, double cy, double r) {
    PlanarMap pmap = state.map;
    List<Step> steps = state.wirePath.get(w);
    if (steps == null || steps.size() < 2) {
      return r;
    }
    double dx = foot[0] - cx;
    double dy = foot[1] - cy;
    double dist = Geo.hypot(dx, dy);
    if (dist < 1e-9) {
      return r;
    }
    dx /= dist;
    dy /= dist;
    Set<Integer> tris = new HashSet<>();
    Set<Integer> crossed = new HashSet<>();
    for (int i = 0; i < steps.size(); i++) {
      crossed.add(steps.get(i).edge());
      if (i >= 1 && steps.get(i).tri() >= 0) {
        tris.add(steps.get(i).tri());
      }
    }
    // the triangle of the way the foot is in
    int t = -1;
    for (int q : tris) {
      if (inTriangle(pmap, q, foot[0], foot[1], 1e-7)) {
        t = q;
        break;
      }
    }
    if (t < 0) {
      // where is it then: in no triangle (inside copper: its pad or via) or in another triangle
      boolean inAny = false;
      for (int q = 0; WHY && q < pmap.triV.length / 3 && !inAny; q++) {
        inAny = inTriangle(pmap, q, foot[0], foot[1], 1e-7);
      }
      CORRIDOR_COUNT.get()[inAny ? 10 : 11]++;
      CORRIDOR_COUNT.get()[3]++;
      return r; // (the trace is out of its corridor already: nothing to hold to)
    }
    int ownA = pmap.edgeOwner[steps.get(0).edge()];
    int ownB = pmap.edgeOwner[steps.get(steps.size() - 1).edge()];
    int net = pmap.padNet.getOrDefault(ownA, -1);
    double beside = board.rules.extra(net) + board.rules.clearanceExtra(net);
    double halfSpace = board.rules.pitch() / 2.0 + beside;
    double s = dist;
    int from = -1;
    int spill = 0;
    for (int iter = 0; iter < 1000; iter++) {
      double best = Double.POSITIVE_INFINITY;
      int bestE = -1;
      for (int j = 0; j < 3; j++) {
        int e = pmap.triE[3 * t + j];
        if (e == from) {
          continue;
        }
        double p = rayHits(cx, cy, dx, dy, pmap.vx[pmap.edgeV[2 * e]], pmap.vy[pmap.edgeV[2 * e]],
            pmap.vx[pmap.edgeV[2 * e + 1]], pmap.vy[pmap.edgeV[2 * e + 1]]);
        if (p > s + 1e-9 && p < best) { // (strictly ahead: the trace may lie on the side it starts from)
          best = p;
          bestE = e;
        }
      }
      if (bestE < 0) {
        return r;
      }
      int e = bestE;
      int other = pmap.edgeT[2 * e] == t ? pmap.edgeT[2 * e + 1] : pmap.edgeT[2 * e];
      if (crossed.contains(e) && other >= 0 && tris.contains(other)) {
        t = other;
        s = best;
        from = e;
        continue;
      }
      if (CORRIDOR_EMPTY > spill && pmap.edgeKind[e] == PlanarMap.GATE && !crossed.contains(e)
          && other >= 0 && state.gateOrder.get(e).size() == 0) {
        // a gate no wire crosses: the triangle beyond is free for the trace to bulge into
        spill++;
        t = other;
        s = best;
        from = e;
        continue;
      }
      double keep;
      if (pmap.edgeKind[e] == PlanarMap.GATE) {
        keep = halfSpace;
      } else if (pmap.edgeKind[e] == PlanarMap.TERMINAL
          && (pmap.edgeOwner[e] == ownA || pmap.edgeOwner[e] == ownB
              || (net >= 0 && pmap.padNet.getOrDefault(pmap.edgeOwner[e], -1) == net))) {
        return r; // (copper of its own net: the trace may run over it)
      } else {
        keep = beside;
      }
      int a = pmap.edgeV[2 * e];
      int b = pmap.edgeV[2 * e + 1];
      double ex = pmap.vx[b] - pmap.vx[a];
      double ey = pmap.vy[b] - pmap.vy[a];
      double sin = Math.abs(dx * ey - dy * ex) / Geo.hypot(ex, ey);
      double cap = Math.min(r, best - keep / Math.max(sin, 0.25));
      if (cap <= dist + 1e-6) {
        // why: 4 gate not crossed, 5 gate crossed beyond the way, 6 copper; 7 fits with nothing kept
        long[] cc = CORRIDOR_COUNT.get();
        boolean gate = pmap.edgeKind[e] == PlanarMap.GATE;
        cc[gate ? (crossed.contains(e) ? 5 : 4) : 6]++;
        if (Boolean.getBoolean("we.t1.corridorDebug")) {
          System.err.println("corridor-drop w " + w + " net " + net + " kind " + pmap.edgeKind[e] + " owner " + pmap.edgeOwner[e]
              + " ownerNet " + pmap.padNet.getOrDefault(pmap.edgeOwner[e], -1) + " dist " + dist + " boundary " + best
              + " keep " + keep + " sin " + sin + " want " + r + " centre " + cx + "," + cy + " foot " + foot[0] + "," + foot[1]
              + " beside " + beside + " extra " + board.rules.extra(net));
        }
        if (best > dist + 1e-6) {
          cc[7]++;
        }
        if (gate && !crossed.contains(e)) {
          // is the gate not crossed one with wires on it (another wire's way) or empty
          cc[state.gateOrder.get(e).size() > 0 ? 8 : 9]++;
        }
      }
      return cap;
    }
    return r;
  }

  /** Where the ray from (cx, cy) along (dx, dy) meets segment a-b, as distance along the ray; -1 if not. */
  static double rayHits(double cx, double cy, double dx, double dy, double ax, double ay, double bx, double by) {
    double sx = bx - ax;
    double sy = by - ay;
    double den = dx * sy - dy * sx;
    if (Math.abs(den) < 1e-15) {
      return -1;
    }
    double qx = ax - cx;
    double qy = ay - cy;
    double p = (qx * sy - qy * sx) / den;
    double u = (qx * dy - qy * dx) / den;
    return u >= -1e-9 && u <= 1 + 1e-9 ? p : -1;
  }

  public static boolean inTriangle(PlanarMap pmap, int t, double x, double y, double tol) {
    double[] px = new double[3];
    double[] py = new double[3];
    for (int k = 0; k < 3; k++) {
      px[k] = pmap.vx[pmap.triV[3 * t + k]];
      py[k] = pmap.vy[pmap.triV[3 * t + k]];
    }
    double d1 = (x - px[1]) * (py[0] - py[1]) - (px[0] - px[1]) * (y - py[1]);
    double d2 = (x - px[2]) * (py[1] - py[2]) - (px[1] - px[2]) * (y - py[2]);
    double d3 = (x - px[0]) * (py[2] - py[0]) - (px[2] - px[0]) * (y - py[0]);
    boolean neg = d1 < -tol || d2 < -tol || d3 < -tol;
    boolean pos = d1 > tol || d2 > tol || d3 > tol;
    return !(neg && pos);
  }

  /** T9 experiment ({@code -Dwe.t1.cutRoom}): a repair disc only where the corridor has room for it. */
  public static final boolean CUT_ROOM = Boolean.getBoolean("we.t1.cutRoom");

  /**
   * T9 experiment ({@code -Dwe.t1.withdraw}): a wire that a repair round made worse loses the
   * repair's discs, for good (per drawing of a layer; the set is the thread's, as a layer is drawn on
   * one thread).
   */
  public static final boolean WITHDRAW = Boolean.getBoolean("we.t1.withdraw");

  /** With {@link #WITHDRAW} ({@code -Dwe.t1.withdrawLast}): only the discs the last round added are taken back. */
  public static final boolean WITHDRAW_LAST = Boolean.getBoolean("we.t1.withdrawLast");

  static final ThreadLocal<Map<Integer, Set<CutKey>>> BANNED = ThreadLocal.withInitial(HashMap::new);

  /**
   * Whether the wire at place k of a gate's row can keep r from (x, y) and still what it keeps from
   * the gate's end {@code end}, the wires from it to that end (going {@code dir} along the row)
   * between: the distance from the centre to that end has to hold both.
   */
  static boolean roomFor(PlanarMap pmap, IntList row, int k, int dir, int end, Spacing spacing, double x, double y, double r) {
    double keepEnd = 0.0;
    for (int i = k; 0 <= i + dir && i + dir < row.size(); i += dir) {
      keepEnd += spacing.of(row.get(i), row.get(i + dir), end);
    }
    return Geo.hypot(pmap.vx[end] - x, pmap.vy[end] - y) >= r + keepEnd - 1e-9;
  }

  /**
   * T9 experiment ({@code -Dwe.t1.cutCap}): the repair passes a disc on along the gate only to wires
   * that come within it, and never gives a wire a disc on the other side of one it has there.
   */
  public static final boolean CUT_CAP = Boolean.getBoolean("we.t1.cutCap");

  /** What {@link #foot} finds: the disc touched last before the spot, the point, the direction. */
  record Foot(int i, double[] foot, double[] along) {}

  /**
   * Where a trace is nearest to {@code at}: (the disc it touched last before that, the point on the
   * trace, its direction there).
   */
  static Foot foot(List<Touch> touched, double[] at) {
    double bestGap = 0.0;
    Foot best = null;
    for (int i = 0; i < touched.size(); i++) {
      Touch t = touched.get(i);
      double x = t.x();
      double y = t.y();
      double r = t.r();
      int on = t.on();
      double[] come = t.come();
      double[] go = t.go();
      if (r > 0.0) { // on the arc round this disc
        double dx = at[0] - x;
        double dy = at[1] - y;
        double n = Geo.hypot(dx, dy);
        double turn =
            Num.floorMod((Math.atan2(dy, dx) - Math.atan2(come[1] - y, come[0] - x)) * on, 2.0 * Math.PI);
        double span =
            Num.floorMod(
                (Math.atan2(go[1] - y, go[0] - x) - Math.atan2(come[1] - y, come[0] - x)) * on,
                2.0 * Math.PI);
        if (n > 0.0 && turn <= span && (best == null || Math.abs(n - r) < bestGap)) {
          bestGap = Math.abs(n - r);
          best =
              new Foot(i, new double[] {x + r * dx / n, y + r * dy / n}, new double[] {-on * dy, on * dx});
        }
      }
      if (i + 1 < touched.size() || i == 0) {
        // on the straight run to the next (a trace of no length: its one point)
        double ax = go[0];
        double ay = go[1];
        double[] next = touched.get(Math.min(i + 1, touched.size() - 1)).come();
        double bx = next[0];
        double by = next[1];
        double dx = bx - ax;
        double dy = by - ay;
        double n2 = dx * dx + dy * dy;
        double t2 =
            n2 == 0.0 ? 0.0 : pyMin(1.0, pyMax(0.0, ((at[0] - ax) * dx + (at[1] - ay) * dy) / n2));
        double px = ax + t2 * dx;
        double py = ay + t2 * dy;
        double gap = Geo.hypot(at[0] - px, at[1] - py);
        if (best == null || gap < bestGap) {
          bestGap = gap;
          best = new Foot(i, new double[] {px, py}, new double[] {dx, dy});
        }
      }
    }
    return best;
  }

  /**
   * Gives wire w a disc to keep clear of, by where its trace runs now: after the disc it touched
   * last, on the side the disc's centre lies. False if it had that already.
   */
  static boolean cut(
      Map<Integer, Map<CutKey, Cut>> cuts,
      int w,
      List<Touch> touched,
      double[] at,
      double x,
      double y,
      double r) {
    Foot f = foot(touched, at);
    int i = f.i();
    double[] foot = f.foot();
    double[] along = f.along();
    boolean left = along[0] * (y - foot[1]) - along[1] * (x - foot[0]) > 0.0;
    Map<CutKey, Cut> known = cuts.computeIfAbsent(w, k -> new LinkedHashMap<>());
    CutKey key = new CutKey(Num.round(x, 5), Num.round(y, 5), left);
    if (WITHDRAW) {
      Set<CutKey> banned = BANNED.get().get(w);
      if (banned != null && banned.contains(key)) {
        return false;
      }
    }
    if (CUT_CAP && known.containsKey(new CutKey(key.x(), key.y(), !left))) {
      return false; // (a disc there on its other side already: the two cannot both hold)
    }
    if (CORRIDOR) {
      Object[] ctx = CORRIDOR_CTX.get();
      if (ctx != null) {
        double capped = corridorCap((TopoState) ctx[0], (Board) ctx[1], w, foot, x, y, r);
        if (capped <= Geo.hypot(foot[0] - x, foot[1] - y) + 1e-6) {
          CORRIDOR_COUNT.get()[2]++;
          return false; // (the corridor leaves it no room to move away from the disc)
        }
        if (capped < r) {
          CORRIDOR_COUNT.get()[1]++;
        }
        CORRIDOR_COUNT.get()[0]++;
        r = capped;
      }
    }
    Cut had = known.get(key);
    if (had != null && had.r() >= r - 1e-9) {
      return false;
    }
    known.put(
        key,
        new Cut(
            touched.get(i).place(),
            touched.get(Math.min(i + 1, touched.size() - 1)).place(),
            x,
            y,
            r,
            left,
            foot[0],
            foot[1],
            along[0],
            along[1]));
    return true;
  }
}
