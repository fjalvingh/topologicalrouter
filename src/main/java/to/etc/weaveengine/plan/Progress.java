package to.etc.weaveengine.plan;

/**
 * Says where the work stands (the Python's {@code ctx.progress}, a callable (phase, done, total)).
 * Called from the thread that routes; a sink shared by raced variants must be thread-safe.
 */
@FunctionalInterface
public interface Progress {
  void report(String phase, double done, double total);
}
