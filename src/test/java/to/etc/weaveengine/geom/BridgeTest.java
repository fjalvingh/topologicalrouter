package to.etc.weaveengine.geom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.topo.PlanarMap;

/** The straight traces between pads of one net that the map shows as one obstacle ({@link Exits#bridgesMerged}). */
class BridgeTest {
  private static Board board(Pad... pads) {
    Board b = Board.rectangle(20, 20, new Rules(0.7, 0.2), null);
    b.pads.addAll(List.of(pads));
    return b;
  }

  /**
   * Three pads of one net in a column, 0.4 mm apart (a 5050 LED's): their grown shapes meet, so each
   * neighbouring pair is joined by a straight trace at the net's width, and the pair two apart is
   * not (the others join it anyway). A pair that a bridge joins already is left alone.
   */
  @Test
  void neighbouringPadsOfANetAreJoinedByAStraightTrace() {
    Board b =
        board(
            Pad.rect(0, 10.0, 8.9, 1.3, 0.7, 1),
            Pad.rect(1, 10.0, 10.0, 1.3, 0.7, 1),
            Pad.rect(2, 10.0, 11.1, 1.3, 0.7, 1));
    PlanarMap pmap = PlanarMap.build(b, 0);
    List<Exits.Bridge> got = Exits.bridgesMerged(b, 0, pmap, List.of());
    assertEquals(2, got.size());
    for (Exits.Bridge g : got) {
      assertEquals(1, g.net());
      assertEquals(0.7, g.width(), 1e-9);
      assertEquals(1, Math.abs(g.from() - g.to()));
      assertEquals(1.1, Math.hypot(g.line().get(1)[0] - g.line().get(0)[0], g.line().get(1)[1] - g.line().get(0)[1]), 1e-9);
    }
    assertEquals(1, Exits.bridgesMerged(b, 0, pmap, got.subList(0, 1)).size());
  }

  /**
   * No bridge where the trace would take room: between pads of two nets; between pads far enough
   * apart for a trace to pass (their grown shapes do not meet); and between pads that are out of
   * line, where the straight trace, grown as the pads are, leaves what the two pads shut already.
   */
  @Test
  void aBridgeTakesNoRoomFromAnything() {
    Board nets = board(Pad.rect(0, 10.0, 8.9, 1.3, 0.7, 1), Pad.rect(1, 10.0, 10.0, 1.3, 0.7, 2));
    assertTrue(Exits.bridgesMerged(nets, 0, PlanarMap.build(nets, 0), List.of()).isEmpty());
    Board apart = board(Pad.rect(0, 10.0, 7.0, 1.3, 0.7, 1), Pad.rect(1, 10.0, 10.0, 1.3, 0.7, 1));
    assertTrue(Exits.bridgesMerged(apart, 0, PlanarMap.build(apart, 0), List.of()).isEmpty());
    Board askew = board(Pad.rect(0, 10.0, 8.6, 0.7, 0.7, 1), Pad.rect(1, 11.3, 10.0, 0.7, 0.7, 1));
    assertTrue(Exits.bridgesMerged(askew, 0, PlanarMap.build(askew, 0), List.of()).isEmpty());
  }
}
