package to.etc.weaveengine.io;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * What the readers and writers take from Python itself rather than from WeaveEngine: {@code
 * float(text)}, {@code str.isspace}, {@code str.strip}, the {@code :g} and {@code :.4f} formats,
 * {@code round(x, n)}, float {@code %}, a correctly rounded {@code math.atan2}, and reading a text
 * file as {@code open(path, encoding="utf-8", errors="replace")} does. Each behaves as the Python
 * does, so that the same file reads the same and the same numbers are written the same.
 */
public final class Py {
  private Py() {}

  /** Python's grammar for ``float(text)`` (after stripping), less infinity and nan. */
  private static final Pattern FLOAT =
      Pattern.compile(
          "[+-]?(?:[0-9](?:_?[0-9])*(?:\\.(?:[0-9](?:_?[0-9])*)?)?|\\.[0-9](?:_?[0-9])*)"
              + "(?:[eE][+-]?[0-9](?:_?[0-9])*)?");

  /** ``float(text)``; a text that is not a number throws NumberFormatException (ValueError). */
  public static double parseFloat(String text) {
    String s = strip(text);
    String low = s.toLowerCase(java.util.Locale.ROOT);
    String sign = "";
    if (low.startsWith("+") || low.startsWith("-")) {
      sign = low.substring(0, 1);
      low = low.substring(1);
    }
    if (low.equals("inf") || low.equals("infinity")) {
      return sign.equals("-") ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
    }
    if (low.equals("nan")) {
      return Double.NaN;
    }
    if (!FLOAT.matcher(s).matches()) {
      throw new NumberFormatException("could not convert string to float: '" + text + "'");
    }
    return Double.parseDouble(s.replace("_", ""));
  }

  /** {@code float(o)} of an s-expression atom: a list is a TypeError (ClassCastException). */
  public static double parseFloat(Object atom) {
    if (atom instanceof String s) {
      return parseFloat(s);
    }
    throw new ClassCastException(
        "float() argument must be a string or a real number, not '" + typeName(atom) + "'");
  }

  /** Whether {@code float(text)} would succeed. */
  public static boolean isFloat(String text) {
    try {
      parseFloat(text);
      return true;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  static String typeName(Object o) {
    return o == null ? "NoneType" : o instanceof String ? "str" : "list";
  }

  /** ``str.isspace`` of one character. */
  public static boolean isSpace(char c) {
    return switch (c) {
      case '\t', '\n', 0x0b, 0x0c, '\r', 0x1c, 0x1d, 0x1e, 0x1f, ' ', 0x85, 0xa0, 0x1680 -> true;
      case 0x2028, 0x2029, 0x202f, 0x205f, 0x3000 -> true;
      default -> c >= 0x2000 && c <= 0x200a;
    };
  }

  /** ``str.strip()``. */
  public static String strip(String s) {
    int a = 0;
    int b = s.length();
    while (a < b && isSpace(s.charAt(a))) {
      a++;
    }
    while (b > a && isSpace(s.charAt(b - 1))) {
      b--;
    }
    return s.substring(a, b);
  }

  /** ``f"{v:g}"``: six significant digits, trailing zeros dropped. */
  public static String formatG(double v) {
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

  /** ``f"{v:.<digits>f}"``. */
  public static String formatFixed(double v, int digits) {
    String out = new BigDecimal(v).setScale(digits, RoundingMode.HALF_EVEN).toPlainString();
    boolean negative = v < 0 || (v == 0.0 && 1.0 / v < 0);
    return negative && !out.startsWith("-") ? "-" + out : out;
  }

  /** ``round(v, digits)`` of a float (correctly rounded, halves to even). */
  public static double round(double v, int digits) {
    if (Double.isNaN(v) || Double.isInfinite(v)) {
      return v;
    }
    return new BigDecimal(v).setScale(digits, RoundingMode.HALF_EVEN).doubleValue();
  }

  /** ``int(round(v))``: halves to even. */
  public static long roundToLong(double v) {
    return (long) Math.rint(v);
  }

  private static final MathContext WIDE = new MathContext(60, RoundingMode.HALF_EVEN);

  private static final BigDecimal PI =
      new BigDecimal(
          "3.14159265358979323846264338327950288419716939937510582097494459230781640629");

  /**
   * {@code math.atan2(y, x)} correctly rounded, as glibc's nearly always is (measured: 3 of 20,000
   * random cases differ, each one where glibc is not). Java's {@code Math.atan2} (fdlibm) is one
   * ulp off in about one case in five, and where the result decides a count (the steps of an arc
   * of a right angle in {@code Kicad.smoothed}) that ulp changes the result. Computed in 60
   * digits, then rounded once.
   */
  public static double atan2(double y, double x) {
    if (Double.isNaN(y)
        || Double.isNaN(x)
        || Double.isInfinite(y)
        || Double.isInfinite(x)
        || y == 0.0
        || x == 0.0) {
      return StrictMath.atan2(y, x); // (exact, or a rounded constant)
    }
    BigDecimal by = new BigDecimal(y);
    BigDecimal bx = new BigDecimal(x);
    BigDecimal a = atan(by.divide(bx, WIDE));
    if (x < 0) {
      a = y > 0 ? a.add(PI, WIDE) : a.subtract(PI, WIDE);
    }
    return a.doubleValue();
  }

  /** atan of z, to about 60 digits. */
  private static BigDecimal atan(BigDecimal z) {
    boolean negative = z.signum() < 0;
    z = z.abs();
    boolean inverted = z.compareTo(BigDecimal.ONE) > 0;
    if (inverted) {
      z = BigDecimal.ONE.divide(z, WIDE);
    }
    // atan(z) = 2 atan(z / (1 + sqrt(1 + z^2))): halve the angle until the series is quick.
    int halvings = 0;
    BigDecimal small = new BigDecimal("0.05");
    while (z.compareTo(small) > 0) {
      z = z.divide(BigDecimal.ONE.add(BigDecimal.ONE.add(z.multiply(z, WIDE)).sqrt(WIDE)), WIDE);
      halvings++;
    }
    BigDecimal z2 = z.multiply(z, WIDE);
    BigDecimal power = z;
    BigDecimal sum = BigDecimal.ZERO;
    BigDecimal limit = new BigDecimal("1e-70");
    for (int n = 0; power.compareTo(limit) > 0; n++) {
      BigDecimal term = power.divide(BigDecimal.valueOf(2L * n + 1), WIDE);
      sum = n % 2 == 0 ? sum.add(term, WIDE) : sum.subtract(term, WIDE);
      power = power.multiply(z2, WIDE);
    }
    sum = sum.multiply(BigDecimal.valueOf(1L << halvings), WIDE);
    if (inverted) {
      sum = PI.divide(BigDecimal.valueOf(2), WIDE).subtract(sum, WIDE);
    }
    return negative ? sum.negate() : sum;
  }

  /** Python's float {@code a % b}: the result has the sign of {@code b}. */
  public static double mod(double a, double b) {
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

  /**
   * ``sum()`` of floats as CPython 3.12+ does it: Neumaier's compensated summation, the
   * compensation added at the end (if it is finite and not zero).
   */
  public static double sum(double... values) {
    return sum(values, values.length);
  }

  /** {@link #sum(double...)} of the first {@code n} values. */
  public static double sum(double[] values, int n) {
    double result = 0.0;
    double c = 0.0;
    for (int i = 0; i < n; i++) {
      double x = values[i];
      double t = result + x;
      if (Math.abs(result) >= Math.abs(x)) {
        c += (result - t) + x;
      } else {
        c += (x - t) + result;
      }
      result = t;
    }
    if (c != 0.0 && Double.isFinite(c)) {
      result += c;
    }
    return result;
  }

  /** A running {@link #sum(double...)}, for sums whose terms are not in an array. */
  public static final class Sum {
    private double result;
    private double c;

    public void add(double x) {
      double t = result + x;
      if (Math.abs(result) >= Math.abs(x)) {
        c += (result - t) + x;
      } else {
        c += (x - t) + result;
      }
      result = t;
    }

    public double value() {
      return c != 0.0 && Double.isFinite(c) ? result + c : result;
    }
  }

  /**
   * A text file as ``open(path, encoding="utf-8", errors="replace").read()`` gives it: bytes that
   * are not UTF-8 replaced, and line ends made "\n" (universal newlines).
   */
  public static String readText(Path path) throws IOException {
    String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    return text.replace("\r\n", "\n").replace('\r', '\n');
  }
}
