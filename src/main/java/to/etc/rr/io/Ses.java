package to.etc.rr.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.Num;

/**
 * Specctra SES (session) writer: each wire is a polyline {@code path} with width.
 */
public final class Ses {
  private Ses() {}

  /** Spacing of the fill lines at the pad, in trace widths (below 1 so they overlap). */
  public static final double TEARDROP_OVERLAP = 0.75;

  /** mm: a fill line shorter than this adds no copper, and KiCad calls its end unconnected. */
  public static final double SHORTEST = 0.01;

  /**
   * What {@link #writeSes} writes of a routing: the fields of the router's {@code Result} it uses.
   * A record with these components implements it.
   */
  public interface Routed {
    /** Working copy of the input, with the vias added as pads. */
    Board board();

    /** Wire id -> its points. */
    Map<Integer, List<double[]>> polylines();

    /** Wire id -> net id (in the order the router made them). */
    Map<Integer, Integer> wireNet();

    /** Wire id -> layer index. */
    Map<Integer, Integer> wireLayer();

    /** Wire id -> the width its trace is at most ({@code Rules.cappedIn}), where it has one. */
    default Map<Integer, Double> wireCap() {
      return Map.of();
    }

    /**
     * Wire id -> the width it is written with, where that is not its net's (the traces of a
     * differential pair routed as one: the pair's width).
     */
    default Map<Integer, Double> wireWidth() {
      return Map.of();
    }

    /**
     * Wire id -> the net whose rules give its width where that is not its own net's (a lead of a
     * differential pair routed as a net of its own, {@code plan.PairNets}: drawn as it was routed,
     * necked or narrowed as that net was, not at the pair net's width).
     */
    default Map<Integer, Integer> widthNet() {
      return Map.of();
    }

    List<Pad> vias();

    /** Wire id -> its teardrops (six points each, see {@code realize.Teardrop}). */
    Map<Integer, List<List<double[]>>> teardrops();
  }

  /** A trace of the fill of a teardrop: its width and ends. */
  public record Track(double width, double[] start, double[] end) {}

  /**
   * A teardrop as copper a session file can carry: (width, start, end) traces.
   *
   * <p>SES wiring is paths only, no filled shapes. The teardrop is filled with ordinary traces of
   * the track's own width, fanned out from the point where the teardrop starts on the track to
   * points along its edge at the pad: the two outer lines first, then inwards to the middle. The
   * outer lines are set exactly half a trace width inside the teardrop's sides (which are tangent
   * to the track's round end), so the fill stays inside the teardrop whatever the shape of the pad.
   */
  public static List<Track> teardropTracks(List<double[]> poly, double trackWidth) {
    double half = trackWidth / 2.0;
    double[] t1 = poly.get(1);
    double[] left = poly.get(2);
    double[] right = poly.get(3);
    double[] t2 = poly.get(4);

    // Outer lines: the teardrop's sides moved in by half a trace width. At the
    // track that brings both to the track's centre (the sides are tangent to
    // its round end); where the copper is wide there too (one piece from pad to
    // pad, `teardrops`), the lines start side by side across it.
    double[][] a = inset(t1, left, t2, half);
    double[][] b = inset(t2, right, t1, half);
    double[] first = a[0];
    double[] begin = a[1];
    double[] last = b[0];
    double[] end = b[1];
    double span = dist(first, last);
    if (dist(t1, t2) <= trackWidth || span <= 1e-6) {
      return new ArrayList<>();
    }
    int count =
        Math.max(
            2,
            (int) Math.ceil(Math.max(span, dist(begin, end)) / (TEARDROP_OVERLAP * trackWidth))
                + 1);
    List<double[]> ends = new ArrayList<>();
    List<double[]> starts = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ends.add(
          new double[] {
            first[0] + (last[0] - first[0]) * i / (count - 1),
            first[1] + (last[1] - first[1]) * i / (count - 1)
          });
    }
    for (int i = 0; i < count; i++) {
      starts.add(
          new double[] {
            begin[0] + (end[0] - begin[0]) * i / (count - 1),
            begin[1] + (end[1] - begin[1]) * i / (count - 1)
          });
    }
    // From the edges towards the middle.
    List<Integer> order = new ArrayList<>();
    int lo = 0;
    int hi = count - 1;
    while (lo <= hi) {
      order.add(lo);
      if (hi != lo) {
        order.add(hi);
      }
      lo++;
      hi--;
    }
    // Each line stops half a trace width short of the teardrop's pad edge, so
    // its round end reaches that edge and no further. (Ending on the edge would
    // push the round end past a pad's corner, into the clearance of whatever is
    // beyond it.) The slivers this leaves between round ends are over the pad.
    // Where the sides slant, that edge (moved in with them) can lie outside the
    // pad: such a line is carried on until its round end is half its own
    // radius across the chord t1 t2 itself, which is on the pad (KiCad calls a
    // trace that stops short of the pad unconnected). A line that would cross
    // the chord's line beyond t1 or t2 (the teardrop of a long pad met from its
    // side) is not carried on, and if its round end does not then reach a
    // quarter of its radius over the chord, it is left out: it would end beside
    // the pad, or only graze it.
    List<Track> out = new ArrayList<>();
    double cx = t2[0] - t1[0];
    double cy = t2[1] - t1[1];
    for (int i : order) {
      double sx = starts.get(i)[0];
      double sy = starts.get(i)[1];
      double ex = ends.get(i)[0];
      double ey = ends.get(i)[1];
      double dx = ex - sx;
      double dy = ey - sy;
      double length = Geo.hypot(dx, dy);
      if (length <= half + SHORTEST) {
        continue;
      }
      double reach = length - half;
      double across = cx * dy - cy * dx;
      if (Math.abs(across) > 1e-12) {
        // where the line crosses the chord, from t1 (0) to t2 (1)
        double along = (dx * (t1[1] - sy) - dy * (t1[0] - sx)) / across;
        if (0.0 <= along && along <= 1.0) {
          // along the line, to the chord
          double chord = (cx * (t1[1] - sy) - cy * (t1[0] - sx)) / across * length;
          reach = Math.max(reach, chord - half / 2.0);
        }
      }
      double f = reach / length;
      double[] stop = {sx + dx * f, sy + dy * f};
      if (toSegment(stop, t1, t2) > 0.75 * half) {
        continue;
      }
      out.add(new Track(trackWidth, new double[] {sx, sy}, stop));
    }
    // A line alone starts partway along its track, where KiCad sees no end of
    // anything to join it to, and calls it unconnected; it adds little copper.
    return out.size() > 1 ? out : new ArrayList<>();
  }

  /** The side a b moved half a trace width in, towards the other side. */
  private static double[][] inset(double[] a, double[] b, double[] towards, double half) {
    double nx = b[1] - a[1];
    double ny = a[0] - b[0];
    double n = Geo.hypot(nx, ny);
    if (n == 0.0) {
      n = 1.0;
    }
    if (nx * (towards[0] - a[0]) + ny * (towards[1] - a[1]) < 0.0) {
      nx = -nx;
      ny = -ny;
    }
    return new double[][] {
      {a[0] + half * nx / n, a[1] + half * ny / n}, {b[0] + half * nx / n, b[1] + half * ny / n}
    };
  }

  private static double dist(double[] p, double[] q) {
    return Geo.hypot(p[0] - q[0], p[1] - q[1]);
  }

  /** Distance from {@code p} to the segment a b. */
  static double toSegment(double[] p, double[] a, double[] b) {
    double vx = b[0] - a[0];
    double vy = b[1] - a[1];
    double n = vx * vx + vy * vy;
    double t =
        n == 0.0
            ? 0.0
            : Math.max(0.0, Math.min(1.0, ((p[0] - a[0]) * vx + (p[1] - a[1]) * vy) / n));
    return Geo.hypot(p[0] - a[0] - t * vx, p[1] - a[1] - t * vy);
  }

  /** (diameter, drill) in um in a via padstack's name, as KiCad writes it: {@code Via[0-3]_600:300_um}. */
  private static final java.util.regex.Pattern CLASS_VIA =
      java.util.regex.Pattern.compile("_(\\d+(?:\\.\\d+)?):(\\d+(?:\\.\\d+)?)_um");

  /** {@link #writeSes(Design, Routed, String, boolean)} with teardrops. */
  public static void writeSes(Design design, Routed result, String path) throws IOException {
    writeSes(design, result, path, true);
  }

  /**
   * Writes the routed traces and vias of {@code result}. With {@code teardrops}, each teardrop is
   * added as a fan of ordinary traces (see {@link #teardropTracks}).
   */
  public static void writeSes(Design design, Routed result, String path, boolean teardrops)
      throws IOException {
    double unitMm = Dsn.unitMm(design.unit.toLowerCase(java.util.Locale.ROOT));
    double factor = design.resolution / unitMm; // mm -> session units
    Map<Integer, String> names = design.netNames();
    Board board = result.board();

    List<String> out = new ArrayList<>();
    out.add("(session " + q('"', design.name));
    out.add("  (base_design " + q('"', design.name) + ")");
    out.add("  (placement");
    out.add("    (resolution " + design.unit + " " + design.resolution + ")");
    // No components are listed: the router never moves parts, and a session
    // that names none cannot leave the CAD tool with a reference it fails to resolve.
    out.add("  )");
    out.add("  (was_is)");
    out.add("  (routes");
    out.add("    (resolution " + design.unit + " " + design.resolution + ")");
    // (names are quoted with the design's quote character; one that is not the standard's is said)
    char quote = design.quote;
    out.add("    (parser " + (quote == '"' ? "" : "(string_quote " + quote + ") ") + "(host_cad weaveengine))");

    String viaName = !design.viaPadstack.isEmpty() ? design.viaPadstack : "via";
    out.add("    (library_out");
    if (!result.vias().isEmpty() || !design.viaPadstack.isEmpty()) {
      out.add("      (padstack " + q(quote, viaName));
      List<List<Object>> shapes = design.viaShapes;
      if (shapes.isEmpty()) {
        shapes = new ArrayList<>();
        for (String layer : board.layers) {
          shapes.add(
              List.of("circle", layer, Double.toString(board.rules.viaDiameter / unitMm)));
        }
      }
      for (List<Object> desc : shapes) {
        long size = Num.roundToLong(Num.parse(desc.get(2)) * design.resolution);
        out.add("        (shape (circle " + layerName(quote, Dsn.str(desc.get(1))) + " " + size + " 0 0))");
      }
      out.add("        (attach off)");
      out.add("      )");
    }
    // the classes' own vias that are used, each a padstack of its size (Rules.netVia)
    Map<Pad, String> viaOf = new java.util.IdentityHashMap<>();
    Map<String, Double> classVias = new java.util.TreeMap<>();
    for (Pad via : result.vias()) {
      String own = design.netViaPadstack.get(via.netId);
      double d = board.rules.viaDiameter(via.netId);
      if (own == null || via.drill > 0.0 || (via.radius != null && Math.abs(2.0 * via.radius - d) > 1e-9)) {
        continue; // (the default via)
      }
      double drill = board.rules.viaDrill(via.netId);
      java.util.regex.Matcher m = CLASS_VIA.matcher(own);
      String name =
          m.find()
                  && Math.abs(Num.parse(m.group(1)) / 1000.0 - d) < 1e-9
                  && Math.abs(Num.parse(m.group(2)) / 1000.0 - drill) < 1e-9
              ? own
              : "Via[0-" + (board.layers.size() - 1) + "]_" + Num.roundToLong(d * 1000) + ":" + Num.roundToLong(drill * 1000) + "_um";
      if (name.equals(viaName)) {
        continue;
      }
      viaOf.put(via, name);
      classVias.put(name, d);
    }
    for (var e : classVias.entrySet()) {
      out.add("      (padstack " + q(quote, e.getKey()));
      for (String layer : board.layers) {
        long size = Num.roundToLong(e.getValue() / unitMm * design.resolution);
        out.add("        (shape (circle " + layerName(quote, layer) + " " + size + " 0 0))");
      }
      out.add("        (attach off)");
      out.add("      )");
    }
    out.add("    )");

    out.add("    (network_out");
    Map<Integer, List<Integer>> byNet = new LinkedHashMap<>();
    for (Map.Entry<Integer, Integer> e : result.wireNet().entrySet()) {
      if (result.polylines().containsKey(e.getKey())) {
        byNet.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
      }
    }
    Map<Integer, List<Pad>> viasByNet = new LinkedHashMap<>();
    for (Pad via : result.vias()) {
      viasByNet.computeIfAbsent(via.netId, k -> new ArrayList<>()).add(via);
    }
    TreeSet<Integer> nets = new TreeSet<>(byNet.keySet());
    nets.addAll(viasByNet.keySet());
    for (int net : nets) {
      String width = n(board.rules.drawn(net), factor);
      out.add("      (net " + q(quote, names.getOrDefault(net, "N" + net)));
      List<Integer> wires = new ArrayList<>(byNet.getOrDefault(net, List.of()));
      wires.sort(null);
      for (int wire : wires) {
        int index = result.wireLayer().getOrDefault(wire, 0);
        String layer = layerName(quote, board.layers.get(index));
        // A trace as one path, or where local rules hold, one path for each run of one width.
        List<double[]> line = result.polylines().get(wire);
        List<List<double[]>> runs = new ArrayList<>();
        List<String> widths = new ArrayList<>();
        double cap = result.wireCap().getOrDefault(wire, Double.POSITIVE_INFINITY);
        Double own = result.wireWidth().get(wire);
        int as = result.widthNet().getOrDefault(wire, net); // (the net it is drawn as)
        String asWidth = as == net ? width : n(board.rules.drawn(as), factor);
        if (own != null) {
          runs.add(line);
          widths.add(n(own, factor));
        } else if (!board.rules.local()) {
          runs.add(line);
          widths.add(
              Double.isInfinite(cap) ? asWidth : n(board.rules.cappedIn(as, index, 0L, cap), factor));
        } else {
          line = board.rules.locals.split(line, index);
          int from = 0;
          String was = null;
          for (int k = 0; k + 1 < line.size(); k++) {
            double[] a = line.get(k);
            double[] b = line.get(k + 1);
            long mask = board.rules.maskAt((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0, index);
            String w = n(board.rules.cappedIn(as, index, mask, cap), factor);
            if (was != null && !w.equals(was)) {
              runs.add(line.subList(from, k + 1));
              widths.add(was);
              from = k;
            }
            was = w;
          }
          runs.add(line.subList(from, line.size()));
          widths.add(was == null ? asWidth : was);
        }
        for (int k = 0; k < runs.size(); k++) {
          // Points that coincide after rounding would make zero-length segments.
          List<String> pts = new ArrayList<>();
          for (double[] p : runs.get(k)) {
            String s = n(p[0], factor) + " " + n(p[1], factor);
            if (pts.isEmpty() || !s.equals(pts.get(pts.size() - 1))) {
              pts.add(s);
            }
          }
          if (pts.size() < 2) {
            continue;
          }
          out.add("        (wire (path " + layer + " " + widths.get(k) + " " + String.join(" ", pts) + "))");
        }
        if (teardrops) {
          for (List<double[]> poly : result.teardrops().getOrDefault(wire, List.of())) {
            double[] at = poly.get(0);
            double drawn =
                board.rules.local()
                    ? board.rules.drawnIn(as, index, board.rules.maskAt(at[0], at[1], index))
                    : board.rules.drawn(as);
            for (Track t : teardropTracks(poly, drawn)) {
              String ax = n(t.start()[0], factor);
              String ay = n(t.start()[1], factor);
              String bx = n(t.end()[0], factor);
              String by = n(t.end()[1], factor);
              if (!(ax.equals(bx) && ay.equals(by))) {
                out.add(
                    "        (wire (path "
                        + layer
                        + " "
                        + n(t.width(), factor)
                        + " "
                        + ax
                        + " "
                        + ay
                        + " "
                        + bx
                        + " "
                        + by
                        + "))");
              }
            }
          }
        }
      }
      for (Pad via : viasByNet.getOrDefault(net, List.of())) {
        double[] c = via.centre();
        out.add(
            "        (via " + q(quote, viaOf.getOrDefault(via, viaName)) + " " + n(c[0], factor) + " " + n(c[1], factor) + ")");
      }
      out.add("      )");
    }
    out.add("    )");
    out.add("  )");
    out.add(")");
    Files.writeString(Path.of(path), String.join("\n", out) + "\n", StandardCharsets.UTF_8);
  }

  /** mm in session units, rounded (halves to even). */
  private static String n(double v, double factor) {
    return Long.toString(Num.roundToLong(v * factor));
  }

  /**
   * Always quoted, as KiCad and Freerouting write them: references and net names may contain '-',
   * which is the pin separator when bare.
   */
  private static String q(char quote, String name) {
    return quote + name.replace(String.valueOf(quote), "") + quote;
  }

  /**
   * A layer's name as a token: bare as KiCad writes it, quoted where it holds a parenthesis, a
   * quote or white space (KiCad lets the user name a layer "In1(GND).Cu": bare, its parentheses
   * open a list and the session cannot be read, by KiCad or by {@link Check}).
   */
  static String layerName(String name) {
    return layerName('"', name);
  }

  /** {@link #layerName(String)} where the design's quote character is {@code quote}. */
  static String layerName(char quote, String name) {
    for (int i = 0; i < name.length(); i++) {
      char ch = name.charAt(i);
      if (ch == '(' || ch == ')' || ch == quote || Character.isWhitespace(ch)) {
        return q(quote, name);
      }
    }
    return name.isEmpty() ? q(quote, name) : name;
  }
}
