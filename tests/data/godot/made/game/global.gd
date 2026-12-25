extends Node
## Kept from scene to scene (an autoload)

var score = 0


func add_points(n: int) -> void:
	score += n
