import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The shader tools of hz mcp (SHADER-SPEC-ja.md §5.4, H2): the shaders a model can choose (the built-in ones and the stack's
 * own) with the shader language's words, one shader's text and parameters, and a stack shader made or changed from text -
 * its problems given with their lines, nothing changed while it has an error. Models choose one by its name (set_node3d
 * {"shader": "pulse"}); screenshot shows it. Like scripts, the stack's shaders changed here reach its file with save_stack.
 */
final class HzMcpShaders {
	private HzMcpShaders() {}

	static final String EXAMPLE = String.join("\n",
		"shader3D \"pulse\"",
		"  lighting pbr                       -- pbr (default), unlit, toon or add",
		"  param glow color 255,40,30         -- a colour parameter (sRGB 0-255)",
		"  param speed number 0..10 default 2 -- a number parameter (step 0.1 may follow the range)",
		"  k = 0.5 + 0.5 * sin(time * speed)  -- a name of its own, used below",
		"  emissive = glow * fresnel(3) * k   -- an output",
		"end shader3D");

	/** list_shaders3d */
	static Object list(OStack st) {
		List<Object> builtIn = new ArrayList<>(), own = new ArrayList<>();
		for (int i = 0; i < Shaders3D.BUILTIN; i++) builtIn.add(head(i));
		StackShaders3D s = StackShaders3D.peek(st);
		if (s != null) for (StackShaders3D.Entry e : s.entries()) own.add(entry(e));
		List<Object> inputs = new ArrayList<>(), outputs = new ArrayList<>();
		for (ShaderGraph3D.Input in : ShaderGraph3D.INPUTS) inputs.add(in.name);
		for (ShaderGraph3D.Output out : ShaderGraph3D.OUTPUTS) outputs.add(out.name);
		return LspJson.obj("builtIn", builtIn, "stack", own,
			"language", LspJson.obj(
				"lines", "One statement a line between shader3D \"name\" and end shader3D; -- starts a comment; names are not case sensitive.",
				"statements", List.of("lighting pbr|unlit|toon|add", "seeThrough", "param <name> color r,g,b", "param <name> number min..max [step s] [default d]",
					"<name> = <expression> (a value of its own)", "<output> = <expression>"),
				"inputs", inputs, "outputs", outputs,
				"functions", List.of((Object[]) ShaderText3D.functions()),
				"expressions", "numbers, names (inputs, params, names set above, pi), + - * / and brackets, .x .y .z (.r .g .b, swizzles like .xz); "
					+ "a number meets a vector component by component; an output read before it is set is the material's own value",
				"example", EXAMPLE),
			"choose", "set_node3d with props {\"shader\": name} (a model, all its slots), then {\"shaderParams\": \"speed=4\"} or {\"shaderColor\": \"255,0,0\"}");
	}

	/** describe_shader3d */
	static Object describe(OStack st, String name) throws HzMcp.ToolError {
		int id = Shaders3D.id(name);
		if (id >= 0) {
			Map<String, Object> m = head(id);
			m.put("builtIn", true);
			m.put("text", id == 0 ? "" : Shaders3DBuiltin.TEXTS[id].strip());
			m.put("note", id == 0 ? "The material as it is: write your own with set_shader3d (see list_shaders3d's example)."
				: "To make one of your own from it: set_shader3d with this text under another name (shader3D \"" + name.trim() + " copy\").");
			return m;
		}
		StackShaders3D s = StackShaders3D.peek(st);
		StackShaders3D.Entry e = s == null ? null : s.get(name);
		if (e == null) throw new HzMcp.ToolError("No such shader: " + name.trim() + ". Use one of: " + String.join(", ", Scene3DShaders.names(st)));
		Map<String, Object> m = entry(e);
		m.put("builtIn", false);
		m.put("text", e.text);
		m.put("problems", problems(ShaderText3D.lint(e.text)));
		return m;
	}

	/**
	 * set_shader3d: the stack's shader made or made again from the text (an error and nothing changed when it has one: the
	 * problems say where), or given up (delete). Gives its name and parameters, and its problems.
	 */
	static Map<String, Object> set(OStack st, String name, String text, boolean delete) throws HzMcp.ToolError {
		if (delete) {
			if (name == null || name.isBlank()) throw new HzMcp.ToolError("delete needs the shader's \"name\"");
			try { StackShaders3D.delete(st, name); }
			catch (xTalkException e) { throw new HzMcp.ToolError(e.getMessage()); }
			return LspJson.obj("name", name.trim(), "deleted", true,
				"note", "Models that chose it are drawn as if they chose none (the stack's default shader; they keep its name) until one of that name is made again.");
		}
		if (text == null || text.isBlank()) throw new HzMcp.ToolError("set_shader3d needs \"text\" (the shader's text: shader3D \"name\" … end shader3D)");
		List<ShaderText3D.Problem> lint = lintWrapped(name, text);
		boolean error = false;
		for (ShaderText3D.Problem p : lint) if (!p.warning) error = true;
		String made = null, why = null;
		if (!error) {
			try { made = StackShaders3D.create(st, name == null ? "" : name, text); }
			catch (xTalkException e) { why = e.getMessage(); }
		}
		Map<String, Object> m;
		if (made != null) {
			m = entry(StackShaders3D.of(st).get(made));
			m.put("applied", true);
		} else {
			m = LspJson.obj("name", name == null ? "" : name.trim(), "applied", false,
				"note", "Not changed: the text has an error (fix the line given and send the whole text again).");
			if (why != null && lint.stream().noneMatch(p -> !p.warning)) m.put("error", why);
		}
		m.put("problems", problems(lint));
		return m;
	}

	/** The text's problems with their lines counted as it was given (one without its first and last lines gets them) */
	private static List<ShaderText3D.Problem> lintWrapped(String name, String text) {
		String t = text.replace("\r\n", "\n").replace('\r', '\n');
		boolean headed = false;
		for (String line : t.split("\n", -1)) {
			String s = line.trim();
			if (s.isEmpty() || s.startsWith("--")) continue;
			headed = s.toLowerCase(Locale.ROOT).startsWith("shader3d");
			break;
		}
		if (headed) return ShaderText3D.lint(t);
		String n = name == null || name.isBlank() ? "shader" : name.trim();
		List<ShaderText3D.Problem> out = new ArrayList<>();
		for (ShaderText3D.Problem p : ShaderText3D.lint("shader3D \"" + n + "\"\n" + t.strip() + "\nend shader3D\n"))
			out.add(new ShaderText3D.Problem(Math.max(1, p.line - 1), p.message, p.warning));
		return out;
	}

	private static List<Object> problems(List<ShaderText3D.Problem> list) {
		List<Object> out = new ArrayList<>();
		for (ShaderText3D.Problem p : list) out.add(LspJson.obj("line", p.line, "severity", p.warning ? "warning" : "error", "message", p.message));
		return out;
	}

	/** A stack shader: its name, parameters, and (when its text makes none) why */
	private static Map<String, Object> entry(StackShaders3D.Entry e) {
		Map<String, Object> m = e.graph() == null ? LspJson.obj("name", e.name()) : head(e.id());
		m.put("name", e.name());
		if (e.error != null) m.put("error", e.error + (e.graph() != null ? " (drawn with the graph saved with it)" : " (models that chose it are drawn as if they chose none)"));
		return m;
	}

	/** A shader's name, lighting, parameters (number ones with their ranges, the colour one with its default) and outputs */
	private static Map<String, Object> head(int id) {
		Map<String, Object> m = LspJson.obj("name", Shaders3D.name(id));
		ShaderGraph3D g = Shaders3D.graph(id);
		if (g == null) { m.put("lighting", "pbr"); m.put("params", new ArrayList<>()); return m; }
		m.put("lighting", ShaderGraph3D.LIGHTINGS[g.lighting]);
		if (g.seeThrough) m.put("seeThrough", true);
		if (g.moving()) m.put("movesWithTime", true);
		List<Object> ps = new ArrayList<>();
		for (ShaderGraph3D.Param p : g.params) {
			if (p.colour) ps.add(LspJson.obj("name", p.name, "type", "color", "default", ((p.rgb >> 16) & 255) + "," + ((p.rgb >> 8) & 255) + "," + (p.rgb & 255)));
			else ps.add(LspJson.obj("name", p.name, "type", "number", "default", num(p.def), "min", num(p.min), "max", num(p.max), "step", num(p.step)));
		}
		m.put("params", ps);
		m.put("outputs", new ArrayList<Object>(g.outputs.keySet()));
		return m;
	}

	private static Object num(float f) { return f == Math.rint(f) && Math.abs(f) < 1e9 ? (Object) (long) f : (Object) (double) f; }
}
