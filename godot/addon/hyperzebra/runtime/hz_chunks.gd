class_name HZChunks
extends RefCounted
## Chunks of a text (char, word, item, line) as HyperZebra counts, reads, puts into and deletes them (TTalk.getChunk,
## replaceChunk, deleteChunk). Numbers are from 1; an ordinal is a code: -1 all of the text, -2 the last, -3 the middle,
## -4 any. A word is cut by spaces, tabs, returns and the full-width space; a "quoted" part is one word. An item or line
## after a delimiter that ends the text is no chunk ("a," has 1 item), and a last item of blanks only is none in a count.

const WHOLE := -2147483648
## A Japanese stack (HyperCard J): a word also ends where one-byte and two-byte characters meet ("abcあいう" = abc / あいう,
## "1あ2" = 3 words). The runtime sets it when it opens a stack (HZStackData.text_encoding).
static var japanese_words := false

## The delimiters of the long text read last, for line n (item n) of it again and again, as a loop over its lines reads
## them: made when the same text is read a second time (a text that changes each time is not worth it)
const _CACHE_MIN := 256
static var _c_kind := &""
static var _c_delim := ""
static var _c_src := ""
## the text as counted (lines: its returns made one) and where each delimiter in it is
static var _c_text := ""
static var _c_ends := PackedInt32Array()
## the text read before, not cached yet
static var _c_seen_kind := &""
static var _c_seen_delim := ""
static var _c_seen := ""


## Two bytes in Shift-JIS: everything but ASCII, half-width katakana and the Mac's one-byte extras
static func is_double_byte(c: int) -> bool:
	return not (c < 0x80 or (c >= 0xFF61 and c <= 0xFF9F) or c == 0xA0 or c == 0xA9 or c == 0x2122 or c == 0xA5)


static func kind_of(word: String) -> StringName:
	match word.to_lower():
		"char", "chars", "character", "characters", "byte", "bytes":
			# (LiveCode's byte of binary data, one character a byte: HyperZebra's TalkWords.byteChunks makes it char)
			return &"char"
		"word", "words":
			return &"word"
		"item", "items":
			return &"item"
		"line", "lines":
			return &"line"
	return &""


static func _separator(c: String) -> bool:
	return c == " " or c == "\t" or c == "\n" or c == "\r" or c == "　"


static func _word_end(s: String, from: int) -> int:
	var n := s.length()
	var i := from
	var jp := japanese_words
	var wide := is_double_byte(s.unicode_at(from)) if from < n else false
	while i < n and not _separator(s[i]):
		if jp and i > from and is_double_byte(s.unicode_at(i)) != wide:
			break
		if s[i] == "\"":
			var close := s.find("\"", i + 1)
			if close < 0:
				return n
			i = close + 1
			if jp and i < n:
				wide = is_double_byte(s.unicode_at(i - 1))
		else:
			i += 1
	return i


static func _delimiter(kind: StringName, item_delimiter: String) -> String:
	if kind == &"line":
		return "\n"
	if kind == &"item":
		return item_delimiter if item_delimiter != "" else ","
	return " "


static func normalize_lines(s: String) -> String:
	if not s.contains("\r"):
		return s
	return s.replace("\r\n", "\n").replace("\r", "\n")


## [start, end) of each chunk; item and line: an empty text is one empty chunk (for padding when putting)
static func ranges(kind: StringName, s: String, item_delimiter: String) -> Array:
	var out: Array = []
	var n := s.length()
	if kind == &"char":
		for i in n:
			out.append([i, i + 1])
	elif kind == &"word":
		var i := 0
		while i < n:
			while i < n and _separator(s[i]):
				i += 1
			if i >= n:
				break
			var from := i
			i = _word_end(s, from)
			out.append([from, i])
	else:
		var d := _delimiter(kind, item_delimiter)
		var from := 0
		while true:
			var at := s.find(d, from)
			if at < 0:
				if from == n and n > 0 and not out.is_empty():
					break
				out.append([from, n])
				break
			out.append([from, at])
			from = at + d.length()
	return out


static func count(kind: StringName, s: String, item_delimiter: String) -> int:
	match kind:
		&"char":
			return s.length()
		&"word":
			return ranges(kind, s, item_delimiter).size()
	var d := _delimiter(kind, item_delimiter)
	var c := 1
	if _cached(kind, s, d):
		# (one more than the delimiters, but for one that ends the text)
		s = _c_text
		c = _c_ends.size() + 1
		if not _c_ends.is_empty() and _c_ends[_c_ends.size() - 1] + d.length() == s.length():
			c -= 1
	else:
		if kind == &"line":
			s = normalize_lines(s)
		if s == "":
			return 0
		if d.length() == 1:
			# (Godot's own count: the same as the walk below for a delimiter of one character)
			c = 1 + s.count(d) - (1 if s.ends_with(d) else 0)
		else:
			var from := 0
			while true:
				var at := s.find(d, from)
				if at < 0:
					break
				from = at + d.length()
				if from == s.length():
					break
				c += 1
	if s == "":
		return 0
	if kind == &"item" and c > 0:
		# (HyperCard 2.4: a last item of nothing but blanks is no item: " " has 0 items, "a, " has 1)
		var at := s.rfind(d)
		var last := s if at < 0 else s.substr(at + d.length())
		if last != "" and last.strip_edges() == "" and not last.contains("　"):
			c -= 1
	return c


## The number an ordinal code stands for in s (last, middle, any), WHOLE for -1, or 0
static func _ordinal(code: int, kind: StringName, s: String, item_delimiter: String, rng: HZRandom) -> int:
	var c := count(kind, s, item_delimiter)
	match code:
		-1:
			return WHOLE
		-2:
			return c
		-3:
			return c / 2 + 1
		-4:
			return rng.randi_range(1, maxi(1, c))
	return 0


## chunk start (to end, or has_end false) of s
static func get_chunk(kind: StringName, start: int, end: int, has_end: bool, s: String, item_delimiter: String, rng: HZRandom) -> String:
	if not has_end:
		end = start
	if start < 0:
		if has_end:
			return ""
		start = _ordinal(start, kind, s, item_delimiter, rng)
		end = start
		if start == WHOLE:
			return s
	if not has_end and start < 1:
		return ""
	if start < 1:
		start = 1
	if end < start:
		end = end if kind == &"char" else start
	if end < start:
		return ""
	if (kind == &"line" or kind == &"item") and _cached(kind, s, _delimiter(kind, item_delimiter)):
		return _cached_chunk(start, end)
	if kind == &"line":
		s = normalize_lines(s)
	match kind:
		&"char":
			if start > s.length():
				return ""
			return s.substr(start - 1, mini(end, s.length()) - (start - 1))
		&"word":
			var r := ranges(kind, s, item_delimiter)
			if start > r.size():
				return ""
			var b: int = mini(end, r.size())
			return s.substr(r[start - 1][0], r[b - 1][1] - r[start - 1][0])
	if s == "":
		return ""
	var d := _delimiter(kind, item_delimiter)
	if start == end:
		# (one line or item: Godot's own search, as _delimited finds it)
		var first := s.find(d)
		if start == 1:
			return s if first < 0 else s.substr(0, first)
		return "" if first < 0 else s.get_slice(d, start - 1)
	return _delimited(s, d, start, end)


## Is s the long text whose delimiters are known (made now when s was read just before)?
static func _cached(kind: StringName, s: String, d: String) -> bool:
	if s.length() < _CACHE_MIN:
		return false
	if kind == _c_kind and d == _c_delim and s == _c_src:
		return true
	if not (kind == _c_seen_kind and d == _c_seen_delim and s == _c_seen):
		_c_seen_kind = kind
		_c_seen_delim = d
		_c_seen = s
		return false
	_c_seen = ""
	_c_kind = kind
	_c_delim = d
	_c_src = s
	_c_text = normalize_lines(s) if kind == &"line" else s
	_c_ends = PackedInt32Array()
	var from := 0
	while true:
		var at := _c_text.find(d, from)
		if at < 0:
			break
		_c_ends.append(at)
		from = at + d.length()
	return true


## Chunk start to end of the cached text (start >= 1, end >= start), as _delimited cuts it
static func _cached_chunk(start: int, end: int) -> String:
	var s := _c_text
	var n := s.length()
	if n == 0 or start - 1 > _c_ends.size():
		return ""
	var from := 0 if start == 1 else _c_ends[start - 2] + _c_delim.length()
	if from == n and start > 1:
		return ""
	var to := _c_ends[end - 1] if end - 1 < _c_ends.size() else n
	return s.substr(from, to - from)


static func _delimited(s: String, d: String, start: int, end: int) -> String:
	var n := s.length()
	var from := 0
	for k in range(1, start):
		var at := s.find(d, from)
		if at < 0:
			return ""
		from = at + d.length()
	if from == n and start > 1:
		return ""
	var to := n
	var pos := from
	for k in range(start, end + 1):
		var at := s.find(d, pos)
		if at < 0:
			to = n
			break
		to = at
		pos = at + d.length()
		if pos == n:
			if k < end:
				to = n
			break
	return s.substr(from, to - from)


## s with chunk start to end replaced by v (put into); past the end item/line pad with delimiters, char and word add v
static func replace(kind: StringName, start: int, end: int, v: String, s: String, item_delimiter: String, rng: HZRandom) -> String:
	if kind == &"line":
		s = normalize_lines(s)
	if start < 0 and end == start:
		start = _ordinal(start, kind, s, item_delimiter, rng)
		end = start
		if start == WHOLE:
			return v
	if start < 1:
		start = 1
	if end < start and kind != &"char":
		end = start
	if kind == &"char":
		var n := s.length()
		if start > n:
			return s + v
		var from := start - 1
		var to := from if end < start else mini(end, n)
		return s.substr(0, from) + v + s.substr(to)
	var r := ranges(kind, s, item_delimiter)
	var c := r.size()
	if start > c:
		var out := s
		if kind != &"word":
			var d := _delimiter(kind, item_delimiter)
			var have := 1 if s.length() > 0 and s.ends_with(d) else 0
			for i in range(c + have, start):
				out += d
		return out + v
	var from: int = r[start - 1][0]
	var to: int = from if end < start else r[mini(end, c) - 1][1]
	return s.substr(0, from) + v + s.substr(to)


## s without chunk start to end (and the delimiter that goes with it)
static func delete(kind: StringName, start: int, end: int, s: String, item_delimiter: String, rng: HZRandom) -> String:
	if kind == &"line":
		s = normalize_lines(s)
	if start < 0 and end == start:
		start = _ordinal(start, kind, s, item_delimiter, rng)
		end = start
		if start == WHOLE:
			return ""
	if start < 1:
		start = 1
	if end < start:
		end = end if kind == &"char" else start
	if kind == &"char":
		var n := s.length()
		if n == 0 or start > n:
			return s
		end = mini(end, n)
		if end < start:
			return s
		return s.substr(0, start - 1) + s.substr(end)
	var r := ranges(kind, s, item_delimiter)
	var c := r.size()
	if s.length() == 0 or start > c:
		return s
	end = mini(end, c)
	if end < start:
		return s
	var from: int = r[start - 1][0]
	var to: int = r[end - 1][1]
	if kind == &"line":
		if to < s.length() and s[to] == "\n":
			to += 1
	elif end < c:
		to = r[end][0]
	elif start > 1:
		from = r[start - 2][1]
	return s.substr(0, from) + s.substr(to)


## [from, to) of chunk start to end in s (for select and the like), [-1, -1] for none
static func span(kind: StringName, start: int, end: int, has_end: bool, s: String, item_delimiter: String, rng: HZRandom) -> Array:
	if not has_end:
		end = start
	if start < 0:
		start = _ordinal(start, kind, s, item_delimiter, rng)
		end = start
		if start == WHOLE:
			return [0, s.length()]
	if start < 1:
		start = 1
	if end < start:
		end = end if kind == &"char" else start
	if kind == &"char":
		if start > s.length() + 1:
			return [s.length(), s.length()]
		return [start - 1, clampi(end, start - 1, s.length())]
	var r := ranges(kind, s, item_delimiter)
	if start > r.size():
		return [s.length(), s.length()]
	return [r[start - 1][0], r[mini(end, r.size()) - 1][1]]


## repeat for each: the chunks of s
static func each(kind: StringName, s: String, item_delimiter: String) -> Array:
	if kind == &"line":
		s = normalize_lines(s)
	var out: Array = []
	if s == "" and kind != &"char" and kind != &"word":
		return out
	for r in ranges(kind, s, item_delimiter):
		out.append(s.substr(r[0], r[1] - r[0]))
	return out
