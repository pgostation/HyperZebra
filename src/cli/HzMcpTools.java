import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The tools HzMcp offers, as an MCP client lists them: names, what they do, their arguments (JSON Schema). */
final class HzMcpTools {
	private HzMcpTools() {}

	static final String INSTRUCTIONS = String.join("\n",
		"HyperZebra runs HyperCard-style stacks (.hzb) without a window. Start with open_stack, then get_stack for the structure.",
		"Objects are named by a key from get_stack/get_card/list_scripts (\"stack\", \"card:3001\", \"bg:2305\",",
		"\"card:3001:button:2\", \"bg:2305:field:1\", \"card:3001:panel:1\", \"card:3001:sprite:4\", \"card:3001:node3D:12\", \"behavior:2\")",
		"or by a HyperZebraTalk reference ('card button \"OK\" of card \"Main\"').",
		"Everything runs on a working copy: set_script/edit_script change it at once, so run_handler, evaluate, click and",
		"screenshot show the new behaviour; nothing reaches the stack's file until save_stack (by default it writes only the",
		"changed scripts, and the user can take a change back in HyperZebra's Script Editor history).",
		"Scripts are HyperZebraTalk (HyperCard 2.x HyperTalk, plus HyperZebra's extensions); lines are separated by newlines.",
		"After changing a script, read its \"problems\", then run it (run_handler/evaluate) and look at the card (screenshot).",
		"The other tools send no idle messages and wait takes no real time; answer/ask dialogs take the given replies, else their default.",
		"play runs the stack on for some seconds of its clock (idle, stepFrame, sprites moving, physics, particles, timelines, sends in time)",
		"with keys held (a game's input: keyHeld, actionHeld): run a game or an animation with it, then look with screenshot.",
		"Save data (savedValue, save game) stays in the server's working folder, not the player's.",
		"If the user has the same stack open in HyperZebra, ask them to close it before save_stack.",
		"3D: the card has a 3D space. list_presets3d → describe_preset3d → make_model3d or build_scene3d builds it from presets; make_emitter3d adds particles",
		"(background: sky, rooms, ground; main: buildings, vehicles, shapes; decor: furniture, nature, roads); get_scene3d reads it, set_node3d changes nodes, screenshot with view",
		"looks from another place. 3D changes are content: save them with save_stack mode \"all\" when the user wants them kept;",
		"a node's script (set_node3d {\"script\": …}, or set_script on its key) is code, saved with the other scripts.",
		"Shaders: list_shaders3d (the built-in ones, the stack's own, the shader language) → describe_shader3d (a shader's text to start",
		"from) → set_shader3d (the stack's own made from text; read its problems) → set_node3d {\"shader\": name} → screenshot; fix and set again.",
		"The stack's shaders are code: save_stack writes them in either mode.");

	static List<Object> list() {
		List<Object> t = new ArrayList<>();
		t.add(tool("open_stack", "Open a HyperZebra stack (an .hzb file or folder) as a working copy and send its opening messages "
				+ "(startUp, openStack, openBackground, openCard). Gives its name, size, card count and the card shown.",
			false, false,
			props(
				"path", str("The stack's path (absolute, or relative to the folder the server was started in)"),
				"run_startup", bool("Send the opening messages (default true)"),
				"discard_unsaved", bool("Open even though script changes of the open stack were not saved (they are lost)"),
				"password", str("The stack's password, for a stack with Private Access (ask the user for it; a stack with a password "
					+ "but no Private Access opens without it)")),
			"path"));
		t.add(tool("get_stack", "The stack's structure as JSON: its backgrounds and cards in order, each with its parts "
				+ "(buttons, fields, shapes: kind, id, name, number, key, HyperZebraTalk reference, rect left,top,right,bottom, style; the panel "
				+ "a part is in), its panels (with their members) and sprites, and how many script lines each object has. For a large stack, "
				+ "page through the cards with card_offset/card_limit.",
			true, false,
			props(
				"include_parts", bool("List each card's and background's parts (default true)"),
				"card_offset", integer("The first card to list, from 0 (default 0)"),
				"card_limit", integer("How many cards to list (default 200)"))));
		t.add(tool("get_card", "One card in detail: its background, and every part of the background and of the card in "
				+ "stacking order, with the fields' text as this card shows it; its panels and sprites (and how many sprites a run spawned, "
				+ "how many 3D nodes its space holds: get_scene3d).",
			true, false,
			props(
				"card", str("The card: a key (card:3001), a number (2), a name (Main), 'id 3001' or a HyperZebraTalk reference; default the current card"),
				"max_text", integer("Longest field text given, in characters (default 2000, -1 all, 0 none)"))));
		t.add(tool("list_scripts", "Every object of the stack that has a script, with its key, its line count and its handlers "
				+ "(on … / function … with their lines). A large stack lists many small button scripts: give within to see one "
				+ "card or background and its parts.",
			true, false, props("within", str("Only this card or background (a key such as card:3002, or a reference) and its parts"))));
		t.add(tool("get_script", "The script of one object, as text (lines separated by newlines).",
			true, false,
			props(
				"object", str("A key (card:3001:button:2, stack, card:3001:sprite:4, card:3001:node3D:12) or a HyperZebraTalk reference (card button \"OK\" of card 1)"),
				"line_numbers", bool("Put the line number before each line (for reading only: do not send them back)")),
			"object"));
		t.add(tool("set_script", "Replace the whole script of an object in the working copy (empty removes it). Gives the "
				+ "script's problems as the Script Editor finds them (syntax errors, unknown commands). Takes effect at once; "
				+ "save_stack writes it to the file.",
			false, false,
			props(
				"object", str("A key or a HyperZebraTalk reference"),
				"script", str("The whole new script")),
			"object", "script"));
		t.add(tool("edit_script", "Change part of an object's script: old_text (exactly as it is in the script, whole lines are "
				+ "safest) becomes new_text. old_text must be there once, unless replace_all. Gives the script's problems afterwards.",
			false, false,
			props(
				"object", str("A key or a HyperZebraTalk reference"),
				"old_text", str("The text to replace, exactly as get_script shows it"),
				"new_text", str("What it becomes"),
				"replace_all", bool("Replace every place old_text is (default false)")),
			"object", "old_text", "new_text"));
		t.add(tool("search_scripts", "Find text in all the stack's scripts: each matching line with its object and line number.",
			true, false,
			props(
				"text", str("What to find"),
				"regex", bool("text is a Java regular expression (default false)"),
				"case_sensitive", bool("Default false"),
				"max_results", integer("Default 200")),
			"text"));
		t.add(tool("check_scripts", "Check scripts without running them, as the Script Editor does: syntax errors (unclosed "
				+ "if/repeat, end with the wrong name) and warnings (a command or function no script, XCMD or HyperZebraTalk defines).",
			true, false,
			props("object", str("Only this object's script (default: every script of the stack)"))));
		t.add(tool("run_handler", "Send a message to an object (default the current card), as HyperCard does: it goes up the "
				+ "message path (button, card, background, stack) to the first handler that takes it. Or call a function handler. "
				+ "Gives the result (return value), what was put into the message box, the dialogs shown, and a script error with "
				+ "its object, line and the handlers that led there.",
			false, false,
			runProps(
				"message", str("The message or function name (mouseUp, addItem, itemCount)"),
				"args", arr("The parameters, in order"),
				"target", str("Where the message is sent: a key or a HyperZebraTalk reference (default the current card)"),
				"function", bool("Call a function handler and give its value (default false: a command message)")),
			"message"));
		t.add(tool("evaluate", "The value of a HyperZebraTalk expression, on the current card (the number of cards, "
				+ "field \"Name\", the hilite of button 2, myFunction(3)).",
			false, false,
			runProps("expression", str("A HyperZebraTalk expression")),
			"expression"));
		t.add(tool("run_script", "Run HyperZebraTalk statements as the message box runs them, on the current card (several lines "
				+ "allowed; put shows its value in messageBox). For quick experiments and for changing the stack's content "
				+ "(put … into field, set the name of …, go to card …). The value of a last line that is an "
				+ "expression is given.",
			false, false,
			runProps("script", str("HyperZebraTalk statements")),
			"script"));
		t.add(tool("go_card", "Go to a card, as go does (closeCard/openCard … are sent).",
			false, false,
			runProps("card", str("A key, a number, a name, 'id 3001', next, prev, first, last")),
			"card"));
		t.add(tool("click", "Click on the card as the user would (mouseDown, mouseUp … to the part under the point; a button "
				+ "with autoHilite flashes, a checkbox toggles).",
			false, false,
			runProps(
				"x", integer("Card coordinates, from the card's top left"),
				"y", integer("Card coordinates"),
				"object", str("Click the centre of this part instead (a key or a HyperZebraTalk reference)"),
				"with", arr("Modifier keys held: shift, option, command, control"))));
		t.add(tool("play", "Let the stack run on for some seconds of its clock, as the player runs it: idle, the game loop's "
				+ "stepFrame (3D nodes, sprites, the card), sprites moving by their velocity, hits, physics, particles, timelines and card "
				+ "animations, messages sent in time. The clock moves at once (no real waiting). keys are held down all the while (keyHeld, "
				+ "actionHeld and the keysDown read them: open_stack lists the stack's actions with their keys). Gives the ticks run "
				+ "(frames), what the scripts put and showed, and the first script error.",
			false, false,
			runProps(
				"seconds", LspJson.obj("type", "number", "description", "How long the stack runs on (default 1, at most 600)"),
				"keys", arr("Keys held down: left, right, up, down, space, return, escape, shift, control, option, command, a … z, 0 … 9"))));
		t.add(tool("screenshot", "The current card as HyperZebra draws it (PNG), with its key, number and name. With card, goes "
				+ "there first (as go_card).",
			false, false,
			props(
				"card", str("Go to this card first (default: the current card)"),
				"scale", integer("1 to 4: pixels per card point (default 1)"),
				"view", enumOf("Look at the card's 3D space from another place (the card's own camera stays): orbit, front, side or top; "
					+ "only the 3D is drawn", "camera", "orbit", "front", "side", "top"),
				"focus", str("With view: look at this node (default: everything)"),
				"yaw", LspJson.obj("type", "number", "description", "With view: degrees round (0 looks north)"),
				"pitch", LspJson.obj("type", "number", "description", "With view: degrees up (negative: looking down)"),
				"distance", LspJson.obj("type", "number", "description", "With view: metres from what it looks at"))));
		t.add(tool("list_presets3d", "What can be made in the card's 3D space, in the order a scene is built: background "
				+ "(sky, rooms, ground), then main things (shapes). Each preset makes a model from a few parameters and a seed (the "
				+ "same recipe always makes the same thing). kind lists the material presets, the made textures or the skies instead.",
			true, false,
			props(
				"kind", enumOf("shapes (default), materials, textures or skies", "shapes", "materials", "textures", "skies"),
				"layer", enumOf("background or main", "background", "main"),
				"category", str("room, ground or shape"),
				"query", str("Only presets whose id, name or description has this text"))));
		t.add(tool("describe_preset3d", "A preset's parameters (type, range, default, unit), its parts (a room's walls, doors…), "
				+ "its size with the defaults and how to use it. Also a made texture's or a sky kind's parameters.",
			true, false,
			props("preset", str("A preset id from list_presets3d (room/openings, shape/torus, wood, day)"),
				"kind", enumOf("Which list the id is from when it is in more than one", "shapes", "textures", "skies")),
			"preset"));
		t.add(tool("make_model3d", "Make a model from a preset in the current card's 3D space (or its background's): its "
				+ "parts become nodes of their own under it. Place it with position, or on another node (on its top, at its middle or "
				+ "at position's x,z; a ground: its height there). Gives the new node's key, recipe and world bounds.",
			false, false,
			props(
				"preset", str("A preset id (room/openings, ground/terrain, shape/arch…)"),
				"params", LspJson.obj("type", "object", "description", "Parameter values by name (see describe_preset3d); left out: the defaults"),
				"seed", integer("A whole number; another seed makes another of the same kind (default 1)"),
				"name", str("The node's name (default the preset's)"),
				"position", LspJson.obj("type", "array", "description", "x,y,z in metres (y up, north -z)", "items", LspJson.obj("type", "number")),
				"rotation", LspJson.obj("type", "array", "description", "x,y,z degrees", "items", LspJson.obj("type", "number")),
				"scale", LspJson.obj("description", "A number, or x,y,z"),
				"on", str("Put it on this node (a key, an id or a name)"),
				"target", enumOf("card (default) or background", "card", "background")),
			"preset"));
		t.add(tool("make_emitter3d", "Make a particle emitter (emitter3D) in the current card's 3D space (or its background's): "
				+ "fire, smoke, rain and the like, from a preset or the defaults, with its settings (emitRate, lifetime, speed, size, color, "
				+ "opacity, particle, facing, blend, wind, turbulence, lit, collide (none, ground y, physics), subEmitter…: as set … of emitter3D takes them). Put it inside a node to "
				+ "move with it. Gives the new node with its settings.",
			false, false,
			props(
				"preset", enumOf("A preset (left out: the defaults)", Emitter3D.PRESETS.keySet().toArray(new String[0])),
				"name", str("The node's name (default the preset's)"),
				"position", LspJson.obj("type", "array", "description", "x,y,z in metres (inside a node: in its own space)", "items", LspJson.obj("type", "number")),
				"rotation", LspJson.obj("type", "array", "description", "x,y,z degrees (the particles go up its y)", "items", LspJson.obj("type", "number")),
				"inside", str("Put it inside this node (a key, an id or a name): it moves with it"),
				"props", LspJson.obj("type", "object", "description", "Emitter settings by name (\"wind\": \"2,0,0\", \"size\": \"0.3,0.05\")"),
				"target", enumOf("card (default) or background", "card", "background"))));
		t.add(tool("build_scene3d", "Build the card's 3D space from a plan in one go, in the order a scene is built: the sky, then "
				+ "background (ground, rooms), main (buildings, vehicles, shapes), decor (furniture, nature, roads, scattered things). "
				+ "A later thing can be put on, against, beside or inside an earlier one by its name. The same plan always builds the "
				+ "same scene. Plan: {\"sky\": \"day sunheight 30\", \"background\": [{\"name\": \"Ground\", \"preset\": \"ground/terrain\", "
				+ "\"params\": {\"size\": 80}, \"seed\": 8}], \"main\": [{\"name\": \"House\", \"preset\": \"building/house\", \"place\": "
				+ "{\"on\": \"Ground\", \"at\": [0, -6]}}], \"decor\": [{\"name\": \"Road\", \"preset\": \"road/street\", \"path\": [[-40, 5], "
				+ "[40, 5]]}, {\"scatter\": \"nature/tree\", \"count\": 25, \"on\": \"Ground\", \"within\": [-40, -40, 40, -15], \"spacing\": 4}]}. "
				+ "A thing: preset, params, seed, name, position, rotation, scale, place {on|against|beside|inside, at [x,z], side}, path "
				+ "(points [x,z] lie on the ground). Gives what was made and what could not be.",
			false, false,
			props(
				"plan", LspJson.obj("type", "object", "description", "sky, background, main, decor (see above)"),
				"replace", bool("Things whose names are already in the space are made again (default false: left, and reported)"),
				"target", enumOf("card (default) or background", "card", "background")),
			"plan"));
		t.add(tool("get_scene3d", "The current card's 3D space and its background's: the sky and other settings, and every node "
				+ "as a tree (key, id, name, kind, recipe or primitive or file, position, rotation, world bounds, open for doors, "
				+ "script lines).",
			true, false, props()));
		t.add(tool("set_node3d", "Set properties of a 3D node, as set … of model3D does (position, rotation, scale, visible, "
				+ "recipe, seed, color, texture (\"noise brick rows 10\"), materialPreset (metal/copper), open (a door: 0 to 1), "
				+ "intensity, script…). Gives the node afterwards and any errors; with a script, its problems as set_script gives them "
				+ "(the script is saved by save_stack with the other scripts).",
			false, false,
			props(
				"node", str("A key (card:3001:node3D:12), an id or a name"),
				"props", LspJson.obj("type", "object", "description", "Property names and values")),
			"node", "props"));
		t.add(tool("list_shaders3d", "The shaders a 3D model can choose: the built-in ones and the stack's own, each with its "
				+ "lighting, parameters (number ones with range and default, a colour one) and outputs; and the shader language "
				+ "(statements, inputs, outputs, functions, an example) for set_shader3d.",
			true, false, props()));
		t.add(tool("describe_shader3d", "One shader: its text (a built-in one's too, to start your own from), parameters, "
				+ "outputs, and for the stack's own its problems.",
			true, false, props("name", str("The shader's name (toon, rim, pulse…)")), "name"));
		t.add(tool("set_shader3d", "Make one of the stack's own shaders from text, or make it again (models that chose it draw "
				+ "the new one at once). Text: shader3D \"name\" … end shader3D, one statement a line (see list_shaders3d's "
				+ "language). Gives its parameters and problems (error/warning with line numbers): with an error nothing is "
				+ "changed. delete: true gives it up (models that chose it draw as if they chose none). Choose it with set_node3d "
				+ "{\"shader\": name}, look with screenshot (one that moves with time is drawn as it is at that moment: to look at "
				+ "it held still, set a speed parameter to 0 with {\"shaderParams\": \"speed=0\"}).",
			false, false,
			props(
				"text", str("The whole shader text (lines separated by newlines); without its first and last lines it gets them, named by name"),
				"name", str("The shader's name (default: the one in the text); not a built-in one's"),
				"delete", bool("Give the shader up instead"))));
		t.add(tool("reset_stack", "Open the stack again from its file, as if just opened: field text, globals and the current "
				+ "card as they were. Script changes not yet saved are kept and put in again.",
			false, false,
			props("run_startup", bool("Send the opening messages (default true)"))));
		t.add(tool("save_stack", "Write the script changes to the stack's file. mode \"scripts\" (default): only the scripts "
				+ "changed by set_script/edit_script (and the stack's shaders changed by set_shader3d), into the stack as it is on disk; what they replaced is kept in the Script "
				+ "Editor's history. mode \"all\": the whole working copy, including what runs changed (field text, the current "
				+ "card): only when the user asked for that content.",
			false, true,
			props("mode", enumOf("scripts or all", "scripts", "all"))));
		return t;
	}

	// ---- JSON Schema pieces ----

	static Map<String, Object> tool(String name, String description, boolean readOnly, boolean destructive, Map<String, Object> properties, String... required) {
		Map<String, Object> schema = LspJson.obj("type", "object", "properties", properties);
		List<Object> req = new ArrayList<>();
		if (required != null) for (String r : required) if (r != null) req.add(r);
		if (!req.isEmpty()) schema.put("required", req);
		Map<String, Object> ann = LspJson.obj("readOnlyHint", readOnly, "destructiveHint", destructive, "idempotentHint", readOnly, "openWorldHint", false);
		return LspJson.obj("name", name, "description", description, "inputSchema", schema, "annotations", ann);
	}

	static Map<String, Object> props(Object... nameSchema) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < nameSchema.length; i += 2) m.put((String) nameSchema[i], nameSchema[i + 1]);
		return m;
	}

	/** The properties of a tool that runs HyperTalk, with the ones every run has */
	static Map<String, Object> runProps(Object... nameSchema) {
		Map<String, Object> m = props(nameSchema);
		m.put("replies", LspJson.obj("type", "array", "description",
			"Replies to the answer/ask dialogs the run shows, in order: a button name, or {\"button\": \"OK\", \"text\": \"typed into ask\"}",
			"items", LspJson.obj("anyOf", List.of(LspJson.obj("type", "string"),
				LspJson.obj("type", "object", "properties", props("button", str("The button clicked"), "text", str("The text typed into ask")))))));
		m.put("timeout", LspJson.obj("type", "number", "description", "Stop the run after this many seconds (default 30)"));
		m.put("screenshot", bool("Also give the card as it is after the run (PNG)"));
		return m;
	}

	static Map<String, Object> str(String d) { return LspJson.obj("type", "string", "description", d); }
	static Map<String, Object> bool(String d) { return LspJson.obj("type", "boolean", "description", d); }
	static Map<String, Object> integer(String d) { return LspJson.obj("type", "integer", "description", d); }
	static Map<String, Object> arr(String d) { return LspJson.obj("type", "array", "description", d, "items", LspJson.obj("type", "string")); }
	static Map<String, Object> enumOf(String d, String... values) { return LspJson.obj("type", "string", "description", d, "enum", List.of((Object[]) values)); }
}
