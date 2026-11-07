package to.etc.weaveengine.bench;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.locationtech.jts.geom.LineString;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.util.PyRandom;

/** Synthetic benchmark boards (bench/generators.py, design section 17.2). */
public final class Generators {
  private Generators() {}

  /**
   * Pads on a jittered grid with random 2-pin nets. {@code solvable} only accepts nets whose
   * straight airwires miss every other pad and airwire, so a crossing-free routing exists by
   * construction.
   */
  public static Board randomGrid(int nx, int ny, double pitch, int nets, long seed, boolean solvable, Rules rules) {
    PyRandom rng = new PyRandom(seed);
    rules = rules == null ? new Rules(0.2, 0.2) : rules;
    double margin = pitch;
    Board board = Board.rectangle((nx - 1) * pitch + 2 * margin, (ny - 1) * pitch + 2 * margin, rules, null);
    double radius = pitch * 0.22;
    Map<Integer, double[]> centres = new LinkedHashMap<>();
    for (int i = 0; i < nx; i++) {
      for (int j = 0; j < ny; j++) {
        int pid = i * ny + j;
        double x = margin + i * pitch + rng.uniform(-0.1, 0.1) * pitch;
        double y = margin + j * pitch + rng.uniform(-0.1, 0.1) * pitch;
        centres.put(pid, new double[] {x, y});
      }
    }
    List<Integer> free = new ArrayList<>(centres.keySet());
    rng.shuffle(free);
    Map<Integer, Integer> assigned = new LinkedHashMap<>();
    List<LineString> segments = new ArrayList<>();
    double keepOff = radius + rules.inflation() + rules.pitch();
    int attempts = 0;
    while (segments.size() < nets && free.size() >= 2 && attempts < 50 * nets) {
      attempts++;
      List<Integer> ab = rng.sample(free, 2);
      int a = ab.get(0);
      int b = ab.get(1);
      LineString seg = Geo.line(centres.get(a), centres.get(b));
      if (solvable) {
        boolean bad = false;
        for (LineString s : segments) {
          if (seg.distance(s) < 2 * rules.pitch()) {
            bad = true;
            break;
          }
        }
        if (bad) {
          continue;
        }
        for (var e : centres.entrySet()) {
          int p = e.getKey();
          if (p != a && p != b && seg.distance(Geo.line(e.getValue(), e.getValue())) < keepOff) {
            bad = true;
            break;
          }
        }
        if (bad) {
          continue;
        }
      }
      int net = segments.size();
      assigned.put(a, net);
      assigned.put(b, net);
      segments.add(seg);
      free.remove(Integer.valueOf(a));
      free.remove(Integer.valueOf(b));
    }
    for (var e : centres.entrySet()) {
      board.pads.add(Pad.circle(e.getKey(), e.getValue()[0], e.getValue()[1], radius, assigned.getOrDefault(e.getKey(), -1)));
    }
    return board;
  }

  public static Board randomGrid(int nx, int ny, int nets, long seed, boolean solvable) {
    return randomGrid(nx, ny, 2.54, nets, seed, solvable, null);
  }

  /** Dense n x n pad array; every pad must reach its own pad on the periphery. */
  public static Board escape(int n, double pitch, long seed, Rules rules) {
    PyRandom rng = new PyRandom(seed);
    rules = rules == null ? new Rules(0.2, 0.2) : rules;
    int count = n * n;
    int perSide = -Math.floorDiv(-count, 4);
    double side = Math.max((n + 5) * pitch, (perSide + 2) * pitch * 0.7);
    Board board = Board.rectangle(side, side, rules, null);
    double radius = pitch * 0.2;
    double origin = (side - (n - 1) * pitch) / 2.0;
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        board.pads.add(Pad.circle(i * n + j, origin + i * pitch, origin + j * pitch, radius, i * n + j));
      }
    }
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      order.add(i);
    }
    rng.shuffle(order);
    double inset = pitch * 0.9;
    for (int idx = 0; idx < order.size(); idx++) {
      int net = order.get(idx);
      int edge = idx / perSide;
      int k = idx % perSide;
      double along = inset + (k + 0.5) * (side - 2 * inset) / perSide;
      double[][] xy = {{along, inset}, {side - inset, along}, {side - along, side - inset}, {inset, side - along}};
      board.pads.add(Pad.rect(count + idx, xy[edge][0], xy[edge][1], radius * 2, radius * 2, net));
    }
    return board;
  }

  public static Board escape(int n, long seed) {
    return escape(n, 2.0, seed, null);
  }

  /** Classic channel: a top row and a bottom row of pins joined by a random permutation. */
  public static Board channel(int n, double pitch, double height, long seed, Rules rules) {
    PyRandom rng = new PyRandom(seed);
    rules = rules == null ? new Rules(0.2, 0.2) : rules;
    Board board = Board.rectangle((n + 3) * pitch, height + 4 * pitch, rules, null);
    List<Integer> perm = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      perm.add(i);
    }
    rng.shuffle(perm);
    double radius = pitch * 0.2;
    for (int i = 0; i < n; i++) {
      board.pads.add(Pad.circle(i, (i + 2) * pitch, 2 * pitch, radius, i));
      board.pads.add(Pad.circle(n + i, (i + 2) * pitch, 2 * pitch + height, radius, perm.get(i)));
    }
    return board;
  }

  public static Board channel(int n, long seed) {
    return channel(n, 2.0, 8.0, seed, null);
  }

  /**
   * Two rows of front-only (surface-mount) pads joined by a random permutation, with a second layer
   * available: crossings have to be resolved with vias.
   */
  public static Board smdTwoLayer(int n, double pitch, long seed, Rules rules) {
    PyRandom rng = new PyRandom(seed);
    rules = rules == null ? new Rules(0.2, 0.2) : rules;
    Board board = Board.rectangle((n + 3) * pitch, 8 * pitch, rules, List.of("F.Cu", "B.Cu"));
    List<Integer> perm = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      perm.add(i);
    }
    rng.shuffle(perm);
    Set<Integer> front = Set.of(0);
    for (int i = 0; i < n; i++) {
      board.pads.add(Pad.rect(i, (i + 2) * pitch, 2 * pitch, pitch * 0.5, pitch * 0.4, i, 0.0, "", front));
      board.pads.add(Pad.rect(n + i, (i + 2) * pitch, 6 * pitch, pitch * 0.5, pitch * 0.4, perm.get(i), 0.0, "", front));
    }
    // A wall on the front layer between the rows.
    board.addKeepout(
        List.of(
            new double[] {0, 3.9 * pitch},
            new double[] {(n + 3) * pitch, 3.9 * pitch},
            new double[] {(n + 3) * pitch, 4.1 * pitch},
            new double[] {0, 4.1 * pitch}),
        front);
    return board;
  }

  public static Board smdTwoLayer(int n, long seed) {
    return smdTwoLayer(n, 2.0, seed, null);
  }

  /** The synthetic suite (without the real boards: those need the DSN reader, {@link #realBoards}). */
  public static Map<String, Board> syntheticSuite() {
    Map<String, Board> s = new LinkedHashMap<>();
    s.put("grid_6x6_solvable", randomGrid(6, 6, 10, 1, true));
    s.put("grid_8x8_solvable", randomGrid(8, 8, 16, 2, true));
    s.put("grid_6x6_random", randomGrid(6, 6, 8, 3, false));
    s.put("grid_8x8_random", randomGrid(8, 8, 14, 4, false));
    s.put("grid_10x10_random", randomGrid(10, 10, 20, 5, false));
    s.put("escape_4x4", escape(4, 6));
    s.put("escape_5x5", escape(5, 7));
    s.put("channel_6", channel(6, 8));
    s.put("channel_10", channel(10, 9));
    s.put("smd_two_layer_6", smdTwoLayer(6, 10));
    return s;
  }

  /** The files of the real boards of the suite, where present. */
  public static Map<String, Path> realBoardFiles(Path root) {
    Map<String, Path> out = new LinkedHashMap<>();
    String[][] files = {{"word_of_ram (KiCad, 2 layers)", "Word of RAM.dsn"}, {"alu (KiCad, 2 layers)", "ALU.dsn"}};
    for (String[] f : files) {
      Path p = root.resolve("boards").resolve(f[1]);
      if (Files.exists(p)) {
        out.put(f[0], p);
      }
    }
    return out;
  }
}
