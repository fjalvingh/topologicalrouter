package to.etc.rr.util;

import java.util.Arrays;

/** A growable list of ints, for where a list is hot: a gate's wire order. */
public final class IntList {
  private int[] a;
  private int n;

  public IntList() {
    a = new int[4];
  }

  public IntList(int capacity) {
    a = new int[Math.max(1, capacity)];
  }

  public IntList(IntList other) {
    a = Arrays.copyOf(other.a, Math.max(1, other.n));
    n = other.n;
  }

  public static IntList of(int... values) {
    IntList l = new IntList(values.length);
    for (int v : values) {
      l.add(v);
    }
    return l;
  }

  public int size() {
    return n;
  }

  public boolean isEmpty() {
    return n == 0;
  }

  public int get(int i) {
    if (i < 0 || i >= n) {
      throw new IndexOutOfBoundsException(i + " of " + n);
    }
    return a[i];
  }

  /** As {@link #get}, and a negative index counts from the end: at(-1) is the last. */
  public int at(int i) {
    return get(i < 0 ? n + i : i);
  }

  public void set(int i, int v) {
    if (i < 0 || i >= n) {
      throw new IndexOutOfBoundsException(i + " of " + n);
    }
    a[i] = v;
  }

  public void add(int v) {
    if (n == a.length) {
      a = Arrays.copyOf(a, a.length * 2);
    }
    a[n++] = v;
  }

  /** Puts v in at index i, moving what follows up (i is clamped to 0..size). */
  public void insert(int i, int v) {
    i = Math.max(0, Math.min(i, n));
    if (n == a.length) {
      a = Arrays.copyOf(a, a.length * 2);
    }
    System.arraycopy(a, i, a, i + 1, n - i);
    a[i] = v;
    n++;
  }

  public int removeAt(int i) {
    int v = get(i);
    System.arraycopy(a, i + 1, a, i, n - i - 1);
    n--;
    return v;
  }

  /** The first index of v, or -1. */
  public int indexOf(int v) {
    for (int i = 0; i < n; i++) {
      if (a[i] == v) {
        return i;
      }
    }
    return -1;
  }

  /** {@code list.index(v)}: the first index of v; it must be there. */
  public int index(int v) {
    int i = indexOf(v);
    if (i < 0) {
      throw new IllegalArgumentException(v + " is not in list");
    }
    return i;
  }

  public boolean contains(int v) {
    return indexOf(v) >= 0;
  }

  public void clear() {
    n = 0;
  }

  public int[] toArray() {
    return Arrays.copyOf(a, n);
  }

  @Override
  public boolean equals(Object o) {
    if (!(o instanceof IntList l) || l.n != n) {
      return false;
    }
    return Arrays.equals(a, 0, n, l.a, 0, n);
  }

  @Override
  public int hashCode() {
    int h = 1;
    for (int i = 0; i < n; i++) {
      h = 31 * h + a[i];
    }
    return h;
  }

  @Override
  public String toString() {
    return Arrays.toString(toArray());
  }
}
