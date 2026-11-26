import java.nio.file.*;
import java.util.*;
import org.locationtech.jts.geom.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.geom.*;
import to.etc.weaveengine.topo.*;

/** A via site entering the map: before, split, flipped and made a via. */
public class ViaPicture {
  static final double S = 95, M = 24, BW = 8.0, BH = 5.0, PH = 2 * 24 + 5.0 * 95 + 40;
  static double oy;
  static double X(double x) { return M + x * S; }
  static double Y(double y) { return oy + M + 30 + y * S; }

  public static void main(String[] a) throws Exception {
    Rules rules = new Rules();
    Board b = Board.rectangle(BW, BH, rules, List.of("F.Cu"));
    b.pads.add(Pad.rect(0, 1.0, 2.5, 1.0, 0.8, 1));
    b.pads.add(Pad.rect(1, 7.0, 2.5, 1.0, 0.8, 1));
    b.pads.add(Pad.circle(2, 4.0, 1.2, 0.35, 2));
    b.pads.add(Pad.circle(3, 4.0, 3.8, 0.35, 3));
    PlanarMap m = PlanarMap.build(b, 0);
    TopoState st = new TopoState(m);
    var rA = Search.route(m, st, 0, 1);
    st.insert(1, rA.steps);
    if (a[1].equals("scan")) {
      for (double x = 0.5; x < BW; x += 0.25) for (double y = 0.5; y < BH; y += 0.25) {
        PlanarMap m2 = m.copy(); TopoState st2 = st.copy(m2);
        double[] q = {x + 0.013, y + 0.011};
        int t2 = -1;
        for (int t = 0; t < m2.numTriangles; t++) if (Sites.room(m2, t, q) > 0) t2 = t;
        if (t2 < 0) continue;
        try {
          Site s2 = Sites.create(m2, st2, t2, q, null, Sites.SITE_RADIUS, false);
          int f = Sites.legalise(m2, st2, s2);
          boolean ok = Sites.fits(m2, st2, s2, Sites.keepOff(rules, 4));
          int onA = 0; for (int e : s2.spokes) if (st2.load[e] > 0) onA++;
          System.out.printf(Locale.ROOT, "%.3f %.3f fits " + ok + " flips %d spokes %d wire-on-spokes %d%n", q[0], q[1], f, s2.spokes.size(), onA);
        } catch (RuntimeException ex) { }
      }
      return;
    }
    double[] pt = {Double.parseDouble(a[1]), Double.parseDouble(a[2])};

    StringBuilder s = new StringBuilder();
    double w = 2 * M + BW * S, h = 3 * PH + 60;
    s.append(String.format(Locale.ROOT, "<svg xmlns='http://www.w3.org/2000/svg' width='%.0f' height='%.0f' viewBox='0 0 %.0f %.0f' font-family='sans-serif'>%n<rect width='%.0f' height='%.0f' fill='white'/>%n", w, h, w, h, w, h));
    oy = 0;
    panel(s, b, m, st, null, "1. Before: wire A (green) from pad to pad. The via is to go at the cross.", pt, rules);
    int t = locate(m, pt);
    Site site = Sites.create(m, st, t, pt, null, Sites.SITE_RADIUS, false);
    oy = PH;
    panel(s, b, m, st, site, "2. Site created: its triangle split in six round a 2 µm hole; two spokes to each old corner (drawn as one).", pt, rules);
    int flips = Sites.legalise(m, st, site);
    double keep = Sites.keepOff(rules, 4);
    boolean fits = Sites.fits(m, st, site, keep);
    if (fits) Sites.setNet(m, st, site, 4, keep);
    oy = 2 * PH;
    panel(s, b, m, st, site, String.format(Locale.ROOT, "3. Edges flipped (%d) to Delaunay, site made a via of net 4: spokes to its real neighbours, room less %.2f mm", flips, keep), pt, rules);
    // legend
    double ly = 3 * PH + 20;
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='12'>blue: gates with capacity (rounded down; under 1 with one decimal); dark blue: the site's spokes; purple circles: via copper and the keep-off of a foreign centre line</text>", X(0), ly));
    s.append("</svg>\n");
    Files.writeString(Path.of(a[0]), s);
    System.out.printf("triangle %d, flips %d, keep %.3f, fits %s, spokes %d%n", t, flips, keep, fits, site.spokes.size());
    for (int e : site.spokes) System.out.printf("  spoke %d width %.3f cap %.2f load %.1f%n", e, m.edgeWidth[e], st.cap[e], st.load[e]);
  }

  static int locate(PlanarMap m, double[] p) {
    for (int t = 0; t < m.numTriangles; t++) if (Sites.room(m, t, p) > 0) return t;
    throw new IllegalStateException();
  }

  static void panel(StringBuilder s, Board b, PlanarMap m, TopoState st, Site site, String title, double[] pt, Rules rules) {
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='14' font-weight='bold'>%s</text>%n", X(0), oy + M + 14, title));
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='%.1f' height='%.1f' fill='#f4f4f4' stroke='#333' stroke-width='2'/>%n", X(0), Y(0), BW * S, BH * S));
    for (int t = 0; t < m.numTriangles; t++) {
      if (m.triV[3 * t] < 0) continue;
      s.append("<polygon fill='#eaf2fb' stroke='none' points='");
      for (int k = 0; k < 3; k++) { int v = m.triV[3 * t + k]; s.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(m.vx[v]), Y(m.vy[v]))); }
      s.append("'/>\n");
    }
    for (Pad p : b.pads) s.append(path(Inflate.inflate(p.shape, rules.inflation()), "fill='#d9d9d9' stroke='none'"));
    for (Pad p : b.pads) s.append(path(p.shape, "fill='#d98c2b' stroke='#8a5410' stroke-width='1'"));
    Set<Integer> spokes = site == null ? Set.of() : new HashSet<>(site.spokes);
    for (int e = 0; e < m.numEdges; e++) {
      int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
      if (u < 0 || m.vx[u] > 1e6 || m.vx[v] > 1e6) continue;
      if (m.edgeT[2 * e] < 0 && m.edgeT[2 * e + 1] < 0) continue;
      String sty = switch (m.edgeKind[e]) {
        case 0 -> spokes.contains(e) ? "stroke='#1d4f99' stroke-width='2.2'" : "stroke='#3c7be0' stroke-width='1.1'";
        case 1 -> "stroke='#222' stroke-width='2.5'";
        default -> "stroke='#c0392b' stroke-width='3'";
      };
      s.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' %s/>%n", X(m.vx[u]), Y(m.vy[u]), X(m.vx[v]), Y(m.vy[v]), sty));
    }
    // wire A through its slots
    StringBuilder pts = new StringBuilder();
    double[] c0 = b.pads.get(0).centre();
    pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(c0[0]), Y(c0[1])));
    for (Step stp : st.wirePath.get(1)) {
      int e = stp.edge();
      if (m.edgeKind[e] != 0) continue;
      var ord = st.gateOrder.get(e);
      int n = ord.size(), k = 0;
      for (int i = 0; i < n; i++) if (ord.get(i) == 1) k = i;
      int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
      double f = (k + 1.0) / (n + 1.0);
      if (site != null && site.active() && spokes.contains(e)) { // beyond the via's keep-off
        boolean uIsHole = site.verts[0] == u || site.verts[1] == u || site.verts[2] == u;
        double len = Math.hypot(m.vx[v] - m.vx[u], m.vy[v] - m.vy[u]);
        double d = site.keep + (k + 0.5) * (len - site.keep) / n;
        f = uIsHole ? d / len : 1.0 - d / len;
      }
      pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(m.vx[u] + f * (m.vx[v] - m.vx[u])), Y(m.vy[u] + f * (m.vy[v] - m.vy[u]))));
    }
    double[] c1 = b.pads.get(1).centre();
    pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(c1[0]), Y(c1[1])));
    s.append("<polyline fill='none' stroke='#2e9e44' stroke-width='2.5' stroke-dasharray='7 4' points='" + pts + "'/>\n");
    // capacities
    for (int e = 0; e < m.numEdges; e++) {
      int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
      if (m.edgeKind[e] != 0 || u < 0 || m.vx[u] > 1e6 || m.vx[v] > 1e6) continue;
      if (m.edgeT[2 * e] < 0 && m.edgeT[2 * e + 1] < 0) continue;
      double c = st.cap[e];
      String txt = c < 1.0 - 1e-9 ? String.format(Locale.ROOT, "%.1f", c) : Integer.toString((int) Math.floor(c + 1e-9));
      boolean sp = spokes.contains(e);
      double fx = sp ? 0.6 : 0.5;
      double mx = m.vx[u] + fx * (m.vx[v] - m.vx[u]), my = m.vy[u] + fx * (m.vy[v] - m.vy[u]);
      if (sp && site != null) { // label further out on the spoke, away from the crowded hole
        int far = site.verts[0] == u || site.verts[1] == u || site.verts[2] == u ? v : u;
        mx = pt[0] + 0.55 * (m.vx[far] - pt[0]); my = pt[1] + 0.55 * (m.vy[far] - pt[1]);
      }
      s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='%d' fill='%s' text-anchor='middle' stroke='white' stroke-width='3' paint-order='stroke'%s>%s</text>%n",
          X(mx), Y(my) + 3.5, sp ? 12 : 10, sp ? "#0b2f66" : "#1d4f99", sp ? " font-weight='bold'" : "", txt));
    }
    for (int v = 0; v < m.numVertices; v++) {
      if (m.vx[v] > 1e6) continue;
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='2.4' fill='#111'/>%n", X(m.vx[v]), Y(m.vy[v])));
    }
    if (site == null) {
      s.append(String.format(Locale.ROOT, "<path d='M%.1f,%.1f l10,10 m0,-10 l-10,10' stroke='#9b37c4' stroke-width='2.5'/>%n", X(pt[0]) - 5, Y(pt[1]) - 5));
    } else if (site.active()) {
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='#9b37c4' stroke-width='1.6' stroke-dasharray='4 3'/>%n", X(pt[0]), Y(pt[1]), rules.viaDiameter / 2 * S));
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='#9b37c4' stroke-width='1' stroke-dasharray='2 3'/>%n", X(pt[0]), Y(pt[1]), site.keep * S));
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='4' fill='#9b37c4'/>%n", X(pt[0]), Y(pt[1])));
    } else {
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='4' fill='none' stroke='#9b37c4' stroke-width='2'/>%n", X(pt[0]), Y(pt[1])));
    }
  }

  static String path(Geometry g, String style) {
    StringBuilder d = new StringBuilder();
    for (int i = 0; i < g.getNumGeometries(); i++) {
      Polygon p = (Polygon) g.getGeometryN(i);
      ring(d, p.getExteriorRing());
      for (int k = 0; k < p.getNumInteriorRing(); k++) ring(d, p.getInteriorRingN(k));
    }
    return "<path fill-rule='evenodd' " + style + " d='" + d + "'/>\n";
  }

  static void ring(StringBuilder d, LineString r) {
    for (Coordinate c : r.getCoordinates()) d.append(String.format(Locale.ROOT, "%s%.1f,%.1f ", d.length() == 0 || d.charAt(d.length() - 2) == 'Z' ? "M" : "L", X(c.x), Y(c.y)));
    d.append("Z ");
  }
}
