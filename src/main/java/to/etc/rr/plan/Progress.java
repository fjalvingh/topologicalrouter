package to.etc.rr.plan;

/**
 * Says where the work stands: the phase, and how much of it is done of how much in all.
 * Called from the thread that routes; a sink shared by raced variants must be thread-safe.
 */
@FunctionalInterface
public interface Progress {
  void report(String phase, double done, double total);
}
