package to.etc.rr.board;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Design rules (board.py ``Rules``). {@code traceWidth} and {@code clearance} are the default
 * class's; {@code netWidth} and {@code netClearance} hold the nets of other classes whose width or
 * clearance differs. Two items of different nets keep the larger of their two clearances apart, as
 * KiCad checks it; an item with no net (a keepout, text on copper) asks the default.
 *
 * <p>The planar map is built for the narrowest trace at the smallest clearance ({@link #baseWidth},
 * {@link #baseClearance}); what a net asks beyond that, its traces carry with them ({@link
 * #extra}, {@link #clearanceExtra}), and what an item asks of foreign copper is in {@link #apart}.
 * Everything that needs a clearance asks it here, by net, or by item and place where some rules
 * hold only in a part of the board (a courtyard, a rule area) or for some items: {@link #locals},
 * whose planning answers ({@link #view}) give the base and the extras by place.
 *
 * <p>The values here are the built-in defaults (design section 4): what a DSN that does not give a
 * rule is routed with.
 */
public final class Rules {
  public double traceWidth = 0.2;
  public double clearance = 0.2;

  /** Defaults to {@code clearance} when null. */
  public Double edgeClearance = null;

  public Map<Integer, Double> netWidth = new LinkedHashMap<>();

  /**
   * The clearances of nets whose class asks other than {@code clearance}, the margin included as
   * there (Python: one clearance for every net, the largest).
   */
  public Map<Integer, Double> netClearance = new LinkedHashMap<>();

  public double viaDiameter = 0.6;
  public double viaDrill = 0.3;

  /** What a via asks of foreign copper beyond {@code clearance} (0: nothing; see {@link #apart}). */
  public double viaClearance = 0.0;

  /**
   * Net -> {diameter, drill} of its class's via, for the nets whose class asks another via than the
   * default ({@code viaDiameter}, {@code viaDrill}); see {@link #viaDiameter(int)}.
   */
  public Map<Integer, double[]> netVia = new LinkedHashMap<>();

  /**
   * What copper keeps from the wall of a drilled hole (0: not known). A via's own {@link
   * #viaClearance(int)} is what that asks beyond its ring.
   */
  public double holeClearance = 0.0;

  /**
   * mm between the walls of two drilled holes, of one net or of two (KiCad's default minimum; the
   * board's own from its project).
   */
  public double holeToHole = 0.25;

  /** Safety margin, already in {@code clearance}; added to every clearance an item asks for itself. */
  public double margin = 0.0;

  /** Narrowest trace the board's rules allow (0: not known); see {@code Router.reach}. */
  public double minWidth = 0.0;

  /** Width written for a net routed narrower than drawn ({@code Router.reach}). */
  public Map<Integer, Double> netDrawn = new LinkedHashMap<>();

  /** Net -> its class's name (KiCad's), for nets not of the default class; for the {@link #locals}. */
  public Map<Integer, String> netClass = new LinkedHashMap<>();

  /**
   * Nets whose traces are as wide as {@link #netWidth} says everywhere: no local rule, neck-down or
   * narrowing changes it (the wide net of a differential pair, {@code plan.PairNets}: its width is the
   * copper of the two traces and the gap the pair is drawn as).
   */
  public java.util.Set<Integer> fixedWidth = new java.util.HashSet<>();

  /**
   * Rules that hold only in places or for some items (a {@code .kicad_dru}, the neck-downs of fine
   * pitch parts); null: none. See {@link #local}.
   */
  public Locals locals;

  public Rules() {}

  public Rules(double traceWidth, double clearance) {
    this.traceWidth = traceWidth;
    this.clearance = clearance;
  }

  /** A copy (dataclasses.replace / copy.copy with the maps copied). */
  public Rules copy() {
    Rules r = new Rules(traceWidth, clearance);
    r.edgeClearance = edgeClearance;
    r.netWidth = new LinkedHashMap<>(netWidth);
    r.netClearance = new LinkedHashMap<>(netClearance);
    r.viaDiameter = viaDiameter;
    r.viaDrill = viaDrill;
    r.viaClearance = viaClearance;
    r.netVia = new LinkedHashMap<>(netVia);
    r.holeClearance = holeClearance;
    r.holeToHole = holeToHole;
    r.margin = margin;
    r.atRule = atRule;
    r.minWidth = minWidth;
    r.netDrawn = new LinkedHashMap<>(netDrawn);
    r.netClass = new LinkedHashMap<>(netClass);
    r.fixedWidth = new java.util.HashSet<>(fixedWidth);
    r.locals = locals == null ? null : locals.copy();
    return r;
  }

  /**
   * Whether some rule holds only in places or for some items ({@link #locals}). Without, every
   * question below that takes a place gets the answer of the classes.
   */
  public boolean local() {
    return locals != null && locals.active();
  }

  /** The areas on {@code layer} that hold a point (0 without local rules). */
  public long maskAt(double x, double y, int layer) {
    return local() ? locals.at(x, y, layer) : 0L;
  }

  /** The areas a shape touches, and those that hold it all ({0, 0} without local rules). */
  public long[] maskOf(org.locationtech.jts.geom.Geometry shape, int layer) {
    return local() ? locals.of(shape, layer) : new long[] {0L, 0L};
  }

  /** An item as the rules see it: net, kind ({@link Locals#TRACK}...), layer, its areas. */
  public static Locals.Side side(int net, int kind, int layer, long[] mask) {
    return Locals.Side.exact(net, kind, layer, mask[1], mask[0]);
  }

  /** A stretch of trace inside the areas of {@code mask} (a segment lies in or out of each). */
  public static Locals.Side track(int net, int layer, long mask) {
    return Locals.Side.exact(net, Locals.TRACK, layer, mask, mask);
  }

  /**
   * The clearance two items keep, the margin in it, not what either asks of its own ({@link
   * #apart}): by the local rules, else the larger of their classes'.
   */
  public double pair(Locals.Side a, Locals.Side b) {
    return local() ? locals.pair(this, a, b) : between(a.net(), b.net());
  }

  /** {@link Locals#ruled}: NaN without local rules. */
  public double ruled(Locals.Side a, Locals.Side b) {
    return local() ? locals.ruled(this, a, b) : Double.NaN;
  }

  /** A net's trace width in the areas of {@code mask} on {@code layer}. */
  public double widthIn(int netId, int layer, long mask) {
    return local() ? locals.width(this, netId, layer, mask) : width(netId);
  }

  /** The width a net's trace is written with there ({@link #drawn}, unless a local rule says less). */
  public double drawnIn(int netId, int layer, long mask) {
    if (!local()) {
      return drawn(netId);
    }
    double w = locals.width(this, netId, layer, mask);
    return w == width(netId) ? drawn(netId) : w;
  }

  /**
   * The narrowest a net's trace may be written in the areas of {@code mask} on {@code layer}: the
   * board's minimum width, or that of the local rule that holds there if it is more. 0 where the
   * board's minimum is not known: nothing is narrowed then.
   */
  public double leastIn(int netId, int layer, long mask) {
    if (minWidth == 0.0) {
      return 0.0;
    }
    return local() ? Math.max(minWidth, locals.leastIn(netId, layer, mask)) : minWidth;
  }

  /**
   * The width a net's trace is written with there if it is to be no wider than {@code cap} (a stub
   * no wider than the pad it leaves): {@link #drawnIn}, or less down to the cap, but never less
   * than {@link #leastIn}. Without a known minimum width it is {@link #drawnIn}.
   */
  public double cappedIn(int netId, int layer, long mask, double cap) {
    double w = local() ? drawnIn(netId, layer, mask) : drawn(netId);
    if (!(cap < w) || minWidth == 0.0) {
      return w;
    }
    return Math.min(w, Math.max(cap, leastIn(netId, layer, mask)));
  }

  /** The width of a net's trace at a point. */
  public double widthAt(int netId, int layer, double x, double y) {
    return local() ? widthIn(netId, layer, maskAt(x, y, layer)) : width(netId);
  }

  /**
   * The traces of a layer with a vertex where each crosses the edge of an area ({@link
   * Locals#split}): every segment then lies in or out of each area, and has the width and the
   * clearances of where it is. The same map without local rules.
   */
  public Map<Integer, java.util.List<double[]>> split(Map<Integer, java.util.List<double[]>> lines, int layer) {
    if (!local()) {
      return lines;
    }
    Map<Integer, java.util.List<double[]>> out = new LinkedHashMap<>();
    for (var e : lines.entrySet()) {
      out.put(e.getKey(), locals.split(e.getValue(), layer));
    }
    return out;
  }

  /**
   * Answers about places for planning, for these nets; null without local rules. The last one made
   * is kept while the nets and the rules are as they were.
   */
  public Locals.View view(Iterable<Integer> nets) {
    if (!local()) {
      return null;
    }
    List<Object> key = new java.util.ArrayList<>();
    List<Integer> list = new java.util.ArrayList<>();
    nets.forEach(list::add);
    key.add(list);
    key.add(new java.util.HashMap<>(netWidth));
    key.add(new java.util.HashMap<>(netClearance));
    key.add(List.of(traceWidth, clearance, margin));
    key.add(locals);
    Object[] got = viewCache;
    if (got != null && got[0].equals(key)) {
      return (Locals.View) got[1];
    }
    Locals.View v = new Locals.View(this, list);
    viewCache = new Object[] {key, v};
    return v;
  }

  /** {key, view} of {@link #view}. */
  private volatile Object[] viewCache;

  /** The diameter of a via of {@code netId}: its class's ({@link #netVia}), else the default. */
  public double viaDiameter(int netId) {
    double[] v = netVia.get(netId);
    return v == null ? viaDiameter : v[0];
  }

  /** The drill of a via of {@code netId}: its class's ({@link #netVia}), else the default. */
  public double viaDrill(int netId) {
    double[] v = netVia.get(netId);
    return v == null ? viaDrill : v[1];
  }

  /**
   * What a via of {@code netId} asks of foreign copper beyond the clearance ({@link #apart}): for the
   * default via {@code viaClearance}; for a class's own, what the {@link #holeClearance} asks beyond
   * its ring.
   */
  public double viaClearance(int netId) {
    double[] v = netVia.get(netId);
    if (v == null) {
      return viaClearance;
    }
    return holeClearance > 0.0 ? Math.max(0.0, holeClearance - (v[0] - v[1]) / 2.0) : viaClearance;
  }

  /** The drill of the via {@code via}: its own if it is not of its net's size, else its net's. */
  public double viaDrill(Pad via) {
    return via.drill > 0.0 ? via.drill : viaDrill(via.netId);
  }

  /** What the via {@code via} asks beyond the clearance, as {@link #viaClearance(int)} for its size. */
  public double viaClearance(Pad via) {
    if (!(via.drill > 0.0) || via.radius == null) {
      return viaClearance(via.netId);
    }
    return viaClearanceFor(2.0 * via.radius, via.drill);
  }

  /** What a via {@code diameter} across with a {@code drill} hole asks beyond the clearance. */
  public double viaClearanceFor(double diameter, double drill) {
    if (Math.abs(diameter - viaDiameter) < 1e-9 && Math.abs(drill - viaDrill) < 1e-9) {
      return viaClearance;
    }
    return holeClearance > 0.0 ? Math.max(0.0, holeClearance - (diameter - drill) / 2.0) : viaClearance;
  }

  /** The most any via asks beyond the clearance ({@link #viaClearance(int)}). */
  public double mostViaClearance() {
    double m = viaClearance;
    for (int n : netVia.keySet()) {
      m = Math.max(m, viaClearance(n));
    }
    return m;
  }

  /**
   * The vias, for the rules line: the default's diameter/drill, and each class's own with how many
   * nets have it ("0.45/0.25 (0.6/0.3 for 7 nets, 0.8/0.4 for 4 nets)").
   */
  public String viasNote() {
    Map<String, Integer> sizes = new java.util.TreeMap<>();
    for (double[] v : netVia.values()) {
      sizes.merge(to.etc.rr.util.Num.g(v[0]) + "/" + to.etc.rr.util.Num.g(v[1]), 1, Integer::sum);
    }
    StringBuilder b = new StringBuilder(to.etc.rr.util.Num.g(viaDiameter) + "/" + to.etc.rr.util.Num.g(viaDrill));
    if (!sizes.isEmpty()) {
      List<String> parts = new java.util.ArrayList<>();
      sizes.forEach((k, n) -> parts.add(k + " for " + n + (n == 1 ? " net" : " nets")));
      b.append(" (").append(String.join(", ", parts)).append(")");
    }
    return b.toString();
  }

  /** The largest via diameter of any net. */
  public double largestVia() {
    double m = viaDiameter;
    for (double[] v : netVia.values()) {
      m = Math.max(m, v[0]);
    }
    return m;
  }

  public double width(int netId) {
    Double w = netWidth.get(netId);
    return w == null ? traceWidth : w;
  }

  /**
   * The width a net's traces are written with: its {@link #width}, unless it was routed with some
   * of its margin given up ({@code Router.reach}).
   */
  public double drawn(int netId) {
    Double w = netDrawn.get(netId);
    return w == null ? width(netId) : w;
  }

  /**
   * Narrowest trace. The planar map is inflated for this width; wider traces carry their extra
   * width with them (see {@link #extra}).
   */
  public double baseWidth() {
    double m = traceWidth;
    for (double w : netWidth.values()) {
      m = Math.min(m, w);
    }
    return m;
  }

  /** Half of the width a net's trace has beyond the base width. */
  public double extra(int netId) {
    return (width(netId) - baseWidth()) / 2.0;
  }

  /** The clearance of a net's class (-1, no net: the default's), the margin included. */
  public double clearance(int netId) {
    Double c = netClearance.get(netId);
    return c == null ? clearance : c;
  }

  /** Smallest clearance of any net: the one the planar map is built for. */
  public double baseClearance() {
    double m = clearance;
    for (double c : netClearance.values()) {
      m = Math.min(m, c);
    }
    return m;
  }

  /** Largest clearance of any net, or any local rule (the margin in it): how far a check looks. */
  public double widestAny() {
    double m = widestClearance();
    if (local()) {
      for (Locals.Rule r : locals.rules) {
        if (!Double.isNaN(r.clearance())) {
          m = Math.max(m, Math.max(r.clearance(), locals.floor) + margin);
        }
      }
    }
    return m;
  }

  /** Largest clearance of any net. */
  public double widestClearance() {
    double m = clearance;
    for (double c : netClearance.values()) {
      m = Math.max(m, c);
    }
    return m;
  }

  /** What a net's class asks beyond the base clearance. */
  public double clearanceExtra(int netId) {
    return clearance(netId) - baseClearance();
  }

  /** The clearance two items of these nets keep: the larger of their classes'. */
  public double between(int netA, int netB) {
    return Math.max(clearance(netA), clearance(netB));
  }

  /** The clearance a trace of {@code netId} keeps from an item that asks {@code apart} of it. */
  public double against(int netId, double apart) {
    return Math.max(clearance(netId), apart);
  }

  /**
   * T18, a passage that is exactly the rule ({@code -Dwe.atRule}, on since 2026-12-05; {@code =false}
   * is the way back): the copper of the map is
   * grown by the rule itself less {@link #OPEN}, not by the rule and the margin, so that two items
   * that leave exactly the room of one trace between them (ulx3s: two dog-bone vias at 0.8 mm, a
   * 0.127 mm trace with 0.127 either side) are two shapes with a gate between them and not one
   * shape. A gate's capacity counts the map's width less what the growth is short of the rule
   * ({@code PlanarMap.capacity}), and the drawing keeps a wire off a vertex of grown copper by
   * that much and, where the gates at the vertex have the room, by the margin too ({@code
   * Relax.keep}). The clearances themselves, and so every check and all copper the router lays
   * itself, stay the rule and the margin.
   */
  public static final boolean AT_RULE = !"false".equals(System.getProperty("we.atRule"));

  /** mm: how much less than the rule the map's copper is grown by with {@link #AT_RULE}. */
  public static final double OPEN = Double.parseDouble(System.getProperty("we.atRule.open", "0.0005"));

  /** {@link #AT_RULE} for these rules (a test sets it). */
  public boolean atRule = AT_RULE;

  /** How much less than its clearance (the margin in it) the map's copper is grown by. */
  public double mapShift() {
    return atRule ? margin + OPEN : 0.0;
  }

  /** How far inside the rule a vertex of the map's grown copper stands (0 without {@link #AT_RULE}). */
  public double mapOpen() {
    return atRule ? OPEN : 0.0;
  }

  /** Every clearance {@code by} more (the safety margin, which they then include). */
  public void addMargin(double by) {
    clearance += by;
    netClearance.replaceAll((n, c) -> c + by);
    margin = by;
  }

  /** One clearance for every net (an override of the board's, and of the local rules'). */
  public void setClearance(double c) {
    clearance = c;
    netClearance.clear();
    if (locals != null) {
      locals = locals.copy();
      locals.clearances = false;
    }
  }

  public double pitch() {
    return baseWidth() + baseClearance();
  }

  /**
   * The clearance foreign copper keeps from an item of {@code netId} (-1: none) that asks {@code
   * own} of it (a local clearance of its part, or what the hole clearance needs where its copper
   * ring is narrow): its class's, or {@code own} if that is more. KiCad checks the larger of the
   * two.
   */
  public double apart(int netId, double own) {
    double c = clearance(netId);
    return own > 0 ? Math.max(c, own + margin) : c;
  }

  /** Centreline keep-off distance from foreign copper for a base-width trace: s + t/2. */
  public double inflation() {
    return baseClearance() + baseWidth() / 2.0;
  }

  /** The edge clearance, or where none is known, the largest clearance (as safe as it gets). */
  public double edgeClearanceOrDefault() {
    return edgeClearance == null ? widestClearance() : edgeClearance;
  }

  public double outlineInset() {
    return edgeClearanceOrDefault() + baseWidth() / 2.0;
  }
}
