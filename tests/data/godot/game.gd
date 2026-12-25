extends SceneTree
## The G3 replay check (GODOT-INTEROP-SPEC-ja.md §15 G3): an exported game stack played tick by tick with a fixed input and
## randomSeed, as tests/GameReplayCheck.java plays it in HyperZebra:
##   godot --headless --path <project> --script game.gd -- seed:42 ticks:1800 card:Sprite Shooter away:Speed [input:runner]
##     [score:Coins lives:Lives]
## It goes to the card "away", sets the randomSeed, comes back to "card" (its openCard starts the game), then steps the
## game loop with the input of each tick (GameReplayCheck.keys) and prints a line a tick ("T <tick> <sprites> <sum x>
## <sum y> <particles>"), then "END <ticks> <score> <lives>" and the frames a second it ran at ("FPS …", the loop and drawing).
## dump:a,b also prints each sprite of those ticks ("S <tick> <id> <name> <x> <y> <group>").

var _args := {}
## The keys held now (the input source gives them), changed as GameReplayCheck's key events change them
var _held := "0".repeat(49)


func _init() -> void:
	for a in OS.get_cmdline_user_args():
		var i := a.find(":")
		if i > 0:
			_args[a.substr(0, i)] = a.substr(i + 1)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


## The keys of a tick, as GameReplayCheck.keys gives them: from tick 30 on. "shooter": Space held, left and right in turns
## of 50 ticks; "runner": right held 200 ticks of every 240, then left 30, then none; Space down 12 ticks of every 45
static func keys(t: int, input: String) -> String:
	var bits := "0".repeat(49)
	if t < 30:
		return bits
	if input == "runner":
		var p := (t - 30) % 240
		if p >= 200 and p < 230:
			bits[0] = "1"
		elif p < 200:
			bits[2] = "1"
		if (t - 30) % 45 < 12:
			bits[12] = "1"
		return bits
	var left := ((t - 30) / 50) % 2 == 0
	bits[0 if left else 2] = "1"
	bits[12] = "1"
	return bits


func _start() -> void:
	# (a runtime that does not load, or a game that hangs, ends the run all the same)
	create_timer(float(_args.get("timeout", "300"))).timeout.connect(func(): print("TIMEOUT"); quit(3))
	var hz = root.get_node_or_null("HZ")
	if hz == null:
		print("NO RUNTIME")
		quit(2)
		return
	root.size = Vector2i(ProjectSettings.get_setting("display/window/size/viewport_width"),
		ProjectSettings.get_setting("display/window/size/viewport_height"))
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	await _idle(hz)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	var ticks := int(_args.get("ticks", "1800"))
	var game = hz.game
	game.manual = true
	game.input_source = func() -> Dictionary: return {"keys": _held, "mouse": false}
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("away", "Speed")) + "\"", {})
	await _idle(hz)
	await hz.talk.run(M.new(), "set the randomSeed to " + str(_args.get("seed", "42")), {})
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("card", "Sprite Shooter")) + "\"", {})
	await _idle(hz)
	var started := Time.get_ticks_usec()
	var ran := 0
	while game.frames < ticks:
		var before: int = game.frames
		# (the key events of the tick in GameReplayCheck's order, left, right, Space: a key going down notes the keys held
		# then, as the player's key listener does, so a key let go in the same moment still reads as held at the tick)
		var want := keys(game.frames + 1, str(_args.get("input", "shooter")))
		for k in [0, 2, 12]:
			if want[k] != _held[k]:
				_held[k] = want[k]
				if want[k] == "1":
					game.note_keys()
		await game.step(1)
		while hz._busy > 0 or not hz._queue.is_empty():
			await process_frame
		if game.frames == before:
			break
		ran += 1
		var n := 0
		var sx := 0.0
		var sy := 0.0
		for sp in game.shown(hz.this_card):
			n += 1
			sx += sp.x
			sy += sp.y
		print("T %d %d %.3f %.3f %d" % [game.frames, n, sx, sy, game.particles(hz.this_card)])
		# (dump:a,b: each sprite of those ticks, "S <tick> <id> <name> <x> <y>", as GameReplayCheck prints them)
		if ("," + str(_args.get("dump", "")) + ",").contains("," + str(game.frames) + ","):
			for sp in game.shown(hz.this_card):
				print("S %d %d %s %.3f %.3f %s" % [game.frames, sp.hz_id, sp.hz_name if sp.hz_name != "" else "-", sp.x, sp.y, sp.property("group")])
		if ran % 60 == 0:
			# (a frame drawn now and then, as the game shows them)
			await process_frame
	var secs := (Time.get_ticks_usec() - started) / 1e6
	game.paused = true
	var score := await _field(hz, M, str(_args.get("score", "Score")))
	var lives := await _field(hz, M, str(_args.get("lives", "Lives")))
	print("END %d %s %s" % [game.frames, score, lives])
	print("FPS %.1f ticks a second (%d ticks in %.2f s, headless)" % [ran / maxf(secs, 1e-6), ran, secs])
	quit()


## A card field's text, as the message box puts it (GameReplayCheck.fn)
func _field(hz, M, nm: String) -> String:
	await hz.talk.run(M.new(), "put card field \"" + nm + "\"", {})
	return hz.message_text()


## A few frames, then until no handler runs and nothing waits in the runtime's queue
func _idle(hz) -> void:
	for i in 5:
		await process_frame
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame
