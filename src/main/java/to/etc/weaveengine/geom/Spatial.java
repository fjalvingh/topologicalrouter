package to.etc.weaveengine.geom;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.index.strtree.STRtree;

/** The spatial queries WeaveEngine takes from shapely and scipy (see PORTING.md). */
public final class Spatial {
  private Spatial() {}

  /**
   * shapely ``STRtree``: geometries by index. Queries return the indices of the matching
   * geometries in ascending order, which is the order the Python relies on wherever the first match
   * wins.
   */
  public static final class Tree {
    private final List<? extends Geometry> geoms;
    private final STRtree tree = new STRtree();

    public Tree(List<? extends Geometry> geoms) {
      this.geoms = geoms;
      for (int i = 0; i < geoms.size(); i++) {
        Geometry g = geoms.get(i);
        if (g != null && !g.isEmpty()) {
          tree.insert(g.getEnvelopeInternal(), i);
        }
      }
      tree.build();
    }

    public Geometry geom(int i) {
      return geoms.get(i);
    }

    public int size() {
      return geoms.size();
    }

    /** Indices of the geometries whose envelopes meet the envelope of {@code g} grown by {@code d}. */
    public int[] candidates(Geometry g, double d) {
      Envelope env = new Envelope(g.getEnvelopeInternal());
      env.expandBy(d);
      return candidates(env);
    }

    public int[] candidates(Envelope env) {
      List<?> hits = tree.query(env);
      int[] out = new int[hits.size()];
      for (int i = 0; i < out.length; i++) {
        out[i] = (Integer) hits.get(i);
      }
      Arrays.sort(out);
      return out;
    }

    /** ``predicate="dwithin"``: geometries within {@code d} of {@code g}. */
    public int[] dwithin(Geometry g, double d) {
      List<Integer> out = new ArrayList<>();
      for (int i : candidates(g, d)) {
        if (g.isWithinDistance(geoms.get(i), d)) {
          out.add(i);
        }
      }
      return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** ``predicate="intersects"``. */
    public int[] intersects(Geometry g) {
      List<Integer> out = new ArrayList<>();
      for (int i : candidates(g, 0.0)) {
        if (g.intersects(geoms.get(i))) {
          out.add(i);
        }
      }
      return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** No predicate: envelopes that meet. */
    public int[] query(Geometry g) {
      return candidates(g, 0.0);
    }

    /** The index of the nearest geometry (shapely ``STRtree.nearest``), or -1 for an empty tree. */
    public int nearest(Geometry g) {
      int best = -1;
      double bestD = Double.POSITIVE_INFINITY;
      for (int i = 0; i < geoms.size(); i++) {
        Geometry o = geoms.get(i);
        if (o == null || o.isEmpty()) {
          continue;
        }
        double d = g.distance(o);
        if (d < bestD) {
          bestD = d;
          best = i;
        }
      }
      return best;
    }
  }
}
