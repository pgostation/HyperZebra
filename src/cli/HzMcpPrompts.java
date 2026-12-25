import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's prompts: ready-made requests a client can offer the user (a slash command, a menu), each a way of working with
 * the tools that is known to go well: a stack made from an idea, a stack's script problems put right, a 3D scene built,
 * tests written for a stack.
 */
final class HzMcpPrompts {
	private HzMcpPrompts() {}

	record Arg(String name, String description, boolean required) {}
	record Prompt(String name, String title, String description, List<Arg> args, String text) {}

	static final List<Prompt> PROMPTS = List.of(
		new Prompt("build_stack", "Build a stack", "Make a new HyperZebra stack from an idea, with the tools, and try it",
			List.of(new Arg("idea", "What the stack is for (a quiz, a game, a notebook …)", true), new Arg("path", "Where to make it (an .hzb path)", false)),
			"Make a HyperZebra stack for this: {idea}\n\n"
			+ "Make it with new_stack{ at path}. Plan its cards first. Then make the cards (new_card), the buttons and fields "
			+ "(new_part with a rect, name and properties) and their HyperZebraTalk scripts (set_script; read each script's "
			+ "problems and fix them). Look words up with search_reference when unsure. Try it: click the buttons, type into the "
			+ "fields (type_text), and look with screenshot after each step. When it works, save it with save_stack and tell me "
			+ "what you made."),
		new Prompt("fix_scripts", "Fix a stack's script problems", "Check every script of the open stack and put the problems right",
			List.of(new Arg("path", "The stack (left out: the one open)", false)),
			"{open}Run check_scripts on the stack. For each error (then each warning that is a real mistake), read the script "
			+ "with get_script, fix it with edit_script, and check again until there are none. Run the handlers you changed "
			+ "(run_handler or click) to see that they work. Do not save: tell me what you changed and why, and I will decide."),
		new Prompt("build_scene3d", "Build a 3D scene", "Build a scene in the current card's 3D space from a description",
			List.of(new Arg("description", "The scene (a seaside town at dusk, a room with a desk …)", true)),
			"Build this in the current card's 3D space: {description}\n\n"
			+ "Look at what can be made with list_presets3d and describe_preset3d, then build it with build_scene3d (sky, "
			+ "background, main, decor; the same plan always builds the same scene) or make_model3d for single things. Look at "
			+ "it with screenshot from several views (view: orbit, front, top) and adjust with set_node3d. save_stack keeps it."),
		new Prompt("write_tests", "Write tests for a stack", "Write hz test unit tests for the open stack's handlers and run them",
			List.of(new Arg("handlers", "Which handlers to test (left out: the important ones)", false)),
			"Write unit tests in HyperZebraTalk for the open stack{ for: handlers}. A test file is a script whose \"on test…\" "
			+ "handlers are the tests, with assert, assertEqual, assertContains, assertError and the like; every test starts from "
			+ "the stack as saved, with the tools' unsaved changes. Run them with run_tests (text: the test file), read the "
			+ "failures, and fix the tests or tell me about bugs in the stack."));

	static List<Object> list() {
		List<Object> out = new ArrayList<>();
		for (Prompt p : PROMPTS) {
			List<Object> args = new ArrayList<>();
			for (Arg a : p.args) args.add(LspJson.obj("name", a.name, "description", a.description, "required", a.required));
			out.add(LspJson.obj("name", p.name, "title", p.title, "description", p.description, "arguments", args));
		}
		return out;
	}

	/** prompts/get: the prompt with its arguments put in */
	static Map<String, Object> get(String name, Map<String, Object> args) throws HzMcp.ToolError {
		for (Prompt p : PROMPTS) {
			if (!p.name.equals(name)) continue;
			String text = p.text;
			for (Arg a : p.args) {
				Object v = args == null ? null : args.get(a.name);
				String given = v == null ? "" : String.valueOf(v).trim();
				if (a.required && given.isEmpty()) throw new HzMcp.ToolError("The prompt " + name + " needs " + a.name);
				// "{name}" is the value; "{ text: name}" / "{ at name}" is a phrase there only when the value is given
				text = text.replace("{" + a.name + "}", given);
				text = text.replace("{ for: " + a.name + "}", given.isEmpty() ? "" : " for: " + given);
				text = text.replace("{ at " + a.name + "}", given.isEmpty() ? "" : " at " + given);
			}
			String path = args == null || args.get("path") == null ? "" : String.valueOf(args.get("path")).trim();
			text = text.replace("{open}", path.isEmpty() ? "" : "Open " + path + " with open_stack. ");
			return LspJson.obj("description", p.description, "messages",
				List.of(LspJson.obj("role", "user", "content", LspJson.obj("type", "text", "text", text))));
		}
		throw new HzMcp.ToolError("No such prompt: " + name);
	}
}
