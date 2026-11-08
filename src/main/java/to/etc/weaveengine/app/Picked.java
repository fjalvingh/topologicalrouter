package to.etc.weaveengine.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import to.etc.weaveengine.board.Pad;

/**
 * What a click picked in the {@link BoardView}: the Python's selection dict. Its keys and their
 * order are the Python's: {@code "kind"} ("pad", "via", "trace" or "part"), the facts shown in the
 * panel (strings), and, for the view itself, {@code "outline"} (polylines to highlight), {@code
 * "pad"}, {@code "trace"} and {@code "layer index"}.
 */
public final class Picked {
  /** The keys that are not facts to show (the self-test leaves them out of what it prints). */
  static final Set<String> INTERNAL = Set.of("outline", "trace", "pad", "layer index");

  private final Map<String, Object> info = new LinkedHashMap<>();

  Picked(String kind) {
    info.put("kind", kind);
  }

  Picked put(String key, Object value) {
    info.put(key, value);
    return this;
  }

  public String kind() {
    return (String) info.get("kind");
  }

  /** A value by its key (the Python's {@code info.get(key)}), or null. */
  public Object get(String key) {
    return info.get(key);
  }

  /** A fact as text, or "" when there is none (the Python's falsy {@code info.get(key)}). */
  public String text(String key) {
    Object v = info.get(key);
    return v == null ? "" : v.toString();
  }

  @SuppressWarnings("unchecked")
  public List<List<double[]>> outline() {
    Object v = info.get("outline");
    return v == null ? List.of() : (List<List<double[]>>) v;
  }

  public Pad pad() {
    return (Pad) info.get("pad");
  }

  /** The layer of a trace, or -1. */
  public int layerIndex() {
    Object v = info.get("layer index");
    return v == null ? -1 : (Integer) v;
  }

  /** The whole dict, in order. */
  public Map<String, Object> asMap() {
    return info;
  }

  /**
   * The facts as Python prints the dict without its internal keys: {@code {'kind': 'pad', 'name':
   * 'K99-1', ...}} (what the self-test prints, "{}" for nothing picked).
   */
  public static String repr(Picked p) {
    List<String> parts = new ArrayList<>();
    if (p != null) {
      for (var e : p.info.entrySet()) {
        if (!INTERNAL.contains(e.getKey())) {
          parts.add(pyRepr(e.getKey()) + ": " + pyRepr(String.valueOf(e.getValue())));
        }
      }
    }
    return "{" + String.join(", ", parts) + "}";
  }

  /** Python's {@code repr} of a list of strings. */
  public static String repr(List<String> texts) {
    List<String> parts = new ArrayList<>();
    for (String t : texts) {
      parts.add(pyRepr(t));
    }
    return "[" + String.join(", ", parts) + "]";
  }

  /** Python's {@code repr} of a string. */
  static String pyRepr(String s) {
    char quote = s.indexOf('\'') >= 0 && s.indexOf('"') < 0 ? '"' : '\'';
    StringBuilder out = new StringBuilder().append(quote);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == quote || c == '\\') {
        out.append('\\').append(c);
      } else if (c == '\n') {
        out.append("\\n");
      } else if (c == '\r') {
        out.append("\\r");
      } else if (c == '\t') {
        out.append("\\t");
      } else if (c < 0x20 || c == 0x7f) {
        out.append(String.format("\\x%02x", (int) c));
      } else {
        out.append(c);
      }
    }
    return out.append(quote).toString();
  }
}
