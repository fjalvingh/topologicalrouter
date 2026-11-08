package to.etc.weaveengine;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import to.etc.weaveengine.util.Num;

/**
 * How long a run still has to go: an estimate as a range, and a console bar that shows it
 * (progress.py; named so as not to clash with {@code plan.Progress}, the sink of progress reports).
 *
 * <p>How long a run takes is not known in advance, because three things in it go on until a rule
 * says stop (design section 24):
 *
 * <ul>
 *   <li>rip-up runs until some rounds in a row bring no improvement;
 *   <li>design-rule repair is repeated while the check finds something, four times at most;
 *   <li>a heat of raced variants is followed by another if none of them connected everything.
 * </ul>
 *
 * <p>So the estimate is a range, and the third of these is said in words: the range is for the heat
 * that is running, with what another heat would add beside it. Every duration in it is one this run
 * has measured itself (a round, the geometry, a repair, a heat) as soon as there is one. What is
 * not measured but counted, the rounds and repairs still to come, runs from what the stop rules
 * make the least to what the runs on record make likely.
 *
 * <p>Times are in seconds, as doubles, on the clock the events are given with ({@link #now()} by
 * default: wall-clock seconds).
 */
public final class ProgressEstimate {
  // Before a run has measured them itself: durations as shares of what its
  // variant took to reach rip-up ("the start": candidates, selection, commit).
  // From the raced variants of the five boards (design section 24).

  /** One round of rip-up. */
  static final double[] ROUND = {0.03, 0.5};

  /** Refinement and geometry. */
  static final double[] TAIL = {0.15, 0.5};

  /** Everything after the start, before any of it is seen. */
  static final double[] REST = {0.5, 24.0};

  /** Rounds of rip-up one design-rule repair may take ({@code Router.routeOnce}). */
  static final int REPAIR_ROUNDS = 5;

  /** Design-rule repairs a variant goes through: nearly always one, seldom more than three. */
  static final int[] REPAIRS = {1, 3};

  // Rounds of rip-up beyond those the stop rule still allows if nothing improves:
  // improvements come early, so nine runs in ten stay under EXTRA rounds at the
  // start and under half of that for every HALVING rounds gone.
  static final double EXTRA = 24.0;
  static final double HALVING = 8.0;

  /** Rounds to come against the last few: they are not all alike. */
  static final double[] UNEVEN = {0.8, 1.3};

  /** Smoothing and teardrops, as a share of the run so far. */
  static final double AFTER = 0.03;

  /** The same board with the same settings, against the time it took before. */
  static final double[] AGAIN = {0.9, 1.15};

  private ProgressEstimate() {}

  /** Seconds of the wall clock ({@code time.time()}). */
  public static double now() {
    return System.currentTimeMillis() / 1000.0;
  }

  /** (at least, at most) seconds. */
  public record Range(double lo, double hi) {}

  public static String clock(double seconds) {
    long s = Math.max(0, Num.roundToLong(seconds));
    return s >= 3600
        ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
        : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
  }

  /**
   * One figure for a range: its middle as ratios go, since the errors are ratios (twice as long is
   * as likely as half as long).
   */
  public static double middle(Range left) {
    return Math.sqrt(Math.max(left.lo(), 0.05 * left.hi()) * left.hi());
  }

  public static String phrase(Range left) {
    return phrase(left, 0.0);
  }

  /**
   * The time left as it is shown: the middle figure, and the range it comes from unless that is
   * narrow. {@code more}: what another heat of variants would add, if one may follow.
   */
  public static String phrase(Range left, double more) {
    if (left == null) {
      return "";
    }
    double lo = left.lo();
    double hi = left.hi();
    String text;
    if (hi < 1.0) {
      text = "nearly done";
    } else if (hi <= 1.3 * lo + 2.0) {
      text = "about " + clock((lo + hi) / 2.0) + " left";
    } else {
      text =
          "about "
              + clock(middle(left))
              + " left ("
              + (lo >= 1.0 ? clock(lo) + " to " : "up to ")
              + clock(hi)
              + ")";
    }
    return text
        + (more >= 1.0
            ? ", and about " + clock(more) + " more if no variant connects everything"
            : "");
  }

  /**
   * How long each board took the last time, by the board file and the settings it was routed with:
   * the one thing that says closely how long it will take again. A small file beside the settings
   * (the Python's {@code timings.json}: the same keys and format).
   */
  public static final class Timings {
    public final String path;

    public Timings(String path) {
      this.path = path;
    }

    /**
     * Names a run: the file's contents and every setting ({@code settings}: name -> value). The
     * same key means the same work.
     */
    public static String key(String dsnPath, Map<String, ?> settings) throws IOException {
      MessageDigest digest;
      try {
        digest = MessageDigest.getInstance("SHA-1");
      } catch (NoSuchAlgorithmException e) {
        throw new IllegalStateException(e);
      }
      digest.update(Files.readAllBytes(Path.of(dsnPath)));
      digest.update(new Gson().toJson(new TreeMap<>(settings)).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest.digest());
    }

    private Map<String, JsonElement> read() {
      try {
        JsonElement data = JsonParser.parseString(Files.readString(Path.of(path)));
        Map<String, JsonElement> out = new LinkedHashMap<>();
        if (data instanceof JsonObject o) {
          for (var e : o.entrySet()) {
            out.put(e.getKey(), e.getValue());
          }
        }
        return out;
      } catch (IOException | RuntimeException e) {
        return new LinkedHashMap<>();
      }
    }

    /** Seconds the run took the last time, or null. */
    public Double last(String key) {
      JsonElement v = read().get(key);
      if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
        double s = v.getAsDouble();
        return s > 0 ? s : null;
      }
      return null;
    }

    public void record(String key, double seconds) {
      Map<String, JsonElement> data = read();
      data.remove(key);
      Map<String, Object> out = new LinkedHashMap<>();
      for (var e : data.entrySet()) {
        out.put(
            e.getKey(),
            e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()
                ? (Object) e.getValue().getAsDouble()
                : e.getValue().toString());
      }
      out.put(key, Num.round(seconds, 2));
      List<String> keys = new ArrayList<>(out.keySet());
      Map<String, Object> recent = new LinkedHashMap<>(); // the most recent 200
      for (String k : keys.subList(Math.max(0, keys.size() - 200), keys.size())) {
        recent.put(k, out.get(k));
      }
      try {
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(recent);
        Files.writeString(Path.of(path), json, StandardCharsets.UTF_8);
      } catch (IOException e) {
        // nowhere to write: the next run is estimated like a first one
      }
    }
  }

  /** What is known of one raced variant, from its events. */
  static final class Variant {
    final double start;
    String phase = "candidates";
    double since;

    /** (when it began, share done). */
    double[] commit;

    /** When rip-up began: the start took rip - start. */
    Double rip;

    /** When each round of the present rip-up began. */
    List<Double> rounds = new ArrayList<>();

    /** A round's duration, lately. */
    Double round;

    /** Rounds still to run, this one included: if none improves; at most. */
    int quiet = 1;

    int most = 1;

    /** When refinement (or geometry) began. */
    Double tailAt;

    /** How long they took. */
    Double tail;

    /** When each design-rule repair began. */
    List<Double> repairs = new ArrayList<>();

    int repairMost = 4;

    /** The longest repair so far. */
    Double repair;

    Double end;
    boolean complete;

    /** Connections not routed, by its last picture. */
    Integer open;

    Variant(double at) {
      start = at;
      since = at;
    }

    void event(Map<String, Object> e, double at) {
      String ph = (String) e.get("phase");
      if (ph.equals("commit")) {
        double total = num(e.get("total"));
        commit =
            new double[] {
              commit != null ? commit[0] : at, total != 0 ? num(e.get("done")) / total : 0.0
            };
      } else if (ph.equals("rip-up")) {
        if (rip == null) {
          rip = at;
        }
        rounds.add(at);
        if (rounds.size() > 1) {
          List<Double> last = rounds.subList(Math.max(0, rounds.size() - 4), rounds.size());
          round = (last.get(last.size() - 1) - last.get(0)) / (last.size() - 1);
        }
        quiet = e.containsKey("quiet") ? (int) num(e.get("quiet")) : 1;
        most = e.containsKey("most") ? (int) num(e.get("most")) : 1;
      } else if ((ph.equals("refinement") || ph.equals("geometry")) && tailAt == null) {
        tailAt = at;
      } else if (ph.equals("design-rule repair") || ph.equals("finished")) {
        if (!repairs.isEmpty()) {
          repair = Math.max(repair != null ? repair : 0.0, at - repairs.get(repairs.size() - 1));
        } else if (tailAt != null) {
          tail = at - tailAt;
        }
        if (ph.equals("finished")) {
          end = at;
          complete = Boolean.TRUE.equals(e.get("complete"));
        } else {
          repairs.add(at);
          repairMost = (int) num(e.get("total"));
          rounds = new ArrayList<>();
        }
      }
      if (!ph.equals(phase)) {
        phase = ph;
        since = at;
      }
    }

    /**
     * (at least, at most) seconds until this variant has finished; null while there is nothing to
     * go on.
     */
    Range left(double now) {
      if (end != null) {
        return new Range(0.0, 0.0);
      }
      if (rip == null) {
        // The start is not over. Commit says how far it is; before that, nothing does.
        if (commit == null || commit[1] < 0.1) {
          return null;
        }
        double soFar = now - start;
        double share = Math.min(commit[1], 1.0);
        double rest = (now - commit[0]) * (1.0 - share) / share;
        // the last connections are the slow ones
        double s0 = soFar + 0.8 * rest;
        double s1 = soFar + 2.0 * rest;
        return new Range(s0 - soFar + REST[0] * s0, s1 - soFar + REST[1] * s1);
      }
      double started = rip - start;
      double inPhase = now - since;
      double[] round_;
      if (round != null && round != 0.0) {
        round_ = new double[] {UNEVEN[0] * round, UNEVEN[1] * round};
      } else {
        round_ =
            new double[] {
              Math.max(ROUND[0] * started, 0.5 * inPhase),
              Math.max(ROUND[1] * started, 2.0 * inPhase)
            };
      }
      double[] tail_ =
          tail != null
              ? new double[] {tail, tail}
              : new double[] {TAIL[0] * started, TAIL[1] * started};
      double[] repair_;
      if (repair != null && repair != 0.0) {
        repair_ = new double[] {0.6 * repair, 1.2 * repair};
      } else {
        repair_ =
            new double[] {
              2 * round_[0] + 0.3 * tail_[0], REPAIR_ROUNDS * round_[1] + 0.5 * tail_[1]
            };
      }
      double lo = 0.0;
      double hi = 0.0;
      if (phase.equals("rip-up")) {
        double inRound = now - rounds.get(rounds.size() - 1);
        // At least: no round from here improves on the best. At most, in the
        // first rip-up: the improvements still likely. (A repair's is short.)
        double extra = !repairs.isEmpty() ? 0.0 : EXTRA * Math.pow(0.5, rounds.size() / HALVING);
        lo = Math.max(round_[0] - inRound, 0.0) + (quiet - 1) * round_[0];
        hi = Math.max(round_[1] - inRound, 0.0) + (Math.min(most, quiet + extra) - 1) * round_[1];
      }
      if (repairs.isEmpty()) {
        if (tail == null) {
          double waited = tailAt != null ? now - tailAt : 0.0;
          lo += Math.max(tail_[0] - waited, 0.0);
          hi += Math.max(tail_[1] - waited, 0.25 * waited);
        }
      } else {
        lo += 0.3 * tail_[0]; // the geometry that follows a repair's rip-up
        hi += 0.5 * tail_[1];
      }
      int done = repairs.size();
      return new Range(
          lo + Math.max(REPAIRS[0] - done, 0) * repair_[0],
          hi + Math.min(Math.max(REPAIRS[1] - done, 1), repairMost - done) * repair_[1]);
    }
  }

  static double num(Object o) {
    return ((Number) o).doubleValue();
  }

  private static final Pattern HEAT = Pattern.compile("racing variants (\\d+)-(\\d+) of (\\d+)");

  /**
   * Follows a run through its events ({@link Session}) and says how long it still has to go, as a
   * range. It need not see every variant: the console sees only the plain one.
   */
  public static final class Estimator {
    public final double start;

    /** How long this very run took the time before, if it is on record. */
    public final Double last;

    final Map<Integer, Variant> variants = new TreeMap<>();

    /** The variants racing now: first, one past the last. */
    int[] heat = {0, 0};

    double heatAt;
    int heatsToCome;

    /** How long a heat took, if one is over. */
    Double heatTook;

    /** When the last heat ended. */
    Double over;

    double fraction;
    String phase = "";

    public Estimator() {
      this(null, null);
    }

    public Estimator(Double now, Double last) {
      this.start = now == null ? now() : now;
      this.last = last;
      this.heatAt = start;
    }

    public void event(Map<String, Object> e) {
      event(e, null);
    }

    public void event(Map<String, Object> e, Double now0) {
      double t = now0 == null ? now() : now0;
      Object kind = e.get("type");
      if ("snapshot".equals(kind)) {
        Variant v = variants.get((int) num(e.get("variant")));
        if (v != null) {
          v.open = (int) (num(e.get("total")) - num(e.get("routed")));
        }
      }
      if ("pass".equals(kind)) {
        over = over != null ? over : t;
      }
      if (!"progress".equals(kind)) {
        return;
      }
      String ph = (String) e.get("phase");
      Matcher m = HEAT.matcher(ph);
      if (m.matches()) {
        int first = Integer.parseInt(m.group(1));
        int lastV = Integer.parseInt(m.group(2));
        int count = Integer.parseInt(m.group(3));
        if (first > 1) {
          heatTook = t - heatAt;
        }
        heat = new int[] {first - 1, lastV};
        heatAt = t;
        heatsToCome = -Math.floorDiv(-(count - lastV), Math.max(1, lastV - first + 1));
      } else if (ph.endsWith("kept")) {
        over = t;
      } else {
        int v = e.containsKey("variant") ? (int) num(e.get("variant")) : 0;
        if (ph.equals("candidates") || !variants.containsKey(v)) {
          variants.put(v, new Variant(t));
        }
        variants.get(v).event(e, t);
        if (v <= 0) {
          phase = ph;
        }
      }
    }

    Map<Integer, Variant> racing() {
      Map<Integer, Variant> out = new TreeMap<>();
      for (var e : variants.entrySet()) {
        int v = e.getKey();
        if (heat[0] <= v && v < Math.max(heat[1], heat[0] + 1)) {
          out.put(v, e.getValue());
        }
      }
      return out.isEmpty() ? variants : out;
    }

    public Range left() {
      return left(null);
    }

    /**
     * (at least, at most) seconds to go if the heat that is running is the last (see {@link
     * #more}), or null before there is anything to go on.
     */
    public Range left(Double now0) {
      double now = now0 == null ? now() : now0;
      if (over != null) {
        return new Range(0.0, Math.max(AFTER * (over - start) - (now - over), 0.0));
      }
      if (asBefore(now)) {
        return new Range(
            Math.max(AGAIN[0] * last - (now - start), 0.0), AGAIN[1] * last - (now - start));
      }
      Map<Integer, Variant> racing = racing();
      if (racing.isEmpty()) {
        return null;
      }
      // The first variant, in their order, that connected everything is taken:
      // the heat is over when that one and those before it have finished.
      Integer taken = null;
      for (var e : racing.entrySet()) {
        if (e.getValue().end != null && e.getValue().complete) {
          taken = taken == null ? e.getKey() : Math.min(taken, e.getKey());
        }
      }
      List<Range> waitedFor = new ArrayList<>();
      for (var e : racing.entrySet()) {
        if (taken == null || e.getKey() < taken) {
          Range r = e.getValue().left(now);
          if (r == null) {
            return null;
          }
          waitedFor.add(r);
        }
      }
      double lo = waitedFor.isEmpty() ? 0.0 : Double.NEGATIVE_INFINITY;
      double hi = lo;
      for (Range r : waitedFor) {
        lo = r.lo() > lo ? r.lo() : lo;
        hi = r.hi() > hi ? r.hi() : hi;
      }
      return new Range(lo, hi + AFTER * (now - start));
    }

    public boolean asBefore() {
      return asBefore(null);
    }

    /**
     * Whether the estimate is the time the same run took before (it is, until the run has outlasted
     * that).
     */
    public boolean asBefore(Double now0) {
      double now = now0 == null ? now() : now0;
      return last != null && over == null && now - start < AGAIN[1] * last;
    }

    /**
     * What is going on, in a few words: the heat, and the phase of the first variant in it still at
     * work.
     */
    public String status() {
      String ph = phase;
      for (Variant x : racing().values()) {
        if (x.end == null) {
          ph = x.phase;
          break;
        }
      }
      if (over != null) {
        return "finishing";
      }
      return (heat[1] - heat[0] > 1 ? "variants " + (heat[0] + 1) + " to " + heat[1] + ": " : "")
          + ph;
    }

    public double more() {
      return more(null);
    }

    /**
     * Seconds another heat would add, if one may follow: about what this one takes. Nothing once a
     * variant has connected everything.
     */
    public double more(Double now0) {
      double now = now0 == null ? now() : now0;
      Map<Integer, Variant> racing = racing();
      boolean anyComplete = false;
      for (Variant x : racing.values()) {
        anyComplete |= x.end != null && x.complete;
      }
      if (over != null || asBefore(now) || heatsToCome == 0 || anyComplete) {
        return 0.0;
      }
      Range left = left(now);
      if (left == null) {
        return 0.0;
      }
      return heatTook != null && heatTook != 0.0 ? heatTook : now - heatAt + middle(left);
    }

    public double progress() {
      return progress(null);
    }

    /**
     * Share of the run that is over, for a bar: by the middle of the range (with half of another
     * heat, while one may follow), and never moving backwards.
     */
    public double progress(Double now0) {
      double now = now0 == null ? now() : now0;
      Range left = left(now);
      if (left != null) {
        double gone = now - start;
        double toGo = middle(left) + 0.5 * more(now);
        fraction = Math.max(fraction, gone + toGo > 0 ? gone / (gone + toGo) : 0.0);
      }
      return fraction;
    }
  }

  /**
   * The console's view of a run: {@code Router.args().events(bar::event)}.
   *
   * <p>Shows the phase, a bar, the time gone and the time left. Only the plain variant draws (the
   * raced variants' events reach it too, from their threads: it ignores them).
   */
  public static final class ProgressBar {
    final PrintStream stream;
    final int width;
    final boolean live;
    public final Estimator estimate = new Estimator();
    String phase;
    double lastDraw;

    public ProgressBar() {
      this(System.err, 20, System.console() != null && System.console().isTerminal());
    }

    public ProgressBar(PrintStream stream) {
      this(stream, 20, false);
    }

    /** {@code live}: the stream is a terminal ({@code isatty}), drawn over in place. */
    public ProgressBar(PrintStream stream, int width, boolean live) {
      this.stream = stream;
      this.width = width;
      this.live = live;
    }

    public synchronized void event(Map<String, Object> e) {
      if (!"progress".equals(e.get("type"))
          || (e.containsKey("variant") && num(e.get("variant")) > 0)) {
        return;
      }
      estimate.event(e);
      boolean changed = !e.get("phase").equals(phase);
      phase = (String) e.get("phase");
      if (changed || now() - lastDraw > (live ? 0.5 : 10.0)) {
        draw(changed || !live);
      }
    }

    public synchronized void draw(boolean phaseChanged) {
      double now = lastDraw = now();
      double share = estimate.progress(now);
      int filled = (int) Num.roundToLong(width * share);
      double more = estimate.more(now); // said briefly: a console line must not wrap
      String status = estimate.status();
      String text =
          "["
              + "#".repeat(filled)
              + ".".repeat(width - filled)
              + "] "
              + String.format(Locale.ROOT, "%3s", Num.fixed(100 * share, 0))
              + "%  "
              + String.format(
                  Locale.ROOT, "%-32s", status == null || status.isEmpty() ? "setup" : status)
              + " "
              + clock(now - estimate.start)
              + " gone, "
              + orElse(phrase(estimate.left(now)), "timing it")
              + (more >= 1.0 ? ", or " + clock(more) + " more" : "");
      if (live) {
        stream.print("\r" + text + "\u001b[K");
        stream.flush();
      } else if (phaseChanged) {
        stream.print(text + "\n");
        stream.flush();
      }
    }

    private static String orElse(String s, String other) {
      return s == null || s.isEmpty() ? other : s;
    }

    public synchronized void finish() {
      if (live) {
        stream.print("\r\u001b[K");
        stream.flush();
      }
    }
  }
}
