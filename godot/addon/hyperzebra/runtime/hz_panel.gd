@tool
class_name HZPanel
extends Node
## A panel of a card or background (HyperZebra's OPanel; GODOT-INTEROP-SPEC-ja.md §5.3): an object that groups buttons,
## fields and shapes of the same card or background, which name it by its id (HZPart.panel_id). It has no place of its own
## (its rectangle is the one round its parts) and draws nothing: its parts stay where they are among the card's parts. A
## hidden panel hides its parts without changing their own visible; its effects and what a timeline gives it are laid on
## each of its parts (HZTimelines, HZEffects). Messages a part does not handle go to its panel (and its behavior) before the
## card. Its own script extends this class.

@export var hz_id: int = 0
@export var hz_name: String = ""
## Its own visibility: its parts are shown while theirs and this are true
@export var visible: bool = true
## Its contents (put … into panel "P")
@export_multiline var contents: String = ""
## Its named values (the data "k" of panel: keys ignore case and keep their first spelling)
@export var values: Dictionary = {}
## Its display effects, worked on each of its parts after the part's own
@export var effects: String = ""
@export var effect_strength: float = 100.0
## The id of its shared behavior among the stack's (HZStackData.behavior_ids; 0: none): its script runs after the panel's
## own (HZGame.behavior_of)
@export var behavior_id: int = 0


func _notification(what: int) -> void:
	# (its behavior's object goes with it: HZGame.behavior_of)
	if what == NOTIFICATION_PREDELETE and not Engine.is_editor_hint():
		HZGame.free_behavior(self)
