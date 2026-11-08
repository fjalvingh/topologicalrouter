package to.etc.weaveengine.app;

import java.awt.Color;
import java.awt.Font;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;

/**
 * The look of the application's windows (no Python counterpart: Qt takes the desktop's style).
 *
 * <p>The Python app looks as the desktop's Qt style makes it; on the machine it was made on that is
 * KDE's Breeze in its dark colours, and its own colours (the board's background, the panel's
 * selection box, the banners) are chosen for a dark window. Swing cannot follow the desktop's style
 * (its GTK look is poor and does not know KDE), so the windows are Nimbus in Breeze's dark colours,
 * whatever the desktop: the closest to the Python's picture without another library.
 */
public final class Theme {
  /** Breeze dark: the window. */
  public static final Color WINDOW = new Color(0x2a2e32);

  /** Breeze dark: buttons and other controls. */
  public static final Color CONTROL = new Color(0x31363b);

  /** Breeze dark: the inside of text fields and lists. */
  public static final Color FIELD = new Color(0x1b1e20);

  /** Breeze dark: text. */
  public static final Color TEXT = new Color(0xeff0f1);

  /** Breeze dark: disabled text. */
  public static final Color DISABLED = new Color(0x6e7175);

  /** Breeze dark: the highlight (selection, progress, focus). */
  public static final Color HIGHLIGHT = new Color(0x3daee9);

  /** Qt's stylesheet colour "gray" (an SVG colour name). */
  public static final Color GRAY = new Color(0x808080);

  private static boolean installed;

  private Theme() {}

  /** Puts the look in place; call before the first window is made (does nothing a second time). */
  public static synchronized void install() {
    if (installed) {
      return;
    }
    installed = true;
    UIManager.put("control", CONTROL);
    UIManager.put("info", CONTROL);
    UIManager.put("nimbusBase", new Color(0x232629));
    UIManager.put("nimbusAlertYellow", new Color(0xf67400));
    UIManager.put("nimbusDisabledText", DISABLED);
    UIManager.put("nimbusFocus", HIGHLIGHT);
    UIManager.put("nimbusGreen", new Color(0x27ae60));
    UIManager.put("nimbusInfoBlue", HIGHLIGHT);
    UIManager.put("nimbusLightBackground", FIELD);
    UIManager.put("nimbusOrange", HIGHLIGHT);
    UIManager.put("nimbusRed", new Color(0xda4453));
    UIManager.put("nimbusSelectedText", Color.WHITE);
    UIManager.put("nimbusSelectionBackground", HIGHLIGHT.darker());
    UIManager.put("nimbusSelection", HIGHLIGHT.darker());
    UIManager.put("text", TEXT);
    UIManager.put("textForeground", TEXT);
    UIManager.put("menuText", TEXT);
    UIManager.put("infoText", TEXT);
    UIManager.put("controlText", TEXT);
    // Qt's default on this kind of desktop: Noto Sans (or the system's sans serif) at 10 pt, 13 px.
    UIManager.put("defaultFont", new FontUIResource(Font.SANS_SERIF, Font.PLAIN, 13));
    try {
      UIManager.setLookAndFeel(new NimbusLookAndFeel());
    } catch (Exception e) { // (Nimbus is part of every JDK: this does not happen)
      return;
    }
    UIManager.getLookAndFeelDefaults().put("Panel.background", WINDOW);
    UIManager.getLookAndFeelDefaults().put("ToolTip.background", CONTROL);
    for (String key :
        new String[] {
          "Button[Disabled].textForeground",
          "ToolBar:Button[Disabled].textForeground",
          "CheckBox[Disabled].textForeground",
          "Label[Disabled].textForeground"
        }) {
      UIManager.getLookAndFeelDefaults().put(key, DISABLED);
    }
  }
}
