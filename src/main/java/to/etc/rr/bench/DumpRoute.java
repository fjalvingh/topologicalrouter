package to.etc.rr.bench;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import to.etc.rr.Router;
import to.etc.rr.RoutingResult;
import to.etc.rr.board.Pad;
import to.etc.rr.cli.Cli;
import to.etc.rr.plan.Diagnosis;
import to.etc.rr.plan.Pairs;
import to.etc.rr.realize.Drc;
import com.google.gson.GsonBuilder;

/**
 * Routes a DSN with the command line and dumps the routing as JSON (wires, vias, pieces, metrics,
 * and the race's variants), the tool behind every measurement. Also written: what the command
 * printed, and the time it took.
 *
 * <pre>
 * java -cp build/libs/rr-1.0.0-all.jar to.etc.rr.bench.DumpRoute out.json \
 *     board.dsn [cli arguments] [--cost NAME=VALUE ...] [--race-all]
 * </pre>
 *
 * <p>Besides the command line's arguments: {@code --cost NAME=VALUE} sets a cost parameter by name
 * ({@link to.etc.rr.topo.CostParams#set}, e.g. {@code h_weight=1.05}), on top of the
 * board's defaults and under every raced variant; {@code --race-all} races every variant to its end
 * ({@link to.etc.rr.plan.Options#raceAll}). Used by {@link Perturb}.
 */
public final class DumpRoute {
  private DumpRoute() {}

  /** Writes to both streams. */
  static PrintStream tee(OutputStream a, OutputStream b) {
    return new PrintStream(
        new OutputStream() {
          @Override
          public void write(int c) throws IOException {
            a.write(c);
            b.write(c);
          }

          @Override
          public void write(byte[] buf, int off, int len) throws IOException {
            a.write(buf, off, len);
            b.write(buf, off, len);
          }

          @Override
          public void flush() throws IOException {
            a.flush();
            b.flush();
          }
        },
        true,
        StandardCharsets.UTF_8);
  }

  public static void main(String[] argv) throws Exception {
    String out = argv[0];
    List<String> args = new ArrayList<>();
    Map<String, Number> costs = new LinkedHashMap<>();
    boolean raceAll = false;
    for (int i = 1; i < argv.length; i++) {
      if (argv[i].equals("--cost") && i + 1 < argv.length) {
        String[] nv = argv[++i].split("=", 2);
        if (nv.length != 2) {
          throw new IllegalArgumentException("--cost wants NAME=VALUE, not " + argv[i]);
        }
        costs.put(nv[0], Double.parseDouble(nv[1]));
      } else if (argv[i].equals("--race-all")) {
        raceAll = true;
      } else {
        args.add(argv[i]);
      }
    }
    boolean all = raceAll;
    Path tmp = Files.createTempDirectory("dump_route");
    if (!args.contains("-o")) {
      args.add("-o");
      args.add(tmp.resolve("out.ses").toString());
    }
    List<String> run = new ArrayList<>(args);
    run.add("--quiet");
    ByteArrayOutputStream text = new ByteArrayOutputStream();
    PrintStream both = tee(System.out, text);
    long t0 = System.nanoTime();
    Cli.Outcome o =
        Cli.route(
            Cli.parse(run),
            both,
            both,
            a -> {
              a.overrides = costs;
              a.options.raceAll = all;
            });
    double wall = (System.nanoTime() - t0) / 1e9;
    both.flush();
    RoutingResult result = o.result();
    RoutingResult.Stats s = result.stats;
    Map<String, Object> stats = new LinkedHashMap<>();
    stats.put("connections", s.connections);
    stats.put("routed", s.routed);
    stats.put("wires", s.wires);
    stats.put("vias", s.vias);
    stats.put("length", s.length);
    stats.put("copper", s.copper);
    stats.put("airwire_length", s.airwireLength);
    stats.put("ripup_rounds", s.ripupRounds);
    stats.put("corners_rounded", s.cornersRounded);
    stats.put("corners_left_sharp", s.cornersLeftSharp);
    stats.put("via_sites", s.viaSites);
    stats.put("buried_pads", s.buriedPads);
    stats.put("fanout", s.fanout);
    stats.put("unreachable", s.unreachable);
    stats.put("wires_per_layer", s.wiresPerLayer);
    stats.put("time_total", s.timeTotal);
    stats.put("triangles", s.triangles);
    stats.put("edges", s.edges);
    List<Object> race = new ArrayList<>();
    for (Router.Raced r : s.race) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("variant", r.variant());
      m.put("open", r.key().open());
      m.put("violations", r.key().violations());
      m.put("copper", r.key().copper());
      m.put("vias", r.key().vias());
      m.put("seconds", r.seconds());
      m.put("stages", r.stages());
      race.add(m);
    }
    stats.put("race", race);
    stats.put("dropped", s.dropped);
    Map<String, Object> dump = new LinkedHashMap<>();
    dump.put("argv", args);
    dump.put("costs", costs);
    dump.put("race_all", raceAll);
    dump.put("status", o.status());
    dump.put("wall", wall);
    dump.put("stats", stats);
    List<Object> lines = new ArrayList<>();
    for (var e : new TreeMap<>(result.polylines).entrySet()) {
      List<Object> pts = new ArrayList<>();
      for (double[] p : e.getValue()) {
        pts.add(List.of(p[0], p[1]));
      }
      lines.add(List.of(e.getKey(), pts));
    }
    dump.put("lines", lines);
    List<Object> nets = new ArrayList<>();
    for (var e : new TreeMap<>(result.wireNet).entrySet()) {
      if (result.polylines.containsKey(e.getKey())) {
        nets.add(List.of(e.getKey(), e.getValue()));
      }
    }
    dump.put("wire_net", nets);
    List<Object> layers = new ArrayList<>();
    for (var e : new TreeMap<>(result.wireLayer).entrySet()) {
      layers.add(List.of(e.getKey(), e.getValue()));
    }
    dump.put("wire_layer", layers);
    List<Object> vias = new ArrayList<>();
    for (Pad v : result.vias) {
      vias.add(List.of(v.padId, v.centre()[0], v.centre()[1], v.fanout));
    }
    dump.put("vias", vias);
    dump.put("unrouted", result.unrouted);
    // why each is open, and each plane pad left (plan.Diagnosis)
    Map<Integer, String> padName = new LinkedHashMap<>();
    for (Pad p : result.board.pads) {
      padName.put(p.padId, p.name);
    }
    List<Object> why = new ArrayList<>();
    for (Diagnosis.Open w : result.why) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("wire", w.wire());
      m.put("net", result.board.netNames.getOrDefault(w.net(), String.valueOf(w.net())));
      m.put("src", padName.getOrDefault(w.src(), String.valueOf(w.src())));
      m.put("dst", w.dst() < 0 ? "" : padName.getOrDefault(w.dst(), String.valueOf(w.dst())));
      m.put("cause", w.cause().name());
      m.put("said", Cli.whyNote(w, result.board));
      if (!Double.isNaN(w.far())) {
        m.put("far", w.far());
      }
      if (w.planePad()) {
        m.put("free", w.free());
      }
      if (!w.note().isEmpty()) {
        m.put("note", w.note());
      }
      if (w.layer() >= 0 && w.layer() < result.board.layers.size()) { // (where its trace broke a rule)
        Map<String, Object> at = new LinkedHashMap<>();
        at.put("layer", result.board.layers.get(w.layer()));
        at.put("x", w.x());
        at.put("y", w.y());
        m.put("at", at);
      }
      List<Object> blockers = new ArrayList<>();
      for (Diagnosis.Blocker b : w.blockers()) {
        blockers.add(blocker(b, result));
      }
      m.put("blockers", blockers);
      List<Object> tight = new ArrayList<>();
      for (Diagnosis.Tight t : w.tight()) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("layer", result.board.layers.get(t.layer()));
        g.put("x", t.x());
        g.put("y", t.y());
        g.put("room", t.room());
        g.put("need", t.need());
        g.put("lost", t.lost());
        g.put("a", t.a() == null ? null : blocker(t.a(), result));
        g.put("b", t.b() == null ? null : blocker(t.b(), result));
        g.put("wires", t.wires());
        tight.add(g);
      }
      m.put("tight", tight);
      why.add(m);
    }
    dump.put("why", why);
    if (!result.viaBlame.isEmpty()) { // (T1 experiment, -Dwe.t1.viaBlame)
      dump.put("via_blame", result.viaBlame);
    }
    // the plane nets as the routing leaves them (plan.Planes, T24)
    List<Object> planes = new ArrayList<>();
    for (var c : result.planes) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("net", c.name());
      m.put("pads", c.pads());
      m.put("groups", c.groups());
      m.put("largest", c.largest());
      m.put("alone", c.alone());
      Map<String, Object> pieces = new LinkedHashMap<>();
      for (var e : c.pieces().entrySet()) {
        pieces.put(result.board.layers.get(e.getKey()), e.getValue());
      }
      m.put("pieces", pieces);
      planes.add(m);
    }
    dump.put("planes", planes);
    // the differential pairs: what the input asks of each, and how its two nets came out
    // (plan.Pairs)
    List<Object> pairs = new ArrayList<>();
    for (Pairs.Report r : result.pairs) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("name", r.pair().name());
      if (!Double.isNaN(r.pair().gap())) {
        m.put("gap", r.pair().gap());
      }
      if (!Double.isNaN(r.pair().width())) {
        m.put("width", r.pair().width());
      }
      if (!r.pair().areaGap().isEmpty()) {
        m.put("area_gap", r.pair().areaGap());
      }
      m.put("skew_limit", r.pair().skewLimit());
      if (r.pair().skewDefault()) {
        m.put("skew_default", true); // (the input gives none)
      }
      m.put("routed", r.routed());
      m.put("coupled", r.coupled());
      m.put("together", r.together());
      m.put("differ", r.differ());
      m.put("over", r.over());
      m.put("p", half(r.p(), result));
      m.put("n", half(r.n(), result));
      m.put("said", Cli.pairNote(r, result.board));
      pairs.add(m);
    }
    dump.put("pairs", pairs);
    // (plan.Escape)
    List<Object> escapes = new ArrayList<>();
    for (to.etc.rr.plan.Escape.Made e : result.escapes) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("ball", padName.getOrDefault(e.ball(), String.valueOf(e.ball())));
      m.put("net", e.net());
      m.put("via", List.of(e.at()[0], e.at()[1]));
      escapes.add(m);
    }
    dump.put("escapes", escapes);
    List<Object> stuck = new ArrayList<>();
    for (to.etc.rr.plan.Escape.Left e : result.stuck) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("ball", padName.getOrDefault(e.ball(), String.valueOf(e.ball())));
      m.put("net", e.net());
      m.put("why", e.why());
      stuck.add(m);
    }
    dump.put("stuck", stuck);
    List<String> violations = new ArrayList<>();
    for (Drc.Violation v : result.violations) {
      violations.add(v.kind);
    }
    dump.put("violations", violations);
    dump.put("teardrops", result.teardrops.values().stream().mapToInt(List::size).sum());
    dump.put(
        "key",
        List.of(result.kept.key.open(), result.kept.key.violations(), result.kept.key.copper()));
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("ok", o.measured().ok());
    m.put("track_to_pad", o.measured().trackToPad);
    m.put("track_to_track", o.measured().trackToTrack);
    m.put("track_to_edge", o.measured().trackToEdge);
    m.put("vias_in_keepout", o.measured().viasInKeepout);
    if (o.measured().viaToVia != Double.POSITIVE_INFINITY) {
      m.put("via_to_via", o.measured().viaToVia);
    }
    if (Double.isFinite(o.measured().holeToHole)) {
      m.put("hole_to_hole", o.measured().holeToHole);
    }
    if (Double.isFinite(o.measured().viaToPad)) {
      m.put("via_to_pad", o.measured().viaToPad);
    }
    if (Double.isFinite(o.measured().viaToEdge)) {
      m.put("via_to_edge", o.measured().viaToEdge);
    }
    if (Double.isFinite(o.measured().viaToKeepout)) {
      m.put("via_to_keepout", o.measured().viaToKeepout);
    }
    m.put("outside", o.measured().outside);
    m.put("crossings", o.measured().crossings);
    dump.put("measured", m);
    dump.put("printed", text.toString(StandardCharsets.UTF_8));
    double peak = 0.0; // the heap at its fullest (the pools' peaks, which need not coincide)
    for (var pool : java.lang.management.ManagementFactory.getMemoryPoolMXBeans()) {
      if (pool.getType() == java.lang.management.MemoryType.HEAP) {
        peak += pool.getPeakUsage().getUsed() / 1048576.0;
      }
    }
    dump.put("heap_peak_mb", peak);
    String json =
        new GsonBuilder().serializeNulls().serializeSpecialFloatingPointValues().create().toJson(dump);
    Files.writeString(Path.of(out), json, StandardCharsets.UTF_8);
  }

  private static Map<String, Object> half(Pairs.Half h, RoutingResult result) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("net", result.board.netNames.getOrDefault(h.net(), String.valueOf(h.net())));
    m.put("routed", h.routed());
    m.put("length", h.length());
    List<String> layers = new ArrayList<>();
    for (int layer : h.layers()) {
      layers.add(result.board.layers.get(layer));
    }
    m.put("layers", layers);
    m.put("vias", h.vias());
    return m;
  }

  private static Map<String, Object> blocker(Diagnosis.Blocker b, RoutingResult result) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("kind", b.kind().name());
    m.put("own", b.kind().own());
    m.put("id", b.id());
    m.put("net", result.board.netNames.getOrDefault(b.net(), String.valueOf(b.net())));
    m.put("name", b.name());
    return m;
  }
}
