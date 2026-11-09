package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * Where a trace may leave a pad (geom/exits.py, design section 13.1, step 4).
 *
 * <p>A trace ends on its pad's keep-off ring and a straight stub joins that point to the pad
 * centre (to the pad's anchor on the layer, where the centre lies in a keepout: {@link #anchors}).
 * The ring only guarantees that the point itself is clear of foreign copper. Where the
 * rings of neighbouring pads have merged (fine-pitch parts), a stub from the part of the ring over
 * the gap cuts across towards the neighbour and comes too close to it. So every pad edge gets a
 * window: the part of it from which the stub keeps its clearance. An edge with no such part is not
 * a way out of the pad.
 */
public final class Exits {
  /** Points tried along each pad edge. */
  public static final int SAMPLES = 17;

  /** mm: a point on the ring is at the required distance to within rounding. */
  public static final double SLACK = 1e-4;

  private Exits() {}

  /**
   * The keepouts of a layer: obstacles of no net that are not copper (a trace may not enter them;
   * copper of no net, text or a logo, is only kept at the clearance, as a pad is).
   */
  public static List<Obstacle> keepoutsOn(Board board, int layer) {
    List<Obstacle> out = new ArrayList<>();
    for (Obstacle o : board.obstaclesOn(layer)) {
      if (o.netId < 0 && !o.copper) {
        out.add(o);
      }
    }
    return out;
  }

  /**
   * Where traces end on the pads of a layer whose centre is no place for a trace to end: pad id ->
   * point. A pad not listed is joined at its centre.
   *
   * <p>A KiCad rule area that forbids tracks may allow pads (the gold fingers of an edge
   * connector, most of whose length lies in such an area). A trace is joined to a pad wherever it
   * touches the pad's copper, but the stub from the ring to the centre would cross the area, so
   * every edge of the pad was dead and the pad could not be reached at all. Where the centre lies
   * in a keepout as the router inflates it for a trace of the pad's net (closer to it than the
   * clearance the keepout asks, plus half the trace), the trace ends instead at the anchor: a point
   * of the pad's copper that is clear of every keepout by that much. Of the copper that is (the pad
   * drawn in by half the trace, so that the trace's round end stays on the pad; the whole pad if
   * that leaves nothing), the largest piece is taken, and in it its centroid, or where that falls
   * outside it (a piece that is not convex), the point GEOS and JTS find inside it ({@code
   * point_on_surface}, {@code getInteriorPoint}). That is the middle of the part of the pad left
   * free, as far from the keepout as the pad allows, and it does not depend on which way the pad is
   * entered. A pad with no such copper at all keeps its centre: no stub from it is legal, so it
   * stays unreachable, as before.
   */
  public static Map<Integer, double[]> anchors(Board board, int layer) {
    Map<Integer, double[]> out = new LinkedHashMap<>();
    List<Obstacle> keepouts = keepoutsOn(board, layer);
    if (keepouts.isEmpty()) {
      return out;
    }
    Rules rules = board.rules;
    List<Geometry> shapes = new ArrayList<>();
    double apart = Double.NEGATIVE_INFINITY;
    for (Obstacle o : keepouts) {
      shapes.add(o.shape);
      apart = Math.max(apart, rules.apart(-1, o.clearance));
    }
    double widest = rules.traceWidth;
    for (double v : rules.netWidth.values()) {
      widest = Math.max(widest, v);
    }
    double far = Math.max(apart, rules.widestClearance()) + widest / 2.0;
    Spatial.Tree tree = new Spatial.Tree(shapes);
    for (Pad pad : board.padsOn(layer)) {
      int[] near = tree.dwithin(pad.shape, far); // (in index order)
      if (near.length == 0) {
        continue;
      }
      double half = rules.width(pad.netId) / 2.0;
      double[] need = new double[near.length];
      double[] c = pad.centre();
      Point centre = Geo.point(c[0], c[1]);
      boolean inside = false;
      for (int k = 0; k < near.length; k++) {
        need[k] = rules.against(pad.netId, rules.apart(-1, keepouts.get(near[k]).clearance)) + half;
        inside |= centre.distance(keepouts.get(near[k]).shape) < need[k] - SLACK;
      }
      if (!inside) {
        continue;
      }
      List<Geometry> grown = new ArrayList<>();
      for (int k = 0; k < near.length; k++) {
        grown.add(Inflate.inflate(keepouts.get(near[k]).shape, need[k]));
      }
      Geometry zone = Geo.union(grown);
      Geometry free = Geo.difference(Inflate.inflate(pad.shape, -half), zone);
      if (free.isEmpty()) {
        free = Geo.difference(pad.shape, zone);
      }
      Polygon piece = null;
      for (Polygon g : Geo.polygons(free)) {
        if (g.getArea() > 0.0 && (piece == null || g.getArea() > piece.getArea())) {
          piece = g; // (the first of equals)
        }
      }
      if (piece == null) {
        continue;
      }
      Point point = piece.getCentroid();
      if (!piece.contains(point)) {
        point = piece.getInteriorPoint();
      }
      out.put(pad.padId, new double[] {point.getX(), point.getY()});
    }
    return out;
  }

  /**
   * For the pad edges that are restricted, the legal part as {from, to} in mm along the edge from
   * its u end; and the pad edges from which no stub is legal. Edges not mentioned are legal along
   * their whole length. A stub runs from the pad's anchor on the layer ({@code pmap.padAnchor}), if
   * it has one, else from its centre.
   */
  public record Windows(Map<Integer, double[]> windows, List<Integer> dead) {}

  private record Copper(Geometry shape, int net, int padId, double asks) {}

  public static Windows exitWindows(Board board, int layer, PlanarMap pmap) {
    Rules rules = board.rules;
    Map<Integer, Pad> pads = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      pads.put(p.padId, p);
    }
    List<Copper> copper = new ArrayList<>();
    for (Pad p : pads.values()) {
      copper.add(new Copper(p.shape, p.netId, p.padId, rules.apart(p.netId, p.clearance)));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(new Copper(o.shape, o.netId, -1, rules.apart(o.netId, o.clearance)));
    }
    List<Integer> edges = new ArrayList<>();
    for (int e = 0; e < pmap.numEdges; e++) {
      if (pmap.edgeKind[e] == PlanarMap.TERMINAL && pads.containsKey(pmap.edgeOwner[e])) {
        edges.add(e);
      }
    }
    if (edges.isEmpty() || copper.isEmpty()) {
      return new Windows(new LinkedHashMap<>(), new ArrayList<>());
    }
    List<Geometry> shapes = new ArrayList<>();
    double maxAsks = Double.NEGATIVE_INFINITY;
    for (Copper c : copper) {
      shapes.add(c.shape());
      maxAsks = Math.max(maxAsks, c.asks());
    }
    Spatial.Tree tree = new Spatial.Tree(shapes);
    double[] fractions = new double[SAMPLES];
    for (int i = 0; i < SAMPLES; i++) {
      fractions[i] = i * (1.0 / (SAMPLES - 1)); // np.linspace(0, 1, SAMPLES)
    }
    // (a stub keeps the larger of its net's clearance and what the copper asks, plus half its width)
    double[] half = new double[edges.size()];
    double maxHalf = Double.NEGATIVE_INFINITY;
    for (int n = 0; n < edges.size(); n++) {
      Pad pad = pads.get(pmap.edgeOwner[edges.get(n)]);
      half[n] = rules.width(pad.netId) / 2.0;
      maxHalf = Math.max(maxHalf, half[n]);
    }
    double reachAll = Math.max(maxAsks, rules.widestClearance()) + maxHalf;
    boolean[] legal = new boolean[edges.size() * SAMPLES];
    java.util.Arrays.fill(legal, true);
    for (int n = 0; n < edges.size(); n++) {
      int e = edges.get(n);
      Pad pad = pads.get(pmap.edgeOwner[e]);
      int u = pmap.edgeU(e);
      int v = pmap.edgeVv(e);
      double ux = pmap.vx[u];
      double uy = pmap.vy[u];
      double vx = pmap.vx[v];
      double vy = pmap.vy[v];
      double[] c =
          pmap.padAnchor.containsKey(pad.padId) ? pmap.padAnchor.get(pad.padId) : pad.centre();
      for (int s = 0; s < SAMPLES; s++) {
        double f = fractions[s];
        LineString line = Geo.line(c, new double[] {ux + f * (vx - ux), uy + f * (vy - uy)});
        int i = n * SAMPLES + s;
        for (int ci : tree.dwithin(line, reachAll)) {
          Copper cu = copper.get(ci);
          if (cu.padId() == pad.padId || (cu.net() >= 0 && cu.net() == pad.netId)) {
            continue;
          }
          if (line.distance(cu.shape()) < rules.against(pad.netId, cu.asks()) + half[n] - SLACK) {
            legal[i] = false;
            break;
          }
        }
      }
    }
    Map<Integer, double[]> windows = new LinkedHashMap<>();
    List<Integer> dead = new ArrayList<>();
    for (int n = 0; n < edges.size(); n++) {
      int e = edges.get(n);
      boolean all = true;
      boolean any = false;
      for (int s = 0; s < SAMPLES; s++) {
        all &= legal[n * SAMPLES + s];
        any |= legal[n * SAMPLES + s];
      }
      if (all) {
        continue;
      }
      if (!any) {
        dead.add(e);
        continue;
      }
      // The longest run of legal points (one run, except in odd corners).
      int bestA = 0;
      int bestB = 0;
      int start = -1;
      for (int i = 0; i <= SAMPLES; i++) {
        boolean good = i < SAMPLES && legal[n * SAMPLES + i];
        if (good && start < 0) {
          start = i;
        } else if (!good && start >= 0) {
          if (i - start > bestB - bestA) {
            bestA = start;
            bestB = i;
          }
          start = -1;
        }
      }
      double length = pmap.edgeLen[e];
      windows.put(e, new double[] {fractions[bestA] * length, fractions[bestB - 1] * length});
    }
    return new Windows(windows, dead);
  }
}
