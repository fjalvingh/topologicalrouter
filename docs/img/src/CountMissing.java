import java.util.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.topo.*;
import to.etc.weaveengine.realize.*;

public class CountMissing {
  public static void main(String[] a) {
    int n = Integer.parseInt(a[0]); long N = Long.parseLong(a[1]);
    int boards = 0, bad0 = 0, bad4 = 0, v0 = 0, v4 = 0, wires = 0;
    Map<String, Integer> kinds = new TreeMap<>();
    for (long seed = 0; seed < N; seed++) {
      Board b = FindMissing.board(seed, n);
      PlanarMap m = PlanarMap.build(b, 0);
      TopoState st = FindMissing.route(b, m, n);
      if (!st.overflowedGates().isEmpty()) continue;
      boards++; wires += st.wirePath.size();
      var r0 = Relax.realize(st, b, 0); var r4 = Relax.realize(st, b, 4);
      if (!r0.violations().isEmpty()) bad0++;
      if (!r4.violations().isEmpty()) bad4++;
      v0 += r0.violations().size(); v4 += r4.violations().size();
      for (var v : r4.violations()) kinds.merge(v.kind, 1, Integer::sum);
    }
    System.out.printf("%d boards with every gate within capacity (%d wires); drawn with no repair: %d boards with a violation (%d violations); after the drawing's repair: %d boards (%d violations) %s%n",
        boards, wires, bad0, v0, bad4, v4, kinds);
  }
}
