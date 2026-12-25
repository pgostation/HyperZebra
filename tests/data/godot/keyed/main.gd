extends Node2D
## Two sprites of the same sheet: the hero's material takes its magenta background out, the plain one shows it

var hero: Sprite2D
var plain: Sprite2D


func _ready() -> void:
	var mat := ShaderMaterial.new()
	mat.shader = load("res://key.gdshader")
	mat.set_shader_parameter("key_background", true)
	hero = Sprite2D.new()
	hero.texture = load("res://sheet.png")
	hero.position = Vector2(80, 60)
	hero.material = mat
	add_child(hero)
	plain = Sprite2D.new()
	plain.texture = load("res://sheet.png")
	plain.position = Vector2(200, 60)
	add_child(plain)
