package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.rr.Parallel;
import to.etc.rr.plan.Candidates.Candidate;
import to.etc.rr.topo.CostParams;
import to.etc.rr.topo.PlanarMap;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Route;
import to.etc.rr.topo.Step;
import to.etc.rr.topo.TopoState;

/** Phase 2: commit in regret order (plan/commit.py, section 10). */
public final class Commit {
  private Commit() {}

  /** What the workers of a batch are given: the context and the selection. */
  private record Shared(
      Context ctx, Map<Integer, List<Candidate>> cands, Map<Integer, Integer> selection) {
    Shared copy() {
      return new Shared(ctx.copy(), cands, selection);
    }
  }

  private static long key(int layer, int gate) {
    return ((long) layer << 32) | (gate & 0xffffffffL);
  }

  /** Commits every unrouted connection it can. Returns the wire ids that failed. */
  public static List<Integer> commitAll(
      Context ctx, Map<Integer, List<Candidate>> cands, Map<Integer, Integer> selection) {
    CostParams params = ctx.params;
    Set<Integer> pending = new TreeSet<>(ctx.unrouted);
    Map<Long, Set<Integer>> users =
        new HashMap<>(); // (layer, gate) -> connections whose candidates use it
    for (int w : pending) {
      for (Candidate c : cands.getOrDefault(w, List.of())) {
        for (int g : c.path.gates) {
          users.computeIfAbsent(key(c.layer, g), k -> new HashSet<>()).add(w);
        }
      }
    }
    Map<Integer, Double> regrets = new HashMap<>();
    for (int w : pending) {
      regrets.put(w, regret(ctx, cands, w));
    }
    List<Integer> failed = new ArrayList<>();
    int total = pending.size();
    int size = Math.max(1, params.batch);
    Shared shared = new Shared(ctx, cands, selection);
    while (!pending.isEmpty()) {
      // The next batch in regret order, placed against one snapshot in parallel.
      List<Integer> order = new ArrayList<>(pending);
      order.sort(
          (x, y) -> {
            int p = Ripup.prizedFirst(ctx, x, y); // (a pair's first, with pairs)
            if (p != 0) {
              return p;
            }
            int c = Double.compare(-regrets.get(x), -regrets.get(y));
            return c != 0 ? c : Integer.compare(x, y);
          });
      List<Integer> chunk = new ArrayList<>(order.subList(0, Math.min(size, order.size())));
      pending.removeAll(chunk);
      List<Plan> routes =
          Parallel.run(Commit::placeTask, shared, chunk, ctx.workers, 2, Shared::copy);
      Set<Integer> dirty = new HashSet<>();
      for (int i = 0; i < chunk.size(); i++) {
        int w = chunk.get(i);
        Plan r = routes.get(i);
        Connection conn = ctx.conns.get(w);
        if (r != null && i > 0) {
          Plan again = Candidates.replay(ctx, conn, r);
          r = again != null ? again : placeTask(shared, w);
        }
        if (!Paths.place(ctx, conn, r)) {
          failed.add(w);
          continue;
        }
        for (Route piece : r.routes) {
          for (int g : piece.gates()) {
            dirty.addAll(users.getOrDefault(key(piece.layer, g), Set.of()));
          }
        }
      }
      for (int d : dirty) { // only regrets touched by these commits
        if (pending.contains(d)) {
          regrets.put(d, regret(ctx, cands, d));
        }
      }
      ctx.report("commit", total - pending.size(), total);
    }
    return failed;
  }

  private static double currentCost(Context ctx, Candidate c, int net) {
    TopoState state = ctx.layers.get(c.layer).state;
    int over = 0;
    for (int g : c.path.gates) {
      if (state.load[g] + state.on(g, c.routeWeight, net) - state.cap[g] > 1e-9
          && !(state.usage(g) == 0 && ctx.layers.get(c.layer).pmap.gapNet(g) == net)) {
        over++;
      }
    }
    return c.score + ctx.params.presFac * over;
  }

  private static double regret(Context ctx, Map<Integer, List<Candidate>> cands, int w) {
    if (!ctx.options.regretOrder) {
      return -ctx.conns.get(w).airLen; // shortest first
    }
    List<Double> costs = new ArrayList<>();
    for (Candidate c : cands.getOrDefault(w, List.of())) {
      costs.add(currentCost(ctx, c, ctx.conns.get(w).netId));
    }
    costs.sort(Double::compare);
    if (costs.isEmpty()) {
      return Double.NEGATIVE_INFINITY; // nothing to lose: route last
    }
    if (costs.size() == 1) {
      return Double.POSITIVE_INFINITY; // only one option: route first
    }
    return costs.get(1) - costs.get(0);
  }

  private static Plan placeTask(Shared shared, int w) {
    Context ctx = shared.ctx();
    List<Candidate> cs = shared.cands().get(w);
    Integer sel = shared.selection().get(w);
    Candidate chosen = sel != null && cs != null && !cs.isEmpty() ? cs.get(sel) : null;
    return place(ctx, ctx.conns.get(w), chosen);
  }

  private static Search.Options corridor(Context ctx, Connection conn, Set<Integer> gates) {
    return Search.options()
        .params(ctx.params)
        .mode("corridor")
        .corridor(gates)
        .weight(conn.weight)
        .net(conn.netId);
  }

  private static Plan place(Context ctx, Connection conn, Candidate chosen) {
    if (chosen != null) {
      // 1. Replay the selected gate sequence through the feasibility rules.
      Layer layer = ctx.layers.get(chosen.layer);
      PlanarMap pmap = layer.pmap;
      TopoState state = layer.state;
      Set<Integer> gates = new HashSet<>();
      for (int g : chosen.path.gates) {
        gates.add(g);
      }
      Route r = Search.route(pmap, state, conn.src, conn.dst, corridor(ctx, conn, gates));
      if (r != null) {
        r.layer = chosen.layer;
        return Plan.onOneLayer(r);
      }
      // 2. Search a corridor around the candidate.
      Set<Integer> wide = new HashSet<>();
      List<Step> steps = chosen.route.steps;
      for (int i = 1; i < steps.size(); i++) {
        int t = steps.get(i).tri();
        for (int k = 0; k < 3; k++) {
          wide.add(pmap.triE[3 * t + k]);
        }
        for (int k = 0; k < 3; k++) {
          int n = pmap.triN[3 * t + k];
          if (n >= 0) {
            for (int j = 0; j < 3; j++) {
              wide.add(pmap.triE[3 * n + j]);
            }
          }
        }
      }
      r = Search.route(pmap, state, conn.src, conn.dst, corridor(ctx, conn, wide));
      if (r != null) {
        r.layer = chosen.layer;
        return Plan.onOneLayer(r);
      }
    }
    // 3. Unrestricted search.
    return Candidates.bestRoute(ctx, conn);
  }
}
