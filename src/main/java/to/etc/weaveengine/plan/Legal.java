package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.List;
import org.locationtech.jts.algorithm.locate.IndexedPointInAreaLocator;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Location;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/**
 * Where a via's centre may be (plan/path.py {@code Legal}): inside every layer's free space, shrunk
 * so that the via copper keeps its clearance from fixed copper and the board edge. The exact
 * regions, and a coarse grid of them for testing many points at once. Other vias and the traces are
 * checked separately.
 *
 * <p>Made once per board and shared by the copies of a context: the grid is only read, and {@link
 * #exactly} is synchronized (JTS's locators build their index on first use).
 */
public final class Legal {
  /** mm: cell of the coarse map of where a via may be. */
  public static final double GRID = 0.25;

  public final List<Geometry> regions = new ArrayList<>();
  private final List<IndexedPointInAreaLocator> locators = new ArrayList<>();
  public final double x0;
  public final double y0;

  /** {@code grid[i * ny + j]}: the middle of cell (i, j) is inside every region. */
  public final boolean[] grid;

  public final int nx;
  public final int ny;

  public Legal(Context ctx) {
    Rules rules = ctx.board.rules;
    // (A via that asks more than the rule's clearance of fixed copper keeps that much more off it.)
    double margin =
        rules.viaDiameter / 2.0 / Math.cos(Math.PI / 16.0)
            - rules.baseWidth() / 2.0
            + 0.01
            + rules.apart(rules.viaClearance)
            - rules.clearance;
    for (Layer layer : ctx.layers) {
      Geometry region = Geo.buffer(layer.pmap.freeSpace.free(), -margin);
      regions.add(region);
      locators.add(new IndexedPointInAreaLocator(region));
    }
    double[] b = Geo.bounds(ctx.board.outline);
    x0 = b[0];
    y0 = b[1];
    nx = (int) ((b[2] - b[0]) / GRID) + 1;
    ny = (int) ((b[3] - b[1]) / GRID) + 1;
    grid = new boolean[nx * ny];
    java.util.Arrays.fill(grid, true);
    Coordinate c = new Coordinate();
    for (IndexedPointInAreaLocator loc : locators) {
      for (int i = 0; i < nx; i++) {
        c.x = x0 + (i + 0.5) * GRID;
        for (int j = 0; j < ny; j++) {
          if (grid[i * ny + j]) {
            c.y = y0 + (j + 0.5) * GRID;
            grid[i * ny + j] = loc.locate(c) == Location.INTERIOR;
          }
        }
      }
    }
  }

  /** {@code all(shapely.contains_xy(region, x, y) for region in regions)}. */
  public synchronized boolean exactly(double x, double y) {
    Coordinate c = new Coordinate(x, y);
    for (IndexedPointInAreaLocator loc : locators) {
      if (loc.locate(c) != Location.INTERIOR) {
        return false;
      }
    }
    return true;
  }
}
