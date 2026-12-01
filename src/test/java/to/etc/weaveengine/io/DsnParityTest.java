package to.etc.weaveengine.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Pour;
import to.etc.weaveengine.board.Rules;

/**
 * The Java {@link Dsn#readDsn} against the Python's {@code read_dsn}, for every board in {@code
 * boards/}: the Python's result is dumped by {@code tools/dump_board.py} into {@code
 * src/test/resources/parity/<board>.board.json}. Areas must agree to 1e-9 (relative), everything
 * else exactly: pads and obstacles one by one, in order.
 */
class DsnParityTest {
  static Stream<String> boards() throws Exception {
    try (Stream<Path> files = Files.list(Path.of("boards"))) {
      return files
          .map(p -> p.getFileName().toString())
          .filter(n -> n.endsWith(".dsn"))
          .map(n -> n.substring(0, n.length() - 4))
          .sorted()
          .toList()
          .stream();
    }
  }

  private final List<String> diffs = new ArrayList<>();

  private void same(String what, Object want, Object got) {
    if (!java.util.Objects.equals(want, got)) {
      diffs.add(what + ": python " + want + ", java " + got);
    }
  }

  private void area(String what, double want, double got) {
    if (Math.abs(want - got) > 1e-9 * Math.max(1.0, Math.abs(want))) {
      diffs.add(what + ": python " + want + ", java " + got);
    }
  }

  private static Double num(JsonElement e) {
    return e == null || e.isJsonNull() ? null : e.getAsDouble();
  }

  private static List<Integer> layers(JsonElement e) {
    if (e == null || e.isJsonNull()) {
      return null;
    }
    List<Integer> out = new ArrayList<>();
    for (JsonElement x : e.getAsJsonArray()) {
      out.add(x.getAsInt());
    }
    return out;
  }

  private static List<Integer> layers(java.util.Set<Integer> s) {
    return s == null ? null : new ArrayList<>(new TreeSet<>(s));
  }

  @ParameterizedTest
  @MethodSource("boards")
  void readsAsThePythonDoes(String name) throws Exception {
    JsonObject want =
        JsonParser.parseString(
                Files.readString(
                    Path.of("src/test/resources/parity", name + ".board.json"),
                    StandardCharsets.UTF_8))
            .getAsJsonObject();
    // (as the Python reads it: no arcs held, a round shape's corner on each axis)
    Design design = Dsn.readDsn(Path.of("boards", name + ".dsn").toString(), null, false, false);
    Board board = design.board;
    Rules rules = board.rules;

    same("name", want.get("name").getAsString(), design.name);
    same("unit", want.get("unit").getAsString(), design.unit);
    same("resolution", want.get("resolution").getAsInt(), design.resolution);
    same("via_padstack", want.get("via_padstack").getAsString(), design.viaPadstack);
    Map<String, String> defaulted = new java.util.LinkedHashMap<>();
    for (Map.Entry<String, JsonElement> e : want.getAsJsonObject("defaulted").entrySet()) {
      defaulted.put(e.getKey(), e.getValue().getAsString());
    }
    same("defaulted", defaulted, design.defaulted);
    same("dropped_wiring", want.get("dropped_wiring").getAsString(), design.droppedWiring);
    same("kicad", want.get("kicad").getAsString(), design.kicad);
    same("placements", want.get("placements").getAsInt(), design.placements.size());
    List<String> wantLayers = new ArrayList<>();
    want.getAsJsonArray("layers").forEach(x -> wantLayers.add(x.getAsString()));
    same("layers", wantLayers, board.layers);
    List<String> wantNets = new ArrayList<>();
    want.getAsJsonArray("net_names")
        .forEach(
            x ->
                wantNets.add(
                    x.getAsJsonArray().get(0).getAsInt()
                        + "="
                        + x.getAsJsonArray().get(1).getAsString()));
    List<String> gotNets = new ArrayList<>();
    board.netNames.forEach((k, v) -> gotNets.add(k + "=" + v));
    same("net_names", wantNets, gotNets);
    same(
        "plane_nets",
        layers(want.get("plane_nets")),
        new ArrayList<>(new TreeSet<>(board.planeNets)));
    same("components", want.get("components").getAsInt(), board.components.size());

    JsonObject r = want.getAsJsonObject("rules");
    same("trace_width", num(r.get("trace_width")), rules.traceWidth);
    // (the Python's one clearance is the largest of the classes')
    same("clearance", num(r.get("clearance")), rules.widestClearance());
    same("edge_clearance", num(r.get("edge_clearance")), rules.edgeClearance);
    List<String> wantWidths = new ArrayList<>();
    r.getAsJsonArray("net_width")
        .forEach(
            x ->
                wantWidths.add(
                    x.getAsJsonArray().get(0).getAsInt()
                        + "="
                        + x.getAsJsonArray().get(1).getAsDouble()));
    List<String> gotWidths = new ArrayList<>();
    rules.netWidth.forEach((k, v) -> gotWidths.add(k + "=" + v));
    same("net_width", wantWidths, gotWidths);
    same("via_diameter", num(r.get("via_diameter")), rules.viaDiameter);
    same("via_drill", num(r.get("via_drill")), rules.viaDrill);
    same("via_clearance", num(r.get("via_clearance")), rules.viaClearance);
    same("margin", num(r.get("margin")), rules.margin);
    same("min_width", num(r.get("min_width")), rules.minWidth);

    JsonObject outline = want.getAsJsonObject("outline");
    area("outline area", outline.get("area").getAsDouble(), board.outline.getArea());
    same("outline vertices", outline.get("vertices").getAsInt(), board.outline.getNumPoints());
    same(
        "outline interiors",
        outline.get("interiors").getAsInt(),
        board.outline.getNumInteriorRing());

    JsonArray pads = want.getAsJsonArray("pads");
    same("pad count", pads.size(), board.pads.size());
    for (int i = 0; i < Math.min(pads.size(), board.pads.size()); i++) {
      JsonObject w = pads.get(i).getAsJsonObject();
      Pad p = board.pads.get(i);
      String at = "pad " + i + " ";
      same(at + "id", w.get("id").getAsInt(), p.padId);
      same(at + "net", w.get("net").getAsInt(), p.netId);
      same(at + "name", w.get("name").getAsString(), p.name);
      same(at + "layers", layers(w.get("layers")), layers(p.layers));
      same(at + "radius", num(w.get("radius")), p.radius);
      same(at + "is_via", w.get("is_via").getAsBoolean(), p.isVia);
      same(at + "clearance", num(w.get("clearance")), p.clearance);
      JsonArray c = w.getAsJsonArray("centre");
      same(at + "centre x", c.get(0).getAsDouble(), p.centre()[0]);
      same(at + "centre y", c.get(1).getAsDouble(), p.centre()[1]);
      area(at + "area", w.get("area").getAsDouble(), p.shape.getArea());
      same(at + "vertices", w.get("vertices").getAsInt(), p.shape.getNumPoints());
    }
    JsonArray obstacles = want.getAsJsonArray("obstacles");
    same("obstacle count", obstacles.size(), board.obstacles.size());
    for (int i = 0; i < Math.min(obstacles.size(), board.obstacles.size()); i++) {
      JsonObject w = obstacles.get(i).getAsJsonObject();
      Obstacle o = board.obstacles.get(i);
      String at = "obstacle " + i + " ";
      same(at + "net", w.get("net").getAsInt(), o.netId);
      same(at + "layers", layers(w.get("layers")), layers(o.layers));
      same(at + "clearance", num(w.get("clearance")), o.clearance);
      same(at + "copper", w.get("copper").getAsBoolean(), o.copper);
      area(at + "area", w.get("area").getAsDouble(), o.shape.getArea());
      same(at + "vertices", w.get("vertices").getAsInt(), o.shape.getNumPoints());
    }
    JsonArray pours = want.getAsJsonArray("pours");
    same("pour count", pours.size(), board.pours.size());
    for (int i = 0; i < Math.min(pours.size(), board.pours.size()); i++) {
      JsonArray w = pours.get(i).getAsJsonArray();
      Pour p = board.pours.get(i);
      same("pour " + i + " net", w.get(0).getAsInt(), p.net());
      same("pour " + i + " layer", w.get(1).getAsInt(), p.layer());
      area("pour " + i + " area", w.get(2).getAsDouble(), p.outline().getArea());
    }
    String report =
        diffs.size()
            + " differences"
            + (diffs.isEmpty()
                ? ""
                : ":\n  " + String.join("\n  ", diffs.subList(0, Math.min(40, diffs.size()))));
    assertTrue(diffs.isEmpty(), name + ": " + report);
    assertEquals(pads.size(), board.pads.size());
  }
}
