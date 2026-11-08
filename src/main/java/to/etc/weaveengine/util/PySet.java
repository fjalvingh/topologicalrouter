package to.etc.weaveengine.util;

import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * A Python {@code set} of non-negative ints, laid out as CPython 3.13 lays it out
 * (Objects/setobject.c: open addressing, nine linear probes, then perturbed probing; a removed key
 * leaves a dummy that a later key may take; grown to four times its size at three fifths full), so
 * that iterating it gives the Python's order. That order depends on the values, on the order they
 * went in and on what was taken out; where it decides a result (the first of equal minima, the
 * order of a stable sort's equals) the Java must follow it, not sort. The hash of an int is the int
 * itself (for values below 2^61).
 *
 * <p>The operations are those of CPython: {@link #addKey} ({@code set_add_entry}), {@link #remove}
 * ({@code discard}), {@code intersection} with a sequence, {@code update} from a sequence or from
 * another set ({@code set_merge}, which copies or re-inserts the other's table), {@code |}, {@code
 * set(dict)} ({@link #ofDictKeys}), and iteration in table order ({@link #keys}, {@link
 * #iterator}). {@link #copy} keeps the layout, as a forked process has its parent's. As a {@link
 * java.util.Set} it can stand where a set of ints is expected.
 */
public final class PySet extends AbstractSet<Integer> {
  private static final int MINSIZE = 8;
  private static final int LINEAR_PROBES = 9;
  private static final int PERTURB_SHIFT = 5;

  private static final byte EMPTY = 0;
  private static final byte ACTIVE = 1;
  private static final byte DUMMY = 2;

  private long[] table = new long[MINSIZE];
  private byte[] state = new byte[MINSIZE];
  private int mask = MINSIZE - 1;

  /** Active and dummy entries. */
  private int fill;

  /** Active entries. */
  private int used;

  public PySet() {}

  /** {@code set(items)}. */
  public static PySet of(int[] items) {
    PySet s = new PySet();
    s.update(items);
    return s;
  }

  /** {@code set(items)}. */
  public static PySet of(Iterable<Integer> items) {
    PySet s = new PySet();
    s.update(items);
    return s;
  }

  /**
   * {@code set(d)} of a dict's keys ({@code keys} in the dict's order): one resize to twice their
   * number first, then each put in.
   */
  public static PySet ofDictKeys(Collection<Integer> keys) {
    PySet s = new PySet();
    if ((long) (s.fill + keys.size()) * 5 >= (long) s.mask * 3) {
      s.resize((s.used + keys.size()) * 2);
    }
    for (int k : keys) {
      s.addKey(k);
    }
    return s;
  }

  @Override
  public int size() {
    return used;
  }

  @Override
  public boolean isEmpty() {
    return used == 0;
  }

  @Override
  public boolean add(Integer key) {
    return addKey(key);
  }

  /** {@code set_add_entry}. Returns whether the key was not there. */
  public boolean addKey(int key) {
    long hash = key;
    int i = (int) (hash & mask);
    int freeslot = -1;
    long perturb = hash;
    while (true) {
      int entry = i;
      int probes = (i + LINEAR_PROBES <= mask) ? LINEAR_PROBES : 0;
      do {
        byte st = state[entry];
        if (st == EMPTY) {
          if (freeslot >= 0) { // the last dummy on the way: taken, nothing grows
            state[freeslot] = ACTIVE;
            table[freeslot] = key;
            used++;
            return true;
          }
          state[entry] = ACTIVE;
          table[entry] = key;
          fill++;
          used++;
          if ((long) fill * 5 < (long) mask * 3) {
            return true;
          }
          resize(used > 50000 ? used * 2 : used * 4);
          return true;
        }
        if (st == ACTIVE) {
          if (table[entry] == key) {
            return false;
          }
        } else {
          freeslot = entry; // (CPython 3.13 keeps the last dummy it passes, not the first)
        }
        entry++;
      } while (probes-- > 0);
      perturb >>>= PERTURB_SHIFT;
      i = (int) ((i * 5L + 1 + perturb) & mask);
    }
  }

  /** {@code set_table_resize}: the active entries put again, in the order of the old table. */
  private void resize(int minused) {
    int newsize = MINSIZE;
    while (newsize <= minused) {
      newsize <<= 1;
    }
    long[] oldTable = table;
    byte[] oldState = state;
    table = new long[newsize];
    state = new byte[newsize];
    mask = newsize - 1;
    for (int e = 0; e < oldTable.length; e++) {
      if (oldState[e] == ACTIVE) {
        insertClean(oldTable[e]);
      }
    }
    fill = used;
  }

  /** {@code set_insert_clean}. */
  private void insertClean(long key) {
    long perturb = key;
    int i = (int) (key & mask);
    while (true) {
      int entry = i;
      if (state[entry] == EMPTY) {
        state[entry] = ACTIVE;
        table[entry] = key;
        return;
      }
      if (i + LINEAR_PROBES <= mask) {
        for (int j = 0; j < LINEAR_PROBES; j++) {
          entry++;
          if (state[entry] == EMPTY) {
            state[entry] = ACTIVE;
            table[entry] = key;
            return;
          }
        }
      }
      perturb >>>= PERTURB_SHIFT;
      i = (int) ((i * 5L + 1 + perturb) & mask);
    }
  }

  /** Where the key is, or -1 ({@code set_lookkey}: dummies are passed over). */
  private int find(long key) {
    int i = (int) (key & mask);
    long perturb = key;
    while (true) {
      int entry = i;
      int probes = (i + LINEAR_PROBES <= mask) ? LINEAR_PROBES : 0;
      do {
        byte st = state[entry];
        if (st == EMPTY) {
          return -1;
        }
        if (st == ACTIVE && table[entry] == key) {
          return entry;
        }
        entry++;
      } while (probes-- > 0);
      perturb >>>= PERTURB_SHIFT;
      i = (int) ((i * 5L + 1 + perturb) & mask);
    }
  }

  @Override
  public boolean contains(Object o) {
    return o instanceof Integer k && k >= 0 && find(k) >= 0;
  }

  public boolean containsKey(int key) {
    return key >= 0 && find(key) >= 0;
  }

  /** {@code discard}: the entry becomes a dummy. */
  @Override
  public boolean remove(Object o) {
    if (!(o instanceof Integer k) || k < 0) {
      return false;
    }
    int at = find(k);
    if (at < 0) {
      return false;
    }
    state[at] = DUMMY;
    used--;
    return true;
  }

  /**
   * {@code self.intersection(other)} with {@code other} a sequence (not a set): the keys of {@code
   * other} that are in this set, put into a new set in {@code other}'s order.
   */
  public PySet intersection(int[] other) {
    PySet out = new PySet();
    for (int x : other) {
      if (containsKey(x)) {
        out.addKey(x);
      }
    }
    return out;
  }

  /** {@code self.update(items)} with {@code items} a sequence. */
  public void update(Iterable<Integer> items) {
    for (int x : items) {
      addKey(x);
    }
  }

  /** {@code self.update(items)} with {@code items} a sequence. */
  public void update(int[] items) {
    for (int x : items) {
      addKey(x);
    }
  }

  /** {@code self.update(other)} with {@code other} a set: {@code set_merge}. */
  public void update(PySet other) {
    if (other == this || other.used == 0) {
      return;
    }
    // One big resize at the start, rather than incrementally resizing as keys go in.
    if ((long) (fill + other.used) * 5 >= (long) mask * 3) {
      resize((used + other.used) * 2);
    }
    if (fill == 0 && mask == other.mask && other.fill == other.used) {
      // our table is empty, both are the same size and there are no dummies: copy it
      table = other.table.clone();
      state = other.state.clone();
      fill = other.fill;
      used = other.used;
      return;
    }
    if (fill == 0) { // an empty table: set_insert_clean, in the other's order
      fill = other.used;
      used = other.used;
      for (int e = 0; e < other.table.length; e++) {
        if (other.state[e] == ACTIVE) {
          insertClean(other.table[e]);
        }
      }
      return;
    }
    for (int e = 0; e < other.table.length; e++) {
      if (other.state[e] == ACTIVE) {
        addKey((int) other.table[e]);
      }
    }
  }

  /**
   * {@code self | other}: a copy of this ({@code set_copy}, a merge into a new set), then other.
   */
  public PySet or(PySet other) {
    PySet out = new PySet();
    out.update(this);
    out.update(other);
    return out;
  }

  /** An exact copy, laid out as this one (as a fork copies it). */
  public PySet copy() {
    PySet out = new PySet();
    out.table = table.clone();
    out.state = state.clone();
    out.mask = mask;
    out.fill = fill;
    out.used = used;
    return out;
  }

  /** {@code clear()}: empty, as a set made anew. */
  @Override
  public void clear() {
    table = new long[MINSIZE];
    state = new byte[MINSIZE];
    mask = MINSIZE - 1;
    fill = 0;
    used = 0;
  }

  /** The keys in the order the Python iterates them. */
  public int[] keys() {
    int[] out = new int[used];
    int n = 0;
    for (int e = 0; e < table.length; e++) {
      if (state[e] == ACTIVE) {
        out[n++] = (int) table[e];
      }
    }
    return out;
  }

  /** In the order the Python iterates them. (Not to be changed while iterating, as in Python.) */
  @Override
  public Iterator<Integer> iterator() {
    return new Iterator<>() {
      int e = advance(0);
      int last = -1;

      private int advance(int from) {
        while (from < table.length && state[from] != ACTIVE) {
          from++;
        }
        return from;
      }

      @Override
      public boolean hasNext() {
        return e < table.length;
      }

      @Override
      public Integer next() {
        if (e >= table.length) {
          throw new NoSuchElementException();
        }
        last = e;
        int k = (int) table[e];
        e = advance(e + 1);
        return k;
      }

      @Override
      public void remove() {
        if (last < 0 || state[last] != ACTIVE) {
          throw new IllegalStateException();
        }
        state[last] = DUMMY;
        used--;
      }
    };
  }
}
