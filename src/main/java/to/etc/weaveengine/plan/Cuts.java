package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Inflate;
import to.etc.weaveengine.realize.Drc;

/**
 * T1 / T9 measurement ({@code -Dwe.t1.split}): for each violation of a drawing, whether the room is
 * there. A straight cut is laid through the place of the violation, from the copper on one side to
 * the copper on the other (both grown by what a centre line keeps from them, so the free space of
 * {@link Inflate}, with the routed vias in), at the direction of the violation and turned by up to
 * 45 degrees. Every trace that crosses a cut has to cross it a pitch from the next (two curves that
 * keep a distance d apart cross any segment at least d apart), so a cut that more traces cross than
 * its width holds by the count of 6.3 proves that this topology cannot be drawn: the room is not
 * there ({@code noroom}, the count was wrong). Where no cut is over-full, the room may be there and
 * the drawing failed to find it ({@code room}). {@code closed}: the place lies in no free space
 * within half a millimetre and not at copper of the trace's own net (the grown copper either side overlaps: no room at all; {@code exit}: at its own net's pad or via). Read only: it changes nothing.
 */
public final class Cuts {
  private Cuts() {}

  public static final boolean ON = Boolean.getBoolean("we.t1.split");

  /** How many violations are listed one by one in the stage log, at most. */
  public static final int LIST = Integer.getInteger("we.t1.splitList", 0);


  /** The summary (and up to {@link #LIST} lines) for {@code violations} of the drawing {@code lines}. */
  public static List<String> measure(Context ctx, Map<Integer, List<double[]>> lines, List<Drc.Violation> violations) {
    Board board = ctx.boardWithVias();
    Map<Integer, Integer> layerOf = new HashMap<>();
    for (Layer l : ctx.layers) {
      for (int w : l.state.wirePath.keySet()) {
        layerOf.put(w, l.index);
      }
    }
    Map<Integer, Geometry> free = new HashMap<>();
    Map<Integer, Map<Integer, LineString>> geoms = new HashMap<>();
    for (var e : lines.entrySet()) {
      Integer li = layerOf.get(e.getKey());
      if (li == null || e.getValue().size() < 2) {
        continue;
      }
      Coordinate[] cs = new Coordinate[e.getValue().size()];
      for (int i = 0; i < cs.length; i++) {
        cs[i] = new Coordinate(e.getValue().get(i)[0], e.getValue().get(i)[1]);
      }
      geoms.computeIfAbsent(li, k -> new HashMap<>()).put(e.getKey(), Geo.F.createLineString(cs));
    }
    Map<String, Integer> count = new TreeMap<>();
    List<String> out = new ArrayList<>();
    List<String> listed = new ArrayList<>();
    for (Drc.Violation v : violations) {
      Layer layer = null;
      for (Layer l : ctx.layers) {
        if (l.index == v.layer) {
          layer = l;
        }
      }
      if (layer == null || v.wires.length == 0) {
        count.merge("other", 1, Integer::sum);
        continue;
      }
      final int li = layer.index;
      Geometry fr = free.computeIfAbsent(li, k -> Inflate.preprocess(board, k).free());
      Map<Integer, LineString> onLayer = geoms.getOrDefault(li, Map.of());
      LineString a = onLayer.get(v.wires[0]);
      if (a == null) {
        count.merge("other", 1, Integer::sum);
        continue;
      }
      double[] pa = nearest(a, v.at);
      double[] m;
      double[] u;
      if (v.wires.length >= 2 && onLayer.get(v.wires[1]) != null) {
        double[] pb = nearest(onLayer.get(v.wires[1]), v.at);
        m = new double[] {(pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2};
        double dx = pb[0] - pa[0];
        double dy = pb[1] - pa[1];
        double d = Math.hypot(dx, dy);
        u = d > 1e-6 ? new double[] {dx / d, dy / d} : normal(a, pa);
      } else if (v.pad != null) {
        double[] pp = nearest(v.pad.shape, pa);
        m = pa;
        double dx = pp[0] - pa[0];
        double dy = pp[1] - pa[1];
        double d = Math.hypot(dx, dy);
        u = d > 1e-6 ? new double[] {dx / d, dy / d} : normal(a, pa);
      } else {
        count.merge("edge-or-fixed", 1, Integer::sum);
        continue;
      }
      String verdict = "room";
      double least = Double.POSITIVE_INFINITY;
      String worst = "";
      // At a pad or via of the trace's own net (its way out of the pad, or onto a via), the trace
      // is inside that copper's grown outline by right: no cut from free space measures it.
      Connection own = ctx.conns.get(v.wires[0]);
      if (own != null && !fr.covers(Geo.point(m[0], m[1]))) {
        double reachOwn = board.rules.inflation() + 0.02;
        boolean exit = false;
        for (var p : board.padsOn(li)) {
          if (p.netId == own.netId && p.shape.distance(Geo.point(m[0], m[1])) < reachOwn) {
            exit = true;
            break;
          }
        }
        if (exit) {
          String kind0 = v.wires.length >= 2 ? (v.kind.equals("crossing") ? "crossing" : "spacing") : "clearance";
          count.merge("exit", 1, Integer::sum);
          count.merge("exit-" + kind0, 1, Integer::sum);
          if (listed.size() < LIST) {
            listed.add(String.format(Locale.ROOT, "cut exit %s at %.3f,%.3f layer %d short %.3f wires %s",
                kind0, v.at[0], v.at[1], v.layer, v.required - v.distance, java.util.Arrays.toString(v.wires)));
          }
          continue;
        }
      }
      // The cuts: through the place at every 15 degrees from the violation's direction, and from
      // every corner of the map within 1.5 mm through the place (the cuts between two pieces of
      // copper that the cut condition is about).
      List<double[]> dirs = new ArrayList<>();
      for (int deg = 0; deg < 180; deg += 15) {
        double t = Math.toRadians(deg);
        dirs.add(new double[] {u[0] * Math.cos(t) - u[1] * Math.sin(t), u[0] * Math.sin(t) + u[1] * Math.cos(t), deg});
      }
      var pm = layer.pmap;
      for (int q = 0; q < pm.numVertices; q++) {
        double dx = m[0] - pm.vx[q];
        double dy = m[1] - pm.vy[q];
        double dd = Math.hypot(dx, dy);
        if (dd > 1e-4 && dd < 1.5) {
          dirs.add(new double[] {dx / dd, dy / dd, 1000 + q});
        }
      }
      for (double[] dir : dirs) {
        double turn = dir[2];
        double ux = dir[0];
        double uy = dir[1];
        double reach = 3.0;
        LineString line =
            Geo.F.createLineString(
                new Coordinate[] {
                  new Coordinate(m[0] - reach * ux, m[1] - reach * uy),
                  new Coordinate(m[0] + reach * ux, m[1] + reach * uy)
                });
        Geometry pieces;
        try {
          pieces =
              org.locationtech.jts.operation.overlayng.OverlayNGRobust.overlay(
                  fr, line, org.locationtech.jts.operation.overlayng.OverlayNG.INTERSECTION);
        } catch (RuntimeException ex) {
          continue; // (a cut the overlay cannot do: left out)
        }
        LineString piece = null;
        double near = Double.POSITIVE_INFINITY;
        for (int i = 0; i < pieces.getNumGeometries(); i++) {
          Geometry g = pieces.getGeometryN(i);
          if (!(g instanceof LineString ls) || ls.getLength() < 1e-9) {
            continue;
          }
          double d = ls.distance(Geo.point(m[0], m[1]));
          if (d < near) {
            near = d;
            piece = ls;
          }
        }
        if (piece == null || near > 0.5) {
          if (turn == 0) {
            verdict = "closed";
            StringBuilder what = new StringBuilder();
            var pt = Geo.point(m[0], m[1]);
            for (var p : board.padsOn(li)) {
              if (p.shape.distance(pt) < board.rules.inflation() + 0.05) {
                what.append(" pad ").append(p.name).append('/').append(p.netId).append(p.isVia ? "v" : "");
              }
            }
            for (var o : board.obstaclesOn(li)) {
              if (o.shape.distance(pt) < board.rules.inflation() + 0.05) {
                what.append(" obstacle/").append(o.netId);
              }
            }
            worst = String.format(Locale.ROOT, "pieces %d nearest %.3f m %.3f,%.3f own net %d near%s", pieces.getNumGeometries(), near, m[0], m[1], own == null ? -9 : own.netId, what);
            break;
          }
          continue;
        }
        Coordinate q1 = piece.getCoordinateN(0);
        Coordinate q2 = piece.getCoordinateN(piece.getNumPoints() - 1);
        double len = piece.getLength();
        PlaceCap pc = capacity(layer, q1, q2, len);
        Map<Integer, Double> byNet = new HashMap<>();
        for (var e : onLayer.entrySet()) {
          int w = e.getKey();
          boolean mine = w == v.wires[0] || (v.wires.length > 1 && w == v.wires[1]);
          if (mine || e.getValue().intersects(piece)) {
            Connection c = ctx.conns.get(w);
            if (c == null) {
              continue;
            }
            byNet.merge(c.netId, c.weight * pc.share(c.netId), Math::max);
          }
        }
        double load = 0;
        for (double x : byNet.values()) {
          load += x;
        }
        double slack = pc.cap - load;
        if (slack < least) {
          least = slack;
          worst = String.format(Locale.ROOT, "cut %.0f len %.3f cap %.2f load %.2f traces %d", turn, len, pc.cap, load, byNet.size());
        }
        if (slack < -1e-9) {
          verdict = "noroom";
        }
      }
      String kind = v.wires.length >= 2 ? (v.kind.equals("crossing") ? "crossing" : "spacing") : "clearance";
      if (DUMP != null && verdict.equals("room") && DUMPED.get() < DUMP_MOST) {
        dump(layer, fr, onLayer, v, kind, worst);
      }
      count.merge(verdict, 1, Integer::sum);
      count.merge(verdict + "-" + kind, 1, Integer::sum);
      if (listed.size() < LIST) {
        // what it is near: the pad of a clearance, and how far the trace's own end pads are
        StringBuilder near = new StringBuilder();
        if (v.pad != null) {
          near.append(" pad ").append(v.pad.name).append(v.pad.isVia ? " (via)" : "");
        }
        double ownEnd = Double.POSITIVE_INFINITY;
        var path = layer.state.wirePath.get(v.wires[0]);
        if (path != null) {
          for (int end : new int[] {pm.edgeOwner[path.get(0).edge()], pm.edgeOwner[path.get(path.size() - 1).edge()]}) {
            for (var p : board.padsOn(li)) {
              if (p.padId == end) {
                ownEnd = Math.min(ownEnd, p.shape.distance(Geo.point(m[0], m[1])));
              }
            }
          }
        }
        near.append(String.format(Locale.ROOT, " own end %.3f", ownEnd));
        listed.add(
            String.format(
                Locale.ROOT,
                "cut %s %s at %.3f,%.3f layer %d short %.3f wires %s: %s;%s",
                verdict, kind, v.at[0], v.at[1], v.layer, v.required - v.distance,
                java.util.Arrays.toString(v.wires), worst, near));
      }
    }
    out.add("split " + count);
    out.addAll(listed);
    return out;
  }

  /** {@code -Dwe.t1.drawDump=DIR}: pictures of the first violations with room, for reading. */
  static final String DUMP = System.getProperty("we.t1.drawDump");

  static final int DUMP_MOST = Integer.getInteger("we.t1.drawDumpMost", 16);

  static final java.util.concurrent.atomic.AtomicInteger DUMPED = new java.util.concurrent.atomic.AtomicInteger();

  private static void dump(Layer layer, Geometry free, Map<Integer, LineString> lines, Drc.Violation v, String kind, String worst) {
    int n = DUMPED.incrementAndGet();
    if (n > DUMP_MOST) {
      return;
    }
    double half = 0.9;
    double x0 = v.at[0] - half;
    double y0 = v.at[1] - half;
    double sc = 500.0;
    java.util.function.DoubleUnaryOperator fx = x -> (x - x0) * sc;
    java.util.function.DoubleUnaryOperator fy = y -> (y - y0) * sc;
    StringBuilder sb = new StringBuilder();
    double W = 2 * half * sc;
    sb.append(String.format(Locale.ROOT, "<svg xmlns='http://www.w3.org/2000/svg' width='%.0f' height='%.0f' viewBox='0 0 %.0f %.0f' font-family='sans-serif'>%n", W, W + 40, W, W + 40));
    sb.append(String.format(Locale.ROOT, "<rect width='%.0f' height='%.0f' fill='#d9d9d9'/>%n", W, W));
    Geometry box = Geo.F.toGeometry(new org.locationtech.jts.geom.Envelope(x0, x0 + 2 * half, y0, y0 + 2 * half));
    Geometry fr;
    try {
      fr = org.locationtech.jts.operation.overlayng.OverlayNGRobust.overlay(free, box, org.locationtech.jts.operation.overlayng.OverlayNG.INTERSECTION);
    } catch (RuntimeException ex) {
      fr = box;
    }
    StringBuilder d = new StringBuilder();
    for (int i = 0; i < fr.getNumGeometries(); i++) {
      if (fr.getGeometryN(i) instanceof org.locationtech.jts.geom.Polygon pg) {
        ring(d, pg.getExteriorRing(), fx, fy);
        for (int k = 0; k < pg.getNumInteriorRing(); k++) {
          ring(d, pg.getInteriorRingN(k), fx, fy);
        }
      }
    }
    sb.append("<path fill-rule='evenodd' fill='#f6f6f2' d='").append(d).append("'/>\n");
    var pm = layer.pmap;
    for (int e = 0; e < pm.numEdges; e++) {
      int a = pm.edgeV[2 * e];
      int b = pm.edgeV[2 * e + 1];
      if (a < 0 || Math.abs(pm.vx[a]) > 1e6 || Math.abs(pm.vx[b]) > 1e6) {
        continue;
      }
      if (Math.max(pm.vx[a], pm.vx[b]) < x0 || Math.min(pm.vx[a], pm.vx[b]) > x0 + 2 * half
          || Math.max(pm.vy[a], pm.vy[b]) < y0 || Math.min(pm.vy[a], pm.vy[b]) > y0 + 2 * half) {
        continue;
      }
      String c = pm.edgeKind[e] == 0 ? "#9db9e0" : "#555";
      sb.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='%s' stroke-width='1'/>%n",
          fx.applyAsDouble(pm.vx[a]), fy.applyAsDouble(pm.vy[a]), fx.applyAsDouble(pm.vx[b]), fy.applyAsDouble(pm.vy[b]), c));
    }
    for (var e : lines.entrySet()) {
      LineString ls = e.getValue();
      if (!ls.getEnvelopeInternal().intersects(box.getEnvelopeInternal())) {
        continue;
      }
      int w = e.getKey();
      boolean a = w == v.wires[0];
      boolean b = v.wires.length > 1 && w == v.wires[1];
      String col = a ? "#2e9e44" : b ? "#9b37c4" : "#c88a3a";
      StringBuilder pts = new StringBuilder();
      for (Coordinate c : ls.getCoordinates()) {
        pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", fx.applyAsDouble(c.x), fy.applyAsDouble(c.y)));
      }
      double pitch = pm.pitch;
      sb.append("<polyline fill='none' stroke='").append(col).append("' stroke-opacity='0.18' stroke-linejoin='round' stroke-width='")
          .append(String.format(Locale.ROOT, "%.1f", pitch * sc)).append("' points='").append(pts).append("'/>\n");
      sb.append("<polyline fill='none' stroke='").append(col).append("' stroke-width='2' points='").append(pts).append("'/>\n");
    }
    sb.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='14' fill='none' stroke='#d62728' stroke-width='2'/>%n", fx.applyAsDouble(v.at[0]), fy.applyAsDouble(v.at[1])));
    sb.append(String.format(Locale.ROOT, "<text x='6' y='%.0f' font-size='13'>%s %s short %.3f wires %s; %s</text>%n", W + 16, layer.name, kind, v.required - v.distance, java.util.Arrays.toString(v.wires), worst));
    sb.append(String.format(Locale.ROOT, "<text x='6' y='%.0f' font-size='12'>at %.3f, %.3f; 1 mm = %.0f px; bands: a pitch wide (two traces whose bands overlap are too close)</text>%n", W + 34, v.at[0], v.at[1], sc));
    sb.append("</svg>\n");
    try {
      java.nio.file.Files.createDirectories(java.nio.file.Path.of(DUMP));
      java.nio.file.Files.writeString(java.nio.file.Path.of(DUMP, String.format("v%02d-%s.svg", n, kind)), sb);
    } catch (java.io.IOException ex) {
      // (a picture for reading only)
    }
  }

  private static void ring(StringBuilder d, LineString r, java.util.function.DoubleUnaryOperator fx, java.util.function.DoubleUnaryOperator fy) {
    Coordinate[] c = r.getCoordinates();
    for (int i = 0; i < c.length; i++) {
      d.append(i == 0 ? "M" : "L").append(String.format(Locale.ROOT, "%.1f,%.1f ", fx.applyAsDouble(c[i].x), fy.applyAsDouble(c[i].y)));
    }
    d.append("Z ");
  }

  private record PlaceCap(double cap, double[] shares, Locals.View view) {
    double share(int net) {
      if (view == null || shares == null || shares == Locals.View.WHOLE) {
        return 1.0;
      }
      int k = view.kind(net);
      return k < 0 || k >= shares.length ? 1.0 : shares[k];
    }
  }

  private static PlaceCap capacity(Layer layer, Coordinate q1, Coordinate q2, double len) {
    var pm = layer.pmap;
    if (pm.view == null) {
      return new PlaceCap(len / pm.pitch + 1.0, null, null);
    }
    var place = pm.view.gate(new double[] {q1.x, q1.y}, new double[] {q2.x, q2.y}, pm.layer);
    return new PlaceCap(pm.view.capacity(len, place, pm.pitch), pm.view.shares(place), pm.view);
  }

  private static double[] nearest(Geometry g, double[] p) {
    Coordinate[] c =
        org.locationtech.jts.operation.distance.DistanceOp.nearestPoints(g, Geo.point(p[0], p[1]));
    return new double[] {c[0].x, c[0].y};
  }

  /** The unit normal of {@code line} at its point nearest {@code p}. */
  private static double[] normal(LineString line, double[] p) {
    double best = Double.POSITIVE_INFINITY;
    double[] n = {1, 0};
    for (int i = 0; i + 1 < line.getNumPoints(); i++) {
      Coordinate s = line.getCoordinateN(i);
      Coordinate e = line.getCoordinateN(i + 1);
      double dx = e.x - s.x;
      double dy = e.y - s.y;
      double l2 = dx * dx + dy * dy;
      if (l2 < 1e-18) {
        continue;
      }
      double t = Math.max(0, Math.min(1, ((p[0] - s.x) * dx + (p[1] - s.y) * dy) / l2));
      double d = Math.hypot(s.x + t * dx - p[0], s.y + t * dy - p[1]);
      if (d < best) {
        best = d;
        double l = Math.sqrt(l2);
        n = new double[] {-dy / l, dx / l};
      }
    }
    return n;
  }
}
