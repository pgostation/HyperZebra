extends SceneTree
## GodotInteropTest: opens an exported project's stack and plays clicks and keys as a player would, through Input:
##   godot --headless --path <project> --script drive.gd -- click:Next key:right click:Home msg:emitterChecks
## (held: where 3D nodes are drawn;
## msg: a line run as the message box runs it; wait:<seconds> lets real time pass; icon:<button> prints the icon it
## shows, sound the sound play gave last and its pitch, playing what plays now)
## Each step waits until no handler runs. What the scripts put into the message box is printed (the runtime does that
## when there is no window), then "DRIVE done". The project's files are not changed.

var _steps: Array = []
## where each finger is (touch:, drag:)
var _down := {}


func _init() -> void:
	_steps = OS.get_cmdline_user_args()
	# (the autoload HZ is there from the first frame on: before it, the runtime's scripts cannot be compiled)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	var hz = root.get_node("HZ")
	# (no window: the root is 64×64, stretched to the card; at the card's size the clicks land on the parts)
	root.size = Vector2i(ProjectSettings.get_setting("display/window/size/viewport_width"),
		ProjectSettings.get_setting("display/window/size/viewport_height"))
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	await _idle(hz)
	for s in _steps:
		var kind: String = s.get_slice(":", 0)
		var what: String = s.get_slice(":", 1)
		if kind == "msg":
			await hz.talk.run(load("res://addons/hyperzebra/runtime/hz_message.gd").new(), s.substr(4), {})
		elif kind == "touch" or kind == "drag" or kind == "lift":
			# (a finger: touch:<index>,<h>,<v> on the card, drag: to there, lift:<index>)
			var w := what.split(",")
			var at := Vector2(float(w[1]), float(w[2])) if w.size() >= 3 else Vector2.ZERO
			var e: InputEvent
			if kind == "drag":
				e = InputEventScreenDrag.new()
				e.index = int(w[0])
				e.position = at
				_down[int(w[0])] = at
			else:
				e = InputEventScreenTouch.new()
				e.index = int(w[0])
				e.pressed = kind == "touch"
				e.position = _down.get(int(w[0]), at) if kind == "lift" else at
				_down[int(w[0])] = at
			_send(e)
		elif kind == "wait":
			# (real time passing, wait:<seconds>: messages sent in a time arrive meanwhile)
			var until := Time.get_ticks_msec() + int(float(what) * 1000)
			while Time.get_ticks_msec() < until:
				await process_frame
		elif kind == "pad":
			# (the touch controls shown without a touch screen)
			hz.touch.forced = what == "on"
		elif kind == "locale":
			# (the language the stack's own translations are drawn in: Godot's locale)
			TranslationServer.set_locale(what)
		elif kind == "held":
			# (where 3D nodes are drawn, held:<name>,<name>: "HELD x,y,z x,y,z", from the tree itself, not asked of the runtime)
			var said := PackedStringArray()
			for nm in what.split(","):
				var at: Vector3 = hz.view3d.shown_nodes().filter(func(n): return n.hz_name == nm)[0].global_transform.origin
				said.append("%.4f,%.4f,%.4f" % [at.x, at.y, at.z])
			print("HELD ", " ".join(said))
		elif kind == "shown":
			# (what a button or field of that name shows: "SHOWN <text>", its returns as |)
			var part = _find(hz.this_card, what)
			var shown := "?"
			if part != null and part.get("contents") != null:
				shown = hz.shown_name(part.hz_name)
			elif part != null and part.get("lock_text") != null:
				shown = part._label.text if part._label != null else part._edit.text
			print("SHOWN ", shown.replace("\n", "|"))
		elif kind == "icon":
			# (the icon a button of that name shows: "ICON <id> <the texture's file> <width>x<height>", none: "-")
			var part = _find(hz.this_card, what)
			var tex: Texture2D = part.shown_icon() if part != null and part.has_method("shown_icon") else null
			print("ICON ", part.icon_id if part != null and part.get("icon_id") != null else "?", " ",
				tex.resource_path if tex != null else "-", " ", "%dx%d" % [tex.get_width(), tex.get_height()] if tex != null else "-")
		elif kind == "sound":
			# (the sound the stack's play last gave the player: "SOUND <file> <seconds> <pitch>", none: "-")
			# (a short one has ended by now, its player gone: what it was given)
			var v = hz.channels.last
			var st: AudioStream = v.stream if v != null else null
			var pitch: float = v.notes[v.note].pitch if v != null and v.with_notes and v.note >= 0 else 1.0
			print("SOUND ", st.resource_path if st != null else "-", " ", "%.3f" % st.get_length() if st != null else "-", " ", "%.4f" % pitch)
		elif kind == "playing":
			# (what plays now, play's sound and the one looping beside it, each with its volume 0-100:
			# "PLAYING <seconds>@<volume> loop <seconds>@<volume>", "-" for one that is quiet)
			var both: Array = []
			var c = hz.channels.current()
			hz.channels._drop()
			for v in [null if c.line.is_empty() else c.line[0], c.loop]:
				both.append("%.3f@%d" % [v.player.stream.get_length(), roundi(db_to_linear(v.player.volume_db) * 100)] if v != null and v.player.playing else "-")
			print("PLAYING ", both[0], " loop ", both[1])
		elif kind == "click":
			var part = _find(hz.this_card, what)
			if part == null:
				print("DRIVE no part ", what)
				continue
			var at: Vector2 = (part as Control).get_global_rect().get_center()
			_mouse(at, true)
			await process_frame
			_mouse(at, false)
		elif kind == "key":
			var k := InputEventKey.new()
			k.keycode = {"right": KEY_RIGHT, "left": KEY_LEFT, "up": KEY_UP, "down": KEY_DOWN, "tab": KEY_TAB,
				"return": KEY_ENTER}.get(what, KEY_RIGHT)
			if what.length() == 1:
				# (a letter or digit, typed: key:w)
				k.keycode = OS.find_keycode_from_string(what.to_upper())
				k.unicode = what.unicode_at(0)
			k.pressed = true
			_send(k)
			await process_frame
			var up := k.duplicate() as InputEventKey
			up.pressed = false
			_send(up)
		await _idle(hz)
	print("DRIVE done")
	quit()


func _mouse(at: Vector2, pressed: bool) -> void:
	var mv := InputEventMouseMotion.new()
	mv.position = at
	mv.global_position = at
	_send(mv)
	var e := InputEventMouseButton.new()
	e.button_index = MOUSE_BUTTON_LEFT
	e.pressed = pressed
	e.position = at
	e.global_position = at
	_send(e)


## Through Input, as the OS's events come (it keeps the buttons held, which a release needs to reach the part)
func _send(e: InputEvent) -> void:
	Input.parse_input_event(e)
	Input.flush_buffered_events()


## A few frames, then until no handler runs and nothing waits in the runtime's queue
func _idle(hz) -> void:
	for i in 10:
		await process_frame
	while hz._busy > 0 or not hz._queue.is_empty():
		await process_frame
	for i in 5:
		await process_frame


## A button or field (a node of the runtime's parts: it has hz_style) of that name, in the card shown or its background
func _find(n: Node, name: String) -> Node:
	if n == null:
		return null
	for k in n.get_children():
		if k.get("hz_id") != null and k.get("hz_style") != null and k.get("hz_name") == name:
			return k
		var f = _find(k, name)
		if f != null:
			return f
	return null
