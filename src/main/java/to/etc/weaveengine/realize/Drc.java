package to.etc.weaveengine.realize;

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
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Spatial;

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
  private record Copper(Geometry shape, int net, double own, Locals.Side side, Pad pad, Obstacle obstacle) {}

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
    Rules rules = board.rules;
    double slack = Math.max(TOL, rules.margin * MARGIN_SLACK);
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
    List<Copper> copper = copper(board, layer);
    if (!copper.isEmpty()) {
      List<Geometry> shapes = new ArrayList<>();
      double far = rules.widestAny();
      for (Copper c : copper) {
        shapes.add(c.shape());
        far = Math.max(far, rules.apart(c.net(), c.own()));
      }
      Spatial.Tree tree = new Spatial.Tree(shapes);
      for (Piece p : pieces) {
        for (int c : tree.dwithin(p.line(), far + widest - slack)) {
          int net = copper.get(c).net();
          if (net >= 0 && net == p.net()) {
            continue;
          }
          double need = need(rules, p.side(), copper.get(c).side(), copper.get(c).own()) + p.half();
          double dist = p.line().distance(copper.get(c).shape());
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
      LineString line = p.line();
      double need = edge + p.half();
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
    for (int i = 0; i < pieces.size(); i++) {
      Piece a = pieces.get(i);
      for (int j : tree.dwithin(a.line(), reach)) {
        if (i >= j) {
          continue;
        }
        Piece b = pieces.get(j);
        if (a.wire() == b.wire()) {
          continue;
        }
        int[] pair = {a.wire(), b.wire()};
        double need = rules.pair(a.side(), b.side()) + a.half() + b.half();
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

  /** The middle of the shortest line between a and b (shapely ``shortest_line(a, b).interpolate(0.5, normalized=True)``). */
  static double[] closest(Geometry a, Geometry b) {
    Coordinate[] pts = DistanceOp.nearestPoints(a, b);
    LineString s = Geo.F.createLineString(pts);
    Coordinate p = new LengthIndexedLine(s).extractPoint(0.5 * s.getLength());
    return new double[] {p.x, p.y};
  }
}
