package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.rr.io.Check;
import to.etc.rr.io.Design;
import to.etc.rr.io.Dsn;
import to.etc.rr.io.Ses;

/**
 * Traces and vias that are on the board and kept (a DSN's wiring of type fix or protect, locked in
 * KiCad): the pads they join are joined, and the router makes no connection between them.
 */
class KeptWiringTest {
  @TempDir Path tmp;

  private Design read(String wiring) throws Exception {
    Path dsn = tmp.resolve("kept.dsn");
    Files.writeString(dsn, DSN.replace("(wiring)", "(wiring " + wiring + ")"), StandardCharsets.UTF_8);
    return Dsn.readDsn(dsn.toString());
  }

  @Test
  void padsJoinedByAKeptTraceGetNoConnection() throws Exception {
    // A's first two pads joined by a fixed trace: the third gets the one connection A has left
    Design design = read("(wire (path F.Cu 200 3000 5000 15000 5000)(net A)(type fix))");
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(2, result.stats.connections); // (one of A's two, and B's)
    assertTrue(result.unrouted.isEmpty());
    Path ses = tmp.resolve("kept.ses");
    Ses.writeSes(design, result, ses.toString());
    Check.Measured m = Check.measure(design, ses.toString());
    assertTrue(m.ok(), m::toString);
  }

  @Test
  void aTraceThatIsNotFixedIsRoutedAfresh() throws Exception {
    Design design = read("(wire (path F.Cu 200 3000 5000 15000 5000)(net A)(type route))");
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(3, result.stats.connections); // (A's two, and B's)
    assertTrue(result.unrouted.isEmpty());
  }

  @Test
  void keptTracesJoinThroughAKeptVia() throws Exception {
    // B: a pad on the front, a fixed trace to a fixed via, a fixed trace on the back to a pad there
    Design design =
        read(
            "(wire (path F.Cu 200 3000 8000 10000 8000)(net B)(type protect))"
                + "(via \"Via[0-1]_600:300_um\" 10000 8000 (net B)(type protect))"
                + "(wire (path B.Cu 200 10000 8000 27000 8000)(net B)(type protect))");
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(2, result.stats.connections); // (A's two; B has none left)
    assertTrue(result.unrouted.isEmpty());
  }

  @Test
  void aKeptTraceOfAnotherLayerJoinsNothing() throws Exception {
    // the same two traces without the via between them: B's pads are not joined
    Design design =
        read(
            "(wire (path F.Cu 200 3000 8000 10000 8000)(net B)(type protect))"
                + "(wire (path B.Cu 200 10000 8000 27000 8000)(net B)(type protect))");
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(3, result.stats.connections);
  }

  @Test
  void aPairThatIsOnTheBoardIsReportedAsKept() throws Exception {
    Path dsn = tmp.resolve("pair.dsn");
    String pair =
        DSN.replace("(net A (pins P1-1 P2-1 P3-1))", "(net D_P (pins P1-1 P2-1)) (net D_N (pins R1-1 R2-1))")
            .replace("(place Q1 3000 8000 front 0))", "(place Q1 3000 8000 front 0) (place R1 3000 3000 front 0) (place R2 15000 3000 front 0))")
            .replace(
                "(wiring)",
                "(wiring (wire (path F.Cu 200 3000 5000 15000 5000)(net D_P)(type fix))"
                    + "(wire (path F.Cu 200 3000 3000 15000 3000)(net D_N)(type fix)))");
    Files.writeString(dsn, pair, StandardCharsets.UTF_8);
    Design design = Dsn.readDsn(dsn.toString());
    RoutingResult result = Router.routeBoard(design.board);
    assertEquals(1, result.stats.connections); // (B's; the pair has none left)
    assertTrue(result.unrouted.isEmpty());
    assertEquals(1, result.pairs.size());
    assertEquals(
        "D: on the board already, its traces kept as they are (not measured)",
        to.etc.rr.cli.Cli.pairNote(result.pairs.get(0), result.board));
  }

  /** 30 x 10 mm, two layers; A: three pads on F.Cu at y 5; B: a pad on F.Cu and one on B.Cu at y 8. */
  private static final String DSN =
      """
      (pcb kept
        (parser (host_cad weaveengine))
        (resolution um 10)
        (unit um)
        (structure
          (layer F.Cu (type signal))
          (layer B.Cu (type signal))
          (boundary (path pcb 0 30000 0 30000 10000 0 10000 0 0 30000 0))
          (via "Via[0-1]_600:300_um")
          (rule (width 200) (clearance 200))
        )
        (placement
          (component TOP (place P1 3000 5000 front 0) (place P2 15000 5000 front 0) (place P3 27000 5000 front 0)
            (place Q1 3000 8000 front 0))
          (component BOT (place Q2 27000 8000 front 0))
        )
        (library
          (image TOP (pin SMDF 1 0 0))
          (image BOT (pin SMDB 1 0 0))
          (padstack SMDF (shape (polygon F.Cu 0 -500 -500 500 -500 500 500 -500 500 -500 -500)) (attach off))
          (padstack SMDB (shape (polygon B.Cu 0 -500 -500 500 -500 500 500 -500 500 -500 -500)) (attach off))
          (padstack "Via[0-1]_600:300_um" (shape (circle F.Cu 600)) (shape (circle B.Cu 600)) (attach off))
        )
        (network
          (net A (pins P1-1 P2-1 P3-1))
          (net B (pins Q1-1 Q2-1))
        )
        (wiring)
      )
      """;
}
