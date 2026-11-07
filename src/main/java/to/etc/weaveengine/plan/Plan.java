package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.io.Py;
import to.etc.weaveengine.topo.Search;
import to.etc.weaveengine.topo.Search.Route;

/**
 * A route from pad to pad, in pieces (plan/path.py {@code Path}; renamed: {@code Path} is
 * java.nio's). Between consecutive pieces is a joint: a point where a via is to be made, or the id
 * of a pad or via of the connection's net that is there already, which the route runs through or
 * changes layer at.
 */
public final class Plan {
  /** A joint: a pad or via that is there ({@code pad >= 0}), or the point of a via to be made. */
  public record Joint(int pad, double x, double y) {
    public static Joint at(int pad) {
      return new Joint(pad, Double.NaN, Double.NaN);
    }

    public static Joint via(double x, double y) {
      return new Joint(-1, x, y);
    }

    /** A via to be made (the Python's joint that is not an int). */
    public boolean isVia() {
      return pad < 0;
    }

    public double[] point() {
      return new double[] {x, y};
    }
  }

  public final List<Route> routes;
  public final List<Joint> joints;
  public double cost;

  /** Per layer, what the search from the connection's pad found ({@link Paths#find}); or null. */
  public Map<Integer, Search.Found> first;

  public Plan(
      List<Route> routes, List<Joint> joints, double cost, Map<Integer, Search.Found> first) {
    this.routes = routes;
    this.joints = joints;
    this.cost = cost;
    this.first = first;
  }

  /** What one search found: its pieces, if it came through pads of its net. */
  public static Plan onOneLayer(Route r) {
    List<Route> pieces = new ArrayList<>(r.lead);
    pieces.add(r);
    for (Route piece : pieces) {
      piece.layer = r.layer;
    }
    List<Joint> joints = new ArrayList<>();
    for (Route piece : r.lead) {
      joints.add(Joint.at(piece.pad));
    }
    return new Plan(pieces, joints, r.cost, null);
  }

  /** The vias to be made. */
  public List<double[]> vias() {
    List<double[]> out = new ArrayList<>();
    for (Joint j : joints) {
      if (j.isVia()) {
        out.add(j.point());
      }
    }
    return out;
  }

  /** The wires the pieces would cross (relaxed mode). (py: a set; here in order of id) */
  public Set<Integer> blocking() {
    Set<Integer> out = new TreeSet<>();
    for (Route r : routes) {
      out.addAll(r.blocking);
    }
    return out;
  }

  public double length() {
    Py.Sum s = new Py.Sum();
    for (Route r : routes) {
      s.add(r.length);
    }
    return s.value();
  }
}
