package to.etc.weaveengine.viz;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.plan.Connection;
import to.etc.weaveengine.realize.Drc;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * SVG rendering of a board, its planar map and realised traces (viz/svg.py).
 *
 * <p>(Numbers are written with Java's rounding, which can differ from Python's in the last digit
 * where a value is exactly half-way: the picture is the same.)
 */
public final class Svg {
  public static final String[] NET_COLORS = {
    "#4f8dff", "#ff5a4a", "#34c46a", "#ffb02e", "#b06cff", "#22cfcf", "#ff7ac0", "#c8d44a"
  };

  /** Front, back, inner... */
  public static final String[] LAYER_COLORS = {"#e0483c", "#3c7be0", "#35b56a", "#c9a227"};

  private Svg() {}

  /** A design-rule finding to mark: where, what, and the wires. */
  public record Mark(double[] at, String kind, String wires) {}

  /** What {@link #exportSvg} draws beside the board; any field may be null. */
  public static final class Picture {
    public Map<Integer, List<double[]>> polylines;
    public Map<Integer, Integer> wireNet;
    public PlanarMap pmap;
    public List<double[][]> unrouted;
    public List<Mark> violations;
    public Double scale;
    public double padding = 20.0;
    public Map<Integer, Integer> wireLayer;
    public Map<Integer, Double> wireCap;
    public Map<Integer, List<List<double[]>>> teardrops;
  }

  private static String f2(double v) {
    return String.format(Locale.ROOT, "%.2f", v);
  }

  private static String f0(double v) {
    return String.format(Locale.ROOT, "%.0f", v);
  }

  private static String esc(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  /**
   * Picture of a routing result: traces, teardrops, vias, and dashed airwires for what is unrouted
   * ({@code export_result}). {@code mesh}: the planar map of the first layer too.
   */
  public static void exportResult(RoutingResult result, Path filename) throws IOException {
    exportResult(result, filename, false);
  }

  public static void exportResult(RoutingResult result, Path filename, boolean mesh)
      throws IOException {
    Map<Integer, double[]> centre = new HashMap<>();
    for (Pad p : result.board.pads) {
      centre.put(p.padId, p.centre());
    }
    Picture pic = new Picture();
    pic.polylines = result.polylines;
    pic.wireNet = result.wireNet;
    pic.pmap = mesh ? result.pmap() : null;
    pic.unrouted = new ArrayList<>();
    for (int w : result.unrouted) {
      Connection c = result.connections.get(w);
      pic.unrouted.add(new double[][] {centre.get(c.src), centre.get(c.dst)});
    }
    pic.violations = new ArrayList<>();
    for (Drc.Violation v : result.violations) {
      pic.violations.add(new Mark(v.at, v.kind, tuple(v.wires)));
    }
    pic.wireLayer = result.wireLayer;
    pic.wireCap = result.wireCap;
    pic.teardrops = result.teardrops;
    exportSvg(result.board, filename, pic);
  }

  /** A Python tuple of ints as {@code str} gives it: "(1, 2)", "(1,)". */
  static String tuple(int[] items) {
    StringBuilder sb = new StringBuilder("(");
    for (int i = 0; i < items.length; i++) {
      sb.append(i > 0 ? ", " : "").append(items[i]);
    }
    return sb.append(items.length == 1 ? ",)" : ")").toString();
  }

  /** Traces are coloured by net on a one-layer board and by layer otherwise. */
  public static void exportSvg(Board board, Path filename, Picture pic) throws IOException {
    Files.writeString(filename, render(board, pic), StandardCharsets.UTF_8);
  }

  public static String render(Board board, Picture pic) {
    Envelope env = board.outline.getEnvelopeInternal();
    double minX = env.getMinX();
    double minY = env.getMinY();
    double maxX = env.getMaxX();
    double maxY = env.getMaxY();
    double scale = pic.scale != null ? pic.scale : 900.0 / Math.max(maxX - minX, maxY - minY);
    double padding = pic.padding;
    double width = (maxX - minX) * scale + 2 * padding;
    double height = (maxY - minY) * scale + 2 * padding;
    boolean byLayer = board.layers.size() > 1;
    Map<Integer, Integer> wireNet = pic.wireNet == null ? Map.of() : pic.wireNet;
    Map<Integer, Integer> wireLayer = pic.wireLayer == null ? Map.of() : pic.wireLayer;

    interface Pts {
      String of(List<double[]> coords);
    }
    Pts pts =
        coords -> {
          StringBuilder sb = new StringBuilder();
          for (double[] p : coords) {
            if (!sb.isEmpty()) {
              sb.append(' ');
            }
            sb.append(f2((p[0] - minX) * scale + padding)).append(',').append(f2(height - ((p[1] - minY) * scale + padding)));
          }
          return sb.toString();
        };

    List<String> out = new ArrayList<>();
    out.add(
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + f0(width) + "\" height=\"" + f0(height)
            + "\" viewBox=\"0 0 " + f0(width) + " " + f0(height) + "\">");
    out.add("<rect width=\"" + f0(width) + "\" height=\"" + f0(height) + "\" fill=\"#121212\"/>");
    StringBuilder d = new StringBuilder();
    List<LineString> rings = new ArrayList<>();
    rings.add(board.outline.getExteriorRing());
    for (int i = 0; i < board.outline.getNumInteriorRing(); i++) {
      rings.add(board.outline.getInteriorRingN(i));
    }
    for (LineString r : rings) {
      if (!d.isEmpty()) {
        d.append(' ');
      }
      d.append('M').append(pts.of(coords(r))).append('Z');
    }
    out.add("<path d=\"" + d + "\" fill=\"#1b2a1f\" fill-rule=\"evenodd\" stroke=\"#7a8a7d\" stroke-width=\"1.5\"/>");
    for (Obstacle obs : board.obstacles) {
      out.add(
          "<polygon points=\"" + pts.of(coords(obs.shape.getExteriorRing()))
              + "\" fill=\"#3a1717\" stroke=\"#ff4d4d\" stroke-width=\"1\" stroke-dasharray=\"4,3\"/>");
    }
    PlanarMap pmap = pic.pmap;
    if (pmap != null) {
      for (int e = 0; e < pmap.numEdges; e++) {
        int u = pmap.edgeU(e);
        int v = pmap.edgeVv(e);
        int kind = pmap.edgeKind[e];
        String color = kind == 0 ? "#3d4a40" : (kind == 1 ? "#66705f" : "#8a7a30");
        String w = kind == 0 ? "0.5" : "0.8";
        out.add(
            "<polyline points=\""
                + pts.of(List.of(new double[] {pmap.vx[u], pmap.vy[u]}, new double[] {pmap.vx[v], pmap.vy[v]}))
                + "\" stroke=\"" + color + "\" stroke-width=\"" + w + "\" fill=\"none\"/>");
      }
    }
    // Back layers first, so the front layer is drawn on top.
    if (pic.polylines != null) {
      List<Map.Entry<Integer, List<double[]>>> lines = new ArrayList<>(pic.polylines.entrySet());
      lines.sort(Comparator.comparingInt(kv -> -wireLayer.getOrDefault(kv.getKey(), 0)));
      for (var kv : lines) {
        int wire = kv.getKey();
        int net = wireNet.getOrDefault(wire, wire);
        int layer = wireLayer.getOrDefault(wire, 0);
        String color = byLayer ? LAYER_COLORS[layer % LAYER_COLORS.length] : NET_COLORS[Math.floorMod(net, NET_COLORS.length)];
        double drawn = board.rules.drawn(net);
        if (pic.wireCap != null && pic.wireCap.containsKey(wire)) {
          drawn = board.rules.cappedIn(net, layer, 0L, pic.wireCap.get(wire));
        }
        double stroke = Math.max(1.0, drawn * scale);
        String label =
            "wire " + wire + " (net " + esc(board.netNames.getOrDefault(net, String.valueOf(net))) + ", " + board.layers.get(layer) + ")";
        out.add(
            "<polyline points=\"" + pts.of(kv.getValue()) + "\" fill=\"none\" stroke=\"" + color
                + "\" stroke-width=\"" + f2(stroke) + "\" stroke-linecap=\"round\" stroke-linejoin=\"round\" opacity=\"0.85\"><title>"
                + label + "</title></polyline>");
        if (pic.teardrops != null) {
          for (List<double[]> poly : pic.teardrops.getOrDefault(wire, List.of())) {
            out.add(
                "<polygon points=\"" + pts.of(poly.subList(0, Math.min(5, poly.size()))) + "\" fill=\"" + color
                    + "\" opacity=\"0.85\"/>");
          }
        }
      }
    }
    if (pic.unrouted != null) {
      for (double[][] ab : pic.unrouted) {
        out.add(
            "<polyline points=\"" + pts.of(List.of(ab[0], ab[1]))
                + "\" stroke=\"#ffffff\" stroke-width=\"1\" stroke-dasharray=\"5,4\" fill=\"none\" opacity=\"0.7\"/>");
      }
    }
    for (Pad pad : board.pads) {
      String color = pad.netId >= 0 ? NET_COLORS[pad.netId % NET_COLORS.length] : "#888888";
      String fill = pad.isVia ? "#b8c2cc" : "#d9b23c";
      String name = pad.name == null || pad.name.isEmpty() ? String.valueOf(pad.padId) : pad.name;
      out.add(
          "<polygon points=\"" + pts.of(coords(pad.shape.getExteriorRing())) + "\" fill=\"" + fill + "\" stroke=\""
              + color + "\" stroke-width=\"" + (pad.isVia ? 1 : 2) + "\"><title>" + (pad.isVia ? "via" : "pad") + " "
              + esc(name) + " (net " + esc(board.netNames.getOrDefault(pad.netId, String.valueOf(pad.netId)))
              + ")</title></polygon>");
      if (pad.isVia) {
        double[] c = pad.centre();
        out.add(
            "<circle cx=\"" + f2((c[0] - minX) * scale + padding) + "\" cy=\"" + f2(height - ((c[1] - minY) * scale + padding))
                + "\" r=\"" + f2(board.rules.viaDrill / 2 * scale) + "\" fill=\"#121212\"/>");
      }
    }
    if (pic.violations != null) {
      for (Mark v : pic.violations) {
        out.add(
            "<circle cx=\"" + f2((v.at()[0] - minX) * scale + padding) + "\" cy=\""
                + f2(height - ((v.at()[1] - minY) * scale + padding))
                + "\" r=\"7\" fill=\"none\" stroke=\"#ff00ff\" stroke-width=\"2\"><title>" + esc(v.kind()) + " "
                + esc(v.wires()) + "</title></circle>");
      }
    }
    out.add("</svg>");
    return String.join("\n", out);
  }

  private static List<double[]> coords(LineString r) {
    List<double[]> out = new ArrayList<>();
    for (Coordinate c : r.getCoordinates()) {
      out.add(new double[] {c.x, c.y});
    }
    return out;
  }
}
