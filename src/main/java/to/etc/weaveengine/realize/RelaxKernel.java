package to.etc.weaveengine.realize;

import to.etc.weaveengine.util.Num;


/**
 * Compiled string pulling for the relaxation (realize/kernel.py, design sections 3 and 13.1).
 *
 * <p>A wire passes a row of discs, each on a known side: the vertices of the triangles it crosses,
 * with as radius the room the wires between it and the vertex take up. Its trace is the shortest
 * line that does: straight runs tangent to the discs it touches, and arcs round them.
 *
 * <p>This is the funnel algorithm with discs for points, and one thing does not carry over. Between
 * points the two sides of the funnel only meet at its apex. A disc reaches into the other side's
 * string anywhere along it, so the string to the last disc on the left may have to go round discs
 * of the right first, and back. The funnel is therefore kept as what it stands for: two taut
 * strings from the start, one to the last disc met on each side, each free to touch discs of either
 * side.
 *
 * <p>The Python's numba kernels, as plain static methods on primitive arrays. Where the Python
 * returns a pair, the Java writes it to a scratch array the caller passes ({@code h}: at least two
 * doubles), or packs two ints in a long ({@link #reach}), so the loops allocate nothing.
 */
public final class RelaxKernel {
  private static final double TWO_PI = 2.0 * Math.PI;

  private RelaxKernel() {}

  /**
   * Unit direction of the string running from disc a to disc b, written to {@code h[0], h[1]}. r
   * is signed: positive for a disc the string passes on its left.
   */
  public static void heading(double[] x, double[] y, double[] r, int a, int b, double[] h) {
    double dx = x[b] - x[a];
    double dy = y[b] - y[a];
    double n2 = dx * dx + dy * dy;
    if (n2 < 1e-18) {
      h[0] = 0.0;
      h[1] = 0.0;
      return;
    }
    double turn = r[b] - r[a];
    double l2 = n2 - turn * turn;
    if (l2 <= 0.0) {
      // One disc reaches into the other (an over-full gate): there is no such line. Pass square to
      // the line of centres; DRC will report it.
      double n = turn > 0.0 ? Math.sqrt(n2) : -Math.sqrt(n2);
      h[0] = dy / n;
      h[1] = -dx / n;
      return;
    }
    double run = Math.sqrt(l2);
    h[0] = (run * dx + turn * dy) / n2;
    h[1] = (run * dy - turn * dx) / n2;
  }

  /**
   * Whether disc q, to be passed on the left ({@code onLeft}) or on the right, stands in the way of
   * the string from disc a to disc c. Only the string itself counts, from where it leaves a to
   * where it lands on c: a disc it would meet beyond that is passed later, on the way round c
   * (unless the string lands inside it). (Between points this is the funnel's usual test of which
   * side of the line q lies on.)
   */
  public static boolean blocked(
      double[] x, double[] y, double[] r, int a, int c, int q, boolean onLeft, double[] h) {
    heading(x, y, r, a, c, h);
    double hx = h[0];
    double hy = h[1];
    double ax = x[a] + r[a] * hy;
    double ay = y[a] - r[a] * hx;
    double run = (x[c] + r[c] * hy - ax) * hx + (y[c] - r[c] * hx - ay) * hy;
    double qx = x[q] - ax;
    double qy = y[q] - ay;
    double along = qx * hx + qy * hy;
    if (hx == 0.0 && hy == 0.0) { // a and c are one point: no string
      return false;
    }
    if (along < 0.0) {
      // Behind the string. It counts only if it reaches over the string's start from the same side
      // as a: then the trace would leave a inside it. (From the other side, the two overlap: an
      // over-full gate, which is for the check to report.)
      return (r[a] > 0.0) == onLeft && r[a] != 0.0 && qx * qx + qy * qy < r[q] * r[q] - 1e-12;
    }
    if (along > run) {
      qx = qx - run * hx;
      qy = qy - run * hy;
      return qx * qx + qy * qy < r[q] * r[q] - 1e-12;
    }
    double side = qy * hx - qx * hy; // how far q's centre lies to the left of the string
    return onLeft ? side < r[q] - 1e-12 : side > r[q] + 1e-12;
  }

  /**
   * Whether the string from disc a to disc c runs through disc q: between where it leaves a and
   * where it lands on c it comes nearer to q's centre than q's radius, on either side of it. (A
   * disc that lies wholly on the wrong side of the string is not cut: the string has left its
   * route there, as a wire does that leaves its pad and turns back round the corner it left by.)
   * Never a point, and never where a and c reach into each other: there is no string then.
   */
  public static boolean cuts(double[] x, double[] y, double[] r, int a, int c, int q, double[] h) {
    if (r[q] == 0.0) {
      return false;
    }
    double dx = x[c] - x[a];
    double dy = y[c] - y[a];
    double turn = r[c] - r[a];
    if (dx * dx + dy * dy - turn * turn <= 0.0) { // one reaches into the other: no such string
      return false;
    }
    heading(x, y, r, a, c, h);
    double hx = h[0];
    double hy = h[1];
    if (hx == 0.0 && hy == 0.0) { // a and c are one point: no string
      return false;
    }
    double ax = x[a] + r[a] * hy;
    double ay = y[a] - r[a] * hx;
    double run = (x[c] + r[c] * hy - ax) * hx + (y[c] - r[c] * hx - ay) * hy;
    double qx = x[q] - ax;
    double qy = y[q] - ay;
    double along = qx * hx + qy * hy;
    if (along > run) {
      qx = qx - run * hx;
      qy = qy - run * hy;
    }
    if (along < 0.0 || along > run) {
      return qx * qx + qy * qy < r[q] * r[q] - 1e-12;
    }
    return Math.abs(qy * hx - qx * hy) < Math.abs(r[q]) - 1e-12;
  }

  /** Whether disc a lies inside disc b, both passed on the same side: then a is never touched. */
  public static boolean inside(double[] x, double[] y, double[] r, boolean[] left, int a, int b) {
    if (left[a] != left[b] || Math.abs(r[a]) > Math.abs(r[b])) {
      return false;
    }
    double dx = x[b] - x[a];
    double dy = y[b] - y[a];
    double gap = Math.abs(r[b]) - Math.abs(r[a]);
    return dx * dx + dy * dy <= gap * gap + 1e-18;
  }

  /**
   * Whether the string a -> b -> c comes off disc b: it does not turn round the disc there, or by
   * more than it can. {@code most} is that limit, from how far the wire's route goes round the
   * vertex. It tells a turn of 350 degrees from a turn of 10 the other way, and it is what keeps
   * the string on its route: taut round the far side of a disc is taut too.
   */
  public static boolean lifts(
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int a,
      int b,
      int c,
      double[] h) {
    if (inside(x, y, r, left, b, c)) {
      return true;
    }
    heading(x, y, r, a, b, h);
    double ax = h[0];
    double ay = h[1];
    heading(x, y, r, b, c, h);
    double bx = h[0];
    double by = h[1];
    double turn = ax * by - ay * bx;
    double ahead = ax * bx + ay * by;
    if (!left[b]) {
      turn = -turn;
    }
    if (Math.abs(turn) <= 1e-12 && ahead >= 0.0) {
      return ahead > 0.0; // straight on: not held by the disc (no string at all: leave it)
    }
    return Num.floorMod(Math.atan2(turn, ahead), TWO_PI) > most[b];
  }

  /**
   * Whether the string a -> b -> c stays on disc b although {@link #lifts} says it comes off: it
   * turns round b further than {@code most} allows, and the string from a straight to c would run
   * through b ({@link #cuts}); a string that comes off b by turning the other way runs clear of it.
   * {@code most} goes by how far the wire's route goes round the vertex, and that falls short
   * where the discs before and after stand close to b: the string then turns by up to a quarter
   * turn more at each end than the centres do (a via beside its own pad).
   */
  public static boolean held(
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int a,
      int b,
      int c,
      double[] h) {
    if (r[b] == 0.0) {
      return false;
    }
    heading(x, y, r, a, b, h);
    double ax = h[0];
    double ay = h[1];
    heading(x, y, r, b, c, h);
    double turn = ax * h[1] - ay * h[0];
    double ahead = ax * h[0] + ay * h[1];
    if (!left[b]) {
      turn = -turn;
    }
    if (Math.abs(turn) <= 1e-12 && ahead >= 0.0) { // straight on
      return false;
    }
    return Num.floorMod(Math.atan2(turn, ahead), TWO_PI) > most[b] && cuts(x, y, r, a, c, b, h);
  }

  /**
   * Whether the string a -> b -> c lets go of disc b: it comes off it ({@link #lifts}) and is not
   * held on it ({@link #held}).
   */
  public static boolean drops(
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int a,
      int b,
      int c,
      double[] h) {
    return lifts(x, y, r, left, most, a, b, c, h) && !held(x, y, r, left, most, a, b, c, h);
  }

  /**
   * Whether disc c lies behind disc b for the string that comes on to b from a: the two are passed
   * on the same side and reach into each other, and the string is held on b ({@link #held}): to go
   * on to c it would have to turn round b further than it can. Then c shows only on the far side
   * of b, where the wire does not come: c is not touched. It happens with a disc that is not a
   * vertex of the wire's own triangles: the point where another wire leaves its pad, beside that
   * wire's via.
   */
  public static boolean behind(
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int a,
      int b,
      int c,
      double[] h) {
    if (left[b] != left[c] || r[b] == 0.0 || r[c] == 0.0) {
      return false;
    }
    double dx = x[c] - x[b];
    double dy = y[c] - y[b];
    double reach = Math.abs(r[b]) + Math.abs(r[c]);
    return dx * dx + dy * dy < reach * reach && held(x, y, r, left, most, a, b, c, h);
  }

  /** The first length {@link #reach} returns. */
  public static int first(long nm) {
    return (int) (nm >>> 32);
  }

  /** The second length {@link #reach} returns. */
  public static int second(long nm) {
    return (int) nm;
  }

  private static long pack(int n, int m) {
    return ((long) n << 32) | (m & 0xffffffffL);
  }

  /**
   * Takes the string {@code mine} (n discs) on to disc c: drops the discs it lifts off, and if a
   * disc of the string {@code other} (m discs) then stands in the way, goes round by that string
   * instead. Afterwards, if c stands in the way of {@code other}, that string goes by c from there
   * on. ({@code last}: c is the wire's end point, which has no side and is in nobody's way.) Returns
   * both lengths, packed: {@link #first} is the new n, {@link #second} the new m.
   */
  public static long reach(
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int[] mine,
      int n,
      int[] other,
      int m,
      int c,
      boolean last,
      double[] h) {
    if (inside(x, y, r, left, c, mine[n - 1])) {
      return pack(n, m); // within the disc the string is on already: never touched
    }
    while (n > 1 && lifts(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
      if (held(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
        // The string that dropping the disc would leave runs through it.
        if (!last && behind(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
          return pack(n, m); // c shows only on its far side: never touched
        }
        break; // the string stays on it, and turns further round it than its route said it could
      }
      n--;
    }
    int same = 0; // discs the two strings start with in common
    while (same < n && same < m && mine[same] == other[same]) {
      same++;
    }
    if (inside(x, y, r, left, c, mine[n - 1])) {
      return pack(n, m);
    }
    // A string that still has discs of its own after the common start runs inside the funnel: a
    // disc of the other string is in its way only where it reaches into it. (Its last run may
    // point anywhere while it winds round a pad or a via, and a disc of the other string far off
    // then lies on its wrong side without being in its way.) A string that has come back to the
    // common start has crossed the other when a disc of that lies on its wrong side.
    boolean own = n > same;
    for (int j = same; j < m; j++) {
      if ((last || left[other[j]] != left[c])
          && blocked(x, y, r, mine[n - 1], c, other[j], left[other[j]], h)
          && (!own || cuts(x, y, r, mine[n - 1], c, other[j], h))) {
        n = m;
        System.arraycopy(other, 0, mine, 0, m);
        while (n > 1 && drops(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
          n--;
        }
        while (same < n && same < m && mine[same] == other[same]) {
          same++;
        }
        break;
      }
    }
    mine[n] = c;
    n++;
    int until = last ? 0 : m;
    for (int jj = Math.max(same, 1); jj < until; jj++) {
      int j = jj;
      if (blocked(x, y, r, other[j - 1], other[j], c, left[c], h)) {
        // The rest of the other string, from disc j on, hangs from c; less the discs of c's own
        // side (they come before c on that side, the string to c has passed them or dropped them
        // already, and a string does not go back along a side), and less the discs it now lifts
        // off.
        int w = j;
        for (int i = j; i < m; i++) {
          if (left[other[i]] != left[c]) {
            other[w++] = other[i];
          }
        }
        m = w;
        while (j < m - 1 && drops(x, y, r, left, most, c, other[j], other[j + 1], h)) {
          j++;
        }
        // (rest = other[j:m]; other[:n] = mine[:n]; other[n:n + m - j] = rest: arraycopy moves
        // overlapping ranges as if through a copy.)
        System.arraycopy(other, j, other, n, m - j);
        System.arraycopy(mine, 0, other, 0, n);
        m = n + m - j;
        break;
      }
    }
    return pack(n, m);
  }

  /**
   * Pulls every wire taut. Wire w owns the discs ptr[w]:ptr[w + 1], in the order it meets them:
   * its start point, the discs (centre x, y; signed radius r; left: passed on the left; most: the
   * furthest it can turn round the disc), its end point.
   *
   * <p>Writes the discs each wire touches to out[outPtr[w]:outPtr[w + 1]], and for each of those
   * the point where the string comes on to it and the point where it goes off again ({@code
   * come[2*j], come[2*j+1]}; likewise {@code go}). Returns the number of discs written.
   */
  public static int pull(
      int[] ptr,
      double[] x,
      double[] y,
      double[] r,
      boolean[] left,
      double[] most,
      int[] outPtr,
      int[] out,
      double[] come,
      double[] go) {
    int nw = ptr.length - 1;
    int longest = 0;
    for (int w = 0; w < nw; w++) {
      if (ptr[w + 1] - ptr[w] > longest) {
        longest = ptr[w + 1] - ptr[w];
      }
    }
    int[] port = new int[longest + 1]; // the strings to the left and to the right
    int[] star = new int[longest + 1];
    double[] h = new double[2];
    int at = 0;
    for (int w = 0; w < nw; w++) {
      int a0 = ptr[w];
      int a1 = ptr[w + 1];
      port[0] = a0;
      star[0] = a0;
      int n = 1;
      int m = 1;
      for (int c = a0 + 1; c < a1; c++) {
        if (left[c] || c == a1 - 1) { // the end point has no side: reached like a disc on the left
          long nm = reach(x, y, r, left, most, port, n, star, m, c, c == a1 - 1, h);
          n = first(nm);
          m = second(nm);
        } else {
          long mn = reach(x, y, r, left, most, star, m, port, n, c, false, h);
          m = first(mn);
          n = second(mn);
        }
      }
      int first = at;
      outPtr[w] = at;
      System.arraycopy(port, 0, out, at, n);
      at += n;
      come[2 * first] = x[a0];
      come[2 * first + 1] = y[a0];
      for (int j = first; j < at - 1; j++) {
        int a = out[j];
        int b = out[j + 1];
        heading(x, y, r, a, b, h);
        double hx = h[0];
        double hy = h[1];
        go[2 * j] = x[a] + r[a] * hy;
        go[2 * j + 1] = y[a] - r[a] * hx;
        come[2 * (j + 1)] = x[b] + r[b] * hy;
        come[2 * (j + 1) + 1] = y[b] - r[b] * hx;
      }
      go[2 * (at - 1)] = x[a1 - 1];
      go[2 * (at - 1) + 1] = y[a1 - 1];
    }
    outPtr[nw] = at;
    return at;
  }
}
