package to.etc.rr.board;

import java.util.Set;
import org.locationtech.jts.geom.Polygon;

/** Keepout or fixed copper. {@code netId} -1 means it belongs to no net. */
public final class Obstacle {
  public Polygon shape;
  public int netId = -1;
  public Set<Integer> layers;

  /** What it asks of foreign copper beyond the rule ({@link Rules#apart}). */
  public double clearance = 0.0;

  /** Copper of no net (text, a logo): kept at the clearance, not only out of. */
  public boolean copper;

  /**
   * Copper of a net tie: the nets of the pads it joins. KiCad lets their copper touch it; the
   * router keeps clear of it all the same, the check does not hold them to it.
   */
  public Set<Integer> tied = Set.of();

  /**
   * An area that keeps traces out and lets vias through (a DSN's {@code wire_keepout}; in KiCad a
   * rule area that forbids tracks and not vias): what the router puts down by itself ({@code
   * plan.Room}: fan-out and dog-bone vias) may stand in it, a trace of its may not. The routing's
   * own vias still keep out of it, as the planar map of the layer has it as a hole (T25).
   */
  public boolean tracesOnly;

  /**
   * A trace or via of its net that was on the board and is kept (locked in KiCad, a DSN's wire or
   * via of type fix or protect): the pads of its net that it touches, by itself or through others
   * like it, are joined already, and no connection is made between them ({@code
   * plan.Context#wired}).
   */
  public boolean wired;

  public Obstacle(Polygon shape) {
    this.shape = shape;
  }

  public Obstacle(Polygon shape, int netId, Set<Integer> layers) {
    this.shape = shape;
    this.netId = netId;
    // (in layer order whenever it is walked, as Pad.layers)
    this.layers = layers == null ? null : java.util.Collections.unmodifiableSet(new java.util.TreeSet<>(layers));
  }

  public Obstacle copy() {
    Obstacle o = new Obstacle(shape, netId, layers);
    o.clearance = clearance;
    o.copper = copper;
    o.tied = tied;
    o.tracesOnly = tracesOnly;
    o.wired = wired;
    return o;
  }

  public boolean on(int layer) {
    return layers == null || layers.contains(layer);
  }
}
