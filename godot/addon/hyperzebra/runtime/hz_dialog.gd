class_name HZDialog
extends Control
## The answer and ask dialogs: a box in the middle of the card with the question, buttons (the last one is the default:
## Return picks it) and, for ask, a line to type into. closed gives the button clicked (ask: the text, or
## CANCELLED when the cancel button or Escape closed it).

signal closed(value: String)

## What closed gives when ask is cancelled (no text the author types: a character of Unicode's private area)
const CANCELLED := "\uF8FFcancel"

var _line: LineEdit
var _default := ""
var _cancel := ""


## shown: the buttons' names as they are drawn (the stack's own translations), when not their own: a button still answers
## with its own name
static func make(prompt: String, buttons: Array, ask_default: Variant = null, shown: Array = []) -> HZDialog:
	var d := HZDialog.new()
	d._build(prompt, buttons, ask_default, shown)
	return d


func _build(prompt: String, buttons: Array, ask_default: Variant, shown: Array = []) -> void:
	# (the stack's own translations, not Godot's, translate its texts: HZ.shown_lines, shown)
	auto_translate_mode = Node.AUTO_TRANSLATE_MODE_DISABLED
	set_anchors_preset(Control.PRESET_FULL_RECT)
	mouse_filter = Control.MOUSE_FILTER_STOP
	var shade := ColorRect.new()
	shade.color = Color(0, 0, 0, 0.08)
	shade.set_anchors_preset(Control.PRESET_FULL_RECT)
	shade.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(shade)
	var center := CenterContainer.new()
	center.set_anchors_preset(Control.PRESET_FULL_RECT)
	add_child(center)
	var panel := PanelContainer.new()
	var box := StyleBoxFlat.new()
	box.bg_color = Color.WHITE
	box.border_color = Color.BLACK
	box.set_border_width_all(2)
	box.shadow_color = Color(0, 0, 0, 0.35)
	box.shadow_size = 3
	box.shadow_offset = Vector2(2, 2)
	box.set_content_margin_all(14)
	panel.add_theme_stylebox_override("panel", box)
	center.add_child(panel)
	var col := VBoxContainer.new()
	col.add_theme_constant_override("separation", 12)
	panel.add_child(col)
	var label := Label.new()
	label.text = prompt
	label.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	label.custom_minimum_size = Vector2(280, 0)
	label.add_theme_color_override("font_color", Color.BLACK)
	label.add_theme_font_override("font", HZDraw.font("", ""))
	label.add_theme_font_size_override("font_size", 13)
	col.add_child(label)
	if ask_default != null:
		_line = LineEdit.new()
		_line.text = str(ask_default)
		_line.select_all()
		_line.add_theme_color_override("font_color", Color.BLACK)
		_line.add_theme_color_override("caret_color", Color.BLACK)
		var lb := StyleBoxFlat.new()
		lb.bg_color = Color.WHITE
		lb.border_color = Color.BLACK
		lb.set_border_width_all(1)
		lb.set_content_margin_all(4)
		_line.add_theme_stylebox_override("normal", lb)
		_line.add_theme_stylebox_override("focus", lb)
		_line.text_submitted.connect(func(_t: String) -> void: _close(_line.text))
		col.add_child(_line)
	var row := HBoxContainer.new()
	row.alignment = BoxContainer.ALIGNMENT_END
	row.add_theme_constant_override("separation", 10)
	col.add_child(row)
	for i in buttons.size():
		var name_ := str(buttons[i])
		var b := Button.new()
		b.text = str(shown[i]) if i < shown.size() else name_
		b.custom_minimum_size = Vector2(72, 24)
		_style(b, i == buttons.size() - 1)
		if ask_default != null and i == 0:
			b.pressed.connect(func() -> void: _close(_line.text))
		elif ask_default != null:
			b.pressed.connect(func() -> void: _close(CANCELLED))
		else:
			b.pressed.connect(func() -> void: _close(name_))
		row.add_child(b)
	_default = str(buttons[buttons.size() - 1]) if buttons.size() > 0 else "OK"
	if ask_default != null:
		_cancel = str(buttons[1]) if buttons.size() > 1 else "Cancel"


func _style(b: Button, is_default: bool) -> void:
	var normal := StyleBoxFlat.new()
	normal.bg_color = Color.WHITE
	normal.border_color = Color.BLACK
	normal.set_border_width_all(3 if is_default else 1)
	normal.set_corner_radius_all(8)
	normal.set_content_margin_all(4)
	var down := normal.duplicate() as StyleBoxFlat
	down.bg_color = Color.BLACK
	b.add_theme_stylebox_override("normal", normal)
	b.add_theme_stylebox_override("hover", normal)
	b.add_theme_stylebox_override("focus", StyleBoxEmpty.new())
	b.add_theme_stylebox_override("pressed", down)
	b.add_theme_color_override("font_color", Color.BLACK)
	b.add_theme_color_override("font_hover_color", Color.BLACK)
	b.add_theme_color_override("font_pressed_color", Color.WHITE)
	b.add_theme_font_override("font", HZDraw.font("", ""))
	b.add_theme_font_size_override("font_size", 13)


func _ready() -> void:
	if _line != null:
		_line.grab_focus()


func _unhandled_key_input(event: InputEvent) -> void:
	if not (event is InputEventKey) or not event.pressed:
		return
	var k := (event as InputEventKey).keycode
	if k == KEY_ENTER or k == KEY_KP_ENTER:
		get_viewport().set_input_as_handled()
		_close(_line.text if _line != null else _default)
	elif k == KEY_ESCAPE and _cancel != "":
		get_viewport().set_input_as_handled()
		_close(CANCELLED)


func _close(value: String) -> void:
	closed.emit(value)
