import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's touch tool: a phone's fingers on the card (tap, long press, swipe, pinch, or paths of several fingers) and the
 * touch controls held, made into a gesture that hz's play loop walks on the stack's clock (HeadlessTouch, CliSession.play).
 */
final class HzMcpTouch {
	private HzMcpTouch() {}

	static final String GESTURES = "tap, long_press, swipe, pinch, fingers";
	private static final double MAX_SECONDS = 60;

	/** A point of the card from a tool's argument ([x, y], or a part: its centre) */
	interface Points { int[] of(Object at, String what) throws HzMcp.ToolError; }

	/** What the gesture is called (the given one, else from the arguments: fingers, from → swipe, x/object → tap; none: only the
	 *  touch controls) */
	static String kind(Map<String, Object> a) throws HzMcp.ToolError {
		String k = HzMcp.str(a, "gesture");
		if (k == null || k.isBlank()) {
			if (a.get("fingers") != null) return "fingers";
			if (a.get("from") != null) return "swipe";
			if (a.get("x") != null || a.get("object") != null) return "tap";
			if (a.get("controls") != null) return "controls";
			throw new HzMcp.ToolError("touch needs a gesture (" + GESTURES + ") with its places, or controls to hold");
		}
		k = k.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_').replace('-', '_');
		if (k.equals("longpress") || k.equals("press")) k = "long_press";
		if (!List.of("tap", "long_press", "swipe", "pinch", "fingers").contains(k)) throw new HzMcp.ToolError("gesture: one of " + GESTURES);
		return k;
	}

	/** The gesture the arguments describe on a card of this size */
	static HeadlessTouch.Gesture gesture(Map<String, Object> a, String kind, Points points, int width, int height) throws HzMcp.ToolError {
		List<HeadlessTouch.Finger> fingers = new ArrayList<>();
		switch (kind) {
			case "tap": case "long_press": {
				int[] p = a.get("x") instanceof Number && a.get("y") instanceof Number
					? new int[] {HzMcp.num(a, "x", 0), HzMcp.num(a, "y", 0)} : points.of(a.get("object"), "object (or x and y)");
				inside(p, width, height, "the place");
				long n = nanos(a, "seconds", kind.equals("tap") ? 0.1 : 1.0);
				fingers.add(new HeadlessTouch.Finger(1, new int[] {p[0]}, new int[] {p[1]}, 0, n));
				break;
			}
			case "swipe": {
				int[] f = points.of(a.get("from"), "from"), t = points.of(a.get("to"), "to");
				inside(f, width, height, "from");
				fingers.add(new HeadlessTouch.Finger(1, new int[] {f[0], t[0]}, new int[] {f[1], t[1]}, 0, nanos(a, "seconds", 0.3)));
				break;
			}
			case "pinch": {
				int[] c = a.get("center") != null ? points.of(a.get("center"), "center") : new int[] {width / 2, height / 2};
				double d0 = number(a, "from_distance", 200), d1 = number(a, "to_distance", 60), angle = Math.toRadians(number(a, "angle", 0));
				if (d0 < 0 || d1 < 0) throw new HzMcp.ToolError("from_distance and to_distance: the fingers' distance apart, 0 or more");
				double ux = Math.cos(angle) / 2, uy = Math.sin(angle) / 2;
				long n = nanos(a, "seconds", 0.5);
				for (int s = -1; s <= 1; s += 2) {
					int[] xs = {(int) Math.round(c[0] + s * ux * d0), (int) Math.round(c[0] + s * ux * d1)};
					int[] ys = {(int) Math.round(c[1] + s * uy * d0), (int) Math.round(c[1] + s * uy * d1)};
					inside(new int[] {xs[0], ys[0]}, width, height, "a finger's start (center ± from_distance/2)");
					fingers.add(new HeadlessTouch.Finger(fingers.size() + 1, xs, ys, 0, n));
				}
				break;
			}
			case "fingers": {
				List<Object> list = LspJson.list(a, "fingers");
				if (list.isEmpty()) throw new HzMcp.ToolError("fingers: a list of fingers, each {path: [[x, y], …], start, seconds}");
				if (list.size() > TouchInput.MAX_FINGERS) throw new HzMcp.ToolError("fingers: at most " + TouchInput.MAX_FINGERS);
				for (Object o : list) {
					if (!(o instanceof Map<?, ?> f)) throw new HzMcp.ToolError("fingers: each one {path: [[x, y], …], start, seconds}");
					@SuppressWarnings("unchecked") Map<String, Object> fm = (Map<String, Object>) f;
					List<Object> path = LspJson.list(fm, "path");
					if (path.isEmpty()) throw new HzMcp.ToolError("fingers: each one needs a path: its points [x, y] (or parts) in order");
					int[] xs = new int[path.size()], ys = new int[path.size()];
					for (int i = 0; i < path.size(); i++) { int[] p = points.of(path.get(i), "a path's point"); xs[i] = p[0]; ys[i] = p[1]; }
					inside(new int[] {xs[0], ys[0]}, width, height, "a finger's first point");
					long start = Math.round(number(fm, "start", 0) * 1e9);
					if (start < 0 || start > MAX_SECONDS * 1e9) throw new HzMcp.ToolError("a finger's start: seconds from the gesture's start, 0 to " + (int) MAX_SECONDS);
					fingers.add(new HeadlessTouch.Finger(fingers.size() + 1, xs, ys, start, nanos(fm, "seconds", 0.3)));
				}
				break;
			}
			default: break; // only the controls
		}
		List<String> buttons = new ArrayList<>();
		double sx = 0, sy = 0;
		if (a.get("controls") instanceof Map<?, ?> c) {
			for (Object b : c.get("buttons") instanceof List<?> l ? l : List.of()) buttons.add(InputActions.key(String.valueOf(b)));
			if (c.get("stick") instanceof List<?> s && s.size() == 2 && s.get(0) instanceof Number x && s.get(1) instanceof Number y) {
				sx = x.doubleValue(); sy = y.doubleValue();
				if (Math.abs(sx) > 1 || Math.abs(sy) > 1) throw new HzMcp.ToolError("controls.stick: [x, y], each -1 to 1 (right and down are positive)");
			} else if (c.get("stick") != null) throw new HzMcp.ToolError("controls.stick: [x, y], each -1 to 1 (right and down are positive)");
		} else if (a.get("controls") != null) throw new HzMcp.ToolError("controls: {buttons: [action names], stick: [x, y]}");
		if (fingers.isEmpty() && buttons.isEmpty() && sx == 0 && sy == 0) throw new HzMcp.ToolError("controls: give buttons to hold or a stick that is not [0, 0]");
		return new HeadlessTouch.Gesture(fingers, HzMcp.bool(a, "mouse", true), buttons, sx, sy);
	}

	/** How long the run takes: the gesture, a turn more to let the fingers go, then after; only controls: seconds (default 1) */
	static long runNanos(Map<String, Object> a, HeadlessTouch.Gesture g) throws HzMcp.ToolError {
		long n = g.fingers.isEmpty() ? nanos(a, "seconds", 1) : g.length() + 2 * 16_666_667L;
		return n + Math.round(Math.max(0, Math.min(MAX_SECONDS, number(a, "after", 0))) * 1e9);
	}

	/** The reply's account of the gesture: each finger's way, the first finger as the mouse, the messages sent (repeats counted) */
	static void describe(Map<String, Object> m, String kind, HeadlessTouch.Gesture g, boolean touchMessages, List<TouchInput.Control> shown) {
		m.put("gesture", kind);
		if (!g.fingers.isEmpty()) {
			List<Object> fs = new ArrayList<>();
			for (HeadlessTouch.Finger f : g.fingers) {
				Map<String, Object> one = LspJson.obj("id", f.id, "from", List.of(f.xs[0], f.ys[0]));
				if (f.xs.length > 1) one.put("to", List.of(f.xs[f.xs.length - 1], f.ys[f.ys.length - 1]));
				one.put("down", f.start / 1e9);
				one.put("up", f.end() / 1e9);
				fs.add(one);
			}
			m.put("fingers", fs);
			if (g.mouse) m.put("mouse", "finger " + g.fingers.get(0).id + " is the mouse too (mouseDown, mouseStillDown, mouseUp; the mouseLoc)");
		}
		// in order, the messages sent while fingers move (mouseStillDown, touchMove) counted together up to the next other one
		List<Object> said = new ArrayList<>();
		java.util.LinkedHashMap<String, Integer> moving = new java.util.LinkedHashMap<>();
		for (String s : new ArrayList<>(HeadlessTouch.sent)) {
			if (s.equals("mouseStillDown") || s.startsWith("touchMove ")) { moving.merge(s, 1, Integer::sum); continue; }
			for (Map.Entry<String, Integer> e : moving.entrySet()) said.add(e.getValue() > 1 ? e.getKey() + " ×" + e.getValue() : e.getKey());
			moving.clear();
			said.add(s);
		}
		for (Map.Entry<String, Integer> e : moving.entrySet()) said.add(e.getValue() > 1 ? e.getKey() + " ×" + e.getValue() : e.getKey());
		m.put("sent", said);
		if (!touchMessages && !g.fingers.isEmpty())
			m.put("touchNote", "A HyperCard (or OpenXTalk) stack gets no touchStart/touchMove/touchEnd, as in the player: the first finger is its mouse");
		if (!shown.isEmpty()) {
			List<Object> cs = new ArrayList<>();
			for (TouchInput.Control c : shown) cs.add(c.stick ? LspJson.obj("stick", new ArrayList<Object>(c.keys)) : LspJson.obj("button", c.keys.get(0), "label", c.label));
			m.put("touchControls", cs);
		}
		if (g.controls()) {
			List<Object> missing = new ArrayList<>();
			for (String b : g.buttons) {
				boolean there = false;
				for (TouchInput.Control c : shown) if (!c.stick && c.keys.contains(b)) there = true;
				if (!there) missing.add(b);
			}
			boolean stick = false;
			for (TouchInput.Control c : shown) if (c.stick) stick = true;
			if (!missing.isEmpty()) m.put("controlsNotShown", missing);
			if ((g.stickX != 0 || g.stickY != 0) && !stick) m.put("stickNotShown", true);
			if (!missing.isEmpty() || (g.stickX != 0 || g.stickY != 0) && !stick)
				m.put("controlsNote", "Only what the card's touch controls show can be held (its touchControls, else the stack's; auto: the actions bound to touch "
					+ "that the scripts have read so far, so a stack may need to run a moment first)");
		}
	}

	private static void inside(int[] p, int width, int height, String what) throws HzMcp.ToolError {
		if (p[0] < 0 || p[1] < 0 || p[0] >= width || p[1] >= height)
			throw new HzMcp.ToolError(what + " " + p[0] + "," + p[1] + " is not on the card (0,0 to " + (width - 1) + "," + (height - 1) + "): a finger starts on the card");
	}

	private static double number(Map<String, Object> a, String k, double otherwise) throws HzMcp.ToolError {
		Object v = a.get(k);
		if (v == null) return otherwise;
		if (v instanceof Number n && Double.isFinite(n.doubleValue())) return n.doubleValue();
		throw new HzMcp.ToolError(k + ": a number");
	}

	private static long nanos(Map<String, Object> a, String k, double otherwise) throws HzMcp.ToolError {
		double s = number(a, k, otherwise);
		if (!(s >= 0) || s > MAX_SECONDS) throw new HzMcp.ToolError(k + ": seconds, 0 to " + (int) MAX_SECONDS);
		return Math.round(s * 1e9);
	}
}
