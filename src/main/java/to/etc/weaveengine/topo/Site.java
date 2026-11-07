package to.etc.weaveengine.topo;

import java.util.ArrayList;
import java.util.List;

/**
 * A via site created inside the planar map (topo/sites.py ``Site``, design section 12.2).
 *
 * <p>A site is a tiny triangular hole put into a triangle of the map. Its three edges are terminal
 * edges of the site's own pad id. While the site is dormant (net -1) it takes no room and wires
 * pass it on either side. Made active, it is a via of a net: wires of other nets are kept {@code
 * keep} away from it, and wires of its net may start and end on it.
 */
public final class Site {
  /** Pad id owning the hole's edges (the same on every layer). */
  public int pad;

  public double[] centre;

  /** Obstacle id of the hole. */
  public int obstacle;

  /** a_i: corners of the triangle that was split. */
  public int[] outer;

  /** Edge opposite a_i. */
  public int[] outerEdges;

  /** p_i. */
  public int[] verts;

  /** Gates from a hole vertex outwards (kept up to date as edges are flipped). */
  public List<Integer> spokes;

  /** [i] = p_i p_(i+1). */
  public int[] hole;

  /** A_0 (the id of the triangle that was split), A_1, A_2, S_0, S_1, S_2. */
  public int[] tris;

  /** -1 = dormant. */
  public int net = -1;

  /** Centreline keep-off from the hole's vertices while active. */
  public double keep = 0.0;

  public Site(
      int pad,
      double[] centre,
      int obstacle,
      int[] outer,
      int[] outerEdges,
      int[] verts,
      List<Integer> spokes,
      int[] hole,
      int[] tris) {
    this.pad = pad;
    this.centre = centre;
    this.obstacle = obstacle;
    this.outer = outer;
    this.outerEdges = outerEdges;
    this.verts = verts;
    this.spokes = spokes;
    this.hole = hole;
    this.tris = tris;
  }

  /** An independent copy (for a copy of the map, {@link PlanarMap#copy}). */
  public Site copy() {
    Site s =
        new Site(pad, centre.clone(), obstacle, outer.clone(), outerEdges.clone(), verts.clone(),
            new ArrayList<>(spokes), hole.clone(), tris.clone());
    s.net = net;
    s.keep = keep;
    return s;
  }

  public boolean active() {
    return net >= 0;
  }

  /** Whether v is one of the hole's vertices ({@code v in site.verts}). */
  public boolean hasVertex(int v) {
    return verts[0] == v || verts[1] == v || verts[2] == v;
  }
}
