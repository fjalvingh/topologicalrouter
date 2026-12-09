package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.geom.Geo;
import to.etc.rr.geom.Spatial;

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
   * @param length mm of its traces as KiCad measures them ({@link CadLength}: the part inside a
   *     via or pad of its own counted straight from the centre), each connection's in full (the
   *     dog-bone stubs with them; a via's own height not)
   * @param layers the layers its traces are on, in order
   * @param vias the vias it has
   */
  public record Half(int net, boolean routed, double length, List<Integer> layers, int vias) {}

  /** mm: the step at which a trace is sampled for {@link Report#coupled} (as {@code tools/pairs.py}). */
  static final double STEP = 0.05;

  /** A point of a trace is coupled with this many gaps of copper or less to the other net's beside it. */
  static final double COUPLED = 1.5;

  /** ... and the two run together (side by side, not at the gap) within this many. */
  static final double TOGETHER = 5.0;

  /**
   * A pair and its two nets as routed, and how far they run as a pair: {@code coupled} mm of the
   * two nets' traces (both counted) have the other net's trace beside them on the same layer with at
   * most {@link #COUPLED} gaps of copper between, {@code together} mm at most {@link #TOGETHER}
   * gaps (the gap: the pair's, else the clearance of its net). The same measure as {@code
   * tools/pairs.py}, on the lines as drawn, at each net's drawn width.
   */
  public record Report(Pair pair, Half p, Half n, double coupled, double together, String how) {
    public Report(Pair pair, Half p, Half n, double coupled, double together) {
      this(pair, p, n, coupled, together, "");
    }

    /** The same with how the pair was routed ({@code PairNets}: as a pair, left out and why). */
    public Report withHow(String how) {
      return new Report(pair, p, n, coupled, together, how);
    }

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
      return routed() && differ() > pair.skewLimit() + 1e-9;
    }

    /** The share of the two nets' length that runs coupled (0 with no trace). */
    public double share() {
      double all = p.length() + n.length();
      return all > 0 ? coupled / all : 0.0;
    }

    /** The share that runs together. */
    public double togetherShare() {
      double all = p.length() + n.length();
      return all > 0 ? together / all : 0.0;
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
      out.add(reportOf(board, board.pads, pair, lost, wires, lines, wireNet, wireLayer, vias, Double.NaN));
    }
    return out;
  }

  /**
   * The report of one pair: {@code lost} the nets with something open, {@code wires} in order;
   * {@code width} the width the two nets' traces are drawn at (NaN: each net's own).
   */
  static Report reportOf(
      Board board,
      List<Pad> pads,
      Pair pair,
      Set<Integer> lost,
      List<Integer> wires,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Pad> vias,
      double width) {
    double gap = Double.isNaN(pair.gap()) ? board.rules.clearance(pair.p()) : pair.gap();
    double half =
        Double.isNaN(width) ? board.rules.drawn(pair.p()) / 2.0 + board.rules.drawn(pair.n()) / 2.0 : width;
    double[] pn = beside(pair.p(), pair.n(), gap, half, wires, lines, wireNet, wireLayer);
    double[] np = beside(pair.n(), pair.p(), gap, half, wires, lines, wireNet, wireLayer);
    return new Report(
        pair,
        half(pads, pair.p(), lost, wires, lines, wireNet, wireLayer, vias),
        half(pads, pair.n(), lost, wires, lines, wireNet, wireLayer, vias),
        pn[0] + np[0],
        pn[1] + np[1]);
  }

  /**
   * mm of {@code net}'s traces that have a trace of {@code other} beside them on the same layer
   * with at most {@link #COUPLED} x {@code gap} of copper between, and with at most {@link
   * #TOGETHER} x {@code gap}: each trace sampled every {@link #STEP} mm, at the middle of each step;
   * {@code half} the two traces' half widths together.
   */
  static double[] beside(
      int net,
      int other,
      double gap,
      double half,
      List<Integer> wires,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer) {
    Map<Integer, List<Geometry>> theirs = new java.util.TreeMap<>();
    for (int w : wires) {
      Integer of = wireNet.get(w);
      Integer layer = wireLayer.get(w);
      if (of != null && of == other && layer != null && lines.get(w).size() >= 2) {
        theirs.computeIfAbsent(layer, k -> new ArrayList<>()).add(Geo.line(lines.get(w)));
      }
    }
    double coupled = 0.0;
    double together = 0.0;
    if (theirs.isEmpty()) {
      return new double[] {0.0, 0.0};
    }
    Map<Integer, Spatial.Tree> trees = new java.util.TreeMap<>();
    for (var e : theirs.entrySet()) {
      trees.put(e.getKey(), new Spatial.Tree(e.getValue()));
    }
    double far = TOGETHER * gap;
    for (int w : wires) {
      Integer of = wireNet.get(w);
      Integer layer = wireLayer.get(w);
      if (of == null || of != net || layer == null || !trees.containsKey(layer)) {
        continue;
      }
      List<Geometry> here = theirs.get(layer);
      Spatial.Tree tree = trees.get(layer);
      List<double[]> pts = lines.get(w);
      for (int k = 0; k + 1 < pts.size(); k++) {
        double[] a = pts.get(k);
        double[] b = pts.get(k + 1);
        double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
        int steps = Math.max(1, (int) Math.ceil(len / STEP));
        double step = len / steps;
        for (int i = 0; i < steps; i++) {
          double t = (i + 0.5) / steps;
          Point pt = Geo.point(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t);
          double best = Double.POSITIVE_INFINITY;
          for (int j : tree.dwithin(pt, half + far)) {
            best = Math.min(best, pt.distance(here.get(j)) - half);
          }
          if (best <= COUPLED * gap) {
            coupled += step;
          }
          if (best <= far) {
            together += step;
          }
        }
      }
    }
    return new double[] {coupled, together};
  }

  private static Half half(
      List<Pad> pads,
      int net,
      Set<Integer> lost,
      List<Integer> wires,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      List<Pad> vias) {
    Set<Integer> layers = new TreeSet<>();
    List<Integer> own = new ArrayList<>();
    for (int w : wires) {
      Integer of = wireNet.get(w);
      if (of == null || of != net) {
        continue;
      }
      own.add(w);
      Integer layer = wireLayer.get(w);
      if (layer != null) {
        layers.add(layer);
      }
    }
    int count = 0;
    for (Pad v : vias) {
      count += v.netId == net ? 1 : 0;
    }
    // (as KiCad measures it for the skew: CadLength)
    double length = CadLength.of(own, lines, wireLayer, PairNets.ownCopper(net, pads, vias));
    return new Half(net, !lost.contains(net), length, List.copyOf(layers), count);
  }
}
