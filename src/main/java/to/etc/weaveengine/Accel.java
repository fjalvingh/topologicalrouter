package to.etc.weaveengine;

import java.util.List;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.realize.Relax;
import to.etc.weaveengine.topo.PlanarMap;
import to.etc.weaveengine.topo.Search;
import to.etc.weaveengine.topo.TopoState;

/**
 * State of the kernels, and a self-test that can never crash (accel.py).
 *
 * <p>In the Python the search and the relaxation each have a hot loop compiled with numba, with the
 * same loops in plain Python to fall back on; {@code check()} finds out which is in use and puts it
 * in words for the user. Here the kernels are plain Java, always there, so the status is always
 * "compiled". What is kept is what front ends use: the {@link Status} with its message and warning,
 * and a check that runs both kernels once on a tiny board (it never raises: anything wrong is
 * reported in the status).
 */
public final class Accel {
  public static final String SLOWDOWN = "the same results, but roughly 10 to 50 times slower";

  private Accel() {}

  /** What {@link #check} found. */
  public record Status(boolean compiled, String message, String detail, double seconds) {
    /** Text to show before routing, or "" when everything is compiled. */
    public String warning() {
      if (compiled) {
        return "";
      }
      return "WARNING: the kernels do not work here: "
          + message
          + ". Routing may fail or give wrong results."
          + (detail.isEmpty() ? "" : "\n  (" + detail + ")");
    }
  }

  private static Status status;

  public static synchronized Status check() {
    return check(false);
  }

  /** Runs both kernels on a tiny board. Never raises. */
  public static synchronized Status check(boolean force) {
    if (status != null && !force) {
      return status;
    }
    long start = System.nanoTime();
    try {
      Board board = Board.rectangle(10.0, 6.0, new Rules(0.2, 0.2), null);
      board.pads.add(Pad.circle(0, 2.0, 3.0, 0.5, 0));
      board.pads.add(Pad.circle(1, 8.0, 3.0, 0.5, 0));
      PlanarMap pmap = PlanarMap.build(board, 0);
      TopoState state = new TopoState(pmap);
      Search.Route found = Search.route(pmap, state, 0, 1); // the search kernel
      if (found == null) {
        throw new IllegalStateException("the search found no path on the self-test board");
      }
      state.insert(1, found.steps);
      List<double[]> line = Relax.relax(state, board).get(1); // the relaxation kernel
      if (line == null
          || line.size() < 2
          || Math.abs(line.get(0)[1] - 3.0) > 1e-6
          || Math.abs(line.get(line.size() - 1)[0] - 8.0) > 1e-6) {
        throw new IllegalStateException("the relaxation gave a wrong trace on the self-test board");
      }
    } catch (RuntimeException | LinkageError | StackOverflowError error) {
      status =
          new Status(
              false,
              "the kernels failed on the self-test board",
              error.getClass().getSimpleName() + ": " + error.getMessage(),
              (System.nanoTime() - start) / 1e9);
      return status;
    }
    status =
        new Status(
            true,
            "compiled kernels ready (Java " + Runtime.version().feature() + ")",
            "",
            (System.nanoTime() - start) / 1e9);
    return status;
  }
}
