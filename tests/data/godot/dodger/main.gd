extends Node
## Dodger: every half second a rock falls from the middle of the top edge (the path's point half way); the ship it reaches
## ends the game, and every rock goes (call_group)

@export var rock_scene: PackedScene
var score := 0
var over := false


func _ready() -> void:
	$RockTimer.start()


func _on_rock_timer_timeout() -> void:
	var rock = rock_scene.instantiate()
	$RockPath/Spawn.progress_ratio = 0.5
	rock.position = $RockPath/Spawn.position
	rock.linear_velocity = Vector2(0, 600)
	add_child(rock)
	score += 1
	$Score.text = str(score)


func _on_ship_hit(_body: Node2D) -> void:
	over = true
	$RockTimer.stop()
	get_tree().call_group("rocks", "queue_free")
	$Score.text = "Over"
