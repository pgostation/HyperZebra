class_name HZTouch
extends Control
## Touch (INPUT-TOUCH-PWA-SPEC-ja.md §4, HyperZebra's TouchInput): the fingers on the card and the touch controls made of
## the stack's actions, over the card on its CanvasLayer.
##
## Fingers: Godot's screen touches (a finger is its index + 1, the same until it lifts), or the mouse while it is held as
## finger 1 (the desktop, as HyperZebra's). The touches answers them a line each ("id,h,v", card coordinates), from the game
## tick's picture inside a tick; touchLoc(id) one finger's place. A turn of the runtime's loop sends touchStart id,
## touchMove id and touchEnd id to what is under a finger where it started (a part, a sprite, else the card). The first
## finger stays the mouse too (Godot makes mouse events of it).
##
## Touch controls, shown on a touch screen: the card's touchControls (else the stack's; "auto" unless set) name the actions
## shown as a floating stick on the left (the direction actions and the axes) and up to 6 buttons on the right (the others,
## the first nearest the thumb), over the card. A finger that lands on them is theirs until it lifts: it is no finger of the
## touches and clicks nothing. The actions read them (an action's touch binding); the actionDevice becomes touch.

const MAX_FINGERS := 10
const MAX_BUTTONS := 6
const STICK_ACTIONS := ["left", "right", "up", "down", "move x", "move y"]
## the stick's dead zone (of its radius)
const STICK_DEAD := 0.2

var hz
## the fingers on the card: Godot's touch index → place on the screen (the viewport's)
var _fingers := {}
## the fingers on the controls: index → "stick" or a button's number
var _held := {}
var _stick_center := Vector2.ZERO
var _stick_at := Vector2.ZERO
## the controls shown: {stick: bool, keys: [action keys], label: text}
var shown: Array = []
## a new number each time the controls shown change (the values read are for it)
var version := 0
var _sent: Variant = null
var feedback := true
## the controls shown without a touch screen (tests, a desktop that wants them)
var forced := false
## the fingers the loop last told about: id → place; and what each started on
var _told := {}
var _started_on := {}


func _init(runtime = null) -> void:
	hz = runtime
	name = "Touch"
	set_anchors_preset(Control.PRESET_FULL_RECT)
	mouse_filter = Control.MOUSE_FILTER_STOP
	auto_translate_mode = Node.AUTO_TRANSLATE_MODE_DISABLED


## Whether the controls are on the screen
func showing() -> bool:
	return not shown.is_empty() and (forced or DisplayServer.is_touchscreen_available())


# ---- the fingers

## The fingers now: id, h, v after another (card coordinates)
func fingers_now() -> PackedInt32Array:
	var out := PackedInt32Array()
	var cd = hz.this_card if hz != null else null
	if cd == null:
		return out
	var to_card: Transform2D = cd.get_global_transform_with_canvas().affine_inverse()
	if not _fingers.is_empty():
		var ids: Array = _fingers.keys()
		ids.sort()
		for i in ids:
			if out.size() >= MAX_FINGERS * 3:
				break
			var p: Vector2 = to_card * _fingers[i]
			out.append_array([int(i) + 1, int(p.x), int(p.y)])
		return out
	# (no touch screen: the mouse while it is held, as finger 1; not when it went down on the controls)
	if _held.is_empty() and Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
		var m: Vector2 = cd.get_local_mouse_position()
		out.append_array([1, int(m.x), int(m.y)])
	return out


static func touches_text(f: PackedInt32Array) -> String:
	var lines: PackedStringArray = []
	for i in range(0, f.size() - 2, 3):
		lines.append("%d,%d,%d" % [f[i], f[i + 1], f[i + 2]])
	return "\n".join(lines)


static func touch_loc(f: PackedInt32Array, id: int) -> String:
	for i in range(0, f.size() - 2, 3):
		if f[i] == id:
			return "%d,%d" % [f[i + 1], f[i + 2]]
	return ""


func _input(event: InputEvent) -> void:
	if event is InputEventScreenTouch:
		var t := event as InputEventScreenTouch
		if t.pressed:
			var on := _control_at(t.position) if showing() else ""
			if on != "" and not (on == "stick" and _held.values().has("stick")):
				_held[t.index] = on
				if on == "stick":
					_stick_center = t.position
					_stick_at = t.position
				elif feedback:
					Input.vibrate_handheld(15)
				queue_redraw()
			else:
				_fingers[t.index] = t.position
		else:
			if _held.has(t.index):
				_held.erase(t.index)
				queue_redraw()
			_fingers.erase(t.index)
	elif event is InputEventScreenDrag:
		var d := event as InputEventScreenDrag
		if _held.get(d.index, "") == "stick":
			_stick_at = d.position
			queue_redraw()
		elif _fingers.has(d.index):
			_fingers[d.index] = d.position
	elif event is InputEventMouseButton and not DisplayServer.is_touchscreen_available() and forced:
		# (the controls with the mouse, when they are shown without a touch screen)
		var b := event as InputEventMouseButton
		if b.button_index == MOUSE_BUTTON_LEFT:
			if b.pressed and _control_at(b.position) != "":
				_held[-1] = _control_at(b.position)
				_stick_center = b.position
				_stick_at = b.position
				queue_redraw()
			elif not b.pressed and _held.has(-1):
				_held.erase(-1)
				queue_redraw()
	elif event is InputEventMouseMotion and _held.get(-1, "") == "stick":
		_stick_at = (event as InputEventMouseMotion).position
		queue_redraw()


## A turn of the runtime's loop (no handler running): touchStart for a new finger, touchMove for one that moved, touchEnd for
## one gone, each to what was under it where it started (else the card); whether it told about any
func poll(cd) -> bool:
	if cd == null:
		_told.clear()
		_started_on.clear()
		return false
	var f := fingers_now()
	var sent := false
	var seen := {}
	for i in range(0, f.size() - 2, 3):
		var id := f[i]
		var at := Vector2i(f[i + 1], f[i + 2])
		seen[id] = true
		if not _told.has(id):
			var target = target_at(cd, at.x, at.y)
			_started_on[id] = target
			_told[id] = at
			sent = _send(&"touchStart", id, target) or sent
		elif _told[id] != at:
			_told[id] = at
			sent = _send(&"touchMove", id, _started_on.get(id, cd)) or sent
	for id in _told.keys():
		if seen.has(id):
			continue
		_told.erase(id)
		var target = _started_on.get(id, cd)
		_started_on.erase(id)
		sent = _send(&"touchEnd", id, target) or sent
	return sent


func _send(message: StringName, id: int, target) -> bool:
	if target == null or not is_instance_valid(target):
		target = hz.this_card
	# (no handler on its path: nothing to tell)
	if not hz._handles(target, message.to_lower()):
		return false
	hz.post(target, message, [str(id)])
	return true


## What a finger lands on (HyperZebra's HeadlessPointer.partAt): the front part or sprite there, the card's sprite layer
## among its parts, then the background's parts; else the card
func target_at(cd, x: int, y: int):
	var at := Vector2(x, y)
	for holder in [cd, hz.background_of()]:
		if holder == null:
			continue
		var parts: Array = []
		for k in holder.get_children():
			if k is HZButton or k is HZField:
				parts.append(k)
		var sprites: bool = holder == cd and not hz.game.shown(cd).is_empty()
		var layer: int = cd.sprite_layer
		for i in range(parts.size() - 1, -2, -1):
			if sprites and i < layer:
				sprites = false
				var s = hz.game.sprite_at(cd, x, y)
				if s != null:
					return s
			if i < 0:
				break
			var p: Control = parts[i]
			if p.visible and Rect2(p.position, p.size).has_point(at) and HZPlace3D.of(p) == null:
				if p is HZButton and not p.enabled:
					return cd
				return p
	return cd


# ---- the touch controls

## The touchControls in force on a card: its own, else its stack's, else auto
func setting(cd) -> String:
	var own := ""
	if cd != null and cd.has_meta(&"hz"):
		var m := RegEx.create_from_string("<touchControls>([^<]*)</touchControls>").search(str(cd.get_meta(&"hz")))
		if m != null:
			own = m.get_string(1).replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").strip_edges()
	if own != "":
		return own
	var st = hz.stack.data if hz != null and hz.stack != null else null
	if st != null and st.touch_controls.strip_edges() != "":
		return st.touch_controls.strip_edges()
	return "auto"


## The controls a card shows: a stick first (when any of its actions is shown), then the buttons in the table's order
func controls_of(cd) -> Array:
	if cd == null or hz.stack == null:
		return []
	var s := setting(cd)
	if s.to_lower() == "none":
		return []
	var table: Dictionary = hz.game.actions()
	var names: Array = []
	if s.to_lower() == "auto":
		var read: Dictionary = hz.game.read_actions
		var stick_read := false
		for k in STICK_ACTIONS:
			if read.has(k):
				stick_read = true
		for k in table:
			if table[k].touch and (read.has(k) or k in STICK_ACTIONS and stick_read):
				names.append(k)
	else:
		for n in s.split(","):
			var k := HZGame.action_key(n)
			if k == "move":
				if table.has("move x"):
					names.append("move x")
				if table.has("move y"):
					names.append("move y")
				continue
			if table.has(k):
				names.append(k)
	var stick = null
	var buttons: Array = []
	for k in names:
		var a: Dictionary = table[k]
		if k in STICK_ACTIONS or a.axis:
			if stick == null:
				stick = {"stick": true, "keys": [], "label": ""}
			if not stick.keys.has(k):
				stick.keys.append(k)
		elif buttons.size() < MAX_BUTTONS and buttons.all(func(c): return not c.keys.has(k)):
			var label: String = a.name if a.label == "" else a.label
			buttons.append({"stick": false, "keys": [k], "label": hz.shown_name(label)})
	var out: Array = []
	if stick != null:
		out.append(stick)
	out.append_array(buttons)
	return out


## A turn of the runtime's loop: the controls the card shows, made again when they changed
func sync(cd) -> void:
	var list := controls_of(cd)
	feedback = hz.stack == null or hz.stack.data.touch_feedback
	var text := str(list)
	if text == _sent:
		return
	_sent = text
	shown = list
	version += 1
	_held.clear()
	queue_redraw()


## The controls held now: [version, buttons held (bits in the list's order), stick x, stick y (-10000 to 10000)]
func controls_now() -> PackedInt32Array:
	if not showing():
		return PackedInt32Array([version, 0, 0, 0])
	var bits := 0
	var sx := 0
	var sy := 0
	for i in _held:
		var on = _held[i]
		if on == "stick":
			var v := (_stick_at - _stick_center) / _stick_radius()
			if v.length() < STICK_DEAD:
				v = Vector2.ZERO
			elif v.length() > 1.0:
				v = v.normalized()
			sx = int(round(v.x * 10000))
			sy = int(round(v.y * 10000))
		else:
			bits |= 1 << int(on)
	return PackedInt32Array([version, bits, sx, sy])


## An action's value from the controls (-1 to 1; 0: not on them, or the values are for other controls)
func action_value(key: String, c: PackedInt32Array) -> float:
	if c.size() < 4 or c[0] != version or c[0] == 0:
		return 0.0
	var button := 0
	for ctl in shown:
		if ctl.stick:
			if not ctl.keys.has(key):
				continue
			var sx := c[2] / 10000.0
			var sy := c[3] / 10000.0
			match key:
				"left":
					return maxf(0.0, -sx)
				"right":
					return maxf(0.0, sx)
				"up":
					return maxf(0.0, -sy)
				"down":
					return maxf(0.0, sy)
			return sy if key.ends_with(" y") else sx
		if ctl.keys.has(key):
			return 1.0 if (c[1] & (1 << button)) != 0 else 0.0
		button += 1
	return 0.0


# ---- where the controls are and how they look (the engine's: the stack does not change them)

func _unit() -> float:
	return minf(size.x, size.y)


func _stick_radius() -> float:
	return _unit() * 0.14


## The stick's place when no finger holds it
func _stick_rest() -> Vector2:
	return Vector2(_stick_radius() * 1.6, size.y - _stick_radius() * 1.6)


func _button_radius() -> float:
	return _unit() * 0.075


## Button i's centre: the first nearest the right thumb, the others farther from it
func _button_center(i: int) -> Vector2:
	var r := _button_radius()
	var at: Array = [Vector2(1.6, 1.6), Vector2(4.1, 1.4), Vector2(1.4, 4.1), Vector2(4.2, 3.9), Vector2(6.6, 1.4), Vector2(1.4, 6.6)]
	var o: Vector2 = at[mini(i, at.size() - 1)]
	return Vector2(size.x - o.x * r, size.y - o.y * r)


func _has_stick() -> bool:
	return not shown.is_empty() and shown[0].stick


## What a point of the screen is on: "stick", a button's number, or "" (not the controls)
func _control_at(p: Vector2) -> String:
	if shown.is_empty():
		return ""
	var n := 0
	for ctl in shown:
		if ctl.stick:
			continue
		if p.distance_to(_button_center(n)) <= _button_radius() * 1.15:
			return str(n)
		n += 1
	if _has_stick() and p.x < size.x * 0.45 and p.y > size.y * 0.4:
		return "stick"
	return ""


func _has_point(p: Vector2) -> bool:
	return showing() and _control_at(p) != ""


func _draw() -> void:
	if not showing():
		return
	var line := Color(1, 1, 1, 0.55)
	var fill := Color(1, 1, 1, 0.18)
	var held := Color(1, 1, 1, 0.42)
	if _has_stick():
		var holding := _held.values().has("stick")
		var c := _stick_center if holding else _stick_rest()
		var r := _stick_radius()
		draw_circle(c, r, fill)
		draw_arc(c, r, 0, TAU, 48, line, 2.0, true)
		var k := c
		if holding:
			var v := _stick_at - c
			k = c + (v.normalized() * r if v.length() > r else v)
		draw_circle(k, r * 0.42, held if holding else line)
	var f := get_theme_default_font()
	var n := 0
	for ctl in shown:
		if ctl.stick:
			continue
		var c := _button_center(n)
		var r := _button_radius()
		var on := _held.values().has(str(n))
		draw_circle(c, r, held if on else fill)
		draw_arc(c, r, 0, TAU, 40, line, 2.0, true)
		var fs := int(maxf(10.0, r * 0.45))
		var w := f.get_string_size(ctl.label, HORIZONTAL_ALIGNMENT_LEFT, -1, fs).x
		draw_string(f, Vector2(c.x - minf(w, r * 1.8) / 2.0, c.y + fs * 0.35), ctl.label, HORIZONTAL_ALIGNMENT_CENTER, r * 1.8, fs, Color(1, 1, 1, 0.9))
		n += 1


func _notification(what: int) -> void:
	if what == NOTIFICATION_RESIZED:
		queue_redraw()
