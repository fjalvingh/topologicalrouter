package to.etc.weaveengine;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.io.Check;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.plan.Options;
import to.etc.weaveengine.topo.CostParams;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.util.Num;

/**
 * User settings, kept in {@code settings.json} (design section 23) (settings.py).
 *
 * <p>Every knob a front end exposes lives here, with its default and a one-line description. The
 * file is plain JSON, so it can be edited by hand; unknown keys are ignored and missing ones take
 * their defaults. The file is the Python's: the same keys (the Python's names, {@link #NAMES}), the
 * same values, written the same way, so one file serves both.
 */
public final class Settings {
  /** What a front end shows of a setting: its label, a one-line description and its group. */
  public record Description(String label, String description, String group) {}

  /** name -> (label, description, group). */
  public static final Map<String, Description> DESCRIPTIONS = new LinkedHashMap<>();

  static {
    d("workers", "Worker processes", "How many processor cores routing may use", "Speed");
    d(
        "portfolio",
        "Variants raced per pass",
        "Each pass is tried several ways at once and the best is kept",
        "Speed");
    d("seed", "Random seed", "Same seed and settings give the same result", "Speed");
    d(
        "fast",
        "Fast, not thorough",
        "Leave out what costs most time for what it gains (fewer variants raced, a plainer "
            + "repair): quicker, and more connections may stay open. Off: the router does all it can",
        "Speed");
    d(
        "drc_rounds",
        "Design-rule repair rounds",
        "Reroute attempts for traces that fail the final check",
        "Routing");
    d(
        "use_vias",
        "Use vias",
        "Let a connection change layer through vias where that is the cheaper way",
        "Routing");
    d(
        "global_selection",
        "Global candidate selection",
        "Phase 1: choose routes for all nets together",
        "Routing");
    d("regret_order", "Commit in regret order", "Phase 2: most-constrained nets first", "Routing");
    d("lookahead", "Look-ahead costs", "Airwire-crossing and barrier costs", "Routing");
    d("demand", "Demand map", "Reserve scarce channels for nets that need them", "Routing");
    d("ripup", "Rip-up and reroute", "Phase 3: negotiate congestion", "Routing");
    d("refine", "Refinement", "Phase 4: shorten each wire once routing is done", "Routing");
    d(
        "candidates",
        "Candidates per connection (K)",
        "Alternatives considered in Phase 1",
        "Routing");
    d(
        "reroute_candidates",
        "Candidates per reroute",
        "Alternatives considered in rip-up",
        "Routing");
    d("max_ripup_rounds", "Rip-up round limit", "Upper bound on Phase 3 rounds", "Routing");
    d(
        "heuristic_weight",
        "Search heuristic weight",
        "1 = exact; above 1 is faster and less exact",
        "Routing");
    d("trace_width", "Trace width (mm)", "Width of the default net class", "Rules");
    d("clearance", "Clearance (mm)", "Copper to copper", "Rules");
    d("via_diameter", "Via diameter (mm)", "Outer diameter of a via", "Rules");
    d("via_drill", "Via drill (mm)", "Hole diameter of a via", "Rules");
    d("edge_clearance", "Copper to board edge (mm)", "A DSN does not carry this rule", "Rules");
    d(
        "margin",
        "Safety margin (mm)",
        "Extra clearance routed with, so nothing sits exactly on a limit",
        "Rules");
    d("ignore_keepouts", "Ignore keepout areas", "Drop the DSN's keepouts", "Rules");
    d("show_outlines", "Component outlines", "Draw the outline of every part", "View");
    d("show_names", "Component names", "Draw every part's reference", "View");
    d(
        "gpu_drawing",
        "Draw with the graphics card",
        "Much faster on large boards. If this machine cannot do it, or it once failed, "
            + "the ordinary drawing is used instead",
        "View");
    d(
        "untangle",
        "Undo long detours",
        "Move the traces that force a connection the long way round, where that leaves less"
            + " copper",
        "Routing");
    d(
        "narrow_to_reach",
        "Narrow traces to reach fine-pitch pins",
        "Where a net's pads cannot be reached at its class's width, route it "
            + "narrower, down to the board's minimum track width (from the KiCad project); "
            + "and neck traces down inside a BGA whose balls are too close for the default width",
        "Routing");
    d(
        "fanout_to_planes",
        "Join pads to planes with vias",
        "A pad of a poured net (GND, say) that its pour does not reach on its "
            + "own layer gets a via beside it down to the pour, placed after the other traces",
        "Routing");
    d(
        "dogbone_bgas",
        "Dog-bone vias under BGAs",
        "Before routing, the balls of a BGA from its third ring in, and those of a poured net in "
            + "any ring, get a via in a gap between the balls beside them, joined by a short "
            + "trace; their connections are routed from those vias",
        "Routing");
    d(
        "slide_vias",
        "Straighten vias",
        "Move each via to where its traces run through it with less of a bend",
        "Routing");
    d(
        "smooth_corners",
        "Round sharp corners",
        "Replace each sharp corner with the largest arc the design rules allow",
        "Routing");
    d("teardrops", "Teardrops", "Add teardrops where traces meet pads and vias", "Teardrops");
    d(
        "teardrops_in_ses",
        "Write teardrops to the SES",
        "As fans of ordinary traces (SES has no filled shapes)",
        "Teardrops");
    d("teardrop_max_length", "Longest teardrop (mm)", "Beyond the pad edge", "Teardrops");
    d("teardrop_max_width", "Widest teardrop (mm)", "Across, at the pad", "Teardrops");
    d(
        "teardrop_breathing",
        "Teardrop breathing room",
        "Clearances kept from foreign copper; cramped teardrops are left out",
        "Teardrops");
  }

  private static void d(String name, String label, String description, String group) {
    DESCRIPTIONS.put(name, new Description(label, description, group));
  }

  /** What the automatic choice of a setting is, and the value to start from when it is off. */
  public record Automatic(String text, double start) {}

  /**
   * Settings stored as a number where 0 means "decide for me": name -> (what the automatic choice
   * is, the value to start from when it is switched off). An editor shows these as a switch plus a
   * number, not as a number with a magic 0.
   */
  public static final Map<String, Automatic> AUTOMATIC = new LinkedHashMap<>();

  static {
    Rules plain = new Rules();
    AUTOMATIC.put("workers", new Automatic("Use every core", 4));
    AUTOMATIC.put("portfolio", new Automatic("One per worker, up to 8", 4));
    AUTOMATIC.put("trace_width", new Automatic("Use the value in the DSN", plain.traceWidth));
    AUTOMATIC.put("clearance", new Automatic("Use the value in the DSN", plain.clearance));
    AUTOMATIC.put("via_diameter", new Automatic("Use the value in the DSN", plain.viaDiameter));
    AUTOMATIC.put("via_drill", new Automatic("Use the value in the DSN", plain.viaDrill));
    AUTOMATIC.put(
        "edge_clearance",
        new Automatic("From the KiCad project beside the DSN, else the clearance", 0.5));
  }

  public int workers = 0;
  public int portfolio = 0;
  public int seed = 0;
  public boolean fast = false;
  public int drcRounds = 8;
  public boolean useVias = true;
  public boolean globalSelection = true;
  public boolean regretOrder = true;
  public boolean lookahead = true;
  public boolean demand = true;
  public boolean ripup = true;
  public boolean refine = true;
  public int candidates = 6;
  public int rerouteCandidates = 2;
  public int maxRipupRounds = 100;
  public double heuristicWeight = 1.0;
  public double traceWidth = 0.0;
  public double clearance = 0.0;
  public double viaDiameter = 0.0;
  public double viaDrill = 0.0;
  public double edgeClearance = 0.0;
  public double margin = 0.001;
  public boolean ignoreKeepouts = false;
  public boolean slideVias = true;
  public boolean untangle = true;
  public boolean narrowToReach = true;
  public boolean fanoutToPlanes = true;
  public boolean dogboneBgas = true;
  public boolean smoothCorners = true;
  public boolean showOutlines = true;
  public boolean showNames = true;
  public boolean gpuDrawing = false;
  public boolean teardrops = true;
  public boolean teardropsInSes = true;
  public double teardropMaxLength = 1.0;
  public double teardropMaxWidth = 2.0;
  public double teardropBreathing = 1.5;

  /** The settings' names in the file, in the order of the Python's dataclass. */
  public static final List<String> NAMES =
      List.of(
          "workers",
          "portfolio",
          "seed",
          "fast",
          "drc_rounds",
          "use_vias",
          "global_selection",
          "regret_order",
          "lookahead",
          "demand",
          "ripup",
          "refine",
          "candidates",
          "reroute_candidates",
          "max_ripup_rounds",
          "heuristic_weight",
          "trace_width",
          "clearance",
          "via_diameter",
          "via_drill",
          "edge_clearance",
          "margin",
          "ignore_keepouts",
          "slide_vias",
          "untangle",
          "narrow_to_reach",
          "fanout_to_planes",
          "dogbone_bgas",
          "smooth_corners",
          "show_outlines",
          "show_names",
          "gpu_drawing",
          "teardrops",
          "teardrops_in_ses",
          "teardrop_max_length",
          "teardrop_max_width",
          "teardrop_breathing");

  public Settings() {}

  /** The Java field of a setting's name ({@code drc_rounds} -> {@code drcRounds}). */
  static Field field(String name) {
    StringBuilder sb = new StringBuilder();
    boolean up = false;
    for (char ch : name.toCharArray()) {
      if (ch == '_') {
        up = true;
      } else {
        sb.append(up ? Character.toUpperCase(ch) : ch);
        up = false;
      }
    }
    try {
      return Settings.class.getField(sb.toString());
    } catch (NoSuchFieldException e) {
      throw new IllegalArgumentException("no setting " + name, e);
    }
  }

  /** A setting by its name in the file. */
  public Object get(String name) {
    try {
      return field(name).get(this);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Sets a setting by its name in the file (an Integer, Double or Boolean as its type is). */
  public void set(String name, Object value) {
    Field f = field(name);
    try {
      if (f.getType() == int.class) {
        f.setInt(this, ((Number) value).intValue());
      } else if (f.getType() == double.class) {
        f.setDouble(this, ((Number) value).doubleValue());
      } else {
        f.setBoolean(this, (Boolean) value);
      }
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The settings as the Python's {@code asdict}: name -> value, in its order. */
  public Map<String, Object> asMap() {
    Map<String, Object> out = new LinkedHashMap<>();
    for (String name : NAMES) {
      out.put(name, get(name));
    }
    return out;
  }

  public Settings copy() {
    Settings s = new Settings();
    for (String name : NAMES) {
      s.set(name, get(name));
    }
    return s;
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof Settings s && asMap().equals(s.asMap());
  }

  @Override
  public int hashCode() {
    return Objects.hash(asMap().values().toArray());
  }

  @Override
  public String toString() {
    return "Settings" + asMap();
  }

  // -- file ---------------------------------------------------------------

  public static Settings load() {
    return load(null);
  }

  /** Settings from the file, or the defaults if it is missing or unreadable. */
  public static Settings load(String path) {
    path = path != null ? path : defaultPath();
    Settings settings = new Settings();
    JsonElement data;
    try {
      String text = Files.readString(Path.of(path), StandardCharsets.UTF_8);
      JsonReader reader = new JsonReader(new StringReader(text));
      reader.setStrictness(Strictness.LENIENT); // (NaN and Infinity, as Python's json reads them)
      data = JsonParser.parseReader(reader);
      if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) {
        return settings; // (extra data: json raises)
      }
    } catch (IOException | RuntimeException e) {
      return settings;
    }
    if (!(data instanceof JsonObject obj)) {
      return settings;
    }
    for (String name : NAMES) {
      if (obj.has(name)) {
        Object value = convert(settings.get(name), obj.get(name));
        if (value != null) {
          settings.set(name, value);
        } // (else a bad value in the file: keep the default)
      }
    }
    return settings;
  }

  /**
   * {@code type(default)(value)}: the value as the setting's type takes it, as Python's {@code
   * int()}, {@code float()} and {@code bool()} do; null where they raise (TypeError, ValueError).
   */
  static Object convert(Object def, JsonElement value) {
    if (def instanceof Boolean) {
      return truth(value);
    }
    if (value == null || value.isJsonNull() || value instanceof JsonArray || value.isJsonObject()) {
      return null;
    }
    JsonPrimitive p = value.getAsJsonPrimitive();
    if (def instanceof Integer) {
      if (p.isBoolean()) {
        return p.getAsBoolean() ? 1 : 0;
      }
      if (p.isNumber()) {
        double v = p.getAsDouble();
        if (Double.isNaN(v) || Double.isInfinite(v)) {
          return null;
        }
        return (int) v; // (truncation, as int() of a float)
      }
      String s = p.getAsString().strip().replace("_", "");
      if (!s.matches("[+-]?[0-9]+")) {
        return null;
      }
      try {
        return Integer.parseInt(s.startsWith("+") ? s.substring(1) : s);
      } catch (NumberFormatException e) {
        return null;
      }
    }
    // a float
    if (p.isBoolean()) {
      return p.getAsBoolean() ? 1.0 : 0.0;
    }
    if (p.isNumber()) {
      return p.getAsDouble();
    }
    String s = p.getAsString();
    if (!Num.isNumber(s)) {
      return null;
    }
    return Num.parse(s);
  }

  /** Python's truth of a JSON value. */
  private static boolean truth(JsonElement v) {
    if (v == null || v.isJsonNull()) {
      return false;
    }
    if (v instanceof JsonArray a) {
      return !a.isEmpty();
    }
    if (v.isJsonObject()) {
      return !v.getAsJsonObject().isEmpty();
    }
    JsonPrimitive p = v.getAsJsonPrimitive();
    if (p.isBoolean()) {
      return p.getAsBoolean();
    }
    if (p.isNumber()) {
      return p.getAsDouble() != 0.0;
    }
    return !p.getAsString().isEmpty();
  }

  public String save() throws IOException {
    return save(null);
  }

  /** Writes the file: every setting, one per line, indented by two. */
  public String save(String path) throws IOException {
    path = path != null ? path : defaultPath();
    Path p = Path.of(path).toAbsolutePath();
    if (p.getParent() != null) {
      Files.createDirectories(p.getParent());
    }
    String json = new GsonBuilder().setPrettyPrinting().create().toJson(asMap());
    Files.writeString(p, json + "\n", StandardCharsets.UTF_8);
    return path;
  }

  // -- what the router takes ----------------------------------------------

  public Options options() {
    Options o = new Options();
    o.globalSelection = globalSelection;
    o.regretOrder = regretOrder;
    o.lookahead = lookahead;
    o.demand = demand;
    o.ripup = ripup;
    o.refine = refine;
    o.vias = useVias;
    o.slide = slideVias;
    o.smooth = smoothCorners;
    o.untangle = untangle;
    o.narrow = narrowToReach;
    o.fanout = fanoutToPlanes;
    o.dogbone = dogboneBgas;
    o.teardrops = teardrops;
    o.teardropMaxLength = teardropMaxLength;
    o.teardropMaxWidth = teardropMaxWidth;
    o.teardropBreathing = teardropBreathing;
    o.portfolio = portfolio;
    o.fast = fast;
    return o;
  }

  /** The cost parameters these settings set, by the Python's names. */
  public Map<String, Number> costOverrides() {
    Map<String, Number> out = new LinkedHashMap<>();
    out.put("K", candidates);
    out.put("K_reroute", rerouteCandidates);
    out.put("max_rounds", maxRipupRounds);
    out.put("h_weight", heuristicWeight);
    return out;
  }

  /** What {@link #applyRules} gives: the clearances to check against, and notes for the user. */
  public record Applied(double clearance, double edge, List<String> notes) {}

  public Applied applyRules(Design design) {
    return applyRules(design, null);
  }

  /**
   * Applies the rule overrides to {@code design.board} (in place) and adds the routing margin.
   * Returns the clearance and edge clearance to <i>check</i> against (without the margin), and
   * notes for the user.
   */
  public Applied applyRules(Design design, String dsnPath) {
    Board board = design.board;
    Rules rules = board.rules;
    List<String> notes = new ArrayList<>();
    Map<String, Detected> found = detectedRules(design, dsnPath);
    if (ignoreKeepouts) {
      List<Obstacle> kept = new ArrayList<>();
      for (Obstacle o : board.obstacles) {
        if (o.netId >= 0) {
          kept.add(o);
        }
      }
      notes.add(
          "ignoring "
              + (board.obstacles.size() - kept.size() + board.viaKeepouts.size())
              + " keepout areas");
      board.obstacles = kept;
      board.viaKeepouts = new ArrayList<>();
    }
    if (traceWidth > 0) {
      rules.traceWidth = traceWidth;
    }
    if (clearance > 0) {
      rules.setClearance(clearance); // one for every net
    }
    if (viaDiameter > 0) {
      rules.viaDiameter = viaDiameter;
    }
    if (viaDrill > 0) {
      rules.viaDrill = viaDrill;
    }
    // Rules the board does not give and the settings do not set either: say what is used instead.
    for (String text : undetected(found, this)) {
      notes.add("WARNING: " + text);
    }
    if (!design.droppedWiring.isEmpty()) {
      notes.add(design.droppedWiring);
    }
    if (!design.kicad.isEmpty()) {
      notes.add(design.kicad);
    }
    if (edgeClearance > 0) {
      rules.edgeClearance = edgeClearance;
    } else if (found.get("edge_clearance").value() != null) {
      rules.edgeClearance = Math.max(found.get("edge_clearance").value(), rules.widestClearance());
      notes.add(
          "edge clearance "
              + Num.g(rules.edgeClearance)
              + " mm, "
              + found.get("edge_clearance").text());
    }
    if (!board.planeNets.isEmpty()) {
      Map<Integer, String> names = design.netNames();
      List<String> planes = new ArrayList<>();
      for (int n : board.planeNets) {
        planes.add(names.get(n));
      }
      planes.sort(null);
      notes.add(
          board.planeNets.size()
              + " nets have a copper plane and are not routed: "
              + String.join(", ", planes));
    }
    double wantClearance = rules.clearance;
    double wantEdge = rules.edgeClearanceOrDefault();
    rules.addMargin(margin);
    rules.edgeClearance = wantEdge + margin;
    return new Applied(wantClearance, wantEdge, notes);
  }

  /** The rules settings can override. */
  public static final List<String> RULES =
      List.of("trace_width", "clearance", "via_diameter", "via_drill", "edge_clearance");

  /** The KiCad project file of the same name beside the DSN, if there is one (else null). */
  public static String kicadProject(String dsnPath) {
    if (dsnPath == null || dsnPath.isEmpty()) {
      return null;
    }
    String project = rsplitDot(dsnPath) + ".kicad_pro";
    return Files.exists(Path.of(project)) ? project : null;
  }

  /** {@code path.rsplit(".", 1)[0]}. */
  static String rsplitDot(String path) {
    int dot = path.lastIndexOf('.');
    return dot < 0 ? path : path.substring(0, dot);
  }

  private static String basename(String path) {
    Path name = Path.of(path).getFileName();
    return name == null ? "" : name.toString();
  }

  /** A rule as the board gives it: its value in mm and where it came from, or null and why not. */
  public record Detected(Double value, String text) {}

  /**
   * What the board itself says for each rule in {@link #RULES}, before any setting overrides it:
   * name -> (value in mm, where it came from), or (null, what is used instead) when the board does
   * not give it. Read {@code design} as {@code readDsn} returned it. The edge clearance is in no
   * DSN; it comes from the KiCad project beside the file, else the clearance stands in for it.
   */
  public static Map<String, Detected> detectedRules(Design design, String dsnPath) {
    Rules rules = design.board.rules;
    Map<String, Detected> out = new LinkedHashMap<>();
    for (String name : RULES.subList(0, RULES.size() - 1)) {
      double value =
          switch (name) {
            case "trace_width" -> rules.traceWidth;
            case "clearance" -> rules.clearance;
            case "via_diameter" -> rules.viaDiameter;
            default -> rules.viaDrill;
          };
      out.put(
          name,
          design.defaulted.containsKey(name)
              ? new Detected(null, "the built-in " + Num.g(value) + " mm is used")
              : new Detected(value, "from the DSN"));
    }
    String project = kicadProject(dsnPath);
    double edge = 0.0;
    if (project != null) {
      try {
        Double e = Check.kicadProjectRules(project).get("edge_clearance");
        edge = e == null ? 0.0 : e;
      } catch (IOException | RuntimeException e) {
        edge = 0.0;
      }
    }
    if (edge > 0) {
      out.put("edge_clearance", new Detected(edge, "from " + basename(project)));
    } else {
      String stem = basename(rsplitDot(dsnPath != null ? dsnPath : "board.dsn"));
      String where =
          project != null
              ? basename(project) + " sets none"
              : "there is no " + stem + ".kicad_pro beside the DSN";
      out.put(
          "edge_clearance",
          new Detected(
              null,
              "a DSN does not carry it and "
                  + where
                  + "; the clearance is used ("
                  + Num.g(rules.widestClearance())
                  + " mm unless set)"));
    }
    return out;
  }

  public static List<String> undetected(Map<String, Detected> found) {
    return undetected(found, null);
  }

  /**
   * One line per rule the board does not give and {@code settings} (if given) do not set either.
   */
  public static List<String> undetected(Map<String, Detected> found, Settings settings) {
    Map<String, String> labels =
        Map.of(
            "trace_width", "trace width",
            "clearance", "clearance",
            "via_diameter", "via diameter",
            "via_drill", "via drill",
            "edge_clearance", "copper to board edge clearance");
    List<String> out = new ArrayList<>();
    for (var e : found.entrySet()) {
      if (e.getValue().value() == null
          && (settings == null || ((Number) settings.get(e.getKey())).doubleValue() <= 0)) {
        out.add(labels.get(e.getKey()) + " not detected: " + e.getValue().text());
      }
    }
    return out;
  }

  /**
   * {@code settings.json} beside the program: in the project folder when run from its build (the
   * Python: next to {@code main.py} when run from source), else in the folder of the installed
   * application (the folder holding {@code lib/} with the jar, or holding the jar), so the app and
   * its settings travel together. If that folder cannot be written to, the user's configuration
   * folder is used.
   */
  public static String defaultPath() {
    Path here = programFolder();
    if (here == null) {
      here = Path.of("").toAbsolutePath();
    }
    Path beside = here.resolve("settings.json");
    if (Files.exists(beside) || Files.isWritable(here)) {
      return beside.toString();
    }
    String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
    String home = System.getProperty("user.home");
    String base;
    if (os.contains("mac")) {
      base = Path.of(home, "Library", "Application Support").toString();
    } else if (System.getenv("APPDATA") != null && !System.getenv("APPDATA").isEmpty()) {
      base = System.getenv("APPDATA");
    } else if (System.getenv("XDG_CONFIG_HOME") != null
        && !System.getenv("XDG_CONFIG_HOME").isEmpty()) {
      base = System.getenv("XDG_CONFIG_HOME");
    } else {
      base = Path.of(home, ".config").toString();
    }
    return Path.of(base, "WeaveEngine", "settings.json").toString();
  }

  /**
   * The folder the program lives in: the project's (with {@code settings.gradle}) when it runs from
   * its build's classes, else the installed application's.
   */
  static Path programFolder() {
    Path code;
    try {
      code =
          Path.of(Settings.class.getProtectionDomain().getCodeSource().getLocation().toURI())
              .toAbsolutePath();
    } catch (URISyntaxException | RuntimeException e) {
      return null;
    }
    if (Files.isDirectory(code)) { // classes of a build: the project folder above it
      for (Path p = code; p != null; p = p.getParent()) {
        if (Files.exists(p.resolve("settings.gradle"))
            || Files.exists(p.resolve("settings.gradle.kts"))) {
          return p;
        }
      }
      return null;
    }
    Path folder = code.getParent(); // a jar: beside it, or beside the lib/ it is in
    if (folder != null
        && folder.getFileName() != null
        && folder.getFileName().toString().equals("lib")
        && folder.getParent() != null) {
      folder = folder.getParent();
    }
    return folder;
  }

  public static CostParams costParams(Settings settings, PlanarMap pmap) {
    return CostParams.forMap(pmap, settings.costOverrides());
  }
}
