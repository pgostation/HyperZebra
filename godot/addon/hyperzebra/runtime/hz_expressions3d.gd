@tool
class_name HZExpressions3D
extends RefCounted
## The expressions of 3D models (Expressions3D, MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.5): a made figure's morphs (blink, smile,
## open …) and a file model's (HZGlb3D: VRM 1.0 aa, ih, ou, ee, oh, blink …; VRM 0.x A, I, U, E, O, Blink …; glTF target
## names) are set the same way, by the expression property ("aa 0.8, blink 1") and by EXPRESSION3D tracks of a timeline (the
## weight in % of one, over the property's). Names are read without regard to case, and one model's word stands for
## another's where they mean the same: open is aa (VRM 1.0), A (VRM 0.x) or jawOpen (ARKit's names) and the other way round,
## a VRM 0.x vowel the VRM 1.0 one, blink both eyes' blinks when there is no blink of both.

## Japanese words for the expressions
const WORDS := {"まばたき": "blink", "笑う": "smile", "口": "open", "怒る": "angry", "驚く": "surprised",
	"あ": "aa", "い": "ih", "う": "ou", "え": "ee"}
## Words that mean the same (each group's names, any of them for any other)
const SAME := [
	["open", "aa", "a", "jawopen", "mouthopen", "mouth_open"],
	["ih", "i"], ["ou", "u"], ["ee", "e"], ["oh", "o"],
	["happy", "joy", "smile"], ["sad", "sorrow"], ["relaxed", "fun"], ["surprised", "surprise"],
	["blinkleft", "blink_l", "eyeblinkleft"], ["blinkright", "blink_r", "eyeblinkright"]]

static var _number: RegEx = null
static var _words: RegEx = null


## The model's names a word stands for (one, or both eyes for blink); empty when none
static func resolve(names: PackedStringArray, word: String) -> PackedStringArray:
	var w := word.strip_edges().to_lower()
	w = WORDS.get(w, w)
	var own := _find(names, w)
	if own != "":
		return PackedStringArray([own])
	for group in SAME:
		if not (group as Array).has(w):
			continue
		for other in group:
			var o := _find(names, other)
			if o != "":
				return PackedStringArray([o])
	if w == "blink":
		var l := resolve(names, "blinkleft")
		var r := resolve(names, "blinkright")
		if not l.is_empty() and not r.is_empty():
			return PackedStringArray([l[0], r[0]])
	return PackedStringArray()


static func _find(names: PackedStringArray, lower: String) -> String:
	for n in names:
		if n.to_lower() == lower:
			return n
	return ""


## Java's Float.parseFloat: the number a word is, or null
static func _float(s: String) -> Variant:
	if _number == null:
		_number = RegEx.create_from_string("^[+-]?(NaN|Infinity|(([0-9]+\\.?[0-9]*|\\.[0-9]+)([eE][+-]?[0-9]+)?))[fFdD]?$")
	var t := s.strip_edges()
	var m := _number.search(t)
	if m == null:
		return null
	var body := m.get_string(1)
	if body == "NaN":
		return NAN
	if body == "Infinity":
		return -INF if t.begins_with("-") else INF
	return t.trim_suffix(t.right(1)).to_float() if "fFdD".contains(t.right(1)) else t.to_float()


## An expression as the model's names and weights (0-1): "smile,0.8" / "aa 0.8, blink 1" / "smile" (1), in the order given;
## {"bad": word} when a word is none of the model's
static func parse(names: PackedStringArray, text: String) -> Dictionary:
	var out := {}
	if text.strip_edges() == "":
		return {"weights": out}
	if _words == null:
		_words = RegEx.create_from_string("[^ \\t\\n\\x0B\\f\\r]+")
	var items := PackedStringArray()
	for m in _words.search_all(text.replace(",", " ")):
		items.append(m.get_string())
	var i := 0
	while i < items.size():
		var word := items[i]
		var k := 1.0
		if i + 1 < items.size():
			var x = _float(items[i + 1])
			if x != null:
				k = float(x)
				i += 1
		if not is_finite(k):
			k = 0.0
		var real := resolve(names, word)
		if real.is_empty():
			return {"bad": word}
		for r in real:
			out[r] = _f32(clampf(k, 0.0, 1.0))
		i += 1
	return {"weights": out}


## The node's expression now: its expression property, with what a timeline playing gives it (EXPRESSION3D, in %) in place
## of the same names; empty when none. Unknown names are left out.
static func current(n: HZNode3D, names: PackedStringArray) -> Dictionary:
	var parsed := parse(names, n.expression)
	var out: Dictionary = parsed.get("weights", {})
	var live = n.animated_expressions
	if live != null:
		for channel in live:
			for r in resolve(names, channel):
				out[r] = _f32(clampf(float(live[channel]) / 100.0, 0.0, 1.0))
	return out


## A weight as HyperZebra keeps it (a Java float)
static func _f32(v: float) -> float:
	return PackedFloat32Array([v])[0]


## A file model's binds an expression moves: [glTF node, morph index, weight × the expression's] in order (Expressions3D.adjust:
## each name's morph weights added to the clip's, held to 0-1)
static func binds(model: Dictionary, weights: Dictionary) -> Array:
	var out := []
	var all: Dictionary = model.get("expressions", {})
	for name in weights:
		var list = all.get(name)
		if list == null or float(weights[name]) <= 0:
			continue
		for b in list:
			out.append([b[0], b[1], float(b[2]) * float(weights[name])])
	return out
