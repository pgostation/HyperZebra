extends CharacterBody2D

@onready var chart = $StateChart

func _physics_process(_delta: float) -> void:
	if Input.is_action_pressed("ui_right"):
		chart.send_event("move")
