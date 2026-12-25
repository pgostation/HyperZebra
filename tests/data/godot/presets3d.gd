extends SceneTree
## The 3D presets as the Godot runtime makes them (GodotInteropTest.presets, GODOT-INTEROP-SPEC-ja.md §17 「残りのプリセット
## 32 種」): each recipe line of a file made by HZPresets3D and written as GodotInteropTest.presetDump writes what HyperZebra's
## Presets3D makes (the counts, every vertex and triangle, the slots' looks, the parts, a ground's heights and colours, a
## dungeon's rooms), so the two can be compared line by line.
##   godot --headless --path <exported project> --script presets3d.gd -- <recipes.txt> <out.txt>

var _out: FileAccess


func _init() -> void:
	process_frame.connect(_run, CONNECT_ONE_SHOT)


static func f(v: float) -> String:
	return "%.6f" % v


func _run() -> void:
	# (loaded here, not named: the runtime's class names are known once the project is loaded)
	var presets = load("res://addons/hyperzebra/runtime/hz_presets3d.gd")
	var args := OS.get_cmdline_user_args()
	_out = FileAccess.open(args[1], FileAccess.WRITE)
	var t0 := Time.get_ticks_msec()
	for line in FileAccess.get_file_as_string(args[0]).split("\n"):
		line = line.strip_edges()
		if line.is_empty():
			continue
		var r = presets.recipe(line)
		if r == null:
			_out.store_line("NO RECIPE " + line)
			continue
		_out.store_line("RECIPE " + r.canonical())
		var m = presets.made(r)
		if m == null:
			_out.store_line("NO MAKER " + r.kind.id)
			_out.store_line("END")
			continue
		var tex = m.texture
		var hs = m.heights
		var rooms = m.rooms
		_out.store_line("MADE slots=" + "|".join(m.slot_looks) + " material=" + presets.material_for(r) + " own="
			+ ("null" if m.own_look == null else str(m.own_look)) + " flat=" + str(m.flat) + " texture=" + str(0 if tex == null else m.texture_size)
			+ " heights=" + str(0 if hs == null else hs.size()) + " res=" + str(m.res) + " size=" + f(m.size) + " rooms="
			+ str(-1 if rooms == null else rooms.size()))
		if tex != null:
			var h := 0
			for p in tex:
				h = h * 31 + (p & 0xffffff)
			_out.store_line("TEX " + str(h) + " " + ("%x" % (tex[0] & 0xffffff)) + " " + ("%x" % (tex[tex.size() / 2 + 7] & 0xffffff)))
		if hs != null:
			var b := PackedStringArray(["H"])
			for v in hs:
				b.append(f(v))
			_out.store_line(" ".join(b))
		if rooms != null:
			for p in rooms:
				_out.store_line("ROOM " + f(p.x) + " " + f(p.y) + " " + f(p.z))
		_mesh("model", m.mesh)
		for p in m.parts:
			_out.store_line("PART " + p.key + "|" + p.name + "|" + str(p.number) + "|" + ("null" if p.under.is_empty() else p.under) + "|"
				+ f(p.position.x) + " " + f(p.position.y) + " " + f(p.position.z) + "|" + f(p.rotation.x) + " " + f(p.rotation.y) + " "
				+ f(p.rotation.z) + "|" + p.material + "|" + str(p.hinge) + "|" + f(p.light) + "|" + ",".join(p.slot_looks) + "|"
				+ ("-" if p.board == null else f(p.board.x) + " " + f(p.board.y)) + "|" + ("-" if p.spin_axis.is_empty() else p.spin_axis) + "|"
				+ f(p.hinge_axis.x) + " " + f(p.hinge_axis.y) + " " + f(p.hinge_axis.z) + "|" + f(p.hinge_angle))
			_mesh(p.key, p.mesh)
		_out.store_line("END")
	_out.close()
	print("PRESETS done %d ms" % (Time.get_ticks_msec() - t0))
	quit(0)


func _mesh(label: String, m) -> void:
	if m == null:
		_out.store_line("MESH " + label + " none")
		return
	var vc: int = m.p.size()
	var tc: int = m.idx.size() / 3
	_out.store_line("MESH " + label + " v=" + str(vc) + " t=" + str(tc))
	for i in vc:
		var p: Vector3 = m.p[i]
		var n: Vector3 = m.n[i]
		var uv: Vector2 = m.uv[i]
		_out.store_line("V " + f(p.x) + " " + f(p.y) + " " + f(p.z) + " " + f(n.x) + " " + f(n.y) + " " + f(n.z) + " " + f(uv.x) + " " + f(uv.y))
	for t in tc:
		_out.store_line("T %d %d %d %d" % [m.idx[t * 3], m.idx[t * 3 + 1], m.idx[t * 3 + 2], 0 if m.tslot.is_empty() else m.tslot[t]])
