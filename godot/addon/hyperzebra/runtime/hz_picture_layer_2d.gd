@tool
class_name HZPictureLayer2D
extends Node2D
## A picture layer of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3), as HyperZebra's OPictureLayer: one
## picture of the stack (an icon, colour icon or picture resource, or a picture file, by name or id) drawn by the sprite layer
## among the sprites by depth, repeated across (x), down (y), both (xy) or not (none) from its origin. It moves with the
## layer's scroll times its parallax and flows by its scrollSpeed (pixels a second) while the game runs. Its node is a child
## of its owner's "Sprites" node.

@export var hz_id: int = 0
@export var hz_name: String = ""
@export var depth: float = 0.0
@export var picture: String = ""
## none, x, y or xy
@export var repeat: String = "none"
@export var origin_x: float = 0.0
@export var origin_y: float = 0.0
@export var opacity: float = 100.0
@export var parallax_x: float = 1.0
@export var parallax_y: float = 1.0
@export var scroll_speed_x: float = 0.0
@export var scroll_speed_y: float = 0.0
## how far it has flowed by its scrollSpeed (a playing state: not kept)
var flow_x := 0.0
var flow_y := 0.0
var dead := false

## The properties (lower case) of a picture layer
const PROPERTIES := ["name", "id", "number", "picture", "repeat", "origin", "depth", "opacity", "visible", "parallax",
	"scrollspeed", "size", "rect", "rectangle"]


static func _num(v: float) -> String:
	return HZSprite.num(v)


func _e(en: String, ja: String) -> String:
	return HZ._t(en, ja) if not Engine.is_editor_hint() else en


## Its picture (null: none)
func texture() -> Texture2D:
	if picture == "" or Engine.is_editor_hint():
		return null
	return HZ.game.picture_texture(picture)


## Its picture's width and height (0,0: none)
func picture_size() -> Vector2i:
	var t := texture()
	return Vector2i.ZERO if t == null else Vector2i(t.get_width(), t.get_height())


static func parallax_text(x: float, y: float) -> String:
	return _num(x) if x == y else _num(x) + "," + _num(y)


## "x" or "x,y" within ±10 (OTileLayer.parallax), else null
static func parallax_of(v: String) -> Variant:
	var it := v.strip_edges().split(",")
	if it.size() > 2 or not it[0].strip_edges().is_valid_float() or (it.size() == 2 and not it[1].strip_edges().is_valid_float()):
		return null
	var x := it[0].strip_edges().to_float()
	var y := it[1].strip_edges().to_float() if it.size() == 2 else x
	if not (absf(x) <= 10 and absf(y) <= 10):
		return null
	return [x, y]


## A property as text (OPictureLayer.property); null: not one of a picture layer's
func property(p: String) -> Variant:
	match p:
		"name", "short name":
			return hz_name
		"id":
			return str(hz_id)
		"number":
			var o := get_parent()
			var n := 0
			if o != null:
				for k in o.get_children():
					if k is HZPictureLayer2D and not k.dead:
						n += 1
						if k == self:
							return str(n)
			return "0"
		"picture":
			return picture
		"repeat":
			return repeat
		"origin":
			return _num(origin_x) + "," + _num(origin_y)
		"depth":
			return _num(depth)
		"opacity":
			return _num(opacity)
		"visible":
			return "true" if visible else "false"
		"parallax":
			return parallax_text(parallax_x, parallax_y)
		"scrollspeed":
			return _num(scroll_speed_x) + "," + _num(scroll_speed_y)
		"size":
			var wh := picture_size()
			return "%d,%d" % [wh.x, wh.y]
		"rect", "rectangle":
			var wh := picture_size()
			return _num(origin_x) + "," + _num(origin_y) + "," + _num(origin_x + wh.x) + "," + _num(origin_y + wh.y)
	return null


## Sets a property from text (OPictureLayer.setProperty): "" when set, why not, or null when it is none of a picture layer's
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"name":
			hz_name = v
		"picture":
			picture = v
		"repeat":
			var r := v.to_lower()
			if r == "" or r == "false":
				r = "none"
			if r in ["yx", "true", "both"]:
				r = "xy"
			if not (r in ["none", "x", "y", "xy"]):
				return _e("repeat is none, x, y or xy", "repeat は none・x・y・xy のどれかです")
			repeat = r
		"origin", "scrollspeed":
			var it := v.split(",")
			var nm := "origin" if p == "origin" else "scrollSpeed"
			if it.size() != 2 or not it[0].strip_edges().is_valid_float() or not it[1].strip_edges().is_valid_float():
				return _e("%s requires %s numbers", "%sには%sつの数値が必要です") % [nm, "2"]
			if p == "origin":
				origin_x = it[0].strip_edges().to_float()
				origin_y = it[1].strip_edges().to_float()
			else:
				scroll_speed_x = it[0].strip_edges().to_float()
				scroll_speed_y = it[1].strip_edges().to_float()
		"depth", "opacity":
			if not v.is_valid_float():
				return _e("%s requires a number", "%sには数値が必要です") % p
			if p == "depth":
				depth = v.to_float()
			else:
				opacity = clampf(v.to_float(), 0, 100)
		"visible":
			visible = v.to_lower() == "true"
		"parallax":
			var f = parallax_of(v)
			if f == null:
				return _e("parallax is a number or two (x,y): %s", "parallax は数 1 つか 2 つ(x,y)です: %s") % v
			parallax_x = f[0]
			parallax_y = f[1]
		_:
			return null
	return ""


## A game step of dt seconds (PictureLayers.step): it flows by its scrollSpeed, kept within one picture where it repeats
func step(dt: float) -> bool:
	if scroll_speed_x == 0 and scroll_speed_y == 0:
		return false
	var wh := picture_size()
	flow_x += scroll_speed_x * dt
	flow_y += scroll_speed_y * dt
	if wh.x > 0 and repeat.contains("x"):
		flow_x = fmod(flow_x, wh.x)
	if wh.y > 0 and repeat.contains("y"):
		flow_y = fmod(flow_y, wh.y)
	return visible


## Where its copies of the picture go on the card now (PictureLayers.pieces): Rect2s in card pixels
func pieces(card_size: Vector2i, x0: float, y0: float, z: float) -> Array:
	var out: Array = []
	var t := texture()
	if t == null or not visible or opacity <= 0 or t.get_width() == 0 or t.get_height() == 0:
		return out
	var w := t.get_width() * z
	var h := t.get_height() * z
	var rx := repeat.contains("x")
	var ry := repeat.contains("y")
	var i0 := 0
	var i1 := 0
	var j0 := 0
	var j1 := 0
	if rx:
		i0 = int(floor(-x0 / w))
		i1 = int(floor((card_size.x - x0) / w))
	if ry:
		j0 = int(floor(-y0 / h))
		j1 = int(floor((card_size.y - y0) / h))
	if (i1 - i0 + 1) * (j1 - j0 + 1) > 100000:
		return out
	for j in range(j0, j1 + 1):
		for i in range(i0, i1 + 1):
			var ax := _round(x0 + i * w)
			var bx := _round(x0 + (i + 1) * w)
			var ay := _round(y0 + j * h)
			var by := _round(y0 + (j + 1) * h)
			if bx <= 0 or by <= 0 or ax >= card_size.x or ay >= card_size.y:
				continue
			out.append(Rect2(ax, ay, bx - ax, by - ay))
	return out


## Java's Math.round: half up
static func _round(v: float) -> int:
	return int(floor(v + 0.5))
