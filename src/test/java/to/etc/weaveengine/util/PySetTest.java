package to.etc.weaveengine.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * {@link PySet} iterates as CPython's set does: 120 random sets of ints from tools/dump_sets.py
 * (built from a list, intersected with one or more lists, made in a comprehension), in the Python's
 * order.
 */
class PySetTest {
  static int[] ints(JsonArray a) {
    int[] out = new int[a.size()];
    for (int i = 0; i < out.length; i++) {
      out[i] = a.get(i).getAsInt();
    }
    return out;
  }

  @Test
  void theOrderIsThePythons() throws Exception {
    JsonArray cases =
        JsonParser.parseString(Files.readString(Path.of("src/test/resources/parity/pyset.json")))
            .getAsJsonArray();
    for (JsonElement c : cases) {
      JsonObject o = c.getAsJsonObject();
      JsonArray lists = o.getAsJsonArray("lists");
      int[] first = ints(lists.get(0).getAsJsonArray());
      assertArrayEquals(ints(o.getAsJsonArray("set")), PySet.of(first).keys());
      PySet shared = PySet.of(first);
      PySet union = new PySet();
      for (int x : first) {
        union.add(x);
      }
      for (int i = 1; i < lists.size(); i++) {
        int[] other = ints(lists.get(i).getAsJsonArray());
        shared = shared.intersection(other);
        for (int x : other) {
          union.add(x);
        }
      }
      if (lists.size() > 1) { // (with nothing to intersect with, the Python copies the set anew)
        assertArrayEquals(ints(o.getAsJsonArray("intersection")), shared.keys());
      }
      assertArrayEquals(ints(o.getAsJsonArray("union")), union.keys());
      // a | b, updated from lists, merged into a set made anew and into one with keys
      JsonArray want = o.getAsJsonArray("or_update");
      int[] last = ints(lists.get(lists.size() - 1).getAsJsonArray());
      PySet a = PySet.of(first).or(PySet.of(last));
      for (int i = 1; i < lists.size(); i++) {
        a.update(ints(lists.get(i).getAsJsonArray()));
      }
      PySet moved = new PySet();
      moved.update(a);
      assertArrayEquals(ints(want.get(0).getAsJsonArray()), a.keys());
      assertArrayEquals(ints(want.get(1).getAsJsonArray()), moved.keys());
      int[] back = new int[first.length];
      for (int i = 0; i < first.length; i++) {
        back[i] = first[first.length - 1 - i];
      }
      moved.update(back);
      moved.update(
          PySet.of(java.util.Arrays.copyOf(last, Math.min(3, last.length)))
              .or(PySet.of(java.util.Arrays.copyOf(first, Math.min(7, first.length)))));
      assertArrayEquals(ints(want.get(2).getAsJsonArray()), moved.keys());
      assertArrayEquals(moved.keys(), moved.copy().keys());
      // set(dict), keys taken out and put back
      JsonObject churn = o.getAsJsonObject("churn");
      java.util.List<Integer> ids = new java.util.ArrayList<>();
      for (int i = 1; i <= churn.get("n").getAsInt(); i++) {
        ids.add(i);
      }
      PySet s = PySet.ofDictKeys(ids);
      JsonArray ops = churn.getAsJsonArray("ops");
      JsonArray seen = churn.getAsJsonArray("seen");
      for (int k = 0; k < ops.size(); k++) {
        int op = ops.get(k).getAsInt();
        if (op < 0) {
          s.remove(-op);
        } else {
          s.add(op);
        }
        if (k % 50 == 49) {
          assertArrayEquals(ints(seen.get(k / 50).getAsJsonArray()), s.keys());
          java.util.List<Integer> it = new java.util.ArrayList<>(s);
          assertArrayEquals(s.keys(), it.stream().mapToInt(Integer::intValue).toArray());
        }
      }
    }
  }
}
