@tool
class_name HZCard
extends HZLayer
## A card. Its background is shared by the cards that have it: the runtime moves one background node into the card
## shown and gives it this card's texts of its fields (HyperCard's background fields that do not share their text).


func _gui_input(event: InputEvent) -> void:
	if Engine.is_editor_hint():
		return
	HZ.mouse_event(self, event)
