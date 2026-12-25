extends Control
## The title screen of Garden Run

var clicks := 0


func _ready() -> void:
	$Heading.text = "Garden Run"
	$Menu/Sound.toggled.connect(_on_sound_toggled)


func _on_start_pressed() -> void:
	clicks += 1
	print("start ", clicks)
	Global.score = 0
	get_tree().change_scene_to_file("res://scenes/stage2d.tscn")


func _on_sound_toggled(on: bool) -> void:
	if on:
		print("sound on")
	else:
		print("sound off")
