package to.etc.weaveengine.util;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Python's {@code json.dumps}: the same text for the same values, so a file written by one is the
 * file the other writes ({@code settings.json}, {@code timings.json}) and a digest of it is the
 * same ({@code progress.Timings.key}). Floats as {@code repr} gives them ({@code 0.01}, {@code
 * 1e-05}, {@code 1.0}), ints as ints, {@code true}/{@code false}/{@code null}, strings with
 * non-ASCII escaped ({@code ensure_ascii}).
 */
public final class PyJson {
  private PyJson() {}

  /** {@code json.dumps(value)}: separators ", " and ": " on one line. */
  public static String dumps(Object value) {
    return dumps(value, null, false);
  }

  /**
   * {@code json.dumps(value, indent=indent, sort_keys=sortKeys)}; {@code indent} null: on one line.
   */
  public static String dumps(Object value, Integer indent, boolean sortKeys) {
    StringBuilder out = new StringBuilder();
    write(out, value, indent, sortKeys, 0);
    return out.toString();
  }

  private static void newline(StringBuilder out, Integer indent, int level) {
    out.append('\n');
    out.append(" ".repeat(indent * level));
  }

  private static void write(StringBuilder out, Object v, Integer indent, boolean sort, int level) {
    if (v == null) {
      out.append("null");
    } else if (v instanceof Boolean b) {
      out.append(b ? "true" : "false");
    } else if (v instanceof Double || v instanceof Float) {
      out.append(repr(((Number) v).doubleValue()));
    } else if (v instanceof Number n) {
      out.append(n.longValue());
    } else if (v instanceof CharSequence s) {
      string(out, s.toString());
    } else if (v instanceof Map<?, ?> m) {
      Map<?, ?> items = m;
      if (sort) {
        Map<String, Object> sorted = new TreeMap<>();
        for (var e : m.entrySet()) {
          sorted.put(String.valueOf(e.getKey()), e.getValue());
        }
        items = sorted;
      }
      if (items.isEmpty()) {
        out.append("{}");
        return;
      }
      out.append('{');
      boolean first = true;
      for (var e : items.entrySet()) {
        if (!first) {
          out.append(indent == null ? ", " : ",");
        }
        first = false;
        if (indent != null) {
          newline(out, indent, level + 1);
        }
        string(out, String.valueOf(e.getKey()));
        out.append(": ");
        write(out, e.getValue(), indent, sort, level + 1);
      }
      if (indent != null) {
        newline(out, indent, level);
      }
      out.append('}');
    } else if (v instanceof Collection<?> || v instanceof Object[]) {
      List<Object> items =
          v instanceof Collection<?> c ? new ArrayList<>(c) : List.of((Object[]) v);
      if (items.isEmpty()) {
        out.append("[]");
        return;
      }
      out.append('[');
      boolean first = true;
      for (Object x : items) {
        if (!first) {
          out.append(indent == null ? ", " : ",");
        }
        first = false;
        if (indent != null) {
          newline(out, indent, level + 1);
        }
        write(out, x, indent, sort, level + 1);
      }
      if (indent != null) {
        newline(out, indent, level);
      }
      out.append(']');
    } else {
      string(out, v.toString()); // (default=str)
    }
  }

  private static void string(StringBuilder out, String s) {
    out.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        default -> {
          if (c < 0x20 || c > 0x7e) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    out.append('"');
  }

  /**
   * Python's {@code repr} of a float: the shortest digits that read back as it (as Java's {@code
   * Double.toString} gives them), written plainly for exponents from -4 up to 15 and with an
   * exponent otherwise ({@code 1e-05}, {@code 1e+16}); {@code NaN} and {@code Infinity} as {@code
   * json} writes them.
   */
  public static String repr(double v) {
    if (Double.isNaN(v)) {
      return "NaN";
    }
    if (Double.isInfinite(v)) {
      return v > 0 ? "Infinity" : "-Infinity";
    }
    if (v == 0.0) {
      return 1.0 / v < 0 ? "-0.0" : "0.0";
    }
    BigDecimal d = new BigDecimal(Double.toString(Math.abs(v))).stripTrailingZeros();
    String digits = d.unscaledValue().toString();
    int exp = digits.length() - 1 - d.scale(); // the exponent of the first digit
    String out;
    if (exp >= -4 && exp < 16) {
      out = d.toPlainString();
      if (out.indexOf('.') < 0) {
        out += ".0";
      }
    } else {
      out = digits.substring(0, 1) + (digits.length() > 1 ? "." + digits.substring(1) : "");
      out += (exp < 0 ? "e-" : "e+") + (Math.abs(exp) < 10 ? "0" : "") + Math.abs(exp);
    }
    return v < 0 ? "-" + out : out;
  }
}
