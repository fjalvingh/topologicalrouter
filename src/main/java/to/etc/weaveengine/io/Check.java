package to.etc.weaveengine.io;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.geom.Spatial;
import to.etc.weaveengine.util.Num;

/**
 * Independent measurement of a written SES file against the DSN it was routed from (io/check.py).
 *
 * <p>Nothing here uses the router's own data: the session file is parsed back and the copper it
 * describes is measured with JTS against the pads (round pads as true circles), the other traces
 * and the board edge.
 */
public final class Check {
  private Check() {}

  /** What {@link #measure} found. */
  public static final class Measured {
    public double requiredClearance;
    public double requiredEdge;

    /**
     * Smallest copper gap, trace to a pad or fixed copper of another net (less what it asks beyond
     * the rule).
     */
    public double trackToPad = Double.POSITIVE_INFINITY;

    /** Smallest gap, trace copper to a keepout (which it may not enter). */
    public double trackToKeepout = Double.POSITIVE_INFINITY;

    /** Smallest copper gap between traces of different nets on a layer. */
    public double trackToTrack = Double.POSITIVE_INFINITY;

    /** Smallest gap, trace copper to the board edge. */
    public double trackToEdge = Double.POSITIVE_INFINITY;

    /** Net name -> widths used. */
    public Map<String, Set<Double>> widths = new LinkedHashMap<>();

    public List<String> wrongWidth = new ArrayList<>();
    public int crossings = 0;

    /** Includes the short wide traces that make up teardrops. */
    public int traces = 0;

    public int vias = 0;

    public Measured(double requiredClearance, double requiredEdge) {
      this.requiredClearance = requiredClearance;
      this.requiredEdge = requiredEdge;
    }

    public boolean ok() {
      double tol = 1.1e-3; // the router works to one micron
      return trackToPad >= requiredClearance - tol
          && trackToTrack >= requiredClearance - tol
          && trackToEdge >= requiredEdge - tol
          && trackToKeepout >= -tol
          && wrongWidth.isEmpty()
          && crossings == 0;
    }
  }

  /** A wire of a session, in mm. */
  public record Wire(String net, String layer, double width, List<double[]> points) {}

  /** A via of a session, in mm. */
  public record Via(String net, double x, double y) {}

  /** The wires and vias of a session. */
  public record Session(List<Wire> wires, List<Via> vias) {}

  /** (wires, vias) of a SES file in mm: wires are (net, layer, width, points), vias (net, x, y). */
  public static Session readSession(String path) throws IOException {
    List<Object> root =
        Dsn.parseSexpr(
            Files.readString(Path.of(path), StandardCharsets.UTF_8)
                .replace("\r\n", "\n")
                .replace('\r', '\n'));
    List<Object> routes = Dsn.child(root, "routes");
    List<Object> res = Dsn.child(routes, "resolution");
    String unit = Dsn.str(res.get(1)).toLowerCase(java.util.Locale.ROOT);
    double scale = Dsn.unitMm(unit) / Num.parse(res.get(2));
    List<Wire> wires = new ArrayList<>();
    List<Via> vias = new ArrayList<>();
    for (List<Object> net : Dsn.children(Dsn.child(routes, "network_out"), "net")) {
      String name = Dsn.str(net.get(1));
      for (List<Object> wire : Dsn.children(net, "wire")) {
        List<Object> p = Dsn.child(wire, "path");
        List<Double> nums = new ArrayList<>();
        for (Object v : p.subList(3, p.size())) {
          nums.add(Num.parse(v) * scale);
        }
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i + 1 < nums.size(); i += 2) {
          pts.add(new double[] {nums.get(i), nums.get(i + 1)});
        }
        wires.add(new Wire(name, Dsn.str(p.get(1)), Num.parse(p.get(2)) * scale, pts));
      }
      for (List<Object> via : Dsn.children(net, "via")) {
        vias.add(
            new Via(name, Num.parse(via.get(2)) * scale, Num.parse(via.get(3)) * scale));
      }
    }
    return new Session(wires, vias);
  }

  /** {@link #measure(Design, String, Double, Double)} against the board's rules. */
  public static Measured measure(Design design, String sesPath) throws IOException {
    return measure(design, sesPath, null, null);
  }

  private record Layered(Geometry shape, Set<Integer> layers, boolean everywhere) {
    boolean on(int layer) {
      return everywhere || layers == null || layers.contains(layer);
    }
  }

  /**
   * Measures the session against {@code clearance} and {@code edge} (null: the board's rules).
   */
  public static Measured measure(Design design, String sesPath, Double clearance, Double edge)
      throws IOException {
    Board board = design.board;
    Rules rules = board.rules;
    double cl = clearance == null ? rules.clearance : clearance;
    double ed = edge == null ? rules.edgeClearanceOrDefault() : edge;
    Measured out = new Measured(cl, ed);
    Session session = readSession(sesPath);
    out.traces = session.wires().size();
    out.vias = session.vias().size();
    Geometry outline = board.outline.getBoundary(); // the edge and its cutouts
    Map<String, Integer> layerIndex = new LinkedHashMap<>();
    for (int i = 0; i < board.layers.size(); i++) {
      layerIndex.put(board.layers.get(i), i);
    }
    Map<Integer, String> netNames = design.netNames();
    // Pads and fixed copper (each with its layers), then the session's vias (on every layer). A
    // keepout is held to what the CAD tool asks of it: no copper inside (KiCad writes a hole
    // without copper as a keepout that includes the hole clearance already). The router keeps
    // the clearance from keepouts as well, except where a pad of the design meets one.
    // Copper of no net (text, a logo) is held to the clearance like a pad. What an item
    // asks beyond the rule (a local clearance, a hole's, its net's class) counts against the gap to
    // it, and a trace of a class that asks more than both keeps that: every gap is given as against
    // the default class's rule.
    java.util.function.IntToDoubleFunction classWant =
        net -> rules.netClearance.containsKey(net) ? rules.netClearance.get(net) - rules.margin : cl;
    List<Layered> pads = new ArrayList<>();
    List<String> padNet = new ArrayList<>();
    List<Double> beyond = new ArrayList<>();
    for (Pad p : board.pads) {
      Geometry g =
          p.radius != null && p.radius != 0.0
              ? Geo.buffer(Geo.point(p.centre()[0], p.centre()[1]), p.radius, 32)
              : p.shape;
      pads.add(new Layered(g, p.layers, false));
      padNet.add(p.netId >= 0 ? netNames.getOrDefault(p.netId, "") : null);
      beyond.add(Math.max(0.0, Math.max(p.clearance, classWant.applyAsDouble(p.netId)) - cl));
    }
    List<Obstacle> keepouts = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      if (o.netId >= 0 || o.copper) {
        pads.add(new Layered(o.shape, o.layers, false));
        padNet.add(o.netId >= 0 ? netNames.getOrDefault(o.netId, "") : null);
        beyond.add(Math.max(0.0, Math.max(o.clearance, classWant.applyAsDouble(o.netId)) - cl));
      } else {
        keepouts.add(o);
      }
    }
    for (Via v : session.vias()) {
      Geometry circle = Geo.buffer(Geo.point(v.x(), v.y()), rules.viaDiameter / 2.0, 32);
      pads.add(new Layered(circle, null, true));
      padNet.add(v.net());
      beyond.add(
          Math.max(
              0.0,
              Math.max(rules.viaClearance, classWant.applyAsDouble(design.netIds.getOrDefault(v.net(), -1)))
                  - cl));
    }
    List<Geometry> geoms = new ArrayList<>();
    for (Layered l : pads) {
      geoms.add(l.shape());
    }
    Spatial.Tree tree = new Spatial.Tree(geoms);
    record Item(String net, double width, LineString line, double beyond) {}
    Map<String, List<Item>> byLayer = new LinkedHashMap<>();
    for (Wire w : session.wires()) {
      String net = w.net();
      double width = w.width();
      int layer = layerIndex.getOrDefault(w.layer(), 0);
      out.widths.computeIfAbsent(net, k -> new LinkedHashSet<>()).add(Num.round(width, 6));
      // narrowed to reach its pads: down to the rules' least
      double want =
          Math.min(
              rules.width(design.netIds.getOrDefault(net, -1)),
              rules.minWidth != 0.0 ? rules.minWidth : Double.POSITIVE_INFINITY);
      if (width < want - 1e-6) { // wider is fine: teardrops are written as short, wide traces
        out.wrongWidth.add(net);
      }
      LineString line = Geo.line(w.points());
      double mine = Math.max(0.0, classWant.applyAsDouble(design.netIds.getOrDefault(net, -1)) - cl);
      byLayer.computeIfAbsent(w.layer(), k -> new ArrayList<>()).add(new Item(net, width, line, mine));
      out.trackToEdge = Math.min(out.trackToEdge, line.distance(outline) - width / 2.0);
      for (Obstacle o : keepouts) {
        if (o.on(layer)) {
          out.trackToKeepout = Math.min(out.trackToKeepout, line.distance(o.shape) - width / 2.0);
        }
      }
      for (int i : tree.dwithin(line, rules.widestClearance() + width / 2.0 + 1.0)) {
        if (!Objects.equals(padNet.get(i), net) && pads.get(i).on(layer)) {
          out.trackToPad =
              Math.min(
                  out.trackToPad,
                  line.distance(pads.get(i).shape()) - width / 2.0 - Math.max(beyond.get(i), mine));
        }
      }
    }
    for (List<Item> items : byLayer.values()) {
      List<LineString> lines = new ArrayList<>();
      for (Item it : items) {
        lines.add(it.line());
      }
      Spatial.Tree t = new Spatial.Tree(lines);
      for (int i = 0; i < lines.size(); i++) {
        for (int j : t.dwithin(lines.get(i), rules.widestClearance() + 2.0)) {
          if (i < j && !items.get(i).net().equals(items.get(j).net())) {
            if (lines.get(i).crosses(lines.get(j))) {
              out.crossings++;
            }
            out.trackToTrack =
                Math.min(
                    out.trackToTrack,
                    lines.get(i).distance(lines.get(j))
                        - (items.get(i).width() + items.get(j).width()) / 2.0
                        - Math.max(items.get(i).beyond(), items.get(j).beyond()));
          }
        }
      }
    }
    return out;
  }

  /** {@code float(rules.get(key, 0.0))} of a JSON value (null is a TypeError). */
  private static double get(JsonObject rules, String key) {
    JsonElement v = rules.get(key);
    if (v == null) {
      return 0.0;
    }
    if (v.isJsonPrimitive()) {
      JsonPrimitive p = v.getAsJsonPrimitive();
      if (p.isBoolean()) {
        return p.getAsBoolean() ? 1.0 : 0.0;
      }
      if (p.isNumber()) {
        return p.getAsDouble();
      }
      return Num.parse(p.getAsString());
    }
    throw new ClassCastException(
        "float() argument must be a string or a real number, not '" + v + "'");
  }

  /** Board-level minimums from a .kicad_pro file that a DSN does not carry. */
  public static Map<String, Double> kicadProjectRules(String path) throws IOException {
    JsonObject rules = Kicad.projectRulesNode(path);
    Map<String, Double> out = new LinkedHashMap<>();
    out.put("edge_clearance", get(rules, "min_copper_edge_clearance"));
    out.put("hole_clearance", get(rules, "min_hole_clearance"));
    out.put("min_clearance", get(rules, "min_clearance"));
    out.put("min_track_width", get(rules, "min_track_width"));
    return out;
  }
}
