extends Node2D
## A floor of tiles (the second tile of the picture), a wall cell on it, a box that falls and slides right.

var steps: Array[String] = []
var ground: TileMapLayer
var box: CharacterBody2D
var block: StaticBody2D


func _ready() -> void:
	ground = TileMapLayer.new()
	var tiles := TileSet.new()
	tiles.tile_size = Vector2i(16, 16)
	tiles.add_physics_layer()
	tiles.set_physics_layer_collision_layer(0, 1)
	var source := TileSetAtlasSource.new()
	source.texture = load("res://tiles.png")
	source.texture_region_size = Vector2i(16, 16)
	source.create_tile(Vector2i(1, 0))
	tiles.add_source(source, 0)
	var data := source.get_tile_data(Vector2i(1, 0), 0)
	data.add_collision_polygon(0)
	ground.tile_set = tiles
	add_child(ground)
	for x in 20:
		ground.set_cell(Vector2i(x, 10), 0, Vector2i(1, 0))
	ground.set_cell(Vector2i(12, 9), 0, Vector2i(1, 0))
	block = StaticBody2D.new()
	var block_shape := CollisionShape2D.new()
	var block_rect := RectangleShape2D.new()
	block_rect.size = Vector2(32, 16)
	block_shape.shape = block_rect
	block.add_child(block_shape)
	block.position = Vector2(56, 120)
	add_child(block)
	box = CharacterBody2D.new()
	var shape := CollisionShape2D.new()
	var rect := RectangleShape2D.new()
	rect.size = Vector2(16, 16)
	shape.shape = rect
	box.add_child(shape)
	box.position = Vector2(40, 60)
	add_child(box)


func _physics_process(delta: float) -> void:
	box.velocity.y += 600.0 * delta
	box.velocity.x = 120.0 if steps.has("block") else 0.0
	box.move_and_slide()
	for i in box.get_slide_collision_count():
		var hit: KinematicCollision2D = box.get_slide_collision(i)
		if hit.get_collider() == block and not steps.has("block"):
			steps.append("block")
	if box.is_on_floor() and steps.has("block") and not steps.has("floor"):
		steps.append("floor")
	if box.is_on_wall():
		var wall := "wall %d" % ground.get_cell_source_id(ground.local_to_map(box.position + Vector2(16, 0)))
		if not steps.has(wall):
			steps.append(wall)
