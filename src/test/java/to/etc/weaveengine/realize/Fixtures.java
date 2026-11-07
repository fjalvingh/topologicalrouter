package to.etc.weaveengine.realize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reading the fixtures tools/dump_realize.py writes, and comparing with them. */
final class Fixtures {
  static final double TOL = 1e-9;

  private Fixtures() {}

  static JsonElement load(String name) throws Exception {
    try (var in = Fixtures.class.getResourceAsStream("/parity/" + name)) {
      assertNotNull(in, "fixture " + name + " (run tools/dump_realize.py)");
      return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }
  }

  static double[] doubles(JsonArray a) {
    double[] out = new double[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsDouble();
    }
    return out;
  }

  static int[] ints(JsonArray a) {
    int[] out = new int[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsInt();
    }
    return out;
  }

  static boolean[] bools(JsonArray a) {
    boolean[] out = new boolean[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsBoolean();
    }
    return out;
  }

  static double[] point(JsonElement e) {
    return doubles(e.getAsJsonArray());
  }

  static List<double[]> polyline(JsonElement e) {
    List<double[]> out = new ArrayList<>();
    for (JsonElement p : e.getAsJsonArray()) {
      out.add(point(p));
    }
    return out;
  }

  /** wire id -> polyline, in the order of the fixture. */
  static Map<Integer, List<double[]>> lines(JsonObject o) {
    Map<Integer, List<double[]>> out = new LinkedHashMap<>();
    for (var e : o.entrySet()) {
      out.put(Integer.parseInt(e.getKey()), polyline(e.getValue()));
    }
    return out;
  }

  static Map<Integer, Integer> intMap(JsonObject o) {
    Map<Integer, Integer> out = new LinkedHashMap<>();
    for (var e : o.entrySet()) {
      out.put(Integer.parseInt(e.getKey()), e.getValue().getAsInt());
    }
    return out;
  }

  static void assertPoint(double[] want, double[] got, String what) {
    assertEquals(want.length, got.length, what);
    for (int i = 0; i < want.length; i++) {
      assertEquals(want[i], got[i], TOL, what + " coordinate " + i);
    }
  }

  static void assertPolyline(List<double[]> want, List<double[]> got, String what) {
    assertEquals(want.size(), got.size(), what + ": number of points");
    for (int i = 0; i < want.size(); i++) {
      assertPoint(want.get(i), got.get(i), what + " point " + i);
    }
  }

  /** The same wires, in the same order, with the same polylines. */
  static void assertLines(JsonObject want, Map<Integer, List<double[]>> got, String what) {
    Map<Integer, List<double[]>> w = lines(want);
    assertEquals(new ArrayList<>(w.keySet()), new ArrayList<>(got.keySet()), what + ": wires");
    for (var e : w.entrySet()) {
      assertPolyline(e.getValue(), got.get(e.getKey()), what + " wire " + e.getKey());
    }
  }

  /** The violations as a sorted list of keys, so that order does not matter (see {@link Drc}). */
  static List<String> violationKeys(List<Drc.Violation> vs) {
    List<String> out = new ArrayList<>();
    for (Drc.Violation v : vs) {
      out.add(key(v.kind, v.wires, v.distance, v.required, v.at, v.layer));
    }
    out.sort(null);
    return out;
  }

  static List<String> violationKeys(JsonArray vs) {
    List<String> out = new ArrayList<>();
    for (JsonElement e : vs) {
      JsonObject v = e.getAsJsonObject();
      out.add(
          key(
              v.get("kind").getAsString(),
              ints(v.getAsJsonArray("wires")),
              v.get("distance").getAsDouble(),
              v.get("required").getAsDouble(),
              point(v.get("at")),
              v.get("layer").getAsInt()));
    }
    out.sort(null);
    return out;
  }

  /** Rounded to 1e-8, coarser than the tolerance, so that last-bit differences do not show. */
  private static String key(String kind, int[] wires, double dist, double req, double[] at, int layer) {
    return String.format(
        "%s %s %.8f %.8f (%.8f, %.8f) %d",
        kind, java.util.Arrays.toString(wires), dist, req, at[0], at[1], layer);
  }

  static void assertViolations(JsonArray want, List<Drc.Violation> got, String what) {
    assertEquals(violationKeys(want), violationKeys(got), what);
    assertTrue(want.size() == got.size(), what);
  }
}
