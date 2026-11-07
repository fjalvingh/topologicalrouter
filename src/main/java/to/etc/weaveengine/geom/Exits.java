package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * Where a trace may leave a pad (geom/exits.py, design section 13.1, step 4).
 *
 * <p>A trace ends on its pad's keep-off ring and a straight stub joins that point to the pad
 * centre. The ring only guarantees that the point itself is clear of foreign copper. Where the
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
   * For the pad edges that are restricted, the legal part as {from, to} in mm along the edge from
   * its u end; and the pad edges from which no stub is legal. Edges not mentioned are legal along
   * their whole length.
   */
  public record Windows(Map<Integer, double[]> windows, List<Integer> dead) {}

  private record Copper(Geometry shape, int net, int padId, double more) {}

  public static Windows exitWindows(Board board, int layer, PlanarMap pmap) {
    Rules rules = board.rules;
    Map<Integer, Pad> pads = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      pads.put(p.padId, p);
    }
    List<Copper> copper = new ArrayList<>();
    for (Pad p : pads.values()) {
      copper.add(new Copper(p.shape, p.netId, p.padId, rules.apart(p.clearance) - rules.clearance));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(new Copper(o.shape, o.netId, -1, rules.apart(o.clearance) - rules.clearance));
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
    double maxMore = Double.NEGATIVE_INFINITY;
    for (Copper c : copper) {
      shapes.add(c.shape());
      maxMore = Math.max(maxMore, c.more());
    }
    Spatial.Tree tree = new Spatial.Tree(shapes);
    double[] fractions = new double[SAMPLES];
    for (int i = 0; i < SAMPLES; i++) {
      fractions[i] = i * (1.0 / (SAMPLES - 1)); // np.linspace(0, 1, SAMPLES)
    }
    double[] need = new double[edges.size()];
    double maxNeed = Double.NEGATIVE_INFINITY;
    for (int n = 0; n < edges.size(); n++) {
      Pad pad = pads.get(pmap.edgeOwner[edges.get(n)]);
      need[n] = rules.clearance + rules.width(pad.netId) / 2.0;
      maxNeed = Math.max(maxNeed, need[n]);
    }
    double reachAll = maxNeed + maxMore;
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
      double[] c = pad.centre();
      for (int s = 0; s < SAMPLES; s++) {
        double f = fractions[s];
        LineString line = Geo.line(c, new double[] {ux + f * (vx - ux), uy + f * (vy - uy)});
        int i = n * SAMPLES + s;
        for (int ci : tree.dwithin(line, reachAll)) {
          Copper cu = copper.get(ci);
          if (cu.padId() == pad.padId || (cu.net() >= 0 && cu.net() == pad.netId)) {
            continue;
          }
          if (line.distance(cu.shape()) < need[n] + cu.more() - SLACK) {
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
