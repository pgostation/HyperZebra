class_name HZFollow3D
extends RefCounted
## Cameras that follow (HyperZebra's Follow3D and FollowView3D, FOLLOW-CAMERA-3D-SPEC-ja.md): the same sums, step for step.
## Each camera with a followTarget is put where it should be after the walkers at each frame (HZ._process, after
## HZWalk3D.poll) and after the stepFrame handlers, tweens and sprites at each game step (HZGame._after_steps), so what it
## follows never shakes in the picture. Godot's SpringArm3D is not used: its walls and lag are not HyperZebra's.
##
## The clock: a walker's place is worked out from the real clock (HZWalk3D), so a camera that follows one steps by that
## clock; anything else (a script, a tween, a body) moves at the game's ticks, so the camera steps by the game clock then,
## as HyperZebra's Follow3D.sourceTime keeps to the steps of what moves it.
##
## Also here: tween the camera (CameraBlend3D: the picture from one camera to another), viewOffset, the camera's shake on
## the card's 3D, and the drag that turns a camera the player controls (followControl).

const NONE := 0
const MOVING := 1
const FRONT := 2
const BEHIND_NAMES := ["none", "moving", "front"]
const BLOCKS_NAMES := ["auto", "true", "false"]


## The sums of one camera (FollowView3D), with neither the clock nor the screen
class View:
	extends RefCounted
	## How far (m) it must have gone along the ground before the way it goes is taken again (followBehind moving)
	const STRIDE := 0.05
	## Coming toward the camera, nearer than this (degrees) to straight at it: it turns more slowly, not at all at 180
	const FACING := 60.0
	const STEERED_HALF := 0.6
	const ACROSS_FROM := 45.0
	const ACROSS_TO := 90.0
	## followAvoid: how near (m) it may come, how much of what is left it goes back out each 1/60 s, how thick the view is
	const ARM_MIN := 0.3
	const ARM_BACK := 0.95
	const ARM_RADIUS := 0.2
	## the longest step worked out in one, and the most steps one is cut into
	const SUB := 1.0 / 240.0
	const MAX_SUBS := 64

	var distance := 5.0
	var pitch := 20.0
	var yaw := 0.0
	var offset := PackedFloat64Array([0, 1, 0])
	var behind := 0
	var lag_side := 0.9
	var lag_up := 0.9
	var turn_lag := 0.96
	var look_ahead := 0.0
	var steered := false
	var turn_held := false
	var target_walks := false
	var deadzone := 0.0
	## x1,y1,z1,x2,y2,z2 (NAN: open that way), or null
	var bounds: Variant = null
	## several it follows: how far it should stand to show them all (NAN: followDistance)
	var spread := NAN
	var _spread_now := NAN
	var _spread_was := NAN

	var started := false
	var arm := NAN
	var _arm_free := NAN
	var _arm_want := NAN
	var look := PackedFloat64Array([0, 0, 0])
	var _goal_was := PackedFloat64Array([0, 0, 0])
	var _target_was := PackedFloat64Array([0, 0, 0])
	var _trail := PackedFloat64Array([0, 0, 0])
	var _held := PackedFloat64Array([0, 0, 0])
	var _anchor := PackedFloat64Array([0, 0, 0])
	var heading := 0.0
	var heading_want := 0.0
	var _body_was := 0.0
	var _fresh := false

	func distance_now() -> float:
		return distance if is_nan(spread) or is_nan(_spread_now) else _spread_now

	## One step: dt seconds since the last, what it follows at, and the way that faces (degrees about Y, +Z ahead)
	func step(dt: float, target: PackedFloat64Array, body_yaw: float) -> void:
		if not started:
			start(target, body_yaw)
			return
		if not (dt > 0):
			dt = 0
		# moved further than twice the distance in one step (put in another room): the camera goes with it at once
		var jx := target[0] - _target_was[0]
		var jy := target[1] - _target_was[1]
		var jz := target[2] - _target_was[2]
		if sqrt(jx * jx + jy * jy + jz * jz) > 2 * maxf(maxf(distance, distance_now()), 0.5):
			start(target, body_yaw)
			return
		var n := 1 if dt <= SUB else int(minf(MAX_SUBS, ceil(dt / SUB)))
		var from := _target_was.duplicate()
		var u := PackedFloat64Array([0, 0, 0])
		var yaw_from := _body_was
		var turned := wrap_deg(body_yaw - _body_was)
		if is_nan(spread):
			_spread_now = NAN
			_spread_was = NAN
		elif is_nan(_spread_now) or is_nan(_spread_was):
			_spread_now = spread
			_spread_was = spread
		var s0 := _spread_was
		for i in range(1, n + 1):
			var f := float(i) / n
			for a in 3:
				u[a] = target[a] if i == n else from[a] + (target[a] - from[a]) * f
			if not is_nan(spread):
				var g0 := s0 + (spread - s0) * (i - 1) / n
				var g := spread if i == n else s0 + (spread - s0) * f
				_spread_now = lagged(_spread_now, g0, g, rate(lag_side), dt / n)
			_sub(dt / n, u, body_yaw if i == n else wrap_deg(yaw_from + turned * f))
		_spread_was = spread
		_body_was = body_yaw

	func _sub(dt: float, target: PackedFloat64Array, body_yaw: float) -> void:
		_turn(dt, target, body_yaw)
		if look_ahead > 0:
			var k := 1.0 / look_ahead
			_trail[0] = lagged(_trail[0], _target_was[0], target[0], k, dt)
			_trail[2] = lagged(_trail[2], _target_was[2], target[2], k, dt)
		else:
			_trail[0] = target[0]
			_trail[2] = target[2]
		_trail[1] = target[1]
		var goal := _goal(target, true)
		if _fresh:
			_goal_was = goal.duplicate()
			_fresh = false
		var ks := rate(lag_side)
		var ku := rate(lag_up)
		look[0] = lagged(look[0], _goal_was[0], goal[0], ks, dt)
		look[1] = lagged(look[1], _goal_was[1], goal[1], ku, dt)
		look[2] = lagged(look[2], _goal_was[2], goal[2], ks, dt)
		_goal_was = goal.duplicate()
		_target_was = target.duplicate()

	## At once where it should be: the first step, after a jump
	func start(target: PackedFloat64Array, body_yaw: float) -> void:
		heading = body_yaw
		heading_want = body_yaw
		_body_was = body_yaw
		_trail = target.duplicate()
		_anchor = target.duplicate()
		_target_was = target.duplicate()
		var goal := _goal(target, false)
		look = goal.duplicate()
		_goal_was = goal.duplicate()
		_spread_now = spread
		_spread_was = spread
		started = true
		_fresh = false

	## It follows another: from where it looks now, lagging toward the new goal
	func retarget(target: PackedFloat64Array) -> void:
		if not started:
			return
		_trail = target.duplicate()
		_anchor = target.duplicate()
		_target_was = target.duplicate()
		_held[0] = NAN
		_fresh = true

	## Following again from a camera a script put somewhere: the camera stays where it is and lags toward its place
	func resume(camera: PackedFloat64Array, cam_yaw: float, target: PackedFloat64Array) -> void:
		if behind != NONE:
			heading = wrap_deg(cam_yaw - 180 - yaw)
			heading_want = heading
		var y := deg_to_rad(camera_yaw())
		var p := deg_to_rad(pitch_now())
		if not is_nan(spread) and is_nan(_spread_now):
			_spread_now = spread
			_spread_was = spread
		var d := distance_now()
		look[0] = camera[0] - d * sin(y) * cos(p)
		look[1] = camera[1] - d * sin(p)
		look[2] = camera[2] - d * cos(y) * cos(p)
		started = true
		retarget(target)

	func _turn(dt: float, target: PackedFloat64Array, body_yaw: float) -> void:
		if behind == NONE:
			return
		if behind == FRONT:
			heading_want = body_yaw
		else:
			var dx := target[0] - _anchor[0]
			var dz := target[2] - _anchor[2]
			if sqrt(dx * dx + dz * dz) >= STRIDE:
				heading_want = rad_to_deg(atan2(dx, dz))
				_anchor = target.duplicate()
		var diff := wrap_deg(heading_want - heading)
		var k := 1.0 if turn_lag <= 0 else 1.0 - pow(minf(0.99, turn_lag), dt * 60)
		if steered and behind == MOVING:
			if turn_held or not target_walks:
				return
			k = minf(k, 1.0 - pow(0.5, dt / STEERED_HALF))
			k *= clampf((ACROSS_TO - absf(diff)) / (ACROSS_TO - ACROSS_FROM), 0, 1)
		if behind == MOVING:
			k *= clampf((180 - absf(diff)) / FACING, 0, 1)
		heading = wrap_deg(heading + diff * k)

	## Where it should look: what it follows with the offset and the look ahead, held by the deadzone, kept in the bounds
	func _goal(target: PackedFloat64Array, hold: bool) -> PackedFloat64Array:
		var y := deg_to_rad(camera_yaw())
		var rx := cos(y)
		var rz := -sin(y)
		var fx := -sin(y)
		var fz := -cos(y)
		var p := PackedFloat64Array([
			target[0] + rx * offset[0] + fx * offset[2] + (target[0] - _trail[0]),
			target[1] + offset[1],
			target[2] + rz * offset[0] + fz * offset[2] + (target[2] - _trail[2])])
		if deadzone > 0 and hold and not is_nan(_held[0]):
			var dx := p[0] - _held[0]
			var dz := p[2] - _held[2]
			var d := sqrt(dx * dx + dz * dz)
			if d > deadzone:
				_held[0] = p[0] - dx / d * deadzone
				_held[2] = p[2] - dz / d * deadzone
			_held[1] = p[1]
		else:
			_held = p.duplicate()
		var g := _held.duplicate()
		if bounds != null:
			for a in 3:
				var lo: float = bounds[a]
				var hi: float = bounds[a + 3]
				if not is_nan(lo) and not is_nan(hi) and lo > hi:
					var t := lo
					lo = hi
					hi = t
				if not is_nan(lo) and g[a] < lo:
					g[a] = lo
				if not is_nan(hi) and g[a] > hi:
					g[a] = hi
		return g

	## followAvoid's step: the view is free for free metres: in before a wall at once, back out by 5% each 1/60 s
	func wall(free: float, dt: float) -> void:
		var want := maxf(0, distance_now())
		free = minf(want, maxf(minf(ARM_MIN, want), free))
		var holding := not is_nan(arm) and not is_nan(_arm_want) and arm < _arm_want - 1e-9
		if is_nan(arm) or free <= arm or not holding:
			arm = free
		else:
			arm = free - (free - arm) * pow(ARM_BACK, maxf(0, dt) * 60)
		_arm_free = free
		_arm_want = want

	func no_wall() -> void:
		arm = NAN
		_arm_free = NAN
		_arm_want = NAN

	func arm_now() -> float:
		var d := maxf(0, distance_now())
		return d if is_nan(arm) else minf(arm, d)

	## From the point it looks at toward the camera (a unit vector); its right and its up as the camera sees them
	func away() -> PackedFloat64Array:
		var y := deg_to_rad(camera_yaw())
		var p := deg_to_rad(pitch_now())
		return PackedFloat64Array([sin(y) * cos(p), sin(p), cos(y) * cos(p)])

	func right() -> PackedFloat64Array:
		var y := deg_to_rad(camera_yaw())
		return PackedFloat64Array([cos(y), 0, -sin(y)])

	func up() -> PackedFloat64Array:
		var y := deg_to_rad(camera_yaw())
		var p := deg_to_rad(pitch_now())
		return PackedFloat64Array([-sin(y) * sin(p), cos(p), -cos(y) * sin(p)])

	func camera_yaw() -> float:
		return yaw if behind == NONE else wrap_deg(heading + 180 + yaw)

	func pitch_now() -> float:
		return clampf(pitch, -90, 90)

	func position() -> PackedFloat64Array:
		var y := deg_to_rad(camera_yaw())
		var p := deg_to_rad(pitch_now())
		var d := arm_now()
		return PackedFloat64Array([look[0] + d * sin(y) * cos(p), look[1] + d * sin(p), look[2] + d * cos(y) * cos(p)])

	## Its turn as the rotation property's degrees x,y,z
	func rotation() -> PackedFloat64Array:
		return PackedFloat64Array([-pitch_now(), camera_yaw(), 0])

	func settled() -> bool:
		if not started:
			return true
		for a in 3:
			if absf(look[a] - _goal_was[a]) > 1e-4:
				return false
		if look_ahead > 0 and (absf(_trail[0] - _target_was[0]) > 1e-4 or absf(_trail[2] - _target_was[2]) > 1e-4):
			return false
		if not is_nan(arm) and not is_nan(_arm_free) and arm < _arm_free - 1e-4:
			return false
		if not is_nan(spread) and not is_nan(_spread_now) and absf(_spread_now - spread) > 1e-4:
			return false
		if behind == NONE:
			return true
		var d := absf(wrap_deg(heading_want - heading))
		return d < 0.01 or steered and behind == MOVING and (turn_held or not target_walks or d >= ACROSS_TO)

	## A lag's rate (per second) from what is left after 1/60 s; INF: none
	static func rate(lag: float) -> float:
		if not (lag > 0):
			return INF
		return -60 * log(minf(0.99, lag))

	## Where y comes to after dt seconds of a lag of rate k toward a goal that went from u0 to u in a straight line meanwhile
	static func lagged(y: float, u0: float, u: float, k: float, dt: float) -> float:
		if is_inf(k):
			return u
		var kd := k * dt
		var e := exp(-kd)
		var g := 1 - kd / 2 if kd < 1e-6 else (1 - e) / kd
		return u - (u - u0) * g + (y - u0) * e

	static func wrap_deg(deg: float) -> float:
		deg = fmod(deg, 360.0)
		if deg > 180:
			deg -= 360
		if deg < -180:
			deg += 360
		return deg


## A camera that follows: its sums, when it last stepped (both clocks), the card it was last on, set aside by a script
class On:
	extends RefCounted
	var view := View.new()
	var real_t := 0.0
	var game_t := 0.0
	var card: Node = null
	var aside := false
	var retarget := false
	var resume := false
	var put: Variant = null
	var away := false
	var turn_x := 0.0
	var turn_y := 0.0
	## followControl: when the player last turned it (seconds), the followYaw it goes back to, how fast what it follows goes
	var looked_at := -INF
	var yaw_rest := NAN
	var speed := 0.0
	var at_was: Variant = null


static var _on := {}
## what a camera too near hides: the node it follows → that camera
static var _hidden := {}
## Whether a camera on the card shown takes the controller's right stick
static var turns_by_pad := false

const PITCH_MIN := -20.0
const PITCH_MAX := 75.0
const BACK_AFTER := 2.0
const BACK_SPEED := 0.3
const HIDE_NEAR := 0.6
const FILL := 0.85
const LOOK_SLOP := 6


static func _back_rate() -> float:
	return log(2.0) / 0.6


# ---------------------------------------------------------------------------------------------- the words (HZNode3D's properties)

## Its followTarget was set: from nothing (it starts at once), to another (it lags there), to the same (it follows again)
static func target_set(cam: HZNode3D, was: String, now: String) -> void:
	unhide(cam)
	if now.is_empty():
		_on.erase(cam)
		return
	var o: On = _on.get(cam)
	if o == null or was.is_empty():
		_on.erase(cam)
		return
	o.card = HZ.this_card
	if was != now:
		o.retarget = true
	elif o.aside:
		o.resume = true
	o.aside = false


## set the following: false sets it aside where it is; true takes it up again from there
static func set_following(cam: HZNode3D, on: bool) -> void:
	var o: On = _on.get(cam)
	if on:
		if o != null and o.aside:
			o.aside = false
			o.resume = true
			o.card = HZ.this_card
		return
	if cam.follow_target.is_empty():
		return
	if o == null:
		o = On.new()
		_on[cam] = o
	o.aside = true
	o.card = HZ.this_card


## A script placed it (its position, rotation, lookAt, view, or a tween of them): set aside, as a walker's walk stops
static func placed(cam: HZNode3D) -> void:
	if cam.kind == HZNode3D.CAMERA and not cam.follow_target.is_empty():
		set_following(cam, false)


static func following(cam: HZNode3D) -> bool:
	if cam.follow_target.is_empty():
		return false
	var o: On = _on.get(cam)
	return o == null or not o.aside


## A script reads its place: put where it is now first (as a walker is)
static func catch_up(cam: HZNode3D) -> void:
	if cam.follow_target.is_empty() or HZ.game == null or HZ.game.still() or HZ.this_card == null:
		return
	var v: HZView3D = HZ.view3d
	if v == null or not v.worlds().has(cam.world()):
		return
	_step(cam, HZ.this_card)


## Another card is shown: the cameras start again when they are shown (those touched on this one keep being set aside)
static func visit(cd: Node) -> void:
	for cam in _on.keys():
		if (_on[cam] as On).card != cd:
			_on.erase(cam)
	_show_hidden()
	_hidden.clear()
	turns_by_pad = false
	_look_cam = null
	_looking = false
	for o: On in _on.values():
		o.view.started = false
		o.retarget = false
		o.resume = false


## A stack closed
static func clear() -> void:
	_on.clear()
	_hidden.clear()
	turns_by_pad = false
	_look_cam = null
	_looking = false


## followControl or followYaw was set by a script: no going back to a turn before it
static func control_set(cam: HZNode3D) -> void:
	var o: On = _on.get(cam)
	if o != null:
		o.yaw_rest = NAN
	if not cam.follow_control and _look_cam == cam:
		_look_cam = null
		_looking = false


# ---------------------------------------------------------------------------------------------- following

## Puts the cameras that follow in the card's 3D where they should be (after the walkers; after a game step)
static func poll(view: HZView3D) -> void:
	if view == null or not is_instance_valid(view) or HZ.stack == null or HZ.this_card == null or HZ.game == null:
		return
	if HZ.game.still():
		return
	var cams := []
	var turns := false
	for n in view.shown_nodes():
		if is_instance_valid(n) and n.kind == HZNode3D.CAMERA and not n.follow_target.is_empty() and not cams.has(n):
			cams.append(n)
			turns = turns or n.follow_control
	turns_by_pad = turns
	for cam in cams:
		_step(cam, HZ.this_card)


## One camera's step (Follow3D.step)
static func _step(cam: HZNode3D, cd: Node) -> void:
	var o: On = _on.get(cam)
	if o != null and o.aside:
		o.away = true
		unhide(cam)
		return
	var yaw := [0.0]
	var at = where_is(cam, yaw)
	if at == null:
		if o != null:
			o.away = true
		unhide(cam)
		return
	if o == null:
		o = On.new()
		_on[cam] = o
	o.card = cd
	var v := o.view
	# the clock of what moves it: a walker's place goes by the real clock, anything else by the game's steps
	var tn := target(cam)
	var real_now := HZWorld3D.clock()
	var game_now: float = HZ.game.clock
	var walker := tn != null and tn.kind == HZNode3D.MODEL and HZWalk3D.walking(tn) and tn.physics != "character"
	var dt := 0.0
	if v.started and not o.away:
		dt = maxf(0, real_now - o.real_t) if walker else maxf(0, game_now - o.game_t)
		dt = floorf(dt * 1e9 + 1e-3) / 1e9 # (whole nanoseconds, as HyperZebra's clock counts: a 60th is 16666666)
	o.real_t = real_now
	o.game_t = game_now
	var t_now := real_now
	_control(cam, o, dt, at, t_now)
	_settings(cam, v)
	v.steered = cam.follow_control
	v.turn_held = cam.follow_control and o.looked_at != -INF and t_now - o.looked_at < BACK_AFTER
	v.target_walks = o.speed > BACK_SPEED
	v.spread = spread(cam, v, at)
	if o.resume and v.started:
		var c := cam.world_position()
		v.resume(PackedFloat64Array([c.x, c.y, c.z]), HZWalk3D.yaw_of(cam.world_rotation()), at)
	elif o.retarget and v.started:
		v.retarget(at)
	o.resume = false
	o.retarget = false
	if o.away:
		o.away = false
		o.put = null
	v.step(dt, at, yaw[0])
	if cam.follow_avoid:
		v.wall(free_view(v, walls(cam, targets(cam))), dt)
	else:
		v.no_wall()
	if cam.follow_avoid and tn != null and v.arm_now() < HIDE_NEAR:
		hide(cam, tn)
	else:
		unhide(cam)
	var p := v.position()
	var r := v.rotation()
	var pos := Vector3(p[0], p[1], p[2])
	var tx := HZPresets3D.f32(r[0])
	var ty := HZPresets3D.f32(r[1])
	if o.put == null or o.put != pos or o.turn_x != tx or o.turn_y != ty:
		o.put = pos
		o.turn_x = tx
		o.turn_y = ty
		cam.follow_place(pos, HZNode3D.quat_from_euler(tx, ty, 0))


# ---------------------------------------------------------------------------------------------- the player turns it (§3.3)

static func _control(cam: HZNode3D, o: On, dt: float, at: PackedFloat64Array, t: float) -> void:
	if o.at_was != null and dt > 0:
		o.speed = Vector2(at[0] - o.at_was[0], at[2] - o.at_was[2]).length() / dt
	o.at_was = at.duplicate()
	if not cam.follow_control:
		o.yaw_rest = NAN
		return
	var lx := _look("look x")
	var ly := _look("look y")
	if (lx != 0 or ly != 0) and dt > 0:
		# (look x to the right turns the view to the right: the camera goes round the other way)
		_turn(cam, o, -lx * cam.follow_turn_speed[0] * dt, ly * cam.follow_turn_speed[1] * dt)
		o.looked_at = t
	if cam.follow_behind != NONE and not is_nan(o.yaw_rest) and dt > 0 and t - o.looked_at > BACK_AFTER and o.speed > BACK_SPEED:
		var d := View.wrap_deg(o.yaw_rest - cam.follow_yaw)
		if absf(d) < 0.05:
			cam.follow_yaw = o.yaw_rest
			o.yaw_rest = NAN
		else:
			cam.follow_yaw = HZPresets3D.f32(cam.follow_yaw + d * (1 - exp(-dt * _back_rate())))


## An action's value now, without marking it read (InputActions.peek)
static func _look(name: String) -> float:
	var a = HZ.game.actions().get(name)
	return 0.0 if a == null else HZ.game.action_value(a, false)


static func _turn(cam: HZNode3D, o: On, round_by: float, down: float) -> void:
	if is_nan(o.yaw_rest):
		o.yaw_rest = cam.follow_yaw
	cam.follow_yaw = HZPresets3D.f32(cam.follow_yaw + round_by)
	var p := cam.follow_pitch
	var q := p + down
	if down > 0 and q > PITCH_MAX:
		q = maxf(p, PITCH_MAX)
	if down < 0 and q < PITCH_MIN:
		q = minf(p, PITCH_MIN)
	cam.follow_pitch = HZPresets3D.f32(q)


## A press that may turn a camera by a drag: the camera, where the press was and was last, whether it moved past LOOK_SLOP
static var _look_cam: HZNode3D = null
static var _look_from := Vector2.ZERO
static var _look_last := Vector2.ZERO
static var _look_width := 1
static var _looking := false


## A press on the card's 3D (a node or the card; never a part), at a card point
static func look_press(at: Vector2) -> void:
	_look_cam = null
	_looking = false
	var v: HZView3D = HZ.view3d
	if v == null or not v.visible or HZ.stack == null:
		return
	var cam := v.camera()
	if cam == null or not cam.follow_control or cam.follow_target.is_empty() or not following(cam):
		return
	_look_cam = cam
	_look_from = at
	_look_last = at
	_look_width = maxi(1, HZ.stack.data.card_size.x)


## The pointer moved while pressed: past LOOK_SLOP pixels, a drag across the card turns the camera 180°
static func look_drag(at: Vector2) -> void:
	var cam := _look_cam
	if cam == null or not is_instance_valid(cam):
		return
	if not _looking:
		if at.distance_to(_look_from) <= LOOK_SLOP:
			return
		_looking = true
	var dx := int(at.x) - int(_look_last.x)
	var dy := int(at.y) - int(_look_last.y)
	_look_last = at
	if dx == 0 and dy == 0:
		return
	var o: On = _on.get(cam)
	if o == null:
		o = On.new()
		o.card = HZ.this_card
		_on[cam] = o
	var k := 180.0 / _look_width
	_turn(cam, o, -dx * k * (-1 if cam.follow_turn_speed[0] < 0 else 1), dy * k * (-1 if cam.follow_turn_speed[1] < 0 else 1))
	o.looked_at = HZWorld3D.clock()


## Let go: whether it was a drag that turned the camera (no mouseUp then)
static func look_release(at: Vector2) -> bool:
	if _look_cam == null:
		return false
	look_drag(at)
	var was := _looking
	_look_cam = null
	_looking = false
	return was


static func looking() -> bool:
	return _looking


# ---------------------------------------------------------------------------------------------- walls (followAvoid, §4.2)

static func hide(cam: HZNode3D, t: HZNode3D) -> void:
	if _hidden.get(t) == cam:
		return
	_hidden[t] = cam
	_redraw_layers(t)


static func unhide(cam: HZNode3D) -> void:
	for t in _hidden.keys():
		if _hidden[t] == cam:
			_hidden.erase(t)
			if is_instance_valid(t):
				_redraw_layers(t)


static func _show_hidden() -> void:
	var was := _hidden.keys()
	_hidden.clear()
	for t in was:
		if is_instance_valid(t):
			_redraw_layers(t)


static func _redraw_layers(n: Node) -> void:
	if n is HZNode3D:
		(n as HZNode3D).put_layers()
	for c in n.get_children():
		if c is HZNode3D:
			_redraw_layers(c)


## Whether a node is drawn hidden from the cameras that follow it from too near (it, or what it is in)
static func hidden(n: HZNode3D) -> bool:
	if _hidden.is_empty():
		return false
	var u := n
	for i in 64:
		if u == null:
			return false
		if _hidden.has(u):
			return true
		u = u.parent_node()
	return false


## Whether this camera hides something it follows
static func hides(cam: HZNode3D) -> bool:
	return not _hidden.is_empty() and cam in _hidden.values()


## How far the view from the point it looks at toward the camera is free (the middle ray and four beside it)
static func free_view(v: View, walls_now: Array) -> float:
	var want := maxf(0, v.distance_now())
	var r := View.ARM_RADIUS
	if walls_now.is_empty() or want <= 0:
		return want
	var o := Vector3(v.look[0], v.look[1], v.look[2])
	var d := v.away()
	var right := v.right()
	var up := v.up()
	var best := _ray(o, Vector3(d[0], d[1], d[2]), want + r, walls_now) - r
	for k in 4:
		var sx := r if (k & 1) == 0 else -r
		var sy := r if (k & 2) == 0 else -r
		var q := Vector3(d[0] * want + right[0] * sx + up[0] * sy, d[1] * want + right[1] * sx + up[1] * sy,
			d[2] * want + right[2] * sx + up[2] * sy)
		best = minf(best, _ray(o, q, want + r, walls_now) - r)
	return best


static func _ray(o: Vector3, d: Vector3, most: float, walls_now: Array) -> float:
	var best := most
	var dir := d.normalized()
	if dir == Vector3.ZERO:
		return best
	for n: HZNode3D in walls_now:
		var h := n.cast_ray(o, dir, best)
		if not h.is_empty() and h.distance < best:
			best = h.distance
	return best


## The walls a camera that follows comes in before: blocksCamera true, or auto and solid, a side of 1 m or more and not moving;
## never what it follows nor anything in that
static func walls(cam: HZNode3D, followed: Array) -> Array:
	var v: HZView3D = HZ.view3d
	if v == null:
		return []
	var out := []
	for n in v.shown_nodes():
		if not is_instance_valid(n) or n.kind != HZNode3D.MODEL or n.blocks_camera == 2 or not n.is_shown():
			continue
		if n.mesh_key().is_empty():
			continue
		var is_followed := false
		var moves := false
		var u: HZNode3D = n
		for i in 64:
			if u == null:
				break
			if followed.has(u):
				is_followed = true
				break
			if not u.animation.is_empty() or not u.walk_animation.is_empty() or HZWalk3D.walking(u) \
					or u.physics != "none" and u.physics != "static":
				moves = true
			u = u.parent_node()
		if is_followed:
			continue
		if n.blocks_camera == 0 and (moves or not n.solid() or n.longest_side() < 1):
			continue
		out.append(n)
	return out


# ---------------------------------------------------------------------------------------------- what it follows

static func _settings(cam: HZNode3D, v: View) -> void:
	v.distance = cam.follow_distance
	v.pitch = cam.follow_pitch
	v.yaw = cam.follow_yaw
	v.offset = cam.follow_offset.duplicate()
	v.behind = cam.follow_behind
	v.lag_side = cam.follow_lag[0]
	v.lag_up = cam.follow_lag[1] if cam.follow_lag.size() > 1 else cam.follow_lag[0]
	v.turn_lag = cam.follow_turn_lag
	v.look_ahead = cam.follow_look_ahead
	v.deadzone = cam.follow_deadzone
	v.bounds = null if cam.follow_bounds == null else (cam.follow_bounds as PackedFloat64Array).duplicate()


## Where what it follows is now (a walker put where its walk has taken it), and the way it faces; null when it is not there.
## Several: the middle of the box round those there now, facing as the first of them
static func where_is(cam: HZNode3D, yaw: Array) -> Variant:
	var t := cam.follow_target
	if t.contains("\n"):
		var lo: Variant = null
		var hi: Variant = null
		var faced := false
		for line in t.split("\n"):
			var y1 := [0.0]
			var at = _where_one(cam, line, y1)
			if at == null:
				continue
			if not faced:
				yaw[0] = y1[0]
				faced = true
			if lo == null:
				lo = (at as PackedFloat64Array).duplicate()
				hi = (at as PackedFloat64Array).duplicate()
			else:
				for a in 3:
					lo[a] = minf(lo[a], at[a])
					hi[a] = maxf(hi[a], at[a])
		if lo == null:
			return null
		return PackedFloat64Array([(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2])
	return _where_one(cam, t, yaw)


static func _where_one(cam: HZNode3D, t: String, yaw: Array) -> Variant:
	var xyz = point(t)
	if xyz != null:
		yaw[0] = 0.0
		return PackedFloat64Array([xyz[0], xyz[1], xyz[2]])
	var n := named(cam, t)
	if n == null:
		return null
	if n.kind == HZNode3D.MODEL:
		HZWalk3D.catch_up(n)
	var w := n.world_transform()
	var f := w.basis * Vector3(0, 0, 1)  # (+Z turned: its front, as walk3D's)
	yaw[0] = 0.0 if Vector2(f.x, f.z).length() < 1e-6 else rad_to_deg(atan2(f.x, f.z))
	return PackedFloat64Array([w.origin.x, w.origin.y, w.origin.z])


## A followTarget that is a point x,y,z, else null
static func point(t: String) -> Variant:
	if not t.contains(","):
		return null
	var f = HZNode3D.numbers(t)
	return f if f != null and f.size() == 3 else null


## The 3D object it follows (the first, when it follows several)
static func target(cam: HZNode3D) -> HZNode3D:
	for line in cam.follow_target.split("\n"):
		var n := named(cam, line)
		if n != null:
			return n
	return null


static func targets(cam: HZNode3D) -> Array:
	var out := []
	for line in cam.follow_target.split("\n"):
		var n := named(cam, line)
		if n != null and not out.has(n):
			out.append(n)
	return out


## One it follows by name: in the camera's own space, else the card's other (a card's: its background's, and back)
static func named(cam: HZNode3D, nm: String) -> HZNode3D:
	var t := nm.strip_edges()
	if t.is_empty() or point(t) != null:
		return null
	var w := cam.world()
	var n: HZNode3D = null if w == null else w.node_named(t)
	if n == null and HZ.view3d != null:
		for other in HZ.view3d.worlds():
			if other != w:
				n = other.node_named(t)
				if n != null:
					break
	return null if n == cam else n


# ---------------------------------------------------------------------------------------------- several to show (§3.6)

## How far the camera stands to show all it follows (at least followDistance, at most its second number); NAN: one only
static func spread(cam: HZNode3D, v: View, middle: Variant) -> float:
	if not cam.follow_target.contains("\n") or cam.orthographic or middle == null:
		return NAN
	var tv := tan(deg_to_rad(clampf(cam.field_of_view, 1, 179)) / 2) * FILL
	var th := tv * _aspect(cam)
	var y := deg_to_rad(v.camera_yaw())
	var rx := cos(y)
	var rz := -sin(y)
	var fx := -sin(y)
	var fz := -cos(y)
	var look := PackedFloat64Array([middle[0] + rx * v.offset[0] + fx * v.offset[2], middle[1] + v.offset[1],
		middle[2] + rz * v.offset[0] + fz * v.offset[2]])
	var aw := v.away()
	var ri := v.right()
	var u := v.up()
	var need := 0.0
	for line in cam.follow_target.split("\n"):
		for q: Vector3 in _corners(cam, line):
			var dx := q.x - look[0]
			var dy := q.y - look[1]
			var dz := q.z - look[2]
			var sx := dx * ri[0] + dy * ri[1] + dz * ri[2]
			var sy := dx * u[0] + dy * u[1] + dz * u[2]
			var sz := dx * aw[0] + dy * aw[1] + dz * aw[2]
			need = maxf(need, maxf(sz + absf(sx) / th, sz + absf(sy) / tv))
	var d := maxf(cam.follow_distance, need)
	return d if is_nan(cam.follow_distance_max) else minf(d, cam.follow_distance_max)


static func _aspect(cam: HZNode3D) -> float:
	if not cam.view_rect.is_empty():
		return maxf(1, cam.view_rect[2] - cam.view_rect[0]) / maxf(1, cam.view_rect[3] - cam.view_rect[1])
	if HZ.stack == null:
		return 1.0
	var s: Vector2i = HZ.stack.data.card_size
	return float(s.x) / s.y if s.x > 0 and s.y > 0 else 1.0


## The corners of the box round one it follows (a model drawn: its mesh's; else its place)
static func _corners(cam: HZNode3D, line: String) -> Array:
	var xyz = point(line)
	if xyz != null:
		return [Vector3(xyz[0], xyz[1], xyz[2])]
	var n := named(cam, line)
	if n == null:
		return []
	var w := n.world_transform()
	var b = n.mesh_box() if n.kind == HZNode3D.MODEL else null
	if b == null:
		return [w.origin]
	var out := []
	var box := b as AABB
	for c in 8:
		out.append(w * Vector3(box.position.x if (c & 1) == 0 else box.end.x, box.position.y if (c & 2) == 0 else box.end.y,
			box.position.z if (c & 4) == 0 else box.end.z))
	return out


# ---------------------------------------------------------------------------------------------- the picture (CameraBlend3D)

## tween the camera (§3.4): the card's view mixes the picture from what it showed to the new camera's
class Blend:
	extends RefCounted
	var view: HZView3D
	var was: HZNode3D
	var midway := false
	var from: HZNode3D = null
	## the picture held still it comes from: [place, turn, field of view, orthographic, height], or null
	var still: Variant = null
	var k := 0.0


## Before the camera setting is set: what the picture comes from (from: the camera it comes from, "" what is shown); null:
## no 3D; a String: the error
static func blend_before(from: String) -> Variant:
	var v: HZView3D = HZ.view3d
	if v == null or not is_instance_valid(v):
		return null
	var b := Blend.new()
	b.view = v
	b.was = v.camera()
	b.still = null if b.was == null else HZView3D.picture_of(b.was)
	b.midway = v.blend != null
	if not from.is_empty():
		var f := v.shown_camera(from)
		if f == null:
			return HZ._t("No such camera: %s" % from, "そのカメラはありません: %s" % from)
		b.from = f
	return b


static func blend_begin(b: Blend) -> void:
	if b == null:
		return
	if b.from == null:
		var now := b.view.camera()
		if not b.midway and b.was != null and now != b.was:
			b.from = b.was
			b.still = null
		elif b.still == null and b.was != null:
			b.still = HZView3D.pose_of(b.was)
	else:
		b.still = null
	if b.from == null and b.still == null:
		return
	b.k = 0
	b.view.blend = b


static func blend_at(b: Blend, k: float) -> void:
	if b != null and b.view.blend == b:
		b.k = k


static func blend_end(b: Blend) -> void:
	if b != null and is_instance_valid(b.view) and b.view.blend == b:
		b.view.blend = null


## A picture's eye mixed with what the change of camera comes from
static func mix(b: Variant, e: Array) -> void:
	if b == null:
		return
	var bl := b as Blend
	var f: Variant = bl.still
	if f == null:
		if bl.from == null or not is_instance_valid(bl.from) or not bl.from.is_inside_tree():
			return
		f = HZView3D.pose_of(bl.from)
	if f[3] != e[3]:
		return
	var k := bl.k
	e[0] = (f[0] as Vector3) + ((e[0] as Vector3) - (f[0] as Vector3)) * k
	e[1] = _turn_between(f[1], e[1], k)
	e[2] = clampf(f[2] + (e[2] - f[2]) * k, 0.01, 179.99)
	e[4] = maxf(1e-4, f[4] + (e[4] - f[4]) * k)


static func _turn_between(a: Quaternion, b: Quaternion, k: float) -> Quaternion:
	var ea := HZNode3D.euler_from_quat(a)
	var eb := HZNode3D.euler_from_quat(b)
	return HZNode3D.quat_from_euler(ea.x + View.wrap_deg(eb.x - ea.x) * k, ea.y + View.wrap_deg(eb.y - ea.y) * k,
		ea.z + View.wrap_deg(eb.z - ea.z) * k)


## viewOffset (§3.5): the picture moved by x,y,z, turned by degrees x,y,z and widened by the field of view
static func offset(cam: HZNode3D, e: Array) -> void:
	var o := cam.view_offset
	var any := false
	for x in o:
		any = any or x != 0
	if not any:
		return
	e[0] = (e[0] as Vector3) + Vector3(o[0], o[1], o[2])
	if o[3] != 0 or o[4] != 0 or o[5] != 0:
		var r := HZNode3D.euler_from_quat(e[1])
		e[1] = HZNode3D.quat_from_euler(r.x + o[3], r.y + o[4], r.z + o[5])
	if not e[3]:
		e[2] = clampf(e[2] + o[6], 1, 179)


## The camera turned a little so the middle of the picture moves by the shake's x, y (card pixels of a picture height pixels
## high) and turns by its degrees (Scene3DPart.shake)
static func shake(e: Array, o: Array, height: float) -> void:
	if height <= 0:
		return
	var q: Quaternion = e[1]
	if e[3]:
		var k: float = e[4] / height
		var right := q * Vector3(1, 0, 0)
		var up := q * Vector3(0, 1, 0)
		e[0] = (e[0] as Vector3) - right * o[0] * k + up * o[1] * k
		e[1] = (q * HZNode3D.quat_from_euler(0, 0, o[2])).normalized()
		return
	var f := height / 2 / tan(deg_to_rad(e[2]) / 2)
	var down := rad_to_deg(atan(o[1] / f))
	var left := rad_to_deg(atan(o[0] / f))
	e[1] = (q * HZNode3D.quat_from_euler(down, left, o[2])).normalized()
