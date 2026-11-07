package to.etc.weaveengine.board;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Design rules (board.py ``Rules``). {@code traceWidth} is the default class; {@code netWidth}
 * holds the widths of nets in other classes. One clearance {@code s} applies to all classes (the
 * largest in the design, so it is conservative).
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

  public double pitch() {
    return baseWidth() + clearance;
  }

  /**
   * The clearance foreign copper keeps from an item that asks {@code own} of it (a local clearance
   * of its part, or what the hole clearance needs where its copper ring is narrow), or only the
   * rule's if that is more or {@code own} is 0. KiCad checks the larger of the two.
   */
  public double apart(double own) {
    return own > 0 ? Math.max(clearance, own + margin) : clearance;
  }

  /** Centreline keep-off distance from foreign copper for a base-width trace: s + t/2. */
  public double inflation() {
    return clearance + baseWidth() / 2.0;
  }

  public double edgeClearanceOrDefault() {
    return edgeClearance == null ? clearance : edgeClearance;
  }

  public double outlineInset() {
    return edgeClearanceOrDefault() + baseWidth() / 2.0;
  }
}
