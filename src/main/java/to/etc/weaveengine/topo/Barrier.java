package to.etc.weaveengine.topo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Barrier closure (topo/barrier.py, design section 9.5): union-find over obstacle groups.
 *
 * <p>Welds are committed wires (joining their two end obstacles) and full gates (joining their two
 * endpoint obstacles). A weld inside one group closes a loop. Union-find cannot delete, so this is
 * append-only: rebuild it per rip-up round.
 */
public final class Barrier {
  /** A weld's other end and what it is (a wire, a gate: the caller's). */
  public record Link(int node, Object element) {}

  /** A path through the forest: its nodes, and the elements between them. */
  public record Loop(List<Integer> nodes, List<Object> elements) {}

  /** A weld to try. */
  public record Weld(int a, int b, Object element) {}

  public final Map<Integer, Integer> parent = new HashMap<>();

  /** Forest of welds, with their elements. */
  public final Map<Integer, List<Link>> adj = new LinkedHashMap<>();

  /** An independent copy (the elements, gate paths and gate ids, are shared: never changed). */
  public Barrier copy() {
    Barrier b = new Barrier();
    b.parent.putAll(parent);
    for (var e : adj.entrySet()) {
      b.adj.put(e.getKey(), new ArrayList<>(e.getValue()));
    }
    return b;
  }

  public int find(int x) {
    int root = x;
    while (parent.computeIfAbsent(root, k -> k) != root) {
      root = parent.get(root);
    }
    while (parent.get(x) != root) {
      int next = parent.get(x);
      parent.put(x, root);
      x = next;
    }
    return root;
  }

  /** Adds a weld. Returns true if it closed a loop (and was therefore not added to the forest). */
  public boolean weld(int a, int b, Object element) {
    int ra = find(a);
    int rb = find(b);
    if (ra == rb) {
      return true;
    }
    parent.put(ra, rb);
    adj.computeIfAbsent(a, k -> new ArrayList<>()).add(new Link(b, element));
    adj.computeIfAbsent(b, k -> new ArrayList<>()).add(new Link(a, element));
    return false;
  }

  /** Forest path a -> b, or null if they are not connected. */
  public Loop loop(int a, int b) {
    return loop(a, b, null);
  }

  /** Forest path a -> b (with the welds {@code extra} besides), or null if they are not connected. */
  public Loop loop(int a, int b, Map<Integer, List<Link>> extra) {
    if (a == b) {
      return new Loop(new ArrayList<>(List.of(a)), new ArrayList<>());
    }
    Map<Integer, Link> prev = new HashMap<>();
    prev.put(a, new Link(a, null));
    ArrayDeque<Integer> queue = new ArrayDeque<>();
    queue.add(a);
    while (!queue.isEmpty()) {
      int x = queue.poll();
      List<Link> links = new ArrayList<>(adj.getOrDefault(x, List.of()));
      if (extra != null) {
        links.addAll(extra.getOrDefault(x, List.of()));
      }
      for (Link l : links) {
        int y = l.node();
        if (prev.containsKey(y)) {
          continue;
        }
        prev.put(y, new Link(x, l.element()));
        if (y == b) {
          List<Integer> nodes = new ArrayList<>(List.of(b));
          List<Object> elements = new ArrayList<>();
          while (y != a) {
            Link back = prev.get(y);
            y = back.node();
            nodes.add(y);
            elements.add(back.element());
          }
          return new Loop(nodes, elements);
        }
        queue.add(y);
      }
    }
    return null;
  }

  /** Loops that {@code welds} would close if added in order, without modifying the barrier. */
  public List<Loop> trial(List<Weld> welds) {
    List<Loop> loops = new ArrayList<>();
    Map<Integer, List<Link>> extra = new HashMap<>();
    for (Weld w : welds) {
      Loop found = loop(w.a(), w.b(), extra);
      if (found != null) {
        List<Object> elements = new ArrayList<>(found.elements());
        elements.add(w.element());
        loops.add(new Loop(found.nodes(), elements));
      } else {
        extra.computeIfAbsent(w.a(), k -> new ArrayList<>()).add(new Link(w.b(), w.element()));
        extra.computeIfAbsent(w.b(), k -> new ArrayList<>()).add(new Link(w.a(), w.element()));
      }
    }
    return loops;
  }
}
