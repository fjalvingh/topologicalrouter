package to.etc.weaveengine.realize;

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
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Spatial;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Site;
import to.etc.weaveengine.topo.Sites;
import to.etc.weaveengine.topo.Step;
import to.etc.weaveengine.topo.TopoState;
import to.etc.weaveengine.util.IntList;
import to.etc.weaveengine.util.Num;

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
  }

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
      this.view = board.rules.view(board.nets().keySet());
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
      if (view == null) {
        return half.get(w) + more.get(w);
      }
      int n = wireNet.get(w);
      return (view.width(n, p, true) - view.baseWidth(p)) / 2.0
          + view.ask(n, Locals.TRACK, p)
          - view.baseClearance(p);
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
        double[] out = keep(row, vertex, via, net, p, free);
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
            out = keep(row, vertex, via, net, p, free);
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
        kept.put(key, got);
      }
      return got;
    }

    /** {@link #keep(int, int)} for the wires of a gate, listed from the vertex on, at a place. */
    private double[] keep(int[] row, int vertex, double via, int net, Locals.Place p, boolean free) {
      double total = free || own.get(row[0]).contains(vertex) ? 0.0 : beside(row[0], p);
      double[] out = new double[row.length];
      for (int i = 0; i < row.length; i++) {
        int w = row[i];
        if (i != 0) {
          total += spacing(row[i - 1], w, p);
        }
        if (via != 0.0 && wireNet.get(w) != net && !own.get(w).contains(vertex)) {
          total = pyMax(total, via + beside(w, p));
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
      for (Disc disc : discs) {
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
        List<Disc> discs = new ArrayList<>(had.discs);
        sleeves.put(w, discs);
        // Discs from the repair loop. Each goes between the two discs the trace touched either side
        // of the trouble: after the last one on its own side that the trace passes before it (and
        // never among the window ends, the first two and last two).
        List<Cut> mine = sortedCuts(cuts == null ? null : cuts.get(w));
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
    for (Pad p : board.padsOn(pmap.layer)) {
      if (p.isVia) {
        vias.add(p);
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
    for (int round = 0; round < repairRounds + 1; round++) {
      Report report = new Report();
      Map<Integer, List<double[]>> lines = board.rules.split(relax(state, board, cuts, report), pmap.layer);
      List<Drc.Violation> violations = Drc.check(board, lines, wireNet, pmap.layer);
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
      }
      Map<Integer, List<Touch>> touched = report.touched == null ? Map.of() : report.touched;
      boolean more = false;
      for (Drc.Violation v : violations) {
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
            double reach = p.radius / Math.cos(Math.PI / 16.0) + v.required;
            double[] c = p.centre();
            if (p.netId != wireNet.get(v.wires[0]) && Geo.hypot(c[0] - v.at[0], c[1] - v.at[1]) < reach) {
              more |= cutAll(state, report.spacing, cuts, touched, v.wires[0], v.at, c[0], c[1], reach);
            }
          }
        }
      }
      if (!more) {
        break;
      }
    }
    return new Realized(bestLines, bestViolations, wireNet);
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
    for (int i = k + step; 0 <= i && i < row.size(); i += step) {
      int other = row.get(i);
      total += spacing.of(row.get(i - step), other, vertex);
      List<Touch> theirs = touched.get(other);
      if (theirs != null && !theirs.isEmpty()) {
        more |= cut(cuts, other, theirs, at, x, y, total);
      }
    }
    return more;
  }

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
