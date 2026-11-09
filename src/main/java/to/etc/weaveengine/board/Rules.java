package to.etc.weaveengine.board;

import java.util.LinkedHashMap;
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
 * Everything that needs a clearance asks it here, by net, so that rules that hold only in a part of
 * the board (a courtyard, a rule area) can be added in this one place: the base is then the
 * smallest clearance anywhere, and the extras depend on where an item is.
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

  /** Safety margin, already in {@code clearance}; added to every clearance an item asks for itself. */
  public double margin = 0.0;

  /** Narrowest trace the board's rules allow (0: not known); see {@code Router.reach}. */
  public double minWidth = 0.0;

  /** Width written for a net routed narrower than drawn ({@code Router.reach}). */
  public Map<Integer, Double> netDrawn = new LinkedHashMap<>();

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
    r.margin = margin;
    r.minWidth = minWidth;
    r.netDrawn = new LinkedHashMap<>(netDrawn);
    return r;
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

  /** Every clearance {@code by} more (the safety margin, which they then include). */
  public void addMargin(double by) {
    clearance += by;
    netClearance.replaceAll((n, c) -> c + by);
    margin = by;
  }

  /** One clearance for every net (an override of the board's). */
  public void setClearance(double c) {
    clearance = c;
    netClearance.clear();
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
