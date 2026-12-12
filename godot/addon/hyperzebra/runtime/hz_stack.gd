@tool
class_name HZStack
extends Control
## The stack: the cards are shown in it one at a time. Its script (stack.hz.gd) extends this class.

@export var data: HZStackData
## Its display effects over the whole card (effects, effectStrength); drawn by HZEffects
@export var effects: String = ""
@export var effect_strength: float = 100.0


func _ready() -> void:
	if Engine.is_editor_hint():
		return
	HZ.open_stack(self)


func _unhandled_key_input(event: InputEvent) -> void:
	if Engine.is_editor_hint():
		return
	HZ.key_event(event)
