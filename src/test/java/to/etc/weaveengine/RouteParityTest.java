package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.cli.Cli;
import to.etc.weaveengine.geom.Triangulate;
import to.etc.weaveengine.realize.Drc;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * A real board routed by the command line as the Python routes it (tools/dump_route.py): the board
 * read and its rules set by the same arguments, each layer's map built from the Python's
 * triangulation (Tinfour's differs where four points are on a circle, see PORTING.md), and then the
 * whole of {@code route_board}, with its raced variants. The routing must be the Python's: the same
 * wires on the same layers through the same points, the same vias, the same numbers.
 *
 * <p>Fixtures: {@code src/test/resources/parity/route_<board>[_<n>w].json}, made with
 *
 * <pre>
 * PYTHONPATH=../WeaveEngine ../WeaveEngine/.venv/bin/python tools/dump_route.py \
 *     src/test/resources/parity/route_word_of_ram.json "boards/Word of RAM.dsn" --workers 8
 * </pre>
 */
@Tag("slow")
class RouteParityTest {
  static JsonObject fixture(String name) throws Exception {
    return JsonParser.parseString(
            Files.readString(Path.of("src/test/resources/parity", name + ".json")))
        .getAsJsonObject();
  }

  /** The maps of {@code board} built from the Python's triangulation in {@code maps}. */
  static Router.MapBuilder fromPython(Board board, JsonArray maps) {
    return (b, i) -> {
      // (narrowing a net would build the maps of another board: not on these boards)
      assertSame(board, b, "a map of another board than the one the triangulation is for");
      JsonObject w = maps.get(i).getAsJsonObject();
      JsonArray wt = w.getAsJsonArray("tris");
      int[][] tris = new int[wt.size()][];
      for (int t = 0; t < tris.length; t++) {
        JsonArray r = wt.get(t).getAsJsonArray();
        tris[t] = new int[] {r.get(0).getAsInt(), r.get(1).getAsInt(), r.get(2).getAsInt()};
      }
      JsonArray wv = w.getAsJsonArray("verts");
      double[][] verts = new double[wv.size()][];
      for (int v = 0; v < verts.length; v++) {
        JsonArray p = wv.get(v).getAsJsonArray();
        verts[v] = new double[] {p.get(0).getAsDouble(), p.get(1).getAsDouble()};
      }
      return PlanarMap.build(b, i, fs -> Triangulate.fromKept(fs, verts, tris, 1e-7));
    };
  }

  /**
   * Routes the board as the fixture's command line says, on the Python's maps; {@code workers}, if
   * not null, with that many threads instead, racing as many variants as the command line's workers
   * make (with fewer workers there would be fewer variants).
   */
  static RoutingResult route(JsonObject want, Integer workers) throws Exception {
    List<String> argv = new ArrayList<>();
    for (JsonElement a : want.getAsJsonArray("argv")) {
      argv.add(a.getAsString());
    }
    Cli.Args args = Cli.parse(argv);
    Cli.Prepared p = Cli.prepare(args, new PrintStream(OutputStream.nullOutputStream()));
    Board board = p.design().board;
    if (workers != null && p.options().portfolio <= 0) {
      int was = args.workers != null ? args.workers : Parallel.cpuCount();
      p.options().portfolio = Math.max(1, Math.min(Router.VARIANTS.length, was));
    }
    return Router.routeBoard(
        board,
        Router.args()
            .options(p.options())
            .seed(args.seed)
            .workers(workers != null ? workers : args.workers)
            .maps(fromPython(board, want.getAsJsonArray("maps"))));
  }

  static void assertSameRouting(JsonObject want, RoutingResult got) {
    JsonObject s = want.getAsJsonObject("stats");
    assertEquals(s.get("connections").getAsInt(), got.stats.connections);
    assertEquals(s.get("routed").getAsInt(), got.stats.routed, "routed");
    assertEquals(s.get("vias").getAsInt(), got.stats.vias, "vias");
    assertEquals(s.get("ripup_rounds").getAsInt(), got.stats.ripupRounds, "rip-up rounds");
    assertEquals(s.get("via_sites").getAsInt(), got.stats.viaSites, "via sites");
    assertEquals(s.get("corners_rounded").getAsInt(), got.stats.cornersRounded, "corners rounded");
    assertEquals(s.get("triangles").getAsInt(), got.stats.triangles);
    assertEquals(s.get("edges").getAsInt(), got.stats.edges);
    Map<Integer, Integer> wantLayer = new TreeMap<>();
    for (JsonElement e : want.getAsJsonArray("wire_layer")) {
      wantLayer.put(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsInt());
    }
    assertEquals(wantLayer, new TreeMap<>(got.wireLayer), "the layer of every wire");
    Map<Integer, Integer> wantNet = new TreeMap<>();
    for (JsonElement e : want.getAsJsonArray("wire_net")) {
      wantNet.put(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsInt());
    }
    Map<Integer, Integer> gotNet = new TreeMap<>();
    for (int w : got.polylines.keySet()) {
      gotNet.put(w, got.wireNet.get(w));
    }
    assertEquals(wantNet, gotNet, "the net of every wire");
    List<Integer> unrouted = new ArrayList<>();
    for (JsonElement e : want.getAsJsonArray("unrouted")) {
      unrouted.add(e.getAsInt());
    }
    assertEquals(unrouted, got.unrouted, "what is open");
    // Every wire through the same points (realised coordinates differ in the last bit: JTS, GEOS).
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    for (JsonElement e : want.getAsJsonArray("lines")) {
      JsonArray row = e.getAsJsonArray();
      List<double[]> pts = new ArrayList<>();
      for (JsonElement p : row.get(1).getAsJsonArray()) {
        pts.add(
            new double[] {
              p.getAsJsonArray().get(0).getAsDouble(), p.getAsJsonArray().get(1).getAsDouble()
            });
      }
      lines.put(row.get(0).getAsInt(), pts);
    }
    assertEquals(lines.keySet(), new TreeMap<>(got.polylines).keySet(), "the wires drawn");
    // (A fanout stub into a plane on its own layer ends at the nearest point of the plane's fill
    // shrunk by half a trace: that fill's edges round foreign copper are buffered arcs, whose
    // vertices JTS places up to a few tenths of a micrometre from where GEOS does.)
    double worst = 0.0;
    double worstStub = 0.0;
    for (var e : lines.entrySet()) {
      List<double[]> g = got.polylines.get(e.getKey());
      assertEquals(e.getValue().size(), g.size(), "points of wire " + e.getKey());
      boolean stub = !got.connections.containsKey(e.getKey());
      for (int i = 0; i < g.size(); i++) {
        double d =
            Math.max(
                Math.abs(g.get(i)[0] - e.getValue().get(i)[0]),
                Math.abs(g.get(i)[1] - e.getValue().get(i)[1]));
        if (stub) {
          worstStub = Math.max(worstStub, d);
        } else {
          worst = Math.max(worst, d);
        }
      }
    }
    assertTrue(worst < 1e-6, "points differ by " + worst);
    assertTrue(worstStub < 1e-3, "points of fanout stubs differ by " + worstStub);
    JsonArray vias = want.getAsJsonArray("vias");
    assertEquals(vias.size(), got.vias.size());
    for (int i = 0; i < vias.size(); i++) {
      JsonArray v = vias.get(i).getAsJsonArray();
      Pad p = got.vias.get(i);
      assertEquals(v.get(0).getAsInt(), p.padId);
      assertEquals(v.get(1).getAsDouble(), p.centre()[0], 1e-6);
      assertEquals(v.get(2).getAsDouble(), p.centre()[1], 1e-6);
    }
    List<String> violations = new ArrayList<>();
    for (Drc.Violation v : got.violations) {
      List<Integer> ws = new ArrayList<>();
      for (int w : v.wires) {
        ws.add(w);
      }
      ws.sort(null);
      violations.add(v.kind + " " + ws);
    }
    violations.sort(null);
    List<String> wantViolations = new ArrayList<>();
    for (JsonElement e : want.getAsJsonArray("violations")) {
      wantViolations.add(e.getAsJsonArray().get(0).getAsString() + " " + e.getAsJsonArray().get(1));
    }
    wantViolations.replaceAll(t -> t.replace(",", ", "));
    assertEquals(wantViolations, violations);
    assertEquals(s.get("length").getAsDouble(), got.stats.length, 1e-6, "length");
    // (copper_length: JTS's buffer against GEOS's, to 4e-5 of it; see PORTING.md)
    assertEquals(
        s.get("copper").getAsDouble(), got.stats.copper, 4e-5 * got.stats.copper, "copper");
    assertEquals(
        want.get("teardrops").getAsInt(),
        got.teardrops.values().stream().mapToInt(List::size).sum(),
        "teardrops");
  }

  @ParameterizedTest
  @ValueSource(strings = {"route_word_of_ram", "route_blinksp1", "route_ulx3s", "route_alu"})
  void aRealBoardRoutesAsThePythonDoes(String name) throws Exception {
    JsonObject want = fixture(name);
    RoutingResult got = route(want, null);
    assertSameRouting(want, got);
    // And with one worker the same: the result does not depend on the number of threads.
    assertSameRouting(want, route(want, 1));
  }

  /**
   * RAM Selector Tree (400 connections, 110 vias; 4 minutes): once, with 8 threads. The fixture was
   * made with {@code WEAVEENGINE_STABLE_AIRWIRES=1}: the Python's numpy sorts two gates an airwire
   * crosses at exactly the same point in an order of its own (see PORTING.md).
   */
  @org.junit.jupiter.api.Test
  void ramSelectorTreeRoutesAsThePythonDoes() throws Exception {
    JsonObject want = fixture("route_ram_selector_tree");
    assertSameRouting(want, route(want, null));
  }
}
