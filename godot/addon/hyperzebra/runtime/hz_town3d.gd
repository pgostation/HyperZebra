@tool
class_name HZTown3D
extends RefCounted
## Bigger made places (HyperZebra's Town3D, 3D-MODELER-SPEC-ja.md §3.2, §6.1): a dungeon of rooms and corridors, a network of
## streets with crossings, and a town district (the streets with buildings and trees on their blocks; each building a preset made
## whole and flattened into one mesh: flatten). Every one stands on y = 0 with its middle at the origin; the same recipe makes
## the same place.


static func register(makers: Dictionary) -> void:
	makers["room/dungeon"] = dungeon
	makers["road/network"] = network
	makers["town/district"] = district


static func f32(v: float) -> float:
	return HZPresets3D.f32(v)


# ---------------------------------------------------------------------------------------------- a dungeon

static func dungeon(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var n := HZPresets3D.jround(r.number("size"))
	var rooms := r.integer("rooms")
	var cw := maxi(1, HZPresets3D.jround(r.number("corridor")))
	var lo := maxi(2, HZPresets3D.jround(r.number("smallest")))
	var hi := maxi(lo, HZPresets3D.jround(r.number("largest")))
	var h := r.number("height")
	var rng := HZPresets3D.Rng.new(r.seed)
	var open := PackedByteArray()
	open.resize(n * n)
	var made := [] # x, z, w, d of each room (cells)
	var tries := 0
	while made.size() < rooms and tries < rooms * 60:
		tries += 1
		var w := lo + rng.next_int(hi - lo + 1)
		var d := lo + rng.next_int(hi - lo + 1)
		if w >= n - 2 or d >= n - 2:
			continue
		var x := 1 + rng.next_int(n - w - 1)
		var z := 1 + rng.next_int(n - d - 1)
		var clash := false
		for o in made:
			if x - 1 < o[0] + o[2] and x + w + 1 > o[0] and z - 1 < o[1] + o[3] and z + d + 1 > o[1]:
				clash = true
				break
		if clash:
			continue
		made.append([x, z, w, d])
		for a in range(x, x + w):
			for b in range(z, z + d):
				open[a * n + b] = 1
	# corridors: each room to the next in the order they lie from west to east, round a corner
	made = HZPresets3D.stable_sort(made, func(a, b) -> bool: return a[0] + a[2] / 2 < b[0] + b[2] / 2)
	for k in range(1, made.size()):
		var a: Array = made[k - 1]
		var b: Array = made[k]
		var ax: int = a[0] + a[2] / 2
		var az: int = a[1] + a[3] / 2
		var bx: int = b[0] + b[2] / 2
		var bz: int = b[1] + b[3] / 2
		var x_first := rng.next_float() < 0.5
		var cx := bx if x_first else ax
		var cz := az if x_first else bz
		_carve(open, n, ax, az, cx, cz, cw)
		_carve(open, n, cx, cz, bx, bz, cw)
	var off := n / 2.0
	var m := HZPresets3D.Made.new()
	var floor := HZPresets3D.Builder.new()
	floor.uv_metres = 2
	var ceil := HZPresets3D.Builder.new()
	ceil.uv_metres = 2
	var walls := HZPresets3D.Builder.new()
	walls.uv_metres = 1.5
	for z in n:
		# the floor and ceiling: a run of open cells along x at a time
		var x := 0
		while x < n:
			if open[x * n + z] == 0:
				x += 1
				continue
			var e := x
			while e < n and open[e * n + z] != 0:
				e += 1
			var cx := (x + e) / 2.0 - off
			var cz := z + 0.5 - off
			var hx := (e - x) / 2.0
			floor.rect(cx, 0, cz, hx, 0, 0, 0, 0, -0.5, 0, 1, 0, x, z)
			ceil.rect(cx, h, cz, hx, 0, 0, 0, 0, 0.5, 0, -1, 0, x, z)
			x = e
	# the walls: where an open cell meets a closed one (or the edge), facing into the open cell; runs merged
	for d in [[0, -1], [0, 1], [1, 0], [-1, 0]]:
		var along_x: bool = d[0] == 0
		for line in n:
			var t := 0
			while t < n:
				var x := t if along_x else line
				var z := line if along_x else t
				if not _wall_at(open, n, x, z, d):
					t += 1
					continue
				var e := t
				while e < n and _wall_at(open, n, e if along_x else line, line if along_x else e, d):
					e += 1
				var len := (e - t) / 2.0
				var mid := (t + e) / 2.0 - off
				var edge: float = line + 0.5 - off + d[1] * 0.5 if along_x else line + 0.5 - off + d[0] * 0.5
				var cx := mid if along_x else edge
				var cz := edge if along_x else mid
				walls.rect(cx, h / 2, cz, len if along_x else 0.0, 0, 0.0 if along_x else len, 0, h / 2, 0, -d[0], 0, -d[1], t, 0)
				t = e
	m.parts.append(HZPresets3D.new_part("floor", "Floor", 0, "", Vector3.ZERO, Vector3.ZERO, floor.made_mesh(), HZPresets3D.floor_look(r.text("floor"))))
	m.parts.append(HZPresets3D.new_part("walls", "Walls", 0, "", Vector3.ZERO, Vector3.ZERO, walls.made_mesh(), HZPresets3D.wall_look(r.text("walls"))))
	if r.flag("ceiling"):
		m.parts.append(HZPresets3D.new_part("ceiling", "Ceiling", 0, "", Vector3.ZERO, Vector3.ZERO, ceil.made_mesh(), "stone/rock"))
	if r.flag("lamps"):
		var k := 1
		for room in made:
			if k > 12:
				break # (the renderers light with at most 16 lights)
			var x: float = room[0] + room[2] / 2.0 - off
			var z: float = room[1] + room[3] / 2.0 - off
			var lk := HZPresets3D.Kit.new()
			lk.ball(0, 0, 0, 0.12, 1, 1, 1, 12)
			m.parts.append(HZPresets3D.new_part("lamp-" + str(k), "Lamp", k, "", Vector3(x, h - 0.3, z), Vector3.ZERO, lk.made_mesh(), "glow/warm"))
			m.light("lamp-%d-light" % k, "lamp-" + str(k), Vector3(0, -0.2, 0), maxf(3, (room[2] * room[2] + room[3] * room[3]) * 0.2), 0xFFC890)
			k += 1
	# where the rooms are (for scripts: the first room's middle is the start)
	m.rooms = []
	for room in made:
		m.rooms.append(Vector3(room[0] + room[2] / 2.0 - off, 0, room[1] + room[3] / 2.0 - off))
	return m


static func _wall_at(open: PackedByteArray, n: int, x: int, z: int, d: Array) -> bool:
	if open[x * n + z] == 0:
		return false
	var nx: int = x + d[0]
	var nz: int = z + d[1]
	return nx < 0 or nz < 0 or nx >= n or nz >= n or open[nx * n + nz] == 0


static func _carve(open: PackedByteArray, n: int, x0: int, z0: int, x1: int, z1: int, w: int) -> void:
	for x in range(mini(x0, x1), maxi(x0, x1) + 1):
		for z in range(mini(z0, z1), maxi(z0, z1) + 1):
			for a in w:
				for b in w:
					var px := x + a - w / 2
					var pz := z + b - w / 2
					if px > 0 and pz > 0 and px < n - 1 and pz < n - 1:
						open[px * n + pz] = 1


# ---------------------------------------------------------------------------------------------- streets in a grid

## The streets of a grid of bx × bz blocks of `size` (each block's middle, its top and its width put in blocks when given)
static func streets(bx: int, bz: int, size: float, lanes: int, lane_width: float, blocks = null) -> HZPresets3D.HMesh:
	var road := f32(lanes * lane_width)
	var half := f32(road / 2)
	var w := f32(bx * size)
	var d := f32(bz * size)
	var b := HZPresets3D.Builder.new()
	b.uv_metres = 4
	# the roads: lines along x at each z boundary, along z at each x boundary (the asphalt as one sheet under them)
	for k in bz + 1:
		var z := f32(-f32(d / 2) + f32(k * size))
		b.rect(0, 0.06, z, w / 2 + half, 0, 0, 0, 0, -half, 0, 1, 0, 0, 0)
	for k in bx + 1:
		var x := f32(-f32(w / 2) + f32(k * size))
		for j in bz:
			var z := f32(f32(-f32(d / 2) + f32(j * size)) + f32(size / 2))
			b.rect(x, 0.06, z, half, 0, 0, 0, 0, -(size / 2 - half), 0, 1, 0, 0, 0)
	# the dashed middle lines, kept out of the crossings
	b.slot = 1
	b.uv_metres = 1
	for k in bz + 1:
		for j in bx:
			var z := f32(-f32(d / 2) + f32(k * size))
			var x0 := f32(f32(f32(-f32(w / 2) + f32(j * size)) + half) + 1)
			var x1 := f32(f32(f32(-f32(w / 2) + f32((j + 1) * size)) - half) - 1)
			var x := x0
			while f32(x + 3) <= x1:
				b.rect(x + 1.5, 0.07, z, 1.5, 0, 0, 0, 0, -0.06, 0, 1, 0, 0, 0)
				x = f32(x + 6)
	for k in bx + 1:
		for j in bz:
			var x := f32(-f32(w / 2) + f32(k * size))
			var z0 := f32(f32(f32(-f32(d / 2) + f32(j * size)) + half) + 1)
			var z1 := f32(f32(f32(-f32(d / 2) + f32((j + 1) * size)) - half) - 1)
			var z := z0
			while f32(z + 3) <= z1:
				b.rect(x, 0.07, z + 1.5, 0.06, 0, 0, 0, 0, -1.5, 0, 1, 0, 0, 0)
				z = f32(z + 6)
	# the blocks: raised pavement
	b.slot = 2
	b.uv_metres = 2
	for i in bx:
		for j in bz:
			var cx := f32(f32(-f32(w / 2) + f32(i * size)) + f32(size / 2))
			var cz := f32(f32(-f32(d / 2) + f32(j * size)) + f32(size / 2))
			b.box(cx, 0.09, cz, size / 2 - half, 0.09, size / 2 - half, 8)
			if blocks != null:
				blocks.append([cx, f32(0.18), cz, f32(size - road)])
	return b.made_mesh()


static func network(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var m := HZPresets3D.Made.new(streets(r.integer("blocksx"), r.integer("blocksz"), r.number("blocksize"), r.integer("lanes"), r.number("lanewidth")))
	m.slot_looks.append("paint/white")
	m.slot_looks.append("stone/concrete")
	return m


# ---------------------------------------------------------------------------------------------- a town district

static func district(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var blocks := []
	var m := HZPresets3D.Made.new()
	var st := HZPresets3D.new_part("streets", "Streets", 0, "", Vector3.ZERO, Vector3.ZERO,
		streets(r.integer("blocksx"), r.integer("blocksz"), r.number("blocksize"), r.integer("lanes"), f32(3.2), blocks), "ground/asphalt")
	st.slot_looks.append("paint/white")
	st.slot_looks.append("stone/concrete")
	m.parts.append(st)
	var rng := HZPresets3D.Rng.new(r.seed)
	var kind := r.text("buildings")
	var per := r.integer("perblock")
	var number := 1
	var trees := 1
	for blk in blocks:
		var inner: float = blk[3]
		var cols := 1 if per <= 1 else 2
		var rows := (per + 1) / 2
		var cw := f32(inner / cols)
		var cd := f32(inner / rows)
		for k in per:
			var cx := k % cols
			var cz := k / cols
			var x := f32(f32(blk[0] - f32(inner / 2)) + f32(cw * f32(cx + 0.5)))
			var z := f32(f32(blk[2] - f32(inner / 2)) + f32(cd * f32(cz + 0.5)))
			var office := kind == "offices" or kind == "mixed" and rng.next_float() < f32(0.4)
			var seed := r.seed * 7919 + number
			var recipe: String
			if office:
				recipe = "building/tower height " + HZPresets3D.num(HZPresets3D.jround(rng.range(12, 45))) + ", width " + HZPresets3D.num(maxf(4, f32(minf(cw, cd) * f32(0.7)))) + ", sides 4 seed " + str(seed)
			else:
				var floors := 1 + rng.next_int(2)
				var roof: String = ["gable", "hip", "gable", "flat"][rng.next_int(4)]
				var walls: String = ["plaster", "brick", "wood", "plaster"][rng.next_int(4)]
				var colour: String = ["red", "grey", "brown"][rng.next_int(3)]
				recipe = "building/house width " + HZPresets3D.num(maxf(4, minf(10, f32(cw * f32(0.7))))) + ", depth " + HZPresets3D.num(maxf(4, minf(9, f32(cd * f32(0.6))))) \
					+ ", floors " + str(floors) + ", roof " + roof + ", walls " + walls + ", roofcolor " + colour + ", lamps false seed " + str(seed)
			var br := HZPresets3D.recipe(recipe)
			var flat := flatten(HZPresets3D.made(br), HZPresets3D.material_for(br))
			# facing the nearer street across the block
			var turn := 180.0 if cz == 0 else 0.0
			var p := HZPresets3D.new_part("building-" + str(number), "Building", number, "", Vector3(x, blk[1], z), Vector3(0, turn, 0), flat.mesh, flat.slot_looks[0])
			for s in range(1, flat.slot_looks.size()):
				p.slot_looks.append(flat.slot_looks[s])
			m.parts.append(p)
			number += 1
		if r.flag("trees"):
			for t in 4:
				var edge := f32(f32(inner / 2) - f32(1.2))
				var x := f32(blk[0] + (-edge if t % 2 == 0 else edge))
				var z := f32(blk[2] + (-edge if t < 2 else edge))
				var tr := HZPresets3D.recipe("nature/tree height " + HZPresets3D.num(HZPresets3D.jround(rng.range(4, 7))) + " seed " + str(r.seed * 31 + trees))
				var tm := flatten(HZPresets3D.made(tr), "nature/bark")
				var p := HZPresets3D.new_part("tree-" + str(trees), "Tree", trees, "", Vector3(x, blk[1], z), Vector3(0, rng.range(0, 360), 0), tm.mesh, tm.slot_looks[0])
				for s in range(1, tm.slot_looks.size()):
					p.slot_looks.append(tm.slot_looks[s])
				m.parts.append(p)
				trees += 1
	return m


## A made thing as one mesh: its own mesh and every part's (lights left out), each part where it is, their material slots
## gathered (one slot a material preset). slot_looks[0] is the first slot's (the thing's own: look).
static func flatten(made: HZPresets3D.Made, look: String) -> HZPresets3D.Made:
	var b := HZPresets3D.Builder.new()
	var slots := {}
	slots["plastic/white" if look.is_empty() else look] = 0
	if made.mesh != null:
		_add(b, made.mesh, Transform3D.IDENTITY, slots, _slots_of(look, made.slot_looks))
	var worlds := {}
	for p in made.parts:
		var parent: Transform3D = Transform3D.IDENTITY if p.under.is_empty() else worlds.get(p.under, Transform3D.IDENTITY)
		var w := parent * Transform3D(Basis(HZNode3D.quat_from_euler(p.rotation.x, p.rotation.y, p.rotation.z)), p.position)
		worlds[p.key] = w
		if p.mesh != null:
			_add(b, p.mesh, w, slots, _slots_of(p.material, p.slot_looks))
	var out := HZPresets3D.Made.new(b.made_mesh())
	for k in slots:
		out.slot_looks.append(k)
	return out


static func _slots_of(first: String, rest: PackedStringArray) -> Array:
	var l := ["plastic/white" if first.is_empty() else first]
	l.append_array(rest)
	return l


static func _add(b: HZPresets3D.Builder, m: HZPresets3D.HMesh, w: Transform3D, slots: Dictionary, looks: Array) -> void:
	for t in m.idx.size() / 3:
		var s := 0 if m.tslot.is_empty() else m.tslot[t]
		var look: String = looks[s] if s < looks.size() else looks[0]
		if not slots.has(look):
			slots[look] = slots.size()
		b.slot = slots[look]
		var base := b.vertex_count()
		for k in 3:
			var v := m.idx[t * 3 + k]
			var p := w * m.p[v]
			var n := w.basis * m.n[v]
			var l := n.length()
			if l > 0:
				n /= l
			b.vertex(p.x, p.y, p.z, n.x, n.y, n.z, m.uv[v].x, m.uv[v].y)
		b.triangle(base, base + 1, base + 2)
