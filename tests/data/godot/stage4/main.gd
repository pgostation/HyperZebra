extends Control
## Stage 4: what the import makes of the pieces GODOT-NODES-SPEC-ja.md §12 adds

const FRAMES: SpriteFrames = preload("res://frames.tres")

signal ping

var steps: Array = []
var box: ColorRect
var player: AnimationPlayer
var pings := 0
var hits := 0


func _ready() -> void:
	box = ColorRect.new()
	box.size = Vector2(10, 10)
	add_child(box)
	# an animation of the box's position, and its end heard
	var anim := Animation.new()
	var track := anim.add_track(Animation.TYPE_VALUE)
	anim.track_set_path(track, NodePath("Box:position"))
	anim.track_insert_key(track, 0.0, Vector2(0, 0))
	anim.track_insert_key(track, 1.0, Vector2(100, 40))
	anim.length = 1.0
	var lib := AnimationLibrary.new()
	lib.add_animation("slide", anim)
	box.name = "Box"
	player = AnimationPlayer.new()
	add_child(player)
	player.add_animation_library("", lib)
	player.animation_finished.connect(func(_name: StringName) -> void: steps.append("slid"))
	player.play("slide")
	# a file the game writes and reads back
	var file := FileAccess.open("user://notes.txt", FileAccess.WRITE)
	file.store_string("kept")
	file.close()
	steps.append(FileAccess.get_file_as_string("user://notes.txt"))
	# a connection called once
	ping.connect(_on_ping, CONNECT_ONE_SHOT)
	ping.emit()
	ping.emit()
	# sorted by a function
	var order := [3, 1, 2]
	order.sort_custom(func(a: int, b: int) -> bool: return a > b)
	steps.append(str(order))
	# groups and find_children
	for i in 3:
		var label := Label.new()
		label.name = "Tag%d" % i
		add_child(label)
		if i != 1:
			label.add_to_group("tags")
	steps.append("%d/%d" % [get_tree().get_nodes_in_group("tags").size(), find_children("Tag*", "Label", true, false).size()])
	# two areas over each other, one apart
	var a := _area(Vector2(50, 50))
	var b := _area(Vector2(60, 55))
	_area(Vector2(200, 50))
	hits = a.get_overlapping_areas().size() + b.get_overlapping_areas().size()
	# a SpriteFrames file
	steps.append("%d/%s" % [FRAMES.get_frame_count("walk"), str(FRAMES.has_animation("default"))])
	# bits, a Rect2i's centre, a prefix
	steps.append("%d/%d/%d" % [6 & 3, 5 | 2, 1 << 4])
	steps.append(str(Rect2i(1, 1, 5, 5).get_center()))
	steps.append("--size=9".trim_prefix("--size="))
	box.call_deferred("hide")
	if steps.size() > 99:
		get_tree().quit()


func _area(at: Vector2) -> Area2D:
	var area := Area2D.new()
	var shape := CollisionShape2D.new()
	var rect := RectangleShape2D.new()
	rect.size = Vector2(20, 20)
	shape.shape = rect
	area.add_child(shape)
	area.position = at
	add_child(area)
	return area


func _on_ping() -> void:
	pings += 1
