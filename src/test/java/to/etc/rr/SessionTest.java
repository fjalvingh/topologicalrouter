package to.etc.rr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import to.etc.rr.bench.Generators;
import to.etc.rr.io.Design;
import to.etc.rr.io.Dsn;
import to.etc.rr.plan.Events;
import to.etc.rr.plan.Options;

/** The settings file, and routing in a {@link Session.Job}. */
class SessionTest {
  @Test
  void settingsRoundTripAndBadFiles(@TempDir Path tmp) throws Exception {
    String path = tmp.resolve("settings.json").toString();
    assertEquals(new Settings(), Settings.load(path)); // no file: the defaults
    Settings custom = new Settings();
    custom.workers = 3;
    custom.margin = 0.02;
    custom.teardrops = false;
    custom.heuristicWeight = 1.5;
    custom.ignoreKeepouts = true;
    custom.save(path);
    assertEquals(custom, Settings.load(path));
    JsonObject data = JsonParser.parseString(Files.readString(Path.of(path))).getAsJsonObject();
    assertEquals(3, data.get("workers").getAsInt());
    assertFalse(data.get("teardrops").getAsBoolean());
    // hand-edited: unknown keys ignored, bad values keep their defaults, the rest is read
    data.add("no_such_setting", new JsonPrimitive(1));
    data.add("margin", new JsonPrimitive("not a number"));
    data.add("seed", new JsonPrimitive(7));
    Files.writeString(Path.of(path), data.toString(), StandardCharsets.UTF_8);
    Settings loaded = Settings.load(path);
    assertEquals(7, loaded.seed);
    assertEquals(new Settings().margin, loaded.margin);
    Files.writeString(Path.of(path), "{ this is not json", StandardCharsets.UTF_8);
    assertEquals(new Settings(), Settings.load(path));
    assertTrue(Settings.defaultPath().endsWith("settings.json"));
    // every setting has a label and a description for the editor
    assertEquals(new HashSet<>(Settings.NAMES), Settings.DESCRIPTIONS.keySet());
    assertEquals(new HashSet<>(Settings.NAMES), new Settings().asMap().keySet());
    // numbers with an "automatic" state are stored as 0 and offered as a switch, never as a magic
    // number
    assertTrue(Settings.DESCRIPTIONS.keySet().containsAll(Settings.AUTOMATIC.keySet()));
    for (String name : Settings.AUTOMATIC.keySet()) {
      assertEquals(0.0, ((Number) new Settings().get(name)).doubleValue());
    }
    for (Settings.Description d : Settings.DESCRIPTIONS.values()) {
      assertFalse(d.description().contains("0 ="));
    }
  }

  /** The file: one setting per line, indented by two, in the order of the settings. */
  @Test
  void settingsAreWrittenOnePerLine(@TempDir Path tmp) throws Exception {
    Settings custom = new Settings();
    custom.workers = 3;
    custom.margin = 0.02;
    custom.teardropMaxWidth = 1e-5;
    String path = custom.save(tmp.resolve("s.json").toString());
    String text = Files.readString(Path.of(path));
    assertTrue(text.startsWith("{\n  \"workers\": 3,\n  \"portfolio\": 0,\n"), text);
    assertTrue(text.contains("\n  \"margin\": 0.02,\n"));
    assertTrue(text.contains("\n  \"heuristic_weight\": 1.0,\n"));
    assertTrue(text.contains("\n  \"teardrop_max_width\": 1.0E-5,\n"));
    assertTrue(text.contains("\n  \"use_vias\": true,\n"));
    assertTrue(text.endsWith("\n  \"teardrop_breathing\": 1.5\n}\n"));
  }

  @Test
  void settingsBecomeRouterArguments() {
    Settings s = new Settings();
    s.portfolio = 2;
    s.refine = false;
    s.teardropMaxWidth = 1.2;
    s.candidates = 3;
    s.heuristicWeight = 1.5;
    s.useVias = false;
    Options options = s.options();
    assertEquals(2, options.portfolio);
    assertFalse(options.refine);
    assertEquals(1.2, options.teardropMaxWidth);
    assertFalse(options.vias);
    assertEquals(
        Map.of("K", 3, "K_reroute", 2, "max_rounds", 100, "h_weight", 1.5), s.costOverrides());
  }

  /**
   * The job gives the router its cost settings by name and no finished parameters: the router then
   * scales them by the pad pitch of the board as routed, as it does for the command line.
   */
  @Test
  void theJobsCostSettingsGoToTheRouterByName() {
    Settings s = new Settings();
    s.candidates = 3;
    s.seed = 5;
    Router.Args a = Session.routerArgs(s);
    assertNull(a.params);
    assertEquals(s.costOverrides(), a.overrides);
    assertEquals(5, a.seed);
    assertEquals(s.drcRounds, a.drcRounds);
    assertNull(a.workers); // (0 in the settings: the machine's)
  }

  @Test
  void jobStreamsEventsAndReturnsAResult(@TempDir Path tmp) throws Exception {
    String dsn = tmp.resolve("board.dsn").toString();
    Dsn.writeDsn(TestBoards.demoBoard(), dsn);
    Settings settings = new Settings();
    settings.portfolio = 2;
    settings.workers = 2;
    Session.Job job = new Session.Job(dsn, settings);
    List<Map<String, Object>> seen = new ArrayList<>();
    job.start();
    Map<String, Object> last = job.waitFor(120.0, seen::add);
    assertNotNull(last);
    assertEquals("done", last.get("type"), () -> String.valueOf(last));
    List<Object> kinds = seen.stream().map(e -> e.get("type")).toList();
    assertEquals("status", kinds.get(0));
    assertTrue(kinds.contains("board") && kinds.contains("progress") && kinds.contains("pass"));
    Map<String, Object> status = seen.get(0);
    assertTrue(status.get("compiled") instanceof Boolean);
    assertFalse(((String) status.get("message")).isEmpty());
    assertEquals(status.get("warning").equals(""), status.get("compiled"));
    Map<String, Object> boardEvent =
        seen.stream().filter(e -> e.get("type").equals("board")).findFirst().orElseThrow();
    assertEquals(6, ((Design) boardEvent.get("design")).board.pads.size());
    List<Map<String, Object>> snaps =
        seen.stream().filter(e -> e.get("type").equals("snapshot")).toList();
    Set<Object> variants = new HashSet<>();
    for (Map<String, Object> e : snaps) {
      variants.add(e.get("variant"));
    }
    assertTrue(variants.containsAll(Set.of(0, -1))); // live from the variants, then the outcome
    Map<String, Object> fin =
        snaps.stream().filter(e -> (Boolean) e.get("final")).reduce((a, b) -> b).orElseThrow();
    assertEquals(3, fin.get("routed"));
    assertEquals(3, fin.get("total"));
    assertEquals(3, ((List<?>) fin.get("wires")).size());
    assertTrue(((List<?>) fin.get("open")).isEmpty());
    Events.Wire wire = (Events.Wire) ((List<?>) fin.get("wires")).get(0);
    assertEquals(0, wire.layer());
    assertTrue(wire.points().size() >= 2);
    RoutingResult result = (RoutingResult) last.get("result");
    assertEquals(3, result.stats.routed);
    assertTrue(result.layers.isEmpty());
    assertEquals(3, result.polylines.size());
    assertFalse(job.running());
  }

  @Test
  void jobCanBeCancelled(@TempDir Path tmp) throws Exception {
    String dsn = tmp.resolve("board.dsn").toString();
    // long enough to still be running
    Dsn.writeDsn(Generators.randomGrid(12, 12, 60, 5, false), dsn);
    Session.Job job = new Session.Job(dsn, new Settings());
    job.start();
    double deadline = ProgressEstimate.now() + 30;
    while (ProgressEstimate.now() < deadline
        && job.poll().stream().noneMatch(e -> e.get("type").equals("progress"))) {
      Thread.sleep(50);
    }
    assertTrue(job.running());
    double t = ProgressEstimate.now();
    job.cancel();
    assertFalse(job.running());
    assertTrue(ProgressEstimate.now() - t < 5);
    assertTrue(job.poll().stream().noneMatch(e -> e.get("type").equals("done")));
  }

  @Test
  void jobReportsABadFileInsteadOfDying(@TempDir Path tmp) throws Exception {
    Path path = tmp.resolve("bad.dsn");
    Files.writeString(path, "(pcb broken (structure))", StandardCharsets.UTF_8);
    Session.Job job = new Session.Job(path.toString());
    job.start();
    Map<String, Object> last = job.waitFor(60.0);
    assertEquals("error", last.get("type"));
    assertTrue(((String) last.get("text")).contains("DSN"), (String) last.get("text"));
  }
}
