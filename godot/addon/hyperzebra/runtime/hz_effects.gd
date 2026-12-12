class_name HZEffects
extends RefCounted
## The display effects of the effects property (HyperZebra's VisualEffects and ScreenEffects; GODOT-INTEROP-SPEC-ja.md §5.5):
## the text read as HyperZebra reads it (the same steps, amounts, ranges and errors), the amounts a timeline playing gives
## put in as AnimationSession.animatedEffects puts them, and the steps drawn by a shader made for their kinds on the
## Control they belong to (a part, a card's or background's picture, the card's layer, the background's, the stack's),
## made a canvas group so the shader reads what it and its children drew. The shader works in the Control's own
## coordinates (VERTEX: card pixels before its turn and size), so a part's effects go with it as HyperZebra's are worked out
## on the part's own layer. The colour steps are HyperZebra's sums; blur and glow take 64 samples of the gaussian (the
## Compatibility renderer makes no mipmaps of a canvas group), glitch's bands and grain's noise HyperZebra's hash at the
## card's clock. SVG filter markup (<…) and pixel filters (pixel …) are kept as the property's value and not drawn.

## The filter steps (VisualEffects.parse) and the screen effects (ScreenEffects.NAMES)
const FILTERS := ["blur", "saturate", "grayscale", "hue", "brightness", "contrast", "invert", "opacity", "sepia"]
const SCREEN := ["rgbshift", "glitch", "scanlines", "vignette", "grain", "glow", "zoomblur", "mirror", "pixelate"]
const MIRRORS := ["horizontal", "vertical", "kaleidoscope"]
## A timeline's effect amounts (Timeline.Property.effect) and the steps they are
const PROPERTIES := {"BLUR": "blur", "BRIGHTNESS": "brightness", "CONTRAST": "contrast", "SATURATE": "saturate", "HUE": "hue",
	"GRAYSCALE": "grayscale", "SEPIA": "sepia", "INVERT": "invert", "RGBSHIFT": "rgbshift", "GLITCH": "glitch",
	"SCANLINES": "scanlines", "VIGNETTE": "vignette", "GRAIN": "grain", "GLOW": "glow", "ZOOMBLUR": "zoomblur",
	"PIXELATE": "pixelate"}
const SEED := 0x5ca1ab1e
const GLITCH_STEP_US := 66666
const GRAIN_STEP_US := 33333
const GLOW_STEP := 4
## Most stages a shader takes (the uniform array's size)
const MAX_STAGES := 32

## The effects read from a text and a strength: {"text", "strength", "steps": [[kind, amount, mode]…], "drawn"}
static var _parsed := {}
static var _shaders := {}


# ---------------------------------------------------------------------------------------------- reading

## The effects of a text at a strength (VisualEffects.parse): {"text", "strength", "steps", "drawn"}, or {"error": [en, ja]}
static func parse(value: String, strength: float) -> Dictionary:
	var key := str(strength) + "|" + value
	if _parsed.has(key):
		return _parsed[key]
	var r := _parse(value, strength)
	if _parsed.size() > 256:
		_parsed.clear()
	_parsed[key] = r
	return r


static func _parse(value: String, strength: float) -> Dictionary:
	var text := _trim(value)
	if text == "" or text.to_lower() == "none":
		return {"text": "", "strength": strength, "steps": [], "drawn": true}
	if text.substr(0, 6).to_lower() == "pixel " or text.begins_with("<"):
		# (a pixel filter, SVG filter markup: kept, not drawn)
		return {"text": text, "strength": strength, "steps": [], "drawn": false}
	var steps := []
	for step in _split_steps(text):
		if step.strip_edges() == "":
			continue
		var words := _words(_trim(step))
		if words.size() > 2:
			return _err("An effect requires a name and a number", "効果には名前と数値を指定してください")
		var kind := words[0].to_lower()
		if kind in SCREEN:
			if kind == "mirror":
				var mode := "horizontal" if words.size() < 2 else words[1].to_lower()
				if not (mode in MIRRORS):
					return _err("mirror requires one of: " + ", ".join(MIRRORS), "mirrorには次のどれかを指定してください: " + ", ".join(MIRRORS))
				steps.append([kind, 100.0, mode])
				continue
			var sa = standard(kind) if words.size() < 2 else _number(words[1])
			if sa == null:
				return _err("An effect requires a finite number", "効果には有限の数値を指定してください")
			var r := screen_range(kind)
			if sa < r[0] or sa > r[1]:
				return _err("Effect amount is out of range", "効果の量が指定可能な範囲を超えています")
			steps.append([kind, float(sa), ""])
			continue
		var amount = (4.0 if kind == "blur" else 100.0) if words.size() < 2 else _number(words[1])
		if not (kind in FILTERS):
			return _err("Unknown visual effect: " + kind, "未対応の表示効果です: " + kind)
		if amount == null:
			return _err("An effect requires a finite number", "効果には有限の数値を指定してください")
		var high := 32.0 if kind == "blur" else (400.0 if kind in ["saturate", "brightness", "contrast"] else (360.0 if kind == "hue" else 100.0))
		var low := -360.0 if kind == "hue" else 0.0
		if amount < low or amount > high:
			return _err("Effect amount is out of range", "効果の量が指定可能な範囲を超えています")
		steps.append([kind, float(amount), ""])
	return {"text": text, "strength": strength, "steps": steps, "drawn": true}


static func _err(en: String, ja: String) -> Dictionary:
	return {"error": [en, ja]}


## Java's String.trim: the characters up to a space taken off both ends
static func _trim(s: String) -> String:
	var a := 0
	var b := s.length()
	while a < b and s.unicode_at(a) <= 32:
		a += 1
	while b > a and s.unicode_at(b - 1) <= 32:
		b -= 1
	return s.substr(a, b - a)


## The text split at ; and line ends ([;\n]+)
static func _split_steps(text: String) -> PackedStringArray:
	var out := PackedStringArray()
	var cur := ""
	for i in text.length():
		var ch := text[i]
		if ch == ";" or ch == "\n":
			if cur != "":
				out.append(cur)
			cur = ""
		else:
			cur += ch
	if cur != "":
		out.append(cur)
	return out


## The words of a step (\s+)
static func _words(step: String) -> PackedStringArray:
	var out := PackedStringArray()
	var cur := ""
	for i in step.length():
		var c := step.unicode_at(i)
		if c == 32 or c == 9 or c == 10 or c == 11 or c == 12 or c == 13:
			if cur != "":
				out.append(cur)
			cur = ""
		else:
			cur += step[i]
	if cur != "":
		out.append(cur)
	if out.is_empty():
		out.append("")
	return out


## A number as Float.parseFloat reads it (a float), or null
static func _number(w: String) -> Variant:
	var t := _trim(w)
	if t.ends_with("f") or t.ends_with("F") or t.ends_with("d") or t.ends_with("D"):
		t = t.substr(0, t.length() - 1)
	if not t.is_valid_float():
		return null
	var n := t.to_float()
	if is_nan(n) or is_inf(n):
		return null
	return _f32(n)


static func _f32(v: float) -> float:
	var a := PackedFloat32Array([v])
	return a[0]


## The lowest and highest amount of a screen effect (ScreenEffects.range)
static func screen_range(kind: String) -> Array:
	match kind:
		"rgbshift":
			return [0.0, 50.0]
		"pixelate":
			return [1.0, 64.0]
	return [0.0, 100.0]


## A screen effect's amount when it is written without one (ScreenEffects.standard)
static func standard(kind: String) -> float:
	match kind:
		"rgbshift":
			return 4.0
		"pixelate":
			return 8.0
		"glitch", "scanlines":
			return 50.0
		"vignette", "glow":
			return 60.0
		"grain":
			return 30.0
		"zoomblur":
			return 40.0
	return 100.0


## effectStrength from a value (VisualEffects.withStrength): the number, or {"error"}
static func strength_of(value: String) -> Variant:
	var n = _number(value)
	if n == null:
		return _err("An effect requires a finite number", "効果には有限の数値を指定してください")
	if n < 0 or n > 100:
		return _err("effectStrength requires a number from 0 to 100", "effectStrengthには0から100までの数値を指定してください")
	return n


## A number as the effectStrength gives it (UiHost.num): whole, or 4 places without the trailing zeros
static func num(v: float) -> String:
	if absf(v - roundf(v)) < 1e-9:
		return str(int(roundf(v)))
	var t := "%.4f" % v
	while t.ends_with("0"):
		t = t.substr(0, t.length() - 1)
	return t


# ---------------------------------------------------------------------------------------------- a timeline's amounts

## The effects with the amounts a timeline gives (values: property → [x, y, z]), as AnimationSession.animatedEffects: each
## animated effect in place of the same one of own's steps, or after them; one at its neutral amount left out. null when the
## values have no effect amount or own is SVG markup or a pixel filter
static func animated(own: Dictionary, values: Variant) -> Variant:
	if values == null or values.is_empty() or own.has("error"):
		return null
	var amounts := {}
	for p in values:
		if PROPERTIES.has(p):
			amounts[p] = float(values[p][0])
	if amounts.is_empty():
		return null
	var text: String = own.text
	if text.begins_with("<") or text.substr(0, 6).to_lower() == "pixel ":
		return null
	var steps := ""
	for step in _split_steps(text):
		if step.strip_edges() == "":
			continue
		var kind := _words(_trim(step))[0].to_lower()
		var p := _property_of(kind)
		if p != "" and amounts.has(p):
			var amount: float = amounts[p]
			amounts.erase(p)
			if not _neutral(p, amount):
				steps = _step(steps, kind, amount)
		else:
			steps += ("; " if steps != "" else "") + _trim(step)
	for p in PROPERTIES:
		if amounts.has(p) and not _neutral(p, amounts[p]):
			steps = _step(steps, PROPERTIES[p], amounts[p])
	var made := parse(steps, own.strength)
	return null if made.has("error") else made


static func _property_of(kind: String) -> String:
	for p in PROPERTIES:
		if PROPERTIES[p] == kind:
			return p
	return ""


static func _neutral(p: String, amount: float) -> bool:
	var rounded := floorf(amount * 100 + 0.5) / 100.0
	if p == "PIXELATE":
		return rounded <= 1
	return rounded == (100.0 if p in ["BRIGHTNESS", "CONTRAST", "SATURATE"] else 0.0)


static func _step(steps: String, kind: String, amount: float) -> String:
	var rounded := floorf(amount * 100 + 0.5) / 100.0
	var n := str(int(rounded)) if rounded == roundf(rounded) else str(rounded)
	return steps + ("; " if steps != "" else "") + kind + " " + n


# ---------------------------------------------------------------------------------------------- padding and time

## Card pixels the steps may reach past what was drawn (SvgFilter.padding with ScreenEffects.padding)
static func padding(steps: Array) -> int:
	var pad := 0
	for s in steps:
		match s[0]:
			"blur":
				pad += int(ceil(3.0 * s[1]))
			"rgbshift":
				pad += int(ceil(s[1]))
			"glow":
				pad += 3 * _glow_radius(s[1]) * GLOW_STEP
	return pad


static func _glow_radius(amount: float) -> int:
	return 0 if amount <= 0 else 1 + int(amount / 25)


## Whether the picture changes with the time (glitch, grain)
static func timed(steps: Array) -> bool:
	for s in steps:
		if (s[0] == "glitch" or s[0] == "grain") and s[1] > 0:
			return true
	return false


# ---------------------------------------------------------------------------------------------- 32-bit sums (ScreenEffects.mix)

static func _u32(x: int) -> int:
	return x & 0xFFFFFFFF


static func _i32(x: int) -> int:
	x &= 0xFFFFFFFF
	return x - 0x100000000 if x >= 0x80000000 else x


static func _mul32(a: int, b: int) -> int:
	a &= 0xFFFFFFFF
	b &= 0xFFFFFFFF
	var lo := a * (b & 0xFFFF)
	var hi := ((a * (b >> 16)) & 0xFFFF) << 16
	return (lo + hi) & 0xFFFFFFFF


static func mix(v: int) -> int:
	v &= 0xFFFFFFFF
	v ^= v >> 16
	v = _mul32(v, 0x7feb352d)
	v ^= v >> 15
	v = _mul32(v, 0x846ca68b)
	v ^= v >> 16
	return v


## The bands glitch moves at a time step on a layer w × h (ScreenEffects.glitch): [[y0, height, dx, split]…], empty at a
## step without a glitch
static func glitch_bands(amount: float, step: int, w: int, h: int) -> Array:
	if amount <= 0 or w <= 0 or h <= 0:
		return []
	var k := mix(SEED ^ _i32(step) ^ _mul32(_i32(step >> 32), 31))
	if k % 100 >= amount:
		return []
	var r := mix(k + w * 7919 + h)
	var bands := 1 + r % (1 + int(amount / 15))
	var max_shift := maxi(1, int(w * amount / 1000))
	var tall := maxi(1, h / 12)
	var out := []
	for b in bands:
		r = mix(r + _mul32(b, 0x9e3779b9))
		var y0 := r % h
		r = mix(r)
		var bh := maxi(1, h / 100) + r % tall
		r = mix(r)
		var dx := r % (2 * max_shift + 1) - max_shift
		var split := maxi(1, absi(dx) / 3)
		out.append([y0, mini(h, y0 + bh) - y0, dx, split])
	return out


## The first number of grain's hash at a time step (SEED + s × 0x27d4eb2d, ScreenEffects.grain), as a signed 32-bit value
static func grain_base(step: int) -> int:
	var s := _i32(_i32(step) ^ _mul32(_i32(step >> 32), 31))
	return _i32(SEED + _mul32(s, 0x27d4eb2d))


# ---------------------------------------------------------------------------------------------- the shader

## The stages of drawn steps: [[kind, mode, from]…] (from: a strength stage's input stage)
static func _signature(stages: Array) -> String:
	var b := ""
	for s in stages:
		b += "%s:%s:%d," % [s[0], s[1], s[2]]
	return b


static func shader_for(stages: Array) -> Shader:
	var sig := _signature(stages)
	if _shaders.has(sig):
		return _shaders[sig]
	var sh := Shader.new()
	sh.code = shader_code(stages)
	_shaders[sig] = sh
	return sh


const _HEAD := """shader_type canvas_item;
render_mode unshaded;
uniform sampler2D st : hint_screen_texture, repeat_disable, filter_linear;
uniform float amt[32];
uniform vec4 region;
uniform vec4 bands[8];
uniform int band_n;
uniform int grain_base;
varying vec2 lp;

void vertex() {
	lp = VERTEX;
}

vec4 unpre(vec4 c) {
	return c.a > 0.0001 ? vec4(c.rgb / c.a, c.a) : vec4(0.0);
}

vec4 s0(vec2 p, vec2 o, mat2 M) {
	p = clamp(p, region.xy + vec2(0.5), region.xy + region.zw - vec2(0.5));
	return unpre(texture(st, o + M * p));
}
"""


## The shader's text for these stages: each stage a function of the one before (s0: what was drawn), the last one's colour
## the fragment's
static func shader_code(stages: Array) -> String:
	var heavy := 0
	for s in stages:
		if s[0] in ["blur", "glow", "zoomblur", "pixelate"]:
			heavy += 1
	var taps := 64 if heavy <= 1 else 16
	var b := _HEAD
	for i in stages.size():
		var k := i + 1
		var p := "s%d" % i
		var kind: String = stages[i][0]
		var mode: String = stages[i][1]
		b += "\nvec4 s%d(vec2 p, vec2 o, mat2 M) {\n\tfloat a = amt[%d];\n" % [k, k]
		match kind:
			"saturate", "grayscale":
				b += "\tvec4 c = %s(p, o, M);\n" % p
				b += "\tfloat v = %s;\n" % ("a / 100.0" if kind == "saturate" else "1.0 - a / 100.0")
				b += "\tmat3 m = mat3(vec3(.213 + .787 * v, .213 - .213 * v, .213 - .213 * v), vec3(.715 - .715 * v, .715 + .285 * v, .715 - .715 * v), vec3(.072 - .072 * v, .072 - .072 * v, .072 + .928 * v));\n"
				b += "\tc.rgb = clamp(m * c.rgb, 0.0, 1.0);\n\treturn c;\n"
			"hue":
				b += "\tvec4 c = %s(p, o, M);\n" % p
				b += "\tfloat cs = cos(radians(a)), sn = sin(radians(a));\n"
				b += "\tmat3 m = mat3(vec3(.213 + cs * .787 - sn * .213, .213 - cs * .213 + sn * .143, .213 - cs * .213 - sn * .787),"
				b += " vec3(.715 - cs * .715 - sn * .715, .715 + cs * .285 + sn * .140, .715 - cs * .715 + sn * .715),"
				b += " vec3(.072 - cs * .072 + sn * .928, .072 - cs * .072 - sn * .283, .072 + cs * .928 + sn * .072));\n"
				b += "\tc.rgb = clamp(m * c.rgb, 0.0, 1.0);\n\treturn c;\n"
			"brightness":
				b += "\tvec4 c = %s(p, o, M);\n\tc.rgb = clamp(c.rgb * (a / 100.0), 0.0, 1.0);\n\treturn c;\n" % p
			"contrast":
				b += "\tvec4 c = %s(p, o, M);\n\tfloat s = a / 100.0;\n\tc.rgb = clamp(c.rgb * s + (1.0 - s) / 2.0, 0.0, 1.0);\n\treturn c;\n" % p
			"invert":
				b += "\tvec4 c = %s(p, o, M);\n\tc.rgb = clamp(c.rgb * (1.0 - 2.0 * a / 100.0) + a / 100.0, 0.0, 1.0);\n\treturn c;\n" % p
			"opacity":
				b += "\tvec4 c = %s(p, o, M);\n\tc.a = clamp(c.a * (a / 100.0), 0.0, 1.0);\n\treturn c;\n" % p
			"sepia":
				b += "\tvec4 c = %s(p, o, M);\n\tfloat t = a / 100.0;\n" % p
				b += "\tmat3 m = mat3(vec3(1.0 - .607 * t, .349 * t, .272 * t), vec3(.769 * t, 1.0 - .314 * t, .534 * t), vec3(.189 * t, .168 * t, 1.0 - .869 * t));\n"
				b += "\tc.rgb = clamp(m * c.rgb, 0.0, 1.0);\n\treturn c;\n"
			"blur":
				b += "\tif (a < 0.05) { return %s(p, o, M); }\n" % p
				b += "\tvec4 acc = vec4(0.0);\n"
				b += "\tfor (int i = 0; i < %d; i++) {\n" % taps
				b += "\t\tfloat u = (float(i) + 0.5) / %d.0;\n" % taps
				b += "\t\tfloat r = a * sqrt(-2.0 * log(1.0 - u));\n\t\tfloat th = float(i) * 2.39996323;\n"
				b += "\t\tvec4 t = %s(p + vec2(cos(th), sin(th)) * r, o, M);\n\t\tacc += vec4(t.rgb * t.a, t.a);\n\t}\n" % p
				b += "\tacc /= %d.0;\n\treturn unpre(acc);\n" % taps
			"rgbshift":
				b += "\tfloat s = floor(a + 0.5);\n\tif (s <= 0.0) { return %s(p, o, M); }\n" % p
				b += "\tvec4 cr = %s(p - vec2(s, 0.0), o, M), cg = %s(p, o, M), cb = %s(p + vec2(s, 0.0), o, M);\n" % [p, p, p]
				b += "\tfloat al = max(cr.a, max(cg.a, cb.a));\n\tif (al <= 0.0) { return vec4(0.0); }\n"
				b += "\treturn vec4(cr.r * cr.a / al, cg.g * cg.a / al, cb.b * cb.a / al, al);\n"
			"glitch":
				b += "\tvec2 q = p - region.xy;\n\tfloat y = floor(q.y), x = floor(q.x), w = region.z;\n\tint hit = -1;\n"
				b += "\tfor (int i = 0; i < 8; i++) {\n\t\tif (i >= band_n) { break; }\n"
				b += "\t\tif (y >= bands[i].x && y < bands[i].x + bands[i].y) { hit = i; }\n\t}\n"
				b += "\tif (hit < 0) { return %s(p, o, M); }\n" % p
				b += "\tvec4 bd = bands[hit];\n\tvec2 row = region.xy + vec2(0.5, y + 0.5);\n"
				b += "\tvec4 cr = %s(row + vec2(mod(x - bd.z - bd.w, w), 0.0), o, M);\n" % p
				b += "\tvec4 cg = %s(row + vec2(mod(x - bd.z, w), 0.0), o, M);\n" % p
				b += "\tvec4 cb = %s(row + vec2(mod(x - bd.z + bd.w, w), 0.0), o, M);\n" % p
				b += "\tfloat al = max(cr.a, max(cg.a, cb.a));\n\tif (al <= 0.0) { return vec4(0.0); }\n"
				b += "\treturn vec4(cr.r * cr.a / al, cg.g * cg.a / al, cb.b * cb.a / al, al);\n"
			"scanlines":
				b += "\tvec4 c = %s(p, o, M);\n" % p
				b += "\tif (a > 0.0 && mod(floor(p.y - region.y), 2.0) >= 1.0) { c.rgb *= (256.0 - floor(a * 128.0 / 100.0)) / 256.0; }\n\treturn c;\n"
			"vignette":
				b += "\tvec4 c = %s(p, o, M);\n" % p
				b += "\tvec2 hw = region.zw / 2.0;\n\tvec2 n = (p - region.xy - hw) / hw;\n\tfloat v = (dot(n, n) - 0.35) / 1.3;\n"
				b += "\tif (a > 0.0 && v > 0.0) { v = min(v, 1.0); v = v * v * (3.0 - 2.0 * v); c.rgb *= 1.0 - a / 100.0 * 0.9 * v; }\n\treturn c;\n"
			"grain":
				b += "\tvec4 c = %s(p, o, M);\n\tif (a <= 0.0 || c.a <= 0.0) { return c; }\n" % p
				b += "\tvec2 q = floor(p - region.xy);\n"
				b += "\tuint h = uint(grain_base) + uint(int(q.y)) * 1663821227u + uint(int(q.x)) * 374761393u;\n"
				b += "\th ^= h >> 16u; h *= 2146121005u; h ^= h >> 15u; h *= 2221713035u; h ^= h >> 16u;\n"
				b += "\tint n = int(h >> 24u);\n\tif (n >= 128) { n -= 256; }\n"
				b += "\tfloat d = trunc(float(n) * floor(a + 0.5) / 200.0) / 255.0;\n"
				b += "\tc.rgb = clamp(c.rgb + vec3(d), 0.0, 1.0);\n\treturn c;\n"
			"glow":
				b += "\tvec4 c = %s(p, o, M);\n\tif (a <= 0.0) { return c; }\n" % p
				b += "\tfloat rr = 1.0 + floor(a / 25.0);\n\tfloat sg = 4.0 * sqrt(rr * (rr + 1.0));\n\tvec3 g = vec3(0.0);\n"
				b += "\tfor (int i = 0; i < %d; i++) {\n" % taps
				b += "\t\tfloat u = (float(i) + 0.5) / %d.0;\n" % taps
				b += "\t\tfloat r = sg * sqrt(-2.0 * log(1.0 - u));\n\t\tfloat th = float(i) * 2.39996323;\n"
				b += "\t\tvec4 t = %s(p + vec2(cos(th), sin(th)) * r, o, M);\n" % p
				b += "\t\tfloat l = dot(t.rgb, vec3(54.0, 183.0, 19.0)) * 255.0 / 256.0;\n"
				b += "\t\tif (l > 140.0) { g += t.rgb * (min(255.0, (l - 140.0) * 255.0 / 100.0) * t.a / 255.0); }\n\t}\n"
				b += "\tg *= a * 1.5 / 100.0 / %d.0;\n" % taps
				b += "\tif (max(g.r, max(g.g, g.b)) < 1.0 / 255.0) { return c; }\n"
				b += "\tif (c.a >= 0.999) { return vec4(min(c.rgb + g, vec3(1.0)), 1.0); }\n"
				b += "\tvec3 pr = c.rgb * c.a + g;\n\tfloat na = max(c.a, min(1.0, max(pr.r, max(pr.g, pr.b))));\n"
				b += "\tif (na <= 0.0) { return vec4(0.0); }\n\treturn vec4(min(pr / na, vec3(1.0)), na);\n"
			"zoomblur":
				b += "\tfloat reach = a / 100.0 * 0.25;\n\tif (reach <= 0.0) { return %s(p, o, M); }\n" % p
				b += "\tvec2 cen = region.xy + floor(region.zw / 2.0) + vec2(0.5);\n\tvec4 acc = vec4(0.0);\n"
				b += "\tfor (int i = 0; i < 16; i++) {\n\t\tfloat k = 1.0;\n"
				b += "\t\tif ((i & 1) != 0) { k *= 1.0 - reach / 8.0; }\n\t\tif ((i & 2) != 0) { k *= 1.0 - reach / 4.0; }\n"
				b += "\t\tif ((i & 4) != 0) { k *= 1.0 - reach / 2.0; }\n\t\tif ((i & 8) != 0) { k *= 1.0 - reach; }\n"
				b += "\t\tvec4 t = %s(cen + (p - cen) * k, o, M);\n\t\tacc += vec4(t.rgb * t.a, t.a);\n\t}\n" % p
				b += "\treturn acc.a > 0.0 ? vec4(acc.rgb / acc.a, acc.a / 16.0) : vec4(0.0);\n"
			"mirror":
				b += "\tvec2 q = p - region.xy;\n"
				if mode == "kaleidoscope":
					b += "\tvec2 cc = floor(region.zw / 2.0);\n\tvec2 d = abs(floor(q) - cc);\n"
					b += "\tfloat far = max(d.x, d.y), near = min(d.x, d.y);\n"
					b += "\tq = vec2(max(0.0, cc.x - far), max(0.0, cc.y - near)) + vec2(0.5);\n"
				elif mode == "vertical":
					b += "\tif (floor(q.y) >= floor(region.w / 2.0)) { q.y = region.w - q.y; }\n"
				else:
					b += "\tif (floor(q.x) >= floor(region.z / 2.0)) { q.x = region.z - q.x; }\n"
				b += "\treturn %s(region.xy + q, o, M);\n" % p
			"pixelate":
				b += "\tfloat n = max(1.0, floor(a + 0.5));\n\tif (n <= 1.0) { return %s(p, o, M); }\n" % p
				b += "\tvec2 q = p - region.xy;\n\tvec2 b0 = floor(q / n) * n;\n\tvec2 b1 = min(b0 + vec2(n), region.zw);\n"
				b += "\tint kk = int(min(n, %s));\n\tvec4 acc = vec4(0.0);\n" % ("4.0" if heavy <= 1 else "2.0")
				b += "\tfor (int j = 0; j < 4; j++) {\n\t\tif (j >= kk) { break; }\n\t\tfor (int i = 0; i < 4; i++) {\n\t\t\tif (i >= kk) { break; }\n"
				b += "\t\t\tvec4 t = %s(region.xy + b0 + (vec2(float(i), float(j)) + 0.5) * (b1 - b0) / float(kk), o, M);\n" % p
				b += "\t\t\tacc += vec4(t.rgb * t.a, t.a);\n\t\t}\n\t}\n"
				b += "\treturn acc.a > 0.0 ? vec4(acc.rgb / acc.a, acc.a / float(kk * kk)) : vec4(0.0);\n"
			"strength":
				# (the steps of one owner as strong as its effectStrength: its input and its output mixed, VisualEffects)
				b += "\tvec4 x = s%d(p, o, M), y = %s(p, o, M);\n" % [int(stages[i][2]), p]
				b += "\tfloat aa = x.a * (1.0 - a), ab = y.a * a, al = aa + ab;\n"
				b += "\treturn al > 0.0 ? vec4((x.rgb * aa + y.rgb * ab) / al, al) : vec4(0.0);\n"
			_:
				b += "\treturn %s(p, o, M);\n" % p
		b += "}\n"
	b += "\nvoid fragment() {\n"
	b += "\tmat2 L = mat2(dFdx(lp), dFdy(lp));\n"
	b += "\tfloat det = L[0].x * L[1].y - L[1].x * L[0].y;\n"
	b += "\tif (abs(det) < 1e-12) { discard; }\n"
	b += "\tmat2 M = mat2(dFdx(SCREEN_UV), dFdy(SCREEN_UV)) * inverse(L);\n"
	b += "\tvec2 o = SCREEN_UV - M * lp;\n"
	b += "\tvec4 c = s%d(lp, o, M);\n" % stages.size()
	# (the opacity the Control is drawn at is in what its children drew already)
	b += "\tCOLOR = c;\n}\n"
	return b


# ---------------------------------------------------------------------------------------------- drawing

## The stages of what is drawn on one Control: each owner's steps (its own, then a panel's …) followed by a strength stage
## when that owner's strength is under 100. segments: [[steps, strength]…]. Returns [stages, amounts]
static func stages_of(segments: Array) -> Array:
	var stages := []
	var amounts := PackedFloat32Array([0.0])
	for seg in segments:
		var steps: Array = seg[0]
		var strength: float = seg[1]
		if steps.is_empty() or strength <= 0:
			continue
		var from := stages.size()
		for s in steps:
			if stages.size() >= MAX_STAGES - 2:
				break
			stages.append([s[0], s[2], 0])
			amounts.append(s[1])
		if strength < 100:
			stages.append(["strength", "", from])
			amounts.append(strength / 100.0)
	return [stages, amounts]


## Lays the stages on the Control (a canvas group and the shader), or takes them off (no stages). region: the rectangle in
## its own coordinates the effects work on; pad: card pixels they may reach past it; time_us: the card's clock (glitch,
## grain); grow: the region taken larger by the padding (a part's, not the card's)
static func draw(item: Control, segments: Array, region: Rect2, time_us: int, grow := true) -> void:
	var made := stages_of(segments)
	var stages: Array = made[0]
	var rid := item.get_canvas_item()
	if stages.is_empty():
		if item.has_meta(&"hz_fx"):
			item.remove_meta(&"hz_fx")
			RenderingServer.canvas_item_set_canvas_group_mode(rid, RenderingServer.CANVAS_GROUP_MODE_DISABLED)
			item.material = item.get_meta(&"hz_fx_material") if item.has_meta(&"hz_fx_material") else null
			item.remove_meta(&"hz_fx_material")
		return
	var steps := []
	for seg in segments:
		steps.append_array(seg[0])
	var pad := padding(steps)
	var mat: ShaderMaterial = null
	if item.has_meta(&"hz_fx"):
		mat = item.get_meta(&"hz_fx")
	else:
		if item.material != null:
			item.set_meta(&"hz_fx_material", item.material)
		mat = ShaderMaterial.new()
		item.set_meta(&"hz_fx", mat)
		item.material = mat
	var sh := shader_for(stages)
	if mat.shader != sh:
		mat.shader = sh
	if item.material != mat:
		item.material = mat
	var margin := float(pad + 2) * 4.0
	RenderingServer.canvas_item_set_canvas_group_mode(rid, RenderingServer.CANVAS_GROUP_MODE_TRANSPARENT, margin, true, margin, false)
	var amounts: PackedFloat32Array = made[1]
	amounts.resize(MAX_STAGES)
	mat.set_shader_parameter(&"amt", amounts)
	var r := region.grow(pad) if grow else region
	mat.set_shader_parameter(&"region", Vector4(r.position.x, r.position.y, r.size.x, r.size.y))
	var bands := []
	var base := 0
	for s in steps:
		if s[0] == "glitch" and s[1] > 0 and bands.is_empty():
			bands = glitch_bands(s[1], floori(time_us / float(GLITCH_STEP_US)), int(r.size.x), int(r.size.y))
		elif s[0] == "grain" and s[1] > 0:
			base = grain_base(floori(time_us / float(GRAIN_STEP_US)))
	var bv := PackedVector4Array()
	for bd in bands:
		bv.append(Vector4(bd[0], bd[1], bd[2], bd[3]))
	bv.resize(8)
	mat.set_shader_parameter(&"bands", bv)
	mat.set_shader_parameter(&"band_n", bands.size())
	mat.set_shader_parameter(&"grain_base", base)


# ---------------------------------------------------------------------------------------------- the card shown

## The runtime (HZ)
var hz
## The Controls drawn with effects now, and the key of what was drawn on each
var _drawn := {}
## The Controls looked at again at each frame: a timeline gives them amounts, or their effects change with the time
var _live := {}


func _init(runtime = null) -> void:
	hz = runtime


## The effects a node has of its own: its effects property; a picture's, its layer's pictureEffects ({} for none)
func own_of(n: Object) -> Dictionary:
	if n is TextureRect and n.get_parent() is HZLayer:
		var l: HZLayer = n.get_parent()
		return parse(l.picture_effects, l.picture_effect_strength)
	if n is HZPart or n is HZLayer or n is HZStack or n is HZPanel:
		return parse(n.effects, n.effect_strength)
	return {}


## The amounts a timeline playing gives a node now (property → [x, y, z]), or null
func values_of(n: Object) -> Variant:
	if n is HZCard and n == hz.this_card:
		return hz.timelines.card_values if not hz.timelines.card_values.is_empty() else null
	if n is HZPart and n.hz_pose != null:
		return n.hz_pose.get("fx")
	if n is HZPanel:
		return hz.timelines.panel_values(n)
	return null


## The effects of one owner as drawn now: its own with a timeline's amounts ([steps, strength], or null for none)
func _segment(n: Object) -> Variant:
	var own := own_of(n)
	if not own.has("steps"):
		return null
	var made = animated(own, values_of(n))
	var use: Dictionary = made if made != null else own
	if use.steps.is_empty():
		return null
	return [use.steps, use.strength]


## What is drawn on a node: [[steps, strength]…]: its own, then its panel's (a part of a panel: the panel's effects worked on
## each of its parts after the part's own, an approximation of HyperZebra's working them on the parts drawn together)
func segments_of(n: Control) -> Array:
	var out := []
	var s = _segment(n)
	if s != null:
		out.append(s)
	if n is HZPart:
		var panel: HZPanel = hz.panel_of(n)
		if panel != null:
			var ps = _segment(panel)
			if ps != null:
				out.append(ps)
	return out


## The card's playback clock now, to the millisecond (AnimationSession.pixelEffectTime)
func card_time() -> int:
	return hz.timelines.card_us() / 1000 * 1000


## The node's effects drawn as they are now (nothing done when they are drawn so already)
func refresh(n: Control) -> void:
	if n == null or not is_instance_valid(n):
		return
	var segs := segments_of(n)
	var steps := []
	for s in segs:
		steps.append_array(s[0])
	var timed_now := timed(steps)
	var t := card_time() if timed_now else 0
	var whole := n is HZLayer or n is HZStack or n is TextureRect
	var region := Rect2(Vector2.ZERO, hz.stack.data.card_size if whole and hz.stack != null and hz.stack.data != null else n.size)
	var key := ""
	if not steps.is_empty():
		key = str(segs) + str(region)
		if timed_now:
			key += "|%d|%d" % [floori(t / float(GLITCH_STEP_US)), floori(t / float(GRAIN_STEP_US))]
	var live := timed_now or values_of(n) != null
	if n is HZPart and hz.panel_of(n) != null and values_of(hz.panel_of(n)) != null:
		live = true
	if live:
		_live[n] = true
	else:
		_live.erase(n)
	if _drawn.get(n, "") == key:
		return
	if key == "":
		_drawn.erase(n)
		draw(n, [], region, 0)
	else:
		_drawn[n] = key
		draw(n, segs, region, t, not whole)
	if n is HZCard or n is HZStack:
		_card_layer()


## The card's effects are worked on its own layer, not the background's (the background's picture, 3D and parts:
## CardRenderer): the background's node is taken out of the card's canvas group by drawing it below (z_index -1). When the
## stack too has effects its group would lose the background so, and the card's take it in (an approximation)
func _card_layer() -> void:
	var bg = hz.background_of()
	if bg == null:
		return
	bg.z_index = -1 if _drawn.has(hz.this_card) and not _drawn.has(hz.stack) else 0


## The nodes of the card shown that may have effects: the stack, the card, its background, their pictures and parts
func _nodes() -> Array:
	var out: Array = [hz.stack, hz.this_card]
	var bg = hz.background_of()
	if bg != null:
		out.append(bg)
	for layer in [bg, hz.this_card]:
		if layer == null:
			continue
		for k in layer.get_children():
			if k is HZPart or k is TextureRect:
				out.append(k)
	return out


## Another card is shown (or the stack opened): its effects drawn afresh
func card_shown() -> void:
	_live.clear()
	for n in _drawn.keys():
		if not is_instance_valid(n):
			_drawn.erase(n)
	for n in _nodes():
		refresh(n)
	_card_layer()


## A script set an object's effects (a panel's: its parts', a card's or background's pictureEffects: its pictures')
func changed(n: Object) -> void:
	if hz.this_card == null:
		return
	if n is HZPanel:
		for p in hz.panel_members(n):
			refresh(p)
		return
	if n is HZLayer:
		for k in n.get_children():
			if k is TextureRect:
				refresh(k)
	if n is Control:
		refresh(n)


## One frame: the nodes a timeline gives amounts to, and those that change with the time, drawn again
func tick() -> void:
	if hz.this_card == null:
		return
	var posed: Array = hz.timelines.posed_parts()
	var card_moved: bool = not hz.timelines.card_values.is_empty()
	if _live.is_empty() and posed.is_empty() and not card_moved:
		return
	var todo := _live.keys()
	for p in posed:
		if not _live.has(p):
			todo.append(p)
	if card_moved and not _live.has(hz.this_card):
		todo.append(hz.this_card)
	for n in todo:
		if is_instance_valid(n) and n.is_inside_tree():
			refresh(n)
		else:
			_live.erase(n)
