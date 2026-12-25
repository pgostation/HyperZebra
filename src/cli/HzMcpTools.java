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
		"screenshot show the new behaviour; nothing reaches the stack's file until save_stack (by default it writes what the",
		"tools changed, not what runs changed; the user can take a script change back in HyperZebra's Script Editor history).",
		"get_script_history reads that history (the saves, a script's kept versions, diffs); restore_script puts a version back, or",
		"every script of one save as it was before it (your own save_stack taken back as one).",
		"To make a stack: new_stack, then new_card, new_part (buttons, fields, shapes, panels, sprites, tile and picture layers,",
		"2D emitters, tilesets) and set_properties build it, import_media puts in icons, sounds, cursors, fonts, GIFs, movies, 3D",
		"models and card pictures, import_package takes in a package of assets (a .unitypackage, a Godot or Unity project, an",
		"asset pack: list it first; licences are the user's to give, never a guess), set_script gives it its scripts; these send no",
		"messages (newCard, newButton …). Look at it with get_card and screenshot, then save_stack.",
		"More authoring: copy_part, copy_card, move_card, set_layer (front/back among buttons, fields and shapes), get_timeline and",
		"set_timeline (timelines and card animations as XML), set_behavior (shared scripts), paint (draw on a card's picture in colour),",
		"get_menus and set_menus (the stack's own menus, written as hzMakeMenus in the stack script, made at openStack).",
		"Media: list_media lists the stack's icons, sounds, cursors, fonts, GIFs, movies and pictures with the parts that use each;",
		"delete_media (refused while parts use it, unless force), rename_media (a new name or id: the parts follow), export_media (the file).",
		"Text and cards: get_text (a field's text with its style runs), set_text_style (bold, a font, a size or a colour on characters,",
		"lines, words or each place a text is), replace_text (find and replace through the cards' fields; dryRun lists the places first),",
		"sort_cards (by an expression on each card) and mark_cards (by an expression, by finding a text, or a list).",
		"Translations: the stack shows itself in HyperZebra's language from its own Languages/<tag>.po: get_translations lists the",
		"catalogs and, for a language, the texts still missing; set_translations writes entries (a run-time text uses {1}, {2}…);",
		"screenshot with language shows the card in it. get_stack_settings reads its Individual Stack Settings (kept on this computer);",
		"set_stack_settings and install_extension are done by the app (attach_app), which asks the user. Extensions: list_extensions,",
		"add_extension (an official one or one installed here), remove_extension, update_extensions (the newest installed in range);",
		"make_extension writes and packs a new one (unsigned; use tries it in the stack); permissions are the user's to allow.",
		"Files: unpack_stack writes a stack in the text form for git (pack_stack makes a .hzb of it again), get_stack_text reads that",
		"form a file at a time, check_stack finds what a merge broke and whether it opens, migrate_stacks brings old-format stacks up to date.",
		"Several stacks: a run may go to another stack (go stack, open stack): the tools then work on that one (the reply's stackNow and",
		"awayNote say so) and save_stack writes its file; each stack keeps its own changes until it is saved. list_changes shows what",
		"is not saved yet (each script compared with its file); undo_change takes one change back.",
		"Save data: get_save_data reads the slots, set_save_data writes values (to try a game from level 5), delete_save_data: the",
		"server's own, never the player's. A user's recording (.hzreplay) with a bug: read_recording (its messages, script errors,",
		"CPU and memory, a frame), resume_recording (a checkpoint of it, to reproduce the bug). check_access finds what a screen",
		"reader cannot name or tell apart, text too faint to read and buttons too small to tap.",
		"Games: play's inputs press and let go keys, move the pointer and click at times of its clock (a jump at 0.5 s held 0.2 s);",
		"film gives frames of the play as one sheet (or a GIF) to see the motion. hover moves the pointer without a click (mouseEnter,",
		"mouseWithin, mouseLeave). Each run's reply lists the sounds it played, the beeps and what speak said (sounds), as you cannot hear.",
		"With the user (attach_app): get_user_focus says what they have selected or open (\"this button\", the script and line in the",
		"Script Editor), get_app_errors the script errors HyperZebra showed them, wait_for_user waits until they do something.",
		"Debugging: debug_run runs a handler with breakpoints (a line, or a handler's start; with a condition), watch expressions and a",
		"trace, and gives where each hit was, the handlers calling, their variables, and the variables at an error; it never waits at a",
		"breakpoint (stopAtHit ends the run there). profile times the handlers (lines: each line) of a run or of seconds of play.",
		"A HyperCard stack is made into an .hzb with convert_hypercard first.",
		"Exports: export_stack writes it for the web, as an Apple app's Xcode project or as a HyperCard stack; export_movie films a",
		"timeline (get_stack and get_card list them) to MP4 or GIF.",
		"Scripts are HyperZebraTalk (HyperCard 2.x HyperTalk, plus HyperZebra's extensions); lines are separated by newlines.",
		"Not sure of a word? search_reference looks it up (syntax and an example). After changing a script, read its \"problems\",",
		"then run it (run_handler/evaluate) and look at the card (screenshot); run_tests runs tests written in HyperZebraTalk",
		"(on testSomething … assertEqual … end testSomething) on the stack as it would be saved.",
		"The user's input: click, double_click, drag, type_text and press_keys send what the user's mouse and keys would;",
		"touch does a phone's fingers (tap, long press, swipe, pinch, several fingers: touchStart/touchMove/touchEnd, the touches,",
		"the first finger as the mouse) and holds the touch controls' buttons and stick, as the web player and an exported app do.",
		"The other tools send no idle messages and wait takes no real time; answer/ask dialogs take the given replies, else their default.",
		"play runs the stack on for some seconds of its clock (idle, stepFrame, sprites moving, physics, particles, timelines, sends in time)",
		"with keys held (a game's input: keyHeld, actionHeld): run a game or an animation with it, then look with screenshot.",
		"Save data (savedValue, save game) stays in the server's working folder, not the player's.",
		"If the user has the same stack open in HyperZebra, work on it there with attach_app, or ask them to close it before save_stack.",
		"3D: the card has a 3D space. list_presets3d → describe_preset3d → make_model3d or build_scene3d builds it from presets; make_emitter3d adds particles",
		"(background: sky, rooms, ground; main: buildings, vehicles, shapes; decor: furniture, nature, roads); get_scene3d reads it, set_node3d changes nodes, screenshot with view",
		"looks from another place. save_stack writes what make_model3d, make_emitter3d, build_scene3d and set_node3d did (not what runs moved or made: kept false);",
		"a node's script (set_node3d {\"script\": …}, or set_script on its key) is code, saved with the other scripts.",
		"Shaders: list_shaders3d (the built-in ones, the stack's own, the shader language) → describe_shader3d (a shader's text to start",
		"from) → set_shader3d (the stack's own made from text; read its problems) → set_node3d {\"shader\": name} → screenshot; fix and set again.",
		"The stack's shaders are code: save_stack writes them in either mode.",
		"Godot 4: godot_check (what would not run there), godot_export (a project folder), godot_import (what was changed there, back).",
		"Working with the user in HyperZebra: attach_app connects to the HyperZebra app the user has open (they turn on Script Editor",
		"▸ File ▸ Allow AI Assistant Connections there). Then get_stack, get_card, list_scripts, get_script, set_script, edit_script,",
		"go_card, screenshot, run_handler and evaluate work on the stack in front of the user's card window (replies say \"live\": true):",
		"a changed script shows in their Script Editor at once, is kept in its history and is saved by the app as the user's own edits",
		"(no save_stack). A script the user is editing and has not saved is not changed. run_handler and evaluate run in the app as the",
		"user's own clicks do (they are asked once per stack): what they change is saved as the user's play is, and no history takes it",
		"back, so ask before a run that changes much. new_card, delete_card, new_part, delete_part, set_properties, import_media,",
		"import_package, the other authoring tools (the media, text and card tools among them), the 3D",
		"tools and set_shader3d change the stack there too (they are asked once per stack; a Can't Modify stack is refused): the card",
		"window shows each change at once, a change to the card shown or its background is a step of the user's Edit ▸ Undo (replies say",
		"undo: true; undoNote says why not), and the app saves it. new_card goes to the new card. Ask before deleting cards or parts.",
		"run_script, go_card, click, double_click, drag, type_text, press_keys, debug_run and profile run there as the user's own input (asked with the runs);",
		"play runs the stack on for seconds of the real clock with keys held (the stack keeps running afterwards). search_scripts,",
		"check_scripts and screenshot's view read the app's stack; save_stack saves it now by the app's rules; run_tests, godot_check,",
		"godot_export, export_stack and export_movie work on a copy of it as it is now. open_stack, new_stack, godot_import and reset_stack change which stack",
		"is open or put it back (reset_stack: to the copy kept before an assistant's first change): the user is asked, so ask them first.",
		"detach_app goes back to the working copy.");

	static List<Object> list() {
		List<Object> t = new ArrayList<>();
		t.add(tool("open_stack", "Open a HyperZebra stack (an .hzb file or folder) as a working copy and send its opening messages "
				+ "(startUp, openStack, openBackground, openCard). Gives its name, size, card count and the card shown. Attached to HyperZebra (attach_app): the app opens it in place of the stack in front, as the user's Open Stack… does, after the user allows it (once per stack); the user types a password themselves.",
			false, false,
			props(
				"path", str("The stack's path (absolute, or relative to the folder the server was started in)"),
				"run_startup", bool("Send the opening messages (default true)"),
				"discard_unsaved", bool("Open even though changes to the open stack were not saved (they are lost)"),
				"password", str("The stack's password, for a stack with Private Access (ask the user for it; a stack with a password "
					+ "but no Private Access opens without it)")),
			"path"));
		t.add(tool("new_stack", "Make a new, empty stack file (.hzb: one background, one card) and open it as open_stack does. "
				+ "Never writes over a file that is there. Then build it with new_card, new_part, set_properties and set_script, and "
				+ "write it with save_stack. Attached to HyperZebra (attach_app): made as File ▸ New Stack… makes it and opened in the app, after the user allows it.",
			false, false,
			props(
				"path", str("The new stack's path, absolute (.hzb is added when missing); its folder must exist. The file's name is the stack's name"),
				"width", integer("The card width in points (default 512)"),
				"height", integer("The card height in points (default 342)"),
				"discard_unsaved", bool("Make it even though changes to the open stack were not saved (they are lost)")),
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
				+ "save_stack writes it to the file. Attached to HyperZebra (attach_app): changes the stack the user has open, as a "
				+ "save in the Script Editor (kept in its history; the app saves it).",
			false, false,
			props(
				"object", str("A key or a HyperZebraTalk reference"),
				"script", str("The whole new script"),
				"show", bool("Attached to HyperZebra: show the script in the user's Script Editor (default true)")),
			"object", "script"));
		t.add(tool("edit_script", "Change part of an object's script: old_text (exactly as it is in the script, whole lines are "
				+ "safest) becomes new_text. old_text must be there once, unless replace_all. Gives the script's problems afterwards.",
			false, false,
			props(
				"object", str("A key or a HyperZebraTalk reference"),
				"old_text", str("The text to replace, exactly as get_script shows it"),
				"new_text", str("What it becomes"),
				"replace_all", bool("Replace every place old_text is (default false)"),
				"show", bool("Attached to HyperZebra: show the script in the user's Script Editor (default true)")),
			"object", "old_text", "new_text"));
		t.add(tool("get_script_history", "The Script Editor's history (File ▸ Changes and History…): every save of a script keeps "
				+ "the code it replaced (the user's saves, set_script in the app, save_stack here). Without object: the newest saves "
				+ "of the stack, each with its saveId, its time and the scripts it changed (added/removed lines; changedSince: the "
				+ "script changed again later; gone: its object was deleted). With save_id: what that save changed, as a diff of each "
				+ "script. With object: that script's kept versions, newest first (version 1 is the code the newest save replaced); "
				+ "with version too, that version's text, or a diff. The working copy's unsaved changes are not in it until save_stack. "
				+ "Attached to HyperZebra (attach_app): the app's own history, as the user sees it.",
			true, false,
			props(
				"object", str("A key or a HyperZebraTalk reference (a key also names an object that was deleted but still has saves on record)"),
				"version", integer("With object: one kept version (1 = the code the newest save replaced): its text, or diff"),
				"diff", enumOf("With version: \"save\" compares it with what the save that replaced it made of it; \"now\" with the script now", "save", "now"),
				"save_id", integer("Without object: one save (a saveId from the list): each script it changed, compared"),
				"limit", integer("How many saves or versions are listed (default 20, at most 200)"))));
		t.add(tool("restore_script", "Put a script back as it was: object and version (get_script_history lists them) put that "
				+ "kept version back; save_id puts every script that save changed back as it was before it (an AI's save_stack, a Save "
				+ "All taken back as one). Gives each script's problems. On the working copy as set_script (save_stack writes it); "
				+ "attached to HyperZebra (attach_app): a save in the user's Script Editor, recorded in the history too, so a restore "
				+ "can itself be taken back. A script the user is editing unsaved is not touched.",
			false, false,
			props(
				"object", str("A key or a HyperZebraTalk reference: the script to put back"),
				"version", integer("With object: the kept version to put back (1 = the code the newest save replaced)"),
				"save_id", integer("Instead of object: every script of this save (a saveId from get_script_history) as before it"),
				"show", bool("Attached to HyperZebra: show the script in the user's Script Editor (default true for one script, false for a save)"))));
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
		t.add(tool("new_card", "Make a card, as New Card does but without messages (no newCard, closeCard or openCard: what a "
				+ "handler would do, do with the tools). It goes after a card, on that card's background, another one, or a new one. "
				+ "The card shown stays. save_stack writes it. Attached to HyperZebra (attach_app): the user's card window goes to the new "
				+ "card, as New Card does, and the app saves it.",
			false, false,
			props(
				"after", str("The card it goes after (a key, a number, a name or a reference; default the current card)"),
				"background", str("Its background: a key (bg:2305) or a reference; \"new\" makes a new background for it (New Background); default the after card's"),
				"background_name", str("With background \"new\": the new background's name"),
				"name", str("The card's name (default none)"))));
		t.add(tool("delete_card", "Delete a card (and its background, when it was the last card on it), without messages. Refused "
				+ "for the only card and for a card, background or stack whose cantDelete is true. The card shown goes to the next one. "
				+ "save_stack writes it (the file as it was is kept in HyperZebra's Stack Backups first).",
			false, true,
			props("card", str("The card: a key, a number, a name or a reference")),
			"card"));
		t.add(tool("new_part", "Make a button or a field on a card or a background, as New Button / New Field do but without "
				+ "messages; or a shape, panel, sprite, tile layer, picture layer or 2D particle emitter there, or a tileset of the "
				+ "stack, as create … makes them. Gives the part as get_card lists it (its key). properties and script are set as "
				+ "set_properties and set_script set them (a sprite's icon, loc and the like: properties). save_stack writes it. Attached "
				+ "to HyperZebra (attach_app): without on it goes on the card shown, or on its background while the user edits the background.",
			false, false,
			props(
				"kind", enumOf("What to make", "button", "field", "shape", "panel", "sprite", "tileLayer2D", "pictureLayer2D", "emitter2D", "tileset2D"),
				"type", str("A shape's kind: rectangle (default), ellipse, line, regularPolygon, polygon, freehand, bezier, motionPath, text"),
				"picture", str("A picture layer's or a tileset's picture: an icon's or PICT's name or id, or a picture file of the stack"),
				"preset", str("A 2D emitter's preset: fire, smoke, rain, snow, sparkle, explosion …"),
				"tileset", str("A tile layer's tileset2D (its name or \"id 1\")"),
				"size", LspJson.obj("type", "array", "description", "A tile layer's columns and rows", "items", LspJson.obj("type", "integer")),
				"tileSize", LspJson.obj("type", "array", "description", "A tileset's tile width and height in pixels (default 32, 32)", "items", LspJson.obj("type", "integer")),
				"on", str("The card or background it goes on: a key (card:3001, bg:2305) or a reference; default the current card"),
				"name", str("Its name (default: New Button for a button, none for a field)"),
				"rect", LspJson.obj("type", "array", "description", "[left, top, right, bottom] in card coordinates, for a button, field or shape (default: in the middle, 128 x 32 for a button, 128 x 128 for a field)",
					"items", LspJson.obj("type", "number"), "minItems", 4, "maxItems", 4),
				"properties", properties(),
				"card", str("For a background part: the card whose text (field) or highlight (button) the properties set"),
				"script", str("Its script")),
			"kind"));
		t.add(tool("import_media", "Put a file into the stack: a picture as an icon (ICON: buttons, sprites, picture layers and "
				+ "tilesets show it), a sound (SND: play finds it by name), a cursor (set cursor to it), a font (TrueType, OpenType, "
				+ "WOFF: the stack carries it, set the textFont to its family), a GIF animation (sprites; on a button it plays there), "
				+ "a movie (MP4, MOV: on a button it plays there), a 3D model (glTF, GLB, VRM, OBJ, FBX, VOX, STL, PLY: into the 3D space "
				+ "of a card or background, with its licence in the stack's asset ledger), or a picture as the picture of a card or "
				+ "background. Pictures: PNG, JPEG, GIF, BMP, WebP, PICT and the like; sounds as HyperZebra plays them (WAV, AIFF, MP3 …). "
				+ "save_stack writes it. A package of many files (a .unitypackage, a Godot or Unity project, an asset pack): import_package.",
			false, false,
			props(
				"file", str("The file's absolute path"),
				"as", enumOf("What it becomes", "icon", "sound", "picture", "cursor", "font", "animation", "movie", "model3D"),
				"name", str("The resource's name (default: the file's name without its extension; a font: its family)"),
				"id", LspJson.obj("type", "integer", "description", "The resource's id (default: the first free one from 1000 for an icon or font, 8000 for a sound, 128 for a cursor, 16000 for a GIF or movie)"),
				"on", str("A picture: the card or background (default the current card). A GIF or movie: the button that shows it. "
					+ "A 3D model: the card or background whose 3D space it goes into (default the current card). A key or a reference"),
				"hotspot", LspJson.obj("type", "array", "items", LspJson.obj("type", "integer"), "description", "A cursor's hot spot [x, y] in its picture (default [0, 0]); a cursor is at most 64 by 64 pixels, classic ones 16 by 16"),
				"fit", enumOf("A GIF or movie on a button: how it fills the button (default contain)", "contain", "cover", "stretch", "native"),
				"start", enumOf("A GIF or movie on a button: when it plays (default auto: when the card opens)", "auto", "click", "script"),
				"loop", bool("A GIF or movie on a button: again and again (true) or once (false); default a GIF's own count, a movie once"),
				"controller", bool("A movie on a button: its play/pause bar under the picture (default false)"),
				"license", str("A 3D model: its licence, as the user or its source says - never a guess (CC0-1.0, CC-BY-4.0, MIT, Own work …)"),
				"origin", str("A 3D model: where it came from (a web page, an author), kept in the ledger")),
			"file", "as"));
		t.add(tool("import_package", "Take a package of assets into the stack, as hz import and the desktop's asset import do: "
				+ "a .unitypackage, a Godot or Unity project, an asset pack (a ZIP or a folder). Models go into the 3D space of a card or "
				+ "background (stood in a row), pictures and sounds become resources, tile maps tile layers, Godot and Unity scenes 3D "
				+ "nodes; each asset goes into the stack's asset ledger with its licence. Files whose licence keeps them out of a "
				+ "shared stack (the Unity Asset Store's, no redistribution) are left. First list: true to see the files and their "
				+ "licences. save_stack writes what came in.",
			false, false,
			props(
				"package", str("The package's absolute path: a .unitypackage, a .zip or a folder"),
				"list", bool("Only list the package's files with their types and licences, changing nothing"),
				"files", arr("Only these files of the package (paths as list gives them; default all). A scene or model brings the files it uses with it"),
				"on", str("The card or background whose 3D space and layers they go into (a key or a reference; default the current card)"),
				"background", bool("Into the card's background (default false)"),
				"license", str("The licence of the files whose documents name none, as the user or the package's source says - never a guess "
					+ "(CC0-1.0, CC-BY-4.0, MIT, OFL-1.1, Own work …); files with an unknown licence are left out without it"),
				"origin", str("Where the package came from (a web page, an author), kept in the ledger"),
				"baked", bool("Tile maps drawn into the card's picture instead of tile layers (default false)")),
			"package"));
		t.add(tool("delete_part", "Delete a button or a field (a background one's text on every card too), a shape, panel (its "
				+ "parts stay), sprite, tile layer, picture layer or 2D emitter, without messages. save_stack writes it.",
			false, true,
			props("object", str("The part: a key (card:3001:button:2) or a reference")),
			"object"));
		t.add(tool("set_properties", "Set properties of the stack, a background, a card, a button or a field, as set does (no "
				+ "setProp handler runs): name, rect, loc, style, textFont, textSize, textStyle, textAlign, icon, visible, hilite, "
				+ "lockText, sharedText, showName, autoHilite, cantDelete, a field's text, custom properties … Each one that could not be "
				+ "set is listed in errors with why. Not the script (set_script) nor the id. save_stack writes them; what scripts "
				+ "change while they run is not written.",
			false, false,
			props(
				"object", str("A key (stack, bg:2305, card:3001, card:3001:button:2) or a reference"),
				"properties", properties(),
				"card", str("For a background field or button: the card whose text or highlight is set (they are kept per card unless sharedText/sharedHilite)")),
			"object", "properties"));
		t.add(tool("copy_part", "Copy a button, field or shape (its properties, script and text: a background field's text on card) onto its "
				+ "own card or background (12 points across, unless offset or rect) or onto another (to), with an id of its own; the copy's key. "
				+ "Like the other authoring tools: no message is sent, save_stack mode \"changes\" writes it.",
			false, false,
			props(
				"object", str("The button, field or shape: a key or a reference"),
				"to", str("The card or background it goes on (default: where it is)"),
				"name", str("The copy's name (default: the same)"),
				"rect", arr("Where it goes: [left, top, right, bottom]"),
				"offset", arr("Or how far from the original: [dx, dy] (default [12, 12] on its own card, [0, 0] on another)"),
				"card", str("A background field: the card whose text it takes (default the current card)")),
			"object"));
		t.add(tool("copy_card", "Copy a card (its parts, pictures, timelines, 3D space, scripts and the background fields' text on it) "
				+ "after itself or after another card, on the same background, with an id of its own; as Copy Card and Paste Card do. "
				+ "Attached: the card window goes to it.",
			false, false,
			props(
				"card", str("The card: a key (card:3001), a number or a name"),
				"after", str("The card it goes after (default: the card copied)"),
				"name", str("The copy's name (default: the same)")),
			"card"));
		t.add(tool("move_card", "Put a card in another place in the stack: after a card, first, or at a number. Its id, parts and "
				+ "background stay; only the card numbers change.",
			false, false,
			props(
				"card", str("The card to move"),
				"after", str("The card it goes after, or \"first\""),
				"number", integer("Or its new place, 1 on")),
			"card"));
		t.add(tool("set_layer", "Put a button, field or shape in front of or behind the others on its card or background (the "
				+ "stacking buttons, fields and shapes share). Gives the stacking from back to front.",
			false, false,
			props(
				"object", str("The button, field or shape"),
				"layer", LspJson.obj("type", List.of("string", "integer"), "description", "front, back, forward, backward, or a number (1: at the back)")),
			"object", "layer"));
		t.add(tool("get_timeline", "The timelines of a card (scope card: Show definitions played on the card), of the stack (scope "
				+ "stack: they play on across cards), or a card's animations (scope animation: tracks of the card's parts), as XML that "
				+ "set_timeline takes back. Names only of all, or one by name.",
			true, false,
			props(
				"scope", enumOf("card (default), stack or animation", "card", "stack", "animation"),
				"card", str("The card (default the current card)"),
				"name", str("Only this one")),
			(String) null));
		t.add(tool("set_timeline", "Put timelines in as XML (each <show name=…> or <timeline name=…> replaces the one of that name, or is "
				+ "added), delete one by name, or replace all. The XML is the stack file's: get_timeline gives it (make one in the Timeline "
				+ "editor first to see a full one). A card or stack timeline: <show name=\"Intro\" scope=\"card\" start=\"OPEN_CARD\" end=\"4000\"> "
				+ "(start: MANUAL, OPEN_CARD, CLICK, OPEN_STACK; loop=\"true\") with <cut ms=\"2000\" card=\"3002\" effect=\"dissolve\"/>, "
				+ "<sound type=… resource=… at=… duration=…/>, <bgm …/>, <motion card=…><track …/></motion>, <tempo …/>, <marker ms=… name=…/> inside; "
				+ "an animation: <timeline name=\"Bounce\" duration=\"1000\" delay=\"0\" repeat=\"1\" trigger=\"OPEN_CARD\"> (trigger: SCRIPT, "
				+ "OPEN_CARD, OPEN_CARD_EACH, IDLE, MOUSE_UP) with <track background=\"0\" type=\"button\" id=\"1\" property=\"POSITION\">"
				+ "<key ms=\"0\" x=\"10\" y=\"20\" curve=\"EASE\"/>…</track> (background: 0 for a card part, else its background's id; "
				+ "property: POSITION, ROTATION, SCALE, OPACITY, VISIBLE …; curve: HOLD, LINEAR, EASE, EASE_IN, EASE_OUT, OVERSHOOT). "
				+ "What the reader could not use (a wrong name, a target not there) is given in notKept; the XML as kept comes back.",
			false, false,
			props(
				"scope", enumOf("card (default), stack or animation", "card", "stack", "animation"),
				"card", str("The card (default the current card)"),
				"xml", str("One or more <show> (card, stack) or <timeline> (animation) elements"),
				"delete", str("Or: the name of the one to delete"),
				"replace_all", bool("The XML given is all of them (with no xml: none are left)")),
			(String) null));
		t.add(tool("set_behavior", "Make a behavior (a script shared by buttons, fields, shapes, panels, sprites and 3D nodes: they "
				+ "take its handlers as their own), rename it, delete it, and give it to objects. Its script after it is made: set_script "
				+ "on its key (behavior:N). Taken off an object: set_properties {\"behavior\": \"\"}.",
			false, false,
			props(
				"name", str("The behavior's name (made when the stack has none of that name)"),
				"script", str("A new behavior's script"),
				"rename", str("A new name for it"),
				"delete", bool("Delete it (not while objects have it)"),
				"assign", arr("Objects that take it: keys or references")),
			"name"));
		t.add(tool("get_menus", "The menu bar as it is now: HyperZebra's menus and those the stack's scripts made (create menu): "
				+ "each item's name, menuMessage, enabled, checkMark and Command-key.",
			true, false, props(), (String) null));
		t.add(tool("get_translations", "The stack's own translations (Languages/<tag>.po in the stack: HyperZebra shows the stack in its "
				+ "language from them; scripts and the saved stack keep the original texts). Without language: each catalog with its "
				+ "entries and missing counts, the language the stack is written in and the one it is shown in here. With language: the "
				+ "entries (text → translation), missing: the texts the stack shows that have none (button names, pop-up choices, field "
				+ "lines, answer/ask texts with run-time parts as {1}, text shapes, localizedText texts), notFoundInStack, and problems "
				+ "(a lost {1}, line breaks).",
			true, false,
			props(
				"language", str("A language tag: ja, en, fr, de, es, it, ko, pt, zh-Hans, zh-Hant, pt-BR …"),
				"offset", integer("The first entry and missing text listed (default 0)"),
				"limit", integer("At most this many of each (default 200)")),
			(String) null));
		t.add(tool("set_translations", "Put translations into the stack's Languages/<tag>.po (made when it is not there): each text "
				+ "exactly as the stack has it (a line of a field, a button name, a dialog text; a text put together at run time with "
				+ "its values as {1}, {2}…) and its translation (one line for one line; keep each {n}). What else the file holds stays "
				+ "(comments, other entries). remove takes entries out. A change waits for save_stack like the other tools'.",
			false, false,
			props(
				"language", str("The language tag of the catalog"),
				"entries", LspJson.obj("type", "object", "description", "Text as the stack has it → its translation", "additionalProperties", LspJson.obj("type", "string")),
				"remove", arr("Texts whose entries go")),
			"language"));
		t.add(tool("get_stack_settings", "The stack's Individual Stack Settings (File ▸ Individual Stack Settings…), kept by HyperZebra "
				+ "on this computer for this stack, not in it: zoom, speed (MIPS: the speed of a Macintosh of the time), controlKeys, "
				+ "gamepadKeys, noShake, instantText, calmEffects, gamepadMapping, modifierKeys, playerActions (\"default\": HyperZebra's "
				+ "own), and its access outside its folders (read only).",
			true, false, props(), (String) null));
		t.add(tool("set_stack_settings", "Change the stack's Individual Stack Settings on this computer, through the HyperZebra app "
				+ "(attach_app first; the app asks the user once and applies them to the open stack at once). Never its access outside "
				+ "its folders: that is the user's to set.",
			false, false,
			props(
				"settings", LspJson.obj("type", "object", "description", "The ones to change: zoom (1, 125, 150, 200 or 2 = 1x or 2x), speed (MIPS, "
					+ "or \"unlimited\"), controlKeys, gamepadKeys, noShake, instantText, calmEffects (true/false), gamepadMapping, modifierKeys, "
					+ "playerActions (texts as get_stack_settings shows them); \"default\" follows HyperZebra's own")),
			"settings"));
		t.add(tool("list_extensions", "The extensions: the official ones (Box2D, Animation & Timelines, Pixel Editing) and whether the "
				+ "stack declares them; the third-party ones the stack declares (range, lock, installed or carried, permissions and "
				+ "whether the user allowed them, their words); those installed on this computer; with search, what the registries offer.",
			true, false,
			props("search", str("Words to look for in the registries the user set (reads them over the network)")),
			(String) null));
		t.add(tool("add_extension", "Use an extension in the stack: an official one (box2d, timeline, pixels), or a third-party one "
				+ "installed on this computer (declared in a range and locked to the installed version; carry: its files go in the "
				+ "stack, so it opens anywhere and in the browser). One not installed is the user's to install (install_extension while "
				+ "attached).",
			false, false,
			props(
				"id", str("box2d, timeline, pixels, or publisher.name (publisher.name@^1.2 with a range)"),
				"range", str("The versions it may use: ^1.2 (default ^ the installed one), ~1.2.3, 1.2.3, *"),
				"carry", bool("The stack carries the package's files (_extensions/<id>)"),
				"file", str("Or a package make_extension made on this server: the stack carries it (not while attached)")),
			(String) null));
		t.add(tool("remove_extension", "The stack no longer uses an extension: its declaration and lock go (and the files it carried); "
				+ "it stays installed on this computer.",
			false, true,
			props("id", str("box2d, timeline, pixels, or publisher.name")),
			"id"));
		t.add(tool("install_extension", "Install a third-party extension on this computer, through the HyperZebra app (attach_app first): "
				+ "the app shows the user what it is (publisher, signature, permissions, where from) and installs it only if they agree, "
				+ "each time. From the registries by id (and range), from a .hzext file or folder, or missing: what the stack declares "
				+ "and this computer lacks. use: the stack uses it then (add_extension). Its permissions stay the user's to allow.",
			false, false,
			props(
				"id", str("publisher.name"),
				"range", str("The versions (default: the newest)"),
				"file", str("Or a .hzext file or package folder (absolute, or relative to the folder the server was started in)"),
				"missing", bool("Or everything the stack declares that is not installed"),
				"use", bool("With id or file: the stack uses it (declared and locked)")),
			(String) null));
		t.add(tool("update_extensions", "Lock the stack's third-party extensions to the newest version installed on this computer "
				+ "within each one's range (a carried one carries the new files); save_stack keeps it. It installs nothing: registry also "
				+ "lists what the registries have that is newer (the user installs it: install_extension while attached).",
			false, false,
			props(
				"id", str("Only this one (publisher.name); default: all the stack declares"),
				"registry", bool("Also ask the registries the user set for newer releases (the network)")),
			(String) null));
		t.add(tool("make_extension", "Make a third-party extension: writes its folder (hzext.json, script.hts, other text files) and "
				+ "packs it into an .hzext, not signed (signing is the user's: hz ext pack --key). The script is checked; each word must be "
				+ "a handler of it, not one of HyperCard's messages nor a built-in command. use: the open stack carries it at once, to try "
				+ "with run_handler and evaluate. Installing it on this computer is the user's (install_extension {file} while attached). "
				+ "EXTENSION-AUTHORING-ja.md tells how one is written (its handlers run with the stack's own rights only after the user "
				+ "allows its permissions).",
			false, false,
			props(
				"folder", str("The extension's folder: a new one, or this extension's own (written again; its other files stay)"),
				"id", str("publisher.name: lower-case letters, digits and -, with a dot (example.textkit)"),
				"version", str("major.minor.patch (1.0.0)"),
				"script", str("The extension's HyperZebraTalk: its words are on/function handlers (moduleCall, moduleText and extensionFile work in it)"),
				"words", arr("The handlers the stack may call (default: every handler of the script); the others stay inside"),
				"name", str("The name shown to the user (default the id)"),
				"description", str("What it does, in one sentence"),
				"publisher", str("Who makes it"),
				"license", str("Its licence (MIT, …)"),
				"homepage", str("Its web page"),
				"permissions", arr("What it may do outside the stack: files.read, files.write, network or network:host,host, programs, browser, microphone, stacks"),
				"module", str("A WebAssembly file already in the folder (built with clang/wasm-ld), for moduleCall"),
				"files", LspJson.obj("type", "object", "description", "Other text files of the package by path (data.txt, help/en.txt) and their text",
					"additionalProperties", LspJson.obj("type", "string")),
				"to", str("The .hzext file to write (default <id>-<version>.hzext beside the folder)"),
				"replace", bool("Write over a folder or package of another extension"),
				"use", bool("The open stack carries it and uses it now (not while attached)")),
			"folder", "id", "version", "script"));
		t.add(tool("unpack_stack", "Write a stack in the text form for git: stack.xml with the backgrounds and cards in order, each "
				+ "card's parts as XML, scripts as .hts files, texts as .txt, media as they are; .gitattributes and .gitignore too. New "
				+ "parts and cards then get spread-out ids, so two people adding one each seldom clash. open_stack opens the folder.",
			false, false,
			props(
				"stack", str("The stack file (or old .hzb folder) to unpack; default the open stack's file as last saved (attached: a copy of HyperZebra's)"),
				"to", str("The folder to write: a new or empty one, or a text-form one with replace; without to, an old .hzb folder given as stack is changed in place"),
				"replace", bool("to is a text-form folder (a git checkout): made the same as the stack; git's own files at its top stay")),
			(String) null));
		t.add(tool("pack_stack", "Make a stack file (.hzb) of a stack in the text form (or an old .hzb folder); the folder stays.",
			false, false,
			props(
				"folder", str("The text-form folder"),
				"to", str("The stack file to write (Name.hzb)"),
				"replace", bool("Write over a file that is there (never a stack open here or in HyperZebra)")),
			"folder", "to"));
		t.add(tool("get_stack_text", "The stack's text form, as git diff shows .hzb files (hz cat): without file, its files with their "
				+ "line counts and the other files' sizes; with file, that file's lines (a page at a time).",
			true, false,
			props(
				"stack", str("A stack file or folder; default the open stack's file (attached: a copy of HyperZebra's)"),
				"file", str("stack.xml, cards/3001/card.xml, cards/3001/script.hts …; a path ending in / lists that folder"),
				"offset", integer("The first line (default 1)"),
				"limit", integer("How many lines (default 400)")),
			(String) null));
		t.add(tool("check_stack", "After a merge: conflicts left in files, ids used twice, cards of a missing background, files nothing "
				+ "names, then whether HyperZebra opens the stack (in a process of its own).",
			true, false,
			props(
				"stack", str("A stack file or text-form folder; default the open stack's file (attached: a copy of HyperZebra's)"),
				"fix", bool("A text-form folder in a git work tree: a part, card or background both sides added with one id is kept twice, the one merged in with a new id")),
			(String) null));
		t.add(tool("migrate_stacks", "Bring stacks of an earlier HyperZebra format to the current one in place, each first copied to "
				+ "HyperZebra's Stack Backups. Stacks of this format are left as they are; a newer HyperZebra's are never written; the stack "
				+ "open here, the one in front of HyperZebra and any another running HyperZebra has open are skipped.",
			false, false,
			props(
				"paths", arr("Stacks, or folders of stacks"),
				"dry_run", bool("Only list what would be converted")),
			"paths"));
		t.add(tool("list_media", "The stack's own media: icons (ICON, cicn), sounds, cursors, fonts, animations (GIF), movies, PICTs "
				+ "and other resources, and the pictures of its cards and backgrounds; each with its type, id, name, file, bytes and (icons, "
				+ "cursors, PICTs) size, and usedBy: the parts that show it (a button's icon, GIF or movie and poster, a sprite, a picture layer, "
				+ "a tileset, a font named in textFont), namedInScripts: the scripts that name it in quotes, unused: true when nothing does "
				+ "(a script may still use one by its id). The stacks it uses (Home among them) keep their own.",
			true, false,
			props(
				"type", str("Only this kind: icon, sound, cursor, font, animation, movie, pict, picture (cards' and backgrounds'), "
					+ "other, or a resource type (STR#)"),
				"uses", bool("Find what uses each (default true; false: faster for many)")),
			(String) null));
		t.add(tool("delete_media", "Delete one of the stack's own icons, sounds, cursors, fonts, GIFs, movies or other resources. "
				+ "Refused while parts use it (usedBy in list_media) unless force: they then show nothing. Scripts that name it are said, "
				+ "not changed. Attached: its file goes to the Trash, and Edit ▸ Undo does not bring it back.",
			false, true,
			props(
				"type", str("icon, sound, cursor, font, animation, movie, pict, other, or a resource type (cicn, STR#)"),
				"id", integer("Its id"),
				"name", str("Or its name"),
				"force", bool("Delete it although parts use it")),
			"type"));
		t.add(tool("rename_media", "Give one of the stack's own resources a new name, a new id, or both. The parts that use it by "
				+ "id or name (button icons, GIF and movie buttons, posters, sprites, picture layers, tilesets) follow unless follow is "
				+ "false; scripts that name it are said, not changed (edit_script them).",
			false, false,
			props(
				"type", str("icon, sound, cursor, font, animation, movie, pict, other, or a resource type"),
				"id", integer("Its id"),
				"name", str("Or its name"),
				"newName", str("The new name"),
				"newId", integer("The new id (1-32767; not one the type has)"),
				"follow", bool("The parts that use it use the new id or name (default true)")),
			"type"));
		t.add(tool("export_media", "Write the file the stack keeps a resource in (an icon or a picture: PNG; a sound, a GIF, a movie, "
				+ "a font: the file as imported) to a file or into a folder; a card's or background's picture with type picture and owner.",
			false, false,
			props(
				"type", str("icon, sound, cursor, font, animation, movie, pict, picture, other, or a resource type"),
				"id", integer("Its id"),
				"name", str("Or its name"),
				"owner", str("For type picture: the card or background (card:3001, bg:2305)"),
				"to", str("The file to write, or a folder (absolute, or relative to the folder the server was started in)"),
				"overwrite", bool("Write over a file that is there")),
			"type", "to"));
		t.add(tool("get_text", "A field's text with its style runs: from, to (characters from 1) and what differs there from the "
				+ "field's own textFont, textSize and textStyle (textColor too). A background field's text is that of a card.",
			true, false,
			props(
				"field", str("The field: a key (bg:2305:field:1) or a reference (bkgnd field \"Name\")"),
				"card", str("For a background field: the card whose text (default the card shown)")),
			"field"));
		t.add(tool("set_text_style", "Set the style of part of a field's text, as set the textStyle (textFont …) of a chunk does: "
				+ "textStyle (plain, bold, italic, underline, outline, shadow, condense, extend, group; several: \"bold,italic\") is the "
				+ "style the part gets in place of the one it had, textFont, textSize, textColor (none: the field's). The part: chars, lines "
				+ "or words [from, to] (from 1), or text: each place it is found (occurrence: only the nth); none of them: all of the text. "
				+ "What is not given stays as each run has it (get_text shows the runs).",
			false, false,
			props(
				"field", str("The field: a key or a reference"),
				"card", str("For a background field: the card whose text (default the card shown)"),
				"chars", LspJson.obj("type", List.of("array", "integer"), "description", "[from, to] characters, or one", "items", LspJson.obj("type", "integer")),
				"lines", LspJson.obj("type", List.of("array", "integer"), "description", "[from, to] lines, or one", "items", LspJson.obj("type", "integer")),
				"words", LspJson.obj("type", List.of("array", "integer"), "description", "[from, to] words, or one", "items", LspJson.obj("type", "integer")),
				"text", str("Or each place this text is"),
				"occurrence", LspJson.obj("type", List.of("integer", "string"), "description", "With text: the nth place only, or \"all\" (default)"),
				"caseSensitive", bool("With text: case counts"),
				"wholeWord", bool("With text: only as a whole word"),
				"textStyle", str("plain, or bold, italic, underline, outline, shadow, condense, extend, group (with commas)"),
				"textFont", str("A font family"),
				"textSize", integer("Points"),
				"textColor", str("A colour name, #RRGGBB or r,g,b of 0-255; none: the field's")),
			"field"));
		t.add(tool("replace_text", "Find a text in the fields of the cards and put another in its place (the style there is kept, "
				+ "as typing over a selection keeps it): each card field, each background field's text on each card, shared text once. "
				+ "Gives each field with how many places and the first one. dryRun: only find them.",
			false, false,
			props(
				"find", str("The text to find"),
				"replace", str("The text put in its place (\"\" takes it out)"),
				"caseSensitive", bool("Case counts (default false)"),
				"wholeWord", bool("Only as a whole word"),
				"field", str("Only in this field (a background field: on each card)"),
				"cards", str("all (default), marked, or one card"),
				"dryRun", bool("Find and list them; change nothing")),
			"find", "replace"));
		t.add(tool("sort_cards", "Sort the cards of the stack (or the marked ones, or those of a background) as HyperZebraTalk's sort "
				+ "does: by an expression evaluated on each card (field \"Name\", the short name of this card, the number of buttons …; "
				+ "its functions run). Cards whose value does not fit the type go last. Gives the new order.",
			false, false,
			runProps(
				"by", str("The expression each card is sorted by"),
				"direction", enumOf("ascending (default) or descending", "ascending", "descending"),
				"type", enumOf("text (default), numeric, international or dateTime", "text", "numeric", "international", "dateTime"),
				"marked", bool("Only the marked cards (the others keep their places)"),
				"background", str("Only the cards of this background")),
			"by"));
		t.add(tool("mark_cards", "Mark or unmark cards (for sort_cards marked, replace_text cards marked, go next marked card, print "
				+ "marked cards): a list, all, where an expression is true on the card, or by finding a text (as find does). Gives how "
				+ "many changed and how many are marked.",
			false, false,
			runProps(
				"cards", arr("These cards: keys, numbers or names"),
				"all", bool("All the cards"),
				"where", str("An expression true on the cards to mark (field \"Done\" is true)"),
				"finding", str("Or the cards a text is found on"),
				"mode", enumOf("With finding: as find's whole, word, chars or string", "whole", "word", "chars", "string"),
				"in", str("With finding: only in this field"),
				"unmark", bool("Unmark them instead")),
			(String) null));
		t.add(tool("set_menus", "Give the stack menus of its own: writes a handler hzMakeMenus into the stack script (between two "
				+ "marked comment lines, written again each time) that makes them with create menu and put … into menu … with menuMsg, "
				+ "called at openStack (put first in the stack's openStack handler, or a small one of its own), and runs it now. The script "
				+ "change is a set_script (its problems are read); save_stack writes it. remove: true takes it all out and resets the menu bar. "
				+ "A menu item with no message sends doMenu with its name, as HyperCard does.",
			false, false,
			props(
				"menus", LspJson.obj("type", "array", "description", "[{\"name\": \"Game\", \"items\": [\"Pause\", \"-\", {\"name\": \"New Game\", "
					+ "\"message\": \"newGame\", \"key\": \"N\", \"checked\": false, \"enabled\": true}]}]: \"-\" is a line; a menu of the same name "
					+ "as one of HyperZebra's takes its place",
					"items", LspJson.obj("type", "object")),
				"remove", bool("Take the menus set_menus made out of the stack script")),
			(String) null));
		t.add(tool("paint", "Draw on the picture of a card or background, in colour, as the paint tools leave it (the card's picture "
				+ "is under its buttons and fields): steps in order, each {\"type\": …} with line (from, to), polyline and polygon "
				+ "(points), rect, roundRect (radius) and oval (rect), text (at: the baseline's left, text, font, size, style), fill (at: "
				+ "pours fill into the area of one colour), erase (rect; shape oval: made clear) and clear (all of it). color: the line's "
				+ "colour (default black), fill: the inside's (none: not filled); colours are names, #RRGGBB, #RRGGBBAA or [r, g, b] of 0-255; "
				+ "lineSize (1), opacity (0-1), antialias (false: crisp as HyperCard's). Card points; the picture is the card's size.",
			false, false,
			props(
				"on", str("The card or background (default the current card)"),
				"actions", LspJson.obj("type", "array", "description", "The drawing steps, at most 500: {\"type\": \"rect\", \"rect\": [10,10,90,50], \"fill\": \"red\", \"color\": \"black\", \"lineSize\": 2}",
					"items", LspJson.obj("type", "object"))),
			"actions"));
		t.add(tool("run_handler", "Send a message to an object (default the current card), as HyperCard does: it goes up the "
				+ "message path (button, card, background, stack) to the first handler that takes it. Or call a function handler. "
				+ "Gives the result (return value), what was put into the message box, the dialogs shown, and a script error with "
				+ "its object, line and the handlers that led there. Attached to HyperZebra (attach_app): runs in the app, on the stack "
				+ "the user has open (they are asked once per stack); what it changes stays, as the user's own play does.",
			false, false,
			runProps(
				"message", str("The message or function name (mouseUp, addItem, itemCount)"),
				"args", arr("The parameters, in order"),
				"target", str("Where the message is sent: a key or a HyperZebraTalk reference (default the current card)"),
				"function", bool("Call a function handler and give its value (default false: a command message)")),
			"message"));
		t.add(tool("evaluate", "The value of a HyperZebraTalk expression, on the current card (the number of cards, "
				+ "field \"Name\", the hilite of button 2, myFunction(3)). Attached to HyperZebra (attach_app): on the stack the user "
				+ "has open, with its globals.",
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
		t.add(tool("debug_run", "Run a handler (message, as run_handler), an expression or statements (script) and watch it as it goes: "
				+ "at each breakpoint passed (a line of an object's script, or the start of a handler; with when, only while that "
				+ "expression is true) it notes where the run is, the handlers that called it (with their lines), the handler's variables, "
				+ "the globals it declared, its parameters and the watch expressions' values there; the run goes on to its end (it is never "
				+ "left waiting), unless stopAtHit ends it at that hit as Command-period does. trace notes each statement in turn with the "
				+ "variables it changed. At a script error: the variables and watch values where it happened. Compiled code steps aside "
				+ "while it watches (slower than a usual run). Attached to HyperZebra (attach_app): on the stack the user has open, as run_handler.",
			false, false,
			runProps(
				"message", str("The handler to run, as run_handler (or expression, or script)"),
				"args", arr("With message: the parameters"),
				"target", str("With message: where it is sent (default the current card)"),
				"function", bool("With message: call a function handler"),
				"expression", str("Or: an expression to evaluate, watched"),
				"script", str("Or: statements to run, watched"),
				"breakpoints", LspJson.obj("type", "array", "description", "Where to note the state: {\"object\": key or reference, \"line\": n (1-based, "
					+ "a statement)} or {\"object\": …, \"handler\": name (its start)}; with \"when\": an expression (only while it is true)",
					"items", LspJson.obj("type", "object", "properties", props("object", str("Whose script"), "line", integer("A line of it (1-based)"),
						"handler", str("Or: a handler of it (at its start)"), "when", str("Only while this is true, in the handler")))),
				"watch", arr("Expressions given at each hit and at an error, in the handler (its variables are seen)"),
				"trace", LspJson.obj("type", List.of("boolean", "integer"), "description", "Note each statement with the variables it changed (true: the first 200; a number: that many)"),
				"maxHits", integer("The most hits noted (default 20; the rest are counted)"),
				"stopAtHit", integer("End the run at this hit (1 on): what came after does not run")),
			(String) null));
		t.add(tool("search_stacks", "Find text in the stacks of a folder (default: the folder of the stack open, or of the one in front of HyperZebra "
				+ "while attached) and the folders in it, without opening them: their scripts, the text of their fields, the names of their "
				+ "objects (in). Each match gives the stack's file, the object (a key as the tools take it once that stack is open), the "
				+ "line and the text. Read from the files as saved; nothing is written; a stack protected with a password is passed over.",
			true, false,
			props("text", str("What to find"), "regex", bool("text is a regular expression"), "case_sensitive", bool("Match case"),
				"folder", str("The folder to look in (default the open stack's)"),
				"depth", integer("How many folders deep (default 2, at most 6)"),
				"in", LspJson.obj("type", "array", "description", "What to look in: scripts, text (fields), names (default scripts and text)",
					"items", LspJson.obj("type", "string")),
				"max_results", integer("At most this many matches (default 200)"),
				"max_stacks", integer("At most this many stacks (default 200)")),
			"text"));
		t.add(tool("rename_symbol", "Rename a name the stack's scripts use (a handler's, a function's, a variable's, a global's, a property's) in "
				+ "every script at once: as a whole word, in any case, outside comments and quoted strings (in_strings: true changes it inside "
				+ "strings too, for send \"name\" …). Gives each script's lines before and after, the places it stays (in strings, in "
				+ "comments) and the checker's problems after. dry_run shows it without changing anything. A name a handler already has, "
				+ "and a word of HyperZebraTalk itself, are refused (force: true renames an old name that is also a built-in word). Each "
				+ "script is a change (list_changes, undo_change). Attached (attach_app): one save in HyperZebra's Script Editor history, "
				+ "taken back together.",
			false, false,
			props("old", str("The name now"), "new", str("The new name"),
				"within", str("Only this object's script (a key or a reference); default every script of the stack"),
				"in_strings", bool("Also inside quoted strings, where it stands as a whole word (default false)"),
				"dry_run", bool("Only show what would change"),
				"force", bool("Rename an old name that is also a word of HyperZebraTalk, or to a name a handler already has")),
			"old", "new"));
		t.add(tool("debug_start", "Run a handler (message), an expression or statements (script) in the debugger that pauses: the run waits "
				+ "at its first breakpoint (a line, or a handler's start; with when, only while that is true), at the first statement when "
				+ "no breakpoints are given, or at a script error (stop_on_error, default true), and the reply says where (object, handler, "
				+ "line, statement), the handlers that called it, the variables, globals, parameters and watch values. Then debug_step goes "
				+ "on (over, into, out, continue), debug_evaluate looks at expressions or sets variables there, debug_stop ends it. While it "
				+ "waits, tools that only look work (get_card, get_script, screenshot …) and the others are refused; the time limit and "
				+ "the stack's clock stop. When the run ends, the reply is the run's, as run_handler's. Not while attached (there the "
				+ "user's own debugger pauses; debug_run watches without pausing).",
			false, false,
			runProps(
				"message", str("The handler to run, as run_handler (or expression, or script)"),
				"args", arr("With message: the parameters"),
				"target", str("With message: where it is sent (default the current card)"),
				"function", bool("With message: call a function handler"),
				"expression", str("Or: an expression to evaluate"),
				"script", str("Or: statements to run"),
				"breakpoints", LspJson.obj("type", "array", "description", "Where to wait: {\"object\": key or reference, \"line\": n (1-based, "
					+ "a statement)} or {\"object\": …, \"handler\": name (its start)}; with \"when\": an expression (only while it is true). "
					+ "None: it waits at the first statement",
					"items", LspJson.obj("type", "object", "properties", props("object", str("Whose script"), "line", integer("A line of it (1-based)"),
						"handler", str("Or: a handler of it (at its start)"), "when", str("Only while this is true, in the handler")))),
				"watch", arr("Expressions given at each pause, in the handler (its variables are seen)"),
				"stop_on_error", bool("Wait at a script error with its variables (default true); then debug_step lets the error end the run")),
			(String) null));
		t.add(tool("debug_step", "The waiting debug run goes on: how over (default: to the next statement of this handler, or of the one that "
				+ "called it when this one ends), into (into the handler a statement calls), out (back to the handler that called this one), "
				+ "continue (to the next breakpoint). Gives the next pause, or the run's reply when it ends.",
			false, false,
			props("how", str("over (default), into, out or continue"))));
		t.add(tool("debug_evaluate", "While a debug run waits: expressions' values in the paused handler (its variables and the globals it "
				+ "declared are seen; an error in one is its value, not the run's), and set: variables given new values before it goes on. "
				+ "Gives the values and the handler's variables after.",
			false, false,
			props("expression", LspJson.obj("description", "An expression, or a list of them", "anyOf", List.of(LspJson.obj("type", "string"),
					LspJson.obj("type", "array", "items", LspJson.obj("type", "string")))),
				"set", LspJson.obj("type", "object", "description", "Variables of the paused handler (or globals it declared) and their new values"))));
		t.add(tool("debug_stop", "End the waiting debug run where it is, as Command-period does (what came after does not run). Gives the "
				+ "run's reply.",
			false, false, props()));
		t.add(tool("profile", "Time a run: a handler (message), an expression, statements (script), or seconds of play (as play, with "
				+ "keys). Gives each handler's calls, its own time (selfMs) and with what it called (totalMs), the slowest first. As it "
				+ "usually runs (compiled code too); lines: true times each line (count, selfMs) without compiled code, slower but finer. "
				+ "Attached to HyperZebra (attach_app): on the stack the user has open, as run_handler or play.",
			false, false,
			runProps(
				"message", str("The handler to time, as run_handler (or expression, script, seconds)"),
				"args", arr("With message: the parameters"),
				"target", str("With message: where it is sent"),
				"function", bool("With message: call a function handler"),
				"expression", str("Or: an expression"),
				"script", str("Or: statements"),
				"seconds", LspJson.obj("type", "number", "description", "Or: play this long and time it (at most 600)"),
				"keys", arr("With seconds: keys held down, as play"),
				"lines", bool("Also time each line (compiled code steps aside; default false)"),
				"limit", integer("The most handlers and lines given (default 20)")),
			(String) null));
		t.add(tool("go_card", "Go to a card, as go does (closeCard/openCard … are sent). A card that is not there is an error.",
			false, false,
			runProps("card", str("A key, a number, a name, 'id 3001', next, prev, first, last")),
			"card"));
		t.add(tool("run_tests", "Run unit tests written in HyperZebraTalk (hz test) on the stack as save_stack would write it: "
				+ "the tools' unsaved changes are in it, what runs did is not, and the stack's file is not touched. A test file is a "
				+ "script whose \"on test…\" handlers are the tests (setUp and tearDown run round each); every test opens the stack "
				+ "afresh (its opening messages run). Assertions: assert, assertFalse, assertEqual actual, expected, assertNotEqual, "
				+ "assertContains, assertNotContains, assertMatches, assertError \"statements\", fail, skip; respondWith gives the next "
				+ "dialog's reply; dialogLog() and messageLog() are what was shown. Give the tests as text, as a file or folder, or "
				+ "leave both out for the *.test.hts files beside the stack. Gives passed, failed and each failure's message. Attached to HyperZebra (attach_app): on a copy of the stack as the app has it now (saved first by its rules); the stack is not changed.",
			false, false,
			props(
				"text", str("A test script: on testSomething … assertEqual the value of field \"Total\", 42 … end testSomething"),
				"file", str("A .test.hts file or a folder of them (relative to the stack's folder)"),
				"filter", str("Only tests whose names contain this"),
				"timeout", LspJson.obj("type", "number", "description", "Seconds each test may take (default the server's)"))));
		t.add(tool("godot_check", "What of the open stack would not run as a Godot 4 project, before writing anything: each issue "
				+ "with where it is (the stack as save_stack would write it).",
			true, false, props()));
		t.add(tool("godot_export", "Write the open stack (as save_stack would write it) as a Godot 4 project into a folder: an empty "
				+ "one, or one an earlier export made (then only files whose contents change are written). Files changed in Godot "
				+ "since the last export are not written over unless force (godot_import takes their changes first).",
			false, false,
			props(
				"folder", str("The project's folder (relative: in the stack's folder)"),
				"force", bool("Write over files changed in Godot since the last export (default false)")),
			"folder"));
		t.add(tool("export_stack", "Export the stack (as save_stack would write it) as the File menu does: web (a folder that "
				+ "plays it in a web browser once it is put on a web server, also an app for phones), apple (an Xcode project of the "
				+ "app for visionOS, iPhone and iPad, built and signed in Xcode by the user) or hypercard (a HyperCard 2.x stack with "
				+ "its resource fork; what HyperCard has no place for is left out and listed in warnings). The stack's other stacks "
				+ "and the files its scripts name come along from beside it. Nothing already at to is written over.",
			false, false,
			props(
				"format", enumOf("What to write", "web", "apple", "hypercard"),
				"to", str("A new folder (web, apple) or file (hypercard) to write; relative: beside the stack"),
				"compile", bool("web, apple: the scripts compiled ahead of time into the player: faster scripts, a slower export (default false)"),
				"menuBar", bool("web: the stack's menu bar above the card (default true); apple: (default false)"),
				"pwa", bool("web: also an app for phones, kept for playing offline (default true)"),
				"appName", str("apple: the name under the app's icon (default the stack's name)"),
				"bundleId", str("apple: the app's bundle ID, reverse domain: net.example.mystack (default from the stack's name)"),
				"encoding", str("hypercard: the text encoding (japanese, roman, korean …); default Roman when the text fits it, else Japanese")),
			"format", "to"));
		t.add(tool("export_movie", "Film a timeline or a card animation to a movie with the stack's scripts running (idle, "
				+ "stepFrame, physics, play, markers) on a clock of its own, every frame drawn at its time: MP4, an animated GIF or VR "
				+ "video, as File > Export MP4/GIF does. get_stack lists the stack's timelines, get_card a card's timelines and "
				+ "animations. Needs FFmpeg. Nothing already at file is written over.",
			false, false,
			props(
				"timeline", str("The timeline's or animation's name"),
				"file", str("The movie file to write (.mp4 or .gif; relative: beside the stack)"),
				"scope", enumOf("A stack timeline (default), a card timeline, or a card animation", "stack", "card", "animation"),
				"card", str("The (starting) card: a key (card:3001) or an id"),
				"format", enumOf("Default from the file's extension: mp4, else gif for .gif", "mp4", "gif", "vr360", "vr180"),
				"size", LspJson.obj("type", "array", "items", LspJson.obj("type", "integer"), "description", "[width, height], even, up to 4K (default the card's size)"),
				"fps", integer("Frames a second (default 30; a GIF 15)"),
				"fromMs", integer("Start at this time of it (ms)"),
				"toMs", integer("End at this time of it (ms)"),
				"sound", bool("MP4: with its sound (default true)"),
				"plays", integer("GIF: times it plays, 0 for ever (default 0)"),
				"transparent", bool("GIF: pixels of the background colour are clear"),
				"background", str("The colour behind the card, rrggbb (default ffffff)")),
			"timeline", "file"));
		t.add(tool("godot_import", "Put what was changed in Godot (in a project godot_export or hz godot export wrote) into the "
				+ "stack's file, keeping what was changed in the stack since; then open it again. The stack's file is kept in Stack "
				+ "Backups first. Things changed on both sides stop it unless take says which side wins. Attached to HyperZebra (attach_app): the user is asked each time; the stack is copied into Stack Backups, closed, written and opened again in the app.",
			false, true,
			props(
				"folder", str("The Godot project's folder (relative: in the stack's folder)"),
				"take", enumOf("What was changed on both sides: godot or stack (left out: nothing is written then)", "godot", "stack"),
				"discard_unsaved", bool("Go on although the open stack has unsaved changes (they are lost)"),
				"run_startup", bool("Send the opening messages after it opens again (default true)")),
			"folder"));
		t.add(tool("convert_hypercard", "Make a HyperCard stack (its data fork, with the resource fork beside it - the host's, an "
				+ "AppleDouble ._ file - or a MacBinary .bin) into an .hzb stack, as HyperZebra does when it opens one: cards, "
				+ "backgrounds, pictures, scripts, icons, sounds, cursors, fonts, XCMDs. The text encoding is guessed from the stack's "
				+ "text unless given. The HyperCard stack is only read. Then opens the new stack (open: false leaves it closed).",
			false, false,
			props(
				"path", str("The HyperCard stack's file"),
				"to", str("The new .hzb (must not exist); left out: beside the original, \"<name>.hzb\" (\"<name> 2.hzb\" when taken)"),
				"encoding", str("The stack's text encoding: japanese, roman, korean, simplified_chinese, traditional_chinese, cyrillic …; left out: guessed"),
				"password", str("The password of a stack with Private Access"),
				"open", bool("Open the new stack afterwards (default true)"),
				"run_startup", bool("Send its opening messages when it opens (default true)"),
				"discard_unsaved", bool("Open it although the stack open now has unsaved changes (they are lost)")),
			"path"));
		t.add(tool("search_reference", "Look words up in the HyperZebraTalk reference (the Script Editor's: HyperCard's HyperTalk "
				+ "and HyperZebra's additions, marked ✦): each entry's syntax, explanation and an example that runs. Use it before "
				+ "writing a command, function or property you are not sure of. The resources hyperzebra://reference/<category> hold whole categories.",
			true, false,
			props(
				"query", str("Words to look for (\"sort lines\", \"the hilite\", \"spawn sprite\", \"json\")"),
				"category", str("Only this category: cmd, func, ctrl, chunk, op, const, obj, msg, prop (prop.button, prop.field …), coll, bin, 3d, physics"),
				"limit", integer("At most this many entries (default 8, at most 30)")),
			"query"));
		t.add(tool("click", "Click on the card as the user would (mouseDown, mouseUp … to the part under the point; a button "
				+ "with autoHilite flashes, a checkbox toggles). A part must be on the card shown (go_card first).",
			false, false,
			runProps(
				"x", integer("Card coordinates, from the card's top left"),
				"y", integer("Card coordinates"),
				"object", str("Click the centre of this part instead (a key or a HyperZebraTalk reference)"),
				"with", arr("Modifier keys held: shift, option, command, control"))));
		t.add(tool("double_click", "Double-click on the card as the user would: the first click as click, the second sends only "
				+ "mouseDoubleClick (as HyperCard 2.4); in an unlocked field it selects the word there.",
			false, false,
			runProps(
				"x", integer("Card coordinates, from the card's top left"),
				"y", integer("Card coordinates"),
				"object", str("Double-click the centre of this part instead (a key or a HyperZebraTalk reference)"),
				"with", arr("Modifier keys held: shift, option, command, control"))));
		t.add(tool("drag", "Drag with the browse tool as the user would: mouseDown to the part under from (or the card), the "
				+ "pointer then moves to to - one step each time a script reads the mouse, so \"repeat while the mouse is down … the "
				+ "mouseLoc\" follows it - mouseStillDown for the steps no handler took, mouseUp when to is inside the part. With the "
				+ "button or field tool chosen it moves or makes parts, with a paint tool it paints.",
			false, false,
			runProps(
				"from", LspJson.obj("description", "Where the press is: [x, y] of the card, or a part (a key or a reference: its centre)"),
				"to", LspJson.obj("description", "Where it is let go: [x, y] of the card, or a part"),
				"with", arr("Modifier keys held: shift, option, command, control")),
			"from", "to"));
		t.add(tool("type_text", "Type text as the user would, a key at a time: in the open field (or the field given, opened "
				+ "with the insertion point at its end) each key goes keyDown (returnInField, tabKey …) through the message path and is "
				+ "typed when it is passed; on the card keyDown, returnKey, tabKey. A newline is Return, a tab Tab. Gives the field's "
				+ "text afterwards.",
			false, false,
			runProps(
				"text", str("What to type"),
				"field", str("Type into this unlocked field (a key or a reference); left out: the open field, else the card"),
				"with", arr("Modifier keys held: shift, option, command (commandKeyDown), control (controlKey)")),
			"text"));
		t.add(tool("press_keys", "Press keys as the user would, one after another (see type_text): return, enter, tab, left, "
				+ "right, up, down, delete, forwardDelete, escape, space, or one character; with command a character is a menu "
				+ "shortcut (commandKeyDown), with control controlKey. arrowKey goes to the next or previous card when no handler takes it.",
			false, false,
			runProps(
				"keys", arr("The keys, in order"),
				"with", arr("Modifier keys held: shift, option, command, control")),
			"keys"));
		t.add(tool("play", "Let the stack run on for some seconds of its clock, as the player runs it: idle, the game loop's "
				+ "stepFrame (3D nodes, sprites, the card), sprites moving by their velocity, hits, physics, particles, timelines and card "
				+ "animations, messages sent in time. The clock moves at once (no real waiting). keys are held down all the while (keyHeld, "
				+ "actionHeld and the keysDown read them: open_stack lists the stack's actions with their keys). Gives the ticks run "
				+ "(frames), what the scripts put and showed, and the first script error. Attached to HyperZebra (attach_app): the app's real clock (it takes the seconds), with HyperZebra in the background too; the keys are added to the user's own; the stack keeps running afterwards.",
			false, false,
			runProps(
				"seconds", LspJson.obj("type", "number", "description", "How long the stack runs on (default 1, at most 600)"),
				"keys", arr("Keys held down: left, right, up, down, space, return, escape, shift, control, option, command, a … z, 0 … 9"),
				"inputs", LspJson.obj("type", "array", "description", "What happens at times of the play's clock, each {\"at\": seconds, and one of: "
					+ "\"press\": a key (or keys) pressed and let go after \"for\" seconds (default 0.1) | \"down\": key(s) pressed and held | "
					+ "\"up\": key(s) let go | \"move\": the pointer to [x, y] or an object over \"over\" seconds (default 0.25; mouseEnter, "
					+ "mouseLeave, mouseWithin as it goes) | \"click\": [x, y] or an object | \"type\": text}. A key pressed sends its "
					+ "messages (keyDown, arrowKey …) as the player does and is held for keyHeld and actionHeld. Not while attached.",
					"items", LspJson.obj("type", "object")),
				"film", film())));
		t.add(tool("check_web", "Check the stack in the web player, as a visitor of its web page would run it: exported as export_stack format "
				+ "web does (into a folder that is gone afterwards), served on this computer only and opened in a headless Chrome, Chromium "
				+ "or Edge with a profile of its own (never the user's). Gives the export's notes, how long the first frame of the card took, "
				+ "what the page wrote to its console (the player's script errors, files it could not load, warnings), the page's own errors, "
				+ "the requests that failed, and the page as a picture after some seconds of running. Without such a browser: the export's "
				+ "notes only. Attached (attach_app): a copy of the stack as HyperZebra has it now.",
			true, false,
			props("seconds", LspJson.obj("type", "number", "description", "How long it runs after its first frame before the picture (default 3, at most 30)"),
				"load_timeout", integer("Seconds to wait for the first frame (default 60)"),
				"size", LspJson.obj("type", "array", "description", "[width, height] of the browser's window (default [1280, 800])", "items", LspJson.obj("type", "integer")),
				"menuBar", bool("The page shows the stack's menu bar (default true)"),
				"compile", bool("Compile the scripts ahead of time, as the export can (default false)"))));
		t.add(tool("make_recording", "Record the stack as play runs it, into a recording (.hzreplay) as Record & Replay ▸ Record Stack… makes "
				+ "in HyperZebra: the card every 32 ms of the play's clock, a checkpoint every 250 ms (a place to go on playing from, when the "
				+ "stack is not protected), and the trace of each message, handler and error with CPU and memory. Takes play's keys and inputs; "
				+ "the clock moves at once as for play. Gives play's reply with the recording's file, frames and checkpoints: read_recording "
				+ "reads it back, resume_recording goes on from a checkpoint, and the user can open it in HyperZebra to watch it (to show "
				+ "them a bug, or a play-through). Sound is not recorded. Not while attached (the user records there).",
			false, false,
			runProps(
				"file", str("A new .hzreplay file (relative: beside the stack); nothing is written over"),
				"seconds", LspJson.obj("type", "number", "description", "How long it plays (default 5, at most 120)"),
				"keys", arr("Keys held down all the while, as play's"),
				"inputs", LspJson.obj("type", "array", "description", "Inputs at times of the play's clock, as play's",
					"items", LspJson.obj("type", "object")),
				"trace", bool("Keep the trace of messages, handlers, errors, CPU and memory (default true)"),
				"checkpoints", bool("Keep checkpoints to go on from (default true; never in a protected stack)")),
			"file"));
		t.add(tool("touch", "A phone's fingers on the card, as the web player and an exported app (PWA, Apple app) get them: tap, "
				+ "long_press, swipe, pinch (two fingers closer or apart) or fingers (paths of up to 10 fingers, each from its start for its "
				+ "seconds). The stack runs on its clock meanwhile, as play: touchStart, touchMove and touchEnd go to what is under each "
				+ "finger where it started (the card when nothing is), the touches and touchLoc() answer where they are; the first finger "
				+ "is the mouse too (mouseDown, mouseStillDown while held, mouseUp when let go inside; the mouseLoc). controls holds the "
				+ "card's touch controls (its buttons by action name, the stick) all the while: actionHeld reads them, the actionDevice is "
				+ "touch. Gives the messages sent, each finger's way, the touch controls the card shows, what the scripts put and showed, "
				+ "and the first script error. A HyperCard stack gets no touch messages (its first finger is the mouse). Not while attached "
				+ "to HyperZebra: the desktop app has no touch.",
			false, false,
			runProps(
				"gesture", enumOf("What the fingers do (default: tap with x/y or object, swipe with from, fingers with fingers)", "tap", "long_press", "swipe", "pinch", "fingers"),
				"x", integer("tap, long_press: where, in card coordinates"),
				"y", integer("tap, long_press: where"),
				"object", str("tap, long_press: a part to touch (its centre), instead of x and y"),
				"from", LspJson.obj("description", "swipe: where the finger starts: [x, y] or a part"),
				"to", LspJson.obj("description", "swipe: where it ends: [x, y] or a part"),
				"center", LspJson.obj("description", "pinch: the point between the two fingers: [x, y] or a part (default the card's centre)"),
				"from_distance", LspJson.obj("type", "number", "description", "pinch: how far apart the fingers start (default 200)"),
				"to_distance", LspJson.obj("type", "number", "description", "pinch: how far apart they end (default 60: closer, zooming out; more than from_distance spreads them)"),
				"angle", LspJson.obj("type", "number", "description", "pinch: the line between the fingers, in degrees (default 0: side by side)"),
				"fingers", LspJson.obj("type", "array", "description", "fingers: each {path: [[x, y], …] (or parts), start: seconds after the gesture's start (default 0), seconds: how long it touches (default 0.3)}; walked evenly along its path",
					"items", LspJson.obj("type", "object")),
				"seconds", LspJson.obj("type", "number", "description", "How long the finger touches (tap 0.1, long_press 1, swipe 0.3, pinch 0.5); only controls: how long they are held (default 1)"),
				"after", LspJson.obj("type", "number", "description", "The stack runs on this many seconds after the last finger is let go (default 0)"),
				"mouse", bool("The first finger is the mouse too, as on a phone (default true)"),
				"controls", LspJson.obj("type", "object", "description", "The card's touch controls held all the while: {buttons: [action names, as open_stack lists them], stick: [x, y] each -1 to 1, right and down positive}"),
				"film", film())));
		t.add(tool("hover", "Move the pointer to a point or a part without clicking, over seconds (from where it is, or from), and let it stay: "
				+ "mouseLeave and mouseEnter as the part under it changes, mouseWithin to it with each idle, as the player sends them, while "
				+ "the stack runs on its clock as in play (a tooltip, a button lit when the pointer is over it). The pointer stays there: "
				+ "later plays send mouseWithin to the part under it, and click and drag move it. Not while attached.",
			false, false,
			runProps(
				"to", LspJson.obj("description", "Where the pointer goes: [x, y] on the card (outside it: the pointer leaves the card) or an object (its centre)"),
				"from", LspJson.obj("description", "Where the move starts ([x, y] or an object); default where the pointer is (none yet: it starts at to)"),
				"seconds", LspJson.obj("type", "number", "description", "The time the move takes (default 0.3)"),
				"stay", LspJson.obj("type", "number", "description", "The seconds it stays there afterwards (default 0.5)"),
				"film", film()),
			"to"));
		t.add(tool("get_user_focus", "Attached to HyperZebra (attach_app): what the user has now: the stack, the card, the tool, the part "
				+ "selected with the button, field or shape tool, the field they type in and its selected text, the Script Editor's tab "
				+ "(its object, the caret's line, the text selected, unsaved, the line of an error shown) and its other tabs, how many script "
				+ "errors HyperZebra showed (appErrors, lastError). When the user says \"this button\" or \"this line\", read it here.",
			true, false, props()));
		t.add(tool("get_app_errors", "Attached to HyperZebra (attach_app): the script errors HyperZebra met while the user used it (the error "
				+ "dialogs they saw), oldest first, each with its object, line, statement and the message it was in; byAssistant marks those "
				+ "of a run an assistant started. since gives only those after that number.",
			true, false,
			props("since", integer("Only the errors whose number is above this (default 0: all kept, the newest 100)"),
				"limit", integer("At most this many, the newest of them (default 20)"))));
		t.add(tool("wait_for_user", "Attached to HyperZebra (attach_app): wait until the user does something there: another stack, card or "
				+ "tool (stack, card, tool), a part or text selected (selection), the Script Editor's tab or line (scriptEditor), a script "
				+ "typed or saved (script), an edit of cards, parts or scripts (edit), a script error (error). Gives what changed, the "
				+ "errors when one came, and what the user has now (as get_user_focus). Looks twice a second; cancel stops it.",
			true, false,
			props("seconds", LspJson.obj("type", "number", "description", "How long to wait at most (default 60, at most 600)"),
				"for", LspJson.obj("type", "array", "description", "Only these changes: stack, card, tool, selection, scriptEditor, script, edit, error (default all)",
					"items", LspJson.obj("type", "string")))));
		t.add(tool("screenshot", "The current card as HyperZebra draws it (PNG), with its key, number and name. With card, goes "
				+ "there first (as go_card).",
			false, false,
			props(
				"card", str("Go to this card first (default: the current card)"),
				"scale", integer("1 to 4: pixels per card point (default 1)"),
				"language", str("Show it in this language from the stack's own translations (Languages/<tag>.po), as a user with "
					+ "HyperZebra in that language sees it (not while attached: the app shows the user's language)"),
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
				+ "at position's x,z; a ground: its height there). Gives the new node's key, recipe and world bounds. save_stack writes it.",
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
				"target", str("Whose 3D space: card (default: the current card's), background (its background's), or a card's or background's key (card:3001)")),
			"preset"));
		t.add(tool("make_emitter3d", "Make a particle emitter (emitter3D) in the current card's 3D space (or its background's): "
				+ "fire, smoke, rain and the like, from a preset or the defaults, with its settings (emitRate, lifetime, speed, size, color, "
				+ "opacity, particle, facing, blend, wind, turbulence, lit, collide (none, ground y, physics), subEmitter…: as set … of emitter3D takes them). Put it inside a node to "
				+ "move with it. Gives the new node with its settings. save_stack writes it.",
			false, false,
			props(
				"preset", enumOf("A preset (left out: the defaults)", Emitter3D.PRESETS.keySet().toArray(new String[0])),
				"name", str("The node's name (default the preset's)"),
				"position", LspJson.obj("type", "array", "description", "x,y,z in metres (inside a node: in its own space)", "items", LspJson.obj("type", "number")),
				"rotation", LspJson.obj("type", "array", "description", "x,y,z degrees (the particles go up its y)", "items", LspJson.obj("type", "number")),
				"inside", str("Put it inside this node (a key, an id or a name): it moves with it"),
				"props", LspJson.obj("type", "object", "description", "Emitter settings by name (\"wind\": \"2,0,0\", \"size\": \"0.3,0.05\")"),
				"target", str("Whose 3D space: card (default: the current card's), background (its background's), or a card's or background's key (card:3001)"))));
		t.add(tool("build_scene3d", "Build the card's 3D space from a plan in one go, in the order a scene is built: the sky, then "
				+ "background (ground, rooms), main (buildings, vehicles, shapes), decor (furniture, nature, roads, scattered things). "
				+ "A later thing can be put on, against, beside or inside an earlier one by its name. The same plan always builds the "
				+ "same scene. Plan: {\"sky\": \"day sunheight 30\", \"background\": [{\"name\": \"Ground\", \"preset\": \"ground/terrain\", "
				+ "\"params\": {\"size\": 80}, \"seed\": 8}], \"main\": [{\"name\": \"House\", \"preset\": \"building/house\", \"place\": "
				+ "{\"on\": \"Ground\", \"at\": [0, -6]}}], \"decor\": [{\"name\": \"Road\", \"preset\": \"road/street\", \"path\": [[-40, 5], "
				+ "[40, 5]]}, {\"scatter\": \"nature/tree\", \"count\": 25, \"on\": \"Ground\", \"within\": [-40, -40, 40, -15], \"spacing\": 4}]}. "
				+ "A thing: preset, params, seed, name, position, rotation, scale, place {on|against|beside|inside, at [x,z], side}, path "
				+ "(points [x,z] lie on the ground). Gives what was made and what could not be. save_stack writes it.",
			false, false,
			props(
				"plan", LspJson.obj("type", "object", "description", "sky, background, main, decor (see above)"),
				"replace", bool("Things whose names are already in the space are made again (default false: left, and reported)"),
				"target", str("Whose 3D space: card (default: the current card's), background (its background's), or a card's or background's key (card:3001)")),
			"plan"));
		t.add(tool("get_scene3d", "The current card's 3D space and its background's: the sky and other settings, and every node "
				+ "as a tree (key, id, name, kind, recipe or primitive or file, position, rotation, world bounds, open for doors, "
				+ "script lines).",
			true, false, props()));
		t.add(tool("set_node3d", "Set properties of a 3D node, as set … of model3D does (position, rotation, scale, visible, "
				+ "recipe, seed, color, texture (\"noise brick rows 10\"), materialPreset (metal/copper), open (a door: 0 to 1), "
				+ "intensity, script…). Gives the node afterwards and any errors; with a script, its problems as set_script gives them "
				+ "(the script is saved by save_stack with the other scripts). save_stack writes the properties too (not what runs change).",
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
		t.add(tool("attach_app", "Connect to the HyperZebra app the user has open, to work with them on the stack in front of its "
				+ "card window: every stack tool then acts there (live: the user sees each change at once; set_script is a save in their "
				+ "Script Editor, kept in its history; an authoring change to the card shown is a step of their Edit ▸ Undo; the app saves "
				+ "the stack itself; a run, the input tools and play are the user's own play; run_tests and the Godot export work on a copy). "
				+ "The user turns this on in HyperZebra (Script Editor ▸ File ▸ Allow AI Assistant Connections) and is asked once to allow it, "
				+ "once per stack before it runs anything or changes cards and parts, once per stack it opens or makes, and each time it puts "
				+ "a stack back (reset_stack) or imports from Godot. detach_app goes back to this server's working copy.",
			false, false,
			props()));
		t.add(tool("detach_app", "Stop working on the stack open in HyperZebra (attach_app): the stack tools work on this server's "
				+ "working copy again, as it was.",
			false, false,
			props()));
		t.add(tool("reset_stack", "Open the stack again from its file, as if just opened: field text, globals and the current "
				+ "card as they were. Changes not yet saved (scripts, shaders, and what new_card, new_part, set_properties … did) are kept and done again. Attached to HyperZebra (attach_app): puts the stack back as the copy kept in Stack Backups before an assistant's first change to it this session (everything since goes, the user's edits too), after the user says so each time; the stack as it is now is copied there first.",
			false, false,
			props("run_startup", bool("Send the opening messages (default true)"))));
		t.add(tool("save_stack", "Write the changes to the stack's file, into the stack as it is on disk. mode \"changes\" (default): "
				+ "what the tools changed: the scripts (set_script/edit_script; what they replaced is kept in the Script Editor's history), the "
				+ "stack's shaders (set_shader3d), and the cards, parts and properties made, deleted or set by new_card, delete_card, new_part, "
				+ "delete_part and set_properties (the file as it was is kept in HyperZebra's Stack Backups first). What runs changed "
				+ "(field text a script put, the card shown) is not written. mode \"scripts\": only the scripts and shaders. mode \"all\": "
				+ "the whole working copy, including what runs changed (and the 3D space): only when the user asked for that content. Attached to HyperZebra (attach_app): the app's autosave done now, by its rules (mode does not apply); usually not needed.",
			false, true,
			props("mode", enumOf("changes (default), scripts or all", "changes", "scripts", "all"))));
		t.add(tool("list_changes", "The changes the tools made that save_stack has not written yet, for each stack of the session (the one "
				+ "the scripts are in first; a stack a run went to keeps its own): numbered in the order they were made (the tool, what it did), "
				+ "each changed script compared with the stack's file (a diff), the shaders, and what save_stack would write in each mode. "
				+ "Not attached to HyperZebra (there the changes are steps of the user's Edit ▸ Undo).",
			true, false,
			props("diffs", bool("Each changed script's diff with its file (default true)"))));
		t.add(tool("undo_change", "Take one change back (list_changes numbers them; without change, the newest). A script or a shader is put "
				+ "back as it was before that change (the later changes to it go too). A change of cards, parts or properties is left out "
				+ "and the stack opened again from its file with the other changes done again, as reset_stack does (what runs changed "
				+ "goes; a change that needed it is left out too: alsoLeftOut). stack names another stack of the session (one a run went to).",
			false, true,
			props("change", integer("The change's number in list_changes (default: the newest)"),
				"stack", str("Another stack of the session: its file's name or path (default: the one the scripts are in)"))));
		t.add(tool("get_save_data", "The save data of the stack the scripts are in (the savedValue of …, the saveData, save game): its "
				+ "saveId, its slots (newest first: when saved, version, size) and one slot's values (slot, else the one the scripts use). "
				+ "This server's save data is its own, in its work folder, never the player's. Attached to HyperZebra (attach_app): the "
				+ "user's own, read only.",
			true, false,
			props("slot", str("The slot to read (default: the one in use, \"1\" until the scripts choose another)"))));
		t.add(tool("set_save_data", "Write values into a save slot of the stack the scripts are in, to try it from a state (a game from "
				+ "level 5, with a best score …): merged with the slot's values (replace: in place of them); a value \"\" or null deletes "
				+ "it. The scripts read the slot in use again at once. This server's own save data, never the player's (refused while "
				+ "attached: the user's saves are theirs to change).",
			false, false,
			props("values", LspJson.obj("type", "object", "description", "Names and values: a text, a number, true/false, or an array (a HyperZebraTalk array)"),
				"slot", str("The slot (default: the one in use)"),
				"replace", bool("The slot holds only these values afterwards (default false: added to its values)")),
			"values"));
		t.add(tool("delete_save_data", "Delete a save slot of the stack the scripts are in (this server's own save data).",
			false, true,
			props("slot", str("The slot's name")), "slot"));
		t.add(tool("check_access", "What a screen reader (VoiceOver, NVDA, the web player) makes of the stack's buttons and fields, named as "
				+ "HyperZebra names them (the name, else the tooltip, else a button's first line, else \"Card button 3\"): parts read only as "
				+ "\"Card button 3\" (unnamed), parts of one card read alike but doing different things (sameName), text below 4.5:1 "
				+ "contrast in its colours (lowContrast), buttons under 24 × 24 points (small); each with its object, card, place and a fix. "
				+ "With card: that card only, and what a screen reader reads there, in order. Shown parts only.",
			true, false,
			props("card", str("One card (a key, a number, a name or a HyperZebraTalk reference); default: every card"),
				"max", integer("At most this many problems (default 100)"))));
		t.add(tool("read_recording", "Read a stack recording (.hzreplay: HyperZebra's Record Stack…; a user may send one with a bug). part "
				+ "summary (default): its length, its checkpoints, whether it is of the stack open here, the script errors, the busiest "
				+ "messages, CPU and memory. messages: each message and function call with the objects it went through, the handlers on "
				+ "the way, what each did and how long it took (filter by name or target, handled_only, from_ms, to_ms, offset, limit). "
				+ "errors: each script error with its statement and the message it was in. samples: CPU and memory over time. frame: the "
				+ "card at at_ms, as a picture.",
			true, false,
			props("file", str("The .hzreplay file"),
				"part", enumOf("summary (default), messages, errors, samples or frame", "summary", "messages", "errors", "samples", "frame"),
				"at_ms", LspJson.obj("type", "number", "description", "frame: the time to show (milliseconds from the start)"),
				"from_ms", LspJson.obj("type", "number", "description", "messages, samples: from this time"),
				"to_ms", LspJson.obj("type", "number", "description", "messages, samples: up to this time"),
				"filter", str("messages: only those whose name or target has this text"),
				"handled_only", bool("messages: only those a handler took or passed"),
				"offset", integer("messages, errors: skip this many"),
				"limit", integer("At most this many rows (default 100, at most 500)")),
			"file"));
		t.add(tool("resume_recording", "Open a checkpoint of a recording of the stack open here, as the replay window's Resume Operations Here "
				+ "does: the stack as it was at the checkpoint at or before at_ms (default: the last one; read_recording lists them), with "
				+ "its globals, animations and colours, no opening messages. The scripts are then in that copy, in the server's work folder: "
				+ "look at it, run it, try a fix with set_script; save_stack is refused there. run_script go stack \"<the stack>\" or "
				+ "reset_stack goes back.",
			false, false,
			props("file", str("The .hzreplay file"),
				"at_ms", LspJson.obj("type", "number", "description", "The time (milliseconds from the start): the checkpoint at or before it")),
			"file"));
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

	/** play's, touch's and hover's film */
	static Map<String, Object> film() {
		return LspJson.obj("description", "Frames of the card at even times of the run, to see the motion: true, or {every: seconds between frames "
			+ "(default the seconds spread over max), max: frames (default 12, at most 60), scale: 1 or 2, as: \"sheet\" (one picture of them "
			+ "side by side with their times, the default) or \"frames\" (a picture each), gif: a .gif file to write them to as an animation "
			+ "(a new file; relative: beside the stack)}", "anyOf", List.of(LspJson.obj("type", "boolean"), LspJson.obj("type", "object")));
	}

	/** set_properties' and new_part's properties: names and values */
	static Map<String, Object> properties() {
		return LspJson.obj("type", "object", "description", "Property names and their values: text, a number, true/false, or a list "
			+ "for a point or a rectangle ({\"name\": \"OK\", \"style\": \"roundRect\", \"rect\": [20, 20, 120, 52], \"textSize\": 14})",
			"additionalProperties", LspJson.obj("type", List.of("string", "number", "boolean", "array")));
	}

	static Map<String, Object> str(String d) { return LspJson.obj("type", "string", "description", d); }
	static Map<String, Object> bool(String d) { return LspJson.obj("type", "boolean", "description", d); }
	static Map<String, Object> integer(String d) { return LspJson.obj("type", "integer", "description", d); }
	static Map<String, Object> arr(String d) { return LspJson.obj("type", "array", "description", d, "items", LspJson.obj("type", "string")); }
	static Map<String, Object> enumOf(String d, String... values) { return LspJson.obj("type", "string", "description", d, "enum", List.of((Object[]) values)); }
}
