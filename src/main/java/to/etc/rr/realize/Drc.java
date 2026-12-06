package to.etc.rr.realize;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.linearref.LengthIndexedLine;
import org.locationtech.jts.operation.distance.DistanceOp;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;

/**
 * Design-rule check (realize/drc.py, design section 13.2). JTS in batch, via an STRtree.
 *
 * <p>The violations come in the order of the traces, and for each trace in the order of the
 * copper (or the other trace) it is too close to. The Python lists them in the order its STRtree
 * returns its matches, which is the tree's own order; the same violations, in another order where
 * one trace has more than one.
 */
public final class Drc {
  /** mm. Traces are simplified to within half a micron, so allow one micron. */
  public static final double TOL = 1e-3;

  /**
   * The part of the routing margin ({@code Rules.margin}, already in every clearance) a trace may
   * come into before the check objects. The margin is there so that nothing is written exactly on
   * a rule; the realised geometry falls short of its aim by a few micrometres here and there (the
   * relaxation's tolerance), and on km11g-big 22 of a variant's 37 violations were such, every one
   * still clear of the board's own rule, and design-rule repair tore connections up for them.
   * What is left of the margin (a fifth: 2 um of 10) is four times what a trace is simplified
   * by. At a half, a trace leaving a fine-pitch pad beside one that passes (0.353 mm apart where
   * the board asks 0.35 and the routing aims at 0.36) cost its connection.
   */
  public static final double MARGIN_SLACK = 0.8;

  /**
   * mm: what a trace may be short of the rule itself with {@code Rules.AT_RULE}: the resolution of
   * the session file. A trace through a passage that is exactly the rule has no room to be
   * anywhere else, and is where it is to a rounding.
   */
  public static final double GRID = 1e-4;

  /**
   * How far inside its clearance (the margin in it) a trace may come before {@link #check}
   * objects. With {@code Rules.AT_RULE} the whole margin and {@link #GRID}: the drawing gives the
   * margin up where a gate has no room for it, and what counts is the rule.
   */
  public static double slack(Rules rules) {
    if (rules.atRule && rules.margin > 0.0) {
      return rules.margin + GRID;
    }
    return Math.max(TOL, rules.margin * MARGIN_SLACK);
  }

  private Drc() {}

  /** One violation: "clearance", "outline", "spacing" or "crossing". */
  public static final class Violation {
    public final String kind;
    public final int[] wires;
    public final double distance;
    public final double required;
    public final double[] at;
    public final int layer;

    /**
     * For a "clearance": the copper the trace came too near, a pad (a via is a pad too) or else an
     * obstacle; null for the other kinds. Only read by reports (the T1 count by partner, {@code
     * -Dwe.t1.kinds}).
     */
    public Pad pad;

    public Obstacle obstacle;

    public Violation(String kind, int[] wires, double distance, double required, double[] at, int layer) {
      this.kind = kind;
      this.wires = wires;
      this.distance = distance;
      this.required = required;
      this.at = at;
      this.layer = layer;
    }

    @Override
    public String toString() {
      return "Violation("
          + kind
          + ", "
          + Arrays.toString(wires)
          + ", "
          + distance
          + ", "
          + required
          + ", "
          + Arrays.toString(at)
          + ", "
          + layer
          + ")";
    }
  }

  /**
   * Copper of a layer: its shape and net, what it asks of its own beyond the rules ({@link
   * Rules#apart}: 0, nothing) and what it is to them.
   */
  record Copper(Geometry shape, int net, double own, Locals.Side side, Pad pad, Obstacle obstacle) {}

  /**
   * A layer's copper with its index and reach, made once for a run of checks of one layer while the
   * board does not change ({@link Exact#mend}).
   */
  public record Fixed(Board board, int layer, List<Copper> copper, Spatial.Tree tree, double far) {}

  /** The copper of {@code layer} as it is now. */
  public static Fixed fixed(Board board, int layer) {
    Rules rules = board.rules;
    List<Copper> copper = copper(board, layer);
    List<Geometry> shapes = new ArrayList<>();
    double far = rules.widestAny();
    for (Copper c : copper) {
      shapes.add(c.shape());
      far = Math.max(far, rules.apart(c.net(), c.own()));
    }
    return new Fixed(board, layer, copper, new Spatial.Tree(shapes), far);
  }

  /** The copper of a layer: pads, then obstacles. */
  private static List<Copper> copper(Board board, int layer) {
    Rules rules = board.rules;
    List<Copper> copper = new ArrayList<>();
    for (Pad p : board.padsOn(layer)) {
      int kind = p.isVia ? Locals.VIA : Locals.PAD;
      copper.add(new Copper(p.shape, p.netId, p.clearance, Rules.side(p.netId, kind, layer, rules.maskOf(p.shape, layer)), p, null));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(new Copper(o.shape, o.netId, o.clearance, Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer)), null, o));
    }
    return copper;
  }

  /**
   * A stretch of a trace that lies inside or outside each area all along (the whole trace, without
   * local rules): its line, half its width there, and what it is to the rules.
   */
  public record Piece(int wire, int net, LineString line, double half, Locals.Side side) {}

  /** The pieces of a trace on {@code layer} ({@link Locals#split}), in order. */
  public static List<Piece> pieces(Rules rules, int wire, int net, List<double[]> polyline, int layer) {
    if (!rules.local()) {
      return List.of(new Piece(wire, net, Geo.line(polyline), rules.width(net) / 2.0, Rules.track(net, layer, 0L)));
    }
    List<double[]> line = rules.locals.split(polyline, layer);
    List<Piece> out = new ArrayList<>();
    int from = 0;
    long mask = -1;
    for (int s = 0; s + 1 < line.size(); s++) {
      double[] a = line.get(s);
      double[] b = line.get(s + 1);
      long m = rules.maskAt((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0, layer);
      if (s > 0 && m != mask) {
        out.add(piece(rules, wire, net, line.subList(from, s + 1), layer, mask));
        from = s;
      }
      mask = m;
    }
    out.add(piece(rules, wire, net, line.subList(from, line.size()), layer, mask));
    return out;
  }

  private static Piece piece(Rules rules, int wire, int net, List<double[]> pts, int layer, long mask) {
    return new Piece(wire, net, Geo.line(pts), rules.widthIn(net, layer, mask) / 2.0, Rules.track(net, layer, mask));
  }

  /** What a trace keeps from foreign copper: the rules' clearance, or what the copper asks of its own. */
  public static double need(Rules rules, Locals.Side trace, Locals.Side copper, double own) {
    double c = rules.pair(trace, copper);
    return own > 0 ? Math.max(c, own + rules.margin) : c;
  }

  /** Checks the traces of one layer against that layer's copper, the board edge and each other. */
  public static List<Violation> check(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer) {
    // (T18, Rules.atRule: a round pad or via measured as its circle, as KiCad measures it)
    return check(board, polylines, wireNet, layer, slack(board.rules), 0.0, null, board.rules.atRule, null);
  }

  /**
   * The check against the board's own rules, exactly (T18): the safety margin taken off what is
   * required, and no slack. {@code required} is then the rule itself.
   */
  public static List<Violation> checkExact(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer) {
    return check(board, polylines, wireNet, layer, 0.0, board.rules.margin, null, true, null);
  }

  /** {@link #checkExact}, only the violations of the wires {@code only} (with anything). */
  public static List<Violation> checkExactFor(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer,
      java.util.Set<Integer> only, Fixed fixed) {
    return check(board, polylines, wireNet, layer, 0.0, board.rules.margin, only, true, fixed);
  }

  /**
   * {@code only}: just the violations of these wires (null: all); {@code circles}: a round pad
   * measured as its circle (its centre less its radius), not as the polygon drawn round it.
   */
  private static List<Violation> check(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer,
      double slack, double less, java.util.Set<Integer> only, boolean circles, Fixed given) {
    Rules rules = board.rules;
    List<Violation> out = new ArrayList<>();
    List<Piece> pieces = new ArrayList<>();
    for (var e : polylines.entrySet()) {
      if (e.getValue().size() >= 2) {
        pieces.addAll(pieces(rules, e.getKey(), wireNet.getOrDefault(e.getKey(), -1), e.getValue(), layer));
      }
    }
    if (pieces.isEmpty()) {
      return out;
    }
    double widest = Double.NEGATIVE_INFINITY;
    for (Piece p : pieces) {
      widest = Math.max(widest, p.half());
    }
    double edge = rules.outlineInset() - rules.baseWidth() / 2.0;

    // Trace centreline to foreign copper and keepouts: at least s + t/2, s the larger of what the
    // copper asks and the trace's class (or what the local rules say for the two).
    Fixed fixed = given != null ? given : fixed(board, layer);
    List<Copper> copper = fixed.copper();
    if (!copper.isEmpty()) {
      double far = fixed.far();
      Spatial.Tree tree = fixed.tree();
      for (Piece p : pieces) {
        if (only != null && !only.contains(p.wire())) {
          continue;
        }
        for (int c : tree.dwithin(p.line(), far + widest - slack)) {
          int net = copper.get(c).net();
          if (net >= 0 && net == p.net()) {
            continue;
          }
          double need = need(rules, p.side(), copper.get(c).side(), copper.get(c).own()) + p.half() - less;
          Pad round = circles ? copper.get(c).pad() : null;
          double dist =
              round != null && round.radius != null
                  ? Math.max(0.0, p.line().distance(Geo.point(round.centre()[0], round.centre()[1])) - round.radius)
                  : p.line().distance(copper.get(c).shape());
          if (dist < need - slack) {
            Violation v =
                new Violation(
                    "clearance",
                    new int[] {p.wire()},
                    dist,
                    need,
                    closest(p.line(), copper.get(c).shape()),
                    layer);
            v.pad = copper.get(c).pad();
            v.obstacle = copper.get(c).obstacle();
            out.add(v);
          }
        }
      }
    }

    // Trace to board edge.
    Geometry boundary = board.outline.getBoundary(); // the edge and its cutouts
    for (Piece p : pieces) {
      if (only != null && !only.contains(p.wire())) {
        continue;
      }
      LineString line = p.line();
      double need = edge + p.half() - less;
      double dist = line.distance(boundary);
      if (dist < need - slack || !board.outline.contains(line)) {
        out.add(
            new Violation(
                "outline", new int[] {p.wire()}, dist, need, closest(line, boundary), layer));
      }
    }

    // Wire to wire: independent crossing oracle (17.1) for every pair, and copper-to-copper spacing
    // s between different nets, the larger of their classes' (or the local rules').
    List<LineString> lines = new ArrayList<>();
    for (Piece p : pieces) {
      lines.add(p.line());
    }
    Spatial.Tree tree = new Spatial.Tree(lines);
    double reach = rules.widestAny() + 2 * widest - slack;
    List<int[]> pairs = new ArrayList<>();
    if (only == null) {
      for (int i = 0; i < pieces.size(); i++) {
        for (int j : tree.dwithin(pieces.get(i).line(), reach, i + 1)) { // (each pair once: those after it)
          pairs.add(new int[] {i, j});
        }
      }
    } else {
      // only the pairs with a piece of the wires asked for, in the order the whole check gives them
      java.util.Set<Long> seen = new java.util.HashSet<>();
      for (int k = 0; k < pieces.size(); k++) {
        if (!only.contains(pieces.get(k).wire())) {
          continue;
        }
        for (int m : tree.dwithin(pieces.get(k).line(), reach)) {
          if (m != k) {
            int i = Math.min(k, m);
            int j = Math.max(k, m);
            if (seen.add(((long) i << 32) | j)) {
              pairs.add(new int[] {i, j});
            }
          }
        }
      }
      pairs.sort((x, y) -> x[0] != y[0] ? Integer.compare(x[0], y[0]) : Integer.compare(x[1], y[1]));
    }
    for (int[] ij : pairs) {
      {
        Piece a = pieces.get(ij[0]);
        Piece b = pieces.get(ij[1]);
        if (a.wire() == b.wire()) {
          continue;
        }
        int[] pair = {a.wire(), b.wire()};
        double need = rules.pair(a.side(), b.side()) + a.half() + b.half() - less;
        if (wireNet.getOrDefault(pair[0], -1).equals(wireNet.getOrDefault(pair[1], -2))) {
          continue; // one net: its traces may touch, overlap and share a trunk
        }
        if (a.line().crosses(b.line())) {
          Point pt = Geo.intersection(a.line(), b.line()).getInteriorPoint();
          out.add(new Violation("crossing", pair, 0.0, need, new double[] {pt.getX(), pt.getY()}, layer));
        } else {
          double dist = a.line().distance(b.line());
          if (dist < need - slack) {
            out.add(new Violation("spacing", pair, dist, need, closest(a.line(), b.line()), layer));
          }
        }
      }
    }
    return out;
  }

  /**
   * {@link #checkExactFor} for a run of checks of one layer in which a few traces move at a time
   * ({@link Exact#mend}): the same violations in the same order, but each trace's pieces are kept
   * from one check to the next, and what lies near a moved trace is found segment by segment from
   * indexes made once (the copper's) or once a round ({@link #rebuild}: the traces'). The caller
   * changes {@code lines} in place or puts new lists in; a trace it changed in place must be among
   * the {@code only} of the next check, or put back as a new list.
   */
  public static final class Live {
    private final Board board;
    private final Map<Integer, List<double[]>> lines;
    private final Map<Integer, Integer> wireNet;
    private final int layer;
    private final Fixed fixed;
    private final double less;
    private final Map<Integer, Integer> rank = new java.util.HashMap<>();
    private final Map<Integer, List<double[]>> seen = new java.util.HashMap<>(); // the list its pieces are of
    private final Map<Integer, List<Piece>> pieces = new java.util.HashMap<>();
    private final Map<Integer, List<double[]>> indexed = new java.util.HashMap<>(); // as the index has it
    private final java.util.Set<Integer> moved = new java.util.HashSet<>(); // changed since the index
    private org.locationtech.jts.index.strtree.STRtree segs;
    private double widest = Double.NEGATIVE_INFINITY;

    public Live(Board board, Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireNet, int layer, Fixed fixed) {
      this.board = board;
      this.lines = lines;
      this.wireNet = wireNet;
      this.layer = layer;
      this.fixed = fixed;
      this.less = board.rules.margin;
      int r = 0;
      for (int w : lines.keySet()) {
        rank.put(w, r++);
      }
      for (int w : lines.keySet()) {
        for (Piece p : piecesOf(w)) {
          widest = Math.max(widest, p.half());
        }
      }
      rebuild();
    }

    /** The pieces of trace w as it is now (none for a trace of fewer than two points). */
    private List<Piece> piecesOf(int w) {
      List<double[]> l = lines.get(w);
      if (l == null || l.size() < 2) {
        return List.of();
      }
      if (seen.get(w) != l) {
        pieces.put(w, Drc.pieces(board.rules, w, wireNet.getOrDefault(w, -1), l, layer));
        seen.put(w, l);
      }
      return pieces.get(w);
    }

    private long key(int w, int k) {
      return ((long) rank.get(w) << 24) | k;
    }

    /** The traces' index made again from the traces as they are now. */
    public void rebuild() {
      segs = new org.locationtech.jts.index.strtree.STRtree();
      indexed.clear();
      for (int w : lines.keySet()) {
        List<Piece> ps = piecesOf(w);
        indexed.put(w, lines.get(w));
        for (int k = 0; k < ps.size(); k++) {
          Coordinate[] c = ps.get(k).line().getCoordinates();
          for (int i = 0; i + 1 < c.length; i++) {
            segs.insert(new org.locationtech.jts.geom.Envelope(c[i], c[i + 1]), new int[] {w, k});
          }
        }
      }
      moved.clear();
      segs.build();
    }

    private boolean stale(int w) {
      return moved.contains(w) || indexed.get(w) != lines.get(w);
    }

    /** The exact violations of the traces {@code only} (with anything), as {@link #checkExactFor} gives them. */
    public List<Violation> check(java.util.Set<Integer> only) {
      Rules rules = board.rules;
      List<Integer> ws = new ArrayList<>(only);
      ws.sort((a, b) -> Integer.compare(rank.get(a), rank.get(b)));
      moved.addAll(only);
      for (int w : ws) {
        seen.remove(w); // changed in place, perhaps
      }
      List<Violation> out = new ArrayList<>();
      List<Copper> copper = fixed.copper();
      double reachCopper = fixed.far() + widest;
      for (int w : ws) {
        for (Piece p : piecesOf(w)) {
          if (copper.isEmpty()) {
            break;
          }
          java.util.TreeSet<Integer> cand = new java.util.TreeSet<>();
          Coordinate[] c = p.line().getCoordinates();
          for (int i = 0; i + 1 < c.length; i++) {
            org.locationtech.jts.geom.Envelope env = new org.locationtech.jts.geom.Envelope(c[i], c[i + 1]);
            env.expandBy(reachCopper);
            for (int k : fixed.tree().candidates(env)) {
              cand.add(k);
            }
          }
          for (int ci : cand) {
            Copper cu = copper.get(ci);
            if (Spatial.apart(p.line(), cu.shape(), reachCopper) || !p.line().isWithinDistance(cu.shape(), reachCopper)) {
              continue;
            }
            int net = cu.net();
            if (net >= 0 && net == p.net()) {
              continue;
            }
            double need = need(rules, p.side(), cu.side(), cu.own()) + p.half() - less;
            Pad round = cu.pad();
            double dist =
                round != null && round.radius != null
                    ? Math.max(0.0, p.line().distance(Geo.point(round.centre()[0], round.centre()[1])) - round.radius)
                    : p.line().distance(cu.shape());
            if (dist < need) {
              Violation v = new Violation("clearance", new int[] {p.wire()}, dist, need, closest(p.line(), cu.shape()), layer);
              v.pad = cu.pad();
              v.obstacle = cu.obstacle();
              out.add(v);
            }
          }
        }
      }
      double edge = rules.outlineInset() - rules.baseWidth() / 2.0;
      Geometry boundary = board.outline.getBoundary();
      for (int w : ws) {
        for (Piece p : piecesOf(w)) {
          double need = edge + p.half() - less;
          double dist = p.line().distance(boundary);
          if (dist < need || !board.outline.contains(p.line())) {
            out.add(new Violation("outline", new int[] {p.wire()}, dist, need, closest(p.line(), boundary), layer));
          }
        }
      }
      double reach = rules.widestAny() + 2 * widest;
      // the pairs with a piece of the traces asked for: the index for the traces that did not move
      // since it was made, the moved ones as they are now
      List<Integer> fresh = new ArrayList<>();
      for (int w : lines.keySet()) {
        if (stale(w)) {
          fresh.add(w);
        }
      }
      java.util.TreeMap<Long, Piece> byKey = new java.util.TreeMap<>();
      java.util.TreeSet<long[]> pairs = new java.util.TreeSet<>((x, y) -> x[0] != y[0] ? Long.compare(x[0], y[0]) : Long.compare(x[1], y[1]));
      for (int w : ws) {
        List<Piece> ps = piecesOf(w);
        for (int k = 0; k < ps.size(); k++) {
          Piece a = ps.get(k);
          long ka = key(w, k);
          byKey.put(ka, a);
          java.util.Set<Long> cand = new java.util.HashSet<>();
          Coordinate[] c = a.line().getCoordinates();
          for (int i = 0; i + 1 < c.length; i++) {
            org.locationtech.jts.geom.Envelope env = new org.locationtech.jts.geom.Envelope(c[i], c[i + 1]);
            env.expandBy(reach);
            for (Object o : segs.query(env)) {
              int[] wk = (int[]) o;
              if (!stale(wk[0])) {
                cand.add(key(wk[0], wk[1]));
                byKey.putIfAbsent(key(wk[0], wk[1]), pieces.get(wk[0]).get(wk[1]));
              }
            }
          }
          for (int f : fresh) {
            List<Piece> fs = piecesOf(f);
            for (int m = 0; m < fs.size(); m++) {
              if (fs.get(m).line().getEnvelopeInternal().distance(a.line().getEnvelopeInternal()) <= reach) {
                cand.add(key(f, m));
                byKey.putIfAbsent(key(f, m), fs.get(m));
              }
            }
          }
          for (long kb : cand) {
            if (kb == ka
                || Spatial.apart(a.line(), byKey.get(kb).line(), reach)
                || !a.line().isWithinDistance(byKey.get(kb).line(), reach)) {
              continue;
            }
            pairs.add(new long[] {Math.min(ka, kb), Math.max(ka, kb)});
          }
        }
      }
      for (long[] ij : pairs) {
        Piece a = byKey.get(ij[0]);
        Piece b = byKey.get(ij[1]);
        if (a.wire() == b.wire()) {
          continue;
        }
        int[] pair = {a.wire(), b.wire()};
        double need = rules.pair(a.side(), b.side()) + a.half() + b.half() - less;
        if (wireNet.getOrDefault(pair[0], -1).equals(wireNet.getOrDefault(pair[1], -2))) {
          continue;
        }
        if (a.line().crosses(b.line())) {
          Point pt = Geo.intersection(a.line(), b.line()).getInteriorPoint();
          out.add(new Violation("crossing", pair, 0.0, need, new double[] {pt.getX(), pt.getY()}, layer));
        } else {
          double dist = a.line().distance(b.line());
          if (dist < need) {
            out.add(new Violation("spacing", pair, dist, need, closest(a.line(), b.line()), layer));
          }
        }
      }
      return out;
    }
  }

  /** The middle of the shortest line between a and b (shapely ``shortest_line(a, b).interpolate(0.5, normalized=True)``). */
  static double[] closest(Geometry a, Geometry b) {
    Coordinate[] pts = DistanceOp.nearestPoints(a, b);
    LineString s = Geo.F.createLineString(pts);
    Coordinate p = new LengthIndexedLine(s).extractPoint(0.5 * s.getLength());
    return new double[] {p.x, p.y};
  }
}
