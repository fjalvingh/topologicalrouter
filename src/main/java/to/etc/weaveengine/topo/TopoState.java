package to.etc.weaveengine.topo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.util.IntList;

/**
 * Topological state (topo/state.py, design section 7): ordered wires per gate, corner counts per
 * triangle.
 */
public final class TopoState {
  public final PlanarMap map;

  /** Per edge, wire ids ordered from endpoint u to endpoint v. */
  public List<IntList> gateOrder;

  /**
   * Per triangle, the count of wires cutting off each local corner: {@code corner[3*t+k]}. (The
   * Python's {@code corner_cnt} and its flat mirror {@code corner} are this one table.)
   */
  public int[] corner;

  /** Per edge, the number of wires on it (the Python's {@code count}, = len(gate_order[e])). */
  public int[] count;

  public Map<Integer, List<Step>> wirePath = new LinkedHashMap<>();

  /**
   * Capacity in units of the base pitch, un-floored: width / pitch + 1. A base-width wire weighs 1,
   * a wider one 1 + extra width / pitch, so "load + weight &lt;= cap" is the floor(w / (t + s)) + 1
   * rule of 6.3 for uniform wires and stays correct for mixed widths. It is an estimate; DRC
   * feedback may lower it, so the working copy lives here.
   *
   * <p>Where local rules make a net narrower than its class (a neck), a wire puts on a gate what
   * its trace takes there, not its whole weight: {@link #on}.
   */
  public double[] cap;

  public double[] load;
  public Map<Integer, Double> weight = new HashMap<>();

  /**
   * Wires of one net side by side on a gate are one trace there (11): they take the room of one.
   * The net of each wire (-1: of no net; kept when the wire is taken out), and the wires of each
   * net that are in.
   */
  public Map<Integer, Integer> net = new HashMap<>();

  public Map<Integer, Set<Integer>> byNet = new HashMap<>();

  public double[] hist;

  /** Counts the times a wire has come or gone: what was worked out from the wires holds while it stands. */
  public long epoch;

  /** Per gate: {@code epoch} when a wire last came or went there. */
  public long[] stamp;

  /** Caches other modules attach to the state (the Python's {@code state.__dict__["_name"]}). */
  public final Map<String, Object> attached = new LinkedHashMap<>();

  /**
   * Notes of what changes to the map did to the state ({@code Sites.journal}; the Python's {@code
   * _journal}). null until asked for: only then are notes kept.
   */
  public List<Sites.Note> journal;

  /** With {@link PlanarMap#TRACK}: wires put in since they were last checked. */
  public Set<Integer> fresh = new HashSet<>();

  public TopoState(PlanarMap planarMap) {
    this.map = planarMap;
    int ne = planarMap.numEdges;
    int nt = planarMap.numTriangles;
    gateOrder = new ArrayList<>(ne);
    for (int e = 0; e < ne; e++) {
      gateOrder.add(new IntList(2));
    }
    corner = new int[3 * nt];
    count = new int[ne];
    cap = new double[ne];
    for (int e = 0; e < ne; e++) {
      cap[e] = capOf(e);
    }
    load = new double[ne];
    hist = new double[ne];
    stamp = new long[ne];
  }

  private TopoState(PlanarMap planarMap, boolean empty) {
    this.map = planarMap;
  }

  /**
   * A fully independent copy, bound to {@code mapCopy} (a {@link PlanarMap#copy} of this state's
   * map). Caches ({@link #attached}) are not copied.
   */
  public TopoState copy(PlanarMap mapCopy) {
    TopoState s = new TopoState(mapCopy, true);
    s.gateOrder = new ArrayList<>(gateOrder.size());
    for (IntList row : gateOrder) {
      s.gateOrder.add(new IntList(row));
    }
    s.corner = corner.clone();
    s.count = count.clone();
    s.wirePath = new LinkedHashMap<>();
    for (var e : wirePath.entrySet()) {
      s.wirePath.put(e.getKey(), new ArrayList<>(e.getValue()));
    }
    s.cap = cap.clone();
    s.load = load.clone();
    s.weight = new HashMap<>(weight);
    s.net = new HashMap<>(net);
    s.byNet = new HashMap<>();
    for (var e : byNet.entrySet()) {
      s.byNet.put(e.getKey(), new TreeSet<>(e.getValue()));
    }
    s.hist = hist.clone();
    s.epoch = epoch;
    s.stamp = stamp.clone();
    s.journal = journal == null ? null : new ArrayList<>(journal); // (notes are not changed once made)
    return s;
  }

  private double capOf(int e) {
    return map.edgeKind[e] == PlanarMap.WALL_EDGE ? 0.0 : map.capacity(e, map.edgeWidth[e]);
  }

  /**
   * Brings every table up to the map's present size (the map has gained room for via sites; it
   * never shrinks). New gates and triangles start empty.
   */
  public void resize() {
    int first = gateOrder.size();
    int edges = map.numEdges - first;
    int tris = map.numTriangles - corner.length / 3;
    if (edges > 0) {
      for (int e = 0; e < edges; e++) {
        gateOrder.add(new IntList(2));
      }
      cap = Arrays.copyOf(cap, map.numEdges);
      for (int e = first; e < map.numEdges; e++) {
        cap[e] = capOf(e);
      }
      load = Arrays.copyOf(load, map.numEdges);
      hist = Arrays.copyOf(hist, map.numEdges);
      count = Arrays.copyOf(count, map.numEdges);
      stamp = Arrays.copyOf(stamp, map.numEdges);
    }
    if (tris > 0) {
      corner = Arrays.copyOf(corner, 3 * map.numTriangles);
    }
  }

  public int usage(int edgeId) {
    return gateOrder.get(edgeId).size();
  }

  public int cornerCount(int t, int k) {
    return corner[3 * t + k];
  }

  private int netOf(int wire) {
    return net.getOrDefault(wire, -1);
  }

  /**
   * The load on a gate, from the wires on it: every run of neighbours of one net counts once, as
   * its widest wire. A run at an end of the gate that is a via of its own net counts nothing: there
   * it is the via's copper, inside the room the via keeps clear (12.2).
   */
  public double tally(int edgeId) {
    IntList row = gateOrder.get(edgeId);
    List<Double> runs = new ArrayList<>();
    int last = -1;
    for (int i = 0; i < row.size(); i++) {
      int w = row.get(i);
      int n = netOf(w);
      if (n < 0 || n != last) {
        runs.add(0.0);
      }
      runs.set(runs.size() - 1, Math.max(runs.get(runs.size() - 1), map.on(edgeId, weight.get(w), n)));
      last = n;
    }
    Map<Integer, Site> vias = map.siteOfVertex;
    if (!vias.isEmpty() && !runs.isEmpty()) {
      int u = map.edgeU(edgeId);
      int v = map.edgeVv(edgeId);
      Site sv = vias.get(v);
      if (sv != null && sv.net >= 0 && sv.net == netOf(row.at(-1))) {
        runs.remove(runs.size() - 1);
      }
      Site su = vias.get(u);
      if (!runs.isEmpty() && su != null && su.net >= 0 && su.net == netOf(row.get(0))) {
        runs.set(0, 0.0);
      }
    }
    double sum = 0.0; // (Python's sum(): compensated)
    for (double r : runs) {
      sum += r;
    }
    return sum;
  }

  /**
   * Gate -> the places on it that are beside copper of {@code net} (bit p set): a wire put in at
   * place p has a wire of the net as its neighbour, or lies against a via of the net.
   */
  public Map<Integer, Long> beside(int netId) {
    Map<Integer, Long> places = new LinkedHashMap<>();
    for (int w : byNet.getOrDefault(netId, Set.of())) {
      for (Step s : wirePath.get(w)) {
        int p = gateOrder.get(s.edge()).index(w);
        places.merge(s.edge(), 3L << p, (a, b) -> a | b);
      }
    }
    for (Site site : map.sites.values()) {
      if (site.net == netId) {
        for (int e : site.spokes) {
          for (int end = 0; end < 2; end++) {
            int v = map.edgeV[2 * e + end];
            if (site.hasVertex(v)) {
              long bit = 1L << (end == 1 ? gateOrder.get(e).size() : 0);
              places.merge(e, bit, (a, b) -> a | b);
            }
          }
        }
      }
    }
    return places;
  }

  /** Whether every wire on the gate is of {@code net} (so too if there is none). */
  private boolean only(int edgeId, int net) {
    IntList row = gateOrder.get(edgeId);
    for (int i = 0; i < row.size(); i++) {
      if (netOf(row.get(i)) != net) {
        return false;
      }
    }
    return true;
  }

  /**
   * Whether the gate lies between two pads of one net and holds wires of that net only ({@code
   * PlanarMap.gapNet}): they keep no clearance from either side, so they have room however wide
   * they are.
   */
  private boolean ownGap(int edgeId) {
    if (load[edgeId] <= cap[edgeId] + 1e-9) {
      return false; // (not asked: it is not over)
    }
    int net = map.gapNet(edgeId);
    return net >= 0 && only(edgeId, net);
  }

  /**
   * Whether the edge is a pad's own edge with nothing on it but wires of one net: they all end in
   * (or go on through) the pad's copper, and the load counts the wires of a net there as one, so a
   * pad edge lets its net's traces leave the pad however wide they are, and however many (a power
   * net's pad joined by several of its connections; the user's T1: MPU_3V3 at C1602-2 and J1603
   * stayed over-full in every round of every variant while one wire alone was let through).
   */
  private boolean ownPadEdge(int edgeId) {
    if (map.edgeKind[edgeId] != PlanarMap.TERMINAL) {
      return false;
    }
    IntList row = gateOrder.get(edgeId);
    return row.size() <= 1 || only(edgeId, netOf(row.get(0)));
  }

  /** Whole base-width wires by which the gate is over capacity. */
  public int overflow(int edgeId) {
    if (ownPadEdge(edgeId)) {
      return 0; // a pad edge always lets its net's traces leave its own pad, however wide
    }
    if (ownGap(edgeId)) {
      return 0;
    }
    return Math.max(0, (int) Math.ceil(load[edgeId] - cap[edgeId] - 1e-9));
  }

  public List<Integer> overflowedGates() {
    List<Integer> out = new ArrayList<>();
    for (int e = 0; e < load.length; e++) {
      if (load[e] > cap[e] + 1e-9
          && !ownPadEdge(e)
          && !ownGap(e)) {
        out.add(e);
      }
    }
    return out;
  }

  /** What a wire of weight {@code w} and of {@code net} puts on the edge ({@link PlanarMap#on}). */
  public double on(int edgeId, double w, int net) {
    return map.on(edgeId, w, net);
  }

  /** Whether one more wire of this weight and net fits on the edge. */
  public boolean fits(int edgeId, double w, int net) {
    if (map.edgeKind[edgeId] == PlanarMap.TERMINAL
        && (gateOrder.get(edgeId).isEmpty() || (net >= 0 && only(edgeId, net)))) {
      return true; // its pad's edge, with nothing there but wires of the net (ownPadEdge)
    }
    if (net >= 0 && map.gapNet(edgeId) == net && only(edgeId, net)) {
      return true; // between two pads of its net, with nothing there but wires of the net
    }
    return load[edgeId] + map.on(edgeId, w, net) <= cap[edgeId] + 1e-9;
  }

  /** No further base-width wire fits (after adding {@code extra} load). */
  public boolean full(int edgeId, double extra) {
    return cap[edgeId] - load[edgeId] - extra < 1.0 - 1e-9;
  }

  public boolean full(int edgeId) {
    return full(edgeId, 0.0);
  }

  public void insert(int wireId, List<Step> steps) {
    insert(wireId, steps, 1.0, null);
  }

  /** {@code netId} null: the net this wire had when it was last in (or none). */
  public void insert(int wireId, List<Step> steps, double w, Integer netId) {
    if (PlanarMap.TRACK) {
      fresh.add(wireId);
    }
    if (wirePath.containsKey(wireId)) {
      throw new IllegalArgumentException("wire " + wireId + " already exists");
    }
    epoch++;
    if (netId != null) {
      net.put(wireId, netId);
    }
    weight.put(wireId, w);
    int mine = netOf(wireId);
    if (mine >= 0) {
      byNet.computeIfAbsent(mine, k -> new TreeSet<>()).add(wireId);
    }
    Set<Integer> gates = new HashSet<>();
    for (Step s : steps) {
      if (!gates.add(s.edge())) {
        throw new IllegalArgumentException("a path must never cross the same gate twice");
      }
    }
    // Slots come from one pre-insertion snapshot; gates are distinct, so the inserts are
    // independent of each other.
    Map<Integer, Site> vias = map.siteOfVertex;
    for (Step s : steps) {
      int edgeId = s.edge();
      int slot = s.slot();
      IntList row = gateOrder.get(edgeId);
      row.insert(slot, wireId);
      slot = Math.max(0, Math.min(slot, row.size() - 1)); // (where Python's insert put it)
      stamp[edgeId] = epoch;
      // Its two neighbours: beside one of its own net it joins that run; between two of one net it
      // splits theirs in two (``remove`` has the converse); at a via, the via decides.
      int a = slot > 0 ? netOf(row.get(slot - 1)) : -1;
      int b = slot + 1 < row.size() ? netOf(row.get(slot + 1)) : -1;
      if ((mine >= 0 && (a == mine || b == mine))
          || (a >= 0 && a == b)
          || (!vias.isEmpty()
              && (vias.containsKey(map.edgeU(edgeId)) || vias.containsKey(map.edgeVv(edgeId))))) {
        load[edgeId] = tally(edgeId);
      } else {
        load[edgeId] += map.on(edgeId, w, mine);
      }
      count[edgeId]++;
      if (s.tri() >= 0) {
        corner[3 * s.tri() + s.corner()]++;
      }
    }
    wirePath.put(wireId, new ArrayList<>(steps));
  }

  /**
   * What is wrong with the state, or null: every wire's steps run through the triangles between
   * their gates, and every gate holds exactly the wires whose paths cross it. (A check for tests
   * and for {@code -Dwe.check=true}; it walks everything.)
   */
  public String inconsistency() {
    for (int w : wirePath.keySet()) {
      String wrong = inconsistency(w);
      if (wrong != null) {
        return wrong;
      }
    }
    return gatesWrong();
  }

  /** What is wrong with wire {@code w}'s path against the map and the gates, or null. */
  public String inconsistency(int w) {
    List<Step> steps = wirePath.get(w);
    if (steps == null) {
      return "wire " + w + " has no path";
    }
    for (int k = 0; k < steps.size(); k++) {
      Step s = steps.get(k);
      if (s.edge() >= 0 && s.edge() < gateOrder.size() && gateOrder.get(s.edge()).index(w) < 0) {
        return "wire " + w + " step " + k + ": edge " + s.edge() + " does not hold it";
      }
    }
    String wrong = pathWrong(steps);
    return wrong == null ? null : "wire " + w + " " + wrong;
  }

  /**
   * What is wrong with {@code steps} as a path on the map, or null: each step's triangle has the
   * edge crossed before it and its own.
   */
  public String pathWrong(List<Step> steps) {
    for (int k = 0; k < steps.size(); k++) {
      Step s = steps.get(k);
      if (s.edge() < 0 || s.edge() >= map.numEdges) {
        return "step " + k + ": no edge " + s.edge();
      }
      if (k == 0) {
        continue;
      }
      int t = s.tri();
      if (t < 0 || t >= map.numTriangles) {
        return "step " + k + ": no triangle " + t;
      }
      int before = steps.get(k - 1).edge();
      boolean in = false;
      boolean out = false;
      for (int i = 0; i < 3; i++) {
        in |= map.triE[3 * t + i] == before;
        out |= map.triE[3 * t + i] == s.edge();
      }
      if (!in || !out) {
        return "step " + k + ": triangle " + t + " lacks edge " + (in ? s.edge() : before);
      }
    }
    return null;
  }

  private String gatesWrong() {
    for (int e = 0; e < gateOrder.size(); e++) {
      IntList row = gateOrder.get(e);
      for (int i = 0; i < row.size(); i++) {
        List<Step> steps = wirePath.get(row.get(i));
        boolean found = false;
        if (steps != null) {
          for (Step s : steps) {
            found |= s.edge() == e;
          }
        }
        if (!found) {
          return "edge " + e + " holds wire " + row.get(i) + " whose path does not cross it";
        }
      }
    }
    return null;
  }

  public void remove(int wireId) {
    epoch++;
    int mine = netOf(wireId);
    Set<Integer> mates = byNet.get(mine);
    if (mates != null) {
      mates.remove(wireId);
    }
    double w = weight.get(wireId);
    Map<Integer, Site> vias = map.siteOfVertex;
    for (Step s : wirePath.remove(wireId)) {
      int edgeId = s.edge();
      IntList row = gateOrder.get(edgeId);
      int i = row.index(wireId);
      row.removeAt(i);
      stamp[edgeId] = epoch;
      // Its two neighbours now meet. Only if one of them is of its net, or they are of one net
      // themselves, or the gate is at a via, is there a run to count again.
      int a = i > 0 ? netOf(row.get(i - 1)) : -1;
      int b = i < row.size() ? netOf(row.get(i)) : -1;
      if (row.isEmpty()) {
        load[edgeId] = 0.0;
      } else if ((mine >= 0 && (a == mine || b == mine))
          || (a >= 0 && a == b)
          || (!vias.isEmpty()
              && (vias.containsKey(map.edgeU(edgeId)) || vias.containsKey(map.edgeVv(edgeId))))) {
        load[edgeId] = tally(edgeId);
      } else {
        load[edgeId] -= map.on(edgeId, w, mine);
      }
      count[edgeId]--;
      if (s.tri() >= 0) {
        corner[3 * s.tri() + s.corner()]--;
      }
    }
    weight.remove(wireId);
  }

  /** What {@link #snapshot} takes and {@link #restore} puts back. */
  public record Snapshot(
      List<int[]> order,
      int[] corner,
      Map<Integer, List<Step>> paths,
      double[] load,
      Map<Integer, Double> weight,
      Map<Integer, Integer> nets) {}

  public Snapshot snapshot() {
    // The nets go too: a snapshot is also restored elsewhere (a raced variant's parent, a routing
    // gone on from), whose state has never seen these wires.
    List<int[]> order = new ArrayList<>(gateOrder.size());
    for (IntList row : gateOrder) {
      order.add(row.toArray());
    }
    Map<Integer, List<Step>> paths = new LinkedHashMap<>();
    Map<Integer, Integer> nets = new LinkedHashMap<>();
    for (var e : wirePath.entrySet()) {
      paths.put(e.getKey(), List.copyOf(e.getValue()));
      Integer n = net.get(e.getKey());
      if (n != null) {
        nets.put(e.getKey(), n);
      }
    }
    return new Snapshot(order, corner.clone(), paths, load.clone(), new HashMap<>(weight), nets);
  }

  public void restore(Snapshot snap) {
    net.putAll(snap.nets());
    epoch++;
    stamp = new long[snap.order().size()];
    Arrays.fill(stamp, epoch);
    load = snap.load().clone();
    weight = new HashMap<>(snap.weight());
    count = new int[snap.order().size()];
    gateOrder = new ArrayList<>(snap.order().size());
    for (int e = 0; e < snap.order().size(); e++) {
      int[] row = snap.order().get(e);
      gateOrder.add(IntList.of(row));
      count[e] = row.length;
    }
    corner = snap.corner().clone();
    wirePath = new LinkedHashMap<>();
    for (var e : snap.paths().entrySet()) {
      wirePath.put(e.getKey(), new ArrayList<>(e.getValue()));
    }
    byNet = new HashMap<>();
    for (int w : wirePath.keySet()) {
      int n = netOf(w);
      if (n >= 0) {
        byNet.computeIfAbsent(n, k -> new TreeSet<>()).add(w);
      }
    }
  }

  public boolean checkInvariants() {
    return invariantErrors(1).isEmpty();
  }

  /**
   * Section 7.2: around every corner the two adjacent edges agree on the nested wires, and every
   * wire on an edge cuts one of its two end corners.
   */
  public List<String> invariantErrors(int limit) {
    List<String> errors = new ArrayList<>();
    PlanarMap m = map;
    for (int t = 0; t < m.numTriangles; t++) {
      for (int k = 0; k < 3; k++) {
        int a = m.triE[3 * t + (k + 1) % 3];
        int b = m.triE[3 * t + (k + 2) % 3];
        int v = m.triV[3 * t + k];
        int c = corner[3 * t + k];
        if (!near(a, v, c).equals(near(b, v, c))) {
          errors.add("triangle " + t + " corner " + k + ": edges " + a + " and " + b + " disagree");
        }
        int opposite = m.triE[3 * t + k];
        if (usage(opposite) != corner[3 * t + (k + 1) % 3] + corner[3 * t + (k + 2) % 3]) {
          errors.add("triangle " + t + ": usage of edge " + opposite + " != corner counts at its ends");
        }
        if (errors.size() >= limit) {
          return errors;
        }
      }
    }
    return errors;
  }

  public List<String> invariantErrors() {
    return invariantErrors(20);
  }

  /**
   * The first {@code cnt} wires of an edge, counted from its end {@code cornerV} (the Python's
   * {@code _near}).
   */
  public List<Integer> near(int edgeId, int cornerV, int cnt) {
    IntList order = gateOrder.get(edgeId);
    List<Integer> out = new ArrayList<>();
    int n = order.size();
    int take = Math.max(0, Math.min(cnt, n));
    if (cornerV == map.edgeU(edgeId)) {
      for (int i = 0; i < take; i++) {
        out.add(order.get(i));
      }
    } else {
      for (int i = 0; i < take; i++) {
        out.add(order.get(n - 1 - i));
      }
    }
    return out;
  }
}
