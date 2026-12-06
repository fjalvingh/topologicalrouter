package to.etc.rr.topo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;
import to.etc.rr.util.IntList;
import to.etc.rr.util.Num;


/**
 * Via sites created inside the planar map (topo/sites.py, design section 12.2).
 *
 * <p>A site is a tiny triangular hole put into a triangle of the map. Its three edges are terminal
 * edges of the site's own pad id. While the site is dormant (net -1) it takes no room and wires
 * pass it on either side. Made active, it is a via of a net: wires of other nets are kept {@code
 * keep} away from it, and wires of its net may start and end on it.
 *
 * <p>Creating a site in triangle T, with corners a0 a1 a2 and hole p0 p1 p2, replaces T by six
 * triangles (j = i + 1, all indices mod 3):
 *
 * <pre>
 *     A_i = (a_i, a_j, p_j)   holds the outer edge a_i a_j
 *     S_i = (a_i, p_j, p_i)   holds the hole edge p_i p_j
 * </pre>
 *
 * <p>Each corner a_i gets two new gates ("spokes"), a_i p_i and a_i p_j. The site is declared to
 * lie in the middle cell of T, the part no wire has cut off, so every wire cutting corner a_i now
 * also crosses the two spokes at a_i, in its nesting order, and nothing else about any wire
 * changes.
 *
 * <p>The triangle that was split is usually long and thin, so the site's first spokes say little
 * about what is really near it. Edges round the site are then flipped until they are Delaunay again
 * ({@link #legalise}): the site gains a spoke to every vertex that is truly its neighbour, and each
 * spoke is a gate whose capacity and wire order hold the via's surroundings in the same terms as
 * the rest of the map.
 *
 * <p>The Python keeps the map's log and free slots in {@code pmap.__dict__}, the state's journal
 * in {@code state.__dict__}; here they are fields: {@link PlanarMap#siteLog}, {@link
 * PlanarMap#freeSlots}, {@link PlanarMap#movedWires}, {@link TopoState#journal}.
 */
public final class Sites {
  /** mm: size of the hole in the map; inside the routing margin (design section 4). */
  public static final double SITE_RADIUS = 0.002;

  /** A site keeps this many hole radii from the edges of the triangle it splits. */
  public static final double MIN_ROOM = 10.0;

  /** mm: where the vertices of unused slots are parked, away from every board. */
  public static final double FAR = 1.0e7;

  /** Of its area: what a move must leave every triangle at the site. */
  public static final double MOVE_KEEPS = 0.3;

  private Sites() {}

  // ---- what the log and the journal hold ----

  /** A slot of the map's tables: 3 vertices, 9 edges, 5 triangles. */
  public record Slot(int[] verts, int[] edges, int[] tris) {
    public boolean same(Slot o) {
      return Arrays.equals(verts, o.verts) && Arrays.equals(edges, o.edges) && Arrays.equals(tris, o.tris);
    }
  }

  /** Every table of an edge ({@code _edge_row}). */
  public record EdgeRow(int u, int v, int t0, int t1, int kind, int owner, double width) {}

  /** Every table of a triangle ({@code _triangle_row}). */
  public record TriRow(int[] verts, int[] edges, int[] nbrs) {}

  public record TriAt(int tri, TriRow row) {}

  public record EdgeAt(int edge, EdgeRow row) {}

  /** The triangles an edge had. */
  public record EdgeTris(int edge, int t0, int t1) {}

  /** The neighbours a triangle had. */
  public record TriNbrs(int tri, int[] nbrs) {}

  /** A spoke {@code edge} given to (or taken from) the site of pad {@code sitePad}. */
  public record Claim(int sitePad, int edge) {}

  public record SpokeChange(int sitePad, boolean added) {}

  public record EdgeWidth(int edge, double width) {}

  /** One entry of the map's log ({@link #log}). Entries are not changed once logged. */
  public sealed interface LogEntry permits SiteEntry, FlipEntry, MoveEntry, DeleteEntry {}

  /** A site was created. */
  public record SiteEntry(
      int t, double[] point, int pad, double radius, TriRow row, List<EdgeTris> outer,
      List<TriNbrs> nbrs, List<Claim> claimed, Slot slot) implements LogEntry {}

  /** An edge was flipped. */
  public record FlipEntry(
      int e, List<TriAt> tris, EdgeRow edge, List<EdgeTris> moved, int[] kept, List<TriNbrs> nbrs,
      List<SpokeChange> spokes) implements LogEntry {}

  /** A site was moved. */
  public record MoveEntry(int pad, double[] from, double[] to, double[][] was, List<EdgeWidth> widths)
      implements LogEntry {}

  /** A site was deleted ({@code site} is put back by {@link #rewind}). */
  public record DeleteEntry(
      Site site, Slot slot, List<Integer> spokes, double[][] holeXy, List<EdgeAt> edges,
      List<TriAt> tris, List<EdgeTris> outer, List<TriNbrs> nbrs, List<Claim> claimed,
      List<Claim> gained) implements LogEntry {}

  /** One note of the state's journal ({@link #journal}). */
  public sealed interface Note permits WiresNote, GateNote, CntNote {}

  /** The paths these wires had. */
  public record WiresNote(Map<Integer, List<Step>> paths) implements Note {}

  /** The row, load and capacity a gate had. */
  public record GateNote(int e, int[] row, double load, double cap) implements Note {}

  /** The corner counts a triangle had. */
  public record CntNote(int t, int[] cnt) implements Note {}

  // ---- small things ----

  /**
   * Distance a foreign base-width centreline keeps from a vertex of an active site: via copper (as
   * the polygon it is checked as), clearance, half a trace, and the hole's own radius, since the
   * vertices are not at the centre. (The clearance is the via's net's, or its own where it asks
   * more: {@link Rules#viaClearance}. A trace of a class that asks more carries that itself.)
   */
  public static double keepOff(Rules rules, int net) {
    // (T18, Rules.atRule: the via as its circle, which the check then measures it as, not as the
    // polygon drawn round it, whose corners stand a fiftieth of the radius further out)
    double copper = rules.viaDiameter(net) / 2.0 / (rules.atRule ? 1.0 : Math.cos(Math.PI / 16.0));
    double via = copper + rules.apart(net, rules.viaClearance(net));
    // (the trace that ends on the via is copper there as well: it ends in a round cap about the
    // via's middle, and where it is wider than the via that cap is what stands out furthest)
    double end = WIDE_END && net >= 0 ? rules.width(net) / 2.0 + rules.clearance(net) : 0.0;
    return Math.max(via, end) + rules.baseWidth() / 2.0 + SITE_RADIUS;
  }

  /**
   * On ({@code -Dwe.viaWideEnd=false} off): a via keeps a foreign trace as far off as the trace of its net
   * that ends on it needs, where that trace is wider than the via ({@link #keepOff}; the trial of
   * 2026-11-21, {@code rep/a1.patch}). A 2.06 mm trace on a 0.889 mm via stands 0.59 mm out of it all
   * round, and a trace passing the via at the via's own clearance was drawn into that (PCBWorld
   * 0099). A trace's end at a pad is narrowed instead ({@code Router.ends}); at a via it keeps its
   * width, for the vias that {@code plan.Stitch} sets beside it.
   */
  static final boolean WIDE_END = !"false".equals(System.getProperty("we.viaWideEnd"));

  /** Distance from {@code point} to the nearest edge of triangle {@code t} (negative outside it). */
  public static double room(PlanarMap pmap, int t, double[] point) {
    double best = Double.POSITIVE_INFINITY;
    for (int i = 0; i < 3; i++) {
      int a = pmap.triV[3 * t + i];
      int b = pmap.triV[3 * t + (i + 1) % 3];
      double ax = pmap.vx[a];
      double ay = pmap.vy[a];
      double bx = pmap.vx[b];
      double by = pmap.vy[b];
      double d = ((bx - ax) * (point[1] - ay) - (by - ay) * (point[0] - ax)) / Geo.hypot(bx - ax, by - ay);
      if (d < best) {
        best = d;
      }
    }
    return best;
  }

  /** The point of triangle {@code t} furthest from its edges. */
  public static double[] incentre(PlanarMap pmap, int t) {
    int a = pmap.triV[3 * t];
    int b = pmap.triV[3 * t + 1];
    int c = pmap.triV[3 * t + 2];
    double ax = pmap.vx[a];
    double ay = pmap.vy[a];
    double bx = pmap.vx[b];
    double by = pmap.vy[b];
    double cx = pmap.vx[c];
    double cy = pmap.vy[c];
    double la = Geo.hypot(bx - cx, by - cy);
    double lb = Geo.hypot(ax - cx, ay - cy);
    double lc = Geo.hypot(ax - bx, ay - by);
    double s = la + lb + lc;
    return new double[] {(la * ax + lb * bx + lc * cx) / s, (la * ay + lb * by + lc * cy) / s};
  }

  // ---- creating a site ----

  public static Site create(PlanarMap pmap, TopoState state, int t, double[] point) {
    return create(pmap, state, t, point, null, SITE_RADIUS, true);
  }

  /**
   * Being judged (review of 2026-12-06, T1; {@code -Dwe.x.hist=true}): a new site's gates start
   * without the history price of the site that had their numbers before.
   */
  static final boolean X_HIST = Boolean.getBoolean("we.x.hist");

  public static Site create(PlanarMap pmap, TopoState state, int t, double[] point, Integer pad) {
    return create(pmap, state, t, point, pad, SITE_RADIUS, true);
  }

  /**
   * Puts a dormant site at {@code point} inside triangle {@code t} and returns it.
   *
   * <p>{@code state} is the topological state on this map; its wires through {@code t} are carried
   * over. Throws IllegalArgumentException if the point is too close to an edge of the triangle to
   * hold the hole. {@code settle} false leaves the edges round the site as they are (the caller
   * calls {@link #legalise} when it is ready: until then every path planned on the map before the
   * site is still good outside that one triangle).
   */
  public static Site create(
      PlanarMap pmap, TopoState state, int t, double[] point, Integer pad, double radius, boolean settle) {
    Site site = createMap(pmap, t, point, pad, radius);
    state.resize();
    if (X_HIST) {
      // The edges of the slot it took are new gates at a new place: what the last site that had
      // these numbers was charged, wherever that stood, is not theirs.
      for (int e : site.spokes) {
        state.hist[e] = 0.0;
      }
      for (int e : site.hole) {
        state.hist[e] = 0.0;
      }
    }
    for (int e : site.spokes) {
      setCapacity(pmap, state, e);
    }
    for (int e : site.hole) {
      state.cap[e] = pmap.capacity(e, pmap.edgeWidth[e]);
    }
    carryWires(pmap, state, site);
    if (settle) {
      legalise(pmap, state, site);
    }
    return site;
  }

  /** What {@code _door} says. */
  private record Door(int spoke, int slot, int big, int small, int hole) {}

  /**
   * For a wire that comes to (or leaves) a new site across {@code gate}, an edge of the triangle
   * the site was put in: the spoke it crosses next, its place on that spoke, the two triangles it
   * passes, and the hole edge it ends on. The wire is beyond every wire that cuts the corner (it
   * reaches the middle).
   */
  private static Door door(PlanarMap pmap, TopoState state, Site site, int gate) {
    int at = -1;
    for (int k = 0; k < 3; k++) {
      if (site.outerEdges[k] == gate) {
        at = k;
        break;
      }
    }
    if (at < 0) {
      throw new IllegalArgumentException(gate + " is not an edge of the site's triangle");
    }
    int i = (at + 1) % 3; // the gate joins corners a_i and a_(i+1)
    int spoke = site.spokes.get(2 * i + 1); // a_i p_(i+1)
    int slot = pmap.edgeV[2 * spoke] == site.outer[i] ? state.gateOrder.get(spoke).size() : 0;
    return new Door(spoke, slot, site.tris[i], site.tris[3 + i], site.hole[i]);
  }

  /**
   * The steps that take a wire whose last planned step crosses into the site's triangle on to the
   * site itself.
   */
  public static List<Step> arrive(PlanarMap pmap, TopoState state, Site site, Step last) {
    Door d = door(pmap, state, site, last.edge());
    return List.of(new Step(d.spoke(), d.big(), 0, d.slot()), new Step(d.hole(), d.small(), 1, 0));
  }

  /**
   * The steps that bring a wire from the site out across the edge of the site's triangle its plan
   * starts on (they replace the plan's first step).
   */
  public static List<Step> leave(PlanarMap pmap, TopoState state, Site site, Step first) {
    Door d = door(pmap, state, site, first.edge());
    return List.of(
        new Step(d.hole(), -1, -1, 0),
        new Step(d.spoke(), d.small(), 1, d.slot()),
        new Step(first.edge(), d.big(), 0, first.slot()));
  }

  /**
   * Slots of the map's tables that hold no site at present: (vertices, edges, triangles) = 3, 9 and
   * 5 ids. A site that is deleted leaves its slot here and the next site made takes it, so the
   * tables do not grow without end and no id of anything else ever changes.
   */
  public static List<Slot> freeSlots(PlanarMap pmap) {
    return pmap.freeSlots;
  }

  /** A slot for a new site: a free one, or new rows at the end of every table. */
  private static Slot slot(PlanarMap pmap) {
    List<Slot> free = freeSlots(pmap);
    if (!free.isEmpty()) {
      return free.remove(free.size() - 1);
    }
    int[] first = pmap.appendRoom(3, 9, 5);
    int[] verts = new int[3];
    int[] edges = new int[9];
    int[] tris = new int[5];
    for (int i = 0; i < 3; i++) {
      verts[i] = first[0] + i;
    }
    for (int i = 0; i < 9; i++) {
      edges[i] = first[1] + i;
    }
    for (int i = 0; i < 5; i++) {
      tris[i] = first[2] + i;
    }
    Slot slot = new Slot(verts, edges, tris);
    park(pmap, slot);
    return slot;
  }

  /** Fills a slot's rows with a small triangle far from the board, joined to nothing. */
  private static void park(PlanarMap pmap, Slot slot) {
    int[] verts = slot.verts();
    int[] edges = slot.edges();
    double[][] xy = {
      {FAR + 4.0 * verts[0], FAR}, {FAR + 4.0 * verts[0] + 1.0, FAR}, {FAR + 4.0 * verts[0], FAR + 1.0}
    };
    for (int i = 0; i < 3; i++) {
      pmap.vx[verts[i]] = xy[i][0];
      pmap.vy[verts[i]] = xy[i][1];
      pmap.vObs[verts[i]] = -1;
    }
    int[][] ends = {{verts[1], verts[2]}, {verts[0], verts[2]}, {verts[0], verts[1]}};
    for (int i = 0; i < 9; i++) {
      int[] uv = i < 3 ? ends[i] : ends[2];
      writeEdge(pmap, edges[i], uv[0], uv[1], -1, -1, PlanarMap.WALL_EDGE, -1, 0.0);
    }
    for (int t : slot.tris()) {
      writeTriangle(pmap, t, verts, Arrays.copyOf(edges, 3), new int[] {-1, -1, -1});
    }
  }

  // (the Python's _centroid: sum() of the three, then divided)
  private static double centroidX(PlanarMap pmap, int[] tri) {
    return (pmap.vx[tri[0]] + pmap.vx[tri[1]] + pmap.vx[tri[2]]) / 3.0;
  }

  private static double centroidY(PlanarMap pmap, int[] tri) {
    return (pmap.vy[tri[0]] + pmap.vy[tri[1]] + pmap.vy[tri[2]]) / 3.0;
  }

  private static void writeTriangle(PlanarMap pmap, int t, int[] verts, int[] edges, int[] nbrs) {
    for (int k = 0; k < 3; k++) {
      pmap.triV[3 * t + k] = verts[k];
      pmap.triE[3 * t + k] = edges[k];
      pmap.triN[3 * t + k] = nbrs[k];
    }
    pmap.triCen[2 * t] = centroidX(pmap, verts);
    pmap.triCen[2 * t + 1] = centroidY(pmap, verts);
  }

  private static void writeTriangle(PlanarMap pmap, int t, TriRow row) {
    writeTriangle(pmap, t, row.verts(), row.edges(), row.nbrs());
  }

  /** Sets every table of edge {@code e}. {@code width} NaN = estimate it (6.3). */
  private static void writeEdge(
      PlanarMap pmap, int e, int a, int b, int t0, int t1, int kind, int owner, double width) {
    int u = Math.min(a, b);
    int v = Math.max(a, b);
    double length = Geo.hypot(pmap.vx[v] - pmap.vx[u], pmap.vy[v] - pmap.vy[u]);
    double mx = (pmap.vx[u] + pmap.vx[v]) / 2.0;
    double my = (pmap.vy[u] + pmap.vy[v]) / 2.0;
    if (Double.isNaN(width)) {
      width = width(pmap, u, v, length);
    }
    pmap.edgeV[2 * e] = u;
    pmap.edgeV[2 * e + 1] = v;
    int cap = kind == PlanarMap.WALL_EDGE ? 0 : pmap.capInt(e, width);
    pmap.edgeT[2 * e] = t0;
    pmap.edgeT[2 * e + 1] = t1;
    pmap.edgeLen[e] = length;
    pmap.edgeMid[2 * e] = mx;
    pmap.edgeMid[2 * e + 1] = my;
    pmap.edgeKind[e] = kind;
    pmap.edgeOwner[e] = owner;
    pmap.edgeCap[e] = cap;
    pmap.edgeWidth[e] = width;
    pmap.place(e);
  }

  private static void writeEdge(PlanarMap pmap, int e, EdgeRow r) {
    writeEdge(pmap, e, r.u(), r.v(), r.t0(), r.t1(), r.kind(), r.owner(), r.width());
  }

  private static EdgeRow edgeRow(PlanarMap pmap, int e) {
    return new EdgeRow(
        pmap.edgeV[2 * e], pmap.edgeV[2 * e + 1], pmap.edgeT[2 * e], pmap.edgeT[2 * e + 1],
        pmap.edgeKind[e], pmap.edgeOwner[e], pmap.edgeWidth[e]);
  }

  private static TriRow triangleRow(PlanarMap pmap, int t) {
    return new TriRow(
        Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3),
        Arrays.copyOfRange(pmap.triE, 3 * t, 3 * t + 3),
        Arrays.copyOfRange(pmap.triN, 3 * t, 3 * t + 3));
  }

  private static int[] nbrsOf(PlanarMap pmap, int t) {
    return Arrays.copyOfRange(pmap.triN, 3 * t, 3 * t + 3);
  }

  private static void setNbrs(PlanarMap pmap, TriNbrs n) {
    System.arraycopy(n.nbrs(), 0, pmap.triN, 3 * n.tri(), 3);
  }

  private static void setEdgeTris(PlanarMap pmap, EdgeTris x) {
    pmap.edgeT[2 * x.edge()] = x.t0();
    pmap.edgeT[2 * x.edge() + 1] = x.t1();
  }

  private static EdgeTris edgeTris(PlanarMap pmap, int e) {
    return new EdgeTris(e, pmap.edgeT[2 * e], pmap.edgeT[2 * e + 1]);
  }

  /**
   * Edge {@code edge} and the triangle {@code nbr} beyond it now border triangle {@code now}
   * instead of {@code was}.
   */
  private static void repoint(PlanarMap pmap, int edge, int nbr, int was, int now) {
    for (int j = 0; j < 2; j++) {
      if (pmap.edgeT[2 * edge + j] == was) {
        pmap.edgeT[2 * edge + j] = now;
      }
    }
    if (nbr >= 0) {
      for (int k = 0; k < 3; k++) {
        if (pmap.triN[3 * nbr + k] == was) {
          pmap.triN[3 * nbr + k] = now;
        }
      }
    }
  }

  /** These edges have changed: what the map derives from them is out of date. */
  private static void refresh(PlanarMap pmap, int... edges) {
    pmap.moved = true;
    pmap.changes++;
    if (pmap.movedEdges.size() + edges.length > PlanarMap.MOVED_LISTED) {
      pmap.movedMany = true;
    }
    for (int e : edges) {
      if (!pmap.movedMany) {
        pmap.movedEdges.add(e);
      }
      pmap.stale.add(e);
      pmap.edgeChanged[e] = pmap.changes;
      if (PlanarMap.TRACK) {
        pmap.touched.add(e);
      }
    }
  }

  private static void refresh(PlanarMap pmap, List<Integer> edges) {
    refresh(pmap, edges.stream().mapToInt(Integer::intValue).toArray());
  }

  private static Geometry ringOf(double[][] holeXy) {
    return Geo.ring(Arrays.asList(holeXy));
  }

  /** Enters a site in the map's tables of pads, obstacles and site vertices. */
  private static void register(PlanarMap pmap, Site site, double[][] holeXy) {
    int[] p = site.verts;
    int[] hole = site.hole;
    pmap.sites.put(site.pad, site);
    pmap.padEdges.put(site.pad, new ArrayList<>(List.of(hole[0], hole[1], hole[2])));
    pmap.padCentre.put(site.pad, site.centre);
    pmap.padNet.put(site.pad, site.net);
    pmap.padRadius.put(site.pad, Geo.hypot(holeXy[0][0] - site.centre[0], holeXy[0][1] - site.centre[1]));
    pmap.padObs.put(site.pad, site.obstacle);
    for (int i = 0; i < 3; i++) {
      pmap.vNbr.put(p[i], new int[] {p[(i + 2) % 3], p[(i + 1) % 3]});
      pmap.vertexTerminals.put(p[i], new ArrayList<>(List.of(hole[(i + 2) % 3], hole[i])));
      pmap.siteOfVertex.put(p[i], site);
      if (pmap.vBase != null) {
        // (a via keeps foreign traces off by half the board's base trace: keepOff)
        pmap.vBase[p[i]] = pmap.siteBase;
      }
    }
    if (pmap.freeSpace != null) {
      pmap.freeSpace.obsGeom().put(site.obstacle, ringOf(holeXy));
    }
  }

  private static void unregister(PlanarMap pmap, Site site) {
    pmap.sites.remove(site.pad);
    pmap.padEdges.remove(site.pad);
    pmap.padCentre.remove(site.pad);
    pmap.padNet.remove(site.pad);
    pmap.padRadius.remove(site.pad);
    pmap.padObs.remove(site.pad);
    for (int v : site.verts) {
      pmap.vNbr.remove(v);
      pmap.vertexTerminals.remove(v);
      pmap.siteOfVertex.remove(v);
    }
    if (pmap.freeSpace != null) {
      pmap.freeSpace.obsGeom().remove(site.obstacle);
    }
  }

  private static double cross(double[] o, double[] a, double[] b) {
    return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
  }

  private static double[] xy(PlanarMap pmap, int v) {
    return new double[] {pmap.vx[v], pmap.vy[v]};
  }

  /** The map's side of {@link #create}: splits the triangle and logs how to undo it. */
  private static Site createMap(PlanarMap pmap, int t, double[] point, Integer padOrNull, double radius) {
    if (pmap.vx[pmap.triV[3 * t]] >= FAR) {
      throw new IllegalArgumentException("not a triangle of the map (an unused slot)");
    }
    if (room(pmap, t, point) < MIN_ROOM * radius) {
      throw new IllegalArgumentException("no room for a via site at this point of the triangle");
    }
    int[] a = Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3);
    int[] outerEdges = Arrays.copyOfRange(pmap.triE, 3 * t, 3 * t + 3);
    int[] outerNbr = nbrsOf(pmap, t);
    double px = point[0];
    double py = point[1];

    // Turn the hole so that each corner a_i looks squarely at the hole edge p_i p_(i+1): its
    // outward normal is at phi + 60 + 120 i degrees. Taking the middle of the three wanted angles
    // leaves every corner within 60 degrees of its normal, so all six triangles are the right way
    // up.
    double[] want = new double[3];
    for (int i = 0; i < 3; i++) {
      want[i] = Math.atan2(pmap.vy[a[i]] - py, pmap.vx[a[i]] - px) - Math.toRadians(60 + 120 * i);
    }
    double[] off = new double[3];
    for (int i = 0; i < 3; i++) {
      off[i] = Num.floorMod(want[i] - want[0] + Math.PI, 2 * Math.PI) - Math.PI;
    }
    double lo = Math.min(off[0], Math.min(off[1], off[2]));
    double hi = Math.max(off[0], Math.max(off[1], off[2]));
    double phi = want[0] + (lo + hi) / 2.0;
    double[][] holeXy = new double[3][];
    for (int i = 0; i < 3; i++) {
      holeXy[i] =
          new double[] {
            px + radius * Math.cos(phi + i * 2 * Math.PI / 3), py + radius * Math.sin(phi + i * 2 * Math.PI / 3)
          };
    }
    double[][] corners = {xy(pmap, a[0]), xy(pmap, a[1]), xy(pmap, a[2])};
    for (int i = 0; i < 3; i++) {
      int j = (i + 1) % 3;
      if (cross(corners[i], corners[j], holeXy[j]) <= 0.0 || cross(corners[i], holeXy[j], holeXy[i]) <= 0.0) {
        throw new IllegalArgumentException("no room for a via site at this point of the triangle");
      }
    }

    TriRow row = triangleRow(pmap, t);
    List<EdgeTris> outer = new ArrayList<>();
    for (int e : outerEdges) {
      outer.add(edgeTris(pmap, e));
    }
    List<TriNbrs> nbrs = new ArrayList<>();
    for (int n : outerNbr) {
      if (n >= 0) {
        nbrs.add(new TriNbrs(n, nbrsOf(pmap, n)));
      }
    }
    List<Claim> claimed = new ArrayList<>();
    Slot slot = slot(pmap);
    int[] p = slot.verts();
    int[] edges = slot.edges();
    int[] tris = slot.tris();
    List<Integer> spokes = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      spokes.add(edges[i]);
    }
    int[] hole = {edges[6], edges[7], edges[8]};
    int[] big = {t, tris[0], tris[1]};
    int[] small = {tris[2], tris[3], tris[4]};
    int pad;
    if (padOrNull == null) {
      int most = -1;
      for (int k : pmap.padCentre.keySet()) {
        most = Math.max(most, k);
      }
      for (int k : pmap.padEdges.keySet()) {
        most = Math.max(most, k);
      }
      pad = most + 1;
    } else {
      pad = padOrNull;
    }
    int obstacle = Integer.MIN_VALUE;
    for (int v = 0; v < pmap.numVertices; v++) {
      obstacle = Math.max(obstacle, pmap.vObs[v]);
    }
    obstacle++;
    for (int i = 0; i < 3; i++) {
      pmap.vx[p[i]] = holeXy[i][0];
      pmap.vy[p[i]] = holeXy[i][1];
      pmap.vObs[p[i]] = obstacle;
    }
    Point here = Geo.point(px, py);
    Map<Integer, Geometry> geoms = pmap.freeSpace != null ? pmap.freeSpace.obsGeom() : Map.of();
    for (int i = 0; i < 3; i++) {
      int j = (i + 1) % 3;
      int k = (i + 2) % 3;
      // Width estimate of a spoke (6.3): its length, or the distance from the site to the corner's
      // whole obstacle if that is nearer.
      Geometry geom = geoms.get(pmap.vObs[a[i]]);
      int[][] spokeOf = {{spokes.get(2 * i), p[i], big[k], small[i]}, {spokes.get(2 * i + 1), p[j], small[i], big[i]}};
      for (int[] s : spokeOf) {
        int e = s[0];
        int top = s[1];
        double width = Geo.hypot(pmap.vx[top] - pmap.vx[a[i]], pmap.vy[top] - pmap.vy[a[i]]);
        if (geom != null) {
          width = Math.min(width, here.distance(geom) + radius);
        }
        writeEdge(pmap, e, a[i], top, s[2], s[3], PlanarMap.GATE, -1, width);
      }
      writeEdge(pmap, hole[i], p[i], p[j], small[i], -1, PlanarMap.TERMINAL, pad, Double.NaN);
      writeTriangle(pmap, big[i], new int[] {a[i], a[j], p[j]},
          new int[] {spokes.get(2 * j), spokes.get(2 * i + 1), outerEdges[k]},
          new int[] {small[j], small[i], outerNbr[k]});
      writeTriangle(pmap, small[i], new int[] {a[i], p[j], p[i]},
          new int[] {hole[i], spokes.get(2 * i), spokes.get(2 * i + 1)},
          new int[] {-1, big[k], big[i]});
    }
    // The outer edges and the triangles beyond them now border A_i instead of T.
    for (int k = 0; k < 3; k++) {
      if (big[(k + 1) % 3] != t) {
        repoint(pmap, outerEdges[k], outerNbr[k], t, big[(k + 1) % 3]);
      }
    }

    Site site = new Site(pad, new double[] {px, py}, obstacle, a, outerEdges, p, spokes, hole,
        new int[] {big[0], big[1], big[2], small[0], small[1], small[2]});
    register(pmap, site, holeXy);
    Map<Integer, Site> owner = pmap.siteOfVertex;
    for (int i = 0; i < 3; i++) { // a corner of the triangle may itself belong to an older site
      Site older = owner.get(a[i]);
      if (older != null) {
        for (int e : new int[] {spokes.get(2 * i), spokes.get(2 * i + 1)}) {
          older.spokes.add(e);
          claimed.add(new Claim(older.pad, e));
        }
      }
    }
    int[] changed = new int[12];
    System.arraycopy(outerEdges, 0, changed, 0, 3);
    System.arraycopy(edges, 0, changed, 3, 9);
    refresh(pmap, changed);
    log(pmap).add(new SiteEntry(t, new double[] {px, py}, pad, radius, row, outer, nbrs, claimed, slot));
    return site;
  }

  // ---- the log ----

  /**
   * Everything done to the map since it was built, in order: one entry per site created and per
   * edge flipped, each holding what is needed to undo it ({@link #rewind}) or to do it again on
   * another copy of the map ({@link #replay}).
   */
  public static List<LogEntry> log(PlanarMap pmap) {
    return pmap.siteLog;
  }

  /**
   * Undoes the map's changes back to when its log had {@code length} entries. The wires are not
   * carried back: the caller restores a state of that time. The tables keep their size; what is
   * undone leaves its slot free.
   */
  public static void rewind(PlanarMap pmap, int length) {
    List<LogEntry> entries = log(pmap);
    while (entries.size() > length) {
      LogEntry entry = entries.remove(entries.size() - 1);
      switch (entry) {
        case FlipEntry f -> {
          int e = f.e();
          List<SpokeChange> sp = f.spokes();
          for (int i = sp.size() - 1; i >= 0; i--) {
            SpokeChange c = sp.get(i);
            List<Integer> spokes = pmap.sites.get(c.sitePad()).spokes;
            if (c.added()) {
              spokes.remove(Integer.valueOf(e));
            } else {
              spokes.add(e);
            }
          }
          for (TriAt ta : f.tris()) {
            writeTriangle(pmap, ta.tri(), ta.row());
          }
          writeEdge(pmap, e, f.edge());
          for (EdgeTris m : f.moved()) {
            setEdgeTris(pmap, m);
          }
          for (TriNbrs n : f.nbrs()) {
            setNbrs(pmap, n);
          }
          List<Integer> changed = new ArrayList<>(List.of(e));
          for (EdgeTris m : f.moved()) {
            changed.add(m.edge());
          }
          for (int k : f.kept()) {
            changed.add(k);
          }
          refresh(pmap, changed);
        }
        case SiteEntry s -> {
          Site site = pmap.sites.get(s.pad());
          for (Claim c : s.claimed()) {
            pmap.sites.get(c.sitePad()).spokes.remove(Integer.valueOf(c.edge()));
          }
          unregister(pmap, site);
          park(pmap, s.slot());
          writeTriangle(pmap, s.t(), s.row());
          for (EdgeTris x : s.outer()) {
            setEdgeTris(pmap, x);
          }
          for (TriNbrs n : s.nbrs()) {
            setNbrs(pmap, n);
          }
          freeSlots(pmap).add(s.slot());
          List<Integer> changed = new ArrayList<>();
          for (EdgeTris x : s.outer()) {
            changed.add(x.edge());
          }
          for (int e : s.slot().edges()) {
            changed.add(e);
          }
          refresh(pmap, changed);
        }
        case MoveEntry m -> {
          Map<Integer, Double> widths = new HashMap<>();
          for (EdgeWidth w : m.widths()) {
            widths.put(w.edge(), w.width());
          }
          shift(pmap, pmap.sites.get(m.pad()), m.from(), m.was(), widths);
        }
        case DeleteEntry d -> { // a site was deleted: put it back
          List<Slot> free = freeSlots(pmap);
          Slot slot = free.remove(free.size() - 1);
          if (!slot.same(d.slot())) {
            throw new IllegalStateException("the map's log and its free slots disagree");
          }
          Site site = d.site();
          for (int i = 0; i < 3; i++) {
            int v = site.verts[i];
            pmap.vx[v] = d.holeXy()[i][0];
            pmap.vy[v] = d.holeXy()[i][1];
            pmap.vObs[v] = site.obstacle;
          }
          for (EdgeAt ea : d.edges()) {
            writeEdge(pmap, ea.edge(), ea.row());
          }
          for (TriAt ta : d.tris()) {
            writeTriangle(pmap, ta.tri(), ta.row());
          }
          for (EdgeTris x : d.outer()) {
            setEdgeTris(pmap, x);
          }
          for (TriNbrs n : d.nbrs()) {
            setNbrs(pmap, n);
          }
          for (Claim c : d.gained()) {
            pmap.sites.get(c.sitePad()).spokes.remove(Integer.valueOf(c.edge()));
          }
          site.spokes.clear();
          site.spokes.addAll(d.spokes());
          register(pmap, site, d.holeXy());
          for (Claim c : d.claimed()) {
            pmap.sites.get(c.sitePad()).spokes.add(c.edge());
          }
          List<Integer> changed = new ArrayList<>();
          for (EdgeTris x : d.outer()) {
            changed.add(x.edge());
          }
          for (EdgeAt ea : d.edges()) {
            changed.add(ea.edge());
          }
          refresh(pmap, changed);
        }
      }
    }
  }

  /**
   * Notes of what changes to the map did to the state, so that a site that turns out not to fit
   * can be taken out again ({@link #undo}). (Kept only once asked for, as in the Python.)
   */
  public static List<Note> journal(TopoState state) {
    if (state.journal == null) {
      state.journal = new ArrayList<>();
    }
    return state.journal;
  }

  /**
   * Takes the map and the state back to a mark (lengths of {@link #log} and {@link #journal} at the
   * time). Returns the wires whose paths were put back.
   */
  public static Set<Integer> undo(PlanarMap pmap, TopoState state, int logLength, int journalLength) {
    List<Note> notes = journal(state);
    Set<Integer> wires = new TreeSet<>();
    while (notes.size() > journalLength) {
      Note note = notes.remove(notes.size() - 1);
      switch (note) {
        case WiresNote wn -> {
          for (var e : wn.paths().entrySet()) {
            if (state.wirePath.containsKey(e.getKey())) { // not one that has been taken out since
              state.wirePath.put(e.getKey(), new ArrayList<>(e.getValue()));
              wires.add(e.getKey());
            }
          }
        }
        case GateNote gn -> {
          IntList row = state.gateOrder.get(gn.e());
          row.clear();
          for (int w : gn.row()) {
            row.add(w);
          }
          state.load[gn.e()] = gn.load();
          state.cap[gn.e()] = gn.cap();
          state.count[gn.e()] = gn.row().length;
        }
        case CntNote cn -> System.arraycopy(cn.cnt(), 0, state.corner, 3 * cn.t(), 3);
      }
    }
    rewind(pmap, logLength);
    state.resize();
    clearFree(pmap, state);
    pmap.movedWires.clear();
    return wires;
  }

  /** Nothing is routed through a slot that holds no site. */
  public static void clearFree(PlanarMap pmap, TopoState state) {
    for (Slot s : freeSlots(pmap)) {
      for (int e : s.edges()) {
        state.gateOrder.get(e).clear();
        state.load[e] = 0.0;
        state.cap[e] = 0.0;
        state.count[e] = 0;
      }
      for (int t : s.tris()) {
        state.corner[3 * t] = 0;
        state.corner[3 * t + 1] = 0;
        state.corner[3 * t + 2] = 0;
      }
    }
  }

  /**
   * Does the logged changes again on this map (a copy that has not had them), without wires: the
   * caller restores a state that already has them.
   */
  public static void replay(PlanarMap pmap, List<LogEntry> entries) {
    for (LogEntry entry : List.copyOf(entries)) {
      switch (entry) {
        case SiteEntry s -> createMap(pmap, s.t(), s.point(), s.pad(), s.radius());
        case FlipEntry f -> flipMap(pmap, quad(pmap, f.e()));
        case MoveEntry m -> moveMap(pmap, pmap.sites.get(m.pad()), m.to());
        case DeleteEntry d -> deleteMap(pmap, pmap.sites.get(d.site().pad), null);
      }
    }
  }

  private static int[] cornerRow(TopoState state, int t) {
    return Arrays.copyOfRange(state.corner, 3 * t, 3 * t + 3);
  }

  private static void setCornerRow(TopoState state, int t, int c0, int c1, int c2) {
    state.corner[3 * t] = c0;
    state.corner[3 * t + 1] = c1;
    state.corner[3 * t + 2] = c2;
  }

  private static void setRow(IntList row, List<Integer> values) {
    row.clear();
    for (int w : values) {
      row.add(w);
    }
  }

  private static List<Integer> list(IntList row) {
    List<Integer> out = new ArrayList<>(row.size());
    for (int i = 0; i < row.size(); i++) {
      out.add(row.get(i));
    }
    return out;
  }

  private static <T> List<T> reversed(List<T> l) {
    return new ArrayList<>(l.reversed());
  }

  private static Map<Integer, List<Step>> pathsOf(TopoState state, Iterable<Integer> wires) {
    Map<Integer, List<Step>> out = new LinkedHashMap<>();
    for (int w : wires) {
      out.put(w, List.copyOf(state.wirePath.get(w)));
    }
    return out;
  }

  /**
   * Moves the wires that crossed the split triangle onto the new triangles. A wire that cut corner
   * a_i crosses the two spokes at a_i, in the same nesting order; its place on every other gate is
   * untouched.
   */
  private static void carryWires(PlanarMap pmap, TopoState state, Site site) {
    int t = site.tris[0];
    int[] big = {site.tris[0], site.tris[1], site.tris[2]};
    int[] small = {site.tris[3], site.tris[4], site.tris[5]};
    int[] a = site.outer;
    int[] outer = site.outerEdges;
    int[] old = cornerRow(state, t);
    List<Note> notes = state.journal;
    if (notes != null) {
      notes.add(new CntNote(t, old.clone()));
    }
    List<List<Integer>> nested = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      // the outer edge a_i a_(i+1), which every wire cutting a_i crosses
      int along = outer[(i + 2) % 3];
      List<Integer> row = list(state.gateOrder.get(along));
      if (pmap.edgeV[2 * along] != a[i]) {
        row = reversed(row);
      }
      nested.add(new ArrayList<>(row.subList(0, Math.min(old[i], row.size()))));
    }
    for (int i = 0; i < 3; i++) {
      int j = (i + 1) % 3;
      int k = (i + 2) % 3;
      int first = site.spokes.get(2 * i);
      int second = site.spokes.get(2 * i + 1);
      for (int e : new int[] {first, second}) { // nearest a_i first, whichever end of the spoke a_i is
        setRow(state.gateOrder.get(e), pmap.edgeV[2 * e] == a[i] ? nested.get(i) : reversed(nested.get(i)));
        state.load[e] = state.tally(e);
        state.count[e] = nested.get(i).size();
      }
      setCornerRow(state, big[i], old[i], old[j], 0);
      setCornerRow(state, small[i], old[i], 0, 0);
      pmap.movedWires.addAll(nested.get(i));
      if (notes != null) {
        notes.add(new WiresNote(pathsOf(state, nested.get(i))));
      }
      for (int pos = 0; pos < nested.get(i).size(); pos++) {
        int w = nested.get(i).get(pos);
        List<Step> steps = state.wirePath.get(w);
        int m = 0;
        while (steps.get(m).tri() != t) {
          m++;
        }
        int leave = steps.get(m).edge();
        int slot = steps.get(m).slot();
        List<Step> instead;
        if (leave == outer[k]) { // came in over a_(i-1) a_i, goes out over a_i a_(i+1)
          instead = List.of(new Step(first, big[k], 1, pos), new Step(second, small[i], 0, pos), new Step(leave, big[i], 0, slot));
        } else {
          instead = List.of(new Step(second, big[i], 0, pos), new Step(first, small[i], 0, pos), new Step(leave, big[k], 1, slot));
        }
        steps.remove(m);
        steps.addAll(m, instead);
      }
    }
  }

  /** Local index in triangle {@code t} of the vertex opposite edge {@code e}. */
  private static int apex(PlanarMap pmap, int t, int e) {
    int k = pmap.localEdge(t, e);
    if (k < 0) {
      throw new IllegalArgumentException("edge " + e + " is not in triangle " + t);
    }
    return k;
  }

  /** Whether d lies inside the circle through a, b, c (counter-clockwise). */
  private static boolean inCircle(double[] a, double[] b, double[] c, double[] d) {
    double ax = a[0] - d[0];
    double ay = a[1] - d[1];
    double bx = b[0] - d[0];
    double by = b[1] - d[1];
    double cx = c[0] - d[0];
    double cy = c[1] - d[1];
    double det =
        ((ax * ax + ay * ay) * (bx * cy - cx * by) - (bx * bx + by * by) * (ax * cy - cx * ay))
            + (cx * cx + cy * cy) * (ax * by - bx * ay);
    double m = Math.max(1.0, Math.abs(ax * by - bx * ay));
    return det > 1e-12 * (m * m);
  }

  private static boolean inCircle(PlanarMap pmap, int t, int far) {
    return inCircle(
        xy(pmap, pmap.triV[3 * t]), xy(pmap, pmap.triV[3 * t + 1]), xy(pmap, pmap.triV[3 * t + 2]), xy(pmap, far));
  }

  /** The quadrilateral b p d q round a gate, with its outer edges and the triangles beyond them. */
  private record Quad(
      int e, int t1, int t2, int i1, int i2, int b, int p, int q, int d, int eBp, int eQb, int ePd,
      int eDq, int nBp, int nQb, int nPd, int nDq) {}

  /**
   * The quadrilateral b p d q round gate {@code e} = p q, with its outer edges and the triangles
   * beyond them, or null if the edge cannot be flipped.
   */
  private static Quad quad(PlanarMap pmap, int e) {
    if (pmap.edgeKind[e] != PlanarMap.GATE) {
      return null;
    }
    int t1 = pmap.edgeT[2 * e];
    int t2 = pmap.edgeT[2 * e + 1];
    if (t1 < 0 || t2 < 0) {
      return null;
    }
    int i1 = apex(pmap, t1, e);
    int i2 = apex(pmap, t2, e);
    int b = pmap.triV[3 * t1 + i1];
    int p = pmap.triV[3 * t1 + (i1 + 1) % 3];
    int q = pmap.triV[3 * t1 + (i1 + 2) % 3];
    int d = pmap.triV[3 * t2 + i2];
    if (cross(xy(pmap, b), xy(pmap, p), xy(pmap, d)) <= 1e-12 || cross(xy(pmap, b), xy(pmap, d), xy(pmap, q)) <= 1e-12) {
      return null; // not convex
    }
    int eBp = pmap.triE[3 * t1 + (i1 + 2) % 3];
    int eQb = pmap.triE[3 * t1 + (i1 + 1) % 3];
    int ePd = pmap.triE[3 * t2 + (i2 + 1) % 3];
    int eDq = pmap.triE[3 * t2 + (i2 + 2) % 3];
    int nBp = pmap.triN[3 * t1 + (i1 + 2) % 3];
    int nQb = pmap.triN[3 * t1 + (i1 + 1) % 3];
    int nPd = pmap.triN[3 * t2 + (i2 + 1) % 3];
    int nDq = pmap.triN[3 * t2 + (i2 + 2) % 3];
    return new Quad(e, t1, t2, i1, i2, b, p, q, d, eBp, eQb, ePd, eDq, nBp, nQb, nPd, nDq);
  }

  /** The map's side of {@link #flip}; logs how to undo it. */
  private static void flipMap(PlanarMap pmap, Quad x) {
    int e = x.e();
    List<TriAt> tris = List.of(new TriAt(x.t1(), triangleRow(pmap, x.t1())), new TriAt(x.t2(), triangleRow(pmap, x.t2())));
    EdgeRow edge = edgeRow(pmap, e);
    List<EdgeTris> moved = List.of(edgeTris(pmap, x.ePd()), edgeTris(pmap, x.eQb()));
    List<TriNbrs> nbrs = new ArrayList<>();
    for (int n : new int[] {x.nPd(), x.nQb()}) {
      if (n >= 0) {
        nbrs.add(new TriNbrs(n, nbrsOf(pmap, n)));
      }
    }
    List<SpokeChange> spokes = new ArrayList<>();
    writeTriangle(pmap, x.t1(), new int[] {x.b(), x.p(), x.d()}, new int[] {x.ePd(), e, x.eBp()}, new int[] {x.nPd(), x.t2(), x.nBp()});
    writeTriangle(pmap, x.t2(), new int[] {x.b(), x.d(), x.q()}, new int[] {x.eDq(), x.eQb(), e}, new int[] {x.nDq(), x.nQb(), x.t1()});
    repoint(pmap, x.ePd(), x.nPd(), x.t2(), x.t1());
    repoint(pmap, x.eQb(), x.nQb(), x.t1(), x.t2());
    writeEdge(pmap, e, x.b(), x.d(), x.t1(), x.t2(), PlanarMap.GATE, -1, Double.NaN);
    Map<Integer, Site> owner = pmap.siteOfVertex;
    for (int v : new int[] {x.p(), x.q()}) {
      Site s = owner.get(v);
      if (s != null) {
        s.spokes.remove(Integer.valueOf(e));
        spokes.add(new SpokeChange(s.pad, false));
      }
    }
    for (int v : new int[] {x.b(), x.d()}) {
      Site s = owner.get(v);
      if (s != null) {
        s.spokes.add(e);
        spokes.add(new SpokeChange(s.pad, true));
      }
    }
    refresh(pmap, e, x.eBp(), x.eQb(), x.ePd(), x.eDq());
    log(pmap).add(new FlipEntry(e, tris, edge, moved, new int[] {x.eBp(), x.eDq()}, nbrs, spokes));
  }

  /**
   * Replaces gate {@code e}, the diagonal p q of the quadrilateral b p d q made by its two
   * triangles, by the other diagonal b d, keeping its edge id. Every wire keeps the edges of the
   * quadrilateral it used, so no wire's relation to another changes. Returns false, changing
   * nothing, if the edge is not a gate, the quadrilateral is not convex, or a wire would cross the
   * new gate twice.
   */
  public static boolean flip(PlanarMap pmap, TopoState state, int e) {
    Quad x = quad(pmap, e);
    if (x == null) {
      return false;
    }
    int t1 = x.t1();
    int t2 = x.t2();
    int i1 = x.i1();
    int i2 = x.i2();
    int b = x.b();
    int p = x.p();
    int d = x.d();
    int eBp = x.eBp();
    int eQb = x.eQb();
    int ePd = x.ePd();
    int eDq = x.eDq();

    // The wires, by which corner they cut (7.1). Along the old gate from p, those cutting p come
    // first, in each triangle.
    int[] c1 = cornerRow(state, t1);
    int[] c2 = cornerRow(state, t2);
    int c1b = c1[i1];
    int c1p = c1[(i1 + 1) % 3];
    int c2d = c2[i2];
    int c2p = c2[(i2 + 2) % 3];
    List<Integer> along = list(state.gateOrder.get(e));
    if (pmap.edgeV[2 * e] != p) {
      along = reversed(along);
    }
    int n = along.size();
    int lo = Math.min(c1p, c2p);
    int hi = Math.max(c1p, c2p);
    List<Integer> roundB = state.near(eBp, b, c1b);
    List<Integer> roundD = state.near(eDq, d, c2d);
    // Wires that went straight through: b p to d q, or q b to p d. From b they lie in the order
    // they have on their b-side edge.
    List<Integer> through = new ArrayList<>(along.subList(Math.min(lo, n), Math.min(hi, n)));
    if (c1p > c2p) {
      through = reversed(through);
    }
    List<Integer> newRow = new ArrayList<>(roundB); // from b to d
    newRow.addAll(through);
    newRow.addAll(reversed(roundD));
    if (new HashSet<>(newRow).size() != newRow.size() || newRow.size() >= 15) {
      return false; // a wire passing both b and d would cross the new gate twice; or no slots left
    }
    int bpDq = c1p > c2p ? hi - lo : 0;
    int qbPd = c1p > c2p ? 0 : hi - lo;
    // (the order the wires enter the map's moved wires, which is the order their gate paths are
    // stored in, and the barrier welded in)
    Set<Integer> wireSet = new LinkedHashSet<>(newRow);
    wireSet.addAll(along);
    for (int edge : new int[] {eBp, eQb, ePd, eDq}) {
      wireSet.addAll(list(state.gateOrder.get(edge)));
    }
    List<Integer> wires = new ArrayList<>(wireSet);
    Map<Integer, Integer> home = new HashMap<>();
    home.put(eBp, t1);
    home.put(ePd, t1);
    home.put(eDq, t2);
    home.put(eQb, t2);
    // a wire that starts or ends inside the quadrilateral cannot be carried over: not flipped
    for (int w : wires) {
      List<Step> steps = state.wirePath.get(w);
      int m = 0;
      while (m < steps.size()) {
        if (isIn(steps.get(m).tri(), t1, t2)) {
          if (m == 0 || !home.containsKey(steps.get(m - 1).edge())) {
            return false;
          }
          while (m + 1 < steps.size() && isIn(steps.get(m + 1).tri(), t1, t2) && steps.get(m).edge() == e) {
            m++;
          }
          if (!home.containsKey(steps.get(m).edge())) {
            return false;
          }
        }
        m++;
      }
    }

    List<Note> notes = state.journal;
    if (notes != null) {
      notes.add(new WiresNote(pathsOf(state, wires)));
      notes.add(new GateNote(e, state.gateOrder.get(e).toArray(), state.load[e], state.cap[e]));
      notes.add(new CntNote(t1, c1.clone()));
      notes.add(new CntNote(t2, c2.clone()));
    }
    flipMap(pmap, x);

    int[] v1 = {b, p, d};
    int[] v2 = {b, d, x.q()};
    List<Integer> row = b < d ? newRow : reversed(newRow);
    for (int w : wires) {
      List<Step> steps = state.wirePath.get(w);
      List<Step> out = new ArrayList<>();
      int m = 0;
      while (m < steps.size()) {
        if (!isIn(steps.get(m).tri(), t1, t2)) {
          out.add(steps.get(m));
          m++;
          continue;
        }
        int came = steps.get(m - 1).edge();
        while (m + 1 < steps.size() && isIn(steps.get(m + 1).tri(), t1, t2) && steps.get(m).edge() == e) {
          m++;
        }
        int leave = steps.get(m).edge();
        int slot = steps.get(m).slot();
        int ta = home.get(came);
        int tb = home.get(leave);
        int[] va = ta == t1 ? v1 : v2;
        int[] vb = tb == t1 ? v1 : v2;
        if (ta == tb) {
          out.add(new Step(leave, ta, indexOf(va, pmap.sharedVertex(came, leave)), slot));
        } else {
          out.add(new Step(e, ta, indexOf(va, pmap.sharedVertex(came, e)), row.indexOf(w)));
          out.add(new Step(leave, tb, indexOf(vb, pmap.sharedVertex(e, leave)), slot));
        }
        m++;
      }
      steps.clear();
      steps.addAll(out);
    }
    pmap.movedWires.addAll(wireSet);
    setRow(state.gateOrder.get(e), row);
    state.load[e] = state.tally(e);
    state.count[e] = row.size();
    setCapacity(pmap, state, e);
    setCornerRow(state, t1, c1b + bpDq, lo, c2d + qbPd);
    setCornerRow(state, t2, c1b + qbPd, c2d + bpDq, n - hi);
    return true;
  }

  private static boolean isIn(int t, int t1, int t2) {
    return t == t1 || t == t2;
  }

  private static int indexOf(int[] a, int v) {
    for (int i = 0; i < a.length; i++) {
      if (a[i] == v) {
        return i;
      }
    }
    throw new IllegalArgumentException(v + " is not in " + Arrays.toString(a));
  }

  /** Width estimate of a gate between vertices u and v (6.3). */
  private static double width(PlanarMap pmap, int u, int v, double length) {
    Map<Integer, Geometry> geoms = pmap.freeSpace != null ? pmap.freeSpace.obsGeom() : Map.of();
    int ou = pmap.vObs[u];
    int ov = pmap.vObs[v];
    double width = length;
    if (ou != ov && geoms.containsKey(ou) && geoms.containsKey(ov)) {
      double du = Geo.point(pmap.vx[u], pmap.vy[u]).distance(geoms.get(ov));
      double dv = Geo.point(pmap.vx[v], pmap.vy[v]).distance(geoms.get(ou));
      width = Math.min(width, Math.min(du, dv));
    }
    return width;
  }

  /**
   * Flips the edges facing the site until each is Delaunay (or cannot be flipped: a wall, a pad
   * edge, a quadrilateral that is not convex). Returns the number of flips. Every flip gives the
   * site one more spoke.
   */
  public static int legalise(PlanarMap pmap, TopoState state, Site site) {
    List<Integer> pending = new ArrayList<>();
    for (int e : List.copyOf(site.spokes)) {
      for (int j = 0; j < 2; j++) {
        int t = pmap.edgeT[2 * e + j];
        if (t >= 0) {
          addFacing(pmap, site, t, pending);
        }
      }
    }
    int flips = 0;
    while (!pending.isEmpty() && flips < 10_000) {
      int e = pending.remove(pending.size() - 1);
      if (pmap.edgeKind[e] != PlanarMap.GATE) {
        continue;
      }
      int t1 = pmap.edgeT[2 * e];
      int t2 = pmap.edgeT[2 * e + 1];
      if (t1 < 0 || t2 < 0) {
        continue;
      }
      if (site.hasVertex(pmap.triV[3 * t2 + apex(pmap, t2, e)])) {
        int tmp = t1;
        t1 = t2;
        t2 = tmp;
      }
      int top = pmap.triV[3 * t1 + apex(pmap, t1, e)];
      if (!site.hasVertex(top)) {
        continue; // no longer faces the site
      }
      int far = pmap.triV[3 * t2 + apex(pmap, t2, e)];
      if (site.hasVertex(far) || !inCircle(pmap, t1, far)) {
        continue;
      }
      if (!flip(pmap, state, e)) {
        continue;
      }
      flips++;
      for (int j = 0; j < 2; j++) {
        addFacing(pmap, site, pmap.edgeT[2 * e + j], pending);
      }
    }
    return flips;
  }

  /** The edges of triangle t that touch no vertex of the site, onto {@code pending}. */
  private static void addFacing(PlanarMap pmap, Site site, int t, List<Integer> pending) {
    for (int k = 0; k < 3; k++) {
      int x = pmap.triE[3 * t + k];
      if (!site.hasVertex(pmap.edgeV[2 * x]) && !site.hasVertex(pmap.edgeV[2 * x + 1])) {
        pending.add(x);
      }
    }
  }

  private static List<Integer> spokesAndHole(Site site) {
    List<Integer> edges = new ArrayList<>(site.spokes);
    for (int h : site.hole) {
      edges.add(h);
    }
    return edges;
  }

  /** The triangles that touch the site's hole, and all their edges (both sorted). */
  private static int[][] around(PlanarMap pmap, Site site) {
    TreeSet<Integer> tris = new TreeSet<>();
    for (int e : spokesAndHole(site)) {
      for (int j = 0; j < 2; j++) {
        int t = pmap.edgeT[2 * e + j];
        if (t >= 0) {
          tris.add(t);
        }
      }
    }
    TreeSet<Integer> all = new TreeSet<>();
    for (int t : tris) {
      for (int k = 0; k < 3; k++) {
        all.add(pmap.triE[3 * t + k]);
      }
    }
    return new int[][] {
      tris.stream().mapToInt(Integer::intValue).toArray(), all.stream().mapToInt(Integer::intValue).toArray()
    };
  }

  /**
   * Puts the site's hole at {@code holeXy} (centre {@code centre}) and brings up to date what
   * follows from the coordinates: the lengths, middles, widths and capacities of the edges at the
   * hole, the middles of the triangles round it. Nothing is joined differently. {@code widths}: per
   * edge, instead of estimating it (null: estimate).
   */
  private static void shift(PlanarMap pmap, Site site, double[] centre, double[][] holeXy, Map<Integer, Double> widths) {
    for (int i = 0; i < 3; i++) {
      pmap.vx[site.verts[i]] = holeXy[i][0];
      pmap.vy[site.verts[i]] = holeXy[i][1];
    }
    site.centre = new double[] {centre[0], centre[1]};
    pmap.padCentre.put(site.pad, site.centre);
    if (pmap.freeSpace != null) {
      pmap.freeSpace.obsGeom().put(site.obstacle, ringOf(holeXy));
    }
    int[][] ar = around(pmap, site);
    for (int e : spokesAndHole(site)) {
      writeEdge(pmap, e, pmap.edgeV[2 * e], pmap.edgeV[2 * e + 1], pmap.edgeT[2 * e], pmap.edgeT[2 * e + 1],
          pmap.edgeKind[e], pmap.edgeOwner[e], widths == null ? Double.NaN : widths.get(e));
    }
    for (int t : ar[0]) {
      int[] tv = Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3);
      pmap.triCen[2 * t] = centroidX(pmap, tv);
      pmap.triCen[2 * t + 1] = centroidY(pmap, tv);
    }
    refresh(pmap, ar[1]); // the way across a triangle is measured between the middles of its edges
  }

  /** The map's side of {@link #move}; logs how to undo it. */
  private static void moveMap(PlanarMap pmap, Site site, double[] point) {
    double dx = point[0] - site.centre[0];
    double dy = point[1] - site.centre[1];
    double[][] was = new double[3][];
    double[][] to = new double[3][];
    for (int i = 0; i < 3; i++) {
      was[i] = xy(pmap, site.verts[i]);
      to[i] = new double[] {was[i][0] + dx, was[i][1] + dy};
    }
    List<EdgeWidth> widths = new ArrayList<>();
    for (int e : spokesAndHole(site)) {
      widths.add(new EdgeWidth(e, pmap.edgeWidth[e]));
    }
    MoveEntry entry = new MoveEntry(site.pad, site.centre, new double[] {point[0], point[1]}, was, widths);
    shift(pmap, site, point, to, null);
    log(pmap).add(entry);
  }

  public static boolean move(PlanarMap pmap, TopoState state, Site site, double[] point) {
    return move(pmap, state, site, point, false);
  }

  /**
   * Moves the site to {@code point} without changing how anything is joined: the hole's three
   * vertices go there together, and every wire keeps the gates it crosses and its place on each
   * (13.3). Only lengths and capacities change.
   *
   * <p>Returns false, changing nothing, if a triangle at the site would turn over or be left with
   * less than {@link #MOVE_KEEPS} of its area (a move is a step: further is another move), or if a
   * gate at the site could then no longer hold the wires it has. {@code sure}: no test (to go back
   * to where the site was).
   */
  public static boolean move(PlanarMap pmap, TopoState state, Site site, double[] point, boolean sure) {
    double dx = point[0] - site.centre[0];
    double dy = point[1] - site.centre[1];
    if (!sure) {
      for (int t : around(pmap, site)[0]) {
        double[][] abc = new double[3][];
        double[][] pqr = new double[3][];
        for (int k = 0; k < 3; k++) {
          int v = pmap.triV[3 * t + k];
          abc[k] = xy(pmap, v);
          pqr[k] = site.hasVertex(v) ? new double[] {pmap.vx[v] + dx, pmap.vy[v] + dy} : abc[k];
        }
        if (cross(pqr[0], pqr[1], pqr[2]) < MOVE_KEEPS * cross(abc[0], abc[1], abc[2])) {
          return false;
        }
      }
    }
    List<Note> notes = state.journal;
    List<Integer> gates = List.copyOf(site.spokes);
    double[] before = new double[gates.size()];
    for (int i = 0; i < gates.size(); i++) {
      before[i] = state.cap[gates.get(i)];
    }
    moveMap(pmap, site, point);
    for (int e : gates) {
      setCapacity(pmap, state, e);
    }
    if (!sure) {
      boolean over = false;
      for (int e : gates) {
        over |= state.load[e] > state.cap[e] + 1e-9;
      }
      if (over) {
        rewind(pmap, log(pmap).size() - 1);
        for (int i = 0; i < gates.size(); i++) {
          state.cap[gates.get(i)] = before[i];
        }
        return false;
      }
    }
    if (notes != null) { // the map's log undoes the move; these put the capacities back with it
      for (int i = 0; i < gates.size(); i++) {
        int e = gates.get(i);
        notes.add(new GateNote(e, state.gateOrder.get(e).toArray(), state.load[e], before[i]));
      }
    }
    return true;
  }

  // ---- deleting a site ----

  /**
   * One edge of the ring round a site: the edge, the triangle beyond it, the triangle of the
   * site's surroundings it belongs to.
   */
  private record RingEdge(int edge, int nbr, int tri) {}

  private record Ring(List<Integer> ring, List<RingEdge> edges, TreeSet<Integer> roundHole) {}

  /**
   * The polygon round a site: its outer vertices counter-clockwise, and for each the edge to the
   * next one with the triangle beyond it and the triangle of the site's surroundings it belongs to.
   * Also those surroundings: every triangle that touches the hole. null if they do not form a ring.
   */
  private static Ring ring(PlanarMap pmap, Site site) {
    // (py: a set; only its members matter, or it is sorted)
    TreeSet<Integer> roundHole = new TreeSet<>();
    for (int e : spokesAndHole(site)) {
      for (int j = 0; j < 2; j++) {
        int t = pmap.edgeT[2 * e + j];
        if (t >= 0) {
          roundHole.add(t);
        }
      }
    }
    Map<Integer, int[]> after = new HashMap<>();
    for (int t : roundHole) {
      int inside = -1;
      int count = 0;
      for (int i = 0; i < 3; i++) {
        if (site.hasVertex(pmap.triV[3 * t + i])) {
          inside = i;
          count++;
        }
      }
      if (count == 1) { // (hole vertex, x, y): the ring runs from x to y
        int i = inside;
        after.put(pmap.triV[3 * t + (i + 1) % 3],
            new int[] {pmap.triV[3 * t + (i + 2) % 3], pmap.triE[3 * t + i], pmap.triN[3 * t + i], t});
      }
    }
    if (after.size() < 3 || roundHole.size() != after.size() + 3) {
      return null;
    }
    List<Integer> ring = new ArrayList<>();
    ring.add(after.keySet().stream().min(Integer::compare).orElseThrow());
    List<RingEdge> ringEdges = new ArrayList<>();
    while (true) {
      int[] nx = after.get(ring.get(ring.size() - 1));
      if (nx == null || ringEdges.size() > after.size()) {
        return null;
      }
      ringEdges.add(new RingEdge(nx[1], nx[2], nx[3]));
      if (nx[0] == ring.get(0)) {
        break;
      }
      ring.add(nx[0]);
    }
    return ring.size() == after.size() ? new Ring(ring, ringEdges, roundHole) : null;
  }

  /**
   * Triangles filling the polygon {@code ring} (vertex ids, counter-clockwise), by cutting ears off
   * it, as triples of positions in the ring. null if that fails.
   */
  private static List<int[]> fill(PlanarMap pmap, List<Integer> ring) {
    List<Integer> left = new ArrayList<>();
    for (int i = 0; i < ring.size(); i++) {
      left.add(i);
    }
    List<int[]> out = new ArrayList<>();
    while (left.size() > 3) {
      boolean cut = false;
      for (int n = 0; n < left.size(); n++) {
        int i = left.get(Math.floorMod(n - 1, left.size()));
        int j = left.get(n);
        int k = left.get((n + 1) % left.size());
        double[] a = xy(pmap, ring.get(i));
        double[] b = xy(pmap, ring.get(j));
        double[] c = xy(pmap, ring.get(k));
        if (cross(a, b, c) <= 1e-12) {
          continue;
        }
        boolean blocked = false;
        for (int m : left) {
          if (m != i && m != j && m != k) {
            double[] pm = xy(pmap, ring.get(m));
            if (cross(a, b, pm) >= 0 && cross(b, c, pm) >= 0 && cross(c, a, pm) >= 0) {
              blocked = true;
              break;
            }
          }
        }
        if (blocked) {
          continue;
        }
        out.add(new int[] {i, j, k});
        left.remove(n);
        cut = true;
        break;
      }
      if (!cut) {
        return null;
      }
    }
    if (cross(xy(pmap, ring.get(left.get(0))), xy(pmap, ring.get(left.get(1))), xy(pmap, ring.get(left.get(2)))) <= 1e-12) {
      return null;
    }
    out.add(new int[] {left.get(0), left.get(1), left.get(2)});
    return out;
  }

  /** A pair of ring positions (i, j): a side of a fill triangle, or a diagonal. */
  private record IJ(int i, int j) implements Comparable<IJ> {
    @Override
    public int compareTo(IJ o) {
      return i != o.i ? Integer.compare(i, o.i) : Integer.compare(j, o.j);
    }
  }

  /** A filled triangle: its id and its ring positions. */
  private record Filled(int tri, int[] pos) {}

  private record Plan(
      List<Integer> ring, List<RingEdge> ringEdges, TreeSet<Integer> roundHole, List<Filled> triangles,
      Map<IJ, Integer> side, Map<IJ, Integer> diagonals, Slot slot) {}

  /**
   * How the map looks once the site is gone: its surroundings, a polygon, are filled with
   * triangles again. Returns the ring, the new triangles and edges with the ids they take, and the
   * slot that is freed; or null.
   */
  private static Plan planDelete(PlanarMap pmap, Site site) {
    Ring found = ring(pmap, site);
    if (found == null) {
      return null;
    }
    List<Integer> ring = found.ring();
    List<int[]> fill = fill(pmap, ring);
    if (fill == null) {
      return null;
    }
    int n = ring.size();
    List<Integer> triIds = new ArrayList<>(found.roundHole());
    List<Integer> edgeIds = new ArrayList<>(site.spokes);
    edgeIds.sort(null);
    if (triIds.size() != n + 3 || edgeIds.size() != n + 3) {
      return null;
    }
    // (ring position i, ring position j) with j after i on a triangle's boundary -> that triangle
    Map<IJ, Integer> side = new LinkedHashMap<>();
    List<Filled> triangles = new ArrayList<>();
    for (int z = 0; z < Math.min(triIds.size(), fill.size()); z++) {
      int t = triIds.get(z);
      int[] tri = fill.get(z);
      triangles.add(new Filled(t, tri));
      for (int m = 0; m < 3; m++) {
        side.put(new IJ(tri[m], tri[(m + 1) % 3]), t);
      }
    }
    // (i, j) with i < j, not neighbours on the ring -> edge id
    Map<IJ, Integer> diagonals = new LinkedHashMap<>();
    for (IJ ij : new TreeSet<>(side.keySet())) {
      int dm = Math.floorMod(ij.j() - ij.i(), n);
      if (dm != 1 && dm != n - 1 && ij.i() < ij.j()) {
        diagonals.put(ij, edgeIds.get(diagonals.size()));
      }
    }
    int nd = diagonals.size();
    int[] slotEdges = new int[edgeIds.size() - nd + 3];
    for (int z = nd; z < edgeIds.size(); z++) {
      slotEdges[z - nd] = edgeIds.get(z);
    }
    for (int z = 0; z < 3; z++) {
      slotEdges[edgeIds.size() - nd + z] = site.hole[z];
    }
    int[] slotTris = new int[triIds.size() - (n - 2)];
    for (int z = n - 2; z < triIds.size(); z++) {
      slotTris[z - (n - 2)] = triIds.get(z);
    }
    Slot slot = new Slot(site.verts.clone(), slotEdges, slotTris);
    return new Plan(ring, found.edges(), found.roundHole(), triangles, side, diagonals, slot);
  }

  /** The map's side of {@link #delete}: logs how to undo it. */
  private static void deleteMap(PlanarMap pmap, Site site, Plan plan) {
    if (plan == null) {
      plan = planDelete(pmap, site);
    }
    List<Integer> ring = plan.ring();
    List<RingEdge> ringEdges = plan.ringEdges();
    Map<IJ, Integer> side = plan.side();
    Map<IJ, Integer> diagonals = plan.diagonals();
    Slot slot = plan.slot();
    int n = ring.size();
    List<Integer> sortedSpokes = new ArrayList<>(site.spokes);
    sortedSpokes.sort(null);
    double[][] holeXy = {xy(pmap, site.verts[0]), xy(pmap, site.verts[1]), xy(pmap, site.verts[2])};
    List<EdgeAt> edges = new ArrayList<>();
    for (int e : sortedSpokes) {
      edges.add(new EdgeAt(e, edgeRow(pmap, e)));
    }
    for (int e : site.hole) {
      edges.add(new EdgeAt(e, edgeRow(pmap, e)));
    }
    List<TriAt> tris = new ArrayList<>();
    for (int t : plan.roundHole()) {
      tris.add(new TriAt(t, triangleRow(pmap, t)));
    }
    List<EdgeTris> outer = new ArrayList<>();
    List<TriNbrs> nbrs = new ArrayList<>();
    for (RingEdge re : ringEdges) {
      outer.add(edgeTris(pmap, re.edge()));
    }
    for (RingEdge re : ringEdges) {
      if (re.nbr() >= 0) {
        nbrs.add(new TriNbrs(re.nbr(), nbrsOf(pmap, re.nbr())));
      }
    }
    List<Claim> claimed = new ArrayList<>();
    List<Claim> gained = new ArrayList<>();
    DeleteEntry entry =
        new DeleteEntry(site, slot, List.copyOf(site.spokes), holeXy, edges, tris, outer, nbrs, claimed, gained);
    Map<Integer, Site> owner = pmap.siteOfVertex;
    for (int e : List.copyOf(site.spokes)) { // a spoke may also be a spoke of the site at its other end
      for (int j = 0; j < 2; j++) {
        int v = pmap.edgeV[2 * e + j];
        Site other = owner.get(v);
        if (other != null && other != site) {
          other.spokes.remove(Integer.valueOf(e));
          claimed.add(new Claim(other.pad, e));
        }
      }
    }
    unregister(pmap, site);
    park(pmap, slot);

    for (var de : diagonals.entrySet()) {
      int i = de.getKey().i();
      int j = de.getKey().j();
      int e = de.getValue();
      writeEdge(pmap, e, ring.get(i), ring.get(j), side.get(new IJ(i, j)), side.get(new IJ(j, i)), PlanarMap.GATE, -1, Double.NaN);
      for (int v : new int[] {ring.get(i), ring.get(j)}) {
        Site s = owner.get(v);
        if (s != null) {
          s.spokes.add(e);
          gained.add(new Claim(s.pad, e));
        }
      }
    }
    for (Filled f : plan.triangles()) {
      int[] tri = f.pos();
      int[] nb = new int[3];
      int[] verts = new int[3];
      int[] es = new int[3];
      for (int m = 0; m < 3; m++) { // across the edge opposite tri[m], which runs from tri[m + 1] to tri[m + 2]
        int i = tri[(m + 1) % 3];
        int j = tri[(m + 2) % 3];
        nb[m] = Math.floorMod(j - i, n) == 1 ? ringEdges.get(i).nbr() : side.get(new IJ(j, i));
        verts[m] = ring.get(tri[m]);
        es[m] = edgeBetween(ringEdges, diagonals, n, i, j);
      }
      writeTriangle(pmap, f.tri(), verts, es, nb);
    }
    for (int i = 0; i < n; i++) {
      RingEdge re = ringEdges.get(i);
      repoint(pmap, re.edge(), re.nbr(), re.tri(), side.get(new IJ(i, (i + 1) % n)));
    }
    freeSlots(pmap).add(slot);
    List<Integer> changed = new ArrayList<>();
    for (RingEdge re : ringEdges) {
      changed.add(re.edge());
    }
    List<Integer> spokesThen = new ArrayList<>(entry.spokes());
    spokesThen.sort(null);
    changed.addAll(spokesThen);
    for (int h : site.hole) {
      changed.add(h);
    }
    refresh(pmap, changed);
    log(pmap).add(entry);
  }

  private static int edgeBetween(List<RingEdge> ringEdges, Map<IJ, Integer> diagonals, int n, int i, int j) {
    if (Math.floorMod(j - i, n) == 1) {
      return ringEdges.get(i).edge();
    }
    if (Math.floorMod(i - j, n) == 1) {
      return ringEdges.get(j).edge();
    }
    return diagonals.get(new IJ(Math.min(i, j), Math.max(i, j)));
  }

  /** A passage of a wire through the polygon: (wire, where in its path, edge in, edge out). */
  private record Run(int w, int first, int last, int came, int leave) {}

  /** A passage across a new edge, with where it crosses it. */
  private record Crossing(int offset, int along, Run run) {}

  /**
   * Takes a sleeping site out of the map, wherever it is and whenever it was made. The triangles
   * round the hole form a polygon; it is filled with triangles again, without the hole. Every wire
   * that crossed the polygon keeps the two edges of it that it came in and went out by, and crosses
   * whatever new edges lie between them, in the order the wires have on the polygon's boundary.
   * With the hole gone, which way round it a wire went no longer matters.
   *
   * <p>Returns false, changing nothing, if the site is a via, has a trace on it, or a wire that
   * passes the polygon twice would have to cross one of the new edges twice.
   */
  public static boolean delete(PlanarMap pmap, TopoState state, Site site) {
    if (site.active()) {
      return false;
    }
    for (int e : site.hole) {
      if (!state.gateOrder.get(e).isEmpty()) {
        return false;
      }
    }
    Plan plan = planDelete(pmap, site);
    if (plan == null) {
      return false;
    }
    List<Integer> ring = plan.ring();
    List<RingEdge> ringEdges = plan.ringEdges();
    TreeSet<Integer> roundHole = plan.roundHole();
    Map<IJ, Integer> side = plan.side();
    Map<IJ, Integer> diagonals = plan.diagonals();
    int n = ring.size();
    List<IntList> order = state.gateOrder;
    // ring edge -> its position (it runs from ring[i] to ring[i + 1])
    Map<Integer, Integer> at = new HashMap<>();
    for (int i = 0; i < ringEdges.size(); i++) {
      at.put(ringEdges.get(i).edge(), i);
    }

    // Every passage of a wire through the polygon: (wire, where in its path, edge in, edge out).
    TreeSet<Integer> wireSet = new TreeSet<>();
    for (int e : site.spokes) {
      wireSet.addAll(list(order.get(e)));
    }
    List<Integer> wires = new ArrayList<>(wireSet);
    for (int w : wires) {
      String wrong = state.inconsistency(w);
      if (wrong != null) {
        throw new IllegalStateException("deleting the site of pad " + site.pad + ": " + wrong);
      }
    }
    List<Run> runs = new ArrayList<>();
    for (int w : wires) {
      List<Step> steps = state.wirePath.get(w);
      int m = 0;
      while (m < steps.size()) {
        if (!roundHole.contains(steps.get(m).tri())) {
          m++;
          continue;
        }
        int first = m;
        while (m + 1 < steps.size() && roundHole.contains(steps.get(m + 1).tri())) {
          m++;
        }
        Run run = new Run(w, first, m, steps.get(first - 1).edge(), steps.get(m).edge());
        for (int e : new int[] {run.came(), run.leave()}) {
          if (!at.containsKey(e)) {
            boolean ofHole = false;
            for (int h : site.hole) {
              ofHole |= h == e;
            }
            throw new IllegalStateException("deleting the site of pad " + site.pad + ": wire " + w + " (steps "
                + first + ".." + m + " of " + steps.size() + ") passes by edge " + e + ", not on the ring"
                + (ofHole ? " but of the hole, which holds " + order.get(e).size() + " wires" : "")
                + "; kind " + pmap.edgeKind[e] + "; " + state.inconsistency());
          }
        }
        runs.add(run);
        m++;
      }
    }
    // The new edges each passage crosses: those with its two ring edges on opposite sides.
    Map<IJ, List<Crossing>> crossing = new LinkedHashMap<>();
    for (IJ d : diagonals.keySet()) {
      crossing.put(d, new ArrayList<>());
    }
    for (Run run : runs) {
      for (IJ d : diagonals.keySet()) {
        int i = d.i();
        int j = d.j();
        int ac = at.get(run.came());
        int al = at.get(run.leave());
        boolean aIn = i <= ac && ac < j;
        boolean bIn = i <= al && al < j;
        if (aIn != bIn) {
          int e = aIn ? run.came() : run.leave(); // its end on the arc from ring[i] round to ring[j]
          crossing.get(d).add(new Crossing(at.get(e) - i, along(pmap, order, ring, at, e, run.w()), run));
        }
      }
    }
    Map<IJ, List<Integer>> rows = new LinkedHashMap<>();
    for (var ce : crossing.entrySet()) {
      List<Crossing> found = ce.getValue();
      found.sort((x, y) -> x.offset() != y.offset() ? Integer.compare(x.offset(), y.offset()) : Integer.compare(x.along(), y.along()));
      List<Integer> row = new ArrayList<>();
      for (Crossing c : found) {
        row.add(c.run().w());
      }
      if (new HashSet<>(row).size() != row.size() || row.size() >= 15) {
        return false; // a wire would cross this edge twice; or no slots left
      }
      rows.put(ce.getKey(), row);
    }

    // whoever may want this undone says how far back (``undo``); the planner empties it every round
    List<Note> notes = journal(state);
    notes.add(new WiresNote(pathsOf(state, wires)));
    for (int e : spokesAndHole(site)) {
      notes.add(new GateNote(e, order.get(e).toArray(), state.load[e], state.cap[e]));
    }
    for (int t : roundHole) {
      notes.add(new CntNote(t, cornerRow(state, t)));
    }
    deleteMap(pmap, site, plan);
    clearFree(pmap, state);

    // edge of the filled polygon -> the triangles on its two sides
    Map<Integer, List<Integer>> home = new LinkedHashMap<>();
    for (var se : side.entrySet()) {
      int i = se.getKey().i();
      int j = se.getKey().j();
      Integer e =
          Math.floorMod(j - i, n) == 1
              ? Integer.valueOf(ringEdges.get(i).edge())
              : diagonals.get(new IJ(Math.min(i, j), Math.max(i, j)));
      home.computeIfAbsent(e, k -> new ArrayList<>()).add(se.getValue());
    }
    Map<Integer, int[]> count = new LinkedHashMap<>();
    for (Filled f : plan.triangles()) {
      count.put(f.tri(), new int[3]);
    }
    for (int e : diagonals.values()) {
      order.get(e).clear();
    }
    Map<Integer, List<Integer>> rowsByEdge = new HashMap<>();
    for (var de : diagonals.entrySet()) {
      IJ d = de.getKey();
      int e = de.getValue();
      List<Integer> row = rows.get(d);
      rowsByEdge.put(e, row);
      setRow(order.get(e), pmap.edgeV[2 * e] == ring.get(d.i()) ? row : reversed(row));
      state.load[e] = state.tally(e);
      state.count[e] = row.size();
      setCapacity(pmap, state, e);
    }
    List<Run> sortedRuns = new ArrayList<>(runs);
    // later passages first: indices stay valid
    sortedRuns.sort((x, y) -> x.w() != y.w() ? Integer.compare(x.w(), y.w()) : Integer.compare(y.first(), x.first()));
    for (Run run : sortedRuns) {
      int w = run.w();
      List<Step> steps = state.wirePath.get(w);
      int slotOut = steps.get(run.last()).slot();
      // Walk from the triangle behind the edge it came in by to the one behind the edge it leaves by.
      int t = home.get(run.came()).get(0);
      int prev = run.came();
      List<Step> out = new ArrayList<>();
      while (pmap.localEdge(t, run.leave()) < 0) {
        // the one edge of t, other than the one just crossed, that this passage crosses
        int nxt = -1;
        for (int k = 0; k < 3; k++) {
          int e = pmap.triE[3 * t + k];
          if (e != prev
              && rowsByEdge.containsKey(e)
              && rowsByEdge.get(e).contains(w)
              && separates(diagonals, e, at.get(run.came()), at.get(run.leave()))) {
            nxt = e;
            break;
          }
        }
        if (nxt < 0) {
          throw new IllegalStateException("a passage through the filled polygon has no way on");
        }
        int k = indexOf(Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3), pmap.sharedVertex(prev, nxt));
        out.add(new Step(nxt, t, k, order.get(nxt).index(w)));
        count.get(t)[k]++;
        int a = pmap.edgeT[2 * nxt];
        int b = pmap.edgeT[2 * nxt + 1];
        t = a == t ? b : a;
        prev = nxt;
      }
      int k = indexOf(Arrays.copyOfRange(pmap.triV, 3 * t, 3 * t + 3), pmap.sharedVertex(prev, run.leave()));
      out.add(new Step(run.leave(), t, k, slotOut));
      count.get(t)[k]++;
      for (int z = run.last(); z >= run.first(); z--) {
        steps.remove(z);
      }
      steps.addAll(run.first(), out);
    }
    for (var ce : count.entrySet()) {
      int[] c = ce.getValue();
      setCornerRow(state, ce.getKey(), c[0], c[1], c[2]);
    }
    pmap.movedWires.addAll(wires);
    state.resize();
    // The fill is whatever cutting ears gave. Make its inner edges Delaunay, as the map's edges were
    // before the site came.
    Set<Integer> inner = new HashSet<>(diagonals.values());
    List<Integer> pending = new ArrayList<>(new TreeSet<>(inner));
    for (int round = 0; round < 20 * inner.size() + 1; round++) {
      if (pending.isEmpty()) {
        break;
      }
      int e = pending.remove(pending.size() - 1);
      int t1 = pmap.edgeT[2 * e];
      int t2 = pmap.edgeT[2 * e + 1];
      int far = pmap.triV[3 * t2 + apex(pmap, t2, e)];
      if (inCircle(pmap, t1, far) && flip(pmap, state, e)) {
        for (int j = 0; j < 2; j++) {
          int t = pmap.edgeT[2 * e + j];
          for (int k = 0; k < 3; k++) {
            int x = pmap.triE[3 * t + k];
            if (inner.contains(x) && x != e) {
              pending.add(x);
            }
          }
        }
      }
    }
    return true;
  }

  /** Place of wire w on ring edge e, counted from the edge's first vertex on the ring. */
  private static int along(PlanarMap pmap, List<IntList> order, List<Integer> ring, Map<Integer, Integer> at, int e, int w) {
    int k = order.get(e).index(w);
    return pmap.edgeV[2 * e] == ring.get(at.get(e)) ? k : order.get(e).size() - 1 - k;
  }

  /** Whether new edge {@code e} has ring edges number a and b on opposite sides. */
  private static boolean separates(Map<IJ, Integer> diagonals, int e, int a, int b) {
    for (var de : diagonals.entrySet()) {
      if (de.getValue() == e) {
        int i = de.getKey().i();
        int j = de.getKey().j();
        return (i <= a && a < j) != (i <= b && b < j);
      }
    }
    throw new IllegalArgumentException(e + " is not a new edge");
  }

  // ---- waking and sleeping ----

  public static void setNet(PlanarMap pmap, TopoState state, Site site, int net) {
    setNet(pmap, state, site, net, 0.0);
  }

  /**
   * Makes the site a via of {@code net} keeping foreign centrelines {@code keep} away ({@link
   * #keepOff}), or puts it back to sleep with net -1. The capacity of its spokes follows: the rule
   * of 6.3 with the keep-off taken off the width.
   */
  public static void setNet(PlanarMap pmap, TopoState state, Site site, int net, double keep) {
    if (net < 0) {
      for (int e : site.hole) {
        if (!state.gateOrder.get(e).isEmpty()) {
          throw new IllegalArgumentException("a via with traces on it cannot be put to sleep");
        }
      }
      keep = 0.0;
    }
    site.net = net;
    site.keep = keep;
    pmap.padNet.put(site.pad, net);
    pmap.changes++;
    List<Integer> edges = spokesAndHole(site);
    // what passes it keeps another distance, what ends on it is of another net
    for (int e : edges) {
      pmap.edgeChanged[e] = pmap.changes;
    }
    for (int e : edges) {
      // the traces of its net that lie against it count while it sleeps, and not while it is a via
      state.load[e] = state.tally(e);
    }
    for (int e : site.spokes) {
      setCapacity(pmap, state, e);
    }
  }

  /**
   * Capacity of a gate from its width estimate (6.3), less the keep-off of an active site at
   * either end. (A trace of the via's own net that lies against the via needs no room beyond that
   * keep-off: it is not counted in the gate's load, {@link TopoState#tally}.)
   */
  public static void setCapacity(PlanarMap pmap, TopoState state, int e) {
    state.cap[e] = capacityOf(pmap, e);
  }

  /** What {@link #setCapacity} sets: the room of gate e by its width and the sites at its ends. */
  public static double capacityOf(PlanarMap pmap, int e) {
    double keep = 0.0;
    for (int j = 0; j < 2; j++) {
      Site site = pmap.siteOfVertex.get(pmap.edgeV[2 * e + j]);
      if (site != null) {
        keep += site.active() ? site.keep - atRule(pmap) : asleepKeep(pmap);
      }
    }
    return pmap.capacity(e, pmap.edgeWidth[e] - keep);
  }

  /**
   * Whether the site can be made active with this keep-off without putting any of its spokes over
   * capacity.
   */
  public static boolean fits(PlanarMap pmap, TopoState state, Site site, double keep) {
    int wasNet = site.net;
    double wasKeep = site.keep;
    site.net = Math.max(site.net, 0); // as if it were awake, with no trace of its own yet
    site.keep = keep;
    try {
      for (int e : site.spokes) {
        double before = state.cap[e];
        setCapacity(pmap, state, e);
        boolean ok = state.load[e] <= state.cap[e] + 1e-9;
        state.cap[e] = before;
        if (!ok) {
          return false;
        }
      }
      return true;
    } finally {
      site.net = wasNet;
      site.keep = wasKeep;
    }
  }

  /**
   * T18 ({@code Rules.atRule}; 0 without): what of an active site's keep-off a gate's capacity does
   * not count. The margin, which the drawing gives up where there is no room for it ({@code
   * Relax.keep}); and the hole's radius, which is in the keep-off because the gate ends on a
   * vertex of the hole and not at the via's middle: the vertex a gate ends on is never further
   * from the gate's other end than the middle is, so the gate's width less the keep-off from the
   * middle is room that is there.
   */
  public static double atRule(PlanarMap pmap) {
    return pmap.open == 0.0 ? 0.0 : SITE_RADIUS + Math.max(0.0, pmap.shift - pmap.open);
  }

  /**
   * What a sleeping site keeps wires away from its hole. It is a free point, with wires passing on
   * both sides (no other vertex of the map has that): half a pitch each way keeps the two sides a
   * pitch apart.
   */
  public static double asleepKeep(PlanarMap pmap) {
    return pmap.pitch / 2.0 + SITE_RADIUS;
  }

  /** What {@link #keepAt} says of a vertex. */
  public record Keep(double keep, int net) {}

  /** Vertex -> (keep-off, net) for the vertices of the sites (net -1 for one that is asleep). */
  public static Map<Integer, Keep> keepAt(PlanarMap pmap) {
    double quiet = asleepKeep(pmap);
    Map<Integer, Keep> out = new LinkedHashMap<>();
    for (Site site : pmap.sites.values()) {
      for (int v : site.verts) {
        out.put(v, new Keep(site.active() ? site.keep : quiet, site.net));
      }
    }
    return out;
  }

  /** The active sites as via pads, for the design-rule check and for output. */
  public static List<Pad> viaPads(PlanarMap pmap, Rules rules) {
    List<Pad> pads = new ArrayList<>();
    for (Site site : pmap.sites.values()) {
      if (site.active()) {
        Pad p = Pad.circle(site.pad, site.centre[0], site.centre[1], rules.viaDiameter(site.net) / 2.0, site.net, "via" + site.pad, null, true);
        p.clearance = rules.viaClearance(site.net);
        pads.add(p);
      }
    }
    return pads;
  }
}
