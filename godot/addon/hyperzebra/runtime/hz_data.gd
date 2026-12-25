class_name HZData
extends RefCounted
## HyperZebraTalk's functions for data: JSON both ways (TalkJson), binary data (TalkBinary: binaryEncode, binaryDecode,
## byteOffset, digests, compress), pictures as data (TalkImage: imageSize, imageCreate, imageCombine, imageToArray,
## arrayToImage) and OpenXTalk's codepointToNum, numToCodepoint and baseConvert. A stack's own function of one of these names
## comes before them (HZ._call_function). Binary data is text with one character a byte (HZ.byte_string, HZ.bytes_of).

const FUNCTIONS := ["jsontoarray", "arraytojson", "binaryencode", "binarydecode", "byteoffset", "messagedigest", "compress",
	"decompress", "codepointtonum", "numtocodepoint", "baseconvert", "imagesize", "imagecreate", "imagecombine",
	"imagetoarray", "arraytoimage"]

## What went wrong: [English, Japanese]
static var err: Array = []


static func handles(lower: String) -> bool:
	return lower in FUNCTIONS


## A function's value; null when it went wrong (err)
static func run(hz, name: String, args: Array) -> Variant:
	err = []
	var a := PackedStringArray()
	for v in args:
		a.append(v if v is String else raw(v) if v is float else hz.str_of(v))
	var n := a.size()
	match name:
		"jsontoarray":
			return json_to_array(a[0]) if n == 1 else _args("JSONToArray", "JSONToArray(json)")
		"arraytojson":
			if n < 1 or n > 3:
				return _args("ArrayToJSON", "ArrayToJSON(value [, \"object\"|\"array\" [, true]])")
			var pretty := n > 2 and a[2].strip_edges().to_lower() == "true"
			if n > 2 and not a[2].strip_edges().to_lower() in ["", "true", "false"]:
				return _fail("ArrayToJSON requires true or false: " + a[2], "ArrayToJSON には true か false が必要です: " + a[2])
			return array_to_json(a[0], a[1] if n > 1 else "", pretty)
		"binaryencode":
			return binary_encode(hz, a)
		"binarydecode":
			return _args("binaryDecode", "binaryDecode(format, data, var1, …)")
		"byteoffset":
			if n < 2 or n > 3:
				return _args("byteOffset", "byteOffset(find, data [, skip])")
			var skip := 0
			if n > 2:
				if not a[2].strip_edges().is_valid_float():
					return _need_number("", a[2])
				skip = maxi(0, floori(a[2].to_float()))
			return maxi(0, a[1].find(a[0], skip) - skip + 1) if skip <= a[1].length() else 0
		"messagedigest":
			return digest(hz, a[0], a[1]) if n == 2 else _args("messageDigest", "messageDigest(data, \"SHA-256\")")
		"compress":
			return compress(hz, a[0]) if n == 1 else _args("compress", "compress(data)")
		"decompress":
			return decompress(hz, a[0]) if n == 1 else _args("decompress", "decompress(data)")
		"codepointtonum":
			return _missing() if n < 1 else (0 if a[0] == "" else a[0].unicode_at(0))
		"numtocodepoint":
			if n < 1:
				return _missing()
			if not a[0].strip_edges().is_valid_float():
				return _need_number("", a[0])
			var cp := int(a[0].to_float())
			return "" if cp <= 0 or cp > 0x10FFFF else char(cp)
		"baseconvert":
			return base_convert(a) if n >= 3 else _missing()
		"imagesize":
			if n != 1:
				return _args("imageSize", "imageSize(data)")
			var img = image(hz, a[0], "imageSize")
			return null if img == null else "%d,%d" % [img.get_width(), img.get_height()]
		"imagecreate":
			return image_create(hz, a)
		"imagecombine":
			return image_combine(hz, a)
		"imagetoarray":
			return image_to_array(hz, a[0]) if n == 1 else _args("imageToArray", "imageToArray(URL \"binfile:photo.png\")")
		"arraytoimage":
			return array_to_image(hz, a[0], a[1] if n > 1 else "png") if n in [1, 2] else _args("arrayToImage", "arrayToImage(pixels [, \"png\"])")
	return ""


static func _fail(en: String, ja: String) -> Variant:
	err = [en, ja]
	return null


static func _args(name: String, usage: String) -> Variant:
	return _fail("Wrong number of arguments for %s: %s" % [name, usage], "%s の引数の数が違います: %s" % [name, usage])


static func _missing() -> Variant:
	return _fail("An argument is required", "引数が必要です")


static func _need_number(name: String, v: String) -> Variant:
	if name == "":
		return _fail("A number is required here: " + v, "ここには数値が必要です: " + v)
	return _fail("%s: a number is required here: %s" % [name, v], "%s: ここには数値が必要です: %s" % [name, v])


## A number's shortest decimal that reads back as it, with no exponent (TTalk.formatRawNumber)
static func raw(v: float) -> String:
	if is_nan(v):
		return "NaN"
	if is_inf(v):
		return "Infinity" if v > 0 else "-Infinity"
	if v == floorf(v) and absf(v) < 1e15:
		return "-0" if v == 0 and 1.0 / v < 0 else str(int(v))
	var t := String.num_scientific(absf(v))
	var sign := "-" if v < 0 else ""
	var at := t.findn("e")
	if at < 0:
		return sign + t
	var e := t.substr(at + 1).to_int()
	t = t.substr(0, at)
	var dot := t.find(".")
	var whole := t if dot < 0 else t.substr(0, dot)
	var digits := whole + ("" if dot < 0 else t.substr(dot + 1))
	var point := whole.length() + e
	if point <= 0:
		return sign + "0." + "0".repeat(-point) + digits
	if point >= digits.length():
		return sign + digits + "0".repeat(point - digits.length())
	return sign + digits.substr(0, point) + "." + digits.substr(point)


# ================================================================================================================ JSON

static func json_to_array(json: String) -> Variant:
	# (empty text, or only spaces and line breaks, is empty)
	if json.lstrip(" \n\r\t") == "":
		return ""
	var root = HZCollection.json_parse(json)
	if not HZCollection.err.is_empty():
		err = HZCollection.err
		return null
	return HZCollection.json_result(root)


static func array_to_json(value: String, force: String, pretty: bool) -> Variant:
	var root := force.strip_edges().to_lower()
	if not root in ["", "object", "array"]:
		return _fail("ArrayToJSON requires object, array or empty: " + force, "ArrayToJSON には object、array、または空が必要です: " + force)
	if value == "":
		return "[]" if root == "array" else "{}"
	var out := PackedStringArray()
	_write(out, value, root, pretty, 0)
	return null if not err.is_empty() else "".join(out)


static func _write(out: PackedStringArray, value: String, force: String, pretty: bool, depth: int) -> void:
	if not HZCollection.is_collection(value):
		out.append(value if value == "true" or value == "false" or _is_json_number(value) else _json_string(value))
		return
	if depth >= 512:
		_fail("Nesting is too deep", "入れ子が深すぎます")
		return
	var c := HZCollection.decode(value)
	var values: Array = []
	var keys = null
	if c.is_empty() or c.a:
		values = c.get("items", [])
		if force == "object":
			keys = range(1, values.size() + 1)
	else:
		# (a dictionary whose keys are exactly 1 to n is an array, in number order: LiveCode's)
		var numbered = _numbered(c.entries)
		if force == "array":
			values = numbered if numbered != null else c.entries.values()
		elif numbered != null and force != "object":
			values = numbered
		else:
			keys = c.entries.keys()
			values = c.entries.values()
	out.append("[" if keys == null else "{")
	for i in values.size():
		if i > 0:
			out.append(",")
		if pretty:
			out.append("\n" + "  ".repeat(depth + 1))
		if keys != null:
			out.append(_json_string(str(keys[i])) + (": " if pretty else ":"))
		_write(out, str(values[i]), "", pretty, depth + 1)
	if pretty and not values.is_empty():
		out.append("\n" + "  ".repeat(depth))
	out.append("]" if keys == null else "}")


static func _numbered(entries: Dictionary) -> Variant:
	var n := entries.size()
	if n == 0:
		return null
	var out: Array = []
	for i in range(1, n + 1):
		if not entries.has(str(i)):
			return null
		out.append(entries[str(i)])
	return out


static var _json_number: RegEx


static func _is_json_number(s: String) -> bool:
	if s == "" or not (s[0] == "-" or (s[0] >= "0" and s[0] <= "9")):
		return false
	if _json_number == null:
		_json_number = RegEx.create_from_string("\\A-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?\\z")
	return _json_number.search(s) != null


static func _json_string(s: String) -> String:
	var out := s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") \
		.replace("\b", "\\b").replace("\f", "\\f")
	for i in range(1, 32):
		if out.contains(char(i)):
			out = out.replace(char(i), "\\u%04x" % i)
	return "\"" + out.replace(char(HZFiles.NUL), "\\u0000") + "\""


# ========================================================================================== binaryEncode, binaryDecode

const TYPES := "aAbBhHcCsSiInNmMfdx"


## The parts of a format: [the letter, the amount, * given]; null: a letter there is none of
static func _format(format: String, name: String) -> Variant:
	var out: Array = []
	var p := 0
	while p < format.length():
		var type := format[p]
		p += 1
		if type.strip_edges() == "":
			continue
		if not TYPES.contains(type):
			return _fail("%s: unknown data type %s" % [name, type], "%s: 知らないデータ型です: %s" % [name, type])
		var q := p
		while q < format.length() and format[q] >= "0" and format[q] <= "9":
			q += 1
		if q > p:
			out.append([type, format.substr(p, q - p).to_int(), false])
		elif p < format.length() and format[p] == "*":
			q += 1
			out.append([type, 1, true])
		else:
			out.append([type, 1, false])
		p = q
	return out


## The values with each array's elements in its place, a dictionary's of whole-number keys by key; null: other keys
static func _spread(a: PackedStringArray) -> Variant:
	var out := PackedStringArray()
	for v in a:
		if not HZCollection.is_collection(v):
			out.append(v)
			continue
		var c := HZCollection.decode(v)
		if c.a:
			for e in c.items:
				out.append(str(e))
			continue
		var keys: Array = []
		for k in c.entries:
			if not str(k).strip_edges().is_valid_int():
				return _fail("binaryEncode: an array whose keys are numbers is needed here", "binaryEncode: ここにはキーが数の配列が必要です")
			keys.append([str(k).to_int(), k])
		keys.sort_custom(func(x: Array, y: Array) -> bool: return x[0] < y[0])
		for k in keys:
			out.append(str(c.entries[k[1]]))
	return out


static func binary_encode(hz, a: PackedStringArray) -> Variant:
	if a.is_empty():
		return _args("binaryEncode", "binaryEncode(format, value1, …)")
	var values = _spread(a.slice(1))
	var parts = _format(a[0], "binaryEncode") if values != null else null
	if parts == null:
		return null
	var out := PackedByteArray()
	var arg := 0
	for part in parts:
		var type: String = part[0]
		var amount: int = part[1]
		var all: bool = part[2]
		if type == "x":
			for k in amount:
				out.append(0)
			arg = mini(arg + 1, values.size())  # (its value is not used)
			continue
		if type in ["a", "A", "b", "B", "h", "H"]:
			if arg >= values.size():
				return _few()
			var v: String = values[arg]
			arg += 1
			match type:
				"a", "A":
					var b: PackedByteArray = hz.bytes_of(v)
					for k in (b.size() if all else amount):
						out.append(b[k] if k < b.size() else (0 if type == "a" else 32))
				"b", "B":
					var acc := 0
					var bits := 0
					for k in (v.length() if all else mini(amount, v.length())):
						if v[k] == "1":
							acc |= 1 << (bits if type == "b" else 7 - bits)
						bits += 1
						if bits == 8:
							out.append(acc)
							acc = 0
							bits = 0
					if bits > 0:
						out.append(acc)
				_:
					var acc := 0
					var low := type == "h"
					var count := v.length() if all else mini(amount, maxi(1, v.length()))
					for k in count:
						var d := "0123456789abcdef".find(v[k].to_lower()) if k < v.length() else 0
						if d < 0:
							return _fail("binaryEncode: not a hexadecimal digit: " + v[k], "binaryEncode: 16進数の数字ではありません: " + v[k])
						acc |= d << (4 * (k % 2) if low else 4 - 4 * (k % 2))
						if k % 2 == 1 or k == count - 1:
							out.append(acc)
							acc = 0
			continue
		var n: int = values.size() - arg if all else amount
		if arg + n > values.size():
			return _few()
		var size := _size(type)
		var at := out.size()
		out.resize(at + n * size)
		for k in n:
			var v: String = values[arg].strip_edges()
			arg += 1
			if v != "" and not v.is_valid_float():
				return _need_number("binaryEncode", v)
			var d := v.to_float()
			match type:
				"f":
					out.encode_float(at, d)
				"d":
					out.encode_double(at, d)
				_:
					var l := v.to_int() if v.is_valid_int() else int(d)
					match type:
						"c", "C":
							out[at] = l & 0xFF
						"s", "S":
							out.encode_u16(at, l & 0xFFFF)
						"i", "I":
							out.encode_u32(at, l & 0xFFFFFFFF)
						_:
							for q in size:
								out[at + q] = (l >> (8 * (size - 1 - q))) & 0xFF
			at += size
	return hz.byte_string(out)


static func _few() -> Variant:
	return _fail("binaryEncode: not enough values for the format", "binaryEncode: 形式に対して値が足りません")


static func _size(type: String) -> int:
	return 1 if type in ["c", "C"] else 2 if type in ["s", "S", "n", "m"] else 8 if type == "d" else 4


## binaryDecode(format, data, var1, …): [how many values were converted, the variables' (null: that one stays as it is)…];
## null when it went wrong
static func binary_decode(hz, format: String, data: String, variables: int) -> Variant:
	err = []
	var parts = _format(format, "binaryDecode")
	if parts == null:
		return null
	var b: PackedByteArray = hz.bytes_of(data)
	var out: Array = [0]
	out.resize(variables + 1)
	var at := 1
	var pos := 0
	for part in parts:
		if at > variables:
			break
		var type: String = part[0]
		var amount: int = part[1]
		var all: bool = part[2]
		var left := b.size() - pos
		match type:
			"x":
				pos += left if all else mini(amount, left)
				at += 1
				continue
			"a", "A":
				var n := left if all else amount
				if n > left:
					return out
				var end := pos + n
				while type == "A" and end > pos and b[end - 1] in [0, 32]:
					end -= 1
				out[at] = hz.byte_string(b.slice(pos, end))
				pos += n
			"b", "B":
				var n := left * 8 if all else amount
				if (n + 7) / 8 > left:
					return out
				var s := PackedStringArray()
				for k in n:
					s.append(str((b[pos + k / 8] >> (k % 8 if type == "b" else 7 - k % 8)) & 1))
				out[at] = "".join(s)
				pos += (n + 7) / 8
			"h", "H":
				var n := left * 2 if all else amount
				if (n + 1) / 2 > left:
					return out
				var s := PackedStringArray()
				for k in n:
					s.append("0123456789abcdef"[(b[pos + k / 2] >> (4 if (k % 2 == 1) == (type == "h") else 0)) & 15])
				out[at] = "".join(s)
				pos += (n + 1) / 2
			_:
				var size := _size(type)
				for k in (mini(left / size, variables + 1 - at) if all else amount):
					if at > variables:
						break
					if b.size() - pos < size:
						return out
					out[at] = _number(type, b, pos)
					pos += size
					at += 1
					out[0] += 1
				continue
		at += 1
		out[0] += 1
	return out


static func _number(type: String, b: PackedByteArray, p: int) -> String:
	match type:
		"c":
			return str(b.decode_s8(p))
		"C":
			return str(b[p])
		"s":
			return str(b.decode_s16(p))
		"S":
			return str(b.decode_u16(p))
		"i":
			return str(b.decode_s32(p))
		"I":
			return str(b.decode_u32(p))
		"f":
			return raw(b.decode_float(p))
		"d":
			return raw(b.decode_double(p))
	var r := b.slice(p, p + _size(type))
	r.reverse()
	match type:
		"n":
			return str(r.decode_s16(0))
		"m":
			return str(r.decode_u16(0))
		"N":
			return str(r.decode_s32(0))
	return str(r.decode_u32(0))


# ============================================================================================== digests, compression, bases

## messageDigest, md5Digest, sha1Digest: the digest's bytes, binary
static func digest(hz, data: String, algorithm: String) -> Variant:
	var name := algorithm.strip_edges().to_upper().replace("_", "-").replace("-", "")
	var b: PackedByteArray = hz.bytes_of(data)
	match name:
		"SHA512":
			return hz.byte_string(_sha512(b, SHA512_START, 64))
		"SHA384":
			return hz.byte_string(_sha512(b, SHA384_START, 48))
	var kind: int = {"MD5": HashingContext.HASH_MD5, "SHA1": HashingContext.HASH_SHA1, "SHA256": HashingContext.HASH_SHA256}.get(name, -1)
	if kind < 0:
		return _fail("messageDigest: unknown digest " + algorithm, "messageDigest: 知らないダイジェストです: " + algorithm)
	var h := HashingContext.new()
	h.start(kind)
	if not b.is_empty():
		h.update(b)
	return hz.byte_string(h.finish())


## Java's GZIPOutputStream's header, before the bytes both write
const GZIP_HEADER := [0x1F, 0x8B, 8, 0, 0, 0, 0, 0, 0, 0xFF]


static func compress(hz, data: String) -> Variant:
	var b: PackedByteArray = hz.bytes_of(data)
	var z := b.compress(FileAccess.COMPRESSION_GZIP) if not b.is_empty() else PackedByteArray([0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 0, 0])
	for i in GZIP_HEADER.size():
		z[i] = GZIP_HEADER[i]
	return hz.byte_string(z)


static func decompress(hz, data: String) -> Variant:
	var b: PackedByteArray = hz.bytes_of(data)
	var gzip := b.size() >= 18 and b[0] == 0x1F and b[1] == 0x8B
	var zlib := not gzip and b.size() >= 8 and (b[0] & 15) == 8 and (b[0] * 256 + b[1]) % 31 == 0
	if gzip or zlib:
		if gzip and b.decode_u32(b.size() - 4) == 0:
			return ""
		var out := b.decompress_dynamic(512 << 20, FileAccess.COMPRESSION_GZIP if gzip else FileAccess.COMPRESSION_DEFLATE)
		if not out.is_empty():
			return hz.byte_string(out)
	return _fail("decompress: not compressed data", "decompress: 圧縮されたデータではありません")


static func base_convert(a: PackedStringArray) -> Variant:
	var digits := "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
	var bad := func() -> Variant: return _fail("Invalid number for baseConvert", "baseConvert の数値が正しくありません")
	var from := a[1].strip_edges()
	var to := a[2].strip_edges()
	if not from.is_valid_int() or not to.is_valid_int() or not from.to_int() in range(2, 37):
		return bad.call()
	var t := a[0].strip_edges().to_upper()
	var minus := t.begins_with("-")
	t = t.trim_prefix("-") if minus else t.trim_prefix("+")
	var v := 0
	if t == "":
		return bad.call()
	for c in t:
		var d := digits.find(c)
		if d < 0 or d >= from.to_int() or v > (0x7FFFFFFFFFFFFFFF - d) / from.to_int():
			return bad.call()
		v = v * from.to_int() + d
	# (a base Java's Long.toString has not is 10)
	var base := to.to_int() if to.to_int() in range(2, 37) else 10
	var out := "0" if v == 0 else ""
	while v > 0:
		out = digits[v % base] + out
		v /= base
	return "-" + out if minus and out != "0" else out


## SHA-512 and SHA-384, which Godot's HashingContext has not
static func _sha512(data: PackedByteArray, start: Array, size: int) -> PackedByteArray:
	var b := data.duplicate()
	b.append(0x80)
	while b.size() % 128 != 120:
		b.append(0)
	for i in range(7, -1, -1):
		b.append(((data.size() * 8) >> (8 * i)) & 0xFF)
	var h := PackedInt64Array(start)
	var w := PackedInt64Array()
	w.resize(80)
	for block in range(0, b.size(), 128):
		for i in 16:
			var v := 0
			for k in 8:
				v = (v << 8) | b[block + i * 8 + k]
			w[i] = v
		for i in range(16, 80):
			var x := w[i - 15]
			var y := w[i - 2]
			w[i] = w[i - 16] + (_turn(x, 1) ^ _turn(x, 8) ^ _down(x, 7)) + w[i - 7] + (_turn(y, 19) ^ _turn(y, 61) ^ _down(y, 6))
		var s := h.duplicate()
		for i in 80:
			var e: int = s[4]
			var a: int = s[0]
			var t1: int = s[7] + (_turn(e, 14) ^ _turn(e, 18) ^ _turn(e, 41)) + ((e & s[5]) ^ (~e & s[6])) + SHA512_ROUNDS[i] + w[i]
			var t2: int = (_turn(a, 28) ^ _turn(a, 34) ^ _turn(a, 39)) + ((a & s[1]) ^ (a & s[2]) ^ (s[1] & s[2]))
			s = PackedInt64Array([t1 + t2, a, s[1], s[2], s[3] + t1, e, s[5], s[6]])
		for i in 8:
			h[i] += s[i]
	var out := PackedByteArray()
	for v in h:
		for i in range(7, -1, -1):
			out.append((v >> (8 * i)) & 0xFF)
	return out.slice(0, size)


## Shifted right with zeros coming in, and turned right
static func _down(v: int, n: int) -> int:
	return (v >> n) & ((1 << (64 - n)) - 1)


static func _turn(v: int, n: int) -> int:
	return _down(v, n) | (v << (64 - n))


# ================================================================================================================ pictures

const MAX_SIDE := 16384
const MAX_PIXELS := 50000000

## The pictures of the last image data: [the data, its Image]
static var _images: Array = []


static func _remember(data: String, img: Image) -> void:
	_images.push_front([data, img])
	if _images.size() > 12:
		_images.pop_back()


## The picture in image data (RGBA8; shared: not to be changed), or null (err)
static func image(hz, data: String, name: String) -> Image:
	for e in _images:
		if e[0] == data:
			return e[1]
	var b: PackedByteArray = hz.bytes_of(data)
	var img := Image.new()
	var read := FAILED
	if b.size() > 12:
		if b[0] == 0x89 and b[1] == 0x50:
			read = img.load_png_from_buffer(b)
		elif b[0] == 0xFF and b[1] == 0xD8:
			read = img.load_jpg_from_buffer(HZTextures3D.plain_jpeg(b))
		elif b[0] == 0x42 and b[1] == 0x4D:
			read = img.load_bmp_from_buffer(b)
		elif b.slice(0, 4).get_string_from_ascii() == "RIFF":
			read = img.load_webp_from_buffer(b)
	if read != OK or img.is_empty():
		_fail(name + ": not image data (PNG, JPEG or BMP in Godot)", name + ": 画像のデータではありません (Godot では PNG、JPEG、BMP)")
		return null
	img.convert(Image.FORMAT_RGBA8)
	_remember(data, img)
	return img


static func _png(hz, img: Image) -> String:
	var data: String = hz.byte_string(img.save_png_to_buffer())
	_remember(data, img)
	return data


static func image_create(hz, a: PackedStringArray) -> Variant:
	if a.size() < 2 or a.size() > 3:
		return _args("imageCreate", "imageCreate(width, height [, \"#FF0000\"])")
	for i in 2:
		if not a[i].strip_edges().is_valid_float():
			return _need_number("imageCreate", a[i])
	var w := floori(a[0].to_float() + 0.5)
	var h := floori(a[1].to_float() + 0.5)
	if w < 1 or h < 1 or w > MAX_SIDE or h > MAX_SIDE or w * h > MAX_PIXELS:
		return _fail("imageCreate: the image is too large or empty: %d x %d" % [w, h], "imageCreate: 画像が大きすぎるか空です: %d x %d" % [w, h])
	var img := Image.create_empty(w, h, false, Image.FORMAT_RGBA8)
	if a.size() > 2 and a[2].strip_edges() != "":
		var c = color(a[2])
		if c == null:
			return null
		img.fill(c)
	return _png(hz, img)


const NAMES := {"black": "000000", "white": "ffffff", "red": "ff0000", "green": "00ff00", "blue": "0000ff", "yellow": "ffff00",
	"cyan": "00ffff", "magenta": "ff00ff", "gray": "808080", "grey": "808080", "orange": "ff8000", "purple": "800080",
	"pink": "ffc0cb", "brown": "8b4513", "transparent": "00000000", "clear": "00000000"}


## #RGB, #RRGGBB, #RRGGBBAA, a name, or r,g,b[,a] of 0-255 (TalkImage.color)
static func color(s: String) -> Variant:
	var t := s.strip_edges().to_lower()
	if NAMES.has(t):
		return Color(NAMES[t])
	if t.begins_with("#") and t.length() in [4, 7, 9] and t.substr(1).is_valid_hex_number():
		return Color(t)
	var p := t.split(",")
	if p.size() in [3, 4]:
		var v := [0, 0, 0, 255]
		for i in p.size():
			if not p[i].strip_edges().is_valid_float():
				v = []
				break
			v[i] = clampi(floori(p[i].to_float() + 0.5), 0, 255)
		if not v.is_empty():
			return Color8(v[0], v[1], v[2], v[3])
	return _fail("Not a colour: %s (a name, #RRGGBB or r,g,b)" % s, "色ではありません: %s (名前、#RRGGBB、r,g,b のどれか)" % s)


const BLENDS := ["normal", "add", "subtract", "multiply", "screen", "darken", "lighten", "difference", "hue", "color",
	"saturation", "luminosity"]


static func image_combine(hz, a: PackedStringArray) -> Variant:
	var usage := "imageCombine(base, top [, x, y [, \"multiply\" [, 50]]])"
	if a.size() < 2 or a.size() > 6:
		return _args("imageCombine", usage)
	var base := image(hz, a[0], "imageCombine")
	var top := image(hz, a[1], "imageCombine") if base != null else null
	if top == null:
		return null
	var rest := Array(a.slice(2))
	if not rest.is_empty() and rest[0].contains(","):
		var both: PackedStringArray = rest.pop_front().split(",")
		if both.size() != 2:
			return _args("imageCombine", usage)
		rest = Array(both) + rest
	elif rest.size() == 1:
		return _args("imageCombine", usage)
	for i in [0, 1, 3]:
		if i < rest.size() and not rest[i].strip_edges().is_valid_float():
			return _need_number("imageCombine", rest[i])
	var at := Vector2i(floori(rest[0].to_float() + 0.5), floori(rest[1].to_float() + 0.5)) if rest.size() >= 2 else Vector2i.ZERO
	var mode: String = rest[2].strip_edges().to_lower() if rest.size() > 2 else "normal"
	var opacity := clampi(floori(rest[3].to_float() + 0.5), 0, 100) if rest.size() > 3 else 100
	if mode == "":
		mode = "normal"
	if not mode in BLENDS:
		return _fail("imageCombine: unknown mode %s (%s)" % [mode, ", ".join(BLENDS)],
			"imageCombine: 知らないモードです: %s (%s)" % [mode, "、".join(BLENDS)])
	var out: Image = base.duplicate()
	# (Godot's own way cuts a mixed colour's fraction off: only where nothing mixes)
	if mode == "normal" and opacity == 100 and top.detect_alpha() != Image.ALPHA_BLEND:
		out.blend_rect(top, Rect2i(Vector2i.ZERO, top.get_size()), at)
		return _png(hz, out)
	var part := Rect2i(at, top.get_size()).intersection(Rect2i(Vector2i.ZERO, out.get_size()))
	for y in range(part.position.y, part.end.y):
		for x in range(part.position.x, part.end.x):
			var s := top.get_pixel(x - at.x, y - at.y)
			var alpha := s.a * opacity / 100.0
			if alpha <= 0:
				continue
			var d := out.get_pixel(x, y)
			var mixed := s.lerp(_mix(mode, s, d), d.a)
			var whole := alpha + d.a * (1 - alpha)
			var c := mixed * (alpha / whole) + d * (d.a * (1 - alpha) / whole)
			out.set_pixel(x, y, Color8(roundi(c.r * 255), roundi(c.g * 255), roundi(c.b * 255), roundi(whole * 255)))
	return _png(hz, out)


## The colour a mode makes of the top's and the base's (HzLayers.blendPixel)
static func _mix(mode: String, s: Color, d: Color) -> Color:
	match mode:
		"add":
			return (s + d).clamp()
		"subtract":
			return Color(d.r - 1 + s.r, d.g - 1 + s.g, d.b - 1 + s.b).clamp()
		"multiply":
			return Color8(s.r8 * d.r8 / 255, s.g8 * d.g8 / 255, s.b8 * d.b8 / 255)
		"screen":
			return Color(d.r + s.r - 1, d.g + s.g - 1, d.b + s.b - 1).clamp()
		"darken":
			return d if d.r + d.g + d.b < s.r + s.g + s.b else s
		"lighten":
			return d if d.r + d.g + d.b > s.r + s.g + s.b else s
		"difference":
			return Color(absf(s.r - d.r), absf(s.g - d.g), absf(s.b - d.b))
		"hue":
			return Color.from_hsv(s.h, d.s, d.v)
		"color":
			return Color.from_hsv(s.h, s.s, d.v)
		"saturation":
			return Color.from_hsv(d.h, s.s, d.v)
		"luminosity":
			return Color.from_hsv(d.h, d.s, s.v)
	return s


## Rows from the top, each an array of "r,g,b,a" pixels from the left
static func image_to_array(hz, data: String) -> Variant:
	var img := image(hz, data, "imageToArray")
	if img == null:
		return null
	var b := img.get_data()
	var rows: Array = []
	var p := 0
	for y in img.get_height():
		var row: Array = []
		for x in img.get_width():
			row.append("%d,%d,%d,%d" % [b[p], b[p + 1], b[p + 2], b[p + 3]])
			p += 4
		rows.append(HZCollection.encode(HZCollection.new_array(row)))
	return HZCollection.encode(HZCollection.new_array(rows))


static func array_to_image(hz, array: String, format: String) -> Variant:
	var need := func() -> Variant: return _fail("arrayToImage requires an array of rows of pixels", "arrayToImage には画素の行の配列が必要です")
	if not HZCollection.is_collection(array):
		return need.call()
	var c := HZCollection.decode(array)
	if c.is_empty() or not c.a:
		return need.call()
	var rows: Array = []
	var w := 0
	for r in c.items:
		var row := HZCollection.decode(r) if HZCollection.is_collection(r) else {}
		rows.append(row.items if not row.is_empty() and row.a else [])
		w = maxi(w, rows.back().size())
	var h := rows.size()
	if w == 0 or h == 0:
		return _fail("arrayToImage: the array has no pixels", "arrayToImage: 配列に画素がありません")
	if w * h > MAX_PIXELS or w > MAX_SIDE or h > MAX_SIDE:
		return _fail("arrayToImage: the image is too large", "arrayToImage: 画像が大きすぎます")
	var f := format.strip_edges().to_lower()
	if not f in ["", "png", "jpg", "jpeg", "gif", "bmp"]:
		return _fail("arrayToImage: the format must be png, jpeg, gif or bmp: " + format, "arrayToImage: 形式は png、jpeg、gif、bmp のどれかです: " + format)
	if f in ["gif", "bmp"]:
		return _fail("arrayToImage: cannot write %s in Godot" % f, "arrayToImage: Godot では %s を書き出せません" % f)
	var b := PackedByteArray()
	b.resize(w * h * 4)
	for y in h:
		var row: Array = rows[y]
		for x in row.size():
			var px = _pixel(row[x])
			if px == null:
				return null
			var p := (y * w + x) * 4
			b[p] = px[0]
			b[p + 1] = px[1]
			b[p + 2] = px[2]
			b[p + 3] = px[3]
	var img := Image.create_from_data(w, h, false, Image.FORMAT_RGBA8, b)
	if f in ["jpg", "jpeg"]:
		# (JPEG has no transparency: on white)
		var white := Image.create_empty(w, h, false, Image.FORMAT_RGBA8)
		white.fill(Color.WHITE)
		white.blend_rect(img, Rect2i(0, 0, w, h), Vector2i.ZERO)
		white.convert(Image.FORMAT_RGB8)
		return hz.byte_string(white.save_jpg_to_buffer(0.75))
	return _png(hz, img)


## r,g,b[,a] or [r, g, b, a] as four whole numbers of 0-255; empty is clear
static func _pixel(v: String) -> Variant:
	if v == "":
		return [0, 0, 0, 0]
	var parts: Array = Array(v.split(","))
	if HZCollection.is_collection(v):
		var c := HZCollection.decode(v)
		parts = c.items if not c.is_empty() and c.a else []
	var out := [0, 0, 0, 255]
	for i in mini(4, parts.size()):
		var t: String = str(parts[i]).strip_edges()
		if not t.is_valid_float():
			return _fail("arrayToImage: a pixel needs numbers like 255,0,0,255: " + t, "arrayToImage: 画素には 255,0,0,255 のような数値が必要です: " + t)
		out[i] = clampi(floori(t.to_float() + 0.5), 0, 255)
	return out


## The first 64 bits of the fractional parts of the cube roots of the first 80 primes, and of the square roots of the first
## 8 (SHA-512) and the next 8 (SHA-384)
const SHA512_ROUNDS := [
	4794697086780616226, 8158064640168781261, -5349999486874862801, -1606136188198331460,
	4131703408338449720, 6480981068601479193, -7908458776815382629, -6116909921290321640,
	-2880145864133508542, 1334009975649890238, 2608012711638119052, 6128411473006802146,
	8268148722764581231, -9160688886553864527, -7215885187991268811, -4495734319001033068,
	-1973867731355612462, -1171420211273849373, 1135362057144423861, 2597628984639134821,
	3308224258029322869, 5365058923640841347, 6679025012923562964, 8573033837759648693,
	-7476448914759557205, -6327057829258317296, -5763719355590565569, -4658551843659510044,
	-4116276920077217854, -3051310485924567259, 489312712824947311, 1452737877330783856,
	2861767655752347644, 3322285676063803686, 5560940570517711597, 5996557281743188959,
	7280758554555802590, 8532644243296465576, -9096487096722542874, -7894198246740708037,
	-6719396339535248540, -6333637450476146687, -4446306890439682159, -4076793802049405392,
	-3345356375505022440, -2983346525034927856, -860691631967231958, 1182934255886127544,
	1847814050463011016, 2177327727835720531, 2830643537854262169, 3796741975233480872,
	4115178125766777443, 5681478168544905931, 6601373596472566643, 7507060721942968483,
	8399075790359081724, 8693463985226723168, -8878714635349349518, -8302665154208450068,
	-8016688836872298968, -6606660893046293015, -4685533653050689259, -4147400797238176981,
	-3880063495543823972, -3348786107499101689, -1523767162380948706, -757361751448694408,
	500013540394364858, 748580250866718886, 1242879168328830382, 1977374033974150939,
	2944078676154940804, 3659926193048069267, 4368137639120453308, 4836135668995329356,
	5532061633213252278, 6448918945643986474, 6902733635092675308, 7801388544844847127]
const SHA512_START := [
	7640891576956012808, -4942790177534073029, 4354685564936845355, -6534734903238641935,
	5840696475078001361, -7276294671716946913, 2270897969802886507, 6620516959819538809]
const SHA384_START := [
	-3766243637369397544, 7105036623409894663, -7973340178411365097, 1526699215303891257,
	7436329637833083697, -8163818279084223215, -2662702644619276377, 5167115440072839076]
