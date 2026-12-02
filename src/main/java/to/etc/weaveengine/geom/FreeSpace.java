package to.etc.weaveengine.geom;

import java.util.List;
import java.util.Map;
import org.locationtech.jts.geom.Geometry;

/**
 * Routable region and its classified boundary (geom/inflate.py ``FreeSpace``).
 *
 * @param free the routable region (a Polygon or MultiPolygon)
 * @param rings per obstacle ring: its closed coordinates [N+1][2]
 * @param ringObs obstacle id per ring (0 = outline)
 * @param ringOwner per ring segment: owning pad id, or {@link Inflate#WALL}
 * @param obsGeom obstacle id -> boundary geometry (for capacity)
 * @param inflatedPads pad id -> its inflated shape
 * @param bases where local rules hold: the base width the copper at a point of the boundary was
 *     grown for ({@link Inflate.Bases}); null without them, and once the map has read it
 */
public record FreeSpace(
    Geometry free,
    List<double[][]> rings,
    List<Integer> ringObs,
    List<int[]> ringOwner,
    Map<Integer, Geometry> obsGeom,
    Map<Integer, Geometry> inflatedPads,
    Inflate.Bases bases) {}
