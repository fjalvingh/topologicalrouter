package to.etc.weaveengine.realize;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.bench.Generators;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.Triangulate;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Step;
import to.etc.weaveengine.topo.TopoState;

/**
 * Relaxation, realisation with repair, straightening, hopping, smoothing, the check and the
 * teardrops of routed boards, against the Python (tools/dump_realize.py). The Python routed each
 * board; the Java builds the same map from the Python's triangulation and puts the same wires in,
 * in the same order and at the same places on every gate.
 */
class RelaxParityTest {
  static Board board(String name) {
    return switch (name) {
      case "demo" -> TestBoards.demoBoard();
      case "grid" -> Generators.randomGrid(6, 6, 10, 1, true);
      case "escape" -> Generators.escape(4, 6);
      case "channel" -> Generators.channel(6, 8);
      case "escape5" -> Generators.escape(5, 0);
      case "channel10" -> Generators.channel(10, 1.2, 8.0, 2, null);
      case "escape4" -> Generators.escape(4, 1.6, 3, null);
      default -> throw new IllegalArgumentException(name);
    };
  }

  /**
   * The map of the fixture's triangulation, with its wires put in. (The whole triangulation, not
   * only Triangle's triangles for {@link Triangulate#fromTriangles}: the Java numbers the vertices
   * of the free space in another order where a ring starts at another vertex, and the wires are
   * given by edge and triangle ids.)
   */
  static TopoState state(Board board, JsonObject f) {
    JsonObject tf = f.getAsJsonObject("triangulation");
    JsonArray jv = tf.getAsJsonArray("verts");
    double[][] verts = new double[jv.size()][];
    for (int i = 0; i < verts.length; i++) {
      verts[i] = Fixtures.point(jv.get(i));
    }
    JsonArray jt = tf.getAsJsonArray("tris");
    int[][] tris = new int[jt.size()][];
    for (int i = 0; i < tris.length; i++) {
      tris[i] = Fixtures.ints(jt.get(i).getAsJsonArray());
    }
    Map<Long, Integer> segs = new LinkedHashMap<>();
    for (JsonElement s : tf.getAsJsonArray("segs")) {
      int[] abo = Fixtures.ints(s.getAsJsonArray());
      segs.put(Triangulate.key(abo[0], abo[1]), abo[2]);
    }
    Map<Integer, int[]> vNbr = new LinkedHashMap<>();
    for (JsonElement s : tf.getAsJsonArray("v_nbr")) {
      int[] vpq = Fixtures.ints(s.getAsJsonArray());
      vNbr.put(vpq[0], new int[] {vpq[1], vpq[2]});
    }
    // The obstacles are numbered in the order of the free space's rings, which the Java has in
    // another order too: each vertex takes the Java's obstacle id, so that the obstacles' shapes
    // (FreeSpace.obsGeom, for the capacities) are the ones it is on.
    PlanarMap pmap =
        PlanarMap.build(
            board,
            0,
            fs -> {
              Triangulate.Pslg mine = Triangulate.collectPslg(fs);
              Map<String, Integer> obsAt = new java.util.HashMap<>();
              for (int i = 0; i < mine.verts().length; i++) {
                obsAt.put(mine.verts()[i][0] + "," + mine.verts()[i][1], mine.vObs()[i]);
              }
              int[] vObs = new int[verts.length];
              for (int i = 0; i < verts.length; i++) {
                Integer o = obsAt.get(verts[i][0] + "," + verts[i][1]);
                assertTrue(o != null, "vertex " + i + " is a vertex of the Java's free space");
                vObs[i] = o;
              }
              return new Triangulate.Result(verts, tris, vObs, segs, vNbr);
            });
    JsonArray ev = f.getAsJsonArray("edge_v");
    assertEquals(f.get("num_edges").getAsInt(), pmap.numEdges, "edges");
    for (int e = 0; e < pmap.numEdges; e++) {
      JsonArray uv = ev.get(e).getAsJsonArray();
      assertEquals(uv.get(0).getAsInt(), pmap.edgeV[2 * e], "edge " + e);
      assertEquals(uv.get(1).getAsInt(), pmap.edgeV[2 * e + 1], "edge " + e);
    }
    TopoState state = new TopoState(pmap);
    for (JsonElement we : f.getAsJsonArray("wires")) {
      JsonObject w = we.getAsJsonObject();
      state.insert(w.get("id").getAsInt(), steps(w.getAsJsonArray("steps")), w.get("weight").getAsDouble(), w.get("net").getAsInt());
    }
    return state;
  }

  static List<Step> steps(JsonArray a) {
    List<Step> out = new ArrayList<>();
    for (JsonElement s : a) {
      int[] v = Fixtures.ints(s.getAsJsonArray());
      out.add(new Step(v[0], v[1], v[2], v[3]));
    }
    return out;
  }

  static void assertPaths(JsonArray want, TopoState state, String what) {
    assertEquals(want.size(), state.wirePath.size(), what);
    int i = 0;
    for (var e : state.wirePath.entrySet()) {
      JsonArray wp = want.get(i++).getAsJsonArray();
      assertEquals(wp.get(0).getAsInt(), e.getKey(), what + ": wire order");
      assertEquals(steps(wp.get(1).getAsJsonArray()), e.getValue(), what + " wire " + e.getKey());
    }
  }

  static void assertTouched(JsonObject want, Map<Integer, List<Relax.Touch>> got, String what) {
    assertEquals(want.size(), got.size(), what);
    for (var e : want.entrySet()) {
      int w = Integer.parseInt(e.getKey());
      JsonArray rows = e.getValue().getAsJsonArray();
      List<Relax.Touch> mine = got.get(w);
      assertEquals(rows.size(), mine.size(), what + " wire " + w);
      for (int i = 0; i < rows.size(); i++) {
        JsonArray r = rows.get(i).getAsJsonArray();
        Relax.Touch t = mine.get(i);
        String at = what + " wire " + w + " disc " + i;
        assertEquals(r.get(0).getAsInt(), t.place(), at);
        assertEquals(r.get(1).getAsDouble(), t.x(), Fixtures.TOL, at);
        assertEquals(r.get(2).getAsDouble(), t.y(), Fixtures.TOL, at);
        assertEquals(r.get(3).getAsDouble(), t.r(), Fixtures.TOL, at);
        assertEquals(r.get(4).getAsInt(), t.on(), at);
        Fixtures.assertPoint(Fixtures.point(r.get(5)), t.come(), at);
        Fixtures.assertPoint(Fixtures.point(r.get(6)), t.go(), at);
      }
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"demo", "grid", "escape", "channel", "escape5", "channel10", "escape4"})
  void sameAsPython(String name) throws Exception {
    JsonObject f = Fixtures.load("realize_" + name + ".json").getAsJsonObject();
    Board board = board(name);
    TopoState state = state(board, f);
    PlanarMap pmap = state.map;

    // Plain relaxation, and what it touched.
    Relax.Report report = new Relax.Report();
    Map<Integer, List<double[]>> lines = Relax.relax(state, board, null, report);
    Fixtures.assertLines(f.getAsJsonObject("relax"), lines, name + " relax");
    assertTouched(f.getAsJsonObject("touched"), report.touched, name + " touched");
    Map<Integer, Integer> wireNet = new LinkedHashMap<>();
    Map<Integer, int[]> wirePads = new LinkedHashMap<>();
    for (var e : state.wirePath.entrySet()) {
      List<Step> s = e.getValue();
      int a = pmap.edgeOwner[s.get(0).edge()];
      int b = pmap.edgeOwner[s.get(s.size() - 1).edge()];
      wireNet.put(e.getKey(), pmap.padNet.getOrDefault(a, -1));
      wirePads.put(e.getKey(), new int[] {a, b});
    }
    Fixtures.assertViolations(f.getAsJsonArray("drc"), Drc.check(board, lines, wireNet, 0), name + " drc");

    // Smoothing, lengths, teardrops of the smoothed traces.
    JsonObject sm = f.getAsJsonObject("smooth");
    Smooth.Result smoothed = Smooth.smooth(board, lines, wireNet, 0);
    Fixtures.assertLines(sm.getAsJsonObject("lines"), smoothed.polylines(), name + " smooth");
    assertEquals(sm.get("rounded").getAsInt(), smoothed.rounded(), name + " rounded");
    assertEquals(sm.get("kept").getAsInt(), smoothed.kept(), name + " kept");
    for (var e : f.getAsJsonObject("length").entrySet()) {
      assertEquals(e.getValue().getAsDouble(), Relax.polylineLength(lines.get(Integer.parseInt(e.getKey()))), Fixtures.TOL);
    }
    // (Not to 1e-9: at an outside turn of a few degrees, JTS's buffer merges the two offset points
    // when they are nearer than 5 % of the buffer distance, GEOS only when nearer than 0.1 %
    // (OffsetSegmentGenerator's OFFSET_SEGMENT_SEPARATION_FACTOR). On these boards that is up to
    // 4e-5 of the length.)
    double copper = f.get("copper_length").getAsDouble();
    assertEquals(copper, Relax.copperLength(new ArrayList<>(lines.values())), 1e-4 * copper, name + " copper");
    TeardropParityTest.assertTeardrops(
        f.getAsJsonObject("teardrops"),
        Teardrop.teardrops(board, smoothed.polylines(), wireNet, wirePads, 0),
        name + " teardrops");

    // The ends pressed against their pad edges.
    Relax.Report detect = new Relax.Report();
    detect.detectOnly = true;
    assertTrue(Relax.relax(state, board, null, detect).isEmpty());
    JsonArray wc = f.getAsJsonArray("clamped");
    assertEquals(wc.size(), detect.clamped.size(), name + " clamped");
    for (int i = 0; i < wc.size(); i++) {
      JsonArray c = wc.get(i).getAsJsonArray();
      assertEquals(
          new Relax.Clamped(c.get(0).getAsInt(), c.get(1).getAsBoolean(), c.get(2).getAsInt()),
          detect.clamped.get(i),
          name + " clamped " + i);
    }

    // Discs the repair would give: made as the Python made them, then pulled against.
    Map<Integer, Map<Relax.CutKey, Relax.Cut>> cuts = new LinkedHashMap<>();
    for (JsonElement me : f.getAsJsonArray("cuts_made")) {
      JsonArray m = me.getAsJsonArray();
      int w = m.get(0).getAsInt();
      double[] at = Fixtures.point(m.get(1));
      double x = m.get(2).getAsDouble();
      double y = m.get(3).getAsDouble();
      assertEquals(m.get(4).getAsBoolean(), Relax.cut(cuts, w, report.touched.get(w), at, x, y, 0.5), name + " cut " + w);
      assertEquals(m.get(5).getAsBoolean(), Relax.cut(cuts, w, report.touched.get(w), at, x, y, 0.4), name + " cut again " + w);
    }
    for (var e : f.getAsJsonObject("cuts").entrySet()) {
      List<Relax.Cut> mine = new ArrayList<>(cuts.get(Integer.parseInt(e.getKey())).values());
      mine.sort(Relax.CUT_ORDER);
      JsonArray want = e.getValue().getAsJsonArray();
      assertEquals(want.size(), mine.size());
      for (int i = 0; i < want.size(); i++) {
        JsonArray c = want.get(i).getAsJsonArray();
        Relax.Cut got = mine.get(i);
        String what = name + " cut of " + e.getKey();
        assertEquals(c.get(0).getAsInt(), got.place(), what);
        assertEquals(c.get(1).getAsInt(), got.until(), what);
        assertEquals(c.get(5).getAsBoolean(), got.left(), what);
        assertArrayEquals(
            new double[] {c.get(2).getAsDouble(), c.get(3).getAsDouble(), c.get(4).getAsDouble(), c.get(6).getAsDouble(),
              c.get(7).getAsDouble(), c.get(8).getAsDouble(), c.get(9).getAsDouble()},
            new double[] {got.x(), got.y(), got.r(), got.ox(), got.oy(), got.dx(), got.dy()},
            Fixtures.TOL,
            what);
      }
    }
    Relax.Report cutReport = new Relax.Report();
    Fixtures.assertLines(f.getAsJsonObject("relax_cut"), Relax.relax(state, board, cuts, cutReport), name + " relax with cuts");
    assertTouched(f.getAsJsonObject("touched_cut"), cutReport.touched, name + " touched with cuts");

    // Realisation with repair.
    JsonObject rz = f.getAsJsonObject("realize");
    Relax.Realized realized = Relax.realize(state, board);
    Fixtures.assertLines(rz.getAsJsonObject("lines"), realized.polylines(), name + " realize");
    Fixtures.assertViolations(rz.getAsJsonArray("violations"), realized.violations(), name + " realize violations");
    assertEquals(Fixtures.intMap(rz.getAsJsonObject("wire_net")), realized.wireNet(), name + " wire_net");

    // Straightening.
    JsonObject st = f.getAsJsonObject("straighten");
    Set<Integer> changed = Terminals.straighten(state, board);
    List<Integer> wantChanged = new ArrayList<>();
    for (JsonElement c : st.getAsJsonArray("changed")) {
      wantChanged.add(c.getAsInt());
    }
    assertEquals(wantChanged, new ArrayList<>(changed), name + " straightened");
    assertPaths(st.getAsJsonArray("paths"), state, name + " straightened paths");
    Fixtures.assertLines(st.getAsJsonObject("relax"), Relax.relax(state, board), name + " relax straightened");

    // Every end hopped round its pad as far as it goes.
    for (JsonElement he : f.getAsJsonArray("hops")) {
      JsonArray h = he.getAsJsonArray();
      int wire = h.get(0).getAsInt();
      boolean atStart = h.get(1).getAsBoolean();
      int side = h.get(2).getAsInt();
      List<Step> path = state.wirePath.get(wire);
      int edge = atStart ? path.get(0).edge() : path.get(path.size() - 1).edge();
      int vertex = pmap.edgeV[2 * edge + side];
      assertEquals(h.get(3).getAsInt(), vertex, name + " hop vertex " + h);
      assertEquals(h.get(4).getAsBoolean(), Terminals.hop(state, wire, atStart, vertex), name + " hop " + h);
      assertEquals(List.of(), state.invariantErrors(), name + " hop " + h);
    }
    JsonObject hopped = f.getAsJsonObject("hopped");
    assertPaths(hopped.getAsJsonArray("paths"), state, name + " hopped paths");
    Fixtures.assertLines(hopped.getAsJsonObject("relax"), Relax.relax(state, board), name + " relax hopped");
    Relax.Realized again = Relax.realize(state, board);
    Fixtures.assertLines(hopped.getAsJsonObject("realize").getAsJsonObject("lines"), again.polylines(), name + " realize hopped");
    Fixtures.assertViolations(
        hopped.getAsJsonObject("realize").getAsJsonArray("violations"), again.violations(), name + " realize hopped violations");
  }

  @org.junit.jupiter.api.Test
  void reversedStepsTwiceIsTheSame() {
    List<Step> steps = List.of(new Step(4, -1, -1, 0), new Step(7, 3, 1, 2), new Step(9, 5, 0, 1), new Step(11, 6, 2, 0));
    assertEquals(steps, Terminals.reversedSteps(Terminals.reversedSteps(steps)));
    assertEquals(new Step(11, -1, -1, 0), Terminals.reversedSteps(steps).get(0));
    assertEquals(new Step(9, 6, 2, 1), Terminals.reversedSteps(steps).get(1));
  }
}
