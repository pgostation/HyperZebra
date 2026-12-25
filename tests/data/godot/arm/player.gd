extends CharacterBody3D
## Walks along x; turns the arm round a little each step and tips it down, lengthens it after ten steps.

@onready var arm: SpringArm3D = $Arm
var steps := 0


func _physics_process(_delta: float) -> void:
	steps += 1
	arm.rotation.y += 0.01
	arm.rotation.x = clamp(arm.rotation.x - 0.005, -PI / 3, PI / 6)
	if steps == 10:
		arm.spring_length = 6.0
	position.x += 0.05
