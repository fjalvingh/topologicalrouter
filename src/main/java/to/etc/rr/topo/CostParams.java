package to.etc.rr.topo;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;

/**
 * Cost model parameters (topo/costs.py ``CostParams``, design sections 9 and 20). All costs are
 * millimetre-equivalents.
 */
public final class CostParams {
  /** Present-congestion weight. */
  public double presFac = 0.5;

  /** Multiplied in per rip-up round. */
  public double presGrowth = 1.5;

  /** History growth per overflow unit. */
  public double histInc = 1.0;

  /** Demand weight. */
  public double wD = 0.5;

  /** Per airwire crossing. */
  public double lambdaX = 2.0;

  /** Per severed net. */
  public double lambdaSever = 50.0;

  /** Per candidate-pair crossing. */
  public double lambdaConf = 5.0;

  /** Relaxed search, per violated crossing. */
  public double crossPenalty = 10.0;

  /** Candidates per connection (Phase 1). */
  public int K = 6;

  /** Candidates per reroute (Phase 2 fallback and Phase 3). */
  public int kReroute = 2;

  /** Candidate cost slack over the shortest. */
  public double alpha = 0.5;

  /** Phase 3 iteration limit. */
  public int maxRounds = 100;

  /** ICM random restarts. */
  public int restarts = 3;

  /** A* heuristic weight; above 1 trades optimality of the estimate for speed. */
  public double hWeight = 1.0;

  /** Connections rerouted against one snapshot of the state, in parallel (section 22). */
  public int batch = 1;

  /** Per via (12.7): more than an over-full gate ever costs, see {@link #presCap}. */
  public double viaCost = 170.0;

  /**
   * With {@code -Dwe.viaPitches.late=K}: the price {@link #viaCost} takes from round K of the main
   * negotiation on (0: none, or taken already: {@link #late}). Before it a via keeps the dear price.
   */
  public double viaLate = 0.0;

  private boolean lateDone;

  /**
   * {@code -Dwe.viaPitches.late}: the cheap via from here on. Called at round K of a negotiation,
   * after the main negotiation where that ended before round K, and by a context that takes up a
   * routing made after the change ({@code Router.adopt}: the parent of the raced variants, a run
   * that goes on from a routing), so that everything after the first K rounds, in whatever
   * context, searches at one price.
   */
  public void late() {
    if (viaLate > 0.0) {
      viaCost = viaLate;
      viaLate = 0.0;
      lateDone = true;
    }
  }

  /** Whether {@link #late} has changed the price. */
  public boolean lateDone() {
    return lateDone;
  }

  /** Vias one connection may take. */
  public int maxVias = 4;

  /**
   * How often a connection is planned when it is placed ({@code Paths.place}): the first plan, and
   * one more for each time its via did not fit where it was planned. (It was 3; with 8 the
   * perturbed bench routes more of km11g-big in 5 of 9 runs and fewer in 2, and where parts stand
   * over parts, each connection a via right there, most of what was open for its via goes in.)
   */
  public int viaTries = 8;

  /** Sweeps of {@code Ripup.unvia} in each settle (vias kept by a wire in the way); 0: none. */
  public int unviaSweeps = 3;

  /**
   * What {@code Ripup.unvia} may pay in copper for each via it takes away, in via worths ({@code
   * Ripup.viaWorth}). At 1, the measure the rest of settle uses, almost nothing is kept: the wires
   * moved for a via typically come back 10 to 20 mm longer. At 10, over perturbed runs, ALU 7 to 4
   * vias, RAM Selector Tree 99 to 77, blinkSP1 6 fewer per run, ulx3s 3, with copper within half a
   * percent (measured 2026-11-08).
   */
  public double unviaTrade = 10.0;

  public CostParams() {}

  /** A copy ({@code dataclasses.replace(params)}). */
  public CostParams copy() {
    CostParams c = new CostParams();
    c.presFac = presFac;
    c.presGrowth = presGrowth;
    c.histInc = histInc;
    c.wD = wD;
    c.lambdaX = lambdaX;
    c.lambdaSever = lambdaSever;
    c.lambdaConf = lambdaConf;
    c.crossPenalty = crossPenalty;
    c.K = K;
    c.kReroute = kReroute;
    c.alpha = alpha;
    c.maxRounds = maxRounds;
    c.restarts = restarts;
    c.hWeight = hWeight;
    c.batch = batch;
    c.viaCost = viaCost;
    c.viaLate = viaLate;
    c.lateDone = lateDone;
    c.maxVias = maxVias;
    c.viaTries = viaTries;
    c.unviaSweeps = unviaSweeps;
    c.unviaTrade = unviaTrade;
    return c;
  }

  /**
   * The most an over-full gate is ever charged: beyond a few crossing penalties a higher price only
   * blunts the A* heuristic.
   */
  public double presCap() {
    return 10.0 * crossPenalty;
  }

  /** Section 20 defaults, scaled by the median pad pitch. */
  /**
   * T26 ({@code -Dwe.viaPitches=N}, 0: off): a via costs N median pad pitches of trace in every
   * search, in place of 1.7 {@link #presCap} (170 pitches, 110 mm on the mainboard). At 170 any
   * way round on one layer up to that long is cheaper than a via; the mainboard routed 29 fewer
   * connections open a variant at 30 mm (46 pitches) over three seeds, for 1.5 % more vias.
   */
  public static final double VIA_PITCHES = Double.parseDouble(System.getProperty("we.viaPitches", "0"));

  /**
   * With {@link #VIA_PITCHES}: {@code -Dwe.viaPitches.late=K} keeps the dear via (170 pitches) for
   * the first routes and the first K rounds of the main negotiation, and the cheap one after
   * ({@link #late}: also where the negotiation ends before round K, and after the race). On
   * blinkSP1 the cheap via from the start left 2.3 connections open a variant after the negotiation
   * against 1.1: layers changed before anything had been sorted out (12.7).
   */
  public static final int VIA_LATE_ROUND = Integer.getInteger("we.viaPitches.late", 0);

  public static CostParams forMap(PlanarMap pmap) {
    return forMap(pmap, Map.of());
  }

  /**
   * Section 20 defaults, scaled by the median pad pitch, then {@code overrides} (by the Python's
   * names, {@code pres_fac}, or the Java's, {@code presFac}).
   */
  public static CostParams forMap(PlanarMap pmap, Map<String, ? extends Number> overrides) {
    double pitch = Costs.medianPadPitch(pmap);
    CostParams params = new CostParams();
    params.lambdaX = 2 * pitch;
    params.lambdaSever = 50 * pitch;
    params.lambdaConf = 5 * pitch;
    params.crossPenalty = 10 * pitch;
    // A via is dearer than an over-full gate ever gets. A connection then stays on one layer while
    // rip-up sorts that layer out, and changes layer only if its route there is still over-full in
    // several places at the highest price; with a cheap via it would change layer in the first
    // round, before anything has been sorted out (12.7).
    params.viaCost = VIA_PITCHES > 0.0 && VIA_LATE_ROUND <= 0 ? VIA_PITCHES * pitch : 1.7 * params.presCap();
    params.viaLate = VIA_PITCHES > 0.0 && VIA_LATE_ROUND > 0 ? VIA_PITCHES * pitch : 0.0;
    for (var e : overrides.entrySet()) {
      params.set(e.getKey(), e.getValue());
    }
    return params;
  }

  /** Sets a parameter by name; IllegalArgumentException for one there is not (TypeError). */
  public void set(String name, Number value) {
    Field f = field(name);
    if (f == null) {
      throw new IllegalArgumentException("unknown cost parameter '" + name + "'");
    }
    try {
      if (f.getType() == int.class) {
        f.setInt(this, value.intValue());
      } else {
        f.setDouble(this, value.doubleValue());
      }
    } catch (IllegalAccessException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private static Field field(String name) {
    String camel = name;
    if (name.contains("_")) {
      StringBuilder sb = new StringBuilder();
      boolean up = false;
      for (char ch : name.toCharArray()) {
        if (ch == '_') {
          up = true;
        } else {
          sb.append(up ? Character.toUpperCase(ch) : ch);
          up = false;
        }
      }
      camel = sb.toString();
    }
    for (Field f : CostParams.class.getFields()) {
      if (!Modifier.isStatic(f.getModifiers()) && f.getName().equalsIgnoreCase(camel)) {
        return f;
      }
    }
    return null;
  }
}
