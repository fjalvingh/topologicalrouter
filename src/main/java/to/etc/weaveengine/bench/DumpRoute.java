package to.etc.weaveengine.bench;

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
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.cli.Cli;
import to.etc.weaveengine.realize.Drc;
import to.etc.weaveengine.util.PyJson;

/**
 * Routes a DSN with the command line and dumps the routing in the form of tools/dump_route.py
 * (without the maps), for the comparison with the Python (tools/compare_routes.py, the table of
 * bench/results-java.md). Also written: what the command printed, and the time it took.
 *
 * <pre>
 * java -cp build/libs/weaveengine-1.0.0-all.jar to.etc.weaveengine.bench.DumpRoute out.json \
 *     board.dsn [cli arguments]
 * </pre>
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
    List<String> args = new ArrayList<>(List.of(argv).subList(1, argv.length));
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
    Cli.Outcome o = Cli.route(Cli.parse(run), both, both);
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
    Map<String, Object> dump = new LinkedHashMap<>();
    dump.put("argv", args);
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
    m.put("crossings", o.measured().crossings);
    dump.put("measured", m);
    dump.put("printed", text.toString(StandardCharsets.UTF_8));
    Files.writeString(Path.of(out), PyJson.dumps(dump), StandardCharsets.UTF_8);
  }
}
