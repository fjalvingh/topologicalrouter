package to.etc.weaveengine.topo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.Triangulate;

/**
 * The maps of the topo tests built from the Python's own triangulation (tools/dump_test_maps.py):
 * Triangle and Tinfour choose differently between the diagonals of cocircular points, and a test
 * that depends on the map's detail (which site can be deleted) needs the very map the Python's test
 * runs on.
 */
final class PythonMaps {
  private PythonMaps() {}

  private static JsonObject all;

  /** The map of {@code board} (dumped as {@code name}), from the Python's triangulation. */
  static synchronized PlanarMap build(String name, Board board) {
    if (all == null) {
      try (var in = PythonMaps.class.getResourceAsStream("/parity/topo_test_maps.json")) {
        all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
    }
    return build(all.getAsJsonObject(name), board, 0);
  }

  /** A map from a dump of the Python's vertices and kept triangles. */
  static PlanarMap build(JsonObject w, Board board, int layer) {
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
    return PlanarMap.build(board, layer, fs -> Triangulate.fromKept(fs, verts, tris, 1e-7));
  }
}
