package to.etc.weaveengine.app;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ItemEvent;
import java.awt.image.BufferedImage;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import to.etc.weaveengine.Settings;
import to.etc.weaveengine.io.Py;

/**
 * Editor for {@code settings.json}: one tab per group, one row per setting (app.py {@code
 * SettingsDialog}).
 *
 * <p>On/off settings are switches. A number that can also be left to the program ("use every
 * core", "use the DSN's value") is a switch for that plus the number, which is only enabled when
 * the switch is off.
 *
 * <p>The editor's content is made at once; the window ({@link JDialog}) only when it is shown, so
 * that the editor can be filled, read and drawn without a display (the tests and the self-test do
 * that).
 */
public final class SettingsDialog {
  public final String path;

  /** name -> function returning the value. */
  final Map<String, Supplier<Object>> readers = new LinkedHashMap<>();

  /** name -> function taking a value. */
  final Map<String, Consumer<Object>> writers = new LinkedHashMap<>();

  public final JTabbedPane tabs = new JTabbedPane();

  /** Everything the window shows: the tabs, where the file is, the buttons. */
  public final JPanel content = new JPanel(new BorderLayout(0, 6));

  /** The labels that say what the open board gives for a rule. */
  final List<WrapLabel> detectedLabels = new ArrayList<>();

  private final List<JSpinner> spinners = new ArrayList<>();
  private final Component parent;
  private final JButton save = new JButton("Save");
  private JDialog dialog;
  private boolean accepted;

  /**
   * {@code detected}: what the open board gives for each rule ({@link Settings#detectedRules}),
   * shown under that rule's row; {@code board} names it. null: no board is open.
   */
  public SettingsDialog(
      Settings settings,
      String path,
      Component parent,
      Map<String, Settings.Detected> detected,
      String board) {
    this.path = path;
    this.parent = parent;
    Map<String, RowsPanel> forms = new LinkedHashMap<>();
    Settings plain = new Settings();
    for (var e : Settings.DESCRIPTIONS.entrySet()) {
      String name = e.getKey();
      String label = e.getValue().label();
      String description = e.getValue().description();
      String group = e.getValue().group();
      RowsPanel form = forms.get(group);
      if (form == null) {
        form = new RowsPanel(4, 8, false, 480).margins(9, 9, 9, 9);
        forms.put(group, form);
        JPanel page = new JPanel(new BorderLayout());
        page.add(form, BorderLayout.NORTH);
        tabs.addTab(group, page);
      }
      Object value = plain.get(name);
      if (name.equals("portfolio")) {
        raceRow(form, label, description);
      } else if (value instanceof Boolean) {
        JCheckBox box = new JCheckBox(label);
        box.setToolTipText(description);
        form.addRow(box);
        readers.put(name, box::isSelected);
        writers.put(name, v -> box.setSelected((Boolean) v));
      } else if (Settings.AUTOMATIC.containsKey(name)) {
        automaticRow(form, name, label, description, value instanceof Integer);
      } else {
        JSpinner spin = spin(value instanceof Integer, 0);
        form.addRow(new JLabel(label), spin);
        readers.put(name, spin::getValue);
        writers.put(name, v -> setSpin(spin, ((Number) v).doubleValue()));
      }
      if (Settings.RULES.contains(name)) {
        form.addRow(detectedLabel(name, detected, board));
      }
      WrapLabel hint = new WrapLabel(description);
      hint.setForeground(Theme.GRAY);
      hint.setFont(Ui.size(hint, 11, false));
      hint.setBorder(new EmptyBorder(0, 0, 6, 0)); // (margin-bottom: 6px)
      form.addRow(hint);
    }
    if (detected != null) {
      boolean missing = detected.values().stream().anyMatch(d -> d.value() == null);
      for (int i = 0; missing && i < tabs.getTabCount(); i++) {
        if (tabs.getTitleAt(i).equals("Rules")) {
          tabs.setTitleAt(i, "Rules ⚠");
        }
      }
    }
    load(settings);
    JButton cancel = new JButton("Cancel");
    JButton restore = new JButton("Restore Defaults");
    save.addActionListener(e -> close(true));
    cancel.addActionListener(e -> close(false));
    restore.addActionListener(e -> restoreDefaults());
    JPanel buttons = new JPanel(new BorderLayout());
    buttons.setOpaque(false);
    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    left.setOpaque(false);
    left.add(restore);
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    right.setOpaque(false);
    right.add(save);
    right.add(cancel);
    buttons.add(left, BorderLayout.WEST);
    buttons.add(right, BorderLayout.EAST);
    WrapLabel where = new WrapLabel("Saved to " + path);
    where.setForeground(Theme.GRAY);
    where.setFont(Ui.size(where, 11, false));
    RowsPanel bottom = new RowsPanel(6, 0, false, 480);
    bottom.addRow(where);
    bottom.addRow(buttons);
    content.setBorder(new EmptyBorder(9, 9, 9, 9));
    content.add(tabs, BorderLayout.CENTER);
    content.add(bottom, BorderLayout.SOUTH);
    content.registerKeyboardAction(
        e -> close(false),
        KeyStroke.getKeyStroke("ESCAPE"),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    Dimension want = content.getPreferredSize();
    content.setSize(Math.max(520, want.width), Math.max(640, want.height));
  }

  /** What the open board gives for this rule, or a warning that it gives nothing. */
  private WrapLabel detectedLabel(
      String name, Map<String, Settings.Detected> detected, String board) {
    WrapLabel label;
    if (detected == null) {
      label = new WrapLabel("Open a board to see the value it gives");
      label.setForeground(Theme.GRAY);
      label.setFont(Ui.size(label, 11, false));
    } else {
      Settings.Detected d = detected.get(name);
      if (d.value() == null) {
        label = new WrapLabel("⚠ Not detected in " + board + ": " + d.text());
        label.setForeground(new Color(0xe8a33d));
        label.setFont(Ui.size(label, 11, true));
      } else {
        label =
            new WrapLabel(
                "Detected in " + board + ": " + Py.formatG(d.value()) + " mm, " + d.text());
        label.setForeground(new Color(0x6fbf73));
        label.setFont(Ui.size(label, 11, false));
      }
    }
    detectedLabels.add(label);
    return label;
  }

  /** The texts of the labels that say what the board gives (or that nothing is open). */
  public List<String> detectedTexts() {
    List<String> out = new ArrayList<>();
    for (WrapLabel l : detectedLabels) {
      out.add(l.text());
    }
    return out;
  }

  /** {@code QSpinBox} (whole numbers to 100000) or {@code QDoubleSpinBox} (3 decimals, to 1000). */
  private JSpinner spin(boolean whole, double minimum) {
    JSpinner spin;
    if (whole) {
      spin = new JSpinner(new SpinnerNumberModel((int) minimum, (int) minimum, 100000, 1));
      spin.setEditor(new JSpinner.NumberEditor(spin, "0"));
    } else {
      spin = new JSpinner(new SpinnerNumberModel(minimum, minimum, 1000.0, 0.05));
      JSpinner.NumberEditor editor = new JSpinner.NumberEditor(spin, "0.000");
      DecimalFormat format = editor.getFormat();
      format.setDecimalFormatSymbols(DecimalFormatSymbols.getInstance(Locale.ROOT));
      spin.setEditor(editor);
    }
    ((JSpinner.DefaultEditor) spin.getEditor()).getTextField().setHorizontalAlignment(JLabel.LEFT);
    spinners.add(spin);
    return spin;
  }

  /** Sets a spin box as Qt does: within its range, and (decimals) rounded to three places. */
  private static void setSpin(JSpinner spin, double value) {
    SpinnerNumberModel m = (SpinnerNumberModel) spin.getModel();
    double lo = ((Number) m.getMinimum()).doubleValue();
    double hi = ((Number) m.getMaximum()).doubleValue();
    double v = Math.max(lo, Math.min(hi, value));
    if (m.getValue() instanceof Integer) {
      m.setValue((int) Math.round(v));
    } else {
      m.setValue(Py.round(v, 3));
    }
  }

  private static JPanel hbox(Component stretch, Component fixed) {
    JPanel row = new JPanel(new BorderLayout(6, 0));
    row.setOpaque(false);
    row.add(stretch, BorderLayout.CENTER);
    row.add(fixed, BorderLayout.EAST);
    return row;
  }

  /**
   * A switch for "let the program decide" and the number used otherwise (stored as 0 = automatic).
   */
  private void automaticRow(
      RowsPanel form, String name, String label, String description, boolean whole) {
    Settings.Automatic a = Settings.AUTOMATIC.get(name);
    JCheckBox auto = new JCheckBox(a.text());
    JSpinner spin = spin(whole, whole ? 1 : 0.001);
    setSpin(spin, a.start());
    small(spin);
    auto.addItemListener(e -> spin.setEnabled(e.getStateChange() != ItemEvent.SELECTED));
    form.addRow(new JLabel(label), hbox(auto, spin));
    writers.put(
        name,
        value -> {
          double v = ((Number) value).doubleValue();
          auto.setSelected(v == 0);
          spin.setEnabled(v != 0);
          if (v != 0) {
            setSpin(spin, v);
          }
        });
    readers.put(name, () -> auto.isSelected() ? (Object) 0 : spin.getValue());
  }

  /**
   * Racing is on or off; when on, the number of variants is automatic or chosen (stored as 1 =
   * off, 0 = automatic).
   */
  private void raceRow(RowsPanel form, String label, String description) {
    Settings.Automatic a = Settings.AUTOMATIC.get("portfolio");
    JCheckBox race = new JCheckBox("Race several variants of each pass");
    JCheckBox auto = new JCheckBox(a.text());
    JSpinner spin = spin(true, 2);
    setSpin(spin, a.start());
    small(spin);
    Runnable refresh =
        () -> {
          auto.setEnabled(race.isSelected());
          spin.setEnabled(race.isSelected() && !auto.isSelected());
        };
    race.addItemListener(e -> refresh.run());
    auto.addItemListener(e -> refresh.run());
    form.addRow(race);
    form.addRow(new JLabel("How many"), hbox(auto, spin));
    writers.put(
        "portfolio",
        value -> {
          int v = ((Number) value).intValue();
          race.setSelected(v != 1);
          auto.setSelected(v == 0);
          if (v > 1) {
            setSpin(spin, v);
          }
          refresh.run();
        });
    readers.put(
        "portfolio",
        () -> !race.isSelected() ? (Object) 1 : (auto.isSelected() ? (Object) 0 : spin.getValue()));
  }

  /** A spin box beside a switch: as wide as Qt makes it, not the whole row. */
  private static void small(JSpinner spin) {
    Dimension d = spin.getPreferredSize();
    spin.setPreferredSize(new Dimension(Math.max(d.width, 76), d.height));
  }

  public void restoreDefaults() {
    load(new Settings());
  }

  public void load(Settings settings) {
    for (var e : writers.entrySet()) {
      e.getValue().accept(settings.get(e.getKey()));
    }
  }

  public Settings settings() {
    for (JSpinner s : spinners) { // a number typed but not yet taken (Qt takes it at once)
      try {
        s.commitEdit();
      } catch (ParseException e) {
        // not a number: the last good one stands, as in Qt
      }
    }
    Settings out = new Settings();
    for (var e : readers.entrySet()) {
      Object v = e.getValue().get();
      out.set(e.getKey(), v);
    }
    return out;
  }

  // -- the window --------------------------------------------------------------------

  /**
   * Shows the editor and waits; true if it was left with Save (Qt's {@code exec() == Accepted}).
   */
  public boolean exec() {
    accepted = false;
    window(true).setVisible(true); // (modal: returns once the window is closed)
    return accepted;
  }

  /**
   * Shows the editor without waiting (Qt's {@code show()}). Without a display it is laid out off
   * screen, so it can still be drawn ({@link #grab}).
   */
  public void show() {
    if (GraphicsEnvironment.isHeadless()) {
      Ui.layoutTree(content);
      return;
    }
    window(false).setVisible(true);
  }

  private JDialog window(boolean modal) {
    if (dialog == null) {
      Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
      dialog = new JDialog(owner, "Settings");
      dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
      dialog.setContentPane(content);
      dialog.getRootPane().setDefaultButton(save);
      content.setPreferredSize(content.getSize());
      dialog.pack();
      dialog.setLocationRelativeTo(owner);
    }
    dialog.setModal(modal);
    return dialog;
  }

  private void close(boolean ok) {
    accepted = ok;
    if (dialog != null) {
      dialog.dispose();
    }
  }

  /** Closes the window (if it is shown). */
  public void close() {
    close(false);
  }

  /** The editor as it looks (Qt's {@code dialog.grab()}). */
  public BufferedImage grab() {
    if (dialog == null || !dialog.isShowing()) {
      Ui.layoutTree(content);
    }
    return Ui.grab(content);
  }
}
