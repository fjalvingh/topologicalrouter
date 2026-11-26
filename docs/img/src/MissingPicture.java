import java.nio.file.*;
import java.util.*;
import org.locationtech.jts.geom.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.geom.*;
import to.etc.weaveengine.topo.*;
import to.etc.weaveengine.realize.*;

/** One missing-disc violation found by FindMissing, drawn: whole board, then a zoom. */
public class MissingPicture {
  static double S, ox, oy, x0, y0;
  static double X(double x) { return ox + (x - x0) * S; }
  static double Y(double y) { return oy + (y - y0) * S; }
  static final String[] COL = {"#888", "#2e9e44", "#9b37c4", "#c9a227", "#3c7be0", "#e07b39", "#18a3a3", "#b0306a", "#6b6b6b"};

  public static void main(String[] a) throws Exception {
    long seed = Long.parseLong(a[1]);
    int n = Integer.parseInt(a[2]), wa = Integer.parseInt(a[3]), wb = Integer.parseInt(a[4]), vb = Integer.parseInt(a[5]);
    Board b = FindMissing.board(seed, n);
    PlanarMap m = PlanarMap.build(b, 0);
    TopoState st = FindMissing.route(b, m, n);
    Relax.Realized r0 = Relax.realize(st, b, 0), r4 = Relax.realize(st, b, 4);
    Drc.Violation v = null;
    for (Drc.Violation x : r0.violations()) if (x.kind.equals("spacing") && ((x.wires[0] == wa && x.wires[1] == wb) || (x.wires[0] == wb && x.wires[1] == wa))) v = x;
    System.out.printf(Locale.ROOT, "violation %s wires %s at %.3f %.3f distance %.3f required %.3f; after repair %d%n", v.kind, Arrays.toString(v.wires), v.at[0], v.at[1], v.distance, v.required, r4.violations().size());
    for (Drc.Violation x : r4.violations()) System.out.printf(Locale.ROOT, "  after: %s %s at %.3f %.3f short %.3f%n", x.kind, Arrays.toString(x.wires), x.at[0], x.at[1], x.required - x.distance);
    Set<Integer> triA = new HashSet<>();
    for (Step p : st.wirePath.get(wa)) if (p.tri() >= 0) triA.add(p.tri());

    StringBuilder s = new StringBuilder();
    double W = 900, H = 1180;
    s.append(String.format(Locale.ROOT, "<svg xmlns='http://www.w3.org/2000/svg' width='%.0f' height='%.0f' viewBox='0 0 %.0f %.0f' font-family='sans-serif'>%n<rect width='%.0f' height='%.0f' fill='white'/>%n", W, H, W, H, W, H));
    // panel 1: whole board
    S = 105; ox = 30; oy = 60; x0 = 0; y0 = 0;
    s.append(String.format(Locale.ROOT, "<text x='30' y='24' font-size='15' font-weight='bold'>1. A small board, every gate within capacity, drawn by Relax with no repair</text>%n"));
    s.append(String.format(Locale.ROOT, "<text x='30' y='44' font-size='12.5'>Each colour is one net's trace. The red circle marks the one spacing violation: wire %d (green band) and wire %d (purple band).</text>%n", wa, wb));
    draw(s, b, m, st, r0, triA, wa, wb, vb, v, 8.0, 5.0, false);
    // panel 2: zoom
    double zx = v.at[0], zy = v.at[1], half = 1.0;
    S = 400; ox = 30; oy = 680; x0 = zx - half * 1.05; y0 = zy - half * 0.6;
    s.append(String.format(Locale.ROOT, "<text x='30' y='630' font-size='15' font-weight='bold'>2. Zoomed in: the shaded triangles are the only ones wire %d's discs come from</text>%n", wa));
    s.append(String.format(Locale.ROOT, "<text x='30' y='650' font-size='12.5'>Wire %d bends round the ringed vertex; it is no corner of a shaded triangle, so wire %d never gets the 0.4 mm disc there (dashed) and cuts inside it.</text>%n", wb, wa));
    s.append(String.format(Locale.ROOT, "<text x='30' y='668' font-size='12.5'>They come %.3f mm apart where %.3f is asked. The drawing's own repair (4 rounds) %s.</text>%n", v.distance, v.required,
        r4.violations().isEmpty() ? "mends this one" : "leaves " + r4.violations().size() + " violation(s)"));
    s.append(String.format(Locale.ROOT, "<clipPath id='z'><rect x='30' y='680' width='840' height='480'/></clipPath><g clip-path='url(#z)'>%n"));
    draw(s, b, m, st, r0, triA, wa, wb, vb, v, 8.0, 5.0, true);
    s.append("</g>\n");
    s.append(String.format(Locale.ROOT, "<rect x='30' y='680' width='840' height='480' fill='none' stroke='#333'/>%n"));
    s.append("</svg>\n");
    Files.writeString(Path.of(a[0]), s);
  }

  static void draw(StringBuilder s, Board b, PlanarMap m, TopoState st, Relax.Realized r, Set<Integer> triA, int wa, int wb, int vb, Drc.Violation v, double bw, double bh, boolean zoom) {
    Rules rules = b.rules;
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='%.1f' height='%.1f' fill='#f4f4f4' stroke='#333' stroke-width='2'/>%n", X(0), Y(0), bw * S, bh * S));
    for (int t : triA) {
      s.append("<polygon fill='#cfe8d4' stroke='none' points='");
      for (int k = 0; k < 3; k++) { int q = m.triV[3 * t + k]; s.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(m.vx[q]), Y(m.vy[q]))); }
      s.append("'/>\n");
    }
    for (Pad p : b.pads) s.append(path(Inflate.inflate(p.shape, rules.inflation()), "fill='#e0e0e0' fill-opacity='0.85' stroke='none'"));
    for (int e = 0; e < m.numEdges; e++) {
      int u = m.edgeV[2 * e], q = m.edgeV[2 * e + 1];
      s.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='#9db9e0' stroke-width='%.1f'/>%n", X(m.vx[u]), Y(m.vy[u]), X(m.vx[q]), Y(m.vy[q]), zoom ? 1.2 : 0.6));
    }
    for (Pad p : b.pads) s.append(path(p.shape, "fill='#d98c2b' stroke='#8a5410' stroke-width='1'"));
    for (var e : r.polylines().entrySet()) {
      int w = e.getKey();
      String c = w == wa ? "#2e9e44" : w == wb ? "#9b37c4" : "#9a9a9a";
      StringBuilder pts = new StringBuilder();
      for (double[] p : e.getValue()) pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(p[0]), Y(p[1])));
      if (w == wa || w == wb)
        s.append("<polyline fill='none' stroke='" + c + "' stroke-opacity='0.13' stroke-linejoin='round' stroke-linecap='round' stroke-width='" + (rules.traceWidth + 2 * rules.clearance) * S + "' points='" + pts + "'/>\n");
      s.append("<polyline fill='none' stroke='" + c + "' stroke-opacity='0.8' stroke-linejoin='round' stroke-linecap='round' stroke-width='" + rules.traceWidth * S + "' points='" + pts + "'/>\n");
      s.append("<polyline fill='none' stroke='#111' stroke-width='" + (zoom ? 1.2 : 0.7) + "' points='" + pts + "'/>\n");
    }
    for (int q = 0; q < m.numVertices; q++) s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='#333'/>%n", X(m.vx[q]), Y(m.vy[q]), zoom ? 3.5 : 1.8));
    s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='#9b37c4' stroke-width='3'/>%n", X(m.vx[vb]), Y(m.vy[vb]), zoom ? 12.0 : 6.0));
    if (zoom) s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='#2e9e44' stroke-width='2' stroke-dasharray='6 4'/>%n", X(m.vx[vb]), Y(m.vy[vb]), rules.pitch() * S));
    s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='#d62728' stroke-width='%.1f'/>%n", X(v.at[0]), Y(v.at[1]), zoom ? 40.0 : 16.0, zoom ? 3.0 : 2.5));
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
    Coordinate[] c = r.getCoordinates();
    for (int i = 0; i < c.length; i++) d.append(String.format(Locale.ROOT, "%s%.1f,%.1f ", i == 0 ? "M" : "L", X(c[i].x), Y(c[i].y)));
    d.append("Z ");
  }
}
