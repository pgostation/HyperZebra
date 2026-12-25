@tool
class_name HZPresets3D
extends RefCounted
## The shape presets (HyperZebra's Presets3D, Recipe3D, Shapes3D, MeshBuilder3D and Kit3D: 3D-MODELER-SPEC-ja.md §2–§4):
## what a model's recipe makes. The presets' ids and parameters are HyperZebra's table (res://stack/3d/presets3d.json, which
## the export writes), so a recipe reads, fits and is written back the same; the makers are HyperZebra's code here, making the
## same mesh from the same recipe (M2: the same seeded numbers, SplitMix64). A preset whose maker is not here yet says so when
## a script makes one (has_maker).
## Presets at version 2 (3D-MODELER-SPEC-ja.md §19: people, animals, vehicles, trees …) are sculpted by HyperZebra: the export
## makes the ones the stack uses and puts them in stack/3d/presets/ (GodotPresets3D), a file a recipe, read here (_baked). A
## recipe put together while the game runs takes the nearest of them (_nearest: brought to its size and colours), and one that
## is near none is made in version 1's shape: its parameters, parts, bones and motions are the same.
##
## Meshes are kept as HyperZebra keeps them (HMesh: counter-clockwise triangles seen from outside, each in a material slot)
## while a maker puts them together; the Godot mesh (one surface a slot, the triangles turned round) is made at the end.

const TABLE := "res://stack/3d/presets3d.json"
const BAKED := "res://stack/3d/presets/"

const NUMBER := 0
const INTEGER := 1
const CHOICE := 2
const COLOUR := 3
const BOOLEAN := 4
const POINTS := 5
const CONTOURS := 6
const DATA := 7
const MAX_POINTS := 2000
const MAX_CONTOUR_POINTS := 8000
const MAX_DATA := 120000

## SplitMix64 (Recipe3D.mix, hash, Rng), the constants as signed 64-bit numbers
const GOLDEN := -7046029254386353131
const _MIX1 := -4658895280553007687
const _MIX2 := -7723592293110705685
const _HA := 7146057691288625177
const _HB := 69216101291
const _HC := -2960836687051489901
const _RNG_ADD := 19088743

## The parts' names in Japanese (International.tc "3d part")
const PART_NAMES_JA := {"Floor": "床", "Ceiling": "天井", "North Wall": "北の壁", "South Wall": "南の壁", "East Wall": "東の壁",
	"West Wall": "西の壁", "Wall": "壁", "Door Frame": "ドア枠", "Door": "ドア", "Door Knob": "ドアノブ", "Window": "窓", "Glass": "ガラス",
	"Lamp": "照明", "Light": "ライト", "Stage": "舞台", "Backdrop": "ホリゾント", "Lid": "ふた", "Front Wall": "正面の壁", "Back Wall": "背面の壁",
	"Right Wall": "右の壁", "Left Wall": "左の壁", "Roof": "屋根", "Awning": "日よけ", "Sign": "看板", "Front Left Wheel": "左前輪",
	"Front Right Wheel": "右前輪", "Back Left Wheel": "左後輪", "Back Right Wheel": "右後輪", "Wheel": "車輪", "Car": "車両",
	"Front Wheel": "前輪", "Back Wheel": "後輪", "Mast": "マスト", "Propeller": "プロペラ", "Rotor": "ローター", "Tail Rotor": "テールローター",
	"Walls": "壁", "Streets": "道路", "Building": "建物", "Tree": "木"}


# ---------------------------------------------------------------------------------------------- the table

## One parameter of a preset (Recipe3D.Param)
class Param:
	var name := ""
	var kind := 0
	var lo := 0.0
	var hi := 0.0
	var def := 0.0
	var choices := PackedStringArray()
	var def_colour := 0
	## a points or contours parameter's default (null: none)
	var default_value = null

	## The default as a recipe writes it
	func default_text() -> String:
		if default_value != null:
			return str(default_value)
		match kind:
			HZPresets3D.CHOICE:
				return choices[0] if not choices.is_empty() else ""
			HZPresets3D.COLOUR:
				return "%d,%d,%d" % [def_colour >> 16 & 255, def_colour >> 8 & 255, def_colour & 255]
			HZPresets3D.BOOLEAN:
				return "true" if def != 0 else "false"
			HZPresets3D.POINTS, HZPresets3D.CONTOURS, HZPresets3D.DATA:
				return ""
			HZPresets3D.INTEGER:
				return str(HZPresets3D.jround(def))
		return HZPresets3D.num(def)

	## A value brought to this parameter's form (in range, a known choice, a whole number…), or null when it cannot be one
	func fit(value: String) -> Variant:
		var v := value.strip_edges()
		match kind:
			HZPresets3D.CHOICE:
				for c in choices:
					if c.to_lower() == v.to_lower():
						return c
				return null
			HZPresets3D.BOOLEAN:
				var l := v.to_lower()
				if l == "true" or l == "yes" or v == "1":
					return "true"
				if l == "false" or l == "no" or v == "0":
					return "false"
				return null
			HZPresets3D.POINTS:
				if v.is_empty():
					return ""
				var out := PackedStringArray()
				var count := 0
				for g in v.split(";"):
					if g.strip_edges().is_empty():
						continue
					var p := HZPresets3D._pieces(g.strip_edges())
					if p.size() != 2 and p.size() != 3:
						return null
					count += 1
					if count > HZPresets3D.MAX_POINTS:
						break
					var one := PackedStringArray()
					for x in p:
						var d = HZPresets3D.parse_num(x)
						if d == null:
							return null
						one.append(HZPresets3D.num(clampf(d, -100000, 100000)))
					out.append(",".join(one))
				return ";".join(out)
			HZPresets3D.CONTOURS:
				if v.is_empty():
					return ""
				var out := PackedStringArray()
				var total := 0
				for c in v.split("|"):
					var one := PackedStringArray()
					var stop := false
					for g in c.split(";"):
						if g.strip_edges().is_empty():
							continue
						var p := HZPresets3D._pieces(g.strip_edges())
						if p.size() != 2:
							return null
						var x = HZPresets3D.parse_num(p[0])
						var y = HZPresets3D.parse_num(p[1])
						if x == null or y == null:
							return null
						total += 1
						if total > HZPresets3D.MAX_CONTOUR_POINTS:
							stop = true
							break
						one.append(HZPresets3D.num(clampf(x, -100000, 100000)) + "," + HZPresets3D.num(clampf(y, -100000, 100000)))
					if one.size() >= 3:
						out.append(";".join(one))
					if stop:
						break
				return "|".join(out)
			HZPresets3D.DATA:
				if v.length() > HZPresets3D.MAX_DATA:
					return null
				for ch in v:
					if not (ch >= "A" and ch <= "Z" or ch >= "a" and ch <= "z" or ch >= "0" and ch <= "9" or ch == "+" or ch == "/" or ch == "="):
						return null
				if v.length() % 4 != 0:
					return null
				return v
			HZPresets3D.COLOUR:
				var p := HZPresets3D._pieces(v)
				if p.size() != 3:
					return null
				var c := []
				for x in p:
					var d = HZPresets3D.parse_num(x)
					if d == null:
						return null
					c.append(clampi(HZPresets3D.jround(d), 0, 255))
				return "%d,%d,%d" % c
		var d = HZPresets3D.parse_num(v)
		if d == null:
			return null
		var f := clampf(d, lo, hi)
		return str(HZPresets3D.jround(f)) if kind == HZPresets3D.INTEGER else HZPresets3D.num(f)


## What a preset is: its id, its newest version and its parameters in order (Recipe3D.Kind)
class Kind:
	var id := ""
	var version := 1
	var params: Array = []

	func param(name: String) -> Param:
		var l := name.to_lower()
		for p in params:
			if p.name.to_lower() == l:
				return p
		return null


## What the list of presets shows of one (Presets3D.Info)
class Info:
	var id := ""
	var layer := ""
	var category := ""
	var look := ""
	## the material preset the made model starts with ("" none: white)
	var material := ""
	var kind: Kind = null


## A recipe (Recipe3D): a preset, its version, its parameters' values in the preset's order and a seed
class Recipe:
	var kind: Kind = null
	var version := 1
	var seed := 1
	var values := {}

	## Every parameter, in the preset's order, then the seed: the form saved
	func canonical() -> String:
		var b := kind.id + "@" + str(version)
		var first := true
		for k in values:
			b += (" " if first else ", ") + str(k) + " " + str(values[k])
			first = false
		return b + " seed " + str(seed)

	func text(name: String) -> String:
		var p := kind.param(name)
		return "" if p == null else str(values.get(p.name, ""))

	func number(name: String) -> float:
		var d = HZPresets3D.parse_num(text(name))
		return 0.0 if d == null else HZPresets3D.f32(d)

	func integer(name: String) -> int:
		return HZPresets3D.jround(number(name))

	func flag(name: String) -> bool:
		return text(name) == "true"

	## a colour parameter, 0xRRGGBB
	func colour(name: String) -> int:
		var p := text(name).split(",")
		return p[0].to_int() << 16 | p[1].to_int() << 8 | p[2].to_int()

	func is_choice(name: String, choice: String) -> bool:
		return text(name).to_lower() == choice.to_lower()

	## a data parameter's bytes (Base64 in the recipe)
	func data(name: String) -> PackedByteArray:
		return Marshalls.base64_to_raw(text(name))

	## a points parameter: each point x,y,z (x,z ones at y = 0)
	func points(name: String) -> Array:
		var t := text(name)
		var out := []
		if t.is_empty():
			return out
		for g in t.split(";"):
			var p := g.split(",")
			var a := p[0].to_float()
			var b := p[1].to_float()
			out.append(Vector3(a, b, p[2].to_float()) if p.size() == 3 else Vector3(a, 0, b))
		return out

	## a contours parameter: each outline's points x,y
	func contours(name: String) -> Array:
		var t := text(name)
		var out := []
		if t.is_empty():
			return out
		for c in t.split("|"):
			var one := []
			for g in c.split(";"):
				var p := g.split(",")
				one.append(Vector2(p[0].to_float(), p[1].to_float()))
			out.append(one)
		return out

	## whether a points parameter has points without a height (x,z)
	func flat_points(name: String) -> bool:
		for g in text(name).split(";"):
			if not g.is_empty() and g.split(",").size() == 2:
				return true
		return false

	## The same recipe with some values changed (name → value; null values left as they are)
	func with_values(changes: Dictionary, new_seed: Variant = null) -> Recipe:
		var r := Recipe.new()
		r.kind = kind
		r.version = version
		r.seed = seed if new_seed == null else int(new_seed)
		r.values = values.duplicate()
		for k in changes:
			var p := kind.param(str(k))
			if p == null or changes[k] == null:
				continue
			var f = p.fit(str(changes[k]))
			if f != null:
				r.values[p.name] = f
		return r


static var _infos := {}
static var _order := PackedStringArray()
static var _makers := {}
static var _loaded := false


static func _load() -> void:
	if _loaded:
		return
	_loaded = true
	var t = null
	if FileAccess.file_exists(TABLE):
		t = JSON.parse_string(FileAccess.get_file_as_string(TABLE))
	if t is Array:
		for e in t:
			if not (e is Dictionary):
				continue
			var i := Info.new()
			i.id = str(e.id)
			i.layer = str(e.get("layer", ""))
			i.category = i.id.substr(0, i.id.find("/"))
			i.look = str(e.get("look", ""))
			i.material = str(e.get("material", ""))
			var k := Kind.new()
			k.id = i.id
			k.version = int(e.get("version", 1))
			k.params = params_of(e.get("params", []))
			i.kind = k
			_infos[i.id] = i
			_order.append(i.id)
	_shape_makers()
	_room_makers()
	HZDecor3D.register(_makers)
	HZFigures3D.register(_makers)
	HZBuild3D.register(_makers)
	HZTown3D.register(_makers)
	HZAuthor3D.register(_makers)


## A preset's parameters as the export's tables have them (GodotPresets3D.params)
static func params_of(table: Array) -> Array:
	var out := []
	for pe in table:
		var p := Param.new()
		p.name = str(pe.name)
		p.kind = int(pe.kind)
		p.lo = float(pe.get("min", 0))
		p.hi = float(pe.get("max", 0))
		p.def = float(pe.get("def", 0))
		p.choices = PackedStringArray(pe.get("choices", []))
		p.def_colour = int(pe.get("colour", 0))
		if pe.has("default"):
			p.default_value = str(pe.default)
		out.append(p)
	return out


static func ids() -> PackedStringArray:
	_load()
	return _order


static func info(id: String) -> Info:
	_load()
	return _infos.get(id.to_lower(), null)


## Whether this runtime makes the preset (HyperZebra has more makers than the Godot runtime yet)
static func has_maker(id: String) -> bool:
	_load()
	return _makers.has(id.to_lower())


## The id at the front of a recipe's text ("room/box" of "room/box@1 width 4"), lower case
static func id_of(text: String) -> String:
	var t := text.strip_edges()
	var end := 0
	while end < t.length() and not (t[end] in [" ", "\t", "\n", "\r", "@", ","]):
		end += 1
	return t.substr(0, end).to_lower()


## A recipe of a text (Recipe3D.parse), or null when its id is no preset. Parameters it does not know, or values that cannot
## be one, are left out (their defaults then) and listed in problems.
static func recipe(text: String, problems: Array = []) -> Recipe:
	_load()
	var t := text.strip_edges()
	var id := id_of(t)
	var inf := info(id)
	if inf == null:
		return null
	return recipe_of(inf.kind, t.substr(mini(t.length(), id.length())), problems)


## The same of a kind, from what follows its id
static func recipe_of(kind: Kind, rest: String, problems: Array = []) -> Recipe:
	var version := kind.version
	if rest.begins_with("@"):
		var e := 1
		while e < rest.length() and rest[e] >= "0" and rest[e] <= "9":
			e += 1
		if e > 1:
			var digits := rest.substr(1, e - 1)
			version = clampi(digits.to_int(), 1, kind.version) if digits.length() < 10 else kind.version
		rest = rest.substr(e)
	return _read(kind, rest, version, problems)


static var _seed_re: RegEx = null


static func _read(kind: Kind, rest: String, version: int, problems: Array) -> Recipe:
	var seed := 1
	var body := rest.strip_edges()
	if _seed_re == null:
		_seed_re = RegEx.create_from_string("(?i)(?:^|[\\s,])seed\\s+(-?\\d+)\\s*$")
	var m := _seed_re.search(body)
	if m != null:
		var ds := m.get_string(1)
		seed = ds.to_int() if ds.trim_prefix("-").length() <= 18 else 1
		body = body.substr(0, m.get_start()).strip_edges()
	if body.begins_with(","):
		body = body.substr(1).strip_edges()
	var given := {}
	var items := []
	if not body.is_empty():
		# (the comma before the seed, "windows 2, seed 1", belongs to no value: Java's split leaves out what is empty at the end)
		for piece in body.rstrip(",").split(","):
			var p := piece.strip_edges()
			var first := p.split(" ", false, 1)[0] if not p.is_empty() else ""
			if not items.is_empty() and (p.is_empty() or kind.param(first) == null and _starts_number(p)):
				items[items.size() - 1] = items[items.size() - 1] + "," + p
			else:
				items.append(p)
	for item in items:
		if item.is_empty():
			continue
		var nv: PackedStringArray = _split_ws(item)
		var p := kind.param(nv[0])
		if p == null:
			problems.append("No parameter " + nv[0] + " in " + kind.id)
			continue
		var v = p.fit(nv[1]) if nv.size() > 1 else ("true" if p.kind == BOOLEAN else ("" if p.kind in [POINTS, CONTOURS, DATA] else null))
		if v == null:
			problems.append(p.name + " cannot be " + (nv[1] if nv.size() > 1 else "empty"))
			continue
		given[p.name] = v
	var r := Recipe.new()
	r.kind = kind
	r.version = version
	r.seed = seed
	for p in kind.params:
		r.values[p.name] = given.get(p.name, p.default_text())
	return r


## a recipe of a kind with its defaults
static func defaults(kind: Kind) -> Recipe:
	return _read(kind, "", kind.version, [])


static func _split_ws(s: String) -> PackedStringArray:
	var t := s.strip_edges()
	var i := 0
	while i < t.length() and not (t[i] in [" ", "\t", "\n", "\r"]):
		i += 1
	if i >= t.length():
		return PackedStringArray([t])
	return PackedStringArray([t.substr(0, i), t.substr(i).strip_edges()])


static func _starts_number(s: String) -> bool:
	var c := s[0] if not s.is_empty() else " "
	return c >= "0" and c <= "9" or c == "-" or c == "." or c == "+"


## the pieces of "a, b c" (split at commas or spaces)
static func _pieces(s: String) -> PackedStringArray:
	return s.replace(",", " ").replace("\t", " ").split(" ", false)


## a number of a text (Double.parseDouble), or null
static func parse_num(s: String) -> Variant:
	var t := s.strip_edges()
	if t.is_valid_int():
		return float(t.to_int())
	if t.is_valid_float():
		var f := t.to_float()
		return f if is_finite(f) else null
	return null


## Java's Math.round of a float
static func jround(v: float) -> int:
	return int(floor(v + 0.5))


static func f32(v: float) -> float:
	return PackedFloat32Array([v])[0]


## A float as Recipe3D.num writes it: a whole number without a point, else the shortest digits that read back as the same float
static func num(v: float) -> String:
	var f := f32(v)
	if f == floor(f) and absf(f) < 1e9:
		return str(int(f))
	for d in range(1, 46):
		var s: String = ("%." + str(d) + "f") % f
		if f32(s.to_float()) == f:
			while s.ends_with("0"):
				s = s.substr(0, s.length() - 1)
			if s.ends_with("."):
				s += "0"
			return s
	return str(f)


# ---------------------------------------------------------------------------------------------- the same numbers everywhere (M2)

## A 64-bit mix (SplitMix64's finaliser)
static func mix(z: int) -> int:
	z = (z ^ ((z >> 30) & 0x3FFFFFFFF)) * _MIX1
	z = (z ^ ((z >> 27) & 0x1FFFFFFFFF)) * _MIX2
	return z ^ ((z >> 31) & 0x1FFFFFFFF)


## 0 ≤ value < 1 from a seed and up to three whole numbers (Recipe3D.hash)
static func hash3(seed: int, a: int, b: int, c: int) -> float:
	var h := mix(seed * GOLDEN + a * _HA + b * _HB + c * _HC)
	return float((h >> 40) & 0xFFFFFF) / 16777216.0


## A small seeded random source (Recipe3D.Rng)
class Rng:
	var state := 0

	func _init(seed: int) -> void:
		state = seed * HZPresets3D.GOLDEN + HZPresets3D._RNG_ADD

	func next() -> int:
		state += HZPresets3D.GOLDEN
		return HZPresets3D.mix(state)

	## 0 ≤ value < 1
	func next_float() -> float:
		return float((next() >> 40) & 0xFFFFFF) / 16777216.0

	func range(lo: float, hi: float) -> float:
		return HZPresets3D.f32(lo + (hi - lo) * next_float())

	func next_int(n: int) -> int:
		return ((next() >> 33) & 0x7FFFFFFF) % maxi(1, n)


# ---------------------------------------------------------------------------------------------- meshes

## A mesh as HyperZebra keeps it (Render3DScene.Mesh): triangles counter-clockwise seen from outside, each in a slot
class HMesh:
	var p := PackedVector3Array()
	var n := PackedVector3Array()
	var uv := PackedVector2Array()
	var idx := PackedInt32Array()
	## each triangle's slot (empty: all in slot 0)
	var tslot := PackedInt32Array()
	## a baked mesh's runs of vertices [from, to, …] whose texture places are in metres
	var metres := PackedInt32Array()

	func vertex_count() -> int:
		return p.size()

	## min x,y,z then max x,y,z
	func bounds() -> Array:
		if p.is_empty():
			return [0.0, 0.0, 0.0, 0.0, 0.0, 0.0]
		var lo := p[0]
		var hi := p[0]
		for v in p:
			lo = Vector3(minf(lo.x, v.x), minf(lo.y, v.y), minf(lo.z, v.z))
			hi = Vector3(maxf(hi.x, v.x), maxf(hi.y, v.y), maxf(hi.z, v.z))
		return [lo.x, lo.y, lo.z, hi.x, hi.y, hi.z]

	## The Godot mesh: a surface a slot that has triangles (slots: at least so many), the triangles turned round to Godot's
	## clockwise; its metadata hz_slots says each surface's slot
	func godot(slots: int) -> ArrayMesh:
		var count := slots
		for s in tslot:
			count = maxi(count, s + 1)
		var per := []
		for s in count:
			per.append(PackedInt32Array())
		for t in idx.size() / 3:
			var s := 0 if tslot.is_empty() else tslot[t]
			var a: PackedInt32Array = per[s]
			a.append(idx[t * 3])
			a.append(idx[t * 3 + 2])
			a.append(idx[t * 3 + 1])
			per[s] = a
		var m := ArrayMesh.new()
		var which := PackedInt32Array()
		for s in count:
			if (per[s] as PackedInt32Array).is_empty():
				continue
			var arrays := []
			arrays.resize(Mesh.ARRAY_MAX)
			arrays[Mesh.ARRAY_VERTEX] = p
			arrays[Mesh.ARRAY_NORMAL] = n
			arrays[Mesh.ARRAY_TEX_UV] = uv
			arrays[Mesh.ARRAY_INDEX] = per[s]
			m.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
			which.append(s)
		m.set_meta("hz_slots", which)
		return m

	## its triangles, three points each, in Godot's order
	func faces() -> PackedVector3Array:
		var out := PackedVector3Array()
		for t in idx.size() / 3:
			out.append(p[idx[t * 3]])
			out.append(p[idx[t * 3 + 2]])
			out.append(p[idx[t * 3 + 1]])
		return out


## Normals made from the faces, smooth where the vertices are shared (Render3DScene.Mesh.computeNormals)
static func compute_normals(p: PackedVector3Array, idx: PackedInt32Array) -> PackedVector3Array:
	var n := PackedVector3Array()
	n.resize(p.size())
	for t in idx.size() / 3:
		var a := idx[t * 3]
		var b := idx[t * 3 + 1]
		var c := idx[t * 3 + 2]
		var u := p[b] - p[a]
		var v := p[c] - p[a]
		var f := Vector3(u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x)
		n[a] += f
		n[b] += f
		n[c] += f
	for i in n.size():
		var l := n[i].length()
		n[i] = n[i] / l if l > 0 else Vector3(0, 1, 0)
	return n


## Gathers the vertices and triangles of a made shape (MeshBuilder3D): a triangle given with the way it faces is turned to face
## that way; the triangles keep HyperZebra's order (the Godot mesh turns them round)
class Builder extends HZShapes3D._Builder:
	## the material slot (0-based) the triangles added now are in
	var slot := 0
	## metres a texture's width covers on boxes and walls
	var uv_metres := 1.0
	var tslot := PackedInt32Array()

	## a b c counter-clockwise seen from its front, kept so
	func triangle(a: int, b: int, c: int) -> void:
		idx.append(a)
		idx.append(b)
		idx.append(c)
		tslot.append(slot)

	func vertex_count() -> int:
		return p.size()

	func position(i: int) -> Vector3:
		return p[i]

	func set_position(i: int, v: Vector3) -> void:
		p[i] = v

	func set_normal(i: int, v: Vector3) -> void:
		n[i] = v

	## a triangle turned to face along f
	func facing(a: int, b: int, c: int, fx: float, fy: float, fz: float) -> void:
		var u := p[b] - p[a]
		var v := p[c] - p[a]
		var nx := u.y * v.z - u.z * v.y
		var ny := u.z * v.x - u.x * v.z
		var nz := u.x * v.y - u.y * v.x
		if nx * fx + ny * fy + nz * fz < 0:
			triangle(a, c, b)
		else:
			triangle(a, b, c)

	## a four-cornered face (corners in order round it) facing along f
	func quadf(a: int, b: int, c: int, d: int, fx: float, fy: float, fz: float) -> void:
		facing(a, b, c, fx, fy, fz)
		facing(a, c, d, fx, fy, fz)

	## A flat rectangle: its centre, two half-edge vectors and the way it faces; uv in metres from u0,v0
	func rect(cx: float, cy: float, cz: float, ax: float, ay: float, az: float, bx: float, by: float, bz: float, fx: float,
			fy: float, fz: float, u0: float, v0: float) -> void:
		var la := sqrt(ax * ax + ay * ay + az * az) * 2 / uv_metres
		var lb := sqrt(bx * bx + by * by + bz * bz) * 2 / uv_metres
		u0 /= uv_metres
		v0 /= uv_metres
		var i0 := vertex(cx - ax - bx, cy - ay - by, cz - az - bz, fx, fy, fz, u0, v0 + lb)
		var i1 := vertex(cx + ax - bx, cy + ay - by, cz + az - bz, fx, fy, fz, u0 + la, v0 + lb)
		var i2 := vertex(cx + ax + bx, cy + ay + by, cz + az + bz, fx, fy, fz, u0 + la, v0)
		var i3 := vertex(cx - ax + bx, cy - ay + by, cz - az + bz, fx, fy, fz, u0, v0)
		quadf(i0, i1, i2, i3, fx, fy, fz)

	## An axis-aligned box from its centre and half sizes (a face whose bit is set in skip left out: 1 +x, 2 -x, 4 +y, 8 -y,
	## 16 +z, 32 -z)
	func box(cx: float, cy: float, cz: float, hx: float, hy: float, hz: float, skip: int = 0) -> void:
		if (skip & 1) == 0:
			rect(cx + hx, cy, cz, 0, 0, -hz, 0, hy, 0, 1, 0, 0, cz + hz, -cy - hy)
		if (skip & 2) == 0:
			rect(cx - hx, cy, cz, 0, 0, hz, 0, hy, 0, -1, 0, 0, -cz + hz, -cy - hy)
		if (skip & 4) == 0:
			rect(cx, cy + hy, cz, hx, 0, 0, 0, 0, -hz, 0, 1, 0, cx - hx, cz - hz)
		if (skip & 8) == 0:
			rect(cx, cy - hy, cz, hx, 0, 0, 0, 0, hz, 0, -1, 0, cx - hx, -cz - hz)
		if (skip & 16) == 0:
			rect(cx, cy, cz + hz, hx, 0, 0, 0, hy, 0, 0, 0, 1, cx - hx, -cy - hy)
		if (skip & 32) == 0:
			rect(cx, cy, cz - hz, -hx, 0, 0, 0, hy, 0, 0, 0, -1, -cx - hx, -cy - hy)

	## Adds another mesh moved, turned and stretched (Math3D.trs: the normals by the same matrix, made unit length again)
	func add(m: HMesh, at: Vector3, q: Quaternion, s: Vector3) -> void:
		var x := q.x
		var y := q.y
		var z := q.z
		var w := q.w
		var c0 := Vector3(1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y)) * s.x
		var c1 := Vector3(2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x)) * s.y
		var c2 := Vector3(2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y)) * s.z
		var base := p.size()
		for i in m.p.size():
			var v := m.p[i]
			var nn := m.n[i]
			var wv := c0 * v.x + c1 * v.y + c2 * v.z + at
			var wn := c0 * nn.x + c1 * nn.y + c2 * nn.z
			var l := wn.length()
			if l > 0:
				wn /= l
			vertex(wv.x, wv.y, wv.z, wn.x, wn.y, wn.z, m.uv[i].x, m.uv[i].y)
		for t in m.idx.size() / 3:
			triangle(base + m.idx[t * 3], base + m.idx[t * 3 + 1], base + m.idx[t * 3 + 2])

	func is_empty() -> bool:
		return idx.is_empty()

	func made_mesh() -> HMesh:
		var m := HMesh.new()
		m.p = p
		m.n = n
		m.uv = uv
		m.idx = idx
		var any := false
		for s in tslot:
			if s != 0:
				any = true
				break
		m.tslot = tslot if any else PackedInt32Array()
		return m

	## the mesh with normals made from the faces (smooth where the vertices are shared)
	func smoothed() -> HMesh:
		var m := made_mesh()
		m.n = HZPresets3D.compute_normals(m.p, m.idx)
		return m


## The turn about an axis (Math3D.quatAxisAngle), identity for no axis
static func qaa(ax: float, ay: float, az: float, degrees: float) -> Quaternion:
	var len := sqrt(ax * ax + ay * ay + az * az)
	if len == 0:
		return Quaternion.IDENTITY
	var h := deg_to_rad(degrees) / 2
	var s := sin(h) / len
	return Quaternion(ax * s, ay * s, az * s, cos(h))


# ---------------------------------------------------------------------------------------------- the five primitives

static func prim_box(hx: float, hy: float, hz: float, segments: int = 1) -> HMesh:
	var b := Builder.new()
	HZShapes3D._box(b, hx, hy, hz, segments)
	return b.made_mesh()


static func prim_plane(hx: float, hz: float, u_repeat: float, v_repeat: float, segments: int = 1) -> HMesh:
	var b := Builder.new()
	HZShapes3D._plane(b, hx, hz, u_repeat, v_repeat, segments)
	return b.made_mesh()


static func prim_sphere(radius: float, slices: int, stacks: int) -> HMesh:
	var b := Builder.new()
	HZShapes3D._sphere(b, radius, slices, stacks)
	return b.made_mesh()


static func prim_cylinder(radius: float, half_height: float, slices: int) -> HMesh:
	var b := Builder.new()
	HZShapes3D._cylinder(b, radius, half_height, slices)
	return b.made_mesh()


static func prim_capsule(radius: float, half_height: float, slices: int, stacks: int) -> HMesh:
	var b := Builder.new()
	HZShapes3D._capsule(b, radius, half_height, slices, stacks)
	return b.made_mesh()


# ---------------------------------------------------------------------------------------------- the made shapes (Shapes3D)

## A cone or a cut cone (top_radius > 0) of height h, with caps
static func cone(radius: float, top_radius: float, h: float, seg: int) -> HMesh:
	seg = maxi(3, seg)
	var b := Builder.new()
	var y0 := -h / 2
	var y1 := h / 2
	var slope := (radius - top_radius) / maxf(1e-6, h)
	var nl := sqrt(1 + slope * slope)
	for i in seg + 1:
		var t := TAU * i / seg
		var s := sin(t)
		var c := cos(t)
		b.vertex(s * radius, y0, c * radius, s / nl, slope / nl, c / nl, float(i) / seg, 1)
		b.vertex(s * top_radius, y1, c * top_radius, s / nl, slope / nl, c / nl, float(i) / seg, 0)
	for i in seg:
		var a := i * 2
		b.quadf(a, a + 2, a + 3, a + 1, sin(TAU * (i + 0.5) / seg), 0, cos(TAU * (i + 0.5) / seg))
	_disc(b, y0, radius, seg, -1)
	if top_radius > 0:
		_disc(b, y1, top_radius, seg, 1)
	return b.made_mesh()


static func _disc(b: Builder, y: float, r: float, seg: int, up: int) -> void:
	var c := b.vertex(0, y, 0, 0, up, 0, 0.5, 0.5)
	var first := b.vertex_count()
	for i in seg + 1:
		var t := TAU * i / seg
		b.vertex(sin(t) * r, y, cos(t) * r, 0, up, 0, 0.5 + 0.5 * sin(t), 0.5 - 0.5 * cos(t))
	for i in seg:
		b.facing(c, first + i, first + i + 1, 0, up, 0)


## A ring lying flat: radius to the middle of the tube, the tube's thickness (its diameter)
static func torus(radius: float, thickness: float, seg: int, sides: int) -> HMesh:
	seg = maxi(3, seg)
	sides = maxi(3, sides)
	var r := thickness / 2
	var b := Builder.new()
	for i in seg + 1:
		var t := TAU * i / seg
		var s := sin(t)
		var c := cos(t)
		for j in sides + 1:
			var u := TAU * j / sides
			var cu := cos(u)
			var su := sin(u)
			b.vertex(s * (radius + r * cu), r * su, c * (radius + r * cu), s * cu, su, c * cu, float(i) / seg, float(j) / sides)
	var row := sides + 1
	for i in seg:
		for j in sides:
			var a := i * row + j
			var c := (i + 1) * row + j
			var t := TAU * (i + 0.5) / seg
			var u := TAU * (j + 0.5) / sides
			b.quadf(a, c, c + 1, a + 1, sin(t) * cos(u), sin(u), cos(t) * cos(u))
	return b.made_mesh()


const _RB_FACES := [[1, 0, 0, 0, 0, -1, 0, 1, 0], [-1, 0, 0, 0, 0, 1, 0, 1, 0], [0, 1, 0, 1, 0, 0, 0, 0, -1],
	[0, -1, 0, 1, 0, 0, 0, 0, 1], [0, 0, 1, 1, 0, 0, 0, 1, 0], [0, 0, -1, -1, 0, 0, 0, 1, 0]]


## A box with rounded edges and corners (corner: their radius)
static func rounded_box(w: float, h: float, d: float, corner: float, seg: int) -> HMesh:
	var hx := w / 2
	var hy := h / 2
	var hz := d / 2
	var c := maxf(0, minf(corner, minf(hx, minf(hy, hz))))
	seg = clampi(seg, 1, 16)
	var b := Builder.new()
	var half := [hx, hy, hz]
	for f in _RB_FACES:
		var ha: float = absf(f[3]) * hx + absf(f[4]) * hy + absf(f[5]) * hz
		var hb: float = absf(f[6]) * hx + absf(f[7]) * hy + absf(f[8]) * hz
		var sa := _stops(ha, c, seg)
		var sb := _stops(hb, c, seg)
		var q := []
		for i in sa.size():
			var row := PackedInt32Array()
			for j in sb.size():
				var x: float = f[0] * half[0] + f[3] * sa[i] + f[6] * sb[j]
				var y: float = f[1] * half[1] + f[4] * sa[i] + f[7] * sb[j]
				var z: float = f[2] * half[2] + f[5] * sa[i] + f[8] * sb[j]
				var ix := clampf(x, -(hx - c), hx - c)
				var iy := clampf(y, -(hy - c), hy - c)
				var iz := clampf(z, -(hz - c), hz - c)
				var dx := x - ix
				var dy := y - iy
				var dz := z - iz
				var l := sqrt(dx * dx + dy * dy + dz * dz)
				var nx: float
				var ny: float
				var nz: float
				if l > 1e-6 and c > 0:
					nx = dx / l
					ny = dy / l
					nz = dz / l
					x = ix + nx * c
					y = iy + ny * c
					z = iz + nz * c
				else:
					nx = f[0]
					ny = f[1]
					nz = f[2]
				row.append(b.vertex(x, y, z, nx, ny, nz, (sa[i] + ha) / (2 * ha), (hb - sb[j]) / (2 * hb)))
			q.append(row)
		for i in sa.size() - 1:
			for j in sb.size() - 1:
				b.quadf(q[i][j], q[i + 1][j], q[i + 1][j + 1], q[i][j + 1], f[0], f[1], f[2])
	return b.made_mesh()


static func _stops(half: float, c: float, seg: int) -> PackedFloat64Array:
	var s := PackedFloat64Array()
	if c <= 0:
		s.append(-half)
		s.append(half)
		return s
	s.resize(seg * 2 + 2)
	for k in seg + 1:
		var a := 1 - cos(PI / 2 * k / seg)
		s[k] = -half + c * a
		s[s.size() - 1 - k] = half - c * a
	return s


## A ramp: its high side at the back (-Z), its low edge at the front (+Z)
static func wedge(w: float, h: float, d: float) -> HMesh:
	var b := Builder.new()
	var hx := w / 2
	var hy := h / 2
	var hz := d / 2
	b.rect(0, -hy, 0, hx, 0, 0, 0, 0, hz, 0, -1, 0, 0, 0)
	b.rect(0, 0, -hz, hx, 0, 0, 0, hy, 0, 0, 0, -1, 0, 0)
	var sl := sqrt(h * h + d * d)
	b.rect(0, 0, 0, hx, 0, 0, 0, hy, -hz, 0, d / sl, h / sl, 0, 0)
	for side in [-1, 1]:
		var a := b.vertex(side * hx, -hy, -hz, side, 0, 0, 0, 1)
		var c := b.vertex(side * hx, -hy, hz, side, 0, 0, 1, 1)
		var e := b.vertex(side * hx, hy, -hz, side, 0, 0, 0, 0)
		b.facing(a, c, e, side, 0, 0)
	return b.made_mesh()


## Steps going up toward the back (-Z)
static func stairs(w: float, h: float, d: float, steps: int) -> HMesh:
	steps = clampi(steps, 1, 64)
	var b := Builder.new()
	var sh := h / steps
	var sd := d / steps
	for i in steps:
		var top := -h / 2 + sh * (i + 1)
		var z_front := d / 2 - sd * i
		var z_back := -d / 2
		b.box(0, (-h / 2 + top) / 2, (z_front + z_back) / 2, w / 2, (top + h / 2) / 2, (z_front - z_back) / 2, 8 if i > 0 else 0)
	return b.made_mesh()


## An arch: two legs and a round top round an opening; thickness = the band's width, depth = through it
static func arch(w: float, h: float, thickness: float, depth: float, seg: int) -> HMesh:
	seg = maxi(4, seg)
	var ro := w / 2
	var ri := maxf(0.01, ro - thickness)
	var y0 := maxf(0, h - ro)
	var hz := depth / 2
	var base := -h / 2
	var n := seg + 3
	var inn := []
	var out := []
	inn.append(Vector2(ri, base))
	out.append(Vector2(ro, base))
	for k in seg + 1:
		var t := PI * k / seg
		inn.append(Vector2(cos(t) * ri, base + y0 + sin(t) * ri))
		out.append(Vector2(cos(t) * ro, base + y0 + sin(t) * ro))
	inn.append(Vector2(-ri, base))
	out.append(Vector2(-ro, base))
	var b := Builder.new()
	for f in [-1, 1]:
		for k in n - 1:
			var a := b.vertex(inn[k].x, inn[k].y, f * hz, 0, 0, f, 0, 0)
			var c := b.vertex(inn[k + 1].x, inn[k + 1].y, f * hz, 0, 0, f, 0, 0)
			var e := b.vertex(out[k + 1].x, out[k + 1].y, f * hz, 0, 0, f, 0, 0)
			var g := b.vertex(out[k].x, out[k].y, f * hz, 0, 0, f, 0, 0)
			b.quadf(a, c, e, g, 0, 0, f)
	for side in 2:
		var pts: Array = inn if side == 0 else out
		for k in n - 1:
			var dx: float = pts[k + 1].x - pts[k].x
			var dy: float = pts[k + 1].y - pts[k].y
			var nx := dy
			var ny := -dx
			var l := sqrt(nx * nx + ny * ny)
			nx /= l
			ny /= l
			if side == 0:
				nx = -nx
				ny = -ny
			var a := b.vertex(pts[k].x, pts[k].y, hz, nx, ny, 0, 0, 0)
			var c := b.vertex(pts[k + 1].x, pts[k + 1].y, hz, nx, ny, 0, 0, 0)
			var e := b.vertex(pts[k + 1].x, pts[k + 1].y, -hz, nx, ny, 0, 0, 0)
			var g := b.vertex(pts[k].x, pts[k].y, -hz, nx, ny, 0, 0, 0)
			b.quadf(a, c, e, g, nx, ny, 0)
	for foot in 2:
		var x0 := ri if foot == 0 else -ro
		var x1 := ro if foot == 0 else -ri
		b.rect((x0 + x1) / 2, base, 0, (x1 - x0) / 2, 0, 0, 0, 0, hz, 0, -1, 0, 0, 0)
	return b.smoothed()


## An upright prism with flat sides
static func prism(radius: float, h: float, sides: int) -> HMesh:
	sides = clampi(sides, 3, 64)
	var b := Builder.new()
	for i in sides:
		var t0 := TAU * i / sides
		var t1 := TAU * (i + 1) / sides
		var tm := (t0 + t1) / 2
		var fx := sin(tm)
		var fz := cos(tm)
		var a := b.vertex(sin(t0) * radius, -h / 2, cos(t0) * radius, fx, 0, fz, float(i) / sides, 1)
		var c := b.vertex(sin(t1) * radius, -h / 2, cos(t1) * radius, fx, 0, fz, float(i + 1) / sides, 1)
		var e := b.vertex(sin(t1) * radius, h / 2, cos(t1) * radius, fx, 0, fz, float(i + 1) / sides, 0)
		var g := b.vertex(sin(t0) * radius, h / 2, cos(t0) * radius, fx, 0, fz, float(i) / sides, 0)
		b.quadf(a, c, e, g, fx, 0, fz)
	_disc(b, -h / 2, radius, sides, -1)
	_disc(b, h / 2, radius, sides, 1)
	return b.made_mesh()


## Half a sphere on its flat side, centred on its bounds (the flat side at -radius/2)
static func hemisphere(radius: float, seg: int) -> HMesh:
	seg = maxi(4, seg)
	var bands := maxi(2, seg / 4)
	var b := Builder.new()
	var base := -radius / 2
	for s in bands + 1:
		var phi := PI / 2 * s / bands
		for i in seg + 1:
			var th := TAU * i / seg
			var nx := sin(phi) * sin(th)
			var ny := cos(phi)
			var nz := sin(phi) * cos(th)
			b.vertex(nx * radius, base + ny * radius, nz * radius, nx, ny, nz, float(i) / seg, float(s) / bands)
	var row := seg + 1
	for s in bands:
		for i in seg:
			var a := s * row + i
			var c := a + row
			var phi := PI / 2 * (s + 0.5) / bands
			var th := TAU * (i + 0.5) / seg
			var fx := sin(phi) * sin(th)
			var fy := cos(phi)
			var fz := sin(phi) * cos(th)
			if s > 0:
				b.facing(a, c, a + 1, fx, fy, fz)
			b.facing(a + 1, c, c + 1, fx, fy, fz)
	_disc(b, base, radius, seg, -1)
	return b.made_mesh()


const _ICO_F := [[0, 11, 5], [0, 5, 1], [0, 1, 7], [0, 7, 10], [0, 10, 11], [1, 5, 9], [5, 11, 4], [11, 10, 2], [10, 7, 6],
	[7, 1, 8], [3, 9, 4], [3, 4, 2], [3, 2, 6], [3, 6, 8], [3, 8, 9], [4, 9, 5], [2, 4, 11], [6, 2, 10], [8, 6, 7], [9, 8, 1]]

static var _geo := {}


## A sphere of near-equal triangles: an icosahedron split detail times
static func geosphere(radius: float, detail: int) -> HMesh:
	detail = clampi(detail, 0, 5)
	var t := (1 + sqrt(5.0)) / 2
	var v0 := [Vector3(-1, t, 0), Vector3(1, t, 0), Vector3(-1, -t, 0), Vector3(1, -t, 0), Vector3(0, -1, t), Vector3(0, 1, t),
		Vector3(0, -1, -t), Vector3(0, 1, -t), Vector3(t, 0, -1), Vector3(t, 0, 1), Vector3(-t, 0, -1), Vector3(-t, 0, 1)]
	var verts := PackedVector3Array()
	for v in v0:
		verts.append(_unit(v))
	var faces: Array = _ICO_F.duplicate(true)
	for d in detail:
		var mid := {}
		var next := []
		for f in faces:
			var a := _midpoint(verts, mid, f[0], f[1])
			var b := _midpoint(verts, mid, f[1], f[2])
			var c := _midpoint(verts, mid, f[2], f[0])
			next.append([f[0], a, c])
			next.append([f[1], b, a])
			next.append([f[2], c, b])
			next.append([a, b, c])
		faces = next
	var b := Builder.new()
	for v in verts:
		b.vertex(v.x * radius, v.y * radius, v.z * radius, v.x, v.y, v.z, 0.5 + atan2(v.x, v.z) / TAU, 0.5 - asin(clampf(v.y, -1, 1)) / PI)
	for f in faces:
		var s: Vector3 = verts[f[0]] + verts[f[1]] + verts[f[2]]
		b.facing(f[0], f[1], f[2], s.x, s.y, s.z)
	return b.made_mesh()


static func _unit(v: Vector3) -> Vector3:
	var l := sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
	return Vector3(v.x / l, v.y / l, v.z / l)


static func _midpoint(verts: PackedVector3Array, mid: Dictionary, a: int, b: int) -> int:
	var key := mini(a, b) * 1000003 + maxi(a, b)
	if mid.has(key):
		return mid[key]
	var p := verts[a]
	var q := verts[b]
	verts.append(_unit(Vector3((p.x + q.x) / 2, (p.y + q.y) / 2, (p.z + q.z) / 2)))
	mid[key] = verts.size() - 1
	return verts.size() - 1


## A star standing up, facing +Z: points, outer and inner radius, thickness
static func star(points: int, radius: float, inner: float, thickness: float) -> HMesh:
	points = clampi(points, 3, 32)
	var pt := []
	for i in points * 2:
		var t := PI * i / points
		var r := radius if (i & 1) == 0 else inner
		pt.append(Vector2(sin(t) * r, cos(t) * r))
	return extrude(pt, thickness)


## A flat outline (points round it) made thick along Z, centred
static func extrude(pt: Array, thickness: float) -> HMesh:
	var n := pt.size()
	var hz := thickness / 2
	var b := Builder.new()
	var min_x := INF
	var max_x := -INF
	var min_y := INF
	var max_y := -INF
	for p in pt:
		min_x = minf(min_x, p.x)
		max_x = maxf(max_x, p.x)
		min_y = minf(min_y, p.y)
		max_y = maxf(max_y, p.y)
	var sx := maxf(1e-6, max_x - min_x)
	var sy := maxf(1e-6, max_y - min_y)
	for f in [-1, 1]:
		var c := b.vertex(0, 0, f * hz, 0, 0, f, (0 - min_x) / sx, (max_y - 0) / sy)
		var first := b.vertex_count()
		for p in pt:
			b.vertex(p.x, p.y, f * hz, 0, 0, f, (p.x - min_x) / sx, (max_y - p.y) / sy)
		for i in n:
			b.facing(c, first + i, first + (i + 1) % n, 0, 0, f)
	for i in n:
		var p: Vector2 = pt[i]
		var q: Vector2 = pt[(i + 1) % n]
		var dx := q.x - p.x
		var dy := q.y - p.y
		var nx := dy
		var ny := -dx
		var l := sqrt(nx * nx + ny * ny)
		nx /= l
		ny /= l
		if nx * (p.x + q.x) + ny * (p.y + q.y) < 0:
			nx = -nx
			ny = -ny
		var a := b.vertex(p.x, p.y, hz, nx, ny, 0, 0, 0)
		var c := b.vertex(q.x, q.y, hz, nx, ny, 0, 1, 0)
		var e := b.vertex(q.x, q.y, -hz, nx, ny, 0, 1, 1)
		var g := b.vertex(p.x, p.y, -hz, nx, ny, 0, 0, 1)
		b.quadf(a, c, e, g, nx, ny, 0)
	return b.made_mesh()


## A cut gem: a flat table on top, the crown down to the girdle, the pavilion to a point
static func gem(radius: float, h: float, facets: int) -> HMesh:
	facets = clampi(facets, 3, 64)
	var b := Builder.new()
	var top := h / 2
	var girdle := h / 2 - h * 0.3
	var tip := -h / 2
	var table := radius * 0.55
	for i in facets:
		var t0 := TAU * i / facets
		var t1 := TAU * (i + 1) / facets
		var tm := (t0 + t1) / 2
		var a := _ring(t0, table, top)
		var c := _ring(t1, table, top)
		var e := _ring(t1, radius, girdle)
		var g := _ring(t0, radius, girdle)
		var fx := sin(tm)
		var fz := cos(tm)
		var nc := _face_normal(a, g, e)
		var ia := b.vertex(a.x, a.y, a.z, nc.x, nc.y, nc.z, 0, 0)
		var ic := b.vertex(c.x, c.y, c.z, nc.x, nc.y, nc.z, 1, 0)
		var ie := b.vertex(e.x, e.y, e.z, nc.x, nc.y, nc.z, 1, 1)
		var ig := b.vertex(g.x, g.y, g.z, nc.x, nc.y, nc.z, 0, 1)
		b.quadf(ia, ic, ie, ig, fx, 0.5, fz)
		var np := _face_normal(g, Vector3(0, tip, 0), e)
		var pg := b.vertex(g.x, g.y, g.z, np.x, np.y, np.z, 0, 0)
		var pe := b.vertex(e.x, e.y, e.z, np.x, np.y, np.z, 1, 0)
		var pt := b.vertex(0, tip, 0, np.x, np.y, np.z, 0.5, 1)
		b.facing(pg, pe, pt, fx, -0.5, fz)
	var c0 := b.vertex(0, top, 0, 0, 1, 0, 0.5, 0.5)
	var first := b.vertex_count()
	for i in facets + 1:
		var p := _ring(TAU * i / facets, table, top)
		b.vertex(p.x, p.y, p.z, 0, 1, 0, 0.5 + p.x / (2 * table), 0.5 - p.z / (2 * table))
	for i in facets:
		b.facing(c0, first + i, first + i + 1, 0, 1, 0)
	return b.made_mesh()


static func _ring(t: float, r: float, y: float) -> Vector3:
	return Vector3(sin(t) * r, y, cos(t) * r)


static func _face_normal(a: Vector3, b: Vector3, c: Vector3) -> Vector3:
	var u := b - a
	var v := c - a
	var nx := u.y * v.z - u.z * v.y
	var ny := u.z * v.x - u.x * v.z
	var nz := u.x * v.y - u.y * v.x
	var l := sqrt(nx * nx + ny * ny + nz * nz)
	if l == 0:
		return Vector3(0, 1, 0)
	var mx := a.x + b.x + c.x
	var mz := a.z + b.z + c.z
	if nx * mx + nz * mz < 0:
		nx = -nx
		ny = -ny
		nz = -nz
	return Vector3(nx / l, ny / l, nz / l)


## A pipe: outer radius, its wall's thickness, height
static func tube(radius: float, wall: float, h: float, seg: int) -> HMesh:
	seg = maxi(3, seg)
	var ri := maxf(0.001, radius - maxf(0.001, wall))
	var b := Builder.new()
	for side in 2:
		var r := radius if side == 0 else ri
		var sgn := 1.0 if side == 0 else -1.0
		var first := b.vertex_count()
		for i in seg + 1:
			var t := TAU * i / seg
			var s := sin(t)
			var c := cos(t)
			b.vertex(s * r, -h / 2, c * r, s * sgn, 0, c * sgn, float(i) / seg, 1)
			b.vertex(s * r, h / 2, c * r, s * sgn, 0, c * sgn, float(i) / seg, 0)
		for i in seg:
			var a := first + i * 2
			var tm := TAU * (i + 0.5) / seg
			b.quadf(a, a + 2, a + 3, a + 1, sin(tm) * sgn, 0, cos(tm) * sgn)
	for end in [-1, 1]:
		var first := b.vertex_count()
		for i in seg + 1:
			var t := TAU * i / seg
			var s := sin(t)
			var c := cos(t)
			b.vertex(s * radius, end * h / 2, c * radius, 0, end, 0, 0.5 + 0.5 * s, 0.5 - 0.5 * c)
			b.vertex(s * ri, end * h / 2, c * ri, 0, end, 0, 0.5 + 0.5 * s * ri / radius, 0.5 - 0.5 * c * ri / radius)
		for i in seg:
			var a := first + i * 2
			b.quadf(a, a + 2, a + 3, a + 1, 0, end, 0)
	return b.made_mesh()


# ---------------------------------------------------------------------------------------------- Kit3D

## Building blocks for the made things (Kit3D): boxes, cylinders, cones, balls and tubes put at a place and turned into one mesh,
## each in a material slot
class Kit:
	var b := Builder.new()

	func slot(s: int) -> Kit:
		b.slot = s
		return self

	## a box from its centre and whole sizes
	func box(cx: float, cy: float, cz: float, w: float, h: float, d: float) -> Kit:
		b.box(cx, cy, cz, w / 2, h / 2, d / 2)
		return self

	## a box standing on y0
	func block(cx: float, y0: float, cz: float, w: float, h: float, d: float) -> Kit:
		return box(cx, y0 + h / 2, cz, w, h, d)

	## a box turned about Y (degrees)
	func box_turned(cx: float, cy: float, cz: float, w: float, h: float, d: float, turn_y: float) -> Kit:
		return mesh(HZPresets3D.prim_box(w / 2, h / 2, d / 2), Vector3(cx, cy, cz), HZPresets3D.qaa(0, 1, 0, turn_y), Vector3.ONE)

	## an upright cylinder from y0 to y0+h
	func cylinder(x: float, y0: float, z: float, r: float, h: float, seg: int) -> Kit:
		return mesh(HZPresets3D.prim_cylinder(r, h / 2, seg), Vector3(x, y0 + h / 2, z), Quaternion.IDENTITY, Vector3.ONE)

	## a cone (or cut cone) from y0 up
	func cone(x: float, y0: float, z: float, r: float, top: float, h: float, seg: int) -> Kit:
		return mesh(HZPresets3D.cone(r, top, h, seg), Vector3(x, y0 + h / 2, z), Quaternion.IDENTITY, Vector3.ONE)

	## a ball, stretched by sx,sy,sz
	func ball(x: float, y: float, z: float, r: float, sx: float, sy: float, sz: float, seg: int) -> Kit:
		return mesh(HZPresets3D.prim_sphere(r, seg, maxi(4, seg / 2)), Vector3(x, y, z), Quaternion.IDENTITY, Vector3(sx, sy, sz))

	## a rod that narrows from ra at a to rb at c
	func rod(a: Vector3, c: Vector3, ra: float, rb: float, seg: int) -> Kit:
		var d := c - a
		var len := sqrt(d.x * d.x + d.y * d.y + d.z * d.z)
		if len < 1e-6:
			return self
		var m := HZPresets3D.prim_cylinder(ra, len / 2, seg) if ra == rb else HZPresets3D.cone(ra, rb, len, seg)
		return mesh(m, (a + c) / 2, HZPresets3D.from_y(d.x / len, d.y / len, d.z / len), Vector3.ONE)

	## a ring lying flat (a torus)
	func ring(x: float, y: float, z: float, radius: float, thickness: float, turn: Quaternion) -> Kit:
		return mesh(HZPresets3D.torus(radius, thickness, 32, 10), Vector3(x, y, z), turn, Vector3.ONE)

	## any mesh at a place, turned and stretched
	func mesh(m: HMesh, at: Vector3, turn: Quaternion, scale: Vector3) -> Kit:
		b.add(m, at, turn, scale)
		return self

	func made_mesh() -> HMesh:
		return b.made_mesh()

	func smooth() -> HMesh:
		return b.smoothed()


## the turn that takes +Y to a unit direction
static func from_y(dx: float, dy: float, dz: float) -> Quaternion:
	var dot := dy
	if dot > 0.99999:
		return Quaternion.IDENTITY
	if dot < -0.99999:
		return qaa(1, 0, 0, 180)
	var ax := dz
	var az := -dx
	var l := sqrt(ax * ax + az * az)
	return qaa(ax / l, 0, az / l, rad_to_deg(acos(clampf(dot, -1, 1))))


## 3D value noise (-1..1) for lumpy things: the same everywhere for the same seed (Kit3D.noise3)
static func noise3(seed: int, x: float, y: float, z: float) -> float:
	var x0 := int(floor(x))
	var y0 := int(floor(y))
	var z0 := int(floor(z))
	var tx := _s(x - x0)
	var ty := _s(y - y0)
	var tz := _s(z - z0)
	var v := 0.0
	for k in 8:
		var ix := x0 + (k & 1)
		var iy := y0 + (k >> 1 & 1)
		var iz := z0 + (k >> 2 & 1)
		var w := ((1 - tx) if (k & 1) == 0 else tx) * ((1 - ty) if (k >> 1 & 1) == 0 else ty) * ((1 - tz) if (k >> 2 & 1) == 0 else tz)
		v += w * (hash3(seed, ix, iy, iz) * 2 - 1)
	return v


static func _s(t: float) -> float:
	return t * t * (3 - 2 * t)


## A lump: a geodesic ball pushed in and out by noise (rocks, bushes, tree crowns), stretched, normals made again
static func lump(seed: int, r: float, bumpy: float, detail: int, sx: float, sy: float, sz: float) -> HMesh:
	var g := geosphere(1, detail)
	var p := g.p.duplicate()
	for i in p.size():
		var v := p[i]
		var nn := noise3(seed, v.x * 1.7, v.y * 1.7, v.z * 1.7) * 0.6 + noise3(seed + 1, v.x * 3.5, v.y * 3.5, v.z * 3.5) * 0.3
		var k := r * (1 + bumpy * nn)
		p[i] = Vector3(v.x * k * sx, v.y * k * sy, v.z * k * sz)
	var m := HMesh.new()
	m.p = p
	m.n = compute_normals(p, g.idx)
	m.uv = g.uv
	m.idx = g.idx
	return m


# ---------------------------------------------------------------------------------------------- what a recipe makes

## A part of a made model: its own node under the model (or under another part) (Presets3D.Part)
class Part:
	var key := ""
	var name := ""
	var number := 0
	## the key of the part it is under, or "": under the model
	var under := ""
	var position := Vector3.ZERO
	## degrees x,y,z
	var rotation := Vector3.ZERO
	var mesh: HMesh = null
	var material := ""
	## a door: turns about its hinge by open (0 to 1)
	var hinge := false
	var hinge_axis := Vector3(0, 1, 0)
	var hinge_angle := -95.0
	## a light, not a model: a point light of this strength (its colour: material as r,g,b)
	var light := 0.0
	var slot_looks := PackedStringArray()
	## a board (width, height in metres): not a node but a button put in the 3D space (a shop's sign); null: none
	var board = null
	## a wheel or a propeller: the axis it spins about ("x", "y" or "z"; "": none) when the node's spin is set
	var spin_axis := ""
	var _godot: ArrayMesh = null

	func godot_mesh() -> ArrayMesh:
		if _godot == null and mesh != null:
			_godot = mesh.godot(1 + slot_looks.size())
		return _godot


## What a recipe makes (Presets3D.Made)
class Made:
	## the model's own mesh (null: it is only its parts')
	var mesh: HMesh = null
	## the material presets of the mesh's other slots (slot 2 first)
	var slot_looks := PackedStringArray()
	var parts: Array = []
	## the look of the model's own material when the recipe chooses it (a figure's skin colour), or null
	var own_look = null
	## drawn with flat faces (a figure's lowpoly style)
	var flat := false
	## a figure's skeleton and clips (HZFigures3D), or null
	var rig = null
	## a texture the preset makes for the model (a terrain's colours by height: 0xRRGGBB, texture_size² of them), or null:
	## texture "preset"
	var texture = null
	var texture_size := 0
	## a dungeon's rooms: each one's middle on the floor (rooms3D), or null
	var rooms = null
	## a ground's heights: (res+1)² points over size × size metres, the middle at 0,0 (height3D), or null
	var heights = null
	var res := 0
	var size := 0.0
	var _godot: ArrayMesh = null
	var _godot_texture: ImageTexture = null

	func _init(m: HMesh = null) -> void:
		mesh = m

	func godot_mesh() -> ArrayMesh:
		if _godot == null and mesh != null:
			_godot = mesh.godot(1 + slot_looks.size())
		return _godot

	## its texture as Godot draws it, or null (Scene3DPresets.presetTexture)
	func godot_texture() -> ImageTexture:
		if _godot_texture == null and texture != null and texture_size > 0:
			var bytes := PackedByteArray()
			bytes.resize(texture_size * texture_size * 3)
			var i := 0
			for c in texture:
				bytes[i] = (c >> 16) & 255
				bytes[i + 1] = (c >> 8) & 255
				bytes[i + 2] = c & 255
				i += 3
			_godot_texture = ImageTexture.create_from_image(Image.create_from_data(texture_size, texture_size, false, Image.FORMAT_RGB8, bytes))
		return _godot_texture

	func part(key: String) -> Part:
		for p in parts:
			if p.key == key:
				return p
		return null

	## a ground's height at x,z in the model (bilinear between the points), NAN off it
	func height_at(x: float, z: float) -> float:
		if heights == null:
			return NAN
		# (float32 steps, as Java's: Vector2's lanes are float32)
		var f := (Vector2(x, z) / size + Vector2(0.5, 0.5)) * res
		if f.x < 0 or f.y < 0 or f.x > res or f.y > res:
			return NAN
		var ix := mini(res - 1, int(f.x))
		var iz := mini(res - 1, int(f.y))
		var t := f - Vector2(ix, iz)
		var w := res + 1
		var ac := Vector2(heights[iz * w + ix], heights[(iz + 1) * w + ix])
		var bd := Vector2(heights[iz * w + ix + 1], heights[(iz + 1) * w + ix + 1])
		var r := (ac + (bd - ac) * t.x) * Vector2(1 - t.y, t.y)
		return Vector2(r.x + r.y, 0).x

	## a point light under a part (or the model), the colour sRGB
	func light(key: String, under: String, at: Vector3, strength: float, rgb: int) -> void:
		var p := Part.new()
		p.key = key
		p.name = "Light"
		p.under = under
		p.position = at
		p.material = "%d,%d,%d" % [rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255]
		p.light = strength
		parts.append(p)


## a Made of Kit3D's mesh and the other slots' looks
static func made_of(k: Kit, looks: Array = []) -> Made:
	var m := Made.new(k.made_mesh())
	for l in looks:
		m.slot_looks.append(str(l))
	return m


static func one(m: HMesh) -> Made:
	return Made.new(m)


static var _cache := {}
static var _cache_order := PackedStringArray()


## What a recipe makes, made once while it is used (null: no maker for it in this runtime)
static func made(r: Recipe) -> Made:
	_load()
	var key := r.canonical()
	if _cache.has(key):
		return _cache[key]
	var m: Made = _baked(key) if r.version >= 2 else null
	if m == null and r.version >= 2:
		m = _nearest(r)
	if m == null:
		var maker = _makers.get(r.kind.id, null)
		if maker == null:
			return null
		m = (maker as Callable).call(r)
	_cache[key] = m
	_cache_order.append(key)
	if _cache_order.size() > 64:
		_forget(_cache[_cache_order[0]])
		_cache.erase(_cache_order[0])
		_cache_order.remove_at(0)
	return m


## A recipe's shape as the export made it (GodotPresets3D: {"recipe", "size", "data": Base64 of a gzipped Dictionary}), or null
## when the project has none
static func _baked(canonical: String) -> Made:
	var path := BAKED + canonical.sha256_text().substr(0, 16) + ".json"
	if not FileAccess.file_exists(path):
		return null
	var t = JSON.parse_string(FileAccess.get_file_as_string(path))
	if not (t is Dictionary) or str(t.get("recipe", "")) != canonical:
		return null
	var raw := Marshalls.base64_to_raw(str(t.data)).decompress(int(t.size), FileAccess.COMPRESSION_GZIP)
	var d = bytes_to_var(raw) if raw.size() == int(t.size) else null
	if not (d is Dictionary):
		push_warning("HyperZebra: %s cannot be read; its preset is made in version 1's shape" % path)
		return null
	var m := Made.new(_baked_mesh(d.mesh))
	m.slot_looks = d.slots
	m.own_look = d.own
	m.flat = d.flat
	for e in d.parts:
		var p := new_part(e.key, e.name, e.number, e.under, e.position, e.rotation, _baked_mesh(e.mesh), e.material, e.hinge)
		p.hinge_axis = e.hinge_axis
		p.hinge_angle = e.hinge_angle
		p.light = e.light
		p.slot_looks = e.slots
		if e.board != null:
			p.board = Vector2(e.board[0], e.board[1])
		p.spin_axis = e.spin
		m.parts.append(p)
	if d.has("rig"):
		m.rig = HZFigures3D.baked(d.rig, m.mesh)
	return m


static var _index = null
## how far a number may be from the baked shape's, of its whole range
const FAR := 0.3


## The baked shape nearest a recipe, brought to its size and colours, or null when none is near: a choice must be the same, a
## number near; seeds not baked take the baked ones in turn (GodotPresets3D.index)
static func _nearest(r: Recipe) -> Made:
	if _index == null:
		_index = JSON.parse_string(FileAccess.get_file_as_string(BAKED + "index.json")) if FileAccess.file_exists(BAKED + "index.json") else {}
		if not (_index is Dictionary):
			_index = {}
	var of = _index.get(r.kind.id, null)
	if not (of is Dictionary):
		return null
	var best := INF
	var found := []
	for e in of.shapes:
		if not e.has("read"):
			e.read = recipe(e.recipe)
		var q: Recipe = e.read
		if q == null or q.version != r.version:
			continue
		var far := _far(r, q, of, e.tints)
		if far > best + 1e-6:
			continue
		if far < best - 1e-6:
			found.clear()
		best = minf(best, far)
		found.append(e)
	if found.is_empty() or best == INF:
		return null
	found.sort_custom(func(a, b): return a.read.seed < b.read.seed)
	var pick: Dictionary = found[posmod(r.seed - 1, found.size())]
	for e in found:
		if e.read.seed == r.seed:
			pick = e
	var from: Recipe = pick.read
	var by := 1.0 if str(of.scale).is_empty() else r.number(of.scale) / from.number(of.scale)
	var same := by == 1.0
	for p in r.kind.params:
		if p.kind == COLOUR and r.text(p.name) != from.text(p.name):
			same = false
	if same: # (thirty birds of thirty seeds: one shape, read once)
		return made(from)
	var m := _baked(from.canonical())
	if m == null:
		return null
	if by != 1.0:
		_scale(m, by)
		if m.rig != null:
			HZFigures3D.retime(m.rig, r, from)
	for t in pick.tints:
		var add := Vector3.ZERO
		for n in t[1]:
			var d := _rgb(r.text(n)) - _rgb(from.text(n))
			add += Vector3(d.x * t[1][n][0], d.y * t[1][n][1], d.z * t[1][n][2])
		if add == Vector3.ZERO:
			continue
		var slot := int(t[0])
		var look := str(m.own_look) if slot < 0 else m.slot_looks[slot]
		var cut := look.rfind(" ")
		var c := _rgb(look.substr(cut + 1)) + add
		look = "%s %d,%d,%d" % [look.substr(0, cut), clampi(jround(c.x), 0, 255), clampi(jround(c.y), 0, 255), clampi(jround(c.z), 0, 255)]
		if slot < 0:
			m.own_look = look
		else:
			m.slot_looks[slot] = look
	return m


static func _rgb(text: String) -> Vector3:
	var c := text.split(",")
	return Vector3(c[0].to_float(), c[1].to_float(), c[2].to_float())


## How far a recipe is from a baked one (INF: another shape)
static func _far(r: Recipe, q: Recipe, of: Dictionary, tints: Array) -> float:
	var far := 0.0
	for p in r.kind.params:
		var a := r.text(p.name)
		var b := q.text(p.name)
		if a == b or p.name in of.apart:
			continue
		match p.kind:
			COLOUR:
				if tints.is_empty():
					return INF
				far += 1e-4
			NUMBER, INTEGER:
				if p.name == of.scale:
					far += 1e-4
					continue
				var d := absf(r.number(p.name) - q.number(p.name)) / maxf(1e-6, p.hi - p.lo)
				if d > FAR:
					return INF
				far += d
			_:
				# (toon is drawn on smooth's shape)
				if p.name == "style" and a != "lowpoly" and b != "lowpoly":
					continue
				return INF
	return far


## A made shape with every length so many times as long
static func _scale(m: Made, by: float) -> void:
	_scale_mesh(m.mesh, by)
	for p in m.parts:
		p.position *= by
		if p.board != null:
			p.board *= by
		_scale_mesh(p.mesh, by)
	if m.rig != null:
		m.rig.scale(by)


static func _scale_mesh(m: HMesh, by: float) -> void:
	if m != null:
		m.p = Transform3D(Basis.from_scale(Vector3(by, by, by)), Vector3.ZERO) * m.p
		for i in range(0, m.metres.size(), 2):
			for v in range(m.metres[i], m.metres[i + 1]):
				m.uv[v] *= by


static func _baked_mesh(d: Variant) -> HMesh:
	if d == null:
		return null
	var m := HMesh.new()
	m.p = d.p
	m.n = d.n
	m.uv = d.uv
	m.idx = d.idx
	m.tslot = d.tslot
	m.metres = d.metres
	return m


## What was made, put away: the game is closing (HZ._exit_tree)
static func clear() -> void:
	for m in _cache.values():
		_forget(m)
	_cache.clear()
	_cache_order.clear()
	_index = null


## A figure's scene kept to copy (out of the tree) freed: made again if it is wanted after all
static func _forget(m: Made) -> void:
	var rig = m.rig if m != null else null
	if rig == null:
		return
	var sc = rig.get("_scene")
	if sc == null:
		return
	# (first: a shape may be in the cache for several recipes, and a freed node is no longer null nor a Node)
	rig.set("_scene", null)
	rig.set("_model", {})
	if is_instance_valid(sc) and sc is Node and not (sc as Node).is_inside_tree():
		(sc as Node).free()


## The material preset a recipe's model starts with (Presets3D.materialFor)
static func material_for(r: Recipe) -> String:
	if r.kind.id == "ground/plane":
		return {"dirt": "ground/dirt", "sand": "ground/sand", "asphalt": "ground/asphalt", "tiles": "interior/tiles",
			"cobblestone": "stone/cobblestone", "snow": "ground/snow", "grid": "ground/grid"}.get(r.text("look"), "ground/grass")
	var colour := r.kind.param("color")
	if colour != null and colour.kind == CHOICE and r.kind.id.begins_with("vehicle/"):
		return "paint/" + r.text("color")
	var i := info(r.kind.id)
	if i != null and i.material.is_empty():
		var m := made(r)
		if m != null and m.own_look != null:
			return str(m.own_look)
	return "" if i == null else i.material


## a part's name in the user's language (International.tc "3d part")
static func part_name(en: String) -> String:
	return HZ._t(en, PART_NAMES_JA.get(en, en))


# ---------------------------------------------------------------------------------------------- the shape presets

static func _shape_makers() -> void:
	_makers["shape/box"] = func(r: Recipe) -> Made: return one(prim_box(r.number("width") / 2, r.number("height") / 2, r.number("depth") / 2))
	_makers["shape/sphere"] = func(r: Recipe) -> Made: return one(prim_sphere(r.number("radius"), r.integer("segments"), maxi(2, r.integer("segments") / 2)))
	_makers["shape/cylinder"] = func(r: Recipe) -> Made: return one(prim_cylinder(r.number("radius"), r.number("height") / 2, r.integer("segments")))
	_makers["shape/capsule"] = func(r: Recipe) -> Made: return one(prim_capsule(r.number("radius"), maxf(0, r.number("height") / 2 - r.number("radius")), r.integer("segments"), 8))
	_makers["shape/plane"] = func(r: Recipe) -> Made: return one(prim_plane(r.number("width") / 2, r.number("depth") / 2, 1, 1))
	_makers["shape/cone"] = func(r: Recipe) -> Made: return one(cone(r.number("radius"), r.number("topradius"), r.number("height"), r.integer("segments")))
	_makers["shape/torus"] = func(r: Recipe) -> Made: return one(torus(r.number("radius"), r.number("thickness"), r.integer("segments"), r.integer("sides")))
	_makers["shape/roundbox"] = func(r: Recipe) -> Made: return one(rounded_box(r.number("width"), r.number("height"), r.number("depth"), r.number("corner"), r.integer("segments")))
	_makers["shape/wedge"] = func(r: Recipe) -> Made: return one(wedge(r.number("width"), r.number("height"), r.number("depth")))
	_makers["shape/stairs"] = func(r: Recipe) -> Made: return one(stairs(r.number("width"), r.number("height"), r.number("depth"), r.integer("steps")))
	_makers["shape/arch"] = func(r: Recipe) -> Made: return one(arch(r.number("width"), r.number("height"), r.number("thickness"), r.number("depth"), r.integer("segments")))
	_makers["shape/prism"] = func(r: Recipe) -> Made: return one(prism(r.number("radius"), r.number("height"), r.integer("sides")))
	_makers["shape/hemisphere"] = func(r: Recipe) -> Made: return one(hemisphere(r.number("radius"), r.integer("segments")))
	_makers["shape/geosphere"] = func(r: Recipe) -> Made: return one(geosphere(r.number("radius"), r.integer("detail")))
	_makers["shape/star"] = func(r: Recipe) -> Made: return one(star(r.integer("points"), r.number("radius"), r.number("inner"), r.number("thickness")))
	_makers["shape/gem"] = func(r: Recipe) -> Made: return one(gem(r.number("radius"), r.number("height"), r.integer("facets")))
	_makers["shape/tube"] = func(r: Recipe) -> Made: return one(tube(r.number("radius"), r.number("wall"), r.number("height"), r.integer("segments")))
	_makers["ground/plane"] = func(r: Recipe) -> Made:
		var w := r.number("width")
		var d := r.number("depth")
		var tile := r.number("tile")
		return one(prim_plane(w / 2, d / 2, w / tile, d / tile))
	_makers["ground/water"] = func(r: Recipe) -> Made:
		var w := r.number("width")
		var d := r.number("depth")
		var tile := r.number("tile")
		return one(prim_plane(w / 2, d / 2, w / tile, d / tile))


# ---------------------------------------------------------------------------------------------- parts

## A part of a made model (Presets3D.Part's constructor); under "": under the model
static func new_part(key: String, name: String, number: int, under: String, position: Vector3, rotation: Vector3, mesh: HMesh,
		material: String, hinge: bool = false) -> Part:
	var p := Part.new()
	p.key = key
	p.name = name
	p.number = number
	p.under = under
	p.position = position
	p.rotation = rotation
	p.mesh = mesh
	p.material = material
	p.hinge = hinge
	return p


## The numbers in a float's steps (Java's float arithmetic where a choice turns on it: a hole's edges meeting, a count): a few
## sums of floats rounded as a float is
static func fsub(a: float, b: float) -> float:
	return f32(a - b)


static func fadd(a: float, b: float) -> float:
	return f32(a + b)


static func fmul(a: float, b: float) -> float:
	return f32(a * b)


static func fdiv(a: float, b: float) -> float:
	return f32(a / b)


## the distance between two points as a float (Build3D.dist)
static func fdist(a: Vector3, b: Vector3) -> float:
	var x := f32(a.x - b.x)
	var y := f32(a.y - b.y)
	var z := f32(a.z - b.z)
	return f32(sqrt(f32(f32(f32(x * x) + f32(y * y)) + f32(z * z))))


## numbers sorted, each once (a TreeSet of floats)
static func sorted_set(values: Array) -> Array:
	var v := values.duplicate()
	v.sort()
	var out := []
	for x in v:
		if out.is_empty() or out[out.size() - 1] != x:
			out.append(x)
	return out


## Sorted keeping the order of equal ones (Java's List.sort): less(a, b) says a goes first
static func stable_sort(items: Array, less: Callable) -> Array:
	var tagged := []
	for i in items.size():
		tagged.append([items[i], i])
	tagged.sort_custom(func(a, b) -> bool: return less.call(a[0], b[0]) or not less.call(b[0], a[0]) and a[1] < b[1])
	var out := []
	for t in tagged:
		out.append(t[0])
	return out


# ---------------------------------------------------------------------------------------------- rooms (Presets3D)

const FLOORS := ["wood", "tiles", "carpet", "stone", "concrete", "grass"]
const WALL_KEYS := ["north", "south", "east", "west"]
const WALL_NAMES := ["North Wall", "South Wall", "East Wall", "West Wall"]


static func floor_look(f: String) -> String:
	match f:
		"tiles":
			return "interior/tiles"
		"carpet":
			return "interior/carpet"
		"stone":
			return "stone/cobblestone"
		"concrete":
			return "stone/concrete"
		"grass":
			return "ground/grass"
	return "wood/planks"


static func wall_look(w: String) -> String:
	match w:
		"brick":
			return "stone/brick"
		"wood":
			return "wood/panels"
		"concrete":
			return "stone/concrete"
		"stone":
			return "stone/rock"
		"wallpaper":
			return "interior/wallpaper"
	return "interior/plaster"


static func _room_makers() -> void:
	_makers["room/box"] = room
	_makers["room/openings"] = room
	_makers["room/corridor"] = corridor
	_makers["room/stage"] = stage
	_makers["ground/terrain"] = terrain
	_makers["ground/island"] = terrain


## A wall of length × height standing on y = 0 along X, its inside face at +Z (toward the room) at z = +thickness/2, with holes
## (each [x from the wall's middle, y from the floor, width, height]); the outside face too when outside. Its texture runs in
## metres along the wall (Presets3D.wall).
static func wall(length: float, height: float, thickness: float, holes: Array, outside: bool, uv_metres: float) -> HMesh:
	var b := Builder.new()
	b.uv_metres = uv_metres
	length = f32(length)
	height = f32(height)
	var hz := f32(thickness / 2)
	var hx := f32(length / 2)
	# break the face where holes start and end; cells outside every hole are wall
	var xs := [-hx, hx]
	var ys := [0.0, height]
	var edges := []
	for h in holes:
		var e := _hole_edges(h, hx, height)
		edges.append(e)
		xs.append(e[0])
		xs.append(e[1])
		ys.append(e[2])
		ys.append(e[3])
	var X := sorted_set(xs)
	var Y := sorted_set(ys)
	for side in (2 if outside else 1):
		var z := hz if side == 0 else -hz
		var fz := 1.0 if side == 0 else -1.0
		for i in X.size() - 1:
			for j in Y.size() - 1:
				var cx := f32((X[i] + X[i + 1]) / 2)
				var cy := f32((Y[j] + Y[j + 1]) / 2)
				if _in_hole(holes, cx, cy):
					continue
				var ax := f32((X[i + 1] - X[i]) / 2)
				var by := f32((Y[j + 1] - Y[j]) / 2)
				if ax <= 0 or by <= 0:
					continue
				b.rect(cx, cy, z, ax, 0, 0, 0, by, 0, 0, 0, fz, (X[i] if side == 0 else -X[i + 1]) + hx, height - Y[j + 1])
	# the sides of each hole, across the wall
	for e in edges:
		var x0: float = e[0]
		var x1: float = e[1]
		var y0: float = e[2]
		var y1: float = e[3]
		var my := (y0 + y1) / 2
		var mx := (x0 + x1) / 2
		b.rect(x0, my, 0, 0, 0, hz, 0, (y1 - y0) / 2, 0, 1, 0, 0, 0, 0)
		b.rect(x1, my, 0, 0, 0, -hz, 0, (y1 - y0) / 2, 0, -1, 0, 0, 0, 0)
		if y1 < height:
			b.rect(mx, y1, 0, (x1 - x0) / 2, 0, 0, 0, 0, hz, 0, -1, 0, 0, 0)
		if y0 > 0:
			b.rect(mx, y0, 0, (x1 - x0) / 2, 0, 0, 0, 0, -hz, 0, 1, 0, 0, 0)
	b.rect(0, height, 0, hx, 0, 0, 0, 0, -hz, 0, 1, 0, 0, 0) # its top
	if outside:
		b.rect(-hx, height / 2, 0, 0, 0, -hz, 0, height / 2, 0, -1, 0, 0, 0, 0)
		b.rect(hx, height / 2, 0, 0, 0, hz, 0, height / 2, 0, 1, 0, 0, 0, 0)
	return b.made_mesh()


## a hole's edges in the wall: x0, x1, y0, y1
static func _hole_edges(h: Array, hx: float, height: float) -> Array:
	var half := f32(h[2] / 2)
	return [maxf(-hx, f32(h[0] - half)), minf(hx, f32(h[0] + half)), maxf(0, h[1]), minf(height, f32(h[1] + h[3]))]


static func _in_hole(holes: Array, x: float, y: float) -> bool:
	for h in holes:
		var half := f32(h[2] / 2)
		if x > f32(h[0] - half) and x < f32(h[0] + half) and y > h[1] and y < f32(h[1] + h[3]):
			return true
	return false


## The four walls' places: the length along it, centre x, z and turn about Y (its inside face toward the room)
static func _wall_places(w: float, d: float, t: float, outside: bool) -> Array:
	var ext := f32(2 * t) if outside else 0.0
	var hw := f32(f32(w / 2) + f32(t / 2))
	var hd := f32(f32(d / 2) + f32(t / 2))
	return [[f32(w + ext), 0.0, -hd, 0.0], [f32(w + ext), 0.0, hd, 180.0], [d, hw, 0.0, -90.0], [d, -hw, 0.0, 90.0]]


static func room(r: Recipe) -> Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var t := r.number("wall")
	var outside := r.flag("outside")
	var openings := r.kind.id == "room/openings"
	var m := Made.new()
	var floor := floor_look(r.text("floor"))
	var walls := wall_look(r.text("walls"))
	var ext := f32(2 * t) if outside else 0.0
	var fb := Builder.new()
	fb.uv_metres = 2
	fb.box(0, -0.05, 0, (w + ext) / 2, 0.05, (d + ext) / 2, 0 if outside else ~4)
	m.parts.append(new_part("floor", "Floor", 0, "", Vector3.ZERO, Vector3.ZERO, fb.made_mesh(), floor))
	if r.flag("ceiling"):
		var cb := Builder.new()
		cb.uv_metres = 2
		cb.rect(0, 0, 0, (w + ext) / 2, 0, 0, 0, 0, (d + ext) / 2, 0, -1, 0, 0, 0)
		if outside:
			cb.rect(0, t, 0, (w + ext) / 2, 0, 0, 0, 0, -(d + ext) / 2, 0, 1, 0, 0, 0)
		m.parts.append(new_part("ceiling", "Ceiling", 0, "", Vector3(0, h, 0), Vector3.ZERO, cb.made_mesh(), "interior/plaster"))
	if r.flag("lamp"):
		# a lamp in the middle of the ceiling, with its light just under it (bright enough for the corners)
		var lb := Builder.new()
		lb.add(hemisphere(0.18, 24), Vector3(0, -0.045, 0), qaa(1, 0, 0, 180), Vector3.ONE)
		m.parts.append(new_part("lamp", "Lamp", 0, "", Vector3(0, h, 0), Vector3.ZERO, lb.made_mesh(), "glow/warm"))
		var reach := sqrt(w * w / 4 + d * d / 4 + h * h)
		m.light("lamp-light", "lamp", Vector3(0, -0.25, 0), maxf(3, reach * reach * 0.55), 0xFFE6C8)
	var places := _wall_places(w, d, t, outside)
	var door_wall := r.text("door") if openings else "none"
	var window_wall := r.text("windowwall") if openings else "none"
	for k in 4:
		var pl: Array = places[k]
		var holes := []
		var inner := w if k < 2 else d # (the room's own length of this wall: its holes stay inside it)
		if WALL_KEYS[k] == door_wall:
			var dw := minf(r.number("doorwidth"), f32(inner - f32(0.2)))
			var dh := minf(r.number("doorheight"), f32(h - f32(0.05)))
			# a door and a window on one wall: the door at the side
			var dx := 0.0
			if WALL_KEYS[k] == window_wall and r.integer("windows") > 0:
				dx = -f32(f32(f32(inner / 2) - f32(dw / 2)) - f32(0.3))
			holes.append([dx, 0.0, dw, dh])
			_door(m, WALL_KEYS[k], pl, dx, dw, dh, t)
		if WALL_KEYS[k] == window_wall:
			var count := r.integer("windows")
			var ww := r.number("windowwidth")
			var wh := r.number("windowheight")
			var sill := r.number("sill")
			wh = maxf(f32(0.1), minf(wh, f32(f32(h - sill) - f32(0.1))))
			var from := -f32(inner / 2)
			var to := f32(inner / 2)
			if not holes.is_empty():
				var dh: Array = holes[0]
				from = f32(f32(dh[0] + f32(dh[2] / 2)) + f32(0.2))
			var span := f32(to - from)
			if count > 0:
				ww = minf(ww, f32(f32(span / count) - f32(0.2)))
			if ww > f32(0.1):
				for i in count:
					var x := f32(from + f32(f32(span * f32(i + 0.5)) / count))
					holes.append([x, sill, ww, wh])
					_window(m, WALL_KEYS[k], i + 1, pl, x, sill, ww, wh, t)
		m.parts.append(new_part("wall-" + WALL_KEYS[k], WALL_NAMES[k], 0, "", Vector3(pl[1], 0, pl[2]), Vector3(0, pl[3], 0),
			wall(pl[0], h, t, holes, outside, 1.5), walls))
	return m


## A door in a wall: its frame (round the opening) and its leaf, turning on hinges at its left (seen from inside)
static func _door(m: Made, wall_key: String, pl: Array, x: float, w: float, h: float, t: float) -> void:
	var trim := 0.06
	var depth := t + 0.05
	var fb := Builder.new()
	fb.box(-w / 2 - trim / 2, h / 2, 0, trim / 2, h / 2, depth / 2)
	fb.box(w / 2 + trim / 2, h / 2, 0, trim / 2, h / 2, depth / 2)
	fb.box(0, h + trim / 2, 0, w / 2 + trim, trim / 2, depth / 2)
	var frame := "door-" + wall_key
	m.parts.append(new_part(frame, "Door Frame", 0, "", _on_wall(pl, x, 0), Vector3(0, pl[3], 0), fb.made_mesh(), "wood/dark"))
	var lb := Builder.new()
	var lt := 0.04
	lb.box(w / 2, h / 2, 0, w / 2 - 0.005, h / 2 - 0.005, lt / 2)
	m.parts.append(new_part(frame + "-leaf", "Door", 0, frame, Vector3(-w / 2, 0, 0), Vector3.ZERO, lb.made_mesh(), "wood/light", true))
	m.parts.append(new_part(frame + "-knob", "Door Knob", 0, frame + "-leaf", Vector3(w - 0.08, 1.0, lt / 2 + 0.03), Vector3.ZERO,
		prim_sphere(0.03, 16, 8), "metal/brass"))


## A window: its frame and the glass in it
static func _window(m: Made, wall_key: String, number: int, pl: Array, x: float, sill: float, w: float, h: float, t: float) -> void:
	var trim := 0.05
	var depth := t + 0.05
	var fb := Builder.new()
	fb.box(-w / 2 + trim / 2, sill + h / 2, 0, trim / 2, h / 2, depth / 2)
	fb.box(w / 2 - trim / 2, sill + h / 2, 0, trim / 2, h / 2, depth / 2)
	fb.box(0, sill + trim / 2, 0, w / 2, trim / 2, depth / 2)
	fb.box(0, sill + h - trim / 2, 0, w / 2, trim / 2, depth / 2)
	fb.box(0, sill + h / 2, 0, trim / 4, h / 2 - trim, depth / 4) # the bar down the middle
	var key := "window-" + wall_key + "-" + str(number)
	m.parts.append(new_part(key, "Window", number, "", _on_wall(pl, x, 0), Vector3(0, pl[3], 0), fb.made_mesh(), "plastic/white"))
	var gb := Builder.new()
	gb.box(0, sill + h / 2, 0, w / 2 - trim, h / 2 - trim, 0.004)
	m.parts.append(new_part(key + "-glass", "Glass", number, key, Vector3.ZERO, Vector3.ZERO, gb.made_mesh(), "glass"))


## A point on a wall's middle line (x along it) in the room
static func _on_wall(pl: Array, x: float, y: float) -> Vector3:
	var a := deg_to_rad(pl[3])
	return Vector3(pl[1] + x * cos(a), y, pl[2] - x * sin(a))


static func corridor(r: Recipe) -> Made:
	var shape := r.text("shape")
	var len := r.number("length")
	var w := r.number("width")
	var h := r.number("height")
	var t := r.number("wall")
	var ends := r.flag("ends")
	# arms from the middle square: north, south, east, west
	var arm: Array = {"l": [true, false, true, false], "t": [false, true, true, true], "cross": [true, true, true, true]}.get(shape,
		[true, true, false, false])
	var arm_len := maxf(f32(0.1), f32(f32(len / 2) - f32(w / 2)))
	var m := Made.new()
	var fb := Builder.new()
	fb.uv_metres = 2
	var cb := Builder.new()
	cb.uv_metres = 2
	fb.box(0, -0.05, 0, w / 2, 0.05, w / 2, ~4)
	cb.rect(0, h, 0, w / 2, 0, 0, 0, 0, w / 2, 0, -1, 0, 0, 0)
	var dirs := [[0, -1], [0, 1], [1, 0], [-1, 0]] # north -Z, south +Z, east +X, west -X
	var walls := [] # length, x, z, turn
	var side := f32(f32(w / 2) + f32(t / 2))
	for a in 4:
		var dx: int = dirs[a][0]
		var dz: int = dirs[a][1]
		var across := (-90.0 if dx > 0 else 90.0) if dx != 0 else (0.0 if dz < 0 else 180.0)
		if arm[a]:
			var mid := f32(f32(w / 2) + f32(arm_len / 2))
			var cx := f32(dx * mid)
			var cz := f32(dz * mid)
			var hx := f32(arm_len / 2) if dx != 0 else f32(w / 2)
			var hz := f32(arm_len / 2) if dz != 0 else f32(w / 2)
			fb.box(cx, -0.05, cz, hx, 0.05, hz, ~4)
			cb.rect(cx, h, cz, hx, 0, 0, 0, 0, hz, 0, -1, 0, 0, 0)
			# its two side walls
			for s in [-1, 1]:
				var sx := f32(s * side) if dz != 0 else cx
				var sz := f32(s * side) if dx != 0 else cz
				var turn := (90.0 if s < 0 else -90.0) if dz != 0 else (0.0 if s < 0 else 180.0)
				walls.append([arm_len, sx, sz, turn])
			if ends:
				var e := f32(f32(f32(w / 2) + arm_len) + f32(t / 2))
				walls.append([w, f32(dx * e), f32(dz * e), across])
		else:
			# no arm: a wall across that side of the middle square
			walls.append([w, f32(dx * side), f32(dz * side), across])
	m.parts.append(new_part("floor", "Floor", 0, "", Vector3.ZERO, Vector3.ZERO, fb.made_mesh(), floor_look(r.text("floor"))))
	if r.flag("ceiling"):
		m.parts.append(new_part("ceiling", "Ceiling", 0, "", Vector3.ZERO, Vector3.ZERO, cb.made_mesh(), "interior/plaster"))
	var look := wall_look(r.text("walls"))
	for k in walls.size():
		var wl: Array = walls[k]
		m.parts.append(new_part("wall-" + str(k + 1), "Wall", k + 1, "", Vector3(wl[1], 0, wl[2]), Vector3(0, wl[3], 0),
			wall(wl[0], h, t, [], false, 1.5), look))
	return m


static func stage(r: Recipe) -> Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var round_stage := r.is_choice("shape", "round")
	var m := Made.new()
	var floor: HMesh
	if round_stage:
		var b := Builder.new()
		b.add(prim_cylinder(1, 0.5, 64), Vector3(0, h / 2, 0), Quaternion.IDENTITY, Vector3(w / 2, maxf(0.001, h), d / 2))
		floor = b.made_mesh()
	else:
		var b := Builder.new()
		b.uv_metres = 2
		b.box(0, h / 2, 0, w / 2, maxf(0.0005, h / 2), d / 2)
		floor = b.made_mesh()
	m.parts.append(new_part("floor", "Stage", 0, "", Vector3.ZERO, Vector3.ZERO, floor, floor_look(r.text("floor"))))
	if r.flag("backdrop"):
		# a back wall that bends down into the floor: no edge to be seen behind what stands on the stage
		var bh := r.number("backheight")
		var rad := minf(1.5, bh / 2)
		var b := Builder.new()
		var seg := 12
		var prof := [] # y, z along the profile from the floor's front of the curve up the back
		for i in seg + 1:
			var a := PI / 2 * i / seg
			prof.append(Vector2(rad - cos(a) * rad, -d / 2 + rad - sin(a) * rad))
		prof.append(Vector2(bh, -d / 2))
		var hx := w / 2
		var idx := []
		for i in prof.size():
			var p: Vector2 = prof[i]
			var v := 1 - float(i) / (prof.size() - 1)
			idx.append([b.vertex(-hx, h + p.x, p.y, 0, 0, 1, 0, v), b.vertex(hx, h + p.x, p.y, 0, 0, 1, 1, v)])
		for i in prof.size() - 1:
			var p: Vector2 = prof[i]
			var q: Vector2 = prof[i + 1]
			var dy := q.x - p.x
			var dz := q.y - p.y
			# facing the stage: up and toward +Z
			b.quadf(idx[i][0], idx[i][1], idx[i + 1][1], idx[i + 1][0], 0, -dz, dy)
		m.parts.append(new_part("backdrop", "Backdrop", 0, "", Vector3.ZERO, Vector3.ZERO, b.smoothed(), "interior/plaster"))
	return m


# ---------------------------------------------------------------------------------------------- hills (Presets3D.terrain)

static func terrain(r: Recipe) -> Made:
	var island := r.kind.id == "ground/island"
	var size := r.number("size")
	var height := r.number("height")
	var rough := r.number("roughness")
	var res := r.integer("resolution")
	var hills := maxi(1, jround(r.number("hills")))
	var oct := r.integer("octaves")
	var fx := r.number("flatx")
	var fz := r.number("flatz")
	var fr := r.number("flatradius")
	var seed := r.seed
	var w := res + 1
	var hs := PackedFloat32Array()
	hs.resize(w * w)
	# the flat place's height: the hills' there, so it is not a pit or a mesa
	var flat_h := f32(_sample(seed, f32(f32(fx / size) + 0.5), f32(f32(fz / size) + 0.5), hills, oct, rough) * height)
	for j in w:
		for i in w:
			var u := f32(float(i) / res)
			var v := f32(float(j) / res)
			var x := f32(f32(u - 0.5) * size)
			var z := f32(f32(v - 0.5) * size)
			# (float32 steps, as Java's: f32, or a Vector's float32 lanes)
			var hgt := f32(_sample(seed, u, v, hills, oct, rough) * height)
			if island:
				var d := Vector2(u, v) - Vector2(0.5, 0.5)
				d *= d
				var dist := f32(sqrt(f32(d.x + d.y))) * 2 # 0 in the middle, 1 at the edge's middle
				var fall := f32(1 - _smoothstep(f32(0.45), f32(0.95), dist))
				var ab := Vector2(hgt, height) * Vector2(0.7, 0.45) * fall
				hgt = f32(f32(ab.x + ab.y) - f32(f32(height * f32(0.25)) * f32(1 - fall)))
			if fr > 0:
				var d := Vector2(x, z) - Vector2(fx, fz)
				d *= d
				var dd := f32(sqrt(f32(d.x + d.y)))
				var k := f32(1 - _smoothstep(fr, f32(f32(fr * f32(1.6)) + 1), dd))
				var target := maxf(flat_h, f32(height * f32(0.3))) if island else flat_h
				hgt = f32(hgt + f32(f32(target - hgt) * k))
			hs[j * w + i] = hgt
	var b := Builder.new()
	var step2 := f32(f32(size / res) * 2)
	for j in w:
		for i in w:
			var uv := Vector2(float(i) / res, float(j) / res)
			var xz := (uv - Vector2(0.5, 0.5)) * size
			var n := (Vector2(hs[j * w + maxi(0, i - 1)], hs[maxi(0, j - 1) * w + i]) - Vector2(hs[j * w + mini(res, i + 1)], hs[mini(res, j + 1) * w + i])) / step2
			var len := f32(sqrt(f32(f32(f32(n.x * n.x) + 1) + f32(n.y * n.y))))
			b.vertex(xz.x, hs[j * w + i], xz.y, f32(n.x / len), f32(1 / len), f32(n.y / len), uv.x, uv.y)
	for j in res:
		for i in res:
			var a := j * w + i
			b.quadf(a, a + w, a + w + 1, a + 1, 0, 1, 0)
	var m := Made.new(b.made_mesh())
	m.heights = hs
	m.res = res
	m.size = size
	if r.flag("colours"):
		m.texture_size = 512
		m.texture = _terrain_colours(m, seed, size, res, height, r.number("waterlevel"))
	return m


## a terrain's colours by height: sand by the water, rock on steep sides, snow on the tops, grass (ts × ts, 0xRRGGBB).
## Java works these out in 32-bit floats, and a colour or a kind of ground on an edge goes one way or the other by the last
## bit: here every step is one float32 step too (a Vector's lanes are float32: the three heights a pixel reads in one
## Vector4, the noise's three octaves in another; Vector2(v, 0).x rounds a sum to float32), so every pixel is HyperZebra's.
static func _terrain_colours(m: Made, seed: int, size: float, res: int, height: float, water: float) -> PackedInt32Array:
	var ts := 512
	var px := PackedInt32Array()
	px.resize(ts * ts)
	var hs: PackedFloat32Array = m.heights
	var lo := INF
	var hi := -INF
	for hv in hs:
		lo = minf(lo, hv)
		hi = maxf(hi, hv)
	var w := res + 1
	var step := f32(size / res)
	var sand := f32(f32(water + f32(f32(f32(0.3) * height) / 10)) + f32(0.2))
	var rock := f32(1.1)
	var snow := f32(0.85)
	var span := maxf(f32(1e-3), f32(hi - lo))
	var lo05 := Vector2(lo, 0.5)
	var span1 := Vector2(span, 1)
	var one_k08 := Vector2(1, 0.08)
	var k0804 := Vector2(0.8, 0.4)
	var mixes := [] # [from, to − from] of sand, rock, snow, grass
	for pair in [[0xD8C89A, 0xC2A66B], [0x8C8780, 0x5F5A55], [0xF4F6F8, 0xD8DEE6], [0x5E9A36, 0x34661E]]:
		var c0 := Vector3((pair[0] >> 16) & 255, (pair[0] >> 8) & 255, pair[0] & 255)
		mixes.append([c0, Vector3((pair[1] >> 16) & 255, (pair[1] >> 8) & 255, pair[1] & 255) - c0])
	var lattice := []
	for o in 3:
		lattice.append(_value_lattice(seed + 77 + o * 1013, 32 << o))
	var l0: PackedFloat32Array = lattice[0]
	var l1: PackedFloat32Array = lattice[1]
	var l2: PackedFloat32Array = lattice[2]
	# across: where Made.heightAt reads at x and at x + step, and the noise's cells and smoothed places (NoiseTexture.value)
	var col_i := PackedInt32Array() # x's cell and x + step's (-1: off the ground, NaN)
	var col_t := [] # Vector4(tx at x, tx at x + step, tx at x, 0)
	var col_n := [] # _noise_cells
	col_i.resize(ts * 2)
	for x in ts:
		var u := (x + 0.5) / ts
		var xx := f32((u - 0.5) * size)
		var at := _height_cell(xx, size, res)
		var at2 := _height_cell(f32(xx + step), size, res)
		col_i[x * 2] = at[0]
		col_i[x * 2 + 1] = at2[0]
		col_t.append(Vector4(at[1], at2[1], at[1], 0))
		col_n.append(_noise_cells(u))
	for y in ts:
		var v := (y + 0.5) / ts
		var zz := f32((v - 0.5) * size)
		var az := _height_cell(zz, size, res)
		var az2 := _height_cell(f32(zz + step), size, res)
		var row_off: bool = az2[0] < 0
		var tz := Vector4(az[1], az[1], az2[1], 0)
		var omtz := Vector4(1, 1, 1, 0) - tz
		var ra: int = az[0] * w
		var rb: int = maxi(0, az2[0]) * w
		var ny: Array = _noise_cells(v)
		var ty: Vector4 = ny[2]
		var omty := Vector4(1, 1, 1, 0) - ty
		var oa := Vector3i(ny[0].x * 32, ny[0].y * 64, ny[0].z * 128)
		var ob := Vector3i(ny[1].x * 32, ny[1].y * 64, ny[1].z * 128)
		var ha := Vector4()
		var hb := Vector4()
		var hc := Vector4()
		var hd := Vector4()
		var na := Vector4()
		var nb := Vector4()
		var nc := Vector4()
		var nd := Vector4()
		var last0 := -2
		var last1 := -2
		var last_n := -2
		var row := y * ts
		for x in ts:
			var i0 := col_i[x * 2]
			var i1 := col_i[x * 2 + 1]
			var nx: Array = col_n[x]
			var ax: Vector3i = nx[0]
			if i0 != last0 or i1 != last1:
				last0 = i0
				last1 = i1
				var j1 := maxi(i1, 0)
				ha = Vector4(hs[ra + i0], hs[ra + j1], hs[rb + i0], 0)
				hb = Vector4(hs[ra + i0 + 1], hs[ra + j1 + 1], hs[rb + i0 + 1], 0)
				hc = Vector4(hs[ra + w + i0], hs[ra + w + j1], hs[rb + w + i0], 0)
				hd = Vector4(hs[ra + w + i0 + 1], hs[ra + w + j1 + 1], hs[rb + w + i0 + 1], 0)
			if ax.z != last_n:
				last_n = ax.z
				var bx: Vector3i = nx[1]
				na = Vector4(l0[oa.x + ax.x], l1[oa.y + ax.y], l2[oa.z + ax.z], 0)
				nb = Vector4(l0[oa.x + bx.x], l1[oa.y + bx.y], l2[oa.z + bx.z], 0)
				nc = Vector4(l0[ob.x + ax.x], l1[ob.y + ax.y], l2[ob.z + ax.z], 0)
				nd = Vector4(l0[ob.x + bx.x], l1[ob.y + bx.y], l2[ob.z + bx.z], 0)
			var tx: Vector4 = col_t[x]
			# Made.heightAt here, at x + step and at z + step: (a+(b-a)*tx)*(1-tz)+(c+(d-c)*tx)*tz
			var h := (ha + (hb - ha) * tx) * omtz + (hc + (hd - hc) * tx) * tz
			var hv := h.x
			var sl := (Vector2(h.y, h.z) - Vector2(hv, hv)).abs() / step
			var steep := i1 >= 0 and not row_off and Vector2(sl.x + sl.y, 0).x > rock
			# NoiseTexture.fbm(seed+77, u, v, 32, 3, 0.5)
			var txn: Vector4 = nx[2]
			var nv := (na + (nb - na) * txn) * omty + (nc + (nd - nc) * txn) * ty
			var n := Vector2(Vector2(Vector2(nv.x + nv.y * 0.5, 0).x + nv.z * 0.25, 0).x / 1.75, 0).x
			var q := (Vector2(hv, n) - lo05) / span1 * one_k08
			var t := Vector2(q.x + q.y, 0).x
			var mx: Array
			var k := n
			if hv < sand:
				mx = mixes[0] # sand by the water
			elif steep:
				mx = mixes[1] # rock on steep sides
			elif t > snow and height > 15:
				mx = mixes[2] # snow on the tops
			else:
				mx = mixes[3] # grass
				var g := Vector2(n, t) * k0804
				k = Vector2(g.x + g.y, 0).x
			var c: Vector3 = mx[0] + mx[1] * clampf(k, 0, 1)
			px[row + x] = clampi(int(floor(c.x + 0.5)), 0, 255) << 16 | clampi(int(floor(c.y + 0.5)), 0, 255) << 8 | clampi(int(floor(c.z + 0.5)), 0, 255)
	return px


## Where Made.heightAt reads a place across (or down): [its cell, how far into it (float32)], the cell -1 off the ground
static func _height_cell(p: float, size: float, res: int) -> Array:
	var f := f32(f32(f32(p / size) + 0.5) * res)
	if f < 0 or f > res:
		return [-1, 0.0]
	var i := mini(res - 1, int(f))
	return [i, f32(f - i)]


## NoiseTexture.value's cells and smoothed places across (or down) for fbm's three octaves (32, 64, 128 cells):
## [Vector3i of the cells, Vector3i of the next ones (wrapped), Vector4 of the smoothed places]
static func _noise_cells(u: float) -> Array:
	var a := Vector3i()
	var b := Vector3i()
	var t := Vector4()
	for o in 3:
		var period := 32 << o
		var f := f32(u * period)
		var i := int(floor(f))
		var d := f32(f - i)
		a[o] = _wrap(i, period)
		b[o] = _wrap(i + 1, period)
		t[o] = f32(f32(d * d) * f32(3 - f32(2 * d)))
	return [a, b, t]


static func _sample(seed: int, u: float, v: float, hills: int, oct: int, rough: float) -> float:
	var sum := 0.0
	var amp := 1.0
	var total := 0.0
	for o in oct:
		sum = f32(sum + f32(noise_gradient(seed + o * 131, u, v, hills << o) * amp))
		total = f32(total + amp)
		amp = f32(amp * rough)
	return f32(f32(sum / total) + 0.5)


static func _smoothstep(a: float, b: float, x: float) -> float:
	var t := clampf(f32(f32(x - a) / maxf(f32(1e-6), f32(b - a))), 0, 1)
	return f32(f32(t * t) * f32(3 - f32(2 * t)))


# ---------------------------------------------------------------------------------------------- noise that tiles (NoiseTexture)

static func _wrap(i: int, n: int) -> int:
	var m := i % n
	return m + n if m < 0 else m


const _GX := [1.0, -1.0, 1.0, -1.0, 1.41421356, -1.41421356, 0.0, 0.0]
const _GY := [1.0, 1.0, -1.0, -1.0, 0.0, 0.0, 1.41421356, -1.41421356]
const _GRAD_SEED := 0x5bd1e995


## Gradient (Perlin-like) noise with period cells across the tile, about -0.7..0.7 (NoiseTexture.gradient)
static func noise_gradient(seed: int, x: float, y: float, period: int) -> float:
	var fx := f32(x * period)
	var fy := f32(y * period)
	var x0 := int(floor(fx))
	var y0 := int(floor(fy))
	# (float32 steps, as Java's: a Vector's lanes are float32)
	var dd := Vector2(fx - x0, fy - y0)
	var t := dd * dd * dd * (dd * (dd * 6 - Vector2(15, 15)) + Vector2(10, 10))
	var ax := _wrap(x0, period)
	var bx := _wrap(x0 + 1, period)
	var ay := _wrap(y0, period)
	var by := _wrap(y0 + 1, period)
	var ga := _grad(seed, ax, ay, period)
	var gb := _grad(seed, bx, ay, period)
	var gc := _grad(seed, ax, by, period)
	var gd := _grad(seed, bx, by, period)
	var g := Vector4(_GX[ga], _GX[gb], _GX[gc], _GX[gd]) * Vector4(dd.x, dd.x - 1, dd.x, dd.x - 1) \
		+ Vector4(_GY[ga], _GY[gb], _GY[gc], _GY[gd]) * Vector4(dd.y, dd.y, dd.y - 1, dd.y - 1)
	var ac := Vector2(g.x, g.z)
	var r := (ac + (Vector2(g.y, g.w) - ac) * t.x) * Vector2(1 - t.y, t.y)
	return Vector2(r.x + r.y, 0).x


## which of the 8 gradients a corner has
static func _grad(seed: int, ix: int, iy: int, period: int) -> int:
	return int(hash3(seed ^ _GRAD_SEED, ix, iy, period) * 8) & 7


## Value noise's corner values for one period (NoiseTexture.value: hash at each wrapped corner)
static func _value_lattice(seed: int, period: int) -> PackedFloat32Array:
	var l := PackedFloat32Array()
	l.resize(period * period)
	for y in period:
		for x in period:
			l[y * period + x] = hash3(seed, x, y, period)
	return l
