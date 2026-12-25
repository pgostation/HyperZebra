import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Action names (INPUT-TOUCH-PWA-SPEC-ja.md §3): "jump", "ok", "move x" bound to keys, game controller buttons and axes, the
 * mouse and (stage 2) the touch controls, read by actionHeld, actionPressed, actionReleased, actionAxis, actionVector and the
 * actionDevice from the game tick's picture of the input (GameInput), as keyHeld reads it.
 * <p>
 * A stack's actions are lines "name: binding, binding, …" (its actions property, saved as the stack's {@code <actions>});
 * the standard ones (STANDARD) are there unless a line of the stack's names them again. Bindings:
 * <pre>
 *   space  z  left  65361        a key (as keyHeld names it)
 *   left right   a d             two keys: the negative and the positive side of an axis
 *   pad 1 … pad 32, pad up …     a controller button or a direction of its hat
 *   pad left right               two of them: an axis
 *   pad x+  pad lt               one side of a controller axis (a button past 0.5)
 *   pad x                        a controller axis, both sides (a dead zone of 0.2)
 *   mouse                        the mouse button (a touch screen's first finger)
 *   touch                        the touch controls show it (INPUT-TOUCH-PWA-SPEC-ja.md §4.2)
 *   "Jump"                       its label on the touch controls and in help
 * </pre>
 */
final class InputActions {
	private InputActions(){}

	/** The standard actions (§3.2, decided 2026-12-02: ok and cancel) */
	static final String STANDARD = String.join("\n",
		"left: left, a, pad left, pad x-, touch",
		"right: right, d, pad right, pad x+, touch",
		"up: up, w, pad up, pad y-, touch",
		"down: down, s, pad down, pad y+, touch",
		"move x: left right, a d, pad left right, pad x, touch",
		"move y: up down, w s, pad up down, pad y, touch",
		"ok: space, z, return, pad 1, touch, \"OK\"",
		"cancel: x, escape, backspace, pad 2, touch, \"Cancel\"",
		"start: p, pad 10, \"Start\"",
		// a camera that follows and that the player turns (FOLLOW-CAMERA-3D-SPEC-ja.md §3.3): the right stick
		"look x: pad rx",
		"look y: pad ry");

	static final float DEAD_ZONE = 0.2f;

	static final int KEY = 0, KEYS = 1, PAD = 2, PADS = 3, PAD_SIDE = 4, PAD_AXIS = 5, MOUSE = 6;

	/** One binding: kind, keys (KEYS_DOWN_QUERY places) or axis, pad bits, the side of an axis */
	static final class Binding {
		final int kind, a, b; final long bitA, bitB; final int sign;
		Binding(int kind, int a, int b, long bitA, long bitB, int sign) { this.kind = kind; this.a = a; this.b = b; this.bitA = bitA; this.bitB = bitB; this.sign = sign; }
		/** -1 to 1 (a button: 0 or 1) */
		double value(boolean before) {
			switch (kind) {
				case KEY: return GameInput.keyBit(a, before) ? 1 : 0;
				case KEYS: return (GameInput.keyBit(b, before) ? 1 : 0) - (GameInput.keyBit(a, before) ? 1 : 0);
				case PAD: return (GameInput.padBits(before) & bitA) != 0 ? 1 : 0;
				case PADS: { long p = GameInput.padBits(before); return ((p & bitB) != 0 ? 1 : 0) - ((p & bitA) != 0 ? 1 : 0); }
				case PAD_SIDE: { double v = axis(GameInput.padAxisValues(before), a) * sign; return v > 0 ? v : 0; }
				case PAD_AXIS: return axis(GameInput.padAxisValues(before), a);
				case MOUSE: return GameInput.mouseBit(before) ? 1 : 0;
			}
			return 0;
		}
		boolean usesPad() { return kind == PAD || kind == PADS || kind == PAD_SIDE || kind == PAD_AXIS; }
	}
	/** A controller axis past the dead zone, stretched to 0-1 again */
	static double axis(float[] v, int i) {
		double x = v != null && i < v.length ? v[i] : 0;
		if (Math.abs(x) <= DEAD_ZONE) return 0;
		return Math.signum(x) * Math.min(1, (Math.abs(x) - DEAD_ZONE) / (1 - DEAD_ZONE));
	}

	/** An action: its name (as written), its bindings, its label, whether it is an axis and shows on the touch controls */
	static final class Action {
		final String name, line; final List<Binding> bindings = new ArrayList<>(); String label = ""; boolean touch, axis;
		Action(String name, String line) { this.name = name; this.line = line; }
		double value(boolean before) {
			double best = 0;
			for (Binding b : bindings) { double v = b.value(before); if (Math.abs(v) > Math.abs(best)) best = v; }
			if (touch) { double v = TouchInput.actionValue(key(name), before); if (Math.abs(v) > Math.abs(best)) best = v; } // (the touch controls, §4.3)
			return best;
		}
		boolean held(boolean before) { return Math.abs(value(before)) >= 0.5; }
		boolean usesPad() { for (Binding b : bindings) if (b.usesPad()) return true; return false; }
	}

	// ================================================================== the table

	/** The lines of an action text: name → action; a line that cannot be read is an error naming it */
	static LinkedHashMap<String, Action> parse(String text) throws xTalkException {
		LinkedHashMap<String, Action> out = new LinkedHashMap<>();
		if (text == null) return out;
		for (String raw : text.split("\r\n|\r|\n")) {
			String line = raw.trim();
			if (line.isEmpty() || line.startsWith("--")) continue;
			int colon = line.indexOf(':');
			if (colon <= 0) throw new xTalkException("An action is written as name: bindings ({0})", line);
			String name = line.substring(0, colon).trim().replaceAll("\\s+", " ");
			Action a = new Action(name, name + ": " + line.substring(colon + 1).trim());
			for (String part : splitBindings(line.substring(colon + 1))) binding(a, part.trim());
			out.put(key(name), a);
		}
		return out;
	}
	/** The bindings of a line: by commas, not those inside a label's quotes */
	private static List<String> splitBindings(String s) {
		List<String> out = new ArrayList<>();
		StringBuilder b = new StringBuilder();
		boolean quoted = false;
		for (char c : s.toCharArray()) {
			if (c == '"') quoted = !quoted;
			if (c == ',' && !quoted) { out.add(b.toString()); b.setLength(0); } else b.append(c);
		}
		out.add(b.toString());
		return out;
	}
	private static final String[] AXES = {"x", "y", "z", "rx", "ry", "rz", "lt", "rt"};
	private static int axisIndex(String t) { for (int i = 0; i < AXES.length; i++) if (AXES[i].equals(t)) return i; return -1; }

	private static void binding(Action a, String t) throws xTalkException {
		if (t.isEmpty()) return;
		if (t.startsWith("\"")) { a.label = t.replace("\"", "").trim(); return; }
		String lower = t.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
		if (lower.equals("touch")) { a.touch = true; return; }
		if (lower.equals("mouse")) { a.bindings.add(new Binding(MOUSE, 0, 0, 0, 0, 1)); return; }
		if (lower.startsWith("pad ")) {
			String[] w = lower.substring(4).trim().split(" ");
			if (w.length == 1) {
				String k = w[0];
				if (k.endsWith("+") || k.endsWith("-")) {
					int ax = axisIndex(k.substring(0, k.length() - 1));
					if (ax < 0) throw new xTalkException("No such controller axis in the action {0}: {1}", a.name, t);
					a.bindings.add(new Binding(PAD_SIDE, ax, 0, 0, 0, k.endsWith("+") ? 1 : -1));
					return;
				}
				int ax = axisIndex(k);
				if (ax >= 6) { a.bindings.add(new Binding(PAD_SIDE, ax, 0, 0, 0, 1)); return; } // (the triggers: 0 to 1)
				if (ax >= 0) { a.bindings.add(new Binding(PAD_AXIS, ax, 0, 0, 0, 1)); a.axis = true; return; }
				a.bindings.add(new Binding(PAD, 0, 0, padBit(a, t, k), 0, 1));
				return;
			}
			if (w.length == 2) { a.bindings.add(new Binding(PADS, 0, 0, padBit(a, t, w[0]), padBit(a, t, w[1]), 1)); a.axis = true; return; }
			throw new xTalkException("Cannot read the binding of the action {0}: {1}", a.name, t);
		}
		String[] w = t.trim().split("\\s+");
		if (w.length == 1) { a.bindings.add(new Binding(KEY, keyIndex(a, t, w[0]), 0, 0, 0, 1)); return; }
		if (w.length == 2) { a.bindings.add(new Binding(KEYS, keyIndex(a, t, w[0]), keyIndex(a, t, w[1]), 0, 0, 1)); a.axis = true; return; }
		throw new xTalkException("Cannot read the binding of the action {0}: {1}", a.name, t);
	}
	private static long padBit(Action a, String t, String k) throws xTalkException {
		try { return GameInput.padBit("pad", new String[]{k}); }
		catch (xTalkException e) { throw new xTalkException("No such controller button in the action {0}: {1}", a.name, t); }
	}
	private static int keyIndex(Action a, String t, String k) throws xTalkException {
		try { return GameInput.key("key", new String[]{k}); }
		catch (xTalkException e) { throw new xTalkException("No such key in the action {0}: {1}", a.name, t); }
	}
	static String key(String name) { return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT); }

	private static LinkedHashMap<String, Action> standard;
	private static String cachedText;
	private static LinkedHashMap<String, Action> cachedTable;

	/** The standard actions (read once) */
	static synchronized LinkedHashMap<String, Action> standard() {
		if (standard == null) {
			try { standard = parse(STANDARD); } catch (xTalkException e) { throw new IllegalStateException(e); }
		}
		return standard;
	}
	/** A stack's actions: the standard ones, those its own lines name replaced, its others after them; then the player's
	 *  own bindings (§3.5: kept outside the stack, UiHost.playerActions) in place of the bindings of the actions they name */
	static synchronized LinkedHashMap<String, Action> of(OStack st) {
		String text = st == null || st.actions == null ? "" : st.actions;
		String player = st == null ? "" : playerText(st);
		String key = text + "\u0000" + player;
		if (cachedTable != null && key.equals(cachedText)) return cachedTable;
		LinkedHashMap<String, Action> own;
		try { own = parse(text); } catch (xTalkException e) { own = new LinkedHashMap<>(); } // (checked when it was set)
		LinkedHashMap<String, Action> all = new LinkedHashMap<>(standard());
		all.putAll(own);
		LinkedHashMap<String, Action> players;
		try { players = parse(player); } catch (xTalkException e) { players = new LinkedHashMap<>(); }
		for (Map.Entry<String, Action> e : players.entrySet()) {
			Action a = all.get(e.getKey());
			if (a == null) continue; // (an action the stack no longer has)
			Action p = e.getValue();
			// (the player changes what it is bound to; its label and its place on the touch controls stay the author's)
			Action merged = new Action(a.name, a.line);
			merged.bindings.addAll(p.bindings);
			merged.label = a.label; merged.touch = a.touch; merged.axis = a.axis || p.axis;
			all.put(e.getKey(), merged);
		}
		cachedText = key; cachedTable = all;
		return all;
	}

	/** The player's own bindings for the stack (§3.5): lines "name: bindings" (no touch, no label: those are the author's) */
	static String playerText(OStack st) {
		try { String t = UiHost.get().playerActions(st); return t == null ? "" : t; } catch (RuntimeException e) { return ""; }
	}
	/** the playerActions of a stack set: checked (each line an action the stack has), kept by the host outside the stack */
	static void setPlayerText(OStack st, String text) throws xTalkException {
		LinkedHashMap<String, Action> parsed = parse(text);
		LinkedHashMap<String, Action> author = new LinkedHashMap<>(standard());
		try { author.putAll(parse(st.actions)); } catch (xTalkException e) { }
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, Action> e : parsed.entrySet()) {
			if (!author.containsKey(e.getKey())) throw new xTalkException("No such action: {0}", e.getValue().name);
			String line = e.getValue().line;
			// (the label and touch are the author's: left out of the player's line)
			StringBuilder kept = new StringBuilder();
			for (String part : line.substring(line.indexOf(':') + 1).split(",")) {
				String t = part.trim();
				if (t.isEmpty() || t.startsWith("\"") || t.equalsIgnoreCase("touch")) continue;
				kept.append(kept.length() > 0 ? ", " : "").append(t);
			}
			b.append(b.length() > 0 ? "\n" : "").append(e.getValue().name).append(": ").append(kept);
		}
		UiHost.get().savePlayerActions(st, b.toString());
		synchronized (InputActions.class) { cachedTable = null; }
	}

	/** the actions of a stack: its own lines, then the standard ones it did not name again */
	static String text(OStack st) {
		String own = st == null || st.actions == null ? "" : st.actions;
		LinkedHashMap<String, Action> mine;
		try { mine = parse(own); } catch (xTalkException e) { mine = new LinkedHashMap<>(); }
		StringBuilder b = new StringBuilder();
		for (Action a : mine.values()) b.append(b.length() > 0 ? "\n" : "").append(a.line);
		for (Map.Entry<String, Action> e : standard().entrySet()) if (!mine.containsKey(e.getKey())) b.append(b.length() > 0 ? "\n" : "").append(e.getValue().line);
		return b.toString();
	}
	/** set the actions of a stack: checked; the lines that are the standard ones as they are are not kept (§6) */
	static String ownText(String text) throws xTalkException {
		LinkedHashMap<String, Action> parsed = parse(text);
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String, Action> e : parsed.entrySet()) {
			Action s = standard().get(e.getKey());
			if (s != null && s.line.equals(e.getValue().line)) continue;
			b.append(b.length() > 0 ? "\n" : "").append(e.getValue().line);
		}
		return b.toString();
	}

	// ================================================================== reading

	/** The last kind of input used: keyboard, pad, mouse (touch: stage 2) */
	private static volatile String device = "keyboard";
	/** The stack whose scripts read the actions (the controller is not also keys for it: §3.4) */
	private static volatile java.lang.ref.WeakReference<OStack> reader;

	/** A tick took its picture: which kind of input was used last (something pressed that was not before) */
	static void noteDevice(String keys, String keysBefore, boolean mouse, boolean mouseBefore, long pad, long padBefore, float[] axes, float[] axesBefore) {
		if (keys != null && keysBefore != null && keys.length() == keysBefore.length()) {
			for (int i = 0; i < keys.length(); i++) if (keys.charAt(i) == '1' && keysBefore.charAt(i) != '1') { device = "keyboard"; break; }
		}
		if (touchUsed()) device = "touch";
		if ((pad & ~padBefore) != 0) device = "pad";
		else if (axes != null) for (int i = 0; i < axes.length; i++) {
			float was = axesBefore != null && i < axesBefore.length ? axesBefore[i] : 0;
			if (Math.abs(axes[i]) > 0.5 && Math.abs(was) <= 0.5) { device = "pad"; break; }
		}
		if (mouse && !mouseBefore) device = "mouse";
	}

	/** A finger went down on the touch controls since the last tick (their buttons or the stick moved off the middle) */
	private static int[] touchBefore = new int[4];
	private static boolean touchUsed() {
		int[] c = UiHost.get().touchControlsNow();
		boolean used = c != null && c.length >= 4 && (((c[1] & ~touchBefore[1]) != 0) || (Math.hypot(c[2], c[3]) > 5000 && Math.hypot(touchBefore[2], touchBefore[3]) <= 5000));
		touchBefore = c == null || c.length < 4 ? new int[4] : c.clone();
		return used;
	}

	/** Whether the stack's scripts read actions bound to the controller: the controller is then not also keys and mouse
	 *  for it (GamepadHost, §3.4) */
	static boolean readsPad(OStack st) {
		java.lang.ref.WeakReference<OStack> r = reader;
		if (st == null || r == null || r.get() != st) return false;
		for (Action a : of(st).values()) if (a.usesPad()) return true;
		return false;
	}

	static Action action(String[] params, String function) throws xTalkException {
		if (params == null || params.length < 1 || params[0].trim().isEmpty()) throw new xTalkException("{0} needs an action", function);
		OStack st = HZ.stack();
		String k = key(params[0]);
		Action a = of(st).get(k);
		if (a == null) throw new xTalkException("No such action: {0}", params[0].trim());
		if (st != null && (reader == null || reader.get() != st)) reader = new java.lang.ref.WeakReference<>(st);
		if (st != null) read(st).add(k);
		return a;
	}

	// ================================================================== a dialogue's input (DIALOGUE-SPEC-ja.md §3.5)

	/** The actions that are a dialogue's while its window shows: the game reads them as not held */
	private static final java.util.Set<String> DIALOGUE = java.util.Set.of("ok", "cancel", "up", "down", "left", "right", "move x", "move y");
	/** Those of them not let go yet since the window went: the press that ended the dialogue is not one in the game */
	private static final java.util.Set<String> muted = new java.util.HashSet<>();

	static void mute() { synchronized (muted) { muted.addAll(DIALOGUE); } }
	static boolean muting() { synchronized (muted) { return !muted.isEmpty(); } }
	/** Whether the action is still not the game's */
	static boolean muted(String name) {
		synchronized (muted) {
			if (!muted.contains(name)) return false;
			if (GameInput.inTick()) return true; // (released() looks, at the start of a tick)
			Action a = of(HZ.stack()).get(name);
			if (a != null && a.held(false)) return true;
			muted.remove(name);
			return false;
		}
	}
	/** A tick took its picture: an action let go in it and in the one before is the game's again */
	static void released() {
		synchronized (muted) {
			if (muted.isEmpty()) return;
			Map<String, Action> all = of(HZ.stack());
			muted.removeIf(n -> { Action a = all.get(n); return a == null || !a.held(false) && !a.held(true); });
		}
	}
	/**
	 * An action's value now, -1 to 1, without the stack counting it as read: the engine's own look at it (a camera that follows
	 * reads look x and look y, Follow3D) leaves the controller as keys and mouse for a stack that does not read it (§3.4); 0
	 * when the stack has no such action
	 */
	static double peek(String name) {
		OStack st = HZ.stack();
		if (st == null) return 0;
		Action a;
		try { a = of(st).get(key(name)); } catch (RuntimeException e) { return 0; }
		return a == null || taken(a.name) ? 0 : a.value(false);
	}

	private static boolean taken(String name) {
		String k = key(name);
		return DIALOGUE.contains(k) && (Dialogues.holds() || muted(k));
	}

	/** Whether an action is held now by the keys (when {@code keys}), the controllers or the touch controls; the mouse is a
	 *  click for a dialogue, not an action */
	static boolean heldNow(OStack st, String name, boolean keys) {
		Action a = of(st).get(name);
		if (a == null) return false;
		String bits = keys ? GameInput.keysNow() : "";
		long pad = UiHost.get().padButtonsNow();
		float[] axes = null;
		for (Binding b : a.bindings) {
			switch (b.kind) {
				case KEY: if (b.a < bits.length() && bits.charAt(b.a) == '1') return true; break;
				case PAD: if ((pad & b.bitA) != 0) return true; break;
				case PAD_SIDE:
					if (axes == null) axes = UiHost.get().padAxesNow();
					if (axis(axes, b.a) * b.sign >= 0.5) return true;
					break;
				default: break;
			}
		}
		return a.touch && Math.abs(TouchInput.actionValue(key(a.name), false)) >= 0.5;
	}
	static boolean keyNow(int place) { String bits = GameInput.keysNow(); return place >= 0 && place < bits.length() && bits.charAt(place) == '1'; }
	static boolean keyNow(char c) { return keyNow(keyPlace(c)); }
	/** The place of the key a keyDown's character comes from (return, an arrow, a letter …), -1: none */
	static int keyPlace(char c) {
		String k;
		switch (c) {
			case '\n': case '\r': case 3: k = "return"; break;
			case 28: k = "left"; break;
			case 29: k = "right"; break;
			case 30: k = "up"; break;
			case 31: k = "down"; break;
			case 27: k = "escape"; break;
			case '\b': k = "backspace"; break;
			case ' ': k = "space"; break;
			default:
				if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')) return -1;
				k = String.valueOf(c);
		}
		try { return GameInput.key("key", new String[] {k}); } catch (xTalkException e) { return -1; }
	}
	/** Which of a dialogue's actions the key is bound to, or null */
	static String dialogueAction(OStack st, int place) {
		Map<String, Action> all = of(st);
		for (String n : new String[] {"ok", "up", "down", "left", "right", "cancel", "move x", "move y"}) {
			Action a = all.get(n);
			if (a != null) for (Binding b : a.bindings) if (b.kind == KEY && b.a == place || b.kind == KEYS && (b.a == place || b.b == place)) return n;
		}
		return null;
	}

	/** Whether a key (as keyHeld names it: escape, left …) is bound to an action the stack's scripts have read while the game
	 *  loop runs the card: HyperCard's own card moves for the key (Esc's go back, the arrows' go next / prev / back / forward)
	 *  are not done then (§3.7). The standard cancel is Esc: a game that went to its title on cancel was taken back by go back */
	static boolean gameKey(OStack st, OCard cd, String keyName) {
		if (st == null || cd == null || !GameLoop.drives(cd)) return false;
		java.util.Set<String> names;
		synchronized (InputActions.class) { names = READ.get(st); }
		if (names == null || names.isEmpty()) return false;
		int place;
		try { place = GameInput.key("key", new String[]{keyName}); } catch (xTalkException e) { return false; }
		Map<String, Action> all = of(st);
		for (String n : names.toArray(new String[0])) {
			Action a = all.get(n);
			if (a != null) for (Binding b : a.bindings)
				if ((b.kind == KEY && b.a == place) || (b.kind == KEYS && (b.a == place || b.b == place))) return true;
		}
		return false;
	}

	/** The action names a stack's scripts have read (the touch controls' "auto", §4.2) */
	private static final java.util.Map<OStack, java.util.Set<String>> READ = new java.util.WeakHashMap<>();
	static synchronized java.util.Set<String> read(OStack st) { return READ.computeIfAbsent(st, s -> java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>())); }

	/** actionHeld, actionPressed, actionReleased, actionAxis, actionVector, the actionDevice */
	static String function(String name, String[] params) throws xTalkException {
		switch (name) {
			case "actiondevice": return device;
			case "actionheld": { Action a = action(params, "actionHeld"); return Boolean.toString(!taken(a.name) && a.held(false)); }
			case "actionpressed": { Action a = action(params, "actionPressed"); return Boolean.toString(GameInput.inTick() && !taken(a.name) && a.held(false) && !a.held(true)); }
			case "actionreleased": { Action a = action(params, "actionReleased"); return Boolean.toString(GameInput.inTick() && !taken(a.name) && !a.held(false) && a.held(true)); }
			case "actionaxis": { Action a = action(params, "actionAxis"); return ONode3D.num(taken(a.name) ? 0 : round(a.value(false))); }
			case "actionvector": {
				if (params == null || params.length < 1 || params[0].trim().isEmpty()) throw new xTalkException("{0} needs an action", "actionVector");
				String n = params[0].trim();
				double x = action(new String[]{n + " x"}, "actionVector").value(false), y = action(new String[]{n + " y"}, "actionVector").value(false);
				if (taken(n + " x")) x = 0;
				if (taken(n + " y")) y = 0;
				double len = Math.hypot(x, y);
				if (len > 1) { x /= len; y /= len; }
				return ONode3D.num(round(x)) + "," + ONode3D.num(round(y));
			}
		}
		return null;
	}
	private static double round(double v) { return Math.round(v * 10000) / 10000.0; }
}
