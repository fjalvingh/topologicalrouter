package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.union.UnaryUnionOp;
import to.etc.weaveengine.Router;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Component;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/**
 * Dog-bone fanout of area arrays (a BGA's balls), before routing.
 *
 * <p>Between four balls of an array there is room for a via (at 1.0 mm pitch, a 0.45 mm via keeps
 * 0.23 mm from 0.5 mm balls). The balls of the outer rings leave on their own layer, between the
 * balls outside them; a ball deeper in can only leave through a via, and a ball of a net that has a
 * plane only joins it through one. A router that looks for room for a via beside each ball as it
 * goes finds the gaps taken by the traces of the balls before it; a designer puts the vias in
 * first, one in a gap beside each ball that needs one, and routes from them. So does this: each
 * ball of the array {@link #DEPTH} or more rings deep whose net is routed, and each ball of a plane
 * net its plane does not reach on the ball's own layer, gets a via in one of the four gaps round it
 * (for a plane net, only where the via lands in its plane), joined to the ball by a straight
 * stub. Which gap: an assignment of balls to gaps of the least cost, the gap away from the
 * middle of the array cheapest (so that the vias of each quarter leave channels between them
 * towards its edge), at most one via in a gap. Every via and stub keeps its clearances from
 * everything else on the board, the others of its kind among them.
 *
 * <p>The stub is a pad of the ball's net on the ball's layer (it touches both, so ball, stub and
 * via are one piece of copper), and the via stands for the ball in its net's connections ({@link
 * Pad#boned}, {@link Pad#terminal}): the router routes from the via, on any layer. A dog-bone of a
 * routed net that no trace ends at is left off the board when the routing is done.
 */
public final class Dogbone {
  /** Rings from the edge of an array that leave on their own layer: from this one on, a via. */
  public static final int DEPTH = 3;

  /** Pads an area array has at least. */
  public static final int LEAST = 16;

  /** Of the pitch: how far a ball may be from its place on the lattice. */
  static final double OFF_LATTICE = 0.1;

  private Dogbone() {}

  /**
   * A dog-bone: the ball, the stub's and the via's pad ids, the net, the stub's layer and points,
   * and the width the stub is at most (infinite: its net's width where it lies).
   */
  public record Bone(int ball, int stub, int via, int net, int layer, List<double[]> line, double cap) {
    public Bone(int ball, int stub, int via, int net, int layer, List<double[]> line) {
      this(ball, stub, via, net, layer, line, Double.POSITIVE_INFINITY);
    }
  }

  /** The board with the dog-bones as pads (the input as it was if none), them, and what was done. */
  public record Result(Board board, List<Bone> bones, String said) {}

  /** The lattice of an array: its pitch, its turn, the place of its ball 0, and each ball's (i, j). */
  record Lattice(double pitch, double cos, double sin, double x0, double y0, int[][] at) {
    double[] point(double i, double j) {
      double u = i * pitch;
      double v = j * pitch;
      return new double[] {x0 + u * cos - v * sin, y0 + u * sin + v * cos};
    }
  }

  /**
   * The lattice the pads lie on: the median distance to the nearest other is the pitch, the turn is
   * the mean direction of those nearest neighbours (a quarter turn is no turn). Null if a pad is
   * not on it or two share a place (a staggered array).
   */
  static Lattice lattice(List<Pad> pads) {
    int n = pads.size();
    double[][] c = new double[n][];
    for (int k = 0; k < n; k++) {
      c[k] = pads.get(k).centre();
    }
    double[] nearest = new double[n];
    int[] which = new int[n];
    for (int k = 0; k < n; k++) {
      double best = Double.POSITIVE_INFINITY;
      for (int m = 0; m < n; m++) {
        double d = Math.hypot(c[m][0] - c[k][0], c[m][1] - c[k][1]);
        if (m != k && d < best) {
          best = d;
          which[k] = m;
        }
      }
      nearest[k] = best;
    }
    double[] sorted = nearest.clone();
    Arrays.sort(sorted);
    double pitch = sorted[n / 2];
    if (!(pitch > 1e-6)) {
      return null;
    }
    double sc = 0.0;
    double ss = 0.0;
    for (int k = 0; k < n; k++) {
      if (Math.abs(nearest[k] - pitch) < 0.2 * pitch) {
        double a = Math.atan2(c[which[k]][1] - c[k][1], c[which[k]][0] - c[k][0]);
        sc += Math.cos(4 * a);
        ss += Math.sin(4 * a);
      }
    }
    double turn = Math.atan2(ss, sc) / 4.0;
    double cos = Math.cos(turn);
    double sin = Math.sin(turn);
    // (a turn within a hair of none is none: the lattice of an unturned part stays exact)
    if (Math.abs(sin) < 1e-9) {
      cos = 1.0;
      sin = 0.0;
    }
    int[][] at = new int[n][];
    Map<Long, Integer> taken = new HashMap<>();
    for (int k = 0; k < n; k++) {
      double dx = c[k][0] - c[0][0];
      double dy = c[k][1] - c[0][1];
      double u = (dx * cos + dy * sin) / pitch;
      double v = (-dx * sin + dy * cos) / pitch;
      long i = Math.round(u);
      long j = Math.round(v);
      if (Math.abs(u - i) > OFF_LATTICE || Math.abs(v - j) > OFF_LATTICE) {
        return null;
      }
      if (taken.put(key((int) i, (int) j), k) != null) {
        return null;
      }
      at[k] = new int[] {(int) i, (int) j};
    }
    return new Lattice(pitch, cos, sin, c[0][0], c[0][1], at);
  }

  /**
   * On ({@code -Dwe.arrayMarks=false} off): an array part's pads without a net that are not on the
   * lattice of its other pads are no balls, and do not keep the part from being an array ({@link
   * #withoutMarks}).
   */
  static final boolean MARKS = !"false".equals(System.getProperty("we.arrayMarks"));

  /**
   * The balls among the pads of a part that are not all on one lattice: the pads with a net, where
   * those are an array on a lattice, and the pads without one that lie on a free place of it (a
   * ball nothing is joined to). What is left out is copper of the footprint that is no ball; it
   * stays a pad of the board, kept clear of as any other. Null if the pads with a net are no
   * lattice either (a staggered array), or all have a net. (ulx3s, 2026-12-02: its BGA-381
   * footprint has eight thin copper strokes without a net at its four corners, two to a place;
   * they kept the whole part from being an array, so it got no dog-bone, no way out and no power
   * balls, and 92 of the board's 479 connections stayed open at it.)
   */
  static List<Pad> withoutMarks(List<Pad> pads) {
    List<Pad> netted = new ArrayList<>();
    for (Pad p : pads) {
      if (p.netId >= 0) {
        netted.add(p);
      }
    }
    if (netted.size() < LEAST || netted.size() == pads.size() || !Router.array(netted)) {
      return null;
    }
    Lattice lat = lattice(netted);
    if (lat == null) {
      return null;
    }
    Set<Long> taken = new HashSet<>();
    for (int[] ij : lat.at()) {
      taken.add(key(ij[0], ij[1]));
    }
    List<Pad> out = new ArrayList<>();
    for (Pad p : pads) {
      if (p.netId >= 0) {
        out.add(p);
        continue;
      }
      double[] c = p.centre();
      double dx = c[0] - lat.x0();
      double dy = c[1] - lat.y0();
      double u = (dx * lat.cos() + dy * lat.sin()) / lat.pitch();
      double v = (-dx * lat.sin() + dy * lat.cos()) / lat.pitch();
      long i = Math.round(u);
      long j = Math.round(v);
      if (Math.abs(u - i) <= OFF_LATTICE && Math.abs(v - j) <= OFF_LATTICE && taken.add(key((int) i, (int) j))) {
        out.add(p);
      }
    }
    return out;
  }

  private static long key(int i, int j) {
    return ((long) i << 32) ^ (j & 0xffffffffL);
  }

  /**
   * An area array of the board: the part, its balls, the layer they are on, their lattice and its
   * extent.
   */
  record Field(
      Component comp, List<Pad> balls, int layer, Lattice lat, int imin, int imax, int jmin, int jmax) {
    /** The ring ball {@code k} is in: 1 the outer row, counted by the lattice's extent. */
    int ring(int k) {
      int i = lat.at()[k][0];
      int j = lat.at()[k][1];
      return 1 + Math.min(Math.min(i - imin, imax - i), Math.min(j - jmin, jmax - j));
    }
  }

  /**
   * The area arrays of the board: the parts whose pads are all on one layer, at least {@link
   * #LEAST} of them, an array ({@code Router.array}) and on a lattice. Pads without a net that
   * are not on the lattice of the others are left out ({@link #withoutMarks}).
   */
  static List<Field> fields(Board board) {
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
    }
    List<Field> out = new ArrayList<>();
    for (Component comp : board.components) {
      List<Pad> balls = new ArrayList<>();
      for (int id : comp.pads) {
        Pad p = byId.get(id);
        if (p != null && !p.isVia && p.layers != null && p.layers.size() == 1) {
          balls.add(p);
        }
      }
      if (balls.size() < LEAST || balls.size() != comp.pads.size() || !Router.array(balls)) {
        continue;
      }
      int layer = balls.get(0).layers.iterator().next();
      boolean oneLayer = true;
      for (Pad p : balls) {
        oneLayer &= p.layers.contains(layer);
      }
      Lattice lat = oneLayer ? lattice(balls) : null;
      if (lat == null && oneLayer && MARKS) {
        List<Pad> kept = withoutMarks(balls);
        if (kept != null) {
          balls = kept;
          lat = lattice(balls);
        }
      }
      if (lat == null) {
        continue;
      }
      int imin = Integer.MAX_VALUE;
      int imax = Integer.MIN_VALUE;
      int jmin = Integer.MAX_VALUE;
      int jmax = Integer.MIN_VALUE;
      for (int[] ij : lat.at()) {
        imin = Math.min(imin, ij[0]);
        imax = Math.max(imax, ij[0]);
        jmin = Math.min(jmin, ij[1]);
        jmax = Math.max(jmax, ij[1]);
      }
      out.add(new Field(comp, balls, layer, lat, imin, imax, jmin, jmax));
    }
    return out;
  }

  /** A ball that wants a via, and the gaps where one may stand with their costs. */
  private record Want(Pad ball, int layer, boolean plane, int depth, List<int[]> gaps) {}

  /**
   * The dog-bones of the board's area arrays ({@code depth}: from which ring on a ball of a routed
   * net gets one). The board returned is a copy with them as pads, the balls copied with {@link
   * Pad#boned} set; the input is not changed.
   */
  public static Result place(Board board, int depth) {
    Rules rules = board.rules;
    int nlayers = board.layers.size();
    if (nlayers < 2 || !(rules.viaDiameter > 0)) {
      return new Result(board, List.of(), "");
    }
    Map<Integer, Pad> byId = new HashMap<>();
    int nextId = 0;
    for (Pad p : board.pads) {
      byId.put(p.padId, p);
      nextId = Math.max(nextId, p.padId + 1);
    }
    Set<Integer> routed = board.nets().keySet();
    // A ball's via is the board's smallest (the default), whatever its net's class asks: it carries
    // what the ball does, and its stub is no wider than the ball; a class's larger via takes the
    // channels between the balls from the traces leaving the array (the mainboard, 2026-11-23: with
    // the classes' 0.6 mm vias under U1, 382 open over the eight variants; all at 0.45, 353).
    double r = rules.viaDiameter / 2.0;
    boolean local = rules.local();
    double edge = rules.edgeClearanceOrDefault();
    Map<Double, Geometry> insideVias = new HashMap<>();
    java.util.function.DoubleFunction<Geometry> insideOf =
        rad -> insideVias.computeIfAbsent(rad, k -> Room.viaCentres(board, k, edge));
    Geometry inEdge = Geo.buffer(board.outline, -edge);
    Geometry margin = null;
    if (!board.margin.isEmpty()) {
      List<Geometry> ms = new ArrayList<>();
      for (Geometry m : board.margin) {
        ms.add(Geo.buffer(m, edge));
      }
      margin = UnaryUnionOp.union(ms);
    }
    // a plane's outline drawn in by a via's radius: where a via of its net lands in it
    Map<Integer, List<Pour>> inner = new TreeMap<>();
    for (Pour pour : board.pours) {
      inner.computeIfAbsent(pour.net(), k -> new ArrayList<>())
          .add(new Pour(pour.net(), pour.layer(), Geo.buffer(pour.outline(), -r)));
    }
    Room room = new Room(board);
    room.measure();
    for (int net : routed) {
      room.widest = Math.max(room.widest, room.keepOf(net));
    }

    List<Pad> pads = new ArrayList<>(board.pads);
    Map<Integer, Integer> index = new HashMap<>();
    for (int k = 0; k < pads.size(); k++) {
      index.put(pads.get(k).padId, k);
    }
    List<Bone> bones = new ArrayList<>();
    List<String> said = new ArrayList<>();
    for (Field f : fields(board)) {
      Component comp = f.comp();
      List<Pad> balls = f.balls();
      int layer = f.layer();
      Lattice lat = f.lat();
      int imin = f.imin();
      int imax = f.imax();
      int jmin = f.jmin();
      int jmax = f.jmax();
      double ci = (imin + imax) / 2.0;
      double cj = (jmin + jmax) / 2.0;

      List<Want> wants = new ArrayList<>();
      for (int k = 0; k < balls.size(); k++) {
        Pad ball = balls.get(k);
        int i = lat.at()[k][0];
        int j = lat.at()[k][1];
        int ring = 1 + Math.min(Math.min(i - imin, imax - i), Math.min(j - jmin, jmax - j));
        boolean plane = board.planeNets.contains(ball.netId);
        if (ball.netId < 0
            || (plane ? Fanout.covered(board, ball) || !inner.containsKey(ball.netId)
                : !routed.contains(ball.netId) || ring < depth)) {
          continue;
        }
        List<int[]> gaps = new ArrayList<>(); // (gap i, gap j: doubled), cost
        for (int si = -1; si <= 1; si += 2) {
          for (int sj = -1; sj <= 1; sj += 2) {
            // away from the middle 0, beside it 1 a side, towards it 2
            int cost = side(si, i - ci) + side(sj, j - cj);
            gaps.add(new int[] {2 * i + si, 2 * j + sj, cost});
          }
        }
        gaps.sort((a, b) -> a[2] != b[2] ? Integer.compare(a[2], b[2]) : a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        wants.add(new Want(ball, layer, plane, ring, gaps));
      }
      if (wants.isEmpty()) {
        continue;
      }

      interface Fits {
        /**
         * The dog-bone of {@code w} into the gap at {@code at} with a via of radius {@code rad}, if it
         * may stand there: stub, via.
         */
        Geometry[] test(Want w, double[] at, double rad);
      }
      final Geometry marginF = margin;
      Fits fits =
          (w, at, rad) -> {
            Pad ball = w.ball();
            int net = ball.netId;
            Point pt = Geo.point(at[0], at[1]);
            if (!insideOf.apply(rad).contains(pt)) {
              return null;
            }
            if (w.plane()) {
              boolean in = false;
              for (Pour pour : inner.get(net)) {
                if (!ball.on(pour.layer()) && pour.outline().contains(pt)) {
                  in = true;
                  break;
                }
              }
              if (!in) {
                return null;
              }
            }
            Geometry disc = Pad.circlePolygon(at[0], at[1], rad);
            if (marginF != null && disc.intersects(marginF)) {
              return null;
            }
            // (what the via asks beyond the clearance: its class's, or the default's if it is that one)
            double keep = rad == r ? rules.apart(net, rules.viaClearance) : room.keepOf(net);
            for (int i = 0; i < nlayers; i++) {
              if (!room.clear(disc, net, i, keep, true)) {
                return null;
              }
            }
            double[] from = ball.centre();
            double half =
                (local ? rules.drawnIn(net, w.layer(), rules.maskAt(from[0], from[1], w.layer())) : rules.drawn(net)) / 2.0;
            Geometry stub = Room.stub(rules, local, net, w.layer(), List.of(from, at), half);
            if (marginF != null && stub.difference(ball.shape).intersects(marginF)) {
              return null;
            }
            if (!inEdge.contains(stub) || !room.clear(stub, net, w.layer(), rules.clearance(net), false)) {
              return null;
            }
            return new Geometry[] {stub, disc};
          };

      // the gaps each ball may have, as things are before any dog-bone of this part
      List<int[]> gapIds = new ArrayList<>();
      Map<Long, Integer> gapIndex = new LinkedHashMap<>();
      List<List<int[]>> edges = new ArrayList<>(); // per want: (gap index, cost)
      for (Want w : wants) {
        List<int[]> mine = new ArrayList<>();
        for (int[] g : w.gaps()) {
          double[] p = lat.point(g[0] / 2.0, g[1] / 2.0);
          if (fits.test(w, p, r) != null) {
            Integer gi = gapIndex.get(key(g[0], g[1]));
            if (gi == null) {
              gi = gapIds.size();
              gapIndex.put(key(g[0], g[1]), gi);
              gapIds.add(new int[] {g[0], g[1]});
            }
            mine.add(new int[] {gi, g[2]});
          }
        }
        edges.add(mine);
      }
      int[] match = assign(edges, gapIds.size());

      int made = 0;
      int small = 0; // (of them of a net whose class has a larger via)
      boolean[] used = new boolean[gapIds.size()];
      for (int w = 0; w < wants.size(); w++) {
        Want want = wants.get(w);
        // its gap by the assignment, else (taken since by something else) another free one
        List<Integer> order = new ArrayList<>();
        if (match[w] >= 0) {
          order.add(match[w]);
        }
        for (int[] e : edges.get(w)) {
          if (match[w] < 0 || e[0] != match[w]) {
            order.add(e[0]);
          }
        }
        for (int gi : order) {
          if (used[gi] || (gi != match[w] && taken(match, gi, w))) {
            continue;
          }
          double[] at = lat.point(gapIds.get(gi)[0] / 2.0, gapIds.get(gi)[1] / 2.0);
          double rad = r;
          Geometry[] got = fits.test(want, at, rad);
          if (got == null) {
            continue;
          }
          List<Polygon> parts = Geo.polygons(got[0]);
          if (parts.size() != 1) {
            continue;
          }
          used[gi] = true;
          Pad ball = want.ball().copy();
          Pad stub = new Pad(nextId++, ball.netId, parts.get(0), ball.name + "~", Set.of(want.layer()));
          stub.boneOf = ball.padId;
          Pad via = Pad.circle(nextId++, at[0], at[1], rad, ball.netId, "via" + (nextId - 1), null, true);
          via.boneOf = ball.padId;
          if (rad != rules.viaDiameter(ball.netId) / 2.0) {
            via.drill = rules.viaDrill; // (not its class's)
            small++;
          }
          via.clearance = rules.viaClearance(via); // (what the hole clearance asks of it, as a routed via)
          ball.boned = via.padId;
          pads.set(index.get(ball.padId), ball);
          pads.add(stub);
          pads.add(via);
          room.addTrack(got[0], ball.netId, want.layer());
          room.addVia(via);
          bones.add(new Bone(ball.padId, stub.padId, via.padId, ball.netId, want.layer(), List.of(ball.centre(), via.centre())));
          made++;
          break;
        }
      }
      if (made > 0) {
        said.add(comp.reference + " " + made + " of " + wants.size()
            + (small > 0 ? " (" + small + " of nets whose class has a larger via: a ball's via is the board's smallest)" : ""));
      }
    }
    if (bones.isEmpty()) {
      return new Result(board, List.of(), "");
    }
    Board out = board.shallowCopy();
    out.pads = pads;
    return new Result(out, bones, "dog-bone vias under " + String.join(", ", said));
  }

  /** Cost of a gap on one axis: 0 away from the middle, 1 on it, 2 towards it. */
  private static int side(int s, double off) {
    return off == 0.0 ? 1 : (s > 0) == (off > 0) ? 0 : 2;
  }

  /** Whether another want than {@code w} has gap {@code gi} by the assignment. */
  private static boolean taken(int[] match, int gi, int w) {
    for (int k = 0; k < match.length; k++) {
      if (k != w && match[k] == gi) {
        return true;
      }
    }
    return false;
  }

  /**
   * An assignment of wants to gaps, each gap to one at most: as many wants as can be given one,
   * and of those assignments one of the least cost (successive shortest paths). {@code edges}: per want, (gap, cost). Returns per want its gap, or -1.
   */
  static int[] assign(List<List<int[]>> edges, int ngaps) {
    int nw = edges.size();
    int n = nw + ngaps + 2;
    int src = nw + ngaps;
    int dst = src + 1;
    // arcs: to, capacity, cost, reverse index
    List<List<int[]>> g = new ArrayList<>();
    for (int k = 0; k < n; k++) {
      g.add(new ArrayList<>());
    }
    for (int w = 0; w < nw; w++) {
      arc(g, src, w, 0);
      for (int[] e : edges.get(w)) {
        arc(g, w, nw + e[0], e[1]);
      }
    }
    for (int k = 0; k < ngaps; k++) {
      arc(g, nw + k, dst, 0);
    }
    while (true) { // the cheapest way from src to dst in what is left (Bellman-Ford, by a queue)
      long[] dist = new long[n];
      Arrays.fill(dist, Long.MAX_VALUE);
      int[] prevNode = new int[n];
      int[] prevArc = new int[n];
      boolean[] queued = new boolean[n];
      dist[src] = 0;
      java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
      q.add(src);
      queued[src] = true;
      while (!q.isEmpty()) {
        int u = q.poll();
        queued[u] = false;
        List<int[]> arcs = g.get(u);
        for (int k = 0; k < arcs.size(); k++) {
          int[] a = arcs.get(k);
          if (a[1] > 0 && dist[u] + a[2] < dist[a[0]]) {
            dist[a[0]] = dist[u] + a[2];
            prevNode[a[0]] = u;
            prevArc[a[0]] = k;
            if (!queued[a[0]]) {
              queued[a[0]] = true;
              q.add(a[0]);
            }
          }
        }
      }
      if (dist[dst] == Long.MAX_VALUE) {
        break;
      }
      for (int v = dst; v != src; v = prevNode[v]) {
        int[] a = g.get(prevNode[v]).get(prevArc[v]);
        a[1] -= 1;
        g.get(v).get(a[3])[1] += 1;
      }
    }
    int[] match = new int[nw];
    Arrays.fill(match, -1);
    for (int w = 0; w < nw; w++) {
      for (int[] a : g.get(w)) {
        if (a[0] >= nw && a[0] < nw + ngaps && a[1] == 0) {
          match[w] = a[0] - nw;
        }
      }
    }
    return match;
  }

  private static void arc(List<List<int[]>> g, int from, int to, int cost) {
    g.get(from).add(new int[] {to, 1, cost, g.get(to).size()});
    g.get(to).add(new int[] {from, 0, -cost, g.get(from).size() - 1});
  }
}
