@tool
class_name HZBuild3D
extends RefCounted
## Buildings, vehicles and things along a path (HyperZebra's Build3D, 3D-MODELER-SPEC-ja.md §4.2, §4.3, §6.1). Buildings and
## vehicles stand on y = 0 with their middle at x = z = 0 and their front toward +Z; a house's walls, doors and windows are parts
## of their own, a vehicle's wheels and propellers are parts that turn with the node's spin (Part.spin_axis). Roads, rails,
## fences, walls and rivers follow their path parameter (points in the model). The code is HyperZebra's, so the same recipe
## makes the same mesh.

const ONE := Vector3.ONE
const NONE := Vector3.ZERO


static func register(makers: Dictionary) -> void:
	makers["building/house"] = house
	makers["building/tower"] = tower
	makers["building/shop"] = shop
	makers["building/block"] = block
	makers["building/castle"] = castle
	makers["building/temple"] = temple
	makers["vehicle/car"] = car
	makers["vehicle/truck"] = truck
	makers["vehicle/bus"] = bus
	makers["vehicle/train"] = train
	makers["vehicle/bicycle"] = bicycle
	makers["vehicle/boat"] = boat
	makers["vehicle/plane"] = plane
	makers["vehicle/helicopter"] = helicopter
	makers["vehicle/rocket"] = rocket
	makers["road/street"] = street
	makers["road/path"] = footpath
	makers["road/rail"] = rail
	makers["road/fence"] = fence
	makers["road/wall"] = wall
	makers["road/river"] = river


static func f32(v: float) -> float:
	return HZPresets3D.f32(v)


static func _v(x: float, y: float, z: float) -> Vector3:
	return Vector3(x, y, z)


static func roof_look(c: String) -> String:
	match c:
		"grey":
			return "roof/slate"
		"brown":
			return "roof/brown"
		"green":
			return "roof/green"
	return "roof/tiles"


# ---------------------------------------------------------------------------------------------- buildings

const SIDES := ["front", "back", "right", "left"]
const SIDE_NAMES := ["Front Wall", "Back Wall", "Right Wall", "Left Wall"]


static func house(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var d := r.number("depth")
	var fh := r.number("floorheight")
	var t := f32(0.25)
	var floors := r.integer("floors")
	var wins := r.integer("windows")
	var walls := HZPresets3D.wall_look(r.text("walls"))
	var m := HZPresets3D.Made.new()
	# each side: length, centre x, z, turn (its outside face toward +Z of the wall: the room presets' walls face in, these out)
	var long := f32(w + f32(t * 2))
	var pl := [[long, 0.0, f32(d / 2), 0.0], [long, 0.0, -f32(d / 2), 180.0], [d, f32(w / 2), 0.0, 90.0], [d, -f32(w / 2), 0.0, -90.0]]
	for fl in floors:
		var y := f32(fl * fh)
		var slab := HZPresets3D.Builder.new()
		slab.uv_metres = 2
		slab.box(0, y + 0.075, 0, w / 2, 0.075, d / 2)
		m.parts.append(HZPresets3D.new_part("floor-" + str(fl + 1), "Floor", fl + 1, "", NONE, NONE, slab.made_mesh(), "wood/planks"))
		for s in 4:
			var len: float = pl[s][0]
			var inner := w if s < 2 else d
			var holes := []
			var door := fl == 0 and s == 0
			var dw := 1.0
			var dh := minf(f32(2.1), f32(fh - f32(0.3)))
			if door:
				holes.append([0.0, f32(0.15), dw, dh])
			var n := wins if s < 2 else maxi(0, wins - 1)
			var ww := minf(f32(1.2), f32(f32(inner / (n + 1)) * f32(0.6)))
			var wh := minf(f32(1.3), f32(fh * f32(0.45)))
			var sill := f32(0.9)
			var xs := []
			for j in n:
				var x := f32(-f32(inner / 2) + f32(f32(inner * f32(j + 0.5)) / n))
				if door and absf(x) < f32(f32(f32(dw / 2) + f32(ww / 2)) + f32(0.2)):
					continue
				xs.append(x)
			for x in xs:
				holes.append([x, sill, ww, wh])
			var wall_key := "wall-%d-%s" % [fl + 1, SIDES[s]]
			m.parts.append(HZPresets3D.new_part(wall_key, SIDE_NAMES[s], fl + 1, "", _v(pl[s][1], y, pl[s][2]), _v(0, pl[s][3], 0),
				HZPresets3D.wall(len, fh, t, holes, true, 1.5), walls))
			if door:
				var frame := "door-front"
				var fk := HZPresets3D.Kit.new()
				fk.block(-dw / 2 - 0.04, 0.15, 0, 0.08, dh, t + 0.06).block(dw / 2 + 0.04, 0.15, 0, 0.08, dh, t + 0.06).block(0, dh + 0.15, 0, dw + 0.16, 0.08, t + 0.06)
				m.parts.append(HZPresets3D.new_part(frame, "Door Frame", 0, wall_key, NONE, NONE, fk.made_mesh(), "wood/dark"))
				var lk := HZPresets3D.Kit.new()
				lk.block(dw / 2, 0.15, 0, dw - 0.01, dh - 0.01, 0.05)
				m.parts.append(HZPresets3D.new_part(frame + "-leaf", "Door", 0, frame, _v(-dw / 2, 0, t / 2), NONE, lk.made_mesh(), "paint/green", true))
				m.parts.append(HZPresets3D.new_part(frame + "-knob", "Door Knob", 0, frame + "-leaf", _v(dw - 0.1, 1.15, 0.06), NONE,
					HZPresets3D.prim_sphere(0.035, 16, 8), "metal/brass"))
			var number := 1
			for x in xs:
				var key := "window-%d-%s-%d" % [fl + 1, SIDES[s], number]
				var wk := HZPresets3D.Kit.new()
				var tr := 0.06
				var dd := t + 0.06
				wk.block(x - ww / 2 + tr / 2, sill, 0, tr, wh, dd).block(x + ww / 2 - tr / 2, sill, 0, tr, wh, dd).block(x, sill, 0, ww, tr, dd + 0.06) \
					.block(x, sill + wh - tr, 0, ww, tr, dd).block(x, sill, 0, tr / 2, wh, dd / 2)
				m.parts.append(HZPresets3D.new_part(key, "Window", number, wall_key, NONE, NONE, wk.made_mesh(), "paint/white"))
				var gk := HZPresets3D.Kit.new()
				gk.block(x, sill + tr, 0, ww - tr * 2, wh - tr * 2, 0.01)
				m.parts.append(HZPresets3D.new_part(key + "-glass", "Glass", number, key, NONE, NONE, gk.made_mesh(), "glass"))
				number += 1
		if r.flag("lamps"):
			var lk := HZPresets3D.Kit.new()
			lk.mesh(HZPresets3D.hemisphere(0.16, 20), _v(0, -0.04, 0), HZPresets3D.qaa(1, 0, 0, 180), ONE)
			m.parts.append(HZPresets3D.new_part("lamp-" + str(fl + 1), "Lamp", fl + 1, "", _v(0, y + fh, 0), NONE, lk.made_mesh(), "glow/warm"))
			m.light("lamp-%d-light" % (fl + 1), "lamp-" + str(fl + 1), _v(0, -0.3, 0), maxf(4, (w * w + d * d) / 4 * 0.6), 0xFFE6C8)
	# the ceiling of the top floor and the roof
	var top := floors * fh
	var cb := HZPresets3D.Builder.new()
	cb.uv_metres = 2
	cb.box(0, top + 0.075, 0, w / 2 + t, 0.075, d / 2 + t)
	m.parts.append(HZPresets3D.new_part("ceiling", "Ceiling", 0, "", NONE, NONE, cb.made_mesh(), "interior/plaster"))
	var rf := HZPresets3D.new_part("roof", "Roof", 0, "", _v(0, top + 0.15, 0), NONE, roof(r.text("roof"), w + t * 2 + 0.6, d + t * 2 + 0.6,
		r.number("pitch")), roof_look(r.text("roofcolor")))
	rf.slot_looks.append(walls)
	m.parts.append(rf)
	return m


## A roof over w × d, its eaves at y = 0: slot 1 the roof, slot 2 the wall's triangles under a gable
static func roof(kind: String, w: float, d: float, pitch: float) -> HZPresets3D.HMesh:
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 2
	var hx := w / 2
	var hz := d / 2
	var tan_p := tan(deg_to_rad(pitch))
	var th := 0.12
	match kind:
		"flat":
			b.box(0, th / 2, 0, hx, th / 2, hz)
			b.box(0, th + 0.25, hz - 0.08, hx, 0.25, 0.08)
			b.box(0, th + 0.25, -hz + 0.08, hx, 0.25, 0.08)
			b.box(hx - 0.08, th + 0.25, 0, 0.08, 0.25, hz)
			b.box(-hx + 0.08, th + 0.25, 0, 0.08, 0.25, hz)
		"shed":
			var h := d * tan_p
			# one slope rising toward the back, the sides filled
			_quad(b, _v(-hx, 0, hz), _v(hx, 0, hz), _v(hx, h, -hz), _v(-hx, h, -hz), 0, 1, 0)
			_quad(b, _v(-hx, -th, hz), _v(-hx, h - th, -hz), _v(hx, h - th, -hz), _v(hx, -th, hz), 0, -1, 0)
			b.slot = 1
			for s in [-1, 1]:
				var a := b.vertex(s * hx * 0.96, -0.2, hz * 0.96, s, 0, 0, 0, 1)
				var c := b.vertex(s * hx * 0.96, -0.2, -hz * 0.96, s, 0, 0, 1, 1)
				var e := b.vertex(s * hx * 0.96, h - 0.05, -hz * 0.96, s, 0, 0, 1, 0)
				b.facing(a, c, e, s, 0, 0)
			_quad(b, _v(-hx * 0.96, -0.2, -hz * 0.96), _v(hx * 0.96, -0.2, -hz * 0.96), _v(hx * 0.96, h - 0.05, -hz * 0.96), _v(-hx * 0.96, h - 0.05, -hz * 0.96), 0, 0, -1)
		"hip":
			var h := minf(hx, hz) * tan_p
			var ridge := maxf(0, hx - hz)
			var r1 := _v(-ridge, h, 0)
			var r2 := _v(ridge, h, 0)
			var fl := _v(-hx, 0, hz)
			var fr := _v(hx, 0, hz)
			var bl := _v(-hx, 0, -hz)
			var br := _v(hx, 0, -hz)
			_quad(b, fl, fr, r2, r1, 0, 1, 1)
			_quad(b, br, bl, r1, r2, 0, 1, -1)
			_tri(b, fr, br, r2, 1, 1, 0)
			_tri(b, bl, fl, r1, -1, 1, 0)
			b.box(0, -th / 2, 0, hx, th / 2, hz, 4)
		_: # gable: ridge along X
			var h := hz * tan_p
			var fl := _v(-hx, 0, hz)
			var fr := _v(hx, 0, hz)
			var bl := _v(-hx, 0, -hz)
			var br := _v(hx, 0, -hz)
			var r1 := _v(-hx, h, 0)
			var r2 := _v(hx, h, 0)
			_quad(b, fl, fr, r2, r1, 0, 1, 1)
			_quad(b, br, bl, r1, r2, 0, 1, -1)
			# the underside
			_quad(b, _v(-hx, -th, hz), _v(-hx, h - th, 0), _v(hx, h - th, 0), _v(hx, -th, hz), 0, -1, -1)
			_quad(b, _v(-hx, -th, -hz), _v(hx, -th, -hz), _v(hx, h - th, 0), _v(-hx, h - th, 0), 0, -1, 1)
			b.slot = 1
			var gx := hx - 0.3
			var gz := hz - 0.3
			for s in [-1, 1]:
				var a := b.vertex(s * gx, -0.2, gz, s, 0, 0, 0, 1)
				var c := b.vertex(s * gx, -0.2, -gz, s, 0, 0, 1, 1)
				var e := b.vertex(s * gx, h * (gz / hz) - 0.1, 0, s, 0, 0, 0.5, 0)
				b.facing(a, c, e, s, 0, 0)
				b.facing(a, e, c, -s, 0, 0)
	return b.made_mesh()


## a flat four-cornered face with its own normals (Build3D.quad)
static func _quad(b: HZPresets3D.Builder, a: Vector3, c: Vector3, e: Vector3, g: Vector3, fx: float, fy: float, fz: float) -> void:
	var u1 := a.distance_to(c) / b.uv_metres
	var v1 := c.distance_to(e) / b.uv_metres
	var i0 := b.vertex(a.x, a.y, a.z, fx, fy, fz, 0, v1)
	var i1 := b.vertex(c.x, c.y, c.z, fx, fy, fz, u1, v1)
	var i2 := b.vertex(e.x, e.y, e.z, fx, fy, fz, u1, 0)
	var i3 := b.vertex(g.x, g.y, g.z, fx, fy, fz, 0, 0)
	b.quadf(i0, i1, i2, i3, fx, fy, fz)
	# flat shading: the normals of this face
	var nrm := _face_normal(a, c, e, fx, fy, fz)
	for i in [i0, i1, i2, i3]:
		b.set_normal(i, nrm)


static func _tri(b: HZPresets3D.Builder, a: Vector3, c: Vector3, e: Vector3, fx: float, fy: float, fz: float) -> void:
	var nrm := _face_normal(a, c, e, fx, fy, fz)
	var l := a.distance_to(c) / b.uv_metres
	var i0 := b.vertex(a.x, a.y, a.z, nrm.x, nrm.y, nrm.z, 0, 1)
	var i1 := b.vertex(c.x, c.y, c.z, nrm.x, nrm.y, nrm.z, l, 1)
	var i2 := b.vertex(e.x, e.y, e.z, nrm.x, nrm.y, nrm.z, l / 2, 0)
	b.facing(i0, i1, i2, fx, fy, fz)


static func _face_normal(a: Vector3, c: Vector3, e: Vector3, fx: float, fy: float, fz: float) -> Vector3:
	var u := c - a
	var v := e - a
	var nx := u.y * v.z - u.z * v.y
	var ny := u.z * v.x - u.x * v.z
	var nz := u.x * v.y - u.y * v.x
	var l := sqrt(nx * nx + ny * ny + nz * nz)
	if l == 0:
		return _v(fx, fy, fz)
	if nx * fx + ny * fy + nz * fz < 0:
		nx = -nx
		ny = -ny
		nz = -nz
	return _v(nx / l, ny / l, nz / l)


static func tower(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var w := r.number("width")
	var sides := r.integer("sides")
	var k := HZPresets3D.Kit.new()
	k.b.uv_metres = 12 # (the office facade: four floors of 3 m a texture)
	if sides == 4:
		k.block(0, 0, 0, w, h, w)
	else:
		k.mesh(HZPresets3D.prism(w / 2, h, sides), _v(0, h / 2, 0), Quaternion.IDENTITY, ONE)
	k.slot(1)
	match r.text("top"):
		"spire":
			k.cone(0, h, 0, w * 0.35, 0, h * 0.25, maxi(4, sides))
		"dome":
			k.mesh(HZPresets3D.hemisphere(w * 0.45, 32), _v(0, h + w * 0.225, 0), Quaternion.IDENTITY, ONE)
		_:
			k.block(0, h, 0, w * 0.6, 1.2, w * 0.6)
	return HZPresets3D.made_of(k, ["paint/silver"])


static func shop(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var t := f32(0.25)
	var m := HZPresets3D.Made.new()
	var front := [[-f32(w * f32(0.25)), f32(0.6), f32(w * f32(0.4)), f32(h * f32(0.55))], [f32(w * f32(0.3)), 0.0, f32(1.1), minf(f32(2.3), f32(h - f32(0.4)))]]
	var long := f32(w + f32(t * 2))
	m.parts.append(HZPresets3D.new_part("wall-front", "Front Wall", 0, "", _v(0, 0, d / 2), NONE, HZPresets3D.wall(long, h, t, front, true, 1.5), "interior/plaster"))
	m.parts.append(HZPresets3D.new_part("wall-back", "Back Wall", 0, "", _v(0, 0, -d / 2), _v(0, 180, 0), HZPresets3D.wall(long, h, t, [], true, 1.5), "interior/plaster"))
	m.parts.append(HZPresets3D.new_part("wall-right", "Right Wall", 0, "", _v(w / 2, 0, 0), _v(0, 90, 0), HZPresets3D.wall(d, h, t, [], true, 1.5), "interior/plaster"))
	m.parts.append(HZPresets3D.new_part("wall-left", "Left Wall", 0, "", _v(-w / 2, 0, 0), _v(0, -90, 0), HZPresets3D.wall(d, h, t, [], true, 1.5), "interior/plaster"))
	var fl := HZPresets3D.Builder.new()
	fl.uv_metres = 2
	fl.box(0, 0.05, 0, w / 2, 0.05, d / 2)
	m.parts.append(HZPresets3D.new_part("floor", "Floor", 0, "", NONE, NONE, fl.made_mesh(), "interior/tiles"))
	var rf := HZPresets3D.Builder.new()
	rf.uv_metres = 2
	rf.box(0, h + 0.1, 0, w / 2 + t, 0.1, d / 2 + t)
	m.parts.append(HZPresets3D.new_part("roof", "Roof", 0, "", NONE, NONE, rf.made_mesh(), "stone/concrete"))
	var gl := HZPresets3D.Kit.new()
	gl.block(-w * 0.25, 0.6, 0, w * 0.4, h * 0.55, 0.02)
	m.parts.append(HZPresets3D.new_part("window", "Window", 0, "wall-front", NONE, NONE, gl.made_mesh(), "glass"))
	var aw := HZPresets3D.Kit.new()
	aw.mesh(HZPresets3D.prim_box(w / 2 + 0.2, 0.03, 0.6), _v(0, h * 0.82, t / 2 + 0.55), HZPresets3D.qaa(1, 0, 0, 20), ONE)
	var awning := r.text("awning")
	var cloth := "white" if r.is_choice("awning", "yellow") else ("grey" if awning == "green" else awning)
	m.parts.append(HZPresets3D.new_part("awning", "Awning", 0, "wall-front", NONE, NONE, aw.made_mesh(), "fabric/" + cloth))
	# the sign: a button in the 3D space (its text the author's), on the front wall over the awning
	var sh := maxf(0.3, h * 0.12)
	var sign := HZPresets3D.new_part("sign", "Sign", 0, "", _v(0, h - sh / 2 - 0.03, d / 2 + t / 2 + 0.03), NONE, null, "")
	sign.board = Vector2(w * 0.6, sh)
	m.parts.append(sign)
	var dr := HZPresets3D.Kit.new()
	dr.block(0.55, 0, 0, 1.09, minf(2.3, h - 0.4) - 0.01, 0.04)
	m.parts.append(HZPresets3D.new_part("door-leaf", "Door", 0, "wall-front", _v(w * 0.3 - 0.55, 0, t / 2), NONE, dr.made_mesh(), "glass/tinted", true))
	return m


static func block(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var n := r.integer("buildings")
	var d := r.number("depth")
	var lo := r.number("lowest")
	var hi := maxf(lo, r.number("highest"))
	var bw := r.number("width")
	var rng := HZPresets3D.Rng.new(r.seed)
	var k := HZPresets3D.Kit.new()
	k.b.uv_metres = 12
	var x := -n * bw / 2
	for j in n:
		var w := bw * rng.range(0.8, 1)
		var h := rng.range(lo, hi)
		k.slot(0).block(x + bw / 2, 0, 0, w, h, d * rng.range(0.85, 1))
		k.slot(1).block(x + bw / 2, h, 0, w * 0.5, rng.range(0.8, 2.5), d * 0.3)
		x += bw
	return HZPresets3D.made_of(k, ["stone/concrete"])


static func castle(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var wh := r.number("wallheight")
	var towers := r.integer("towers")
	var k := HZPresets3D.Kit.new()
	k.b.uv_metres = 3
	var rad := f32(s / 2)
	var t := f32(1.4)
	var corners := []
	for i in towers:
		var a := PI * 2 * i / towers + PI / towers
		corners.append(Vector2(f32(f32(sin(a)) * rad), f32(f32(cos(a)) * rad)))
	for i in towers:
		var a: Vector2 = corners[i]
		var b: Vector2 = corners[(i + 1) % towers]
		var ex := f32(b.x - a.x)
		var ez := f32(b.y - a.y)
		var len := f32(sqrt(ex * ex + ez * ez))
		var turn := f32(f32(rad_to_deg(atan2(ex, ez))) - 90)
		var cx := f32(f32(a.x + b.x) / 2)
		var cz := f32(f32(a.y + b.y) / 2)
		k.slot(0).box_turned(cx, wh / 2, cz, len, wh, t, turn)
		var merlons := maxi(2, int(f32(len / f32(1.6))))
		for mm in merlons:
			var u := f32(f32(mm + 0.5) / merlons)
			k.box_turned(a.x + ex * u, wh + 0.45, a.y + ez * u, len / merlons * 0.5, 0.9, t, turn)
		if i == 0: # a gate in the first wall: a darker arch
			k.slot(2).mesh(HZPresets3D.arch(3.2, 4, 0.5, t + 0.2, 16), _v(cx, 2, cz), HZPresets3D.qaa(0, 1, 0, turn), ONE)
	var tr := maxf(1.8, s * 0.09)
	for c in corners:
		k.slot(0).cylinder(c.x, 0, c.y, tr, wh * 1.5, 20)
		if r.flag("roofs"):
			k.slot(1).cone(c.x, wh * 1.5, c.y, tr * 1.25, 0, tr * 2.2, 20)
		else:
			for mm in 8:
				var a := PI * 2 * mm / 8
				k.slot(0).box_turned(c.x + sin(a) * tr * 0.85, wh * 1.5 + 0.45, c.y + cos(a) * tr * 0.85, 0.8, 0.9, 0.8, rad_to_deg(a))
	return HZPresets3D.made_of(k, ["roof/slate", "wood/dark"])


static func temple(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var tiers := r.integer("tiers")
	var s := r.number("size")
	var th := r.number("tierheight")
	var k := HZPresets3D.Kit.new()
	k.b.uv_metres = 2
	k.slot(2).block(0, 0, 0, s * 1.3, 0.6, s * 1.3)
	var y := 0.6
	for i in tiers:
		var w := s * (1 - 0.12 * i)
		k.slot(0).block(0, y, 0, w, th * 0.7, w)
		y += th * 0.7
		k.slot(1).mesh(HZPresets3D.prism(w * 0.9, th * 0.3, 4), _v(0, y + th * 0.15, 0), HZPresets3D.qaa(0, 1, 0, 45), ONE)
		k.cone(0, y, 0, w * 0.95, w * 0.55, th * 0.3, 4)
		y += th * 0.3
	k.slot(3).cylinder(0, y, 0, 0.12, th * 1.2, 10)
	return HZPresets3D.made_of(k, ["roof/slate", "stone/concrete", "metal/gold"])


# ---------------------------------------------------------------------------------------------- vehicles

## a wheel lying along X: tyre (slot 1: rubber) and hub (slot 2: metal), centred
static func wheel(radius: float, width: float) -> HZPresets3D.HMesh:
	var k := HZPresets3D.Kit.new()
	var side := HZPresets3D.qaa(0, 0, 1, 90)
	k.mesh(HZPresets3D.torus(radius - width * 0.3, width * 0.6, 28, 10), NONE, side, ONE)
	k.mesh(HZPresets3D.prim_cylinder(radius - width * 0.3, width * 0.35, 24), NONE, side, ONE)
	k.slot(1).mesh(HZPresets3D.prim_cylinder(radius * 0.55, width * 0.38, 20), NONE, side, ONE)
	for i in 5:
		var a := PI * 2 * i / 5
		k.box(width * 0.4, sin(a) * radius * 0.3, cos(a) * radius * 0.3, 0.02, radius * 0.08, radius * 0.08)
	return k.made_mesh()


const WHEEL_NAMES := ["Front Left Wheel", "Front Right Wheel", "Back Left Wheel", "Back Right Wheel"]


static func wheels(m: HZPresets3D.Made, prefix: String, at: Array, radius: float, width: float) -> void:
	var wm := wheel(radius, width)
	for i in at.size():
		var p := HZPresets3D.new_part(prefix + "wheel-" + str(i + 1), WHEEL_NAMES[i] if i < 4 else "Wheel", 0 if i < 4 else i + 1, "", at[i], NONE, wm, "rubber")
		p.slot_looks.append("metal/silver")
		p.spin_axis = "x"
		m.parts.append(p)


static func car(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var body := r.text("body")
	var l := r.number("length")
	var w := l * 0.41
	var wr := l * 0.075
	var tall := body == "suv"
	var low := body == "sports"
	var body_h := l * (0.2 if tall else (0.11 if low else 0.15))
	var base := wr * 0.75
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.rounded_box(w, body_h, l, body_h * 0.35, 3), _v(0, base + body_h / 2, 0), Quaternion.IDENTITY, ONE)
	# the cabin: where it starts and ends along the car, and how high
	var cf: float
	var cbk: float
	var ch := l * (0.13 if tall else (0.075 if low else 0.11))
	match body:
		"hatchback":
			cf = 0.2
			cbk = -0.42
		"wagon", "suv":
			cf = 0.2
			cbk = -0.45
		"pickup":
			cf = 0.18
			cbk = -0.12
		"sports":
			cf = 0.05
			cbk = -0.3
		_:
			cf = 0.18
			cbk = -0.28
	var cl := (cf - cbk) * l
	var cz := (cf + cbk) / 2 * l
	k.slot(1).mesh(HZPresets3D.rounded_box(w * 0.86, ch, cl, ch * 0.3, 3), _v(0, base + body_h + ch / 2 - 0.02, cz), Quaternion.IDENTITY, ONE)
	k.slot(0).block(0, base + body_h + ch - 0.03, cz, w * 0.8, 0.04, cl * 0.8) # its roof over the glass
	if body == "pickup":
		k.block(-w / 2 + 0.04, base + body_h, -l * 0.32, 0.06, 0.3, l * 0.34).block(w / 2 - 0.04, base + body_h, -l * 0.32, 0.06, 0.3, l * 0.34).block(0, base + body_h, -l / 2 + 0.04, w, 0.3, 0.06)
	k.slot(2).block(-w * 0.32, base + body_h * 0.55, l / 2 - 0.01, w * 0.18, body_h * 0.2, 0.04).block(w * 0.32, base + body_h * 0.55, l / 2 - 0.01, w * 0.18, body_h * 0.2, 0.04)
	k.slot(3).block(-w * 0.34, base + body_h * 0.6, -l / 2 + 0.01, w * 0.16, body_h * 0.16, 0.04).block(w * 0.34, base + body_h * 0.6, -l / 2 + 0.01, w * 0.16, body_h * 0.16, 0.04)
	var m := HZPresets3D.made_of(k, ["glass/tinted", "light/headlight", "light/tail"])
	var wx := w / 2 - wr * 0.35
	var wz := l * 0.33
	wheels(m, "", [_v(-wx, wr, wz), _v(wx, wr, wz), _v(-wx, wr, -wz), _v(wx, wr, -wz)], wr, wr * 0.6)
	return m


static func truck(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var w := 2.4
	var wr := 0.5
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.rounded_box(w, 2.2, 1.9, 0.15, 3), _v(0, wr + 1.3, l / 2 - 0.95), Quaternion.IDENTITY, ONE)
	k.slot(1).block(0, wr + 1.5, l / 2 - 0.02, w * 0.85, 0.8, 0.05)
	k.slot(2).block(0, wr + 0.2, -0.95, w, 0.25, l - 1.9)
	k.slot(3).block(0, wr + 0.45, -1.0, w + 0.05, 2.6, l - 2.1)
	var m := HZPresets3D.made_of(k, ["glass/tinted", "plastic/black", "paint/silver"])
	wheels(m, "", [_v(-w / 2 + 0.2, wr, l / 2 - 1.1), _v(w / 2 - 0.2, wr, l / 2 - 1.1), _v(-w / 2 + 0.2, wr, -l / 2 + 1.2),
		_v(w / 2 - 0.2, wr, -l / 2 + 1.2), _v(-w / 2 + 0.2, wr, -l / 2 + 2.4), _v(w / 2 - 0.2, wr, -l / 2 + 2.4)], wr, 0.4)
	return m


static func bus(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var w := 2.5
	var h := 3.0
	var wr := 0.5
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.rounded_box(w, h, l, 0.2, 3), _v(0, wr * 0.6 + h / 2, 0), Quaternion.IDENTITY, ONE)
	k.slot(1).block(-w / 2 - 0.005, wr * 0.6 + h * 0.45, 0, 0.01, h * 0.35, l * 0.86).block(w / 2 + 0.005, wr * 0.6 + h * 0.45, 0, 0.01, h * 0.35, l * 0.86) \
		.block(0, wr * 0.6 + h * 0.35, l / 2 + 0.005, w * 0.9, h * 0.45, 0.01)
	var m := HZPresets3D.made_of(k, ["glass/tinted"])
	wheels(m, "", [_v(-w / 2 + 0.25, wr, l / 2 - 2), _v(w / 2 - 0.25, wr, l / 2 - 2), _v(-w / 2 + 0.25, wr, -l / 2 + 2.5), _v(w / 2 - 0.25, wr, -l / 2 + 2.5)], wr, 0.35)
	return m


static func train(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var kind := r.text("kind")
	var cars := r.integer("cars")
	var bullet := kind == "bullet"
	var cl := 25.0 if bullet else 20.0
	var w := 3.4 if bullet else 2.9
	var h := 3.6 if kind == "locomotive" else 3.4
	var gap := 0.8
	var m := HZPresets3D.Made.new()
	var total := cars * cl + (cars - 1) * gap
	var z := total / 2 - cl / 2
	for c in cars:
		var k := HZPresets3D.Kit.new()
		var head := c == 0 and kind != "locomotive"
		if kind == "locomotive" and c == 0:
			k.mesh(HZPresets3D.prim_cylinder(1.2, cl * 0.35, 24), _v(0, 2.2, cl * 0.1), HZPresets3D.qaa(1, 0, 0, 90), ONE)
			k.block(0, 1, -cl * 0.3, w, h - 1, cl * 0.35).block(0, 1, 0, w * 0.9, 0.4, cl).cylinder(0, 3.2, cl * 0.35, 0.35, 1.2, 16)
			k.slot(1).block(0, 2.2, -cl * 0.3, w + 0.01, 0.8, cl * 0.25)
		else:
			var nose := head and bullet
			k.mesh(HZPresets3D.rounded_box(w, h - 0.9, cl * 0.75 if nose else cl, 0.3, 3), _v(0, 0.9 + (h - 0.9) / 2, -cl * 0.125 if nose else 0.0), Quaternion.IDENTITY, ONE)
			if nose:
				k.mesh(HZPresets3D.prim_sphere(1, 24, 12), _v(0, 1.6, cl * 0.25), Quaternion.IDENTITY, _v(w / 2, 1.2, cl * 0.3))
			k.slot(1).block(-w / 2 - 0.005, 1.9, 0, 0.01, 1.0, cl * 0.8).block(w / 2 + 0.005, 1.9, 0, 0.01, 1.0, cl * 0.8)
			if head:
				k.block(0, 1.9, cl * 0.42 if bullet else cl / 2 + 0.005, w * 0.7, 0.8, 0.01)
		k.slot(2).block(0, 0.3, cl * 0.33, w * 0.8, 0.6, 2.6).block(0, 0.3, -cl * 0.33, w * 0.8, 0.6, 2.6)
		var p := HZPresets3D.new_part("car-" + str(c + 1), "Car", c + 1, "", _v(0, 0, z), NONE, k.made_mesh(), "paint/" + r.text("color"))
		p.slot_looks.append("glass/tinted")
		p.slot_looks.append("plastic/black")
		m.parts.append(p)
		z -= cl + gap
	return m


static func bicycle(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var wr := 0.34 * s
	var k := HZPresets3D.Kit.new()
	var bb := _v(0, wr * 0.9, 0)
	var seat := _v(0, wr * 2.4, -0.18 * s)
	var head := _v(0, wr * 2.3, 0.42 * s)
	var rear := _v(0, wr, -0.52 * s)
	var front := _v(0, wr, 0.6 * s)
	var tr := 0.018 * s
	k.rod(bb, seat, tr, tr, 8).rod(seat, head, tr, tr, 8).rod(bb, head, tr, tr, 8).rod(bb, rear, tr * 0.8, tr * 0.8, 8).rod(seat, rear, tr * 0.8, tr * 0.8, 8).rod(head, front, tr, tr, 8)
	k.rod(head, _v(0, wr * 2.6, 0.38 * s), tr, tr, 8).rod(_v(-0.25 * s, wr * 2.6, 0.38 * s), _v(0.25 * s, wr * 2.6, 0.38 * s), tr, tr, 8)
	k.slot(1).mesh(HZPresets3D.rounded_box(0.12 * s, 0.05 * s, 0.26 * s, 0.02 * s, 2), _v(0, wr * 2.5, -0.2 * s), Quaternion.IDENTITY, ONE)
	var m := HZPresets3D.made_of(k, ["plastic/black"])
	var wk := HZPresets3D.Kit.new()
	var side := HZPresets3D.qaa(0, 0, 1, 90)
	wk.mesh(HZPresets3D.torus(wr - 0.02 * s, 0.04 * s, 32, 8), NONE, side, ONE)
	wk.slot(1)
	for i in 12:
		var a := PI * i / 12
		var sr := wr - 0.04
		wk.rod(_v(0, sin(a) * sr, cos(a) * sr), _v(0, -sin(a) * sr, -cos(a) * sr), 0.003 * s, 0.003 * s, 4)
	var wm := wk.made_mesh()
	for i in 2:
		var p := HZPresets3D.new_part("wheel-" + str(i + 1), "Front Wheel" if i == 0 else "Back Wheel", 0, "", front if i == 0 else rear, NONE, wm, "rubber")
		p.slot_looks.append("metal/silver")
		p.spin_axis = "x"
		m.parts.append(p)
	return m


static func boat(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var w := l * 0.36
	var h := l * 0.16
	var kind := r.text("kind")
	var b := HZPresets3D.Builder.new()
	# the hull: sections from the stern (-Z) to the bow (+Z), each a U narrowing toward the bow
	var sec := 12
	var round_n := 8
	var ring := []
	for i in sec + 1:
		var t := f32(float(i) / sec)
		var z := -l / 2 + l * t
		var half := w / 2 * (1 - 0.15 * (1 - t / 0.6) if t < f32(0.6) else sqrt(maxf(0, f32(1 - f32(f32(t - f32(0.6)) / f32(0.4))))))
		var keel := h * ((t - 0.7) / 0.3 * 0.6 if t > f32(0.7) else 0.0)
		var row := []
		for j in round_n + 1:
			var a := PI * j / round_n
			var x := cos(a) * half
			var y := keel + h * (1 - sin(a)) * (1 - keel / h * 0.5)
			row.append(b.vertex(x, y, z, cos(a), -sin(a), 0, t, float(j) / round_n))
		ring.append(row)
	for i in sec:
		for j in round_n:
			var a := PI * (j + 0.5) / round_n
			b.quadf(ring[i][j], ring[i + 1][j], ring[i + 1][j + 1], ring[i][j + 1], cos(a), -sin(a), 0)
	b.slot = 1
	b.box(0, h * 0.92, 0, w * 0.46, 0.02, l * 0.4) # the deck
	if kind == "motor":
		b.box(0, h + h * 0.5, -l * 0.1, w * 0.3, h * 0.5, l * 0.18)
	var m := HZPresets3D.Made.new(b.smoothed())
	m.slot_looks.append("wood/planks")
	if kind == "sail":
		var mast := HZPresets3D.Kit.new()
		mast.cylinder(0, h, l * 0.08, 0.04 * l / 6, l * 1.1, 10).rod(_v(0, h + 0.4, l * 0.08), _v(0, h + 0.4, -l * 0.38), 0.03 * l / 6, 0.03 * l / 6, 8)
		var s := mast.b
		s.slot = 1
		var a := s.vertex(0, h + 0.45, l * 0.06, 1, 0, 0, 0, 1)
		var c := s.vertex(0, h + 0.45, -l * 0.36, 1, 0, 0, 1, 1)
		var e := s.vertex(0, h + l * 1.05, l * 0.06, 1, 0, 0, 0, 0)
		s.facing(a, c, e, 1, 0, 0)
		s.facing(a, e, c, -1, 0, 0)
		var p := HZPresets3D.new_part("mast", "Mast", 0, "", NONE, NONE, mast.made_mesh(), "wood/dark")
		p.slot_looks.append("fabric/white")
		m.parts.append(p)
	return m


static func plane(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var rad := l * 0.065
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.prim_capsule(rad, l * 0.4, 24, 12), _v(0, rad * 2.2, 0), HZPresets3D.qaa(1, 0, 0, 90), ONE)
	k.box(0, rad * 2.0, l * 0.08, l * 1.1, rad * 0.25, l * 0.16) # the wings
	k.box(0, rad * 2.6, -l * 0.42, l * 0.36, rad * 0.15, l * 0.09) # the tailplane
	k.box(0, rad * 3.4, -l * 0.42, rad * 0.15, rad * 1.6, l * 0.1) # the fin
	k.slot(1).mesh(HZPresets3D.rounded_box(rad * 1.2, rad * 0.8, l * 0.16, rad * 0.3, 2), _v(0, rad * 3.0, l * 0.12), Quaternion.IDENTITY, ONE)
	k.slot(2).rod(_v(-rad * 1.5, rad * 2, l * 0.1), _v(-rad * 1.5, 0.15 * l / 9, l * 0.1), rad * 0.12, rad * 0.12, 8).rod(_v(rad * 1.5, rad * 2, l * 0.1), _v(rad * 1.5, 0.15 * l / 9, l * 0.1), rad * 0.12, rad * 0.12, 8)
	var m := HZPresets3D.made_of(k, ["glass/tinted", "plastic/black"])
	var pk := HZPresets3D.Kit.new()
	pk.cone(0, 0, 0, rad * 0.5, 0, rad * 0.8, 16)
	pk.slot(1).box(0, 0, 0, rad * 0.25, l * 0.24, rad * 0.08).box(0, 0, 0, l * 0.24, rad * 0.25, rad * 0.08)
	var p := HZPresets3D.new_part("propeller", "Propeller", 0, "", _v(0, rad * 2.2, l * 0.4 + rad * 1.4), _v(90, 0, 0), pk.made_mesh(), "paint/silver")
	p.slot_looks.append("plastic/black")
	p.spin_axis = "y"
	m.parts.append(p)
	return m


static func helicopter(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var s := l / 9
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.prim_sphere(1, 24, 12), _v(0, 1.5 * s, 1.2 * s), Quaternion.IDENTITY, _v(1.2 * s, 1.1 * s, 2.0 * s))
	k.rod(_v(0, 1.7 * s, -0.5 * s), _v(0, 2.0 * s, -l * 0.55), 0.35 * s, 0.15 * s, 12)
	k.box(0, 2.5 * s, -l * 0.55, 0.1 * s, 1.0 * s, 0.6 * s)
	k.slot(1).mesh(HZPresets3D.prim_sphere(1, 20, 10), _v(0, 1.7 * s, 2.2 * s), Quaternion.IDENTITY, _v(0.9 * s, 0.7 * s, 1.0 * s))
	k.slot(2).box(-0.8 * s, 0.1 * s, 0.8 * s, 0.1 * s, 0.1 * s, 3.6 * s).box(0.8 * s, 0.1 * s, 0.8 * s, 0.1 * s, 0.1 * s, 3.6 * s) \
		.rod(_v(-0.8 * s, 0.1 * s, 1.6 * s), _v(-0.5 * s, 0.9 * s, 1.6 * s), 0.05 * s, 0.05 * s, 6).rod(_v(0.8 * s, 0.1 * s, 1.6 * s), _v(0.5 * s, 0.9 * s, 1.6 * s), 0.05 * s, 0.05 * s, 6)
	k.slot(2).cylinder(0, 2.6 * s, 0.9 * s, 0.12 * s, 0.5 * s, 10)
	var m := HZPresets3D.made_of(k, ["glass/tinted", "plastic/black"])
	var rk := HZPresets3D.Kit.new()
	rk.cylinder(0, 0, 0, 0.25 * s, 0.15 * s, 12)
	for i in 4:
		rk.box_turned(0, 0.1 * s, 0, 0.25 * s, 0.04 * s, l * 0.48, i * 90)
	var p := HZPresets3D.new_part("rotor", "Rotor", 0, "", _v(0, 3.05 * s, 0.9 * s), NONE, rk.made_mesh(), "plastic/black")
	p.spin_axis = "y"
	m.parts.append(p)
	var tk := HZPresets3D.Kit.new()
	tk.box(0, 0, 0, 0.05 * s, 1.4 * s, 0.15 * s).box(0, 0, 0, 0.05 * s, 0.15 * s, 1.4 * s)
	var tp := HZPresets3D.new_part("tailrotor", "Tail Rotor", 0, "", _v(0.15 * s, 2.4 * s, -l * 0.58), NONE, tk.made_mesh(), "plastic/black")
	tp.spin_axis = "x"
	m.parts.append(tp)
	return m


static func rocket(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var rad := h * 0.06
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, h * 0.08, 0, rad, h * 0.67, 32)
	k.slot(1).cone(0, h * 0.75, 0, rad, 0, h * 0.25, 32)
	k.slot(2).cone(0, 0, 0, rad * 0.6, rad * 0.85, h * 0.08, 24)
	for i in 4:
		var a := PI / 2 * i
		k.slot(1).box_turned(sin(a) * rad * 1.3, h * 0.14, cos(a) * rad * 1.3, rad * 0.08, h * 0.14, rad * 0.9, rad_to_deg(a))
	return HZPresets3D.made_of(k, ["paint/red", "plastic/black"])


# ---------------------------------------------------------------------------------------------- along a path

## The path with its corners rounded (radius corner): points every so often round each corner (Build3D.rounded; the sums as
## floats, as HyperZebra's)
static func rounded(p: Array, corner: float) -> Array:
	if p.size() < 3 or corner <= 0:
		return p
	var out := [p[0]]
	for i in range(1, p.size() - 1):
		var a: Vector3 = p[i - 1]
		var b: Vector3 = p[i]
		var c: Vector3 = p[i + 1]
		var l1 := HZPresets3D.fdist(a, b)
		var l2 := HZPresets3D.fdist(b, c)
		var cut := minf(corner, f32(minf(l1, l2) * f32(0.45)))
		if cut < f32(1e-3):
			out.append(b)
			continue
		var s := b + (a - b) * cut / l1
		var e := b + (c - b) * cut / l2
		var steps := 8
		for k in steps + 1:
			var t := f32(float(k) / steps)
			var u := f32(1 - t)
			# a quadratic curve from s through the corner b to e
			out.append(s * f32(u * u) + b * f32(f32(2 * u) * t) + e * f32(t * t))
	out.append(p[p.size() - 1])
	return out


## each point's way across the path (in the ground plane, to the left of the way it runs): x, z
static func sides(p: Array) -> Array:
	var s := []
	for i in p.size():
		var a: Vector3 = p[maxi(0, i - 1)]
		var b: Vector3 = p[mini(p.size() - 1, i + 1)]
		var dx := f32(b.x - a.x)
		var dz := f32(b.z - a.z)
		var l := f32(sqrt(f32(f32(dx * dx) + f32(dz * dz))))
		if l < f32(1e-6):
			s.append(s[i - 1] if i > 0 else Vector2(1, 0))
			continue
		s.append(Vector2(f32(-dz / l), f32(dx / l)))
	return s


## A strip along the path from `from` to `to` across it (metres from the middle, left positive), `up` above it, facing up
static func strip(b: HZPresets3D.Builder, p: Array, s: Array, from: float, to: float, up: float) -> void:
	var along := 0.0
	var pa := -1
	var pb := -1
	for i in p.size():
		if i > 0:
			along = f32(along + HZPresets3D.fdist(p[i - 1], p[i]))
		var q: Vector3 = p[i]
		var sd: Vector2 = s[i]
		var a := b.vertex(q.x + sd.x * from, q.y + up, q.z + sd.y * from, 0, 1, 0, from / b.uv_metres, along / b.uv_metres)
		var c := b.vertex(q.x + sd.x * to, q.y + up, q.z + sd.y * to, 0, 1, 0, to / b.uv_metres, along / b.uv_metres)
		if pa >= 0:
			b.quadf(pa, pb, c, a, 0, 1, 0)
		pa = a
		pb = c


## A box along the path: from..to across, y0..y1 above it; its top and both sides
static func band(b: HZPresets3D.Builder, p: Array, s: Array, from: float, to: float, y0: float, y1: float) -> void:
	strip(b, p, s, from, to, y1)
	for side in 2:
		var x := from if side == 0 else to
		var outward := (-1.0 if from < to else 1.0) if side == 0 else (1.0 if from < to else -1.0)
		var along := 0.0
		var pa := -1
		var pb := -1
		for i in p.size():
			if i > 0:
				along = f32(along + HZPresets3D.fdist(p[i - 1], p[i]))
			var q: Vector3 = p[i]
			var sd: Vector2 = s[i]
			var nx := sd.x * outward
			var nz := sd.y * outward
			var a := b.vertex(q.x + sd.x * x, q.y + y0, q.z + sd.y * x, nx, 0, nz, along / b.uv_metres, (y1 - y0) / b.uv_metres)
			var c := b.vertex(q.x + sd.x * x, q.y + y1, q.z + sd.y * x, nx, 0, nz, along / b.uv_metres, 0)
			if pa >= 0:
				b.quadf(pa, a, c, pb, nx, 0, nz)
			pa = a
			pb = c


## Points every `step` metres along the path: [where, the way across there]
static func every(p: Array, step: float, offset: float) -> Array:
	var out := []
	var s := sides(p)
	var next := f32(offset)
	var run := 0.0
	step = f32(step)
	for i in range(1, p.size()):
		var l := HZPresets3D.fdist(p[i - 1], p[i])
		while next <= f32(f32(run + l) + f32(1e-4)):
			var t := 0.0 if l <= 0 else f32(f32(next - run) / l)
			var a: Vector3 = p[i - 1]
			var b: Vector3 = p[i]
			out.append([a + (b - a) * t, s[i]])
			next = f32(next + step)
		run = f32(run + l)
	return out


static func _path(r: HZPresets3D.Recipe, corner_param: String) -> Array:
	var p := r.points("path")
	if p.size() < 2:
		p = [Vector3(0, 0, -5), Vector3(0, 0, 5)] # (no path yet: a short straight piece to see)
	return p if corner_param.is_empty() else rounded(p, r.number(corner_param))


static func street(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "corner")
	var s := sides(p)
	var half := f32(f32(r.integer("lanes") * r.number("lanewidth")) / 2)
	var pv := r.number("pavement")
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 4
	strip(b, p, s, -half, half, 0.06)
	if r.flag("lines"):
		b.slot = 1
		b.uv_metres = 1
		# the edges, and dashed lines between the lanes
		strip(b, p, s, half - 0.35, half - 0.2, 0.07)
		strip(b, p, s, -half + 0.2, -half + 0.35, 0.07)
		var lanes := r.integer("lanes")
		for lane in range(1, lanes):
			var x := -half + lane * 2 * half / lanes
			for e in every(p, 6, 1.5):
				var q: Vector3 = e[0]
				var sd: Vector2 = e[1]
				var dir := Vector3(-sd.y, 0, sd.x)
				var a := Vector3(q.x - dir.x * 1.5, q.y, q.z - dir.z * 1.5)
				var c := Vector3(q.x + dir.x * 1.5, q.y, q.z + dir.z * 1.5)
				strip(b, [a, c], [sd, sd], x - 0.06, x + 0.06, 0.07)
	if pv > 0:
		b.slot = 2
		b.uv_metres = 2
		band(b, p, s, half, half + pv, -0.1, 0.18)
		band(b, p, s, -half - pv, -half, -0.1, 0.18)
	var m := HZPresets3D.Made.new(b.made_mesh())
	m.slot_looks.append("paint/white")
	m.slot_looks.append("stone/concrete")
	return m


static func footpath(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "corner")
	var s := sides(p)
	var half := r.number("width") / 2
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 2
	strip(b, p, s, -half, half, 0.02)
	return HZPresets3D.Made.new(b.made_mesh())


static func rail(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "corner")
	var s := sides(p)
	var g := r.number("gauge") / 2
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 2
	band(b, p, s, -g - 0.9, g + 0.9, 0, 0.2)
	b.slot = 1
	b.uv_metres = 1
	band(b, p, s, g, g + 0.07, 0.32, 0.45)
	band(b, p, s, -g - 0.07, -g, 0.32, 0.45)
	b.slot = 2
	var tie := HZPresets3D.prim_box(g + 0.35, 0.07, 0.12)
	for e in every(p, 0.6, 0.3):
		var q: Vector3 = e[0]
		var sd: Vector2 = e[1]
		var turn := f32(rad_to_deg(atan2(sd.x, sd.y)))
		b.add(tie, Vector3(q.x, q.y + 0.26, q.z), HZPresets3D.qaa(0, 1, 0, turn + 90), ONE)
	var m := HZPresets3D.Made.new(b.made_mesh())
	m.slot_looks.append("metal/iron")
	m.slot_looks.append("wood/dark")
	return m


static func fence(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "")
	var s := sides(p)
	var h := r.number("height")
	var rails := r.integer("rails")
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 1
	for k in rails:
		var y := h * (0.3 + 0.6 * (0.5 if rails == 1 else float(k) / (rails - 1)))
		band(b, p, s, -0.02, 0.02, y - 0.05, y + 0.05)
	for e in every(p, r.number("spacing"), 0):
		var q: Vector3 = e[0]
		b.box(q.x, q.y + h / 2, q.z, 0.05, h / 2, 0.05)
	var last: Vector3 = p[p.size() - 1]
	b.box(last.x, last.y + h / 2, last.z, 0.05, h / 2, 0.05)
	return HZPresets3D.Made.new(b.made_mesh())


static func wall(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "")
	var s := sides(p)
	var h := r.number("height")
	var t := r.number("thickness") / 2
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 1.5
	band(b, p, s, -t, t, -0.1, h)
	# the ends
	for e in 2:
		var i := 0 if e == 0 else p.size() - 1
		var q: Vector3 = p[i]
		var sd: Vector2 = s[i]
		var dx := -sd.y
		var dz := sd.x
		if e == 0:
			dx = -dx
			dz = -dz
		b.rect(q.x, q.y + h / 2 - 0.05, q.z, sd.x * t, 0, sd.y * t, 0, h / 2 + 0.05, 0, dx, 0, dz, 0, 0)
	return HZPresets3D.Made.new(b.made_mesh())


static func river(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var p := _path(r, "corner")
	var s := sides(p)
	var half := r.number("width") / 2
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 4
	strip(b, p, s, -half, half, -0.25)
	b.slot = 1
	b.uv_metres = 2
	# the banks: from the water's edge up to the ground
	for side in [-1, 1]:
		var inner: float = side * half
		var outer: float = side * (half + 1.2)
		var along := 0.0
		var pa := -1
		var pb := -1
		for i in p.size():
			if i > 0:
				along = f32(along + HZPresets3D.fdist(p[i - 1], p[i]))
			var q: Vector3 = p[i]
			var sd: Vector2 = s[i]
			var a := b.vertex(q.x + sd.x * inner, q.y - 0.5, q.z + sd.y * inner, 0, 1, 0, 0, along / 2)
			var c := b.vertex(q.x + sd.x * outer, q.y + 0.02, q.z + sd.y * outer, 0, 1, 0, 1, along / 2)
			if pa >= 0:
				b.quadf(pa, pb, c, a, 0, 1, 0)
			pa = a
			pb = c
	var m := HZPresets3D.Made.new(b.smoothed())
	m.slot_looks.append("ground/dirt")
	return m
