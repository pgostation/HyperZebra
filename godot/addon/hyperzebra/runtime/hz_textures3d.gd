@tool
class_name HZTextures3D
extends RefCounted
## A material's texture as scripts set it (HyperZebra's Scene3DTextures, 3D-BASIC-SPEC-ja.md §6.3): "checker size,cells,r1,g1,
## b1,r2,g2,b2" (made: squares of the two colours, the first at the top left), assets/3d/<…>.png or .jpg (a picture kept in
## the stack: stack/files/ in the project), image data a script made (kept for this run under the name HyperZebra gives it:
## assets/3d/<SHA-256 of its bytes>.png), "none". Each picture is made once and kept with how it is sampled.

const COLOUR := 0
const NORMAL := 1
const OCCLUSION := 2
const ROUGHNESS := 3
const MAX_CHECKER := 2048
const MAX_TEXTURE := 8192

static var _made := {}
## image data a script gave, by the name it is kept under
static var _data := {}


## The texture value a script's value stands for (Scene3DTextures.canonical), or {"error": text}
static func canonical(value) -> Variant:
	if value is PackedByteArray:
		return _from_data(value)
	var v := str(value).strip_edges()
	if v.is_empty():
		return ""
	if v.to_lower() == "none":
		return "none"
	if v.to_lower() == "preset":
		return "preset"
	if v.to_lower().begins_with("checker") and (v.length() == 7 or v.substr(7, 1).strip_edges().is_empty()):
		var c = _checker(v.substr(7))
		if c is String:
			return {"error": c}
		var b := "checker "
		for ch in v.substr(7):
			if not ch.strip_edges().is_empty():
				b += ch
		return b
	if v.to_lower().begins_with("noise") and (v.length() == 5 or v.substr(5, 1).strip_edges().is_empty()):
		# (made textures: the pictures the export made of those the stack's text names, the nearest of them for another)
		var known := _noise_text("noise " + v.substr(5).strip_edges())
		if known.is_empty():
			return {"error": HZ._t("This made texture was not made for Godot (only those the stack's text names are): %s" % v,
				"この作るテクスチャは Godot 用に作られていません(スタックの文に書かれた物だけ): %s" % v)}
		return known
	if v.begins_with(HZNode3D.ASSETS) and not v.contains("..") and (v.ends_with(".png") or v.ends_with(".jpg")):
		if _picture(v) == null:
			return {"error": HZ._t("No such texture in the stack: %s" % v, "スタックにそのテクスチャはありません: %s" % v)}
		return v
	# a picture of the stack's by its path (pictures/x.png), else image data as text (bytes as characters)
	if not v.contains("..") and not v.begins_with("/") and v.length() < 1024 and not v.contains("\n"):
		var own := HZNode3D.FILES + v
		if FileAccess.file_exists(own) or ResourceLoader.exists(own):
			var img := _load_image(own)
			if img == null:
				return {"error": HZ._t("Cannot read the texture: %s" % v, "テクスチャを読めません: %s" % v)}
			return _keep(img)
	return _from_data(HZ.bytes_of(str(value)))


static func _from_data(bytes: PackedByteArray) -> Variant:
	var img := Image.new()
	var err := ERR_FILE_UNRECOGNIZED
	if bytes.size() > 8 and bytes[0] == 0x89 and bytes[1] == 0x50:
		err = img.load_png_from_buffer(bytes)
	elif bytes.size() > 2 and bytes[0] == 0xFF and bytes[1] == 0xD8:
		err = img.load_jpg_from_buffer(plain_jpeg(bytes))
	elif bytes.size() > 2 and bytes[0] == 0x42 and bytes[1] == 0x4D:
		err = img.load_bmp_from_buffer(bytes)
	elif bytes.size() > 12 and bytes.slice(8, 12).get_string_from_ascii() == "WEBP":
		err = img.load_webp_from_buffer(bytes)
	elif bytes.size() > 18:
		err = img.load_tga_from_buffer(bytes)
	if err != OK:
		return {"error": HZ._t("A texture is image data, a file, checker … or none", "テクスチャは画像データ、ファイル、checker … か none です")}
	if img.get_width() > MAX_TEXTURE or img.get_height() > MAX_TEXTURE:
		return {"error": HZ._t("A texture can be at most %d pixels across" % MAX_TEXTURE, "テクスチャの幅は %d 画素までです" % MAX_TEXTURE)}
	var png := bytes if bytes.size() > 8 and bytes[0] == 0x89 and bytes[1] == 0x50 else img.save_png_to_buffer()
	var ctx := HashingContext.new()
	ctx.start(HashingContext.HASH_SHA256)
	ctx.update(png)
	var name := HZNode3D.ASSETS + ctx.finish().hex_encode() + ".png"
	_data[name] = img
	return name


static func _keep(img: Image) -> String:
	var png := img.save_png_to_buffer()
	var ctx := HashingContext.new()
	ctx.start(HashingContext.HASH_SHA256)
	ctx.update(png)
	var name := HZNode3D.ASSETS + ctx.finish().hex_encode() + ".png"
	_data[name] = img
	return name


## The texture of a value from canonical with how it is sampled ({"texture", "smooth", "repeat"}), or null (none, or a picture
## that cannot be read); a made one gives a map of that kind of itself (a picture: itself)
static func texture(value: String, smooth: bool, rep: bool, map: int = COLOUR):
	if value.is_empty() or value == "none" or value == "preset":
		return null
	if not value.begins_with("noise "):
		map = COLOUR
	var key := value + "|" + str(map)
	var t: Texture2D = null
	if _made.has(key):
		t = _made[key]
	else:
		if value.begins_with("noise "):
			return _of(_noise_map(value, map), smooth, rep)
		elif value.begins_with("checker "):
			var c = _checker(value.substr(8))
			t = null if c is String else ImageTexture.create_from_image(c)
		elif value.begins_with(HZNode3D.ASSETS):
			var img = _picture(value)
			t = null if img == null else ImageTexture.create_from_image(img)
		_made[key] = t
	return _of(t, smooth, rep)


static func _of(t: Texture2D, smooth: bool, rep: bool):
	return null if t == null else {"texture": t, "smooth": smooth, "repeat": rep}


## The export's made textures (res://stack/3d/noise.json, GodotNoise): {"texts": {text as written: canonical}, "maps":
## {"canonical|map": picture}, "tinted": {canonical with the default colours: [weights, rest or ""]}, "kinds": {preset: its
## parameters}}
const NOISE := "res://stack/3d/noise.json"
static var _noise_table = null


static func _noise() -> Dictionary:
	if _noise_table == null:
		var t = JSON.parse_string(FileAccess.get_file_as_string(NOISE)) if FileAccess.file_exists(NOISE) else null
		_noise_table = t if t is Dictionary else {}
	return _noise_table


const MAPS := ["colour", "normal", "occlusion", "roughness"]
## {preset: HZPresets3D.Kind}, and by preset and map the recipes that have a picture: [recipe, whether it takes any colours]
static var _noise_kinds := {}
static var _noise_made := {}
## the textures put in colours at run time, the last used at the end (a script may ask for ever new ones)
static var _tinted := {}
const MAX_TINTED := 48


## The texture value of a made texture's text ("noise rock scale 2 seed 5": Scene3DTextures.canonical), or "" when the project
## has no picture of its preset
static func _noise_text(text: String) -> String:
	var texts: Dictionary = _noise().get("texts", {})
	if texts.has(text):
		return str(texts[text])
	var r := _noise_recipe(text)
	return "" if r == null or _made_of(r.kind.id, COLOUR).is_empty() else "noise " + r.canonical()


## "noise <preset> …" as a recipe (NoiseTexture.recipe), or null
static func _noise_recipe(text: String) -> HZPresets3D.Recipe:
	if _noise_kinds.is_empty():
		var t: Dictionary = _noise().get("kinds", {})
		for id in t:
			var k := HZPresets3D.Kind.new()
			k.id = id
			k.params = HZPresets3D.params_of(t[id])
			_noise_kinds[id] = k
	var s := text.substr(5).strip_edges()
	var id := HZPresets3D.id_of(s)
	return HZPresets3D.recipe_of(_noise_kinds[id], s.substr(id.length())) if _noise_kinds.has(id) else null


static func _made_of(id: String, map: int) -> Array:
	if _noise_made.is_empty():
		var add := func(value: String, m: int, any: bool) -> void:
			var r := _noise_recipe(value)
			if r != null:
				_noise_made.get_or_add("%s|%d" % [r.kind.id, m], []).append([r, any])
		for k: String in _noise().get("maps", {}):
			var cut := k.rfind("|")
			add.call(k.substr(0, cut), MAPS.find(k.substr(cut + 1)), false)
		for k: String in _noise().get("tinted", {}):
			add.call(k, COLOUR, true)
	return _noise_made.get("%s|%d" % [id, map], [])


## A made texture's map: its own picture, or the nearest the export made (a text put together at run time), in its colours; the
## kinds of map no script of the stack speaks of are not made (null)
static func _noise_map(value: String, map: int) -> Texture2D:
	var key := value + "|" + str(map)
	if _made.has(key):
		return _made[key]
	var own := _noise_picture(value, map)
	if own != null:
		_made[key] = own
		return own
	if _tinted.has(key):
		var kept: Texture2D = _tinted[key]
		_tinted.erase(key)
		_tinted[key] = kept
		return kept
	var r := _noise_recipe(value)
	if r == null:
		return null
	var pick := _nearest(r, map)
	if pick.is_empty():
		return null
	var near := "noise " + (pick[0] as HZPresets3D.Recipe).canonical()
	var t := _tint(near, r) if pick[1] else _noise_picture(near, map)
	_tinted[key] = t
	if _tinted.size() > MAX_TINTED:
		_tinted.erase(_tinted.keys()[0])
	return t


## The nearest recipe the export made that map of: [recipe, whether it takes any colours], or []. The bumps are those of the
## picture its colours are
static func _nearest(r: HZPresets3D.Recipe, map: int) -> Array:
	if map != COLOUR:
		var shown := _nearest(r, COLOUR)
		if not shown.is_empty():
			r = (shown[0] as HZPresets3D.Recipe).with_values({"bump": r.text("bump")})
	var best := INF
	var found := []
	for e in _made_of(r.kind.id, map):
		var far := _far(r, e[0], map, e[1])
		if far < best - 1e-6:
			found.clear()
			best = far
		if far < best + 1e-6:
			found.append(e)
	if found.is_empty():
		return []
	# (a seed the export did not make: one of those it made, the same one each time)
	found.sort_custom(func(a, b): return a[0].seed < b[0].seed)
	var pick: Array = found[posmod(r.seed - 1, found.size())]
	for e in found:
		if e[0].seed == r.seed:
			pick = e
	return pick


static func _noise_picture(value: String, map: int) -> Texture2D:
	return _noise_load(str(_noise().get("maps", {}).get(value + "|" + MAPS[map], "")))


static func _noise_load(path: String) -> Texture2D:
	return load(path) as Texture2D if path != "" and ResourceLoader.exists(path) else null


## How far a made texture is from one the export made: its colours count only in the colour map, how fine it is never, how high
## its bumps are only in the others
static func _far(r: HZPresets3D.Recipe, q: HZPresets3D.Recipe, map: int, any: bool) -> float:
	var far := 0.0
	for p in r.kind.params:
		var a := r.text(p.name)
		var b := q.text(p.name)
		if a == b or p.name == "size" or p.name == "bump" and map == COLOUR:
			continue
		match p.kind:
			HZPresets3D.COLOUR:
				if map == COLOUR and not any:
					var x := HZPresets3D._rgb(a)
					far += 4 + (x - HZPresets3D._rgb(b)).length() / 442.0
			HZPresets3D.NUMBER, HZPresets3D.INTEGER:
				far += absf(r.number(p.name) - q.number(p.name)) / maxf(1e-6, p.hi - p.lo)
			_:
				far += 1
	return far


## A picture the export measured (GodotNoise.tint) in a recipe's colours: of each so much as the weights' red, green and blue
## say (a fourth: what is left), and the rest
static func _tint(near: String, r: HZPresets3D.Recipe) -> Texture2D:
	var paths: Array = _noise().tinted[near]
	var weights := _plain(_noise_load(paths[0]))
	if weights == null:
		return null
	var rest := _plain(_noise_load(paths[1]))
	var w := weights.get_data()
	var z := rest.get_data() if rest != null else PackedByteArray()
	var cs: Array[Vector3] = []
	for p in r.kind.params:
		if p.kind == HZPresets3D.COLOUR:
			cs.append(HZPresets3D._rgb(r.text(p.name)) / 255.0)
	while cs.size() < 3:
		cs.append(Vector3.ZERO)
	var c0 := cs[0]
	var c1 := cs[1]
	var c2 := cs[2]
	var base := Vector3(0.5, 0.5, 0.5)
	if cs.size() > 3:
		base += cs[3] * 255.0
		c0 -= cs[3]
		c1 -= cs[3]
		c2 -= cs[3]
	for i in range(0, w.size(), 3):
		var c := base + c0 * w[i] + c1 * w[i + 1] + c2 * w[i + 2]
		w[i] = clampi(int(c.x), 0, 255)
		w[i + 1] = clampi(int(c.y), 0, 255)
		w[i + 2] = clampi(int(c.z), 0, 255)
	if not z.is_empty():
		for i in w.size():
			w[i] = mini(255, w[i] + z[i])
	var img := Image.create_from_data(weights.get_width(), weights.get_height(), false, Image.FORMAT_RGB8, w)
	return ImageTexture.create_from_image(img)


static func _plain(t: Texture2D) -> Image:
	if t == null:
		return null
	var img := t.get_image()
	if img.is_compressed():
		img.decompress()
	img.clear_mipmaps()
	img.convert(Image.FORMAT_RGB8)
	return img


static func _picture(asset: String) -> Image:
	if _data.has(asset):
		return _data[asset]
	return _load_image(HZNode3D.FILES + asset)


static func _load_image(path: String) -> Image:
	# (a JPEG's own file, where there is one: one the importer refuses is kept as a file, GodotExport.badProfile)
	if path.get_extension().to_lower() in ["jpg", "jpeg"] and FileAccess.file_exists(path):
		var jpg := Image.new()
		if jpg.load_jpg_from_buffer(plain_jpeg(FileAccess.get_file_as_bytes(path))) == OK:
			return jpg
	if ResourceLoader.exists(path):
		var r = load(path)
		if r is Texture2D:
			return (r as Texture2D).get_image()
	if FileAccess.file_exists(path):
		return Image.load_from_file(path)
	return null


## JPEG data with its colour profile made a comment of the same length (from at on: a JPEG inside a GLB): Godot reads no
## profile, and refuses the whole picture when the profile's parts are numbered wrongly, which HyperZebra reads
static func plain_jpeg(bytes: PackedByteArray, at := 0, end := -1) -> PackedByteArray:
	if end < 0:
		end = bytes.size()
	if end - at < 4 or bytes[at] != 0xFF or bytes[at + 1] != 0xD8:
		return bytes
	var p := at + 2
	while p + 4 <= end and bytes[p] == 0xFF and bytes[p + 1] != 0xDA:
		var length := bytes[p + 2] * 256 + bytes[p + 3]
		if bytes[p + 1] == 0xE2 and length >= 14 and bytes.slice(p + 4, p + 15).get_string_from_ascii() == "ICC_PROFILE":
			bytes[p + 1] = 0xFE
		p += 2 + maxi(2, length)
	return bytes


## checker size,cells,r1,g1,b1,r2,g2,b2: squares of the two colours (sRGB 0-255), the first at the top left; the error's text
## when it is not one
static func _checker(numbers: String) -> Variant:
	var v = HZNode3D.numbers(numbers.strip_edges())
	if v == null or v.size() != 8:
		return HZ._t("Use checker size,cells,r1,g1,b1,r2,g2,b2", "checker 大きさ,升目の数,r1,g1,b1,r2,g2,b2 のように書いてください")
	var size := int(floor(v[0] + 0.5))
	var cells := int(floor(v[1] + 0.5))
	if size < 2 or size > MAX_CHECKER:
		return HZ._t("A checker texture is 2 to %d pixels across" % MAX_CHECKER, "checker のテクスチャの幅は 2〜%d 画素です" % MAX_CHECKER)
	if cells < 1 or cells > size:
		return HZ._t("A checker texture has 1 to %d squares across" % size, "checker のテクスチャの升目は 1〜%d です" % size)
	var a := PackedByteArray([_c(v[2]), _c(v[3]), _c(v[4]), 255])
	var b := PackedByteArray([_c(v[5]), _c(v[6]), _c(v[7]), 255])
	var px := PackedByteArray()
	px.resize(size * size * 4)
	for y in size:
		var row := y * size * 4
		var ry := y * cells / size
		for x in size:
			var c := a if ((x * cells / size + ry) & 1) == 0 else b
			var o := row + x * 4
			px[o] = c[0]
			px[o + 1] = c[1]
			px[o + 2] = c[2]
			px[o + 3] = 255
	return Image.create_from_data(size, size, false, Image.FORMAT_RGBA8, px)


static func _c(f: float) -> int:
	return clampi(int(floor(f + 0.5)), 0, 255)
