import java.nio.file.*;
import java.util.*;
import org.locationtech.jts.geom.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.geom.*;
import to.etc.weaveengine.topo.*;
import to.etc.weaveengine.realize.Relax;

/** Two wires drawn by the router's own Relax: the discs they are pulled against. */
public class RelaxPicture {
  static final double S = 100, M = 24, BW = 8.0, BH = 4.0;
  static double X(double x) { return M + x * S; }
  static double Y(double y) { return M + 30 + y * S; }

  public static void main(String[] a) throws Exception {
    Rules rules = new Rules();
    Board b = Board.rectangle(BW, BH, rules, List.of("F.Cu"));
    b.pads.add(Pad.rect(0, 0.8, 2.4, 0.6, 0.3, 1));
    b.pads.add(Pad.rect(1, 2.2, 3.1, 0.6, 0.3, 7));
    b.pads.add(Pad.rect(2, 7.2, 2.4, 0.6, 0.3, 1));
    b.pads.add(Pad.rect(3, 5.8, 3.1, 0.6, 0.3, 7));
    b.pads.add(Pad.circle(4, 4.0, 3.35, 0.35, 2));
    PlanarMap m = PlanarMap.build(b, 0);
    TopoState st = new TopoState(m);
    st.insert(1, Search.route(m, st, 0, 2).steps, 1.0, 1);
    st.insert(2, Search.route(m, st, 1, 3).steps, 1.0, 7);
    Relax.Realized r = Relax.realize(st, b);
    System.out.println("violations " + r.violations().size());
    double pitch = rules.pitch();

    StringBuilder s = new StringBuilder();
    double w = 2 * M + BW * S, h = 2 * M + 30 + BH * S + 90;
    s.append(String.format(Locale.ROOT, "<svg xmlns='http://www.w3.org/2000/svg' width='%.0f' height='%.0f' viewBox='0 0 %.0f %.0f' font-family='sans-serif'>%n<rect width='%.0f' height='%.0f' fill='white'/>%n", w, h, w, h, w, h));
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='14' font-weight='bold'>Two wires drawn by Relax.realize: each pulled taut against discs at the vertices it passes</text>%n", X(0), M + 14.0));
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='%.1f' height='%.1f' fill='#f4f4f4' stroke='#333' stroke-width='2'/>%n", X(0), Y(0), BW * S, BH * S));
    for (Pad p : b.pads) s.append(path(Inflate.inflate(p.shape, rules.inflation()), "fill='#e2e2e2' stroke='none'"));
    for (int e = 0; e < m.numEdges; e++) {
      int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
      s.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='#9db9e0' stroke-width='0.7'/>%n", X(m.vx[u]), Y(m.vy[u]), X(m.vx[v]), Y(m.vy[v])));
    }
    for (Pad p : b.pads) s.append(path(p.shape, "fill='#d98c2b' stroke='#8a5410' stroke-width='1'"));
    String[] col = {"", "#2e9e44", "#9b37c4"};
    // discs: for each wire, each gate it crosses, each end vertex: the spacings of the wires between
    for (int wi = 1; wi <= 2; wi++) {
      List<double[]> line = r.polylines().get(wi);
      Map<Integer, Double> disc = new TreeMap<>();
      for (Step stp : st.wirePath.get(wi)) {
        int e = stp.edge();
        if (m.edgeKind[e] != 0) continue;
        int[] ord = st.gateOrder.get(e).toArray();
        int k = 0; for (int i = 0; i < ord.length; i++) if (ord[i] == wi) k = i;
        int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
        disc.merge(u, k * pitch, Math::max);
        disc.merge(v, (ord.length - 1 - k) * pitch, Math::max);
      }
      for (var d : disc.entrySet()) {
        double vx = m.vx[d.getKey()], vy = m.vy[d.getKey()], rad = d.getValue();
        double dist = distance(line, vx, vy);
        if (Math.abs(dist - rad) > 0.01) continue; // only the discs the trace touches
        if (rad > 0) s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='%.1f' fill='none' stroke='%s' stroke-width='1.6' stroke-dasharray='5 3'/>%n", X(vx), Y(vy), rad * S, col[wi]));
        s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='5' fill='none' stroke='%s' stroke-width='2'/>%n", X(vx), Y(vy), col[wi]));
      }
    }
    for (int wi = 1; wi <= 2; wi++) {
      StringBuilder pts = new StringBuilder();
      for (double[] p : r.polylines().get(wi)) pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(p[0]), Y(p[1])));
      s.append("<polyline fill='none' stroke='" + col[wi] + "' stroke-opacity='0.12' stroke-linejoin='round' stroke-linecap='round' stroke-width='" + (rules.traceWidth + 2 * rules.clearance) * S + "' points='" + pts + "'/>\n");
      s.append("<polyline fill='none' stroke='" + col[wi] + "' stroke-opacity='0.75' stroke-linejoin='round' stroke-linecap='round' stroke-width='" + rules.traceWidth * S + "' points='" + pts + "'/>\n");
      s.append("<polyline fill='none' stroke='#111' stroke-width='0.8' points='" + pts + "'/>\n");
    }
    for (int v = 0; v < m.numVertices; v++) s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='2' fill='#333'/>%n", X(m.vx[v]), Y(m.vy[v])));
    double ly = Y(BH) + 26;
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='12.5'>Green: net 1, searched first. Purple: net 7, searched second, nearer the round pad than green on every gate they share.</text>%n", X(0), ly));
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='12.5'>Solid band: the 0.2 mm trace; faint band: its 0.2 mm clearance. Small rings: vertices a trace is held against;</text>%n", X(0), ly + 20));
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='12.5'>dashed circle: the disc there, 0.4 mm per wire between trace and vertex. Grey: no centre line. Check: %d violation(s).</text>%n", X(0), ly + 40, r.violations().size()));
    s.append("</svg>\n");
    Files.writeString(Path.of(a[0]), s);
  }

  static double distance(List<double[]> line, double x, double y) {
    double best = Double.POSITIVE_INFINITY;
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] p = line.get(i), q = line.get(i + 1);
      double dx = q[0] - p[0], dy = q[1] - p[1], l2 = dx * dx + dy * dy;
      double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((x - p[0]) * dx + (y - p[1]) * dy) / l2));
      best = Math.min(best, Math.hypot(p[0] + t * dx - x, p[1] + t * dy - y));
    }
    return best;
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
