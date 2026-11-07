package to.etc.weaveengine.io;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import to.etc.weaveengine.board.Board;

/**
 * A parsed DSN: the routable board plus what the SES writer needs (io/dsn.py ``Design``).
 *
 * <p>The maps keep the order the Python's dicts do (insertion order).
 */
public final class Design {
  public String name;
  public Board board;
  public String unit = "um";
  public int resolution = 10;
  public Map<String, Integer> netIds = new LinkedHashMap<>();

  /** Image, ref, x, y, side, rot (file units). */
  public List<Placement> placements = new ArrayList<>();

  public String viaPadstack = "";

  /** Raw shape descriptors of the via padstack (s-expressions, see {@link Dsn}). */
  public List<List<Object>> viaShapes = new ArrayList<>();

  /** Rule the DSN did not give -> what is used instead. */
  public Map<String, String> defaulted = new LinkedHashMap<>();

  /** What was done with routing already in the file. */
  public String droppedWiring = "";

  /** What was taken from the KiCad board and project beside the DSN. */
  public String kicad = "";

  /** One {@code (place ...)} of the placement section, in file units. */
  public record Placement(
      String image, String ref, double x, double y, String side, double rot) {}

  public Design(String name, Board board, String unit, int resolution) {
    this.name = name;
    this.board = board;
    this.unit = unit;
    this.resolution = resolution;
  }

  /** Net id -> name (the inverse of {@link #netIds}, in its order). */
  public Map<Integer, String> netNames() {
    Map<Integer, String> out = new LinkedHashMap<>();
    for (Map.Entry<String, Integer> e : netIds.entrySet()) {
      out.put(e.getValue(), e.getKey());
    }
    return out;
  }
}
