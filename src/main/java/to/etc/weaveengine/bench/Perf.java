package to.etc.weaveengine.bench;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import to.etc.weaveengine.Router;
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.plan.Options;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Search;
import to.etc.weaveengine.topo.TopoState;
import to.etc.weaveengine.util.PyRandom;

/**
 * Section 16 performance targets (milestone M9), measured (bench/perf.py). Prints the table; the
 * Python's {@code --write} (appending it to bench/results.md) is not ported.
 */
public final class Perf {
  private Perf() {}

  static String[] r(String a, String b, String c, String d) {
    return new String[] {a, b, c, d};
  }

  static List<String[]> measure() throws IOException {
    List<String[]> rows = new ArrayList<>();
    // 1. Triangulation and table build for about 5,000 pads: a few seconds.
    Board board = Generators.randomGrid(71, 71, 0, 1, false);
    long t = System.nanoTime();
    PlanarMap pmap = PlanarMap.build(board, 0);
    double build = (System.nanoTime() - t) / 1e9;
    rows.add(
        r(
            "map build, " + board.pads.size() + " pads (" + pmap.numTriangles + " triangles)",
            "a few seconds",
            String.format(Locale.ROOT, "%.2f s", build),
            build < 5 ? "met" : "MISSED"));

    // 2. A single search on a mid-size board: low milliseconds on average.
    board = Generators.randomGrid(30, 30, 0, 2, false);
    pmap = PlanarMap.build(board, 0);
    TopoState state = new TopoState(pmap);
    PyRandom rng = new PyRandom(3);
    List<Integer> pads = new ArrayList<>(new TreeSet<>(pmap.padEdges.keySet()));
    Search.route(pmap, state, pads.get(0), pads.get(1)); // warm up
    double spent = 0.0;
    int count = 0;
    int wire = 0;
    for (int i = 0; i < 600; i++) {
      List<Integer> ab = rng.sample(pads, 2);
      t = System.nanoTime();
      Search.Route route = Search.route(pmap, state, ab.get(0), ab.get(1));
      spent += (System.nanoTime() - t) / 1e9;
      count++;
      if (route != null && state.wirePath.size() < 250) {
        wire++;
        state.insert(wire, route.steps);
      }
    }
    rows.add(
        r(
            "search, " + board.pads.size() + " pads, " + state.wirePath.size() + " wires in place",
            "low milliseconds",
            String.format(Locale.ROOT, "%.2f ms", 1000 * spent / count),
            spent / count < 0.01 ? "met" : "MISSED"));

    // 3. Phase 3 converges in tens of rounds, not hundreds; and end-to-end times on the real
    // boards.
    for (Map.Entry<String, Board> e : Run.suite().entrySet()) {
      if (Generators.syntheticSuite().containsKey(e.getKey())) {
        continue;
      }
      Options one = new Options();
      one.portfolio = 1;
      t = System.nanoTime();
      RoutingResult result = Router.routeBoard(e.getValue(), Router.args().options(one));
      RoutingResult.Stats s = result.stats;
      rows.add(
          r(
              "rip-up rounds, " + e.getKey(),
              "tens, not hundreds",
              String.valueOf(s.ripupRounds),
              s.ripupRounds < 100 ? "met" : "MISSED"));
      rows.add(
          r(
              "end to end, " + e.getKey() + ", single variant",
              "-",
              String.format(
                  Locale.ROOT,
                  "%.1f s (%d/%d, %d vias)",
                  (System.nanoTime() - t) / 1e9,
                  s.routed,
                  s.connections,
                  s.vias),
              "-"));
      t = System.nanoTime();
      result = Router.routeBoard(e.getValue());
      s = result.stats;
      rows.add(
          r(
              "end to end, " + e.getKey() + ", raced variants",
              "-",
              String.format(
                  Locale.ROOT,
                  "%.1f s (%d/%d, %d vias)",
                  (System.nanoTime() - t) / 1e9,
                  s.routed,
                  s.connections,
                  s.vias),
              "-"));
    }
    return rows;
  }

  public static void main(String[] argv) throws IOException {
    List<String> lines = new ArrayList<>();
    lines.add("| measurement | target (section 16) | measured | |");
    lines.add("|---|---|---|---|");
    for (String[] row : measure()) {
      lines.add("| " + String.join(" | ", row) + " |");
    }
    System.out.println(String.join("\n", lines));
  }
}
