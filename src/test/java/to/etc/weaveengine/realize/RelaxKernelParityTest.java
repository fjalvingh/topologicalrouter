package to.etc.weaveengine.realize;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The string-pulling kernels against the Python's numba kernels (tools/dump_realize.py). */
class RelaxKernelParityTest {
  @Test
  void kernelsOnGeneratedDiscs() throws Exception {
    JsonObject k = Fixtures.load("realize_kernel.json").getAsJsonObject();
    double[] x = Fixtures.doubles(k.getAsJsonArray("x"));
    double[] y = Fixtures.doubles(k.getAsJsonArray("y"));
    double[] r = Fixtures.doubles(k.getAsJsonArray("r"));
    boolean[] left = Fixtures.bools(k.getAsJsonArray("left"));
    double[] most = Fixtures.doubles(k.getAsJsonArray("most"));
    double[] h = new double[2];
    for (JsonElement e : k.getAsJsonArray("heading")) {
      JsonArray c = e.getAsJsonArray();
      int a = c.get(0).getAsInt();
      int b = c.get(1).getAsInt();
      RelaxKernel.heading(x, y, r, a, b, h);
      assertEquals(c.get(2).getAsDouble(), h[0], 1e-12, "heading " + a + " " + b);
      assertEquals(c.get(3).getAsDouble(), h[1], 1e-12, "heading " + a + " " + b);
    }
    for (JsonElement e : k.getAsJsonArray("inside")) {
      JsonArray c = e.getAsJsonArray();
      assertEquals(
          c.get(2).getAsBoolean(),
          RelaxKernel.inside(x, y, r, left, c.get(0).getAsInt(), c.get(1).getAsInt()),
          "inside " + c);
    }
    for (JsonElement e : k.getAsJsonArray("blocked")) {
      JsonArray c = e.getAsJsonArray();
      assertEquals(
          c.get(4).getAsBoolean(),
          RelaxKernel.blocked(
              x, y, r, c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt(), c.get(3).getAsBoolean(), h),
          "blocked " + c);
    }
    for (JsonElement e : k.getAsJsonArray("lifts")) {
      JsonArray c = e.getAsJsonArray();
      assertEquals(
          c.get(3).getAsBoolean(),
          RelaxKernel.lifts(
              x, y, r, left, most, c.get(0).getAsInt(), c.get(1).getAsInt(), c.get(2).getAsInt(), h),
          "lifts " + c);
    }
    int count = 0;
    int departed = 0;
    for (JsonElement e : k.getAsJsonArray("reach")) {
      JsonObject c = e.getAsJsonObject();
      int[] mine = Fixtures.ints(c.getAsJsonArray("mine"));
      int[] other = Fixtures.ints(c.getAsJsonArray("other"));
      String what = "reach " + count++;
      // The Python's reach, as it stands: it must give what the Python gave.
      int[] mineRef = mine.clone();
      int[] otherRef = other.clone();
      boolean[] held = new boolean[1];
      long ref =
          reachAsPython(x, y, r, left, most, mineRef, c.get("n").getAsInt(), otherRef, c.get("m").getAsInt(),
              c.get("c").getAsInt(), c.get("last").getAsBoolean(), h, held);
      assertEquals(c.get("n_out").getAsInt(), RelaxKernel.first(ref), what);
      assertEquals(c.get("m_out").getAsInt(), RelaxKernel.second(ref), what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("mine_out")), Arrays.copyOf(mineRef, RelaxKernel.first(ref)), what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("other_out")), Arrays.copyOf(otherRef, RelaxKernel.second(ref)), what);
      long nm =
          RelaxKernel.reach(
              x,
              y,
              r,
              left,
              most,
              mine,
              c.get("n").getAsInt(),
              other,
              c.get("m").getAsInt(),
              c.get("c").getAsInt(),
              c.get("last").getAsBoolean(),
              h);
      int n = RelaxKernel.first(nm);
      int m = RelaxKernel.second(nm);
      if (held[0]) {
        // One of the Java's own rules may apply here (RelaxKernel.held, the string's own discs,
        // no way back along a side): it may differ from the Python.
        if (n != c.get("n_out").getAsInt()
            || m != c.get("m_out").getAsInt()
            || !Arrays.equals(Fixtures.ints(c.getAsJsonArray("mine_out")), Arrays.copyOf(mine, n))
            || !Arrays.equals(Fixtures.ints(c.getAsJsonArray("other_out")), Arrays.copyOf(other, m))) {
          departed++;
        }
        continue;
      }
      assertEquals(c.get("n_out").getAsInt(), n, what);
      assertEquals(c.get("m_out").getAsInt(), m, what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("mine_out")), Arrays.copyOf(mine, n), what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("other_out")), Arrays.copyOf(other, m), what);
    }
    // (the generated discs overlap at random; on the discs of routed boards nothing departs:
    // pullOnRealDiscs)
    assertEquals(true, departed * 4 < count, departed + " of " + count + " cases depart from the Python");
  }

  /**
   * The Python's {@code reach}, which {@link RelaxKernel#reach} departs from on purpose: it drops
   * every disc the string lifts off, also one the string is held on ({@link RelaxKernel#held}),
   * it takes a string that has discs of its own to be blocked by a disc of
   * the other that only lies on its wrong side, and it lets a string go back to an earlier disc of
   * the side of the disc it is hung from. {@code held[0]} is set where one of these may apply:
   * there the two may differ.
   */
  private static long reachAsPython(
      double[] x, double[] y, double[] r, boolean[] left, double[] most, int[] mine, int n, int[] other, int m,
      int c, boolean last, double[] h, boolean[] held) {
    if (RelaxKernel.inside(x, y, r, left, c, mine[n - 1])) {
      return ((long) n << 32) | m;
    }
    while (n > 1 && RelaxKernel.lifts(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
      held[0] |= RelaxKernel.held(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h);
      n--;
    }
    int same = 0;
    while (same < n && same < m && mine[same] == other[same]) {
      same++;
    }
    if (RelaxKernel.inside(x, y, r, left, c, mine[n - 1])) {
      return ((long) n << 32) | m;
    }
    boolean own = n > same;
    for (int j = same; j < m; j++) {
      if ((last || left[other[j]] != left[c])
          && RelaxKernel.blocked(x, y, r, mine[n - 1], c, other[j], left[other[j]], h)) {
        held[0] |= own && !RelaxKernel.cuts(x, y, r, mine[n - 1], c, other[j], h);
        n = m;
        System.arraycopy(other, 0, mine, 0, m);
        while (n > 1 && RelaxKernel.lifts(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h)) {
          held[0] |= RelaxKernel.held(x, y, r, left, most, mine[n - 2], mine[n - 1], c, h);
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
      if (RelaxKernel.blocked(x, y, r, other[j - 1], other[j], c, left[c], h)) {
        for (int i = j; i < m; i++) {
          held[0] |= left[other[i]] == left[c]; // (the Java leaves discs of c's own side out here)
        }
        while (j < m - 1 && RelaxKernel.lifts(x, y, r, left, most, c, other[j], other[j + 1], h)) {
          held[0] |= RelaxKernel.held(x, y, r, left, most, c, other[j], other[j + 1], h);
          j++;
        }
        System.arraycopy(other, j, other, n, m - j);
        System.arraycopy(mine, 0, other, 0, n);
        m = n + m - j;
        break;
      }
    }
    return ((long) n << 32) | m;
  }

  /** pull on the arrays the relaxation of the routed boards gave the Python's kernel. */
  @Test
  void pullOnRealDiscs() throws Exception {
    JsonArray calls = Fixtures.load("realize_pull.json").getAsJsonArray();
    assertEquals(true, calls.size() > 0);
    int call = 0;
    for (JsonElement e : calls) {
      JsonObject c = e.getAsJsonObject();
      int[] ptr = Fixtures.ints(c.getAsJsonArray("ptr"));
      double[] x = Fixtures.doubles(c.getAsJsonArray("x"));
      int rows = x.length;
      int[] outPtr = new int[ptr.length];
      int[] out = new int[rows];
      double[] come = new double[2 * rows];
      double[] go = new double[2 * rows];
      int at =
          RelaxKernel.pull(
              ptr,
              x,
              Fixtures.doubles(c.getAsJsonArray("y")),
              Fixtures.doubles(c.getAsJsonArray("r")),
              Fixtures.bools(c.getAsJsonArray("left")),
              Fixtures.doubles(c.getAsJsonArray("most")),
              outPtr,
              out,
              come,
              go);
      String what = "pull " + call++;
      assertEquals(c.get("at").getAsInt(), at, what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("out_ptr")), outPtr, what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("out")), Arrays.copyOf(out, at), what);
      JsonArray wc = c.getAsJsonArray("come");
      JsonArray wg = c.getAsJsonArray("go");
      for (int j = 0; j < at; j++) {
        Fixtures.assertPoint(Fixtures.point(wc.get(j)), new double[] {come[2 * j], come[2 * j + 1]}, what + " come " + j);
        Fixtures.assertPoint(Fixtures.point(wg.get(j)), new double[] {go[2 * j], go[2 * j + 1]}, what + " go " + j);
      }
    }
  }
}
