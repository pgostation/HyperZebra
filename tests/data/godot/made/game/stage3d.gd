extends Node3D
## The 3D stage: the box turns


func _ready() -> void:
	print("3D stage")


func _process(delta: float) -> void:
	$Box.rotate_y(delta)
