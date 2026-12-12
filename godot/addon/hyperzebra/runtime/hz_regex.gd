class_name HZRegex
extends RefCounted
## The regular-expression functions (HyperZebra's TalkRegex, LiveCode's names and arguments): matchText(text, pattern
## [, var1, …]) is true when the pattern occurs and gives the groups' texts, matchChunk(text, pattern [, start1, end1, …])
## their character positions, replaceText(text, pattern, replacement) replaces every match (\1 or $1 is group 1, ${name} a
## named group, \\ a backslash; a $ not followed by a group that exists stays as it is). HyperZebra's patterns are Java's,
## Godot's PCRE2: they read the same for the most part (Java's \p{Alpha} and the like are given PCRE2's form).
## Errors: null and [English, Japanese] in HZRegex.err.

const _CACHE_SIZE := 64

static var err: Array = []
static var _cache := {}

## Java's POSIX classes PCRE2 does not have, as PCRE2 writes them
const _JAVA_CLASSES := {"Lower": "a-z", "Upper": "A-Z", "ASCII": "\\x00-\\x7F", "Alpha": "a-zA-Z", "Digit": "0-9",
	"Alnum": "a-zA-Z0-9", "Punct": "!-/:-@\\[-`{-~", "Graph": "!-~", "Print": " -~", "Blank": " \\t", "Cntrl": "\\x00-\\x1F\\x7F",
	"XDigit": "0-9a-fA-F", "Space": " \\t\\n\\x0B\\f\\r", "javaLowerCase": "\\p{Ll}", "javaUpperCase": "\\p{Lu}",
	"IsAlphabetic": "\\p{L}", "IsLetter": "\\p{L}", "IsDigit": "\\p{Nd}"}


static func _compile(pattern: String) -> RegEx:
	err = []
	var hit = _cache.get(pattern)
	if hit != null:
		return hit
	var r := RegEx.new()
	if r.compile(_pcre(pattern)) != OK:
		err = ["Invalid regular expression: " + pattern, "正規表現が正しくありません: " + pattern]
		return null
	if _cache.size() >= _CACHE_SIZE:
		_cache.erase(_cache.keys()[0])
	_cache[pattern] = r
	return r


## \p{Alpha} → [a-zA-Z] (inside a bracket: its range), \P{Alpha} → [^a-zA-Z]
static func _pcre(pattern: String) -> String:
	if not (pattern.contains("\\p{") or pattern.contains("\\P{")):
		return pattern
	var out := ""
	var i := 0
	var in_class := false
	while i < pattern.length():
		var c := pattern[i]
		if c == "\\" and i + 1 < pattern.length():
			var d := pattern[i + 1]
			if (d == "p" or d == "P") and i + 2 < pattern.length() and pattern[i + 2] == "{":
				var close := pattern.find("}", i + 3)
				var name := pattern.substr(i + 3, close - i - 3) if close > 0 else ""
				name = name.trim_prefix("Is") if not _JAVA_CLASSES.has(name) and _JAVA_CLASSES.has(name.trim_prefix("Is")) else name
				if close > 0 and _JAVA_CLASSES.has(name):
					var set_: String = _JAVA_CLASSES[name]
					if in_class and d == "p":
						out += set_
					else:
						out += ("[^" if d == "P" else "[") + set_ + "]"
					i = close + 1
					continue
			out += c + d
			i += 2
			continue
		if c == "[" and not in_class:
			in_class = true
		elif c == "]" and in_class:
			in_class = false
		out += c
		i += 1
	return out


## The groups of the first match (0: the whole match; a group that took no part is empty), [] when none, null on error
static func match_text(text: String, pattern: String) -> Variant:
	var r := _compile(pattern)
	if r == null:
		return null
	var m := r.search(text)
	if m == null:
		return []
	var out: Array = []
	for g in r.get_group_count() + 1:
		out.append(m.get_string(g) if m.get_start(g) >= 0 else "")
	return out


## The 1-based positions (the end inclusive) of each group's text, or of the whole match when the pattern has no groups; a
## group that took no part has empty positions. [] when nothing matches, null on error
static func match_chunk(text: String, pattern: String) -> Variant:
	var r := _compile(pattern)
	if r == null:
		return null
	var m := r.search(text)
	if m == null:
		return []
	var n := r.get_group_count()
	var first := 0 if n == 0 else 1
	var out: Array = []
	for g in range(first, n + 1):
		if m.get_start(g) < 0:
			out.append("")
			out.append("")
		else:
			out.append(str(m.get_start(g) + 1))
			out.append(str(m.get_end(g)))
	return out


static func replace_text(text: String, pattern: String, replacement: String) -> Variant:
	var r := _compile(pattern)
	if r == null:
		return null
	var out := ""
	var last := 0
	var from := 0
	var groups := r.get_group_count()
	var names := r.get_names()
	while from <= text.length():
		var m := r.search(text, from)
		if m == null:
			break
		out += text.substr(last, m.get_start() - last)
		out += _replacement(m, replacement, groups, names)
		last = m.get_end()
		# (after an empty match the next search starts one further: Java's find)
		from = m.get_end() + 1 if m.get_end() == m.get_start() else m.get_end()
	return out + text.substr(last)


static func _replacement(m: RegExMatch, rep: String, groups: int, names: PackedStringArray) -> String:
	var out := ""
	var i := 0
	while i < rep.length():
		var c := rep[i]
		if c == "\\" and i + 1 < rep.length():
			var d := rep[i + 1]
			if d == "\\":
				out += "\\"
				i += 2
				continue
			if d >= "0" and d <= "9" and int(d) <= groups:
				out += _group(m, int(d))
				i += 2
				continue
		elif c == "$" and i + 1 < rep.length():
			var d := rep[i + 1]
			if d >= "0" and d <= "9":
				# (the longest group number that exists: $12 is group 12 when there are 12 groups, else group 1 and "2")
				var n := int(d)
				var j := i + 2
				while j < rep.length() and rep[j] >= "0" and rep[j] <= "9":
					var longer := n * 10 + int(rep[j])
					if longer > groups:
						break
					n = longer
					j += 1
				if n <= groups:
					out += _group(m, n)
					i = j
					continue
			elif d == "{":
				var close := rep.find("}", i + 2)
				if close > 0:
					var name := rep.substr(i + 2, close - i - 2)
					if name in names:
						out += m.get_string(name)
						i = close + 1
						continue
		out += c
		i += 1
	return out


static func _group(m: RegExMatch, g: int) -> String:
	return m.get_string(g) if m.get_start(g) >= 0 else ""
