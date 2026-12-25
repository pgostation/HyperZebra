extends Node
## The G3 Web check (GODOT-INTEROP-SPEC-ja.md §15 G3, tools/godot/web-fps.sh): fps.gd as an autoload of a copy of the
## exported project, for the browser, where --script cannot run. The page's query names what to play, as fps.gd's arguments do:
##   index.html?card=<card>&away=<card>&input=shooter|runner&seconds=10&seed=42
## It plays with game.gd's input, then puts "FPS <frames a second> TICKS <game ticks a second> WORST <ms> P99 <ms> …" in the
## console, in window.hzFps and in the page's title. Not part of HyperZebra's runtime: only the check's copy has it.

const Game := preload("res://hzcheck/game.gd")

var _args := {}
var _held := "0".repeat(49)


func _ready() -> void:
	var q = JavaScriptBridge.eval("location.search", true) if OS.has_feature("web") else ""
	for part in str(q).trim_prefix("?").split("&", false):
		var i := part.find("=")
		if i > 0:
			_args[part.substr(0, i)] = part.substr(i + 1).replace("+", " ").uri_decode()
	_run.call_deferred()


func _run() -> void:
	var hz = get_node_or_null("/root/HZ")
	if hz == null:
		_say("NO RUNTIME")
		return
	await _idle(hz)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	var game = hz.game
	var input := str(_args.get("input", "shooter"))
	game.input_source = func() -> Dictionary: return {"keys": _held, "mouse": false}
	print("HZCheck: started")
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("away", "Speed")) + "\"", {})
	await _idle(hz)
	await hz.talk.run(M.new(), "set the randomSeed to " + str(_args.get("seed", "42")), {})
	await hz.talk.run(M.new(), "go card \"" + str(_args.get("card", "Sprite Shooter")) + "\"", {})
	await _idle(hz)
	print("HZCheck: on the card, ticks %d" % game.frames)
	var settle := Time.get_ticks_usec()
	while Time.get_ticks_usec() - settle < 2000000:
		_keys(game, input)
		await get_tree().process_frame
	var seconds := float(_args.get("seconds", "10"))
	var start := Time.get_ticks_usec()
	var ticks0: int = game.frames
	var frames := 0
	var times: Array = []
	var last := start
	while Time.get_ticks_usec() - start < seconds * 1e6:
		_keys(game, input)
		await get_tree().process_frame
		var now := Time.get_ticks_usec()
		times.append((now - last) / 1000.0)
		if int((now - start) / 1e6) != int((last - start) / 1e6):
			print("HZCheck: %d s, %d frames, %d ticks, %d sprites" % [int((now - start) / 1e6), frames, game.frames - ticks0, game.shown(hz.this_card).size()])
		last = now
		frames += 1
	var secs := (Time.get_ticks_usec() - start) / 1e6
	times.sort()
	_say("FPS %.1f TICKS %.1f WORST %.1f P99 %.1f (%d frames, %d sprites at the end, card %s)" % [frames / secs,
		(game.frames - ticks0) / secs, times[times.size() - 1], times[int(times.size() * 0.99)], frames,
		game.shown(hz.this_card).size(), str(_args.get("card", "Sprite Shooter"))]
		+ " [%s / %s, %dx%d]" % [RenderingServer.get_video_adapter_vendor(), RenderingServer.get_video_adapter_name(),
		get_window().size.x, get_window().size.y])


func _say(text: String) -> void:
	print(text)
	if OS.has_feature("web"):
		JavaScriptBridge.eval("window.hzFps = " + JSON.stringify(text) + "; document.title = window.hzFps;", true)


func _keys(game, input: String) -> void:
	var want := Game.keys(game.frames + 1, input)
	for k in [0, 2, 12]:
		if want[k] != _held[k]:
			_held[k] = want[k]
			if want[k] == "1":
				game.note_keys()


func _idle(hz) -> void:
	for i in 5:
		await get_tree().process_frame
	while hz._busy > 0 or not hz._queue.is_empty():
		await get_tree().process_frame
