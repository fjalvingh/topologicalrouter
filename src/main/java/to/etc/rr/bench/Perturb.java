package to.etc.rr.bench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Perturbed runs of the bench boards, in parallel, summarised as the design document measures: per
 * board the median and range over small changes of the margin, the search weighting and the price
 * growth, never one run. And the comparison of two such sets (A/B), copper compared only where
 * completion is equal.
 *
 * <pre>
 * ./gradlew perturb --args='[--boards ALU,blinkSP1] [--runs base,m0.015 | --margin M] [--jobs N] [--threads T]
 *     [--heap 4g] [--timeout S] [--out DIR] [--race-all] [-- extra command-line arguments]'
 *   (-Dwe.* given to Gradle go on to every run; --timeout S stops a run after S seconds, default never)
 * ./gradlew perturb --args='--compare DIR_A DIR_B'
 * </pre>
 *
 * <p>Each run is a child JVM running {@link DumpRoute} (its dump, SES and printed output are kept in
 * the output directory), {@code --threads} threads each (default 4: the variants race in heats of
 * four) and {@code --portfolio 8}, so a run routes as on an ordinary machine with 8 workers whatever
 * the threads (the result does not depend on them, section 22). As many runs at once as the cores
 * and the free memory allow. Copper, vias and completion do not depend on how many run together;
 * wall times do (shared memory bandwidth), so compare those only between sets made the same way.
 */
public final class Perturb {
  private Perturb() {}

  /** One perturbation: a margin (mm), a search weighting and a price growth. */
  record Perturbation(String name, double margin, double hWeight, double presGrowth) {}

  /** The plain settings: what the command line routes with. */
  static final double MARGIN = 0.001;

  static final double H_WEIGHT = 1.0;
  static final double PRES_GROWTH = 1.5;

  /**
   * The default set ({@link #around} the plain margin): the plain run, and small changes of each of
   * the three, one at a time. The margins differ by a tenth of a micrometre: no change to the problem, only to where ties fall, which is what decides how a pass
   * ends.
   */
  static final List<Perturbation> RUNS = around(MARGIN);

  /** One run to make. */
  record Job(Path dsn, String board, Perturbation p) {
    String id() {
      return board + " " + p.name;
    }

    String file() {
      return (board + "__" + p.name).replace(' ', '_');
    }
  }

  /** What a run gave (the small part of its dump), as written to summary.json. */
  static final class Row {
    String board;
    String run;
    String status;
    int connections;
    int routed;
    int vias;
    int fanout;
    double copper;
    int violations;
    boolean ok;
    double wall;
    double heapPeakMb;
    List<Map<String, Object>> race = List.of();
  }

  public static void main(String[] argv) throws Exception {
    List<String> a = new ArrayList<>(Arrays.asList(argv));
    if (!a.isEmpty() && a.get(0).equals("--compare")) {
      if (a.size() != 3) {
        throw new IllegalArgumentException("--compare DIR_A DIR_B");
      }
      System.out.print(compare(Path.of(a.get(1)), Path.of(a.get(2))));
      return;
    }
    Path boardsDir = Path.of("boards");
    Set<String> boards = null;
    List<Perturbation> runs = RUNS;
    int threads = 4;
    Integer jobs = null;
    String heap = "4g";
    long timeout = 0; // (none: a run that takes longer is never stopped, unless --timeout says so)
    boolean raceAll = false;
    Path out = null;
    List<String> extra = new ArrayList<>();
    for (int i = 0; i < a.size(); i++) {
      String s = a.get(i);
      switch (s) {
        case "--boards" -> boards = new LinkedHashSet<>(List.of(a.get(++i).split(",")));
        case "--boards-dir" -> boardsDir = Path.of(a.get(++i));
        case "--runs" -> runs = select(a.get(++i));
        case "--margin" -> runs = around(Double.parseDouble(a.get(++i)));
        case "--threads" -> threads = Integer.parseInt(a.get(++i));
        case "--jobs" -> jobs = Integer.parseInt(a.get(++i));
        case "--heap" -> heap = a.get(++i);
        case "--timeout" -> timeout = Long.parseLong(a.get(++i));
        case "--out" -> out = Path.of(a.get(++i));
        case "--race-all" -> raceAll = true;
        case "--" -> {
          extra.addAll(a.subList(i + 1, a.size()));
          i = a.size();
        }
        default -> throw new IllegalArgumentException("unknown argument " + s);
      }
    }
    List<Path> dsns = new ArrayList<>();
    try (var list = Files.list(boardsDir)) {
      list.filter(p -> p.toString().endsWith(".dsn")).sorted().forEach(dsns::add);
    }
    if (boards != null) {
      Set<String> want = boards;
      dsns.removeIf(p -> !want.contains(boardName(p)));
      Set<String> found = new LinkedHashSet<>();
      dsns.forEach(p -> found.add(boardName(p)));
      for (String b : want) {
        if (!found.contains(b)) {
          throw new IllegalArgumentException("no board " + b + ".dsn in " + boardsDir);
        }
      }
    }
    // Round the boards, one perturbation at a time: the runs of one large board do not all start
    // at once (memory), and the first run of each board tells how much memory its others take.
    List<Job> todo = new ArrayList<>();
    for (Perturbation p : runs) {
      for (Path d : dsns) {
        todo.add(new Job(d, boardName(d), p));
      }
    }
    if (out == null) {
      out =
          Path.of(
              "build",
              "perturb",
              LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
    }
    Files.createDirectories(out);
    int cpus = Runtime.getRuntime().availableProcessors();
    long perJob = parseBytes(heap) + (512L << 20); // heap, and what the JVM takes besides it
    long avail = memAvailable();
    int byCpu = Math.max(1, cpus / threads);
    long budgetBytes = avail > 0 ? avail - (2L << 30) : Long.MAX_VALUE;
    int n = Math.min(todo.size(), jobs != null ? jobs : byCpu);
    System.out.printf(
        Locale.ROOT,
        "%d runs (%d boards x %d perturbations) into %s: up to %d at once as memory allows, %d"
            + " threads each, heap %s (%d cores, %.1f GB free)%n",
        todo.size(),
        dsns.size(),
        runs.size(),
        out,
        n,
        threads,
        heap,
        cpus,
        avail / 1e9);
    String java = ProcessHandle.current().info().command().orElse("java");
    String cp = System.getProperty("java.class.path");
    ExecutorService pool = Executors.newFixedThreadPool(n);
    Budget budget = new Budget(budgetBytes);
    Map<String, Long> need = new ConcurrentHashMap<>(); // board -> bytes a run of it takes
    AtomicInteger done = new AtomicInteger();
    List<Future<Row>> futures = new ArrayList<>();
    long t0 = System.nanoTime();
    for (Job j : todo) {
      Path dir = out;
      int th = threads;
      String hp = heap;
      long to = timeout;
      boolean all = raceAll;
      futures.add(
          pool.submit(
              () -> {
                long take = need.getOrDefault(j.board, perJob);
                budget.take(take);
                Row r;
                try {
                  r = runOne(java, cp, hp, th, to, all, extra, j, dir);
                } catch (Exception ex) { // (a run that cannot start or whose dump cannot be read)
                  r = new Row();
                  r.board = j.board;
                  r.run = j.p.name;
                  r.status = "failed (" + ex + ")";
                } finally {
                  budget.give(take);
                }
                if (r.heapPeakMb > 0) { // its heap at the fullest, and what the JVM takes besides
                  need.merge(
                      j.board,
                      Math.min(perJob, (long) (r.heapPeakMb * 1.25 * (1 << 20)) + (768L << 20)),
                      Math::max);
                }
                System.out.printf(
                    Locale.ROOT, "[%d/%d] %s%n", done.incrementAndGet(), todo.size(), line(j, r));
                return r;
              }));
    }
    List<Row> rows = new ArrayList<>();
    for (Future<Row> f : futures) {
      rows.add(f.get());
    }
    pool.shutdown();
    pool.awaitTermination(1, TimeUnit.MINUTES);
    double wall = (System.nanoTime() - t0) / 1e9;
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("runs", runs);
    meta.put("race_all", raceAll);
    meta.put("extra", extra);
    meta.put("threads", threads);
    meta.put("at_once", n);
    meta.put("wall", wall);
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("meta", meta);
    summary.put("rows", rows);
    Gson gson = new GsonBuilder().setPrettyPrinting().serializeSpecialFloatingPointValues().create();
    Files.writeString(out.resolve("summary.json"), gson.toJson(summary), StandardCharsets.UTF_8);
    String md = table(rows, runs.size()) + "\n" + raceTable(rows);
    Files.writeString(out.resolve("summary.md"), md, StandardCharsets.UTF_8);
    System.out.printf(Locale.ROOT, "%n%s%nall runs: %.0f s; written to %s%n", md, wall, out);
  }

  /**
   * Memory to run in: a run waits until its share is free, unless nothing else runs (a share larger
   * than all there is then still runs, alone).
   */
  static final class Budget {
    private long free;
    private int running;

    Budget(long bytes) {
      free = bytes;
    }

    synchronized void take(long bytes) throws InterruptedException {
      while (running > 0 && bytes > free) {
        wait();
      }
      free -= bytes;
      running++;
    }

    synchronized void give(long bytes) {
      free += bytes;
      running--;
      notifyAll();
    }
  }

  static String boardName(Path dsn) {
    String f = dsn.getFileName().toString();
    return f.substring(0, f.length() - ".dsn".length());
  }

  /**
   * {@link #RUNS} about another margin {@code m}: the plain run at m, the margins m - 0.0002 to m +
   * 0.0002 (from m up to m + 0.0004 where m is under 0.0002: a margin is never negative), the others
   * at m. (Given before {@code --runs}, which then picks from the default set.)
   */
  static List<Perturbation> around(double m) {
    double[] d = m < 0.0002 ? new double[] {0.0001, 0.0002, 0.0003, 0.0004} : new double[] {-0.0002, -0.0001, 0.0001, 0.0002};
    List<Perturbation> out = new ArrayList<>();
    out.add(new Perturbation("base", m, H_WEIGHT, PRES_GROWTH));
    for (double x : d) {
      double v = Math.round((m + x) * 1e5) / 1e5;
      out.add(new Perturbation("m" + v, v, H_WEIGHT, PRES_GROWTH));
    }
    out.add(new Perturbation("h0.95", m, 0.95, PRES_GROWTH));
    out.add(new Perturbation("h1.05", m, 1.05, PRES_GROWTH));
    out.add(new Perturbation("g1.425", m, H_WEIGHT, 1.425));
    out.add(new Perturbation("g1.575", m, H_WEIGHT, 1.575));
    return out;
  }

  static List<Perturbation> select(String names) {
    if (names.equals("all")) {
      return RUNS;
    }
    List<Perturbation> out = new ArrayList<>();
    for (String n : names.split(",")) {
      Perturbation found = null;
      for (Perturbation p : RUNS) {
        if (p.name.equals(n)) {
          found = p;
        }
      }
      if (found == null) {
        throw new IllegalArgumentException("no perturbation " + n + " (have " + names(RUNS) + ")");
      }
      out.add(found);
    }
    return out;
  }

  static String names(List<Perturbation> ps) {
    List<String> out = new ArrayList<>();
    ps.forEach(p -> out.add(p.name));
    return String.join(",", out);
  }

  static Row runOne(
      String java,
      String cp,
      String heap,
      int threads,
      long timeout,
      boolean raceAll,
      List<String> extra,
      Job j,
      Path dir)
      throws IOException, InterruptedException {
    Path json = dir.resolve(j.file() + ".json");
    List<String> cmd = new ArrayList<>();
    cmd.addAll(
        List.of(
            java,
            "-Xmx" + heap,
            // (should a run not fit its heap: what filled it, beside the run's other files)
            "-XX:+HeapDumpOnOutOfMemoryError",
            "-XX:HeapDumpPath=" + dir,
            "-Djava.awt.headless=true"));
    // (the router's experiment switches, -Dwe.*, go to every run as they were given to the set)
    for (String name : new java.util.TreeSet<>(System.getProperties().stringPropertyNames())) {
      if (name.startsWith("we.")) {
        cmd.add("-D" + name + "=" + System.getProperty(name));
      }
    }
    cmd.addAll(
        List.of(
            "-cp",
            cp,
            DumpRoute.class.getName(),
            json.toString(),
            j.dsn.toString(),
            "-o",
            dir.resolve(j.file() + ".ses").toString(),
            "--workers",
            Integer.toString(threads),
            "--portfolio",
            "8"));
    if (j.p.margin != MARGIN) {
      cmd.addAll(List.of("--margin", Double.toString(j.p.margin)));
    }
    if (j.p.hWeight != H_WEIGHT) {
      cmd.addAll(List.of("--cost", "h_weight=" + j.p.hWeight));
    }
    if (j.p.presGrowth != PRES_GROWTH) {
      cmd.addAll(List.of("--cost", "pres_growth=" + j.p.presGrowth));
    }
    if (raceAll) {
      cmd.add("--race-all");
    }
    cmd.addAll(extra);
    // (what an earlier run of this name left is not this run's, should this one fail)
    Files.deleteIfExists(json);
    Files.deleteIfExists(dir.resolve(j.file() + ".ses"));
    File log = dir.resolve(j.file() + ".log").toFile();
    Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log).start();
    Row r = new Row();
    r.board = j.board;
    r.run = j.p.name;
    if (timeout <= 0) {
      proc.waitFor();
    } else if (!proc.waitFor(timeout, TimeUnit.SECONDS)) {
      proc.destroyForcibly().waitFor();
      r.status = "timeout";
      return r;
    }
    if (proc.exitValue() != 0 || !Files.exists(json)) {
      r.status = "failed (exit " + proc.exitValue() + ", see " + log + ")";
      return r;
    }
    JsonObject d = JsonParser.parseString(Files.readString(json)).getAsJsonObject();
    JsonObject s = d.getAsJsonObject("stats");
    r.status = "ok";
    r.connections = s.get("connections").getAsInt();
    r.routed = s.get("routed").getAsInt();
    r.vias = s.get("vias").getAsInt();
    r.fanout = s.get("fanout").getAsInt();
    r.copper = s.get("copper").getAsDouble();
    r.violations = d.getAsJsonArray("violations").size();
    r.ok = d.getAsJsonObject("measured").get("ok").getAsBoolean();
    r.wall = d.get("wall").getAsDouble();
    if (d.has("heap_peak_mb")) {
      r.heapPeakMb = d.get("heap_peak_mb").getAsDouble();
    }
    List<Map<String, Object>> race = new ArrayList<>();
    for (JsonElement e : s.getAsJsonArray("race")) {
      JsonObject o = e.getAsJsonObject();
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("variant", o.get("variant").getAsInt());
      m.put("open", o.get("open").getAsInt());
      m.put("violations", o.get("violations").getAsInt());
      m.put("copper", o.get("copper").getAsDouble());
      m.put("vias", o.get("vias").getAsInt());
      m.put("seconds", o.get("seconds").getAsDouble());
      race.add(m);
    }
    r.race = race;
    return r;
  }

  static String line(Job j, Row r) {
    if (!r.status.equals("ok")) {
      return j.id() + ": " + r.status;
    }
    return String.format(
        Locale.ROOT,
        "%s: %d/%d, %d vias, %.1f mm, %d violations, %.1f s",
        j.id(),
        r.routed,
        r.connections,
        r.vias,
        r.copper,
        r.violations,
        r.wall);
  }

  // ---- summaries

  static double median(List<Double> xs) {
    List<Double> s = new ArrayList<>(xs);
    s.sort(null);
    int n = s.size();
    return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2.0;
  }

  /** Median (min to max), with {@code digits} decimals. */
  static String spread(List<Double> xs, int digits) {
    if (xs.isEmpty()) {
      return "-";
    }
    double lo = xs.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
    double hi = xs.stream().mapToDouble(Double::doubleValue).max().orElseThrow();
    String f = "%." + digits + "f";
    if (lo == hi) {
      return String.format(Locale.ROOT, f, lo);
    }
    return String.format(Locale.ROOT, f + " (" + f + " to " + f + ")", median(xs), lo, hi);
  }

  static Map<String, List<Row>> byBoard(List<Row> rows) {
    Map<String, List<Row>> out = new LinkedHashMap<>();
    for (Row r : rows) {
      out.computeIfAbsent(r.board, k -> new ArrayList<>()).add(r);
    }
    return out;
  }

  static List<Double> of(List<Row> rows, java.util.function.ToDoubleFunction<Row> f) {
    List<Double> out = new ArrayList<>();
    for (Row r : rows) {
      if (r.status.equals("ok")) {
        out.add(f.applyAsDouble(r));
      }
    }
    return out;
  }

  static String table(List<Row> rows, int perBoard) {
    StringBuilder sb = new StringBuilder();
    sb.append(
        String.format(
            Locale.ROOT,
            "Median (min to max) over %d perturbations. Vias include those to planes (fanout).%n%n",
            perBoard));
    sb.append(
        "| board | runs | routed | vias | fanout | copper (mm) | violations | check ok | wall (s) |\n");
    sb.append("|---|---|---|---|---|---|---|---|---|\n");
    for (var e : byBoard(rows).entrySet()) {
      List<Row> rs = e.getValue();
      long ok = rs.stream().filter(r -> r.status.equals("ok")).count();
      int conns = rs.stream().mapToInt(r -> r.connections).max().orElse(0);
      long checked = rs.stream().filter(r -> r.ok).count();
      sb.append(
          String.format(
              Locale.ROOT,
              "| %s | %d%s | %s / %d | %s | %s | %s | %s | %d of %d | %s |%n",
              e.getKey(),
              ok,
              ok < rs.size() ? " (" + (rs.size() - ok) + " failed)" : "",
              spread(of(rs, r -> r.routed), 0),
              conns,
              spread(of(rs, r -> r.vias), 0),
              spread(of(rs, r -> r.fanout), 0),
              spread(of(rs, r -> r.copper), 1),
              spread(of(rs, r -> r.violations), 0),
              checked,
              ok,
              spread(of(rs, r -> r.wall), 1)));
    }
    return sb.toString();
  }

  /** Per run: every variant raced (open / violations / copper / vias), and which one was kept. */
  static String raceTable(List<Row> rows) {
    StringBuilder sb = new StringBuilder();
    sb.append("Raced variants per run: variant: open/violations, vias, copper (mm).\n\n");
    for (var e : byBoard(rows).entrySet()) {
      sb.append("- **").append(e.getKey()).append("**\n");
      for (Row r : e.getValue()) {
        if (r.race.isEmpty()) {
          continue;
        }
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> m : r.race) {
          parts.add(
              String.format(
                  Locale.ROOT,
                  "v%d: %d/%d, %d, %.1f",
                  ((Number) m.get("variant")).intValue(),
                  ((Number) m.get("open")).intValue(),
                  ((Number) m.get("violations")).intValue(),
                  ((Number) m.get("vias")).intValue(),
                  ((Number) m.get("copper")).doubleValue()));
        }
        sb.append("  - ").append(r.run).append(": ").append(String.join("; ", parts)).append('\n');
      }
    }
    return sb.toString();
  }

  // ---- A/B

  static List<Row> load(Path dir) throws IOException {
    JsonObject o = JsonParser.parseString(Files.readString(dir.resolve("summary.json"))).getAsJsonObject();
    JsonArray rows = o.getAsJsonArray("rows");
    List<Row> out = new ArrayList<>();
    Gson gson = new Gson();
    for (JsonElement e : rows) {
      out.add(gson.fromJson(e, Row.class));
    }
    return out;
  }

  /**
   * A against B, per board over the perturbations both have: completion; and where completion is
   * equal (as many connections left open, as many violations), the change of vias and of copper.
   * Completion is judged by the connections left open, not by those routed: with the plane groups
   * joined ({@code we.planes.join}) the number of connections is not the same in two routings of a
   * board. What one side lacks or failed is named under the table, not dropped without a word.
   */
  static String compare(Path a, Path b) throws IOException {
    Map<String, List<Row>> ra = byBoard(load(a));
    Map<String, List<Row>> rb = byBoard(load(b));
    StringBuilder sb = new StringBuilder();
    sb.append("A = ").append(a).append(", B = ").append(b).append("\n\n");
    sb.append(
        "Routed, open, vias, copper: median (min to max). More / same / fewer: by the connections"
            + " left open (B fewer open = more). B-A: per perturbation, over those where both left as"
            + " many open with as many violations.\n\n");
    sb.append(
        "| board | runs | routed A | routed B | open A | open B | B routed more / same / fewer |"
            + " violations A | violations B | vias A | vias B | vias B-A | copper B-A (%) | wall A |"
            + " wall B |\n");
    sb.append("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|\n");
    List<String> left = new ArrayList<>(); // what is not in the table, and why
    for (String board : rb.keySet()) {
      if (!ra.containsKey(board)) {
        left.add(board + ": not in A");
      }
    }
    for (var e : ra.entrySet()) {
      List<Row> bs = rb.get(e.getKey());
      if (bs == null) {
        left.add(e.getKey() + ": not in B");
        continue;
      }
      Map<String, Row> byRun = new LinkedHashMap<>();
      for (Row r : bs) {
        byRun.put(r.run, r);
      }
      List<Row> as = new ArrayList<>();
      List<Row> bb = new ArrayList<>();
      Set<String> inA = new LinkedHashSet<>();
      for (Row r : e.getValue()) {
        inA.add(r.run);
        Row o = byRun.get(r.run);
        if (o != null && r.status.equals("ok") && o.status.equals("ok")) {
          as.add(r);
          bb.add(o);
        } else if (o == null) {
          left.add(e.getKey() + " " + r.run + ": not in B");
        } else {
          left.add(e.getKey() + " " + r.run + ": A " + r.status + ", B " + o.status);
        }
      }
      for (Row o : bs) {
        if (!inA.contains(o.run)) {
          left.add(e.getKey() + " " + o.run + ": not in A");
        }
      }
      int more = 0;
      int same = 0;
      int fewer = 0;
      List<Double> dv = new ArrayList<>();
      List<Double> dc = new ArrayList<>();
      for (int i = 0; i < as.size(); i++) {
        Row x = as.get(i);
        Row y = bb.get(i);
        int c = Integer.compare(x.connections - x.routed, y.connections - y.routed);
        if (c > 0) {
          more++;
        } else if (c < 0) {
          fewer++;
        } else {
          same++;
          if (y.violations == x.violations) {
            dv.add((double) (y.vias - x.vias));
            dc.add(100.0 * (y.copper - x.copper) / x.copper);
          }
        }
      }
      int conns = as.stream().mapToInt(r -> r.connections).max().orElse(0);
      sb.append(
          String.format(
              Locale.ROOT,
              "| %s | %d | %s / %d | %s / %d | %s | %s | %d / %d / %d | %s | %s | %s | %s | %s | %s | %s |"
                  + " %s |%n",
              e.getKey(),
              as.size(),
              spread(of(as, r -> r.routed), 0),
              conns,
              spread(of(bb, r -> r.routed), 0),
              bb.stream().mapToInt(r -> r.connections).max().orElse(0),
              spread(of(as, r -> r.connections - r.routed), 0),
              spread(of(bb, r -> r.connections - r.routed), 0),
              more,
              same,
              fewer,
              spread(of(as, r -> r.violations), 0),
              spread(of(bb, r -> r.violations), 0),
              spread(of(as, r -> r.vias), 0),
              spread(of(bb, r -> r.vias), 0),
              spread(dv, 0),
              spread(dc, 2),
              spread(of(as, r -> r.wall), 1),
              spread(of(bb, r -> r.wall), 1)));
    }
    if (!left.isEmpty()) {
      sb.append("\nNOT COMPARED (").append(left.size()).append("): what one side lacks or failed\n");
      for (String s : left) {
        sb.append("  - ").append(s).append('\n');
      }
    }
    return sb.toString();
  }

  // ---- the machine

  static long parseBytes(String s) {
    String t = s.trim().toLowerCase(Locale.ROOT);
    long mul = 1;
    if (t.endsWith("g")) {
      mul = 1L << 30;
    } else if (t.endsWith("m")) {
      mul = 1L << 20;
    } else if (t.endsWith("k")) {
      mul = 1L << 10;
    }
    if (mul != 1) {
      t = t.substring(0, t.length() - 1);
    }
    return Long.parseLong(t) * mul;
  }

  /** MemAvailable of /proc/meminfo in bytes, or -1 where there is none. */
  static long memAvailable() {
    try {
      for (String l : Files.readAllLines(Path.of("/proc/meminfo"))) {
        if (l.startsWith("MemAvailable:")) {
          return Long.parseLong(l.replaceAll("[^0-9]", "")) * 1024;
        }
      }
    } catch (IOException | NumberFormatException e) {
      // not Linux: by the cores alone
    }
    return -1;
  }
}
