package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.locationtech.jts.algorithm.MinimumDiameter;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.distance.DistanceOp;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Exits;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;

/**
 * Vias that join pads to their net's plane.
 *
 * <p>A net with a copper plane (a pour, in KiCad a zone) is not routed as traces: the plane joins
 * its pads when the CAD tool fills it. A pad the plane does not reach, because the plane is on
 * another layer (an inner ground plane, the ground pour on the back of a two-layer board) or does
 * not extend to it, stays unconnected unless something takes it there. Once the board is routed,
 * each such pad gets a via beside it where a via may stand among everything else (pads, keepouts,
 * the traces and vias of other nets, on every layer) and lands inside a plane of its net, joined to
 * the pad by a short straight trace that keeps its clearances too and is no wider than the pad is
 * across (where the board's minimum width is known, and never below it or a local rule's); or it
 * shares a via of its net close by, one placed here or one the board has in a plane of the net
 * already (a dog-bone). A via stands in no area that forbids vias, and its hole keeps the rules'
 * distance from every other hole.
 *
 * <p>It is done twice. Before anything is routed ({@link #before}), when the board is empty and
 * nearly every pad finds its place: those vias and stubs are part of the board the traces are
 * routed on. And once more when the board is routed, among the traces, for the pads that had no
 * place the first time; a pad with none then either is left as it was, and named.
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

  /** mm: a pour's fill is not narrower than this (KiCad's default zone minimum width). */
  public static final double FILL = 0.25;

  private static final int KEEPOUT = Room.KEEPOUT;

  private Fanout() {}

  /** Other copper to keep clear of (a teardrop): its shape, net and layer. */
  public record Shape(Geometry shape, int net, int layer) {}

  /**
   * A trace to add: its net, layer and points, and the width it is at most (its pad's narrow side;
   * see {@code Rules.cappedIn}); the pad it starts at, the via it ends at (-1: none, it ends in the
   * plane on its own layer), and its copper.
   */
  public record Trace(
      int net, int layer, List<double[]> points, double cap, int pad, int via, Geometry copper) {}

  /**
   * The vias to add, the traces to add, the pads that were left with no place for one, and of each
   * of those why ({@link Diagnosis}).
   */
  public record Result(List<Pad> vias, List<Trace> traces, List<Pad> left, List<Diagnosis.Open> why) {}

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

  private static Geometry stub(
      Rules rules, boolean local, int net, int layer, List<double[]> line, double half, double cap) {
    return Room.stub(rules, local, net, layer, line, half, cap);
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
    return fanout(board, lines, wireNet, wireLayer, shapes, anchors, Set.of());
  }

  /** The same; the pads in {@code joined} are joined to their plane by a trace, or meant to be: they are not looked at. */
  public static Result fanout(
      Board board,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Collection<Shape> shapes,
      List<Map<Integer, double[]>> anchors,
      Set<Integer> joined) {
    Rules rules = board.rules;
    List<Pad> lonely = lonely(board);
    lonely.removeIf(p -> joined.contains(p.padId));
    if (lonely.isEmpty()) {
      return new Result(List.of(), List.of(), List.of(), List.of());
    }
    Room room = new Room(board);
    java.util.function.IntToDoubleFunction keepOf = room::keepOf;
    boolean local = rules.local();
    double edge = rules.edgeClearanceOrDefault();
    // (a via is its net's class's: the places for its centre by its radius, made once a size)
    Map<Double, Geometry> insideVias = new HashMap<>();
    java.util.function.DoubleFunction<Geometry> insideOf =
        rad -> insideVias.computeIfAbsent(rad, k -> Room.viaCentres(board, k, edge));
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
    room.addLines(lines, wireNet, wireLayer);
    if (shapes != null) {
      for (Shape s : shapes) {
        room.addTrack(s.shape(), s.net(), s.layer());
      }
    }
    room.measure();
    final double widestF = room.widest;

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
        // Roughly where KiCad's fill of a pour of `net` will be: its outline, held off the board
        // edge and foreign copper, without the parts narrower than a fill's minimum width.
        Spatial.Tree t = room.tree(pour.layer());
        List<Geometry> held = new ArrayList<>();
        if (t != null) {
          for (int i : t.dwithin(pour.outline(), widestF)) {
            Room.Thing th = room.things.get(pour.layer()).get(i);
            if (th.net() != pour.net() && th.net() != Room.TRACES_OUT) { // (that area does not keep the fill out)
              held.add(Geo.buffer(th.shape(), th.net() != KEEPOUT ? th.asks() : 0.0, 4));
            }
          }
        }
        Geometry fill = pour.outline().intersection(inEdge);
        if (!held.isEmpty()) {
          fill = fill.difference(UnaryUnionOp.union(held));
        }
        fill = Geo.buffer(Geo.buffer(fill, -FILL / 2.0), FILL / 2.0);
        pours.computeIfAbsent(pour.net(), k -> new ArrayList<>()).add(new PourFill(pour.layer(), fill, Geo.buffer(pour.outline(), -rules.viaDiameter(pour.net()) / 2.0)));
      }
    }

    // The vias these nets have on the board already (dog-bones) that stand in a plane of their
    // net: a pad beside one is joined to it, as to a via placed here.
    Map<Integer, List<Pad>> standing = new LinkedHashMap<>();
    for (Pad v : board.pads) {
      if (v.isVia && wanted.contains(v.netId)) {
        double[] vc = v.centre();
        Point at = Geo.point(vc[0], vc[1]);
        for (PourFill pf : pours.getOrDefault(v.netId, List.of())) {
          if (pf.inner().contains(at)) {
            standing.computeIfAbsent(v.netId, k -> new ArrayList<>()).add(v);
            break;
          }
        }
      }
    }

    List<Pad> vias = new ArrayList<>();
    List<Trace> traces = new ArrayList<>();
    List<Pad> left = new ArrayList<>();
    List<Diagnosis.Open> why = new ArrayList<>();
    Map<Double, Geometry> inEdgeVias = new HashMap<>();
    int nextId = -1;
    for (Pad p : board.pads) {
      nextId = Math.max(nextId, p.padId);
    }
    nextId++;
    final Geometry marginF = margin;
    Map<Integer, Pad> served = new HashMap<>(); // a new via -> the pad it was placed for
    for (Pad pad : lonely) {
      int layer0 = 0;
      for (int i = 0; i < nlayers; i++) {
        if (pad.on(i)) {
          layer0 = i;
          break;
        }
      }
      final int layer = layer0;
      final double r = rules.viaDiameter(pad.netId) / 2.0;
      final Geometry insideVia = insideOf.apply(r);
      double keep = keepOf.applyAsDouble(pad.netId);
      double clearance = rules.clearance(pad.netId);
      // (not from a centre in a keepout)
      double[] start =
          anchors != null && anchors.get(layer).containsKey(pad.padId)
              ? anchors.get(layer).get(pad.padId)
              : pad.centre();
      // (a stub wider than its pad carries no more than the pad does, and may not get away from it)
      final double cap = new MinimumDiameter(pad.shape).getLength();
      double half =
          rules.cappedIn(pad.netId, layer, local ? rules.maskAt(start[0], start[1], layer) : 0L, cap)
              / 2.0;

      interface Xy {
        boolean test(double x, double y);
      }
      Xy stubOk =
          (x, y) -> {
            Geometry stub =
                stub(rules, local, pad.netId, layer, List.of(start, new double[] {x, y}), half, cap);
            if (marginF != null && stub.difference(pad.shape).intersects(marginF)) {
              return false;
            }
            return inEdge.contains(stub) && room.clear(stub, pad.netId, layer, clearance, false);
          };

      List<Pad> near = new ArrayList<>();
      for (Pad v : vias) {
        double[] vc = v.centre();
        if (v.netId == pad.netId && pad.shape.distance(Geo.point(vc[0], vc[1])) - r <= SHARE) {
          near.add(v);
        }
      }
      for (Pad v : standing.getOrDefault(pad.netId, List.of())) {
        double[] vc = v.centre();
        if (pad.shape.distance(Geo.point(vc[0], vc[1])) - r <= SHARE) {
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
        Geometry copper =
            stub(rules, local, pad.netId, layer, List.of(start, shared.centre()), half, cap);
        traces.add(
            new Trace(pad.netId, layer, List.of(start, shared.centre()), cap, pad.padId, shared.padId, copper));
        // (later vias and stubs keep clear of this stub too)
        room.addTrack(copper, pad.netId, layer, own(pad));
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
              double apart = room.viaApart(pad.netId, disc, v.netId, v.shape);
              if (Geo.hypot(x - vc[0], y - vc[1]) < r + v.radius + apart - 1e-9) {
                return false;
              }
            }
            for (int i = 0; i < nlayers; i++) {
              if (!room.clear(disc, pad.netId, i, keep, true)) {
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
        Geometry copper = stub(rules, local, pad.netId, layer, List.of(start, into), half, cap);
        traces.add(new Trace(pad.netId, layer, List.of(start, into), cap, pad.padId, -1, copper));
        room.addTrack(copper, pad.netId, layer, own(pad));
        continue;
      }
      double[] spot = spot(pad, r, legal::test);
      if (spot == null) {
        left.add(pad);
        // Why: how far the copper of its plane is, and if that is within reach, what refuses each
        // place in it a via could stand at (the tests of `legal`, in their order).
        double far = Double.POSITIVE_INFINITY;
        boolean within = false;
        for (PourFill pf : pours.getOrDefault(pad.netId, List.of())) {
          far = Math.min(far, pad.shape.distance(pf.fill()));
          within |=
              pf.at() == layer
                  ? pad.shape.distance(pf.fill()) <= REACH
                  : !pad.on(pf.at()) && pad.shape.distance(pf.inner()) <= REACH + r;
        }
        Map<Diagnosis.Blocker, Integer> refused = new LinkedHashMap<>();
        Map<Diagnosis.Blocker, Integer> alone = new LinkedHashMap<>(); // (where only the router's own refuse)
        int free = 0;
        Diagnosis.Blocker theEdge = new Diagnosis.Blocker(Diagnosis.Kind.EDGE, 0, -1, "");
        java.util.function.BiConsumer<double[], Set<Diagnosis.Blocker>> stubRefused =
            (to, by) -> {
              Geometry stub = stub(rules, local, pad.netId, layer, List.of(start, to), half, cap);
              if ((marginF != null && stub.difference(pad.shape).intersects(marginF)) || !inEdge.contains(stub)) {
                by.add(theEdge);
              }
              for (Room.Thing th : room.refusers(stub, pad.netId, layer, clearance, false)) {
                by.add(th.blocker());
              }
            };
        List<Set<Diagnosis.Blocker>> places = new ArrayList<>();
        for (PourFill pf : mine) { // (the stub into a plane on its own layer)
          if (pf.at() == layer && pad.shape.distance(pf.fill()) <= REACH) {
            Geometry inner = Geo.buffer(pf.fill(), -(half + GAP));
            if (!inner.isEmpty()) {
              Coordinate q = DistanceOp.nearestPoints(inner, Geo.point(start[0], start[1]))[0];
              if (pad.shape.distance(Geo.point(q.x, q.y)) <= REACH) {
                Set<Diagnosis.Blocker> by = new LinkedHashSet<>();
                stubRefused.accept(new double[] {q.x, q.y}, by);
                places.add(by);
              }
            }
          }
        }
        for (double[] tr : tries(pad, r)) {
          double x = tr[2];
          double y = tr[3];
          Point pt = Geo.point(x, y);
          boolean inPlane = false;
          for (PourFill pf : mine) {
            inPlane |= !pad.on(pf.at()) && pf.inner().contains(pt);
          }
          if (!inPlane) {
            continue; // (no place: the plane is not there)
          }
          Set<Diagnosis.Blocker> by = new LinkedHashSet<>();
          Geometry disc = Pad.circlePolygon(x, y, r);
          if (!insideVia.contains(pt)) {
            Geometry inEdgeVia = inEdgeVias.computeIfAbsent(r, k -> Geo.buffer(board.outline, -(edge + k)));
            by.add(inEdgeVia.contains(pt) ? new Diagnosis.Blocker(Diagnosis.Kind.COPPER, -1, -1, "") : theEdge);
          } else if (marginF != null && disc.intersects(marginF)) {
            by.add(theEdge);
          }
          for (Pad v : vias) {
            double[] vc = v.centre();
            double apart = room.viaApart(pad.netId, disc, v.netId, v.shape);
            if (Geo.hypot(x - vc[0], y - vc[1]) < r + v.radius + apart - 1e-9) {
              by.add(own(served.get(v.padId)));
            }
          }
          for (int i = 0; i < nlayers; i++) {
            for (Room.Thing th : room.refusers(disc, pad.netId, i, keep, true)) {
              by.add(th.blocker());
            }
          }
          stubRefused.accept(new double[] {x, y}, by);
          places.add(by);
        }
        for (Set<Diagnosis.Blocker> by : places) {
          boolean ownOnly = !by.isEmpty();
          for (Diagnosis.Blocker b : by) {
            refused.merge(b, 1, Integer::sum);
            ownOnly &= b.kind().own();
          }
          if (ownOnly) {
            free++;
            for (Diagnosis.Blocker b : by) {
              alone.merge(b, 1, Integer::sum);
            }
          }
        }
        // the most telling first: what alone stands in the way of a place, then what refuses most
        List<Diagnosis.Blocker> blockers = new ArrayList<>();
        for (Map<Diagnosis.Blocker, Integer> count : List.of(alone, refused)) {
          List<Map.Entry<Diagnosis.Blocker, Integer>> most = new ArrayList<>(count.entrySet());
          most.sort((x, y) -> Integer.compare(y.getValue(), x.getValue())); // (stable)
          for (var e : most) {
            if (!blockers.contains(e.getKey())) {
              blockers.add(e.getKey());
            }
          }
        }
        why.add(
            new Diagnosis.Open(
                -1,
                pad.netId,
                pad.padId,
                -1,
                within ? Diagnosis.Cause.NO_PLACE : Diagnosis.Cause.NO_PLANE,
                List.of(),
                blockers,
                far == Double.POSITIVE_INFINITY ? Double.NaN : far,
                free,
                ""));
        continue;
      }
      Pad via = Pad.circle(nextId, spot[0], spot[1], r, pad.netId, "via" + nextId, null, true);
      via.fanout = true;
      via.clearance = rules.viaClearance(via); // (what the hole clearance asks of it, as a routed via)
      nextId++;
      vias.add(via);
      Geometry copper = stub(rules, local, pad.netId, layer, List.of(start, spot), half, cap);
      traces.add(new Trace(pad.netId, layer, List.of(start, spot), cap, pad.padId, via.padId, copper));
      // (later vias and stubs keep clear of this one and its stub)
      room.addVia(via, own(pad));
      room.addTrack(copper, pad.netId, layer, own(pad));
      served.put(via.padId, pad);
    }
    return new Result(vias, traces, left, why);
  }

  /**
   * The board with the vias and stubs of {@link #fanout} put on it before anything is routed, the
   * way a dog-bone is ({@link Dogbone}): where the board is still empty every pad finds the place
   * nearest to it, and the routing goes round the vias; put in last, they get what room the traces
   * left. The stub is a pad of the net on the pad's layer, the via a via of the board, and the pad
   * is no end any more ({@link Pad#boned}), so {@link #lonely} passes it by when the fanout runs
   * again after the routing, for the pads that found no place here.
   *
   * <p>Returns the input as it was if nothing was placed; it is not changed. The bones: one per
   * stub (its via an older one where the pad shares it, -1 where the stub ends in the plane on its
   * own layer), with the width the stub is at most. {@code said} is empty.
   */
  public static Dogbone.Result before(Board board) {
    return before(board, null);
  }

  /**
   * The same; {@code why}, if not null, is given why each pad that found no place on the empty
   * board found none ({@link Diagnosis}): that is the board's doing, whatever is routed later.
   */
  public static Dogbone.Result before(Board board, List<Diagnosis.Open> why) {
    return before(board, why, Set.of());
  }

  /** The same, but for the pads of {@code skip}: they are not looked at. */
  public static Dogbone.Result before(Board board, List<Diagnosis.Open> why, Set<Integer> skip) {
    if (board.pours.isEmpty()) {
      return new Dogbone.Result(board, List.of(), "");
    }
    List<Map<Integer, double[]>> anchors = new ArrayList<>();
    for (int i = 0; i < board.layers.size(); i++) {
      anchors.add(Exits.anchors(board, i));
    }
    Result f = fanout(board, Map.of(), Map.of(), Map.of(), pairExits(board), anchors, skip);
    if (why != null) {
      why.addAll(f.why());
    }
    if (f.traces().isEmpty()) {
      return new Dogbone.Result(board, List.of(), "");
    }
    List<Pad> pads = new ArrayList<>(board.pads);
    Map<Integer, Integer> index = new LinkedHashMap<>();
    int nextId = 0;
    for (int k = 0; k < pads.size(); k++) {
      index.put(pads.get(k).padId, k);
      nextId = Math.max(nextId, pads.get(k).padId + 1);
    }
    Map<Integer, Pad> placed = new LinkedHashMap<>();
    for (Pad v : f.vias()) {
      placed.put(v.padId, v);
      nextId = Math.max(nextId, v.padId + 1);
    }
    List<Dogbone.Bone> bones = new ArrayList<>();
    for (Trace t : f.traces()) {
      Pad via = placed.get(t.via());
      if (via != null && via.boneOf < 0) { // (the first pad it was placed for)
        via.boneOf = t.pad();
        pads.add(via);
      }
      int first = -1;
      for (Polygon part : Geo.polygons(t.copper())) {
        Pad stub = new Pad(nextId++, t.net(), part, pads.get(index.get(t.pad())).name + "~", Set.of(t.layer()));
        stub.boneOf = t.pad();
        pads.add(stub);
        first = first < 0 ? stub.padId : first;
      }
      Pad pad = pads.get(index.get(t.pad())).copy();
      pad.boned = t.via() >= 0 ? t.via() : first;
      pads.set(index.get(t.pad()), pad);
      bones.add(new Dogbone.Bone(t.pad(), first, t.via(), t.net(), t.layer(), t.points(), t.cap()));
    }
    Board out = board.shallowCopy();
    out.pads = pads;
    return new Dogbone.Result(out, bones, "");
  }

  /**
   * Whether the vias to the planes keep out of the way the trace of a pair routed as one leaves its
   * ends ({@link #pairExits}; {@code -Dwe.pairs.keepExits}, on).
   */
  static final boolean PAIR_EXITS = !"false".equals(System.getProperty("we.pairs.keepExits"));

  /**
   * The way out of each end of a pair routed as one ({@code PairNets}: a pad facing one way, its
   * anchor where the pair's trace starts), as copper of the pair's net to keep clear of: the trace's
   * width from the anchor on along the facing, as far as that width ({@code PairNets.exitOf}, as a
   * fan-in place is judged by). The end is made on the empty board; a via to a plane placed after
   * it in front of it would leave no trace a way out (the mainboard's ETH_TRD2 and TRD0, fanned in at
   * the pins of J1603 among its ground pins: "no trace can leave an end of it").
   */
  static List<Shape> pairExits(Board board) {
    List<Shape> out = new ArrayList<>();
    if (!PAIR_EXITS) {
      return out;
    }
    for (Pad p : board.pads) {
      Double w = p.facing == null || p.anchor == null ? null : board.rules.netWidth.get(p.netId);
      if (w == null) {
        continue;
      }
      double[] to = {p.anchor[0] + p.facing[0] * w, p.anchor[1] + p.facing[1] * w};
      Geometry g = Geo.buffer(Geo.line(List.of(p.anchor, to)), w / 2.0);
      for (int l = 0; l < board.layers.size(); l++) {
        if (p.on(l)) {
          out.add(new Shape(g, p.netId, l));
        }
      }
    }
    return out;
  }

  /**
   * The pads of plane nets no plane reaches, by itself or through copper of its net it touches (an
   * exposed pad's own holes, say).
   */
  public static List<Pad> lonely(Board board) {
    Map<Integer, List<Pad>> byNet = new TreeMap<>();
    for (Pad p : board.pads) {
      if (board.planeNets.contains(p.netId) && !p.isVia && p.terminal()) { // (a dog-bone is in its plane)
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

  /** The via or stub put down for {@code pad}, as something in the way of another ({@link Diagnosis}). */
  private static Diagnosis.Blocker own(Pad pad) {
    return new Diagnosis.Blocker(
        Diagnosis.Kind.PLANE_VIA, pad == null ? -1 : pad.padId, pad == null ? -1 : pad.netId, pad == null ? "" : pad.name);
  }

  /** The nearest place beside {@code pad} a via of its net may stand, or null. */
  static double[] spot(Pad pad, double r, Legal legal) {
    for (double[] tr : tries(pad, r)) {
      if (legal.test(tr[2], tr[3])) {
        return new double[] {tr[2], tr[3]};
      }
    }
    return null;
  }

  /** The places beside {@code pad} a via is tried at, the nearest first: (gap, ray, x, y). */
  static List<double[]> tries(Pad pad, double r) {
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
    return tries;
  }
}
