class_name HZFind
extends RefCounted
## Where find finds a text in a field's text, as HyperZebra (TTalk.findInText) and HyperCard do: the five kinds of find
## (normal, whole, string, word, chars), the case folded as the stack's encoding does it. HyperCard looks at the byte
## before a match in the stack's encoding: a word starts at a two-byte character or after a byte that is no letter.

## The stack's text encoding (HZStackData.text_encoding): japanese, roman, …
static var encoding := "japanese"


static func _space(c: int) -> bool:
	return c == 32 or c == 9 or c == 10 or c == 13 or c == 0x3000


static func _two_byte_encoding() -> bool:
	return encoding in ["japanese", "simplified_chinese", "traditional_chinese", "korean"]


## The bytes of c as HyperCard counts them (1 or 2)
static func char_bytes(c: int) -> int:
	if c < 0x80 or not _two_byte_encoding():
		return 1
	if encoding == "japanese" and ((c >= 0xFF61 and c <= 0xFF9F) or c == 0xA5 or c == 0x203E):
		return 1
	return 2


## The last byte of c in the stack's encoding (the second byte of a two-byte character), as near as Godot can tell
static func _last_byte(c: int) -> int:
	if c < 0x80:
		return c
	if encoding == "japanese":
		if c >= 0xFF61 and c <= 0xFF9F:
			return c - 0xFF61 + 0xA1
		# full-width ASCII (Ａ = 82 60, ０ = 82 4F, ＃ = 81 94): the second byte of letters and digits is a letter byte
		if c >= 0xFF10 and c <= 0xFF19:
			return 0x4F + (c - 0xFF10)
		if c >= 0xFF21 and c <= 0xFF3A:
			return 0x60 + (c - 0xFF21)
		if c >= 0xFF41 and c <= 0xFF5A:
			return 0x81 + (c - 0xFF41)
		# hiragana (あ = 82 A0…) and katakana (ア = 83 40…)
		if c >= 0x3041 and c <= 0x3093:
			return 0x9F + (c - 0x3041)
		if c >= 0x30A1 and c <= 0x30DF:
			return 0x40 + (c - 0x30A1)
		if c >= 0x30E0 and c <= 0x30F6:
			return 0x80 + (c - 0x30E0)
		# (other two-byte characters: a second byte that is no letter, as most kanji and signs have)
		return 0x80
	return 0xFF if char_bytes(c) == 1 else 0x80


## A byte find takes for part of a word: ASCII letters, digits and ', 0xA0-0xDF in Japanese, 0x80-0xFF otherwise
static func _letter_byte(b: int) -> bool:
	if (b >= 48 and b <= 57) or (b >= 65 and b <= 90) or (b >= 97 and b <= 122) or b == 39:
		return true
	if b < 0x80:
		return false
	if encoding == "japanese":
		return b >= 0xA0 and b <= 0xDF
	return true


## Can a normal find match start at text[i]?
static func word_start(text: String, i: int) -> bool:
	if i <= 0:
		return true
	var prev := text.unicode_at(i - 1)
	if _space(prev):
		return true
	if char_bytes(text.unicode_at(i)) == 2:
		return true
	var b := _last_byte(prev)
	if char_bytes(prev) == 2 and b >= 0x80 and encoding != "japanese":
		return true
	return not _letter_byte(b)


static func _one_byte_letter(c: int) -> bool:
	return char_bytes(c) == 1 and _letter_byte(_last_byte(c))


## The text as find and sort compare it: a Japanese stack folds A-Z only (full-width letters stay), any other all letters
static func fold(s: String) -> String:
	if encoding != "japanese":
		return s.to_lower()
	var b := s.to_utf8_buffer()
	var changed := false
	for k in b.size():
		if b[k] >= 65 and b[k] <= 90:
			b[k] += 32
			changed = true
	return b.get_string_from_utf8() if changed else s


static func _terms(q: String) -> PackedStringArray:
	var out := PackedStringArray()
	var cur := ""
	for k in q.length():
		if _space(q.unicode_at(k)):
			if cur != "":
				out.append(cur)
			cur = ""
		else:
			cur += q[k]
	if cur != "":
		out.append(cur)
	return out


## [from, to) of what find finds in text at or after from_index, or null; mode: normal, whole, string, word, chars
static func find_in(text: String, query: String, mode: String, from_index: int = 0) -> Variant:
	var t := fold(text)
	var q := fold(query).strip_edges()
	if q == "":
		return null
	from_index = maxi(0, from_index)
	if from_index > t.length():
		return null
	match mode:
		"string":
			var i := t.find(q, from_index)
			return null if i < 0 else [i, i + q.length()]
		"normal", "":
			var box: Variant = null
			for term in _terms(q):
				var i := t.find(term, from_index if box == null else 0)
				while i >= 0 and not word_start(text, i):
					i = t.find(term, i + 1)
				if i < 0:
					return null
				if box == null:
					var e := i + term.length()
					while e < text.length() and _one_byte_letter(text.unicode_at(e)):
						e += 1
					box = [i, e]
			return box
		"whole":
			var from := from_index
			while true:
				var i := t.find(q, from)
				if i < 0:
					return null
				var e := i + q.length()
				var end_ok := e >= text.length() or not _one_byte_letter(text.unicode_at(e))
				if end_ok and word_start(text, i):
					return [i, e]
				from = i + 1
			return null
	# word, chars: each word of the query matches a word somewhere (word) or is in one (chars); the box is the first's
	var box: Variant = null
	var n := t.length()
	for term in _terms(q):
		var hit: Variant = null
		var i := from_index if box == null else 0
		while i < n and hit == null:
			while i < n and _space(t.unicode_at(i)):
				i += 1
			if i >= n:
				break
			var ws := i
			while i < n and not _space(t.unicode_at(i)):
				i += 1
			var word := t.substr(ws, i - ws)
			if mode == "word" or mode == "words":
				if word == term:
					hit = [ws, i]
			else:
				var k := word.find(term)
				if k >= 0:
					hit = [ws + k, ws + k + term.length()]
		if hit == null:
			return null
		if box == null:
			box = hit
	return box
