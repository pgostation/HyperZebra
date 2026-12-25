class_name HZGame
extends Node
## The game objects of the card shown (GODOT-INTEROP-SPEC-ja.md §5.5), as HyperZebra's GameLoop, GameInput, InputActions,
## SpriteLayer, SpriteWords, CameraShake and SaveData: the loop's ticks at the stepRate (Godot's physics ticks), the input
## of a tick, the actions, the sprites (spawn, delete, the touches of the hitGroups, offscreen), their functions, the view
## that follows a sprite, the shakes and the save data. Child of the HZ autoload (HZ.game).

var hz: Node

# ---------------------------------------------------------------------------------------------- the loop (§5)

## The card the counts and the pause belong to
var card: HZCard = null
## Ticks run on this card and their seconds (the frameCount, the gameTime)
var frames := 0
var seconds := 0.0
var paused := false
## The game's window is in the back (HZ's notifications)
var in_back := false
## A tick runs (its handlers): the next ones wait (dropped as HyperZebra drops those due while one is queued)
var _in_tick := false
## The game clock (seconds; still while the game is paused): the shakes
var clock := 0.0
## Tests drive the ticks themselves (step()), the physics ticks do nothing then
var manual := false
## The most ticks a late frame catches up (Scene3DStepper.MAX_CATCH_UP)
const MAX_CATCH_UP := 4
var _rate := 60.0


func _init(runtime: Node) -> void:
	hz = runtime
	name = "Game"


func _ready() -> void:
	Engine.max_physics_steps_per_frame = MAX_CATCH_UP
	process_physics_priority = -10


## The stepRate of the card shown (GameLoop.rate): its own, else its background's, else its 3D space's (60 unless set)
func rate_of(cd: HZCard) -> float:
	if cd == null:
		return 60.0
	var r := own_rate(cd)
	if r < 0:
		r = own_rate(hz.background_of() as HZBackground)
	if r < 0:
		var w := HZWorld3D.of(cd, false)
		r = w.step_rate if w != null else 60.0
	return r


## A card's or background's own stepRate, or -1: one a script set, else the one its 3D space saved as its own (HyperZebra
## keeps the stepRate with the 3D space's settings: GameLoop.rateSet)
func own_rate(o: HZLayer) -> float:
	if o == null:
		return -1.0
	if o.step_rate >= 0:
		return o.step_rate
	var w := HZWorld3D.of(o, false)
	if w != null:
		w.read()
		if w.own.has("steprate"):
			return w.step_rate
	return -1.0


func _rate_set(cd: HZCard) -> bool:
	return own_rate(cd) >= 0 or own_rate(hz.background_of() as HZBackground) >= 0


## The 3D nodes shown on the card: its background's space's, then its own (Scene3DPart.shownNodes of Scene3DWorld.shown)
func nodes3d(cd: HZCard) -> Array:
	var out := []
	for o in [hz.background_of() as HZBackground, cd]:
		var w := HZWorld3D.of(o, false) if o != null else null
		if w != null:
			w.read()
			out.append_array(w.nodes)
	return out


## The game stands still: paused (pause game), or its window is in the back and the stack's pauseWhenInactive says so (no
## message then; GameLoop.inactive)
func still() -> bool:
	return paused or in_back and bool(hz.stack_setting(&"pausewheninactive"))


## A new card shown: its counts, pause and input start again; what was spawned on the card left goes
func follow(cd: HZCard) -> void:
	if cd != card:
		card = cd
		frames = 0
		seconds = 0.0
		paused = false
		reset_input()
		_shake_cam = null
		_shake_whole = null
		_shake_count = 0
		if cd != null:
			hz.tweens.visit(cd) # (those of the card left that still go on end: TWEEN-SPEC-ja.md §5)
		HZFollow3D.visit(cd) # (the cameras that follow start again where they should be: FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
		hz.states.follow() # (the states of what is no longer shown stop counting: STATE-MACHINE-SPEC-ja.md §4.2)
	_follow_spawn(cd)


## Whether the card's game runs (GameLoop.pollCard): it shows 3D nodes, sprites (or animated tiles), a shake, a view
## settling, particles, or has a stepRate of its own; and there is something to step
func _runs(cd: HZCard) -> bool:
	if cd == null or still():
		return false
	var sprites := _any_own(cd)
	var camera := _camera_busy(cd) or emitters_busy(cd)
	if not sprites and not camera and not _rate_set(cd) and nodes3d(cd).is_empty():
		return false
	if not (rate_of(cd) > 0):
		return false
	if camera or sprites and (_moving(cd) or hit_groups(cd) != ""):
		return true
	# (the tweens of a card with sprites or nodes are stepped in its ticks)
	return not _targets(cd).is_empty() or not hz.tweens.none()


func _physics_process(delta: float) -> void:
	if manual or hz.stack == null or hz.this_card == null:
		return
	var cd: HZCard = hz.this_card
	follow(cd)
	if not still():
		clock += delta
	var r := rate_of(cd)
	if r > 0 and absf(r - _rate) > 0.001:
		_rate = r
		Engine.physics_ticks_per_second = maxi(1, int(round(r)))
	if _in_tick or hz._busy > 0:
		if not still():
			hz.tweens.wait_step() # (a handler waits: the properties go on, the messages are for later)
			hz.walks.wait_step()
		return
	if not _runs(cd):
		if not still():
			hz.tweens.step_alone(cd) # (a card whose game does not run: TWEEN-SPEC-ja.md §7.2)
			hz.states.timeouts_alone() # (STATE-MACHINE-SPEC-ja.md §15)
		return
	_tick(cd, 1.0 / r)


## One tick driven by a test (or the Game Monitor's step): the input given
func step(n: int = 1) -> void:
	var cd: HZCard = hz.this_card
	if cd == null:
		return
	follow(cd)
	for i in n:
		if still() or hz.this_card != cd or not _runs(cd) and hz.tweens.none() and not hz.states.pending():
			return
		var r := rate_of(cd) if rate_of(cd) > 0 else 60.0
		clock += 1.0 / r
		if _runs(cd):
			await _tick(cd, 1.0 / r)
		else:
			await hz.tweens.step_alone(cd)
			await hz.states.timeouts_alone()


## Where a tick's stepFrame goes: the 3D nodes whose script handles it (in their order), the sprites whose script or
## template handles it (in the shown order), then the card when its path does (GameLoop.targets)
func _targets(cd: HZCard) -> Array:
	var out: Array = []
	for n in nodes3d(cd):
		if hz._has_handler(n, "on_stepframe") or hz._has_handler(template_of(n), "on_stepframe"):
			out.append(n)
	for sp in shown(cd):
		if hz._has_handler(sp, "on_stepframe") or hz._has_handler(template_of(sp), "on_stepframe"):
			out.append(sp)
	if hz._handles(cd, &"stepframe"):
		out.append(cd)
	return out


## One step of dt seconds (GameLoop.tick, §5.2)
func _tick(cd: HZCard, dt: float) -> void:
	_in_tick = true
	# (a long loop in the handlers lets a frame be drawn after 8 ms of its own: the tick's time counts from here, not from
	# the frame before, else every repeat in a stepFrame would wait for the next frame, HZ.tick)
	hz._frame_start = Time.get_ticks_usec()
	var counted: bool = hz.stats != null and hz.stats.showing()
	var began := Time.get_ticks_usec()
	var targets := _targets(cd)
	var dt_text := seconds_text(dt)
	take_input(true)
	frames += 1
	seconds += dt
	for t in targets:
		if hz.this_card != cd or _stopped():
			break
		if t is HZSprite and not alive(t):
			continue
		if t is HZNode3D and (not is_instance_valid(t) or not t.is_shown()):
			continue
		await hz._system(t, &"stepFrame", [dt_text])
	# (the stateTimeouts due: after the stepFrames, before the tweens; an error ends the step, STATE-MACHINE-SPEC-ja.md §15)
	var going := true
	if hz.this_card == cd and not _stopped():
		going = await hz.states.timeouts()
	if going and hz.this_card == cd and not _stopped():
		await hz.tweens.step(cd) # (before what hits, follows and draws: TWEEN-SPEC-ja.md §7.2)
	if going and hz.this_card == cd and not _stopped():
		await hz.walks.step(cd) # (those that walk by themselves: PATHFINDING-2D-SPEC-ja.md §5)
	if going and hz.this_card == cd and not _stopped():
		await _after_steps(cd, dt)
	if counted:
		hz.stats.stepped(Time.get_ticks_usec() - began)
	in_tick = false
	_in_tick = false


func _stopped() -> bool:
	return false


## ④-⑫ of a step: the sprites move, the particles, the view, the touches, the tiles they came onto, what left the screen
func _after_steps(cd: HZCard, dt: float) -> void:
	step_sprites(cd, dt)
	step_emitters(cd, dt)
	follow_camera(cd, dt)
	HZFollow3D.poll(hz.view3d) # (the 3D cameras that follow, after what the step moved: FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
	_shake_step()
	step_picture_layers(cd, dt)
	for t in touches(cd):
		# (a sprite an earlier pair's handler deleted may be freed by now: not typed, alive tells)
		var a = t[1]
		var b = t[2]
		var msg := &"spriteHit" if t[0] else &"spriteHitEnd"
		for ab in [[a, b], [b, a]]:
			if hz.this_card != cd:
				return
			if not alive(ab[0]) or not alive(ab[1]):
				continue
			await hz._system(ab[0], msg, [long_id(ab[1])])
	var th := _tile_hits.duplicate()
	_tile_hits.clear()
	for h in th:
		if hz.this_card != cd:
			return
		if not alive(h[0]):
			continue
		await hz._system(h[0], &"spriteHitTile", [h[1], str(h[2]), str(h[3]), h[4]])
	for sp in offscreen(cd):
		if hz.this_card != cd:
			return
		if not alive(sp):
			continue
		await hz._system(sp, &"despawned", [])
		if alive(sp):
			remove_sprite(sp)
	if hz._view != null:
		hz._view.queue_redraw()


## Seconds as HyperZebra writes dt and the gameTime (6 decimals at most, no trailing zeros)
static func seconds_text(s: float) -> String:
	var t := "%.6f" % s
	while t.ends_with("0"):
		t = t.substr(0, t.length() - 1)
	return t.substr(0, t.length() - 1) if t.ends_with(".") else t


## pause game / resume game: gamePaused or gameResumed to the card when it changes
func set_paused(p: bool) -> void:
	var cd: HZCard = hz.this_card
	if cd == null:
		return
	if cd != card:
		follow(cd)
	if paused == p:
		return
	paused = p
	await hz._system(cd, &"gamePaused" if p else &"gameResumed")


func frame_count() -> int:
	return frames if card == hz.this_card else 0


func game_time() -> String:
	return seconds_text(seconds) if card == hz.this_card else "0"


# ---------------------------------------------------------------------------------------------- the input of a tick (§5.4)

## The keys as the keysDown counts them (TUtil.KEYS_DOWN_QUERY): 12 named ones, space, a-z, 0-9
const KEY_NAMES := ["left", "up", "right", "down", "return", "escape", "backspace", "delete", "shift", "control", "option", "command", "space"]
const KEY_CODES := [65361, 65362, 65363, 65364, 65293, 65307, 65288, 65535, 65505, 65507, 65513, 65511]
const KEY_CHARS := " abcdefghijklmnopqrstuvwxyz0123456789"
var _godot_keys: Array = []

## Tests: a Callable giving the input now ({keys: "0101…" (49), mouse: bool, loc: "h,v", pad: int, axes: Array})
var input_source: Callable

var keys := ""
var keys_before := ""
var mouse := false
var mouse_before := false
var mouse_loc := "0,0"
var pad := 0
var pad_before := 0
var pad_axes := PackedFloat64Array([0, 0, 0, 0, 0, 0, 0, 0])
var pad_axes_before := PackedFloat64Array([0, 0, 0, 0, 0, 0, 0, 0])
var in_tick := false
var _tapped := ""
var device := "keyboard"
## the fingers (id, h, v after another) and the touch controls held ([version, buttons, stick x, stick y]) of the tick: HZTouch
var fingers := PackedInt32Array()
var controls := PackedInt32Array([0, 0, 0, 0])
var controls_before := PackedInt32Array([0, 0, 0, 0])


func reset_input() -> void:
	keys = ""
	keys_before = ""
	mouse = false
	mouse_before = false
	pad = 0
	pad_before = 0
	pad_axes = PackedFloat64Array([0, 0, 0, 0, 0, 0, 0, 0])
	pad_axes_before = pad_axes
	in_tick = false
	_tapped = ""
	fingers = PackedInt32Array()
	controls = PackedInt32Array([0, 0, 0, 0])
	controls_before = controls


## The fingers now (HZTouch's; a test's touches)
func fingers_now() -> PackedInt32Array:
	var s := _source()
	if s.has("touches"):
		return PackedInt32Array(s.touches)
	return hz.touch.fingers_now() if hz.touch != null else PackedInt32Array()


## The touch controls held now (HZTouch's; a test's controls)
func controls_now() -> PackedInt32Array:
	var s := _source()
	if s.has("controls"):
		return PackedInt32Array(s.controls)
	return hz.touch.controls_now() if hz.touch != null else PackedInt32Array([0, 0, 0, 0])


func _key_list() -> Array:
	if _godot_keys.is_empty():
		_godot_keys = [[KEY_LEFT], [KEY_UP], [KEY_RIGHT], [KEY_DOWN], [KEY_ENTER, KEY_KP_ENTER], [KEY_ESCAPE], [KEY_BACKSPACE],
			[KEY_DELETE], [KEY_SHIFT], [KEY_CTRL], [KEY_ALT], [KEY_META], [KEY_SPACE]]
		for i in range(1, KEY_CHARS.length()):
			var c := KEY_CHARS[i]
			_godot_keys.append([OS.find_keycode_from_string(c.to_upper())])
	return _godot_keys


func _source() -> Dictionary:
	if input_source.is_valid():
		return input_source.call()
	return {}


## The keys held now, as '0'/'1' in the keysDown order
func held_now() -> String:
	var s := _source()
	if s.has("keys"):
		var k: String = s.keys
		return k.rpad(KEY_CHARS.length() + 12, "0")
	var out := ""
	for codes in _key_list():
		var on := false
		for c in codes:
			if Input.is_key_pressed(c):
				on = true
		out += "1" if on else "0"
	return out


func mouse_now() -> bool:
	var s := _source()
	if s.has("mouse"):
		return bool(s.mouse)
	return Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT)


func mouse_loc_now() -> String:
	var s := _source()
	if s.has("loc"):
		return str(s.loc)
	var c: HZCard = hz.this_card
	if c == null:
		return "0,0"
	var p := c.get_local_mouse_position()
	return "%d,%d" % [int(p.x), int(p.y)]


## The pad buttons (bits: buttons 1-32, the hat as 32-35) and axes of the first controller
const PAD_BUTTONS := [JOY_BUTTON_A, JOY_BUTTON_B, JOY_BUTTON_X, JOY_BUTTON_Y, JOY_BUTTON_LEFT_SHOULDER,
	JOY_BUTTON_RIGHT_SHOULDER, -1, -1, JOY_BUTTON_BACK, JOY_BUTTON_START, JOY_BUTTON_LEFT_STICK, JOY_BUTTON_RIGHT_STICK,
	JOY_BUTTON_GUIDE]
const PAD_AXES := [JOY_AXIS_LEFT_X, JOY_AXIS_LEFT_Y, JOY_AXIS_RIGHT_X, JOY_AXIS_RIGHT_X, JOY_AXIS_RIGHT_Y, JOY_AXIS_RIGHT_Y,
	JOY_AXIS_TRIGGER_LEFT, JOY_AXIS_TRIGGER_RIGHT]


func pad_now() -> int:
	var s := _source()
	if s.has("pad"):
		return int(s.pad)
	var pads := Input.get_connected_joypads()
	if pads.is_empty():
		return 0
	var d: int = pads[0]
	var bits := 0
	for i in PAD_BUTTONS.size():
		if PAD_BUTTONS[i] >= 0 and Input.is_joy_button_pressed(d, PAD_BUTTONS[i]):
			bits |= 1 << i
	if Input.get_joy_axis(d, JOY_AXIS_TRIGGER_LEFT) > 0.5:
		bits |= 1 << 6
	if Input.get_joy_axis(d, JOY_AXIS_TRIGGER_RIGHT) > 0.5:
		bits |= 1 << 7
	for k in [[JOY_BUTTON_DPAD_UP, 32], [JOY_BUTTON_DPAD_RIGHT, 33], [JOY_BUTTON_DPAD_DOWN, 34], [JOY_BUTTON_DPAD_LEFT, 35]]:
		if Input.is_joy_button_pressed(d, k[0]):
			bits |= 1 << k[1]
	return bits


func pad_axes_now() -> PackedFloat64Array:
	var s := _source()
	if s.has("axes"):
		return PackedFloat64Array(s.axes)
	var out := PackedFloat64Array([0, 0, 0, 0, 0, 0, 0, 0])
	var pads := Input.get_connected_joypads()
	if pads.is_empty():
		return out
	for i in 8:
		out[i] = Input.get_joy_axis(pads[0], PAD_AXES[i])
	return out


## A key went down (the player's key event): a key let go before the next tick still reads as pressed there
func note_keys() -> void:
	var now := held_now()
	if _tapped.length() != now.length():
		_tapped = now
		return
	var t := ""
	for i in now.length():
		t += "1" if now[i] == "1" or _tapped[i] == "1" else "0"
	_tapped = t


## A tick starts (first: the first step of a frame; catch-up steps see nothing pressed or released)
func take_input(first: bool) -> void:
	if first:
		var now := held_now()
		if _tapped.length() == now.length():
			var t := ""
			for i in now.length():
				t += "1" if now[i] == "1" or _tapped[i] == "1" else "0"
			now = t
		_tapped = ""
		var down := mouse_now()
		keys_before = now if keys == "" else keys
		mouse_before = down if keys == "" else mouse
		var p := pad_now()
		pad_before = p if keys == "" else pad
		keys = now
		mouse = down
		mouse_loc = mouse_loc_now()
		pad = p
		pad_axes_before = pad_axes
		pad_axes = pad_axes_now()
		fingers = fingers_now()
		controls_before = controls
		controls = controls_now()
	else:
		keys_before = keys
		mouse_before = mouse
		pad_before = pad
		pad_axes_before = pad_axes
		controls_before = controls
	in_tick = true
	_note_device()
	hz.dialogue.released()


func key_bit(k: int, before: bool) -> bool:
	if not in_tick:
		var n := held_now()
		return k < n.length() and n[k] == "1"
	var bits := keys_before if before else keys
	return k < bits.length() and bits[k] == "1"


func mouse_bit(before: bool) -> bool:
	return (mouse_before if before else mouse) if in_tick else mouse_now()


func pad_bits(before: bool) -> int:
	return (pad_before if before else pad) if in_tick else pad_now()


func pad_axis_values(before: bool) -> PackedFloat64Array:
	return (pad_axes_before if before else pad_axes) if in_tick else pad_axes_now()


## The key a function names (GameInput.key): its place in the keysDown order, or -1
func key_index(name: String) -> int:
	var k := name.strip_edges().to_lower()
	if k == "":
		return -1
	if k.length() == 1:
		var i := KEY_CHARS.find(k)
		return 12 + i if i >= 0 else -1
	if k.is_valid_int() and k.length() < 9:
		var code := k.to_int()
		var j := KEY_CODES.find(code)
		if j >= 0:
			return j
		if code < 128:
			var c := String.chr(code)
			var i := KEY_CHARS.find(c)
			return 12 + i if i >= 0 else -1
		return -1
	match k:
		"esc":
			k = "escape"
		"ctrl":
			k = "control"
		"alt":
			k = "option"
		"cmd":
			k = "command"
	var n := KEY_NAMES.find(k)
	return n if n >= 0 else -1


## The place of a key of the keyboard in the keysDown order, or -1
func key_place(code: int) -> int:
	var all := _key_list()
	for i in all.size():
		if code in all[i]:
			return i
	return -1


## A pad button by number (1-32) or a direction of the hat: its bit, or 0
static func pad_bit(name: String) -> int:
	var k := name.strip_edges().to_lower()
	if k.begins_with("hat "):
		k = k.substr(4).strip_edges()
	if k.begins_with("button "):
		k = k.substr(7).strip_edges()
	match k:
		"up":
			return 1 << 32
		"right":
			return 1 << 33
		"down":
			return 1 << 34
		"left":
			return 1 << 35
	if k.is_valid_int():
		var n := k.to_int()
		if n >= 1 and n <= 32:
			return 1 << (n - 1)
	return 0


const AXES := ["x", "y", "z", "rx", "ry", "rz", "lt", "rt"]


func _note_device() -> void:
	if keys.length() == keys_before.length():
		for i in keys.length():
			if keys[i] == "1" and keys_before[i] != "1":
				device = "keyboard"
				break
	if (pad & ~pad_before) != 0:
		device = "pad"
	else:
		for i in pad_axes.size():
			var was: float = pad_axes_before[i] if i < pad_axes_before.size() else 0.0
			if absf(pad_axes[i]) > 0.5 and absf(was) <= 0.5:
				device = "pad"
				break
	if mouse and not mouse_before:
		device = "mouse"
	if controls.size() >= 4 and controls_before.size() >= 4 and ((controls[1] & ~controls_before[1]) != 0
			or (controls[2] != 0 or controls[3] != 0) and controls_before[2] == 0 and controls_before[3] == 0):
		device = "touch"


# ---------------------------------------------------------------------------------------------- actions (INPUT-TOUCH-PWA-SPEC-ja.md §3)

const STANDARD_ACTIONS := "left: left, a, pad left, pad x-, touch\nright: right, d, pad right, pad x+, touch\nup: up, w, pad up, pad y-, touch\ndown: down, s, pad down, pad y+, touch\nmove x: left right, a d, pad left right, pad x, touch\nmove y: up down, w s, pad up down, pad y, touch\nok: space, z, return, pad 1, touch, \"OK\"\ncancel: x, escape, backspace, pad 2, touch, \"Cancel\"\nstart: p, pad 10, \"Start\"\nlook x: pad rx\nlook y: pad ry"
const DEAD_ZONE := 0.2
enum {B_KEY, B_KEYS, B_PAD, B_PADS, B_PAD_SIDE, B_PAD_AXIS, B_MOUSE}
var _actions: Variant = null
var _actions_error := ""
## the actions the scripts have read (key → true)
var read_actions := {}


static func action_key(name: String) -> String:
	var parts := name.strip_edges().to_lower().split(" ", false)
	return " ".join(parts)


## The lines of an action text: key → {name, line, bindings, label, touch, axis}; "" error or the error's text in [1]
func parse_actions(text: String) -> Array:
	var out := {}
	for raw in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		var line := raw.strip_edges()
		if line == "" or line.begins_with("--"):
			continue
		var colon := line.find(":")
		if colon <= 0:
			return [out, "An action is written as name: bindings (%s)" % line]
		var nm := " ".join(line.substr(0, colon).strip_edges().split(" ", false))
		var a := {"name": nm, "line": nm + ": " + line.substr(colon + 1).strip_edges(), "bindings": [], "label": "", "touch": false, "axis": false}
		var b := ""
		var quoted := false
		var parts: Array = []
		for c in line.substr(colon + 1):
			if c == "\"":
				quoted = not quoted
			if c == "," and not quoted:
				parts.append(b)
				b = ""
			else:
				b += c
		parts.append(b)
		for part in parts:
			var err := _binding(a, str(part).strip_edges())
			if err != "":
				return [out, err]
		out[action_key(nm)] = a
	return [out, ""]


func _binding(a: Dictionary, t: String) -> String:
	if t == "":
		return ""
	if t.begins_with("\""):
		a.label = t.replace("\"", "").strip_edges()
		return ""
	var lower := " ".join(t.to_lower().split(" ", false))
	if lower == "touch":
		a.touch = true
		return ""
	if lower == "mouse":
		a.bindings.append([B_MOUSE, 0, 0, 0, 0, 1])
		return ""
	if lower.begins_with("pad "):
		var w := lower.substr(4).strip_edges().split(" ", false)
		if w.size() == 1:
			var k: String = w[0]
			if k.ends_with("+") or k.ends_with("-"):
				var ax := AXES.find(k.substr(0, k.length() - 1))
				if ax < 0:
					return "No such controller axis in the action %s: %s" % [a.name, t]
				a.bindings.append([B_PAD_SIDE, ax, 0, 0, 0, 1 if k.ends_with("+") else -1])
				return ""
			var ax2 := AXES.find(k)
			if ax2 >= 6:
				a.bindings.append([B_PAD_SIDE, ax2, 0, 0, 0, 1])
				return ""
			if ax2 >= 0:
				a.bindings.append([B_PAD_AXIS, ax2, 0, 0, 0, 1])
				a.axis = true
				return ""
			var bit := pad_bit(k)
			if bit == 0:
				return "No such controller button in the action %s: %s" % [a.name, t]
			a.bindings.append([B_PAD, 0, 0, bit, 0, 1])
			return ""
		if w.size() == 2:
			var b1 := pad_bit(w[0])
			var b2 := pad_bit(w[1])
			if b1 == 0 or b2 == 0:
				return "No such controller button in the action %s: %s" % [a.name, t]
			a.bindings.append([B_PADS, 0, 0, b1, b2, 1])
			a.axis = true
			return ""
		return "Cannot read the binding of the action %s: %s" % [a.name, t]
	var ws := t.strip_edges().split(" ", false)
	if ws.size() == 1:
		var k := key_index(ws[0])
		if k < 0:
			return "No such key in the action %s: %s" % [a.name, t]
		a.bindings.append([B_KEY, k, 0, 0, 0, 1])
		return ""
	if ws.size() == 2:
		var k1 := key_index(ws[0])
		var k2 := key_index(ws[1])
		if k1 < 0 or k2 < 0:
			return "No such key in the action %s: %s" % [a.name, t]
		a.bindings.append([B_KEYS, k1, k2, 0, 0, 1])
		a.axis = true
		return ""
	return "Cannot read the binding of the action %s: %s" % [a.name, t]


## The stack's actions: the standard ones, those its own lines name replaced, its others after them
func actions() -> Dictionary:
	if _actions == null:
		var all: Dictionary = parse_actions(STANDARD_ACTIONS)[0]
		var own: Array = parse_actions(hz.stack.data.actions if hz.stack != null else "")
		for k in own[0]:
			all[k] = own[0][k]
		_actions = all
	return _actions


func _axis(v: PackedFloat64Array, i: int) -> float:
	var x: float = v[i] if i < v.size() else 0.0
	if absf(x) <= DEAD_ZONE:
		return 0.0
	return signf(x) * minf(1.0, (absf(x) - DEAD_ZONE) / (1.0 - DEAD_ZONE))


func _binding_value(b: Array, before: bool) -> float:
	match b[0]:
		B_KEY:
			return 1.0 if key_bit(b[1], before) else 0.0
		B_KEYS:
			return (1.0 if key_bit(b[2], before) else 0.0) - (1.0 if key_bit(b[1], before) else 0.0)
		B_PAD:
			return 1.0 if (pad_bits(before) & b[3]) != 0 else 0.0
		B_PADS:
			var p := pad_bits(before)
			return (1.0 if (p & b[4]) != 0 else 0.0) - (1.0 if (p & b[3]) != 0 else 0.0)
		B_PAD_SIDE:
			var v: float = _axis(pad_axis_values(before), b[1]) * b[5]
			return v if v > 0 else 0.0
		B_PAD_AXIS:
			return _axis(pad_axis_values(before), b[1])
		B_MOUSE:
			return 1.0 if mouse_bit(before) else 0.0
	return 0.0


func action_value(a: Dictionary, before: bool) -> float:
	var best := 0.0
	for b in a.bindings:
		var v := _binding_value(b, before)
		if absf(v) > absf(best):
			best = v
	if a.touch and hz.touch != null:
		# (the touch controls: the tick's picture inside a tick)
		var v: float = hz.touch.action_value(action_key(a.name), (controls_before if before else controls) if in_tick else controls_now())
		if absf(v) > absf(best):
			best = v
	return best


func action_held(a: Dictionary, before: bool) -> bool:
	return absf(action_value(a, before)) >= 0.5


## The action a function names, or the error's text
func action(name: Variant) -> Variant:
	var n := str(name).strip_edges()
	if n == "":
		return "needs an action"
	var k := action_key(n)
	var a = actions().get(k)
	if a == null:
		return hz._t("No such action: %s", "その操作はありません: %s") % n
	# (the actions the scripts read: the touch controls "auto" shows)
	read_actions[k] = true
	return a


static func _round4(v: float) -> float:
	var s := v * 10000.0
	var f := floor(s)
	return (f + (1.0 if s - f >= 0.5 else 0.0)) / 10000.0


# ---------------------------------------------------------------------------------------------- functions (§5.4, SpriteWords)

const FUNCTIONS := ["keyheld", "keypressed", "keyreleased", "mouseheld", "mousepressed", "mousereleased", "framemouseloc",
	"padheld", "padpressed", "padreleased", "padaxis", "gamepaused", "framecount", "gametime", "touches", "touchloc",
	"actionheld", "actionpressed", "actionreleased", "actionaxis", "actionvector", "actiondevice",
	"spritesat", "spritesin", "spritesof", "nearestsprite", "spritehits", "spritestouch", "clicksprite",
	"tileat", "tiletypeat", "solidat", "cellat", "cellrect", "tilemapfromtext", "stageloc", "cardloc",
	"savedvalue", "savedata", "saveslot", "saveslots", "tweens", "soundchannels", "currentdialogue", "walkpath2d", "walkpoint2d", "cellpath", "cellreach"]


## A game function's value; [error text] when it fails; null when the name is not one
func function(m: HZMessage, name: String, args: Array) -> Variant:
	var p: Array = []
	for a in args:
		p.append(hz.str_of(a))
	match name:
		"keyheld", "keypressed", "keyreleased":
			if p.is_empty() or p[0].strip_edges() == "":
				return ["%s needs a key" % name]
			var k := key_index(p[0])
			if k < 0:
				return [hz._t("There is no key named %s", "%s という名前のキーはありません") % p[0]]
			if name == "keyheld":
				return key_bit(k, false)
			if not in_tick:
				return false
			var now := key_bit(k, false)
			var then := key_bit(k, true)
			return now and not then if name == "keypressed" else (not now and then)
		"mouseheld":
			return mouse if in_tick else mouse_now()
		"mousepressed":
			return in_tick and mouse and not mouse_before
		"mousereleased":
			return in_tick and not mouse and mouse_before
		"framemouseloc":
			return mouse_loc if in_tick else mouse_loc_now()
		"padheld", "padpressed", "padreleased":
			var bit := pad_bit(p[0] if not p.is_empty() else "")
			if bit == 0:
				return ["%s needs a button (1-32) or up, down, left, right" % name]
			var now := ((pad if in_tick else pad_now()) & bit) != 0
			if name == "padheld":
				return now
			var then := (pad_before & bit) != 0
			return in_tick and (now and not then if name == "padpressed" else not now and then)
		"padaxis":
			var k: String = p[0].strip_edges().to_lower() if not p.is_empty() else ""
			var i := AXES.find(k)
			if i < 0 and k.is_valid_int() and k.to_int() >= 1 and k.to_int() <= 8:
				i = k.to_int() - 1
			if i < 0:
				return ["padAxis needs an axis: x, y, z, rx, ry, rz, lt, rt"]
			var v := pad_axes if in_tick else pad_axes_now()
			return HZSprite.num(v[i] if i < v.size() else 0.0)
		"gamepaused":
			return paused
		"soundchannels":
			return hz.channels.list()
		"tweens":
			return hz.tweens.list()
		"currentdialogue":
			return hz.dialogue.property(name)
		"walkpath2d", "walkpoint2d", "cellpath", "cellreach":
			return walk_function(name, p)
		"framecount":
			return frame_count()
		"gametime":
			return game_time()
		"touches":
			return HZTouch.touches_text(fingers if in_tick else fingers_now())
		"touchloc":
			if p.is_empty() or not p[0].strip_edges().is_valid_int():
				return [hz._t("%s needs a finger's number", "%s には指の番号が要ります") % "touchLoc"]
			return HZTouch.touch_loc(fingers if in_tick else fingers_now(), p[0].strip_edges().to_int())
		"actiondevice":
			return device
		"actionheld", "actionpressed", "actionreleased", "actionaxis":
			var a = action(p[0] if not p.is_empty() else "")
			if a is String:
				return [a]
			if hz.dialogue.taken(a.name):
				return "0" if name == "actionaxis" else false
			match name:
				"actionheld":
					return action_held(a, false)
				"actionpressed":
					return in_tick and action_held(a, false) and not action_held(a, true)
				"actionreleased":
					return in_tick and not action_held(a, false) and action_held(a, true)
			return HZSprite.num(_round4(action_value(a, false)))
		"actionvector":
			var n: String = p[0].strip_edges() if not p.is_empty() else ""
			if n == "":
				return ["actionVector needs an action"]
			var ax = action(n + " x")
			var ay = action(n + " y")
			if ax is String:
				return [ax]
			if ay is String:
				return [ay]
			var x := 0.0 if hz.dialogue.taken(ax.name) else action_value(ax, false)
			var y := 0.0 if hz.dialogue.taken(ay.name) else action_value(ay, false)
			var l := sqrt(x * x + y * y)
			if l > 1:
				x /= l
				y /= l
			return HZSprite.num(_round4(x)) + "," + HZSprite.num(_round4(y))
		"savedvalue", "savedata", "saveslot", "saveslots":
			return save_function(name, p)
		"tileat", "tiletypeat", "solidat", "cellat", "cellrect", "tilemapfromtext", "stageloc", "cardloc":
			return tile_function(name, p)
	return sprite_function(name, p)


# ---------------------------------------------------------------------------------------------- ways (PATHFINDING-2D-SPEC-ja.md §3.4, §3.5)

## The numbers among the parameters from one on, so many (a point or a cell may be one parameter: "3,4"), and the next
## parameter: [values, at]; an error's text
func _walk_numbers(p: Array, from: int, count: int, usage: String) -> Variant:
	var v := PackedFloat64Array()
	var at := from
	while v.size() < count:
		if at >= p.size():
			return usage
		for s: String in p[at].split(","):
			if v.size() == count:
				return usage
			if not s.strip_edges().is_valid_float():
				return hz._t("Expected a number here: %s", "ここには数が要ります: %s") % s
			v.append(s.strip_edges().to_float())
		at += 1
	return [v, at]


## walkPath2D, walkPoint2D, cellPath, cellReach (Walk2DWords.run): the value, or [error]
func walk_function(name: String, p: Array) -> Variant:
	if name == "walkpoint2d":
		var usage: String = hz._t("Use walkPoint2D(x, y [, width, height])", "walkPoint2D(x, y [, 幅, 高さ]) と書いてください")
		var n = _walk_numbers(p, 0, 2, usage)
		if n is String:
			return [n]
		var size := PackedFloat64Array([0, 0])
		if n[1] < p.size():
			var more = _walk_numbers(p, n[1], 2, usage)
			if more is String:
				return [more]
			size = more[0]
		return hz.walks.point(n[0][0], n[0][1], size[0], size[1])
	var usage: String = hz._t("Use walkPath2D(sprite, x, y)", "walkPath2D(スプライト, x, y) と書いてください")
	if name == "cellpath":
		usage = hz._t("Use cellPath(map, column, row, toColumn, toRow [, walls [, 4 or 8]])",
			"cellPath(地図, 列, 行, 行き先の列, 行き先の行 [, 壁の字 [, 4 か 8]]) と書いてください")
	elif name == "cellreach":
		usage = hz._t("Use cellReach(map, column, row, steps [, walls [, 4 or 8]])",
			"cellReach(地図, 列, 行, 歩数 [, 壁の字 [, 4 か 8]]) と書いてください")
	if p.size() < 2:
		return [usage]
	var n = _walk_numbers(p, 1, {"walkpath2d": 2, "cellpath": 4, "cellreach": 3}[name], usage)
	if n is String:
		return [n]
	if name == "walkpath2d":
		var sp := sprite_of_text(p[0])
		if sp == null:
			return [hz._t("No such sprite: %s", "そのスプライトはありません: %s") % p[0]]
		return hz.walks.path(sp, n[0][0], n[0][1])
	var ways := 4
	var w: String = p[n[1] + 1].strip_edges() if n[1] + 1 < p.size() else ""
	if w == "8":
		ways = 8
	elif w != "" and w != "4":
		return [hz._t("The ways to step are 4 or 8: %s", "進む向きの数は 4 か 8 です: %s") % w]
	var g := HZPathGrid2D.board(p[0], p[n[1]] if n[1] < p.size() and p[n[1]] != "" else "#")
	if g == null:
		return [hz._t("This map is too big to walk on: %s cells at most", "この地図は大きすぎて歩く道を探せません。マスは %s までです") % str(HZPathGrid2D.MAX_CELLS)]
	var c := PackedInt32Array()
	for x in n[0]:
		c.append(int(floorf(x)))
	return g.cell_path(c[0], c[1], c[2], c[3], ways) if name == "cellpath" else g.cell_reach(c[0], c[1], c[2], ways)


# ---------------------------------------------------------------------------------------------- sprites (§3, §4)

## The Sprites node of a card or background (its sprites, tile layers, picture layers and emitters, in their order)
static func holder(layer: Node) -> Node:
	if layer == null:
		return null
	return layer.get_node_or_null(^"Sprites")


func _holder_made(layer: Node) -> Node:
	var h := holder(layer)
	if h == null:
		h = Node2D.new()
		h.name = "Sprites"
		layer.add_child(h)
	if not Engine.is_editor_hint():
		h.visible = false
	return h


## A card's or background's sprites, in their order (their numbers)
func sprites_of(layer: Node) -> Array:
	var out: Array = []
	var h := holder(layer)
	if h == null:
		return out
	for k in h.get_children():
		if k is HZSprite and not k.dead:
			out.append(k)
	return out


## The sprites the card shows, bottom first: the background's then the card's, sorted by depth (ties kept)
func shown(cd: HZCard) -> Array:
	var out: Array = []
	if cd == null:
		return out
	var bg = hz.background_of() if cd == hz.this_card else null
	if bg != null:
		out.append_array(sprites_of(bg))
	out.append_array(sprites_of(cd))
	if out.size() < 2:
		return out
	# (by depth, ties in their order: already so most of the time; else each depth's sprites in their order, the depths sorted)
	var last: float = out[0].depth
	var in_order := true
	for sp in out:
		if sp.depth < last:
			in_order = false
			break
		last = sp.depth
	if in_order:
		return out
	var at := {}
	for sp in out:
		var d: float = sp.depth
		if at.has(d):
			at[d].append(sp)
		else:
			at[d] = [sp]
	var depths := at.keys()
	depths.sort()
	var sorted: Array = []
	for d in depths:
		sorted.append_array(at[d])
	return sorted


func _any_own(cd: HZCard) -> bool:
	if not sprites_of(cd).is_empty():
		return true
	var bg = hz.background_of()
	if bg != null and not sprites_of(bg).is_empty():
		return true
	return tiles_animated(cd)


func _moving(cd: HZCard) -> bool:
	for sp in shown(cd):
		if sp.vx != 0 or sp.vy != 0 or sp.tile_collide:
			return true
		if sp.animation != "" and sp.frame == 0:
			var a := animation(sp.animation)
			if a != null and a.plays(sp):
				return true
	return tiles_animated(cd) or hz.walks.on(cd)


func alive(sp: Variant) -> bool:
	return is_instance_valid(sp) and sp is HZSprite and not sp.dead and sp.get_parent() != null


## The sprite's long id: card sprite id 3 of card id 3001 of stack "Game"
func long_id(sp: HZSprite) -> String:
	var o := sp.owner_layer()
	var word := "bkgnd" if o is HZBackground else "card"
	return word + " sprite id " + str(sp.hz_id) + " of " + _owner_long_id(o)


func _owner_long_id(o: Node) -> String:
	var s: String = hz._name_of(hz.stack, "long")
	if o is HZCard:
		return "card id " + str(o.hz_id) + " of " + s
	if o is HZBackground:
		return "bkgnd id " + str(o.hz_id) + " of " + s
	return s


## A sprite of the card shown by name, number or id (its own, else its background's unless one is named)
func find_sprite(key: Variant, by_id: bool, layer: String = "") -> HZSprite:
	var cd: HZCard = hz.this_card
	if cd == null:
		return null
	var r: String = hz.str_of(key).strip_edges()
	if layer != "background":
		var s := _find_in(cd, r, by_id)
		if s != null:
			return s
	if layer != "card":
		return _find_in(hz.background_of(), r, by_id)
	return null


func _find_in(owner: Node, r: String, by_id: bool) -> HZSprite:
	if owner == null:
		return null
	var list := sprites_of(owner)
	if by_id:
		for s in list:
			if str(s.hz_id) == r:
				return s
		return null
	for s in list:
		if s.hz_name.to_lower() == r.to_lower():
			return s
	if r != "" and r.length() < 9 and r.is_valid_int():
		var n := r.to_int()
		if n >= 1 and n <= list.size():
			return list[n - 1]
	return null


## A sprite in a text: [card|bkgnd] [sprite] <"name"|number|id n> [of …] (a long id, a name alone: spriteHits("Hero", "star"));
## null: none (SpriteWords.sprite)
func sprite_of_text(text: String) -> HZSprite:
	var t := text.strip_edges()
	var lower := t.to_lower()
	var layer := ""
	for w in ["card ", "cd "]:
		if lower.begins_with(w):
			layer = "card"
			t = t.substr(w.length()).strip_edges()
			lower = t.to_lower()
	for w in ["bkgnd ", "background ", "bg "]:
		if lower.begins_with(w):
			layer = "background"
			t = t.substr(w.length()).strip_edges()
			lower = t.to_lower()
	if lower.begins_with("sprite "):
		t = t.substr(7).strip_edges()
		lower = t.to_lower()
	var by_id := lower.begins_with("id ")
	if by_id:
		t = t.substr(3).strip_edges()
	var key := ""
	if t.begins_with("\""):
		var e := t.find("\"", 1)
		key = t.substr(1) if e < 0 else t.substr(1, e - 1)
	else:
		var sp := t.find(" ")
		key = t if sp < 0 else t.substr(0, sp)
	return find_sprite(key, by_id, layer)


func _next_serial() -> int:
	_serial += 1
	return _serial


var _serial := 0


## A sprite's serial, given when first needed
func serial_of(sp: HZSprite) -> int:
	if sp.serial == 0:
		sp.serial = _next_serial()
	return sp.serial


# ---- spawned things (§4.1)

const SPAWN_IDS := 1000000
const MAX_SPAWNED := 20000
var _spawned: Array = []
var _visit: HZCard = null
var _next_spawn := SPAWN_IDS
var _hits := {}


func _follow_spawn(cd: HZCard) -> void:
	if cd == _visit:
		return
	# (a copy: remove_sprite and remove_emitter take theirs out of the list)
	for o in _spawned.duplicate():
		# (one already gone, an emitter that ended: asked what it is, it would stop this here, every frame)
		if not is_instance_valid(o):
			continue
		if o is HZSprite and not o.dead:
			remove_sprite(o, true)
		elif o is HZEmitter2D:
			remove_emitter(o, true)
		elif o is HZNode3D and o.world() != null:
			o.world().remove_node(o)
		elif o is HZPart:
			remove_part(o)
	_spawned.clear()
	_hits.clear()
	_tile_hits.clear()
	_tiles_on.clear()
	_visit = cd
	_next_spawn = SPAWN_IDS
	emitters_visit(cd)


func spawn_limit() -> int:
	return int(hz.stack_setting(&"spawnlimit"))


## The next id of a spawned thing (the spawnLimit checked): -1 when there are too many
func spawn_id() -> int:
	if _spawned.size() >= spawn_limit():
		return -1
	var id := _next_spawn
	_next_spawn += 1
	return id


func note_spawned(o: Node) -> void:
	_spawned.append(o)


func spawned_now() -> Array:
	return _spawned.duplicate()


## spawn sprite: a sprite of the owner made from a template2D (else a plain one in the middle of the card); null: too many
func spawn_sprite(owner: Node, sprite_name: String, template_id: int) -> HZSprite:
	follow(hz.this_card)
	var id := spawn_id()
	if id < 0:
		return null
	var sp := _from_template(template_id) if template_id != 0 else HZSprite.new()
	sp.hz_id = id
	sp.hz_name = sprite_name
	sp.spawned = true
	if template_id == 0:
		sp.x = hz.stack.data.card_size.x / 2.0
		sp.y = hz.stack.data.card_size.y / 2.0
	_holder_made(owner).add_child(sp)
	note_spawned(sp)
	depth_changed()
	return sp


## duplicate sprite: a kept copy over it with the next id, with its name, values, template and script (OSprite.copy)
func duplicate_sprite(sp: HZSprite) -> HZSprite:
	var owner := sp.owner_layer()
	if owner == null:
		return null
	# (made by its script: the handlers the export gave it)
	var gd: Script = sp.get_script()
	var c: HZSprite = gd.new()
	sp.copy_values_to(c)
	c.hz_id = next_id(owner)
	c.hz_name = sp.hz_name
	c.template_id = sp.template_id
	if sp.has_meta(&"hz_script_text"):
		c.set_meta(&"hz_script_text", sp.get_meta(&"hz_script_text"))
	_holder_made(owner).add_child(c)
	depth_changed()
	return c


## A button, field or shape spawn made, taken off its card without a message (SpriteLayer.remove)
func remove_part(p: HZPart) -> void:
	_spawned.erase(p)
	if p.get_parent() != null:
		p.get_parent().remove_child(p)
	hz.free_node(p)


## create sprite: a kept one with the next id of the owner
func create_sprite(owner: Node, sprite_name: String, template_id: int) -> HZSprite:
	var sp := _from_template(template_id) if template_id != 0 else HZSprite.new()
	sp.hz_id = next_id(owner)
	sp.hz_name = sprite_name
	if template_id == 0:
		sp.x = hz.stack.data.card_size.x / 2.0
		sp.y = hz.stack.data.card_size.y / 2.0
	_holder_made(owner).add_child(sp)
	depth_changed()
	return sp


## The next id of an owner's sprites, tile layers, picture layers and emitters, counted together (SpriteLayer.nextId)
func next_id(owner: Node) -> int:
	var id: int = owner.last_sprite_id + 1
	var h := holder(owner)
	if h != null:
		for k in h.get_children():
			if (k is HZSprite and not k.spawned) or (k is HZEmitter2D and not k.spawned) or k is HZTileLayer or k is HZPictureLayer2D:
				id = maxi(id, int(k.hz_id) + 1)
	owner.last_sprite_id = id
	return id


func _from_template(template_id: int) -> HZSprite:
	var t := _template2d(template_id)
	var sp: HZSprite = null
	if t.has("scene"):
		var scene := load(t.scene) as PackedScene
		if scene != null:
			sp = scene.instantiate() as HZSprite
	elif t.has("made"):
		sp = HZSprite.new()
		(t.made as HZTemplate).sprite.copy_values_to(sp)
	if sp == null:
		sp = HZSprite.new()
	sp.template_id = template_id
	sp.hz_name = ""
	sp.spawned = false
	return sp


## A sprite deleted: out of its owner now, its node freed at the end of the frame
func remove_sprite(sp: HZSprite, quiet: bool = false) -> void:
	if sp.dead:
		return
	sp.dead = true
	var p := sp.get_parent()
	if p != null:
		p.remove_child(sp)
	_spawned.erase(sp)
	if not quiet and not sp.spawned:
		var o = p.get_parent() if p != null else null
		if o != null:
			hz.changes.dirty = true
	hz.free_node(sp)


## delete sprite (and delete me, other): a spawned one gets despawned first
func delete_sprite(sp: HZSprite) -> void:
	if sp.spawned:
		await hz._system(sp, &"despawned", [])
	if alive(sp):
		remove_sprite(sp)


## delete spawned: everything spawn made on this card, in the order made, the buttons, fields and shapes last (no
## deleteButton or deleteField: SpriteLayer.removeParts)
func delete_spawned() -> void:
	var all := _spawned.duplicate()
	for o in all:
		if not is_instance_valid(o):
			continue
		if o is HZSprite and alive(o):
			await delete_sprite(o)
		elif o is HZEmitter2D:
			remove_emitter(o)
		elif o is HZNode3D and o.world() != null:
			o.world().delete_node(o)
	for o in all:
		if is_instance_valid(o) and o is HZPart and not hz.is_leaving(o):
			remove_part(o)
	_spawned = _spawned.filter(func(o): return is_instance_valid(o) and not (o is HZNode3D and hz.is_leaving(o)))


## delete sprites of group g: the spawned ones of the group
func delete_group(g: String) -> void:
	if g.strip_edges() == "":
		return
	for sp in shown(hz.this_card):
		if sp.spawned and sp.in_group(g) and alive(sp):
			await delete_sprite(sp)


# ---- templates (§4.3)

var _template_objs := {}
## The stack's template2Ds in their order (null: not read yet): [{id, name, scene, script}] of the export, then those
## create template2D makes while the game runs: {id, name, made: its HZTemplate}
var _templates2d = null
## The last id a behavior or template got (OStack.lastBehaviorId: a deleted one's is not given again)
var _last_behavior_id := 0


func templates2d() -> Array:
	if _templates2d == null:
		_templates2d = []
		var d = hz.stack.data
		for i in d.template_ids.size():
			_templates2d.append({"id": int(d.template_ids[i]), "name": d.template_names[i], "scene": d.template_scenes[i],
				"script": d.template_scripts[i]})
	return _templates2d


func _template2d(id: int) -> Dictionary:
	for t in templates2d():
		if t.id == id:
			return t
	return {}


## The object of a template2D (its name, id, number and script: the template2D "Enemy"); null: no such template
func template2d_object(id: int) -> HZTemplate:
	var t := _template2d(id)
	if t.is_empty():
		return null
	if t.has("made"):
		return t.made
	var obj := _behavior_obj(id)
	if obj == null:
		# (an exported one with no script of its own)
		obj = HZTemplate.new()
		obj.hz_id = id
		obj.hz_name = t.name
		obj.name = "Template " + str(id)
		add_child(obj)
		_template_objs[id] = obj
	return obj


## The place of a template among the stack's template2Ds (from 1), 0: none of them (a template3D)
func template2d_number(t: HZTemplate) -> int:
	var all := templates2d()
	for i in all.size():
		if all[i].id == t.hz_id:
			return i + 1
	return 0


func rename_template2d(t: HZTemplate, nm: String) -> void:
	_template2d(t.hz_id).name = nm
	t.hz_name = nm


## Why a behavior or template cannot have the name (OBehavior.checkName: the stack's behaviors and templates have names of
## their own), "": it can
func behavior_name_refused(nm: String, but: HZTemplate = null) -> String:
	var n := nm.strip_edges()
	if n.is_empty():
		return HZ._t("A behavior needs a name", "ビヘイビアには名前が必要です")
	if n.contains("\n") or n.contains("\r") or n.contains("\""):
		return HZ._t("Behavior names cannot contain quotes or returns", "ビヘイビアの名前に引用符や改行は使えません")
	var lower := n.to_lower()
	var taken := false
	for x in hz.stack.data.behavior_names:
		taken = taken or str(x).to_lower() == lower
	for t in templates2d():
		taken = taken or (str(t.name).to_lower() == lower and (but == null or t.id != but.hz_id))
	for t in templates3d():
		taken = taken or (t.hz_name.to_lower() == lower and t != but)
	return HZ._t("There is already a behavior named %s" % n, "%s という名前のビヘイビアは既にあります" % n) if taken else ""


## The id of a new behavior or template (OBehavior.create)
func _next_behavior_id() -> int:
	var id: int = maxi(_last_behavior_id, hz.stack.data.last_behavior_id) + 1
	for x in hz.stack.data.behavior_ids:
		id = maxi(id, int(x) + 1)
	for t in templates2d():
		id = maxi(id, t.id + 1)
	for x in _template_objs:
		id = maxi(id, int(x) + 1)
	_last_behavior_id = id
	return id


## create template2D "name" from sprite …: a template of the sprite as it is now (SpriteLayer.makeTemplate); the sprite's
## script becomes the template's, and the sprite one made from it. The template, or the error's text
func make_template2d(nm: String, from: HZSprite) -> Variant:
	var n := nm if not nm.strip_edges().is_empty() else (from.hz_name if from.hz_name != "" else "Sprite")
	var why := behavior_name_refused(n)
	if why != "":
		return why
	var t := HZTemplate.new()
	t.hz_id = _next_behavior_id()
	t.hz_name = n.strip_edges()
	t.name = "Template " + str(t.hz_id)
	hz.set_script_text(t, hz.script_of(from))
	hz.set_script_text(from, "")
	t.sprite = HZSprite.new()
	from.copy_values_to(t.sprite)
	# (HyperZebra keeps it as text: its numbers with four decimals, ONode3D.num)
	for pr in t.sprite.get_property_list():
		if pr.usage & PROPERTY_USAGE_SCRIPT_VARIABLE and pr.usage & PROPERTY_USAGE_STORAGE:
			var v: Variant = t.sprite.get(pr.name)
			if v is float:
				t.sprite.set(pr.name, _four(v))
			elif v is PackedFloat64Array:
				for i in v.size():
					v[i] = _four(v[i])
				t.sprite.set(pr.name, v)
	add_child(t)
	_template_objs[t.hz_id] = t
	templates2d().append({"id": t.hz_id, "name": t.hz_name, "made": t})
	from.template_id = t.hz_id
	return t


static func _four(v: float) -> float:
	return floorf(v * 10000.0 + 0.5) / 10000.0


## delete template2D: not while kept sprites are made from it (OBehavior.delete; those spawned go with the card). "" or why not
func delete_template2d(t: HZTemplate) -> String:
	var users := PackedStringArray()
	for o in layers_using(hz.stack.data.template_ids.has(t.hz_id)):
		for sp in sprites_of(o):
			if sp.template_id == t.hz_id and not sp.spawned:
				users.append(("bkgnd" if o is HZBackground else "card") + " sprite " + ("\"" + sp.hz_name + "\"" if sp.hz_name != "" else "id " + str(sp.hz_id)))
	if not users.is_empty():
		return HZ._t("Behavior %s is still used by %s", "ビヘイビア %s は %s が使用中です") % [t.hz_name,
			", ".join(users.slice(0, 5)) + (", …" if users.size() > 5 else "")]
	templates2d().erase(_template2d(t.hz_id))
	_template_objs.erase(t.hz_id)
	hz.free_node(t)
	return ""


## The cards and backgrounds whose sprites and layers may use a template or tileset: those made so far, or every one (a
## template or tileset of the export: a card not shown yet may have it; HyperZebra has all the stack's cards at hand)
func layers_using(of_export: bool) -> Array:
	if of_export:
		for i in hz.stack.data.card_ids.size():
			hz._card_node(i)
	return hz.shared_bg.values() + hz.cards.values()


## The template2D object whose script runs for the sprite, or the template3D's for a 3D node (OBehavior.of; null: none)
func template_of(sp: Variant) -> HZTemplate:
	var id := 0
	if not is_instance_valid(sp):
		return null
	if sp is HZSprite:
		id = sp.template_id
	elif sp is HZNode3D:
		id = sp.behavior_id
	return null if id == 0 else _behavior_obj(id)


## The shared behavior of a button, field, shape or panel (its behavior_id): the object whose script runs for it after its
## own (OBehavior.of, TTalk.receiveInBehavior), the object's own one (its meta behavior_code), as each object has its own
## BehaviorCode with its own script locals; made the first time, let go when the behavior changes (OBehavior.assign); null:
## none, or an id the stack has no behavior for (messages pass by)
func behavior_of(obj: Variant) -> HZTemplate:
	if not is_instance_valid(obj) or not (obj is HZPart or obj is HZPanel):
		return null
	var id: int = obj.behavior_id
	var have = obj.get_meta(&"behavior_code") if obj.has_meta(&"behavior_code") else null
	if have != null and is_instance_valid(have) and have.hz_id == id:
		return have
	if have != null:
		obj.remove_meta(&"behavior_code")
		if is_instance_valid(have):
			hz.free_node(have)
	if id == 0:
		return null
	var made := _behavior_new(id)
	if made != null:
		obj.set_meta(&"behavior_code", made)
	return made


## Lets go of the behavior object a part or panel has (it is freed): HZPart, HZPanel on NOTIFICATION_PREDELETE
static func free_behavior(obj: Object) -> void:
	var have = obj.get_meta(&"behavior_code") if obj.has_meta(&"behavior_code") else null
	if have != null and is_instance_valid(have):
		have.queue_free()


## The object of the behavior with this id that the sprites and 3D nodes made from it share, made the first time
func _behavior_obj(id: int) -> HZTemplate:
	if _template_objs.has(id):
		return _template_objs[id]
	var obj := _behavior_new(id)
	_template_objs[id] = obj
	return obj


## A new object of the behavior with this id: a template2D's (stack data template_*) or a plain behavior's (behavior_*; one
## id space, as the stack's behaviors); null when it has no script
func _behavior_new(id: int) -> HZTemplate:
	var d = hz.stack.data
	var path := ""
	var nm := ""
	var t2 := _template2d(id)
	if not t2.is_empty():
		path = t2.get("script", "")
		nm = t2.name
	else:
		var i: int = d.behavior_ids.find(id)
		if i >= 0:
			path = d.behavior_scripts[i]
			nm = d.behavior_names[i]
	if path == "":
		return null
	var s := load(path) as Script
	if s == null:
		return null
	var obj: HZTemplate = s.new()
	obj.hz_id = id
	obj.hz_name = nm
	obj.name = "Template " + str(id)
	add_child(obj)
	return obj


## the behavior of a part or panel: the name of the behavior with this id, empty for none or one the stack has not
func behavior_name(id: int) -> String:
	if id == 0 or hz.stack == null:
		return ""
	var d = hz.stack.data
	var i: int = d.behavior_ids.find(id)
	if i >= 0:
		return d.behavior_names[i]
	var t2 := _template2d(id)
	if not t2.is_empty():
		return t2.name
	var t = _template_objs.get(id)
	return t.hz_name if t != null else ""


## set the behavior of a button, field, shape or panel to a behavior's name, or empty for none (OBehavior.setByName): "" or
## the error's text
func set_behavior(obj: Node, value: String) -> String:
	var v := value.strip_edges()
	if v.is_empty():
		obj.behavior_id = 0
		return ""
	var d = hz.stack.data
	var lower := v.to_lower()
	for i in d.behavior_ids.size():
		if d.behavior_names[i].to_lower() == lower:
			obj.behavior_id = d.behavior_ids[i]
			return ""
	for t in templates2d():
		if t.name.to_lower() == lower:
			return HZ._t("%s is a template2D: set the template of a sprite to it" % v, "%s は template2D です。スプライトの template に設定してください" % v)
	for t in templates3d():
		if t.hz_name.to_lower() == lower:
			return HZ._t("%s is a template3D: set the template of a model3D to it" % v, "%s は template3D です。model3D の template に設定してください" % v)
	return HZ._t("No such behavior: %s" % v, "そのようなビヘイビアはありません: %s" % v)


## The template3Ds, in the order made (create template3D …, while the game runs: Scene3DTemplates)
func templates3d() -> Array:
	var out := []
	for id in _template_objs:
		var t = _template_objs[id]
		if t != null and t.prototype != null:
			out.append(t)
	return out


## A template3D by name, id or number among them (Scene3DTemplates.find), or null
func find_template3d(ref: String, by_id: bool) -> HZTemplate:
	var r := ref.strip_edges()
	var all := templates3d()
	for t in all:
		if (str(t.hz_id) == r) if by_id else t.hz_name.to_lower() == r.to_lower():
			return t
	if not by_id and r.is_valid_int() and r.length() < 9:
		var k := r.to_int()
		if k >= 1 and k <= all.size():
			return all[k - 1]
	return null


## create template3D "name" from model3D …: a template of the model as it is now (Scene3DTemplates.make); the model's script
## becomes the template's, and the model one made from it. The template, or the error's text
func make_template3d(nm: String, from: HZNode3D) -> Variant:
	if from.kind != HZNode3D.MODEL:
		return HZ._t("A template3D is made from a model3D", "template3D はモデル(model3D)から作ります")
	var n := nm.strip_edges() if not nm.strip_edges().is_empty() else from.hz_name.strip_edges()
	var why := behavior_name_refused(n)
	if why != "":
		return why
	var id := _next_behavior_id()
	var t := HZTemplate.new()
	t.hz_id = id
	t.hz_name = n
	t.name = "Template " + str(id)
	hz.set_script_text(t, hz.script_of(from))
	var p := HZNode3D.new()
	p.hz_kind = "model"
	p.hz_id = from.hz_id
	p.hz_name = from.hz_name
	from.copy_values_to(p)
	t.prototype = p
	add_child(t)
	_template_objs[id] = t
	# (the script is the template's now)
	hz.set_script_text(from, "")
	from.behavior_id = id
	return t


## create model3D [name] from template3D …: a copy of its model with a new id, the name given (else the template's), its
## script the template's (Scene3DTemplates.instantiate); a stack's own preset gets its parts
func instantiate_template3d(t: HZTemplate, w: HZWorld3D, nm: String) -> HZNode3D:
	var n := w.add_node(HZNode3D.MODEL, nm if not nm.is_empty() else t.hz_name)
	t.prototype.copy_values_to(n)
	n.behavior_id = t.hz_id
	if not n.recipe.is_empty():
		var made := false
		for c in n.get_children():
			made = made or c is HZNode3D
		if not made:
			n.apply_recipe(n.recipe)
	n.changed()
	return n


## A template2D by name, number (among the template2Ds) or id ("template2D id 3", "id 3"): its id, 0 when none
func template_id_of(ref: String) -> int:
	var r := ref.strip_edges()
	var lower := r.to_lower()
	if lower.begins_with("template2d "):
		r = r.substr(11).strip_edges()
		lower = r.to_lower()
	var by_id := false
	if lower.begins_with("id "):
		by_id = true
		r = r.substr(3).strip_edges()
	if r.length() > 1 and r.begins_with("\"") and r.ends_with("\""):
		r = r.substr(1, r.length() - 2)
	var all := templates2d()
	for t in all:
		if by_id and str(t.id) == r or not by_id and t.name.to_lower() == r.to_lower():
			return t.id
	if not by_id and r.is_valid_int() and r.length() < 9:
		var n := r.to_int()
		if n >= 1 and n <= all.size():
			return all[n - 1].id
	return 0


func template_name(id: int) -> String:
	return _template2d(id).get("name", "") if hz.stack != null else ""


# ---- pictures

var _textures := {}


## A stack icon by name or id: its texture (null: none)
func icon_texture(ref: String) -> Texture2D:
	var k := ref.strip_edges().to_lower()
	if _textures.has(k):
		return _textures[k]
	var path = hz.stack.data.icons.get(k) if hz.stack != null else null
	var t: Texture2D = null
	if path != null:
		t = load(path) as Texture2D
	_textures[k] = t
	return t


var _animations := {}


## A stack animation by name or id (null: none, or not one it can read)
func animation(ref: String) -> HZAnimation:
	var k := ref.strip_edges().to_lower()
	if not _animations.has(k):
		var path = hz.stack.data.animations.get(k) if hz.stack != null else null
		_animations[k] = null if path == null else HZAnimation.read(FileAccess.get_file_as_bytes(path))
	return _animations[k]


## A colour as an author types it: r,g,b (0-255), a name, #RGB, #RRGGBB, #AARRGGBB; null when not one
func colour(text: String) -> Variant:
	var t := text.strip_edges()
	var it := t.split(",")
	if it.size() == 3 and it[0].strip_edges().is_valid_float() and it[1].strip_edges().is_valid_float() and it[2].strip_edges().is_valid_float():
		return Color8(clampi(int(round(it[0].to_float())), 0, 255), clampi(int(round(it[1].to_float())), 0, 255), clampi(int(round(it[2].to_float())), 0, 255))
	if t.begins_with("#"):
		var h := t.substr(1)
		if h.length() == 3:
			h = h[0] + h[0] + h[1] + h[1] + h[2] + h[2]
		if h.length() == 8:
			var c := Color.html("#" + h.substr(2) + h.substr(0, 2))
			return c
		if h.length() == 6 and h.is_valid_hex_number():
			return Color.html("#" + h)
		return null
	var c := Color.from_string(t.to_lower().replace(" ", ""), Color(0, 0, 0, 0))
	if c.a == 0 and t.to_lower() != "transparent":
		return null
	return c


# ---- each step: motion (§5.2 ④)

var _tile_hits: Array = []


func step_sprites(cd: HZCard, dt: float) -> void:
	var hit_layers = null
	for o in [hz.background_of(), cd]:
		if o == null:
			continue
		for s in sprites_of(o):
			if s.tile_collide:
				if hit_layers == null:
					hit_layers = tile_hit_layers(cd)
				tile_move(s, cd, s.vx * dt, s.vy * dt, hit_layers)
				tile_typed_hits(s, hit_layers)
			elif s.vx != 0 or s.vy != 0:
				s.x += s.vx * dt
				s.y += s.vy * dt
			if s.frame == 0 and s.animation != "":
				var a := animation(s.animation)
				if a != null and a.ends.size() > 1:
					s.animation_time += dt
	step_tiles(cd, dt)


# ---- touches (§3.4: the hitGroups)

## The card's hitGroups: its own, else its background's
func hit_groups(cd: HZCard) -> String:
	if cd.hit_groups != "":
		return cd.hit_groups
	var bg = hz.background_of()
	return bg.hit_groups if bg != null else ""


func _pair_key(a: HZSprite, b: HZSprite) -> int:
	var ha := serial_of(a)
	var hb := serial_of(b)
	return (ha << 32) | hb if ha <= hb else (hb << 32) | ha


## The touches that began and ended at this step: [began, a, b], the hitGroups pairs only, in the order found
func touches(cd: HZCard) -> Array:
	var out: Array = []
	var hg := hit_groups(cd)
	if hg.strip_edges() == "":
		_hits.clear()
		return out
	var now := {}
	# (the visible sprites of each group, in the shown order, and their hit boxes: once a step)
	var members := {}
	var rects := {}
	for sp in shown(cd):
		if not sp.visible:
			continue
		for g in sp.groups:
			if members.has(g):
				members[g].append(sp)
			else:
				members[g] = [sp]
	for pair in hg.split(","):
		var ab := pair.split(":")
		if ab.size() != 2 or ab[0].strip_edges() == "" or ab[1].strip_edges() == "":
			continue
		var as_: Array = members.get(ab[0].strip_edges().to_lower(), [])
		var bs: Array = members.get(ab[1].strip_edges().to_lower(), [])
		if as_.is_empty() or bs.is_empty():
			continue
		var b_rects: Array = []
		var biggest := 32.0
		for sp in bs:
			if not rects.has(sp):
				rects[sp] = sp.hit_rect()
			var r: PackedFloat64Array = rects[sp]
			b_rects.append(r)
			biggest = maxf(biggest, maxf(r[2] - r[0], r[3] - r[1]))
		var cell := minf(biggest, 4096.0)
		var grid := {}
		for i in bs.size():
			var r: PackedFloat64Array = b_rects[i]
			for gx in range(int(floor(r[0] / cell)), int(floor(r[2] / cell)) + 1):
				for gy in range(int(floor(r[1] / cell)), int(floor(r[3] / cell)) + 1):
					var key := Vector2i(gx, gy)
					if grid.has(key):
						grid[key].append(i)
					else:
						grid[key] = [i]
		for a in as_:
			if not rects.has(a):
				rects[a] = a.hit_rect()
			var ra: PackedFloat64Array = rects[a]
			for gx in range(int(floor(ra[0] / cell)), int(floor(ra[2] / cell)) + 1):
				for gy in range(int(floor(ra[1] / cell)), int(floor(ra[3] / cell)) + 1):
					var there = grid.get(Vector2i(gx, gy))
					if there == null:
						continue
					for i in there:
						var b: HZSprite = bs[i]
						if a == b:
							continue
						if meets(a, ra, b, b_rects[i]):
							var k := _pair_key(a, b)
							if not now.has(k):
								now[k] = [a, b]
	for k in now:
		if not _hits.has(k):
			out.append([true, now[k][0], now[k][1]])
	for k in _hits:
		if not now.has(k):
			out.append([false, _hits[k][0], _hits[k][1]])
	_hits = now
	return out


## Whether two sprites' hit shapes meet (boxes, or circles for hitShape circle)
static func meets(a: HZSprite, ra: PackedFloat64Array, b: HZSprite, rb: PackedFloat64Array) -> bool:
	if not (ra[0] < rb[2] and rb[0] < ra[2] and ra[1] < rb[3] and rb[1] < ra[3]):
		return false
	if not a.hit_circle and not b.hit_circle:
		return true
	if a.hit_circle and b.hit_circle:
		var dx := (ra[0] + ra[2] - rb[0] - rb[2]) / 2
		var dy := (ra[1] + ra[3] - rb[1] - rb[3]) / 2
		var r := minf(ra[2] - ra[0], ra[3] - ra[1]) / 2 + minf(rb[2] - rb[0], rb[3] - rb[1]) / 2
		return dx * dx + dy * dy < r * r
	var c: PackedFloat64Array = ra if a.hit_circle else rb
	var box: PackedFloat64Array = rb if a.hit_circle else ra
	var cx := (c[0] + c[2]) / 2
	var cy := (c[1] + c[3]) / 2
	var rad := minf(c[2] - c[0], c[3] - c[1]) / 2
	var nx := maxf(box[0], minf(cx, box[2]))
	var ny := maxf(box[1], minf(cy, box[3]))
	return (cx - nx) * (cx - nx) + (cy - ny) * (cy - ny) < rad * rad


static func _rects_meet(a: PackedFloat64Array, b: PackedFloat64Array) -> bool:
	return a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3]


## The sprites that left the screen with offscreen delete (§4.2): out of the card and its margin, where drawn
func offscreen(cd: HZCard) -> Array:
	var out: Array = []
	var size: Vector2i = hz.stack.data.card_size
	for o in [hz.background_of(), cd]:
		if o == null:
			continue
		for s in sprites_of(o):
			if not s.offscreen_delete:
				continue
			var b := screen_bounds(s, cd)
			var m: float = s.offscreen_margin
			if b[2] < -m or b[3] < -m or b[0] > size.x + m or b[1] > size.y + m:
				out.append(s)
	return out


## Where a sprite is drawn on the card (left, top, right, bottom): with the layer's scroll and zoom
func screen_bounds(s: HZSprite, cd: HZCard) -> PackedFloat64Array:
	var b := s.stage_bounds()
	var z := cd.sprite_zoom
	var vx := cd.sprite_scroll_x
	var vy := cd.sprite_scroll_y
	if z == 1:
		return PackedFloat64Array([b[0] - vx, b[1] - vy, b[2] - vx, b[3] - vy])
	return PackedFloat64Array([floor((b[0] - view_x(cd, 1)) * z), floor((b[1] - view_y(cd, 1)) * z), ceil((b[2] - view_x(cd, 1)) * z), ceil((b[3] - view_y(cd, 1)) * z)])


## The scroll a layer is drawn at: the layer's scroll times its parallax, at whole screen pixels with spritePixelSnap
func view_x(cd: HZCard, parallax: float) -> float:
	return _view(cd, cd.sprite_scroll_x * parallax)


func view_y(cd: HZCard, parallax: float) -> float:
	return _view(cd, cd.sprite_scroll_y * parallax)


func _view(cd: HZCard, v: float) -> float:
	if not cd.sprite_pixel_snap:
		return v
	var z := cd.sprite_zoom
	var s := v * z
	var f := floor(s)
	return (f + (1.0 if s - f >= 0.5 else 0.0)) / z


## The sprite a click at the card point goes to (the front one), or null
func sprite_at(cd: HZCard, px: float, py: float) -> HZSprite:
	var all := shown(cd)
	var p := card_to_stage(cd, px, py)
	for i in range(all.size() - 1, -1, -1):
		if all[i].hits_point(p.x, p.y):
			return all[i]
	return null


func card_to_stage(cd: HZCard, px: float, py: float) -> Vector2:
	var z := cd.sprite_zoom
	return Vector2(px / z + view_x(cd, 1), py / z + view_y(cd, 1))


var click_sprite: HZSprite = null


func sprite_function(name: String, p: Array) -> Variant:
	var cd: HZCard = hz.this_card
	match name:
		"clicksprite":
			return long_id(click_sprite) if alive(click_sprite) else ""
		"spritesat":
			if p.size() < 2 or not _nums_ok(p, 2):
				return ["Use spritesAt(h, v [, group])"]
			var g: String = p[2] if p.size() > 2 else ""
			var at := card_to_stage(cd, p[0].to_float(), p[1].to_float())
			var lines: PackedStringArray = []
			var all := shown(cd)
			for i in range(all.size() - 1, -1, -1):
				var s: HZSprite = all[i]
				if not s.in_group(g) or not s.visible:
					continue
				var pick := s.pickable
				s.pickable = true
				if s.hits_point(at.x, at.y):
					lines.append(long_id(s))
				s.pickable = pick
			return "\n".join(lines)
		"spritesin":
			if p.size() < 4 or not _nums_ok(p, 4):
				return ["Use spritesIn(left, top, right, bottom [, group])"]
			var l: float = p[0].to_float()
			var t: float = p[1].to_float()
			var r: float = p[2].to_float()
			var bt: float = p[3].to_float()
			var g: String = p[4] if p.size() > 4 else ""
			var box := PackedFloat64Array([minf(l, r), minf(t, bt), maxf(l, r), maxf(t, bt)])
			var lines: PackedStringArray = []
			for s in _front(cd):
				if s.in_group(g) and _rects_meet(s.hit_rect(), box):
					lines.append(long_id(s))
			return "\n".join(lines)
		"spritesof":
			if p.size() < 1:
				return ["Use spritesOf(group)"]
			var lines: PackedStringArray = []
			if p[0].strip_edges() != "":
				for s in _front(cd):
					if s.in_group(p[0]):
						lines.append(long_id(s))
			return "\n".join(lines)
		"nearestsprite":
			if p.size() < 3 or not _nums_ok(p, 2):
				return ["Use nearestSprite(h, v, group [, most])"]
			var h: float = p[0].to_float()
			var v: float = p[1].to_float()
			var most := INF
			if p.size() > 3 and p[3].strip_edges() != "":
				if not p[3].strip_edges().is_valid_float():
					return ["Expected a number here: " + p[3]]
				most = p[3].to_float()
			var best: HZSprite = null
			var best_d := most * most
			for s in shown(cd):
				if not s.in_group(p[2]):
					continue
				var d: float = (s.x - h) * (s.x - h) + (s.y - v) * (s.y - v)
				if d <= best_d:
					best_d = d
					best = s
			return long_id(best) if best != null else ""
		"spritehits":
			if p.size() < 1:
				return ["Use spriteHits(sprite [, group])"]
			var me := sprite_of_text(p[0])
			if me == null:
				return ["No such sprite: " + p[0]]
			var g: String = p[1] if p.size() > 1 else ""
			var mine := me.hit_rect()
			var lines: PackedStringArray = []
			for s in _front(cd):
				if s != me and s.in_group(g) and s.visible and meets(me, mine, s, s.hit_rect()):
					lines.append(long_id(s))
			return "\n".join(lines)
		"spritestouch":
			if p.size() < 2:
				return ["Use spritesTouch(sprite, sprite)"]
			var a := sprite_of_text(p[0])
			var b := sprite_of_text(p[1])
			if a == null:
				return ["No such sprite: " + p[0]]
			if b == null:
				return ["No such sprite: " + p[1]]
			return a != b and meets(a, a.hit_rect(), b, b.hit_rect())
	return null


func _nums_ok(p: Array, n: int) -> bool:
	for i in n:
		if not str(p[i]).strip_edges().is_valid_float():
			return false
	return true


func _front(cd: HZCard) -> Array:
	var all := shown(cd)
	all.reverse()
	return all


# ---- the layer's settings: card and background properties (§3.2)

const LAYER_PROPS := ["spritelayer", "spritescroll", "hitgroups", "spritezoom", "spritefollow", "camerashake",
	"spritefollowlag", "spritedeadzone", "spritelookahead", "spritepixelsnap", "spritebounds", "spritefollowrect", "steprate",
	"walkcell"]


## A card's or background's layer property, or null when the name is not one
func layer_property(o: HZLayer, p: String) -> Variant:
	var n := HZSprite.num
	match p:
		"spritelayer":
			return str(o.sprite_layer)
		"spritescroll":
			return n.call(o.sprite_scroll_x) + "," + n.call(o.sprite_scroll_y)
		"hitgroups":
			return o.hit_groups
		"spritezoom":
			return n.call(o.sprite_zoom)
		"spritefollow":
			return o.sprite_follow
		"camerashake":
			return shake_text() if o is HZCard else "0,0"
		"spritefollowlag":
			return n.call(o.follow_lag)
		"spritedeadzone":
			return n.call(o.deadzone_w) + "," + n.call(o.deadzone_h)
		"spritelookahead":
			return n.call(o.look_ahead_x) + "," + n.call(o.look_ahead_y)
		"spritepixelsnap":
			return "true" if o.sprite_pixel_snap else "false"
		"spritebounds":
			if o.sprite_bounds.size() != 4:
				return ""
			return n.call(o.sprite_bounds[0]) + "," + n.call(o.sprite_bounds[1]) + "," + n.call(o.sprite_bounds[2]) + "," + n.call(o.sprite_bounds[3])
		"spritefollowrect":
			if o.follow_rect.size() != 4:
				return ""
			return n.call(o.follow_rect[0]) + "," + n.call(o.follow_rect[1]) + "," + n.call(o.follow_rect[2]) + "," + n.call(o.follow_rect[3])
		"steprate":
			# (the card's own, else its background's, else its 3D space's: Scene3DWorld.property)
			var r := own_rate(o)
			if r < 0 and o is HZCard:
				r = own_rate(hz.background_of_card(o))
			if r < 0:
				var w := HZWorld3D.of(o, false)
				r = w.step_rate if w != null else 60.0
			return n.call(r)
		"walkcell":
			return n.call(hz.walks.cell_of(o) if o is HZCard else (o.walk_cell if o.walk_cell > 0 else HZWalk2D.DEFAULT_CELL))
	return null


## Sets a layer property: "" done, null not one, else the error's text
func set_layer_property(o: HZLayer, p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"spritelayer":
			if not v.is_valid_float():
				return "spriteLayer requires a number"
			o.sprite_layer = maxi(0, int(round(v.to_float())))
			if o == hz.this_card:
				place_view(o)
			return ""
		"spritezoom":
			if not v.is_valid_float() or not (v.to_float() >= 0.1 and v.to_float() <= 10):
				return "spriteZoom is 0.1 to 10"
			o.sprite_zoom = v.to_float()
			return ""
		"spritefollowlag":
			if not v.is_valid_float() or not (v.to_float() >= 0 and v.to_float() <= 0.99):
				return "spriteFollowLag is 0 to 0.99"
			o.follow_lag = v.to_float()
			return ""
		"spritedeadzone", "spritelookahead":
			var two = _pair(v)
			if two == null:
				return "%s requires 2 numbers" % ("spriteDeadzone" if p == "spritedeadzone" else "spriteLookAhead")
			if p == "spritedeadzone":
				if two[0] < 0 or two[1] < 0:
					return "spriteDeadzone cannot be below 0"
				o.deadzone_w = two[0]
				o.deadzone_h = two[1]
			else:
				o.look_ahead_x = two[0]
				o.look_ahead_y = two[1]
			return ""
		"spritepixelsnap":
			if v.to_lower() != "true" and v.to_lower() != "false":
				return "spritePixelSnap requires true or false"
			o.sprite_pixel_snap = v.to_lower() == "true"
			return ""
		"spritefollow":
			var f := v
			if f.length() > 1 and f.begins_with("\"") and f.ends_with("\""):
				f = f.substr(1, f.length() - 2)
			var re := RegEx.create_from_string("(?i)^(?:card |bkgnd )?sprite id (\\d+)")
			var mt := re.search(f)
			o.sprite_follow = "id " + mt.get_string(1) if mt != null else f
			return ""
		"spritebounds":
			if v == "":
				o.sprite_bounds = PackedFloat64Array()
				return ""
			var n = HZSprite._numbers(v, 4)
			if n == null:
				return "spriteBounds requires 4 numbers"
			o.sprite_bounds = n
			return ""
		"spritefollowrect":
			if v == "":
				o.follow_rect = PackedFloat64Array()
				return ""
			var fr = HZSprite._numbers(v, 4)
			if fr == null:
				return "spriteFollowRect requires 4 numbers"
			if not (fr[2] > fr[0] and fr[3] > fr[1]):
				return "Expected a rectangle instead of " + v
			o.follow_rect = fr
			return ""
		"hitgroups":
			var out: PackedStringArray = []
			for pair in v.split(","):
				var t := pair.strip_edges()
				if t == "":
					continue
				var ab := t.split(":")
				if ab.size() != 2 or ab[0].strip_edges() == "" or ab[1].strip_edges() == "":
					return "hitGroups is pairs of groups: a:b,c:d"
				out.append(ab[0].strip_edges().to_lower() + ":" + ab[1].strip_edges().to_lower())
			o.hit_groups = ",".join(out)
			return ""
		"spritescroll":
			var n = HZSprite._numbers(v, 2)
			if n == null:
				return "spriteScroll requires 2 numbers"
			o.sprite_scroll_x = n[0]
			o.sprite_scroll_y = n[1]
			return ""
		"steprate":
			if not v.is_valid_float():
				return "stepRate requires a number"
			if v.to_float() < 0 or v.to_float() > 1000:
				return HZ._t("stepRate must be 0 to 1000", "stepRate は 0 から 1000 です")
			o.step_rate = v.to_float()
			return ""
		"walkcell":
			if v != "" and not v.is_valid_float():
				return hz._t("%s requires a number", "%sには数値が必要です") % "walkCell"
			if v != "" and not (v.to_float() >= 2 and v.to_float() <= 1000):
				return hz._t("walkCell is 2 to 1000", "walkCell は 2 から 1000 までです")
			o.walk_cell = v.to_float() if v != "" else 0.0
			return ""
		"camerashake":
			return "Can't set the cameraShake"
	return null


func _pair(v: String) -> Variant:
	var it := v.split(",")
	if it.size() == 1 and it[0].strip_edges().is_valid_float():
		return [it[0].to_float(), it[0].to_float()]
	if it.size() == 2 and it[0].strip_edges().is_valid_float() and it[1].strip_edges().is_valid_float():
		return [it[0].to_float(), it[1].to_float()]
	return null


# ---- the view that follows a sprite (§11; TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1)

func _camera_busy(cd: HZCard) -> bool:
	return cd != null and (_shake_cam != null or _shake_whole != null or cd.camera_settling or pictures_flowing(cd))


func follow_camera(cd: HZCard, dt: float) -> void:
	cd.camera_settling = false
	if cd.sprite_follow == "":
		return
	var f := cd.sprite_follow
	var by_id := f.to_lower().begins_with("id ")
	var ref := f.substr(3).strip_edges() if by_id else f
	var s := _find_in(cd, ref, by_id)
	if s == null:
		s = _find_in(hz.background_of(), ref, by_id)
	if s == null:
		return
	var to := camera_goal(cd, s)
	var sx: float = to[0]
	var sy: float = to[1]
	if cd.follow_lag > 0 and dt > 0:
		var k := 1.0 - pow(cd.follow_lag, dt * 60.0)
		sx = cd.sprite_scroll_x + (sx - cd.sprite_scroll_x) * k
		sy = cd.sprite_scroll_y + (sy - cd.sprite_scroll_y) * k
		if absf(sx - to[0]) < 0.01 and absf(sy - to[1]) < 0.01:
			sx = to[0]
			sy = to[1]
		else:
			cd.camera_settling = true
	var kept := kept_in_bounds(cd, sx, sy)
	if kept[0] != cd.sprite_scroll_x or kept[1] != cd.sprite_scroll_y:
		cd.sprite_scroll_x = kept[0]
		cd.sprite_scroll_y = kept[1]
	else:
		cd.camera_settling = false


func camera_goal(cd: HZCard, s: HZSprite) -> Array:
	var v := view_on_stage(cd)
	var l: float = v[0]
	var t: float = v[1]
	var vw: float = v[2]
	var vh: float = v[3]
	var tx := s.x + s.vx * cd.look_ahead_x
	var ty := s.y + s.vy * cd.look_ahead_y
	var cx := cd.sprite_scroll_x + l + vw / 2
	var cy := cd.sprite_scroll_y + t + vh / 2
	var hw := minf(cd.deadzone_w, vw) / 2
	var hh := minf(cd.deadzone_h, vh) / 2
	cx = tx - hw if tx > cx + hw else (tx + hw if tx < cx - hw else cx)
	cy = ty - hh if ty > cy + hh else (ty + hh if ty < cy - hh else cy)
	return [cx - l - vw / 2, cy - t - vh / 2]


func kept_in_bounds(cd: HZCard, sx: float, sy: float) -> Array:
	var b := cd.sprite_bounds
	if b.size() == 4:
		var v := view_on_stage(cd)
		var l: float = v[0]
		var t: float = v[1]
		var vw: float = v[2]
		var vh: float = v[3]
		sx = ((b[0] + b[2] - vw) / 2 if b[2] - b[0] <= vw else maxf(b[0], minf(b[2] - vw, sx + l))) - l
		sy = ((b[1] + b[3] - vh) / 2 if b[3] - b[1] <= vh else maxf(b[1], minf(b[3] - vh, sy + t))) - t
	return [sx, sy]


## The view the camera works in, stage pixels from the scroll: [left, top, width, height] (the whole card unless the card's
## follow_rect names a part of it)
func view_on_stage(cd: HZCard) -> Array:
	var size: Vector2i = hz.stack.data.card_size
	var z := cd.sprite_zoom
	var r := cd.follow_rect
	if r.size() != 4 or not (r[2] > r[0] and r[3] > r[1]):
		return [0.0, 0.0, size.x / z, size.y / z]
	return [r[0] / z, r[1] / z, (r[2] - r[0]) / z, (r[3] - r[1]) / z]


# ---- shakes (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2)

var _shake_cam = null
var _shake_whole = null
var _shake_count := 0
## The player's "don't shake the screen"
var shakes_off := false


func shake(whole_card: bool, strength: float, secs: float, frequency: float, rotation: float) -> void:
	var was = _shake_whole if whole_card else _shake_cam
	if was != null:
		var t: float = clock - was.start
		if t < was.seconds:
			strength = maxf(strength, was.strength * decay(t, was.seconds))
			secs = maxf(secs, was.seconds - t)
			rotation = maxf(rotation, was.rotation * decay(t, was.seconds))
	_shake_count += 1
	var s := {"strength": maxf(0, strength), "seconds": maxf(0, secs), "frequency": frequency if frequency > 0 else 25.0,
		"rotation": maxf(0, rotation), "start": clock, "seed": _shake_count}
	if whole_card:
		_shake_whole = s
	else:
		_shake_cam = s


## stop shaking camera | card: still now (CameraShake.stop)
func stop_shaking(whole_card: bool) -> void:
	if whole_card:
		_shake_whole = null
	else:
		_shake_cam = null


func _shake_step() -> void:
	if _shake_cam != null and clock - _shake_cam.start >= _shake_cam.seconds:
		_shake_cam = null
	if _shake_whole != null and clock - _shake_whole.start >= _shake_whole.seconds:
		_shake_whole = null


## The offset now: [x, y, turn]; null when still
func shake_offset(whole_card: bool) -> Variant:
	var s = _shake_whole if whole_card else _shake_cam
	if s == null or shakes_off:
		return null
	var t: float = clock - s.start
	if t >= s.seconds or t < 0:
		return null
	var k := decay(t, s.seconds)
	var u: float = t * s.frequency
	return [s.strength * k * noise(s.seed, 0, u), s.strength * k * noise(s.seed, 1, u), s.rotation * k * noise(s.seed, 2, u)]


func shake_text() -> String:
	var o = shake_offset(false)
	if o == null:
		return "0,0"
	var r := func(v: float) -> String: return HZSprite.num(round(v * 100) / 100.0)
	var xy: String = r.call(o[0]) + "," + r.call(o[1])
	return xy if o[2] == 0 else xy + "," + r.call(o[2])


static func decay(t: float, secs: float) -> float:
	if secs <= 0 or t >= secs:
		return 0.0
	var f := 1.0 - t / secs
	return f * f


static func noise(seed: int, axis: int, u: float) -> float:
	var i := int(floor(u))
	var f := u - i
	var s := f * f * (3 - 2 * f)
	var a := _lattice(seed, axis, i)
	var b := _lattice(seed, axis, i + 1)
	return a + (b - a) * s


static func _lattice(seed: int, axis: int, i: int) -> float:
	var h: int = seed * -7046029254386353131 ^ (axis + 1) * -4417276706812531889 ^ i * 0x165667B19E3779F9
	h ^= (h >> 33) & 0x7FFFFFFF
	h *= -49064778989728563
	h ^= (h >> 33) & 0x7FFFFFFF
	h *= -4265267296055464877
	h ^= (h >> 33) & 0x7FFFFFFF
	return float((h >> 11) & 0x1FFFFFFFFFFFFF) * (1.0 / 9007199254740992.0) * 2.0 - 1.0


# ---- the sprite layer's view in the card shown

## The card's view node at its spriteLayer among its parts
func place_view(cd: HZCard) -> void:
	var v: Node = hz._view
	if v == null:
		return
	if v.get_parent() != cd:
		if v.get_parent() != null:
			v.get_parent().remove_child(v)
		cd.add_child(v)
	var parts := 0
	var at := -1
	for i in cd.get_child_count():
		var k := cd.get_child(i)
		if k == v:
			continue
		if k is HZPart:
			if parts == cd.sprite_layer:
				at = i
				break
			parts += 1
	var cur := v.get_index()
	if at < 0:
		cd.move_child(v, cd.get_child_count() - 1)
	else:
		cd.move_child(v, at if at < cur else at - 1)
	_holder_made(cd)
	if hz.background_of() != null:
		_holder_made(hz.background_of())


## The view shows anything (sprites, tiles, pictures, particles)
func any_shown(cd: HZCard) -> bool:
	if cd == null:
		return false
	for o in [cd, hz.background_of()]:
		var h := holder(o)
		if h != null and h.get_child_count() > 0:
			return true
	return false


## A depth changed (the view sorts when it draws)
func depth_changed() -> void:
	pass


## What the layer draws, bottom first (SpriteLayer.stacked): the sprites and the tile and picture layers by depth (a layer
## under a sprite of the same depth; the background's before the card's), the emitters among them after the things of
## their depth (the particles over the ship they come from)
func stacked(cd: HZCard) -> Array:
	var sprites := shown(cd)
	var ls: Array = tile_layers_shown(cd)
	ls.append_array(picture_layers_shown(cd))
	var es: Array = emitters_shown(cd)
	if ls.is_empty() and es.is_empty():
		return sprites
	ls = _by_depth(ls)
	var mid: Array = []
	var i := 0
	var j := 0
	while i < ls.size() or j < sprites.size():
		if j >= sprites.size() or (i < ls.size() and ls[i].depth <= sprites[j].depth):
			mid.append(ls[i])
			i += 1
		else:
			mid.append(sprites[j])
			j += 1
	if es.is_empty():
		return mid
	var front := _by_depth(es)
	var out: Array = []
	var k := 0
	for o in mid:
		while k < front.size() and front[k].depth < o.depth:
			out.append(front[k])
			k += 1
		out.append(o)
	while k < front.size():
		out.append(front[k])
		k += 1
	return out


## Sorted by depth, ties kept in their order
static func _by_depth(a: Array) -> Array:
	var order: Array = []
	for i in a.size():
		order.append([a[i].depth, i])
	order.sort_custom(func(x, y): return x[0] < y[0] or (x[0] == y[0] and x[1] < y[1]))
	var out: Array = []
	for o in order:
		out.append(a[o[1]])
	return out


# ---------------------------------------------------------------------------------------------- the save data (SAVE-INSPECT-SPEC-ja.md)

var _save_values: Variant = null
var _save_slot := "1"
var _save_dirty := false
var _save_dirty_at := 0
var _save_version := 0


func save_id() -> String:
	var d = hz.stack.data
	if d.save_id != "":
		return d.save_id
	var nm: String = d.stack_name.strip_edges()
	var b := ""
	for c in nm:
		if c.unicode_at(0) < 128 and (c.is_valid_int() or (c.to_lower() != c.to_upper())):
			b += c.to_lower()
	var h := _java_hash(nm)
	return ("stack" if b == "" else b.substr(0, 24)) + "-" + ("%x" % (h & 0xFFFFFFFF))


static func _java_hash(s: String) -> int:
	var h := 0
	for i in s.length():
		var c := s.unicode_at(i)
		if c >= 0x10000:
			var v := c - 0x10000
			h = (31 * h + (0xD800 + (v >> 10))) & 0xFFFFFFFF
			h = (31 * h + (0xDC00 + (v & 0x3FF))) & 0xFFFFFFFF
		else:
			h = (31 * h + c) & 0xFFFFFFFF
	return h


static func _safe(s: String) -> String:
	var b := ""
	for c in s:
		var u := c.unicode_at(0)
		if u < 128 and (c.is_valid_int() or c.to_lower() != c.to_upper()) or c == "-" or c == "_":
			b += c
		elif c == " ":
			b += "+"
		else:
			b += "%" + ("%04x" % u)
	return b


func _slot_path(slot: String) -> String:
	return "user://Saves/" + _safe(save_id()) + "/" + _safe(slot) + ".json"


func _save_ensure() -> void:
	if _save_values == null:
		_save_load()


func _save_load() -> void:
	_save_values = {}
	_save_version = 0
	_save_dirty = false
	var path := _slot_path(_save_slot)
	var text := ""
	for p in [path, path + ".bak"]:
		if FileAccess.file_exists(p):
			text = FileAccess.get_file_as_string(p)
			if text != "":
				break
	if text == "":
		return
	var o = JSON.parse_string(text)
	if not (o is Dictionary):
		return
	_save_version = int(o.get("version", 1))
	var vals = o.get("values")
	if vals is Dictionary:
		for k in vals:
			_save_values[str(k).to_lower()] = [str(k), _json_to_talk(vals[k])]


func _json_to_talk(o: Variant) -> String:
	if o is Array:
		var items: Array = []
		for x in o:
			items.append(_json_to_talk(x))
		return hz.make_array(items)
	if o is Dictionary:
		var ks: Array = []
		var vs: Array = []
		for k in o:
			ks.append(str(k))
			vs.append(_json_to_talk(o[k]))
		return hz.make_dictionary(ks, vs)
	if o is float and o == floor(o) and absf(o) < 1e15:
		return str(int(o))
	if o == null:
		return ""
	if o is bool:
		return "true" if o else "false"
	return hz.str_of(o)


func _save_json() -> String:
	var b := "{\"format\":1,\"version\":" + str(maxi(1, hz.stack.data.save_version)) + ",\"saved\":" + str(int(Time.get_unix_time_from_system())) + ",\"values\":{"
	var first := true
	for k in _save_values:
		var nv: Array = _save_values[k]
		if not first:
			b += ","
		first = false
		b += JSON.stringify(nv[0]) + ":" + _talk_to_json(nv[1])
	return b + "}}"


func _talk_to_json(v: String) -> String:
	if HZCollection.is_collection(v):
		var c := HZCollection.decode(v)
		if not c.is_empty():
			if c.a:
				var parts: PackedStringArray = []
				for it in c.items:
					parts.append(_talk_to_json(str(it)))
				return "[" + ",".join(parts) + "]"
			var parts2: PackedStringArray = []
			for k in c.entries:
				parts2.append(JSON.stringify(str(k)) + ":" + _talk_to_json(str(c.entries[k])))
			return "{" + ",".join(parts2) + "}"
	return JSON.stringify(v)


## Writes the slot now when it changed: "" or why not
func save_flush() -> String:
	if _save_values == null or not _save_dirty:
		return ""
	var text := _save_json()
	if text.to_utf8_buffer().size() > 1000000:
		return "The save slot is larger than 1 MB"
	var path := _slot_path(_save_slot)
	DirAccess.make_dir_recursive_absolute(path.get_base_dir())
	var tmp := path + ".tmp"
	var f := FileAccess.open(tmp, FileAccess.WRITE)
	if f == null:
		return "The save slot could not be written"
	f.store_string(text)
	f.close()
	if FileAccess.file_exists(path):
		DirAccess.remove_absolute(path + ".bak")
		DirAccess.rename_absolute(path, path + ".bak")
	DirAccess.rename_absolute(tmp, path)
	_save_dirty = false
	_save_version = maxi(1, hz.stack.data.save_version)
	return ""


func _save_changed() -> void:
	if not _save_dirty:
		_save_dirty_at = Time.get_ticks_msec()
	_save_dirty = true


func _process(_delta: float) -> void:
	if _save_dirty and Time.get_ticks_msec() - _save_dirty_at >= 1000:
		save_flush()
	if _read_at >= 0 and Time.get_ticks_msec() - _read_at >= 1000:
		_read_flush()


func _exit_tree() -> void:
	save_flush()
	_read_flush()


# ---- the lines of dialogues read (DIALOGUE-SPEC-ja.md §7): for all the slots, beside them

## The most lines kept
const MOST_READ := 80000
## The lines (HZDialogue.print_of) in the order they were read; null: the file was not looked at yet
var _read: Variant = null
## When the first one not written yet was read (ms; -1: all are written)
var _read_at := -1
## Something asks for them (the dialogueSkip): a stack whose scripts never say it leaves no file
var keep_read := false


func _read_ensure() -> void:
	if _read != null:
		return
	_read = {}
	var path := _slot_path(".read")
	if not FileAccess.file_exists(path):
		return
	var o = JSON.parse_string(FileAccess.get_file_as_string(path))
	if o is Dictionary and o.get("read") is String:
		var all: String = o.read
		for i in range(0, all.length() - 10, 11):
			_read[all.substr(i, 11)] = true


func was_read(mark: String) -> bool:
	_read_ensure()
	return _read.has(mark)


func read_line(mark: String) -> void:
	_read_ensure()
	if _read.has(mark) or _read.size() >= MOST_READ:
		return
	_read[mark] = true
	if _read_at < 0:
		_read_at = Time.get_ticks_msec()


func _read_flush() -> void:
	if _read_at < 0 or hz.stack == null or not (keep_read or hz.stack.data.dialogue_skip):
		return
	_read_at = -1
	var path := _slot_path(".read")
	DirAccess.make_dir_recursive_absolute(path.get_base_dir())
	var f := FileAccess.open(path, FileAccess.WRITE)
	if f != null:
		f.store_string("{\"format\":1,\"read\":\"" + "".join(PackedStringArray(_read.keys())) + "\"}")
		f.close()


func save_function(name: String, p: Array) -> Variant:
	_save_ensure()
	match name:
		"savedvalue":
			if p.is_empty() or p[0].strip_edges() == "":
				return ["savedValue needs a name"]
			var nv = _save_values.get(p[0].strip_edges().to_lower())
			return "" if nv == null else nv[1]
		"savedata":
			var ks: Array = []
			var vs: Array = []
			for k in _save_values:
				ks.append(_save_values[k][0])
				vs.append(_save_values[k][1])
			return hz.make_dictionary(ks, vs)
		"saveslot":
			return _save_slot
		"saveslots":
			save_flush()
			var rows: Array = []
			var dir := DirAccess.open("user://Saves/" + _safe(save_id()))
			if dir != null:
				for f in dir.get_files():
					# (beside the slots: the lines of dialogues read)
					if not f.ends_with(".json") or _unsafe(f).begins_with("."):
						continue
					var o = JSON.parse_string(FileAccess.get_file_as_string(dir.get_current_dir() + "/" + f))
					var saved := 0
					var version := 1
					if o is Dictionary:
						saved = int(o.get("saved", 0))
						version = int(o.get("version", 1))
					rows.append([_unsafe(f.substr(0, f.length() - 5)), saved, version])
			rows.sort_custom(func(a, b): return a[1] > b[1])
			var lines: PackedStringArray = []
			for r in rows:
				lines.append("%s,%d,%d" % r)
			return "\n".join(lines)
	return null


## set the savedValue of name to value (empty: removed)
func set_saved_value(nm: String, value: String) -> String:
	var n := nm.strip_edges()
	if n == "":
		return "savedValue needs a name"
	_save_ensure()
	var k := n.to_lower()
	var was = _save_values.get(k)
	if value == "":
		if was != null:
			_save_values.erase(k)
			_save_changed()
		return ""
	if was != null and was[1] == value:
		return ""
	_save_values[k] = [was[0] if was != null else n, value]
	_save_changed()
	return ""


func set_save_slot(nm: String) -> String:
	var n = slot_name(nm)
	if n is Array:
		return n[0]
	_save_ensure()
	if n == _save_slot:
		return ""
	save_flush()
	_save_slot = n
	_save_load()
	return ""


func delete_save_slot(nm: String) -> String:
	var n = slot_name(nm)
	if n is Array:
		return n[0]
	_save_ensure()
	var path := _slot_path(n)
	DirAccess.remove_absolute(path)
	DirAccess.remove_absolute(path + ".bak")
	if n == _save_slot:
		_save_values = {}
		_save_dirty = false
		_save_version = 0
	return ""


## copy save slot a to b: "" or why not
func copy_save_slot(from: String, to: String) -> String:
	var a = slot_name(from)
	if a is Array:
		return a[0]
	var b = slot_name(to)
	if b is Array:
		return b[0]
	_save_ensure()
	if a == _save_slot:
		save_flush()
	var src := _slot_path(a)
	var text := ""
	for p in [src, src + ".bak"]:
		if FileAccess.file_exists(p):
			text = FileAccess.get_file_as_string(p)
			if text != "":
				break
	if text == "":
		return "No such save slot: " + a
	var path := _slot_path(b)
	DirAccess.make_dir_recursive_absolute(path.get_base_dir())
	var f := FileAccess.open(path, FileAccess.WRITE)
	if f == null:
		return "The save slot could not be written"
	f.store_string(text)
	f.close()
	if b == _save_slot:
		_save_load()
	return ""


## set the saveData to an array or dictionary: every value of the slot at once (empty: none)
func set_save_data(value: String) -> String:
	_save_ensure()
	var now := {}
	if value != "":
		if not HZCollection.is_collection(value):
			return "saveData needs an array"
		var c := HZCollection.decode(value)
		if c.a:
			for i in c.items.size():
				now[str(i + 1)] = [str(i + 1), str(c.items[i])]
		else:
			for k in c.entries:
				var v := str(c.entries[k])
				if v != "":
					now[str(k).to_lower()] = [str(k), v]
	_save_values = now
	_save_changed()
	return ""


## A slot's name: 1 to 40 letters, digits, spaces, - and _ (the name, or [why not])
static func slot_name(nm: String) -> Variant:
	var n := nm.strip_edges()
	var why := ["A save slot's name is 1 to 40 letters, digits, spaces, - or _: " + n]
	if n == "" or n.length() > 40:
		return why
	for c in n:
		if not (c == " " or c == "-" or c == "_" or c.is_valid_int() or c.to_lower() != c.to_upper() or _letter_or_digit(c)):
			return why
	return n


## Java's Character.isLetterOrDigit past ASCII, near enough: kana, kanji, hangul, full-width letters and digits
static func _letter_or_digit(c: String) -> bool:
	var u := c.unicode_at(0)
	return (u >= 0x3040 and u <= 0x30FF and u != 0x30FB) or (u >= 0x3400 and u <= 0x9FFF) or (u >= 0xF900 and u <= 0xFAFF) \
		or (u >= 0xFF10 and u <= 0xFF19) or (u >= 0xFF21 and u <= 0xFF3A) or (u >= 0xFF41 and u <= 0xFF5A) \
		or (u >= 0xFF66 and u <= 0xFF9D) or (u >= 0xAC00 and u <= 0xD7A3)


## A file's name back to the slot's name (_safe the other way)
static func _unsafe(s: String) -> String:
	var b := ""
	var i := 0
	while i < s.length():
		var c := s[i]
		if c == "+":
			b += " "
		elif c == "%" and i + 4 < s.length() and s.substr(i + 1, 4).is_valid_hex_number():
			b += char(s.substr(i + 1, 4).hex_to_int())
			i += 4
		else:
			b += c
		i += 1
	return b


# ---------------------------------------------------------------------------------------------- particles, tiles, picture layers

# ---- picture layers (PictureLayers, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3)

## The picture layers a card shows: its background's, then its own (hidden ones too: they still flow)
func picture_layers_shown(cd: HZCard) -> Array:
	var out: Array = []
	if cd == null:
		return out
	var bg = hz.background_of() if cd == hz.this_card else null
	for o in [bg, cd]:
		if o != null:
			out.append_array(picture_layers_of(o))
	return out


func picture_layers_of(owner: Node) -> Array:
	var out: Array = []
	var h := holder(owner)
	if h != null:
		for k in h.get_children():
			if k is HZPictureLayer2D and not k.dead:
				out.append(k)
	return out


## Whether a shown layer flows by itself (the game loop steps the card for it)
func pictures_flowing(cd: HZCard) -> bool:
	for l in picture_layers_shown(cd):
		if l.visible and (l.scroll_speed_x != 0 or l.scroll_speed_y != 0):
			return true
	return false


## A game step: the flowing layers flow
func step_picture_layers(cd: HZCard, dt: float) -> void:
	for l in picture_layers_shown(cd):
		l.step(dt)


## pictureLayer2D "Sky", card pictureLayer2D 2, pictureLayer2D id 4 (PictureLayers.find: an id, a name, a number)
func find_picture_layer(key: Variant, by_id: bool, layer: String = "") -> HZPictureLayer2D:
	var cd: HZCard = hz.this_card
	if cd == null:
		return null
	var r: String = hz.str_of(key).strip_edges()
	for o in ([cd] if layer == "card" else [hz.background_of()] if layer == "background" else [cd, hz.background_of()]):
		if o == null:
			continue
		var list := picture_layers_of(o)
		if by_id:
			for l in list:
				if str(l.hz_id) == r:
					return l
			continue
		for l in list:
			if l.hz_name != "" and l.hz_name.to_lower() == r.to_lower():
				return l
		if r != "" and r.length() < 9 and r.is_valid_int() and not r.begins_with("-") and not r.begins_with("+"):
			var n := r.to_int()
			if n >= 1 and n <= list.size():
				return list[n - 1]
	return null


## A picture of the stack by name or id, as a picture layer and a picture particle find it: an icon (ICON, then a colour
## icon), a picture resource (PICT), else a picture file of the stack; null: none
func picture_texture(ref: String) -> Texture2D:
	var k := ref.strip_edges().to_lower()
	if k == "":
		return null
	var t := icon_texture(k)
	if t != null:
		return t
	if _pictures.has(k):
		return _pictures[k]
	var path = hz.stack.data.pictures.get(k) if hz.stack != null else null
	if path == null:
		var f := "res://stack/files/" + ref.strip_edges()
		if ResourceLoader.exists(f):
			path = f
	if path != null:
		t = load(path) as Texture2D
	_pictures[k] = t
	return t


var _pictures := {}


# ---- tiles (TileLayers, TileWords: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3)

## The stack's tilesets (made from stack.tres at first use; null: not yet)
var _tilesets = null
## The game's tile time (seconds), moved by the loop's steps: the animated tiles' frames
var tile_seconds := 0.0
## The typed cells each tileCollide sprite's hit box is on (to tell only those it came onto): sprite → {key: true}
var _tiles_on := {}
const TILE_EPS := 1e-6
const TILE_CHUNK := 256


func tilesets() -> Array:
	if _tilesets == null:
		_tilesets = []
		var j: String = hz.stack.data.tilesets_json if hz.stack != null and hz.stack.data != null else ""
		if j != "":
			var a = JSON.parse_string(j)
			if a is Array:
				for d in a:
					if d is Dictionary and int(d.get("id", 0)) > 0:
						_tilesets.append(HZTileset.from_dict(d))
	return _tilesets


## create tileset2D: a tileset of the stack with the next id (TileLayers.createTileset). The tileset, or the error's text
func create_tileset(nm: String, picture: String, tw: int, th: int) -> Variant:
	var id := 1
	for t in tilesets():
		if nm != "" and t.name.to_lower() == nm.to_lower():
			return HZ._t("There is already a tileset2D named %s", "%s という tileset2D はもうある") % nm
		id = maxi(id, t.id + 1)
	if tw < 1 or th < 1 or tw > 1024 or th > 1024:
		return HZ._t("tileSize is 1 to 1024", "tileSize は 1 から 1024")
	var ts := HZTileset.new()
	ts.id = id
	ts.name = nm
	ts.picture = picture.strip_edges()
	ts.tile_w = tw
	ts.tile_h = th
	tilesets().append(ts)
	return ts


## delete tileset2D: not while a layer uses it (TileLayers.deleteTileset). "" or why not
func delete_tileset(ts: HZTileset) -> String:
	for o in layers_using(ts.exported):
		for l in tile_layers_of(o):
			if l.tileset_id == ts.id:
				return HZ._t("%s is used by %s", "%s は %s が使っている") % [ts.short_name(),
					("bkgnd " if o is HZBackground else "card ") + l.short_name()]
	tilesets().erase(ts)
	return ""


## create tileLayer2D: an empty layer of cols by rows cells of a card or background, with the owner's next id
## (TileLayers.create). The layer, or the error's text
func create_tile_layer(owner: Node, nm: String, tileset_id: int, cols: int, rows: int) -> Variant:
	var l := HZTileLayer.new()
	var why := l.resize(cols, rows)
	if why != "":
		l.free()
		return why
	l.hz_id = next_id(owner)
	l.hz_name = nm
	l.tileset_id = tileset_id
	_holder_made(owner).add_child(l)
	return l


## create pictureLayer2D: a picture layer of a card or background with the owner's next id (PictureLayers.create)
func create_picture_layer(owner: Node, nm: String, picture: String) -> HZPictureLayer2D:
	var l := HZPictureLayer2D.new()
	l.hz_id = next_id(owner)
	l.hz_name = nm
	l.picture = picture
	_holder_made(owner).add_child(l)
	return l


func tileset_by_id(id: int) -> HZTileset:
	for t in tilesets():
		if t.id == id:
			return t
	return null


## A tileset by name, number (from 1) or id ("id 3"; "tileset2D …" in front is skipped): TileLayers.tileset
func find_tileset(ref: String) -> HZTileset:
	var r := ref.strip_edges()
	if r.to_lower().begins_with("tileset2d "):
		r = r.substr(10).strip_edges()
	if r.length() > 1 and r.begins_with("\"") and r.ends_with("\""):
		r = r.substr(1, r.length() - 2)
	var by_id := r.to_lower().begins_with("id ")
	if by_id:
		r = r.substr(3).strip_edges()
	if r.length() > 1 and r.begins_with("\"") and r.ends_with("\""):
		r = r.substr(1, r.length() - 2)
	if by_id:
		return tileset_by_id(r.to_int()) if r.is_valid_int() else null
	var all := tilesets()
	for t in all:
		if t.name != "" and t.name.to_lower() == r.to_lower():
			return t
	if r != "" and r.length() < 9 and _digits(r):
		var n := r.to_int()
		if n >= 1 and n <= all.size():
			return all[n - 1]
	return null


static func _digits(r: String) -> bool:
	for i in r.length():
		if r.unicode_at(i) < 48 or r.unicode_at(i) > 57:
			return false
	return true


## The tile layers a card shows: its background's, then its own (hidden ones too: a hidden layer still hits)
func tile_layers_shown(cd: HZCard) -> Array:
	var out: Array = []
	if cd == null:
		return out
	var bg = hz.background_of() if cd == hz.this_card else null
	for o in [bg, cd]:
		if o != null:
			out.append_array(tile_layers_of(o))
	return out


func tile_layers_of(owner: Node) -> Array:
	var out: Array = []
	var h := holder(owner)
	if h != null:
		for k in h.get_children():
			if k is HZTileLayer and not k.dead:
				out.append(k)
	return out


## tileLayer2D "Ground", card tileLayer2D 2, tileLayer2D id 4 (TileLayers.find: an id, a name, a number; the card's first)
func find_tile_layer(key: Variant, by_id: bool, layer: String = "") -> HZTileLayer:
	var cd: HZCard = hz.this_card
	if cd == null:
		return null
	var r: String = hz.str_of(key).strip_edges()
	for o in ([cd] if layer == "card" else [hz.background_of()] if layer == "background" else [cd, hz.background_of()]):
		if o == null:
			continue
		var list := tile_layers_of(o)
		if by_id:
			for l in list:
				if str(l.hz_id) == r:
					return l
			continue
		for l in list:
			if l.hz_name != "" and l.hz_name.to_lower() == r.to_lower():
				return l
		if r != "" and r.length() < 9 and _digits(r):
			var n := r.to_int()
			if n >= 1 and n <= list.size():
				return list[n - 1]
	return null


static var _layer_ref_re: RegEx


## A layer the card shows named in a function's parameter: "Ground", 2, tileLayer2D "Ground", card tileLayer2D id 3
func tile_layer_named(ref: String) -> HZTileLayer:
	if _layer_ref_re == null:
		_layer_ref_re = RegEx.create_from_string("(?i)^(card |bkgnd |background |bg )?tilelayer2d (id )?(\"?)([^\"]*)\\3")
	var r := ref.strip_edges()
	var by_id := false
	var only := ""
	var mt := _layer_ref_re.search(r)
	if mt != null:
		if mt.get_string(1) != "":
			only = "card" if mt.get_string(1).to_lower().begins_with("card") else "background"
		by_id = mt.get_string(2) != ""
		r = mt.get_string(4)
	return find_tile_layer(r, by_id, only)


## The layer a point question goes to without one named: the front visible layer with a tile there, else the front hidden one
func tile_layer_at(cd: HZCard, x: float, y: float) -> HZTileLayer:
	var all := tile_layers_shown(cd)
	var hidden: HZTileLayer = null
	for i in range(all.size() - 1, -1, -1):
		var l: HZTileLayer = all[i]
		var c := l.cell_at(x, y)
		if l.cell(c.x, c.y) == 0:
			continue
		if l.visible:
			return l
		if hidden == null:
			hidden = l
	return hidden


## Whether the card shows a layer whose tileset animates a tile (the game loop runs for it)
func tiles_animated(cd: HZCard) -> bool:
	for l in tile_layers_shown(cd):
		var ts: HZTileset = l.tileset()
		if ts != null and ts.animated():
			return true
	return false


## The tile an animated tile shows now (itself when it is not animated): TileLayers.shownTile
func shown_tile(ts: HZTileset, n: int) -> int:
	var m = ts.tiles.get(n)
	var f: String = "" if m == null else str(m.get("frames", ""))
	if f.strip_edges() == "":
		return n
	var it := f.split(",")
	var rate := 8.0
	if m.has("rate") and str(m["rate"]).strip_edges().is_valid_float():
		rate = str(m["rate"]).strip_edges().to_float()
	if not (rate > 0):
		return n
	var i := int(fmod(floor(tile_seconds * rate), it.size()))
	var s := it[i].strip_edges()
	return s.to_int() if s.is_valid_int() else n


## A game step: the animated tiles turn
func step_tiles(cd: HZCard, dt: float) -> void:
	if tiles_animated(cd):
		tile_seconds += dt


## The layers that count for hits on the card (their tileset has solid, platform or typed tiles)
func tile_hit_layers(cd: HZCard) -> Array:
	var out: Array = []
	for l in tile_layers_shown(cd):
		var ts: HZTileset = l.tileset()
		if ts != null and ts.any_hits():
			out.append(l)
	return out


## Moves a sprite whose tileCollide is solid by dx, dy (TileLayers.move): x first, then y, stopped before the solid tiles of
## the card's layers (platform tiles only when it comes down onto them from above), the speed towards a wall it stopped at
## made 0; then its contacts (the sides it touches) kept in it
func tile_move(s: HZSprite, _cd: HZCard, dx: float, dy: float, layers: Array) -> void:
	s.tile_contacts = 0
	if dx != 0:
		var stop := _sweep_x(layers, s.hit_rect(), dx)
		s.x += stop
		if absf(stop - dx) > TILE_EPS:
			s.vx = 0
			s.tile_contacts |= HZSprite.RIGHT if dx > 0 else HZSprite.LEFT
	if dy != 0:
		var stop := _sweep_y(layers, s.hit_rect(), dy)
		s.y += stop
		if absf(stop - dy) > TILE_EPS:
			s.vy = 0
			s.tile_contacts |= HZSprite.DOWN if dy > 0 else HZSprite.UP
	# (touching without moving into it: standing still on the ground, against a wall)
	var b := s.hit_rect()
	if _blocked(layers, b[0], b[3], b[2], b[3] + 0.5, true, b[3]):
		s.tile_contacts |= HZSprite.DOWN
	if _blocked(layers, b[0], b[1] - 0.5, b[2], b[1], false, 0):
		s.tile_contacts |= HZSprite.UP
	if _blocked(layers, b[0] - 0.5, b[1], b[0], b[3], false, 0):
		s.tile_contacts |= HZSprite.LEFT
	if _blocked(layers, b[2], b[1], b[2] + 0.5, b[3], false, 0):
		s.tile_contacts |= HZSprite.RIGHT


## How far a box may move along x (towards dx) before a solid tile
func _sweep_x(layers: Array, box: PackedFloat64Array, dx: float) -> float:
	var allowed := dx
	for l in layers:
		var ts: HZTileset = l.tileset()
		var tw := ts.tile_w
		var th := ts.tile_h
		var from := box[2] if dx > 0 else box[0]
		var to := from + dx
		var r0 := int(floor((box[1] - l.origin_y) / th))
		var r1 := int(floor((box[3] - TILE_EPS - l.origin_y) / th))
		var c0 := int(floor(((from if dx > 0 else to) - l.origin_x) / tw))
		var c1 := int(floor(((to if dx > 0 else from) - TILE_EPS - l.origin_x) / tw))
		var cells: PackedInt32Array = l.cells
		var cols: int = l.cols
		for r in range(maxi(0, r0), mini(l.rows - 1, r1) + 1):
			for c in range(maxi(0, c0), mini(cols - 1, c1) + 1):
				var n := cells[r * cols + c] & HZTileLayer.TILE
				if n == 0 or not ts.solid(n):
					continue
				var left: float = l.origin_x + float(c) * tw
				var right := left + tw
				if dx > 0 and left >= from - TILE_EPS:
					allowed = minf(allowed, left - from)
				if dx < 0 and right <= from + TILE_EPS:
					allowed = maxf(allowed, right - from)
	return allowed


## How far a box may move along y before a solid tile, or a platform tile it comes down onto from above
func _sweep_y(layers: Array, box: PackedFloat64Array, dy: float) -> float:
	var allowed := dy
	for l in layers:
		var ts: HZTileset = l.tileset()
		var tw := ts.tile_w
		var th := ts.tile_h
		var from := box[3] if dy > 0 else box[1]
		var to := from + dy
		var c0 := int(floor((box[0] - l.origin_x) / tw))
		var c1 := int(floor((box[2] - TILE_EPS - l.origin_x) / tw))
		var r0 := int(floor(((from if dy > 0 else to) - l.origin_y) / th))
		var r1 := int(floor(((to if dy > 0 else from) - TILE_EPS - l.origin_y) / th))
		var cells: PackedInt32Array = l.cells
		var cols: int = l.cols
		for r in range(maxi(0, r0), mini(l.rows - 1, r1) + 1):
			for c in range(maxi(0, c0), mini(cols - 1, c1) + 1):
				var n := cells[r * cols + c] & HZTileLayer.TILE
				if n == 0:
					continue
				var solid := ts.solid(n)
				var platform := not solid and ts.platform(n)
				if not solid and not platform:
					continue
				var top: float = l.origin_y + float(r) * th
				var bottom := top + th
				if dy > 0 and top >= from - TILE_EPS:
					allowed = minf(allowed, top - from)
				if dy < 0 and solid and bottom <= from + TILE_EPS:
					allowed = maxf(allowed, bottom - from)
	return allowed


## Whether a thin box meets a solid tile (or, with platforms, a platform whose top is at feet)
func _blocked(layers: Array, x0: float, y0: float, x1: float, y1: float, platforms: bool, feet: float) -> bool:
	for l in layers:
		var ts: HZTileset = l.tileset()
		var tw := ts.tile_w
		var th := ts.tile_h
		var c0 := int(floor((x0 + TILE_EPS - l.origin_x) / tw))
		var c1 := int(floor((x1 - TILE_EPS - l.origin_x) / tw))
		var r0 := int(floor((y0 + TILE_EPS - l.origin_y) / th))
		var r1 := int(floor((y1 - TILE_EPS - l.origin_y) / th))
		var cells: PackedInt32Array = l.cells
		var cols: int = l.cols
		for r in range(maxi(0, r0), mini(l.rows - 1, r1) + 1):
			for c in range(maxi(0, c0), mini(cols - 1, c1) + 1):
				var n := cells[r * cols + c] & HZTileLayer.TILE
				if n == 0:
					continue
				if ts.solid(n):
					return true
				if platforms and ts.platform(n) and absf(l.origin_y + float(r) * th - feet) < 0.01:
					return true
	return false


## The typed tiles a sprite's hit box came onto since the last step (each told once until it leaves and comes again)
func tile_typed_hits(s: HZSprite, layers: Array) -> void:
	var b := s.hit_rect()
	var now := {}
	var was = _tiles_on.get(s)
	for li in layers.size():
		var l: HZTileLayer = layers[li]
		var ts: HZTileset = l.tileset()
		var tw := ts.tile_w
		var th := ts.tile_h
		var c0 := int(floor((b[0] - l.origin_x) / tw))
		var c1 := int(floor((b[2] - TILE_EPS - l.origin_x) / tw))
		var r0 := int(floor((b[1] - l.origin_y) / th))
		var r1 := int(floor((b[3] - TILE_EPS - l.origin_y) / th))
		for r in range(maxi(0, r0), mini(l.rows - 1, r1) + 1):
			for c in range(maxi(0, c0), mini(l.cols - 1, c1) + 1):
				var n := l.cells[r * l.cols + c] & HZTileLayer.TILE
				if n == 0:
					continue
				var type := ts.type(n)
				if type == "":
					continue
				var k := (li << 48) ^ (c << 24) ^ r
				now[k] = true
				if was == null or not was.has(k):
					_tile_hits.append([s, type, c, r, l.hz_name])
	if now.is_empty():
		_tiles_on.erase(s)
	else:
		_tiles_on[s] = now


## Draws a tile layer (TileLayers.pieces and draw): the chunks of about 256 x 256 stage pixels on the screen, each placed at
## whole card pixels ((stage − scroll × parallax) × zoom, rounded) and its tiles drawn in it, under the layer's shake
func draw_tile_layer(item: RID, cd: HZCard, l: HZTileLayer, outer: Transform2D) -> void:
	var ts := l.tileset()
	if ts == null or l.cols == 0 or l.rows == 0 or not l.visible or l.opacity <= 0:
		return
	var pic := ts.texture()
	if pic == null:
		return
	var tex := pic.get_rid()
	var pw := pic.get_width()
	var ph := pic.get_height()
	var tw := ts.tile_w
	var th := ts.tile_h
	var z := cd.sprite_zoom
	var sx := view_x(cd, l.parallax_x)
	var sy := view_y(cd, l.parallax_y)
	var ccx := maxi(1, TILE_CHUNK / maxi(1, tw))
	var ccy := maxi(1, TILE_CHUNK / maxi(1, th))
	var cw := ccx * tw
	var chh := ccy * th
	var card: Vector2i = hz.stack.data.card_size
	var cx0 := maxi(0, int(floor((sx - l.origin_x) / cw)))
	var cy0 := maxi(0, int(floor((sy - l.origin_y) / chh)))
	var cx1 := mini((l.cols + ccx - 1) / ccx - 1, int(floor((sx + card.x / z - l.origin_x) / cw)))
	var cy1 := mini((l.rows + ccy - 1) / ccy - 1, int(floor((sy + card.y / z - l.origin_y) / chh)))
	var pcols := maxi(1, (pw - 2 * ts.margin + ts.spacing) / (tw + ts.spacing))
	var modulate := Color(1, 1, 1, minf(1.0, l.opacity / 100.0))
	var cells := l.cells
	var lcols := l.cols
	var rs := RenderingServer
	for cy in range(cy0, cy1 + 1):
		for cx in range(cx0, cx1 + 1):
			var c0 := cx * ccx
			var r0 := cy * ccy
			var ncols := mini(ccx, lcols - c0)
			var nrows := mini(ccy, l.rows - r0)
			var w := ncols * tw
			var h := nrows * th
			var stage_x: float = l.origin_x + float(cx) * cw
			var stage_y: float = l.origin_y + float(cy) * chh
			var x0 := _jround((stage_x - sx) * z)
			var y0 := _jround((stage_y - sy) * z)
			var x1 := _jround((stage_x + w - sx) * z)
			var y1 := _jround((stage_y + h - sy) * z)
			var chunk := outer * Transform2D(0.0, Vector2(float(x1 - x0) / w, float(y1 - y0) / h), 0.0, Vector2(x0, y0))
			var placed := false
			for r in nrows:
				var row := (r0 + r) * lcols + c0
				for c in ncols:
					var v := cells[row + c]
					var n := v & HZTileLayer.TILE
					if n == 0:
						continue
					var idx := shown_tile(ts, n) - 1
					if idx < 0:
						continue
					var u0 := ts.margin + (idx % pcols) * (tw + ts.spacing)
					var v0 := ts.margin + (idx / pcols) * (th + ts.spacing)
					if u0 + tw > pw or v0 + th > ph:
						continue
					var src := Rect2(u0, v0, tw, th)
					var fh := (v & HZTileLayer.FLIP_H) != 0
					var fv := (v & HZTileLayer.FLIP_V) != 0
					var fd := (v & HZTileLayer.FLIP_D) != 0
					if not (fh or fv or fd):
						if not placed:
							rs.canvas_item_add_set_transform(item, chunk)
							placed = true
						rs.canvas_item_add_texture_rect_region(item, Rect2(c * tw, r * th, tw, th), tex, src, modulate)
						continue
					# a flipped tile (Tiled's order: the anti-diagonal, then across, then down): the picture's (u, t) drawn at
					# (x, y) = F(T(u, t)) in the cell
					var sxv := -1.0 if fh else 1.0
					var syv := -1.0 if fv else 1.0
					var o := Vector2(c * tw + (tw if fh else 0), r * th + (th if fv else 0))
					var f := Transform2D(Vector2(0, syv), Vector2(sxv, 0), o) if fd else Transform2D(Vector2(sxv, 0), Vector2(0, syv), o)
					rs.canvas_item_add_set_transform(item, chunk * f)
					rs.canvas_item_add_texture_rect_region(item, Rect2(0, 0, tw, th), tex, src, modulate)
					placed = false


## Java's Math.round: half up
static func _jround(v: float) -> int:
	return int(floor(v + 0.5))


## A tile function's value (TileWords.run): [error text] when it fails
func tile_function(name: String, p: Array) -> Variant:
	var cd: HZCard = hz.this_card
	var shown_name: String = {"tileat": "tileAt", "tiletypeat": "tileTypeAt", "solidat": "solidAt", "cellat": "cellAt",
		"cellrect": "cellRect", "stageloc": "stageLoc", "cardloc": "cardLoc"}.get(name, name)
	if name == "stageloc" or name == "cardloc":
		return _tile_loc(cd, name == "stageloc", p, shown_name)
	if name == "tilemapfromtext":
		if p.size() < 2:
			return [hz._t("Use tileMapFromText(text, \"#=1,-=2\")", "tileMapFromText(テキスト, \"#=1,-=2\") と書く")]
		return tile_map_from_text(p[0], p[1])
	var a := 0.0
	var b := 0.0
	var rest := 0
	if p.size() >= 1 and str(p[0]).contains(","):
		var it := str(p[0]).split(",")
		if it.size() != 2:
			return [hz._t("Expected a point here: %s", "ここには点が必要: %s") % p[0]]
		var na = _tile_num(it[0])
		var nb = _tile_num(it[1])
		if na is Array:
			return na
		if nb is Array:
			return nb
		a = na
		b = nb
		rest = 1
	else:
		if p.size() < 2:
			return [hz._t("Use %s(h, v [, layer])", "%s(h, v [, 層]) と書く") % shown_name]
		var na = _tile_num(p[0])
		var nb = _tile_num(p[1])
		if na is Array:
			return na
		if nb is Array:
			return nb
		a = na
		b = nb
		rest = 2
	var layer: HZTileLayer = null
	if p.size() > rest and str(p[rest]).strip_edges() != "":
		layer = tile_layer_named(p[rest])
		if layer == null:
			return [hz._t("No such tileLayer2D: %s", "その tileLayer2D はない: %s") % p[rest]]
	if name == "cellrect":
		if layer == null:
			var all := tile_layers_shown(cd)
			if all.is_empty():
				return ""
			layer = all[all.size() - 1]
		var r := layer.cell_rect(int(floor(a)), int(floor(b)))
		return HZSprite.num(r[0]) + "," + HZSprite.num(r[1]) + "," + HZSprite.num(r[2]) + "," + HZSprite.num(r[3])
	if layer == null and (name == "tiletypeat" or name == "solidat"):
		# (without a layer: the front one whose tile there has a type / any whose tile there is solid)
		var all := tile_layers_shown(cd)
		for i in range(all.size() - 1, -1, -1):
			var l: HZTileLayer = all[i]
			var ts := l.tileset()
			var c := l.cell_at(a, b)
			var n := l.cell(c.x, c.y) & HZTileLayer.TILE
			if ts == null or n == 0:
				continue
			if name == "solidat":
				if ts.solid(n):
					return "true"
			elif ts.type(n) != "":
				return ts.type(n)
		return "false" if name == "solidat" else ""
	if layer == null:
		layer = tile_layer_at(cd, a, b)
	if layer == null:
		if name == "cellat":
			var all := tile_layers_shown(cd)
			if all.is_empty():
				return ""
			layer = all[all.size() - 1]
		else:
			return "false" if name == "solidat" else ("" if name == "tiletypeat" else "0")
	var cl := layer.cell_at(a, b)
	if name == "cellat":
		return "%d,%d" % [cl.x, cl.y]
	var tn := layer.cell(cl.x, cl.y) & HZTileLayer.TILE
	var tset := layer.tileset()
	match name:
		"tileat":
			return str(tn)
		"tiletypeat":
			return "" if tset == null or tn == 0 else tset.type(tn)
		"solidat":
			return "true" if tset != null and tn != 0 and tset.solid(tn) else "false"
	return ""


func _tile_num(t: String) -> Variant:
	var s := t.strip_edges()
	if not s.is_valid_float():
		return [hz._t("Expected a number here: %s", "ここには数が要ります: %s") % t]
	return s.to_float()


## stageLoc(h, v): the stage point under a card point; cardLoc(x, y [, parallax]): the card point a stage point is drawn at
## (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.4)
func _tile_loc(cd: HZCard, to_stage: bool, p: Array, shown_name: String) -> Variant:
	var a := 0.0
	var b := 0.0
	var rest := 0
	if p.size() >= 1 and str(p[0]).contains(","):
		var it := str(p[0]).split(",")
		if it.size() != 2:
			return [hz._t("Expected a point here: %s", "ここには点が必要: %s") % p[0]]
		var na = _tile_num(it[0])
		var nb = _tile_num(it[1])
		if na is Array:
			return na
		if nb is Array:
			return nb
		a = na
		b = nb
		rest = 1
	else:
		if p.size() < 2:
			return [hz._t("Use %s(h, v)", "%s(h, v) と書いてください") % shown_name]
		var na = _tile_num(p[0])
		var nb = _tile_num(p[1])
		if na is Array:
			return na
		if nb is Array:
			return nb
		a = na
		b = nb
		rest = 2
	if cd == null:
		return HZSprite.num(a) + "," + HZSprite.num(b)
	var z := cd.sprite_zoom
	if to_stage:
		return HZSprite.num(_round3(a / z + cd.sprite_scroll_x)) + "," + HZSprite.num(_round3(b / z + cd.sprite_scroll_y))
	var px := 1.0
	var py := 1.0
	if p.size() > rest and str(p[rest]).strip_edges() != "":
		var t: String = str(p[rest]) + ("," + str(p[rest + 1]) if p.size() > rest + 1 and str(p[rest + 1]).strip_edges() != "" else "")
		var f = HZPictureLayer2D.parallax_of(t)
		if f == null:
			return [hz._t("parallax is a number or two (x,y): %s", "parallax は数 1 つか 2 つ(x,y)です: %s") % p[rest]]
		px = f[0]
		py = f[1]
	return HZSprite.num(_round3((a - cd.sprite_scroll_x * px) * z)) + "," + HZSprite.num(_round3((b - cd.sprite_scroll_y * py) * z))


static func _round3(v: float) -> float:
	return floor(v * 1000 + 0.5) / 1000.0


## A text map as the cells' CSV (TileWords.fromText): each character of each line one cell, by the key ("#=1,-=2"; others 0)
func tile_map_from_text(text: String, key: String) -> Variant:
	var k := {}
	for pair in key.split(","):
		if pair == "":
			continue
		var eq := pair.find("=", 1)
		if eq != 1:
			return [hz._t("A key is character=tile, apart by commas: %s", "キーは 文字=タイル をカンマで区切って書く: %s") % pair]
		var v := pair.substr(eq + 1).strip_edges()
		var tv = HZTileLayer.tile_value(v)
		if tv is String:
			return [tv]
		k[pair.unicode_at(0)] = v
	var lines := text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
	var rows := lines.size()
	while rows > 0 and lines[rows - 1] == "":
		rows -= 1
	var cols := 0
	for i in rows:
		cols = maxi(cols, lines[i].length())
	var out: PackedStringArray = []
	for i in rows:
		var line := lines[i]
		var row: PackedStringArray = []
		row.resize(cols)
		for x in cols:
			var v = k.get(line.unicode_at(x)) if x < line.length() else null
			row[x] = "0" if v == null else v
		out.append(",".join(row))
	return "\n".join(out)


# ---------------------------------------------------------------------------------------------- particles (Emitters, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4)

## The emitters the card shows: its background's, then its own (the hidden ones too: their particles still move)
func emitters_shown(cd: HZCard) -> Array:
	var out: Array = []
	if cd == null:
		return out
	var bg = hz.background_of() if cd == hz.this_card else null
	for o in [bg, cd]:
		if o == null:
			continue
		var h := holder(o)
		if h == null:
			continue
		for k in h.get_children():
			if k is HZEmitter2D and not k.dead:
				out.append(k)
	return out


## Whether an emitter shown has particles or sends them out now (the game loop runs the card for it)
func emitters_busy(cd: HZCard) -> bool:
	for e in emitters_shown(cd):
		e.read_settings()
		if e.busy():
			return true
	return false


## The particles on the card now
func particles(cd: HZCard) -> int:
	var n := 0
	for e in emitters_shown(cd):
		n += e.count
	return n


## A visit of the card begins: its emitters start again (no particles, their time and random numbers from the start)
func emitters_visit(cd: HZCard) -> void:
	for e in emitters_shown(cd):
		e.read_settings()
		e.reset()


## A game step (after the sprites moved): every emitter shown moves its particles and sends out new ones; a spawned one
## whose burst is done goes, a kept one stops
func step_emitters(cd: HZCard, dt: float) -> void:
	var es := emitters_shown(cd)
	if es.is_empty():
		return
	var room := HZEmitter2D.CARD_MAX - particles(cd)
	for e in es:
		e.read_settings()
		room = e.step(dt, room, _attach_point(cd, e))
		if e.done():
			if e.spawned:
				remove_emitter(e)
			else:
				e.emitting = false


## attachTo: the place of the sprite it follows (name, id n, sprite "name", sprite id n), else null
func _attach_point(cd: HZCard, e: HZEmitter2D) -> Variant:
	if e.attach_to == "":
		return null
	var r := e.attach_to.strip_edges()
	var by_id := r.to_lower().begins_with("id ")
	if by_id:
		r = r.substr(3).strip_edges()
	elif r.to_lower().begins_with("sprite "):
		r = r.substr(7).strip_edges()
		if r.to_lower().begins_with("id "):
			by_id = true
			r = r.substr(3).strip_edges()
	if r.length() > 1 and r.begins_with("\"") and r.ends_with("\""):
		r = r.substr(1, r.length() - 2)
	var s := _find_in(cd, r, by_id)
	if s == null:
		s = _find_in(hz.background_of(), r, by_id)
	return null if s == null else [s.x, s.y]


## spawn emitter2D: one of the card shown, not kept, gone with the card; with a burst preset it goes when done. The new
## one, or why not (the spawnLimit, no such preset: the id taken all the same, as HyperZebra)
func spawn_emitter(owner: Node, nm: String, preset_name: String, at: Variant) -> Variant:
	follow(hz.this_card)
	var id := spawn_id()
	if id < 0:
		return hz._t("Too many things spawned (%d)", "生成物が多すぎます（%d）") % spawn_limit()
	var e := HZEmitter2D.new()
	e.read_settings()
	e.hz_id = id
	e.hz_name = nm
	e.spawned = true
	e.x = hz.stack.data.card_size.x / 2.0
	e.y = hz.stack.data.card_size.y / 2.0
	if at != null:
		e.x = at[0]
		e.y = at[1]
	if preset_name != "":
		var why := e.apply_preset(preset_name)
		if why != "":
			e.free()
			return why
	_holder_made(owner).add_child(e)
	note_spawned(e)
	return e


## create emitter2D: a kept one of the owner with its next id, in the middle of the card (Emitters.create). The new one, or
## why not (no such preset: the id taken all the same, as HyperZebra)
func create_emitter(owner: Node, nm: String, preset_name: String) -> Variant:
	var e := HZEmitter2D.new()
	e.read_settings()
	e.hz_id = next_id(owner)
	e.hz_name = nm
	e.x = hz.stack.data.card_size.x / 2.0
	e.y = hz.stack.data.card_size.y / 2.0
	if preset_name != "":
		var why := e.apply_preset(preset_name)
		if why != "":
			e.free()
			return why
	_holder_made(owner).add_child(e)
	return e


## emit n from emitter2D e [at x,y] (the statement read: ["emit", n, object, at]): n particles at once; the result is how
## many came out when fewer. "" or why not
func emit_statement(ctx: Dictionary, st: Array) -> Variant:
	var m: HZMessage = ctx.m
	var usage: String = hz._t("Use emit <number> from emitter2D <emitter> [at x,y]", "emit <数> from emitter2D <エミッター> [at x,y] と書いてください")
	var count_text: String = hz.str_of(await hz.talk._eval(ctx, st[1]))
	if m.stopped:
		return ""
	var t := count_text.strip_edges()
	if not t.is_valid_float():
		return hz._t("emit needs a number: %s", "emit には数が要ります: %s") % count_text
	var many := int(floor(t.to_float() + 0.5))
	var o = await hz.talk.object(ctx, st[2], false) if st[2] is Dictionary else hz.talk.object_of_value(ctx, await hz.talk._eval(ctx, st[2]))
	if m.stopped:
		return ""
	if o is HZNode3D and o.kind == HZNode3D.EMITTER:
		# emit <n> from emitter3D <emitter> [at x,y,z] (PARTICLE-3D-SPEC-ja.md §4.2): at a world point, else from its shape
		var usage3: String = hz._t("Use emit <number> from emitter3D <emitter> [at x,y,z]", "emit <数> from emitter3D <エミッター> [at x,y,z] と書いてください")
		var at3 = null
		if st[3] != null:
			var xyz: PackedStringArray = hz.str_of(await hz.talk._eval(ctx, st[3])).split(",")
			if m.stopped:
				return ""
			if xyz.size() != 3:
				return usage3
			for c in xyz:
				if not c.strip_edges().is_valid_float():
					return usage3
			at3 = Vector3(xyz[0].strip_edges().to_float(), xyz[1].strip_edges().to_float(), xyz[2].strip_edges().to_float())
		var out3 := HZParticles3D.emit_from(o, maxi(0, many), at3)
		hz.result = str(out3) if out3 < maxi(0, many) else ""
		return ""
	if not (o is HZEmitter2D):
		return usage
	var at = null
	if st[3] != null:
		var xy: PackedStringArray = hz.str_of(await hz.talk._eval(ctx, st[3])).split(",")
		if m.stopped:
			return ""
		if xy.size() < 2 or not xy[0].strip_edges().is_valid_float() or not xy[1].strip_edges().is_valid_float():
			return usage
		at = [xy[0].strip_edges().to_float(), xy[1].strip_edges().to_float()]
	var e: HZEmitter2D = o
	e.read_settings()
	var room := HZEmitter2D.CARD_MAX - (particles(hz.this_card) if hz.this_card != null else 0)
	var out := e.emit(maxi(0, many), at, room)
	hz.result = str(out) if out < maxi(0, many) else ""
	return ""


## An emitter deleted (delete emitter2D, delete spawned, a burst done): out of its owner now, freed at the end of the frame
func remove_emitter(e: Node, quiet: bool = false) -> void:
	var em := e as HZEmitter2D
	if em == null or em.dead:
		return
	em.dead = true
	em.count = 0
	var p := em.get_parent()
	if p != null:
		p.remove_child(em)
	_spawned.erase(em)
	if not quiet and not em.spawned:
		hz.changes.dirty = true
	hz.free_node(em)


## emitter2D "Rain", card emitter2D 2, emitter2D id 7 (Emitters.find: an id, a name, a number; the card's, then its
## background's)
func find_emitter(key: Variant, by_id: bool, layer: String = "") -> HZEmitter2D:
	var cd: HZCard = hz.this_card
	if cd == null:
		return null
	var r: String = hz.str_of(key).strip_edges()
	for o in ([cd] if layer == "card" else [hz.background_of()] if layer == "background" else [cd, hz.background_of()]):
		var e := _emitter_in(o, r, by_id)
		if e != null:
			return e
	return null


func emitters_of(owner: Node) -> Array:
	var out: Array = []
	var h := holder(owner)
	if h != null:
		for k in h.get_children():
			if k is HZEmitter2D and not k.dead:
				out.append(k)
	return out


func _emitter_in(owner: Node, r: String, by_id: bool) -> HZEmitter2D:
	if owner == null:
		return null
	var list := emitters_of(owner)
	if by_id:
		for e in list:
			if str(e.hz_id) == r:
				return e
		return null
	for e in list:
		if e.hz_name != "" and e.hz_name.to_lower() == r.to_lower():
			return e
	if r != "" and r.length() < 9 and r.is_valid_int() and not r.begins_with("-") and not r.begins_with("+"):
		var n := r.to_int()
		if n >= 1 and n <= list.size():
			return list[n - 1]
	return null
