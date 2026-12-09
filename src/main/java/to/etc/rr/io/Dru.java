package to.etc.rr.io;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import to.etc.rr.util.Num;

/**
 * KiCad's custom design rules (a {@code .kicad_dru} file): the rules as written, and the part of
 * their condition language the router understands.
 *
 * <p>A rule is {@code (rule "name" (layer ...) (condition "...") (constraint kind (min v) (opt v)
 * (max v)) (severity ...))}. Of the constraints only {@code clearance} and {@code track_width}
 * concern the routing; {@code diff_pair_gap} and {@code skew} are read for the differential pairs
 * ({@code board.Pair}), which are reported on and not yet routed as pairs; the others (lengths,
 * hole sizes) are left to KiCad's own check. A value needs its unit, as KiCad reads it: without one
 * the constraint does nothing.
 *
 * <p>The conditions understood are {@code &&}, {@code ||}, {@code !} and brackets over
 * {@code A}/{@code B}{@code .intersectsArea('name')}, {@code .enclosedByArea}, {@code
 * .intersectsCourtyard('ref')} (also its Front and Back forms, and the older {@code inside...}
 * names), {@code .hasNetclass('class')}, and comparisons {@code ==}/{@code !=} of {@code .Type},
 * {@code .NetClass}, {@code .NetName} and {@code .Layer} with a string (wildcards {@code *} and
 * {@code ?}, case ignored). A rule whose condition uses anything else is not used, and said so.
 */
public final class Dru {
  private Dru() {}

  /**
   * One rule as written: its layers (null: every one), condition ("" for none) and constraints.
   * {@code flags}: the words a constraint has besides its values, each as {@code kind word} ({@code
   * skew within_diff_pairs}).
   */
  public record Rule(
      String name,
      List<String> layers,
      String condition,
      Map<String, Limits> constraints,
      String severity,
      List<String> unitless,
      List<String> flags) {}

  /** A constraint's values in mm (NaN: not given). */
  public record Limits(double min, double opt, double max) {}

  /** The rules of a {@code .kicad_dru} text, in file order. */
  public static List<Rule> parse(String text) {
    StringBuilder kept = new StringBuilder("(dru\n");
    for (String line : text.split("\n", -1)) {
      if (!line.strip().startsWith("#")) {
        kept.append(line).append('\n');
      }
    }
    kept.append(")\n");
    List<Object> root = Dsn.parseSexpr(kept.toString());
    List<Rule> out = new ArrayList<>();
    for (Object o : root.subList(1, root.size())) {
      if (!(o instanceof List<?> l) || l.isEmpty() || !"rule".equals(l.get(0))) {
        continue;
      }
      List<Object> item = Dsn.asList(l);
      String name = item.size() > 1 && item.get(1) instanceof String s ? s : "";
      List<String> layers = null;
      String condition = "";
      String severity = "";
      Map<String, Limits> constraints = new LinkedHashMap<>();
      List<String> unitless = new ArrayList<>();
      List<String> flags = new ArrayList<>();
      for (Object x : item.subList(Math.min(2, item.size()), item.size())) {
        if (!(x instanceof List<?> xl) || xl.isEmpty()) {
          continue;
        }
        List<Object> node = Dsn.asList(xl);
        String head = Dsn.str(node.get(0));
        switch (head) {
          case "layer" -> {
            layers = new ArrayList<>();
            for (Object v : node.subList(1, node.size())) {
              if (v instanceof String s) {
                layers.add(s);
              }
            }
          }
          case "condition" -> condition = node.size() > 1 ? Dsn.str(node.get(1)) : "";
          case "severity" -> severity = node.size() > 1 ? Dsn.str(node.get(1)) : "";
          case "constraint" -> {
            if (node.size() < 2) {
              break;
            }
            String kind = Dsn.str(node.get(1));
            double[] v = {Double.NaN, Double.NaN, Double.NaN};
            for (Object y : node.subList(2, node.size())) {
              if (y instanceof List<?> yl && yl.size() > 1) {
                int at =
                    switch (Dsn.str(yl.get(0))) {
                      case "min" -> 0;
                      case "opt" -> 1;
                      case "max" -> 2;
                      default -> -1;
                    };
                if (at >= 0) {
                  double mm = millimetres(Dsn.str(yl.get(1)));
                  if (Double.isNaN(mm)) {
                    unitless.add(kind + " " + yl.get(0) + " " + yl.get(1));
                  }
                  v[at] = mm;
                }
              } else if (y instanceof List<?> yl
                  && yl.size() == 1
                  && yl.get(0) instanceof String word) {
                flags.add(kind + " " + word);
              }
            }
            constraints.put(kind, new Limits(v[0], v[1], v[2]));
          }
          default -> {}
        }
      }
      out.add(new Rule(name, layers, condition, constraints, severity, unitless, flags));
    }
    return out;
  }

  /** A length with its unit in mm; NaN without a unit (KiCad then ignores it) or not a length. */
  static double millimetres(String text) {
    String t = text.strip().toLowerCase(Locale.ROOT);
    String[][] units = {{"mm", "1"}, {"um", "0.001"}, {"mil", "0.0254"}, {"in", "25.4"}};
    for (String[] u : units) {
      if (t.endsWith(u[0])) {
        String number = t.substring(0, t.length() - u[0].length()).strip();
        try {
          return Num.parse(number) * Double.parseDouble(u[1]);
        } catch (RuntimeException e) {
          return Double.NaN;
        }
      }
    }
    return Double.NaN;
  }

  // -- conditions ------------------------------------------------------------------------

  /** A parsed condition. */
  public sealed interface Expr permits And, Or, Not, Call, Compare, Literal {}

  public record And(Expr left, Expr right) implements Expr {}

  public record Or(Expr left, Expr right) implements Expr {}

  public record Not(Expr inner) implements Expr {}

  /** {@code A.intersectsArea('name')}: side 'A' or 'B', the function (as written), its argument. */
  public record Call(char side, String function, String argument) implements Expr {}

  /** {@code A.Type == 'Track'}: side, property, equal (else not equal), the value. */
  public record Compare(char side, String property, boolean equal, String value) implements Expr {}

  public record Literal(boolean value) implements Expr {}

  /** The functions understood (lower case) -> what they test. */
  public static final Map<String, String> FUNCTIONS =
      Map.ofEntries(
          Map.entry("intersectsarea", "area"),
          Map.entry("insidearea", "area"),
          Map.entry("enclosedbyarea", "enclosed"),
          Map.entry("intersectscourtyard", "courtyard"),
          Map.entry("insidecourtyard", "courtyard"),
          Map.entry("intersectsfrontcourtyard", "front"),
          Map.entry("insidefrontcourtyard", "front"),
          Map.entry("intersectsbackcourtyard", "back"),
          Map.entry("insidebackcourtyard", "back"),
          Map.entry("hasnetclass", "class"));

  /** The properties understood (lower case). */
  public static final List<String> PROPERTIES = List.of("type", "netclass", "netname", "layer");

  /**
   * The condition {@code text} ("" is always true). Throws IllegalArgumentException, saying what,
   * for one it does not understand.
   */
  public static Expr parseCondition(String text) {
    if (text.isBlank()) {
      return new Literal(true);
    }
    Parser p = new Parser(text);
    Expr e = p.or();
    p.skip();
    if (p.at < text.length()) {
      throw new IllegalArgumentException("not understood from '" + text.substring(p.at) + "'");
    }
    return e;
  }

  private static final class Parser {
    final String s;
    int at;

    Parser(String s) {
      this.s = s;
    }

    void skip() {
      while (at < s.length() && Character.isWhitespace(s.charAt(at))) {
        at++;
      }
    }

    boolean eat(String token) {
      skip();
      if (s.startsWith(token, at)) {
        at += token.length();
        return true;
      }
      return false;
    }

    Expr or() {
      Expr e = and();
      while (eat("||")) {
        e = new Or(e, and());
      }
      return e;
    }

    Expr and() {
      Expr e = unary();
      while (eat("&&")) {
        e = new And(e, unary());
      }
      return e;
    }

    Expr unary() {
      skip();
      if (s.startsWith("!=", at)) {
        throw new IllegalArgumentException("'!=' without a left side");
      }
      if (eat("!")) {
        return new Not(unary());
      }
      if (eat("(")) {
        Expr e = or();
        if (!eat(")")) {
          throw new IllegalArgumentException("a '(' is not closed");
        }
        return e;
      }
      return term();
    }

    String word() {
      skip();
      int start = at;
      while (at < s.length() && (Character.isLetterOrDigit(s.charAt(at)) || s.charAt(at) == '_')) {
        at++;
      }
      return s.substring(start, at);
    }

    String string() {
      skip();
      if (at >= s.length() || (s.charAt(at) != '\'' && s.charAt(at) != '"')) {
        throw new IllegalArgumentException("a string was expected at '" + s.substring(at) + "'");
      }
      char q = s.charAt(at);
      int end = s.indexOf(q, at + 1);
      if (end < 0) {
        throw new IllegalArgumentException("a string is not closed");
      }
      String v = s.substring(at + 1, end);
      at = end + 1;
      return v;
    }

    Expr term() {
      String first = word();
      if (first.equalsIgnoreCase("true") || first.equalsIgnoreCase("false")) {
        return new Literal(first.equalsIgnoreCase("true"));
      }
      if (!(first.equals("A") || first.equals("B")) || !eat(".")) {
        throw new IllegalArgumentException("not understood: '" + first + "'");
      }
      char side = first.charAt(0);
      String name = word();
      String lower = name.toLowerCase(Locale.ROOT);
      if (eat("(")) {
        if (!FUNCTIONS.containsKey(lower)) {
          throw new IllegalArgumentException("the function " + name + "() is not supported");
        }
        String arg = string();
        if (!eat(")")) {
          throw new IllegalArgumentException(name + "( takes one argument");
        }
        return new Call(side, name, arg);
      }
      if (!PROPERTIES.contains(lower)) {
        throw new IllegalArgumentException("the property " + name + " is not supported");
      }
      boolean equal;
      if (eat("==")) {
        equal = true;
      } else if (eat("!=")) {
        equal = false;
      } else {
        throw new IllegalArgumentException(name + " needs == or != and a value");
      }
      return new Compare(side, name, equal, string());
    }
  }

  /**
   * Whether a net of class {@code named} has the class {@code pattern} ({@code hasNetclass}): a net
   * of several classes carries them as one name joined by commas ("Power,Default"), and has each
   * of them.
   */
  public static boolean hasClass(String pattern, String named) {
    if (matches(pattern, named)) {
      return true;
    }
    if (named.indexOf(',') >= 0) {
      for (String part : named.split(",")) {
        if (matches(pattern, part.strip())) {
          return true;
        }
      }
    }
    return false;
  }

  /** {@code value} matches {@code pattern} ({@code *} any run, {@code ?} one character), case ignored. */
  public static boolean matches(String pattern, String value) {
    String p = pattern.toLowerCase(Locale.ROOT);
    String v = value.toLowerCase(Locale.ROOT);
    int pi = 0;
    int vi = 0;
    int star = -1;
    int mark = 0;
    while (vi < v.length()) {
      if (pi < p.length() && (p.charAt(pi) == '?' || p.charAt(pi) == v.charAt(vi))) {
        pi++;
        vi++;
      } else if (pi < p.length() && p.charAt(pi) == '*') {
        star = pi++;
        mark = vi;
      } else if (star >= 0) {
        pi = star + 1;
        vi = ++mark;
      } else {
        return false;
      }
    }
    while (pi < p.length() && p.charAt(pi) == '*') {
      pi++;
    }
    return pi == p.length();
  }
}
