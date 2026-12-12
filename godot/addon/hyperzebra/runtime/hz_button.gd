@tool
class_name HZButton
extends HZPart
## A button: its style (standard, transparent, opaque, rectangle, shadow, roundRect, default, oval, checkBox,
## radioButton, popup), highlight, icon and name, drawn by HZDraw.

@export var hilite: bool = false:
	set(value):
		hilite = value
		_changed()
@export var auto_hilite: bool = false
@export var show_name: bool = true:
	set(value):
		show_name = value
		_changed()
@export var enabled: bool = true:
	set(value):
		enabled = value
		_changed()
## Buttons of one family (not 0): clicking one highlights it and takes the highlight off the others
@export var family: int = 0
## A background button: its highlight is the same on every card (false: each card has its own)
@export var shared_hilite: bool = true
@export var icon_id: int = 0
@export var icon: Texture2D:
	set(value):
		icon = value
		_changed()
## The pictures of the icons a timeline shows on buttons (ICON), by file
static var _posed_icons := {}


## The icon drawn now: its own, or the one a timeline playing gives it (ICON: frame by frame; 0 none)
func shown_icon() -> Texture2D:
	if hz_pose == null or hz_pose.get("icon") == null:
		return icon
	var id := int(hz_pose.icon[0])
	if id == icon_id:
		return icon
	if id == 0:
		return null
	var path: String = HZ.stack.data.icons.get(str(id), "") if HZ.stack != null and HZ.stack.data != null else ""
	if path == "":
		return null
	if not _posed_icons.has(path):
		_posed_icons[path] = load(path) as Texture2D
	return _posed_icons[path]


## The text shown in place of the name (OpenXTalk's label; empty: the name). The scripts still find it by its name.
@export var label: String = "":
	set(value):
		label = value
		_changed()
## How it is laid over the card: blend (see-through by blend_level), add, multiply, screen, darken, lighten, difference
## (drawn as blend here); empty or copy: as it is
@export var blend_mode: String = "":
	set(value):
		blend_mode = value
		_blend()
## How much of a blend shows, 0-100 (HyperZebra's blendingLevel)
@export var blend_level: int = 100:
	set(value):
		blend_level = value
		_blend()
## Seconds the button waits after a press: no clicks meanwhile, a shadow over it clears clockwise from twelve o'clock, and
## cooldownEnd at the end (HyperZebra's Cooldowns, 3D-RPG-SAMPLE-SPEC-ja.md §4.5; 0: none)
@export var cooldown: float = 0.0
## The wait now, on the game clock (HZGame.clock): from cool_start to cool_until (cool_until < 0: none)
var cool_start := 0.0
var cool_until := -1.0
## The button's contents (HyperCard 2.2 and later: a pop-up's items)
var contents: String = ""
## A pop-up's chosen line, from 1 (0: none): select line N of it, its selectedLine and selectedText (HyperZebra's
## OButton.setSelectedLine: only a pop-up keeps one)
var selected_line: int = 0


const BLENDS := ["blend", "add", "multiply", "screen", "darken", "lighten", "difference"]


func _draw() -> void:
	HZDraw.button(self)


func _ready() -> void:
	# (its metadata is there now: whether it is put in the 3D space)
	_blend()


## A blend fades the whole button by its level (HyperZebra's CardRenderer.part, OButton.paint); a button put in the 3D space
## is drawn as it is (the boards take the part's contents only: CardRenderer.boards)
func _blend() -> void:
	# (once its place was read, the place itself tells; before, the stack's text of it)
	var placed := has_meta("hz_place3d") if has_meta("hz_place3d_read") else str(get_meta("hz", "")).contains("<place3d")
	modulate.a = clampi(blend_level, 0, 100) / 100.0 if blend_mode.strip_edges().to_lower() in BLENDS and not placed else 1.0


## The text drawn for the name: the label when it has one (StackTranslation.buttonName)
func caption() -> String:
	return label if label != "" else hz_name


## The part of its wait still to come, 1 at the press .. 0 at the end (0: none; Cooldowns.fraction)
func cool_fraction(now: float) -> float:
	if cool_until < 0 or cool_until <= cool_start:
		return 0.0
	return clampf((cool_until - now) / (cool_until - cool_start), 0.0, 1.0)


## The style in lower case, standard when none is given
func style_name() -> String:
	var s := hz_style.to_lower()
	if s == "checkbox" or s == "check box":
		return "checkbox"
	if s == "radio" or s == "radiobutton" or s == "radio button":
		return "radio"
	return s if s != "" else "transparent"
