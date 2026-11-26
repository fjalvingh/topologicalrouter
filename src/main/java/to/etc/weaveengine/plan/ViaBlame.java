package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import to.etc.weaveengine.board.Pad;

/**
 * T1 experiment, a measurement only ({@code -Dwe.t1.viaBlame=true}, off by default): are the
 * router's own vias at the ends of an open connection's tight gates what keeps it out?
 *
 * <p>For each open connection whose diagnosis ({@link Diagnosis}) has a gate without room with a
 * routed via ({@link Diagnosis.Kind#VIA}) at an end, and for each such via: the connections routed
 * through that via are lifted, the open one is placed as {@link Ripup#fill} would place it (no gate
 * over capacity), and if it went in, the lifted ones are placed back the same way, shortest first.
 * The same for the vias among the blockers of a connection whose own via did not fit ({@link
 * Diagnosis.Cause#VIA}). Each trial is made on a copy of the routing ({@link Context#copy}), which
 * is then dropped: the routing itself is not touched (checked at the end against a snapshot, {@link
 * Ripup#same}). Topology only: nothing is drawn, so a "yes" is that it fits by the gates' count.
 */
public final class ViaBlame {
  private ViaBlame() {}

  /** The switch (a T1 experiment): read-only, it changes no routing. */
  public static final boolean ON = Boolean.getBoolean("we.t1.viaBlame");

  /**
   * One trial: the open connection, the via (its pad) and the connections routed through it
   * ({@code owners}); {@code from}: "tight" (a gate without room with the via at an end) or
   * "refused" (the open one's own via did not fit beside it); for "tight", {@code empty}: one of
   * those gates has no wire on it, {@code narrow}: one is too narrow by itself ({@link
   * Diagnosis.Tight#narrow}); {@code in}: the open one went in with the owners out; {@code back}:
   * then every owner went back too; {@code note}: why there was no trial, else empty.
   */
  public record Case(
      int open,
      int net,
      int via,
      List<Integer> owners,
      String from,
      boolean empty,
      boolean narrow,
      boolean in,
      boolean back,
      String note) {
    public boolean both() {
      return in && back;
    }
  }

  /** The trials for the open connections of {@code why}, in their order; the routing is left exactly as it was. */
  public static List<Case> measure(Context ctx, List<Diagnosis.Open> why) {
    Map<Integer, Set<Integer>> owners = new TreeMap<>(); // via pad -> the whole connections through it
    for (Connection c : new TreeMap<>(ctx.conns).values()) {
      if (c.parent == null) {
        for (int pad : c.sites) {
          owners.computeIfAbsent(pad, k -> new TreeSet<>()).add(c.wireId);
        }
      }
    }
    Context.Snapshot before = ctx.snapshot(); // (to check that the routing is as it was)
    List<Case> out = new ArrayList<>();
    for (Diagnosis.Open o : why) {
      if (o.planePad()) {
        continue;
      }
      Connection conn = ctx.conns.get(o.wire());
      if (conn == null || conn.routed()) {
        continue;
      }
      // via pad -> {empty, narrow, from tight}
      Map<Integer, boolean[]> vias = new LinkedHashMap<>();
      for (Diagnosis.Tight t : o.tight()) {
        for (Diagnosis.Blocker b : new Diagnosis.Blocker[] {t.a(), t.b()}) {
          if (b != null && b.kind() == Diagnosis.Kind.VIA) {
            boolean[] f = vias.computeIfAbsent(b.id(), k -> new boolean[3]);
            f[0] |= t.wires().isEmpty();
            f[1] |= t.narrow();
            f[2] = true;
          }
        }
      }
      if (o.cause() == Diagnosis.Cause.VIA) {
        for (Diagnosis.Blocker b : o.blockers()) {
          if (b.kind() == Diagnosis.Kind.VIA) {
            vias.computeIfAbsent(b.id(), k -> new boolean[3]);
          }
        }
      }
      for (var e : vias.entrySet()) {
        int pad = e.getKey();
        boolean[] f = e.getValue();
        String from = f[2] ? "tight" : "refused";
        List<Integer> through = new ArrayList<>(owners.getOrDefault(pad, Set.of()));
        through.remove(Integer.valueOf(conn.wireId));
        if (through.isEmpty()) {
          out.add(new Case(o.wire(), o.net(), pad, List.of(), from, f[0], f[1], false, false, "no other connection through it"));
          continue;
        }
        boolean[] got = trial(ctx, conn, through);
        out.add(new Case(o.wire(), o.net(), pad, List.copyOf(through), from, f[0], f[1], got[0], got[1], ""));
      }
    }
    Ripup.same(ctx, before); // (throws if anything of the routing has changed)
    return out;
  }

  /**
   * {in, back}: on a copy of the routing ({@link Context#copy}, so that the routing itself is never
   * touched), lifts {@code through}, places {@code conn}, then them.
   */
  private static boolean[] trial(Context ctx, Connection open, List<Integer> through) {
    Context work = ctx.copy();
    work.progress = null;
    work.events = null;
    work.stop = null;
    List<Connection> lifted = new ArrayList<>();
    for (int x : through) {
      Connection c = work.conns.get(x);
      if (c != null && c.routed()) {
        work.lift(c);
        lifted.add(c);
      }
    }
    boolean in = place(work, work.conns.get(open.wireId));
    boolean back = in;
    if (in) {
      lifted.sort(
          (a, b) -> {
            int c = Double.compare(a.airLen, b.airLen);
            return c != 0 ? c : Integer.compare(a.wireId, b.wireId);
          });
      for (Connection c : lifted) {
        back &= place(work, c); // (the others are still tried: all of them have to be back)
      }
    }
    return new boolean[] {in, back};
  }

  private static boolean place(Context ctx, Connection c) {
    return Paths.place(ctx, c, Paths.find(ctx, c, Paths.how().hardCap(true)), Paths.how().hardCap(true));
  }

  /** One line per case and a summary, for the log. */
  public static List<String> lines(Context ctx, List<Case> cases) {
    Map<Integer, Pad> pads = new LinkedHashMap<>();
    for (Pad p : ctx.board.pads) {
      pads.put(p.padId, p);
    }
    List<String> out = new ArrayList<>();
    int tried = 0, in = 0, both = 0, emptyTried = 0, emptyIn = 0, emptyBoth = 0, refused = 0, refusedBoth = 0;
    Set<Integer> opens = new TreeSet<>();
    Set<Integer> opensBoth = new TreeSet<>();
    Set<Integer> opensIn = new TreeSet<>();
    for (Case c : cases) {
      Connection conn = ctx.conns.get(c.open());
      StringBuilder b = new StringBuilder("via blame: ");
      b.append(net(ctx, c.net())).append(' ').append(name(pads, conn.src)).append(" -> ").append(name(pads, conn.dst));
      b.append(" via ").append(c.via()).append(' ').append(c.from());
      if (c.from().equals("tight")) {
        b.append(c.empty() ? " empty" : " wired").append(c.narrow() ? " narrow" : "");
      }
      if (!c.note().isEmpty()) {
        b.append(": ").append(c.note());
        out.add(b.toString());
        continue;
      }
      b.append(" owners");
      for (int x : c.owners()) {
        Connection o = ctx.conns.get(x);
        b.append(' ').append(net(ctx, o.netId)).append(':').append(name(pads, o.src)).append("->").append(name(pads, o.dst));
      }
      b.append(": open one ").append(c.in() ? "in" : "not in");
      if (c.in()) {
        b.append(", owners ").append(c.back() ? "back" : "not all back");
      }
      out.add(b.toString());
      tried++;
      opens.add(c.open());
      in += c.in() ? 1 : 0;
      both += c.both() ? 1 : 0;
      if (c.in()) {
        opensIn.add(c.open());
      }
      if (c.both()) {
        opensBoth.add(c.open());
      }
      if (c.from().equals("tight") && c.empty()) {
        emptyTried++;
        emptyIn += c.in() ? 1 : 0;
        emptyBoth += c.both() ? 1 : 0;
      }
      if (c.from().equals("refused")) {
        refused++;
        refusedBoth += c.both() ? 1 : 0;
      }
    }
    out.add(
        "via blame (topology only, nothing drawn): "
            + cases.size() + " cases, " + tried + " tried over " + opens.size() + " open connections; open one in "
            + in + ", and owners back " + both + " (" + opensIn.size() + " / " + opensBoth.size()
            + " connections); with an empty gate " + emptyTried + " tried, in " + emptyIn + ", both " + emptyBoth
            + "; refused-via cases " + refused + ", both " + refusedBoth);
    return out;
  }

  private static String net(Context ctx, int net) {
    return ctx.board.netNames.getOrDefault(net, String.valueOf(net));
  }

  private static String name(Map<Integer, Pad> pads, int pad) {
    Pad p = pads.get(pad);
    if (p == null) {
      return "via" + pad;
    }
    if (p.boneOf >= 0 && pads.containsKey(p.boneOf)) {
      return pads.get(p.boneOf).name + "'"; // (a dog-bone's via or a way out's end: its ball)
    }
    return p.name.isEmpty() ? "pad" + pad : p.name;
  }
}
