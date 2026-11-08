package to.etc.weaveengine.app;

import java.awt.Component;

/**
 * A component whose height depends on the width it is given: text that wraps (Qt's {@code
 * QWidget.heightForWidth}, which Swing's layouts do not have; {@link RowsPanel} asks for it).
 */
public interface HeightForWidth {
  /** The height this component wants when it is {@code width} pixels wide. */
  int heightFor(int width);

  /** The height {@code c} wants at {@code width}: its own answer, else its preferred height. */
  static int of(Component c, int width) {
    return c instanceof HeightForWidth h ? h.heightFor(width) : c.getPreferredSize().height;
  }
}
