package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import to.etc.weaveengine.io.Py;
import to.etc.weaveengine.plan.Candidates.Candidate;
import to.etc.weaveengine.topo.CostParams;
import to.etc.weaveengine.topo.Runs;
import to.etc.weaveengine.util.PyRandom;

/**
 * Phase 1: choose one candidate per connection for all connections at once (plan/select.py, section
 * 10).
 */
public final class Select {
  private Select() {}

  /** A candidate: connection and index among its candidates. */
  private record Key(int w, int ci) {}

  private record Pair(Key a, Key b) {}

  /** Iterated conditional modes with random restarts. Returns wire id -> candidate index. */
  public static Map<Integer, Integer> select(Context ctx, Map<Integer, List<Candidate>> cands) {
    CostParams params = ctx.params;
    List<Integer> ids = new ArrayList<>();
    for (var e : cands.entrySet()) {
      if (!e.getValue().isEmpty()) {
        ids.add(e.getKey());
      }
    }
    ids.sort(Integer::compare);
    if (ids.isEmpty()) {
      return new LinkedHashMap<>();
    }
    PyRandom rng = new PyRandom(ctx.seed);

    // Sparse conflict table between candidates of different connections that share a gate.
    Map<Long, List<Key>> byGate = new LinkedHashMap<>();
    for (int w : ids) {
      List<Candidate> cs = cands.get(w);
      for (int ci = 0; ci < cs.size(); ci++) {
        Candidate c = cs.get(ci);
        for (int g : c.path.gates) {
          byGate
              .computeIfAbsent(((long) c.layer << 32) | g, k -> new ArrayList<>())
              .add(new Key(w, ci));
        }
      }
    }
    Map<Key, Map<Key, Integer>> conflict = new HashMap<>();
    Set<Pair> seen = new HashSet<>();
    for (List<Key> users : byGate.values()) {
      for (int i = 0; i < users.size(); i++) {
        Key a = users.get(i);
        for (int j = i + 1; j < users.size(); j++) {
          Key b = users.get(j);
          if (a.w() == b.w() || !seen.add(new Pair(a, b))) {
            continue;
          }
          Candidate ca = cands.get(a.w()).get(a.ci());
          Candidate cb = cands.get(b.w()).get(b.ci());
          int n = Runs.crossCount(ctx.layers.get(ca.layer).pmap, ca.path, cb.path);
          if (n != 0) {
            conflict.computeIfAbsent(a, k -> new HashMap<>()).put(b, n);
            conflict.computeIfAbsent(b, k -> new HashMap<>()).put(a, n);
          }
        }
      }
    }

    // Gates as one number over all layers, and what each holds before this selection.
    int width = 0;
    for (Layer layer : ctx.layers) {
      width = Math.max(width, layer.pmap.numEdges);
    }
    int nl = ctx.layers.size();
    double[] held = new double[nl * width];
    double[] cap = new double[nl * width];
    for (int l = 0; l < nl; l++) {
      Layer layer = ctx.layers.get(l);
      for (int e = 0; e < layer.pmap.numEdges; e++) {
        held[l * width + e] = layer.state.load[e];
        cap[l * width + e] = layer.state.cap[e];
      }
    }
    Map<Integer, int[][]> keys = new HashMap<>();
    Map<Integer, Double> weight = new HashMap<>();
    for (int w : ids) {
      List<Candidate> cs = cands.get(w);
      int[][] k = new int[cs.size()][];
      for (int ci = 0; ci < cs.size(); ci++) {
        Candidate c = cs.get(ci);
        k[ci] = new int[c.path.gates.length];
        for (int i = 0; i < k[ci].length; i++) {
          k[ci][i] = c.layer * width + c.path.gates[i];
        }
      }
      keys.put(w, k);
      weight.put(w, ctx.conns.get(w).weight);
    }

    Icm icm = new Icm(params, cands, conflict, held, cap, keys, weight, ids, rng);
    Map<Integer, Integer> bestSel = null;
    Double bestCost = null;
    for (int restart = 0; restart < params.restarts + 1; restart++) {
      Map<Integer, Integer> sel = new LinkedHashMap<>();
      for (int w : ids) {
        sel.put(w, restart == 0 ? 0 : rng.randrange(cands.get(w).size()));
      }
      double cost = icm.run(sel);
      if (bestCost == null || cost < bestCost) {
        bestSel = new LinkedHashMap<>(sel);
        bestCost = cost;
      }
    }
    return bestSel;
  }

  private record Icm(
      CostParams params,
      Map<Integer, List<Candidate>> cands,
      Map<Key, Map<Key, Integer>> conflict,
      double[] held,
      double[] cap,
      Map<Integer, int[][]> keys,
      Map<Integer, Double> weight,
      List<Integer> ids,
      PyRandom rng) {

    double marginal(int w, int ci, Map<Integer, Integer> sel, Map<Integer, Double> load) {
      int crossings = 0;
      for (var e : conflict.getOrDefault(new Key(w, ci), Map.of()).entrySet()) {
        Integer s = sel.get(e.getKey().w());
        if (s != null && s == e.getKey().ci()) {
          crossings += e.getValue();
        }
      }
      double overflow = 0.0;
      double mine = weight.get(w);
      for (int key : keys.get(w)[ci]) {
        double over = held[key] + load.getOrDefault(key, 0.0) + mine - cap[key];
        if (over > 1e-9) {
          overflow += over;
        }
      }
      return cands.get(w).get(ci).score + params.lambdaConf * (crossings + overflow);
    }

    double run(Map<Integer, Integer> sel) {
      Map<Integer, Double> load = new LinkedHashMap<>();
      for (var e : sel.entrySet()) {
        for (int key : keys.get(e.getKey())[e.getValue()]) {
          load.put(key, load.getOrDefault(key, 0.0) + weight.get(e.getKey()));
        }
      }
      for (int round = 0; round < 30; round++) {
        boolean changed = false;
        List<Integer> visit = new ArrayList<>(ids);
        rng.shuffle(visit);
        for (int w : visit) {
          double mine = weight.get(w);
          for (int key : keys.get(w)[sel.get(w)]) {
            load.put(key, load.get(key) - mine);
          }
          int best = 0;
          double bestCost = Double.NaN;
          for (int ci = 0; ci < cands.get(w).size(); ci++) {
            double m = marginal(w, ci, sel, load);
            if (ci == 0 || m < bestCost) { // (min: the first of the least)
              best = ci;
              bestCost = m;
            }
          }
          changed |= best != sel.get(w);
          sel.put(w, best);
          for (int key : keys.get(w)[best]) {
            load.put(key, load.getOrDefault(key, 0.0) + mine);
          }
        }
        if (!changed) {
          break;
        }
      }
      // Objective: single scores + pairwise crossings (each pair once) + overflow.
      Py.Sum total = new Py.Sum();
      for (var e : sel.entrySet()) {
        total.add(cands.get(e.getKey()).get(e.getValue()).score);
      }
      long pairs = 0;
      for (var row : conflict.entrySet()) {
        Key a = row.getKey();
        if (sel.get(a.w()) != a.ci()) {
          continue;
        }
        for (var e : row.getValue().entrySet()) {
          if (sel.get(e.getKey().w()) == e.getKey().ci()) {
            pairs += e.getValue();
          }
        }
      }
      double pair = pairs / 2.0;
      Py.Sum over = new Py.Sum();
      for (var e : load.entrySet()) {
        over.add(Math.max(0.0, held[e.getKey()] + e.getValue() - cap[e.getKey()]));
      }
      return total.value() + params.lambdaConf * (pair + over.value());
    }
  }
}
