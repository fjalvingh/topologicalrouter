package to.etc.rr;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * Parallelism.
 *
 * <p>The workers are threads, so a worker that changes what it is given (the maps, the
 * topological state) must be given its own copy: the {@code copier} of a batch makes one per
 * worker, once, at the start of the batch, a snapshot the worker may change freely. With no copier
 * the workers share {@code shared} and must only read it.
 *
 * <p>Results are put together in the order of the items, so they do not depend on the number of
 * workers or on which finishes first.
 */
public final class Parallel {
  private static final ThreadLocal<Boolean> INSIDE = ThreadLocal.withInitial(() -> false);

  private Parallel() {}

  /**
   * Worker count: RR_WORKERS (environment, or the system property rr.workers) if
   * set, else the machine's cores (at most 12).
   */
  public static int cpuCount() {
    String env = System.getProperty("rr.workers", System.getenv("RR_WORKERS"));
    if (env != null && !env.isBlank()) {
      try {
        return Math.max(1, Integer.parseInt(env.trim()));
      } catch (NumberFormatException ex) {
        throw new IllegalArgumentException(
            "RR_WORKERS (or -Drr.workers) must be a whole number of workers, not '" + env.trim() + "'");
      }
    }
    return Math.max(1, Math.min(12, Runtime.getRuntime().availableProcessors()));
  }

  /** Whether this thread is a worker (no nested pools there). */
  public static boolean inside() {
    return INSIDE.get();
  }

  /** Raised inside a worker whose result is no longer wanted. */
  public static final class Stopped extends RuntimeException {
    public Stopped() {
      super("stopped", null, false, false);
    }
  }

  /** An event the workers of {@link #firstAccepted} share with their parent. */
  public static final class StopFlag {
    private final AtomicBoolean set = new AtomicBoolean();

    /** A flag whose setting sets this one too (a cancel of the whole run), or null. */
    private final StopFlag parent;

    public StopFlag() {
      this(null);
    }

    public StopFlag(StopFlag parent) {
      this.parent = parent;
    }

    public void set() {
      set.set(true);
    }

    public boolean isSet() {
      return set.get() || (parent != null && parent.isSet());
    }

    /** Throws {@link Stopped} once the flag is set. */
    public void check() {
      if (isSet()) {
        throw new Stopped();
      }
    }
  }

  public static StopFlag stopFlag() {
    return new StopFlag();
  }

  /** A flag that is also set while {@code parent} (if not null) is: the run as a whole stopped. */
  public static StopFlag stopFlag(StopFlag parent) {
    return new StopFlag(parent);
  }

  /**
   * Seconds the abandoned workers of a race are given to notice the stop flag and return on their
   * own.
   */
  public static final double GRACE = 6.0;

  private static ExecutorService pool(int workers) {
    AtomicInteger n = new AtomicInteger();
    ThreadFactory tf =
        r -> {
          Thread t =
              new Thread(
                  () -> {
                    INSIDE.set(true);
                    r.run();
                  },
                  "weave-worker-" + n.incrementAndGet());
          t.setDaemon(true);
          return t;
        };
    return Executors.newFixedThreadPool(workers, tf);
  }

  /** {@code [fn(shared, item) for item in items]}, spread over workers. */
  public static <S, I, R> List<R> run(BiFunction<S, I, R> fn, S shared, List<I> items) {
    return run(fn, shared, items, null, 2, null);
  }

  /**
   * {@code [fn(shared, item) for item in items]}, spread over workers. Order is kept, and the
   * result does not depend on the number of workers.
   *
   * @param workers null: {@link #cpuCount()}
   * @param copier makes a worker's own copy of {@code shared} (null: they share it, read-only)
   */
  public static <S, I, R> List<R> run(
      BiFunction<S, I, R> fn, S shared, List<I> items, Integer workers, int minItems, UnaryOperator<S> copier) {
    return run(fn, shared, items, workers, minItems, copier, null);
  }

  /**
   * {@link #run(BiFunction, Object, List, Integer, int, UnaryOperator)}, for work that looks at
   * {@code stop} (null: as that method). Every result is wanted, so with a flag an item that fails
   * ends the call at once, whichever items are still at work (taken in item order its failure would
   * be seen only when the items before it have ended: for a raced variant, hours later). The flag
   * is set then, and the workers get {@link #GRACE} seconds to see it and return before the failure
   * is passed on. Where two items fail, the one that failed first in time is passed on: for callers
   * to whom every failure is the end of the run. A call that succeeds is not changed by this.
   */
  public static <S, I, R> List<R> run(
      BiFunction<S, I, R> fn,
      S shared,
      List<I> items,
      Integer workers,
      int minItems,
      UnaryOperator<S> copier,
      StopFlag stop) {
    items = List.copyOf(items);
    int w = Math.min(workers == null ? cpuCount() : workers, items.size());
    if (w <= 1 || items.size() < minItems || inside()) {
      List<R> out = new ArrayList<>(items.size());
      for (I item : items) {
        out.add(fn.apply(shared, item));
      }
      return out;
    }
    ThreadLocal<S> mine = copier == null ? null : ThreadLocal.withInitial(() -> copier.apply(shared));
    ExecutorService pool = pool(w);
    try {
      ExecutorCompletionService<R> done = new ExecutorCompletionService<>(pool);
      List<Future<R>> futures = new ArrayList<>(items.size());
      for (I item : items) {
        futures.add(done.submit(() -> fn.apply(mine == null ? shared : mine.get(), item)));
      }
      // as they end, so that a failure is seen when it happens
      for (int i = 0; stop != null && i < futures.size(); i++) {
        Future<R> ended;
        try {
          ended = done.take();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException("interrupted while waiting for a worker", e);
        }
        try {
          get(ended);
        } catch (Stopped e) {
          throw e; // (the run was stopped: the others see the same flag)
        } catch (RuntimeException | Error e) {
          stop.set();
          pool.shutdown();
          try {
            pool.awaitTermination((long) (GRACE * 1000), TimeUnit.MILLISECONDS);
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
          }
          throw e;
        }
      }
      List<R> out = new ArrayList<>(items.size());
      for (Future<R> f : futures) {
        out.add(get(f)); // (in item order)
      }
      return out;
    } finally {
      pool.shutdownNow();
    }
  }

  /**
   * Like {@link #run}, but stops at the first item, in order, whose result {@code accept} approves,
   * and returns the results up to and including it (all of them if none is accepted). Later items
   * are abandoned. Because results are taken in item order, what is returned does not depend on
   * which worker happens to finish first.
   *
   * @param stop if given, set once a result is accepted, so the abandoned workers can see it (put
   *     it in {@code shared}) and stop
   */
  public static <S, I, R> List<R> firstAccepted(
      BiFunction<S, I, R> fn,
      S shared,
      List<I> items,
      Predicate<R> accept,
      Integer workers,
      StopFlag stop,
      UnaryOperator<S> copier) {
    items = List.copyOf(items);
    int w = Math.min(workers == null ? cpuCount() : workers, items.size());
    if (w <= 1 || inside()) {
      List<R> out = new ArrayList<>();
      for (I item : items) {
        out.add(fn.apply(shared, item));
        if (accept.test(out.get(out.size() - 1))) {
          break;
        }
      }
      return out;
    }
    ThreadLocal<S> mine = copier == null ? null : ThreadLocal.withInitial(() -> copier.apply(shared));
    ExecutorService pool = pool(w);
    try {
      List<Future<R>> futures = new ArrayList<>(items.size());
      for (I item : items) {
        futures.add(pool.submit(() -> fn.apply(mine == null ? shared : mine.get(), item)));
      }
      List<R> out = new ArrayList<>();
      for (Future<R> f : futures) {
        R r = get(f);
        out.add(r);
        if (accept.test(r)) {
          if (stop != null) {
            // They are given a few seconds to see it and return on their own: a variant left
            // running would only take the cores from what follows.
            stop.set();
            pool.shutdown();
            try {
              pool.awaitTermination((long) (GRACE * 1000), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
          break;
        }
      }
      return out;
    } finally {
      pool.shutdownNow();
    }
  }

  private static <R> R get(Future<R> f) {
    try {
      return f.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while waiting for a worker", e);
    } catch (ExecutionException e) {
      Throwable c = e.getCause();
      if (c instanceof RuntimeException re) {
        throw re;
      }
      if (c instanceof Error err) {
        throw err;
      }
      throw new IllegalStateException(c);
    }
  }
}
