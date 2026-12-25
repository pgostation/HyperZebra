class_name HZCollection
extends RefCounted
## HyperZebraTalk's arrays and dictionaries (HyperZebra's TalkCollection) and JSONValue (TalkJson). A collection is a value
## like any other: HyperZebra's own text for it ("\u001fHZC", then Base64 of its kind, its size and its elements in Java's
## writeUTF form), so its length, its chunks, = and what a variable keeps are the same as in HyperZebra. The runtime reads
## one into {"a": true, "items": […]} or {"a": false, "entries": {key: value}} (the last texts read are kept) and writes it
## again after a change; elements are texts (a nested collection is its text).
## Errors: a function that fails returns null and leaves [English, Japanese] in HZCollection.err (the runtime reports it).

const PREFIX := "\u001fHZC"
const MAX_SIZE := 10000000
const _CACHE_ENTRIES := 256
const _CACHE_MAX_SIZE := 4096

static var err: Array = []
static var _cache := {}
static var _number_re: RegEx
static var _key_re: RegEx


static func is_collection(v: Variant) -> bool:
	return v is String and (v as String).begins_with(PREFIX)


static func _fail(en: String, ja: String) -> Variant:
	err = [en, ja]
	return null


# ============================================================================================== the text of a collection

## The collection a text is, for reading only (shared: for_update gives one to change); {} when the text is none
static func decode(v: String) -> Dictionary:
	if v.length() >= _LARGE:
		for e in _opened:
			if e[0] == v:
				return e[1]
	var hit = _cache.get(v)
	if hit != null:
		return hit
	var c := _decode_text(v)
	if not c.is_empty() and size(c) <= _CACHE_MAX_SIZE:
		if _cache.size() >= _CACHE_ENTRIES:
			_cache.erase(_cache.keys()[0])
		_cache[v] = c
	return c


## A copy to change and encode
static func for_update(v: String) -> Dictionary:
	var c := decode(v)
	if c.is_empty():
		return c
	return {"a": true, "items": (c.items as Array).duplicate()} if c.a else {"a": false, "entries": (c.entries as Dictionary).duplicate()}


static func new_array(items: Array = []) -> Dictionary:
	return {"a": true, "items": items}


static func new_dictionary() -> Dictionary:
	return {"a": false, "entries": {}}


static func size(c: Dictionary) -> int:
	return (c.items as Array).size() if c.a else (c.entries as Dictionary).size()


static func _decode_text(v: String) -> Dictionary:
	if not is_collection(v):
		return {}
	var b := Marshalls.base64_to_raw(v.substr(PREFIX.length()))
	if b.size() < 5:
		return {}
	var kind := b[0]
	var long_form := kind == 97 or kind == 100
	if not (kind == 65 or kind == 68 or long_form):
		return {}
	var n := _int_at(b, 1)
	if n < 0 or n > MAX_SIZE:
		return {}
	var array := kind == 65 or kind == 97
	var out := new_array([]) if array else new_dictionary()
	var at := [5]
	for i in n:
		var one = _read(b, at, long_form)
		if one == null:
			return {}
		if array:
			out.items.append(one)
		else:
			var value = _read(b, at, long_form)
			if value == null:
				return {}
			out.entries[one] = value
	if at[0] != b.size():
		return {}
	return out


static func _int_at(b: PackedByteArray, i: int) -> int:
	if i + 4 > b.size():
		return -1
	var v := (b[i] << 24) | (b[i + 1] << 16) | (b[i + 2] << 8) | b[i + 3]
	return v - 4294967296 if v >= 2147483648 else v


## One element: Java's readUTF (2 bytes of length, modified UTF-8) or the long form (4 bytes of length, UTF-8)
static func _read(b: PackedByteArray, at: Array, long_form: bool) -> Variant:
	var i: int = at[0]
	var n: int
	if long_form:
		n = _int_at(b, i)
		i += 4
	else:
		if i + 2 > b.size():
			return null
		n = (b[i] << 8) | b[i + 1]
		i += 2
	if n < 0 or i + n > b.size():
		return null
	at[0] = i + n
	var part := b.slice(i, i + n)
	if long_form:
		return part.get_string_from_utf8()
	return _from_modified_utf8(part)


## Java's modified UTF-8: like UTF-8 but a character past U+FFFF is two 3-byte halves (a surrogate pair) and NUL is C0 80
static func _from_modified_utf8(part: PackedByteArray) -> String:
	var plain := true
	for k in part.size():
		var c := part[k]
		if c == 0xED or c == 0xC0:
			plain = false
			break
	if plain:
		return part.get_string_from_utf8()
	var units: Array[int] = []
	var k := 0
	while k < part.size():
		var c := part[k]
		if c < 0x80:
			units.append(c)
			k += 1
		elif (c & 0xE0) == 0xC0 and k + 1 < part.size():
			units.append(((c & 0x1F) << 6) | (part[k + 1] & 0x3F))
			k += 2
		elif k + 2 < part.size():
			units.append(((c & 0x0F) << 12) | ((part[k + 1] & 0x3F) << 6) | (part[k + 2] & 0x3F))
			k += 3
		else:
			break
	var s := ""
	var u := 0
	while u < units.size():
		var w := units[u]
		if w >= 0xD800 and w < 0xDC00 and u + 1 < units.size() and units[u + 1] >= 0xDC00 and units[u + 1] < 0xE000:
			s += char(0x10000 + ((w - 0xD800) << 10) + (units[u + 1] - 0xDC00))
			u += 2
			continue
		# (NUL: a Godot text cannot hold it; HZBinary's stand-in)
		s += char(0xE000) if w == 0 else char(w)
		u += 1
	return s


## The text of a collection (HyperZebra's: the short form when every element fits writeUTF's 65535 bytes)
static func encode(c: Dictionary) -> String:
	var parts: Array = []
	if c.a:
		parts = c.items
	else:
		for k in c.entries:
			parts.append(k)
			parts.append(c.entries[k])
	var coded: Array = []
	var long_form := false
	for p in parts:
		var bytes := _to_modified_utf8(str(p))
		if bytes.size() > 65535:
			long_form = true
		coded.append(bytes)
	var out := PackedByteArray()
	out.append((97 if c.a else 100) if long_form else (65 if c.a else 68))
	_put_int(out, size(c))
	for k in coded.size():
		var bytes: PackedByteArray = str(parts[k]).to_utf8_buffer() if long_form else coded[k]
		if long_form:
			_put_int(out, bytes.size())
		else:
			out.append(bytes.size() >> 8)
			out.append(bytes.size() & 0xFF)
		out.append_array(bytes)
	var text := PREFIX + Marshalls.raw_to_base64(out)
	if size(c) <= _CACHE_MAX_SIZE:
		if _cache.size() >= _CACHE_ENTRIES:
			_cache.erase(_cache.keys()[0])
		_cache[text] = for_copy(c)
	return text


static func for_copy(c: Dictionary) -> Dictionary:
	return {"a": true, "items": (c.items as Array).duplicate()} if c.a else {"a": false, "entries": (c.entries as Dictionary).duplicate()}


static func _put_int(out: PackedByteArray, v: int) -> void:
	out.append((v >> 24) & 0xFF)
	out.append((v >> 16) & 0xFF)
	out.append((v >> 8) & 0xFF)
	out.append(v & 0xFF)


static func _to_modified_utf8(s: String) -> PackedByteArray:
	var b := s.to_utf8_buffer()
	if b.size() == s.length():
		return b
	var plain := true
	for k in b.size():
		if b[k] >= 0xF0:
			plain = false
			break
	if plain:
		return b
	var out := PackedByteArray()
	for i in s.length():
		var cp := s.unicode_at(i)
		if cp > 0xFFFF:
			var v := cp - 0x10000
			for w in [0xD800 + (v >> 10), 0xDC00 + (v & 0x3FF)]:
				out.append(0xE0 | (w >> 12))
				out.append(0x80 | ((w >> 6) & 0x3F))
				out.append(0x80 | (w & 0x3F))
		else:
			out.append_array(char(cp).to_utf8_buffer())
	return out


# ============================================================================================== elements

## An array's index (TTalk.wholeNumber of the key, at least 1), or 0 when the key is none
static func index_of(key: String) -> int:
	var t := key.strip_edges()
	if t.is_valid_int():
		var n := t.to_int()
		return n if n > 0 and n <= 2147483647 else 0
	if t.is_valid_float():
		var d := t.to_float()
		if d == roundf(d) and absf(d) <= 2147483647.0 and d >= 1.0:
			return int(d)
	return 0


static func _index_error(key: String) -> Variant:
	return _fail("Array index must be an integer of at least 1: " + key, "配列の添字には1以上の整数が必要です: " + key)


## An element's key as HyperZebra keeps it (TTalk.elementKey: 3.0 is 3)
static func element_key(key: String) -> String:
	var n := key.length()
	if n < 3 or key[n - 1] != "0" or key[n - 2] != ".":
		return key
	var from := 1 if key[0] == "-" else 0
	if from >= n - 2:
		return key
	for i in range(from, n - 2):
		if key[i] < "0" or key[i] > "9":
			return key
	var whole := key.substr(0, n - 2)
	return "0" if whole == "-0" else whole


## An element (empty when there is none), or null with err (an array's key that is no index)
static func get_element(c: Dictionary, key: String) -> Variant:
	if not c.a:
		return c.entries.get(key, "")
	var i := index_of(key)
	if i == 0:
		return _index_error(key)
	return c.items[i - 1] if i <= c.items.size() else ""


## Puts an element into a collection being changed (an array grows with empty elements); false with err when it cannot
static func put_element(c: Dictionary, key: String, value: String) -> bool:
	if not c.a:
		c.entries[key] = value
		return true
	var i := index_of(key)
	if i == 0:
		_index_error(key)
		return false
	if i > MAX_SIZE:
		_fail("Array index is too large", "配列の添字が大きすぎます")
		return false
	while c.items.size() < i:
		c.items.append("")
	c.items[i - 1] = value
	return true


## From this length of its text a collection written into stays opened (write)
const _LARGE := 600
const _OPENED := 6
## The last large collections written into, the latest first: [its text, the collection, the text's bytes, a dictionary's
## {key: its number from 0}, the number of the element written last and where it is in the bytes]
static var _opened: Array = []


## The text of a large collection with one element changed or added: only that element's bytes are written, so a loop that
## fills an array of samples does not write the whole array each time; null when it is not for this (put_element, encode)
static func write(text: String, key: String, value: String) -> Variant:
	if text.length() < _LARGE:
		return null
	var bytes := _to_modified_utf8(value)
	if bytes.size() > 65535:
		return null
	var e: Array = []
	for i in _opened.size():
		if _opened[i][0] == text:
			e = _opened.pop_at(i)
			break
	if e.is_empty():
		var read := decode(text)
		if read.is_empty():
			return null
		var order := {}
		if not read.a:
			for k in read.entries:
				order[k] = order.size()
		e = [text, read, Marshalls.base64_to_raw(text.substr(PREFIX.length())), order, 0, 5]
	var raw: PackedByteArray = e[2]
	e[2] = null
	if raw[0] != 65 and raw[0] != 68:
		return null
	var array: bool = raw[0] == 65
	var n := size(e[1])
	var number: int = index_of(key) - 1 if array else e[3].get(key, n)
	if number < 0 or number >= MAX_SIZE:
		return null
	# (a copy: what is being read of the text before, a repeat for each, keeps its own)
	var c := for_copy(e[1])
	var head := PackedByteArray([bytes.size() >> 8, bytes.size() & 0xFF])
	var at := raw.size()
	if number >= n:
		if array:
			var gap := PackedByteArray()
			gap.resize(2 * (number - n))
			gap.fill(0)
			raw.append_array(gap)
			at = raw.size()
		else:
			var name := _to_modified_utf8(key)
			if name.size() > 65535:
				return null
			raw.append(name.size() >> 8)
			raw.append(name.size() & 0xFF)
			raw.append_array(name)
			e[3][key] = number
		raw.append_array(head)
		raw.append_array(bytes)
		var to := number + 1
		raw[1] = (to >> 24) & 0xFF
		raw[2] = (to >> 16) & 0xFF
		raw[3] = (to >> 8) & 0xFF
		raw[4] = to & 0xFF
	else:
		var from: int = e[4] if e[4] <= number else 0
		at = e[5] if e[4] <= number else 5
		for i in (number - from) * (1 if array else 2):
			at += 2 + (raw[at] << 8 | raw[at + 1])
		var p := at if array else at + 2 + (raw[at] << 8 | raw[at + 1])
		raw = raw.slice(0, p) + head + bytes + raw.slice(p + 2 + (raw[p] << 8 | raw[p + 1]))
	put_element(c, key, value)
	var out := PREFIX + Marshalls.raw_to_base64(raw)
	_opened.push_front([out, c, raw, e[3], number, at])
	if _opened.size() > _OPENED:
		_opened.pop_back()
	return out


static func delete_element(c: Dictionary, key: String) -> bool:
	if not c.a:
		c.entries.erase(key)
		return true
	var i := index_of(key)
	if i == 0:
		_index_error(key)
		return false
	if i <= c.items.size():
		c.items.remove_at(i - 1)
	return true


## The keys, one a line (an array's are 1…n; empty has none)
static func keys_of(c: Dictionary) -> Array:
	if c.is_empty():
		return []
	if c.a:
		return range(1, c.items.size() + 1).map(func(n: int) -> String: return str(n))
	return (c.entries as Dictionary).keys()


# ============================================================================================== as text

## The collection as a script shows it ([1, "a b"], {name: "Taro"}): the message box, &, a field's text
static func display(v: Variant) -> Variant:
	if not is_collection(v):
		return v
	var c := decode(v)
	if c.is_empty():
		return v
	var out := PackedStringArray()
	if c.a:
		for item in c.items:
			out.append(_display_element(item))
		return "[" + ", ".join(out) + "]"
	if _key_re == null:
		_key_re = RegEx.create_from_string("^[A-Za-z_][A-Za-z0-9_]*$")
	for k in c.entries:
		out.append((k if _key_re.search(k) != null else _quote(k)) + ": " + _display_element(c.entries[k]))
	return "{" + ", ".join(out) + "}"


static func _display_element(v: String) -> String:
	if is_collection(v):
		return str(display(v))
	if _number_re == null:
		_number_re = RegEx.create_from_string("^-?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)$")
	return v if _number_re.search(v) != null else _quote(v)


static func _quote(v: String) -> String:
	return "\"" + v.replace("\"", "\\\"") + "\""


# ============================================================================================== JSON (TalkJson)

static var _last_json := ""
static var _last_root: Variant = null
static var _last_ok := false


## JSONValue(json, key): the member, or an element by its number from 1; a key the object does not have, written as a path
## ("weather.temperature", "items.2.name"), walks down. A collection (what JSONValue gave) is walked the same way
static func json_value(json: String, key: String) -> Variant:
	err = []
	if is_collection(json):
		return _collection_value(json, key)
	var root = _parsed(json)
	if not err.is_empty():
		return null
	if not (root is Dictionary or root is Array):
		return _fail("The first argument to JSONValue must be an object or array", "JSONValueの最初の引数にはオブジェクトまたは配列が必要です")
	var node = _select(root, key)
	if not err.is_empty():
		return null
	return json_result(node)


static func _parsed(json: String) -> Variant:
	if _last_ok and _last_json == json:
		return _last_root
	var root = json_parse(json)
	if err.is_empty():
		_last_json = json
		_last_root = root
		_last_ok = true
	return root


static func _select(node: Variant, key: String) -> Variant:
	if node is Dictionary and (node as Dictionary).has(key):
		return node[key]
	if node is Array and not key.contains("."):
		var i := index_of(key)
		if i == 0:
			return _index_error(key)
		return node[i - 1] if i <= node.size() else null
	if not key.contains("."):
		return null
	for step in key.split(".", true):
		if node is Dictionary:
			node = (node as Dictionary).get(step)
		elif node is Array:
			var i := index_of(step)
			if i == 0:
				return null
			node = node[i - 1] if i <= node.size() else null
		else:
			return null
	return node


static func _collection_value(v: String, key: String) -> Variant:
	var c := decode(v)
	if c.is_empty():
		return _fail("Invalid collection data", "コレクションのデータが不正です")
	if not key.contains(".") or (not c.a and (c.entries as Dictionary).has(key)):
		return get_element(c, key)
	var node := v
	for step in key.split(".", true):
		if not is_collection(node):
			return ""
		var d := decode(node)
		if d.a and index_of(step) == 0:
			return ""
		node = str(get_element(d, step))
	return node


## A parsed JSON value as a script's value: text for the rest (null is empty), collections for objects and arrays
static func json_result(v: Variant) -> String:
	if v == null:
		return ""
	if v is String:
		return v
	if v is _Number:
		return (v as _Number).text
	if v is bool:
		return "true" if v else "false"
	if v is Array:
		return encode(new_array((v as Array).map(func(x: Variant) -> String: return json_result(x))))
	var d := new_dictionary()
	for k in v:
		d.entries[k] = json_result(v[k])
	return encode(d)


class _Number:
	extends RefCounted
	var text := ""


## The JSON text read strictly (TalkJson): Dictionary (in order), Array, String, _Number, bool or null; err when it is none
static func json_parse(json: String) -> Variant:
	err = []
	if json.length() > 16 * 1024 * 1024:
		return _fail("JSON is too large", "JSONが大きすぎます")
	var r := _JsonReader.new(json)
	var root = r.value(0)
	if not err.is_empty():
		return null
	r.space()
	if r.pos != json.length():
		return r.error("Extra characters after the value", "余分な文字があります")
	return root


class _JsonReader:
	extends RefCounted
	var src: String
	var pos := 0

	func _init(s: String) -> void:
		src = s

	func error(en: String, ja: String) -> Variant:
		return HZCollection._fail("Invalid JSON (position %d): %s" % [pos + 1, en], "JSONが不正です (位置 %d): %s" % [pos + 1, ja])

	func space() -> void:
		while pos < src.length() and src[pos] in [" ", "\n", "\r", "\t"]:
			pos += 1

	func take(c: String) -> bool:
		if pos < src.length() and src[pos] == c:
			pos += 1
			return true
		return false

	func digit() -> bool:
		return pos < src.length() and src[pos] >= "0" and src[pos] <= "9"

	func value(depth: int) -> Variant:
		if depth > 128:
			return error("Nesting is too deep", "入れ子が深すぎます")
		space()
		if pos >= src.length():
			return error("Missing value", "値がありません")
		var c := src[pos]
		if c == "\"":
			return string()
		if c == "{":
			pos += 1
			var out := {}
			space()
			if take("}"):
				return out
			while true:
				space()
				if pos >= src.length() or src[pos] != "\"":
					return error("A key must be a string", "キーには文字列が必要です")
				var key = string()
				if not HZCollection.err.is_empty():
					return null
				space()
				if not take(":"):
					return error(": is required", ": が必要です")
				var v = value(depth + 1)
				if not HZCollection.err.is_empty():
					return null
				out[key] = v
				space()
				if take("}"):
					return out
				if not take(","):
					return error(", or } is required", ", または } が必要です")
		if c == "[":
			pos += 1
			var out: Array = []
			space()
			if take("]"):
				return out
			while true:
				var v = value(depth + 1)
				if not HZCollection.err.is_empty():
					return null
				out.append(v)
				space()
				if take("]"):
					return out
				if not take(","):
					return error(", or ] is required", ", または ] が必要です")
		if src.substr(pos, 4) == "true":
			pos += 4
			return true
		if src.substr(pos, 5) == "false":
			pos += 5
			return false
		if src.substr(pos, 4) == "null":
			pos += 4
			return null
		if c == "-" or (c >= "0" and c <= "9"):
			return number()
		return error("Invalid JSON value", "JSONの値が不正です")

	func number() -> Variant:
		var start := pos
		take("-")
		if take("0"):
			if digit():
				return error("Extra leading zero in number", "数値の先頭に余分な0があります")
		else:
			if not digit():
				return error("Invalid number", "数値が不正です")
			while digit():
				pos += 1
		if take("."):
			if not digit():
				return error("Missing fractional digits", "小数部がありません")
			while digit():
				pos += 1
		if take("e") or take("E"):
			if not take("+"):
				take("-")
			if not digit():
				return error("Missing exponent digits", "指数部がありません")
			while digit():
				pos += 1
		var n := HZCollection._Number.new()
		n.text = src.substr(start, pos - start)
		return n

	func string() -> Variant:
		pos += 1
		var text := ""
		while pos < src.length():
			var c := src[pos]
			pos += 1
			if c == "\"":
				return text
			if c.unicode_at(0) < 0x20:
				return error("Control character in string", "文字列に制御文字があります")
			if c != "\\":
				text += c
				continue
			if pos >= src.length():
				return error("Incomplete escape sequence", "エスケープが不完全です")
			var e := src[pos]
			pos += 1
			match e:
				"\"", "\\", "/":
					text += e
				"b":
					text += char(8)
				"f":
					text += char(12)
				"n":
					text += "\n"
				"r":
					text += "\r"
				"t":
					text += "\t"
				"u":
					var u = hex4()
					if u == null:
						return null
					if u >= 0xD800 and u < 0xDC00:
						if pos + 2 > src.length() or src[pos] != "\\" or src[pos + 1] != "u":
							return error("Invalid Unicode surrogate pair", "Unicodeのペアが不正です")
						pos += 2
						var low = hex4()
						if low == null:
							return null
						if not (low >= 0xDC00 and low < 0xE000):
							return error("Invalid Unicode surrogate pair", "Unicodeのペアが不正です")
						text += char(0x10000 + ((u - 0xD800) << 10) + (low - 0xDC00))
					elif u >= 0xDC00 and u < 0xE000:
						return error("Invalid Unicode surrogate pair", "Unicodeのペアが不正です")
					else:
						text += char(0xE000) if u == 0 else char(u)
				_:
					return error("Invalid escape sequence", "エスケープが不正です")
		return error("Missing closing quote in string", "文字列の閉じ引用符がありません")

	func hex4() -> Variant:
		if pos + 4 > src.length():
			return error("Incomplete Unicode escape", "Unicodeエスケープが不完全です")
		var v := 0
		for i in 4:
			var c := src[pos]
			pos += 1
			var d := "0123456789abcdef".find(c.to_lower())
			if d < 0:
				return error("Invalid Unicode escape", "Unicodeエスケープが不正です")
			v = (v << 4) | d
		return v
