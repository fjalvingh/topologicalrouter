package to.etc.weaveengine.app;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JCheckBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.border.EmptyBorder;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultCaret;
import javax.swing.text.Element;
import javax.swing.text.html.HTMLDocument;

/**
 * The "Routing" dock of the main window: the kernel banner, the board, progress and time, the
 * figures, the layer switches, the selection and the log (app.py {@code MainWindow._build_panel}).
 * The window ({@link MainWindow}) fills it; this class only lays it out.
 */
final class RoutingPanel extends JPanel {
  /** The figures, by key: (key, label) in the Python's order. */
  static final String[][] STATS = {
    {"routed", "Connections routed"},
    {"open", "Still open"},
    {"vias", "Vias"},
    {"rounds", "Rip-up rounds"},
    {"overflow", "Over-full gates"},
    {"length", "Trace length"},
    {"layers", "Wires per layer"},
    {"changed", "Just placed / rerouted"},
    {"showing", "Showing"},
    {"race", "Variants (open)"},
  };

  static final int MAX_LOG_LINES = 2000;

  final WrapLabel banner = new WrapLabel("");
  final WrapLabel boardLabel = new WrapLabel("No board loaded. Open a Specctra DSN file to begin.");
  final WrapLabel passLabel = new WrapLabel("", false);
  final WrapLabel phaseLabel = new WrapLabel("", false);
  final JProgressBar progress = new Progress();
  final WrapLabel timeLabel = new WrapLabel("");
  final Map<String, WrapLabel> stats = new LinkedHashMap<>();
  final JPanel layerBox = new JPanel(new GridLayout(1, 0));
  final JCheckBox outlineBox = new JCheckBox("Outlines");
  final JCheckBox nameBox = new JCheckBox("Names");
  final SelectionText selectionLabel =
      new SelectionText(
          "Click a trace, a pad or a part to see what it is.\nScroll to zoom, right-drag to pan.");
  final JTextArea log = new JTextArea();
  final JScrollPane logScroll = new JScrollPane(log);

  RoutingPanel() {
    super(new BorderLayout());
    JLabel title = new JLabel("Routing");
    title.setBorder(new EmptyBorder(6, 9, 4, 9));
    add(title, BorderLayout.NORTH);
    RowsPanel col = new RowsPanel(6, 6, false, 340).margins(4, 14, 9, 10);
    banner.setVisible(false);
    banner.setOpaque(true);
    col.addRow(banner);
    col.addRow(boardLabel);
    progress.setMinimum(0);
    progress.setMaximum(1000);
    progress.setStringPainted(true);
    col.addRow(passLabel);
    col.addRow(progress);
    col.addRow(phaseLabel);
    col.addRow(timeLabel);
    RowsPanel grid = new RowsPanel(6, 6, true, 320);
    for (String[] s : STATS) {
      WrapLabel value = new WrapLabel("–");
      stats.put(s[0], value);
      grid.addRow(new WrapLabel(s[1], false), value);
    }
    col.addRow(grid);
    layerBox.setOpaque(false);
    col.addRow(layerBox);
    JPanel show = new JPanel(new GridLayout(1, 0));
    show.setOpaque(false);
    outlineBox.setToolTipText("Draw the outline of every part");
    nameBox.setToolTipText("Draw every part's reference");
    show.add(outlineBox);
    show.add(nameBox);
    col.addRow(show);
    col.addRow(selectionLabel);
    log.setEditable(false);
    log.setLineWrap(true);
    log.setWrapStyleWord(true);
    log.setBorder(new EmptyBorder(4, 4, 4, 4));
    logScroll.setMinimumSize(new Dimension(50, 60));
    logScroll.setPreferredSize(new Dimension(300, 200));
    col.addStretch(logScroll);
    add(col, BorderLayout.CENTER);
    setMinimumSize(new Dimension(340, 200));
    setPreferredSize(new Dimension(345, 800));
  }

  /**
   * Shows the banner: {@code background}, {@code color}, padding and boldness as the stylesheet.
   */
  void banner(String text, Color background, Color color, int padding, boolean bold) {
    banner.setText(text);
    banner.setBackground(background);
    banner.setForeground(color);
    banner.setBorder(new EmptyBorder(padding, padding, padding, padding));
    banner.setFont(banner.getFont().deriveFont(bold ? java.awt.Font.BOLD : java.awt.Font.PLAIN));
    banner.setVisible(true);
    revalidate();
  }

  /**
   * A line in the log (Qt's {@code appendPlainText}), keeping the last 2000. A log scrolled to its
   * end stays at its end.
   */
  void say(String text) {
    JScrollBar bar = logScroll.getVerticalScrollBar();
    boolean atEnd = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 2;
    DefaultCaret caret = (DefaultCaret) log.getCaret();
    caret.setUpdatePolicy(atEnd ? DefaultCaret.ALWAYS_UPDATE : DefaultCaret.NEVER_UPDATE);
    try {
      var doc = log.getDocument();
      if (atEnd) {
        log.setCaretPosition(doc.getLength());
      }
      if (doc.getLength() > 0) {
        doc.insertString(doc.getLength(), "\n", null);
      }
      doc.insertString(doc.getLength(), text, null);
      Element root = doc.getDefaultRootElement();
      int extra = root.getElementCount() - MAX_LOG_LINES;
      if (extra > 0) {
        doc.remove(0, root.getElement(extra - 1).getEndOffset());
      }
    } catch (BadLocationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The log as text (Qt's {@code toPlainText}). */
  String logText() {
    return log.getText();
  }

  void showSelection(Picked info) {
    if (info == null) {
      selectionLabel.setText("Nothing there. Click a trace, a pad or a part.");
      return;
    }
    List<String> order =
        switch (info.kind()) {
          case "trace" -> List.of("net", "layer", "length", "width", "from", "to", "net total");
          case "pad" -> List.of("name", "net", "part", "layers", "size");
          case "via" -> List.of("name", "net", "layers", "size");
          default -> List.of("name", "value", "footprint", "side", "position", "rotation", "pads");
        };
    StringBuilder rows = new StringBuilder();
    for (String key : order) {
      String value = info.text(key);
      if (!value.isEmpty()) {
        rows.append("<tr><td style='color:#9aa'>")
            .append(key)
            .append("&nbsp;&nbsp;</td><td>")
            .append(value)
            .append("</td></tr>");
      }
    }
    String kind = info.kind();
    selectionLabel.setText(
        "<b>"
            + Character.toUpperCase(kind.charAt(0))
            + kind.substring(1)
            + "</b><table>"
            + rows
            + "</table>");
  }

  /**
   * {@code QProgressBar} as Breeze draws it: a flat dark trough, the part done in the highlight
   * colour, the whole percentage done ("%p%") in the middle.
   */
  private static final class Progress extends JProgressBar {
    /** Not set since it was made: no text (Qt's bar starts below its minimum, "reset"). */
    private boolean reset = true;

    Progress() {
      setOpaque(false);
      setBorder(null);
    }

    @Override
    public void setValue(int n) {
      reset = false;
      super.setValue(n);
      repaint();
    }

    @Override
    public String getString() {
      if (reset) {
        return "";
      }
      int span = getMaximum() - getMinimum();
      return (span == 0 ? 0 : (long) (getValue() - getMinimum()) * 100 / span) + "%";
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(100, getFontMetrics(getFont()).getHeight() + 8);
    }

    @Override
    protected void paintComponent(Graphics g0) {
      Graphics2D g = (Graphics2D) g0.create();
      try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
        g.setColor(Theme.FIELD);
        g.fillRoundRect(0, 0, w, h, 6, 6);
        int span = getMaximum() - getMinimum();
        int done = span == 0 ? 0 : (int) ((long) w * (getValue() - getMinimum()) / span);
        if (done > 0) {
          g.setColor(Theme.HIGHLIGHT);
          g.fillRoundRect(0, 0, done, h, 6, 6);
        }
        g.setColor(Theme.TEXT);
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        String text = getString();
        g.drawString(
            text, (w - fm.stringWidth(text)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
      } finally {
        g.dispose();
      }
    }
  }

  /**
   * The selection: text that can be selected with the mouse (the Python's label with {@code
   * TextSelectableByMouse}), plain or rich, wrapped, on a dark box ("background: #20242a; color:
   * #e6e6e6; padding: 6px").
   */
  static final class SelectionText extends JEditorPane implements HeightForWidth {
    private static final Color BOX = new Color(0x20242a);
    private String text = "";

    SelectionText(String text) {
      super("text/html", "");
      setEditable(false);
      putClientProperty(HONOR_DISPLAY_PROPERTIES, true);
      setOpaque(false);
      setForeground(new Color(0xe6e6e6));
      setBorder(new EmptyBorder(6, 6, 6, 6));
      ((HTMLDocument) getDocument())
          .getStyleSheet()
          .addRule("body { margin: 0; } td { padding: 0 2px 0 0; }");
      setText(text);
    }

    /** The text as it was given. */
    String text() {
      return text;
    }

    @Override
    public void setText(String t) {
      text = t == null ? "" : t;
      super.setText(
          "<html><body>"
              + (WrapLabel.rich(text) ? text : WrapLabel.escape(text))
              + "</body></html>");
    }

    @Override
    public int heightFor(int width) {
      setSize(width, Short.MAX_VALUE);
      return getPreferredSize().height;
    }

    @Override
    protected void paintComponent(Graphics g) {
      g.setColor(BOX);
      g.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8); // (border-radius: 4px)
      super.paintComponent(g);
    }
  }
}
