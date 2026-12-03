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
 * so that the via copper keeps its clearance from fixed copper and the board edge, and outside the
 * areas that forbid vias ({@code Board.viaKeepouts}). The exact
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
    this(ctx, ctx.board.rules.viaDiameter, ctx.board.rules.viaClearance);
  }

  /**
   * For a via {@code diameter} across that asks {@code own} beyond the clearance ({@code
   * Rules.viaClearance(net)}): a class's own via has a region of its own.
   */
  public Legal(Context ctx, double diameter, double own) {
    Rules rules = ctx.board.rules;
    // (A via that asks more than the base clearance of fixed copper keeps that much more off it.
    // The region is one for every net of a via size, so it is drawn for the via that asks the
    // most: a via of the strictest class, beside copper that asks no more than the base.)
    double strictest = own > 0 ? own + rules.margin : 0.0;
    double margin =
        diameter / 2.0 / Math.cos(Math.PI / 16.0)
            - rules.baseWidth() / 2.0
            + 0.01
            + Math.max(rules.widestClearance(), strictest)
            - rules.baseClearance()
            + rules.mapShift(); // (T18: the free space of the map is that much larger)
    for (Layer layer : ctx.layers) {
      Geometry region = Geo.buffer(layer.pmap.freeSpace.free(), -margin);
      regions.add(region);
      locators.add(new IndexedPointInAreaLocator(region));
    }
    // (and out of the areas that forbid vias)
    Geometry none = ctx.board.noVias(diameter / 2.0 / Math.cos(Math.PI / 16.0));
    if (none != null) {
      Geometry region = Geo.difference(ctx.board.outline, none);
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
