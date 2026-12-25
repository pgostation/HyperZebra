extends Node2D
# Way finding taken into HyperZebra (PATHFINDING-2D-SPEC-ja.md §8): AStarGrid2D on a tile layer's cells and on made-up
# ones, in every mode; what it prints is the same in Godot and in the stack.

@onready var map: TileMapLayer = $Map
var astar := AStarGrid2D.new()
var dice := 7


func _ready() -> void:
	tiles()
	for mode in 4:
		for how in 4:
			made_up(mode, how, false)
			made_up(mode, how, true)
	edges()


# The wall tiles of the layer solid, the way round them in four ways
func tiles() -> void:
	astar.region = Rect2i(0, 0, 10, 7)
	astar.cell_size = map.tile_set.tile_size
	astar.offset = astar.cell_size * 0.5
	astar.default_compute_heuristic = AStarGrid2D.HEURISTIC_MANHATTAN
	astar.default_estimate_heuristic = AStarGrid2D.HEURISTIC_MANHATTAN
	astar.diagonal_mode = AStarGrid2D.DIAGONAL_MODE_NEVER
	astar.update()
	for cell in map.get_used_cells():
		astar.set_point_solid(cell)
	var way := astar.get_point_path(Vector2i(0, 0), Vector2i(9, 6))
	print("tiles ", map.get_used_cells().size(), " ", way.size(), " ", way[0], " ", way[way.size() - 1])
	print("cell ", map.local_to_map(Vector2(40, 24)), " ", map.map_to_local(Vector2i(2, 1)), " ", map.get_cell_source_id(Vector2i(3, 0)))
	map.set_cell(Vector2i(0, 0), 0, Vector2i(1, 0))
	print("set ", map.get_cell_atlas_coords(Vector2i(0, 0)), " ", map.get_used_cells().size())


func roll(n: int) -> int:
	dice = (dice * 1103 + 12345) % 65536
	return (dice / 7) % n


# A grid of 9 by 7 from a corner that is not 0,0: walls, dear cells; how far each way is, and how near one that
# cannot go all the way comes
func made_up(mode: int, how: int, dear: bool) -> void:
	var g := AStarGrid2D.new()
	g.region = Rect2i(-2, 3, 9, 7)
	g.diagonal_mode = mode
	g.default_compute_heuristic = how
	g.default_estimate_heuristic = how
	g.update()
	for i in 20:
		g.set_point_solid(Vector2i(roll(9) - 2, roll(7) + 3))
	if dear:
		g.fill_weight_scale_region(Rect2i(0, 4, 3, 4), 2.5)
		g.set_point_weight_scale(Vector2i(5, 5), 4.0)
	var line := "%d %d %s" % [mode, how, dear]
	for i in 6:
		var a := Vector2i(roll(9) - 2, roll(7) + 3)
		var b := Vector2i(roll(9) - 2, roll(7) + 3)
		var way := g.get_id_path(a, b)
		line += " " + str(way.size() > 0) + ":" + str(snappedf(length(g, way, how), 0.01))
		var part := g.get_id_path(a, b, true)
		if part.size() > 0:
			var last: Vector2i = part[part.size() - 1]
			line += "/" + str(snappedf(step(how, last, b), 0.01))
	print(line)


func step(how: int, a: Vector2i, b: Vector2i) -> float:
	var dx := absf(a.x - b.x)
	var dy := absf(a.y - b.y)
	if how == 1:
		return dx + dy
	if how == 2:
		return maxf(dx, dy) + (sqrt(2.0) - 1.0) * minf(dx, dy)
	if how == 3:
		return maxf(dx, dy)
	return sqrt(dx * dx + dy * dy)


func length(g: AStarGrid2D, way: Array, how: int) -> float:
	var all := 0.0
	for i in range(1, way.size()):
		all += step(how, way[i - 1], way[i]) * g.get_point_weight_scale(way[i])
	return all


# What is not there: outside, walls, a grid changed
func edges() -> void:
	var g := AStarGrid2D.new()
	g.region = Rect2i(0, 0, 4, 3)
	g.cell_size = Vector2(32, 16)
	g.update()
	g.fill_solid_region(Rect2i(1, 0, 1, 2))
	print("in ", g.is_in_boundsv(Vector2i(3, 2)), g.is_in_bounds(4, 0), g.is_point_solid(Vector2i(1, 1)), g.is_point_solid(Vector2i(1, 2)))
	print("wall ", g.get_id_path(Vector2i(1, 0), Vector2i(3, 0)).size(), g.get_id_path(Vector2i(0, 0), Vector2i(1, 0)).size(), g.get_id_path(Vector2i(2, 2), Vector2i(2, 2)).size())
	g.set_point_solid(Vector2i(1, 0), false)
	print("open ", g.get_id_path(Vector2i(0, 0), Vector2i(2, 0)).size())
	print("at ", g.get_point_position(Vector2i(2, 1)))
	g.cell_shape = AStarGrid2D.CELL_SHAPE_ISOMETRIC_DOWN
	print("dirty ", g.is_dirty())
	g.update()
	print("again ", g.is_dirty(), g.is_point_solid(Vector2i(1, 1)), g.get_point_position(Vector2i(2, 1)))
