@tool
class_name HZSky3D
extends RefCounted
## The sky of a 3D space (HyperZebra's Sky3D, 3D-MODELER-SPEC-ja.md §3.1): the card's sky3D, drawn on a sphere round the
## camera behind everything (Scene3DPart.placeSky), its sun lighting the scene (sunLight3D) and its colours the ambient light
## and the fog. The export makes the pictures of the skies the stack's text names (res://stack/3d/skies.json, the pictures
## in stack/3d/skies/) with what each tells the lights; a color or gradient sky is made here as HyperZebra makes it. A day,
## night or space sky a script makes of pieces is not made here yet: setting it says so.

const TABLE := "res://stack/3d/skies.json"

static var _loaded := false
static var _texts := {}
static var _skies := {}
static var _kinds := {}
static var _made := {}


## A made sky: its picture and what it tells the lights (Sky3D.Made)
class Made:
	var texture: Texture2D = null
	## the way to the sun (unit, world), or null: no sun to follow
	var sun = null
	## the sun's colour (linear) and strength
	var sun_color := Vector3.ONE
	var sun_intensity := 0.0
	## sRGB 0xRRGGBB colours for the ambient light and the fog
	var ambient := 0
	var fog := 0


static func _number(name: String, lo: float, hi: float, def: float) -> HZPresets3D.Param:
	var p := HZPresets3D.Param.new()
	p.name = name
	p.kind = HZPresets3D.NUMBER
	p.lo = lo
	p.hi = hi
	p.def = def
	return p


static func _colour(name: String, def: int) -> HZPresets3D.Param:
	var p := HZPresets3D.Param.new()
	p.name = name
	p.kind = HZPresets3D.COLOUR
	p.def_colour = def
	return p


static func _integer(name: String, lo: float, hi: float, def: float) -> HZPresets3D.Param:
	var p := _number(name, lo, hi, def)
	p.kind = HZPresets3D.INTEGER
	return p


static func _kind(id: String, params: Array) -> void:
	var k := HZPresets3D.Kind.new()
	k.id = id
	k.version = 1
	for p in params:
		k.params.append(p)
	_kinds[id] = k


static func _load() -> void:
	if _loaded:
		return
	_loaded = true
	# (Sky3D.KINDS)
	_kind("color", [_colour("color", 0x87B4E6)])
	_kind("gradient", [_colour("top", 0x3C78D2), _colour("horizon", 0xCFE4F4), _colour("bottom", 0x6E6A64)])
	_kind("day", [_number("sunheight", -30, 90, 40), _number("sunangle", -360, 360, 135), _number("haze", 0, 1, 0.3),
		_number("clouds", 0, 1, 0.35), _number("cloudscale", 1, 16, 4), _colour("ground", 0x5A5852), _integer("resolution", 64, 2048, 512)])
	_kind("night", [_number("stars", 0, 1, 0.6), _number("moonheight", -90, 90, 30), _number("moonangle", -360, 360, 200),
		_number("milkyway", 0, 1, 0.3), _integer("resolution", 64, 2048, 512)])
	_kind("space", [_number("stars", 0, 1, 0.8), _number("nebula", 0, 1, 0.4), _colour("nebulacolor", 0x6040A0),
		_integer("resolution", 64, 2048, 512)])
	if FileAccess.file_exists(TABLE):
		var t = JSON.parse_string(FileAccess.get_file_as_string(TABLE))
		if t is Dictionary:
			if t.get("texts") is Dictionary:
				_texts = t.texts
			if t.get("skies") is Dictionary:
				_skies = t.skies


## The kinds a script names (Sky3D.kinds)
static func kinds() -> PackedStringArray:
	_load()
	var out := PackedStringArray(_kinds.keys())
	out.append("image")
	return out


## The recipe of a sky's text (Sky3D.recipe), or null when it names no kind
static func recipe(text: String) -> HZPresets3D.Recipe:
	_load()
	var t := text.strip_edges()
	var id := HZPresets3D.id_of(t)
	if not _kinds.has(id):
		return null
	var kind: HZPresets3D.Kind = _kinds[id]
	var rest := t.substr(mini(t.length(), id.length()))
	var version := kind.version
	if rest.begins_with("@"):
		var e := 1
		while e < rest.length() and rest[e] >= "0" and rest[e] <= "9":
			e += 1
		if e > 1:
			var digits := rest.substr(1, e - 1)
			version = clampi(digits.to_int(), 1, kind.version) if digits.length() < 10 else kind.version
		rest = rest.substr(e)
	return HZPresets3D._read(kind, rest, version, [])


## A script's sky3D value as HyperZebra keeps it (Scene3DPart.skyValue): its kind and values canonical, none or empty; else
## {"error": text}
static func value_of(v: String) -> Variant:
	_load()
	var t := v.strip_edges()
	if t.is_empty():
		return ""
	if t.to_lower() == "none":
		return "none"
	if _texts.has(t):
		return str(_texts[t])
	var id := HZPresets3D.id_of(t)
	if id == "image":
		return {"error": HZ._t("Not in Godot yet: a picture as the sky (sky3D image)", "Godot ではまだ使えません: 空の絵 (sky3D image)")}
	var r := recipe(t)
	if r == null:
		return {"error": HZ._t("No such sky: %s. Use one of: %s" % [id, ", ".join(kinds())],
			"そのような空はありません: %s。次のどれかにしてください: %s" % [id, ", ".join(kinds())])}
	var c := r.canonical()
	if not _skies.has(c) and not (r.kind.id in ["color", "gradient"]):
		return {"error": HZ._t("Not in Godot yet: the sky %s (one the stack's text does not name)" % c,
			"Godot ではまだ作れない空です: %s (スタックの文に書かれていない空)" % c)}
	return c


## The sky of a value (sky3D as kept), or null: none
static func made(v: String) -> Made:
	if v.is_empty() or v == "none":
		return null
	if _made.has(v):
		return _made[v]
	_load()
	var m: Made = null
	var e = _skies.get(v)
	if e is Dictionary:
		m = Made.new()
		var path := str(e.get("picture", ""))
		m.texture = load(path) as Texture2D if path != "" and ResourceLoader.exists(path) else null
		var s = e.get("sun")
		if s is Array and s.size() == 3:
			m.sun = Vector3(s[0], s[1], s[2])
			var sc = e.get("sunColor")
			if sc is Array and sc.size() == 3:
				m.sun_color = Vector3(sc[0], sc[1], sc[2])
			m.sun_intensity = float(e.get("sunIntensity", 0))
		m.ambient = int(e.get("ambient", 0))
		m.fog = int(e.get("fog", 0))
	else:
		var r := recipe(v)
		if r != null and r.kind.id in ["color", "gradient"]:
			m = _plain(r)
	_made[v] = m
	return m


## A color or gradient sky (Sky3D.make): one colour a row, the horizon's in the middle
static func _plain(r: HZPresets3D.Recipe) -> Made:
	var h := 128
	var w := 256
	var one := r.kind.id == "color"
	var top := r.colour("color") if one else r.colour("top")
	var hor := top if one else r.colour("horizon")
	var bot := top if one else r.colour("bottom")
	var img := Image.create(w, h, false, Image.FORMAT_RGB8)
	for y in h:
		var v := (y + 0.5) / h
		var dy := cos(PI * v)
		var c := mix_colour(hor, top, pow(dy, 0.6)) if dy >= 0 else mix_colour(hor, bot, pow(-dy, 0.4))
		img.fill_rect(Rect2i(0, y, w, 1), Color8((c >> 16) & 255, (c >> 8) & 255, c & 255))
	var m := Made.new()
	m.texture = ImageTexture.create_from_image(img)
	m.ambient = mix_colour(top, hor, 0.5) & 0xffffff
	m.fog = hor
	return m


## Between two colours (0xRRGGBB), t clamped to 0..1 (NoiseTexture.mixColour)
static func mix_colour(a: int, b: int, t: float) -> int:
	t = clampf(t, 0, 1)
	return _cl(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t) << 16 \
		| _cl(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t) << 8 \
		| _cl((a & 255) + ((b & 255) - (a & 255)) * t)


static func _cl(v: float) -> int:
	return clampi(int(floor(v + 0.5)), 0, 255)


# ---------------------------------------------------------------------------------------------- the sphere (Scene3DPart.placeSky)

static var _sphere: ArrayMesh = null


static func sphere() -> ArrayMesh:
	if _sphere == null:
		_sphere = HZShapes3D.primitive("sphere 1,64,32")
	return _sphere


## The sky's material in the stack's look: unlit, both sides, no fog (Scene3DPart.skyMaterial)
static func material(look: HZShading3D.Look, m: Made) -> ShaderMaterial:
	var mat := HZShading3D.Mat.new()
	mat.sky = true
	mat.unlit = true
	mat.double_sided = true
	mat.base_texture = HZShading3D.texture(m.texture)
	return HZShading3D.material(look, mat)
