package to.etc.weaveengine.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.bench.Generators;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.FreeSpace;
import to.etc.weaveengine.geom.Inflate;

/**
 * The planar maps of the synthetic boards against the Python's (tools/dump_pmap.py): the same free
 * space, the same vertices, the same number of edges and triangles of each kind, the same pads.
 */
class PlanarMapParityTest {
  @Test
  void sameAsPython() throws Exception {
    JsonObject want;
    try (var in = getClass().getResourceAsStream("/parity/pmap_synthetic.json")) {
      want = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    Map<String, Board> boards = new LinkedHashMap<>(Generators.syntheticSuite());
    boards.put("demo", TestBoards.demoBoard());
    List<String> report = new ArrayList<>();
    for (var be : boards.entrySet()) {
      Board b = be.getValue();
      JsonArray layers = want.getAsJsonArray(be.getKey());
      for (int layer = 0; layer < b.layers.size(); layer++) {
        JsonObject w = layers.get(layer).getAsJsonObject();
        String what = be.getKey() + " layer " + layer;
        FreeSpace fs = Inflate.preprocess(b, layer);
        PlanarMap m = PlanarMap.build(b, layer);
        assertEquals(w.get("free_area").getAsDouble(), fs.free().getArea(), 1e-9, what);
        assertEquals(w.get("rings").getAsInt(), fs.rings().size(), what);
        int rv = 0;
        int term = 0;
        for (int r = 0; r < fs.rings().size(); r++) {
          rv += fs.rings().get(r).length - 1;
          for (int o : fs.ringOwner().get(r)) {
            term += o >= 0 ? 1 : 0;
          }
        }
        assertEquals(w.get("ring_vertices").getAsInt(), rv, what);
        assertEquals(w.get("terminal_segments").getAsInt(), term, what);
        assertEquals(w.get("verts").getAsInt(), m.numVertices, what);
        assertEquals(w.get("edges").getAsInt(), m.numEdges, what);
        assertEquals(w.get("tris").getAsInt(), m.numTriangles, what);
        int[] kinds = new int[3];
        for (int e = 0; e < m.numEdges; e++) {
          kinds[m.edgeKind[e]]++;
        }
        JsonArray wk = w.getAsJsonArray("kinds");
        for (int k = 0; k < 3; k++) {
          assertEquals(wk.get(k).getAsInt(), kinds[k], what + " kind " + k);
        }
        JsonObject pe = w.getAsJsonObject("pad_edges");
        assertEquals(pe.size(), m.padEdges.size(), what);
        for (var e : pe.entrySet()) {
          assertEquals(e.getValue().getAsInt(), m.padEdges.get(Integer.parseInt(e.getKey())).size(), what + " pad " + e.getKey());
        }
        for (var e : w.getAsJsonObject("pad_radius").entrySet()) {
          assertEquals(e.getValue().getAsDouble(), m.padRadius.get(Integer.parseInt(e.getKey())), 1e-12, what);
        }
        assertEquals(w.get("exit_windows").getAsInt(), m.exitWindow.size(), what);
        // Every vertex of the Java map is a vertex of the Python's (to 1e-9), and the other way round.
        JsonArray wv = w.getAsJsonArray("vertex_set");
        java.util.TreeMap<Double, List<double[]>> byX = new java.util.TreeMap<>();
        for (JsonElement pe2 : wv) {
          JsonArray p = pe2.getAsJsonArray();
          byX.computeIfAbsent(p.get(0).getAsDouble(), k -> new ArrayList<>()).add(new double[] {p.get(0).getAsDouble(), p.get(1).getAsDouble()});
        }
        int diff = 0;
        for (int v = 0; v < m.numVertices; v++) {
          boolean found = false;
          for (List<double[]> l : byX.subMap(m.vx[v] - 2e-9, true, m.vx[v] + 2e-9, true).values()) {
            for (double[] p : l) {
              found |= Math.abs(p[1] - m.vy[v]) <= 2e-9;
            }
          }
          if (!found) {
            if (diff < 5) {
              double best = 1e9;
              double[] bp = null;
              for (JsonElement pe3 : wv) {
                JsonArray p = pe3.getAsJsonArray();
                double d = Math.hypot(p.get(0).getAsDouble() - m.vx[v], p.get(1).getAsDouble() - m.vy[v]);
                if (d < best) {
                  best = d;
                  bp = new double[] {p.get(0).getAsDouble(), p.get(1).getAsDouble()};
                }
              }
              System.out.printf("DIFF %s: java (%.12f, %.12f) python (%.12f, %.12f) d=%g%n", what, m.vx[v], m.vy[v], bp[0], bp[1], best);
            }
            diff++;
          }
        }
        assertEquals(0, diff, what + ": vertices that differ");
        report.add(what + " ok: " + m.numVertices + " vertices, " + m.numTriangles + " triangles");
      }
    }
    report.forEach(System.out::println);
  }

  @SuppressWarnings("unused")
  private static double d(JsonElement e) {
    return e.getAsDouble();
  }
}
