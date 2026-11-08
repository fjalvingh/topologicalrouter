package to.etc.weaveengine.plan;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.geom.Triangulate;
import to.etc.weaveengine.plan.Candidates.Candidate;
import to.etc.weaveengine.realize.Drc;
import to.etc.weaveengine.realize.Relax;
import to.etc.weaveengine.realize.Relax.Realized;
import to.etc.weaveengine.realize.Terminals;
import to.etc.weaveengine.topo.CostParams;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Runs;
import to.etc.weaveengine.topo.Site;
import to.etc.weaveengine.topo.Sites;
import to.etc.weaveengine.topo.Step;
import to.etc.weaveengine.topo.TopoState;

/**
 * The plan phases run as tools/dump_plan.py runs them (as {@code router._route_once} does, up to
 * the design-rule repair), with what each decided written in the dump's own shape.
 */
final class PlanRun {
  private PlanRun() {}

  /** The layers of a board, each map built from the Python's triangulation in {@code maps}. */
  static List<Layer> layers(Board board, JsonArray maps) {
    List<Layer> out = new ArrayList<>();
    for (int i = 0; i < board.layers.size(); i++) {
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
      PlanarMap pmap = PlanarMap.build(board, i, fs -> Triangulate.fromKept(fs, verts, tris, 1e-7));
      out.add(new Layer(i, board.layers.get(i), pmap));
    }
    return out;
  }

  /** The router's {@code _realize}: every layer's ends straightened, then its geometry. */
  static Realized realize(Context ctx) {
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>();
    List<Drc.Violation> violations = new ArrayList<>();
    Map<Integer, Integer> wireNet = new LinkedHashMap<>();
    for (Layer layer : ctx.layers) {
      Board board = ctx.boardWithVias();
      Set<Integer> changed = Terminals.straighten(layer.state, board);
      Realized r = Relax.realize(layer.state, board);
      for (int w : changed) {
        layer.paths.put(w, Runs.pathFromSteps(layer.pmap, layer.state.wirePath.get(w)));
      }
      lines.putAll(r.polylines());
      violations.addAll(r.violations());
      wireNet.putAll(r.wireNet());
    }
    return new Realized(lines, violations, wireNet);
  }

  /** The phases on {@code board}, with {@code workers} workers: the dump of tools/dump_plan.py. */
  static JsonObject run(Board board, JsonArray maps, Integer workers) {
    return run(board, maps, workers, 1);
  }

  /**
   * The same with {@code batch} connections placed at a time against one snapshot (params.batch).
   */
  static JsonObject run(Board board, JsonArray maps, Integer workers, int batch) {
    List<Layer> layers = layers(board, maps);
    JsonObject out = new JsonObject();
    Context.Decomposed d = Context.decompose(board, layers);
    JsonArray pairs = new JsonArray();
    for (Context.NetPair p : d.pairs()) {
      pairs.add(ints(p.net(), p.a(), p.b()));
    }
    out.add("pairs", pairs);
    out.add("buried", ints(d.buried()));
    JsonArray events = new JsonArray();
    Context[] holder = new Context[1];
    Events sink =
        e -> {
          if (e.get("type").equals("progress")) {
            Context ctx = holder[0];
            JsonObject j = new JsonObject();
            for (var x : e.entrySet()) {
              if (!x.getKey().equals("type")) {
                j.add(x.getKey(), json(x.getValue()));
              }
            }
            JsonArray at = new JsonArray();
            at.add(ctx.violations());
            at.add(ctx.estimatedLength());
            at.add(ctx.unrouted.size());
            j.add("at", at);
            synchronized (events) {
              events.add(j);
            }
          }
        };
    Options options = new Options();
    options.portfolio = 1;
    CostParams params = CostParams.forMap(layers.get(0).pmap);
    params.batch = batch;
    Context ctx = new Context(board, layers, d.pairs(), params, options, 0, workers, null, sink);
    holder[0] = ctx;
    out.add("setup", setup(ctx));
    ctx.report("candidates");
    Map<Integer, List<Candidate>> cands = Candidates.generateAll(ctx);
    JsonArray jc = new JsonArray();
    for (var e : cands.entrySet()) {
      JsonArray cs = new JsonArray();
      for (Candidate c : e.getValue()) {
        JsonArray one = new JsonArray();
        one.add(c.layer);
        one.add(c.score);
        one.add(c.route.cost);
        one.add(c.route.length);
        one.add(ints(c.path.gates));
        cs.add(one);
      }
      JsonArray row = new JsonArray();
      row.add(e.getKey());
      row.add(cs);
      jc.add(row);
    }
    out.add("candidates", jc);
    ctx.report("global selection");
    Map<Integer, Integer> selection = Select.select(ctx, cands);
    JsonArray js = new JsonArray();
    for (var e : selection.entrySet()) {
      js.add(ints(e.getKey(), e.getValue()));
    }
    out.add("selection", js);
    List<Integer> failed = Commit.commitAll(ctx, cands, selection);
    JsonObject commit = new JsonObject();
    commit.add("failed", ints(failed));
    commit.add("state", state(ctx));
    out.add("commit", commit);
    Ripup.negotiate(ctx);
    out.add("negotiate", state(ctx));
    Ripup.settle(ctx, Set.of(), true);
    out.add("settle", state(ctx));
    Realized r = realize(ctx);
    JsonObject jr = new JsonObject();
    jr.add("geometry", geometry(ctx, r));
    jr.add("state", state(ctx));
    out.add("realize", jr);
    if (ctx.options.vias && ctx.options.slide) {
      Realized s = Slide.slide(ctx, r, PlanRun::realize);
      JsonObject jsl = new JsonObject();
      jsl.add("geometry", geometry(ctx, s));
      jsl.add("state", state(ctx));
      out.add("slide", jsl);
    }
    out.add("events", events);
    return out;
  }

  static JsonObject setup(Context ctx) {
    JsonObject s = new JsonObject();
    JsonObject p = new JsonObject();
    p.addProperty("pres_fac", ctx.params.presFac);
    p.addProperty("via_cost", ctx.params.viaCost);
    p.addProperty("lambda_x", ctx.params.lambdaX);
    s.add("params", p);
    s.add("pairs", ints(new TreeSet<>(ctx.pairs)));
    JsonArray conns = new JsonArray();
    for (var e : ctx.conns.entrySet()) {
      Connection c = e.getValue();
      JsonArray row = new JsonArray();
      row.add(e.getKey());
      row.add(c.netId);
      row.add(c.src);
      row.add(c.dst);
      row.add(c.airLen);
      row.add(c.weight);
      row.add(ints(c.layers));
      JsonObject air = new JsonObject();
      for (var a : c.airwire.entrySet()) {
        air.add(String.valueOf(a.getKey()), ints(a.getValue().gates));
      }
      row.add(air);
      JsonObject dem = new JsonObject();
      for (var a : c.demandGates.entrySet()) {
        dem.add(String.valueOf(a.getKey()), ints(new TreeSet<>(a.getValue())));
      }
      row.add(dem);
      conns.add(row);
    }
    s.add("conns", conns);
    JsonArray demand = new JsonArray();
    for (Layer l : ctx.layers) {
      JsonArray dl = new JsonArray();
      for (int e = 0; e < l.demand.length; e++) {
        if (l.demand[e] != 0.0) {
          JsonArray x = new JsonArray();
          x.add(e);
          x.add(l.demand[e]);
          dl.add(x);
        }
      }
      demand.add(dl);
    }
    s.add("demand", demand);
    return s;
  }

  static JsonArray steps(List<Step> steps) {
    JsonArray out = new JsonArray();
    for (Step s : steps) {
      out.add(ints(s.edge(), s.tri(), s.corner(), s.slot()));
    }
    return out;
  }

  /** What the phases decided, as it stands (after checking the topological invariant, 7.2). */
  static JsonObject state(Context ctx) {
    for (Layer layer : ctx.layers) {
      List<String> errors = layer.state.invariantErrors();
      if (!errors.isEmpty()) {
        throw new AssertionError("layer " + layer.index + ": " + errors);
      }
    }
    JsonArray layers = new JsonArray();
    for (Layer layer : ctx.layers) {
      TopoState st = layer.state;
      PlanarMap pmap = layer.pmap;
      int n = pmap.numEdges;
      JsonObject l = new JsonObject();
      JsonArray wires = new JsonArray();
      for (var e : st.wirePath.entrySet()) {
        JsonArray row = new JsonArray();
        row.add(e.getKey());
        row.add(steps(e.getValue()));
        wires.add(row);
      }
      l.add("wires", wires);
      l.add("paths", ints(layer.paths.keySet()));
      JsonArray sites = new JsonArray();
      for (var e : pmap.sites.entrySet()) {
        Site s = e.getValue();
        JsonArray row = new JsonArray();
        row.add(e.getKey());
        row.add(s.centre[0]);
        row.add(s.centre[1]);
        row.add(s.net);
        row.add(s.keep);
        row.add(s.active());
        sites.add(row);
      }
      l.add("sites", sites);
      l.addProperty("edges", n);
      l.addProperty("triangles", pmap.numTriangles);
      l.addProperty("log", Sites.log(pmap).size());
      l.add("load", doubles(st.load, n));
      l.add("cap", doubles(st.cap, n));
      JsonArray hist = new JsonArray();
      for (int e = 0; e < n; e++) {
        if (st.hist[e] != 0.0) {
          JsonArray x = new JsonArray();
          x.add(e);
          x.add(st.hist[e]);
          hist.add(x);
        }
      }
      l.add("hist", hist);
      JsonArray demand = new JsonArray();
      for (int e = 0; e < Math.min(n, layer.demand.length); e++) {
        if (layer.demand[e] != 0.0) {
          JsonArray x = new JsonArray();
          x.add(e);
          x.add(layer.demand[e]);
          demand.add(x);
        }
      }
      l.add("demand", demand);
      l.add("overflowed", ints(st.overflowedGates()));
      layers.add(l);
    }
    JsonObject s = new JsonObject();
    s.add("unrouted", ints(new TreeSet<>(ctx.unrouted))); // (sorted, as the dump has it)
    s.addProperty("violations", ctx.violations());
    s.addProperty("length", ctx.estimatedLength());
    s.addProperty("rounds", ctx.rounds);
    s.addProperty("pres_fac", ctx.params.presFac);
    s.add("next", ints(ctx.nextWire, ctx.nextPad));
    JsonArray conns = new JsonArray();
    for (var e : ctx.conns.entrySet()) {
      Connection c = e.getValue();
      JsonArray row = new JsonArray();
      row.add(e.getKey());
      row.add(c.layer == null ? JsonNull.INSTANCE : new JsonPrimitive(c.layer));
      row.add(ints(c.pieces));
      row.add(ints(c.sites));
      row.add(c.parent == null ? JsonNull.INSTANCE : new JsonPrimitive(c.parent));
      row.add(c.src);
      row.add(c.dst);
      row.add(c.fails);
      row.add(c.dead);
      row.add(c.airLen);
      conns.add(row);
    }
    s.add("conns", conns);
    JsonArray copper = new JsonArray();
    for (var e : ctx.copper().entrySet()) {
      JsonArray x = new JsonArray();
      x.add(e.getKey());
      x.add(e.getValue());
      copper.add(x);
    }
    s.add("copper", copper);
    s.add("layers", layers);
    return s;
  }

  static JsonObject geometry(Context ctx, Realized r) {
    JsonObject g = new JsonObject();
    JsonArray lines = new JsonArray();
    for (int w : new TreeSet<>(r.polylines().keySet())) {
      JsonArray pts = new JsonArray();
      for (double[] p : r.polylines().get(w)) {
        JsonArray q = new JsonArray();
        q.add(p[0]);
        q.add(p[1]);
        pts.add(q);
      }
      JsonArray row = new JsonArray();
      row.add(w);
      row.add(pts);
      lines.add(row);
    }
    g.add("lines", lines);
    List<JsonArray> vs = new ArrayList<>();
    for (Drc.Violation v : r.violations()) {
      JsonArray row = new JsonArray();
      row.add(v.kind);
      row.add(ints(new TreeSet<>(java.util.Arrays.stream(v.wires).boxed().toList())));
      vs.add(row);
    }
    vs.sort(
        (a, b) -> {
          int c = a.get(0).getAsString().compareTo(b.get(0).getAsString());
          if (c != 0) {
            return c;
          }
          JsonArray x = a.get(1).getAsJsonArray();
          JsonArray y = b.get(1).getAsJsonArray();
          for (int i = 0; i < Math.min(x.size(), y.size()); i++) {
            c = Integer.compare(x.get(i).getAsInt(), y.get(i).getAsInt());
            if (c != 0) {
              return c;
            }
          }
          return Integer.compare(x.size(), y.size());
        });
    JsonArray jv = new JsonArray();
    vs.forEach(jv::add);
    g.add("violations", jv);
    JsonArray vias = new JsonArray();
    for (var e : ctx.layers.get(0).pmap.sites.entrySet()) {
      if (e.getValue().active()) {
        JsonArray row = new JsonArray();
        row.add(e.getKey());
        row.add(e.getValue().centre[0]);
        row.add(e.getValue().centre[1]);
        vias.add(row);
      }
    }
    g.add("vias", vias);
    return g;
  }

  static JsonArray doubles(double[] a, int n) {
    JsonArray out = new JsonArray();
    for (int i = 0; i < n; i++) {
      out.add(a[i]);
    }
    return out;
  }

  static JsonArray ints(int... a) {
    JsonArray out = new JsonArray();
    for (int x : a) {
      out.add(x);
    }
    return out;
  }

  static JsonArray ints(Iterable<Integer> a) {
    JsonArray out = new JsonArray();
    for (int x : a) {
      out.add(x);
    }
    return out;
  }

  static JsonElement json(Object v) {
    if (v == null) {
      return JsonNull.INSTANCE;
    }
    if (v instanceof Number n) {
      return new JsonPrimitive(n);
    }
    if (v instanceof Boolean b) {
      return new JsonPrimitive(b);
    }
    return new JsonPrimitive(v.toString());
  }

  /**
   * Compares two dumps: the same shape, the same ints and strings, numbers within {@code tol}
   * (relative to their size, at least 1). Returns the first difference, or null.
   */
  static String differ(String at, JsonElement want, JsonElement got, double tol) {
    if (want.isJsonNull() || got.isJsonNull()) {
      return want.isJsonNull() && got.isJsonNull() ? null : at + ": " + want + " != " + got;
    }
    if (want.isJsonArray()) {
      if (!got.isJsonArray()) {
        return at + ": not a list";
      }
      JsonArray a = want.getAsJsonArray();
      JsonArray b = got.getAsJsonArray();
      for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
        String d = differ(at + "[" + i + "]", a.get(i), b.get(i), tol);
        if (d != null) {
          return d;
        }
      }
      return a.size() == b.size() ? null : at + ": " + a.size() + " entries, not " + b.size();
    }
    if (want.isJsonObject()) {
      if (!got.isJsonObject()) {
        return at + ": not an object";
      }
      JsonObject a = want.getAsJsonObject();
      JsonObject b = got.getAsJsonObject();
      for (var e : a.entrySet()) {
        if (!b.has(e.getKey())) {
          return at + "." + e.getKey() + ": missing";
        }
        String d = differ(at + "." + e.getKey(), e.getValue(), b.get(e.getKey()), tol);
        if (d != null) {
          return d;
        }
      }
      for (String k : b.keySet()) {
        if (!a.has(k)) {
          return at + "." + k + ": not expected";
        }
      }
      return null;
    }
    JsonPrimitive a = want.getAsJsonPrimitive();
    JsonPrimitive b = got.getAsJsonPrimitive();
    if (a.isNumber() && b.isNumber()) {
      double x = a.getAsDouble();
      double y = b.getAsDouble();
      if (x == y || Math.abs(x - y) <= tol * Math.max(1.0, Math.abs(x))) {
        return null;
      }
      return at + ": " + x + " != " + y;
    }
    return a.equals(b) ? null : at + ": " + a + " != " + b;
  }
}
