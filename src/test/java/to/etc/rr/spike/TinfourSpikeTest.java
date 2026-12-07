package to.etc.rr.spike;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tinfour.common.IConstraint;
import org.tinfour.common.LinearConstraint;
import org.tinfour.common.SimpleTriangle;
import org.tinfour.common.Vertex;
import org.tinfour.standard.IncrementalTin;

/**
 * Compares Tinfour's CDT with Triangle's on PSLGs dumped as JSON, one file a board, in the
 * directory {@code pslg.dir} (or {@code PSLG_DIR}) names; without one it does nothing.
 */
@Tag("spike")
class TinfourSpikeTest {
  @Test
  void compare() throws Exception {
    String dir = System.getProperty("pslg.dir", System.getenv("PSLG_DIR"));
    if (dir == null) return;
    for (String b : new String[] {"Word of RAM", "ALU", "ulx3s"}) {
      JsonObject root = JsonParser.parseReader(new FileReader(dir + "/" + b + ".json")).getAsJsonObject();
      int li = 0;
      for (var le : root.getAsJsonArray("layers")) {
        JsonObject l = le.getAsJsonObject();
        JsonArray vs = l.getAsJsonArray("verts");
        List<Vertex> verts = new ArrayList<>();
        for (int i = 0; i < vs.size(); i++) {
          JsonArray p = vs.get(i).getAsJsonArray();
          verts.add(new Vertex(p.get(0).getAsDouble(), p.get(1).getAsDouble(), 0.0, i));
        }
        long t0 = System.nanoTime();
        IncrementalTin tin = new IncrementalTin(1e-3);
        tin.add(verts, null);
        // One constraint per ring: chain the segments (each vertex has one successor in its ring).
        java.util.Map<Integer, List<Integer>> adj = new java.util.HashMap<>();
        for (var se : l.getAsJsonArray("segs")) {
          JsonArray s = se.getAsJsonArray();
          int a = s.get(0).getAsInt(), c = s.get(1).getAsInt();
          adj.computeIfAbsent(a, k -> new ArrayList<>()).add(c);
          adj.computeIfAbsent(c, k -> new ArrayList<>()).add(a);
        }
        Set<Long> used = new HashSet<>();
        List<IConstraint> cons = new ArrayList<>();
        for (var se : l.getAsJsonArray("segs")) {
          JsonArray s = se.getAsJsonArray();
          int a = s.get(0).getAsInt(), c = s.get(1).getAsInt();
          if (used.contains(key(a, c))) continue;
          List<Vertex> chain = new ArrayList<>();
          chain.add(verts.get(a));
          used.add(key(a, c));
          int prev = a, cur = c;
          while (true) {
            chain.add(verts.get(cur));
            int next = -1;
            for (int n : adj.get(cur)) if (n != prev && !used.contains(key(cur, n))) { next = n; break; }
            if (next < 0) break;
            used.add(key(cur, next));
            prev = cur;
            cur = next;
          }
          cons.add(new LinearConstraint(chain));
        }
        System.out.println("constraints: " + cons.size());
        tin.addConstraints(cons, false);
        Set<Long> javaEdges = new HashSet<>();
        int nt = 0;
        for (SimpleTriangle t : tin.triangles()) {
          if (t.isGhost()) continue;
          nt++;
          int a = t.getVertexA().getIndex(), bb = t.getVertexB().getIndex(), c = t.getVertexC().getIndex();
          javaEdges.add(key(a, bb));
          javaEdges.add(key(bb, c));
          javaEdges.add(key(a, c));
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        Set<Long> pyEdges = new HashSet<>();
        for (var te : l.getAsJsonArray("raw_tris")) {
          JsonArray t = te.getAsJsonArray();
          int a = t.get(0).getAsInt(), bb = t.get(1).getAsInt(), c = t.get(2).getAsInt();
          pyEdges.add(key(a, bb));
          pyEdges.add(key(bb, c));
          pyEdges.add(key(a, c));
        }
        Set<Long> onlyJ = new HashSet<>(javaEdges);
        onlyJ.removeAll(pyEdges);
        Set<Long> onlyP = new HashSet<>(pyEdges);
        onlyP.removeAll(javaEdges);
        int missingSegs = 0;
        for (var se : l.getAsJsonArray("segs")) {
          JsonArray s = se.getAsJsonArray();
          if (!javaEdges.contains(key(s.get(0).getAsInt(), s.get(1).getAsInt()))) missingSegs++;
        }
        System.out.printf(
            "%s layer %d: verts %d (tin %d, synthetic %d) tris java %d py %d; edges only-java %d only-py %d; missing segs %d; %d ms%n",
            b, li++, verts.size(), tin.getVertices().size(), tin.getSyntheticVertexCount(), nt,
            l.getAsJsonArray("raw_tris").size(), onlyJ.size(), onlyP.size(), missingSegs, ms);
      }
    }
  }

  private static long key(int a, int b) {
    return ((long) Math.min(a, b) << 32) | Math.max(a, b);
  }
}
