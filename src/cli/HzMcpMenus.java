import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's get_menus and set_menus. A stack's own menus are made by its scripts as it runs (create menu, put … into menu …
 * with menuMsg …), never kept in the stack's file, so set_menus writes them as a handler: hzMakeMenus in the stack script,
 * between two marked comment lines, called at openStack (a line put first in the stack's openStack handler, or a small
 * openStack handler of its own beside it). Then the stack's menus are made again each time it opens, in HyperZebra as in a
 * player, and the script is a script change as any other (the Script Editor's history keeps the one it replaced). get_menus
 * reads the menu bar as it is now: HyperZebra's menus and those a script made.
 */
final class HzMcpMenus {
	private HzMcpMenus() {}

	static final String BEGIN = "-- set_menus: begin (hz mcp's set_menus writes this part again; hzMakeMenus makes the stack's menus)";
	static final String END = "-- set_menus: end";
	static final String HANDLER = "hzMakeMenus";

	/** The menu bar as it is: each menu's name and items (name, menuMessage, enabled, checkMark, commandChar; "-" a line) */
	static List<Object> read() {
		List<Object> out = new ArrayList<>();
		for (MMenu m : TTalk.menuList()) {
			Map<String, Object> mm = LspJson.obj("name", TTalk.scriptMenuName(m));
			if (Boolean.TRUE.equals(m.getClientProperty("hz.scriptMenu"))) mm.put("madeByScript", true);
			List<Object> items = new ArrayList<>();
			int count = m.getPopupMenu().getComponentCount();
			for (int i = 0; i < count; i++) {
				MComponent c = m.getPopupMenu().getComponent(i);
				if (!(c instanceof MMenuItem mi)) { items.add("-"); continue; }
				Map<String, Object> it = LspJson.obj("name", TTalk.scriptMenuItemText(m, mi));
				Object msg = mi.getClientProperty("menuMessage");
				if (msg != null && !msg.toString().isEmpty()) it.put("message", msg.toString());
				if (!mi.isEnabled()) it.put("enabled", false);
				if (mi instanceof MCheckBoxMenuItem cb && cb.isSelected()) it.put("checked", true);
				MKeyStroke ks = mi.getAccelerator();
				char key = ks == null ? 0 : ks.commandChar();
				if (key != 0) it.put("key", String.valueOf(key));
				items.add(it);
			}
			mm.put("items", items);
			out.add(mm);
		}
		return out;
	}

	/** The stack script with set_menus' part made from the menus given (none, or remove: the part taken out) */
	static String withMenus(String script, Map<String, Object> a) throws HzMcp.ToolError {
		String rest = without(script == null ? "" : HzMcp.normalize(script));
		if (HzMcp.bool(a, "remove", false)) return rest;
		List<?> menus = LspJson.list(a, "menus");
		if (menus.isEmpty()) throw new HzMcp.ToolError("menus: the stack's menus, [{\"name\": \"Game\", \"items\": [\"New Game\", {\"name\": \"Quit\", \"message\": \"quitGame\", \"key\": \"Q\"}, \"-\"]}] (or remove: true)");
		if (menus.size() > 20) throw new HzMcp.ToolError("menus: at most 20");
		StringBuilder h = new StringBuilder();
		h.append(BEGIN).append('\n').append("on ").append(HANDLER).append('\n');
		for (Object mo : menus) {
			if (!(mo instanceof Map<?, ?>)) throw new HzMcp.ToolError("each menu is {\"name\": …, \"items\": […]}");
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) mo;
			String name = HzMcp.str(m, "name");
			if (name == null || name.isBlank() || name.contains("\n")) throw new HzMcp.ToolError("each menu needs a name of one line");
			String menu = "menu " + literal(name);
			h.append("  if there is a ").append(menu).append(" then delete ").append(menu).append('\n');
			h.append("  create ").append(menu).append('\n');
			List<?> items = LspJson.list(m, "items");
			if (items.size() > 100) throw new HzMcp.ToolError("menu " + name + ": at most 100 items");
			List<String> after = new ArrayList<>();
			int n = 0;
			for (Object io : items) {
				n++;
				String item, message = null, key = null;
				boolean enabled = true, checked = false;
				if (io instanceof Map<?, ?>) {
					@SuppressWarnings("unchecked") Map<String, Object> im = (Map<String, Object>) io;
					item = HzMcp.str(im, "name");
					message = HzMcp.str(im, "message");
					key = HzMcp.str(im, "key");
					enabled = HzMcp.bool(im, "enabled", true);
					checked = HzMcp.bool(im, "checked", false);
				} else item = io == null ? null : String.valueOf(io);
				if (item == null || item.isEmpty()) throw new HzMcp.ToolError("menu " + name + ", item " + n + ": its name (\"-\" a line)");
				if (item.contains(",") || item.contains("\n")) throw new HzMcp.ToolError("menu " + name + ", item " + n + ": a menu item's name has no comma or return");
				if (message != null && message.contains("\n")) throw new HzMcp.ToolError("menu " + name + ", item " + n + ": the message is one line (a handler's name, or a statement)");
				h.append("  put ").append(literal(item)).append(" after ").append(menu);
				if (message != null && !message.isBlank() && !item.equals("-")) h.append(" with menuMsg ").append(literal(message.trim()));
				h.append('\n');
				String ref = "menuItem " + n + " of " + menu;
				if (key != null && !key.isBlank()) {
					if (key.trim().length() != 1) throw new HzMcp.ToolError("menu " + name + ", item " + n + ": key is one character (Command-key)");
					after.add("  set the commandChar of " + ref + " to " + literal(key.trim().toUpperCase(Locale.ROOT)));
				}
				if (checked) after.add("  set the checkMark of " + ref + " to true");
				if (!enabled) after.add("  disable " + ref);
			}
			for (String l : after) h.append(l).append('\n');
		}
		h.append("end ").append(HANDLER).append('\n');
		boolean hasOpenStack = handlerLine(rest, "openstack") >= 0;
		if (!hasOpenStack) h.append('\n').append("on openStack\n  ").append(HANDLER).append("\n  pass openStack\nend openStack\n");
		h.append(END);
		if (hasOpenStack) rest = callFirst(rest);
		String body = rest.isEmpty() ? "" : rest.endsWith("\n") ? rest + "\n" : rest + "\n\n";
		return body + h;
	}

	/** The script without set_menus' part and without the call it put into openStack */
	static String without(String script) {
		List<String> lines = new ArrayList<>(List.of(script.split("\n", -1)));
		int b = -1, e = -1;
		for (int i = 0; i < lines.size(); i++) {
			if (b < 0 && lines.get(i).trim().startsWith("-- set_menus: begin")) b = i;
			else if (b >= 0 && lines.get(i).trim().equals(END)) { e = i; break; }
		}
		if (b >= 0 && e > b) {
			for (int i = e; i >= b; i--) lines.remove(i);
			while (b > 0 && b <= lines.size() && lines.get(b - 1).isBlank() && (b == lines.size() || lines.get(b).isBlank())) { lines.remove(b - 1); b--; }
		}
		// the call put first into the stack's own openStack
		int on = handlerLine(String.join("\n", lines), "openstack");
		if (on >= 0 && on + 1 < lines.size() && lines.get(on + 1).trim().equalsIgnoreCase(HANDLER)) lines.remove(on + 1);
		while (!lines.isEmpty() && lines.get(lines.size() - 1).isBlank()) lines.remove(lines.size() - 1);
		return String.join("\n", lines);
	}

	/** The stack's openStack handler with hzMakeMenus as its first line */
	private static String callFirst(String script) {
		List<String> lines = new ArrayList<>(List.of(script.split("\n", -1)));
		int on = handlerLine(script, "openstack");
		lines.add(on + 1, "  " + HANDLER);
		return String.join("\n", lines);
	}

	/** The line where "on <name>" starts (lower case name), or -1 */
	private static int handlerLine(String script, String name) {
		String[] lines = script.split("\n", -1);
		for (int i = 0; i < lines.length; i++) {
			String[] w = lines[i].trim().toLowerCase(Locale.ROOT).split("\\s+");
			if (w.length >= 2 && w[0].equals("on") && w[1].equals(name)) return i;
		}
		return -1;
	}

	/** A HyperZebraTalk string literal of s (quotes put in with quote) */
	static String literal(String s) {
		if (s.indexOf('"') < 0) return "\"" + s + "\"";
		String[] parts = s.split("\"", -1);
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < parts.length; i++) {
			if (i > 0) b.append(" & quote & ");
			b.append('"').append(parts[i]).append('"');
		}
		return b.toString();
	}
}
