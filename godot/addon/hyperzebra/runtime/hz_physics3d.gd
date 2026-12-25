class_name HZPhysics3D
extends Node3D
## The physics of the 3D space shown on the card (HyperZebra's ScenePhysics3D and Scene3DTriggers, 3D-BASIC-SPEC-ja.md §4.4
## and §14; GODOT-INTEROP-SPEC-ja.md §6.1): Godot's own bodies (Jolt) made from the shown models whose physics is not none,
## as HyperZebra makes its own — static: StaticBody3D, kinematic: AnimatableBody3D (the script moves it), dynamic and
## character: RigidBody3D (a character stays upright and walks at its walk on its ground), cloth and soft: SoftBody3D (a
## background's cloth stays at rest) — their shapes chosen by HyperZebra's rules (collider auto: the primitive's own or the
## hull of the mesh; mesh: the triangles, for static ground only; a character's upright capsule round its shape), the
## joints as Generic6DOFJoint3D (fixed, hinge, slider, ball) or PinJoint3D (distance), collision groups as layers.
## Each tick, before the game's: the triggers checked, the bodies' places written back into the nodes, collide3D /
## endCollide3D for the pairs that began or stopped touching and breakJoint3D for a joint that broke; after the game's tick
## the bodies follow the nodes as the scripts left them (made, changed, moved, taken away).
## Godot's solver is not HyperZebra's: things fall, roll, swing and stack alike, not to the same millimetre; a joint breaks
## by the pushes its bodies' contacts gave them (Godot does not say a joint's own force); a character does not step up
## onto ledges by itself; a cloth keeps no bending stiffness or thickness of its own (§17 G4).
## The triggers are HyperZebra's own rule (a model's box in the space, not Area3D): shown models and cameras that come into a
## trigger's box, or leave it, get enterTrigger3D / exitTrigger3D with the trigger's long id, and the trigger theirs.

const MAX_CONTACTS := 8
## the steps a new joint holds before it can break (its bodies' contacts come a step or two after they are made, and until
## then what holds them up looks like the joint's doing)
const SETTLING := 10
const MOVED := 1e-4
## half the air's density (Soft3D.AIR): how hard the wind pushes a sheet
const AIR := 0.6

var _bodies := {}
var _softs := {}
var _refused := {}
var _joints := {}
var _touching := {}
var _inside := {}
var _order := {}
var _mats := {}
var _gravity := Vector3(INF, INF, INF)
var _late: Node = null


## a body of the physics (Rec): what it was made from, where it last put its node
class Rec:
	extends RefCounted
	var body: PhysicsBody3D
	var key := ""
	var type := ""
	var tuned := ""
	var pos := Vector3.ZERO
	var rot := Quaternion.IDENTITY


## a dynamic body or a character: what touched it at the last step and how hard, a character's walk and ground
class Body:
	extends RigidBody3D
	var node: HZNode3D
	var character := false
	var walk := Vector3.ZERO
	var max_slope := 45.0
	## turnToWalk: turned toward its walk by at most turn_speed degrees a second (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1)
	var turn_to_walk := false
	var turn_speed := 540.0
	var grounded := false
	## the collision objects it touched at the last step, the pushes their contacts gave it (N·s) and their turn (N·m·s)
	var touching: Array = []
	var push := Vector3.ZERO
	var turn := Vector3.ZERO
	## its speed and spin when the step before began (and what scripts gave it since), and what its joints gave it in that
	## step: the change of its speed (N·s) and turn (N·m·s) that nothing else explains, all its joints together
	var last_v := Vector3.ZERO
	var last_w := Vector3.ZERO
	var started := false
	var held := Vector3.ZERO
	var held_turn := Vector3.ZERO

	## Turned toward the way its walk goes (+Z ahead), upright; standing still, the way it faces (ScenePhysics3D.turnToWalk)
	func _turn_to_walk(s: PhysicsDirectBodyState3D) -> void:
		if Vector2(walk.x, walk.z).length() < 1e-3:
			return
		var q := s.transform.basis.get_rotation_quaternion()
		var f := q * Vector3(0, 0, 1)
		var now := 0.0 if Vector2(f.x, f.z).length() < 1e-9 else atan2(f.x, f.z)
		var want := atan2(walk.x, walk.z)
		var diff := want - now
		diff -= TAU * roundf(diff / TAU)
		var most := deg_to_rad(maxf(0, turn_speed)) * s.step
		var y := now + clampf(diff, -most, most)
		if absf(y - now) < 1e-9 and absf(q.x) < 1e-9 and absf(q.z) < 1e-9:
			return
		s.transform = Transform3D(Basis(Vector3.UP, y), s.transform.origin)

	## A script changed its speed or spin (push3D, set the velocity): not a joint's doing
	func told(dv: Vector3, dw: Vector3) -> void:
		last_v += dv
		last_w += dw

	func _integrate_forces(s: PhysicsDirectBodyState3D) -> void:
		touching.clear()
		grounded = false
		push = Vector3.ZERO
		turn = Vector3.ZERO
		var ground := cos(deg_to_rad(max_slope)) - 1e-6
		var at := s.transform.origin
		for i in s.get_contact_count():
			var o := s.get_contact_collider_object(i)
			if o != null and not touching.has(o):
				touching.append(o)
			# (the normal points from what it touches toward it: up, on a floor)
			if character and s.get_contact_local_normal(i).y >= ground:
				grounded = true
			var imp := s.get_contact_impulse(i)
			push += imp
			turn += (s.get_contact_local_position(i) - at).cross(imp)
		# (the joints' share: the step's change less the gravity, the steady force, the damping and the contacts')
		var dt := s.step
		if s.sleeping:
			# (asleep: no gravity, nothing held, and its speed starts again from rest when it wakes)
			held = Vector3.ZERO
			held_turn = Vector3.ZERO
		elif started:
			var v0 := last_v * maxf(0.0, 1.0 - linear_damp * dt)
			var w0 := last_w * maxf(0.0, 1.0 - angular_damp * dt)
			held = mass * (s.linear_velocity - v0 - s.total_gravity * dt) - constant_force * dt - push
			var inv := s.inverse_inertia_tensor
			held_turn = inv.inverse() * (s.angular_velocity - w0) - constant_torque * dt - turn \
				if absf(inv.determinant()) > 1e-18 else Vector3.ZERO
		started = not s.sleeping
		if character:
			# a character grips its ground at its walk, and in the air still steers toward it (a little)
			var v := s.linear_velocity
			if grounded:
				v.x = walk.x
				v.z = walk.z
			else:
				var f := minf(1.0, s.step * 3)
				v.x += (walk.x - v.x) * f
				v.z += (walk.z - v.z) * f
			s.linear_velocity = v
			if turn_to_walk:
				_turn_to_walk(s)
		last_v = s.linear_velocity
		last_w = s.angular_velocity


## a cloth or soft body: its mesh's triangles (for the wind), and its points at the last step
class SoftRec:
	extends RefCounted
	var soft: SoftBody3D
	## what is seen: the node's mesh, its vertices where the points are now (the soft body itself is not drawn)
	var view: MeshInstance3D
	var arrays: Array = []
	var key := ""
	var tuned := ""
	## each seen vertex's point, the node's triangles by point (for the wind and the normals), the pinned points
	var point_of := PackedInt32Array()
	var tris := PackedInt32Array()
	var pinned := PackedByteArray()
	var last := PackedVector3Array()
	var volume := 0.0


class JointRec:
	extends RefCounted
	var joint: Joint3D
	var key := ""
	var tuned := ""
	var kind := ""
	var body: Body
	var other: Body
	var break_force := 0.0
	var break_torque := 0.0
	## the steps it has held (a new joint's bodies settle on each other first: their contacts are not known at once)
	var age := 0


## (the bodies follow the nodes after the game's tick: a child that comes after it)
class Late:
	extends Node
	var physics: HZPhysics3D

	func _physics_process(_delta: float) -> void:
		physics._after_tick()


func _ready() -> void:
	process_physics_priority = -20
	_late = Late.new()
	_late.physics = self
	_late.process_physics_priority = 10
	add_child(_late)


func _view() -> HZView3D:
	var v: HZView3D = HZ.view3d
	if HZ.stack == null or HZ.this_card == null or v == null or not v.is_inside_tree():
		return null
	return v


func _physics_process(_delta: float) -> void:
	var view := _view()
	if view == null:
		clear()
		return
	PhysicsServer3D.set_active(not HZ.game.still())
	# (only while no handler runs, as HyperZebra checks them in its idle loop (GameLoop.poll): in the middle of an openCard
	# that deletes and makes the level's nodes again, an enter of a node about to go would come after it has gone)
	if HZ._busy == 0:
		_check_triggers(view)
	if _bodies.is_empty() and _softs.is_empty():
		return
	_write_back()
	_tell()
	_broken()
	_blow()


func _after_tick() -> void:
	var view := _view()
	if view != null:
		sync(view)


## Everything let go (the card left, the stack closed): coming back, the bodies start again from the nodes, at rest
func clear() -> void:
	for n in _softs.keys():
		_drop_soft(n)
	for n in _joints.keys():
		_drop_joint(n)
	for n in _bodies.keys():
		_drop(n)
	_touching.clear()
	_inside.clear()
	_refused.clear()


# ---------------------------------------------------------------------------------------------- the bodies as the nodes say

## Bodies for the nodes as they are now (ScenePhysics3D.sync): made, changed, moved by a script, taken away
func sync(view: HZView3D) -> void:
	var want := {}
	var softs := {}
	_order.clear()
	for n in view.shown_nodes():
		if not is_instance_valid(n) or n.kind != HZNode3D.MODEL or n.physics == "none" or not n.is_inside_tree() or not n.is_shown():
			continue
		_order[n] = _order.size()
		if n.physics == "cloth" or n.physics == "soft":
			if not _in_background(n):
				softs[n] = true
		else:
			want[n] = true
	_set_gravity(view)
	var masks := _masks(want.keys() + softs.keys())
	_sync_softs(softs, masks)
	for n in _bodies.keys():
		if not want.has(n) or not is_instance_valid(n):
			_drop(n)
	for n in want:
		var type := _type_of(n)
		var key := "%s|%s|%s|%s|%s|%s|%s" % [n.collider, n.primitive, n.asset, n.mesh_key(), n.hz_scale, type, n.physics]
		var r: Rec = _bodies.get(n)
		if r != null and r.key != key:
			_drop(n)
			r = null
		if r == null:
			r = _make(n, type, key)
			if r == null:
				continue
			_bodies[n] = r
		else:
			var p: Vector3 = n.world_position()
			var q: Quaternion = n.world_rotation()
			if _moved(r, p, q):
				_place(r, p, q)
				if r.body is RigidBody3D:
					(r.body as RigidBody3D).sleeping = false
		_tune(r, n, masks)
	_sync_joints()


func _set_gravity(view: HZView3D) -> void:
	var sw := view.setting_world("gravity")
	var g := sw.gravity if sw != null else Vector3(0, -9.81, 0)
	if g == _gravity:
		return
	_gravity = g
	var space := get_world_3d().space
	PhysicsServer3D.area_set_param(space, PhysicsServer3D.AREA_PARAM_GRAVITY, g.length())
	if g.length() > 0:
		PhysicsServer3D.area_set_param(space, PhysicsServer3D.AREA_PARAM_GRAVITY_VECTOR, g.normalized())


static func _in_background(n: HZNode3D) -> bool:
	var w := n.world()
	return w != null and w.is_background()


## static, kinematic or dynamic (a character too); a background's node moves for no card: static or kinematic only
static func _type_of(n: HZNode3D) -> String:
	var t := "static" if n.physics == "static" else "kinematic" if n.physics == "kinematic" else "dynamic"
	if t == "dynamic" and _in_background(n):
		t = "static"
	return t


## Each node's collision mask: HyperZebra's bodies meet when each one's collidesWith has the other's group; Godot's when
## either one's mask has the other's layer. A group is in a mask only when every body of that group takes the node's group.
static func _masks(nodes: Array) -> Dictionary:
	var takes := {}
	for n in nodes:
		var g := clampi(n.collision_group, 1, 32) - 1
		var m: int = 0xffffffff if n.collides_with == -1 else n.collides_with & 0xffffffff
		takes[g] = (takes[g] & m) if takes.has(g) else m
	var out := {}
	for n in nodes:
		var mine := 1 << (clampi(n.collision_group, 1, 32) - 1)
		var meets: int = 0xffffffff if n.collides_with == -1 else n.collides_with & 0xffffffff
		var mask := 0
		for g in takes:
			if meets & (1 << g) and takes[g] & mine:
				mask |= 1 << g
		out[n] = mask
	return out


func _make(n: HZNode3D, type: String, key: String) -> Rec:
	var parts := _parts_of(n)
	if parts.is_empty():
		return null
	var b: PhysicsBody3D
	match type:
		"static":
			b = StaticBody3D.new()
		"kinematic":
			var ab := AnimatableBody3D.new()
			ab.sync_to_physics = true
			b = ab
		_:
			var rb := Body.new()
			rb.node = n
			rb.contact_monitor = true
			rb.max_contacts_reported = MAX_CONTACTS
			rb.continuous_cd = true
			rb.linear_damp_mode = RigidBody3D.DAMP_MODE_REPLACE
			rb.angular_damp_mode = RigidBody3D.DAMP_MODE_REPLACE
			b = rb
	for p in parts:
		var cs := CollisionShape3D.new()
		cs.shape = p[0]
		cs.position = p[1]
		b.add_child(cs)
	b.set_meta("hz_node", n)
	b.name = "Body " + (n.hz_name if not n.hz_name.is_empty() else str(n.hz_id))
	add_child(b, true)
	var r := Rec.new()
	r.body = b
	r.key = key
	r.type = type
	_place(r, n.world_position(), n.world_rotation())
	if b is RigidBody3D:
		(b as RigidBody3D).linear_velocity = n.velocity
		(b as RigidBody3D).angular_velocity = n.angular_velocity * (PI / 180)
	return r


func _drop(n) -> void:
	var r: Rec = _bodies.get(n)
	_bodies.erase(n)
	if _joints.has(n):
		_drop_joint(n)
	if r != null and is_instance_valid(r.body):
		r.body.queue_free()
		remove_child(r.body)


static func _moved(r: Rec, p: Vector3, q: Quaternion) -> bool:
	return absf(p.x - r.pos.x) > MOVED or absf(p.y - r.pos.y) > MOVED or absf(p.z - r.pos.z) > MOVED \
		or absf(q.x - r.rot.x) > MOVED or absf(q.y - r.rot.y) > MOVED or absf(q.z - r.rot.z) > MOVED or absf(q.w - r.rot.w) > MOVED


func _place(r: Rec, p: Vector3, q: Quaternion) -> void:
	r.pos = p
	r.rot = q
	r.body.global_transform = Transform3D(Basis(q.normalized()), p)


## Its mass, friction, bounce, damping, force, groups and a character's walk, as the node says now
func _tune(r: Rec, n: HZNode3D, masks: Dictionary) -> void:
	var b := r.body
	var key := "%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s|%s" % [n.mass, n.friction, n.bounce, n.damping, n.force, n.torque, n.collision_group,
		masks.get(n, 0), n.physics, n.max_slope, n.walk, n.turn_to_walk, n.turn_speed]
	if key == r.tuned:
		return
	r.tuned = key
	b.collision_layer = 1 << (clampi(n.collision_group, 1, 32) - 1)
	b.collision_mask = masks.get(n, 0xffffffff)
	var mat := _material(n.friction, n.bounce)
	if b is StaticBody3D:
		(b as StaticBody3D).physics_material_override = mat
	elif b is Body:
		var rb := b as Body
		rb.physics_material_override = mat
		rb.mass = maxf(0.0001, n.mass)
		rb.linear_damp = maxf(0, n.damping)
		rb.angular_damp = maxf(0, n.damping)
		rb.constant_force = n.force
		rb.constant_torque = n.torque
		rb.character = n.physics == "character"
		rb.walk = Vector3(n.walk.x, 0, n.walk.z)
		rb.turn_to_walk = n.turn_to_walk
		rb.turn_speed = n.turn_speed
		rb.max_slope = n.max_slope
		rb.axis_lock_angular_x = rb.character
		rb.axis_lock_angular_y = rb.character
		rb.axis_lock_angular_z = rb.character
		rb.can_sleep = not rb.character
		rb.sleeping = false


func _material(friction: float, bounce: float) -> PhysicsMaterial:
	var k := "%s|%s" % [friction, bounce]
	if not _mats.has(k):
		var m := PhysicsMaterial.new()
		m.friction = maxf(0, friction)
		m.bounce = clampf(bounce, 0, 1)
		_mats[k] = m
	return _mats[k]


# ---------------------------------------------------------------------------------------------- shapes (ScenePhysics3D.partsOf)

## A node's collider as its parts, [shape, offset in the node]: one, or several separated by ";", each "… at x,y,z"
static func _parts_of(n: HZNode3D) -> Array:
	var out := []
	var all := "auto" if n.collider.strip_edges().is_empty() else n.collider
	for piece in all.split(";"):
		var c := piece.strip_edges()
		if c.is_empty():
			continue
		var off := Vector3.ZERO
		var at := c.to_lower().find(" at ")
		if at > 0:
			var o = HZNode3D.numbers(c.substr(at + 4).strip_edges())
			if o != null and o.size() == 3:
				off = Vector3(o[0], o[1], o[2]) * n.hz_scale
			c = c.substr(0, at).strip_edges()
		var word := c.split(" ", false, 1)[0].to_lower() if not c.is_empty() else "auto"
		if word == "auto" and n.physics == "character" and not n.primitive.strip_edges().to_lower().begins_with("capsule"):
			# a character's own: an upright capsule round its shape
			var body = _standing(n)
			if body != null:
				out.append([body[0], off + body[1]])
				continue
		if word == "mesh" and (n.physics == "static" or _in_background(n)):
			var m := _mesh_shape(n)
			if m != null:
				out.append([m, off])
				continue
		var s := _shape_of(n, c)
		if s != null:
			out.append([s, off])
	return out


static func _shape_of(n: HZNode3D, text: String) -> Shape3D:
	var s := n.hz_scale.abs()
	var sxz := maxf(s.x, s.z)
	var smax := maxf(sxz, s.y)
	var c := "auto" if text.strip_edges().is_empty() else text.strip_edges()
	var word := c.split(" ", false, 1)[0].to_lower()
	var v = HZNode3D.numbers(c.substr(c.find(" ") + 1) if c.contains(" ") else "")
	if v == null:
		v = []
	if word == "auto":
		if not n.asset.is_empty() or n.script_mesh != null or not n.recipe.is_empty() or not n.part_key.is_empty():
			return _hull(n)
		var pw := n.primitive.strip_edges().split(" ", false, 1)
		word = pw[0].to_lower() if pw.size() > 0 else "box"
		v = HZNode3D.numbers(pw[1] if pw.size() > 1 else "")
		if v == null:
			v = []
		if word == "plane" or word == "cylinder":
			return _hull(n)
	match word:
		"sphere":
			var sp := SphereShape3D.new()
			sp.radius = maxf(0.001, (v[0] if v.size() > 0 else 0.5) * smax)
			return sp
		"capsule":
			var r: float = maxf(0.001, (v[0] if v.size() > 0 else 0.25) * sxz)
			var half: float = (v[1] if v.size() > 1 else 0.5) * s.y
			var cp := CapsuleShape3D.new()
			cp.radius = r
			cp.height = 2 * (half + r)
			return cp
		"hull", "mesh":
			return _hull(n)
		_:
			var hx: float = v[0] if v.size() > 0 else 0.5
			var hy: float = v[1] if v.size() > 1 else hx
			var hz: float = v[2] if v.size() > 2 else hx
			var bx := BoxShape3D.new()
			bx.size = Vector3(maxf(0.001, 2 * hx * s.x), maxf(0.001, 2 * hy * s.y), maxf(0.001, 2 * hz * s.z))
			return bx


## a node's triangles, scaled (in the node, not turned)
static func _faces(n: HZNode3D) -> PackedVector3Array:
	var f := n.mesh_faces()
	var out := PackedVector3Array()
	out.resize(f.size())
	for i in f.size():
		out[i] = f[i] * n.hz_scale
	return out


static func _mesh_shape(n: HZNode3D) -> Shape3D:
	var f := _faces(n)
	if f.size() < 9:
		return null
	if (n.hz_scale.x < 0) != (n.hz_scale.y < 0) != (n.hz_scale.z < 0):
		# (a mirroring scale turns its triangles round)
		for t in range(0, f.size() - 2, 3):
			var k := f[t + 1]
			f[t + 1] = f[t + 2]
			f[t + 2] = k
	var m := ConcavePolygonShape3D.new()
	m.set_faces(f)
	return m


## the hull of its points; flat (a plane): its points again 10 cm behind it, so nothing fast passes through a sheet
static func _hull(n: HZNode3D) -> Shape3D:
	var f := _faces(n)
	if f.size() < 4:
		var bx := BoxShape3D.new()
		bx.size = n.hz_scale.abs().max(Vector3(0.001, 0.001, 0.001))
		return bx
	var box := AABB(f[0], Vector3.ZERO)
	for p in f:
		box = box.expand(p)
	var thin := 0
	for k in [1, 2]:
		if box.size[k] < box.size[thin]:
			thin = k
	var pts := f
	if box.size[thin] < 1e-4 * maxf(1e-6, box.get_longest_axis_size()):
		pts = PackedVector3Array(f)
		for p in f:
			var q := p
			q[thin] -= 0.1
			pts.append(q)
	var am := ArrayMesh.new()
	var arr := []
	arr.resize(Mesh.ARRAY_MAX)
	# (a mesh of the points' triangles only so that create_convex_shape takes them: its hull, cleaned)
	while pts.size() % 3 != 0:
		pts.append(pts[0])
	arr[Mesh.ARRAY_VERTEX] = pts
	am.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arr)
	var hull := am.create_convex_shape(true, false)
	if hull == null or hull.points.size() < 4:
		var bx := BoxShape3D.new()
		bx.size = box.size.max(Vector3(0.01, 0.01, 0.01))
		return bx
	return hull


## an upright capsule round a node's shape (a character), at the middle of its box: [shape, offset]
static func _standing(n: HZNode3D):
	var f := _faces(n)
	if f.is_empty():
		return null
	var box := AABB(f[0], Vector3.ZERO)
	for p in f:
		box = box.expand(p)
	var r := maxf(0.01, maxf(box.size.x, box.size.z) / 2)
	var cp := CapsuleShape3D.new()
	cp.radius = r
	cp.height = maxf(2 * r, box.size.y)
	return [cp, box.get_center()]


# ---------------------------------------------------------------------------------------------- after each step

## The bodies' places into their nodes (only those that moved)
func _write_back() -> void:
	for n in _bodies:
		var r: Rec = _bodies[n]
		if r.type == "static" or r.type == "kinematic" or not is_instance_valid(r.body) or not is_instance_valid(n):
			continue
		# (a node a script moved since: the body goes there, the script's place is not written over)
		if _moved(r, n.world_position(), n.world_rotation()):
			_place(r, n.world_position(), n.world_rotation())
			if r.body is RigidBody3D:
				(r.body as RigidBody3D).sleeping = false
			continue
		var t := r.body.global_transform
		var p := t.origin
		var q := t.basis.get_rotation_quaternion()
		if not _moved(r, p, q):
			continue
		n.set_world_position(p)
		n.set_world_rotation(q)
		r.pos = n.world_position()
		r.rot = n.world_rotation()


## collide3D / endCollide3D to both nodes of each pair that began or stopped touching (the other's long name)
func _tell() -> void:
	var now := {}
	for n in _bodies:
		var r: Rec = _bodies[n]
		if not (r.body is Body) or not is_instance_valid(n):
			continue
		for o in (r.body as Body).touching:
			if not is_instance_valid(o) or not (o as Object).has_meta("hz_node"):
				continue
			var m = (o as Object).get_meta("hz_node")
			if not is_instance_valid(m) or m == n:
				continue
			var ia: int = n.get_instance_id()
			var ib: int = m.get_instance_id()
			var key := "%d|%d" % [mini(ia, ib), maxi(ia, ib)]
			if not now.has(key):
				now[key] = [n, m] if ia < ib else [m, n]
	var before := _touching
	_touching = now
	for k in now:
		if not before.has(k):
			_send_pair("collide3D", now[k])
	for k in before:
		if not now.has(k):
			_send_pair("endCollide3D", before[k])


static func _send_pair(message: String, pair: Array) -> void:
	var a = pair[0]
	var b = pair[1]
	if not is_instance_valid(a) or not is_instance_valid(b) or not a.is_inside_tree() or not b.is_inside_tree():
		return
	# (only to a node whose path handles it: HyperZebra calls it at once, where no handler costs nothing; queued here, a
	# few hundred bodies touching would fill the player's queue faster than it empties)
	var lower := StringName(message.to_lower())
	if HZ._handles(a, lower):
		HZ._post_later(a, StringName(message), [HZ.node_long_name(b)])
	if HZ._handles(b, lower):
		HZ._post_later(b, StringName(message), [HZ.node_long_name(a)])


## Joints that broke: the node's joint is none from then on, and it is told (breakJoint3D). A joint's load is what it gave its
## body at the last step (_joint_impulses), against its jointBreak force and torque.
func _broken() -> void:
	var any := false
	for n in _joints:
		var j: JointRec = _joints[n]
		if j.break_force > 0 or j.break_torque > 0:
			any = true
			break
	if not any:
		return
	var dt := 1.0 / maxf(1, Engine.physics_ticks_per_second)
	var given := _joint_impulses()
	for n in _joints.keys():
		var j: JointRec = _joints[n]
		j.age += 1
		if j.break_force <= 0 and j.break_torque <= 0 or not given.has(j) or j.age <= SETTLING:
			continue
		var f: Vector3 = given[j][0]
		var t: Vector3 = given[j][1]
		# (what each kind holds, as Physics3D.Joint.overLimit: a hinge's turn off its axis, a slider's push off its own)
		var axis := j.joint.global_transform.basis.x.normalized()
		match j.kind:
			"hinge":
				t -= axis * t.dot(axis)
			"slider":
				f -= axis * f.dot(axis)
			"ball", "distance":
				t = Vector3.ZERO
		if (j.break_force > 0 and f.length() / dt > j.break_force) or (j.break_torque > 0 and t.length() / dt > j.break_torque):
			_drop_joint(n)
			if is_instance_valid(n):
				n.joint = "none"
				n.changed()
				HZ._post_later(n, &"breakJoint3D", [])


## Bodies joined only to each other (not to the space) hold each other with no push from outside: what their joints gave them
## comes to nothing in all. Jolt says little of the contacts between bodies at rest on each other, so the sum is not quite
## nothing; what is over is taken back from each, as its mass is of theirs (else it would all come to one joint at the end).
func _balance(js: Array, left: Dictionary) -> void:
	var group := {}
	var anchored := {}
	var next := 0
	for b in left:
		if group.has(b):
			continue
		# (the bodies joined to this one, one group)
		var todo: Array = [b]
		group[b] = next
		while not todo.is_empty():
			var c: Body = todo.pop_back()
			for j in js:
				var o: Body = null
				if j.body == c:
					o = j.other
					if o == null or not is_instance_valid(o):
						anchored[next] = true
						continue
				elif j.other == c:
					o = j.body
				else:
					continue
				if not group.has(o):
					group[o] = next
					todo.append(o)
		next += 1
	var sum := {}
	for b in left:
		var g: int = group[b]
		if anchored.has(g):
			continue
		var t: Array = sum.get(g, [Vector3.ZERO, Vector3.ZERO, 0.0, Vector3.ZERO])
		t[0] += left[b][0]
		t[1] += left[b][1] + b.global_position.cross(left[b][0])
		t[2] += b.mass
		t[3] += b.global_position * b.mass
		sum[g] = t
	for b in left:
		var t = sum.get(group[b])
		if t == null or t[2] <= 0:
			continue
		var share: float = b.mass / t[2]
		var mid: Vector3 = t[3] / t[2]
		# (the push over taken back as through the group's middle, and its turn about that middle)
		var over_push: Vector3 = t[0] * share
		var over_turn: Vector3 = (t[1] - mid.cross(t[0])) * share
		left[b][0] -= over_push
		left[b][1] -= over_turn + (b.global_position - mid).cross(over_push)


## Each joint's push (N·s) and turn (N·m·s) on its own body at the last step, from what its bodies' speeds changed that nothing
## else explains (Body.held; HyperZebra's joints keep their own impulses): a body with one joint left gives that joint all
## of its own, and the joint's other body has one less to share (from the ends of each chain inward, exact where the joints
## make no loop); joints round a loop share what is left of their body's.
func _joint_impulses() -> Dictionary:
	var left := {}
	var count := {}
	var of := {}
	var js: Array = []
	for n in _joints:
		var j: JointRec = _joints[n]
		if not is_instance_valid(j.joint) or j.body == null or not is_instance_valid(j.body):
			continue
		js.append(j)
		for b in [j.body, j.other]:
			if b != null and is_instance_valid(b):
				if not left.has(b):
					left[b] = [Vector3.ZERO, Vector3.ZERO] if b.sleeping else [b.held, b.held_turn]
					of[b] = []
				count[b] = count.get(b, 0) + 1
				of[b].append(j)
	_balance(js, left)
	var out := {}
	var queue: Array = []
	for b in count:
		if count[b] == 1:
			queue.append(b)
	while not queue.is_empty():
		var b: Body = queue.pop_back()
		if count.get(b, 0) != 1:
			continue
		var j: JointRec = null
		for k in of[b]:
			if not out.has(k):
				j = k
				break
		if j == null:
			continue
		count[b] = 0
		var at := j.joint.global_position
		var push_b: Vector3 = left[b][0]
		var turn_b: Vector3 = left[b][1] - (at - b.global_position).cross(push_b)
		out[j] = [push_b, turn_b] if j.body == b else [-push_b, -turn_b]
		var o: Body = j.other if j.body == b else j.body
		if o != null and is_instance_valid(o) and count.has(o):
			left[o][0] += push_b
			left[o][1] += turn_b + (at - o.global_position).cross(push_b)
			count[o] -= 1
			if count[o] == 1:
				queue.append(o)
	for j in js:
		if not out.has(j):
			var c := maxi(1, count.get(j.body, 1))
			out[j] = [left[j.body][0] / c, left[j.body][1] / c]
	return out


# ---------------------------------------------------------------------------------------------- joints

## Joints as the nodes say (§14.1), made again when one changes: to the node named, or to the space
func _sync_joints() -> void:
	for n in _joints.keys():
		var j: JointRec = _joints[n]
		var r: Rec = _bodies.get(n)
		if r == null or not is_instance_valid(n) or n.joint == "none" or j.body != r.body or not is_instance_valid(j.joint) \
				or (j.other != null and not is_instance_valid(j.other)):
			_drop_joint(n)
	for n in _bodies:
		if n.joint == "none":
			continue
		var r: Rec = _bodies[n]
		if not (r.body is Body):
			continue
		var to := _node_named(n, n.joint_to)
		var other: Rec = _bodies.get(to) if to != null else null
		var ob: Body = other.body as Body if other != null and other.body is Body else null
		var key := "%s|%s|%s|%s|%d" % [n.joint, "world" if other == null else str(other.body.get_instance_id()),
			"" if n.joint_point == null else str(n.joint_point), n.joint_axis, r.body.get_instance_id()]
		var j: JointRec = _joints.get(n)
		if j != null and j.key == key:
			_tune_joint(j, n)
			continue
		if j != null:
			_drop_joint(n)
		j = JointRec.new()
		j.key = key
		j.kind = n.joint
		j.body = r.body as Body
		j.other = ob
		var at: Vector3 = n.joint_point if n.joint_point != null else r.body.global_position
		var axis: Vector3 = n.joint_axis.normalized() if n.joint_axis.length() > 1e-9 else Vector3.UP
		var jt: Joint3D
		if n.joint == "distance":
			jt = PinJoint3D.new()
		else:
			var six := Generic6DOFJoint3D.new()
			# (fixed: every way held; a hinge turns about the axis, a slider slides along it, a ball turns every way)
			if n.joint == "hinge" or n.joint == "ball":
				six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, false)
			if n.joint == "ball":
				six.set_flag_y(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, false)
				six.set_flag_z(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, false)
			if n.joint == "slider":
				six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_LINEAR_LIMIT, false)
			jt = six
		jt.name = "Joint " + (n.hz_name if not n.hz_name.is_empty() else str(n.hz_id))
		add_child(jt, true)
		jt.global_transform = Transform3D(_basis_x(axis), at)
		# (the body is B, so that a motor's or a limit's way is the body's along the axis)
		if ob != null:
			jt.node_a = jt.get_path_to(ob)
		jt.node_b = jt.get_path_to(r.body)
		j.joint = jt
		_joints[n] = j
		_tune_joint(j, n)


## a turn whose x axis is the given direction
static func _basis_x(x: Vector3) -> Basis:
	var up := Vector3.UP if absf(x.dot(Vector3.UP)) < 0.99 else Vector3.FORWARD
	var z := x.cross(up).normalized()
	var y := z.cross(x).normalized()
	return Basis(x, y, z)


## A joint's limits, motor, spring and breaking as the node says (ScenePhysics3D.tune): a hinge's and a ball joint's in degrees;
## a ball joint's limits are its cone (one number), its twist (min,max) or both (cone,min,max)
func _tune_joint(j: JointRec, n: HZNode3D) -> void:
	j.break_force = 0.0 if n.joint_break == null or n.joint_break.size() < 1 else float(n.joint_break[0])
	j.break_torque = 0.0 if n.joint_break == null or n.joint_break.size() < 2 else float(n.joint_break[1])
	var key := "%s|%s|%s|%s" % [n.joint_limits, n.joint_motor, n.joint_spring, n.mass]
	if key == j.tuned or not (j.joint is Generic6DOFJoint3D):
		return
	j.tuned = key
	var six := j.joint as Generic6DOFJoint3D
	var unit := PI / 180 if j.kind == "hinge" or j.kind == "ball" else 1.0
	var l = n.joint_limits
	match j.kind:
		"hinge":
			var on: bool = l != null and l.size() >= 2
			six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, on)
			if on:
				# (Godot measures the angle round its x axis the other way from HyperZebra: the limits turned round)
				six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_LOWER_LIMIT, -maxf(l[0], l[1]) * unit)
				six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_UPPER_LIMIT, -minf(l[0], l[1]) * unit)
		"slider":
			var on: bool = l != null and l.size() >= 2
			six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_LINEAR_LIMIT, on)
			if on:
				six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_LOWER_LIMIT, minf(l[0], l[1]))
				six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_UPPER_LIMIT, maxf(l[0], l[1]))
		"ball":
			var cone = null
			var twist = null
			if l != null:
				if l.size() == 2:
					twist = [l[0], l[1]]
				elif l.size() == 3:
					cone = l[0]
					twist = [l[1], l[2]]
				elif l.size() >= 1:
					cone = l[0]
			six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, twist != null)
			if twist != null:
				six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_LOWER_LIMIT, -maxf(twist[0], twist[1]) * unit)
				six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_UPPER_LIMIT, -minf(twist[0], twist[1]) * unit)
			for ax in ["y", "z"]:
				six.call("set_flag_" + ax, Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_LIMIT, cone != null)
				if cone != null:
					six.call("set_param_" + ax, Generic6DOFJoint3D.PARAM_ANGULAR_LOWER_LIMIT, -absf(cone) * unit)
					six.call("set_param_" + ax, Generic6DOFJoint3D.PARAM_ANGULAR_UPPER_LIMIT, absf(cone) * unit)
	var m = n.joint_motor
	var linear := j.kind == "slider"
	var turning := j.kind == "hinge"
	var motor_on: bool = m != null and m.size() == 2 and (linear or turning)
	six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_LINEAR_MOTOR, motor_on and linear)
	six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_MOTOR, motor_on and turning)
	if motor_on:
		if linear:
			six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_MOTOR_TARGET_VELOCITY, m[0])
			six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_MOTOR_FORCE_LIMIT, absf(m[1]))
		else:
			# (and its motor turns the other way: HyperZebra's turns the body by the right-hand rule round the axis)
			six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_MOTOR_TARGET_VELOCITY, -m[0] * unit)
			six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_MOTOR_FORCE_LIMIT, absf(m[1]))
	# a spring: hertz and damping ratio, made a stiffness and damping for the body's mass
	var sp = n.joint_spring
	var spring_on: bool = sp != null and sp.size() >= 1 and sp[0] > 0 and (linear or turning)
	six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_LINEAR_SPRING, spring_on and linear)
	six.set_flag_x(Generic6DOFJoint3D.FLAG_ENABLE_ANGULAR_SPRING, spring_on and turning)
	if spring_on:
		var w: float = TAU * sp[0]
		var mass := maxf(0.0001, n.mass)
		var ratio: float = sp[1] if sp.size() > 1 else 0.0
		if linear:
			six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_SPRING_STIFFNESS, mass * w * w)
			six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_SPRING_DAMPING, 2 * ratio * mass * w)
			six.set_param_x(Generic6DOFJoint3D.PARAM_LINEAR_SPRING_EQUILIBRIUM_POINT, 0.0)
		else:
			six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_SPRING_STIFFNESS, mass * w * w)
			six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_SPRING_DAMPING, 2 * ratio * mass * w)
			six.set_param_x(Generic6DOFJoint3D.PARAM_ANGULAR_SPRING_EQUILIBRIUM_POINT, 0.0)
	for b in [j.body, j.other]:
		if b != null and is_instance_valid(b):
			(b as RigidBody3D).sleeping = false


func _drop_joint(n) -> void:
	var j: JointRec = _joints.get(n)
	_joints.erase(n)
	if j != null and is_instance_valid(j.joint):
		j.joint.queue_free()
		remove_child(j.joint)


## The node a jointTo names (ONode3D.nodeNamed): "Link 3", model3D "Link 3", id 4, model3D id 4; in its space first
static func _node_named(n: HZNode3D, text: String, or_itself := false) -> HZNode3D:
	var t := text.strip_edges()
	if t.is_empty():
		return null
	var low := t.to_lower()
	for w in ["model3d ", "camera3d ", "light3d ", "emitter3d ", "node3d "]:
		if low.begins_with(w):
			t = t.substr(w.length()).strip_edges()
			low = t.to_lower()
			break
	var by_id := low.begins_with("id ")
	if by_id:
		t = t.substr(3).strip_edges()
	t = t.trim_prefix("\"").trim_suffix("\"")
	var mine := n.world()
	var worlds := [mine] if mine != null else []
	var view: HZView3D = HZ.view3d
	if view != null:
		for w in view.worlds():
			if w != mine:
				worlds.append(w)
	for w in worlds:
		var found: HZNode3D = w.find(-1, t, by_id)
		if found != null and (found != n or or_itself):
			return found
	return null


# ---------------------------------------------------------------------------------------------- cloths and soft bodies

func _sync_softs(want: Dictionary, masks: Dictionary) -> void:
	for n in _refused.keys():
		if not want.has(n):
			_refused.erase(n)
	for n in _softs.keys():
		if not want.has(n) or not is_instance_valid(n):
			_drop_soft(n)
	for n in want:
		var key := "%s|%s|%s|%s" % [n.physics, n.pinned, n.mesh_key(), n.hz_scale]
		var s: SoftRec = _softs.get(n)
		if s != null and s.key != key:
			_drop_soft(n)
			s = null
		if s == null:
			if _refused.get(n) == key:
				continue
			s = _make_soft(n, key)
			if s == null:
				_refused[n] = key
				continue
			_softs[n] = s
		_tune_soft(s, n, masks)


## A node's mesh as a cloth or soft body (ScenePhysics3D.softOf): its first surface, scaled, placed where the node is; the
## pinned points held to the node (they go where it goes). Its points (one a place) are Jolt's soft body; a cloth's also held
## across each edge two triangles share (a bend, by its bendStiffness: Godot's soft body has none of its own); what is seen is
## the node's mesh with its vertices where the points are, drawn with the node's materials (HZNode3D.draw).
func _make_soft(n: HZNode3D, key: String) -> SoftRec:
	var src: ArrayMesh = null
	if n.script_mesh != null:
		src = n._script_array_mesh()
	elif n.asset.is_empty() and n.recipe.is_empty() and n.part_key.is_empty():
		src = HZShapes3D.primitive(n.primitive)
	if src == null or src.get_surface_count() < 1:
		return null
	var arr := src.surface_get_arrays(0)
	var pos: PackedVector3Array = arr[Mesh.ARRAY_VERTEX]
	if pos.size() < 3 or pos.size() > 4096:
		return null
	var sc := n.hz_scale
	var scaled := PackedVector3Array()
	scaled.resize(pos.size())
	for i in pos.size():
		scaled[i] = pos[i] * sc
	arr[Mesh.ARRAY_VERTEX] = scaled
	arr[Mesh.ARRAY_TANGENT] = null
	var idx = arr[Mesh.ARRAY_INDEX]
	var tris := PackedInt32Array()
	if idx is PackedInt32Array and (idx as PackedInt32Array).size() >= 3:
		tris = (idx as PackedInt32Array).duplicate()
	else:
		for i in pos.size():
			tris.append(i)
	if (sc.x < 0) != (sc.y < 0) != (sc.z < 0):
		for t in range(0, tris.size() - 2, 3):
			var k := tris[t + 1]
			tris[t + 1] = tris[t + 2]
			tris[t + 2] = k
	arr[Mesh.ARRAY_INDEX] = tris
	# the points: the vertices welded where they meet (within a 100,000th of the mesh's size, as ScenePhysics3D.softOf),
	# numbered as the triangles first use them (as Jolt numbers them); a triangle with two corners at one point is none
	var nv := scaled.size()
	var lo := scaled[0]
	var hi := scaled[0]
	for q in scaled:
		lo = lo.min(q)
		hi = hi.max(q)
	var eps := maxf(1e-6, maxf(hi.x - lo.x, maxf(hi.y - lo.y, hi.z - lo.z))) * 1e-5
	var weld := []
	weld.resize(nv)
	for v in nv:
		weld[v] = Vector3i(roundi(scaled[v].x / eps), roundi(scaled[v].y / eps), roundi(scaled[v].z / eps))
	var first_at := {}
	var points_at := PackedVector3Array()
	var faces := PackedInt32Array()
	for t in range(0, tris.size() - 2, 3):
		if tris[t] < 0 or tris[t] >= nv or tris[t + 1] < 0 or tris[t + 1] >= nv or tris[t + 2] < 0 or tris[t + 2] >= nv:
			continue
		var w: Array = [weld[tris[t]], weld[tris[t + 1]], weld[tris[t + 2]]]
		if w[0] == w[1] or w[1] == w[2] or w[0] == w[2]:
			continue
		for k in 3:
			if not first_at.has(w[k]):
				first_at[w[k]] = points_at.size()
				points_at.append(scaled[tris[t + k]])
		faces.append_array([first_at[w[0]], first_at[w[1]], first_at[w[2]]])
	var points := points_at.size()
	if points < 3 or faces.is_empty():
		return null
	var point_of := PackedInt32Array()
	point_of.resize(nv)
	for v in nv:
		point_of[v] = first_at.get(weld[v], 0)
	# closed: every edge in two triangles (a soft body keeps the volume only of a closed mesh)
	var closed := n.physics == "soft"
	if closed:
		var uses := {}
		for t in range(0, faces.size(), 3):
			for k in 3:
				var a := faces[t + k]
				var b := faces[t + (k + 1) % 3]
				var e := Vector2i(mini(a, b), maxi(a, b))
				uses[e] = uses.get(e, 0) + 1
		for u in uses.values():
			if u != 2:
				closed = false
				break
	var held_faces := faces.duplicate()
	if n.physics == "cloth":
		held_faces.append_array(_bends(faces, n.bend_stiffness))
	# the soft body: the points and the faces (a soft body's volume from its own faces only)
	var parr := []
	parr.resize(Mesh.ARRAY_MAX)
	parr[Mesh.ARRAY_VERTEX] = points_at
	var pn := PackedVector3Array()
	pn.resize(points)
	pn.fill(Vector3.UP)
	parr[Mesh.ARRAY_NORMAL] = pn
	parr[Mesh.ARRAY_INDEX] = held_faces
	var pm := ArrayMesh.new()
	pm.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, parr)
	var soft := SoftBody3D.new()
	soft.mesh = pm
	soft.layers = 0
	soft.name = "Soft " + (n.hz_name if not n.hz_name.is_empty() else str(n.hz_id))
	soft.simulation_precision = 10
	soft.set_meta("hz_node", n)
	add_child(soft, true)
	var t := Transform3D(Basis(n.world_rotation().normalized()), n.world_position())
	soft.global_transform = t
	var world := PackedVector3Array()
	world.resize(points)
	for i in points:
		world[i] = t * points_at[i]
	var held := pinned_of(n.pinned, world, point_of)
	var to := soft.get_path_to(n)
	for i in points:
		if held[i]:
			soft.set_point_pinned(i, true, to)
	# what is seen: the node's mesh in the space (its vertices moved each step)
	var am := ArrayMesh.new()
	var slots = src.get_meta("hz_slots") if src.has_meta("hz_slots") else null
	if slots != null and slots.size() > 0:
		am.set_meta("hz_slots", [slots[0]])
	var view := MeshInstance3D.new()
	view.name = "Cloth " + (n.hz_name if not n.hz_name.is_empty() else str(n.hz_id))
	view.mesh = am
	add_child(view, true)
	var s := SoftRec.new()
	s.soft = soft
	s.view = view
	s.arrays = arr
	s.point_of = point_of
	s.tris = faces
	s.pinned = held
	s.last = world
	s.key = key
	s.volume = _volume(points_at, faces) if closed else 0.0
	_show_points(s, world)
	n.soft_body = view
	n.changed()
	return s


## Bends: across each edge two faces share, a face from one's far corner to the other's (its new edge holds the bend): all of
## them for a bendStiffness from 0.2, fewer below it, none below 0.05
static func _bends(faces: PackedInt32Array, stiffness: float) -> PackedInt32Array:
	var out := PackedInt32Array()
	if stiffness < 0.05:
		return out
	var every := maxi(1, int(round(0.2 / stiffness)))
	var far := {}
	var made := {}
	var count := 0
	for t in range(0, faces.size(), 3):
		for k in 3:
			var a := faces[t + k]
			var b := faces[t + (k + 1) % 3]
			var c := faces[t + (k + 2) % 3]
			var e := Vector2i(mini(a, b), maxi(a, b))
			if far.has(e):
				var d: int = far[e]
				if d == c:
					continue
				var chord := Vector2i(mini(c, d), maxi(c, d))
				if made.has(chord):
					continue
				made[chord] = true
				count += 1
				if count % every == 0:
					out.append_array([c, a, d])
			else:
				far[e] = c
	return out


## the volume its faces close (0 for a sheet)
static func _volume(p: PackedVector3Array, faces: PackedInt32Array) -> float:
	var v := 0.0
	for t in range(0, faces.size(), 3):
		v += p[faces[t]].dot(p[faces[t + 1]].cross(p[faces[t + 2]])) / 6
	return absf(v)


## The seen mesh with its vertices at the points (in the space), its normals made again from the points' faces
func _show_points(s: SoftRec, pts: PackedVector3Array) -> void:
	var nv := s.point_of.size()
	var pn := PackedVector3Array()
	pn.resize(pts.size())
	for t in range(0, s.tris.size(), 3):
		var a := s.tris[t]
		var b := s.tris[t + 1]
		var c := s.tris[t + 2]
		var f := (pts[c] - pts[a]).cross(pts[b] - pts[a])
		pn[a] += f
		pn[b] += f
		pn[c] += f
	var vp := PackedVector3Array()
	vp.resize(nv)
	var vn := PackedVector3Array()
	vn.resize(nv)
	for v in nv:
		var p := s.point_of[v]
		vp[v] = pts[p]
		var nn := pn[p].normalized()
		vn[v] = nn if nn != Vector3.ZERO else Vector3.UP
	var arr := s.arrays.duplicate()
	arr[Mesh.ARRAY_VERTEX] = vp
	arr[Mesh.ARRAY_NORMAL] = vn
	var am := s.view.mesh as ArrayMesh
	var mat := s.view.get_surface_override_material(0) if am.get_surface_count() > 0 else null
	am.clear_surfaces()
	am.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arr)
	if mat != null:
		s.view.set_surface_override_material(0, mat)


func _drop_soft(n) -> void:
	var s: SoftRec = _softs.get(n)
	_softs.erase(n)
	if is_instance_valid(n) and n.soft_body != null:
		n.soft_body = null
		n.changed()
	if s != null:
		for k in [s.soft, s.view]:
			if is_instance_valid(k):
				k.queue_free()
				remove_child(k)


func _tune_soft(s: SoftRec, n: HZNode3D, masks: Dictionary) -> void:
	var key := "%s|%s|%s|%s|%s|%s|%s" % [n.mass, n.stiffness, n.pressure, n.damping, n.collision_group, masks.get(n, 0), _gravity]
	if key == s.tuned:
		return
	s.tuned = key
	var soft := s.soft
	soft.total_mass = maxf(0.0001, n.mass)
	soft.linear_stiffness = clampf(n.stiffness, 0, 1)
	# a soft body's pressure: HyperZebra's keeps that many times its own volume; Jolt's is the gas's n·R·T, here made enough
	# to bear its weight on a twentieth of its middle (it stays round on the ground), times the pressure
	var r := pow(3 * s.volume / (4 * PI), 1.0 / 3) if s.volume > 0 else 0.0
	var g := _gravity.length() if is_finite(_gravity.length()) else 9.81
	soft.pressure_coefficient = 0.0 if n.physics != "soft" or r <= 0 else n.pressure * 20 * maxf(0.0001, n.mass) * g * s.volume / (PI * r * r)
	soft.damping_coefficient = clampf(n.damping, 0, 1)
	soft.collision_layer = 1 << (clampi(n.collision_group, 1, 32) - 1)
	soft.collision_mask = masks.get(n, 0xffffffff)


## Which points a pinned text holds (Soft3D.pinnedOf): top, bottom, left, right, front, back, corners (words together: all of
## them), vertex numbers from 1 (the mesh's vertices, each its point); items apart by commas
static func pinned_of(text: String, world: PackedVector3Array, point_of: PackedInt32Array) -> PackedByteArray:
	var count := world.size()
	var out := PackedByteArray()
	out.resize(count)
	var tt := text.strip_edges().to_lower()
	if tt.is_empty() or tt == "none" or count == 0:
		return out
	var lo := world[0]
	var hi := world[0]
	for p in world:
		lo = lo.min(p)
		hi = hi.max(p)
	var size := maxf(hi.x - lo.x, maxf(hi.y - lo.y, hi.z - lo.z))
	var tol := maxf(1e-5, size * 0.01)
	for item in tt.split(","):
		var t := item.strip_edges()
		if t.is_empty():
			continue
		if t.is_valid_int():
			var v := t.to_int() - 1
			if v >= 0 and v < point_of.size() and point_of[v] < count:
				out[point_of[v]] = 1
			continue
		var all := PackedByteArray()
		all.resize(count)
		all.fill(1)
		for word in t.split(" ", false):
			for i in count:
				if all[i] == 0:
					continue
				var p := world[i]
				var ok := false
				match word:
					"top":
						ok = p.y >= hi.y - tol
					"bottom":
						ok = p.y <= lo.y + tol
					"left":
						ok = p.x <= lo.x + tol
					"right":
						ok = p.x >= hi.x - tol
					"front":
						ok = p.z >= hi.z - tol
					"back":
						ok = p.z <= lo.z + tol
					"corners", "corner":
						ok = true
						for k in 3:
							if hi[k] - lo[k] <= tol:
								continue
							if p[k] > lo[k] + tol and p[k] < hi[k] - tol:
								ok = false
				all[i] = 1 if ok else 0
		for i in count:
			if all[i]:
				out[i] = 1
	return out


## Each cloth's points read, the wind against each of its triangles as it moves (Soft3D.air: a push along the triangle's normal
## for the air's speed across it), and what is seen moved to the points
func _blow() -> void:
	var dt := 1.0 / maxf(1, Engine.physics_ticks_per_second)
	for n in _softs:
		var s: SoftRec = _softs[n]
		if not is_instance_valid(n) or not is_instance_valid(s.soft):
			continue
		var count := s.last.size()
		var now := PackedVector3Array()
		now.resize(count)
		for i in count:
			now[i] = s.soft.get_point_transform(i)
		var wind: Vector3 = n.wind
		if wind != Vector3.ZERO:
			var each := maxf(0.0001, n.mass) / maxf(1, count)
			var force := PackedVector3Array()
			force.resize(count)
			for t in range(0, s.tris.size() - 2, 3):
				var a := s.tris[t]
				var b := s.tris[t + 1]
				var c := s.tris[t + 2]
				var nn := (now[b] - now[a]).cross(now[c] - now[a])
				var l := nn.length()
				if l < 1e-12:
					continue
				nn /= l
				var v := ((now[a] - s.last[a]) + (now[b] - s.last[b]) + (now[c] - s.last[c])) / (3 * dt)
				var along := (wind - v).dot(nn)
				var f := AIR * (l / 2) * along * absf(along) / 3
				var most := each * absf(along) / 3 / dt
				f = clampf(f, -most, most)
				for p in [a, b, c]:
					if not s.pinned[p]:
						force[p] += nn * f
			for i in count:
				if force[i] != Vector3.ZERO:
					s.soft.apply_force(i, force[i])
		if now != s.last:
			_show_points(s, now)
		s.last = now


# ---------------------------------------------------------------------------------------------- what scripts ask and do

## The dynamic body of a node (a RigidBody3D), or null
func rigid_of(n: HZNode3D) -> Body:
	var r: Rec = _bodies.get(n)
	return r.body as Body if r != null and r.body is Body and is_instance_valid(r.body) else null


func soft_of(n: HZNode3D) -> SoftBody3D:
	var s: SoftRec = _softs.get(n)
	return s.soft if s != null and is_instance_valid(s.soft) else null


func grounded(n: HZNode3D) -> bool:
	var b := rigid_of(n)
	return b != null and b.character and b.grounded


func awake(n: HZNode3D) -> bool:
	if soft_of(n) != null:
		return true
	var b := rigid_of(n)
	return b != null and not b.sleeping


func set_awake(n: HZNode3D, on: bool) -> void:
	var b := rigid_of(n)
	if b == null:
		return
	if on:
		b.sleeping = false
	else:
		b.told(-b.linear_velocity, -b.angular_velocity)
		b.linear_velocity = Vector3.ZERO
		b.angular_velocity = Vector3.ZERO
		b.sleeping = true


## push3D <node> with x,y,z [at x,y,z] (an impulse, N·s, at a point in the space) / turning x,y,z (a turning impulse)
func push(n: HZNode3D, impulse: Vector3, at: Variant, turning: bool) -> void:
	var b := rigid_of(n)
	if b != null:
		b.sleeping = false
		var st := PhysicsServer3D.body_get_direct_state(b.get_rid())
		var inv: Basis = st.inverse_inertia_tensor if st != null else Basis()
		if turning:
			b.apply_torque_impulse(impulse)
			b.told(Vector3.ZERO, inv * impulse)
		elif at is Vector3:
			var arm := (at as Vector3) - b.global_position
			b.apply_impulse(impulse, arm)
			b.told(impulse / maxf(0.0001, b.mass), inv * arm.cross(impulse))
		else:
			b.apply_central_impulse(impulse)
			b.told(impulse / maxf(0.0001, b.mass), Vector3.ZERO)
		return
	var s := soft_of(n)
	if s != null and not turning:
		s.apply_central_impulse(impulse)


## The physics asked (bodiesNear3D, bodiesIn3D, rayCastBody3D, sphereCastBody3D): the bodies made for the asking first
func _space() -> PhysicsDirectSpaceState3D:
	var view := _view()
	if view != null:
		sync(view)
	return get_world_3d().direct_space_state


## The nodes whose bodies touch a shape placed in the space, in the nodes' order
func bodies_touching(shape: Shape3D, at: Vector3, mask: int) -> Array:
	var space := _space()
	if space == null or _bodies.is_empty():
		return []
	var q := PhysicsShapeQueryParameters3D.new()
	q.shape = shape
	q.transform = Transform3D(Basis(), at)
	q.collision_mask = mask & 0xffffffff
	q.collide_with_bodies = true
	q.collide_with_areas = false
	var out := []
	for h in space.intersect_shape(q, 1024):
		var o = h.get("collider")
		if o is Object and is_instance_valid(o) and (o as Object).has_meta("hz_node") and not (o is SoftBody3D):
			var n = (o as Object).get_meta("hz_node")
			if is_instance_valid(n) and not out.has(n):
				out.append(n)
	out.sort_custom(func(a, b): return _order.get(a, 0) < _order.get(b, 0))
	return out


## The first body a ray (radius 0) or a ball meets going from a place by travel: {node, point, distance, normal} or {}
func cast(from: Vector3, travel: Vector3, radius: float, mask: int) -> Dictionary:
	var space := _space()
	if space == null or _bodies.is_empty() or travel.length() <= 0:
		return {}
	if radius <= 0:
		var q := PhysicsRayQueryParameters3D.create(from, from + travel, mask & 0xffffffff)
		var h := space.intersect_ray(q)
		if h.is_empty() or not (h.collider as Object).has_meta("hz_node"):
			return {}
		return {"node": (h.collider as Object).get_meta("hz_node"), "point": h.position, "distance": (h.position - from).length(),
			"normal": h.normal}
	var sp := SphereShape3D.new()
	sp.radius = radius
	var sq := PhysicsShapeQueryParameters3D.new()
	sq.shape = sp
	sq.transform = Transform3D(Basis(), from)
	sq.motion = travel
	sq.collision_mask = mask & 0xffffffff
	var f := space.cast_motion(sq)
	if f.size() < 2 or f[1] >= 1.0:
		return {}
	sq.transform = Transform3D(Basis(), from + travel * f[1])
	sq.motion = Vector3.ZERO
	var rest := space.get_rest_info(sq)
	if rest.is_empty():
		return {}
	var o := instance_from_id(rest.collider_id)
	if o == null or not o.has_meta("hz_node"):
		return {}
	return {"node": o.get_meta("hz_node"), "point": rest.point, "distance": travel.length() * f[1], "normal": rest.normal}


# ---------------------------------------------------------------------------------------------- triggers (Scene3DTriggers)

## local boxes by mesh key
static var _local_boxes := {}


## Sends the enters and exits since the last check: a trigger works shown or hidden; triggers do not set each other off
func _check_triggers(view: HZView3D) -> void:
	var triggers := []
	var movers := []
	for n in view.shown_nodes():
		if not is_instance_valid(n) or not n.is_inside_tree():
			continue
		if n.kind == HZNode3D.MODEL and n.trigger:
			triggers.append(n)
		elif n.kind == HZNode3D.CAMERA or (n.kind == HZNode3D.MODEL and n.is_shown()):
			movers.append(n)
	if triggers.is_empty():
		_inside.clear()
		return
	var boxes := {}
	for m in movers:
		boxes[m] = world_box(m)
	var now := {}
	for t in triggers:
		var tb = world_box(t)
		if tb == null:
			continue
		for m in movers:
			var mb = boxes[m]
			if mb != null and _overlap(tb, mb):
				now["%d|%d" % [t.get_instance_id(), m.get_instance_id()]] = [t, m]
	var before := _inside
	_inside = now
	for k in now:
		if not before.has(k):
			_send_trigger("enterTrigger3D", now[k])
	for k in before:
		if not now.has(k):
			_send_trigger("exitTrigger3D", before[k])


static func _send_trigger(message: String, pair: Array) -> void:
	var t = pair[0]
	var m = pair[1]
	if not is_instance_valid(t) or not is_instance_valid(m) or not t.is_inside_tree() or not m.is_inside_tree():
		return
	HZ._post_later(t, StringName(message), [HZ.node_long_id(m)])
	HZ._post_later(m, StringName(message), [HZ.node_long_id(t)])


## The models and cameras inside a trigger now, one long id a line (the occupants)
func occupants(trigger: HZNode3D) -> String:
	var view := _view()
	if view == null or not trigger.trigger:
		return ""
	var tb = world_box(trigger)
	if tb == null:
		return ""
	var out := PackedStringArray()
	for m in view.shown_nodes():
		if m == trigger or not is_instance_valid(m) or m.kind == HZNode3D.LIGHT or m.kind == HZNode3D.EMITTER:
			continue
		if m.kind == HZNode3D.MODEL and (m.trigger or not m.is_shown()):
			continue
		var mb = world_box(m)
		if mb != null and _overlap(tb, mb):
			out.append(HZ.node_long_id(m))
	return "\n".join(out)


## A model's mesh box turned and placed (round it, along the axes), a camera's point; null: none
static func world_box(n: HZNode3D) -> Variant:
	var w := n.own_world_transform()
	if n.kind == HZNode3D.CAMERA:
		return AABB(w.origin, Vector3.ZERO)
	var k := n.mesh_key()
	if k.is_empty():
		return null
	var lb = _local_boxes.get(k)
	if lb == null:
		var f := n.mesh_faces()
		if f.is_empty():
			return null
		lb = AABB(f[0], Vector3.ZERO)
		for p in f:
			lb = lb.expand(p)
		_local_boxes[k] = lb
	return w * (lb as AABB)


static func _overlap(a: AABB, b: AABB) -> bool:
	var ae := a.end
	var be := b.end
	return a.position.x <= be.x and b.position.x <= ae.x and a.position.y <= be.y and b.position.y <= ae.y \
		and a.position.z <= be.z and b.position.z <= ae.z
