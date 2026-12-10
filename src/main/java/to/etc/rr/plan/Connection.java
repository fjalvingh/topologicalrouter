package to.etc.rr.plan;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import to.etc.rr.topo.Runs.GatePath;

/** One 2-pin connection; its wire id is {@code wireId}. */
public final class Connection {
  public final int wireId;
  public final int netId;
  public final int src;
  public final int dst;
  public double airLen;

  /** Gate load: 1 for a base-width trace. */
  public double weight = 1.0;

  /** Layers on which both pads can be reached. */
  public int[] layers = new int[0];

  /** Per layer. */
  public Map<Integer, GatePath> airwire = new LinkedHashMap<>();

  /** Per layer. */
  public Map<Integer, Set<Integer>> demandGates = new LinkedHashMap<>();

  /** Where it is routed (null: nowhere, or in pieces). */
  public Integer layer;

  public int fails;

  /** No path exists even with crossings allowed. */
  public boolean dead;

  /**
   * A connection routed through vias is made of pieces, one per layer it runs on: each an
   * ordinary connection of its own, from pad or via to via or pad, with this one as its {@code
   * parent}. They come and go together. Wire ids of the pieces, in order.
   */
  public int[] pieces = new int[0];

  /** Pad ids of the vias between them. */
  public int[] sites = new int[0];

  public Integer parent;

  /**
   * An escape ({@link Escape}): the open connection it was made for. It is a connection of its
   * own, from that one's ball to a via outside the array, and counts as none.
   */
  public Integer escapeOf;

  /**
   * A plane pad's stub ({@link PlaneStubs}): from the pad to a via of its own inside a plane of its
   * net. It counts as none, as an escape does.
   */
  public boolean plane;

  public Connection(int wireId, int netId, int src, int dst) {
    this.wireId = wireId;
    this.netId = netId;
    this.src = src;
    this.dst = dst;
  }

  public boolean routed() {
    return layer != null || pieces.length > 0;
  }

  /** {@code conn.parent or conn.wire_id}: the connection this one is a piece of, or itself. */
  public int whole() {
    return parent != null ? parent : wireId;
  }

  /**
   * A copy for another context ({@link Context#copy}). The airwires and demand gates are never
   * changed once made, and the arrays are replaced, never written: they are shared.
   */
  public Connection copy() {
    Connection c = new Connection(wireId, netId, src, dst);
    c.airLen = airLen;
    c.weight = weight;
    c.layers = layers;
    c.airwire = airwire;
    c.demandGates = demandGates;
    c.layer = layer;
    c.fails = fails;
    c.dead = dead;
    c.pieces = pieces;
    c.sites = sites;
    c.parent = parent;
    c.escapeOf = escapeOf;
    c.plane = plane;
    return c;
  }

  @Override
  public String toString() {
    return "Connection(" + wireId + ", net " + netId + ", " + src + " -> " + dst + ")";
  }
}
