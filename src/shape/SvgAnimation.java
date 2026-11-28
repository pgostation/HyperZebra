import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.FlatteningPathIterator;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The animations of an imported SVG: SMIL ({@code animate}, {@code animateTransform}, {@code animateMotion}, {@code set})
 * and CSS ({@code @keyframes} with {@code animation}). {@link ShapeSvg} flattens every element into shapes; this class
 * follows each shape's element and its ancestors through time and samples what the card timeline can show (position,
 * rotation, scale, opacity, visible, fill and stroke colours) into {@link Show.Motion}s of one card timeline. What the
 * timeline cannot show (gradient stops, shape morphing, dash offsets, events) is counted in {@link #unsupported}.
 */
final class SvgAnimation {
    /** Begin instances further than this (seconds) are not looked at. */
    static final double HORIZON = 120;
    static final int MAX_BEGINS = 500;
    static final int STEP_MS = 20;
    static final int MAX_LOOP_MS = 120_000, MAX_LENGTH_MS = 600_000;
    private static final Pattern NUMBER = Pattern.compile("[-+]?(?:\\d*\\.\\d+|\\d+\\.?\\d*)(?:[eE][-+]?\\d+)?");
    private static final Pattern FUNCTION = Pattern.compile("([A-Za-z][A-Za-z0-9]*)\\s*\\(([^)]*)\\)");
    private static final Pattern NUMBER_UNIT = Pattern.compile("([-+]?(?:\\d*\\.\\d+|\\d+\\.?\\d*)(?:[eE][-+]?\\d+)?)([a-zA-Z%]*)");

    /** Names of animated attributes or CSS properties that could not be converted, with how often. */
    final Map<String,Integer> unsupported = new LinkedHashMap<>();
    private final Map<Element,List<Smil>> smil = new IdentityHashMap<>();
    private final Map<Element,List<CssAnim>> css = new IdentityHashMap<>();
    private final Map<Element,Map<String,String>> declarations = new IdentityHashMap<>();
    private final Map<Element,Rectangle2D> boxes = new IdentityHashMap<>();
    private final List<Timed> timed = new ArrayList<>();
    private final Sheet sheet;
    private final Rectangle2D viewBox;
    private final Function<Element,Shape> geometry;
    /** A fill or stroke value as a colour (a gradient's first colour), null for none. */
    private final Function<String,java.awt.Color> paint;

    SvgAnimation(Element root, Map<String,Element> ids, Rectangle2D viewBox, Function<Element,Shape> geometry,
                 Function<String,java.awt.Color> paint) {
        this.viewBox = viewBox;
        this.geometry = geometry;
        this.paint = paint;
        StringBuilder styles = new StringBuilder();
        NodeList all = root.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            if (name(e).equals("style")) styles.append(e.getTextContent()).append('\n');
        }
        sheet = Sheet.parse(styles.toString());
        int order = 0;
        List<Smil> list = new ArrayList<>();
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            String tag = name(e);
            if (tag.equals("animateColor")) tag = "animate";
            if (!tag.equals("animate") && !tag.equals("animateTransform") && !tag.equals("animateMotion") && !tag.equals("set")) continue;
            Element target = target(e, ids);
            if (target == null) continue;
            Smil a = Smil.of(e, tag, target, ids, order++, this);
            if (a == null) continue;
            list.add(a);
        }
        resolveBegins(list);
        for (Smil a : list) {
            if (a.timing.begins.length == 0) { note("begin=\"" + a.source.getAttribute("begin").strip() + "\""); continue; }
            smil.computeIfAbsent(a.target, k -> new ArrayList<>()).add(a);
            timed.add(a);
        }
        if (!sheet.keyframes.isEmpty())
            for (int i = 0; i < all.getLength(); i++) {
                Element e = (Element) all.item(i);
                List<CssAnim> anims = CssAnim.of(declarations(e), sheet, this);
                if (anims.isEmpty()) continue;
                css.put(e, anims);
                timed.addAll(anims);
            }
    }

    boolean any() { return !timed.isEmpty(); }

    private void note(String what) {
        if (what == null || what.isBlank()) what = "?";
        unsupported.merge(what.strip(), 1, Integer::sum);
    }

    static String name(Element e) { return e.getLocalName() != null ? e.getLocalName() : e.getTagName(); }

    private static String href(Element e) {
        String href = e.getAttribute("href");
        if (href.isEmpty()) href = e.getAttributeNS("http://www.w3.org/1999/xlink", "href");
        return href.strip();
    }

    private static Element target(Element animation, Map<String,Element> ids) {
        String href = href(animation);
        if (href.startsWith("#")) return ids.get(href.substring(1));
        Node parent = animation.getParentNode();
        return parent instanceof Element p ? p : null;
    }

    /** The element's CSS declarations: matching rules of its {@code <style>} sheets, then its style attribute. */
    Map<String,String> declarations(Element e) {
        Map<String,String> result = declarations.get(e);
        if (result != null) return result;
        result = new HashMap<>(sheet.matching(e));
        result.putAll(Sheet.declarations(e.getAttribute("style")));
        declarations.put(e, result);
        return result;
    }

    /** The rules of the sheets only (the style attribute is read by ShapeSvg itself). */
    Map<String,String> ruleDeclarations(Element e) { return sheet.matching(e); }

    // ------------------------------------------------------------------------------------------------ the time plan

    /** The part of the SVG's time the timeline shows: from start (seconds) for lengthMs, looped or once. */
    record Plan(double start, int lengthMs, boolean loop, TreeSet<Integer> breaks) {}

    Plan plan() {
        List<Long> periods = new ArrayList<>();
        double start = 0, end = 0;
        for (Timed t : timed) {
            double period = t.timing().period();
            if (period > 0) {
                periods.add(Math.max(10, Math.round(period * 100)) * 10);
                start = Math.max(start, t.timing().steadyFrom(period));
            } else {
                double last = t.timing().lastEnd();
                if (Double.isFinite(last)) end = Math.max(end, last);
                else end = Math.max(end, t.timing().begins[t.timing().begins.length - 1]);
            }
        }
        boolean loop = !periods.isEmpty();
        long length;
        if (loop) {
            long lcm = periods.get(0), longest = periods.get(0);
            for (long p : periods) {
                longest = Math.max(longest, p);
                long g = gcd(lcm, p);
                lcm = lcm / g * p;
                if (lcm > MAX_LOOP_MS) { lcm = -1; break; }
            }
            length = lcm > 0 ? lcm : Math.min(longest, MAX_LENGTH_MS);
        } else {
            start = 0;
            length = Math.max(100, Math.min(MAX_LENGTH_MS, (long) Math.ceil(end * 1000)));
        }
        int ms = (int) Math.max(1, length);
        TreeSet<Integer> breaks = new TreeSet<>();
        for (Timed t : timed) t.timing().breaks(t.cuts(), start, ms, breaks);
        return new Plan(start, ms, loop, breaks);
    }

    private static long gcd(long a, long b) { while (b != 0) { long t = a % b; a = b; b = t; } return a; }

    // ------------------------------------------------------------------------------------------------ layers

    /** One element on the way from the root to a shape, with what it animates. */
    Layer layer(Layer parent, Element e) { return new Layer(parent, e); }

    final class Layer {
        final Layer parent;
        final Element element;
        final String tag;
        final List<Smil> smil;
        final List<CssAnim> css;
        final Map<String,String> decls;
        /** Attribute values the shape's geometry is made from (an animated size of 0 uses its largest value). */
        final Map<String,String> overrides = new HashMap<>();
        private List<Fn> baseTransform;
        private Rectangle2D box;
        private final boolean ownAnimated, ownOpacity, ownVisibility;
        final boolean animated, opacityAnimated, visibilityAnimated, fillAnimated, strokeAnimated;

        Layer(Layer parent, Element e) {
            this.parent = parent;
            this.element = e;
            this.tag = name(e);
            this.smil = SvgAnimation.this.smil.getOrDefault(e, List.of());
            this.css = SvgAnimation.this.css.getOrDefault(e, List.of());
            this.decls = declarations(e);
            boolean opacity = false, visibility = false;
            for (Smil a : smil) {
                if (a.attribute.equals("opacity")) opacity = true;
                if (a.attribute.equals("display") || a.attribute.equals("visibility")) visibility = true;
            }
            for (CssAnim a : css) if (a.has("opacity")) opacity = true;
            boolean fill = false, stroke = false;
            for (Smil a : smil) {
                if (a.attribute.equals("fill") || a.attribute.equals("fill-opacity")) fill = true;
                if (a.attribute.equals("stroke") || a.attribute.equals("stroke-opacity")) stroke = true;
            }
            for (CssAnim a : css) {
                if (a.has("fill") || a.has("fill-opacity")) fill = true;
                if (a.has("stroke") || a.has("stroke-opacity")) stroke = true;
            }
            for (Smil a : smil) {
                if (!a.kind.equals("animate") && !a.kind.equals("set")) continue;
                String n = a.attribute;
                if (!n.equals("r") && !n.equals("rx") && !n.equals("ry") && !n.equals("width") && !n.equals("height")) continue;
                if (number(n, 0) != 0) continue;
                double max = 0;
                for (double[] v : a.values.numbers) if (v.length > 0) max = Math.max(max, v[0]);
                if (max > 0) overrides.put(n, OShape.num(max));
            }
            ownAnimated = !smil.isEmpty() || !css.isEmpty();
            ownOpacity = opacity;
            ownVisibility = visibility;
            animated = ownAnimated || parent != null && parent.animated;
            opacityAnimated = ownOpacity || parent != null && parent.opacityAnimated;
            visibilityAnimated = ownVisibility || parent != null && parent.visibilityAnimated;
            fillAnimated = fill || parent != null && parent.fillAnimated;
            strokeAnimated = stroke || parent != null && parent.strokeAnimated;
        }

        private double number(String attribute, double fallback) {
            String v = overrides.get(attribute);
            if (v == null) v = element.getAttribute(attribute);
            if (v.isBlank()) return fallback;
            Matcher m = NUMBER.matcher(v);
            return m.find() ? Double.parseDouble(m.group()) : fallback;
        }

        /** The element's own transform: animateMotion, then transform (CSS or attribute, with animations), then geometry. */
        AffineTransform local(double t) {
            AffineTransform m = new AffineTransform();
            if (!Double.isNaN(t))
                for (int i = smil.size() - 1; i >= 0; i--) {
                    Smil a = smil.get(i);
                    if (!a.kind.equals("animateMotion")) continue;
                    AffineTransform motion = a.motion(t);
                    if (motion != null) { m.concatenate(motion); break; }
                }
            m.concatenate(transform(t));
            m.concatenate(geometry(t));
            return m;
        }

        private AffineTransform transform(double t) {
            Rectangle2D box = box();
            if (baseTransform == null) {
                String cssTransform = decls.get("transform");
                baseTransform = Fn.parse(cssTransform != null && !cssTransform.isBlank() ? cssTransform : element.getAttribute("transform"), box);
            }
            List<Fn> fns = null;
            if (!Double.isNaN(t))
                for (int i = css.size() - 1; i >= 0 && fns == null; i--) fns = css.get(i).transform(t, baseTransform, box);
            if (fns == null) fns = baseTransform;
            AffineTransform m = Fn.matrix(fns);
            Point2D origin = origin();
            if (origin.getX() != 0 || origin.getY() != 0) {
                AffineTransform o = AffineTransform.getTranslateInstance(origin.getX(), origin.getY());
                o.concatenate(m);
                o.translate(-origin.getX(), -origin.getY());
                m = o;
            }
            if (!Double.isNaN(t))
                for (Smil a : smil) {
                    if (!a.kind.equals("animateTransform")) continue;
                    double p = a.timing.progress(t);
                    if (Double.isNaN(p)) continue;
                    AffineTransform step = a.transformValue(p);
                    if (a.additive) m.concatenate(step); else m = step;
                }
            return m;
        }

        private boolean fillBox() {
            String b = decls.getOrDefault("transform-box", element.getAttribute("transform-box")).strip();
            return !b.isEmpty() && !b.equals("view-box");
        }

        private Rectangle2D box() {
            if (box == null) box = fillBox() ? bbox(element) : viewBox;
            return box;
        }

        private Point2D origin() {
            String value = decls.get("transform-origin");
            if (value == null || value.isBlank()) value = element.getAttribute("transform-origin");
            Rectangle2D box = box();
            if (value.isBlank()) return new Point2D.Double(box.getX(), box.getY());
            String[] parts = value.strip().toLowerCase(Locale.ROOT).split("\\s+");
            String x = "0", y = "0";
            if (parts.length == 1) {
                if (parts[0].equals("top") || parts[0].equals("bottom")) { x = "center"; y = parts[0]; }
                else { x = parts[0]; y = "center"; }
            } else {
                x = parts[0]; y = parts[1];
                if (x.equals("top") || x.equals("bottom") || y.equals("left") || y.equals("right")) { String s = x; x = y; y = s; }
            }
            return new Point2D.Double(box.getX() + originPart(x, box.getWidth()), box.getY() + originPart(y, box.getHeight()));
        }

        private AffineTransform geometry(double t) {
            switch (tag) {
                case "use": return AffineTransform.getTranslateInstance(value("x", t), value("y", t));
                case "text": return AffineTransform.getTranslateInstance(value("x", t) - number("x", 0), value("y", t) - number("y", 0));
                case "rect": case "image": return box(t, "x", "y", "width", "height", false);
                case "circle": return box(t, "cx", "cy", "r", "r", true);
                case "ellipse": return box(t, "cx", "cy", "rx", "ry", true);
                default: return new AffineTransform();
            }
        }

        private AffineTransform box(double t, String xa, String ya, String wa, String ha, boolean centred) {
            if (Double.isNaN(t)) return new AffineTransform();
            double x0 = number(xa, 0), y0 = number(ya, 0), w0 = number(wa, 0), h0 = number(ha, 0);
            double x = value(xa, t), y = value(ya, t), w = value(wa, t), h = value(ha, t);
            AffineTransform m = AffineTransform.getTranslateInstance(x, y);
            m.scale(w0 == 0 ? 1 : w / w0, h0 == 0 ? 1 : h / h0);
            m.translate(-x0, -y0);
            return m;
        }

        /** An attribute's value at t (NaN: the base value), SMIL animations applied in order. */
        private double value(String attribute, double t) {
            if (Double.isNaN(t)) return number(attribute, 0);
            double base = length(element.getAttribute(attribute), 0); // the attribute itself, not a size made up for the geometry
            double v = base;
            for (Smil a : smil) {
                if (!a.attribute.equals(attribute) || a.kind.equals("animateTransform") || a.kind.equals("animateMotion")) continue;
                double p = a.timing.progress(t);
                if (Double.isNaN(p)) continue;
                double n = a.number(p, base);
                v = a.additive ? v + n : n;
            }
            return v;
        }

        private double ownOpacity(double t) {
            String raw = decls.getOrDefault("opacity", element.getAttribute("opacity"));
            double base = raw.isBlank() ? 1 : length(raw, 1);
            if (raw.strip().endsWith("%")) base /= 100;
            if (!ownOpacity || Double.isNaN(t)) return clamp01(base);
            double v = base;
            for (Smil a : smil) {
                if (!a.attribute.equals("opacity")) continue;
                double p = a.timing.progress(t);
                if (Double.isNaN(p)) continue;
                double n = a.number(p, base);
                v = a.additive ? v + n : n;
            }
            for (int i = css.size() - 1; i >= 0; i--) {
                Double n = css.get(i).number("opacity", t, base);
                if (n != null) { v = n; break; }
            }
            return clamp01(v);
        }

        /**
         * The fill or stroke colour {r, g, b, a} at t as SVG inherits it: this element's own (its animation, or what it
         * sets), else its parent's; null when nothing on the way sets it.
         */
        double[] paint(String attribute, double t) {
            double[] own = ownPaint(attribute, t);
            if (own != null) return own;
            return parent == null ? null : parent.paint(attribute, t);
        }

        private double[] ownPaint(String attribute, double t) {
            String raw = decls.getOrDefault(attribute, element.getAttribute(attribute)).strip();
            double[] stated = raw.isEmpty() || raw.equals("inherit") ? null : rgba(raw);
            double[] base = stated;
            if (Double.isNaN(t)) return stated;
            double[] v = stated;
            for (Smil a : smil) {
                if (!a.attribute.equals(attribute)) continue;
                double p = a.timing.progress(t);
                if (Double.isNaN(p)) continue;
                if (base == null) base = parent == null ? rgba("black") : orBlack(parent.paint(attribute, t));
                v = a.colour(p, base);
            }
            for (int i = css.size() - 1; i >= 0; i--) {
                if (!css.get(i).has(attribute)) continue;
                double[] c = css.get(i).colour(attribute, t, v != null ? v : parent == null ? rgba("black") : orBlack(parent.paint(attribute, t)), SvgAnimation.this);
                if (c != null) { v = c; break; }
            }
            return v;
        }

        /** fill-opacity or stroke-opacity at t, inherited like the colour. */
        double paintOpacity(String attribute, double t) {
            String raw = decls.getOrDefault(attribute, element.getAttribute(attribute)).strip();
            boolean stated = !raw.isEmpty() && !raw.equals("inherit");
            double base = stated ? length(raw, 1) * (raw.endsWith("%") ? 0.01 : 1) : Double.NaN;
            double v = base;
            if (!Double.isNaN(t)) {
                for (Smil a : smil) {
                    if (!a.attribute.equals(attribute)) continue;
                    double p = a.timing.progress(t);
                    if (Double.isNaN(p)) continue;
                    double b = Double.isNaN(v) ? (parent == null ? 1 : parent.paintOpacity(attribute, t)) : v;
                    double n = a.number(p, b);
                    v = a.additive ? b + n : n;
                }
                for (int i = css.size() - 1; i >= 0; i--) {
                    double b = Double.isNaN(v) ? (parent == null ? 1 : parent.paintOpacity(attribute, t)) : v;
                    Double n = css.get(i).number(attribute, t, b);
                    if (n != null) { v = n; break; }
                }
            }
            if (!Double.isNaN(v)) return clamp01(v);
            return parent == null ? 1 : parent.paintOpacity(attribute, t);
        }

        /** The product of the opacities from the root to here. */
        double opacity(double t) { return ownOpacity(t) * (parent == null ? 1 : parent.opacity(t)); }

        private String word(String attribute, double t) {
            String base = decls.getOrDefault(attribute, element.getAttribute(attribute)).strip();
            if (Double.isNaN(t)) return base;
            String v = base;
            for (Smil a : smil) {
                if (!a.attribute.equals(attribute)) continue;
                double p = a.timing.progress(t);
                if (Double.isNaN(p)) continue;
                String w = a.word(p);
                if (w != null) v = w.strip();
            }
            return v;
        }

        /** Whether the element shows at t: no display none on the way, and the nearest visibility is not hidden. */
        boolean visible(double t) {
            String visibility = null;
            for (Layer l = this; l != null; l = l.parent) {
                if (l.word("display", t).equals("none")) return false;
                if (visibility == null) {
                    String v = l.word("visibility", t);
                    if (!v.isEmpty() && !v.equals("inherit")) visibility = v;
                }
            }
            return visibility == null || !visibility.equals("hidden") && !visibility.equals("collapse");
        }

        /** The full transform from this element's user space to the card at t (NaN: no animation). */
        AffineTransform full(AffineTransform root, double t) {
            AffineTransform m = parent == null ? new AffineTransform(root) : parent.full(root, t);
            m.concatenate(local(t));
            return m;
        }
    }

    private static double originPart(String v, double size) {
        switch (v) {
            case "left": case "top": return 0;
            case "center": return size / 2;
            case "right": case "bottom": return size;
            default:
                Matcher m = NUMBER_UNIT.matcher(v);
                if (!m.matches()) return 0;
                double n = Double.parseDouble(m.group(1));
                return m.group(2).equals("%") ? size * n / 100 : n;
        }
    }

    /** The element's bounding box in its own user space (before its transform). */
    Rectangle2D bbox(Element e) {
        Rectangle2D cached = boxes.get(e);
        if (cached != null) return cached;
        Rectangle2D result = null;
        Shape own = geometry.apply(e);
        if (own != null) result = own.getBounds2D();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element child)) continue;
            String tag = name(child);
            if (tag.equals("defs") || tag.equals("style") || tag.equals("title") || tag.equals("desc")) continue;
            Rectangle2D inner = bbox(child);
            if (inner.isEmpty() && inner.getX() == 0 && inner.getY() == 0) continue;
            Map<String,String> d = declarations(child);
            String transform = d.get("transform");
            AffineTransform m = Fn.matrix(Fn.parse(transform != null ? transform : child.getAttribute("transform"), viewBox));
            Rectangle2D moved = m.createTransformedShape(inner).getBounds2D();
            if (result == null) result = moved; else result.add(moved);
        }
        if (result == null) result = new Rectangle2D.Double();
        boxes.put(e, result);
        return result;
    }

    /** A fill/stroke value as {r, g, b, a} (0–255); none is transparent. */
    double[] rgba(String value) {
        java.awt.Color c = paint.apply(value == null ? "none" : value.strip());
        if (c == null) return new double[]{0, 0, 0, 0};
        return new double[]{c.getRed(), c.getGreen(), c.getBlue(), c.getAlpha()};
    }

    private double[] orBlack(double[] c) { return c != null ? c : rgba("black"); }

    // ------------------------------------------------------------------------------------------------ sampling

    /**
     * The motions of one shape. base is the transform its geometry was imported with (the leaf's full transform without
     * animation); the shape's position, rotation and scale follow the full transform at each time relative to it.
     */
    List<Show.Motion> motions(OShape shape, Layer leaf, AffineTransform root, AffineTransform base, double bakedOpacity, Plan plan) {
        AffineTransform inverse;
        try { inverse = base.createInverse(); } catch (NoninvertibleTransformException e) { return List.of(); }
        TreeSet<Integer> times = new TreeSet<>();
        for (int ms = 0; ms < plan.lengthMs; ms += STEP_MS) times.add(ms);
        times.add(plan.lengthMs);
        for (int b : plan.breaks) {
            if (b - 1 >= 0 && b - 1 <= plan.lengthMs) times.add(b - 1);
            if (b >= 0 && b <= plan.lengthMs) times.add(b);
        }
        int n = times.size();
        int[] ms = new int[n];
        double[] px = new double[n], py = new double[n], rot = new double[n], sx = new double[n], sy = new double[n], op = new double[n];
        boolean[] vis = new boolean[n];
        double[][] fill = leaf.fillAnimated ? new double[4][n] : null, stroke = leaf.strokeAnimated ? new double[4][n] : null;
        double cx = shape.left + shape.width / 2, cy = shape.top + shape.height / 2;
        boolean collapses = false;
        int i = 0;
        double previous = 0;
        for (int m : times) {
            double t = plan.start + m / 1000.0 + 1e-7;
            AffineTransform a = leaf.full(root, t);
            a.concatenate(inverse);
            Point2D c = a.transform(new Point2D.Double(cx, cy), null);
            double ma = a.getScaleX(), mb = a.getShearY(), mc = a.getShearX(), md = a.getScaleY();
            double scaleX = Math.hypot(ma, mb), angle, scaleY;
            if (scaleX > 1e-9) {
                angle = Math.toDegrees(Math.atan2(mb, ma));
                scaleY = (ma * md - mb * mc) / scaleX;
            } else {
                scaleY = Math.hypot(mc, md);
                angle = scaleY > 1e-9 ? Math.toDegrees(Math.atan2(-mc, md)) : previous;
            }
            if (i > 0) { // keep turning the same way instead of jumping back at ±180°
                double d = angle - previous;
                d -= 360 * Math.floor((d + 180) / 360);
                angle = previous + d;
            }
            previous = angle;
            ms[i] = m; px[i] = c.getX(); py[i] = c.getY(); rot[i] = angle;
            sx[i] = scaleX * 100; sy[i] = scaleY * 100;
            boolean collapsed = sx[i] < 1 || sy[i] < 1;
            collapses |= collapsed;
            sx[i] = Math.max(1, Math.min(1000, sx[i]));
            sy[i] = Math.max(1, Math.min(1000, sy[i]));
            op[i] = (leaf.opacityAnimated ? leaf.opacity(t) : 1) * (collapsed ? 0 : 100);
            vis[i] = leaf.visible(t);
            double global = leaf.opacityAnimated ? 1 : bakedOpacity;
            if (fill != null) sampleColour(fill, i, leaf.paint("fill", t), true, leaf.paintOpacity("fill-opacity", t) * global);
            if (stroke != null) sampleColour(stroke, i, leaf.paint("stroke", t), false, leaf.paintOpacity("stroke-opacity", t) * global);
            i++;
        }
        Timeline.Target target = Timeline.Target.of(shape);
        List<Show.Motion> result = new ArrayList<>();
        boolean moves = false, turns = false, scales = false;
        for (int k = 0; k < n; k++) {
            moves |= Math.abs(px[k] - cx) > 0.05 || Math.abs(py[k] - cy) > 0.05;
            turns |= Math.abs(rot[k]) > 0.05;
            scales |= Math.abs(sx[k] - 100) > 0.05 || Math.abs(sy[k] - 100) > 0.05;
        }
        if (moves) add(result, target, Timeline.Property.POSITION, ms, px, py, 0.2, Timeline.Curve.LINEAR);
        if (turns) add(result, target, Timeline.Property.ROTATION, ms, rot, null, 0.2, Timeline.Curve.LINEAR);
        if (scales) add(result, target, Timeline.Property.SCALE, ms, sx, sy, 0.2, Timeline.Curve.LINEAR);
        if (leaf.opacityAnimated || collapses) {
            for (int k = 0; k < n; k++) op[k] = Math.max(0, Math.min(100, op[k]));
            add(result, target, Timeline.Property.OPACITY, ms, op, null, 0.4, Timeline.Curve.LINEAR);
        }
        if (fill != null) addColour(result, target, Timeline.Property.FILL, ms, fill, shape.fillColor);
        if (stroke != null) addColour(result, target, Timeline.Property.STROKE, ms, stroke, shape.strokeColor);
        if (leaf.visibilityAnimated) {
            List<Timeline.Key> keys = new ArrayList<>();
            for (int k = 0; k < n; k++)
                if (k == 0 || vis[k] != vis[k - 1]) keys.add(new Timeline.Key(ms[k], vis[k] ? 1 : 0, 0, Timeline.Curve.HOLD));
            if (keys.size() > Timeline.MAX_KEYS) keys = keys.subList(0, Timeline.MAX_KEYS);
            result.add(new Show.Motion(0, new Timeline.Track(target, Timeline.Property.VISIBLE, keys)));
        }
        return result;
    }

    private static void sampleColour(double[][] out, int i, double[] c, boolean fill, double opacity) {
        if (c == null) c = fill ? new double[]{0, 0, 0, 255} : new double[]{0, 0, 0, 0}; // fill black, stroke none
        for (int k = 0; k < 3; k++) out[k][i] = Math.max(0, Math.min(255, Math.round(c[k])));
        out[3][i] = Math.max(0, Math.min(255, Math.round(c[3] * opacity)));
    }

    /** A FILL or STROKE track when the colour changes (or differs from the shape's own). */
    private static void addColour(List<Show.Motion> out, Timeline.Target target, Timeline.Property property, int[] ms,
                                  double[][] channels, java.awt.Color own) {
        int n = ms.length;
        long first = pack(channels, 0);
        boolean varies = own == null ? (first >>> 24) != 0 : first != (own.getRGB() & 0xFFFFFFFFL);
        for (int k = 1; k < n && !varies; k++) varies = pack(channels, k) != first;
        if (!varies) return;
        List<Integer> kept;
        double tol = 1.5;
        do { kept = simplify(ms, channels, tol); tol *= 2; } while (kept.size() > Timeline.MAX_KEYS);
        List<Timeline.Key> keys = new ArrayList<>();
        for (int k : kept) keys.add(new Timeline.Key(ms[k], pack(channels, k), 0, Timeline.Curve.LINEAR));
        out.add(new Show.Motion(0, new Timeline.Track(target, property, keys)));
    }

    private static long pack(double[][] c, int i) {
        return (long) c[3][i] << 24 | (long) c[0][i] << 16 | (long) c[1][i] << 8 | (long) c[2][i];
    }

    /** Keys at the samples a straight line between neighbours does not reach within tolerance. */
    private static void add(List<Show.Motion> out, Timeline.Target target, Timeline.Property property, int[] ms,
                            double[] x, double[] y, double tolerance, Timeline.Curve curve) {
        List<Integer> kept;
        double tol = tolerance;
        do { kept = simplify(ms, x, y, tol); tol *= 2; } while (kept.size() > Timeline.MAX_KEYS);
        List<Timeline.Key> keys = new ArrayList<>();
        for (int k : kept) keys.add(new Timeline.Key(ms[k], x[k], y == null ? 0 : y[k], curve));
        out.add(new Show.Motion(0, new Timeline.Track(target, property, keys)));
    }

    static List<Integer> simplify(int[] ms, double[] x, double[] y, double tolerance) {
        return simplify(ms, y == null ? new double[][]{x} : new double[][]{x, y}, tolerance);
    }

    static List<Integer> simplify(int[] ms, double[][] series, double tolerance) {
        List<Integer> kept = new ArrayList<>();
        int n = ms.length;
        kept.add(0);
        int anchor = 0;
        for (int j = 2; j < n; j++) {
            boolean fits = j - anchor <= 250;
            for (int k = anchor + 1; k < j && fits; k++) {
                double f = (ms[k] - ms[anchor]) / (double) (ms[j] - ms[anchor]);
                for (double[] x : series)
                    if (Math.abs(x[anchor] + (x[j] - x[anchor]) * f - x[k]) > tolerance) { fits = false; break; }
            }
            if (!fits) { kept.add(j - 1); anchor = j - 1; }
        }
        if (n > 1) kept.add(n - 1);
        return kept;
    }

    // ------------------------------------------------------------------------------------------------ timing

    interface Timed {
        Timing timing();
        /** Fractions of the simple duration where values jump (discrete values, keyframes), or null. */
        double[] cuts();
    }

    /** When an animation has an effect: begin instances, simple duration, repeats, fill and direction (seconds). */
    static final class Timing {
        double dur = Double.NaN;
        double count = 1;
        double repeatDur = Double.NaN;
        boolean freeze, backwards, alternate, reverse;
        double[] begins = {0};
        double[] ends = {};

        double active() {
            double d = Double.isNaN(dur) || dur <= 0 ? Double.POSITIVE_INFINITY : dur * count;
            if (!Double.isNaN(repeatDur)) d = Math.min(d, repeatDur);
            return d;
        }

        /** The end of the interval that began at begins[i]. */
        double end(int i) {
            double b = begins[i], e = b + active();
            if (i + 1 < begins.length) e = Math.min(e, begins[i + 1]);
            for (double x : ends) if (x > b) { e = Math.min(e, x); break; }
            return e;
        }

        double lastEnd() { return begins.length == 0 ? 0 : end(begins.length - 1); }

        /** The time from one repeat of the whole effect to the next when it never ends, else 0. */
        double period() {
            if (begins.length == 0) return 0;
            double last = begins[begins.length - 1];
            if (begins.length >= 3 && (last > HORIZON / 2 || begins.length >= MAX_BEGINS)) {
                double p = last - begins[begins.length - 2];
                return p > 0 ? p : 0;
            }
            if (Double.isInfinite(active()) && Double.isFinite(dur) && dur > 0 && Double.isInfinite(count) && Double.isNaN(repeatDur))
                return alternate ? 2 * dur : dur;
            return 0;
        }

        /**
         * From when the effect repeats exactly every period: a repeating animation from its begin; one of a chain of begins
         * (frame by frame) from 0 when its first showing is where the cycle before it would have been.
         */
        double steadyFrom(double period) {
            if (begins.length >= 3) return Math.max(0, end(0) - period);
            return begins[0];
        }

        /** The progress in the simple duration (0–1) at t, or NaN when the animation has no effect then. */
        double progress(double t) {
            int low = 0, high = begins.length;
            while (low < high) { int mid = (low + high) >>> 1; if (begins[mid] <= t) low = mid + 1; else high = mid; }
            int i = low - 1;
            if (i < 0) return backwards ? simple(0, active()) : Double.NaN;
            double b = begins[i], e = end(i);
            if (t < e) return simple(t - b, active());
            if (!freeze) return Double.NaN;
            return simple(e - b, active());
        }

        private double simple(double local, double active) {
            if (Double.isNaN(dur) || dur <= 0) return 0;
            double n = local / dur, iteration = Math.floor(n), p = n - iteration;
            if (local >= active - 1e-9 && Double.isFinite(active) && p < 1e-9 && iteration > 0) { iteration -= 1; p = 1; }
            boolean flip = reverse ^ (alternate && ((long) iteration & 1) == 1);
            return flip ? 1 - p : p;
        }

        void breaks(double[] cuts, double start, int lengthMs, TreeSet<Integer> out) {
            double stop = start + lengthMs / 1000.0;
            for (int i = 0; i < begins.length && out.size() < 4000; i++) {
                double b = begins[i], e = end(i);
                if (b > stop) break;
                if (e < start) continue;
                put(b, start, out);
                if (Double.isFinite(e)) put(e, start, out);
                if (Double.isNaN(dur) || dur <= 0) continue;
                for (double k = Math.max(0, Math.floor((start - b) / dur)); b + k * dur < Math.min(e, stop) && out.size() < 4000; k++) {
                    put(b + k * dur, start, out);
                    if (cuts != null) for (double c : cuts) put(b + (k + c) * dur, start, out);
                }
            }
        }

        private static void put(double t, double start, TreeSet<Integer> out) {
            long ms = Math.round((t - start) * 1000);
            if (ms >= 0 && ms <= Integer.MAX_VALUE) out.add((int) ms);
        }
    }

    /** Seconds of a SMIL or CSS clock value ("2s", "500ms", "1.5", "00:01.5", "1min"), or NaN. */
    static double clock(String s) {
        s = s.strip();
        if (s.isEmpty()) return Double.NaN;
        try {
            if (s.indexOf(':') >= 0) {
                String[] parts = s.split(":");
                double v = 0;
                for (String p : parts) v = v * 60 + Double.parseDouble(p.strip());
                return v;
            }
            Matcher m = NUMBER_UNIT.matcher(s);
            if (!m.matches()) return Double.NaN;
            double n = Double.parseDouble(m.group(1));
            switch (m.group(2)) {
                case "": case "s": return n;
                case "ms": return n / 1000;
                case "min": return n * 60;
                case "h": return n * 3600;
                default: return Double.NaN;
            }
        } catch (NumberFormatException e) { return Double.NaN; }
    }

    private record Sync(String id, boolean end, double offset) {}
    private static final Pattern SYNC = Pattern.compile("([A-Za-z_][\\w.\\-]*?)\\.(begin|end)\\s*(?:([-+])\\s*(.+))?");

    /** Begin times: offsets, and begins/ends of other animations ("a.end+1s"), followed until nothing new comes up. */
    private static void resolveBegins(List<Smil> list) {
        Map<String,Smil> byId = new HashMap<>();
        for (Smil a : list) if (!a.source.getAttribute("id").isEmpty()) byId.put(a.source.getAttribute("id"), a);
        Map<Smil,List<Sync>> syncs = new IdentityHashMap<>();
        Map<Smil,TreeSet<Double>> fixed = new IdentityHashMap<>();
        for (Smil a : list) {
            TreeSet<Double> offsets = new TreeSet<>();
            List<Sync> refs = new ArrayList<>();
            String begin = a.source.getAttribute("begin");
            if (begin.isBlank()) begin = "0";
            for (String item : begin.split(";")) {
                item = item.strip();
                double c = clock(item);
                if (!Double.isNaN(c)) { offsets.add(c); continue; }
                Matcher m = SYNC.matcher(item);
                if (m.matches() && byId.containsKey(m.group(1))) {
                    double off = m.group(4) == null ? 0 : clock(m.group(4));
                    if (Double.isNaN(off)) continue;
                    if ("-".equals(m.group(3))) off = -off;
                    refs.add(new Sync(m.group(1), m.group(2).equals("end"), off));
                }
            }
            fixed.put(a, offsets);
            syncs.put(a, refs);
            a.timing.begins = toArray(offsets);
        }
        for (int round = 0; round < 1000; round++) {
            boolean changed = false;
            for (Smil a : list) {
                List<Sync> refs = syncs.get(a);
                if (refs.isEmpty()) continue;
                TreeSet<Double> all = new TreeSet<>(fixed.get(a));
                for (Sync s : refs) {
                    Timing other = byId.get(s.id).timing;
                    for (int i = 0; i < other.begins.length; i++) {
                        double v = (s.end ? other.end(i) : other.begins[i]) + s.offset;
                        if (Double.isFinite(v) && v <= HORIZON && v >= -HORIZON) all.add(Math.round(v * 1e6) / 1e6);
                    }
                }
                while (all.size() > MAX_BEGINS) all.pollLast();
                double[] next = toArray(all);
                if (!java.util.Arrays.equals(next, a.timing.begins)) { a.timing.begins = next; changed = true; }
            }
            if (!changed) break;
        }
    }

    private static double[] toArray(TreeSet<Double> set) {
        double[] r = new double[set.size()];
        int i = 0;
        for (double d : set) r[i++] = d;
        return r;
    }

    // ------------------------------------------------------------------------------------------------ easing

    interface Ease { double at(double x); }
    static final Ease LINEAR = x -> x;

    static Ease bezier(double x1, double y1, double x2, double y2) {
        if (x1 == y1 && x2 == y2) return LINEAR;
        return x -> {
            if (x <= 0) return 0;
            if (x >= 1) return 1;
            double lo = 0, hi = 1, u = x;
            for (int i = 0; i < 40; i++) {
                double bx = cubic(u, x1, x2);
                if (Math.abs(bx - x) < 1e-7) break;
                if (bx < x) lo = u; else hi = u;
                u = (lo + hi) / 2;
            }
            return cubic(u, y1, y2);
        };
    }

    private static double cubic(double u, double p1, double p2) {
        double v = 1 - u;
        return 3 * v * v * u * p1 + 3 * v * u * u * p2 + u * u * u;
    }

    /** A CSS timing function, or null when the text is not one. */
    static Ease cssEase(String s) {
        s = s.strip().toLowerCase(Locale.ROOT);
        switch (s) {
            case "linear": return LINEAR;
            case "ease": return bezier(0.25, 0.1, 0.25, 1);
            case "ease-in": return bezier(0.42, 0, 1, 1);
            case "ease-out": return bezier(0, 0, 0.58, 1);
            case "ease-in-out": return bezier(0.42, 0, 0.58, 1);
            case "step-start": return steps(1, true);
            case "step-end": return steps(1, false);
            default: break;
        }
        Matcher m = FUNCTION.matcher(s);
        if (!m.matches()) return null;
        String[] args = m.group(2).split(",");
        try {
            if (m.group(1).equals("cubic-bezier") && args.length == 4)
                return bezier(Double.parseDouble(args[0].strip()), Double.parseDouble(args[1].strip()),
                    Double.parseDouble(args[2].strip()), Double.parseDouble(args[3].strip()));
            if (m.group(1).equals("steps")) {
                int n = Math.max(1, Integer.parseInt(args[0].strip()));
                String where = args.length > 1 ? args[1].strip() : "end";
                return steps(n, where.equals("start") || where.equals("jump-start"));
            }
        } catch (NumberFormatException ignored) {}
        return null;
    }

    static Ease steps(int n, boolean start) {
        return x -> {
            if (x >= 1) return 1;
            double s = Math.floor(x * n + (start ? 1 : 0)) / n;
            return Math.max(0, Math.min(1, s));
        };
    }

    // ------------------------------------------------------------------------------------------------ SMIL

    /** Values to go through: numbers (one list per value) or words (display, visibility). */
    static final class Values {
        final List<double[]> numbers = new ArrayList<>();
        final List<String> words = new ArrayList<>();
        double[] keyTimes;
        Ease[] splines;
        String calcMode = "linear";

        int size() { return Math.max(numbers.size(), words.size()); }

        /** The segment and the part of it at progress p: {index, fraction}. */
        double[] place(double p) {
            int n = size();
            if (n <= 1) return new double[]{0, 0};
            if (calcMode.equals("discrete")) {
                int index;
                if (keyTimes != null && keyTimes.length == n) {
                    index = 0;
                    for (int i = 0; i < n; i++) if (keyTimes[i] <= p + 1e-9) index = i;
                } else index = Math.min(n - 1, (int) Math.floor(p * n));
                return new double[]{index, 0};
            }
            double[] times = keyTimes;
            if (calcMode.equals("paced") && !numbers.isEmpty()) {
                double[] cumulative = new double[n];
                for (int i = 1; i < n; i++) cumulative[i] = cumulative[i - 1] + distance(numbers.get(i - 1), numbers.get(i));
                if (cumulative[n - 1] > 0) { times = new double[n]; for (int i = 0; i < n; i++) times[i] = cumulative[i] / cumulative[n - 1]; }
                else times = null;
            }
            if (times == null || times.length != n) {
                times = new double[n];
                for (int i = 0; i < n; i++) times[i] = i / (double) (n - 1);
            }
            if (p >= times[n - 1]) return new double[]{n - 1, 0};
            int i = 0;
            while (i < n - 2 && p >= times[i + 1]) i++;
            double span = times[i + 1] - times[i];
            double f = span <= 0 ? 1 : (p - times[i]) / span;
            f = Math.max(0, Math.min(1, f));
            if (calcMode.equals("spline") && splines != null && i < splines.length) f = splines[i].at(f);
            return new double[]{i, f};
        }

        double[] number(double p) {
            double[] at = place(p);
            int i = (int) at[0];
            double[] a = numbers.get(i);
            if (at[1] == 0 || i + 1 >= numbers.size()) return a;
            double[] b = numbers.get(i + 1);
            double[] r = new double[Math.max(a.length, b.length)];
            for (int k = 0; k < r.length; k++) {
                double x = k < a.length ? a[k] : (k < b.length ? b[k] : 0), y = k < b.length ? b[k] : x;
                r[k] = x + (y - x) * at[1];
            }
            return r;
        }

        String word(double p) {
            if (words.isEmpty()) return null;
            int i = (int) place(p)[0];
            return words.get(Math.min(i, words.size() - 1));
        }

        private static double distance(double[] a, double[] b) {
            double s = 0;
            for (int k = 0; k < Math.min(a.length, b.length); k++) s += (a[k] - b[k]) * (a[k] - b[k]);
            return Math.sqrt(s);
        }
    }

    static final class Smil implements Timed {
        final Element source, target;
        final String kind, attribute, type;
        final int order;
        final Timing timing = new Timing();
        final Values values = new Values();
        boolean additive, toOnly;
        SvgAnimation owner;
        Walk path;
        String rotate = "0";
        double[] keyPoints;

        private Smil(Element source, Element target, String kind, String attribute, String type, int order) {
            this.source = source; this.target = target; this.kind = kind; this.attribute = attribute; this.type = type; this.order = order;
        }

        public Timing timing() { return timing; }
        public double[] cuts() {
            return values.calcMode.equals("discrete") && values.keyTimes != null ? values.keyTimes
                : values.calcMode.equals("discrete") && values.size() > 1 ? uniform(values.size()) : null;
        }

        private static double[] uniform(int n) { double[] r = new double[n]; for (int i = 0; i < n; i++) r[i] = i / (double) n; return r; }

        /** The animation, or null (and a note) when the timeline cannot show what it animates. */
        static Smil of(Element e, String kind, Element target, Map<String,Element> ids, int order, SvgAnimation owner) {
            String attribute = e.getAttribute("attributeName").strip();
            String targetTag = name(target);
            if (kind.equals("animateMotion")) attribute = "motion";
            else if (kind.equals("animateTransform")) {
                if (!attribute.equals("transform") && !attribute.isEmpty()) { owner.note(attribute); return null; }
                attribute = "transform";
            } else if (!supported(attribute, targetTag)) { owner.note(attribute); return null; }
            String type = e.getAttribute("type").strip();
            if (kind.equals("animateTransform") && type.isEmpty()) type = "translate";
            if (kind.equals("animateTransform") && !List.of("translate", "scale", "rotate", "skewX", "skewY").contains(type)) { owner.note("transform " + type); return null; }
            Smil a = new Smil(e, target, kind, attribute, type, order);
            a.owner = owner;
            if ((attribute.equals("fill") || attribute.equals("stroke")) && !e.getAttribute("by").isBlank() && e.getAttribute("values").isBlank()) {
                owner.note(attribute + " by"); return null;
            }
            a.readTiming(kind.equals("set"));
            a.additive = kind.equals("animateMotion") ? false : e.getAttribute("additive").strip().equals("sum");
            boolean words = attribute.equals("display") || attribute.equals("visibility");
            if (kind.equals("set")) {
                a.values.calcMode = "discrete";
                a.add(e.getAttribute("to"), words);
            } else if (!e.getAttribute("values").isBlank()) {
                for (String v : e.getAttribute("values").split(";")) if (!v.isBlank()) a.add(v, words);
            } else {
                String from = e.getAttribute("from"), to = e.getAttribute("to"), by = e.getAttribute("by");
                if (!from.isBlank()) a.add(from, words);
                else if (!to.isBlank() && !words) { a.toOnly = true; a.values.numbers.add(new double[0]); }
                else if (!by.isBlank() && !words) { a.additive = true; a.values.numbers.add(zero(kind, type)); }
                if (!to.isBlank()) a.add(to, words);
                else if (!by.isBlank() && !from.isBlank() && !words) {
                    double[] f = nums(from), b = nums(by), r = new double[Math.max(f.length, b.length)];
                    for (int k = 0; k < r.length; k++) r[k] = (k < f.length ? f[k] : 0) + (k < b.length ? b[k] : 0);
                    a.values.numbers.add(r);
                } else if (!by.isBlank()) a.add(by, words);
            }
            String calc = e.getAttribute("calcMode").strip();
            if (!kind.equals("set")) a.values.calcMode = !calc.isEmpty() ? calc : kind.equals("animateMotion") ? "paced" : words ? "discrete" : "linear";
            if (words) a.values.calcMode = "discrete";
            if (!e.getAttribute("keyTimes").isBlank()) a.values.keyTimes = list(e.getAttribute("keyTimes"));
            if (!e.getAttribute("keySplines").isBlank()) {
                String[] parts = e.getAttribute("keySplines").split(";");
                a.values.splines = new Ease[parts.length];
                for (int i = 0; i < parts.length; i++) {
                    double[] n = nums(parts[i]);
                    a.values.splines[i] = n.length >= 4 ? bezier(n[0], n[1], n[2], n[3]) : LINEAR;
                }
            }
            if (kind.equals("animateTransform")) for (int i = 0; i < a.values.numbers.size(); i++) a.values.numbers.set(i, full(type, a.values.numbers.get(i)));
            if (kind.equals("animateMotion")) {
                String d = e.getAttribute("path");
                for (Node n = e.getFirstChild(); n != null && d.isBlank(); n = n.getNextSibling())
                    if (n instanceof Element m && name(m).equals("mpath")) {
                        String href = href(m);
                        Element p = href.startsWith("#") ? ids.get(href.substring(1)) : null;
                        if (p != null) d = p.getAttribute("d");
                    }
                if (!d.isBlank()) a.path = Walk.of(ShapePath.parse(d));
                else if (a.values.calcMode.equals("paced") && a.values.numbers.size() > 1) a.path = Walk.of(a.values.numbers);
                if (a.path == null && a.values.numbers.isEmpty()) { owner.note("animateMotion"); return null; }
                if (!e.getAttribute("keyPoints").isBlank()) a.keyPoints = list(e.getAttribute("keyPoints"));
                a.rotate = e.getAttribute("rotate").strip();
            } else if (a.values.size() == 0) return null;
            return a;
        }

        private static boolean supported(String attribute, String tag) {
            switch (attribute) {
                case "opacity": case "display": case "visibility": return true;
                case "fill": case "stroke": case "fill-opacity": case "stroke-opacity": return true;
                case "x": case "y": return tag.equals("rect") || tag.equals("image") || tag.equals("use") || tag.equals("text");
                case "width": case "height": return tag.equals("rect") || tag.equals("image");
                case "cx": case "cy": return tag.equals("circle") || tag.equals("ellipse");
                case "r": return tag.equals("circle");
                case "rx": case "ry": return tag.equals("ellipse");
                default: return false;
            }
        }

        private void readTiming(boolean set) {
            Element e = source;
            String dur = e.getAttribute("dur").strip();
            timing.dur = dur.isEmpty() || dur.equals("indefinite") || dur.equals("media") ? Double.NaN : clock(dur);
            String repeat = e.getAttribute("repeatCount").strip();
            if (repeat.equals("indefinite")) timing.count = Double.POSITIVE_INFINITY;
            else if (!repeat.isEmpty()) { double n = length(repeat, 1); timing.count = n > 0 ? n : 1; }
            String repeatDur = e.getAttribute("repeatDur").strip();
            if (repeatDur.equals("indefinite")) { if (repeat.isEmpty()) timing.count = Double.POSITIVE_INFINITY; }
            else if (!repeatDur.isEmpty()) { timing.repeatDur = clock(repeatDur); if (repeat.isEmpty()) timing.count = Double.POSITIVE_INFINITY; }
            timing.freeze = e.getAttribute("fill").strip().equals("freeze");
            List<Double> ends = new ArrayList<>();
            for (String item : e.getAttribute("end").split(";")) { double c = clock(item); if (!Double.isNaN(c)) ends.add(c); }
            ends.sort(null);
            timing.ends = ends.stream().mapToDouble(Double::doubleValue).toArray();
            if (set && Double.isNaN(timing.dur)) timing.freeze = true;
        }

        private void add(String value, boolean words) {
            if (words) values.words.add(value.strip());
            else if (attribute.equals("fill") || attribute.equals("stroke")) values.numbers.add(owner.rgba(value));
            else values.numbers.add(nums(value));
        }

        /** A colour value {r, g, b, a} (0–255) at progress p; base for a to-animation. */
        double[] colour(double p, double[] base) {
            if (toOnly && values.numbers.size() == 2) {
                double[] to = values.numbers.get(1), place = values.place(p);
                double f = place[0] >= 1 ? 1 : place[1];
                double[] r = new double[4];
                for (int k = 0; k < 4; k++) r[k] = base[k] + (to[k] - base[k]) * f;
                return r;
            }
            return values.number(p);
        }

        private static double[] zero(String kind, String type) {
            if (kind.equals("animateTransform")) return full(type, new double[0]);
            return new double[]{0, 0};
        }

        /** A transform value with every argument (the defaults put in). */
        private static double[] full(String type, double[] v) {
            switch (type) {
                case "translate": return new double[]{v.length > 0 ? v[0] : 0, v.length > 1 ? v[1] : 0};
                case "scale": { double x = v.length > 0 ? v[0] : 1; return new double[]{x, v.length > 1 ? v[1] : x}; }
                case "rotate": return new double[]{v.length > 0 ? v[0] : 0, v.length > 1 ? v[1] : 0, v.length > 2 ? v[2] : 0};
                default: return new double[]{v.length > 0 ? v[0] : 0};
            }
        }

        double number(double p, double base) {
            double[] v = values.number(p);
            if (toOnly && values.numbers.size() == 2) {
                double[] to = values.numbers.get(1);
                double[] place = values.place(p);
                double target = to.length > 0 ? to[0] : base;
                return place[0] >= 1 ? target : base + (target - base) * place[1];
            }
            return v.length > 0 ? v[0] : base;
        }

        String word(double p) { return values.word(p); }

        AffineTransform transformValue(double p) {
            double[] v;
            if (toOnly && values.numbers.size() == 2) {
                double[] from = full(type, new double[0]), to = values.numbers.get(1);
                double[] place = values.place(p);
                double f = place[0] >= 1 ? 1 : place[1];
                v = new double[to.length];
                for (int k = 0; k < v.length; k++) v[k] = from[k] + (to[k] - from[k]) * f;
            } else v = values.number(p);
            switch (type) {
                case "translate": return AffineTransform.getTranslateInstance(v[0], v.length > 1 ? v[1] : 0);
                case "scale": return AffineTransform.getScaleInstance(v[0], v.length > 1 ? v[1] : v[0]);
                case "rotate": return AffineTransform.getRotateInstance(Math.toRadians(v[0]), v.length > 1 ? v[1] : 0, v.length > 2 ? v[2] : 0);
                case "skewX": return AffineTransform.getShearInstance(Math.tan(Math.toRadians(v[0])), 0);
                case "skewY": return AffineTransform.getShearInstance(0, Math.tan(Math.toRadians(v[0])));
                default: return new AffineTransform();
            }
        }

        AffineTransform motion(double t) {
            double p = timing.progress(t);
            if (Double.isNaN(p)) return null;
            double x, y, angle;
            if (path != null) {
                double f = p;
                if (keyPoints != null && values.keyTimes != null && keyPoints.length == values.keyTimes.length && keyPoints.length > 1) {
                    Values kp = new Values();
                    for (double k : keyPoints) kp.numbers.add(new double[]{k});
                    kp.keyTimes = values.keyTimes;
                    kp.calcMode = values.calcMode.equals("paced") ? "linear" : values.calcMode;
                    kp.splines = values.splines;
                    f = kp.number(p)[0];
                }
                double[] at = path.at(f);
                x = at[0]; y = at[1]; angle = at[2];
            } else {
                double[] v = values.number(p);
                x = v.length > 0 ? v[0] : 0; y = v.length > 1 ? v[1] : 0;
                double[] place = values.place(p);
                int i = (int) place[0];
                int j = Math.min(values.numbers.size() - 1, i + 1);
                if (j == i && i > 0) i--;
                double[] a = values.numbers.get(i), b = values.numbers.get(j);
                angle = Math.atan2((b.length > 1 ? b[1] : 0) - (a.length > 1 ? a[1] : 0), (b.length > 0 ? b[0] : 0) - (a.length > 0 ? a[0] : 0));
            }
            AffineTransform m = AffineTransform.getTranslateInstance(x, y);
            if (rotate.equals("auto")) m.rotate(angle);
            else if (rotate.equals("auto-reverse")) m.rotate(angle + Math.PI);
            else if (!rotate.isEmpty()) { double r = length(rotate, 0); if (r != 0) m.rotate(Math.toRadians(r)); }
            return m;
        }
    }

    /** A path walked by distance: a polyline of its flattened segments. */
    static final class Walk {
        private final double[] xs, ys, lengths;

        private Walk(List<double[]> points) {
            int n = points.size();
            xs = new double[n]; ys = new double[n]; lengths = new double[n];
            for (int i = 0; i < n; i++) {
                xs[i] = points.get(i)[0]; ys[i] = points.get(i)[1];
                if (i > 0) lengths[i] = lengths[i - 1] + Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            }
        }

        static Walk of(Shape shape) {
            List<double[]> points = new ArrayList<>();
            double[] c = new double[6];
            int subpath = 0;
            for (PathIterator it = new FlatteningPathIterator(shape.getPathIterator(null), 0.2, 12); !it.isDone(); it.next()) {
                int type = it.currentSegment(c);
                if (type == PathIterator.SEG_CLOSE) { if (!points.isEmpty()) points.add(points.get(subpath).clone()); continue; }
                if (type == PathIterator.SEG_MOVETO) subpath = points.size();
                points.add(new double[]{c[0], c[1]});
            }
            return points.isEmpty() ? null : new Walk(points);
        }

        static Walk of(List<double[]> values) {
            List<double[]> points = new ArrayList<>();
            for (double[] v : values) points.add(new double[]{v.length > 0 ? v[0] : 0, v.length > 1 ? v[1] : 0});
            return new Walk(points);
        }

        /** {x, y, direction in radians} at this part (0–1) of the length. */
        double[] at(double f) {
            int n = xs.length;
            if (n == 1) return new double[]{xs[0], ys[0], 0};
            double total = lengths[n - 1], d = Math.max(0, Math.min(1, f)) * total;
            int i = 1;
            while (i < n - 1 && lengths[i] < d) i++;
            while (i < n - 1 && lengths[i] == lengths[i - 1]) i++;
            double span = lengths[i] - lengths[i - 1];
            double q = span <= 0 ? 0 : (d - lengths[i - 1]) / span;
            double x = xs[i - 1] + (xs[i] - xs[i - 1]) * q, y = ys[i - 1] + (ys[i] - ys[i - 1]) * q;
            int a = i - 1, b = i;
            while (b < n - 1 && xs[b] == xs[a] && ys[b] == ys[a]) b++;
            return new double[]{x, y, Math.atan2(ys[b] - ys[a], xs[b] - xs[a])};
        }
    }

    // ------------------------------------------------------------------------------------------------ CSS

    /** A transform function with its arguments in px and degrees. */
    record Fn(String name, double[] args) {
        static List<Fn> parse(String text, Rectangle2D box) {
            List<Fn> list = new ArrayList<>();
            if (text == null) return list;
            Matcher m = FUNCTION.matcher(text);
            while (m.find()) {
                String name = m.group(1);
                List<Double> args = new ArrayList<>();
                Matcher n = NUMBER_UNIT.matcher(m.group(2));
                List<String> units = new ArrayList<>();
                while (n.find()) { args.add(Double.parseDouble(n.group(1))); units.add(n.group(2).toLowerCase(Locale.ROOT)); }
                double[] a = new double[args.size()];
                for (int i = 0; i < a.length; i++) {
                    double v = args.get(i);
                    String unit = units.get(i);
                    boolean angle = name.startsWith("rotate") || name.startsWith("skew");
                    if (angle) {
                        switch (unit) {
                            case "rad": v = Math.toDegrees(v); break;
                            case "turn": v = v * 360; break;
                            case "grad": v = v * 0.9; break;
                            default: break;
                        }
                    }
                    if (unit.equals("%")) { // only translations take percentages: of the reference box
                        boolean height = name.equals("translateY") || !name.equals("translateX") && i == 1;
                        v = v * (height ? box.getHeight() : box.getWidth()) / 100;
                    }
                    a[i] = v;
                }
                list.add(normal(name, a));
            }
            return list;
        }

        private static Fn normal(String name, double[] a) {
            double v0 = a.length > 0 ? a[0] : 0;
            switch (name) {
                case "translateX": return new Fn("translate", new double[]{v0, 0});
                case "translateY": return new Fn("translate", new double[]{0, v0});
                case "translate": case "translate3d": return new Fn("translate", new double[]{v0, a.length > 1 ? a[1] : 0});
                case "scaleX": return new Fn("scale", new double[]{a.length > 0 ? v0 : 1, 1});
                case "scaleY": return new Fn("scale", new double[]{1, a.length > 0 ? v0 : 1});
                case "scale": case "scale3d": { double x = a.length > 0 ? v0 : 1; return new Fn("scale", new double[]{x, a.length > 1 ? a[1] : x}); }
                case "rotate": case "rotateZ": return new Fn("rotate", new double[]{v0, a.length > 2 ? a[1] : 0, a.length > 2 ? a[2] : 0});
                case "skew": return new Fn("skew", new double[]{v0, a.length > 1 ? a[1] : 0});
                case "skewX": return new Fn("skew", new double[]{v0, 0});
                case "skewY": return new Fn("skew", new double[]{0, v0});
                case "matrix": {
                    double[] m = new double[]{1, 0, 0, 1, 0, 0};
                    for (int i = 0; i < Math.min(6, a.length); i++) m[i] = a[i];
                    return new Fn("matrix", m);
                }
                default: return new Fn("none", new double[0]);
            }
        }

        static AffineTransform matrix(List<Fn> fns) {
            AffineTransform m = new AffineTransform();
            for (Fn f : fns) {
                double[] a = f.args;
                switch (f.name) {
                    case "translate": m.translate(a[0], a[1]); break;
                    case "scale": m.scale(a[0], a[1]); break;
                    case "rotate": m.rotate(Math.toRadians(a[0]), a[1], a[2]); break;
                    case "skew": m.shear(Math.tan(Math.toRadians(a[0])), 0); m.shear(0, Math.tan(Math.toRadians(a[1]))); break;
                    case "matrix": m.concatenate(new AffineTransform(a)); break;
                    default: break;
                }
            }
            return m;
        }

        static Fn identity(String name) {
            switch (name) {
                case "translate": return new Fn(name, new double[]{0, 0});
                case "scale": return new Fn(name, new double[]{1, 1});
                case "rotate": return new Fn(name, new double[]{0, 0, 0});
                case "skew": return new Fn(name, new double[]{0, 0});
                case "matrix": return new Fn(name, new double[]{1, 0, 0, 1, 0, 0});
                default: return new Fn(name, new double[0]);
            }
        }

        /** Between two transform lists: argument by argument when they match, else by decomposed matrices. */
        static List<Fn> mix(List<Fn> a, List<Fn> b, double f) {
            if (a.isEmpty() && !b.isEmpty()) { a = new ArrayList<>(); for (Fn x : b) a.add(identity(x.name)); }
            if (b.isEmpty() && !a.isEmpty()) { b = new ArrayList<>(); for (Fn x : a) b.add(identity(x.name)); }
            boolean same = a.size() == b.size();
            for (int i = 0; same && i < a.size(); i++) same = a.get(i).name.equals(b.get(i).name) && !a.get(i).name.equals("matrix");
            List<Fn> r = new ArrayList<>();
            if (same) {
                for (int i = 0; i < a.size(); i++) {
                    double[] x = a.get(i).args, y = b.get(i).args, z = new double[x.length];
                    for (int k = 0; k < z.length; k++) z[k] = x[k] + (y[k] - x[k]) * f;
                    r.add(new Fn(a.get(i).name, z));
                }
                return r;
            }
            double[] da = decompose(matrix(a)), db = decompose(matrix(b));
            double turn = db[2] - da[2];
            turn -= 360 * Math.floor((turn + 180) / 360);
            r.add(new Fn("translate", new double[]{da[0] + (db[0] - da[0]) * f, da[1] + (db[1] - da[1]) * f}));
            r.add(new Fn("rotate", new double[]{da[2] + turn * f, 0, 0}));
            r.add(new Fn("scale", new double[]{da[3] + (db[3] - da[3]) * f, da[4] + (db[4] - da[4]) * f}));
            return r;
        }

        private static double[] decompose(AffineTransform m) {
            double a = m.getScaleX(), b = m.getShearY(), c = m.getShearX(), d = m.getScaleY();
            double sx = Math.hypot(a, b), angle = Math.toDegrees(Math.atan2(b, a)), sy = sx == 0 ? 0 : (a * d - b * c) / sx;
            return new double[]{m.getTranslateX(), m.getTranslateY(), angle, sx, sy};
        }
    }

    /** A CSS animation on one element. */
    static final class CssAnim implements Timed {
        record Frame(double offset, String value, Ease ease) {}
        final Timing timing = new Timing();
        Ease ease = bezier(0.25, 0.1, 0.25, 1);
        final Map<String,List<Frame>> properties = new HashMap<>();
        double[] cuts;

        public Timing timing() { return timing; }
        public double[] cuts() { return cuts; }
        boolean has(String property) { return properties.containsKey(property); }

        static List<CssAnim> of(Map<String,String> decls, Sheet sheet, SvgAnimation owner) {
            List<String> names = new ArrayList<>(), durations = new ArrayList<>(), delays = new ArrayList<>(), counts = new ArrayList<>(),
                directions = new ArrayList<>(), eases = new ArrayList<>(), fills = new ArrayList<>();
            String shorthand = decls.get("animation");
            if (shorthand != null)
                for (String item : Sheet.split(shorthand, ',')) {
                    String name = "none", dur = "0s", delay = "0s", count = "1", direction = "normal", ease = "ease", fill = "none";
                    boolean hasDuration = false;
                    for (String token : Sheet.split(item.strip(), ' ')) {
                        String w = token.strip();
                        if (w.isEmpty()) continue;
                        String lw = w.toLowerCase(Locale.ROOT);
                        if (lw.matches("[-+]?[\\d.]+m?s")) { if (!hasDuration) { dur = lw; hasDuration = true; } else delay = lw; }
                        else if (cssEase(lw) != null) ease = lw;
                        else if (lw.equals("infinite") || lw.matches("[\\d.]+")) count = lw;
                        else if (List.of("normal", "reverse", "alternate", "alternate-reverse").contains(lw)) direction = lw;
                        else if (List.of("forwards", "backwards", "both").contains(lw)) fill = lw;
                        else if (lw.equals("running") || lw.equals("paused") || lw.equals("initial") || lw.equals("inherit")) continue;
                        else name = Sheet.unquote(w);
                    }
                    names.add(name); durations.add(dur); delays.add(delay); counts.add(count); directions.add(direction); eases.add(ease); fills.add(fill);
                }
            override(names, decls.get("animation-name"));
            override(durations, decls.get("animation-duration"));
            override(delays, decls.get("animation-delay"));
            override(counts, decls.get("animation-iteration-count"));
            override(directions, decls.get("animation-direction"));
            override(eases, decls.get("animation-timing-function"));
            override(fills, decls.get("animation-fill-mode"));
            List<CssAnim> result = new ArrayList<>();
            for (int i = 0; i < names.size(); i++) {
                String name = Sheet.unquote(names.get(i).strip());
                if (name.equals("none") || name.isEmpty()) continue;
                List<Sheet.Keyframe> frames = sheet.keyframes.get(name);
                if (frames == null) continue;
                CssAnim a = new CssAnim();
                a.timing.dur = clock(pick(durations, i, "0s"));
                if (!(a.timing.dur > 0)) continue;
                double delay = clock(pick(delays, i, "0s"));
                a.timing.begins = new double[]{Double.isNaN(delay) ? 0 : delay};
                String count = pick(counts, i, "1").strip();
                a.timing.count = count.equals("infinite") ? Double.POSITIVE_INFINITY : Math.max(0.0001, length(count, 1));
                String direction = pick(directions, i, "normal").strip();
                a.timing.alternate = direction.startsWith("alternate");
                a.timing.reverse = direction.equals("reverse") || direction.equals("alternate-reverse");
                String fill = pick(fills, i, "none").strip();
                a.timing.freeze = fill.equals("forwards") || fill.equals("both");
                a.timing.backwards = fill.equals("backwards") || fill.equals("both");
                Ease ease = cssEase(pick(eases, i, "ease"));
                if (ease != null) a.ease = ease;
                TreeSet<Double> offsets = new TreeSet<>();
                for (Sheet.Keyframe k : frames) {
                    Ease own = k.decls().containsKey("animation-timing-function") ? cssEase(k.decls().get("animation-timing-function")) : null;
                    for (var e : k.decls().entrySet()) {
                        String p = e.getKey();
                        if (p.equals("animation-timing-function")) continue;
                        if (!List.of("transform", "opacity", "fill", "stroke", "fill-opacity", "stroke-opacity").contains(p)) { if (!p.equals("transform-origin") && !p.equals("transform-box")) owner.note(p); continue; }
                        for (double o : k.offsets()) a.properties.computeIfAbsent(p, x -> new ArrayList<>()).add(new Frame(o, e.getValue(), own));
                    }
                    for (double o : k.offsets()) offsets.add(o);
                }
                if (a.properties.isEmpty()) continue;
                for (List<Frame> list : a.properties.values()) list.sort((x, y) -> Double.compare(x.offset, y.offset));
                a.cuts = toArray(offsets);
                result.add(a);
            }
            return result;
        }

        private static void override(List<String> list, String value) {
            if (value == null) return;
            List<String> items = Sheet.split(value, ',');
            if (list.isEmpty()) { list.addAll(items); return; }
            for (int i = 0; i < list.size(); i++) list.set(i, items.get(i % items.size()));
        }

        private static String pick(List<String> list, int i, String fallback) { return list.isEmpty() ? fallback : list.get(i % list.size()); }

        /** {index of the frame before, fraction to the next} for this property at progress p, or null. */
        private Object[] segment(String property, double p, String base) {
            List<Frame> frames = new ArrayList<>(properties.get(property));
            if (frames.get(0).offset > 0) frames.add(0, new Frame(0, base, null));
            if (frames.get(frames.size() - 1).offset < 1) frames.add(new Frame(1, base, null));
            int i = 0;
            while (i < frames.size() - 2 && p >= frames.get(i + 1).offset) i++;
            Frame a = frames.get(i), b = frames.get(i + 1);
            double span = b.offset - a.offset;
            double f = span <= 0 ? 1 : Math.max(0, Math.min(1, (p - a.offset) / span));
            f = (a.ease != null ? a.ease : ease).at(f);
            return new Object[]{a.value, b.value, f};
        }

        List<Fn> transform(double t, List<Fn> base, Rectangle2D box) {
            if (!has("transform")) return null;
            double p = timing.progress(t);
            if (Double.isNaN(p)) return null;
            Object[] s = segment("transform", p, null);
            List<Fn> a = s[0] == null ? base : Fn.parse((String) s[0], box), b = s[1] == null ? base : Fn.parse((String) s[1], box);
            return Fn.mix(a, b, (Double) s[2]);
        }

        double[] colour(String property, double t, double[] base, SvgAnimation owner) {
            if (!has(property)) return null;
            double p = timing.progress(t);
            if (Double.isNaN(p)) return null;
            Object[] s = segment(property, p, null);
            double[] a = s[0] == null ? base : owner.rgba((String) s[0]), b = s[1] == null ? base : owner.rgba((String) s[1]);
            double f = (Double) s[2], r[] = new double[4];
            for (int k = 0; k < 4; k++) r[k] = a[k] + (b[k] - a[k]) * f;
            return r;
        }

        Double number(String property, double t, double base) {
            if (!has(property)) return null;
            double p = timing.progress(t);
            if (Double.isNaN(p)) return null;
            Object[] s = segment(property, p, null);
            double a = s[0] == null ? base : length((String) s[0], base), b = s[1] == null ? base : length((String) s[1], base);
            return a + (b - a) * (Double) s[2];
        }
    }

    /** The rules and keyframes of the SVG's style sheets (simple selectors: tag, #id, .class, descendant and child). */
    static final class Sheet {
        record Keyframe(double[] offsets, Map<String,String> decls) {}
        record Step(String tag, String id, List<String> classes, char combinator) {}
        record Rule(List<Step> selector, int specificity, int order, Map<String,String> decls) {}
        final List<Rule> rules = new ArrayList<>();
        final Map<String,List<Keyframe>> keyframes = new HashMap<>();
        private final Map<Element,Map<String,String>> cache = new IdentityHashMap<>();
        private static final Pattern KEYFRAMES = Pattern.compile("@(?:-webkit-|-moz-|-o-)?keyframes\\s+(.+)", Pattern.DOTALL);

        static Sheet parse(String text) {
            Sheet sheet = new Sheet();
            sheet.read(text.replaceAll("(?s)/\\*.*?\\*/", "").replace("<![CDATA[", "").replace("]]>", ""));
            return sheet;
        }

        private void read(String text) {
            int i = 0;
            while (i < text.length()) {
                int open = text.indexOf('{', i);
                if (open < 0) break;
                int close = matching(text, open);
                String head = text.substring(i, open);
                head = head.substring(head.lastIndexOf(';') + 1).strip();
                String body = text.substring(open + 1, Math.max(open + 1, close));
                if (head.startsWith("@")) {
                    Matcher m = KEYFRAMES.matcher(head);
                    if (m.matches()) keyframes.put(unquote(m.group(1).strip()), frames(body));
                    else if (head.startsWith("@media") || head.startsWith("@supports")) read(body);
                } else {
                    Map<String,String> decls = declarations(body);
                    for (String selector : split(head, ',')) {
                        List<Step> steps = selector(selector.strip());
                        if (steps == null) continue;
                        int spec = 0;
                        for (Step s : steps) spec += (s.id != null ? 100 : 0) + 10 * s.classes.size() + (s.tag != null ? 1 : 0);
                        rules.add(new Rule(steps, spec, rules.size(), decls));
                    }
                }
                i = close + 1;
            }
        }

        private static int matching(String text, int open) {
            int depth = 0;
            for (int i = open; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '{') depth++;
                else if (c == '}' && --depth == 0) return i;
            }
            return text.length();
        }

        private static List<Keyframe> frames(String body) {
            List<Keyframe> list = new ArrayList<>();
            int i = 0;
            while (i < body.length()) {
                int open = body.indexOf('{', i);
                if (open < 0) break;
                int close = matching(body, open);
                List<Double> offsets = new ArrayList<>();
                for (String s : body.substring(i, open).split(",")) {
                    s = s.strip().toLowerCase(Locale.ROOT);
                    if (s.equals("from")) offsets.add(0.0);
                    else if (s.equals("to")) offsets.add(1.0);
                    else if (s.endsWith("%")) try { offsets.add(Double.parseDouble(s.substring(0, s.length() - 1).strip()) / 100); } catch (NumberFormatException ignored) {}
                }
                double[] o = offsets.stream().mapToDouble(Double::doubleValue).toArray();
                if (o.length > 0) list.add(new Keyframe(o, declarations(body.substring(open + 1, Math.min(close, body.length())))));
                i = close + 1;
            }
            return list;
        }

        static Map<String,String> declarations(String text) {
            Map<String,String> result = new LinkedHashMap<>();
            if (text == null) return result;
            for (String item : split(text, ';')) {
                int colon = item.indexOf(':');
                if (colon <= 0) continue;
                String key = item.substring(0, colon).strip().toLowerCase(Locale.ROOT), value = item.substring(colon + 1).strip();
                if (key.startsWith("-webkit-") || key.startsWith("-moz-")) key = key.substring(key.indexOf('-', 1) + 1);
                value = value.replaceAll("(?i)\\s*!important$", "");
                result.put(key, value);
            }
            return result;
        }

        /** Splits at sep outside parentheses and quotes (a space separator splits at any run of white space). */
        static List<String> split(String text, char sep) {
            List<String> out = new ArrayList<>();
            int depth = 0, start = 0;
            char quote = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quote != 0) { if (c == quote) quote = 0; continue; }
                if (c == '"' || c == '\'') quote = c;
                else if (c == '(') depth++;
                else if (c == ')') depth = Math.max(0, depth - 1);
                else if (depth == 0 && (sep == ' ' ? Character.isWhitespace(c) : c == sep)) { out.add(text.substring(start, i)); start = i + 1; }
            }
            out.add(text.substring(start));
            if (sep == ' ') out.removeIf(String::isBlank);
            return out;
        }

        static String unquote(String s) {
            s = s.strip();
            if (s.length() >= 2 && (s.startsWith("\"") && s.endsWith("\"") || s.startsWith("'") && s.endsWith("'"))) return s.substring(1, s.length() - 1);
            return s;
        }

        private static List<Step> selector(String text) {
            if (text.isEmpty() || text.matches(".*[:\\[+~].*")) return null;
            List<Step> steps = new ArrayList<>();
            char combinator = ' ';
            for (String token : text.replace(">", " > ").split("\\s+")) {
                if (token.isEmpty()) continue;
                if (token.equals(">")) { combinator = '>'; continue; }
                Matcher m = Pattern.compile("([#.]?)([^#.]+)").matcher(token);
                String tag = null, id = null;
                List<String> classes = new ArrayList<>();
                while (m.find()) {
                    switch (m.group(1)) {
                        case "#": id = m.group(2); break;
                        case ".": classes.add(m.group(2)); break;
                        default: if (!m.group(2).equals("*")) tag = m.group(2); break;
                    }
                }
                steps.add(new Step(tag, id, classes, combinator));
                combinator = ' ';
            }
            return steps.isEmpty() ? null : steps;
        }

        Map<String,String> matching(Element e) {
            Map<String,String> cached = cache.get(e);
            if (cached != null) return cached;
            List<Rule> hits = new ArrayList<>();
            for (Rule r : rules) if (matches(e, r.selector, r.selector.size() - 1)) hits.add(r);
            hits.sort((a, b) -> a.specificity != b.specificity ? Integer.compare(a.specificity, b.specificity) : Integer.compare(a.order, b.order));
            Map<String,String> result = new HashMap<>();
            for (Rule r : hits) result.putAll(r.decls);
            cache.put(e, result);
            return result;
        }

        private static boolean matches(Element e, List<Step> steps, int index) {
            Step s = steps.get(index);
            if (!fits(e, s)) return false;
            if (index == 0) return true;
            Node parent = e.getParentNode();
            if (s.combinator == '>') return parent instanceof Element p && matches(p, steps, index - 1);
            for (Node n = parent; n instanceof Element p; n = n.getParentNode())
                if (matches(p, steps, index - 1)) return true;
            return false;
        }

        private static boolean fits(Element e, Step s) {
            if (s.tag != null && !s.tag.equals(name(e))) return false;
            if (s.id != null && !s.id.equals(e.getAttribute("id"))) return false;
            if (!s.classes.isEmpty()) {
                List<String> own = List.of(e.getAttribute("class").strip().split("\\s+"));
                for (String c : s.classes) if (!own.contains(c)) return false;
            }
            return true;
        }
    }

    // ------------------------------------------------------------------------------------------------ numbers

    static double[] nums(String value) {
        List<Double> list = new ArrayList<>();
        Matcher m = NUMBER.matcher(value == null ? "" : value);
        while (m.find()) try { list.add(Double.parseDouble(m.group())); } catch (NumberFormatException ignored) {}
        double[] r = new double[list.size()];
        for (int i = 0; i < r.length; i++) r[i] = list.get(i);
        return r;
    }

    private static double[] list(String value) {
        String[] parts = value.split(";");
        double[] r = new double[parts.length];
        for (int i = 0; i < parts.length; i++) r[i] = length(parts[i], 0);
        return r;
    }

    static double length(String s, double fallback) {
        double[] n = nums(s);
        return n.length > 0 ? n[0] : fallback;
    }

    private static double clamp01(double v) { return Math.max(0, Math.min(1, v)); }
}
