package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import to.etc.rr.Parallel;
import to.etc.rr.topo.Barrier;
import to.etc.rr.topo.CostParams;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Runs;
import to.etc.rr.topo.Runs.GatePath;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Route;
import to.etc.rr.topo.TopoState;

/**
 * Candidate generation and scoring (plan/candidates.py, design sections 9.1 - 9.5).
 *
 * <p>The layers of one connection are searched one after another; the connections themselves are
 * spread over the worker threads by {@link #generateAll}.
 */
public final class Candidates {
  private Candidates() {}

  /** One way for a connection, scored. */
  public static final class Candidate {
    public final Route route;
    public final GatePath path;
    public final int layer;
    public double score;

    /** Gate load of the connection. */
    public final double routeWeight;

    public Candidate(Route route, GatePath path, int layer, double routeWeight) {
      this.route = route;
      this.path = path;
      this.layer = layer;
      this.routeWeight = routeWeight;
    }
  }

  public static List<Candidate> generate(Context ctx, Connection conn) {
    return generate(ctx, conn, null, null);
  }

  /**
   * Up to K topologically distinct routes per usable layer on the current state (9.3): route,
   * penalise every gate of the result, search again. {@code first}, if given, is filled per layer
   * with the outcome of the plain search there, as {@link Paths#find} takes it.
   */
  public static List<Candidate> generate(
      Context ctx, Connection conn, Integer k, Map<Integer, Search.Found> first) {
    int kk = k == null ? ctx.params.K : k;
    List<Candidate> cands = new ArrayList<>();
    for (int li : conn.layers) {
      List<Route> routes = layerRoutes(ctx, conn, li, kk, first);
      PlanarMap pmap = ctx.layers.get(li).pmap;
      for (Route r : routes) {
        r.layer = li;
        Candidate cand = new Candidate(r, Runs.pathFromSteps(pmap, r.steps), li, conn.weight);
        cand.score = score(ctx, conn, cand);
        cands.add(cand);
      }
    }
    cands.sort((a, b) -> Double.compare(a.score, b.score)); // (stable)
    return cands;
  }

  private static Search.Options plain(Context ctx, Connection conn) {
    return Search.options().params(ctx.params).weight(conn.weight).net(conn.netId);
  }

  static List<Route> layerRoutes(
      Context ctx, Connection conn, int li, int k, Map<Integer, Search.Found> plain) {
    CostParams params = ctx.params;
    Layer layer = ctx.layers.get(li);
    PlanarMap pmap = layer.pmap;
    TopoState state = layer.state;
    Route first = null;
    if (plain
        != null) { // the search find starts with: it may go through pads of its net, which a
                   // candidate does not
      Search.Found f =
          Search.search(
              pmap, state, conn.src, conn.dst, plain(ctx, conn).reach(true).through(true));
      plain.put(li, f);
      first = f.route();
      if (first == null && f.none()) {
        // (it may go through pads of its net and still did not get there: without them, the search
        // below would run out the same way, over the whole layer once more)
        return List.of();
      }
    }
    if (first == null || !first.lead.isEmpty()) {
      first = Search.route(pmap, state, conn.src, conn.dst, plain(ctx, conn));
    }
    if (first == null) {
      return List.of();
    }
    Map<List<Integer>, Route> found = new LinkedHashMap<>();
    found.put(gates(first), first);
    double limit = (1.0 + params.alpha) * first.cost + 1e-9;
    Map<Integer, Double> penalty = new HashMap<>();
    Route last = first;
    for (int i = 0; i < 3 * k; i++) {
      if (found.size() >= k) {
        break;
      }
      double bump = params.alpha * Math.max(first.length, 1e-6) / last.steps.size();
      for (int g : last.gates()) {
        penalty.put(g, penalty.getOrDefault(g, 0.0) + bump);
      }
      Route r =
          Search.route(
              pmap, state, conn.src, conn.dst, plain(ctx, conn).penalty(new HashMap<>(penalty)));
      if (r == null) {
        break;
      }
      double s = 0.0;
      for (int g : r.gates()) {
        s += penalty.getOrDefault(g, 0.0);
      }
      r.cost -= s;
      last = r;
      if (r.cost > limit) {
        break;
      }
      found.putIfAbsent(gates(r), r);
    }
    return new ArrayList<>(found.values());
  }

  private static List<Integer> gates(Route r) {
    List<Integer> out = new ArrayList<>(r.steps.size());
    for (int g : r.gates()) {
      out.add(g);
    }
    return out;
  }

  /** Whole-path cost: in-search cost plus the lookahead terms of section 9. */
  public static double score(Context ctx, Connection conn, Candidate cand) {
    CostParams params = ctx.params;
    Options opts = ctx.options;
    Layer layer = ctx.layers.get(cand.layer);
    double total = cand.route.cost;
    if (opts.demand) {
      total += params.wD * demandOverflow(ctx, layer, conn, cand.path);
    }
    if (opts.lookahead) {
      // A barrier on one layer can be bypassed on another: scale by layer availability (9.5).
      double share = 1.0 / ctx.layers.size();
      total += share * params.lambdaX * airwireCrossings(ctx, layer, conn, cand.path);
      total += share * params.lambdaSever * severed(ctx, layer, conn, cand.path).size();
    }
    return total;
  }

  public static double demandOverflow(Context ctx, Layer layer, Connection conn, GatePath path) {
    double[] load = layer.state.load;
    double[] cap = layer.state.cap;
    double[] demand = layer.demand;
    Set<Integer> own =
        ctx.unrouted.contains(conn.wireId)
            ? conn.demandGates.getOrDefault(layer.index, Set.of())
            : Set.of();
    double share = conn.weight / Math.max(1, conn.layers.length);
    double total = 0.0;
    for (int g : path.gates) {
      double mine = layer.state.on(g, conn.weight, conn.netId); // (what it takes at this gate)
      double over = load[g] + demand[g] - (own.contains(g) ? share : 0.0) + mine - cap[g];
      if (over > 1e-9) {
        total += over;
      }
    }
    return total;
  }

  /** How many unrouted airwires this path separates (9.4). */
  public static int airwireCrossings(Context ctx, Layer layer, Connection conn, GatePath path) {
    Set<Integer> others = new TreeSet<>();
    for (int g : path.gates) {
      Set<Integer> at = layer.airIndex.get(g);
      if (at != null) {
        others.addAll(at);
      }
    }
    others.remove(conn.wireId);
    int n = 0;
    for (int o : others) {
      n += Runs.crossCount(layer.pmap, path, ctx.conns.get(o).airwire.get(layer.index));
    }
    return n;
  }

  /** Unrouted connections cut off by barrier loops this path would close (9.5). */
  public static Set<Integer> severed(Context ctx, Layer layer, Connection conn, GatePath path) {
    PlanarMap pmap = layer.pmap;
    TopoState state = layer.state;
    List<Barrier.Weld> welds = new ArrayList<>();
    welds.add(new Barrier.Weld(pmap.padObs.get(conn.src), pmap.padObs.get(conn.dst), path));
    for (int g : path.gates) {
      if (pmap.edgeKind[g] == PlanarMap.GATE && !state.full(g) && state.full(g, state.on(g, conn.weight, conn.netId))) {
        welds.add(
            new Barrier.Weld(pmap.vObs[pmap.edgeV[2 * g]], pmap.vObs[pmap.edgeV[2 * g + 1]], g));
      }
    }
    Set<Integer> cut = new TreeSet<>();
    for (Barrier.Loop loop : layer.barrier.trial(welds)) {
      Set<Integer> onLoop = new HashSet<>(loop.nodes());
      for (int wid : ctx.unrouted) {
        Connection other = ctx.conns.get(wid);
        GatePath air = other.airwire.get(layer.index);
        if (wid == conn.wireId || cut.contains(wid) || air == null) {
          continue;
        }
        if (onLoop.contains(pmap.padObs.get(other.src))
            || onLoop.contains(pmap.padObs.get(other.dst))) {
          continue;
        }
        int parity = 0;
        for (Object el : loop.elements()) {
          if (el instanceof GatePath gp) {
            parity += Runs.crossCount(pmap, gp, air);
          } else if (air.pos.containsKey((Integer) el)) {
            parity += 1;
          }
        }
        if ((parity & 1) != 0) {
          cut.add(wid);
        }
      }
    }
    return cut;
  }

  /** Cheapest in-search route on one layer, over the usable layers. */
  public static Route plainRoute(Context ctx, Connection conn) {
    Route best = null;
    for (int li : conn.layers) {
      Layer layer = ctx.layers.get(li);
      Route r = Search.route(layer.pmap, layer.state, conn.src, conn.dst, plain(ctx, conn));
      if (r != null && (best == null || r.cost < best.cost)) {
        r.layer = li;
        best = r;
      }
    }
    return best;
  }

  /**
   * Best route on the current state: on one layer under the full cost model (the lookahead terms of
   * section 9), or through vias if that is cheaper.
   */
  public static Plan bestRoute(Context ctx, Connection conn) {
    // the plain search on each layer: both ways start with it
    Map<Integer, Search.Found> first = ctx.vias() ? new LinkedHashMap<>() : null;
    Route direct;
    if (ctx.options.lookahead || ctx.options.demand) {
      List<Candidate> cands = generate(ctx, conn, ctx.params.kReroute, first);
      direct = cands.isEmpty() ? null : cands.get(0).route;
    } else {
      direct = plainRoute(ctx, conn);
    }
    Plan through = ctx.vias() ? Paths.find(ctx, conn, Paths.how().first(first)) : null;
    if (through != null
        && !through.joints.isEmpty()
        && (direct == null || through.cost < direct.cost)) {
      return through;
    }
    return direct != null ? Plan.onOneLayer(direct) : through;
  }

  /**
   * Phase 1 candidates for every connection. Read-only on the state, so the connections are spread
   * over workers (section 3 rule 7), each on its own copy of the context (the searches keep caches
   * in the maps).
   */
  public static Map<Integer, List<Candidate>> generateAll(Context ctx) {
    List<Integer> ids = new ArrayList<>(ctx.conns.keySet());
    List<List<Candidate>> found =
        Parallel.run(
            (Context c, Integer w) -> generate(c, c.conns.get(w)),
            ctx,
            ids,
            ctx.workers,
            2,
            Context::copy);
    Map<Integer, List<Candidate>> out = new LinkedHashMap<>();
    for (int i = 0; i < ids.size(); i++) {
      out.put(ids.get(i), found.get(i));
    }
    return out;
  }

  static Plan bestTask(Context ctx, int wireId) {
    return bestRoute(ctx, ctx.conns.get(wireId));
  }

  /**
   * The same gate sequence on the present state (slots recomputed), or null if it no longer fits. A
   * route in pieces is not replayed but planned again.
   */
  public static Plan replay(Context ctx, Connection conn, Plan path) {
    if (!path.joints.isEmpty()) {
      return null;
    }
    Route r = path.routes.get(0);
    Layer layer = ctx.layers.get(r.layer);
    Set<Integer> corridor = new HashSet<>();
    for (int g : r.gates()) {
      corridor.add(g);
    }
    Route again =
        Search.route(
            layer.pmap,
            layer.state,
            conn.src,
            conn.dst,
            plain(ctx, conn).mode("corridor").corridor(corridor));
    if (again == null) {
      return null;
    }
    again.layer = r.layer;
    return Plan.onOneLayer(again);
  }

  /** {@link #routeBatch(Context, List, BiFunction, BiConsumer)} with {@link #bestRoute}. */
  public static void routeBatch(
      Context ctx, List<Integer> wireIds, BiConsumer<Integer, Plan> sink) {
    routeBatch(ctx, wireIds, Candidates::bestTask, sink);
  }

  /**
   * Hands {@code sink} (wire id, route or null) for the unrouted connections {@code wireIds} (the
   * Python yields them).
   *
   * <p>Routes are computed for {@code params.batch} connections at a time against one snapshot of
   * the state, in parallel; the sink commits each route before the next one is handed it. A route
   * that an earlier commit of the same batch has invalidated is recomputed on the spot. The outcome
   * depends on the batch size but not on the number of workers.
   */
  public static void routeBatch(
      Context ctx,
      List<Integer> wireIds,
      BiFunction<Context, Integer, Plan> compute,
      BiConsumer<Integer, Plan> sink) {
    int size = Math.max(1, ctx.params.batch);
    for (int at = 0; at < wireIds.size(); at += size) {
      List<Integer> chunk = wireIds.subList(at, Math.min(at + size, wireIds.size()));
      List<Plan> routes = Parallel.run(compute, ctx, chunk, ctx.workers, 2, Context::copy);
      for (int i = 0; i < chunk.size(); i++) {
        int w = chunk.get(i);
        Plan r = routes.get(i);
        Connection conn = ctx.conns.get(w);
        if (r != null && i > 0) {
          Plan again = replay(ctx, conn, r);
          r = again != null ? again : bestRoute(ctx, conn);
        }
        sink.accept(w, r);
      }
    }
  }
}
