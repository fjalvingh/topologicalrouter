package to.etc.weaveengine.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.util.PyRandom;

/** {@link PyMath}, {@link Edt} and {@link Spatial#nearestOther} against the Python and against brute force. */
class PyMathTest {
  /** Pairs where the Python's two hypotenuses differ (and others), with what each gives. */
  @Test
  void hypotAsThePython() throws Exception {
    int n = 0;
    int fdlibm = 0;
    try (var in = new BufferedReader(new InputStreamReader(getClass().getResourceAsStream("/parity/hypot.txt"), StandardCharsets.UTF_8))) {
      for (String line = in.readLine(); line != null; line = in.readLine()) {
        if (line.startsWith("#")) {
          continue;
        }
        String[] p = line.split(" ");
        double x = Double.parseDouble(p[0]);
        double y = Double.parseDouble(p[1]);
        assertEquals(Double.parseDouble(p[2]), PyMath.hypot(x, y), 0.0, line);
        assertEquals(Double.parseDouble(p[3]), PyMath.npHypot(x, y), 0.0, line);
        fdlibm += Math.hypot(x, y) != Double.parseDouble(p[2]) ? 1 : 0;
        n++;
      }
    }
    assertTrue(n >= 600);
    System.out.println("hypot: " + n + " pairs as the Python; Math.hypot differs from math.hypot in " + fdlibm);
  }

  @Test
  void edtIsExact() {
    PyRandom rng = new PyRandom(3);
    for (int round = 0; round < 30; round++) {
      int nx = 1 + rng.randrange(40);
      int ny = 1 + rng.randrange(40);
      boolean[] set = new boolean[nx * ny];
      for (int c = 0; c < set.length; c++) {
        set[c] = rng.random() < (round % 3 == 0 ? 0.995 : 0.8);
      }
      set[rng.randrange(set.length)] = false;
      double[] d = Edt.transform(set, nx, ny);
      for (int i = 0; i < nx; i++) {
        for (int j = 0; j < ny; j++) {
          long best = Long.MAX_VALUE;
          for (int a = 0; a < nx; a++) {
            for (int b = 0; b < ny; b++) {
              if (!set[a * ny + b]) {
                best = Math.min(best, (long) (a - i) * (a - i) + (long) (b - j) * (b - j));
              }
            }
          }
          assertEquals(Math.sqrt(best), d[i * ny + j], 0.0);
        }
      }
    }
  }

  @Test
  void nearestOtherIsExact() {
    PyRandom rng = new PyRandom(4);
    double[][] pts = new double[300][];
    for (int i = 0; i < pts.length; i++) {
      pts[i] = new double[] {Math.floor(rng.uniform(0, 50) * 4) / 4, Math.floor(rng.uniform(0, 50) * 4) / 4};
    }
    pts[7] = pts[3].clone(); // two in one place
    double[] d = Spatial.nearestOther(pts);
    for (int i = 0; i < pts.length; i++) {
      double best = Double.POSITIVE_INFINITY;
      for (int j = 0; j < pts.length; j++) {
        if (j != i) {
          double dx = pts[j][0] - pts[i][0];
          double dy = pts[j][1] - pts[i][1];
          best = Math.min(best, Math.sqrt(dx * dx + dy * dy));
        }
      }
      assertEquals(best, d[i], 0.0);
    }
    assertEquals(0.0, d[3]);
  }
}
