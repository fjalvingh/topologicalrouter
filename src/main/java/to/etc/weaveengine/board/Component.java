package to.etc.weaveengine.board;

import java.util.ArrayList;
import java.util.List;

/**
 * A placed part, for display and selection (board.py ``Component``); the router itself only needs
 * its pads.
 */
public final class Component {
  public String reference;
  public String value = "";
  public String footprint = "";
  public String side = "front";
  public double x;
  public double y;
  public double rotation;

  /** Polylines, board coordinates. */
  public List<List<double[]>> outlines = new ArrayList<>();

  /** Pad ids. */
  public List<Integer> pads = new ArrayList<>();

  public Component(String reference) {
    this.reference = reference;
  }

  /** {minx, miny, maxx, maxy}, or null when it has no outline. */
  public double[] bounds() {
    double minx = Double.POSITIVE_INFINITY;
    double miny = Double.POSITIVE_INFINITY;
    double maxx = Double.NEGATIVE_INFINITY;
    double maxy = Double.NEGATIVE_INFINITY;
    boolean any = false;
    for (List<double[]> line : outlines) {
      for (double[] p : line) {
        any = true;
        minx = Math.min(minx, p[0]);
        miny = Math.min(miny, p[1]);
        maxx = Math.max(maxx, p[0]);
        maxy = Math.max(maxy, p[1]);
      }
    }
    return any ? new double[] {minx, miny, maxx, maxy} : null;
  }
}
