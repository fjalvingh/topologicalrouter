package to.etc.weaveengine.app;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Small Swing helpers the app's classes share (no Python counterpart). */
final class Ui {
  private Ui() {}

  /** Runs {@code work} on the event thread and waits for its answer (at once if already there). */
  static <T> T onEdt(Callable<T> work) {
    if (SwingUtilities.isEventDispatchThread()) {
      try {
        return work.call();
      } catch (RuntimeException | Error e) {
        throw e;
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    }
    AtomicReference<T> out = new AtomicReference<>();
    AtomicReference<Throwable> failed = new AtomicReference<>();
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            try {
              out.set(work.call());
            } catch (Throwable t) {
              failed.set(t);
            }
          });
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    } catch (InvocationTargetException e) {
      failed.set(e.getCause());
    }
    Throwable t = failed.get();
    if (t instanceof RuntimeException r) {
      throw r;
    }
    if (t instanceof Error e) {
      throw e;
    }
    if (t != null) {
      throw new IllegalStateException(t);
    }
    return out.get();
  }

  /** Runs {@code work} on the event thread and waits for it. */
  static void onEdt(Runnable work) {
    onEdt(
        () -> {
          work.run();
          return null;
        });
  }

  /**
   * Lays out a tree of components that has no window (off screen, Qt's offscreen platform): each
   * container lays out its children, then they theirs.
   */
  static void layoutTree(Component c) {
    if (c instanceof Container box) {
      box.doLayout();
      for (Component child : box.getComponents()) {
        layoutTree(child);
      }
    }
  }

  /** The component as an image, drawn the ordinary way (Qt's {@code QWidget.grab}). */
  static BufferedImage grab(JComponent c) {
    int w = Math.max(1, c.getWidth());
    int h = Math.max(1, c.getHeight());
    BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(c.getBackground() != null ? c.getBackground() : Color.BLACK);
      g.fillRect(0, 0, w, h);
      c.paint(g);
    } finally {
      g.dispose();
    }
    return image;
  }

  /** A font of the component's family at {@code px} pixels (a stylesheet's {@code font-size}). */
  static Font size(Component c, float px, boolean bold) {
    return c.getFont().deriveFont(bold ? Font.BOLD : Font.PLAIN, px);
  }
}
