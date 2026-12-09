package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Batches and races of work over worker threads ({@link Parallel}). A worker that dies is a worker
 * that throws: the batch does not wait for ever, it raises. No worker can outlive the process
 * (worker threads are its daemons), so there is nothing to test of that.
 */
class ParallelTest {
  static List<Integer> range(int n) {
    List<Integer> out = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      out.add(i);
    }
    return out;
  }

  @Test
  void resultsAreInTheOrderOfTheItemsWhateverTheWorkers() {
    for (Integer workers : new Integer[] {1, 2, 5, null}) {
      List<Integer> out =
          Parallel.run(
              (shared, item) -> {
                try {
                  Thread.sleep((7 - item) % 3); // finishing out of order
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return item * 2;
              },
              null,
              range(8),
              workers,
              2,
              null);
      assertEquals(range(8).stream().map(i -> i * 2).toList(), out);
    }
  }

  @Test
  void eachWorkerHasItsOwnCopy() {
    AtomicInteger copies = new AtomicInteger();
    List<Integer> out =
        Parallel.run(
            (shared, item) -> {
              shared[0] += item; // changes its own copy only
              return item;
            },
            new int[] {0},
            range(8),
            4,
            2,
            s -> {
              copies.incrementAndGet();
              return s.clone();
            });
    assertEquals(range(8), out);
    assertTrue(copies.get() >= 1 && copies.get() <= 4);
  }

  /** A worker that dies (here: throws) does not leave the batch waiting. */
  @Test
  @Timeout(30)
  void aWorkerThatDiesDoesNotLeaveTheBatchWaiting() {
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                Parallel.run(
                    (shared, item) -> {
                      if (item == 3) {
                        throw new IllegalStateException("died");
                      }
                      return item * 2;
                    },
                    null,
                    range(8),
                    2,
                    2,
                    null));
    assertEquals("died", e.getMessage());
  }

  /**
   * With a stop flag, an item that fails ends the run at once: the item before it, still at work,
   * sees the flag and returns, and the failure is passed on without waiting for it to finish.
   */
  @Test
  @Timeout(30)
  void aFailureEndsARunWithAStopFlagAtOnce() {
    Parallel.StopFlag stop = Parallel.stopFlag();
    AtomicInteger stopped = new AtomicInteger();
    long t = System.nanoTime();
    IllegalStateException e =
        assertThrows(
            IllegalStateException.class,
            () ->
                Parallel.run(
                    (shared, item) -> {
                      if (item == 1) {
                        throw new IllegalStateException("died");
                      }
                      // item 0: at work for a minute unless stopped
                      for (int i = 0; i < 12000; i++) {
                        try {
                          stop.check();
                          Thread.sleep(5);
                        } catch (Parallel.Stopped s) {
                          stopped.incrementAndGet();
                          throw s;
                        } catch (InterruptedException ie) {
                          Thread.currentThread().interrupt();
                          return -1;
                        }
                      }
                      return item;
                    },
                    null,
                    range(2),
                    2,
                    1,
                    null,
                    stop));
    assertEquals("died", e.getMessage());
    assertTrue(stop.isSet());
    assertEquals(1, stopped.get()); // (it returned by the flag, inside the time given)
    assertTrue((System.nanoTime() - t) / 1e9 < 20.0);
  }

  /** In order, up to and including the first accepted; whichever finishes first. */
  @Test
  void aRaceStopsAtTheFirstAcceptedInOrder() {
    List<Integer> out =
        Parallel.firstAccepted(
            (shared, item) -> {
              try {
                Thread.sleep(item == 5 ? 0 : 20); // a later one finishes first
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              return item * 2;
            },
            null,
            range(8),
            r -> r == 10 || r == 6,
            2,
            null,
            null);
    assertEquals(List.of(0, 2, 4, 6), out);
  }

  /** The abandoned workers of a race see the flag, and are given time to return on their own. */
  @Test
  @Timeout(30)
  void abandonedWorkersSeeTheStopFlag() throws Exception {
    Parallel.StopFlag stop = Parallel.stopFlag();
    CountDownLatch started = new CountDownLatch(1);
    AtomicInteger stopped = new AtomicInteger();
    List<Integer> out =
        Parallel.firstAccepted(
            (shared, item) -> {
              if (item == 0) {
                try {
                  started.await(10, TimeUnit.SECONDS); // the other one is under way
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
                return 0;
              }
              started.countDown();
              while (true) {
                try {
                  stop.check();
                  Thread.sleep(5);
                } catch (Parallel.Stopped e) {
                  stopped.incrementAndGet();
                  return null;
                } catch (InterruptedException e) {
                  return null;
                }
              }
            },
            null,
            range(2),
            r -> r != null && r == 0,
            2,
            stop,
            null);
    assertEquals(List.of(0), out);
    assertTrue(stop.isSet());
    assertEquals(1, stopped.get()); // it returned on its own, before the race ended
  }

  @Test
  void aStopFlagIsSetWithItsParent() {
    Parallel.StopFlag cancel = Parallel.stopFlag();
    Parallel.StopFlag heat = Parallel.stopFlag(cancel);
    assertTrue(!heat.isSet() && !cancel.isSet());
    heat.set();
    assertTrue(heat.isSet() && !cancel.isSet());
    Parallel.StopFlag other = Parallel.stopFlag(cancel);
    cancel.set();
    assertTrue(other.isSet());
    assertThrows(Parallel.Stopped.class, other::check);
  }

  @Test
  void nestedBatchesRunInTheWorker() {
    List<Boolean> inside =
        Parallel.run(
            (shared, item) ->
                Parallel.run((s, i) -> Parallel.inside(), null, range(3), 3, 2, null).stream()
                    .allMatch(b -> b),
            null,
            range(2),
            2,
            2,
            null);
    assertEquals(List.of(true, true), inside);
  }
}
