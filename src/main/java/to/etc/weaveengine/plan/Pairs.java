package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pair;
import to.etc.weaveengine.realize.Relax;

/**
 * What became of the board's differential pairs ({@link Pair}) in a routing: for each of its two
 * nets whether it is routed in full, how long its traces are, on which layers and with how many
 * vias, so that the difference of the two lengths can be held against the pair's skew limit.
 *
 * <p>Nothing here changes the routing: the two nets of a pair are routed as any two nets are, and
 * this reads what was drawn when the routing is done.
 */
public final class Pairs {
  private Pairs() {}

  /**
   * One net of a pair as it was routed.
   *
   * @param routed none of its connections is open, and none of its pads out of reach
   * @param length mm of its traces as drawn, from pad to pad, each connection's in full (the
   *     dog-bone stubs with them; a via's own height not)
   * @param layers the layers its traces are on, in order
   * @param vias the vias it has
   */
  public record Half(int net, boolean routed, double length, List<Integer> layers, int vias) {}

  /** A pair and its two nets as routed. */
  public record Report(Pair pair, Half p, Half n) {
    /** Whether both nets are routed in full. */
    public boolean routed() {
      return p.routed() && n.routed();
    }

    /** mm by which the lengths of the two nets differ. */
    public double differ() {
      return Math.abs(p.length() - n.length());
    }

    /**
     * Whether the two lengths differ by more than the pair's skew limit. Not where no limit is
     * known, and not while a net is open: its length says nothing then.
     */
    public boolean over() {
      return routed() && differ() > pair.skew() + 1e-9;
    }
  }

  /**
   * The report of every pair of the board, in the board's order, from a finished routing: its
   * connections and which are open, the pads no trace can reach, the traces as drawn with their
   * nets and layers, and the vias kept.
   */
  public static List<Report> report(
      Board board,
      Map<Integer, Connection> conns,
      Collection<Integer> open,
      Collection<Integer> buried,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Pad> vias) {
    List<Report> out = new ArrayList<>();
    if (board.pairs.isEmpty()) {
      return out;
    }
    Set<Integer> lost = new HashSet<>(); // nets with something open
    for (int w : open) {
      lost.add(conns.get(w).netId);
    }
    if (!buried.isEmpty()) {
      Set<Integer> gone = new HashSet<>(buried);
      for (Pad p : board.pads) {
        if (gone.contains(p.padId)) {
          lost.add(p.netId);
        }
      }
    }
    // (in wire order: a sum is the same every run)
    List<Integer> wires = List.copyOf(new TreeSet<>(lines.keySet()));
    for (Pair pair : board.pairs) {
      out.add(
          new Report(
              pair,
              half(pair.p(), lost, wires, lines, wireNet, wireLayer, vias),
              half(pair.n(), lost, wires, lines, wireNet, wireLayer, vias)));
    }
    return out;
  }

  private static Half half(
      int net,
      Set<Integer> lost,
      List<Integer> wires,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Pad> vias) {
    double length = 0.0;
    Set<Integer> layers = new TreeSet<>();
    for (int w : wires) {
      Integer of = wireNet.get(w);
      if (of == null || of != net) {
        continue;
      }
      length += Relax.polylineLength(lines.get(w));
      Integer layer = wireLayer.get(w);
      if (layer != null) {
        layers.add(layer);
      }
    }
    int count = 0;
    for (Pad v : vias) {
      count += v.netId == net ? 1 : 0;
    }
    return new Half(net, !lost.contains(net), length, List.copyOf(layers), count);
  }
}
