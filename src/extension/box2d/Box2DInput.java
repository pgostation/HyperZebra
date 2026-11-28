import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Box2D extension's keyboard (Box2Dxt Kit's Input module): the keys held are sampled once a frame, after the world's steps,
 * and the frame's presses and releases are the difference from the frame before, so held keys are smooth (no auto-repeat) and
 * no handler, focus or message path is needed. Keys are read as KStealKeyX reads them (UiHost.heldKeys: the desktop's
 * keyboard, the page's keys in the web player).
 *
 * Key names: left right up down space return escape shift control alt command backspace delete, a letter (either case) or
 * digit, any other single character, or a LiveCode key code (65361 left …), which b2kKeyCodes()/b2kKeyName() map.
 */
final class Box2DInput {
	static final Set<String> COMMANDS = Set.of("b2kinputon", "b2kinputoff", "b2kinputinject", "b2kinputinjectoff", "b2kbindaction", "b2kbindaxis");
	static final Set<String> FUNCTIONS = Set.of("b2kinputison", "b2kkeyisdown", "b2kkeypressed", "b2kkeyreleased", "b2kkeysheld",
		"b2kactionisdown", "b2kactionpressed", "b2kactionreleased", "b2kaxis", "b2kkeycodes", "b2kkeyname");

	/** the named keys: name → KStealKeyX token, LiveCode key codes */
	private static final Map<String,String> TOKENS = new HashMap<>();
	private static final Map<String,int[]> CODES = new HashMap<>();
	private static final List<String> NAMED = List.of("left", "right", "up", "down", "space", "return", "escape", "shift", "control", "alt", "command", "backspace", "delete");
	static {
		String[][] t = {{"left", "^al", "65361"}, {"right", "^ar", "65363"}, {"up", "^au", "65362"}, {"down", "^ad", "65364"}, {"space", " ", "32"},
			{"return", "^re", "65293,65421"}, {"escape", "^es", "65307"}, {"shift", "^sh", "65505,65506"}, {"control", "^ct", "65507,65508"},
			{"alt", "^op", "65513,65514"}, {"command", "^cm", "65511,65512"}, {"backspace", "^de", "65288"}, {"delete", "^dl", "65535"}};
		for (String[] row : t) {
			TOKENS.put(row[0], row[1]);
			String[] c = row[2].split(",");
			int[] codes = new int[c.length];
			for (int i = 0; i < c.length; i++) codes[i] = Integer.parseInt(c[i]);
			CODES.put(row[0], codes);
		}
	}

	private boolean on;
	private Set<String> held = new LinkedHashSet<>(), before = new LinkedHashSet<>();
	private Set<String> injected; // null: the keyboard
	/** keys a binding or a question named that are not in the usual set (punctuation) */
	private final Set<String> extra = new LinkedHashSet<>();
	private final Map<String,List<String>> actions = new HashMap<>();
	private final Map<String,List<String>[]> axes = new HashMap<>();
	private OStack stack;

	/** A key name as this module keeps it (lower case, aliases folded), or null */
	static String canonical(String key) {
		String k = key == null ? "" : key.trim();
		if (k.isEmpty()) return null;
		if (k.length() == 1) return k.toLowerCase(Locale.ROOT).equals(" ") ? "space" : k.toLowerCase(Locale.ROOT);
		String l = k.toLowerCase(Locale.ROOT);
		switch (l) {
			case "enter": return "return";
			case "esc": return "escape";
			case "ctrl": return "control";
			case "option": return "alt";
			case "cmd": return "command";
			case "del": return "delete";
			default: break;
		}
		if (TOKENS.containsKey(l)) return l;
		if (l.matches("[0-9]+")) { // a LiveCode key code
			int code = Integer.parseInt(l);
			for (var e : CODES.entrySet()) for (int c : e.getValue()) if (c == code) return e.getKey();
			if (code > 32 && code < 127) return String.valueOf((char) code).toLowerCase(Locale.ROOT);
		}
		return null;
	}
	private static String token(String name) {
		String t = TOKENS.get(name);
		if (t != null) return t;
		return name.length() == 1 && name.charAt(0) >= 32 && name.charAt(0) < 127 && name.charAt(0) != '^' ? name : null;
	}
	/** The keys held now: the injected set, else one KStealKeyX question for every key the module knows */
	private Set<String> sample() {
		if (injected != null) return new LinkedHashSet<>(injected);
		List<String> names = new ArrayList<>(NAMED);
		for (char c = 'a'; c <= 'z'; c++) names.add(String.valueOf(c));
		for (char c = '0'; c <= '9'; c++) names.add(String.valueOf(c));
		for (String e : extra) if (!names.contains(e)) names.add(e);
		StringBuilder q = new StringBuilder();
		List<String> asked = new ArrayList<>();
		for (String n : names) { String t = token(n); if (t != null) { q.append(t); asked.add(n); } }
		String bits = UiHost.get().heldKeys(q.toString());
		Set<String> out = new LinkedHashSet<>();
		for (int i = 0; i < asked.size() && i < bits.length(); i++) if (bits.charAt(i) == '1') out.add(asked.get(i));
		return out;
	}
	/** Once a frame (Physics2D.frame): this frame's keys; the frame before's become "before" */
	void tick(OStack stack, long us) {
		this.stack = stack;
		if (!on) return;
		before = held;
		held = sample();
	}
	private Set<String> now() { return on ? held : sample(); }
	private boolean down(String key) { String c = canonical(key); if (c == null) return false; note(c); return now().contains(c); }
	private boolean wasDown(String key) { String c = canonical(key); return c != null && on && before.contains(c); }
	private void note(String c) { if (!TOKENS.containsKey(c) && !(c.length() == 1 && Character.isLetterOrDigit(c.charAt(0)))) extra.add(c); }
	private static List<String> keys(String list) {
		List<String> out = new ArrayList<>();
		for (String k : list.split(",")) {
			String c = k.equals(" ") ? "space" : canonical(k);
			if (c != null && !out.contains(c)) out.add(c);
		}
		return out;
	}
	private boolean any(List<String> keys, Set<String> in) { for (String k : keys) if (in.contains(k)) return true; return false; }

	boolean actionDown(String name) { List<String> k = actions.get(name.toLowerCase(Locale.ROOT)); return k != null && any(k, now()); }
	boolean actionPressed(String name) { List<String> k = actions.get(name.toLowerCase(Locale.ROOT)); return k != null && on && any(k, held) && !any(k, before); }
	boolean actionReleased(String name) { List<String> k = actions.get(name.toLowerCase(Locale.ROOT)); return k != null && on && !any(k, held) && any(k, before); }
	int axis(String name) {
		List<String>[] a = axes.get(name.toLowerCase(Locale.ROOT));
		if (a == null) return 0;
		Set<String> n = now();
		return (any(a[1], n) ? 1 : 0) - (any(a[0], n) ? 1 : 0);
	}
	boolean isOn() { return on; }
	/** b2kInputInject: these keys in place of the keyboard (null: the keyboard again) */
	void inject(String keys) {
		if (keys == null) { injected = null; return; }
		injected = new LinkedHashSet<>(keys(keys));
	}
	/** b2kInputOn: armed, with the starter bindings (moveX, moveY, jump; and dash, the player's) where none were made */
	void turnOn() {
		if (!on) { held = sample(); before = new LinkedHashSet<>(held); }
		on = true;
		axes.putIfAbsent("movex", lists("left,a", "right,d"));
		axes.putIfAbsent("movey", lists("up,w", "down,s"));
		actions.putIfAbsent("jump", keys("space"));
		actions.putIfAbsent("dash", keys("shift,x"));
		for (List<String> k : actions.values()) for (String c : k) note(c);
	}
	@SuppressWarnings("unchecked")
	private List<String>[] lists(String neg, String pos) { return new List[]{keys(neg), keys(pos)}; }

	String word(String w, Physics2D.Args a) {
		switch (w) {
			case "b2kinputon" -> turnOn();
			case "b2kinputoff" -> { on = false; held = new LinkedHashSet<>(); before = new LinkedHashSet<>(); }
			case "b2kinputinject" -> inject(a.text(0));
			case "b2kinputinjectoff" -> inject(null);
			case "b2kbindaction" -> { List<String> k = keys(a.text(1)); k.forEach(this::note); actions.put(a.text(0).trim().toLowerCase(Locale.ROOT), k); }
			case "b2kbindaxis" -> {
				List<String>[] l = lists(a.text(1), a.text(2));
				for (List<String> k : l) k.forEach(this::note);
				axes.put(a.text(0).trim().toLowerCase(Locale.ROOT), l);
			}
			case "b2kinputison" -> { return Physics2D.bool(on); }
			case "b2kkeyisdown" -> { return Physics2D.bool(down(a.text(0))); }
			case "b2kkeypressed" -> { return Physics2D.bool(on && down(a.text(0)) && !wasDown(a.text(0))); }
			case "b2kkeyreleased" -> { return Physics2D.bool(on && !down(a.text(0)) && wasDown(a.text(0))); }
			case "b2kkeysheld" -> { return String.join(",", now()); }
			case "b2kactionisdown" -> { return Physics2D.bool(actionDown(a.text(0).trim())); }
			case "b2kactionpressed" -> { return Physics2D.bool(actionPressed(a.text(0).trim())); }
			case "b2kactionreleased" -> { return Physics2D.bool(actionReleased(a.text(0).trim())); }
			case "b2kaxis" -> { return Integer.toString(axis(a.text(0).trim())); }
			case "b2kkeycodes" -> {
				String c = canonical(a.text(0));
				if (c == null) return "";
				int[] codes = CODES.get(c);
				if (codes != null) { StringBuilder b = new StringBuilder(); for (int x : codes) b.append(b.length() > 0 ? "," : "").append(x); return b.toString(); }
				return c.length() == 1 ? Character.isLetter(c.charAt(0)) ? (int) c.charAt(0) + "," + (int) Character.toUpperCase(c.charAt(0)) : Integer.toString(c.charAt(0)) : "";
			}
			case "b2kkeyname" -> { String c = canonical(a.text(0)); return c == null ? "" : c; }
			default -> { return null; }
		}
		return "";
	}
}
