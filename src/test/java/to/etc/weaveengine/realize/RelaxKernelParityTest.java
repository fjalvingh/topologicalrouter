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
    for (JsonElement e : k.getAsJsonArray("reach")) {
      JsonObject c = e.getAsJsonObject();
      int[] mine = Fixtures.ints(c.getAsJsonArray("mine"));
      int[] other = Fixtures.ints(c.getAsJsonArray("other"));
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
      String what = "reach " + count++;
      assertEquals(c.get("n_out").getAsInt(), n, what);
      assertEquals(c.get("m_out").getAsInt(), m, what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("mine_out")), Arrays.copyOf(mine, n), what);
      assertArrayEquals(Fixtures.ints(c.getAsJsonArray("other_out")), Arrays.copyOf(other, m), what);
    }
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
