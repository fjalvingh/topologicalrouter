package to.etc.weaveengine.app;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import javax.swing.border.EmptyBorder;

/**
 * A column of rows, each one component across the whole width or a label and a field: Qt's {@code
 * QVBoxLayout}, {@code QFormLayout} and two-column {@code QGridLayout} as the Python app uses them,
 * with what Swing's own layouts lack, text that wraps to the width it is given ({@link
 * HeightForWidth}). Hidden components take no room, as in Qt. One row may stretch: it takes the
 * height that is left (the Python's {@code addWidget(log, 1)}).
 */
public class RowsPanel extends JPanel implements HeightForWidth {
  private record Row(Component left, Component right, boolean stretch) {
    boolean shown() {
      return (left == null || left.isVisible()) && (right == null || right.isVisible());
    }
  }

  private final List<Row> rows = new ArrayList<>();
  private final int vgap;
  private final int hgap;
  private final boolean halves;
  private final int preferredWidth;

  /**
   * {@code halves}: the label column is half the width (a grid of two equal columns), else as wide
   * as the widest label (a form). {@code preferredWidth}: the width to ask for before one is given.
   */
  public RowsPanel(int vgap, int hgap, boolean halves, int preferredWidth) {
    this.vgap = vgap;
    this.hgap = hgap;
    this.halves = halves;
    this.preferredWidth = preferredWidth;
    setOpaque(false);
    setLayout(new Layout());
  }

  public RowsPanel margins(int top, int left, int bottom, int right) {
    setBorder(new EmptyBorder(top, left, bottom, right));
    return this;
  }

  /** A row of one component, across the whole width. */
  public <T extends Component> T addRow(T c) {
    rows.add(new Row(null, c, false));
    super.addImpl(c, null, -1);
    return c;
  }

  /** A row of a label and a field. */
  public void addRow(Component label, Component field) {
    rows.add(new Row(label, field, false));
    super.addImpl(label, null, -1);
    super.addImpl(field, null, -1);
  }

  /** A row across the whole width that takes the height the others leave. */
  public <T extends Component> T addStretch(T c) {
    rows.add(new Row(null, c, true));
    super.addImpl(c, null, -1);
    return c;
  }

  @Override
  public void removeAll() {
    rows.clear();
    super.removeAll();
  }

  private int labelWidth(int inner) {
    if (halves) {
      return (inner - hgap) / 2;
    }
    int w = 0;
    for (Row r : rows) {
      if (r.left != null && r.shown()) {
        w = Math.max(w, r.left.getPreferredSize().width);
      }
    }
    return w;
  }

  private int[] heights(int width) {
    Insets in = getInsets();
    int inner = Math.max(1, width - in.left - in.right);
    int lw = labelWidth(inner);
    int[] out = new int[rows.size()];
    for (int i = 0; i < rows.size(); i++) {
      Row r = rows.get(i);
      if (!r.shown()) {
        continue;
      }
      if (r.left == null) {
        out[i] =
            r.stretch
                ? Math.max(r.right.getMinimumSize().height, 0)
                : HeightForWidth.of(r.right, inner);
      } else {
        out[i] =
            Math.max(
                HeightForWidth.of(r.left, lw),
                HeightForWidth.of(r.right, Math.max(1, inner - lw - hgap)));
      }
    }
    return out;
  }

  /**
   * The width the rows need, of what does not wrap: Qt's minimum size hint (a switch's text is not
   * cut off, so a window grows to show it).
   */
  public int naturalWidth() {
    Insets in = getInsets();
    int lw = 0;
    for (Row r : rows) {
      if (r.left != null && r.shown()) {
        lw = Math.max(lw, natural(r.left));
      }
    }
    int w = 0;
    for (Row r : rows) {
      if (!r.shown()) {
        continue;
      }
      if (r.left == null) {
        w = Math.max(w, natural(r.right));
      } else {
        int fw = natural(r.right);
        w = Math.max(w, halves ? 2 * Math.max(lw, fw) + hgap : lw + hgap + fw);
      }
    }
    return w + in.left + in.right;
  }

  private static int natural(Component c) {
    if (c instanceof RowsPanel r) {
      return r.naturalWidth();
    }
    if (c instanceof WrapLabel w) {
      return w.wraps() ? 0 : w.getPreferredSize().width;
    }
    if (c instanceof HeightForWidth || c instanceof javax.swing.JScrollPane) {
      return 0;
    }
    return c.getPreferredSize().width;
  }

  @Override
  public int heightFor(int width) {
    Insets in = getInsets();
    int h = in.top + in.bottom;
    int[] hs = heights(width);
    int n = 0;
    for (int i = 0; i < rows.size(); i++) {
      if (rows.get(i).shown()) {
        h += hs[i];
        if (rows.get(i).stretch) {
          h += Math.max(0, rows.get(i).right.getPreferredSize().height - hs[i]);
        }
        n++;
      }
    }
    return h + Math.max(0, n - 1) * vgap;
  }

  private final class Layout implements LayoutManager {
    @Override
    public void addLayoutComponent(String name, Component comp) {}

    @Override
    public void removeLayoutComponent(Component comp) {
      rows.removeIf(r -> r.left == comp || r.right == comp);
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
      int want = Math.max(preferredWidth, naturalWidth());
      int w = parent.getWidth() > 0 ? parent.getWidth() : want;
      return new Dimension(want, heightFor(w));
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
      return new Dimension(preferredWidth, 0);
    }

    @Override
    public void layoutContainer(Container parent) {
      Insets in = parent.getInsets();
      int width = parent.getWidth();
      int inner = Math.max(1, width - in.left - in.right);
      int lw = labelWidth(inner);
      int[] hs = heights(width);
      int used = in.top + in.bottom;
      int n = 0;
      for (int i = 0; i < rows.size(); i++) {
        if (rows.get(i).shown()) {
          used += hs[i];
          n++;
        }
      }
      used += Math.max(0, n - 1) * vgap;
      int spare = Math.max(0, parent.getHeight() - used);
      int y = in.top;
      for (int i = 0; i < rows.size(); i++) {
        Row r = rows.get(i);
        if (!r.shown()) {
          continue;
        }
        int h = hs[i] + (r.stretch ? spare : 0);
        if (r.left == null) {
          r.right.setBounds(in.left, y, inner, h);
        } else {
          int lh = Math.min(h, HeightForWidth.of(r.left, lw));
          r.left.setBounds(in.left, y + (h - lh) / 2, lw, lh);
          int fw = Math.max(1, inner - lw - hgap);
          int fh = Math.min(h, HeightForWidth.of(r.right, fw));
          r.right.setBounds(in.left + lw + hgap, y + (h - fh) / 2, fw, fh);
        }
        y += h + vgap;
      }
    }
  }
}
