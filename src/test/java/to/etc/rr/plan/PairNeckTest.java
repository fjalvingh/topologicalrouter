package to.etc.rr.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import to.etc.rr.board.Locals;
import to.etc.rr.board.Pair;
import to.etc.rr.board.Rules;
import to.etc.rr.geom.Geo;

/** A pair narrowed inside a rule area ({@code -Dwe.pairs.neck}: {@link PairNets#sideOf}, {@link PairNets#runs}). */
class PairNeckTest {
  // the mainboard's figures: 0.205 mm traces at a pitch of 0.409 outside, 0.1 at 0.201 in NECK_*
  private static final double HALF = 0.2045;
  private static final double WIDTH = 0.205;
  private static final double NHALF = 0.1005;
  private static final double NWIDTH = 0.1;

  /** A pair whose neck's area is x 4 to 20 and its core x 5 to 20 (a band 1 mm deep: more than the move of 0.104). */
  private static PairNets.Fat fat() {
    PairNets.Neck k = new PairNets.Neck("NECK", Geo.box(4, -5, 20, 5), Geo.box(5, -4, 19, 4), null, NHALF, NWIDTH, 0.101);
    return new PairNets.Fat(new Pair("X", 1, 2), 9, null, null, HALF, WIDTH, 0.5, 0.4, 0.2, 0.201, Set.of(), 2, List.of(k));
  }

  private static double yAt(List<double[]> line, double x) {
    for (int i = 0; i + 1 < line.size(); i++) {
      double[] a = line.get(i);
      double[] b = line.get(i + 1);
      if (a[0] <= x && x <= b[0] && b[0] > a[0]) {
        return a[1] + (b[1] - a[1]) * (x - a[0]) / (b[0] - a[0]);
      }
    }
    throw new AssertionError("no point at x " + x);
  }

  @Test
  void aSideMovesInAt45DegreesBeforeTheCoreAndKeepsItsPitchInside() {
    List<double[]> left = PairNets.sideOf(fat(), List.of(new double[] {0, 0}, new double[] {10, 0}), 1.0, 0);
    double move = HALF - NHALF;
    assertEquals(HALF, yAt(left, 2.0), 1e-9, "outside: the pair's pitch");
    assertEquals(HALF, yAt(left, 5.0 - move), 1e-9, "the move starts as far before the core as it moves in");
    assertEquals(HALF - move / 2.0, yAt(left, 5.0 - move / 2.0), 1e-9, "45 degrees");
    assertEquals(NHALF, yAt(left, 5.0), 1e-9, "at the core's edge: the neck's pitch");
    assertEquals(NHALF, yAt(left, 9.0), 1e-9, "inside");
    List<double[]> right = PairNets.sideOf(fat(), List.of(new double[] {0, 0}, new double[] {10, 0}), -1.0, 0);
    assertEquals(-NHALF, yAt(right, 9.0), 1e-9);
  }

  @Test
  void aSideLeavingTheCoreMovesOutAfterIt() {
    List<double[]> left = PairNets.sideOf(fat(), List.of(new double[] {10, 0}, new double[] {0, 0}), 1.0, 0); // (going west: the left is -y)
    java.util.Collections.reverse(left);
    double move = HALF - NHALF;
    assertEquals(-NHALF, yAt(left, 6.0), 1e-9);
    assertEquals(-HALF, yAt(left, 5.0 - move), 1e-9);
  }

  @Test
  void aSideIsDrawnNarrowInsideTheAreaAndAtItsWidthOutside() {
    List<PairNets.Run> runs = PairNets.runs(fat(), List.of(new double[] {0, HALF}, new double[] {10, NHALF}), 0);
    assertEquals(2, runs.size());
    assertEquals(WIDTH, runs.get(0).width(), 1e-12);
    assertEquals(0.201, runs.get(0).gap(), 1e-12);
    assertEquals(NWIDTH, runs.get(1).width(), 1e-12);
    assertEquals(0.101, runs.get(1).gap(), 1e-12);
    assertEquals(4.0, runs.get(0).pts().get(runs.get(0).pts().size() - 1)[0], 1e-9, "cut at the area's edge");
    assertEquals(4.0, runs.get(1).pts().get(0)[0], 1e-9);
  }

  @Test
  void withoutNecksTheSideIsTheOffsetAndOneRun() {
    PairNets.Fat f = new PairNets.Fat(new Pair("X", 1, 2), 9, null, null, HALF, WIDTH, 0.5, 0.4, 0.2, 0.201, Set.of(), 2);
    List<double[]> c = List.of(new double[] {0, 0}, new double[] {10, 0}, new double[] {10, 10});
    List<double[]> a = PairNets.sideOf(f, c, 1.0, 0);
    List<double[]> b = PairNets.offset(c, HALF);
    assertEquals(b.size(), a.size());
    for (int i = 0; i < a.size(); i++) {
      assertEquals(b.get(i)[0], a.get(i)[0], 0.0);
      assertEquals(b.get(i)[1], a.get(i)[1], 0.0);
    }
    List<PairNets.Run> runs = PairNets.runs(f, a, 0);
    assertEquals(1, runs.size());
    assertTrue(runs.get(0).pts() == a, "the line itself");
  }

  @Test
  void aWideNetNarrowsOnlyInTheAreasGivenForIt() {
    Rules r = new Rules(0.2, 0.2);
    r.netWidth.put(9, 0.614);
    r.fixedWidth.add(9);
    Locals l = new Locals();
    l.area("core", Geo.box(0, 0, 1, 1), null);
    l.fixedNecks.put(9, Map.of(0, 0.301));
    assertEquals(0.301, l.width(r, 9, 0, 1L), 1e-12);
    assertEquals(0.614, l.width(r, 9, 0, 0L), 1e-12);
    assertEquals(0.2, l.width(r, 3, 0, 1L), 1e-12, "another net keeps its width there");
  }
}
