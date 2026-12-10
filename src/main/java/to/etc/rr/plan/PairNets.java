package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.RoutingResult;
import to.etc.rr.board.Board;
import to.etc.rr.board.Obstacle;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/**
 * Differential pairs routed as pairs (T8; {@code -Dwe.pairs=true}, off by default).
 *
 * <p>The two nets of a pair are routed as one net of their own ({@link #join}): one trace as wide
 * as the two traces and the gap between them, from a pad that is the two pads of the pair at one
 * end taken together (their convex hull) to the one at the other end; where it changes layer, one
 * via as large as two vias side by side. The router routes, negotiates, repairs and draws it as any
 * wide net. After the routing ({@link #split}) the wide trace becomes the pair: its two sides, each
 * the pair's half-pitch from its middle, with at each end a short stub to the net's own pad and at
 * each via a stub to the net's own via of the two that stand side by side in the large one. All of
 * it lies inside the copper of the wide trace and via, so it keeps what they kept from everything
 * else.
 *
 * <p>A pair is routed so only if each net has two pads, a pad of the one beside a pad of the other at
 * both ends with nothing else between them, on a layer both have. A pair that is not (and with
 * {@code -Dwe.pairs.loose=true} routed as two loose nets instead) is left out of the routing and
 * reported with why (the user, 2026-12-03: "not routed but reported"). So is a pair whose two nets
 * would cross at an end (the route arrives with the positive net on the side of the negative pad):
 * P and N are not swapped.
 */
public final class PairNets {
  private PairNets() {}

  /** Whether pairs are routed as pairs ({@code -Dwe.pairs=true}). */
  public static final boolean ON = Boolean.getBoolean("we.pairs");

  /** A pair that cannot be routed as a pair is routed as two loose nets ({@code -Dwe.pairs.loose=true}), not left out. */
  public static final boolean LOOSE = Boolean.getBoolean("we.pairs.loose");

  /**
   * A pair that cannot be routed as a pair, all of whose pads lie within this many mm of each other
   * (each net's farthest two), is routed as two loose nets, with a warning, instead of being left
   * out ({@code -Dwe.pairs.short}, mm; 0: never). Over a few millimetres the coupling matters
   * little, and such a pair (ulx3s: a connector on the front and its resistors on the back 2.8 mm
   * away; balls and their coupling capacitors 2 mm away) has no room to be laid as one (the user,
   * 2026-12-05: "Yes, let's route them. But we should give a warning about them.").
   */
  public static final double SHORT = Double.parseDouble(System.getProperty("we.pairs.short", "5.0"));

  /**
   * Where a pair would cross at an end, P and N may change places there if the end is a
   * connector's ({@code -Dwe.pairs.swap=true}, off; the user, 2026-12-03: "By default no, but add an
   * option that allows it"). The routing cannot change the netlist: the pair is laid swapped, its
   * positive net's trace on the connector's negative pin, and the report says where to swap them.
   */
  public static boolean SWAP = Boolean.getBoolean("we.pairs.swap"); // (not final: a test sets it)

  /** A connector's reference: J, P, X, CN or CON and a number. */
  static final java.util.regex.Pattern CONNECTOR = java.util.regex.Pattern.compile("(J|P|X|CN|CON)[0-9]+");

  /** The part a pad belongs to, from its name (part-pin). */
  static String part(Pad pad) {
    int dash = pad.name.lastIndexOf('-');
    return dash > 0 ? pad.name.substring(0, dash) : pad.name;
  }

  /** Whether P and N may change places at an end of these two pads: two pins of one connector, near each other. */
  static boolean swappable(Pad p, Pad n) {
    return SWAP && p.shape.distance(n.shape) <= NEAR && part(p).equals(part(n)) && CONNECTOR.matcher(part(p)).matches();
  }

  /** How far apart the points r mm out of the two ends' middles are, each end facing its normal turned by its sign. */
  private static double gap(double[] ma, double[] va, double[] mb, double[] vb, double r) {
    return Math.min(
        Math.hypot(ma[0] + va[0] * r - mb[0] + vb[0] * r, ma[1] + va[1] * r - mb[1] + vb[1] * r),
        Math.hypot(ma[0] - va[0] * r - mb[0] - vb[0] * r, ma[1] - va[1] * r - mb[1] - vb[1] * r));
  }

  /** mm: the most copper between the two pads of an end for the two to be one end of the pair. */
  public static final double NEAR = 1.5;

  /** Segments a quarter circle where a side of the pair goes round a bend. */
  static final int QUAD_SEGS = 4;

  /**
   * One end of a pair routed as one: its two pads, the pad that stands for them in the routing, and
   * where its middle is (where the wide trace ends).
   */
  public record End(
      Pad p,
      Pad n,
      int padId,
      double[] mid,
      double[] facing,
      double[] anchor,
      double past,
      double settled,
      Geometry area,
      List<double[]> pLead,
      List<double[]> nLead,
      boolean fanned,
      double leadWidth,
      boolean port) {
    End withPad(int id) {
      return new End(p, n, id, mid, facing, anchor, past, settled, area, pLead, nLead, fanned, leadWidth, port);
    }

    /** Where P's lead from its pad ends (where it is at its place in the pair, or about to turn to it). */
    double[] pAt() {
      return pLead.get(pLead.size() - 1);
    }

    double[] nAt() {
      return nLead.get(nLead.size() - 1);
    }

    /** How far {@code q} lies from the middle of the end along the side it faces. */
    double along(double[] q) {
      return (q[0] - mid[0]) * facing[0] + (q[1] - mid[1]) * facing[1];
    }
  }

  /**
   * A pair routed as one net: that net, its two ends, the half-pitch of the two sides (centre to
   * the middle), the width of each side, and the half-distance of its two vias where it changes
   * layer, with their diameter and drill. {@code viaClear}: what a side keeps from the other side's
   * via, the pair's clearance or, where the via's ring is narrow, what the hole clearance asks of it.
   */
  public record Fat(
      Pair pair,
      int net,
      End a,
      End b,
      double half,
      double width,
      double viaHalf,
      double viaD,
      double viaDrill,
      double clearance,
      Set<Integer> leadNets,
      int real,
      List<Neck> necks,
      double viaClear) {
    Fat(Pair pair, int net, End a, End b, double half, double width, double viaHalf, double viaD, double viaDrill, double clearance, Set<Integer> leadNets, int real) {
      this(pair, net, a, b, half, width, viaHalf, viaD, viaDrill, clearance, leadNets, real, List.of(), clearance);
    }

    Fat(Pair pair, int net, End a, End b, double half, double width, double viaHalf, double viaD, double viaDrill, double clearance, Set<Integer> leadNets, int real, List<Neck> necks) {
      this(pair, net, a, b, half, width, viaHalf, viaD, viaDrill, clearance, leadNets, real, necks, clearance);
    }
  }

  /**
   * The pair's neck-down ({@code -Dwe.pairs.neck=true}, off): inside a rule area whose rules let
   * the pair's traces be narrower or closer together than elsewhere (the mainboard's {@code NECK_*}:
   * 0.1 mm traces 0.1 mm apart, where they are 0.205 and 0.203 elsewhere), the pair is narrower
   * there. The wide net is routed at the narrow width in the area less a band ({@link Neck#core});
   * in the band the two sides go from the one pitch to the other at 45 degrees, inside the area, so
   * the area's rules hold for them. Without it a pair keeps its full width in such an area.
   */
  public static final boolean NECK = Boolean.getBoolean("we.pairs.neck");

  /**
   * Where a pair narrows ({@link #NECK}).
   *
   * @param area the rule area, where the sides are drawn {@code width} wide and {@code gap} apart
   *     (the margin in it)
   * @param core the area less a band as deep as the sides move in and a trace's width: where the
   *     wide trace is routed narrow, with the sides {@code half} from its middle
   * @param layers the area's layers (null: all)
   */
  public record Neck(String name, Geometry area, Geometry core, Set<Integer> layers, double half, double width, double gap) {
    boolean on(int layer) {
      return layer < 0 || layers == null || layers.contains(layer);
    }
  }

  /**
   * A pair's necks ({@link #NECK}): in each rule area where a rule sets the pair another gap ({@link
   * Pair#areaGap}), the width and the clearance the rules give its two nets' traces there; where the
   * pair is narrower so, the area's core as an area of the local rules of its own, in which the wide
   * net {@code net} narrows ({@code Locals.fixedNecks}). The caller prepares the local rules again.
   */
  static List<Neck> necks(Rules rules, Pair pair, int net, double half, double width) {
    to.etc.rr.board.Locals l = rules.locals;
    if (l == null || pair.areaGap().isEmpty()) {
      return List.of();
    }
    List<Neck> out = new ArrayList<>();
    Map<Integer, Double> narrow = new LinkedHashMap<>();
    int count = l.areas.size(); // (not the cores added here)
    for (var e : pair.areaGap().entrySet()) {
      for (int bit = 0; bit < count; bit++) {
        to.etc.rr.board.Locals.Area a = l.areas.get(bit);
        if (!a.name.equals(e.getKey())) {
          continue;
        }
        int layer = a.layers == null || a.layers.isEmpty() ? 0 : a.layers.iterator().next();
        long m = 1L << bit;
        double w = Math.min(width, Math.max(rules.drawnIn(pair.p(), layer, m), rules.drawnIn(pair.n(), layer, m)));
        double g = Math.max(rules.pair(Rules.track(pair.p(), layer, m), Rules.track(pair.n(), layer, m)), e.getValue() + rules.margin);
        double h = (w + g) / 2.0;
        if (2.0 * h + w >= 2.0 * half + width - 1e-6 || h > half + 1e-9 || l.areas.size() >= 62) {
          // (not narrower; or a wider gap with narrower traces, each side further out than the
          // pair's, which the band from the area's edge to its core does not lead to; or the areas
          // nearly all taken: Router.neck still adds its own after the join)
          continue;
        }
        Geometry core = Geo.buffer(a.shape, -((half - h) + width));
        if (core.isEmpty()) {
          continue;
        }
        int at = l.area("pair neck-down in " + a.name, core, a.layers);
        narrow.put(at, 2.0 * h + w);
        out.add(new Neck(a.name, a.shape, core, a.layers, h, w, g));
      }
    }
    if (!narrow.isEmpty()) {
      l.fixedNecks.put(net, narrow);
    }
    return out;
  }

  /**
   * A pair that is not routed as one: why, the connections its nets have, and whether its nets are
   * routed as two loose nets instead of being left out ({@code loose}: {@code pairs.loose}, or a
   * pair too short to need coupling, {@link #SHORT}).
   */
  public record Left(Pair pair, String why, int connections, boolean loose) {
    public Left(Pair pair, String why, int connections) {
      this(pair, why, connections, false);
    }
  }

  /** The board with the pairs joined, the pairs so routed, and those left out (or loose). */
  public record Joined(Board board, List<Fat> fats, List<Left> left, boolean loose, Map<Integer, Integer> realNet, Board given) {
    public Joined(Board board, List<Fat> fats, List<Left> left, boolean loose) {
      this(board, fats, left, loose, Map.of(), board);
    }

    /** A line for the log: what was joined and what was not. */
    public String said() {
      List<String> parts = new ArrayList<>();
      parts.add(fats.size() + (fats.size() == 1 ? " differential pair" : " differential pairs") + " routed as pairs");
      if (!left.isEmpty()) {
        for (boolean asLoose : new boolean[] {false, true}) {
          List<String> why = new ArrayList<>();
          for (Left l : left) {
            if (l.loose() == asLoose) {
              why.add(l.pair().name() + " (" + l.why() + ")");
            }
          }
          if (!why.isEmpty()) {
            parts.add(why.size() + " " + (asLoose ? "routed as two loose nets" : "left out and reported") + ": " + String.join(", ", why));
          }
        }
      }
      return String.join("; ", parts);
    }
  }

  /**
   * The board with every pair that can be routed as one joined into a net of its own; null if the
   * board has no pair.
   */
  public static Joined join(Board board) {
    return join(board, LOOSE, Set.of());
  }

  /** The same; {@code loose}: a pair that cannot be routed as one is routed as two nets, not left out. */
  public static Joined join(Board board, boolean loose) {
    return join(board, loose, Set.of());
  }

  /**
   * A board is routed again with the pairs that stayed open as two loose nets each ({@code
   * -Dwe.pairs.again=true}; off). A pair joined into one wide net needs a way of its whole width
   * from end to end, and where the board has none (a dense corner of a ball array, a connector's
   * pins) the wide net stays open, though its two nets by themselves would have been routed, and
   * what it did lay stands in the way of others (Glasgow's corner at U8, 2026-12-07: 3 open
   * without pairs, 34 with). The second routing leaves those pairs loose from the start and keeps
   * the others; of the routings the one with the fewest connections open is the result.
   */
  public static final boolean AGAIN = Boolean.getBoolean("we.pairs.again");

  /**
   * With {@link #AGAIN}: at most this many further routings ({@code -Dwe.pairs.again.passes=N};
   * 2). Each is a whole routing of the board, and each keeps the best result so far in memory: 1
   * halves the time a board needs beyond its first routing, at the price of the pairs a third
   * routing would have taken.
   */
  public static final int AGAIN_PASSES = Integer.getInteger("we.pairs.again.passes", 2);

  /** Why a pair of the second routing is two loose nets. */
  static final String STAYED_OPEN = "as a pair it stayed open in a first routing";

  /** The names of the pairs that were joined into one net and are not routed in full. */
  public static Set<String> lost(RoutingResult r, Joined j) {
    Set<String> joined = new HashSet<>();
    for (Fat f : j.fats()) {
      joined.add(f.pair().name());
    }
    Set<String> out = new TreeSet<>();
    for (Pairs.Report rep : r.pairs) {
      if (joined.contains(rep.pair().name()) && !rep.routed()) {
        out.add(rep.pair().name());
      }
    }
    return out;
  }

  /** The same; the pairs named in {@code asTwo} are routed as two loose nets each. */
  public static Joined join(Board board, boolean loose, Set<String> asTwo) {
    if (board.pairs.isEmpty()) {
      return null;
    }
    Rules rules = board.rules.copy();
    if (rules.locals != null) {
      rules.locals.netNames = new LinkedHashMap<>(rules.locals.netNames); // (Locals.copy shares it)
    }
    Board b = board.shallowCopy();
    b.rules = rules;
    b.pads = new ArrayList<>(board.pads);
    b.netNames = new LinkedHashMap<>(board.netNames);
    int nextNet = 0;
    int nextPad = 0;
    for (Pad p : board.pads) {
      nextNet = Math.max(nextNet, p.netId + 1);
      nextPad = Math.max(nextPad, p.padId + 1);
    }
    for (int n : board.netNames.keySet()) {
      nextNet = Math.max(nextNet, n + 1);
    }
    // the board the ends are looked for on: with the ends of the pairs before, so no two overlap
    Board work = board.shallowCopy();
    work.pads = new ArrayList<>(board.pads);
    List<Fat> fats = new ArrayList<>();
    List<Left> left = new ArrayList<>();
    Map<Integer, Integer> realNet = new TreeMap<>(); // a lead net -> the pair's net it is part of
    Set<Pad> gone = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    List<Pad> added = new ArrayList<>();
    // Two passes: first the pairs whose ends need no port, then (with the room between the ends of
    // the short ones of those kept from ports) the pairs that do.
    List<Pair> deferred = new ArrayList<>();
    Map<Integer, Integer> rings = BONE_FIRST ? rings(board) : Map.of();
    int[] below = new int[board.layers.size()]; // (per layer: the ports of deep ends put on it)
    boolean neckedAny = false;
    for (int pass = 0; pass < 2; pass++) {
    boolean portsNow = PORTS && pass == 1;
    if (portsNow) {
      for (Fat f : fats) {
        reserve(work, f);
      }
    }
    for (Pair pair : pass == 0 ? board.pairs : deferred) {
      List<Pad> ps = padsOf(board, pair.p());
      List<Pad> ns = padsOf(board, pair.n());
      // the wide net: two traces of the pair's width and the gap between, its clearance theirs
      double width = Math.max(rules.drawn(pair.p()), rules.drawn(pair.n()));
      if (!Double.isNaN(pair.width())) {
        width = Math.max(width, pair.width());
      }
      double between = rules.between(pair.p(), pair.n());
      double gap = Double.isNaN(pair.gap()) ? between : Math.max(between, pair.gap() + rules.margin);
      double half = (width + gap) / 2.0;
      String why = null;
      Pad[][] two = new Pad[2][];
      List<List<Pad>> clusterP = new ArrayList<>(List.of(new ArrayList<>(), new ArrayList<>()));
      List<List<Pad>> clusterN = new ArrayList<>(List.of(new ArrayList<>(), new ArrayList<>()));
      if (ps.size() < 2 || ns.size() < 2) {
        why = "P has " + ps.size() + " pads and N " + ns.size();
      } else if (ps.size() == 2 && ns.size() == 2) {
        Pad[][] t = twoEnds(ps, ns);
        two[0] = t[0];
        two[1] = t[1];
        for (int i = 0; i < 2; i++) {
          clusterP.get(i).add(two[i][0]);
          clusterN.get(i).add(two[i][1]);
        }
      } else if (!PORTS) {
        why = "P has " + ps.size() + " pads and N " + ns.size() + "; only nets of two pads each are routed as a pair";
      } else {
        Pad[][] t = twoEnds(ps, ns);
        two[0] = t[0];
        two[1] = t[1];
        if (two[0] == null) {
          why = "P has " + ps.size() + " pads and N " + ns.size() + ", but no two ends";
        } else {
          double[] m0 = middle(two[0][0], two[0][1]);
          double[] m1 = middle(two[1][0], two[1][1]);
          for (Pad q : ps) {
            clusterP.get(dist(q.centre(), m0) <= dist(q.centre(), m1) ? 0 : 1).add(q);
          }
          for (Pad q : ns) {
            clusterN.get(dist(q.centre(), m0) <= dist(q.centre(), m1) ? 0 : 1).add(q);
          }
        }
      }
      if (asTwo.contains(pair.name())) {
        why = STAYED_OPEN;
      }
      if (why == null) {
        for (int i = 0; i < 2 && why == null; i++) {
          Pad p = two[i][0];
          Pad n = two[i][1];
          if (shared(board, p, n).isEmpty() && !PORTS) {
            why = p.name + " and " + n.name + " share no layer traces are routed on";
          } else if (p.shape.distance(n.shape) > (PORTS ? PORT_APART : FAN_APART)) {
            why = p.name + " and " + n.name + " are " + to.etc.rr.util.Num.fixed(p.shape.distance(n.shape), 2) + " mm apart";
          }
        }
      }
      // P and N swapped at a connector's end where without it an end faces away from the other and
      // with it neither does (-Dwe.pairs.swap): that end's P is then N's pad, and so it stays to the
      // split, which reports it. (A swap is a change of the netlist to make: only where it is needed.)
      boolean[] swappedAt = new boolean[2];
      if (why == null && SWAP) {
        double[] ma = middle(two[0][0], two[0][1]);
        double[] mb = middle(two[1][0], two[1][1]);
        double[] va = normal(two[0][0], two[0][1]);
        double[] vb = normal(two[1][0], two[1][1]);
        double now = gap(ma, va, mb, vb, 2.0);
        double apart = dist(ma, mb); // (two ends facing each other come nearer than this)
        int pick = -1;
        for (int i = 1; i >= 0; i--) {
          if (!swappable(two[i][0], two[i][1])) {
            continue;
          }
          double g = i == 0 ? gap(ma, new double[] {-va[0], -va[1]}, mb, vb, 2.0) : gap(ma, va, mb, new double[] {-vb[0], -vb[1]}, 2.0);
          if (now >= apart && g < apart - 1e-6 && g < now) {
            now = g;
            pick = i;
          }
        }
        if (pick >= 0) {
          two[pick] = new Pad[] {two[pick][1], two[pick][0]};
          swappedAt[pick] = true;
        }
      }
      End[] ends = new End[2];
      Pad[] endPads = new Pad[2];
      Ported[] ports = new Ported[2];
      if (why == null) {
        // Each end faces one side of the line through its two pads: P is on the left of the way out
        // of the one end and must be on the left of the way into the other, so the side of the one
        // gives the side of the other; of the two ways, the one whose ends face each other the most.
        double[] va = normal(two[0][0], two[0][1]);
        double[] vb = normal(two[1][0], two[1][1]);
        double[] ma = middle(two[0][0], two[0][1]);
        double[] mb = middle(two[1][0], two[1][1]);
        // of the two ways (both ends turned together, so P stays on the left), first the one whose
        // ends face each other the most; the other where that one's way out of an end is blocked
        double r = 2.0;
        double d1 = Math.hypot(ma[0] + va[0] * r - mb[0] + vb[0] * r, ma[1] + va[1] * r - mb[1] + vb[1] * r);
        double d2 = Math.hypot(ma[0] - va[0] * r - mb[0] - vb[0] * r, ma[1] - va[1] * r - mb[1] - vb[1] * r);
        int[] order = d2 < d1 - 1e-9 ? new int[] {-1, 1} : new int[] {1, -1};
        String first = null;
        // (where no choice serves in the pass with ports, once more without fan-ins: an end that is
        // not straight then starts at a port; ulx3s FPDI_CLK, fanned in 2 mm from its other end)
        for (int mode = 0; mode < 2 && ends[0] == null; mode++) {
          boolean fanNow = FAN && mode == 0;
          if (mode == 1 && !portsNow) {
            break;
          }
          int bestFanned = 99;
          for (int sigma : order) {
            double[][] facing = {{sigma * va[0], sigma * va[1]}, {-sigma * vb[0], -sigma * vb[1]}};
            String no = null;
            End[] tryEnds = new End[2];
            Pad[] tryPads = new Pad[2];
            Ported[] tryPorts = new Ported[2];
          String[] portWhy = new String[2];
            for (int i = 0; i < 2 && no == null; i++) {
              Pad p = two[i][0];
              Pad n = two[i][1];
              Set<Integer> shared = shared(work, p, n);
              boolean single = clusterP.get(i).size() == 1 && clusterN.get(i).size() == 1;
              End e = null;
              Polygon shape = null;
              if (!single) {
                no = p.name + " and " + n.name + " have more pads of their nets beside them";
              } else if (shared.isEmpty()) {
                no = p.name + " and " + n.name + " share no layer traces are routed on";
              } else if (deep(rings, p, n)) {
                no = p.name + " and " + n.name + " lie deep in a ball array";
              } else if (p.shape.distance(n.shape) <= NEAR) {
                e = launch(p, n, facing[i], half, width, between);
                Geometry hull = p.shape.union(n.shape).union(e.area()).convexHull();
                String in = between(work, hull, p, n, shared);
                if (in == null) {
                  in = between(work, exit(e, half, width), p, n, shared);
                }
                if (in != null) {
                  no = in + " lies in the way out of " + p.name + " and " + n.name;
                  e = null;
                } else {
                  shape = (Polygon) hull;
                }
              } else {
                no = p.name + " and " + n.name + " are " + to.etc.rr.util.Num.fixed(p.shape.distance(n.shape), 2) + " mm apart";
              }
              if (e == null && fanNow && single && !shared.isEmpty() && !deep(rings, p, n) && p.shape.distance(n.shape) <= FAN_APART) {
                double[] here = middle(p, n);
                double[] there = middle(two[1 - i][0], two[1 - i][1]);
                double tx = there[0] - here[0];
                double ty = there[1] - here[1];
                double tl = Math.hypot(tx, ty);
                double[] toward = tl < 1e-9 ? new double[] {1, 0} : new double[] {tx / tl, ty / tl};
                Fanned fd = fanIn(work, p, n, shared, sigma, i == 1, toward, half, width, between, width);
                double narrow = Math.min(rules.drawn(pair.p()), rules.drawn(pair.n()));
                if (fd == null && narrow < width - 1e-9) {
                  // (the leads necked down to the nets' own width, as between the balls of a grid)
                  fd = fanIn(work, p, n, shared, sigma, i == 1, toward, half, width, between, narrow);
                }
                double onPad = Math.min(least(p), least(n)) - 2.0 * rules.margin - 1e-4;
                if (fd == null && onPad < Math.min(width, narrow) - 1e-9 && onPad >= LEAST_LEAD) {
                  // (no wider than the narrower pad, less the margin, as any trace ends on a pad: a
                  // connector's pins as narrow as the gaps between them, mainboard 0.2 mm at 0.4 mm)
                  fd = fanIn(work, p, n, shared, sigma, i == 1, toward, half, width, between, onPad);
                }
                if (fd != null) {
                  e = fd.end();
                  shape = fd.shape();
                  no = null;
                } else {
                  no = no + ", and no place near them to meet";
                }
              }
              if (e == null && portsNow && !swappedAt[i]) {
                // (a port is placed when the other end is made: it must face that end's start)
                portWhy[i] = no;
                no = null;
                continue;
              }
              if (e == null) {
                continue;
              }
              Pad end = new Pad(-1, -1, shape, p.name + "/" + n.name, shared.size() == board.layers.size() && p.layers == null && n.layers == null ? null : shared);
              end.anchor = e.anchor();
              end.facing = e.facing();
              end.clearance = Math.max(p.clearance, n.clearance);
              tryEnds[i] = e;
              tryPads[i] = end;
            }
            for (int i = 0; i < 2 && no == null; i++) {
              if (portWhy[i] == null) {
                continue;
              }
              Pad p = two[i][0];
              Pad n = two[i][1];
              End other = tryEnds[1 - i];
              double[] here = middle(p, n);
              double[] there = other != null ? other.anchor() : middle(two[1 - i][0], two[1 - i][1]);
              double tx = there[0] - here[0];
              double ty = there[1] - here[1];
              double tl = Math.hypot(tx, ty);
              double[] toward = tl < 1e-9 ? new double[] {1, 0} : new double[] {tx / tl, ty / tl};
              Ported pt = portIn(work, pair, p, n, sigma, i == 1, toward, there, other == null ? null : other.facing(), half, width, between, deep(rings, p, n) ? below : null);
              if (pt != null) {
                tryEnds[i] = pt.end();
                tryPads[i] = pt.rect();
                tryPorts[i] = pt;
              } else {
                no = portWhy[i] + ", and no place near them for the pair to start";
              }
            }
            if (no == null) {
              // (two ends whose ways out leave no room between them: as if not found)
              no = tooShort(tryEnds, tryPads, work, rules, pair, half);
            }
            if (no == null) {
              int fanned = cost(tryEnds[0]) + cost(tryEnds[1]);
              if (fanned < bestFanned) {
                bestFanned = fanned;
                ends = tryEnds;
                endPads = tryPads;
                ports = tryPorts;
              }
              if (fanned == 0) {
                break;
              }
              continue;
            }
            if (first == null) {
              first = no;
            }
            if (Boolean.getBoolean("we.pairs.debug")) {
              System.out.println("pair " + pair.name() + " pass " + pass + " mode " + mode + " sigma " + sigma + ": " + no);
            }
          }
        }
        if (ends[0] == null) {
          why = first;
        }
      }
      if (why != null && PORTS && pass == 0 && !asTwo.contains(pair.name())) {
        deferred.add(pair);
        continue;
      }
      if (why != null) {
        boolean asLoose = loose || isShort(ps, ns) || asTwo.contains(pair.name());
        left.add(new Left(pair, why, Math.max(0, ps.size() - 1) + Math.max(0, ns.size() - 1), asLoose));
        if (!asLoose) {
          // out of the routing: the pads stay as copper of no routed net, which other copper keeps
          // the clearance of the pair's class from (CPArti: a trace 0.155 mm from a USB pad that asks 0.2)
          for (Pad p : ps) {
            gone.add(p);
            added.add(netless(p, rules));
          }
          for (Pad p : ns) {
            gone.add(p);
            added.add(netless(p, rules));
          }
        }
        continue;
      }
      int net = nextNet++;
      b.netNames.put(net, pair.name() + " (pair)");
      End[] made = new End[2];
      Set<Integer> leadNets = new TreeSet<>();
      for (int i = 0; i < 2; i++) {
        endPads[i].padId = nextPad++;
        endPads[i].netId = net;
        added.add(endPads[i]);
        work.pads.add(endPads[i]);
        End e = ends[i];
        if (e.port()) {
          // the pads of this end, each net's with its port, a net of their own for the routing
          int[] lead = new int[2];
          for (int k = 0; k < 2; k++) {
            int real = k == 0 ? pair.p() : pair.n();
            lead[k] = nextNet++;
            b.netNames.put(lead[k], b.netNames.getOrDefault(real, "") + " (to " + (i == 0 ? "a" : "b") + ")");
            copyRules(rules, real, lead[k]);
            realNet.put(lead[k], real);
            leadNets.add(lead[k]);
            for (Pad q : k == 0 ? clusterP.get(i) : clusterN.get(i)) {
              gone.add(q);
              Pad c = q.copy();
              c.netId = lead[k];
              c.boneAlways = deep(rings, two[i][0], two[i][1]);
              added.add(c);
            }
          }
          Pad pp = ports[i].pPort();
          Pad np = ports[i].nPort();
          pp.padId = nextPad++;
          pp.netId = lead[0];
          np.padId = nextPad++;
          np.netId = lead[1];
          added.add(pp);
          added.add(np);
          work.pads.add(pp);
          work.pads.add(np);
          made[i] = e.withPad(endPads[i].padId);
        } else {
          gone.add(e.p());
          gone.add(e.n());
          made[i] = e.withPad(endPads[i].padId);
        }
      }
      double viaD = Math.max(rules.viaDiameter(pair.p()), rules.viaDiameter(pair.n()));
      double drill = Math.max(rules.viaDrill(pair.p()), rules.viaDrill(pair.n()));
      // Half the distance of the two vias: their copper and holes apart by the rules, and where the
      // pair turns at the via by up to a quarter (the axis of the two vias halfway between the sides'
      // normals, at most 45 degrees off each), the stub from a side to its via clear of the other via:
      // e^2 + 2 cos45 h e + h^2 >= R^2, R = via radius + half the trace + the clearance.
      // (The clearance from a via: where its ring is narrower than the hole clearance less the
      // clearance, what the hole asks. Glasgow's via of 0.3 / 0.2 under a hole clearance of 0.16: 0.11
      // where the pair's is 0.1, and a side went round the other side's via 6 um too near.)
      double viaAsk = Math.max(rules.viaClearance(pair.p()), rules.viaClearance(pair.n()));
      double viaClear = viaAsk > 0.0 ? Math.max(between, viaAsk + rules.margin) : between;
      double reachR = viaD / 2.0 + width / 2.0 + viaClear;
      double turn = viaTurn(half, reachR);
      double viaHalf =
          Math.max(Math.max(half, turn), Math.max((viaD + viaClear) / 2.0, (drill + rules.holeToHole) / 2.0)) + 1e-4;
      rules.netWidth.put(net, 2.0 * half + width);
      rules.fixedWidth.add(net); // (two traces and their gap: no local rule narrows that)
      rules.netClearance.put(net, between);
      rules.netVia.put(net, new double[] {2.0 * viaHalf + viaD, 2.0 * viaHalf + drill});
      String cls = rules.netClass.get(pair.p());
      if (cls != null) {
        rules.netClass.put(net, cls);
      }
      inLocals(rules, pair.p(), net);
      List<Neck> necks = NECK ? necks(rules, pair, net, half, width) : List.of();
      neckedAny |= !necks.isEmpty();
      fats.add(new Fat(pair, net, made[0], made[1], half, width, viaHalf, viaD, drill, between, leadNets, (ps.size() - 1) + (ns.size() - 1), necks, viaClear));
      if (Boolean.getBoolean("we.pairs.debug")) {
        for (End e : made) {
          System.out.println("pair " + pair.name() + " end " + e.p().name + "/" + e.n().name + (e.port() ? " port" : e.fanned() ? " fanned" : " direct") + " mid " + java.util.Arrays.toString(e.mid()) + " facing " + java.util.Arrays.toString(e.facing()) + " anchor " + java.util.Arrays.toString(e.anchor())
              + " P " + e.p().name + " at " + java.util.Arrays.toString(e.p().centre()) + " N " + e.n().name + " at " + java.util.Arrays.toString(e.n().centre()));
        }
      }
      if (portsNow) {
        reserve(work, fats.get(fats.size() - 1));
      }
    }
    }
    if (neckedAny) {
      rules.locals.prepare(rules.locals.reach); // (the necks' cores: Locals.area)
    }
    if (fats.isEmpty() && left.stream().allMatch(Left::loose)) {
      return new Joined(board, fats, left, loose);
    }
    List<Pad> pads = new ArrayList<>();
    for (Pad p : b.pads) {
      if (!gone.contains(p)) {
        pads.add(p);
      }
    }
    pads.addAll(added);
    b.pads = pads;
    // The parts list only the pads that are still there (a part's ball grid with the balls of a pair
    // taken into its end is still a grid, with a gap: Dogbone and Escape ask every listed pad to be
    // there, and without this left the whole of an FPGA without its dog-bones, ulx3s 423 -> 346).
    Set<Integer> there = new HashSet<>();
    for (Pad p : pads) {
      there.add(p.padId);
    }
    List<to.etc.rr.board.Component> parts = new ArrayList<>();
    for (to.etc.rr.board.Component c : board.components) {
      boolean all = true;
      for (int id : c.pads) {
        all &= there.contains(id);
      }
      if (all) {
        parts.add(c);
        continue;
      }
      to.etc.rr.board.Component d = new to.etc.rr.board.Component(c.reference);
      d.value = c.value;
      d.footprint = c.footprint;
      d.side = c.side;
      d.x = c.x;
      d.y = c.y;
      d.rotation = c.rotation;
      d.outlines = c.outlines;
      for (int id : c.pads) {
        if (there.contains(id)) {
          d.pads.add(id);
        }
      }
      parts.add(d);
    }
    b.components = parts;
    Set<Integer> prized = new TreeSet<>();
    for (Fat f : fats) {
      prized.add(f.net());
    }
    b.prized = prized;
    return new Joined(b, fats, left, loose, realNet, board);
  }

  /**
   * Why a pair whose two ends were found is still not to be laid as one, or null: each end's way out
   * must point to the other end with room between the two anchors, for a pair of vias where the
   * two ends share no layer. (ulx3s: a USB connector on the front 2.8 mm from its series resistors on
   * the back, the two ways out overlapping; another with the resistors behind the connector.)
   */
  static String tooShort(End[] ends, Pad[] endPads, Board board, Rules rules, Pair pair, double half) {
    End a = ends[0];
    End b = ends[1];
    Set<Integer> la = layersOf(board, endPads[0]);
    Set<Integer> lb = layersOf(board, endPads[1]);
    boolean share = false;
    for (int l : la) {
      share |= lb.contains(l);
    }
    double viaD = Math.max(rules.viaDiameter(pair.p()), rules.viaDiameter(pair.n()));
    double need = share ? 0.0 : 2.0 * half + viaD;
    double ab = (b.anchor()[0] - a.anchor()[0]) * a.facing()[0] + (b.anchor()[1] - a.anchor()[1]) * a.facing()[1];
    double ba = (a.anchor()[0] - b.anchor()[0]) * b.facing()[0] + (a.anchor()[1] - b.anchor()[1]) * b.facing()[1];
    double apart = dist(a.mid(), b.mid());
    if ((ab < need || ba < need) && apart < 3.0 * FAN_REACH) {
      return "too short to be laid as a pair: its ends, "
          + to.etc.rr.util.Num.fixed(apart, 2)
          + " mm apart, leave no room between their ways out"
          + (share ? "" : " for a pair of vias");
    }
    return null;
  }

  private static Set<Integer> layersOf(Board board, Pad p) {
    Set<Integer> out = new java.util.TreeSet<>();
    for (int l = 0; l < board.layers.size(); l++) {
      if (p.on(l)) {
        out.add(l);
      }
    }
    return out;
  }

  /** The unit normal of an end: from P to N turned a quarter to the left. */
  static double[] normal(Pad pp, Pad nn) {
    double[] p = pp.centre();
    double[] n = nn.centre();
    double ux = n[0] - p[0];
    double uy = n[1] - p[1];
    double len = Math.hypot(ux, uy);
    return new double[] {-uy / len, ux / len};
  }

  /** Halfway between the centres of two pads. */
  static double[] middle(Pad p, Pad n) {
    double[] a = p.centre();
    double[] c = n.centre();
    return new double[] {(a[0] + c[0]) / 2.0, (a[1] + c[1]) / 2.0};
  }

  /**
   * The two ends of a pair of nets with two pads each or more ({@code ps}, {@code ns}): each a pad
   * of P with a pad of N. Of two pads each, each pad of P with the nearer pad of N, the other with
   * the other. Of more (ESD diodes, terminations, two pins of a part on one net): the two couples
   * of a P pad and its nearest N pad farthest apart; every other pad belongs to the end it is
   * nearer, and reaches the pair there by a trace of its own (a port). {@code {null, null}} where
   * there are no two such couples.
   */
  static Pad[][] twoEnds(List<Pad> ps, List<Pad> ns) {
    Pad[][] two = new Pad[2][];
    if (ps.size() == 2 && ns.size() == 2) {
      boolean straight =
          ps.get(0).shape.distance(ns.get(0).shape) + ps.get(1).shape.distance(ns.get(1).shape)
              <= ps.get(0).shape.distance(ns.get(1).shape) + ps.get(1).shape.distance(ns.get(0).shape);
      two[0] = new Pad[] {ps.get(0), straight ? ns.get(0) : ns.get(1)};
      two[1] = new Pad[] {ps.get(1), straight ? ns.get(1) : ns.get(0)};
      return two;
    }
    List<Pad[]> couples = new ArrayList<>();
    for (Pad p : ps) {
      Pad best = null;
      for (Pad n : ns) {
        if (best == null || p.shape.distance(n.shape) < p.shape.distance(best.shape) - 1e-12) {
          best = n;
        }
      }
      couples.add(new Pad[] {p, best});
    }
    double far = -1.0;
    for (int x = 0; x < couples.size(); x++) {
      for (int y = x + 1; y < couples.size(); y++) {
        double d = dist(middle(couples.get(x)[0], couples.get(x)[1]), middle(couples.get(y)[0], couples.get(y)[1]));
        if (d > far + 1e-12 && couples.get(x)[1] != couples.get(y)[1]) {
          far = d;
          two[0] = couples.get(x);
          two[1] = couples.get(y);
        }
      }
    }
    return two;
  }

  /** Whether every pad of the pair lies within {@link #SHORT} of the other pads of its net. */
  static boolean isShort(List<Pad> ps, List<Pad> ns) {
    if (SHORT <= 0.0) {
      return false;
    }
    for (List<Pad> pads : List.of(ps, ns)) {
      for (Pad a : pads) {
        for (Pad b : pads) {
          if (dist(a.centre(), b.centre()) > SHORT) {
            return false;
          }
        }
      }
    }
    return true;
  }

  /** A copy of {@code p} of no net, holding foreign copper at its net's clearance (or its own, if more). */
  static Pad netless(Pad p, Rules rules) {
    Pad q = p.copy();
    q.netId = -1;
    q.clearance = Math.max(p.clearance, rules.clearance(p.netId));
    return q;
  }

  /**
   * The way out of an end ({@code f} the side it faces): each trace leaves its pad straight out to
   * past the front of both pads by half a trace and the clearance ({@code past}), then turns in or
   * out to the pair's pitch ({@code settled}), and on to where the wide trace takes over ({@code
   * anchor}, half the pair's pitch further on, the end's middle moved forward that far). {@code area}: the ground this takes, as wide as the pads
   * or the pair, whichever is the wider, from the middle to the anchor; it is part of the end's pad,
   * so the routing keeps everything else clear of it.
   */
  static End launch(Pad p, Pad n, double[] f, double half, double width, double clearance) {
    double[] mid = middle(p, n);
    double front = Double.NEGATIVE_INFINITY;
    for (Pad q : List.of(p, n)) {
      for (Coordinate c : q.shape.getCoordinates()) {
        front = Math.max(front, (c.x - mid[0]) * f[0] + (c.y - mid[1]) * f[1]);
      }
    }
    double h = dist(p.centre(), n.centre()) / 2.0;
    double past = front + width / 2.0 + clearance;
    double settled = past + Math.abs(h - half);
    // (the wide trace starts half a pitch further on: where it turns there by up to a quarter, the
    // inner side's corner stays past `settled`)
    double start = settled + half + 1e-3;
    double[] anchor = {mid[0] + f[0] * start, mid[1] + f[1] * start};
    double lat = Math.max(h, half) + width / 2.0;
    double[] u = {f[1], -f[0]}; // (across)
    List<double[]> corners = new ArrayList<>();
    for (double[] at : new double[][] {{0, -lat}, {start, -lat}, {start, lat}, {0, lat}, {0, -lat}}) {
      corners.add(new double[] {mid[0] + f[0] * at[0] + u[0] * at[1], mid[1] + f[1] * at[0] + u[1] * at[1]});
    }
    List<double[]> pl = new ArrayList<>();
    List<double[]> nl = new ArrayList<>();
    for (Pad q : List.of(p, n)) {
      double[] c = q.centre();
      double from = (c[0] - mid[0]) * f[0] + (c[1] - mid[1]) * f[1];
      (q == p ? pl : nl).add(c);
      (q == p ? pl : nl).add(new double[] {c[0] + f[0] * (past - from), c[1] + f[1] * (past - from)});
    }
    return new End(p, n, -1, mid, f, anchor, past, settled, Geo.polygon(corners), pl, nl, false, width, false);
  }

  /**
   * Ends that neither a straight way out nor a fan-in serves, and nets of more than two pads, start
   * at a port ({@code -Dwe.pairs.ports}, on with pairs; {@link #portIn}).
   */
  static final boolean PORTS = !"false".equals(System.getProperty("we.pairs.ports"));

  /** mm: the most copper between the P and N pads of an end that starts at a port (not a pair there). */
  static final double PORT_APART = 2.0 * 4.0;

  /** mm: how far past an end's pads a port is looked for (its leads are traces as any: farther than a fan-in's). */
  static final double PORT_REACH = Double.parseDouble(System.getProperty("we.pairs.portReach", "8"));

  /** mm: the narrowest lead of a fanned-in end. */
  static final double LEAST_LEAD = 0.075;

  /** The least width of a pad's copper (the width of its narrowest side). */
  static double least(Pad p) {
    return new org.locationtech.jts.algorithm.MinimumDiameter(p.shape).getLength();
  }

  /** What an end costs in the choice of P's side: a straight one nothing, a fanned one 1, a port 3. */
  static int cost(End e) {
    return e.port() ? 3 : e.fanned() ? 1 : 0;
  }

  /**
   * The room between the two ends of a short pair (ends less than {@link #PORT_APART} apart) kept
   * from the ports looked for after it: their hull, as a keepout of the board the ends are looked
   * for on (ulx3s: a port in front of the FPGA stood where a pair of it runs to its capacitors).
   */
  private static void reserve(Board work, Fat f) {
    if (dist(f.a().anchor(), f.b().anchor()) >= PORT_APART) {
      return;
    }
    Geometry all = Geo.union(List.of(f.a().area(), f.b().area(), f.a().p().shape, f.a().n().shape, f.b().p().shape, f.b().n().shape));
    work.obstacles = new ArrayList<>(work.obstacles);
    // (and round it the pair's clearance, which a port's leads must keep from the wide trace too)
    Geometry room = Geo.buffer(all.convexHull(), f.clearance());
    work.obstacles.add(new Obstacle(room instanceof Polygon h ? h : (Polygon) room.convexHull(), -1, null));
  }

  /** A lead net's rules: those of the pair's net it is part of. */
  static void copyRules(Rules rules, int from, int to) {
    if (rules.netWidth.containsKey(from)) {
      rules.netWidth.put(to, rules.netWidth.get(from));
    }
    if (rules.netClearance.containsKey(from)) {
      rules.netClearance.put(to, rules.netClearance.get(from));
    }
    if (rules.netVia.containsKey(from)) {
      rules.netVia.put(to, rules.netVia.get(from));
    }
    if (rules.netDrawn.containsKey(from)) {
      rules.netDrawn.put(to, rules.netDrawn.get(from));
    }
    if (rules.netClass.containsKey(from)) {
      rules.netClass.put(to, rules.netClass.get(from));
    }
    inLocals(rules, from, to);
  }

  /**
   * A net made for the routing of a pair (its wide net, a lead net) is to the custom rules what the
   * net it stands for is: of its class, by its name (mainboard: rules for class DiffPair-100 in the
   * U1 escape area and at the pins). (-Dwe.pairs.locals=false: of no class, nameless, as before.)
   */
  static void inLocals(Rules rules, int from, int to) {
    if (rules.locals == null || !LOCALS) {
      return;
    }
    String c = rules.locals.netClass.get(from);
    if (c != null) {
      rules.locals.netClass.put(to, c);
    }
    String n = rules.locals.netNames.get(from);
    if (n != null) {
      rules.locals.netNames.put(to, n);
    }
  }

  static final boolean LOCALS = !"false".equals(System.getProperty("we.pairs.locals"));

  /**
   * T8, being tried ({@code -Dwe.pairs.boneFirst=true}, off): an end of a pair whose balls lie in a
   * ball array, one of them {@link Dogbone#DEPTH} rings deep or more, does not start on the balls'
   * layer. There a way out is one trace wide between two balls, and the lead-ins of every pair of
   * the corner want the same few (Glasgow at U8, 2026-12-07: 18 of 20 lead-ins open, and the leads
   * of the ends fanned in on the top layer stood in the gaps the others' dog-bones need). Such an
   * end starts at a port on the far outer layer instead, outside the array, and both its balls get
   * a dog-bone ({@link Pad#boneAlways}), as any ball that deep gets one: the lead-ins run from the
   * dog-bones' vias to the port on the layers below.
   */
  static final boolean BONE_FIRST = Boolean.getBoolean("we.pairs.boneFirst");

  /** Per ball of an area array, by pad id, the ring it is in (1 the outer row). */
  static Map<Integer, Integer> rings(Board board) {
    Map<Integer, Integer> out = new HashMap<>();
    for (Dogbone.Field f : Dogbone.fields(board)) {
      for (int k = 0; k < f.balls().size(); k++) {
        out.put(f.balls().get(k).padId, f.ring(k));
      }
    }
    return out;
  }

  /** Whether both pads are balls of an array and one of them is deep enough for a dog-bone. */
  static boolean deep(Map<Integer, Integer> rings, Pad p, Pad n) {
    Integer a = rings.get(p.padId);
    Integer b = rings.get(n.padId);
    return a != null && b != null && Math.max(a, b) >= Dogbone.DEPTH;
  }

  /** A port end: the end, the wide net's pad (the meeting rectangle) and the pads of P's and N's ports. */
  record Ported(End end, Pad rect, Pad pPort, Pad nPort) {}

  /**
   * A port: where the pair starts near the pads {@code p} and {@code n} of an end that no straight
   * way out or fan-in serves (or with more pads of the two nets beside them). The wide net's end is a
   * rectangle at the pair's pitch, free of everything, its front (the anchor) facing on; one
   * clearance behind it the two ports, a pad of P's width at P's place in the pair and one at N's.
   * The routing joins P's pads of this end to P's port by traces of their own (through vias, out of
   * a ball grid, as any net), and N's to N's. After the routing each side of the pair runs on across
   * the clearance to its port: no other trace fits through a gap of one clearance. Of the places in
   * 16 directions up to {@link #PORT_REACH} past the pads' front, the nearest facing the other end the
   * most; null where none is free.
   */
  static Ported portIn(Board board, Pair pair, Pad p, Pad n, int sigma, boolean atB, double[] toward, double[] there, double[] thereFacing, double half, double width, double clearance, int[] below) {
    if (below != null) {
      // the layers the pads are not on, the one with the fewest such ports first (of equals the
      // farthest): thirteen pairs of one corner do not all leave it on one layer
      List<Integer> ls = new ArrayList<>();
      for (int l = board.layers.size() - 1; l >= 0; l--) {
        if (!p.on(l) && !n.on(l) && board.traces(l)) {
          ls.add(l);
        }
      }
      ls.sort((x, y) -> below[x] != below[y] ? Integer.compare(below[x], below[y]) : Integer.compare(y, x));
      for (int l : ls) {
        Ported pt = portOn(board, pair, p, n, sigma, atB, toward, there, thereFacing, half, width, clearance, l);
        if (pt != null) {
          below[l]++;
          return pt;
        }
      }
    }
    return portOn(board, pair, p, n, sigma, atB, toward, there, thereFacing, half, width, clearance, -1);
  }

  /** {@link #portIn} on layer {@code onLayer}; -1: on the first layer the two pads share. */
  static Ported portOn(Board board, Pair pair, Pad p, Pad n, int sigma, boolean atB, double[] toward, double[] there, double[] thereFacing, double half, double width, double clearance, int onLayer) {
    double[] mid = middle(p, n);
    Rules rules = board.rules;
    double edge = rules.edgeClearanceOrDefault();
    Geometry inside = board.outline == null ? null : board.outline.buffer(-edge);
    Set<Integer> layers = shared(board, p, n);
    if (layers.isEmpty()) {
      for (int l = 0; l < board.layers.size(); l++) {
        if (p.on(l) && board.traces(l)) {
          layers = Set.of(l);
          break;
        }
      }
    }
    if (onLayer >= 0) {
      layers = Set.of(onLayer); // (the lead-ins come down by the balls' dog-bones)
    }
    if (layers.isEmpty()) {
      return null;
    }
    int layer = layers.iterator().next();
    Set<Integer> on = Set.of(layer);
    Geometry reach = Geo.buffer(p.shape.union(n.shape), PORT_REACH + 4.0);
    List<Pad> pads = new ArrayList<>();
    for (Pad q : board.pads) {
      if (q.shape.intersects(reach)) {
        pads.add(q);
      }
    }
    List<Obstacle> obstacles = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      if (o.shape.intersects(reach)) {
        obstacles.add(o);
      }
    }
    // the parts the end's pads belong to: their pin field (the hull of their pads) is no place for a
    // port, whose rectangle and ports would wall pins in (mainboard: four pairs' ports between the pins
    // of an Ethernet jack) and stand in a ball grid's escape
    List<Geometry> fields = new ArrayList<>();
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad q : board.pads) {
      byId.put(q.padId, q);
    }
    for (to.etc.rr.board.Component c : board.components) {
      if (c.pads.contains(p.padId) || c.pads.contains(n.padId)) {
        List<Geometry> its = new ArrayList<>();
        for (int id : c.pads) {
          Pad q = byId.get(id);
          if (q != null) {
            its.add(q.shape);
          }
        }
        if (its.size() >= 3) {
          fields.add(Geo.union(its).convexHull());
        }
      }
    }
    double gapBack = clearance + 1e-3; // (the rectangle to the ports: one clearance)
    double behind = width / 2.0 + gapBack;
    // (the wide trace's round end, half its width, lies inside the rectangle: else it comes nearer the ports)
    double start = half + width / 2.0 + 1e-3;
    double lat = half + width / 2.0;
    Ported best = null;
    double bestCost = Double.POSITIVE_INFINITY;
    for (int k = 0; k < 16; k++) {
      double ang = Math.PI * 2.0 * k / 16.0;
      double[] f = {Math.cos(ang), Math.sin(ang)};
      double[] l = {-f[1], f[0]};
      double s = atB ? -sigma : sigma;
      double cosTo = f[0] * toward[0] + f[1] * toward[1];
      double front = Double.NEGATIVE_INFINITY;
      for (Pad q : List.of(p, n)) {
        for (Coordinate c : q.shape.getCoordinates()) {
          front = Math.max(front, (c.x - mid[0]) * f[0] + (c.y - mid[1]) * f[1]);
        }
      }
      double from = Math.max(0.0, Math.ceil((front + behind + width / 2.0 + clearance) / 0.25) * 0.25);
      for (double d = from; d <= from + PORT_REACH + 1e-9; d += 0.25) {
        double[] spot = {mid[0] + f[0] * d, mid[1] + f[1] * d};
        List<double[]> corners = new ArrayList<>();
        for (double[] at : new double[][] {{0, -lat}, {start, -lat}, {start, lat}, {0, lat}, {0, -lat}}) {
          corners.add(new double[] {spot[0] + f[0] * at[0] + l[0] * at[1], spot[1] + f[1] * at[0] + l[1] * at[1]});
        }
        Polygon rect = Geo.polygon(corners);
        double[] pc = {spot[0] - f[0] * behind + l[0] * s * half, spot[1] - f[1] * behind + l[1] * s * half};
        double[] nc = {spot[0] - f[0] * behind - l[0] * s * half, spot[1] - f[1] * behind - l[1] * s * half};
        Pad pp = Pad.circle(-1, pc[0], pc[1], width / 2.0, -1, p.name + "'", on, false);
        Pad np = Pad.circle(-1, nc[0], nc[1], width / 2.0, -1, n.name + "'", on, false);
        double[] anchor = {spot[0] + f[0] * start, spot[1] + f[1] * start};
        // (the other end must lie ahead, past the room the wide trace takes to start: else no pair
        // can be laid between them)
        if ((there[0] - anchor[0]) * f[0] + (there[1] - anchor[1]) * f[1] < 2.0 * half + width) {
          continue;
        }
        if (thereFacing != null && (anchor[0] - there[0]) * thereFacing[0] + (anchor[1] - there[1]) * thereFacing[1] < 2.0 * half + width) {
          continue; // (nor may it stand behind the other end's start)
        }
        Geometry out = exitOf(anchor, f, half, width);
        // all of it free of the board's copper; each port also with room round it for a trace to come in
        Geometry all = rect.union(out);
        if (inside != null && !(inside.covers(all) && inside.covers(pp.shape) && inside.covers(np.shape))) {
          continue;
        }
        if (between(board, pads, obstacles, all, null, null, on) != null) {
          continue;
        }
        boolean inField = false;
        for (Geometry fg : fields) {
          // (where the wide trace starts, the rectangle's base and front; its corners and its two
          // small ports may touch the field's edge, as at the edge of a ball grid: ulx3s FPDI_CLK)
          inField |= fg.contains(Geo.point(spot[0], spot[1])) || fg.contains(Geo.point(anchor[0], anchor[1]));
        }
        if (inField) {
          continue;
        }
        if (!portFree(board, pads, obstacles, pp.shape, pair.p(), width, clearance, on)
            || !portFree(board, pads, obstacles, np.shape, pair.n(), width, clearance, on)) {
          continue;
        }
        double cost = d + 2.0 * (1.0 - cosTo);
        if (cost < bestCost - 1e-9) {
          bestCost = cost;
          List<double[]> pl = new ArrayList<>(List.of(pc, new double[] {spot[0] + l[0] * s * half, spot[1] + l[1] * s * half}));
          List<double[]> nl = new ArrayList<>(List.of(nc, new double[] {spot[0] - l[0] * s * half, spot[1] - l[1] * s * half}));
          End e = new End(pp, np, -1, spot, f, anchor, 0.0, 0.0, rect, pl, nl, false, width, true);
          Pad r = new Pad(-1, -1, rect, p.name + "/" + n.name, on);
          r.anchor = anchor;
          r.facing = f;
          r.clearance = Math.max(p.clearance, n.clearance);
          best = new Ported(e, r, pp, np);
        }
      }
    }
    return best;
  }

  /**
   * Whether a port of net {@code net} has room: its copper and a trace's width round it free of the
   * copper of every other net (its own net's pads may touch it: then they are joined).
   */
  private static boolean portFree(Board board, List<Pad> pads, List<Obstacle> obstacles, Geometry port, int net, double width, double clearance, Set<Integer> on) {
    Geometry room = Geo.buffer(port, width);
    org.locationtech.jts.geom.Envelope bounds = room.getEnvelopeInternal();
    for (Pad q : pads) {
      if (q.netId == net) {
        continue;
      }
      double need = Math.max(board.rules.apart(q.netId, q.clearance), clearance);
      if (!bounds.isNull() && bounds.distance(q.shape.getEnvelopeInternal()) > need) {
        continue; // (its bounds are farther than that: so is the pad, as in between)
      }
      boolean there = false;
      for (int l : on) {
        there |= q.on(l);
      }
      if (there && room.distance(q.shape) < need - 1e-9) {
        return false;
      }
    }
    for (Obstacle o : obstacles) {
      for (int l : on) {
        if (o.on(l) && room.intersects(o.shape)) {
          return false;
        }
      }
    }
    return true;
  }

  /** Ends whose pads are not side by side are fanned in ({@code -Dwe.pairs.fan}, on with pairs). */
  static final boolean FAN = !"false".equals(System.getProperty("we.pairs.fan"));

  /** mm: how far from its pads the meeting place of a fanned-in end may be. */
  static final double FAN_REACH = 4.0;

  /** mm: how far apart the two pads of an end may be to be fanned in. */
  static final double FAN_APART = 3.0;

  /**
   * An end whose two pads are not side by side with nothing between (a pin between them, another
   * pad in the way out, farther apart than {@link #NEAR}): the pair meets at a free place near them,
   * at its pitch, P on the side {@code sigma} says (1: on the left of the way from end a to end b),
   * and each net reaches its place there by a short lead of its own from its pad, straight or with one
   * bend. Of the places in 16 directions up to {@link #FAN_REACH} from the pads, the one with the
   * shortest leads, the leads alike in length, facing the other end the most. The end's pad is the two
   * pads, the two leads and the start of the pair (not their hull: a pin between them stays out). Null
   * where no place is free.
   */
  static Fanned fanIn(
      Board board, Pad p, Pad n, Set<Integer> layers, int sigma, boolean atB, double[] toward, double half, double width, double clearance, double leadWidth) {
    Fanned fd = fanIn(board, p, n, layers, sigma, atB, toward, half, width, clearance, leadWidth, false);
    if (TURN && (fd == null || away(fd, toward))) {
      // (the pads in the other order than the pair asks here: with a lead turned round a pad)
      Fanned t = fanIn(board, p, n, layers, sigma, atB, toward, half, width, clearance, leadWidth, true);
      if (t != null && !away(t, toward)) {
        return t;
      }
    }
    return fd;
  }

  /** Whether a fanned end's way out faces away from the other end. */
  private static boolean away(Fanned fd, double[] toward) {
    double[] f = fd.end().facing();
    return f[0] * toward[0] + f[1] * toward[1] <= 1e-9;
  }

  /** {@link #fanIn}; with {@code turn}, also with a lead turned round the other pad ({@link #TURN}). */
  static Fanned fanIn(
      Board board, Pad p, Pad n, Set<Integer> layers, int sigma, boolean atB, double[] toward, double half, double width, double clearance, double leadWidth, boolean turn) {
    double[] mid = middle(p, n);
    double[] pc = p.centre();
    double[] nc = n.centre();
    Rules rules = board.rules;
    double edge = rules.edgeClearanceOrDefault();
    Geometry inside = board.outline == null ? null : board.outline.buffer(-edge);
    double tt = leadWidth + clearance - 1e-9;
    double tp = leadWidth / 2.0 + clearance - 1e-9;
    // (only what lies within reach is looked at)
    Geometry reach = Geo.buffer(p.shape.union(n.shape), FAN_REACH + 4.0);
    List<Pad> pads = new ArrayList<>();
    for (Pad q : board.pads) {
      if (q.shape.intersects(reach)) {
        pads.add(q);
      }
    }
    List<Obstacle> obstacles = new ArrayList<>();
    for (Obstacle o : board.obstacles) {
      if (o.shape.intersects(reach)) {
        obstacles.add(o);
      }
    }
    Fanned best = null;
    double bestCost = Double.POSITIVE_INFINITY;
    int[] no = new int[9]; // (why places were refused, for -Dwe.pairs.debug; 7, 8: leads turned, turned and kept)
    Geometry[] open = null; // (where the pair's trace gets away from: made when a place is first asked)
    for (int k = 0; k < 16; k++) {
      double ang = Math.PI * 2.0 * k / 16.0;
      double[] f = {Math.cos(ang), Math.sin(ang)};
      double[] l = {-f[1], f[0]};
      double s = atB ? -sigma : sigma; // (P's side of f at this end)
      double cosTo = f[0] * toward[0] + f[1] * toward[1];
      double front = Double.NEGATIVE_INFINITY;
      for (Pad q : List.of(p, n)) {
        for (Coordinate c : q.shape.getCoordinates()) {
          front = Math.max(front, (c.x - mid[0]) * f[0] + (c.y - mid[1]) * f[1]);
        }
      }
      // (the place past the front of both pads, by half a trace and the clearance: a trace must reach it)
      double from = Math.max(0.0, Math.ceil((front + width / 2.0 + clearance) / 0.25) * 0.25);
      for (double d = from; d <= from + FAN_REACH + 1e-9; d += 0.25) {
        for (int side = 0; side < (turn ? 2 * TURN_SIDE + 1 : 1); side++) {
        // (with turned leads also beside the line out of the middle: a pair turned round a ball starts
        // beyond it, Glasgow's Z6 below R1)
        double aside = side == 0 ? 0.0 : 0.25 * ((side + 1) / 2) * (side % 2 == 1 ? 1.0 : -1.0);
        double[] spot = {mid[0] + f[0] * d + l[0] * aside, mid[1] + f[1] * d + l[1] * aside};
        double[] pt = {spot[0] + l[0] * s * half, spot[1] + l[1] * s * half};
        double[] nt = {spot[0] - l[0] * s * half, spot[1] - l[1] * s * half};
        // the pads must not lie ahead of their place (the leads would turn back)
        List<double[]> pl = lead(board, pads, obstacles, p, pc, pt, f, l, n, layers, tp, inside, leadWidth, clearance);
        if (pl == null) {
          no[0]++;
          continue;
        }
        List<double[]> nl = lead(board, pads, obstacles, n, nc, nt, f, l, p, layers, tp, inside, leadWidth, clearance);
        if (nl == null) {
          no[1]++;
          continue;
        }
        LineString pls = Geo.line(pl);
        LineString nls = Geo.line(nl);
        if (pls.distance(nls) < tt && turn) {
          // (the pads in the other order than their places: one lead round the other's pad)
          List<double[]> pr = turned(board, pads, obstacles, p, pc, pt, f, l, n, layers, tp, inside, leadWidth, clearance);
          no[7]++;
          if (pr != null && Geo.line(pr).distance(nls) >= tt) {
            no[8]++;
            pl = pr;
            pls = Geo.line(pl);
          } else {
            List<double[]> nr = turned(board, pads, obstacles, n, nc, nt, f, l, p, layers, tp, inside, leadWidth, clearance);
            if (nr != null && Geo.line(nr).distance(pls) >= tt) {
              no[8]++;
              nl = nr;
              nls = Geo.line(nl);
            }
          }
        }
        if (pls.distance(nls) < tt) {
          no[2]++;
          continue;
        }
        double start = half + 1e-3;
        double lat = half + width / 2.0;
        List<double[]> corners = new ArrayList<>();
        double back = -width / 2.0;
        for (double[] at : new double[][] {{back, -lat}, {start, -lat}, {start, lat}, {back, lat}, {back, -lat}}) {
          corners.add(new double[] {spot[0] + f[0] * at[0] + l[0] * at[1], spot[1] + f[1] * at[0] + l[1] * at[1]});
        }
        Geometry area = Geo.polygon(corners);
        List<Geometry> parts = new ArrayList<>(List.of(p.shape, n.shape, area));
        parts.add(Geo.buffer(pls, leadWidth / 2.0));
        parts.add(Geo.buffer(nls, leadWidth / 2.0));
        Geometry shape = Geo.union(parts);
        if (!(shape instanceof Polygon poly)) {
          continue;
        }
        if (inside != null && !inside.covers(area)) {
          no[4]++;
          continue;
        }
        if (between(board, pads, obstacles, area, p, n, layers) != null) {
          no[5]++;
          continue;
        }
        double[] anchor0 = {spot[0] + f[0] * start, spot[1] + f[1] * start};
        // (a way out a wide trace's width long: a fan-in place facing a gap too narrow a little
        // ahead, between two pins of a connector's next row, leaves the pair no way: mainboard ETH_TRD0)
        Geometry out = exitOf(anchor0, f, half, width, FAN_EXIT);
        if ((inside != null && !inside.covers(out)) || between(board, pads, obstacles, out, p, n, layers) != null) {
          no[3]++;
          continue;
        }
        double lp = pls.getLength();
        double ln = nls.getLength();
        double cost = lp + ln + Math.abs(lp - ln) + 2.0 * (1.0 - cosTo);
        if (turn && cosTo <= 1e-9) {
          // (a place facing away from the other end, after all others: the end's leads cost less
          // there, a turned lead more, and the pair cannot be laid from it, its ways out not facing)
          cost += 4.0 * FAN_REACH + 8.0;
        }
        if (cost < bestCost - 1e-9 && WAY_ON) {
          if (open == null) {
            open = new Geometry[] {wayOn(board, pads, obstacles, p, n, layers, mid, half + width / 2.0, inside)};
          }
          if (open[0] != null && !open[0].covers(Geo.point(anchor0[0], anchor0[1]))) {
            no[6]++;
            continue;
          }
        }
        if (cost < bestCost - 1e-9) {
          bestCost = cost;
          double[] anchor = {spot[0] + f[0] * start, spot[1] + f[1] * start};
          End e = new End(p, n, -1, spot, f, anchor, 0.0, 0.0, area, pl, nl, true, leadWidth, false);
          best = new Fanned(e, poly);
        }
      }
      }
    }
    if (Boolean.getBoolean("we.pairs.debug")) {
      System.out.println("fan-in " + p.name + "/" + n.name + ": " + (best == null ? "none" : "found") + "; refused: P lead " + no[0] + ", N lead " + no[1] + ", leads near " + no[2] + ", edge " + no[4] + ", place taken " + no[5] + ", shut in " + no[6] + ", no way on " + no[3] + (turn ? ", turned " + no[8] + " of " + no[7] : "") + (best == null ? "" : ", facing " + to.etc.rr.util.Num.fixed(best.end().facing()[0], 2) + " " + to.etc.rr.util.Num.fixed(best.end().facing()[1], 2)));
    }
    return best;
  }

  /**
   * The room the wide trace needs where it leaves an end: its copper ({@code 2 half + width} wide)
   * from the anchor on along the way out, as far as half its width. The routing keeps everything
   * else a clearance from it; where the board's copper is nearer, no trace can start there (the
   * end would be cut off).
   */
  static Geometry exitOf(double[] anchor, double[] f, double half, double width) {
    return exitOf(anchor, f, half, width, 0.5);
  }

  /** The wide trace's first {@code reach} of its width out of an end at {@code anchor}, facing {@code f}. */
  static Geometry exitOf(double[] anchor, double[] f, double half, double width, double reach) {
    double w = 2.0 * half + width;
    double[] to = {anchor[0] + f[0] * w * reach, anchor[1] + f[1] * w * reach};
    return Geo.buffer(Geo.line(List.of(anchor, to)), w / 2.0);
  }

  static Geometry exit(End e, double half, double width) {
    return exitOf(e.anchor(), e.facing(), half, width);
  }

  /**
   * Whether a pair's copper as drawn is measured against all other copper by the rules where it is
   * before it is kept ({@link PairCheck}; {@code -Dwe.pairs.check}, on): a pair that breaks one is
   * left open, as one whose sides do not fit.
   */
  static final boolean CHECK = !"false".equals(System.getProperty("we.pairs.check"));

  /** How far ahead of a fan-in place the way must be free, in the wide trace's width ({@code -Dwe.pairs.fanExit}). */
  static final double FAN_EXIT = Double.parseDouble(System.getProperty("we.pairs.fanExit", "1.0"));

  /**
   * A fan-in place must have a way on for the pair ({@code -Dwe.pairs.wayOn}, on with pairs): see
   * {@link #wayOn}.
   */
  static final boolean WAY_ON = !"false".equals(System.getProperty("we.pairs.wayOn"));

  /**
   * Where the middle of a pair's trace, {@code lat} to each edge, can stand near the two pads {@code
   * p} and {@code n} and get away from them: of the room all other copper on {@code layers} leaves it
   * within {@link #FAN_REACH} and 3 mm of {@code mid}, the parts that reach that far. A place among
   * the balls of an array whose gaps the pair does not pass has room for the pair to start and none
   * to go on (Glasgow's Z10: its place between two columns of a ball grid of 0.8 mm, 0.48 mm between
   * the pads where the pair with its clearance asks 0.483; the pair stayed open, "no room in 7
   * gaps"). The way out of {@link #exitOf} sees one width ahead; this sees whether the room there is
   * shut in. Null where no room reaches that far (a board smaller than that: nothing is refused).
   */
  static Geometry wayOn(Board board, List<Pad> pads, List<Obstacle> obstacles, Pad p, Pad n, Set<Integer> layers, double[] mid, double lat, Geometry inside) {
    double keep = board.rules.between(p.netId, n.netId);
    double far = FAN_REACH + 3.0;
    Geometry disc = Geo.point(mid[0], mid[1]).buffer(far, 16);
    Geometry rim = disc.getBoundary();
    List<Geometry> shut = new ArrayList<>();
    for (Pad q : pads) {
      boolean on = false;
      for (int l : layers) {
        on |= q.on(l);
      }
      if (q != p && q != n && on) {
        shut.add(q.shape.buffer(lat + Math.max(board.rules.apart(q.netId, q.clearance), keep), 16));
      }
    }
    for (Obstacle o : obstacles) {
      boolean on = false;
      for (int l : layers) {
        on |= o.on(l);
      }
      if (on) {
        shut.add(o.shape.buffer(lat, 16));
      }
    }
    Geometry room = inside == null ? disc : disc.intersection(inside.buffer(-lat));
    if (!shut.isEmpty()) {
      room = room.difference(Geo.union(shut));
    }
    List<Geometry> away = new ArrayList<>();
    for (int i = 0; i < room.getNumGeometries(); i++) {
      Geometry part = room.getGeometryN(i);
      if (part instanceof Polygon && part.distance(rim) < 1e-6) {
        away.add(part);
      }
    }
    return away.isEmpty() ? null : Geo.union(away);
  }

  /** A fanned-in end and the shape of its pad. */
  record Fanned(End end, Polygon shape) {}

  /**
   * A lead from a pad's centre {@code c} to its place {@code t} in the pair: straight, or first along
   * {@code f} (the way the pair leaves) then across, or first across then along; the first, in that
   * order, whose copper keeps its clearance from everything on the layers but its own pad, the
   * other pad of the end ({@code other}, kept from by the clearance too) and the board's edge. Null
   * where none does.
   */
  private static List<double[]> lead(
      Board board,
      List<Pad> pads,
      List<Obstacle> obstacles,
      Pad own,
      double[] c,
      double[] t,
      double[] f,
      double[] l,
      Pad other,
      Set<Integer> layers,
      double tp,
      Geometry inside,
      double width,
      double clearance) {
    double along = (t[0] - c[0]) * f[0] + (t[1] - c[1]) * f[1];
    double across = (t[0] - c[0]) * l[0] + (t[1] - c[1]) * l[1];
    if (along < -1e-9) {
      return null;
    }
    List<List<double[]>> ways = new ArrayList<>();
    ways.add(List.of(c, t));
    ways.add(List.of(c, new double[] {c[0] + f[0] * along, c[1] + f[1] * along}, t));
    ways.add(List.of(c, new double[] {c[0] + l[0] * across, c[1] + l[1] * across}, t));
    // across to a lane, out along it, across to the place (between the balls of a grid); the lanes
    // nearest the place's own side first (a lane beyond the other net's lead would cross it)
    List<Double> lanes = new ArrayList<>();
    for (int k = -16; k <= 16; k++) {
      if (k != 0) {
        lanes.add(0.05 * k);
      }
    }
    lanes.sort((x, y) -> {
      int c1 = Double.compare(Math.abs(x - across), Math.abs(y - across));
      return c1 != 0 ? c1 : Double.compare(x, y);
    });
    for (double a : lanes) {
      double[] q1 = {c[0] + l[0] * a, c[1] + l[1] * a};
      double[] q2 = {q1[0] + f[0] * along, q1[1] + f[1] * along};
      ways.add(List.of(c, q1, q2, t));
    }
    return firstLegal(board, pads, obstacles, own, c, other, layers, tp, inside, width, ways);
  }

  /**
   * A trial ({@code -Dwe.pairs.turn=true}, off): where a fan-in's two leads would cross, its pads
   * standing in the other order than their places in the pair, one lead goes round the other net's
   * pad, behind it (on the side away from the way the pair leaves) and past its far side, to its
   * place. On one layer that is the only way two traces change sides: a pair whose ends ask its two
   * nets on other sides (Glasgow's Z6: P above N at the connector and below it at the FPGA, its
   * designers' P round N's ball) is turned at an end. See {@link #turned}.
   */
  static final boolean TURN = Boolean.getBoolean("we.pairs.turn");

  /** With {@link #TURN}, fan-in places up to this many steps of 0.25 mm to either side of the line out of the middle. */
  static final int TURN_SIDE = Integer.getInteger("we.pairs.turnSide", 6);

  /**
   * A lead from {@code c}, the centre of the pad {@code own}, to its place {@code t} round the pad
   * {@code other}: back behind {@code other} (against {@code f}), across past its far side, then on
   * to the place (along {@code f} and across, or straight). Of the ways a clearance and up to 0.3 mm
   * more from {@code other}, in steps of 0.05, the shortest that keeps its clearance as {@link #lead}
   * asks; null where none does.
   */
  static List<double[]> turned(
      Board board,
      List<Pad> pads,
      List<Obstacle> obstacles,
      Pad own,
      double[] c,
      double[] t,
      double[] f,
      double[] l,
      Pad other,
      Set<Integer> layers,
      double tp,
      Geometry inside,
      double width,
      double clearance) {
    double[] o = other.centre();
    double uo = (o[0] - c[0]) * f[0] + (o[1] - c[1]) * f[1];
    double vo = (o[0] - c[0]) * l[0] + (o[1] - c[1]) * l[1];
    double ut = (t[0] - c[0]) * f[0] + (t[1] - c[1]) * f[1];
    double vt = (t[0] - c[0]) * l[0] + (t[1] - c[1]) * l[1];
    if (ut < -1e-9 || Math.abs(vo) < 1e-9) {
      return null;
    }
    double sg = Math.signum(vo);
    double back = 0.0;
    double far = 0.0;
    for (Coordinate q : other.shape.getCoordinates()) {
      back = Math.max(back, -((q.x - o[0]) * f[0] + (q.y - o[1]) * f[1]));
      far = Math.max(far, sg * ((q.x - o[0]) * l[0] + (q.y - o[1]) * l[1]));
    }
    double keep = tp + board.rules.margin + 1e-4;
    List<List<double[]>> ways = new ArrayList<>();
    for (int sum = 0; sum <= 12; sum++) {
      for (int k = 0; k <= Math.min(sum, 6); k++) {
        int j = sum - k;
        if (j > 6) {
          continue;
        }
        double u1 = uo - back - keep - 0.05 * k;
        double v1 = vo + sg * (far + keep + 0.05 * j);
        double[] a = at(c, f, l, u1, 0.0);
        double[] b = at(c, f, l, u1, v1);
        ways.add(List.of(c, a, b, at(c, f, l, ut, v1), t));
        ways.add(List.of(c, a, b, t));
      }
    }
    return firstLegal(board, pads, obstacles, own, c, other, layers, tp, inside, width, ways);
  }

  /** The point {@code u} along {@code f} and {@code v} across ({@code l}) from {@code c}. */
  private static double[] at(double[] c, double[] f, double[] l, double u, double v) {
    return new double[] {c[0] + f[0] * u + l[0] * v, c[1] + f[1] * u + l[1] * v};
  }

  /** Of the ways from {@code c}, the first whose copper keeps its clearance as {@link #lead} asks, or null. */
  private static List<double[]> firstLegal(
      Board board,
      List<Pad> pads,
      List<Obstacle> obstacles,
      Pad own,
      double[] c,
      Pad other,
      Set<Integer> layers,
      double tp,
      Geometry inside,
      double width,
      List<List<double[]>> ways) {
    Geometry ownPad = null;
    for (List<double[]> w : ways) {
      List<double[]> pts = new ArrayList<>();
      for (double[] q : w) {
        if (pts.isEmpty() || dist(q, pts.get(pts.size() - 1)) > 1e-9) {
          pts.add(q);
        }
      }
      if (pts.size() < 2) {
        pts.add(new double[] {c[0] + 1e-6, c[1]});
      }
      LineString ls = Geo.line(pts);
      Geometry copper = Geo.buffer(ls, width / 2.0);
      if (inside != null && !inside.covers(copper)) {
        continue;
      }
      // (what lies on its own pad is pad, not a trace beside it: mainboard, a connector's pins 0.2 mm
      // wide and apart, a lead along its pin; a lead wider than the pad still shows where it sticks out)
      if (ownPad == null) {
        ownPad = Geo.buffer(own.shape, 1e-4); // (once for all the ways: a tenth of the join's time)
      }
      Geometry beyond = copper.difference(ownPad);
      if (!beyond.isEmpty() && beyond.distance(other.shape) < tp - width / 2.0) {
        continue;
      }
      if (!beyond.isEmpty() && between(board, pads, obstacles, beyond, own, other, layers) != null) {
        continue;
      }
      return pts;
    }
    return null;
  }

  /** The pads of a net that are its own (no via, no stub of a dog-bone). */
  static List<Pad> padsOf(Board board, int net) {
    List<Pad> out = new ArrayList<>();
    for (Pad p : board.pads) {
      if (p.netId == net && !p.isVia && p.boneOf < 0) {
        out.add(p);
      }
    }
    return out;
  }

  /** The layers traces are routed on that both pads have. */
  private static Set<Integer> shared(Board board, Pad p, Pad n) {
    Set<Integer> out = new TreeSet<>();
    for (int i = 0; i < board.layers.size(); i++) {
      if (p.on(i) && n.on(i) && board.traces(i)) {
        out.add(i);
      }
    }
    return out;
  }

  /** What other copper or keepout comes within its clearance of the hull of two pads, or null. */
  private static String between(Board board, Geometry hull, Pad p, Pad n, Set<Integer> layers) {
    return between(board, board.pads, board.obstacles, hull, p, n, layers);
  }

  /** The same over the pads and obstacles given (those near, where many places are tried). */
  private static String between(Board board, List<Pad> pads, List<Obstacle> obstacles, Geometry hull, Pad p, Pad n, Set<Integer> layers) {
    // (no pads of its own: a port's place, kept from every pad, the pair's own too)
    double keep = p == null || n == null ? board.rules.clearance : board.rules.between(p.netId, n.netId);
    org.locationtech.jts.geom.Envelope bounds = hull.getEnvelopeInternal();
    for (Pad q : pads) {
      if (q == p || q == n) {
        continue;
      }
      // (the larger of what the pad asks, its class's or its own with the margin, and the pair's,
      // which holds the margin already)
      double need = Math.max(board.rules.apart(q.netId, q.clearance), keep);
      // A pad whose bounds are farther than that is itself farther: not measured. (Measured
      // 2026-12-06 on Glasgow: the joining of its 29 pairs took over ten minutes, 92 % of it this
      // distance to every pad within 8 mm for each of thousands of places tried.)
      if (!bounds.isNull() && bounds.distance(q.shape.getEnvelopeInternal()) > need) {
        continue;
      }
      boolean on = false;
      for (int l : layers) {
        on |= q.on(l);
      }
      if (on && hull.distance(q.shape) < need - 1e-9) {
        return q.name.isEmpty() ? "a pad" : q.name;
      }
    }
    for (Obstacle o : obstacles) {
      for (int l : layers) {
        if (o.on(l) && hull.intersects(o.shape)) {
          return "fixed copper or a keepout";
        }
      }
    }
    return null;
  }

  // -- after the routing ------------------------------------------------------------

  /**
   * The result with each pair routed as one split into its two nets ({@link PairNets}); a pair
   * whose two nets would cross at an end left open. The pairs' report made again from the split
   * traces, and the connections counted as the two nets have them.
   */
  public static RoutingResult split(RoutingResult r, Joined j) {
    Map<Integer, List<double[]>> lines = new LinkedHashMap<>(r.polylines);
    Map<Integer, Integer> wireNet = new LinkedHashMap<>(r.wireNet);
    Map<Integer, Integer> wireLayer = new LinkedHashMap<>(r.wireLayer);
    Map<Integer, List<List<double[]>>> drops = new LinkedHashMap<>(r.teardrops);
    Map<Integer, Double> caps = new LinkedHashMap<>(r.wireCap);
    Map<Integer, Double> widths = new LinkedHashMap<>(r.wireWidth);
    List<Pad> vias = new ArrayList<>(r.vias);
    List<Integer> open = new ArrayList<>(r.unrouted);
    Set<Integer> openNets = new HashSet<>();
    for (int w : r.unrouted) {
      Connection c = r.connections.get(w);
      if (c != null) {
        openNets.add(c.netId);
      }
    }
    int nextWire = 1;
    for (int w : r.polylines.keySet()) {
      nextWire = Math.max(nextWire, w + 1);
    }
    for (int w : r.connections.keySet()) {
      nextWire = Math.max(nextWire, w + 1);
    }
    int nextPad = 0;
    for (Pad p : r.board.pads) {
      nextPad = Math.max(nextPad, p.padId + 1);
    }
    for (Pad p : r.vias) {
      nextPad = Math.max(nextPad, p.padId + 1);
    }
    Map<Integer, String> laid = new LinkedHashMap<>(); // pair's P net -> how it came out
    Map<Integer, Double> laidWidth = new HashMap<>(); // pair's P net -> the width its traces are drawn at
    Set<Integer> lost = new HashSet<>();
    int connections = 0;
    int routed = 0;
    // the lead nets' traces and vias go back to the pair's nets they are part of (a trace drawn as
    // its lead net was routed: necked, say, where the lead had a pad in a ball field)
    Map<Integer, Integer> widthNet = new LinkedHashMap<>(r.widthNet);
    for (var e : j.realNet().entrySet()) {
      for (var w : wireNet.entrySet()) {
        if (w.getValue().intValue() == e.getKey()) {
          widthNet.put(w.getKey(), e.getKey());
          w.setValue(e.getValue());
        }
      }
      for (int i = 0; i < vias.size(); i++) {
        Pad v = vias.get(i);
        if (v.netId == e.getKey()) {
          Pad c = v.copy();
          c.netId = e.getValue();
          vias.set(i, c);
        }
      }
    }
    Map<Integer, Fat> wides = new HashMap<>(); // (the check draws these in their necks as routed)
    for (Fat f : j.fats()) {
      wides.put(f.net(), f);
      for (var e : r.wireNet.entrySet()) {
        if (e.getValue() == f.net()) {
          widths.put(e.getKey(), 2.0 * f.half() + f.width()); // (a wide trace not yet split, at its width)
        }
      }
    }
    Map<Fat, List<List<Integer>>> sideWires = new LinkedHashMap<>(); // fat -> P's pair-width wires, N's, P's all, N's all
    for (Fat f : j.fats()) {
      // What the routing counted of this pair (the wide net's connection and the leads') gives way
      // to the pair's own: each net's pads less one, routed when the pair is laid and its pads reached.
      Set<Integer> its = new HashSet<>(f.leadNets());
      its.add(f.net());
      int counted = 0;
      int countedRouted = 0;
      int leadsOpen = 0;
      List<Integer> leadWires = new ArrayList<>();
      for (var e : r.connections.entrySet()) {
        Connection c = e.getValue();
        if (c.parent == null && its.contains(c.netId)) {
          counted++;
          if (!r.unrouted.contains(e.getKey())) {
            countedRouted++;
          } else if (c.netId != f.net()) {
            leadsOpen++;
          }
        }
      }
      for (var e : r.wireNet.entrySet()) {
        if (f.leadNets().contains(e.getValue()) && r.polylines.containsKey(e.getKey())) {
          leadWires.add(e.getKey());
          if (Boolean.getBoolean("we.pairs.debug")) {
            System.out.println("pair lead wire " + e.getKey() + " of " + f.pair().p() + " net " + e.getValue() + " " + pts(r.polylines.get(e.getKey())));
          }
        }
      }
      boolean wideOne = false;
      for (Connection c : r.connections.values()) {
        wideOne |= c.netId == f.net();
      }
      if (!wideOne) {
        counted++; // (an end no trace can reach: the routing counted its connection as unreachable)
      }
      connections += f.real() - counted;
      routed -= countedRouted;
      List<Integer> mine = new ArrayList<>();
      for (var e : r.wireNet.entrySet()) {
        if (e.getValue() == f.net() && r.polylines.containsKey(e.getKey())) {
          mine.add(e.getKey());
        }
      }
      List<Pad> myVias = new ArrayList<>();
      for (Pad v : r.vias) {
        if (v.netId == f.net()) {
          myVias.add(v);
        }
      }
      for (int w : mine) {
        lines.remove(w);
        wireNet.remove(w);
        wireLayer.remove(w);
        drops.remove(w);
        caps.remove(w);
        widths.remove(w);
      }
      vias.removeAll(myVias);
      if (!wideOne) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
        laid.put(f.pair().p(), "not routed: no trace can leave an end of it");
        dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
        continue;
      }
      if (openNets.contains(f.net())) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
        laid.put(f.pair().p(), "routed as a pair, open");
        dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
        continue;
      }
      Chain chain = chain(f, mine, r.polylines, r.wireLayer, myVias);
      if (chain == null) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
        StringBuilder dbg = new StringBuilder();
        if (Boolean.getBoolean("we.pairs.debug")) {
          for (var e : r.connections.entrySet()) {
            if (e.getValue().netId == f.net()) {
              dbg.append(" conn ").append(e.getKey()).append(" open ").append(r.unrouted.contains(e.getKey())).append(" parent ").append(e.getValue().parent).append(" line ").append(r.polylines.containsKey(e.getKey()));
            }
          }
          for (var e : r.wireNet.entrySet()) {
            if (e.getValue() == f.net()) {
              dbg.append(" wire ").append(e.getKey());
            }
          }
          dbg.append(" [anchors ").append(java.util.Arrays.toString(f.a().anchor())).append(" ").append(java.util.Arrays.toString(f.b().anchor()));
          for (int w : mine) {
            List<double[]> l = r.polylines.get(w);
            dbg.append(" wire L").append(r.wireLayer.get(w)).append(" ").append(java.util.Arrays.toString(l.get(0))).append("->").append(java.util.Arrays.toString(l.get(l.size() - 1)));
          }
          for (Pad v : myVias) {
            dbg.append(" via ").append(java.util.Arrays.toString(v.centre()));
          }
          dbg.append("]");
        }
        laid.put(f.pair().p(), "routed as a pair, but its pieces do not join up: left open" + dbg);
        markOpen(r, f, open);
        dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
        continue;
      }
      int side = chain.pLeft();
      End first = chain.reversed() ? f.b() : f.a();
      End last = chain.reversed() ? f.a() : f.b();
      // (an end whose P is N's pad: P and N swapped there, PairNets.join)
      String swapped = first.p() != null && first.p().netId == f.pair().n() ? part(first.p()) : last.p() != null && last.p().netId == f.pair().n() ? part(last.p()) : null;
      if (side == 0) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
        String dbgc = ""; // (with -Dwe.pairs.debug: the ends and the route)
        if (Boolean.getBoolean("we.pairs.debug")) {
          for (End e : List.of(first, last)) {
            dbgc += " [end mid " + java.util.Arrays.toString(e.mid()) + " facing " + java.util.Arrays.toString(e.facing()) + " anchor " + java.util.Arrays.toString(e.anchor()) + " P " + java.util.Arrays.toString(e.pAt()) + " N " + java.util.Arrays.toString(e.nAt()) + " fanned " + e.fanned() + " port " + e.port() + "]";
          }
          for (int k = 0; k < chain.lines().size(); k++) {
            List<double[]> l = chain.lines().get(k);
            StringBuilder sb = new StringBuilder(" L" + chain.layers().get(k) + ":");
            for (double[] q : l) sb.append(String.format(" (%.2f,%.2f)", q[0], q[1]));
            dbgc += sb;
          }
        }
        laid.put(f.pair().p(), "P and N would cross at an end: left open" + dbgc);
        markOpen(r, f, open);
        dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
        continue;
      }
      // copper of the pair laid outside the room its routing kept must keep the clearance from all
      // other copper as it stands
      Clear clear = (g, net, layer) -> PairTune.clear(j.given(), g, net, layer, lines, wireNet, wireLayer, widths, wides, drops, vias);
      List<double[]> pVia = null;
      List<double[]> nVia = null;
      List<Pad> made = null;
      List<List<double[]>> pLines = null;
      List<List<double[]>> nLines = null;
      String bad = null;
      // Where the route turns sharply at a via, a side passes the other net's via: the two vias are
      // tried farther apart, out of the wide via's room, where they keep the clearance.
      for (double spread : SPREADS) {
        // the vias, two for each: P's on its side of the line
        pVia = new ArrayList<>();
        nVia = new ArrayList<>();
        made = new ArrayList<>();
        for (int k = 0; k < chain.vias().size(); k++) {
          Pad v = chain.vias().get(k);
          double[] c = v.centre();
          double[] in = chain.endNormal(k, f.viaHalf() + f.viaD());
          double[] out = chain.startNormal(k + 1, f.viaHalf() + f.viaD());
          double mx = in[0] + out[0];
          double my = in[1] + out[1];
          double len = Math.hypot(mx, my);
          if (len < 1e-9) {
            mx = in[0];
            my = in[1];
            len = 1.0;
          }
          mx /= len;
          my /= len;
          double s = side * f.viaHalf() * spread;
          double[] pc = {c[0] + mx * s, c[1] + my * s};
          double[] nc = {c[0] - mx * s, c[1] - my * s};
          pVia.add(pc);
          nVia.add(nc);
          made.add(Pad.circle(-1, pc[0], pc[1], f.viaD() / 2.0, f.pair().p(), "", v.layers, true));
          made.add(Pad.circle(-1, nc[0], nc[1], f.viaD() / 2.0, f.pair().n(), "", v.layers, true));
        }
        bad = null;
        if (spread > 1.0) {
          for (Pad v : made) {
            for (int l = 0; l < j.given().layers.size() && bad == null; l++) {
              // (the via with what it asks beyond the pair's clearance: the hole clearance of a narrow ring)
              Geometry asks = f.viaClear() > f.clearance() ? v.shape.buffer(f.viaClear() - f.clearance()) : v.shape;
              if (v.on(l) && !clear.ok(asks, v.netId, l)) {
                bad = "its vias, set apart where it turns, come too near other copper";
              }
            }
            // (the wide via stood clear of the areas that forbid vias; set apart, each reaches further)
            for (Geometry k : j.given().viaKeepouts) {
              if (bad == null && k.distance(Geo.point(v.centre()[0], v.centre()[1])) < v.radius - 1e-3) {
                bad = "its vias, set apart where it turns, come into an area that forbids vias";
              }
            }
          }
          if (bad != null) {
            break;
          }
        }
        // the two sides of each piece, with a stub to the pad or via at either end
        pLines = new ArrayList<>();
        nLines = new ArrayList<>();
        for (int k = 0; k < chain.lines().size() && bad == null; k++) {
          List<double[]> line = chain.lines().get(k);
          boolean head = k == 0;
          boolean tail = k == chain.lines().size() - 1;
          // the wide trace, at an end of the pair carried back straight through the launch to the end's middle
          List<double[]> centre = new ArrayList<>(line);
          if (TRIM_VIA) {
            // (where the piece starts or ends at a via, what it does inside the via's radius, a
            // relaxed arc a few um long, would turn the sides' first points: ETH_TRD1 at J1603, N's
            // side brought back round P's 0.011 mm too near; from the via's centre straight on)
            if (!head) {
              trimmed(centre, f.viaD() / 2.0, true);
            }
            if (!tail) {
              trimmed(centre, f.viaD() / 2.0, false);
            }
          }
          if (head) {
            centre.add(0, first.mid());
          }
          if (tail) {
            centre.add(last.mid());
          }
          List<double[]> pLine = sideOf(f, centre, side, chain.layers().get(k));
          List<double[]> nLine = sideOf(f, centre, -side, chain.layers().get(k));
          if (head) {
            pLine = launched(pLine, first, first.p());
            nLine = launched(nLine, first, first.n());
          } else {
            pLine.add(0, pVia.get(k - 1));
            nLine.add(0, nVia.get(k - 1));
          }
          if (tail) {
            pLine = reversed(launched(reversed(pLine), last, last.p()));
            nLine = reversed(launched(reversed(nLine), last, last.n()));
          } else {
            pLine.add(pVia.get(k));
            nLine.add(nVia.get(k));
          }
          if (WRAP) {
            // a side that passes the other net's via of this turn goes round it at the clearance
            // (from the via's shape, a 16-gon round its circle: Pad.circlePolygon)
            double round = f.viaD() / 2.0 / Math.cos(Math.PI / 16.0) + f.width() / 2.0 + f.viaClear() + 1e-4;
            for (int q = 0; q < chain.vias().size(); q++) {
              if (q == k - 1 || q == k) {
                pLine = wrapped(pLine, nVia.get(q), round);
                nLine = wrapped(nLine, pVia.get(q), round);
              }
            }
          }
          bad = laidBadly(f, line, pLine, nLine, head ? first : null, tail ? last : null, made, chain.layers().get(k), clear);
          pLines.add(pLine);
          nLines.add(nLine);
        }
        if (bad != null && Boolean.getBoolean("we.pairs.debug")) {
          System.out.println("pair " + f.pair().name() + " spread " + spread + ": " + bad);
        }
        if (bad == null || !bad.startsWith(NEAR_VIA)) {
          break;
        }
      }
      if (bad != null) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
        laid.put(f.pair().p(), "routed as a pair, but " + bad + ": left open");
        markOpen(r, f, open);
        dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
        continue;
      }
      if (JOIN_NEAR && leadsOpen > 0) {
        leadsOpen -= joinNear(r, j, f, chain, pLines, nLines, clear, lines, wireNet, wireLayer, widthNet, leadWires, open, nextWire);
        for (int w : lines.keySet()) {
          nextWire = Math.max(nextWire, w + 1);
        }
      }
      // the last word: the pair's copper as drawn, against all other copper, by the rules where it is
      if (CHECK) {
        Rules rr = r.board.rules;
        PairCheck.Copper ours = new PairCheck.Copper(rr);
        for (int k = 0; k < pLines.size(); k++) {
          int layer = chain.layers().get(k);
          End h = k == 0 ? first : null;
          End t = k == pLines.size() - 1 ? last : null;
          for (Drawn d : drawn(f, pLines.get(k), h, t, true, layer)) {
            ours.line(d.line(), f.pair().p(), layer, d.width());
          }
          for (Drawn d : drawn(f, nLines.get(k), h, t, false, layer)) {
            ours.line(d.line(), f.pair().n(), layer, d.width());
          }
        }
        int nl = j.given().layers.size();
        for (Pad v : made) {
          ours.pad(v, to.etc.rr.board.Locals.VIA, nl, "");
        }
        for (int w : leadWires) {
          if (lines.containsKey(w)) {
            ours.lineAs(lines.get(w), wireNet.get(w), widthNet.getOrDefault(w, r.wireNet.get(w)), wireLayer.get(w), caps.getOrDefault(w, Double.POSITIVE_INFINITY));
          }
        }
        String broke =
            PairCheck.breaks(rr, ours, Set.of(f.pair().p(), f.pair().n()), j.given().pads, vias, nl, lines, wireNet, wireLayer, widths, caps, widthNet, j.given().netNames, wides);
        if (broke != null) {
          lost.add(f.pair().p());
          lost.add(f.pair().n());
          laid.put(f.pair().p(), "routed as a pair, but " + broke + ": left open");
          markOpen(r, f, open);
          dropLeads(r, f, leadWires, lines, wireNet, wireLayer, drops, caps, vias, open);
          continue;
        }
      }
      routed += Math.max(0, f.real() - leadsOpen);
      if (leadsOpen > 0) {
        lost.add(f.pair().p());
        lost.add(f.pair().n());
      }
      laidWidth.put(f.pair().p(), f.width());
      laid.put(
          f.pair().p(),
          "routed as a pair"
              + (chain.vias().isEmpty() ? "" : ", " + chain.vias().size() + " via pairs")
              + (f.leadNets().isEmpty() ? "" : ", from a port at " + (f.a().port() && f.b().port() ? "both ends" : "one end"))
              + (leadsOpen == 0 ? "" : "; " + leadsOpen + " of its pads not reached")
              + (swapped == null ? "" : "; P and N swapped at " + swapped + ": swap them there in the netlist"));
      for (Pad v : made) {
        v.padId = nextPad++;
        vias.add(v);
      }
      List<List<Integer>> sw = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
      if (leadsOpen == 0) {
        sideWires.put(f, sw); // (a pair with a pad not reached is not tuned: its lengths are not the pair's)
      }
      for (int w : leadWires) {
        sw.get(wireNet.get(w) == f.pair().p() ? 2 : 3).add(w); // (wireNet: already the pair's nets)
        // A laid pair has no teardrops: its sides get none, and its leads' (routed as nets of their
        // own) would be lengths KiCad counts and the tuning does not (a teardrop goes to the SES as a
        // fan of tracks): the mainboard's PCIE_REFCLK, P's leads 5 of them and N's 6, 0.86 mm apart.
        drops.remove(w);
      }
      for (int k = 0; k < pLines.size(); k++) {
        int layer = chain.layers().get(k);
        // a lead narrower than the pair is a trace of its own
        for (End e : List.of(first, last)) {
          if (e.leadWidth() < f.width() - 1e-9 && (e == first ? k == 0 : k == pLines.size() - 1)) {
            for (int side2 = 0; side2 < 2; side2++) {
              List<List<double[]>> sides = side2 == 0 ? pLines : nLines;
              List<double[]> lead = side2 == 0 ? e.pLead() : e.nLead();
              List<double[]> all = sides.get(k);
              int m = lead.size();
              List<double[]> leadPart;
              List<double[]> rest;
              if (e == first) {
                leadPart = new ArrayList<>(all.subList(0, m));
                rest = new ArrayList<>(all.subList(m - 1, all.size()));
              } else {
                leadPart = new ArrayList<>(all.subList(all.size() - m, all.size()));
                rest = new ArrayList<>(all.subList(0, all.size() - m + 1));
              }
              sides.set(k, rest);
              if (Boolean.getBoolean("we.pairs.debug")) {
                System.out.println("pair lead " + (side2 == 0 ? "P" : "N") + " of " + f.pair().p() + (e == first ? " first" : " last") + " port " + e.port() + " width " + e.leadWidth() + " lead " + pts(lead) + " part " + pts(leadPart));
              }
              int wl = nextWire++;
              lines.put(wl, leadPart);
              wireNet.put(wl, side2 == 0 ? f.pair().p() : f.pair().n());
              wireLayer.put(wl, layer);
              widths.put(wl, e.leadWidth());
              sw.get(2 + side2).add(wl);
            }
          }
        }
        // each side a wire, or one for each stretch of one width where it necks down (runs); the
        // stretches at the pair's width are the ones the skew may lengthen
        for (int s2 = 0; s2 < 2; s2++) {
          for (Run run : runs(f, (s2 == 0 ? pLines : nLines).get(k), layer)) {
            int w = nextWire++;
            lines.put(w, run.pts());
            wireNet.put(w, s2 == 0 ? f.pair().p() : f.pair().n());
            wireLayer.put(w, layer);
            widths.put(w, run.width());
            if (run.width() >= f.width() - 1e-12) {
              sw.get(s2).add(w);
            }
            sw.get(2 + s2).add(w);
          }
        }
      }
    }
    // the skew: the shorter net of a pair of two pads a net lengthened by a meander (step 5)
    if (PairTune.ON) {
      for (var e : sideWires.entrySet()) {
        Fat f = e.getKey();
        List<List<Integer>> sw = e.getValue();
        if (f.real() != 2) {
          continue; // (a net of more pads: its length is not the pair's)
        }
        // (as KiCad measures them: the part of a side inside its via counts straight from the centre)
        double lp = CadLength.of(sw.get(2), lines, wireLayer, ownCopper(f.pair().p(), j.given().pads, vias));
        double ln = CadLength.of(sw.get(3), lines, wireLayer, ownCopper(f.pair().n(), j.given().pads, vias));
        double by = Math.abs(lp - ln);
        if (by <= f.pair().skewLimit()) {
          continue;
        }
        boolean pShort = lp < ln;
        double added =
            PairTune.lengthen(
                j.given(),
                pShort ? f.pair().p() : f.pair().n(),
                pShort ? f.pair().n() : f.pair().p(),
                f.width(),
                f.clearance(),
                by,
                sw.get(pShort ? 0 : 1),
                sw.get(pShort ? 3 : 2),
                lines,
                wireNet,
                wireLayer,
                widths,
                drops,
                vias);
        if (added > 0.0) {
          laid.put(f.pair().p(), laid.get(f.pair().p()) + ", tuned");
        } else {
          laid.put(f.pair().p(), laid.get(f.pair().p()) + ", not tuned: no room beside the shorter trace for its meander");
        }
      }
    }
    for (Left l : j.left()) {
      if (!l.loose()) {
        connections += l.connections();
        lost.add(l.pair().p());
        lost.add(l.pair().n());
        laid.put(l.pair().p(), "not routed: " + l.why());
      } else if (l.why().equals(STAYED_OPEN)) {
        laid.put(l.pair().p(), "routed as two loose nets, a warning: " + STAYED_OPEN);
      } else if (!j.loose()) {
        laid.put(l.pair().p(), "routed as two loose nets, a warning: a pair this short (its pads within "
            + to.etc.rr.util.Num.fixed(SHORT, 1) + " mm) is not coupled; it cannot be laid as a pair: " + l.why());
      } else {
        laid.put(l.pair().p(), "routed as two loose nets: " + l.why());
      }
    }
    RoutingResult.Stats stats = r.stats;
    stats.connections += connections;
    stats.routed += routed;
    RoutingResult out =
        new RoutingResult(r.board, r.layers, r.connections, lines, wireNet, wireLayer, r.violations, open, vias, drops, stats);
    out.kept = r.kept;
    out.wireCap = caps;
    out.wireWidth = widths;
    out.widthNet = widthNet;
    // (a connection the routing left open and the split has made, a lead joined straight, is not
    // open any more: its reason goes; mainboard, every whole run with pairs: "PCIE_FPGA_TX_P (to
    // b), walled in" reported open beside a pair laid in full)
    List<Diagnosis.Open> why = new ArrayList<>();
    for (Diagnosis.Open o : r.why) {
      if (!r.unrouted.contains(o.wire()) || open.contains(o.wire())) {
        why.add(o);
      }
    }
    out.why = List.copyOf(why);
    out.viaBlame = r.viaBlame;
    out.escapes = r.escapes;
    out.stuck = r.stuck;
    out.planes = r.planes;
    out.wirePads = r.wirePads;
    List<Pairs.Report> reports = new ArrayList<>();
    Board withPairs = r.board;
    List<Integer> wires = new ArrayList<>(new TreeSet<>(lines.keySet()));
    for (Pair pair : withPairs.pairs) {
      Double drawn = laidWidth.get(pair.p());
      // (the lengths with the pads of the board as given: on the board as routed a pair's own pads
      // are gone where it was joined, and what a trace does inside its pad would count, which
      // neither the tuning nor KiCad counts)
      Pairs.Report rep =
          Pairs.reportOf(withPairs, j.given().pads, pair, lost, wires, lines, wireNet, wireLayer, vias, drawn == null ? Double.NaN : drawn);
      reports.add(rep.withHow(laid.getOrDefault(pair.p(), "")));
    }
    out.pairs = List.copyOf(reports);
    return out;
  }

  /** Whether copper of a net on a layer keeps its clearance from all other copper of the routing. */
  @FunctionalInterface
  interface Clear {
    boolean ok(Geometry copper, int net, int layer);
  }

  /**
   * Whether a piece's centre line is taken straight from a via's centre to its first point outside
   * the via ({@link #trimmed}; {@code -Dwe.pairs.trimVia}, on).
   */
  static final boolean TRIM_VIA = !"false".equals(System.getProperty("we.pairs.trimVia"));

  /**
   * Drops the points of {@code line} after its first ({@code atStart}) or before its last that lie
   * within {@code r} of that end, keeping two points at least: the line runs from the end straight to
   * its first point outside.
   */
  static void trimmed(List<double[]> line, double r, boolean atStart) {
    while (line.size() > 2) {
      int end = atStart ? 0 : line.size() - 1;
      int next = atStart ? 1 : line.size() - 2;
      if (dist(line.get(end), line.get(next)) >= r) {
        return;
      }
      line.remove(next);
    }
  }

  /**
   * The least half-distance e of a pair's two vias at which a side's stub to its via stays clear of
   * the other via where the pair turns by a quarter: the larger root of e^2 + 2 cos45 h e + h^2 =
   * R^2 ({@code half} h: half the distance of the two traces; {@code reach} R: via radius, half a
   * trace and the clearance). 0 where the traces stand so far apart that it holds at any distance
   * (h above R times the root of 2: the equation has no root, and its square root is not a number).
   */
  static double viaTurn(double half, double reach) {
    double c45 = Math.sqrt(0.5);
    double disc = 4.0 * c45 * c45 * half * half - 4.0 * (half * half - reach * reach);
    return disc < 0.0 ? 0.0 : (-2.0 * c45 * half + Math.sqrt(disc)) / 2.0;
  }

  /**
   * Whether an open lead whose two ends stand near is joined by a straight piece ({@link #joinNear};
   * {@code -Dwe.pairs.joinNear}, on with pairs).
   */
  static final boolean JOIN_NEAR = !"false".equals(System.getProperty("we.pairs.joinNear"));

  /** mm: how far apart the two ends of an open lead may be for {@link #joinNear}. */
  static final double JOIN_REACH = 1.0;

  /**
   * A port is placed before the ways out of the ball grid are made; where a ball's way out then ends
   * a little beside its port (mainboard PCIE_FPGA_TX: U1-B4's 0.3 mm from P's port), the two ends'
   * copper as the routing's map grows it is one piece, with the other net's port and lead and the
   * pair's rectangle round it: the map has no passage between them, and the lead is open though a
   * straight piece would join them. Each open lead of a laid pair whose ends lie within {@link
   * #JOIN_REACH} gets that piece where it keeps the clearance from all other copper as it stands and
   * from the other side of the pair as it will be drawn. The piece is drawn as its lead (necked where
   * the lead would be). Returns how many leads were joined.
   */
  private static int joinNear(
      RoutingResult r,
      Joined j,
      Fat f,
      Chain chain,
      List<List<double[]>> pLines,
      List<List<double[]>> nLines,
      Clear clear,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Map<Integer, Integer> widthNet,
      List<Integer> leadWires,
      List<Integer> open,
      int nextWire) {
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad q : r.board.pads) {
      byId.put(q.padId, q);
    }
    Rules rules = r.board.rules;
    int joined = 0;
    for (var e : new java.util.TreeMap<>(r.connections).entrySet()) {
      Connection c = e.getValue();
      if (c.parent != null || !f.leadNets().contains(c.netId) || !open.contains(e.getKey())) {
        continue;
      }
      Pad a = byId.get(c.src);
      Pad b = byId.get(c.dst);
      if (a == null || b == null) {
        continue;
      }
      double[] ca = a.centre();
      double[] cb = b.centre();
      if (dist(ca, cb) > JOIN_REACH) {
        continue;
      }
      int layer = -1;
      for (int l = 0; l < r.board.layers.size() && layer < 0; l++) {
        if (a.on(l) && b.on(l) && r.board.traces(l)) {
          layer = l;
        }
      }
      if (layer < 0) {
        continue;
      }
      int real = j.realNet().get(c.netId);
      List<double[]> seg = List.of(ca, cb);
      // (judged at the widest the lead is drawn anywhere along it)
      double width = 0.0;
      for (double t : new double[] {0.0, 0.5, 1.0}) {
        double x = ca[0] + (cb[0] - ca[0]) * t;
        double y = ca[1] + (cb[1] - ca[1]) * t;
        width = Math.max(width, rules.local() ? rules.cappedIn(c.netId, layer, rules.maskAt(x, y, layer), Double.POSITIVE_INFINITY) : rules.drawn(c.netId));
      }
      Geometry copper = Geo.buffer(Geo.line(seg), width / 2.0);
      if (!clear.ok(copper, real, layer)) {
        continue;
      }
      List<List<double[]>> other = real == f.pair().p() ? nLines : pLines;
      boolean near = false;
      for (int k = 0; k < other.size() && !near; k++) {
        if (chain.layers().get(k) == layer) {
          near = Geo.line(other.get(k)).distance(Geo.line(seg)) < width / 2.0 + f.width() / 2.0 + Math.max(f.clearance(), rules.clearance(real)) - 1e-9;
        }
      }
      if (near) {
        continue;
      }
      int w = nextWire++;
      lines.put(w, new ArrayList<>(seg));
      wireNet.put(w, real);
      wireLayer.put(w, layer);
      widthNet.put(w, c.netId);
      leadWires.add(w);
      open.remove(e.getKey());
      joined++;
      if (Boolean.getBoolean("we.pairs.debug")) {
        System.out.println("pair " + f.pair().name() + " lead " + a.name + " -> " + b.name + " joined straight, " + String.format("%.3f", dist(ca, cb)) + " mm");
      }
    }
    return joined;
  }

  /**
   * Where the route turns at a via, the inner side's via stands behind the turn and the outer side
   * passes it (by {@code viaHalf}, kept clear up to a turn of about 50 degrees): the outer side is bent
   * round it ({@link #wrapped}; {@code -Dwe.pairs.wrap}, on). Mainboard, PCIE_MPU_TX at a 62 degree
   * turn: 0.013 mm too near.
   */
  static final boolean WRAP = !"false".equals(System.getProperty("we.pairs.wrap"));

  /**
   * {@code line} with the part of it inside the circle of radius {@code r} round {@code c} replaced by
   * the arc of that circle on the side the line passes; unchanged if it does not enter the circle, or
   * if an end of it lies inside.
   */
  static List<double[]> wrapped(List<double[]> line, double[] c, double r) {
    int n = line.size();
    if (n < 2 || dist(line.get(0), c) < r || dist(line.get(n - 1), c) < r) {
      return line;
    }
    // the first segment that comes inside, and the last
    int first = -1;
    int last = -1;
    for (int i = 0; i + 1 < n; i++) {
      if (segDist(line.get(i), line.get(i + 1), c) < r) {
        if (first < 0) {
          first = i;
        }
        last = i;
      }
    }
    if (first < 0) {
      return line;
    }
    double[] in = crossing(line.get(first), line.get(first + 1), c, r, true);
    double[] out = crossing(line.get(last), line.get(last + 1), c, r, false);
    // the side: where the chord's middle lies from the centre (the line passes there)
    double mx = (in[0] + out[0]) / 2.0 - c[0];
    double my = (in[1] + out[1]) / 2.0 - c[1];
    double a0 = Math.atan2(in[1] - c[1], in[0] - c[0]);
    double a1 = Math.atan2(out[1] - c[1], out[0] - c[0]);
    double sweep = a1 - a0;
    while (sweep > Math.PI) {
      sweep -= 2 * Math.PI;
    }
    while (sweep < -Math.PI) {
      sweep += 2 * Math.PI;
    }
    // (the short way round passes the chord's side unless the chord runs through the centre's far side)
    double am = a0 + sweep / 2.0;
    if (Math.cos(am) * mx + Math.sin(am) * my < 0) {
      sweep = sweep > 0 ? sweep - 2 * Math.PI : sweep + 2 * Math.PI;
    }
    List<double[]> res = new ArrayList<>(line.subList(0, first + 1));
    res.add(in);
    // (a polygon of the circle's tangents from in to out: its corners halfway between, a little out)
    int steps = Math.max(1, (int) Math.ceil(Math.abs(sweep) / (Math.PI / 18)));
    double rr = r / Math.cos(Math.abs(sweep) / steps / 2.0);
    for (int i = 1; i <= steps; i++) {
      double a = a0 + sweep * (i - 0.5) / steps;
      res.add(new double[] {c[0] + rr * Math.cos(a), c[1] + rr * Math.sin(a)});
    }
    res.add(out);
    res.addAll(line.subList(last + 1, n));
    return res;
  }

  /** The distance of {@code c} from the segment a-b. */
  private static double segDist(double[] a, double[] b, double[] c) {
    double dx = b[0] - a[0];
    double dy = b[1] - a[1];
    double l2 = dx * dx + dy * dy;
    double t = l2 < 1e-18 ? 0.0 : Math.max(0.0, Math.min(1.0, ((c[0] - a[0]) * dx + (c[1] - a[1]) * dy) / l2));
    return Math.hypot(a[0] + t * dx - c[0], a[1] + t * dy - c[1]);
  }

  /** Where segment a-b crosses the circle: entering it ({@code entering}) or leaving it. */
  private static double[] crossing(double[] a, double[] b, double[] c, double r, boolean entering) {
    double dx = b[0] - a[0];
    double dy = b[1] - a[1];
    double fx = a[0] - c[0];
    double fy = a[1] - c[1];
    double qa = dx * dx + dy * dy;
    double qb = 2 * (fx * dx + fy * dy);
    double qc = fx * fx + fy * fy - r * r;
    double d = Math.sqrt(Math.max(0.0, qb * qb - 4 * qa * qc));
    double t = entering ? (-qb - d) / (2 * qa) : (-qb + d) / (2 * qa);
    t = Math.max(0.0, Math.min(1.0, t));
    return new double[] {a[0] + t * dx, a[1] + t * dy};
  }

  /** How far apart a pair's two vias are tried, in their distance in the wide via. */
  static final double[] SPREADS = {1.0, 1.25, 1.5, 1.75, 2.0};

  static final String NEAR_VIA = "a side comes too near the other net's via";

  /**
   * What is wrong with the two sides of a piece of the wide route, or null: they must stay inside
   * the copper the routing kept clear for the wide trace (its line at its width, the pads and the way
   * out of an end it starts or stops at, the wide vias at its ends), and apart from each other and
   * from the other net's vias by the pair's clearance. A route that turns tighter than half the pair's
   * pitch (round its own end, say) gives sides that do not.
   */
  static String laidBadly(Fat f, List<double[]> line, List<double[]> pLine, List<double[]> nLine, End head, End tail, List<Pad> vias) {
    return laidBadly(f, line, pLine, nLine, head, tail, vias, -1, null);
  }

  /**
   * The same; with {@code clear}, a side that leaves the room is still laid where the copper outside
   * it keeps the clearance from all other copper on {@code layer}.
   */
  static String laidBadly(Fat f, List<double[]> line, List<double[]> pLine, List<double[]> nLine, End head, End tail, List<Pad> vias, int layer, Clear clear) {
    LineString p = Geo.line(pLine);
    LineString n = Geo.line(nLine);
    // (each side as it is drawn: its leads at their width, the rest at the pair's)
    // (inside a neck's area at its gap: Neck)
    double apart = Double.POSITIVE_INFINITY;
    double short_ = 0.0;
    for (Drawn a : drawn(f, pLine, head, tail, true, layer)) {
      for (Drawn b : drawn(f, nLine, head, tail, false, layer)) {
        double d = a.line().distance(b.line()) - (a.width() + b.width()) / 2.0;
        double asked = Math.min(a.gap(), b.gap());
        if (d - asked < short_) {
          short_ = d - asked;
          apart = d;
        }
      }
    }
    if (short_ < -1e-6) {
      return "its two sides come " + to.etc.rr.util.Num.fixed(Math.max(0.0, apart), 4) + " mm apart"
          + (Boolean.getBoolean("we.pairs.debug") ? " ends " + (head == null ? "-" : java.util.Arrays.toString(head.mid()) + "/" + java.util.Arrays.toString(head.facing()) + "/" + java.util.Arrays.toString(head.anchor()) + " fanned " + head.fanned()) + " ; " + (tail == null ? "-" : java.util.Arrays.toString(tail.mid()) + "/" + java.util.Arrays.toString(tail.facing()) + "/" + java.util.Arrays.toString(tail.anchor()) + " fanned " + tail.fanned()) + " at " + java.util.Arrays.toString(org.locationtech.jts.operation.distance.DistanceOp.nearestPoints(p, n)) + " line " + Geo.line(line) + " P " + p + " N " + n : "");
    }
    for (Pad v : vias) {
      LineString other = v.netId == f.pair().p() ? n : p;
      if (other.distance(v.shape) < f.width() / 2.0 + f.viaClear() - 1e-6) {
        return NEAR_VIA + (Boolean.getBoolean("we.pairs.debug") ? " at " + v.centre()[0] + "," + v.centre()[1] + " line " + Geo.line(line) + " side " + other : "");
      }
    }
    List<Geometry> room = new ArrayList<>();
    List<Geometry> cores = neckShapes(f, layer, true);
    if (cores.isEmpty()) {
      room.add(Geo.buffer(Geo.line(line), (2.0 * f.half() + f.width()) / 2.0 + 5e-4));
    } else {
      // (narrow where it was routed narrow: in a neck's core)
      List<double[]> c = cutAt(line, cores);
      for (int s = 0; s + 1 < c.size(); s++) {
        double[] a = c.get(s);
        double[] b = c.get(s + 1);
        room.add(Geo.buffer(Geo.line(a, b), wideAt(f, new double[] {(a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0}, layer) / 2.0 + 5e-4));
      }
    }
    for (End e : java.util.Arrays.asList(head, tail)) {
      if (e != null) {
        room.add(e.p().shape.union(e.n().shape).union(e.area()).convexHull().buffer(5e-4));
        room.add(Geo.buffer(Geo.line(e.pLead()), f.width() / 2.0 + 5e-4));
        room.add(Geo.buffer(Geo.line(e.nLead()), f.width() / 2.0 + 5e-4));
      }
    }
    double wideVia = f.viaHalf() + f.viaD() / 2.0 + 5e-4;
    for (int i = 0; i + 1 < vias.size(); i += 2) {
      double[] a = vias.get(i).centre();
      double[] b = vias.get(i + 1).centre();
      room.add(Geo.buffer(Geo.point((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0), wideVia));
    }
    Geometry kept = Geo.union(room);
    for (LineString side : List.of(p, n)) {
      // (1 um slack each way: the buffers' polygons and rounding leave slivers and strips 0.3 um
      // thin where the side lies exactly at the edge; a side off the route leaves far more)
      Geometry copper = Geo.buffer(side, f.width() / 2.0 - 5e-4);
      Geometry whole = null;
      if (!cores.isEmpty()) {
        // (each stretch at its width: narrow in a neck)
        List<Geometry> in = new ArrayList<>();
        List<Geometry> at = new ArrayList<>();
        for (Drawn d : drawn(f, side == p ? pLine : nLine, head, tail, side == p, layer)) {
          in.add(Geo.buffer(d.line(), d.width() / 2.0 - 5e-4));
          at.add(Geo.buffer(d.line(), d.width() / 2.0));
        }
        copper = Geo.union(in);
        whole = Geo.union(at);
      }
      Geometry out = copper.difference(kept);
      if (out.getArea() > 1e-4 && clear != null && clear.ok((whole != null ? whole : Geo.buffer(side, f.width() / 2.0)).difference(kept), side == p ? f.pair().p() : f.pair().n(), layer)) {
        continue; // (outside the room, but clear of everything)
      }
      if (out.getArea() > 1e-4) {
        return "a side leaves the room the pair was routed in (the route turns too tightly)"
            + (Boolean.getBoolean("we.pairs.debug") ? " " + out.getCentroid() + " " + out.getArea() + " line " + Geo.line(line) + " side " + side : "");
      }
    }
    return null;
  }

  /** A stretch of a side, the width it is drawn at, and the clearance it keeps from the other side. */
  record Drawn(LineString line, double width, double gap) {}

  /**
   * A side of a piece as {@code split} draws it: where it starts at {@code head} or stops at {@code
   * tail} with a lead narrower than the pair, that lead (the side's first or last points, as many as
   * the lead has) at the lead's width, the rest at the pair's, in a neck's area at the neck's
   * ({@link #runs}; {@code layer} -1: every neck).
   */
  static List<Drawn> drawn(Fat f, List<double[]> side, End head, End tail, boolean isP, int layer) {
    int from = 0;
    int to = side.size();
    List<Drawn> out = new ArrayList<>();
    if (head != null && head.leadWidth() < f.width() - 1e-9) {
      int m = Math.min((isP ? head.pLead() : head.nLead()).size(), side.size());
      if (m >= 2) {
        List<double[]> lead = side.subList(0, m);
        out.add(new Drawn(Geo.line(lead), head.leadWidth(), leadGap(f, lead, layer)));
        from = m - 1;
      }
    }
    if (tail != null && tail.leadWidth() < f.width() - 1e-9) {
      int m = Math.min((isP ? tail.pLead() : tail.nLead()).size(), side.size() - from);
      if (m >= 2) {
        List<double[]> lead = side.subList(side.size() - m, side.size());
        out.add(new Drawn(Geo.line(lead), tail.leadWidth(), leadGap(f, lead, layer)));
        to = side.size() - m + 1;
      }
    }
    if (to - from >= 2) {
      for (Run r : runs(f, side.subList(from, to), layer)) {
        out.add(new Drawn(Geo.line(r.pts()), r.width(), r.gap()));
      }
    }
    return out;
  }

  private static List<double[]> reversed(List<double[]> l) {
    List<double[]> out = new ArrayList<>(l);
    java.util.Collections.reverse(out);
    return out;
  }

  /**
   * A side of the pair where it leaves an end (its line starting at the end's middle): from its
   * pad's centre straight out to past the front of both pads ({@link End#past}), then in or out to
   * its place in the pair ({@link End#settled}), then on along its line from there.
   */
  static List<double[]> launched(List<double[]> line, End end, Pad own) {
    List<double[]> out = new ArrayList<>(own == end.p() ? end.pLead() : end.nLead());
    double[] past = out.get(out.size() - 1);
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      double ta = end.along(a);
      double tb = end.along(b);
      // (with a tolerance: at a fanned-in end the line starts exactly at `settled`)
      if (ta <= end.settled() + 1e-9 && tb > end.settled() + 1e-9) {
        double t = Math.max(0.0, Math.min(1.0, (end.settled() - ta) / (tb - ta)));
        double[] q = {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
        if (dist(q, past) > 1e-9) {
          out.add(q);
        }
        for (int j = i + 1; j < line.size(); j++) {
          if (dist(line.get(j), out.get(out.size() - 1)) > 1e-9) {
            out.add(line.get(j));
          }
        }
        return out;
      }
    }
    // (the line never gets past the launch: straight from the pad to its end)
    out.add(line.get(line.size() - 1));
    return out;
  }

  /** The necks' cores ({@code core}) or areas on a layer. */
  static List<Geometry> neckShapes(Fat f, int layer, boolean core) {
    List<Geometry> out = new ArrayList<>();
    for (Neck k : f.necks()) {
      if (k.on(layer)) {
        out.add(core ? k.core() : k.area());
      }
    }
    return out;
  }

  /** The narrowest neck whose core ({@code core}) or area holds {@code q} on the layer, or null. */
  static Neck neckAt(Fat f, double[] q, int layer, boolean core) {
    Neck best = null;
    for (Neck k : f.necks()) {
      if (k.on(layer) && (core ? k.core() : k.area()).contains(Geo.point(q[0], q[1])) && (best == null || 2.0 * k.half() + k.width() < 2.0 * best.half() + best.width())) {
        best = k;
      }
    }
    return best;
  }

  /** The line with a point where it crosses the edge of any of the shapes. */
  static List<double[]> cutAt(List<double[]> line, List<Geometry> shapes) {
    if (shapes.isEmpty() || line.size() < 2) {
      return line;
    }
    List<double[]> out = new ArrayList<>();
    out.add(line.get(0));
    for (int s = 0; s + 1 < line.size(); s++) {
      double[] p = line.get(s);
      double[] q = line.get(s + 1);
      double len = dist(p, q);
      TreeMap<Double, double[]> cuts = new TreeMap<>();
      if (len > 1e-9) {
        LineString seg = Geo.line(p, q);
        for (Geometry g : shapes) {
          for (Coordinate c : seg.intersection(g.getBoundary()).getCoordinates()) {
            double t = ((c.x - p[0]) * (q[0] - p[0]) + (c.y - p[1]) * (q[1] - p[1])) / (len * len);
            if (t * len > 1e-6 && (1.0 - t) * len > 1e-6) {
              cuts.put(t, new double[] {c.x, c.y});
            }
          }
        }
      }
      out.addAll(cuts.values());
      out.add(q);
    }
    return out;
  }

  /** The line less its last {@code d} mm, cut at that length from its end. */
  static List<double[]> cutEnd(List<double[]> line, double d) {
    List<double[]> out = new ArrayList<>(line);
    while (out.size() >= 2 && d > 1e-12) {
      double[] b = out.get(out.size() - 1);
      double[] a = out.get(out.size() - 2);
      double l = dist(a, b);
      if (l > d + 1e-12) {
        double t = (l - d) / l;
        out.set(out.size() - 1, new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
        return out;
      }
      out.remove(out.size() - 1);
      d -= l;
    }
    return out;
  }

  private static double length(List<double[]> line) {
    double l = 0.0;
    for (int i = 0; i + 1 < line.size(); i++) {
      l += dist(line.get(i), line.get(i + 1));
    }
    return l;
  }

  /**
   * A side of the pair along the centre line of its wide trace on {@code layer}, {@code sign} its
   * side (1: the left): the pair's half-pitch from the middle, and inside a neck's core the neck's
   * ({@link #NECK}). Where the middle enters a core the side leaves the wider pitch as far before
   * as it moves in, straight to the narrower at the core's edge (45 degrees, in the band of the area
   * round the core, where the area's rules hold and the wide trace is routed at its full width);
   * where it leaves one, the same way out. Without necks, {@link #offset}.
   */
  static List<double[]> sideOf(Fat f, List<double[]> centre, double sign, int layer) {
    List<Geometry> cores = neckShapes(f, layer, true);
    if (cores.isEmpty()) {
      return offset(centre, sign * f.half());
    }
    List<double[]> c = cutAt(centre, cores);
    List<List<double[]>> runs = new ArrayList<>();
    List<Double> halves = new ArrayList<>();
    for (int s = 0; s + 1 < c.size(); s++) {
      double[] a = c.get(s);
      double[] b = c.get(s + 1);
      Neck k = neckAt(f, new double[] {(a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0}, layer, true);
      double h = k == null ? f.half() : k.half();
      if (halves.isEmpty() || Math.abs(halves.get(halves.size() - 1) - h) > 1e-12) {
        runs.add(new ArrayList<>(List.of(a)));
        halves.add(h);
      }
      runs.get(runs.size() - 1).add(b);
    }
    if (runs.size() <= 1) {
      return offset(centre, sign * (halves.isEmpty() ? f.half() : halves.get(0)));
    }
    List<double[]> out = offset(runs.get(0), sign * halves.get(0));
    for (int k = 1; k < runs.size(); k++) {
      List<double[]> s = offset(runs.get(k), sign * halves.get(k));
      double d = Math.abs(halves.get(k - 1) - halves.get(k));
      if (halves.get(k - 1) > halves.get(k)) {
        out = cutEnd(out, Math.min(d, length(out) / 2.0));
      } else {
        s = reversed(cutEnd(reversed(s), Math.min(d, length(s) / 2.0)));
      }
      for (double[] q : s) {
        add(out, q);
      }
    }
    return out;
  }

  /** The width the wide trace was routed at on {@code layer} at {@code q} (narrow in a neck's core). */
  static double wideAt(Fat f, double[] q, int layer) {
    Neck k = neckAt(f, q, layer, true);
    return k == null ? 2.0 * f.half() + f.width() : 2.0 * k.half() + k.width();
  }

  /** A stretch of a side, its width, and the clearance it keeps from the pair's other side. */
  record Run(List<double[]> pts, double width, double gap) {}

  /**
   * A side's line on {@code layer} in stretches of one width: inside a neck's area at the neck's
   * width and gap, elsewhere at the pair's ({@link #NECK}). Without necks, the line whole.
   */
  static List<Run> runs(Fat f, List<double[]> line, int layer) {
    List<Geometry> areas = neckShapes(f, layer, false);
    if (areas.isEmpty() || line.size() < 2) {
      return List.of(new Run(line, f.width(), f.clearance()));
    }
    List<double[]> c = cutAt(line, areas);
    List<Run> out = new ArrayList<>();
    List<double[]> pts = null;
    Neck was = null;
    for (int s = 0; s + 1 < c.size(); s++) {
      double[] a = c.get(s);
      double[] b = c.get(s + 1);
      Neck k = neckAt(f, new double[] {(a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0}, layer, false);
      if (pts == null || k != was) {
        if (pts != null) {
          out.add(new Run(pts, was == null ? f.width() : was.width(), was == null ? f.clearance() : was.gap()));
        }
        pts = new ArrayList<>(List.of(a));
        was = k;
      }
      pts.add(b);
    }
    out.add(new Run(pts, was == null ? f.width() : was.width(), was == null ? f.clearance() : was.gap()));
    return out;
  }

  /** The clearance a lead keeps from the other side: a neck's gap if it lies all inside the neck's area. */
  private static double leadGap(Fat f, List<double[]> lead, int layer) {
    Neck k = null;
    for (double[] q : lead) {
      Neck at = neckAt(f, q, layer, false);
      if (at == null) {
        return f.clearance();
      }
      k = k == null || at.gap() > k.gap() ? at : k;
    }
    return k == null ? f.clearance() : k.gap();
  }

  /**
   * The line moved {@code by} to its left (to the right where negative), round its bends: each
   * segment moved along its normal; where the line turns towards that side the two moved segments
   * meet where they cross (a segment the turn swallows whole left out), where it turns away an arc
   * round the bend at the distance. Exact where JTS's offset is not (its joins up to 2 um off, which
   * on 0316 put a trace 0.7 um inside the clearance the wide trace kept).
   */
  static List<double[]> offset(List<double[]> line, double by) {
    List<double[]> pts = new ArrayList<>();
    for (double[] q : line) {
      if (pts.isEmpty() || dist(q, pts.get(pts.size() - 1)) > 1e-9) {
        pts.add(q);
      }
    }
    if (pts.size() < 2) {
      return new ArrayList<>(pts);
    }
    // the segments, each as its moved start, its direction and its length; dropped where swallowed
    List<double[]> segs = new ArrayList<>(); // {ax, ay, dx, dy, len, original index}
    for (int k = 0; k + 1 < pts.size(); k++) {
      double[] a = pts.get(k);
      double[] b = pts.get(k + 1);
      double len = dist(a, b);
      double dx = (b[0] - a[0]) / len;
      double dy = (b[1] - a[1]) / len;
      segs.add(new double[] {a[0] - dy * by, a[1] + dx * by, dx, dy, len, k});
    }
    boolean changed = true;
    while (changed && segs.size() > 1) {
      changed = false;
      for (int k = 0; k < segs.size(); k++) {
        double from = 0.0;
        double to = segs.get(k)[4];
        if (k > 0 && inner(segs.get(k - 1), segs.get(k), by)) {
          from = cross(segs.get(k), segs.get(k - 1));
        }
        if (k + 1 < segs.size() && inner(segs.get(k), segs.get(k + 1), by)) {
          to = cross(segs.get(k), segs.get(k + 1));
        }
        if (to < from - 1e-12 && k > 0 && k + 1 < segs.size()) {
          segs.remove(k);
          changed = true;
          break;
        }
      }
    }
    List<double[]> out = new ArrayList<>();
    double step = Math.PI / 2.0 / QUAD_SEGS;
    for (int k = 0; k < segs.size(); k++) {
      double[] sg = segs.get(k);
      double from = 0.0;
      double to = sg[4];
      if (k > 0 && inner(segs.get(k - 1), sg, by)) {
        from = cross(sg, segs.get(k - 1));
      }
      if (k + 1 < segs.size() && inner(sg, segs.get(k + 1), by)) {
        to = cross(sg, segs.get(k + 1));
      }
      if (k == 0 || !inner(segs.get(k - 1), sg, by)) {
        add(out, new double[] {sg[0] + sg[2] * from, sg[1] + sg[3] * from});
      }
      double[] end = {sg[0] + sg[2] * to, sg[1] + sg[3] * to};
      add(out, end);
      if (k + 1 < segs.size() && !inner(sg, segs.get(k + 1), by)) {
        // an arc round the original corner, from this segment's normal to the next one's
        double[] nx = segs.get(k + 1);
        double[] corner = pts.get((int) nx[5]);
        double a0 = Math.atan2(end[1] - corner[1], end[0] - corner[0]);
        double a1 = Math.atan2(nx[1] - corner[1], nx[0] - corner[0]);
        double sweep = a1 - a0;
        while (sweep > Math.PI) {
          sweep -= 2.0 * Math.PI;
        }
        while (sweep < -Math.PI) {
          sweep += 2.0 * Math.PI;
        }
        int n = (int) Math.ceil(Math.abs(sweep) / step);
        double r = Math.abs(by);
        for (int t = 1; t < n; t++) {
          double ang = a0 + sweep * t / n;
          add(out, new double[] {corner[0] + r * Math.cos(ang), corner[1] + r * Math.sin(ang)});
        }
      }
    }
    return out;
  }

  /** Whether the line turns from segment a to segment b towards the side it is moved to. */
  private static boolean inner(double[] a, double[] b, double by) {
    double turn = a[2] * b[3] - a[3] * b[2];
    return turn * by > 1e-12;
  }

  /** How far along moved segment a the moved segment b's line crosses it. */
  private static double cross(double[] a, double[] b) {
    double den = a[2] * b[3] - a[3] * b[2];
    if (Math.abs(den) < 1e-15) {
      return 0.0;
    }
    double ex = b[0] - a[0];
    double ey = b[1] - a[1];
    return (ex * b[3] - ey * b[2]) / den;
  }

  private static void add(List<double[]> out, double[] q) {
    if (out.isEmpty() || dist(q, out.get(out.size() - 1)) > 1e-9) {
      out.add(q);
    }
  }


  /** A pair not laid: the traces and vias of its leads to its ports go too, their connections open. */
  private static void dropLeads(
      RoutingResult r,
      Fat f,
      List<Integer> leadWires,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Map<Integer, List<List<double[]>>> drops,
      Map<Integer, Double> caps,
      List<Pad> vias,
      List<Integer> open) {
    if (f.leadNets().isEmpty()) {
      return;
    }
    for (int w : leadWires) {
      lines.remove(w);
      wireNet.remove(w);
      wireLayer.remove(w);
      drops.remove(w);
      caps.remove(w);
    }
    Set<Integer> real = Set.of(f.pair().p(), f.pair().n());
    vias.removeIf(v -> real.contains(v.netId) && r.vias.stream().anyMatch(o -> f.leadNets().contains(o.netId) && dist(o.centre(), v.centre()) < 1e-9));
    for (var e : r.connections.entrySet()) {
      if (f.leadNets().contains(e.getValue().netId) && e.getValue().parent == null && !open.contains(e.getKey())) {
        open.add(e.getKey());
      }
    }
    java.util.Collections.sort(open);
  }

  private static void markOpen(RoutingResult r, Fat f, List<Integer> open) {
    for (var e : r.connections.entrySet()) {
      if (e.getValue().netId == f.net() && e.getValue().parent == null && !open.contains(e.getKey())) {
        open.add(e.getKey());
      }
    }
    java.util.Collections.sort(open);
  }

  /**
   * A pair's wide route from one end to the other: its pieces in order, each running away from the
   * end the chain starts at, with their layers; the vias between them in order; whether it starts
   * at end b; and on which side of it the positive net runs: 1 left, -1 right, 0 where the two ends
   * disagree (the nets would cross).
   */
  record Chain(List<List<double[]>> lines, List<Integer> layers, List<Pad> vias, boolean reversed, int pLeft) {
    /** The unit normal to the left at the end of piece k, the way seen from {@code seen} mm before it. */
    double[] endNormal(int k, double seen) {
      List<double[]> l = lines.get(k);
      double[] e = l.get(l.size() - 1);
      return left(back(l, l.size() - 1, -1, seen), e);
    }

    /** The unit normal to the left at the start of piece k, the way seen from {@code seen} mm after it. */
    double[] startNormal(int k, double seen) {
      List<double[]> l = lines.get(k);
      return left(l.get(0), back(l, 0, 1, seen));
    }

    /**
     * The first point of {@code l} from {@code from} on (by {@code step}) at least {@code seen} mm from
     * it, or the last there is: where the drawn line ends in a short arc round its via (Relax), its
     * last segment may point any way (ETH_TRD3 on the mainboard: 1 um long, its two vias set along the
     * way and a side turned back).
     */
    private static double[] back(List<double[]> l, int from, int step, double seen) {
      double[] e = l.get(from);
      double[] q = l.get(from + step);
      for (int i = from + step; i >= 0 && i < l.size(); i += step) {
        q = l.get(i);
        if (dist(q, e) >= seen) {
          break;
        }
      }
      return q;
    }
  }

  static double[] left(double[] a, double[] b) {
    double dx = b[0] - a[0];
    double dy = b[1] - a[1];
    double len = Math.hypot(dx, dy);
    return len < 1e-12 ? new double[] {0, 0} : new double[] {-dy / len, dx / len};
  }

  /** The pieces of a pair's route put in order from end a (or b) to the other; null if they do not join up. */
  static Chain chain(Fat f, List<Integer> wires, Map<Integer, List<double[]>> polylines, Map<Integer, Integer> wireLayer, List<Pad> vias) {
    List<Integer> rest = new ArrayList<>(wires);
    rest.removeIf(w -> polylines.get(w).size() < 2);
    if (rest.isEmpty()) {
      return null;
    }
    // start at the piece with an end nearest the middle of end a
    double[] at = f.a().anchor();
    boolean reversed = false;
    double toA = Double.POSITIVE_INFINITY;
    double toB = Double.POSITIVE_INFINITY;
    for (int w : rest) {
      List<double[]> l = polylines.get(w);
      for (double[] q : List.of(l.get(0), l.get(l.size() - 1))) {
        toA = Math.min(toA, dist(q, f.a().anchor()));
        toB = Math.min(toB, dist(q, f.b().anchor()));
      }
    }
    if (toB < toA) {
      reversed = true;
      at = f.b().anchor();
    }
    List<List<double[]>> lines = new ArrayList<>();
    List<Integer> layers = new ArrayList<>();
    List<Pad> chainVias = new ArrayList<>();
    double tol = 1e-6;
    while (!rest.isEmpty()) {
      int pick = -1;
      boolean flip = false;
      double near = Double.POSITIVE_INFINITY;
      for (int w : rest) {
        List<double[]> l = polylines.get(w);
        double d0 = dist(l.get(0), at);
        double d1 = dist(l.get(l.size() - 1), at);
        if (Math.min(d0, d1) < near) {
          near = Math.min(d0, d1);
          pick = w;
          flip = d1 < d0;
        }
      }
      if (lines.isEmpty() ? near > 0.5 : near > tol + 1e-3) {
        return null;
      }
      List<double[]> l = new ArrayList<>(polylines.get(pick));
      if (flip) {
        java.util.Collections.reverse(l);
      }
      lines.add(l);
      layers.add(wireLayer.getOrDefault(pick, 0));
      rest.remove((Integer) pick);
      at = l.get(l.size() - 1);
      if (!rest.isEmpty()) {
        Pad via = null;
        double vd = Double.POSITIVE_INFINITY;
        for (Pad v : vias) {
          double d = dist(v.centre(), at);
          if (d < vd) {
            vd = d;
            via = v;
          }
        }
        if (via == null || vd > 1e-3) {
          return null;
        }
        chainVias.add(via);
      }
    }
    // which side P is on at each end: at the start, of the way out; at the end, of the way in
    End first = reversed ? f.b() : f.a();
    End last = reversed ? f.a() : f.b();
    List<double[]> all = new ArrayList<>();
    List<Integer> allLayers = new ArrayList<>(); // (each point's layer)
    for (int k = 0; k < lines.size(); k++) {
      all.addAll(lines.get(k));
      allLayers.addAll(java.util.Collections.nCopies(lines.get(k).size(), layers.get(k)));
    }
    int s0 = side(f, first, all, allLayers, true);
    List<double[]> back = new ArrayList<>(all);
    java.util.Collections.reverse(back);
    List<Integer> backLayers = new ArrayList<>(allLayers);
    java.util.Collections.reverse(backLayers);
    int s1 = side(f, last, back, backLayers, false);
    return new Chain(lines, layers, chainVias, reversed, s0 == s1 ? s0 : 0);
  }

  /**
   * mm from an end's anchor at which the route's first heading is taken ({@link #side}): past the
   * relaxed arcs of a few um a route can start with.
   */
  static final double START = 0.2;

  /**
   * A route that leaves its end forward (its first heading within this of the end's facing, the
   * cosine; {@code -Dwe.pairs.startTurn}, -0.5: 120 degrees, sideways included) and then swings back
   * behind the pads crossing their line at least a pitch beyond the outer pad goes round the end, P on
   * its outer side: not a crossing. Mainboard ETH_TRD1 at J1601 (2026-12-06): the route leaves
   * eastwards in front of the pads and swings south 3.7 mm beyond N's pad; its point 6 mm along lies
   * behind the pads. A turn round the end tighter than that still counts as arriving from behind.
   */
  static final double START_TURN = Double.parseDouble(System.getProperty("we.pairs.startTurn", "-0.5"));

  /** The first point of {@code pts} at least {@code d} mm from the first (the last point if none is). */
  private static double[] away(List<double[]> pts, double d) {
    double[] o = pts.get(0);
    for (int i = 0; i + 1 < pts.size(); i++) {
      double[] a = pts.get(i);
      double[] b = pts.get(i + 1);
      if (dist(o, b) >= d) {
        // (the point on a to b at d from o: |a + t (b - a) - o| = d, the larger root)
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double fx = a[0] - o[0];
        double fy = a[1] - o[1];
        double qa = dx * dx + dy * dy;
        double qb = 2 * (fx * dx + fy * dy);
        double qc = fx * fx + fy * fy - d * d;
        double disc = Math.max(0.0, qb * qb - 4 * qa * qc);
        double t = qa == 0 ? 1.0 : Math.min(1.0, Math.max(0.0, (-qb + Math.sqrt(disc)) / (2 * qa)));
        return new double[] {a[0] + dx * t, a[1] + dy * t};
      }
    }
    return pts.get(pts.size() - 1);
  }

  /** mm along the route from an end at which it is seen from which side it leaves the end. */
  private static double reach(End end) {
    return Math.max(1.0, 2.0 * dist(end.pAt(), end.nAt()) + dist(end.mid(), end.anchor()));
  }

  /** The point {@code at} mm along the points from their first (the last point if they are shorter). */
  private static double[] along(List<double[]> pts, double at) {
    double gone = 0.0;
    for (int i = 0; i + 1 < pts.size(); i++) {
      double d = dist(pts.get(i), pts.get(i + 1));
      if (gone + d >= at && d > 0) {
        double t = (at - gone) / d;
        double[] a = pts.get(i);
        double[] b = pts.get(i + 1);
        return new double[] {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
      }
      gone += d;
    }
    return pts.get(pts.size() - 1);
  }

  /**
   * On which side of the route ({@code pts}, from the end's anchor on) the positive net runs, as seen
   * at an end from the route's point {@link #reach} mm along: 1 left, -1 right, 0 if that point lies
   * on the line through the two pads. Leaving the end ({@code out}) to the side of the normal (P to
   * N turned a quarter to the left), P is on the left; arriving from that side, on the right. A route
   * that goes round the end ({@link #START_TURN}) counts as on the side it starts to.
   */
  private static int side(Fat f, End end, List<double[]> pts, List<Integer> layers, boolean out) {
    double[] q = along(pts, reach(end));
    double[] p = end.pAt();
    double[] n = end.nAt();
    double ux = n[0] - p[0];
    double uy = n[1] - p[1];
    double s = -uy * (q[0] - end.mid()[0]) + ux * (q[1] - end.mid()[1]); // (q - mid) . normal
    double[] fc = end.facing();
    double fn = -uy * fc[0] + ux * fc[1]; // (facing . normal: the facing is the normal or its opposite)
    if (Math.abs(fn) > 1e-9 && (s > 0) != (fn > 0) && round(f, end, pts, layers, q)) {
      return (fn > 0) == out ? 1 : -1;
    }
    if (Math.abs(s) < 1e-9) {
      return 0;
    }
    boolean normalSide = s > 0;
    return normalSide == out ? 1 : -1;
  }

  /**
   * Whether the route {@code pts} (from the end's anchor up to {@code q}) leaves the end forward and
   * first crosses the pads' line at least a pitch beyond the outer pad ({@link #START_TURN}).
   */
  private static boolean round(Fat f, End end, List<double[]> pts, List<Integer> layers, double[] q) {
    double[] o = end.anchor();
    double[] fc = end.facing();
    double[] t = away(pts, START);
    double tl = Math.hypot(t[0] - o[0], t[1] - o[1]) * Math.hypot(fc[0], fc[1]);
    if (tl <= 1e-9 || (fc[0] * (t[0] - o[0]) + fc[1] * (t[1] - o[1])) / tl <= START_TURN) {
      return false;
    }
    double[] m = end.mid();
    double[] p = end.pAt();
    double[] n = end.nAt();
    double pitch = dist(p, n);
    double ux = (n[0] - p[0]) / pitch;
    double uy = (n[1] - p[1]) / pitch;
    double fl = Math.hypot(fc[0], fc[1]);
    double gone = 0.0;
    double most = reach(end);
    for (int i = 0; i + 1 < pts.size() && gone <= most; i++) {
      double[] a = pts.get(i);
      double[] b = pts.get(i + 1);
      double da = (fc[0] * (a[0] - m[0]) + fc[1] * (a[1] - m[1])) / fl; // (in front of the pads' line)
      double db = (fc[0] * (b[0] - m[0]) + fc[1] * (b[1] - m[1])) / fl;
      if (da > 0 && db <= 0) {
        double k = da / (da - db);
        double cx = a[0] + (b[0] - a[0]) * k - m[0];
        double cy = a[1] + (b[1] - a[1]) * k - m[1];
        if (NECK) {
          // (beyond the pads by the pair's clearance and its copper there, however near: a route
          // narrowed in a neck goes round its end closer than a pitch beyond the outer pad; the
          // magjack J1601, 2.03 mm pitch, 1.0 mm beyond. The side nearer the pads is checked here
          // only: the wide net owns both pads, so the routing kept it no clearance from them, and
          // the last check leaves a pair's own pads out)
          double out = pitch / 2.0;
          for (Pad pad : List.of(end.p(), end.n())) {
            for (Coordinate c : pad.shape.getCoordinates()) {
              out = Math.max(out, Math.abs((c.x - m[0]) * ux + (c.y - m[1]) * uy));
            }
          }
          // (the copper and the clearance where it crosses: a neck's in its core, the pair's elsewhere,
          // the band from the area's edge to the core too, where the sides are not yet in)
          Neck nk = neckAt(f, new double[] {cx + m[0], cy + m[1]}, layers.get(i), true);
          double wide = nk == null ? 2.0 * f.half() + f.width() : 2.0 * nk.half() + nk.width();
          double gap = nk == null ? f.clearance() : nk.gap();
          return Math.abs(cx * ux + cy * uy) - wide / 2.0 >= out + gap - 1e-6;
        }
        return Math.abs(cx * ux + cy * uy) >= 1.5 * pitch; // (half the pitch to the outer pad, then a pitch)
      }
      gone += dist(a, b);
    }
    return false;
  }

  private static double dist(double[] a, double[] b) {
    return Math.hypot(a[0] - b[0], a[1] - b[1]);
  }



  /** The pads and vias of {@code net}. */
  static List<Pad> ownCopper(int net, List<Pad> pads, List<Pad> vias) {
    List<Pad> out = new ArrayList<>();
    for (Pad p : pads) {
      if (p.netId == net) {
        out.add(p);
      }
    }
    for (Pad v : vias) {
      if (v.netId == net) {
        out.add(v);
      }
    }
    return out;
  }

  private static String pts(List<double[]> l) {
    StringBuilder sb = new StringBuilder("[");
    for (double[] q : l) {
      sb.append(String.format(java.util.Locale.ROOT, "(%.3f,%.3f)", q[0], q[1]));
    }
    return sb.append(']').toString();
  }
}
