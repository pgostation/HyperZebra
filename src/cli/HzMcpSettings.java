import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * hz mcp's get_stack_settings and set_stack_settings: a stack's Individual Stack Settings (StackSettings, GAppSettingsDialog's
 * stack mode) as JSON. They are kept by the HyperZebra app on this computer (LauncherStore, launcher.properties, by the stack's
 * file), not in the stack: this server reads them as the app last wrote them, and only the app changes them (attach_app:
 * LiveLinkTools asks the user once, applies them to the open stack at once and keeps them). The stack's access outside its
 * folders (the access policy, "read only", the places the user allowed) is shown, never changed by an assistant.
 */
final class HzMcpSettings {
	private HzMcpSettings() {}

	/** The settings set_stack_settings takes */
	static final Set<String> KEYS = Set.of("zoom", "speed", "controlKeys", "gamepadKeys", "noShake", "instantText", "calmEffects",
		"gamepadMapping", "modifierKeys", "playerActions");
	/** The ones that are the user's alone */
	static final Set<String> ACCESS = Set.of("access", "accessPolicy", "readOnly", "grants", "files");

	/** The settings as JSON: "default" where the stack follows HyperZebra's own */
	static Map<String, Object> describe(File stack, AppSettings s) {
		AppSettings v = s == null ? new AppSettings() : s;
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("stack", stack == null ? null : stack.getPath());
		m.put("zoom", v.screenScale != null && DisplayZoom.valid(v.screenScale) ? (Object) v.screenScale : "default");
		m.put("zoomShown", v.screenScale != null && DisplayZoom.valid(v.screenScale) ? DisplayZoom.label(v.screenScale) : "HyperZebra's zoom (Preferences)");
		double mips = StackSpeed.rateOf(v);
		m.put("speed", mips > 0 ? (Object) mips : "unlimited");
		m.put("controlKeys", v.controlKeys == null ? "default" : v.controlKeys);
		m.put("gamepadKeys", Boolean.TRUE.equals(v.gamepadKeys) ? (Object) true : "default");
		m.put("noShake", Boolean.TRUE.equals(v.noShake) ? (Object) true : "default");
		m.put("instantText", Boolean.TRUE.equals(v.instantText) ? (Object) true : "default");
		m.put("calmEffects", Boolean.TRUE.equals(v.calmEffects) ? (Object) true : "default");
		m.put("gamepadMapping", v.gamepadMapping == null ? "default" : v.gamepadMapping);
		m.put("modifierKeys", v.modifierKeys == null ? "default" : v.modifierKeys);
		m.put("playerActions", v.playerActions == null ? "default" : v.playerActions);
		List<Object> grants = new ArrayList<>(v.grants);
		m.put("access", LspJson.obj("policy", v.accessPolicy == null ? "default" : v.accessPolicy,
			"readOnly", Boolean.TRUE.equals(v.readOnly) ? (Object) true : "default", "allowedPlaces", grants,
			"note", "Read only here: the user sets a stack's access in File ▸ Individual Stack Settings… ▸ Files and Access"));
		return m;
	}

	/** Puts the changes asked for into s (checked first: nothing is changed when one is wrong); the keys changed */
	static List<String> change(AppSettings s, Map<String, Object> a) throws HzMcp.ToolError {
		Object given = a.get("settings");
		if (!(given instanceof Map<?, ?> gm) || gm.isEmpty())
			throw new HzMcp.ToolError("settings: an object of the settings to change, e.g. {\"zoom\": 200, \"speed\": 8, \"noShake\": true} (\"default\" follows HyperZebra's own)");
		Map<String, Object> want = new LinkedHashMap<>();
		for (Map.Entry<?, ?> e : gm.entrySet()) {
			String k = String.valueOf(e.getKey());
			if (ACCESS.contains(k))
				throw new HzMcp.ToolError(k + ": a stack's access outside its folders is the user's to set (File ▸ Individual Stack Settings… ▸ Files and Access): an assistant does not change it. Nothing was changed.");
			if (!KEYS.contains(k)) throw new HzMcp.ToolError("Unknown setting " + k + " (these are: " + String.join(", ", new java.util.TreeSet<>(KEYS)) + "). Nothing was changed.");
			want.put(k, e.getValue());
		}
		AppSettings t = s.copy();
		List<String> changed = new ArrayList<>();
		for (Map.Entry<String, Object> e : want.entrySet()) {
			String k = e.getKey();
			Object v = e.getValue();
			boolean dflt = v == null || "default".equals(v);
			switch (k) {
				case "zoom" -> {
					Integer z = dflt ? null : number(k, v).intValue();
					if (z != null && !DisplayZoom.valid(z)) throw new HzMcp.ToolError("zoom: 1 (actual size), 125, 150 or 200 (up to that percent), 2 (1x or 2x, pixel-perfect) or \"default\". Nothing was changed.");
					t.screenScale = z;
				}
				case "speed" -> {
					t.realSpeed = null;
					if (dflt || "unlimited".equals(v)) t.mips = null;
					else {
						double r = number(k, v).doubleValue();
						if (!(r >= GAppSettingsDialog.MIN_MIPS && r <= GAppSettingsDialog.MAX_MIPS))
							throw new HzMcp.ToolError("speed: MIPS from " + GAppSettingsDialog.MIN_MIPS + " to " + GAppSettingsDialog.MAX_MIPS
								+ " (a Macintosh of the time: 2 a Classic, 4 a Macintosh II, 8 a IIci, 32 a 68040), or \"unlimited\". Nothing was changed.");
						t.mips = Math.round(r * 10) / 10.0;
					}
				}
				case "controlKeys" -> t.controlKeys = dflt ? null : bool(k, v);
				case "gamepadKeys" -> t.gamepadKeys = dflt || !bool(k, v) ? null : Boolean.TRUE;
				case "noShake" -> t.noShake = dflt || !bool(k, v) ? null : Boolean.TRUE;
				case "instantText" -> t.instantText = dflt || !bool(k, v) ? null : Boolean.TRUE;
				case "calmEffects" -> t.calmEffects = dflt || !bool(k, v) ? null : Boolean.TRUE;
				case "gamepadMapping" -> {
					String text = dflt ? null : text(k, v);
					if (text != null && GamepadHost.Mapping.parse(text).isEmpty())
						throw new HzMcp.ToolError("gamepadMapping: bindings as \"button 1=key SPACE;hat up=key UP\" (get_stack_settings shows the stack's); none was understood. Nothing was changed.");
					t.gamepadMapping = text == null ? null : GamepadHost.Mapping.parse(text).format();
				}
				case "modifierKeys" -> {
					String text = dflt ? null : text(k, v);
					if (text != null && ModifierKeys.parse(text).isEmpty())
						throw new HzMcp.ToolError("modifierKeys: as \"command=CONTROL@right;option=ALT\" (key names of Java's KeyEvent without VK_, a side @left/@right); none was understood. Nothing was changed.");
					t.modifierKeys = text == null ? null : ModifierKeys.parse(text).format();
				}
				case "playerActions" -> t.playerActions = dflt ? null : text(k, v);
				default -> {}
			}
			changed.add(k);
		}
		// (only what was asked for is taken over: the rest of s, the access too, stays as it is)
		s.screenScale = t.screenScale; s.realSpeed = t.realSpeed; s.mips = t.mips; s.controlKeys = t.controlKeys; s.gamepadKeys = t.gamepadKeys;
		s.noShake = t.noShake; s.instantText = t.instantText; s.calmEffects = t.calmEffects; s.gamepadMapping = t.gamepadMapping;
		s.modifierKeys = t.modifierKeys; s.playerActions = t.playerActions;
		return changed;
	}
	private static Number number(String k, Object v) throws HzMcp.ToolError {
		if (v instanceof Number n) return n;
		try { return Double.parseDouble(String.valueOf(v).trim()); }
		catch (NumberFormatException e) { throw new HzMcp.ToolError(k + ": a number or \"default\", not " + v + ". Nothing was changed."); }
	}
	private static boolean bool(String k, Object v) throws HzMcp.ToolError {
		if (v instanceof Boolean b) return b;
		if ("true".equals(v)) return true;
		if ("false".equals(v)) return false;
		throw new HzMcp.ToolError(k + ": true, false or \"default\", not " + v + ". Nothing was changed.");
	}
	private static String text(String k, Object v) throws HzMcp.ToolError {
		if (!(v instanceof String s) || s.isBlank()) throw new HzMcp.ToolError(k + ": a text or \"default\". Nothing was changed.");
		return s.trim();
	}

	/** get_stack_settings on this server: as the app last wrote them */
	static Map<String, Object> get(File stack) {
		AppSettings s = stack == null ? null : LauncherStore.readSettings(stack);
		Map<String, Object> m = describe(stack, s);
		m.put("note", "Kept by the HyperZebra app on this computer for this stack, not in the stack itself (it opens with HyperZebra's own "
			+ "elsewhere). set_stack_settings changes them through the app: attach_app first.");
		return m;
	}

	/** set_stack_settings on this server: only the app keeps them */
	static HzMcp.ToolError notHere() {
		return new HzMcp.ToolError("Individual Stack Settings are kept by the HyperZebra app on this computer, not in the stack: attach_app "
			+ "(HyperZebra running, AI connections allowed) and call set_stack_settings again; the app asks the user once and applies them at once. "
			+ "Or the user sets them in File ▸ Individual Stack Settings….");
	}
}
