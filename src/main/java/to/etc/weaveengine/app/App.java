package to.etc.weaveengine.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import javax.swing.SwingUtilities;
import to.etc.weaveengine.Settings;
import to.etc.weaveengine.Version;

/**
 * WeaveEngine desktop application (design section 23) (app.py {@code main}).
 *
 * <p>Import a DSN, watch it being routed, export the SES. The window never routes itself: a {@code
 * Session.Job} does that on another thread and the window draws what it reports.
 *
 * <pre>
 * weaveengine [--app] [board.dsn]
 * weaveengine --self-test board.dsn [--ses out.ses] [--screenshot out.png] [--gpu] ...
 * </pre>
 */
public final class App {
  private App() {}

  public static void main(String[] args) {
    System.exit(main(List.of(args)));
  }

  /** Runs the application (or its self-test); returns the exit status. */
  public static int main(List<String> argv) {
    Version.safeOutput();
    // Java2D chooses how it draws before the first window: ask for the graphics card now if the
    // settings do (unless the last try did not survive: the window says so and switches it off).
    String settingsPath = Settings.defaultPath();
    Settings settings = Settings.load(settingsPath);
    boolean tried = Files.exists(Path.of(settingsPath + ".gpu-being-tried"));
    boolean testGpu = argv.contains("--self-test") && argv.contains("--gpu");
    if ((settings.gpuDrawing && !tried) || testGpu) {
      Gpu.request();
    }
    Theme.install();
    if (argv.contains("--self-test")) {
      return SelfTest.run(argv, System.out);
    }
    List<String> files = new ArrayList<>();
    for (String a : argv) {
      if (!a.startsWith("-")) {
        files.add(a);
      }
    }
    CountDownLatch closed = new CountDownLatch(1);
    SwingUtilities.invokeLater(
        () -> {
          MainWindow window = new MainWindow();
          window.onClosed(closed::countDown);
          window.show();
          if (!files.isEmpty()) {
            window.open(files.get(0));
          }
        });
    try {
      closed.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    return 0;
  }
}
