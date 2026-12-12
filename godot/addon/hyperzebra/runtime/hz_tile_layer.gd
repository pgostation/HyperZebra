@tool
class_name HZTileLayer
extends Node2D
## A tile layer of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.2), as HyperZebra's OTileLayer: a grid of
## cells, each a tile number of its tileset (0: empty; the top three bits flip it as Tiled does), in the sprite layer among
## the sprites by depth, moved by the layer's scroll (times its parallax) and zoom with them. Its top left is at origin
## (stage pixels); a cell is the tileset's tile size. Its node is a child of its owner's "Sprites" node.

const FLIP_H := 0x80000000
const FLIP_V := 0x40000000
const FLIP_D := 0x20000000
const TILE := 0x0FFFFFFF
const MAX_CELLS := 1 << 24

@export var hz_id: int = 0
@export var hz_name: String = ""
@export var depth: float = 0.0
## the tileset's id (HZTileset)
@export var tileset_id: int = 0
@export var cols: int = 0
@export var rows: int = 0
## the cells, a row after another (Java ints: a flipped tile is negative here)
@export var cells: PackedInt32Array = PackedInt32Array()
@export var origin_x: float = 0.0
@export var origin_y: float = 0.0
@export var opacity: float = 100.0
@export var parallax_x: float = 1.0
@export var parallax_y: float = 1.0
@export var locked: bool = false
## the columns of the TileSet the export wrote for its tileset (0: its cells are in cells, it has no "Tiles" child)
@export var atlas_columns: int = 0
var dead := false
## a change to its cells
var revision := 0

const PROPERTIES := ["name", "id", "tileset", "size", "origin", "depth", "visible", "opacity", "cells", "rect", "rectangle",
	"cellsize", "tilecount", "number", "locked", "parallax"]


static func _num(v: float) -> String:
	return HZSprite.num(v)


func _enter_tree() -> void:
	if not Engine.is_editor_hint():
		_take_tiles()


## The cells as drawn in Godot's editor (GODOT-INTEROP-SPEC-ja.md §9.1): its "Tiles" TileMapLayer read into cells, then let
## go (the layer draws with HyperZebra's computation). Tile n is at atlas ((n-1) % atlas_columns, (n-1) / atlas_columns);
## a cell's FLIP_H, FLIP_V and TRANSPOSE are Tiled's flips. A cell left of or above the layer is left out; one right of or
## below it makes the layer that much larger (as GodotReturn brings it back).
func _take_tiles() -> void:
	var t := get_node_or_null("Tiles")
	if t == null or not (t is TileMapLayer):
		return
	remove_child(t)
	t.queue_free()
	if atlas_columns <= 0:
		return
	var b: PackedByteArray = t.get("tile_map_data")
	var got: Array = cells_of_map(b, atlas_columns)
	var c := cols
	var r := rows
	for g in got:
		c = maxi(c, g[0] + 1)
		r = maxi(r, g[1] + 1)
	if c * r > MAX_CELLS:
		return
	cols = c
	rows = r
	cells = PackedInt32Array()
	cells.resize(c * r)
	for g in got:
		cells[g[1] * c + g[0]] = g[2]
	changed()


## A TileMapLayer's tile_map_data (Godot 4.3: format 0, then 12 bytes a cell) as [column, row, value] (Java's int), the
## cells left of or above the layer left out
static func cells_of_map(b: PackedByteArray, columns: int) -> Array:
	var out := []
	if b.size() < 2 or b.decode_u16(0) != 0:
		return out
	var at := 2
	while at + 12 <= b.size():
		var x := b.decode_s16(at)
		var y := b.decode_s16(at + 2)
		var src := b.decode_u16(at + 4)
		var alt := b.decode_u16(at + 10)
		var n := b.decode_u16(at + 8) * columns + b.decode_u16(at + 6) + 1
		at += 12
		if src == 0xFFFF or x < 0 or y < 0:
			continue
		var v := n
		if alt & (1 << 12):
			v |= FLIP_H
		if alt & (1 << 13):
			v |= FLIP_V
		if alt & (1 << 14):
			v |= FLIP_D
		out.append([x, y, _int32(v)])
	return out


func _e(en: String, ja: String) -> String:
	return HZ._t(en, ja) if not Engine.is_editor_hint() else en


func tileset() -> HZTileset:
	if Engine.is_editor_hint():
		return null
	return HZ.game.tileset_by_id(tileset_id)


func short_name() -> String:
	return "tileLayer2D id %d" % hz_id if hz_name == "" else "tileLayer2D \"" + hz_name + "\""


## A cell's value (outside: 0), as Java's int
func cell(c: int, r: int) -> int:
	if c < 0 or r < 0 or c >= cols or r >= rows:
		return 0
	return cells[r * cols + c]


## Sets a cell (outside: nothing); whether it changed
func set_cell(c: int, r: int, v: int) -> bool:
	if c < 0 or r < 0 or c >= cols or r >= rows:
		return false
	var i := r * cols + c
	var j := _int32(v)
	if cells[i] == j:
		return false
	cells[i] = j
	return true


## An unsigned 32-bit value as Java's int
static func _int32(v: int) -> int:
	v &= 0xFFFFFFFF
	return v - 0x100000000 if v >= 0x80000000 else v


func changed() -> void:
	revision += 1


## A property as text (OTileLayer.property); null: not one of a tile layer's
func property(p: String) -> Variant:
	var ts := tileset()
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
					if k is HZTileLayer and not k.dead:
						n += 1
						if k == self:
							return str(n)
			return "0"
		"tileset":
			return "" if ts == null else (str(ts.id) if ts.name == "" else ts.name)
		"size":
			return "%d,%d" % [cols, rows]
		"origin":
			return _num(origin_x) + "," + _num(origin_y)
		"depth":
			return _num(depth)
		"visible":
			return "true" if visible else "false"
		"opacity":
			return _num(opacity)
		"cells":
			return cells_text(0, 0, cols - 1, rows - 1)
		"cellsize":
			return "" if ts == null else "%d,%d" % [ts.tile_w, ts.tile_h]
		"rect", "rectangle":
			var tw := 0 if ts == null else ts.tile_w
			var th := 0 if ts == null else ts.tile_h
			return _num(origin_x) + "," + _num(origin_y) + "," + _num(origin_x + float(cols) * tw) + "," + _num(origin_y + float(rows) * th)
		"tilecount":
			var n := 0
			for v in cells:
				if v != 0:
					n += 1
			return str(n)
		"locked":
			return "true" if locked else "false"
		"parallax":
			return HZPictureLayer2D.parallax_text(parallax_x, parallax_y)
	return null


## Sets a property from text (OTileLayer.setProperty): "" when set, why not, or null when it is none of a tile layer's
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"name":
			hz_name = v
		"tileset":
			var t: HZTileset = HZ.game.find_tileset(v)
			if t == null:
				return _e("No such tileset2D: %s", "その tileset2D はない: %s") % v
			tileset_id = t.id
		"size":
			var it := v.split(",")
			if it.size() != 2:
				return _e("%s requires %s numbers", "%sには%sつの数値が必要です") % ["size", "2"]
			var c = HZTileset.integer(it[0])
			var r = HZTileset.integer(it[1])
			if c == null or r == null:
				return _e("%s requires a number", "%sには数値が必要です") % "size"
			var why := resize(c, r)
			if why != "":
				return why
		"origin":
			var it := v.split(",")
			if it.size() != 2 or not it[0].strip_edges().is_valid_float() or not it[1].strip_edges().is_valid_float():
				return _e("%s requires %s numbers", "%sには%sつの数値が必要です") % ["origin", "2"]
			origin_x = it[0].strip_edges().to_float()
			origin_y = it[1].strip_edges().to_float()
		"depth", "opacity":
			if not v.is_valid_float():
				return _e("%s requires a number", "%sには数値が必要です") % p
			if p == "depth":
				depth = v.to_float()
			else:
				opacity = clampf(v.to_float(), 0, 100)
		"visible":
			visible = v.to_lower() == "true"
		"cells":
			var why := set_cells_text(v)
			if why != "":
				return why
		"locked":
			locked = v.to_lower() == "true"
			return ""
		"parallax":
			var f = HZPictureLayer2D.parallax_of(v)
			if f == null:
				return _e("parallax is a number or two (x,y): %s", "parallax は数 1 つか 2 つ(x,y)です: %s") % v
			parallax_x = f[0]
			parallax_y = f[1]
		_:
			return null
	changed()
	return ""


func resize(c: int, r: int) -> String:
	if c < 0 or r < 0 or c * r > MAX_CELLS:
		return _e("A tile layer has at most %s cells", "タイル層のセルは %s 個まで") % str(MAX_CELLS)
	var n := PackedInt32Array()
	n.resize(c * r)
	for y in mini(r, rows):
		for x in mini(c, cols):
			n[y * c + x] = cells[y * cols + x]
	cells = n
	cols = c
	rows = r
	changed()
	return ""


## Cells c0..c1, r0..r1 as text: a line a row, the tiles apart by commas (flipped tiles as Tiled writes them)
func cells_text(c0: int, r0: int, c1: int, r1: int) -> String:
	var lines: PackedStringArray = []
	for r in range(maxi(0, r0), mini(rows - 1, r1) + 1):
		var row: PackedStringArray = []
		for c in range(maxi(0, c0), mini(cols - 1, c1) + 1):
			row.append(str(cells[r * cols + c] & 0xFFFFFFFF))
		lines.append(",".join(row))
	return "\n".join(lines)


## Sets every cell from text as cells_text writes it; the layer takes the text's size when it is empty, else keeps its own
func set_cells_text(text: String) -> String:
	var lines: PackedStringArray = [] if text == "" else text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
	var n := lines.size()
	while n > 0 and lines[n - 1].strip_edges() == "":
		n -= 1
	var width := 0
	var read: Array = []
	for r in n:
		var line := lines[r].strip_edges()
		if line.ends_with(","):
			line = line.substr(0, line.length() - 1)
		var it: PackedStringArray = [] if line == "" else line.split(",")
		var row := PackedInt32Array()
		for t in it:
			var v = tile_value(t)
			if v is String:
				return v
			row.append(_int32(v))
		read.append(row)
		width = maxi(width, it.size())
	if cols == 0 or rows == 0:
		if width * n > MAX_CELLS:
			return _e("A tile layer has at most %s cells", "タイル層のセルは %s 個まで") % str(MAX_CELLS)
		cols = width
		rows = n
		cells = PackedInt32Array()
		cells.resize(cols * rows)
	cells.fill(0)
	for r in mini(n, rows):
		var row: PackedInt32Array = read[r]
		for c in mini(row.size(), cols):
			cells[r * cols + c] = row[c]
	changed()
	return ""


## A tile number as text (OTileLayer.tileValue): its value (0 to 2^32-1), or why not
static func tile_value(t: String) -> Variant:
	var s := t.strip_edges()
	if s == "":
		return 0
	var v := -1
	if s.contains("."):
		if s.is_valid_float():
			v = int(floor(s.to_float() + 0.5))
	elif s.is_valid_int() and s.length() < 19:
		v = s.to_int()
	if v < 0 or v > 0xFFFFFFFF:
		return HZ._t("Not a tile number: %s", "タイル番号ではない: %s") % s
	return v


## The stage rectangle of a cell (left, top, right, bottom)
func cell_rect(c: int, r: int) -> PackedFloat64Array:
	var ts := tileset()
	var tw := 16 if ts == null else ts.tile_w
	var th := 16 if ts == null else ts.tile_h
	var x := origin_x + float(c) * tw
	var y := origin_y + float(r) * th
	return PackedFloat64Array([x, y, x + tw, y + th])


## The cell at a stage point (col, row; may be outside the layer)
func cell_at(x: float, y: float) -> Vector2i:
	var ts := tileset()
	var tw := 16 if ts == null else ts.tile_w
	var th := 16 if ts == null else ts.tile_h
	return Vector2i(int(floor((x - origin_x) / tw)), int(floor((y - origin_y) / th)))
