package to.etc.weaveengine.realize;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.operation.distance.DistanceOp;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.Geo;

/**
 * T18: the drawing made exact against the board's own rules. The drawing keeps a trace off what it
 * bends round, not off everything near it, and falls short of its aim by a few micrometres here and
 * there; the safety margin ({@code Rules.margin}) hid that. This last step measures every trace of a
 * layer against the rules themselves ({@link Drc#checkExact}) and, where a trace comes too near by a
 * little ({@link #MOST}), pushes the corner nearest the trouble, or the two corners of the segment
 * there, away from it by what is missing and {@link #EXTRA} more. A trace's two ends stay where they
 * are. A push is kept only if the layer is no worse for it: no exact violation deeper than before,
 * and no more of them. Deterministic: the violations are taken in the order the check gives them.
 */
public final class Exact {
  /** mm: the most a trace may be short and still be pushed; deeper is the repair's. */
  public static final double MOST = Double.parseDouble(System.getProperty("we.exact.most", "0.02"));

  /** mm pushed beyond the rule (the SES is written to 0.1 um). */
  public static final double EXTRA = 3e-4;

  /** Rounds of measuring and pushing. */
  public static final int ROUNDS = 20;

  /** On ({@code -Dwe.exact}); off by default until it is judged. */
  public static final boolean ON = Boolean.getBoolean("we.exact");

  /** Also right after each drawing of a layer, before the repair judges it (on; {@code -Dwe.exact.early=false} off). */
  public static final boolean EARLY = !"false".equals(System.getProperty("we.exact.early"));

  /** mm: the most the early step pushes ({@code -Dwe.exact.earlyMost}; at 20 um it trades PCBWorld 0045 for 0203). */
  public static final double EARLY_MOST = Double.parseDouble(System.getProperty("we.exact.earlyMost", "0.005"));

  /** A push measured from the trouble near the violation only ({@code -Dwe.exact.local=false}: the whole). */
  static final boolean LOCAL = !"false".equals(System.getProperty("we.exact.local"));

  /** The kept indexes of {@link Drc.Live} ({@code -Dwe.exact.live=false}: each check from scratch). */
  static final boolean LIVE = !"false".equals(System.getProperty("we.exact.live"));

  /** The chain push for a wire between two ({@code -Dwe.exact.chain=false}: off). */
  static final boolean CHAIN = !"false".equals(System.getProperty("we.exact.chain"));

  /** Debug ({@code -Dwe.exact.debug}): each edge violation seen, with the trace's corners near it. */
  static final boolean DEBUG = Boolean.getBoolean("we.exact.debug");

  private Exact() {}

  /** What {@link #mend} did: the polylines, and the pushes kept and refused. */
  public record Result(Map<Integer, List<double[]>> polylines, int kept, int refused, int left) {}

  /** The layer's traces, mended where they are a little too near. The input is not changed. */
  public static Result mend(Board board, Map<Integer, List<double[]>> given, Map<Integer, Integer> wireNet, int layer) {
    return mend(board, given, wireNet, layer, MOST);
  }

  /** As {@link #mend}, pushing only where a trace is short by at most {@code most} mm. */
  public static Result mend(Board board, Map<Integer, List<double[]>> given, Map<Integer, Integer> wireNet, int layer, double most) {
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    for (var e : given.entrySet()) {
      lines.put(e.getKey(), copy(e.getValue()));
    }
    int kept = 0;
    int refused = 0;
    Drc.Fixed fixed = Drc.fixed(board, layer);
    List<Drc.Violation> now = Drc.checkExact(board, lines, wireNet, layer);
    if (DEBUG) {
      for (Drc.Violation v : now) {
        if (!v.kind.equals("outline")) {
          continue;
        }
        StringBuilder b = new StringBuilder(String.format(java.util.Locale.ROOT, "exact-debug L%d wire %d outline %.4f of %.4f at (%.3f,%.3f):", layer, v.wires[0], v.distance, v.required, v.at[0], v.at[1]));
        for (double[] p : lines.get(v.wires[0])) {
          if (Math.hypot(p[0] - v.at[0], p[1] - v.at[1]) < 2.5) {
            b.append(String.format(java.util.Locale.ROOT, " (%.4f,%.4f)", p[0], p[1]));
          }
        }
        System.err.println(b);
      }
    }
    Map<Integer, List<double[]>> bestLines = copyAll(lines);
    List<Drc.Violation> bestNow = now;
    Drc.Live live = LIVE ? new Drc.Live(board, lines, wireNet, layer, fixed) : null;
    for (int round = 0; round < ROUNDS && !now.isEmpty(); round++) {
      boolean any = false;
      if (live != null && round > 0) {
        live.rebuild();
      }
      for (Drc.Violation v : List.copyOf(now)) {
        double missing = v.required - v.distance;
        if (missing <= 0 || missing > most || v.kind.equals("crossing")) {
          continue;
        }
        boolean done = false;
        if (v.kind.equals("spacing")) {
          // both half the way, then the one, then the other the whole way (a wire squeezed from
          // both sides cannot give way; its neighbour can), each simply and then gently
          int a = v.wires[0];
          int b = v.wires[1];
          double[][] shares = {{0.5, 0.5}, {0.0, 1.0}, {1.0, 0.0}};
          for (int gentle = 0; gentle < 2 && !done; gentle++) {
            for (double[] sh : shares) {
              List<double[]> oa = copy(lines.get(a));
              List<double[]> ob = copy(lines.get(b));
              Geometry la = LOCAL ? local(Geo.line(oa), v) : Geo.line(oa);
              Geometry lb = LOCAL ? local(Geo.line(ob), v) : Geo.line(ob);
              boolean pa = sh[0] > 0 && (gentle == 0 ? push(lines.get(a), lb, (missing + EXTRA) * sh[0]) : smooth(lines, a, lb, (missing + EXTRA) * sh[0]));
              boolean pb = sh[1] > 0 && (gentle == 0 ? push(lines.get(b), la, (missing + EXTRA) * sh[1]) : smooth(lines, b, la, (missing + EXTRA) * sh[1]));
              boolean whole = (sh[0] == 0 || pa) && (sh[1] == 0 || pb);
              if (DEBUG && !(whole && (pa || pb))) {
                System.err.println(String.format(java.util.Locale.ROOT, "exact-nomove L%d spacing %d/%d shares %.1f/%.1f gentle %d: %b %b n=%d/%d", layer, a, b, sh[0], sh[1], gentle, pa, pb, oa.size(), ob.size()));
              }
              if (whole && (pa || pb)) {
                List<Drc.Violation> after = recheck(board, lines, wireNet, layer, now, java.util.Set.of(a, b), fixed, live);
                if (!worse(after, now)) {
                  now = after;
                  done = true;
                  break;
                }
                if (DEBUG) {
                  System.err.println(String.format(java.util.Locale.ROOT, "exact-refused L%d spacing %d/%d shares %.1f/%.1f gentle %d: deepest %.5f -> %.5f, %d -> %d", layer, a, b, sh[0], sh[1], gentle, deepest(now), deepest(after), now.size(), after.size()));
                  for (Drc.Violation x : after) {
                    if (!now.contains(x)) {
                      System.err.println(String.format(java.util.Locale.ROOT, "   new %s %s %.5f of %.5f at (%.4f,%.4f)", x.kind, java.util.Arrays.toString(x.wires), x.distance, x.required, x.at[0], x.at[1]));
                    }
                  }
                }
              }
              lines.put(a, oa);
              lines.put(b, ob);
            }
          }
          // a wire squeezed between one that cannot give way and a third: it moves the whole way and
          // pushes the third on by what it then lacks; the two moves are judged together
          for (int order = 0; CHAIN && order < 2 && !done; order++) {
            int mover = order == 0 ? a : b;
            int fixedOne = order == 0 ? b : a;
            Geometry lf = LOCAL ? local(Geo.line(lines.get(fixedOne)), v) : Geo.line(lines.get(fixedOne));
            for (int gentle = 0; gentle < 2 && !done; gentle++) {
              List<Drc.Violation> after = chain(board, lines, wireNet, layer, now, fixed, live, mover, fixedOne, lf, missing, gentle == 1, most);
              if (after != null) {
                now = after;
                done = true;
              }
            }
          }
        } else {
          int w = v.wires[0];
          Geometry from =
              v.kind.equals("outline")
                  ? board.outline.getBoundary()
                  : v.pad != null ? v.pad.shape : v.obstacle != null ? v.obstacle.shape : null;
          if (LOCAL && from != null) {
            from = local(from, v);
          }
          for (int gentle = 0; gentle < 2 && !done && from != null; gentle++) {
            List<double[]> o = copy(lines.get(w));
            boolean pushed = gentle == 0 ? push(lines.get(w), from, missing + EXTRA) : smooth(lines, w, from, missing + EXTRA);
            if (pushed) {
              List<Drc.Violation> after = recheck(board, lines, wireNet, layer, now, java.util.Set.of(w), fixed, live);
              if (!worse(after, now)) {
                now = after;
                done = true;
                break;
              }
            }
            lines.put(w, o);
          }
          for (int gentle = 0; CHAIN && gentle < 2 && !done && from != null; gentle++) {
            List<Drc.Violation> after = chain(board, lines, wireNet, layer, now, fixed, live, w, -1, from, missing, gentle == 1, most);
            if (after != null) {
              now = after;
              done = true;
            }
          }
        }
        if (done) {
          kept++;
          any = true;
        } else {
          refused++;
        }
      }
      if (better(now, bestNow)) {
        bestLines = copyAll(lines);
        bestNow = now;
      }
      if (!any) {
        break;
      }
    }
    lines = bestLines;
    now = bestNow;
    if (DEBUG) {
      for (Drc.Violation v : now) {
        StringBuilder b = new StringBuilder(String.format(java.util.Locale.ROOT, "exact-left L%d %s wires %s %.5f of %.5f at (%.4f,%.4f)", layer, v.kind, java.util.Arrays.toString(v.wires), v.distance, v.required, v.at[0], v.at[1]));
        for (int w : v.wires) {
          List<double[]> l = lines.get(w);
          b.append(" | w").append(w).append(" n=").append(l.size());
          for (int i = 0; i < l.size(); i++) {
            double[] q = l.get(i);
            if (Math.hypot(q[0] - v.at[0], q[1] - v.at[1]) < 1.5) {
              b.append(String.format(java.util.Locale.ROOT, " %d:(%.4f,%.4f)", i, q[0], q[1]));
            }
          }
        }
        System.err.println(b);
      }
    }
    return new Result(lines, kept, refused, now.size());
  }

  /**
   * Whether {@code after} is no better than {@code before}: a deeper violation, or no less missing
   * in all (a push at a corner of an arc can leave two smaller ones where there was one).
   */
  static boolean worse(List<Drc.Violation> after, List<Drc.Violation> before) {
    if (deepest(after) > deepest(before) + 1e-9) {
      return true;
    }
    return after.size() > before.size() && missing(after) > missing(before) - 1e-9;
  }

  private static double missing(List<Drc.Violation> vs) {
    double m = 0;
    for (Drc.Violation v : vs) {
      m += v.kind.equals("crossing") ? 1e6 : Math.max(0, v.required - v.distance);
    }
    return m;
  }

  /** The violations after wires {@code moved} moved: theirs measured again, the others' as they were. */
  static List<Drc.Violation> recheck(
      Board board, Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireNet, int layer,
      List<Drc.Violation> now, java.util.Set<Integer> moved, Drc.Fixed fixed, Drc.Live live) {
    List<Drc.Violation> out = new ArrayList<>();
    for (Drc.Violation v : now) {
      boolean touched = false;
      for (int w : v.wires) {
        touched |= moved.contains(w);
      }
      if (!touched) {
        out.add(v);
      }
    }
    out.addAll(live != null ? live.check(moved) : Drc.checkExactFor(board, lines, wireNet, layer, moved, fixed));
    return out;
  }

  /**
   * The chain push: {@code mover} pushed the whole way from {@code from} (the copper of {@code
   * fixedOne}, a trace that cannot give way, or -1 for a pad, a keepout or the edge), and each trace
   * it then comes too near pushed on by what that one lacks; the moves judged together. The
   * violations after, or null (and the traces as they were) if the layer would be worse.
   */
  private static List<Drc.Violation> chain(
      Board board, Map<Integer, List<double[]>> lines, Map<Integer, Integer> wireNet, int layer,
      List<Drc.Violation> now, Drc.Fixed fixed, Drc.Live live, int mover, int fixedOne, Geometry from,
      double missing, boolean gentle, double most) {
    Map<Integer, List<double[]>> saved = new LinkedHashMap<>();
    saved.put(mover, copy(lines.get(mover)));
    boolean pm = gentle ? smooth(lines, mover, from, missing + EXTRA) : push(lines.get(mover), from, missing + EXTRA);
    if (pm) {
      List<Drc.Violation> after = recheck(board, lines, wireNet, layer, now, java.util.Set.of(mover), fixed, live);
      java.util.Set<Integer> moved = new java.util.LinkedHashSet<>(List.of(mover));
      for (Drc.Violation x : after) {
        if (!x.kind.equals("spacing") || now.contains(x)) {
          continue;
        }
        int other = x.wires[0] == mover ? x.wires[1] : x.wires[1] == mover ? x.wires[0] : -1;
        double lack = x.required - x.distance;
        if (other < 0 || other == fixedOne || moved.contains(other) || lack <= 0 || lack > most) {
          continue;
        }
        saved.putIfAbsent(other, copy(lines.get(other)));
        Geometry lm = LOCAL ? local(Geo.line(lines.get(mover)), x) : Geo.line(lines.get(mover));
        if (gentle ? smooth(lines, other, lm, lack + EXTRA) : push(lines.get(other), lm, lack + EXTRA)) {
          moved.add(other);
        }
      }
      if (moved.size() > 1) {
        after = recheck(board, lines, wireNet, layer, now, moved, fixed, live);
      }
      if (!worse(after, now)) {
        return after;
      }
    }
    for (var e : saved.entrySet()) {
      lines.put(e.getKey(), e.getValue());
    }
    return null;
  }

  /** Whether a is better than b: less missing in all, then fewer. */
  static boolean better(List<Drc.Violation> a, List<Drc.Violation> b) {
    double ma = missing(a);
    double mb = missing(b);
    return ma < mb - 1e-12 || (Math.abs(ma - mb) <= 1e-12 && a.size() < b.size());
  }

  private static Map<Integer, List<double[]>> copyAll(Map<Integer, List<double[]>> lines) {
    Map<Integer, List<double[]>> out = new LinkedHashMap<>();
    for (var e : lines.entrySet()) {
      out.put(e.getKey(), copy(e.getValue()));
    }
    return out;
  }

  private static double deepest(List<Drc.Violation> vs) {
    double d = 0;
    for (Drc.Violation v : vs) {
      d = Math.max(d, v.kind.equals("crossing") ? Double.MAX_VALUE : v.required - v.distance);
    }
    return d;
  }

  /**
   * Pushes the polyline's corner nearest {@code from}, or the two corners of its nearest segment,
   * by {@code by} away from it; never its first or last point (a segment of an end moves its other
   * corner, by as much more as it is further from the end). False if nothing could move.
   */
  static boolean push(List<double[]> line, Geometry from, double by) {
    if (line.size() < 3) {
      return false;
    }
    Geometry l = Geo.line(line);
    Coordinate[] near = DistanceOp.nearestPoints(l, from);
    double nx = near[0].x - near[1].x;
    double ny = near[0].y - near[1].y;
    double len = Math.hypot(nx, ny);
    if (len < 1e-12) {
      return false;
    }
    nx /= len;
    ny /= len;
    // the segment the nearest point lies on, and where along it
    int seg = 0;
    double best = Double.MAX_VALUE;
    double along = 0;
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      double dx = b[0] - a[0];
      double dy = b[1] - a[1];
      double ll = dx * dx + dy * dy;
      double t = ll == 0 ? 0 : Math.max(0, Math.min(1, ((near[0].x - a[0]) * dx + (near[0].y - a[1]) * dy) / ll));
      double d = Math.hypot(a[0] + t * dx - near[0].x, a[1] + t * dy - near[0].y);
      if (d < best) {
        best = d;
        seg = i;
        along = t;
      }
    }
    int last = line.size() - 1;
    int i0 = seg;
    int i1 = seg + 1;
    if (along < 1e-9 && i0 > 0) {
      move(line.get(i0), nx, ny, by); // at a corner: that corner
      return true;
    }
    if (along > 1 - 1e-9 && i1 < last) {
      move(line.get(i1), nx, ny, by);
      return true;
    }
    boolean m0 = i0 > 0;
    boolean m1 = i1 < last;
    if (m0 && m1) {
      move(line.get(i0), nx, ny, by);
      move(line.get(i1), nx, ny, by);
    } else if (m1) { // the segment from the start: its far corner, by more (a lever)
      move(line.get(i1), nx, ny, by / Math.max(along, 0.05));
    } else if (m0) {
      move(line.get(i0), nx, ny, by / Math.max(1 - along, 0.05));
    } else {
      return false;
    }
    return true;
  }

  /** mm: how far round the spot a gentle push reaches. */
  static final double REACH = 0.5;

  /**
   * The gentle push: a corner is put at the point of wire {@code w} nearest {@code from} if it lies
   * on a segment from an end (so nothing swings on a lever), then every inner corner within {@link
   * #REACH} of it moves away by {@code by}, those of its segment fully, the others less the further
   * they are. False if nothing could move.
   */
  static boolean smooth(Map<Integer, List<double[]>> lines, int w, Geometry from, double by) {
    List<double[]> line = lines.get(w);
    if (line.size() < 2) {
      return false;
    }
    Coordinate[] near = DistanceOp.nearestPoints(Geo.line(line), from);
    double nx = near[0].x - near[1].x;
    double ny = near[0].y - near[1].y;
    double len = Math.hypot(nx, ny);
    if (len < 1e-12) {
      return false;
    }
    nx /= len;
    ny /= len;
    int seg = 0;
    double best = Double.MAX_VALUE;
    for (int i = 0; i + 1 < line.size(); i++) {
      double d = Geo.line(List.of(line.get(i), line.get(i + 1))).distance(Geo.point(near[0].x, near[0].y));
      if (d < best) {
        best = d;
        seg = i;
      }
    }
    int last = line.size() - 1;
    double[] p = {near[0].x, near[0].y};
    boolean atEnd = seg == 0 || seg + 1 == last;
    if (atEnd && Math.hypot(p[0] - line.get(seg)[0], p[1] - line.get(seg)[1]) > 1e-6
        && Math.hypot(p[0] - line.get(seg + 1)[0], p[1] - line.get(seg + 1)[1]) > 1e-6) {
      line.add(seg + 1, p);
      last++;
      move(line.get(seg + 1), nx, ny, by);
      return true;
    }
    double s = Math.max(Math.hypot(line.get(seg)[0] - p[0], line.get(seg)[1] - p[1]),
        Math.hypot(line.get(seg + 1)[0] - p[0], line.get(seg + 1)[1] - p[1]));
    boolean moved = false;
    for (int k = 1; k < last; k++) {
      double d = Math.hypot(line.get(k)[0] - p[0], line.get(k)[1] - p[1]);
      double f = d <= s + 1e-12 ? 1.0 : Math.max(0.0, 1.0 - (d - s) / REACH);
      if (f > 0) {
        move(line.get(k), nx, ny, by * f);
        moved = true;
      }
    }
    return moved;
  }

  /**
   * The part of {@code g} near the violation (within its required distance of the spot), so that a
   * push measures from the trouble and not from where the two meet elsewhere; {@code g} if none.
   */
  static Geometry local(Geometry g, Drc.Violation v) {
    Geometry disc = Geo.point(v.at[0], v.at[1]).buffer(Math.max(v.required, 0.05), 16);
    Geometry part;
    try {
      part = g.intersection(disc);
    } catch (org.locationtech.jts.geom.TopologyException e) {
      // (the classic overlay gives up on a shape with two sides a nanometre apart: the mainboard with
      // the corner cut, 2026-12-02, which ended the whole run; the robust overlay, as Locals.parts)
      try {
        part = Geo.intersection(g, disc);
      } catch (RuntimeException e2) {
        return g;
      }
    }
    return part.isEmpty() ? g : part;
  }

  private static void move(double[] p, double nx, double ny, double by) {
    p[0] += nx * by;
    p[1] += ny * by;
  }

  private static List<double[]> copy(List<double[]> line) {
    List<double[]> out = new ArrayList<>(line.size());
    for (double[] p : line) {
      out.add(new double[] {p[0], p[1]});
    }
    return out;
  }
}
