package to.etc.weaveengine.topo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.TestBoards;
import to.etc.weaveengine.bench.Generators;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.Triangulate;

/**
 * The searches of tools/dump_search.py against the Python's: on the maps of the synthetic boards,
 * built from the Python's own triangulation (Triangle and Tinfour choose differently between the
 * diagonals of cocircular points), the same searches one after another, each route inserted before
 * the next, must give the same routes: the same costs and lengths (to 1e-9), the same steps (gates,
 * triangles, corners, slots), the same blocking wires, the same reach.
 */
class SearchParityTest {
  @Test
  void sameAsPython() throws Exception {
    JsonObject want;
    try (var in = getClass().getResourceAsStream("/parity/search_synthetic.json")) {
      want = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    Map<String, Board> boards = new LinkedHashMap<>(Generators.syntheticSuite());
    boards.put("demo", TestBoards.demoBoard());
    boards.put("multi", multiBoard());
    int searches = 0;
    int found = 0;
    for (var be : boards.entrySet()) {
      Board b = be.getValue();
      JsonArray layers = want.getAsJsonArray(be.getKey());
      for (int layer = 0; layer < b.layers.size(); layer++) {
        JsonObject w = layers.get(layer).getAsJsonObject();
        String what = be.getKey() + " layer " + layer;
        JsonArray wt = w.getAsJsonArray("tris");
        int[][] raw = new int[wt.size()][];
        for (int t = 0; t < raw.length; t++) {
          JsonArray r = wt.get(t).getAsJsonArray();
          raw[t] = new int[] {r.get(0).getAsInt(), r.get(1).getAsInt(), r.get(2).getAsInt()};
        }
        JsonArray wv = w.getAsJsonArray("verts");
        double[][] verts = new double[wv.size()][];
        for (int v = 0; v < verts.length; v++) {
          JsonArray p = wv.get(v).getAsJsonArray();
          verts[v] = new double[] {p.get(0).getAsDouble(), p.get(1).getAsDouble()};
        }
        PlanarMap pmap = PlanarMap.build(b, layer, fs -> Triangulate.fromKept(fs, verts, raw, 1e-7));
        // The same map, vertex for vertex and triangle for triangle.
        assertEquals(wv.size(), pmap.numVertices, what);
        for (int v = 0; v < pmap.numVertices; v++) {
          JsonArray p = wv.get(v).getAsJsonArray();
          assertEquals(p.get(0).getAsDouble(), pmap.vx[v], 0.0, what + " vertex " + v);
          assertEquals(p.get(1).getAsDouble(), pmap.vy[v], 0.0, what + " vertex " + v);
        }
        assertEquals(raw.length, pmap.numTriangles, what);
        for (int t = 0; t < raw.length; t++) {
          for (int k = 0; k < 3; k++) {
            assertEquals(raw[t][k], pmap.triV[3 * t + k], what + " triangle " + t);
          }
        }
        TopoState state = new TopoState(pmap);
        CostParams params = CostParams.forMap(pmap);
        JsonObject wp = w.getAsJsonObject("params");
        assertEquals(wp.get("cross_penalty").getAsDouble(), params.crossPenalty, 1e-12, what);
        assertEquals(wp.get("via_cost").getAsDouble(), params.viaCost, 1e-12, what);
        Search.Route last = null;
        int i = 0;
        for (JsonElement se : w.getAsJsonArray("searches")) {
          JsonObject s = se.getAsJsonObject();
          String at = what + " search " + i++;
          int kind = s.get("kind").getAsInt();
          Integer src = s.get("src").isJsonNull() ? null : s.get("src").getAsInt();
          int dst = s.get("dst").getAsInt();
          int net = s.get("net").getAsInt();
          Search.Options o = Search.options();
          switch (kind) {
            case 0 -> {}
            case 1 -> o.params(params).hardCap(true).net(net);
            case 2 -> o.params(params).net(net).through(true);
            case 3 -> o.params(params).mode("relaxed");
            case 4 -> o.params(params).net(net).reach(true);
            case 5 -> {
              Map<Integer, Double> pen = new LinkedHashMap<>();
              for (JsonElement pe : s.getAsJsonArray("penalty")) {
                pen.put(pe.getAsJsonArray().get(0).getAsInt(), pe.getAsJsonArray().get(1).getAsDouble());
              }
              o.params(params).penalty(pen).net(net);
            }
            default -> {
              if (s.has("seeds")) {
                JsonArray sd = s.getAsJsonArray("seeds").get(0).getAsJsonArray();
                o.params(params).net(net).seeds(new Search.Seeds(new int[] {sd.get(0).getAsInt()},
                    new double[] {sd.get(1).getAsDouble()}, new double[] {sd.get(2).getAsDouble()},
                    new double[] {sd.get(3).getAsDouble()}));
              } else {
                o.params(params);
              }
            }
          }
          Search.Found f = Search.search(pmap, state, src, dst, o);
          checkRoute(at, s.get("route"), f.route());
          if (s.has("reach")) {
            JsonObject wr = s.getAsJsonObject("reach");
            assertNotNull(f.reach(), at);
            int finite = 0;
            List<Integer> fin = new ArrayList<>();
            for (int t = 0; t < f.reach().best.length; t++) {
              if (Double.isFinite(f.reach().best[t])) {
                finite++;
                fin.add(t);
              }
            }
            assertEquals(wr.get("finite").getAsInt(), finite, at + " triangles reached");
            JsonArray wb = wr.getAsJsonArray("best");
            for (int z = 0; z < wb.size(); z++) {
              JsonArray tb = wb.get(z).getAsJsonArray();
              assertEquals(tb.get(0).getAsInt(), (int) fin.get(z), at);
              assertEquals(tb.get(1).getAsDouble(), f.reach().best[fin.get(z)], 1e-9, at + " best");
            }
            assertEquals(wr.getAsJsonArray("pads").size(), f.reach().pads.size(), at);
            if (wr.has("route_to")) {
              int t = wr.getAsJsonArray("route_to").get(0).getAsInt();
              checkRoute(at + " route_to", wr.getAsJsonArray("route_to").get(1), f.reach().routeTo(t));
            }
          }
          Search.Route r = f.route();
          if (s.has("inserted")) {
            assertNotNull(r, at);
            state.insert(s.get("inserted").getAsInt(), r.steps, 1.0, net >= 0 ? net : null);
            last = r;
            found++;
          }
          searches++;
        }
        assertTrue(state.checkInvariants(), what);
        if (last != null) {
          System.out.println(what + ": " + i + " searches the same");
        }
        if (w.has("sites")) {
          int wire = 0;
          for (int k : state.wirePath.keySet()) {
            wire = Math.max(wire, k);
          }
          withSites(what, b, pmap, state, wire, w.getAsJsonObject("sites"));
        }
      }
    }
    System.out.println("search parity: " + searches + " searches, " + found + " inserted");
  }

  /** tests/conftest.py's grid board, but with nets of four or five pads (tools/dump_search.py). */
  static Board multiBoard() {
    Board board = TestBoards.gridBoard(6, 10.0, 4, 1.0);
    for (var pad : board.pads) {
      pad.netId = pad.padId % 8;
    }
    return board;
  }

  /** dump_search.py ``with_sites``: sites made, woken, routed to, moved and deleted. */
  private static void withSites(String what, Board board, PlanarMap pmap, TopoState state, int wire, JsonObject w) {
    to.etc.weaveengine.util.PyRandom rng = new to.etc.weaveengine.util.PyRandom(77);
    double keep = Sites.keepOff(board.rules);
    List<Integer> order = new ArrayList<>();
    for (int t = 0; t < pmap.numTriangles; t++) {
      order.add(t);
    }
    rng.shuffle(order);
    List<Site> made = new ArrayList<>();
    JsonArray steps = w.getAsJsonArray("steps");
    int at = 0;
    for (int t : order) {
      if (made.size() >= 8) {
        break;
      }
      if (Sites.room(pmap, t, Sites.incentre(pmap, t)) > 0.3) {
        JsonArray st = steps.get(at++).getAsJsonArray();
        try {
          made.add(Sites.create(pmap, state, t, Sites.incentre(pmap, t)));
          assertEquals("site", st.get(0).getAsString(), what + " site at " + t);
          assertEquals(st.get(1).getAsInt(), t, what);
          assertEquals(st.get(2).getAsInt(), made.getLast().pad, what);
          assertEquals(st.get(3).getAsInt(), made.getLast().spokes.size(), what + " spokes (flips)");
        } catch (IllegalArgumentException ex) {
          assertEquals("refused", st.get(0).getAsString(), what + " site at " + t);
        }
      }
    }
    List<Integer> pads = new ArrayList<>(new TreeSet<>(pmap.padEdges.keySet()));
    pads.removeIf(pmap.sites::containsKey);
    for (int k = 0; k < made.size(); k++) {
      Site site = made.get(k);
      if (k % 2 == 0 && Sites.fits(pmap, state, site, keep)) {
        Sites.setNet(pmap, state, site, 900 + k, keep);
        int a = pads.get((7 * k) % pads.size());
        Search.Route r = Search.route(pmap, state, a, site.pad, Search.options().hardCap(true).net(site.net));
        JsonArray st = steps.get(at++).getAsJsonArray();
        assertEquals("wake", st.get(0).getAsString(), what);
        checkRoute(what + " to site " + site.pad, st.get(2), r);
        if (r != null) {
          state.insert(++wire, r.steps, 1.0, site.net);
        }
      }
    }
    wire = search(what, pmap, state, rng, pads, steps, at, 10, wire);
    at += 10;
    for (Site site : made) {
      JsonArray st = steps.get(at++).getAsJsonArray();
      if (site.active()) {
        double reach = Double.POSITIVE_INFINITY;
        for (int e : site.spokes) {
          reach = Math.min(reach, pmap.edgeLen[e]);
        }
        double angle = rng.random() * 2 * Math.PI;
        double[] point = {site.centre[0] + 0.2 * reach * Math.cos(angle), site.centre[1] + 0.2 * reach * Math.sin(angle)};
        assertEquals("move", st.get(0).getAsString(), what);
        assertEquals(st.get(2).getAsBoolean(), Sites.move(pmap, state, site, point), what + " move " + site.pad);
      } else {
        assertEquals("delete", st.get(0).getAsString(), what);
        assertEquals(st.get(2).getAsBoolean(), Sites.delete(pmap, state, site), what + " delete " + site.pad);
      }
    }
    search(what, pmap, state, rng, pads, steps, at, 6, wire);
    assertTrue(state.checkInvariants(), what);
    compare(what, w.getAsJsonObject("after"), pmap, state);
    System.out.println(what + ": the same after " + steps.size() + " steps with sites");
  }

  private static int search(String what, PlanarMap pmap, TopoState state, to.etc.weaveengine.util.PyRandom rng,
      List<Integer> pads, JsonArray steps, int at, int n, int wire) {
    for (int k = 0; k < n; k++) {
      List<Integer> ab = rng.sample(pads, 2);
      Search.Route r = Search.route(pmap, state, ab.get(0), ab.get(1), Search.options().hardCap(true));
      JsonArray st = steps.get(at + k).getAsJsonArray();
      assertEquals(st.get(1).getAsInt(), (int) ab.get(0), what);
      assertEquals(st.get(2).getAsInt(), (int) ab.get(1), what);
      checkRoute(what + " search among sites " + k, st.get(3), r);
      if (r != null) {
        state.insert(++wire, r.steps);
      }
    }
    return wire;
  }

  /** The map and the state against the Python's fingerprint: ids exactly, numbers to 1e-9. */
  private static void compare(String what, JsonObject f, PlanarMap m, TopoState s) {
    m.catchUp();
    int nt = m.numTriangles;
    int ne = m.numEdges;
    assertEquals(f.getAsJsonArray("tri_v").size(), nt, what + " triangles");
    assertEquals(f.getAsJsonArray("edge_v").size(), ne, what + " edges");
    ints(what + " tri_v", f.getAsJsonArray("tri_v"), m.triV, 3);
    ints(what + " tri_e", f.getAsJsonArray("tri_e"), m.triE, 3);
    ints(what + " tri_n", f.getAsJsonArray("tri_n"), m.triN, 3);
    ints(what + " edge_v", f.getAsJsonArray("edge_v"), m.edgeV, 2);
    ints(what + " edge_t", f.getAsJsonArray("edge_t"), m.edgeT, 2);
    ints(what + " kind", f.getAsJsonArray("kind"), m.edgeKind, 1);
    ints(what + " owner", f.getAsJsonArray("owner"), m.edgeOwner, 1);
    int exact = 0;
    int all = 0;
    StringBuilder differ = new StringBuilder();
    for (String name : new String[] {"len", "width", "cap", "load", "vx", "vy"}) {
      double[] got = switch (name) {
        case "len" -> m.edgeLen;
        case "width" -> m.edgeWidth;
        case "cap" -> s.cap;
        case "load" -> s.load;
        case "vx" -> m.vx;
        default -> m.vy;
      };
      JsonArray want = f.getAsJsonArray(name);
      int was = exact;
      for (int i = 0; i < want.size(); i++) {
        double wv = want.get(i).getAsDouble();
        assertEquals(wv, got[i], 1e-9 * Math.max(1.0, Math.abs(wv)), what + " " + name + " " + i);
        exact += wv == got[i] ? 1 : 0;
        all++;
      }
      differ.append(' ').append(name).append(' ').append(want.size() - (exact - was));
    }
    JsonArray order = f.getAsJsonArray("order");
    for (int e = 0; e < ne; e++) {
      JsonArray row = order.get(e).getAsJsonArray();
      assertEquals(row.size(), s.gateOrder.get(e).size(), what + " gate " + e);
      for (int k = 0; k < row.size(); k++) {
        assertEquals(row.get(k).getAsInt(), s.gateOrder.get(e).get(k), what + " gate " + e);
      }
    }
    JsonArray corner = f.getAsJsonArray("corner");
    ints(what + " corner", corner, s.corner, 3);
    JsonObject paths = f.getAsJsonObject("paths");
    assertEquals(paths.size(), s.wirePath.size(), what + " wires");
    for (var pe : paths.entrySet()) {
      checkSteps(what + " wire " + pe.getKey(), pe.getValue().getAsJsonArray(), s.wirePath.get(Integer.parseInt(pe.getKey())));
    }
    JsonArray ws = f.getAsJsonArray("sites");
    assertEquals(ws.size(), m.sites.size(), what + " sites");
    int k = 0;
    for (Site site : m.sites.values()) {
      JsonArray x = ws.get(k++).getAsJsonArray();
      assertEquals(x.get(0).getAsInt(), site.pad, what + " site");
      List<Integer> spokes = new ArrayList<>(site.spokes);
      spokes.sort(null);
      List<Integer> wsp = new ArrayList<>();
      for (JsonElement e : x.get(1).getAsJsonArray()) {
        wsp.add(e.getAsInt());
      }
      assertEquals(wsp, spokes, what + " spokes of site " + site.pad);
      assertEquals(x.get(2).getAsInt(), site.net, what);
    }
    List<String> kinds = new ArrayList<>();
    for (Sites.LogEntry e : m.siteLog) {
      kinds.add(switch (e) {
        case Sites.SiteEntry x -> "site";
        case Sites.FlipEntry x -> "flip";
        case Sites.MoveEntry x -> "move";
        case Sites.DeleteEntry x -> "delete";
      });
    }
    List<String> wk = new ArrayList<>();
    for (JsonElement e : f.getAsJsonArray("log")) {
      wk.add(e.getAsString());
    }
    assertEquals(wk, kinds, what + " log");
    JsonArray free = f.getAsJsonArray("free");
    assertEquals(free.size(), m.freeSlots.size(), what + " free slots");
    for (int z = 0; z < free.size(); z++) {
      JsonArray slot = free.get(z).getAsJsonArray();
      int[][] mine = {m.freeSlots.get(z).verts(), m.freeSlots.get(z).edges(), m.freeSlots.get(z).tris()};
      for (int q = 0; q < 3; q++) {
        JsonArray ids = slot.get(q).getAsJsonArray();
        assertEquals(ids.size(), mine[q].length, what + " free slot " + z);
        for (int y = 0; y < ids.size(); y++) {
          assertEquals(ids.get(y).getAsInt(), mine[q][y], what + " free slot " + z);
        }
      }
    }
    System.out.println(what + ": " + exact + " of " + all + " numbers bit for bit the same (in the last bit:" + differ + ")");
  }

  private static void ints(String what, JsonArray want, int[] got, int width) {
    for (int i = 0; i < want.size(); i++) {
      JsonElement row = want.get(i);
      if (width == 1 && !row.isJsonArray()) {
        assertEquals(row.getAsInt(), got[i], what + " " + i);
        continue;
      }
      JsonArray r = row.getAsJsonArray();
      for (int k = 0; k < width; k++) {
        assertEquals(r.get(k).getAsInt(), got[width * i + k], what + " " + i);
      }
    }
  }

  private static void checkRoute(String at, JsonElement want, Search.Route got) {
    if (want.isJsonNull()) {
      assertNull(got, at + ": the Python found none");
      return;
    }
    assertNotNull(got, at + ": the Python found one");
    JsonObject w = want.getAsJsonObject();
    assertEquals(w.get("cost").getAsDouble(), got.cost, 1e-9, at + " cost");
    assertEquals(w.get("length").getAsDouble(), got.length, 1e-9, at + " length");
    assertEquals(w.get("seed").getAsInt(), got.seed, at + " seed");
    assertEquals(w.get("pad").getAsInt(), got.pad, at + " pad");
    checkSteps(at, w.getAsJsonArray("steps"), got.steps);
    TreeSet<Integer> wb = new TreeSet<>();
    for (JsonElement b : w.getAsJsonArray("blocking")) {
      wb.add(b.getAsInt());
    }
    assertEquals(wb, new TreeSet<>(got.blocking), at + " blocking");
    JsonArray wl = w.getAsJsonArray("lead");
    assertEquals(wl.size(), got.lead.size(), at + " lead");
    for (int k = 0; k < wl.size(); k++) {
      JsonObject p = wl.get(k).getAsJsonObject();
      assertEquals(p.get("length").getAsDouble(), got.lead.get(k).length, 1e-9, at + " lead length");
      assertEquals(p.get("pad").getAsInt(), got.lead.get(k).pad, at + " lead pad");
      checkSteps(at + " lead " + k, p.getAsJsonArray("steps"), got.lead.get(k).steps);
    }
  }

  private static void checkSteps(String at, JsonArray want, List<Step> got) {
    List<String> w = new ArrayList<>();
    for (JsonElement e : want) {
      JsonArray s = e.getAsJsonArray();
      w.add(new Step(s.get(0).getAsInt(), s.get(1).getAsInt(), s.get(2).getAsInt(), s.get(3).getAsInt()).toString());
    }
    List<String> g = new ArrayList<>();
    for (Step s : got) {
      g.add(s.toString());
    }
    assertEquals(w, g, at + " steps");
  }
}
