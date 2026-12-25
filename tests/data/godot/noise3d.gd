extends SceneTree
## The made textures as the exported project gives them (GodotInteropTest.late, 3D-MODELER-SPEC-ja.md §19.6): for each line
## "<map 0-3> <texture text>" its value and its picture's size, then the picture's pixels (red, green, blue) in <out>.<line number>
##   godot --headless --path <exported project> --script noise3d.gd -- <texts.txt> <out>


func _init() -> void:
	process_frame.connect(_run, CONNECT_ONE_SHOT)


func _run() -> void:
	var textures = load("res://addons/hyperzebra/runtime/hz_textures3d.gd")
	var args := OS.get_cmdline_user_args()
	var n := 0
	for line in FileAccess.get_file_as_string(args[0]).split("\n", false):
		var value = textures.canonical(line.substr(2))
		var t = textures.texture(value, true, true, line.substr(0, 1).to_int()) if value is String else null
		var img: Image = t.texture.get_image() if t != null else null
		if img == null:
			print("NOISE none ", value)
		else:
			if img.is_compressed():
				img.decompress()
			img.clear_mipmaps()
			img.convert(Image.FORMAT_RGB8)
			print("NOISE %d %s" % [img.get_width(), value])
			var out := FileAccess.open("%s.%d" % [args[1], n], FileAccess.WRITE)
			out.store_buffer(img.get_data())
			out.close()
		n += 1
	print("NOISE done")
	quit(0)
