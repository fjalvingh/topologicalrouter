package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Location;
import org.tinfour.common.IConstraint;
import org.tinfour.common.LinearConstraint;
import org.tinfour.common.SimpleTriangle;
import org.tinfour.common.Vertex;
import org.tinfour.common.VertexMergerGroup;
import org.tinfour.standard.IncrementalTin;

/**
 * Constrained Delaunay triangulation of free space (geom/triangulate.py, design section 6.1).
 *
 * <p>The Python uses Shewchuk's Triangle; this uses Tinfour. See PORTING.md for how the two
 * differ (ties between the diagonals of cocircular points).
 */
public final class Triangulate {
  private Triangulate() {}

  /**
   * The result.
   *
   * @param verts [V][2]
   * @param tris [T][3], counter-clockwise
   * @param vObs obstacle id per vertex
   * @param segs (u, v) with u &lt; v, as {@link #key} -> owner pad, or {@link Inflate#WALL}
   * @param vNbr vertex -> {previous, next} vertex along its obstacle boundary
   */
  public record Result(
      double[][] verts, int[][] tris, int[] vObs, Map<Long, Integer> segs, Map<Integer, int[]> vNbr) {}

  /** The key of the undirected edge (a, b). */
  public static long key(int a, int b) {
    return ((long) Math.min(a, b) << 32) | Math.max(a, b);
  }

  public static int keyU(long key) {
    return (int) (key >>> 32);
  }

  public static int keyV(long key) {
    return (int) key;
  }

  /** The planar straight line graph: vertices, segments and what they belong to. */
  public record Pslg(
      double[][] verts,
      int[] vObs,
      Map<Long, Integer> segs,
      Map<Integer, int[]> vNbr,
      List<int[]> ringIds) {}

  /** Vertices, constrained segments, per-vertex obstacle id, per-segment owner. */
  public static Pslg collectPslg(FreeSpace fs) {
    Map<Coordinate, Integer> index = new java.util.HashMap<>();
    List<double[]> verts = new ArrayList<>();
    List<Integer> vObs = new ArrayList<>();
    Map<Long, Integer> segs = new LinkedHashMap<>();
    Map<Integer, int[]> vNbr = new LinkedHashMap<>();
    List<int[]> ringIds = new ArrayList<>();
    for (int r = 0; r < fs.rings().size(); r++) {
      double[][] ring = fs.rings().get(r);
      int obs = fs.ringObs().get(r);
      int[] owners = fs.ringOwner().get(r);
      int n = ring.length - 1;
      int[] ids = new int[n];
      for (int i = 0; i < n; i++) {
        Coordinate key = new Coordinate(ring[i][0], ring[i][1]);
        Integer id = index.get(key);
        if (id == null) {
          id = verts.size();
          index.put(key, id);
          verts.add(new double[] {ring[i][0], ring[i][1]});
          vObs.add(obs);
        }
        ids[i] = id;
      }
      for (int i = 0; i < n; i++) {
        int a = ids[i];
        int b = ids[(i + 1) % n];
        vNbr.putIfAbsent(a, new int[] {ids[Math.floorMod(i - 1, n)], b});
        if (a != b) {
          segs.put(key(a, b), owners[i]);
        }
      }
      ringIds.add(ids);
    }
    return new Pslg(
        verts.toArray(new double[0][]),
        vObs.stream().mapToInt(Integer::intValue).toArray(),
        segs,
        vNbr,
        ringIds);
  }

  /** Drop triangles in holes / outside the outline, and make the rest CCW. */
  static int[][] keepInside(FreeSpace fs, double[][] verts, List<int[]> tris) {
    IndexedPointInAreaLocator inside = new IndexedPointInAreaLocator(fs.free());
    List<int[]> out = new ArrayList<>();
    for (int[] t : tris) {
      double[] p0 = verts[t[0]];
      double[] p1 = verts[t[1]];
      double[] p2 = verts[t[2]];
      double cx = (p0[0] + p1[0] + p2[0]) / 3.0;
      double cy = (p0[1] + p1[1] + p2[1]) / 3.0;
      if (inside.locate(new Coordinate(cx, cy)) != Location.INTERIOR) {
        continue;
      }
      double area2 = (p1[0] - p0[0]) * (p2[1] - p0[1]) - (p1[1] - p0[1]) * (p2[0] - p0[0]);
      if (Math.abs(area2) <= 1e-12) {
        continue;
      }
      out.add(area2 < 0 ? new int[] {t[0], t[2], t[1]} : t.clone());
    }
    return out.toArray(new int[0][]);
  }

  /** Returns the triangulation of the free space (see {@link Result}). */
  public static Result triangulate(FreeSpace fs) {
    Pslg pslg = collectPslg(fs);
    List<int[]> raw = cdt(pslg);
    int[][] tris = keepInside(fs, pslg.verts(), raw);
    return new Result(pslg.verts(), tris, pslg.vObs(), pslg.segs(), pslg.vNbr());
  }

  /**
   * The constrained Delaunay triangulation of the PSLG, with no added vertices (Triangle's switch
   * {@code p}). Each ring is one constraint (Tinfour allows 8190), broken where it would repeat a
   * vertex or a segment already given.
   */
  static List<int[]> cdt(Pslg pslg) {
    try {
      return cdt(pslg, 0.0);
    } catch (StackOverflowError e) {
      // Tinfour restores the Delaunay property inside the cavity of a constraint by flipping an
      // edge wherever its in-circle test is positive, and on four points that lie exactly on one
      // circle (a round pad's 16-gon has such fours: its mirrored corners) rounding decides that
      // test, both ways, for ever. It comes to that only where a ring's side is no Delaunay edge:
      // another shape's corner a few micrometres outside it (ulx3s with the corner cut,
      // 2026-12-02: 7 um). Then the same triangulation of the vertices moved by a ten-millionth
      // of a millimetre, each by its index, which no four of them survive on one circle.
      return cdt(pslg, JITTER);
    }
  }

  /** What {@link #cdt(Pslg)} moves the vertices by, at most, where the exact ones do not end. */
  static final double JITTER = 1e-7;

  /** {@link #cdt(Pslg)} of the vertices moved by up to {@code jitter}, each by its index. */
  static List<int[]> cdt(Pslg pslg, double jitter) {
    double[][] v = pslg.verts();
    List<Vertex> verts = new ArrayList<>(v.length);
    for (int i = 0; i < v.length; i++) {
      double jx = 0.0;
      double jy = 0.0;
      if (jitter != 0.0) {
        int h = i * 0x9E3779B9;
        jx = (((h >>> 4) & 0xFFF) / 4095.0 - 0.5) * 2.0 * jitter;
        jy = (((h >>> 18) & 0xFFF) / 4095.0 - 0.5) * 2.0 * jitter;
      }
      verts.add(new Vertex(v[i][0] + jx, v[i][1] + jy, 0.0, i));
    }
    IncrementalTin tin = new IncrementalTin(1e-3);
    tin.add(verts, null);
    List<IConstraint> constraints = new ArrayList<>();
    Set<Long> given = new HashSet<>();
    for (int[] ids : pslg.ringIds()) {
      int n = ids.length;
      List<Vertex> chain = new ArrayList<>();
      Set<Integer> inChain = new HashSet<>();
      for (int i = 0; i < n; i++) {
        int a = ids[i];
        int b = ids[(i + 1) % n];
        if (a == b) {
          continue;
        }
        long k = key(a, b);
        if (!given.add(k)) {
          flush(chain, constraints);
          inChain.clear();
          continue;
        }
        if (chain.isEmpty()) {
          chain.add(verts.get(a));
          inChain.add(a);
        } else if (chain.get(chain.size() - 1).getIndex() != a) {
          flush(chain, constraints);
          inChain.clear();
          chain.add(verts.get(a));
          inChain.add(a);
        }
        if (inChain.contains(b)) {
          flush(chain, constraints);
          inChain.clear();
          chain.add(verts.get(a));
          inChain.add(a);
        }
        chain.add(verts.get(b));
        inChain.add(b);
      }
      flush(chain, constraints);
    }
    if (constraints.size() > 8190) {
      throw new IllegalStateException(
          "the board has more obstacle boundaries than the triangulation can take ("
              + constraints.size()
              + ", at most 8190)");
    }
    tin.addConstraints(constraints, false);
    if (tin.getSyntheticVertexCount() != 0) {
      throw new IllegalStateException(
          "triangulation added vertices: constrained segments intersect");
    }
    List<int[]> tris = new ArrayList<>();
    for (SimpleTriangle t : tin.triangles()) {
      if (t.isGhost()) {
        continue;
      }
      Vertex a = t.getVertexA();
      Vertex b = t.getVertexB();
      Vertex c = t.getVertexC();
      if (a instanceof VertexMergerGroup || b instanceof VertexMergerGroup || c instanceof VertexMergerGroup) {
        throw new IllegalStateException("triangulation merged vertices that are apart");
      }
      tris.add(canonical(a.getIndex(), b.getIndex(), c.getIndex()));
    }
    // An order of their own, not Tinfour's: by their vertices.
    tris.sort(Comparator.<int[]>comparingInt(t -> t[0]).thenComparingInt(t -> t[1]).thenComparingInt(t -> t[2]));
    return tris;
  }

  private static int[] canonical(int a, int b, int c) {
    // Rotate (keeping the winding) so that the smallest vertex comes first.
    if (a <= b && a <= c) {
      return new int[] {a, b, c};
    }
    if (b <= a && b <= c) {
      return new int[] {b, c, a};
    }
    return new int[] {c, a, b};
  }

  private static void flush(List<Vertex> chain, List<IConstraint> out) {
    if (chain.size() >= 2) {
      out.add(new LinearConstraint(new ArrayList<>(chain)));
    }
    chain.clear();
  }

  /**
   * A triangulation made elsewhere: raw triangles over this free space's PSLG, those inside the free
   * space kept, as {@link #triangulate} keeps Tinfour's.
   */
  public static Result fromTriangles(FreeSpace fs, int[][] rawTris) {
    Pslg pslg = collectPslg(fs);
    int[][] tris = keepInside(fs, pslg.verts(), Arrays.asList(rawTris));
    return new Result(pslg.verts(), tris, pslg.vObs(), pslg.segs(), pslg.vNbr());
  }

  /** Triangulation checks from design 17.1. Returns a list of problems (empty = OK). */
  public static List<String> checkTriangulation(FreeSpace fs, double[][] verts, int[][] tris, Map<Long, Integer> segs) {
    List<String> problems = new ArrayList<>();
    Set<Long> edges = new HashSet<>();
    for (int[] t : tris) {
      edges.add(key(t[0], t[1]));
      edges.add(key(t[1], t[2]));
      edges.add(key(t[0], t[2]));
    }
    long missing = segs.keySet().stream().filter(s -> !edges.contains(s)).count();
    if (missing > 0) {
      problems.add(missing + " boundary segments are not triangulation edges");
    }
    double sum = 0.0;
    boolean bad = false;
    for (int[] t : tris) {
      double[] p0 = verts[t[0]];
      double[] p1 = verts[t[1]];
      double[] p2 = verts[t[2]];
      double area = 0.5 * ((p1[0] - p0[0]) * (p2[1] - p0[1]) - (p1[1] - p0[1]) * (p2[0] - p0[0]));
      if (area <= 0) {
        bad = true;
      }
      sum += area;
    }
    if (bad) {
      problems.add("degenerate or clockwise triangle");
    }
    double freeArea = fs.free().getArea();
    if (Math.abs(sum - freeArea) > 1e-6 * Math.max(1.0, freeArea)) {
      problems.add(String.format("triangle area %.6f != free area %.6f", sum, freeArea));
    }
    return problems;
  }
}
