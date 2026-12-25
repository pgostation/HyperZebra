extends Control
## Paper Run: every screen made here, nothing in the scene file

var ui: Control
var score_label: Label


func _ready() -> void:
	var back := ColorRect.new()
	back.color = Color(0.1, 0.15, 0.3)
	back.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	add_child(back)
	ui = Control.new()
	ui.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	add_child(ui)
	_title()


func _clear() -> void:
	for k in ui.get_children():
		k.queue_free()


func _label(text: String, at: Rect2, size: int) -> Label:
	var l := Label.new()
	l.text = text
	l.position = at.position
	l.size = at.size
	l.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	l.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	l.add_theme_font_size_override("font_size", size)
	l.add_theme_color_override("font_color", Color(1, 0.95, 0.7))
	ui.add_child(l)
	return l


func _button(text: String, at: Rect2) -> Button:
	var b := Button.new()
	b.text = text
	b.position = at.position
	b.size = at.size
	ui.add_child(b)
	return b


func _title() -> void:
	_clear()
	State.screen = "title"
	_label("Paper Run", Rect2(0, 20, 320, 40), 24)
	_button("Start", Rect2(110, 80, 100, 30)).pressed.connect(_on_start)
	_button("Quit", Rect2(110, 125, 100, 30)).pressed.connect(func() -> void: get_tree().quit())


func _on_start() -> void:
	_clear()
	State.screen = "game"
	State.score = 0
	score_label = _label("Score: 0", Rect2(8, 4, 120, 20), 14)
	score_label.horizontal_alignment = HORIZONTAL_ALIGNMENT_LEFT
	# (a sun setting behind a hill drawn after it)
	var sun := Sprite2D.new()
	sun.name = "Sun"
	sun.texture = load("res://art/ship.png")
	sun.position = Vector2(60, 150)
	sun.scale = Vector2(2, 2)
	ui.add_child(sun)
	var hill := Polygon2D.new()
	hill.color = Color(0.2, 0.45, 0.25)
	hill.polygon = PackedVector2Array([Vector2(0, 146), Vector2(130, 146), Vector2(130, 180), Vector2(0, 180)])
	ui.add_child(hill)
	var ship := Sprite2D.new()
	ship.name = "Ship"
	ship.texture = load("res://art/ship.png")
	ship.position = Vector2(160, 100)
	ui.add_child(ship)
	# (a buoy with a sign drawn over it, the sign shrunk)
	var buoy := Sprite2D.new()
	buoy.name = "Buoy"
	buoy.texture = load("res://art/ship.png")
	buoy.position = Vector2(270, 60)
	ui.add_child(buoy)
	_label("Dock", Rect2(250, 52, 50, 16), 12).scale = Vector2(0.8, 0.8)
	_button("Bonus", Rect2(250, 112, 60, 26)).pressed.connect(_add.bind(2))
	_button("Back", Rect2(250, 145, 60, 26)).pressed.connect(_title)


func _add(points: int) -> void:
	State.score += points
	for member in State.on_deck():
		member.points += points
	score_label.text = "Score: %d" % State.score


func _pause() -> void:
	State.screen = "paused"
	var veil := ColorRect.new()
	veil.name = "Veil"
	veil.color = Color(0, 0, 0, 0.6)
	veil.set_anchors_and_offsets_preset(Control.PRESET_FULL_RECT)
	ui.add_child(veil)
	_label("Paused", Rect2(0, 60, 320, 40), 24)


func _unhandled_input(event: InputEvent) -> void:
	if not event.is_action_pressed("confirm"):
		return
	if State.screen == "game":
		_pause()
	elif State.screen == "paused":
		get_tree().quit()
