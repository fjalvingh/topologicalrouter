package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.io.Check;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.io.Ses;
import to.etc.weaveengine.plan.Dogbone;
import to.etc.weaveengine.plan.DogboneTest;

/** A net class's own via ({@code use_via}): read, placed, written and checked at its size. */
class ClassViaTest {
  @TempDir Path tmp;

  @Test
  void aClassThatNamesItsOwnViaHasItsNetsViasOfThatSize() throws Exception {
    Path dsn = tmp.resolve("vias.dsn");
    Files.writeString(dsn, VIAS_DSN, StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(dsn.toString());
    Rules rules = design.board.rules;
    int a = design.netIds.get("A");
    int b = design.netIds.get("B");
    assertEquals(0.6, rules.viaDiameter(a), 1e-9);
    assertEquals(0.3, rules.viaDrill(a), 1e-9);
    assertEquals(1.0, rules.viaDiameter(b), 1e-9);
    assertEquals(0.5, rules.viaDrill(b), 1e-9);
    assertFalse(rules.netVia.containsKey(a));
    assertEquals("0.6/0.3 (1/0.5 for 1 net)", rules.viasNote());

    RoutingResult result = Router.routeBoard(design.board);
    assertTrue(result.unrouted.isEmpty(), () -> "unrouted " + result.unrouted);
    assertTrue(result.violations.isEmpty(), result.violations::toString);
    Map<Integer, Double> radius = new HashMap<>();
    for (Pad v : result.vias()) {
      radius.put(v.netId, v.radius);
    }
    assertEquals(0.3, radius.get(a), 1e-9, "the default via for A");
    assertEquals(0.5, radius.get(b), 1e-9, "the class's via for B");

    Path ses = tmp.resolve("vias.ses");
    Ses.writeSes(design, result, ses.toString());
    String text = Files.readString(ses);
    assertTrue(text.contains("(padstack \"Via[0-1]_1000:500_um\""), text);
    assertTrue(text.contains("(padstack \"Via[0-1]_600:300_um\""), text);
    Check.Session session = Check.readSession(ses.toString());
    Map<String, Double> diameter = new HashMap<>();
    Map<String, Double> drill = new HashMap<>();
    for (Check.Via v : session.vias()) {
      diameter.put(v.net(), v.diameter());
      drill.put(v.net(), v.drill());
    }
    assertEquals(0.6, diameter.get("A"), 1e-9);
    assertEquals(1.0, diameter.get("B"), 1e-9);
    assertEquals(0.5, drill.get("B"), 1e-9);
    Check.Measured m = Check.measure(design, ses.toString());
    assertTrue(m.ok(), m::toString);
  }

  @Test
  void aViaOfAnotherSizeAsksWhatTheHoleClearanceAsksBeyondItsRing() {
    Rules rules = new Rules(0.2, 0.15);
    rules.viaDiameter = 0.45;
    rules.viaDrill = 0.25;
    rules.holeClearance = 0.25;
    rules.viaClearance = 0.25 - 0.1; // (as io.Kicad sets it for the default: the ring is 0.1)
    rules.netVia.put(7, new double[] {0.8, 0.4});
    rules.netVia.put(8, new double[] {0.5, 0.4});
    assertEquals(0.15, rules.viaClearance(3), 1e-9);
    assertEquals(0.05, rules.viaClearance(7), 1e-9, "a ring of 0.2: the hole asks 0.05 more");
    assertEquals(0.2, rules.viaClearance(8), 1e-9, "a ring of 0.05");
    assertEquals(0.8, rules.largestVia(), 1e-9);
    assertEquals(0.2, rules.mostViaClearance(), 1e-9);
    Rules copy = rules.copy();
    assertEquals(0.8, copy.viaDiameter(7), 1e-9);
    assertEquals(0.25, copy.holeClearance, 1e-9);
  }

  /**
   * Under a ball array at 1.0 mm a dog-bone's via is the board's smallest (0.45), whatever the
   * ball's class asks (1.0, which would not fit between four balls, or 0.5, which would): it
   * carries what the ball does, and a larger one takes the channels the traces leave the array by.
   * Said so, with its drill on the via.
   */
  @Test
  void aDogBonesViaIsTheBoardsSmallest() {
    int n = 8;
    Board board = DogboneTest.bga(n, Set.of());
    int big = 2 * n + 3; // ring 3
    int fits = 3 * n + 2;
    board.rules.netVia.put(big, new double[] {1.0, 0.5});
    board.rules.netVia.put(fits, new double[] {0.5, 0.25});
    Dogbone.Result r = Dogbone.place(board, 3);
    Map<Integer, Pad> byId = new HashMap<>();
    for (Pad p : r.board().pads) {
      byId.put(p.padId, p);
    }
    Pad ballBig = byId.get(big);
    Pad ballFits = byId.get(fits);
    assertTrue(ballBig.boned >= 0 && ballFits.boned >= 0, "both balls have a dog-bone");
    Pad viaBig = byId.get(ballBig.boned);
    Pad viaFits = byId.get(ballFits.boned);
    assertNotNull(viaBig);
    assertEquals(0.225, viaBig.radius, 1e-9);
    assertEquals(0.2, viaBig.drill, 1e-9);
    assertEquals(0.2, board.rules.viaDrill(viaBig), 1e-9);
    assertEquals(0.225, viaFits.radius, 1e-9);
    assertEquals(0.2, viaFits.drill, 1e-9);
    assertTrue(r.said().contains("2 of nets whose class has a larger via"), r.said());
  }

  /** Nets A (default) and B (class Power, its own via of 1.0/0.5): a pad of each on each side. */
  private static final String VIAS_DSN =
      """
      (pcb vias
        (parser (host_cad weaveengine))
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal))
          (layer B.Cu (type signal))
          (boundary (path pcb 0 20000 0 20000 10000 0 10000 0 0 20000 0))
          (via "Via[0-1]_600:300_um" "Via[0-1]_1000:500_um")
          (rule (width 200) (clearance 150))
        )
        (placement
          (component TOP (place PA 3000 3000 front 0) (place PB 3000 7000 front 0))
          (component BOT (place QA 17000 3000 front 0) (place QB 17000 7000 front 0))
        )
        (library
          (image TOP (pin SMDF 1 0 0))
          (image BOT (pin SMDB 1 0 0))
          (padstack SMDF (shape (polygon F.Cu 0 -500 -500 500 -500 500 500 -500 500 -500 -500)) (attach off))
          (padstack SMDB (shape (polygon B.Cu 0 -500 -500 500 -500 500 500 -500 500 -500 -500)) (attach off))
          (padstack "Via[0-1]_600:300_um" (shape (circle F.Cu 600)) (shape (circle B.Cu 600)) (attach off))
          (padstack "Via[0-1]_1000:500_um" (shape (circle F.Cu 1000)) (shape (circle B.Cu 1000)) (attach off))
        )
        (network
          (net A (pins PA-1 QA-1))
          (net B (pins PB-1 QB-1))
          (class kicad_default A (circuit (use_via "Via[0-1]_600:300_um")) (rule (width 200) (clearance 150)))
          (class Power B (circuit (use_via "Via[0-1]_1000:500_um")) (rule (width 200) (clearance 150)))
        )
        (wiring)
      )
      """;
}
