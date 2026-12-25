@tool
class_name HZPart
extends Control
## A button, field or shape of a card or background: what they share (id, name, text style, colours, mouse messages).

## Counts the renamings of parts and their moves to other panels: the runtime's index of the parts by name and panel
## (HZ._parts_index) is made again after one
static var names_version := 0

@export var hz_id: int = 0
@export var hz_name: String = "":
	set(value):
		if value != hz_name:
			names_version += 1
		hz_name = value
		_changed()
@export var hz_style: String = "":
	set(value):
		hz_style = value
		_changed()
@export var text_font: String = "":
	set(value):
		text_font = value
		_changed()
@export var text_size: int = 12:
	set(value):
		text_size = value
		_changed()
## plain, or bold, italic, underline, outline, shadow, condense, extend joined with commas
@export var text_style: String = "":
	set(value):
		text_style = value
		_changed()
## left, center, right (empty: the part's own default)
@export var text_align: String = "":
	set(value):
		text_align = value
		_changed()
@export var fore_color: Color = Color.BLACK:
	set(value):
		fore_color = value
		_changed()
@export var back_color: Color = Color.WHITE:
	set(value):
		back_color = value
		_changed()
## Its display effects (the effects property: steps such as "blur 4; glow 60", as HyperZebra writes them) and how strong
## (0-100); drawn by HZEffects
@export var effects: String = ""
@export var effect_strength: float = 100.0
## The id of the panel of its card or background it is in (0: none)
@export var panel_id: int = 0:
	set(value):
		if value != panel_id:
			names_version += 1
		panel_id = value
## walk2D goes round it while it is shown (a button, field or shape: PATHFINDING-2D-SPEC-ja.md §3.2)
@export var obstacle: bool = false
## The id of its shared behavior among the stack's (HZStackData.behavior_ids; 0: none): its script runs after the part's own
## (HZGame.behavior_of)
@export var behavior_id: int = 0
## What a timeline or card animation gives the part now (HZTimelines: its offset, turn, size, opacity, colours, icon), or
## null; its own place, turn, size, opacity and visibility are kept in hz_own while one is laid on it
var hz_pose = null
var hz_own = null
## Made by spawn (SPRITE-GAMELOOP-SPEC-ja.md §4.4): it goes when the card is left and is not kept with the stack's changes
var spawned := false


## Something drawn changed
func _changed() -> void:
	queue_redraw()


func _gui_input(event: InputEvent) -> void:
	if Engine.is_editor_hint():
		return
	HZ.mouse_event(self, event)


func _notification(what: int) -> void:
	if Engine.is_editor_hint():
		return
	if what == NOTIFICATION_PREDELETE:
		HZGame.free_behavior(self)
	elif what == NOTIFICATION_MOUSE_ENTER:
		HZ.mouse_enter(self)
	elif what == NOTIFICATION_MOUSE_EXIT:
		HZ.mouse_leave(self)
	elif what == NOTIFICATION_TRANSLATION_CHANGED:
		# (another locale: the names are drawn in the stack's own translation for it, HZLanguages)
		queue_redraw()


## A pose's colours or icon changed: drawn again
func pose_changed() -> void:
	_changed()


## The colour a timeline gives the part for key (fill, stroke, text) in place of its own, or its own
func posed_color(key: String, own: Color) -> Color:
	if hz_pose == null or hz_pose.get(key) == null:
		return own
	var v := int(hz_pose[key][0])
	return Color8((v >> 16) & 255, (v >> 8) & 255, v & 255, (v >> 24) & 255)


## The part's font (its size is text_size)
func hz_font() -> Font:
	return HZDraw.font(text_font, text_style)


func hz_align(default_align: String) -> HorizontalAlignment:
	var a := text_align if text_align != "" else default_align
	match a.to_lower():
		"center", "centre":
			return HORIZONTAL_ALIGNMENT_CENTER
		"right":
			return HORIZONTAL_ALIGNMENT_RIGHT
		_:
			return HORIZONTAL_ALIGNMENT_LEFT


## Is the part on the background (not the card)
func on_background() -> bool:
	return get_parent() is HZBackground
