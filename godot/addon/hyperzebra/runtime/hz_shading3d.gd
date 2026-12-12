@tool
class_name HZShading3D
extends RefCounted
## HyperZebra's 3D materials in Godot (GODOT-INTEROP-SPEC-ja.md §6.2-6.3): a material as HyperZebra's renderer has it
## (Render3DScene.Material: Mat here) made into a ShaderMaterial of the stack's "HyperZebra shading 1" include
## (res://stack/3d/shading3d.gdshaderinc, written by the export from HyperZebra's own GLSL). Its uniform D holds what
## Shading3DWgsl.drawUniform puts in a draw's D[8..19]; the shader's render modes and its textures' sampling are a variant
## of the shader (opaque, see-through or added; one side or both; smooth or not; repeated or not), made once.
## Colours are linear here, as in HyperZebra (sRGB bytes through SRGB_TO_LINEAR).

const INCLUDE := "res://stack/3d/shading3d.gdshaderinc"
const TABLE := "res://stack/3d/shaders3d.json"
## Shading3DWgsl's layout
const DRAW_VEC4S := 20
const MAX_LIGHTS := 16
const LOOK_AT := 155
const FRAME_VEC4S := 159
## ShaderGraph3D's lightings
const PBR := 0
const UNLIT := 1
const TOON := 2
const ADD := 3
const MAX_NUMBERS := 12

static var _lin := PackedFloat32Array()
static var _table: Dictionary = {}
static var _shaders := {}
static var _white: ImageTexture


## A material (Render3DScene.Material): what a model's slot is drawn with
class Mat:
	var base := [1.0, 1.0, 1.0, 1.0]
	## {"texture": Texture2D, "smooth": bool, "repeat": bool} or null
	var base_texture = null
	var metallic := 0.0
	var roughness := 1.0
	var mr_texture = null
	var normal_texture = null
	var normal_scale := 1.0
	var occlusion_texture = null
	var occlusion_strength := 1.0
	var emissive := [0.0, 0.0, 0.0]
	var emissive_texture = null
	var unlit := false
	var double_sided := false
	var cutout := false
	var cutoff := 0.5
	var specular := -1.0
	var shininess := 32.0
	var blend := false
	var flat := false
	var sky := false
	var toon_steps := 0
	var no_outline := false
	var triplanar := false
	var triplanar_size := 2.0
	var uv_offset_u := 0.0
	var uv_offset_v := 0.0
	## Shaders3D: -1 the stack's default (INHERIT)
	var shader := -1
	## null or numbers (NaN: the shader's default)
	var shader_params = null
	## sRGB 0xRRGGBB, or null
	var shader_colour = null

	func copy() -> Mat:
		var m := Mat.new()
		m.base = base.duplicate()
		m.base_texture = base_texture
		m.metallic = metallic
		m.roughness = roughness
		m.mr_texture = mr_texture
		m.normal_texture = normal_texture
		m.normal_scale = normal_scale
		m.occlusion_texture = occlusion_texture
		m.occlusion_strength = occlusion_strength
		m.emissive = emissive.duplicate()
		m.emissive_texture = emissive_texture
		m.unlit = unlit
		m.double_sided = double_sided
		m.cutout = cutout
		m.cutoff = cutoff
		m.specular = specular
		m.shininess = shininess
		m.blend = blend
		m.flat = flat
		m.sky = sky
		m.toon_steps = toon_steps
		m.no_outline = no_outline
		m.triplanar = triplanar
		m.triplanar_size = triplanar_size
		m.uv_offset_u = uv_offset_u
		m.uv_offset_v = uv_offset_v
		m.shader = shader
		m.shader_params = null if shader_params == null else shader_params.duplicate()
		m.shader_colour = shader_colour
		return m


## The stack's look (Look3D) as the materials and the frame read it
class Look:
	var shader := 0
	var shader_params = null
	var shader_colour = null
	var mul := [1.0, 1.0, 1.0]
	var filmic := false
	var contrast := 1.0
	var saturation := 1.0
	var vignette := 0.0
	var plain_ambient := true
	var sky := [1.0, 1.0, 1.0]
	var ground := [1.0, 1.0, 1.0]


# ---------------------------------------------------------------------------------------------- colours

## An sRGB byte as linear (Shading3D.SRGB_TO_LINEAR, float as Java has it)
static func lin(c: int) -> float:
	if _lin.is_empty():
		_lin.resize(256)
		for i in 256:
			var v := i / 255.0
			_lin[i] = v / 12.92 if v <= 0.04045 else pow((v + 0.055) / 1.055, 2.4)
	return _lin[c & 255]


## Linear → an sRGB byte (Shading3D.toSrgbByte)
static func srgb_byte(linear: float) -> int:
	if not (linear > 0):
		return 0
	if linear >= 1:
		return 255
	var l := int(linear * 4096 + 0.5) / 4096.0
	var c := l * 12.92 if l <= 0.0031308 else 1.055 * pow(l, 1 / 2.4) - 0.055
	return int(round(clampf(c, 0, 1) * 255))


## 0xAARRGGBB / 0xRRGGBB → [r, g, b] linear
static func lin_rgb(argb: int) -> Array:
	return [lin(argb >> 16), lin(argb >> 8), lin(argb)]


# ---------------------------------------------------------------------------------------------- the shaders' table

## The export's table of the shaders by id (GodotShading3D.table)
static func table() -> Dictionary:
	if _table.is_empty():
		var t = null
		if FileAccess.file_exists(TABLE):
			t = JSON.parse_string(FileAccess.get_file_as_string(TABLE))
		_table = t if t is Dictionary else {"builtin": 1, "shaders": [{"id": 0, "name": "standard"}]}
		var by := {}
		for s in _table.shaders:
			by[str(s.name).to_lower()] = int(s.id)
		_table["by_name"] = by
	return _table


static func _info(id: int) -> Dictionary:
	var list: Array = table().shaders
	return list[id] if id > 0 and id < list.size() else {}


## A shader's id by its name (-1: none such)
static func shader_id(name: String) -> int:
	return int(table().by_name.get(name.strip_edges().to_lower(), -1))


## How many built-in shaders there are (the stack's own come after them)
static func builtin_count() -> int:
	return int(table().get("builtin", 1))


## A built-in shader's id by its name (Shaders3D.id: -1 when it is none of them)
static func builtin_id(name: String) -> int:
	var id := shader_id(name)
	return id if id >= 0 and id < builtin_count() else -1


## The shaders a model may choose: the built-in ones, then the stack's own
static func names() -> PackedStringArray:
	var out := PackedStringArray()
	for s in table().shaders:
		out.append(str(s.name))
	return out


## Shaders3D.paramsText: name=value,… of every parameter (Look3D.num)
static func params_text(id: int, given) -> String:
	if id < 0:
		return ""
	var p := params(id, given)
	var names := param_names(id)
	var out := PackedStringArray()
	for i in names.size():
		out.append(names[i] + "=" + look_num(p[i]))
	return ",".join(out)


## Look3D.num: a whole number as one, else four places with the zeros after them left out
static func look_num(f: float) -> String:
	if f == round(f) and absf(f) < 1e6:
		return str(int(f))
	var s := "%.4f" % f
	while s.ends_with("0"):
		s = s.substr(0, s.length() - 1)
	if s.ends_with("."):
		s = s.substr(0, s.length() - 1)
	return s


static func shader_name(id: int) -> String:
	var list: Array = table().shaders
	return str(list[id].name) if id >= 0 and id < list.size() else ""


## Shaders3D.lighting
static func lighting(id: int) -> int:
	match str(_info(id).get("lighting", "pbr")):
		"unlit":
			return UNLIT
		"toon":
			return TOON
		"add":
			return ADD
	return PBR


static func see_through(id: int) -> bool:
	var i := _info(id)
	return bool(i.get("seeThrough", false)) or str(i.get("lighting", "")) == "add"


static func moving(id: int) -> bool:
	return bool(_info(id).get("moving", false))


static func needs_tangents(id: int) -> bool:
	return bool(_info(id).get("tangents", false))


static func param_names(id: int) -> PackedStringArray:
	var out := PackedStringArray()
	for p in _info(id).get("params", []):
		out.append(str(p[0]))
	return out


## Shaders3D.params: those given (by position), the rest its defaults; at least 4
static func params(id: int, given) -> PackedFloat32Array:
	var out := PackedFloat32Array()
	if id < 0:
		out.resize(4)
		return out
	var d: Array = _info(id).get("params", [])
	out.resize(maxi(4, d.size()))
	for i in d.size():
		var g = given[i] if given != null and i < given.size() else NAN
		out[i] = float(g) if is_finite(float(g)) else float(d[i][1])
	return out


## Shaders3D.colour: sRGB, that given, else its default (white when it has none)
static func colour(id: int, given) -> int:
	if given != null:
		return int(given) & 0xffffff
	var c = _info(id).get("colour", null) if id >= 0 else null
	return int(c[1]) if c != null else 0xffffff


## Shaders3D.parseParams (strict: a script's): numbers by position, or name=value; NaN for those not given. A text error
## gives {"error": text}
static func parse_params(id: int, text: String, lenient: bool = false):
	var names := param_names(id) if id >= 0 else PackedStringArray()
	var out := []
	out.resize(names.size())
	out.fill(NAN)
	var at := 0
	for part in text.split(","):
		var p := part.strip_edges()
		if p.is_empty():
			at += 1
			continue
		var eq := p.find("=")
		var idx := at
		if eq > 0:
			var k := p.substr(0, eq).strip_edges().to_lower()
			idx = -1
			for i in names.size():
				if names[i].to_lower() == k:
					idx = i
			if idx < 0 and lenient:
				continue
			if idx < 0:
				return {"error": "The %s shader has no parameter %s (it has: %s)" % [shader_name(id), p.substr(0, eq).strip_edges(), ", ".join(names)]}
			p = p.substr(eq + 1).strip_edges()
		if idx >= names.size() and lenient:
			continue
		if idx >= names.size():
			return {"error": "The %s shader has %d parameters: %s" % [shader_name(id), names.size(), ", ".join(names)]}
		if not p.is_valid_float():
			if lenient:
				at = idx + 1
				continue
			return {"error": "shaderParams needs numbers: " + ", ".join(names)}
		var r: Array = _info(id).get("params", [])[idx]
		out[idx] = clampf(p.to_float(), float(r[2]), float(r[3]))
		at = idx + 1
	return out


## Shaders3D.of / paramsOf / colourOf / toonOf
static func of(look: Look, m: Mat) -> int:
	if m.sky:
		return 0
	if m.shader >= 0:
		return m.shader
	return look.shader


static func params_of(look: Look, m: Mat) -> PackedFloat32Array:
	if m.sky:
		var z := PackedFloat32Array()
		z.resize(4)
		return z
	if m.shader >= 0:
		return params(m.shader, m.shader_params)
	return params(look.shader, look.shader_params)


static func colour_of(look: Look, m: Mat) -> Array:
	var c := colour(m.shader, m.shader_colour) if m.shader >= 0 else colour(look.shader, look.shader_colour)
	return lin_rgb(c)


static func toon_of(look: Look, m: Mat) -> int:
	return 0 if lighting(of(look, m)) == TOON else m.toon_steps


## Shading3D.blended / added
static func blended(look: Look, m: Mat) -> bool:
	return not m.cutout and (m.blend or see_through(of(look, m)) or (m.base.size() > 3 and m.base[3] < 1))


static func added(look: Look, m: Mat) -> bool:
	return blended(look, m) and lighting(of(look, m)) == ADD


# ---------------------------------------------------------------------------------------------- Godot's materials

## A draw's D (Shading3DWgsl.drawUniform 8..19; 0..7 Godot's matrices)
static func draw_uniform(look: Look, m: Mat) -> PackedVector4Array:
	var u := PackedFloat32Array()
	u.resize(DRAW_VEC4S * 4)
	u[32] = m.base[0]
	u[33] = m.base[1]
	u[34] = m.base[2]
	u[35] = m.base[3] if m.base.size() > 3 else 1.0
	u[36] = m.emissive[0]
	u[37] = m.emissive[1]
	u[38] = m.emissive[2]
	u[39] = m.metallic
	u[40] = m.roughness
	u[41] = m.normal_scale
	u[42] = m.occlusion_strength
	u[43] = m.cutoff
	u[44] = 2.0 if m.sky else 1.0 if m.unlit else 0.0
	u[45] = 1.0 if m.cutout else 0.0
	u[46] = 1.0 if m.flat else 0.0
	u[48] = 1.0 if m.base_texture != null else 0.0
	u[49] = 1.0 if m.mr_texture != null else 0.0
	u[50] = 1.0 if m.normal_texture != null else 0.0
	u[51] = 1.0 if m.occlusion_texture != null else 0.0
	u[52] = 1.0 if m.emissive_texture != null else 0.0
	u[53] = 1.0 if blended(look, m) else 0.0
	u[54] = m.specular
	u[55] = m.shininess
	u[56] = 1.0 if m.triplanar else 0.0
	u[57] = m.triplanar_size
	u[58] = m.uv_offset_u
	u[59] = m.uv_offset_v
	if m.triplanar:
		u[50] = 0.0
	var shader := of(look, m)
	u[60] = toon_of(look, m)
	u[61] = shader
	u[62] = lighting(shader)
	u[63] = 1.0 if needs_tangents(shader) else 0.0
	var sp := params_of(look, m)
	for i in mini(sp.size(), MAX_NUMBERS):
		u[64 + i] = sp[i]
	var sc := colour_of(look, m)
	u[76] = sc[0]
	u[77] = sc[1]
	u[78] = sc[2]
	var out := PackedVector4Array()
	out.resize(DRAW_VEC4S)
	for i in DRAW_VEC4S:
		out[i] = Vector4(u[i * 4], u[i * 4 + 1], u[i * 4 + 2], u[i * 4 + 3])
	return out


## A ShaderMaterial drawing m in the scene's look (made again when either changes: material())
static func material(look: Look, m: Mat) -> ShaderMaterial:
	var sm := ShaderMaterial.new()
	update(sm, look, m)
	return sm


## Puts m into a ShaderMaterial (its variant, uniform and textures)
static func update(sm: ShaderMaterial, look: Look, m: Mat) -> void:
	var smooth := true
	var rep := true
	if m.base_texture != null:
		smooth = bool(m.base_texture.get("smooth", true))
		rep = bool(m.base_texture.get("repeat", true))
	var kind: String = "add" if added(look, m) else "blend" if blended(look, m) else "opaque"
	var sh := variant(kind, m.double_sided, smooth, rep)
	if sm.shader != sh:
		sm.shader = sh
	sm.set_shader_parameter("D", draw_uniform(look, m))
	sm.set_shader_parameter("tBase", _tex(m.base_texture))
	sm.set_shader_parameter("tMR", _tex(m.mr_texture))
	sm.set_shader_parameter("tNormal", _tex(m.normal_texture))
	sm.set_shader_parameter("tOcc", _tex(m.occlusion_texture))
	sm.set_shader_parameter("tEm", _tex(m.emissive_texture))
	# (see-through ones drawn after the opaque ones, the farthest first: Godot sorts them so by their boxes' middles)


static func _tex(t) -> Texture2D:
	if t == null:
		return white()
	var x = t.get("texture")
	return x if x is Texture2D else white()


static func white() -> ImageTexture:
	if _white == null:
		var img := Image.create(1, 1, false, Image.FORMAT_RGBA8)
		img.fill(Color(1, 1, 1, 1))
		_white = ImageTexture.create_from_image(img)
	return _white


## The shader for a kind of drawing: opaque (depth written), blend (see-through: depth tested, not written; blended as
## src·a + dst·(1 − a)) or add (src·a + dst); both sides or the front; its textures smooth or nearest, repeated or clamped
static func variant(kind: String, both_sides: bool, smooth: bool, rep: bool) -> Shader:
	var key := "%s|%s|%s|%s" % [kind, both_sides, smooth, rep]
	if _shaders.has(key):
		return _shaders[key]
	var modes := ["unshaded", "cull_disabled" if both_sides else "cull_back", "shadows_disabled", "fog_disabled"]
	match kind:
		"blend":
			modes.append_array(["blend_mix", "depth_draw_never"])
		"add":
			modes.append_array(["blend_add", "depth_draw_never"])
		_:
			modes.append("depth_draw_opaque")
	var hint := ("filter_linear" if smooth else "filter_nearest") + ", " + ("repeat_enable" if rep else "repeat_disable")
	var code := "shader_type spatial;\nrender_mode " + ", ".join(modes) + ";\n"
	if kind != "opaque":
		code += "#define HZ_BLEND\n"
	for t in ["tBase", "tMR", "tNormal", "tOcc", "tEm"]:
		code += "uniform sampler2D %s : hint_default_white, %s;\n" % [t, hint]
	code += "#include \"%s\"\n" % INCLUDE
	var sh := Shader.new()
	sh.code = code
	_shaders[key] = sh
	return sh


## A texture of Godot's (an image of the stack's, a picture made) with HyperZebra's sampling
static func texture(tex: Texture2D, smooth: bool = true, rep: bool = true):
	if tex == null:
		return null
	return {"texture": tex, "smooth": smooth, "repeat": rep}
