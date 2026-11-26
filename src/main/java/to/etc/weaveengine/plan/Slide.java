package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.realize.Drc;
import to.etc.weaveengine.realize.Relax.Realized;
import to.etc.weaveengine.util.Num;

import to.etc.weaveengine.topo.Site;

/**
 * Sliding vias (plan/slide.py, design section 13.3).
 *
 * <p>Where a via stands is part of the geometry, not of the topology: moved a little, it leaves
 * every wire on the gates it crosses, in the same order. The search cannot place it well, because
 * it measures through the middles of gates; so it is placed here, from the traces as they really
 * run.
 *
 * <p>Each via steps towards the straight line between the corners its two traces make either side
 * of it: there they would run through it without a bend. The step is made in the maps ({@link
 * Context#moveVia}), the traces are pulled taut again, all of them, since those that go round the
 * via move with it, and the check is run. A step the check objects to is taken back.
 */
public final class Slide {
  private Slide() {}

  /** A via travels a part of its triangles per round. */
  public static final int ROUNDS = 3;

  /** Of the way to where it wants to be: the furthest that is allowed. */
  public static final double[] STEPS = {1.0, 0.5, 0.25, 0.125};

  /** mm: nearer than this to where it wants to be, it stays. */
  public static final double SMALL = 0.02;

  /** A run is straight while it turns by less than this. */
  public static final double STRAIGHT = Math.toRadians(2.0);

  /** Times the check may object to a round before the whole round is undone. */
  public static final int TAKE_BACK = 3;

  /**
   * Moves the vias to where their traces run straighter, while that makes the board's copper
   * shorter and the check no worse. {@code realize} gives the geometry of the routing as it stands
   * (the router's {@code _realize}). Returns (lines, violations, wire_net) of the result.
   */
  public static Realized slide(Context ctx, Realized now, Function<Context, Realized> realize) {
    Map<Integer, List<double[]>> lines = now.polylines();
    List<Drc.Violation> violations = now.violations();
    // A via's two traces: a piece that ends on it and the next of its connection (of one
    // connection, if several share it).
    Map<Integer, Site> site = ctx.layers.get(0).pmap.sites;
    Map<Integer, int[]> legs = new LinkedHashMap<>();
    for (Connection conn : ctx.conns.values()) {
      for (int i = 0; i + 1 < conn.pieces.length; i++) {
        int a = conn.pieces[i];
        int b = conn.pieces[i + 1];
        int dst = ctx.conns.get(a).dst;
        if (site.containsKey(dst)) {
          legs.put(dst, new int[] {a, b});
        }
      }
    }
    Set<Integer> held = new HashSet<>(); // vias the check has sent back once: they stay
    for (int round = 0; round < (legs.isEmpty() ? 0 : ROUNDS); round++) {
      // (a via moved and moved back does not leave the map as it was: the flips of the move stay,
      // and the traces realise differently, once with three violations on blinkSP1. A round that
      // has not helped is undone from this snapshot, and gives back what it was handed.)
      Context.Snapshot before = ctx.snapshot();
      Map<Integer, double[]> was = new LinkedHashMap<>();
      for (var e : legs.entrySet()) {
        int pad = e.getKey();
        if (held.contains(pad)) {
          continue;
        }
        double[] here = ctx.padCentre(pad).clone();
        double[] want = wanted(here, lines.get(e.getValue()[0]), lines.get(e.getValue()[1]));
        if (want == null) {
          continue;
        }
        for (double part : STEPS) {
          double[] to = {
            here[0] + part * (want[0] - here[0]), here[1] + part * (want[1] - here[1])
          };
          if (ctx.moveVia(pad, to)) {
            was.put(pad, here);
            break;
          }
        }
      }
      if (was.isEmpty()) {
        break;
      }
      Realized fresh = realize.apply(ctx);
      for (int k = 0; k < TAKE_BACK; k++) {
        if (fresh.violations().size() <= violations.size() || was.isEmpty()) {
          break;
        }
        // Take back the vias that the traces the check names go past (or, failing that, the
        // nearest), and look again.
        List<Integer> back = new ArrayList<>();
        for (int pad : was.keySet()) {
          Set<Integer> beside = beside(ctx, pad, legs.get(pad));
          for (Drc.Violation v : fresh.violations()) {
            boolean hit = false;
            for (int w : v.wires) {
              if (beside.contains(w)) {
                hit = true;
                break;
              }
            }
            if (hit) {
              back.add(pad);
              break;
            }
          }
        }
        if (back.isEmpty()) {
          for (Drc.Violation v : fresh.violations()) {
            int nearest = -1;
            double least = Double.POSITIVE_INFINITY;
            for (int pad : was.keySet()) {
              double[] c = ctx.padCentre(pad);
              double d = Geo.hypot(c[0] - v.at[0], c[1] - v.at[1]);
              if (nearest < 0 || d < least) {
                nearest = pad;
                least = d;
              }
            }
            back.add(nearest);
          }
        }
        for (int pad : goingBack(ctx, back, was)) {
          ctx.moveVia(pad, was.remove(pad), true);
          held.add(pad);
        }
        fresh = realize.apply(ctx);
      }
      if (fresh.violations().size() > violations.size()
          || copper(fresh.polylines()) > copper(lines) - 1e-6) {
        ctx.restore(before); // this round has not helped: as before it, and no further
        return now;
      }
      now = fresh;
      lines = fresh.polylines();
      violations = fresh.violations();
    }
    return now;
  }

  /**
   * The vias to take back with {@code back} (moved this round from {@code was}), in order of pad.
   * A via goes back without a test (it stood there), but another may have moved next to where it
   * stood, tested only against where it was going, and the check does not measure via against via:
   * that one goes back too, and so on. Where they all stood at the start of the round they were
   * apart. (On the mainboard two vias of two nets were left 0.107 mm apart, KiCad's check asking
   * 0.15.)
   */
  static Set<Integer> goingBack(Context ctx, Collection<Integer> back, Map<Integer, double[]> was) {
    Set<Integer> going = new TreeSet<>(back);
    for (boolean grew = true; grew; ) {
      grew = false;
      for (int pad : was.keySet()) {
        if (!going.contains(pad) && nearAny(ctx, pad, ctx.padCentre(pad), going, was)) {
          going.add(pad);
          grew = true;
        }
      }
    }
    return going;
  }

  /**
   * Whether via {@code pad} at {@code point} stands nearer to where one of {@code going} stood
   * ({@code was}) than {@link Context#moveVia} lets two vias stand.
   */
  static boolean nearAny(Context ctx, int pad, double[] point, Set<Integer> going, Map<Integer, double[]> was) {
    Map<Integer, Site> site = ctx.layers.get(0).pmap.sites;
    double mine = ctx.board.rules.viaDiameter(site.get(pad).net) / 2.0;
    for (int other : going) {
      double[] c = was.get(other);
      double theirs = ctx.board.rules.viaDiameter(site.get(other).net) / 2.0;
      if (Geo.hypot(point[0] - c[0], point[1] - c[1]) < mine + theirs + ctx.board.rules.widestAny() + 0.02) {
        return true;
      }
    }
    return false;
  }

  /**
   * The wires a via's place matters to: its own two, and those that cross a gate at it on any
   * layer.
   */
  private static Set<Integer> beside(Context ctx, int pad, int[] legs) {
    Set<Integer> out = new HashSet<>();
    out.add(legs[0]);
    out.add(legs[1]);
    for (Layer layer : ctx.layers) {
      for (int e : layer.pmap.sites.get(pad).spokes) {
        for (int w : layer.state.gateOrder.get(e).toArray()) {
          out.add(w);
        }
      }
    }
    return out;
  }

  static double copper(Map<Integer, List<double[]>> lines) {
    double s = 0.0;
    for (List<double[]> line : lines.values()) {
      for (int i = 0; i + 1 < line.size(); i++) {
        double[] p = line.get(i);
        double[] q = line.get(i + 1);
        s += Geo.hypot(p[0] - q[0], p[1] - q[1]);
      }
    }
    return s;
  }

  private static double dist(double[] p, double[] q) {
    return Geo.hypot(p[0] - q[0], p[1] - q[1]);
  }

  /**
   * Where a via at {@code here} would stand for its two traces to run straight through it: the
   * nearest point of the line between the corner of the trace that ends on it and the corner of the
   * trace that starts from it. null if it is there already, or the traces are not both there.
   */
  static double[] wanted(double[] here, List<double[]> first, List<double[]> second) {
    if (first == null
        || first.isEmpty()
        || second == null
        || second.isEmpty()
        || dist(first.get(first.size() - 1), here) > 1e-6
        || dist(second.get(0), here) > 1e-6) {
      return null;
    }
    double[] a = corner(first);
    List<double[]> back = new ArrayList<>(second);
    java.util.Collections.reverse(back);
    double[] b = corner(back);
    if (dist(a, b) < 1e-9) {
      return null;
    }
    // shapely: line.interpolate(line.project(Point(here))), as GEOS's LengthIndexedLine does it
    double dx = b[0] - a[0];
    double dy = b[1] - a[1];
    double len = Math.sqrt(dx * dx + dy * dy);
    double r;
    if (here[0] == a[0] && here[1] == a[1]) {
      r = 0.0;
    } else if (here[0] == b[0] && here[1] == b[1]) {
      r = 1.0;
    } else {
      r = ((here[0] - a[0]) * dx + (here[1] - a[1]) * dy) / (dx * dx + dy * dy);
    }
    double along = r <= 0.0 ? 0.0 : r <= 1.0 ? r * len : len;
    double[] want;
    if (along <= 0.0) {
      want = new double[] {a[0], a[1]};
    } else if (along < len) {
      double frac = along / len;
      want =
          frac >= 1.0
              ? new double[] {b[0], b[1]}
              : new double[] {(b[0] - a[0]) * frac + a[0], (b[1] - a[1]) * frac + a[1]};
    } else {
      want = new double[] {b[0], b[1]};
    }
    return dist(want, here) >= SMALL ? want : null;
  }

  /** Where the straight run that ends at the last of {@code points} begins. */
  static double[] corner(List<double[]> points) {
    int i = points.size() - 1;
    while (i > 0 && dist(points.get(i - 1), points.get(i)) < 1e-9) {
      i--;
    }
    if (i == 0) {
      return points.get(0);
    }
    double heading =
        Math.atan2(points.get(i)[1] - points.get(i - 1)[1], points.get(i)[0] - points.get(i - 1)[0]);
    int j = i - 1;
    while (j > 0) {
      if (dist(points.get(j - 1), points.get(j)) > 1e-9) {
        double turn =
            Math.atan2(
                    points.get(j)[1] - points.get(j - 1)[1],
                    points.get(j)[0] - points.get(j - 1)[0])
                - heading;
        if (Math.abs(Num.floorMod(turn + Math.PI, 2 * Math.PI) - Math.PI) > STRAIGHT) {
          break;
        }
      }
      j--;
    }
    return points.get(j);
  }
}
