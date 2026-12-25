import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Touch (INPUT-TOUCH-PWA-SPEC-ja.md §4): the fingers on the card and the touch controls made of the stack's actions.
 * <p>
 * Fingers: the host tells the fingers on the card as id, h, v (UiHost.touchesNow: the web player's touch pointers; the
 * desktop's mouse while it is held, as finger 1). {@code the touches} answers them a line each ("id,h,v"), from the game
 * tick's picture inside a tick; {@code touchLoc(id)} one finger's place. The player's loop sends {@code touchStart id},
 * {@code touchMove id} and {@code touchEnd id} to what is under a finger (a part, a sprite, else the card), touchMove at most
 * once a turn of the loop ({@link #poll}: true when it told about a finger). The first finger stays the mouse too (the page sends it as before).
 * <p>
 * Touch controls: the card's touchControls (else the stack's; "auto" unless set) name the actions shown as a stick and
 * buttons. "auto": the actions bound to touch that the scripts read. The list goes to the host as text with a version
 * ({@link #syncControls}); the host gives back for that version the buttons held (bits in the list's order) and the stick
 * (-1 to 1 each way), which the actions read (InputActions' touch binding).
 */
final class TouchInput {
	private TouchInput(){}

	/** The most fingers kept */
	static final int MAX_FINGERS = 10;
	/** The most buttons on the controls (§4.2) */
	static final int MAX_BUTTONS = 6;
	/** The actions the stick moves (§4.2): the four directions and the axes */
	static final java.util.Set<String> STICK_ACTIONS = java.util.Set.of("left", "right", "up", "down", "move x", "move y");

	// ================================================================== fingers

	private static int[] fingers = new int[0], fingersBefore = new int[0];
	private static int[] controls = new int[4], controlsBefore = new int[4];

	/** The game tick took its picture (GameInput.take) */
	static synchronized void take(boolean first) {
		if (first) {
			fingersBefore = fingers; fingers = now();
			controlsBefore = controls; controls = controlsNow();
		} else { fingersBefore = fingers; controlsBefore = controls; }
	}
	static synchronized void reset() { fingers = new int[0]; fingersBefore = new int[0]; controls = new int[4]; controlsBefore = new int[4]; }

	private static int[] now() { int[] f = UiHost.get().touchesNow(); return f == null ? new int[0] : f; }
	private static int[] controlsNow() { int[] c = UiHost.get().touchControlsNow(); return c == null || c.length < 4 ? new int[4] : c; }

	private static synchronized int[] picture() { return GameInput.inTick() ? fingers : now(); }

	/** the touches, touchLoc(id): null when the name is not one of them */
	static String function(String name, String[] params) throws xTalkException {
		switch (name) {
			case "touches": {
				int[] f = picture();
				StringBuilder b = new StringBuilder();
				for (int i = 0; i + 2 < f.length; i += 3) b.append(b.length() > 0 ? "\n" : "").append(f[i]).append(',').append(f[i + 1]).append(',').append(f[i + 2]);
				return b.toString();
			}
			case "touchloc": {
				if (params == null || params.length < 1 || params[0].trim().isEmpty()) throw new xTalkException("{0} needs a finger's number", "touchLoc");
				int id;
				try { id = Integer.parseInt(params[0].trim()); } catch (NumberFormatException e) { throw new xTalkException("{0} needs a finger's number", "touchLoc"); }
				int[] f = picture();
				for (int i = 0; i + 2 < f.length; i += 3) if (f[i] == id) return f[i + 1] + "," + f[i + 2];
				return "";
			}
		}
		return null;
	}

	/** The fingers the loop last told about: id → {h, v}, and the object each started on */
	private static final Map<Integer, int[]> told = new LinkedHashMap<>();
	private static final Map<Integer, OObject> startedOn = new LinkedHashMap<>();

	/**
	 * A turn of the player's loop (no handler running): touchStart for a new finger, touchMove for one that moved, touchEnd
	 * for one gone, each to the part or sprite under it where it started (else the card). Only for a stack that may use them
	 * (its words: hz1); nothing for a finger the host did not tell.
	 */
	static boolean poll(OCard cd) {
		OStack st = cd == null ? null : cd.stack;
		if (st == null || !TTalk.spritesOn()) { told.clear(); startedOn.clear(); return false; }
		boolean sent = false;
		int[] f = now();
		java.util.Set<Integer> seen = new java.util.HashSet<>();
		for (int i = 0; i + 2 < f.length; i += 3) {
			int id = f[i], x = f[i + 1], y = f[i + 2];
			seen.add(id);
			int[] was = told.get(id);
			if (was == null) {
				OObject target = HeadlessPointer.partAt(x, y, new boolean[1]);
				if (target == null) target = cd;
				startedOn.put(id, target);
				told.put(id, new int[]{x, y});
				send("touchStart", id, target); sent = true;
			} else if (was[0] != x || was[1] != y) {
				was[0] = x; was[1] = y;
				send("touchMove", id, startedOn.getOrDefault(id, cd)); sent = true;
			}
		}
		for (Integer id : new ArrayList<>(told.keySet())) {
			if (seen.contains(id)) continue;
			told.remove(id);
			OObject target = startedOn.remove(id);
			send("touchEnd", id, target == null ? cd : target); sent = true;
		}
		return sent;
	}
	private static void send(String message, int id, OObject target) {
		try {
			TTalk.CallMessage(message, Integer.toString(id), target, false, false);
			if (HeadlessTouch.active()) HeadlessTouch.sent.add(message + " " + id);
		}
		catch (RuntimeException e) { /* (a deleted target: nothing) */ }
	}
	/** No finger is down any more, without telling (hz mcp's touch starts afresh: HeadlessTouch) */
	static void forgetFingers() { told.clear(); startedOn.clear(); }

	// ================================================================== the touch controls

	/** One control: a stick (the actions it moves) or a button (one action) */
	static final class Control {
		final boolean stick; final List<String> keys = new ArrayList<>(); final String label;
		Control(boolean stick, String label) { this.stick = stick; this.label = label; }
	}

	private static volatile List<Control> shown = List.of();
	private static volatile int version;
	private static String sent = null;

	/** The touchControls in force on a card: its own, else its stack's, else auto */
	static String setting(OCard cd) {
		if (cd != null && cd.touchControls != null && !cd.touchControls.isEmpty()) return cd.touchControls;
		OStack st = cd == null ? null : cd.stack;
		if (st != null && st.touchControls != null && !st.touchControls.isEmpty()) return st.touchControls;
		return "auto";
	}

	/** The controls a card shows: a stick first (when any of its actions is shown), then the buttons in the table's order */
	static List<Control> controlsOf(OCard cd) {
		OStack st = cd == null ? null : cd.stack;
		if (st == null) return List.of();
		String setting = setting(cd).trim();
		if (setting.equalsIgnoreCase("none")) return List.of();
		Map<String, InputActions.Action> table = InputActions.of(st);
		List<String> names = new ArrayList<>();
		if (setting.equalsIgnoreCase("auto")) {
			java.util.Set<String> read = InputActions.read(st);
			for (Map.Entry<String, InputActions.Action> e : table.entrySet())
				if (e.getValue().touch && (read.contains(e.getKey()) || STICK_ACTIONS.contains(e.getKey()) && readsStick(read))) names.add(e.getKey());
		} else {
			for (String n : setting.split(",")) {
				String k = InputActions.key(n);
				if (k.equals("move")) { if (table.containsKey("move x")) names.add("move x"); if (table.containsKey("move y")) names.add("move y"); continue; }
				if (table.containsKey(k)) names.add(k);
			}
		}
		Control stick = null;
		List<Control> out = new ArrayList<>(), buttons = new ArrayList<>();
		for (String k : names) {
			InputActions.Action a = table.get(k);
			if (STICK_ACTIONS.contains(k) || a.axis) {
				if (stick == null) stick = new Control(true, "");
				if (!stick.keys.contains(k)) stick.keys.add(k);
			} else if (buttons.size() < MAX_BUTTONS && buttons.stream().noneMatch(c -> c.keys.contains(k))) {
				Control b = new Control(false, label(st, a));
				b.keys.add(k);
				buttons.add(b);
			}
		}
		if (stick != null) out.add(stick);
		out.addAll(buttons);
		return out;
	}
	/** Whether the scripts read a direction (any of the stick's actions) */
	private static boolean readsStick(java.util.Set<String> read) { for (String k : STICK_ACTIONS) if (read.contains(k)) return true; return false; }

	/** A button's label: its own (the stack's translation of it, else HyperZebra's), else its name */
	private static String label(OStack st, InputActions.Action a) {
		String l = a.label.isEmpty() ? a.name : a.label;
		String own = StackLanguages.lookup(st, l);
		if (own != null) return own;
		try { String t = HZ.intl() == null ? null : HZ.intl().getDialogText(l); if (t != null && !t.isEmpty()) return t; } catch (RuntimeException e) { }
		return l;
	}

	/**
	 * A turn of the player's loop: when the controls the card shows changed, the host is told (a version and the text
	 * "feedback\t1|0" then a line a control: "stick\tkeys" or "button\tkey\tlabel")
	 */
	static void syncControls(OCard cd) {
		List<Control> list = controlsOf(cd);
		OStack st = cd == null ? null : cd.stack;
		StringBuilder b = new StringBuilder("feedback\t").append(st != null && !st.touchFeedback ? "0" : "1");
		for (Control c : list) {
			b.append('\n').append(c.stick ? "stick" : "button").append('\t').append(String.join(",", c.keys));
			if (!c.stick) b.append('\t').append(c.label.replace('\t', ' ').replace('\n', ' '));
		}
		String text = list.isEmpty() ? "" : b.toString();
		if (text.equals(sent)) return;
		sent = text;
		shown = list;
		version++;
		UiHost.get().showTouchControls(version, text);
	}
	static void forget() { sent = null; sentActions = null; }

	private static String sentActions = null;
	/** A turn of the player's loop: the stack's actions, the player's own bindings and the names its scripts read, to the
	 *  host when they changed and the scripts read any (the page's Controls panel, INPUT-TOUCH-PWA-SPEC-ja.md §3.5) */
	static void syncActions(OStack st) {
		PlayerHost h = PlayerInput.host;
		if (st == null || h == null) return;
		java.util.Set<String> read = InputActions.read(st);
		if (read.isEmpty()) return;
		String author = InputActions.text(st), player = InputActions.playerText(st);
		String names;
		synchronized (read) { names = String.join("\n", read); }
		String key = author + "\u0000" + player + "\u0000" + names;
		if (key.equals(sentActions)) return;
		sentActions = key;
		h.showActions(author, player, names);
	}

	/** An action's value from the touch controls (-1 to 1; 0: not on them, or the controls the host held were for another
	 *  list) */
	static double actionValue(String key, boolean before) {
		int[] c;
		synchronized (TouchInput.class) { c = GameInput.inTick() ? (before ? controlsBefore : controls) : controlsNow(); }
		if (c == null || c.length < 4 || c[0] != version || c[0] == 0) return 0;
		List<Control> list = shown;
		int button = 0;
		for (Control ctl : list) {
			if (ctl.stick) {
				if (!ctl.keys.contains(key)) continue;
				double sx = c[2] / 10000.0, sy = c[3] / 10000.0;
				switch (key) {
					case "left": return Math.max(0, -sx);
					case "right": return Math.max(0, sx);
					case "up": return Math.max(0, -sy);
					case "down": return Math.max(0, sy);
				}
				return key.endsWith(" y") ? sy : sx;
			}
			if (ctl.keys.contains(key)) return (c[1] & (1 << button)) != 0 ? 1 : 0;
			button++;
		}
		return 0;
	}

	/** The controls shown now (tests) */
	static List<Control> shown() { return shown; }
	static int version() { return version; }
	static String lowerName(String s) { return s.toLowerCase(Locale.ROOT); }
}
