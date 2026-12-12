@tool
class_name HZEmitter2D
extends Node2D
## A particle emitter of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4), as HyperZebra's OEmitter and the
## core's Emitters: it sends out particles, which are no objects (number arrays, moved at each game step after the sprites),
## drawn by the sprite layer (HZSpriteView) among the sprites by depth. Its random numbers are SplitMix64 from its seed (its id
## when 0), started again at each visit of the card, so the same particles come out as in HyperZebra. Its node is a child of
## its owner's "Sprites" node; its settings are kept as HyperZebra writes them ("name: value" lines, the properties form).

@export var hz_id: int = 0
@export var hz_name: String = ""
@export var depth: float = 0.0
## The settings as the stack keeps them (OEmitter's attributes: a line each, "name: value"), read when it comes in
@export_multiline var settings: String = ""
## Whether it sends particles out now (start / stop emitter2D)
@export var emitting: bool = true
var spawned := false
var dead := false
var _read := false

# ---- the settings (OEmitter's fields, the same defaults)
var x := 0.0
var y := 0.0
var emit_rate := 20.0
var duration := 0.0
## it starts again every so many seconds (0: never), sending out for its duration in each (0: all of it)
var cycle := 0.0
## the seconds it has run already when it begins (a card's visit, made), at most MOST_WARM_UP
var warm_up := 0.0
var delete_when_done := false
## point, circle (a = radius), rect (a, b = width, height), line (a,b to c,d from its loc)
var shape := "point"
var shape_a := 0.0
var shape_b := 0.0
var shape_c := 0.0
var shape_d := 0.0
var life_min := 0.6
var life_max := 1.2
var speed_min := 40.0
var speed_max := 80.0
var direction := 270.0
var spread := 30.0
var gravity_x := 0.0
var gravity_y := 0.0
var drag := 0.0
var size_start := 8.0
var size_end := 2.0
var color_start := 0xFFFFFF
var color_end := 0xFFFFFF
var opacity_start := 100.0
var opacity_end := 0.0
## the values between the start and the end, spread evenly over the life (none: from the start straight to the end)
var size_middle: Array = []
var color_middle: Array = []
var opacity_middle: Array = []
var spin_min := 0.0
var spin_max := 0.0
## the turn a particle comes out at (degrees, a range): 0,360 any
var angle_min := 0.0
var angle_max := 360.0
## a picture particle's pixels times the particle's colour (false: the picture's own colours)
var tint := false
## circle, square, spark, star, or a picture of the stack (an icon by name or id)
var particle := "circle"
## normal or add
var blend := "normal"
var attach_to := ""
var offset_x := 0.0
var offset_y := 0.0
## stage (a particle stays where it came out) or local (they move with the emitter)
var space := "stage"
var max_particles := 2000
var seed_value := 0
## the preset last set (only its name: the settings hold what it set)
var preset := ""

# ---- the particles (a playing state: not kept)
## each particle: x, y (stage, or from the emitter's loc when local), vx, vy, age, life, turn, spin (float32, as HyperZebra)
var parts := PackedFloat32Array()
var count := 0
var owed := 0.0
var elapsed := 0.0
var random := 0
var started := false
var finished := false
var emitted_any := false
## a count of the changes (the view makes its picture again)
var steps := 0

## The most particles on a card at once (all its emitters)
const CARD_MAX := 50000
const STRIDE := 8
## a spark's length beyond its size: this many seconds of its speed
const SPARK := 0.04

## SplitMix64 (ParticleCore), the constants as signed 64-bit numbers
const GOLDEN := -7046029254386353131
const _SEED_ADD := 2685821657736338717
const _MIX1 := -4658895280553007687
const _MIX2 := -7723592293110705685

## The presets (OEmitter.PRESETS): what each sets, the others back to their defaults
const PRESETS := {
	"fire": ["emitRate", "60", "emitShape", "rect 14,4", "lifetime", "0.4,0.9", "speed", "30,70", "direction", "270", "spread", "25",
		"gravity", "0,-40", "size", "14,3", "color", "255,210,90,230,40,0", "opacity", "90,0", "blend", "add"],
	"smoke": ["emitRate", "18", "emitShape", "circle 6", "lifetime", "1.5,2.5", "speed", "15,35", "direction", "270", "spread", "30",
		"gravity", "6,-10", "drag", "0.3", "size", "10,36", "color", "120,120,120,170,170,170", "opacity", "45,0"],
	"explosion": ["emitRate", "900", "duration", "0.06", "deleteWhenDone", "true", "emitShape", "circle 4", "lifetime", "0.3,0.8",
		"speed", "80,260", "spread", "360", "drag", "0.85", "size", "10,2", "color", "255,240,160,230,60,0", "opacity", "100,0", "blend", "add"],
	"sparkle": ["emitRate", "14", "emitShape", "circle 16", "lifetime", "0.4,0.9", "speed", "5,20", "spread", "360",
		"size", "7,0", "color", "255,255,200", "opacity", "100,0", "spin", "90,180", "particle", "star", "blend", "add"],
	"rain": ["emitRate", "120", "emitShape", "line -400,0,400,0", "lifetime", "1,1.4", "speed", "380,460", "direction", "100",
		"spread", "2", "size", "2,2", "color", "160,190,255", "opacity", "70,50", "particle", "spark"],
	"snow": ["emitRate", "30", "emitShape", "line -400,0,400,0", "lifetime", "5,7", "speed", "20,45", "direction", "90",
		"spread", "40", "gravity", "0,4", "size", "4,3", "color", "255,255,255", "opacity", "90,70"],
	"dust": ["emitRate", "25", "emitShape", "rect 20,2", "lifetime", "0.4,0.8", "speed", "10,40", "direction", "270",
		"spread", "120", "gravity", "0,60", "drag", "0.5", "size", "5,9", "color", "190,170,140", "opacity", "60,0"],
	"confetti": ["emitRate", "400", "duration", "0.1", "deleteWhenDone", "true", "lifetime", "1.8,2.8", "speed", "120,280",
		"direction", "270", "spread", "70", "gravity", "0,220", "drag", "0.6", "size", "7,7", "color", "255,80,120,80,170,255", "opacity", "100,100",
		"spin", "-360,360", "particle", "square"],
	"trail": ["emitRate", "50", "lifetime", "0.3,0.5", "speed", "0,10", "spread", "360", "size", "8,0",
		"color", "120,200,255,60,90,255", "opacity", "70,0", "blend", "add"],
	"bubbles": ["emitRate", "6", "emitShape", "rect 30,2", "lifetime", "2,3.5", "speed", "20,40", "direction", "270",
		"spread", "15", "size", "4,12", "color", "200,235,255", "opacity", "70,20"],
	"magic": ["emitRate", "40", "emitShape", "circle 10", "lifetime", "0.6,1.2", "speed", "15,40", "direction", "270",
		"spread", "360", "gravity", "0,-30", "size", "6,1", "color", "220,140,255,90,200,255", "opacity", "100,0", "spin", "-180,180",
		"particle", "star", "blend", "add"],
	"hit": ["emitRate", "600", "duration", "0.04", "deleteWhenDone", "true", "lifetime", "0.15,0.35", "speed", "120,240",
		"spread", "360", "drag", "0.9", "size", "5,1", "color", "255,255,255,255,200,60", "opacity", "100,0", "particle", "spark", "blend", "add"],
}

## The settings a preset sets (and those it leaves at their defaults), with their defaults, in the order they are read
const SETTINGS := [["emitRate", "20"], ["duration", "0"], ["cycle", "0"], ["warmUp", "0"], ["deleteWhenDone", "false"], ["emitShape", "point"], ["lifetime", "0.6,1.2"],
	["speed", "40,80"], ["direction", "270"], ["spread", "30"], ["gravity", "0,0"], ["drag", "0"], ["size", "8,2"],
	["color", "255,255,255"], ["opacity", "100,0"], ["spin", "0"], ["angle", "0,360"], ["particle", "circle"], ["tint", "false"],
	["blend", "normal"], ["space", "stage"], ["maxParticles", "2000"]]

## The emitter's property names (lower case)
const PROPERTIES := ["name", "id", "number", "loc", "location", "depth", "visible", "emitrate", "duration", "cycle", "warmup", "deletewhendone",
	"emitshape", "lifetime", "speed", "direction", "spread", "gravity", "drag", "size", "color", "colour", "opacity", "spin",
	"angle", "particle", "tint", "blend", "attachto", "offset", "space", "maxparticles", "seed", "emitting", "preset", "particlecount",
	"properties"]

## The settings kept as attributes, in the order written (OEmitter.ATTRIBUTE_NAMES)
const ATTRIBUTE_NAMES := ["loc", "depth", "emitRate", "duration", "cycle", "warmUp", "deleteWhenDone", "emitShape", "lifetime", "speed", "direction",
	"spread", "gravity", "drag", "size", "color", "opacity", "spin", "angle", "particle", "tint", "blend", "attachTo", "offset", "space",
	"maxParticles", "seed", "preset"]


func _ready() -> void:
	read_settings()


## The kept settings applied (once), as OEmitter.readXML: each quietly, a preset only its name
func read_settings() -> void:
	if _read:
		return
	_read = true
	for line in settings.split("\n"):
		var c := line.find(":")
		if c < 0:
			continue
		var k := line.substr(0, c).strip_edges().to_lower()
		var v := line.substr(c + 1).strip_edges()
		if k == "preset":
			preset = v
		elif k != "emitting":
			set_property(k, v)


# ---------------------------------------------------------------------------------------------- the settings as text

func _e(en: String, ja: String) -> String:
	return HZ._t(en, ja) if not Engine.is_editor_hint() else en


## least to most numbers apart by commas (ParticleCore.numbers): an Array, or why not
func _numbers(v: String, least: int, most: int, nm: String) -> Variant:
	var it: Array = [] if v == "" else Array(v.split(","))
	while not it.is_empty() and it[it.size() - 1] == "":
		it.pop_back()
	var want := str(least) if least == most else "%d-%d" % [least, most]
	var bad := _e("%s requires %s numbers", "%sには%sつの数値が必要です") % [nm, want]
	if it.size() < least or it.size() > most:
		return bad
	var out: Array = []
	for s in it:
		var t: String = s.strip_edges()
		if not t.is_valid_float():
			return bad
		var d := t.to_float()
		if is_nan(d) or is_inf(d):
			return _e("%s requires %s numbers", "%sには%sつの数値が必要です") % [nm, str(least)]
		out.append(d)
	return out


## one number or two ("a,b": a range, or a start and an end)
func _range(v: String, nm: String) -> Variant:
	var o = _numbers(v, 1, 2, nm)
	if o is String:
		return o
	return [o[0], o[0]] if o.size() == 1 else o


func _bool(v: String, nm: String) -> Variant:
	if v.to_lower() == "true":
		return true
	if v.to_lower() == "false":
		return false
	return _e("%s requires true or false", "%sにはtrueまたはfalseを指定してください") % nm


func _below_0(nm: String) -> String:
	return _e("%s cannot be below 0", "%s は 0 より小さくできません") % nm


## r,g,b (one colour) or r,g,b,r,g,b (the start and the end); "to", "->", "→" or a return may come between the two
func _colors(v: String) -> Variant:
	var t := v.replace("→", ",").replace("->", ",").replace("\n", ",").replace("\r", ",")
	var lower := t.to_lower()
	var b := ""
	var i := 0
	while i < t.length():
		if i + 2 < t.length() and lower.substr(i, 2) == "to" and i > 0 and _space(t[i - 1]) and _space(t[i + 2]):
			b += ","
			i += 2
			continue
		b += t[i]
		i += 1
	var it: Array = Array(b.split(","))
	while not it.is_empty() and it[it.size() - 1] == "":
		it.pop_back()
	var bad := _e("color is r,g,b or 2 to 8 colours r,g,b,r,g,b,… (start to end)", "color は r,g,b か 2〜8 色の r,g,b,r,g,b,…(始めから終わり)です")
	if it.size() % 3 != 0 or it.size() < 3 or it.size() > 3 * MOST_STOPS:
		return bad
	var c: Array = []
	for s in it:
		var n: String = s.strip_edges()
		if not n.is_valid_float():
			return bad
		c.append(clampi(int(floor(n.to_float() + 0.5)), 0, 255))
	var out: Array = []
	for j in range(0, c.size(), 3):
		out.append(c[j] << 16 | c[j + 1] << 8 | c[j + 2])
	return [out[0], out[0]] if out.size() == 1 else out


## The most values size, opacity or colour may go through in a particle's life (ParticleCore.MOST_STOPS)
const MOST_STOPS := 8
## warmUp: at most so many seconds, run in steps of 1/WARM_RATE (ParticleCore)
const MOST_WARM_UP := 60.0
const WARM_RATE := 60


## one number (all its life) or two to MOST_STOPS spread evenly over its life (ParticleCore.stops)
func _stops(v: String, nm: String) -> Variant:
	var o = _numbers(v, 1, MOST_STOPS, nm)
	if o is String:
		return o
	return [o[0], o[0]] if o.size() == 1 else o


## A value f (0 start … 1 end) of the way through stops spread evenly (ParticleCore.at)
static func stop_at(a: float, middle: Array, b: float, f: float) -> float:
	var n := middle.size() + 1
	if n == 1:
		return a + (b - a) * f
	var u := clampf(f, 0.0, 1.0) * n
	var i := mini(n - 1, int(u))
	var x: float = a if i == 0 else middle[i - 1]
	var y: float = b if i == n - 1 else middle[i]
	return x + (y - x) * (u - i)


## A colour f of the way through colour stops spread evenly (ParticleCore.colorAt): 0xRRGGBB
static func color_at(a: int, middle: Array, b: int, f: float) -> int:
	var n := middle.size() + 1
	var u := clampf(f, 0.0, 1.0) * n
	var i := mini(n - 1, int(u))
	var x: int = a if i == 0 else middle[i - 1]
	var y: int = b if i == n - 1 else middle[i]
	var t := u - i
	var r := int(round(((x >> 16) & 255) + (((y >> 16) & 255) - ((x >> 16) & 255)) * t))
	var g := int(round(((x >> 8) & 255) + (((y >> 8) & 255) - ((x >> 8) & 255)) * t))
	var bl := int(round((x & 255) + ((y & 255) - (x & 255)) * t))
	return r << 16 | g << 8 | bl


static func _stops_text(a: float, middle: Array, b: float) -> String:
	if middle.is_empty():
		return _range_text(a, b)
	var s := _num(a)
	for m in middle:
		s += "," + _num(m)
	return s + "," + _num(b)


static func _space(ch: String) -> bool:
	return ch in [" ", "\t", "\n", "\r", "\f", "\v"]


static func rgb(c: int) -> String:
	return "%d,%d,%d" % [(c >> 16) & 255, (c >> 8) & 255, c & 255]


static func _num(v: float) -> String:
	return HZSprite.num(v)


static func _range_text(a: float, b: float) -> String:
	return _num(a) if a == b else _num(a) + "," + _num(b)


# ---------------------------------------------------------------------------------------------- properties

## A property as text (OEmitter.property); null: not one of an emitter's
func property(p: String) -> Variant:
	match p:
		"name", "short name":
			return hz_name
		"id":
			return str(hz_id)
		"number":
			var o := get_parent()
			if o == null:
				return "0"
			var n := 0
			for k in o.get_children():
				if k is HZEmitter2D and not k.dead:
					n += 1
					if k == self:
						return str(n)
			return "0"
		"loc", "location":
			return _num(x) + "," + _num(y)
		"depth":
			return _num(depth)
		"visible":
			return "true" if visible else "false"
		"emitrate":
			return _num(emit_rate)
		"duration":
			return _num(duration)
		"cycle":
			return _num(cycle)
		"warmup":
			return _num(warm_up)
		"deletewhendone":
			return "true" if delete_when_done else "false"
		"emitshape":
			match shape:
				"circle":
					return "circle " + _num(shape_a)
				"rect":
					return "rect " + _num(shape_a) + "," + _num(shape_b)
				"line":
					return "line " + _num(shape_a) + "," + _num(shape_b) + "," + _num(shape_c) + "," + _num(shape_d)
			return "point"
		"lifetime":
			return _range_text(life_min, life_max)
		"speed":
			return _range_text(speed_min, speed_max)
		"direction":
			return _num(direction)
		"spread":
			return _num(spread)
		"gravity":
			return _num(gravity_x) + "," + _num(gravity_y)
		"drag":
			return _num(drag)
		"size":
			return _stops_text(size_start, size_middle, size_end)
		"color", "colour":
			if color_middle.is_empty():
				return rgb(color_start) if color_start == color_end else rgb(color_start) + "," + rgb(color_end)
			var cs := rgb(color_start)
			for c in color_middle:
				cs += "," + rgb(c)
			return cs + "," + rgb(color_end)
		"opacity":
			return _stops_text(opacity_start, opacity_middle, opacity_end)
		"spin":
			return _range_text(spin_min, spin_max)
		"angle":
			return _range_text(angle_min, angle_max)
		"tint":
			return "true" if tint else "false"
		"particle":
			return particle
		"blend":
			return blend
		"attachto":
			return attach_to
		"offset":
			return _num(offset_x) + "," + _num(offset_y)
		"space":
			return space
		"maxparticles":
			return str(max_particles)
		"seed":
			return str(seed_value)
		"emitting":
			return "true" if emitting else "false"
		"preset":
			return preset
		"particlecount":
			return str(count)
		"properties":
			var lines: Array = []
			for a in ATTRIBUTE_NAMES:
				lines.append(a + ": " + str(property(a.to_lower())))
			return "\n".join(lines)
	return null


## Sets a property from text (OEmitter.setProperty): "" when set, why not, or null when it is no property of an emitter
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"name":
			hz_name = v
		"loc", "location":
			var o = _numbers(v, 2, 2, "loc")
			if o is String:
				return o
			x = o[0]
			y = o[1]
		"depth":
			var o = _numbers(v, 1, 1, "depth")
			if o is String:
				return o
			depth = o[0]
		"visible":
			visible = v.to_lower() == "true"
		"emitrate":
			var o = _numbers(v, 1, 1, "emitRate")
			if o is String:
				return o
			if o[0] < 0:
				return _below_0("emitRate")
			emit_rate = o[0]
		"duration":
			var o = _numbers(v, 1, 1, "duration")
			if o is String:
				return o
			if o[0] < 0:
				return _below_0("duration")
			duration = o[0]
		"cycle":
			var o = _numbers(v, 1, 1, "cycle")
			if o is String:
				return o
			if o[0] < 0:
				return _below_0("cycle")
			cycle = o[0]
		"warmup":
			var o = _numbers(v, 1, 1, "warmUp")
			if o is String:
				return o
			if not (o[0] >= 0 and o[0] <= MOST_WARM_UP):
				return _e("%s is 0 to %s seconds", "%s は 0〜%s 秒です") % ["warmUp", "60"]
			warm_up = o[0]
		"deletewhendone":
			var o = _bool(v, "deleteWhenDone")
			if o is String:
				return o
			delete_when_done = o
		"emitshape":
			var why := _set_shape(v)
			if why != "":
				return why
		"lifetime":
			var r = _range(v, "lifetime")
			if r is String:
				return r
			if r[0] <= 0 or r[1] <= 0:
				return _e("%s must be above 0", "%s は 0 より大きくしてください") % "lifetime"
			life_min = r[0]
			life_max = r[1]
		"speed":
			var r = _range(v, "speed")
			if r is String:
				return r
			speed_min = r[0]
			speed_max = r[1]
		"direction":
			var o = _numbers(v, 1, 1, "direction")
			if o is String:
				return o
			direction = o[0]
		"spread":
			var o = _numbers(v, 1, 1, "spread")
			if o is String:
				return o
			spread = clampf(o[0], 0, 360)
		"gravity":
			var o = _numbers(v, 2, 2, "gravity")
			if o is String:
				return o
			gravity_x = o[0]
			gravity_y = o[1]
		"drag":
			var o = _numbers(v, 1, 1, "drag")
			if o is String:
				return o
			drag = clampf(o[0], 0, 1)
		"size":
			var r = _stops(v, "size")
			if r is String:
				return r
			for d in r:
				if d < 0:
					return _below_0("size")
			size_start = r[0]
			size_end = r[r.size() - 1]
			size_middle = r.slice(1, r.size() - 1)
		"color", "colour":
			var c = _colors(v)
			if c is String:
				return c
			color_start = c[0]
			color_end = c[c.size() - 1]
			color_middle = c.slice(1, c.size() - 1)
		"opacity":
			var r = _stops(v, "opacity")
			if r is String:
				return r
			for i in r.size():
				r[i] = clampf(r[i], 0, 100)
			opacity_start = r[0]
			opacity_end = r[r.size() - 1]
			opacity_middle = r.slice(1, r.size() - 1)
		"spin":
			var r = _range(v, "spin")
			if r is String:
				return r
			spin_min = r[0]
			spin_max = r[1]
		"angle":
			var r = _range(v, "angle")
			if r is String:
				return r
			angle_min = r[0]
			angle_max = r[1]
		"tint":
			var t = _bool(v, "tint")
			if t is String:
				return t
			tint = t
		"particle":
			var l := v.to_lower()
			particle = "circle" if v == "" else (l if l in ["circle", "square", "spark", "star"] else v)
		"blend":
			var b := v.to_lower()
			if b == "":
				b = "normal"
			if b != "normal" and b != "add":
				return _e("blend is normal or add", "blend は normal か add です")
			blend = b
		"attachto":
			attach_to = v
		"offset":
			var o = _numbers(v, 2, 2, "offset")
			if o is String:
				return o
			offset_x = o[0]
			offset_y = o[1]
		"space":
			var s := v.to_lower()
			if s != "stage" and s != "local":
				return _e("space is stage or local", "space は stage か local です")
			space = s
		"maxparticles":
			var o = _numbers(v, 1, 1, "maxParticles")
			if o is String:
				return o
			max_particles = int(clampf(o[0], 1, CARD_MAX))
		"seed":
			var o = _numbers(v, 1, 1, "seed")
			if o is String:
				return o
			seed_value = int(o[0])
		"emitting":
			var o = _bool(v, "emitting")
			if o is String:
				return o
			if o:
				start()
			else:
				stop()
		"preset":
			if v == "":
				preset = ""
			else:
				return apply_preset(v)
		"properties":
			for line in v.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
				if line.strip_edges() == "":
					continue
				var c := line.find(":")
				if c < 0:
					return _e("properties are lines of name: value", "properties は「名前: 値」の行です")
				var k := line.substr(0, c).strip_edges().to_lower()
				if k == "properties" or not PROPERTIES.has(k) or k in ["id", "number", "particlecount"]:
					return _e("Can't set the %s of a %s" % [k, "emitter2D"], "emitter2D の %s は変えられません" % k)
				var why = set_property(k, line.substr(c + 1).strip_edges())
				if why is String and why != "":
					return why
		_:
			return null
	steps += 1
	return ""


func _set_shape(v: String) -> String:
	var t := v.strip_edges()
	var sp := t.find(" ")
	var tab := t.find("\t")
	if sp < 0 or (tab >= 0 and tab < sp):
		sp = tab
	var kind := (t if sp < 0 else t.substr(0, sp)).to_lower()
	var rest := "" if sp < 0 else t.substr(sp + 1).strip_edges()
	match kind:
		"", "point":
			shape = "point"
			shape_a = 0
			shape_b = 0
			shape_c = 0
			shape_d = 0
			return ""
		"circle":
			var o = _numbers(rest, 1, 1, "emitShape")
			if o is String:
				return o
			shape = "circle"
			shape_a = absf(o[0])
			return ""
		"rect", "rectangle":
			var o = _numbers(rest, 2, 2, "emitShape")
			if o is String:
				return o
			shape = "rect"
			shape_a = absf(o[0])
			shape_b = absf(o[1])
			return ""
		"line":
			var o = _numbers(rest, 4, 4, "emitShape")
			if o is String:
				return o
			shape = "line"
			shape_a = o[0]
			shape_b = o[1]
			shape_c = o[2]
			shape_d = o[3]
			return ""
	return _e("emitShape is point, circle r, rect w,h or line x1,y1,x2,y2", "emitShape は point・circle r・rect w,h・line x1,y1,x2,y2 のどれかです")


## Sets a preset: every setting back to its default, then the preset's; "" or why not
func apply_preset(nm: String) -> String:
	var key := nm.strip_edges().to_lower()
	if not PRESETS.has(key):
		return _e("No such preset: %s", "そのようなプリセットはありません: %s") % nm
	for s in SETTINGS:
		set_property(str(s[0]).to_lower(), s[1])
	var p: Array = PRESETS[key]
	for i in range(0, p.size(), 2):
		set_property(str(p[i]).to_lower(), p[i + 1])
	preset = key
	return ""


# ---------------------------------------------------------------------------------------------- the particles (Emitters)

## A visit of the card begins: no particles, its time and random numbers from the start
func reset() -> void:
	count = 0
	owed = 0.0
	elapsed = 0.0
	started = false
	finished = false
	emitted_any = false
	random = _seed_state(seed_value if seed_value != 0 else hz_id)
	steps += 1


func start() -> void:
	emitting = true
	finished = false
	elapsed = 0.0
	owed = 0.0


func stop() -> void:
	emitting = false


## Whether it has particles or sends them out now
func busy() -> bool:
	return count > 0 or (visible and emitting and emit_rate > 0 and not finished)


static func _seed_state(s: int) -> int:
	return s * GOLDEN + _SEED_ADD


## A random number 0 ≤ r < 1 from its own sequence (SplitMix64: the same bits as HyperZebra's)
func rnd() -> float:
	random += GOLDEN
	var z := random
	z = (z ^ ((z >> 30) & 0x3FFFFFFFF)) * _MIX1
	z = (z ^ ((z >> 27) & 0x1FFFFFFFFF)) * _MIX2
	z = z ^ ((z >> 31) & 0x1FFFFFFFF)
	return float((z >> 11) & 0x1FFFFFFFFFFFFF) * 1.1102230246251565e-16


func _between(a: float, b: float) -> float:
	return a if a == b else a + (b - a) * rnd()


## It begins (a card's visit, made): its random numbers from the start; warmUp: run that long already (Emitters.begin)
func _begin(room: int) -> void:
	started = true
	random = _seed_state(seed_value if seed_value != 0 else hz_id)
	var n := int(round(minf(warm_up, MOST_WARM_UP) * WARM_RATE))
	for i in n:
		room = _tick(1.0 / WARM_RATE, room)


## The seconds it sends out in its first t seconds with a cycle: its duration (0: all) in each (ParticleCore.sendingTime)
static func sending_time(t: float, dur: float, cyc: float) -> float:
	var on := minf(dur, cyc) if dur > 0 else cyc
	var k := floorf(t / cyc)
	return k * on + minf(t - k * cyc, on)


## emit n [at x,y]: n at once (fewer at its maxParticles or the room left on the card); how many came out
func emit(n: int, at: Variant, room: int) -> int:
	if not started:
		var had := count
		_begin(room)
		room -= count - had
	n = maxi(0, mini(n, mini(max_particles - count, room)))
	for i in n:
		_add(at, 0.0)
	if n > 0:
		emitted_any = true
		steps += 1
	return n


## One particle out: where the emit shape gives, at the speed, direction and spread; moved on for ahead seconds
func _add(at: Variant, ahead: float) -> void:
	if parts.size() < (count + 1) * STRIDE:
		parts.resize(maxi(64 * STRIDE, mini(max_particles, maxi(count * 2, 64)) * STRIDE))
	var ox := 0.0
	var oy := 0.0
	match shape:
		"circle":
			var r := shape_a * sqrt(rnd())
			var a := rnd() * PI * 2
			ox = r * cos(a)
			oy = r * sin(a)
		"rect":
			ox = (rnd() - 0.5) * shape_a
			oy = (rnd() - 0.5) * shape_b
		"line":
			var u := rnd()
			ox = shape_a + (shape_c - shape_a) * u
			oy = shape_b + (shape_d - shape_b) * u
	var bx: float = at[0] if at != null else x
	var by: float = at[1] if at != null else y
	var local := space == "local"
	var px := (bx - x if local else bx) + ox
	var py := (by - y if local else by) + oy
	var ang := deg_to_rad(direction + (rnd() - 0.5) * spread)
	var sp := _between(speed_min, speed_max)
	var vx := sp * cos(ang)
	var vy := sp * sin(ang)
	var life := _between(life_min, life_max)
	var spin := _between(spin_min, spin_max)
	var turn := 0.0 if particle == "circle" or particle == "spark" else _between(angle_min, angle_max)
	var k := count * STRIDE
	parts[k] = px + vx * ahead
	parts[k + 1] = py + vy * ahead
	parts[k + 2] = vx
	parts[k + 3] = vy
	parts[k + 4] = ahead
	parts[k + 5] = life
	parts[k + 6] = turn + spin * ahead
	parts[k + 7] = spin
	count += 1


## A game step of dt seconds (Emitters.stepOne): the particles move, new ones come out; the room left on the card after it.
## The sprite it is attached to is found by the caller (attach: [x, y] or null)
func step(dt: float, room: int, attach: Variant) -> int:
	if attach != null:
		x = attach[0] + offset_x
		y = attach[1] + offset_y
	if not started:
		var had := count
		_begin(room)
		room -= count - had
	var before := count
	room = _tick(dt, room)
	if count > 0 or before > 0:
		steps += 1
	return room


## dt seconds of its particles: they move, new ones come out (in its duration or each cycle's); the room left (Emitters.tick)
func _tick(dt: float, room: int) -> int:
	var before := count
	_move(dt)
	room += before - count
	if emitting and not finished and visible:
		var t := dt
		if cycle > 0:
			t = maxf(0.0, sending_time(elapsed + dt, duration, cycle) - sending_time(elapsed, duration, cycle))
		elif duration > 0:
			t = maxf(0.0, minf(dt, duration - elapsed))
		owed += emit_rate * t
		var n := int(owed + 1e-9) # (a burst of n: n, not n - 1 from rounding)
		owed -= n
		elapsed += dt
		if cycle <= 0 and duration > 0 and elapsed >= duration:
			finished = true
		n = maxi(0, mini(n, mini(max_particles - count, room)))
		# (spread over the step: each one as if it came out at its own moment in it)
		for i in n:
			_add(null, dt * (n - i - 0.5) / n * rnd())
		if n > 0:
			emitted_any = true
		room -= n
	return room


## Whether it is done and goes (deleteWhenDone): a spawned one is deleted, a kept one stops
func done() -> bool:
	return delete_when_done and count == 0 and emitted_any and (finished or not emitting or emit_rate <= 0)


## The particles grow older (the ones past their life go), slowed by the drag, pulled by the gravity, moved and turned
func _move(dt: float) -> void:
	var p := parts
	var w := 0
	var keep := 1.0 if drag <= 0 else pow(1 - minf(0.999999, drag), dt)
	var gx := _f32(gravity_x * dt)
	var gy := _f32(gravity_y * dt)
	var fdt := _f32(dt)
	for i in count:
		var k := i * STRIDE
		# (float32 as HyperZebra's arrays: a sum of two of them rounded once comes out the same)
		var age := _f32(p[k + 4] + fdt)
		if age >= p[k + 5]:
			continue
		var vx := _f32(_f32(p[k + 2] * keep) + gx)
		var vy := _f32(_f32(p[k + 3] * keep) + gy)
		var o := w * STRIDE
		p[o] = p[k] + _f32(vx * fdt)
		p[o + 1] = p[k + 1] + _f32(vy * fdt)
		p[o + 2] = vx
		p[o + 3] = vy
		p[o + 4] = age
		p[o + 5] = p[k + 5]
		p[o + 6] = p[k + 6] + _f32(p[k + 7] * fdt)
		p[o + 7] = p[k + 7]
		w += 1
	parts = p
	count = w


static var _one := PackedFloat32Array([0.0])


## A number as a float32 (Java's (float))
static func _f32(v: float) -> float:
	_one[0] = v
	return _one[0]


## Whether its particle is a picture (not one of the drawn shapes)
func is_picture() -> bool:
	return not (particle in ["circle", "square", "spark", "star"])
