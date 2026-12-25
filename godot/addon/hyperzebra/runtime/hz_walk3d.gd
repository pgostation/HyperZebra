class_name HZWalk3D
extends RefCounted
## A model3D walking along a path (HyperZebra's Walk3D, 3D-RPG-SAMPLE-SPEC-ja.md §4.1-4.2): walk3D model3D "Boy" to x,y,z
## or … to model3D "Cat" [within d]. Where it is and which way it faces depend only on the time since it set off on the 3D
## clock (HZWorld3D.clock), as HyperZebra's: it goes at its walkSpeed along the floor (HZNavGrid3D: its height under it),
## turns toward each leg at its turnSpeed (+Z is the model's front), and at the end turns to face what it walked to.
## Each frame (poll) puts the walkers where they are now; a script reading a walker's values first puts it there too. At the
## end it gets walkEnd3D true (false: the goal could not be reached; it went as near as it could). Its walkAnimation plays
## (looping) while it walks, at the speed its walkStride says, and its idleAnimation when it stops.
## A physics character is steered by its walk (the physics moves it); walking to another node, it follows it (a new path
## every FOLLOW_CHECK seconds when that node has moved more than FOLLOW_MOVE m).

const STUCK := 1.5
const CORNER := 0.2
const ARRIVE := 0.08
const FOLLOW_CHECK := 0.25
const FOLLOW_MOVE := 0.3

## the walkers now (node: walk), and each space's grid (world: grid)
static var _walks := {}
static var _grids := {}

var node: HZNode3D
var grid: HZNavGrid3D
var points: Array = []
var along := PackedFloat64Array()
var speed := 1.4
var turn_speed := 540.0
var start_yaw := 0.0
var end_yaw := NAN
var start_time := 0.0
var reached := true
var character := false
var _ended := false
var _next := 1
var _yaw := 0.0
var _best := INF
var _last_time := 0.0
var _best_time := 0.0
var _target: HZNode3D = null
var _within := -1.0
var _target_at := Vector3.ZERO
var _looked := 0.0


func _init(n: HZNode3D, g: HZNavGrid3D, path: Array, yaw_at_end: float, got: bool) -> void:
	node = n
	grid = g
	points = path
	along.resize(points.size())
	for i in range(1, points.size()):
		var a: Vector3 = points[i - 1]
		var b: Vector3 = points[i]
		along[i] = along[i - 1] + HZNavGrid3D._f32(Vector2(b.x - a.x, b.z - a.z).length())
	speed = maxf(0.01, n.walk_speed)
	turn_speed = maxf(1, n.turn_speed)
	start_yaw = yaw_of(n.world_rotation())
	end_yaw = yaw_at_end
	reached = got
	start_time = HZWorld3D.clock()
	character = n.physics == "character"
	_yaw = start_yaw
	_last_time = start_time
	_best_time = start_time


# ---------------------------------------------------------------------------------------------- the words

## Sets the node walking to a point (to: Vector3) or to another node (toward), stopping within d of it (d < 0: its own
## radius and a little); "" or "unreachable", or {"error": text}
static func start(n: HZNode3D, to: Variant, toward: HZNode3D, within: float) -> Variant:
	if n.kind != HZNode3D.MODEL:
		return {"error": HZ._t("walk3D moves a model3D", "walk3D で歩かせられるのは model3D です")}
	if not (n.physics in ["none", "kinematic", "character"]):
		return {"error": HZ._t("walk3D moves a model3D without physics, a kinematic one or a character (%s)" % n.physics,
			"walk3D で歩かせられるのは、物理の無い model3D・kinematic・character です(%s)" % n.physics)}
	var w := n.world()
	var g := grid_of(w, n) if w != null else null
	if g == null:
		return {"error": HZ._t("There is nowhere to walk: no model3D in this 3D space is walkable",
			"歩ける所がありません。この 3D 空間に walkable の model3D がありません")}
	_walks.erase(n)
	var wk = _plan(n, g, to, toward, within)
	if wk is Dictionary:
		return wk
	_walks[n] = wk
	HZ.tweens.was_set(n, "transform") # (the walk places it from here on: TWEEN-SPEC-ja.md §5)
	n.walk_started()
	wk.update()
	return "" if wk.reached else "unreachable"


## A walk from where the node is now (the path made, not started), or {"error": text}
static func _plan(n: HZNode3D, g: HZNavGrid3D, to: Variant, toward: HZNode3D, within: float) -> Variant:
	var from := n.world_position()
	var goal: Vector3 = toward.world_position() if toward != null else to
	var got := [true]
	var p = g.path(from, goal, n.walk_radius, got)
	if p == null:
		return {"error": HZ._t("This model3D is not standing near anything walkable", "この model3D の近くに歩ける所がありません")}
	var yaw := NAN
	if toward != null:
		var d := within if within >= 0 else n.walk_radius + 0.5
		p = _stop_short(p, goal, d)
		got[0] = true
		var last: Vector3 = p[p.size() - 1]
		var dx := goal.x - last.x
		var dz := goal.z - last.z
		if Vector2(dx, dz).length() > 1e-3:
			yaw = rad_to_deg(atan2(dx, dz))
		if Vector2(dx, dz).length() > d + g.cell * 1.5:
			got[0] = false
	var wk := HZWalk3D.new(n, g, p, yaw, got[0])
	if toward != null:
		wk._target = toward
		wk._within = within
		wk._target_at = goal
		wk._looked = wk.start_time
	return wk


## Following a node that moved: a new path from here (the clip goes on); false when it cannot (it walks on as it was)
func _follow_on() -> bool:
	var now := HZWorld3D.clock()
	if now - _looked < FOLLOW_CHECK:
		return false
	_looked = now
	if not is_instance_valid(_target) or not _target.is_inside_tree() or not _target.is_shown():
		return false  # (gone: it walks to where it was)
	var at := _target.world_position()
	if Vector2(at.x - _target_at.x, at.z - _target_at.z).length() <= FOLLOW_MOVE:
		return false
	if _walks.get(node) != self:
		return false
	var w := _target.world()
	var g := grid_of(w, node) if w != null else null
	if g == null:
		return false
	var wk = _plan(node, g, null, _target, _within)
	if wk is Dictionary:
		return false
	if character:
		wk._yaw = _yaw
	_walks[node] = wk
	_ended = true  # (this one is done with: the new one goes on from here)
	node.walk_started()  # (the same clip goes on)
	wk.update()
	return true


## Stops it where it is (no walkEnd3D)
static func stop(n: HZNode3D) -> void:
	var wk = _walks.get(n)
	if wk != null:
		_walks.erase(n)
		if wk.character:
			wk._halt()
		n.walk_stopped()


static func walking(n: HZNode3D) -> bool:
	return _walks.has(n)


## Puts it where its walk has taken it now (a script reads its values)
static func catch_up(n: HZNode3D) -> void:
	var wk = _walks.get(n)
	if wk != null and not wk.character:
		wk.update()


## The path cut where it comes within d of the goal
static func _stop_short(p: Array, goal: Vector3, d: float) -> Array:
	var first: Vector3 = p[0]
	if Vector2(first.x - goal.x, first.z - goal.z).length() <= d:
		return [first]
	var out := [first]
	for i in range(1, p.size()):
		var a: Vector3 = p[i - 1]
		var b: Vector3 = p[i]
		if Vector2(b.x - goal.x, b.z - goal.z).length() > d:
			out.append(b)
			continue
		# where on a→b it first comes within d (the circle round the goal)
		var dx := b.x - a.x
		var dz := b.z - a.z
		var fx := a.x - goal.x
		var fz := a.z - goal.z
		var qa := dx * dx + dz * dz
		var qb := 2 * (fx * dx + fz * dz)
		var qc := fx * fx + fz * fz - d * d
		var disc := qb * qb - 4 * qa * qc
		var t := 1.0 if qa < 1e-9 or disc < 0 else (-qb - sqrt(disc)) / (2 * qa)
		t = clampf(t, 0, 1)
		out.append(Vector3(a.x + dx * t, a.y + (b.y - a.y) * t, a.z + dz * t))
		break
	return out


# ---------------------------------------------------------------------------------------------- the grid

## The nodes a space's walkers walk among: a card's space has its background's too
static func _space_nodes(w: HZWorld3D) -> Array:
	if w.is_background():
		return w.nodes
	var out := []
	var cd = w.get_parent()
	if cd is HZCard:
		var bgw := HZWorld3D.of(HZ.background_of_card(cd), false)
		if bgw != null:
			out.append_array(bgw.nodes)
	out.append_array(w.nodes)
	return out


## The grid of a card's 3D space (its own with its background's; none of its own: its background's), or null
static func grid_of_card(cd) -> HZNavGrid3D:
	if cd == null:
		return null
	var w := HZWorld3D.of(cd, false)
	if w == null and cd is HZCard:
		w = HZWorld3D.of(HZ.background_of_card(cd), false)
	return null if w == null else grid_of(w, null)


## The space's grid, made again when its walkable models or obstacles moved or changed (not the walkers themselves)
static func grid_of(w: HZWorld3D, walker: HZNode3D) -> HZNavGrid3D:
	var floors := []
	var walls := []
	var key := PackedStringArray()
	for n in _space_nodes(w):
		if n.kind != HZNode3D.MODEL or not n.is_shown():
			continue
		if not n.walkable and not n.obstacle:
			continue
		if n == walker or _walks.has(n):
			continue  # (a walker does not get in its own way)
		var mk: String = n.mesh_key()
		if mk.is_empty():
			continue
		(floors if n.walkable else walls).append(n)
		var t: Transform3D = n.world_transform()
		key.append(("f" if n.walkable else "w") + str(n.hz_id) + ":" + str(n.get_instance_id()) + ":" + mk + str([t.basis.x, t.basis.y, t.basis.z, t.origin]))
	var k := ";".join(key)
	var g: HZNavGrid3D = _grids.get(w)
	if g != null and g.key == k:
		return g
	if floors.is_empty():
		_grids.erase(w)
		return null
	var f := PackedFloat32Array()
	var wl := PackedFloat32Array()
	for n in floors:
		f.append_array(_triangles(n))
	for n in walls:
		wl.append_array(_triangles(n))
	g = HZNavGrid3D.build(f, wl, k)
	if g == null:
		_grids.erase(w)
	else:
		_grids[w] = g
	return g


## A model's faces in the space, nine numbers a triangle
static func _triangles(n: HZNode3D) -> PackedFloat32Array:
	var faces: PackedVector3Array = n.mesh_faces()
	var t: Transform3D = n.world_transform()
	var out := PackedFloat32Array()
	out.resize(faces.size() * 3)
	var o := 0
	for v in faces:
		var p := t * v
		out[o] = p.x
		out[o + 1] = p.y
		out[o + 2] = p.z
		o += 3
	return out


# ---------------------------------------------------------------------------------------------- moving

## Puts every walker of the spaces shown where it is now, and ends those that arrived
static func poll(view: HZView3D) -> void:
	if _walks.is_empty():
		return
	var shown := view.worlds()
	for n in _walks.keys():
		var wk = _walks.get(n)
		if wk == null:
			continue
		if not is_instance_valid(n) or not n.is_inside_tree() or n.world() == null:
			_walks.erase(n)  # (deleted)
			continue
		if not shown.has(n.world()):
			continue  # (another card's: it goes on when the card is shown again)
		wk.update()


## Puts the node where the walk has taken it now; at the end: off the list, walkEnd3D
func update() -> void:
	if _ended:
		return
	if _target != null and _follow_on():
		return
	if character:
		_steer()
		return
	var t := HZWorld3D.clock() - start_time
	var at := place_at(t)
	var yd := yaw_at(t)
	node.walk_place(at, yd[0])
	if yd[1]:
		_end(reached)


## off the list, its idle clip, walkEnd3D
func _end(got: bool) -> void:
	_ended = true
	if _walks.get(node) == self:
		_walks.erase(node)
	else:
		return
	node.walk_stopped()
	HZ.send_later(node, "walkEnd3D", ["true" if got else "false"], 0.000000001)


## A physics character's step: its walk toward the next point (slower near the goal), turned toward it
func _steer() -> void:
	var now := HZWorld3D.clock()
	var dt := maxf(0, now - _last_time)
	_last_time = now
	var at := node.world_position()
	var last := points.size() - 1
	while _next < last and Vector2(points[_next].x - at.x, points[_next].z - at.z).length() < CORNER:
		_next += 1
		_best = INF
		_best_time = now
	var to: Vector3 = points[mini(_next, last)]
	var dx := to.x - at.x
	var dz := to.z - at.z
	var dist := Vector2(dx, dz).length()
	var there := _next >= last and dist < ARRIVE
	var want := 0.0
	if there:
		_halt()
		if is_nan(end_yaw):
			_end(reached)
			return
		want = end_yaw
	else:
		var v := minf(speed, dist * 3)  # (slowing into the goal; full speed past the corners)
		if _next < last:
			v = speed
		node.set_walk_velocity(dx / dist * v, dz / dist * v)
		want = rad_to_deg(atan2(dx, dz))
		if dist < _best - 0.05:
			_best = dist
			_best_time = now
		elif now - _best_time > STUCK:
			_halt()
			_end(false)
			return
	var diff := wrap_deg(want - _yaw)
	var can := dt * turn_speed
	_yaw = want if absf(diff) <= can else _yaw + signf(diff) * can
	node.walk_turn(_yaw)
	if there and _yaw == want:
		_end(reached)


## A character stops walking (the physics lets it come to rest)
func _halt() -> void:
	node.set_walk_velocity(0, 0)


## Where it is t seconds after it set off: along the path at its walkSpeed, on the floor under it
func place_at(t: float) -> Vector3:
	var total: float = along[along.size() - 1]
	var d := clampf(t * speed, 0, total)
	if points.size() < 2:
		return points[0]
	var seg := 0
	while seg < points.size() - 2 and along[seg + 1] < d:
		seg += 1
	var a: Vector3 = points[seg]
	var b: Vector3 = points[seg + 1]
	var ln := along[seg + 1] - along[seg]
	var u := (d - along[seg]) / ln if ln > 0 else 1.0
	var at := Vector3(a.x + (b.x - a.x) * u, 0, a.z + (b.z - a.z) * u)
	var y := grid.height_at(at.x, at.z)
	at.y = a.y + (b.y - a.y) * u if is_nan(y) else y
	return at


## The way it faces t seconds after it set off, and whether it has done (walked the path and turned to its last way)
func yaw_at(t: float) -> Array:
	var yaw := start_yaw
	var clock := 0.0
	for i in points.size() - 1:
		var leg_time := (along[i + 1] - along[i]) / speed
		var dx: float = points[i + 1].x - points[i].x
		var dz: float = points[i + 1].z - points[i].z
		if Vector2(dx, dz).length() >= 1e-4:
			var want := rad_to_deg(atan2(dx, dz))
			var span := maxf(0, minf(t, clock + leg_time) - clock)
			var diff := wrap_deg(want - yaw)
			var can := span * turn_speed
			yaw = want if absf(diff) <= can else yaw + signf(diff) * can
		if t < clock + leg_time:
			return [yaw, false]
		clock += leg_time
	# the path walked: the last turn (to what it walked to)
	if is_nan(end_yaw):
		return [yaw, true]
	var diff := wrap_deg(end_yaw - yaw)
	var span := t - clock
	if absf(diff) <= span * turn_speed:
		return [end_yaw, true]
	return [yaw + signf(diff) * span * turn_speed, false]


static func wrap_deg(deg: float) -> float:
	deg = fmod(deg, 360.0)
	if deg > 180:
		deg -= 360
	if deg < -180:
		deg += 360
	return deg


## The way a rotation turns +Z, as degrees about Y
static func yaw_of(q: Quaternion) -> float:
	var f := q * Vector3(0, 0, 1)
	return 0.0 if Vector2(f.x, f.z).length() < 1e-6 else rad_to_deg(atan2(f.x, f.z))


## Forget the grids and walks (a stack that closed)
static func clear() -> void:
	_walks.clear()
	_grids.clear()
