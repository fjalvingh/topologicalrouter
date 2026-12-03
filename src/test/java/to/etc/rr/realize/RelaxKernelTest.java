package to.etc.rr.realize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The string-pulling kernel on cases captured from real boards. */
class RelaxKernelTest {
  /**
   * A via beside its pad, and a foreign wire that passes both: the wire keeps off the via, and off
   * the point where the via's own trace leaves the pad. That second disc lies in the via's but for
   * a sliver on the pad's side, where the wire does not come. The string stays on the via's disc:
   * it must not drop it for the small one and run through the via (km11g-big, /SCK past the via of
   * U5-1).
   */
  @Test
  void aDiscBehindTheOneTheStringIsOnDoesNotTakeItsPlace() {
    // start, a corner of the pad, the via, the point on the pad's edge, a corner of the pad, end
    double[] x = {272.600, 271.228, 269.837, 269.908, 269.042, 263.743};
    double[] y = {-263.428, -261.452, -261.004, -261.314, -261.345, -263.957};
    double[] r = {0.0, 0.0, 0.745, 0.460, 0.0, 0.0};
    boolean[] left = {false, true, true, true, true, false};
    double quarter = Math.PI / 2.0;
    double[] most = {Math.PI, quarter, 0.8 * Math.PI, quarter, quarter, Math.PI}; // (the wire goes far round the via)
    int[] ptr = {0, x.length};
    int[] outPtr = new int[2];
    int[] out = new int[x.length];
    double[] come = new double[2 * x.length];
    double[] go = new double[2 * x.length];
    int n = RelaxKernel.pull(ptr, x, y, r, left, most, outPtr, out, come, go);
    int[] touched = Arrays.copyOf(out, n);
    assertTrue(Arrays.stream(touched).anyMatch(q -> q == 2), "the via's disc is touched: " + Arrays.toString(touched));
    assertTrue(Arrays.stream(touched).noneMatch(q -> q == 3), "the disc behind it is not: " + Arrays.toString(touched));
    // every point where the string comes on to a disc or goes off it lies clear of the via
    for (int j = 0; j < n; j++) {
      for (double[] p : new double[][] {{come[2 * j], come[2 * j + 1]}, {go[2 * j], go[2 * j + 1]}}) {
        double d = Math.hypot(p[0] - x[2], p[1] - y[2]);
        assertTrue(d >= r[2] - 1e-9, "a point of the string " + d + " from the via's centre");
      }
    }
    assertEquals(0, outPtr[0]);
  }

  /**
   * The same two discs the other way round: the wire comes to the point on the pad's edge first
   * and to the via after it, past a corner of the pad that lies inside the via's disc. The small
   * disc is not touched and the via's is (the mainboard, a wire past the via of FPGA-C0-L).
   */
  @Test
  void aSmallDiscBeforeAViaDoesNotHideTheVia() {
    // start, corners of pads in a row, the point on the pad's edge, the via, corners beyond, end
    double[] x = {0.113, 0.274, 0.726, 1.774, 1.874, 2.220, 3.751, 3.926, 5.5};
    double[] y = {-0.126, -0.126, -0.126, -0.126, -0.455, -0.181, 0.049, 0.083, -0.3};
    double[] r = {0.0, -0.0365, -0.0365, -0.0365, -0.360, -0.491, -0.0365, -0.0365, 0.0};
    boolean[] left = new boolean[x.length];
    double quarter = Math.PI / 2.0;
    double[] most = {Math.PI, quarter, quarter, 1.69, 1.69, quarter, quarter, 1.96, Math.PI};
    int[] ptr = {0, x.length};
    int[] outPtr = new int[2];
    int[] out = new int[x.length];
    double[] come = new double[2 * x.length];
    double[] go = new double[2 * x.length];
    int n = RelaxKernel.pull(ptr, x, y, r, left, most, outPtr, out, come, go);
    int[] touched = Arrays.copyOf(out, n);
    assertTrue(Arrays.stream(touched).anyMatch(q -> q == 5), "the via's disc is touched: " + Arrays.toString(touched));
    assertTrue(Arrays.stream(touched).noneMatch(q -> q == 4), "the small disc is not: " + Arrays.toString(touched));
  }

  /**
   * A wire that passes two plane vias with them on its right, where the straight line would pass
   * them on its left: the string to the last corner of a via's keep-off winds round the via, and
   * while it does, its last run points back past discs of the left string that lie far off. Those
   * are not in its way. (They were taken to be, the right string was given up for the left one,
   * and the trace ran from its start straight through both vias: the mainboard, DRV_EN_S3.)
   */
  @Test
  void aStringThatWindsRoundAViaIsNotBlockedByADiscFarOff() throws Exception {
    JsonObject f;
    try (var in = RelaxKernelTest.class.getResourceAsStream("/realize/winding.json")) {
      f = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    double[] x = doubles(f.getAsJsonArray("x"));
    double[] y = doubles(f.getAsJsonArray("y"));
    double[] r = doubles(f.getAsJsonArray("r"));
    boolean[] left = bools(f.getAsJsonArray("left"));
    double[] most = doubles(f.getAsJsonArray("most"));
    int[] ptr = {0, x.length};
    int[] outPtr = new int[2];
    int[] out = new int[x.length];
    double[] come = new double[2 * x.length];
    double[] go = new double[2 * x.length];
    int n = RelaxKernel.pull(ptr, x, y, r, left, most, outPtr, out, come, go);
    // Between two discs it touches, the string passes every disc of the row on the side it must.
    double[] h = new double[2];
    for (int j = 0; j + 1 < n; j++) {
      for (int q = out[j] + 1; q < out[j + 1]; q++) {
        assertEquals(
            false,
            RelaxKernel.blocked(x, y, r, out[j], out[j + 1], q, left[q], h),
            "disc " + q + " is in the way of the string from disc " + out[j] + " to disc " + out[j + 1]);
      }
    }
  }

  /**
   * A wire in a bundle that turns round a corner through a gate that is exactly full. A big disc
   * on the right takes the place of the one before it on that side, and stands in the way of the
   * left string, which had gone by that earlier disc: the left string is hung from the new disc,
   * and must not go back from it to the earlier one (the trace ran on, back, and on again, across
   * its neighbours: km11g-big, /I25_1).
   */
  @Test
  void aStringDoesNotGoBackAlongASide() throws Exception {
    JsonObject f;
    try (var in = RelaxKernelTest.class.getResourceAsStream("/realize/back.json")) {
      f = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    double[] x = doubles(f.getAsJsonArray("x"));
    double[] y = doubles(f.getAsJsonArray("y"));
    double[] r = doubles(f.getAsJsonArray("r"));
    boolean[] left = bools(f.getAsJsonArray("left"));
    double[] most = doubles(f.getAsJsonArray("most"));
    int[] ptr = {0, x.length};
    int[] outPtr = new int[2];
    int[] out = new int[x.length];
    double[] come = new double[2 * x.length];
    double[] go = new double[2 * x.length];
    int n = RelaxKernel.pull(ptr, x, y, r, left, most, outPtr, out, come, go);
    int[] last = {-1, -1}; // the last disc touched on the right, on the left
    for (int j = 1; j + 1 < n; j++) {
      int side = left[out[j]] ? 1 : 0;
      assertTrue(out[j] > last[side], "disc " + out[j] + " is touched after disc " + last[side] + " of its side: "
          + Arrays.toString(Arrays.copyOf(out, n)));
      last[side] = out[j];
    }
  }

  private static double[] doubles(com.google.gson.JsonArray a) {
    double[] out = new double[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsDouble();
    }
    return out;
  }

  private static boolean[] bools(com.google.gson.JsonArray a) {
    boolean[] out = new boolean[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsBoolean();
    }
    return out;
  }
}
