extends RigidBody2D
## A rock: it falls until it leaves the screen


func _on_screen_exited() -> void:
	queue_free()
