import java.nio.file.*;
import java.util.*;
import org.locationtech.jts.geom.*;
import to.etc.weaveengine.board.*;
import to.etc.weaveengine.geom.*;
import to.etc.weaveengine.topo.PlanarMap;

/** A small board's map drawn from the router's own triangulation. */
public class RoutePicture {
  static final double S = 110; // px per mm
  static final double M = 30;  // margin px
  static double X(double x) { return M + x * S; }
  static double Y(double y) { return M + y * S; }

  public static void main(String[] a) throws Exception {
    Rules rules = new Rules(); // trace 0.2, clearance 0.2: grown by 0.3
    Board b = Board.rectangle(7.0, 4.0, rules, List.of("F.Cu"));
    b.pads.add(Pad.rect(0, 1.6, 2.0, 1.2, 0.8, 1));          // a rectangular pad
    b.pads.add(Pad.circle(1, 3.6, 1.1, 0.35, 2));            // two round pads
    b.pads.add(Pad.circle(2, 3.6, 2.9, 0.35, 3));
    b.pads.add(Pad.rect(3, 5.6, 1.6, 0.5, 0.35, 4));         // two pads 0.45 apart: their grown
    b.pads.add(Pad.rect(4, 5.6, 2.4, 0.5, 0.35, 5));         // shapes overlap, one obstacle
    b.pads.add(Pad.circle(5, 0.55, 3.45, 0.25, 6));
    b.pads.add(Pad.circle(6, 6.45, 0.55, 0.25, 6));
    b.pads.get(3).netId = 1;
    PlanarMap m = PlanarMap.build(b, 0);
    to.etc.weaveengine.topo.TopoState st = new to.etc.weaveengine.topo.TopoState(m);
    var rA = to.etc.weaveengine.topo.Search.route(m, st, 0, 3);
    st.insert(1, rA.steps);
    var rB = to.etc.weaveengine.topo.Search.route(m, st, 5, 6);
    st.insert(2, rB.steps);
    System.out.println("A gates " + java.util.Arrays.toString(rA.gates()) + "\nB gates " + java.util.Arrays.toString(rB.gates()));

    StringBuilder s = new StringBuilder();
    double w = 2 * M + 7 * S, h = 2 * M + 4 * S + 130;
    s.append(String.format(Locale.ROOT,
        "<svg xmlns='http://www.w3.org/2000/svg' width='%.0f' height='%.0f' viewBox='0 0 %.0f %.0f' font-family='sans-serif'>%n", w, h, w, h));
    s.append(String.format(Locale.ROOT, "<rect width='%.0f' height='%.0f' fill='white'/>%n", w, h));
    // board edge
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='%.1f' height='%.1f' fill='#f4f4f4' stroke='#333' stroke-width='2'/>%n",
        X(0), Y(0), 7 * S, 4 * S));
    // triangles (free space), light fill
    for (int t = 0; t < m.numTriangles; t++) {
      s.append("<polygon fill='#eaf2fb' stroke='none' points='");
      for (int k = 0; k < 3; k++) {
        int v = m.triV[3 * t + k];
        s.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(m.vx[v]), Y(m.vy[v])));
      }
      s.append("'/>\n");
    }
    // grown outlines (the holes), hatched grey
    for (Pad p : b.pads) {
      Geometry g = Inflate.inflate(p.shape, rules.inflation());
      s.append(path(g, "fill='#d9d9d9' fill-opacity='0.8' stroke='none'"));
    }
    // real copper
    for (Pad p : b.pads) {
      s.append(path(p.shape, "fill='#d98c2b' stroke='#8a5410' stroke-width='1'"));
    }
    // edges by kind
    for (int e = 0; e < m.numEdges; e++) {
      int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
      String sty = switch (m.edgeKind[e]) {
        case 0 -> "stroke='#3c7be0' stroke-width='1.2'";                 // gate
        case 1 -> "stroke='#222' stroke-width='2.5'";                    // wall
        default -> "stroke='#c0392b' stroke-width='3'";                  // pad edge
      };
      s.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' %s/>%n",
          X(m.vx[u]), Y(m.vy[u]), X(m.vx[v]), Y(m.vy[v]), sty));
    }
    // capacity of each gate at its middle
    for (int e = 0; e < m.numEdges; e++) {
      if (m.edgeKind[e] != 0) continue;
      s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='10' fill='#1d4f99' text-anchor='middle' stroke='white' stroke-width='3' paint-order='stroke'>%d</text>%n",
          X(m.edgeMid[2 * e]), Y(m.edgeMid[2 * e + 1]) + 3.5, m.edgeCap[e]));
    }
    // the wires: through their slot on each gate, (slot+1)/(n+1) of the way from the gate's u end
    String[] col = {"", "#2e9e44", "#9b37c4"};
    var rs = new to.etc.weaveengine.topo.Search.Route[] {null, rA, rB};
    int[][] ends = {null, {0, 3}, {5, 6}};
    for (int wi = 1; wi <= 2; wi++) {
      StringBuilder pts = new StringBuilder();
      double[] c0 = b.pads.get(ends[wi][0]).centre();
      pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(c0[0]), Y(c0[1])));
      for (var stp : rs[wi].steps) {
        int e = stp.edge();
        if (m.edgeKind[e] != 0) continue;
        var ord = st.gateOrder.get(e);
        int n = ord.size(), k = 0;
        for (int i = 0; i < n; i++) if (ord.get(i) == wi) k = i;
        int u = m.edgeV[2 * e], v = m.edgeV[2 * e + 1];
        double f = (k + 1.0) / (n + 1.0);
        double x = m.vx[u] + f * (m.vx[v] - m.vx[u]), y = m.vy[u] + f * (m.vy[v] - m.vy[u]);
        pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(x), Y(y)));
        s.append(String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' stroke='%s' stroke-width='3' stroke-opacity='0.35'/>%n",
            X(m.vx[u]), Y(m.vy[u]), X(m.vx[v]), Y(m.vy[v]), col[wi]));
      }
      double[] c1 = b.pads.get(ends[wi][1]).centre();
      pts.append(String.format(Locale.ROOT, "%.1f,%.1f ", X(c1[0]), Y(c1[1])));
      s.append("<polyline fill='none' stroke='" + col[wi] + "' stroke-width='2.5' stroke-dasharray='7 4' points='" + pts + "'/>\n");
    }
    // vertices
    for (int v = 0; v < m.numVertices; v++) {
      s.append(String.format(Locale.ROOT, "<circle cx='%.1f' cy='%.1f' r='2.6' fill='#111'/>%n", X(m.vx[v]), Y(m.vy[v])));
    }
    // legend
    double ly = Y(4) + 28;
    s.append(legendLine(X(0), ly, "stroke='#3c7be0' stroke-width='1.2'", "gate (a wire may cross it)"));
    s.append(legendLine(X(1.9), ly, "stroke='#c0392b' stroke-width='3'", "pad edge (a wire ends here)"));
    s.append(legendLine(X(3.9), ly, "stroke='#222' stroke-width='2.5'", "wall (board edge, merged pads)"));
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='14' height='10' fill='#d98c2b'/>", X(0), ly + 18));
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='13'>pad copper</text>", X(0) + 20, ly + 27));
    s.append(String.format(Locale.ROOT, "<rect x='%.1f' y='%.1f' width='14' height='10' fill='#d9d9d9'/>", X(1.9), ly + 18));
    s.append(String.format(Locale.ROOT, "<text x='%.1f' y='%.1f' font-size='13'>grown by clearance + half a trace (0.3 mm): a hole in the map</text>", X(1.9) + 20, ly + 27));
    s.append(legendLine(X(0), ly + 50, "stroke='#2e9e44' stroke-width='2.5' stroke-dasharray='7 4'", "wire A (net 1): through the middle of its slot on each gate it crosses (shaded); a sketch, not the drawn trace"));
    s.append(legendLine(X(0), ly + 72, "stroke='#9b37c4' stroke-width='2.5' stroke-dasharray='7 4'", "wire B (net 6), searched with A in place: it may not cross A. Numbers: each gate's capacity"));
    s.append("</svg>\n");
    Files.writeString(Path.of(a[0]), s);
    int gates = 0, walls = 0, terms = 0;
    for (int e = 0; e < m.numEdges; e++) { if (m.edgeKind[e] == 0) gates++; else if (m.edgeKind[e] == 1) walls++; else terms++; }
    System.out.printf("vertices %d, triangles %d, gates %d, walls %d, pad edges %d%n", m.numVertices, m.numTriangles, gates, walls, terms);
  }

  static String legendLine(double x, double y, String st, String text) {
    return String.format(Locale.ROOT, "<line x1='%.1f' y1='%.1f' x2='%.1f' y2='%.1f' %s/><text x='%.1f' y='%.1f' font-size='13'>%s</text>%n",
        x, y, x + 24, y, st, x + 30, y + 4, text);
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
