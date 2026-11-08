package to.etc.weaveengine.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A seeded random number generator with the few draws the router and the benchmark boards need.
 * {@link Random}'s algorithm is specified by the language, so a seed gives the same sequence on
 * every JVM, which is what the router's determinism rests on (the same input and settings give the
 * same routing).
 */
public final class Rng extends Random {
  private static final long serialVersionUID = 1L;

  public Rng(long seed) {
    super(seed);
  }

  /** A double in [0, 1). */
  public double random() {
    return nextDouble();
  }

  /** A double in [a, b). */
  public double uniform(double a, double b) {
    return a + (b - a) * nextDouble();
  }

  /** An int in [0, n). */
  public int randrange(int n) {
    return nextInt(n);
  }

  /** An int in [start, stop). */
  public int randrange(int start, int stop) {
    return start + nextInt(stop - start);
  }

  /** One element of {@code seq}. */
  public <T> T choice(List<T> seq) {
    return seq.get(nextInt(seq.size()));
  }

  /** Shuffles {@code x} in place. */
  public <T> void shuffle(List<T> x) {
    Collections.shuffle(x, this);
  }

  /** Shuffles {@code x} in place. */
  public void shuffle(int[] x) {
    for (int i = x.length - 1; i > 0; i--) {
      int j = nextInt(i + 1);
      int t = x[i];
      x[i] = x[j];
      x[j] = t;
    }
  }

  /** {@code k} distinct elements of {@code population}, in random order. */
  public <T> List<T> sample(List<T> population, int k) {
    if (k > population.size()) {
      throw new IllegalArgumentException("sample larger than population");
    }
    List<T> copy = new ArrayList<>(population);
    Collections.shuffle(copy, this);
    return new ArrayList<>(copy.subList(0, k));
  }
}
