@tool
class_name HZParticles3D
extends RefCounted
## The particles of an emitter3D node (HyperZebra's Emitter3D, Emitters3D and Particles3D: PARTICLE-3D-SPEC-ja.md §3-§7):
## its settings (the 2D emitter's names with x,y,z in metres), its presets and groups, and the particles it has now, moved at
## 60 steps a second of HZWorld3D's clock with random numbers from its seed (SplitMix64, HyperZebra's bits). They are drawn
## as HyperZebra draws them: a square of its size round its place turned toward the eye with the world's up as its up (or
## along its velocity, flat, upright), its colour times its picture's cell (the atlas of shapes, or a texture cut into
## cells), faded near the eye, fogged, graded, blended over or added; never writing depth. Godot draws one MultiMesh an
## emitter; the corners are made in its shader for each camera.
## Not yet: collide physics (the particles meet the ground, not the 3D physics' bodies), tone down flashy effects.

const STRIDE := 14
const CARD_MAX := 50000
const MAX_PREWARM := 10.0
const DT := 1.0 / 60
const MAX_CATCH_UP := 4
const MAX_SPLASHES := 64
const SHAPES := ["circle", "square", "spark", "star", "puff", "ring", "flare"]
const CELL := 64
const COLS := 4
const ROWS := 2

const SETTINGS := ["emitRate", "duration", "deleteWhenDone", "emitShape", "lifetime", "speed", "direction", "spread", "gravity", "drag",
	"wind", "turbulence", "size", "color", "opacity", "spin", "particle", "particleFrames", "particleFrameRandom", "facing", "stretch",
	"blend", "lit", "space", "maxParticles", "nearFade", "prewarm", "collide", "collideBounce", "collideLife", "subEmitter", "subEmitCount"]
const ATTRIBUTE_NAMES := ["emitRate", "duration", "deleteWhenDone", "emitShape", "lifetime", "speed", "direction", "spread", "gravity",
	"drag", "wind", "turbulence", "size", "color", "opacity", "spin", "particle", "particleFrames", "particleFrameRandom", "facing", "stretch",
	"blend", "lit", "space", "maxParticles", "seed", "nearFade", "prewarm", "collide", "collideBounce", "collideLife", "subEmitter",
	"subEmitCount", "preset"]
## The names (lower case) of an emitter's own properties (besides a node's)
const PROPERTIES := ["emitrate", "duration", "deletewhendone", "emitshape", "lifetime", "speed", "direction", "spread", "gravity", "drag",
	"wind", "turbulence", "size", "color", "colour", "opacity", "spin", "particle", "particleframes", "particleframerandom", "facing",
	"stretch", "blend", "lit", "space", "maxparticles", "seed", "nearfade", "prewarm", "collide", "collidebounce", "collidelife",
	"subemitter", "subemitcount", "emitting", "preset", "particlecount", "properties"]

const PRESETS := {
	"fire": ["emitRate", "60", "emitShape", "disc 0.12", "lifetime", "0.4,0.9", "speed", "0.4,0.9", "spread", "15",
		"gravity", "0,0.6,0", "size", "0.35,0.08", "color", "255,210,90,230,40,0", "opacity", "90,0", "blend", "add"],
	"smoke": ["emitRate", "18", "emitShape", "sphere 0.1", "lifetime", "1.5,2.5", "speed", "0.2,0.5", "spread", "20",
		"gravity", "0.05,0.15,0", "drag", "0.3", "size", "0.3,1.2", "color", "120,120,120,170,170,170", "opacity", "45,0", "spin", "-20,20", "particle", "puff"],
	"explosion": ["emitRate", "4000", "duration", "0.06", "deleteWhenDone", "true", "emitShape", "sphere 0.1", "lifetime", "0.3,0.8",
		"speed", "2,7", "direction", "outward", "spread", "20", "drag", "0.85", "size", "0.4,0.08", "color", "255,240,160,230,60,0", "opacity", "100,0", "blend", "add"],
	"sparkle": ["emitRate", "14", "emitShape", "sphere 0.4", "lifetime", "0.4,0.9", "speed", "0.05,0.2", "spread", "180",
		"size", "0.12,0", "color", "255,255,200", "opacity", "100,0", "spin", "90,180", "particle", "star", "blend", "add"],
	"rain": ["emitRate", "300", "emitShape", "box 20,0.2,20", "lifetime", "1.2,1.4", "speed", "9,11", "direction", "0,-1,0",
		"spread", "2", "size", "0.04,0.04", "color", "160,190,255", "opacity", "70,50", "particle", "spark", "facing", "velocity", "stretch", "0.6"],
	"snow": ["emitRate", "120", "emitShape", "box 20,0.2,20", "lifetime", "8,10", "speed", "0.6,1.2", "direction", "0,-1,0",
		"spread", "25", "size", "0.06,0.05", "color", "255,255,255", "opacity", "90,70"],
	"dust": ["emitRate", "25", "emitShape", "disc 0.2", "lifetime", "0.5,0.9", "speed", "0.2,0.6", "spread", "70",
		"gravity", "0,-1.5,0", "drag", "0.5", "size", "0.08,0.2", "color", "190,170,140", "opacity", "60,0", "particle", "puff"],
	"confetti": ["emitRate", "3000", "duration", "0.1", "deleteWhenDone", "true", "lifetime", "2,3", "speed", "3,6",
		"spread", "35", "gravity", "0,-4,0", "drag", "0.6", "size", "0.08,0.08", "color", "255,80,120,80,170,255", "opacity", "100,100",
		"spin", "-360,360", "particle", "square"],
	"trail": ["emitRate", "50", "lifetime", "0.3,0.5", "speed", "0,0.1", "spread", "180", "size", "0.15,0",
		"color", "120,200,255,60,90,255", "opacity", "70,0", "blend", "add"],
	"bubbles": ["emitRate", "6", "emitShape", "box 0.4,0.02,0.4", "lifetime", "2,3.5", "speed", "0.2,0.4", "spread", "10",
		"size", "0.04,0.12", "color", "200,235,255", "opacity", "70,20", "particle", "ring"],
	"magic": ["emitRate", "40", "emitShape", "sphere 0.15", "lifetime", "0.6,1.2", "speed", "0.15,0.4", "spread", "180",
		"gravity", "0,0.3,0", "size", "0.1,0.02", "color", "220,140,255,90,200,255", "opacity", "100,0", "spin", "-180,180", "particle", "star", "blend", "add"],
	"hit": ["emitRate", "3000", "duration", "0.04", "deleteWhenDone", "true", "lifetime", "0.15,0.35", "speed", "2,4",
		"spread", "180", "drag", "0.9", "size", "0.08,0.02", "color", "255,255,255,255,200,60", "opacity", "100,0", "particle", "spark",
		"facing", "velocity", "stretch", "0.08", "blend", "add"],
	"fountain": ["emitRate", "150", "emitShape", "disc 0.05", "lifetime", "1.2,1.6", "speed", "4,5", "spread", "8",
		"gravity", "0,-9.81,0", "size", "0.06,0.03", "color", "200,225,255", "opacity", "80,30"],
	"waterfall": ["emitRate", "250", "emitShape", "line -1,0,0,1,0,0", "direction", "0,0,1", "lifetime", "1.5,2",
		"speed", "0.5,0.8", "spread", "5", "gravity", "0,-9.81,0", "size", "0.12,0.3", "color", "220,235,255", "opacity", "60,0", "particle", "puff", "prewarm", "2"],
	"campfire": ["emitRate", "0"],
	"fireflies": ["emitRate", "3", "emitShape", "box 4,1.5,4", "lifetime", "4,7", "speed", "0,0.1", "spread", "180", "drag", "0.5",
		"turbulence", "0.8,0.7", "size", "0.05,0.05", "color", "220,255,120", "opacity", "90,0", "blend", "add", "prewarm", "5"],
	"jet": ["emitRate", "200", "emitShape", "disc 0.05", "direction", "0,-1,0", "lifetime", "0.15,0.3", "speed", "6,8", "spread", "4",
		"size", "0.15,0.35", "color", "255,240,200,80,120,255", "opacity", "90,0", "blend", "add", "space", "local"],
	"portal": ["emitRate", "0"],
	"leaves": ["emitRate", "4", "emitShape", "box 6,0.5,6", "direction", "0,-1,0", "lifetime", "6,8", "speed", "0.3,0.6",
		"spread", "30", "gravity", "0,-0.6,0", "drag", "0.6", "wind", "0.6,0,0.2", "turbulence", "1,0.8", "size", "0.12,0.12",
		"color", "200,120,40,150,90,30", "opacity", "100,100", "spin", "-120,120", "particle", "square", "lit", "true", "prewarm", "4"],
	"splash": ["emitRate", "0"]}

## Presets made of several emitters (§3.5): name, position in it, then its settings
const GROUPS := {
	"campfire": [
		["Flames", "0,0,0", "emitRate", "50", "emitShape", "disc 0.15", "lifetime", "0.4,0.8", "speed", "0.5,1", "spread", "10", "gravity", "0,0.8,0",
			"size", "0.4,0.1", "color", "255,200,80,230,50,0", "opacity", "90,0", "particle", "puff", "blend", "add"],
		["Smoke", "0,0.6,0", "emitRate", "10", "emitShape", "sphere 0.1", "lifetime", "2,3", "speed", "0.3,0.6", "spread", "15", "gravity", "0,0.2,0",
			"drag", "0.3", "turbulence", "0.4,0.6", "size", "0.3,1.4", "color", "90,90,90,150,150,150", "opacity", "40,0", "spin", "-20,20", "particle", "puff", "lit", "true"],
		["Embers", "0,0.1,0", "emitRate", "12", "emitShape", "disc 0.2", "lifetime", "1,2", "speed", "0.8,1.6", "spread", "25", "gravity", "0,0.3,0",
			"turbulence", "1.5,1.2", "size", "0.03,0.01", "color", "255,190,90,255,80,20", "opacity", "100,0", "blend", "add"]],
	"portal": [
		["Rings", "0,0.02,0", "emitRate", "2", "lifetime", "1.5", "speed", "0", "size", "0.5,2.5", "color", "140,120,255", "opacity", "80,0",
			"particle", "ring", "facing", "flat", "blend", "add"],
		["Sparks", "0,0.05,0", "emitRate", "40", "emitShape", "ring 1", "lifetime", "0.8,1.4", "speed", "0.3,0.8", "spread", "20", "gravity", "0,0.5,0",
			"size", "0.08,0", "color", "200,160,255,90,200,255", "opacity", "100,0", "spin", "-180,180", "particle", "star", "blend", "add"]],
	"splash": [
		["Drops", "0,4,0", "emitRate", "120", "emitShape", "box 6,0.2,6", "lifetime", "1,1.2", "speed", "8,9", "direction", "0,-1,0", "spread", "2",
			"gravity", "0,-9.81,0", "size", "0.03,0.03", "color", "170,200,255", "opacity", "70,60", "particle", "spark", "facing", "velocity", "stretch", "0.5",
			"collide", "ground 0", "collideLife", "0", "subEmitter", "Splashes", "subEmitCount", "2,4"],
		["Splashes", "0,0,0", "emitRate", "0", "lifetime", "0.3,0.5", "speed", "0.8,1.8", "spread", "45", "gravity", "0,-9.81,0", "size", "0.04,0.01",
			"color", "200,220,255", "opacity", "80,0", "collide", "ground 0", "collideBounce", "0.2", "maxParticles", "2000"]]}

var node: HZNode3D

# ---- settings (§3.2)
var emit_rate := 20.0
var duration := 0.0
var delete_when_done := false
var shape := "point"
var shape_args := [0.0, 0.0, 0.0, 0.0, 0.0, 0.0]
var life_min := 0.6
var life_max := 1.2
var speed_min := 0.5
var speed_max := 1.0
var direction := Vector3(0, 1, 0)
var outward := false
var spread := 20.0
var gravity := Vector3.ZERO
var scene_gravity := false
var drag := 0.0
var wind = null
var turb_strength := 0.0
var turb_scale := 1.0
var size_start := 0.1
var size_end := 0.02
var color_start := 0xFFFFFF
var color_end := 0xFFFFFF
var opacity_start := 100.0
var opacity_end := 0.0
var spin_min := 0.0
var spin_max := 0.0
var particle := "circle"
var frame_cols := 1
var frame_rows := 1
var frame_rate := 0.0
var frame_random := false
var facing := "camera"
var lit := false
var stretch := 0.05
var blend := "normal"
var space := "world"
var max_particles := 4000
var seed := 0
var near_fade_from := 0.15
var near_fade_to := 0.4
var prewarm := 0.0
var collide := "none"
var collide_y := 0.0
var collide_bounce := 0.3
var collide_life := 1.0
var sub_emitter := ""
var sub_min := 1
var sub_max := 1
var emitting := true
var preset := ""

# ---- the particles (a playing state: not kept)
var parts := PackedFloat32Array()
var count := 0
var owed := 0.0
var elapsed := 0.0
var clock := 0.0
var random := 0
var has_random := false
var started := false
var finished := false
var emitted_any := false
var told_done := false
var steps := 0
var splashes: Array = []
## a setting read from the stack or a preset's: no change of the node
var quiet := false
## the done message went: a spawned one goes at the next poll
var _gone := false

var _mmi: MultiMeshInstance3D = null
var _mat: ShaderMaterial = null


func _init(n: HZNode3D) -> void:
	node = n


func changed() -> void:
	if not quiet and node != null:
		node.changed()


static func _e(en: String, ja: String) -> String:
	return HZ._t(en, ja) if not Engine.is_editor_hint() else en


## The kept settings (Emitter3D.readXML): each quietly; a preset only its name
func read_attributes(a: Dictionary) -> void:
	var was := quiet
	quiet = true
	for k in ATTRIBUTE_NAMES:
		if not a.has(k):
			continue
		var v := str(a[k])
		if k == "preset":
			preset = v.strip_edges()
		else:
			set_property(k.to_lower(), v)
	quiet = was
	emitting = str(a.get("emitting", "")) != "false"


# ---------------------------------------------------------------------------------------------- the settings as text

static func num(v: float) -> String:
	return HZNode3D.num(v)


static func _range_text(a: float, b: float) -> String:
	return num(a) if a == b else num(a) + "," + num(b)


static func rgb(c: int) -> String:
	return "%d,%d,%d" % [(c >> 16) & 255, (c >> 8) & 255, c & 255]


static func _numbers(v: String, least: int, most: int, nm: String) -> Variant:
	var it: Array = [] if v == "" else Array(v.split(","))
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


static func _range(v: String, nm: String) -> Variant:
	var o = _numbers(v, 1, 2, nm)
	if o is String:
		return o
	return [o[0], o[0]] if o.size() == 1 else o


static func _bool(v: String, nm: String) -> Variant:
	if v.to_lower() == "true":
		return true
	if v.to_lower() == "false":
		return false
	return _e("%s requires true or false", "%sにはtrueまたはfalseを指定してください") % nm


static func _below_0(nm: String) -> String:
	return _e("%s cannot be below 0", "%s は 0 より小さくできません") % nm


static func _space(ch: String) -> bool:
	return ch in [" ", "\t", "\n", "\r", "\f", "\v"]


## r,g,b or r,g,b,r,g,b (ParticleCore.colors): [start, end] or why not
static func _colors(v: String) -> Variant:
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
	var bad := _e("color is r,g,b or r,g,b,r,g,b (start and end)", "color は r,g,b か r,g,b,r,g,b(始めと終わり)です")
	if it.size() != 3 and it.size() != 6:
		return bad
	var c: Array = []
	for s in it:
		var n: String = s.strip_edges()
		if not n.is_valid_float():
			return bad
		c.append(clampi(int(floor(n.to_float() + 0.5)), 0, 255))
	var a: int = c[0] << 16 | c[1] << 8 | c[2]
	var e: int = (c[3] << 16 | c[4] << 8 | c[5]) if it.size() == 6 else a
	return [a, e]


static func _vnums(v: Vector3) -> String:
	return num(v.x) + "," + num(v.y) + "," + num(v.z)


func _shape_text() -> String:
	var a := shape_args
	match shape:
		"sphere", "shell", "disc", "ring":
			return shape + " " + num(a[0])
		"box":
			return "box " + num(a[0]) + "," + num(a[1]) + "," + num(a[2])
		"cone":
			return "cone " + num(a[0]) + "," + num(a[1])
		"line":
			return "line " + num(a[0]) + "," + num(a[1]) + "," + num(a[2]) + "," + num(a[3]) + "," + num(a[4]) + "," + num(a[5])
	return "point"


## A property as text (Emitter3D.property); null: not one of an emitter's
func property(p: String) -> Variant:
	match p:
		"emitrate":
			return num(emit_rate)
		"duration":
			return num(duration)
		"deletewhendone":
			return str(delete_when_done)
		"emitshape":
			return _shape_text()
		"lifetime":
			return _range_text(life_min, life_max)
		"speed":
			return _range_text(speed_min, speed_max)
		"direction":
			return "outward" if outward else _vnums(direction)
		"spread":
			return num(spread)
		"gravity":
			return "scene" if scene_gravity else _vnums(gravity)
		"drag":
			return num(drag)
		"wind":
			return "" if wind == null else _vnums(wind)
		"turbulence":
			return "0" if turb_strength == 0 else num(turb_strength) + "," + num(turb_scale)
		"size":
			return _range_text(size_start, size_end)
		"color", "colour":
			return rgb(color_start) if color_start == color_end else rgb(color_start) + "," + rgb(color_end)
		"opacity":
			return _range_text(opacity_start, opacity_end)
		"spin":
			return _range_text(spin_min, spin_max)
		"particle":
			return particle
		"particleframes":
			return "1,1" if frame_cols * frame_rows <= 1 and frame_rate == 0 else str(frame_cols) + "," + str(frame_rows) + ("," + num(frame_rate) if frame_rate > 0 else "")
		"particleframerandom":
			return str(frame_random)
		"facing":
			return facing
		"stretch":
			return num(stretch)
		"blend":
			return blend
		"lit":
			return str(lit)
		"space":
			return space
		"maxparticles":
			return str(max_particles)
		"seed":
			return str(seed)
		"nearfade":
			return _range_text(near_fade_from, near_fade_to)
		"prewarm":
			return num(prewarm)
		"collide":
			return "ground " + num(collide_y) if collide == "ground" else collide
		"collidebounce":
			return num(collide_bounce)
		"collidelife":
			return num(collide_life)
		"subemitter":
			return sub_emitter
		"subemitcount":
			return _range_text(sub_min, sub_max)
		"emitting":
			return str(emitting)
		"preset":
			return preset
		"particlecount":
			return str(count)
		"properties":
			var out := PackedStringArray()
			for a in ATTRIBUTE_NAMES:
				out.append(a + ": " + str(property(a.to_lower())))
			return "\n".join(out)
	return null


## Sets a property (Emitter3D.setProperty): "" when done, null when it is not one of an emitter's, else the error's text
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"emitrate", "duration", "stretch", "collidelife":
			var o = _numbers(v, 1, 1, {"emitrate": "emitRate", "duration": "duration", "stretch": "stretch", "collidelife": "collideLife"}[p])
			if o is String:
				return o
			if o[0] < 0:
				return _below_0({"emitrate": "emitRate", "duration": "duration", "stretch": "stretch", "collidelife": "collideLife"}[p])
			match p:
				"emitrate":
					emit_rate = o[0]
				"duration":
					duration = o[0]
				"stretch":
					stretch = o[0]
				_:
					collide_life = o[0]
		"deletewhendone", "particleframerandom", "lit":
			var nm: String = {"deletewhendone": "deleteWhenDone", "particleframerandom": "particleFrameRandom", "lit": "lit"}[p]
			var b = _bool(v, nm)
			if b is String:
				return b
			match p:
				"deletewhendone":
					delete_when_done = b
				"particleframerandom":
					frame_random = b
				_:
					lit = b
		"emitshape":
			var e := _set_shape(v)
			if e != "":
				return e
		"lifetime":
			var r = _range(v, "lifetime")
			if r is String:
				return r
			if r[0] <= 0 or r[1] <= 0:
				return _e("%s must be above 0", "%s は 0 より大きくしてください") % "lifetime"
			life_min = r[0]
			life_max = r[1]
		"speed", "spin":
			var r = _range(v, p)
			if r is String:
				return r
			if p == "speed":
				speed_min = r[0]
				speed_max = r[1]
			else:
				spin_min = r[0]
				spin_max = r[1]
		"direction":
			var bad := _e("The direction of an emitter3D is x,y,z (or outward)", "emitter3D の direction は x,y,z です(または outward)")
			if v.to_lower() == "outward":
				outward = true
			else:
				if not v.contains(","):
					return bad
				var d = _numbers(v, 3, 3, "direction")
				if d is String:
					return d
				var dv := Vector3(d[0], d[1], d[2])
				if dv.length() < 1e-9:
					return bad
				direction = dv / dv.length()
				outward = false
		"spread":
			var o = _numbers(v, 1, 1, "spread")
			if o is String:
				return o
			spread = clampf(o[0], 0, 180)
		"gravity":
			if v.to_lower() == "scene":
				scene_gravity = true
			else:
				if not v.contains(",") or v.split(",").size() != 3:
					return _e("The gravity of an emitter3D is x,y,z (or scene)", "emitter3D の gravity は x,y,z です(または scene)")
				var g = _numbers(v, 3, 3, "gravity")
				if g is String:
					return g
				gravity = Vector3(g[0], g[1], g[2])
				scene_gravity = false
		"drag":
			var o = _numbers(v, 1, 1, "drag")
			if o is String:
				return o
			drag = clampf(o[0], 0, 1)
		"wind":
			if v.is_empty() or v.to_lower() == "none":
				wind = null
			else:
				if v.split(",").size() != 3:
					return _e("The wind of an emitter3D is x,y,z (m/s)", "emitter3D の wind は x,y,z(m/秒)です")
				var o = _numbers(v, 3, 3, "wind")
				if o is String:
					return o
				wind = Vector3(o[0], o[1], o[2])
		"turbulence":
			var t = _numbers("0" if v.is_empty() else v, 1, 2, "turbulence")
			if t is String:
				return t
			if t[0] < 0 or (t.size() > 1 and t[1] < 0):
				return _below_0("turbulence")
			turb_strength = t[0]
			turb_scale = t[1] if t.size() > 1 else 1.0
		"size":
			var r = _range(v, "size")
			if r is String:
				return r
			if r[0] < 0 or r[1] < 0:
				return _below_0("size")
			size_start = r[0]
			size_end = r[1]
		"color", "colour":
			var c = _colors(v)
			if c is String:
				return c
			color_start = c[0]
			color_end = c[1]
		"opacity":
			var r = _range(v, "opacity")
			if r is String:
				return r
			opacity_start = clampf(r[0], 0, 100)
			opacity_end = clampf(r[1], 0, 100)
		"particle":
			var s := "circle" if v.is_empty() else v.to_lower()
			if s in SHAPES:
				particle = s
			else:
				var bad := _e("particle is circle, square, spark, star, puff, ring, flare or a texture", "particle は circle・square・spark・star・puff・ring・flare かテクスチャです")
				var t := ""
				if quiet:
					var l := v.to_lower()
					if not (v.begins_with(HZNode3D.ASSETS) or l.begins_with("checker ") or l.begins_with("noise ")):
						return bad
					t = v
				else:
					var c = HZTextures3D.canonical(v)
					if c is Dictionary:
						return str(c.get("error", bad))
					t = str(c)
				if t.is_empty() or t == "none" or t == "preset":
					return bad
				particle = t
		"particleframes":
			var f = _numbers("1,1" if v.is_empty() else v, 2, 3, "particleFrames")
			if f is String:
				return f
			var c := int(f[0])
			var r := int(f[1])
			if c < 1 or r < 1 or c > 64 or r > 64:
				return _e("particleFrames is columns,rows[,frames a second] (1 to 64 each)", "particleFrames は 列,行[,1 秒のコマ数](それぞれ 1〜64)です")
			if f.size() > 2 and f[2] < 0:
				return _below_0("particleFrames")
			frame_cols = c
			frame_rows = r
			frame_rate = f[2] if f.size() > 2 else 0.0
		"facing":
			var s := "camera" if v.is_empty() else v.to_lower()
			if not (s in ["camera", "velocity", "flat", "up"]):
				return _e("facing is camera, velocity, flat or up", "facing は camera・velocity・flat・up です")
			facing = s
		"blend":
			var b := "normal" if v.is_empty() else v.to_lower()
			if b != "normal" and b != "add":
				return "blend is normal or add"
			blend = b
		"space":
			var s := v.to_lower()
			if s == "stage":
				s = "world"
			if s != "world" and s != "local":
				return _e("space is world or local", "space は world か local です")
			if s != space:
				count = 0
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
			seed = int(o[0])
		"nearfade":
			var r = _range(v, "nearFade")
			if r is String:
				return r
			if minf(r[0], r[1]) < 0:
				return _below_0("nearFade")
			near_fade_from = minf(r[0], r[1])
			near_fade_to = maxf(r[0], r[1])
		"prewarm":
			var o = _numbers(v, 1, 1, "prewarm")
			if o is String:
				return o
			prewarm = clampf(o[0], 0, MAX_PREWARM)
		"collide":
			var t := v.to_lower()
			var usage := _e("collide is none, ground [y] or physics", "collide は none・ground [高さ]・physics です")
			if t.is_empty() or t == "none":
				collide = "none"
			elif t == "physics":
				collide = "physics"
			elif t == "ground" or t.begins_with("ground "):
				var rest := t.substr(6).strip_edges()
				var y := 0.0
				if not rest.is_empty():
					var o = _numbers(rest, 1, 1, "collide")
					if o is String:
						return usage
					y = o[0]
				collide = "ground"
				collide_y = y
			else:
				return usage
		"collidebounce":
			var o = _numbers(v, 1, 1, "collideBounce")
			if o is String:
				return o
			collide_bounce = clampf(o[0], 0, 1)
		"subemitter":
			sub_emitter = v
		"subemitcount":
			var r = _range("1" if v.is_empty() else v, "subEmitCount")
			if r is String:
				return r
			var a := int(floor(r[0] + 0.5))
			var b := int(floor(r[1] + 0.5))
			if a < 1 or b < 1 or a > 100 or b > 100:
				return _e("subEmitCount is 1 to 100 (or a range like 1,3)", "subEmitCount は 1〜100 です(1,3 のような幅も)")
			sub_min = mini(a, b)
			sub_max = maxi(a, b)
		"emitting":
			var b = _bool(v, "emitting")
			if b is String:
				return b
			if b:
				start()
			else:
				stop(false)
			return ""
		"preset":
			if v.is_empty():
				preset = ""
			else:
				return apply_preset(v)
		"particlecount":
			return _e("%s cannot be set", "%s は変えられません") % "particleCount"
		"properties":
			for line in v.split("\n"):
				line = line.strip_edges()
				if line.is_empty():
					continue
				var c := line.find(":")
				if c < 0:
					return _e("properties are lines of name: value", "properties は「名前: 値」の行です")
				var k := line.substr(0, c).strip_edges().to_lower()
				if k == "properties" or k == "particlecount" or not (k in PROPERTIES):
					return _e("Can't set the %s of a %s" % [k, "emitter3D"], "%s の %s は変えられません" % ["emitter3D", k])
				var e = set_property(k, line.substr(c + 1).strip_edges())
				if e is String and e != "":
					return e
			return ""
		_:
			return null
	changed()
	return ""


func _set_shape(v: String) -> String:
	var t := v.strip_edges()
	var sp := t.find(" ")
	var kind := (t if sp < 0 else t.substr(0, sp)).to_lower()
	var rest := "" if sp < 0 else t.substr(sp + 1).strip_edges()
	var usage := "emitShape is point, sphere r, shell r, box w,h,d, disc r, ring r, cone angle,r or line x1,y1,z1,x2,y2,z2"
	var a := [0.0, 0.0, 0.0, 0.0, 0.0, 0.0]
	match kind:
		"", "point":
			shape = "point"
			shape_args = a
			return ""
		"sphere", "shell", "disc", "ring":
			var o = _numbers(rest, 1, 1, "emitShape")
			if o is String:
				return o
			a[0] = absf(o[0])
		"box":
			var o = _numbers(rest, 3, 3, "emitShape")
			if o is String:
				return o
			a[0] = absf(o[0])
			a[1] = absf(o[1])
			a[2] = absf(o[2])
		"cone":
			var o = _numbers(rest, 2, 2, "emitShape")
			if o is String:
				return o
			a[0] = clampf(o[0], 0, 180)
			a[1] = absf(o[1])
		"line":
			var o = _numbers(rest, 6, 6, "emitShape")
			if o is String:
				return o
			a = o
		_:
			return usage
	shape = kind
	shape_args = a
	return ""


## Sets a preset: every setting back to its default, then the preset's; a group's emitters made inside it
func apply_preset(nm: String) -> String:
	var key := nm.strip_edges().to_lower()
	if not PRESETS.has(key):
		return _e("No such preset: %s", "そのようなプリセットはありません: %s") % nm
	if GROUPS.has(preset) and not GROUPS.has(key):
		_remove_group(GROUPS[preset])
	var fresh := HZParticles3D.new(null)
	var was := quiet
	quiet = true
	for s in SETTINGS:
		var k: String = s.to_lower()
		set_property(k, str(fresh.property(k)))
	var p: Array = PRESETS[key]
	for i in range(0, p.size(), 2):
		set_property(str(p[i]).to_lower(), p[i + 1])
	quiet = was
	preset = key
	changed()
	if GROUPS.has(key) and node != null and node.world() != null:
		_make_group(GROUPS[key])
	return ""


func _remove_group(group: Array) -> void:
	if node == null or node.world() == null:
		return
	var names := {}
	for m in group:
		names[str(m[0])] = true
	for c in node.get_children():
		if c is HZNode3D and c.kind == HZNode3D.EMITTER and names.has(c.hz_name):
			node.world().remove_node(c)


## The group's emitters inside this one's node, each from the defaults and its settings (those of the names there before go)
func _make_group(group: Array) -> void:
	_remove_group(group)
	var w := node.world()
	for m in group:
		var c := w.add_node(HZNode3D.EMITTER, str(m[0]))
		c.spawned = node.spawned
		w.set_parent_node(c, node)
		var at := str(m[1]).split(",")
		c.hz_position = Vector3(at[0].to_float(), at[1].to_float(), at[2].to_float()) if at.size() == 3 else Vector3.ZERO
		c.hz_rotation = Quaternion.IDENTITY
		c._place()
		var e := c.particles()
		e.quiet = true
		for i in range(2, m.size() - 1, 2):
			e.set_property(str(m[i]).to_lower(), m[i + 1])
		e.quiet = false
		c.changed()
		if c.spawned:
			_note_spawned(c)


static func _note_spawned(n: HZNode3D) -> void:
	if HZ.game != null:
		HZ.game.note_spawned(n)


## The emitters inside this one's node (a group's: start, stop and delete reach them too)
func _inside() -> Array:
	var out := []
	if node != null:
		for c in node.get_children():
			if c is HZNode3D and c.kind == HZNode3D.EMITTER:
				out.append(c.particles())
	return out


# ---------------------------------------------------------------------------------------------- start, stop (§4.2)

func start() -> void:
	emitting = true
	finished = false
	told_done = false
	elapsed = 0.0
	owed = 0.0
	changed()
	for c in _inside():
		c.start()


func stop(now: bool) -> void:
	emitting = false
	if now:
		count = 0
	changed()
	for c in _inside():
		c.stop(now)


## A visit of its scene begins: no particles, its time and random numbers from the start
func reset() -> void:
	count = 0
	owed = 0.0
	elapsed = 0.0
	clock = 0.0
	finished = false
	emitted_any = false
	told_done = false
	random = (seed if seed != 0 else node.hz_id) * HZPresets3D.GOLDEN + HZEmitter2D._SEED_ADD
	has_random = true
	started = true


## A random number 0 ≤ r < 1 (ParticleCore.Random: SplitMix64)
func rnd() -> float:
	random += HZPresets3D.GOLDEN
	var z := random
	z = (z ^ ((z >> 30) & 0x3FFFFFFFF)) * HZPresets3D._MIX1
	z = (z ^ ((z >> 27) & 0x1FFFFFFFFF)) * HZPresets3D._MIX2
	z = z ^ ((z >> 31) & 0x1FFFFFFFF)
	return float((z >> 11) & 0x1FFFFFFFFFFFFF) * 1.1102230246251565e-16


func _between(a: float, b: float) -> float:
	return a if a == b else a + (b - a) * rnd()


# ---------------------------------------------------------------------------------------------- moving them (§5)

func is_local() -> bool:
	return space == "local"


## Whether it has particles or sends them out now
func busy() -> bool:
	return count > 0 or node.is_shown() and emitting and not finished and emit_rate > 0


## One step of dt seconds: the particles older (the ones past their life gone), slowed by the drag, pulled by the gravity,
## moved; then new ones out (at most room); how many came out
func step(dt: float, room: int, scene_g: Vector3) -> int:
	if not has_random:
		reset()
	var w := node.world_transform()
	var local := is_local()
	var g := scene_g if scene_gravity else gravity
	var wd = wind
	if local:
		var inv := w.basis.inverse()
		g = inv * g
		if wd != null:
			wd = inv * (wd as Vector3)
	splashes.clear()
	_move(dt, g, wd, not local and collide == "ground")
	clock += dt
	var out := 0
	if emitting and not finished and node.is_shown():
		var t := dt
		if duration > 0:
			t = maxf(0, minf(dt, duration - elapsed))
		owed += emit_rate * t
		var n := int(owed)
		owed -= n
		elapsed += dt
		if duration > 0 and elapsed >= duration:
			finished = true
		n = maxi(0, mini(n, mini(max_particles - count, room)))
		for i in n:
			_add(w, local, null, dt * (n - i - 0.5) / n * rnd(), g)
		if n > 0:
			emitted_any = true
		out = n
	if count > 0 or out > 0:
		steps += 1
	return out


## emit n [at x,y,z]: n particles at once (fewer past its maxParticles or the room); how many came out
func emit(n: int, at, room: int) -> int:
	if not has_random:
		reset()
	n = maxi(0, mini(n, mini(max_particles - count, room)))
	var w := node.world_transform()
	var local := is_local()
	for i in n:
		_add(w, local, at, 0, Vector3.ZERO)
	if n > 0:
		emitted_any = true
		steps += 1
	return n


## Its subEmitter's emitter: the one of that name in its own group first, then its scene's
func sub_emitter_node() -> HZNode3D:
	if sub_emitter.is_empty() or node == null or node.world() == null:
		return null
	var up := node.parent_node()
	for c in (up if up != null else node).get_children():
		if c is HZNode3D and c.kind == HZNode3D.EMITTER and c != node and c.hz_name.to_lower() == sub_emitter.to_lower():
			return c
	for c in node.get_children():
		if c is HZNode3D and c.kind == HZNode3D.EMITTER and c.hz_name.to_lower() == sub_emitter.to_lower():
			return c
	var n := node.world().find(HZNode3D.EMITTER, sub_emitter, false)
	return null if n == node else n


func sub_count() -> int:
	return sub_min if sub_min >= sub_max else sub_min + int(floor(rnd() * (sub_max - sub_min + 1)))


func _move(dt: float, g: Vector3, wd, ground: bool) -> void:
	var p := parts
	var w := 0
	var keep := 1.0 if drag <= 0 else pow(1 - minf(0.999999, drag), dt)
	var a := g * dt
	var wv: Vector3 = Vector3.ZERO if wd == null else (wd as Vector3) * (1 - keep)
	var turb := turb_strength > 0
	var tk := turb_strength * dt
	var ts := turb_scale
	var tt := clock * 0.4 * maxf(0.25, turb_scale)
	var nseed := seed if seed != 0 else (0 if node == null else node.hz_id)
	for i in count:
		var k := i * STRIDE
		var age := p[k + 6] + dt
		if age >= p[k + 7]:
			continue
		var vx := p[k + 3] * keep + a.x + wv.x
		var vy := p[k + 4] * keep + a.y + wv.y
		var vz := p[k + 5] * keep + a.z + wv.z
		if turb:
			var x := p[k] * ts
			var y := p[k + 1] * ts
			var z := p[k + 2] * ts
			vx += tk * noise(nseed, x + tt, y, z)
			vy += tk * noise(nseed + 1, x, y + tt, z + 17.3)
			vz += tk * noise(nseed + 2, x + 31.7, y, z + tt)
		var px := p[k]
		var py := p[k + 1]
		var pz := p[k + 2]
		var nx := px + vx * dt
		var ny := py + vy * dt
		var nz := pz + vz * dt
		var life := p[k + 7]
		if ground and ny < collide_y and vy < 0:
			var at := (py - collide_y) / (py - ny) if py > collide_y else 0.0
			var hx := px + (nx - px) * at
			var hy := collide_y
			var hz := pz + (nz - pz) * at
			if p[k + 11] == 0:
				if splashes.size() < MAX_SPLASHES and not sub_emitter.is_empty():
					splashes.append(Vector3(hx, hy, hz))
				life = age + (life - age) * collide_life
				if collide_life <= 0 or age >= life:
					continue
			if vy < 0:
				var into := vy
				var slide := 1 - drag
				vx = vx * slide
				vz = vz * slide
				vy = (vy - into) * slide - into * collide_bounce
			nx = hx
			ny = hy + 1e-3
			nz = hz
			p[k + 11] += 1
		var o := w * STRIDE
		if o != k:
			for j in STRIDE:
				p[o + j] = p[k + j]
		p[o] = nx
		p[o + 1] = ny
		p[o + 2] = nz
		p[o + 3] = vx
		p[o + 4] = vy
		p[o + 5] = vz
		p[o + 6] = age
		p[o + 7] = life
		p[o + 8] += p[o + 9] * dt
		w += 1
	parts = p
	count = w


## One particle out: where the emit shape gives, the way the direction and spread give; moved on for ahead seconds
func _add(w: Transform3D, local: bool, at, ahead: float, g: Vector3) -> void:
	if parts.size() < (count + 1) * STRIDE:
		parts.resize(maxi(64, mini(max_particles, maxi(count * 2, 64))) * STRIDE)
	var a := shape_args
	var o := Vector3.ZERO
	var cone_spread := spread
	match shape:
		"sphere":
			var u := _unit_vector()
			o = u * (a[0] * pow(rnd(), 1.0 / 3.0))
		"shell":
			o = _unit_vector() * a[0]
		"box":
			var x: float = (rnd() - 0.5) * a[0]
			var y: float = (rnd() - 0.5) * a[1]
			var z: float = (rnd() - 0.5) * a[2]
			o = Vector3(x, y, z)
		"disc":
			var k: float = a[0] * sqrt(rnd())
			var t := rnd() * PI * 2
			o = Vector3(k * cos(t), 0, k * sin(t))
		"ring":
			var t := rnd() * PI * 2
			o = Vector3(a[0] * cos(t), 0, a[0] * sin(t))
		"cone":
			var k: float = a[1] * sqrt(rnd())
			var t := rnd() * PI * 2
			o = Vector3(k * cos(t), 0, k * sin(t))
			cone_spread = a[0]
		"line":
			var u := rnd()
			o = Vector3(a[0] + (a[3] - a[0]) * u, a[1] + (a[4] - a[1]) * u, a[2] + (a[5] - a[2]) * u)
	var axis: Vector3
	if outward:
		var l := o.length()
		axis = o / l if l > 1e-9 else _unit_vector()
	else:
		axis = direction
	var dir := _in_cone(axis, cone_spread)
	var sp := _between(speed_min, speed_max)
	var v := dir * sp
	var pos: Vector3
	if at != null and not local:
		pos = (at as Vector3) + o
	elif at != null:
		pos = w.affine_inverse() * (at as Vector3) + o
	elif local:
		pos = o
	else:
		pos = w * o
	if not local:
		v = node.world_rotation() * v
	var life := _between(life_min, life_max)
	var spin := deg_to_rad(_between(spin_min, spin_max))
	var turn := 0.0 if particle == "circle" or particle == "spark" else rnd() * PI * 2
	var k := count * STRIDE
	v += g * ahead
	parts[k] = pos.x + v.x * ahead
	parts[k + 1] = pos.y + v.y * ahead
	parts[k + 2] = pos.z + v.z * ahead
	parts[k + 3] = v.x
	parts[k + 4] = v.y
	parts[k + 5] = v.z
	parts[k + 6] = ahead
	parts[k + 7] = life
	parts[k + 8] = turn + spin * ahead
	parts[k + 9] = spin
	for i in range(10, STRIDE):
		parts[k + i] = 0
	var frames := frame_cols * frame_rows
	if frame_random and frames > 1:
		parts[k + 10] = floor(rnd() * frames)
	count += 1


func _unit_vector() -> Vector3:
	var z := rnd() * 2 - 1
	var t := rnd() * PI * 2
	var s := sqrt(maxf(0, 1 - z * z))
	return Vector3(s * cos(t), z, s * sin(t))


## A way within deg degrees of the axis, evenly over the cap
func _in_cone(a: Vector3, deg: float) -> Vector3:
	var cos_max := cos(deg_to_rad(deg))
	var z := 1 - rnd() * (1 - cos_max)
	var t := rnd() * PI * 2
	var s := sqrt(maxf(0, 1 - z * z))
	var u: Vector3
	if absf(a.y) < 0.9:
		u = Vector3(a.z, 0, -a.x)
	else:
		u = Vector3(0, -a.z, a.y)
	u = u / u.length()
	var wv := Vector3(a.y * u.z - a.z * u.y, a.z * u.x - a.x * u.z, a.x * u.y - a.y * u.x)
	var cx := s * cos(t)
	var cy := s * sin(t)
	return a * z + u * cx + wv * cy


static func _i32(x: int) -> int:
	x &= 0xFFFFFFFF
	return x - 0x100000000 if x >= 0x80000000 else x


## Smooth value noise (-1..1) in 3D from a seed: the turbulence's pushes (Emitter3D.noise)
static func noise(s: int, x: float, y: float, z: float) -> float:
	var x0 := int(floor(x))
	var y0 := int(floor(y))
	var z0 := int(floor(z))
	var fx := x - x0
	var fy := y - y0
	var fz := z - z0
	var ux := fx * fx * (3 - 2 * fx)
	var uy := fy * fy * (3 - 2 * fy)
	var uz := fz * fz * (3 - 2 * fz)
	var a := lerpf(lerpf(_corner(s, x0, y0, z0), _corner(s, x0 + 1, y0, z0), ux), lerpf(_corner(s, x0, y0 + 1, z0), _corner(s, x0 + 1, y0 + 1, z0), ux), uy)
	var b := lerpf(lerpf(_corner(s, x0, y0, z0 + 1), _corner(s, x0 + 1, y0, z0 + 1), ux), lerpf(_corner(s, x0, y0 + 1, z0 + 1), _corner(s, x0 + 1, y0 + 1, z0 + 1), ux), uy)
	return lerpf(a, b, uz)


static func _corner(s: int, x: int, y: int, z: int) -> float:
	var h := _i32(_i32(s * 0x27d4eb2d) ^ _i32(x * 0x1b873593) ^ _i32(y * 0x5bd1e995) ^ _i32(z * 0x68e31da4))
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 15))
	h = _i32(h * 0x2c1b3c6d)
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 12))
	h = _i32(h * 0x297a2d39)
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 15))
	return float(h & 0xffffff) / float(0x800000) - 1


# ---------------------------------------------------------------------------------------------- the emitters of the card (Emitters3D)

static var _live := {}
static var _due := 0.0


## The shown card's emitters moved on (60 steps a second of the clock, at most MAX_CATCH_UP at once) and drawn
static func poll(view: HZView3D) -> void:
	var found := []
	if view != null and view.is_inside_tree():
		for n in view.shown_nodes():
			if is_instance_valid(n) and n is HZNode3D and n.kind == HZNode3D.EMITTER and n.is_inside_tree():
				if n.particles()._gone:
					var w: HZWorld3D = n.world()
					if w != null:
						w.remove_node(n)
					continue
				found.append(n.particles())
	if found.is_empty():
		_live.clear()
		return
	for e in found:
		if not _live.has(e):
			e.reset()
			if e.prewarm > 0:
				var g := _gravity_of(e)
				var t := 0.0
				while t < e.prewarm:
					e.step(1.0 / 30, _room(found), g)
					_splash(e)
					t += 1.0 / 30
	var first := _live.is_empty()
	var now := HZWorld3D.clock()
	_live = {}
	for e in found:
		_live[e] = true
	if first or now - _due > DT * MAX_CATCH_UP * 4 or now < _due - DT * 2:
		_due = now
	var steps := 0
	if now - _due >= 0:
		steps = mini(MAX_CATCH_UP, int((now - _due) / DT) + 1)
		_due += steps * DT
		if now - _due >= 0:
			_due = now + DT
	for e in found:
		var g := _gravity_of(e)
		for i in steps:
			e.step(DT, _room(found), g)
			_splash(e)
		if not e.told_done and e.emitted_any and e.count == 0 and (e.finished or not e.emitting and e.delete_when_done):
			e.told_done = true
			_finish(e)
	for e in found:
		e.draw(view)


static func _gravity_of(e: HZParticles3D) -> Vector3:
	var w := e.node.world()
	return w.gravity if w != null else Vector3(0, -9.81, 0)


static func _room(all: Array) -> int:
	var n := 0
	for e in all:
		n += e.count
	return maxi(0, CARD_MAX - n)


static func _splash(e: HZParticles3D) -> void:
	if e.splashes.is_empty():
		return
	var sub := e.sub_emitter_node()
	if sub == null:
		return
	for a in e.splashes.duplicate():
		emit_from(sub, e.sub_count(), a)


## Its last particle has gone: emitterDone3D, then (deleteWhenDone) a spawned one goes, a kept one stops
static func _finish(e: HZParticles3D) -> void:
	HZ.send_later(e.node, "emitterDone3D", [], 0.000000001)
	if not e.delete_when_done:
		return
	if e.node.spawned:
		e._gone = true
	else:
		e.emitting = false


## emit n [at x,y,z] from an emitter3D: how many came out (the room on the card counted)
static func emit_from(n: HZNode3D, many: int, at) -> int:
	var e := n.particles()
	var all := _live.keys()
	if not _live.has(e):
		all.append(e)
		if n.is_shown():
			e.reset()
			_live[e] = true
	var out := e.emit(many, at, _room(all))
	e.told_done = false
	return out


## The 3D particles out now (the game monitor)
static func particles_out() -> int:
	var n := 0
	for e in _live:
		n += e.count
	return n


# ---------------------------------------------------------------------------------------------- drawn (§6)

static var _atlas: ImageTexture = null
static var _quad: ArrayMesh = null
static var _shaders := {}


## The atlas: 4 × 2 cells of 64 pixels, white with the shapes in its alpha (Particles3D.atlas)
static func atlas() -> ImageTexture:
	if _atlas != null:
		return _atlas
	var w := CELL * COLS
	var h := CELL * ROWS
	var img := Image.create(w, h, false, Image.FORMAT_RGBA8)
	for c in COLS * ROWS:
		var ox := c % COLS * CELL
		var oy := c / COLS * CELL
		for y in CELL:
			for x in CELL:
				var u := (x + 0.5) / CELL * 2 - 1
				var v := (y + 0.5) / CELL * 2 - 1
				var al := clampf(_alpha(c, u, v), 0, 1)
				img.set_pixel(ox + x, oy + y, Color8(255, 255, 255, int(floor(al * 255 + 0.5))))
	_atlas = ImageTexture.create_from_image(img)
	return _atlas


static func _alpha(shape: int, u: float, v: float) -> float:
	var r2 := u * u + v * v
	var r := sqrt(r2)
	match shape:
		1:
			return (1 - maxf(absf(u), absf(v))) / 0.12
		2:
			var a := maxf(0, 1 - u * u)
			var b := maxf(0, 1 - v * v)
			return a * a * a * b
		3:
			var t := atan2(v, u)
			var edge := 0.38 + 0.58 * pow(absf(cos(2.5 * t)), 3)
			return (edge - r) / 0.08
		4:
			if r2 >= 1:
				return 0.0
			var k := pow(1 - r2, 1.5)
			return k * (0.55 + 0.45 * _noise2(u * 2.6 + 7, v * 2.6 + 3))
		5:
			var k := maxf(0, 1 - absf(r - 0.72) / 0.2)
			return 0.0 if r >= 1 else k * k
		6:
			var cross := maxf(exp(-absf(u) * 14) * maxf(0, 1 - absf(v)), exp(-absf(v) * 14) * maxf(0, 1 - absf(u)))
			var core := pow(1 - r2, 4) if r2 < 1 else 0.0
			return cross + core
	if r2 >= 1:
		return 0.0
	return (1 - r2) * (1 - r2)


## Shaders3D.noise: two octaves of the lattice's hashes, 0..1
static func _noise2(x: float, y: float) -> float:
	return (_octave(x, y) + 0.5 * _octave(x * 2 + 17, y * 2 + 31)) / 1.5


static func _octave(x: float, y: float) -> float:
	var fx := floorf(x)
	var fy := floorf(y)
	var ix := int(fx)
	var iy := int(fy)
	var tx := x - fx
	var ty := y - fy
	tx = tx * tx * (3 - 2 * tx)
	ty = ty * ty * (3 - 2 * ty)
	var a := _hash(ix, iy)
	var b := _hash(ix + 1, iy)
	var c := _hash(ix, iy + 1)
	var d := _hash(ix + 1, iy + 1)
	var top := a + (b - a) * tx
	var bottom := c + (d - c) * tx
	return top + (bottom - top) * ty


static func _hash(ix: int, iy: int) -> float:
	var h := _i32(_i32(ix * 73856093) ^ _i32(iy * 19349663))
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 16))
	h = _i32(h * 0x7feb352d)
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 15))
	h = _i32(h * _i32(0x846ca68b))
	h = _i32(h ^ ((h & 0xFFFFFFFF) >> 16))
	return float(h & 0xffffff) / 16777215.0


## One square: its corners (-1..1) in VERTEX, made into the particle's in the shader
static func _quad_mesh() -> ArrayMesh:
	if _quad != null:
		return _quad
	var arrays := []
	arrays.resize(Mesh.ARRAY_MAX)
	arrays[Mesh.ARRAY_VERTEX] = PackedVector3Array([Vector3(-1, -1, 0), Vector3(1, -1, 0), Vector3(-1, 1, 0), Vector3(1, 1, 0)])
	arrays[Mesh.ARRAY_INDEX] = PackedInt32Array([0, 2, 1, 1, 2, 3])
	_quad = ArrayMesh.new()
	_quad.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
	return _quad


const SHADER := """
shader_type spatial;
render_mode unshaded, cull_disabled, shadows_disabled, fog_disabled, depth_draw_never, skip_vertex_transform, %s;
global uniform sampler2D hz_frame3d : filter_nearest;
uniform sampler2D picture : filter_linear, repeat_disable;
uniform vec3 grid = vec3(4.0, 2.0, 0.0078125);
uniform int facing = 0;
uniform float stretch = 0.05;
uniform vec2 near_fade = vec2(0.15, 0.4);
uniform vec3 light = vec3(1.0);
varying vec4 vColor;
varying vec2 vUv;
varying float vDist;
vec4 hzFrame(int i) { return texelFetch(hz_frame3d, ivec2(i, 0), 0); }
vec3 toLinear(vec3 c) { return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, step(c, vec3(0.04045))); }
vec3 toSrgb(vec3 l) { vec3 c = clamp(l, vec3(0.0), vec3(1.0)); return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, c * 12.92, step(c, vec3(0.0031308))); }
float filmic(float x) { if (!(x > 0.0)) return 0.0; return min(1.0, x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14)); }
vec3 grade(vec3 c0, vec2 at, vec2 size) {
	vec4 m = hzFrame(155);
	vec4 k = hzFrame(156);
	vec3 c = c0 * m.xyz;
	if (m.w > 0.5) c = vec3(filmic(c.x), filmic(c.y), filmic(c.z));
	if (k.y != 1.0) { float l = 0.2126 * c.x + 0.7152 * c.y + 0.0722 * c.z; c = max(vec3(0.0), vec3(l) + (c - vec3(l)) * k.y); }
	if (k.x != 1.0) c = mix(vec3(0.0), 0.18 * pow(max(c, vec3(1e-30)) / 0.18, vec3(k.x)), (vec3(1.0) - step(c, vec3(0.0))));
	if (k.z > 0.0 && size.x > 0.0 && size.y > 0.0) { vec2 d = (at / size - 0.5) * 2.0; c = c * max(0.0, 1.0 - k.z * dot(d, d) * 0.5); }
	return c;
}
void vertex() {
	vec3 p = MODEL_MATRIX[3].xyz;
	vec3 vel = MODEL_MATRIX[0].xyz;
	float h = MODEL_MATRIX[1].x * 0.5;
	float turn = MODEL_MATRIX[1].y;
	float cell = MODEL_MATRIX[1].z;
	float sx = VERTEX.x;
	float sy = VERTEX.y;
	vec3 eye = INV_VIEW_MATRIX[3].xyz;
	vec3 fwd = -INV_VIEW_MATRIX[2].xyz;
	bool ortho = PROJECTION_MATRIX[3][3] > 0.5;
	vec3 t;
	if (ortho) t = -fwd;
	else { t = eye - p; float l = length(t); t = l > 1e-6 ? t / l : -fwd; }
	vec3 corner = p;
	bool done = false;
	if (facing == 2) {
		float c = cos(turn), s = sin(turn);
		vec3 a = vec3(c, 0.0, -s) * h, b = vec3(s, 0.0, c) * h;
		corner = p + a * sx + b * sy;
		done = true;
	} else if (facing == 1) {
		float sp = length(vel);
		if (sp > 1e-4) {
			vec3 ax = vel / sp;
			vec3 sv = cross(ax, t);
			float sl = length(sv);
			if (sl > 1e-4) {
				sv = sv / sl;
				float along = h * (1.0 + stretch * sp);
				corner = p + sv * h * sx - ax * along * sy;
				done = true;
			}
		}
	}
	if (!done) {
		vec3 r = vec3(t.z, 0.0, -t.x);
		float rl = length(r);
		if (rl < 1e-3) { r = INV_VIEW_MATRIX[0].xyz; rl = length(r); }
		r = r / rl;
		vec3 u = cross(t, r);
		if (facing == 3) u = vec3(0.0, 1.0, 0.0);
		float tr = facing == 0 ? turn : 0.0;
		float c = cos(tr), s = sin(tr);
		vec3 a = (r * c + u * s) * h, b = (u * c - r * s) * h;
		corner = p + a * sx - b * sy;
	}
	VERTEX = (VIEW_MATRIX * vec4(corner, 1.0)).xyz;
	vDist = ortho ? dot(p - eye, fwd) : length(p - eye);
	vColor = INSTANCE_CUSTOM;
	float u0 = (sx + 1.0) * 0.5, v0 = (sy + 1.0) * 0.5;
	float cols = grid.x, rows = grid.y, g = grid.z;
	float ci = floor(cell + 0.5);
	float col = ci - cols * floor(ci / cols);
	float row = min(rows - 1.0, floor(ci / cols));
	vUv = vec2((col + g + u0 * (1.0 - 2.0 * g)) / cols, (row + g + v0 * (1.0 - 2.0 * g)) / rows);
}
void fragment() {
	float show = 1.0;
	if (near_fade.y > 0.0) show = vDist <= near_fade.x ? 0.0 : (near_fade.y <= near_fade.x ? 1.0 : min(1.0, (vDist - near_fade.x) / (near_fade.y - near_fade.x)));
	vec4 smp = texture(picture, vUv);
	float op = vColor.a * show * smp.a;
	if (op <= 0.002) discard;
	vec3 c = toLinear(vColor.rgb) * light;
	if (hzFrame(6).w > 0.5) {
		float f = clamp((vDist - hzFrame(8).x) / (hzFrame(8).y - hzFrame(8).x), 0.0, 1.0);
		c = c + (%s - c) * f;
	}
	c = c * toLinear(smp.rgb);
	c = grade(c, FRAGCOORD.xy, VIEWPORT_SIZE);
	ALBEDO = toSrgb(c);
	ALPHA = op;
}
"""


static func _shader(add: bool) -> Shader:
	var key := "add" if add else "mix"
	if not _shaders.has(key):
		var sh := Shader.new()
		# (added ones fade to black in the fog: Shading3D.shade)
		sh.code = SHADER % (["blend_add", "vec3(0.0)"] if add else ["blend_mix", "hzFrame(7).xyz"])
		_shaders[key] = sh
	return _shaders[key]


## Its particles drawn now (Emitter3D.toRender, Particles3D.instances): one instance a particle in the drawing order
func draw(view: HZView3D) -> void:
	if count == 0 or not node.is_shown():
		if _mmi != null:
			_mmi.visible = false
		return
	if _mmi == null or not is_instance_valid(_mmi):
		_mmi = MultiMeshInstance3D.new()
		_mmi.name = "_hz_particles"
		_mmi.top_level = true
		_mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		_mmi.custom_aabb = AABB(Vector3(-1e5, -1e5, -1e5), Vector3(2e5, 2e5, 2e5))
		var mm := MultiMesh.new()
		mm.transform_format = MultiMesh.TRANSFORM_3D
		mm.use_custom_data = true
		mm.mesh = _quad_mesh()
		_mmi.multimesh = mm
		_mat = ShaderMaterial.new()
		_mmi.material_override = _mat
		node.add_child(_mmi, false, Node.INTERNAL_MODE_BACK)
		_mmi.global_transform = Transform3D.IDENTITY
	_mmi.visible = true
	var add := blend == "add"
	_mat.shader = _shader(add)
	var shape := SHAPES.find(particle)
	var tex: Texture2D = null
	var cols := COLS
	var rows := ROWS
	var g := 0.5 / CELL
	if shape < 0:
		var t = HZTextures3D.texture(particle, true, false)
		if t != null:
			tex = t.texture
			cols = maxi(1, frame_cols)
			rows = maxi(1, frame_rows)
			g = 0.5 / maxi(1, mini(tex.get_width() / cols, tex.get_height() / rows))
		shape = 0
	if tex == null:
		tex = atlas()
		cols = COLS
		rows = ROWS
		g = 0.5 / CELL
	var frames := 1 if tex == atlas() else frame_cols * frame_rows
	_mat.set_shader_parameter("picture", tex)
	_mat.set_shader_parameter("grid", Vector3(cols, rows, g))
	_mat.set_shader_parameter("facing", ["camera", "velocity", "flat", "up"].find(facing))
	_mat.set_shader_parameter("stretch", stretch)
	_mat.set_shader_parameter("near_fade", Vector2(near_fade_from, near_fade_to))
	_mat.set_shader_parameter("light", _light(view))
	var w := node.world_transform()
	var local := is_local()
	var q := node.world_rotation()
	var order := _order(view, w, local)
	var mm := _mmi.multimesh
	if mm.instance_count < count:
		mm.instance_count = maxi(count, mm.instance_count * 2)
	var buf := PackedFloat32Array()
	buf.resize(mm.instance_count * 16)
	var p := parts
	var o := 0
	for i in order:
		var k: int = i * STRIDE
		var pos := Vector3(p[k], p[k + 1], p[k + 2])
		var vel := Vector3(p[k + 3], p[k + 4], p[k + 5])
		if local:
			pos = w * pos
			vel = q * vel
		var t := clampf(p[k + 6] / p[k + 7], 0, 1)
		var sz := size_start + (size_end - size_start) * t
		var cell := float(shape)
		if frames > 1:
			var f := int(floor(p[k + 6] * frame_rate)) if frame_rate > 0 else int(minf(frames - 1, floor(t * frames)))
			cell = float(posmod(int(p[k + 10]) + f, frames))
		var c := _mix(color_start, color_end, t)
		var al := clampi(int(floor((opacity_start + (opacity_end - opacity_start) * t) / 100 * 255 + 0.5)), 0, 255)
		# (rows of the 3×4: the velocity, then size/turn/cell, then nothing, as columns; the place)
		buf[o] = vel.x
		buf[o + 1] = sz
		buf[o + 2] = 0
		buf[o + 3] = pos.x
		buf[o + 4] = vel.y
		buf[o + 5] = p[k + 8]
		buf[o + 6] = 0
		buf[o + 7] = pos.y
		buf[o + 8] = vel.z
		buf[o + 9] = cell
		buf[o + 10] = 0
		buf[o + 11] = pos.z
		buf[o + 12] = ((c >> 16) & 255) / 255.0
		buf[o + 13] = ((c >> 8) & 255) / 255.0
		buf[o + 14] = (c & 255) / 255.0
		buf[o + 15] = al / 255.0
		o += 16
	mm.buffer = buf
	mm.visible_instance_count = count


static func _mix(a: int, b: int, t: float) -> int:
	var r := int(floor(((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * t + 0.5))
	var g := int(floor(((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * t + 0.5))
	var bl := int(floor((a & 255) + ((b & 255) - (a & 255)) * t + 0.5))
	return r << 16 | g << 8 | bl


## The drawing order: added ones as they are, normal ones the farthest from the camera first (Particles3D.farthestFirst)
func _order(view: HZView3D, w: Transform3D, local: bool) -> Array:
	var out := range(count)
	if blend == "add":
		return out
	var cam := view.camera() if view != null else null
	var eye := HZView3D.default_eye
	var f := (HZView3D.default_look - eye).normalized()
	if cam != null:
		eye = cam.world_position()
		f = cam.world_rotation() * Vector3(0, 0, -1)
	var keys := []
	for i in count:
		var k := i * STRIDE
		var pos := Vector3(parts[k], parts[k + 1], parts[k + 2])
		if local:
			pos = w * pos
		keys.append([(pos - eye).dot(f), i])
	keys.sort_custom(func(a, b): return a[0] > b[0] or a[0] == b[0] and a[1] < b[1])
	out.clear()
	for kk in keys:
		out.append(kk[1])
	return out


## What a lit emitter's colours are multiplied by: the ambient light and each directional light's colour times its intensity,
## half of it, each at most 1; 1,1,1 unlit (Particles3D.light)
func _light(view: HZView3D) -> Vector3:
	if not lit or view == null:
		return Vector3.ONE
	# the scene's ambient light and half its directional lights (the frame's: the sky's sun too)
	var c := view.scene_ambient
	for l in view.scene_lights:
		if l.type == 0:
			c += (l.rad as Vector3) * 0.5
	return Vector3(clampf(c.x, 0, 1), clampf(c.y, 0, 1), clampf(c.z, 0, 1))
