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
   */
  public static final double MARGIN_SLACK = 0.5;

  private Drc() {}

  /** One violation: "clearance", "outline", "spacing" or "crossing". */
  public static final class Violation {
    public final String kind;
    public final int[] wires;
    public final double distance;
    public final double required;
    public final double[] at;
    public final int layer;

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

  private record Copper(Geometry shape, int net, double apart) {}

  /** The copper of a layer: pads, then obstacles, each with the clearance it asks. */
  private static List<Copper> copper(Board board, int layer) {
    Rules rules = board.rules;
    List<Copper> copper = new ArrayList<>();
    for (Pad p : board.padsOn(layer)) {
      copper.add(new Copper(p.shape, p.netId, rules.apart(p.netId, p.clearance)));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(new Copper(o.shape, o.netId, rules.apart(o.netId, o.clearance)));
    }
    return copper;
  }

  /** Checks the traces of one layer against that layer's copper, the board edge and each other. */
  public static List<Violation> check(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer) {
    Rules rules = board.rules;
    double slack = Math.max(TOL, rules.margin * MARGIN_SLACK);
    List<Violation> out = new ArrayList<>();
    List<Integer> ids = new ArrayList<>();
    for (var e : polylines.entrySet()) {
      if (e.getValue().size() >= 2) {
        ids.add(e.getKey());
      }
    }
    if (ids.isEmpty()) {
      return out;
    }
    List<LineString> lines = new ArrayList<>();
    double[] half = new double[ids.size()];
    double widest = Double.NEGATIVE_INFINITY;
    for (int i = 0; i < ids.size(); i++) {
      lines.add(Geo.line(polylines.get(ids.get(i))));
      half[i] = rules.width(wireNet.getOrDefault(ids.get(i), -1)) / 2.0;
      widest = Math.max(widest, half[i]);
    }
    double edge = rules.outlineInset() - rules.baseWidth() / 2.0;

    // Trace centreline to foreign copper and keepouts: at least s + t/2, s the larger of what the
    // copper asks and the trace's class.
    List<Copper> copper = copper(board, layer);
    if (!copper.isEmpty()) {
      List<Geometry> shapes = new ArrayList<>();
      double far = rules.widestClearance();
      for (Copper c : copper) {
        shapes.add(c.shape());
        far = Math.max(far, c.apart());
      }
      Spatial.Tree tree = new Spatial.Tree(shapes);
      for (int i = 0; i < lines.size(); i++) {
        for (int c : tree.dwithin(lines.get(i), far + widest - slack)) {
          int net = copper.get(c).net();
          if (net >= 0 && net == wireNet.getOrDefault(ids.get(i), -1)) {
            continue;
          }
          double need = rules.against(wireNet.getOrDefault(ids.get(i), -1), copper.get(c).apart()) + half[i];
          double dist = lines.get(i).distance(copper.get(c).shape());
          if (dist < need - slack) {
            out.add(
                new Violation(
                    "clearance",
                    new int[] {ids.get(i)},
                    dist,
                    need,
                    closest(lines.get(i), copper.get(c).shape()),
                    layer));
          }
        }
      }
    }

    // Trace to board edge.
    Geometry boundary = board.outline.getBoundary(); // the edge and its cutouts
    for (int i = 0; i < lines.size(); i++) {
      LineString line = lines.get(i);
      double need = edge + half[i];
      double dist = line.distance(boundary);
      if (dist < need - slack || !board.outline.contains(line)) {
        out.add(
            new Violation(
                "outline", new int[] {ids.get(i)}, dist, need, closest(line, boundary), layer));
      }
    }

    // Wire to wire: independent crossing oracle (17.1) for every pair, and copper-to-copper spacing
    // s between different nets, the larger of their classes'.
    Spatial.Tree tree = new Spatial.Tree(lines);
    double reach = rules.widestClearance() + 2 * widest - slack;
    for (int i = 0; i < lines.size(); i++) {
      for (int j : tree.dwithin(lines.get(i), reach)) {
        if (i >= j) {
          continue;
        }
        int[] pair = {ids.get(i), ids.get(j)};
        double need =
            rules.between(wireNet.getOrDefault(pair[0], -1), wireNet.getOrDefault(pair[1], -1))
                + half[i]
                + half[j];
        if (wireNet.getOrDefault(pair[0], -1).equals(wireNet.getOrDefault(pair[1], -2))) {
          continue; // one net: its traces may touch, overlap and share a trunk
        }
        if (lines.get(i).crosses(lines.get(j))) {
          Point pt = Geo.intersection(lines.get(i), lines.get(j)).getInteriorPoint();
          out.add(new Violation("crossing", pair, 0.0, need, new double[] {pt.getX(), pt.getY()}, layer));
        } else {
          double dist = lines.get(i).distance(lines.get(j));
          if (dist < need - slack) {
            out.add(new Violation("spacing", pair, dist, need, closest(lines.get(i), lines.get(j)), layer));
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
