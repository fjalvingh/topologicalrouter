package to.etc.weaveengine.util;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Pattern;

/** Numbers as the readers, writers and notes handle them: parsing, formatting, rounding. */
public final class Num {
  private Num() {}

  /** A plain decimal number: digits, an optional point and fraction, an optional exponent. */
  private static final Pattern NUMBER =
      Pattern.compile("[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");

  /** Whether {@code text} (trimmed) is a plain decimal number. */
  public static boolean isNumber(String text) {
    return text != null && NUMBER.matcher(text.strip()).matches();
  }

  /**
   * The value of a plain decimal number (trimmed). Anything else, hexadecimal floats and Java's
   * type suffixes included, is a NumberFormatException.
   */
  public static double parse(String text) {
    String s = text.strip();
    if (!NUMBER.matcher(s).matches()) {
      throw new NumberFormatException("not a number: '" + text + "'");
    }
    return Double.parseDouble(s);
  }

  /** {@link #parse(String)} of an s-expression atom; a list is not a number either. */
  public static double parse(Object atom) {
    if (atom instanceof String s) {
      return parse(s);
    }
    throw new NumberFormatException("not a number: " + (atom == null ? "nothing" : "a list"));
  }

  /**
   * C's {@code %g}: six significant digits, trailing zeros dropped, exponent form only for very
   * large or very small values. For millimetres in notes and messages: "0.2", "1.5e-05".
   */
  public static String g(double v) {
    if (Double.isNaN(v)) {
      return "nan";
    }
    if (Double.isInfinite(v)) {
      return v > 0 ? "inf" : "-inf";
    }
    boolean negative = v < 0 || (v == 0.0 && 1.0 / v < 0);
    if (v == 0.0) {
      return negative ? "-0" : "0";
    }
    BigDecimal bd = new BigDecimal(Math.abs(v)).round(new MathContext(6, RoundingMode.HALF_EVEN));
    int exp = bd.precision() - bd.scale() - 1;
    String out;
    if (exp >= -4 && exp < 6) {
      out = bd.setScale(Math.max(0, 5 - exp), RoundingMode.HALF_EVEN).toPlainString();
      if (out.indexOf('.') >= 0) {
        out = out.replaceAll("0+$", "");
        if (out.endsWith(".")) {
          out = out.substring(0, out.length() - 1);
        }
      }
    } else {
      String digits = bd.unscaledValue().toString().replaceAll("0+$", "");
      out = digits.substring(0, 1) + (digits.length() > 1 ? "." + digits.substring(1) : "");
      out += (exp < 0 ? "e-" : "e+") + (Math.abs(exp) < 10 ? "0" : "") + Math.abs(exp);
    }
    return negative ? "-" + out : out;
  }

  /** {@code v} with {@code digits} decimals ({@code %.Nf}). */
  public static String fixed(double v, int digits) {
    return String.format(Locale.ROOT, "%." + digits + "f", v);
  }

  /** {@code v} rounded to {@code digits} decimals (halves to even), for keys and comparisons. */
  public static double round(double v, int digits) {
    if (Double.isNaN(v) || Double.isInfinite(v)) {
      return v;
    }
    double p = POWERS[digits];
    return Math.rint(v * p) / p;
  }

  private static final double[] POWERS = {
    1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15
  };

  /** The nearest long (halves to even). */
  public static long roundToLong(double v) {
    return (long) Math.rint(v);
  }

  /** {@code a} modulo {@code b} with the sign of {@code b}, for angles: {@code floorMod} of doubles. */
  public static double floorMod(double a, double b) {
    double m = a % b;
    if (m != 0.0) {
      if ((b < 0) != (m < 0)) {
        m += b;
      }
    } else {
      m = Math.copySign(0.0, b);
    }
    return m;
  }
}
