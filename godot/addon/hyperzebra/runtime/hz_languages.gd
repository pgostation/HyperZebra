class_name HZLanguages
extends RefCounted
## The stack's own translations (HyperZebra's StackLanguages and the browser player's StackShown): gettext catalogs in the
## stack's Languages folder (exported to res://stack/files/Languages/<tag>.po), whose msgid is a text as the stack has it and
## whose msgstr is that text in the language of the tag. When there is a catalog for the language in use (Godot's locale,
## TranslationServer.get_locale(): "pt_BR" also finds pt.po), the names buttons show, pop-up choices, the lines of fields and
## the texts and buttons of answer and ask are drawn in it. Only the drawing changes: scripts still find a button by its own
## name, a field holds its own text. localizedText(text, value1…) gives a script a text in the language.

const FOLDER := "res://stack/files/Languages/"

## msgid → msgstr for the language in use (empty: none)
var entries := {}
## the language they are for
var language := ""
var _loaded := false
## the templates of the catalog ({1}, {2}… in the text), the most specific first
var _templates = null


## The tags to look for, the most specific first (International.fallbackChain): zh-TW also finds zh-Hant
static func chain(tag: String) -> Array:
	var out: Array = []
	var t := tag
	while t != "":
		out.append(t)
		var dash := t.rfind("-")
		t = "" if dash < 0 else t.substr(0, dash)
	var parts := tag.split("-")
	if parts[0] == "zh" and not (parts.size() > 1 and parts[1].length() == 4):
		var country := parts[parts.size() - 1] if parts.size() > 1 else ""
		var script := "zh-Hant" if country in ["TW", "HK", "MO"] else "zh-Hans"
		var generic := out.find("zh")
		out.insert(out.size() if tag == "zh" else generic, script)
	return out


## Godot's locale as a language tag: ja_JP → ja-JP, zh_Hant_TW → zh-Hant-TW
static func locale_tag() -> String:
	return TranslationServer.get_locale().replace("_", "-")


## The catalogs of the language in use (read again when the locale changes)
func load_for(tag: String) -> void:
	if _loaded and tag == language:
		return
	_loaded = true
	language = tag
	entries = {}
	_templates = null
	var tags := chain(tag)
	for i in range(tags.size() - 1, -1, -1):
		var path: String = FOLDER + tags[i] + ".po"
		if FileAccess.file_exists(path):
			var e := read_po(FileAccess.get_file_as_string(path))
			for k in e:
				entries[k] = e[k]


## A .po file's entries (International.Catalog.read): msgid → msgstr, without the header, fuzzy, empty and context entries
static func read_po(text: String) -> Dictionary:
	var out := {}
	var context = null
	var id = null
	var str = null
	var field := ""
	var fuzzy := false
	var value := ""
	var lines := text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
	lines.append("")
	var n := lines.size()
	for li in n:
		var s := lines[li].strip_edges()
		if li == 0 and s.begins_with("﻿"):
			s = s.substr(1).strip_edges()
		if s.begins_with("\"") and li < n - 1:
			if field == "":
				return out
			value += _unquote(s)
			continue
		if field == "msgctxt":
			context = value
		elif field == "msgid":
			id = value
		elif field == "msgstr":
			str = value
		field = ""
		var next := li == n - 1 or s == "" or s.begins_with("#") or s.begins_with("msgctxt") or (s.begins_with("msgid") and not s.begins_with("msgid_plural"))
		if next and str != null:
			if id != null and id != "" and (context == null or context == "") and not fuzzy and str != "":
				out[id] = str
			context = null
			id = null
			str = null
			fuzzy = false
		if s == "":
			continue
		if s.begins_with("#"):
			if s.begins_with("#,") and s.contains("fuzzy"):
				fuzzy = true
			continue
		var space := s.find(" ")
		if space < 0:
			return out
		var keyword := s.substr(0, space)
		if keyword == "msgstr[0]":
			keyword = "msgstr"
		elif keyword.begins_with("msgstr[") or keyword == "msgid_plural":
			keyword = "ignored"
		elif not (keyword in ["msgctxt", "msgid", "msgstr"]):
			return out
		field = keyword
		value = _unquote(s.substr(space + 1).strip_edges())
	return out


static func _unquote(s: String) -> String:
	if s.length() < 2 or not s.begins_with("\"") or not s.ends_with("\""):
		return ""
	var b := ""
	var i := 1
	while i < s.length() - 1:
		var ch := s[i]
		if ch == "\\" and i + 1 < s.length() - 1:
			i += 1
			match s[i]:
				"n":
					b += "\n"
				"t":
					b += "\t"
				"r":
					b += "\r"
				"\"":
					b += "\""
				"\\":
					b += "\\"
				_:
					b += "\\" + s[i]
		else:
			b += ch
		i += 1
	return b


## A text in the language: its translation (an indented line keeps its indent), or null when there is none
func lookup(text: String) -> Variant:
	if text == "" or entries.is_empty():
		return null
	if entries.has(text):
		return entries[text]
	var a := 0
	var b := text.length()
	while a < b and text[a] in [" ", "\t", "　"]:
		a += 1
	while b > a and text[b - 1] in [" ", "\t", "　"]:
		b -= 1
	if a == b:
		return null
	var core := text.substr(a, b - a)
	var s = null
	if (a > 0 or b < text.length()) and entries.has(core):
		s = entries[core]
	if s == null:
		s = _fill(core, 0)
	return null if s == null else text.substr(0, a) + s + text.substr(b)


## A text with returns as shown (TranslatedLines.of): each line looked up, a translation on one line (its returns spaces),
## blank lines and the returns between lines as they are
func lines(text: String) -> String:
	if entries.is_empty() or text == "":
		return text
	var out := ""
	var any := false
	var a := 0
	while true:
		var b := a
		while b < text.length() and text[b] != "\r" and text[b] != "\n":
			b += 1
		var sep := 0 if b >= text.length() else (2 if text[b] == "\r" and b + 1 < text.length() and text[b + 1] == "\n" else 1)
		var line := text.substr(a, b - a)
		var t = null if line.strip_edges() == "" else lookup(line)
		if t != null:
			t = t.replace("\r\n", " ").replace("\r", " ").replace("\n", " ")
		if t != null and t != line:
			any = true
		else:
			t = line
		out += t + text.substr(b, sep)
		if sep == 0:
			break
		a = b + sep
	return out if any else text


## localizedText(text, value1…): the text in the language (itself when there is none), {1}, {2}… replaced by the values
func localized_text(text: String, values: Array) -> String:
	var s = null if entries.is_empty() else lookup(text)
	if s == null and not entries.is_empty() and (text.contains("\r") or text.contains("\n")):
		var re := RegEx.create_from_string("\r\n|\r|\n")
		var b := ""
		var at := 0
		for m in re.search_all(text):
			var line := text.substr(at, m.get_start() - at)
			var t = lookup(line)
			b += (line if t == null else t) + m.get_string()
			at = m.get_end()
		var last := text.substr(at)
		var tl = lookup(last)
		s = b + (last if tl == null else tl)
	var r: String = text if s == null else s
	if values.is_empty() or not r.contains("{"):
		return r
	# (International.format: {n} is value n; {0} stays)
	var out := ""
	var i := 0
	while i < r.length():
		if r[i] == "{":
			var j := i + 1
			while j < r.length() and j - i < 4 and r[j] >= "0" and r[j] <= "9":
				j += 1
			if j > i + 1 and j < r.length() and r[j] == "}":
				var k := r.substr(i + 1, j - i - 1).to_int()
				if k >= 1 and k <= values.size():
					out += str(values[k - 1])
					i = j + 1
					continue
		out += r[i]
		i += 1
	return out


# ---- templates: {1}, {2}… in a text (StackLanguages.Template)

## [parts, slots, translation]: the written parts (one more than the slots) and the value number of each slot; null when
## the text has no {n}, two values side by side, or too little written text
static func _template(text: String, translation: String) -> Variant:
	var parts: Array = []
	var slots: Array = []
	var at := 0
	var part := ""
	while at < text.length():
		var n := -1
		var end := -1
		if text[at] == "{":
			var j := at + 1
			while j < text.length() and j - at < 4 and text[j] >= "0" and text[j] <= "9":
				j += 1
			if j > at + 1 and j < text.length() and text[j] == "}":
				n = text.substr(at + 1, j - at - 1).to_int()
				end = j + 1
		if n < 1:
			part += text[at]
			at += 1
			continue
		if not slots.is_empty() and part == "":
			return null
		parts.append(part)
		part = ""
		slots.append(n)
		at = end
	if slots.is_empty():
		return null
	parts.append(part)
	var fixed := "".join(PackedStringArray(parts)).strip_edges()
	if fixed.length() < 2 and (fixed == "" or fixed.unicode_at(0) < 0x80):
		return null
	return [parts, slots, translation]


static func _fixed_length(t: Array) -> int:
	var n := 0
	for p in t[0]:
		n += p.length()
	return n


func _all_templates() -> Array:
	if _templates == null:
		_templates = []
		for k in entries:
			if k.contains("{"):
				var t = _template(k, entries[k])
				if t != null:
					_templates.append(t)
		_templates.sort_custom(func(x, y):
			var fx := _fixed_length(x)
			var fy := _fixed_length(y)
			if fx != fy:
				return fx > fy
			if x[1].size() != y[1].size():
				return x[1].size() < y[1].size()
			return "|".join(PackedStringArray(x[0])) < "|".join(PackedStringArray(y[0])))
	return _templates


## The values of a text a template makes (value n at index n-1), or null when it does not make it
static func _values(t: Array, text: String) -> Variant:
	var parts: Array = t[0]
	var slots: Array = t[1]
	if not text.begins_with(parts[0]) or not text.ends_with(parts[parts.size() - 1]) \
			or text.length() < parts[0].length() + parts[parts.size() - 1].length() + slots.size():
		return null
	var mx := 0
	for n in slots:
		mx = maxi(mx, n)
	var v: Array = []
	v.resize(mx)
	return v if _match(t, text, parts[0].length(), 0, v) else null


static func _match(t: Array, text: String, at: int, slot: int, v: Array) -> bool:
	var parts: Array = t[0]
	var slots: Array = t[1]
	var next: String = parts[slot + 1]
	var last := slot == slots.size() - 1
	var i := text.length() - next.length() if last else text.find(next, at + 1)
	while i > at and i >= 0:
		if last and not text.substr(i).begins_with(next):
			break
		var value := text.substr(at, i - at)
		var old = v[slots[slot] - 1]
		if old == null or old == value:
			v[slots[slot] - 1] = value
			if last or _match(t, text, i + next.length(), slot + 1, v):
				return true
			v[slots[slot] - 1] = old
		i = -1 if last else text.find(next, i + 1)
	return false


static func _fill_values(translation: String, values: Array) -> String:
	var b := ""
	var i := 0
	while i < translation.length():
		var c := translation[i]
		var j := i + 1
		if c == "{":
			while j < translation.length() and j - i < 4 and translation[j] >= "0" and translation[j] <= "9":
				j += 1
		if c == "{" and j > i + 1 and j < translation.length() and translation[j] == "}":
			var n := translation.substr(i + 1, j - i - 1).to_int()
			if n >= 1 and n <= values.size() and values[n - 1] != null:
				b += values[n - 1]
				i = j + 1
				continue
		b += c
		i += 1
	return b


## The text made by one of the catalog's templates, with its values in the translation (a value has its own translation
## when the catalog has one, two levels deep); null: none makes it
func _fill(text: String, depth: int) -> Variant:
	for t in _all_templates():
		var v = _values(t, text)
		if v == null:
			continue
		if depth < 2:
			for i in v.size():
				if v[i] == null or v[i] == "":
					continue
				var own = entries.get(v[i])
				if own == null and not v[i].contains("{") and v[i].length() < text.length():
					own = _fill(v[i], depth + 1)
				if own != null:
					v[i] = own
		return _fill_values(t[2], v)
	return null
