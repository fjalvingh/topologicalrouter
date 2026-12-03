package to.etc.weaveengine.board;

import org.locationtech.jts.geom.Geometry;

/**
 * One copper plane: its net, layer index and outline (board.py ``Board.pours`` entries), and how
 * the CAD tool fills it where that is known ({@link Fill}; null: not known).
 */
public record Pour(int net, int layer, Geometry outline, Fill fill) {
  public Pour(int net, int layer, Geometry outline) {
    this(net, layer, outline, null);
  }

  /** The same pour with another outline. */
  public Pour within(Geometry shape) {
    return new Pour(net, layer, shape, fill);
  }

  /** How a pad of the pour's net is joined to its fill. */
  public enum Join {
    /** Through spokes across a gap round the pad (a thermal relief). */
    SPOKES,
    /** Solid: the fill runs onto the pad. */
    SOLID,
    /** Not at all. */
    NONE,
    /** Spokes for a through-hole pad, solid for a surface pad. */
    SPOKES_THROUGH
  }

  /**
   * A zone's fill settings, in mm: the clearance it keeps from other nets' copper (0: the nets'
   * own), the least width of its copper, the gap round a pad joined by spokes and the spokes'
   * width, and how its pads are joined. (A via is always joined solid.)
   */
  public record Fill(double clearance, double least, double gap, double spoke, Join join) {}
}
