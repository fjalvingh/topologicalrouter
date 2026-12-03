package to.etc.rr;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;

/** The version and home page (weaveengine/__init__.py). */
public final class Version {
  public static final String VERSION = "1.0.0";
  public static final String HOME = "https://github.com/fjalvingh/topologicalrouter";

  private Version() {}

  /**
   * Characters the console's encoding cannot show (Windows, with the output redirected) are printed
   * as replacements instead of stopping the program ({@code safe_output}).
   *
   * <p>A Java {@link PrintStream} already replaces what its encoding cannot show, where Python's
   * streams raise; this makes the two streams such print streams in the console's encoding ({@code
   * stdout.encoding}, {@code stderr.encoding}) that flush every line, so that what a front end
   * prints arrives in order and whole, whatever reads it.
   */
  public static void safeOutput() {
    System.setOut(stream(FileDescriptor.out, System.out, "stdout.encoding"));
    System.setErr(stream(FileDescriptor.err, System.err, "stderr.encoding"));
  }

  private static PrintStream stream(FileDescriptor fd, PrintStream now, String property) {
    String name = System.getProperty(property);
    java.nio.charset.Charset charset;
    try {
      charset = name != null ? java.nio.charset.Charset.forName(name) : now.charset();
    } catch (RuntimeException e) {
      charset = now.charset();
    }
    return new PrintStream(new FileOutputStream(fd), true, charset);
  }
}
