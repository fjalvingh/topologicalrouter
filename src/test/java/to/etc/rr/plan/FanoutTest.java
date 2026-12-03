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
import org.locationtech.jts.geom.Geometry;
import to.etc.rr.board.Board;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Pour;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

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
   * An area on the back that keeps traces out and lets vias through (KiCad's rule area that
   * forbids tracks and not vias, under a crystal): the via stands in it where it would stand
   * without it (T25). A keepout of the same area keeps the via out.
   */
  @Test
  void aPlaneViaMayStandInAnAreaThatKeepsTracesOut() {
    List<double[]> square =
        List.of(new double[] {3.5, 8}, new double[] {6.5, 8}, new double[] {6.5, 12}, new double[] {3.5, 12});
    double[] alone = fan(lonelyPad(29)).vias().get(0).centre();

    Board board = lonelyPad(29);
    board.addKeepout(square, Set.of(1));
    board.obstacles.get(0).tracesOnly = true;
    Geometry area = board.obstacles.get(0).shape;
    Fanout.Result r = fan(board);
    assertEquals(1, r.vias().size());
    assertTrue(r.left().isEmpty());
    assertTrue(r.vias().get(0).shape.intersects(area));
    assertEquals(0.0, apart(r.vias().get(0).centre(), alone), 1e-9);

    Board kept = lonelyPad(29);
    kept.addKeepout(square, Set.of(1));
    Fanout.Result out = fan(kept);
    assertEquals(1, out.vias().size());
    assertFalse(out.vias().get(0).shape.intersects(area));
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

  /**
   * A pad that is left says why ({@link Diagnosis}): its plane out of reach, with how far it is; or
   * the plane there and every place for the via refused, with what refuses them (here an area that
   * forbids vias: the board's own). On the empty board {@link Fanout#before} hands that on.
   */
  @Test
  void aPadThatIsLeftSaysWhy() {
    Board far = lonelyPad(29);
    far.pours = new ArrayList<>(List.of(new Pour(0, 1, Geo.box(20, 1, 29, 19))));
    Fanout.Result none = fan(far);
    assertEquals(1, none.left().size());
    assertEquals(1, none.why().size());
    Diagnosis.Open why = none.why().get(0);
    assertTrue(why.planePad());
    assertEquals(0, why.src());
    assertEquals(0, why.net());
    assertEquals(Diagnosis.Cause.NO_PLANE, why.cause());
    assertEquals(20 - 5.5, why.far(), 0.3); // (the fill stops a little short of its outline)
    assertTrue(why.blockers().isEmpty());

    Board shut = lonelyPad(29);
    shut.addViaKeepout(
        List.of(new double[] {0, 0}, new double[] {30, 0}, new double[] {30, 20}, new double[] {0, 20}));
    Diagnosis.Open closed = fan(shut).why().get(0);
    assertEquals(Diagnosis.Cause.NO_PLACE, closed.cause());
    assertEquals(1, closed.blockers().size());
    assertEquals(Diagnosis.Kind.COPPER, closed.blockers().get(0).kind());
    assertFalse(closed.blockers().get(0).kind().own());
    assertEquals(0, closed.free()); // (no place that only the router's own copper is in the way of)
    List<Diagnosis.Open> said = new ArrayList<>();
    Fanout.before(shut, said);
    assertEquals(List.of(closed), said);

    assertTrue(fan(lonelyPad(29)).why().isEmpty());
  }

  /**
   * A stub's copper as the router keeps clear of it holds all of the copper the file has: the round
   * end of a 2 mm stub too (mainboard, 2026-11-22: a trace 0.1908 mm from such an end where 0.2 is
   * asked, the polygon's sides cutting 19 um inside the circle).
   */
  @Test
  void aStubsPolygonHoldsItsRoundEnds() {
    List<double[]> line = List.of(new double[] {93.6075, 109.11}, new double[] {94.0216, 107.5645});
    Geometry kept = Room.stroke(line, 1.0);
    Geometry exact = Geo.buffer(Geo.line(line), 1.0, 256);
    assertTrue(exact.difference(kept).getArea() < 1e-9, "copper outside the polygon");
    // and no more than 2 % beyond it
    assertTrue(Geo.buffer(Geo.line(line), 1.0 * 1.02, 256).covers(kept));
  }
}
