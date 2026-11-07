package to.etc.weaveengine.util;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * CPython's {@code random.Random}: the Mersenne Twister MT19937 seeded as CPython seeds it from an
 * int, with {@code random()}, {@code uniform()}, {@code randrange()}, {@code choice()}, {@code
 * shuffle()} and {@code sample()} done as CPython does them, so a seed gives the same numbers and
 * the same choices as in Python.
 */
public final class PyRandom {
  private static final int N = 624;
  private static final int M = 397;
  private final int[] mt = new int[N];
  private int mti = N + 1;

  public PyRandom(long seed) {
    seed(BigInteger.valueOf(seed));
  }

  public PyRandom(BigInteger seed) {
    seed(seed);
  }

  /** {@code random.seed(n)} for an int: the absolute value as 32-bit words, least first. */
  public void seed(BigInteger n) {
    n = n.abs();
    List<Integer> key = new ArrayList<>();
    BigInteger mask = BigInteger.valueOf(0xffffffffL);
    if (n.signum() == 0) {
      key.add(0);
    }
    while (n.signum() > 0) {
      key.add(n.and(mask).intValue());
      n = n.shiftRight(32);
    }
    initByArray(key.stream().mapToInt(Integer::intValue).toArray());
  }

  private void initGenrand(int s) {
    mt[0] = s;
    for (mti = 1; mti < N; mti++) {
      mt[mti] = (int) (1812433253L * ((mt[mti - 1] ^ (mt[mti - 1] >>> 30)) & 0xffffffffL) + mti);
    }
  }

  private void initByArray(int[] key) {
    initGenrand(19650218);
    int i = 1;
    int j = 0;
    int k = Math.max(N, key.length);
    for (; k > 0; k--) {
      long prev = mt[i - 1] & 0xffffffffL;
      long v = ((mt[i] & 0xffffffffL) ^ (((prev ^ (prev >>> 30)) * 1664525L) & 0xffffffffL))
          + (key[j] & 0xffffffffL) + j;
      mt[i] = (int) v;
      i++;
      j++;
      if (i >= N) {
        mt[0] = mt[N - 1];
        i = 1;
      }
      if (j >= key.length) {
        j = 0;
      }
    }
    for (k = N - 1; k > 0; k--) {
      long prev = mt[i - 1] & 0xffffffffL;
      long v = ((mt[i] & 0xffffffffL) ^ (((prev ^ (prev >>> 30)) * 1566083941L) & 0xffffffffL)) - i;
      mt[i] = (int) v;
      i++;
      if (i >= N) {
        mt[0] = mt[N - 1];
        i = 1;
      }
    }
    mt[0] = 0x80000000;
  }

  /** One 32-bit output, as an unsigned value in a long. */
  private long genrand() {
    int y;
    if (mti >= N) {
      int kk;
      for (kk = 0; kk < N - M; kk++) {
        y = (mt[kk] & 0x80000000) | (mt[kk + 1] & 0x7fffffff);
        mt[kk] = mt[kk + M] ^ (y >>> 1) ^ ((y & 1) != 0 ? 0x9908b0df : 0);
      }
      for (; kk < N - 1; kk++) {
        y = (mt[kk] & 0x80000000) | (mt[kk + 1] & 0x7fffffff);
        mt[kk] = mt[kk + (M - N)] ^ (y >>> 1) ^ ((y & 1) != 0 ? 0x9908b0df : 0);
      }
      y = (mt[N - 1] & 0x80000000) | (mt[0] & 0x7fffffff);
      mt[N - 1] = mt[M - 1] ^ (y >>> 1) ^ ((y & 1) != 0 ? 0x9908b0df : 0);
      mti = 0;
    }
    y = mt[mti++];
    y ^= (y >>> 11);
    y ^= (y << 7) & 0x9d2c5680;
    y ^= (y << 15) & 0xefc60000;
    y ^= (y >>> 18);
    return y & 0xffffffffL;
  }

  /** {@code random()}: a float in [0, 1) from 53 random bits. */
  public double random() {
    long a = genrand() >>> 5;
    long b = genrand() >>> 6;
    return (a * 67108864.0 + b) * (1.0 / 9007199254740992.0);
  }

  public double uniform(double a, double b) {
    return a + (b - a) * random();
  }

  /** {@code getrandbits(k)}, for k up to 63. */
  public long getrandbits(int k) {
    if (k <= 32) {
      return genrand() >>> (32 - k);
    }
    // CPython fills 32-bit words from the least significant up; the last word is cut to size.
    long r = 0;
    int shift = 0;
    int left = k;
    while (left > 0) {
      long w = genrand();
      if (left < 32) {
        w >>>= (32 - left);
      }
      r |= w << shift;
      shift += 32;
      left -= 32;
    }
    return r;
  }

  /** {@code _randbelow(n)}: an int in [0, n). */
  public int randbelow(int n) {
    if (n <= 0) {
      return 0;
    }
    int k = 32 - Integer.numberOfLeadingZeros(n);
    long r = getrandbits(k);
    while (r >= n) {
      r = getrandbits(k);
    }
    return (int) r;
  }

  public int randrange(int n) {
    if (n <= 0) {
      throw new IllegalArgumentException("empty range for randrange()");
    }
    return randbelow(n);
  }

  public int randrange(int start, int stop) {
    return start + randrange(stop - start);
  }

  public <T> T choice(List<T> seq) {
    if (seq.isEmpty()) {
      throw new IndexOutOfBoundsException("Cannot choose from an empty sequence");
    }
    return seq.get(randbelow(seq.size()));
  }

  public <T> void shuffle(List<T> x) {
    for (int i = x.size() - 1; i > 0; i--) {
      int j = randbelow(i + 1);
      T t = x.get(i);
      x.set(i, x.get(j));
      x.set(j, t);
    }
  }

  public void shuffle(int[] x) {
    for (int i = x.length - 1; i > 0; i--) {
      int j = randbelow(i + 1);
      int t = x[i];
      x[i] = x[j];
      x[j] = t;
    }
  }

  /** {@code sample(population, k)}, with CPython's choice between its two methods. */
  public <T> List<T> sample(List<T> population, int k) {
    int n = population.size();
    if (k < 0 || k > n) {
      throw new IllegalArgumentException("Sample larger than population or is negative");
    }
    List<T> result = new ArrayList<>(k);
    int setsize = 21;
    if (k > 5) {
      setsize += (int) Math.pow(4, Math.ceil(Math.log(k * 3) / Math.log(4)));
    }
    if (n <= setsize) {
      List<T> pool = new ArrayList<>(population);
      for (int i = 0; i < k; i++) {
        int j = randbelow(n - i);
        result.add(pool.get(j));
        pool.set(j, pool.get(n - i - 1));
      }
    } else {
      Set<Integer> selected = new HashSet<>();
      for (int i = 0; i < k; i++) {
        int j = randbelow(n);
        while (selected.contains(j)) {
          j = randbelow(n);
        }
        selected.add(j);
        result.add(population.get(j));
      }
    }
    return result;
  }
}
