package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import to.etc.rr.board.Board;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.Num;

/**
 * What the board's differential pairs ask against the room among the pads they start at, before any
 * routing: a pair that starts among the balls of an array and is wider, with its clearance, than
 * two balls stand apart passes between none of them. It then leaves the array only from its outer
 * rows or through vias, and on a dense array most such pairs are not laid at all. The cause is as
 * often the input as the board: a net class that asks pairs wider than the board is meant to be made
 * with (Glasgow: the class 0.2 mm wide with a gap of 0.25, 0.85 mm with the clearance, where its
 * designers laid them 0.09 wide with a gap of 0.1 between balls 0.48 mm apart). Said with the
 * board's rules, where it costs a second, not after a routing of hours.
 */
public final class PairFit {
  private PairFit() {}

  /** A part's pads from this many on can be an array. */
  static final int ARRAY_PADS = 9;

  /** A pad with this many pads of its part within 1.6 of its nearest one's distance stands among them (a ball of a grid not at a corner). */
  static final int AMONG = 5;

  /**
   * The pairs that start among the pads of {@code part} and do not pass between two of them.
   *
   * @param room the least copper of the part stands from a pad of these pairs, mm
   * @param asks what the widest of these pairs takes there with its clearance on both sides, the margin in it
   * @param width of each trace of that pair there
   * @param gap between its two traces, as the input says it
   * @param clearance it keeps from the pads, as the input says it
   * @param margin the routing margin, which is in {@code asks} three times
   */
  public record Tight(String part, List<String> pairs, double room, double asks, double width, double gap, double clearance, double margin) {
    /** Whether the pair is wider than the room as the input asks it, with no margin at all. */
    public boolean tooWide() {
      return asks - 3.0 * margin > room + 1e-6;
    }
  }

  /** The part of a pad by its name ({@code U8-L1}: U8), or null. */
  static String partOf(Pad p) {
    int dash = p.name == null ? -1 : p.name.lastIndexOf('-');
    return dash <= 0 ? null : p.name.substring(0, dash);
  }

  /** The parts among whose pads pairs start that do not pass between them, in the order of the pairs. */
  public static List<Tight> tight(Board board) {
    Rules rules = board.rules;
    Map<String, List<Pad>> byPart = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      String part = partOf(p);
      if (part != null && !p.isVia && p.boneOf < 0) {
        byPart.computeIfAbsent(part, k -> new ArrayList<>()).add(p);
      }
    }
    Map<String, Tight> out = new LinkedHashMap<>();
    for (Pair pair : board.pairs) {
      for (Pad q : board.pads) {
        if ((q.netId != pair.p() && q.netId != pair.n()) || q.isVia || q.boneOf >= 0) {
          continue;
        }
        String part = partOf(q);
        List<Pad> others = part == null ? null : byPart.get(part);
        if (others == null || others.size() < ARRAY_PADS) {
          continue;
        }
        double[] c = q.centre();
        double nearest = Double.POSITIVE_INFINITY;
        for (Pad o : others) {
          if (o != q && shares(board, o, q)) {
            nearest = Math.min(nearest, Geo.hypot(o.centre()[0] - c[0], o.centre()[1] - c[1]));
          }
        }
        int among = 0;
        double room = Double.POSITIVE_INFINITY;
        for (Pad o : others) {
          if (o == q || !shares(board, o, q) || Geo.hypot(o.centre()[0] - c[0], o.centre()[1] - c[1]) > 1.6 * nearest) {
            continue;
          }
          among++;
          if (o.netId != pair.p() && o.netId != pair.n()) {
            room = Math.min(room, q.shape.distance(o.shape));
          }
        }
        if (among < AMONG || Double.isInfinite(room)) {
          continue;
        }
        double[] a = asks(rules, pair, q, board.layers.size());
        if (a[0] <= room + 1e-9) {
          continue;
        }
        Tight was = out.get(part);
        List<String> names = was == null ? new ArrayList<>() : new ArrayList<>(was.pairs());
        if (!names.contains(pair.name())) {
          names.add(pair.name());
        }
        boolean wider = was == null || a[0] > was.asks();
        out.put(
            part,
            new Tight(
                part,
                names,
                was == null ? room : Math.min(room, was.room()),
                wider ? a[0] : was.asks(),
                wider ? a[1] : was.width(),
                wider ? a[2] : was.gap(),
                wider ? a[3] : was.clearance(),
                rules.margin));
      }
    }
    return new ArrayList<>(out.values());
  }

  private static boolean shares(Board board, Pad a, Pad b) {
    for (int l = 0; l < board.layers.size(); l++) {
      if (a.on(l) && b.on(l)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The least a pair takes at the pad {@code q}, with its clearance on both sides: {total, the
   * width of a trace, the gap, the clearance}, the last two as the input says them (the margin, which
   * the total holds three times, not in them). Its class's size, or that of a rule area the pad
   * lies in where a rule sets the pair another gap there ({@link Pair#areaGap}).
   */
  static double[] asks(Rules rules, Pair pair, Pad q, int layers) {
    double m = rules.margin;
    double width = Math.max(rules.drawn(pair.p()), rules.drawn(pair.n()));
    if (!Double.isNaN(pair.width())) {
      width = Math.max(width, pair.width());
    }
    double between = rules.between(pair.p(), pair.n());
    double gap = Double.isNaN(pair.gap()) ? between : Math.max(between, pair.gap() + m);
    double[] best = {2.0 * width + gap + 2.0 * between, width, gap - m, between - m};
    Locals l = rules.locals;
    if (l == null || !rules.local() || pair.areaGap().isEmpty()) {
      return best;
    }
    double[] c = q.centre();
    for (var e : pair.areaGap().entrySet()) {
      for (int bit = 0; bit < l.areas.size() && bit < 62; bit++) {
        Locals.Area a = l.areas.get(bit);
        if (!a.name.equals(e.getKey()) || !a.shape.covers(Geo.point(c[0], c[1]))) {
          continue;
        }
        int layer = -1;
        for (int i = 0; i < layers && layer < 0; i++) {
          if (q.on(i) && (a.layers == null || a.layers.isEmpty() || a.layers.contains(i))) {
            layer = i;
          }
        }
        if (layer < 0) {
          continue;
        }
        long mask = 1L << bit;
        double w = Math.min(width, Math.max(rules.drawnIn(pair.p(), layer, mask), rules.drawnIn(pair.n(), layer, mask)));
        double cl = rules.pair(Rules.track(pair.p(), layer, mask), Rules.track(pair.n(), layer, mask));
        double g = Math.max(cl, e.getValue() + m);
        double total = 2.0 * w + g + 2.0 * cl;
        if (total < best[0]) {
          best = new double[] {total, w, g - m, cl - m};
        }
      }
    }
    return best;
  }

  /** What to say of each such part, for where the board's rules are said. */
  public static List<String> notes(Board board) {
    List<String> out = new ArrayList<>();
    for (Tight t : tight(board)) {
      int k = t.pairs().size();
      String who = k == 1 ? "the pair " + t.pairs().get(0) + " starts" : k + " pairs start";
      String size = "traces of " + Num.g(t.width()) + ", a gap of " + Num.g(t.gap()) + ", a clearance of " + Num.g(t.clearance()) + " on each side";
      if (t.tooWide()) {
        out.add(
            "WARNING: " + who + " among the pads of " + t.part() + ", which stand " + Num.fixed(t.room(), 3) + " mm apart, and a pair with its clearance is "
                + Num.fixed(t.asks() - 3.0 * t.margin(), 3) + " mm wide (" + size + "): none passes between two of those pads. Such a pair leaves "
                + t.part() + " only from its outer rows or through vias, and may find no way at all. If the board is to be made with narrower pairs, give that size:"
                + " the net class's pair width and gap, or --pair WIDTH GAP");
      } else {
        out.add(
            who + " among the pads of " + t.part() + ", which stand " + Num.fixed(t.room(), 3) + " mm apart, and a pair with its clearance takes "
                + Num.fixed(t.asks() - 3.0 * t.margin(), 3) + " mm (" + size + "): with the margin of " + Num.g(t.margin())
                + " mm the router keeps on every clearance it does not pass between two of those pads. They leave " + t.part()
                + " from its outer rows or through vias");
      }
    }
    return out;
  }
}
