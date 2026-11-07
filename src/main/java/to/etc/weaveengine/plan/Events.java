package to.etc.weaveengine.plan;

import java.util.List;
import java.util.Map;

/**
 * Where a routing sends its live events, for a front end (the Python's {@code ctx.events}, a
 * callable taking a dict; see session.py for the whole list). The router sends, among others:
 *
 * <ul>
 *   <li>{@code {"type": "progress", "pass", "variant", "phase", "done", "total"}} and, for the
 *       estimate of the time left (progress.py): {@code "round", "quiet", "most"} with rip-up,
 *       {@code "complete"} with finished;
 *   <li>{@code {"type": "snapshot", "pass", "variant", "final", "wires", "open", "vias", "routed",
 *       "total", "overflow", "rounds", "length", "per_layer"}}: the routing as it stands. {@code
 *       wires} is a list of {@link Wire}; {@code open} a list of pad-centre pairs ({@code
 *       double[2][2]}); {@code vias} a list of centres; {@code per_layer} layer name -> wire count;
 *   <li>{@code {"type": "pass", "pass", "open", "connections", "vias"}}.
 * </ul>
 *
 * <p>The keys and values are those of the Python. An event is a fresh map the sink may keep. The
 * sink is called from whichever thread routes (raced variants run in worker threads), so it must be
 * safe to call from several threads at once (a {@code java.util.concurrent} queue's {@code add}
 * is).
 */
@FunctionalInterface
public interface Events {
  void send(Map<String, Object> event);

  /** One wire in a snapshot: its layer, its net and the points it is drawn through. */
  record Wire(int layer, int net, List<double[]> points) {}
}
