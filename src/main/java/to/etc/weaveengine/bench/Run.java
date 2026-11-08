package to.etc.weaveengine.bench;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import to.etc.weaveengine.Router;
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.plan.Options;
import to.etc.weaveengine.topo.CostParams;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * Benchmark runner: records the section 1 metrics for each board and configuration (bench/run.py).
 *
 * <pre>
 * java -cp ... to.etc.weaveengine.bench.Run                 # full pipeline on every board
 * java -cp ... to.etc.weaveengine.bench.Run --experiments   # the section 17.3 comparisons (E1 - E5)
 * java -cp ... to.etc.weaveengine.bench.Run --write         # also write bench/results.md
 * </pre>
 *
 * <p>(Peak memory is the JVM's heap in use after the run, not the process's resident set.)
 */
public final class Run {
  private Run() {}

  static Options options(String... off) {
    Options o = new Options();
    for (String name : off) {
      switch (name) {
        case "global_selection" -> o.globalSelection = false;
        case "regret_order" -> o.regretOrder = false;
        case "lookahead" -> o.lookahead = false;
        case "demand" -> o.demand = false;
        case "ripup" -> o.ripup = false;
        case "refine" -> o.refine = false;
        default -> throw new IllegalArgumentException(name);
      }
    }
    return o;
  }

  public static final Map<String, Options> CONFIGS = new LinkedHashMap<>();

  static {
    CONFIGS.put("full", options());
    CONFIGS.put(
        "E1 greedy shortest-first",
        options("global_selection", "regret_order", "lookahead", "demand", "ripup"));
    CONFIGS.put("E1 regret order only", options("lookahead", "demand", "ripup"));
    CONFIGS.put("E2 no global selection", options("global_selection"));
    CONFIGS.put("E3 no airwire/closure", options("lookahead"));
    CONFIGS.put("E4 no demand map", options("demand"));
    CONFIGS.put("E5 no rip-up", options("ripup"));
    CONFIGS.put("no refinement (Phase 4)", options("refine"));
  }

  /** The metrics of one routing, with the memory in use and the violations. */
  record Measured(RoutingResult.Stats stats, double peakMb, int drc) {}

  static Measured run(Board board, Options options, Map<String, Number> overrides) {
    CostParams params =
        overrides.isEmpty() ? null : CostParams.forMap(PlanarMap.build(board, 0), overrides);
    RoutingResult result = Router.routeBoard(board, Router.args().params(params).options(options));
    Runtime rt = Runtime.getRuntime();
    double mb = (rt.totalMemory() - rt.freeMemory()) / 1e6;
    return new Measured(result.stats, mb, result.violations.size());
  }

  static String row(String name, String config, Measured m) {
    RoutingResult.Stats s = m.stats();
    return String.format(
        Locale.ROOT,
        "| %s | %s | %d/%d | %.0f%% | %d | %.3f | %d | %.2f | %.0f |",
        name,
        config,
        s.routed,
        s.connections,
        100 * s.completion,
        s.vias,
        s.lengthRatio,
        s.ripupRounds,
        s.timeTotal,
        m.peakMb());
  }

  /** The suite: the synthetic boards and the real ones of the repository, where present. */
  static Map<String, Board> suite() throws IOException {
    Map<String, Board> out = new LinkedHashMap<>(Generators.syntheticSuite());
    for (var e : Generators.realBoardFiles(Path.of("")).entrySet()) {
      out.put(e.getKey(), Dsn.readDsn(e.getValue().toString()).board);
    }
    return out;
  }

  public static void main(String[] argv) throws IOException {
    boolean experiments = false;
    boolean write = false;
    String only = null;
    for (int i = 0; i < argv.length; i++) {
      switch (argv[i]) {
        case "--experiments" -> experiments = true;
        case "--write" -> write = true;
        case "--only" -> only = argv[++i];
        default -> throw new IllegalArgumentException("unrecognized argument: " + argv[i]);
      }
    }
    List<String> lines = new ArrayList<>();
    lines.add(
        "| board | config | routed | completion | vias | length ratio | rip-up rounds | time (s) |"
            + " heap (MB) |");
    lines.add("|---|---|---|---|---|---|---|---|---|");
    System.out.println(String.join("\n", lines));
    Map<String, Options> configs = experiments ? CONFIGS : Map.of("full", CONFIGS.get("full"));
    for (var b : suite().entrySet()) {
      if (only != null && !b.getKey().contains(only)) {
        continue;
      }
      for (var c : configs.entrySet()) {
        String line = row(b.getKey(), c.getKey(), run(b.getValue(), c.getValue(), Map.of()));
        System.out.println(line);
        lines.add(line);
      }
      if (experiments) {
        for (int k : new int[] {1, 3, 10}) {
          String line =
              row(b.getKey(), "E5 K=" + k, run(b.getValue(), new Options(), Map.of("K", k)));
          System.out.println(line);
          lines.add(line);
        }
      }
    }
    if (write) {
      String header =
          "# Benchmark results (Java)\n\nGenerated by `to.etc.weaveengine.bench.Run"
              + (experiments ? " --experiments" : "")
              + " --write`. Completion counts only connections that are routed with zero DRC"
              + " violations.\n\n";
      Files.writeString(
          Path.of("bench", "results-run-java.md"),
          header + String.join("\n", lines) + "\n",
          StandardCharsets.UTF_8);
    }
  }
}
