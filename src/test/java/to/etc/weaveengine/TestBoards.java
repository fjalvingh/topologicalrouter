package to.etc.weaveengine;

import java.util.List;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.util.PyRandom;

/** The boards of tests/conftest.py. */
public final class TestBoards {
  private TestBoards() {}

  /** n x n jittered pads, each on its own net id (tests pick the pairs). */
  public static Board gridBoard(int n, double pitch, long seed, double radius) {
    PyRandom rng = new PyRandom(seed);
    Board board = Board.rectangle(n * pitch, n * pitch, new Rules(0.3, 0.3), null);
    for (int i = 0; i < n; i++) {
      for (int j = 0; j < n; j++) {
        double x = pitch / 2 + pitch * i + rng.uniform(-1, 1);
        double y = pitch / 2 + pitch * j + rng.uniform(-1, 1);
        board.pads.add(Pad.circle(i * n + j, x, y, radius, i * n + j));
      }
    }
    return board;
  }

  public static Board gridBoard() {
    return gridBoard(5, 10.0, 1, 1.0);
  }

  public static Board demoBoard() {
    Rules rules = new Rules(1.0, 0.8);
    Board board = Board.rectangle(100.0, 60.0, rules, null);
    int[][] pads = {{101, 10, 50, 1}, {102, 90, 10, 1}, {201, 10, 10, 2}, {202, 90, 50, 2}, {301, 10, 30, 3}, {302, 90, 30, 3}};
    for (int[] p : pads) {
      board.pads.add(Pad.circle(p[0], p[1], p[2], 1.5, p[3]));
    }
    board.addKeepout(List.of(new double[] {40, 20}, new double[] {60, 20}, new double[] {60, 40}, new double[] {40, 40}), null);
    return board;
  }
}
