package to.etc.weaveengine;

import java.util.List;
import to.etc.weaveengine.app.App;
import to.etc.weaveengine.cli.Cli;

/**
 * Entry point (main.py and {@code python -m weaveengine.cli}): with no arguments, with {@code
 * --app} (and perhaps a board to open) or with {@code --self-test}, the desktop application
 * ({@link App}); otherwise the command line ({@link Cli}).
 */
public final class Main {
  private Main() {}

  public static void main(String[] args) {
    if (args.length == 0 || args[0].equals("--app") || List.of(args).contains("--self-test")) {
      List<String> argv = List.of(args);
      boolean app = !argv.isEmpty() && argv.get(0).equals("--app");
      System.exit(App.main(app ? argv.subList(1, argv.size()) : argv));
    }
    System.exit(Cli.main(args));
  }
}
