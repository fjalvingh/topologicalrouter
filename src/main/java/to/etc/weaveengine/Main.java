package to.etc.weaveengine;

import to.etc.weaveengine.cli.Cli;

/**
 * Entry point (main.py and {@code python -m weaveengine.cli}): with no arguments, or with {@code
 * --app}, the desktop application; otherwise the command line ({@link Cli}).
 */
public final class Main {
  private Main() {}

  public static void main(String[] args) {
    if (args.length == 0 || args[0].equals("--app")) {
      System.err.println(
          "WeaveEngine "
              + Version.VERSION
              + ": the desktop application is not ported to Java yet. Use the command line:"
              + " weaveengine board.dsn [-o out.ses] (weaveengine --help lists the options).");
      System.exit(2);
    }
    System.exit(Cli.main(args));
  }
}
