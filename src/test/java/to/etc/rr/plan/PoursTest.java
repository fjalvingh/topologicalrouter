package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** {@link Pours}: a pour on a layer that carries traces is an island of its net or a flood. */
class PoursTest {
  static final int ISLE = 10;
  static final int FLOOD = 11;
  static final int PLANE = 12;
  static final int OTHER = 13;

  /**
   * Three layers, the middle one a power layer. Net ISLE: two pads in a pour on F.Cu with nothing
   * else in it. Net FLOOD: a pour on B.Cu round a pad of OTHER. Net PLANE: a pour on the power layer,
   * whatever is in it.
   */
  static Board board() {
    Board b = Board.rectangle(40, 20, new Rules(0.2, 0.15), List.of("F.Cu", "In1.Cu", "B.Cu"));
    b.powerLayers = new LinkedHashSet<>(Set.of(1));
    b.netNames = Map.of(ISLE, "ISLE", FLOOD, "FLOOD", PLANE, "PLANE", OTHER, "OTHER");
    b.pads.add(Pad.rect(0, 5, 5, 1, 1, ISLE, 0, "I1", Set.of(0)));
    b.pads.add(Pad.rect(1, 9, 5, 1, 1, ISLE, 0, "I2", Set.of(0)));
    b.pads.add(Pad.rect(2, 25, 5, 1, 1, FLOOD, 0, "F1", Set.of(2)));
    b.pads.add(Pad.rect(3, 30, 5, 1, 1, OTHER, 0, "O1", Set.of(2)));
    b.pads.add(Pad.rect(4, 35, 15, 1, 1, PLANE, 0, "P1", null));
    b.pads.add(Pad.rect(5, 32, 15, 1, 1, OTHER, 0, "O2", null));
    b.pads.add(Pad.rect(6, 15, 15, 1, 1, FLOOD, 0, "F2", Set.of(0)));
    b.pours = new ArrayList<>(List.of(
        new Pour(ISLE, 0, Geo.box(3, 3, 11, 7)),
        new Pour(FLOOD, 2, Geo.box(20, 2, 38, 8)),
        new Pour(PLANE, 1, Geo.box(1, 1, 39, 19))));
    b.planeNets = new LinkedHashSet<>(Set.of(ISLE, FLOOD, PLANE));
    return b;
  }

  @Test
  void anIslandStaysItsNetsCopperAFloodJoinsNothing() {
    Board b = board();
    int pads = b.pads.size();
    Pours.Sorted s = Pours.sort(b);
    Board out = s.board();
    // the plane is a pour still; the flood is not, and its net is routed; the island's net, which
    // has no plane, is routed too, its island a pad of it
    assertEquals(Set.of(PLANE), out.planeNets);
    assertEquals(1, out.pours.size());
    assertTrue(out.pours.stream().noneMatch(p -> p.net() == FLOOD));
    // the island is a pad of its net, on its layer, that its pour holds
    assertEquals(pads + 1, out.pads.size());
    Pad island = out.pads.get(out.pads.size() - 1);
    assertEquals(ISLE, island.netId);
    assertEquals(Set.of(0), island.layers);
    assertTrue(island.shape.contains(Geo.point(island.centre()[0], island.centre()[1])));
    // both nets are routed; the island touches the pads in it, which are joined by it so
    assertTrue(out.nets().containsKey(FLOOD));
    assertEquals(3, out.nets().get(ISLE).size());
    assertTrue(island.shape.intersects(out.pads.get(0).shape) && island.shape.intersects(out.pads.get(1).shape));
    assertTrue(s.said().contains("1 kept as their nets' copper"), s.said());
    assertTrue(s.said().contains("1 left to the fill"), s.said());
    assertTrue(s.said().contains("routed as traces, having no plane (an island a pad of its net): FLOOD, ISLE"), s.said());
    // the input is not changed
    assertEquals(pads, b.pads.size());
    assertEquals(3, b.pours.size());
  }

  /** A pour on a trace layer that holds none of its own pads there is a plane reached by vias. */
  @Test
  void aPourWithoutItsOwnPadsOnItsLayerStaysAPlane() {
    Board b = board();
    b.pours = new ArrayList<>(List.of(new Pour(ISLE, 2, Geo.box(1, 10, 18, 19)))); // (B.Cu: I1, I2 are on F.Cu)
    Pours.Sorted s = Pours.sort(b);
    assertSame(b, s.board());
    assertEquals("", s.said());
  }

  /** An island of a net that has a plane as well stays a pour: its pads reach the plane through vias. */
  @Test
  void anIslandOfANetWithAPlaneStaysAPour() {
    Board b = board();
    b.pours.add(new Pour(ISLE, 1, Geo.box(1, 10, 18, 19)));
    Board out = Pours.sort(b).board();
    assertTrue(out.planeNets.contains(ISLE));
    assertEquals(2, out.pours.stream().filter(p -> p.net() == ISLE).count());
    assertFalse(out.nets().containsKey(ISLE));
  }

  /**
   * An inner plane on a layer the DSN calls a signal layer holds other nets' through-hole pads (with
   * a hole round each): a plane still (ulx3s's GND on In2.Cu), not a flood.
   */
  @Test
  void aPourRoundOtherNetsThroughHolePadsIsAPlane() {
    Board b = board();
    b.pads.add(Pad.rect(7, 6, 15, 1, 1, ISLE, 0, "I3", null)); // (through-hole pads: on every layer)
    b.pads.add(Pad.rect(8, 9, 15, 1, 1, OTHER, 0, "O3", null));
    b.pours = new ArrayList<>(List.of(new Pour(ISLE, 2, Geo.box(1, 10, 18, 19))));
    Pours.Sorted s = Pours.sort(b);
    assertSame(b, s.board());
    assertEquals(Pours.THROUGH, Pours.foreign(b, b.pours.get(0)));
  }

  /**
   * On a board of one layer a pour round other nets' pads is a flood, through-hole pads or not: the
   * traces have no other layer, and its net is routed.
   */
  @Test
  void onABoardOfOneLayerAPourRoundOtherNetsPadsIsAFlood() {
    Board b = Board.rectangle(40, 20, new Rules(0.2, 0.15), List.of("F.Cu"));
    b.netNames = Map.of(FLOOD, "FLOOD", OTHER, "OTHER");
    b.pads.add(Pad.rect(0, 5, 5, 1, 1, FLOOD, 0, "F1", null));
    b.pads.add(Pad.rect(1, 30, 5, 1, 1, FLOOD, 0, "F2", Set.of(0)));
    b.pads.add(Pad.rect(2, 15, 5, 1, 1, OTHER, 0, "O1", null));
    b.pads.add(Pad.rect(3, 20, 5, 1, 1, OTHER, 0, "O2", Set.of(0)));
    b.pours = new ArrayList<>(List.of(new Pour(FLOOD, 0, Geo.box(1, 1, 39, 19))));
    b.planeNets = new LinkedHashSet<>(Set.of(FLOOD));
    assertEquals(Pours.SURFACE, Pours.foreign(b, b.pours.get(0)));
    Pours.Sorted s = Pours.sort(b);
    assertTrue(s.board().pours.isEmpty(), s.said());
    assertFalse(s.board().planeNets.contains(FLOOD), s.said());
  }

  @Test
  void aBoardWithPlanesOnlyIsLeftAsItIs() {
    Board b = board();
    b.pours = new ArrayList<>(List.of(b.pours.get(2)));
    Pours.Sorted s = Pours.sort(b);
    assertSame(b, s.board());
    assertEquals("", s.said());
  }
}
