package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import to.etc.rr.bench.Generators;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.io.Check;
import to.etc.rr.io.Design;
import to.etc.rr.io.Dsn;
import to.etc.rr.io.Ses;
import to.etc.rr.plan.Connection;
import to.etc.rr.plan.Diagnosis;
import to.etc.rr.plan.Fanout;
import to.etc.rr.plan.Layer;
import to.etc.rr.plan.Options;
import to.etc.rr.plan.Pairs;
import to.etc.rr.plan.PlanBoards;
import to.etc.rr.realize.Relax;
import to.etc.rr.realize.Teardrop;
import to.etc.rr.realize.Terminals;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Step;
import to.etc.rr.topo.TopoState;
import to.etc.rr.util.Num;

/**
 * The whole pipeline on synthetic boards.
 *
 * <p>Not here: the decomposition halves and the tests that need no router are in {@code
 * plan.ContextTest} (a via plan that does not fit leaves no trace, a connection lifted is put
 * back exactly); the corner left alone where an arc would break a rule is in {@code
 * realize.SmoothTest}, the teardrop fill met from a long pad's side in {@code
 * realize.TeardropTest}. The raced variants are threads, with no other way of starting them, and
 * of the kernels' self-check ({@link Accel}) there is only that it reports the kernels ready.
 */
class RouterTest {
  static Options options() {
    return new Options();
  }

  static Options plain() {
    Options o = new Options();
    o.portfolio = 1;
    return o;
  }

  static RoutingResult route(Board board) {
    return Router.routeBoard(board);
  }

  static RoutingResult route(Board board, Options options) {
    return Router.routeBoard(board, Router.args().options(options));
  }

  static RoutingResult route(Board board, Options options, Integer workers) {
    return Router.routeBoard(board, Router.args().options(options).workers(workers));
  }

  static Map<Integer, Pad> pads(Board board) {
    Map<Integer, Pad> out = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      out.put(p.padId, p);
    }
    return out;
  }

  static double dist(double[] a, double[] b) {
    return Geo.hypot(a[0] - b[0], a[1] - b[1]);
  }

  static List<double[]> pts(double[]... p) {
    return List.of(p);
  }

  /**
   * Independent oracle: no two traces on a layer intersect, clearances hold for each trace's
   * own width, every trace joins the pads of its connection.
   */
  static void assertClean(Board board0, RoutingResult result) {
    for (Layer layer : result.layers) {
      assertTrue(layer.state.checkInvariants());
      assertTrue(layer.state.overflowedGates().isEmpty());
    }
    assertTrue(result.violations.isEmpty(), () -> "violations: " + result.violations);
    Board board = result.board;
    Rules rules = board.rules;
    Map<Integer, Pad> pads = pads(board);
    Map<Integer, LineString> lines = new LinkedHashMap<>();
    Map<Integer, Double> half = new HashMap<>();
    for (var e : result.polylines.entrySet()) {
      lines.put(e.getKey(), Geo.line(e.getValue()));
      half.put(e.getKey(), rules.width(result.wireNet.get(e.getKey())) / 2.0);
    }
    List<Integer> ids = new ArrayList<>(lines.keySet());
    for (int i = 0; i < ids.size(); i++) {
      for (int j = i + 1; j < ids.size(); j++) {
        int a = ids.get(i);
        int b = ids.get(j);
        if (!result.wireLayer.get(a).equals(result.wireLayer.get(b))) {
          continue;
        }
        // traces of one net may touch and share a trunk
        if (!result.wireNet.get(a).equals(result.wireNet.get(b))) {
          assertFalse(lines.get(a).crosses(lines.get(b)), "wires " + a + " and " + b + " cross");
          assertTrue(
              lines.get(a).distance(lines.get(b))
                  >= rules.clearance + half.get(a) + half.get(b) - 1.1e-3,
              "wires " + a + " and " + b + " too close");
        }
      }
    }
    for (var e : lines.entrySet()) {
      int w = e.getKey();
      LineString line = e.getValue();
      int layer = result.wireLayer.get(w);
      for (Pad pad : board.padsOn(layer)) {
        if (pad.netId != result.wireNet.get(w)) {
          // (a round pad or via is its circle, as KiCad measures it; its polygon stands a little
          // outside the circle at its corners, and with Rules.atRule the router keeps off the circle)
          double[] c = pad.centre();
          double d =
              pad.radius != null
                  ? line.distance(to.etc.rr.geom.Geo.point(c[0], c[1])) - pad.radius
                  : line.distance(pad.shape);
          assertTrue(d >= rules.clearance + half.get(w) - 1.1e-3, "wire " + w + " to " + pad.name + ": " + d);
        }
      }
      for (Obstacle obs : board.obstaclesOn(layer)) {
        assertTrue(line.distance(obs.shape) >= rules.clearance + half.get(w) - 1.1e-3);
      }
      assertTrue(
          board.outline.getExteriorRing().distance(line) >= rules.clearance + half.get(w) - 1.1e-3);
      Connection conn = result.connections.get(w);
      if (conn == null) { // (a stub of a dog-bone or a fanout: no connection of its own)
        continue;
      }
      assertTrue(pads.get(conn.src).on(layer) && pads.get(conn.dst).on(layer));
      List<double[]> p = result.polylines.get(w);
      // (where a pad's centre lies in a keepout)
      Map<Integer, double[]> anchor = result.layers.get(layer).pmap.padAnchor;
      assertTrue(dist(p.get(0), anchor.getOrDefault(conn.src, pads.get(conn.src).centre())) < 1e-6);
      assertTrue(
          dist(p.get(p.size() - 1), anchor.getOrDefault(conn.dst, pads.get(conn.dst).centre()))
              < 1e-6);
    }
  }

  /** Every pad of the net is joined through traces and shared pads (vias included). */
  static boolean netIsConnected(RoutingResult result, int netId) {
    List<Integer> pads = new ArrayList<>();
    for (Pad p : result.board.pads) {
      if (p.netId == netId && !p.isVia) {
        pads.add(p.padId);
      }
    }
    Map<Integer, Integer> parent = new HashMap<>();
    java.util.function.IntUnaryOperator find =
        x0 -> {
          int x = x0;
          while (parent.computeIfAbsent(x, k -> k) != x) {
            x = parent.get(x);
          }
          return x;
        };
    for (int w : result.polylines.keySet()) {
      Connection conn = result.connections.get(w);
      if (conn.netId == netId) {
        parent.put(find.applyAsInt(conn.src), find.applyAsInt(conn.dst));
      }
    }
    Set<Integer> roots = new HashSet<>();
    for (int p : pads) {
      roots.add(find.applyAsInt(p));
    }
    return roots.size() == 1;
  }

  @Test
  void syntheticDemoBoardRoutesCompletely() {
    Board board = TestBoards.demoBoard();
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && result.stats.completion == 1.0);
    assertClean(board, result);
    assertTrue(1.0 <= result.stats.lengthRatio && result.stats.lengthRatio < 1.6);
  }

  static Stream<Board> solvableBoards() {
    return Stream.of(
        Generators.randomGrid(6, 6, 10, 1, true),
        Generators.randomGrid(8, 8, 16, 2, true),
        Generators.channel(6, 8));
  }

  @ParameterizedTest
  @MethodSource("solvableBoards")
  void solvableBoardsComplete(Board board) {
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    assertClean(board, result);
  }

  static Stream<Options> configurations() {
    Options greedy = new Options();
    greedy.globalSelection = false;
    greedy.regretOrder = false;
    greedy.lookahead = false;
    greedy.demand = false;
    greedy.ripup = false;
    Options noLook = new Options();
    noLook.lookahead = false;
    Options noDemand = new Options();
    noDemand.demand = false;
    Options noRipup = new Options();
    noRipup.ripup = false;
    return Stream.of(new Options(), greedy, noLook, noDemand, noRipup);
  }

  @ParameterizedTest
  @MethodSource("configurations")
  void everyConfigurationGivesACleanResult(Options options) {
    Board board = Generators.randomGrid(6, 6, 8, 3, false);
    RoutingResult result = route(board, options);
    assertClean(board, result);
    assertEquals(result.stats.connections, result.stats.routed + result.unrouted.size());
  }

  /** A pad fenced in by a keepout ring cannot be reached on one layer. */
  @Test
  void unroutableConnectionIsReportedNotForced() {
    Board board = Board.rectangle(20, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 10, 10, 0.5, 0));
    board.pads.add(Pad.circle(1, 3, 3, 0.5, 0));
    double[][][] boxes = {
      {{7, 7}, {13, 7}, {13, 8}, {7, 8}},
      {{7, 12}, {13, 12}, {13, 13}, {7, 13}},
      {{7, 7}, {8, 7}, {8, 13}, {7, 13}},
      {{12, 7}, {13, 7}, {13, 13}, {12, 13}}
    };
    for (double[][] box : boxes) {
      board.addKeepout(List.of(box), null);
    }
    RoutingResult result = route(board);
    assertEquals(List.of(1), result.unrouted);
    assertTrue(result.polylines.isEmpty());
    // and it says why (plan.Diagnosis): no way at all, nothing of the router's own in the way
    assertEquals(1, result.why.size());
    Diagnosis.Open why = result.why.get(0);
    assertEquals(1, why.wire());
    assertEquals(Diagnosis.Cause.WALLED, why.cause());
    assertTrue(why.blockers().stream().noneMatch(b -> b.kind().own()));
  }

  /**
   * A wall with a gap that holds one trace, and two connections that must pass it: one is routed,
   * and the other says why it is open ({@link Diagnosis}): no room in the gap, which lies between
   * two pieces of the board's own, and the routed trace on it, which is the router's and could give
   * way.
   */
  @Test
  void anOpenConnectionSaysWhatIsInItsWay() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 5, 8, 0.5, 0));
    board.pads.add(Pad.circle(1, 25, 8, 0.5, 0));
    board.pads.add(Pad.circle(2, 5, 12, 0.5, 1));
    board.pads.add(Pad.circle(3, 25, 12, 0.5, 1));
    board.addKeepout(
        pts(new double[] {14.5, 0}, new double[] {15.5, 0}, new double[] {15.5, 9.6}, new double[] {14.5, 9.6}),
        null);
    board.addKeepout(
        pts(new double[] {14.5, 10.4}, new double[] {15.5, 10.4}, new double[] {15.5, 20}, new double[] {14.5, 20}),
        null);
    RoutingResult result = route(board);
    assertEquals(1, result.unrouted.size());
    assertEquals(1, result.stats.routed);
    assertEquals(1, result.why.size());
    Diagnosis.Open why = result.why.get(0);
    assertEquals((int) result.unrouted.get(0), why.wire());
    assertEquals(Diagnosis.Cause.CHANNEL, why.cause());
    assertFalse(why.tight().isEmpty());
    int routed = result.wireNet.keySet().iterator().next();
    boolean gap = false;
    for (Diagnosis.Tight t : why.tight()) {
      gap |=
          Math.abs(t.x() - 15) < 0.6
              && Math.abs(t.y() - 10) < 0.5
              && t.a().kind() == Diagnosis.Kind.COPPER
              && t.b().kind() == Diagnosis.Kind.COPPER
              && t.wires().equals(List.of(routed))
              && t.room() < t.need();
    }
    assertTrue(gap, () -> "tight places " + why.tight());
    Diagnosis.Blocker first = why.blockers().get(0);
    assertEquals(Diagnosis.Kind.WIRE, first.kind());
    assertEquals(routed, first.id());
    assertTrue(first.kind().own());
    // in words, by the part in the way: here no part, so by the pad it starts at
    List<String> said = to.etc.rr.cli.Cli.whyNotes(result.why, result.board);
    assertEquals(1, said.size());
    assertTrue(said.get(0).contains("1 connection open, 1 with no room in a gap"), said.get(0));
    assertTrue(said.get(0).contains("In the way: traces of "), said.get(0));
    // a board with nothing open has nothing to say
    assertTrue(route(twoLayerWallBoard()).why.isEmpty());
  }

  /** The routing half (the decomposition is in plan.ContextTest). */
  @Test
  void multiPinNetUsesASpanningTree() {
    Board board = Board.rectangle(30, 30, new Rules(0.2, 0.2), null);
    double[][] at = {{5, 5}, {25, 5}, {25, 25}, {5, 25}, {15, 15}};
    for (int i = 0; i < at.length; i++) {
      board.pads.add(Pad.circle(i, at[i][0], at[i][1], 0.6, 0));
    }
    board.pads.add(Pad.circle(5, 15, 5, 0.6, 1));
    board.pads.add(Pad.circle(6, 15, 25, 0.6, 1));
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    assertClean(board, result);
  }

  /**
   * Regression: putting a wire back after a failed refinement must use its present slots, not the
   * ones recorded when it was first inserted.
   */
  @Test
  void refinementKeepsTheTopologyValid() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    RoutingResult result =
        Router.routeBoard(board, Router.args().drcRounds(0).dropViolators(false));
    for (Layer layer : result.layers) {
      assertEquals(List.of(), layer.state.invariantErrors());
    }
    assertTrue(result.violations.stream().noneMatch(v -> v.kind.equals("crossing")));
  }

  @Test
  void wideNetClassKeepsItsOwnClearance() {
    Board board = Generators.randomGrid(6, 6, 8, 3, false);
    List<Integer> nets = new ArrayList<>(new java.util.TreeSet<>(board.nets().keySet()));
    board.rules.netWidth.put(nets.get(0), 0.5);
    board.rules.netWidth.put(nets.get(1), 0.5);
    RoutingResult result = route(board);
    assertTrue(result.stats.routed >= 6);
    assertClean(board, result); // checks every trace with its own width
  }

  /** Front-only (surface-mount) pads either side of a front-layer wall: each net needs two vias. */
  static Board twoLayerWallBoard() {
    Set<Integer> front = Set.of(0);
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    double[] ys = {5, 10, 15};
    for (int i = 0; i < 3; i++) {
      board.pads.add(Pad.rect(i, 5, ys[i], 1.2, 0.8, i, 0.0, "", front));
      board.pads.add(Pad.rect(10 + i, 25, ys[i], 1.2, 0.8, i, 0.0, "", front));
    }
    board.addKeepout(
        pts(
            new double[] {14.5, 0},
            new double[] {15.5, 0},
            new double[] {15.5, 20},
            new double[] {14.5, 20}),
        front);
    return board;
  }

  /**
   * Two differential pairs with front-only pads either side of a front-layer wall, so that each
   * net needs two vias: TX with its two nets alike, CLK with its negative net 5 mm shorter. TX has
   * no skew limit, CLK one of 0.5 mm.
   */
  static Board twoPairBoard() {
    Set<Integer> front = Set.of(0);
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    String[] names = {"/a/TX_P", "/a/TX_N", "CLK+", "CLK-"};
    double[] ys = {4, 7, 13, 16};
    for (int i = 0; i < 4; i++) {
      board.netNames.put(i, names[i]);
      board.pads.add(Pad.rect(i, 5, ys[i], 1.2, 0.8, i, 0.0, "", front));
      board.pads.add(Pad.rect(10 + i, i == 3 ? 20 : 25, ys[i], 1.2, 0.8, i, 0.0, "", front));
    }
    board.addKeepout(
        pts(
            new double[] {14.5, 0},
            new double[] {15.5, 0},
            new double[] {15.5, 20},
            new double[] {14.5, 20}),
        front);
    board.pairs = new ArrayList<>(Pair.named(board.netNames));
    Pair clk = board.pairs.get(1);
    board.pairs.set(1, new Pair(clk.name(), clk.p(), clk.n(), 0.2, 0.2, 0.5, Map.of()));
    return board;
  }

  /**
   * The pairs of a board are reported on after the routing ({@link Pairs}): for each net of each
   * pair whether it is routed, the length of its traces, its layers and its vias, and the
   * difference of the two lengths against the pair's skew limit. The routing itself is that of
   * four single nets.
   */
  @Test
  void theDifferentialPairsAreReportedOn() {
    Board board = twoPairBoard();
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertClean(board, result);
    assertEquals(2, result.pairs.size());
    assertEquals(List.of("/a/TX", "CLK"), result.pairs.stream().map(r -> r.pair().name()).toList());
    assertEquals(result.pairs, result.summary().pairs);
    for (Pairs.Report r : result.pairs) {
      assertTrue(r.routed());
      for (Pairs.Half h : List.of(r.p(), r.n())) {
        double length = 0.0;
        for (var e : new TreeMap<>(result.polylines).entrySet()) {
          if (result.wireNet.get(e.getKey()) == h.net()) {
            length += Relax.polylineLength(e.getValue());
          }
        }
        assertEquals(length, h.length(), 1e-9);
        assertEquals(List.of(0, 1), h.layers());
        assertEquals(2, h.vias());
        assertEquals(2, result.vias.stream().filter(v -> v.netId == h.net()).count());
      }
    }
    Pairs.Report tx = result.pairs.get(0);
    Pairs.Report clk = result.pairs.get(1);
    assertEquals(
        List.of(0, 1, 2, 3), List.of(tx.p().net(), tx.n().net(), clk.p().net(), clk.n().net()));
    assertTrue(tx.p().length() >= 20.0 && tx.n().length() >= 20.0);
    assertTrue(tx.pair().skewDefault()); // (no limit is known: the default stands for it)
    assertEquals(tx.differ() > Pair.DEFAULT_SKEW + 1e-9, tx.over());
    assertTrue(clk.p().length() >= 20.0 && clk.n().length() < 19.0);
    assertTrue(clk.differ() > 1.0 && clk.over());
    String said = to.etc.rr.cli.Cli.pairNote(clk, result.board);
    assertTrue(
        said.startsWith("CLK: P " + Num.fixed(clk.p().length(), 3) + " mm on F.Cu and B.Cu, 2 vias; N ")
            && said.contains(
                "lengths differ by " + Num.fixed(clk.differ(), 3) + " mm, OVER the limit of 0.5; coupled "),
        said);
    said = to.etc.rr.cli.Cli.pairNote(tx, result.board);
    assertTrue(
        said.contains(
            "lengths differ by "
                + Num.fixed(tx.differ(), 3)
                + " mm"
                + (tx.over() ? ", OVER the limit of 0.13 (the default)" : " (limit 0.13, the default)")
                + "; coupled "),
        said);
    // The same routing as without the pairs: they are a report.
    Board single = twoPairBoard();
    single.pairs = new ArrayList<>();
    RoutingResult alone = route(single);
    assertTrue(alone.pairs.isEmpty());
    assertEquals(result.polylines.keySet(), alone.polylines.keySet());
    for (int w : result.polylines.keySet()) {
      assertEquals(
          Geo.line(result.polylines.get(w)).toText(), Geo.line(alone.polylines.get(w)).toText());
    }
    // Without vias nothing passes the wall: both nets of both pairs are open, and no length is
    // held against a limit.
    Options noVias = new Options();
    noVias.vias = false;
    RoutingResult open = route(twoPairBoard(), noVias);
    assertEquals(2, open.pairs.size());
    for (Pairs.Report r : open.pairs) {
      assertFalse(r.routed() || r.over() || r.p().routed() || r.n().routed());
      assertEquals(0.0, r.p().length() + r.n().length(), 0.0);
      assertEquals(
          r.pair().name() + ": P OPEN, no trace; N OPEN, no trace; not routed in full",
          to.etc.rr.cli.Cli.pairNote(r, open.board));
    }
  }

  @Test
  void viasCarryConnectionsUnderAWall() {
    Board board = twoLayerWallBoard();
    Options noVias = new Options();
    noVias.vias = false;
    assertEquals(0, route(board, noVias).stats.routed);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && result.stats.routed == 3);
    assertEquals(6, result.vias.size());
    assertEquals(6, board.pads.size()); // the input board is not modified
    assertEquals(Map.of("F.Cu", 6, "B.Cu", 3), result.stats.wiresPerLayer);
    for (int n = 0; n < 3; n++) {
      assertTrue(netIsConnected(result, n));
    }
    assertClean(board, result);
    // A via keeps its copper clear of everything foreign on both layers, and of the board edge.
    Rules rules = board.rules;
    for (Pad via : result.vias) {
      for (Pad other : result.board.pads) {
        if (other.netId != via.netId) {
          assertTrue(via.shape.distance(other.shape) >= rules.clearance - 1e-6);
        }
      }
      assertTrue(via.shape.distance(board.obstacles.get(0).shape) >= rules.clearance - 1e-6);
      assertTrue(board.outline.getExteriorRing().distance(via.shape) >= rules.clearance - 1e-6);
    }
  }

  /**
   * A layer the board declares as a power plane takes no trace: the connections under the wall go
   * on to the back, through the plane's layer. With the option off it is routed on as any layer.
   */
  @Test
  void aPowerLayerTakesNoTrace() {
    Board wall = twoLayerWallBoard();
    Board board = Board.rectangle(30, 20, wall.rules, List.of("F.Cu", "PWR", "B.Cu"));
    board.pads.addAll(wall.pads);
    board.obstacles.addAll(wall.obstacles);
    board.powerLayers.add(1);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && result.stats.routed == 3);
    assertEquals(6, result.vias.size());
    assertEquals(Map.of("F.Cu", 6, "PWR", 0, "B.Cu", 3), result.stats.wiresPerLayer);
    assertClean(board, result);
    assertEquals(Set.of(1), board.powerLayers); // the input board is not modified

    // Nothing but the front and a power plane: no way under the wall, unless traces may use it.
    Board two = Board.rectangle(30, 20, wall.rules, List.of("F.Cu", "PWR"));
    two.pads.addAll(wall.pads);
    two.obstacles.addAll(wall.obstacles);
    two.powerLayers.add(1);
    assertEquals(0, route(two).stats.routed);
    Options onPlanes = new Options();
    onPlanes.planes = false;
    RoutingResult routed = route(two, onPlanes);
    assertEquals(3, routed.stats.routed);
    assertEquals(Map.of("F.Cu", 6, "PWR", 3), routed.stats.wiresPerLayer);
    assertEquals(Set.of(1), two.powerLayers);
  }

  /**
   * An area that forbids vias and lets traces through, over the middle of the wall board: the
   * vias stand outside it, the traces on the back cross it. The check of the written session
   * counts vias in such an area.
   */
  @Test
  void routedViasStayOutOfAnAreaThatForbidsVias(@TempDir Path tmp) throws Exception {
    Board free = twoLayerWallBoard();
    Board board = twoLayerWallBoard();
    board.addViaKeepout(
        pts(new double[] {9, 0}, new double[] {21, 0}, new double[] {21, 20}, new double[] {9, 20}));
    Geometry area = board.viaKeepouts.get(0);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && result.stats.routed == 3);
    assertEquals(6, result.vias.size());
    for (Pad via : result.vias) {
      assertFalse(via.shape.intersects(area), () -> "via at " + via.centre()[0]);
    }
    assertClean(board, result);
    String out = tmp.resolve("novias.ses").toString();
    Ses.writeSes(design("novias", board), result, out);
    Check.Measured m = Check.measure(design("novias", board), out);
    assertEquals(0, m.viasInKeepout);
    assertTrue(m.ok());

    // Without the area the vias go beside the wall, inside it; the check says so.
    RoutingResult before = route(free);
    long inside = before.vias.stream().filter(v -> v.shape.intersects(area)).count();
    assertTrue(inside > 0);
    String was = tmp.resolve("free.ses").toString();
    Ses.writeSes(design("free", free), before, was);
    Check.Measured bad = Check.measure(design("free", board), was);
    assertEquals(inside, bad.viasInKeepout);
    assertFalse(bad.ok());
  }

  /**
   * The check of a written session measures its vias too, and not against other vias only: one
   * too near a pad of another net, in a keepout that forbids vias as well as traces, too near the
   * edge, or off the board fails it. The wall board's own routing passes; the same session held
   * against a board with such a pad, keepout or edge where a via stands does not.
   */
  @Test
  void theCheckMeasuresViasAgainstPadsKeepoutsAndTheEdge(@TempDir Path tmp) throws Exception {
    Board board = twoLayerWallBoard();
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && !result.vias.isEmpty());
    String ses = tmp.resolve("wall.ses").toString();
    Ses.writeSes(design("wall", board), result, ses);
    Check.Measured m = Check.measure(design("wall", board), ses);
    assertTrue(m.ok());
    assertTrue(m.viaToPad >= 0.2 - 1.1e-3 && m.viaToEdge >= 0.2 - 1.1e-3 && m.outside == 0, m.viaToPad + " " + m.viaToEdge);
    Pad via = result.vias.get(0);
    for (Pad v : result.vias) {
      if (v.centre()[0] > via.centre()[0]) {
        via = v; // (the one furthest right: the edge is set beside it below)
      }
    }
    double x = via.centre()[0];
    double y = via.centre()[1];
    double r = via.radius;

    // a pad of another net on the back, its edge 0.05 from the via's copper
    Board pad = twoLayerWallBoard();
    pad.pads.add(Pad.circle(20, x + r + 0.05 + 0.3, y, 0.3, 7, "", Set.of(1), false));
    Check.Measured near = Check.measure(design("wall", pad), ses);
    assertEquals(0.05, near.viaToPad, 2e-3);
    assertFalse(near.ok());
    assertTrue(Check.viasSaid(near).contains("from a pad or copper of another net (rule 0.2)"), Check.viasSaid(near));
    // (a pad of the via's own net there is no matter)
    Board own = twoLayerWallBoard();
    own.pads.add(Pad.circle(20, x + r + 0.05 + 0.3, y, 0.3, via.netId, "", Set.of(1), false));
    assertTrue(Check.measure(design("wall", own), ses).ok());

    // a keepout on the back over the via: no copper in it; one that forbids traces only lets a via stand
    Board keep = twoLayerWallBoard();
    keep.addKeepout(pts(new double[] {x - 0.1, y - 0.1}, new double[] {x + 0.1, y - 0.1}, new double[] {x + 0.1, y + 0.1}, new double[] {x - 0.1, y + 0.1}), Set.of(1));
    Check.Measured in = Check.measure(design("wall", keep), ses);
    assertEquals(-r, in.viaToKeepout, 1e-4);
    assertFalse(in.ok());
    keep.obstacles.get(keep.obstacles.size() - 1).tracesOnly = true;
    assertEquals(m.viaToKeepout, Check.measure(design("wall", keep), ses).viaToKeepout, 1e-9); // (as without it)

    // the board's edge 0.1 from the via's copper, and then a board the via is not on at all
    Board edge = twoLayerWallBoard();
    Board narrow = Board.rectangle(x + r + 0.1, 20, edge.rules, edge.layers);
    narrow.pads.addAll(edge.pads);
    Check.Measured cut = Check.measure(design("wall", narrow), ses);
    assertEquals(0.1, cut.viaToEdge, 1e-4); // (the session rounds to 0.1 um)
    assertTrue(cut.outside > 0); // (the traces that go on to the pads beyond)
    assertFalse(cut.ok());
    Board off = Board.rectangle(x - r - 0.5, 20, edge.rules, edge.layers);
    off.pads.addAll(edge.pads);
    Check.Measured gone = Check.measure(design("wall", off), ses);
    assertTrue(gone.outside > 0); // (its distance to the edge's lines alone would pass)
    assertTrue(Check.viasSaid(gone).contains("off the board"), Check.viasSaid(gone));
    assertFalse(gone.ok());
  }

  /** A through-hole pad is on a power plane's layer too, but no trace reaches it there. */
  @Test
  void throughHolePadsAreNotJoinedOnAPowerLayer() {
    Board board = Board.rectangle(20, 20, new Rules(0.2, 0.2), List.of("F.Cu", "GND"));
    int[][] p = {{0, 4, 4, 0}, {1, 16, 16, 0}, {2, 4, 16, 1}, {3, 16, 4, 1}};
    for (int[] q : p) {
      board.pads.add(Pad.circle(q[0], q[1], q[2], 0.6, q[3]));
    }
    board.powerLayers.add(1);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(Map.of("F.Cu", 2, "GND", 0), result.stats.wiresPerLayer);
    assertClean(board, result);
  }

  /** Two nets that cross: one layer cannot hold both straight, two layers can. */
  @Test
  void throughHolePadsLetConnectionsChangeLayerWithoutVias() {
    Board board = Board.rectangle(20, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    int[][] p = {{0, 4, 4, 0}, {1, 16, 16, 0}, {2, 4, 16, 1}, {3, 16, 4, 1}};
    for (int[] q : p) {
      board.pads.add(Pad.circle(q[0], q[1], q[2], 0.6, q[3]));
    }
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && result.vias.isEmpty());
    assertEquals(List.of(0, 1), result.wireLayer.values().stream().sorted().toList());
    assertTrue(result.stats.lengthRatio < 1.01);
    assertClean(board, result);
  }

  /**
   * Largest change of direction (degrees) the trace makes within {@code ring} of where it starts.
   */
  static double turnAtPad(List<double[]> line, double ring) {
    double worst = 0.0;
    for (int i = 0; i + 2 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      double[] c = line.get(i + 2);
      if (dist(line.get(0), b) > ring) {
        break;
      }
      double h1 = Math.atan2(b[1] - a[1], b[0] - a[0]);
      double h2 = Math.atan2(c[1] - b[1], c[0] - b[0]);
      worst =
          Math.max(
              worst, Math.abs(Math.toDegrees(Num.floorMod(h2 - h1 + Math.PI, 2 * Math.PI) - Math.PI)));
    }
    return worst;
  }

  static Stream<Supplier<Board>> kinkBoards() {
    return Stream.of(TestBoards::demoBoard, () -> Generators.randomGrid(6, 6, 10, 1, true));
  }

  /**
   * A trace runs straight out of the pad centre: it does not turn where it crosses the pad's
   * keep-off ring.
   */
  @ParameterizedTest
  @MethodSource("kinkBoards")
  void traceLeavesARoundPadWithoutAKink(Supplier<Board> make) {
    Board board = make.get();
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    Rules rules = board.rules;
    Map<Integer, Pad> pads = pads(board);
    for (var e : result.polylines.entrySet()) {
      Connection conn = result.connections.get(e.getKey());
      List<double[]> line = e.getValue();
      List<double[]> back = new ArrayList<>(line);
      java.util.Collections.reverse(back);
      for (Object[] end : new Object[][] {{conn.src, line}, {conn.dst, back}}) {
        Pad pad = pads.get((Integer) end[0]);
        double ring = 1.2 * (pad.radius / Math.cos(Math.PI / 16) + rules.inflation());
        @SuppressWarnings("unchecked")
        List<double[]> pts = (List<double[]>) end[1];
        assertTrue(turnAtPad(pts, ring) < 6.0, "wire " + e.getKey() + " turns at pad " + end[0]);
      }
    }
    assertClean(board, result);
  }

  @Test
  void hoppingATraceEndRoundItsPadKeepsTheTopology() {
    Board board = TestBoards.demoBoard();
    Options o = new Options();
    o.teardrops = false;
    RoutingResult result = route(board, o);
    TopoState state = result.state();
    List<Step> steps = state.wirePath.get(1);
    assertEquals(steps, Terminals.reversedSteps(Terminals.reversedSteps(steps)));
    // Push every end round both corners of its pad edge as far as it will go.
    int moves = 0;
    for (int wire : new ArrayList<>(state.wirePath.keySet())) {
      for (boolean atStart : new boolean[] {true, false}) {
        for (int side = 0; side < 2; side++) {
          for (int k = 0; k < 20; k++) {
            List<Step> path = state.wirePath.get(wire);
            int edge = atStart ? path.get(0).edge() : path.get(path.size() - 1).edge();
            if (!Terminals.hop(state, wire, atStart, result.pmap().edgeV[2 * edge + side])) {
              break;
            }
            moves++;
            assertEquals(List.of(), state.invariantErrors());
          }
        }
      }
    }
    assertTrue(moves > 10);
    assertEquals(3, Relax.relax(state, board).size());
  }

  static int drops(RoutingResult r) {
    return r.teardrops.values().stream().mapToInt(List::size).sum();
  }

  static Geometry polygon(List<double[]> poly) {
    return Geo.polygon(poly.subList(0, 5));
  }

  @Test
  void teardropsOnRoundPads() {
    Board board = TestBoards.demoBoard();
    RoutingResult result = route(board);
    Map<Integer, Pad> pads = pads(board);
    assertEquals(6, drops(result)); // both ends of three traces
    for (var e : result.teardrops.entrySet()) {
      Connection conn = result.connections.get(e.getKey());
      LineString line = Geo.line(result.polylines.get(e.getKey()));
      for (List<double[]> poly : e.getValue()) {
        Geometry shape = polygon(poly);
        Pad a = pads.get(conn.src);
        Pad b = pads.get(conn.dst);
        Pad pad = dist(a.centre(), poly.get(0)) <= dist(b.centre(), poly.get(0)) ? a : b;
        assertTrue(java.util.Arrays.equals(poly.get(0), pad.centre()));
        double half = board.rules.width(conn.netId) / 2;
        double[] tip = Teardrop.tipOf(poly, half);
        // tangent to a circle of 90 % of the pad, but never wider than the limit
        double r = Math.min(Teardrop.WIDTH * pad.radius, Teardrop.MAX_WIDTH / 2);
        assertTrue(
            Math.abs(
                    dist(poly.get(1), poly.get(4))
                        - 2 * r * Math.sin(Math.acos(r / dist(pad.centre(), tip))))
                < 1e-6);
        assertTrue(dist(poly.get(1), poly.get(4)) <= Teardrop.MAX_WIDTH + 1e-9);
        // and no longer than the limit beyond the pad
        assertTrue(dist(pad.centre(), tip) - pad.radius <= Teardrop.MAX_LENGTH + 1e-6);
        // the sides touch the track's round end at the tip tangentially
        for (int[] sp : new int[][] {{2, 1}, {3, 4}}) {
          double[] side = poly.get(sp[0]);
          double[] padPt = poly.get(sp[1]);
          assertTrue(Math.abs(dist(side, tip) - half) < 1e-6);
          assertTrue(
              Math.abs(
                      (side[0] - tip[0]) * (padPt[0] - side[0])
                          + (side[1] - tip[1]) * (padPt[1] - side[1]))
                  < 1e-6);
        }
        assertTrue(line.distance(Geo.point(tip[0], tip[1])) < 1e-6);
        for (Pad other : board.pads) {
          if (other.netId != conn.netId) {
            assertTrue(shape.distance(other.shape) >= 1.5 * board.rules.clearance);
          }
        }
      }
    }
    Options o = new Options();
    o.teardrops = false;
    assertTrue(route(board, o).teardrops.isEmpty());
  }

  @Test
  void teardropSizeIsLimitedOnLargePads() {
    Board board = Board.rectangle(60, 30, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 12, 15, 6.0, 0)); // a 12 mm pad
    board.pads.add(Pad.rect(1, 48, 15, 10.0, 8.0, 0)); // and a 10 x 8 mm one
    RoutingResult result = route(board);
    List<List<double[]>> all = new ArrayList<>();
    result.teardrops.values().forEach(all::addAll);
    assertEquals(2, all.size());
    for (List<double[]> poly : all) {
      assertTrue(dist(poly.get(1), poly.get(4)) <= 2.0 + 1e-6); // default limit across
      assertTrue(
          polygon(poly).getArea() < 0.5 * 6.0 * 2.0 + 2.0 * 1.2); // nowhere near "half the board"
    }
    Options o = new Options();
    o.teardropMaxWidth = 4.0;
    o.teardropMaxLength = 3.0;
    RoutingResult wide = route(board, o);
    double most = 0;
    for (List<List<double[]>> d : wide.teardrops.values()) {
      for (List<double[]> poly : d) {
        most = Math.max(most, dist(poly.get(1), poly.get(4)));
      }
    }
    assertTrue(most > 3.0);
  }

  /**
   * A teardrop wants breathing room. Next to foreign copper it is shortened, then kept at the plain
   * clearance, then narrowed: a small one rather than none.
   */
  @Test
  void teardropIsMadeSmallerWhereItIsCramped() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 5, 10, 1.0, 0));
    board.pads.add(Pad.circle(1, 25, 10, 1.0, 0));
    RoutingResult open = route(board);
    assertEquals(2, drops(open));
    double roomy = 0;
    for (List<List<double[]>> d : open.teardrops.values()) {
      for (List<double[]> poly : d) {
        roomy = Math.max(roomy, polygon(poly).getArea());
      }
    }
    // a foreign pad just above the trace, right outside pad 0
    board.pads.add(Pad.circle(2, 6.6, 10.75, 0.3, 1));
    board.pads.add(Pad.circle(3, 6.6, 3, 0.3, 1));
    RoutingResult cramped = route(board);
    assertEquals(List.of(), cramped.unrouted);
    List<List<double[]>> nearPad0 = new ArrayList<>();
    for (List<List<double[]>> d : cramped.teardrops.values()) {
      for (List<double[]> poly : d) {
        if (dist(poly.get(0), new double[] {5, 10}) < 1e-6) {
          nearPad0.add(poly);
        }
      }
    }
    assertEquals(1, nearPad0.size());
    assertTrue(polygon(nearPad0.get(0)).getArea() < 0.8 * roomy);
    // What it adds to its pad keeps the clearance every trace keeps.
    Geometry added = Geo.difference(polygon(nearPad0.get(0)), board.pads.get(0).shape);
    assertTrue(added.distance(board.pads.get(2).shape) >= board.rules.clearance - 1e-6);
    assertClean(board, cramped);
    // Hemmed in from both sides it is smaller still, or left out; never nearer than the clearance.
    board.pads.add(Pad.circle(4, 6.6, 9.25, 0.3, 1));
    RoutingResult shut = route(board);
    for (var e : shut.teardrops.entrySet()) {
      for (List<double[]> poly : e.getValue()) {
        if (shut.wireNet.get(e.getKey()) == 0 && dist(poly.get(0), new double[] {5, 10}) < 1e-6) {
          Geometry add = Geo.difference(polygon(poly), board.pads.get(0).shape);
          for (int n : new int[] {2, 4}) {
            assertTrue(add.distance(board.pads.get(n).shape) >= board.rules.clearance - 1e-6);
          }
        }
      }
    }
    assertClean(board, shut);
  }

  /**
   * Two pads of a net close together. Two teardrops would reach past each other; each cut to half
   * the trace by itself, their ends cross and leave a notch either side. Made together they are an
   * hourglass: they meet in one line across the trace, as wide as the trace, and nowhere overlap.
   * (The pads are 0.7 apart, far enough for a trace to pass between them: nearer than 0.6 their
   * grown shapes meet and they are joined by a bridge, {@code Exits.bridgesMerged}, which is a plain
   * straight trace and gets no teardrops.)
   */
  @Test
  void teardropsOnAShortTraceMeetInOneLine() {
    Board board = Board.rectangle(12, 8, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 5.0, 5.0, 0.5, 0));
    board.pads.add(Pad.rect(1, 5.3, 3.3, 1.6, 1.0, 0));
    Options o = new Options();
    o.teardropMaxLength = 0.5;
    o.teardropMaxWidth = 1.0;
    RoutingResult result = route(board, o);
    assertEquals(List.of(), result.unrouted);
    assertEquals(1, result.teardrops.size());
    var only = result.teardrops.entrySet().iterator().next();
    int w = only.getKey();
    List<List<double[]>> drops = only.getValue();
    assertEquals(2, drops.size());
    Geometry one = polygon(drops.get(0));
    Geometry two = polygon(drops.get(1));
    assertTrue(one.isValid() && two.isValid());
    for (List<double[]> poly : drops) {
      double[] tip = Teardrop.tipOf(poly);
      for (Pad pad : board.pads) {
        assertFalse(pad.shape.contains(Geo.point(tip[0], tip[1])));
      }
    }
    // They share the line across the waist, which is as wide as the trace and square to it ...
    assertTrue(java.util.Arrays.equals(drops.get(0).get(2), drops.get(1).get(2)));
    assertTrue(java.util.Arrays.equals(drops.get(0).get(3), drops.get(1).get(3)));
    assertTrue(java.util.Arrays.equals(Teardrop.tipOf(drops.get(0)), Teardrop.tipOf(drops.get(1))));
    assertEquals(board.rules.traceWidth, dist(drops.get(0).get(2), drops.get(0).get(3)), 1e-6);
    double[] t0 = Teardrop.tipOf(drops.get(0));
    assertTrue(Geo.line(result.polylines.get(w)).distance(Geo.point(t0[0], t0[1])) < 1e-9);
    // ... and touch nowhere else: no overlap, and no gap between them beside the trace.
    assertTrue(Geo.intersection(one, two).getArea() < 1e-12);
    LineString waist = Geo.line(drops.get(0).get(2), drops.get(0).get(3));
    assertTrue(Geo.difference(Geo.intersection(one, two), Geo.buffer(waist, 1e-9)).isEmpty());
    // Each is wide at its own pad: an hourglass.
    for (List<double[]> poly : drops) {
      assertTrue(dist(poly.get(1), poly.get(4)) > 3 * board.rules.traceWidth);
    }
    // Written out as traces, they are filled and nothing reaches outside them.
    Geometry track = Geo.buffer(Geo.line(result.polylines.get(w)), 0.1);
    List<Geometry> tracks = new ArrayList<>();
    for (List<double[]> poly : drops) {
      for (Ses.Track t : Ses.teardropTracks(poly, board.rules.traceWidth)) {
        tracks.add(Geo.buffer(Geo.line(t.start(), t.end()), t.width() / 2.0));
      }
    }
    Geometry solid =
        Geo.union(List.of(one, two, board.pads.get(0).shape, board.pads.get(1).shape, track));
    Geometry grown = Geo.buffer(solid, 1e-5);
    for (Geometry t : tracks) {
      assertTrue(grown.contains(t));
    }
    List<Geometry> all = new ArrayList<>(tracks);
    all.addAll(List.of(board.pads.get(0).shape, board.pads.get(1).shape, track));
    assertTrue(Geo.union(all).getArea() > 0.999 * solid.getArea());
    assertClean(board, result);
  }

  static Board squarePadBoard(double width) {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), null);
    int[][] p = {{0, 5, 5, 0}, {1, 25, 8, 0}, {2, 5, 15, 1}, {3, 25, 13, 1}};
    for (int[] q : p) {
      board.pads.add(Pad.rect(q[0], q[1], q[2], 1.8, 1.8, q[3], q[0] == 3 ? 30 : 0, "", null));
    }
    if (width != 0.2) {
      board.rules.netWidth.put(1, width);
    }
    return board;
  }

  @Test
  void teardropsOnSquarePads() {
    Board board = squarePadBoard(0.2);
    RoutingResult result = route(board);
    Map<Integer, Pad> pads = pads(board);
    assertTrue(result.unrouted.isEmpty() && drops(result) == 4);
    for (var e : result.teardrops.entrySet()) {
      Connection conn = result.connections.get(e.getKey());
      LineString line = Geo.line(result.polylines.get(e.getKey()));
      for (List<double[]> poly : e.getValue()) {
        Pad a = pads.get(conn.src);
        Pad b = pads.get(conn.dst);
        Pad pad = dist(a.centre(), poly.get(0)) <= dist(b.centre(), poly.get(0)) ? a : b;
        Geometry shape = polygon(poly);
        double[] c = pad.centre();
        assertTrue(shape.isValid() && java.util.Arrays.equals(poly.get(0), c));
        // the pad end sits on two corners of the pad shrunk to 90 %, inside the pad's copper
        for (double[] corner : new double[][] {poly.get(1), poly.get(4)}) {
          assertTrue(pad.shape.contains(Geo.point(corner[0], corner[1])));
          // on a corner of the pad shrunk towards its centre (by 90 %, or more to respect the
          // width limit)
          List<Double> scales = new ArrayList<>();
          for (double[] xy : Geo.coords(pad.shape.getExteriorRing())) {
            double x = xy[0];
            double y = xy[1];
            if (Math.abs((corner[0] - c[0]) * (y - c[1]) - (corner[1] - c[1]) * (x - c[0])) < 1e-9
                && (corner[0] - c[0]) * (x - c[0]) + (corner[1] - c[1]) * (y - c[1]) > 0) {
              scales.add(dist(corner, c) / dist(xy, c));
            }
          }
          assertFalse(scales.isEmpty());
          assertTrue(
              scales.stream().mapToDouble(Double::doubleValue).max().getAsDouble() <= 0.9 + 1e-9);
        }
        assertTrue(dist(poly.get(1), poly.get(4)) <= 2.0 + 1e-6);
        assertTrue(dist(poly.get(1), poly.get(4)) > 1.0); // much wider than the trace at the pad
        // the narrow end is the trace itself, outside the pad
        double[] tip = Teardrop.tipOf(poly, 0.1);
        double across = dist(poly.get(2), poly.get(3));
        assertTrue(0.15 < across && across <= 0.2 + 1e-9);
        assertTrue(line.distance(Geo.point(tip[0], tip[1])) < 1e-6);
        assertFalse(pad.shape.contains(Geo.point(tip[0], tip[1])));
        // the trace runs down the middle of it
        double[] mid = {
          (poly.get(2)[0] + poly.get(3)[0]) / 2.0, (poly.get(2)[1] + poly.get(3)[1]) / 2.0
        };
        Geometry disc = Geo.buffer(Geo.point(c[0], c[1]), dist(c, mid) - 1e-3);
        assertTrue(Geo.buffer(shape, 1e-6).contains(Geo.intersection(line, disc)));
      }
    }
  }

  /**
   * A trace owes its own pad no clearance: it must not be pushed off line by the corners of its own
   * pad's keep-off ring (seen with wide traces).
   */
  @ParameterizedTest
  @ValueSource(doubles = {0.2, 0.6})
  void traceLeavesASquarePadWithoutAJolt(double width) {
    Board board = squarePadBoard(width);
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    for (var e : result.polylines.entrySet()) {
      // nothing else is in the way on this board: every trace is one straight segment
      assertEquals(2, e.getValue().size(), "wire " + e.getKey() + " bends");
    }
    assertClean(board, result);
  }

  static final Path RAM = Path.of("boards", "Word of RAM.dsn");

  /**
   * Sliding the vias never leaves the check worse. On blinkSP1, raced as the command line races it,
   * variant 6 of 8 came back from {@code Slide.slide} with three violations: a round that did not
   * help moved its vias back, but a via moved and moved back does not leave the map as it was, and
   * the traces realised differently. The race then kept it (nothing open) over clean variants.
   */
  @Test
  @Tag("slow")
  void slidingViasLeavesTheCheckClean(@TempDir Path tmp) throws Exception {
    java.io.PrintStream quiet = new java.io.PrintStream(java.io.OutputStream.nullOutputStream());
    to.etc.rr.cli.Cli.Outcome o =
        to.etc.rr.cli.Cli.route(
            to.etc.rr.cli.Cli.parse(
                List.of(
                    "boards/blinkSP1.dsn",
                    "-o",
                    tmp.resolve("blink.ses").toString(),
                    "--workers",
                    "4",
                    "--portfolio",
                    "8",
                    "--quiet")),
            quiet,
            quiet);
    for (Router.Raced r : o.result().stats.race) {
      assertEquals(0, r.key().violations(), "variant " + r.variant());
    }
    assertTrue(o.result().violations.isEmpty());
    assertTrue(o.measured().ok());
  }

  /** A real two-layer KiCad board: through-hole relays, two net classes. */
  @Test
  @Tag("slow")
  void wordOfRamBoard(@TempDir Path tmp) throws Exception {
    Design design = Dsn.readDsn(RAM.toString());
    Board board = design.board;
    assertEquals(128, board.pads.size());
    assertEquals(List.of("F.Cu", "B.Cu"), board.layers);
    Set<String> classes = new HashSet<>();
    for (int n : board.rules.netWidth.keySet()) {
      classes.add(design.netNames().get(n));
    }
    assertEquals(Set.of("+12V", "GND"), classes);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(85, result.stats.routed);
    assertEquals(85, result.stats.connections);
    for (int n : board.nets().keySet()) {
      assertTrue(netIsConnected(result, n));
    }
    assertClean(board, result);
    // both layers are used
    assertTrue(result.stats.wiresPerLayer.values().stream().mapToInt(i -> i).min().getAsInt() > 10);

    String out = tmp.resolve("ram.ses").toString();
    Ses.writeSes(design, result, out, false);
    List<Object> session = Dsn.parseSexpr(Files.readString(Path.of(out)));
    List<?> routes = child(session, "routes");
    List<?> network = child(routes, "network_out");
    List<List<?>> nets = new ArrayList<>();
    for (Object c : network) {
      if (c instanceof List<?> l) {
        nets.add(l);
      }
    }
    List<List<?>> wires = new ArrayList<>();
    for (List<?> n : nets) {
      for (Object w : n.subList(2, n.size())) {
        if (w instanceof List<?> l && l.get(0).equals("wire")) {
          wires.add((List<?>) l.get(1));
        }
      }
    }
    assertEquals(result.polylines.size(), wires.size());
    Set<Object> layers = new HashSet<>();
    for (List<?> w : wires) {
      layers.add(w.get(1));
    }
    assertEquals(Set.of("F.Cu", "B.Cu"), layers);
    List<?> gnd = nets.stream().filter(n -> n.get(1).equals("GND")).findFirst().orElseThrow();
    Set<Object> widths = new HashSet<>();
    for (Object w : gnd.subList(2, gnd.size())) {
      if (w instanceof List<?> l && l.get(0).equals("wire")) {
        widths.add(((List<?>) l.get(1)).get(2));
      }
    }
    assertEquals(Set.of("5000"), widths); // 0.5 mm at 0.1 um
  }

  static List<?> child(List<?> node, String name) {
    for (Object c : node) {
      if (c instanceof List<?> l && !l.isEmpty() && name.equals(l.get(0))) {
        return l;
      }
    }
    throw new AssertionError("no " + name);
  }

  static Options portfolio(int n) {
    Options o = new Options();
    o.portfolio = n;
    return o;
  }

  static List<String> polylineKeys(RoutingResult r) {
    List<String> out = new ArrayList<>();
    for (var e : new TreeMap<>(r.polylines).entrySet()) {
      StringBuilder sb = new StringBuilder(e.getKey() + ":");
      for (double[] p : e.getValue()) {
        sb.append(p[0]).append(',').append(p[1]).append(' ');
      }
      out.add(sb.toString());
    }
    return out;
  }

  /** For a given portfolio size the outcome is the same on one core and on many. */
  @Test
  void resultDoesNotDependOnTheNumberOfWorkers() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    RoutingResult[] runs = {route(board, portfolio(3), 1), route(board, portfolio(3), 4)};
    assertEquals(polylineKeys(runs[0]), polylineKeys(runs[1]));
    assertEquals(runs[0].unrouted, runs[1].unrouted);
    assertEquals(runs[0].wireLayer, runs[1].wireLayer);
    RoutingResult[] alone = {route(board, portfolio(1), 1), route(board, portfolio(1), 4)};
    assertEquals(polylineKeys(alone[0]), polylineKeys(alone[1]));
    for (RoutingResult r : List.of(runs[0], runs[1], alone[0], alone[1])) {
      assertClean(board, r);
    }
  }

  @Test
  void racingVariantsNeverDoesWorseThanThePlainRun() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    RoutingResult plainRun = route(board, portfolio(1));
    RoutingResult raced = route(board, portfolio(4));
    assertTrue(raced.stats.routed >= plainRun.stats.routed);
    assertClean(board, raced);
  }

  /** The first heat is raced to its end and the best of it kept: fewest open, violations, vias. */
  @Test
  void raceKeepsTheBestOfTheHeat() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    RoutingResult first = route(board, portfolio(3), 3);
    assertEquals(3, first.stats.race.size());
    Router.Key best = first.stats.race.get(0).key();
    for (int i = 0; i < first.stats.race.size(); i++) {
      Router.Raced r = first.stats.race.get(i);
      assertEquals(i, r.variant());
      best = r.key().compareTo(best) < 0 ? r.key() : best;
    }
    assertEquals(best, first.kept.key);
    assertClean(board, first);
  }

  @Test
  void viasComeBeforeCopperInTheKey() {
    Router.Key fewer = new Router.Key(0, 0, 3, 120.0);
    Router.Key shorter = new Router.Key(0, 0, 4, 100.0);
    Router.Key open = new Router.Key(1, 0, 0, 50.0);
    assertTrue(fewer.compareTo(shorter) < 0);
    assertTrue(shorter.compareTo(open) < 0);
    assertTrue(new Router.Key(0, 0, 3, 110.0).compareTo(fewer) < 0);
  }

  /** With raceAll every variant is raced, and the best of all is kept. */
  @Test
  void raceAllRacesEveryVariantAndKeepsTheBest() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    Options all = portfolio(3);
    all.raceAll = true;
    RoutingResult raced = route(board, all, 3);
    assertEquals(3, raced.stats.race.size());
    Router.Key best = raced.stats.race.get(0).key();
    for (Router.Raced r : raced.stats.race) {
      best = r.key().compareTo(best) < 0 ? r.key() : best;
      assertTrue(r.key().vias() >= 0);
    }
    assertEquals(best, raced.kept.key);
    assertClean(board, raced);
    assertTrue(route(board, portfolio(1), 1).stats.race.isEmpty());
  }

  /**
   * A variant of the race that fails is left out, with a line that says which and why; the routing
   * kept is the best of the others, each routed as in a race where none fails.
   */
  @Test
  void aVariantThatFailsIsLeftOutOfTheRace() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    RoutingResult whole = route(board, portfolio(3), 3);
    RoutingResult raced =
        Router.routeBoard(
            board,
            Router.args()
                .options(portfolio(3))
                .workers(3)
                .events(
                    e -> {
                      if (Integer.valueOf(1).equals(e.get("variant"))) {
                        throw new IllegalStateException("the second dies");
                      }
                    }));
    assertEquals(1, raced.stats.dropped.size());
    assertTrue(
        raced
            .stats
            .dropped
            .get(0)
            .startsWith(
                "variant 2 of 3 failed and is left out: java.lang.IllegalStateException: the second"
                    + " dies ("),
        raced.stats.dropped.get(0));
    assertEquals(2, raced.stats.race.size());
    assertEquals(0, raced.stats.race.get(0).variant());
    assertEquals(2, raced.stats.race.get(1).variant());
    assertEquals(whole.stats.race.get(0).key(), raced.stats.race.get(0).key());
    assertEquals(whole.stats.race.get(2).key(), raced.stats.race.get(1).key());
    Router.Key first = raced.stats.race.get(0).key();
    Router.Key third = raced.stats.race.get(1).key();
    assertEquals(third.compareTo(first) < 0 ? third : first, raced.kept.key);
    assertClean(board, raced);
    assertTrue(whole.stats.dropped.isEmpty());
  }

  /** When every variant raced has failed the run fails, with the failure of the first of them. */
  @Test
  void aRaceWhoseEveryVariantFailsFails() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    boolean[] racing = {false};
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                Router.routeBoard(
                    board,
                    Router.args()
                        .options(portfolio(3))
                        .workers(3)
                        .events(
                            ev -> {
                              synchronized (racing) {
                                racing[0] |= String.valueOf(ev.get("phase")).startsWith("racing");
                                if (racing[0] && Parallel.inside()) {
                                  throw new IllegalStateException(
                                      "variant " + ev.get("variant") + " dies");
                                }
                              }
                            })));
    assertEquals("variant 0 dies", e.getMessage());
  }

  /** The command line says so in a WARNING line, and the session is written all the same. */
  @Test
  void theCommandLineWarnsOfAVariantLeftOut(@TempDir Path tmp) throws Exception {
    java.io.ByteArrayOutputStream said = new java.io.ByteArrayOutputStream();
    java.io.PrintStream out = new java.io.PrintStream(said, true, "UTF-8");
    to.etc.rr.cli.Cli.Outcome o =
        to.etc.rr.cli.Cli.route(
            to.etc.rr.cli.Cli.parse(
                List.of(
                    "boards/omnibone-bareboard.dsn",
                    "-o",
                    tmp.resolve("bare.ses").toString(),
                    "--workers",
                    "2",
                    "--portfolio",
                    "2",
                    "--quiet")),
            out,
            out,
            a ->
                a.events(
                    e -> {
                      if (Integer.valueOf(1).equals(e.get("variant"))) {
                        throw new IllegalStateException("the second dies");
                      }
                    }));
    String text = said.toString("UTF-8");
    assertTrue(
        text.contains(
            "WARNING: variant 2 of 2 failed and is left out: java.lang.IllegalStateException: the"
                + " second dies ("),
        text);
    assertEquals(1, o.result().stats.race.size());
    assertTrue(Files.size(tmp.resolve("bare.ses")) > 0);
  }

  /**
   * With the number of variants left to the router, as many are raced with one worker as with
   * eight, and the same routing is kept: the workers decide how many run at once, no more.
   */
  @Test
  void theRaceIsTheSameWithAnyNumberOfWorkers() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    List<List<String>> lines = new ArrayList<>();
    List<List<Router.Key>> keys = new ArrayList<>();
    for (int workers : new int[] {8, 1, 2, 3}) {
      Options all = new Options();
      all.raceAll = true; // (every variant, so that the count is seen whatever the board)
      RoutingResult raced = route(board, all, workers);
      assertEquals(8, raced.stats.race.size(), workers + " workers");
      List<Router.Key> k = new ArrayList<>();
      for (Router.Raced r : raced.stats.race) {
        k.add(r.key());
      }
      keys.add(k);
      lines.add(polylineKeys(raced));
      // and as it comes: the first heat, ended when one of it has connected everything
      lines.add(polylineKeys(route(board, new Options(), workers)));
    }
    for (int i = 1; i < keys.size(); i++) {
      assertEquals(keys.get(0), keys.get(i));
      assertEquals(lines.get(0), lines.get(2 * i));
      assertEquals(lines.get(1), lines.get(2 * i + 1));
    }
    Options fast = new Options();
    fast.fast = true;
    assertEquals(Options.FAST_VARIANTS, route(board, fast, 1).stats.race.size());
  }

  /** The size of a heat changes how many are raced at once, not which routing is kept. */
  @Test
  void theSizeOfAHeatDoesNotChangeWhatIsKept() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    List<List<String>> lines = new ArrayList<>();
    for (int heat : new int[] {4, 8, 3}) {
      Options all = portfolio(8);
      all.raceAll = true;
      all.heat = heat;
      RoutingResult raced = route(board, all, 8);
      assertEquals(8, raced.stats.race.size());
      lines.add(polylineKeys(raced));
    }
    assertEquals(lines.get(0), lines.get(1));
    assertEquals(lines.get(0), lines.get(2));
  }

  /**
   * T18 ({@code Rules.atRule}): a gap between two pieces of copper that is exactly one trace and its
   * two clearances takes that trace. With the routing margin in every clearance the map's grown
   * copper closes the gap; at the rule the gap is a gate of exactly one trace, the trace is drawn
   * through its middle, and stands the rule from either side to the last tenth of a micrometre. A
   * gap a rounding short of the rule (0.05 um) counts as at it; one half a micrometre short is no
   * gate at all.
   */
  @Test
  void aGapThatIsExactlyTheRuleTakesATrace() {
    // {at the rule, the gap between the bars, routed}
    double[][] cases = {{0, 0.6, 0}, {1, 0.6, 1}, {1, 0.59995, 1}, {1, 0.5995, 0}};
    for (double[] c : cases) {
      Rules rules = new Rules(0.2, 0.2);
      rules.addMargin(0.001);
      rules.atRule = c[0] == 1;
      Board board = Board.rectangle(30, 20, rules, null);
      board.pads.add(Pad.circle(0, 5, 10, 0.5, 0));
      board.pads.add(Pad.circle(1, 25, 10, 0.5, 0));
      // two bars of other nets, from the board's edges to the gap: 0.2 of trace and 0.2 either side
      double tall = 10 - c[1] / 2;
      board.pads.add(Pad.rect(2, 15, tall / 2, 1.0, tall, 1));
      board.pads.add(Pad.rect(3, 15, 20 - tall / 2, 1.0, tall, 2));
      RoutingResult result = route(board);
      String what = "at the rule " + rules.atRule + ", gap " + c[1];
      if (c[2] == 0) {
        assertEquals(1, result.unrouted.size(), what);
        continue;
      }
      assertTrue(result.unrouted.isEmpty(), () -> what + ", open: " + result.why);
      assertTrue(result.violations.isEmpty(), () -> what + ", violations: " + result.violations);
      double least = Double.POSITIVE_INFINITY;
      for (List<double[]> line : result.polylines.values()) {
        LineString trace = Geo.line(line);
        for (Pad p : board.pads) {
          if (p.netId != 0) {
            least = Math.min(least, trace.distance(p.shape) - 0.1);
          }
        }
      }
      assertTrue(least > 0.2 - 1e-4, what + ": the trace's copper is " + least + " from a bar, the rule is 0.2");
    }
  }

  /**
   * T18 ({@code Rules.atRule}): a round pad or via is kept off, and checked, as its circle. The
   * polygon drawn round a 1 mm circle has its corners 20 um outside it; a trace that passes one of
   * those corners at the rule from the circle breaks no rule, and the check that measures the
   * polygon says it does. A routed via's keep-off is then its radius, not the polygon's corner.
   */
  @Test
  void aRoundPadIsCheckedAsItsCircleAtTheRule() {
    for (boolean atRule : new boolean[] {false, true}) {
      Rules rules = new Rules(0.2, 0.2);
      rules.addMargin(0.001);
      rules.atRule = atRule;
      Board board = Board.rectangle(30, 20, rules, null);
      board.pads.add(Pad.circle(0, 15, 10, 1.0, 1));
      // a trace of another net, square to the direction of a corner of the pad's polygon (11.25
      // degrees off the axis), its copper 0.201 from the circle
      double t = Math.PI / 16.0;
      double far = 1.0 + 0.201 + 0.1;
      double cx = 15 + far * Math.cos(t);
      double cy = 10 + far * Math.sin(t);
      List<double[]> line =
          List.of(
              new double[] {cx + 3 * Math.sin(t), cy - 3 * Math.cos(t)},
              new double[] {cx - 3 * Math.sin(t), cy + 3 * Math.cos(t)});
      List<to.etc.rr.realize.Drc.Violation> found =
          to.etc.rr.realize.Drc.check(board, Map.of(7, line), Map.of(7, 0), 0);
      assertEquals(atRule, found.isEmpty(), () -> "at the rule " + atRule + ": " + found);
      double corner = 1.0 / Math.cos(t) - 1.0;
      rules.viaDiameter = 2.0;
      double keep = to.etc.rr.topo.Sites.keepOff(rules, -1);
      rules.atRule = !atRule;
      double other = to.etc.rr.topo.Sites.keepOff(rules, -1);
      assertEquals(corner, Math.abs(keep - other), 1e-9);
      assertEquals(atRule, keep < other);
    }
  }

  /**
   * T27: a solder jumper's bridge, copper of no net that overlaps both its pads a little (ulx3s RP1 to
   * RP3), is kept clear of by every trace, its own pads' too, as KiCad measures it: a trace that lands
   * on such a pad keeps the clearance from the bridge inside the pad as well. The pads stay reachable.
   */
  @Test
  void aTraceLandingOnAJumperPadKeepsClearOfItsBridge() {
    Board board = Board.rectangle(20, 12, new Rules(0.2, 0.15), List.of("F.Cu"));
    // the jumper: two pads 1.4 x 1.29 mm, 1.935 mm apart, its bridge 0.9 x 0.9 between them, 0.13 into each
    board.pads.add(Pad.rect(0, 10, 5.0325, 1.4, 1.29, 0));
    board.pads.add(Pad.rect(1, 10, 6.9675, 1.4, 1.29, 1));
    org.locationtech.jts.geom.Polygon bridge = Geo.box(9.55, 5.55, 10.45, 6.45);
    Obstacle whole = new Obstacle(bridge, -1, null);
    whole.copper = true;
    board.obstacles.add(whole);
    // the far ends to the side, so that each trace meets its pad from the side, as on ulx3s, and its
    // teardrop fills along the pad up to the bridge
    board.pads.add(Pad.rect(2, 16, 5.0, 0.8, 0.8, 0));
    board.pads.add(Pad.rect(3, 16, 7.0, 0.8, 0.8, 1));
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    for (var e : result.polylines.entrySet()) {
      double half = board.rules.width(result.wireNet.get(e.getKey())) / 2.0;
      double d = Geo.line(e.getValue()).distance(bridge);
      assertTrue(d >= board.rules.clearance + half - 1.1e-3, "wire " + e.getKey() + " " + d + " from the bridge");
    }
    int drops = 0;
    for (var e : result.teardrops.entrySet()) {
      for (List<double[]> ring : e.getValue()) {
        double d = Geo.polygon(ring).distance(bridge);
        assertTrue(d >= board.rules.clearance - 1.1e-3, "teardrop of wire " + e.getKey() + " " + d + " from the bridge");
        drops++;
      }
    }
    assertTrue(drops > 0, "no teardrop made");
  }

  /**
   * T26, a direction per layer ({@code Router.LAYER_DIR}): the routed layers alternate, the first
   * across; on a layer a search pays K times its move across the layer's direction on top of its
   * length, so a connection that runs across costs about its plain way on the across layer and
   * its move across more on the other; named layers take the direction given, a layer not named
   * none.
   */
  @Test
  void aLayersDirectionMakesAWayAcrossItDearer() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.circle(0, 5, 10, 0.5, 0)); // across, through the board
    board.pads.add(Pad.circle(1, 25, 10, 0.5, 0));
    List<Layer> plain = Router.layers(board, 2, to.etc.rr.topo.PlanarMap::build);
    List<Layer> layers = Router.layers(board, 2, to.etc.rr.topo.PlanarMap::build);
    Router.layerDirections(board, layers, 1.0, "");
    assertEquals(0, layers.get(0).pmap.dirAxis);
    assertEquals(1, layers.get(1).pmap.dirAxis);
    double[] cost = new double[4];
    for (int li = 0; li < 2; li++) {
      for (int k = 0; k < 2; k++) {
        Layer l = (k == 0 ? plain : layers).get(li);
        cost[2 * li + k] =
            to.etc.rr.topo.Search.route(l.pmap, l.state, 0, 1, to.etc.rr.topo.Search.options().net(0)).cost;
      }
    }
    // (the gates' midpoints a way steps through zigzag a little: with the grain costs a little more)
    assertTrue(cost[1] >= cost[0] - 1e-6, "with the grain: no cheaper than plain");
    assertTrue(cost[3] - cost[2] > 15.0, "against the grain: at least its 19 mm across more " + cost[2] + " " + cost[3]);
    assertTrue(cost[1] - cost[0] < cost[3] - cost[2], "with the grain far cheaper than against it");

    List<Layer> named = Router.layers(board, 2, to.etc.rr.topo.PlanarMap::build);
    Router.layerDirections(board, named, 2.0, "B.Cu:h");
    assertEquals(-1, named.get(0).pmap.dirAxis);
    assertEquals(0.0, named.get(0).pmap.dirK, 0.0);
    assertEquals(0, named.get(1).pmap.dirAxis);
    assertEquals(2.0, named.get(1).pmap.dirK, 0.0);
  }

  /**
   * T24, the layer rule ({@code Router.PLANE_DEAR}): a layer that carries a plane net's only pour,
   * over more than half the board, counts dearer in a search for every other net: a trace there
   * cuts the fill. The plane's own net is counted at its plain length, and a pour on two layers
   * makes neither dear.
   */
  @Test
  void aPlanesOnlyLayerIsDearForOtherNets() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.circle(0, 5, 10, 0.5, 0)); // a signal, its pads through the board
    board.pads.add(Pad.circle(1, 25, 10, 0.5, 0));
    board.pads.add(Pad.circle(2, 5, 5, 0.5, 1)); // the plane's net
    board.pads.add(Pad.circle(3, 25, 5, 0.5, 1));
    board.planeNets = new java.util.LinkedHashSet<>(Set.of(1));
    board.pours = new ArrayList<>(List.of(new Pour(1, 1, Geo.box(1, 1, 29, 19))));
    List<Layer> layers = Router.layers(board, 2, to.etc.rr.topo.PlanarMap::build);
    Router.planeLayers(board, board, layers, 3.0);
    assertEquals(1.0, layers.get(0).pmap.dear, 0.0);
    assertEquals(3.0, layers.get(1).pmap.dear, 0.0);
    assertEquals(Set.of(1), layers.get(1).pmap.dearFree);
    double[] cost = new double[4];
    for (int li = 0; li < 2; li++) {
      for (int net = 0; net < 2; net++) {
        Layer l = layers.get(li);
        cost[2 * li + net] =
            to.etc.rr.topo.Search.route(
                    l.pmap, l.state, 2 * net, 2 * net + 1, to.etc.rr.topo.Search.options().net(net))
                .cost;
      }
    }
    assertEquals(3.0 * cost[0], cost[2], 1e-6, "the signal on the plane's layer: three times its way on the other");
    assertEquals(cost[1], cost[3], 1e-6, "the plane's own net: the same on either");

    // poured on both layers: neither is its only one
    board.pours.add(new Pour(1, 0, Geo.box(1, 1, 29, 19)));
    List<Layer> both = Router.layers(board, 2, to.etc.rr.topo.PlanarMap::build);
    Router.planeLayers(board, board, both, 3.0);
    assertEquals(1.0, both.get(0).pmap.dear, 0.0);
    assertEquals(1.0, both.get(1).pmap.dear, 0.0);
  }

  /**
   * Fast ({@link Options#fast}): where the number of variants is left to the router it races at
   * most {@link Options#FAST_VARIANTS}; a number given is kept. And the repair does not try a wire
   * elsewhere before it rips.
   */
  @Test
  void fastRacesFewerVariants() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    Options fast = new Options();
    fast.fast = true;
    fast.raceAll = true;
    assertEquals(Options.FAST_VARIANTS, route(board, fast, 8).stats.race.size());
    Options full = new Options();
    full.raceAll = true;
    assertEquals(8, route(board, full, 8).stats.race.size());
    Options given = portfolio(4);
    given.fast = true;
    given.raceAll = true;
    assertEquals(4, route(board, given, 8).stats.race.size());
    assertFalse(fast.tries());
    assertTrue(full.tries());
    assertEquals("0", fast.repairRounds());
    assertEquals("5", full.repairRounds());
    assertTrue(fast.copy().fast);
  }

  /**
   * The variants' settings are factors on the given ones: a weight set by the caller changes the
   * raced routing (it used to be overwritten by every variant's own).
   */
  @Test
  void raceRespectsTheGivenWeight() {
    Board board = Generators.randomGrid(8, 8, 14, 4, false);
    Options all = portfolio(2);
    all.raceAll = true;
    RoutingResult plain = route(board, all, 2);
    RoutingResult again = route(board, all, 2);
    assertEquals(polylineKeys(plain), polylineKeys(again));
    RoutingResult weighted =
        Router.routeBoard(
            board, Router.args().options(all).workers(2).overrides(Map.of("h_weight", 1.6)));
    assertNotEquals(raceKeys(plain), raceKeys(weighted));
  }

  static List<String> raceKeys(RoutingResult r) {
    List<String> out = new ArrayList<>();
    for (Router.Raced x : r.stats.race) {
      out.add(x.key().toString());
    }
    return out;
  }

  @Test
  void progressIsReported() {
    List<String> seen = new ArrayList<>();
    Router.routeBoard(
        TestBoards.demoBoard(),
        Router.args().options(portfolio(1)).progress((phase, done, total) -> seen.add(phase)));
    List<String> phases = new ArrayList<>();
    for (String p : seen) {
      assertTrue(p.startsWith("pass 1: "));
      phases.add(p.split(": ", 2)[1]);
    }
    for (String wanted : List.of("candidates", "global selection", "commit", "geometry")) {
      assertTrue(phases.contains(wanted), wanted);
    }
    assertTrue(phases.indexOf("candidates") < phases.indexOf("commit"));
    assertTrue(phases.indexOf("commit") < phases.indexOf("geometry"));
  }

  /** The kernels' self-check: the kernels are ready. */
  @Test
  void kernelSelfCheck() {
    Accel.Status good = Accel.check(true);
    assertTrue(good.compiled());
    assertEquals("", good.warning());
    assertTrue(good.message().contains("kernels ready"));
  }

  /** Length of the copper that is drawn: traces that coincide count once. */
  static double copper(RoutingResult result) {
    return result.stats.copper;
  }

  /**
   * Two connections of a net that leave a pad the same way run as one trace until they part,
   * instead of side by side.
   */
  @Test
  void tracesOfOneNetShareATrunk() {
    Board board = Board.rectangle(30, 40, new Rules(0.2, 0.2), null);
    double[][] p = {{0, 5, 10}, {1, 20, 2}, {2, 20, 21.5}};
    for (double[] q : p) {
      board.pads.add(Pad.circle((int) q[0], q[1], q[2], 0.6, 0));
    }
    // a wall both connections from pad 0 have to go round the top of
    board.addKeepout(
        pts(
            new double[] {12, 0},
            new double[] {13, 0},
            new double[] {13, 22},
            new double[] {12, 22}),
        null);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty() && netIsConnected(result, 0));
    Set<List<Integer>> joined = new HashSet<>();
    for (Connection c : result.connections.values()) {
      if (c.parent == null) {
        joined.add(List.of(c.src, c.dst));
      }
    }
    assertEquals(Set.of(List.of(0, 1), List.of(0, 2)), joined);
    // From pad 0 round the end of the wall there is one trace, whatever is joined to what beyond
    // it.
    assertTrue(copper(result) < 44.0);
    assertClean(board, result);
  }

  static Design design(String name, Board board) {
    Design d = new Design(name, board, "um", 10);
    for (int n : board.nets().keySet()) {
      d.netIds.put("N" + n, n);
    }
    return d;
  }

  /**
   * SES has no filled shapes: a teardrop goes out as ordinary traces fanned from where it starts on
   * the track to its edge at the pad, outer lines first, filling it without reaching outside it.
   */
  @Test
  void teardropsAreWrittenToTheSessionAsTraces(@TempDir Path tmp) throws Exception {
    Board board = TestBoards.demoBoard();
    // an oblong pad at an angle
    board.pads.add(Pad.rect(900, 50, 52, 6.0, 2.5, 5, 20, "", null));
    board.pads.add(Pad.rect(901, 50, 8, 2.5, 6.0, 5));
    String withDrops = tmp.resolve("a.ses").toString();
    String without = tmp.resolve("b.ses").toString();
    Design design = design("demo", board);
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(8, drops(result));
    Map<Integer, Pad> pads = pads(board);
    int count = 0;
    for (var e : result.teardrops.entrySet()) {
      int w = e.getKey();
      Connection conn = result.connections.get(w);
      double width = board.rules.width(conn.netId);
      for (List<double[]> poly : e.getValue()) {
        Pad a = pads.get(conn.src);
        Pad b = pads.get(conn.dst);
        Pad pad = dist(a.centre(), poly.get(0)) <= dist(b.centre(), poly.get(0)) ? a : b;
        Geometry tear = polygon(poly);
        double[] tip = Teardrop.tipOf(poly, width / 2);
        List<Ses.Track> tracks = Ses.teardropTracks(poly, width);
        assertTrue(tracks.size() >= 2);
        for (Ses.Track t : tracks) { // ordinary traces, all from the tip
          assertEquals(width, t.width());
          assertTrue(dist(t.start(), tip) < 1e-9);
        }
        List<Geometry> copper = new ArrayList<>();
        for (Ses.Track t : tracks) {
          copper.add(Geo.buffer(Geo.line(t.start(), t.end()), t.width() / 2.0));
        }
        Geometry track = Geo.buffer(Geo.line(result.polylines.get(w)), width / 2.0);
        Geometry over = Geo.buffer(Geo.union(List.of(tear, track, pad.shape)), 1e-5);
        for (Geometry c : copper) {
          // all of it lies over the teardrop, the track or the pad itself: nothing reaches past
          // the pad, not even the round end of a line
          assertTrue(over.contains(c));
        }
        // the first two are the outer lines, hard against the teardrop's two sides
        LineString[] sides = {
          Geo.line(poly.get(2), poly.get(1)), Geo.line(poly.get(3), poly.get(4))
        };
        Set<Integer> nearest = new HashSet<>();
        for (Ses.Track t : tracks.subList(0, 2)) {
          double d0 = sides[0].distance(Geo.point(t.end()[0], t.end()[1]));
          double d1 = sides[1].distance(Geo.point(t.end()[0], t.end()[1]));
          nearest.add(d1 < d0 ? 1 : 0);
        }
        assertEquals(Set.of(0, 1), nearest);
        // together they fill it
        List<Geometry> filled = new ArrayList<>(copper);
        filled.add(pad.shape);
        filled.add(track);
        assertTrue(
            Geo.union(filled).getArea()
                > 0.999 * Geo.union(List.of(tear, pad.shape, track)).getArea());
        count += tracks.size();
      }
    }
    Ses.writeSes(design, result, withDrops);
    Ses.writeSes(design, result, without, false);
    assertEquals(4, Check.readSession(without).wires().size());
    assertEquals(4 + count, Check.readSession(withDrops).wires().size());
    assertTrue(Check.measure(design, withDrops).ok()); // the fill keeps every clearance too
  }

  /**
   * Regression: the round end of a fill line used to poke past the pad's corner, closer to a
   * foreign trace than the rules allow.
   */
  @Test
  void wideTraceTeardropOnASquarePadStaysClearOfANeighbour(@TempDir Path tmp) throws Exception {
    Board board = Board.rectangle(20, 14, new Rules(0.2, 0.2), null);
    board.rules.netWidth.put(0, 0.5);
    board.pads.add(Pad.rect(0, 12, 8, 1.6, 1.8, 0));
    board.pads.add(
        Pad.circle(1, 5, 2.5, 0.8, 0)); // the wide trace arrives at the square pad's corner
    board.pads.add(
        Pad.circle(2, 9.6, 12, 0.5, 1)); // a foreign trace passes just beside that corner
    board.pads.add(Pad.circle(3, 9.6, 2, 0.5, 1));
    Design design = design("t", board);
    Options o = new Options();
    o.teardropBreathing = 1.0;
    RoutingResult result = route(board, o);
    assertEquals(List.of(), result.unrouted);
    String out = tmp.resolve("t.ses").toString();
    Ses.writeSes(design, result, out);
    Check.Measured m = Check.measure(design, out);
    assertTrue(m.ok(), m.trackToPad + " " + m.trackToTrack);
  }

  /**
   * A pad that lies under a larger pad of its net (a net tie's pad on a capacitor's) is reached by
   * no trace of its own; the net's connection ends on the larger pad, not on the nearer hidden one,
   * which left it open.
   */
  @Test
  void aConnectionEndsOnThePadThatHidesAnotherOfItsNet() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.rect(0, 10, 10, 2.0, 2.0, 0));
    board.pads.add(Pad.rect(1, 10.6, 10, 0.4, 0.4, 0)); // under pad 0, towards pad 2
    board.pads.add(Pad.rect(2, 20, 10, 1.0, 1.0, 0));
    RoutingResult result = route(board, new Options());
    assertEquals(List.of(), result.unrouted);
    assertEquals(1, result.stats.connections);
    Connection c = result.connections.values().iterator().next();
    assertTrue((c.src == 0 && c.dst == 2) || (c.src == 2 && c.dst == 0), c.src + " -> " + c.dst);
    assertClean(board, result);
  }

  /**
   * A pad no trace gets away from (walled round, here by keepouts) that touches another pad of its
   * net: the net's connection ends on that other pad, which is open, though the walled one is
   * nearer.
   */
  @Test
  void aConnectionEndsOnThePadATraceGetsAwayFrom() {
    Board board = Board.rectangle(30, 20, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.rect(0, 10, 10, 0.6, 0.6, 0)); // inside the frame
    board.pads.add(Pad.rect(1, 10, 16, 1.0, 1.0, 0));
    board.pads.add(Pad.rect(2, 10, 8.5, 0.4, 3.4, 0)); // from pad 0 out under the frame
    double[][][] frame = {
      {{8.8, 8.8}, {9.1, 8.8}, {9.1, 11.2}, {8.8, 11.2}},
      {{10.9, 8.8}, {11.2, 8.8}, {11.2, 11.2}, {10.9, 11.2}},
      {{8.8, 10.9}, {11.2, 10.9}, {11.2, 11.2}, {8.8, 11.2}},
      {{8.8, 8.8}, {11.2, 8.8}, {11.2, 9.1}, {8.8, 9.1}}
    };
    for (double[][] box : frame) {
      board.addKeepout(List.of(box), null);
    }
    RoutingResult result = route(board, new Options());
    assertEquals(List.of(), result.unrouted);
    assertEquals(1, result.stats.connections);
    Connection c = result.connections.values().iterator().next();
    assertTrue((c.src == 1 && c.dst == 2) || (c.src == 2 && c.dst == 1), c.src + " -> " + c.dst);
    assertClean(board, result);
  }

  /**
   * A wide trace between two pads of its net that stand close together goes straight across: the
   * gap between them has no room for it by the count (it would keep its clearance from both), but
   * it keeps none from pads of its own net. It used to go the long way round, or stay open.
   */
  @Test
  void aWideTraceGoesStraightAcrossTheGapBetweenTwoPadsOfItsNet() {
    Board board = Board.rectangle(20, 14, new Rules(0.2, 0.2), null);
    board.rules.netWidth.put(0, 1.0);
    board.pads.add(Pad.rect(0, 9.0, 7, 0.8, 0.8, 0));
    board.pads.add(Pad.rect(1, 10.5, 7, 0.8, 0.8, 0));
    RoutingResult result = route(board, new Options());
    assertEquals(List.of(), result.unrouted);
    assertClean(board, result);
    double length = 0.0;
    for (List<double[]> line : result.polylines.values()) {
      length += Relax.polylineLength(line);
    }
    assertTrue(length < 1.6, "the trace is " + length + " long");
  }

  static int sharpCorners(RoutingResult result) {
    int count = 0;
    for (List<double[]> line : result.polylines.values()) {
      for (int i = 0; i + 2 < line.size(); i++) {
        double[] a = line.get(i);
        double[] b = line.get(i + 1);
        double[] c = line.get(i + 2);
        double h1 = Math.atan2(b[1] - a[1], b[0] - a[0]);
        double h2 = Math.atan2(c[1] - b[1], c[0] - b[0]);
        if (Math.abs(Math.toDegrees(Num.floorMod(h2 - h1 + Math.PI, 2 * Math.PI) - Math.PI)) >= 12.0) {
          count++;
        }
      }
    }
    return count;
  }

  @Test
  void sharpCornersAreRoundedWithinTheRules() {
    Board board = TestBoards.demoBoard(); // traces bend round the keepout and each other's pads
    // The drawing of the margin, whose corners the smoothing is for: drawn at the rule (atRule, the
    // default) a trace has few sharp corners left (the perturbed bench: 2194 to 5 on ALU, 525 to 71
    // on km11g-big, after the smoothing), and those sit on a keep-off's corner where no arc fits.
    board.rules.atRule = false;
    Options off = new Options();
    off.smooth = false;
    RoutingResult plainRun = route(board, off);
    RoutingResult smooth = route(board, new Options());
    assertTrue(sharpCorners(plainRun) >= 6);
    // (what is left sits on the very corner of a keep-off: no arc fits inside it)
    assertTrue(sharpCorners(smooth) <= sharpCorners(plainRun) / 2);
    assertTrue(smooth.stats.cornersRounded >= 6 && plainRun.stats.cornersRounded == 0);
    // an arc inside a corner is a short cut: never longer, same connections, still clean
    assertTrue(smooth.stats.length <= plainRun.stats.length + 1e-6);
    assertTrue(smooth.unrouted.isEmpty());
    assertEquals(plainRun.polylines.keySet(), smooth.polylines.keySet());
    assertClean(board, smooth);
    for (var e : smooth.polylines.entrySet()) { // the ends have not moved
      List<double[]> was = plainRun.polylines.get(e.getKey());
      List<double[]> now = e.getValue();
      assertTrue(java.util.Arrays.equals(now.get(0), was.get(0)));
      assertTrue(java.util.Arrays.equals(now.get(now.size() - 1), was.get(was.size() - 1)));
    }
  }

  static Board crossingBoard() {
    return PlanBoards.crossingBoard(4);
  }

  static List<Integer> ends(RoutingResult r, Pad via) {
    List<Integer> out = new ArrayList<>();
    for (var e : r.connections.entrySet()) {
      Connection c = e.getValue();
      if ((c.src == via.padId || c.dst == via.padId) && r.polylines.containsKey(e.getKey())) {
        out.add(e.getKey());
      }
    }
    return out;
  }

  /**
   * Connections no single layer can hold are completed with vias in the same pass, legally,
   * and the result is the same whether or not variants are raced.
   */
  @Test
  void viasArePlacedDuringThePass() {
    Board board = crossingBoard();
    Options noVias = portfolio(1);
    noVias.vias = false;
    assertEquals(2, route(board, noVias, 1).stats.routed);
    RoutingResult result = route(board, portfolio(1), 1);
    assertClean(board, result);
    RoutingResult.Stats stats = result.stats;
    assertTrue(
        stats.routed == 4 && 2 <= stats.vias && stats.vias <= 8 && stats.viaSites == stats.vias);
    assertEquals(8, board.pads.size()); // the input board is not modified
    assertTrue(board.pads.stream().noneMatch(p -> p.isVia));
    assertTrue(result.board.pads.stream().filter(p -> p.isVia).count() >= stats.vias);
    // Every via joins traces on both layers, and is drawn from its centre.
    for (Pad via : result.vias) {
      Set<Integer> layers = new HashSet<>();
      for (int w : ends(result, via)) {
        layers.add(result.wireLayer.get(w));
      }
      assertEquals(Set.of(0, 1), layers);
    }
    for (int net = 0; net < 4; net++) {
      assertTrue(netIsConnected(result, net));
    }
  }

  /** The kept variant's via sites are made again on the parent's maps. */
  @Test
  void racedVariantsHandTheirViasBack() {
    Board board = crossingBoard();
    RoutingResult result =
        Router.routeBoard(board, Router.args().options(portfolio(3)).workers(3).seed(2));
    assertClean(board, result);
    assertTrue(result.stats.routed == 4 && result.stats.vias >= 2);
    for (Layer layer : result.layers) {
      assertTrue(layer.state.checkInvariants());
      assertEquals(result.stats.viaSites, layer.pmap.sites.size());
    }
    // Vias that were moved stand on the parent's maps where the variant's traces end.
    for (int net = 0; net < 4; net++) {
      assertTrue(netIsConnected(result, net));
    }
    for (Pad via : result.vias) {
      List<Integer> ends = ends(result, via);
      assertEquals(2, ends.size());
      for (int w : ends) {
        List<double[]> line = result.polylines.get(w);
        double[] p =
            result.connections.get(w).src == via.padId ? line.get(0) : line.get(line.size() - 1);
        assertTrue(dist(p, via.centre()) < 1e-6);
      }
      for (Layer layer : result.layers) {
        assertTrue(dist(layer.pmap.sites.get(via.padId).centre, via.centre()) < 1e-9);
      }
    }
  }

  /**
   * With sliding the same connections and vias, copper no longer, a clean check, every trace
   * still on its via; and on at least one of the crossing boards the vias do move and the copper
   * gets shorter. (Whether negotiation leaves a via somewhere sliding can improve depends on the
   * map's detail: on one triangulation of the board of 4 pairs the vias are already where sliding
   * gains nothing, on another they move 0.4 mm.)
   */
  @Test
  void viasSlideToWhereTheirTracesRunStraighter() throws Exception {
    boolean gained = false;
    for (int pairs : new int[] {4, 6, 8}) {
      Board board = PlanBoards.crossingBoard(pairs);
      // Without Phase 4, so that the vias are where the negotiation left them.
      Options fixedOpts = portfolio(1);
      fixedOpts.slide = false;
      fixedOpts.refine = false;
      Options slidOpts = portfolio(1);
      slidOpts.refine = false;
      RoutingResult fixed = Router.routeBoard(board, Router.args().options(fixedOpts).workers(1));
      RoutingResult slid = Router.routeBoard(board, Router.args().options(slidOpts).workers(1));
      assertClean(board, slid);
      assertTrue(slid.stats.routed == pairs && fixed.stats.routed == pairs, "pairs " + pairs);
      assertEquals(fixed.stats.vias, slid.stats.vias, "pairs " + pairs);
      assertTrue(slid.stats.length <= fixed.stats.length + 1e-6, "pairs " + pairs);
      Map<Integer, double[]> before = new HashMap<>();
      for (Pad v : fixed.vias) {
        before.put(v.padId, v.centre());
      }
      double moved = 0;
      for (Pad v : slid.vias) {
        moved = Math.max(moved, dist(v.centre(), before.get(v.padId)));
      }
      gained |= moved > 0.05 && slid.stats.length < fixed.stats.length - 0.05;
      for (int net = 0; net < pairs; net++) {
        assertTrue(netIsConnected(slid, net), "pairs " + pairs + " net " + net);
      }
      for (Pad via : slid.vias) {
        List<Integer> ends = ends(slid, via);
        assertEquals(2, ends.size());
        for (int w : ends) {
          List<double[]> line = slid.polylines.get(w);
          double[] p =
              slid.connections.get(w).src == via.padId ? line.get(0) : line.get(line.size() - 1);
          assertTrue(dist(p, via.centre()) < 1e-6);
        }
      }
      for (Layer layer : slid.layers) {
        assertTrue(layer.state.checkInvariants());
      }
    }
    assertTrue(gained, "sliding gained nothing on any of the boards");
  }

  /**
   * A row of pads 0.3 mm wide and 0.2 mm apart (their keep-off rings merge), each joined to a pad
   * straight above it, with the far pads in mirrored order so that the traces have to fan across
   * one another's exits.
   */
  static Board finePitchBoard() {
    Board board = Board.rectangle(12, 10, new Rules(0.15, 0.16), null);
    for (int i = 0; i < 6; i++) {
      board.pads.add(Pad.rect(i, 4.75 + 0.5 * i, 2.0, 0.3, 0.85, i));
      board.pads.add(Pad.rect(10 + i, 2.0 + 1.6 * (5 - i), 8.0, 0.8, 0.8, i));
    }
    return board;
  }

  /**
   * The stub from a pad's centre to its keep-off ring must keep its clearance from the
   * next pad. Over the gap between two pads it does not, so that part of the ring is no way out.
   */
  @Test
  void aTraceLeavesAFinePitchPadClearOfItsNeighbours() {
    Board board = finePitchBoard();
    PlanarMap pmap = PlanarMap.build(board, 0);
    List<Integer> row = new ArrayList<>();
    for (Pad p : board.pads) {
      if (p.padId < 6) {
        row.add(p.padId);
      }
    }
    for (int pad : row) { // every pad can still be left
      assertTrue(pmap.padEdges.containsKey(pad));
    }
    Set<Integer> restricted = new HashSet<>();
    for (int e : pmap.exitWindow.keySet()) {
      restricted.add(pmap.edgeOwner[e]);
    }
    assertTrue(restricted.containsAll(row)); // ... but none of them just anywhere
    double need = board.rules.clearance + board.rules.traceWidth / 2.0;
    Map<Integer, Pad> pads = pads(board);
    for (var e : pmap.exitWindow.entrySet()) {
      int edge = e.getKey();
      double a = e.getValue()[0];
      double b = e.getValue()[1];
      Pad pad = pads.get(pmap.edgeOwner[edge]);
      int u = pmap.edgeU(edge);
      int v = pmap.edgeVv(edge);
      double length = pmap.edgeLen[edge];
      for (double s : new double[] {a, (a + b) / 2.0, b}) {
        double[] at = {
          pmap.vx[u] + s / length * (pmap.vx[v] - pmap.vx[u]),
          pmap.vy[u] + s / length * (pmap.vy[v] - pmap.vy[u])
        };
        LineString stub = Geo.line(pad.centre(), at);
        for (Pad o : board.pads) {
          if (o.netId != pad.netId) {
            assertTrue(stub.distance(o.shape) >= need - 2e-4);
          }
        }
      }
    }
    RoutingResult result =
        Router.routeBoard(
            board,
            Router.args().options(portfolio(1)).workers(1).drcRounds(0).dropViolators(false));
    // clean at the first check, with no repair
    assertTrue(result.unrouted.isEmpty() && result.violations.isEmpty());
    assertClean(board, result);
  }

  /**
   * Routing a board that is routed already goes on from that routing: its state comes back with the
   * result, and the outcome is the earlier one unless something is gained.
   */
  @Test
  void aRoutingIsGoneOnFromAndNeverMadeWorse() {
    Board board = crossingBoard();
    Options noVias = portfolio(1);
    noVias.vias = false;
    // a first routing with room left to better it
    RoutingResult first = route(board, noVias, 1);
    assertNull(first.stats.improved);
    assertNotNull(first.kept);
    assertEquals(2, first.stats.routed);
    Router.Kept kept = first.summary().kept;
    RoutingResult again =
        Router.routeBoard(board, Router.args().options(portfolio(1)).workers(1).resume(kept));
    assertClean(board, again);
    assertEquals(Boolean.TRUE, again.stats.improved);
    assertTrue(again.stats.routed == 4 && again.stats.vias >= 2);
    for (int net = 0; net < 4; net++) {
      assertTrue(netIsConnected(again, net));
    }
    // Nothing more to gain: the routing comes back as it was, vias and all.
    RoutingResult onceMore =
        Router.routeBoard(board, Router.args().options(portfolio(1)).workers(1).resume(again.kept));
    if (Boolean.FALSE.equals(onceMore.stats.improved)) {
      assertEquals(keys(onceMore.kept.lines), keys(again.kept.lines));
      assertEquals(again.stats.vias, onceMore.stats.vias);
    }
    assertTrue(onceMore.kept.key.compareTo(again.kept.key) <= 0);
    assertClean(board, onceMore);
    // With raced variants too; and each of them starts from the routing, not from nothing.
    RoutingResult raced =
        Router.routeBoard(board, Router.args().options(portfolio(3)).workers(3).resume(first.kept));
    assertTrue(raced.kept.key.compareTo(first.kept.key) <= 0);
    assertClean(board, raced);
    // Another board, or other rules, and there is nothing to go on from.
    Board other = crossingBoard();
    other.rules.clearance += 0.05;
    IllegalArgumentException e =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                Router.routeBoard(
                    other, Router.args().options(portfolio(1)).workers(1).resume(first.kept)));
    assertTrue(e.getMessage().contains("changed"));
  }

  static List<String> keys(Map<Integer, List<double[]>> lines) {
    List<String> out = new ArrayList<>();
    for (var e : new TreeMap<>(lines).entrySet()) {
      StringBuilder sb = new StringBuilder(e.getKey() + ":");
      for (double[] p : e.getValue()) {
        sb.append(p[0]).append(',').append(p[1]).append(' ');
      }
      out.add(sb.toString());
    }
    return out;
  }

  /**
   * A pad inside a keepout (or packed closer than the clearance allows, or off the board) cannot be
   * reached: its connection is open, and counted as such, not left out of the count.
   */
  @Test
  void aPadNoTraceCanReachLeavesItsConnectionOpenAndCounted() {
    Board board = Board.rectangle(30, 10, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.rect(0, 3, 5, 1, 1, 0));
    board.pads.add(Pad.rect(1, 27, 5, 1, 1, 0));
    board.pads.add(Pad.rect(2, 15, 5, 1, 1, 0));
    board.obstacles.add(new Obstacle(Geo.box(13, 3, 17, 7)));
    RoutingResult result = route(board, portfolio(1), 1);
    assertEquals(List.of(2), result.stats.buriedPads);
    assertEquals(2, result.stats.connections);
    assertEquals(1, result.stats.routed);
    assertEquals(1, result.stats.unreachable);
  }

  /** The routing half (the decomposition is in plan.ContextTest). */
  @Test
  void padsWhoseCopperTouchesAreJoinedAlready() {
    Board board = Board.rectangle(20, 10, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.rect(0, 5, 5, 1.0, 1.0, 0));
    board.pads.add(Pad.rect(1, 5.6, 5, 1.0, 1.0, 0));
    board.pads.add(Pad.circle(2, 15, 5, 0.5, 0));
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(1, result.polylines.size());
  }

  /**
   * Three pins 0.2 wide at 0.398 pitch, each to a pad of its own far off. A trace joins a pin at
   * its centre, 0.298 from the next pin's edge: room for a 0.2 trace at 0.19 clearance, not for the
   * class's 0.25, nor for 0.2 with all of the 0.01 margin (0.3).
   */
  static Board pinsBoard(double minWidth) {
    Rules rules = new Rules(0.25, 0.19 + 0.01);
    rules.margin = 0.01;
    rules.minWidth = minWidth;
    Board board = Board.rectangle(20, 10, rules, null);
    double[] ys = {4.602, 5.0, 5.398};
    for (int net = 0; net < 3; net++) {
      board.pads.add(Pad.rect(2 * net, 10, ys[net], 0.875, 0.2, net));
    }
    board.pads.add(Pad.circle(1, 3, 2, 0.5, 0));
    board.pads.add(Pad.circle(3, 17, 5, 0.5, 1));
    board.pads.add(Pad.circle(5, 3, 8, 0.5, 2));
    return board;
  }

  @Test
  void aNetIsNarrowedToReachAFinePitchPin() {
    Options noNarrow = new Options();
    noNarrow.narrow = false;
    RoutingResult plainRun = route(pinsBoard(0.2), noNarrow);
    assertEquals(List.of(0, 2, 4), plainRun.stats.buriedPads);
    assertTrue(plainRun.stats.narrowed.isEmpty());
    RoutingResult unknown = route(pinsBoard(0.0)); // no least width known: nothing is narrowed
    assertEquals(List.of(0, 2, 4), unknown.stats.buriedPads);
    // a net keeps its width unless that is asked for: the pads are left, and said to be
    RoutingResult kept = route(pinsBoard(0.2));
    assertEquals(List.of(0, 2, 4), kept.stats.buriedPads);
    assertTrue(kept.stats.narrowed.isEmpty());
    Board board = pinsBoard(0.2);
    Options all = new Options();
    all.narrowNets = true;
    RoutingResult result = route(board, all);
    assertTrue(result.stats.buriedPads.isEmpty() && result.unrouted.isEmpty());
    // drawn at the least width the rules allow,
    assertEquals(Set.of(0, 1, 2), result.stats.narrowed.keySet());
    for (double w : result.stats.narrowed.values()) {
      assertEquals(0.2, w, 1e-9);
    }
    assertEquals(0.19, result.board.rules.width(1), 1e-9); // routed with half the margin
    // the board routed is left as it was
    assertTrue(board.rules.netWidth.isEmpty() && board.rules.netDrawn.isEmpty());
    assertClean(board, result);
  }

  /**
   * A 6 x 6 BGA at depth 3: the four balls of its third ring get dog-bone vias before routing, and
   * their connections are routed from those; the stubs and vias are in the result, and everything
   * keeps its clearances.
   */
  @Test
  void theDeepBallsOfABgaAreRoutedFromTheirDogbones() {
    Board board = to.etc.rr.plan.DogboneTest.bga(6, Set.of());
    Options depth3 = new Options();
    depth3.dogboneDepth = 3;
    depth3.breakoutBack = false; // (the vias themselves are the ends here)
    RoutingResult result = route(board, depth3);
    assertTrue(result.unrouted.isEmpty(), () -> "open: " + result.unrouted);
    assertEquals(4, result.stats.dogbones);
    assertEquals("dog-bone vias under U1 4 of 4", result.stats.dogboned);
    Map<Integer, Pad> pads = pads(result.board);
    Set<Integer> deep = Set.of(14, 15, 20, 21);
    int stubs = 0;
    for (Pad p : result.board.pads) {
      if (deep.contains(p.padId)) {
        Pad via = pads.get(p.boned);
        assertTrue(result.vias.contains(via));
        boolean ends = false;
        for (Connection c : result.connections.values()) {
          if (c.layer != null && (c.src == via.padId || c.dst == via.padId)) {
            ends = true;
          }
        }
        assertTrue(ends, "a trace ends at the via of " + p.name);
        for (var e : result.polylines.entrySet()) {
          List<double[]> line = e.getValue();
          if (!result.connections.containsKey(e.getKey())
              && dist(line.get(0), p.centre()) < 1e-9
              && dist(line.get(line.size() - 1), via.centre()) < 1e-9) {
            assertEquals(0, result.wireLayer.get(e.getKey()));
            stubs++;
          }
        }
      } else if (p.padId < 36) {
        // (the outer row has nothing; the second ring its way out, which is no via)
        assertTrue(p.boned < 0 || pads.get(p.boned).stubEnd);
      }
    }
    assertEquals(4, stubs);
    assertClean(board, result);
    // without them the board routes as it did
    Options plain = new Options();
    plain.dogbone = false;
    RoutingResult without = route(board, plain);
    assertEquals(0, without.stats.dogbones);
    assertEquals("", without.stats.dogboned);
  }

  /**
   * A deep ball (depth 3) whose other end is fenced in on every layer: its connection stays open,
   * and its dog-bone stays on the board for routing by hand, the open connection ending at the via.
   */
  @Test
  void theDogboneOfAnOpenConnectionIsKept() {
    Board board = to.etc.rr.plan.DogboneTest.bga(6, Set.of());
    double[] o = pads(board).get(36 + 14).centre(); // ball 14's other end
    double x = o[0];
    double y = o[1];
    double[][][] boxes = {
      {{x - 2, y - 2}, {x + 2, y - 2}, {x + 2, y - 1.5}, {x - 2, y - 1.5}},
      {{x - 2, y + 1.5}, {x + 2, y + 1.5}, {x + 2, y + 2}, {x - 2, y + 2}},
      {{x - 2, y - 2}, {x - 1.5, y - 2}, {x - 1.5, y + 2}, {x - 2, y + 2}},
      {{x + 1.5, y - 2}, {x + 2, y - 2}, {x + 2, y + 2}, {x + 1.5, y + 2}}
    };
    for (double[][] box : boxes) {
      board.addKeepout(List.of(box), null);
    }
    Options depth3 = new Options();
    depth3.dogboneDepth = 3;
    depth3.breakoutBack = false; // (the vias themselves are the ends here)
    RoutingResult result = route(board, depth3);
    assertEquals(1, result.unrouted.size(), () -> "open: " + result.unrouted);
    assertEquals(4, result.stats.dogbones);
    Map<Integer, Pad> pads = pads(result.board);
    Connection open = result.connections.get(result.unrouted.get(0));
    Pad via = pads.get(pads.get(14).boned);
    assertTrue(open.src == via.padId || open.dst == via.padId);
    assertTrue(pads.containsKey(open.src) && pads.containsKey(open.dst));
    assertTrue(result.vias.contains(via));
  }

  /**
   * The same board: the ball whose connection stays open gets a trace from its dog-bone's via to a
   * via outside the array, where routing by hand starts. The connection is still counted as open,
   * the drawing is clean, and with the escape off there is no such trace.
   */
  @Test
  void theBallOfAnOpenConnectionGetsATraceOutOfTheArray() {
    Board board = to.etc.rr.plan.DogboneTest.bga(6, Set.of());
    double[] o = pads(board).get(36 + 14).centre(); // ball 14's other end
    double x = o[0];
    double y = o[1];
    double[][][] boxes = {
      {{x - 2, y - 2}, {x + 2, y - 2}, {x + 2, y - 1.5}, {x - 2, y - 1.5}},
      {{x - 2, y + 1.5}, {x + 2, y + 1.5}, {x + 2, y + 2}, {x - 2, y + 2}},
      {{x - 2, y - 2}, {x - 1.5, y - 2}, {x - 1.5, y + 2}, {x - 2, y + 2}},
      {{x + 1.5, y - 2}, {x + 2, y - 2}, {x + 2, y + 2}, {x + 1.5, y + 2}}
    };
    for (double[][] box : boxes) {
      board.addKeepout(List.of(box), null);
    }
    Options depth3 = new Options();
    depth3.dogboneDepth = 3;
    depth3.breakoutBack = false; // (the vias themselves are the ends here)
    RoutingResult result = route(board, depth3);
    assertEquals(1, result.unrouted.size(), () -> "open: " + result.unrouted);
    assertEquals(result.stats.connections - result.stats.unreachable - 1, result.stats.routed);
    assertEquals(1, result.escapes.size());
    assertEquals(List.of(), result.stuck);
    to.etc.rr.plan.Escape.Made made = result.escapes.get(0);
    assertEquals(14, made.ball());
    assertEquals(result.unrouted.get(0), made.conn());
    Map<Integer, Pad> pads = pads(result.board);
    Pad bone = pads.get(pads.get(14).boned);
    assertEquals(bone.padId, made.pad());
    // outside the array: a pitch at least beyond its outer row (the balls span 17.5 to 22.5)
    double dx = Math.max(Math.abs(made.at()[0] - 20.0) - 2.5, 0.0);
    double dy = Math.max(Math.abs(made.at()[1] - 20.0) - 2.5, 0.0);
    assertTrue(Math.hypot(dx, dy) >= 1.0 - 1e-6, "the via stands " + Math.hypot(dx, dy) + " outside");
    Pad via = pads.get(made.via());
    assertTrue(via != null && via.isVia && result.vias.contains(via));
    assertTrue(dist(via.centre(), made.at()) < 1e-9);
    // one trace of the connection's net, from the dog-bone's via to the new one
    Connection piece = null;
    for (Connection c : result.connections.values()) {
      if (c.layer != null && c.dst == via.padId) {
        assertTrue(piece == null);
        piece = c;
      }
    }
    assertTrue(piece != null && piece.src == bone.padId);
    assertEquals(result.connections.get(made.conn()).netId, piece.netId);
    List<double[]> line = result.polylines.get(piece.wireId);
    assertTrue(line != null && Relax.polylineLength(line) > 1.0);
    assertClean(board, result);
    Options off = new Options();
    off.dogboneDepth = 3;
    off.breakoutBack = false;
    off.escape = false;
    RoutingResult without = route(board, off);
    assertEquals(List.of(), without.escapes);
    assertEquals(1, without.unrouted.size());
    assertEquals(result.vias.size() - 1, without.vias.size());
  }

  /**
   * The balls of the outer two rings of an array are routed from the end of the way out laid for
   * them before routing: the stub is drawn as a trace of the ball's net from the ball to past the
   * outer row, the connection's trace starts where it ends (or, for a ball of the outer row, on
   * the ball itself), and the board is routed in full and clean. Switched off, nothing of it is
   * there.
   */
  @Test
  void aBallOfTheSecondRingIsRoutedFromItsWayOut() {
    Board board = to.etc.rr.plan.DogboneTest.bga(6, Set.of());
    Options both = new Options();
    both.breakoutBack = true; // (off by default)
    RoutingResult result = route(board, both);
    assertEquals(
        "ways out laid before routing at U1 32 of 32; ways out from the dog-bone vias laid before routing at U1 4 of 4",
        result.stats.brokenOut);
    assertEquals(List.of(), result.unrouted);
    assertClean(board, result);
    Map<Integer, Pad> pads = pads(result.board);
    Set<Integer> outer = new HashSet<>(); // the balls of the outer row (ball i * 6 + j)
    for (int k = 0; k < 36; k++) {
      if (k / 6 == 0 || k / 6 == 5 || k % 6 == 0 || k % 6 == 5) {
        outer.add(k);
      }
    }
    int ends = 0;
    for (Pad end : pads.values()) {
      if (!end.stubEnd) {
        continue;
      }
      ends++;
      Pad ball = pads.get(end.boneOf);
      assertEquals(end.padId, ball.boned);
      // a trace of the net ends on the stub's end, and none on the ball
      boolean from = false;
      for (Connection c : result.connections.values()) {
        if (c.layer != null) {
          from |= c.src == end.padId || c.dst == end.padId;
          // (a trace may end on a ball of the outer row itself: it is joined to its way out)
          from |= outer.contains(ball.padId) && (c.src == ball.padId || c.dst == ball.padId);
          // (nor is a dog-bone's via with a way out on the far layer barred: a route of its net
          // may run through it to change layer)
          assertTrue(ball.isVia || outer.contains(ball.padId) || (c.src != ball.padId && c.dst != ball.padId));
        }
      }
      assertTrue(from, () -> "no trace from the way out of " + ball.name);
      // the stub is drawn: a line of the ball's net from the ball's centre to the end's, or as
      // far as where a trace of the net joins it on its way (what is left past that is not drawn)
      boolean drawn = false;
      for (var e : result.polylines.entrySet()) {
        List<double[]> line = e.getValue();
        if (result.wireNet.get(e.getKey()) != ball.netId || dist(line.get(0), ball.centre()) > 1e-9) {
          continue;
        }
        double[] last = line.get(line.size() - 1);
        boolean joined = false;
        for (var o : result.polylines.entrySet()) {
          List<double[]> other = o.getValue();
          joined |=
              o.getKey() != e.getKey()
                  && result.wireNet.get(o.getKey()) == ball.netId
                  && result.wireLayer.get(o.getKey()).equals(result.wireLayer.get(e.getKey()))
                  && Math.min(dist(other.get(0), last), dist(other.get(other.size() - 1), last)) < 0.1;
        }
        drawn |=
            dist(last, end.centre()) < 1e-9
                || (joined && dist(last, end.centre()) < dist(ball.centre(), end.centre()));
      }
      assertTrue(drawn, () -> "the way out of " + ball.name + " is not drawn");
      assertFalse(result.vias.contains(end));
    }
    assertEquals(36, ends);
    // the four balls in the middle leave through their dog-bone's via, and from it on the back:
    // a stub there to a pitch past the outer row (the balls span 17.5 to 22.5)
    int back = 0;
    for (Pad end : pads.values()) {
      if (end.stubEnd && end.layers.equals(Set.of(1))) {
        back++;
        Pad via = pads.get(end.boneOf);
        assertTrue(via.isVia && via.boneOf >= 0 && via.boned == end.padId);
        double[] c = end.centre();
        assertTrue(
            Math.abs(c[0] - 16.5) < 1e-9 || Math.abs(c[0] - 23.5) < 1e-9 || Math.abs(c[1] - 16.5) < 1e-9 || Math.abs(c[1] - 23.5) < 1e-9,
            "ends at " + c[0] + ", " + c[1]);
        assertTrue(result.vias.contains(via));
      }
    }
    assertEquals(4, back);
    Options off = new Options();
    off.breakout = false;
    RoutingResult without = route(board, off);
    assertEquals("", without.stats.brokenOut);
    assertEquals(List.of(), without.unrouted);
    assertEquals(0, pads(without.board).values().stream().filter(q -> q.stubEnd).count());
  }

  /**
   * Ground poured on the back only: each front pad of ground gets a via beside it, inside the pour,
   * joined by a short trace; a pad the pour reaches on its own layer gets none, and the signal is
   * routed as before.
   */
  @Test
  void aPadItsPlaneDoesNotReachGetsAViaDownToIt() {
    Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
    Set<Integer> front = Set.of(0);
    Set<Integer> back = Set.of(1);
    board.pads.add(Pad.rect(0, 5, 10, 1.0, 1.4, 0, 0, "", front));
    board.pads.add(Pad.rect(1, 25, 10, 1.0, 1.4, 0, 0, "", front));
    board.pads.add(Pad.rect(2, 15, 5, 1.0, 1.4, 0, 0, "", back));
    board.pads.add(Pad.rect(3, 5, 15, 1.0, 1.0, 1, 0, "", front));
    board.pads.add(Pad.rect(4, 25, 15, 1.0, 1.0, 1, 0, "", front));
    board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
    board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1, 1, 29, 19))));
    assertEquals(
        List.of(false, false, true),
        board.pads.subList(0, 3).stream().map(p -> Fanout.covered(board, p)).toList());
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(2, result.stats.fanout);
    assertEquals(List.of(), result.stats.planeLeft);
    List<Pad> placed = result.vias.stream().filter(v -> v.fanout).toList();
    Rules rules = board.rules;
    for (Pad pad : board.pads.subList(0, 2)) {
      Pad via =
          placed.stream()
              .min(
                  (x, y) ->
                      Double.compare(
                          dist(x.centre(), pad.centre()), dist(y.centre(), pad.centre())))
              .orElseThrow();
      double[] vc = via.centre();
      assertTrue(
          pad.shape.distance(Geo.point(vc[0], vc[1])) < rules.viaDiameter / 2 + 0.5); // beside it
      Integer stub = null;
      for (var e : result.polylines.entrySet()) {
        if (result.wireNet.get(e.getKey()) == 0 && dist(e.getValue().get(0), pad.centre()) < 1e-9) {
          stub = e.getKey();
          break;
        }
      }
      assertNotNull(stub);
      List<double[]> line = result.polylines.get(stub);
      assertTrue(dist(line.get(line.size() - 1), vc) < 1e-9);
      assertEquals(0, result.wireLayer.get(stub));
    }
    List<Geometry> signal = new ArrayList<>();
    for (var e : result.polylines.entrySet()) {
      if (result.wireNet.get(e.getKey()) == 1) {
        signal.add(Geo.buffer(Geo.line(e.getValue()), rules.width(1) / 2));
      }
    }
    for (Pad via : placed) { // clear of the signal's copper by the clearance
      for (Geometry s : signal) {
        assertTrue(s.distance(via.shape) >= rules.clearance - 1e-6);
      }
    }
  }

  /**
   * Ground poured on the back in the right half of the board only; a front pad of ground far to
   * the left has no copper of its plane within reach, so no via beside it can join it. It is
   * joined by a trace to the via of the ground pad that has one; switched off, it is left.
   */
  @Test
  void aPlanePadFarFromItsPlaneIsJoinedByATrace() {
    Board board = Board.rectangle(40, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
    Set<Integer> front = Set.of(0);
    board.pads.add(Pad.rect(0, 30, 10, 1.0, 1.4, 0, 0, "A", front));
    board.pads.add(Pad.rect(1, 8, 10, 1.0, 1.4, 0, 0, "B", front));
    board.pads.add(Pad.rect(2, 5, 15, 1.0, 1.0, 1, 0, "", front));
    board.pads.add(Pad.rect(3, 35, 15, 1.0, 1.0, 1, 0, "", front));
    board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
    board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(21, 1, 39, 19))));
    RoutingResult result = route(board);
    assertEquals(List.of(), result.unrouted);
    assertEquals(List.of(), result.stats.planeLeft);
    assertEquals(
        "1 of 1 plane pads with no place for a via are joined to their plane by a trace: B", result.stats.branched);
    assertEquals(1, result.stats.fanout);
    Pad via = result.vias.stream().filter(v -> v.fanout).findFirst().orElseThrow();
    // a trace from the far pad to the pad that has the via (it is joined to it by its stub), or to
    // the via itself
    boolean joined = false;
    for (var e : result.polylines.entrySet()) {
      List<double[]> line = e.getValue();
      if (result.wireNet.get(e.getKey()) == 0 && Relax.polylineLength(line) > 15.0) {
        double[] a = line.get(0);
        double[] b = line.get(line.size() - 1);
        double[] far = board.pads.get(1).centre();
        for (double[] end : List.of(via.centre(), board.pads.get(0).centre())) {
          joined |= (dist(a, far) < 1e-6 && dist(b, end) < 1e-6) || (dist(b, far) < 1e-6 && dist(a, end) < 1e-6);
        }
      }
    }
    assertTrue(joined, "no trace from the far pad to the copper in the plane");
    assertClean(board, result);

    Options off = new Options();
    off.branches = false;
    RoutingResult without = route(board, off);
    assertEquals(1, without.stats.planeLeft.size());
    assertEquals("", without.stats.branched);
  }

  /**
   * The one place for a pad's via lies where a trace would run straight past the pad (the pad is
   * at the board's edge, the plane begins at its other side, and the trace's pads are in line just
   * beyond that). The via is put
   * there before the trace is routed, and the trace goes round it; placed after the routing
   * ({@code fanoutFirst} off) the via finds its place taken, and the pad is left.
   */
  @Test
  void aPlaneViaIsPlacedBeforeATraceTakesItsRoom() {
    Supplier<Board> make =
        () -> {
          Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
          Set<Integer> front = Set.of(0);
          board.pads.add(Pad.rect(0, 1, 10, 1.0, 1.4, 0, 0, "", front));
          board.pads.add(Pad.rect(1, 2.2, 2, 0.6, 0.6, 1, 0, "", front));
          board.pads.add(Pad.rect(2, 2.2, 18, 0.6, 0.6, 1, 0, "", front));
          board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
          board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1.5, 1, 29, 19))));
          return board;
        };
    Options last = new Options();
    last.fanoutFirst = false;
    RoutingResult after = route(make.get(), last);
    assertTrue(after.unrouted.isEmpty());
    assertEquals(0, after.stats.fanout);
    assertEquals(List.of(0), after.stats.planeLeft);
    // and the pad says what took its place (plan.Diagnosis): the trace, which is the router's own
    assertEquals(1, after.why.size());
    Diagnosis.Open why = after.why.get(0);
    assertTrue(why.planePad());
    assertEquals(0, why.src());
    assertEquals(Diagnosis.Cause.NO_PLACE, why.cause());
    assertEquals(Diagnosis.Kind.WIRE, why.blockers().get(0).kind());
    assertEquals(1, why.blockers().get(0).net());
    assertTrue(why.free() > 0); // (it would have a place if the trace gave way)

    Board board = make.get();
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertTrue(result.why.isEmpty());
    assertEquals(1, result.stats.fanout);
    assertEquals(List.of(), result.stats.planeLeft);
    assertEquals(0, result.stats.dogbones);
    assertEquals(3, board.pads.size()); // (the board given is not changed)
    Pad via = result.vias.stream().filter(v -> v.fanout).findFirst().orElseThrow();
    Rules rules = board.rules;
    boolean stub = false;
    for (var e : result.polylines.entrySet()) {
      Geometry line = Geo.line(e.getValue());
      if (result.wireNet.get(e.getKey()) == 1) { // the trace keeps clear of the via
        assertTrue(line.distance(via.shape) >= rules.width(1) / 2 + rules.clearance - 1e-6);
      } else {
        stub |= dist(e.getValue().get(e.getValue().size() - 1), via.centre()) < 1e-9;
      }
    }
    assertTrue(stub);
  }

  /**
   * T10's trial ({@code plan.PlaneStubs}): the board of {@link
   * #aPlaneViaIsPlacedBeforeATraceTakesItsRoom} with a second pad of the plane net, routed with the
   * vias last and the trial on. The second pad's via is laid in the maps, as a stub with a via of
   * its own inside the plane, and is not placed again among the drawn traces; the drawing is
   * clean, and the same twice.
   */
  @Test
  void aPlaneViaIsLaidInTheMapsWhenTheSignalsAreRouted() {
    Supplier<Board> make =
        () -> {
          Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
          Set<Integer> front = Set.of(0);
          board.pads.add(Pad.rect(0, 1, 10, 1.0, 1.4, 0, 0, "", front));
          board.pads.add(Pad.rect(1, 2.2, 2, 0.6, 0.6, 1, 0, "", front));
          board.pads.add(Pad.rect(2, 2.2, 18, 0.6, 0.6, 1, 0, "", front));
          board.pads.add(Pad.rect(3, 20, 10, 1.0, 1.4, 0, 0, "", front));
          board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
          board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1.5, 1, 29, 19))));
          return board;
        };
    Options last = new Options();
    last.fanoutFirst = false;
    RoutingResult after = route(make.get(), last);
    assertEquals(List.of(0), after.stats.planeLeft); // (as it stands: the pad at the edge is left)

    boolean was = to.etc.rr.plan.PlaneStubs.on;
    to.etc.rr.plan.PlaneStubs.on = true;
    try {
      Board board = make.get();
      RoutingResult result = route(board, last);
      assertTrue(result.unrouted.isEmpty(), () -> String.valueOf(result.unrouted));
      // (the pad at the edge is still left: its one place is in a triangle the trace runs along,
      // which has no room for a site, and a trace along an edge is not pushed off it)
      assertEquals(List.of(0), result.stats.planeLeft);
      assertEquals(0, result.stats.fanout); // (none placed among the drawn traces: pad 3 has its stub)
      assertClean(board, result);
      // each pad has a trace from it to a via of its net inside the plane
      Geometry plane = Geo.box(1.5, 1, 29, 19);
      for (int pad : List.of(3)) {
        double[] from = board.pads.get(pad).centre();
        boolean stub = false;
        for (var e : result.polylines.entrySet()) {
          if (result.wireNet.get(e.getKey()) != 0) {
            continue;
          }
          List<double[]> line = e.getValue();
          for (Pad via : result.vias) {
            if (via.netId == 0 && plane.contains(Geo.point(via.centre()[0], via.centre()[1]))) {
              stub |=
                  (dist(line.get(0), from) < 1e-6 && dist(line.get(line.size() - 1), via.centre()) < 1e-6)
                      || (dist(line.get(line.size() - 1), from) < 1e-6 && dist(line.get(0), via.centre()) < 1e-6);
            }
          }
        }
        assertTrue(stub, "pad " + pad + " has no stub to a via in its plane");
      }
      // the same routing twice
      RoutingResult again = route(make.get(), last);
      assertEquals(result.polylines.keySet(), again.polylines.keySet());
      for (int w : result.polylines.keySet()) {
        assertEquals(result.polylines.get(w).size(), again.polylines.get(w).size());
      }
    } finally {
      to.etc.rr.plan.PlaneStubs.on = was;
    }
  }

  /**
   * T10's trial, {@code -Dwe.planes.stubs.first=FILE}: the pad at the edge, which the trial alone
   * leaves (the trace runs where its via would stand), is named in the file and gets its via before
   * the routing; the other pad gets its stub as before. No pad is left and the drawing is clean.
   */
  @Test
  void aPlanePadNamedGetsItsViaBeforeTheRouting(@TempDir Path tmp) throws Exception {
    Supplier<Board> make =
        () -> {
          Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
          Set<Integer> front = Set.of(0);
          board.pads.add(Pad.rect(0, 1, 10, 1.0, 1.4, 0, 0, "E-1", front));
          board.pads.add(Pad.rect(1, 2.2, 2, 0.6, 0.6, 1, 0, "", front));
          board.pads.add(Pad.rect(2, 2.2, 18, 0.6, 0.6, 1, 0, "", front));
          board.pads.add(Pad.rect(3, 20, 10, 1.0, 1.4, 0, 0, "M-1", front));
          board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
          board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1.5, 1, 29, 19))));
          return board;
        };
    Path names = tmp.resolve("first.txt");
    java.nio.file.Files.writeString(names, "# the pad at the edge\nE-1\n");
    Options last = new Options();
    last.fanoutFirst = false;
    boolean was = to.etc.rr.plan.PlaneStubs.on;
    String before = System.getProperty("we.planes.stubs.first");
    to.etc.rr.plan.PlaneStubs.on = true;
    System.setProperty("we.planes.stubs.first", names.toString());
    try {
      Board board = make.get();
      RoutingResult result = route(board, last);
      assertTrue(result.unrouted.isEmpty(), () -> String.valueOf(result.unrouted));
      assertEquals(List.of(), result.stats.planeLeft);
      assertEquals(1, result.stats.stubbed); // (the pad in the open)
      assertClean(board, result);
    } finally {
      to.etc.rr.plan.PlaneStubs.on = was;
      if (before == null) {
        System.clearProperty("we.planes.stubs.first");
      } else {
        System.setProperty("we.planes.stubs.first", before);
      }
    }
  }

  /**
   * A pad of a wide plane net among the pins of a fine-pitch part: a stub of the net's width cannot
   * leave it between its neighbours. Where the board's minimum width is known the stub is as wide
   * as the pad is across, and is written and checked so; where it is not, the pad is left.
   */
  @Test
  void aPlaneStubIsNoWiderThanItsPad(@TempDir Path tmp) throws Exception {
    Supplier<Board> make =
        () -> {
          Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
          Set<Integer> front = Set.of(0);
          board.pads.add(Pad.rect(0, 14.45, 10, 0.3, 1.2, 1, 0, "U1-1", front));
          board.pads.add(Pad.rect(1, 15.0, 10, 0.3, 1.2, 0, 0, "U1-2", front));
          board.pads.add(Pad.rect(2, 15.55, 10, 0.3, 1.2, 2, 0, "U1-3", front));
          board.pads.add(Pad.rect(3, 5, 15, 1.0, 1.0, 3, 0, "", front));
          board.pads.add(Pad.rect(4, 25, 15, 1.0, 1.0, 3, 0, "", front));
          board.rules.netWidth.put(0, 1.0);
          board.planeNets = new java.util.LinkedHashSet<>(Set.of(0));
          board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1, 1, 29, 19))));
          return board;
        };
    Board unknown = make.get();
    RoutingResult left = route(unknown);
    assertEquals(0, left.stats.fanout);
    assertEquals(1, left.stats.planeLeft.size());
    assertTrue(left.wireCap.isEmpty());

    Board board = make.get();
    board.rules.minWidth = 0.15;
    RoutingResult result = route(board);
    assertTrue(result.unrouted.isEmpty());
    assertEquals(1, result.stats.fanout);
    assertEquals(List.of(), result.stats.planeLeft);
    assertEquals(1, result.wireCap.size());
    int stub = result.wireCap.keySet().iterator().next();
    assertEquals(0, result.wireNet.get(stub));
    assertEquals(0.3, result.wireCap.get(stub), 1e-9);
    Geometry copper = Geo.buffer(Geo.line(result.polylines.get(stub)), 0.15);
    for (Pad other : List.of(board.pads.get(0), board.pads.get(2))) {
      assertTrue(copper.distance(other.shape) >= board.rules.clearance - 1e-6);
    }
    Design design = design("stub", board);
    design.netIds.put("N0", 0);
    String out = tmp.resolve("stub.ses").toString();
    Ses.writeSes(design, result, out);
    Check.Measured m = Check.measure(design, out);
    assertTrue(m.ok());
    assertEquals(Set.of(0.3), m.widths.get("N0"));
  }

  /**
   * Two gold fingers of an edge connector whose lower parts lie in a rule area that forbids tracks
   * (a keepout), each to a pad of its net above; and a pad wholly inside the area, with a pad of
   * its net above too.
   */
  static Board fingersBoard() {
    Board board = Board.rectangle(20, 20, new Rules(0.25, 0.2), null);
    board.pads.add(Pad.rect(0, 6, 6, 2.0, 8.0, 0, 0.0, "J1-1", null));
    board.pads.add(Pad.rect(1, 10, 6, 2.0, 8.0, 1, 0.0, "J1-2", null));
    board.pads.add(Pad.circle(2, 4, 16, 0.6, 0));
    board.pads.add(Pad.circle(3, 12, 16, 0.6, 1));
    board.pads.add(Pad.rect(4, 15, 4, 1.0, 1.0, 2, 0.0, "U1-1", null));
    board.pads.add(Pad.circle(5, 15, 16, 0.6, 2));
    // the fingers stick out 1.5 mm above it
    board.obstacles.add(new Obstacle(Geo.box(1, 1, 19, 8.5)));
    return board;
  }

  /**
   * A trace joins a pad wherever it touches its copper. A gold finger whose centre lies in a
   * keepout (tracks not allowed, pads allowed) is joined at its anchor, a point of the finger clear
   * of the keepout, not by a stub to its centre through the keepout; a pad wholly inside it stays
   * unreachable. The traces and their teardrops keep out of the keepout, and the session file
   * passes the check.
   */
  @Test
  void aPadWhoseCentreLiesInAKeepoutIsJoinedWhereItsCopperIsFree(@TempDir Path tmp)
      throws Exception {
    Board board = fingersBoard();
    Rules rules = board.rules;
    Geometry keepout = board.obstacles.get(0).shape;
    RoutingResult result = route(board, portfolio(1), 1);
    assertEquals(List.of(), result.unrouted);
    assertEquals(List.of(4), result.stats.buriedPads);
    assertEquals(3, result.stats.connections);
    assertEquals(2, result.stats.routed);
    Map<Integer, double[]> anchor = result.layers.get(0).pmap.padAnchor;
    // only where the centre lies in the keepout
    assertEquals(List.of(0, 1), new ArrayList<>(new TreeMap<>(anchor).keySet()));
    for (Pad pad : board.pads.subList(0, 2)) {
      double[] a = anchor.get(pad.padId);
      assertTrue(pad.shape.contains(Geo.point(a[0], a[1])));
      assertTrue(
          keepout.distance(Geo.point(a[0], a[1]))
              >= rules.clearance + rules.width(pad.netId) / 2);
      assertEquals(pad.centre()[0], a[0], 1e-6);
      assertEquals((8.5 + rules.clearance + 0.125 + 10 - 0.125) / 2, a[1], 1e-6);
    }
    assertClean(board, result);
    int drops = 0;
    for (var e : result.polylines.entrySet()) {
      int w = e.getKey();
      double half = rules.width(result.wireNet.get(w)) / 2;
      assertTrue(Geo.line(e.getValue()).distance(keepout) >= rules.clearance + half - 1e-6);
      for (List<double[]> poly : result.teardrops.getOrDefault(w, List.of())) {
        drops++;
        for (Ses.Track t : Ses.teardropTracks(poly, rules.width(result.wireNet.get(w)))) {
          assertTrue(
              Geo.line(t.start(), t.end()).distance(keepout) - t.width() / 2
                  >= rules.clearance - 1e-6);
        }
      }
    }
    assertEquals(4, drops); // the fingers have theirs too
    Design design = design("fingers", board);
    String out = tmp.resolve("f.ses").toString();
    Ses.writeSes(design, result, out);
    Check.Measured m = Check.measure(design, out);
    assertTrue(m.ok());
    assertTrue(m.trackToKeepout >= rules.clearance - 1e-3);
  }

  /**
   * A teardrop is drawn as traces, and over its pad as well as beside it they may not enter a
   * keepout: ulx3s, L2-2, a long pad met from its side whose far end lies in a keepout; the
   * teardrop's fill ended 0.1 mm inside it. The pad's centre is clear of the keepout, so the trace
   * ends there; no teardrop that keeps out of the keepout fits that pad (it would have to reach a
   * corner further in), so it gets none, and the other end keeps its.
   */
  @Test
  void aTeardropKeepsOutOfAKeepoutOverItsPad() {
    Board board = Board.rectangle(20, 20, new Rules(0.2, 0.21), null);
    board.pads.add(Pad.rect(0, 5, 5, 1.5, 2.7, 0));
    board.pads.add(Pad.circle(1, 8, 1, 0.5, 0));
    List<double[]> line =
        pts(new double[] {5.0, 5.0}, new double[] {5.815, 3.36}, new double[] {8.0, 1.0});
    double width = board.rules.width(0);
    Function<Board, List<Geometry>> fill =
        b -> {
          List<List<double[]>> drops =
              Teardrop.teardrops(b, Map.of(1, line), Map.of(1, 0), Map.of(1, new int[] {0, 1}), 0)
                  .get(1);
          List<Geometry> out = new ArrayList<>();
          for (double[] centre : List.of(new double[] {5, 5}, new double[] {8, 1})) {
            List<Geometry> parts = new ArrayList<>();
            for (List<double[]> poly : drops) {
              if (dist(poly.get(0), centre) < 1e-9) {
                for (Ses.Track t : Ses.teardropTracks(poly, width)) {
                  parts.add(Geo.buffer(Geo.line(t.start(), t.end()), t.width() / 2));
                }
              }
            }
            out.add(Geo.union(parts));
          }
          return out;
        };
    // over the far end of the pad, 0.508 from its centre
    org.locationtech.jts.geom.Polygon keepout = Geo.box(4.873, 5.508, 8.0, 7.5);
    List<Geometry> plain = fill.apply(board);
    assertTrue(plain.get(0).intersects(keepout)); // (without the keepout the fill reaches into it)
    assertFalse(plain.get(1).isEmpty());
    board.obstacles.add(new Obstacle(keepout));
    List<Geometry> after = fill.apply(board);
    assertTrue(after.get(0).isEmpty());
    assertTrue(after.get(1).equalsTopo(plain.get(1)));
  }

  /**
   * A deep ball of a BGA whose dog-bone via lands on a pad of its own net on the back (a decoupling
   * cap under the part): the two are one piece of copper to the decomposition, which joins the
   * pad, so no trace ends at the via; the dog-bone is kept all the same, the ball's only copper
   * (on the mainboard U1-H12's via on C1516-1 was dropped, the ball left with nothing, unreported).
   */
  @Test
  void aDogBoneWhoseViaTouchesAPadOfItsNetIsKept() {
    int n = 8;
    Board board = to.etc.rr.plan.DogboneTest.bga(n, Set.of());
    int ball = 3 * n + 3; // (ring 4)
    double[] c = null;
    for (Pad p : board.pads) {
      if (p.padId == ball) {
        c = p.centre();
      }
    }
    double[] far = null; // (the ball's pad on the ring round the array)
    for (Pad p : board.pads) {
      if (p.padId == n * n + ball) {
        far = p.centre();
      }
    }
    // a pad of its net on the back over the four gaps round it, reaching 4 mm towards its far pad:
    // its centre is nearer to that than the via is, so the tree joins the pad
    double len = Math.hypot(far[0] - c[0], far[1] - c[1]);
    double[] to = {c[0] + 4.0 * (far[0] - c[0]) / len, c[1] + 4.0 * (far[1] - c[1]) / len};
    org.locationtech.jts.geom.Geometry hull =
        Geo.union(List.of(Geo.box(c[0] - 0.65, c[1] - 0.65, c[0] + 0.65, c[1] + 0.65),
            Geo.box(to[0] - 0.65, to[1] - 0.65, to[0] + 0.65, to[1] + 0.65))).convexHull();
    board.pads.add(new Pad(5000, ball, (org.locationtech.jts.geom.Polygon) hull, "C9-1", Set.of(1)));
    RoutingResult result = route(board);
    Pad via = null;
    for (Pad p : result.board.pads) {
      if (p.isVia && p.boneOf == ball) {
        via = p;
      }
    }
    assertTrue(via != null, "the dog-bone of the ball is on the board");
    final Pad v = via;
    assertTrue(result.vias.stream().anyMatch(p -> p.padId == v.padId), "and its via is written");
  }
}
