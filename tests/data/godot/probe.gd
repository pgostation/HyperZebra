extends SceneTree
## Runs the HyperTalk Probe (tools/probestack) exported for Godot, as tools/probestack/ProbeRun does in HyperZebra:
##   godot --headless --path <project> --script probe.gd -- <log file> [part of a group's name…]
## On the Probe card: probeHeader, then for every "T:" button "@@ <name>" into the log, runGroup to the button, back to
## the Probe card, flushLog; at the end probeFooter. The global gProbeLog is written to the log file (lines with LF).
## Without names every group runs. The log is written after every group (a run stopped later keeps what came before);
## a group still running after 30 s is left ("PROBE stuck <name>") and the next one starts. The project's files are not
## changed.

var _args: Array = []


func _init() -> void:
	_args = OS.get_cmdline_user_args()
	# (the autoload HZ is there from the first frame on: before it, the runtime's scripts cannot be compiled)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	var hz = root.get_node("HZ")
	# (as ProbeRun: errors go to errorDialog and lockErrorDialogs stays set when the handlers end)
	hz.keep_error_lock = true
	# (the language HyperZebra ran the Probe in: godot.sh passes it, ja unless told otherwise)
	var lang := OS.get_environment("HZ_PROBE_LANG")
	hz.set_language(lang if lang != "" else "ja")
	hz.props.lockerrordialogs = true
	var out: String = _args[0] if _args.size() > 0 else "user://probe.log"
	var only: Array = _args.slice(1)
	var msg_class = load("res://addons/hyperzebra/runtime/hz_message.gd")
	root.size = Vector2i(ProjectSettings.get_setting("display/window/size/viewport_width"),
		ProjectSettings.get_setting("display/window/size/viewport_height"))
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	await _idle(hz)
	var probe = hz.this_card
	var probe_ref: Dictionary = {"card": probe.hz_id}
	await _run(hz, probe, "probeHeader", [], "header")
	var groups: Array = []
	for b in probe.get_children():
		if b.get("hz_id") != null and b.get("hz_style") != null and str(b.get("hz_name")).begins_with("T:"):
			groups.append(b)
	var n := 0
	for b in groups:
		var name: String = b.hz_name
		if not only.is_empty() and not only.any(func(o: String) -> bool: return name.containsn(o)):
			continue
		n += 1
		if hz.this_card != probe:
			await hz.go(msg_class.new(), probe_ref)
			await _idle(hz)
		var started := Time.get_ticks_msec()
		await _run(hz, probe, "logLine", ["@@ " + name], name)
		await _run(hz, b, "runGroup", [], name)
		if hz.this_card != probe:
			await hz.go(msg_class.new(), probe_ref)
			await _idle(hz)
		await _run(hz, probe, "flushLog", [], name)
		var took := Time.get_ticks_msec() - started
		if took > 2000:
			printerr("PROBE slow group ", name, " ", took, " ms")
		_write(hz, out)
	await _run(hz, probe, "probeFooter", [], "footer")
	var length := _write(hz, out)
	print("PROBE done: %d groups, %d characters into %s" % [n, length, out])
	quit()


## A message sent to an object, until its handlers end, or 30 s (then left running: the next one starts)
func _run(hz, target: Object, message: String, args: Array, group: String) -> void:
	var done := [false]
	var go := func() -> void:
		await hz.send(load("res://addons/hyperzebra/runtime/hz_message.gd").new(), target, message, args if not args.is_empty() else null)
		done[0] = true
	go.call()
	var until := Time.get_ticks_msec() + 30000
	while not done[0] and Time.get_ticks_msec() < until:
		await process_frame
	if not done[0]:
		printerr("PROBE stuck ", group, " (", message, ")")
		hz._busy = 0
		hz._queue.clear()
	await _idle(hz)
	# (the handlers have ended, as at HyperCard's idle)
	hz.idle_reset()


func _write(hz, out: String) -> int:
	var log_text: String = hz.str_of(hz.global(&"gprobelog"))
	var f := FileAccess.open(out, FileAccess.WRITE)
	f.store_string(log_text.replace("\r", "\n"))
	f.close()
	return log_text.length()


## A few frames, then until no handler runs and nothing waits in the runtime's queue
func _idle(hz) -> void:
	for i in 2:
		await process_frame
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame
