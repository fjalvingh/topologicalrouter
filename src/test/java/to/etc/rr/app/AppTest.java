package to.etc.rr.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.rr.Settings;
import to.etc.rr.TestBoards;
import to.etc.rr.board.Board;
import to.etc.rr.board.Component;
import to.etc.rr.board.Pad;
import to.etc.rr.board.Rules;
import to.etc.rr.io.Check;
import to.etc.rr.io.Dsn;
import to.etc.rr.plan.Events;

/**
 * The desktop application, driven without a person.
 *
 * <p>The window runs off screen when there is no display ({@code java.awt.headless}, as the test
 * task runs), so the self-test, the view and the settings editor are tested without one; {@link
 * #selfTestInAWindow} does the same in a real window and runs only where there is a display
 * ({@code ./gradlew testApp}).
 */
class AppTest {
  @BeforeAll
  static void look() {
    Theme.install();
  }

  record Run(int status, String out) {}

  static Run selfTest(Path tmp, String... args) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    int status =
        SelfTest.run(List.of(args), out, tmp.resolve("settings.json").toString());
    return new Run(status, bytes.toString(StandardCharsets.UTF_8));
  }

  /** Opens a board, routes it, shows it and exports it, checking each step. */
  static void opensRoutesShowsAndExports(Path tmp) throws Exception {
    String dsn = tmp.resolve("board.dsn").toString();
    String ses = tmp.resolve("board.ses").toString();
    String png = tmp.resolve("shot.png").toString();
    Dsn.writeDsn(TestBoards.demoBoard(), dsn);
    Run done = selfTest(tmp, "--self-test", dsn, "--ses", ses, "--screenshot", png);
    String out = done.out;
    assertEquals(0, done.status, out);
    assertTrue(out.contains("kernels:"), out); // the kernel status is shown before routing
    assertTrue(out.contains("routed 3/3") && out.contains("live picture shown: True"), out);
    assertTrue(out.contains("-> OK"), out); // the exported session measures clean
    // view controls: zoom stays on the point under the cursor, in small steps, within limits; pan
    // is exact
    assertTrue(
        out.contains("point under cursor drifted 0.00 px") && out.contains("pan error 0.00 px"),
        out);
    assertTrue(out.contains("zoom limits 0.25x .. 400x of fit"), out);
    // selection: a pad and a trace report what they are
    assertTrue(
        out.contains("'kind': 'pad'")
            && out.contains("'kind': 'trace'")
            && out.contains("'length':")
            && out.contains("'net total':"),
        out);
    assertTrue(Check.readSession(ses).wires().size() >= 3);
    assertTrue(Files.size(Path.of(png)) > 10_000); // a real window was drawn
    for (int tab = 1; tab <= 4; tab++) { // the tabs of the settings editor
      assertTrue(Files.size(tmp.resolve("shot_settings" + tab + ".png")) > 5_000);
    }
    assertTrue(Files.exists(tmp.resolve("shot_zoom.png")));
  }

  @Test
  void appOpensRoutesShowsAndExports(@TempDir Path tmp) throws Exception {
    opensRoutesShowsAndExports(tmp);
  }

  @Test
  @Tag("app")
  void selfTestInAWindow(@TempDir Path tmp) throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "needs a display");
    opensRoutesShowsAndExports(tmp);
  }

  @Test
  void appReportsABadFileWithoutCrashing(@TempDir Path tmp) throws Exception {
    Path bad = tmp.resolve("bad.dsn");
    Files.writeString(bad, "this is not a board", StandardCharsets.UTF_8);
    Run done = selfTest(tmp, "--self-test", bad.toString());
    assertEquals(2, done.status, done.out);
    assertTrue(done.out.contains("could not open"), done.out);
  }

  static String kind(BoardView view, double x, double y) {
    Picked p = view.pick(x, y);
    return p == null ? null : p.kind();
  }

  /** Only what is switched on can be picked. */
  @Test
  void hiddenThingsCannotBeSelected() {
    Ui.onEdt(
        () -> {
          Board board = Board.rectangle(40.0, 30.0, new Rules(), List.of("F.Cu", "B.Cu"));
          board.pads.add(Pad.circle(0, 5, 5, 1.0, 1));
          board.pads.add(Pad.rect(1, 30, 5, 2, 2, 2, 0.0, "", Set.of(0)));
          board.pads.add(Pad.rect(2, 30, 25, 2, 2, 2, 0.0, "", Set.of(1)));
          Component u1 = new Component("U1");
          u1.outlines.add(
              List.of(
                  new double[] {10, 10},
                  new double[] {20, 10},
                  new double[] {20, 20},
                  new double[] {10, 20},
                  new double[] {10, 10}));
          board.components.add(u1);
          BoardView view = new BoardView();
          view.setSize(800, 600);
          view.setBoard(board);
          List<Events.Wire> wires =
              List.of(
                  new Events.Wire(0, 1, List.of(new double[] {5, 15}, new double[] {35, 15})),
                  new Events.Wire(1, 2, List.of(new double[] {5, 22}, new double[] {35, 22})));
          view.showRouting(wires, List.of());
          List<Picked> seen = new ArrayList<>();
          view.onSelected(seen::add);

          assertEquals("part", kind(view, 15, 12));
          assertEquals("trace", kind(view, 25, 15));
          assertEquals("pad", kind(view, 30, 5));
          assertEquals("pad", kind(view, 30, 25));
          // outlines off: the part is gone, and so is a selection of it; what lies under it is
          // still found
          view.selectAt(view.mapToScene(view.mapFromScene(new Point2D.Double(15.0, -12.0))));
          assertEquals("part", seen.get(seen.size() - 1).kind());
          view.setOutlinesVisible(false);
          assertNull(seen.get(seen.size() - 1));
          assertTrue(view.selectionItems.isEmpty());
          assertNull(kind(view, 15, 12));
          assertEquals("trace", kind(view, 15, 15));
          view.setOutlinesVisible(true);
          assertEquals("part", kind(view, 15, 12));
          // front layer off: its trace and its surface pad are neither drawn nor picked; the rest
          // stays
          view.selectAt(view.mapToScene(view.mapFromScene(new Point2D.Double(25.0, -15.0))));
          assertEquals("trace", seen.get(seen.size() - 1).kind());
          view.setLayerVisible(0, false);
          assertNull(seen.get(seen.size() - 1));
          assertNull(kind(view, 25, 15));
          assertEquals("part", kind(view, 15, 15));
          assertNull(kind(view, 30, 5));
          assertEquals("trace", kind(view, 25, 22));
          // through-hole, and a pad of the layer still shown
          assertEquals("pad", kind(view, 5, 5));
          assertEquals("pad", kind(view, 30, 25));
          Map<Integer, Boolean> shown = new LinkedHashMap<>();
          for (BoardView.PadItem p : view.padItems) {
            shown.put(p.pad().padId, p.item().isVisible());
          }
          assertEquals(Map.of(0, true, 1, false, 2, true), shown);
          view.setLayerVisible(1, false); // nothing shown: no pad at all
          assertNull(kind(view, 5, 5));
          assertNull(kind(view, 30, 25));
          view.setLayerVisible(0, true);
          assertEquals("pad", kind(view, 30, 5));
          assertEquals("trace", kind(view, 25, 15));
        });
  }

  // ---- what can be checked without a display ----

  /** The pads of a layer are drawn in the layer's colour made half as light again, to the bit. */
  @Test
  void padColoursAreTheLighterLayerColours() {
    String[] lighter = {"#ff9d95", "#95beff", "#5bff9f", "#ffd960", "#f5ebff", "#61ffff"};
    for (int i = 0; i < lighter.length; i++) {
      Color c = BoardView.lighter(Color.decode(BoardView.LAYER_COLORS[i]), 150);
      assertEquals(lighter[i], String.format("#%06x", c.getRGB() & 0xffffff), BoardView.LAYER_COLORS[i]);
    }
  }

  /** The picture, drawn into an image: the view's colours where they should be. */
  @Test
  void theBoardIsDrawnInItsColours() {
    BufferedImage image =
        Ui.onEdt(
            () -> {
              Board board = Board.rectangle(40.0, 30.0, new Rules(), List.of("F.Cu", "B.Cu"));
              board.pads.add(Pad.circle(0, 5, 5, 1.5, 1)); // through-hole: gold, with a hole
              board.pads.add(Pad.rect(1, 30, 5, 3, 3, 2, 0.0, "", Set.of(1))); // on B.Cu
              BoardView view = new BoardView();
              view.setSize(800, 600);
              view.setBoard(board);
              view.showRouting(
                  List.of(
                      new Events.Wire(0, 1, List.of(new double[] {5, 20}, new double[] {35, 20}))),
                  List.of());
              BufferedImage out = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
              Graphics2D g = out.createGraphics();
              view.paint(g);
              g.dispose();
              // where the board points fall
              Point2D.Double board10 = new Point2D.Double();
              view.transform().transform(new Point2D.Double(20, -10), board10);
              assertEquals(0x1b2a1f, rgb(out, board10));
              Point2D.Double hole = new Point2D.Double();
              view.transform().transform(new Point2D.Double(5, -5), hole);
              assertEquals(0x121212, rgb(out, hole)); // the hole, in the background's colour
              Point2D.Double rim = new Point2D.Double();
              view.transform().transform(new Point2D.Double(6.2, -5), rim);
              assertEquals(0xd9b23c, rgb(out, rim));
              Point2D.Double smd = new Point2D.Double();
              view.transform().transform(new Point2D.Double(30, -5), smd);
              assertEquals(0x95beff, rgb(out, smd)); // B.Cu's blue, lighter(150)
              Point2D.Double trace = new Point2D.Double();
              view.transform().transform(new Point2D.Double(20, -20), trace);
              int t = rgb(out, trace); // F.Cu's red at alpha 225 over the board
              assertTrue((t >> 16 & 0xff) > 0xc0 && (t >> 8 & 0xff) < 0x60, Integer.toHexString(t));
              assertEquals(0x121212, rgb(out, new Point2D.Double(2, 2))); // the background
              return out;
            });
    assertEquals(800, image.getWidth());
  }

  static int rgb(BufferedImage image, Point2D p) {
    return image.getRGB((int) p.getX(), (int) p.getY()) & 0xffffff;
  }

  /** The settings editor gives back what it is given, and says what the board gives. */
  @Test
  void theSettingsEditorRoundTrips(@TempDir Path tmp) throws Exception {
    Ui.onEdt(
        () -> {
          SettingsDialog none = new SettingsDialog(new Settings(), "settings.json", null, null, "");
          assertEquals(new Settings(), none.settings());
          assertEquals(5, none.detectedTexts().size());
          assertTrue(
              none.detectedTexts().stream()
                  .allMatch(t -> t.equals("Open a board to see the value it gives")));
          List<String> titles = new ArrayList<>();
          for (int i = 0; i < none.tabs.getTabCount(); i++) {
            titles.add(none.tabs.getTitleAt(i));
          }
          assertEquals(List.of("Speed", "Routing", "Rules", "View", "Teardrops"), titles);
          Settings one = new Settings();
          one.workers = 3;
          one.portfolio = 1;
          one.traceWidth = 0.127;
          one.edgeClearance = 0.5;
          one.teardrops = false;
          Settings two = new Settings();
          two.portfolio = 5;
          two.viaDiameter = 0.45;
          two.viaDrill = 0.2;
          two.ignoreKeepouts = true;
          two.heuristicWeight = 1.25;
          for (Settings odd : List.of(one, two)) {
            none.load(odd);
            assertEquals(odd, none.settings());
          }
          none.restoreDefaults();
          assertEquals(new Settings(), none.settings());
        });
    String dsn = tmp.resolve("board.dsn").toString();
    Dsn.writeDsn(TestBoards.demoBoard(), dsn);
    var design = Dsn.readDsn(dsn);
    Ui.onEdt(
        () -> {
          SettingsDialog open =
              new SettingsDialog(
                  new Settings(),
                  "settings.json",
                  null,
                  Settings.detectedRules(design, dsn),
                  "board.dsn");
          // a DSN carries no edge clearance: the Rules tab warns
          assertEquals("Rules ⚠", open.tabs.getTitleAt(2));
          assertTrue(open.detectedTexts().get(4).startsWith("⚠ Not detected in board.dsn: "));
          assertTrue(open.detectedTexts().get(0).startsWith("Detected in board.dsn: 1 mm"));
          open.show(); // off screen
          BufferedImage page = open.grab();
          assertTrue(page.getWidth() >= 520 && page.getHeight() >= 640);
        });
  }

  /** A question the window asked, and the answer given for a person. */
  record Asked(String title, int seconds, int unanswered) {}

  static void waitFor(java.util.function.BooleanSupplier done) throws InterruptedException {
    long until = System.currentTimeMillis() + 120_000;
    while (!Ui.onEdt(done::getAsBoolean) && System.currentTimeMillis() < until) {
      Thread.sleep(20);
    }
  }

  /**
   * {@code --ses}: the window asks whether to route (and would route unanswered after the
   * countdown), routes, asks whether to bring the routing back, writes the file and closes.
   */
  @Test
  void withASessionFileTheWindowRoutesBringsBackAndCloses(@TempDir Path tmp) throws Exception {
    String dsn = tmp.resolve("board.dsn").toString();
    String ses = tmp.resolve("board.ses").toString();
    Dsn.writeDsn(TestBoards.demoBoard(), dsn);
    List<Asked> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
    boolean[] closed = {false};
    MainWindow window =
        Ui.onEdt(
            () -> {
              MainWindow w = new MainWindow(tmp.resolve("settings.json").toString());
              w.interactive = false;
              w.asker =
                  (title, text, options, seconds, unanswered) -> {
                    asked.add(new Asked(title, seconds, unanswered));
                    return 0; // "Route now", then "Bring back and close"
                  };
              w.onClosed(() -> closed[0] = true);
              w.useSes(ses);
              w.show();
              assertTrue(w.open(dsn));
              return w;
            });
    try {
      assertEquals("Export SES", Ui.onEdt(() -> window.actSes.text()));
      Ui.onEdt(window::offerToRoute);
      waitFor(() -> closed[0]);
      assertTrue(closed[0], "the window closed after bringing the routing back");
      assertEquals(new Asked("Route the board", MainWindow.COUNTDOWN, 0), asked.get(0));
      assertEquals(new Asked("Bring the routing back", 0, -1), asked.get(1));
      assertEquals(2, asked.size());
      assertTrue(Check.readSession(ses).wires().size() >= 3);
    } finally {
      Ui.onEdt(window::close);
    }
  }

  /**
   * {@code --ses}: "Not now" leaves the board unrouted; "Keep the window open" keeps it open; closing
   * then asks, and "Cancel" keeps it open, "Close without" closes without writing the file.
   */
  @Test
  void withASessionFileTheWindowAsksBeforeClosingWithoutBringingBack(@TempDir Path tmp)
      throws Exception {
    String dsn = tmp.resolve("board.dsn").toString();
    String ses = tmp.resolve("board.ses").toString();
    Dsn.writeDsn(TestBoards.demoBoard(), dsn);
    List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
    int[] answer = {1};
    boolean[] closed = {false};
    MainWindow window =
        Ui.onEdt(
            () -> {
              MainWindow w = new MainWindow(tmp.resolve("settings.json").toString());
              w.interactive = false;
              w.asker =
                  (title, text, options, seconds, unanswered) -> {
                    asked.add(title);
                    return answer[0];
                  };
              w.onClosed(() -> closed[0] = true);
              w.useSes(ses);
              w.show();
              assertTrue(w.open(dsn));
              return w;
            });
    try {
      Ui.onEdt(window::offerToRoute); // "Not now"
      assertTrue(Ui.onEdt(() -> window.job == null));
      Ui.onEdt(window::closeAsked); // nothing routed: nothing to bring back, no question
      assertTrue(closed[0], "with nothing routed the window closes without asking");
      assertEquals(List.of("Route the board"), asked);
    } finally {
      Ui.onEdt(window::close);
    }
    closed[0] = false;
    asked.clear();
    MainWindow again =
        Ui.onEdt(
            () -> {
              MainWindow w = new MainWindow(tmp.resolve("settings.json").toString());
              w.interactive = false;
              w.asker =
                  (title, text, options, seconds, unanswered) -> {
                    asked.add(title);
                    return answer[0];
                  };
              w.onClosed(() -> closed[0] = true);
              w.useSes(ses);
              w.show();
              assertTrue(w.open(dsn));
              return w;
            });
    try {
      Ui.onEdt(again::route);
      waitFor(() -> asked.contains("Bring the routing back")); // "Keep the window open"
      assertFalse(closed[0]);
      answer[0] = 2; // "Cancel"
      Ui.onEdt(again::closeAsked);
      assertFalse(closed[0]);
      answer[0] = 1; // "Close without"
      Ui.onEdt(again::closeAsked);
      assertTrue(closed[0]);
      assertEquals(List.of("Bring the routing back", "Close the window", "Close the window"), asked);
      assertFalse(Files.exists(Path.of(ses)));
    } finally {
      Ui.onEdt(again::close);
    }
  }

  /** The tool bar's texts and shortcuts (a button shows its text without the ellipsis). */
  @Test
  void toolBarAndShortcuts(@TempDir Path tmp) {
    Ui.onEdt(
        () -> {
          MainWindow window = new MainWindow(tmp.resolve("settings.json").toString());
          try {
            assertEquals("Open DSN", window.actOpen.text());
            assertEquals("Route", window.actRoute.text());
            assertFalse(window.actRoute.isEnabled());
            assertEquals(
                "Open a Specctra DSN exported from your CAD tool  (Ctrl+O)",
                window.actOpen.getValue(javax.swing.Action.SHORT_DESCRIPTION));
            assertEquals(
                javax.swing.KeyStroke.getKeyStroke(
                    java.awt.event.KeyEvent.VK_R,
                    MainWindow.menuMask() | java.awt.event.InputEvent.SHIFT_DOWN_MASK),
                window.actRestart.getValue(javax.swing.Action.ACCELERATOR_KEY));
            Object stop = window.actStop.getValue(javax.swing.Action.ACCELERATOR_KEY);
            assertEquals(
                java.awt.event.KeyEvent.VK_PERIOD, ((javax.swing.KeyStroke) stop).getKeyCode());
          } finally {
            window.close();
          }
        });
  }
}
