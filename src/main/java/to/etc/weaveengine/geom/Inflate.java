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
  public static final double MITRE_LIMIT = 1.1;

  private Inflate() {}

  /**
   * Limited mitre joins: the result always contains the true round offset, so no clearance is lost
   * at convex corners (13.1.3), and it adds few vertices.
   */
  public static Geometry inflate(Geometry shape, double delta) {
    return Geo.bufferMitre(shape, delta, MITRE_LIMIT);
  }

  public static FreeSpace preprocess(Board board, int layer) {
    return preprocess(board, layer, 2.0);
  }

  public static FreeSpace preprocess(Board board, int layer, double maxSegment) {
    Rules rules = board.rules;
    double delta = rules.inflation();

    // (An item that asks more than the base clearance of foreign copper, by its class or its own,
    // is inflated by that much more.)
    double base = rules.baseClearance();
    // (Where local rules hold, by what it asks where it is, for the narrowest trace that may come
    // near it: Locals.View.)
    Locals.View view = rules.view(board.nets().keySet());
    Map<Integer, Geometry> inflatedPads = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      inflatedPads.put(
          p.padId,
          view == null
              ? inflate(p.shape, delta + rules.apart(p.netId, p.clearance) - base)
              : here(view, rules, p.shape, p.netId, p.isVia ? Locals.VIA : Locals.PAD, p.clearance, layer));
    }
    List<Geometry> inflated = new ArrayList<>(inflatedPads.values());
    for (Obstacle o : board.obstaclesOn(layer)) {
      inflated.add(
          view == null
              ? inflate(o.shape, delta + rules.apart(o.netId, o.clearance) - base)
              : here(view, rules, o.shape, o.netId, Locals.OTHER, o.clearance, layer));
    }

    Geometry region =
        Geo.buffer(
            board.outline,
            -rules.outlineInset(),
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
            owner[s] = padIds.get(p); // (the first, by pad order)
            break;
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
    return new FreeSpace(free, rings, ringObs, ringOwner, obsGeom, inflatedPads);
  }

  /**
   * A fixed item inflated where local rules hold: by what it asks of foreign copper there (or of
   * its own, if more), and half the narrowest trace that may come near it; part by part where what
   * is near it changes ({@link Locals#parts}).
   */
  public static Geometry here(
      Locals.View view, Rules rules, Geometry shape, int net, int kind, double own, int layer) {
    List<Geometry> grown = new ArrayList<>();
    for (var part : rules.locals.parts(shape, layer)) {
      Locals.Place place = part.getValue();
      double ask = view.owed(net, kind, place);
      if (own > 0) {
        ask = Math.max(ask, own + rules.margin);
      }
      grown.add(inflate(part.getKey(), view.baseWidthNear(place) / 2.0 + ask));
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
