extends SceneTree
## The dialogue checks of the export (DIALOGUE-SPEC-ja.md §9, §11), Godot's side: an exported stack played by the steps of
## tests/data/dialogue/steps.txt, as tests/DialogueExportCheck.java plays the stack in HyperZebra:
##   godot --headless --fixed-fps 60 --path <project> --script dialogue.gd -- steps:<steps.txt> [timeout:120]
## It prints a line for each look and show ("<line of the steps> SHOW | <case>: <expression> | <value>"), then END:
## DialogueExportCheck compare tells what differs.

var _args := {}
var _case := ""


func _init() -> void:
	for a in OS.get_cmdline_user_args():
		var i := a.find(":")
		if i > 0:
			_args[a.substr(0, i)] = a.substr(i + 1)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	var last := Time.get_ticks_msec() + int(float(_args.get("timeout", "600")) * 1000)
	process_frame.connect(func() -> void:
		if Time.get_ticks_msec() > last:
			print("TIMEOUT")
			quit(3))
	var hz = root.get_node_or_null("HZ")
	if hz == null:
		print("NO RUNTIME")
		quit(2)
		return
	TranslationServer.set_locale("en")
	hz.set_language("en")
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	# (without a screen the window is 64 pixels wide: the pointer's places are the card's)
	root.size = Vector2i(root.content_scale_size)
	await _ticks(hz, 5)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	# (the marks of what was read are HyperZebra's: DialogueExportCheck prints)
	var D = load("res://addons/hyperzebra/runtime/hz_dialogue.gd")
	for s in ["", "Guard:Halt!", "門番:止まれ。{1}か。\n何かが来る。", "😀"]:
		print("PRINT ", D.print_of(s))
	# (the errors go to errorDialog: the stack's script keeps the last one)
	hz.keep_error_lock = true
	hz.props.lockerrordialogs = true
	var at := 0
	for line in FileAccess.get_file_as_string(str(_args.steps)).split("\n"):
		at += 1
		var l: String = line.strip_edges()
		if l == "" or l.begins_with("#"):
			continue
		var verb := l.get_slice(" ", 0)
		var rest := l.substr(verb.length() + 1).strip_edges()
		match verb:
			"card":
				await hz.talk.run(M.new(&"", [], hz.this_card, hz.this_card), "go card \"" + rest + "\"", {})
				await _ticks(hz, 2)
			"case":
				_case = rest
				await _send(hz, "clean")
				await _ticks(hz, 2)
			"send":
				await _send(hz, rest)
				await _ticks(hz, 2)
			"do":
				hz.set_global(&"gline", rest)
				await _send(hz, "runLine")
				await _ticks(hz, 2)
			"ticks":
				await _ticks(hz, int(rest))
			"out":
				for f in [_part(hz, "Text"), _part(hz, "F")]:
					if f != null:
						for k in 600:
							if f.revealing():
								await _ticks(hz, 1)
				await _ticks(hz, 6)
			"ok":
				await _key(hz, "space", true)
				await _key(hz, "space", false)
			"key":
				await _key(hz, rest, true)
				await _key(hz, rest, false)
			"hold":
				await _key(hz, rest, true)
			"release":
				await _key(hz, rest, false)
			"click":
				var p = _part(hz, rest)
				var xy := rest.split(",")
				var to: Vector2 = p.position + p.size / 2 if p != null else Vector2(float(xy[0]), float(xy[1]))
				to = hz.stack.get_global_transform_with_canvas() * to
				_pointer(to)
				_button(to, true)
				await _ticks(hz, 2)
				_button(to, false)
				await _ticks(hz, 4)
			"look":
				await _send(hz, "look")
				print("%d SHOW | %s: look | %s" % [at, _case, hz.str_of(hz.global(&"gout")).replace("\n", " / ")])
			"show":
				hz.set_global(&"gexpr", rest)
				await _send(hz, "tell")
				print("%d SHOW | %s: %s | %s" % [at, _case, rest, hz.str_of(hz.global(&"gout")).replace("\n", " / ")])
	print("END")
	quit()


## A button or field of that name on the card shown
func _part(hz, named: String) -> Control:
	for p in hz.this_card.get_children():
		# (a part of the runtime's by what it has: this script is read before the runtime is there)
		if "hz_style" in p and p.hz_name == named:
			return p
	return null


func _event(e: InputEvent) -> void:
	Input.parse_input_event(e)
	Input.flush_buffered_events()


func _pointer(to: Vector2) -> void:
	var mv := InputEventMouseMotion.new()
	mv.position = to
	mv.global_position = to
	_event(mv)


func _button(to: Vector2, down: bool) -> void:
	var e := InputEventMouseButton.new()
	e.button_index = MOUSE_BUTTON_LEFT
	e.pressed = down
	e.position = to
	e.global_position = to
	_event(e)


func _key(hz, named: String, down: bool) -> void:
	var e := InputEventKey.new()
	e.keycode = OS.find_keycode_from_string(named)
	e.physical_keycode = e.keycode
	e.unicode = 32 if named == "space" else (named.unicode_at(0) if named.length() == 1 else 0)
	e.pressed = down
	_event(e)
	await _ticks(hz, 3)


## A handler sent to the card shown, until it has ended
func _send(hz, handler: String) -> void:
	await _quiet(hz)
	hz._busy += 1
	await hz._system(hz.this_card, StringName(handler))
	hz._busy -= 1
	hz._settle()


func _ticks(hz, n: int) -> void:
	for i in n:
		await physics_frame
		await process_frame
	await _quiet(hz)


## Until no handler runs and nothing waits in the runtime's queue
func _quiet(hz) -> void:
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame
