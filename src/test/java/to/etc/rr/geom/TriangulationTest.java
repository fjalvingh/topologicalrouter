package to.etc.rr.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.TestBoards;
import to.etc.rr.bench.Generators;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.topo.PlanarMap;

/** The triangulation of a board ({@link PlanarMap}): its soundness, its edges, their capacity. */
class TriangulationTest {
  /** Every boundary segment is an edge, no triangle in a hole, areas add up. */
  @Test
  void triangulationChecks() {
    Map<String, Board> boards = new LinkedHashMap<>(Generators.syntheticSuite());
    boards.put("demo", TestBoards.demoBoard());
    for (var e : boards.entrySet()) {
      FreeSpace fs = Inflate.preprocess(e.getValue(), 0);
      Triangulate.Result r = Triangulate.triangulate(fs);
      assertEquals(List.of(), Triangulate.checkTriangulation(fs, r.verts(), r.tris(), r.segs()), e.getKey());
      for (int o : r.vObs()) {
        assertTrue(o >= 0, e.getKey()); // no Steiner points: every vertex lies on an obstacle
      }
    }
  }

  @Test
  void edgeKindsAndTerminalOwnership() {
    Board board = TestBoards.demoBoard();
    PlanarMap pmap = PlanarMap.build(board, 0);
    Set<Integer> ids = new HashSet<>();
    for (Pad p : board.pads) {
      ids.add(p.padId);
    }
    assertEquals(ids, pmap.padEdges.keySet());
    for (int e = 0; e < pmap.numEdges; e++) {
      boolean twoSided = pmap.edgeT[2 * e + 1] >= 0;
      assertEquals(twoSided, pmap.edgeKind[e] == PlanarMap.GATE);
      assertEquals(pmap.edgeOwner[e] >= 0, pmap.edgeKind[e] == PlanarMap.TERMINAL);
      assertTrue(pmap.edgeU(e) < pmap.edgeVv(e));
    }
    // Terminal edges hug their own pad at the centreline keep-off distance (less what the map's
    // copper is grown short of it: Rules.mapShift, with atRule).
    for (var entry : pmap.padEdges.entrySet()) {
      Pad pad = board.pad(entry.getKey());
      for (int e : entry.getValue()) {
        assertTrue(pad.shape.distance(Geo.point(pmap.edgeMid[2 * e], pmap.edgeMid[2 * e + 1])) >= board.rules.inflation() - board.rules.mapShift() - 1e-6);
      }
    }
  }

  @Test
  void overlappingInflatedPadsMerge() {
    Board board = Board.rectangle(10, 10, new Rules(0.2, 0.2), null);
    board.pads.add(Pad.circle(0, 4.6, 5, 0.3, 0));
    board.pads.add(Pad.circle(1, 5.4, 5, 0.3, 1)); // gap 0.2 < 2 * inflation: no centreline fits
    PlanarMap pmap = PlanarMap.build(board, 0);
    assertEquals(pmap.padObs.get(0), pmap.padObs.get(1));
  }

  /**
   * A round pad's grown outline (its sixteen corners on one circle, mirrored pairs exactly so)
   * with a vertex 7 um outside one side, as ulx3s has with the corner cut: the side is no Delaunay
   * edge, and Tinfour, restoring the Delaunay property behind it, flips for ever between corners
   * that lie exactly on one circle. The triangulation ends all the same, with every side in it.
   */
  @Test
  void aRoundOutlineWithAVertexJustOutsideASideEnds() {
    double[][] ring = {
      {181.695003, -103.370561}, {181.525939, -103.201497}, {181.305046, -103.110000}, {181.065954, -103.110000},
      {180.845061, -103.201497}, {180.675997, -103.370561}, {180.584500, -103.591454}, {180.584500, -103.830546},
      {180.675997, -104.051439}, {180.845061, -104.220503}, {181.065954, -104.312000}, {181.305046, -104.312000},
      {181.525939, -104.220503}, {181.695003, -104.051439}, {181.786500, -103.830546}, {181.786500, -103.591454}};
    double[][] verts = new double[17][];
    int[] ids = new int[16];
    for (int i = 0; i < 16; i++) {
      verts[i] = ring[i];
      ids[i] = i;
    }
    verts[16] = new double[] {180.634, -103.454678};
    Triangulate.Pslg pslg =
        new Triangulate.Pslg(verts, new int[17], new java.util.HashMap<>(), new java.util.HashMap<>(), List.of(ids));
    List<int[]> tris = Triangulate.cdt(pslg);
    Set<Long> edges = new HashSet<>();
    for (int[] t : tris) {
      for (int i = 0; i < 3; i++) {
        edges.add(Triangulate.key(t[i], t[(i + 1) % 3]));
      }
    }
    for (int i = 0; i < 16; i++) {
      assertTrue(edges.contains(Triangulate.key(i, (i + 1) % 16)), "side " + i);
    }
  }

  /** cap = floor(w / (t + s)) + 1, walls 0, with the slanted-edge distance terms. */
  @Test
  void capacityFormula() {
    double[][] verts = {{0.0, 0.0}, {3.0, 4.0}, {0.0, 1.05}};
    int[][] edgeV = {{0, 1}, {0, 2}, {0, 2}};
    double[] edgeLen = {5.0, 1.05, 1.05};
    int[] kind = {PlanarMap.GATE, PlanarMap.GATE, PlanarMap.WALL_EDGE};
    int[] vObs = {1, 2, 3};
    Map<Integer, Geometry> geom = new LinkedHashMap<>();
    geom.put(1, Geo.ring(List.of(new double[] {0, 0}, new double[] {-1, 0}, new double[] {-1, -1})));
    geom.put(2, Geo.ring(List.of(new double[] {3, 4}, new double[] {0, 0.9}, new double[] {0, 4}))); // passes 0.9 from vertex 0
    geom.put(3, Geo.ring(List.of(new double[] {0, 1.05}, new double[] {-1, 2}, new double[] {0, 2})));
    int[] cap = Capacity.capacityFromWidth(Capacity.edgeWidth(verts, edgeV, edgeLen, kind, vObs, geom), kind, 0.5);
    assertEquals(List.of(2, 3, 0), java.util.Arrays.stream(cap).boxed().toList());
  }
}
