extends Node2D
## The 2D stage: the player falls, jumps, and goes on to the 3D stage at the right

const SPEED = 120.0
var velocity_y := 0.0
@onready var score_label = $HUD/Score


func _ready() -> void:
	score_label.text = "Score: " + str(Global.score)


func _physics_process(delta: float) -> void:
	if Input.is_action_pressed("jump"):
		velocity_y = -200.0
	velocity_y += 400.0 * delta
	$Player.position.y += velocity_y * delta
	$Player.position.x += SPEED * delta
	if $Player.position.x > 300:
		get_tree().change_scene_to_file("res://scenes/stage3d.tscn")


func _on_back_pressed() -> void:
	get_tree().change_scene_to_file("res://scenes/title.tscn")
