class_name HZTileset
extends RefCounted
## A tileset of the stack (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.1), as HyperZebra's OTileset: one picture (an icon, colour
## icon or picture resource, or a picture file, by name or id) cut into a grid of tiles numbered 1, 2, 3… from the top left
## (0 is no tile), and each tile's properties: solid (a wall on every side), platform (stood on from above only), type (the
## name spriteHitTile tells), frames and rate (an animated tile), and any others of the author's. HyperZebra writes the
## stack's tilesets into stack.tres (HZStackData.tilesets_json); the runtime makes one of these of each (HZGame.tilesets).

var id := 0
var name := ""
var picture := ""
var tile_w := 16
var tile_h := 16
var spacing := 0
var margin := 0
## tile number → its properties (lower-case names → values as set), in the order they were set
var tiles := {}
## the autotile terrains: [name, kind (16 or 47), PackedInt32Array of tiles]
var terrains: Array = []
## a change to what it shows (the layers draw again)
var revision := 0
## it came with the export (a card not shown yet may have a layer of it); false: a script made it (create tileset2D)
var exported := false

const PROPERTIES := ["name", "id", "picture", "tilesize", "spacing", "margin", "tilecount", "columns", "terrains"]


## One from the stack data's JSON object
static func from_dict(d: Dictionary) -> HZTileset:
	var t := HZTileset.new()
	t.exported = true
	t.id = int(d.get("id", 0))
	t.name = str(d.get("name", ""))
	t.picture = str(d.get("picture", ""))
	var ts: Array = d.get("tileSize", [16, 16])
	t.tile_w = maxi(1, int(ts[0]))
	t.tile_h = maxi(1, int(ts[ts.size() - 1]))
	t.spacing = maxi(0, int(d.get("spacing", 0)))
	t.margin = maxi(0, int(d.get("margin", 0)))
	var tl: Dictionary = d.get("tiles", {})
	for k in tl:
		var m := {}
		var props: Dictionary = tl[k]
		for p in props:
			m[str(p)] = str(props[p])
		t.tiles[int(k)] = m
	for tr in d.get("terrains", []):
		var ns := PackedInt32Array()
		for n in tr[2]:
			ns.append(int(n))
		t.terrains.append([str(tr[0]), int(tr[1]), ns])
	return t


func _e(en: String, ja: String) -> String:
	return HZ._t(en, ja)


func short_name() -> String:
	return "tileset2D id %d" % id if name == "" else "tileset2D \"" + name + "\""


## A tile's property ("" when it has none); solid and platform read "true"/"false"
func tile_property(n: int, p: String) -> String:
	var m = tiles.get(n)
	if m != null and m.has(p):
		return m[p]
	return "false" if p == "solid" or p == "platform" else ""


func set_tile_property(n: int, p: String, v: String) -> void:
	if not tiles.has(n):
		tiles[n] = {}
	var m: Dictionary = tiles[n]
	var sp := p == "solid" or p == "platform"
	if v == "" or (sp and v.to_lower() == "false"):
		m.erase(p)
	else:
		m[p] = "true" if sp else v
	if m.is_empty():
		tiles.erase(n)
	revision += 1


func solid(n: int) -> bool:
	var m = tiles.get(n)
	return m != null and m.get("solid", "") == "true"


func platform(n: int) -> bool:
	var m = tiles.get(n)
	return m != null and m.get("platform", "") == "true"


func type(n: int) -> String:
	var m = tiles.get(n)
	return "" if m == null else str(m.get("type", ""))


## Whether any tile has solid, platform or type (its layers count for the sprites' collisions)
func any_hits() -> bool:
	for m in tiles.values():
		if m.has("solid") or m.has("platform") or m.has("type"):
			return true
	return false


## What a tile costs to walk on (walk2D: 1 as usual, 3 as three times as far, 0 not at all); -1: it says nothing (OTileset.walkCost)
func walk_cost(n: int) -> float:
	var m = tiles.get(n)
	var v: String = "" if m == null else str(m.get("walkcost", "")).strip_edges()
	if not v.is_valid_float():
		return -1.0
	var c := v.to_float()
	return -1.0 if not c >= 0 else (0.0 if c == 0 else maxf(0.01, minf(1000, c)))


## Whether its layers count for walk2D: they stop sprites, or a tile has a walkCost
func any_ground() -> bool:
	if any_hits():
		return true
	for m in tiles.values():
		if m.has("walkcost"):
			return true
	return false


## Whether a tile animates (frames)
func animated() -> bool:
	for m in tiles.values():
		if m.has("frames"):
			return true
	return false


## Its picture (null: none)
func texture() -> Texture2D:
	if picture == "" or Engine.is_editor_hint():
		return null
	return HZ.game.picture_texture(picture)


func columns() -> int:
	var p := texture()
	if p == null:
		return 0
	return maxi(0, (p.get_width() - 2 * margin + spacing) / (tile_w + spacing))


func tile_count() -> int:
	var p := texture()
	if p == null:
		return 0
	var rows := maxi(0, (p.get_height() - 2 * margin + spacing) / (tile_h + spacing))
	return columns() * rows


## A property as text (OTileset.property); null: none of a tileset's
func property(p: String) -> Variant:
	match p:
		"name", "short name":
			return name
		"id":
			return str(id)
		"picture":
			return picture
		"tilesize":
			return "%d,%d" % [tile_w, tile_h]
		"spacing":
			return str(spacing)
		"margin":
			return str(margin)
		"tilecount":
			return str(tile_count())
		"columns":
			return str(columns())
		"terrains":
			var b: PackedStringArray = []
			for t in terrains:
				var ns: PackedStringArray = []
				for n in t[2]:
					ns.append(str(n))
				b.append("%s|%d|%s" % [t[0], t[1], ",".join(ns)])
			return "\n".join(b)
	return null


## A whole number as OTileset.integer reads it (Math.round of a number); null: not one
static func integer(t: String) -> Variant:
	var s := t.strip_edges()
	if not s.is_valid_float():
		return null
	return int(floor(s.to_float() + 0.5))


## Sets a property from text (OTileset.setProperty): "" when set, why not, or null when it is none of a tileset's
func set_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"name":
			name = v
		"picture":
			picture = v
		"tilesize":
			var it := v.split(",")
			if it.size() != 2:
				return _e("%s requires %s numbers", "%sには%sつの数値が必要です") % ["tileSize", "2"]
			var w = integer(it[0])
			var h = integer(it[1])
			if w == null or h == null:
				return _e("%s requires a number", "%sには数値が必要です") % "tileSize"
			if w < 1 or h < 1 or w > 1024 or h > 1024:
				return _e("tileSize is 1 to 1024", "tileSize は 1 から 1024")
			tile_w = w
			tile_h = h
		"spacing", "margin":
			var n = integer(v)
			if n == null:
				return _e("%s requires a number", "%sには数値が必要です") % p
			if p == "spacing":
				spacing = maxi(0, n)
			else:
				margin = maxi(0, n)
		"terrains":
			var list: Array = []
			for line in v.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
				if line.strip_edges() == "":
					continue
				var it := line.split("|")
				if it.size() != 3:
					return _e("A terrain is name|16 or 47|its tiles: %s", "地形は 名前|16 か 47|タイル: %s") % line
				var kind = integer(it[1])
				if kind == null:
					return _e("%s requires a number", "%sには数値が必要です") % "terrains"
				var ns := it[2].split(",")
				if (kind != 16 and kind != 47) or ns.size() != kind:
					return _e("A terrain of %s needs %s tiles: %s", "%s の地形にはタイルが %s 個要る: %s") % [str(kind), str(kind), line]
				var tl := PackedInt32Array()
				for s in ns:
					var n = integer(s)
					if n == null:
						return _e("%s requires a number", "%sには数値が必要です") % "terrains"
					if n < 1:
						return _e("Not a tile number: %s", "タイル番号ではない: %s") % s
					tl.append(n)
				list.append([it[0].strip_edges(), kind, tl])
			terrains = list
		_:
			return null
	revision += 1
	return ""


## The properties of tile n of the tileset (OTile.property): number, name, properties, and each of the tile's
func tile_ref_property(n: int, p: String) -> String:
	if p == "number":
		return str(n)
	if p == "name" or p == "short name":
		return "tile %d" % n
	if p == "properties":
		var b: PackedStringArray = []
		var m = tiles.get(n)
		if m != null:
			for k in m:
				b.append(k + "," + m[k])
		return "\n".join(b)
	return tile_property(n, p)


## Sets a property of tile n (OTile.setProperty): "" when set, why not, or null when the name is not a property name
func set_tile_ref_property(n: int, p: String, value: String) -> Variant:
	if p in ["number", "properties", "name"]:
		return _e("Can't set the %s of a %s" % [p, "tile"], "tile の %s は変えられません" % p)
	if not _custom_name(p):
		return null
	if p == "frames" and value.strip_edges() != "":
		for f in value.split(","):
			var s := f.strip_edges()
			if s == "" or not s.is_valid_int() or s.begins_with("-") or s.begins_with("+"):
				return _e("frames is tile numbers apart by commas", "frames はカンマで区切ったタイル番号")
	if p == "rate" and value.strip_edges() != "" and not value.strip_edges().is_valid_float():
		return _e("%s requires a number", "%sには数値が必要です") % "rate"
	set_tile_property(n, p, value.strip_edges())
	return ""


static var _name_re: RegEx


static func _custom_name(p: String) -> bool:
	if _name_re == null:
		_name_re = RegEx.create_from_string("^[\\p{L}_][\\p{L}\\p{N}_]*$")
	return _name_re.search(p) != null
