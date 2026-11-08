package to.etc.weaveengine.app;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import to.etc.weaveengine.board.Board;
import to.etc.weaveengine.board.Component;
import to.etc.weaveengine.board.Obstacle;
import to.etc.weaveengine.board.Pad;
import to.etc.weaveengine.board.Rules;
import to.etc.weaveengine.geom.Geo;
import to.etc.weaveengine.io.Py;
import to.etc.weaveengine.plan.Context;
import to.etc.weaveengine.plan.Events;
import to.etc.weaveengine.realize.Drc;

/**
 * Picture of the board and its traces (app.py {@code BoardView}). Scene units are millimetres,
 * with y pointing down as on the screen: a board point (x, y) is the scene point (x, -y), as in the
 * Python.
 *
 * <p>Scroll (wheel or two fingers): zoom, about the point under the cursor, by an amount
 * proportional to the movement. Right or middle button drag: pan. Left click: select what is under
 * the cursor.
 *
 * <p>The Python draws with Qt's graphics scene: items with a pen, a brush and a z value, which the
 * view paints in z order (the later of two at one z on top). This class keeps the same items
 * ({@link Item}) and paints them itself with Graphics2D: a pen of width 0 is Qt's cosmetic
 * hairline, one pixel at any zoom, and the dashes of a cosmetic pen are in pixels.
 */
public final class BoardView extends JComponent {
  public static final String[] LAYER_COLORS = {
    "#e0483c", "#3c7be0", "#35b56a", "#c9a227", "#b06cff", "#22cfcf"
  };
  public static final Color BACKGROUND = new Color(0x121212);
  public static final Color BOARD = new Color(0x1b2a1f);

  /** A mouse-wheel notch (120 units) is about 20 %. */
  public static final double ZOOM_PER_WHEEL_UNIT = 0.0015;

  /** Trackpad: 100 pixels of travel is about 50 %. */
  public static final double ZOOM_PER_PIXEL = 0.004;

  /** How a line is drawn: Qt's {@code QPen}. Width 0 with {@code cosmetic}: one pixel. */
  record Pen(Color color, double width, boolean cosmetic, boolean dashed, int cap, int join) {
    /** {@code QPen(color, 0)}: a hairline. */
    static Pen hairline(Color color) {
      return new Pen(color, 0, true, false, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_BEVEL);
    }

    /** {@code QPen(color, 0, Qt.DashLine)}. */
    static Pen dashed(Color color) {
      return new Pen(color, 0, true, true, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL);
    }

    /** {@code QPen(color, width, Qt.SolidLine, Qt.RoundCap, Qt.RoundJoin)}, width in mm. */
    static Pen round(Color color, double width) {
      return new Pen(color, width, false, false, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }

    BasicStroke stroke(double scale) {
      if (!cosmetic) {
        return new BasicStroke((float) width, cap, join, 10f);
      }
      double px = Math.max(1.0, width) / scale; // (Qt: a cosmetic pen of width 0 is one pixel)
      float[] dash = dashed ? new float[] {(float) (4 * px), (float) (2 * px)} : null;
      return new BasicStroke((float) px, cap, join, 10f, dash, 0f);
    }
  }

  /** A thing drawn: Qt's graphics item as far as this view uses it. */
  public static final class Item {
    final Shape shape;
    Pen pen;
    Color fill;
    final double z;
    final long seq;
    boolean visible = true;
    // a text (QGraphicsSimpleTextItem): drawn at (tx, ty), its top left corner, scaled by k
    String text;
    double tx;
    double ty;
    double k;
    float ascent;

    Item(Shape shape, Pen pen, Color fill, double z, long seq) {
      this.shape = shape;
      this.pen = pen;
      this.fill = fill;
      this.z = z;
      this.seq = seq;
    }

    public boolean isVisible() {
      return visible;
    }

    void setVisible(boolean on) {
      visible = on;
    }
  }

  /** A trace drawn: its item, its width in mm (0: always a hairline) and its colour. */
  record TraceItem(Item item, double width, Color color) {}

  /** A part's name and its height in mm. */
  record NameItem(Item item, double height) {}

  /** A pad's (or its hole's) item and the pad. */
  public record PadItem(Item item, Pad pad) {}

  /** A teardrop: the layer and its outline. */
  public record Drop(int layer, List<double[]> outline) {}

  /**
   * What {@link #showRouting} draws (the Python's {@code last} tuple). {@code vias}: centres
   * ({@code double[]}) or {@link Pad}s; {@code changed}: wires just placed or rerouted, drawn
   * highlighted on top.
   */
  public record Routing(
      List<Events.Wire> wires,
      List<double[][]> open,
      List<?> vias,
      List<Drop> teardrops,
      List<Drc.Violation> violations,
      boolean rough,
      List<Events.Wire> changed) {
    public Routing(List<Events.Wire> wires, List<double[][]> open) {
      this(wires, open, List.of(), List.of(), List.of(), false, List.of());
    }
  }

  private static final Comparator<Item> ORDER =
      Comparator.<Item>comparingDouble(i -> i.z).thenComparingLong(i -> i.seq);

  private final List<Item> items = new ArrayList<>();
  private boolean sorted = true;
  private long seq;

  // While the picture is moving it is drawn without smoothing; shortly after it stops, once more
  // with.
  private final Timer settle;
  private boolean antialias = true;

  /** (item, width in mm, colour). */
  final List<TraceItem> traceItems = new ArrayList<>();

  /** Teardrops: only worth drawing when zoomed in. */
  final List<Item> detailItems = new ArrayList<>();

  /** Whether traces are currently drawn as hairlines (null: not decided yet). */
  private Boolean thin;

  /** Drawing with the graphics card ({@link #drawOnGpu}). */
  public boolean gpu;

  public Board board;

  /** net -> width drawn, where the routing narrowed it ({@code Router.reach}). */
  public Map<Integer, Double> widths = new LinkedHashMap<>();

  public Map<Integer, Boolean> visible = new LinkedHashMap<>();
  public boolean showOutlines = true;
  public boolean showNames = true;
  final List<Item> staticItems = new ArrayList<>();
  final List<Item> liveItems = new ArrayList<>();
  final List<Item> outlineItems = new ArrayList<>();
  final List<NameItem> nameItems = new ArrayList<>();
  public final List<Item> selectionItems = new ArrayList<>();
  public final List<PadItem> padItems = new ArrayList<>();
  public Picked selection;

  /** What is on screen, so it can be redrawn when a layer is toggled. */
  public Routing last;

  /** Extra facts per wire for the selection panel: index in {@code wires} -> facts. */
  public Map<Integer, Map<String, String>> wireInfo = new LinkedHashMap<>();

  private Point2D panFrom;
  private double fitScale = 1.0;
  private boolean fitPending;
  private AffineTransform view = new AffineTransform();
  private final List<Consumer<Picked>> selected = new ArrayList<>();
  private final Font textFont = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
  private static final FontRenderContext FRC = new FontRenderContext(null, true, true);

  public BoardView() {
    setOpaque(true);
    setBackground(BACKGROUND);
    setFocusable(true);
    settle = new Timer(140, e -> settled());
    settle.setRepeats(false);
    MouseAdapter mouse =
        new MouseAdapter() {
          @Override
          public void mousePressed(MouseEvent e) {
            BoardView.this.mousePressed(e);
          }

          @Override
          public void mouseDragged(MouseEvent e) {
            BoardView.this.mouseMoved(e);
          }

          @Override
          public void mouseReleased(MouseEvent e) {
            BoardView.this.mouseReleased(e);
          }

          @Override
          public void mouseWheelMoved(MouseWheelEvent e) {
            wheel(e);
          }
        };
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
    addMouseWheelListener(mouse);
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(ComponentEvent e) {
            if (fitPending && getWidth() > 1 && getHeight() > 1) {
              fit();
            }
          }
        });
  }

  /** Calls {@code listener} with what a click selected, or null for nothing (Qt's signal). */
  public void onSelected(Consumer<Picked> listener) {
    selected.add(listener);
  }

  private void emitSelected(Picked info) {
    for (Consumer<Picked> l : List.copyOf(selected)) {
      l.accept(info);
    }
  }

  // -- the items ---------------------------------------------------------------

  private Item add(Shape shape, Pen pen, Color fill, double z) {
    Item item = new Item(shape, pen, fill, z, seq++);
    items.add(item);
    sorted = false;
    return item;
  }

  private void remove(Collection<Item> gone) {
    if (gone.isEmpty()) {
      return;
    }
    Set<Item> set = Collections.newSetFromMap(new IdentityHashMap<>());
    set.addAll(gone);
    items.removeIf(set::contains);
  }

  private void clear() {
    items.clear();
    sorted = true;
  }

  // -- the board itself ---------------------------------------------------------

  public void setBoard(Board board) {
    clear();
    staticItems.clear();
    liveItems.clear();
    last = null;
    outlineItems.clear();
    nameItems.clear();
    selectionItems.clear();
    traceItems.clear();
    detailItems.clear();
    thin = null;
    padItems.clear();
    selection = null;
    this.board = board;
    widths = new LinkedHashMap<>(); // net -> width drawn, where the routing narrowed it
    visible = new LinkedHashMap<>();
    for (int i = 0; i < board.layers.size(); i++) {
      visible.put(i, true);
    }
    Path2D.Double outline = new Path2D.Double(Path2D.WIND_EVEN_ODD); // the cutouts are holes
    ring(outline, board.outline.getExteriorRing(), true);
    for (int i = 0; i < board.outline.getNumInteriorRing(); i++) {
      ring(outline, board.outline.getInteriorRingN(i), true);
    }
    add(outline, Pen.hairline(new Color(0x7a8a7d)), BOARD, -10);
    for (Obstacle obs : board.obstacles) {
      Path2D.Double poly = new Path2D.Double();
      ring(poly, obs.shape.getExteriorRing(), true);
      add(poly, Pen.dashed(new Color(0xff4d4d)), new Color(58, 23, 23, 120), -5);
    }
    for (Pad pad : board.pads) {
      addPad(pad, false);
    }
    Pen pen = Pen.hairline(new Color(0x9fb3a5));
    for (Component comp : board.components) {
      Path2D.Double path = new Path2D.Double();
      lines(path, comp.outlines);
      Item item = add(path, pen, null, 5);
      item.setVisible(showOutlines);
      outlineItems.add(item);
      double[] box = comp.bounds();
      double cx = box != null ? (box[0] + box[2]) / 2 : comp.x;
      double cy = box != null ? (box[1] + box[3]) / 2 : comp.y;
      double size = box != null ? Math.min(box[2] - box[0], box[3] - box[1]) : 2.0;
      Item text = add(null, null, new Color(0xe8efe9), 65);
      text.text = comp.reference;
      double height = Math.min(1.6, Math.max(0.6, 0.3 * size)); // text height in mm
      LineMetrics lm = textFont.getLineMetrics(comp.reference, FRC);
      double rw = textFont.getStringBounds(comp.reference, FRC).getWidth();
      double rh = lm.getAscent() + lm.getDescent();
      double k = height / rh;
      text.k = k;
      text.ascent = lm.getAscent();
      text.tx = cx - rw * k / 2;
      text.ty = -cy - rh * k / 2;
      text.setVisible(showNames);
      nameItems.add(new NameItem(text, height));
    }
    fit();
    repaint();
  }

  private static void ring(Path2D path, LinearRing ring, boolean close) {
    Coordinate[] cs = ring.getCoordinates();
    for (int i = 0; i < cs.length; i++) {
      if (i == 0) {
        path.moveTo(cs[i].x, -cs[i].y);
      } else {
        path.lineTo(cs[i].x, -cs[i].y);
      }
    }
    if (close && cs.length > 0) {
      path.closePath();
    }
  }

  private static void lines(Path2D path, List<List<double[]>> lines) {
    for (List<double[]> line : lines) {
      if (line.isEmpty()) {
        continue;
      }
      path.moveTo(line.get(0)[0], -line.get(0)[1]);
      for (int i = 1; i < line.size(); i++) {
        path.lineTo(line.get(i)[0], -line.get(i)[1]);
      }
    }
  }

  public void setOutlinesVisible(boolean on) {
    showOutlines = on;
    levelOfDetail(true);
    if (!on) {
      dropSelection("part");
    }
    repaint();
  }

  public void setNamesVisible(boolean on) {
    showNames = on;
    levelOfDetail(true);
    repaint();
  }

  // -- drawing speed -------------------------------------------------------------

  /**
   * Draws the picture with the graphics card, or with the ordinary painter. Returns "" if it is now
   * as asked, else why the ordinary painter is in use. Never throws.
   *
   * <p>Qt can give one view an OpenGL viewport at any time. Java2D chooses its pipeline once, when
   * the program starts ({@code -Dsun.java2d.opengl=true}, which {@link App} sets when the settings
   * ask for it): so this only says whether the window is drawn by the OpenGL pipeline.
   */
  public String drawOnGpu(boolean on) {
    String why = "";
    if (on) {
      why = Gpu.why();
      on = why.isEmpty();
    }
    gpu = on;
    repaint();
    return why;
  }

  /** Matches what is drawn to the zoom: detail too small to see costs time and adds nothing. */
  void levelOfDetail(boolean force) {
    double scale = scale(); // pixels per millimetre
    for (NameItem n : nameItems) {
      n.item.setVisible(showNames && n.height * scale >= 7.0); // legible, or not drawn
    }
    for (Item item : outlineItems) {
      item.setVisible(showOutlines && scale >= 2.0);
    }
    for (Item item : detailItems) {
      item.setVisible(scale >= 6.0);
    }
    Rules rules = board != null ? board.rules : null;
    boolean now = rules != null && rules.baseWidth() * scale < 1.6; // traces about a pixel wide
    if (thin == null || now != thin || force) {
      thin = now;
      for (TraceItem t : traceItems) {
        if (t.width * scale < 1.6) {
          t.item.pen = Pen.hairline(t.color); // a hairline: by far the fastest thing to draw
        } else {
          t.item.pen = Pen.round(t.color, t.width);
        }
      }
    }
  }

  private void moving() {
    antialias = false;
    settle.restart();
  }

  private void settled() {
    antialias = true;
    repaint();
  }

  private void addPad(Pad pad, boolean live) {
    Path2D.Double poly = new Path2D.Double();
    ring(poly, pad.shape.getExteriorRing(), true);
    Color fill;
    if (pad.isVia) {
      fill = new Color(0xb8c2cc);
    } else if (pad.layers == null) {
      fill = new Color(0xd9b23c);
    } else {
      int first = Collections.min(pad.layers);
      fill = lighter(Color.decode(LAYER_COLORS[first % LAYER_COLORS.length]), 150);
    }
    Item item = add(poly, null, fill, 50);
    (live ? liveItems : staticItems).add(item);
    if (!live) {
      item.setVisible(padShown(pad));
      padItems.add(new PadItem(item, pad));
    }
    if (pad.isVia || pad.layers == null) {
      // The hole. A via's drill is a rule. A through-hole pad's is not in a DSN file at all, so it
      // is drawn at half the pad's smaller side: a sign that there is a hole, not its size.
      Envelope b = pad.shape.getEnvelopeInternal();
      double r =
          pad.isVia
              ? board.rules.viaDrill / 2.0
              : 0.25 * Math.min(b.getMaxX() - b.getMinX(), b.getMaxY() - b.getMinY());
      double[] c = pad.centre();
      Item hole =
          add(new Ellipse2D.Double(c[0] - r, -c[1] - r, 2 * r, 2 * r), null, BACKGROUND, 51);
      (live ? liveItems : staticItems).add(hole);
      if (!live) {
        hole.setVisible(padShown(pad));
        padItems.add(new PadItem(hole, pad));
      }
    }
  }

  // -- moving around ---------------------------------------------------------------

  /** Pixels per millimetre (Qt's {@code transform().m11()}). */
  public double scale() {
    return view.getScaleX();
  }

  /** The view's transform, scene to pixels. */
  public AffineTransform transform() {
    return new AffineTransform(view);
  }

  /** Show the whole board. */
  public void fit() {
    if (board == null) {
      return;
    }
    Envelope b = board.outline.getEnvelopeInternal();
    double x0 = b.getMinX();
    double y0 = b.getMinY();
    double x1 = b.getMaxX();
    double y1 = b.getMaxY();
    double pad = 0.03 * Math.max(x1 - x0, y1 - y0);
    fitPending = getWidth() <= 1 || getHeight() <= 1; // not laid out yet: again once it is
    int w = Math.max(1, getWidth());
    int h = Math.max(1, getHeight());
    double scale = Math.min(w / (x1 - x0 + 2 * pad), h / (y1 - y0 + 2 * pad));
    fitScale = scale;
    // centred on the board's middle
    view =
        new AffineTransform(
            scale, 0, 0, scale, w / 2.0 - scale * (x0 + x1) / 2, h / 2.0 + scale * (y0 + y1) / 2);
    levelOfDetail(false);
    repaint();
  }

  /** Zoom by {@code factor} keeping the scene point under {@code viewPos} (pixels) where it is. */
  public void zoomAt(Point2D viewPos, double factor) {
    double current = scale();
    // a quarter of the board .. about half a micron per pixel
    double lo = fitScale / 4.0;
    double hi = Math.max(fitScale * 400.0, 2000.0);
    factor = Math.max(lo / current, Math.min(hi / current, factor));
    if (Math.abs(factor - 1.0) < 1e-9) {
      return;
    }
    moving();
    Point2D before = mapToScene(viewPos);
    double s = current * factor;
    view =
        new AffineTransform(
            s, 0, 0, s, viewPos.getX() - s * before.getX(), viewPos.getY() - s * before.getY());
    levelOfDetail(false);
    repaint();
  }

  /** Move the picture by this many pixels. */
  public void panBy(double dx, double dy) {
    moving();
    view.preConcatenate(AffineTransform.getTranslateInstance(dx, dy));
    repaint();
  }

  /** The scene point at these view pixels. */
  public Point2D mapToScene(Point2D p) {
    try {
      return view.inverseTransform(p, null);
    } catch (NoninvertibleTransformException e) {
      return new Point2D.Double();
    }
  }

  /** The view pixel of this scene point (rounded, as Qt's {@code mapFromScene} gives a QPoint). */
  public Point mapFromScene(Point2D p) {
    Point2D q = view.transform(p, null);
    return new Point((int) Math.round(q.getX()), (int) Math.round(q.getY()));
  }

  private void wheel(MouseWheelEvent e) {
    // Qt's angle delta: 120 units a notch, positive away from the user. (Swing does not tell a
    // trackpad's pixels from a wheel's notches: a trackpad's small steps come as fractions.)
    double units = -e.getPreciseWheelRotation() * 120.0;
    zoomAt(e.getPoint(), Math.exp(ZOOM_PER_WHEEL_UNIT * units));
    e.consume();
  }

  private void mousePressed(MouseEvent e) {
    requestFocusInWindow();
    if (SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e)) {
      panFrom = e.getPoint();
      setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
    } else if (SwingUtilities.isLeftMouseButton(e)) {
      selectAt(mapToScene(e.getPoint()));
    }
    e.consume();
  }

  private void mouseMoved(MouseEvent e) {
    if (panFrom != null) {
      Point2D now = e.getPoint();
      panBy(now.getX() - panFrom.getX(), now.getY() - panFrom.getY());
      panFrom = now;
    }
    e.consume();
  }

  private void mouseReleased(MouseEvent e) {
    if (SwingUtilities.isRightMouseButton(e) || SwingUtilities.isMiddleMouseButton(e)) {
      panFrom = null;
      setCursor(null);
    }
    e.consume();
  }

  // -- selection -----------------------------------------------------------------

  /**
   * What is at this scene point: a pad, else a trace, else a part's outline. Highlights it and
   * tells the listeners ({@link #onSelected}).
   */
  public Picked selectAt(Point2D scenePos) {
    Picked info = selection = pick(scenePos.getX(), -scenePos.getY());
    highlight(info);
    emitSelected(info);
    return info;
  }

  /** A pad is drawn while any layer it is on is shown (a through-hole pad is on all of them). */
  boolean padShown(Pad pad) {
    if (pad.layers == null) {
      for (int layer = 0; layer < board.layers.size(); layer++) {
        if (visible.getOrDefault(layer, true)) {
          return true;
        }
      }
      return false;
    }
    for (int layer : pad.layers) {
      if (visible.getOrDefault(layer, true)) {
        return true;
      }
    }
    return false;
  }

  /** Clears the selection if it is one of {@code kinds} and has just been hidden. */
  private void dropSelection(String... kinds) {
    Picked info = selection;
    if (info == null || !List.of(kinds).contains(info.kind())) {
      return;
    }
    if (info.kind().equals("trace") && visible.getOrDefault(info.layerIndex(), true)) {
      return;
    }
    if ((info.kind().equals("pad") || info.kind().equals("via")) && padShown(info.pad())) {
      return;
    }
    selection = null;
    highlight(null);
    emitSelected(null);
  }

  /**
   * What is at board point (x, y). Only what is switched on can be picked (design section 23).
   * Detail that is merely too small to draw at this zoom still can.
   */
  public Picked pick(double x, double y) {
    Board board = this.board;
    if (board == null) {
      return null;
    }
    double reach = 5.0 / scale(); // five pixels, in mm
    org.locationtech.jts.geom.Point point = Geo.F.createPoint(new Coordinate(x, y));
    Map<Integer, String> names = board.netNames;
    for (Pad pad : board.pads) {
      if (padShown(pad) && pad.shape.contains(point)) {
        Component owner = null;
        for (Component c : board.components) {
          if (c.pads.contains(pad.padId)) {
            owner = c;
            break;
          }
        }
        Envelope b = pad.shape.getEnvelopeInternal();
        String layers;
        if (pad.layers == null) {
          layers = "all";
        } else {
          List<String> ls = new ArrayList<>();
          for (int i : pad.layers.stream().sorted().toList()) {
            ls.add(board.layers.get(i));
          }
          layers = String.join(", ", ls);
        }
        List<double[]> ring = new ArrayList<>();
        for (Coordinate c : pad.shape.getExteriorRing().getCoordinates()) {
          ring.add(new double[] {c.x, c.y});
        }
        return new Picked(pad.isVia ? "via" : "pad")
            .put(
                "name",
                pad.name != null && !pad.name.isEmpty() ? pad.name : String.valueOf(pad.padId))
            .put("net", pad.netId >= 0 ? names.getOrDefault(pad.netId, "") : "(not connected)")
            .put("layers", layers)
            .put(
                "size",
                Py.formatFixed(b.getMaxX() - b.getMinX(), 2)
                    + " × "
                    + Py.formatFixed(b.getMaxY() - b.getMinY(), 2)
                    + " mm")
            .put(
                "part",
                owner != null && owner.value != null && !owner.value.isEmpty()
                    ? owner.reference + " (" + owner.value + ")"
                    : (owner != null ? owner.reference : ""))
            .put("outline", List.of(ring))
            .put("pad", pad);
      }
    }
    List<Events.Wire> wires = last != null ? last.wires() : List.of();
    int bestIndex = -1;
    double bestD = 0;
    for (int index = 0; index < wires.size(); index++) {
      Events.Wire w = wires.get(index);
      int layer = w.layer();
      if (!visible.getOrDefault(layer, true)) {
        continue;
      }
      double limit = Math.max(reach, board.rules.width(w.net()) / 2.0);
      List<double[]> pts = w.points();
      for (int i = 0; i + 1 < pts.size(); i++) {
        double ax = pts.get(i)[0];
        double ay = pts.get(i)[1];
        double bx = pts.get(i + 1)[0];
        double by = pts.get(i + 1)[1];
        if (Math.min(ax, bx) - limit > x
            || Math.max(ax, bx) + limit < x
            || Math.min(ay, by) - limit > y
            || Math.max(ay, by) + limit < y) {
          continue;
        }
        double dx = bx - ax;
        double dy = by - ay;
        double n2 = dx * dx + dy * dy;
        double t =
            n2 == 0 ? 0.0 : Math.min(1.0, Math.max(0.0, ((x - ax) * dx + (y - ay) * dy) / n2));
        double d = Geo.hypot(x - ax - t * dx, y - ay - t * dy);
        if (d <= limit
            && (bestIndex < 0
                || d < bestD
                || (d == bestD && layer < wires.get(bestIndex).layer()))) {
          bestD = d;
          bestIndex = index;
        }
      }
    }
    if (bestIndex >= 0) {
      Events.Wire w = wires.get(bestIndex);
      int net = w.net();
      double length = length(w.points());
      Py.Sum total = new Py.Sum();
      int same = 0;
      for (Events.Wire o : wires) {
        if (o.net() == net) {
          same++;
          List<double[]> p = o.points();
          for (int i = 0; i + 1 < p.size(); i++) {
            total.add(Geo.hypot(p.get(i + 1)[0] - p.get(i)[0], p.get(i + 1)[1] - p.get(i)[1]));
          }
        }
      }
      Picked info =
          new Picked("trace")
              .put("net", names.getOrDefault(net, String.valueOf(net)))
              .put("layer", board.layers.get(w.layer()))
              .put(
                  "length",
                  Py.formatFixed(length, 2)
                      + " mm"
                      + (last.rough() ? " (rough, still routing)" : ""))
              .put("width", Py.formatG(board.rules.width(net)) + " mm")
              .put("net total", Py.formatFixed(total.value(), 2) + " mm in " + same + " trace(s)")
              .put("outline", List.of(w.points()))
              .put("trace", true)
              .put("layer index", w.layer());
      for (var e : wireInfo.getOrDefault(bestIndex, Map.of()).entrySet()) {
        info.put(e.getKey(), e.getValue());
      }
      return info;
    }
    Component found = null;
    double foundArea = 0;
    if (showOutlines) {
      for (Component comp : board.components) {
        double[] box = comp.bounds();
        if (box != null && box[0] <= x && x <= box[2] && box[1] <= y && y <= box[3]) {
          double area = (box[2] - box[0]) * (box[3] - box[1]);
          if (found == null || area < foundArea) {
            found = comp;
            foundArea = area;
          }
        }
      }
    }
    if (found != null) {
      Component comp = found;
      return new Picked("part")
          .put("name", comp.reference)
          .put("value", comp.value != null && !comp.value.isEmpty() ? comp.value : "(none)")
          .put("footprint", comp.footprint)
          .put("side", comp.side)
          .put("position", Py.formatFixed(comp.x, 2) + ", " + Py.formatFixed(comp.y, 2) + " mm")
          .put("rotation", Py.formatG(comp.rotation) + "°")
          .put("pads", String.valueOf(comp.pads.size()))
          .put("outline", comp.outlines);
    }
    return null;
  }

  /** The length of a polyline (Python's compensated {@code sum} of {@code math.dist}). */
  static double length(List<double[]> pts) {
    Py.Sum s = new Py.Sum();
    for (int i = 0; i + 1 < pts.size(); i++) {
      s.add(Geo.hypot(pts.get(i + 1)[0] - pts.get(i)[0], pts.get(i + 1)[1] - pts.get(i)[1]));
    }
    return s.value();
  }

  public void highlight(Picked info) {
    remove(selectionItems);
    selectionItems.clear();
    repaint();
    if (info == null) {
      return;
    }
    Path2D.Double path = new Path2D.Double();
    lines(path, info.outline());
    // three pixels at any zoom
    Color yellow = new Color(0xffe45c);
    Pen pen = new Pen(yellow, 3, true, false, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_BEVEL);
    selectionItems.add(add(path, pen, null, 90));
  }

  // -- traces ------------------------------------------------------------------------

  public void showRouting(List<Events.Wire> wires, List<double[][]> open) {
    showRouting(new Routing(wires, open));
  }

  /**
   * Draws a routing: {@code wires} (layer, net, points), {@code teardrops} (layer, outline), {@code
   * vias} centres or Pads; {@code changed}: wires just placed or rerouted, drawn highlighted on
   * top.
   */
  public void showRouting(Routing r) {
    last = r;
    remove(liveItems);
    liveItems.clear();
    repaint();
    if (board == null) {
      return;
    }
    Rules rules = board.rules;
    traceItems.clear();
    detailItems.clear();
    int layers = board.layers.size();
    List<Events.Wire> shown = new ArrayList<>();
    List<List<double[]>> lines = new ArrayList<>();
    for (Events.Wire w : r.wires()) {
      if (visible.getOrDefault(w.layer(), true) && w.points().size() >= 2) {
        shown.add(w);
        lines.add(w.points());
      }
    }
    // (arcs come in finer steps than a screen shows)
    List<List<double[]>> thinned = lines.isEmpty() ? List.of() : Context.thin(lines, Context.DRAWN);
    for (int i = 0; i < shown.size(); i++) {
      Events.Wire w = shown.get(i);
      List<double[]> pts = thinned.get(i);
      Path2D.Double path = new Path2D.Double();
      path.moveTo(pts.get(0)[0], -pts.get(0)[1]);
      for (int j = 1; j < pts.size(); j++) {
        path.lineTo(pts.get(j)[0], -pts.get(j)[1]);
      }
      Color base = Color.decode(LAYER_COLORS[w.layer() % LAYER_COLORS.length]);
      Color color =
          new Color(base.getRed(), base.getGreen(), base.getBlue(), r.rough() ? 150 : 225);
      // back layers below, the front on top
      Item item = add(path, null, null, 10 + (layers - w.layer()));
      liveItems.add(item);
      // The rough picture while routing is redrawn twice a second: always as hairlines, which draw
      // 25 times faster than traces at their width.
      traceItems.add(
          new TraceItem(
              item, r.rough() ? 0.0 : widths.getOrDefault(w.net(), rules.width(w.net())), color));
    }
    if (!r.changed().isEmpty()) {
      Path2D.Double glow = new Path2D.Double();
      for (Events.Wire w : r.changed()) {
        List<double[]> pts = w.points();
        if (visible.getOrDefault(w.layer(), true) && pts.size() >= 2) {
          glow.moveTo(pts.get(0)[0], -pts.get(0)[1]);
          for (int j = 1; j < pts.size(); j++) {
            glow.lineTo(pts.get(j)[0], -pts.get(j)[1]);
          }
        }
      }
      Pen pen = Pen.round(new Color(255, 255, 200, 230), rules.baseWidth() * 0.6);
      liveItems.add(add(glow, pen, null, 40));
    }
    Map<Integer, Path2D.Double> drops = new LinkedHashMap<>();
    for (Drop d : r.teardrops()) {
      if (visible.getOrDefault(d.layer(), true) && !d.outline().isEmpty()) {
        Path2D.Double path =
            drops.computeIfAbsent(d.layer(), k -> new Path2D.Double(Path2D.WIND_NON_ZERO));
        List<double[]> o = d.outline();
        path.moveTo(o.get(0)[0], -o.get(0)[1]);
        for (int j = 1; j < o.size(); j++) {
          path.lineTo(o.get(j)[0], -o.get(j)[1]);
        }
        path.closePath();
      }
    }
    for (var e : drops.entrySet()) {
      Color base = Color.decode(LAYER_COLORS[e.getKey() % LAYER_COLORS.length]);
      Color color = new Color(base.getRed(), base.getGreen(), base.getBlue(), 225);
      Item item = add(e.getValue(), null, color, 10 + (layers - e.getKey()));
      liveItems.add(item);
      detailItems.add(item);
    }
    if (!r.open().isEmpty()) {
      Path2D.Double air = new Path2D.Double();
      for (double[][] pair : r.open()) {
        air.moveTo(pair[0][0], -pair[0][1]);
        air.lineTo(pair[1][0], -pair[1][1]);
      }
      liveItems.add(add(air, Pen.dashed(new Color(255, 255, 255, 170)), null, 60));
    }
    Set<List<Double>> known = new HashSet<>();
    for (Pad p : board.pads) {
      known.add(key(p.centre()));
    }
    for (Object via : r.vias()) {
      if (via instanceof Pad pad) {
        if (!known.contains(key(pad.centre()))) {
          addPad(pad, true);
        }
      } else {
        double[] c = (double[]) via;
        if (!known.contains(key(c))) {
          double rad = rules.viaDiameter / 2.0;
          liveItems.add(
              add(
                  new Ellipse2D.Double(c[0] - rad, -c[1] - rad, 2 * rad, 2 * rad),
                  null,
                  new Color(0xb8c2cc),
                  50));
        }
      }
    }
    for (Drc.Violation v : r.violations()) {
      double rad = 4 * rules.pitch();
      liveItems.add(
          add(
              new Ellipse2D.Double(v.at[0] - rad, -v.at[1] - rad, 2 * rad, 2 * rad),
              Pen.hairline(new Color(0xff00ff)),
              null,
              70));
    }
    levelOfDetail(true);
  }

  private static List<Double> key(double[] c) {
    return List.of(c[0], c[1]);
  }

  public void setLayerVisible(int layer, boolean on) {
    visible.put(layer, on);
    for (PadItem p : padItems) {
      p.item.setVisible(padShown(p.pad));
    }
    if (last != null) {
      showRouting(last);
    }
    if (!on) {
      dropSelection("trace", "pad", "via");
    }
    repaint();
  }

  // -- painting ------------------------------------------------------------------------

  @Override
  protected void paintComponent(Graphics g0) {
    Graphics2D g = (Graphics2D) g0.create();
    try {
      g.setColor(BACKGROUND);
      g.fillRect(0, 0, getWidth(), getHeight());
      paintScene(g);
    } finally {
      g.dispose();
    }
  }

  /** Paints the items onto {@code g} (whose origin is the view's top left corner). */
  void paintScene(Graphics2D g) {
    if (!sorted) {
      items.sort(ORDER);
      sorted = true;
    }
    Object aa = antialias ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF;
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING,
        antialias
            ? RenderingHints.VALUE_TEXT_ANTIALIAS_ON
            : RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.setRenderingHint(
        RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.transform(view);
    double scale = scale();
    for (Item it : items) {
      if (!it.visible) {
        continue;
      }
      if (it.text != null) {
        AffineTransform t = g.getTransform();
        g.translate(it.tx, it.ty);
        g.scale(it.k, it.k);
        g.setFont(textFont);
        g.setColor(it.fill);
        g.drawString(it.text, 0f, it.ascent);
        g.setTransform(t);
        continue;
      }
      if (it.fill != null) {
        g.setColor(it.fill);
        g.fill(it.shape);
      }
      if (it.pen != null) {
        g.setColor(it.pen.color());
        g.setStroke(it.pen.stroke(scale));
        g.draw(it.shape);
      }
    }
  }

  // -- colours -------------------------------------------------------------------------

  /**
   * Qt's {@code QColor.lighter(factor)}: the value (HSV) times factor / 100, and where that passes
   * the top, the saturation lowered by as much. In Qt's 16-bit HSV, so the result is Qt's to the
   * bit.
   */
  static Color lighter(Color c, int factor) {
    final int max = 0xffff;
    float r = c.getRed() * 0x101 / (float) max;
    float g = c.getGreen() * 0x101 / (float) max;
    float b = c.getBlue() * 0x101 / (float) max;
    float hi = Math.max(r, Math.max(g, b));
    float lo = Math.min(r, Math.min(g, b));
    float delta = hi - lo;
    int value = Math.round(hi * max);
    int hue;
    int sat;
    if (Math.abs(delta) <= 0.000001f) {
      hue = max; // achromatic
      sat = 0;
    } else {
      sat = Math.round((delta / hi) * max);
      float h;
      if (r == hi) {
        h = (g - b) / delta;
      } else if (g == hi) {
        h = 2.0f + (b - r) / delta;
      } else {
        h = 4.0f + (r - g) / delta;
      }
      h *= 60.0f;
      if (h < 0.0f) {
        h += 360.0f;
      }
      hue = Math.round(h * 100.0f);
    }
    long v = (long) factor * value / 100;
    if (v > max) {
      sat -= (int) (v - max);
      if (sat < 0) {
        sat = 0;
      }
      v = max;
    }
    float rr;
    float gg;
    float bb;
    float vv = v / (float) max;
    if (sat == 0 || hue == max) {
      rr = gg = bb = vv;
    } else {
      float h = hue == 36000 ? 0 : hue / 6000.0f;
      float s = sat / (float) max;
      int i = (int) h;
      float f = h - i;
      float p = vv * (1.0f - s);
      if ((i & 1) != 0) {
        float q = vv * (1.0f - (s * f));
        switch (i) {
          case 1 -> {
            rr = q;
            gg = vv;
            bb = p;
          }
          case 3 -> {
            rr = p;
            gg = q;
            bb = vv;
          }
          default -> {
            rr = vv;
            gg = p;
            bb = q;
          }
        }
      } else {
        float t = vv * (1.0f - (s * (1.0f - f)));
        switch (i) {
          case 0 -> {
            rr = vv;
            gg = t;
            bb = p;
          }
          case 2 -> {
            rr = p;
            gg = vv;
            bb = t;
          }
          default -> {
            rr = t;
            gg = p;
            bb = vv;
          }
        }
      }
    }
    return new Color(
        div257(Math.round(rr * max)), div257(Math.round(gg * max)), div257(Math.round(bb * max)));
  }

  /** Qt's 16-bit channel to 8 bits ({@code qt_div_257}). */
  private static int div257(int x) {
    return (x - (x >> 8) + 0x80) >> 8;
  }
}
