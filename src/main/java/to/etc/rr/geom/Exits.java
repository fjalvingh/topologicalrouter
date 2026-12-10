package to.etc.rr.geom;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.realize.Drc;
import to.etc.rr.topo.PlanarMap;

/**
 * Where a trace may leave a pad.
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
   * outside it (a piece that is not convex), the point JTS finds inside it ({@code
   * getInteriorPoint}). That is the middle of the part of the pad left
   * free, as far from the keepout as the pad allows, and it does not depend on which way the pad is
   * entered. A pad with no such copper at all keeps its centre: no stub from it is legal, so it
   * stays unreachable, as before.
   */
  public static Map<Integer, double[]> anchors(Board board, int layer) {
    Map<Integer, double[]> out = keepoutAnchors(board, layer);
    if (EDGE_ANCHOR) {
      edgeAnchors(board, layer, out);
    }
    return out;
  }

  /**
   * A pad that lies across the board's edge (an edge connector's contact, half off the board) has
   * its trace end in the middle of its copper on the board, as one in a keepout does: its centre is
   * off the board, and every stub from there crosses the edge ({@code -Dwe.edgeAnchor=false}: the
   * centre, and such a pad unreachable, as before). A pad given an anchor for a keepout keeps it.
   */
  static final boolean EDGE_ANCHOR = !"false".equals(System.getProperty("we.edgeAnchor"));

  private static void edgeAnchors(Board board, int layer, Map<Integer, double[]> out) {
    Rules rules = board.rules;
    double edge = rules.edgeClearanceOrDefault();
    for (Pad pad : board.padsOn(layer)) {
      if (out.containsKey(pad.padId) || board.outline.contains(pad.shape)) {
        continue;
      }
      double[] c = pad.centre();
      long here = rules.maskAt(c[0], c[1], layer);
      double half = rules.widthIn(pad.netId, layer, here) / 2.0;
      Geometry inside = Geo.buffer(board.outline, -(edge + half));
      if (inside.contains(Geo.point(c[0], c[1])) || !inside.intersects(pad.shape)) {
        continue;
      }
      Geometry free = Geo.intersection(Inflate.inflate(pad.shape, -half), inside);
      if (free.isEmpty()) {
        free = Geo.intersection(pad.shape, inside);
      }
      Polygon piece = null;
      for (Polygon g : Geo.polygons(free)) {
        if (g.getArea() > 0.0 && (piece == null || g.getArea() > piece.getArea())) {
          piece = g;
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
  }

  private static Map<Integer, double[]> keepoutAnchors(Board board, int layer) {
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
    double far = Math.max(apart, rules.widestAny()) + widest / 2.0;
    Spatial.Tree tree = new Spatial.Tree(shapes);
    for (Pad pad : board.padsOn(layer)) {
      int[] near = tree.dwithin(pad.shape, far); // (in index order)
      if (near.length == 0) {
        continue;
      }
      double[] c = pad.centre();
      long here = rules.maskAt(c[0], c[1], layer);
      double half = rules.widthIn(pad.netId, layer, here) / 2.0;
      Locals.Side stub = Rules.track(pad.netId, layer, here);
      double[] need = new double[near.length];
      Point centre = Geo.point(c[0], c[1]);
      boolean inside = false;
      for (int k = 0; k < near.length; k++) {
        Obstacle o = keepouts.get(near[k]);
        need[k] = Drc.need(rules, stub, Rules.side(-1, Locals.OTHER, layer, rules.maskOf(o.shape, layer)), o.clearance) + half;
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

  private record Copper(Geometry shape, int net, int padId, double asks, double own, Locals.Side side) {}

  /** On ({@code -Dwe.bridge=false} off): a pad no trace can leave joined by a straight trace to one of its net beside it. */
  public static final boolean BRIDGE = !"false".equals(System.getProperty("we.bridge"));

  /** mm: the farthest apart (centre to centre) two pads are bridged. */
  static final double BRIDGE_REACH = 3.0;

  /** A straight trace of {@code net} on {@code layer} from pad {@code from} (no trace leaves it) to pad {@code to}. */
  public record Bridge(int from, int to, int net, int layer, List<double[]> line, double width) {}

  /**
   * For each pad of {@code buried} (no trace can leave it: the copper of other nets stands nearer
   * than a trace and its clearances), the nearest pad of its net within {@link #BRIDGE_REACH} that
   * is not buried, on a layer that carries traces, where a straight trace between their anchors
   * (centres) at the net's width keeps every clearance, the board edge's too, and the margin. (Two
   * pads of a net so near that their grown shapes meet: the map shows no edge between them, so the
   * buried one has none left, though a short trace joins them; 0086's C2-1 and R1-1.)
   */
  public static List<Bridge> bridges(Board board, java.util.Collection<Integer> buried) {
    Rules rules = board.rules;
    List<Bridge> out = new ArrayList<>();
    java.util.Set<Integer> shut = new java.util.HashSet<>(buried);
    Geometry edge = board.outline.getBoundary();
    for (int layer = 0; layer < board.layers.size(); layer++) {
      if (!board.traces(layer)) {
        continue;
      }
      List<Pad> on = board.padsOn(layer);
      List<Copper> copper = new ArrayList<>();
      for (Pad p : on) {
        copper.add(
            new Copper(p.shape, p.netId, p.padId, rules.apart(p.netId, p.clearance), p.clearance,
                Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, layer, rules.maskOf(p.shape, layer))));
      }
      for (Obstacle o : board.obstaclesOn(layer)) {
        copper.add(
            new Copper(o.shape, o.netId, -1, rules.apart(o.netId, o.clearance), o.clearance,
                Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer))));
      }
      for (Pad p : on) {
        if (!shut.contains(p.padId) || p.netId < 0) {
          continue;
        }
        double[] a = p.centre();
        List<Pad> near = new ArrayList<>();
        for (Pad q : on) {
          if (q.padId != p.padId && q.netId == p.netId && !shut.contains(q.padId) && q.terminal()
              && Math.hypot(q.centre()[0] - a[0], q.centre()[1] - a[1]) <= BRIDGE_REACH) {
            near.add(q);
          }
        }
        near.sort(java.util.Comparator.comparingDouble((Pad q) -> Math.hypot(q.centre()[0] - a[0], q.centre()[1] - a[1]))
            .thenComparingInt(q -> q.padId));
        long here = rules.maskAt(a[0], a[1], layer);
        double half = rules.widthIn(p.netId, layer, here) / 2.0;
        Locals.Side stub = Rules.track(p.netId, layer, here);
        for (Pad q : near) {
          LineString line = Geo.line(a, q.centre());
          boolean ok = line.distance(edge) >= rules.edgeClearanceOrDefault() + half + rules.margin;
          for (Copper cu : copper) {
            if (!ok) {
              break;
            }
            if (cu.net() >= 0 && cu.net() == p.netId) {
              continue;
            }
            ok = line.distance(cu.shape()) >= Drc.need(rules, stub, cu.side(), cu.own()) + half + rules.margin;
          }
          if (ok) {
            out.add(new Bridge(p.padId, q.padId, p.netId, layer, List.of(a, q.centre()), 2.0 * half));
            shut.remove(p.padId); // (once)
            break;
          }
        }
      }
    }
    return out;
  }

  /**
   * On ({@code -Dwe.bridge.merged=false} off): two pads of one net whose grown shapes meet in the map
   * are joined by a straight trace as well, though a trace can leave both ({@link #bridgesMerged}).
   */
  public static final boolean BRIDGE_MERGED = !"false".equals(System.getProperty("we.bridge.merged"));

  /**
   * The straight traces between pads of one net on {@code layer} whose grown shapes meet in the map
   * ({@code pmap}), where the trace between their anchors at the net's width keeps every clearance,
   * the board edge's too, and the margin; the nearest pairs first, and no pair that the others (or
   * {@code already}) join anyway. The map shows no way between two such pads: their connection is
   * routed as a loop out of one, through the room beside them and back into the other. Only where
   * the trace, grown as the pads are, lies within what the two pads shut already. Alone, the
   * drawing pulls that loop tight into this straight trace; with a trace of another net beside it
   * it cannot, and the loop is drawn where there is no room for it (PCBWorld 0034: the hops between
   * the pads of a 5050 LED, 1.1 mm apart, drawn 3 to 4 mm long and 0.1 mm and more into the trace
   * beside them).
   */
  public static List<Bridge> bridgesMerged(Board board, int layer, PlanarMap pmap, List<Bridge> already) {
    Rules rules = board.rules;
    List<Pad> on = board.padsOn(layer);
    Map<Integer, Integer> group = new LinkedHashMap<>(); // union-find over pad ids
    for (Pad p : on) {
      group.put(p.padId, p.padId);
    }
    java.util.function.IntUnaryOperator find =
        id -> {
          int r = id;
          while (group.get(r) != r) {
            r = group.get(r);
          }
          return r;
        };
    for (Bridge b : already) {
      if (b.layer() == layer && group.containsKey(b.from()) && group.containsKey(b.to())) {
        group.put(find.applyAsInt(b.from()), find.applyAsInt(b.to()));
      }
    }
    Map<Integer, Geometry> grown = pmap.freeSpace.inflatedPads();
    List<Pad[]> pairs = new ArrayList<>();
    for (int i = 0; i < on.size(); i++) {
      Pad p = on.get(i);
      Geometry gp = grown.get(p.padId);
      if (p.netId < 0 || p.isVia || !p.terminal() || gp == null) {
        continue;
      }
      for (int k = i + 1; k < on.size(); k++) {
        Pad q = on.get(k);
        Geometry gq = grown.get(q.padId);
        if (q.netId != p.netId || q.isVia || !q.terminal() || gq == null) {
          continue;
        }
        double far = Math.hypot(q.centre()[0] - p.centre()[0], q.centre()[1] - p.centre()[1]);
        if (far <= BRIDGE_REACH && far > 1e-9 && !p.shape.intersects(q.shape) && gp.intersects(gq)) {
          pairs.add(new Pad[] {p, q});
        }
      }
    }
    pairs.sort(
        java.util.Comparator.comparingDouble(
                (Pad[] x) -> Math.hypot(x[1].centre()[0] - x[0].centre()[0], x[1].centre()[1] - x[0].centre()[1]))
            .thenComparingInt(x -> x[0].padId)
            .thenComparingInt(x -> x[1].padId));
    List<Bridge> out = new ArrayList<>();
    if (pairs.isEmpty()) {
      return out;
    }
    Geometry edge = board.outline.getBoundary();
    List<Copper> copper = new ArrayList<>();
    for (Pad p : on) {
      copper.add(
          new Copper(p.shape, p.netId, p.padId, rules.apart(p.netId, p.clearance), p.clearance,
              Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, layer, rules.maskOf(p.shape, layer))));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(
          new Copper(o.shape, o.netId, -1, rules.apart(o.netId, o.clearance), o.clearance,
              Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer))));
    }
    for (Pad[] pair : pairs) {
      Pad p = pair[0];
      Pad q = pair[1];
      int rp = find.applyAsInt(p.padId);
      int rq = find.applyAsInt(q.padId);
      if (rp == rq) {
        continue;
      }
      double[] a = p.centre();
      long here = rules.maskAt(a[0], a[1], layer);
      double half = rules.widthIn(p.netId, layer, here) / 2.0;
      Locals.Side stub = Rules.track(p.netId, layer, here);
      LineString line = Geo.line(a, q.centre());
      boolean ok = line.distance(edge) >= rules.edgeClearanceOrDefault() + half + rules.margin;
      for (Copper cu : copper) {
        if (!ok) {
          break;
        }
        if (cu.net() >= 0 && cu.net() == p.netId) {
          continue;
        }
        ok = line.distance(cu.shape()) >= Drc.need(rules, stub, cu.side(), cu.own()) + half + rules.margin;
      }
      if (ok) {
        // (only where the trace takes no room from anything: grown as the pads are, it lies within
        // what the two pads shut already. A bridge is rigid: across room that a routed hop could
        // bend out of, it costs more than it gains (PCBWorld 0054).)
        Geometry gp = grown.get(p.padId);
        Geometry gq = grown.get(q.padId);
        double by = Math.min(gp.getBoundary().distance(p.shape), gq.getBoundary().distance(q.shape));
        Geometry need = Geo.buffer(Geo.stroke(List.of(a, q.centre()), half), by);
        ok = need.difference(gp.union(gq)).getArea() <= 1e-6;
      }
      if (ok) {
        out.add(new Bridge(p.padId, q.padId, p.netId, layer, List.of(a, q.centre()), 2.0 * half));
        group.put(rp, rq);
      }
    }
    return out;
  }

  /** T18 experiment ({@code -Dwe.exitEdge}): the exit windows keep the board edge too. */
  static final boolean EXIT_EDGE = Boolean.getBoolean("we.exitEdge");

  public static Windows exitWindows(Board board, int layer, PlanarMap pmap) {
    Rules rules = board.rules;
    Map<Integer, Pad> pads = new LinkedHashMap<>();
    for (Pad p : board.padsOn(layer)) {
      pads.put(p.padId, p);
    }
    List<Copper> copper = new ArrayList<>();
    for (Pad p : pads.values()) {
      copper.add(
          new Copper(p.shape, p.netId, p.padId, rules.apart(p.netId, p.clearance), p.clearance,
              Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, layer, rules.maskOf(p.shape, layer))));
    }
    for (Obstacle o : board.obstaclesOn(layer)) {
      copper.add(
          new Copper(o.shape, o.netId, -1, rules.apart(o.netId, o.clearance), o.clearance,
              Rules.side(o.netId, Locals.OTHER, layer, rules.maskOf(o.shape, layer))));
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
      fractions[i] = i * (1.0 / (SAMPLES - 1)); // evenly from 0 to 1
    }
    // (a stub keeps the larger of its net's clearance and what the copper asks, plus half its width)
    // (where local rules hold, with the width and clearances of the place the pad's end is in)
    double[] half = new double[edges.size()];
    Locals.Side[] stub = new Locals.Side[edges.size()];
    double maxHalf = Double.NEGATIVE_INFINITY;
    for (int n = 0; n < edges.size(); n++) {
      Pad pad = pads.get(pmap.edgeOwner[edges.get(n)]);
      double[] c =
          pmap.padAnchor.containsKey(pad.padId) ? pmap.padAnchor.get(pad.padId) : pad.centre();
      long here = rules.maskAt(c[0], c[1], layer);
      half[n] = rules.widthIn(pad.netId, layer, here) / 2.0;
      stub[n] = Rules.track(pad.netId, layer, here);
      maxHalf = Math.max(maxHalf, half[n]);
    }
    double reachAll = Math.max(maxAsks, rules.widestAny()) + maxHalf;
    Geometry edge = board.outline.getBoundary(); // (the edge and its cutouts)
    boolean[] legal = new boolean[edges.size() * SAMPLES];
    java.util.Arrays.fill(legal, true);
    Map<Integer, Map<String, Integer>> shutBy = new LinkedHashMap<>(); // (-Dwe.pairs.debug: what shuts the ways out of a pair's end)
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
          if (line.distance(cu.shape()) < Drc.need(rules, stub[n], cu.side(), cu.own()) + half[n] - SLACK) {
            legal[i] = false;
            if (pad.facing != null && Boolean.getBoolean("we.pairs.debug")) {
              Pad by = cu.padId() >= 0 ? pads.get(cu.padId()) : null;
              shutBy.computeIfAbsent(pad.padId, k -> new java.util.TreeMap<>())
                  .merge((by == null ? "copper" : "pad '" + by.name + "'") + " of net " + cu.net() + " at " + cu.shape().getEnvelopeInternal() + " asking "
                      + Drc.need(rules, stub[n], cu.side(), cu.own()) + " + " + half[n], 1, Integer::sum);
            }
            break;
          }
        }
        // T18 ({@code -Dwe.exitEdge}): the board's edge and its cutouts too, at the stub's own width (a
        // wide trace leaving its pad on the side facing the edge comes nearer than the edge clearance).
        if (EXIT_EDGE && legal[i] && line.distance(edge) < rules.edgeClearanceOrDefault() + half[n] - SLACK) {
          legal[i] = false;
        }
      }
    }
    for (var sb : shutBy.entrySet()) {
      System.out.println("pair end " + pads.get(sb.getKey()).name + " net " + pads.get(sb.getKey()).netId + " on layer " + layer + ": ways out shut by " + sb.getValue());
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
