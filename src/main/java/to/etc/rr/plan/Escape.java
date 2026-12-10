package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import to.etc.rr.Router;
import to.etc.rr.board.Board;
import to.etc.rr.board.Component;
import to.etc.rr.board.Pad;
import to.etc.rr.geom.Geo;
import to.etc.rr.topo.Kernel;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Reach;
import to.etc.rr.topo.Search.Route;
import to.etc.rr.topo.Sites;
import to.etc.rr.topo.TopoState;

/**
 * The way out of an area array for a connection that stays open.
 *
 * <p>A connection is drawn whole or not at all, so a ball whose connection fails anywhere on its
 * way has no trace: and the hardest part of finishing a board by hand is getting out from between
 * the balls. When the routing is done, each ball of an area array (a BGA) that an open connection
 * ends on, and that no trace leaves the array from yet, gets a trace from the ball (or from its
 * dog-bone's via) to a via just outside the array, where there is room for both: the routing by
 * hand starts from that via, on any layer. The trace goes only through gaps that have room for it,
 * so nothing that is routed gives way, and the connection stays open in every count.
 *
 * <p>An escape is a connection of its own in the context ({@link Connection#escapeOf}): one piece,
 * from the ball to the via made for it.
 */
public final class Escape {
  private Escape() {}

  /**
   * Of the straight line from the via to the connection's other end: how much counts beside the
   * length of the escape. Under one, so that the nearest way out wins and of ways about as long the
   * one towards the other end.
   */
  static final double TOWARDS = 0.5;

  /** Places tried for the via of one escape. */
  static final int TRIES = 64;

  /** How many places of a ball may be drawn and found to break a rule before it is given up. */
  static final int DRAWN = 3;

  /**
   * An escape that is in: the open connection it is for, the end of that it starts at (a ball, or
   * its dog-bone's via) and the ball, the net, the escape's own connection, its via and where
   * that stands.
   */
  public record Made(int conn, int pad, int ball, int net, int wire, int via, double[] at) {}

  /** A ball of an open connection that has no way out, and why. */
  public record Left(int conn, int pad, int ball, int net, String why) {}

  /** What {@link #make} did. */
  public record Result(List<Made> made, List<Left> left) {}

  /** An area array: the balls, and what counts as inside it (its balls' hull, a pitch wider). */
  private record Array(Set<Integer> balls, Geometry region) {}

  /** One end of an open connection, as {@code barred} in {@link #make} names it. */
  public static long key(int conn, int pad) {
    return ((long) conn << 32) ^ (pad & 0xffffffffL);
  }

  private static List<Array> arrays(Board board) {
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
    }
    List<Array> out = new ArrayList<>();
    GeometryFactory gf = new GeometryFactory();
    for (Component comp : board.components) {
      List<Pad> balls = new ArrayList<>();
      for (int id : comp.pads) {
        Pad p = byId.get(id);
        if (p != null && !p.isVia && p.layers != null && p.layers.size() == 1) {
          balls.add(p);
        }
      }
      if (balls.size() < Dogbone.LEAST || balls.size() != comp.pads.size() || !Router.array(balls)) {
        continue;
      }
      int n = balls.size();
      Coordinate[] at = new Coordinate[n];
      for (int i = 0; i < n; i++) {
        double[] c = balls.get(i).centre();
        at[i] = new Coordinate(c[0], c[1]);
      }
      double[] nearest = new double[n];
      for (int i = 0; i < n; i++) {
        double best = Double.POSITIVE_INFINITY;
        for (int j = 0; j < n; j++) {
          if (j != i) {
            best = Math.min(best, at[i].distance(at[j]));
          }
        }
        nearest[i] = best;
      }
      Arrays.sort(nearest);
      double pitch = nearest[n / 2];
      Set<Integer> ids = new HashSet<>();
      for (Pad p : balls) {
        ids.add(p.padId);
      }
      out.add(new Array(ids, Geo.buffer(gf.createMultiPointFromCoords(at).convexHull(), pitch)));
    }
    return out;
  }

  /**
   * Gives every ball of an area array that an open connection ends on, and that nothing leaves the
   * array from, its way out. {@code barred}: per end ({@link #key}) the places its way out is not
   * to end at (its trace there broke a rule when it was drawn); an end with {@link #DRAWN} of
   * them gets none. In order of the connections' ids, each one's first end first.
   */
  public static Result make(Context ctx, Map<Long, List<double[]>> barred) {
    List<Made> made = new ArrayList<>();
    List<Left> left = new ArrayList<>();
    boolean gave = false;
    if (ctx.unrouted.isEmpty() || !ctx.vias()) {
      return new Result(made, left);
    }
    Board board = ctx.board;
    List<Array> arrays = arrays(board);
    if (arrays.isEmpty()) {
      return new Result(made, left);
    }
    Map<Integer, Integer> arrayOf = new HashMap<>(); // ball, stub or via of a dog-bone -> its array
    for (int a = 0; a < arrays.size(); a++) {
      for (int ball : arrays.get(a).balls()) {
        arrayOf.put(ball, a);
      }
    }
    Map<Integer, Integer> ballOf = new HashMap<>();
    for (Pad p : board.pads) {
      if (p.boneOf >= 0 && arrayOf.containsKey(p.boneOf)) {
        arrayOf.put(p.padId, arrayOf.get(p.boneOf));
        ballOf.put(p.padId, p.boneOf);
      }
    }
    // What is joined by traces already: pads and vias, per piece of copper.
    Map<Integer, Integer> parent = new HashMap<>();
    for (Connection c : ctx.conns.values()) {
      if (c.layer != null) {
        join(parent, c.src, c.dst);
      }
    }
    for (var e : ballOf.entrySet()) {
      join(parent, e.getKey(), e.getValue());
    }
    List<Set<Integer>> out = new ArrayList<>(); // per array: the pieces that reach outside it
    for (Array array : arrays) {
      Set<Integer> roots = new HashSet<>();
      for (int id : new ArrayList<>(parent.keySet())) {
        double[] c = ctx.padCentre(id);
        if (!array.region().contains(Geo.point(c[0], c[1]))) {
          roots.add(root(parent, id));
        }
      }
      out.add(roots);
    }
    for (Pad p : board.pads) { // a way out laid before the routing (plan.Breakout) is one
      if (p.stubEnd && arrayOf.containsKey(p.padId)) {
        out.get(arrayOf.get(p.padId)).add(root(parent, p.padId));
      }
    }
    Set<Integer> done = new HashSet<>();
    for (int w : new TreeSet<>(ctx.unrouted)) {
      Connection c = ctx.conns.get(w);
      if (c == null || c.parent != null || c.escapeOf != null || c.plane) {
        continue;
      }
      for (int side = 0; side < 2; side++) {
        int end = side == 0 ? c.src : c.dst;
        int other = side == 0 ? c.dst : c.src;
        Integer a = arrayOf.get(end);
        if (a == null || done.contains(end)) {
          continue;
        }
        double[] far = ctx.padCentre(other);
        if (arrays.get(a).region().contains(Geo.point(far[0], far[1]))) {
          continue; // it does not leave the array
        }
        if (parent.containsKey(end) && out.get(a).contains(root(parent, end))) {
          continue; // a trace leaves the array from it already
        }
        int ball = ballOf.getOrDefault(end, end);
        List<double[]> not = barred.getOrDefault(key(w, end), List.of());
        if (not.size() >= DRAWN) {
          left.add(new Left(w, end, ball, c.netId, "its trace out would break a rule"));
          continue;
        }
        done.add(end);
        String[] why = new String[1];
        Connection esc = one(ctx, c, end, other, arrays.get(a).region(), not, why);
        if (esc == null && ctx.options.rescue) {
          // no way out with room: what is in the way gives way, if it can
          esc = giving(ctx, c, end, other, arrays.get(a).region(), not);
          gave |= esc != null;
        }
        if (esc == null && !not.isEmpty()) {
          why[0] = "its trace out would break a rule";
        }
        if (esc == null) {
          left.add(new Left(w, end, ball, c.netId, why[0]));
        } else {
          made.add(new Made(w, end, ball, c.netId, esc.wireId, esc.sites[0], ctx.padCentre(esc.sites[0])));
        }
      }
    }
    if (gave) {
      ctx.rebuildBarrier();
    }
    return new Result(made, left);
  }

  /** How many places {@link #giving} tries for one ball. */
  static final int GIVING = 3;

  /**
   * The escape of {@code c} from {@code end} where no way out has room: the wires on the gates of
   * its cheapest way out that have no room for it are taken out, the escape goes in through gaps
   * with room ({@link #one}), and they are put back wherever they now fit ({@code Ripup.rescue}'s
   * move, with a way out of the array as its goal). Kept if every one of them is in again and no
   * gate is over capacity; otherwise the board is as it was, and the next place is tried, {@link
   * #GIVING} at most. Null if none does.
   */
  private static Connection giving(
      Context ctx, Connection c, int end, int other, Geometry region, List<double[]> not) {
    List<Place> places = places(ctx, c, end, other, region, not, false, new boolean[1]);
    Set<Set<Integer>> tried = new HashSet<>();
    for (Place p : places) {
      if (tried.size() >= GIVING) {
        break;
      }
      if (!fits(ctx, c.netId, p)) {
        continue;
      }
      Route r = p.seen().routeTo(p.tri());
      if (r == null) {
        continue;
      }
      TopoState state = ctx.layers.get(p.layer()).state;
      Set<Integer> move = new TreeSet<>();
      boolean fixed = false;
      for (int g : r.gates()) {
        if (!state.fits(g, c.weight, c.netId)) {
          for (int x : state.gateOrder.get(g).toArray()) {
            Connection in = ctx.conns.get(x);
            int whole = in.whole();
            fixed |= ctx.conns.get(whole).escapeOf != null; // (another ball's way out stays)
            move.add(whole);
          }
        }
      }
      if (move.isEmpty() || fixed || move.size() > Ripup.MOST_MOVED || !tried.add(move)) {
        continue;
      }
      Set<Integer> openBefore = new HashSet<>(ctx.unrouted);
      boolean overBefore = Ripup.overFull(ctx);
      Context.Snapshot before = ctx.snapshot();
      for (int x : move) {
        if (ctx.conns.get(x).routed()) {
          ctx.rip(x);
        }
      }
      Connection esc = one(ctx, c, end, other, region, not, new String[1]);
      boolean ok = esc != null;
      if (ok) {
        List<Integer> back = new ArrayList<>(move);
        back.sort(
            (a, b) -> {
              int d = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
              return d != 0 ? d : Integer.compare(a, b);
            });
        for (int x : back) {
          Connection cx = ctx.conns.get(x);
          if (!Paths.place(ctx, cx, Paths.find(ctx, cx, Paths.how().hardCap(true)), Paths.how().hardCap(true))) {
            ok = false;
            break;
          }
        }
      }
      if (ok && openBefore.containsAll(ctx.unrouted) && (overBefore || !Ripup.overFull(ctx))) {
        return esc;
      }
      if (esc != null) {
        ctx.conns.remove(esc.wireId);
      }
      ctx.restore(before);
    }
    return null;
  }

  private static int root(Map<Integer, Integer> parent, int p) {
    while (parent.computeIfAbsent(p, k -> k) != p) {
      int up = parent.get(parent.get(p));
      parent.put(p, up);
      p = up;
    }
    return p;
  }

  private static void join(Map<Integer, Integer> parent, int a, int b) {
    parent.put(root(parent, a), root(parent, b));
  }

  /** A place for the via: where the search reached it, on which layer, at what score. */
  private record Place(double score, int layer, double x, double y, int tri, Reach seen) {}

  /**
   * The places outside {@code region} where the escape of {@code c} from {@code end} could end, the
   * best first: through gaps with room only ({@code hard}), or through any gap at its price. None of
   * {@code not}. {@code reached[0]}: a way leads out of the array at all.
   */
  private static List<Place> places(
      Context ctx, Connection c, int end, int other, Geometry region, List<double[]> not, boolean hard, boolean[] reached) {
    double[] goal = ctx.padCentre(other);
    double[][] taken = Paths.taken(ctx, List.of());
    List<Place> places = new ArrayList<>();
    org.locationtech.jts.geom.Envelope box = region.getEnvelopeInternal();
    for (Layer layer : ctx.layers) {
      if (!ctx.board.traces(layer.index) || !layer.pmap.padEdges.containsKey(end)) {
        continue;
      }
      Search.Found f =
          Search.search(
              layer.pmap,
              layer.state,
              end,
              other,
              Search.options()
                  .params(ctx.params)
                  .weight(c.weight)
                  .net(c.netId)
                  .reach(true)
                  .target(goal)
                  .through(false)
                  .hardCap(hard));
      Reach seen = f.reach();
      if (seen == null) {
        continue;
      }
      PlanarMap pmap = layer.pmap;
      for (int t = 0; t < pmap.numTriangles && !reached[0]; t++) {
        if (seen.best[t] < Double.POSITIVE_INFINITY) {
          double x = (pmap.vx[pmap.triV[3 * t]] + pmap.vx[pmap.triV[3 * t + 1]] + pmap.vx[pmap.triV[3 * t + 2]]) / 3.0;
          double y = (pmap.vy[pmap.triV[3 * t]] + pmap.vy[pmap.triV[3 * t + 1]] + pmap.vy[pmap.triV[3 * t + 2]]) / 3.0;
          reached[0] = !box.contains(x, y);
        }
      }
      Paths.Points pts =
          Paths.viaPoints(ctx, c.netId, layer.index, seen, goal, Double.POSITIVE_INFINITY, taken, 0.0, 1.0);
      if (pts == null) {
        continue;
      }
      for (int k = 0; k < pts.size(); k++) {
        double x = pts.x()[k];
        double y = pts.y()[k];
        if (region.contains(Geo.point(x, y))) {
          continue;
        }
        boolean barred = false;
        for (double[] q : not) {
          barred |= Geo.hypot(x - q[0], y - q[1]) < 1e-6;
        }
        if (barred) {
          continue;
        }
        places.add(
            new Place(
                pts.cost()[k] + TOWARDS * Geo.hypot(x - goal[0], y - goal[1]),
                layer.index,
                x,
                y,
                pts.tri()[k],
                seen));
      }
    }
    places.sort(
        (p, q) -> {
          int s = Double.compare(p.score(), q.score());
          if (s == 0) {
            s = Integer.compare(p.layer(), q.layer());
          }
          if (s == 0) {
            s = Double.compare(p.x(), q.x());
          }
          return s != 0 ? s : Double.compare(p.y(), q.y());
        });
    return places;
  }

  /**
   * The escape of connection {@code c} from its end {@code end}: the cheapest way, through gaps
   * with room only, to a place outside {@code region} where a via fits, and that is none of {@code
   * not}. Null, with the reason in {@code why[0]}, if there is none.
   */
  private static Connection one(
      Context ctx, Connection c, int end, int other, Geometry region, List<double[]> not, String[] why) {
    boolean[] out = new boolean[1]; // a way with room leads out of the array
    List<Place> places = places(ctx, c, end, other, region, not, true, out);
    boolean reached = out[0];
    if (places.isEmpty()) {
      why[0] =
          reached
              ? "its trace gets out, but reaches no place where a via may stand"
              : "no way out through gaps with room";
      return null;
    }
    int id = ctx.nextWire;
    Connection esc = new Connection(id, c.netId, end, other);
    esc.weight = c.weight;
    esc.escapeOf = c.wireId;
    ctx.nextWire = id + 1; // (its piece takes the next)
    int tried = 0;
    List<Context.Refusal> asked = ctx.refusals;
    List<Context.Refusal> said = new ArrayList<>();
    ctx.refusals = said;
    try {
      for (Place p : places) {
        if (tried >= TRIES) {
          break;
        }
        if (!fits(ctx, c.netId, p)) {
          continue;
        }
        Route r = p.seen().routeTo(p.tri());
        if (r == null) {
          continue; // that way crosses a gate twice: it cannot be put in
        }
        tried++;
        r.layer = p.layer();
        Plan part = Plan.onOneLayer(r);
        List<Plan.Joint> joints = new ArrayList<>(part.joints);
        joints.add(Plan.Joint.via(p.x(), p.y()));
        if (ctx.commit(esc, new Plan(part.routes, joints, r.cost, null))) {
          double[] a = ctx.padCentre(end);
          double[] b = ctx.padCentre(esc.sites[0]);
          esc.airLen = Geo.hypot(a[0] - b[0], a[1] - b[1]);
          ctx.conns.put(id, esc);
          return esc;
        }
      }
    } finally {
      ctx.refusals = asked;
    }
    ctx.nextWire = id;
    // (the reason given most often, the first of those)
    Map<String, Integer> count = new java.util.LinkedHashMap<>();
    for (Context.Refusal r : said) {
      count.merge(r.why(), 1, Integer::sum);
    }
    String most = null;
    for (var e : count.entrySet()) {
      if (most == null || e.getValue() > count.get(most)) {
        most = e.getKey();
      }
    }
    why[0] =
        most == null
            ? "its trace gets out, but none of the " + places.size() + " places it reaches has room for a via on every layer"
            : "its trace gets out, but its via fits at none of the " + tried + " places tried: " + most;
    return null;
  }

  /** Whether a via at the place has room on the other layers traces run on as well. */
  private static boolean fits(Context ctx, int net, Place p) {
    return fits(ctx, net, p.layer(), p.x(), p.y());
  }

  /** Whether a via at (x, y), reached on layer {@code on}, has room on the other layers traces run on. */
  static boolean fits(Context ctx, int net, int on, double x, double y) {
    for (Layer layer : ctx.layers) {
      if (layer.index == on || !ctx.board.traces(layer.index)) {
        continue;
      }
      PlanarMap pmap = layer.pmap;
      int t = Paths.locate(pmap, x, y);
      if (t < 0
          || !Kernel.rooms(
              pmap.triV,
              pmap.vx,
              pmap.vy,
              layer.state.corner,
              pmap.pitch,
              Sites.keepOff(ctx.board.rules, net),
              Sites.MIN_ROOM * Sites.SITE_RADIUS,
              new int[] {t},
              new double[] {x},
              new double[] {y})[0]) {
        return false;
      }
    }
    return true;
  }

  /** Takes the escapes of {@code made} out again: the routing as {@code before} has it. */
  public static void undo(Context ctx, Context.Snapshot before, List<Made> made) {
    for (Made m : made) {
      ctx.conns.remove(m.wire());
    }
    ctx.restore(before);
  }
}
