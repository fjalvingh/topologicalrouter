package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.index.strtree.STRtree;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.Num;

/**
 * The last word on a differential pair's copper ({@link PairNets#split}): each stretch of it, as it
 * is drawn, against the copper of the other nets as it stands, by the rules that hold where the
 * two are (the custom rules of the board, its classes). The checks before it judge the copper
 * against the room the routing kept for the pair and by the classes; this one measures what goes
 * into the session, as the CAD tool will (mainboard: a port's lead routed necked inside a ball
 * field and drawn at the pair's width, 52 clearance errors in KiCad).
 */
final class PairCheck {
  private PairCheck() {}

  /** mm: what a gap may fall short of its rule by, the rounding of a session file and more. */
  static final double SLACK = 1e-4;

  /** A piece of copper: a segment or a disc, half its width round it, as the rules see it. */
  record Item(Geometry shape, double half, Locals.Side side, double own, String what) {}

  /** The pair's copper as it will be drawn: each stretch of a line at its width, each via. */
  static final class Copper {
    final List<Item> items = new ArrayList<>();
    private final Rules rules;

    Copper(Rules rules) {
      this.rules = rules;
    }

    /** A line of {@code net} on {@code layer} at {@code width}. */
    void line(org.locationtech.jts.geom.LineString line, int net, int layer, double width) {
      List<double[]> pts = new ArrayList<>();
      for (org.locationtech.jts.geom.Coordinate c : line.getCoordinates()) {
        pts.add(new double[] {c.x, c.y});
      }
      line(pts, net, layer, width);
    }

    /**
     * The same, given as points. Each stretch is in the areas its copper (at its width) touches, as
     * KiCad's {@code intersectsArea} sees a track: mainboard ETH_TRD1 (2026-12-06), a side's first
     * stretch 0.02 mm outside NECK_JACK by its centre line, its copper 0.08 mm inside: by the
     * centre the full clearance (0.2), by KiCad the neck-down's (0.1), and it kept 0.1012.
     */
    void line(List<double[]> line, int net, int layer, double width) {
      List<double[]> l = rules.local() ? rules.locals.split(line, layer) : line;
      for (int i = 0; i + 1 < l.size(); i++) {
        double[] a = l.get(i);
        double[] b = l.get(i + 1);
        Geometry seg = Geo.line(List.of(a, b));
        long[] mask = rules.maskOf(Geo.buffer(seg, width / 2.0), layer);
        items.add(new Item(seg, width / 2.0, Rules.side(net, Locals.TRACK, layer, mask), 0.0, ""));
      }
    }

    /** A line of {@code net} drawn as {@code as} is ({@code Ses.Routed#widthNet}), at each place its width there. */
    void lineAs(List<double[]> line, int net, int as, int layer, double cap) {
      List<double[]> l = rules.local() ? rules.locals.split(line, layer) : line;
      for (int i = 0; i + 1 < l.size(); i++) {
        double[] a = l.get(i);
        double[] b = l.get(i + 1);
        long mask = rules.maskAt((a[0] + b[0]) / 2.0, (a[1] + b[1]) / 2.0, layer);
        double w = rules.cappedIn(as, layer, mask, cap);
        items.add(new Item(Geo.line(List.of(a, b)), w / 2.0, Rules.track(net, layer, mask), 0.0, ""));
      }
    }

    /**
     * A via or pad, on each of its layers. A round one as its circle (its centre, its radius round
     * it), as KiCad measures it: its polygon, a 16-gon round the circle, stands up to r (1 /
     * cos(pi / 16) - 1) out of it, 4.4 um at a 0.45 mm via, and copper laid at the rule from the
     * circle ({@code atRule}) failed against it (mainboard, 2026-12-06: four pairs at 0.1966 of 0.2
     * from GND vias).
     */
    void pad(Pad p, int kind, int layers, String what) {
      boolean round = p.radius != null && p.radius > 0.0;
      Geometry at = round ? Geo.point(p.centre()[0], p.centre()[1]) : p.shape;
      double half = round ? p.radius : 0.0;
      for (int l = 0; l < layers; l++) {
        if (p.on(l)) {
          items.add(new Item(at, half, Rules.side(p.netId, kind, l, rules.maskOf(p.shape, l)), p.clearance, what));
        }
      }
    }
  }

  /**
   * What of {@code ours} comes nearer other copper than the rules allow there, or null. {@code
   * mine}: the nets whose copper ours may touch (the pair's two). The other copper: the pads of
   * the board, the vias, and every trace, each drawn as the session will draw it. {@code wides}:
   * the wide nets of the pairs not yet split, by net, each drawn as it was routed.
   */
  static String breaks(
      Rules rules,
      Copper ours,
      Set<Integer> mine,
      List<Pad> pads,
      List<Pad> vias,
      int layers,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Map<Integer, Double> widths,
      Map<Integer, Double> caps,
      Map<Integer, Integer> widthNet,
      Map<Integer, String> names,
      Map<Integer, PairNets.Fat> wides) {
    if (ours.items.isEmpty()) {
      return null;
    }
    double reach = rules.widestAny() + 1.0;
    Envelope all = new Envelope();
    for (Item i : ours.items) {
      all.expandToInclude(i.shape().getEnvelopeInternal());
    }
    all.expandBy(reach);
    // the other copper near ours, in a tree; a trace's segments only where they come near
    Copper other = new Copper(rules);
    for (Pad p : pads) {
      if (!mine.contains(p.netId) && all.intersects(p.shape.getEnvelopeInternal())) {
        other.pad(p, Locals.PAD, layers, "pad " + (p.name.isEmpty() ? "?" : p.name));
      }
    }
    for (Pad v : vias) {
      if (!mine.contains(v.netId) && all.intersects(v.shape.getEnvelopeInternal())) {
        other.pad(v, Locals.VIA, layers, "a via of " + names.getOrDefault(v.netId, "?"));
      }
    }
    for (var e : lines.entrySet()) {
      int w = e.getKey();
      int net = wireNet.getOrDefault(w, -1);
      if (mine.contains(net) || !wireLayer.containsKey(w)) {
        continue;
      }
      List<double[]> l = e.getValue();
      List<double[]> run = new ArrayList<>();
      for (int i = 0; i + 1 < l.size(); i++) {
        double[] a = l.get(i);
        double[] b = l.get(i + 1);
        Envelope s = new Envelope(a[0], b[0], a[1], b[1]);
        if (!all.intersects(s)) {
          continue;
        }
        run.clear();
        run.add(a);
        run.add(b);
        int at = other.items.size();
        Double own = widths.get(w);
        PairNets.Fat wide = wides.get(net);
        if (wide != null && !wide.necks().isEmpty()) {
          // another pair's wide trace, not yet split: narrow where it was routed narrow, in its necks'
          // cores (mainboard, 2026-12-09: ETH_TRD2 left open at J1601, 0.155 mm short of the 0.614
          // drawn there where the neck had 0.301)
          List<double[]> cut = PairNets.cutAt(run, PairNets.neckShapes(wide, wireLayer.get(w), true));
          for (int c = 0; c + 1 < cut.size(); c++) {
            double[] p = cut.get(c);
            double[] q = cut.get(c + 1);
            double width = PairNets.wideAt(wide, new double[] {(p[0] + q[0]) / 2.0, (p[1] + q[1]) / 2.0}, wireLayer.get(w));
            other.line(new ArrayList<>(List.of(p, q)), net, wireLayer.get(w), width);
          }
        } else if (own != null) {
          other.line(run, net, wireLayer.get(w), own);
        } else {
          other.lineAs(run, net, widthNet.getOrDefault(w, net), wireLayer.get(w), caps.getOrDefault(w, Double.POSITIVE_INFINITY));
        }
        for (int k = at; k < other.items.size(); k++) {
          Item it = other.items.get(k);
          other.items.set(k, new Item(it.shape(), it.half(), it.side(), 0.0, "a trace of " + names.getOrDefault(net, "?")));
        }
      }
    }
    STRtree tree = new STRtree();
    for (Item i : other.items) {
      Envelope env = new Envelope(i.shape().getEnvelopeInternal());
      env.expandBy(i.half());
      tree.insert(env, i);
    }
    String worst = null;
    double short_ = 0.0;
    for (Item o : ours.items) {
      Envelope env = new Envelope(o.shape().getEnvelopeInternal());
      env.expandBy(o.half() + reach - 1.0);
      for (Object got : tree.query(env)) {
        Item t = (Item) got;
        if (t.side().layer() != o.side().layer()) {
          continue;
        }
        double gap = o.shape().distance(t.shape()) - o.half() - t.half();
        double need = rules.pair(o.side(), t.side()) - rules.margin;
        if (t.own() > 0) {
          need = Math.max(need, t.own());
        }
        if (gap < need - SLACK && need - gap > short_) {
          short_ = need - gap;
          worst = "its copper comes " + Num.fixed(Math.max(0.0, gap), 4) + " mm from " + t.what() + " where the rules ask " + Num.fixed(need, 4);
          if (Boolean.getBoolean("we.pairs.debug")) {
            System.out.println("pair check: " + o.shape() + " w " + 2 * o.half() + " " + o.side() + " against " + t.what() + " " + t.side() + " gap " + gap + " need " + need);
          }
        }
      }
    }
    return worst;
  }
}
