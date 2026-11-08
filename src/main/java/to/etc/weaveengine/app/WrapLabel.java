package to.etc.weaveengine.app;

import java.awt.Dimension;
import java.awt.Insets;
import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;

/**
 * A {@link javax.swing.JLabel} as Qt's {@code QLabel}: plain or rich text (Qt's automatic choice:
 * text that starts with a tag is rich), wrapped at word boundaries when {@code wrap} is on
 * ({@code setWordWrap(True)}), and one line high when empty. {@link #text()} is the text as it was
 * given (Qt's {@code text()}); {@code getText()} is the HTML Swing draws.
 */
public class WrapLabel extends JLabel implements HeightForWidth {
  private final boolean wrap;
  private String text = "";

  public WrapLabel(String text) {
    this(text, true);
  }

  public WrapLabel(String text, boolean wrap) {
    this.wrap = wrap;
    setVerticalAlignment(TOP);
    setText(text);
  }

  /** Whether the text wraps. */
  public boolean wraps() {
    return wrap;
  }

  /** The text as it was given. */
  public String text() {
    return text;
  }

  @Override
  public void setText(String text) {
    this.text = text == null ? "" : text;
    if (wrap || rich(this.text)) {
      super.setText(
          this.text.isEmpty()
              ? ""
              : "<html>" + (rich(this.text) ? this.text : escape(this.text)) + "</html>");
    } else {
      super.setText(this.text);
    }
  }

  /** Whether Qt would take this text as rich text ({@code Qt::mightBeRichText}, roughly). */
  static boolean rich(String text) {
    String t = text.stripLeading();
    return t.startsWith("<") && t.indexOf('>') > 0;
  }

  /** Plain text as HTML: the characters HTML gives a meaning escaped, line breaks kept. */
  static String escape(String text) {
    StringBuilder out = new StringBuilder();
    for (char c : text.toCharArray()) {
      switch (c) {
        case '<' -> out.append("&lt;");
        case '>' -> out.append("&gt;");
        case '&' -> out.append("&amp;");
        case '\n' -> out.append("<br>");
        default -> out.append(c);
      }
    }
    return out.toString();
  }

  @Override
  public int heightFor(int width) {
    Insets in = getInsets();
    int line = getFontMetrics(getFont()).getHeight();
    View view = (View) getClientProperty(BasicHTML.propertyKey);
    if (view == null || text.isEmpty()) {
      return Math.max(line, super.getPreferredSize().height - in.top - in.bottom)
          + in.top
          + in.bottom;
    }
    float w = Math.max(1, width - in.left - in.right);
    if (wrap) {
      view.setSize(w, 0);
    }
    int h = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
    return Math.max(line, h) + in.top + in.bottom;
  }

  @Override
  public Dimension getMinimumSize() {
    if (!wrap) {
      return super.getMinimumSize();
    }
    Dimension d = super.getMinimumSize();
    return new Dimension(Math.min(d.width, 20), d.height); // a wrapping label can be made narrow
  }
}
