import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * hz mcp's resources: what an assistant can read without a tool call (a client may show them, or add them to the
 * conversation). The HyperZebraTalk reference (HyperTalkReference: the Script Editor's reference, in the server's
 * language), one resource a category; the open stack (as get_stack gives it) and its scripts by key (as get_script).
 *
 *   hyperzebra://reference              the categories, with how many entries each has
 *   hyperzebra://reference/{category}   a category's entries: syntax, explanation, example (cmd, func, prop.button …)
 *   hyperzebra://stack                  the open stack
 *   hyperzebra://script/{key}           a script (card:3001, bg:2305:button:1 …)
 */
final class HzMcpResources {
	private HzMcpResources() {}

	static final String REFERENCE = "hyperzebra://reference", STACK = "hyperzebra://stack", SCRIPT = "hyperzebra://script/";

	static List<Object> list(HzMcp server) {
		List<Object> out = new ArrayList<>();
		if (server.stackOpen())
			out.add(LspJson.obj("uri", STACK, "name", "stack", "title", "The open stack", "mimeType", "application/json",
				"description", "The open stack's cards, backgrounds and scripts, as get_stack gives them"));
		out.add(LspJson.obj("uri", REFERENCE, "name", "reference", "title", "HyperZebraTalk reference", "mimeType", "text/markdown",
			"description", "The categories of the HyperZebraTalk reference (commands, functions, properties …)"));
		for (HyperTalkReference.Category c : HyperTalkReference.CATEGORIES)
			out.add(LspJson.obj("uri", REFERENCE + "/" + c.id, "name", "reference/" + c.id, "title", "HyperZebraTalk: " + c.en,
				"mimeType", "text/markdown", "description", "The reference's " + c.en.toLowerCase(java.util.Locale.ROOT) + ": syntax, explanation, examples"));
		return out;
	}

	static List<Object> templates() {
		return List.of(
			LspJson.obj("uriTemplate", SCRIPT + "{key}", "name", "script", "title", "A script", "mimeType", "text/plain",
				"description", "A script of the open stack by its key (stack, card:3001, bg:2305:button:1 …)"),
			LspJson.obj("uriTemplate", REFERENCE + "/{category}", "name", "reference category", "title", "HyperZebraTalk reference category",
				"mimeType", "text/markdown", "description", "cmd, func, ctrl, chunk, op, const, obj, msg, prop, prop.button …, coll, bin, 3d, physics"));
	}

	/** A resource's contents (one) */
	static List<Object> read(HzMcp server, String uri) throws HzMcp.ToolError {
		if (uri == null) throw new HzMcp.ToolError("resources/read needs a uri");
		if (uri.equals(REFERENCE)) return one(uri, "text/markdown", index());
		if (uri.startsWith(REFERENCE + "/")) {
			String id = uri.substring(REFERENCE.length() + 1);
			HyperTalkReference.Category c = HyperTalkReference.category(id);
			if (c == null) throw new HzMcp.ToolError("No such category of the reference: " + id + " (" + REFERENCE + " lists them)");
			return one(uri, "text/markdown", category(c));
		}
		if (uri.equals(STACK)) return one(uri, "application/json", server.resourceText("get_stack", new LinkedHashMap<>()));
		if (uri.startsWith(SCRIPT)) {
			String key = java.net.URLDecoder.decode(uri.substring(SCRIPT.length()), java.nio.charset.StandardCharsets.UTF_8);
			return one(uri, "text/plain", server.scriptText(key));
		}
		throw new HzMcp.ToolError("No such resource: " + uri);
	}

	private static List<Object> one(String uri, String mime, String text) {
		return List.of(LspJson.obj("uri", uri, "mimeType", mime, "text", text));
	}

	private static String index() {
		StringBuilder b = new StringBuilder("# HyperZebraTalk reference\n\nHyperCard 2.x HyperTalk and HyperZebra's additions (marked ✦). "
			+ "Read a category as " + REFERENCE + "/<id>, or look words up with the search_reference tool.\n\n");
		List<HyperTalkReference.Entry> all = HyperTalkReference.entries();
		for (HyperTalkReference.Category c : HyperTalkReference.CATEGORIES) {
			int n = 0;
			for (HyperTalkReference.Entry e : all) if (e.cats.contains(c.id)) n++;
			b.append("- `").append(c.id).append("` ").append(c.title()).append(" (").append(n).append(")\n");
		}
		return b.toString();
	}

	private static String category(HyperTalkReference.Category c) {
		StringBuilder b = new StringBuilder("# ").append(c.title()).append("\n\n");
		for (HyperTalkReference.Entry e : HyperTalkReference.entries()) if (e.cats.contains(c.id)) b.append(entry(e)).append('\n');
		return b.toString();
	}

	/** One entry as markdown: its key, syntax, explanation and example */
	static String entry(HyperTalkReference.Entry e) {
		StringBuilder b = new StringBuilder("## ").append(e.key).append(e.hz ? " ✦" : "").append("\n`").append(e.display()).append("`\n\n")
			.append(e.description()).append('\n');
		if (e.hasExample()) b.append("\n```\n").append(e.exampleDisplay()).append("\n```\n");
		return b.toString();
	}

	/** The search_reference tool: the entries the words find (at most limit), as markdown */
	static String search(String query, String category, int limit) {
		List<HyperTalkReference.Entry> hits = HyperTalkReference.search(query, category == null || category.isBlank() ? null : category.trim(), false);
		if (hits.isEmpty()) return "Nothing in the reference for \"" + query + "\"" + (category == null ? "" : " in " + category) + ".";
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < Math.min(limit, hits.size()); i++) b.append(entry(hits.get(i))).append('\n');
		if (hits.size() > limit) b.append("(").append(hits.size() - limit).append(" more: give more words, or a category)\n");
		return b.toString();
	}
}
