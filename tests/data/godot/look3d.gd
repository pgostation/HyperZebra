extends SceneTree
## The looks of an exported stack's cards (GODOT-INTEROP-SPEC-ja.md §14, G4): each card drawn as Godot draws it, and where its
## 3D nodes are, for comparing with HyperZebra's picture of the same card:
##   godot --path <project> --rendering-driver opengl3 --script look3d.gd -- out:<folder> cards:1001,1002 [frames:20]
##     [msg:<a line run first>] [then:<a line run on each card after its frames>] [frames2:20] [eval:<an expression>]
##     [shadows:1 (the shadow views' pictures too)] [seconds:2 (instead of frames: that long on the physics clock)]
##     [press:D,Space (keys held down from when the card is open)] [locale:ja (the language the stack's own translations use)]
## For each card it goes there (go card id n, as a script would), lets frames frames be drawn, saves <out>/<id>.png (the
## window's picture at the card's size) and prints "NODE <card> <id> <kind> <name> <x> <y> <z> <shown>" for each node of the
## card's 3D (its background's, then its own; the place in the space), then "LOOK done". With then, that line runs on each card
## after its frames and frames2 more are drawn before the picture; with eval, "EVAL <card> <value>" (lines joined by " / ")
## is printed after the picture.

var _args := {}


func _init() -> void:
	for a in OS.get_cmdline_user_args():
		var i := a.find(":")
		if i > 0:
			_args[a.substr(0, i)] = a.substr(i + 1)
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	create_timer(float(_args.get("timeout", "120"))).timeout.connect(func(): print("TIMEOUT"); quit(3))
	if _args.has("locale"):
		TranslationServer.set_locale(str(_args.locale))
	var hz = root.get_node_or_null("HZ")
	if hz == null:
		print("NO RUNTIME")
		quit(2)
		return
	var size := Vector2i(ProjectSettings.get_setting("display/window/size/viewport_width"),
		ProjectSettings.get_setting("display/window/size/viewport_height"))
	root.size = size
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	await _idle(hz)
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	if _args.has("msg"):
		await hz.talk.run(M.new(), str(_args.msg), {})
		await _idle(hz)
	var out := str(_args.get("out", "user://looks"))
	DirAccess.make_dir_recursive_absolute(out)
	for c in str(_args.get("cards", "")).split(",", false):
		await hz.talk.run(M.new(), "go card id " + c.strip_edges(), {})
		await _idle(hz)
		for k in str(_args.get("press", "")).split(",", false):
			var ev := InputEventKey.new()
			ev.keycode = OS.find_keycode_from_string(k.strip_edges())
			ev.physical_keycode = ev.keycode
			ev.pressed = true
			Input.parse_input_event(ev)
		if _args.has("seconds"):
			# (physics ticks from the card's openCard done: the same time as HyperZebra's clock, however slowly it draws)
			for i in int(round(float(_args.seconds) * Engine.physics_ticks_per_second)):
				await physics_frame
			await process_frame
		else:
			for i in int(_args.get("frames", "20")):
				await process_frame
		if _args.has("then"):
			await hz.talk.run(M.new(), str(_args.then), {})
			await _idle(hz)
			for i in int(_args.get("frames2", "20")):
				await process_frame
		await RenderingServer.frame_post_draw
		var img := root.get_texture().get_image()
		if img.get_size() != size:
			img.resize(size.x, size.y, Image.INTERPOLATE_NEAREST)
		img.save_png(out.path_join(c.strip_edges() + ".png"))
		if _args.has("shadows"):
			# (the shadow views' depth pictures, as the shading reads them: <id>-shadow<n>.png)
			for i in hz.view3d._shadow_vps.size():
				var vp: SubViewport = hz.view3d._shadow_vps[i].viewport
				if vp.render_target_update_mode != SubViewport.UPDATE_DISABLED:
					vp.get_texture().get_image().save_png(out.path_join("%s-shadow%d.png" % [c.strip_edges(), i]))
		for n in hz.view3d.shown_nodes():
			var p: Vector3 = n.world_position()
			print("NODE %s %d %s %s %.4f %.4f %.4f %s" % [c.strip_edges(), n.hz_id, n.hz_kind, n.hz_name.replace(" ", "_") if n.hz_name != "" else "-",
				p.x, p.y, p.z, n.is_shown()])
		if _args.has("eval"):
			var v = await hz.talk.value_text(M.new(), str(_args.eval), {})
			print("EVAL %s %s" % [c.strip_edges(), hz.str_of(v).replace("\n", " / ")])
	print("LOOK done")
	quit()


func _idle(hz) -> void:
	for i in 5:
		await process_frame
	var k := 0
	while hz._busy > 0 or not hz._queue.is_empty():
		k += 1
		if k == 600:
			print("IDLE busy=%d queue=%s in_tick=%s" % [hz._busy, str(hz._queue).left(300), hz.game._in_tick])
		await process_frame
