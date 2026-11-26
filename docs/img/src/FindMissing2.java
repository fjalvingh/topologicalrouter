import java.util.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.topo.*;
import to.etc.weaveengine.realize.*;

/** Random small boards, routed with the router's search and drawn with no repair: spacing violations
 *  where one trace's bend vertex is outside the other trace's triangles. */
public class FindMissing2 {
  static Board board(long seed, int n) {
    Random rnd = new Random(seed);
    Board b = Board.rectangle(8.0, 5.0, new Rules(), List.of("F.Cu"));
    List<double[]> at = new ArrayList<>();
    int id = 0;
    while (id < n) {
      double x = 0.7 + rnd.nextDouble() * 6.6, y = 0.7 + rnd.nextDouble() * 3.6;
      boolean ok = true;
      for (double[] p : at) if (Math.hypot(p[0] - x, p[1] - y) < 1.0) ok = false;
      if (!ok) continue;
      at.add(new double[] {x, y});
      int net = id / 2 + 1;
      if (rnd.nextBoolean()) b.pads.add(Pad.circle(id, x, y, 0.2 + rnd.nextDouble() * 0.2, net));
      else b.pads.add(Pad.rect(id, x, y, 0.3 + rnd.nextDouble() * 0.6, 0.3 + rnd.nextDouble() * 0.6, net));
      id++;
    }
    return b;
  }

  static TopoState route(Board b, PlanarMap m, int n) {
    TopoState st = new TopoState(m);
    for (int i = 0; i + 1 < n; i += 2) {
      var r = Search.route(m, st, i, i + 1, Search.options().hardCap(true).net(i / 2 + 1));
      if (r != null) st.insert(i / 2 + 1, r.steps, 1.0, i / 2 + 1);
    }
    return st;
  }

  static Set<Integer> verts(PlanarMap m, TopoState st, int w) {
    Set<Integer> s = new HashSet<>();
    for (Step p : st.wirePath.get(w)) {
      if (p.tri() < 0) continue;
      for (int k = 0; k < 3; k++) s.add(m.triV[3 * p.tri() + k]);
    }
    return s;
  }

  public static void main(String[] a) {
    int n = Integer.parseInt(a[0]);
    for (long seed = 0; seed < Long.parseLong(a[1]); seed++) {
      Board b = board(seed, n);
      PlanarMap m = PlanarMap.build(b, 0);
      TopoState st = route(b, m, n);
      if (!st.overflowedGates().isEmpty()) continue;
      int routed = st.wirePath.size();
      var r0 = Relax.realize(st, b, 0);
      if (r0.violations().size() > 3) continue;
      for (Drc.Violation v : r0.violations()) {
        if (!v.kind.equals("spacing")) continue;
        for (int pass = 0; pass < 2; pass++) {
          int wa = v.wires[pass], wb = v.wires[1 - pass];
          Set<Integer> va = verts(m, st, wa), vb = verts(m, st, wb);
          List<double[]> lb = r0.polylines().get(wb);
          Set<Integer> ga = new HashSet<>(), gb = new HashSet<>();
          for (Step p : st.wirePath.get(wa)) ga.add(p.edge());
          for (Step p : st.wirePath.get(wb)) gb.add(p.edge());
          ga.retainAll(gb);
          int shared = 0; for (int e : ga) if (m.edgeKind[e] == 0) shared++;
          if (shared == 0) continue;
          List<double[]> la = r0.polylines().get(wa);
          for (int x : vb) {
            if (va.contains(x)) continue;
            double dAt = Math.hypot(m.vx[x] - v.at[0], m.vy[x] - v.at[1]);
            double dLine = RelaxPicture.distance(lb, m.vx[x], m.vy[x]);
            double dA = RelaxPicture.distance(la, m.vx[x], m.vy[x]);
            if (dAt < 0.35 && dLine < 0.02 && dA < 0.4) {
              System.out.print("shared " + shared + " dA " + String.format(Locale.ROOT, "%.3f ", dA));
              var r4 = Relax.realize(st, b, 4);
              System.out.printf(Locale.ROOT, "seed %d (" + routed + " wires): wires %d,%d short by %.3f at (%.2f, %.2f); wire %d bends at vertex %d (%.2f, %.2f) outside wire %d's triangles; after repair %d violations (before %d)%n",
                  seed, wa, wb, v.required - v.distance, v.at[0], v.at[1], wb, x, m.vx[x], m.vy[x], wa, r4.violations().size(), r0.violations().size());
            }
          }
        }
      }
    }
  }
}
