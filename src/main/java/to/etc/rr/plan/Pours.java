package to.etc.rr.plan;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Polygon;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pour;
import to.etc.rr.geom.Geo;

/**
 * The pours on layers that carry traces, sorted by what they are to the routing.
 *
 * <p>A zone on a power layer is a plane: no trace runs there, and it joins every pad of its net
 * that reaches it. A zone on a layer that carries traces is filled by the CAD tool after the
 * routing, around the traces, so it joins nothing for certain. Two kinds:
 *
 * <ul>
 *   <li><b>An island</b>: its outline holds two or more of its net's surface pads on its layer and
 *       no pad of another net. It is the copper that joins its net's pads there (a designer keeps other traces out of it: on PocketBeagle the SiP's
 *       VDD_1V8 and VDD_3V3A balls have no trace and no via, only such an island on Top). It is
 *       kept as a pour of its net, and is given to the routing as a pad of its net: other nets keep
 *       clear of it, its own may end on it.
 *   <li><b>A flood</b>: its outline holds surface pads of other nets (a ground fill round
 *       everything). The
 *       fill is cut by the traces that pass, so it is no pour to the routing: its pads are joined
 *       as if it were not there.
 *   <li>Neither: a plane, kept as it was. Round other nets' through-hole pads only (an inner plane
 *       on a layer the DSN calls a signal layer, as ulx3s's), or with fewer than two of its own
 *       surface pads (a two-layer board's ground on the back, reached through vias).
 * </ul>
 *
 * A net with no plane left (its pours dropped, or islands only) is no plane net: it is routed as any
 * other, its islands pads of it.
 */
public final class Pours {
  private Pours() {}

  /** The board as sorted, and what was done ("": nothing). */
  public record Sorted(Board board, String said) {}

  public static Sorted sort(Board board) {
    List<Pour> kept = new ArrayList<>();
    List<Pad> islands = new ArrayList<>();
    Map<String, Integer> floods = new TreeMap<>(); // net name -> floods dropped
    Map<String, Integer> isles = new TreeMap<>();
    int nextId = 0;
    for (Pad p : board.pads) {
      nextId = Math.max(nextId, p.padId + 1);
    }
    boolean changed = false; // (a pour dropped or an island made)
    Set<Integer> planed = new LinkedHashSet<>(); // nets with a plane: a pour that is no island
    Set<Pour> isled = new java.util.HashSet<>();
    for (Pour pour : board.pours) {
      if (!board.traces(pour.layer())) {
        kept.add(pour); // (a plane)
        planed.add(pour.net());
        continue;
      }
      String name = board.netNames.getOrDefault(pour.net(), "net " + pour.net());
      int kind = foreign(board, pour);
      if (kind == SURFACE) {
        floods.merge(name, 1, Integer::sum);
        changed = true;
        continue;
      }
      kept.add(pour);
      if (kind == THROUGH || own(board, pour) < 2) {
        planed.add(pour.net());
        continue; // (a plane: round other nets' holes, or reached through vias)
      }
      isles.merge(name, 1, Integer::sum);
      isled.add(pour);
      changed = true;
      for (Polygon part : Geo.polygons(pour.outline())) {
        Pad island = new Pad(nextId++, pour.net(), part, "island of " + name, Set.of(pour.layer()));
        Coordinate in = part.getInteriorPoint().getCoordinate();
        island.anchor = new double[] {in.x, in.y}; // (inside it, where its pour holds it)
        islands.add(island);
      }
    }
    if (!changed) {
      return new Sorted(board, "");
    }
    // A net whose pours are islands only has no plane: it is routed as traces, its islands pads of
    // it that its traces join (a pad its islands touch is joined by them already).
    kept.removeIf(p -> isled.contains(p) && !planed.contains(p.net()));
    Board out = board.shallowCopy();
    out.pours = kept;
    out.pads = new ArrayList<>(board.pads);
    out.pads.addAll(islands);
    Set<Integer> planes = new LinkedHashSet<>();
    for (Pour p : kept) {
      if (board.planeNets.contains(p.net())) {
        planes.add(p.net());
      }
    }
    out.planeNets = planes;
    List<String> said = new ArrayList<>();
    if (!isles.isEmpty()) {
      said.add(count(isles) + " kept as their nets' copper (nothing else in them): " + names(isles));
    }
    if (!floods.isEmpty()) {
      said.add(count(floods) + " left to the fill (other nets' pads in them; routed as if not there): " + names(floods));
    }
    Set<String> routed = new java.util.TreeSet<>();
    for (int n : board.planeNets) {
      if (!planes.contains(n)) {
        routed.add(board.netNames.getOrDefault(n, "net " + n));
      }
    }
    if (!routed.isEmpty()) {
      said.add("routed as traces, having no plane (an island a pad of its net): " + String.join(", ", routed));
    }
    return new Sorted(out, "pours on layers that carry traces: " + String.join("; ", said));
  }

  /** What of other nets the outline of a pour holds ({@link #foreign}). */
  static final int NONE = 0;

  static final int THROUGH = 1;

  static final int SURFACE = 2;

  /**
   * What of other nets' pads on its layer the outline of {@code pour} holds: a pad on that layer
   * alone ({@link #SURFACE}: a flood, filled round it), only pads through every layer ({@link
   * #THROUGH}: a plane, with a clearance hole round each, as an inner plane on a layer the DSN calls
   * a signal layer), or none.
   */
  static int foreign(Board board, Pour pour) {
    Geometry outline = pour.outline();
    org.locationtech.jts.geom.Envelope box = outline.getEnvelopeInternal();
    int found = NONE;
    for (Pad p : board.pads) {
      if (p.netId == pour.net() || !p.on(pour.layer())) {
        continue;
      }
      if (box.intersects(p.shape.getEnvelopeInternal()) && outline.intersects(p.shape)) {
        if (!through(board, p)) {
          return SURFACE;
        }
        found = THROUGH;
      }
    }
    return found;
  }

  /**
   * Whether a pad is on every layer of a board of several (a through-hole pad, a via). On a board
   * of one layer no pad is: a pour round other nets' pads there is a flood on the only layer the
   * traces have, not a plane under them.
   */
  static boolean through(Board board, Pad p) {
    return board.layers.size() > 1 && (p.layers == null || p.layers.size() >= board.layers.size());
  }

  /** How many pads of its net on its layer alone (surface pads) the outline of {@code pour} holds. */
  static int own(Board board, Pour pour) {
    Geometry outline = pour.outline();
    int n = 0;
    for (Pad p : board.pads) {
      if (p.netId == pour.net() && p.on(pour.layer()) && !through(board, p) && outline.intersects(p.shape)) {
        n++;
      }
    }
    return n;
  }

  private static int count(Map<String, Integer> m) {
    int n = 0;
    for (int v : m.values()) {
      n += v;
    }
    return n;
  }

  private static String names(Map<String, Integer> m) {
    List<String> out = new ArrayList<>();
    m.forEach((k, v) -> out.add(v == 1 ? k : k + " (" + v + ")"));
    return String.join(", ", out);
  }
}
