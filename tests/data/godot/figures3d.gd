extends SceneTree
## The figures of version-2 presets as Godot moves them (GodotInteropTest.sculpted, 3D-MODELER-SPEC-ja.md §19.6): for each recipe
## line, its slots' looks, its bones, clips, expressions and hand poses, and places of its skin (each `step`th vertex: the drawn mesh's own vertices,
## blend shapes, bones and weights, moved by the Skeleton3D as the renderer moves them) at rest, in every clip one after the other,
## and with every expression, written as GodotInteropTest.figureDump writes what HyperZebra's figure does.
##   godot --headless --path <exported project> --script figures3d.gd -- <recipes.txt> <out.txt> <step>

var _out: FileAccess


func _init() -> void:
	process_frame.connect(_run, CONNECT_ONE_SHOT)


static func f(v: float) -> String:
	return "%.6f" % v


func _run() -> void:
	var presets = load("res://addons/hyperzebra/runtime/hz_presets3d.gd")
	var figures = load("res://addons/hyperzebra/runtime/hz_figures3d.gd")
	var looks = load("res://addons/hyperzebra/runtime/hz_material_presets3d.gd")
	var args := OS.get_cmdline_user_args()
	_out = FileAccess.open(args[1], FileAccess.WRITE)
	var step := args[2].to_int()
	for line in FileAccess.get_file_as_string(args[0]).split("\n", false):
		var made = presets.made(presets.recipe(line))
		_out.store_line("RECIPE " + line)
		for id in [made.own_look] + Array(made.slot_looks):
			var l = looks.look(id)
			_out.store_line("LOOK " + id + (" none" if l == null else " %x " % int(l.color) + f(l.roughness) + " " + f(l.metallic)))
		var fig = made.rig
		_out.store_line("HANDS " + ",".join(fig.hand_poses))
		var body: Node3D = figures.scene(made).duplicate()
		root.add_child(body)
		var sk: Skeleton3D = body.get_node("Skeleton3D")
		var mi: MeshInstance3D = body.get_node("Skeleton3D/Body")
		var ap: AnimationPlayer = body.get_node("AnimationPlayer")
		for b in sk.get_bone_count():
			_out.store_line("BONE %s %d" % [sk.get_bone_name(b), sk.get_bone_parent(b)])
		var mesh: ArrayMesh = mi.mesh
		var a := mesh.surface_get_arrays(0)
		var shapes := mesh.surface_get_blend_shape_arrays(0)
		_skin("rest", sk, mi, a, a[Mesh.ARRAY_VERTEX], step)
		# (each clip straight after the one before: what the one before turned must not stay)
		for c in fig.clip_names():
			var length := ap.get_animation(c).length
			_out.store_line("CLIP " + c + " " + f(length))
			ap.play(c)
			ap.pause()
			for part in [0.0, 0.37, 0.8]:
				ap.seek(length * part, true)
				_skin(c, sk, mi, a, a[Mesh.ARRAY_VERTEX], step)
		ap.stop()
		sk.reset_bone_poses()
		for i in mesh.get_blend_shape_count():
			_skin("face " + mesh.get_blend_shape_name(i), sk, mi, a, shapes[i][Mesh.ARRAY_VERTEX], 1 if step == 1 else 3)
		body.free()
	_out.close()
	print("FIGURES done")
	quit(0)


func _skin(label: String, sk: Skeleton3D, mi: MeshInstance3D, a: Array, at: PackedVector3Array, step: int) -> void:
	_out.store_line("POSE " + label)
	var by := []
	for i in mi.skin.get_bind_count():
		by.append(sk.get_bone_global_pose(sk.find_bone(mi.skin.get_bind_name(i))) * mi.skin.get_bind_pose(i))
	var bones: PackedInt32Array = a[Mesh.ARRAY_BONES]
	var weights: PackedFloat32Array = a[Mesh.ARRAY_WEIGHTS]
	for v in range(0, at.size(), step):
		var p := Vector3.ZERO
		for q in 4:
			p += (by[bones[v * 4 + q]] as Transform3D) * at[v] * weights[v * 4 + q]
		_out.store_line("P " + f(p.x) + " " + f(p.y) + " " + f(p.z))
