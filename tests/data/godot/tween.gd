extends SceneTree
## The tween checks of the export (TWEEN-SPEC-ja.md §14), Godot's side: an exported stack played by the steps of
## tests/data/tween/steps.txt, as tests/TweenExportCheck.java plays the stack in HyperZebra:
##   godot --headless --fixed-fps 60 --path <project> --script tween.gd -- steps:<steps.txt> [timeout:120]
## It prints a line for each show and near ("<line of the steps> SHOW | <case>: <expression> | <value>") and each curve at 41
## places of its time, then END: TweenExportCheck compare tells what differs. (--fixed-fps: each frame is a 60th of a second
## of the game's clock however fast it goes.)

var _args := {}
var _case := ""


func _init() -> void:
	for a in OS.get_cmdline_user_args():
		var i := a.find(":")
		if i > 0:
			_args[a.substr(0, i)] = a.substr(i + 1)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	# (by the real clock: the frames go faster)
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
	await _idle(hz)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	var tweens = load("res://addons/hyperzebra/runtime/hz_tweens.gd")
	for word in ["linear", "ease", "easeIn", "easeOut", "overshoot", "bounce", "elastic"]:
		for k in 41:
			print("CURVE NEAR 0.000001 | %s %d | %.9f" % [word, k, tweens.curve(tweens.CURVES[word.to_lower()], k / 40.0)])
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
				await _quiet(hz)
			"case":
				_case = rest
				await _send(hz, "clean")
				if rest != "clean":
					await _send(hz, "putBack")
					await _send(hz, rest)
			"send":
				await _send(hz, rest)
			"do":
				hz.set_global(&"gline", rest)
				await _send(hz, "runLine")
				# (an error's errorDialog comes a frame after)
				await process_frame
				await _quiet(hz)
			"ticks":
				for i in int(rest):
					await physics_frame
				await _quiet(hz)
			"real":
				# (the 3D particles and the sounds go by the real clock)
				var until := Time.get_ticks_msec() + int(float(rest) * 1000)
				while Time.get_ticks_msec() < until:
					OS.delay_msec(4)
					await physics_frame
				await _quiet(hz)
			"show", "near":
				var by := rest.get_slice(" ", 0) if verb == "near" else ""
				var e := rest.substr(by.length() + 1) if by != "" else rest
				hz.set_global(&"gexpr", e)
				await _send(hz, "tell")
				print("%d %s | %s: %s | %s" % [at, "SHOW" if by == "" else "NEAR " + by, _case, e, hz.str_of(hz.global(&"gout")).replace("\n", " / ")])
	print("END")
	quit()


## A handler sent to the card shown, until it has ended
func _send(hz, handler: String) -> void:
	await _quiet(hz)
	hz._busy += 1
	await hz._system(hz.this_card, StringName(handler))
	hz._busy -= 1
	hz._settle()


## Until no handler runs and nothing waits in the runtime's queue
func _quiet(hz) -> void:
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame


func _idle(hz) -> void:
	for i in 5:
		await process_frame
	await _quiet(hz)
