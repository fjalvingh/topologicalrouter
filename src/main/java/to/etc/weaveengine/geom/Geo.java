package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.List;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.CoordinateList;
import org.locationtech.jts.geom.CoordinateSequence;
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
import org.locationtech.jts.precision.GeometryPrecisionReducer;

/**
 * The shapely operations WeaveEngine uses, done with JTS the way shapely (GEOS) does them. See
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
   * Python's {@code math.hypot} / numpy's {@code np.hypot}. Java's {@code Math.hypot} is as exact as
   * they are (within an ulp), so results agree; a faster {@code sqrt(x*x + y*y)} would not, always.
   */
  public static double hypot(double x, double y) {
    return Math.hypot(x, y);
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
   * shapely ``segmentize(g, max_segment_length)``: GEOS's Densifier. Each segment longer than the
   * maximum is split into ceil(len / max) equal parts, and the points added are put on the
   * geometry's precision grid (GEOS does that; JTS's Densifier does not, so this is GEOS's loop).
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
            // No repair of the result (shapely does not repair it either).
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
