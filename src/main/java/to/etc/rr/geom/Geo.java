package to.etc.rr.geom;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.CoordinateList;
import org.locationtech.jts.geom.CoordinateSequence;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryCollection;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.geom.util.AffineTransformation;
import org.locationtech.jts.geom.util.GeometryTransformer;
import org.locationtech.jts.operation.buffer.BufferOp;
import org.locationtech.jts.operation.buffer.BufferParameters;
import org.locationtech.jts.operation.overlayng.OverlayNG;
import org.locationtech.jts.operation.overlayng.OverlayNGRobust;
import org.locationtech.jts.precision.GeometryPrecisionReducer;

/**
 * The shapely operations the Python WeaveEngine uses, done with JTS the way shapely (GEOS) does them. See
 * PORTING.md, "shapely -> JTS".
 */
public final class Geo {
  /** Global epsilon (board.py ``EPS``). */
  public static final double EPS = 1e-6;

  /** shapely's default buffer resolution (segments per quarter circle). */
  public static final int QUAD_SEGS = 16;

  public static final GeometryFactory F = new GeometryFactory();

  private Geo() {}

  /**
   * The hypotenuse as {@code sqrt(x * x + y * y)}: within an ulp or two of the correctly rounded
   * value for the millimetres of a board, and without the overflow guards of {@link Math#hypot},
   * which cost it a hundred nanoseconds a call. The search kernel calls this per node.
   */
  public static double hypot(double x, double y) {
    return Math.sqrt(x * x + y * y);
  }

  public static Point point(double x, double y) {
    return F.createPoint(new Coordinate(x, y));
  }

  /** shapely ``box(minx, miny, maxx, maxy)``, with its vertex order (ccw=True). */
  public static Polygon box(double minx, double miny, double maxx, double maxy) {
    return F.createPolygon(
        new Coordinate[] {
          new Coordinate(maxx, miny),
          new Coordinate(maxx, maxy),
          new Coordinate(minx, maxy),
          new Coordinate(minx, miny),
          new Coordinate(maxx, miny)
        });
  }

  /** A polygon from its vertices (closed if the list is not). */
  public static Polygon polygon(List<double[]> vertices) {
    return F.createPolygon(ring(vertices));
  }

  public static LinearRing ring(List<double[]> vertices) {
    List<Coordinate> cs = new ArrayList<>(vertices.size() + 1);
    for (double[] v : vertices) {
      cs.add(new Coordinate(v[0], v[1]));
    }
    if (!cs.isEmpty() && !cs.get(0).equals2D(cs.get(cs.size() - 1))) {
      cs.add(new Coordinate(cs.get(0)));
    }
    return F.createLinearRing(cs.toArray(new Coordinate[0]));
  }

  public static LineString line(double[]... points) {
    Coordinate[] cs = new Coordinate[points.length];
    for (int i = 0; i < points.length; i++) {
      cs[i] = new Coordinate(points[i][0], points[i][1]);
    }
    return F.createLineString(cs);
  }

  public static LineString line(List<double[]> points) {
    return line(points.toArray(new double[0][]));
  }

  /** shapely ``geom.buffer(d)`` (round joins, 16 segments per quarter). */
  public static Geometry buffer(Geometry g, double d) {
    return buffer(g, d, QUAD_SEGS);
  }

  /** shapely ``geom.buffer(d, quad_segs=q)``. */
  public static Geometry buffer(Geometry g, double d, int quadSegs) {
    BufferParameters p = new BufferParameters();
    p.setQuadrantSegments(quadSegs);
    return BufferOp.bufferOp(g, d, p);
  }

  /**
   * A trace's copper, {@code half} its width either side of {@code line}, as a polygon that holds
   * all of it and is no wider than it across: each segment exactly (a rectangle), and at each vertex
   * a 16-gon drawn round the circle there ({@code half / cos(pi/16)} to its corners, as {@code
   * Pad.circlePolygon}), turned so that its sides touch the circle across the segment: none of its
   * corners stands out sideways. (A buffer's corners lie on the circle and its sides cut inside it,
   * by up to 2 % of the radius: 19 um at the end of a 2 mm trace.)
   */
  public static Geometry stroke(List<double[]> line, double half) {
    List<Geometry> parts = new ArrayList<>();
    double reach = half / Math.cos(Math.PI / 16.0);
    double along = 0.0; // (the direction at a vertex: of the segment before it, the first's at the start)
    boolean known = false;
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      double dx = b[0] - a[0];
      double dy = b[1] - a[1];
      double len = Math.hypot(dx, dy);
      if (len == 0.0) {
        continue;
      }
      if (!known) {
        along = Math.atan2(dy, dx);
        known = true;
      }
      double nx = -dy / len * half;
      double ny = dx / len * half;
      parts.add(polygon(List.of(
          new double[] {a[0] + nx, a[1] + ny},
          new double[] {b[0] + nx, b[1] + ny},
          new double[] {b[0] - nx, b[1] - ny},
          new double[] {a[0] - nx, a[1] - ny})));
    }
    double[] dir = new double[line.size()];
    double now = along;
    for (int i = 0; i < line.size(); i++) {
      if (i > 0) {
        double[] a = line.get(i - 1);
        double[] b = line.get(i);
        if (b[0] != a[0] || b[1] != a[1]) {
          now = Math.atan2(b[1] - a[1], b[0] - a[0]);
        }
      }
      dir[i] = now;
    }
    for (int i = 0; i < line.size(); i++) {
      double[] c = line.get(i);
      List<double[]> ring = new ArrayList<>();
      for (int k = 0; k < 16; k++) {
        double t = dir[i] + Math.PI / 2.0 + Math.PI / 16.0 + k * Math.PI / 8.0;
        ring.add(new double[] {c[0] + reach * Math.cos(t), c[1] + reach * Math.sin(t)});
      }
      parts.add(polygon(ring));
    }
    return union(parts);
  }

  /** shapely ``geom.buffer(d, join_style="mitre", mitre_limit=limit)``. */
  public static Geometry bufferMitre(Geometry g, double d, double limit) {
    BufferParameters p = new BufferParameters();
    p.setQuadrantSegments(QUAD_SEGS);
    p.setJoinStyle(BufferParameters.JOIN_MITRE);
    p.setMitreLimit(limit);
    return BufferOp.bufferOp(g, d, p);
  }

  /** shapely ``geom.buffer(d, cap_style=..., join_style=...)`` in full. */
  public static Geometry buffer(Geometry g, double d, int quadSegs, int cap, int join, double mitre) {
    BufferParameters p = new BufferParameters();
    p.setQuadrantSegments(quadSegs);
    p.setEndCapStyle(cap);
    p.setJoinStyle(join);
    p.setMitreLimit(mitre);
    return BufferOp.bufferOp(g, d, p);
  }

  /**
   * shapely ``set_precision(g, grid)``. As in GEOS, the result keeps the grid as its precision
   * model, so what is later made of it is on the grid too: points that {@link #segmentize} adds are
   * rounded to it (GEOS does that; JTS only does it when the geometry carries the grid).
   */
  public static Geometry setPrecision(Geometry g, double grid) {
    GeometryPrecisionReducer r = new GeometryPrecisionReducer(new PrecisionModel(1.0 / grid));
    r.setChangePrecisionModel(true);
    return r.reduce(g);
  }

  /**
   * Every segment longer than {@code maxSegment} split into equal parts no longer than it, the
   * points added put on the geometry's precision grid, so that every vertex of the free space is
   * on the one grid ({@link #setPrecision} has put the others there). JTS's {@code Densifier}
   * leaves them off it, and the maps built from a dumped triangulation then do not find them.
   */
  public static Geometry segmentize(Geometry g, double maxSegment) {
    PrecisionModel pm = g.getPrecisionModel();
    GeometryTransformer t =
        new GeometryTransformer() {
          @Override
          protected CoordinateSequence transformCoordinates(CoordinateSequence coords, Geometry parent) {
            Coordinate[] pts = coords.toCoordinateArray();
            CoordinateList out = new CoordinateList();
            for (int i = 0; i < pts.length - 1; i++) {
              Coordinate p0 = pts[i];
              Coordinate p1 = pts[i + 1];
              out.add(new Coordinate(p0), false);
              double len = p0.distance(p1);
              if (len <= maxSegment) {
                continue;
              }
              double count = Math.ceil(len / maxSegment);
              double segLen = len / count;
              for (int j = 1; j < count; j++) {
                double frac = (j * segLen) / len;
                Coordinate p = new Coordinate(p0.x + frac * (p1.x - p0.x), p0.y + frac * (p1.y - p0.y));
                pm.makePrecise(p);
                out.add(p, false);
              }
            }
            if (pts.length > 0) {
              out.add(new Coordinate(pts[pts.length - 1]), false);
            }
            return factory.getCoordinateSequenceFactory().create(out.toCoordinateArray());
          }

          @Override
          protected Geometry transformPolygon(Polygon geom, Geometry parent) {
            // The result is not repaired: the shape is kept exactly as it is.
            LinearRing shell = (LinearRing) transformLinearRing(geom.getExteriorRing(), geom);
            LinearRing[] holes = new LinearRing[geom.getNumInteriorRing()];
            for (int i = 0; i < holes.length; i++) {
              holes[i] = (LinearRing) transformLinearRing(geom.getInteriorRingN(i), geom);
            }
            return factory.createPolygon(shell, holes);
          }
        };
    return t.transform(g);
  }

  /** shapely ``affinity.rotate(g, degrees, origin=(x, y))`` (counter-clockwise). */
  public static Geometry rotate(Geometry g, double degrees, double x, double y) {
    return AffineTransformation.rotationInstance(Math.toRadians(degrees), x, y).transform(g);
  }

  /** shapely ``affinity.translate``. */
  public static Geometry translate(Geometry g, double dx, double dy) {
    return AffineTransformation.translationInstance(dx, dy).transform(g);
  }

  /** shapely ``affinity.scale(g, sx, sy, origin=(x, y))``. */
  public static Geometry scale(Geometry g, double sx, double sy, double x, double y) {
    return AffineTransformation.scaleInstance(sx, sy, x, y).transform(g);
  }

  /**
   * shapely ``affinity.affine_transform(g, [a, b, d, e, xoff, yoff])``: {@code x' = a * x + b * y +
   * xoff}, {@code y' = d * x + e * y + yoff}, evaluated in that order (as shapely does).
   */
  public static Geometry affine(
      Geometry g, double a, double b, double d, double e, double xoff, double yoff) {
    if (g.isEmpty()) {
      return g;
    }
    return new AffineTransformation(a, b, xoff, d, e, yoff).transform(g);
  }

  /**
   * shapely ``affinity.rotate(g, degrees, origin=(x0, y0))`` exactly: the angle converted as {@code
   * degrees * pi / 180}, a cosine or sine below 2.5e-16 taken as 0 (so a quarter turn is exact),
   * and shapely's matrix. {@link #rotate} differs from it in the last bits.
   */
  public static Geometry affinityRotate(Geometry g, double degrees, double x0, double y0) {
    if (g.isEmpty()) {
      return g;
    }
    double angle = degrees * Math.PI / 180.0;
    double cosp = Math.cos(angle);
    double sinp = Math.sin(angle);
    if (Math.abs(cosp) < 2.5e-16) {
      cosp = 0.0;
    }
    if (Math.abs(sinp) < 2.5e-16) {
      sinp = 0.0;
    }
    return affine(
        g,
        cosp,
        -sinp,
        sinp,
        cosp,
        x0 - x0 * cosp + y0 * sinp,
        y0 - x0 * sinp - y0 * cosp);
  }

  /** shapely ``affinity.rotate(g, degrees)``: about the centre of its bounding box. */
  public static Geometry affinityRotate(Geometry g, double degrees) {
    if (g.isEmpty()) {
      return g;
    }
    Envelope e = g.getEnvelopeInternal();
    return affinityRotate(
        g, degrees, (e.getMinX() + e.getMaxX()) / 2.0, (e.getMinY() + e.getMaxY()) / 2.0);
  }

  /**
   * shapely ``unary_union`` / ``union_all`` of a list: the geometries as one collection, unioned
   * with OverlayNG (what GEOS 3.9 and later use; JTS's {@code Geometry.union} still uses the old
   * overlay unless told otherwise).
   */
  public static Geometry union(Collection<? extends Geometry> geoms) {
    return OverlayNGRobust.union(
        F.createGeometryCollection(geoms.toArray(new Geometry[0])));
  }

  /** shapely ``a.difference(b)`` (OverlayNG, as GEOS). */
  public static Geometry difference(Geometry a, Geometry b) {
    return OverlayNGRobust.overlay(a, b, OverlayNG.DIFFERENCE);
  }

  /** shapely ``a.intersection(b)`` (OverlayNG, as GEOS). */
  public static Geometry intersection(Geometry a, Geometry b) {
    return OverlayNGRobust.overlay(a, b, OverlayNG.INTERSECTION);
  }

  /** shapely ``a.symmetric_difference(b)`` (OverlayNG, as GEOS). */
  public static Geometry symDifference(Geometry a, Geometry b) {
    return OverlayNGRobust.overlay(a, b, OverlayNG.SYMDIFFERENCE);
  }

  /**
   * shapely ``g.bounds``: {minx, miny, maxx, maxy}, all NaN for an empty geometry (JTS gives a
   * null envelope there).
   */
  public static double[] bounds(Geometry g) {
    if (g.isEmpty()) {
      return new double[] {Double.NaN, Double.NaN, Double.NaN, Double.NaN};
    }
    Envelope e = g.getEnvelopeInternal();
    return new double[] {e.getMinX(), e.getMinY(), e.getMaxX(), e.getMaxY()};
  }

  /** The polygons of a geometry (``getattr(g, "geoms", [g])`` filtered to polygons). */
  public static List<Polygon> polygons(Geometry g) {
    List<Polygon> out = new ArrayList<>();
    collect(g, out);
    return out;
  }

  private static void collect(Geometry g, List<Polygon> out) {
    if (g instanceof Polygon p) {
      if (!p.isEmpty()) {
        out.add(p);
      }
    } else if (g instanceof MultiPolygon || g instanceof GeometryCollection) {
      for (int i = 0; i < g.getNumGeometries(); i++) {
        collect(g.getGeometryN(i), out);
      }
    }
  }

  /** A MultiPolygon of several, or the one. */
  public static Geometry ofPolygons(List<Polygon> polys) {
    if (polys.size() == 1) {
      return polys.get(0);
    }
    return F.createMultiPolygon(polys.toArray(new Polygon[0]));
  }

  /** The coordinates of a ring as [N+1][2], closed (``np.asarray(ring.coords)``). */
  public static double[][] coords(LineString ring) {
    Coordinate[] cs = ring.getCoordinates();
    double[][] out = new double[cs.length][];
    for (int i = 0; i < cs.length; i++) {
      out[i] = new double[] {cs[i].x, cs[i].y};
    }
    return out;
  }

  /** The centroid as {x, y}. */
  public static double[] centroid(Geometry g) {
    Point c = g.getCentroid();
    return new double[] {c.getX(), c.getY()};
  }
}
