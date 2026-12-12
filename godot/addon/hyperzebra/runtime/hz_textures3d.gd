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
		# (made textures: the pictures the export made of those the stack's text names)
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
		err = img.load_jpg_from_buffer(bytes)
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
			var path := str(_noise().get("maps", {}).get(value + "|" + ["colour", "normal", "occlusion", "roughness"][map], ""))
			t = load(path) as Texture2D if path != "" and ResourceLoader.exists(path) else null
		elif value.begins_with("checker "):
			var c = _checker(value.substr(8))
			t = null if c is String else ImageTexture.create_from_image(c)
		elif value.begins_with(HZNode3D.ASSETS):
			var img = _picture(value)
			t = null if img == null else ImageTexture.create_from_image(img)
		_made[key] = t
	return null if t == null else {"texture": t, "smooth": smooth, "repeat": rep}


## The export's made textures (res://stack/3d/noise.json): {"texts": {text as written: canonical}, "maps": {"canonical|kind":
## picture}}
const NOISE := "res://stack/3d/noise.json"
static var _noise_table = null


static func _noise() -> Dictionary:
	if _noise_table == null:
		var t = JSON.parse_string(FileAccess.get_file_as_string(NOISE)) if FileAccess.file_exists(NOISE) else null
		_noise_table = t if t is Dictionary else {}
	return _noise_table


static func _noise_text(text: String) -> String:
	var texts: Dictionary = _noise().get("texts", {})
	var k := " ".join(text.split(" ", false)).to_lower()
	for t in texts:
		if " ".join(str(t).split(" ", false)).to_lower() == k:
			return str(texts[t])
	return ""


static func _picture(asset: String) -> Image:
	if _data.has(asset):
		return _data[asset]
	return _load_image(HZNode3D.FILES + asset)


static func _load_image(path: String) -> Image:
	if ResourceLoader.exists(path):
		var r = load(path)
		if r is Texture2D:
			return (r as Texture2D).get_image()
	if FileAccess.file_exists(path):
		var img := Image.load_from_file(path)
		return img
	return null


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
