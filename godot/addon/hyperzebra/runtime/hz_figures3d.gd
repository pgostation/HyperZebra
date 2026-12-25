@tool
class_name HZFigures3D
extends RefCounted
## The figures of the presets (HyperZebra's Figure3D and Animals3D: 3D-MODELER-SPEC-ja.md §5): a skeleton, a body built round
## it from lofted rings whose vertices are each weighted to one or two bones, and motions sampled into clips (24 keys a second).
## The code is HyperZebra's, so the same recipe makes the same figure and the same motions. In Godot a figure is a Skeleton3D
## (each bone's rest: no turn, its place from its parent's), a skinned MeshInstance3D (the inverse bind of a bone: its place
## taken away) and an AnimationPlayer with the clips (each turned bone's rotation, the hips' position), so it plays like a
## glTF model's clips. The person (Human3D, HumanMotions), the four-legged animals, the bird and the fish are here in version
## 1's shape; version 2's (3D-MODELER-SPEC-ja.md §19) come from the export with the same bones and motions (baked): four bones
## a vertex, and a body carved in another pose than the one it rests in (its arms held out, a bird's wings spread).

const SIDES := ["left", "right"]
const FOUR_MOTIONS := ["idle", "walk", "run", "sit", "lie", "jump"]


## A figure's style (Scene3DPresets.apply): lowpoly faces; toon steps and an outline
static func style_into(n: HZNode3D, r: HZPresets3D.Recipe, old: HZPresets3D.Recipe, made: HZPresets3D.Made) -> void:
	var new_style := old == null or old.kind.id != r.kind.id or old.text("style") != r.text("style")
	var toon := r.text("style") == "toon"
	var drawn := anime(r)
	new_style = new_style or old != null and anime(old) != drawn
	if new_style:
		n.flat = made.flat
		n.toon_steps = (2 if drawn else 3) if toon else 0
	if new_style or toon and old.text("outline") != r.text("outline"):
		n.outline = HZNode3D.num(r.number("outline") * (0.3 if drawn else 1.0)) + ", 0,0,0" if toon and r.number("outline") > 0 else ""


## Whether a figure's recipe asks for a cartoon's face (Human3D.anime)
static func anime(r: HZPresets3D.Recipe) -> bool:
	return r.version >= 2 and r.kind.param("face") != null and r.text("face") == "anime"


static func register(makers: Dictionary) -> void:
	for a in ANIMALS:
		makers["figure/" + str(a[0])] = quadruped
	makers["figure/bird"] = bird
	makers["figure/fish"] = fish
	makers["figure/human"] = human


# ---------------------------------------------------------------------------------------------- the skeleton

## Bones by name, each with its parent and its place in the bind pose
class Rig:
	var names := PackedStringArray()
	var parents := PackedInt32Array()
	var at := PackedVector3Array()
	var index := {}

	func bone(name: String, parent: String, x: float, y: float, z: float) -> int:
		var p := -1 if parent.is_empty() else int(index[parent])
		names.append(name)
		parents.append(p)
		at.append(Vector3(x, y, z))
		index[name] = names.size() - 1
		return names.size() - 1

	func of(name: String) -> int:
		return int(index.get(name, 0))

	func place(name: String) -> Vector3:
		return at[of(name)]

	func size() -> int:
		return names.size()


# ---------------------------------------------------------------------------------------------- a body: vertices with their bones

## The mesh being built with each vertex's two bones and weights, and the morph targets
class Body:
	var b := HZPresets3D.Builder.new()
	var rig: Rig
	var j := PackedInt32Array()
	var w := PackedFloat32Array()
	## name → {vertex: Vector3}
	var morphs := {}
	## the material presets of the slots (slot 1 = index 0: the figure's own)
	var looks := PackedStringArray()

	func _init(r: Rig, own: String) -> void:
		rig = r
		looks.append(own)

	## the slot of a material preset (added the first time)
	func slot(look: String) -> int:
		var i := looks.find(look)
		if i < 0:
			looks.append(look)
			i = looks.size() - 1
		return i

	func mark() -> int:
		return b.vertex_count()

	## the vertices made since a mark move with bone a (weight 1-k) and bone c (weight k)
	func bind(m: int, a: int, c: int, k: float) -> void:
		for v in range(m, b.vertex_count()):
			bones(v, a, c, k)

	func bones(v: int, a: int, c: int, k: float) -> void:
		if v * 2 + 2 > j.size():
			var size := maxi(j.size() * 2, v * 2 + 2)
			j.resize(size)
			w.resize(size)
		j[v * 2] = a
		j[v * 2 + 1] = c
		w[v * 2] = 1 - k
		w[v * 2 + 1] = k

	func morph(name: String, v: int, d: Vector3) -> void:
		if not morphs.has(name):
			morphs[name] = {}
		morphs[name][v] = d

	func pos(v: int) -> Vector3:
		return b.position(v)

	## the first bone a vertex moves with
	func bone_of(v: int) -> int:
		return j[v * 2]


## A ring of a loft: its middle, the two half axes across it, its bones and weight, and the slot of the band after it
class Ring:
	var c: Vector3
	var u: Vector3
	var v: Vector3
	var ru: float
	var rv: float
	var a: int
	var b: int
	var k: float
	var slot: int

	func _init(c_: Vector3, u_: Vector3, v_: Vector3, ru_: float, rv_: float, a_: int, b_: int, k_: float, slot_: int) -> void:
		c = c_
		u = u_
		v = v_
		ru = ru_
		rv = rv_
		a = a_
		b = b_
		k = k_
		slot = slot_


## Rings joined into a tube (sides vertices round each), closed at the ends that ask for it
static func loft(body: Body, rings: Array, sides: int, cap_start: bool, cap_end: bool) -> void:
	var b := body.b
	var first := PackedInt32Array()
	first.resize(rings.size())
	for r in rings.size():
		var g: Ring = rings[r]
		first[r] = b.vertex_count()
		for i in sides + 1:
			var t := PI * 2 * i / sides
			var cs := cos(t)
			var sn := sin(t)
			var p := g.c + g.u * (g.ru * cs) + g.v * (g.rv * sn)
			var nn := g.u * (cs / maxf(1e-4, g.ru)) + g.v * (sn / maxf(1e-4, g.rv))
			var l := nn.length()
			if l > 0:
				nn /= l
			var vi := b.vertex(p.x, p.y, p.z, nn.x, nn.y, nn.z, float(i) / sides, float(r) / maxi(1, rings.size() - 1))
			body.bones(vi, g.a, g.b, g.k)
	for r in rings.size() - 1:
		var g0: Ring = rings[r]
		var g1: Ring = rings[r + 1]
		b.slot = g0.slot
		for i in sides:
			var a := first[r] + i
			var c := first[r + 1] + i
			var f := (b.position(a) + b.position(c + 1)) / 2 - (g0.c + g1.c) / 2
			b.quadf(a, a + 1, c + 1, c, f.x, f.y, f.z)
	if cap_start:
		_cap(body, rings[0], first[0], sides, (rings[0] as Ring).c - (rings[1] as Ring).c if rings.size() > 1 else Vector3(0, -1, 0))
	if cap_end:
		var last := rings.size() - 1
		_cap(body, rings[last], first[last], sides, (rings[last] as Ring).c - (rings[last - 1] as Ring).c if last > 0 else Vector3(0, 1, 0))


static func _cap(body: Body, g: Ring, first: int, sides: int, out: Vector3) -> void:
	var b := body.b
	var l := out.length()
	if l > 0:
		out /= l
	b.slot = g.slot
	var c := b.vertex(g.c.x, g.c.y, g.c.z, out.x, out.y, out.z, 0.5, 0.5)
	body.bones(c, g.a, g.b, g.k)
	for i in sides:
		b.facing(c, first + i, first + i + 1, out.x, out.y, out.z)


static func unit(a: Vector3) -> Vector3:
	var l := a.length()
	return a / l if l > 0 else Vector3(0, 1, 0)


## two axes across a direction (the first as near hint as it can be)
static func across(dir: Vector3, hint: Vector3) -> Array:
	var d := unit(dir)
	var v := unit(d.cross(hint))
	if is_nan(v.x) or (v.x == 0 and v.y == 1 and v.z == 0 and absf(d.y) > 0.99):
		v = unit(d.cross(Vector3(0, 0, 1)))
	var u := unit(v.cross(d))
	return [u, v]


## A limb from one place to another: rings along it with radii from ra to rb (and a bulge in the middle), its first rings
## shared with the parent bone, the slot each ring band takes (slot_of: ring number → slot)
static func limb(body: Body, from: Vector3, to: Vector3, ra: float, rb: float, bulge: float, rings: int, sides: int, bone: int,
		parent: int, hint: Vector3, slot_of: Variant, cap_start: bool, cap_end: bool, flat: float) -> void:
	var ax := across(to - from, hint)
	var rs := []
	for i in rings:
		var t := float(i) / (rings - 1)
		var r := ra + (rb - ra) * t + bulge * sin(PI * t)
		var k := 0.0 if parent < 0 else maxf(0, 0.5 - t * 2.5)
		var s: int = (slot_of as Callable).call(i) if slot_of is Callable else int(slot_of)
		rs.append(Ring.new(from.lerp(to, t), ax[0], ax[1], r, r * flat, bone, bone if parent < 0 else parent, k, s))
	loft(body, rs, sides, cap_start, cap_end)


static func add(a: Vector3, b: Vector3, k: float) -> Vector3:
	return a + b * k


# ---------------------------------------------------------------------------------------------- motions

## A pose being made: each bone's turn (degrees about its parent's x, y, z, in that order) and the hips' move
class Pose:
	var turn := []
	var hips := Vector3.ZERO
	var rig: Rig

	func _init(r: Rig) -> void:
		rig = r
		turn.resize(r.size())

	func put(bone: String, x: float, y: float, z: float) -> void:
		if rig.index.has(bone):
			turn[int(rig.index[bone])] = Vector3(x, y, z)

	## a turn added to the bone's (Figure3D.Pose.add)
	func add_turn(bone: String, x: float, y: float, z: float) -> void:
		if not rig.index.has(bone):
			return
		var i := int(rig.index[bone])
		turn[i] = Vector3(x, y, z) if turn[i] == null else (turn[i] as Vector3) + Vector3(x, y, z)


## A pose's turn (degrees about x, then y, then z) as a quaternion
static func turn_of(e: Vector3) -> Quaternion:
	return HZPresets3D.qaa(0, 0, 1, e.z) * HZPresets3D.qaa(0, 1, 0, e.y) * HZPresets3D.qaa(1, 0, 0, e.x)


## Where each bone is in a pose (the model's space)
static func places(rig: Rig, p: Pose) -> PackedVector3Array:
	var n := rig.size()
	var world := []
	world.resize(n)
	var out := PackedVector3Array()
	out.resize(n)
	for i in n:
		var par := rig.parents[i]
		var t := rig.at[i] + p.hips if par < 0 else rig.at[i] - rig.at[par]
		var q := Quaternion.IDENTITY if p.turn[i] == null else turn_of(p.turn[i])
		var local := Transform3D(Basis(q), t)
		world[i] = local if par < 0 else (world[par] as Transform3D) * local
		out[i] = (world[i] as Transform3D).origin
	return out


## Moves the hips up or down so the lowest of the feet is where it is at rest (on the ground)
static func ground(rig: Rig, p: Pose, feet: Array) -> void:
	var at := places(rig, p)
	var low := INF
	for f in feet:
		var i := rig.of(f)
		low = minf(low, at[i].y - rig.at[i].y)
	if low != INF:
		p.hips.y -= low


static func tsin(turns: float) -> float:
	return sin(PI * 2 * turns)


static func tcos(turns: float) -> float:
	return cos(PI * 2 * turns)


static func ease(t: float) -> float:
	t = clampf(t, 0, 1)
	return t * t * (3 - 2 * t)


## A motion sampled into a clip: its length, whether it loops, the times of its keys, each turned bone's rotations, the hips'
## places
class Clip:
	var name := ""
	var length := 0.0
	var loop := false
	var times := PackedFloat32Array()
	## bone → Array of Quaternion
	var turns := {}
	var hips := PackedVector3Array()


## A motion (Callable(t: float, p: Pose)) sampled every 1/24 s into a clip
static func clip(name: String, m: Callable, rig: Rig, length: float, loop: bool) -> Clip:
	var keys := maxi(2, HZPresets3D.jround(length * 24) + 1)
	var c := Clip.new()
	c.name = name
	c.length = length
	c.loop = loop
	var poses := []
	for k in keys:
		var t := float(k) / (keys - 1)
		c.times.append(t * length)
		var p := Pose.new(rig)
		m.call(0.0 if loop and k == keys - 1 else t, p)
		poses.append(p)
	for b in rig.size():
		var any := false
		for p in poses:
			if (p as Pose).turn[b] != null:
				any = true
				break
		if not any:
			continue
		var qs := []
		for p in poses:
			var e = (p as Pose).turn[b]
			qs.append(turn_of(Vector3.ZERO if e == null else e))
		c.turns[b] = qs
	for p in poses:
		c.hips.append(rig.at[0] + (p as Pose).hips)
	return c


# ---------------------------------------------------------------------------------------------- making the result

## A figure's skeleton, skin weights, morph targets and clips (Presets3D.Made.rig), and its Godot scene once made
class Figure:
	var rig: Rig
	## each vertex's bones and their weights, influences of them (2 or 4)
	var influences := 2
	var joints := PackedInt32Array()
	var weights := PackedFloat32Array()
	## the body before the bones move it when that is not how it stands at rest, or null: the made mesh
	var carved: HZPresets3D.HMesh = null
	## each bone's inverse bind (Transform3D) and its turn at rest (Quaternion); empty: its place taken away, no turn
	var binds := []
	var rests := []
	var morph_names := PackedStringArray()
	## each morph's moves (name: {vertex: Vector3}, as Body.morphs; or [vertices, moves], packed arrays)
	var morphs := {}
	## the hand poses it takes (a person's: Human3D.HAND_POSES), empty when it has no hands
	var hand_poses := PackedStringArray()
	## where a held thing goes at a bone (Presets3D.Made.sockets: bone name → Transform3D in the bone's space)
	var sockets := {}
	## how fast a clip's steps carry it, in metres a second (Presets3D.Made.paces: clip → m/s; play animation "walk speed 1.4")
	var paces := {}
	var clips: Array = []
	var _scene: Node3D = null
	var _model := {}

	func clip_names() -> PackedStringArray:
		var out := PackedStringArray()
		for c in clips:
			out.append((c as Clip).name)
		return out

	func rest(bone: int) -> Quaternion:
		return rests[bone] if bone < rests.size() else Quaternion.IDENTITY

	## Where a bone holds things, in the model's space, in a clip's pose at a time (c null: at rest), the bones of put (bone:
	## Quaternion) turned so instead (Scene3DFigures.bone, GltfAnimation.worlds)
	func bone_at(bone: int, c: Clip, time: float, put: Dictionary) -> Transform3D:
		var t: Transform3D = sockets.get(rig.names[bone], Transform3D.IDENTITY)
		var lo := 0
		var hi := 0
		var u := 0.0
		if c != null:
			hi = c.times.bsearch(time)
			if hi >= c.times.size():
				hi = c.times.size() - 1
				lo = hi
			elif hi > 0:
				lo = hi - 1
				u = inverse_lerp(c.times[lo], c.times[hi], time)
		var b := bone
		while b >= 0:
			var par := rig.parents[b]
			var at := rig.at[b] - (rig.at[par] if par >= 0 else Vector3.ZERO)
			var q := rest(b)
			if c != null:
				if par < 0:
					at = c.hips[lo].lerp(c.hips[hi], u)
				if c.turns.has(b):
					q = (c.turns[b][lo] as Quaternion).normalized().slerp((c.turns[b][hi] as Quaternion).normalized(), u)
			t = Transform3D(Basis((put.get(b, q) as Quaternion).normalized()), at) * t
			b = par
		return t

	## A figure the export made, every length so many times as long (HZPresets3D._nearest)
	func scale(by: float) -> void:
		var t := Transform3D(Basis.from_scale(Vector3(by, by, by)), Vector3.ZERO)
		rig.at = t * rig.at
		carved.p = t * carved.p
		for i in binds.size():
			binds[i] = Transform3D(binds[i].basis, binds[i].origin * by)
		for k in sockets:
			sockets[k] = Transform3D(sockets[k].basis, sockets[k].origin * by)
		for k in paces:
			paces[k] *= by
		for k in morphs:
			morphs[k] = [morphs[k][0], t * (morphs[k][1] as PackedVector3Array)]
		for c in clips:
			(c as Clip).hips = t * (c as Clip).hips


## The clips of a four-legged animal brought to another size: a small one's steps are quicker (FourLegs.length)
static func retime(f: Figure, r: HZPresets3D.Recipe, from: HZPresets3D.Recipe) -> void:
	if _four_legged(r.kind.id):
		var now := FourLegs.new(f.rig, r.number("size"), 0, 0)
		var was := FourLegs.new(f.rig, from.number("size"), 0, 0)
		for c: Clip in f.clips:
			var k := now.length(c.name) / was.length(c.name)
			if k != 1.0:
				c.length *= k
				for i in c.times.size():
					c.times[i] *= k
				if f.paces.has(c.name):
					f.paces[c.name] /= k


static func _four_legged(id: String) -> bool:
	return ANIMALS.any(func(a): return id == "figure/" + str(a[0]))


## A figure the export made (GodotPresets3D.rig), mesh: the body as it stands
static func baked(d: Dictionary, mesh: HZPresets3D.HMesh) -> Figure:
	var f := Figure.new()
	f.rig = Rig.new()
	for i in d.bones.size():
		var at: Vector3 = d.at[i]
		f.rig.bone(d.bones[i], "" if d.parents[i] < 0 else d.bones[d.parents[i]], at.x, at.y, at.z)
	f.influences = 4
	f.joints = d.joints
	f.weights = d.weights
	f.binds = d.binds
	f.rests = d.rests
	f.carved = HZPresets3D.HMesh.new()
	f.carved.p = d.p
	f.carved.n = d.n
	f.carved.uv = mesh.uv
	f.carved.idx = mesh.idx
	f.carved.tslot = mesh.tslot
	f.morph_names = d.morphs
	for i in f.morph_names.size():
		f.morphs[f.morph_names[i]] = d.moves[i]
	f.hand_poses = d.hands
	f.sockets = d.get("sockets", {})
	f.paces = d.get("paces", {})
	for e in d.clips:
		var c := Clip.new()
		c.name = e.name
		c.length = e.length
		c.loop = e.loop
		c.times = e.times
		c.hips = e.hips
		for i in e.bones.size():
			var q: PackedFloat32Array = e.turns[i]
			var qs := []
			for k in q.size() / 4:
				qs.append(Quaternion(q[k * 4], q[k * 4 + 1], q[k * 4 + 2], q[k * 4 + 3]))
			c.turns[e.bones[i]] = qs
		f.clips.append(c)
	return f


## The figure as a made thing: its mesh, slots, and its rig; motions: [name, Callable] pairs
static func finish(body: Body, motions: Array, lengths: Array, loops: Array) -> HZPresets3D.Made:
	var made := HZPresets3D.Made.new(body.b.made_mesh())
	for s in range(1, body.looks.size()):
		made.slot_looks.append(body.looks[s])
	made.own_look = body.looks[0]
	var f := Figure.new()
	f.rig = body.rig
	var n := body.b.vertex_count()
	f.joints = body.j.slice(0, n * 2)
	f.weights = body.w.slice(0, n * 2)
	f.joints.resize(n * 2)
	f.weights.resize(n * 2)
	f.morph_names = PackedStringArray(body.morphs.keys())
	f.morphs = body.morphs
	for i in motions.size():
		f.clips.append(clip(motions[i][0], motions[i][1], body.rig, lengths[i], loops[i]))
	made.rig = f
	return made


## The figure's model for HZNode3D (as HZGlb3D.model: its scene to copy, its clips and their lengths)
static func model(made: HZPresets3D.Made) -> Dictionary:
	var f: Figure = made.rig
	if not f._model.is_empty():
		return f._model
	var lengths := PackedFloat32Array()
	for c in f.clips:
		lengths.append((c as Clip).length)
	f._model = {"scene": scene(made), "slots": [], "names": [""], "animations": f.clip_names(), "lengths": lengths, "figure": true}
	return f._model


## The Godot scene of a figure: Skeleton3D with its skinned body, an AnimationPlayer with its clips
static func scene(made: HZPresets3D.Made) -> Node3D:
	var f: Figure = made.rig
	if f._scene != null:
		return f._scene
	var rig := f.rig
	var root := Node3D.new()
	root.name = "Figure"
	var sk := Skeleton3D.new()
	sk.name = "Skeleton3D"
	root.add_child(sk)
	for i in rig.size():
		sk.add_bone(rig.names[i])
	for i in rig.size():
		var par := rig.parents[i]
		if par >= 0:
			sk.set_bone_parent(i, par)
		sk.set_bone_rest(i, Transform3D(Basis(f.rest(i)), rig.at[i] - (rig.at[par] if par >= 0 else Vector3.ZERO)))
	sk.reset_bone_poses()
	var skin := Skin.new()
	for i in rig.size():
		skin.add_named_bind(rig.names[i], Transform3D(Basis.IDENTITY, -rig.at[i]) if f.binds.is_empty() else f.binds[i])
	var mi := MeshInstance3D.new()
	mi.name = "Body"
	mi.mesh = _godot_mesh(made.mesh if f.carved == null else f.carved, f, 1 + made.slot_looks.size())
	mi.skin = skin
	sk.add_child(mi)
	mi.skeleton = NodePath("..")
	var ap := AnimationPlayer.new()
	ap.name = "AnimationPlayer"
	root.add_child(ap)
	var lib := AnimationLibrary.new()
	var turned := {}
	for c in f.clips:
		turned.merge((c as Clip).turns)
	for c in f.clips:
		var a := _animation(c, rig)
		# (a bone only the other clips turn is at rest in this one: Godot would leave it as the clip before did)
		for b in turned:
			if not (c as Clip).turns.has(b):
				var tr := a.add_track(Animation.TYPE_ROTATION_3D)
				a.track_set_path(tr, NodePath("Skeleton3D:" + rig.names[b]))
				a.rotation_track_insert_key(tr, 0.0, f.rest(b))
		lib.add_animation((c as Clip).name, a)
	ap.add_animation_library("", lib)
	f._scene = root
	return root


static func _animation(c: Clip, rig: Rig) -> Animation:
	var a := Animation.new()
	a.length = c.length
	a.loop_mode = Animation.LOOP_LINEAR if c.loop else Animation.LOOP_NONE
	for b in c.turns:
		var tr := a.add_track(Animation.TYPE_ROTATION_3D)
		a.track_set_path(tr, NodePath("Skeleton3D:" + rig.names[b]))
		a.track_set_interpolation_type(tr, Animation.INTERPOLATION_LINEAR)
		var qs: Array = c.turns[b]
		for k in c.times.size():
			a.rotation_track_insert_key(tr, c.times[k], qs[k])
	var tp := a.add_track(Animation.TYPE_POSITION_3D)
	a.track_set_path(tp, NodePath("Skeleton3D:" + rig.names[0]))
	a.track_set_interpolation_type(tp, Animation.INTERPOLATION_LINEAR)
	for k in c.times.size():
		a.position_track_insert_key(tp, c.times[k], c.hips[k])
	return a


## The skinned mesh (HMesh.godot with each vertex's bones and weights, four a vertex)
static func _godot_mesh(h: HZPresets3D.HMesh, f: Figure, slots: int) -> ArrayMesh:
	var count := slots
	for s in h.tslot:
		count = maxi(count, s + 1)
	var per := []
	for s in count:
		per.append(PackedInt32Array())
	for t in h.idx.size() / 3:
		var s := 0 if h.tslot.is_empty() else h.tslot[t]
		var a: PackedInt32Array = per[s]
		a.append(h.idx[t * 3])
		a.append(h.idx[t * 3 + 2])
		a.append(h.idx[t * 3 + 1])
		per[s] = a
	var n := h.p.size()
	var bones := PackedInt32Array()
	var weights := PackedFloat32Array()
	bones.resize(n * 4)
	weights.resize(n * 4)
	if f.influences == 4:
		bones = f.joints
		weights = f.weights
	else:
		for v in n:
			bones[v * 4] = f.joints[v * 2]
			bones[v * 4 + 1] = f.joints[v * 2 + 1]
			weights[v * 4] = f.weights[v * 2]
			weights[v * 4 + 1] = f.weights[v * 2 + 1]
	var m := ArrayMesh.new()
	# the morph targets as blend shapes (Figure3D.finish's dPos), each the whole shape moved, in Godot's normalized mode as its
	# glTF import makes them; the normals as they are
	var blends := []
	if not f.morph_names.is_empty():
		m.blend_shape_mode = Mesh.BLEND_SHAPE_MODE_NORMALIZED
		for name in f.morph_names:
			m.add_blend_shape(name)
			var moved := h.p.duplicate()
			var d = f.morphs.get(name, {})
			if d is Array:
				for i in d[0].size():
					moved[d[0][i]] += d[1][i]
			else:
				for v in d:
					if v < moved.size():
						moved[v] += d[v]
			var b := []
			b.resize(Mesh.ARRAY_MAX)
			b[Mesh.ARRAY_VERTEX] = moved
			b[Mesh.ARRAY_NORMAL] = h.n
			blends.append(b)
	var which := PackedInt32Array()
	for s in count:
		if (per[s] as PackedInt32Array).is_empty():
			continue
		var arrays := []
		arrays.resize(Mesh.ARRAY_MAX)
		arrays[Mesh.ARRAY_VERTEX] = h.p
		arrays[Mesh.ARRAY_NORMAL] = h.n
		arrays[Mesh.ARRAY_TEX_UV] = h.uv
		arrays[Mesh.ARRAY_BONES] = bones
		arrays[Mesh.ARRAY_WEIGHTS] = weights
		arrays[Mesh.ARRAY_INDEX] = per[s]
		m.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays, blends)
		which.append(s)
	m.set_meta("hz_slots", which)
	return m


# ---------------------------------------------------------------------------------------------- four legs (Animals3D)

## id, size, length, girth, legs, neck, head, snout, tail, tailthick, ears, feet, pattern, horns, fur, second
const ANIMALS := [
	["quadruped", 0.55, 1.15, 0.85, 0.55, 0.4, 0.3, 0.5, 0.55, 0.25, "up", "paws", "belly", "none", 0xA0703C, 0xEEDDC4],
	["dog", 0.55, 1.15, 0.85, 0.55, 0.4, 0.3, 0.5, 0.55, 0.25, "down", "paws", "belly", "none", 0xA0703C, 0xEEDDC4],
	["cat", 0.28, 1.3, 0.8, 0.52, 0.25, 0.36, 0.12, 1.1, 0.2, "up", "paws", "belly", "none", 0x8C847A, 0xE8E4DC],
	["horse", 1.6, 1.3, 0.75, 0.6, 0.75, 0.3, 0.75, 0.6, 0.3, "up", "hooves", "plain", "none", 0x7A4A2A, 0x2A1C14],
	["cow", 1.4, 1.45, 0.95, 0.5, 0.35, 0.32, 0.5, 0.6, 0.15, "side", "hooves", "patches", "horns", 0xF2F0EA, 0x1E1E1E],
	["deer", 1.1, 1.2, 0.75, 0.62, 0.6, 0.28, 0.5, 0.15, 0.3, "up", "hooves", "belly", "antlers", 0xA0683A, 0xF0E2CC],
	["sheep", 0.8, 1.15, 1.15, 0.42, 0.3, 0.3, 0.35, 0.15, 0.3, "side", "hooves", "plain", "none", 0xF0EDE2, 0x2E2A28],
	["pig", 0.7, 1.35, 1.1, 0.36, 0.1, 0.36, 0.3, 0.2, 0.15, "down", "hooves", "plain", "none", 0xF0B4A8, 0xE09A8E],
	["rabbit", 0.25, 1.05, 0.95, 0.38, 0.1, 0.42, 0.12, 0.12, 0.8, "long", "paws", "belly", "none", 0xB8A890, 0xF4F0E8],
	["bear", 1.0, 1.5, 1.15, 0.45, 0.25, 0.32, 0.35, 0.08, 0.6, "round", "paws", "plain", "none", 0x5A3A22, 0x3A2414]]


## Human3D.look: a material preset with a colour ("fur r,g,b")
static func look(kind: String, rgb: int) -> String:
	return "%s %d,%d,%d" % [kind, rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255]


## Java's int arithmetic (a seed made from another)
static func _i32(x: int) -> int:
	x &= 0xFFFFFFFF
	return x - 0x100000000 if x >= 0x80000000 else x


static func _sph(r: float, slices: int, stacks: int) -> HZPresets3D.HMesh:
	return HZPresets3D.prim_sphere(r, slices, stacks)


static func quadruped(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var S := r.number("size")
	var BL := S * r.number("length")
	var leg_len := S * r.number("legs")
	var ry := (S - leg_len) / 1.5
	var rx := ry * r.number("girth")
	var cyB := leg_len + 0.5 * ry
	var low := r.text("style") == "lowpoly"
	var side := 8 if low else 14
	var ears := r.text("ears")
	var feet := r.text("feet")
	var pattern := r.text("pattern")
	var horns := r.text("horns")
	var id := r.kind.id
	var woolly := id == "figure/sheep"
	var hr := S * r.number("head") * 0.42
	# ---- the skeleton (the body along z, the head at +z)
	var rig := Rig.new()
	var zb := -BL * 0.34
	var zf := BL * 0.33
	rig.bone("hips", "", 0, cyB, zb)
	rig.bone("spine", "hips", 0, cyB, 0)
	rig.bone("chest", "spine", 0, cyB, zf)
	var neck0 := Vector3(0, cyB + 0.45 * ry, BL * 0.48)
	var neck_len := S * (0.08 + 0.55 * r.number("neck"))
	var neck_dir := unit(Vector3(0, 0.8, 0.6))
	var head := add(neck0, neck_dir, neck_len)
	head.z += hr * 0.3
	rig.bone("neck", "chest", neck0.x, neck0.y, neck0.z)
	rig.bone("head", "neck", head.x, head.y, head.z)
	var tail_len := S * r.number("tail")
	var tail0 := Vector3(0, cyB + 0.35 * ry, -BL * 0.5)
	var hangs := id == "figure/horse" or id == "figure/cow"
	var tail_dir := unit(Vector3(0, -1, -0.35) if hangs else Vector3(0, 0.25, -1))
	var curly := id == "figure/pig"
	rig.bone("tail1", "hips", tail0.x, tail0.y, tail0.z)
	var t1 := add(tail0, tail_dir, tail_len / 3)
	var t2 := add(tail0, tail_dir, tail_len * 2 / 3)
	rig.bone("tail2", "tail1", t1.x, t1.y, t1.z)
	rig.bone("tail3", "tail2", t2.x, t2.y, t2.z)
	var leg_x := rx * 0.58
	for s in 2:
		var L: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		var x := sg * leg_x
		rig.bone(L + "FrontUpperLeg", "chest", x, cyB, zf)
		rig.bone(L + "FrontLowerLeg", L + "FrontUpperLeg", x, leg_len * 0.6, zf - 0.03 * S)
		rig.bone(L + "FrontFoot", L + "FrontLowerLeg", x, leg_len * 0.12, zf)
		rig.bone(L + "BackUpperLeg", "hips", x, cyB, zb)
		rig.bone(L + "BackLowerLeg", L + "BackUpperLeg", x, leg_len * 0.6, zb + 0.06 * S)
		rig.bone(L + "BackFoot", L + "BackLowerLeg", x, leg_len * 0.25, zb - 0.07 * S)
		rig.bone(L + "Eye", "head", sg * hr * 0.55, head.y + hr * 0.25, head.z + hr * 0.7)
		rig.bone(L + "Ear", "head", sg * hr * 0.6, head.y + hr * 0.75, head.z - hr * 0.1)
	var body := Body.new(rig, look("fur", r.colour("fur")))
	var s_fur := 0
	var s_second := body.slot(look("fur", r.colour("second")))
	var hips := rig.of("hips")
	var spine := rig.of("spine")
	var chest := rig.of("chest")
	var neck := rig.of("neck")
	var hd := rig.of("head")
	# ---- the body: rings from the rump to the chest
	var prof := [[-0.5, 0.55, 0.6], [-0.4, 0.92, 0.95], [-0.2, 1, 1], [0, 0.95, 0.94], [0.22, 1, 1], [0.42, 0.92, 0.95], [0.5, 0.6, 0.65]]
	var rs := []
	var wool := 1.12 if woolly else 1.0
	for p in prof:
		var z: float = p[0] * BL
		var a := hips if z < zb else (hips if z < 0 else spine)
		var bb := hips if z < zb else (spine if z < 0 else chest)
		var k := 0.0 if z < zb else ((z - zb) / -zb if z < 0 else (z / zf if z < zf else 0.0))
		rs.append(Ring.new(Vector3(0, cyB + (0.06 * ry if p[0] > 0.3 else 0.0), z), Vector3(1, 0, 0), Vector3(0, 1, 0), rx * p[1] * wool, ry * p[2] * wool, a, bb, k, s_fur))
	loft(body, rs, side + 2, true, true)
	var b := body.b
	if woolly: # lumps of wool
		var m := body.mark()
		var rng := HZPresets3D.Rng.new(r.seed)
		for i in 40:
			var a := rng.next_float() * PI * 2
			var z := (rng.next_float() - 0.5) * BL * 0.85
			if sin(a) < -0.6:
				continue
			var at := Vector3(cos(a) * rx * 1.05, cyB + sin(a) * ry * 1.05, z)
			b.add(_sph(ry * 0.32, 6 if low else 8, 4 if low else 6), at, Quaternion.IDENTITY, Vector3.ONE)
			var from := m
			m = body.mark()
			var bone := hips if z < zb else (spine if z < 0 else chest)
			body.bind(from, bone, bone, 0)
	# patterns: the belly lighter, patches, spots
	if pattern == "belly":
		var m := body.mark()
		b.slot = s_second
		b.add(_sph(1, side + 2, side / 2 + 1), Vector3(0, cyB - ry * 0.46, BL * 0.05), Quaternion.IDENTITY, Vector3(rx * 0.8, ry * 0.5, BL * 0.4))
		body.bind(m, spine, spine, 0)
	elif pattern == "patches" or pattern == "spots":
		var big := pattern == "patches"
		var rng := HZPresets3D.Rng.new(_i32(r.seed * 31 + 7))
		b.slot = s_second
		for i in (7 if big else 22):
			var a := rng.next_float() * PI * 2
			var z := (rng.next_float() - 0.5) * BL * 0.8
			var sz := (0.45 + 0.3 * rng.next_float() if big else 0.12) * ry
			var at := Vector3(cos(a) * rx * 0.84, cyB + sin(a) * ry * 0.84, z)
			var m := body.mark()
			b.add(_sph(sz, 6 if low else 10, 4 if low else 6), at, Quaternion.IDENTITY, Vector3(1, 1, 1.4 if big else 1.0))
			var bone := hips if z < zb else (spine if z < 0 else chest)
			body.bind(m, bone, bone, 0)
	b.slot = s_fur
	# ---- the neck and the head
	limb(body, add(neck0, neck_dir, -ry * 0.5), head, ry * 0.5 * wool, hr * 0.75, 0, 4, side, neck, chest, Vector3(1, 0, 0), s_fur, false, false, 1.1)
	var m := body.mark()
	b.add(_sph(hr, side + 2, side / 2 + 2), head, Quaternion.IDENTITY, Vector3(0.95, 0.9, 1.05))
	body.bind(m, hd, hd, 0)
	var snout_len := hr * (0.3 + 2.2 * r.number("snout"))
	var snout_end := add(head, unit(Vector3(0, -0.35, 1)), hr * 0.5 + snout_len)
	limb(body, add(head, Vector3(0, -0.2, 1), hr * 0.3), snout_end, hr * 0.62, hr * (0.45 if curly else 0.36), 0, 3, side, hd, hd, Vector3(1, 0, 0), s_fur, false, true, 0.85)
	# the nose and the eyes
	m = body.mark()
	var s_nose := body.slot("figure/nose")
	b.slot = s_nose
	b.add(_sph(hr * (0.36 if curly else 0.2), 6 if low else 10, 6), add(snout_end, Vector3(0, 0.05, 1), hr * 0.05), Quaternion.IDENTITY,
		Vector3(1, 0.85 if curly else 0.75, 0.3 if curly else 0.7))
	body.bind(m, hd, hd, 0)
	var s_eye := body.slot("figure/pupil")
	for s in 2:
		var L: String = SIDES[s]
		var e := rig.place(L + "Eye")
		m = body.mark()
		b.slot = s_eye
		b.add(_sph(hr * 0.17, 6 if low else 10, 6), e, Quaternion.IDENTITY, Vector3(1, 1, 0.8))
		body.bind(m, rig.of(L + "Eye"), rig.of(L + "Eye"), 0)
		for vtx in range(m, body.mark()):
			body.morph("blink", vtx, Vector3(0, (e.y - body.pos(vtx).y) * 0.9, 0))
	b.slot = s_fur
	# the ears
	for s in 2:
		var L: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		var ear := rig.of(L + "Ear")
		var e0 := rig.place(L + "Ear")
		var tip: Vector3
		var w: float
		match ears:
			"down":
				tip = add(e0, unit(Vector3(sg * 0.6, -1, 0.1)), hr * 1.1)
				w = hr * 0.38
			"side":
				tip = add(e0, unit(Vector3(sg, 0.1, -0.2)), hr * 0.9)
				w = hr * 0.3
			"round":
				tip = add(e0, unit(Vector3(sg * 0.3, 1, 0)), hr * 0.35)
				w = hr * 0.3
			"long":
				tip = add(e0, unit(Vector3(sg * 0.15, 1, -0.25)), hr * 2.6)
				w = hr * 0.34
			_: # up
				tip = add(e0, unit(Vector3(sg * 0.3, 1, 0.05)), hr * 0.85)
				w = hr * 0.32
		limb(body, e0, tip, w, w * 0.8 if ears == "round" else w * 0.15, w * 0.25, 3, 5 if low else 8, ear, hd, Vector3(0, 0, 1), s_fur, true, true, 0.35)
	# horns or antlers
	if horns != "none":
		var s_horn := body.slot("nature/bark" if horns == "antlers" else "ceramic")
		b.slot = s_horn
		for s in 2:
			var sg := 1.0 if s == 0 else -1.0
			var h0 := Vector3(sg * hr * 0.4, head.y + hr * 0.8, head.z - hr * 0.05)
			if horns == "horns":
				var h1 := add(h0, unit(Vector3(sg, 0.7, 0.15)), hr * 0.7)
				limb(body, h0, h1, hr * 0.14, hr * 0.03, 0, 3, 5 if low else 8, hd, hd, Vector3(0, 0, 1), s_horn, false, true, 1)
			else:
				var h1 := add(h0, unit(Vector3(sg * 0.6, 1, -0.25)), hr * 2.2)
				limb(body, h0, h1, hr * 0.09, hr * 0.05, 0, 3, 5 if low else 6, hd, hd, Vector3(0, 0, 1), s_horn, false, true, 1)
				for k in range(1, 4):
					var a := h0.lerp(h1, 0.3 + 0.22 * k)
					var t := add(a, unit(Vector3(sg * 0.2, 0.9, 0.6)), hr * 0.8 * (1.1 - 0.2 * k))
					limb(body, a, t, hr * 0.06, hr * 0.02, 0, 2, 4 if low else 6, hd, hd, Vector3(1, 0, 0), s_horn, false, true, 1)
		b.slot = s_fur
	# ---- the tail
	if tail_len > 0.01:
		var tr := maxf(0.006, ry * 0.25 * r.number("tailthick"))
		var t1i := rig.of("tail1")
		var t2i := rig.of("tail2")
		var t3i := rig.of("tail3")
		if curly: # a pig's curl
			m = body.mark()
			b.add(HZPresets3D.torus(tail_len * 0.35, tr * 0.6, 8 if low else 14, 4 if low else 6), add(tail0, tail_dir, tail_len * 0.3), HZPresets3D.qaa(0, 1, 0, 90), Vector3.ONE)
			body.bind(m, t1i, t2i, 0.5)
		else:
			limb(body, add(tail0, tail_dir, -tr), t1, tr * 1.1, tr * 0.9, 0, 3, 5 if low else 8, t1i, hips, Vector3(1, 0, 0), s_fur, true, false, 1)
			limb(body, t1, t2, tr * 0.9, tr * 0.75, 0, 3, 5 if low else 8, t2i, t1i, Vector3(1, 0, 0), s_fur, false, false, 1)
			var end := add(t2, tail_dir, tail_len / 3)
			var rabbit := id == "figure/rabbit"
			limb(body, t2, end, tr * 0.75, tr * 1.4 if id == "figure/horse" else (tr * 0.9 if rabbit else tr * 0.3), tr * 0.6 if rabbit else 0.0, 3,
				5 if low else 8, t3i, t2i, Vector3(1, 0, 0), s_second if rabbit else s_fur, false, true, 1)
	# ---- the legs
	var hooves := feet == "hooves"
	var s_hoof := body.slot("plastic/black") if hooves else s_fur
	for s in 2:
		var L: String = SIDES[s]
		for fb in ["Front", "Back"]:
			var front: bool = fb == "Front"
			var up := rig.of(L + fb + "UpperLeg")
			var lo := rig.of(L + fb + "LowerLeg")
			var ft := rig.of(L + fb + "Foot")
			var p0 := rig.place(L + fb + "UpperLeg")
			var p1 := rig.place(L + fb + "LowerLeg")
			var p2 := rig.place(L + fb + "Foot")
			var top := Vector3(p0.x, p0.y + ry * 0.35, p0.z + (0.0 if front else -0.02 * S))
			var thigh := (0.36 if front else 0.44) * rx * minf(1.3, 1 / maxf(0.6, r.number("girth"))) * (0.6 if woolly else 1.0)
			var shin := maxf(0.012, S * 0.045 * (0.85 if hooves else 1.1))
			limb(body, top, p1, thigh, shin * 1.25, thigh * 0.15, 4, side, up, chest if front else hips, Vector3(0, 0, 1), s_fur, false, false, 1)
			limb(body, p1, p2, shin * 1.25, shin, 0, 3, side, lo, up, Vector3(0, 0, 1), s_fur, false, false, 1)
			var gnd := Vector3(p2.x, shin * 0.7, p2.z + (0.01 if front else 0.02) * S)
			var hoof_of := func(i: int) -> int: return s_hoof if hooves and i > 0 else s_fur
			limb(body, p2, gnd, shin, shin * (1.05 if hooves else 1.15), 0, 3, side, ft, lo, Vector3(0, 0, 1), hoof_of, false, false, 1)
			m = body.mark()
			b.slot = s_hoof if hooves else s_fur
			b.add(_sph(1, side, side / 2), Vector3(gnd.x, shin * 0.6, gnd.z + shin * (0.1 if hooves else 0.45)), Quaternion.IDENTITY,
				Vector3(shin * 1.15, shin * 0.6, shin * (1.2 if hooves else 1.7)))
			body.bind(m, ft, ft, 0)
			b.slot = s_fur
	# ---- motions
	var mo := FourLegs.new(rig, S, leg_len, ry)
	var motions := []
	var lengths := []
	var loops := []
	for nm in FOUR_MOTIONS:
		motions.append([nm, mo.motion(nm)])
		lengths.append(mo.length(nm))
		loops.append(mo.loops(nm))
	var made := finish(body, motions, lengths, loops)
	made.flat = low
	(made.rig as Figure).paces = {"walk": 4 * leg_len * sin(deg_to_rad(22)) / mo.length("walk"),
		"run": 4 * leg_len * sin(deg_to_rad(40)) * 1.6 / mo.length("run")}
	# (a rider or a saddle: on the back)
	(made.rig as Figure).sockets = {"spine": Transform3D(Basis.IDENTITY, Vector3(0, ry * 1.02, 0)), "head": Transform3D(Basis.IDENTITY, Vector3(0, hr, 0))}
	return made


## The four-legged motions (the same for every animal: the timing follows the size)
class FourLegs:
	var rig: Rig
	var S: float
	var leg_len: float
	var ry: float
	var beat: float
	var _fold := NAN
	const FEET := ["leftFrontFoot", "rightFrontFoot", "leftBackFoot", "rightBackFoot"]

	func _init(r: Rig, s: float, l: float, y: float) -> void:
		rig = r
		S = s
		leg_len = l
		ry = y
		beat = sqrt(maxf(0.1, S) / 0.55)

	func length(n: String) -> float:
		match n:
			"walk":
				return 0.9 * minf(2, maxf(0.6, beat))
			"run":
				return 0.48 * minf(2, maxf(0.6, beat))
			"idle":
				return 3.0
			"sit":
				return 1.2
			"lie":
				return 1.6
		return 1.1 # jump

	func loops(n: String) -> bool:
		return n == "walk" or n == "run" or n == "idle"

	func leg(p: Pose, L: String, fb: String, upper: float, lower: float, foot: float) -> void:
		p.put(L + fb + "UpperLeg", upper, 0, 0)
		p.put(L + fb + "LowerLeg", lower, 0, 0)
		p.put(L + fb + "Foot", foot, 0, 0)

	func motion(n: String) -> Callable:
		match n:
			"walk":
				return func(t: float, p: Pose) -> void:
					var ph := [0.25, 0.75, 0.0, 0.5] # left front, right front, left back, right back
					for i in 4:
						var L := "left" if i % 2 == 0 else "right"
						var fb := "Front" if i < 2 else "Back"
						var a: float = t + ph[i]
						var up := -22 * HZFigures3D.tsin(a)
						var lift := pow(maxf(0, HZFigures3D.tcos(a + 0.05)), 1.5)
						var lo := (35.0 if i < 2 else 30.0) * lift
						leg(p, L, fb, up, lo, -(up + lo) * 0.7)
					p.put("head", 3 * HZFigures3D.tsin(t * 2), 4 * HZFigures3D.tsin(t), 0)
					p.put("tail1", 0, 12 * HZFigures3D.tsin(t), 0)
					p.put("tail2", 0, 10 * HZFigures3D.tsin(t - 0.1), 0)
					HZFigures3D.ground(rig, p, FEET)
			"run":
				return func(t: float, p: Pose) -> void:
					var ph := [0.0, 0.08, 0.5, 0.58]
					for i in 4:
						var L := "left" if i % 2 == 0 else "right"
						var fb := "Front" if i < 2 else "Back"
						var a: float = t + ph[i]
						var up := -40 * HZFigures3D.tsin(a)
						var lift := pow(maxf(0, HZFigures3D.tcos(a + 0.05)), 1.2)
						var lo := 70 * lift
						leg(p, L, fb, up, lo, -(up + lo) * 0.6)
					p.put("spine", 8 * HZFigures3D.tsin(t), 0, 0)
					p.put("chest", -6 * HZFigures3D.tsin(t), 0, 0)
					p.put("head", -6 * HZFigures3D.tsin(t), 0, 0)
					p.put("tail1", 10 * HZFigures3D.tsin(t), 0, 0)
					HZFigures3D.ground(rig, p, FEET)
					p.hips.y += 0.06 * S * maxf(0, HZFigures3D.tsin(t * 2 + 0.25))
			"sit":
				return func(t: float, p: Pose) -> void: # the hind legs folded, the rump down, the front legs straight
					var k := HZFigures3D.ease(t / 0.7)
					sit_pose(p, -36 * k, sit_fold() * k)
					HZFigures3D.ground(rig, p, FEET)
			"lie":
				return func(t: float, p: Pose) -> void:
					var k := HZFigures3D.ease(t / 0.8)
					for L in HZFigures3D.SIDES:
						leg(p, L, "Front", -80 * k, 10 * k, 70 * k)
						leg(p, L, "Back", -65 * k, 140 * k, -75 * k)
					p.put("neck", -10 * k, 0, 0)
					p.put("head", 15 * k, 0, 0)
					p.put("tail1", 15 * k, 25 * k, 0)
					p.hips.y = -(leg_len + 0.5 * ry - ry * 0.98) * k
			"jump":
				return func(t: float, p: Pose) -> void:
					var crouch := 0.0
					if t < 0.3:
						crouch = HZFigures3D.ease(t / 0.3)
					elif t < 0.4:
						crouch = 1 - HZFigures3D.ease((t - 0.3) / 0.1)
					elif t < 0.82:
						crouch = 0
					elif t < 0.9:
						crouch = HZFigures3D.ease((t - 0.82) / 0.08) * 0.6
					else:
						crouch = 0.6 * (1 - HZFigures3D.ease((t - 0.9) / 0.1))
					var air := (t - 0.35) / 0.5 if t > 0.35 and t < 0.85 else -1.0
					for L in HZFigures3D.SIDES:
						var stretch := 0.0 if air < 0 else sin(PI * air)
						leg(p, L, "Front", -25 * crouch - 45 * stretch, 50 * crouch + 10 * stretch, -25 * crouch)
						leg(p, L, "Back", -30 * crouch + 45 * stretch, 60 * crouch - 5 * stretch, -30 * crouch)
					p.put("hips", 0.0 if air < 0 else -14 * cos(PI * air), 0, 0)
					p.put("tail1", 0.0 if air < 0 else -20.0, 0, 0)
					HZFigures3D.ground(rig, p, FEET)
					if air >= 0:
						p.hips.y += 0.7 * S * 4 * air * (1 - air)
		return func(t: float, p: Pose) -> void: # idle: breathing, a look round, the tail
			p.put("chest", 1.2 * HZFigures3D.tsin(t * 2), 0, 0)
			p.put("neck", 0, 10 * HZFigures3D.tsin(t * 0.5), 0)
			p.put("head", 2 * HZFigures3D.tsin(t), 8 * HZFigures3D.tsin(t * 0.5), 0)
			p.put("tail1", 0, 20 * HZFigures3D.tsin(t * 3), 0)
			p.put("tail2", 0, 15 * HZFigures3D.tsin(t * 3 - 0.1), 0)
			p.put("leftEar", 0, 0, 6 * maxf(0, HZFigures3D.tsin(t * 2)))
			p.put("rightEar", 0, 0, -6 * maxf(0, HZFigures3D.tsin(t * 2 + 0.3)))

	## How far a sitting animal folds its hind legs (0 to 1.2) so the hind feet and the front feet are both on the ground
	func sit_fold() -> float:
		if not is_nan(_fold):
			return _fold
		var best := 1.0
		var err := INF
		var f := 0.0
		# (Java's float steps of 0.02 up to 1.2)
		var step := HZPresets3D.f32(0.02)
		var top := HZPresets3D.f32(1.2)
		while f <= top:
			var p := Pose.new(rig)
			sit_pose(p, -36, f)
			HZFigures3D.ground(rig, p, ["leftFrontFoot"])
			var at := HZFigures3D.places(rig, p)
			var hind := rig.of("leftBackFoot")
			var e := absf(at[hind].y - rig.at[hind].y)
			if e < err:
				err = e
				best = f
			f = HZPresets3D.f32(f + step)
		_fold = best
		return best

	## Sitting: the body leant back by pitch (negative: the nose up), the hind legs folded by fold
	func sit_pose(p: Pose, pitch: float, fold: float) -> void:
		p.put("hips", pitch, 0, 0)
		for L in HZFigures3D.SIDES:
			leg(p, L, "Front", -pitch, 0, 0)
			leg(p, L, "Back", -60 * fold, 130 * fold, -(pitch - 60 * fold + 130 * fold))
		p.put("neck", -pitch * 0.3, 0, 0)
		p.put("head", -pitch * 0.4, 0, 0)
		p.put("tail1", -pitch * 0.6, 20 * minf(1, fold), 0)


# ---------------------------------------------------------------------------------------------- a bird

static func bird(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var L := r.number("size")
	var low := r.text("style") == "lowpoly"
	var side := 8 if low else 12
	var leg_h := L * (0.12 + 0.4 * r.number("legs"))
	var R := 0.27 * L
	var cy := leg_h + R * 0.8
	var span := L * r.number("wings") * 0.5
	var rig := Rig.new()
	rig.bone("hips", "", 0, cy, 0)
	var n0 := Vector3(0, cy + R * 0.5, L * 0.3)
	var hd := Vector3(0, cy + R * 0.9 + L * 0.25 * r.number("neck"), L * 0.42 + L * 0.1 * r.number("neck"))
	rig.bone("neck", "hips", n0.x, n0.y, n0.z)
	rig.bone("head", "neck", hd.x, hd.y, hd.z)
	rig.bone("tail", "hips", 0, cy + R * 0.2, -L * 0.4)
	for s in 2:
		var S: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		rig.bone(S + "Wing", "hips", sg * R * 0.75, cy + R * 0.45, L * 0.12)
		rig.bone(S + "WingTip", S + "Wing", sg * (R * 0.75 + span * 0.5), cy + R * 0.45, L * 0.05)
		rig.bone(S + "UpperLeg", "hips", sg * R * 0.4, cy - R * 0.5, 0)
		rig.bone(S + "Foot", S + "UpperLeg", sg * R * 0.4, L * 0.03, 0.01 * L)
		rig.bone(S + "Eye", "head", sg * L * 0.1, hd.y + L * 0.03, hd.z + L * 0.07)
	var body := Body.new(rig, look("fur", r.colour("body")))
	var s_body := 0
	var s_wing := body.slot(look("fur", r.colour("wing")))
	var s_belly := body.slot(look("fur", r.colour("belly")))
	# (version 1 had two parameters called beak, so neither could be set: every saved one has these)
	var s_beak := body.slot(look("plain", r.colour("beakcolor") if r.version >= 2 else 0xF0A828))
	var hips := rig.of("hips")
	var neck := rig.of("neck")
	var head := rig.of("head")
	var tail := rig.of("tail")
	var b := body.b
	# the body: an egg along z
	var m := body.mark()
	b.slot = s_body
	b.add(_sph(1, side + 4, side / 2 + 3), Vector3(0, cy, 0), HZPresets3D.qaa(1, 0, 0, -12), Vector3(R * 0.95, R, L * 0.5))
	body.bind(m, hips, hips, 0)
	m = body.mark()
	b.slot = s_belly
	b.add(_sph(1, side + 2, side / 2 + 2), Vector3(0, cy - R * 0.28, L * 0.06), HZPresets3D.qaa(1, 0, 0, -12), Vector3(R * 0.82, R * 0.78, L * 0.4))
	body.bind(m, hips, hips, 0)
	# the neck and the head, the beak and the eyes
	b.slot = s_body
	limb(body, add(n0, Vector3(0, -1, -0.3), R * 0.3), hd, R * 0.55, L * 0.12, 0, 3, side, neck, hips, Vector3(1, 0, 0), s_body, false, false, 1)
	m = body.mark()
	b.add(_sph(L * 0.15, side + 2, side / 2 + 2), hd, Quaternion.IDENTITY, Vector3(0.95, 1, 1.05))
	body.bind(m, head, head, 0)
	var beak := L * (0.06 + (0.3 * r.number("beak") if r.version >= 2 else 0.0))
	limb(body, add(hd, Vector3(0, -0.2, 1), L * 0.12), add(hd, unit(Vector3(0, -0.25, 1)), L * 0.13 + beak), L * 0.05, L * 0.004, 0, 3,
		5 if low else 8, head, head, Vector3(1, 0, 0), s_beak, true, true, 0.75)
	var s_eye := body.slot("figure/pupil")
	for s in 2:
		var S: String = SIDES[s]
		var e := rig.place(S + "Eye")
		m = body.mark()
		b.slot = s_eye
		b.add(_sph(L * 0.028, 6 if low else 8, 5), e, Quaternion.IDENTITY, Vector3.ONE)
		body.bind(m, rig.of(S + "Eye"), rig.of(S + "Eye"), 0)
		for vtx in range(m, body.mark()):
			body.morph("blink", vtx, Vector3(0, (e.y - body.pos(vtx).y) * 0.9, 0))
	# the wings: flat, from the shoulder to the tip
	for s in 2:
		var S: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		var w0 := rig.place(S + "Wing")
		var w1 := rig.place(S + "WingTip")
		var tip := Vector3(sg * (R * 0.75 + span), cy + R * 0.4, -L * 0.12)
		limb(body, add(w0, Vector3(-sg, 0, 0), R * 0.2), w1, L * 0.26, L * 0.22, L * 0.03, 4, side, rig.of(S + "Wing"), hips, Vector3(0, 0, 1), s_wing, true, false, 0.12)
		limb(body, w1, tip, L * 0.22, L * 0.05, 0, 4, side, rig.of(S + "WingTip"), rig.of(S + "Wing"), Vector3(0, 0, 1), s_wing, false, true, 0.12)
	# the tail: a flat fan
	var tl := L * 0.5 * r.number("tail")
	if tl > 0.005:
		limb(body, Vector3(0, cy + R * 0.15, -L * 0.35), Vector3(0, cy + R * 0.35, -L * 0.4 - tl), L * 0.1, L * 0.16, 0, 3, side, tail, hips, Vector3(1, 0, 0), s_wing, true, true, 0.12)
	# the legs and the feet
	for s in 2:
		var S: String = SIDES[s]
		var l0 := rig.place(S + "UpperLeg")
		var f0 := rig.place(S + "Foot")
		var ul := rig.of(S + "UpperLeg")
		var ft := rig.of(S + "Foot")
		limb(body, l0, f0, L * 0.025, L * 0.018, 0, 3, 5 if low else 6, ul, hips, Vector3(0, 0, 1), s_beak, false, false, 1)
		for k in range(-1, 2):
			var toe := Vector3(f0.x + k * L * 0.05, L * 0.008, f0.z + L * 0.09 * (1.1 if k == 0 else 0.8))
			limb(body, f0, toe, L * 0.014, L * 0.008, 0, 2, 4 if low else 5, ft, ft, Vector3(0, 1, 0), s_beak, false, true, 1)
		limb(body, f0, Vector3(f0.x, L * 0.008, f0.z - L * 0.05), L * 0.012, L * 0.007, 0, 2, 4 if low else 5, ft, ft, Vector3(0, 1, 0), s_beak, false, true, 1)
	var flap := func(t: float, p: Pose) -> void:
		for s in 2:
			var S: String = SIDES[s]
			var sg := 1.0 if s == 0 else -1.0
			p.put(S + "Wing", 0, 0, sg * 55 * tsin(t * 2))
			p.put(S + "WingTip", 0, 0, sg * 25 * tsin(t * 2 - 0.12))
	var idle := func(t: float, p: Pose) -> void:
		p.put("neck", 0, 25 * tsin(t * 0.5), 0)
		p.put("head", 8 * maxf(0, tsin(t * 2)), 15 * tsin(t * 0.5 + 0.2), 0)
		p.put("tail", 6 * tsin(t * 2), 0, 0)
		for S in SIDES:
			p.put(S + "Wing", 0, 0, (-1 if S == "left" else 1) * 12)
	var walk := func(t: float, p: Pose) -> void:
		for s in 2:
			var S: String = SIDES[s]
			var a := -30 * tsin(t + s * 0.5)
			p.put(S + "UpperLeg", a, 0, 0)
			p.put(S + "Foot", -a + 20 * maxf(0, tcos(t + s * 0.5)), 0, 0)
			p.put(S + "Wing", 0, 0, (-1 if s == 0 else 1) * 12)
		p.put("neck", -12 * tsin(t * 2), 0, 0)
		p.put("head", 12 * tsin(t * 2), 0, 0)
		p.hips.y = -0.02 * L * absf(tsin(t))
	var fly := func(t: float, p: Pose) -> void:
		flap.call(t, p)
		for S in SIDES:
			p.put(S + "UpperLeg", 70, 0, 0)
			p.put(S + "Foot", 40, 0, 0)
		p.put("neck", -15, 0, 0)
		p.put("head", 15, 0, 0)
		p.hips.y = 0.05 * L * tsin(t * 2 + 0.25)
	var flapping := func(t: float, p: Pose) -> void:
		flap.call(t, p)
		p.put("hips", -15, 0, 0)
		p.put("neck", -15, 0, 0)
		p.put("tail", 15, 0, 0)
	var made := finish(body, [["idle", idle], ["walk", walk], ["fly", fly], ["flap", flapping]], [3.0, 0.6, 0.5, 0.6], [true, true, true, true])
	made.flat = low
	(made.rig as Figure).paces = {"walk": 2 * leg_h * 0.5 / 0.6}
	return made


# ---------------------------------------------------------------------------------------------- a fish

static func fish(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var L := r.number("length")
	var H := L * r.number("height")
	var W := H * r.number("width")
	var low := r.text("style") == "lowpoly"
	var side := 8 if low else 14
	var cy := H * 0.55
	var rig := Rig.new()
	rig.bone("body", "", 0, cy, L * 0.15)
	rig.bone("body1", "body", 0, cy, -L * 0.05)
	rig.bone("body2", "body1", 0, cy, -L * 0.22)
	rig.bone("tail", "body2", 0, cy, -L * 0.36)
	rig.bone("dorsal", "body1", 0, cy + H * 0.45, -L * 0.02)
	for s in 2:
		var S: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		rig.bone(S + "Fin", "body", sg * W * 0.45, cy - H * 0.15, L * 0.15)
		rig.bone(S + "Eye", "body", sg * W * 0.36, cy + H * 0.12, L * 0.36)
	var body := Body.new(rig, look("fur", r.colour("body")))
	var s_body := 0
	var s_second := body.slot(look("fur", r.colour("second")))
	var b0 := rig.of("body")
	var b1 := rig.of("body1")
	var b2 := rig.of("body2")
	var bt := rig.of("tail")
	# the body: rings from the nose to the tail's root
	var prof := [[0.5, 0.05], [0.46, 0.45], [0.36, 0.82], [0.2, 1], [0.0, 0.96], [-0.15, 0.75], [-0.28, 0.45], [-0.37, 0.18]]
	var pattern := r.text("pattern")
	var rs := []
	for i in prof.size():
		var z: float = prof[i][0] * L
		var h: float = prof[i][1] * H * 0.5
		var a: int
		var c: int
		var k: float
		if z > L * 0.15:
			a = b0
			c = b0
			k = 0
		elif z > -L * 0.05:
			a = b0
			c = b1
			k = (L * 0.15 - z) / (L * 0.2)
		elif z > -L * 0.22:
			a = b1
			c = b2
			k = (-L * 0.05 - z) / (L * 0.17)
		else:
			a = b2
			c = bt
			k = minf(1, (-L * 0.22 - z) / (L * 0.14))
		var slot := s_second if pattern == "stripes" and i % 2 == 1 else s_body
		rs.append(Ring.new(Vector3(0, cy, z), Vector3(1, 0, 0), Vector3(0, 1, 0), maxf(0.001, h * W / H), maxf(0.001, h), a, c, k, slot))
	loft(body, rs, side + 2, true, true)
	var b := body.b
	if pattern == "belly":
		var m := body.mark()
		b.slot = s_second
		b.add(_sph(1, side + 2, side / 2 + 2), Vector3(0, cy - H * 0.2, L * 0.05), Quaternion.IDENTITY, Vector3(W * 0.42, H * 0.32, L * 0.36))
		body.bind(m, b0, b1, 0.4)
	# the eyes
	var s_white := body.slot("figure/eye")
	var s_eye := body.slot("figure/pupil")
	for s in 2:
		var S: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		var e := rig.place(S + "Eye")
		var m := body.mark()
		b.slot = s_white
		b.add(_sph(H * 0.09, 6 if low else 10, 6), e, Quaternion.IDENTITY, Vector3(0.5, 1, 1))
		b.slot = s_eye
		b.add(_sph(H * 0.055, 6 if low else 8, 5), add(e, Vector3(sg, 0, 0), H * 0.03), Quaternion.IDENTITY, Vector3(0.5, 1, 1))
		body.bind(m, b0, b0, 0)
	# fins: the tail (forked), the dorsal fin, the side fins; flat
	var fins := r.number("fins")
	var tail := r.number("tail")
	var root := Vector3(0, cy, -L * 0.36)
	for s in [-1, 1]:
		var tip := Vector3(0, cy + s * H * 0.5 * tail, -L * (0.36 + 0.2 * tail))
		limb(body, root, tip, H * 0.12, H * 0.06 * tail, H * 0.04, 3, side, bt, b2, Vector3(0, 1, 0), s_second, true, true, 0.08)
	if fins > 0:
		var dor := rig.of("dorsal")
		var d0 := Vector3(0, cy + H * 0.4, L * 0.08)
		var d1 := Vector3(0, cy + H * (0.45 + 0.35 * fins), -L * 0.12)
		limb(body, d0, d1, L * 0.1, L * 0.02, L * 0.03, 3, side, dor, b1, Vector3(0, 1, 0), s_second, true, true, 0.08)
		for s in 2:
			var S: String = SIDES[s]
			var sg := 1.0 if s == 0 else -1.0
			var f0 := rig.place(S + "Fin")
			var f1 := add(f0, unit(Vector3(sg, -0.4, -0.8)), H * 0.4 * fins)
			limb(body, f0, f1, H * 0.1, H * 0.04, 0, 3, 5 if low else 8, rig.of(S + "Fin"), b0, Vector3(0, 1, 0), s_second, true, true, 0.1)
	var swim := func(t: float, p: Pose) -> void:
		p.put("body", 0, 4 * tsin(t), 0)
		p.put("body1", 0, 8 * tsin(t - 0.15), 0)
		p.put("body2", 0, 14 * tsin(t - 0.3), 0)
		p.put("tail", 0, 24 * tsin(t - 0.45), 0)
		p.put("leftFin", 0, 0, 20 * tsin(t * 2))
		p.put("rightFin", 0, 0, -20 * tsin(t * 2))
		p.put("dorsal", 0, 0, 5 * tsin(t - 0.2))
	var idle := func(t: float, p: Pose) -> void:
		swim.call(t * 0.25, p)
		p.put("leftFin", 0, 0, 15 * tsin(t * 3))
		p.put("rightFin", 0, 0, -15 * tsin(t * 3))
	var made := finish(body, [["swim", swim], ["idle", idle]], [0.8, 3.0], [true, true])
	made.flat = low
	(made.rig as Figure).paces = {"swim": L * 1.2 / 0.8}
	return made


# ---------------------------------------------------------------------------------------------- a person (Human3D)

const HUMAN_MOTIONS := ["idle", "walk", "run", "jump", "sit", "wave", "point", "pickup", "fall", "swim", "dance", "swing"]
const HAND_POSES := ["open", "relaxed", "grip", "point", "peace", "thumbsup"]


## figure/human (Human3D.human): one generator with a fixed skeleton (VRM humanoid bone names, fingers 5 × 3 a hand) and a body
## whose vertex count depends only on its style, so every shape of body takes the same motions, hand poses and expressions.
## Clothes are the body's own surface in the clothes' colour and a little thicker; a skirt or a dress adds its hem. Hair is the
## top of the head in the hair's colour, with the style's own pieces; hats and glasses follow the head.
static func human(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var H := r.number("height")
	var heads := r.number("heads")
	var f := clampf((heads - 2) / 6.0, 0, 1) # 0: two heads tall (chibi), 1: eight
	var build := r.number("build")
	var g := 0.75 + 0.6 * build
	var mus := 0.92 + 0.2 * r.number("muscle")
	var low := r.text("style") == "lowpoly"
	var side := 8 if low else 14
	var head_sides := 10 if low else 18
	var finger_sides := 4 if low else 6
	var hd := H / heads
	var hip_y := H * (0.27 + 0.21 * f) * (0.9 + 0.2 * r.number("legs"))
	var chin_y := H - hd
	var neck_base := chin_y - hd * (0.12 + 0.25 * r.number("neck")) * (0.55 + 0.45 * f)
	var sh_y := neck_base - 0.012 * H
	var T := sh_y - hip_y
	var sw := H * (0.085 + 0.045 * r.number("shoulders")) * (0.8 + 0.2 * f) * (0.9 + 0.15 * build)
	if f < 0.5:
		sw = maxf(sw, hd * 0.42) # (a big head: shoulders at least about as wide)
	var hw := H * (0.07 + 0.035 * r.number("hips")) * sqrt(0.75 + 0.6 * build)
	var ankle_y := 0.045 * H
	var knee_y := (hip_y + ankle_y) / 2
	var ua := H * 0.165 * (0.7 + 0.3 * f)
	var la := H * 0.145 * (0.7 + 0.3 * f)
	var hand_l := H * 0.105 * (0.85 + 0.3 * r.number("hands")) * (0.75 + 0.25 * f)
	var foot_l := 0.15 * H * (0.8 + 0.2 * f)

	# ---- the skeleton
	var rig := Rig.new()
	rig.bone("hips", "", 0, hip_y, 0)
	rig.bone("spine", "hips", 0, hip_y + 0.25 * T, 0)
	rig.bone("chest", "spine", 0, hip_y + 0.55 * T, 0)
	rig.bone("upperChest", "chest", 0, hip_y + 0.8 * T, 0)
	rig.bone("neck", "upperChest", 0, neck_base, 0)
	rig.bone("head", "neck", 0, chin_y + 0.08 * hd, 0.01 * hd)
	var cy := chin_y + 0.5 * hd
	var cz := 0.02 * hd
	var head_rx := 0.41 * hd
	var head_rz := 0.45 * hd
	var eye_y := cy - 0.03 * hd
	var eye_x := 0.17 * hd * (1 + 0.15 * (1 - f))
	var age := r.number("age")
	var er := 0.072 * hd * (0.7 + 0.6 * r.number("eyes")) * (1 + 0.45 * (1 - f)) * (1 + 0.35 * maxf(0, 1 - 2 * age))
	for s in 2:
		var sg := 1.0 if s == 0 else -1.0
		var L: String = SIDES[s]
		rig.bone(L + "Eye", "head", sg * eye_x, eye_y, cz + surface_z(head_rz, eye_x, head_rx, eye_y - cy, 0.5 * hd) - er * 0.45)
		var dir := Vector3(sg * sin(deg_to_rad(7.0)), -cos(deg_to_rad(7.0)), 0)
		var shoulder := Vector3(sg * sw, sh_y - 0.01 * H, 0)
		rig.bone(L + "Shoulder", "upperChest", sg * sw * 0.25, sh_y, 0)
		rig.bone(L + "UpperArm", L + "Shoulder", shoulder.x, shoulder.y, shoulder.z)
		var elbow := add(shoulder, dir, ua)
		rig.bone(L + "LowerArm", L + "UpperArm", elbow.x, elbow.y, elbow.z)
		var wrist := add(elbow, dir, la)
		rig.bone(L + "Hand", L + "LowerArm", wrist.x, wrist.y, wrist.z)
		var pw := hand_l * 0.42
		var knuckles := add(wrist, dir, hand_l * 0.5)
		var fingers := ["Index", "Middle", "Ring", "Little"]
		var spread := [0.36, 0.12, -0.12, -0.34]
		var lens := [0.42, 0.47, 0.44, 0.34]
		var segs := ["Proximal", "Intermediate", "Distal"]
		var part := [0.0, 0.45, 0.75]
		for i in 4:
			var base := Vector3(knuckles.x, knuckles.y, knuckles.z + spread[i] * pw)
			var l: float = lens[i] * hand_l
			var parent := L + "Hand"
			for k in 3:
				var p := add(base, dir, l * part[k])
				rig.bone(L + fingers[i] + segs[k], parent, p.x, p.y, p.z)
				parent = L + fingers[i] + segs[k]
		# the thumb: from near the wrist toward the front and down
		var tdir := unit(Vector3(dir.x * 0.6 - sg * 0.15, dir.y * 0.6, 0.75))
		var t0 := Vector3(wrist.x - sg * 0.12 * pw, wrist.y - hand_l * 0.1, wrist.z + 0.3 * pw)
		var tl := hand_l * 0.45
		rig.bone(L + "ThumbMetacarpal", L + "Hand", t0.x, t0.y, t0.z)
		var t1 := add(t0, tdir, tl * 0.38)
		var t2 := add(t0, tdir, tl * 0.7)
		rig.bone(L + "ThumbProximal", L + "ThumbMetacarpal", t1.x, t1.y, t1.z)
		rig.bone(L + "ThumbDistal", L + "ThumbProximal", t2.x, t2.y, t2.z)
		# the leg
		var lx := sg * hw * 0.55
		rig.bone(L + "UpperLeg", "hips", lx, hip_y - 0.02 * H, 0)
		rig.bone(L + "LowerLeg", L + "UpperLeg", lx, knee_y, 0.005 * H)
		rig.bone(L + "Foot", L + "LowerLeg", lx, ankle_y, -0.005 * H)
		rig.bone(L + "Toes", L + "Foot", lx, 0.015 * H, foot_l * 0.62)

	# ---- materials (slot 1: the skin)
	var body := Body.new(rig, look("skin", r.colour("skin")))
	var top := r.text("top")
	var bottom := r.text("bottom")
	var shoes := r.text("shoes")
	var hair := r.text("hair")
	# (made for version 2: the nearest version 1 has)
	top = {"sailor": "longsleeve", "hoodie": "longsleeve", "blazer": "jacket"}.get(top, top)
	hair = {"twintails": "ponytail", "bob": "short"}.get(hair, hair)
	var dress := bottom == "dress"
	var s_skin := 0
	var s_top := s_skin if top == "none" else body.slot(look("cloth" if top == "jacket" else "fabric", r.colour("topcolor")))
	var s_bottom := s_skin if bottom == "none" else body.slot(look("fabric", r.colour("bottomcolor")))
	if dress:
		s_top = s_bottom
	var s_shoe := s_skin if shoes == "none" else body.slot(look("leather", r.colour("shoecolor")))
	var s_hair := s_skin if hair == "none" else body.slot(look("hair", grey(r.colour("haircolor"), maxf(0, (age - 0.6) / 0.4))))
	var cloth := 0.006 * H
	var coat := 0.014 * H if top == "jacket" else cloth

	# ---- the torso: rings from the crotch to the top of the shoulders
	var hips := rig.of("hips")
	var spine := rig.of("spine")
	var chest := rig.of("chest")
	var upper := rig.of("upperChest")
	var neck := rig.of("neck")
	var head := rig.of("head")
	var waist_w := hw * 0.86 * (0.85 + 0.3 * build)
	var chest_w := sw * 0.74 * (0.92 + 0.16 * r.number("chest"))
	var top_on := top != "none"
	var bottom_on := bottom != "none"
	var low_by_bottom := bottom == "trousers" or bottom == "shorts" or bottom == "skirt"
	var torso := [ # y, rx, rz, bone a, bone b, k, covered by: 0 bottom, 1 top
		[hip_y - 0.075 * H, hw * 0.62, hw * 0.5, hips, hips, 0.0, 0],
		[hip_y, hw * 1.03, hw * 0.74, hips, hips, 0.0, 0],
		[hip_y + 0.22 * T, waist_w, waist_w * 0.74, hips, spine, 0.5, 0 if low_by_bottom else 1],
		[hip_y + 0.45 * T, (waist_w + chest_w) / 2, (waist_w + chest_w) / 2 * 0.7, spine, chest, 0.5, 1],
		[hip_y + 0.65 * T, chest_w, chest_w * (0.6 + 0.22 * r.number("chest")), chest, chest, 0.0, 1],
		[hip_y + 0.86 * T, sw * 0.86, sw * 0.5, chest, upper, 0.6, 1],
		[sh_y + 0.015 * H, sw * 0.62, sw * 0.34, upper, upper, 0.0, 1],
		[sh_y + 0.035 * H, sw * 0.3, sw * 0.24, upper, neck, 0.3, 1]]
	var rs := []
	for t in torso:
		var by_top: bool = t[6] == 1
		var slot: int = (s_top if top_on else (s_bottom if dress else s_skin)) if by_top else (s_bottom if bottom_on else s_skin)
		var extra := 0.0 if slot == s_skin else (coat if by_top else cloth)
		rs.append(Ring.new(Vector3(0, t[0], 0), Vector3(1, 0, 0), Vector3(0, 0, 1), t[1] + extra, t[2] + extra, t[3], t[4], t[5], slot))
	loft(body, rs, side, true, true)
	# the neck
	limb(body, Vector3(0, sh_y - 0.01 * H, 0), Vector3(0, chin_y + 0.1 * hd, 0.02 * hd), hd * 0.15 * pow(g, 0.3), hd * 0.14, 0, 4, side,
		neck, upper, Vector3(0, 0, 1), s_skin, false, false, 1.05)

	# ---- the head, hair painted on it
	_head(body, hd, cy, cz, head_rx, head_rz, head_sides, head, neck, s_skin, s_hair, hair)
	_face(body, r, hd, cy, cz, head_rx, head_rz, eye_x, eye_y, er, head, s_hair, low)
	_hair_pieces(body, r, hd, cy, cz, head_rx, head_rz, head, upper, s_hair, hair, low)
	_hats(body, r, hd, cy, cz, head_rx, head_rz, head, low)

	# ---- arms and hands
	for s in 2:
		var L: String = SIDES[s]
		var sg := 1.0 if s == 0 else -1.0
		var sh := rig.of(L + "UpperArm")
		var el := rig.of(L + "LowerArm")
		var a0 := rig.place(L + "UpperArm")
		var a1 := rig.place(L + "LowerArm")
		var a2 := rig.place(L + "Hand")
		var ru := 0.029 * H * g * mus * (0.8 + 0.3 * (1 - f))
		var rl := 0.023 * H * g * (0.8 + 0.3 * (1 - f))
		var rw := 0.017 * H * (0.85 + 0.25 * build) * (0.8 + 0.3 * (1 - f))
		var sleeve_up := top_on and not dress
		var sleeve_low := sleeve_up and top != "tshirt"
		var start := add(a0, Vector3(-sg, 0.5, 0), ru * 0.9)
		var upper_slot := func(i: int) -> int: return s_top if sleeve_up and (sleeve_low or i < 3) else s_skin
		limb(body, start, a1, ru * 0.95 + (coat if sleeve_up else 0.0), rl + (coat if sleeve_low else 0.0), ru * 0.15 * mus, 5, side, sh,
			rig.of(L + "Shoulder"), Vector3(0, 0, 1), upper_slot, true, false, 1)
		limb(body, a1, a2, rl + (coat if sleeve_low else 0.0), rw + (coat * 0.6 if sleeve_low else 0.0), rl * 0.12, 5, side, el, sh,
			Vector3(0, 0, 1), s_top if sleeve_low else s_skin, false, false, 0.85)
		_hand(body, rig, L, hand_l, finger_sides, low)

	# ---- legs and feet
	var long_legs := bottom == "trousers"
	var short_legs := bottom == "shorts"
	var boots := shoes == "boots"
	for s in 2:
		var L: String = SIDES[s]
		var ul := rig.of(L + "UpperLeg")
		var ll := rig.of(L + "LowerLeg")
		var ft := rig.of(L + "Foot")
		var toes := rig.of(L + "Toes")
		var h0 := rig.place(L + "UpperLeg")
		var k0 := rig.place(L + "LowerLeg")
		var f0 := rig.place(L + "Foot")
		var rt := 0.053 * H * g * (0.82 + 0.18 * f)
		var rk := 0.032 * H * g * (0.85 + 0.15 * f)
		var ra := 0.021 * H * (0.85 + 0.25 * build)
		var hip_top := Vector3(h0.x, h0.y + 0.05 * H, h0.z)
		var thigh_slot := func(i: int) -> int: return s_bottom if long_legs or short_legs and i < 4 else s_skin
		limb(body, hip_top, k0, rt + (cloth if long_legs or short_legs else 0.0), rk + (cloth if long_legs else 0.0), rt * 0.12 * mus, 6, side,
			ul, hips, Vector3(0, 0, 1), thigh_slot, false, false, 1)
		var shin_slot := func(i: int) -> int: return s_shoe if boots and i >= 3 else (s_bottom if long_legs else s_skin)
		limb(body, k0, f0, rk + (cloth if long_legs else 0.0) + (cloth * 0.5 if boots else 0.0),
			ra + (cloth if long_legs else 0.0) + (cloth * 1.5 if boots else 0.0), rk * 0.3 * mus, 6, side, ll, ul, Vector3(0, 0, 1), shin_slot,
			false, false, 1)
		_foot(body, f0, foot_l, H, ft, toes, side, s_skin if shoes == "none" else s_shoe, 0.0 if shoes == "none" else cloth * 0.8)
	if bottom == "skirt" or dress:
		_skirt(body, rig, hip_y, T, hw, knee_y, s_bottom, side)
	if r.flag("glasses"):
		_glasses(body, hd, eye_x, eye_y, er, cz, head_rx, head_rz, cy, head)

	# ---- an old body's stoop: the back bent forward above the waist, the head and arms with it
	if age > 0.55:
		_stoop(body, rig, hip_y + 0.4 * T, H, 0.075 * H * (age - 0.55) / 0.45, sh_y)

	# ---- motions
	var mo := HumanMotions.new(rig, H, hip_y, knee_y, ankle_y)
	var motions := []
	var lengths := []
	var loops := []
	for nm in HUMAN_MOTIONS:
		motions.append([nm, mo.motion(nm)])
		lengths.append(mo.length(nm))
		loops.append(mo.loops(nm))
	var made := finish(body, motions, lengths, loops)
	(made.rig as Figure).hand_poses = PackedStringArray(HAND_POSES)
	# where a held thing goes: in the grip of the hand, its +Y forward (a sword's blade, a torch's flame)
	for s in 2:
		var L: String = SIDES[s]
		var dir := unit(rig.place(L + "MiddleProximal") - rig.place(L + "Hand"))
		var grip := dir * (hand_l * 0.62) + Vector3(-1.0 if s == 0 else 1.0, 0, 0) * (hand_l * 0.42 * 0.55)
		grip.z -= 0.08 * (H / 1.7)
		(made.rig as Figure).sockets[L + "Hand"] = Transform3D(Basis(HZPresets3D.qaa(1, 0, 0, 90)), grip)
	# how fast the walk and the run carry the figure (play animation "walk speed 1.4")
	(made.rig as Figure).paces = {"walk": 4 * (hip_y - ankle_y) * sin(deg_to_rad(26)) / mo.length("walk"),
		"run": 4 * (hip_y - ankle_y) * sin(deg_to_rad(42)) * 1.3 / mo.length("run")}
	made.flat = low
	return made


## A colour toward grey by k (0 to 1): an old person's hair
static func grey(rgb: int, k: float) -> int:
	k = clampf(k, 0, 1)
	var r := (rgb >> 16) & 255
	var g := (rgb >> 8) & 255
	var b := rgb & 255
	return HZPresets3D.jround(r + (205 - r) * k) << 16 | HZPresets3D.jround(g + (205 - g) * k) << 8 | HZPresets3D.jround(b + (208 - b) * k)


## Bends the back forward: everything above y0 goes forward by up to amount at the top; arms and hands as their shoulders
static func _stoop(body: Body, rig: Rig, y0: float, top: float, amount: float, shoulder_y: float) -> void:
	var at := func(y: float) -> float: return 0.0 if y <= y0 else amount * pow((y - y0) / (top - y0), 1.6)
	var arm: float = at.call(shoulder_y)
	var is_arm := []
	for i in rig.size():
		var n := rig.names[i]
		is_arm.append(n.contains("Arm") or n.contains("Hand") or n.contains("Thumb") or n.contains("Index") or n.contains("Middle")
			or n.contains("Ring") or n.contains("Little"))
	for v in body.mark():
		var p := body.pos(v)
		var dz: float = arm if is_arm[body.bone_of(v)] else at.call(p.y)
		if dz != 0:
			body.b.set_position(v, Vector3(p.x, p.y, p.z + dz))
	for i in rig.size():
		var p := rig.at[i]
		p.z += arm if is_arm[i] else float(at.call(p.y))
		rig.at[i] = p


## How far in front of the head's middle its surface is at a height and a width (an ellipsoid)
static func surface_z(rz: float, x: float, rx: float, dy: float, ry: float) -> float:
	var q := 1 - (x * x) / (rx * rx) - (dy * dy) / (ry * ry)
	return rz * sqrt(maxf(0.05, q))


## The head: an egg narrowing to the chin, the hair painted on its top (and back) above the hairline
static func _head(body: Body, hd: float, cy: float, cz: float, rx: float, rz: float, sides: int, head: int, neck: int, s_skin: int,
		s_hair: int, hair: String) -> void:
	var b := body.b
	var rings := 12
	var has_hair := hair != "none"
	var long_back := hair == "long" or hair == "ponytail" or hair == "bun"
	var vi := []
	var is_hair := []
	for k in rings + 1:
		var a := PI * k / rings # 0 at the chin, π at the top
		var s := sin(a)
		var y0 := cy - cos(a) * 0.5 * hd
		var jaw := 0.78 + 0.22 * (a / (PI / 2)) if a < PI / 2 else 1.0 # narrower below
		var row := PackedInt32Array()
		var hrow := []
		for i in sides + 1:
			var t := PI * 2 * i / sides # 0 at the front
			var y := y0
			var sx := sin(t)
			var cz2 := cos(t)
			var x := sx * rx * s * jaw
			var z := cz + cz2 * rz * s * (1.0 if cz2 > 0 else 0.95) + ((PI / 2 - a) * 0.04 * hd if a < PI / 2 and cz2 > 0 else 0.0)
			var nx := sx * s / rx
			var ny := -cos(a) / (0.5 * hd)
			var nz := cz2 * s / rz
			var l := sqrt(nx * nx + ny * ny + nz * nz)
			nx /= l
			ny /= l
			nz /= l
			# the hairline: high at the front, low at the back
			var line := cy + 0.24 * hd * cz2 + 0.06 * hd * (1 - cz2) if cz2 > 0 else cy + 0.06 * hd + (-0.48 if long_back else -0.32) * hd * (-cz2)
			var h := has_hair and y >= line - 1e-4
			if h:
				var push := 1.045
				x *= push
				z = cz + (z - cz) * push
				y = cy + (y - cy) * 1.03
			hrow.append(h)
			var v := b.vertex(x, y, z, nx, ny, nz, float(i) / sides, float(k) / rings)
			row.append(v)
			body.bones(v, head, neck if k < 2 else head, 0.4 if k < 2 else 0.0)
		vi.append(row)
		is_hair.append(hrow)
	for k in rings:
		for i in sides:
			var corners := int(is_hair[k][i]) + int(is_hair[k][i + 1]) + int(is_hair[k + 1][i]) + int(is_hair[k + 1][i + 1])
			b.slot = s_hair if corners >= 2 else s_skin
			var p := b.position(vi[k][i])
			b.quadf(vi[k][i], vi[k][i + 1], vi[k + 1][i + 1], vi[k + 1][i], p.x, p.y - cy, p.z - cz)


## Eyes (white, iris, pupil), brows, nose, mouth and ears; the morph targets of the expressions
static func _face(body: Body, r: HZPresets3D.Recipe, hd: float, cy: float, cz: float, rx: float, rz: float, eye_x: float, eye_y: float,
		er: float, head: int, s_hair: int, low: bool) -> void:
	var b := body.b
	var s_white := body.slot("figure/eye")
	var s_iris := body.slot(look("plain", r.colour("eyecolor")))
	var s_pupil := body.slot("figure/pupil")
	var s_mouth := body.slot("figure/mouth")
	var seg := 8 if low else 14
	for s in [-1.0, 1.0]:
		var x: float = s * eye_x
		var z := cz + surface_z(rz, eye_x, rx, eye_y - cy, 0.5 * hd) - er * 0.45
		var m0 := body.mark()
		b.slot = s_white
		b.add(_sph(er, seg, seg / 2), Vector3(x, eye_y, z), Quaternion.IDENTITY, Vector3(1, 1, 0.6))
		b.slot = s_iris
		b.add(_sph(er * 0.62, seg, seg / 2), Vector3(x, eye_y - er * 0.05, z + er * 0.42), Quaternion.IDENTITY, Vector3(1, 1.05, 0.35))
		b.slot = s_pupil
		b.add(_sph(er * 0.3, seg, seg / 2), Vector3(x, eye_y - er * 0.05, z + er * 0.55), Quaternion.IDENTITY, Vector3(1, 1.05, 0.3))
		body.bind(m0, head, head, 0)
		for v in range(m0, body.mark()):
			var p := body.pos(v)
			body.morph("blink", v, Vector3(0, (eye_y - p.y) * 0.88, -0.15 * (p.z - z)))
			body.morph("surprised", v, Vector3((p.x - x) * 0.18, (p.y - eye_y) * 0.22, 0))
			body.morph("smile", v, Vector3(0, (eye_y - p.y) * 0.35 + (er * 0.15 if p.y < eye_y else 0.0), 0))
			body.morph("angry", v, Vector3(0, -(p.y - eye_y) * 0.35 if p.y > eye_y else 0.0, 0))
		# the brow
		var m1 := body.mark()
		var by := eye_y + er * 1.55
		var bz := cz + surface_z(rz, eye_x, rx, by - cy, 0.5 * hd) + 0.002 * hd
		b.slot = s_hair
		b.add(HZPresets3D.prim_box(er * 0.95, er * 0.16, er * 0.12), Vector3(x, by, bz), HZPresets3D.qaa(0, 0, 1, s * -6), Vector3.ONE)
		body.bind(m1, head, head, 0)
		for v in range(m1, body.mark()):
			var p := body.pos(v)
			var inner: float = (p.x - x) * -s / er # 1 at the inner end
			body.morph("angry", v, Vector3(0, -er * 0.35 * maxf(0, inner), 0))
			body.morph("surprised", v, Vector3(0, er * 0.55, 0))
			body.morph("smile", v, Vector3(0, er * 0.12, 0))
	# the nose
	var m2 := body.mark()
	var ny := cy - 0.14 * hd
	var nz := cz + surface_z(rz, 0, rx, ny - cy, 0.5 * hd)
	b.slot = 0
	b.add(HZPresets3D.cone(0.05 * hd, 0.012 * hd, 0.07 * hd, 5 if low else 8), Vector3(0, ny, nz + 0.02 * hd), HZPresets3D.qaa(1, 0, 0, 80),
		Vector3(0.8, 1, 0.7))
	body.bind(m2, head, head, 0)
	# the mouth: a flat dark lens that opens, smiles and frowns
	var m3 := body.mark()
	var my := cy - 0.29 * hd
	var mw := 0.11 * hd
	var mz := cz + surface_z(rz, 0, rx, my - cy, 0.5 * hd) - 0.004 * hd
	b.slot = s_mouth
	b.add(_sph(1, 10 if low else 16, 8), Vector3(0, my, mz), Quaternion.IDENTITY, Vector3(mw, 0.018 * hd, 0.02 * hd))
	body.bind(m3, head, head, 0)
	for v in range(m3, body.mark()):
		var p := body.pos(v)
		var ax := p.x / mw
		var below := 1.0 if p.y < my else 0.0
		body.morph("open", v, Vector3(0, -0.06 * hd * below, 0))
		body.morph("smile", v, Vector3(ax * 0.012 * hd, 0.03 * hd * ax * ax - 0.008 * hd * below, 0))
		body.morph("angry", v, Vector3(0, -0.018 * hd * ax * ax, 0))
		body.morph("surprised", v, Vector3(-ax * 0.03 * hd, -0.045 * hd * below + 0.01 * hd * (1 - below), 0))
	# the ears
	var m4 := body.mark()
	b.slot = 0
	for s in [-1.0, 1.0]:
		b.add(_sph(0.1 * hd, 6 if low else 10, 6), Vector3(s * rx * 0.96, cy - 0.04 * hd, cz - 0.02 * hd), Quaternion.IDENTITY, Vector3(0.35, 1, 0.6))
	body.bind(m4, head, head, 0)


## The hair styles' own pieces (the cap is the head's painted top)
static func _hair_pieces(body: Body, r: HZPresets3D.Recipe, hd: float, cy: float, cz: float, rx: float, rz: float, head: int, upper: int,
		s_hair: int, hair: String, low: bool) -> void:
	var b := body.b
	b.slot = s_hair
	var seg := 8 if low else 14
	match hair:
		"long": # a curtain down the back to the shoulders
			var m := body.mark()
			var rs := []
			var top := cy + 0.1 * hd
			var bottom := cy - 0.95 * hd
			for i in 5:
				var t := i / 4.0
				var y := top + (bottom - top) * t
				rs.append(Ring.new(Vector3(0, y, cz - rz * 0.55 - t * 0.05 * hd), Vector3(1, 0, 0), Vector3(0, 0, 1), rx * (1.05 - 0.1 * t), rz * 0.42,
					head, upper, t * 0.6, s_hair))
			loft(body, rs, seg, true, true)
			body.bind(m, head, upper, 0) # (re-weighted below: the lower part follows the back)
			for v in range(m, body.mark()):
				var p := body.pos(v)
				var t := clampf((top - p.y) / (top - bottom), 0, 1)
				body.bones(v, head, upper, t * 0.7)
		"ponytail":
			var m := body.mark()
			limb(body, Vector3(0, cy + 0.15 * hd, cz - rz * 1.02), Vector3(0, cy - 0.75 * hd, cz - rz * 1.25), 0.11 * hd, 0.03 * hd, 0.03 * hd, 6, seg,
				head, head, Vector3(1, 0, 0), s_hair, true, true, 1)
			for v in range(m, body.mark()):
				var p := body.pos(v)
				var t := clampf((cy + 0.15 * hd - p.y) / (0.9 * hd), 0, 1)
				body.bones(v, head, upper, t * 0.5)
		"bun":
			var m := body.mark()
			b.add(_sph(0.2 * hd, seg, seg / 2), Vector3(0, cy + 0.42 * hd, cz - rz * 0.55), Quaternion.IDENTITY, Vector3(1, 0.9, 1))
			body.bind(m, head, head, 0)
		"spiky":
			var m := body.mark()
			var rng := HZPresets3D.Rng.new(r.seed)
			for i in 12:
				var a := PI * 2 * i / 12
				var el := 0.35 + 0.45 * rng.next_float()
				var d := Vector3(sin(a) * cos(el), sin(el), cos(a) * cos(el) * (0.5 if cos(a) > 0 else 1.0))
				var at := Vector3(d.x * rx, cy + d.y * 0.5 * hd, cz + d.z * rz)
				b.add(HZPresets3D.cone(0.09 * hd, 0, 0.32 * hd, 4 if low else 6), add(at, d, 0.1 * hd), HZPresets3D.from_y(d.x, d.y, d.z), Vector3.ONE)
			body.bind(m, head, head, 0)


static func _hats(body: Body, r: HZPresets3D.Recipe, hd: float, cy: float, cz: float, rx: float, rz: float, head: int, low: bool) -> void:
	var hat := r.text("hat")
	if hat == "none":
		return
	var b := body.b
	b.slot = body.slot(look("cloth", r.colour("hatcolor")))
	var m := body.mark()
	var seg := 10 if low else 20
	var top := cy + 0.5 * hd
	match hat:
		"cap":
			b.add(HZPresets3D.hemisphere(1, seg), Vector3(0, cy + 0.28 * hd, cz), Quaternion.IDENTITY, Vector3(rx * 1.12, 0.5 * hd, rz * 1.1))
			b.add(HZPresets3D.prim_cylinder(1, 0.5, seg), Vector3(0, cy + 0.16 * hd, cz + rz * 0.95), Quaternion.IDENTITY,
				Vector3(rx * 0.85, 0.02 * hd, rz * 0.55))
		"brim":
			b.add(HZPresets3D.prim_cylinder(1, 0.5, seg), Vector3(0, top + 0.02 * hd, cz), Quaternion.IDENTITY, Vector3(rx * 0.95, 0.4 * hd, rz * 0.95))
			b.add(HZPresets3D.prim_cylinder(1, 0.5, seg), Vector3(0, cy + 0.2 * hd, cz), Quaternion.IDENTITY, Vector3(rx * 1.9, 0.02 * hd, rz * 1.9))
		_: # beanie
			b.add(HZPresets3D.hemisphere(1, seg), Vector3(0, cy + 0.32 * hd, cz), Quaternion.IDENTITY, Vector3(rx * 1.1, 0.56 * hd, rz * 1.08))
	body.bind(m, head, head, 0)


static func _glasses(body: Body, hd: float, eye_x: float, eye_y: float, er: float, cz: float, rx: float, rz: float, cy: float, head: int) -> void:
	var b := body.b
	b.slot = body.slot("plastic/black")
	var m := body.mark()
	var z := cz + surface_z(rz, eye_x, rx, eye_y - cy, 0.5 * hd) + er * 0.55
	var turn := HZPresets3D.qaa(1, 0, 0, 90)
	for s in [-1.0, 1.0]:
		b.add(HZPresets3D.torus(er * 1.15, er * 0.16, 20, 6), Vector3(s * eye_x, eye_y, z), turn, Vector3.ONE)
	b.add(HZPresets3D.prim_box(eye_x - er * 1.15, er * 0.08, er * 0.08), Vector3(0, eye_y + er * 0.2, z), Quaternion.IDENTITY, Vector3.ONE)
	for s in [-1.0, 1.0]:
		b.add(HZPresets3D.prim_box(er * 0.06, er * 0.08, rz * 0.45), Vector3(s * (eye_x + er * 1.2), eye_y + er * 0.2, z - rz * 0.45),
			Quaternion.IDENTITY, Vector3.ONE)
	body.bind(m, head, head, 0)


## A hand: the palm and five fingers of three bones each
static func _hand(body: Body, rig: Rig, L: String, hand_l: float, sides: int, low: bool) -> void:
	var wrist := rig.place(L + "Hand")
	var dir := unit(rig.place(L + "MiddleProximal") - wrist)
	var pw := hand_l * 0.42
	var palm_end := add(wrist, dir, hand_l * 0.5)
	limb(body, wrist, palm_end, pw * 0.42, pw * 0.5, 0, 3, 6 if low else 8, rig.of(L + "Hand"), rig.of(L + "LowerArm"), Vector3(0, 0, 1), 0,
		true, true, 0.45)
	var fingers := ["Index", "Middle", "Ring", "Little", "Thumb"]
	var width := [0.11, 0.115, 0.11, 0.095, 0.13]
	for i in 5:
		var seg: Array = ["ThumbMetacarpal", "ThumbProximal", "ThumbDistal"] if i == 4 \
			else [fingers[i] + "Proximal", fingers[i] + "Intermediate", fingers[i] + "Distal"]
		var r0: float = width[i] * pw * 1.6
		for k in 3:
			var a := rig.place(L + seg[k])
			var c: Vector3
			if k < 2:
				c = rig.place(L + seg[k + 1])
			else:
				var prev := rig.place(L + seg[1])
				c = add(a, unit(a - prev), (a - prev).length() * 0.85)
			var bone := rig.of(L + seg[k])
			var parent := rig.of(L + "Hand") if k == 0 else rig.of(L + seg[k - 1])
			limb(body, a, c, r0 * (1 - 0.12 * k), r0 * (1 - 0.12 * (k + 1)), 0, 2, sides, bone, parent, Vector3(0, 0, 1), 0, k == 0, k == 2, 1)


## A foot from the heel to the toes, the toes' own bone at the front; in its shoe's slot
static func _foot(body: Body, ankle: Vector3, foot_l: float, H: float, foot: int, toes: int, sides: int, slot: int, extra: float) -> void:
	var x := ankle.x
	var at := [ # z, y, rx (across), ry (up), bone weight toward the toes
		[-0.035 * H, 0.035 * H, 0.028 * H, 0.03 * H, 0.0],
		[0.0, 0.032 * H, 0.034 * H, 0.032 * H, 0.0],
		[foot_l * 0.35, 0.022 * H, 0.036 * H, 0.022 * H, 0.15],
		[foot_l * 0.62, 0.015 * H, 0.035 * H, 0.015 * H, 0.6],
		[foot_l * 0.85, 0.012 * H, 0.028 * H, 0.011 * H, 1.0]]
	var rs := []
	for a in at:
		rs.append(Ring.new(Vector3(x, a[1], a[0]), Vector3(1, 0, 0), Vector3(0, 1, 0), a[2] + extra, a[3] + extra, foot, toes, a[4], slot))
	loft(body, rs, sides, true, true)


## A skirt's hem: a cone from the waist toward the knees, each vertex following its side's thigh a little
static func _skirt(body: Body, rig: Rig, hip_y: float, T: float, hw: float, knee_y: float, slot: int, sides: int) -> void:
	var b := body.b
	var rings := 5
	var hips := rig.of("hips")
	var left := rig.of("leftUpperLeg")
	var right := rig.of("rightUpperLeg")
	var y0 := hip_y + 0.2 * T
	var y1 := knee_y + (hip_y - knee_y) * 0.15
	var vi := []
	for k in rings:
		var t := float(k) / (rings - 1)
		var y := y0 + (y1 - y0) * t
		var rad := hw * (1.06 + 0.62 * t)
		var row := PackedInt32Array()
		for i in sides + 1:
			var a := PI * 2 * i / sides
			var sx := sin(a)
			var c := cos(a)
			var v := b.vertex(sx * rad, y, c * rad * 0.85, sx, 0.25, c, float(i) / sides, t)
			row.append(v)
			body.bones(v, hips, left if sx >= 0 else right, t * 0.6)
		vi.append(row)
	b.slot = slot
	for k in rings - 1:
		for i in sides:
			var p := b.position(vi[k][i])
			b.quadf(vi[k][i], vi[k][i + 1], vi[k + 1][i + 1], vi[k + 1][i], p.x, 0, p.z)
			b.quadf(vi[k][i], vi[k + 1][i], vi[k + 1][i + 1], vi[k][i + 1], -p.x, 0, -p.z) # (its inside too)


## The person's built-in motions (HumanMotions, 3D-MODELER-SPEC-ja.md §5.2): made from numbers, so they fit every body (the
## steps' length and the hips' height come from the legs). They play on the spot. Turns are degrees about the parent's x
## (forward swings negative for legs and arms; leaning forward and bending knees positive), y and z (raising the left arm
## sideways positive, the right negative).
class HumanMotions:
	var H: float
	var lt: float
	var ls: float
	var rig: Rig
	const GROUND := ["leftFoot", "rightFoot", "leftToes", "rightToes"]

	func _init(r: Rig, height: float, hip_y: float, knee_y: float, ankle_y: float) -> void:
		rig = r
		H = height
		lt = hip_y - knee_y
		ls = knee_y - ankle_y

	func length(n: String) -> float:
		match n:
			"walk":
				return 1.1
			"run":
				return 0.7
			"idle":
				return 3.0
			"jump", "sit", "fall":
				return 1.2
			"wave", "swim":
				return 1.6
			"pickup", "dance":
				return 2.0
			"swing":
				return 0.9
		return 1.0

	func loops(n: String) -> bool:
		return n in ["walk", "run", "idle", "wave", "swim", "dance"]

	func motion(n: String) -> Callable:
		match n:
			"walk":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					HZFigures3D.gait(p, t, 26, 40, 22, 12, 4)
					HZFigures3D.ground(rig, p, GROUND)
			"run":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					HZFigures3D.gait(p, t, 42, 85, 40, 85, 10)
					p.add_turn("spine", 10, 0, 0)
					HZFigures3D.ground(rig, p, GROUND)
					p.hips.y += 0.025 * H * absf(HZFigures3D.tsin(t * 2 + 0.25)) # (both feet off the ground between steps)
			"idle":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var b := HZFigures3D.tsin(t)
					p.put("chest", 1.5 * b, 0, 0)
					p.put("upperChest", 1 * b, 0, 0)
					p.put("leftUpperArm", -2, 0, 2 + 1.5 * b)
					p.put("rightUpperArm", -2, 0, -2 - 1.5 * b)
					p.put("leftLowerArm", -8, 0, 0)
					p.put("rightLowerArm", -8, 0, 0)
					p.put("head", -2 * b, 6 * HZFigures3D.tsin(t * 0.5), 0)
					p.hips.x = 0.004 * H * HZFigures3D.tsin(t * 0.5)
			"jump":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var crouch := 0.0
					if t < 0.25:
						crouch = HZFigures3D.ease(t / 0.25)
					elif t < 0.38:
						crouch = 1 - HZFigures3D.ease((t - 0.25) / 0.13)
					elif t < 0.78:
						crouch = 0
					elif t < 0.88:
						crouch = HZFigures3D.ease((t - 0.78) / 0.1) * 0.8
					else:
						crouch = 0.8 * (1 - HZFigures3D.ease((t - 0.88) / 0.12))
					HZFigures3D.legs(p, -55 * crouch, 95 * crouch)
					p.put("spine", 25 * crouch, 0, 0)
					var up := -crouch if t < 0.25 else HZFigures3D.ease(minf(1, (t - 0.25) / 0.15))
					var arms := 30 * crouch if t < 0.25 else -150 * clampf((t - 0.25) / 0.15, 0, 1) * (1.0 if t < 0.7 else 1 - HZFigures3D.ease((t - 0.7) / 0.3))
					p.put("leftUpperArm", arms, 0, 8)
					p.put("rightUpperArm", arms, 0, -8)
					HZFigures3D.ground(rig, p, GROUND)
					if t > 0.32 and t < 0.8:
						var a := (t - 0.32) / 0.48
						p.hips.y += 0.32 * H * 4 * a * (1 - a)
					if up < 0:
						p.hips.z = 0
			"sit":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var k := HZFigures3D.ease(t / 0.7)
					HZFigures3D.legs(p, -88 * k, 88 * k)
					p.put("spine", -4 * k, 0, 0)
					p.put("leftUpperArm", -30 * k, 0, 4)
					p.put("rightUpperArm", -30 * k, 0, -4)
					p.put("leftLowerArm", -40 * k, 0, 0)
					p.put("rightLowerArm", -40 * k, 0, 0)
					p.hips.y = -lt * k * 0.98 # the seat at the knees' height
					p.hips.z = -0.03 * H * k
			"wave":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					p.put("rightUpperArm", 0, 0, -135)
					p.put("rightLowerArm", 0, 0, -25 + 28 * HZFigures3D.tsin(t * 2))
					p.put("rightHand", 0, 0, 0)
					HZFigures3D.open_hand(p, "right")
					p.put("leftUpperArm", -2, 0, 2)
					p.put("head", 0, -8, 3)
			"point":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var k := HZFigures3D.ease(t / 0.5)
					p.put("rightUpperArm", -82 * k, 0, -6 * k)
					p.put("rightLowerArm", -4 * k, 0, 0)
					p.put("rightHand", 0, 0, 0)
					HZFigures3D.curl(p, "right", k, [0.0, 1.0, 1.0, 1.0], 0.7)
					p.put("head", 0, -10 * k, 0)
			"pickup":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var d := HZFigures3D.ease(t / 0.45) if t < 0.45 else (1.0 if t < 0.55 else 1 - HZFigures3D.ease((t - 0.55) / 0.45))
					HZFigures3D.legs(p, -70 * d, 110 * d)
					p.put("spine", 30 * d, 0, 0)
					p.put("chest", 15 * d, 0, 0)
					p.put("rightUpperArm", -55 * d, 0, -4)
					p.put("rightLowerArm", -10 * d, 0, 0)
					p.put("leftUpperArm", -20 * d, 0, 6)
					var grip := 0.0 if t < 0.45 else HZFigures3D.ease((t - 0.45) / 0.1)
					HZFigures3D.curl(p, "right", grip, [1.0, 1.0, 1.0, 1.0], 1)
					HZFigures3D.ground(rig, p, GROUND)
			"fall":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var k := HZFigures3D.ease(t / 0.75)
					p.put("hips", -84 * k, 0, 0)
					p.put("leftUpperLeg", -12 * k, 0, 0)
					p.put("rightUpperLeg", -4 * k, 0, 0)
					p.put("leftLowerLeg", 20 * k, 0, 0)
					p.put("rightLowerLeg", 8 * k, 0, 0)
					var fl := HZFigures3D.tsin(t * 3) if t < 0.5 else 0.0
					p.put("leftUpperArm", -60 * k, 0, 40 * k + 10 * fl)
					p.put("rightUpperArm", -60 * k, 0, -40 * k - 10 * fl)
					p.put("head", 25 * k, 0, 0)
					var hy := lt + ls + 0.045 * H
					p.hips.y = (0.09 * H - hy) * k
					p.hips.z = -0.25 * H * k
			"swim":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					p.put("hips", 84, 0, 0)
					for s in 2:
						var L: String = HZFigures3D.SIDES[s]
						var sg := 1.0 if s == 0 else -1.0
						var a := fmod(t + s * 0.5, 1.0)
						p.put(L + "UpperArm", -360 * a, 0, sg * 12)
						p.put(L + "LowerArm", -25.0 if a < 0.5 else -5.0, 0, 0)
						p.put(L + "UpperLeg", 14 * HZFigures3D.tsin(t * 3 + s * 0.5), 0, 0)
						p.put(L + "LowerLeg", 10 + 8 * HZFigures3D.tsin(t * 3 + s * 0.5 + 0.25), 0, 0)
						p.put(L + "Foot", 40, 0, 0)
						HZFigures3D.open_hand(p, L)
					p.put("head", -20, 35 * maxf(0, HZFigures3D.tsin(t)), 0)
					p.put("spine", 0, 8 * HZFigures3D.tsin(t), 0)
			"dance":
				return func(t: float, p: Pose) -> void:
					HZFigures3D.relaxed(p)
					var beat := HZFigures3D.tsin(t * 4)
					var bend := 8 + 8 * absf(beat)
					HZFigures3D.legs(p, -bend, bend * 2)
					p.put("spine", 0, 12 * HZFigures3D.tsin(t), 8 * HZFigures3D.tsin(t * 2))
					p.put("leftUpperArm", -30 - 60 * maxf(0, HZFigures3D.tsin(t * 2)), 0, 30)
					p.put("rightUpperArm", -30 - 60 * maxf(0, -HZFigures3D.tsin(t * 2)), 0, -30)
					p.put("leftLowerArm", -70, 0, 0)
					p.put("rightLowerArm", -70, 0, 0)
					p.put("head", 0, 15 * HZFigures3D.tsin(t * 2), -6 * beat)
					HZFigures3D.ground(rig, p, GROUND)
					p.hips.x = 0.03 * H * HZFigures3D.tsin(t * 2)
			"swing":
				return func(t: float, p: Pose) -> void: # a slash with the right hand (a sword in it, held by handPose grip)
					HZFigures3D.relaxed(p)
					var raise := HZFigures3D.ease(t / 0.4) if t < 0.4 else 0.0
					var cut := 0.0 if t < 0.4 else (HZFigures3D.ease((t - 0.4) / 0.2) if t < 0.6 else 1 - HZFigures3D.ease((t - 0.6) / 0.4) * 0.999)
					var back := 1.0 if t < 0.6 else 1 - HZFigures3D.ease((t - 0.6) / 0.4)
					var arm := -150 * raise if t < 0.4 else -150 + 130 * cut
					if t >= 0.6:
						arm = -20 * back + (-2) * (1 - back)
					p.put("rightUpperArm", arm, 0, -15 * (1.0 if t < 0.6 else back))
					p.put("rightLowerArm", -50 * raise if t < 0.4 else -50 + 40 * cut * back - 10 * (1 - back), 0, 0)
					p.put("rightHand", -30 * raise if t < 0.4 else -30 * (1 - cut) + 20 * cut * back, 0, 0)
					p.put("spine", -6 * raise if t < 0.4 else -6 + 20 * cut * back, -15 * raise if t < 0.4 else -15 + 30 * cut * back, 0)
					p.put("leftUpperArm", -15, 0, 10)
					HZFigures3D.legs(p, -10, 15)
					p.put("rightUpperLeg", -25 * (maxf(raise, cut) if t < 0.6 else back), 0, 0)
					p.put("rightLowerLeg", 20 * (maxf(raise, cut) if t < 0.6 else back), 0, 0)
					HZFigures3D.ground(rig, p, GROUND)
		return func(_t: float, p: Pose) -> void: HZFigures3D.relaxed(p)


## Fingers a little curled, arms a little bent: the rest of every motion
static func relaxed(p: Pose) -> void:
	for L in SIDES:
		curl(p, L, 0.22, [0.8, 1.0, 1.1, 1.2], 0.3)
	p.put("leftLowerArm", -6, 0, 0)
	p.put("rightLowerArm", -6, 0, 0)


static func open_hand(p: Pose, L: String) -> void:
	curl(p, L, 0, [1.0, 1.0, 1.0, 1.0], 0)


## The fingers of a hand curled toward the palm (1: a fist), each finger by its own part, the thumb by its own
static func curl(p: Pose, L: String, k: float, each: Array, thumb: float) -> void:
	var sg := -1.0 if L == "left" else 1.0
	for i in 4:
		var f: String = ["Index", "Middle", "Ring", "Little"][i]
		var c: float = k * each[i]
		p.put(L + f + "Proximal", 0, 0, sg * 80 * c)
		p.put(L + f + "Intermediate", 0, 0, sg * 95 * c)
		p.put(L + f + "Distal", 0, 0, sg * 60 * c)
	p.put(L + "ThumbMetacarpal", 0, sg * 30 * thumb, sg * 15 * thumb)
	p.put(L + "ThumbProximal", 0, sg * 25 * thumb, sg * 20 * thumb)
	p.put(L + "ThumbDistal", 0, sg * 30 * thumb, sg * 20 * thumb)


## Both legs: thighs forward by a, knees bent by k, feet kept flat
static func legs(p: Pose, a: float, k: float) -> void:
	for L in SIDES:
		p.put(L + "UpperLeg", a, 0, 0)
		p.put(L + "LowerLeg", k, 0, 0)
		p.put(L + "Foot", -(a + k), 0, 0)


## A walking or running step: thighs swing ±a, the swinging knee bends up to k, arms swing ±arm with elbows bent by elbow
static func gait(p: Pose, t: float, a: float, k: float, arm: float, elbow: float, twist: float) -> void:
	for s in 2:
		var L: String = SIDES[s]
		var ph := t + s * 0.5
		var thigh := -a * tsin(ph)
		var knee := 5 + k * pow(maxf(0, tcos(ph + 0.05)), 1.5)
		p.put(L + "UpperLeg", thigh, 0, 0)
		p.put(L + "LowerLeg", knee, 0, 0)
		var foot := -(thigh + knee) * 0.6 + (-8 * tsin(ph) if tsin(ph) < 0 else 0.0)
		p.put(L + "Foot", foot, 0, 0)
		p.put(L + "UpperArm", arm * tsin(ph), 0, (1.0 if s == 0 else -1.0) * 3)
		p.put(L + "LowerArm", -elbow - elbow * 0.5 * maxf(0, -tsin(ph)), 0, 0)
	p.put("spine", 3, twist * tsin(t), 0)
	p.put("chest", 0, -twist * 1.5 * tsin(t), 0)
	p.put("head", 0, twist * 0.5 * tsin(t), 0)


# ---------------------------------------------------------------------------------------------- hand poses (Scene3DFigures)

## Hand poses by side: "grip" (both), "grip,right", "point,left, open,right" → {"left": pose, "right": pose}; {"bad": word}
## when a word is no pose or side
static func hand_pose(f: Figure, text: String) -> Dictionary:
	var out := {}
	if text.strip_edges() == "":
		return out
	var items := text.replace(",", " ").replace("\t", " ").replace("\n", " ").replace("\r", " ").strip_edges().to_lower().split(" ", false)
	var pose := ""
	var sided := false
	for w in items:
		w = w.strip_edges()
		if w == "":
			continue
		if w == "left" or w == "right" or w == "both":
			if pose == "":
				return {"bad": w}
			if w == "both":
				out["left"] = pose
				out["right"] = pose
			else:
				out[w] = pose
			sided = true
		else:
			if not f.hand_poses.has(w):
				return {"bad": w}
			if pose != "" and not sided:
				out["left"] = pose
				out["right"] = pose
			pose = w
			sided = false
	if pose != "" and not sided:
		out["left"] = pose
		out["right"] = pose
	return out


## Each pose's curl of the four fingers (index to little) and the thumb's
static func curl_of(pose: String) -> Array:
	match pose:
		"open":
			return [0.0, 0.0, 0.0, 0.0, 0.0]
		"grip":
			return [0.95, 1.0, 1.0, 1.02, 0.9]
		"point":
			return [0.0, 1.0, 1.0, 1.0, 0.8]
		"peace":
			return [0.0, 0.0, 1.0, 1.0, 0.8]
		"thumbsup":
			return [1.0, 1.0, 1.0, 1.0, -0.2]
	return [0.18, 0.22, 0.24, 0.26, 0.3] # relaxed
