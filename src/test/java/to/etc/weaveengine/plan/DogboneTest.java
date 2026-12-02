package to.etc.weaveengine.plan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.weaveengine.Router;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Component;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;

/** Dog-bone vias under area arrays ({@link Dogbone}). */
public class DogboneTest {
  static final double PITCH = 1.0;
  static final int GROUND = 1000;

  /**
   * An n x n array of 0.5 mm balls at 1.0 mm pitch in the middle of a 40 mm board, two layers;
   * each ball on a net of its own with a pad of that net on a ring round the array, except the
   * balls {@code grounded} (ball index i * n + j), which are on a ground net with a plane on the
   * back.
   */
  public static Board bga(int n, Set<Integer> grounded) {
    Rules rules = new Rules(0.15, 0.15);
    rules.viaDiameter = 0.45;
    rules.viaDrill = 0.2;
    Board board = Board.rectangle(40, 40, rules, List.of("F.Cu", "B.Cu"));
    Component u1 = new Component("U1");
    double c = 20.0;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        int id = i * n + j;
        double x = c + (i - (n - 1) / 2.0) * PITCH;
        double y = c + (j - (n - 1) / 2.0) * PITCH;
        int net = grounded.contains(id) ? GROUND : id;
        board.pads.add(Pad.circle(id, x, y, 0.25, net, "U1-" + id, Set.of(0), false));
        u1.pads.add(id);
      }
    }
    board.components.add(u1);
    int others = 0;
    for (int id = 0; id < n * n; id++) {
      if (!grounded.contains(id)) {
        others++;
      }
    }
    int k = 0;
    for (int id = 0; id < n * n; id++) {
      if (grounded.contains(id)) {
        continue;
      }
      double a = 2 * Math.PI * k / others;
      board.pads.add(Pad.rect(n * n + id, c + 14 * Math.cos(a), c + 14 * Math.sin(a), 0.8, 0.8, id, 0, "P" + id, Set.of(0)));
      k++;
    }
    if (!grounded.isEmpty()) {
      board.planeNets = new LinkedHashSet<>(Set.of(GROUND));
      board.pours = new ArrayList<>(List.of(new Pour(GROUND, 1, Geo.box(1, 1, 39, 39))));
    }
    return board;
  }

  static Map<Integer, Pad> byId(Board board) {
    Map<Integer, Pad> out = new HashMap<>();
    for (Pad p : board.pads) {
      out.put(p.padId, p);
    }
    return out;
  }

  @Test
  void theLatticeOfATurnedArrayIsFound() {
    List<Pad> pads = new ArrayList<>();
    double t = Math.toRadians(30);
    for (int i = 0; i < 5; i++) {
      for (int j = 0; j < 5; j++) {
        double u = i * 0.8;
        double v = j * 0.8;
        pads.add(Pad.circle(i * 5 + j, 10 + u * Math.cos(t) - v * Math.sin(t), 10 + u * Math.sin(t) + v * Math.cos(t), 0.2, 1));
      }
    }
    Dogbone.Lattice lat = Dogbone.lattice(pads);
    assertNotNull(lat);
    assertEquals(0.8, lat.pitch(), 1e-9);
    // every ball on its place, each place once
    Set<Long> seen = new HashSet<>();
    for (int k = 0; k < pads.size(); k++) {
      int[] ij = lat.at()[k];
      double[] p = lat.point(ij[0], ij[1]);
      assertEquals(0.0, Geo.hypot(p[0] - pads.get(k).centre()[0], p[1] - pads.get(k).centre()[1]), 1e-9);
      assertTrue(seen.add(((long) ij[0] << 32) ^ (ij[1] & 0xffffffffL)));
    }
    // a staggered row is no lattice
    pads.add(Pad.circle(99, 10.4, 9.0, 0.2, 1));
    assertNull(Dogbone.lattice(pads));
  }

  /**
   * A footprint's corner marks (copper without a net, off the lattice, two to a place: ulx3s's
   * BGA-381) do not keep the part from being an array; a ball without a net on the lattice stays a
   * ball; a pad with a net off the lattice still makes it none.
   */
  @Test
  void cornerMarksWithoutANetDoNotKeepAPartFromBeingAnArray() {
    int n = 8;
    Board board = bga(n, Set.of());
    Component u1 = board.components.get(0);
    Map<Integer, Pad> pads = byId(board);
    pads.get(18).netId = -1; // a ball of ring 3 nothing is joined to
    double c = 20.0;
    double out = (n - 1) / 2.0 * PITCH + 0.75;
    int id = 5000;
    for (int sx = -1; sx <= 1; sx += 2) {
      for (int sy = -1; sy <= 1; sy += 2) {
        for (int k = 0; k < 2; k++) {
          board.pads.add(
              Pad.rect(id, c + sx * out, c + sy * out, k == 0 ? 0.127 : 0.508, k == 0 ? 0.508 : 0.127, -1, 0, "U1-X" + id, Set.of(0)));
          u1.pads.add(id++);
        }
      }
    }
    List<Dogbone.Field> fields = Dogbone.fields(board);
    assertEquals(1, fields.size());
    assertEquals(n * n, fields.get(0).balls().size());
    assertEquals(0, fields.get(0).imin());
    assertEquals(n - 1, fields.get(0).imax() - fields.get(0).imin());
    Dogbone.Result r = Dogbone.place(board, Dogbone.DEPTH);
    assertEquals(15, r.bones().size()); // rings 3 and 4 of an 8 x 8: 16 balls, one of them without a net
    // a mark with a net is a pad of the part that is no ball: no array, as before
    byId(board).get(5000).netId = 3;
    assertEquals(0, Dogbone.fields(board).size());
  }

  @Test
  void theAssignmentGivesAsManyAsCanHaveOneTheCheapest() {
    // a greedy first choice would give want 0 gap 0 and leave want 1 with none
    List<List<int[]>> edges = List.of(List.of(new int[] {0, 0}, new int[] {1, 1}), List.of(new int[] {0, 0}));
    assertArrayEquals(new int[] {1, 0}, Dogbone.assign(edges, 2));
    // of two that both fit, the cheaper
    edges = List.of(List.of(new int[] {0, 2}, new int[] {1, 0}), List.of(new int[] {0, 1}, new int[] {1, 1}));
    assertArrayEquals(new int[] {1, 0}, Dogbone.assign(edges, 2));
    // one gap for two: one of them goes without
    edges = List.of(List.of(new int[] {0, 0}), List.of(new int[] {0, 0}));
    int[] m = Dogbone.assign(edges, 1);
    assertEquals(1, (m[0] == 0 ? 1 : 0) + (m[1] == 0 ? 1 : 0));
  }

  /**
   * At depth 3, in an 8 x 8 array the balls of rings 3 and 4 get a via in the gap away from the middle, joined
   * by a stub; the outer two rings get none, except a ball of a plane net, whose via lands in its
   * plane. The via stands for its ball in the net's connections; the input board is not changed.
   */
  @Test
  void deepBallsAndPlaneBallsGetAViaInAGapBesideThem() {
    int n = 8;
    Set<Integer> grounded = Set.of(0, 9, 27); // ring 1, ring 2, ring 4
    Board board = bga(n, grounded);
    int before = board.pads.size();
    Dogbone.Result r = Dogbone.place(board, 3);
    assertEquals(before, board.pads.size());
    for (Pad p : board.pads) {
      assertEquals(-1, p.boned);
    }
    Map<Integer, Pad> pads = byId(r.board());
    Set<Integer> want = new HashSet<>(grounded);
    for (int i = 2; i < 6; i++) {
      for (int j = 2; j < 6; j++) {
        want.add(i * n + j);
      }
    }
    Set<Integer> got = new HashSet<>();
    Set<String> places = new HashSet<>();
    for (Dogbone.Bone b : r.bones()) {
      assertTrue(got.add(b.ball()));
      Pad ball = pads.get(b.ball());
      Pad via = pads.get(b.via());
      Pad stub = pads.get(b.stub());
      assertEquals(b.via(), ball.boned);
      assertEquals(b.ball(), via.boneOf);
      assertEquals(b.ball(), stub.boneOf);
      assertTrue(via.isVia && via.layers == null);
      assertEquals(Set.of(0), stub.layers);
      assertTrue(stub.shape.intersects(ball.shape) && stub.shape.intersects(via.shape));
      double[] bc = ball.centre();
      double[] vc = via.centre();
      double dx = vc[0] - bc[0];
      double dy = vc[1] - bc[1];
      assertEquals(PITCH / 2, Math.abs(dx), 1e-9); // in a gap between four balls
      assertEquals(PITCH / 2, Math.abs(dy), 1e-9);
      assertTrue(dx * (bc[0] - 20) > 0 && dy * (bc[1] - 20) > 0, "away from the middle"); // (no ball is on it)
      assertTrue(places.add(Math.round(vc[0] * 100) + "," + Math.round(vc[1] * 100)));
      assertArrayEquals(bc, b.line().get(0));
      assertArrayEquals(vc, b.line().get(1));
    }
    assertEquals(want, got);
    assertEquals("dog-bone vias under U1 " + want.size() + " of " + want.size(), r.said());
    // the connections are made to the vias, not to the balls or stubs
    List<Layer> layers = new ArrayList<>();
    for (int i = 0; i < r.board().layers.size(); i++) {
      layers.add(new Layer(i, r.board().layers.get(i), to.etc.weaveengine.topo.PlanarMap.build(r.board(), i)));
    }
    Context.Decomposed d = Context.decompose(r.board(), layers);
    Set<Integer> ends = new HashSet<>();
    for (Context.NetPair p : d.pairs()) {
      ends.add(p.a());
      ends.add(p.b());
    }
    for (Dogbone.Bone b : r.bones()) {
      if (b.net() != GROUND) {
        assertTrue(ends.contains(b.via()));
      }
      assertFalse(ends.contains(b.ball()) || ends.contains(b.stub()));
    }
    // a plane ball with a dog-bone is in its plane: nothing for the fanout after routing
    assertTrue(Fanout.lonely(r.board()).isEmpty());
    assertEquals(3, Fanout.lonely(board).size());
  }

  /**
   * An area that forbids vias over the left half of the array: the deep balls there get no
   * dog-bone, those of the right half get theirs in gaps clear of the area.
   */
  @Test
  void noDogboneInAnAreaThatForbidsVias() {
    Board board = bga(8, Set.of());
    assertEquals(16, Dogbone.place(board, 3).bones().size());
    board.addViaKeepout(
        List.of(new double[] {15, 15}, new double[] {20, 15}, new double[] {20, 25}, new double[] {15, 25}));
    Dogbone.Result r = Dogbone.place(board, 3);
    Map<Integer, Pad> pads = byId(r.board());
    assertEquals(8, r.bones().size());
    for (Dogbone.Bone b : r.bones()) {
      assertFalse(pads.get(b.via()).shape.intersects(board.viaKeepouts.get(0)));
      assertTrue(pads.get(b.ball()).centre()[0] > 20);
    }
  }

  @Test
  void noArrayNoDogbones() {
    Board board = bga(8, Set.of());
    board.pads.get(1).layers = Set.of(1); // a part whose pads are not all on one layer
    Dogbone.Result r = Dogbone.place(board, Dogbone.DEPTH);
    assertTrue(r.bones().isEmpty());
    assertSame(board, r.board());
    assertEquals("", r.said());
    // nor on one layer
    Board one = bga(8, Set.of());
    one.layers = List.of("F.Cu");
    assertTrue(Dogbone.place(one, Dogbone.DEPTH).bones().isEmpty());
  }

  /** Room on the back side taken: a via that would not keep its clearance is not put there. */
  @Test
  void aViaKeepsItsClearances() {
    Board board = bga(8, Set.of());
    // a pad on the back under the gap away from the middle of ball (2, 2), of another net
    double x = 20 + (2 - 3.5) * PITCH - PITCH / 2;
    double y = 20 + (2 - 3.5) * PITCH - PITCH / 2;
    board.pads.add(Pad.rect(500, x, y, 0.4, 0.4, 77, 0, "C1-1", Set.of(1)));
    board.pads.add(Pad.rect(501, 35, 35, 0.4, 0.4, 77, 0, "C1-2", Set.of(1)));
    Dogbone.Result r = Dogbone.place(board, Dogbone.DEPTH);
    Map<Integer, Pad> pads = byId(r.board());
    Pad ball = pads.get(2 * 8 + 2);
    assertTrue(ball.boned >= 0, "it gets another gap");
    double[] vc = pads.get(ball.boned).centre();
    assertFalse(Geo.hypot(vc[0] - x, vc[1] - y) < 1e-6);
    for (Dogbone.Bone b : r.bones()) {
      assertTrue(pads.get(b.via()).shape.distance(pads.get(500).shape) >= 0.15 - 1e-9);
    }
  }

  @Test
  void anArrayIsAnArray() {
    Board board = bga(8, Set.of());
    List<Pad> balls = board.pads.subList(0, 64);
    assertTrue(Router.array(balls));
  }
}
