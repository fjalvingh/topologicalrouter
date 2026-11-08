package to.etc.weaveengine.app;

import java.awt.GraphicsEnvironment;

/**
 * Drawing with the graphics card (app.py {@code BoardView.draw_on_gpu}, Java's way).
 *
 * <p>Qt gives one view an OpenGL viewport whenever it is asked. Java2D draws a whole program with
 * one pipeline, chosen when the program starts: on Linux and Windows its OpenGL pipeline is
 * switched on with the system property {@code sun.java2d.opengl=true}, which has to be set before
 * the first window (on macOS Java draws with Metal, the graphics card, anyway). So {@link App}
 * sets the property when the settings ask for the graphics card, and this class says whether the
 * pipeline in use is the card's.
 */
final class Gpu {
  /** The system property that switches Java2D's OpenGL pipeline on. */
  static final String PROPERTY = "sun.java2d.opengl";

  private Gpu() {}

  /** Asks Java2D for its OpenGL pipeline; does something only before the first window. */
  static void request() {
    if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")) {
      System.setProperty(PROPERTY, "true");
    }
  }

  /** "" if the windows are drawn by the graphics card, else why not. Never throws. */
  static String why() {
    try {
      if (GraphicsEnvironment.isHeadless()) {
        return "no display: drawn off screen";
      }
      String config =
          GraphicsEnvironment.getLocalGraphicsEnvironment()
              .getDefaultScreenDevice()
              .getDefaultConfiguration()
              .getClass()
              .getSimpleName();
      // GLXGraphicsConfig, WGLGraphicsConfig (OpenGL), CGLGraphicsConfig, MTLGraphicsConfig (macOS)
      if (config.startsWith("GLX")
          || config.startsWith("WGL")
          || config.startsWith("CGL")
          || config.startsWith("MTL")) {
        return "";
      }
      if (!"true".equalsIgnoreCase(System.getProperty(PROPERTY))) {
        return "Java2D takes its OpenGL pipeline when the program starts; it is used from the next"
            + " start";
      }
      return "Java2D could not start its OpenGL pipeline here (" + config + ")";
    } catch (Throwable error) { // no module, no driver, a remote desktop, ...
      return error.getClass().getSimpleName() + ": " + error.getMessage();
    }
  }
}
