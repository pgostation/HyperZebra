extends SceneTree
## GodotInteropTest's timeline checks: runs the steps TimelineDump planned (one a line in the file given) on an exported
## project and prints what the timelines and card animations give the parts, 3D nodes and card, as TimelineDump prints them
## from HyperZebra's player:
##   godot --headless --path <project> --script timeline.gd -- <steps file>
## go:<card id>, msg:<line> (run as the message box runs it), eval:<expression> ("VAL <value>"), wait:<ms> (the
## timelines' clock on by that much, frame by frame), dump:<label>. Then
## "TIMELINE done". The project's files are not changed.

var _hz


func _init() -> void:
	# (the autoload HZ is there from the first frame on: before it, the runtime's scripts cannot be compiled)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	_hz = root.get_node("HZ")
	root.size = Vector2i(ProjectSettings.get_setting("display/window/size/viewport_width"),
		ProjectSettings.get_setting("display/window/size/viewport_height"))
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	# (a few frames, as HyperZebra's player turns a few times after opening the stack: the card's first idle)
	for i in 4:
		await process_frame
	await _idle()
	var file := OS.get_cmdline_user_args()[0]
	var out := PackedStringArray()
	for step in FileAccess.get_file_as_string(file).split("\n"):
		if step.strip_edges() == "":
			continue
		var kind := step.get_slice(":", 0)
		var what := step.substr(kind.length() + 1)
		match kind:
			"go":
				await _line("go to card id " + what)
				# (a few frames: the card's idle starts what starts at idle)
				for i in 4:
					await process_frame
				await _idle()
			"msg":
				await _line(what)
			"eval":
				await _line("put " + what)
				out.append("VAL " + str(_hz.message_text()))
			"dump":
				_dump(out, what)
			"wait":
				# (the timelines' clock on by this many ms, a frame a sixtieth of a second: from here on it moves only so)
				var tl = _hz.timelines
				if tl.clock_us < 0:
					tl.clock_us = Time.get_ticks_usec()
				var end: int = tl.clock_us + int(what) * 1000
				while tl.clock_us < end:
					tl.clock_us = mini(end, tl.clock_us + 16667)
					await process_frame
				for i in 4:
					await process_frame
				await _idle()
	print("\n".join(out))
	print("TIMELINE done")
	quit()


func _line(line: String) -> void:
	await _hz.talk.run(load("res://addons/hyperzebra/runtime/hz_message.gd").new(), line, {})
	await _idle()


func _idle() -> void:
	while _hz._busy > 0 or not _hz._queue.is_empty():
		await process_frame


static func _f(v: float) -> String:
	return "%.3f" % v


## A node's display effects as drawn now (its own with what a timeline gives them), as TimelineDump.effects writes them
func _effects(n: Object) -> String:
	var fx = _hz.drawn_effects
	var own: Dictionary = fx.own_of(n)
	if own.is_empty() or own.has("error"):
		return "@" + _f(100.0)
	var made = fx.animated(own, fx.values_of(n))
	var use: Dictionary = made if made != null else own
	return str(use.text).replace("\n", "\\n") + "@" + _f(float(use.strength))


func _dump(out: PackedStringArray, label: String) -> void:
	out.append("DUMP " + label)
	# (no class of the runtime named here: this script is compiled before the autoload is there)
	var tl = _hz.timelines
	var lines := []
	var owners := []
	if _hz.background_of() != null:
		owners.append(_hz.background_of())
	owners.append(_hz.this_card)
	for o in owners:
		for p in o.get_children():
			if not (p is Control) or not ("hz_pose" in p):
				continue
			var key: String = tl._target_key(p)
			var t: Transform2D = p.get_transform()
			var s: String = "P " + key
			for c in [Vector2.ZERO, Vector2(p.size.x, 0), p.size, Vector2(0, p.size.y)]:
				var q: Vector2 = t * c
				s += " " + _f(q.x) + "," + _f(q.y)
			var pose = p.hz_pose
			var colour := func(k: String) -> String:
				return "-1" if pose == null or pose.get(k) == null else str(int(pose[k][0]))
			s += " a=" + _f(1.0 if pose == null else pose.alpha) + " v=" + ("1" if p.visible else "0") + " f=" + colour.call("fill") \
				+ " s=" + colour.call("stroke") + " t=" + colour.call("text") + " i=" \
				+ ("none" if pose == null or pose.get("icon") == null else str(int(pose.icon[0]))) \
				+ " e=" + _effects(p)
			lines.append(s)
	# (the panels: shown or not, and their effects as drawn now)
	for o in owners:
		for pn in _hz.panels_of(o):
			lines.append("G " + str(0 if o == _hz.this_card else int(o.hz_id)) + "|panel|" + str(int(pn.hz_id)) + " v=" \
				+ ("1" if pn.visible else "0") + " e=" + _effects(pn))
	lines.append("C e=" + _effects(_hz.this_card))
	lines.sort()
	out.append_array(PackedStringArray(lines))
	var card: int = tl._card_id()
	var values := []
	var targets := {}
	var defs: Array = tl.data.get("stack", []) + tl._shows_of(card)
	for d in defs:
		for mo in d.get("motions", []):
			var type: String = str(mo.target[1])
			if type == "node3d" or type == "card":
				targets[mo.key] = true
	for key in targets:
		var v = tl._show_values(card, key, tl.now_us())
		if v == null:
			continue
		for prop in v:
			var x: Array = v[prop]
			values.append("N " + key + " " + prop + " " + _f(x[0]) + "," + _f(x[1]) + "," + _f(x[2]))
	# (the 3D models' expressions: the names and weights now, and the morph weights on their shape keys)
	var ex = load("res://addons/hyperzebra/runtime/hz_expressions3d.gd")
	if _hz.view3d != null:
		for n in _hz.view3d.shown_nodes():
			var names = n.expression_names()
			if names == null:
				continue
			n.apply_expression()
			var face: Dictionary = ex.current(n, names)
			var ks: Array = face.keys()
			ks.sort()
			var s := "X " + str(int(n.hz_id))
			for k in ks:
				s += " " + k + "=" + _f(face[k])
			s += " W"
			if n.figure() != null:
				var body: MeshInstance3D = n._visual.get_node_or_null("Skeleton3D/Body") if n._visual != null else null
				for i in names.size():
					s += " 0:" + str(i) + "=" + _f(body.get_blend_shape_value(i) if body != null else -1.0)
				# (a person's finger bones as they are turned now, w ≥ 0)
				# (untyped: the add-on's classes are not known when this script is compiled)
				var fig = n.figure().rig
				var sk: Skeleton3D = n._visual.get_node_or_null("Skeleton3D") if n._visual != null else null
				if not fig.hand_poses.is_empty() and sk != null:
					s += " H"
					var rx := RegEx.create_from_string("(Thumb|Index|Middle|Ring|Little)")
					for b in fig.rig.size():
						if rx.search(fig.rig.names[b]) == null or b >= sk.get_bone_count():
							continue
						var q := sk.get_bone_pose_rotation(b)
						var g := -1.0 if q.w < 0 else 1.0
						s += " %s=%s,%s,%s,%s" % [fig.rig.names[b], _f(g * q.x), _f(g * q.y), _f(g * q.z), _f(g * q.w)]
			else:
				var m: Dictionary = n.model_file()
				var nodes: Array = m.rest.keys()
				nodes.sort()
				for g in nodes:
					var mi: MeshInstance3D = n._visual.get_node_or_null(m.morph_nodes[g].path) if n._visual != null and m.morph_nodes.has(g) else null
					for i in (m.rest[g] as PackedFloat32Array).size():
						s += " " + str(g) + ":" + str(i) + "=" + _f(mi.get_blend_shape_value(i) if mi != null else -1.0)
			values.append(s)
	values.sort()
	out.append_array(PackedStringArray(values))
