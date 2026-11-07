package to.etc.weaveengine.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The values CPython 3.13 gives for the same seeds and calls. */
class PyRandomTest {
  private static List<Integer> range(int n) {
    List<Integer> l = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      l.add(i);
    }
    return l;
  }

  @Test
  void sameAsCPython() {
    PyRandom r = new PyRandom(7);
    assertEquals(0.32383276483316237, r.random());
    assertEquals(0.15084917392450192, r.random());
    assertEquals(0.6509344730398537, r.random());
    assertEquals(74, r.randrange(1000));
    assertEquals(840, r.randrange(1000));
    assertEquals(548, r.randrange(1000));
    List<Integer> l = range(10);
    r.shuffle(l);
    assertEquals(List.of(3, 2, 8, 6, 7, 9, 4, 0, 5, 1), l);
    assertEquals(List.of(4, 15, 5, 35, 27), r.sample(range(50), 5));
    assertEquals(List.of(0, 1, 3), r.sample(range(10), 3));
    assertEquals(0.2612518314634742, r.uniform(-1, 1));
    assertEquals(4, r.choice(range(7)));
    assertEquals(0.5043802970418443, new PyRandom((1L << 40) + 5).random());
  }
}
