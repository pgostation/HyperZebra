extends SceneTree
## A scene changed the way an author changes it in Godot's editor, then saved as the editor saves it (instantiated with its
## edit state, PackedScene.pack, ResourceSaver.save): GodotInteropTest (GODOT-INTEROP-SPEC-ja.md §9.1, G5) checks what of it
## comes back into the stack. Arguments after --, in this order:
##   scene:res://stack/cards/3005/card.tscn       the scene
##   move:<node path>:<dx>,<dy>                   a Control moved (its offsets), may be given more than once
##   tiles:<node path>:<x>,<y>,<ax>,<ay>[,<alt>]/…  cells set on a TileMapLayer (source 0; ax -1 erases the cell)
##   script:<node path>:res://…gd                  the author's own script put on a node
## Nothing else changes: with only scene: it is the same scene saved again by Godot. Prints "EDITED <scene>" when saved.


func _initialize() -> void:
	# (the runtime's classes name the HZ autoload: it is there from the first frame)
	await process_frame
	var scene := ""
	var moves: Array = []
	var tiles: Array = []
	var scripts: Array = []
	for a in OS.get_cmdline_user_args():
		if a.begins_with("scene:"):
			scene = a.substr(6)
		elif a.begins_with("move:"):
			moves.append(a.substr(5))
		elif a.begins_with("tiles:"):
			tiles.append(a.substr(6))
		elif a.begins_with("script:"):
			scripts.append(a.substr(7))
	var ps := load(scene) as PackedScene
	if ps == null:
		print("EDIT FAILED cannot load ", scene)
		quit(1)
		return
	var root := ps.instantiate(PackedScene.GEN_EDIT_STATE_INSTANCE)
	for m in moves:
		var i: int = m.rfind(":")
		var n := root.get_node(NodePath(m.substr(0, i))) as Control
		var d: PackedStringArray = m.substr(i + 1).split(",")
		var dx := d[0].to_float()
		var dy := d[1].to_float()
		n.offset_left += dx
		n.offset_right += dx
		n.offset_top += dy
		n.offset_bottom += dy
	for t in tiles:
		var i: int = t.find(":")
		var layer := root.get_node(NodePath(t.substr(0, i))) as TileMapLayer
		for cell in t.substr(i + 1).split("/"):
			var v: PackedStringArray = cell.split(",")
			var at := Vector2i(v[0].to_int(), v[1].to_int())
			if v[2].to_int() < 0:
				layer.erase_cell(at)
			else:
				layer.set_cell(at, 0, Vector2i(v[2].to_int(), v[3].to_int()), v[4].to_int() if v.size() > 4 else 0)
	for sc in scripts:
		var i: int = sc.find(":")
		var n := root.get_node(NodePath(sc.substr(0, i)))
		# (as the editor does: the values of the script's properties stay when the new script has them too)
		var keep := {}
		for p in n.get_property_list():
			if p.usage & PROPERTY_USAGE_SCRIPT_VARIABLE:
				keep[p.name] = n.get(p.name)
		n.set_script(load(sc.substr(i + 1)))
		for k in keep:
			if k in n:
				n.set(k, keep[k])
	var out := PackedScene.new()
	var err := out.pack(root)
	if err == OK:
		err = ResourceSaver.save(out, scene)
	root.free()
	if err != OK:
		print("EDIT FAILED ", error_string(err))
		quit(1)
		return
	print("EDITED ", scene)
	quit(0)
