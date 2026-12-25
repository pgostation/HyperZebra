extends CharacterBody2D
# An agent on its way: a click sends it, the second button puts it there

var speed := 120.0
var told := ""
@onready var agent: NavigationAgent2D = $Agent


func _ready() -> void:
	agent.path_desired_distance = 3.0
	agent.target_desired_distance = 3.0
	agent.navigation_finished.connect(_on_finished)
	agent.target_reached.connect(func(): told += "reached ")


func _on_finished() -> void:
	told += "finished "


func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("go"):
		go(get_global_mouse_position())
	elif event.is_action_pressed("jump"):
		global_position = get_global_mouse_position()


func go(where: Vector2) -> void:
	told = ""
	agent.target_position = where


func _physics_process(_delta: float) -> void:
	if agent.is_navigation_finished():
		return
	velocity = global_position.direction_to(agent.get_next_path_position()) * speed
	move_and_slide()
