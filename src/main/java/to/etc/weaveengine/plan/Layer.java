package to.etc.weaveengine.plan;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.topo.Barrier;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Runs.GatePath;
import to.etc.weaveengine.topo.TopoState;

/**
 * One copper layer: its planar map and topological state (plan/context.py {@code Layer}, section
 * 12, option 2).
 */
public final class Layer {
  public final int index;
  public final String name;
  public final PlanarMap pmap;
  public final TopoState state;

  /** Per gate (9.2); grows with the map. */
  public double[] demand;

  /** Gate -> the unrouted connections whose airwire crosses it (9.4). */
  public Map<Integer, Set<Integer>> airIndex = new HashMap<>();

  public Barrier barrier = new Barrier();

  /** The gate paths of the wires in the state, in the order they went in. */
  public Map<Integer, GatePath> paths = new LinkedHashMap<>();

  public Layer(int index, String name, PlanarMap pmap) {
    this(index, name, pmap, new TopoState(pmap));
  }

  private Layer(int index, String name, PlanarMap pmap, TopoState state) {
    this.index = index;
    this.name = name;
    this.pmap = pmap;
    this.state = state;
    this.demand = new double[pmap.numEdges];
  }

  /** A fully independent copy (its own map and state), for a worker thread. */
  public Layer copy() {
    PlanarMap m = pmap.copy();
    Layer l = new Layer(index, name, m, state.copy(m));
    l.demand = demand.clone();
    l.airIndex = new HashMap<>();
    for (var e : airIndex.entrySet()) {
      l.airIndex.put(e.getKey(), new TreeSet<>(e.getValue()));
    }
    l.barrier = barrier.copy();
    l.paths = new LinkedHashMap<>(paths); // (a gate path is never changed once made)
    return l;
  }
}
