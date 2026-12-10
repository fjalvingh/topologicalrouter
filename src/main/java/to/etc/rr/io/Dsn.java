package to.etc.rr.io;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.operation.buffer.BufferParameters;
import to.etc.rr.board.Board;
import to.etc.rr.board.Component;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.Num;

/**
 * Specctra DSN reader and a minimal writer.
 *
 * <p>Reads the sections the router needs: boundary, rules, keepouts, placement, library (images and
 * padstacks), network and fixed wiring. v1 routes a single layer, so pads are taken from one signal
 * layer.
 *
 * <p><b>S-expressions</b>: a list is a {@code List<Object>} whose elements are {@code String}
 * atoms (quotes removed) and nested lists. Where a list stands where a string is expected, or
 * the other way round, the reader fails with a ClassCastException, which {@link #readDsn} reports
 * as an unreadable file.
 *
 * <p>The board model holds an obstacle's shape as a {@code Polygon}. A shape that is several
 * polygons (a keepout drawn as a polygon that crosses itself, say) becomes one obstacle for each
 * of them, in order, with the same net, layers and clearance. (None of the boards in {@code
 * boards/} has one.)
 */
public final class Dsn {
  private Dsn() {}

  /** A text file as UTF-8, bytes that are not UTF-8 replaced, and every line end made "\n". */
  public static String readText(Path path) throws IOException {
    String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }

  /** Millimetres per DSN unit. */
  public static final Map<String, Double> UNIT_MM;

  static {
    Map<String, Double> m = new LinkedHashMap<>();
    m.put("mm", 1.0);
    m.put("um", 1e-3);
    m.put("mil", 0.0254);
    m.put("inch", 25.4);
    m.put("cm", 10.0);
    UNIT_MM = Collections.unmodifiableMap(m);
  }

  /** How many mm the DSN's {@code unit} is; an unknown unit throws NoSuchElementException. */
  static double unitMm(String unit) {
    Double v = UNIT_MM.get(unit);
    if (v == null) {
      throw new NoSuchElementException("'" + unit + "'");
    }
    return v;
  }

  // -- the s-expression -----------------------------------------------------------

  private static final Pattern STRING_QUOTE =
      Pattern.compile("\\(string_quote[\\s\\x1c-\\x1f\\x85\\xa0\\u1680\\u2000-\\u200a"
          + "\\u2028\\u2029\\u202f\\u205f\\u3000]+(\\S)\\)");

  /**
   * The character {@code text} (a DSN, a session) says it quotes its strings with ({@code
   * (string_quote ')}); the double quote where it says nothing.
   */
  public static char quoteOf(String text) {
    java.util.regex.Matcher m = STRING_QUOTE.matcher(text);
    return m.find() ? m.group(1).charAt(0) : '"';
  }

  /**
   * Tiny s-expression reader. Returns nested lists of strings.
   *
   * <p>The tokens are those of the pattern {@code [()]|(?:"(?:[^"\\]|\\.)*"|[^\s()"]+)+}, with
   * the quotes taken off each quoted part; they are found by hand, not with the pattern (Java's
   * regex engine recurses on long quoted strings). A token may join quoted and bare parts, as in
   * the pin reference "Out-I"-1. A quote that is never closed is skipped, as the pattern skips it.
   *
   * <p>Text that does not start with a list is refused (IllegalArgumentException), which every
   * caller treats as not a DSN (or not a KiCad board).
   */
  public static List<Object> parseSexpr(String text) {
    // (the file's own quote character: one that is not the double quote was left on the names, and
    // a quoted name with a space in it fell apart into two)
    // It holds from where the file says it; before that the standard's double quote.
    java.util.regex.Matcher said = STRING_QUOTE.matcher(text);
    char declared = '"';
    int from = Integer.MAX_VALUE;
    if (said.find()) {
      declared = said.group(1).charAt(0);
      from = said.start();
    }
    text = STRING_QUOTE.matcher(text).replaceAll(""); // (a bare quote, which would open a string)
    List<List<Object>> stack = new ArrayList<>();
    stack.add(new ArrayList<>());
    int n = text.length();
    int i = 0;
    StringBuilder value = new StringBuilder();
    while (i < n) {
      char c = text.charAt(i);
      if (c == '(') {
        stack.add(new ArrayList<>());
        i++;
        continue;
      }
      if (c == ')') {
        List<Object> done = stack.remove(stack.size() - 1);
        if (stack.isEmpty()) {
          throw new IllegalArgumentException("unbalanced ')' in DSN");
        }
        stack.get(stack.size() - 1).add(done);
        i++;
        continue;
      }
      int j = i;
      char quote = i >= from ? declared : '"';
      value.setLength(0);
      while (j < n) {
        char d = text.charAt(j);
        if (d == quote) {
          int end = quoted(text, j, quote);
          if (end < 0) {
            break;
          }
          value.append(text, j + 1, end - 1);
          j = end;
        } else if (d != '(' && d != ')' && !Character.isWhitespace(d)) {
          int k = j;
          while (k < n) {
            char e = text.charAt(k);
            if (e == '(' || e == ')' || e == quote || Character.isWhitespace(e)) {
              break;
            }
            k++;
          }
          value.append(text, j, k);
          j = k;
        } else {
          break;
        }
      }
      if (j > i) {
        stack.get(stack.size() - 1).add(value.toString());
        i = j;
      } else {
        i++; // (no token starts here)
      }
    }
    if (stack.size() != 1 || stack.get(0).isEmpty()) {
      throw new IllegalArgumentException("unbalanced parentheses in DSN");
    }
    Object first = stack.get(0).get(0);
    if (!(first instanceof List)) {
      throw new IllegalArgumentException("not an s-expression list");
    }
    @SuppressWarnings("unchecked")
    List<Object> root = (List<Object>) first;
    return root;
  }

  /**
   * The end (one past the closing quote) of the quoted string {@code "(?:[^"\\]|\\.)*"} that
   * starts at {@code start}, or -1 if there is none ({@code .} does not match a newline).
   */
  private static int quoted(String text, int start, char quote) {
    int n = text.length();
    int k = start + 1;
    while (k < n) {
      char c = text.charAt(k);
      if (c == quote) {
        return k + 1;
      }
      if (c == '\\') {
        if (k + 1 < n && text.charAt(k + 1) != '\n') {
          k += 2;
          continue;
        }
        return -1;
      }
      k++;
    }
    return -1;
  }

  /** The lists in {@code node} whose first element is {@code name}. */
  static List<List<Object>> children(List<?> node, String name) {
    List<List<Object>> out = new ArrayList<>();
    for (Object c : node) {
      if (c instanceof List<?> l && !l.isEmpty() && name.equals(l.get(0))) {
        out.add(asList(l));
      }
    }
    return out;
  }

  /** The first list in {@code node} whose first element is {@code name}, or null. */
  static List<Object> child(List<?> node, String name) {
    for (Object c : node) {
      if (c instanceof List<?> l && !l.isEmpty() && name.equals(l.get(0))) {
        return asList(l);
      }
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  static List<Object> asList(Object o) {
    if (o instanceof List<?> l) {
      return (List<Object>) l;
    }
    throw new ClassCastException("not a list: " + o);
  }

  /** An atom (a ClassCastException where it is a list). */
  static String str(Object o) {
    if (o instanceof String s) {
      return s;
    }
    throw new ClassCastException("not a string: " + o);
  }

  // -- shapes ---------------------------------------------------------------------

  /** What {@link #shape} gives: the geometry, its layer and, for a circle, its radius. */
  record Shape(Geometry geom, String layer, Double radius) {}

  /** The numbers of a descriptor from {@code from} on, lists left out, in mm. */
  private static double[] numbers(List<Object> desc, int from, double scale, boolean skipLists) {
    List<Double> out = new ArrayList<>();
    for (int i = from; i < desc.size(); i++) {
      Object x = desc.get(i);
      if (skipLists && x instanceof List) {
        continue;
      }
      out.add(Num.parse(x) * scale);
    }
    double[] a = new double[out.size()];
    for (int i = 0; i < a.length; i++) {
      a[i] = out.get(i);
    }
    return a;
  }

  /** {@code list(zip(nums[1::2], nums[2::2]))}. */
  private static List<double[]> pairs(double[] nums) {
    List<double[]> pts = new ArrayList<>();
    for (int i = 1; i + 1 < nums.length; i += 2) {
      pts.add(new double[] {nums[i], nums[i + 1]});
    }
    return pts;
  }

  /** Geometry, layer and (for a circle) radius of a DSN shape descriptor, in mm; or null. */
  static Shape shape(Object descriptor, double scale, boolean flat) {
    List<Object> desc = asList(descriptor);
    Object kind = desc.get(0);
    Object layerAtom = desc.get(1);
    double[] nums = numbers(desc, 2, scale, true);
    if (!SHAPE_KINDS.contains(kind)) {
      return null;
    }
    String layer = str(layerAtom);
    if ("circle".equals(kind)) {
      double cx = nums.length >= 3 ? nums[1] : 0.0;
      double cy = nums.length >= 3 ? nums[2] : 0.0;
      return new Shape(Pad.circlePolygon(cx, cy, nums[0] / 2.0, flat), layer, nums[0] / 2.0);
    }
    if ("rect".equals(kind)) {
      return new Shape(
          Geo.box(
              Math.min(nums[0], nums[2]),
              Math.min(nums[1], nums[3]),
              Math.max(nums[0], nums[2]),
              Math.max(nums[1], nums[3])),
          layer,
          null);
    }
    if ("polygon".equals(kind)) {
      List<double[]> pts = pairs(nums);
      return pts.size() >= 3 ? new Shape(Geo.buffer(Geo.polygon(pts), 0), layer, null) : null;
    }
    if ("path".equals(kind)) {
      List<double[]> all = pairs(nums);
      List<double[]> pts = new ArrayList<>();
      for (int i = 0; i < all.size(); i++) {
        double[] p = all.get(i);
        if (i == 0 || p[0] != all.get(i - 1)[0] || p[1] != all.get(i - 1)[1]) {
          pts.add(p);
        }
      }
      double half = Math.max(nums[0], 1e-6) / 2.0;
      if (pts.size() == 1) { // a round pad (KiCad writes an oval of equal sides so)
        return new Shape(Pad.circlePolygon(pts.get(0)[0], pts.get(0)[1], half, flat), layer, half);
      }
      // Its round ends and corners circumscribed, as circles are (Pad.circlePolygon):
      // a polygon inside the true copper would let a trace come too close.
      List<Geometry> parts = new ArrayList<>();
      parts.add(
          Geo.buffer(
              line(pts),
              half,
              Geo.QUAD_SEGS,
              BufferParameters.CAP_FLAT,
              BufferParameters.JOIN_BEVEL,
              5.0));
      for (double[] p : pts) {
        parts.add(Pad.circlePolygon(p[0], p[1], half, flat));
      }
      return new Shape(Geo.union(parts), layer, null);
    }
    return null;
  }

  /** A LineString of the points (an empty one for none). */
  static LineString line(List<double[]> pts) {
    if (pts.isEmpty()) {
      return Geo.F.createLineString(new Coordinate[0]);
    }
    return Geo.line(pts);
  }

  /** A footprint outline element as a polyline in mm (footprint coordinates). */
  static List<double[]> outline(List<Object> desc, double scale) {
    Object kind = desc.get(0);
    double[] nums = numbers(desc, 2, scale, true);
    if ("path".equals(kind) || "polygon".equals(kind)) {
      List<double[]> pts = pairs(nums);
      if ("polygon".equals(kind) && !pts.isEmpty()) {
        double[] a = pts.get(0);
        double[] b = pts.get(pts.size() - 1);
        if (a[0] != b[0] || a[1] != b[1]) {
          pts.add(a);
        }
      }
      return pts.size() >= 2 ? pts : null;
    }
    if ("rect".equals(kind)) {
      double x0 = nums[0];
      double y0 = nums[1];
      double x1 = nums[2];
      double y1 = nums[3];
      return new ArrayList<>(
          List.of(
              new double[] {x0, y0},
              new double[] {x1, y0},
              new double[] {x1, y1},
              new double[] {x0, y1},
              new double[] {x0, y0}));
    }
    if ("circle".equals(kind)) {
      double r = nums[0] / 2.0;
      double cx = nums.length >= 3 ? nums[1] : 0.0;
      double cy = nums.length >= 3 ? nums[2] : 0.0;
      List<double[]> pts = new ArrayList<>();
      for (int i = 0; i < 33; i++) {
        pts.add(
            new double[] {
              cx + r * Math.cos(2 * Math.PI * i / 32), cy + r * Math.sin(2 * Math.PI * i / 32)
            });
      }
      return pts;
    }
    return null;
  }

  /**
   * Adds an obstacle of {@code shape}; a shape of several polygons is added as one obstacle each
   * (see the class comment).
   */
  static void addObstacle(
      Board board, Geometry shape, int net, Set<Integer> layers, double clearance, boolean copper) {
    List<Polygon> parts = new ArrayList<>();
    if (shape instanceof Polygon p) {
      parts.add(p);
    } else {
      parts.addAll(Geo.polygons(shape));
    }
    for (Polygon p : parts) {
      Obstacle o = new Obstacle(p, net, layers);
      o.clearance = clearance;
      o.copper = copper;
      board.obstacles.add(o);
    }
  }

  /** The geometry as a polygon: itself, or its convex hull. */
  private static Polygon polygonOrHull(Geometry g) {
    if (g instanceof Polygon p) {
      return p;
    }
    Geometry hull = g.convexHull();
    if (hull instanceof Polygon p) {
      return p;
    }
    throw new ClassCastException("not a polygon: " + hull.getGeometryType());
  }

  // -- reading ----------------------------------------------------------------------

  /** Reads a DSN, routing on all its signal layers. */
  public static Design readDsn(String path) throws IOException {
    return readDsn(path, null);
  }

  /**
   * Reads a DSN. {@code layers} restricts routing to the named signal layers (default: all).
   * Throws IllegalArgumentException, with a readable message, for anything that is not a usable
   * DSN.
   */
  public static Design readDsn(String path, List<String> layers) throws IOException {
    return readDsn(path, layers, PAD_ARCS, Pad.FLAT_ON_AXES);
  }

  /**
   * Reads a DSN as {@link #readDsn(String, List)} does, with the say over its pads' shapes (for the
   * tests that compare them with the file's): {@code heldArcs} false leaves every pad polygon as the
   * file gives it ({@link #heldArcs}), {@code flatOnAxes} false gives a round shape's polygon a
   * corner on each axis, the old way ({@link Pad#FLAT_ON_AXES}).
   */
  public static Design readDsn(String path, List<String> layers, boolean heldArcs, boolean flatOnAxes)
      throws IOException {
    try {
      return read(path, layers, heldArcs, flatOnAxes);
    } catch (IllegalArgumentException error) {
      throw error;
    } catch (IndexOutOfBoundsException
        | ClassCastException
        | NullPointerException
        | NoSuchElementException error) {
      throw new IllegalArgumentException(
          "not a readable Specctra DSN file: a required section is missing or malformed ("
              + (error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName())
              + ")",
          error);
    }
  }

  /** Which routed layers a list of DSN layer names is on. */
  private static final class LayerSets {
    final List<String> use;
    final Map<String, Integer> index = new LinkedHashMap<>();
    final Map<String, String> flip = new LinkedHashMap<>();

    LayerSets(List<String> all, List<String> use) {
      this.use = use;
      for (int i = 0; i < use.size(); i++) {
        index.put(use.get(i), i); // (the last of equal names wins)
      }
      flip.put(all.get(0), all.get(all.size() - 1));
      flip.put(all.get(all.size() - 1), all.get(0));
    }

    /** Layer indices for DSN layer names; null means all routed layers. */
    Set<Integer> of(List<String> names, boolean back) {
      Set<Integer> found = new TreeSet<>();
      for (String name : names) {
        if (name.equals("signal") || name.equals("pcb")) {
          return null;
        }
        name = back ? flip.getOrDefault(name, name) : name;
        Integer i = index.get(name);
        if (i != null) {
          found.add(i);
        }
      }
      return found.size() == use.size() ? null : Collections.unmodifiableSet(found);
    }
  }

  /** The (width, clearance) of a rule list (null where not given). */
  private record RuleOf(Double width, Double clearance) {}

  /** A net class: the list, and its rule. */
  private record NetClass(List<Object> cls, Double width, Double clearance, String via) {}

  private static boolean truthy(Double v) {
    return v != null && v != 0.0;
  }

  /** (width, clearance) of a rule list; typed clearances (smd_smd, ...) are ignored. */
  private static RuleOf ruleOf(List<Object> node, double scale) {
    Double width = null;
    Double clearance = null;
    for (List<Object> rule : children(node, "rule")) {
      for (List<Object> w : children(rule, "width")) {
        width = Num.parse(w.get(1)) * scale;
      }
      List<List<Object>> cs = new ArrayList<>(children(rule, "clearance"));
      cs.addAll(children(rule, "clear")); // some tools write "clear"
      for (List<Object> c : cs) {
        if (children(c, "type").isEmpty()) {
          clearance = Num.parse(c.get(1)) * scale;
        }
      }
    }
    return new RuleOf(width, clearance);
  }

  private static Design read(String path, List<String> layers, boolean held, boolean flat) throws IOException {
    String text = Dsn.readText(Path.of(path));
    List<Object> root = parseSexpr(text);
    if (!str(root.get(0)).toLowerCase(java.util.Locale.ROOT).equals("pcb")) {
      throw new IllegalArgumentException("not a Specctra DSN file");
    }
    String unit = "um";
    int resolution = 10;
    for (String key : new String[] {"resolution", "unit"}) {
      List<Object> node = child(root, key);
      if (node != null) {
        unit = str(node.get(1));
        if (key.equals("resolution")) {
          resolution = (int) Num.parse(node.get(2));
        }
      }
    }
    double scale = unitMm(unit.toLowerCase(java.util.Locale.ROOT));

    List<Object> structure = child(root, "structure");
    if (structure == null) {
      throw new IllegalArgumentException("DSN has no structure section (layers and boundary)");
    }
    List<String> allLayers = new ArrayList<>();
    Set<String> power = new HashSet<>();
    for (List<Object> n : children(structure, "layer")) {
      allLayers.add(str(n.get(1)));
      List<Object> type = child(n, "type");
      if (type != null && type.size() > 1 && "power".equals(str(type.get(1)))) {
        power.add(str(n.get(1)));
      }
    }
    if (allLayers.isEmpty()) {
      throw new IllegalArgumentException("DSN has no signal layer");
    }
    List<String> use = layers == null || layers.isEmpty() ? allLayers : layers;
    List<String> unknown = new ArrayList<>();
    for (String name : use) {
      if (!allLayers.contains(name)) {
        unknown.add(name);
      }
    }
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException(
          "layers " + nameList(unknown) + " not in design (has " + nameList(allLayers) + ")");
    }
    LayerSets layerSet = new LayerSets(allLayers, use);

    // Boundary: the largest outline wins; of two kinds, the one that is not on "pcb". A boundary on
    // "pcb" is the area the design lies in; one on "signal" (or a layer) is where traces may go, the
    // board itself where both are given (blinkSP1: a rectangle on pcb round a hexagon on signal).
    // KiCad writes the board's outline on pcb and nothing else.
    List<Geometry> outlines = new ArrayList<>();
    List<Geometry> around = new ArrayList<>(); // (those on "pcb")
    for (List<Object> b : children(structure, "boundary")) {
      for (Object d : b.subList(1, b.size())) {
        if (d instanceof List<?>) {
          List<Object> desc = asList(d);
          double[] nums = numbers(desc, 2, scale, false);
          List<Geometry> to = desc.size() > 1 && "pcb".equals(desc.get(1)) ? around : outlines;
          if ("rect".equals(desc.get(0))) {
            to.add(
                Geo.box(
                    Math.min(nums[0], nums[2]),
                    Math.min(nums[1], nums[3]),
                    Math.max(nums[0], nums[2]),
                    Math.max(nums[1], nums[3])));
          } else if ("path".equals(desc.get(0)) || "polygon".equals(desc.get(0))) {
            List<double[]> pts = pairs(nums);
            if (pts.size() >= 3) {
              to.add(Geo.buffer(Geo.polygon(pts), 0));
            }
          }
        }
      }
    }
    if (outlines.isEmpty()) {
      outlines = around;
    }
    if (outlines.isEmpty()) {
      throw new IllegalArgumentException("DSN has no usable boundary");
    }
    Geometry outline = outlines.get(0);
    for (Geometry o : outlines) {
      if (o.getArea() > outline.getArea()) {
        outline = o;
      }
    }
    // A keepout on every layer at once ("signal") is how KiCad writes a cutout
    // in the board (Edge.Cuts inside the outline); a keepout area it writes
    // per layer. A cutout is board edge, and keeps the edge clearance.
    List<Shape> keepouts = new ArrayList<>();
    List<Shape> cutouts = new ArrayList<>();
    for (List<Object> k : children(structure, "keepout")) {
      for (Object desc : k.subList(1, k.size())) {
        Shape got = desc instanceof List ? shape(desc, scale, flat) : null;
        if (got != null) {
          (got.layer().equals("signal") || got.layer().equals("pcb") ? cutouts : keepouts)
              .add(got);
        }
      }
    }
    if (!cutouts.isEmpty()) {
      List<Geometry> cut = new ArrayList<>();
      for (Shape g : cutouts) {
        cut.add(g.geom());
      }
      outline = Geo.difference(outline, Geo.union(cut));
    }
    // (The board's outline is one polygon: of an outline that is still several polygons, with
    // or without a cutout, the largest is taken.)
    if (!(outline instanceof Polygon)) {
      outline = largest(outline);
    }

    RuleOf structureRule = ruleOf(structure, scale);
    Double width = structureRule.width();
    Double clearance = structureRule.clearance();
    List<Object> network = child(root, "network");
    if (network == null) {
      network = List.of();
    }
    List<NetClass> classes = new ArrayList<>();
    for (List<Object> cls : children(network, "class")) {
      RuleOf r = ruleOf(cls, scale);
      String useVia = null; // (circuit (use_via NAME)): the class's own via
      for (List<Object> circuit : children(cls, "circuit")) {
        for (List<Object> u : children(circuit, "use_via")) {
          if (u.size() > 1) {
            useVia = str(u.get(1));
          }
        }
      }
      classes.add(new NetClass(cls, r.width(), r.clearance(), useVia));
    }
    // The class named kicad_default (or the first one) overrides the structure rule as the default.
    for (NetClass c : classes) {
      if (c.cls().size() > 1
          && ("kicad_default".equals(c.cls().get(1)) || "default".equals(c.cls().get(1)))
          && truthy(c.width())) {
        width = c.width();
      }
    }
    if (!truthy(width)) {
      width = null;
      for (NetClass c : classes) {
        if (truthy(c.width()) && (width == null || c.width() < width)) {
          width = c.width();
        }
      }
    }
    // The default class's clearance (the class named kicad_default or default, else the structure
    // rule's) is the clearance of every net no other class gives one; a net of a class that asks
    // another keeps that (Rules.netClearance). With neither, the largest of the classes' stands for
    // the default, as safe as it gets.
    Double defaultClearance = truthy(clearance) ? clearance : null;
    for (NetClass c : classes) {
      if (c.cls().size() > 1
          && ("kicad_default".equals(c.cls().get(1)) || "default".equals(c.cls().get(1)))
          && truthy(c.clearance())) {
        defaultClearance = c.clearance();
      }
    }
    List<Double> clearances = new ArrayList<>();
    if (defaultClearance != null) {
      clearances.add(defaultClearance);
    } else {
      for (NetClass c : classes) {
        if (truthy(c.clearance())) {
          clearances.add(c.clearance());
        }
      }
    }
    // A DSN need not carry rules: whatever is missing takes the built-in default.
    Rules rules = new Rules();
    Map<String, String> defaulted = new LinkedHashMap<>();
    if (truthy(width)) {
      rules.traceWidth = width;
    } else {
      defaulted.put("trace_width", "trace width " + Num.g(rules.traceWidth) + " mm");
    }
    if (!clearances.isEmpty()) {
      rules.clearance = Collections.max(clearances);
    } else {
      defaulted.put("clearance", "clearance " + Num.g(rules.clearance) + " mm");
    }
    Board board = new Board((Polygon) outline, rules, new ArrayList<>(use));
    for (int i = 0; i < use.size(); i++) {
      if (power.contains(use.get(i))) {
        board.powerLayers.add(i);
      }
    }
    // An area that keeps vias out and lets traces through. KiCad writes it once for each of its
    // layers; a via goes through every layer, so it is one area whatever the layers used.
    for (List<Object> k : children(structure, "via_keepout")) {
      for (Object desc : k.subList(1, k.size())) {
        Shape got = desc instanceof List ? shape(desc, scale, flat) : null;
        if (got != null
            && board.viaKeepouts.stream().noneMatch(g -> g.equalsExact(got.geom(), 1e-9))) {
          board.viaKeepouts.add(got.geom());
        }
      }
    }

    // A KiCad board beside the DSN says more than its export does (io/Kicad); first, which rule
    // areas let traces through.
    List<String> kicadProblems = new ArrayList<>();
    Kicad.KicadBoard kicad = Kicad.readKicad(path, kicadProblems);
    List<double[]> openAreas = kicad != null ? kicad.openAreas : List.of();
    int ignored = 0;
    for (Shape k : keepouts) {
      double[] b = Geo.bounds(k.geom());
      boolean open = false;
      for (double[] area : openAreas) {
        boolean all = true;
        for (int i = 0; i < 4; i++) {
          if (!(Math.abs(b[i] - area[i]) < 0.01)) {
            all = false;
            break;
          }
        }
        if (all) {
          open = true;
          break;
        }
      }
      if (open) {
        ignored++;
        continue;
      }
      Set<Integer> on = layerSet.of(List.of(k.layer()), false);
      if (on == null || !on.isEmpty()) {
        addObstacle(board, k.geom(), -1, on, 0.0, false);
      }
    }
    // An area that keeps traces out and lets vias through (KiCad 10 writes a rule area that forbids
    // tracks and not vias so, once for each of its layers). On a layer traces are routed on it is an
    // obstacle that lets vias through (Obstacle.tracesOnly): the fan-out's and dog-bones' vias may
    // stand in it, the routing's own keep out of it (the planar map has it as a hole: T25). On a
    // power-plane layer no trace is routed and an obstacle would only keep vias out: kept apart,
    // for --route-power-layers.
    for (List<Object> k : children(structure, "wire_keepout")) {
      for (Object desc : k.subList(1, k.size())) {
        Shape got = desc instanceof List ? shape(desc, scale, flat) : null;
        if (got == null) {
          continue;
        }
        Set<Integer> on = layerSet.of(List.of(got.layer()), false);
        if (on != null && on.isEmpty()) {
          continue;
        }
        Set<Integer> routed = new TreeSet<>();
        Set<Integer> planes = new TreeSet<>();
        for (int i = 0; i < use.size(); i++) {
          if (on == null || on.contains(i)) {
            (board.powerLayers.contains(i) ? planes : routed).add(i);
          }
        }
        if (!routed.isEmpty()) {
          int at = board.obstacles.size();
          addObstacle(board, got.geom(), -1, routed, 0.0, false);
          for (Obstacle o : board.obstacles.subList(at, board.obstacles.size())) {
            o.tracesOnly = true;
          }
          board.traceKeepouts++;
        }
        if (!planes.isEmpty()) {
          for (Polygon p : Geo.polygons(got.geom())) {
            Obstacle o = new Obstacle(p, -1, planes);
            o.tracesOnly = true;
            board.planeTraceKeepouts.add(o);
          }
        }
      }
    }

    List<Object> library = child(root, "library");
    if (library == null) {
      library = List.of();
    }
    Map<String, List<Object>> padstacks = new LinkedHashMap<>();
    for (List<Object> p : children(library, "padstack")) {
      List<Object> shapes = new ArrayList<>();
      for (List<Object> s : children(p, "shape")) {
        shapes.add(s.get(1));
      }
      padstacks.put(str(p.get(1)), shapes);
    }
    Map<String, List<Object>> images = new LinkedHashMap<>();
    for (List<Object> img : children(library, "image")) {
      images.put(str(img.get(1)), img);
    }

    Design design =
        new Design(
            root.size() > 1 && root.get(1) instanceof String s ? s : "board",
            board,
            unit,
            resolution);
    design.defaulted = defaulted;
    List<Object> via = child(structure, "via");
    List<Double> circles = new ArrayList<>();
    if (via != null && via.size() > 1 && padstacks.containsKey(via.get(1))) {
      String viaName = str(via.get(1));
      design.viaPadstack = viaName;
      design.viaShapes = new ArrayList<>();
      for (Object d : padstacks.get(viaName)) {
        design.viaShapes.add(asList(d));
      }
      for (List<Object> d : design.viaShapes) {
        if ("circle".equals(d.get(0)) && d.size() > 2) {
          circles.add(Num.parse(d.get(2)) * scale);
        }
      }
      if (!circles.isEmpty()) {
        board.rules.viaDiameter = Collections.max(circles);
        Matcher m = VIA_NAME.matcher(viaName);
        board.rules.viaDrill =
            m.find()
                ? Num.parse(m.group(2)) / 1000.0
                : board.rules.viaDiameter / 2.0;
      }
    }
    // every via padstack the structure offers: a class may name one of them (use_via)
    if (via != null) {
      for (Object o : via.subList(1, via.size())) {
        if (o instanceof String name && padstacks.containsKey(name)) {
          List<List<Object>> shapes = new ArrayList<>();
          for (Object d : padstacks.get(name)) {
            shapes.add(asList(d));
          }
          design.viaPadstacks.put(name, shapes);
        }
      }
    }
    if (circles.isEmpty()) {
      design.viaPadstack = ""; // the writer makes a round one of the default size
      design.viaShapes = new ArrayList<>();
      defaulted.put("via_diameter", "via diameter " + Num.g(board.rules.viaDiameter) + " mm");
      defaulted.put("via_drill", "via drill " + Num.g(board.rules.viaDrill) + " mm");
    }

    // Nets and their classes.
    Map<String, Integer> pinNet = new LinkedHashMap<>();
    for (List<Object> net : children(network, "net")) {
      String netName = str(net.get(1));
      Integer netId = design.netIds.get(netName);
      if (netId == null) {
        netId = design.netIds.size();
        design.netIds.put(netName, netId);
      }
      List<Object> pins = child(net, "pins");
      if (pins != null) {
        for (Object pin : pins.subList(1, pins.size())) {
          pinNet.put(str(pin), netId);
        }
      }
    }
    board.netNames = design.netNames();
    // Differential pairs, by the names of their nets; their rules come from the KiCad project.
    board.pairs = Pair.named(board.netNames);
    for (NetClass c : classes) {
      if (truthy(c.width()) && Math.abs(c.width() - width) > 1e-9) {
        for (Object name : c.cls().subList(Math.min(2, c.cls().size()), c.cls().size())) {
          if (name instanceof String s && design.netIds.containsKey(s)) {
            board.rules.netWidth.put(design.netIds.get(s), c.width());
          }
        }
      }
    }
    // A class's own via (use_via), where it is not the default: its nets' vias are of that size.
    for (NetClass c : classes) {
      if (c.via() == null || c.via().equals(design.viaPadstack) || !design.viaPadstacks.containsKey(c.via())) {
        continue;
      }
      double diameter = 0.0;
      for (List<Object> d : design.viaPadstacks.get(c.via())) {
        if ("circle".equals(d.get(0)) && d.size() > 2) {
          diameter = Math.max(diameter, Num.parse(d.get(2)) * scale);
        }
      }
      Matcher m = VIA_NAME.matcher(c.via());
      if (!(diameter > 0) || !m.find()) {
        continue; // (not a round via whose drill the name gives)
      }
      double drill = Num.parse(m.group(2)) / 1000.0;
      if (Math.abs(diameter - board.rules.viaDiameter) < 1e-9 && Math.abs(drill - board.rules.viaDrill) < 1e-9) {
        continue;
      }
      for (Object name : c.cls().subList(Math.min(2, c.cls().size()), c.cls().size())) {
        if (name instanceof String s && design.netIds.containsKey(s)) {
          int n = design.netIds.get(s);
          board.rules.netVia.put(n, new double[] {diameter, drill});
          design.netViaPadstack.put(n, c.via());
        }
      }
    }
    // The class of each net by name, for the KiCad rules that name classes (io/Kicad, board/Locals).
    for (NetClass c : classes) {
      String cls = c.cls().size() > 1 ? str(c.cls().get(1)) : "";
      if (cls.isEmpty() || cls.equals("kicad_default") || cls.equals("default")) {
        continue;
      }
      for (Object name : c.cls().subList(Math.min(2, c.cls().size()), c.cls().size())) {
        if (name instanceof String s && design.netIds.containsKey(s)) {
          board.rules.netClass.put(design.netIds.get(s), cls);
        }
      }
    }
    for (NetClass c : classes) {
      if (truthy(c.clearance()) && Math.abs(c.clearance() - board.rules.clearance) > 1e-9) {
        for (Object name : c.cls().subList(Math.min(2, c.cls().size()), c.cls().size())) {
          if (name instanceof String s && design.netIds.containsKey(s)) {
            board.rules.netClearance.put(design.netIds.get(s), c.clearance());
          }
        }
      }
    }

    // Copper planes (zones in the CAD tool): which nets they connect is decided once the pads are
    // known.
    record Plane(int net, Shape shape) {}
    List<Plane> planes = new ArrayList<>();
    for (List<Object> plane : children(structure, "plane")) {
      Object netName = plane.get(1);
      if (netName instanceof String s && design.netIds.containsKey(s)) {
        for (Object d : plane.subList(Math.min(2, plane.size()), plane.size())) {
          if (d instanceof List) {
            Shape got = shape(d, scale, flat);
            if (got != null) {
              planes.add(new Plane(design.netIds.get(s), got));
            }
          }
        }
      }
    }

    // Pads from placed components.
    List<Object> placement = child(root, "placement");
    if (placement == null) {
      placement = List.of();
    }
    for (List<Object> comp : children(placement, "component")) {
      List<Object> image = images.get(comp.get(1) instanceof String s ? s : null);
      for (List<Object> place : children(comp, "place")) {
        String ref = str(place.get(1));
        double px = Num.parse(place.get(2));
        double py = Num.parse(place.get(3));
        String side = str(place.get(4));
        double rot = Num.parse(place.get(5));
        design.placements.add(new Design.Placement(str(comp.get(1)), ref, px, py, side, rot));
        if (image == null) {
          continue;
        }
        boolean back = side.equals("back");
        List<Object> partNumber = child(place, "PN");
        Component component = new Component(ref);
        component.value = partNumber != null && partNumber.size() > 1 ? str(partNumber.get(1)) : "";
        component.footprint = str(comp.get(1));
        component.side = side;
        component.x = px * scale;
        component.y = py * scale;
        component.rotation = rot;
        board.components.add(component);

        for (List<Object> outlineNode : children(image, "outline")) {
          for (Object desc : outlineNode.subList(1, outlineNode.size())) {
            List<double[]> line = desc instanceof List ? outline(asList(desc), scale) : null;
            if (line != null && !line.isEmpty()) {
              List<double[]> placed = new ArrayList<>();
              for (double[] p : line) {
                double x = p[0];
                double y = p[1];
                if (back) {
                  x = -x;
                }
                double a = Math.toRadians(rot);
                placed.add(
                    new double[] {
                      px * scale + x * Math.cos(a) - y * Math.sin(a),
                      py * scale + x * Math.sin(a) + y * Math.cos(a)
                    });
              }
              component.outlines.add(placed);
            }
          }
        }
        for (List<Object> pin : children(image, "pin")) {
          List<Object> fields = new ArrayList<>();
          for (Object x : pin.subList(1, pin.size())) {
            if (!(x instanceof List)) {
              fields.add(x);
            }
          }
          String stack = str(fields.get(0));
          String pinId = str(fields.get(1));
          double x = Num.parse(fields.get(2)) * scale;
          double y = Num.parse(fields.get(3)) * scale;
          List<Object> rotate = child(pin, "rotate");
          double pinRot = rotate != null ? Num.parse(rotate.get(1)) : 0.0;
          List<Shape> shapes = new ArrayList<>();
          for (Object d : padstacks.getOrDefault(stack, List.of())) {
            Shape g = shape(d, scale, flat);
            if (g != null) {
              shapes.add(held && g.radius() == null ? new Shape(heldArcs(g.geom()), g.layer(), null) : g);
            }
          }
          List<String> names = new ArrayList<>();
          for (Shape g : shapes) {
            names.add(g.layer());
          }
          Set<Integer> on = layerSet.of(names, back);
          if (shapes.isEmpty() || (on != null && on.isEmpty())) {
            continue;
          }
          List<Geometry> geoms = new ArrayList<>();
          boolean allRound = true;
          for (Shape g : shapes) {
            geoms.add(g.geom());
            allRound &= g.radius() != null;
          }
          Geometry shape = Geo.union(geoms);
          Double radius = allRound ? shapes.get(0).radius() : null;
          shape =
              onBoard(
                  Geo.translate(Geo.affinityRotate(shape, pinRot, 0, 0), x, y),
                  back,
                  rot,
                  px * scale,
                  py * scale);
          String name = ref + "-" + pinId;
          component.pads.add(board.pads.size());
          Pad pad =
              new Pad(
                  board.pads.size(), pinNet.getOrDefault(name, -1), polygonOrHull(shape), name, on);
          pad.radius = radius;
          board.pads.add(pad);
        }
        // The part's own keepouts: KiCad writes a hole without copper (NPTH) as one per layer.
        for (List<Object> k : children(image, "keepout")) {
          for (Object d : k.subList(1, k.size())) {
            Shape got = d instanceof List ? shape(d, scale, flat) : null;
            if (got == null) {
              continue;
            }
            Set<Integer> on = layerSet.of(List.of(got.layer()), back);
            if (on == null || !on.isEmpty()) {
              addObstacle(
                  board,
                  onBoard(got.geom(), back, rot, px * scale, py * scale),
                  -1,
                  on,
                  0.0,
                  false);
            }
          }
        }
      }
    }

    // Nets with a copper plane are connected by that plane, not by traces. Pours
    // are not modelled, so those nets are left alone. KiCad writes every zone as
    // a plane, teardrops too (zones since KiCad 7), so only a plane that spreads
    // over two separate pads of its net (on any layer: one inside the board is
    // reached through vias) and is larger than they are is taken for a pour. A
    // teardrop touches one pad, or two that overlap (KiCad writes two pads of one
    // number at one place as "U1-K9" and "U1-K9@1"), and is smaller than they are.
    Map<Integer, List<Pad>> byNet = new LinkedHashMap<>();
    for (Pad pad : board.pads) {
      byNet.computeIfAbsent(pad.netId, k -> new ArrayList<>()).add(pad);
    }
    for (Plane plane : planes) {
      Geometry shape = plane.shape().geom();
      List<Geometry> touching = new ArrayList<>();
      for (Pad pad : byNet.getOrDefault(plane.net(), List.of())) {
        if (pad.shape.intersects(shape)) {
          touching.add(pad.shape);
        }
      }
      Geometry reached = Geo.union(touching);
      int parts = reached.isEmpty() ? 0 : reached.getNumGeometries();
      if (parts >= 2 && shape.getArea() > reached.getArea()) {
        board.planeNets.add(plane.net());
        int layer = board.layers.indexOf(plane.shape().layer());
        if (layer >= 0) {
          board.pours.add(new Pour(plane.net(), layer, shape));
        }
      }
    }

    design.kicadProblems.addAll(kicadProblems);
    design.quote = quoteOf(text);
    if (kicad != null) {
      String taken = Kicad.apply(design, kicad);
      if (ignored > 0) {
        taken +=
            (taken.isEmpty() ? "" : ", ")
                + ignored
                + " keepouts that do not forbid traces (pour keepouts, placement areas) left out";
      }
      if (!taken.isEmpty()) {
        String base = Path.of(path).getFileName().toString();
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        design.kicad = "from " + stem + ".kicad_pcb/.kicad_pro: " + taken;
      }
    }

    // Pre-existing copper that is marked fixed is an obstacle. The rest is
    // routing some earlier run left behind (a saved, already-routed design):
    // it is discarded and those connections are routed afresh. Keeping its
    // vias while its traces are redone would only litter the board with walls.
    List<Object> wiring = child(root, "wiring");
    if (wiring == null) {
      wiring = List.of();
    }
    int loose = 0;
    for (Object item : wiring.subList(Math.min(1, wiring.size()), wiring.size())) {
      if (item instanceof List<?> l
          && ("wire".equals(l.get(0)) || "via".equals(l.get(0)))
          && !fixed(asList(l))) {
        loose++;
      }
    }
    int unread = 0;
    for (List<Object> w : children(wiring, "wire")) {
      if (fixed(w) && !hasShape(w)) {
        unread++;
      }
    }
    if (loose > 0) {
      design.droppedWiring =
          loose + " existing traces and vias that are not marked fixed are discarded and routed"
              + " afresh";
    }
    if (unread > 0) {
      design.droppedWiring +=
          (design.droppedWiring.isEmpty() ? "" : "; ")
              + unread
              + " fixed traces are in a form that is not read (polyline_path) and are ignored";
    }
    for (List<Object> wire : children(wiring, "wire")) {
      if (!fixed(wire)) {
        continue;
      }
      int netId = netOf(wire, design);
      for (Object d : wire.subList(1, wire.size())) {
        if (d instanceof List<?> desc && SHAPE_KINDS.contains(desc.get(0))) {
          Shape got = shape(d, scale, flat);
          if (got != null) {
            Set<Integer> on = layerSet.of(List.of(got.layer()), false);
            if (on == null || !on.isEmpty()) {
              int at = board.obstacles.size();
              addObstacle(board, got.geom(), netId, on, 0.0, false);
              if (netId >= 0) { // (it joins the pads of its net that it touches)
                for (Obstacle o : board.obstacles.subList(at, board.obstacles.size())) {
                  o.wired = true;
                }
              }
            }
          }
        }
      }
    }
    for (List<Object> v : children(wiring, "via")) {
      if (!fixed(v)) {
        continue;
      }
      int netId = netOf(v, design);
      List<Geometry> parts = new ArrayList<>();
      Object stackName = v.get(1);
      for (Object d :
          stackName instanceof String s ? padstacks.getOrDefault(s, List.of()) : List.of()) {
        Shape g = shape(d, scale, flat);
        if (g != null) {
          parts.add(g.geom());
        }
      }
      if (!parts.isEmpty()) {
        Geometry shape =
            Geo.translate(
                Geo.union(parts),
                Num.parse(v.get(2)) * scale,
                Num.parse(v.get(3)) * scale);
        Obstacle o = new Obstacle(polygonOrHull(shape), netId, null);
        o.wired = netId >= 0;
        board.obstacles.add(o);
      }
    }
    return design;
  }

  private static final Pattern VIA_NAME =
      Pattern.compile("_(\\d+(?:\\.\\d+)?):(\\d+(?:\\.\\d+)?)_um");

  /** T18: a pad polygon's arcs held ({@link #heldArcs}); on, {@code -Dwe.padArcs=false} the old way. */
  static final boolean PAD_ARCS = !"false".equals(System.getProperty("we.padArcs"));

  /**
   * A pad polygon that holds the pad's true shape (T18). A DSN writes a rounded corner as points on
   * the arc (KiCad: four a quarter, a hair inside it), so between them the polygon falls short of
   * the copper by the sag of each chord, (L / 2) tan(t / 4) for a chord L that turns by t: 4.2 um on
   * an 0603's corner (radius 0.22 mm). Grown by the largest sag of its arcs and 1 um more (sharp
   * corners mitred, as they are); a polygon without arcs as it is.
   */
  static Geometry heldArcs(Geometry g) {
    if (!(g instanceof org.locationtech.jts.geom.Polygon poly)) {
      return g;
    }
    Coordinate[] c = poly.getExteriorRing().getCoordinates();
    int n = c.length - 1; // (closed)
    if (n < 5) {
      return g;
    }
    double[] turn = new double[n];
    for (int i = 0; i < n; i++) {
      Coordinate a = c[(i - 1 + n) % n];
      Coordinate b = c[i];
      Coordinate d = c[(i + 1) % n];
      double t = Math.atan2(d.y - b.y, d.x - b.x) - Math.atan2(b.y - a.y, b.x - a.x);
      while (t > Math.PI) {
        t -= 2 * Math.PI;
      }
      while (t < -Math.PI) {
        t += 2 * Math.PI;
      }
      turn[i] = Math.abs(t);
    }
    // An arc: three corners in a row that each turn a little (KiCad: 22.5 degrees); an octagon's 45
    // degrees are its shape, not an arc. A sag of more than 10 um is no chord of an arc either.
    double lo = Math.toRadians(0.5);
    double hi = Math.toRadians(30);
    double sag = 0;
    for (int i = 0; i < n; i++) {
      int h = (i - 1 + n) % n;
      int j = (i + 1) % n;
      int k = (i + 2) % n;
      boolean arc = turn[h] > lo && turn[h] < hi && turn[i] > lo && turn[i] < hi && turn[j] > lo && turn[j] < hi;
      boolean arc2 = turn[i] > lo && turn[i] < hi && turn[j] > lo && turn[j] < hi && turn[k] > lo && turn[k] < hi;
      double len = c[i].distance(c[j]);
      double near = Math.min(c[h].distance(c[i]), c[j].distance(c[k])); // (an arc's chords are alike;
      if ((arc || arc2) && len <= 1.6 * near) { //  a straight side between two arcs is no chord)
        double t = (turn[i] + turn[j]) / 2.0;
        sag = Math.max(sag, len / 2.0 * Math.tan(t / 4.0));
      }
    }
    return sag > 0 && sag <= 0.01 ? Geo.bufferMitre(g, sag + 1e-3, 2.0) : g;
  }

  private static final Set<String> SHAPE_KINDS = Set.of("path", "polygon", "rect", "circle");

  private static boolean hasShape(List<Object> wire) {
    for (Object x : wire.subList(1, wire.size())) {
      if (x instanceof List<?> l && SHAPE_KINDS.contains(l.get(0))) {
        return true;
      }
    }
    return false;
  }

  private static boolean fixed(List<Object> item) {
    List<Object> kind = child(item, "type");
    return kind != null
        && kind.size() > 1
        && ("protect".equals(kind.get(1))
            || "fix".equals(kind.get(1))
            || "shove_fixed".equals(kind.get(1)));
  }

  private static int netOf(List<Object> item, Design design) {
    List<Object> net = child(item, "net");
    return net != null ? design.netIds.getOrDefault(str(net.get(1)), -1) : -1;
  }

  /** A shape in the image's coordinates, on the board. */
  private static Geometry onBoard(Geometry shape, boolean back, double rot, double x, double y) {
    if (back) {
      shape = Geo.affine(shape, -1.0, 0.0, 0.0, 1.0, 0.0, 0.0);
    }
    return Geo.translate(Geo.affinityRotate(shape, rot, 0, 0), x, y);
  }

  /** The polygon of largest area (the first of equal ones). */
  private static Polygon largest(Geometry g) {
    Polygon best = null;
    for (int i = 0; i < g.getNumGeometries(); i++) {
      if (g.getGeometryN(i) instanceof Polygon p
          && (best == null || p.getArea() > best.getArea())) {
        best = p;
      }
    }
    if (best == null) {
      throw new ClassCastException("the board outline is not a polygon");
    }
    return best;
  }

  /** A list of names as text, each in single quotes: {@code ['a', 'b']}. */
  private static String nameList(List<String> names) {
    List<String> q = new ArrayList<>();
    for (String n : names) {
      q.add("'" + n + "'");
    }
    return "[" + String.join(", ", q) + "]";
  }

  // -- writing ----------------------------------------------------------------------

  /** {@link #writeDsn(Board, String, String, String)} named "board", on F.Cu. */
  public static void writeDsn(Board board, String path) throws IOException {
    writeDsn(board, path, "board", "F.Cu");
  }

  /**
   * Writes a board as a single-layer DSN (every pad is its own component). Used by the benchmarks
   * and the round-trip test.
   */
  public static void writeDsn(Board board, String path, String name, String layer)
      throws IOException {
    Rules rules = board.rules;
    List<String> out = new ArrayList<>();
    out.add("(pcb " + name);
    out.add("  (parser (host_cad weaveengine))");
    out.add("  (resolution um 10)");
    out.add("  (unit um)");
    out.add("  (structure");
    out.add("    (layer " + layer + " (type signal))");
    out.add("    (boundary (path pcb 0 " + coords(board.outline.getExteriorRing()) + "))");
    for (int i = 0; i < board.outline.getNumInteriorRing(); i++) {
      out.add(
          "    (keepout \"\" (polygon signal 0 "
              + coords(board.outline.getInteriorRingN(i))
              + "))");
    }
    for (Obstacle obs : board.obstacles) {
      out.add(
          "    (keepout \"\" (polygon "
              + layer
              + " 0 "
              + coords(obs.shape.getExteriorRing())
              + "))");
    }
    out.add(
        "    (rule (width " + u(rules.traceWidth) + ") (clearance " + u(rules.clearance) + "))");
    out.add("  )");
    out.add("  (placement");
    for (Pad pad : board.pads) {
      double[] c = pad.centre();
      out.add(
          "    (component IMG"
              + pad.padId
              + " (place P"
              + pad.padId
              + " "
              + u(c[0])
              + " "
              + u(c[1])
              + " front 0))");
    }
    out.add("  )");
    out.add("  (library");
    for (Pad pad : board.pads) {
      out.add("    (image IMG" + pad.padId + " (pin PS" + pad.padId + " 1 0 0))");
    }
    for (Pad pad : board.pads) {
      double[] c = pad.centre();
      List<String> pts = new ArrayList<>();
      for (Coordinate p : pad.shape.getExteriorRing().getCoordinates()) {
        pts.add(u(p.x - c[0]) + " " + u(p.y - c[1]));
      }
      out.add(
          "    (padstack PS"
              + pad.padId
              + " (shape (polygon "
              + layer
              + " 0 "
              + String.join(" ", pts)
              + ")) (attach off))");
    }
    out.add("  )");
    out.add("  (network");
    Map<Integer, List<Integer>> nets = new java.util.TreeMap<>(board.nets());
    for (Map.Entry<Integer, List<Integer>> e : nets.entrySet()) {
      String netName = board.netNames.getOrDefault(e.getKey(), "N" + e.getKey());
      List<String> pins = new ArrayList<>();
      for (int p : e.getValue()) {
        pins.add("P" + p + "-1");
      }
      out.add("    (net \"" + netName + "\" (pins " + String.join(" ", pins) + "))");
    }
    out.add("  )");
    out.add("  (wiring)");
    out.add(")");
    Files.writeString(
        Path.of(path), String.join("\n", out) + "\n", StandardCharsets.UTF_8);
  }

  private static String coords(LineString ring) {
    List<String> pts = new ArrayList<>();
    for (Coordinate c : ring.getCoordinates()) {
      pts.add(u(c.x) + " " + u(c.y));
    }
    return String.join(" ", pts);
  }

  /** mm as um, to four decimals, trailing zeros dropped. */
  private static String u(double v) {
    String s = Num.fixed(v * 1000, 4);
    s = s.replaceAll("0+$", "");
    if (s.endsWith(".")) {
      s = s.substring(0, s.length() - 1);
    }
    return s;
  }
}
