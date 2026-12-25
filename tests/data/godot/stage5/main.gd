extends Node3D
## Stage 5: a floor, a box, a camera, a light and a body that falls, all made here

const PAINTS: Dictionary = {
	"red": preload("res://red.gd"),
	"blue": preload("res://blue.gd"),
}

var steps: Array = []
var body: CharacterBody3D
var cam: Camera3D
var rows: Array[Button] = []


func _ready() -> void:
	if not InputMap.has_action("go"):
		InputMap.add_action("go")
	InputMap.action_erase_events("go")
	var key := InputEventKey.new()
	key.physical_keycode = KEY_G
	InputMap.action_add_event("go", key)
	steps.append(InputMap.has_action("go"))
	var ground := StaticBody3D.new()
	var ground_shape := CollisionShape3D.new()
	var slab := BoxShape3D.new()
	slab.size = Vector3(20, 1, 20)
	ground_shape.shape = slab
	ground.add_child(ground_shape)
	ground.position = Vector3(0, -0.5, 0)
	add_child(ground)
	var box := MeshInstance3D.new()
	box.mesh = BoxMesh.new()
	box.position = Vector3(3, 0.5, 0)
	add_child(box)
	cam = Camera3D.new()
	cam.position = Vector3(0, 3, 6)
	cam.rotation = Vector3(-0.4, 0, 0)
	add_child(cam)
	add_child(DirectionalLight3D.new())
	body = CharacterBody3D.new()
	var body_shape := CollisionShape3D.new()
	body_shape.shape = CapsuleShape3D.new()
	body.add_child(body_shape)
	body.position = Vector3(0, 3, 0)
	add_child(body)
	var bounds := AABB(Vector3.ZERO, Vector3(2, 2, 2))
	steps.append(bounds.has_point(Vector3(1, 1, 1)))
	steps.append(bounds.intersects_segment(Vector3(-1, 1, 1), Vector3(3, 1, 1)))
	steps.append(bounds.intersects_segment(Vector3(-1, 5, 1), Vector3(3, 5, 1)) == null)
	var v := Vector3(1, 2, 3)
	for axis: int in 3:
		v[axis] = v[axis] * 10
	steps.append(v)
	steps.append(-cam.global_basis.z.snapped(Vector3(0.01, 0.01, 0.01)))
	var surface := SurfaceTool.new()
	surface.begin(Mesh.PRIMITIVE_TRIANGLES)
	surface.add_vertex(Vector3(0, 0, 0))
	surface.add_vertex(Vector3(1, 0, 0))
	surface.add_vertex(Vector3(0, 1, 0))
	var made: ArrayMesh = surface.commit()
	steps.append(made.get_surface_count())
	var cells := {}
	for i: int in 300:
		cells[Vector3i(i, 0, 0)] = i
	steps.append(cells.has(Vector3i(5, 0, 0)))
	steps.append(cells.get(Vector3i(400, 0, 0), -1))
	steps.append(PAINTS["blue"].paint(box))
	var scroll := ScrollContainer.new()
	scroll.position = Vector2(10, 10)
	scroll.size = Vector2(120, 70)
	scroll.follow_focus = true
	add_child(scroll)
	var list := VBoxContainer.new()
	scroll.add_child(list)
	for i: int in 5:
		var row := Button.new()
		row.text = "Row %d" % i
		row.custom_minimum_size = Vector2(100, 30)
		list.add_child(row)
		rows.append(row)


func _physics_process(delta: float) -> void:
	if not body.is_on_floor():
		body.velocity.y -= 9.8 * delta
	body.velocity.x = 2.0 if Input.is_action_pressed("go") else 0.0
	body.move_and_slide()
