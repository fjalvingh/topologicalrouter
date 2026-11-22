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
 * The ways out of an area array for the balls shut in on their own layer, laid before routing.
 *
 * <p>A ball of the second ring (and of any ring that gets no dog-bone via) can leave only between
 * the balls outside it, and a channel between two balls has room for one trace. Which ball gets
 * which channel is a matching, and the negotiation does not solve it: a trace of a neighbour, or
 * one from the outer row that goes sideways first, takes the channel, and the ball stays shut in
 * with its connection open: the one place where finishing a board by hand is hardest. A designer
 * draws these ways out first. So does this: each such ball of a routed net gets a stub from its
 * centre a half step diagonally into a channel on its nearest side and straight out along it, to
 * {@link #BEYOND} pitches past the outer row. Which channel: an assignment of balls to channels
 * with as many balls served as can be, and of those the one that turns the stubs most towards
 * where their nets go ({@code Dogbone.assign}), at most one stub in a channel. Every stub keeps
 * its clearances from everything on the board, the others among them.
 *
 * <p>The stub is a pad of the ball's net on the ball's layer, and a round of the trace's width at
 * its end stands for the ball in its net's connections ({@link Pad#stubEnd}, {@link Pad#boned}):
 * the router routes from there, outside the array. It runs before the dog-bones and the plane
 * vias are placed, since they have more places to choose from: they keep clear of the stubs.
 */
public final class Breakout {
  private Breakout() {}

  /** Of the pitch: how far past the outer row's centres a way out ends. */
  static final double BEYOND = 1.0;

  /** A ball that wants a way out: its index in the array, its lattice place, where its net goes. */
  private record Want(int k, Pad ball, double[] goal, List<Way> ways) {}

  /** A way out: its channel's key, the stub's points, and its cost (how far it turns from the goal). */
  private record Way(long channel, List<double[]> line, int cost) {}

  /**
   * The ways out of the board's area arrays. {@code depth}: the ring from which a ball of a routed
   * net gets a dog-bone via instead (a ball of that ring or deeper gets no way out here). The board
   * returned is a copy with the stubs and their ends as pads, the balls copied with {@link
   * Pad#boned} set; the input is not changed.
   */
  public static Dogbone.Result place(Board board, int depth) {
    Rules rules = board.rules;
    Map<Integer, List<Integer>> nets = board.nets();
    Map<Integer, Pad> byId = new HashMap<>();
    int nextId = 0;
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
      nextId = Math.max(nextId, p.padId + 1);
    }
    boolean local = rules.local();
    double edge = rules.edgeClearanceOrDefault();
    Geometry inEdge = Geo.buffer(board.outline, -edge);
    Geometry margin = null;
    if (!board.margin.isEmpty()) {
      List<Geometry> ms = new ArrayList<>();
      for (Geometry m : board.margin) {
        ms.add(Geo.buffer(m, edge));
      }
      margin = UnaryUnionOp.union(ms);
    }
    Room room = null; // (made when the first array has a ball to serve)
    List<Pad> pads = new ArrayList<>(board.pads);
    Map<Integer, Integer> index = new HashMap<>();
    for (int k = 0; k < pads.size(); k++) {
      index.put(pads.get(k).padId, k);
    }
    List<Dogbone.Bone> bones = new ArrayList<>();
    List<String> said = new ArrayList<>();
    for (Dogbone.Field f : Dogbone.fields(board)) {
      Dogbone.Lattice lat = f.lat();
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
        // where its net goes: the nearest pad of the net that is not of this array
        double[] from = ball.centre();
        double[] goal = null;
        double best = Double.POSITIVE_INFINITY;
        for (int id : nets.get(ball.netId)) {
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
        if (goal == null) {
          continue; // (its net does not leave the array)
        }
        wants.add(new Want(k, ball, goal, ways(f, k, ring, from, goal)));
      }
      if (wants.isEmpty()) {
        continue;
      }
      if (room == null) {
        room = new Room(board);
        room.measure();
      }
      final Room roomF = room;
      final Geometry marginF = margin;
      final int layer = f.layer();
      interface Fits {
        /** The copper of a way out, if it may lie there. */
        Geometry test(Want w, Way way);
      }
      Fits fits =
          (w, way) -> {
            int net = w.ball().netId;
            double[] from = way.line().get(0);
            double half =
                (local ? rules.drawnIn(net, layer, rules.maskAt(from[0], from[1], layer)) : rules.drawn(net))
                    / 2.0;
            Geometry stub = Room.stub(rules, local, net, layer, way.line(), half);
            if (marginF != null && stub.difference(w.ball().shape).intersects(marginF)) {
              return null;
            }
            if (!inEdge.contains(stub) || !roomF.clear(stub, net, layer, rules.clearance(net), false)) {
              return null;
            }
            return stub;
          };

      // the channels each ball may have, as things are before any stub of this part
      Map<Long, Integer> channelIndex = new LinkedHashMap<>();
      List<List<int[]>> edges = new ArrayList<>(); // per want: (channel index, cost)
      List<List<Way>> open = new ArrayList<>(); // per want: its ways that fit, as the edges
      for (Want w : wants) {
        List<int[]> mine = new ArrayList<>();
        List<Way> fit = new ArrayList<>();
        for (Way way : w.ways()) {
          if (fits.test(w, way) != null) {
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
          Geometry got = fits.test(want, way);
          if (got == null) {
            continue;
          }
          List<Polygon> parts = Geo.polygons(got);
          if (parts.size() != 1) {
            continue;
          }
          used[ci] = true;
          Pad ball = want.ball().copy();
          int net = ball.netId;
          double[] at = way.line().get(way.line().size() - 1);
          double r =
              (local ? rules.drawnIn(net, layer, rules.maskAt(at[0], at[1], layer)) : rules.drawn(net))
                  / 2.0;
          Pad stub = new Pad(nextId++, net, parts.get(0), ball.name + "~", Set.of(layer));
          stub.boneOf = ball.padId;
          Pad end = Pad.circle(nextId++, at[0], at[1], r, net, ball.name + ">", Set.of(layer), false);
          end.boneOf = ball.padId;
          end.stubEnd = true;
          ball.boned = end.padId;
          pads.set(index.get(ball.padId), ball);
          pads.add(stub);
          pads.add(end);
          room.addTrack(got, net, layer);
          bones.add(new Dogbone.Bone(ball.padId, stub.padId, end.padId, net, layer, way.line()));
          made++;
          break;
        }
      }
      if (made > 0) {
        said.add(f.comp().reference + " " + made + " of " + wants.size());
      }
    }
    if (bones.isEmpty()) {
      return new Dogbone.Result(board, List.of(), "");
    }
    Board out = board.shallowCopy();
    out.pads = pads;
    return new Dogbone.Result(out, bones, "ways out laid before routing at " + String.join(", ", said));
  }

  /**
   * The ways out of ball {@code k}: on each side of the array it is nearest to, the channel either
   * side of it. A way goes from the ball's centre half a step diagonally into the channel and
   * straight on past the outer row. Its cost is how far it turns from the straight line to {@code
   * goal} (0 straight towards it, 200 straight away), and 1000 for every ring deeper than the
   * second: where two rings want a channel, the outer one has it.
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
        double ux = end[0] - from[0];
        double uy = end[1] - from[1];
        double vx = goal[0] - from[0];
        double vy = goal[1] - from[1];
        double len = Math.hypot(ux, uy) * Math.hypot(vx, vy);
        int cost =
            1000 * Math.max(0, ring - 2)
                + (len > 1e-12 ? (int) Math.round(100.0 * (1.0 - (ux * vx + uy * vy) / len)) : 100);
        // (the channel: its side, and twice its place along the side; a ball's own line out is one too)
        long channel = ((long) side << 32) ^ ((int) Math.round(2 * (di != 0 ? cj : ci)) & 0xffffffffL);
        out.add(new Way(channel, ring == 1 ? List.of(from, end) : List.of(from, lat.point(ci, cj), end), cost));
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
