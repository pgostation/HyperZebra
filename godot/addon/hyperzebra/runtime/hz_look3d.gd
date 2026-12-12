@tool
class_name HZLook3D
extends RefCounted
## The stack's look of its 3D (HyperZebra's Look3D and Scene3DLook, SHADER-SPEC-ja.md §11): exposure, tone mapping, colour
## grading, vignette, the ambient light split into what comes from above and below, and the shader nodes use when they choose
## none, as the stack's properties (look3D: a preset, exposure3D, toneMap3D …). The frame and the materials read it as an
## HZShading3D.Look (shading()). Dithering, bloom and paper are kept and read back; they are drawn after the 3D.

const TONE_NONE := 0
const TONE_FILMIC := 1
const BLOOM_THRESHOLD := 0.7
const BLOOM_RADIUS := 12.0
const PRESETS := ["standard", "natural", "film", "picturebook", "watercolor", "retro", "dusk", "night", "mono", "hypercard"]
const DITHERS := ["none", "atkinson", "ordered"]
const PAPERS := ["washi", "watercolor", "canvas"]
## The stack's properties (lower case) and the keys they are kept under
const KEYS := ["exposure", "toneMap", "contrast", "saturation", "warmth", "tint", "vignette", "skyLight", "groundLight",
	"defaultShader", "defaultShaderParams", "defaultShaderColor", "dither", "ditherSize", "ditherInk", "ditherPaper", "bloom", "paper"]

var exposure := 0.0
var contrast := 1.0
var saturation := 1.0
var warmth := 0.0
var vignette := 0.0
var tone_map := TONE_NONE
var tint := 0xffffff
var sky_light := 0xffffff
var ground_light := 0xffffff
var shader := 0
var shader_params = null
var shader_colour = null
var dither := 0
var dither_size := 1
var dither_ink := 0x000000
var dither_paper := 0xffffff
var bloom := 0.0
var bloom_threshold := BLOOM_THRESHOLD
var bloom_radius := BLOOM_RADIUS
var paper := 0.0
var paper_kind := 0
## the preset it was made from, or "custom"
var preset := "standard"


static func _f32(v: float) -> float:
	return HZPresets3D.f32(v)


func copy() -> HZLook3D:
	var l := HZLook3D.new()
	for p in ["exposure", "contrast", "saturation", "warmth", "vignette", "tone_map", "tint", "sky_light", "ground_light", "shader",
			"shader_colour", "dither", "dither_size", "dither_ink", "dither_paper", "bloom", "bloom_threshold", "bloom_radius", "paper",
			"paper_kind", "preset"]:
		l.set(p, get(p))
	l.shader_params = null if shader_params == null else shader_params.duplicate()
	return l


## The stack's property names (lower case: look3d, exposure3d …)
static func is_property(p: String) -> bool:
	if p == "look3d":
		return true
	for k in KEYS:
		if k.to_lower() + "3d" == p:
			return true
	return false


static func _key(p: String) -> String:
	for k in KEYS:
		if k.to_lower() + "3d" == p:
			return k
	return ""


## A preset's look; null when there is none of that name (Look3D.preset)
static func of_preset(id: String) -> HZLook3D:
	var b := HZLook3D.new()
	var toon := HZShading3D.builtin_id("toon")
	match id.to_lower():
		"standard":
			pass
		"natural":
			b.tone_map = TONE_FILMIC; b.exposure = _f32(0.4); b.sky_light = 0xE6F0FF; b.ground_light = 0x8C8070; b.warmth = _f32(0.15)
			b.saturation = _f32(1.05)
		"film":
			b.tone_map = TONE_FILMIC; b.exposure = 0.5; b.contrast = _f32(1.15); b.saturation = _f32(0.9); b.warmth = 0.25
			b.vignette = _f32(0.35); b.sky_light = 0xDDE6F5; b.ground_light = 0x6E6458
		"picturebook":
			b.tone_map = TONE_FILMIC; b.exposure = _f32(0.6); b.saturation = _f32(1.15); b.contrast = _f32(0.9); b.sky_light = 0xFFFFFF
			b.ground_light = 0xB4A8C8; b.shader = maxi(0, toon)
		"watercolor":
			b.tone_map = TONE_FILMIC; b.exposure = 0.5; b.saturation = _f32(0.95); b.contrast = _f32(0.9); b.warmth = _f32(0.1)
			b.sky_light = 0xF4F0FF; b.ground_light = 0xA898B8; b.shader = maxi(0, HZShading3D.builtin_id("watercolor")); b.paper = _f32(0.6)
			b.bloom = _f32(0.8); b.bloom_threshold = 0.75
		"retro":
			b.contrast = 1.25; b.saturation = 0.75; b.warmth = _f32(0.45); b.tint = 0xFFF0D8; b.vignette = 0.5
		"dusk":
			b.tone_map = TONE_FILMIC; b.exposure = _f32(0.1); b.warmth = _f32(0.4); b.tint = 0xFFEEE4; b.sky_light = 0xFFD8C4
			b.ground_light = 0x4A3C50; b.vignette = _f32(0.3); b.shader = maxi(0, HZShading3D.builtin_id("rim")); b.shader_colour = 0xFF9A50
			b.shader_params = [_f32(0.6), 3.0]
		"night":
			b.tone_map = TONE_FILMIC; b.exposure = _f32(-0.6); b.warmth = _f32(-0.6); b.saturation = _f32(0.8); b.sky_light = 0x8FA0D0
			b.ground_light = 0x202030; b.vignette = _f32(0.45)
		"mono":
			b.tone_map = TONE_FILMIC; b.saturation = 0; b.contrast = _f32(1.2); b.vignette = _f32(0.3)
		"hypercard":
			b.tone_map = TONE_FILMIC; b.exposure = _f32(0.1); b.contrast = _f32(1.1); b.sky_light = 0xFFFFFF; b.ground_light = 0x808080
			b.dither = 1
		_:
			return null
	b.preset = id.to_lower()
	return b


## One value as a script reads it (key as kept: exposure, toneMap …; Look3D.get)
func get_key(key: String) -> String:
	match key:
		"exposure":
			return HZShading3D.look_num(exposure)
		"toneMap":
			return "filmic" if tone_map == TONE_FILMIC else "none"
		"contrast":
			return HZShading3D.look_num(contrast)
		"saturation":
			return HZShading3D.look_num(saturation)
		"warmth":
			return HZShading3D.look_num(warmth)
		"tint":
			return _rgb(tint)
		"vignette":
			return HZShading3D.look_num(vignette)
		"skyLight":
			return _rgb(sky_light)
		"groundLight":
			return _rgb(ground_light)
		"defaultShader":
			return HZShading3D.shader_name(shader)
		"defaultShaderParams":
			return HZShading3D.params_text(shader, shader_params)
		"defaultShaderColor":
			return "" if shader_colour == null else _rgb(shader_colour)
		"dither":
			return DITHERS[dither]
		"ditherSize":
			return str(dither_size)
		"ditherInk":
			return _rgb(dither_ink)
		"ditherPaper":
			return _rgb(dither_paper)
		"bloom":
			return "" if bloom == 0 else HZShading3D.look_num(bloom) + "," + HZShading3D.look_num(bloom_threshold) + "," + HZShading3D.look_num(bloom_radius)
		"paper":
			return "" if paper == 0 else HZShading3D.look_num(paper) + "," + PAPERS[paper_kind]
	return ""


## The stack's property p as a script reads it (Scene3DLook.property)
func property(p: String) -> String:
	if p == "look3d":
		return preset
	return get_key(_key(p))


## This look with one value changed (empty: its default), or {"error": text} (Look3D.with)
func with_value(key: String, value: String) -> Variant:
	var b := copy()
	var v := value.strip_edges()
	var clear := v.is_empty()
	match key:
		"exposure", "contrast", "saturation", "warmth", "vignette":
			var n = 0.0
			if not clear:
				n = _number(key, v)
				if n is String:
					return {"error": n}
			match key:
				"exposure":
					b.exposure = 0.0 if clear else clampf(n, -3, 3)
				"contrast":
					b.contrast = 1.0 if clear else clampf(n, 0.5, 2)
				"saturation":
					b.saturation = 1.0 if clear else clampf(n, 0, 2)
				"warmth":
					b.warmth = 0.0 if clear else clampf(n, -1, 1)
				"vignette":
					b.vignette = 0.0 if clear else clampf(n, 0, 1)
		"toneMap":
			if clear or v.to_lower() == "none":
				b.tone_map = TONE_NONE
			elif v.to_lower() == "filmic":
				b.tone_map = TONE_FILMIC
			else:
				return {"error": "toneMap3D is none or filmic"}
		"tint", "skyLight", "groundLight", "defaultShaderColor", "ditherInk", "ditherPaper":
			var c = 0
			if not clear:
				c = _colour(key, v)
				if c is String:
					return {"error": c}
			match key:
				"tint":
					b.tint = 0xffffff if clear else c
				"skyLight":
					b.sky_light = 0xffffff if clear else c
				"groundLight":
					b.ground_light = 0xffffff if clear else c
				"defaultShaderColor":
					b.shader_colour = null if clear else c
				"ditherInk":
					b.dither_ink = 0 if clear else c
				"ditherPaper":
					b.dither_paper = 0xffffff if clear else c
		"defaultShader":
			var s := 0 if clear else HZShading3D.builtin_id(v)
			if s < 0 or not _can_be_default(s):
				var ok := PackedStringArray()
				for i in HZShading3D.builtin_count():
					if _can_be_default(i):
						ok.append(HZShading3D.shader_name(i))
				return {"error": "defaultShader3D is one of: " + ", ".join(ok)}
			if s != b.shader:
				b.shader_params = null
			b.shader = s
		"defaultShaderParams":
			if clear:
				b.shader_params = null
			else:
				var pp = HZShading3D.parse_params(b.shader, v)
				if pp is Dictionary:
					return pp
				b.shader_params = pp
		"dither":
			var d := 0 if clear else DITHERS.find(v.to_lower())
			if d < 0:
				return {"error": "dither3D is none, atkinson or ordered"}
			b.dither = d
		"ditherSize":
			if clear:
				b.dither_size = 1
			else:
				var n = _number(key, v)
				if n is String:
					return {"error": n}
				b.dither_size = HZPresets3D.jround(clampf(n, 1, 8))
		"bloom":
			var p := v.split(",")
			if clear:
				b.bloom = 0
				b.bloom_threshold = BLOOM_THRESHOLD
				b.bloom_radius = BLOOM_RADIUS
			else:
				var s = _number(key, p[0])
				if s is String:
					return {"error": s}
				b.bloom = clampf(s, 0, 4)
				b.bloom_threshold = BLOOM_THRESHOLD
				if p.size() >= 2 and not p[1].strip_edges().is_empty():
					var t = _number(key, p[1])
					if t is String:
						return {"error": t}
					b.bloom_threshold = clampf(t, 0, 1)
				b.bloom_radius = BLOOM_RADIUS
				if p.size() >= 3 and not p[2].strip_edges().is_empty():
					var r = _number(key, p[2])
					if r is String:
						return {"error": r}
					b.bloom_radius = clampf(r, 1, 64)
				if p.size() > 3:
					return {"error": "bloom3D is strength,threshold,radius"}
		"paper":
			var p := v.split(",")
			if clear:
				b.paper = 0
			else:
				var s = _number(key, p[0])
				if s is String:
					return {"error": s}
				b.paper = clampf(s, 0, 1)
			var k := 0
			if not clear and p.size() > 1:
				k = PAPERS.find(p[1].strip_edges().to_lower())
				if k < 0:
					return {"error": "paper3D's paper is washi, watercolor or canvas"}
			if p.size() > 2:
				return {"error": "paper3D is strength,paper"}
			b.paper_kind = k
		_:
			return {"error": key}
	b.preset = "custom"
	for pn in PRESETS:
		if of_preset(pn).same_as(b):
			b.preset = pn
			break
	return b


static func _can_be_default(id: int) -> bool:
	if id == 0:
		return true
	return bool(HZShading3D._info(id).get("canBeDefault", false))


func same_as(o: HZLook3D) -> bool:
	return exposure == o.exposure and contrast == o.contrast and saturation == o.saturation and warmth == o.warmth \
		and vignette == o.vignette and tone_map == o.tone_map and tint == o.tint and sky_light == o.sky_light \
		and ground_light == o.ground_light and shader == o.shader \
		and HZShading3D.params(shader, shader_params) == HZShading3D.params(o.shader, o.shader_params) \
		and shader_colour == o.shader_colour and dither == o.dither and dither_size == o.dither_size \
		and dither_ink == o.dither_ink and dither_paper == o.dither_paper and bloom == o.bloom \
		and bloom_threshold == o.bloom_threshold and bloom_radius == o.bloom_radius and paper == o.paper and paper_kind == o.paper_kind


## The stack's look property p set (Scene3DLook.setProperty): the new look, or {"error": text}
func set_property(p: String, value: String) -> Variant:
	if p == "look3d":
		var v := value.strip_edges()
		var l := of_preset("standard" if v.is_empty() else v)
		if l == null:
			return {"error": HZ._t("No such look: %s. Use one of: %s" % [v, ", ".join(PRESETS)],
				"その見た目はありません: %s。次のどれかを使ってください: %s" % [v, ", ".join(PRESETS)])}
		return l
	return with_value(_key(p), value)


## From kept text (the stack's <look3d>: one key=value a line); what it cannot read is left at the default (Look3D.parse)
static func parse(text: String) -> HZLook3D:
	var l := of_preset("standard")
	var rest := []
	for line in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		var eq := line.find("=")
		if eq <= 0:
			continue
		var k := line.substr(0, eq).strip_edges()
		var v := line.substr(eq + 1).strip_edges()
		if k == "defaultShader":
			var r = l.with_value(k, v)
			if r is HZLook3D:
				l = r
		else:
			rest.append([k, v])
	for kv in rest:
		if not (kv[0] in KEYS):
			continue
		var r = l.with_value(kv[0], kv[1])
		if r is HZLook3D:
			l = r
	return l


## What the frame and the materials read (Look3D's worked-out values)
func shading() -> HZShading3D.Look:
	var s := HZShading3D.Look.new()
	var e := _f32(pow(2.0, exposure))
	var w := warmth
	s.mul = [_f32(e * HZShading3D.lin(tint >> 16) * _f32(1 + _f32(0.12) * w)), _f32(e * HZShading3D.lin(tint >> 8) * _f32(1 + _f32(0.02) * w)),
		_f32(e * HZShading3D.lin(tint) * _f32(1 - _f32(0.15) * w))]
	s.filmic = tone_map == TONE_FILMIC
	s.contrast = contrast
	s.saturation = saturation
	s.vignette = vignette
	s.sky = [HZShading3D.lin(sky_light >> 16), HZShading3D.lin(sky_light >> 8), HZShading3D.lin(sky_light)]
	s.ground = [HZShading3D.lin(ground_light >> 16), HZShading3D.lin(ground_light >> 8), HZShading3D.lin(ground_light)]
	s.plain_ambient = sky_light == 0xffffff and ground_light == 0xffffff
	s.shader = shader
	s.shader_params = shader_params
	s.shader_colour = shader_colour
	return s


static func _rgb(c: int) -> String:
	return "%d,%d,%d" % [(c >> 16) & 255, (c >> 8) & 255, c & 255]


static func _number(key: String, v: String) -> Variant:
	var t := v.strip_edges()
	if t.is_valid_float() and is_finite(t.to_float()):
		return _f32(t.to_float())
	return key + "3D needs a number"


static func _colour(key: String, v: String) -> Variant:
	var p := v.split(",")
	if p.size() == 3 and p[0].strip_edges().is_valid_int() and p[1].strip_edges().is_valid_int() and p[2].strip_edges().is_valid_int():
		return clampi(p[0].strip_edges().to_int(), 0, 255) << 16 | clampi(p[1].strip_edges().to_int(), 0, 255) << 8 \
			| clampi(p[2].strip_edges().to_int(), 0, 255)
	return key + " needs a colour: red,green,blue from 0 to 255"
