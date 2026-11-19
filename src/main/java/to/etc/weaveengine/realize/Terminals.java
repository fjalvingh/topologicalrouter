package to.etc.weaveengine.realize;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Step;
import to.etc.weaveengine.topo.TopoState;
import to.etc.weaveengine.util.IntList;

/**
 * Choosing the pad edge a trace leaves through (realize/terminals.py; post-processing, M8).
 *
 * <p>The topological search starts a wire on whichever edge of the pad's keep-off ring gave the
 * cheapest path, which is rarely the edge the taut trace would pick. The realised trace then turns
 * sharply at the ring. When relaxation reports an end pressed against a corner of its pad edge,
 * the wire is moved to the next edge round the pad: the same route, entered one triangle later.
 */
public final class Terminals {
  private Terminals() {}

  /** The same wire described from its other end. */
  public static List<Step> reversedSteps(List<Step> steps) {
    int n = steps.size() - 1;
    List<Step> out = new ArrayList<>(steps.size());
    out.add(new Step(steps.get(n).edge(), -1, -1, steps.get(n).slot()));
    for (int j = 1; j <= n; j++) {
      out.add(
          new Step(
              steps.get(n - j).edge(),
              steps.get(n - j + 1).tri(),
              steps.get(n - j + 1).corner(),
              steps.get(n - j).slot()));
    }
    return out;
  }

  /**
   * Move one end of {@code wire} to the pad edge on the other side of {@code vertex}, a corner of
   * its own pad's keep-off ring.
   *
   * <p>The wire leaves its pad edge and may wrap {@code vertex} through some gates before turning
   * away in a triangle T. The replacement starts on the pad edge beyond the corner and reaches T
   * round the other side. Nothing else may lie between the wire and the corner, so no other wire's
   * topology changes. Returns false (and changes nothing) if that does not hold or a gate would be
   * over-filled.
   */
  public static boolean hop(TopoState state, int wire, boolean atStart, int vertex) {
    PlanarMap pmap = state.map;
    List<IntList> order = state.gateOrder;
    int[] edgeV = pmap.edgeV;
    int[] kind = pmap.edgeKind;
    // Present positions on every gate (stored slots date from insertion time).
    List<Step> steps = new ArrayList<>();
    for (Step s : state.wirePath.get(wire)) {
      steps.add(new Step(s.edge(), s.tri(), s.corner(), order.get(s.edge()).index(wire)));
    }
    if (!atStart) {
      steps = reversedSteps(steps);
    }
    int pad = pmap.edgeOwner[steps.get(0).edge()];
    double weight = state.weight.get(wire);
    int net = state.net.getOrDefault(wire, -1);

    // Leading gates round the corner: i of them, then the wire turns away in T.
    int i = 0;
    while (i + 1 < steps.size()
        && pmap.triV[3 * steps.get(i + 1).tri() + steps.get(i + 1).corner()] == vertex) {
      i++;
    }
    if (i + 1 >= steps.size()) {
      return false;
    }
    for (Step s : steps.subList(0, i + 1)) {
      int edge = s.edge();
      if (s.slot() != (edgeV[2 * edge] == vertex ? 0 : order.get(edge).size() - 1)) {
        return false; // another wire lies between this one and the corner
      }
    }
    int exitGate = steps.get(i + 1).edge();
    int tri = steps.get(i + 1).tri();
    int exitPos = steps.get(i + 1).slot();
    int entry = steps.get(i).edge();

    // Walk the fan of triangles round the corner, away from the present route, until the pad's
    // other edge at this corner.
    List<int[]> fan = new ArrayList<>(); // (gate, triangle beyond it)
    // Round a via's hole, foreign wires usually wrap the same corner further out (they go round the
    // via). The wire takes the innermost place on every gate, between them and the corner, which
    // changes no other wire either.
    boolean atVia = pmap.sites.containsKey(pad);
    int here = tri;
    int came = entry;
    int newEdge;
    while (true) {
      if (here != tri
          && !atVia
          && state.corner[3 * here + pmap.localVertex(here, vertex)] != 0) {
        return false;
      }
      int x = -1;
      int found = 0;
      for (int k = 0; k < 3; k++) {
        int c = pmap.triE[3 * here + k];
        if (c != came
            && (edgeV[2 * c] == vertex || edgeV[2 * c + 1] == vertex)
            && (here != tri || c != exitGate)) {
          x = c;
          found++;
        }
      }
      if (found != 1) {
        return false;
      }
      if (kind[x] == PlanarMap.TERMINAL) {
        if (pmap.edgeOwner[x] != pad || !state.fits(x, weight, net)) {
          return false;
        }
        newEdge = x;
        break;
      }
      int ta = pmap.edgeT[2 * x];
      int tb = pmap.edgeT[2 * x + 1];
      int beyond = ta == here ? tb : ta;
      boolean onRoute = false;
      for (Step st : steps) {
        if (st.edge() == x) {
          onRoute = true;
          break;
        }
      }
      if (kind[x] != 0 || beyond < 0 || fan.size() > 32 || onRoute) {
        return false;
      }
      if (order.get(x).size() >= 15 || !state.fits(x, weight, net)) {
        return false; // no room on this gate
      }
      fan.add(new int[] {x, beyond});
      here = beyond;
      came = x;
    }

    state.remove(wire);
    List<Step> fresh = new ArrayList<>();
    fresh.add(new Step(newEdge, -1, -1, atCorner(state, newEdge, vertex)));
    for (int f = fan.size() - 1; f >= 0; f--) {
      int gate = fan.get(f)[0];
      int beyond = fan.get(f)[1];
      fresh.add(new Step(gate, beyond, pmap.localVertex(beyond, vertex), atCorner(state, gate, vertex)));
    }
    int last = fan.isEmpty() ? newEdge : fan.get(0)[0];
    fresh.add(new Step(exitGate, tri, pmap.localVertex(tri, pmap.sharedVertex(last, exitGate)), exitPos));
    fresh.addAll(steps.subList(i + 2, steps.size()));
    state.insert(wire, atStart ? fresh : reversedSteps(fresh), weight, null);
    return true;
  }

  private static int atCorner(TopoState state, int edge, int vertex) {
    return state.map.edgeV[2 * edge] == vertex ? 0 : state.gateOrder.get(edge).size();
  }

  /**
   * Hop wire ends round their pads until no end is pressed against a pad-edge corner (or nothing
   * more can move). Returns the wires that were changed (in ascending order).
   */
  public static Set<Integer> straighten(TopoState state, Board board) {
    return straighten(state, board, 8);
  }

  private record End(int wire, boolean atStart) {}

  public static Set<Integer> straighten(TopoState state, Board board, int rounds) {
    Set<Integer> changed = new TreeSet<>();
    Map<End, Set<Integer>> seen = new HashMap<>(); // pad edges each end has already tried
    Set<End> frozen = new HashSet<>();
    for (int round = 0; round < rounds; round++) {
      Relax.Report report = new Relax.Report();
      report.detectOnly = true;
      Relax.relax(state, board, null, report);
      boolean moved = false;
      for (Relax.Clamped c : report.clamped == null ? List.<Relax.Clamped>of() : report.clamped) {
        End key = new End(c.wire(), c.atStart());
        if (frozen.contains(key) || !state.wirePath.containsKey(c.wire())) {
          continue;
        }
        seen.computeIfAbsent(key, k -> new HashSet<>()).add(edgeOf(state, c.wire(), c.atStart()));
        if (!hop(state, c.wire(), c.atStart(), c.vertex())) {
          continue;
        }
        if (seen.get(key).contains(edgeOf(state, c.wire(), c.atStart()))) {
          // Back where it has been: the end wants to sit on the corner itself. Leave it.
          frozen.add(key);
          continue;
        }
        changed.add(c.wire());
        moved = true;
      }
      if (!moved) {
        break;
      }
    }
    return changed;
  }

  private static int edgeOf(TopoState state, int wire, boolean atStart) {
    List<Step> path = state.wirePath.get(wire);
    return atStart ? path.get(0).edge() : path.get(path.size() - 1).edge();
  }
}
