package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/**
 * More vias where a wide trace changes layer: one via carries what a trace about as wide as it
 * does, so a trace wider than its via gets one more via for each via's width it has (a 2 mm trace
 * with 0.8 mm vias: three in all; at most {@link #MOST}). Drawn after the routing, beside the via
 * it changes layer at, in the copper of the traces on every layer the via joins (its hole that far
 * inside them), and where the room among everything else lets a via of its net stand. It adds
 * copper only where it fits, so it cannot cost a connection; where it does not fit the via stays
 * alone, and is named (the user, 2026-11-22: "a 2mm trace ... tiny VIA to back copper").
 */
public final class Stitch {
  private Stitch() {}

  /** The most vias in all at one layer change. */
  public static final int MOST = 4;

  /** mm: how far inside the copper of each layer an added via's hole is kept. */
  static final double INSIDE = 0.05;

  /** The vias added, and what was done ("" for nothing). */
  public record Result(List<Pad> vias, String said) {}

  /**
   * The vias to add beside those of {@code vias} where traces of {@code lines} wider than the via
   * meet it on two layers or more (a plane of its net on a power layer counts as one, where the via
   * is in it). {@code shapes}: more copper to keep clear of (the teardrops). {@code nextId}: the
   * first pad id free.
   */
  public static Result stitch(
      Board board,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Collection<Fanout.Shape> shapes,
      List<Pad> vias,
      int nextId) {
    Rules rules = board.rules;
    int nlayers = board.layers.size();
    // the vias a wide trace ends on: via -> layer -> the lines ending there (in wire order)
    Map<Integer, Map<Integer, List<List<double[]>>>> linesAt = new LinkedHashMap<>();
    Map<Integer, List<Pad>> viasOf = new HashMap<>();
    for (Pad v : vias) {
      if (v.boneOf < 0 && v.radius != null) {
        viasOf.computeIfAbsent(v.netId, k -> new ArrayList<>()).add(v);
      }
    }
    if (viasOf.isEmpty()) {
      return new Result(List.of(), "");
    }
    List<Integer> wires = new ArrayList<>(lines.keySet());
    java.util.Collections.sort(wires);
    for (int w : wires) {
      Integer net = wireNet.get(w);
      Integer layer = wireLayer.get(w);
      List<double[]> line = lines.get(w);
      if (net == null || layer == null || line.size() < 2 || !viasOf.containsKey(net)) {
        continue;
      }
      for (Pad v : viasOf.get(net)) {
        double[] c = v.centre();
        for (double[] end : new double[][] {line.get(0), line.get(line.size() - 1)}) {
          if (Geo.hypot(end[0] - c[0], end[1] - c[1]) <= 1e-6
              && rules.widthAt(net, layer, c[0], c[1]) > 2.0 * v.radius + 1e-9) {
            linesAt.computeIfAbsent(v.padId, k -> new TreeMap<>()).computeIfAbsent(layer, k -> new ArrayList<>()).add(line);
          }
        }
      }
    }
    if (linesAt.isEmpty()) {
      return new Result(List.of(), "");
    }
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad v : vias) {
      byId.put(v.padId, v);
    }
    Room room = new Room(board);
    room.addLines(lines, wireNet, wireLayer);
    if (shapes != null) {
      for (Fanout.Shape s : shapes) {
        room.addTrack(s.shape(), s.net(), s.layer());
      }
    }
    room.measure();
    double edge = rules.edgeClearanceOrDefault();
    Geometry margin = null;
    if (!board.margin.isEmpty()) {
      List<Geometry> ms = new ArrayList<>();
      for (Geometry m : board.margin) {
        ms.add(Geo.buffer(m, edge));
      }
      margin = UnaryUnionOp.union(ms);
    }
    Map<Double, Geometry> inside = new HashMap<>();
    List<Pad> added = new ArrayList<>();
    Map<String, int[]> perNet = new TreeMap<>(); // net name -> {vias added, vias wanted}
    int joints = 0;
    int full = 0;
    for (var e : linesAt.entrySet()) {
      Pad v = byId.get(e.getKey());
      Map<Integer, List<List<double[]>>> byLayer = e.getValue();
      double[] c = v.centre();
      Point at = Geo.point(c[0], c[1]);
      // the layers the via joins: those with a wide trace ending on it, and its net's planes there
      List<Geometry> planes = new ArrayList<>(); // (each: where a via's centre is in that plane)
      for (Pour pour : board.pours) {
        if (pour.net() == v.netId && !board.traces(pour.layer()) && !byLayer.containsKey(pour.layer())) {
          Geometry in = Geo.buffer(pour.outline(), -v.radius);
          if (in.contains(at)) {
            planes.add(in);
          }
        }
      }
      if (byLayer.size() + planes.size() < 2) {
        continue; // (no change of layer: a via a trace ends on alone)
      }
      double r = v.radius;
      double drill = rules.viaDrill(v);
      double width = Double.POSITIVE_INFINITY;
      Map<Integer, Geometry> copper = new TreeMap<>();
      Geometry near = Geo.buffer(at, 4.0 * r + rules.widestAny());
      for (var l : byLayer.entrySet()) {
        List<Geometry> parts = new ArrayList<>();
        for (List<double[]> line : l.getValue()) {
          double w = rules.widthAt(v.netId, l.getKey(), c[0], c[1]);
          width = Math.min(width, w);
          parts.add(Geo.stroke(line, w / 2.0).intersection(near));
        }
        copper.put(l.getKey(), UnaryUnionOp.union(parts));
      }
      int want = Math.min(MOST, (int) Math.ceil(width / (2.0 * r) - 1e-9));
      if (want < 2) {
        continue;
      }
      joints++;
      Geometry centres = inside.computeIfAbsent(r, k -> Room.viaCentres(board, k, edge));
      double keep = room.keepOf(v.netId);
      // the first way of the lowest layer's first trace, for where the tries begin
      List<double[]> first = byLayer.values().iterator().next().get(0);
      double[] next = Geo.hypot(first.get(0)[0] - c[0], first.get(0)[1] - c[1]) <= 1e-6 ? first.get(1) : first.get(first.size() - 2);
      double base = Math.atan2(next[1] - c[1], next[0] - c[0]);
      double from = (2.0 * drill) / 2.0 + rules.holeToHole;
      double to = width / 2.0 - drill / 2.0 - INSIDE;
      int got = 1;
      for (double rho = from; rho <= to + 1e-9 && got < want; rho += 0.05) {
        for (int k = 0; k < 24 && got < want; k++) {
          double a = base + Math.PI / 2.0 + k * Math.PI / 12.0;
          double x = c[0] + rho * Math.cos(a);
          double y = c[1] + rho * Math.sin(a);
          if (fits(room, copper, planes, centres, margin, v, x, y, r, drill, keep, nlayers, foreign(vias, added, v.netId, x, y, r))) {
            Pad via = Pad.circle(nextId, x, y, r, v.netId, "via" + nextId, null, true);
            via.drill = v.drill;
            via.clearance = v.clearance; // (as the via it stands beside: the same size)
            nextId++;
            added.add(via);
            room.addVia(via);
            got++;
          }
        }
      }
      full += got >= want ? 1 : 0;
      String name = board.netNames.getOrDefault(v.netId, "net " + v.netId);
      int[] count = perNet.computeIfAbsent(name, k -> new int[2]);
      count[0] += got - 1;
      count[1] += want - 1;
    }
    if (joints == 0) {
      return new Result(List.of(), "");
    }
    List<String> parts = new ArrayList<>();
    perNet.forEach((k, n) -> parts.add(k + " " + n[0] + (n[0] == n[1] ? "" : " of " + n[1])));
    String said =
        added.size()
            + " vias added beside "
            + joints
            + " where a trace wider than its via changes layer ("
            + (full == joints ? "all as many as their width asks" : full + " of " + joints + " as many as their width asks, the rest have no room")
            + "): "
            + String.join(", ", parts);
    return new Result(List.copyOf(added), said);
  }

  /** The vias of other nets that a via of {@code net} at (x, y), {@code r} across half, could come near. */
  private static List<Pad> foreign(List<Pad> vias, List<Pad> added, int net, double x, double y, double r) {
    List<Pad> out = new ArrayList<>();
    for (List<Pad> list : List.of(vias, added)) {
      for (Pad o : list) {
        if (o.netId != net && o.radius != null && Geo.hypot(x - o.centre()[0], y - o.centre()[1]) < r + o.radius + 2.0) {
          out.add(o);
        }
      }
    }
    return out;
  }

  /**
   * Whether a via of {@code v}'s net and size at (x, y) stands in the copper of every layer {@code
   * v} joins (its hole {@link #INSIDE} within the traces, within the plane), on the board, and clear
   * of everything else.
   */
  private static boolean fits(
      Room room,
      Map<Integer, Geometry> copper,
      List<Geometry> planes,
      Geometry centres,
      Geometry margin,
      Pad v,
      double x,
      double y,
      double r,
      double drill,
      double keep,
      int nlayers,
      List<Pad> others) {
    Point pt = Geo.point(x, y);
    if (!centres.contains(pt)) {
      return false;
    }
    Geometry hole = Pad.circlePolygon(x, y, drill / 2.0 + INSIDE);
    for (Geometry g : copper.values()) {
      if (!g.contains(hole)) {
        return false;
      }
    }
    for (Geometry in : planes) {
      if (!in.contains(pt)) {
        return false;
      }
    }
    Geometry disc = Pad.circlePolygon(x, y, r);
    if (margin != null && disc.intersects(margin)) {
      return false;
    }
    for (Pad o : others) { // (another net's via: what the two keep apart by the rules)
      double[] oc = o.centre();
      if (Geo.hypot(x - oc[0], y - oc[1]) < r + o.radius + room.viaApart(v.netId, disc, o.netId, o.shape) - 1e-9) {
        return false;
      }
    }
    for (int i = 0; i < nlayers; i++) {
      if (!room.clear(disc, v.netId, i, keep, true)) {
        return false;
      }
    }
    return true;
  }
}
