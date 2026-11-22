package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/**
 * The ways out of an area array, laid before routing: for the balls that leave on their own layer
 * ({@link #place}), and on the far layer for the balls that leave through a dog-bone via ({@link
 * #back}).
 *
 * <p>A ball of the second ring (and of any ring that gets no dog-bone via) can leave only between
 * the balls outside it, and a channel between two balls has room for one trace. Which ball gets
 * which channel is a matching, and the negotiation does not solve it: a trace of a neighbour, or
 * one from the outer row that goes sideways first, takes the channel, and the ball stays shut in
 * with its connection open: the one place where finishing a board by hand is hardest. A designer
 * draws these ways out first. So does this: each such ball of a routed net gets a stub from its
 * centre a half step diagonally into a channel on its nearest side and straight out along it, to
 * {@link #BEYOND} pitches past the outer row; a ball of the outer row gets one straight out to the
 * same line. Which channel: an assignment of balls to channels with as many balls served as can
 * be, and of those the one that turns the stubs most towards where their nets go ({@code
 * Dogbone.assign}), at most one stub in a channel. Every stub keeps its clearances from everything
 * on the board, the others among them.
 *
 * <p>A deeper ball leaves through its dog-bone's via, and on the far layer the same holds between
 * the vias: they stand in the gaps of the balls' lattice, a pitch apart, and between two columns of
 * them one trace passes. Its way out there is a stub from the via a half step diagonally into the
 * channel between two columns (or rows) of vias and straight out past the array, towards the
 * nearer edge of the two; again one stub to a channel, by the same assignment.
 *
 * <p>The stub is a pad of the net on its layer, and a round of the trace's width at its end stands
 * for the ball (or the via) in its net's connections ({@link Pad#stubEnd}, {@link Pad#boned}): the
 * router routes from there, outside the array. The ways out on the balls' layer are laid before the
 * dog-bones and the plane vias are placed, since they have more places to choose from; those on
 * the far layer after the dog-bones (whose vias they start from) and before the plane vias.
 */
public final class Breakout {
  private Breakout() {}

  /** Of the pitch: how far past the outer row's centres a way out ends. */
  static final double BEYOND = 1.0;

  /** A pad that wants a way out: the ball (or the via that stands for it), and its ways. */
  private record Want(Pad from, List<Way> ways) {}

  /** A way out: its channel's key, the stub's points, and its cost (how far it turns from the goal). */
  private record Way(long channel, List<double[]> line, int cost) {}

  /** What laying ways out works on: the board's pads as they come to be, and the room there is. */
  private static final class Work {
    final Board board;
    final Rules rules;
    final boolean local;
    final Geometry inEdge;
    final Geometry margin;
    final List<Pad> pads;
    final Map<Integer, Integer> index = new HashMap<>();
    final List<Dogbone.Bone> bones = new ArrayList<>();
    final List<String> said = new ArrayList<>();
    Room room; // (made when the first array has a ball to serve)
    int nextId;

    Work(Board board) {
      this.board = board;
      this.rules = board.rules;
      this.local = rules.local();
      double edge = rules.edgeClearanceOrDefault();
      this.inEdge = Geo.buffer(board.outline, -edge);
      Geometry m = null;
      if (!board.margin.isEmpty()) {
        List<Geometry> ms = new ArrayList<>();
        for (Geometry g : board.margin) {
          ms.add(Geo.buffer(g, edge));
        }
        m = UnaryUnionOp.union(ms);
      }
      this.margin = m;
      this.pads = new ArrayList<>(board.pads);
      for (int k = 0; k < pads.size(); k++) {
        index.put(pads.get(k).padId, k);
        nextId = Math.max(nextId, pads.get(k).padId + 1);
      }
    }

    /** The copper of a way out on {@code layer}, if it may lie there. */
    Geometry fits(Want w, Way way, int layer) {
      int net = w.from().netId;
      double[] from = way.line().get(0);
      double half =
          (local ? rules.drawnIn(net, layer, rules.maskAt(from[0], from[1], layer)) : rules.drawn(net)) / 2.0;
      Geometry stub = Room.stub(rules, local, net, layer, way.line(), half);
      if (margin != null && stub.difference(w.from().shape).intersects(margin)) {
        return null;
      }
      if (!inEdge.contains(stub) || !room.clear(stub, net, layer, rules.clearance(net), false)) {
        return null;
      }
      return stub;
    }

    /**
     * Lays the ways out of {@code wants} on {@code layer}: which pad gets which channel by the
     * assignment, each stub with its clearances from all that is there by then. Returns how many
     * were laid.
     */
    int lay(List<Want> wants, int layer) {
      if (wants.isEmpty()) {
        return 0;
      }
      if (room == null) {
        room = new Room(board);
        room.measure();
      }
      // the channels each pad may have, as things are before any stub of this part
      Map<Long, Integer> channelIndex = new LinkedHashMap<>();
      List<List<int[]>> edges = new ArrayList<>(); // per want: (channel index, cost)
      List<List<Way>> open = new ArrayList<>(); // per want: its ways that fit, as the edges
      for (Want w : wants) {
        List<int[]> mine = new ArrayList<>();
        List<Way> fit = new ArrayList<>();
        for (Way way : w.ways()) {
          if (fits(w, way, layer) != null) {
            Integer ci = channelIndex.get(way.channel());
            if (ci == null) {
              ci = channelIndex.size();
              channelIndex.put(way.channel(), ci);
            }
            mine.add(new int[] {ci, way.cost()});
            fit.add(way);
          }
        }
        edges.add(mine);
        open.add(fit);
      }
      int[] match = Dogbone.assign(edges, channelIndex.size());
      int made = 0;
      boolean[] used = new boolean[channelIndex.size()];
      for (int w = 0; w < wants.size(); w++) {
        Want want = wants.get(w);
        // its channel by the assignment, else (shut since by another stub) another free one
        List<Integer> order = new ArrayList<>();
        for (int e = 0; e < edges.get(w).size(); e++) {
          if (edges.get(w).get(e)[0] == match[w]) {
            order.add(0, e);
          } else {
            order.add(e);
          }
        }
        for (int e : order) {
          int ci = edges.get(w).get(e)[0];
          if (used[ci] || (ci != match[w] && taken(match, ci, w))) {
            continue;
          }
          Way way = open.get(w).get(e);
          Geometry got = fits(want, way, layer);
          if (got == null) {
            continue;
          }
          List<Polygon> parts = Geo.polygons(got);
          if (parts.size() != 1) {
            continue;
          }
          used[ci] = true;
          Pad from = pads.get(index.get(want.from().padId)).copy();
          int net = from.netId;
          double[] at = way.line().get(way.line().size() - 1);
          double r =
              (local ? rules.drawnIn(net, layer, rules.maskAt(at[0], at[1], layer)) : rules.drawn(net)) / 2.0;
          Pad stub = new Pad(nextId++, net, parts.get(0), from.name + "~", Set.of(layer));
          stub.boneOf = from.padId;
          Pad end = Pad.circle(nextId++, at[0], at[1], r, net, from.name + ">", Set.of(layer), false);
          end.boneOf = from.padId;
          end.stubEnd = true;
          from.boned = end.padId;
          pads.set(index.get(from.padId), from);
          pads.add(stub);
          pads.add(end);
          room.addTrack(got, net, layer);
          bones.add(new Dogbone.Bone(from.padId, stub.padId, end.padId, net, layer, way.line()));
          made++;
          break;
        }
      }
      return made;
    }

    Dogbone.Result result(String what) {
      if (bones.isEmpty()) {
        return new Dogbone.Result(board, List.of(), "");
      }
      Board out = board.shallowCopy();
      out.pads = pads;
      return new Dogbone.Result(out, bones, what + " " + String.join(", ", said));
    }
  }

  /** Where a net goes from {@code from}: its nearest pad that is not of the array; null if none. */
  private static double[] goal(Map<Integer, Pad> byId, List<Integer> net, Set<Integer> own, double[] from) {
    double[] goal = null;
    double best = Double.POSITIVE_INFINITY;
    for (int id : net) {
      Pad p = byId.get(id);
      if (p == null || own.contains(id)) {
        continue;
      }
      double[] c = p.centre();
      double d = Math.hypot(c[0] - from[0], c[1] - from[1]);
      if (d < best) {
        best = d;
        goal = c;
      }
    }
    return goal;
  }

  /**
   * The ways out of the board's area arrays on the balls' own layer. {@code depth}: the ring from
   * which a ball of a routed net gets a dog-bone via instead (a ball of that ring or deeper gets no
   * way out here). The board returned is a copy with the stubs and their ends as pads, the balls
   * copied with {@link Pad#boned} set; the input is not changed.
   */
  public static Dogbone.Result place(Board board, int depth) {
    Map<Integer, List<Integer>> nets = board.nets();
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
    }
    Work work = new Work(board);
    for (Dogbone.Field f : Dogbone.fields(board)) {
      Set<Integer> own = Set.copyOf(f.comp().pads);
      List<Want> wants = new ArrayList<>();
      for (int k = 0; k < f.balls().size(); k++) {
        Pad ball = f.balls().get(k);
        int ring = f.ring(k);
        if (ball.netId < 0
            || ball.boned >= 0
            || board.planeNets.contains(ball.netId)
            || !nets.containsKey(ball.netId)
            || ring >= depth) {
          continue;
        }
        double[] from = ball.centre();
        double[] goal = goal(byId, nets.get(ball.netId), own, from);
        if (goal == null) {
          continue; // (its net does not leave the array)
        }
        wants.add(new Want(ball, ways(f, k, ring, from, goal)));
      }
      int made = work.lay(wants, f.layer());
      if (made > 0) {
        work.said.add(f.comp().reference + " " + made + " of " + wants.size());
      }
    }
    return work.result("ways out laid before routing at");
  }

  /**
   * The ways out on the far layer for the balls of the board's area arrays that leave through a
   * dog-bone's via (to be called once those are placed): from each via of a routed net whose net
   * goes outside the array. The far layer: the last layer traces run on that is not the balls'.
   * The board returned is a copy with the stubs and their ends as pads, the vias copied with {@link
   * Pad#boned} set; the input is not changed.
   */
  public static Dogbone.Result back(Board board) {
    Map<Integer, List<Integer>> nets = board.nets();
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
    }
    Work work = new Work(board);
    for (Dogbone.Field f : Dogbone.fields(board)) {
      int layer = -1;
      for (int l = 0; l < board.layers.size(); l++) {
        if (l != f.layer() && board.traces(l)) {
          layer = l;
        }
      }
      if (layer < 0) {
        continue;
      }
      Dogbone.Lattice lat = f.lat();
      Set<Integer> own = Set.copyOf(f.comp().pads);
      List<Want> wants = new ArrayList<>();
      for (int k = 0; k < f.balls().size(); k++) {
        Pad ball = f.balls().get(k);
        Pad via = ball.boned >= 0 ? byId.get(ball.boned) : null;
        if (via == null
            || !via.isVia
            || via.boned >= 0
            || board.planeNets.contains(ball.netId)
            || !nets.containsKey(ball.netId)) {
          continue;
        }
        double[] from = via.centre();
        double[] goal = goal(byId, nets.get(ball.netId), own, from);
        if (goal == null || within(f, byId, nets.get(ball.netId), ball)) {
          continue;
        }
        // where the via stands in the lattice: in one of the four gaps round its ball
        int i = lat.at()[k][0];
        int j = lat.at()[k][1];
        double vi = Double.NaN;
        double vj = Double.NaN;
        for (int a = -1; a <= 1; a += 2) {
          for (int b = -1; b <= 1; b += 2) {
            double[] p = lat.point(i + 0.5 * a, j + 0.5 * b);
            if (Math.hypot(p[0] - from[0], p[1] - from[1]) < 0.05 * lat.pitch()) {
              vi = i + 0.5 * a;
              vj = j + 0.5 * b;
            }
          }
        }
        if (Double.isNaN(vi)) {
          continue; // (not in a gap of the lattice)
        }
        wants.add(new Want(via, backWays(f, vi, vj, from, goal)));
      }
      int made = work.lay(wants, layer);
      if (made > 0) {
        work.said.add(f.comp().reference + " " + made + " of " + wants.size());
      }
    }
    return work.result("ways out from the dog-bone vias laid before routing at");
  }

  /**
   * Whether a net has more to join inside the array than {@code ball}: another ball of the part, or
   * a pad of another part under it (a capacitor on the far side). Such a net is joined from its
   * via where it stands; a way out would send each of those connections out of the array and
   * back in.
   */
  private static boolean within(Dogbone.Field f, Map<Integer, Pad> byId, List<Integer> net, Pad ball) {
    Dogbone.Lattice lat = f.lat();
    for (int id : net) {
      Pad p = byId.get(id);
      if (p == null || p == ball || p.boneOf >= 0 || p.isVia) {
        continue;
      }
      double[] c = p.centre();
      double dx = c[0] - lat.x0();
      double dy = c[1] - lat.y0();
      double i = (dx * lat.cos() + dy * lat.sin()) / lat.pitch();
      double j = (-dx * lat.sin() + dy * lat.cos()) / lat.pitch();
      if (i > f.imin() - 0.5 && i < f.imax() + 0.5 && j > f.jmin() - 0.5 && j < f.jmax() + 0.5) {
        return true;
      }
    }
    return false;
  }

  /** How far a stub from {@code from} to {@code end} turns from the line to {@code goal}: 0 to 200. */
  private static int turn(double[] from, double[] end, double[] goal) {
    double ux = end[0] - from[0];
    double uy = end[1] - from[1];
    double vx = goal[0] - from[0];
    double vy = goal[1] - from[1];
    double len = Math.hypot(ux, uy) * Math.hypot(vx, vy);
    return len > 1e-12 ? (int) Math.round(100.0 * (1.0 - (ux * vx + uy * vy) / len)) : 100;
  }

  /**
   * The ways out of ball {@code k}: on each side of the array it is nearest to, the channel either
   * side of it. A way goes from the ball's centre half a step diagonally into the channel and
   * straight on past the outer row; from a ball of the outer row, straight out. Its cost is how
   * far it turns from the straight line to {@code goal} (0 straight towards it, 200 straight
   * away), and 1000 for every ring deeper than the second: where two rings want a channel, the
   * outer one has it.
   */
  private static List<Way> ways(Dogbone.Field f, int k, int ring, double[] from, double[] goal) {
    Dogbone.Lattice lat = f.lat();
    int i = lat.at()[k][0];
    int j = lat.at()[k][1];
    int[] off = {i - f.imin(), f.imax() - i, j - f.jmin(), f.jmax() - j};
    int least = Math.min(Math.min(off[0], off[1]), Math.min(off[2], off[3]));
    List<Way> out = new ArrayList<>();
    for (int side = 0; side < 4; side++) {
      if (off[side] != least) {
        continue;
      }
      // the side's outward step (di, dj) and the lattice coordinate where the stub ends
      int di = side == 0 ? -1 : side == 1 ? 1 : 0;
      int dj = side == 2 ? -1 : side == 3 ? 1 : 0;
      // (a ball of the outer row goes straight out; a deeper one into the channel either side)
      for (int s = ring == 1 ? 0 : -1; s <= (ring == 1 ? 0 : 1); s += 2) {
        double ci = di != 0 ? i + 0.5 * di : i + 0.5 * s; // the channel's first point
        double cj = dj != 0 ? j + 0.5 * dj : j + 0.5 * s;
        double ei = di < 0 ? f.imin() - BEYOND : di > 0 ? f.imax() + BEYOND : ci;
        double ej = dj < 0 ? f.jmin() - BEYOND : dj > 0 ? f.jmax() + BEYOND : cj;
        double[] end = lat.point(ei, ej);
        int cost = 1000 * Math.max(0, ring - 2) + turn(from, end, goal);
        // (the channel: its side, and twice its place along the side; a ball's own line out is one too)
        long channel = ((long) side << 32) ^ ((int) Math.round(2 * (di != 0 ? cj : ci)) & 0xffffffffL);
        out.add(new Way(channel, ring == 1 ? List.of(from, end) : List.of(from, lat.point(ci, cj), end), cost));
      }
    }
    return out;
  }

  /**
   * The ways out of a via at the lattice place ({@code vi}, {@code vj}) (a gap of the balls'
   * lattice: both half numbers) on the far layer: along each axis towards the nearer edge of the
   * array, in the channel either side of the via's own row of gaps. A way goes from the via half a
   * step diagonally into the channel and straight on to {@link #BEYOND} past the outer row of
   * balls. Its cost: how far it turns from the line to {@code goal}, and 10 for every pitch of its
   * length (a short way out before a long one).
   */
  private static List<Way> backWays(Dogbone.Field f, double vi, double vj, double[] from, double[] goal) {
    Dogbone.Lattice lat = f.lat();
    double[] off = {vi - f.imin(), f.imax() - vi, vj - f.jmin(), f.jmax() - vj};
    List<Way> out = new ArrayList<>();
    for (int side = 0; side < 4; side++) {
      // (of the two sides an axis ends at, the nearer; both if the via stands midway)
      if (off[side] > off[side ^ 1] + 1e-9) {
        continue;
      }
      int di = side == 0 ? -1 : side == 1 ? 1 : 0;
      int dj = side == 2 ? -1 : side == 3 ? 1 : 0;
      for (int s = -1; s <= 1; s += 2) {
        // the channel: the line of whole numbers half a step to either side of the via
        double ci = di != 0 ? vi + 0.5 * di : vi + 0.5 * s;
        double cj = dj != 0 ? vj + 0.5 * dj : vj + 0.5 * s;
        double ei = di < 0 ? f.imin() - BEYOND : di > 0 ? f.imax() + BEYOND : ci;
        double ej = dj < 0 ? f.jmin() - BEYOND : dj > 0 ? f.jmax() + BEYOND : cj;
        double[] end = lat.point(ei, ej);
        int cost = turn(from, end, goal) + (int) Math.round(10.0 * (off[side] + BEYOND));
        // (a channel of the far layer: its side, and twice its place along the side)
        long channel = ((long) (4 + side) << 32) ^ ((int) Math.round(2 * (di != 0 ? cj : ci)) & 0xffffffffL);
        out.add(new Way(channel, List.of(from, lat.point(ci, cj), end), cost));
      }
    }
    return out;
  }

  /** Whether another want than {@code w} has channel {@code ci} by the assignment. */
  private static boolean taken(int[] match, int ci, int w) {
    for (int k = 0; k < match.length; k++) {
      if (k != w && match[k] == ci) {
        return true;
      }
    }
    return false;
  }
}
