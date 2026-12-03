package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;

/**
 * Preprocessing (geom/inflate.py, design section 5): inflate copper so a wire is a zero-width
 * curve.
 */
public final class Inflate {
  public static final int WALL = -1;
  /**
   * How far a grown corner may stand out, in growths: beyond it the corner is cut off flat, that far
   * from the copper's corner ({@code -Dwe.mitreLimit}, T18 experiment; 1.1 as the Python has it). The
   * true offset of a corner is round, a growth away; a square corner cut at 1.1 stands a tenth of the
   * growth outside it on the diagonal, and the gap between two pads' corners is measured two tenths
   * of the growth narrow (PCBWorld 0086: 0.108 mm of a gap of 0.976, where a 0.47 mm trace has
   * 0.104 to spare and misses by 4 um). At 1.02 a corner of a round pad's 16-gon, which stands 1.96
   * % out, is still left whole, and a square corner is cut 2 % out.
   */
  public static final double MITRE_LIMIT = Double.parseDouble(System.getProperty("we.mitreLimit", "1.1"));

  private Inflate() {}

  /**
   * Limited mitre joins: the result always contains the true round offset, so no clearance is lost
   * at convex corners (13.1.3), and it adds few vertices.
   */
  public static Geometry inflate(Geometry shape, double delta) {
    if (ROUND > 0 && (ROUND_ALL || ROUND_OTHER)) {
      return round(shape, delta);
    }
    return CORNER_CUT && delta > 0 ? cut(shape, delta) : Geo.bufferMitre(shape, delta, MITRE_LIMIT);
  }

  /**
   * T18, on ({@code -Dwe.cornerCut=false} off; the user, 2026-12-02): a grown corner is cut off where the true, round offset is,
   * not a tenth of the growth further out ({@link #MITRE_LIMIT}): a square corner by one flat cut
   * that touches the round offset on the diagonal, with as many points as the cut at 1.1 has; a
   * shallow corner (a round pad's 16-gon, 22.5 degrees a corner) is left whole, as it is now. The
   * grown shape still holds the true offset everywhere. A convex shape is offset by hand
   * ({@link #tangent}, two steps a quarter, only the corner points kept); any other by a mitre
   * limit of 1, which cuts every corner. (The gap between two pads' corners was measured two tenths
   * of the growth narrow: PCBWorld 0086, 0044.)
   */
  public static final boolean CORNER_CUT = !"false".equals(System.getProperty("we.cornerCut"));

  /** {@link #inflate} with the corners cut where the round offset is ({@link #CORNER_CUT}). */
  static Geometry cut(Geometry shape, double delta) {
    if (shape instanceof Polygon poly) {
      Geometry g = tangent(poly, delta, 2, true);
      if (g != null) {
        return g;
      }
    }
    return Geo.bufferMitre(shape, delta, 1.0);
  }

  /** {@link #inflate} with the round corners of {@link #ROUND} (N, or 8 where it is off). */
  static Geometry round(Geometry shape, double delta) {
    int n = ROUND > 0 ? ROUND : 8;
    if (TANGENT && delta > 0 && shape instanceof Polygon poly) {
      Geometry g = tangent(poly, delta, n);
      if (g != null) {
        return g;
      }
    }
    // (circumscribed: each chord of a corner touches the true offset; the sides stand off by
    // delta (1 / cos(pi / 4N) - 1), 1.3 um for delta 0.28 at N = 8)
    return Geo.buffer(shape, OUTSIDE && delta > 0 ? delta / Math.cos(Math.PI / (4 * n)) : delta, n);
  }

  /**
   * With {@link #ROUND}: a convex polygon offset by hand ({@link #tangent}): its sides at delta exactly
   * and only its corners standing out ({@code -Dwe.inflateTangent=false}: every side delta (1 /
   * cos(pi / 4N) - 1) out as well).
   */
  static final boolean TANGENT = !"false".equals(System.getProperty("we.inflateTangent"));

  /**
   * A convex polygon without holes grown by {@code delta}: each side moved out by delta, and round
   * each corner a polygon whose every side touches the circle of radius delta about it (its corners
   * at delta / cos of half the step, at most pi / 2N a step). Null for any other shape.
   */
  static Geometry tangent(Polygon poly, double delta, int n) {
    return tangent(poly, delta, n, false);
  }

  /**
   * {@link #tangent(Polygon, double, int)}; {@code lean}: without the two points of each corner that
   * lie on the moved sides (they are on the line between the corner points beside them, so the
   * shape is the same with fewer points).
   */
  static Geometry tangent(Polygon poly, double delta, int n, boolean lean) {
    if (poly.getNumInteriorRing() > 0) {
      return null;
    }
    org.locationtech.jts.geom.Coordinate[] c = poly.getExteriorRing().getCoordinates();
    int m = c.length - 1; // (closed ring)
    if (m < 3) {
      return null;
    }
    // drop repeated points
    List<double[]> pts = new ArrayList<>();
    for (int i = 0; i < m; i++) {
      double[] q = {c[i].x, c[i].y};
      if (pts.isEmpty() || Math.hypot(q[0] - pts.get(pts.size() - 1)[0], q[1] - pts.get(pts.size() - 1)[1]) > 1e-9) {
        pts.add(q);
      }
    }
    if (pts.size() > 1 && Math.hypot(pts.get(0)[0] - pts.get(pts.size() - 1)[0], pts.get(0)[1] - pts.get(pts.size() - 1)[1]) <= 1e-9) {
      pts.remove(pts.size() - 1);
    }
    m = pts.size();
    if (m < 3) {
      return null;
    }
    double area = 0;
    for (int i = 0; i < m; i++) {
      double[] a = pts.get(i);
      double[] b = pts.get((i + 1) % m);
      area += a[0] * b[1] - b[0] * a[1];
    }
    if (area < 0) {
      java.util.Collections.reverse(pts); // counter-clockwise
    }
    // convex: every turn to the left (or straight)
    for (int i = 0; i < m; i++) {
      double[] a = pts.get(i);
      double[] b = pts.get((i + 1) % m);
      double[] d = pts.get((i + 2) % m);
      double cross = (b[0] - a[0]) * (d[1] - b[1]) - (b[1] - a[1]) * (d[0] - b[0]);
      if (cross < -1e-12) {
        return null;
      }
    }
    double most = Math.PI / (2 * n);
    List<org.locationtech.jts.geom.Coordinate> out = new ArrayList<>();
    for (int i = 0; i < m; i++) {
      double[] p = pts.get((i - 1 + m) % m);
      double[] v = pts.get(i);
      double[] q = pts.get((i + 1) % m);
      double a1 = Math.atan2(-(v[0] - p[0]), v[1] - p[1]); // outward normal of p->v (CCW: (dy, -dx))
      double a2 = Math.atan2(-(q[0] - v[0]), q[1] - v[1]);
      double phi = a2 - a1;
      while (phi < 0) {
        phi += 2 * Math.PI;
      }
      while (phi >= 2 * Math.PI) {
        phi -= 2 * Math.PI;
      }
      if (!lean || !(phi > 1e-9)) {
        out.add(new org.locationtech.jts.geom.Coordinate(v[0] + delta * Math.cos(a1), v[1] + delta * Math.sin(a1)));
      }
      if (phi > 1e-9) {
        int k = Math.max(1, (int) Math.ceil(phi / most - 1e-9));
        double step = phi / k;
        double r = delta / Math.cos(step / 2);
        for (int j = 0; j < k; j++) {
          double t = a1 + step * (j + 0.5);
          out.add(new org.locationtech.jts.geom.Coordinate(v[0] + r * Math.cos(t), v[1] + r * Math.sin(t)));
        }
        if (!lean) {
          out.add(new org.locationtech.jts.geom.Coordinate(v[0] + delta * Math.cos(a2), v[1] + delta * Math.sin(a2)));
        }
      }
    }
    out.add(new org.locationtech.jts.geom.Coordinate(out.get(0)));
    try {
      Polygon g = Geo.F.createPolygon(out.toArray(new org.locationtech.jts.geom.Coordinate[0]));
      return g.isValid() ? g : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** With {@link #ROUND}: every item round, not only where it opens a passage ({@code -Dwe.inflateRoundAll}). */
  static final boolean ROUND_ALL = Boolean.getBoolean("we.inflateRoundAll");

  /** Measurement: round corners in {@link #inflate} (anchors, teardrops) though the map's are only where needed. */
  static final boolean ROUND_OTHER = Boolean.getBoolean("we.inflateRoundOther");

  /** Measurement: the map's items all round, {@link #inflate} limited mitres. */
  static final boolean ROUND_MAP = Boolean.getBoolean("we.inflateRoundMap");

  /**
   * The map's inflated items: limited mitres, but with {@link #ROUND} on, round corners for each
   * two items whose mitres meet and whose round corners do not (a passage the mitres close). Each
   * item's round shape is made only when one of its neighbours' mitres meets its own.
   */
  static List<Geometry> forMap(List<Geometry> shapes, List<Double> deltas) {
    List<Geometry> mitre = new ArrayList<>(shapes.size());
    for (int i = 0; i < shapes.size(); i++) {
      mitre.add(
          CORNER_CUT && deltas.get(i) > 0
              ? cut(shapes.get(i), deltas.get(i))
              : Geo.bufferMitre(shapes.get(i), deltas.get(i), MITRE_LIMIT));
    }
    if (ROUND <= 0) {
      return mitre;
    }
    if (ROUND_ALL || ROUND_MAP) {
      List<Geometry> all = new ArrayList<>(shapes.size());
      for (int i = 0; i < shapes.size(); i++) {
        all.add(round(shapes.get(i), deltas.get(i)));
      }
      return all;
    }
    Spatial.Tree tree = new Spatial.Tree(mitre);
    Geometry[] rounded = new Geometry[shapes.size()];
    boolean[] use = new boolean[shapes.size()];
    for (int i = 0; i < shapes.size(); i++) {
      for (int j : tree.query(mitre.get(i))) {
        if (j <= i || !mitre.get(i).intersects(mitre.get(j))) {
          continue;
        }
        if (rounded[i] == null) {
          rounded[i] = round(shapes.get(i), deltas.get(i));
        }
        if (rounded[j] == null) {
          rounded[j] = round(shapes.get(j), deltas.get(j));
        }
        if (!rounded[i].intersects(rounded[j])) {
          use[i] = true;
          use[j] = true;
        }
      }
    }
    List<Geometry> out = new ArrayList<>(shapes.size());
    for (int i = 0; i < shapes.size(); i++) {
      out.add(use[i] ? rounded[i] : mitre.get(i));
    }
    return out;
  }

  /**
   * T18 experiment ({@code -Dwe.inflateRound=N}, 0 off): round corners of N segments a quarter, the
   * corners on the true offset (inside it by at most delta (1 - cos(pi / 4N)) between them) in place
   * of the limited mitres, which stand up to a tenth of delta outside it and close a gap that has
   * micrometres to spare between two corners (PCBWorld 0024: 0.566 where 0.558 is needed). The map
   * only; the drawing and the checks measure the copper itself.
   */
  public static final int ROUND = Integer.getInteger("we.inflateRound", 0);

  /** With {@link #ROUND}: the corners round the true offset, not inside it ({@code -Dwe.inflateOutside=false}). */
  static final boolean OUTSIDE = !"false".equals(System.getProperty("we.inflateOutside"));

  public static FreeSpace preprocess(Board board, int layer) {
    return preprocess(board, layer, 2.0);
  }

  public static FreeSpace preprocess(Board board, int layer, double maxSegment) {
    Rules rules = board.rules;
    // (T18, Rules.AT_RULE: the map's copper grown by the rule less a little, not the rule and the margin)
    double shift = rules.mapShift();
    double delta = rules.inflation() - shift;

    // (An item that asks more than the base clearance of foreign copper, by its class or its own,
    // is inflated by that much more.)
    double base = rules.baseClearance();
    // (Where local rules hold, by what it asks where it is, for the narrowest trace that may come
    // near it: Locals.View.)
    Locals.View view = rules.view(board.routedNets());
    Map<Integer, Geometry> inflatedPads = new LinkedHashMap<>();
    List<Geometry> inflated = new ArrayList<>();
    List<Grown> grownFor = view == null ? null : new ArrayList<>();
    if (view == null) {
      List<Geometry> shapes = new ArrayList<>();
      List<Double> deltas = new ArrayList<>();
      List<Pad> padsHere = board.padsOn(layer);
      for (Pad p : padsHere) {
        shapes.add(p.shape);
        deltas.add(delta + rules.apart(p.netId, p.clearance) - base);
      }
      for (Obstacle o : board.obstaclesOn(layer)) {
        shapes.add(o.shape);
        deltas.add(delta + rules.apart(o.netId, o.clearance) - base);
      }
      List<Geometry> grown = forMap(shapes, deltas);
      for (int i = 0; i < padsHere.size(); i++) {
        inflatedPads.put(padsHere.get(i).padId, grown.get(i));
      }
      inflated.addAll(grown);
    } else {
      for (Pad p : board.padsOn(layer)) {
        inflatedPads.put(
            p.padId,
            here(view, rules, p.shape, p.netId, p.isVia ? Locals.VIA : Locals.PAD, p.clearance, layer, grownFor, shift));
      }
      inflated.addAll(inflatedPads.values());
      for (Obstacle o : board.obstaclesOn(layer)) {
        inflated.add(here(view, rules, o.shape, o.netId, Locals.OTHER, o.clearance, layer, grownFor, shift));
      }
    }

    Geometry region =
        Geo.buffer(
            board.outline,
            -(rules.outlineInset() - shift), // (the edge clearance has the margin in it as well)
            Geo.QUAD_SEGS,
            org.locationtech.jts.operation.buffer.BufferParameters.CAP_ROUND,
            org.locationtech.jts.operation.buffer.BufferParameters.JOIN_MITRE,
            5.0);
    Geometry free = inflated.isEmpty() ? region : region.difference(UnaryUnionOp.union(inflated));
    free = Geo.setPrecision(free, Geo.EPS);
    // Long walls get intermediate vertices (still on the obstacle, so every gate stays a choke
    // between two boundaries). Without them the only gates from a pad to a long wall run to its
    // far-away corners, and neither the capacity estimate nor the realisation sees the real
    // pad-to-wall gap.
    free = Geo.segmentize(free, maxSegment * rules.pitch());
    List<Polygon> polys = new ArrayList<>();
    for (Polygon p : Geo.polygons(free)) {
      if (p.getArea() > Geo.EPS) {
        polys.add(p);
      }
    }
    if (polys.isEmpty()) {
      throw new IllegalArgumentException("board has no routable free space");
    }
    free = Geo.ofPolygons(polys);

    // Merged obstacle pieces: every exterior ring is the outline group (id 0), every interior ring
    // is one merged piece with its own id.
    List<double[][]> rings = new ArrayList<>();
    List<Integer> ringObs = new ArrayList<>();
    List<LinearRing> ringGeoms = new ArrayList<>();
    int nextId = 1;
    for (Polygon poly : polys) {
      rings.add(Geo.coords(poly.getExteriorRing()));
      ringGeoms.add(poly.getExteriorRing());
      ringObs.add(0);
      for (int h = 0; h < poly.getNumInteriorRing(); h++) {
        rings.add(Geo.coords(poly.getInteriorRingN(h)));
        ringGeoms.add(poly.getInteriorRingN(h));
        ringObs.add(nextId++);
      }
    }

    // Terminal ownership (5.4): a boundary segment belongs to pad P when it lies on P's own
    // inflated boundary.
    List<Integer> padIds = new ArrayList<>(inflatedPads.keySet());
    List<Geometry> padRings = new ArrayList<>();
    for (int id : padIds) {
      padRings.add(exterior(inflatedPads.get(id)));
    }
    // (a segment on the boundaries of several pads goes to one a trace may end on: the round end of
    // a way out's stub and the pad that stands on it have the same boundary there, to the last
    // digit when the stub runs along an axis or a diagonal, and the stub is no end of anything)
    Map<Integer, Boolean> ends = new java.util.HashMap<>();
    for (Pad p : board.padsOn(layer)) {
      ends.put(p.padId, p.terminal());
    }
    Spatial.Tree tree = padIds.isEmpty() ? null : new Spatial.Tree(padRings);
    List<int[]> ringOwner = new ArrayList<>();
    for (double[][] ring : rings) {
      int[] owner = new int[ring.length - 1];
      Arrays.fill(owner, WALL);
      if (tree != null) {
        for (int s = 0; s < ring.length - 1; s++) {
          double mx = (ring[s][0] + ring[s + 1][0]) / 2.0;
          double my = (ring[s][1] + ring[s + 1][1]) / 2.0;
          for (int p : tree.dwithin(Geo.point(mx, my), 10 * Geo.EPS)) {
            if (owner[s] == WALL) {
              owner[s] = padIds.get(p); // (the first, by pad order)
            }
            if (ends.getOrDefault(padIds.get(p), false)) {
              owner[s] = padIds.get(p); // (the first that is an end)
              break;
            }
          }
        }
      }
      ringOwner.add(owner);
    }

    Map<Integer, List<LineString>> byObs = new LinkedHashMap<>();
    for (int i = 0; i < rings.size(); i++) {
      byObs.computeIfAbsent(ringObs.get(i), k -> new ArrayList<>()).add(ringGeoms.get(i));
    }
    Map<Integer, Geometry> obsGeom = new LinkedHashMap<>();
    for (var e : byObs.entrySet()) {
      List<LineString> rs = e.getValue();
      obsGeom.put(
          e.getKey(),
          rs.size() == 1
              ? Geo.F.createLinearRing(rs.get(0).getCoordinateSequence())
              : Geo.F.createMultiLineString(rs.toArray(new LineString[0])));
    }
    return new FreeSpace(
        free, rings, ringObs, ringOwner, obsGeom, inflatedPads, grownFor == null ? null : new Bases(grownFor));
  }

  /**
   * A fixed item inflated where local rules hold: by what it asks of foreign copper there (or of
   * its own, if more), and half the narrowest trace that may come near it; part by part where what
   * is near it changes ({@link Locals#parts}).
   */
  public static Geometry here(
      Locals.View view, Rules rules, Geometry shape, int net, int kind, double own, int layer) {
    return here(view, rules, shape, net, kind, own, layer, null);
  }

  /** A part of a fixed item as it is grown for the map: its outline, and the base width it is grown for. */
  public record Grown(Geometry edge, double base) {}

  /**
   * The base width the copper at a point of the free space's boundary is grown for ({@link
   * Locals.View#baseWidthNear} of the item's part there): what a gate that ends there, and a wire
   * drawn past it, may count on ({@code PlanarMap.vBase}).
   */
  public static final class Bases {
    private final Spatial.Tree tree;
    private final double[] base;

    Bases(List<Grown> grown) {
      List<Geometry> edges = new ArrayList<>();
      base = new double[grown.size()];
      for (int i = 0; i < base.length; i++) {
        edges.add(grown.get(i).edge());
        base[i] = grown.get(i).base();
      }
      tree = edges.isEmpty() ? null : new Spatial.Tree(edges);
    }

    /**
     * The narrowest base of the grown parts whose outline passes the point (several where two
     * items' outlines cross); NaN where none does (the board's edge).
     */
    public double at(double x, double y) {
      if (tree == null) {
        return Double.NaN;
      }
      double least = Double.NaN;
      for (int i : tree.dwithin(Geo.point(x, y), 10 * Geo.EPS)) {
        if (Double.isNaN(least) || base[i] < least) {
          least = base[i];
        }
      }
      return least;
    }
  }

  /** {@link #here} that also notes each part as it is grown ({@code into}; null: not noted). */
  public static Geometry here(
      Locals.View view, Rules rules, Geometry shape, int net, int kind, double own, int layer, List<Grown> into) {
    return here(view, rules, shape, net, kind, own, layer, into, 0.0);
  }

  /** {@link #here} grown {@code shift} less (the map's copper with {@code Rules.AT_RULE}). */
  static Geometry here(
      Locals.View view, Rules rules, Geometry shape, int net, int kind, double own, int layer, List<Grown> into,
      double shift) {
    List<Geometry> grown = new ArrayList<>();
    for (var part : rules.locals.parts(shape, layer)) {
      Locals.Place place = part.getValue();
      double ask = view.owed(net, kind, place);
      if (own > 0) {
        ask = Math.max(ask, own + rules.margin);
      }
      double base = view.baseWidthNear(place);
      Geometry g = inflate(part.getKey(), base / 2.0 + ask - shift);
      grown.add(g);
      if (into != null && !g.isEmpty()) {
        into.add(new Grown(g.getBoundary(), base));
      }
    }
    return grown.size() == 1 ? grown.get(0) : UnaryUnionOp.union(grown);
  }

  /** The exterior ring of a polygon (of the largest piece, should a buffer give several). */
  public static LineString exterior(Geometry g) {
    List<Polygon> ps = Geo.polygons(g);
    Polygon best = ps.get(0);
    for (Polygon p : ps) {
      if (p.getArea() > best.getArea()) {
        best = p;
      }
    }
    return best.getExteriorRing();
  }
}
