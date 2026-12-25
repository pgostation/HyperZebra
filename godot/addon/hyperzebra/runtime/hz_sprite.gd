@tool
class_name HZSprite
extends Node2D
## A sprite (SPRITE-GAMELOOP-SPEC-ja.md §3): a light moving picture of a card or a background, as HyperZebra's OSprite.
## Its node is a child of its owner's "Sprites" node (its place there is its number); the runtime's sprite layer
## (HZSpriteView) draws the card's and its background's together by depth. Its place and size are kept as float64 here (x,
## y, w, h): the node's position is only where the editor shows it. Its own script (a .hz.gd) extends this class; a
## template2D's script (HZTemplate) runs after it.

@export var hz_id: int = 0
@export var hz_name: String = ""
## The centre (card pixels, fractions kept)
@export var x: float = 0.0:
	set(value):
		x = value
		_moved()
@export var y: float = 0.0:
	set(value):
		y = value
		_moved()
## The size drawn; -1: the picture's (32 with no picture)
@export var w: float = -1.0:
	set(value):
		w = value
		_moved()
@export var h: float = -1.0:
	set(value):
		h = value
		_moved()
## Degrees, clockwise
@export var turn: float = 0.0:
	set(value):
		turn = value
		_moved()
@export var scale_x: float = 1.0:
	set(value):
		scale_x = value
		_moved()
@export var scale_y: float = 1.0:
	set(value):
		scale_y = value
		_moved()
@export var flip_h: bool = false:
	set(value):
		flip_h = value
		_moved()
@export var flip_v: bool = false:
	set(value):
		flip_v = value
		_moved()
## 0-100
@export var opacity: float = 100.0:
	set(value):
		opacity = value
		_moved()
## How it goes over what is under it ("": copy; add, multiply, screen, darken, lighten, difference: OSprite.blendMode)
@export var blending_mode: String = "":
	set(value):
		blending_mode = value
		_moved()
@export var depth: float = 0.0
## A stack icon (name or id); empty: none
@export var icon: String = "":
	set(value):
		icon = value
		texture = null
		_moved()
## An animation resource (HZAnimation): shown before the icon
@export var animation: String = ""
## The frame shown when set (from 1); 0: the animation plays
@export var frame: int = 0
@export var animation_rate: float = 0.0
@export var looping: bool = true
## The fill colour; alpha 0: none
@export var fill: Color = Color(0, 0, 0, 0):
	set(value):
		fill = value
		_moved()
## The part of the picture drawn (left, top, right, bottom in its pixels); empty: all of it (OSprite.region)
@export var region: PackedFloat64Array = PackedFloat64Array():
	set(value):
		region = value
		_moved()
## A colour its picture is multiplied by; alpha 0: none (OSprite.tint)
@export var tint: Color = Color(0, 0, 0, 0):
	set(value):
		tint = value
		_moved()
## Colours of its picture made transparent ("r,g,b" each, 0-255); empty: none (OSprite.keyColors)
@export var key_colors: PackedStringArray = PackedStringArray()
## How near to a key colour a pixel goes, and over how much more it comes back (0-255, as OSprite)
@export var key_tolerance: int = 0
@export var key_feather: int = 0
## Pixels a second the game loop adds to the place
@export var vx: float = 0.0
@export var vy: float = 0.0
## Lower case, no spaces round them
@export var groups: PackedStringArray = PackedStringArray()
## left, top, right, bottom round the centre; empty: the drawn rectangle
@export var hit_box: PackedFloat64Array = PackedFloat64Array()
@export var hit_pixels: bool = false
@export var hit_circle: bool = false
@export var pickable: bool = true
@export var smooth: bool = false
@export var offscreen_delete: bool = false
@export var offscreen_margin: float = 64.0
## The template2D whose script runs for it (its id), 0: none
@export var template_id: int = 0
@export var tile_collide: bool = false
## Walking by itself (walk2D, PATHFINDING-2D-SPEC-ja.md §3.2): pixels a second; 0 any way (free), 8 or 4: from the centre of a
## cell to the next; whether others go round it
@export var walk_speed: float = 100.0
@export var walk_ways: int = 0
@export var obstacle: bool = false
## The animations it shows while it walks and when it stands (a * in them is the way it faces); empty: none
@export var walk_animation: String = ""
@export var idle_animation: String = ""

## Made by spawn: not kept, gone when the card is left
var spawned := false
## The sides it touched tiles on in the last step (LEFT, RIGHT, UP, DOWN)
var tile_contacts := 0
var animation_time := 0.0
## The way it faces (stays when it stands) and the side it went to last; where its walk clip was when it stood, and when
var walk_direction := "down"
var walk_side := "right"
var walk_phase := 0.0
var walk_stood := -1e9
## A number of its own among the sprites made in this run (the touches are kept by the pair)
var serial := 0
## Deleted (its node goes at the end of the frame)
var dead := false
## Its picture (from the stack's icons), looked up when first drawn
var texture: Texture2D = null
var _looked := false

const LEFT := 1
const RIGHT := 2
const UP := 4
const DOWN := 8

## The properties sprites have (lower case): OSprite.PROPERTIES
const PROPERTIES := ["loc", "location", "width", "height", "rect", "rectangle", "rotation", "scale", "fliph", "flipv",
	"opacity", "visible", "depth", "icon", "animation", "frame", "animationrate", "looping", "fill", "velocity", "group",
	"hitbox", "hittest", "hitshape", "pickable", "smooth", "number", "spawned", "template", "left", "top", "right", "bottom",
	"topleft", "bottomright", "offscreen", "offscreenmargin", "tilecollide", "tilecontacts", "blendingmode", "region", "tint",
	"keycolor", "keytolerance", "keyfeather", "walkspeed", "walkways", "walking", "walkdirection", "walkanimation", "idleanimation",
	"obstacle"]


func _moved() -> void:
	if Engine.is_editor_hint():
		position = Vector2(x, y)
		queue_redraw()


func _ready() -> void:
	if Engine.is_editor_hint():
		position = Vector2(x, y)


## The editor shows it where it is; the game's sprite layer draws it while it runs
func _draw() -> void:
	if not Engine.is_editor_hint():
		return
	var ww := width()
	var hh := height()
	draw_set_transform(Vector2.ZERO, deg_to_rad(turn), Vector2(scale_x * (-1.0 if flip_h else 1.0), scale_y * (-1.0 if flip_v else 1.0)))
	var r := Rect2(-ww / 2, -hh / 2, ww, hh)
	if fill.a > 0:
		draw_rect(r, Color(fill.r, fill.g, fill.b, opacity / 100.0))
	else:
		draw_rect(r, Color(0.5, 0.5, 1, 0.6), false, 1.0)


# ---------------------------------------------------------------------------------------------- size, place, hits

## The picture's size, or 32 x 32 with none
func picture_size() -> Vector2:
	if region.size() == 4:
		return Vector2(region[2] - region[0], region[3] - region[1])
	var t := picture()
	return Vector2(32, 32) if t == null else Vector2(t.get_width(), t.get_height())


## What it shows: its animation's frame, else its icon's picture (HZGame finds them), else null
func picture() -> Texture2D:
	if animation != "" and not Engine.is_editor_hint():
		var a: HZAnimation = HZ.game.animation(animation)
		var t: Texture2D = null if a == null else a.frame(a.shown(self))
		if t != null:
			return t
	if not _looked:
		_looked = true
		if icon != "" and not Engine.is_editor_hint():
			texture = HZ.game.icon_texture(icon)
	return texture


func width() -> float:
	return w if w >= 0 else picture_size().x


func height() -> float:
	return h if h >= 0 else picture_size().y


## The hit box (left, top, right, bottom) in stage coordinates: the hit box × |scale|, else the drawn size
func hit_rect() -> PackedFloat64Array:
	var ax := absf(scale_x)
	var ay := absf(scale_y)
	if hit_box.size() == 4:
		return PackedFloat64Array([x + hit_box[0] * ax, y + hit_box[1] * ay, x + hit_box[2] * ax, y + hit_box[3] * ay])
	var hw := width() * ax / 2
	var hh := height() * ay / 2
	return PackedFloat64Array([x - hw, y - hh, x + hw, y + hh])


func in_group(g: String) -> bool:
	var k := g.strip_edges().to_lower()
	if k == "":
		return true
	return groups.has(k)


## Turn and scale about its centre (OSprite.transform without the scroll)
func local_transform() -> Transform2D:
	var sx := scale_x * (-1.0 if flip_h else 1.0)
	var sy := scale_y * (-1.0 if flip_v else 1.0)
	return Transform2D(deg_to_rad(turn), Vector2(sx, sy), 0.0, Vector2(x, y))


## Whether a stage point is on it (its box; the picture's opaque pixels with hitTest pixels)
func hits_point(px: float, py: float) -> bool:
	if not visible or not pickable:
		return false
	var lp: Vector2 = local_transform().affine_inverse() * Vector2(px, py)
	var hw := width() / 2
	var hh := height() / 2
	if lp.x < -hw or lp.x >= hw or lp.y < -hh or lp.y >= hh:
		return false
	if not hit_pixels:
		return true
	var t := picture()
	if t == null:
		return fill.a > 0
	var img := t.get_image()
	if img == null:
		return true
	var ix := int(floor((lp.x + hw) / maxf(1e-9, width()) * img.get_width()))
	var iy := int(floor((lp.y + hh) / maxf(1e-9, height()) * img.get_height()))
	if ix < 0 or iy < 0 or ix >= img.get_width() or iy >= img.get_height():
		return false
	return img.get_pixel(ix, iy).a > 0


## The stage pixels it covers (left, top, right, bottom): its rectangle turned and scaled, floor and ceil (OSprite.bounds)
func stage_bounds() -> PackedFloat64Array:
	var hw := width() / 2
	var hh := height() / 2
	var l := floor(x - hw)
	var t := floor(y - hh)
	var r := ceil(x + hw)
	var b := ceil(y + hh)
	if turn == 0 and scale_x == 1 and scale_y == 1 and not flip_h and not flip_v:
		return PackedFloat64Array([l, t, r, b])
	var m := local_transform()
	var o := Vector2(x, y)
	var pts := [m * (Vector2(l, t) - o), m * (Vector2(r, t) - o), m * (Vector2(l, b) - o), m * (Vector2(r, b) - o)]
	var minx := INF
	var miny := INF
	var maxx := -INF
	var maxy := -INF
	for p in pts:
		minx = minf(minx, p.x)
		miny = minf(miny, p.y)
		maxx = maxf(maxx, p.x)
		maxy = maxf(maxy, p.y)
	return PackedFloat64Array([floor(minx), floor(miny), ceil(maxx), ceil(maxy)])


# ---------------------------------------------------------------------------------------------- properties (§3.1)

## A number as sprites give them (ONode3D.num): rounded to 4 decimals, a whole number without a point, no -0
static func num(v: float) -> String:
	if is_nan(v) or is_inf(v):
		return "0"
	var s := v * 10000.0
	var f := floor(s)
	var k := int(f) + (1 if s - f >= 0.5 else 0)
	if k == 0:
		return "0"
	var neg := k < 0
	var a := -k if neg else k
	var whole := a / 10000
	var frac := a % 10000
	var t := str(whole)
	if frac != 0:
		var d := "%04d" % frac
		while d.ends_with("0"):
			d = d.substr(0, d.length() - 1)
		t += "." + d
	return ("-" if neg else "") + t


static func _unquote(v: String) -> String:
	return v.substr(1, v.length() - 2) if v.length() > 1 and v.begins_with("\"") and v.ends_with("\"") else v


## A property's value, or null when it is not one of a sprite's (name, id: the runtime's)
func property(p: String) -> Variant:
	match p:
		"loc", "location":
			return num(x) + "," + num(y)
		"width":
			return num(width())
		"height":
			return num(height())
		"rect", "rectangle":
			var hw := width() / 2
			var hh := height() / 2
			return num(x - hw) + "," + num(y - hh) + "," + num(x + hw) + "," + num(y + hh)
		"left":
			return num(x - width() / 2)
		"top":
			return num(y - height() / 2)
		"right":
			return num(x + width() / 2)
		"bottom":
			return num(y + height() / 2)
		"topleft":
			return num(x - width() / 2) + "," + num(y - height() / 2)
		"bottomright":
			return num(x + width() / 2) + "," + num(y + height() / 2)
		"rotation":
			return num(turn)
		"scale":
			return num(scale_x) if scale_x == scale_y else num(scale_x) + "," + num(scale_y)
		"fliph":
			return "true" if flip_h else "false"
		"flipv":
			return "true" if flip_v else "false"
		"opacity":
			return num(opacity)
		"blendingmode":
			return "copy" if blending_mode == "" else blending_mode
		"visible":
			return "true" if visible else "false"
		"depth":
			return num(depth)
		"icon":
			return icon
		"animation":
			return animation
		"frame":
			var a: HZAnimation = null if animation == "" else HZ.game.animation(animation)
			return "1" if a == null else str(a.shown(self) + 1)
		"animationrate":
			return num(animation_rate) if animation_rate > 0 else ""
		"looping":
			return "true" if looping else "false"
		"fill":
			if fill.a <= 0:
				return ""
			return "%d,%d,%d" % [fill.r8, fill.g8, fill.b8]
		"region":
			if region.size() != 4:
				return ""
			return num(region[0]) + "," + num(region[1]) + "," + num(region[2]) + "," + num(region[3])
		"tint":
			if tint.a <= 0:
				return ""
			return "%d,%d,%d" % [tint.r8, tint.g8, tint.b8]
		"keycolor":
			return "\n".join(key_colors)
		"keytolerance":
			return str(key_tolerance)
		"keyfeather":
			return str(key_feather)
		"velocity":
			return num(vx) + "," + num(vy)
		"group":
			return ",".join(groups)
		"hitbox":
			if hit_box.size() != 4:
				return ""
			return num(hit_box[0]) + "," + num(hit_box[1]) + "," + num(hit_box[2]) + "," + num(hit_box[3])
		"hittest":
			return "pixels" if hit_pixels else "box"
		"hitshape":
			return "circle" if hit_circle else "box"
		"pickable":
			return "true" if pickable else "false"
		"smooth":
			return "true" if smooth else "false"
		"number":
			# (among its owner's sprites: the layers and emitters in the same node are not counted)
			return str(HZ.game.sprites_of(owner_layer()).find(self) + 1)
		"spawned":
			return "true" if spawned else "false"
		"template":
			return HZ.game.template_name(template_id)
		"offscreen":
			return "delete" if offscreen_delete else "keep"
		"offscreenmargin":
			return num(offscreen_margin)
		"tilecollide":
			return "solid" if tile_collide else "none"
		"walkspeed":
			return num(walk_speed)
		"walkways":
			return "free" if walk_ways == 0 else str(walk_ways)
		"walking":
			return "true" if HZ.walks.walking(self) else "false"
		"walkdirection":
			return walk_direction
		"walkanimation":
			return walk_animation
		"idleanimation":
			return idle_animation
		"obstacle":
			return "true" if obstacle else "false"
		"tilecontacts":
			var out: PackedStringArray = []
			if tile_contacts & LEFT:
				out.append("left")
			if tile_contacts & RIGHT:
				out.append("right")
			if tile_contacts & UP:
				out.append("top")
			if tile_contacts & DOWN:
				out.append("bottom")
			return ",".join(out)
	return null


static func _number(v: String) -> Variant:
	var t := v.strip_edges()
	return t.to_float() if t.is_valid_float() else null


static func _numbers(v: String, count: int) -> Variant:
	var it := v.split(",")
	if it.size() != count:
		return null
	var out := PackedFloat64Array()
	for s in it:
		var n = _number(s)
		if n == null:
			return null
		out.append(n)
	return out


## Sets a property: "" when done, null when it is not one of a sprite's, else the error's text
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"name":
			hz_name = v
			return ""
		"loc", "location":
			var n = _numbers(v, 2)
			if n == null:
				return HZ._t("%s requires 2 numbers", "%s には 2 つの数が要ります") % p
			x = n[0]
			y = n[1]
			return ""
		"width", "height":
			var n = _number(v)
			if n == null:
				return HZ._t("%s requires a number", "%sには数値が必要です") % p
			if p == "width":
				w = maxf(0.0, n)
			else:
				h = maxf(0.0, n)
			return ""
		"rect", "rectangle":
			var n = _numbers(v, 4)
			if n == null:
				return HZ._t("%s requires 4 numbers", "%s には 4 つの数が要ります") % p
			w = absf(n[2] - n[0])
			h = absf(n[3] - n[1])
			x = (n[0] + n[2]) / 2
			y = (n[1] + n[3]) / 2
			return ""
		"left", "top", "right", "bottom":
			var n = _number(v)
			if n == null:
				return HZ._t("%s requires a number", "%sには数値が必要です") % p
			match p:
				"left":
					x = n + width() / 2
				"top":
					y = n + height() / 2
				"right":
					x = n - width() / 2
				"bottom":
					y = n - height() / 2
			return ""
		"topleft", "bottomright":
			var n = _numbers(v, 2)
			if n == null:
				return HZ._t("%s requires 2 numbers", "%s には 2 つの数が要ります") % p
			if p == "topleft":
				x = n[0] + width() / 2
				y = n[1] + height() / 2
			else:
				x = n[0] - width() / 2
				y = n[1] - height() / 2
			return ""
		"rotation", "opacity", "depth", "offscreenmargin", "animationrate", "frame":
			if v == "" and p in ["animationrate", "frame"]:
				if p == "frame":
					frame = 0
				else:
					animation_rate = 0
				return ""
			var n = _number(v)
			if n == null:
				return HZ._t("%s requires a number", "%sには数値が必要です") % p
			match p:
				"rotation":
					turn = n
				"opacity":
					opacity = clampf(n, 0, 100)
				"depth":
					depth = n
					HZ.game.depth_changed()
				"offscreenmargin":
					offscreen_margin = maxf(0, n)
				"animationrate":
					animation_rate = maxf(0, n)
				"frame":
					frame = maxi(0, int(round(n)))
			return ""
		"scale":
			if v.split(",").size() == 1:
				var n = _number(v)
				if n == null:
					return HZ._t("%s requires a number", "%sには数値が必要です") % p
				scale_x = n
				scale_y = n
			else:
				var n = _numbers(v, 2)
				if n == null:
					return HZ._t("%s requires 2 numbers", "%s には 2 つの数が要ります") % p
				scale_x = n[0]
				scale_y = n[1]
			return ""
		"walkspeed":
			var n = _number(v)
			if n == null:
				return HZ._t("%s requires a number", "%sには数値が必要です") % p
			if not n > 0 or is_inf(n):
				return HZ._t("%s must be above 0", "%s は 0 より大きくしてください") % "walkSpeed"
			if n != walk_speed:
				HZ.walks.speed(self, n)
			return ""
		"walkways": # (the next walk2D, or a new way on the way, goes by it)
			if v.to_lower() == "free" or v == "":
				walk_ways = 0
			elif v == "8" or v == "4":
				walk_ways = v.to_int()
			else:
				return HZ._t("walkWays is free, 8 or 4", "walkWays は free、8、4 のどれかです")
			return ""
		"walking":
			var b := v.to_lower()
			if b != "true" and b != "false":
				return HZ._t("%s must be true or false", "%s は true か false にしてください") % p
			if b == "false":
				HZ.walks.stop(self)
			elif not HZ.walks.walking(self):
				return HZ._t("Use walk2D sprite … to … to set it walking", "歩かせるには walk2D sprite … to … と書いてください")
			return ""
		"walkdirection":
			return HZ._t("Can't set the walkDirection of a sprite", "スプライトの walkDirection は設定できません")
		"walkanimation": # (from the next walk2D or turn on)
			walk_animation = _unquote(v)
			return ""
		"idleanimation":
			idle_animation = _unquote(v)
			return ""
		"fliph", "flipv", "visible", "looping", "pickable", "smooth", "obstacle":
			var b := v.to_lower()
			if b != "true" and b != "false":
				return HZ._t("%s must be true or false", "%s は true か false にしてください") % p
			var t := b == "true"
			match p:
				"fliph":
					flip_h = t
				"flipv":
					flip_v = t
				"visible":
					visible = t
				"looping":
					looping = t
				"pickable":
					pickable = t
				"smooth":
					smooth = t
				"obstacle":
					obstacle = t
			return ""
		"icon":
			icon = _unquote(v)
			_looked = false
			return ""
		"blendingmode":
			var b := _unquote(v).strip_edges().to_lower()
			if not b in ["copy", "add", "multiply", "screen", "darken", "lighten", "difference"]:
				return HZ._t("Invalid value for property blendingMode of sprite", "スプライトの blendingMode の値が正しくありません")
			blending_mode = "" if b == "copy" else b
			return ""
		"animation":
			animation = _unquote(v)
			animation_time = 0
			frame = 0
			return ""
		"region":
			if v == "":
				region = PackedFloat64Array()
				return ""
			var rn = _numbers(v, 4)
			if rn == null or rn[2] <= rn[0] or rn[3] <= rn[1]:
				return HZ._t("region requires left,top,right,bottom with right > left and bottom > top", "region には 左,上,右,下(右 > 左、下 > 上)が要ります")
			region = rn
			return ""
		"tint":
			if v == "" or v.to_lower() == "none":
				tint = Color(0, 0, 0, 0)
				return ""
			var tc = HZ.game.colour(v)
			if tc == null:
				return HZ._t("%s needs a colour (r,g,b)", "%s には色(r,g,b)が必要です") % p
			tint = Color(0, 0, 0, 0) if tc.r8 == 255 and tc.g8 == 255 and tc.b8 == 255 else tc
			return ""
		"keycolor":
			var ks := PackedStringArray()
			if v != "" and v.to_lower() != "none":
				for one in v.replace(";", "\n").split("\n", false):
					if one.strip_edges() == "":
						continue
					var kc = HZ.game.colour(one.strip_edges())
					if kc == null:
						return HZ._t("%s needs a colour (r,g,b)", "%s には色(r,g,b)が必要です") % p
					var t := "%d,%d,%d" % [kc.r8, kc.g8, kc.b8]
					if not ks.has(t):
						ks.append(t)
			if ks.size() > 8:
				return HZ._t("keyColor takes 1 to 8 colours", "keyColor には 1〜8 個の色が要ります")
			key_colors = ks
			return ""
		"keytolerance", "keyfeather":
			if not v.is_valid_float():
				return HZ._t("%s requires a number", "%sには数値が必要です") % p
			var kn := clampi(int(round(v.to_float())), 0, 255)
			if p == "keytolerance":
				key_tolerance = kn
			else:
				key_feather = kn
			return ""
		"fill":
			if v == "" or v.to_lower() == "none":
				fill = Color(0, 0, 0, 0)
				return ""
			var c = HZ.game.colour(v)
			if c == null:
				return HZ._t("%s needs a colour (r,g,b)", "%s には色(r,g,b)が必要です") % p
			fill = c
			return ""
		"velocity":
			var n = _numbers(v, 2)
			if n == null:
				return HZ._t("%s requires 2 numbers", "%s には 2 つの数が要ります") % p
			vx = n[0]
			vy = n[1]
			return ""
		"group":
			var g := PackedStringArray()
			for s in v.split(","):
				var t := s.strip_edges().to_lower()
				if t != "" and not g.has(t):
					g.append(t)
			groups = g
			return ""
		"hitbox":
			if v == "":
				hit_box = PackedFloat64Array()
				return ""
			var n = _numbers(v, 4)
			if n == null:
				return HZ._t("%s requires 4 numbers", "%s には 4 つの数が要ります") % p
			hit_box = n
			return ""
		"hittest":
			if v.to_lower() == "box":
				hit_pixels = false
			elif v.to_lower() == "pixels":
				hit_pixels = true
			else:
				return HZ._t("hitTest is box or pixels", "hitTest は box か pixels です")
			return ""
		"hitshape":
			if v.to_lower() == "box":
				hit_circle = false
			elif v.to_lower() == "circle":
				hit_circle = true
			else:
				return HZ._t("hitShape is box or circle", "hitShape は box か circle です")
			return ""
		"number", "spawned":
			return HZ._t("%s cannot be set", "%s は変えられません") % p
		"template":
			if v == "":
				template_id = 0
				return ""
			var t: int = HZ.game.template_id_of(v)
			if t == 0:
				return HZ._t("No such template2D: %s", "その template2D はありません: %s") % v
			template_id = t
			return ""
		"offscreen":
			if v.to_lower() == "delete":
				offscreen_delete = true
			elif v.to_lower() == "keep":
				offscreen_delete = false
			else:
				return HZ._t("offscreen is keep or delete", "offscreen は keep か delete です")
			return ""
		"tilecollide":
			var t := v.to_lower()
			if t == "solid" or t == "true":
				tile_collide = true
			elif t == "none" or t == "false" or t == "":
				tile_collide = false
				tile_contacts = 0
			else:
				return HZ._t("tileCollide is solid or none", "tileCollide は solid か none")
			return ""
		"tilecontacts":
			return HZ._t("Can't set the tileContacts of a sprite", "スプライトの tileContacts は設定できません")
	return null


## What OSprite.copy copies to another sprite (a template2D's sprite, one made from it): the properties, visible and the
## properties scripts gave it; not its id, its name, its scripts, the template it is made from, and where it is playing
const _NOT_COPIED := ["hz_id", "hz_name", "template_id"]


func copy_values_to(s: HZSprite) -> void:
	for pr in get_property_list():
		if pr.usage & PROPERTY_USAGE_SCRIPT_VARIABLE and pr.usage & PROPERTY_USAGE_STORAGE and not pr.name in _NOT_COPIED \
				and pr.name in s:
			var v: Variant = get(pr.name)
			s.set(pr.name, v.duplicate() if typeof(v) >= TYPE_ARRAY else v)
	s.visible = visible
	if has_meta(&"hz_user_props"):
		s.set_meta(&"hz_user_props", (get_meta(&"hz_user_props") as Dictionary).duplicate())
	for k in [&"hz_state_saved", &"hz_states_saved", &"hz_statetimeout_saved"]:
		if has_meta(k):
			s.set_meta(k, get_meta(k))
	HZStates.copied(self, s) # (its state and states: STATE-MACHINE-SPEC-ja.md §3.2)


## Its owner: the card or background node whose Sprites node holds it
func owner_layer() -> Node:
	var p := get_parent()
	return p.get_parent() if p != null else null
