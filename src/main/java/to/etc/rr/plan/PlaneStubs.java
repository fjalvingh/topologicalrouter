package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pour;
import to.etc.rr.geom.Geo;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Reach;
import to.etc.rr.topo.Search.Route;

/**
 * T10, a trial ({@code -Dwe.planes.stubs=true} with {@code --fanout-last}, off): the vias that join
 * pads to their net's plane are laid in the maps when the signals are routed.
 *
 * <p>A plane via placed before the routing ({@link Fanout#before}) is a pad of the board: every
 * trace goes round it, and nothing can ask it to move. Placed after the routing ({@link
 * Fanout#fanout}) it must find room among drawn copper, where nothing moves either, and many pads
 * find none. Here each pad of a plane net that its plane does not reach gets a connection of its
 * own, as a way out of an array is one ({@link Escape}): one piece from the pad, through gaps with
 * room, to a new via at a place inside a plane of its net. The via is a site of the maps and the
 * piece a trace like any other, so the traces beside them are drawn where the gaps leave them room
 * (they move aside), and a via whose drawing breaks a rule is taken out again and tried at
 * another place ({@code Router.planeStubs}).
 *
 * <p>Such a connection counts as none ({@link Connection#plane}). The search has no pad to go to:
 * it looks round the pad as far as {@link #REACH} lets it, and the connection names the nearest
 * other pad of the net as its far end only because a connection has one.
 */
public final class PlaneStubs {
  /** The trial's switch; a test sets it. */
  public static boolean on = Boolean.getBoolean("we.planes.stubs");

  /** mm from the pad's centre a via is looked for ({@code -Dwe.planes.stubs.reach}). */
  static final double REACH = Double.parseDouble(System.getProperty("we.planes.stubs.reach", "3.0"));

  /** Places tried for one pad in one round ({@code -Dwe.planes.stubs.tries}). */
  static final int TRIES = Integer.getInteger("we.planes.stubs.tries", 8);

  /**
   * {@code -Dwe.planes.stubs.first=FILE}: the pads named in the file, one {@code REF-PIN} a line, get
   * their via before the routing, as all do without the trial: for the pads whose room the traces
   * took in an earlier run.
   */
  public static Set<String> first() {
    String file = System.getProperty("we.planes.stubs.first");
    Set<String> out = new LinkedHashSet<>();
    if (file == null || file.isEmpty()) {
      return out;
    }
    try {
      for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(file))) {
        if (!line.isBlank() && !line.startsWith("#")) {
          out.add(line.trim());
        }
      }
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    return out;
  }

  /** A pad no map has: the search then goes nowhere and tells what it reached. */
  private static final int NOWHERE = Integer.MIN_VALUE;

  private PlaneStubs() {}

  /** A stub laid: its pad, its connection's wire id, the pad id of its via and where that stands. */
  public record Made(int pad, int wire, int via, double[] at) {}

  /** The stubs laid, the pads that got none, and how many of those for each reason. */
  public record Result(List<Made> made, List<Integer> left, Map<String, Integer> why) {}

  private record Place(double score, int layer, double x, double y, int tri, Reach seen) {}

  /** The pads that have their stub and its via in the maps now. */
  public static Set<Integer> served(Context ctx) {
    Set<Integer> out = new LinkedHashSet<>();
    for (Connection c : ctx.conns.values()) {
      if (c.plane && c.parent == null && c.pieces.length == 1 && c.sites.length == 1) {
        out.add(c.src);
      }
    }
    return out;
  }

  /** The pad ids of the vias of the stubs that are in the maps now. */
  public static Set<Integer> vias(Context ctx) {
    Set<Integer> out = new LinkedHashSet<>();
    for (Connection c : ctx.conns.values()) {
      if (c.plane && c.parent == null && c.pieces.length == 1 && c.sites.length == 1) {
        out.add(c.sites[0]);
      }
    }
    return out;
  }

  /**
   * A stub with its via for every pad a plane does not reach, but those of {@code skip} and those
   * that have one; a via at none of the places {@code barred} names for its pad.
   */
  public static Result make(Context ctx, Set<Integer> skip, Map<Integer, List<double[]>> barred) {
    Board board = ctx.board;
    List<Made> made = new ArrayList<>();
    List<Integer> left = new ArrayList<>();
    Map<String, Integer> why = new java.util.TreeMap<>();
    if (board.pours.isEmpty()) {
      return new Result(made, left, why);
    }
    Set<Integer> have = served(ctx);
    for (Connection c : ctx.conns.values()) {
      if (c.parent == null
          && !c.plane
          && c.escapeOf == null
          && board.planeNets.contains(c.netId)
          && !ctx.joined.contains(c.wireId)) {
        have.add(c.src); // (a pad with no place on the empty board: its trace is its connection)
      }
    }
    // net -> where the centre of a via of the net stands inside a plane of the net
    Map<Integer, List<Geometry>> inner = new HashMap<>();
    for (Pour p : board.pours) {
      if (board.planeNets.contains(p.net())) {
        inner
            .computeIfAbsent(p.net(), k -> new ArrayList<>())
            .add(Geo.buffer(p.outline(), -board.rules.viaDiameter(p.net()) / 2.0));
      }
    }
    for (Pad pad : Fanout.lonely(board)) {
      if (skip.contains(pad.padId) || have.contains(pad.padId) || !inner.containsKey(pad.netId)) {
        continue;
      }
      int other = other(ctx, pad);
      String[] said = {"no other pad in its net"};
      Connection c =
          other < 0
              ? null
              : one(ctx, pad, other, inner.get(pad.netId), barred.getOrDefault(pad.padId, List.of()), said);
      if (c == null) {
        left.add(pad.padId);
        why.merge(said[0], 1, Integer::sum);
      } else {
        made.add(new Made(pad.padId, c.wireId, c.sites[0], ctx.padCentre(c.sites[0]).clone()));
      }
    }
    return new Result(made, left, why);
  }

  /**
   * The nearest other pad of the pad's net (the lower id of two as near); -1 if none. One that is an
   * end of its own before any other copper of the net (a via, a pad that has its via).
   */
  private static int other(Context ctx, Pad pad) {
    int best = other(ctx, pad, true);
    return best >= 0 ? best : other(ctx, pad, false);
  }

  private static int other(Context ctx, Pad pad, boolean ends) {
    double[] from = ctx.padCentre(pad.padId);
    int best = -1;
    double least = Double.POSITIVE_INFINITY;
    for (Pad q : ctx.board.pads) {
      if (q.netId != pad.netId || q.padId == pad.padId || (ends && (q.isVia || !q.terminal()))) {
        continue;
      }
      double[] c = q.centre();
      double d = Geo.hypot(c[0] - from[0], c[1] - from[1]);
      if (d < least || (d == least && q.padId < best)) {
        least = d;
        best = q.padId;
      }
    }
    return best;
  }

  /** The stub of one pad: the cheapest place in reach that is inside a plane and where the via fits. */
  private static Connection one(
      Context ctx, Pad pad, int other, List<Geometry> inner, List<double[]> not, String[] said) {
    int points = 0;
    int near = 0;
    int free = 0;
    double[] from = ctx.padCentre(pad.padId);
    double weight =
        1.0
            + 2.0
                * (ctx.board.rules.extra(pad.netId) + ctx.board.rules.clearanceExtra(pad.netId))
                / ctx.board.rules.pitch();
    double[][] taken = Paths.taken(ctx, List.of());
    List<Place> places = new ArrayList<>();
    int maps = 0;
    for (Layer layer : ctx.layers) {
      if (!ctx.board.traces(layer.index) || !layer.pmap.padEdges.containsKey(pad.padId)) {
        continue;
      }
      maps++;
      // (the goal is the pad itself: what is dearer than the bound is a way of more than twice
      // the reach to a place at the reach, and nearer places allow more)
      Search.Found f =
          Search.search(
              layer.pmap,
              layer.state,
              pad.padId,
              NOWHERE,
              Search.options()
                  .params(ctx.params)
                  .weight(weight)
                  .net(pad.netId)
                  .reach(true)
                  .target(from)
                  .through(false)
                  .hardCap(true)
                  .bound((2.0 + ctx.params.hWeight) * REACH));
      Reach seen = f.reach();
      if (seen == null) {
        continue;
      }
      Paths.Points pts =
          Paths.viaPoints(ctx, pad.netId, layer.index, seen, from, Double.POSITIVE_INFINITY, taken, 0.0, 1.0);
      if (pts == null) {
        continue;
      }
      points += pts.size();
      for (int k = 0; k < pts.size(); k++) {
        double x = pts.x()[k];
        double y = pts.y()[k];
        double far = Geo.hypot(x - from[0], y - from[1]);
        if (far > REACH) {
          continue;
        }
        near++;
        boolean barred = false;
        for (double[] q : not) {
          barred |= Geo.hypot(x - q[0], y - q[1]) < 1e-6;
        }
        if (barred) {
          continue;
        }
        free++;
        boolean in = false;
        for (Geometry g : inner) {
          in |= g.contains(Geo.point(x, y));
        }
        if (in) {
          places.add(new Place(pts.cost()[k] + far, layer.index, x, y, pts.tri()[k], seen));
        }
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
    if (places.isEmpty()) {
      said[0] =
          maps == 0
              ? "the pad is in no map of a layer with traces"
              : points == 0
              ? "no point for a via found from the pad"
              : near == 0
                  ? "no point within reach"
                  : free == 0 ? "every point in reach barred" : "no point in reach inside a plane";
      return null;
    }
    said[0] = "no place where the via fits";
    int id = ctx.nextWire;
    Connection stub = new Connection(id, pad.netId, pad.padId, other);
    stub.weight = weight;
    stub.plane = true;
    ctx.nextWire = id + 1; // (its piece takes the next)
    int tried = 0;
    List<Context.Refusal> asked = ctx.refusals;
    ctx.refusals = new ArrayList<>();
    try {
      for (Place p : places) {
        if (tried >= TRIES) {
          break;
        }
        if (!Escape.fits(ctx, pad.netId, p.layer(), p.x(), p.y())) {
          continue;
        }
        Route r = p.seen().routeTo(p.tri());
        if (r == null) {
          said[0] = "the way crosses a gate twice";
          continue; // that way crosses a gate twice: it cannot be put in
        }
        said[0] = "the plan refused";
        tried++;
        r.layer = p.layer();
        Plan part = Plan.onOneLayer(r);
        List<Plan.Joint> joints = new ArrayList<>(part.joints);
        joints.add(Plan.Joint.via(p.x(), p.y()));
        if (ctx.commit(stub, new Plan(part.routes, joints, r.cost, null))) {
          double[] b = ctx.padCentre(stub.sites[0]);
          stub.airLen = Geo.hypot(from[0] - b[0], from[1] - b[1]);
          ctx.conns.put(id, stub);
          return stub;
        }
      }
    } finally {
      ctx.refusals = asked;
    }
    ctx.nextWire = id;
    return null;
  }

  /** Takes the stubs of {@code made} out again: the routing as {@code before} has it. */
  public static void undo(Context ctx, Context.Snapshot before, List<Made> made) {
    for (Made m : made) {
      ctx.conns.remove(m.wire());
    }
    ctx.restore(before);
  }

  /**
   * Takes every stub out of the maps and the connections (before a routing is gone on with: the
   * negotiation would take a stub for a connection between its two pads). Returns how many.
   */
  public static int clear(Context ctx) {
    List<Connection> all = new ArrayList<>();
    for (Connection c : ctx.conns.values()) {
      if (c.plane && c.parent == null) {
        all.add(c);
      }
    }
    for (Connection c : all) {
      if (c.routed()) {
        ctx.rip(c.wireId);
      }
      ctx.unrouted.remove(c.wireId);
      ctx.broke.remove(c.wireId);
      ctx.conns.remove(c.wireId);
    }
    return all.size();
  }
}
