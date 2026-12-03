package to.etc.rr.board;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A differential pair: two nets that carry one signal. They are known by their names, as KiCad
 * knows them: the names differ only in a trailing {@code _P}/{@code _N} or {@code +}/{@code -}
 * (case as written). A net with no partner is no pair.
 *
 * <p>What the input says of how a pair is to be drawn is here too, in mm as written (the routing
 * margin not in it) and NaN where it says nothing. A DSN gives the names only; the gap, the width
 * and the skew limit come from the KiCad project and custom rules beside it ({@code io.Kicad}).
 *
 * <p>The router does not route a pair as one yet: its two nets are routed as any two are, and what
 * became of them is reported after the routing ({@code plan.Pairs}).
 *
 * @param name the name the two share, without the ending
 * @param p the net of the positive side ({@code _P}, {@code +})
 * @param n the net of the negative side ({@code _N}, {@code -})
 * @param gap between the two traces where they run as a pair
 * @param width of each trace where they run as a pair
 * @param skew the most the lengths of the two nets may differ
 * @param areaGap rule area (by name) -> the gap inside it, where a rule sets another there (the
 *     neck-down at fine-pitch pins), in the order the rules name them
 */
public record Pair(
    String name, int p, int n, double gap, double width, double skew, Map<String, Double> areaGap) {
  /** The endings of the two names of a pair: positive, negative. */
  static final String[][] ENDINGS = {{"_P", "_N"}, {"+", "-"}};

  /**
   * mm: the skew limit of a pair whose input gives none: the stricter of the omnibone mainboard's
   * two (PCIe 0.13, Ethernet 0.15; the user, 2026-12-03). Taken with a warning.
   */
  public static final double DEFAULT_SKEW = 0.13;

  /** The most the lengths of the two nets may differ: the input's limit, else {@link #DEFAULT_SKEW}. */
  public double skewLimit() {
    return Double.isNaN(skew) ? DEFAULT_SKEW : skew;
  }

  /** Whether the input gives no skew limit, so that {@link #DEFAULT_SKEW} stands for it. */
  public boolean skewDefault() {
    return Double.isNaN(skew);
  }

  /** A pair of which only the names are known. */
  public Pair(String name, int p, int n) {
    this(name, p, n, Double.NaN, Double.NaN, Double.NaN, Map.of());
  }

  /**
   * The pairs among these nets (id -> name), in the order their positive nets appear. A name that
   * is nothing but an ending is no pair's.
   */
  public static List<Pair> named(Map<Integer, String> names) {
    Map<String, Integer> ids = new HashMap<>();
    for (var e : names.entrySet()) {
      ids.putIfAbsent(e.getValue(), e.getKey());
    }
    List<Pair> out = new ArrayList<>();
    for (var e : names.entrySet()) {
      String name = e.getValue();
      for (String[] ending : ENDINGS) {
        if (!name.endsWith(ending[0]) || name.length() == ending[0].length()) {
          continue;
        }
        String base = name.substring(0, name.length() - ending[0].length());
        Integer other = ids.get(base + ending[1]);
        if (other != null && ids.get(name).equals(e.getKey())) {
          out.add(new Pair(base, e.getKey(), other));
        }
        break;
      }
    }
    return out;
  }
}
