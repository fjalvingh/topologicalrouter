package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.io.Check;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.io.Ses;
import to.etc.weaveengine.plan.Options;
import to.etc.weaveengine.plan.Stitch;

/** {@link Stitch}: a trace wider than its via gets more vias where it changes layer. */
class StitchTest {
  @TempDir Path tmp;

  /**
   * Net P, 2 mm wide with 0.6 mm vias, from a pad on F.Cu to one on B.Cu: one via and three beside
   * it ({@link Stitch#MOST} in all; 2 / 0.6 asks four), each in the copper of both traces, the
   * file measured clean. With {@code --one-via} the one alone.
   */
  @Test
  void aWideTraceChangesLayerThroughAsManyViasAsItsWidthAsks() throws Exception {
    Path dsn = tmp.resolve("stitch.dsn");
    Files.writeString(dsn, DSN, StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(dsn.toString());
    int p = design.netIds.get("P");
    RoutingResult result = Router.routeBoard(design.board);
    assertTrue(result.unrouted.isEmpty(), () -> "unrouted " + result.unrouted);
    assertTrue(result.violations.isEmpty(), result.violations::toString);
    assertEquals(Stitch.MOST, count(result, p), result.stats.stitched);
    assertTrue(result.stats.stitched.startsWith("3 vias added beside 1 "), result.stats.stitched);
    Path ses = tmp.resolve("stitch.ses");
    Ses.writeSes(design, result, ses.toString());
    Check.Measured m = Check.measure(design, ses.toString());
    assertTrue(m.ok(), m::toString);

    Options one = new Options();
    one.stitch = false;
    RoutingResult alone = Router.routeBoard(Dsn.readDsn(dsn.toString()).board, Router.args().options(one));
    assertTrue(alone.unrouted.isEmpty());
    assertEquals(1, count(alone, p));
    assertEquals("", alone.stats.stitched);
  }

  private static int count(RoutingResult r, int net) {
    int n = 0;
    for (Pad v : r.vias()) {
      n += v.netId == net ? 1 : 0;
    }
    return n;
  }

  /** 20 x 10 mm, two layers; P (class Power: 2 mm, via 0.6/0.3) from a 2.5 mm pad on F.Cu to one on B.Cu. */
  private static final String DSN =
      """
      (pcb stitch
        (parser (host_cad weaveengine))
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal))
          (layer B.Cu (type signal))
          (boundary (path pcb 0 20000 0 20000 10000 0 10000 0 0 20000 0))
          (via "Via[0-1]_600:300_um")
          (rule (width 200) (clearance 200))
        )
        (placement
          (component TOP (place PA 3000 5000 front 0))
          (component BOT (place PB 17000 5000 front 0))
        )
        (library
          (image TOP (pin SMDF 1 0 0))
          (image BOT (pin SMDB 1 0 0))
          (padstack SMDF (shape (polygon F.Cu 0 -1250 -1250 1250 -1250 1250 1250 -1250 1250 -1250 -1250)) (attach off))
          (padstack SMDB (shape (polygon B.Cu 0 -1250 -1250 1250 -1250 1250 1250 -1250 1250 -1250 -1250)) (attach off))
          (padstack "Via[0-1]_600:300_um" (shape (circle F.Cu 600)) (shape (circle B.Cu 600)) (attach off))
        )
        (network
          (net P (pins PA-1 PB-1))
          (class Power P (circuit (use_via "Via[0-1]_600:300_um")) (rule (width 2000) (clearance 200)))
        )
        (wiring)
      )
      """;
}
