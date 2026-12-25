extends SceneTree
## GodotInteropTest: what the HyperZebra dock of the editor plugin does (addons/hyperzebra/editor/hz_stack_tools.gd,
## GODOT-INTEROP-SPEC-ja.md §11.3), without the editor. Arguments after --, done in this order:
##   add:<name>:<background id>[:<after index>]   a card added: prints "ADDED <id> <scene> <index>"
##   hz:<program>                                 HyperZebra's command line for the compiles after it ("hz:" none)
##   compile:res://….hts                          the .hts made into its .hz.gd: prints "COMPILED ok|not <text>"
##   cards                                        prints "CARDS <id>:<name>,…"
## Prints "STACKTOOLS done" at the end; exit code 1 if something failed.

const Tools := preload("res://addons/hyperzebra/editor/hz_stack_tools.gd")


func _initialize() -> void:
	# (the HZ autoload is there from the first frame on: the runtime's classes name it)
	await process_frame
	var bad := false
	var command := PackedStringArray()
	for a in OS.get_cmdline_user_args():
		if a.begins_with("add:"):
			var p: PackedStringArray = a.substr(4).split(":")
			var r := Tools.add_card(p[0], p[1].to_int(), p[2].to_int() if p.size() > 2 else -1)
			if r.has("error"):
				print("ADD FAILED ", r.error)
				bad = true
			else:
				print("ADDED %d %s %d" % [r.id, r.scene, r.index])
		elif a.begins_with("hz:"):
			command = PackedStringArray() if a.length() == 3 else PackedStringArray([a.substr(3)])
		elif a.begins_with("compile:"):
			var r := Tools.compile(a.substr(8), command)
			print("COMPILED ", "ok " if r.ok else "not ", r.text)
		elif a == "cards":
			var l := PackedStringArray()
			for c in Tools.cards(Tools.stack_data()):
				l.append("%d:%s" % [c.id, c.name])
			print("CARDS ", ",".join(l))
	print("STACKTOOLS done")
	quit(1 if bad else 0)
