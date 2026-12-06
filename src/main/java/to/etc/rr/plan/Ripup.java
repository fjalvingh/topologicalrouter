package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.topo.CostParams;
import to.etc.rr.topo.Search;
import to.etc.rr.topo.Search.Route;
import to.etc.rr.topo.Site;
import to.etc.rr.topo.Step;
import to.etc.rr.topo.TopoState;

/** Phase 3: negotiated rip-up and reroute, and Phase 4 refinement (plan/ripup.py, section 10). */
public final class Ripup {
  private Ripup() {}

  public static final int STALL_LIMIT = Integer.getInteger("we.neg.stall", 8); // (-Dwe.neg.stall: experiment)
  public static final int QUIET_STALL_LIMIT = 3;

  /**
   * A connection this many times longer than it would be alone on the board is in a detour ({@link
   * #untangle}).
   */
  public static final double DETOUR = 1.25;

  /** Wires moved out of the way of one detour, at most. */
  public static final int MOST_MOVED = 12;

  /** Tests: after each undone try, compare everything with before (RR_CHECK_UNDO). */
  public static boolean checkUndo =
      System.getenv("RR_CHECK_UNDO") != null
          && !System.getenv("RR_CHECK_UNDO").isEmpty();

  /** The key of a routing's quality while negotiating: violations, then length. */
  private record Key(int violations, double length) implements Comparable<Key> {
    @Override
    public int compareTo(Key o) {
      return violations != o.violations
          ? Integer.compare(violations, o.violations)
          : Double.compare(length, o.length);
    }
  }

  private static Key key(Context ctx) {
    return new Key(ctx.violations(), ctx.estimatedLength());
  }

  private record Over(Layer layer, int e) {}

  /**
   * Debug ({@code -Dwe.negLog=DIR}): each round of the main negotiation writes its over-full gates to
   * DIR/neg-v{variant}.txt, one line a round: "round R" then "layer:gate:x:y:load:cap:wires" per gate.
   */
  static final String NEG_LOG = System.getProperty("we.negLog");

  /** Experiment ({@code -Dwe.neg.longFirst}): the main negotiation routes the longer connections first. */
  static final boolean NEG_LONG_FIRST = Boolean.getBoolean("we.neg.longFirst");

  private static void logRound(Context ctx, List<Over> over) {
    StringBuilder b = new StringBuilder("round " + ctx.rounds);
    for (Over o : over) {
      var m = o.layer().pmap;
      var st = o.layer().state;
      int u = m.edgeV[2 * o.e()], v = m.edgeV[2 * o.e() + 1];
      b.append(String.format(java.util.Locale.ROOT, " %d:%d:%.3f:%.3f:%.2f:%.2f:%s", o.layer().index, o.e(),
          (m.vx[u] + m.vx[v]) / 2, (m.vy[u] + m.vy[v]) / 2, st.load[o.e()], st.cap[o.e()],
          java.util.Arrays.toString(st.gateOrder.get(o.e()).toArray()).replace(" ", "")));
    }
    b.append('\n');
    try {
      java.nio.file.Path f = java.nio.file.Path.of(NEG_LOG, "neg-v" + ctx.variant + ".txt");
      java.nio.file.Files.writeString(f, b, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private static List<Over> overflowed(Context ctx) {
    List<Over> over = new ArrayList<>();
    for (Layer layer : ctx.layers) {
      for (int e : layer.state.overflowedGates()) {
        over.add(new Over(layer, e));
      }
    }
    return over;
  }

  public static void negotiate(Context ctx) {
    negotiate(ctx, null);
  }

  /** The gates over-full now, on every layer. */
  public static int overCount(Context ctx) {
    int n = 0;
    for (Layer layer : ctx.layers) {
      n += layer.state.overflowedGates().size();
    }
    return n;
  }

  /**
   * Loop until zero overflow and zero unrouted, or the iteration limit. The best solution seen
   * (fewest violations, then shortest) is kept.
   */
  public static void negotiate(Context ctx, Integer maxRounds) {
    CostParams params = ctx.params;
    int most0 = maxRounds == null ? params.maxRounds : maxRounds;
    Key bestKey = null;
    Context.Snapshot bestSnap = null;
    int stall = 0;
    int firstViolations = Math.max(1, ctx.violations());
    // T1 experiment: judge a round by what legalising and filling it leaves open.
    boolean judge = maxRounds == null && JUDGE != 0;
    int bestJudged = Integer.MAX_VALUE;
    Key bestJudgedKey = null;
    Context.Snapshot bestJudgedSnap = null;
    int judgedStall = 0;
    String judgedNote = "";
    Map<Integer, Integer> squeezing = new HashMap<>(); // via pad -> rounds it has squeezed a wire
    int squeezedRips = 0;

    for (int iteration = 0; iteration < most0 + 1; iteration++) {
      if (ctx.rounds >= CostParams.VIA_LATE_ROUND) {
        ctx.params.late(); // (-Dwe.viaPitches.late: the cheap via from here on, in whatever negotiation)
      }
      Key k = key(ctx);
      boolean better = bestKey == null || k.compareTo(bestKey) < 0;
      Context.Snapshot here = null;
      if (better) {
        bestKey = k;
        bestSnap = here = ctx.snapshot();
        stall = 0;
      } else {
        stall++;
      }
      if (judge && (ctx.rounds % JUDGE == 0 || better)) {
        if (here == null) {
          here = ctx.snapshot();
        }
        legalise(ctx);
        int open = ctx.unrouted.size();
        ctx.restore(here);
        judgedNote = " judged " + open;
        if (open < bestJudged || (open == bestJudged && k.compareTo(bestJudgedKey) < 0)) {
          bestJudged = open;
          bestJudgedKey = k;
          bestJudgedSnap = here;
          judgedStall = 0;
        } else {
          judgedStall++;
        }
        if (JUDGE_STALL) {
          stall = judgedStall;
        }
      } else {
        judgedNote = "";
      }
      List<Over> over = overflowed(ctx);
      if (NEG_LOG != null && maxRounds == null) {
        logRound(ctx, over);
      }
      boolean skipOld = repSkipOld(ctx);
      List<Integer> openConns = new ArrayList<>();
      for (int w : ctx.unrouted) {
        if (!ctx.conns.get(w).dead && !(skipOld && ctx.repairOldOpen.contains(w))) {
          openConns.add(w);
        }
      }
      // Once nothing is over-full, a round only changes which connections are the open ones: if
      // that has stopped helping, it will not start again.
      int limit = over.isEmpty() ? QUIET_STALL_LIMIT : STALL_LIMIT;
      boolean done = over.isEmpty() && openConns.isEmpty();
      boolean stop = done || stall >= limit || ctx.rounds >= most0;
      ctx.stages.add(
          "round " + ctx.rounds + " open " + openConns.size() + " over " + over.size() + " stall "
              + stall + " key " + k.violations() + " best " + bestKey.violations() + judgedNote
              + (!stop ? "" : done ? " (stop: all done)" : stall >= limit ? " (stop: stalled)" : " (stop: rounds)"));
      if (stop) {
        break;
      }
      ctx.rounds++;
      // For the estimate of the time left: the rounds still to run, this one included, if none of
      // them improves on the best; and at most.
      int most = most0 - ctx.rounds + 1;
      Map<String, Object> more = new LinkedHashMap<>();
      more.put("round", ctx.rounds);
      more.put("quiet", Math.min(limit - stall, most));
      more.put("most", most);
      ctx.report(
          "rip-up",
          firstViolations - Math.min(firstViolations, bestKey.violations()),
          firstViolations,
          more);

      // 1. Raise prices, up to the cap.
      double capT1 = T1_CAP > 0 && maxRounds == null ? T1_CAP * params.crossPenalty : params.presCap();
      params.presFac = Math.min(capT1, params.presFac * params.presGrowth);
      double histT1 = T1_HIST > 0 && maxRounds == null ? T1_HIST : params.histInc;
      for (Over o : over) {
        o.layer().state.hist[o.e()] += histT1 * o.layer().state.overflow(o.e());
      }

      // 2. Rip-up set: wires on over-capacity gates, plus the blocking set of the cheapest relaxed
      //    path of each unrouted connection (8.5).
      Set<Integer> rip = new HashSet<>();
      boolean repairExcess = ctx.repairViolators != null && "excess".equals(repRip(ctx));
      if (repairExcess) {
        // T9 experiment (the repair only): from each over-full gate only as much as it is over by,
        // the wires in no violation of the drawing first (a neighbour gives way, the violators keep
        // their way and get room), then the shorter; a connection already going counts on every
        // gate it is on.
        for (Over o : over) {
          TopoState st = o.layer().state;
          to.etc.rr.topo.PlanarMap pm = o.layer().pmap;
          double excess = st.load[o.e()] - st.cap[o.e()];
          int[] on = st.gateOrder.get(o.e()).toArray();
          for (int w : on) {
            Connection c = ctx.conns.get(w);
            if (rip.contains(c.whole())) {
              excess -= pm.on(o.e(), c.weight, c.netId);
            }
          }
          Integer[] by = new Integer[on.length];
          for (int i = 0; i < on.length; i++) {
            by[i] = on[i];
          }
          Arrays.sort(
              by,
              (a, b) -> {
                Connection ca = ctx.conns.get(a);
                Connection cb = ctx.conns.get(b);
                boolean va = ctx.repairViolators.contains(ca.whole());
                boolean vb = ctx.repairViolators.contains(cb.whole());
                if (va != vb) {
                  return va ? 1 : -1;
                }
                int c = Double.compare(ctx.conns.get(ca.whole()).airLen, ctx.conns.get(cb.whole()).airLen);
                return c != 0 ? c : Integer.compare(a, b);
              });
          for (int i = 0; i < by.length && excess > 1e-9; i++) {
            Connection c = ctx.conns.get(by[i]);
            if (rip.add(c.whole())) {
              excess -= pm.on(o.e(), c.weight, c.netId);
            }
          }
        }
      } else if (RIP_EXCESS) {
        // T1 experiment: from each over-full gate only as many wires as it is over by, those on
        // the most over-full gates first.
        Map<Integer, Integer> hits = new HashMap<>();
        for (Over o : over) {
          for (int w : o.layer().state.gateOrder.get(o.e()).toArray()) {
            hits.merge(ctx.conns.get(w).whole(), 1, Integer::sum);
          }
        }
        for (Over o : over) {
          int need = Math.max(1, o.layer().state.overflow(o.e()));
          int[] on = o.layer().state.gateOrder.get(o.e()).toArray();
          int have = 0;
          for (int w : on) {
            if (rip.contains(ctx.conns.get(w).whole())) {
              have++;
            }
          }
          Integer[] by = new Integer[on.length];
          for (int i = 0; i < on.length; i++) {
            by[i] = on[i];
          }
          Arrays.sort(
              by,
              (a, b) -> {
                int c =
                    Integer.compare(
                        hits.get(ctx.conns.get(b).whole()), hits.get(ctx.conns.get(a).whole()));
                return c != 0 ? c : Integer.compare(a, b);
              });
          for (int i = 0; i < by.length && have < need; i++) {
            if (rip.add(ctx.conns.get(by[i]).whole())) {
              have++;
            }
          }
        }
      } else {
        for (Over o : over) {
          for (int w : o.layer().state.gateOrder.get(o.e()).toArray()) {
            rip.add(w);
          }
        }
      }
      if (SQUEEZE > 0) {
        // T1 experiment: a via of another net that squeezes a wire alone on a gate narrower than
        // one trace round after round has its connection ripped too, so that the via may move.
        Set<Integer> now = new HashSet<>();
        for (Over o : over) {
          TopoState st = o.layer().state;
          to.etc.rr.topo.PlanarMap pm = o.layer().pmap;
          int[] row = st.gateOrder.get(o.e()).toArray();
          if (row.length != 1 || st.cap[o.e()] >= 1.0) {
            continue;
          }
          int net = ctx.conns.get(row[0]).netId;
          for (int end = 0; end < 2; end++) {
            Site site = pm.siteOfVertex.get(pm.edgeV[2 * o.e() + end]);
            if (site != null && site.net >= 0 && site.net != net) {
              now.add(site.pad);
            }
          }
        }
        squeezing.keySet().retainAll(now);
        Map<Integer, Integer> owner = null;
        for (int pad : new TreeSet<>(now)) {
          if (squeezing.merge(pad, 1, Integer::sum) >= SQUEEZE) {
            if (owner == null) {
              owner = new HashMap<>();
              for (Connection c : ctx.conns.values()) {
                for (int sp : c.sites) {
                  owner.put(sp, c.whole());
                }
              }
            }
            Integer x = owner.get(pad);
            if (x != null) {
              rip.add(x);
              squeezedRips++;
            }
            squeezing.remove(pad);
          }
        }
      }
      boolean blockers =
          BLOCKERS == 0 || (BLOCKERS == 1 && maxRounds == null) || (BLOCKERS == 2 && over.isEmpty());
      for (int w : openConns) {
        Connection conn = ctx.conns.get(w);
        Plan r = Paths.find(ctx, conn, Paths.how().mode("relaxed"));
        if (r == null) {
          conn.dead = true;
        } else if (blockers && (ctx.repairOldOpen == null || !ctx.repairOldOpen.contains(w))) {
          rip.addAll(r.blocking());
        }
      }
      Set<Integer> whole = new TreeSet<>(); // a connection through vias goes as a whole
      for (int w : rip) {
        whole.add(ctx.conns.get(w).whole());
      }
      for (int w : whole) {
        ctx.rip(w);
      }

      // 3. Barrier is append-only: rebuild from what is left.
      ctx.rebuildBarrier();

      // 4. Reroute: connections that were stuck go first, then the ripped ones.
      List<Integer> todo = new ArrayList<>();
      for (int w : ctx.unrouted) {
        if (!ctx.conns.get(w).dead && !(skipOld && ctx.repairOldOpen.contains(w))) {
          todo.add(w);
        }
      }
      boolean rippedFirst = REPAIR_ORDER && maxRounds != null;
      boolean violFirst = ctx.repairViolators != null && "viol".equals(repOrder(ctx));
      if (ctx.repairViolators != null) {
        int inTodo = 0;
        for (int w : todo) {
          if (ctx.repairViolators.contains(w)) {
            inTodo++;
          }
        }
        ctx.stages.add("  repair order: " + ctx.repairViolators.size() + " violators, " + inTodo + " of " + todo.size() + " to route" + (violFirst ? " (violators first)" : ""));
      }
      todo.sort(
          (a, b) -> {
            if (violFirst) {
              boolean va = ctx.repairViolators.contains(a);
              boolean vb = ctx.repairViolators.contains(b);
              if (va != vb) {
                return va ? -1 : 1;
              }
            }
            int p = prizedFirst(ctx, a, b);
            if (p != 0) {
              return p;
            }
            boolean ra = whole.contains(a);
            boolean rb = whole.contains(b);
            if (ra != rb) {
              return ra != rippedFirst ? 1 : -1;
            }
            Connection ca = ctx.conns.get(a);
            Connection cb = ctx.conns.get(b);
            if (ca.fails != cb.fails) {
              return Integer.compare(cb.fails, ca.fails);
            }
            int c = Double.compare(ca.airLen, cb.airLen);
            if (NEG_LONG_FIRST && maxRounds == null) {
              c = -c;
            }
            return c != 0 ? c : Integer.compare(a, b);
          });
      Candidates.routeBatch(
          ctx,
          todo,
          (w, r) -> {
            Connection conn = ctx.conns.get(w);
            if (!Paths.place(ctx, conn, r)) {
              conn.fails++;
            }
          });
    }
    if (SQUEEZE > 0) {
      ctx.stages.add("squeezing vias ripped " + squeezedRips);
    }
    if (judge && bestJudgedSnap != null) {
      ctx.restore(bestJudgedSnap);
      ctx.stages.add("judged best " + bestJudged + " key " + bestJudgedKey.violations());
    } else if (bestSnap != null && key(ctx).compareTo(bestKey) > 0) {
      ctx.restore(bestSnap);
    }
    if (maxRounds == null && Boolean.getBoolean("we.t1.dump")) { // T1 experiment only
      for (Over o : overflowed(ctx)) {
        var st = o.layer().state;
        var pm = o.layer().pmap;
        StringBuilder nets = new StringBuilder();
        for (int w : st.gateOrder.get(o.e()).toArray()) {
          nets.append(ctx.conns.get(w).netId).append(',');
        }
        int e0 = o.e();
        int a = pm.edgeV[2 * e0];
        int b = pm.edgeV[2 * e0 + 1];
        ctx.stages.add(
            String.format(
                java.util.Locale.ROOT,
                "gate %s %.2f %.2f load %.2f cap %.2f nets %s ends %.3f,%.3f %s %.3f,%.3f %s kind %d",
                o.layer().name, pm.edgeMid[2 * e0], pm.edgeMid[2 * e0 + 1], st.load[e0], st.cap[e0],
                nets, pm.vx[a], pm.vy[a], vertexWhat(ctx, pm, a), pm.vx[b], pm.vy[b],
                vertexWhat(ctx, pm, b), pm.edgeKind[e0]));
      }
    }
  }

  /** T1 experiment: what a vertex of the map belongs to. */
  private static String vertexWhat(Context ctx, to.etc.rr.topo.PlanarMap pm, int v) {
    int obs = pm.vObs[v];
    if (obs < 0) {
      return "free";
    }
    if (obs == 0) {
      return "outline";
    }
    for (Site s : pm.sites.values()) {
      if (s.obstacle == obs) {
        return (s.active() ? "via" : "site") + ":" + s.net;
      }
    }
    for (var e : pm.padObs.entrySet()) {
      if (e.getValue() == obs) {
        int p = e.getKey();
        for (var pad : ctx.board.pads) {
          if (pad.padId == p) {
            return "pad:" + pad.name + ":" + pad.netId;
          }
        }
        return "pad" + p + ":" + pm.padNet.getOrDefault(p, -1);
      }
    }
    return "obs" + obs;
  }

  /**
   * T9 experiment ({@code -Dwe.t1.repairOrder}): in the short negotiations of the drawing's repair,
   * the wires just ripped are placed again before the connections that were open.
   */
  static final boolean REPAIR_ORDER = Boolean.getBoolean("we.t1.repairOrder");

  /**
   * T9 experiment, the repair's negotiation: what an over-full gate loses, "all" its wires (the
   * default) or "excess" ({@code -Dwe.t9.repRip}, replay setting {@code repRip}).
   */
  static String repRip(Context ctx) {
    return ctx.exp.getOrDefault("repRip", System.getProperty("we.t9.repRip", "all"));
  }

  /**
   * T9 experiment (the repair only; {@code repOld=skip}, a replay setting or {@code -Dwe.t9.repOld}):
   * the repair's negotiation leaves alone the connections that were open before the drawing: it
   * neither routes them again nor counts them as its work. (As it is, every round takes them all
   * up again without regard to room, ends with as many gates over-full as the main negotiation
   * left, and is thrown away: ulx3s 89 open and 1500 to 1800 gates over-full a round, the
   * mainboard no round kept.) They stay open; the fill at the end still tries them.
   */
  static boolean repSkipOld(Context ctx) {
    return ctx.repairOldOpen != null
        && "skip".equals(ctx.exp.getOrDefault("repOld", System.getProperty("we.t9.repOld", "route")));
  }

  /**
   * T9 experiment, the repair's negotiation: "viol" routes the connections in a violation of the
   * drawing first ({@code -Dwe.t9.repOrder}, replay setting {@code repOrder}); else as always.
   */
  static String repOrder(Context ctx) {
    return ctx.exp.getOrDefault("repOrder", System.getProperty("we.t9.repOrder", "as"));
  }

  /** T1 experiment: the main negotiation's price cap in crossing penalties (0: as the parameters say). */
  static final double T1_CAP = Double.parseDouble(System.getProperty("we.t1.cap", "0"));

  /**
   * Whether a connection of a prized net (a pair's, {@code Board.prized}) is placed before the
   * others in the first commit, the negotiation's reroute and the fill ({@code -Dwe.pairs.first},
   * off: the whole mainboard laid 4 pairs and left 33 open in KiCad with it, 7 and 26 without, one
   * run each; nothing changes on a board without pairs).
   */
  static final boolean PAIRS_FIRST = Boolean.getBoolean("we.pairs.first");

  /** -1 when {@code a} is a prized net's connection and {@code b} not, 1 the other way round, else 0. */
  static int prizedFirst(Context ctx, int a, int b) {
    Set<Integer> prized = ctx.board.prized;
    if (!PAIRS_FIRST || prized.isEmpty()) {
      return 0;
    }
    boolean pa = prized.contains(ctx.conns.get(a).netId);
    boolean pb = prized.contains(ctx.conns.get(b).netId);
    return pa == pb ? 0 : pa ? -1 : 1;
  }

  /** T1 experiment: the main negotiation's history step (0: as the parameters say). */
  static final double T1_HIST = Double.parseDouble(System.getProperty("we.t1.hist", "0"));

  /** T1 experiment: rounds a via may squeeze a wire before its connection is ripped (0: never). */
  static final int SQUEEZE = Integer.getInteger("we.t1.squeeze", 0);

  /** T1 experiment: rip from an over-full gate only as many wires as it is over by. */
  static final boolean RIP_EXCESS = Boolean.getBoolean("we.t1.ripExcess");

  /**
   * T1 experiment: when what blocks an open connection is ripped (0: always, 1: not in the
   * repair's negotiations, 2: only when no gate is over-full).
   */
  static final int BLOCKERS = Integer.getInteger("we.t1.blockers", 0);

  /** T1 experiment: judge every this many rounds by legalising (0: off). */
  static final int JUDGE = Integer.getInteger("we.t1.judge", 0);

  /** T1 experiment: the stall counts rounds without a better judged one. */
  static final boolean JUDGE_STALL = Boolean.getBoolean("we.t1.judgeStall");

  /**
   * Final guarantee: no gate over capacity. Rips the worst offenders, then places whatever is
   * unrouted that fits without creating overflow.
   */
  public static void legalise(Context ctx) {
    legalise(ctx, Set.of());
  }

  /** {@link #legalise(Context)}, with the open connections in {@code hold} left open. */
  public static void legalise(Context ctx, Set<Integer> hold) {
    while (true) {
      Map<Integer, Integer> count = new LinkedHashMap<>();
      for (Layer layer : ctx.layers) {
        for (int e : layer.state.overflowedGates()) {
          for (int w : layer.state.gateOrder.get(e).toArray()) {
            count.merge(ctx.conns.get(w).whole(), 1, Integer::sum);
          }
        }
      }
      if (count.isEmpty()) {
        break;
      }
      // the connection in the most over-full gates, one of a net that is not prized first
      int worst = -1;
      boolean worstPrized = false;
      Set<Integer> prized = ctx.board.prized;
      for (var e : count.entrySet()) {
        boolean pr = !prized.isEmpty() && prized.contains(ctx.conns.get(e.getKey()).netId);
        if (worst < 0
            || (worstPrized && !pr)
            || (worstPrized == pr
                && (e.getValue() > count.get(worst)
                    || (e.getValue().equals(count.get(worst)) && e.getKey() > worst)))) {
          worst = e.getKey();
          worstPrized = pr;
        }
      }
      ctx.rip(worst);
    }
    ctx.rebuildBarrier();
    fill(ctx, hold);
  }

  /**
   * T9 experiment ({@code repLegal=try}, the router's repair only): before {@link #legalise}, each
   * over-full gate is relieved by moving one of its wires where it fits: in turn, those not in
   * {@code violators} first, then the shorter, each is lifted and placed again with room on every
   * gate ({@link #fill}'s search); the first that goes stays, a try that does not is taken back
   * exactly ({@link Context#lift}, {@link Context#putBack}). Passes until a pass moves nothing.
   * Returns {wires moved, tries, gates over-full at the start}.
   */
  public static int[] tryLegalise(Context ctx, Set<Integer> violators) {
    int moved = 0;
    int tries = 0;
    int over0 = 0;
    for (Layer layer : ctx.layers) {
      over0 += layer.state.overflowedGates().size();
    }
    ctx.rebuildBarrier();
    Set<Integer> done = new HashSet<>(); // (a wire moves once: no going back and forth)
    for (int passes = 0; passes < 10; passes++) {
      int pass = 0;
      for (int li = 0; li < ctx.layers.size(); li++) {
        Layer layer = ctx.layers.get(li);
        for (int e : new TreeSet<>(layer.state.overflowedGates())) {
          if (layer.state.overflow(e) <= 0) {
            continue; // (an earlier move relieved it)
          }
          Set<Integer> on = new TreeSet<>();
          for (int w : layer.state.gateOrder.get(e).toArray()) {
            on.add(ctx.conns.get(w).whole());
          }
          List<Integer> order = new ArrayList<>(on);
          order.sort(
              (a, b) -> {
                boolean va = violators.contains(a);
                boolean vb = violators.contains(b);
                if (va != vb) {
                  return va ? 1 : -1;
                }
                int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
                return c != 0 ? c : Integer.compare(a, b);
              });
          for (int w : order) {
            Connection conn = ctx.conns.get(w);
            if (conn == null || !conn.routed() || done.contains(w)) {
              continue;
            }
            done.add(w);
            tries++;
            Context.Lifted saved = ctx.lift(conn);
            ctx.record();
            boolean in;
            try {
              in = Paths.place(ctx, conn, Paths.find(ctx, conn, Paths.how().hardCap(true)), Paths.how().hardCap(true));
            } catch (RuntimeException ex) {
              ctx.undo();
              ctx.putBack(conn, saved);
              throw ex;
            }
            if (in) {
              ctx.trail = null; // (it stays)
              pass++;
              break;
            }
            ctx.undo();
            ctx.putBack(conn, saved);
          }
        }
      }
      moved += pass;
      if (pass == 0) {
        break;
      }
    }
    return new int[] {moved, tries, over0};
  }

  /** Whether any gate is over capacity. */
  static boolean overFull(Context ctx) {
    for (Layer layer : ctx.layers) {
      if (!layer.state.overflowedGates().isEmpty()) {
        return true;
      }
    }
    return false;
  }

  public static int fill(Context ctx) {
    return fill(ctx, Set.of());
  }

  /**
   * Places every open connection that fits with no gate over capacity, shortest first, until a pass
   * places none (one placed can be what another was waiting for: its vias are new places to change
   * layer). Nothing is ripped up, so this only ever adds. Returns the number placed.
   *
   * <p>Negotiation does not do this: there an over-full gate is cheaper than a via (9), so that it
   * settles which connections share a layer, and an open connection that could go round by vias
   * keeps asking for the gate instead.
   */
  public static int fill(Context ctx, Set<Integer> hold) {
    int placed = 0;
    while (true) {
      int before = ctx.unrouted.size();
      List<Integer> open = new ArrayList<>();
      for (int w : ctx.unrouted) {
        if (!hold.contains(w)) {
          open.add(w);
        }
      }
      open.sort(
          (a, b) -> {
            int p = prizedFirst(ctx, a, b);
            if (p != 0) {
              return p;
            }
            int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
            return c != 0 ? c : Integer.compare(a, b);
          });
      for (int w : open) {
        Connection conn = ctx.conns.get(w);
        Paths.place(
            ctx, conn, Paths.find(ctx, conn, Paths.how().hardCap(true)), Paths.how().hardCap(true));
      }
      if (ctx.unrouted.size() == before) {
        return placed;
      }
      placed += before - ctx.unrouted.size();
    }
  }

  public static void settle(Context ctx) {
    settle(ctx, Set.of(), false);
  }

  /**
   * Being judged (review of 2026-12-06, N1; {@code -Dwe.x.hold=true}): the settle's first legalise
   * leaves the held connections open too, as its Javadoc says of all of settle.
   */
  static final boolean X_HOLD = Boolean.getBoolean("we.x.hold");

  /**
   * From whatever negotiation left to a legal routing with nothing more to add: no gate over
   * capacity, routes shortened (Phase 4), and every open connection that fits placed. Shorter
   * routes leave room, so filling and shortening alternate while filling places anything. With
   * {@code vias}, each connection through vias is then planned again, the others being in their
   * final places. The connections in {@code hold} are left exactly as they are.
   */
  public static void settle(Context ctx, Set<Integer> hold, boolean vias) {
    legalise(ctx, X_HOLD ? hold : Set.of());
    if (ctx.options.refine) {
      ctx.report("refinement");
      refine(ctx, 2, hold);
      while (fill(ctx, hold) != 0) {
        refine(ctx, 2, hold);
      }
      // Detours before vias: undoing one moves wires and puts them back where they now fit,
      // through a via if need be, and what it frees lets others place. Planned last, the vias see
      // the routing as it will stay.
      if (ctx.options.untangle && untangle(ctx, hold, 3) != 0) {
        refine(ctx, 2, hold);
        fill(ctx, hold);
      }
      // Vias that a wire in the way keeps: the connection goes in with fewer, the wire is moved.
      if (vias
          && ctx.options.untangle
          && ctx.params.unviaSweeps > 0
          && unvia(ctx, hold, ctx.params.unviaSweeps) != 0) {
        refine(ctx, 2, hold);
        fill(ctx, hold);
      }
      for (int i = 0; i < (vias ? 3 : 0); i++) { // (what is filled after may go through vias again)
        if (replan(ctx, 3, hold) == 0) {
          break;
        }
        refine(ctx, 2, hold);
        fill(ctx, hold);
      }
      // What is open after all that and has wires or vias of the router's own in its way: they
      // give way. Last, so that it takes no room from the passes above, which place most of what
      // the first fill leaves.
      if (ctx.options.rescue && rescue(ctx, hold, RESCUE_SWEEPS) != 0) {
        refine(ctx, 2, hold);
        fill(ctx, hold);
      }
      // A via that went (a connection planned again without it) lets the map's triangles round
      // its place fall back, and a side that then joins two things with wires between them may
      // show a gap no side measured before, with more in it than fit. It is known now: what is
      // over goes out and is placed again where there is room.
      if (overFull(ctx)) {
        legalise(ctx, hold);
        refine(ctx, 2, hold);
      }
    }
  }

  /**
   * What each connection's route would be on the board with nothing else on it: its length through
   * the middles of its gates on an empty state, the least over the layers it can use (a connection
   * that must change layer: infinite). Worked out once per run; the board does not change.
   */
  public static Map<Integer, Double> alone(Context ctx) {
    Map<Integer, Double> kept = ctx.alone;
    if (kept == null) {
      List<TopoState> empty = new ArrayList<>();
      for (Layer layer : ctx.layers) {
        empty.add(new TopoState(layer.pmap));
      }
      kept = new LinkedHashMap<>();
      for (var e : ctx.conns.entrySet()) {
        Connection c = e.getValue();
        if (c.parent == null) {
          double least = Double.POSITIVE_INFINITY;
          for (int li : c.layers) {
            Route r =
                Search.route(
                    ctx.layers.get(li).pmap,
                    empty.get(li),
                    c.src,
                    c.dst,
                    Search.options()
                        .params(ctx.params)
                        .congestion(false)
                        .weight(c.weight)
                        .net(c.netId));
            if (r != null && r.length < least) {
              least = r.length;
            }
          }
          kept.put(e.getKey(), least);
        }
      }
      ctx.alone = kept;
    }
    return kept;
  }

  private record Try(int w, Set<Integer> move) {}

  /**
   * Detours undone by moving what is in the way (design 11a).
   *
   * <p>Most of the copper a routing has beyond what its connections would take alone on the board
   * is in a few long detours, and what forces each of them is a handful of other wires: crossing
   * its short way, or filling a gate on it. Refinement moves one connection at a time, with
   * everything else where it is, so it never finds these. Here, longest detour first: the cheapest
   * way for the connection with crossings allowed and capacity ignored names what is in the way;
   * those wires are taken out with it, it is put in by its short way, and they are put back
   * wherever they now fit ({@link #fill}). The result is kept if nothing is left open that was not,
   * no gate is over-full, and the copper (vias at their worth, as {@link #replan} counts them) is
   * less by a pitch; otherwise the board is restored exactly. Returns the number kept.
   */
  public static int untangle(Context ctx, Set<Integer> hold, int sweeps) {
    double pitch = ctx.layers.get(0).pmap.pitch;
    double worth = viaWorth(ctx);
    Map<Integer, Double> lone = alone(ctx);
    int kept = 0;
    Set<Try> failed = new HashSet<>();
    for (int sweep = 0; sweep < sweeps; sweep++) {
      Map<Integer, Double> was = ctx.copper();
      List<Integer> detours = new ArrayList<>();
      for (var e : was.entrySet()) {
        int w = e.getKey();
        if (!hold.contains(w)
            && e.getValue()
                > DETOUR * lone.getOrDefault(w, Double.POSITIVE_INFINITY) + 2.0 * pitch) {
          detours.add(w);
        }
      }
      detours.sort((a, b) -> Double.compare(lone.get(a) - was.get(a), lone.get(b) - was.get(b)));
      int changed = 0;
      for (int w : detours) {
        Connection conn = ctx.conns.get(w);
        if (!conn.routed()) {
          continue;
        }
        Context.Lifted saved = ctx.lift(conn);
        Plan shortWay = Paths.find(ctx, conn, Paths.how().mode("relaxed").congestion(false));
        ctx.putBack(conn, saved);
        if (shortWay == null || was.get(w) - shortWay.length() < 2.0 * pitch) {
          continue; // its short way is not much shorter than the way it has: nothing to win
        }
        Set<Integer> move = new TreeSet<>();
        for (int x : shortWay.blocking()) {
          move.add(ctx.conns.get(x).whole());
        }
        for (Route r :
            shortWay.routes) { // and what fills the gates of the short way that have no room for it
          TopoState state = ctx.layers.get(r.layer).state;
          for (int g : r.gates()) {
            if (!state.fits(g, conn.weight, conn.netId)) {
              for (int x : state.gateOrder.get(g).toArray()) {
                move.add(ctx.conns.get(x).whole());
              }
            }
          }
        }
        move.remove(w);
        boolean held = false;
        for (int x : move) {
          if (hold.contains(x)) {
            held = true;
          }
        }
        if (move.isEmpty()
            || move.size() > MOST_MOVED
            || held
            || failed.contains(new Try(w, move))) {
          continue; // (the same try, refused already in this call: it would be refused again but
                    // for chance)
        }
        Set<Integer> nets = new TreeSet<>();
        nets.add(conn.netId);
        for (int x : move) {
          nets.add(ctx.conns.get(x).netId);
        }
        for (int x : ctx.unrouted) {
          nets.add(ctx.conns.get(x).netId);
        }
        double before = total(ctx, nets, worth);
        Set<Integer> openBefore = new HashSet<>(ctx.unrouted);
        Map<Long, Integer> overBefore = over(ctx);
        Context.Snapshot check = checkUndo ? ctx.snapshot() : null;
        // Lifted, not ripped, and what goes in recorded: a try that does not pay is undone exactly,
        // by taking out what it put in and putting back what it lifted, last first.
        List<Connection> lifting = new ArrayList<>();
        lifting.add(conn);
        for (int x : move) {
          lifting.add(ctx.conns.get(x));
        }
        List<Object[]> lifted = new ArrayList<>();
        for (Connection c : lifting) {
          if (c.routed()) {
            lifted.add(new Object[] {c, ctx.lift(c)});
          }
        }
        ctx.record();
        Plan plan = Paths.find(ctx, conn, Paths.how().hardCap(true).congestion(false));
        if (plan != null && ctx.commit(conn, plan)) {
          // What was moved goes back where it now fits, shortest first; the first that does not
          // fit ends the try (it would be left open).
          List<Integer> back = new ArrayList<>(move);
          back.sort(
              (a, b) -> {
                int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
                return c != 0 ? c : Integer.compare(a, b);
              });
          for (int x : back) {
            Connection cx = ctx.conns.get(x);
            if (!Paths.place(
                ctx,
                cx,
                Paths.find(ctx, cx, Paths.how().hardCap(true)),
                Paths.how().hardCap(true))) {
              break;
            }
          }
        }
        Map<Long, Integer> after = over(ctx);
        boolean noWorse = true; // (no gate over-full that was not, or more)
        for (var e : after.entrySet()) {
          if (e.getValue() > overBefore.getOrDefault(e.getKey(), 0)) {
            noWorse = false;
          }
        }
        if (conn.routed()
            && openBefore.containsAll(ctx.unrouted)
            && total(ctx, nets, worth) < before - pitch
            && noWorse) {
          ctx.trail = null;
          changed++;
        } else {
          failed.add(new Try(w, Set.copyOf(move)));
          ctx.undo();
          for (int i = lifted.size() - 1; i >= 0; i--) {
            ctx.putBack((Connection) lifted.get(i)[0], (Context.Lifted) lifted.get(i)[1]);
          }
          if (check != null) {
            same(ctx, check);
          }
        }
      }
      ctx.rebuildBarrier();
      kept += changed;
      if (changed == 0) {
        break;
      }
    }
    return kept;
  }

  /**
   * Vias that wires in the way keep in place: {@link #untangle}'s
   * moves with fewer vias as the goal.
   *
   * <p>{@link #replan} plans a connection through vias again with every other wire where it is, so a
   * via whose way round is blocked by one wire stays. Here, for each connection with vias of its
   * own, most first: the cheapest way with fewer new vias, crossings allowed and capacity ignored,
   * names the wires in the way; they are taken out with the connection, it is put in by that way
   * under hard capacity, and they are put back wherever they now fit. The result is kept if
   * nothing is left open that was not, no gate is over-full that was not, the board has fewer vias,
   * and the copper of the nets involved has grown by less than {@link CostParams#unviaTrade} via
   * worths ({@link #viaWorth}) for each via gone; otherwise the board is restored exactly. Returns
   * the number of tries kept.
   */
  public static int unvia(Context ctx, Set<Integer> hold, int sweeps) {
    double worth = viaWorth(ctx);
    double trade = ctx.params.unviaTrade * worth;
    int kept = 0;
    Set<Try> failed = new HashSet<>();
    for (int sweep = 0; sweep < sweeps; sweep++) {
      List<int[]> through = new ArrayList<>(); // (wire, vias of its own)
      for (Connection c : ctx.conns.values()) {
        if (c.parent == null && c.sites.length > 0 && !hold.contains(c.wireId)) {
          List<Connection> pieces = new ArrayList<>();
          for (int p : c.pieces) {
            pieces.add(ctx.conns.get(p));
          }
          int own = ownVias(ctx, pieces);
          if (own > 0) {
            through.add(new int[] {c.wireId, own});
          }
        }
      }
      through.sort(
          (a, b) -> {
            if (a[1] != b[1]) {
              return Integer.compare(b[1], a[1]);
            }
            int c = Double.compare(ctx.conns.get(b[0]).airLen, ctx.conns.get(a[0]).airLen);
            return c != 0 ? c : Integer.compare(a[0], b[0]);
          });
      int changed = 0;
      for (int[] t : through) {
        Connection conn = ctx.conns.get(t[0]);
        if (!conn.routed() || conn.sites.length == 0) {
          continue; // (moved by an earlier try of this sweep)
        }
        for (int fewer = 0; fewer < t[1]; fewer++) {
          Boolean done = unviaOnce(ctx, conn, fewer, hold, failed, worth, trade);
          if (done != null) {
            if (done) {
              changed++;
            }
            break; // tried (kept or not): the next connection
          }
        }
      }
      ctx.rebuildBarrier();
      kept += changed;
      if (changed == 0) {
        break;
      }
    }
    return kept;
  }

  /** Vias on the board: via sites in use. */
  static int activeVias(Context ctx) {
    int n = 0;
    for (Site s : ctx.layers.get(0).pmap.sites.values()) {
      if (s.active()) {
        n++;
      }
    }
    return n;
  }

  /** Sweeps of {@link #rescue} in a settle: one placed can be what another was waiting for. */
  public static final int RESCUE_SWEEPS = 3;

  /**
   * What is open because wires or vias of the router's own are in its way gets its place, and they
   * are put where they then fit: {@link #untangle}'s moves with an open connection going in as the
   * goal, on what {@link Diagnosis} names as in the way.
   *
   * <p>{@link #fill} only adds, so a connection whose one way is taken stays open however many
   * other ways the wire in it has. Here, for each open connection, shortest first: its cheapest way
   * through gates that may be full, or failing that across wires, names what is in the way (the
   * wires on the gates with no room for it, the wires crossed); they are taken out, it is put in
   * with no gate over-full, and they are put back wherever they now fit. If it has room and its
   * via does not fit, the wires beside the via and the connections whose vias stand there are
   * taken out with the next try; if it still has no way, the connections whose vias stand at the
   * ends of the gates without room are (a via takes room from the gates it stands at). A try is kept if the connection is in, nothing is open that was
   * not, and no gate is over-full that was not; otherwise the board is restored exactly. A
   * connection taken off for a rule its trace broke ({@link Context#broke}) is left: it would go
   * the same way. Returns the number of connections gained.
   */
  public static int rescue(Context ctx, Set<Integer> hold, int sweeps) {
    int kept = 0;
    Set<Try> failed = new HashSet<>();
    for (int sweep = 0; sweep < sweeps; sweep++) {
      List<Integer> open = new ArrayList<>();
      for (int w : ctx.unrouted) {
        Connection c = ctx.conns.get(w);
        if (c != null && c.parent == null && !hold.contains(w) && !ctx.broke.containsKey(w)) {
          open.add(w);
        }
      }
      open.sort(
          (a, b) -> {
            int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
            return c != 0 ? c : Integer.compare(a, b);
          });
      int changed = 0;
      for (int w : open) {
        Connection conn = ctx.conns.get(w);
        if (conn != null && !conn.routed() && rescueOnce(ctx, conn, hold, failed)) {
          changed++;
        }
      }
      ctx.rebuildBarrier();
      kept += changed;
      if (changed == 0) {
        break;
      }
    }
    return kept;
  }

  /** One try of {@link #rescue} (two if the first shows what its via does not fit beside). */
  private static boolean rescueOnce(Context ctx, Connection conn, Set<Integer> hold, Set<Try> failed) {
    int w = conn.wireId;
    Plan way = Paths.find(ctx, conn);
    if (way == null) {
      way = Paths.find(ctx, conn, Paths.how().mode("relaxed"));
    }
    if (way == null) {
      return false; // walled in: nothing of the router's own to move
    }
    Set<Integer> move = new TreeSet<>();
    for (int x : way.blocking()) {
      move.add(ctx.conns.get(x).whole());
    }
    for (Route r : way.routes) { // and what fills the gates of that way that have no room for it
      TopoState state = ctx.layers.get(r.layer).state;
      for (int g : r.gates()) {
        if (!state.fits(g, conn.weight, conn.netId)) {
          for (int x : state.gateOrder.get(g).toArray()) {
            move.add(ctx.conns.get(x).whole());
          }
        }
      }
    }
    move.remove(w);
    Set<Integer> atEnds = viasAtEnds(ctx, conn, way); // (now: lifting a wire changes the map)
    atEnds.remove(w);
    boolean ends = false;
    for (int round = 0; round < 3; round++) {
      for (int x : move) {
        if (hold.contains(x)) {
          return false;
        }
      }
      if (move.size() > MOST_MOVED || failed.contains(new Try(w, move))) {
        return false;
      }
      Set<Integer> openBefore = new HashSet<>(ctx.unrouted);
      Map<Long, Integer> overBefore = over(ctx);
      Context.Snapshot check = checkUndo ? ctx.snapshot() : null;
      List<Object[]> lifted = new ArrayList<>();
      for (int x : move) {
        Connection c = ctx.conns.get(x);
        if (c.routed()) {
          lifted.add(new Object[] {c, ctx.lift(c)});
        }
      }
      List<Context.Refusal> said = new ArrayList<>();
      ctx.record();
      boolean in;
      ctx.refusals = said;
      try {
        in =
            Paths.place(
                ctx, conn, Paths.find(ctx, conn, Paths.how().hardCap(true)), Paths.how().hardCap(true));
      } finally {
        ctx.refusals = null;
      }
      if (in) {
        // What was moved goes back where it now fits, shortest first; the first that does not
        // fit ends the try (it would be left open).
        List<Integer> back = new ArrayList<>(move);
        back.sort(
            (a, b) -> {
              int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
              return c != 0 ? c : Integer.compare(a, b);
            });
        for (int x : back) {
          Connection cx = ctx.conns.get(x);
          if (!Paths.place(
              ctx, cx, Paths.find(ctx, cx, Paths.how().hardCap(true)), Paths.how().hardCap(true))) {
            break;
          }
        }
      }
      boolean noWorse = true; // (no gate over-full that was not, or more)
      for (var e : over(ctx).entrySet()) {
        if (e.getValue() > overBefore.getOrDefault(e.getKey(), 0)) {
          noWorse = false;
        }
      }
      if (conn.routed() && openBefore.containsAll(ctx.unrouted) && noWorse) {
        ctx.trail = null;
        return true;
      }
      failed.add(new Try(w, Set.copyOf(move)));
      ctx.undo();
      for (int i = lifted.size() - 1; i >= 0; i--) {
        ctx.putBack((Connection) lifted.get(i)[0], (Context.Lifted) lifted.get(i)[1]);
      }
      if (check != null) {
        same(ctx, check);
      }
      if (in) {
        return false;
      }
      // It had room and its via did not fit: once more with what stands beside the via out too.
      Set<Integer> more = said.isEmpty() ? new TreeSet<>() : besideVia(ctx, said);
      more.remove(w);
      if (!move.addAll(more)) {
        // Nothing more beside a via: once with the connections out whose vias stand at the ends
        // of the gates that had no room (a gate at a via has its room less what the via keeps).
        if (ends || !move.addAll(atEnds)) {
          return false;
        }
        ends = true;
      }
    }
    return false;
  }

  /**
   * The connections whose vias stand at an end of a gate of {@code way} that has no room for {@code
   * conn}: such a gate may be empty and still too narrow, for what the via keeps clear, and then
   * no wire on it can give way; the via's connection can.
   */
  private static Set<Integer> viasAtEnds(Context ctx, Connection conn, Plan way) {
    Map<Integer, Integer> owner = null; // via pad -> the connection routed through it
    Set<Integer> out = new TreeSet<>();
    for (Route r : way.routes) {
      Layer l = ctx.layers.get(r.layer);
      for (int g : r.gates()) {
        if (l.state.fits(g, conn.weight, conn.netId)) {
          continue;
        }
        for (int k = 0; k < 2; k++) {
          Site s = l.pmap.siteOfVertex.get(l.pmap.edgeV[2 * g + k]);
          if (s == null || s.net < 0) {
            continue;
          }
          if (owner == null) {
            owner = new HashMap<>();
            for (Connection c : ctx.conns.values()) {
              for (int pad : c.sites) {
                owner.put(pad, c.whole());
              }
            }
          }
          Integer x = owner.get(s.pad);
          if (x != null) {
            out.add(x);
          }
        }
      }
    }
    return out;
  }

  /**
   * The connections whose wires and vias a via did not fit beside ({@link Context.Refusal}): the
   * wires on the gate that had no room, and the owners of the vias at the corners of the place.
   */
  private static Set<Integer> besideVia(Context ctx, List<Context.Refusal> said) {
    Map<Integer, Integer> owner = new HashMap<>(); // via pad -> the connection routed through it
    for (Connection c : ctx.conns.values()) {
      for (int pad : c.sites) {
        owner.put(pad, c.whole());
      }
    }
    Set<Integer> out = new TreeSet<>();
    for (Context.Refusal r : said) {
      for (int x : r.wires()) {
        Connection c = ctx.conns.get(x);
        if (c != null) {
          out.add(c.whole());
        }
      }
      List<int[]> corners = new ArrayList<>(); // (layer, vertex)
      if (r.vertex() >= 0) {
        corners.add(new int[] {r.layer(), r.vertex()});
      } else if (r.at() != null) {
        for (Layer l : ctx.layers) {
          int t = Paths.locate(l.pmap, r.at()[0], r.at()[1]);
          for (int j = 0; t >= 0 && j < 3; j++) {
            corners.add(new int[] {l.index, l.pmap.triV[3 * t + j]});
          }
        }
      }
      for (int[] c : corners) {
        Site s = ctx.layers.get(c[0]).pmap.siteOfVertex.get(c[1]);
        if (s != null && s.net >= 0 && owner.containsKey(s.pad)) {
          out.add(owner.get(s.pad));
        }
      }
    }
    return out;
  }

  /**
   * One try of {@link #unvia}: {@code conn} with at most {@code most} new vias. Null if there was
   * nothing to try (no such way, or too much in it); else whether it was kept.
   */
  private static Boolean unviaOnce(
      Context ctx,
      Connection conn,
      int most,
      Set<Integer> hold,
      Set<Try> failed,
      double worth,
      double trade) {
    int w = conn.wireId;
    Context.Lifted saved = ctx.lift(conn);
    Plan way =
        Paths.find(
            ctx,
            conn,
            Paths.how().mode("relaxed").congestion(false).maxVias(most).viaCost(worth));
    ctx.putBack(conn, saved);
    if (way == null) {
      return null;
    }
    Set<Integer> move = new TreeSet<>();
    for (int x : way.blocking()) {
      move.add(ctx.conns.get(x).whole());
    }
    for (Route r : way.routes) { // and what fills the gates of that way that have no room for it
      TopoState state = ctx.layers.get(r.layer).state;
      for (int g : r.gates()) {
        if (!state.fits(g, conn.weight, conn.netId)) {
          for (int x : state.gateOrder.get(g).toArray()) {
            move.add(ctx.conns.get(x).whole());
          }
        }
      }
    }
    move.remove(w);
    for (int x : move) {
      if (hold.contains(x)) {
        return null;
      }
    }
    if (move.size() > MOST_MOVED || failed.contains(new Try(w, move))) {
      return null;
    }
    Set<Integer> nets = new TreeSet<>();
    nets.add(conn.netId);
    for (int x : move) {
      nets.add(ctx.conns.get(x).netId);
    }
    for (int x : ctx.unrouted) {
      nets.add(ctx.conns.get(x).netId);
    }
    double copperBefore = total(ctx, nets, 0.0);
    int viasBefore = activeVias(ctx);
    Set<Integer> openBefore = new HashSet<>(ctx.unrouted);
    Map<Long, Integer> overBefore = over(ctx);
    Context.Snapshot check = checkUndo ? ctx.snapshot() : null;
    List<Connection> lifting = new ArrayList<>();
    lifting.add(conn);
    for (int x : move) {
      lifting.add(ctx.conns.get(x));
    }
    List<Object[]> lifted = new ArrayList<>();
    for (Connection c : lifting) {
      if (c.routed()) {
        lifted.add(new Object[] {c, ctx.lift(c)});
      }
    }
    ctx.record();
    Plan plan =
        Paths.find(
            ctx, conn, Paths.how().hardCap(true).congestion(false).maxVias(most).viaCost(worth));
    if (plan != null && ctx.commit(conn, plan)) {
      List<Integer> back = new ArrayList<>(move);
      back.sort(
          (a, b) -> {
            int c = Double.compare(ctx.conns.get(a).airLen, ctx.conns.get(b).airLen);
            return c != 0 ? c : Integer.compare(a, b);
          });
      for (int x : back) {
        Connection cx = ctx.conns.get(x);
        if (!Paths.place(
            ctx, cx, Paths.find(ctx, cx, Paths.how().hardCap(true)), Paths.how().hardCap(true))) {
          break;
        }
      }
    }
    boolean noWorse = true;
    for (var e : over(ctx).entrySet()) {
      if (e.getValue() > overBefore.getOrDefault(e.getKey(), 0)) {
        noWorse = false;
      }
    }
    int gone = viasBefore - activeVias(ctx);
    if (conn.routed()
        && openBefore.containsAll(ctx.unrouted)
        && noWorse
        && gone > 0
        && total(ctx, nets, 0.0) < copperBefore + trade * gone) {
      ctx.trail = null;
      return true;
    }
    failed.add(new Try(w, Set.copyOf(move)));
    ctx.undo();
    for (int i = lifted.size() - 1; i >= 0; i--) {
      ctx.putBack((Connection) lifted.get(i)[0], (Context.Lifted) lifted.get(i)[1]);
    }
    if (check != null) {
      same(ctx, check);
    }
    return false;
  }

  /**
   * The copper of these nets (a trace's copper depends only on its own net's wires beside it), and
   * every via at its worth.
   */
  private static double total(Context ctx, Collection<Integer> nets, double worth) {
    double copper = 0.0;
    for (Layer layer : ctx.layers) {
      for (int net : nets) {
        for (int w : layer.state.byNet.getOrDefault(net, Set.of())) {
          copper += Context.wireCopper(layer, w);
        }
      }
    }
    int active = 0;
    for (Site s : ctx.layers.get(0).pmap.sites.values()) {
      if (s.active()) {
        active++;
      }
    }
    return copper + worth * active;
  }

  /** Over-full gates, and by how much (repair after the check can leave some for rip-up). */
  private static Map<Long, Integer> over(Context ctx) {
    Map<Long, Integer> out = new HashMap<>();
    for (Layer layer : ctx.layers) {
      for (int e : layer.state.overflowedGates()) {
        out.put(((long) layer.index << 32) | e, layer.state.overflow(e));
      }
    }
    return out;
  }

  /**
   * Throws if the routing is not exactly as in {@code snap} ({@link #checkUndo}). The state's
   * tables may have grown since, for via sites made and taken out again (they never shrink): the
   * rows beyond have to be empty.
   */
  static void same(Context ctx, Context.Snapshot snap) {
    Context.Snapshot now = ctx.snapshot();
    for (int li = 0; li < now.states().size(); li++) {
      TopoState.Snapshot a = now.states().get(li);
      TopoState.Snapshot b = snap.states().get(li);
      int n = Math.min(a.order().size(), b.order().size());
      for (int e = 0; e < Math.max(a.order().size(), b.order().size()); e++) {
        int[] x = e < a.order().size() ? a.order().get(e) : new int[0];
        int[] y = e < b.order().size() ? b.order().get(e) : new int[0];
        if (e < n ? !java.util.Arrays.equals(x, y) : x.length + y.length > 0) {
          throw new AssertionError("state differs after undo: layer " + li + " gate " + e);
        }
      }
      int nc = Math.min(a.corner().length, b.corner().length);
      for (int i = 0; i < Math.max(a.corner().length, b.corner().length); i++) {
        int x = i < a.corner().length ? a.corner()[i] : 0;
        int y = i < b.corner().length ? b.corner()[i] : 0;
        if (i < nc ? x != y : x != 0 || y != 0) {
          throw new AssertionError("corner counts differ after undo: layer " + li + " at " + i);
        }
      }
      int nl = Math.min(a.load().length, b.load().length);
      for (int i = 0; i < Math.max(a.load().length, b.load().length); i++) {
        double x = i < a.load().length ? a.load()[i] : 0.0;
        double y = i < b.load().length ? b.load()[i] : 0.0;
        if (i < nl
            ? Math.abs(x - y) > 1e-9
            : x != 0.0 || y != 0.0) { // (sums of weights, added and taken off)
          throw new AssertionError("load differs after undo: layer " + li + " gate " + i);
        }
      }
      // A wire's steps keep the place it had on each gate when it went in, which a wire put back
      // (putBack) has afresh; where it is, is in the gates' orders above.
      if (!stepsWithoutSlots(a.paths()).equals(stepsWithoutSlots(b.paths()))
          || !a.weight().equals(b.weight())
          || !a.nets().equals(b.nets())) {
        throw new AssertionError("wires differ after undo: layer " + li);
      }
    }
    boolean viasSame = now.vias().equals(snap.vias());
    boolean piecesSame = now.pieces().keySet().equals(snap.pieces().keySet());
    for (var e : now.pieces().entrySet()) {
      Context.InPieces p = snap.pieces().get(e.getKey());
      if (p == null
          || !java.util.Arrays.equals(p.pieces(), e.getValue().pieces())
          || !java.util.Arrays.equals(p.sites(), e.getValue().sites())) {
        piecesSame = false;
      }
    }
    if (!viasSame
        || !piecesSame
        || now.nextWire() != snap.nextWire()
        || now.nextPad() != snap.nextPad()) {
      throw new AssertionError("vias or pieces differ after undo");
    }
  }

  private static Map<Integer, List<List<Integer>>> stepsWithoutSlots(
      Map<Integer, List<Step>> paths) {
    Map<Integer, List<List<Integer>>> out = new HashMap<>();
    for (var e : paths.entrySet()) {
      List<List<Integer>> steps = new ArrayList<>();
      for (Step s : e.getValue()) {
        steps.add(List.of(s.edge(), s.tri(), s.corner()));
      }
      out.put(e.getKey(), steps);
    }
    return out;
  }

  public static int refine(Context ctx) {
    return refine(ctx, 2, Set.of());
  }

  /**
   * Phase 4 (topology refinement): take each connection out and put it back by the cheapest legal
   * route, longest detours first. A connection only moves when that leaves less copper ({@link
   * Context#copper}: what it shares with its net is not its own), so the total never grows. Returns
   * the number moved. Connections through vias are left to {@link #replan}.
   */
  public static int refine(Context ctx, int passes, Set<Integer> hold) {
    int moved = 0;
    for (int pass = 0; pass < passes; pass++) {
      Map<Integer, Double> was = ctx.copper();
      List<Integer> plain = new ArrayList<>();
      for (int w : was.keySet()) {
        if (ctx.conns.get(w).sites.length == 0 && !hold.contains(w)) {
          plain.add(w);
        }
      }
      plain.sort(
          (a, b) ->
              Double.compare(
                  ctx.conns.get(a).airLen - was.get(a), ctx.conns.get(b).airLen - was.get(b)));
      int changed = 0;
      for (int w : plain) {
        if (replan(ctx, ctx.conns.get(w), was.get(w), 0, 1e-6)) {
          changed++;
        }
      }
      moved += changed;
      if (changed == 0) {
        break;
      }
    }
    ctx.rebuildBarrier();
    return moved;
  }

  public static int replan(Context ctx) {
    return replan(ctx, 3, Set.of());
  }

  /**
   * Experiment ({@code -Dwe.replan.more=N}, 0: off): a connection planned again may have N more
   * vias than it has, and one without a via that is more than {@link #DETOUR} times its straight
   * line is planned again too. A plan is kept only if it has less copper, each via counted at
   * {@link #viaWorth}, so a via comes only where it saves more trace than it is worth. (Glasgow,
   * 2026-12-03: where the designers drop to an inner layer and go straight, with two vias, a
   * connection of ours stays on its layer and goes round a field of parts, 48 mm for 23: the
   * negotiation prices a via high, and this pass, which puts that right, gave a connection no
   * more vias than it had.)
   */
  static final int REPLAN_MORE = Integer.getInteger("we.replan.more", 0);

  /**
   * With {@link #REPLAN_MORE}: what a via more than the connection had must save, in pitches of
   * trace ({@code -Dwe.replan.worth}). At a via's plain worth (0) a board with no need of vias
   * gets dozens, each for a millimetre or two (ALU: 2 vias -> 55 for 8 % less copper).
   */
  static final double REPLAN_WORTH = Double.parseDouble(System.getProperty("we.replan.worth", "30"));

  /**
   * Plans each connection through vias again as a whole, vias and all, longest detours first: where
   * it changes layer was decided under the prices of the moment it was routed, often long before
   * the board looked as it does now. One that moves leaves room for another, so this is done again
   * while any does. Returns the number of times a connection came out better.
   */
  public static int replan(Context ctx, int passes, Set<Integer> hold) {
    int moved = 0;
    double pitch = ctx.layers.get(0).pmap.pitch;
    for (int pass = 0; pass < passes; pass++) {
      Map<Integer, Double> was = ctx.copper();
      List<Integer> through = new ArrayList<>();
      for (int w : was.keySet()) {
        Connection c = ctx.conns.get(w);
        // (REPLAN_MORE: also one without a via that is a long way round)
        boolean round = REPLAN_MORE > 0 && c.sites.length == 0 && was.get(w) > DETOUR * c.airLen + 2.0 * pitch;
        if ((c.sites.length > 0 || round) && !hold.contains(w)) {
          through.add(w);
        }
      }
      through.sort(
          (a, b) ->
              Double.compare(
                  ctx.conns.get(a).airLen - was.get(a), ctx.conns.get(b).airLen - was.get(b)));
      int changed = 0;
      for (int w : through) {
        // better by a pitch at least: less is not worth moving a via for
        Connection c = ctx.conns.get(w);
        if (replan(ctx, c, was.get(w), c.sites.length + REPLAN_MORE, pitch)) {
          changed++;
        }
      }
      moved += changed;
      if (changed == 0) {
        break;
      }
    }
    return moved;
  }

  /**
   * What a via is worth in length of trace when a routing is tidied: the track it takes away, which
   * is the width it keeps clear, on every layer. A route is better without a via if that makes it
   * no more than this much longer. (Not the price of a via while the board is negotiated (9): that
   * one decides who gets a layer, and would trade a via for a detour of many times its size.)
   */
  public static double viaWorth(Context ctx) {
    Rules rules = ctx.board.rules;
    return ctx.layers.size() * (rules.viaDiameter + 2.0 * rules.clearance + rules.baseWidth());
  }

  /**
   * A plan's copper as {@link Context#copper} will measure it once it is in: what the search
   * charged for it, less its vias, and the way to each via (the way on from it the search has
   * counted).
   */
  static double planned(Context ctx, Plan plan, double worth) {
    double total = plan.cost - worth * plan.vias().size();
    for (int i = 0; i < Math.min(plan.joints.size(), plan.routes.size()); i++) {
      Plan.Joint joint = plan.joints.get(i);
      Route before = plan.routes.get(i);
      if (joint.isVia()) {
        double[] mid = ctx.layers.get(before.layer).pmap.edgeMid;
        int e = before.steps.get(before.steps.size() - 1).edge();
        total += Geo.hypot(mid[2 * e] - joint.x(), mid[2 * e + 1] - joint.y());
      }
    }
    return total;
  }

  /**
   * How many vias these pieces of a connection have to themselves: no trace of another connection
   * ends on them.
   */
  static int ownVias(Context ctx, List<Connection> pieces) {
    Map<Integer, Site> site = ctx.layers.get(0).pmap.sites;
    Set<Integer> mine = new HashSet<>();
    for (Connection p : pieces) {
      mine.add(p.wireId);
    }
    Set<Integer> ends = new HashSet<>();
    for (int i = 0; i < pieces.size() - 1; i++) {
      ends.add(pieces.get(i).dst);
    }
    int n = 0;
    for (int pad : ends) {
      if (!site.containsKey(pad)) {
        continue;
      }
      boolean own = true;
      for (Layer layer : ctx.layers) {
        for (int e : layer.pmap.sites.get(pad).hole) {
          for (int w : layer.state.gateOrder.get(e).toArray()) {
            if (!mine.contains(w)) {
              own = false;
            }
          }
        }
      }
      if (own) {
        n++;
      }
    }
    return n;
  }

  /**
   * Plans one connection again, with at most {@code most} new vias (as many as it goes through now,
   * its own or its net's: it is given no more), and keeps the new plan if, once it is in, the
   * connection is better off by {@code margin}: less copper, counting each via it has to itself at
   * {@link #viaWorth}. So a via goes where a trace would do, a via of its own comes where the way
   * round by one of its net's is longer than a via is worth, and a trace of its own goes where its
   * net's copper would do. The connection is lifted for this; if no plan is better, or none fits,
   * it is put back exactly.
   */
  static boolean replan(Context ctx, Connection conn, double was0, int most, double margin) {
    double worth = viaWorth(ctx);
    List<Connection> current = new ArrayList<>();
    for (int w : conn.pieces) {
      current.add(ctx.conns.get(w));
    }
    double was = was0 + worth * ownVias(ctx, current) - margin;
    // As good as any route could be: the straight line, with the via its pads force. (Only for a
    // net of two pads: one of more may do better still, since beside its own copper a trace is
    // free.)
    if (ctx.pairs.contains(conn.netId)
        && conn.airLen + (conn.layers.length > 0 ? 0.0 : worth) >= was) {
      return false;
    }
    final double bar = was;
    // (REPLAN_MORE: a via more than it had must save REPLAN_WORTH pitches of trace, not only its worth)
    final int had = ownVias(ctx, current);
    final double dear = REPLAN_MORE > 0 ? REPLAN_WORTH * ctx.layers.get(0).pmap.pitch : 0.0;
    // Asked by commit with the plan in: is it what it promised, and is no gate over-full?
    java.util.function.Predicate<List<Connection>> better =
        pieces -> {
          double copper = 0.0;
          for (Connection piece : pieces) {
            copper += Context.wireCopper(ctx.layers.get(piece.layer), piece.wireId);
          }
          int own = ownVias(ctx, pieces);
          if (!(copper + worth * own + dear * Math.max(0, own - had) < bar)) {
            return false;
          }
          for (Layer layer : ctx.layers) {
            if (!layer.state.overflowedGates().isEmpty()) {
              return false;
            }
          }
          return true;
        };
    Context.Lifted saved = ctx.lift(conn);
    // With the fewest vias first: the search's cheapest plan is not always the one that does best
    // once it is in, and a plan without a via is the one wanted.
    for (int vias = 0; vias <= most; vias++) {
      List<double[]> struck = new ArrayList<>();
      boolean through = true;
      for (int i = 0;
          i < 3;
          i++) { // what does not fit as planned is struck out, and the plan made again
                 // (Paths.place)
        Plan plan =
            Paths.find(
                ctx,
                conn,
                Paths.how()
                    .bound(was)
                    .struck(new ArrayList<>(struck))
                    .hardCap(true)
                    .congestion(false)
                    .maxVias(vias)
                    .viaCost(worth)
                    .through(through));
        if (plan == null
            || !(planned(ctx, plan, worth) + worth * plan.vias().size() + dear * Math.max(0, plan.vias().size() - had) < was)) {
          break; // (a search's cost is never more than the copper it stands for, so the bound loses
                 // nothing)
        }
        if (ctx.commit(conn, plan, plan.joints.isEmpty() ? null : better)) {
          return true;
        }
        struck.addAll(plan.vias());
        through = through && !plan.vias().isEmpty();
      }
    }
    ctx.putBack(conn, saved);
    return false;
  }
}
