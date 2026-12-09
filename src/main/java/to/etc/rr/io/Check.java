package to.etc.rr.io;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;
import to.etc.rr.util.Num;

/**
 * Independent measurement of a written SES file against the DSN it was routed from.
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

    /** Vias whose copper is in an area that forbids vias ({@code Board.viaKeepouts}). */
    public int viasInKeepout = 0;

    /**
     * Smallest copper gap between two vias of different nets, less what their classes ask beyond
     * the rule (a via is not a trace, so the trace measures above do not see it).
     */
    public double viaToVia = Double.POSITIVE_INFINITY;

    /** Smallest gap between the holes of two vias, of one net or of two. */
    public double holeToHole = Double.POSITIVE_INFINITY;

    /** What the rules ask of it. */
    public double requiredHoles = 0.0;

    /**
     * Smallest copper gap, a via to a pad or fixed copper of another net, less what the two ask
     * beyond the rule (the via's hole clearance among it).
     */
    public double viaToPad = Double.POSITIVE_INFINITY;

    /** Smallest gap, a via's copper to the board edge. */
    public double viaToEdge = Double.POSITIVE_INFINITY;

    /** Smallest gap, a via's copper to a keepout that forbids vias as well as traces. */
    public double viaToKeepout = Double.POSITIVE_INFINITY;

    /**
     * Traces and vias that are not on the board: a trace's line not inside the outline (in a
     * cutout, or beyond the edge: its distance to the edge's lines alone would pass), a via's
     * centre likewise.
     */
    public int outside = 0;

    /**
     * Where each smallest gap was found, by the measure's name ("trace-trace", "trace-pad",
     * "via-pad"): the nets and the place, for the line that says a session breaks a rule.
     */
    public Map<String, String> where = new LinkedHashMap<>();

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
          && crossings == 0
          && viasInKeepout == 0
          && viaToVia >= requiredClearance - tol
          && holeToHole >= requiredHoles - tol
          && viaToPad >= requiredClearance - tol
          && viaToEdge >= requiredEdge - tol
          && viaToKeepout >= -tol
          && outside == 0;
    }
  }

  /**
   * What {@code m} found wrong of the vias against pads, keepouts and the edge, and of copper off
   * the board, for the line that gives the measures ("; a via ..."); empty where nothing is.
   */
  public static String viasSaid(Measured m) {
    double tol = 1.1e-3;
    StringBuilder out = new StringBuilder();
    if (m.viaToPad < m.requiredClearance - tol) {
      out.append("; a via ").append(Num.fixed(m.viaToPad, 4)).append(" from a pad or copper of another net (rule ")
          .append(Num.g(m.requiredClearance)).append(")");
    }
    if (m.viaToEdge < m.requiredEdge - tol) {
      out.append("; a via ").append(Num.fixed(m.viaToEdge, 4)).append(" from the edge (rule ").append(Num.g(m.requiredEdge)).append(")");
    }
    if (m.viaToKeepout < -tol) {
      out.append("; a via ").append(Num.fixed(-m.viaToKeepout, 4)).append(" inside a keepout");
    }
    if (m.outside > 0) {
      out.append("; ").append(m.outside).append(m.outside == 1 ? " trace or via" : " traces or vias").append(" off the board");
    }
    return out.toString();
  }

  /** "NET and NET on LAYER at (x, y)": the place of a gap between {@code a} and {@code b}, at a's nearest point. */
  private static String place(String netA, String netB, String layer, Geometry a, Geometry b) {
    org.locationtech.jts.geom.Coordinate c = org.locationtech.jts.operation.distance.DistanceOp.nearestPoints(a, b)[0];
    return (netA == null ? "copper of no net" : netA) + " and " + (netB == null ? "copper of no net" : netB) + " on " + layer
        + " at (" + Num.fixed(c.x, 3) + ", " + Num.fixed(c.y, 3) + ")";
  }

  /**
   * Where the gaps of {@code m} that break the rule were found (" [trace-trace: A and B on F.Cu at
   * (x, y)]"), for the line that gives the measures; empty for a clean session.
   */
  public static String whereSaid(Measured m) {
    double tol = 1.1e-3;
    StringBuilder out = new StringBuilder();
    for (var e : m.where.entrySet()) {
      double v = switch (e.getKey()) {
        case "trace-trace" -> m.trackToTrack;
        case "trace-pad" -> m.trackToPad;
        default -> m.viaToPad;
      };
      if (v < m.requiredClearance - tol) {
        out.append(" [").append(e.getKey()).append(": ").append(e.getValue()).append("]");
      }
    }
    return out.toString();
  }

  /** A wire of a session, in mm. */
  public record Wire(String net, String layer, double width, List<double[]> points) {}

  /** A via of a session, in mm: its size from its padstack in the session (0: not given, the default's). */
  public record Via(String net, double x, double y, double diameter, double drill) {
    public Via(String net, double x, double y) {
      this(net, x, y, 0.0, 0.0);
    }

    /** Its diameter, or the board's default via's where the session gave none. */
    public double diameterOr(Rules rules) {
      return diameter > 0.0 ? diameter : rules.viaDiameter;
    }

    /** Its drill, or the board's default via's where the session gave none. */
    public double drillOr(Rules rules) {
      return drill > 0.0 ? drill : rules.viaDrill;
    }
  }

  /** The wires and vias of a session. */
  public record Session(List<Wire> wires, List<Via> vias) {}

  /** The drill in a via padstack's name ({@code Via[0-3]_600:300_um}), in um. */
  private static final java.util.regex.Pattern DRILL =
      java.util.regex.Pattern.compile("_(\\d+(?:\\.\\d+)?):(\\d+(?:\\.\\d+)?)_um");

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
    // the via padstacks of the session: name -> {diameter (its largest circle), drill (from its name)}
    Map<String, double[]> stacks = new LinkedHashMap<>();
    List<Object> lib = Dsn.child(routes, "library_out");
    if (lib != null) {
      for (List<Object> ps : Dsn.children(lib, "padstack")) {
        double d = 0.0;
        for (List<Object> sh : Dsn.children(ps, "shape")) {
          List<Object> c = Dsn.child(sh, "circle");
          if (c != null && c.size() > 2) {
            d = Math.max(d, Num.parse(c.get(2)) * scale);
          }
        }
        java.util.regex.Matcher m = DRILL.matcher(Dsn.str(ps.get(1)));
        stacks.put(Dsn.str(ps.get(1)), new double[] {d, m.find() ? Num.parse(m.group(2)) / 1000.0 : 0.0});
      }
    }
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
        double[] st = stacks.getOrDefault(Dsn.str(via.get(1)), new double[] {0.0, 0.0});
        vias.add(
            new Via(name, Num.parse(via.get(2)) * scale, Num.parse(via.get(3)) * scale, st[0], st[1]));
      }
    }
    return new Session(wires, vias);
  }

  /** {@link #measure(Design, String, Double, Double)} against the board's rules. */
  public static Measured measure(Design design, String sesPath) throws IOException {
    return measure(design, sesPath, null, null);
  }

  /** {@code tied}: the nets of a net tie whose copper this is, which may touch it. */
  private record Layered(Geometry shape, Set<Integer> layers, boolean everywhere, Set<String> tied) {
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
    // the default class's rule. What two items keep is the larger of their classes' clearances,
    // which may be less than the default class's (two nets of a class with a smaller one); and a
    // pad with a clearance of its own in its file is held to that in place of the classes', also
    // where it is less (as KiCad holds it; T22).
    java.util.function.IntToDoubleFunction classWant =
        net -> rules.netClearance.containsKey(net) ? rules.netClearance.get(net) - rules.margin : cl;
    List<Layered> pads = new ArrayList<>();
    List<String> padNet = new ArrayList<>();
    List<Double> beyond = new ArrayList<>();
    List<Double> given = new ArrayList<>(); // (a pad's own clearance from its file where it replaces the classes': else NaN)
    for (Pad p : board.pads) {
      Geometry g =
          p.radius != null && p.radius != 0.0
              ? Geo.buffer(Geo.point(p.centre()[0], p.centre()[1]), p.radius, 32)
              : p.shape;
      pads.add(new Layered(g, p.layers, false, Set.of()));
      padNet.add(p.netId >= 0 ? netNames.getOrDefault(p.netId, "") : null);
      beyond.add(Math.max(p.clearance, classWant.applyAsDouble(p.netId)) - cl);
      // (with a clearance of its own: that, or what its hole or its mask opening needs if more)
      given.add(p.override > 0 ? Math.max(p.override, p.clearance > p.override + 1e-9 ? p.clearance : 0.0) - cl : Double.NaN);
    }
    List<Obstacle> keepouts = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      if (o.netId >= 0 || o.copper) {
        Set<String> tied = new LinkedHashSet<>();
        for (int n : o.tied) {
          tied.add(netNames.getOrDefault(n, ""));
        }
        pads.add(new Layered(o.shape, o.layers, false, tied));
        padNet.add(o.netId >= 0 ? netNames.getOrDefault(o.netId, "") : null);
        beyond.add(Math.max(o.clearance, classWant.applyAsDouble(o.netId)) - cl);
        given.add(Double.NaN);
      } else {
        keepouts.add(o);
      }
    }
    for (Via v : session.vias()) {
      Geometry circle = Geo.buffer(Geo.point(v.x(), v.y()), v.diameterOr(rules) / 2.0, 32);
      pads.add(new Layered(circle, null, true, Set.of()));
      padNet.add(v.net());
      beyond.add(
          Math.max(rules.viaClearanceFor(v.diameterOr(rules), v.drillOr(rules)), classWant.applyAsDouble(design.netIds.getOrDefault(v.net(), -1)))
              - cl);
      given.add(Double.NaN);
    }
    List<Geometry> geoms = new ArrayList<>();
    for (Layered l : pads) {
      geoms.add(l.shape());
    }
    Spatial.Tree tree = new Spatial.Tree(geoms);
    // The vias themselves: none in an area that forbids them, their holes apart.
    out.requiredHoles = rules.holeToHole;
    Geometry noVias = board.viaKeepouts.isEmpty() ? null : Geo.union(board.viaKeepouts);
    List<Via> drilled = session.vias();
    for (int i = 0; i < drilled.size(); i++) {
      Via v = drilled.get(i);
      if (noVias != null
          && noVias.distance(Geo.point(v.x(), v.y())) < v.diameterOr(rules) / 2.0 - 1.1e-3) {
        out.viasInKeepout++;
      }
      for (int j = i + 1; j < drilled.size(); j++) {
        Via u = drilled.get(j);
        double apart = Geo.hypot(v.x() - u.x(), v.y() - u.y());
        out.holeToHole = Math.min(out.holeToHole, apart - (v.drillOr(rules) + u.drillOr(rules)) / 2.0);
        if (!rules.local() && !Objects.equals(v.net(), u.net())) { // (with local rules: measureLocal)
          double beyondBoth =
              Math.max(
                      classWant.applyAsDouble(design.netIds.getOrDefault(v.net(), -1)),
                      classWant.applyAsDouble(design.netIds.getOrDefault(u.net(), -1)))
                  - cl;
          out.viaToVia =
              Math.min(out.viaToVia, apart - (v.diameterOr(rules) + u.diameterOr(rules)) / 2.0 - beyondBoth);
        }
      }
    }
    // Each via's copper against the edge and the keepouts that forbid vias, and (without local
    // rules; with them: measureLocal) against the pads and fixed copper of other nets. Nothing on
    // the board that is not on it.
    org.locationtech.jts.geom.prep.PreparedGeometry onBoard =
        org.locationtech.jts.geom.prep.PreparedGeometryFactory.prepare(board.outline);
    int firstVia = pads.size() - drilled.size();
    for (int i = 0; i < drilled.size(); i++) {
      Via v = drilled.get(i);
      double r = v.diameterOr(rules) / 2.0;
      org.locationtech.jts.geom.Point c = Geo.point(v.x(), v.y());
      out.viaToEdge = Math.min(out.viaToEdge, c.distance(outline) - r);
      if (!onBoard.covers(c)) {
        out.outside++;
      }
      for (Obstacle o : keepouts) {
        if (!o.tracesOnly) {
          out.viaToKeepout = Math.min(out.viaToKeepout, c.distance(o.shape) - r);
        }
      }
      if (rules.local()) {
        continue;
      }
      for (int j : tree.dwithin(pads.get(firstVia + i).shape(), rules.widestClearance() + 1.0)) {
        if (j >= firstVia || Objects.equals(padNet.get(j), v.net()) || pads.get(j).tied().contains(v.net())) {
          continue; // (another via: above; its own net's copper)
        }
        // (a pad's own clearance stands in place of the classes'; the via's hole asks what it asks)
        double mine = beyond.get(firstVia + i);
        double asks =
            Double.isNaN(given.get(j))
                ? Math.max(beyond.get(j), mine)
                : Math.max(given.get(j), rules.viaClearanceFor(v.diameterOr(rules), v.drillOr(rules)) - cl);
        double gap = c.distance(pads.get(j).shape()) - r - asks;
        if (gap < out.viaToPad) {
          out.viaToPad = gap;
          out.where.put("via-pad", place(v.net(), padNet.get(j), "every layer", c, pads.get(j).shape()));
        }
      }
    }
    for (Wire w : session.wires()) {
      if (w.points().size() >= 2 && !onBoard.covers(Geo.line(w.points()))) {
        out.outside++;
      }
    }
    if (rules.local()) {
      measureLocal(design, session, out, cl, outline, layerIndex, pads, padNet, keepouts, tree, given);
      return out;
    }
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
      double mine = classWant.applyAsDouble(design.netIds.getOrDefault(net, -1)) - cl;
      byLayer.computeIfAbsent(w.layer(), k -> new ArrayList<>()).add(new Item(net, width, line, mine));
      out.trackToEdge = Math.min(out.trackToEdge, line.distance(outline) - width / 2.0);
      for (Obstacle o : keepouts) {
        if (o.on(layer)) {
          out.trackToKeepout = Math.min(out.trackToKeepout, line.distance(o.shape) - width / 2.0);
        }
      }
      for (int i : tree.dwithin(line, rules.widestClearance() + width / 2.0 + 1.0)) {
        if (!Objects.equals(padNet.get(i), net) && pads.get(i).on(layer) && !pads.get(i).tied().contains(net)) {
          double asks = Double.isNaN(given.get(i)) ? Math.max(beyond.get(i), mine) : given.get(i);
          double gap = line.distance(pads.get(i).shape()) - width / 2.0 - asks;
          if (gap < out.trackToPad) {
            out.trackToPad = gap;
            out.where.put("trace-pad", place(net, padNet.get(i), w.layer(), line, pads.get(i).shape()));
          }
        }
      }
    }
    for (var onLayer : byLayer.entrySet()) {
      String layerName = onLayer.getKey();
      List<Item> items = onLayer.getValue();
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
            double gap =
                lines.get(i).distance(lines.get(j))
                    - (items.get(i).width() + items.get(j).width()) / 2.0
                    - Math.max(items.get(i).beyond(), items.get(j).beyond());
            if (gap < out.trackToTrack) {
              out.trackToTrack = gap;
              out.where.put("trace-trace", place(items.get(i).net(), items.get(j).net(), layerName, lines.get(i), lines.get(j)));
            }
          }
        }
      }
    }
    return out;
  }

  /**
   * The traces measured where local rules hold ({@code board.Locals}): segment by segment, as KiCad
   * holds each, the clearance of a pair being what the rules give the two (which may be less than
   * the default class's, or more); every gap is still given as against the default class's rule.
   */
  private static void measureLocal(
      Design design,
      Session session,
      Measured out,
      double cl,
      Geometry outline,
      Map<String, Integer> layerIndex,
      List<Layered> pads,
      List<String> padNet,
      List<Obstacle> keepouts,
      Spatial.Tree tree,
      List<Double> given) {
    Board board = design.board;
    Rules rules = board.rules;
    // The rules' side of each pad, obstacle and via (in the order of pads), per layer.
    List<Integer> net = new ArrayList<>();
    List<Integer> kind = new ArrayList<>();
    List<Double> own = new ArrayList<>();
    for (Pad p : board.pads) {
      net.add(p.netId);
      kind.add(p.isVia ? Locals.VIA : Locals.PAD);
      own.add(p.clearance);
    }
    for (Obstacle o : board.obstacles) {
      if (o.netId >= 0 || o.copper) {
        net.add(o.netId);
        kind.add(Locals.OTHER);
        own.add(o.clearance);
      }
    }
    for (Via v : session.vias()) {
      net.add(design.netIds.getOrDefault(v.net(), -1));
      kind.add(Locals.VIA);
      own.add(rules.viaClearanceFor(v.diameterOr(rules), v.drillOr(rules)));
    }
    Map<Long, Locals.Side> sides = new HashMap<>();
    java.util.function.BiFunction<Integer, Integer, Locals.Side> sideOf =
        (i, layer) ->
            sides.computeIfAbsent(
                ((long) i << 8) | layer,
                k -> Rules.side(net.get(i), kind.get(i), layer, rules.maskOf(pads.get(i).shape(), layer)));
    // Vias of two nets: what the rules ask between them where they stand, on the layer that asks most.
    List<Via> vias = session.vias();
    int first = pads.size() - vias.size();
    for (int i = 0; i < vias.size(); i++) {
      Via v = vias.get(i);
      for (int j = i + 1; j < vias.size(); j++) {
        Via u = vias.get(j);
        double apart = Geo.hypot(v.x() - u.x(), v.y() - u.y());
        if (Objects.equals(v.net(), u.net()) || apart > rules.widestAny() + 2.0) {
          continue;
        }
        double asks = 0.0;
        for (int layer = 0; layer < board.layers.size(); layer++) {
          asks = Math.max(asks, rules.pair(sideOf.apply(first + i, layer), sideOf.apply(first + j, layer)) - rules.margin);
        }
        out.viaToVia = Math.min(out.viaToVia, apart - (v.diameterOr(rules) + u.diameterOr(rules)) / 2.0 - (asks - cl));
      }
    }
    // A via against the pads and fixed copper of other nets: on each layer the pad is on, what the
    // rules ask of the two there, or the pad's own clearance from its file in its place; and what
    // either asks of its own (the via's hole).
    for (int i = 0; i < vias.size(); i++) {
      Via v = vias.get(i);
      double r = v.diameterOr(rules) / 2.0;
      org.locationtech.jts.geom.Point c = Geo.point(v.x(), v.y());
      for (int j : tree.dwithin(pads.get(first + i).shape(), rules.widestAny() + 1.0)) {
        if (j >= first || Objects.equals(padNet.get(j), v.net()) || pads.get(j).tied().contains(v.net())) {
          continue;
        }
        double gap = c.distance(pads.get(j).shape()) - r;
        for (int layer = 0; layer < board.layers.size(); layer++) {
          if (!pads.get(j).on(layer)) {
            continue;
          }
          double asks = rules.pair(sideOf.apply(first + i, layer), sideOf.apply(j, layer)) - rules.margin;
          asks = Math.max(asks, own.get(j));
          if (!Double.isNaN(given.get(j))) {
            asks = given.get(j) + cl;
          }
          asks = Math.max(asks, own.get(first + i));
          if (gap - (asks - cl) < out.viaToPad) {
            out.viaToPad = gap - (asks - cl);
            out.where.put("via-pad", place(v.net(), padNet.get(j), board.layers.get(layer), c, pads.get(j).shape()));
          }
        }
      }
    }
    record Item(String net, double width, LineString line, Locals.Side side) {}
    Map<String, List<Item>> byLayer = new LinkedHashMap<>();
    for (Wire w : session.wires()) {
      String name = w.net();
      int id = design.netIds.getOrDefault(name, -1);
      double width = w.width();
      int layer = layerIndex.getOrDefault(w.layer(), 0);
      out.widths.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(Num.round(width, 6));
      List<double[]> pts = w.points();
      boolean narrow = false;
      for (int s = 0; s + 1 < pts.size(); s++) {
        LineString seg = Geo.line(pts.get(s), pts.get(s + 1));
        if (seg.getLength() == 0.0) {
          continue;
        }
        // (the areas its copper touches, not its centre line alone: KiCad holds a track to an
        // area's rule where any of its copper is in the area. Mainboard with pairs.neck,
        // 2026-12-09: a pair's trace 0.205 wide leaving NECK_JACK, its centre line 0.01 outside
        // and its copper 0.09 inside, 0.103 from another net where the area asks 0.1 and its
        // class 0.2: no error to KiCad, a violation to the centre line)
        long[] mask = rules.maskOf(Geo.buffer(seg, width / 2.0), layer);
        // narrowed to reach its pads, or by a local rule: down to the rules' least there. Each
        // segment against what holds where it lies (the least over the whole wire would let a
        // wire from an area that allows a narrow trace keep that width in one that does not)
        double want =
            Math.min(
                rules.widthIn(id, layer, mask[0]),
                rules.minWidth != 0.0
                    ? rules.leastIn(id, layer, mask[0])
                    : Double.POSITIVE_INFINITY);
        narrow |= width < want - 1e-6; // wider is fine: teardrops are written as short, wide traces
        Locals.Side side = Rules.side(id, Locals.TRACK, layer, mask);
        byLayer.computeIfAbsent(w.layer(), k -> new ArrayList<>()).add(new Item(name, width, seg, side));
        out.trackToEdge = Math.min(out.trackToEdge, seg.distance(outline) - width / 2.0);
        for (Obstacle o : keepouts) {
          if (o.on(layer)) {
            out.trackToKeepout = Math.min(out.trackToKeepout, seg.distance(o.shape) - width / 2.0);
          }
        }
        for (int i : tree.dwithin(seg, rules.widestAny() + width / 2.0 + 1.0)) {
          if (!Objects.equals(padNet.get(i), name) && pads.get(i).on(layer) && !pads.get(i).tied().contains(name)) {
            double pair = rules.pair(side, sideOf.apply(i, layer)) - rules.margin;
            double asks = own.get(i) > 0 ? Math.max(pair, own.get(i)) : pair;
            if (!Double.isNaN(given.get(i))) {
              asks = given.get(i) + cl; // (the pad's own clearance from its file, in place of the classes')
            }
            double gap = seg.distance(pads.get(i).shape()) - width / 2.0 - (asks - cl);
            if (gap < out.trackToPad) {
              out.trackToPad = gap;
              out.where.put("trace-pad", place(name, padNet.get(i), w.layer(), seg, pads.get(i).shape()));
            }
          }
        }
      }
      if (narrow) {
        out.wrongWidth.add(name);
      }
    }
    for (var onLayer : byLayer.entrySet()) {
      String layerName = onLayer.getKey();
      List<Item> items = onLayer.getValue();
      List<LineString> lines = new ArrayList<>();
      for (Item it : items) {
        lines.add(it.line());
      }
      Spatial.Tree t = new Spatial.Tree(lines);
      for (int i = 0; i < lines.size(); i++) {
        for (int j : t.dwithin(lines.get(i), rules.widestAny() + 2.0)) {
          if (i < j && !items.get(i).net().equals(items.get(j).net())) {
            if (lines.get(i).crosses(lines.get(j))) {
              out.crossings++;
            }
            double pair = rules.pair(items.get(i).side(), items.get(j).side()) - rules.margin;
            double gap =
                lines.get(i).distance(lines.get(j)) - (items.get(i).width() + items.get(j).width()) / 2.0 - (pair - cl);
            if (gap < out.trackToTrack) {
              out.trackToTrack = gap;
              out.where.put("trace-trace", place(items.get(i).net(), items.get(j).net(), layerName, lines.get(i), lines.get(j)));
            }
          }
        }
      }
    }
  }

  /** The number under {@code key}, 0.0 if there is none (a JSON null is an error). */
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
    out.put("edge_clearance", Kicad.SEVERITY && Kicad.ignored(path, "copper_edge_clearance") ? Kicad.IGNORED_EDGE : get(rules, "min_copper_edge_clearance"));
    out.put("hole_clearance", get(rules, "min_hole_clearance"));
    out.put("min_clearance", get(rules, "min_clearance"));
    out.put("min_track_width", get(rules, "min_track_width"));
    return out;
  }
}
