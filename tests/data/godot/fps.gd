extends SceneTree
## Frames a second of an exported game stack with its drawing (GODOT-INTEROP-SPEC-ja.md §15 G3: a game runs at 60 frames a
## second in Godot). Not headless: the game runs in a window as a player sees it, its loop driven by the runtime, with the
## input of game.gd (input:shooter or runner) so that it plays:
##   godot --path <project> --script fps.gd -- card:<card> away:<card> seconds:10 [input:runner] [seed:42] [shot:<file.png>] [pad:on]
## Run with vsync off (tools/godot/fps.sh) the frames a second say how fast it can draw; the game ticks a second stay at its
## stepRate. It prints "FPS <frames a second> TICKS <game ticks a second> WORST <slowest frame, ms> P99 <ms>".

const Game := preload("game.gd")

var _args := {}
var _held := "0".repeat(49)


func _init() -> void:
	for a in OS.get_cmdline_user_args():
		var i := a.find(":")
		if i > 0:
			_args[a.substr(0, i)] = a.substr(i + 1)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	create_timer(float(_args.get("timeout", "120"))).timeout.connect(func(): print("TIMEOUT"); quit(3))
	var hz = root.get_node_or_null("HZ")
	if hz == null:
		print("NO RUNTIME")
		quit(2)
		return
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	await _idle(hz)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	var game = hz.game
	# (pad:on: the touch controls shown without a touch screen)
	hz.touch.forced = str(_args.get("pad", "")) == "on"
	var input := str(_args.get("input", "shooter"))
	game.input_source = func() -> Dictionary: return {"keys": _held, "mouse": false}
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("away", "Speed")) + "\"", {})
	await _idle(hz)
	await hz.talk.run(M.new(), "set the randomSeed to " + str(_args.get("seed", "42")), {})
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("card", "Sprite Shooter")) + "\"", {})
	await _idle(hz)
	# (a second to settle: the first frames make the pictures and shaders)
	var settle := Time.get_ticks_usec()
	while Time.get_ticks_usec() - settle < 1000000:
		_keys(game, input)
		await process_frame
	var seconds := float(_args.get("seconds", "10"))
	var start := Time.get_ticks_usec()
	var ticks0: int = game.frames
	var frames := 0
	var times: Array = []
	var last := start
	while Time.get_ticks_usec() - start < seconds * 1e6:
		_keys(game, input)
		await process_frame
		var now := Time.get_ticks_usec()
		times.append((now - last) / 1000.0)
		last = now
		frames += 1
	var secs := (Time.get_ticks_usec() - start) / 1e6
	if _args.has("shot"):
		# (shot:<file.png>: the window's last frame)
		root.get_texture().get_image().save_png(str(_args.shot))
	times.sort()
	print("FPS %.1f TICKS %.1f WORST %.1f P99 %.1f (%d frames, %d sprites at the end)" % [frames / secs, (game.frames - ticks0) / secs,
		times[times.size() - 1], times[int(times.size() * 0.99)], frames, game.shown(hz.this_card).size()])
	quit()


## The keys of the next tick (game.gd's), a key going down noting the keys held then
func _keys(game, input: String) -> void:
	var want := Game.keys(game.frames + 1, input)
	for k in [0, 2, 12]:
		if want[k] != _held[k]:
			_held[k] = want[k]
			if want[k] == "1":
				game.note_keys()


func _idle(hz) -> void:
	for i in 5:
		await process_frame
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame
