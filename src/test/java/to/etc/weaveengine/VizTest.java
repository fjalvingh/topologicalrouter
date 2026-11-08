package to.etc.weaveengine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.weaveengine.ProgressEstimate.Estimator;
import to.etc.weaveengine.ProgressEstimate.Range;
import to.etc.weaveengine.ProgressEstimate.Timings;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.viz.Svg;

/** Port of tests/test_viz.py: the picture of a result, and the estimate of the time left. */
class VizTest {
  static int count(String text, String what) {
    int n = 0;
    for (int i = text.indexOf(what); i >= 0; i = text.indexOf(what, i + 1)) {
      n++;
    }
    return n;
  }

  @Test
  void svgExport(@TempDir Path tmp) throws Exception {
    Board board = TestBoards.demoBoard();
    RoutingResult result = Router.routeBoard(board);
    Path out = tmp.resolve("board.svg");
    Svg.Picture pic = new Svg.Picture();
    pic.polylines = result.polylines;
    pic.wireNet = result.wireNet;
    pic.pmap = result.pmap();
    Svg.exportSvg(board, out, pic);
    String text = Files.readString(out);
    assertTrue(text.startsWith("<svg") && text.strip().endsWith("</svg>"));
    assertEquals(3, count(text, "<title>wire"));
    assertEquals(6, count(text, "<title>pad"));
    Svg.exportResult(result, out);
    text = Files.readString(out);
    assertEquals(3, count(text, "<title>wire"));
    // keepout, pads, teardrops (the outline is a path)
    assertTrue(count(text, "<polygon") >= 1 + 6 + 6);
  }

  static void say(
      Estimator est, double t, int v, String phase, double done, double total, Object... more) {
    Map<String, Object> e = new LinkedHashMap<>();
    e.put("type", "progress");
    e.put("pass", 1);
    e.put("variant", v);
    e.put("phase", phase);
    e.put("done", done);
    e.put("total", total);
    for (int i = 0; i < more.length; i += 2) {
      e.put((String) more[i], more[i + 1]);
    }
    est.event(e, t);
  }

  /**
   * Feeds an estimator one heat as the router reports it: every variant takes 4 s to reach rip-up,
   * then {@code rounds} rounds of 1 s (the last 8 without improvement), 2 s of geometry and one
   * repair of 3 s. Calls {@code yield} with the time after each event (the Python's generator).
   */
  static void run(
      Estimator est, int rounds, double at, String heat, boolean complete, DoubleConsumer yield) {
    int variants = heat != null ? 4 : 1;
    if (heat != null) {
      say(est, at, 0, heat, 0, 1);
    }
    for (int v = 0; v < variants; v++) {
      say(est, at, v, "candidates", 0, 1);
    }
    yield.accept(at);
    say(est, at + 2.0, 0, "commit", 1, 10);
    yield.accept(at + 2.0);
    for (int r = 1; r <= rounds; r++) {
      for (int v = 0; v < variants; v++) {
        say(
            est,
            at + 3.0 + r,
            v,
            "rip-up",
            Math.min(r, rounds - 8) * 10,
            rounds * 10,
            "round",
            r,
            "quiet",
            Math.min(8, rounds - r + 1),
            "most",
            100 - r + 1);
      }
      yield.accept(at + 3.0 + r);
    }
    double end = at + 4.0 + rounds;
    for (int v = 0; v < variants; v++) {
      say(est, end, v, "refinement", 0, 1);
      say(est, end + 2.0, v, "design-rule repair", 0, 4);
      say(est, end + 2.0, v, "rip-up", 0, 5, "round", rounds + 1, "quiet", 3, "most", 5);
    }
    yield.accept(end + 2.0);
    for (int v = 0; v < variants; v++) {
      say(est, end + 5.0, v, "finished", 0, 1, "complete", complete);
    }
    yield.accept(end + 5.0);
  }

  static List<Double> times(Estimator est, int rounds, double at, String heat, boolean complete) {
    List<Double> out = new ArrayList<>();
    run(est, rounds, at, heat, complete, out::add);
    return out;
  }

  @Test
  void timeLeftIsARangeThatHoldsAndNarrows() {
    assertEquals("1:15", ProgressEstimate.clock(75));
    assertEquals("1:02:05", ProgressEstimate.clock(3725));
    Estimator est = new Estimator(0.0, null);
    double total = 4.0 + 20 + 5.0;
    List<Double> shares = new ArrayList<>();
    List<Double> widths = new ArrayList<>();
    run(
        est,
        20,
        0.0,
        "racing variants 1-4 of 8",
        true,
        t -> {
          Range left = est.left(t);
          if (left == null) {
            // nothing to go on before commit is under way: it says nothing
            assertTrue(t <= 2.0);
            return;
          }
          // the run ends inside the range, all the way through
          assertTrue(
              left.lo() <= total - t + 1e-9 && total - t + 1e-9 <= left.hi() + 1e-9,
              t + " " + left);
          shares.add(est.progress(t));
          widths.add(left.hi() - left.lo());
        });
    List<Double> sorted = new ArrayList<>(shares);
    sorted.sort(null);
    assertEquals(sorted, shares); // the bar never moves backwards, and ends at the end
    assertTrue(shares.get(shares.size() - 1) > 0.95);
    // the range narrows
    assertTrue(widths.get(widths.size() - 1) < 1.0);
    assertTrue(1.0 < widths.get(3) && widths.get(3) < widths.get(1));
    assertEquals(0.0, est.more(total)); // a variant connected everything: no other heat
    assertEquals("about 0:55 left", ProgressEstimate.phrase(new Range(50.0, 60.0)));
    assertEquals("about 0:30 left (0:10 to 1:30)", ProgressEstimate.phrase(new Range(10.0, 90.0)));
    assertTrue(
        ProgressEstimate.phrase(new Range(10.0, 12.0), 30.0)
            .contains("more if no variant connects everything"));
  }

  @Test
  void anotherHeatIsSaidBesideTheRange() {
    Estimator est = new Estimator(0.0, null);
    List<double[]> said = new ArrayList<>();
    run(
        est,
        12,
        0.0,
        "racing variants 1-4 of 8",
        false,
        t -> said.add(new double[] {t, est.more(t)}));
    double end = said.get(said.size() - 1)[0];
    // while it may follow: about what this heat takes
    for (double[] s : said.subList(4, said.size() - 1)) {
      assertTrue(0.5 * end < s[1] && s[1] < 2.0 * end, s[0] + " " + s[1]);
    }
    assertEquals(0.0, said.get(0)[1]);
    int[] n = {0};
    run(
        est,
        12,
        end,
        "racing variants 5-8 of 8",
        false,
        t -> {
          assertEquals(0.0, est.more(t)); // the last heat: nothing can follow
          if (n[0] == 5) {
            Range left = est.left(t);
            assertTrue(left.lo() <= 2 * end - t && 2 * end - t <= left.hi());
            assertTrue(est.status().startsWith("variants 5 to 8"));
          }
          n[0]++;
        });
  }

  @Test
  void aRunOnRecordIsEstimatedByTheTimeItTook(@TempDir Path tmp) throws Exception {
    Path board = tmp.resolve("board.dsn");
    Files.writeString(board, "(pcb)", StandardCharsets.UTF_8);
    Timings timings = new Timings(tmp.resolve("timings.json").toString());
    String key = Timings.key(board.toString(), Map.of("seed", 0));
    assertNull(timings.last(key));
    assertFalse(key.equals(Timings.key(board.toString(), Map.of("seed", 1))));
    timings.record(key, 100.0);
    Estimator est = new Estimator(0.0, timings.last(key));
    Range left = est.left(40.0);
    assertTrue(est.asBefore(40.0));
    assertTrue(45.0 < left.lo() && left.lo() < 60.0 && 60.0 < left.hi() && left.hi() < 80.0);
    assertFalse(est.asBefore(120.0)); // outlasted: back to what the run itself says
  }

  @Test
  void progressBarOutput() {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ProgressEstimate.ProgressBar bar =
        new ProgressEstimate.ProgressBar(new PrintStream(bytes, true, StandardCharsets.UTF_8));
    Object[][] phases = {{"candidates", 0, 1}, {"commit", 5, 10}, {"geometry", 0, 1}};
    for (Object[] p : phases) {
      bar.event(
          Map.of(
              "type",
              "progress",
              "pass",
              1,
              "variant",
              0,
              "phase",
              p[0],
              "done",
              p[1],
              "total",
              p[2]));
    }
    // not the plain variant: not drawn
    bar.event(
        Map.of(
            "type", "progress", "pass", 1, "variant", 3, "phase", "rip-up", "done", 0, "total", 1));
    String text = bytes.toString(StandardCharsets.UTF_8);
    assertTrue(text.contains("commit") && text.contains("geometry") && text.contains("gone"));
    assertFalse(text.contains("rip-up"));
  }
}
