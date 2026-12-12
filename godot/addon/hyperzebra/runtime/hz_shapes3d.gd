@tool
class_name HZShapes3D
extends RefCounted
## HyperZebra's built-in 3D shapes (Primitives3D, ONode3D.primitiveMesh: 3D-BASIC-SPEC-ja.md §6.3) as Godot meshes, made
## from the same vertices, normals and UVs. HyperZebra's triangles are counter-clockwise seen from outside; Godot's front faces
## are clockwise, so each triangle is turned round. A primitive's text ("box 0.5,1,0.05", "sphere 0.5,24,12") makes one
## mesh, shared by every node with that text.

const MAX_ROUND := 512
const MAX_BANDS := 256

static var _made := {}


## The mesh of a primitive's text; a box when the text is not one
static func primitive(text: String) -> ArrayMesh:
	var key := text.strip_edges().to_lower()
	if _made.has(key):
		return _made[key]
	var w := Array(key.replace("\t", " ").split(" ", false, 1))
	var kind: String = w[0] if w.size() > 0 else "box"
	var n := numbers(w[1] if w.size() > 1 else "")
	var b := _Builder.new()
	match kind:
		"plane":
			_plane(b, _at(n, 0, 1.0), _at(n, 1, 1.0), _at(n, 2, 1.0), _at(n, 3, 1.0), maxi(1, int(_at(n, 4, 1.0))))
		"sphere":
			_sphere(b, _at(n, 0, 0.5), _round(_at(n, 1, 24.0)), _bands(_at(n, 2, 12.0)))
		"cylinder":
			_cylinder(b, _at(n, 0, 0.5), _at(n, 1, 0.5), _round(_at(n, 2, 24.0)))
		"capsule":
			_capsule(b, _at(n, 0, 0.25), _at(n, 1, 0.5), _round(_at(n, 2, 24.0)), _bands(_at(n, 3, 8.0)))
		_:
			var hx := _at(n, 0, 0.5)
			_box(b, hx, _at(n, 1, hx), _at(n, 2, hx), maxi(1, int(_at(n, 3, 1.0))))
	var mesh := b.mesh()
	_made[key] = mesh
	return mesh


## A mesh's triangles, three corners each, from its surfaces' own arrays (Mesh.get_faces gives them back from the drawn
## copy, a little off: a box 0.6 high there is 0.59999996, and a box just touching the floor would not touch it)
static func faces(m: Mesh) -> PackedVector3Array:
	var out := PackedVector3Array()
	if m == null:
		return out
	for s in m.get_surface_count():
		if m.surface_get_primitive_type(s) != Mesh.PRIMITIVE_TRIANGLES:
			continue
		var arr := m.surface_get_arrays(s)
		var v: PackedVector3Array = arr[Mesh.ARRAY_VERTEX]
		var idx = arr[Mesh.ARRAY_INDEX]
		if idx is PackedInt32Array and (idx as PackedInt32Array).size() > 0:
			for i in idx:
				if i >= 0 and i < v.size():
					out.append(v[i])
		else:
			out.append_array(v.slice(0, v.size() - v.size() % 3))
	return out


static func is_primitive(text: String) -> bool:
	var k := text.strip_edges().split(" ", false, 1)
	return k.size() > 0 and k[0].to_lower() in ["box", "plane", "sphere", "cylinder", "capsule"]


## The numbers of a text apart by commas (ONode3D.numbers); none when one is not a number
static func numbers(t: String) -> PackedFloat64Array:
	var out := PackedFloat64Array()
	if t.strip_edges().is_empty():
		return out
	for part in t.split(","):
		var v := part.strip_edges()
		if not v.is_valid_float() or is_inf(v.to_float()) or is_nan(v.to_float()):
			return PackedFloat64Array()
		out.append(v.to_float())
	return out


static func _at(n: PackedFloat64Array, i: int, d: float) -> float:
	return n[i] if n.size() > i else d


static func _round(v: float) -> int:
	return int(maxf(3, minf(MAX_ROUND, v)))


static func _bands(v: float) -> int:
	return int(maxf(2, minf(MAX_BANDS, v)))


## Gathers vertices and triangles (Primitives3D.Builder), and makes the Godot mesh of them
class _Builder:
	var p := PackedVector3Array()
	var n := PackedVector3Array()
	var uv := PackedVector2Array()
	var idx := PackedInt32Array()

	func vertex(x: float, y: float, z: float, nx: float, ny: float, nz: float, u: float, v: float) -> int:
		p.append(Vector3(x, y, z))
		n.append(Vector3(nx, ny, nz))
		uv.append(Vector2(u, v))
		return p.size() - 1

	## a b c counter-clockwise seen from outside (HyperZebra's), kept as Godot's clockwise a c b
	func triangle(a: int, b: int, c: int) -> void:
		idx.append(a)
		idx.append(c)
		idx.append(b)

	func quad(a: int, b: int, c: int, d: int) -> void:
		triangle(a, b, c)
		triangle(a, c, d)

	func mesh() -> ArrayMesh:
		var arrays := []
		arrays.resize(Mesh.ARRAY_MAX)
		arrays[Mesh.ARRAY_VERTEX] = p
		arrays[Mesh.ARRAY_NORMAL] = n
		arrays[Mesh.ARRAY_TEX_UV] = uv
		arrays[Mesh.ARRAY_INDEX] = idx
		var m := ArrayMesh.new()
		if not p.is_empty():
			m.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
		return m


const _FACES := [[0, 0, 1, 1, 0, 0, 0, 1, 0], [0, 0, -1, -1, 0, 0, 0, 1, 0], [1, 0, 0, 0, 0, -1, 0, 1, 0],
	[-1, 0, 0, 0, 0, 1, 0, 1, 0], [0, 1, 0, 1, 0, 0, 0, 0, -1], [0, -1, 0, 1, 0, 0, 0, 0, 1]]


static func _box(b: _Builder, hx: float, hy: float, hz: float, segments: int) -> void:
	var h := [hx, hy, hz]
	var s := mini(128, segments)
	for f in _FACES:
		if s == 1:
			# (one square a face: its corners in Primitives3D's order, (-1,-1) (1,-1) (1,1) (-1,1), so the vertices are numbered
			# as HyperZebra numbers them)
			var c := []
			for k in [[-1.0, -1.0], [1.0, -1.0], [1.0, 1.0], [-1.0, 1.0]]:
				var r: float = k[0]
				var u: float = k[1]
				c.append(b.vertex((f[0] + f[3] * r + f[6] * u) * h[0], (f[1] + f[4] * r + f[7] * u) * h[1], (f[2] + f[5] * r + f[8] * u) * h[2],
					f[0], f[1], f[2], (r + 1) / 2, (1 - u) / 2))
			b.quad(c[0], c[1], c[2], c[3])
			continue
		var q := []
		for i in s + 1:
			var row := []
			for j in s + 1:
				var r := -1.0 + 2.0 * i / s
				var u := -1.0 + 2.0 * j / s
				var x: float = (f[0] + f[3] * r + f[6] * u) * h[0]
				var y: float = (f[1] + f[4] * r + f[7] * u) * h[1]
				var z: float = (f[2] + f[5] * r + f[8] * u) * h[2]
				row.append(b.vertex(x, y, z, f[0], f[1], f[2], (r + 1) / 2, (1 - u) / 2))
			q.append(row)
		for i in s:
			for j in s:
				b.quad(q[i][j], q[i + 1][j], q[i + 1][j + 1], q[i][j + 1])


static func _plane(b: _Builder, hx: float, hz: float, u_repeat: float, v_repeat: float, segments: int) -> void:
	if segments > 1:
		var s := mini(256, segments)
		var q := []
		for i in s + 1:
			var row := []
			for j in s + 1:
				row.append(b.vertex(-hx + 2 * hx * i / s, 0, hz - 2 * hz * j / s, 0, 1, 0, u_repeat * i / s, v_repeat * (1 - float(j) / s)))
			q.append(row)
		for i in s:
			for j in s:
				b.quad(q[i][j], q[i + 1][j], q[i + 1][j + 1], q[i][j + 1])
		return
	var a := b.vertex(-hx, 0, hz, 0, 1, 0, 0, v_repeat)
	var c := b.vertex(hx, 0, hz, 0, 1, 0, u_repeat, v_repeat)
	var d := b.vertex(hx, 0, -hz, 0, 1, 0, u_repeat, 0)
	var e := b.vertex(-hx, 0, -hz, 0, 1, 0, 0, 0)
	b.quad(a, c, d, e)


static func _sphere(b: _Builder, radius: float, slices: int, stacks: int) -> void:
	slices = maxi(3, slices)
	stacks = maxi(2, stacks)
	for s in stacks + 1:
		var phi := PI * s / stacks
		for i in slices + 1:
			var th := TAU * i / slices
			var nx := sin(phi) * sin(th)
			var ny := cos(phi)
			var nz := sin(phi) * cos(th)
			b.vertex(nx * radius, ny * radius, nz * radius, nx, ny, nz, float(i) / slices, float(s) / stacks)
	var row := slices + 1
	for s in stacks:
		for i in slices:
			var a := s * row + i
			var c := a + row
			if s > 0:
				b.triangle(a, c, a + 1)
			if s < stacks - 1:
				b.triangle(a + 1, c, c + 1)


static func _cylinder(b: _Builder, radius: float, half_height: float, slices: int) -> void:
	slices = maxi(3, slices)
	for i in slices + 1:
		var th := TAU * i / slices
		var nx := sin(th)
		var nz := cos(th)
		b.vertex(nx * radius, half_height, nz * radius, nx, 0, nz, float(i) / slices, 0)
		b.vertex(nx * radius, -half_height, nz * radius, nx, 0, nz, float(i) / slices, 1)
	for i in slices:
		var a := i * 2
		b.quad(a + 1, a + 3, a + 2, a)
	for top in 2:
		var y := half_height if top == 0 else -half_height
		var ny := 1.0 if top == 0 else -1.0
		var c := b.vertex(0, y, 0, 0, ny, 0, 0.5, 0.5)
		var first := -1
		for i in slices + 1:
			var th := TAU * i / slices
			var v := b.vertex(sin(th) * radius, y, cos(th) * radius, 0, ny, 0, 0.5 + 0.5 * sin(th), 0.5 - 0.5 * cos(th) * ny)
			if first >= 0:
				if top == 0:
					b.triangle(c, v - 1, v)
				else:
					b.triangle(c, v, v - 1)
			first = v


static func _capsule(b: _Builder, radius: float, half_height: float, slices: int, stacks: int) -> void:
	slices = maxi(3, slices)
	stacks = maxi(2, stacks + (stacks & 1))
	var rows := stacks + 2
	var total := 2 * (half_height + radius)
	for s in rows:
		var ss := s if s <= stacks / 2 else s - 1
		var phi := PI * ss / stacks
		var off := half_height if s <= stacks / 2 else -half_height
		for i in slices + 1:
			var th := TAU * i / slices
			var nx := sin(phi) * sin(th)
			var ny := cos(phi)
			var nz := sin(phi) * cos(th)
			var y := ny * radius + off
			b.vertex(nx * radius, y, nz * radius, nx, ny, nz, float(i) / slices, (half_height + radius - y) / total)
	var row := slices + 1
	for s in rows - 1:
		for i in slices:
			var a := s * row + i
			var c := a + row
			if s > 0:
				b.triangle(a, c, a + 1)
			if s < rows - 2:
				b.triangle(a + 1, c, c + 1)
