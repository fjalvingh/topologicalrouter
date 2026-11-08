package to.etc.weaveengine.app;

import java.awt.Point;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import to.etc.weaveengine.Accel;
import to.etc.weaveengine.ProgressEstimate;
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.Settings;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Component;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.io.Py;

/**
 * Drives the window without a person: open, route, export, check (app.py {@code self_test}). Used
 * to test the application, including a packaged build:
 *
 * <pre>
 * weaveengine --self-test board.dsn [--ses out.ses] [--screenshot out.png] [--gpu]
 *             [--improve [--restart]] [--live-shot live.png [--live-after 3]]
 * </pre>
 *
 * <p>{@code --gpu}: with graphics-card drawing switched on for this run (the settings file is left
 * alone).
 *
 * <p>The Python's loop calls {@code processEvents} between its looks at the window; here the event
 * thread runs by itself, and this thread (not the event thread) looks at the window through {@code
 * invokeAndWait}. Without a display the window runs off screen (as the Python's test runs it on
 * Qt's offscreen platform), and its pictures are drawn all the same.
 */
public final class SelfTest {
  private SelfTest() {}

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** Lets the event thread handle what is waiting (the Python's twenty rounds of processEvents). */
  private static void settle() {
    for (int i = 0; i < 20; i++) {
      Ui.onEdt(() -> {});
      sleep(10);
    }
  }

  private static String get(List<String> argv, String flag) {
    int i = argv.indexOf(flag);
    return i >= 0 && i + 1 < argv.size() ? argv.get(i + 1) : null;
  }

  private static void save(BufferedImage image, String path) {
    try {
      ImageIO.write(image, "png", new File(path));
    } catch (IOException e) {
      throw new IllegalStateException("cannot write " + path + ": " + e.getMessage(), e);
    }
  }

  private static void check(boolean ok, String what) {
    if (!ok) {
      throw new AssertionError(what);
    }
  }

  /** Runs the self-test as {@code argv} asks (the program's arguments); returns the exit status. */
  public static int run(List<String> argv, PrintStream out) {
    return run(argv, out, null);
  }

  /** As {@link #run(List, PrintStream)}, with the settings file at {@code settingsPath}. */
  public static int run(List<String> argv, PrintStream out, String settingsPath) {
    int at = argv.indexOf("--self-test");
    if (at < 0 || at + 1 >= argv.size()) {
      out.println("self-test: no board given (--self-test board.dsn)");
      return 2;
    }
    return selfTest(
        argv,
        out,
        settingsPath,
        argv.get(at + 1),
        get(argv, "--ses"),
        get(argv, "--screenshot"),
        900.0,
        argv.contains("--gpu"));
  }

  static int selfTest(
      List<String> argv,
      PrintStream out,
      String settingsPath,
      String dsn,
      String ses,
      String screenshot,
      double timeout,
      boolean gpu) {
    MainWindow window = Ui.onEdt(() -> new MainWindow(settingsPath));
    try {
      return drive(argv, out, window, dsn, ses, screenshot, timeout, gpu);
    } finally {
      Ui.onEdt(window::close);
    }
  }

  private static int drive(
      List<String> argv,
      PrintStream out,
      MainWindow window,
      String dsn,
      String ses,
      String screenshot,
      double timeout,
      boolean gpu) {
    if (gpu) {
      String why = Ui.onEdt(() -> window.view.drawOnGpu(true));
      out.println(
          "self-test: graphics-card drawing " + (window.view.gpu ? "on" : "refused (" + why + ")"));
    }
    window.interactive = false;
    Ui.onEdt(window::show);
    if (!Ui.onEdt(() -> window.open(dsn))) {
      out.println("self-test: could not open " + dsn);
      return 2;
    }
    double deadline = ProgressEstimate.now() + 120;
    while (window.accelStatus == null && ProgressEstimate.now() < deadline) {
      sleep(20);
    }
    Accel.Status status = window.accelStatus;
    out.println(
        "self-test: kernels: "
            + (status != null && status.compiled()
                ? status.message()
                : (status != null ? status.warning() : "check timed out")));
    Ui.onEdt(window::route);
    int liveFrames = 0;
    String liveShot = get(argv, "--live-shot");
    String after = get(argv, "--live-after");
    double liveAfter = after != null ? Double.parseDouble(after) : 3.0;
    double started = ProgressEstimate.now();
    deadline = ProgressEstimate.now() + timeout;
    List<String> said = new ArrayList<>(); // what the timer showed, every few seconds
    while (Ui.onEdt(
            () -> window.result == null && window.job != null && !window.job.finished())
        && ProgressEstimate.now() < deadline) {
      Integer before = Ui.onEdt(() -> window.shownVariant);
      sleep(10);
      if (Ui.onEdt(() -> window.view.last != null && window.shownVariant != null)
          && before == null) {
        liveFrames++;
      }
      String time = Ui.onEdt(() -> window.panel.timeLabel.text());
      if (ProgressEstimate.now() - started > said.size() * 3.0 + 2.0 && !time.isEmpty()) {
        said.add(Ui.onEdt(() -> window.panel.phaseLabel.text()) + " | " + time);
      }
      if (liveShot != null
          && Ui.onEdt(() -> window.shownVariant != null)
          && ProgressEstimate.now() - started > liveAfter) {
        save(Ui.onEdt(window::picture), liveShot);
        out.println(
            "self-test: live screenshot "
                + liveShot
                + " at "
                + Py.formatFixed(Py.round(ProgressEstimate.now() - started, 1), 1)
                + " s");
        liveShot = null;
      }
    }
    settle();
    for (String line : said) {
      out.println("self-test: timer: " + line);
    }
    out.println("self-test: timer at the end: " + Ui.onEdt(() -> window.panel.timeLabel.text()));
    if (window.result == null) {
      out.println("self-test: routing did not finish: " + phase(window));
      out.println(tail(Ui.onEdt(() -> window.panel.logText()), 2000));
      return 3;
    }
    RoutingResult.Stats stats = window.result.stats;
    int teardrops = 0;
    for (List<List<double[]>> d : window.result.teardrops.values()) {
      teardrops += d.size();
    }
    int snapshots = window.snapshotsSeen;
    out.println(
        "self-test: routed "
            + stats.routed
            + "/"
            + stats.connections
            + ", vias "
            + stats.vias
            + ", teardrops "
            + teardrops
            + ", live picture shown: "
            + (liveFrames > 0 || snapshots > 0 ? "True" : "False")
            + " ("
            + snapshots
            + " snapshots)");
    boolean ok = stats.routed == stats.connections;
    if (argv.contains("--improve")) {
      // "Improve" goes on from the routing there is; "Restart" routes from nothing again.
      int[] before = {stats.connections - stats.routed, window.result.violations.size()};
      check(
          Ui.onEdt(() -> window.actRoute.text().equals("Improve") && window.actRestart.isEnabled()),
          "after a routing the button says Improve and Restart is enabled");
      if (!press(window, window::route, timeout)) {
        out.println("self-test: improving did not finish: " + phase(window));
        out.println(tail(Ui.onEdt(() -> window.panel.logText()), 2000));
        return 3;
      }
      stats = window.result.stats;
      int[] later = {stats.connections - stats.routed, window.result.violations.size()};
      boolean neverWorse = later[0] < before[0] || (later[0] == before[0] && later[1] <= before[1]);
      out.println(
          "self-test: improve: routed "
              + stats.routed
              + "/"
              + stats.connections
              + ", vias "
              + stats.vias
              + ", improved: "
              + pyBool(stats.improved)
              + ", never worse: "
              + pyBool(neverWorse));
      ok = stats.routed == stats.connections && neverWorse && stats.improved != null;
      if (argv.contains("--restart")) {
        if (!press(window, window::restart, timeout)) {
          out.println("self-test: restarting did not finish: " + phase(window));
          return 3;
        }
        stats = window.result.stats;
        out.println(
            "self-test: restart: routed "
                + stats.routed
                + "/"
                + stats.connections
                + ", vias "
                + stats.vias
                + ", from nothing: "
                + pyBool(stats.improved == null));
        ok = ok && stats.improved == null;
      }
    }
    if (ses != null) {
      ok = Ui.onEdt(() -> window.exportSes(ses)) && ok;
      String[] lines = Ui.onEdt(() -> window.panel.logText()).split("\n");
      out.println("self-test: " + lines[lines.length - 1].strip());
    }
    BoardView view = window.view;
    RoutingResult result = window.result;
    Board board = result.board;
    Ui.onEdt(
        () -> {
          // zoom about a point keeps that point still; many small steps do not run away
          Point probe = new Point(view.getWidth() / 3, view.getHeight() / 3);
          Point2D anchor = view.mapToScene(probe);
          double start = view.scale();
          for (int i = 0; i < 30; i++) {
            // thirty small trackpad steps
            view.zoomAt(probe, Math.exp(BoardView.ZOOM_PER_PIXEL * 4));
          }
          Point2D moved = view.mapToScene(probe);
          double drift =
              Math.hypot(moved.getX() - anchor.getX(), moved.getY() - anchor.getY()) * view.scale();
          out.println(
              "self-test: zoom x"
                  + Py.formatFixed(view.scale() / start, 2)
                  + " after 30 small steps, point under cursor drifted "
                  + Py.formatFixed(drift, 2)
                  + " px");
          for (int i = 0; i < 400; i++) {
            view.zoomAt(probe, 1.5);
          }
          double top = view.scale();
          for (int i = 0; i < 400; i++) {
            view.zoomAt(probe, 1 / 1.5);
          }
          out.println(
              "self-test: zoom limits "
                  + Py.formatFixed(view.scale() / start, 2)
                  + "x .. "
                  + Py.formatFixed(top / start, 0)
                  + "x of fit");
          view.fit();
          Point2D from = view.mapToScene(probe);
          view.panBy(40, -25);
          Point2D to = view.mapToScene(new Point(probe.x + 40, probe.y - 25));
          double error =
              Math.hypot(to.getX() - from.getX(), to.getY() - from.getY()) * view.scale();
          out.println("self-test: pan error " + Py.formatFixed(error, 2) + " px");
          view.panBy(-40, 25);
        });
    // selection: a pad, a trace away from pads, a part's outline
    double[] mid =
        Ui.onEdt(
            () -> {
              List<Picked> picked = new ArrayList<>();
              Pad pad = board.pads.stream().filter(p -> p.netId >= 0).findFirst().orElseThrow();
              picked.add(view.selectAt(new Point2D.Double(pad.centre()[0], -pad.centre()[1])));
              List<double[]> line = null;
              for (List<double[]> l : result.polylines.values()) {
                if (line == null || l.size() > line.size()) {
                  line = l;
                }
              }
              double[] m = line.get(line.size() / 2);
              picked.add(view.selectAt(new Point2D.Double(m[0], -m[1])));
              Component part = null;
              for (Component c : board.components) {
                if (c.bounds() != null) {
                  part = c;
                  break;
                }
              }
              if (part != null) {
                double[] box = part.bounds();
                double[] spot = null;
                search:
                for (double x : new double[] {box[0] + 0.05, box[2] - 0.05}) {
                  for (double y : new double[] {box[1] + 0.05, box[3] - 0.05}) {
                    Picked p = view.pick(x, y);
                    if (p != null && p.kind().equals("part")) {
                      spot = new double[] {x, y};
                      break search;
                    }
                  }
                }
                picked.add(
                    spot != null ? view.selectAt(new Point2D.Double(spot[0], -spot[1])) : null);
              }
              for (Picked info : picked) {
                out.println("self-test: selected " + Picked.repr(info));
              }
              return m;
            });
    settle();
    if (screenshot != null) {
      save(Ui.onEdt(window::picture), screenshot);
      out.println("self-test: screenshot " + screenshot);
      Ui.onEdt(() -> view.zoomAt(view.mapFromScene(new Point2D.Double(mid[0], -mid[1])), 6.0));
      settle();
      save(Ui.onEdt(window::picture), MainWindow.stem(screenshot) + "_zoom.png");
      SettingsDialog dialog = Ui.onEdt(window::settingsDialog);
      Ui.onEdt(dialog::show);
      out.println(
          "self-test: rules detected: "
              + Picked.repr(
                  Ui.onEdt(
                      () ->
                          dialog.detectedTexts().stream()
                              .filter(t -> t.startsWith("Detected") || t.startsWith("⚠"))
                              .toList())));
      int tabs = Ui.onEdt(dialog.tabs::getTabCount);
      for (int i = 0; i < tabs; i++) {
        int tab = i;
        Ui.onEdt(() -> dialog.tabs.setSelectedIndex(tab));
        settle();
        save(Ui.onEdt(dialog::grab), MainWindow.stem(screenshot) + "_settings" + (i + 1) + ".png");
      }
      Ui.onEdt(
          () -> {
            check(dialog.settings().equals(window.settings), "the editor gives back the settings");
            // every state the file can hold comes back out of the editor unchanged
            Settings one = new Settings();
            one.workers = 3;
            one.portfolio = 1;
            one.traceWidth = 0.127;
            one.edgeClearance = 0.5;
            one.teardrops = false;
            Settings two = new Settings();
            two.workers = 0;
            two.portfolio = 5;
            two.viaDiameter = 0.45;
            two.viaDrill = 0.2;
            two.ignoreKeepouts = true;
            for (Settings odd : List.of(one, two)) {
              dialog.load(odd);
              check(dialog.settings().equals(odd), dialog.settings() + " != " + odd);
            }
            dialog.close();
          });
      out.println("self-test: settings file " + window.settingsPath);
    }
    return ok ? 0 : 1;
  }

  /** Presses a button and waits for the run it starts to finish; false if it did not. */
  private static boolean press(MainWindow window, Runnable button, double timeout) {
    int done = Ui.onEdt(() -> window.finishedRuns);
    Ui.onEdt(button);
    double until = ProgressEstimate.now() + timeout;
    while (Ui.onEdt(
            () -> window.finishedRuns == done && window.job != null && !window.job.finished())
        && ProgressEstimate.now() < until) {
      sleep(10);
    }
    settle();
    return Ui.onEdt(() -> window.finishedRuns > done);
  }

  private static String phase(MainWindow window) {
    return Ui.onEdt(() -> window.panel.phaseLabel.text());
  }

  private static String pyBool(Boolean b) {
    return b == null ? "None" : b ? "True" : "False";
  }

  private static String tail(String text, int n) {
    return text.length() <= n ? text : text.substring(text.length() - n);
  }
}
