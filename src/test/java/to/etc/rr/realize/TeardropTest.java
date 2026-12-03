package to.etc.rr.realize;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.geom.Geo;
import to.etc.rr.io.Ses;

/** Teardrops ({@link Teardrop}) and the tracks that fill them. */
class TeardropTest {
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
