package to.etc.rr.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.Accel;
import to.etc.rr.ProgressEstimate;
import to.etc.rr.Router;
import to.etc.rr.RoutingResult;
import to.etc.rr.Version;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.io.Check;
import to.etc.rr.io.Kicad;
import to.etc.rr.io.Design;
import to.etc.rr.io.Dsn;
import to.etc.rr.io.Ses;
import to.etc.rr.plan.Connection;
import to.etc.rr.plan.Diagnosis;
import to.etc.rr.plan.Options;
import to.etc.rr.plan.Pairs;
import to.etc.rr.util.Num;
import to.etc.rr.viz.Svg;

/** Command line: read a Specctra DSN, route it, write a SES (and optionally an SVG). */
public final class Cli {
  private Cli() {}

  public static final Map<String, String> WHY_BURIED = new LinkedHashMap<>();

  static {
    WHY_BURIED.put("outside", "lie outside the board edge (a part not yet placed on the board?)");
    WHY_BURIED.put("edge", "sit closer to the board edge than the edge clearance allows");
    WHY_BURIED.put("keepout", "are inside a keepout");
    WHY_BURIED.put(
        "crowded",
        "sit closer to other copper than the clearance and the narrowest trace allow (a fine-pitch"
            + " part: a custom rule in the board's .kicad_dru for an area round it can allow less)");
  }

  /**
   * Why no trace reaches {@code pad}: a key of {@link #WHY_BURIED}. Only the part of the pad
   * outside the keepouts of its layers counts for the edge: a trace ends where the copper is free
   * ({@code geom.Exits.anchors}). (The gold fingers of a card's edge connector reach the edge, in a
   * keepout; the 8 outer fingers of km11g-big were said to be too near the edge when it was the
   * keepout that kept every trace off them.)
   */
  public static String whyBuried(Board board, Pad pad) {
    if (!board.outline.contains(pad.shape)) {
      return "outside";
    }
    Rules rules = board.rules;
    double edge = rules.edgeClearanceOrDefault();
    List<Integer> layers = new ArrayList<>();
    if (pad.layers == null) {
      for (int i = 0; i < board.layers.size(); i++) {
        layers.add(i);
      }
    } else {
      layers.addAll(new java.util.TreeSet<>(pad.layers));
    }
    List<Obstacle> keepouts = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      if (o.netId < 0 && !o.copper && o.shape.intersects(pad.shape)) {
        boolean on = false;
        for (int layer : layers) {
          on |= o.on(layer);
        }
        if (on) {
          keepouts.add(o);
        }
      }
    }
    Geometry free = pad.shape;
    if (!keepouts.isEmpty()) {
      List<Geometry> perLayer = new ArrayList<>();
      for (int layer : layers) {
        List<Geometry> here = new ArrayList<>();
        for (Obstacle o : keepouts) {
          if (o.on(layer)) {
            here.add(o.shape);
          }
        }
        perLayer.add(here.isEmpty() ? pad.shape : Geo.difference(pad.shape, Geo.union(here)));
      }
      free = Geo.union(perLayer);
    }
    if (free.isEmpty()) {
      return "keepout";
    }
    if (free.distance(board.outline.getBoundary()) < edge + rules.baseWidth() / 2.0) {
      return "edge";
    }
    if (!keepouts.isEmpty()) {
      return "keepout";
    }
    return "crowded";
  }

  private static Map<Integer, Pad> pads(Board board) {
    Map<Integer, Pad> out = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      out.put(p.padId, p);
    }
    return out;
  }

  private static String listed(List<String> names) {
    return String.join(", ", names.subList(0, Math.min(12, names.size())))
        + (names.size() > 12 ? " and " + (names.size() - 12) + " more" : "");
  }

  /** What to tell the user about pads no trace can reach, by why. */
  public static String unreachableNote(List<Integer> buried, Board board) {
    Map<Integer, Pad> pads = pads(board);
    Map<String, List<String>> groups = new LinkedHashMap<>();
    for (int p : buried) {
      groups
          .computeIfAbsent(whyBuried(board, pads.get(p)), k -> new ArrayList<>())
          .add(pads.get(p).name);
    }
    List<String> parts = new ArrayList<>();
    for (String why : WHY_BURIED.keySet()) {
      List<String> names = new ArrayList<>(groups.getOrDefault(why, List.of()));
      names.sort(null);
      if (!names.isEmpty()) {
        parts.add(names.size() + " " + WHY_BURIED.get(why) + ": " + listed(names));
      }
    }
    return buried.size()
        + " pads cannot be reached by any trace under these rules, and their connections are left"
        + " open. "
        + String.join("; ", parts)
        + ".";
  }

  /** What to tell the user about nets routed narrower than their class to reach their pads. */
  public static String narrowedNote(Map<Integer, Double> narrowed, Map<Integer, String> names) {
    List<String> shown = new ArrayList<>();
    for (var e : narrowed.entrySet()) {
      shown.add(
          names.getOrDefault(e.getKey(), String.valueOf(e.getKey()))
              + " "
              + Num.g(e.getValue())
              + " mm");
    }
    shown.sort(null);
    return shown.size()
        + " nets routed narrower than their class, to reach fine-pitch pads: "
        + listed(shown);
  }

  /**
   * What to tell the user about pads of a plane net that the plane does not reach and no via could
   * be placed for.
   */
  public static String planeLeftNote(List<Integer> left, Board board) {
    Map<Integer, Pad> pads = pads(board);
    List<String> names = new ArrayList<>();
    for (int p : left) {
      names.add(pads.get(p).name);
    }
    names.sort(null);
    return names.size()
        + " pads of a plane net are not reached by its plane and have no room beside them for a"
        + " via: "
        + listed(names)
        + " (join them in KiCad)";
  }

  // ---- arguments ----

  /** The parsed arguments. */
  public static final class Args {
    public String dsn;
    public String output;
    public List<String> layers;
    public String svg;
    public boolean noVias;
    public boolean noTeardrops;
    public boolean oneVia;
    public boolean noFanout;
    public boolean fanoutLast;
    public boolean noDogbone;
    public boolean noEscape;
    public boolean noBreakout;
    public boolean fast;
    public boolean breakoutBack;
    public boolean poursAsPlanes;
    public boolean noEnds;
    public boolean noBranches;
    public boolean routePowerLayers;
    public Integer dogboneDepth;
    public boolean noNarrowing;
    public boolean narrowNets;
    public boolean noSesTeardrops;
    public Double edgeClearance;
    public String kicadPro;
    public Double traceWidth;
    public Double clearance;
    public double[] via;

    /** {width, gap} of every differential pair, in place of what the input says; null: the input's. */
    public double[] pair;
    public boolean ignoreKeepouts;
    public double margin = 0.001;
    public Integer workers;
    public int portfolio = 0;
    public int heat = Router.HEAT;
    public boolean quiet;
    public int seed = 0;
  }

  /** Thrown for arguments that cannot be parsed: the message, and exit status 2. */
  public static final class Usage extends IllegalArgumentException {
    public final int status;

    Usage(String message, int status) {
      super(message);
      this.status = status;
    }
  }

  static final String PROG = "rr";

  static final String USAGE =
      "usage: rr [-h] [--version] [-o OUTPUT] [--layers LAYER [LAYER ...]] [--svg SVG]\n"
          + "          [--no-vias] [--no-teardrops] [--one-via] [--no-fanout] [--fanout-last]\n"
          + "          [--no-dogbone] [--no-escape] [--no-breakout]\n"
          + "          [--breakout-back] [--no-ends] [--no-branches] [--pours-as-planes]\n"
          + "          [--dogbone-depth N] [--route-power-layers] [--no-narrowing]\n"
          + "          [--no-ses-teardrops] [--edge-clearance MM] [--kicad-pro FILE]\n"
          + "          [--trace-width MM] [--clearance MM] [--via DIAMETER DRILL]\n"
          + "          [--pair WIDTH GAP]\n"
          + "          [--ignore-keepouts] [--margin MM] [--workers N] [--portfolio N]\n"
          + "          [--heat N] [--fast] [--quiet] [--seed SEED]\n"
          + "          dsn\n";

  static final String HELP =
      USAGE
          + "\nRubberRouter: a topological PCB autorouter.\n\n"
          + "positional arguments:\n"
          + "  dsn                   input Specctra DSN file\n\n"
          + "options:\n"
          + "  -h, --help            show this help message and exit\n"
          + "  --version             show program's version number and exit\n"
          + "  -o, --output OUTPUT   output SES file (default: input name with .ses)\n"
          + "  --layers LAYER [LAYER ...]\n"
          + "                        layers to use (default: all in the DSN)\n"
          + "  --svg SVG             also write an SVG picture of the result\n"
          + "  --no-vias             never use vias: every connection stays on one layer\n"
          + "  --no-teardrops        no teardrops at all\n"
          + "  --one-via             one via where a trace wider than its via changes layer (by\n"
          + "                        default it gets one more for each via's width, where they fit)\n"
          + "  --no-fanout           no vias joining pads to their net's plane: those pads are\n"
          + "                        left for the pour, or for you, to reach\n"
          + "  --fanout-last         place those vias only when the board is routed, where the\n"
          + "                        traces left room (default: before routing, and after it\n"
          + "                        for the pads that had no place then)\n"
          + "  --no-dogbone          no vias put in the gaps of a BGA's balls before routing\n"
          + "                        (the router then looks for room for its own vias)\n"
          + "  --no-breakout         no ways out laid before routing at a BGA (default: a stub\n"
          + "                        from each ball of the outer rows to past the outer row,\n"
          + "                        between the balls outside it; routing starts there). They\n"
          + "                        leave what stays open easy to finish by hand; where the\n"
          + "                        router gets the balls out by itself, fewer may stay open\n"
          + "                        without them\n"
          + "  --breakout-back       also a way out on the far layer from the via of a dog-bone\n"
          + "  --pours-as-planes     take every zone for a plane that joins what it reaches (default:\n"
          + "                        on a layer that carries traces only an island of its net's\n"
          + "                        own pads is; a flood round other nets' pads joins nothing)\n"
          + "                        (off by default: it routed worse on the board it was tried on)\n"
          + "  --no-ends             a trace wider than a pad it ends on keeps its width up to the\n"
          + "                        pad (default: near the pad it is no wider than the pad)\n"
          + "  --no-branches         a pad of a plane net that no via can join to its plane is\n"
          + "                        left (default: a trace joins it to a via in the plane)\n"
          + "  --no-escape           a BGA ball whose connection stays open gets no trace out of\n"
          + "                        the array (default: one to a via outside it, to start\n"
          + "                        routing by hand from)\n"
          + "  --dogbone-depth N     the ring of a BGA from which its balls get a dog-bone via\n"
          + "                        (default 3: the outer two rings leave on their own layer;\n"
          + "                        balls of a net with a plane get one in any ring)\n"
          + "  --route-power-layers  route traces on the layers the DSN declares as power planes\n"
          + "                        too (default: vias pass through them, no trace lies there)\n"
          + "  --no-narrowing        every trace at its class's width: no neck inside a BGA for\n"
          + "                        the nets that end there, no narrower end on a small pad\n"
          + "                        (custom rules still set their widths)\n"
          + "  --narrow-nets         a net whose width cannot reach one of its pads is routed\n"
          + "                        narrower all along (default: a trace is narrowed only\n"
          + "                        where it ends, and such a pad is left open)\n"
          + "  --no-ses-teardrops    keep teardrops out of the SES (they are written as short\n"
          + "                        widening traces; leave them out to use the CAD tool's own\n"
          + "                        teardrops instead)\n"
          + "  --edge-clearance MM   copper to board edge clearance (a DSN does not carry it;\n"
          + "                        default: the trace clearance)\n"
          + "  --kicad-pro FILE      KiCad project file to take the edge clearance from\n"
          + "                        (default: one next to the DSN, if any)\n"
          + "  --trace-width MM      override the default class trace width from the DSN\n"
          + "  --clearance MM        override the clearance from the DSN\n"
          + "  --via DIAMETER DRILL  override the via size from the DSN (mm)\n"
          + "  --pair WIDTH GAP      the trace width and the gap of every differential pair (mm), in\n"
          + "                        place of the net class's\n"
          + "  --ignore-keepouts     drop the keepout areas of the DSN\n"
          + "  --margin MM           extra clearance to route with, so nothing sits exactly on a\n"
          + "                        limit (default 0.001)\n"
          + "  --workers N           threads to use (default: all cores; 1 = no parallelism).\n"
          + "                        The routing is the same with any number\n"
          + "  --portfolio N         routing variants raced per pass, best kept (default 8;\n"
          + "                        1 = off). The workers decide how many run at once\n"
          + "  --heat N              variants raced at once (default 4, never more than the\n"
          + "                        workers); each holds a routing of the whole board, so\n"
          + "                        more at once take more memory\n"
          + "  --fast                quicker and less thorough: what costs most time for what it\n"
          + "                        gains is left out (at most 2 variants raced unless\n"
          + "                        --portfolio says otherwise, a plainer repair), and more\n"
          + "                        connections may stay open (default: all the router can do)\n"
          + "  --quiet               no progress bar\n"
          + "  --seed SEED\n";

  private static final List<String> LONG =
      List.of(
          "--help",
          "--version",
          "--output",
          "--layers",
          "--svg",
          "--no-vias",
          "--no-teardrops",
          "--one-via",
          "--no-fanout",
          "--fanout-last",
          "--no-dogbone",
          "--no-escape",
          "--no-breakout",
          "--fast",
          "--breakout-back",
          "--pours-as-planes",
          "--no-ends",
          "--no-branches",
          "--route-power-layers",
          "--dogbone-depth",
          "--no-narrowing",
          "--narrow-nets",
          "--no-ses-teardrops",
          "--edge-clearance",
          "--kicad-pro",
          "--trace-width",
          "--clearance",
          "--via",
          "--pair",
          "--ignore-keepouts",
          "--margin",
          "--workers",
          "--portfolio",
          "--heat",
          "--quiet",
          "--seed");

  private static Usage error(String message) {
    return new Usage(USAGE + PROG + ": error: " + message + "\n", 2);
  }

  private static double floatArg(String option, String value) {
    if (!Num.isNumber(value)) {
      throw error("argument " + option + ": invalid float value: '" + value + "'");
    }
    return Num.parse(value);
  }

  private static int intArg(String option, String value) {
    try {
      return Integer.parseInt(value.strip().replace("_", ""));
    } catch (NumberFormatException e) {
      throw error("argument " + option + ": invalid int value: '" + value + "'");
    }
  }

  /**
   * Parses the arguments: options anywhere, long ones by any unique prefix, {@code --opt=value}
   * too. Throws {@link Usage} (an IllegalArgumentException) saying what it cannot take.
   */
  public static Args parse(List<String> argv) {
    Args a = new Args();
    List<String> positional = new ArrayList<>();
    for (int i = 0; i < argv.size(); i++) {
      String arg = argv.get(i);
      String inline = null;
      if (arg.equals("--")) {
        positional.addAll(argv.subList(i + 1, argv.size()));
        break;
      }
      if (!arg.startsWith("-") || arg.equals("-") || isNumber(arg)) {
        positional.add(arg);
        continue;
      }
      String name;
      if (arg.startsWith("--")) {
        int eq = arg.indexOf('=');
        if (eq >= 0) {
          inline = arg.substring(eq + 1);
          arg = arg.substring(0, eq);
        }
        List<String> hits = new ArrayList<>();
        for (String l : LONG) {
          if (l.equals(arg)) {
            hits = List.of(l);
            break;
          }
          if (l.startsWith(arg)) {
            hits.add(l);
          }
        }
        if (hits.isEmpty()) {
          throw error("unrecognized arguments: " + argv.get(i));
        }
        if (hits.size() > 1) {
          throw error("ambiguous option: " + arg + " could match " + String.join(", ", hits));
        }
        name = hits.get(0);
      } else if (arg.startsWith("-o")) {
        name = "--output";
        if (arg.length() > 2) {
          inline = arg.substring(2);
        }
      } else if (arg.equals("-h")) {
        name = "--help";
      } else {
        throw error("unrecognized arguments: " + arg);
      }
      final String opt = name;
      int[] index = {i};
      String given = inline;
      java.util.function.Supplier<String> one =
          () -> {
            if (given != null) {
              return given;
            }
            if (index[0] + 1 >= argv.size() || looksLikeOption(argv.get(index[0] + 1))) {
              throw error("argument " + display(opt) + ": expected one argument");
            }
            index[0]++;
            return argv.get(index[0]);
          };
      switch (name) {
        case "--help" -> throw new Usage(HELP, 0);
        case "--version" -> throw new Usage("RubberRouter " + Version.VERSION + "\n", 0);
        case "--output" -> a.output = one.get();
        case "--svg" -> a.svg = one.get();
        case "--kicad-pro" -> a.kicadPro = one.get();
        case "--layers" -> {
          List<String> layers = new ArrayList<>();
          if (given != null) {
            layers.add(given);
          }
          while (index[0] + 1 < argv.size() && !looksLikeOption(argv.get(index[0] + 1))) {
            index[0]++;
            layers.add(argv.get(index[0]));
          }
          if (layers.isEmpty()) {
            throw error("argument --layers: expected at least one argument");
          }
          a.layers = layers;
        }
        case "--via" -> {
          if (given != null
              || index[0] + 2 >= argv.size()
              || looksLikeOption(argv.get(index[0] + 1))
              || looksLikeOption(argv.get(index[0] + 2))) {
            throw error("argument --via: expected 2 arguments");
          }
          a.via =
              new double[] {
                floatArg("--via", argv.get(index[0] + 1)), floatArg("--via", argv.get(index[0] + 2))
              };
          index[0] += 2;
        }
        case "--pair" -> {
          if (given != null
              || index[0] + 2 >= argv.size()
              || looksLikeOption(argv.get(index[0] + 1))
              || looksLikeOption(argv.get(index[0] + 2))) {
            throw error("argument --pair: expected 2 arguments");
          }
          a.pair =
              new double[] {
                floatArg("--pair", argv.get(index[0] + 1)), floatArg("--pair", argv.get(index[0] + 2))
              };
          index[0] += 2;
        }
        case "--no-vias" -> a.noVias = true;
        case "--no-teardrops" -> a.noTeardrops = true;
        case "--one-via" -> a.oneVia = true;
        case "--no-fanout" -> a.noFanout = true;
        case "--fanout-last" -> a.fanoutLast = true;
        case "--no-dogbone" -> a.noDogbone = true;
        case "--no-escape" -> a.noEscape = true;
        case "--no-breakout" -> a.noBreakout = true;
        case "--fast" -> a.fast = true;
        case "--breakout-back" -> a.breakoutBack = true;
        case "--pours-as-planes" -> a.poursAsPlanes = true;
        case "--no-ends" -> a.noEnds = true;
        case "--no-branches" -> a.noBranches = true;
        case "--route-power-layers" -> a.routePowerLayers = true;
        case "--dogbone-depth" -> a.dogboneDepth = intArg(name, one.get());
        case "--no-narrowing" -> a.noNarrowing = true;
        case "--narrow-nets" -> a.narrowNets = true;
        case "--no-ses-teardrops" -> a.noSesTeardrops = true;
        case "--ignore-keepouts" -> a.ignoreKeepouts = true;
        case "--quiet" -> a.quiet = true;
        case "--edge-clearance" -> a.edgeClearance = floatArg(name, one.get());
        case "--trace-width" -> a.traceWidth = floatArg(name, one.get());
        case "--clearance" -> a.clearance = floatArg(name, one.get());
        case "--margin" -> a.margin = floatArg(name, one.get());
        case "--workers" -> a.workers = intArg(name, one.get());
        case "--portfolio" -> a.portfolio = intArg(name, one.get());
        case "--heat" -> a.heat = intArg(name, one.get());
        case "--seed" -> a.seed = intArg(name, one.get());
        default -> throw error("unrecognized arguments: " + arg);
      }
      if (given != null
          && !(name.equals("--output")
              || name.equals("--svg")
              || name.equals("--kicad-pro")
              || name.equals("--layers")
              || name.equals("--dogbone-depth")
              || name.equals("--edge-clearance")
              || name.equals("--trace-width")
              || name.equals("--clearance")
              || name.equals("--margin")
              || name.equals("--workers")
              || name.equals("--portfolio")
              || name.equals("--heat")
              || name.equals("--seed"))) {
        throw error("argument " + display(name) + ": ignored explicit argument '" + given + "'");
      }
      i = index[0];
    }
    if (positional.isEmpty()) {
      throw error("the following arguments are required: dsn");
    }
    if (positional.size() > 1) {
      throw error(
          "unrecognized arguments: " + String.join(" ", positional.subList(1, positional.size())));
    }
    a.dsn = positional.get(0);
    return a;
  }

  private static String display(String name) {
    return name.equals("--output") ? "-o/--output" : name;
  }

  private static boolean isNumber(String s) {
    return Num.isNumber(s) && !s.startsWith("--");
  }

  private static boolean looksLikeOption(String s) {
    return s.startsWith("-") && !s.equals("-") && !isNumber(s);
  }

  // ---- the command ----

  /** {@code v} with {@code digits} decimals; "nan", "inf" or "-inf" where it is no number. */
  static String fixed(double v, int digits) {
    if (Double.isNaN(v)) {
      return "nan";
    }
    if (Double.isInfinite(v)) {
      return v > 0 ? "inf" : "-inf";
    }
    return Num.fixed(v, digits);
  }

  public static int main(String[] argv) {
    return main(List.of(argv), System.out, System.err);
  }

  public static int main(List<String> argv) {
    return main(argv, System.out, System.err);
  }

  /** Runs the command; returns its exit status. */
  public static int main(List<String> argv, PrintStream out, PrintStream err) {
    Args args;
    try {
      args = parse(argv);
    } catch (Usage u) {
      (u.status == 0 ? out : err).print(u.getMessage());
      return u.status;
    }
    try {
      return run(args, out, err);
    } catch (Usage u) { // (an argument found wrong only when its file was looked for)
      err.print(u.getMessage());
      return u.status;
    } catch (IOException | IllegalArgumentException e) {
      err.println(PROG + ": error: " + e.getMessage());
      return 1;
    }
  }

  /** The board read and its rules set as the arguments say, ready to be routed. */
  public record Prepared(Design design, double wantClearance, double wantEdge, Options options) {}

  /**
   * Reads the DSN and sets its rules as the arguments say, saying what it does on {@code out}: the
   * part of {@code main} before the routing.
   */
  public static Prepared prepare(Args args, PrintStream out) throws IOException {
    Design design = Dsn.readDsn(args.dsn, args.layers);
    Rules rules = design.board.rules;
    if (args.ignoreKeepouts) {
      List<Obstacle> kept = new ArrayList<>();
      for (Obstacle o : design.board.obstacles) {
        if (o.netId >= 0) {
          kept.add(o);
        }
      }
      out.println(
          "ignoring "
              + (design.board.obstacles.size() - kept.size() + design.board.viaKeepouts.size())
              + " keepout areas");
      design.board.obstacles = kept;
      design.board.viaKeepouts = new ArrayList<>();
      design.board.planeTraceKeepouts = new ArrayList<>();
      design.board.traceKeepouts = 0;
    }
    if (args.traceWidth != null && args.traceWidth != 0.0) {
      rules.traceWidth = args.traceWidth;
    }
    if (args.clearance != null && args.clearance != 0.0) {
      rules.setClearance(args.clearance); // one for every net
    }
    if (args.via != null) {
      rules.viaDiameter = args.via[0];
      rules.viaDrill = args.via[1];
    }
    if (args.pair != null) {
      // (the size the pairs are to be made with, where the net class says another: a rule area's gap stays)
      List<Pair> sized = new ArrayList<>();
      for (Pair p : design.board.pairs) {
        sized.add(new Pair(p.name(), p.p(), p.n(), args.pair[1], args.pair[0], p.skew(), p.areaGap()));
      }
      design.board.pairs = sized;
    }
    Map<String, Boolean> given = new LinkedHashMap<>();
    given.put("trace_width", args.traceWidth != null && args.traceWidth != 0.0);
    given.put("clearance", args.clearance != null && args.clearance != 0.0);
    given.put("via_diameter", args.via != null);
    given.put("via_drill", args.via != null);
    List<String> missing = new ArrayList<>();
    for (var e : design.defaulted.entrySet()) {
      if (!given.get(e.getKey())) {
        missing.add(e.getValue());
      }
    }
    if (!missing.isEmpty()) {
      out.println("not in the DSN, defaults used: " + String.join(", ", missing));
    }
    if (!design.droppedWiring.isEmpty()) {
      out.println(design.droppedWiring);
    }
    if (!design.kicad.isEmpty()) {
      out.println(design.kicad);
    }
    for (String problem : design.kicadProblems) {
      out.println("WARNING: " + problem);
    }
    out.println(
        "rules: trace "
            + Num.g(rules.traceWidth)
            + " mm, clearance "
            + clearances(design)
            + " mm, via "
            + rules.viasNote()
            + " mm; "
            + design.board.layers.size()
            + " layers, "
            + design.board.pads.size()
            + " pads");
    String paired = pairsNote(design.board.pairs);
    if (!paired.isEmpty()) {
      out.println(paired);
    }
    for (String tight : to.etc.rr.plan.PairFit.notes(design.board)) {
      out.println(tight);
    }
    String pro =
        args.kicadPro != null && !args.kicadPro.isEmpty()
            ? args.kicadPro
            : rsplitDot(args.dsn) + ".kicad_pro";
    if (args.kicadPro != null && !args.kicadPro.isEmpty() && !Files.exists(Path.of(pro))) {
      throw error("--kicad-pro: there is no file " + pro);
    }
    if (args.edgeClearance != null) {
      rules.edgeClearance = args.edgeClearance;
    } else if (Files.exists(Path.of(pro))) {
      Map<String, Double> project;
      try {
        project = Check.kicadProjectRules(pro);
      } catch (RuntimeException e) { // (not what a project file holds)
        throw new IOException(
            Path.of(pro).getFileName() + " could not be read as a KiCad project (" + Kicad.said(e) + "); give the edge"
                + " clearance with --edge-clearance to route without it");
      }
      rules.edgeClearance =
          Kicad.SEVERITY && Kicad.ignored(pro, "copper_edge_clearance")
              ? Kicad.IGNORED_EDGE // (the project ignores it: copper only stays on the board)
              : Math.max(project.get("edge_clearance"), rules.widestClearance());
      String stem = rsplitExt(pro);
      double hole = project.getOrDefault("hole_clearance", 0.0);
      out.println(
          "from "
              + Path.of(pro).getFileName()
              + ": edge clearance "
              + Num.g(rules.edgeClearance)
              + " mm"
              + (hole != 0.0 && !Files.exists(Path.of(stem + ".kicad_pcb"))
                  ? " (hole clearance "
                      + Num.g(hole)
                      + " mm is not kept: a DSN has no drill sizes, and there is no "
                      + Path.of(stem).getFileName()
                      + ".kicad_pcb beside it)"
                  : ""));
    } else {
      out.println(
          "edge clearance "
              + Num.g(rules.widestClearance())
              + " mm (the DSN does not carry one; set it with --edge-clearance or --kicad-pro)");
    }
    // (as the router will take them: the pours on layers that carry traces sorted, plan.Pours)
    java.util.Set<Integer> planeNets =
        args.poursAsPlanes ? design.board.planeNets : to.etc.rr.plan.Pours.sort(design.board).board().planeNets;
    if (!planeNets.isEmpty()) {
      Map<Integer, String> names = design.netNames();
      List<String> planes = new ArrayList<>();
      for (int n : planeNets) {
        planes.add(names.get(n));
      }
      planes.sort(null);
      out.println(
          planeNets.size()
              + " nets have a copper plane and are not routed as traces: "
              + String.join(", ", planes));
    }
    if (!design.board.powerLayers.isEmpty()) {
      List<String> power = new ArrayList<>();
      for (int i : design.board.powerLayers) {
        power.add(design.board.layers.get(i));
      }
      out.println(
          (power.size() == 1 ? "layer " : "layers ")
              + String.join(", ", power)
              + (args.routePowerLayers
                  ? (power.size() == 1 ? " is a power plane" : " are power planes")
                      + ", routed on all the same (--route-power-layers)"
                  : (power.size() == 1 ? " is a power plane" : " are power planes")
                      + ": vias pass, no trace is routed there"
                      + " (--route-power-layers routes on them too)"));
    }
    if (!design.board.viaKeepouts.isEmpty()) {
      int n = design.board.viaKeepouts.size();
      out.println(
          n + (n == 1 ? " area forbids" : " areas forbid") + " vias and lets traces through");
    }
    if (args.routePowerLayers && !design.board.planeTraceKeepouts.isEmpty()) {
      // traces are routed on the power layers: the areas that keep traces out of them count
      design.board.obstacles.addAll(design.board.planeTraceKeepouts);
      design.board.traceKeepouts += design.board.planeTraceKeepouts.size();
      design.board.planeTraceKeepouts = new ArrayList<>();
    }
    if (design.board.traceKeepouts > 0 || !design.board.planeTraceKeepouts.isEmpty()) {
      int n = design.board.traceKeepouts;
      int m = design.board.planeTraceKeepouts.size();
      out.println(
          (n + m)
              + (n + m == 1 ? " area forbids" : " areas forbid")
              + " traces and not vias: "
              + (n > 0 ? n + " kept clear of by traces (fan-out vias may stand in it, routed vias not)" : "")
              + (n > 0 && m > 0 ? ", " : "")
              + (m > 0 ? m + " on power-plane layers, where no trace is routed, left out" : ""));
    }
    // Route slightly wider than the rules; report against the rules themselves.
    double wantClearance = rules.clearance;
    double wantEdge = rules.edgeClearanceOrDefault();
    rules.addMargin(args.margin);
    rules.edgeClearance = wantEdge + args.margin;
    Options options = new Options();
    options.vias = !args.noVias;
    options.teardrops = !args.noTeardrops;
    options.stitch = !args.oneVia;
    options.portfolio = args.portfolio;
    options.heat = args.heat;
    options.narrow = !args.noNarrowing;
    options.narrowNets = args.narrowNets;
    options.fanout = !args.noFanout;
    options.fanoutFirst = !args.fanoutLast;
    options.dogbone = !args.noDogbone;
    options.escape = !args.noEscape;
    options.breakout = !args.noBreakout;
    options.fast = args.fast;
    options.breakoutBack = args.breakoutBack;
    options.sortPours = !args.poursAsPlanes;
    options.ends = !args.noEnds;
    options.branches = !args.noBranches;
    options.planes = !args.routePowerLayers;
    if (args.dogboneDepth != null) {
      options.dogboneDepth = args.dogboneDepth;
    }
    return new Prepared(design, wantClearance, wantEdge, options);
  }

  /** Something in the way of an open connection or plane pad, in words. */
  static String said(Diagnosis.Blocker b, Map<Integer, String> names) {
    String net = names.getOrDefault(b.net(), b.net() < 0 ? "no net" : String.valueOf(b.net()));
    return switch (b.kind()) {
      case WIRE -> "a trace of " + net;
      case VIA -> "a via of " + net;
      case PLANE_VIA -> b.name().isEmpty() ? "a plane via of " + net : "the plane via of " + b.name();
      case DOGBONE -> "the dog-bone of " + b.name();
      case WAY_OUT -> "the way out of " + b.name();
      case PAD -> "pad " + b.name();
      case COPPER -> b.net() >= 0 ? "fixed copper of " + net : "a keepout";
      case EDGE -> "the board's edge";
    };
  }

  /** Why one connection or plane pad is open, in words ({@code plan.Diagnosis}). */
  public static String whyNote(Diagnosis.Open o, Board board) {
    Map<Integer, String> names = board.netNames;
    switch (o.cause()) {
      case FITS:
        return "there is room for it now: the room came after it was last tried";
      case VIA:
        {
          List<String> by = new ArrayList<>();
          for (Diagnosis.Blocker b : o.blockers()) {
            if (by.size() < 4 && !by.contains(said(b, names))) {
              by.add(said(b, names));
            }
          }
          return "its way has room, but the via it needs does not fit ("
              + o.note()
              + ")"
              + (by.isEmpty() ? "" : ": beside it " + String.join(", ", by));
        }
      case RULE:
        {
          List<String> with = new ArrayList<>();
          for (Diagnosis.Blocker b : o.blockers()) {
            if (!with.contains(said(b, names))) {
              with.add(said(b, names));
            }
          }
          return "it has room by the count of the gaps, but its trace broke a rule there: "
              + o.note()
              + (o.layer() >= 0 && o.layer() < board.layers.size()
                  ? " on " + board.layers.get(o.layer()) + " at (" + Num.fixed(o.x(), 3) + ", " + Num.fixed(o.y(), 3) + ")"
                  : "")
              + (with.isEmpty() ? "" : ", with " + String.join(", ", with));
        }
      case CHANNEL:
      case CROSSING:
        {
          List<String> parts = new ArrayList<>();
          int crossed = 0;
          for (Diagnosis.Blocker b : o.blockers()) {
            crossed += b.kind() == Diagnosis.Kind.WIRE ? 1 : 0;
          }
          if (o.cause() == Diagnosis.Cause.CROSSING) {
            parts.add("no way but across other traces");
          }
          if (!o.tight().isEmpty()) {
            Diagnosis.Tight t = o.tight().get(0);
            int narrow = 0;
            int closed = 0;
            for (Diagnosis.Tight x : o.tight()) {
              narrow += x.narrow() ? 1 : 0;
              closed += x.lost() > 1e-9 ? 1 : 0;
            }
            parts.add(
                "no room in "
                    + o.tight().size()
                    + (o.tight().size() == 1 ? " gap" : " gaps")
                    + " on its way ("
                    + (narrow > 0 ? narrow + " too narrow for its trace with nothing in it, " : "")
                    + (closed > 0 ? closed + " narrowed after a rule was broken there, " : "")
                    + "the first on "
                    + board.layers.get(t.layer())
                    + " between "
                    + (t.a() == null ? "open space" : said(t.a(), names))
                    + " and "
                    + (t.b() == null ? "open space" : said(t.b(), names))
                    + ")");
          }
          if (crossed > 0) {
            // (which, up to three: a pair's lead in the way of the other's is told apart so)
            List<String> which = new ArrayList<>();
            for (Diagnosis.Blocker b : o.blockers()) {
              if (b.kind() == Diagnosis.Kind.WIRE && which.size() < 3 && !which.contains(said(b, names))) {
                which.add(said(b, names));
              }
            }
            parts.add(crossed + (crossed == 1 ? " trace" : " traces") + " in the way (" + String.join(", ", which) + (crossed > which.size() ? ", ..." : "") + ")");
          }
          return String.join("; ", parts);
        }
      case WALLED:
        return "no way at all, even across other traces"
            + (o.tight().isEmpty()
                ? ""
                : ": "
                    + o.tight().size()
                    + (o.tight().size() == 1 ? " gap" : " gaps")
                    + " round what it reaches too narrow for its trace, the nearest on "
                    + board.layers.get(o.tight().get(0).layer())
                    + " between "
                    + (o.tight().get(0).a() == null ? "open space" : said(o.tight().get(0).a(), names))
                    + " and "
                    + (o.tight().get(0).b() == null ? "open space" : said(o.tight().get(0).b(), names)));
      case NO_PLANE:
        return "no copper of its plane within reach"
            + (Double.isNaN(o.far()) ? "" : " (the nearest is " + fixed(o.far(), 1) + " mm away)");
      case NO_PLACE:
        {
          List<String> by = new ArrayList<>();
          for (Diagnosis.Blocker b : o.blockers()) {
            if (by.size() < 3 && !by.contains(said(b, names))) {
              by.add(said(b, names));
            }
          }
          if (by.isEmpty()) {
            return "its plane is within reach, but nowhere there wide enough for a via or a stub";
          }
          return "its plane is within reach, but there is no place for a via or a stub"
              + (o.free() > 0
                  ? ": "
                      + o.free()
                      + (o.free() == 1 ? " place" : " places")
                      + " would be free but for the router's own, "
                  : ": in the way ")
              + String.join(", ", by);
        }
      default:
        return "not diagnosed: " + o.note();
    }
  }

  /**
   * What to tell the user about why the open connections and plane pads are open: a line per part
   * that is in their way ({@code plan.Diagnosis.issues}), with what of the router's own stands
   * there, the nets whose traces do, or else what of the board does. Empty if nothing is open.
   */
  public static List<String> whyNotes(List<Diagnosis.Open> why, Board board) {
    List<String> out = new ArrayList<>();
    if (why.isEmpty()) {
      return out;
    }
    Map<Integer, String> names = board.netNames;
    Map<Integer, Pad> pads = pads(board);
    for (Diagnosis.Issue issue : Diagnosis.issues(why, pads)) {
      int conns = 0;
      Map<Diagnosis.Cause, Integer> causes = new TreeMap<>();
      List<String> planePads = new ArrayList<>();
      for (Diagnosis.Open o : issue.open()) {
        causes.merge(o.cause(), 1, Integer::sum);
        if (o.planePad()) {
          planePads.add(end(pads, o.src()));
        } else {
          conns++;
        }
      }
      List<String> what = new ArrayList<>();
      if (conns > 0) {
        what.add(conns + (conns == 1 ? " connection" : " connections"));
      }
      if (!planePads.isEmpty()) {
        planePads.sort(null);
        what.add(
            planePads.size() + (planePads.size() == 1 ? " plane pad (" : " plane pads (") + listed(planePads) + ")");
      }
      List<String> how = new ArrayList<>();
      for (var e : causes.entrySet()) {
        how.add(
            e.getValue()
                + switch (e.getKey()) {
                  case FITS -> " with room now";
                  case VIA -> " whose via does not fit";
                  case RULE -> " whose trace broke a rule";
                  case CHANNEL -> " with no room in a gap";
                  case CROSSING -> " with traces across the way";
                  case WALLED -> " walled in";
                  case NO_PLANE -> " with no copper of the plane within reach";
                  case NO_PLACE -> " with no place for a via";
                  case UNKNOWN -> " not diagnosed";
                });
      }
      // in the way: the router's own vias and stubs, the nets of its traces, the board's own
      Map<String, Integer> ownCount = new LinkedHashMap<>(); // (a via and its stub are one thing here)
      Map<String, Integer> nets = new LinkedHashMap<>();
      Map<String, List<String>> ofPart = new LinkedHashMap<>(); // (the board's pads, by part)
      List<String> other = new ArrayList<>();
      for (var e : issue.blockers().entrySet()) {
        Diagnosis.Blocker b = e.getKey();
        if (b.kind() == Diagnosis.Kind.WIRE) {
          nets.merge(names.getOrDefault(b.net(), String.valueOf(b.net())), e.getValue(), Integer::sum);
        } else if (b.kind().own()) {
          ownCount.merge(said(b, names), e.getValue(), Math::max);
        } else if (b.kind() == Diagnosis.Kind.PAD) {
          ofPart.computeIfAbsent(Diagnosis.part(b.name()), k -> new ArrayList<>()).add(b.name());
        } else if (!other.contains(said(b, names))) {
          other.add(said(b, names));
        }
      }
      List<String> own = new ArrayList<>();
      for (var e : ownCount.entrySet()) {
        own.add(e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + ")" : ""));
      }
      List<String> fixed = new ArrayList<>();
      for (var e : ofPart.entrySet()) {
        fixed.add(
            e.getValue().size() == 1
                ? "pad " + e.getValue().get(0)
                : e.getValue().size() + " pads of " + e.getKey());
      }
      fixed.addAll(other);
      List<Map.Entry<String, Integer>> byNet = new ArrayList<>(nets.entrySet());
      byNet.sort((x, y) -> Integer.compare(y.getValue(), x.getValue())); // (stable)
      List<String> traces = new ArrayList<>();
      for (var e : byNet) {
        traces.add(e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + ")" : ""));
      }
      List<String> way = new ArrayList<>();
      if (!own.isEmpty()) {
        way.add("the router's own: " + listed(own));
      }
      if (!traces.isEmpty()) {
        way.add("traces of " + listed(traces));
      }
      if (own.isEmpty() && traces.isEmpty() && !fixed.isEmpty()) {
        way.add("the board's own: " + listed(fixed));
      }
      out.add(
          (issue.net() >= 0
                  ? "the plane of " + names.getOrDefault(issue.net(), String.valueOf(issue.net()))
                  : "at " + issue.at())
              + ": "
              + String.join(" and ", what)
              + " open, "
              + String.join(", ", how)
              + (way.isEmpty() ? "" : ". In the way: " + String.join("; ", way)));
    }
    return out;
  }

  /**
   * "0.13", or "0.13 to 0.15" for the smallest and the largest of the values (those not known left
   * out; "" if none is).
   */
  private static String span(List<Double> values) {
    double low = Double.POSITIVE_INFINITY;
    double high = Double.NEGATIVE_INFINITY;
    for (double v : values) {
      if (!Double.isNaN(v)) {
        low = Math.min(low, v);
        high = Math.max(high, v);
      }
    }
    return low > high ? "" : low == high ? Num.g(low) : Num.g(low) + " to " + Num.g(high);
  }

  /**
   * The line of the board's differential pairs ({@code board.Pair}) for where its rules are said:
   * how many, and the gap, width and skew limit the input gives them ("" for a board without
   * pairs).
   */
  public static String pairsNote(List<Pair> pairs) {
    if (pairs.isEmpty()) {
      return "";
    }
    List<Double> gaps = new ArrayList<>();
    List<Double> widths = new ArrayList<>();
    List<Double> skews = new ArrayList<>();
    List<Double> inAreas = new ArrayList<>();
    Set<String> areas = new TreeSet<>();
    for (Pair p : pairs) {
      gaps.add(p.gap());
      widths.add(p.width());
      skews.add(p.skew());
      inAreas.addAll(p.areaGap().values());
      areas.addAll(p.areaGap().keySet());
    }
    List<String> known = new ArrayList<>();
    if (!span(gaps).isEmpty()) {
      known.add(
          "gap "
              + span(gaps)
              + " mm"
              + (areas.isEmpty()
                  ? ""
                  : ", "
                      + span(inAreas)
                      + " mm in "
                      + areas.size()
                      + (areas.size() == 1 ? " rule area" : " rule areas")));
    }
    if (!span(widths).isEmpty()) {
      known.add("width " + span(widths) + " mm");
    }
    if (!span(skews).isEmpty()) {
      known.add("skew limit " + span(skews) + " mm");
    }
    int bare = 0;
    for (Pair p : pairs) {
      bare += p.skewDefault() ? 1 : 0;
    }
    if (bare > 0) {
      known.add(
          "WARNING: "
              + (bare == pairs.size() ? "none has a" : bare + " have no")
              + " skew limit in the input, the default "
              + Num.g(Pair.DEFAULT_SKEW)
              + " mm is taken");
    }
    return pairs.size()
        + (pairs.size() == 1 ? " differential pair" : " differential pairs")
        + (known.isEmpty() ? "" : " (" + String.join("; ", known) + ")")
        + (to.etc.rr.plan.PairNets.ON
            ? ": routed as pairs (-Dwe.pairs); reported on after the routing"
            : ": not routed as pairs, each net by itself; reported on after the routing");
  }

  /**
   * What became of a differential pair, in a line: each net's length, layers and vias, and how the
   * two lengths differ against the pair's skew limit.
   */
  public static String pairNote(Pairs.Report r, Board board) {
    String[] sides = new String[2];
    Pairs.Half[] halves = {r.p(), r.n()};
    if (r.routed() && r.p().length() + r.n().length() == 0) {
      // nothing of it was routed and nothing is open: its traces were on the board and are kept
      boolean p = false;
      boolean n = false;
      for (to.etc.rr.board.Obstacle o : board.obstacles) {
        p |= o.wired && o.netId == r.p().net();
        n |= o.wired && o.netId == r.n().net();
      }
      if (p && n) {
        return r.pair().name() + ": on the board already, its traces kept as they are (not measured)";
      }
    }
    for (int i = 0; i < 2; i++) {
      Pairs.Half h = halves[i];
      List<String> on = new ArrayList<>();
      for (int layer : h.layers()) {
        on.add(board.layers.get(layer));
      }
      sides[i] =
          (i == 0 ? "P " : "N ")
              + (h.routed() ? "" : "OPEN, ")
              + (on.isEmpty()
                  ? "no trace"
                  : fixed(h.length(), 3) + " mm on " + String.join(" and ", on))
              + (h.vias() == 0 ? "" : ", " + h.vias() + (h.vias() == 1 ? " via" : " vias"));
    }
    double limit = r.pair().skewLimit();
    boolean bare = r.pair().skewDefault();
    String skew;
    if (!r.routed()) {
      skew = "not routed in full";
    } else {
      skew =
          "lengths differ by "
              + fixed(r.differ(), 3)
              + " mm"
              + (r.over()
                  ? ", OVER the limit of " + Num.g(limit) + (bare ? " (the default)" : "")
                  : " (limit " + Num.g(limit) + (bare ? ", the default" : "") + ")");
    }
    String coupled =
        r.p().length() + r.n().length() > 0
            ? "; coupled " + Math.round(100 * r.share()) + " %, together " + Math.round(100 * r.togetherShare()) + " %"
            : "";
    return r.pair().name() + ": " + (r.how().isEmpty() ? "" : r.how() + "; ") + sides[0] + "; " + sides[1] + "; " + skew + coupled;
  }

  /**
   * What became of the balls of area arrays whose connections are open ({@code plan.Escape}): how
   * many have a trace out of their array to a via, and which have none and why.
   */
  public static List<String> escapeNotes(RoutingResult result) {
    List<String> out = new ArrayList<>();
    Map<Integer, Pad> pads = pads(result.board);
    if (!result.escapes.isEmpty()) {
      List<String> names = new ArrayList<>();
      for (to.etc.rr.plan.Escape.Made m : result.escapes) {
        names.add(end(pads, m.ball()));
      }
      int n = names.size();
      out.add(
          n
              + (n == 1 ? " ball of an open connection has" : " balls of open connections have")
              + " a trace out of the array to a via, to route on from by hand: "
              + String.join(", ", names));
    }
    Map<String, List<String>> byWhy = new LinkedHashMap<>();
    for (to.etc.rr.plan.Escape.Left l : result.stuck) {
      byWhy.computeIfAbsent(l.why(), k -> new ArrayList<>()).add(end(pads, l.ball()));
    }
    for (var e : byWhy.entrySet()) {
      int n = e.getValue().size();
      out.add(
          n
              + (n == 1 ? " ball of an open connection has" : " balls of open connections have")
              + " no trace out of the array ("
              + e.getKey()
              + "): "
              + String.join(", ", e.getValue()));
    }
    return out;
  }

  /** A connection's end by name: a dog-bone's via by its ball's. */
  static String end(Map<Integer, Pad> pads, int pad) {
    Pad p = pads.get(pad);
    if (p == null) {
      return "pad " + pad;
    }
    return p.boneOf >= 0 && pads.containsKey(p.boneOf) ? pads.get(p.boneOf).name : p.name;
  }

  static int run(Args args, PrintStream out, PrintStream err) throws IOException {
    return route(args, out, err).status();
  }

  /** What the command did: its exit status, the routing and the measure of the SES it wrote. */
  public record Outcome(int status, RoutingResult result, Check.Measured measured, String ses) {}

  /** The command, as {@link #main} runs it, with what it made. */
  public static Outcome route(Args args, PrintStream out, PrintStream err) throws IOException {
    return route(args, out, err, a -> {});
  }

  /**
   * {@link #route(Args, PrintStream, PrintStream)}, with {@code tune} given the router's arguments
   * before the routing starts (the bench: cost parameters set by name, every variant raced).
   */
  public static Outcome route(
      Args args, PrintStream out, PrintStream err, java.util.function.Consumer<Router.Args> tune)
      throws IOException {
    Accel.Status status = Accel.check();
    if (!status.warning().isEmpty()) {
      err.println(status.warning());
    } else {
      out.println(
          status.message()
              + (status.seconds() > 3 ? " [" + fixed(status.seconds(), 0) + " s to compile]" : ""));
    }
    out.flush();
    Prepared prepared = prepare(args, out);
    Design design = prepared.design();
    double wantClearance = prepared.wantClearance();
    double wantEdge = prepared.wantEdge();
    out.flush();
    ProgressEstimate.ProgressBar bar = args.quiet ? null : new ProgressEstimate.ProgressBar();
    Router.Args routerArgs =
        Router.args()
            .options(prepared.options())
            .seed(args.seed)
            .workers(args.workers)
            .events(bar != null ? bar::event : null);
    tune.accept(routerArgs);
    RoutingResult result = Router.routeBoard(design.board, routerArgs);
    if (bar != null) {
      bar.finish();
    }
    RoutingResult.Stats stats = result.stats;
    String output = args.output != null ? args.output : rsplitDot(args.dsn) + ".ses";
    Ses.writeSes(design, result, output, !args.noSesTeardrops);
    List<String> perLayer = new ArrayList<>();
    for (var e : stats.wiresPerLayer.entrySet()) {
      perLayer.add(e.getKey() + ": " + e.getValue());
    }
    out.println(
        stats.routed
            + "/"
            + stats.connections
            + " connections routed ("
            + String.join(", ", perLayer)
            + "; "
            + stats.vias
            + " vias), length ratio "
            + fixed(stats.lengthRatio, 3)
            + ", "
            + fixed(stats.timeTotal, 1)
            + "s -> "
            + output);
    for (String line : stats.dropped) {
      out.println("WARNING: " + line); // (a variant of the race that failed: a fault to report)
    }
    Map<Integer, String> names = design.netNames();
    Map<Integer, Pad> pads = pads(result.board);
    Map<Integer, Diagnosis.Open> whyOf = new LinkedHashMap<>();
    for (Diagnosis.Open o : result.why) {
      if (!o.planePad()) {
        whyOf.put(o.wire(), o);
      }
    }
    for (int wire : result.unrouted) {
      Connection conn = result.connections.get(wire);
      out.println(
          "  unrouted: net "
              // (a pair's lead is a net of the routed board only: "NAME (to a)")
              + names.getOrDefault(
                  conn.netId, result.board.netNames.getOrDefault(conn.netId, String.valueOf(conn.netId)))
              + ": "
              + end(pads, conn.src)
              + " -> "
              + end(pads, conn.dst)
              + (whyOf.containsKey(wire) ? ": " + whyNote(whyOf.get(wire), result.board) : ""));
    }
    for (String line : escapeNotes(result)) {
      out.println("  " + line);
    }
    if (stats.stubbed != 0) {
      out.println("  " + stats.stubbed + " pads joined to their net's plane by a via laid in the maps (-Dwe.planes.stubs)");
    }
    if (stats.fanout != 0) {
      out.println("  " + stats.fanout + " vias placed to join pads to their net's plane");
    }
    if (!stats.planeLeft.isEmpty()) {
      out.println("  " + planeLeftNote(stats.planeLeft, result.board));
    }
    for (Diagnosis.Open o : result.why) {
      if (o.planePad()) {
        out.println("  no plane: " + end(pads, o.src()) + ": " + whyNote(o, result.board));
      }
    }
    List<String> whys = whyNotes(result.why, result.board);
    if (!whys.isEmpty()) {
      out.println("  what is open, by the part in its way:");
      for (String line : whys) {
        out.println("    " + line);
      }
    }
    if (!stats.poured.isEmpty()) {
      out.println("  " + stats.poured);
    }
    if (!stats.powered.isEmpty()) {
      out.println("  " + stats.powered);
    }
    if (!stats.stitched.isEmpty()) {
      out.println("  " + stats.stitched);
    }
    if (!stats.paired.isEmpty()) {
      out.println("  " + stats.paired);
    }
    if (!stats.necked.isEmpty()) {
      out.println("  " + stats.necked);
    }
    if (!stats.branched.isEmpty()) {
      out.println("  " + stats.branched);
    }
    if (!stats.brokenOut.isEmpty()) {
      out.println("  " + stats.brokenOut);
    }
    if (!stats.dogboned.isEmpty()) {
      out.println("  " + stats.dogboned + "; " + stats.dogbones + " kept");
    }
    if (!stats.narrowed.isEmpty()) {
      out.println("  " + narrowedNote(stats.narrowed, names));
    }
    if (!stats.buriedPads.isEmpty()) {
      out.println("  " + unreachableNote(stats.buriedPads, result.board));
    }
    if (!result.pairs.isEmpty()) {
      out.println(to.etc.rr.plan.PairNets.ON ? "  differential pairs:" : "  differential pairs, each net routed by itself:");
      for (Pairs.Report r : result.pairs) {
        out.println("    " + pairNote(r, result.board));
      }
    }
    if (!result.planes.isEmpty()) {
      int open = 0;
      for (var c : result.planes) {
        open += c.open();
      }
      out.println(
          "  the plane nets as the routing leaves them, by an estimate of the fill"
              + (open == 0 ? ": all joined" : ": " + open + (open == 1 ? " connection" : " connections") + " open"));
      for (String line : to.etc.rr.plan.Planes.said(result.planes, result.board)) {
        out.println("    " + line);
      }
    }
    Check.Measured m = Check.measure(design, output, wantClearance, wantEdge);
    out.println(
        "measured from "
            + Path.of(output).getFileName()
            + ": smallest gap trace-pad "
            + fixed(m.trackToPad, 4)
            + ", trace-trace "
            + fixed(m.trackToTrack, 4)
            + " (rule "
            + Num.g(m.requiredClearance)
            + "), trace-edge "
            + fixed(m.trackToEdge, 4)
            + " (rule "
            + Num.g(m.requiredEdge)
            + ")"
            + (m.trackToKeepout == Double.POSITIVE_INFINITY
                ? ""
                : ", trace-keepout " + fixed(m.trackToKeepout, 4) + " (not inside)")
            + " mm; "
            + m.crossings
            + " crossings; widths "
            + (m.wrongWidth.isEmpty() ? "as ruled" : "WRONG for " + String.join(", ", m.wrongWidth))
            + (m.viasInKeepout == 0 ? "" : "; " + m.viasInKeepout + " vias in an area that forbids vias")
            + (m.viaToVia >= m.requiredClearance - 1.1e-3
                ? ""
                : "; vias of two nets " + fixed(m.viaToVia, 4) + " apart (rule " + Num.g(m.requiredClearance) + ")")
            + (m.holeToHole >= m.requiredHoles - 1.1e-3
                ? ""
                : "; via holes "
                    + fixed(m.holeToHole, 4)
                    + " apart (rule "
                    + Num.g(m.requiredHoles)
                    + ")")
            + Check.viasSaid(m)
            + " -> "
            + (m.ok() ? "OK" : "VIOLATIONS")
            + Check.whereSaid(m));
    if (args.svg != null) {
      Svg.exportResult(result, Path.of(args.svg));
    }
    out.flush();
    // 3: the SES breaks a rule (not to be used as it is), whatever is routed; 1: clean, but something
    // is open or a pad cannot be reached; 0: everything routed and clean. (2 is a wrong command.)
    return new Outcome(
        !m.ok() ? 3 : result.unrouted.isEmpty() && stats.buriedPads.isEmpty() ? 0 : 1, result, m, output);
  }

  /**
   * The clearance as the rules line gives it: the default class's, and the others with the number
   * of nets that keep each ("0.15 (0.2 for 34 nets)").
   */
  static String clearances(Design design) {
    Rules rules = design.board.rules;
    java.util.TreeMap<Double, Integer> others = new java.util.TreeMap<>();
    for (double c : rules.netClearance.values()) {
      others.merge(c, 1, Integer::sum);
    }
    StringBuilder out = new StringBuilder(Num.g(rules.clearance));
    if (!others.isEmpty()) {
      List<String> parts = new ArrayList<>();
      for (var e : others.entrySet()) {
        parts.add(Num.g(e.getKey()) + " for " + e.getValue() + (e.getValue() == 1 ? " net" : " nets"));
      }
      out.append(" (").append(String.join(", ", parts)).append(")");
    }
    return out.toString();
  }

  /** {@code path.rsplit(".", 1)[0]}. */
  static String rsplitDot(String path) {
    int dot = path.lastIndexOf('.');
    return dot < 0 ? path : path.substring(0, dot);
  }

  /** {@code os.path.splitext(path)[0]}. */
  static String rsplitExt(String path) {
    Path name = Path.of(path).getFileName();
    String base = name == null ? "" : name.toString();
    int dot = base.lastIndexOf('.');
    if (dot <= 0) {
      return path;
    }
    return path.substring(0, path.length() - (base.length() - dot));
  }
}
