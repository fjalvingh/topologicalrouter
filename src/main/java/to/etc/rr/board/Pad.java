package to.etc.rr.board;

import java.util.Set;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.geom.Geo;

/** A pad or a via. */
public final class Pad {
  public int padId;

  /** -1 = not connected. */
  public int netId;

  public Polygon shape;
  public String name = "";

  /** Layer indices; null = every layer (through-hole). */
  public Set<Integer> layers;

  /** Set for circular pads (teardrops); null otherwise. */
  public Double radius;

  public boolean isVia;

  /**
   * A via of another size than its net's class's ({@code Rules.viaDiameter(net)}): its drill; 0 for
   * one of its net's size. (A dog-bone's under an area array, where the class's via does not fit.)
   */
  public double drill = 0.0;

  /** What it asks of foreign copper beyond the rule ({@link Rules#apart}). */
  public double clearance = 0.0;

  /**
   * The clearance the pad's own file gives it (a local clearance of the pad or its part; 0: none).
   * The CAD tool holds foreign copper at the pad to this in place of the classes' clearance, also
   * where it is less. The router does not use it for less ({@link #clearance} has it where it is
   * more); the check of a session does, as the CAD tool will ({@code io.Check}).
   */
  public double override = 0.0;

  /** A via put beside a pad to join it to its net's plane ({@code plan.Fanout}). */
  public boolean fanout;

  /**
   * The side traces may leave it to, as a unit vector from its centre (null: any side): the edges of
   * the map round it on the other side are walls ({@code PlanarMap.build}). The end of a
   * differential pair routed as one ({@code plan.PairNets}) faces so, or its two nets would cross.
   */
  public double[] facing;

  /** Where traces join it, if not its centroid (which a bent custom pad's is not on). */
  public double[] anchor;

  /**
   * A ball of an area array with a dog-bone ({@code plan.Dogbone}): the pad id of its via, which
   * stands for it in its net's connections; -1 for none. Also a pad of a plane net joined to its
   * plane before routing ({@code plan.Fanout.before}): its via, or its stub where that ends in the
   * plane on the pad's own layer.
   */
  public int boned = -1;

  /**
   * A ball that gets a dog-bone whatever ring of its array it is in ({@code plan.Dogbone}): the
   * ball of a differential pair that starts on another layer ({@code plan.PairNets.BONE_FIRST}).
   */
  public boolean boneAlways;

  /** The stub or the via of a dog-bone: the pad id of the ball it belongs to; -1 for none. */
  public int boneOf = -1;

  /**
   * The end of a way out of an area array laid before the routing ({@code plan.Breakout}): a round
   * of the trace's width where the stub stops, on the ball's layer. It stands for the ball as a
   * dog-bone's via does, though it is no via.
   */
  public boolean stubEnd;

  public Pad(int padId, int netId, Polygon shape) {
    this.padId = padId;
    this.netId = netId;
    this.shape = shape;
  }

  public Pad(int padId, int netId, Polygon shape, String name, Set<Integer> layers) {
    this(padId, netId, shape);
    this.name = name;
    // (in layer order whenever it is walked: Set.copyOf's order changes from one JVM start to the next)
    this.layers = layers == null ? null : java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(layers));
  }

  /** A copy with the same fields. */
  public Pad copy() {
    Pad p = new Pad(padId, netId, shape, name, layers);
    p.radius = radius;
    p.isVia = isVia;
    p.drill = drill;
    p.clearance = clearance;
    p.override = override;
    p.fanout = fanout;
    p.anchor = anchor == null ? null : anchor.clone();
    p.boned = boned;
    p.boneAlways = boneAlways;
    p.boneOf = boneOf;
    p.stubEnd = stubEnd;
    p.facing = facing == null ? null : facing.clone();
    return p;
  }

  public double[] centre() {
    if (anchor != null) {
      return anchor;
    }
    return Geo.centroid(shape);
  }

  /**
   * Whether the pad is one its net's connections are made to: not a ball whose dog-bone via (or
   * the end of whose way out) stands for it, nor the stub of either.
   */
  public boolean terminal() {
    return boned < 0 && (boneOf < 0 || isVia || stubEnd);
  }

  public boolean on(int layer) {
    return layers == null || layers.contains(layer);
  }

  public static Pad circle(
      int padId,
      double x,
      double y,
      double radius,
      int netId,
      String name,
      Set<Integer> layers,
      boolean isVia) {
    Pad p = new Pad(padId, netId, circlePolygon(x, y, radius), name, layers);
    p.radius = radius;
    p.isVia = isVia;
    return p;
  }

  public static Pad circle(int padId, double x, double y, double radius, int netId) {
    return circle(padId, x, y, radius, netId, "", null, false);
  }

  public static Pad rect(
      int padId,
      double x,
      double y,
      double w,
      double h,
      int netId,
      double rotation,
      String name,
      Set<Integer> layers) {
    Polygon shape = Geo.box(x - w / 2.0, y - h / 2.0, x + w / 2.0, y + h / 2.0);
    if (rotation != 0.0) {
      shape = (Polygon) Geo.rotate(shape, rotation, x, y);
    }
    return new Pad(padId, netId, shape, name, layers);
  }

  public static Pad rect(int padId, double x, double y, double w, double h, int netId) {
    return rect(padId, x, y, w, h, netId, 0.0, "", null);
  }

  /**
   * T18: a round pad's polygon lies with the middle of a side, not a corner, on each axis and each
   * diagonal ({@code -Dwe.roundPads=false}: a corner on each axis, the old way). There a side
   * touches the circle, so the gap between two balls of a row, a column or a diagonal is the gap
   * between their circles, in the polygons and in what the map grows from them. With a corner on
   * each axis the corners of two balls of a row face each other, and each stands radius (1 /
   * cos(pi / 16) - 1) out of its circle and (radius + growth) times that out of the grown one: 7.7
   * um on either side of the 0.4 mm gap between 0.4 mm balls, of which ulx3s has 19 um to spare.
   */
  public static final boolean FLAT_ON_AXES = !"false".equals(System.getProperty("we.roundPads"));

  /** 16-gon circumscribing the true circle, so polygon clearance is conservative. */
  public static Polygon circlePolygon(double x, double y, double radius) {
    return circlePolygon(x, y, radius, FLAT_ON_AXES);
  }

  /** {@link #circlePolygon(double, double, double)} with the say over which way it is turned. */
  public static Polygon circlePolygon(double x, double y, double radius, boolean flat) {
    double reach = radius / Math.cos(Math.PI / 16.0);
    if (!flat) {
      return (Polygon) Geo.buffer(Geo.point(x, y), reach, 4);
    }
    org.locationtech.jts.geom.Coordinate[] ring = new org.locationtech.jts.geom.Coordinate[17];
    for (int i = 0; i < 16; i++) {
      double t = -(i + 0.5) * Math.PI / 8.0; // (clockwise from just under the x axis, as a buffer's ring runs)
      ring[i] = new org.locationtech.jts.geom.Coordinate(x + reach * Math.cos(t), y + reach * Math.sin(t));
    }
    ring[16] = new org.locationtech.jts.geom.Coordinate(ring[0]);
    return Geo.F.createPolygon(ring);
  }

  @Override
  public String toString() {
    return "Pad(" + padId + ", net " + netId + ", " + name + ")";
  }
}
