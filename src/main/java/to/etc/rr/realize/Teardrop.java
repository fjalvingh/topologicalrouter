package to.etc.rr.realize;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Exits;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Inflate;
import to.etc.rr.geom.Spatial;
import to.etc.rr.io.Ses;

/**
 * Teardrops where a trace meets a pad or via (post-processing).
 *
 * <p>A teardrop is a list of six points: [pad centre, pad point, track left, track right, pad
 * point, tip]. The first five are the outline, the sixth is the centre of the track where the
 * teardrop starts.
 */
public final class Teardrop {
  /** Teardrop length beyond the pad edge, in pad half-widths. */
  public static final double LENGTH = 1.0;

  /** Teardrop width at the pad, as a fraction of the pad's width. */
  public static final double WIDTH = 0.9;

  /** mm: a big pad does not get a teardrop that reaches across the board. */
  public static final double MAX_LENGTH = 1.0;

  /** mm. */
  public static final double MAX_WIDTH = 2.0;

  /** A teardrop keeps this many clearances from foreign copper, or is left out. */
  public static final double BREATHING = 1.5;

  private Teardrop() {}

  /** Point at arc length {@code dist} from the start of the polyline, or null if it is shorter. */
  static double[] pointAt(List<double[]> line, double dist) {
    for (int i = 0; i + 1 < line.size(); i++) {
      double ax = line.get(i)[0];
      double ay = line.get(i)[1];
      double bx = line.get(i + 1)[0];
      double by = line.get(i + 1)[1];
      double seg = Geo.hypot(bx - ax, by - ay);
      if (dist <= seg) {
        double f = seg != 0.0 ? dist / seg : 0.0;
        return new double[] {ax + f * (bx - ax), ay + f * (by - ay)};
      }
      dist -= seg;
    }
    return null;
  }

  private static double dist(double[] a, double[] b) {
    return Geo.hypot(a[0] - b[0], a[1] - b[1]);
  }

  /**
   * Point where the tangent from {@code t} touches the circle (tip, r), on the side of {@code
   * towards}.
   */
  static double[] tangent(double[] t, double[] tip, double r, double[] towards) {
    double dx = tip[0] - t[0];
    double dy = tip[1] - t[1];
    double d = Geo.hypot(dx, dy);
    if (d <= r) {
      return towards;
    }
    double a = Math.asin(r / d);
    double[] best = null;
    for (double sign : new double[] {1.0, -1.0}) {
      double ca = Math.cos(sign * a);
      double sa = Math.sin(sign * a);
      double length = Math.sqrt(d * d - r * r);
      double[] q = {
        t[0] + (dx * ca - dy * sa) / d * length, t[1] + (dx * sa + dy * ca) / d * length
      };
      if (best == null || dist(q, towards) < dist(best, towards)) {
        best = q;
      }
    }
    return best;
  }

  /** Centre of the track where the teardrop starts (stored as the outline's sixth entry). */
  public static double[] tipOf(List<double[]> poly, double halfWidth) {
    return poly.get(5);
  }

  /** {@link #tipOf(List, double)} with no half width. */
  public static double[] tipOf(List<double[]> poly) {
    return tipOf(poly, 0.0);
  }

  /** Teardrop from the track point {@code p} to the tangent points on a circular pad. */
  static List<double[]> round(
      double[] centre, double radius, double[] p, double halfWidth, double maxWidth) {
    double cx = centre[0];
    double cy = centre[1];
    double ux = p[0] - cx;
    double uy = p[1] - cy;
    double dist = Geo.hypot(ux, uy);
    double r = Relax.firstMin(WIDTH * radius, maxWidth / 2.0);
    if (dist <= r || halfWidth >= r) {
      return null;
    }
    ux = ux / dist;
    uy = uy / dist;
    double nx = -uy;
    double ny = ux;
    double cosA = r / dist;
    double sinA = Math.sqrt(1.0 - cosA * cosA);
    double[] t1 = {cx + r * (cosA * ux + sinA * nx), cy + r * (cosA * uy + sinA * ny)};
    double[] t2 = {cx + r * (cosA * ux - sinA * nx), cy + r * (cosA * uy - sinA * ny)};
    // The sides are tangent to the track's round end at p, so that traces of the track's width
    // fanned out from p stay inside the teardrop.
    List<double[]> out = new ArrayList<>(6);
    out.add(centre);
    out.add(t1);
    out.add(tangent(t1, p, halfWidth, new double[] {p[0] + halfWidth * nx, p[1] + halfWidth * ny}));
    out.add(tangent(t2, p, halfWidth, new double[] {p[0] - halfWidth * nx, p[1] - halfWidth * ny}));
    out.add(t2);
    out.add(p.clone());
    return out;
  }

  static List<double[]> polygonal(
      double[] centre, List<double[]> outline, double[] p, double halfWidth, double maxWidth) {
    return polygonal(centre, outline, p, halfWidth, maxWidth, WIDTH);
  }

  /**
   * Teardrop from the track point {@code p} to the two corners of a (convex) pad that bound it as
   * seen from {@code p}. The pad is shrunk to WIDTH first so the teardrop stays inside the pad's
   * own footprint at the pad end.
   */
  static List<double[]> polygonal(
      double[] centre,
      List<double[]> outline,
      double[] p,
      double halfWidth,
      double maxWidth,
      double shrink) {
    double cx = centre[0];
    double cy = centre[1];
    double ux = cx - p[0];
    double uy = cy - p[1];
    double dist = Geo.hypot(ux, uy);
    if (dist < 1e-9) {
      return null;
    }
    double bestLa = 0.0;
    double[] bestL = null;
    double bestRa = 0.0;
    double[] bestR = null;
    for (double[] c : outline) {
      double x = cx + shrink * (c[0] - cx);
      double y = cy + shrink * (c[1] - cy);
      double ang =
          Math.atan2(ux * (y - p[1]) - uy * (x - p[0]), ux * (x - p[0]) + uy * (y - p[1]));
      if (bestL == null || ang > bestLa) {
        bestLa = ang;
        bestL = new double[] {x, y};
      }
      if (bestR == null || ang < bestRa) {
        bestRa = ang;
        bestR = new double[] {x, y};
      }
    }
    if (bestLa <= 0 || bestRa >= 0) {
      return null; // the track point is inside the pad
    }
    // Seen from p towards the pad, positive angles are on the left: that is -n for n = rot90(p - c).
    double nx = uy / dist;
    double ny = -ux / dist;
    double[] left = {p[0] - halfWidth * nx, p[1] - halfWidth * ny};
    double[] right = {p[0] + halfWidth * nx, p[1] + halfWidth * ny};
    double width = dist(bestL, bestR);
    if (width <= 2 * halfWidth) {
      return null;
    }
    if (width > maxWidth + 1e-9 && shrink > 1e-3) {
      // Too wide for a large pad: attach to a smaller copy of the pad instead.
      return polygonal(centre, outline, p, halfWidth, maxWidth, shrink * maxWidth / width * 0.999);
    }
    List<double[]> out = new ArrayList<>(6);
    out.add(centre);
    out.add(bestL);
    out.add(tangent(bestL, p, halfWidth, left));
    out.add(tangent(bestR, p, halfWidth, right));
    out.add(bestR);
    out.add(p.clone());
    return out;
  }

  /**
   * The copper of teardrops as the session file draws them: each outline and the fan of traces
   * that fills it ({@link Ses#teardropTracks}), whose round ends can reach past the outline where
   * the trace bends as the teardrop begins.
   */
  static Geometry written(List<List<double[]>> polys, double width) {
    List<Geometry> parts = new ArrayList<>();
    for (List<double[]> poly : polys) {
      parts.add(Geo.polygon(poly.subList(0, 5)));
    }
    for (Geometry part : parts) {
      if (!part.isValid()) { // (an outline that crosses itself: refused as it was, by Fits.test)
        return part;
      }
    }
    for (List<double[]> poly : polys) {
      for (Ses.Track t : Ses.teardropTracks(poly, width)) {
        parts.add(Geo.stroke(List.of(t.start(), t.end()), t.width() / 2.0)); // (all of its round ends)
      }
    }
    return Geo.union(parts);
  }

  public static Map<Integer, List<List<double[]>>> teardrops(
      Board board,
      Map<Integer, List<double[]>> polylines,
      Map<Integer, Integer> wireNet,
      Map<Integer, int[]> wirePads,
      int layer) {
    return teardrops(
        board, polylines, wireNet, wirePads, layer, MAX_LENGTH, MAX_WIDTH, BREATHING, Map.of());
  }

  private record Copper(Geometry shape, int net, double asks, double own, Locals.Side side) {}

  private record End(Pad pad, List<double[]> pts, double reach, double size) {}

  /**
   * wire id -> teardrops, each [pad centre, pad point, track left, track right, pad point, tip]:
   * the first five are the outline, the sixth is the centre of the track where the teardrop starts.
   * ({@code wirePads}: wire id -> its two pads.)
   *
   * <p>Between two pads too close for a teardrop each, the two are made together: each takes half
   * of the trace, and they meet in one line across it, their "track left" and "track right", so
   * that the pair is an hourglass with no notch at its waist.
   *
   * <p>Round pads get tangent lines to the pad circle; other convex pads get lines to the two pad
   * corners that bound the pad as seen from the trace. Pads that are not convex get none.
   *
   * <p>Teardrops are added after routing, so they never take space a trace could have used. Each
   * is limited to {@code maxLength} beyond the pad and {@code maxWidth} across, and what it adds to
   * the pad keeps {@code breathing} clearances from foreign copper and traces if it can. Where
   * things are cramped it is shortened; then it keeps the plain clearance, like a trace; then it is
   * made narrower; and only then left out. It always keeps the full clearance from the board edge.
   * Over its pad it is the pad's copper, except where the pad lies in a keepout or within its
   * clearance: a teardrop is drawn as traces, and traces may not go there (ulx3s: the fill of a
   * teardrop met from a long pad's side ended 0.1 mm inside a keepout that covers a corner of the
   * pad).
   *
   * <p>{@code anchors}: where traces end on the pads whose centre lies in a keepout ({@code
   * pmap.padAnchor}). Such a pad's teardrop is drawn from its anchor, as on a pad of any shape (its
   * corners as seen from the trace, drawn in towards the anchor), not from its centre.
   */
  public static Map<Integer, List<List<double[]>>> teardrops(
      Board board,
      Map<Integer, List<double[]>> polylines,
      Map<Integer, Integer> wireNet,
      Map<Integer, int[]> wirePads,
      int layer,
      double maxLength,
      double maxWidth,
      double breathing,
      Map<Integer, double[]> anchors) {
    Rules rules = board.rules;
    Map<Integer, Pad> pads = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      pads.put(p.padId, p);
    }
    // (with what each asks of foreign copper: Rules.apart; a teardrop keeps the larger of that and
    // its net's clearance)
    List<Copper> copper = new ArrayList<>();
    for (Pad p : pads.values()) {
      copper.add(
          new Copper(p.shape, p.netId, rules.apart(p.netId, p.clearance), p.clearance,
              Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, layer, rules.maskOf(p.shape, layer))));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(
          new Copper(o.shape, o.netId, rules.apart(o.netId, o.clearance), o.clearance,
              Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer))));
    }
    double beyond = rules.widestClearance() - rules.baseClearance(); // the most any asks beyond a net's
    for (Copper c : copper) {
      beyond = Relax.firstMax(beyond, c.asks() - rules.baseClearance());
    }
    List<Integer> ids = new ArrayList<>(polylines.keySet());
    List<LineString> lines = new ArrayList<>();
    for (int w : ids) {
      lines.add(Geo.line(polylines.get(w)));
    }
    List<Geometry> shapes = new ArrayList<>();
    for (Copper c : copper) {
      shapes.add(c.shape());
    }
    Spatial.Tree treeC = copper.isEmpty() ? null : new Spatial.Tree(shapes);
    Spatial.Tree treeW = lines.isEmpty() ? null : new Spatial.Tree(lines);
    // (where local rules hold, the traces piece by piece, each with its width and place)
    List<Drc.Piece> pieces = new ArrayList<>();
    if (rules.local()) {
      for (int w : ids) {
        if (polylines.get(w).size() >= 2) {
          pieces.addAll(Drc.pieces(rules, w, wireNet.get(w), polylines.get(w), layer));
        }
      }
      beyond = Relax.firstMax(beyond, rules.widestAny() - rules.baseClearance());
    }
    List<Geometry> pieceLines = new ArrayList<>();
    for (Drc.Piece p : pieces) {
      pieceLines.add(p.line());
    }
    Spatial.Tree treeP = pieceLines.isEmpty() ? null : new Spatial.Tree(pieceLines);
    double edge = rules.outlineInset() - rules.baseWidth() / 2.0;
    // max(rules.net_width.values(), default=rules.trace_width)
    double widestNet = rules.traceWidth;
    boolean firstWidth = true;
    for (double v : rules.netWidth.values()) {
      widestNet = firstWidth ? v : Relax.firstMax(widestNet, v);
      firstWidth = false;
    }
    Geometry boundary = board.outline.getBoundary();
    List<Obstacle> keepouts = Exits.keepoutsOn(board, layer);
    List<Geometry> keepShapes = new ArrayList<>();
    double beyondK = 0.0;
    for (int i = 0; i < keepouts.size(); i++) {
      keepShapes.add(keepouts.get(i).shape);
      double a = rules.apart(-1, keepouts.get(i).clearance);
      beyondK = i == 0 ? a : Relax.firstMax(beyondK, a);
    }
    Spatial.Tree treeK = keepouts.isEmpty() ? null : new Spatial.Tree(keepShapes);
    // (copper of another net, or of none, that reaches into a pad or comes within the clearance of
    // it: a solder jumper's bridge, measured whole, T27; copper tied to the pad's net is the pad's)
    List<Obstacle> foreign = new ArrayList<>();
    List<Geometry> foreignShapes = new ArrayList<>();
    double beyondF = 0.0;
    for (Obstacle o : board.obstaclesOn(layer)) {
      if (o.copper || o.netId >= 0) {
        foreign.add(o);
        foreignShapes.add(o.shape);
        beyondF = Math.max(beyondF, Math.max(rules.widestClearance(), rules.apart(o.netId, o.clearance)));
      }
    }
    Spatial.Tree treeF = foreign.isEmpty() ? null : new Spatial.Tree(foreignShapes);
    final double beyondForeign = beyondF;
    Map<Integer, Geometry> bare = new LinkedHashMap<>();
    final double beyondKeep = beyondK;
    // The part of a pad that a teardrop may cover as the pad's own copper: all of it, less where it
    // lies in a keepout or closer to one than the keepout's clearance, and less where foreign copper
    // reaches into it or comes closer than the clearance (what lies there is added copper, and keeps
    // its distance as any is made to).
    Function<Pad, Geometry> ownCopper =
        pad ->
            bare.computeIfAbsent(
                pad.padId,
                k -> {
                  List<Geometry> zone = new ArrayList<>();
                  if (treeK != null) {
                    for (int i : treeK.dwithin(pad.shape, beyondKeep)) {
                      Obstacle o = keepouts.get(i);
                      if (pad.shape.distance(o.shape) < rules.apart(-1, o.clearance)) {
                        zone.add(Inflate.inflate(o.shape, rules.apart(-1, o.clearance)));
                      }
                    }
                  }
                  if (treeF != null) {
                    for (int i : treeF.dwithin(pad.shape, beyondForeign)) {
                      Obstacle o = foreign.get(i);
                      double apart = Math.max(rules.clearance(pad.netId), rules.apart(o.netId, o.clearance));
                      if (o.netId != pad.netId && !o.tied.contains(pad.netId) && pad.shape.distance(o.shape) < apart) {
                        zone.add(Inflate.inflate(o.shape, apart));
                      }
                    }
                  }
                  return zone.isEmpty() ? pad.shape : Geo.difference(pad.shape, Geo.union(zone));
                });
    Map<Integer, List<List<double[]>>> out = new LinkedHashMap<>();
    for (var entry : polylines.entrySet()) {
      int w = entry.getKey();
      List<double[]> line = entry.getValue();
      int net = wireNet.get(w);
      if (rules.netDrawn.containsKey(net)) {
        continue; // routed with part of its margin given up: none to spare for a teardrop
      }
      double half = rules.width(net) / 2.0;
      double clearance = rules.clearance(net);
      double roomy = clearance * Relax.firstMax(1.0, breathing);
      // (Where local rules hold: none at an end where the trace is narrowed there.)
      boolean[] narrowed = new boolean[2];
      if (rules.local() && line.size() >= 2) {
        for (int s = 0; s < 2; s++) {
          double[] q = s == 0 ? line.get(0) : line.get(line.size() - 1);
          narrowed[s] = rules.widthAt(net, layer, q[0], q[1]) != rules.width(net);
        }
      }
      // Each end: its pad, the trace seen from it, how far along the trace the pad reaches, the
      // pad's size.
      List<End> ends = new ArrayList<>(2);
      List<double[]> back = new ArrayList<>(line);
      Collections.reverse(back);
      int[] padIds = wirePads.get(w);
      for (int s = 0; s < 2; s++) {
        List<double[]> pts = s == 0 ? line : back;
        Pad pad = pads.get(padIds[s]);
        if (pad == null || narrowed[s]) {
          ends.add(new End(null, pts, 0.0, 0.0));
        } else if (pad.radius != null && !anchors.containsKey(padIds[s])) {
          ends.add(new End(pad, pts, pad.radius, pad.radius));
        } else if (pad.shape.convexHull().getArea() > pad.shape.getArea() * 1.01) {
          // Not convex (a custom pad, say an L joining a pin to a jumper): the lines to its
          // bounding corners can run over what is not the pad.
          ends.add(new End(null, pts, 0.0, 0.0));
        } else {
          // Where the trace leaves the pad, and half the pad's smaller dimension (its inscribed
          // radius).
          // (From where the trace ends on it: its centre, or its anchor.)
          Geometry leave = Geo.intersection(Geo.line(pts), pad.shape.getExteriorRing());
          double[] c = anchors.containsKey(padIds[s]) ? anchors.get(padIds[s]) : pad.centre();
          Point pc = Geo.point(c[0], c[1]);
          double reach = 0.0;
          if (!leave.isEmpty()) {
            for (int g = 0; g < leave.getNumGeometries(); g++) {
              double dd = pc.distance(leave.getGeometryN(g));
              reach = g == 0 ? dd : Relax.firstMax(reach, dd);
            }
          }
          ends.add(
              new End(
                  leave.isEmpty() ? null : pad,
                  pts,
                  reach,
                  pad.shape.getExteriorRing().distance(pc)));
        }
      }
      Fits fits =
          new Fits(
              board, boundary, edge, treeC, copper, net, beyond, treeW, ids, lines, wireNet, rules,
              widestNet, ownCopper, layer, pieces, treeP);

      // Of the trace between its two pads each end's teardrop may take half: on a trace shorter
      // than two teardrops they would otherwise reach past each other, each with its point inside
      // the other's pad.
      double sum = 0.0;
      for (int i = 0; i + 1 < line.size(); i++) {
        sum += dist(line.get(i), line.get(i + 1));
      }
      double length = sum;
      double share = (length - ends.get(0).reach() - ends.get(1).reach()) / 2.0;
      Pad padA = ends.get(0).pad();
      Pad padB = ends.get(1).pad();
      double sizeA = ends.get(0).size();
      double sizeB = ends.get(1).size();
      if (padA != null
          && padB != null
          && share > 0.0
          && Relax.firstMin(LENGTH * sizeA, maxLength) + Relax.firstMin(LENGTH * sizeB, maxLength)
              > 2.0 * share) {
        // No room for two teardrops: each takes half of the trace, and they are made together, so
        // that they meet in one line across the trace, as wide as the trace. (Each made by itself
        // ends in sides tangent to the trace's round end, and two such ends cross and leave a
        // notch either side.)
        double[] mid = pointAt(ends.get(0).pts(), ends.get(0).reach() + share);
        double[][] tries = {
          {maxWidth, roomy},
          {maxWidth, clearance},
          {Relax.firstMin(maxWidth, 2.0 * Relax.firstMin(sizeA, sizeB)) / 2.0, clearance}
        };
        for (double[] tr : tries) {
          double widest = tr[0];
          double room = tr[1];
          List<double[]> one = mid != null ? shaped(padA, mid, widest, half, anchors) : null;
          List<double[]> two = mid != null ? shaped(padB, mid, widest, half, anchors) : null;
          if (one == null || two == null) {
            continue;
          }
          double[] ca = anchors.containsKey(padA.padId) ? anchors.get(padA.padId) : padA.centre();
          double[] cb = anchors.containsKey(padB.padId) ? anchors.get(padB.padId) : padB.centre();
          double dx = cb[0] - ca[0];
          double dy = cb[1] - ca[1];
          double n = Geo.hypot(dx, dy);
          if (n == 0.0) {
            n = 1.0;
          }
          double[] left = {mid[0] - half * dy / n, mid[1] + half * dx / n};
          double[] right = {mid[0] + half * dy / n, mid[1] - half * dx / n};
          List<List<double[]>> halves = new ArrayList<>();
          for (List<double[]> poly : List.of(one, two)) {
            // which of its two points on the pad is on which side of the trace
            double[] a = poly.get(1);
            double[] b = poly.get(4);
            if (dx * (a[1] - mid[1]) - dy * (a[0] - mid[0])
                < dx * (b[1] - mid[1]) - dy * (b[0] - mid[0])) {
              double[] t = a;
              a = b;
              b = t;
            }
            halves.add(new ArrayList<>(List.of(poly.get(0), a, left, right, b, mid.clone())));
          }
          if (fits.test(written(halves, rules.drawn(net)), List.of(padA, padB), room)) {
            out.put(w, halves);
            break;
          }
        }
        if (out.containsKey(w)) {
          continue;
        }
      }
      for (End end : ends) {
        if (end.pad() == null || share <= half) {
          continue;
        }
        // As large as there is room for, and a small one rather than none: shorter, then with no
        // more than the clearance every trace keeps, then narrower.
        double[][] tries = {
          {LENGTH, maxWidth, roomy},
          {LENGTH / 2.0, maxWidth, roomy},
          {LENGTH / 2.0, maxWidth, clearance},
          {LENGTH / 2.0, Relax.firstMin(maxWidth, 2.0 * end.size()) / 2.0, clearance}
        };
        for (double[] tr : tries) {
          double[] p =
              pointAt(
                  end.pts(),
                  end.reach() + Relax.firstMin(Relax.firstMin(tr[0] * end.size(), maxLength), share));
          List<double[]> poly = p != null ? shaped(end.pad(), p, tr[1], half, anchors) : null;
          if (poly != null
              && fits.test(written(List.of(poly), rules.drawn(net)), List.of(end.pad()), tr[2])) {
            out.computeIfAbsent(w, k -> new ArrayList<>()).add(poly);
            break;
          }
        }
      }
    }
    return out;
  }

  /** The teardrop of {@code pad} with its point at p, or null. */
  private static List<double[]> shaped(
      Pad pad, double[] p, double widest, double half, Map<Integer, double[]> anchors) {
    if (pad.radius != null && !anchors.containsKey(pad.padId)) {
      return round(pad.centre(), pad.radius, p, half, widest);
    }
    Coordinate[] cs = pad.shape.getExteriorRing().getCoordinates();
    List<double[]> outline = new ArrayList<>(cs.length - 1);
    for (int i = 0; i < cs.length - 1; i++) {
      outline.add(new double[] {cs[i].x, cs[i].y});
    }
    double[] at = anchors.containsKey(pad.padId) ? anchors.get(pad.padId) : pad.centre();
    return polygonal(at, outline, p, half, widest);
  }

  /** What the test of a teardrop's copper needs, for one wire ({@link #test}). */
  private record Fits(
      Board board,
      Geometry boundary,
      double edge,
      Spatial.Tree treeC,
      List<Copper> copper,
      int net,
      double beyond,
      Spatial.Tree treeW,
      List<Integer> ids,
      List<LineString> lines,
      Map<Integer, Integer> wireNet,
      Rules rules,
      double widestNet,
      Function<Pad, Geometry> ownCopper,
      int layer,
      List<Drc.Piece> pieces,
      Spatial.Tree treeP) {
    /**
     * Whether the copper {@code shape} adds to the pads {@code own} is on the board and keeps
     * {@code room} from foreign copper and traces. What has to keep its distance is what is added:
     * the part over a pad is the pad's, which stands where it stands. (Tested whole, a via at the
     * least clearance from a neighbour lost every teardrop on that side.) Over a pad, only what
     * lies outside its keepouts and their clearance is the pad's ({@code ownCopper}).
     */
    boolean test(Geometry shape, List<Pad> own, double room) {
      double mine = rules.clearance(net); // room is this, or more (breathing)
      if (!shape.isValid()
          || !board.outline.contains(shape)
          || shape.distance(boundary) < edge - 1e-6) {
        return false;
      }
      Geometry added = shape;
      for (Pad pad : own) {
        added = Geo.difference(added, ownCopper.apply(pad));
      }
      if (added.isEmpty()) {
        return false;
      }
      if (rules.local()) {
        return clearHere(added, room, mine);
      }
      if (treeC != null) {
        for (int c : treeC.dwithin(added, room + beyond - 1e-6)) {
          if (copper.get(c).net() != net
              && added.distance(copper.get(c).shape())
                  < room + Math.max(0.0, copper.get(c).asks() - mine) - 1e-6) {
            return false;
          }
        }
      }
      for (int j : treeW.dwithin(added, room + beyond + widestNet)) {
        int other = wireNet.get(ids.get(j));
        if (other != net
            && added.distance(lines.get(j))
                < room + Math.max(0.0, rules.clearance(other) - mine) + rules.width(other) / 2.0 - 1e-6) {
          return false;
        }
      }
      return true;
    }

    /**
     * {@link #test}'s clearances where local rules hold: what the rules give the added copper (as a
     * trace's, where it is) and each foreign item, beyond what the net's class asks of every one.
     */
    boolean clearHere(Geometry added, double room, double mine) {
      Locals.Side side = Rules.side(net, Locals.TRACK, layer, rules.maskOf(added, layer));
      if (treeC != null) {
        for (int c : treeC.dwithin(added, room + beyond - 1e-6)) {
          Copper cu = copper.get(c);
          if (cu.net() != net
              && added.distance(cu.shape())
                  < room + Math.max(0.0, Drc.need(rules, side, cu.side(), cu.own()) - mine) - 1e-6) {
            return false;
          }
        }
      }
      if (treeP != null) {
        for (int j : treeP.dwithin(added, room + beyond + widestNet)) {
          Drc.Piece p = pieces.get(j);
          if (p.net() != net
              && added.distance(p.line())
                  < room + Math.max(0.0, rules.pair(side, p.side()) - mine) + p.half() - 1e-6) {
            return false;
          }
        }
      }
      return true;
    }
  }
}
