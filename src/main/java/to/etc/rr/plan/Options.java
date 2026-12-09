package to.etc.rr.plan;

/**
 * Feature switches: what the router does and what it leaves out. The first five are what {@code
 * bench.Run --experiments} turns off, one or several at a time, to measure what each is worth (its
 * E1 to E5).
 */
public final class Options {
  /** Phase 1 (E2). */
  public boolean globalSelection = true;

  /** Phase 2 ordering; false = shortest first (E1). */
  public boolean regretOrder = true;

  /** Airwire-crossing and closure costs (E3). */
  public boolean lookahead = true;

  /** Demand map (E4). */
  public boolean demand = true;

  /** Phase 3 (E5). */
  public boolean ripup = true;

  /** Phase 4: reroute each wire once, keep it if shorter. */
  public boolean refine = true;

  /** Routes may change layer through vias. */
  public boolean vias = true;

  /** Move each via to where its traces run straighter. */
  public boolean slide = true;

  /** Round sharp corners where the design rules leave room. */
  public boolean smooth = true;

  /** Undo long detours by moving the wires in their way ({@link Ripup#untangle}). */
  public boolean untangle = true;

  /**
   * Let the wires and vias in the way of an open connection give way to it ({@link Ripup#rescue}).
   */
  public boolean rescue = true;

  /**
   * Traces narrower than their class where the board calls for it: necked down inside a
   * fine-pitch part for the nets that end there ({@code Router.neck}), no wider than a pad near
   * the pad they end on ({@link #ends}). Off: every trace at its class's width (custom rules still
   * set theirs).
   */
  public boolean narrow = true;

  /**
   * A net whose pads its width cannot reach is routed narrower all along ({@code Router.reach}).
   * Off: a trace keeps its class's width but for where it ends ({@link #narrow}) and where a rule
   * says otherwise; a pad that cannot be reached so is left, and said to be.
   */
  public boolean narrowNets = false;

  /**
   * A trace wider than a pad of its net is no wider than that pad near it ({@code Router.ends});
   * with {@link #narrow}.
   */
  public boolean ends = true;

  /**
   * No traces on the layers the design declares as power planes ({@code Board.powerLayers}); false
   * routes on them as on a signal layer.
   */
  public boolean planes = true;

  /** A via beside each pad its net's plane does not reach ({@link Fanout}). */
  public boolean fanout = true;

  /**
   * Those vias are placed before the routing, where the board is still empty ({@link
   * Fanout#before}), and after it only for the pads that had no place then; false: all after it.
   */
  public boolean fanoutFirst = true;

  /**
   * A pad of a plane net with no place for such a via on the empty board (no copper of its plane
   * within reach, mostly) is joined by a trace to a via of its net that stands in the plane ({@code
   * Router.branches}); with {@link #fanoutFirst}.
   */
  public boolean branches = true;

  /** Vias in the gaps of area arrays (BGAs) before routing ({@link Dogbone}). */
  public boolean dogbone = true;

  /**
   * A ball of an area array whose connection stays open gets a trace to a via outside the array
   * ({@link Escape}).
   */
  public boolean escape = true;

  /**
   * With {@link #breakout}: the balls that leave through a dog-bone's via get a way out from the
   * via on the far layer as well ({@code Breakout.back}). Off: on the one board it was measured on
   * (one run with, one without, the same code otherwise) it routes worse with them: the stubs take
   * room on the far side, and the eight variants leave 375 open in sum where they leave 328 without.
   */
  public boolean breakoutBack = false;

  /**
   * The pours on layers that carry traces sorted into islands and floods ({@code plan.Pours}): an
   * island is its net's copper that other nets keep out of, a flood joins nothing for certain. Off
   * ({@code --pours-as-planes}): every zone is a plane that joins what it reaches, as before.
   */
  public boolean sortPours = true;

  /**
   * T24, step two (on since 2026-12-05; {@code -Dwe.planes.join=false} to go back): a group of a
   * plane net's pads that the routing has cut off from the rest of the net is a connection to route
   * ({@code Router.joinPlanes}).
   */
  public boolean planeJoin = !"false".equals(System.getProperty("we.planes.join"));

  /** T8: differential pairs routed as pairs ({@link PairNets}; {@code -Dwe.pairs=true}). */
  public boolean pairs = PairNets.ON;

  /**
   * A gate narrowed after a rule was broken beside it ({@code Router.penalise}) has its room back
   * before the last fill, which keeps only what is drawn clean.
   */
  public boolean giveBack = true;

  /**
   * A ball of an area array that is shut in on its own layer and gets no dog-bone has its way out
   * between the balls outside it laid before routing ({@link Breakout}).
   */
  public boolean breakout = true;

  /** From which ring of an array a ball of a routed net gets a dog-bone. */
  public int dogboneDepth = Dogbone.DEPTH;

  /** Teardrops where traces meet pads and vias. */
  public boolean teardrops = true;

  /** More vias where a trace wider than its via changes layer ({@code plan.Stitch}). */
  public boolean stitch = true;

  /** mm beyond the pad. */
  public double teardropMaxLength = 1.0;

  /** mm across. */
  public double teardropMaxWidth = 2.0;

  /** Clearances a teardrop keeps from foreign copper, else it is left out. */
  public double teardropBreathing = 1.5;

  /**
   * Fast, not thorough: the router leaves out what costs most time for what it gains and may leave
   * more connections open. Without it, it does all it can. What "fast" leaves out, in one place
   * each: variants raced beyond {@link #FAST_VARIANTS} where {@link #portfolio} is automatic, the
   * repair's try of a wire elsewhere before it rips ({@link #tries}), and the rounds of negotiation
   * in a repair ({@link #repairRounds}).
   */
  public boolean fast = false;

  /** The variants an automatic {@link #portfolio} races when {@link #fast}. */
  public static final int FAST_VARIANTS = 2;

  /**
   * Whether the repair tries each wire of an over-full gate elsewhere before legalising rips
   * ({@code Ripup.tryLegalise}): 5 to 25 % more time on a dense board, fewer open. Not when
   * {@link #fast}.
   */
  public boolean tries() {
    return !fast;
  }

  /**
   * The rounds of negotiation in each repair of the drawing's violations, as the replay setting
   * {@code negRounds} has them: 5, or none when {@link #fast}. On a board that leaves connections
   * open they are never kept (the mainboard: none of 166 and more; ulx3s: 29 % of a variant's time;
   * PocketBeagle: 121 open without them against 123, a fifth less time after the first drawing); on
   * a board that routes nearly in full they pay.
   */
  public String repairRounds() {
    return fast ? "0" : "5";
  }

  /**
   * Routing variants raced per pass; 0 = 8 ({@link #FAST_VARIANTS} when fast) whatever the machine,
   * 1 = off. The workers decide how many run at once, not how many are raced.
   */
  public int portfolio = 0;

  /**
   * Race every variant to its end and keep the best, instead of taking the first that connects
   * everything (more time, for a better routing; and to see what every variant does).
   */
  public boolean raceAll = false;

  /**
   * Variants raced at once (a heat). Each holds a routing of the whole board, so a larger heat
   * takes that much more memory; each works on one thread. A board that the first heat connects
   * completely ends there, so with a larger heat more variants compete for such a board.
   */
  public int heat = 4;

  public Options() {}

  /** A copy. */
  public Options copy() {
    Options o = new Options();
    o.globalSelection = globalSelection;
    o.regretOrder = regretOrder;
    o.lookahead = lookahead;
    o.demand = demand;
    o.ripup = ripup;
    o.refine = refine;
    o.vias = vias;
    o.slide = slide;
    o.smooth = smooth;
    o.untangle = untangle;
    o.rescue = rescue;
    o.narrow = narrow;
    o.narrowNets = narrowNets;
    o.ends = ends;
    o.planes = planes;
    o.fanout = fanout;
    o.fanoutFirst = fanoutFirst;
    o.branches = branches;
    o.dogbone = dogbone;
    o.escape = escape;
    o.breakoutBack = breakoutBack;
    o.sortPours = sortPours;
    o.planeJoin = planeJoin;
    o.pairs = pairs;
    o.giveBack = giveBack;
    o.breakout = breakout;
    o.dogboneDepth = dogboneDepth;
    o.teardrops = teardrops;
    o.stitch = stitch;
    o.teardropMaxLength = teardropMaxLength;
    o.teardropMaxWidth = teardropMaxWidth;
    o.teardropBreathing = teardropBreathing;
    o.fast = fast;
    o.portfolio = portfolio;
    o.raceAll = raceAll;
    o.heat = heat;
    return o;
  }
}
