package to.etc.weaveengine.plan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.locationtech.jts.index.strtree.STRtree;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Locals;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/**
 * T24, the count: what the routing leaves of each plane net, as the CAD tool will find it.
 *
 * <p>The router takes a pad of a plane net as joined once it has its via or lies in the pour. The
 * CAD tool fills each pour afterwards, round everything of other nets, and what the traces and
 * vias cut the fill into may be pieces that join nothing: a pad with its via in a piece of copper
 * that reaches no other pad is open. This counts it the CAD tool's way, from the board as given
 * (every pour of the net, also the floods the routing does not count on) and the copper as routed:
 *
 * <ul>
 *   <li>a pour's fill on a layer is its outline, inside the board's edge clearance, less every
 *       item of another net there grown by the clearance the zone or the two nets keep, and less
 *       what is narrower than the zone's least width;
 *   <li>a pad the zone joins through a thermal relief has a gap round it, and a spoke across the
 *       gap wherever the spoke's far end lands in the fill and no other net's copper cuts it;
 *   <li>a piece of fill joins the pads, vias and traces of its net that touch it; a through pad
 *       or a via joins what it touches on every layer; a trace joins what it touches on its own;
 *   <li>the net's pads then fall into groups, and all but one of them are open.
 * </ul>
 *
 * The zone's settings come with the pour where the board's own file gives them ({@code
 * Pour.Fill}, from {@code io.Kicad}); without, the nets' clearance, the smallest trace as the least
 * width, and every pad joined solid. An estimate all the same: the CAD tool's fill has details
 * this does not follow (hatching, islands it removes, spokes at other angles). It changes nothing
 * of the routing.
 */
public final class Planes {
  private Planes() {}

  /** Debug ({@code -Dwe.planes.debug=NET}): each piece of that net's fill, with its area and bounds. */
  static final String DEBUG = System.getProperty("we.planes.debug");

  /**
   * One plane net: its pads, the groups they fall into, the size of the largest group, how many
   * pads are a group of their own, per layer with a pour of it the pieces its fill is in, and the
   * pads (ids) of every group but the largest, the smallest groups first. {@code groupOf}: for
   * every pad and via of the net on the board as routed (the router's own too), the group it is
   * in, as a number that says no more than which are together.
   */
  public record Count(
      int net,
      String name,
      int pads,
      int groups,
      int largest,
      int alone,
      Map<Integer, Integer> pieces,
      List<List<Integer>> cut,
      Map<Integer, Integer> groupOf) {
    /** The connections the CAD tool will count open for this net. */
    public int open() {
      return Math.max(0, groups - 1);
    }
  }

  private record Item(Geometry shape, int net, int kind) {}

  /**
   * The count for every plane net of {@code work} that has a pour in {@code given}. {@code given}:
   * the board as read (its pours, its pads); {@code work}: the board as routed, with the router's
   * own vias and stubs; the wires as drawn.
   */
  public static List<Count> count(
      Board given,
      Board work,
      Map<Integer, List<double[]>> lines,
      Map<Integer, Integer> wireNet,
      Map<Integer, Integer> wireLayer,
      Map<Integer, Double> wireCap) {
    List<Count> out = new ArrayList<>();
    Map<Integer, Map<Integer, List<Pour>>> pours = new TreeMap<>(); // net -> layer -> its pours
    for (Pour p : given.pours) {
      if (work.planeNets.contains(p.net())) {
        pours.computeIfAbsent(p.net(), k -> new TreeMap<>()).computeIfAbsent(p.layer(), k -> new ArrayList<>()).add(p);
      }
    }
    if (pours.isEmpty()) {
      return out;
    }
    Rules rules = work.rules;
    java.util.Set<Integer> givenPads = new java.util.HashSet<>();
    for (Pad p : given.pads) {
      givenPads.add(p.padId);
    }
    Geometry inside = Geo.buffer(given.outline, -Math.max(0.0, rules.edgeClearanceOrDefault() - rules.margin));
    // the copper of each layer, by net: pads and vias, fixed copper, the traces
    Map<Integer, List<Item>> copper = new LinkedHashMap<>();
    Map<Integer, STRtree> trees = new LinkedHashMap<>();
    Map<Integer, List<int[]>> wiresOn = new LinkedHashMap<>(); // layer -> {wire, net}
    for (int layer = 0; layer < work.layers.size(); layer++) {
      List<Item> items = new ArrayList<>();
      for (Pad p : work.padsOn(layer)) {
        items.add(new Item(p.shape, p.netId, p.isVia ? Locals.VIA : Locals.PAD));
      }
      for (Obstacle o : work.obstaclesOn(layer)) {
        // (a keepout is no copper: it holds traces and vias off, and a fill only if its rule area
        // says so, which the input does not tell)
        if (o.netId >= 0 || o.copper) {
          items.add(new Item(o.shape, o.netId, Locals.OTHER));
        }
      }
      copper.put(layer, items);
      wiresOn.put(layer, new ArrayList<>());
    }
    Map<Integer, Geometry> stroke = new LinkedHashMap<>();
    for (var e : lines.entrySet()) {
      int w = e.getKey();
      Integer layer = wireLayer.get(w);
      if (e.getValue().size() < 2 || layer == null || !copper.containsKey(layer)) {
        continue;
      }
      int net = wireNet.getOrDefault(w, -1);
      double width = Math.min(rules.width(net), wireCap.getOrDefault(w, Double.POSITIVE_INFINITY));
      Geometry s = Geo.buffer(Geo.line(e.getValue()), width / 2.0, 4);
      stroke.put(w, s);
      copper.get(layer).add(new Item(s, net, Locals.TRACK));
      wiresOn.get(layer).add(new int[] {w, net});
    }
    for (var e : copper.entrySet()) {
      STRtree tree = new STRtree();
      List<Item> items = e.getValue();
      for (int i = 0; i < items.size(); i++) {
        tree.insert(items.get(i).shape().getEnvelopeInternal(), i);
      }
      trees.put(e.getKey(), tree);
    }

    for (var byNet : pours.entrySet()) {
      int net = byNet.getKey();
      // nodes: the net's pads and vias (by pad id), its fixed copper and traces, the fill's pieces
      Map<Object, Integer> node = new LinkedHashMap<>();
      List<Integer> parent = new ArrayList<>();
      java.util.function.Function<Object, Integer> id =
          key ->
              node.computeIfAbsent(
                  key,
                  k -> {
                    parent.add(parent.size());
                    return parent.size() - 1;
                  });
      Map<Integer, Integer> pieces = new TreeMap<>();
      for (int layer = 0; layer < work.layers.size(); layer++) {
        // the net's own copper on this layer, each with the node it is
        List<Geometry> own = new ArrayList<>();
        List<Integer> ownNode = new ArrayList<>();
        for (Pad p : work.padsOn(layer)) {
          if (p.netId == net) {
            own.add(p.shape);
            ownNode.add(id.apply("pad" + p.padId));
          }
        }
        int k = 0;
        for (Obstacle o : work.obstaclesOn(layer)) {
          if (o.netId == net) {
            own.add(o.shape);
            ownNode.add(id.apply("fixed" + layer + "/" + k));
          }
          k++;
        }
        for (int[] w : wiresOn.get(layer)) {
          if (w[1] == net) {
            own.add(stroke.get(w[0]));
            ownNode.add(id.apply("wire" + w[0]));
          }
        }
        STRtree ownTree = new STRtree();
        for (int i = 0; i < own.size(); i++) {
          ownTree.insert(own.get(i).getEnvelopeInternal(), i);
        }
        // own copper that touches is one
        for (int i = 0; i < own.size(); i++) {
          for (Object j : ownTree.query(own.get(i).getEnvelopeInternal())) {
            int other = (Integer) j;
            if (other > i && own.get(i).intersects(own.get(other))) {
              join(parent, ownNode.get(i), ownNode.get(other));
            }
          }
        }
        List<Pour> here = byNet.getValue().get(layer);
        if (here == null) {
          continue;
        }
        // the pads of the board itself, which a fill may join through spokes (a via, a stub or a
        // trace is joined solid)
        List<Pad> real = new ArrayList<>();
        for (Pad p : work.padsOn(layer)) {
          if (p.netId == net && !p.isVia && givenPads.contains(p.padId)) {
            real.add(p);
          }
        }
        int n = 0;
        List<Geometry> made = new ArrayList<>();
        List<Integer> madeNode = new ArrayList<>();
        for (Pour pour : here) {
          Pour.Fill how = pour.fill();
          double least = how != null && how.least() > 0 ? how.least() : rules.baseWidth();
          double zone = how != null ? how.clearance() : 0.0;
          Geometry region = Geo.intersection(pour.outline(), inside);
          if (region.isEmpty()) {
            continue;
          }
          Envelope box = region.getEnvelopeInternal();
          box.expandBy(Math.max(rules.widestClearance(), zone) + 1.0);
          List<Geometry> foreign = new ArrayList<>();
          List<Item> items = copper.get(layer);
          Locals.Side mine =
              rules.local() ? Rules.side(net, Locals.OTHER, layer, rules.maskOf(pour.outline(), layer)) : null;
          for (Object i : trees.get(layer).query(box)) {
            Item it = items.get((Integer) i);
            if (it.net() == net) {
              continue;
            }
            // (the zone's own clearance or the two classes', the larger; a rule of the board's own
            // for the two goes before either)
            double keep = Math.max(zone, Math.max(rules.clearance(net), rules.clearance(it.net())) - rules.margin);
            if (mine != null) {
              double ruled = rules.ruled(mine, Rules.side(it.net(), it.kind(), layer, rules.maskOf(it.shape(), layer)));
              if (!Double.isNaN(ruled)) {
                keep = ruled - rules.margin;
              }
            }
            foreign.add(Geo.buffer(it.shape(), keep, 4));
          }
          Geometry holes = foreign.isEmpty() ? null : Geo.union(foreign);
          Geometry fill = holes == null ? region : Geo.difference(region, holes);
          // the pads joined through spokes, or not at all: the fill keeps a gap round each
          List<Pad> spoked = new ArrayList<>();
          List<Geometry> gaps = new ArrayList<>();
          if (how != null && how.join() != Pour.Join.SOLID) {
            for (Pad p : real) {
              boolean through = p.layers == null || p.layers.size() > 1;
              if (how.join() == Pour.Join.SPOKES_THROUGH && !through) {
                continue;
              }
              if (!p.shape.intersects(region)) {
                continue;
              }
              boolean none = how.join() == Pour.Join.NONE;
              gaps.add(Geo.buffer(p.shape, none ? Math.max(zone, rules.clearance(net) - rules.margin) : how.gap(), 4));
              if (!none && how.gap() > 0 && how.spoke() > 0) {
                spoked.add(p);
              }
            }
          }
          if (!gaps.isEmpty()) {
            fill = Geo.difference(fill, Geo.union(gaps));
          }
          // (what is narrower than the least width is no copper)
          fill = Geo.buffer(Geo.buffer(fill, -least / 2.0, 4), least / 2.0, 4);
          if (!spoked.isEmpty()) {
            // a spoke is laid where its far end lands in the fill; another net's copper across it
            // still cuts it
            PreparedGeometry reached = PreparedGeometryFactory.prepare(fill);
            List<Geometry> spokes = new ArrayList<>();
            for (Pad p : spoked) {
              spokes.addAll(spokes(p, how, reached));
            }
            if (!spokes.isEmpty()) {
              spokes.add(fill);
              fill = Geo.union(spokes);
              if (holes != null) {
                fill = Geo.difference(fill, holes);
              }
              fill = Geo.buffer(Geo.buffer(fill, -least / 2.0, 4), least / 2.0, 4);
            }
          }
          for (Polygon piece : Geo.polygons(fill)) {
            if (piece.getArea() < least * least / 4.0) {
              continue;
            }
            int me = id.apply("piece" + layer + "/" + n++);
            if (DEBUG != null && DEBUG.equals(given.netNames.get(net))) {
              Envelope at = piece.getEnvelopeInternal();
              System.err.printf(
                  "planes-debug %s layer %d piece %d: area %.3f, x %.2f..%.2f y %.2f..%.2f%n",
                  DEBUG, layer, n - 1, piece.getArea(), at.getMinX(), at.getMaxX(), at.getMinY(), at.getMaxY());
            }
            PreparedGeometry prep = PreparedGeometryFactory.prepare(piece);
            for (Object j : ownTree.query(piece.getEnvelopeInternal())) {
              int i = (Integer) j;
              if (prep.intersects(own.get(i))) {
                join(parent, me, ownNode.get(i));
                if (DEBUG != null && DEBUG.equals(given.netNames.get(net))) {
                  String what = "?";
                  for (var e : node.entrySet()) {
                    if (e.getValue().equals(ownNode.get(i))) {
                      what = String.valueOf(e.getKey());
                    }
                  }
                  double[] c = Geo.centroid(own.get(i));
                  System.err.printf("planes-debug   piece %d touches %s at %.2f,%.2f%n", n - 1, what, c[0], c[1]);
                }
              }
            }
            // (two pours of the net on one layer whose fills touch are one copper)
            for (int q = 0; q < made.size(); q++) {
              if (prep.intersects(made.get(q))) {
                join(parent, me, madeNode.get(q));
              }
            }
            made.add(piece);
            madeNode.add(me);
          }
        }
        pieces.put(layer, n);
      }
      // the pads of the board as given, by group
      Map<Integer, Integer> size = new LinkedHashMap<>();
      Map<Integer, List<Integer>> members = new LinkedHashMap<>();
      int pads = 0;
      for (Pad p : given.pads) {
        if (p.netId != net) {
          continue;
        }
        pads++;
        Integer at = node.get("pad" + p.padId);
        int root = at == null ? -1 - p.padId : find(parent, at);
        size.merge(root, 1, Integer::sum);
        members.computeIfAbsent(root, k -> new ArrayList<>()).add(p.padId);
      }
      int largest = 0;
      int alone = 0;
      for (int s : size.values()) {
        largest = Math.max(largest, s);
        alone += s == 1 ? 1 : 0;
      }
      List<List<Integer>> cut = new ArrayList<>(members.values());
      cut.sort((a, b) -> a.size() != b.size() ? Integer.compare(a.size(), b.size()) : Integer.compare(a.get(0), b.get(0)));
      if (!cut.isEmpty()) {
        cut.remove(cut.size() - 1); // (the largest: what the others are cut off from)
      }
      Map<Integer, Integer> groupOf = new LinkedHashMap<>();
      for (Pad p : work.pads) {
        Integer at = p.netId == net ? node.get("pad" + p.padId) : null;
        if (at != null) {
          groupOf.put(p.padId, find(parent, at));
        }
      }
      out.add(
          new Count(net, given.netNames.getOrDefault(net, "net " + net), pads, size.size(), largest, alone, pieces, cut, groupOf));
    }
    return out;
  }

  /**
   * The spokes of a pad's thermal relief that are laid: one from its middle along each of the four
   * directions of its own sides, as wide as the zone says (no wider than the pad), out across the
   * gap; laid where its far end lands in the fill.
   */
  private static List<Geometry> spokes(Pad p, Pour.Fill how, PreparedGeometry fill) {
    List<Geometry> out = new ArrayList<>();
    Geometry box = org.locationtech.jts.algorithm.MinimumDiameter.getMinimumRectangle(p.shape);
    org.locationtech.jts.geom.Coordinate[] c = box.getCoordinates();
    if (c.length < 5) {
      return out;
    }
    double cx = (c[0].x + c[2].x) / 2.0;
    double cy = (c[0].y + c[2].y) / 2.0;
    double[][] side = {{c[1].x - c[0].x, c[1].y - c[0].y}, {c[2].x - c[1].x, c[2].y - c[1].y}};
    for (int k = 0; k < 2; k++) {
      double len = Math.hypot(side[k][0], side[k][1]);
      double across = Math.hypot(side[1 - k][0], side[1 - k][1]);
      if (len < 1e-9) {
        continue;
      }
      double ux = side[k][0] / len;
      double uy = side[k][1] / len;
      double half = Math.min(how.spoke(), across) / 2.0;
      double reach = len / 2.0 + how.gap() + 0.02;
      for (int sign = -1; sign <= 1; sign += 2) {
        double tx = cx + sign * ux * reach;
        double ty = cy + sign * uy * reach;
        if (!fill.contains(Geo.point(tx, ty))) {
          continue;
        }
        double nx = -uy * half;
        double ny = ux * half;
        out.add(
            Geo.polygon(
                List.of(
                    new double[] {cx + nx, cy + ny},
                    new double[] {tx + nx, ty + ny},
                    new double[] {tx - nx, ty - ny},
                    new double[] {cx - nx, cy - ny})));
      }
    }
    return out;
  }

  private static int find(List<Integer> parent, int i) {
    while (parent.get(i) != i) {
      parent.set(i, parent.get(parent.get(i)));
      i = parent.get(i);
    }
    return i;
  }

  private static void join(List<Integer> parent, int a, int b) {
    int ra = find(parent, a);
    int rb = find(parent, b);
    if (ra != rb) {
      parent.set(Math.max(ra, rb), Math.min(ra, rb));
    }
  }

  /** The count in words, one line a net (nothing for a board without such nets). */
  public static List<String> said(List<Count> counts, Board board) {
    List<String> out = new ArrayList<>();
    for (Count c : counts) {
      StringBuilder s = new StringBuilder();
      s.append(c.name()).append(": ").append(c.pads()).append(c.pads() == 1 ? " pad" : " pads");
      if (c.groups() <= 1) {
        s.append(", joined");
      } else {
        s.append(" in ").append(c.groups()).append(" groups (").append(c.open()).append(" open; the largest ")
            .append(c.largest()).append(", ").append(c.alone()).append(" alone)");
      }
      if (!c.pieces().isEmpty()) {
        s.append("; its fill in ");
        boolean first = true;
        for (var e : c.pieces().entrySet()) {
          s.append(first ? "" : ", ").append(e.getValue()).append(" on ").append(board.layers.get(e.getKey()));
          first = false;
        }
        s.append(c.pieces().size() == 1 && c.pieces().values().iterator().next() == 1 ? " piece" : " pieces");
      }
      if (!c.cut().isEmpty()) {
        // the pads cut off, a group at a time, the first few
        Map<Integer, String> names = new LinkedHashMap<>();
        for (Pad p : board.pads) {
          names.put(p.padId, p.name == null || p.name.isEmpty() ? "pad " + p.padId : p.name);
        }
        s.append("; cut off: ");
        int shown = 0;
        for (List<Integer> g : c.cut()) {
          if (shown == 12) {
            s.append(" ... (").append(c.cut().size() - shown).append(" more)");
            break;
          }
          s.append(shown == 0 ? "" : " | ");
          for (int i = 0; i < g.size() && i < 4; i++) {
            s.append(i == 0 ? "" : " ").append(names.getOrDefault(g.get(i), "pad " + g.get(i)));
          }
          if (g.size() > 4) {
            s.append(" +").append(g.size() - 4);
          }
          shown++;
        }
      }
      out.add(s.toString());
    }
    return out;
  }
}
