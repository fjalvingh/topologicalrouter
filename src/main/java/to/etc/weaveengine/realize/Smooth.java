package to.etc.weaveengine.realize;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Polygon;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Spatial;
import to.etc.weaveengine.util.Num;

/**
 * Corner smoothing (realize/smooth.py; post-processing, M8).
 *
 * <p>Relaxation leaves a trace as straight runs joined at corners, some of them sharp. Each corner
 * that turns by more than a few degrees is replaced by the largest arc that fits: tangent to both
 * runs, inside the corner. An arc is only accepted if it keeps every clearance (to foreign copper,
 * foreign traces and the board edge) and sweeps over nothing foreign, so the trace keeps passing
 * every obstacle on the same side. Where no arc fits, the corner stays as it is.
 */
public final class Smooth {
  /** Corners gentler than this are left alone. */
  public static final double MIN_TURN = Math.toRadians(12.0);

  /** An arc is drawn as a polyline turning this much per segment. */
  public static final double ARC_STEP = Math.toRadians(6.0);

  /** How much of a run one corner may use (the next corner needs its share). */
  public static final double SHARE = 0.48;

  public static final double[] TRIES = {1.0, 0.6, 0.35, 0.2, 0.1};

  /** mm kept beyond each clearance, so the result is not on the limit. */
  public static final double SLACK = 1e-4;

  private Smooth() {}

  /** What {@link #smooth} returns: the smoothed polylines, corners rounded, sharp corners left. */
  public record Result(Map<Integer, List<double[]>> polylines, int rounded, int kept) {}

  /** Polyline of the arc tangent to b->a and b->c at distance {@code d} from the corner b. */
  static List<double[]> arc(double[] a, double[] b, double[] c, double d) {
    double u1x = a[0] - b[0];
    double u1y = a[1] - b[1];
    double u2x = c[0] - b[0];
    double u2y = c[1] - b[1];
    double l1 = Geo.hypot(u1x, u1y);
    double l2 = Geo.hypot(u2x, u2y);
    u1x = u1x / l1;
    u1y = u1y / l1;
    u2x = u2x / l2;
    u2y = u2y / l2;
    double cosA = Relax.pyMax(-1.0, Relax.pyMin(1.0, u1x * u2x + u1y * u2y));
    double alpha = Math.acos(cosA); // angle inside the corner
    double turn = Math.PI - alpha;
    double radius = d * Math.tan(alpha / 2.0);
    double bx = u1x + u2x;
    double by = u1y + u2y;
    double bl = Geo.hypot(bx, by);
    if (bl < 1e-12 || radius < 1e-9) {
      return null;
    }
    double cx = b[0] + bx / bl * d / Math.cos(alpha / 2.0);
    double cy = b[1] + by / bl * d / Math.cos(alpha / 2.0);
    double[] p1 = {b[0] + u1x * d, b[1] + u1y * d};
    double[] p2 = {b[0] + u2x * d, b[1] + u2y * d};
    double a1 = Math.atan2(p1[1] - cy, p1[0] - cx);
    double a2 = Math.atan2(p2[1] - cy, p2[0] - cx);
    double sweep = Num.floorMod(a2 - a1 + Math.PI, 2 * Math.PI) - Math.PI;
    int n = Math.max(2, (int) Math.ceil(turn / ARC_STEP));
    // Vertices on a slightly larger circle, so the chords do not cut inside the true arc.
    List<double[]> out = new ArrayList<>(n + 2);
    out.add(p1);
    double grow = radius / Math.cos(Math.abs(sweep) / n / 2.0);
    for (int i = 0; i < n; i++) {
      double ang = a1 + sweep * (i + 0.5) / n;
      out.add(new double[] {cx + grow * Math.cos(ang), cy + grow * Math.sin(ang)});
    }
    out.add(p2);
    return out;
  }

  public static Result smooth(
      Board board, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireNet, int layer) {
    return smooth(board, polylines, wireNet, layer, MIN_TURN);
  }

  private record Copper(Geometry shape, int net, double apart, double own, Locals.Side side) {}

  /** Returns (smoothed polylines, corners rounded, sharp corners left as they were). */
  public static Result smooth(
      Board board,
      Map<Integer, List<double[]>> polylines,
      Map<Integer, Integer> wireNet,
      int layer,
      double minTurn) {
    Rules rules = board.rules;
    List<Integer> ids = new ArrayList<>(polylines.keySet());
    List<LineString> lines = new ArrayList<>();
    for (int w : ids) {
      lines.add(Geo.line(polylines.get(w)));
    }
    Spatial.Tree wireTree = lines.isEmpty() ? null : new Spatial.Tree(lines);
    List<Copper> copper = new ArrayList<>();
    for (Pad p : board.padsOn(layer)) {
      copper.add(
          new Copper(p.shape, p.netId, rules.apart(p.netId, p.clearance), p.clearance,
              Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, layer, rules.maskOf(p.shape, layer))));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(
          new Copper(o.shape, o.netId, rules.apart(o.netId, o.clearance), o.clearance,
              Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer))));
    }
    // (With local rules, other traces are checked piece by piece: each with its width and place.)
    List<Drc.Piece> pieces = new ArrayList<>();
    Spatial.Tree pieceTree = null;
    if (rules.local()) {
      for (int w : ids) {
        if (polylines.get(w).size() >= 2) {
          pieces.addAll(Drc.pieces(rules, w, wireNet.get(w), polylines.get(w), layer));
        }
      }
      List<Geometry> pl = new ArrayList<>();
      for (Drc.Piece p : pieces) {
        pl.add(p.line());
      }
      pieceTree = pl.isEmpty() ? null : new Spatial.Tree(pl);
    }
    Spatial.Tree copperTree = null;
    double farthest = rules.widestClearance();
    if (!copper.isEmpty()) {
      List<Geometry> shapes = new ArrayList<>();
      for (Copper c : copper) {
        shapes.add(c.shape());
        farthest = Relax.pyMax(farthest, c.apart());
      }
      copperTree = new Spatial.Tree(shapes);
    }
    if (rules.local()) {
      farthest = Relax.pyMax(farthest, rules.widestAny());
    }
    double widest = rules.traceWidth;
    for (double w : rules.netWidth.values()) {
      widest = Relax.pyMax(widest, w);
    }
    double edge = rules.outlineInset() - rules.baseWidth() / 2.0;
    Geometry boundary = board.outline.getBoundary(); // the edge and its cutouts
    int rounded = 0;
    int kept = 0;
    Map<Integer, List<double[]>> out = new LinkedHashMap<>();

    for (var entry : polylines.entrySet()) {
      int w = entry.getKey();
      List<double[]> pts = entry.getValue();
      int net = wireNet.get(w);
      double half = rules.width(net) / 2.0;
      if (pts.size() < 3) {
        out.put(w, pts);
        continue;
      }
      List<double[]> fresh = new ArrayList<>();
      fresh.add(pts.get(0));
      for (int i = 1; i < pts.size() - 1; i++) {
        double[] a = pts.get(i - 1);
        double[] b = pts.get(i);
        double[] c = pts.get(i + 1);
        double h1 = Math.atan2(b[1] - a[1], b[0] - a[0]);
        double h2 = Math.atan2(c[1] - b[1], c[0] - b[0]);
        double turn = Math.abs(Num.floorMod(h2 - h1 + Math.PI, 2 * Math.PI) - Math.PI);
        if (turn < minTurn) {
          fresh.add(b);
          continue;
        }
        double reach =
            SHARE * Relax.pyMin(Geo.hypot(b[0] - a[0], b[1] - a[1]), Geo.hypot(c[0] - b[0], c[1] - b[1]));
        boolean done = false;
        for (double part : TRIES) {
          List<double[]> arc = reach * part > 1e-4 ? arc(a, b, c, reach * part) : null;
          if (arc != null
              && (rules.local()
                  ? fitsHere(w, net, arc, b, pieces, pieceTree, copper, copperTree, farthest, widest, edge, boundary, rules, wireNet, layer)
                  : fits(
                      w, net, half, arc, b, ids, lines, wireTree, copper, copperTree, farthest, widest,
                      edge, boundary, rules, wireNet))) {
            fresh.addAll(arc);
            rounded++;
            done = true;
            break;
          }
        }
        if (!done) {
          fresh.add(b);
          kept++;
        }
      }
      fresh.add(pts.get(pts.size() - 1));
      out.put(w, fresh);
    }
    return new Result(out, rounded, kept);
  }

  private static boolean fits(
      int w,
      int net,
      double half,
      List<double[]> arc,
      double[] corner,
      List<Integer> ids,
      List<LineString> lines,
      Spatial.Tree wireTree,
      List<Copper> copper,
      Spatial.Tree copperTree,
      double farthest,
      double widest,
      double edge,
      Geometry boundary,
      Rules rules,
      Map<Integer, Integer> wireNet) {
    LineString line = Geo.line(arc);
    List<double[]> ring = new ArrayList<>(arc.size() + 1);
    ring.add(corner);
    ring.addAll(arc);
    Polygon swept = Geo.polygon(ring);
    if (line.distance(boundary) < edge + half + SLACK) {
      return false;
    }
    if (copperTree != null) {
      for (int i : copperTree.dwithin(line, farthest + half + SLACK)) {
        if ((copper.get(i).net() != net || net < 0)
            && line.distance(copper.get(i).shape()) < rules.against(net, copper.get(i).apart()) + half + SLACK) {
          return false;
        }
      }
      for (int i : copperTree.intersects(swept)) {
        if (copper.get(i).net() != net || net < 0) {
          return false; // something foreign sits in the corner: cutting it would pass it on the other side
        }
      }
    }
    for (int j : wireTree.dwithin(line, rules.widestClearance() + half + widest / 2.0 + SLACK)) {
      int other = ids.get(j);
      if (other != w && wireNet.get(other) != net) {
        if (line.distance(lines.get(j))
            < rules.between(net, wireNet.get(other)) + half + rules.width(wireNet.get(other)) / 2.0 + SLACK) {
          return false;
        }
      }
    }
    for (int j : wireTree.intersects(swept)) {
      if (ids.get(j) != w && wireNet.get(ids.get(j)) != net) {
        return false;
      }
    }
    return true;
  }

  /**
   * {@link #fits} where local rules hold: the arc's width and clearances are those of the places it
   * may be in (its two ends and its corner), and the other traces are checked piece by piece.
   */
  private static boolean fitsHere(
      int w,
      int net,
      List<double[]> arc,
      double[] corner,
      List<Drc.Piece> pieces,
      Spatial.Tree pieceTree,
      List<Copper> copper,
      Spatial.Tree copperTree,
      double farthest,
      double widest,
      double edge,
      Geometry boundary,
      Rules rules,
      Map<Integer, Integer> wireNet,
      int layer) {
    double[][] at = {arc.get(0), corner, arc.get(arc.size() - 1)};
    long in = -1L;
    long maybe = 0L;
    double half = 0.0;
    for (double[] p : at) {
      long m = rules.maskAt(p[0], p[1], layer);
      in &= m;
      maybe |= m;
      half = Relax.pyMax(half, rules.widthIn(net, layer, m) / 2.0);
    }
    Locals.Side side = new Locals.Side(net, Locals.TRACK, layer, in, in, maybe);
    widest = Relax.pyMax(widest, 2 * half);
    LineString line = Geo.line(arc);
    List<double[]> ring = new ArrayList<>(arc.size() + 1);
    ring.add(corner);
    ring.addAll(arc);
    Polygon swept = Geo.polygon(ring);
    if (line.distance(boundary) < edge + half + SLACK) {
      return false;
    }
    if (copperTree != null) {
      for (int i : copperTree.dwithin(line, farthest + half + SLACK)) {
        Copper c = copper.get(i);
        if ((c.net() != net || net < 0)
            && line.distance(c.shape()) < Drc.need(rules, side, c.side(), c.own()) + half + SLACK) {
          return false;
        }
      }
      for (int i : copperTree.intersects(swept)) {
        if (copper.get(i).net() != net || net < 0) {
          return false; // something foreign sits in the corner: cutting it would pass it on the other side
        }
      }
    }
    if (pieceTree != null) {
      for (int j : pieceTree.dwithin(line, farthest + half + widest / 2.0 + SLACK)) {
        Drc.Piece p = pieces.get(j);
        if (p.wire() != w && wireNet.get(p.wire()) != net
            && line.distance(p.line()) < rules.pair(side, p.side()) + half + p.half() + SLACK) {
          return false;
        }
      }
      for (int j : pieceTree.intersects(swept)) {
        Drc.Piece p = pieces.get(j);
        if (p.wire() != w && wireNet.get(p.wire()) != net) {
          return false;
        }
      }
    }
    return true;
  }
}
