package to.etc.weaveengine.app;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.ItemEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.filechooser.FileNameExtensionFilter;
import to.etc.weaveengine.Accel;
import to.etc.weaveengine.ProgressEstimate;
import to.etc.weaveengine.ProgressEstimate.Estimator;
import to.etc.weaveengine.ProgressEstimate.Timings;
import to.etc.weaveengine.RoutingResult;
import to.etc.weaveengine.Session;
import to.etc.weaveengine.Settings;
import to.etc.weaveengine.Version;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.cli.Cli;
import to.etc.weaveengine.io.Check;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.io.Ses;
import to.etc.weaveengine.plan.Context;
import to.etc.weaveengine.plan.Events;
import to.etc.weaveengine.util.Num;
import to.etc.weaveengine.viz.Svg;

/**
 * The main window (app.py {@code MainWindow}): the board in the middle, the "Routing" dock on the
 * right, the actions in a tool bar above. The window never routes itself: a {@link Session.Job}
 * does that on its own thread, and a timer on the event thread draws what it reports (Qt's
 * {@code QTimer}: a {@link javax.swing.Timer}).
 *
 * <p>The window's content ({@link #root}) is made at once; the frame only when it is shown, so the
 * window can also run without a display, off screen (as the Python's self-test runs on Qt's
 * offscreen platform).
 */
public final class MainWindow {
  /** False in the self-test: no dialogs that wait for a click. */
  public boolean interactive = true;

  public final String settingsPath;
  public Settings settings;
  public String dsnPath;

  /** As read from the file (shown before routing). */
  public Design design;

  /** As routed (rules applied), for export. */
  public Design routedDesign;

  public RoutingResult result;
  public double[] want;
  public Session.Job job;
  double started;
  Estimator tracker;
  Timings timings;
  String runKey;
  Map<Integer, Map<String, Object>> variants = new LinkedHashMap<>();
  Map<Integer, Set<WireKey>> previous = new LinkedHashMap<>();
  Integer shownVariant;
  int snapshotsSeen;
  int finishedRuns;
  volatile Accel.Status accelStatus;
  private boolean accelShown;

  public final BoardView view = new BoardView();
  final RoutingPanel panel = new RoutingPanel();

  /** The window's content: the tool bar, the board and the dock. */
  public final JPanel root = new JPanel(new BorderLayout());

  final JToolBar bar = new JToolBar("Main");
  Act actOpen;
  Act actRoute;
  Act actRestart;
  Act actStop;
  Act actSes;
  Act actSvg;
  Act actSettings;
  Act actFit;
  Act actAbout;
  final Timer timer;
  private JFrame frame;
  private final List<Runnable> closed = new ArrayList<>();

  /** A wire as the picture compares it: (layer, net, first point, last point, point count). */
  record WireKey(int layer, int net, double x0, double y0, double x1, double y1, int n) {
    static WireKey of(Events.Wire w) {
      List<double[]> p = w.points();
      double[] a = p.get(0);
      double[] b = p.get(p.size() - 1);
      return new WireKey(w.layer(), w.net(), a[0], a[1], b[0], b[1], p.size());
    }
  }

  public MainWindow() {
    this(null);
  }

  public MainWindow(String settingsPath) {
    this.settingsPath = settingsPath != null ? settingsPath : Settings.defaultPath();
    this.settings = Settings.load(this.settingsPath);
    buildActions();
    buildPanel();
    JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, view, panel);
    split.setResizeWeight(1.0);
    split.setContinuousLayout(true);
    split.setBorder(null);
    split.setDividerSize(5);
    view.setMinimumSize(new Dimension(100, 100));
    view.setPreferredSize(new Dimension(100, 100));
    root.add(bar, BorderLayout.NORTH);
    root.add(split, BorderLayout.CENTER);
    root.setPreferredSize(new Dimension(1400, 900));
    applyGpu();
    timer = new Timer(40, e -> pump());
    timer.start();
    // The kernel check can take a moment the first time: do it off the event thread and show the
    // outcome.
    panel.banner("Checking the compiled kernels…", new Color(0x444444), Color.WHITE, 6, false);
    Thread check = new Thread(this::checkAccel, "weave-kernel-check");
    check.setDaemon(true);
    check.start();
  }

  // -- construction -------------------------------------------------------------------

  /** A tool bar action (Qt's {@code QAction}): its text, what it does, a shortcut and a tip. */
  static final class Act extends AbstractAction {
    private final Runnable slot;

    Act(String text, Runnable slot) {
      super(stripped(text));
      this.slot = slot;
    }

    /**
     * The text a tool bar button shows: Qt's {@code iconText()}, the action's text without the
     * ellipsis that says a dialog follows.
     */
    static String stripped(String text) {
      return text.replace("…", "").replace("...", "");
    }

    @Override
    public void actionPerformed(ActionEvent e) {
      slot.run();
    }

    String text() {
      return (String) getValue(NAME);
    }

    void setText(String text) {
      putValue(NAME, stripped(text));
    }

    void setToolTip(String tip) {
      putValue(SHORT_DESCRIPTION, tip);
    }
  }

  private Act action(String text, Runnable slot, String shortcut, boolean enabled, String tip) {
    Act act = new Act(text, slot);
    act.setToolTip(tip + (shortcut != null ? "  (" + shortcut + ")" : ""));
    if (shortcut != null) {
      KeyStroke key = keyStroke(shortcut);
      act.putValue(Action.ACCELERATOR_KEY, key);
      root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, text);
      root.getActionMap().put(text, act);
    }
    act.setEnabled(enabled);
    bar.add(new ToolButton(act));
    return act;
  }

  /**
   * A tool bar button as Qt draws an action's in Breeze: flat, its text only (grey while the
   * action is disabled), a frame under the mouse. (Nimbus draws a disabled tool bar button's text
   * as bright as an enabled one's in these colours.)
   */
  static final class ToolButton extends JButton {
    ToolButton(Action action) {
      super(action);
      setFocusable(false);
      setRolloverEnabled(true);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setOpaque(false);
      setBorder(new javax.swing.border.EmptyBorder(5, 8, 5, 8));
    }

    @Override
    public Dimension getPreferredSize() {
      java.awt.FontMetrics fm = getFontMetrics(getFont());
      java.awt.Insets in = getInsets();
      return new Dimension(
          fm.stringWidth(getText()) + in.left + in.right, fm.getHeight() + in.top + in.bottom);
    }

    @Override
    public Dimension getMaximumSize() {
      return getPreferredSize();
    }

    @Override
    protected void paintComponent(java.awt.Graphics g0) {
      java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
      try {
        g.setRenderingHint(
            java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(
            java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
            java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        javax.swing.ButtonModel m = getModel();
        if (isEnabled() && m.isPressed()) {
          g.setColor(Theme.HIGHLIGHT.darker());
          g.fillRoundRect(0, 1, getWidth() - 1, getHeight() - 2, 6, 6);
        } else if (isEnabled() && m.isRollover()) {
          g.setColor(Theme.HIGHLIGHT);
          g.drawRoundRect(0, 1, getWidth() - 1, getHeight() - 3, 6, 6);
        }
        g.setFont(getFont());
        g.setColor(isEnabled() ? Theme.TEXT : Theme.DISABLED);
        java.awt.FontMetrics fm = g.getFontMetrics();
        String text = getText();
        g.drawString(
            text,
            (getWidth() - fm.stringWidth(text)) / 2,
            (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
      } finally {
        g.dispose();
      }
    }
  }

  /**
   * Qt's key sequence ("Ctrl+Shift+R") as a Swing key stroke; Ctrl is Command on a Mac, as in Qt.
   */
  static KeyStroke keyStroke(String shortcut) {
    int mods = 0;
    int key = 0;
    for (String part : shortcut.split("\\+(?=.)")) {
      switch (part) {
        case "Ctrl" -> mods |= menuMask();
        case "Shift" -> mods |= InputEvent.SHIFT_DOWN_MASK;
        case "Alt" -> mods |= InputEvent.ALT_DOWN_MASK;
        case "." -> key = KeyEvent.VK_PERIOD;
        case "," -> key = KeyEvent.VK_COMMA;
        default -> key = KeyEvent.getExtendedKeyCodeForChar(part.charAt(0));
      }
    }
    return KeyStroke.getKeyStroke(key, mods);
  }

  /**
   * The key of shortcuts: Ctrl, Command on a Mac (Ctrl without a display, where Swing cannot ask).
   */
  static int menuMask() {
    try {
      return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
    } catch (java.awt.HeadlessException e) {
      return InputEvent.CTRL_DOWN_MASK;
    }
  }

  private void buildActions() {
    bar.setFloatable(false);
    actOpen =
        action(
            "Open DSN…",
            this::openDialog,
            "Ctrl+O",
            true,
            "Open a Specctra DSN exported from your CAD tool");
    actRoute = action("Route", this::route, "Ctrl+R", false, "Route the board");
    actRestart =
        action(
            "Restart",
            this::restart,
            "Ctrl+Shift+R",
            false,
            "Take every trace out and route the board from nothing");
    actStop = action("Stop", this::stop, "Ctrl+.", false, "Stop routing");
    bar.addSeparator();
    actSes =
        action(
            "Export SES…",
            this::exportSesDialog,
            "Ctrl+E",
            false,
            "Write the routed traces as a Specctra session to import into your CAD tool");
    actSvg =
        action("Export SVG…", this::exportSvgDialog, null, false, "Save a picture of the result");
    bar.addSeparator();
    actSettings = action("Settings…", this::editSettings, "Ctrl+,", true, "Edit settings.json");
    actFit =
        action(
            "Zoom to Fit",
            view::fit,
            "Ctrl+0",
            true,
            "Zoom out so the whole board is visible (scroll to zoom, drag to pan)");
    bar.addSeparator();
    actAbout =
        action("About", this::about, null, true, "Version, license, and how WeaveEngine was made");
  }

  private void buildPanel() {
    panel.outlineBox.setSelected(settings.showOutlines);
    panel.outlineBox.addItemListener(e -> toggleOutlines(e.getStateChange() == ItemEvent.SELECTED));
    panel.nameBox.setSelected(settings.showNames);
    panel.nameBox.addItemListener(e -> toggleNames(e.getStateChange() == ItemEvent.SELECTED));
    view.showOutlines = settings.showOutlines;
    view.showNames = settings.showNames;
    view.onSelected(panel::showSelection);
  }

  public void say(String text) {
    panel.say(text);
  }

  /**
   * Turns graphics-card drawing on or off as the settings say, safely. A bad driver can take the
   * whole program down the moment it draws, where nothing can be caught. So a marker file beside
   * the settings says "being tried" until a few seconds of drawing have gone by; found at start,
   * the last try did not survive, and the setting is switched off with a note.
   */
  private void applyGpu() {
    Path marker = Path.of(settingsPath + ".gpu-being-tried");
    if (settings.gpuDrawing && Files.exists(marker)) {
      settings.gpuDrawing = false;
      try {
        settings.save(settingsPath);
      } catch (IOException e) {
        // nowhere to write it: it is off for this run all the same
      }
      say(
          "Drawing with the graphics card was switched off: the program did not survive the last"
              + " attempt.");
    }
    mark(marker, false);
    if (!settings.gpuDrawing) {
      view.drawOnGpu(false);
      return;
    }
    mark(marker, true);
    String why = view.drawOnGpu(true);
    if (!why.isEmpty()) {
      mark(marker, false);
      say(
          "Drawing with the graphics card is not available here ("
              + why
              + "); using the ordinary drawing.");
    } else {
      Timer later = new Timer(3000, e -> mark(marker, false));
      later.setRepeats(false);
      later.start();
    }
  }

  private static void mark(Path marker, boolean on) {
    try {
      if (on) {
        Files.writeString(marker, "");
      } else {
        Files.deleteIfExists(marker);
      }
    } catch (IOException | RuntimeException e) {
      // a marker that cannot be written only loses the guard
    }
  }

  private void toggleOutlines(boolean on) {
    view.setOutlinesVisible(on);
    settings.showOutlines = on;
    remember();
  }

  private void toggleNames(boolean on) {
    view.setNamesVisible(on);
    settings.showNames = on;
    remember();
  }

  private void remember() {
    try {
      settings.save(settingsPath);
    } catch (IOException e) {
      // a view preference that cannot be saved is not worth interrupting for
    }
  }

  // -- compiled kernels ------------------------------------------------------------------

  private void checkAccel() {
    accelStatus = Accel.check(); // never throws
  }

  private void showAccel() {
    Accel.Status status = accelStatus;
    if (status.compiled()) {
      panel.banner(
          status.message()
              + (status.seconds() > 3
                  ? " (compiled in " + Num.fixed(status.seconds(), 0) + " s)"
                  : ""),
          new Color(0x1f3d2a),
          new Color(0xb7e4c7),
          6,
          false);
    } else {
      panel.banner(
          status.warning().replace("WARNING: ", "⚠ "), new Color(0x7a1f1f), Color.WHITE, 8, true);
      say(status.warning());
    }
    accelShown = true;
  }

  // -- board -----------------------------------------------------------------------------

  public void openDialog() {
    // (the Python's dirname of no file is "": Qt's dialog then starts in the working folder)
    File folder =
        dsnPath != null
            ? new File(dsnPath).getAbsoluteFile().getParentFile()
            : new File(System.getProperty("user.dir"));
    JFileChooser chooser = new JFileChooser(folder);
    chooser.setDialogTitle("Open a Specctra DSN");
    FileNameExtensionFilter dsn = new FileNameExtensionFilter("Specctra DSN (*.dsn)", "dsn");
    chooser.addChoosableFileFilter(dsn);
    chooser.setFileFilter(dsn);
    if (chooser.showOpenDialog(root) == JFileChooser.APPROVE_OPTION) {
      open(chooser.getSelectedFile().getPath());
    }
  }

  /** What Python's {@code str()} of the error says (the errors of files as Python words them). */
  static String describe(Exception error) {
    if (error instanceof NoSuchFileException e) {
      return "[Errno 2] No such file or directory: " + Picked.pyRepr(e.getFile());
    }
    if (error instanceof AccessDeniedException e) {
      return "[Errno 13] Permission denied: " + Picked.pyRepr(e.getFile());
    }
    return error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
  }

  public boolean open(String path) {
    Design read;
    try {
      read = Dsn.readDsn(path);
    } catch (IOException | IllegalArgumentException error) {
      if (interactive) {
        JOptionPane.showMessageDialog(
            root, describe(error), "Cannot open the file", JOptionPane.ERROR_MESSAGE);
      }
      say("Cannot open " + path + ": " + describe(error));
      return false;
    }
    stop();
    dsnPath = path;
    design = read;
    result = null;
    routedDesign = null;
    Board board = read.board;
    view.setBoard(board);
    Map<Integer, List<Integer>> nets = board.nets();
    int connections = 0;
    for (List<Integer> p : nets.values()) {
      connections += p.size() - 1;
    }
    panel.boardLabel.setText(
        "<b>"
            + Path.of(path).getFileName()
            + "</b><br>"
            + board.layers.size()
            + " layers, "
            + board.pads.size()
            + " pads, "
            + nets.size()
            + " nets, "
            + connections
            + " connections");
    say("Opened " + path);
    for (String text : Settings.undetected(Settings.detectedRules(read, path), settings)) {
      say("  ⚠ " + text + ". Set it in Settings, Rules");
    }
    if (!board.planeNets.isEmpty()) {
      List<String> names = new ArrayList<>();
      Map<Integer, String> netNames = read.netNames();
      for (int n : board.planeNets) {
        names.add(netNames.get(n));
      }
      names.sort(null);
      say(
          "  "
              + board.planeNets.size()
              + " nets have a copper plane and will not be routed: "
              + String.join(", ", names));
    }
    panel.layerBox.removeAll();
    for (int i = 0; i < board.layers.size(); i++) {
      JCheckBox box = new JCheckBox(board.layers.get(i));
      box.setSelected(true);
      box.setForeground(Color.decode(BoardView.LAYER_COLORS[i % BoardView.LAYER_COLORS.length]));
      int layer = i;
      box.addItemListener(
          e -> view.setLayerVisible(layer, e.getStateChange() == ItemEvent.SELECTED));
      panel.layerBox.add(box);
    }
    panel.layerBox.revalidate();
    Map<Integer, double[]> centre = new LinkedHashMap<>();
    for (Pad p : board.pads) {
      centre.put(p.padId, p.centre());
    }
    List<double[][]> air = new ArrayList<>();
    for (List<Integer> pads : nets.values()) {
      for (Context.PadPair pp : Context.spanningPairs(pads, centre, List.of())) {
        air.add(new double[][] {centre.get(pp.a()), centre.get(pp.b())});
      }
    }
    view.showRouting(List.of(), air);
    for (WrapLabel l : panel.stats.values()) {
      l.setText("–");
    }
    panel.stats.get("open").setText(String.valueOf(connections));
    panel.progress.setValue(0);
    panel.passLabel.setText("");
    panel.phaseLabel.setText("");
    panel.timeLabel.setText("");
    idle();
    actSes.setEnabled(false);
    actSvg.setEnabled(false);
    panel.revalidate();
    return true;
  }

  // -- routing ---------------------------------------------------------------------------

  /** Takes every trace out and routes the board from nothing. */
  public void restart() {
    if (job != null && job.running()) {
      return;
    }
    result = null;
    route();
  }

  /**
   * Routes the board; if it is routed already, goes on from that routing and tries to better it.
   */
  public void route() {
    if (dsnPath == null || (job != null && job.running())) {
      return;
    }
    Accel.Status status = accelStatus;
    if (status != null && !status.compiled() && interactive) {
      Object[] options = {"Yes", "Cancel"};
      int answer =
          JOptionPane.showOptionDialog(
              root,
              status.warning() + "\n\nRoute anyway?",
              "Compiled kernels unavailable",
              JOptionPane.DEFAULT_OPTION,
              JOptionPane.WARNING_MESSAGE,
              null,
              options,
              options[1]);
      if (answer != 0) {
        return;
      }
    }
    boolean improving = result != null && result.kept != null;
    variants = new LinkedHashMap<>();
    shownVariant = null;
    previous = new LinkedHashMap<>();
    snapshotsSeen = 0;
    // The time this board took with these settings before, if it is on record: the best estimate
    // there is.
    Path folder = Path.of(settingsPath).toAbsolutePath().getParent();
    timings = new Timings(folder.resolve("timings.json").toString());
    try { // (going on from a routing takes another time than routing: it is not on that record)
      if (improving) {
        runKey = null;
      } else {
        Map<String, Object> key = new LinkedHashMap<>(settings.asMap());
        key.keySet().removeAll(List.of("show_outlines", "show_names", "gpu_drawing"));
        runKey = Timings.key(dsnPath, key);
      }
    } catch (IOException e) {
      runKey = null;
    }
    started = ProgressEstimate.now();
    tracker = new Estimator(started, runKey != null ? timings.last(runKey) : null);
    job = new Session.Job(dsnPath, settings, improving ? result.kept : null);
    job.start();
    say(improving ? "Going on from the routing there is, to better it" : "Routing started");
    actRoute.setEnabled(false);
    actRestart.setEnabled(false);
    actStop.setEnabled(true);
    actOpen.setEnabled(false);
    actSettings.setEnabled(false);
    actSes.setEnabled(false);
    actSvg.setEnabled(false);
    panel.progress.setValue(0);
    panel.phaseLabel.setText("starting…");
  }

  public void stop() {
    if (job != null && job.running()) {
      job.cancel();
      say("Routing stopped");
      idle();
    }
  }

  /**
   * No run is going: the buttons, and the routing there is (if a run to better it was stopped or
   * failed, it stands).
   */
  private void idle() {
    boolean routed = result != null;
    actRoute.setText(routed ? "Improve" : "Route");
    actRoute.setToolTip(
        (routed ? "Go on from this routing and try to better it" : "Route the board")
            + "  (Ctrl+R)");
    actRoute.setEnabled(dsnPath != null);
    actRestart.setEnabled(routed);
    if (routed) {
      show(result);
      actSes.setEnabled(true);
      actSvg.setEnabled(true);
    }
    actStop.setEnabled(false);
    actOpen.setEnabled(true);
    actSettings.setEnabled(true);
  }

  private static int num(Map<String, Object> e, String key) {
    return ((Number) e.get(key)).intValue();
  }

  /** Timer tick: show the kernel check once it is in, and handle the job's events. */
  void pump() {
    if (accelStatus != null && !accelShown) {
      showAccel();
    }
    if (job == null) {
      return;
    }
    Map<String, Object> draw = null;
    for (Map<String, Object> event : job.poll()) {
      String kind = (String) event.get("type");
      switch (kind) {
        case "status" -> {
          if (!(Boolean) event.get("compiled")) {
            say((String) event.get("warning"));
          }
        }
        case "note" -> say("  " + event.get("text"));
        case "board" -> routedDesign = (Design) event.get("design");
        case "progress" -> tracker.event(event);
        case "snapshot" -> {
          tracker.event(event);
          snapshotsSeen++;
          int variant = num(event, "variant");
          if (variant >= 0) {
            int pass = num(event, "pass");
            variants.values().removeIf(s -> num(s, "pass") != pass);
            variants.put(variant, event);
            Integer best = null;
            for (int v : variants.keySet()) {
              if (best == null || better(variants.get(v), v, variants.get(best), best)) {
                best = v;
              }
            }
            if (best == variant || !best.equals(shownVariant)) {
              draw = variants.get(best);
            }
          } else {
            draw = event;
          }
        }
        case "pass" -> {
          tracker.event(event);
          say(
              "Pass "
                  + event.get("pass")
                  + " finished: "
                  + event.get("open")
                  + " of "
                  + event.get("connections")
                  + " connections open, "
                  + event.get("vias")
                  + " vias");
          variants = new LinkedHashMap<>();
        }
        case "done" -> {
          finished(event);
          draw = null;
        }
        case "error" -> {
          say("ERROR: " + event.get("text"));
          Object trace = event.get("trace");
          if (trace != null && !trace.toString().isEmpty()) {
            say(trace.toString());
          }
          panel.phaseLabel.setText("failed: " + event.get("text"));
          idle();
        }
        default -> {}
      }
    }
    if (draw != null) {
      drawSnapshot(draw);
    }
    if (job.running()) {
      double now = ProgressEstimate.now();
      panel.progress.setValue((int) (1000 * tracker.progress(now)));
      panel.passLabel.setText("Routing");
      panel.phaseLabel.setText(tracker.status());
      String left = ProgressEstimate.phrase(tracker.left(now), tracker.more(now));
      panel.timeLabel.setText(
          "elapsed "
              + ProgressEstimate.clock(now - started)
              + (left.isEmpty() ? "" : "   " + left)
              + (tracker.asBefore(now) ? ", as it took last time" : ""));
    }
  }

  /**
   * The order of variants as the picture prefers them: fewest open, then least overflow, then v.
   */
  private static boolean better(Map<String, Object> a, int va, Map<String, Object> b, int vb) {
    int oa = num(a, "total") - num(a, "routed");
    int ob = num(b, "total") - num(b, "routed");
    if (oa != ob) {
      return oa < ob;
    }
    int fa = num(a, "overflow");
    int fb = num(b, "overflow");
    if (fa != fb) {
      return fa < fb;
    }
    return va < vb;
  }

  @SuppressWarnings("unchecked")
  private void drawSnapshot(Map<String, Object> snap) {
    // Wires that are new or have moved since the last picture of this variant.
    List<Events.Wire> wires = (List<Events.Wire>) snap.get("wires");
    int variant = num(snap, "variant");
    boolean fin = (Boolean) snap.get("final");
    Set<WireKey> before = previous.get(variant);
    Set<WireKey> now = new HashSet<>();
    for (Events.Wire w : wires) {
      now.add(WireKey.of(w));
    }
    List<Events.Wire> changed = new ArrayList<>();
    if (before != null && !fin) {
      for (Events.Wire w : wires) {
        if (!before.contains(WireKey.of(w))) {
          changed.add(w);
        }
      }
    }
    previous = new LinkedHashMap<>();
    previous.put(variant, now);
    shownVariant = variant;
    view.wireInfo = new LinkedHashMap<>();
    view.highlight(null);
    List<double[][]> open = (List<double[][]>) snap.get("open");
    List<double[]> vias = (List<double[]>) snap.get("vias");
    view.showRouting(new BoardView.Routing(wires, open, vias, List.of(), List.of(), !fin, changed));
    Map<String, WrapLabel> stats = panel.stats;
    stats.get("changed").setText(changed.isEmpty() ? "–" : String.valueOf(changed.size()));
    stats.get("routed").setText(snap.get("routed") + " / " + snap.get("total"));
    stats.get("open").setText(String.valueOf(num(snap, "total") - num(snap, "routed")));
    stats.get("vias").setText(String.valueOf(vias.size()));
    stats.get("rounds").setText(String.valueOf(snap.get("rounds")));
    stats.get("overflow").setText(String.valueOf(snap.get("overflow")));
    double length = ((Number) snap.get("length")).doubleValue();
    stats.get("length").setText(Num.fixed(length, 0) + " mm (estimate)");
    List<String> perLayer = new ArrayList<>();
    for (var e : ((Map<String, Object>) snap.get("per_layer")).entrySet()) {
      perLayer.add(e.getKey() + ": " + e.getValue());
    }
    stats.get("layers").setText(String.join(", ", perLayer));
    stats.get("showing")
        .setText(
            variant < 0
                ? "result of the pass"
                : "variant " + (variant + 1) + " (current best)" + (fin ? "" : ", rough"));
    List<String> race = new ArrayList<>();
    for (var e : new TreeMap<>(variants).entrySet()) {
      int left = num(e.getValue(), "total") - num(e.getValue(), "routed");
      race.add((e.getKey() + 1) + ": " + left);
    }
    stats.get("race").setText(race.isEmpty() ? "–" : String.join("  ", race));
    panel.revalidate();
  }

  private void finished(Map<String, Object> event) {
    RoutingResult r = result = (RoutingResult) event.get("result");
    finishedRuns++;
    routedDesign = (Design) event.get("design");
    want = (double[]) event.get("want");
    RoutingResult.Stats stats = r.stats;
    double seconds = ((Number) event.get("seconds")).doubleValue();
    panel.progress.setValue(1000);
    panel.passLabel.setText("Finished");
    panel.timeLabel.setText("took " + ProgressEstimate.clock(seconds));
    if (runKey != null) {
      timings.record(runKey, ProgressEstimate.now() - started);
    }
    String how =
        stats.improved == null
            ? "Finished"
            : stats.improved ? "Bettered" : "No better, the routing is as it was";
    say(
        how
            + ": "
            + stats.routed
            + "/"
            + stats.connections
            + " connections, "
            + stats.vias
            + " vias, length ratio "
            + Num.fixed(stats.lengthRatio, 3)
            + ", "
            + Num.fixed(seconds, 1)
            + " s");
    if (stats.fanout != 0) {
      say(stats.fanout + " vias placed to join pads to their net's plane");
    }
    if (!stats.planeLeft.isEmpty()) {
      say(Cli.planeLeftNote(stats.planeLeft, r.board));
    }
    for (String why : Cli.whyNotes(r.why, r.board)) {
      say("Open " + why);
    }
    if (!stats.narrowed.isEmpty()) {
      say(Cli.narrowedNote(stats.narrowed, routedDesign.netNames()));
    }
    if (!stats.brokenOut.isEmpty()) {
      say(stats.brokenOut);
    }
    if (!stats.dogboned.isEmpty()) {
      say(stats.dogboned + "; " + stats.dogbones + " kept");
    }
    if (!stats.buriedPads.isEmpty()) {
      say(Cli.unreachableNote(stats.buriedPads, r.board));
    }
    idle();
    if (Boolean.FALSE.equals(stats.improved)) {
      panel.phaseLabel.setText(
          panel.phaseLabel.text() + "; no better found, the routing is as it was");
    }
  }

  /** Draws a result and puts its figures in the panel. */
  private void show(RoutingResult r) {
    RoutingResult.Stats stats = r.stats;
    List<BoardView.Drop> teardrops = new ArrayList<>();
    for (var e : r.teardrops.entrySet()) {
      for (List<double[]> poly : e.getValue()) {
        List<double[]> outline = poly.subList(0, Math.min(5, poly.size()));
        teardrops.add(new BoardView.Drop(r.wireLayer.get(e.getKey()), outline));
      }
    }
    List<Events.Wire> wires = new ArrayList<>();
    for (var e : r.polylines.entrySet()) {
      int w = e.getKey();
      wires.add(new Events.Wire(r.wireLayer.get(w), r.wireNet.get(w), e.getValue()));
    }
    Map<Integer, double[]> centre = new LinkedHashMap<>();
    Map<Integer, String> padName = new LinkedHashMap<>();
    for (Pad p : r.board.pads) {
      centre.put(p.padId, p.centre());
      padName.put(p.padId, p.name != null && !p.name.isEmpty() ? p.name : String.valueOf(p.padId));
    }
    List<double[][]> open = new ArrayList<>();
    for (var c : r.connections.values()) {
      open.add(new double[][] {centre.get(c.src), centre.get(c.dst)});
    }
    Map<Integer, Map<String, String>> info = new LinkedHashMap<>();
    int i = 0;
    for (int w : r.polylines.keySet()) {
      int[] ends = r.wirePads.get(w);
      if (ends != null) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("from", padName.get(ends[0]));
        m.put("to", padName.get(ends[1]));
        info.put(i, m);
      }
      i++;
    }
    view.wireInfo = info;
    view.widths = new LinkedHashMap<>(stats.narrowed);
    view.showRouting(
        new BoardView.Routing(wires, open, r.vias, teardrops, r.violations, false, List.of()));
    Map<String, WrapLabel> s = panel.stats;
    s.get("routed").setText(stats.routed + " / " + stats.connections);
    s.get("open").setText(String.valueOf(stats.connections - stats.routed));
    s.get("vias").setText(String.valueOf(stats.vias));
    s.get("rounds").setText(String.valueOf(stats.ripupRounds));
    s.get("overflow").setText("0");
    s.get("length")
        .setText(
            Num.fixed(stats.length, 0)
                + " mm, "
                + Num.fixed(stats.lengthRatio, 2)
                + " × straight-line");
    List<String> perLayer = new ArrayList<>();
    for (var e : stats.wiresPerLayer.entrySet()) {
      perLayer.add(e.getKey() + ": " + e.getValue());
    }
    s.get("layers").setText(String.join(", ", perLayer));
    s.get("showing")
        .setText(
            "final result"
                + (teardrops.isEmpty() ? "" : ", " + teardrops.size() + " teardrops"));
    s.get("race").setText("–");
    panel.phaseLabel.setText(stats.routed + " of " + stats.connections + " connections routed");
    panel.revalidate();
  }

  // -- export ----------------------------------------------------------------------------

  /** {@code os.path.splitext(path)[0]}. */
  static String stem(String path) {
    Path name = Path.of(path).getFileName();
    String base = name == null ? "" : name.toString();
    int dot = base.lastIndexOf('.');
    return dot <= 0 ? path : path.substring(0, path.length() - (base.length() - dot));
  }

  /** A file to save to, asked with the suggested one filled in; null if none was chosen. */
  private String saveDialog(String title, String suggested, String filter, String extension) {
    JFileChooser chooser = new JFileChooser();
    chooser.setDialogTitle(title);
    FileNameExtensionFilter f = new FileNameExtensionFilter(filter, extension);
    chooser.addChoosableFileFilter(f);
    chooser.setFileFilter(f);
    chooser.setSelectedFile(new File(suggested).getAbsoluteFile());
    while (chooser.showSaveDialog(root) == JFileChooser.APPROVE_OPTION) {
      File file = chooser.getSelectedFile();
      if (!file.exists()
          || JOptionPane.showConfirmDialog(
                  root,
                  file.getName() + " already exists.\nDo you want to replace it?",
                  "Confirm Save As",
                  JOptionPane.YES_NO_OPTION,
                  JOptionPane.WARNING_MESSAGE)
              == JOptionPane.YES_OPTION) {
        return file.getPath();
      }
    }
    return null;
  }

  public void exportSesDialog() {
    if (result == null) {
      return;
    }
    String path =
        saveDialog(
            "Export the Specctra session",
            stem(dsnPath) + ".ses",
            "Specctra session (*.ses)",
            "ses");
    if (path != null) {
      exportSes(path);
    }
  }

  private static String fixed(double v, int digits) {
    if (Double.isNaN(v)) {
      return "nan";
    }
    if (Double.isInfinite(v)) {
      return v > 0 ? "inf" : "-inf";
    }
    return Num.fixed(v, digits);
  }

  public boolean exportSes(String path) {
    Check.Measured m;
    try {
      Ses.writeSes(routedDesign, result, path, settings.teardropsInSes);
      m = Check.measure(routedDesign, path, want[0], want[1]);
    } catch (IOException | IllegalArgumentException error) {
      say("Could not write " + path + ": " + describe(error));
      if (interactive) {
        JOptionPane.showMessageDialog(
            root, describe(error), "Export failed", JOptionPane.ERROR_MESSAGE);
      }
      return false;
    }
    say("Wrote " + path);
    say(
        "  measured from the file: smallest gap trace-pad "
            + fixed(m.trackToPad, 4)
            + ", trace-trace "
            + fixed(m.trackToTrack, 4)
            + " (rule "
            + Num.g(m.requiredClearance)
            + "), trace-edge "
            + fixed(m.trackToEdge, 4)
            + " (rule "
            + Num.g(m.requiredEdge)
            + ")"
            + (m.trackToKeepout == Double.POSITIVE_INFINITY
                ? ""
                : ", trace-keepout " + fixed(m.trackToKeepout, 4) + " (not inside)")
            + " mm; "
            + m.crossings
            + " crossings -> "
            + (m.ok() ? "OK" : "VIOLATIONS"));
    return m.ok();
  }

  public void exportSvgDialog() {
    if (result == null) {
      return;
    }
    String path = saveDialog("Export a picture", stem(dsnPath) + ".svg", "SVG (*.svg)", "svg");
    if (path != null) {
      try {
        Svg.exportResult(result, Path.of(path));
        say("Wrote " + path);
      } catch (IOException error) {
        JOptionPane.showMessageDialog(
            root, describe(error), "Export failed", JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  // -- settings --------------------------------------------------------------------------

  public void about() {
    // (Qt's message box: the text, then the informative text; a label is transparent, where
    // Nimbus gives an editor pane a field's background)
    javax.swing.JLabel text =
        new javax.swing.JLabel(
            "<html><body style='width: 380px'><b>WeaveEngine "
                + Version.VERSION
                + "</b><br>A topological PCB autorouter.<br><br>"
                + "Most of WeaveEngine was written by large language models (Anthropic's Claude),"
                + " directed, reviewed and tested by its author. Check what it gives you as you"
                + " would any autorouter's output: run your CAD tool's design rules check before"
                + " you order a board.<br><br>"
                + "Free software under the GNU General Public License, version 3 or later.<br>"
                + "<a href=\""
                + Version.HOME
                + "\" style='color: #3daee9'>"
                + Version.HOME
                + "</a></body></html>");
    text.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
    text.addMouseListener(
        new java.awt.event.MouseAdapter() {
          @Override
          public void mouseClicked(java.awt.event.MouseEvent e) {
            try {
              Desktop.getDesktop().browse(URI.create(Version.HOME));
            } catch (IOException | RuntimeException error) {
              say("Cannot open " + Version.HOME + ": " + describe(error));
            }
          }
        });
    JOptionPane.showMessageDialog(root, text, "About WeaveEngine", JOptionPane.INFORMATION_MESSAGE);
  }

  public void editSettings() {
    Detected found = detected();
    SettingsDialog dialog =
        new SettingsDialog(settings, settingsPath, root, found.rules, found.board);
    if (dialog.exec()) {
      settings = dialog.settings();
      panel.outlineBox.setSelected(settings.showOutlines);
      panel.nameBox.setSelected(settings.showNames);
      try {
        settings.save(settingsPath);
        say("Settings saved to " + settingsPath);
        applyGpu();
      } catch (IOException error) {
        JOptionPane.showMessageDialog(
            root, describe(error), "Could not save the settings", JOptionPane.ERROR_MESSAGE);
      }
    }
  }

  /** What the open board gives for each rule, and its file name (for the settings editor). */
  record Detected(Map<String, Settings.Detected> rules, String board) {}

  Detected detected() {
    if (design == null) {
      return new Detected(null, "");
    }
    return new Detected(
        Settings.detectedRules(design, dsnPath), Path.of(dsnPath).getFileName().toString());
  }

  /** A settings editor for this window, as {@link #editSettings} makes it. */
  SettingsDialog settingsDialog() {
    Detected found = detected();
    return new SettingsDialog(settings, settingsPath, root, found.rules, found.board);
  }

  // -- the window ------------------------------------------------------------------------

  /**
   * Shows the window. Without a display it is laid out off screen at its size (1400 by 900), so it
   * can still be driven and drawn.
   */
  public void show() {
    if (GraphicsEnvironment.isHeadless()) {
      root.setSize(root.getPreferredSize());
      Ui.layoutTree(root);
      return;
    }
    if (frame == null) {
      frame = new JFrame("WeaveEngine " + Version.VERSION);
      frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
      frame.setContentPane(root);
      frame.addWindowListener(
          new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
              close();
            }
          });
      frame.pack();
      frame.setLocationRelativeTo(null);
    }
    frame.setVisible(true);
  }

  /** Lays the window out again (after a change of what it shows, before it is drawn off screen). */
  void layout() {
    if (frame == null) {
      Ui.layoutTree(root);
    } else {
      root.revalidate();
      root.validate();
    }
  }

  /** Calls {@code r} once the window has been closed. */
  public void onClosed(Runnable r) {
    closed.add(r);
  }

  /** Closes the window; a run still going is stopped (Qt's {@code closeEvent}). */
  public void close() {
    if (job != null) {
      job.cancel();
    }
    timer.stop();
    if (frame != null) {
      frame.dispose();
    }
    for (Runnable r : List.copyOf(closed)) {
      r.run();
    }
    closed.clear();
  }

  /**
   * The window as an image (app.py {@code picture}): drawn again the ordinary way, as Qt's {@code
   * grab} does, whatever draws it on the screen.
   */
  public BufferedImage picture() {
    layout();
    return Ui.grab(root);
  }
}
