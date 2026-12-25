extends SceneTree
## GodotInteropTest: loads every script, scene and resource under res://stack and makes each scene once:
##   godot --headless --path <project> --script loadall.gd
## Godot prints what does not parse or load; the last line is "LOADALL <loaded> of <all>". Exit code 1 if one failed.
## Folders after -- (res://ui …) are loaded too: the author's own scripts and scenes in a project made in Godot.

func _init() -> void:
	# (the autoload HZ is there from the first frame on: before it, scripts that name it cannot be compiled)
	process_frame.connect(_check, CONNECT_ONE_SHOT)


func _check() -> void:
	var bad := 0
	var n := 0
	var all := _files("res://stack")
	for dir in OS.get_cmdline_user_args():
		all.append_array(_files(dir))
	for path in all:
		if not (path.ends_with(".gd") or path.ends_with(".tscn") or path.ends_with(".tres")):
			continue
		n += 1
		var r = load(path)
		if r == null:
			bad += 1
			print("NOT LOADED ", path)
		elif r is GDScript and not (r as GDScript).can_instantiate():
			bad += 1
			print("NOT COMPILED ", path)
		elif r is PackedScene:
			var node = (r as PackedScene).instantiate()
			if node == null:
				bad += 1
				print("NOT MADE ", path)
			else:
				node.free()
	print("LOADALL %d of %d" % [n - bad, n])
	quit(1 if bad > 0 else 0)


func _files(dir: String) -> Array:
	var out: Array = []
	for f in DirAccess.get_files_at(dir):
		out.append(dir + "/" + f)
	for d in DirAccess.get_directories_at(dir):
		out.append_array(_files(dir + "/" + d))
	return out
