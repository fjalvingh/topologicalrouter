package to.etc.weaveengine.realize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Polygon;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.io.Ses;

/**
 * The teardrop helpers against the Python (tools/dump_realize.py); {@code teardrops} itself is
 * compared on the routed boards of {@link RelaxParityTest}.
 */
class TeardropParityTest {
  static void assertTeardrops(JsonObject want, Map<Integer, List<List<double[]>>> got, String what) {
    assertEquals(new ArrayList<>(want.keySet()), got.keySet().stream().map(String::valueOf).toList(), what + ": wires");
    for (var e : want.entrySet()) {
      JsonArray drops = e.getValue().getAsJsonArray();
      List<List<double[]>> mine = got.get(Integer.parseInt(e.getKey()));
      assertEquals(drops.size(), mine.size(), what + " wire " + e.getKey());
      for (int i = 0; i < drops.size(); i++) {
        Fixtures.assertPolyline(Fixtures.polyline(drops.get(i)), mine.get(i), what + " wire " + e.getKey() + " drop " + i);
      }
    }
  }

  private static void assertMaybe(JsonElement want, List<double[]> got, String what) {
    if (want.isJsonNull()) {
      assertNull(got, what);
    } else {
      Fixtures.assertPolyline(Fixtures.polyline(want), got, what);
    }
  }

  @Test
  void helpers() throws Exception {
    JsonObject f = Fixtures.load("realize_teardrop.json").getAsJsonObject();
    int i = 0;
    for (JsonElement e : f.getAsJsonArray("round")) {
      JsonObject c = e.getAsJsonObject();
      assertMaybe(
          c.get("out"),
          Teardrop.round(
              Fixtures.point(c.get("centre")),
              c.get("radius").getAsDouble(),
              Fixtures.point(c.get("p")),
              c.get("half").getAsDouble(),
              c.get("widest").getAsDouble()),
          "round " + i++);
    }
    i = 0;
    for (JsonElement e : f.getAsJsonArray("polygonal")) {
      JsonObject c = e.getAsJsonObject();
      assertMaybe(
          c.get("out"),
          Teardrop.polygonal(
              Fixtures.point(c.get("centre")),
              Fixtures.polyline(c.get("outline")),
              Fixtures.point(c.get("p")),
              c.get("half").getAsDouble(),
              c.get("widest").getAsDouble()),
          "polygonal " + i++);
    }
    i = 0;
    for (JsonElement e : f.getAsJsonArray("tangent")) {
      JsonObject c = e.getAsJsonObject();
      Fixtures.assertPoint(
          Fixtures.point(c.get("out")),
          Teardrop.tangent(Fixtures.point(c.get("t")), Fixtures.point(c.get("tip")), c.get("r").getAsDouble(), Fixtures.point(c.get("towards"))),
          "tangent " + i++);
    }
    i = 0;
    for (JsonElement e : f.getAsJsonArray("point_at")) {
      JsonObject c = e.getAsJsonObject();
      double[] got = Teardrop.pointAt(Fixtures.polyline(c.get("line")), c.get("dist").getAsDouble());
      if (c.get("out").isJsonNull()) {
        assertNull(got, "point_at " + i);
      } else {
        Fixtures.assertPoint(Fixtures.point(c.get("out")), got, "point_at " + i);
      }
      i++;
    }
  }

  /**
   * tests/test_router.py, test_a_teardrop_fill_met_from_a_long_pads_side_ends_on_the_pad: a QFP
   * pin at 45 degrees met by its track from the side (hackrf-marzipan, U23-72). The teardrop is
   * short and wide, its outer fill lines nearly along the pad's edge; every line ends with its round
   * end over the pad.
   */
  @Test
  void aTeardropFillMetFromALongPadsSideEndsOnThePad() {
    List<double[]> corners =
        List.of(
            new double[] {135.7083, -139.1879},
            new double[] {135.9166, -138.9796},
            new double[] {134.8552, -137.9181},
            new double[] {134.6468, -138.1264});
    Polygon pad = Geo.polygon(corners);
    double width = 0.2794;
    List<double[]> poly = Teardrop.polygonal(Geo.centroid(pad), corners, new double[] {134.9573, -138.6061}, width / 2.0, Teardrop.MAX_WIDTH);
    List<Ses.Track> tracks = Ses.teardropTracks(poly, width);
    assertTrue(tracks.size() >= 2);
    for (Ses.Track t : tracks) {
      assertTrue(pad.distance(Geo.point(t.end()[0], t.end()[1])) < width / 4.0);
    }
  }
}
