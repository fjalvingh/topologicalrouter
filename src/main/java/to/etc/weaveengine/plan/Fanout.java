package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.operation.distance.DistanceOp;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Spatial;

/**
 * Vias that join pads to their net's plane (plan/fanout.py, design 11.2).
 *
 * <p>A net with a copper plane (a pour, in KiCad a zone) is not routed as traces: the plane joins
 * its pads when the CAD tool fills it. A pad the plane does not reach, because the plane is on
 * another layer (an inner ground plane, the ground pour on the back of a two-layer board) or does
 * not extend to it, stays unconnected unless something takes it there. Once the board is routed,
 * each such pad gets a via beside it where a via may stand among everything else (pads, keepouts,
 * the traces and vias of other nets, on every layer) and lands inside a plane of its net, joined to
 * the pad by a short straight trace that keeps its clearances too; or it shares a via of its net
 * placed close by. Done after routing, it never takes room a trace needed; a pad with no such place
 * is left as it was, and named.
 */
public final class Fanout {
  /** Rays round a pad a via is tried along. */
  public static final int DIRECTIONS = 24;

  /** mm beyond the pad a via is looked for. */
  public static final double REACH = 2.0;

  /** mm between the places tried along a ray. */
  public static final double STEP = 0.1;

  /** mm: a via of the net this near the pad is joined to instead of a new one. */
  public static final double SHARE = 1.0;

  /** mm between a pad and its via. */
  public static final double GAP = 0.05;

  /** mm a via keeps from a through-hole pad of its own net (drill to drill: KiCad's default minimum). */
  public static final double HOLES = 0.25;

  /** mm: a pour's fill is not narrower than this (KiCad's default zone minimum width). */
  public static final double FILL = 0.25;

  /** Net -2: a keepout. */
  private static final int KEEPOUT = -2;

  private Fanout() {}

  /** Other copper to keep clear of (a teardrop): its shape, net and layer. */
  public record Shape(Geometry shape, int net, int layer) {}

  /** A trace to add: its net, layer and points. */
  public record Trace(int net, int layer, List<double[]> points) {}

  /** The vias to add, the traces to add, and the pads that were left with no place for one. */
  public record Result(List<Pad> vias, List<Trace> traces, List<Pad> left) {}

  /**
   * Something on a layer to keep clear of: shape, net (-2: keepout), what it asks of foreign copper,
   * and for the local rules, what it asks of its own ({@link Rules#apart}) and what it is to them.
   */
  private record Thing(Geometry shape, int net, double asks, double own, Locals.Side side) {
    Thing(Geometry shape, int net, double asks) {
      this(shape, net, asks, 0.0, null);
    }
  }

  /** Whether a plane of the pad's net reaches the pad on a layer it has copper on. */
  public static boolean covered(Board board, Pad pad) {
    double[] c = pad.centre();
    Point centre = Geo.point(c[0], c[1]);
    for (Pour p : board.pours) {
      if (p.net() == pad.netId && pad.on(p.layer()) && p.outline().contains(centre)) {
        return true;
      }
    }
    return false;
  }

  private static Spatial.Tree tree(List<Thing> ts) {
    if (ts.isEmpty()) {
      return null;
    }
    List<Geometry> g = new ArrayList<>(ts.size());
    for (Thing t : ts) {
      g.add(t.shape());
    }
    return new Spatial.Tree(g);
  }

  private static Geometry stroke(List<double[]> line, double half) {
    return Geo.buffer(Geo.line(line), half, 4);
  }

  /**
   * A stub's copper as it is written: with local rules each part has the width of where it lies
   * (io.Ses writes it so), which past the edge of an area may be more than at the pad it starts
   * from; else one stroke of {@code half}.
   */
  private static Geometry stub(Rules rules, boolean local, int net, int layer, List<double[]> line, double half) {
    if (!local) {
      return stroke(line, half);
    }
    List<double[]> pts = rules.locals.split(line, layer);
    List<Geometry> parts = new ArrayList<>();
    for (int k = 0; k + 1 < pts.size(); k++) {
      double[] a = pts.get(k);
      double[] b = pts.get(k + 1);
      double w = rules.drawnIn(net, layer, rules.maskAt((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0, layer));
      parts.add(stroke(List.of(a, b), w / 2.0));
    }
    return parts.isEmpty() ? stroke(line, half) : Geo.union(parts);
  }

  /**
   * For the routed {@code board} (its vias among its pads), its traces and other copper {@code
   * shapes} (teardrops): the vias to add, the traces to add, and the pads that were left with no
   * place for one. {@code anchors}: per layer, where traces end on the pads whose centre lies in a
   * keepout ({@code pmap.padAnchor}); a stub starts there.
   */
  public static Result fanout(
      Board board,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Collection<Shape> shapes) {
    return fanout(board, lines, wireNet, wireLayer, shapes, null);
  }

  public static Result fanout(
      Board board,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Collection<Shape> shapes,
      List<Map<Integer, double[]>> anchors) {
    Rules rules = board.rules;
    List<Pad> lonely = lonely(board);
    if (lonely.isEmpty()) {
      return new Result(List.of(), List.of(), List.of());
    }
    double r = rules.viaDiameter / 2.0;
    // what a via of a net keeps from foreign copper, and the most any via keeps
    java.util.function.IntToDoubleFunction keepOf = net -> rules.apart(net, rules.viaClearance);
    double keepMost =
        Math.max(rules.widestAny(), rules.viaClearance > 0 ? rules.viaClearance + rules.margin : 0.0);
    boolean local = rules.local();
    double edge = rules.edgeClearanceOrDefault();
    Geometry insideVia = Geo.buffer(board.outline, -(edge + r));
    Geometry inEdge = Geo.buffer(board.outline, -edge);
    Geometry margin = null; // (KiCad holds copper off these too)
    if (!board.margin.isEmpty()) {
      List<Geometry> ms = new ArrayList<>();
      for (Geometry m : board.margin) {
        ms.add(Geo.buffer(m, edge));
      }
      margin = UnaryUnionOp.union(ms);
    }
    int nlayers = board.layers.size();
    // Everything a via or a stub must keep clear of, per layer: (shape, net, what it asks; -2 =
    // keepout).
    List<List<Thing>> things = new ArrayList<>();
    for (int i = 0; i < nlayers; i++) {
      things.add(new ArrayList<>());
    }
    for (Pad p : board.pads) {
      for (int i = 0; i < nlayers; i++) {
        if (p.on(i)) {
          double own = p.isVia ? rules.viaClearance : p.clearance;
          things.get(i).add(
              new Thing(p.shape, p.netId, p.isVia ? keepOf.applyAsDouble(p.netId) : rules.apart(p.netId, p.clearance), own,
                  local ? Rules.side(p.netId, p.isVia ? Locals.VIA : Locals.PAD, i, rules.maskOf(p.shape, i)) : null));
        }
      }
    }
    for (Obstacle o : board.obstacles) {
      for (int i = 0; i < nlayers; i++) {
        if (o.on(i)) {
          things.get(i).add(
              new Thing(o.shape, (o.copper || o.netId >= 0) ? o.netId : KEEPOUT, rules.apart(o.netId, o.clearance), o.clearance,
                  local ? Rules.side(o.netId, Locals.OTHER, i, rules.maskOf(o.shape, i)) : null));
        }
      }
    }
    for (var e : lines.entrySet()) {
      int w = e.getKey();
      List<double[]> line = e.getValue();
      if (line.size() >= 2 && wireLayer.containsKey(w)) {
        int net = wireNet.get(w);
        int at = wireLayer.get(w);
        if (!local) {
          things.get(at).add(new Thing(stroke(line, rules.drawn(net) / 2.0), net, rules.clearance(net)));
        } else {
          for (var piece : to.etc.weaveengine.realize.Drc.pieces(rules, w, net, line, at)) {
            List<double[]> pts = new ArrayList<>();
            for (org.locationtech.jts.geom.Coordinate c : piece.line().getCoordinates()) {
              pts.add(new double[] {c.x, c.y});
            }
            double drawn = rules.drawnIn(net, at, piece.side().in());
            things.get(at).add(new Thing(stroke(pts, drawn / 2.0), net, rules.clearance(net), 0.0, piece.side()));
          }
        }
      }
    }
    if (shapes != null) {
      for (Shape s : shapes) {
        things.get(s.layer()).add(
            new Thing(s.shape(), s.net(), rules.clearance(s.net()), 0.0,
                local ? Rules.side(s.net(), Locals.TRACK, s.layer(), rules.maskOf(s.shape(), s.layer())) : null));
      }
    }
    // (shapely geometries compare by their coordinates, as JTS's equals(Object) does)
    Set<Geometry> through = new HashSet<>();
    for (Pad p : board.pads) {
      if (!p.isVia && (p.layers == null || (p.layers.size() == nlayers && nlayers > 1))) {
        through.add(p.shape);
      }
    }
    List<Spatial.Tree> trees = new ArrayList<>();
    for (List<Thing> ts : things) {
      trees.add(tree(ts));
    }
    double widest = keepMost;
    for (List<Thing> ts : things) {
      for (Thing t : ts) {
        widest = Math.max(widest, t.asks());
      }
    }
    final double widestF = widest;

    // net -> (layer, its fill, for a trace that ends in it; its outline drawn in by a via's radius,
    // for a via: the fill flows round a via of its net, wherever there is room for the via among
    // foreign copper)
    record PourFill(int at, Geometry fill, Geometry inner) {}
    Map<Integer, List<PourFill>> pours = new LinkedHashMap<>();
    Set<Integer> wanted = new HashSet<>();
    for (Pad p : lonely) {
      wanted.add(p.netId);
    }
    for (Pour pour : board.pours) {
      if (wanted.contains(pour.net())) {
        // Roughly where KiCad's fill of a pour of ``net`` will be: its outline, held off the board
        // edge and foreign copper, without the parts narrower than a fill's minimum width.
        Spatial.Tree t = trees.get(pour.layer());
        List<Geometry> held = new ArrayList<>();
        if (t != null) {
          for (int i : t.dwithin(pour.outline(), widestF)) {
            Thing th = things.get(pour.layer()).get(i);
            if (th.net() != pour.net()) {
              held.add(Geo.buffer(th.shape(), th.net() != KEEPOUT ? th.asks() : 0.0, 4));
            }
          }
        }
        Geometry fill = pour.outline().intersection(inEdge);
        if (!held.isEmpty()) {
          fill = fill.difference(UnaryUnionOp.union(held));
        }
        fill = Geo.buffer(Geo.buffer(fill, -FILL / 2.0), FILL / 2.0);
        pours.computeIfAbsent(pour.net(), k -> new ArrayList<>()).add(new PourFill(pour.layer(), fill, Geo.buffer(pour.outline(), -r)));
      }
    }

    interface Clear {
      /**
       * Whether {@code shape} (copper of {@code net}) keeps {@code need} from everything foreign on
       * {@code layer}, and, if {@code drilled} (a via), {@code HOLES} from every through-hole pad.
       */
      boolean test(Geometry shape, int net, int layer, double need, boolean drilled);
    }
    Clear clear =
        (shape, net, layer, need, drilled) -> {
          // (where local rules hold, the pair's clearance by the rules: the new copper as a via or
          // a trace where it is, what it asks of its own beyond them as {@code need} does)
          Locals.Side mine =
              local
                  ? Rules.side(net, drilled ? Locals.VIA : Locals.TRACK, layer, rules.maskOf(shape, layer))
                  : null;
          Spatial.Tree t = trees.get(layer);
          if (t == null) {
            return true;
          }
          for (int i : t.dwithin(shape, widestF + need)) {
            Thing th = things.get(layer).get(i);
            if (th.net() == net) {
              if (drilled && through.contains(th.shape()) && shape.distance(th.shape()) < HOLES - 1e-9) {
                return false; // (drill to drill, even within the net)
              }
              continue;
            }
            if (th.net() == KEEPOUT) {
              if (shape.intersects(th.shape())) {
                return false;
              }
            } else if (shape.distance(th.shape())
                < (local ? fromHere(rules, mine, th, drilled) : Math.max(need, th.asks())) - 1e-9) {
              return false;
            }
          }
          return true;
        };

    List<Pad> vias = new ArrayList<>();
    List<Trace> traces = new ArrayList<>();
    List<Pad> left = new ArrayList<>();
    int nextId = -1;
    for (Pad p : board.pads) {
      nextId = Math.max(nextId, p.padId);
    }
    nextId++;
    final Geometry marginF = margin;
    for (Pad pad : lonely) {
      int layer0 = 0;
      for (int i = 0; i < nlayers; i++) {
        if (pad.on(i)) {
          layer0 = i;
          break;
        }
      }
      final int layer = layer0;
      double keep = keepOf.applyAsDouble(pad.netId);
      double clearance = rules.clearance(pad.netId);
      // (not from a centre in a keepout)
      double[] start =
          anchors != null && anchors.get(layer).containsKey(pad.padId)
              ? anchors.get(layer).get(pad.padId)
              : pad.centre();
      double half =
          (local
                  ? rules.drawnIn(pad.netId, layer, rules.maskAt(start[0], start[1], layer))
                  : rules.drawn(pad.netId))
              / 2.0;

      interface Xy {
        boolean test(double x, double y);
      }
      Xy stubOk =
          (x, y) -> {
            Geometry stub = stub(rules, local, pad.netId, layer, List.of(start, new double[] {x, y}), half);
            if (marginF != null && stub.difference(pad.shape).intersects(marginF)) {
              return false;
            }
            return inEdge.contains(stub) && clear.test(stub, pad.netId, layer, clearance, false);
          };

      List<Pad> near = new ArrayList<>();
      for (Pad v : vias) {
        double[] vc = v.centre();
        if (v.netId == pad.netId && pad.shape.distance(Geo.point(vc[0], vc[1])) - r <= SHARE) {
          near.add(v);
        }
      }
      near.sort(Comparator.comparingDouble(v -> Geo.hypot(v.centre()[0] - start[0], v.centre()[1] - start[1])));
      Pad shared = null;
      for (Pad v : near) {
        if (stubOk.test(v.centre()[0], v.centre()[1])) {
          shared = v;
          break;
        }
      }
      if (shared != null) {
        traces.add(new Trace(pad.netId, layer, List.of(start, shared.centre())));
        continue;
      }

      List<PourFill> mine = pours.getOrDefault(pad.netId, List.of());
      Xy legal =
          (x, y) -> {
            // (inside a plane on a layer the pad has no copper on: a via into its own layer's plane
            // joins nothing)
            Point pt = Geo.point(x, y);
            if (!insideVia.contains(pt)) {
              return false;
            }
            boolean inPlane = false;
            for (PourFill pf : mine) {
              if (!pad.on(pf.at()) && pf.inner().contains(pt)) {
                inPlane = true;
                break;
              }
            }
            if (!inPlane) {
              return false;
            }
            Geometry disc = Pad.circlePolygon(x, y, r);
            if (marginF != null && disc.intersects(marginF)) {
              return false;
            }
            for (Pad v : vias) {
              double[] vc = v.centre();
              double apart;
              if (v.netId == pad.netId) {
                apart = 0.0;
              } else if (local) {
                apart = 0.0;
                for (int i = 0; i < nlayers; i++) {
                  Locals.Side a = Rules.side(pad.netId, Locals.VIA, i, rules.maskOf(disc, i));
                  Locals.Side b = Rules.side(v.netId, Locals.VIA, i, rules.maskOf(v.shape, i));
                  apart = Math.max(apart, to.etc.weaveengine.realize.Drc.need(rules, a, b, rules.viaClearance));
                }
              } else {
                apart = Math.max(keep, keepOf.applyAsDouble(v.netId));
              }
              if (Geo.hypot(x - vc[0], y - vc[1]) < 2 * r + apart - 1e-9) {
                return false;
              }
            }
            for (int i = 0; i < nlayers; i++) {
              if (!clear.test(disc, pad.netId, i, keep, true)) {
                return false;
              }
            }
            return stubOk.test(x, y);
          };

      // A plane of its net on its own layer that stops short of it: a short trace into the plane,
      // no via.
      double[] into = null;
      for (PourFill pf : mine) {
        if (pf.at() == layer && pad.shape.distance(pf.fill()) <= REACH) {
          Geometry inner = Geo.buffer(pf.fill(), -(half + GAP));
          if (!inner.isEmpty()) {
            Coordinate q = DistanceOp.nearestPoints(inner, Geo.point(start[0], start[1]))[0];
            if (pad.shape.distance(Geo.point(q.x, q.y)) <= REACH && stubOk.test(q.x, q.y)) {
              into = new double[] {q.x, q.y};
              break;
            }
          }
        }
      }
      if (into != null) {
        traces.add(new Trace(pad.netId, layer, List.of(start, into)));
        Geometry stub = stub(rules, local, pad.netId, layer, List.of(start, into), half);
        things.get(layer).add(
            new Thing(stub, pad.netId, clearance, 0.0,
                local ? Rules.side(pad.netId, Locals.TRACK, layer, rules.maskOf(stub, layer)) : null));
        trees.set(layer, tree(things.get(layer)));
        continue;
      }
      double[] spot = spot(pad, r, legal::test);
      if (spot == null) {
        left.add(pad);
        continue;
      }
      Pad via = Pad.circle(nextId, spot[0], spot[1], r, pad.netId, "via" + nextId, null, true);
      via.fanout = true;
      nextId++;
      vias.add(via);
      traces.add(new Trace(pad.netId, layer, List.of(start, spot)));
      // (later vias and stubs keep clear of this one and its stub)
      for (int i = 0; i < nlayers; i++) {
        things.get(i).add(
            new Thing(via.shape, pad.netId, keep, rules.viaClearance,
                local ? Rules.side(pad.netId, Locals.VIA, i, rules.maskOf(via.shape, i)) : null));
      }
      Geometry stub = stub(rules, local, pad.netId, layer, List.of(start, spot), half);
      things.get(layer).add(
          new Thing(stub, pad.netId, clearance, 0.0,
              local ? Rules.side(pad.netId, Locals.TRACK, layer, rules.maskOf(stub, layer)) : null));
      for (int i = 0; i < nlayers; i++) {
        trees.set(i, tree(things.get(i)));
      }
    }
    return new Result(vias, traces, left);
  }

  /**
   * What new copper ({@code mine}: a via if {@code drilled}, else a trace) keeps from a thing where
   * local rules hold: the rules' clearance for the two, or what either asks of its own if more.
   */
  private static double fromHere(Rules rules, Locals.Side mine, Thing th, boolean drilled) {
    double c = to.etc.weaveengine.realize.Drc.need(rules, mine, th.side(), th.own());
    return drilled && rules.viaClearance > 0 ? Math.max(c, rules.viaClearance + rules.margin) : c;
  }

  /**
   * The pads of plane nets no plane reaches, by itself or through copper of its net it touches (an
   * exposed pad's own holes, say).
   */
  public static List<Pad> lonely(Board board) {
    Map<Integer, List<Pad>> byNet = new TreeMap<>();
    for (Pad p : board.pads) {
      if (board.planeNets.contains(p.netId) && !p.isVia) {
        byNet.computeIfAbsent(p.netId, k -> new ArrayList<>()).add(p);
      }
    }
    List<Pad> out = new ArrayList<>();
    for (List<Pad> pads : byNet.values()) {
      Set<Integer> reached = new LinkedHashSet<>();
      for (Pad p : pads) {
        if (covered(board, p)) {
          reached.add(p.padId);
        }
      }
      boolean grew = true;
      while (grew) {
        grew = false;
        for (Pad p : pads) {
          if (reached.contains(p.padId)) {
            continue;
          }
          for (Pad q : pads) {
            if (reached.contains(q.padId) && q.shape.intersects(p.shape) && (p.layers == null || q.layers == null || !disjoint(p.layers, q.layers))) {
              reached.add(p.padId);
              grew = true;
              break;
            }
          }
        }
      }
      for (Pad p : pads) {
        if (!reached.contains(p.padId)) {
          out.add(p);
        }
      }
    }
    return out;
  }

  private static boolean disjoint(Set<Integer> a, Set<Integer> b) {
    for (int x : a) {
      if (b.contains(x)) {
        return false;
      }
    }
    return true;
  }

  interface Legal {
    boolean test(double x, double y);
  }

  /** The nearest place beside {@code pad} a via of its net may stand, or null. */
  static double[] spot(Pad pad, double r, Legal legal) {
    double[] c = pad.centre();
    double cx = c[0];
    double cy = c[1];
    List<double[]> tries = new ArrayList<>(); // (gap, k, x, y)
    for (int k = 0; k < DIRECTIONS; k++) {
      double dx = Math.cos(2 * Math.PI * k / DIRECTIONS);
      double dy = Math.sin(2 * Math.PI * k / DIRECTIONS);
      double t = 0.0;
      while (t < 20.0 && pad.shape.distance(Geo.point(cx + t * dx, cy + t * dy)) < r + GAP) { // out of the pad
        t += STEP / 2;
      }
      while (t < 20.0) {
        double gap = pad.shape.distance(Geo.point(cx + t * dx, cy + t * dy)) - r;
        if (gap > REACH) {
          break;
        }
        tries.add(new double[] {gap, k, cx + t * dx, cy + t * dy});
        t += STEP;
      }
    }
    tries.sort(
        (a, b) -> {
          for (int i = 0; i < 4; i++) {
            int cmp = Double.compare(a[i], b[i]);
            if (cmp != 0) {
              return cmp;
            }
          }
          return 0;
        });
    for (double[] tr : tries) {
      if (legal.test(tr[2], tr[3])) {
        return new double[] {tr[2], tr[3]};
      }
    }
    return null;
  }
}
