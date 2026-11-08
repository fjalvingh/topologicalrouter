package to.etc.weaveengine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.io.Design;
import to.etc.weaveengine.io.Dsn;
import to.etc.weaveengine.io.Py;
import to.etc.weaveengine.topo.CostParams;
import to.etc.weaveengine.topo.PlanarMap;

/**
 * Running the router for a front end: on its own thread, with live events and cancel (session.py).
 *
 * <p>A {@link Job} routes one DSN on a background thread, so the front end stays responsive and can
 * stop the run. Events arrive through {@link Job#poll()} as maps:
 *
 * <pre>
 * {"type": "status", "compiled": bool, "message": str, "warning": str}   kernel check
 * {"type": "note", "text": str}                                           rules in use, planes skipped, ...
 * {"type": "board", "design": Design}                                     the board as it will be routed
 * {"type": "progress", "pass", "variant", "phase", "done", "total"}       and, for the estimate of the time left
 *                                                                         (ProgressEstimate): "round", "quiet",
 *                                                                         "most" with rip-up; "complete" with finished
 * {"type": "snapshot", "pass", "variant", "final", "wires", "open", "vias",
 *  "routed", "total", "overflow", "rounds", "length", "per_layer"}        the routing as it stands
 * {"type": "pass", "pass", "open", "connections", "vias"}                 a pass has finished
 * {"type": "done", "result": RoutingResult summary, "design": Design, "seconds": double,
 *  "want": double[] {clearance, edge}}
 * {"type": "error", "text": str, "trace": str}
 * </pre>
 *
 * <p>{@code variant} numbers the raced variants of a pass from 0 (the plain one); -1 marks the
 * outcome of a pass. {@code wires} is a list of {@code plan.Events.Wire} (layer index, net id,
 * points); it is rough (gate midpoints) until {@code final} is true.
 *
 * <p>The Python runs the routing in a process of its own (spawned, as the front end may be a GUI
 * with threads) and streams the events through a pipe; cancelling kills that process. Here it is a
 * thread, the events go through a thread-safe queue, and cancelling sets a stop flag the routing
 * looks at every time it reports progress ({@link Parallel.Stopped}).
 */
public final class Session {
  private Session() {}

  /**
   * Body of the routing thread. {@code resume}: the {@code kept} of an earlier result to go on
   * from.
   */
  static void work(
      String dsnPath,
      Settings settings,
      Consumer<Map<String, Object>> events,
      Router.Kept resume,
      Parallel.StopFlag stop) {
    try {
      double start = ProgressEstimate.now();
      Accel.Status status = Accel.check();
      events.accept(
          event(
              "status",
              "compiled",
              status.compiled(),
              "message",
              status.message(),
              "warning",
              status.warning()));
      Design design = Dsn.readDsn(dsnPath);
      Settings.Applied applied = settings.applyRules(design, dsnPath);
      Rules rules = design.board.rules;
      List<String> notes = new ArrayList<>(applied.notes());
      notes.add(
          0,
          "rules: trace "
              + Py.formatG(rules.traceWidth)
              + " mm, clearance "
              + Py.formatG(applied.clearance())
              + " mm, via "
              + Py.formatG(rules.viaDiameter)
              + "/"
              + Py.formatG(rules.viaDrill)
              + " mm; "
              + design.board.layers.size()
              + " layers, "
              + design.board.pads.size()
              + " pads");
      for (String text : notes) {
        events.accept(event("note", "text", text));
      }
      events.accept(event("board", "design", design));
      CostParams params = Settings.costParams(settings, PlanarMap.build(design.board, 0));
      RoutingResult result =
          Router.routeBoard(
              design.board,
              Router.args()
                  .params(params)
                  .options(settings.options())
                  .seed(settings.seed)
                  .drcRounds(settings.drcRounds)
                  .workers(settings.workers != 0 ? settings.workers : null)
                  .events(events::accept)
                  .resume(resume)
                  .stop(stop));
      RoutingResult summary = result.summary();
      events.accept(
          event(
              "done",
              "result",
              summary,
              "design",
              design,
              "seconds",
              ProgressEstimate.now() - start,
              "want",
              new double[] {applied.clearance(), applied.edge()}));
    } catch (Parallel.Stopped stopped) {
      // cancelled: nothing more to say (the Python's process is killed)
    } catch (Throwable error) { // report, never die silently
      if (stop.isSet()) {
        return;
      }
      StringWriter trace = new StringWriter();
      error.printStackTrace(new PrintWriter(trace));
      events.accept(
          event(
              "error",
              "text",
              error.getClass().getSimpleName() + ": " + error.getMessage(),
              "trace",
              trace.toString()));
    }
  }

  /** An event: its type, then key, value, key, value... */
  static Map<String, Object> event(String type, Object... kv) {
    Map<String, Object> e = new LinkedHashMap<>();
    e.put("type", type);
    for (int i = 0; i < kv.length; i += 2) {
      e.put((String) kv[i], kv[i + 1]);
    }
    return e;
  }

  /** One routing run on a background thread. */
  public static final class Job {
    public final String dsnPath;
    public final Settings settings;

    /**
     * {@code RoutingResult.kept} of an earlier run of this board with these rules: go on from it.
     */
    public final Router.Kept resume;

    private final ConcurrentLinkedQueue<Map<String, Object>> events = new ConcurrentLinkedQueue<>();
    private final Parallel.StopFlag stop = Parallel.stopFlag();
    private Thread thread;
    private volatile boolean finished;

    public Job(String dsnPath) {
      this(dsnPath, null, null);
    }

    public Job(String dsnPath, Settings settings) {
      this(dsnPath, settings, null);
    }

    public Job(String dsnPath, Settings settings, Router.Kept resume) {
      this.dsnPath = dsnPath;
      this.settings = settings != null ? settings : new Settings();
      this.resume = resume;
    }

    public synchronized void start() {
      Settings mine = settings.copy();
      thread =
          new Thread(
              () ->
                  work(
                      dsnPath,
                      mine,
                      e -> {
                        if (!stop.isSet()) { // (once cancelled, nothing more arrives)
                          events.add(e);
                        }
                      },
                      resume,
                      stop),
              "weave-routing");
      thread.setDaemon(true);
      thread.start();
    }

    public List<Map<String, Object>> poll() {
      return poll(200);
    }

    /** Events that have arrived since the last call (never blocks). */
    public List<Map<String, Object>> poll(int limit) {
      List<Map<String, Object>> out = new ArrayList<>();
      for (int i = 0; i < limit; i++) {
        Map<String, Object> event = events.poll();
        if (event == null) {
          break;
        }
        Object type = event.get("type");
        if (type.equals("done") || type.equals("error")) {
          finished = true;
        }
        out.add(event);
      }
      Thread t = thread;
      if (out.isEmpty() && !finished && t != null && !t.isAlive() && events.isEmpty()) {
        finished = true;
        out.add(event("error", "text", "the routing thread stopped unexpectedly"));
      }
      return out;
    }

    /**
     * Whether the run is over: its last event ("done" or "error") has been polled, or it was
     * cancelled (the Python's {@code finished} attribute).
     */
    public boolean finished() {
      return finished;
    }

    public boolean running() {
      Thread t = thread;
      return t != null && t.isAlive() && !finished;
    }

    /**
     * Stops the run: the routing ends at its next report of progress (the threads of its raced
     * variants with it). Waits for that a few seconds at most.
     */
    public void cancel() {
      finished = true;
      stop.set();
      Thread t = thread;
      if (t == null || !t.isAlive()) {
        return;
      }
      try {
        t.join(3000);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      if (t.isAlive()) {
        t.interrupt();
      }
      events.clear();
    }

    public Map<String, Object> waitFor() {
      return waitFor(null, null);
    }

    public Map<String, Object> waitFor(Double timeout) {
      return waitFor(timeout, null);
    }

    /**
     * Blocks until the run ends; returns the final ("done" or "error") event, or null if {@code
     * timeout} (seconds) passed first. (The Python's {@code wait}: a name {@code Object} has.)
     */
    public Map<String, Object> waitFor(Double timeout, Consumer<Map<String, Object>> onEvent) {
      double end = timeout == null ? Double.POSITIVE_INFINITY : ProgressEstimate.now() + timeout;
      while (true) {
        for (Map<String, Object> event : poll()) {
          if (onEvent != null) {
            onEvent.accept(event);
          }
          Object type = event.get("type");
          if (type.equals("done") || type.equals("error")) {
            return event;
          }
        }
        if (ProgressEstimate.now() > end) {
          return null;
        }
        try {
          Thread.sleep(50);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return null;
        }
      }
    }
  }
}
