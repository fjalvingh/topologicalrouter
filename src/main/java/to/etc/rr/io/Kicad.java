package to.etc.rr.io;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;
import to.etc.rr.util.Num;

/**
 * What a KiCad board says that its Specctra export does not.
 *
 * <p>KiCad's DSN export carries the pads, the outline, the zones and the net classes, and leaves
 * out much the board's own design rules check holds traces to: text and drawings on copper layers,
 * the local clearances of parts and pads, the drill of every hole (so the hole clearance), what a
 * rule area forbids (every one is written as a plain keepout), and the board's own minimums.
 * (Drawings on the Margin layer, which KiCad's check holds to the edge clearance, are not taken as
 * edge: boards draw there what is not an edge, closer to their own pads than that, and taken as
 * edge those pads could not be reached. Only the vias and traces that join pads to planes keep
 * clear of them, being optional: {@code Board.margin}.) When the board ({@code .kicad_pcb}) and
 * project ({@code .kicad_pro}) of the same name lie beside the DSN, they are read for these, and
 * with the custom rules ({@code .kicad_dru}) for what the differential pairs ask ({@link #pairs}).
 *
 * <p>Coordinates here are those of KiCad's DSN export: millimetres, y turned over.
 *
 * <p>The s-expressions are those of {@link Dsn#parseSexpr}. The STRtree queries return their hits
 * in index order, so the pads a drawing touches are unioned in the order of the board's pads.
 */
public final class Kicad {
  private Kicad() {}

  /** Segments of a drawn arc or circle. */
  static final int ARC_STEPS = 16;

  /**
   * A circle's polygon is drawn round it, never inside (a 3.4 mm hole inside: 0.03 mm short).
   */
  static final double AROUND = 1.0 / Math.cos(Math.PI / ARC_STEPS);

  /**
   * Width of a character of KiCad's stroke font, of the font width (its widest, '>', and room
   * about it).
   */
  static final double CHAR = 1.3;

  /**
   * The advance of each printable ASCII character (32 to 126) of KiCad's stroke font, of the font
   * width, the space after it included (measured with pcbnew 10: the outline of "I" + c + "I" less
   * that of "II", at size 10). Others take {@link #CHAR}. (With {@code CHAR} for every character a
   * text's box came out about 1.7 times its width: on PCBWorld's 0026 the box of "AC_IN" covered a
   * pad its outline is clear of, and that pad and two more were taken for unreachable.)
   */
  static final double[] ADVANCE = {0.762, 0.476, 0.762, 1.0, 0.952, 1.143, 1.238, 0.476, 0.667, 0.667, 0.762, 1.238, 0.476, 1.238, 0.476, 1.048, 0.952, 0.952, 0.952, 0.952, 0.952, 0.952, 0.952, 0.952, 0.952, 0.952, 0.476, 0.476, 1.238, 1.238, 1.238, 0.857, 1.286, 0.857, 1.0, 1.0, 1.0, 0.905, 0.857, 1.0, 1.048, 0.476, 0.762, 1.0, 0.81, 1.143, 1.048, 1.048, 1.0, 1.048, 1.0, 0.952, 0.762, 1.048, 0.857, 1.143, 0.952, 0.857, 0.952, 0.667, 0.667, 0.667, 0.571, 0.762, 0.381, 0.905, 0.905, 0.857, 0.905, 0.857, 0.571, 0.905, 0.905, 0.476, 0.476, 0.81, 0.524, 1.333, 0.905, 0.905, 0.905, 0.905, 0.619, 0.81, 0.571, 0.905, 0.762, 1.048, 0.81, 0.762, 0.81, 0.667, 0.952, 0.667, 0.714};

  /** A line's width in font widths, by {@link #ADVANCE}. */
  static double advance(String line) {
    double w = 0;
    for (int i = 0; i < line.length(); ) {
      int c = line.codePointAt(i);
      w += c >= 32 && c <= 126 ? ADVANCE[c - 32] : CHAR;
      i += Character.charCount(c);
    }
    return w;
  }

  /** Experiment switch ({@code -Dwe.oldText}): every character as wide as {@link #CHAR}, as before. */
  static final boolean OLD_TEXT = Boolean.getBoolean("we.oldText");

  /** Line spacing, of the font height. */
  static final double LINE = 1.62;

  /**
   * mm: no trace is narrowed below this, whatever the rules allow (5 mil: what board makers make
   * at their standard price).
   */
  static final double NARROWEST = 0.127;

  /** Height of a line of text as KiCad's own check sees it, of the font height. */
  static final double TALL = 1.8;

  /** A solder-mask layer and the copper it covers. */
  static final Map<String, String> MASKED;

  static {
    Map<String, String> m = new LinkedHashMap<>();
    m.put("F.Mask", "F.Cu");
    m.put("B.Mask", "B.Cu");
    MASKED = Collections.unmodifiableMap(m);
  }

  /** A pad of the KiCad board. */
  public static final class KicadPad {
    public String ref;
    public String number;
    public double x;
    public double y;

    /** Copper layers it has copper on (canonical names; "*" = all). */
    public Set<String> layers;

    /** The smaller side of its hole (0: none). */
    public double drill = 0.0;

    public boolean plated = true;

    /** The smaller side of the pad. */
    public double size = 0.0;

    /** Its local clearance, else its part's (0: none). */
    public double clearance = 0.0;

    /** The hole as a shape, if it has one. */
    public Geometry hole;

    /** A custom pad's copper, as placed and as placed mirrored (see {@link #apply}). */
    public List<Polygon> outlines = List.of();

    /**
     * How far its solder-mask opening reaches past its copper, its own or its part's (null: the
     * board's; -1: it has no opening).
     */
    public Double mask;

    public KicadPad(String ref, String number, double x, double y, Set<String> layers) {
      this.ref = ref;
      this.number = number;
      this.x = x;
      this.y = y;
      this.layers = layers;
    }
  }

  /** Copper that is not a pad: its shape, canonical layer and what it is. */
  /**
   * Copper that is no pad: a drawing or a text. {@code tie}: drawn in a footprint that declares a net
   * tie ({@code net_tie_pad_groups}), so that KiCad lets the pads' nets touch it (T27).
   */
  /**
   * T27 (on since 2026-12-06; {@code -Dwe.tieDeclared=false} is the way back): copper of a footprint
   * that joins two nets is a net tie only where the footprint declares one ({@code
   * net_tie_pad_groups}), as in KiCad; off, every such copper is taken as a tie (its pads cut out of
   * it, its nets let touch it).
   */
  public static final boolean TIE_DECLARED = !"false".equals(System.getProperty("we.tieDeclared"));

  public record Copper(Geometry shape, String layer, String what, boolean tie) {
    public Copper(Geometry shape, String layer, String what) {
      this(shape, layer, what, false);
    }
  }

  /**
   * Solder mask left open on purpose: its shape, canonical copper layer, and whether the board's
   * margin widens it.
   */
  public record Opening(Geometry shape, String layer, boolean widened) {}

  /** A named rule area: its shape and the canonical copper layers it is on ("*.Cu": all). */
  public record Area(String name, Geometry shape, List<String> layers) {}

  /** A zone whose fill has its corners rounded or cut. */
  public record Rounded(
      String net, String layer, Geometry outline, double radius, boolean chamfered) {}

  /**
   * A copper zone: its net ("" for none), canonical layer and outline, its priority (where two
   * zones overlap the one of higher priority is filled, the other kept clear of it), the clearance
   * it keeps, and whether it is a teardrop.
   */
  public record Zone(
      String net, String layer, Geometry outline, int priority, double clearance, boolean teardrop, Pour.Fill fill) {}

  /** What the KiCad board and project give. */
  public static final class KicadBoard {
    /** Canonical copper layer name -> the name the DSN uses. */
    public Map<String, String> layerNames = new LinkedHashMap<>();

    /** Bounds of rule areas that let traces through. */
    public List<double[]> openAreas = new ArrayList<>();

    public List<KicadPad> pads = new ArrayList<>();

    /** (shape, canonical layer, what it is) on copper layers. */
    public List<Copper> copper = new ArrayList<>();

    /** The project's minimums ({@link #projectRules}). */
    public Map<String, Double> rules = new LinkedHashMap<>();

    /**
     * The project sets KiCad's solder-mask bridge check to "ignore" ({@link #SEVERITY}): a pad's
     * mask opening then asks no more clearance than its copper.
     */
    public boolean maskBridgeIgnored;

    /** The board's solder-mask opening past a pad's copper. */
    public double mask = 0.0;

    /** Drawings on the Margin layer (lines, as drawn). */
    public List<Geometry> margin = new ArrayList<>();

    /** Solder mask left open on purpose. */
    public List<Opening> openings = new ArrayList<>();

    /** Zones whose fill has its corners rounded or cut. */
    public List<Rounded> rounded = new ArrayList<>();

    /** The copper zones, one entry for each outline on each layer. */
    public List<Zone> zones = new ArrayList<>();

    /** Rule areas that have a name (several may share one), for the custom rules. */
    public List<Area> areas = new ArrayList<>();

    /** Each part's courtyard (reference -> front, back; either null), for the custom rules. */
    public Map<String, Geometry[]> courtyards = new LinkedHashMap<>();

    /** The custom rules file beside the board (null: none). */
    public String dru;

    /**
     * Net class -> the gap and the width its differential pairs are drawn with ({@link
     * #projectPairs}).
     */
    public Map<String, double[]> pairClasses = new LinkedHashMap<>();
  }

  // -- the project ------------------------------------------------------------------

  /** A .kicad_pro file as strict JSON: nothing lenient is taken, nor anything after the value. */
  static JsonElement readJson(String path) throws IOException {
    String text = Files.readString(Path.of(path), StandardCharsets.UTF_8);
    JsonReader reader = new JsonReader(new StringReader(text));
    reader.setStrictness(Strictness.STRICT);
    JsonElement e = JsonParser.parseReader(reader);
    if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) {
      throw new JsonParseException("Extra data");
    }
    return e;
  }

  /** {@code json["board"]["design_settings"]["rules"]}. */
  static JsonObject projectRulesNode(String path) throws IOException {
    JsonElement root = readJson(path);
    return root.getAsJsonObject()
        .get("board")
        .getAsJsonObject()
        .get("design_settings")
        .getAsJsonObject()
        .get("rules")
        .getAsJsonObject();
  }

  /** {@code float(rules.get(key) or 0.0)}. */
  private static double getOrZero(JsonObject rules, String key) {
    JsonElement v = rules.get(key);
    if (v == null || v.isJsonNull()) {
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
      String s = p.getAsString();
      return s.isEmpty() ? 0.0 : Num.parse(s);
    }
    if ((v.isJsonArray() && v.getAsJsonArray().isEmpty())
        || (v.isJsonObject() && v.getAsJsonObject().isEmpty())) {
      return 0.0;
    }
    throw new ClassCastException("float() argument must be a string or a real number");
  }

  /**
   * On ({@code -Dwe.severity=false} off): a rule the project sets to "ignore" in its rule severities is
   * not kept (KiCad does not check it): the hole clearance not at all, the edge clearance at
   * {@link #IGNORED_EDGE} (copper stays on the board).
   */
  public static final boolean SEVERITY = !"false".equals(System.getProperty("we.severity"));

  /** mm: the edge clearance where the project ignores it. */
  public static final double IGNORED_EDGE = 0.001;

  /** Whether the project's design settings set the check {@code name} to "ignore". */
  public static boolean ignored(String path, String name) {
    try {
      JsonElement sev = readJson(path).getAsJsonObject().get("board").getAsJsonObject()
          .get("design_settings").getAsJsonObject().get("rule_severities");
      if (sev == null || !sev.isJsonObject()) {
        return false;
      }
      JsonElement v = sev.getAsJsonObject().get(name);
      return v != null && v.isJsonPrimitive() && "ignore".equals(v.getAsString());
    } catch (IOException | RuntimeException e) {
      return false;
    }
  }

  /** An exception's message, or its kind where it has none. */
  public static String said(Exception e) {
    return e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage() : e.getClass().getSimpleName();
  }

  /** Board-level minimums from a .kicad_pro file that a DSN does not carry (0: not set). */
  public static Map<String, Double> projectRules(String path) throws IOException {
    JsonObject rules = projectRulesNode(path);
    Map<String, Double> out = new LinkedHashMap<>();
    out.put("edge_clearance", SEVERITY && ignored(path, "copper_edge_clearance") ? IGNORED_EDGE : getOrZero(rules, "min_copper_edge_clearance"));
    out.put("hole_clearance", SEVERITY && ignored(path, "hole_clearance") ? 0.0 : getOrZero(rules, "min_hole_clearance"));
    out.put("min_clearance", getOrZero(rules, "min_clearance"));
    out.put("min_track_width", getOrZero(rules, "min_track_width"));
    out.put("via_annulus", getOrZero(rules, "min_via_annular_width"));
    out.put("via_diameter", getOrZero(rules, "min_via_diameter"));
    out.put("min_drill", getOrZero(rules, "min_through_hole_diameter"));
    out.put("hole_to_hole", getOrZero(rules, "min_hole_to_hole"));
    return out;
  }

  /**
   * Net class -> the gap and the width of its differential pairs, in mm (NaN: not set), from the
   * {@code net_settings} of a .kicad_pro file.
   */
  public static Map<String, double[]> projectPairs(String path) throws IOException {
    Map<String, double[]> out = new LinkedHashMap<>();
    JsonElement settings = readJson(path).getAsJsonObject().get("net_settings");
    JsonElement classes =
        settings != null && settings.isJsonObject()
            ? settings.getAsJsonObject().get("classes")
            : null;
    if (classes == null || !classes.isJsonArray()) {
      return out;
    }
    for (JsonElement c : classes.getAsJsonArray()) {
      if (!c.isJsonObject() || !c.getAsJsonObject().has("name")) {
        continue;
      }
      JsonObject cls = c.getAsJsonObject();
      double gap = getOrZero(cls, "diff_pair_gap");
      double width = getOrZero(cls, "diff_pair_width");
      out.put(
          cls.get("name").getAsString(),
          new double[] {gap > 0.0 ? gap : Double.NaN, width > 0.0 ? width : Double.NaN});
    }
    return out;
  }

  /** {@code os.path.splitext(path)[0]}. */
  static String stem(String path) {
    int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf(java.io.File.separatorChar));
    int dot = path.lastIndexOf('.');
    if (dot <= slash + 1) {
      return path;
    }
    // (a name of dots only, or starting with its only dot, has no extension)
    String base = path.substring(slash + 1);
    int lead = 0;
    while (lead < base.length() && base.charAt(lead) == '.') {
      lead++;
    }
    if (dot - slash - 1 < lead) {
      return path;
    }
    return path.substring(0, dot);
  }

  /** The board and project beside {@code dsnPath} (same name), or null if there is no board. */
  public static KicadBoard readKicad(String dsnPath) {
    return readKicad(dsnPath, new ArrayList<>());
  }

  /**
   * {@link #readKicad(String)}; a file that is there and cannot be read is named in {@code problems}
   * with what the board is then routed without (a file left out without a word looks the same as a
   * file that is not there, and the board would be routed on other rules than its own).
   */
  public static KicadBoard readKicad(String dsnPath, List<String> problems) {
    String stem = stem(dsnPath);
    String base = Path.of(stem).getFileName().toString();
    if (!Files.exists(Path.of(stem + ".kicad_pcb"))) {
      return null;
    }
    String without =
        ": the board is routed on the DSN alone, without the board file's pad shapes, pad clearances, holes,"
            + " zones and rule areas, and without the project's and the custom rules";
    List<Object> root;
    try {
      root = Dsn.parseSexpr(Dsn.readText(Path.of(stem + ".kicad_pcb")));
    } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
      problems.add(base + ".kicad_pcb could not be read (" + said(e) + ")" + without);
      return null;
    }
    if (root.isEmpty() || !"kicad_pcb".equals(root.get(0))) {
      problems.add(base + ".kicad_pcb is not a KiCad board file" + without);
      return null;
    }
    KicadBoard out = new KicadBoard();
    if (Files.exists(Path.of(stem + ".kicad_pro"))) {
      try {
        out.rules = projectRules(stem + ".kicad_pro");
        out.maskBridgeIgnored = SEVERITY && ignored(stem + ".kicad_pro", "solder_mask_bridge");
      } catch (IOException
          | RuntimeException e) { // (unreadable, or not what a project file holds)
        problems.add(
            base + ".kicad_pro could not be read (" + said(e) + "): the project's hole clearance and its other"
                + " board rules are not kept");
      }
      try {
        out.pairClasses = projectPairs(stem + ".kicad_pro");
      } catch (IOException | RuntimeException e) {
        // (said above where the file cannot be read at all; a project without net classes has none)
      }
    }
    if (Files.exists(Path.of(stem + ".kicad_dru"))) {
      try {
        out.dru = Dsn.readText(Path.of(stem + ".kicad_dru"));
      } catch (IOException e) {
        problems.add(base + ".kicad_dru could not be read (" + said(e) + "): the board's custom rules are not kept");
      }
    }
    for (List<Object> layer : children(child(root, "layers"), null)) {
      if (layer.size() >= 3 && layer.get(1) instanceof String name && name.endsWith(".Cu")) {
        out.layerNames.put(
            name, layer.size() > 3 && layer.get(3) instanceof String s ? s : name);
      }
    }
    List<Object> setup = child(root, "setup");
    List<Object> margin = setup != null ? child(setup, "pad_to_mask_clearance") : null;
    out.mask =
        margin != null && margin.size() > 1 && isNumber(margin.get(1))
            ? Num.parse(margin.get(1))
            : 0.0;
    for (Object x : root.subList(1, root.size())) {
      if (!(x instanceof List<?>)) {
        continue;
      }
      List<Object> item = Dsn.asList(x);
      String kind = Dsn.str(item.get(0));
      if (kind.equals("zone")) {
        ruleArea(item, out);
      } else if (kind.equals("footprint") || kind.equals("module")) {
        footprint(item, out);
      } else if (kind.equals("gr_text") || kind.equals("gr_text_box")) {
        text(item, place(0.0, 0.0, 0.0), out, kind, 0.0, "");
      } else if (kind.startsWith("gr_")) {
        drawing(item, place(0.0, 0.0, 0.0), out, kind, "", false);
      }
    }
    return out;
  }

  /** The number a list such as {@code (min_thickness 0.25)} gives, or {@code or} where it is none. */
  private static double number(List<Object> item, double or) {
    return item != null && item.size() > 1 && isNumber(item.get(1)) ? Num.parse(item.get(1)) : or;
  }

  /**
   * A copper zone: what a DSN leaves out of it. Its priority and clearance ({@link Zone}), and
   * whether its fill has its corners rounded or cut ({@code smoothing}): the DSN gives only its
   * outline, which reaches further into each corner.
   */
  private static void zone(List<Object> item, KicadBoard out) {
    List<Object> fill = child(item, "fill");
    List<Object> smoothing = fill != null ? child(fill, "smoothing") : null;
    List<Object> radius = fill != null ? child(fill, "radius") : null;
    boolean smooth =
        smoothing != null
            && smoothing.size() >= 2
            && !"none".equals(smoothing.get(1))
            && radius != null
            && isNumber(radius.get(1))
            && Num.parse(radius.get(1)) > 0;
    List<Object> net = child(item, "net_name");
    if (net == null) {
      net = child(item, "net");
    }
    String name =
        net != null && net.size() > 1 && net.get(1) instanceof String s && !isNumber(s) ? s : "";
    List<Object> ranked = child(item, "priority");
    int priority =
        ranked != null && ranked.size() > 1 && isNumber(ranked.get(1))
            ? (int) Math.rint(Num.parse(ranked.get(1)))
            : 0;
    List<Object> joins = child(item, "connect_pads");
    List<Object> kept = joins != null ? child(joins, "clearance") : null;
    double clearance =
        kept != null && kept.size() > 1 && isNumber(kept.get(1)) ? Num.parse(kept.get(1)) : 0.0;
    List<Object> attr = child(item, "attr");
    boolean teardrop = attr != null && child(attr, "teardrop") != null;
    // how the fill is made (plan.Planes counts what the routing leaves of it): the least width,
    // the thermal relief's gap and spokes, how a pad is joined ((connect_pads yes ...): solid;
    // no: not; thru_hole_only: spokes for through-hole pads only; nothing said: spokes)
    Pour.Join join = Pour.Join.SPOKES;
    if (joins != null && joins.size() > 1 && joins.get(1) instanceof String how) {
      join =
          switch (how) {
            case "yes" -> Pour.Join.SOLID;
            case "no" -> Pour.Join.NONE;
            case "thru_hole_only" -> Pour.Join.SPOKES_THROUGH;
            default -> Pour.Join.SPOKES;
          };
    }
    Pour.Fill how =
        new Pour.Fill(
            clearance,
            number(child(item, "min_thickness"), 0.0),
            number(fill != null ? child(fill, "thermal_gap") : null, 0.0),
            number(fill != null ? child(fill, "thermal_bridge_width") : null, 0.0),
            join);
    for (List<Object> polygon : children(item, "polygon")) {
      List<double[]> pts = new ArrayList<>();
      for (List<Object> xy : children(child(polygon, "pts"), "xy")) {
        pts.add(new double[] {Num.parse(xy.get(1)), -Num.parse(xy.get(2))});
      }
      if (pts.size() >= 3) {
        Geometry outline = Geo.buffer(Geo.polygon(pts), 0);
        for (String layer : layers(item)) {
          if (layer.endsWith(".Cu")) {
            out.zones.add(new Zone(name, layer, outline, priority, clearance, teardrop, how));
            if (smooth) {
              out.rounded.add(
                  new Rounded(
                      name,
                      layer,
                      outline,
                      Num.parse(radius.get(1)),
                      "chamfer".equals(smoothing.get(1))));
            }
          }
        }
      }
    }
  }

  /**
   * {@code shape} with each corner rounded to {@code radius} (or cut back by it), as KiCad smooths
   * a zone's fill: never by more than half of either side, so a small zone is rounded less, not
   * lost.
   */
  static Geometry smoothed(Geometry shape, double radius, boolean chamfer) {
    List<Geometry> parts = new ArrayList<>();
    for (int g = 0; g < shape.getNumGeometries(); g++) {
      Polygon p = (Polygon) shape.getGeometryN(g);
      List<org.locationtech.jts.geom.LinearRing> holes = new ArrayList<>();
      for (int h = 0; h < p.getNumInteriorRing(); h++) {
        holes.add(Geo.ring(ring(p.getInteriorRingN(h), radius, chamfer)));
      }
      Polygon q =
          Geo.F.createPolygon(
              Geo.ring(ring(p.getExteriorRing(), radius, chamfer)),
              holes.toArray(new org.locationtech.jts.geom.LinearRing[0]));
      parts.add(Geo.buffer(q, 0));
    }
    return Geo.union(parts);
  }

  private static List<double[]> ring(LineString coords, double radius, boolean chamfer) {
    Coordinate[] cs = coords.getCoordinates();
    List<double[]> pts = new ArrayList<>();
    for (int i = 0; i < cs.length - 1; i++) {
      pts.add(new double[] {cs[i].x, cs[i].y});
    }
    List<double[]> out = new ArrayList<>();
    int n = pts.size();
    for (int i = 0; i < n; i++) {
      double[] c = pts.get(i);
      double[] p = pts.get(Math.floorMod(i - 1, n));
      double[] q = pts.get((i + 1) % n);
      double ax = p[0] - c[0];
      double ay = p[1] - c[1];
      double bx = q[0] - c[0];
      double by = q[1] - c[1];
      double la = Geo.hypot(ax, ay);
      double lb = Geo.hypot(bx, by);
      double cos = la > 1e-9 && lb > 1e-9 ? (ax * bx + ay * by) / (la * lb) : -1.0;
      if (cos <= -1.0 + 1e-9) { // (no corner)
        out.add(c);
        continue;
      }
      ax /= la;
      ay /= la;
      bx /= lb;
      by /= lb;
      if (chamfer) {
        double d = Math.min(radius, Math.min(la / 2.0, lb / 2.0));
        out.add(new double[] {c[0] + ax * d, c[1] + ay * d});
        out.add(new double[] {c[0] + bx * d, c[1] + by * d});
        continue;
      }
      double half = Math.acos(Math.max(-1.0, Math.min(1.0, cos))) / 2.0;
      double r =
          Math.min(radius, Math.min(0.5 * la * Math.tan(half), 0.5 * lb * Math.tan(half)));
      double d = r / Math.tan(half); // vertex to where the arc starts
      double h = r / Math.sin(half); // and to its centre
      double ux = ax + bx;
      double uy = ay + by;
      double lu = Geo.hypot(ux, uy);
      double ox = c[0] + ux / lu * h;
      double oy = c[1] + uy / lu * h;
      double start = Math.atan2(c[1] + ay * d - oy, c[0] + ax * d - ox);
      double sweep =
          Num.floorMod(Math.atan2(c[1] + by * d - oy, c[0] + bx * d - ox) - start + Math.PI, 2.0 * Math.PI)
              - Math.PI;
      // (a hair under, so that a quarter turn is 8 steps whatever the last bit of the angle)
      int steps = Math.max(2, (int) Math.ceil(Math.abs(sweep) / (Math.PI / 16.0) - 1e-9));
      for (int k = 0; k <= steps; k++) {
        out.add(
            new double[] {
              ox + r * Math.cos(start + sweep * k / steps),
              oy + r * Math.sin(start + sweep * k / steps)
            });
      }
    }
    return out;
  }

  // -- the s-expression ---------------------------------------------------------------

  /** The first list after the head of {@code node} named {@code name} (null for no node). */
  private static List<Object> child(List<Object> node, String name) {
    if (node == null) {
      return null;
    }
    for (Object x : node.subList(Math.min(1, node.size()), node.size())) {
      if (x instanceof List<?> l && !l.isEmpty() && name.equals(l.get(0))) {
        return Dsn.asList(l);
      }
    }
    return null;
  }

  /** The lists after the head of {@code node} named {@code name} (all of them for null). */
  private static List<List<Object>> children(List<Object> node, String name) {
    List<List<Object>> out = new ArrayList<>();
    if (node == null) {
      return out;
    }
    for (Object x : node.subList(Math.min(1, node.size()), node.size())) {
      if (x instanceof List<?> l && !l.isEmpty() && (name == null || name.equals(l.get(0)))) {
        out.add(Dsn.asList(l));
      }
    }
    return out;
  }

  /** {@code [float(v) for v in node[1:1 + n]] if node else []}. */
  private static List<Double> numbers(List<Object> node, int n) {
    List<Double> out = new ArrayList<>();
    if (node == null || node.isEmpty()) {
      return out;
    }
    for (Object v : node.subList(1, Math.min(node.size(), 1 + n))) {
      out.add(Num.parse(v));
    }
    return out;
  }

  private static List<String> layers(List<Object> item) {
    List<Object> one = child(item, "layer");
    if (one != null) {
      return List.of(Dsn.str(one.get(1)));
    }
    List<Object> many = child(item, "layers");
    List<String> out = new ArrayList<>();
    if (many != null) {
      for (Object x : many.subList(1, many.size())) {
        if (x instanceof String s) {
          out.add(s);
        }
      }
    }
    return out;
  }

  // -- placing a part's own coordinates on the board ---------------------------------

  /** From a footprint's own coordinates to the board's (DSN) ones. */
  @FunctionalInterface
  interface Place {
    double[] at(double u, double v);
  }

  /**
   * A function from a footprint's own coordinates (KiCad's, y down) to the DSN's (y up): turned by
   * {@code angle} degrees and moved to x y. A part on the back is stored in the file already
   * turned over.
   */
  private static Place place(double x, double y, double angle) {
    double a = Math.toRadians(angle);
    double c = Math.cos(a);
    double s = Math.sin(a);
    return (u, v) -> new double[] {x + u * c + v * s, -(y - u * s + v * c)};
  }

  private static double at(List<Double> values, int i) {
    return i < values.size() ? values.get(i) : 0.0;
  }

  private static void footprint(List<Object> item, KicadBoard out) {
    List<Double> at = numbers(child(item, "at"), 3);
    double fx = at(at, 0);
    double fy = at(at, 1);
    double angle = at(at, 2);
    Place place = place(fx, fy, angle);
    String ref = "";
    for (List<Object> prop : children(item, "property")) {
      if (prop.size() > 2 && "Reference".equals(prop.get(1))) {
        ref = Dsn.str(prop.get(2));
      }
    }
    for (List<Object> text : children(item, "fp_text")) {
      if (text.size() > 2 && "reference".equals(text.get(1))) {
        ref = Dsn.str(text.get(2));
      }
    }
    double own = localClearance(item);
    Double mask = maskMargin(item);
    List<List<Geometry>> yard = List.of(new ArrayList<>(), new ArrayList<>());
    for (List<Object> pad : children(item, "pad")) {
      pad(pad, place, angle, ref, own, out);
      boolean opening = false;
      for (String l : layers(pad)) {
        opening |= l.endsWith(".Mask");
      }
      Double own2 = maskMargin(pad);
      out.pads.get(out.pads.size() - 1).mask =
          !opening ? Double.valueOf(-1.0) : own2 != null ? own2 : mask;
    }
    for (Object o : item.subList(1, item.size())) {
      if (!(o instanceof List<?>)) {
        continue;
      }
      List<Object> x = Dsn.asList(o);
      Object head = x.get(0);
      if ("fp_text".equals(head)
          || "fp_text_box".equals(head)
          || ("property".equals(head) && child(x, "layer") != null)) {
        text(x, place, out, (String) head, angle, ref);
      } else if (Dsn.str(head).startsWith("fp_")) {
        drawing(x, place, out, (String) head, ref, child(item, "net_tie_pad_groups") != null);
        List<String> on = layers(x);
        for (int side = 0; side < 2; side++) {
          if (on.contains(side == 0 ? "F.CrtYd" : "B.CrtYd")) {
            Geometry line = outline(x, place, (String) head);
            if (line != null) {
              yard.get(side).add(line);
            }
          }
        }
      }
    }
    if (!ref.isEmpty()) {
      Geometry[] both = new Geometry[2];
      for (int side = 0; side < 2; side++) {
        both[side] = enclosed(yard.get(side));
      }
      if (both[0] != null || both[1] != null) {
        out.courtyards.put(ref, both);
      }
    }
  }

  /**
   * The outline of a drawn line, rectangle, circle, arc or polygon as drawn (its centre line, or a
   * closed shape), placed by {@code place}; null if it is none of those.
   */
  private static Geometry outline(List<Object> item, Place place, String kind) {
    String name = kind.length() > 3 ? kind.substring(3) : "";
    switch (name) {
      case "line" -> {
        double[] a = pt(child(item, "start"), place);
        double[] b = pt(child(item, "end"), place);
        return a != null && b != null ? Geo.line(a, b) : null;
      }
      case "rect" -> {
        List<Double> a = numbers(child(item, "start"), 2);
        List<Double> b = numbers(child(item, "end"), 2);
        if (a.size() != 2 || b.size() != 2) {
          return null;
        }
        return Geo.polygon(
            List.of(
                place.at(a.get(0), a.get(1)),
                place.at(b.get(0), a.get(1)),
                place.at(b.get(0), b.get(1)),
                place.at(a.get(0), b.get(1))));
      }
      case "circle" -> {
        double[] c = pt(child(item, "center"), place);
        double[] e = pt(child(item, "end"), place);
        return c != null && e != null
            ? Geo.buffer(Geo.point(c[0], c[1]), Geo.hypot(c[0] - e[0], c[1] - e[1]), ARC_STEPS / 4)
            : null;
      }
      case "arc" -> {
        double[] start = pt(child(item, "start"), place);
        double[] mid = pt(child(item, "mid"), place);
        double[] end = pt(child(item, "end"), place);
        return start != null && mid != null && end != null ? Geo.line(arc(start, mid, end)) : null;
      }
      case "poly" -> {
        List<double[]> pts = new ArrayList<>();
        for (List<Object> xy : children(child(item, "pts"), "xy")) {
          pts.add(need(pt(xy, place)));
        }
        return pts.size() >= 3 ? Geo.polygon(pts) : null;
      }
      default -> {
        return null;
      }
    }
  }

  /** The area the outlines enclose (lines joined end to end, and closed shapes): null if none. */
  static Geometry enclosed(List<Geometry> outlines) {
    if (outlines.isEmpty()) {
      return null;
    }
    List<Geometry> areas = new ArrayList<>();
    List<Geometry> lines = new ArrayList<>();
    for (Geometry g : outlines) {
      if (g instanceof Polygon) {
        areas.add(g);
      } else {
        lines.add(g);
      }
    }
    if (!lines.isEmpty()) {
      org.locationtech.jts.operation.polygonize.Polygonizer poly =
          new org.locationtech.jts.operation.polygonize.Polygonizer();
      // (ends that miss each other by a hair still close the outline)
      Geometry noded = Geo.union(lines);
      poly.add(noded);
      for (Object o : poly.getPolygons()) {
        areas.add((Geometry) o);
      }
    }
    if (areas.isEmpty()) {
      return null;
    }
    Geometry all = Geo.buffer(Geo.union(areas), 0);
    return all.isEmpty() ? null : all;
  }

  private static Double maskMargin(List<Object> item) {
    List<Object> node = child(item, "solder_mask_margin");
    return node != null && node.size() > 1 && isNumber(node.get(1))
        ? Num.parse(node.get(1))
        : null;
  }

  private static double localClearance(List<Object> item) {
    for (String name : new String[] {"clearance", "local_clearance"}) {
      List<Object> node = child(item, name);
      if (node != null && node.size() > 1) {
        return Num.parse(node.get(1));
      }
    }
    return 0.0;
  }

  private static void pad(
      List<Object> item, Place place, double fpAngle, String ref, double own, KicadBoard out) {
    String number = item.size() > 1 && item.get(1) instanceof String s ? s : "";
    Object kind = item.size() > 2 ? item.get(2) : "";
    List<Double> at = numbers(child(item, "at"), 3);
    double px = at(at, 0);
    double py = at(at, 1);
    double[] xy = place.at(px, py);
    double x = xy[0];
    double y = xy[1];
    List<Double> size = numbers(child(item, "size"), 2);
    Set<String> layers = new LinkedHashSet<>();
    List<String> itemLayers = layers(item);
    for (String name : itemLayers) {
      if (name.equals("*.Cu") || name.equals("F&B.Cu")) {
        layers.add("*");
      } else if (name.endsWith(".Cu")) {
        layers.add(name);
      }
    }
    KicadPad pad = new KicadPad(ref, number, x, y, layers);
    pad.plated = !"np_thru_hole".equals(kind);
    pad.size = size.isEmpty() ? 0.0 : Collections.min(size);
    double local = localClearance(item);
    pad.clearance = local != 0.0 ? local : own;
    List<String> bared = new ArrayList<>();
    for (String l : itemLayers) {
      if (MASKED.containsKey(l)) {
        bared.add(MASKED.get(l));
      }
    }
    if (bared.isEmpty() && (itemLayers.contains("*.Mask") || itemLayers.contains("F&B.Mask"))) {
      bared.addAll(MASKED.values());
    }
    double turn = at.size() > 2 ? at.get(2) : 0.0;
    if (layers.isEmpty() && !bared.isEmpty() && size.size() == 2) {
      // a pad of mask only: copper bared where there is no pad
      double w = size.get(0);
      double h = size.get(1);
      Object shape = item.size() > 3 ? item.get(3) : "rect";
      Geometry opening;
      if ("circle".equals(shape) || ("oval".equals(shape) && Math.abs(w - h) < 1e-9)) {
        opening = Geo.buffer(Geo.point(x, y), w / 2.0 * AROUND, ARC_STEPS / 4);
      } else {
        double c = Math.cos(Math.toRadians(turn));
        double s = Math.sin(Math.toRadians(turn));
        Place corner = (u, v) -> new double[] {x + u * c + v * s, y + u * s - v * c};
        opening =
            Geo.polygon(
                List.of(
                    corner.at(-w / 2, -h / 2),
                    corner.at(w / 2, -h / 2),
                    corner.at(w / 2, h / 2),
                    corner.at(-w / 2, h / 2)));
      }
      Double margin = maskMargin(item);
      opening = margin != null && margin != 0.0 ? Geo.buffer(opening, margin) : opening;
      for (String layer : bared) {
        out.openings.add(new Opening(opening, layer, margin == null));
      }
    }
    if (item.size() > 3 && "custom".equals(item.get(3))) {
      List<Polygon> outlines = new ArrayList<>();
      for (boolean mirrored : new boolean[] {false, true}) {
        Polygon o = custom(item, x, y, turn, size, mirrored);
        if (o != null) {
          outlines.add(o);
        }
      }
      pad.outlines = outlines;
    }
    List<Object> drill = child(item, "drill");
    if (drill != null && ("thru_hole".equals(kind) || "np_thru_hole".equals(kind))) {
      List<Double> values = new ArrayList<>();
      for (Object v : drill.subList(1, drill.size())) {
        if (v instanceof String s && isNumber(s)) {
          values.add(Num.parse(s));
        }
      }
      boolean oval = drill.subList(1, drill.size()).contains("oval");
      if (!values.isEmpty()) {
        double w = values.get(0);
        double h = oval && values.size() > 1 ? values.get(1) : values.get(0);
        pad.drill = Math.min(w, h);
        List<Double> offset = numbers(child(drill, "offset"), 2);
        double[] hxy =
            place.at(
                px + (!offset.isEmpty() ? offset.get(0) : 0.0),
                py + (!offset.isEmpty() ? offset.get(1) : 0.0));
        // An oval hole is a slot (a stadium: a line with round ends), not an ellipse, which falls
        // inside it.
        double[] run =
            w >= h
                ? new double[] {Math.abs(w - h) / 2.0, 0.0}
                : new double[] {0.0, Math.abs(w - h) / 2.0};
        Geometry hole =
            oval && Math.abs(w - h) > 1e-9
                ? Geo.buffer(
                    Geo.line(new double[] {-run[0], -run[1]}, run),
                    Math.min(w, h) / 2.0 * AROUND,
                    ARC_STEPS / 4)
                : Geo.buffer(Geo.point(0, 0), w / 2.0 * AROUND, ARC_STEPS / 4);
        // (the pad's angle in the file includes its part's)
        pad.hole = Geo.translate(Geo.affinityRotate(hole, turn), hxy[0], hxy[1]);
      }
    }
    out.pads.add(pad);
  }

  /**
   * A custom pad's copper: its anchor and its primitives, turned by the pad's angle (which includes
   * its part's) and put at (x, y) in the board's coordinates (y up); {@code mirrored}, the same
   * flipped about the pad's axis. Null if it is not one piece.
   */
  private static Polygon custom(
      List<Object> item, double x, double y, double turn, List<Double> size, boolean mirrored) {
    double c = Math.cos(Math.toRadians(turn));
    double s = Math.sin(Math.toRadians(turn));
    double flip = mirrored ? 1.0 : -1.0; // the file's y is down
    Place place = (u, v) -> new double[] {x + u * c - flip * v * s, y + u * s + flip * v * c};
    List<Object> options = child(item, "options");
    List<Object> anchor = options != null ? child(options, "anchor") : null;
    double w = at(size, 0);
    double h = at(size, 1);
    List<Geometry> parts = new ArrayList<>();
    if (anchor != null && anchor.size() > 1 && "rect".equals(anchor.get(1))) {
      parts.add(
          Geo.polygon(
              List.of(
                  place.at(-w / 2, -h / 2),
                  place.at(w / 2, -h / 2),
                  place.at(w / 2, h / 2),
                  place.at(-w / 2, h / 2))));
    } else if (w > 0) {
      parts.add(Geo.buffer(Geo.point(x, y), w / 2.0 * AROUND, ARC_STEPS / 4));
    }
    List<Object> primitives = child(item, "primitives");
    if (primitives != null) {
      for (Object o : primitives.subList(1, primitives.size())) {
        if (o instanceof List<?> l && Dsn.str(l.get(0)).startsWith("gr_")) {
          Geometry shape = shape(Dsn.asList(l), place, (String) l.get(0));
          if (shape != null) {
            parts.add(shape);
          }
        }
      }
    }
    Geometry shape = parts.isEmpty() ? null : Geo.union(parts);
    return shape instanceof Polygon p && !p.isEmpty() ? p : null;
  }

  /** {@code float(text)} would succeed (a list is not a number). */
  private static boolean isNumber(Object text) {
    return text instanceof String s && Num.isNumber(s);
  }

  // -- what is drawn and written on copper -------------------------------------------

  private static double width(List<Object> item) {
    List<Object> stroke = child(item, "stroke");
    List<Object> node = stroke != null ? child(stroke, "width") : child(item, "width");
    return node != null && node.size() > 1 ? Num.parse(node.get(1)) : 0.0;
  }

  private static boolean filled(List<Object> item) {
    List<Object> fill = child(item, "fill");
    if (fill == null || fill.size() <= 1) {
      return false;
    }
    Object f = fill.get(1);
    return "solid".equals(f) || "yes".equals(f) || "true".equals(f);
  }

  /** Points along the circle through three points, from start to end through mid. */
  private static List<double[]> arc(double[] start, double[] mid, double[] end) {
    double ax = start[0];
    double ay = start[1];
    double bx = mid[0];
    double by = mid[1];
    double cx = end[0];
    double cy = end[1];
    double d = 2.0 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by));
    if (Math.abs(d) < 1e-12) {
      return new ArrayList<>(List.of(start, end));
    }
    double ux =
        ((ax * ax + ay * ay) * (by - cy)
                + (bx * bx + by * by) * (cy - ay)
                + (cx * cx + cy * cy) * (ay - by))
            / d;
    double uy =
        ((ax * ax + ay * ay) * (cx - bx)
                + (bx * bx + by * by) * (ax - cx)
                + (cx * cx + cy * cy) * (bx - ax))
            / d;
    double r = Geo.hypot(ax - ux, ay - uy);
    double t0 = Math.atan2(start[1] - uy, start[0] - ux);
    double t1 = Math.atan2(end[1] - uy, end[0] - ux);
    double tm = Math.atan2(mid[1] - uy, mid[0] - ux);
    double span = Num.floorMod(t1 - t0, 2 * Math.PI);
    if (Num.floorMod(tm - t0, 2 * Math.PI) > span) { // mid is the other way round
      span -= 2 * Math.PI;
    }
    List<double[]> out = new ArrayList<>();
    for (int i = 0; i <= ARC_STEPS; i++) {
      out.add(
          new double[] {
            ux + r * Math.cos(t0 + span * i / ARC_STEPS),
            uy + r * Math.sin(t0 + span * i / ARC_STEPS)
          });
    }
    return out;
  }

  private static void drawing(
      List<Object> item, Place place, KicadBoard out, String kind, String ref, boolean tie) {
    List<String> names = layers(item);
    List<String> copper = new ArrayList<>();
    List<String> bared = new ArrayList<>();
    for (String l : names) {
      if (l.endsWith(".Cu")) {
        copper.add(l);
      }
      if (MASKED.containsKey(l)) {
        bared.add(MASKED.get(l));
      }
    }
    if (names.contains("Margin")) {
      Geometry shape = shape(item, place, kind);
      if (shape != null) {
        out.margin.add(shape instanceof Polygon ? shape.getBoundary() : shape);
      }
    }
    if (copper.isEmpty() && bared.isEmpty()) {
      return;
    }
    Geometry shape = shape(item, place, kind);
    if (shape == null) {
      return;
    }
    for (String layer : bared) {
      out.openings.add(new Opening(shape, layer, false));
    }
    String what = !ref.isEmpty() ? "a drawing of " + ref : "a drawing";
    for (String layer : copper) {
      out.copper.add(new Copper(shape, layer, what, tie));
    }
  }

  /** The node's two numbers as a point, placed by {@code place}; null for no node. */
  private static double[] pt(List<Object> node, Place place) {
    if (node == null || node.isEmpty()) {
      return null;
    }
    List<Double> xy = numbers(node, 2);
    if (xy.size() != 2) {
      throw new ClassCastException("a point needs two coordinates");
    }
    return place.at(xy.get(0), xy.get(1));
  }

  private static double[] need(double[] p) {
    if (p == null) {
      throw new NullPointerException("a point is missing");
    }
    return p;
  }

  /**
   * The copper of a drawn line, rectangle, circle, arc or polygon ({@code fp_}, {@code gr_}, or a
   * custom pad's primitive), placed by {@code place}; null if empty.
   */
  private static Geometry shape(List<Object> item, Place place, String kind) {
    double width = width(item);
    Geometry shape = null;
    boolean solid = filled(item);
    String name = kind.length() > 3 ? kind.substring(3) : "";
    switch (name) {
      case "line" ->
          shape =
              Geo.line(
                  need(pt(child(item, "start"), place)), need(pt(child(item, "end"), place)));
      case "rect" -> { // (its corners placed one by one: a turned part turns it)
        List<Double> a = numbers(child(item, "start"), 2);
        List<Double> b = numbers(child(item, "end"), 2);
        if (a.size() != 2 || b.size() != 2) {
          throw new IllegalArgumentException("not enough values to unpack");
        }
        double x0 = a.get(0);
        double y0 = a.get(1);
        double x1 = b.get(0);
        double y1 = b.get(1);
        shape =
            Geo.buffer(
                Geo.polygon(
                    List.of(
                        place.at(x0, y0), place.at(x1, y0), place.at(x1, y1), place.at(x0, y1))),
                0);
      }
      case "circle" -> {
        double[] c = need(pt(child(item, "center"), place));
        double[] e = need(pt(child(item, "end"), place));
        shape =
            Geo.buffer(
                Geo.point(c[0], c[1]),
                Geo.hypot(c[0] - e[0], c[1] - e[1]) * AROUND,
                ARC_STEPS / 4);
      }
      case "arc" -> {
        double[] start = pt(child(item, "start"), place);
        double[] mid = pt(child(item, "mid"), place);
        double[] end = pt(child(item, "end"), place);
        if (start != null && mid != null && end != null) {
          shape = Geo.line(arc(start, mid, end));
        }
      }
      case "poly", "curve" -> {
        List<double[]> pts = new ArrayList<>();
        List<Object> ptsNode = child(item, "pts");
        if (ptsNode != null) {
          for (Object o : ptsNode.subList(1, ptsNode.size())) {
            if (o instanceof List<?> l && "xy".equals(l.get(0))) {
              pts.add(need(pt(Dsn.asList(l), place)));
            } else if (o instanceof List<?> l && "arc".equals(l.get(0))) {
              List<Object> node = Dsn.asList(l);
              pts.addAll(
                  arc(
                      need(pt(child(node, "start"), place)),
                      need(pt(child(node, "mid"), place)),
                      need(pt(child(node, "end"), place))));
            }
          }
        }
        if (pts.size() >= 3 && name.equals("poly")) {
          shape = Geo.buffer(Geo.polygon(pts), 0);
          // a polygon on copper is filled unless it says not
          solid = solid || child(item, "fill") == null;
        } else if (pts.size() >= 2) {
          shape = Geo.line(pts);
        }
      }
      default -> {}
    }
    if (shape == null || shape.isEmpty()) {
      return null;
    }
    if (shape instanceof Polygon p && !solid) {
      shape = p.getExteriorRing();
    }
    return !(shape instanceof Polygon && width <= 0)
        ? Geo.buffer(shape, Math.max(width, 1e-3) / 2.0, 4)
        : shape;
  }

  private static final Set<String> TEXT_KINDS =
      Set.of("reference", "value", "user", "Reference", "Value");

  /**
   * Text on a copper layer, as the box it fills (KiCad's stroke font is not modelled: a box a
   * little larger than the letters).
   */
  private static void text(
      List<Object> item, Place place, KicadBoard out, String kind, double fpAngle, String ref) {
    List<String> layers = new ArrayList<>();
    for (String l : layers(item)) {
      if (l.endsWith(".Cu")) {
        layers.add(l);
      }
    }
    List<Object> rest = item.subList(1, item.size());
    if (layers.isEmpty() || child(item, "hide") != null || rest.contains("hide")) {
      return;
    }
    List<Object> effects = child(item, "effects");
    if (effects != null
        && (effects.subList(1, effects.size()).contains("hide")
            || child(effects, "hide") != null)) {
      return;
    }
    String text = "";
    for (Object x : rest) {
      if (x instanceof String s && !TEXT_KINDS.contains(s) && !isNumber(s)) {
        text = s;
        break;
      }
    }
    if (kind.equals("property") || kind.equals("fp_text")) {
      // (fp_text reference "R1"): its kind first
      text = item.size() > 2 && item.get(2) instanceof String s ? s : "";
    } else if (kind.equals("gr_text") || kind.equals("gr_text_box") || kind.equals("fp_text_box")) {
      // its text first, which may be a number ("4")
      text = item.size() > 1 && item.get(1) instanceof String s ? s : "";
    }
    if (text.strip().isEmpty()) {
      return;
    }
    List<Object> font = effects != null ? child(effects, "font") : null;
    List<Double> size = font != null ? numbers(child(font, "size"), 2) : List.of();
    double height = size.size() > 0 ? size.get(0) : 1.0;
    double width = size.size() > 1 ? size.get(1) : 1.0;
    List<Object> thickness = font != null ? child(font, "thickness") : null;
    double thick = thickness != null ? Num.parse(thickness.get(1)) : 0.15 * height;
    String[] lines = text.contains("\\n") ? text.split("\\\\n", -1) : text.split("\n", -1);
    double longest = 0;
    for (String line : lines) {
      longest = Math.max(longest, OLD_TEXT ? line.codePointCount(0, line.length()) * CHAR : advance(line));
    }
    double w = longest * width + 2.0 * thick;
    double h = (lines.length - 1) * LINE * height + TALL * height + 2.0 * thick;
    List<Object> justify = effects != null ? child(effects, "justify") : null;
    Set<Object> flags = justify != null ? Set.copyOf(justify.subList(1, justify.size())) : Set.of();
    boolean leftOrRight = flags.contains("left") || flags.contains("right");
    double left = !leftOrRight ? -w / 2.0 : (flags.contains("left") ? 0.0 : -w);
    if (flags.contains("mirror")) {
      left = -w - left;
    }
    boolean topOrBottom = flags.contains("top") || flags.contains("bottom");
    double bottom = !topOrBottom ? -h / 2.0 : (flags.contains("top") ? -h : 0.0);
    List<Double> at = numbers(child(item, "at"), 3);
    double tx = at(at, 0);
    double ty = at(at, 1);
    double angle = at.size() > 2 ? at.get(2) : 0.0;
    Geometry shape = Geo.box(left, bottom, left + w, bottom + h); // around the anchor, y up
    shape = Geo.affinityRotate(shape, angle, 0, 0); // (the angle in the file includes a part's)
    double[] xy = place.at(tx, ty);
    shape = Geo.translate(shape, xy[0], xy[1]);
    int cut = text.offsetByCodePoints(0, Math.min(20, text.codePointCount(0, text.length())));
    String what = "text '" + text.substring(0, cut) + "'" + (!ref.isEmpty() ? " of " + ref : "");
    for (String layer : layers) {
      out.copper.add(new Copper(shape, layer, what));
    }
  }

  private static void ruleArea(List<Object> item, KicadBoard out) {
    List<Object> keepout = child(item, "keepout");
    if (keepout == null) {
      zone(item, out);
      return; // a copper zone, not a rule area
    }
    List<Object> named = child(item, "name");
    if (named != null && named.size() > 1 && named.get(1) instanceof String name && !name.isEmpty()) {
      List<String> on = new ArrayList<>();
      for (String l : layers(item)) {
        if (l.endsWith(".Cu")) {
          on.add(l);
        }
      }
      for (List<Object> polygon : children(item, "polygon")) {
        List<double[]> pts = new ArrayList<>();
        for (List<Object> xy : children(child(polygon, "pts"), "xy")) {
          pts.add(new double[] {Num.parse(xy.get(1)), -Num.parse(xy.get(2))});
        }
        if (pts.size() >= 3) {
          Geometry shape = Geo.buffer(Geo.polygon(pts), 0);
          if (!shape.isEmpty()) {
            out.areas.add(new Area(name, shape, on));
          }
        }
      }
    }
    for (List<Object> rule : children(keepout, "tracks")) {
      if (rule.size() > 1 && "not_allowed".equals(rule.get(1))) {
        return; // it does keep traces out
      }
    }
    for (List<Object> polygon : children(item, "polygon")) {
      List<double[]> pts = new ArrayList<>();
      for (List<Object> xy : children(child(polygon, "pts"), "xy")) {
        pts.add(new double[] {Num.parse(xy.get(1)), -Num.parse(xy.get(2))});
      }
      if (!pts.isEmpty()) {
        double[] b = {
          Double.POSITIVE_INFINITY,
          Double.POSITIVE_INFINITY,
          Double.NEGATIVE_INFINITY,
          Double.NEGATIVE_INFINITY
        };
        for (double[] p : pts) {
          b[0] = Math.min(b[0], p[0]);
          b[1] = Math.min(b[1], p[1]);
          b[2] = Math.max(b[2], p[0]);
          b[3] = Math.max(b[3], p[1]);
        }
        out.openAreas.add(b);
      }
    }
  }

  // -- putting it into the design ----------------------------------------------------

  private record Key(String ref, String number) {}

  /** {@code pad.name.split("@")[0].rpartition("-")}: (ref, number). */
  private static Key keyOf(String name) {
    int at = name.indexOf('@');
    String s = at >= 0 ? name.substring(0, at) : name;
    int dash = s.lastIndexOf('-');
    return dash < 0 ? new Key("", s) : new Key(s.substring(0, dash), s.substring(dash + 1));
  }

  /**
   * Puts into {@code design} (as {@link Dsn#readDsn} made it) what {@code kicad} adds: the board's
   * minimum clearance, vias as large as its minimum ring and drill, the hole clearance (from vias,
   * from pads whose ring is narrow, and from holes on layers their pad has no copper on), local
   * clearances, text and drawings on copper; and on the board's differential pairs what is asked
   * of them ({@link #pairs}). Returns a line saying what was taken, or "" if nothing was.
   */
  public static String apply(Design design, KicadBoard kicad) {
    Board board = design.board;
    Rules rules = board.rules;
    Map<String, Double> r = kicad.rules;
    List<String> said = new ArrayList<>();
    Map<String, Integer> index = new LinkedHashMap<>();
    for (int i = 0; i < board.layers.size(); i++) {
      index.put(board.layers.get(i), i);
    }
    java.util.function.Function<String, Integer> on =
        canonical -> index.get(kicad.layerNames.getOrDefault(canonical, canonical));
    rules.minWidth = Math.max(r.getOrDefault("min_track_width", 0.0), NARROWEST);
    // (a floor under every class's clearance)
    double least = r.getOrDefault("min_clearance", 0.0);
    if (least > rules.baseClearance() + 1e-9) {
      if (least > rules.clearance + 1e-9) {
        rules.clearance = least;
      }
      rules.netClearance.replaceAll((n, c) -> Math.max(c, least));
      rules.netClearance.values().removeIf(c -> Math.abs(c - rules.clearance) < 1e-12);
      said.add("the board's minimum clearance, " + Num.g(least) + " mm");
    }
    double drill = Math.max(rules.viaDrill, r.getOrDefault("min_drill", 0.0));
    double diameter =
        Math.max(
            rules.viaDiameter + drill - rules.viaDrill,
            Math.max(
                drill + 2.0 * r.getOrDefault("via_annulus", 0.0),
                r.getOrDefault("via_diameter", 0.0)));
    if (diameter > rules.viaDiameter + 1e-9 || drill > rules.viaDrill + 1e-9) {
      rules.viaDiameter = diameter;
      rules.viaDrill = drill;
      design.viaShapes = new ArrayList<>();
      design.viaPadstack =
          "Via[0-"
              + (board.layers.size() - 1)
              + "]_"
              + Num.roundToLong(diameter * 1000)
              + ":"
              + Num.roundToLong(drill * 1000)
              + "_um";
      said.add(
          "vias of "
              + Num.g(diameter)
              + "/"
              + Num.g(drill)
              + " mm, the board's minimum ring and drill");
    }
    // the classes' own vias, raised to the same minimum ring and drill
    for (var e : rules.netVia.entrySet()) {
      double[] v = e.getValue();
      double d = Math.max(v[1], r.getOrDefault("min_drill", 0.0));
      double dia =
          Math.max(
              v[0] + d - v[1],
              Math.max(d + 2.0 * r.getOrDefault("via_annulus", 0.0), r.getOrDefault("via_diameter", 0.0)));
      e.setValue(new double[] {dia, d});
    }
    if (r.getOrDefault("hole_to_hole", 0.0) > 0.0) {
      rules.holeToHole = r.get("hole_to_hole");
    }
    double hole = r.getOrDefault("hole_clearance", 0.0);
    rules.holeClearance = hole;
    if (hole > (rules.viaDiameter - rules.viaDrill) / 2.0 + 1e-9) {
      rules.viaClearance = hole - (rules.viaDiameter - rules.viaDrill) / 2.0;
    }
    // Custom pads: their own copper. A DSN gives only its convex hull, which can
    // cover another pad (a reversible part's jumpers, bent round each other's pins).
    Map<Key, List<KicadPad>> customs = new LinkedHashMap<>();
    for (KicadPad kp : kicad.pads) {
      if (!kp.outlines.isEmpty()) {
        customs.computeIfAbsent(new Key(kp.ref, kp.number), k -> new ArrayList<>()).add(kp);
      }
    }
    int shaped = 0;
    if (!customs.isEmpty()) {
      for (Pad pad : board.pads) {
        double bestOff = 0;
        Polygon bestOutline = null;
        KicadPad bestPad = null;
        for (KicadPad kp : customs.getOrDefault(keyOf(pad.name), List.of())) {
          // (as placed and mirrored: the one whose hull is the DSN's)
          for (Polygon outline : kp.outlines) {
            double off =
                Geo.symDifference(outline.convexHull(), pad.shape).getArea()
                    / Math.max(pad.shape.getArea(), 1e-9);
            if (off < 0.05 && (bestOutline == null || off < bestOff)) {
              bestOff = off;
              bestOutline = outline;
              bestPad = kp;
            }
          }
        }
        if (bestOutline != null && bestOutline.getArea() < pad.shape.getArea() * 0.98) {
          pad.shape = bestOutline;
          pad.anchor = new double[] {bestPad.x, bestPad.y};
          shaped++;
        }
      }
    }
    if (shaped > 0) {
      said.add("the shapes of " + shaped + " custom pads (a DSN has only their outline's hull)");
    }
    // Pads: their local clearance, and what the hole clearance asks where the ring is narrow.
    Map<Key, List<KicadPad>> found = new LinkedHashMap<>();
    for (KicadPad kp : kicad.pads) {
      found.computeIfAbsent(new Key(kp.ref, kp.number), k -> new ArrayList<>()).add(kp);
    }
    int local = 0;
    int narrow = 0;
    int masked = 0;
    for (Pad pad : board.pads) {
      List<KicadPad> mine = found.get(keyOf(pad.name));
      if (mine == null || mine.isEmpty()) {
        continue;
      }
      double[] c = pad.centre();
      double cx = c[0];
      double cy = c[1];
      KicadPad kp = null;
      double best = 0;
      for (KicadPad p : mine) {
        double d = (p.x - cx) * (p.x - cx) + (p.y - cy) * (p.y - cy);
        if (kp == null || d < best) {
          kp = p;
          best = d;
        }
      }
      if (best > 4.0) {
        continue;
      }
      double need = kp.clearance;
      double cl = rules.clearance(pad.netId); // what its class asks already
      if (kp.clearance > cl + 1e-9) {
        local++;
      }
      // Foreign copper inside a pad's solder-mask opening is bared beside it: KiCad's "solder
      // mask bridge".
      double opening = kp.mask == null ? kicad.mask : kp.mask;
      if (!kicad.maskBridgeIgnored && opening > cl - rules.margin + 1e-9) {
        masked++;
        need = Math.max(need, opening);
      }
      if (kp.drill != 0.0 && kp.plated && hole > (kp.size - kp.drill) / 2.0 + 1e-9) {
        if (hole - (kp.size - kp.drill) / 2.0 > cl + 1e-9) {
          narrow++;
        }
        need = Math.max(need, hole - (kp.size - kp.drill) / 2.0);
      }
      pad.clearance = Math.max(pad.clearance, need);
      pad.override = kp.clearance; // (as given: where it is less than the class asks, the check goes by it)
    }
    if (local > 0) {
      said.add("local clearances on " + local + " pads");
    }
    if (masked > 0) {
      said.add("solder-mask openings wider than the clearance on " + masked + " pads");
    }
    // Holes where no copper of their pad is: on every layer for one without plating, else on the
    // layers it lacks.
    int holes = 0;
    Set<Integer> every = new TreeSet<>();
    for (int i = 0; i < board.layers.size(); i++) {
      every.add(i);
    }
    for (KicadPad kp : kicad.pads) {
      if (kp.hole == null) {
        continue;
      }
      Set<Integer> has = new TreeSet<>();
      if (kp.layers.contains("*")) {
        has.addAll(every);
      } else {
        for (String l : kp.layers) {
          Integer i = on.apply(l);
          if (i != null) {
            has.add(i);
          }
        }
      }
      Set<Integer> bare = new TreeSet<>(every);
      if (kp.plated) {
        bare.removeAll(has);
      }
      if (!bare.isEmpty()) {
        // (a local clearance of the pad holds its hole too: a mounting hole's 1.55 mm, against the
        // board's 0.15)
        Dsn.addObstacle(
            board,
            kp.hole,
            -1,
            bare.equals(every) ? null : bare,
            Math.max(hole, kp.clearance),
            true);
        holes++;
      }
    }
    List<String> kept = new ArrayList<>();
    if (rules.viaClearance != 0.0) {
      kept.add("vias");
    }
    if (narrow > 0) {
      kept.add(narrow + " pads with a narrow ring");
    }
    if (holes > 0) {
      kept.add(holes + " holes");
    }
    if (!kept.isEmpty() && hole > 0) {
      said.add(
          "the hole clearance, " + Num.g(hole) + " mm, kept from " + String.join(", ", kept));
    } else if (holes > 0) {
      said.add(holes + " holes kept clear");
    }
    // Copper that is not a pad: its net is that of the pads it touches. One that joins two nets is
    // of no net to KiCad. In a footprint that declares a net tie KiCad lets the tied nets touch it:
    // the pads are cut out of it and every trace keeps clear of the rest (the check lets the tied
    // nets touch it). Else it is measured whole, against the traces of its pads' nets too: a solder
    // jumper's bridge, which reaches into its two pads (ulx3s RP1 to RP3; T27), stays whole, and a
    // trace or teardrop that lands on such a pad keeps clear of the part inside the pad as well.
    List<Pad> pads = new ArrayList<>(board.pads);
    List<Polygon> padShapes = new ArrayList<>();
    for (Pad p : pads) {
      padShapes.add(p.shape);
    }
    Spatial.Tree tree = pads.isEmpty() ? null : new Spatial.Tree(padShapes);
    int drawn = 0;
    for (Copper cu : kicad.copper) {
      Geometry shape = cu.shape();
      Integer i = on.apply(cu.layer());
      if (i == null) {
        continue;
      }
      List<Pad> touched = new ArrayList<>();
      if (tree != null) {
        for (int j : tree.intersects(shape)) {
          if (pads.get(j).layers == null || pads.get(j).layers.contains(i)) {
            touched.add(pads.get(j));
          }
        }
      }
      Set<Integer> nets = new LinkedHashSet<>();
      for (Pad p : touched) {
        nets.add(p.netId);
      }
      boolean tie = nets.size() > 1 && (cu.tie() || !TIE_DECLARED);
      if (tie) {
        List<Geometry> ts = new ArrayList<>();
        for (Pad p : touched) {
          ts.add(p.shape);
        }
        shape = Geo.difference(shape, Geo.union(ts));
        if (shape.isEmpty()) {
          continue;
        }
      }
      int net = nets.size() == 1 ? nets.iterator().next() : -1;
      int at = board.obstacles.size();
      Dsn.addObstacle(board, shape, net, Set.of(i), 0.0, true);
      if (tie) {
        for (Obstacle o : board.obstacles.subList(at, board.obstacles.size())) {
          o.tied = Set.copyOf(nets);
        }
      }
      drawn++;
    }
    if (drawn > 0) {
      said.add(drawn + " texts and drawings on copper");
    }
    // Solder mask left open on purpose (drawn on a mask layer, or a pad of mask only): a trace of
    // another net there would be bared beside what is there (KiCad's "solder mask bridge").
    // Copper of the one net it already bares may.
    int opened = 0;
    for (Opening op : kicad.openings) {
      Geometry shape = op.shape();
      Integer i = on.apply(op.layer());
      if (i == null || shape.isEmpty()) {
        continue;
      }
      if (op.widened() && kicad.mask > 0) {
        shape = Geo.buffer(shape, kicad.mask);
      }
      Set<Integer> nets = new LinkedHashSet<>();
      if (tree != null) {
        for (int j : tree.intersects(shape)) {
          if (pads.get(j).layers == null || pads.get(j).layers.contains(i)) {
            nets.add(pads.get(j).netId);
          }
        }
      }
      if (nets.size() > 1) {
        continue;
      }
      int net = !nets.isEmpty() ? nets.iterator().next() : -1;
      Dsn.addObstacle(board, shape, net, Set.of(i), 0.0, net >= 0);
      opened++;
    }
    if (opened > 0) {
      said.add(opened + " openings in the solder mask");
    }
    board.margin = new ArrayList<>(kicad.margin);
    String custom = locals(design, kicad, on, least);
    if (!custom.isEmpty()) {
      said.add(custom);
    }
    String paired = pairs(design, kicad);
    if (!paired.isEmpty()) {
      said.add(paired);
    }
    List<Zone> own = new ArrayList<>();
    for (int k = 0; k < board.pours.size(); k++) {
      Pour pour = board.pours.get(k);
      Zone zone = zoneOf(pour, design, kicad, on);
      own.add(zone);
      if (zone != null && zone.fill() != null) {
        board.pours.set(k, new Pour(pour.net(), pour.layer(), pour.outline(), zone.fill()));
      }
    }
    // A pour whose fill has rounded corners has no copper in the corners of its outline
    // (plan.Fanout).
    for (int k = 0; k < board.pours.size(); k++) {
      Pour pour = board.pours.get(k);
      for (Rounded rd : kicad.rounded) {
        Integer layer = on.apply(rd.layer());
        Integer netId = design.netIds.get(rd.net());
        if (layer != null
            && layer == pour.layer()
            && netId != null
            && netId == pour.net()
            && Geo.symDifference(rd.outline(), pour.outline()).getArea()
                < 0.01 * pour.outline().getArea()) {
          Geometry smooth = smoothed(pour.outline(), rd.radius(), rd.chamfered());
          if (!smooth.isEmpty()) {
            board.pours.set(k, pour.within(smooth));
          }
          break;
        }
      }
    }
    int overlaid = overlaid(design, kicad, on, own);
    if (overlaid > 0) {
      said.add(overlaid + " planes without the area a zone of higher priority takes from them");
    }
    return String.join(", ", said);
  }

  /** The zone a pour was read from: of its net, on its layer, with its outline (null: none). */
  private static Zone zoneOf(
      Pour pour, Design design, KicadBoard kicad, java.util.function.Function<String, Integer> on) {
    for (Zone z : kicad.zones) {
      Integer layer = on.apply(z.layer());
      Integer net = design.netIds.get(z.net());
      if (layer != null
          && layer == pour.layer()
          && net != null
          && net == pour.net()
          && Geo.symDifference(z.outline(), pour.outline()).getArea()
              < 0.01 * pour.outline().getArea()) {
        return z;
      }
    }
    return null;
  }

  /**
   * Takes out of each pour what zones of other nets and a higher priority cover on its layer, and
   * the clearance round them: KiCad fills the zone of higher priority there and keeps the other
   * clear of it, while the DSN gives both outlines whole and no priority. A via put there for the
   * lower one would stand in the other net's zone and join nothing ({@code plan.Fanout}, {@code
   * plan.Dogbone}); a pad there is not joined by its plane. {@code own}: each pour's zone ({@link
   * #zoneOf}; a pour with none is left as it is). Zones of equal priority are left alone (KiCad
   * reports those as an error), and teardrops, which lie on a pad and its trace. Returns how many
   * pours lost area; one with nothing left is dropped (its net stays a plane net).
   */
  private static int overlaid(
      Design design,
      KicadBoard kicad,
      java.util.function.Function<String, Integer> on,
      List<Zone> own) {
    Board board = design.board;
    Rules rules = board.rules;
    int changed = 0;
    List<Pour> pours = new ArrayList<>();
    for (int k = 0; k < board.pours.size(); k++) {
      Pour pour = board.pours.get(k);
      Zone mine = own.get(k);
      List<Geometry> over = new ArrayList<>();
      if (mine != null) {
        for (Zone z : kicad.zones) {
          Integer layer = on.apply(z.layer());
          Integer net = design.netIds.get(z.net());
          if (layer == null
              || layer != pour.layer()
              || z.teardrop()
              || (net != null && net == pour.net())
              || z.priority() <= mine.priority()
              || !z.outline().intersects(pour.outline())) {
            continue;
          }
          double gap =
              Math.max(
                  Math.max(mine.clearance(), z.clearance()),
                  Math.max(rules.clearance(pour.net()), rules.clearance(net != null ? net : -1)));
          over.add(Geo.buffer(z.outline(), gap));
        }
      }
      if (over.isEmpty()) {
        pours.add(pour);
        continue;
      }
      changed++;
      Geometry left = Geo.difference(pour.outline(), Geo.union(over));
      if (!left.isEmpty()) {
        pours.add(pour.within(left));
      }
    }
    if (changed > 0) {
      board.pours = pours;
    }
    return changed;
  }

  // -- custom rules -------------------------------------------------------------------

  /**
   * The custom rules ({@code .kicad_dru}) and the courtyards, as {@link Locals} on the board's
   * rules (none: left null). Returns what was taken, or "".
   */
  static String locals(
      Design design,
      KicadBoard kicad,
      java.util.function.Function<String, Integer> on,
      double least) {
    Board board = design.board;
    Rules rules = board.rules;
    if (kicad.dru == null && kicad.courtyards.isEmpty()) {
      return "";
    }
    Locals l = new Locals();
    l.courtyards.putAll(kicad.courtyards);
    l.netClass.putAll(rules.netClass);
    l.netNames = board.netNames;
    l.floor = least;
    Map<Integer, String> canonical = new LinkedHashMap<>();
    for (var e : kicad.layerNames.entrySet()) {
      Integer i = on.apply(e.getKey());
      if (i != null) {
        canonical.put(i, e.getKey());
      }
    }
    for (int i = 0; i < board.layers.size(); i++) {
      l.layerNames.add(canonical.getOrDefault(i, board.layers.get(i)));
    }
    List<String> used = new ArrayList<>();
    if (kicad.dru != null) {
      List<Dru.Rule> raw;
      try {
        raw = Dru.parse(kicad.dru);
      } catch (RuntimeException e) {
        l.notes.add("the custom rules could not be read: " + e.getMessage());
        raw = List.of();
      }
      for (Dru.Rule r : raw) {
        Dru.Limits clearance = r.constraints().get("clearance");
        Dru.Limits width = r.constraints().get("track_width");
        if (clearance == null && width == null) {
          continue; // nothing the router keeps to
        }
        for (String u : r.unitless()) {
          l.notes.add("rule '" + r.name() + "': " + u + " has no unit, so KiCad ignores it too");
        }
        if (r.severity().equals("ignore")) {
          l.notes.add("rule '" + r.name() + "' is set to be ignored");
          continue;
        }
        Locals.Cond cond;
        try {
          cond = compile(Dru.parseCondition(r.condition()), l, kicad, on);
        } catch (IllegalArgumentException e) {
          l.notes.add("rule '" + r.name() + "' not used: " + e.getMessage());
          continue;
        }
        Set<Integer> layers = null;
        if (r.layers() != null) {
          layers = new TreeSet<>();
          for (String name : r.layers()) {
            for (int i = 0; i < l.layerNames.size(); i++) {
              boolean outer = i == 0 || i == l.layerNames.size() - 1;
              if (name.equals("outer") ? outer : name.equals("inner") ? !outer : Dru.matches(name, l.layerNames.get(i))) {
                layers.add(i);
              }
            }
          }
        }
        double c = clearance == null ? Double.NaN : clearance.min();
        double[] w =
            width == null
                ? new double[] {Double.NaN, Double.NaN, Double.NaN}
                : new double[] {width.min(), width.opt(), width.max()};
        Locals.Rule rule = new Locals.Rule(r.name(), cond, layers, c, w[0], w[1], w[2]);
        if (Double.isNaN(c) && !rule.width()) {
          continue;
        }
        l.rules.add(rule);
        used.add(r.name());
      }
    }
    l.prepare(reach(rules, l));
    rules.locals = l;
    List<String> out = new ArrayList<>();
    if (!used.isEmpty()) {
      out.add(used.size() + " custom rules for clearances and track widths (" + String.join(", ", used) + ")");
    }
    for (String n : l.notes) {
      out.add(n);
    }
    return String.join(", ", out);
  }

  // -- differential pairs ---------------------------------------------------------------

  /** The word that makes a {@code skew} constraint one between the two nets of a pair. */
  static final String WITHIN = "skew within_diff_pairs";

  /**
   * Puts on the board's differential pairs ({@link Pair}) what the project and the custom rules
   * ask of them: the gap and the width of their net class ({@code diff_pair_gap}, {@code
   * diff_pair_width}; of two classes the larger), a rule's {@code diff_pair_gap} (its {@code opt},
   * else its {@code min}) for the whole board or inside the rule areas its condition names, and a
   * rule's {@code skew} limit that holds within pairs. As for the clearances, the last rule that
   * holds counts. A rule holds for a pair if its condition is true of the two traces both ways
   * round; one that depends on a courtyard or a layer cannot be told and is not used. Nothing here
   * changes the routing or the local rules. Returns what was taken, or "".
   */
  static String pairs(Design design, KicadBoard kicad) {
    Board board = design.board;
    if (board.pairs.isEmpty()) {
      return "";
    }
    record Custom(Dru.Rule rule, Dru.Expr cond, List<String> areas) {}
    List<Custom> custom = new ArrayList<>();
    List<String> notes = new ArrayList<>();
    if (kicad.dru != null) {
      List<Dru.Rule> raw;
      try {
        raw = Dru.parse(kicad.dru);
      } catch (RuntimeException e) {
        raw = List.of(); // (said with the local rules)
      }
      for (Dru.Rule r : raw) {
        boolean gap = r.constraints().containsKey("diff_pair_gap");
        boolean skew = r.constraints().containsKey("skew") && r.flags().contains(WITHIN);
        if ((!gap && !skew) || r.severity().equals("ignore")) {
          continue;
        }
        String unused = "rule '" + r.name() + "' not used for the differential pairs: ";
        if (r.layers() != null) {
          notes.add(unused + "it holds on some layers only");
          continue;
        }
        try {
          Dru.Expr cond = Dru.parseCondition(r.condition());
          Set<String> named = new LinkedHashSet<>();
          areasOf(cond, named);
          List<String> areas = new ArrayList<>();
          for (String name : named) {
            if (kicad.areas.stream().anyMatch(a -> a.name().equals(name))) {
              areas.add(name);
            }
          }
          custom.add(new Custom(r, cond, areas));
        } catch (IllegalArgumentException e) {
          notes.add(unused + e.getMessage());
        }
      }
    }
    Set<String> used = new LinkedHashSet<>();
    boolean classes = false;
    List<Pair> out = new ArrayList<>();
    for (Pair pair : board.pairs) {
      String[] names = {
        board.netNames.getOrDefault(pair.p(), ""), board.netNames.getOrDefault(pair.n(), "")
      };
      String[] cls = {
        board.rules.netClass.getOrDefault(pair.p(), "Default"),
        board.rules.netClass.getOrDefault(pair.n(), "Default")
      };
      double gap = larger(pairClass(kicad, cls[0])[0], pairClass(kicad, cls[1])[0]);
      double width = larger(pairClass(kicad, cls[0])[1], pairClass(kicad, cls[1])[1]);
      classes |= !Double.isNaN(gap) || !Double.isNaN(width);
      double skew = pair.skew();
      Map<String, Double> areaGap = new LinkedHashMap<>();
      for (Custom c : custom) {
        boolean everywhere = holds(c.cond(), names, cls, Set.of());
        Dru.Limits limit = c.rule().constraints().get("skew");
        if (everywhere
            && limit != null
            && !Double.isNaN(limit.max())
            && c.rule().flags().contains(WITHIN)) {
          skew = limit.max();
          used.add(c.rule().name());
        }
        limit = c.rule().constraints().get("diff_pair_gap");
        double g =
            limit == null ? Double.NaN : Double.isNaN(limit.opt()) ? limit.min() : limit.opt();
        if (Double.isNaN(g)) {
          continue;
        }
        if (everywhere) {
          gap = g;
          areaGap.clear();
          used.add(c.rule().name());
          continue;
        }
        for (String area : c.areas()) {
          if (holds(c.cond(), names, cls, Set.of(area))) {
            areaGap.remove(area); // (the last rule that holds there, in its place)
            areaGap.put(area, g);
            used.add(c.rule().name());
          }
        }
      }
      out.add(
          new Pair(
              pair.name(),
              pair.p(),
              pair.n(),
              gap,
              width,
              skew,
              Collections.unmodifiableMap(areaGap)));
    }
    board.pairs = out;
    List<String> said = new ArrayList<>();
    if (classes || !used.isEmpty()) {
      List<String> from = new ArrayList<>();
      if (classes) {
        from.add("their net classes");
      }
      if (!used.isEmpty()) {
        from.add(used.size() + " custom rules (" + String.join(", ", used) + ")");
      }
      said.add(
          "what "
              + out.size()
              + " differential pairs ask (gap, width, skew limit) from "
              + String.join(" and ", from));
    }
    said.addAll(notes);
    return String.join(", ", said);
  }

  /** The larger of two values, or the one there is (NaN: neither). */
  private static double larger(double a, double b) {
    return Double.isNaN(a) ? b : Double.isNaN(b) ? a : Math.max(a, b);
  }

  /**
   * The gap and width of a net class's pairs. A net of several classes has them written as one
   * name with commas (in the DSN): the first of them the project sets them for counts.
   */
  private static double[] pairClass(KicadBoard kicad, String cls) {
    double[] got = kicad.pairClasses.get(cls);
    if (got != null) {
      return got;
    }
    for (String part : cls.split(",")) {
      got = kicad.pairClasses.get(part.strip());
      if (got != null) {
        return got;
      }
    }
    return new double[] {Double.NaN, Double.NaN};
  }

  /** The rule areas a condition names, in its order. */
  private static void areasOf(Dru.Expr e, Set<String> into) {
    switch (e) {
      case Dru.Literal lit -> {}
      case Dru.Compare cmp -> {}
      case Dru.Not n -> areasOf(n.inner(), into);
      case Dru.And and -> {
        areasOf(and.left(), into);
        areasOf(and.right(), into);
      }
      case Dru.Or or -> {
        areasOf(or.left(), into);
        areasOf(or.right(), into);
      }
      case Dru.Call call -> {
        String what = Dru.FUNCTIONS.get(call.function().toLowerCase(java.util.Locale.ROOT));
        if (what.equals("area") || what.equals("enclosed")) {
          into.add(call.argument());
        }
      }
    }
  }

  /**
   * Whether a rule's condition is true of the two traces of a pair, either as its A with the other
   * as B, while both run inside the rule areas named {@code in} and no others.
   */
  static boolean holds(Dru.Expr cond, String[] names, String[] classes, Set<String> in) {
    return truth(cond, names, classes, in, 0) == 1 && truth(cond, names, classes, in, 1) == 1;
  }

  /** A condition for the traces of two nets, the one at {@code a} as A: 1, 0, or 2 for unknown. */
  private static int truth(Dru.Expr e, String[] names, String[] classes, Set<String> in, int a) {
    switch (e) {
      case Dru.Literal lit -> {
        return lit.value() ? 1 : 0;
      }
      case Dru.Not n -> {
        int v = truth(n.inner(), names, classes, in, a);
        return v == 2 ? 2 : 1 - v;
      }
      case Dru.And and -> {
        int u = truth(and.left(), names, classes, in, a);
        int v = truth(and.right(), names, classes, in, a);
        return u == 0 || v == 0 ? 0 : u == 1 && v == 1 ? 1 : 2;
      }
      case Dru.Or or -> {
        int u = truth(or.left(), names, classes, in, a);
        int v = truth(or.right(), names, classes, in, a);
        return u == 1 || v == 1 ? 1 : u == 0 && v == 0 ? 0 : 2;
      }
      case Dru.Call call -> {
        int side = call.side() == 'A' ? a : 1 - a;
        String what = Dru.FUNCTIONS.get(call.function().toLowerCase(java.util.Locale.ROOT));
        return switch (what) {
          case "class" -> Dru.hasClass(call.argument(), classes[side]) ? 1 : 0;
          case "area", "enclosed" -> in.contains(call.argument()) ? 1 : 0;
          default -> 2; // a courtyard: where the pair runs is not known
        };
      }
      case Dru.Compare cmp -> {
        int side = cmp.side() == 'A' ? a : 1 - a;
        int v =
            switch (cmp.property().toLowerCase(java.util.Locale.ROOT)) {
              case "type" -> Dru.matches(cmp.value(), "track") ? 1 : 0;
              case "netclass" -> Dru.matches(cmp.value(), classes[side]) ? 1 : 0;
              case "netname" -> Dru.matches(cmp.value(), names[side]) ? 1 : 0;
              default -> 2; // a layer
            };
        return v == 2 ? 2 : cmp.equal() ? v : 1 - v;
      }
    }
  }

  /**
   * How far copper may reach towards an item, beyond which it cannot meet it: the largest clearance
   * any rule asks (a margin's worth more), and a trace of the default width.
   */
  public static double reach(Rules rules, Locals l) {
    double c = rules.widestClearance();
    for (Locals.Rule r : l.rules) {
      if (!Double.isNaN(r.clearance())) {
        c = Math.max(c, r.clearance());
      }
    }
    return c + 0.02 + rules.traceWidth;
  }

  /** The condition as the rules evaluate it, its areas named on the board. */
  static Locals.Cond compile(
      Dru.Expr e, Locals l, KicadBoard kicad, java.util.function.Function<String, Integer> on) {
    switch (e) {
      case Dru.Literal lit -> {
        int v = lit.value() ? 1 : 0;
        return (lx, a, b) -> v;
      }
      case Dru.Not n -> {
        Locals.Cond inner = compile(n.inner(), l, kicad, on);
        return (lx, a, b) -> {
          int v = inner.eval(lx, a, b);
          return v == 2 ? 2 : 1 - v;
        };
      }
      case Dru.And and -> {
        Locals.Cond x = compile(and.left(), l, kicad, on);
        Locals.Cond y = compile(and.right(), l, kicad, on);
        return (lx, a, b) -> {
          int u = x.eval(lx, a, b);
          if (u == 0) {
            return 0;
          }
          int v = y.eval(lx, a, b);
          return v == 0 ? 0 : u == 1 && v == 1 ? 1 : 2;
        };
      }
      case Dru.Or or -> {
        Locals.Cond x = compile(or.left(), l, kicad, on);
        Locals.Cond y = compile(or.right(), l, kicad, on);
        return (lx, a, b) -> {
          int u = x.eval(lx, a, b);
          if (u == 1) {
            return 1;
          }
          int v = y.eval(lx, a, b);
          return v == 1 ? 1 : u == 0 && v == 0 ? 0 : 2;
        };
      }
      case Dru.Call call -> {
        boolean first = call.side() == 'A';
        String what = Dru.FUNCTIONS.get(call.function().toLowerCase(java.util.Locale.ROOT));
        String arg = call.argument();
        if (what.equals("class")) {
          return (lx, a, b) -> {
            Locals.Side s = first ? a : b;
            return s.kind() < 0 ? 0 : Dru.hasClass(arg, lx.classOf(s.net())) ? 1 : 0;
          };
        }
        long mask = 0;
        if (what.equals("area") || what.equals("enclosed")) {
          for (Area area : kicad.areas) {
            if (area.name().equals(arg)) {
              Set<Integer> layers = new TreeSet<>();
              boolean all = false;
              for (String name : area.layers()) {
                if (name.equals("*.Cu") || name.equals("F&B.Cu")) {
                  all = true;
                }
                Integer i = on.apply(name);
                if (i != null) {
                  layers.add(i);
                }
              }
              mask |= 1L << l.area(arg, area.shape(), all ? null : layers);
            }
          }
          if (mask == 0) {
            l.notes.add("no rule area named '" + arg + "'");
          }
        } else {
          Geometry[] yard = kicad.courtyards.get(arg);
          for (int side = 0; side < 2; side++) {
            boolean wanted = what.equals("courtyard") || what.equals(side == 0 ? "front" : "back");
            if (wanted && yard != null && yard[side] != null) {
              mask |= 1L << l.area("courtyard of " + arg + (side == 0 ? " (front)" : " (back)"), yard[side], null);
            }
          }
          if (mask == 0) {
            l.notes.add("no courtyard of '" + arg + "'");
          }
        }
        long m = mask;
        boolean whole = what.equals("enclosed");
        return (lx, a, b) -> {
          Locals.Side s = first ? a : b;
          if (s.kind() < 0) {
            return 0;
          }
          if (((whole ? s.whole() : s.in()) & m) != 0) {
            return 1;
          }
          return (s.maybe() & m) == 0 ? 0 : 2;
        };
      }
      case Dru.Compare cmp -> {
        boolean first = cmp.side() == 'A';
        boolean equal = cmp.equal();
        String value = cmp.value();
        String prop = cmp.property().toLowerCase(java.util.Locale.ROOT);
        int pattern = prop.equals("netname") ? l.name(value) : -1;
        return (lx, a, b) -> {
          Locals.Side s = first ? a : b;
          if (s.kind() < 0) {
            return 0;
          }
          int v;
          switch (prop) {
            case "type" -> {
              String[] names = {"track", "via", "pad"};
              if (s.kind() == Locals.OTHER) {
                v = value.equalsIgnoreCase("track") || value.equalsIgnoreCase("via") || value.equalsIgnoreCase("pad") ? 0 : 2;
              } else {
                v = Dru.matches(value, names[s.kind()]) ? 1 : 0;
              }
            }
            case "netclass" -> v = Dru.matches(value, lx.classOf(s.net())) ? 1 : 0;
            case "netname" -> v = Dru.matches(value, lx.nameOf(s.net())) ? 1 : 0;
            default -> v = s.layer() >= 0 && s.layer() < lx.layerNames.size() && Dru.matches(value, lx.layerNames.get(s.layer())) ? 1 : 0;
          }
          return v == 2 ? 2 : equal ? v : 1 - v;
        };
      }
    }
  }
}
