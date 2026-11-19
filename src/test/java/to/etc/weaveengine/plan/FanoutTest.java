package to.etc.weaveengine.plan;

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
import org.locationtech.jts.geom.Geometry;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/** Vias down to planes ({@link Fanout}), on a board with nothing routed. */
class FanoutTest {
  /**
   * A pad of a plane net on the front at (5, 10), 1.0 x 1.4 mm; the net's plane is on the back,
   * from x = 1 to {@code right}.
   */
  static Board lonelyPad(double right) {
    Board board = Board.rectangle(30, 20, new Rules(0.25, 0.2), List.of("F.Cu", "B.Cu"));
    board.pads.add(Pad.rect(0, 5, 10, 1.0, 1.4, 0, 0, "", Set.of(0)));
    board.planeNets = new LinkedHashSet<>(Set.of(0));
    board.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(1, 1, right, 19))));
    return board;
  }

  static Fanout.Result fan(Board board) {
    return Fanout.fanout(board, Map.of(), Map.of(), Map.of(), List.of());
  }

  static double apart(double[] a, double[] b) {
    return Geo.hypot(a[0] - b[0], a[1] - b[1]);
  }

  /** By itself the pad gets a via right beside it, on the side tried first. */
  @Test
  void aLonelyPadGetsAViaBesideIt() {
    Fanout.Result r = fan(lonelyPad(29));
    assertEquals(1, r.vias().size());
    assertEquals(1, r.traces().size());
    assertTrue(r.left().isEmpty());
    double[] at = r.vias().get(0).centre();
    assertEquals(10.0, at[1], 1e-9);
    assertTrue(at[0] > 5.8 && at[0] < 5.95, () -> "via at " + at[0]);
  }

  /**
   * A via of the pad's net that the board has already, standing in the net's plane (a dog-bone
   * under a BGA beside a capacitor's pad): the pad is joined to it, and gets no via of its own on
   * top of it.
   */
  @Test
  void aPadBesideAViaOfItsNetInItsPlaneIsJoinedToIt() {
    Board board = lonelyPad(29);
    board.pads.add(Pad.circle(1, 6.1, 10, 0.3, 0, "via1", null, true));
    Fanout.Result r = fan(board);
    assertTrue(r.vias().isEmpty());
    assertTrue(r.left().isEmpty());
    assertEquals(1, r.traces().size());
    List<double[]> line = r.traces().get(0).points();
    assertEquals(0.0, apart(line.get(0), new double[] {5, 10}), 1e-9);
    assertEquals(0.0, apart(line.get(line.size() - 1), new double[] {6.1, 10}), 1e-9);
  }

  /**
   * A via of the pad's net outside the plane joins nothing, so the pad gets its own; its hole keeps
   * the rules' distance from the hole of the one there, though their copper is of one net.
   */
  @Test
  void aNewViaKeepsItsHoleFromTheHoleOfAViaOfItsNet() {
    Board board = lonelyPad(6.2); // (a via's centre lands in the plane up to x = 5.9)
    double[] old = {6.25, 10};
    board.pads.add(Pad.circle(1, old[0], old[1], 0.3, 0, "via1", null, true));
    Fanout.Result r = fan(board);
    assertEquals(1, r.vias().size());
    assertTrue(r.left().isEmpty());
    double[] at = r.vias().get(0).centre();
    Rules rules = board.rules;
    assertTrue(
        apart(at, old) >= rules.viaDrill + rules.holeToHole - 1e-9,
        () -> "holes " + (apart(at, old) - rules.viaDrill) + " mm apart");
    // (without the other via it would stand 0.4 mm from where that one is)
    double[] alone = fan(lonelyPad(6.2)).vias().get(0).centre();
    assertTrue(apart(alone, old) < rules.viaDrill + rules.holeToHole);
  }

  /**
   * An area that forbids vias and lets traces through, round the pad: the via stands outside it,
   * its copper too, and the trace to it crosses the area. With such an area over all the pad can
   * reach, the pad is left.
   */
  @Test
  void aPlaneViaStaysOutOfAnAreaThatForbidsVias() {
    Board board = lonelyPad(29);
    board.addViaKeepout(
        List.of(
            new double[] {3.5, 8}, new double[] {6.5, 8}, new double[] {6.5, 12}, new double[] {3.5, 12}));
    Geometry area = board.viaKeepouts.get(0);
    Fanout.Result r = fan(board);
    assertEquals(1, r.vias().size());
    assertTrue(r.left().isEmpty());
    assertFalse(r.vias().get(0).shape.intersects(area));
    assertTrue(Geo.line(r.traces().get(0).points()).intersects(area));
    // (it would have stood in it)
    assertTrue(fan(lonelyPad(29)).vias().get(0).shape.intersects(area));

    Board shut = lonelyPad(29);
    shut.addViaKeepout(
        List.of(new double[] {0, 0}, new double[] {30, 0}, new double[] {30, 20}, new double[] {0, 20}));
    Fanout.Result none = fan(shut);
    assertTrue(none.vias().isEmpty());
    assertEquals(1, none.left().size());
  }

  /**
   * Before routing ({@link Fanout#before}): the via and the stub are pads of the board the routing
   * is done on, the pad is no end any more, and the fanout after the routing passes it by. The
   * board given is not changed.
   */
  @Test
  void beforeRoutingTheViaAndTheStubBecomePartOfTheBoard() {
    Board board = lonelyPad(29);
    Dogbone.Result r = Fanout.before(board);
    assertEquals(1, board.pads.size());
    assertTrue(board.pads.get(0).terminal());
    assertEquals(1, r.bones().size());
    Dogbone.Bone bone = r.bones().get(0);
    assertEquals(1.0, bone.cap(), 1e-9); // (the pad's narrow side)
    assertEquals(3, r.board().pads.size());
    Pad pad = r.board().pads.get(0);
    Pad via = r.board().pads.stream().filter(p -> p.isVia).findFirst().orElseThrow();
    Pad stub = r.board().pads.stream().filter(p -> p.padId == bone.stub()).findFirst().orElseThrow();
    assertEquals(via.padId, pad.boned);
    assertFalse(pad.terminal());
    assertTrue(via.fanout);
    assertEquals(0, via.boneOf);
    assertEquals(via.padId, bone.via());
    assertEquals(0, stub.boneOf);
    assertEquals(Set.of(0), stub.layers);
    assertTrue(stub.shape.intersects(pad.shape) && stub.shape.intersects(via.shape));
    assertTrue(Fanout.lonely(r.board()).isEmpty());
    assertTrue(fan(r.board()).traces().isEmpty());

    // nothing to place: the board as it was
    Board shut = lonelyPad(29);
    shut.addViaKeepout(
        List.of(new double[] {0, 0}, new double[] {30, 0}, new double[] {30, 20}, new double[] {0, 20}));
    assertSame(shut, Fanout.before(shut).board());
  }
}
