class_name HZTalk
extends RefCounted
## HyperZebraTalk read while the game runs (GODOT-INTEROP-SPEC-ja.md §7.6): do, value, send with values, and the lines of a
## script HyperZebra did not make into GDScript (the generated code passes the handler's variables in a Dictionary, by
## their lower-case names, and takes them back after the line). A line is read once into a small tree and kept.
## The tree: expressions and statements are Arrays whose first element says what they are; object references are
## Dictionaries {type, layer, by, key, parent}. What the words do is the runtime's (HZ): the same functions the
## generated GDScript calls.

var hz: Node
var _cache := {}
var _t: Array = []
var _p := 0

const ORDINALS := {"first": 1, "second": 2, "third": 3, "fourth": 4, "fifth": 5, "sixth": 6, "seventh": 7, "eighth": 8,
	"ninth": 9, "tenth": 10}
const RELATIVE := ["last", "middle", "mid", "any", "next", "prev", "previous", "this"]
## HyperZebra's constants (TTalk.constantSet): lf, crlf and eof are variables there
const CONSTANTS := {"empty": "", "true": true, "false": false, "space": " ", "tab": "\t", "return": "\n", "cr": "\n",
	"linefeed": "\r", "formfeed": "\f", "quote": "\"", "comma": ",", "colon": ":", "semicolon": ";", "slash": "/",
	"backslash": "\\", "zero": 0, "one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "seven": 7, "eight": 8,
	"nine": 9, "ten": 10, "up": "up", "down": "down"}
## Commands of HyperCard the runtime reads from their words
## Words that may follow a number with no space (put 1-.2into x, if a is 1then): the number ends there
const GLUED_WORDS := ["into", "then", "to", "and", "or", "before", "after", "else", "of", "mod", "div", "is", "contains",
	"from", "by", "with", "in"]
const BUILTIN_WORDS := ["flash", "reset", "dial", "print", "close", "open", "start", "stop", "save", "edit", "help",
	"push", "pop", "mark", "unmark", "sort", "find", "select", "click", "drag", "type", "choose", "convert", "create",
	"read", "write", "import", "export", "speak", "debug", "picture", "palette", "move"]
const PART_WORDS := {"button": "button", "buttons": "button", "btn": "button", "btns": "button", "field": "field",
	"fields": "field", "fld": "field", "flds": "field", "part": "part", "parts": "part", "sprite": "sprite", "sprites": "sprite",
	"emitter2d": "emitter2d", "picturelayer2d": "picturelayer2d", "tilelayer2d": "tilelayer2d", "tileset2d": "tileset2d"}
## What create makes of the sprite layer's things, besides emitter2D (_create2d)
const CREATED_2D := ["sprite", "template2d", "tileset2d", "tilelayer2d", "picturelayer2d"]
## The words of a 3D node (3D-BASIC-SPEC-ja.md §4.2): model3D, camera3D, light3D, emitter3D, node3D (any kind)
const NODE3D_WORDS := ["model3d", "camera3d", "light3d", "emitter3d", "node3d"]
const LAYER_WORDS := {"card": "card", "cd": "card", "cards": "card", "cds": "card", "background": "background",
	"bkgnd": "background", "bg": "background", "backgrounds": "background", "bkgnds": "background", "bgs": "background"}
## One value after the word (length of x, the abs of -2): the functions HyperCard lets be written "<name> of <value>"
const OF_FUNCTIONS := ["length", "len", "abs", "sqrt", "sin", "cos", "tan", "atan", "exp", "exp1", "exp2", "ln", "ln1",
	"log2", "log10", "trunc", "round", "chartonum", "numtochar", "value", "random", "average", "max", "min", "sum",
	"annuity", "compound", "number", "offset", "tolower", "toupper", "keys", "urlencode", "urldecode",
	"base64encode", "base64decode", "md5digest", "sha1digest", "trim", "length"]
## the <word> without "of": functions of HyperCard (the rest are properties of HyperCard)
const THE_FUNCTIONS := ["date", "time", "ticks", "seconds", "secs", "milliseconds", "millisecs", "mouse", "mouseh",
	"mousev", "mouseloc", "mouseclick", "clickh", "clickv", "clickloc", "clicktext", "clickchunk", "clickline",
	"shiftkey", "optionkey", "commandkey", "cmdkey", "controlkey", "capslockkey", "keysdown", "result", "paramcount", "params",
	"target", "selection", "selectedtext", "selectedchunk", "selectedline", "selectedfield", "selectedloc",
	"foundtext", "foundchunk", "foundline", "foundfield", "sound", "tool", "version", "systemversion", "environment", "platform",
	"interpreter", "xionname", "xionversion",
	"screenrect", "screenloc", "screenrects", "workingscreenrects", "workingscreenrect", "diskspace", "heapspace", "stackspace", "freesize", "menus", "windows", "stacks", "random",
	"key", "keys", "number", "long", "short", "abbr", "abbrev", "abbreviated", "english", "voices", "speech", "machine",
	"processor", "commandchar", "cmdchar", "destination", "address", "clipboard", "language", "suspended", "frontmost"]


func _init(runtime: Node) -> void:
	hz = runtime


# ============================================================================================== words

static func tokens(s: String) -> Array:
	var out: Array = []
	var i := 0
	var n := s.length()
	while i < n:
		var c := s[i]
		if c == " " or c == "\t" or c == " " or c == "\r" or c == "\n":
			i += 1
			continue
		if c == "-" and i + 1 < n and s[i + 1] == "-":
			break
		if c == "\"" or c == "“" or c == "”":
			var e := i + 1
			while e < n and s[e] != "\"" and s[e] != "”" and s[e] != "“":
				e += 1
			out.append(["s", s.substr(i + 1, mini(e, n) - i - 1), ""])
			i = mini(n, e + 1)
			continue
		if _digit(c) or (c == "." and i + 1 < n and _digit(s[i + 1])):
			var e := i
			while e < n and (_digit(s[e]) or s[e] == "."):
				e += 1
			var glued := ""
			if e < n and (_letter(s[e]) or s[e] == "_"):
				var f := e
				while f < n and not _space(s[f]) and not _op(s[f]) and s[f] != "\"":
					f += 1
				glued = s.substr(e, f - e).to_lower()
			if glued != "" and not (glued in GLUED_WORDS):
				while e < n and not _space(s[e]) and not _op(s[e]) and s[e] != "\"":
					e += 1
				var w := s.substr(i, e - i)
				out.append(["w", w, w.to_lower()])
			else:
				out.append(["n", s.substr(i, e - i), ""])
			i = e
			continue
		if _op(c):
			var two := s.substr(i, 2)
			if two == "<=" or two == ">=" or two == "<>" or two == "&&":
				out.append(["o", two, two])
				i += 2
				continue
			out.append(["o", c, c])
			i += 1
			continue
		var e := i
		while e < n and not _space(s[e]) and not _op(s[e]) and s[e] != "\"" and s[e] != "“" and s[e] != "”":
			e += 1
		var w := s.substr(i, e - i)
		out.append(["w", w, w.to_lower()])
		i = e
	return out


static func _digit(c: String) -> bool:
	return c >= "0" and c <= "9"


static func _letter(c: String) -> bool:
	return (c >= "a" and c <= "z") or (c >= "A" and c <= "Z") or c.unicode_at(0) > 127


static func _space(c: String) -> bool:
	return c == " " or c == "\t" or c == " " or c == "\r" or c == "\n"


static func _op(c: String) -> bool:
	return "+-*/^&=<>≠≤≥(),[]{}:;".contains(c)


# ============================================================================================== reading

class Unreadable:
	extends RefCounted
	var why: String
	func _init(w: String) -> void:
		why = w


var _fail: String = ""


func _peek(w: String, k: int = 0) -> bool:
	return _p + k < _t.size() and _t[_p + k][0] != "s" and _t[_p + k][2] == w


func _word(k: int = 0) -> String:
	return _t[_p + k][2] if _p + k < _t.size() and _t[_p + k][0] != "s" else ""


func _is_op(o: String, k: int = 0) -> bool:
	return _p + k < _t.size() and _t[_p + k][0] == "o" and _t[_p + k][1] == o


func _at_end() -> bool:
	return _p >= _t.size()


func _bad(why: String) -> Array:
	if _fail == "":
		_fail = why
	return ["bad", why]


## An expression of a text (value, the condition of an interpreted if), read once
func parse_expression(src: String) -> Array:
	var key := "e:" + src
	if _cache.has(key):
		return _cache[key]
	_t = tokens(src)
	_p = 0
	_fail = ""
	_in_chunk_index = false
	var e := _expr()
	if _fail == "" and not _at_end():
		_bad("cannot read " + _t[_p][1] + " here")
	var r: Array = e if _fail == "" else ["bad", _fail]
	_cache[key] = r
	return r


## send's message: up to the last "to" that leaves a whole value before it (send "x" && item 2 to 3 of v to me)
## The unit of send's delay (the last word): "tick", "ms" or "s"; "" when it is none
static func _send_unit(tok: Array) -> String:
	if tok[0] != "w":
		return ""
	var w: String = tok[2]
	if w in ["millisecond", "milliseconds", "millisec", "millisecs", "ms", "msec", "msecs"]:
		return "ms"
	if w.begins_with("tick"):
		return "tick"
	if w in ["second", "seconds", "sec", "secs"]:
		return "s"
	return ""


func _send_message() -> Array:
	var start := _p
	var depth := 0
	var tos: Array = []
	for i in range(_p, _t.size()):
		var k: Array = _t[i]
		if k[0] == "o" and k[1] == "(":
			depth += 1
		elif k[0] == "o" and k[1] == ")":
			depth -= 1
		elif depth == 0 and k[0] == "w" and k[2] == "to":
			tos.append(i)
	for j in range(tos.size() - 1, -1, -1):
		var keep := _t
		_t = keep.slice(0, tos[j])
		_p = start
		_fail = ""
		var e := _expr()
		var whole := _fail == "" and _p == _t.size()
		_t = keep
		if whole:
			return e
	_fail = ""
	_p = start
	return _expr_until(["to"])


## The line parse_statement reads (with menuMsg takes some of it as written)
var _src := ""


## One statement (a line without if/repeat), read once
func parse_statement(src: String) -> Array:
	var key := "s:" + src
	if _cache.has(key):
		return _cache[key]
	_src = src
	_t = tokens(src)
	_p = 0
	_fail = ""
	_in_chunk_index = false
	var st := _statement()
	if _fail == "" and not _at_end():
		_bad("cannot read the line from " + _t[_p][1] + " on")
	var r: Array = st if _fail == "" else ["bad", _fail]
	_cache[key] = r
	return r


# ---------------------------------------------------------------------------------------------- expressions

func _expr() -> Array:
	return _or()


func _or() -> Array:
	var a := _and()
	while _peek("or"):
		_p += 1
		a = ["or", a, _and()]
	return a


func _and() -> Array:
	var a := _equality()
	while _peek("and"):
		_p += 1
		a = ["and", a, _equality()]
	return a


## is a / is not a / is in / is within come at the level of < and >; = and is (not) after them
func _is_relation() -> bool:
	if not _peek("is"):
		return false
	var k := 1
	if _peek("not", 1):
		k = 2
	# (is no integer = is not an integer, HyperZebra: probe B17 Is No Integer)
	if _peek("no", 1) and _word(2) in ["number", "integer", "point", "rect", "rectangle", "date", "logical", "boolean", "color", "array"]:
		return true
	return _peek("in", k) or _peek("within", k) or _peek("a", k) or _peek("an", k) or _peek("among", k)


func _equality() -> Array:
	var a := _relation()
	while not _at_end():
		if _is_op("="):
			_p += 1
			a = ["bin", "=", a, _relation()]
		elif _is_op("<>") or _is_op("≠"):
			_p += 1
			a = ["bin", "<>", a, _relation()]
		elif _peek("is") and not _is_relation():
			_p += 1
			if _peek("not"):
				_p += 1
				a = ["bin", "<>", a, _relation()]
			else:
				a = ["bin", "=", a, _relation()]
		else:
			break
	return a


func _relation() -> Array:
	var a := _concat()
	while not _at_end():
		var t: Array = _t[_p]
		if t[0] == "o" and t[1] in ["<", ">", "<=", ">=", "≤", "≥"]:
			_p += 1
			var op: String = {"≤": "<=", "≥": ">="}.get(t[1], t[1])
			# (a < > b written apart: <>)
			if op == "<" and _is_op(">"):
				_p += 1
				op = "<>"
			elif op == "<" and _is_op("="):
				_p += 1
				op = "<="
			elif op == ">" and _is_op("="):
				_p += 1
				op = ">="
			a = ["bin", op, a, _concat()]
		elif _peek("contains"):
			_p += 1
			a = ["bin", "contains", a, _concat()]
		elif (_peek("begins") or _peek("ends")) and _p + 1 < _t.size() and _t[_p + 1][0] == "w" and _t[_p + 1][2] == "with":
			# (x begins with y, x ends with y: OpenXTalk's, as contains ignoring case)
			var bw := "begins" if _peek("begins") else "ends"
			_p += 2
			a = ["bin", bw, a, _concat()]
		elif _is_relation():
			_p += 1
			var neg := false
			if _peek("not"):
				neg = true
				_p += 1
			elif _peek("no"):
				neg = true
			var w := _word()
			_p += 1
			if w == "in":
				a = ["bin", "notin" if neg else "in", a, _concat()]
			elif w == "within":
				a = ["bin", "notwithin" if neg else "within", a, _concat()]
			elif w == "among":
				if _peek("the"):
					_p += 1
				var kind := HZChunks.kind_of(_word())
				_p += 1
				if _peek("of"):
					_p += 1
				a = ["among", neg, str(kind), a, _concat()]
			else:
				var type := _word()
				_p += 1
				a = ["isa", neg, type, a]
		else:
			break
	return a


func _concat() -> Array:
	var a := _additive()
	while _is_op("&") or _is_op("&&"):
		var op: String = _t[_p][1]
		_p += 1
		if op == "&" and _is_op("&"):
			_p += 1
			op = "&&"
		a = ["bin", op, a, _additive()]
	return a


func _additive() -> Array:
	var a := _multiplicative()
	while _is_op("+") or _is_op("-"):
		var op: String = _t[_p][1]
		_p += 1
		a = ["bin", op, a, _multiplicative()]
	return a


func _multiplicative() -> Array:
	var a := _power()
	while not _at_end():
		if _is_op("*") or _is_op("/"):
			var op: String = _t[_p][1]
			_p += 1
			a = ["bin", op, a, _power()]
		elif _peek("div") or _peek("mod"):
			var op := _word()
			_p += 1
			a = ["bin", op, a, _power()]
		else:
			break
	return a


func _power() -> Array:
	var a := _unary()
	if _is_op("^"):
		_p += 1
		return ["bin", "^", a, _power()]
	return a


func _unary() -> Array:
	if _peek("not"):
		_p += 1
		return ["not", _unary()]
	if _is_op("-"):
		_p += 1
		var a := _unary()
		if a[0] == "lit" and (typeof(a[1]) == TYPE_INT or typeof(a[1]) == TYPE_FLOAT):
			return ["lit", -a[1]]
		return ["neg", a]
	if _is_op("+"):
		_p += 1
		return _unary()
	if _peek("there") and _peek("is", 1):
		_p += 2
		var neg := false
		if _peek("not"):
			neg = true
			_p += 1
		if _peek("no"):
			neg = true
			_p += 1
		elif _peek("a") or _peek("an"):
			_p += 1
		# there is a file X, a folder bg fld "Where", a program "HyperCard": the name worked out up to the next operator
		# (HyperZebra's existenceOf; an empty name is none)
		if _word() in ["file", "folder", "document", "disk", "application", "program"] and _p + 1 < _t.size():
			var kind := _word()
			_p += 1
			if kind == "program" and _peek("id") and _p + 1 < _t.size():
				_p += 1
			return ["thereis", neg, kind, _unary()]
		# (there is a card "Last " & x: the key is the whole joined text, as HyperCard J-2.3)
		_key_joins = true
		var spec := _object()
		_key_joins = false
		if spec.is_empty():
			return _bad("there is a … of this kind")
		return ["there", neg, spec]
	return _factor()


## The chunk a refof container names: the foundLine, the selectedChunk, the selectedLine of a field
func _ref_of(ctx: Dictionary, c: Array) -> String:
	if c.size() > 2:
		var obj = await object(ctx, c[2], false)
		if obj == null:
			return ""
		return hz.str_of(hz.get_prop(ctx.m, obj, StringName(c[1])))
	return hz.str_of(hz.fn(ctx.m, StringName(c[1]), []))


## After a chunk word: nothing that could be its number (the end, an operator but ( - +, a word that ends a value): the
## chunk word is a variable then
func _chunk_var_end(i: int) -> bool:
	if i >= _t.size():
		return true
	var n: Array = _t[i]
	if n[0] == "o":
		# (byte with an operator after it is the variable: HyperZebra's byte chunk has "of" after its number)
		if i > 0 and _t[i - 1][0] == "w" and _t[i - 1][2] in ["byte", "bytes"]:
			return n[1] != "("
		return not (n[1] in ["(", "-", "+"])
	return n[0] == "w" and n[2] in ["into", "before", "after", "then", "else", "and", "or", "is", "contains", "mod", "div"]


## Does the expression end at token i (the end, an operator, or a word that ends a value: into, then, and…)
func _bare_end(i: int) -> bool:
	if i >= _t.size():
		return true
	var n: Array = _t[i]
	if n[0] == "o":
		return n[1] != "("
	return n[0] == "w" and n[2] in ["into", "before", "after", "then", "else", "and", "or", "is", "contains", "mod", "div", "to"]


## A value, then [key] after it as many times as written (v[1], d["a"]["b"]: an element of an array or a dictionary;
## HyperZebra reads [ after a variable, a literal or another element as an element, else as an array)
func _factor() -> Array:
	var e := _primary()
	while _fail == "" and _is_op("[") and e[0] in ["var", "lit", "arr", "dict", "elem", "it"]:
		_p += 1
		var key := _expr()
		if not _is_op("]"):
			return _bad("] is missing")
		_p += 1
		e = ["elem", e, key]
	return e


## [a, b, …] and {key: value, …} (HyperZebra's collection literals: a key that is one name is that word)
func _collection_literal() -> Array:
	var array := _is_op("[")
	var close := "]" if array else "}"
	_p += 1
	var keys: Array = []
	var values: Array = []
	if _is_op(close):
		_p += 1
		return ["arr", values] if array else ["dict", keys, values]
	while true:
		if _at_end():
			return _bad("Missing closing bracket in collection")
		if _is_op(",") or _is_op(close):
			return _bad("Collection contains an empty element")
		if not array:
			if _p + 1 < _t.size() and _t[_p][0] == "w" and _is_op(":", 1) and _t[_p][1].is_valid_identifier():
				keys.append(["lit", _t[_p][1]])
				_p += 2
			else:
				var depth := 0
				var colon := -1
				for k in range(_p, _t.size()):
					var tk: Array = _t[k]
					if tk[0] == "o" and tk[1] in ["(", "[", "{"]:
						depth += 1
					elif tk[0] == "o" and tk[1] in [")", "]", "}"]:
						if depth == 0:
							break
						depth -= 1
					elif depth == 0 and tk[0] == "o" and tk[1] == ",":
						break
					elif depth == 0 and tk[0] == "o" and tk[1] == ":":
						colon = k
						break
				if colon < 0:
					return _bad("A dictionary requires key: value")
				keys.append(_expr_to(colon))
				_p = colon + 1
				if _fail != "":
					return ["bad", _fail]
		values.append(_expr())
		if _fail != "":
			return ["bad", _fail]
		if _is_op(","):
			_p += 1
			continue
		if _is_op(close):
			_p += 1
			return ["arr", values] if array else ["dict", keys, values]
		return _bad("Missing closing bracket in collection")
	return []


func _primary() -> Array:
	if _at_end():
		return _bad("a value is missing")
	var t: Array = _t[_p]
	if t[0] == "node":
		# (a value already read: _card_join)
		_p += 1
		return t[1]
	if t[0] == "s":
		_p += 1
		return ["lit", t[1]]
	if t[0] == "n":
		_p += 1
		return ["lit", _number_literal(t[1])]
	if t[0] == "o":
		if t[1] == "(":
			_p += 1
			var e := _expr()
			if not _is_op(")"):
				return _bad(") is missing")
			_p += 1
			return ["paren", e]
		if t[1] == "[" or t[1] == "{":
			return _collection_literal()
		return _bad("cannot read " + t[1] + " here")
	var w: String = t[2]
	if w == "the":
		return _the()
	# URL "file:…", URL ("http://" & host): the file's or the page's text (LiveCode)
	if w == "url" and not _bare_end(_p + 1):
		_p += 1
		return ["url", _unary()]
	if w == "it":
		_p += 1
		return ["it"]
	if w == "me":
		_p += 1
		if _peek("of") or _is_op("("):
			return ["var", "me", "me"]
		return ["obj", {"type": "me"}]
	if w == "target" and not _peek("of", 1):
		_p += 1
		return ["targetvalue"]
	if w == "msg" or w == "message":
		_p += 1
		if _peek("box") or _peek("window"):
			_p += 1
			return ["msg", true]
		return ["msg"]
	if w == "selection":
		_p += 1
		return ["fn", "selection", []]
	if w == "number" and _peek("of", 1):
		_p += 2
		return _number_of()
	# number(cards of bg 2): the number of …
	if w == "number" and _is_op("(", 1) and not (_t.size() > _p + 2 and _t[_p + 2][0] != "w"):
		var save := _p
		_p += 2
		var e := _number_of()
		if _fail == "" and _is_op(")"):
			_p += 1
			return e
		_fail = ""
		_p = save
	# selectedButton(cd family 7 [of cd "Probe"])
	if w == "selectedbutton" and _is_op("(", 1) and _word(2) in ["card", "cd", "bg", "bkgnd", "background", "family"]:
		_p += 2
		var sb := _selected_button()
		if _fail != "":
			return ["bad", _fail]
		if not _is_op(")"):
			return _bad(") is missing after the arguments of selectedButton")
		_p += 1
		return sb
	# card(7), char(7): a function of the script's when it has one by that name, else the word's own meaning
	if _is_op("(", 1) and (HZChunks.kind_of(w) != &"" or w in KEYWORD_CALLS):
		var save := _p
		_p += 2
		var args := _args_until(")")
		if _fail == "" and _is_op(")"):
			_p += 1
			var after := _p
			_p = save
			var fail_was := _fail
			var own: Array = _keyword_meaning(w)
			var own_end := _p
			if _fail != fail_was:
				_fail = fail_was
				own = ["bad", "cannot read " + w + " here"]
				own_end = after
			if own_end != after:
				# (char (7) of x: the word's own meaning goes on past the parenthesis)
				_p = own_end
				return own
			_p = after
			return ["kwcall", w, args, own]
		_fail = ""
		_p = save
	# a variable named like a chunk: character = "Rogue", probe …, line (HyperZebra: probes IT Char Param, Pan Variable Line)
	if HZChunks.kind_of(w) != &"" and _chunk_var_end(_p + 1):
		_p += 1
		return ["var", w, t[1]]
	if HZChunks.kind_of(w) != &"" or ((ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]) and HZChunks.kind_of(_word(1)) != &""):
		# (char of x: no chunk; char of(0) of x is one, its number a function named of)
		if HZChunks.kind_of(w) != &"" and _word(1) in ["of", "in"] and not _is_op("(", 2):
			pass
		else:
			return _chunk_expr()
	# card field, background field with no name: the variable "field" (HyperZebra; JHUG ラデアック)
	if w in ["card", "cd", "background", "bkgnd", "bg"] and _word(1) in ["field", "fld", "button", "btn"] and _bare_end(_p + 2) and not _peek("to", 2):
		var bare: Array = _t[_p + 1]
		_p += 2
		return ["var", bare[2], bare[1]]
	# stack, card, bkgnd, window, menu with nothing after them: an unquoted word, or the variable by that name (HyperCard J-2.3)
	if w in ["stack", "card", "cd", "background", "bkgnd", "bg", "window", "menu"] and _bare_end(_p + 1):
		_p += 1
		return ["var", w, t[1]]
	# field, button alone: a variable, empty until put into (HyperZebra: probes Aol Var Button, Arc29 Put Field)
	if w in ["field", "fld", "button", "btn"] and _bare_end(_p + 1) and not _peek("to", 1):
		_p += 1
		return ["var", w, ""]
	var spec := _object()
	if _fail != "":
		return ["bad", _fail]
	if not spec.is_empty():
		return ["obj", spec]
	# exists(button "OK"), exists(tObj): in a stack from OpenXTalk the brackets hold an object, read before the stack's own
	# handlers (TTalk.evalExistsCalls); true when there is one, false for anything else
	if w == "exists" and _is_op("(", 1) and hz._oxt():
		var after := _p
		_p += 2
		var ex_spec := _object()
		if _fail == "" and not ex_spec.is_empty() and _is_op(")"):
			_p += 1
			return ["exists", ex_spec, null]
		_fail = ""
		_p = after + 2
		var ex_args := _args_until(")")
		if not _is_op(")"):
			return _bad(") is missing after the arguments of " + t[1])
		_p += 1
		return ["exists", null, ex_args[0] if ex_args.size() == 1 else null]
	# name(…)
	if _is_op("(", 1):
		_p += 2
		var args := _args_until(")")
		if not _is_op(")"):
			return _bad(") is missing after the arguments of " + t[1])
		_p += 1
		return ["call", t[1], args]
	# (length of x, value in cd fld 1: "in" for "of", HyperZebra's)
	if w in OF_FUNCTIONS and (_peek("of", 1) or _peek("in", 1)):
		_p += 2
		return ["fn", w, [_unary()]]
	# name of x, short name of cd 1: a property with no "the" before it (HyperCard reads it so)
	if _peek("of", 1) and _p + 2 < _t.size() and w in BARE_PROPS:
		return _the_rest()
	if w in ["long", "short", "abbr", "abbrev", "abbreviated"] and _word(1) in ["name", "id", "number"] and _peek("of", 2):
		return _the_rest()
	if CONSTANTS.has(w):
		_p += 1
		return ["lit", CONSTANTS[w]]
	if w == "pi":
		_p += 1
		return ["lit", "3.14159265358979323846"]
	# age of d: the member of the dictionary in d (HyperZebra's natural access; d one name, then the end or an operator; not
	# me: button tName of me is the button of this object, the Script Viewer's)
	if not _in_chunk_index and _peek("of", 1) and _p + 2 < _t.size() and _t[_p + 2][0] == "w" and _t[_p + 2][2] != "me" and _bare_end(_p + 3):
		var base: Array = _t[_p + 2]
		_p += 3
		return ["keyof", t[1], ["var", base[2], base[1]]]
	_p += 1
	return ["var", w, t[1]]


## Properties a script may name with no "the" before them (get name of theObject): other words before "of" are variables
const BARE_PROPS := ["name", "id", "number", "rect", "rectangle", "loc", "location", "left", "top", "right", "bottom",
	"width", "height", "topleft", "bottomright", "botright", "visible", "hilite", "highlight", "hilight", "enabled", "style",
	"textfont", "textsize", "textstyle", "textalign", "textheight", "locktext", "showname", "autohilite", "autohighlight",
	"icon", "family", "sharedtext", "sharedhilite", "showlines", "widemargins", "dontwrap", "dontsearch", "autotab",
	"multiplelines", "script", "owner", "marked", "cantdelete", "cantmodify", "cantabort", "cantpeek", "showpict",
	"selectedtext", "selectedline", "selectedlines", "selectedchunk",
	"menumsg", "menumessage", "checkmark", "commandchar", "cmdchar", "markchar", "scroll", "partnumber", "userlevel",
	"lockscreen", "lockmessages", "lockrecent", "suspended", "language"]


const KEYWORD_CALLS := ["card", "cd", "bg", "bkgnd", "background", "stack", "window", "menu", "of", "to", "with", "in",
	"within", "a", "for", "field", "fld", "button", "btn", "part"]


## What card(7), char(7) mean without a function of that name: the object or chunk
func _keyword_meaning(w: String) -> Array:
	if HZChunks.kind_of(w) != &"":
		return _chunk_expr()
	var spec := _object()
	if not spec.is_empty():
		return ["obj", spec]
	return _bad("cannot read " + w + " here")


## A whole number written is a number (007 is 7); one with a point keeps its text (3.0)
func _number_literal(text: String) -> Variant:
	if text.is_valid_int() and text.length() <= 10:
		var v := text.to_int()
		if v <= 2147483647:
			return v
	# (1E3: the word as HyperZebra reads it, lower case)
	return text.to_lower()


func _args_until(close: String) -> Array:
	var args: Array = []
	if _is_op(close):
		return args
	while true:
		# (probeParams 1, 2, : an empty value after the last comma, and between two)
		if _at_end() or _is_op(",") or (close != "" and _is_op(close)):
			args.append(["lit", ""])
		else:
			args.append(_expr())
		if _is_op(","):
			_p += 1
			continue
		break
	return args


## the …: a function of HyperCard, a property of HyperCard or of an object, the number of …
func _the() -> Array:
	_p += 1
	return _the_rest()


## What follows "the" (also a property with no "the" before it: get name of theObject, short name of cd 1)
func _the_rest() -> Array:
	var adj := ""
	if _word() in ["long", "short", "abbr", "abbrev", "abbreviated", "english"] and not _at_end() and _p + 1 < _t.size():
		var next := _word(1)
		if next != "" and next != "of":
			adj = _word()
			if adj.begins_with("abbr"):
				adj = "abbr"
			_p += 1
	if _at_end():
		return _bad("a word is missing after the")
	# (OpenXTalk's the effective filename of a stack: its file, as the filename)
	if _word() == "effective" and _word(1) == "filename":
		_p += 1
	var w := _word()
	# (OpenXTalk's the working screenRect[s]: the screens without the menu bar and dock)
	if w == "working" and _word(1) in ["screenrect", "screenrects"]:
		_p += 2
		return ["fn", "working" + _word(-1), []]
	if w == "":
		return _bad("cannot read the " + str(_t[_p][1]))
	if w == "number" and _peek("of", 1):
		_p += 2
		return _number_of()
	# the [minified|prettified] JSON of v: ArrayToJSON(v)
	if (w == "json" and _peek("of", 1)) or (w in ["minified", "prettified"] and _word(1) == "json" and _peek("of", 2)):
		_p += 2 if w == "json" else 3
		return ["fn", "arraytojson", [_unary(), ["lit", ""], ["lit", "true" if w == "prettified" else ""]]]
	if w == "selectedbutton" and _peek("of", 1):
		_p += 2
		return _selected_button()
	if w == "target":
		_p += 1
		return ["target", adj]
	if (w == "msg" or w == "message") and not _peek("of", 1):
		_p += 1
		if _peek("box") or _peek("window"):
			_p += 1
		return ["msg", true]
	if HZChunks.kind_of(w) != &"" and not _peek("of", 1):
		pass
	# the first word of x, the last char of x
	if (ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]) and HZChunks.kind_of(_word(1)) != &"":
		return _chunk_expr()
	if (ORDINALS.has(w) or w in RELATIVE) and _p + 1 < _t.size():
		var save := _p
		var spec := _object()
		if not spec.is_empty():
			return ["obj", spec]
		_p = save
	# the data "score" of panel "P" / the data["score"] of me: one of a panel's named values (TTalk.reducePanelData)
	if w == "data" and adj == "" and not _peek("of", 1):
		var pd := _panel_data_at(_p)
		if not pd.is_empty():
			return pd.ref
	# the shaderParam "speed" of model3D … / of material3D 1 of model3D … (SHADER-SPEC-ja.md §5.2)
	if w == "shaderparam" and not _peek("of", 1):
		var of_k := _of_3d(_p + 1)
		if of_k > 0:
			_p += 1
			var key := _expr_to(of_k)
			_p = of_k + 1
			var spec := _object()
			if spec.is_empty():
				return _bad("a model3D or a material3D is missing after shaderParam … of")
			return ["shaderparam", key, spec]
	# the name|version of the interpreter: what runs the script (HyperZebra's TTalk.interpreterWord)
	if w in ["name", "version"] and _peek("of", 1) and _peek("the", 2) and _peek("interpreter", 3):
		_p += 4
		return ["fn", "xionname" if w == "name" else ("longversion" if adj == "long" else "xionversion"), []]
	var spelled: String = _t[_p][1]
	_p += 1
	# the userLevel of HyperCard: HyperCard's own property, as with no "of" (HyperCard J-2.3)
	if _peek("of") and (_peek("hypercard", 1) or _peek("hyperzebra", 1)):
		_p += 2
		if w in THE_FUNCTIONS:
			return ["fn", w, []]
		return ["gprop", w, adj]
	# the volume|pan of track <name> of animation <name> of this stack|card (TimelineWords.property)
	if adj == "" and (w == "volume" or w == "pan") and _peek("of") and _peek("track", 1):
		var tr := _track_ref(_p + 1, _t.size() - 1)
		if tr.has("usage"):
			_p = _t.size()
			return tr.usage
		if not tr.is_empty():
			_p = tr.last + 1
			return ["trackprop", w, tr.track, tr.animation, tr.stack]
	# the game's functions (the frameCount, the savedValue of "best": SPRITE-GAMELOOP-SPEC-ja.md, SAVE-INSPECT-SPEC-ja.md)
	if adj == "" and HZGame.FUNCTIONS.has(w):
		if _peek("of"):
			_p += 1
			return ["fn", w, [_unary()]]
		return ["fn", w, []]
	# (the length in v, the value in cd fld 1: "in" for "of")
	if _peek("of") or (_peek("in") and (w in OF_FUNCTIONS or w == "value")):
		_p += 1
		if w in OF_FUNCTIONS:
			return ["fn", w, [_unary()]]
		# the visible of the message box (msg window): HyperCard's window Message
		var msg_at := _p + (1 if _peek("the") else 0)
		if msg_at < _t.size() and _t[msg_at][0] == "w" and _t[msg_at][2] in ["msg", "message"]:
			_p = msg_at + 1
			if _peek("box") or _peek("window"):
				_p += 1
			return ["prop", w, adj, ["obj", {"type": "window", "layer": "", "by": "key", "key": ["lit", "Message"]}]]
		# the prop of an object or of a chunk (the short name of card k & 1: the card's name joined of values)
		var save := _p
		var was_owner_key := _owner_key
		_owner_key = true
		_joined = false
		var spec := _object()
		_owner_key = was_owner_key
		if not spec.is_empty() and _joined and spec.type == "card" and _fail == "":
			return _card_join(save, ["prop", w, adj, ["obj", spec]], spec, w, adj)
		if not spec.is_empty():
			return ["prop", w, adj, ["obj", spec]]
		_p = save
		var of := _unary()
		return ["prop", w, adj, of, spelled]
	if w == "params" or w == "param":
		return ["fn", w, []]
	if adj != "" and w in ["date", "time", "version", "name", "id"]:
		return ["fn", adj + w, []] if w in ["date", "time", "version"] else ["prop", w, adj, null]
	if w in THE_FUNCTIONS:
		return ["fn", w, []]
	return ["gprop", w, adj]


## selectedButton's [card|bg] family N [of <card>]: the hilited button of that family (HyperZebra's selectedButtonCall)
func _selected_button() -> Array:
	var bg := false
	if _word() in ["card", "cd"]:
		_p += 1
	elif _word() in ["bg", "bkgnd", "background"]:
		bg = true
		_p += 1
	if not _peek("family"):
		return _bad("selectedButton of what family")
	_p += 1
	var family := _unary()
	var card = null
	if _peek("of") and _word(1) in ["card", "cd", "this", "first", "last", "next", "prev", "previous"] + ORDINALS.keys():
		var save := _p
		_p += 1
		var spec := _object()
		if spec.is_empty() or spec.type != "card":
			_p = save
		else:
			card = spec
	return ["selbtn", bg, family, card]


## The plural words "the number of" counts that are not part words (PART_WORDS): the kind number_of_objects counts
const COUNTED_WORDS := {"panels": "panel", "groups": "panel", "grps": "panel", "shapes": "shape", "graphics": "graphic",
	"images": "image", "controls": "control"}

## number of chars in x, number of cards [of bg 2], number of cd btns, number of marked cards
func _number_of() -> Array:
	if _peek("the") and (ORDINALS.has(_word(1)) or _word(1) in RELATIVE or LAYER_WORDS.has(_word(1)) or PART_WORDS.has(_word(1))):
		_p += 1
	var w := _word()
	# the number of [card|bkgnd] panels|shapes|… [of …]: the card's own (or its background's), as TTalk counts them; a count
	# also when a card is named "Panels" or "Shapes" (not that card's number)
	if COUNTED_WORDS.has(w) or LAYER_WORDS.has(w) and COUNTED_WORDS.has(_word(1)):
		var player := ""
		if not COUNTED_WORDS.has(w):
			player = LAYER_WORDS[w]
			_p += 1
		var counted: String = COUNTED_WORDS[_word()]
		_p += 1
		var pparent = null
		if _peek("of") or _peek("in"):
			_p += 1
			var pspec := _object()
			if pspec.is_empty():
				# (of a variable holding a card's or group's long id: the Script Viewer's the number of controls of tCard)
				if _p < _t.size() and _t[_p][0] == "w" and not _at_end():
					pparent = _unary()
				else:
					return _bad("the number of " + counted + "s of what")
			else:
				pparent = pspec
		return ["numobj", counted, player, pparent]
	# the number of an object (card "28", cd fld "Log", card i + 1, the first card of this bg): its number
	if _names_one_object():
		var save := _p
		var spec := _object()
		if not spec.is_empty():
			return ["prop", "number", "", ["obj", spec]]
		_p = save
	if w == "marked" and _peek("cards", 1):
		_p += 2
		return ["numobj", "markedcard", "", null]
	# the number of elements of v: how many an array or a dictionary has (LiveCode)
	if w in ["elements", "element"] and (_peek("of", 1) or _peek("in", 1)):
		_p += 2
		return ["numelem", _unary()]
	var kind := HZChunks.kind_of(w)
	if kind != &"":
		_p += 1
		if _peek("in") or _peek("of"):
			_p += 1
		return ["numchunk", str(kind), _unary()]
	var layer := ""
	if LAYER_WORDS.has(w) and PART_WORDS.has(_word(1)):
		layer = LAYER_WORDS[w]
		_p += 1
		w = _word()
	if PART_WORDS.has(w):
		_p += 1
		var parent = null
		if _peek("of") or _peek("in"):
			_p += 1
			var spec := _object()
			if spec.is_empty():
				return _bad("the number of " + w + " of what")
			parent = spec
		return ["numobj", PART_WORDS[w], layer, parent]
	if w in ["cards", "cds", "card", "cd"]:
		_p += 1
		var parent = null
		if _peek("of") or _peek("in"):
			_p += 1
			var spec := _object()
			if spec.is_empty():
				return _bad("the number of cards of what")
			parent = spec
		return ["numobj", "card", "", parent]
	if w in ["backgrounds", "bkgnds", "bgs", "background", "bkgnd", "bg"]:
		_p += 1
		if _peek("of") or _peek("in"):
			_p += 1
			_object()
		return ["numobj", "background", "", null]
	if w in ["menus", "windows", "menuitems", "stacks"]:
		_p += 1
		var of = null
		if _peek("of") or _peek("in"):
			_p += 1
			# (menuItems of menu "Edit": the menu itself, not its text)
			var spec := _object()
			of = spec if not spec.is_empty() else _unary()
		return ["numobj", w, "", of]
	# the number of an object: its number
	var spec := _object()
	if not spec.is_empty():
		return ["prop", "number", "", ["obj", spec]]
	# the number of v, the number of (x & "s"): of the object or the kind of objects the value names (HyperCard J-2.3)
	var save := _p
	var e := _unary()
	if _fail == "" and _p > save:
		return ["numofvalue", e]
	return _bad("the number of this kind")


const SINGULAR_OBJECTS := ["card", "cd", "button", "btn", "field", "fld", "part", "background", "bkgnd", "bg", "me",
	"shape", "panel", "sprite", "emitter2d", "picturelayer2d", "tilelayer2d", "tileset2d"]


## At _p: one object (a singular word with a key after it, an ordinal, this, the …), not the plural of a count
func _names_one_object() -> bool:
	var w := _word()
	if w == "the" or w == "this" or w == "me" or w in RELATIVE or ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]:
		return true
	var k := 0
	if LAYER_WORDS.has(w) and PART_WORDS.has(_word(1)):
		k = 1
	if not SINGULAR_OBJECTS.has(_word(k)):
		return false
	var at := _p + k + 1
	if at >= _t.size():
		return false
	var t: Array = _t[at]
	if t[0] == "s" or t[0] == "n":
		return true
	if t[0] == "o":
		return t[1] == "("
	return not (t[2] in ["of", "in", "then", "and", "or", "is", "to", "into", "else", "contains", "mod", "div"])


## char 2 to 3 of …, the last word of …, any item of …
func _chunk_expr() -> Array:
	var from: Array
	var to = null
	var w := _word()
	var kind: StringName
	if ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]:
		from = ["ord", w]
		_p += 1
		kind = HZChunks.kind_of(_word())
		_p += 1
	else:
		kind = HZChunks.kind_of(w)
		_p += 1
		from = _chunk_index()
		if _peek("to") or _peek("thru") or _peek("through"):
			_p += 1
			to = _chunk_index()
	if not (_peek("of") or _peek("in")):
		return _bad("\"of\" expected after the chunk")
	_p += 1
	var of := _chunk_container()
	return ["chunk", str(kind), from, to, of]


## The number of a chunk: a value up to "to" or "of" (char 1+1 of x, char i of x, char (x) of y)
func _chunk_index() -> Array:
	# (char n to m of x, item last word of s of x: "m of x", "s of x" are no member of a dictionary, the "of" is the chunk's)
	var was := _in_chunk_index
	_in_chunk_index = true
	var e := _chunk_index_value()
	_in_chunk_index = was
	return e


func _chunk_index_value() -> Array:
	# item last word of s of x: the number is a chunk of a value (HyperCard reads it so)
	if (ORDINALS.has(_word()) or _word() in ["last", "middle", "mid", "any"]) and HZChunks.kind_of(_word(1)) != &"":
		return _chunk_expr()
	if ORDINALS.has(_word()) or _word() in ["last", "middle", "mid", "any"]:
		var w := _word()
		_p += 1
		return ["ord", w]
	return _additive()


## What a chunk is of: another chunk, an object, a variable, a value (binds tighter than & and +)
func _chunk_container() -> Array:
	return _unary()


# ---------------------------------------------------------------------------------------------- object references

## An object reference at _p, or {} (the position is left where it was)
func _object() -> Dictionary:
	var save := _p
	var spec := _object_one()
	if spec.is_empty():
		_p = save
		return {}
	while _peek("of") or (_peek("in") and spec.type in ["button", "field", "part", "control", "card", "menuitem", "material3d"] + NODE3D_WORDS):
		var save2 := _p
		_p += 1
		_owner_key = spec.type in ["button", "field", "part", "control"]
		var parent := _object_one()
		_owner_key = false
		if parent.is_empty() and spec.type == "control" and _fail == "":
			# (control i of tCard, the last control of tGroup: a variable holding a card's or group's long id, as TTalk's
			# heldObject; the stack's means its card shown)
			_p = save2 + 1
			var at := _p
			if _p < _t.size() and _t[_p][0] == "w" and not (_word() in NAME_END_WORDS) and not (_word() in ["the", "me", "target"]):
				var held := _unary()
				if _fail == "" and _p > at:
					var top_v: Dictionary = spec
					while top_v.get("parent") != null:
						top_v = top_v.parent
					top_v["parent"] = {"type": "value", "expr": held}
					break
				_fail = ""
		if parent.is_empty():
			_p = save2
			break
		var top: Dictionary = spec
		while top.get("parent") != null:
			top = top.parent
		top["parent"] = parent
	return spec


## Set while "there is a" reads its object: a card's or stack's key may be texts joined with &
var _key_joins := false
## Reading a chunk's number: a word before "of" is no member of a dictionary (the "of" is the chunk's)
var _in_chunk_index := false
## Set while the card that owns a button or field is read (bg fld "Name" of cd "_"&X)
var _owner_key := false
## Set when a card's key was read as values joined by operators
var _joined := false

## Words that end a card name joined of values (HyperZebra's TTalk.NAME_EXPRESSION_END_WORDS)
const NAME_END_WORDS := ["of", "in", "then", "else", "into", "after", "before", "to", "and", "or", "is", "contains", "with",
	"from", "by", "for", "at"]


## the prop of card k & 1: the whole expression as the card's name when there is such a card, else card k and then & 1
## (HyperZebra's reading of HyperCard J-2.3: probes Jhug Card Concat *). Both are read here; which one runs is decided then
func _card_join(save: int, joined: Array, spec: Dictionary, w: String, adj: String) -> Array:
	var pos_a := _p
	_p = save
	var first := _object()
	if first.is_empty() or _fail != "":
		_fail = ""
		_p = pos_a
		return joined
	var keep := _t
	_t = [["node", ["prop", w, adj, ["obj", first]], ""]] + _t.slice(_p, pos_a)
	_p = 0
	var whole := _expr()
	_t = keep
	_p = pos_a
	if _fail != "":
		_fail = ""
		return joined
	return ["cardjoin", joined, whole, spec]


## The card that owns a button or field, written as values joined by operators (of cd "_"&X, of cd n+2, of cd "P"&(X-1)):
## HyperCard J-2.3 reads the whole expression as the card's name or number (HyperZebra's joinOwnerCardName). True when
## the tokens from _p are such values ending the name
func _owner_name_joins() -> bool:
	var k := _p
	var operands := 0
	while true:
		# an operand: a text, a number, a word, or (…)
		if k >= _t.size():
			return false
		if _t[k][0] == "o" and _t[k][1] == "(":
			var depth := 0
			while k < _t.size():
				if _t[k][0] == "o" and _t[k][1] == "(":
					depth += 1
				elif _t[k][0] == "o" and _t[k][1] == ")":
					depth -= 1
					if depth == 0:
						break
				k += 1
			if k >= _t.size():
				return false
		elif _t[k][0] == "o" or (_t[k][0] == "w" and (_t[k][2] in NAME_END_WORDS or _t[k][2] in ["the", "id", "marked"])):
			return false
		k += 1
		operands += 1
		var op := ""
		if k < _t.size() and _t[k][0] == "o":
			op = _t[k][1]
		elif k < _t.size() and _t[k][0] == "w" and _t[k][2] in ["div", "mod"]:
			op = _t[k][2]
		if op in ["&", "&&", "+", "-", "*", "/", "^", "div", "mod"]:
			k += 1
			continue
		break
	if operands < 2:
		return false
	return k >= _t.size() or (_t[k][0] == "o" and _t[k][1] in [",", ")", "=", "<", ">", "<=", ">=", "<>", "≠", "≤", "≥"]) \
		or (_t[k][0] == "w" and _t[k][2] in NAME_END_WORDS)


func _object_one() -> Dictionary:
	if _at_end():
		return {}
	var w := _word()
	if w == "":
		return {}
	if w in ["cell", "cells", "tile"]:
		var tref := _tile_cell_ref(w)
		if not tref.is_empty() or _fail != "":
			return tref
	if w == "me":
		_p += 1
		return {"type": "me"}
	if w == "the" and _peek("target", 1):
		_p += 2
		return {"type": "target"}
	if w == "target":
		_p += 1
		return {"type": "target"}
	# the card window, the first card of this bg, the last menu: "the" before an object
	if w == "the" and (LAYER_WORDS.has(_word(1)) or PART_WORDS.has(_word(1)) or ORDINALS.has(_word(1)) or _word(1) in RELATIVE
			or _word(1) in ["stack", "window", "menu", "menuitem", "marked"]
			or (_word(1) in ["tool", "tools", "pattern", "patterns", "scroll", "fatbits"] and _word(2) == "window")):
		_p += 1
		var after_the := _object_one()
		if after_the.is_empty():
			_p -= 1
		return after_the
	var by := ""
	var key = null
	# ordinal before the object word: the first card, last cd btn, next card, this bg, prev card
	if ORDINALS.has(w) or w in RELATIVE:
		var k := 1
		var layer := ""
		if LAYER_WORDS.has(_word(k)) and PART_WORDS.has(_word(k + 1)):
			layer = LAYER_WORDS[_word(k)]
			k += 1
		var obj := _word(k)
		# next marked card, the first marked card
		var marked_cards := false
		if obj == "marked" and _word(k + 1) in ["card", "cd", "cards", "cds"]:
			marked_cards = true
			k += 1
			obj = _word(k)
		# (the last control, first group: OpenXTalk's ordinals of any part and of a panel, as TTalk.rewriteOrdinalObject)
		if PART_WORDS.has(obj) or LAYER_WORDS.has(obj) or obj in ["stack", "window", "menu", "menuitem", "control", "panel", "group", "grp"]:
			_p += k + 1
			var type: String = PART_WORDS.get(obj, LAYER_WORDS.get(obj, {"group": "panel", "grp": "panel"}.get(obj, obj)))
			if marked_cards:
				type = "markedcard"
			if w == "mid":
				w = "middle"
			if w == "previous":
				w = "prev"
			return {"type": type, "layer": layer, "by": "ord", "key": w}
		return {}
	var layer := ""
	if LAYER_WORDS.has(w) and (PART_WORDS.has(_word(1)) or _word(1) in NODE3D_WORDS or _word(1) in ["panel", "group", "grp", "shape", "graphic", "grc", "scene3d"]):
		layer = LAYER_WORDS[w]
		_p += 1
		w = _word()
	var type := ""
	# a 3D node: model3D "Boy", camera3D id 3, light3D 2, node3D (k) [of card …]; material3D 1 of model3D … (TTalk); a 3D
	# scene window: scene3D "View", scene3D id 4 (a shape of kind scene3d: TTalk's scene3D object)
	if (w in NODE3D_WORDS or w == "material3d" or w == "scene3d" or w in ["template3d", "template2d"] and layer == "") and not (_p + 1 >= _t.size()):
		_p += 1
		var by3 := "key"
		if _peek("id"):
			_p += 1
			by3 = "id"
		if _at_end():
			_fail = hz._t("%s requires an id" % w, "%s には id が要ります" % w) if by3 == "id" else ""
			return {}
		var key3 := _unary()
		if _fail != "":
			return {}
		return {"type": w, "layer": layer, "by": by3, "key": key3}
	# soundChannel "Music", soundChannel 1 (SOUND-MIXER-SPEC-ja.md §3.3); the soundChannel & "x", soundChannel + 1: no object
	if w == "soundchannel" and layer == "" and _p + 1 < _t.size() and not (_p > 0 and _t[_p - 1][0] == "w" and _t[_p - 1][2] == "the") \
			and (_t[_p + 1][0] != "o" or _t[_p + 1][1] == "(") and not (_word(1) in NAME_END_WORDS) and hz.channels.words_on():
		_p += 1
		var key_c := _unary()
		return {} if _fail != "" else {"type": w, "layer": "", "by": "key", "key": key_c}
	# marked card 2: the second of the marked cards
	if w == "marked" and _word(1) in ["card", "cd"] and not _at_end():
		_p += 2
		if _at_end() or _word() in ["then", "to", "into", "with", "and", "or", "is", "contains", "of"]:
			_p -= 2
			return {}
		var mk := _additive()
		return {"type": "markedcard", "layer": "", "by": "key", "key": mk}
	# the tool window, pattern window, scroll window, FatBits window: HyperCard's palettes
	if w in ["tool", "tools", "pattern", "patterns", "scroll", "fatbits"] and _word(1) == "window":
		_p += 2
		var wname: String = {"tool": "Tools", "tools": "Tools", "pattern": "Patterns", "patterns": "Patterns", "scroll": "Scroll",
			"fatbits": "FatBits"}[w]
		return {"type": "window", "layer": "", "by": "key", "key": ["lit", wname]}
	if PART_WORDS.has(w) and not (w.ends_with("s") and w != "parts" and false):
		type = PART_WORDS[w]
	elif w in ["card", "cd", "background", "bkgnd", "bg"]:
		type = LAYER_WORDS[w]
	elif w in ["stack", "window", "menu", "menuitem", "shape", "graphic", "grc", "image", "img", "player", "scrollbar", "panel", "group", "grp",
			"control"]:
		# (group: OpenXTalk's word for a panel, as TTalk's; control: its word for any button, field or shape)
		type = {"graphic": "shape", "grc": "shape", "img": "image", "group": "panel", "grp": "panel"}.get(w, w)
	else:
		if layer != "":
			_p -= 1
		return {}
	# a plural (cards, buttons) is not an object here
	if w in ["buttons", "btns", "fields", "flds", "parts", "sprites"] and layer == "":
		return {}
	_p += 1
	# the card window (cd window): HyperCard's window of the stack
	if type == "card" and _peek("window"):
		_p += 1
		return {"type": "window", "layer": "", "by": "key", "key": ["lit", hz.CARD_WINDOW]}
	if type == "stack" and (_at_end() or _peek("of") or _is_op(")") or _is_op(",") or _word() in ["then", "to", "into", "with", "and", "or", "is", "contains", "&"]):
		return {"type": "stack", "layer": "", "by": "this", "key": ""}
	if type == "card" and (_at_end() or _peek("of") and _word(1) in ["stack", "this"] or _word() in ["then", "to", "into", "with", "and", "or", "is", "contains"]):
		return {}
	if _peek("id"):
		_p += 1
		by = "id"
		key = _unary()
	elif ORDINALS.has(_word()) and false:
		pass
	else:
		if _at_end():
			if type == "stack":
				return {"type": "stack", "layer": "", "by": "this", "key": ""}
			return {}
		# (a quoted number is a name: card "28" is the card named 28)
		var quoted: bool = _t[_p][0] == "s"
		var at := _p
		by = "key"
		# (card i+1 of bg "Data": a card's key takes the sum up to "of", as HyperCard J-2.3)
		if type == "card" and _owner_key and _owner_name_joins():
			key = _concat()
			_joined = true
		elif type == "stack" and _owner_key:
			# (set the cantPeek of stack nm & "" to old: the stack's name joined of values)
			key = _concat()
		else:
			# (control i of tCard: the "of" is the control's, not a member i of the dictionary tCard)
			var was_index := _in_chunk_index
			if type == "control":
				_in_chunk_index = true
			key = (_concat() if _key_joins else _additive()) if type in ["card", "stack"] else _unary()
			_in_chunk_index = was_index
		if _fail != "":
			return {}
		if quoted and _p == at + 1:
			by = "name"
	return {"type": type, "layer": layer, "by": by, "key": key}


# ---------------------------------------------------------------------------------------------- statements

func _statement() -> Array:
	if _at_end():
		return ["nop"]
	var first := _p
	var c := _word()
	if c == "":
		return _bad("cannot read the line")
	_p += 1
	match c:
		"put":
			var v := _expr_until(["into", "after", "before"])
			if _at_end():
				return ["put", v, "", null]
			var prep := _word()
			_p += 1
			var dest := _container()
			# put "Open,Close" into menu "Files" with menuMsgs "go next,go prev"
			if _peek("with") and _word(1) in ["menumsg", "menumsgs", "menumessage", "menumessages"]:
				_p += 2
				var at_msgs := _p
				# (with menuMsg doMenu "Quit HyperCard", with menuMsg go to card 2: the statement as written)
				var unquoted: Variant = unquoted_menu_message(_src)
				if unquoted != null:
					_p = _t.size()
					return ["put", v, prep, dest, ["lit", unquoted]]
				var msgs := _list_until([])
				if _fail != "":
					var why := _fail
					_fail = ""
					var raw: Variant = _menu_messages_as_written(at_msgs)
					if raw == null:
						return _bad(why)
					msgs = ["lit", raw]
					_p = _t.size()
				return ["put", v, prep, dest, msgs]
			return ["put", v, prep, dest]
		"get":
			# (get takes HyperCard's property with no "the": get userLevel; elsewhere such a word is itself)
			if _p + 1 == _t.size() and _t[_p][0] == "w":
				var w := _word()
				if w == "version":
					_p += 1
					return ["get", ["fn", "version", []]]
				if w != "cursor" and hz.props.has(w):
					_p += 1
					return ["get", ["gprop", w, ""]]
			return ["get", _expr()]
		"set":
			if _peek("the"):
				_p += 1
			# set the volume|pan of track <name> of animation <name> of this stack|card to <value> (TimelineWords.set)
			if (_word() == "volume" or _word() == "pan") and _peek("of", 1) and _peek("track", 2):
				return _set_track()
			# set the savedValue of <name> to <value> (the name a value, not an object), set the saveData / saveSlot to …
			# (HyperZebra's SaveWords: SAVE-INSPECT-SPEC-ja.md §3.1)
			if _word() == "savedvalue" and _peek("of", 1):
				_p += 2
				var nm := _expr_until(["to"])
				if not _peek("to"):
					return _bad("Use set the savedValue of <name> to <value>")
				_p += 1
				return ["setsave", "savedvalue", nm, _list_until([])]
			if _word() in ["savedata", "saveslot"] and _peek("to", 1):
				var which := _word()
				_p += 2
				return ["setsave", which, null, _list_until([])]
			# set [the] data "score" of panel "Player" to 100 (TTalk.panelDataSetCommand)
			if _word() == "data" and not _peek("of", 1):
				var pd := _panel_data_at(_p)
				if not pd.is_empty() and pd.end < _t.size() and _t[pd.end][0] == "w" and _t[pd.end][2] == "to":
					_p = pd.end + 1
					return ["setpaneldata", pd.ref, _list_until([])]
			# set the shaderParam "speed" of model3D … to 2 (SHADER-SPEC-ja.md §5.2)
			if _word() == "shaderparam" and not _peek("of", 1):
				var of_k := _of_3d(_p + 1)
				if of_k > 0:
					_p += 1
					var key := _expr_to(of_k)
					_p = of_k + 1
					var spec := _object()
					if spec.is_empty() or not _peek("to"):
						return _bad("Use set the shaderParam <name> of <model3D or material3D> to <value>")
					_p += 1
					return ["setshaderparam", key, spec, _list_until([])]
			var prop := _word()
			var prop_spelled: String = _t[_p][1] if not _at_end() else ""
			_p += 1
			var of = null
			if _peek("of"):
				_p += 1
				of = _target_of()
			if not _peek("to"):
				return _bad("\"to\" expected")
			_p += 1
			# (set the textStyle of x to bold,condense / set the rect of b to 1,2,3,4: a list of values)
			var at_value := _p
			var value := _list_until([])
			if _fail != "":
				# (set the textFont of fld 1 to New York: the words as they are; set the menuMsg of … to doMenu "Next": with
				# their quotes)
				_fail = ""
				_p = at_value
				var quoted := false
				for k in range(at_value, _t.size()):
					quoted = quoted or _t[k][0] == "s"
				value = ["lit", _rest_source() if quoted else _rest_words()]
			return ["set", prop, of, value, prop_spelled]
		"replace":
			# replace <text> with <text> in <container> (OpenXTalk's; HyperZebra replaces every one, case as written)
			var find := _expr_until(["with"])
			if not _peek("with"):
				return _bad("\"with\" expected")
			_p += 1
			var with_ := _expr_until(["in"])
			if not _peek("in"):
				return _bad("\"in\" expected")
			_p += 1
			return ["replace", find, with_, _container()]
		"add", "subtract", "multiply", "divide":
			if c == "add" and _word() in ["vertex", "triangle"]:
				var mesh := _mesh_add3d()
				if not mesh.is_empty():
					return mesh
			var v: Array
			var dest: Array
			if c == "add" or c == "subtract":
				v = _expr_until(["to", "from"])
				_p += 1
				dest = _container()
			else:
				dest = _container_until(["by"])
				if not _peek("by"):
					return _bad("\"by\" expected")
				_p += 1
				v = _expr()
			return ["arith", c, v, dest]
		"go":
			return _go()
		"answer":
			if _peek("file") or _peek("folder") or _peek("program"):
				return _bad("answer " + _word())
			var prompt := _expr_until(["with"])
			var buttons: Array = []
			if _peek("with"):
				_p += 1
				buttons.append(_expr_until(["or"]))
				while _peek("or"):
					_p += 1
					buttons.append(_expr_until(["or"]))
			return ["answer", prompt, buttons]
		"ask":
			var password := false
			if _peek("password"):
				password = true
				_p += 1
			if _peek("file"):
				return _bad("ask file")
			var prompt := _expr_until(["with"])
			var default_text = null
			if _peek("with"):
				_p += 1
				default_text = _expr()
			return ["ask", prompt, default_text, password]
		"send":
			var what := _send_message()
			var to = null
			if _peek("to"):
				_p += 1
				if _peek("hypercard") or _peek("hyperzebra"):
					return ["sendhc", what]
				if _peek("program"):
					return _bad("send to another program")
				# send <message> to <object> in <n> ticks|milliseconds|seconds (OpenXTalk's; TTalk.sendLater)
				var in_at := -1
				var unit := _send_unit(_t[_t.size() - 1]) if _t.size() > _p + 2 else ""
				if unit != "":
					for k in range(_p + 1, _t.size() - 2):
						if _t[k][0] == "w" and _t[k][2] == "in":
							in_at = k
							break
				var keep := _t
				if in_at > 0:
					_t = _t.slice(0, in_at)
				var spec := _object()
				if spec.is_empty():
					to = _expr()
				else:
					to = ["obj", spec]
				_t = keep
				if in_at > 0:
					if _fail != "":
						return ["bad", _fail]
					if _p != in_at:
						return _bad("cannot read " + str(_t[_p][1]) + " here")
					_p = in_at + 1
					var delay := _expr_to(_t.size() - 1)
					_p = _t.size()
					return ["sendlater", what, to, delay, unit]
			return ["send", what, to]
		"do":
			return ["do", _expr()]
		"global":
			var names: Array = []
			while not _at_end():
				if _t[_p][0] == "w":
					names.append(_t[_p][2])
				_p += 1
			return ["global", names]
		"delete":
			# delete [the] key k of d: the dictionary's member (delete item n of an array: the chunk's way, HZ.delete_chunk)
			if _peek("key") or (_peek("the") and _peek("key", 1)):
				_p += 2 if _peek("the") else 1
				var key := _expr_until(["of"])
				if not _peek("of"):
					return _bad("\"of\" expected")
				_p += 1
				return ["delkey", key, _container()]
			# delete spawned, delete sprites of group g (SPRITE-GAMELOOP-SPEC-ja.md §4.2), delete save slot s
			if _peek("spawned") and _p + 1 == _t.size():
				_p += 1
				return ["delspawned"]
			if _peek("sprites") and _peek("of", 1) and _word(2) in ["group", "panel"] and _p + 3 < _t.size():
				_p += 3
				return ["delgroup", _expr()]
			if _peek("save") and _peek("slot", 1):
				_p += 2
				return ["saveslot", "delete", _expr(), null]
			# delete file f, delete folder d (OpenXTalk; TTalk's): only the files of this program's own folder
			if (_peek("file") or _peek("folder") or _peek("directory")) and _p + 1 < _t.size():
				_p += 1
				return ["deletefile", _expr()]
			# delete the target: what is in it (delete, below)
			if _peek("the") and _peek("target", 1) and _p + 2 == _t.size():
				_p += 2
				return ["delete", ["obj", {"type": "target"}]]
			return ["delete", _container()]
		"show", "hide":
			if _peek("menubar") or _peek("menu"):
				_p = _t.size()
				return ["nop"]
			if _peek("msg") or _peek("message") or (_peek("the") and _word(1) in ["msg", "message"]):
				_p = _t.size()
				return ["showmsg", c == "show"]
			# hide bg pict, show card picture, hide picture of this card: the showPict of the card or background
			if _word() in ["card", "cd", "background", "bkgnd", "bg"] and _word(1) in ["pict", "picture"] and _p + 2 == _t.size():
				var on_card := _word() in ["card", "cd"]
				_p = _t.size()
				return ["set", "showpict", ["obj", {"type": "card" if on_card else "background", "layer": "", "by": "ord", "key": "this"}], ["lit", c == "show"]]
			if _word() in ["pict", "picture"] and _peek("of", 1):
				_p += 2
				var owner := _object()
				if owner.is_empty():
					return _bad(c + " the picture of this")
				return ["set", "showpict", ["obj", owner], ["lit", c == "show"]]
			if _peek("cards") or _peek("all") or _peek("marked") or _t[_t.size() - 1][2] in ["cards", "cds"]:
				# show 5 cards, show n cards: the next card n times, messages locked, ending there (HyperZebra); show cards,
				# show all cards, show marked cards come back where they began (Godot shows none of them)
				if c == "show" and not (_peek("cards") or _peek("cds") or _peek("all") or _peek("marked")) and _t.size() >= 3:
					var keep := _t
					_t = keep.slice(0, keep.size() - 1)
					var count := _expr()
					var whole := _fail == "" and _at_end()
					_t = keep
					if whole:
						_p = _t.size()
						return ["showcards", count]
					_fail = ""
				_p = _t.size()
				return ["nop"]
			# hide the name of cd btn 1: its showName
			if (_peek("the") and _peek("name", 1) and _peek("of", 2)) or (_peek("name") and _peek("of", 1)):
				_p += 3 if _peek("the") else 2
				var named := _object()
				if named.is_empty():
					return _bad(c + " the name of this")
				return ["set", "showname", ["obj", named], ["lit", c == "show"]]
			# hide the scroll window, show window "Tools"
			if _t.size() >= 2 and _t[_t.size() - 1][0] == "w" and _t[_t.size() - 1][2] == "window" and not _peek("window"):
				var wname := _rest_words()
				wname = wname.substr(0, wname.length() - 6).strip_edges()
				if wname.to_lower().begins_with("the "):
					wname = wname.substr(4)
				if wname.to_lower() in ["card", "cd"]:
					wname = hz.CARD_WINDOW
				return ["set", "visible", ["obj", {"type": "window", "layer": "", "by": "key", "key": ["lit", wname]}], ["lit", c == "show"]]
			var start := _p
			var spec: Variant = _object()
			if spec.is_empty() or not (_at_end() or _peek("at")):
				# hide v, hide (v), hide fn(): the object the value names
				_p = start
				_fail = ""
				spec = ["named", _expr_until(["at"])]
			var at = null
			if _peek("at"):
				_p += 1
				at = _expr()
			return ["show", c == "show", spec, at]
		"lock":
			if _peek("screen"):
				_p += 1
				return ["lockscreen", true]
			if _peek("messages") or _peek("recent") or _peek("errordialogs"):
				var what := _word()
				_p = _t.size()
				return ["set", "lock" + what, null, ["lit", true]]
			_p = _t.size()
			return ["nop"]
		"unlock":
			if _peek("screen"):
				_p += 1
				var effect := ""
				if _peek("with"):
					_p += 1
					effect = _rest_words()
				return ["unlockscreen", effect]
			if _peek("messages") or _peek("recent") or _peek("errordialogs"):
				var what := _word()
				_p = _t.size()
				return ["set", "lock" + what, null, ["lit", false]]
			_p = _t.size()
			return ["nop"]
		"visual":
			return ["visual", _rest_words()]
		"animation":
			return _animation(first)
		"beep":
			return ["beep", null if _at_end() else _expr()]
		"wait":
			return _wait()
		"cancel":
			# (cancel <id>: a message sent in a time, its id the result of that send; cancel all: every one: TTalk.cancelTimer)
			if _at_end():
				return _bad("Cannot understand cancel")
			return ["cancel", _expr()]
		"exit", "pass", "next":
			_p = _t.size()
			return ["nop"]
		"return":
			return ["return", null if _at_end() else _expr()]
		"play":
			var pc := _play_channel()
			if not pc.is_empty():
				return pc
			var p3 := _play3d()
			if not p3.is_empty():
				return p3
			if _t.size() > _p + 1 and _is_word(_t.size() - 1, "looping"):
				return _play_looping()
			if _peek("stop"):
				_p += 1
				return ["playstop"]
			return _play()
		"enable", "disable":
			var spec := _object()
			if spec.is_empty():
				_p = _t.size()
				return ["nop"]
			return ["set", "enabled", ["obj", spec], ["lit", c == "enable"]]
		"hilite", "unhilite", "highlight", "unhighlight":
			var spec := _object()
			if spec.is_empty():
				return _bad(c)
			return ["set", "hilite", ["obj", spec], ["lit", not c.begins_with("un")]]
	match c:
		"select":
			return _select()
		"find":
			return _find_cmd()
		"sort":
			return _sort()
		"mark", "unmark":
			return _mark(c == "mark")
		"push":
			# push / push card / push this card: this card; push card "_2", push test (a card's name or long id in it)
			if _at_end() or _peek("this") or ((_peek("card") or _peek("cd")) and _p + 1 == _t.size()):
				_p = _t.size()
				return ["push", null]
			var at_spec := _p
			var spec := _object()
			if spec.is_empty() and _fail == "":
				_p = at_spec
				var named := _expr()
				return ["pushvalue", named]
			if spec.is_empty():
				return _bad("push this")
			return ["push", spec]
		"pop":
			if _peek("card") or _peek("cd"):
				_p += 1
			var prep := ""
			var dest = null
			if _peek("into") or _peek("after") or _peek("before"):
				prep = _word()
				_p += 1
				dest = _container()
			return ["pop", prep, dest]
		"choose":
			var start := _p
			var words := _rest_words().to_lower()
			if hz.tool_name(words) != "":
				return ["choose", words]
			# choose tool i, choose tool (1): the tool's number; choose x tool, choose (expr) tool, choose item n of l tool,
			# choose x (x holding "brush tool"): the tool a value names (HyperCard J-2.3)
			_p = start
			if _peek("tool") and _p + 1 < _t.size():
				_p += 1
				return ["choosex", _expr()]
			var end := _t.size()
			if end - 1 > start and _t[end - 1][0] == "w" and _t[end - 1][2] == "tool":
				end -= 1
			var e := _expr_to(end)
			_p = _t.size()
			return ["choosex", e]
		"convert":
			return _convert()
		"click", "drag":
			if c == "click":
				if not _peek("at"):
					return _bad("click without at")
				_p += 1
				var at := _list_until(["with"])
				var mods: Array = []
				if _peek("with"):
					_p += 1
					while not _at_end():
						if _t[_p][0] == "w" and _t[_p][2].ends_with("key"):
							mods.append(_t[_p][2])
						_p += 1
				return ["click", at, mods]
			if _peek("from"):
				_p += 1
			var from := _list_until(["to"])
			if not _peek("to"):
				return _bad("drag without to")
			_p += 1
			var to := _list_until(["with"])
			if _peek("with"):
				_p = _t.size()
			return ["drag", from, to]
		"type":
			var text := _expr_until(["with"])
			var mods: Array = []
			if _peek("with"):
				_p += 1
				while not _at_end():
					if _t[_p][0] == "w":
						mods.append(_t[_p][2])
					_p += 1
			return ["type", text, mods]
	var st3 := _statement3d(c)
	if not st3.is_empty():
		return st3
	var game_st := _game_statement(c)
	if not game_st.is_empty():
		return game_st
	if c == "flash":
		# (the screen flashes black and white: the game's window does not; the time it takes passes)
		var times = null if _at_end() else _expr()
		return ["flash", times]
	if c == "create" and _peek("menu"):
		_p += 1
		return ["createmenu", _expr()]
	if c == "create" and (_peek("folder") or _peek("directory")):
		_p += 1
		return ["createfolder", _expr()]
	if c == "reset":
		var what := _word()
		_p = _t.size()
		if what == "menubar":
			return ["resetmenubar"]
		if what == "printing":
			return ["resetprinting"]
		if what == "paint":
			return ["resetpaint"]
		return _bad("reset " + what)
	# close window "Tools", close window (the short name of this stack), close card window
	if c == "close" and _peek("window") and _p + 1 < _t.size():
		_p += 1
		return ["closewindow", _expr()]
	if c == "close" and (_peek("card") or _peek("cd")) and _peek("window", 1) and _p + 2 == _t.size():
		_p = _t.size()
		return ["closewindow", ["lit", hz.CARD_WINDOW]]
	if c == "open" and _peek("file"):
		return _open_file()
	if c == "close" and _peek("file"):
		_p += 1
		return ["closefile", _expr()]
	if c == "read" and _peek("from") and _peek("file", 1):
		return _read_file()
	if c == "write":
		return _write_file()
	# split <var> with|by <row> [and <column>], filter <var> with|without <pattern> [into <var>], combine <var> using <row>
	# [and <column>]: LiveCode's (HyperZebra's TTalk.oxtSplitFilter), when no handler of that name takes the line
	if c in ["split", "filter", "combine"] and _p + 1 < _t.size() and _t[_p][0] == "w" and _t[_p + 1][0] == "w" \
			and RegEx.create_from_string("^[A-Za-z_][A-Za-z0-9_]*$").search(_t[_p][1]) != null:
		var kw: String = _t[_p + 1][2]
		if (c == "split" and kw in ["with", "by"]) or (c == "filter" and kw in ["with", "without"]) or (c == "combine" and kw == "using"):
			var at := _p
			var var_name: String = _t[_p][2]
			_p += 2
			var e1 := _expr_until(["into"] if c == "filter" else ["and"])
			var e2 = null
			var into := ""
			if c != "filter" and _peek("and"):
				_p += 1
				e2 = _expr()
			elif c == "filter" and _peek("into") and _p + 1 < _t.size() and _t[_p + 1][0] == "w":
				into = _t[_p + 1][2]
				_p += 2
			if _fail != "":
				return ["bad", _fail]
			var end := _p
			# (the line as a command of a handler of that name)
			_p = at
			var cmd_args: Variant = _args_until("")
			if _fail != "":
				_fail = ""
				cmd_args = null
			_p = end
			return ["listverb", c, var_name, kw, e1, e2, into, cmd_args]
	if c in BUILTIN_WORDS:
		# (read by the runtime from its words: sort, find, select, click…)
		var words: Array = []
		while not _at_end():
			words.append(_t[_p][1] if _t[_p][0] != "s" else "\"" + _t[_p][1] + "\"")
			_p += 1
		return ["builtin", c, words]
	# a command of a script (or a message HyperCard knows): name values, values…
	var args: Array = []
	if not _at_end():
		args = _args_until("")
	# (the name as written: the params give it so)
	return ["cmd", c if _t[first][0] != "w" else _t[first][1], args]


## The game's statements (SPRITE-GAMELOOP-SPEC-ja.md, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md, SAVE-INSPECT-SPEC-ja.md): spawn,
## shake, emit, pause game, save game, copy save slot; [] when the line is not one of them (resume game is a message: the
## runtime's own end of the path takes it)
# ---------------------------------------------------------------------------------------------- 3D statements (G4)

## The first "of" from k on (not in brackets) followed by a 3D node's or a material3D's word, else -1
## animation <action> <name> [of this card|stack] [to <ms>] [without sound]: the Timelines extension's command (TTalk), its
## words counted from the word animation (first) as HyperZebra counts them; a wrong form an error when it runs
func _animation(first: int) -> Array:
	var n := _t.size() - first
	_p = _t.size()
	if n < 3:
		return ["usage", "Animation requires an action and a name", "アニメーションの操作と名前を指定してください"]
	var action: String = _t[first + 1][2]
	var end := n - 1
	var silent := false
	if action == "play" and end >= 4 and _is_word(first + end, "sound") and _is_word(first + end - 1, "without"):
		silent = true
		end -= 2
	var seek_to := -1
	if action == "seek":
		var depth := 0
		for i in range(2, n):
			var tk: Array = _t[first + i]
			if tk[0] == "o" and tk[1] in ["(", "["]:
				depth += 1
			elif tk[0] == "o" and tk[1] in [")", "]"]:
				depth -= 1
			elif depth == 0 and tk[0] == "w" and tk[2] == "to":
				seek_to = i
				break
	var scope_end := seek_to - 1 if seek_to > 0 else end
	var scope := ""
	if scope_end >= 5 and _is_word(first + scope_end - 2, "of") and _is_word(first + scope_end - 1, "this") \
			and (_is_word(first + scope_end, "card") or _is_word(first + scope_end, "stack")):
		scope = _t[first + scope_end][2]
	if silent and scope == "":
		return ["usage", "Use animation play <name> of this card or of this stack without sound",
			"animation play <名前> of this card または of this stack without sound と書きます"]
	var ms = null
	var name_end := end
	if scope != "":
		if not (action in ["play", "pause", "stop", "seek", "status", "time", "error"]):
			return ["usage", "Unknown animation action: %s" % action, "不明なアニメーション操作：%s" % action]
		if action == "seek":
			if seek_to < 0 or seek_to == end:
				return ["usage", "Use animation seek <name> of this stack to <milliseconds>",
					"animation seek <名前> of this stack to <ミリ秒> と書きます"]
			_p = first + seek_to + 1
			ms = _expr_to(first + end + 1)
		name_end = scope_end - 3
	elif action == "seek":
		if seek_to < 3 or seek_to == end:
			return ["usage", "Use animation seek <name> to <milliseconds>", "animation seek <name> to <milliseconds> を使います"]
		_p = first + seek_to + 1
		ms = _expr_to(first + end + 1)
		name_end = seek_to - 1
	elif not (action in ["play", "pause", "stop", "reset", "status", "time", "error"]):
		return ["usage", "Unknown animation action: %s" % action, "不明なアニメーション操作：%s" % action]
	_p = first + 2
	var name := _expr_to(first + name_end + 1)
	_p = _t.size()
	return ["animation", action, name, scope, ms, silent]


func _is_word(k: int, w: String) -> bool:
	return k >= 0 and k < _t.size() and _t[k][0] != "s" and _t[k][2] == w


## track <name> of animation <name> of this stack|card from token at (TimelineWords.trackRef): {track, animation, stack,
## last}; {} when the words are not that; {usage} when they are, wrongly
func _track_ref(at: int, end: int) -> Dictionary:
	if not _is_word(at, "track"):
		return {}
	var of_animation := -1
	var depth := 0
	for i in range(at + 1, end + 1):
		var tk: Array = _t[i]
		if tk[0] == "o" and tk[1] == "(":
			depth += 1
		elif tk[0] == "o" and tk[1] == ")" and depth > 0:
			depth -= 1
		if depth > 0 or not _is_word(i, "of"):
			continue
		if _is_word(i + 1, "animation"):
			of_animation = i
			break
	if of_animation < 0:
		return {}
	var usage := ["usage", "Use track <name> of animation <name> of this stack or of this card",
		"track <名前> of animation <名前> of this stack または of this card と書きます"]
	var scope := -1
	for i in range(of_animation + 2, end - 1):
		if _is_word(i, "of") and _is_word(i + 1, "this") and (_is_word(i + 2, "stack") or _is_word(i + 2, "card")):
			scope = i
			break
	if scope < 0 or of_animation - 1 < at + 1 or scope - 1 < of_animation + 2:
		return {"usage": usage}
	_p = at + 1
	var track := _expr_to(of_animation)
	_p = of_animation + 2
	var animation := _expr_to(scope)
	return {"track": track, "animation": animation, "stack": _is_word(scope + 2, "stack"), "last": scope + 2}


## set [the] volume|pan of track … to <value> (TimelineWords.set), _p at volume or pan
func _set_track() -> Array:
	var at := _p
	var prop: String = _t[at][2]
	var spelled: String = _t[at][1]
	var usage := ["usage", "Use set the %s of track <name> of animation <name> of this stack to <value>" % spelled,
		"set the %s of track <名前> of animation <名前> of this stack to <値> と書きます" % spelled]
	var to := -1
	for i in range(_t.size() - 2, at + 2, -1):
		if _is_word(i, "to"):
			to = i
			break
	if to < 0:
		_p = _t.size()
		return usage
	var ref := _track_ref(at + 2, to - 1)
	if ref.is_empty() or ref.has("usage") or ref.last != to - 1:
		_p = _t.size()
		return usage
	_p = to + 1
	var value := _expr_to(_t.size())
	return ["settrack", prop, ref.track, ref.animation, ref.stack, value]


func _of_3d(k: int) -> int:
	var depth := 0
	for i in range(k, _t.size()):
		var tk: Array = _t[i]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"] and depth > 0:
			depth -= 1
		elif depth == 0 and tk[0] == "w" and tk[2] == "of":
			if _node_word_at(i + 1) or i + 1 < _t.size() and _t[i + 1][0] == "w" and _t[i + 1][2] == "material3d":
				return i
	return -1


## A word naming a 3D node (with card/bkgnd before it) at token k
func _node_word_at(k: int) -> bool:
	if k >= _t.size() or _t[k][0] != "w":
		return false
	var w: String = _t[k][2]
	if LAYER_WORDS.has(w) and k + 1 < _t.size() and _t[k + 1][0] == "w":
		w = _t[k + 1][2]
	return w in NODE3D_WORDS or w == "me" or w == "scene3d"


## The first token from..to (not in brackets) that is the word w followed by a 3D node's word, else -1
func _word_before_node(w: String, from: int, to: int) -> int:
	var depth := 0
	for k in range(from, to):
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"] and depth > 0:
			depth -= 1
		elif depth == 0 and tk[0] == "w" and tk[2] == w and _node_word_at(k + 1):
			return k
	return -1


## [the] data <key> of <panel>, "data" at token k (TTalk.panelDataRef / reducePanelData): the key goes up to the first "of"
## (not in brackets) after which a panel is named — panel "P" [of card …], me, the target —, else to the first one after
## which a variable stands (it holds a panel, found when the line runs); data["k"] is the key "k". {"ref": ["paneldata",
## key, ["obj", spec]], "end": the token after the panel}, with _p there, or {} with _p as it was when it is none
func _panel_data_at(k: int) -> Dictionary:
	if k + 3 >= _t.size() or _t[k][0] != "w" or _t[k][2] != "data":
		return {}
	if _t[k + 1][0] == "w" and _t[k + 1][2] == "of":
		return {}
	var save := _p
	var save_fail := _fail
	var depth := 0
	var held := -1
	for i in range(k + 1, _t.size() - 1):
		var tk: Array = _t[i]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"]:
			if depth == 0:
				break
			depth -= 1
		elif depth == 0 and tk[0] == "w" and tk[2] == "of":
			_p = i + 1
			var spec := _object()
			var end := _p
			var named: bool = not spec.is_empty() and _fail == "" and spec.type in ["panel", "me", "target"]
			_fail = save_fail
			if named:
				var ref := _panel_data_key(k + 1, i, ["obj", spec])
				_p = end
				return {"ref": ref, "end": end}
			var nx: Array = _t[i + 1]
			if held < 0 and nx[0] == "w" and not (nx[2] in NAME_END_WORDS) and not (nx[2] in ["the", "id", "me", "target", "not"]) \
					and not CONSTANTS.has(nx[2]) and not PART_WORDS.has(nx[2]) and not LAYER_WORDS.has(nx[2]):
				held = i
	_p = save
	_fail = save_fail
	if held < 0:
		return {}
	_p = held + 1
	var v := _unary()
	var end2 := _p
	if _fail != "" or end2 != held + 2:
		_p = save
		_fail = save_fail
		return {}
	var ref2 := _panel_data_key(k + 1, held, ["obj", {"type": "value", "expr": v}])
	_p = end2
	return {"ref": ref2, "end": end2}


## A Panel Data reference: the key read from token a up to b (not b; [ … ] round it taken off) and the panel
func _panel_data_key(a: int, b: int, panel: Array) -> Array:
	if a < b and _t[a][0] == "o" and _t[a][1] == "[":
		var depth := 0
		var close := -1
		for j in range(a, b):
			if _t[j][0] == "o" and _t[j][1] in ["(", "["]:
				depth += 1
			elif _t[j][0] == "o" and _t[j][1] in [")", "]"]:
				depth -= 1
				if depth == 0:
					close = j
					break
		if close == b - 1:
			a += 1
			b -= 1
	if b <= a:
		return _bad("Missing Panel Data key")
	_p = a
	var key := _expr_to(b)
	return ["paneldata", key, panel]


## An object read from _p to end (no more): its spec, or {} when that is not one object
func _object_to(end: int) -> Dictionary:
	var keep := _t
	_t = _t.slice(0, end)
	var spec := _object()
	var whole := _p == end
	_t = keep
	if spec.is_empty() or not whole or _fail != "":
		return {}
	return spec


## on soundChannel <name>, with fade <time> seconds|ticks|milliseconds in a play line (SOUND-MIXER-SPEC-ja.md §3), in any order
## after the sound: taken out before the notes are read, as HyperZebra's PlayWords. ["playon", the line without them, the
## channel's name or null, the fade's time or null, its unit in seconds]; [] when the line has neither
func _play_channel() -> Array:
	if not hz.channels.words_on():
		return []
	var n := _t.size()
	var depth := 0
	var starts := []
	var on := -1
	var fade := -1
	for k in range(_p, n):
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"]:
			depth -= 1
		elif depth == 0 and tk[0] == "w" and k > _p:
			var next: String = _t[k + 1][2] if k + 1 < n and _t[k + 1][0] == "w" else ""
			if tk[2] == "on" and next == "soundchannel" or tk[2] == "with" and next == "fade":
				if (on if tk[2] == "on" else fade) >= 0:
					return _bad_play()
				if tk[2] == "on":
					on = k
				else:
					fade = k
				starts.append(k)
			elif tk[2] == "at" and _node_word_at(k + 1):
				starts.append(k)
	if on < 0 and fade < 0:
		return []
	# (looping: the line's last word, or the last one before another of these words)
	for k in range(_p + 1, n):
		if _t[k][0] == "w" and _t[k][2] == "looping" and (k == n - 1 or starts.has(k + 1)):
			starts.append(k)
	starts.append(n)
	starts.sort()
	var ends := func(k: int) -> int: return starts[starts.find(k) + 1]
	var channel = null
	var time = null
	var unit := 0.0
	var first := _p
	if on >= 0:
		var end: int = ends.call(on)
		if end < on + 3:
			return _bad_play()
		_p = on + 2
		channel = _expr_to(end)
	if fade >= 0 and _fail == "":
		var end: int = ends.call(fade)
		unit = _tween_unit(_t[end - 1]) if end >= fade + 4 else 0.0
		if unit <= 0:
			return _bad_tween(hz._t("with fade needs a unit for its time: with fade 2 seconds, with fade 30 ticks",
				"with fade の時間には単位が要ります: with fade 2 seconds、with fade 30 ticks"))
		_p = fade + 2
		time = _expr_to(end - 1)
	if _fail != "":
		return ["bad", _fail]
	# the line without them
	var rest := []
	for k in n:
		if not (on >= 0 and k >= on and k < int(ends.call(on)) or fade >= 0 and k >= fade and k < int(ends.call(fade))):
			rest.append(_t[k])
	_t = rest
	_p = first - 1
	if _p + 1 >= _t.size():
		return _bad_play()
	var line := _statement()
	return ["bad", _fail] if _fail != "" else ["playon", line, channel, time, unit]


func _bad_play() -> Array:
	return _bad_tween(hz._t("Use play <sound> on soundChannel <name> [looping] [with fade <time> seconds]",
		"play <音> on soundChannel <名前> [looping] [with fade <時間> seconds] の形で書いてください"))


## play animation ["clip"] of model3D … [looping] (3D-BASIC-SPEC-ja.md §4.5); play <sound> at <3D node> [looping], play stop at
## <node> (Scene3DSound); [] when the line is none of them
func _play3d() -> Array:
	var looping: bool = _t.size() > _p + 1 and _t[_t.size() - 1][0] == "w" and _t[_t.size() - 1][2] == "looping"
	var end := _t.size() - (1 if looping else 0)
	if _peek("animation") and _t.size() >= _p + 3:
		var of_at := _word_before_node("of", _p + 1, end)
		if of_at > 0:
			_p += 1
			var clip = null
			if of_at > _p:
				clip = _expr_to(of_at)
				if _fail != "":
					return ["bad", _fail]
			_p = of_at + 1
			var spec := _object_to(end)
			if spec.is_empty():
				return _bad(hz._t("play animation plays a model3D's animation", "play animation はモデル(model3D)のアニメーションを再生します"))
			_p = _t.size()
			return ["playanim", clip, spec, looping]
	var at_k := _word_before_node("at", _p + 1, end)
	if at_k > 0:
		var snd = null
		if not (_peek("stop") and at_k == _p + 1):
			snd = _expr_to(at_k)
			if _fail != "":
				return ["bad", _fail]
		_p = at_k + 1
		var spec := _object_to(end)
		if spec.is_empty():
			return _bad(hz._t("play … at plays a sound from a model3D, camera3D or light3D", "play … at は model3D・camera3D・light3D から音を鳴らします"))
		_p = _t.size()
		return ["play3d", snd, spec, looping]
	return []


## A 3D node from _p to end: ["obj", spec] (an object's words: model3D "Boy", me) or ["named", expression] (a value that
## names it: "Boy", a long id in a variable), as TTalk.node3D; [] when it is neither
func _node_ref_to(end: int) -> Array:
	if _node_word_at(_p):
		var spec := _object_to(end)
		if spec.is_empty():
			return []
		_p = end
		return ["obj", spec]
	if _p >= end:
		return []
	var e := _expr_to(end)
	if _fail != "":
		return []
	return ["named", e]


## lookAt <3D node> toward <3D node | x,y,z> (TTalk's)
func _lookat() -> Array:
	var usage: String = hz._t("Use lookAt <model3D, camera3D or light3D> toward <one of them or x,y,z>",
		"lookAt <model3D・camera3D・light3D> toward <そのどれか か x,y,z> と書いてください")
	var tw := -1
	for k in range(_p + 1, _t.size()):
		if _t[k][0] == "w" and _t[k][2] == "toward":
			tw = k
			break
	if tw < 0 or tw + 1 >= _t.size():
		return _bad(usage)
	var who := _node_ref_to(tw)
	if who.is_empty():
		return ["bad", _fail] if _fail != "" else _bad(hz._t("lookAt turns a model3D, camera3D or light3D",
			"lookAt で向きを変えられるのは model3D・camera3D・light3D です"))
	_p = tw + 1
	var target := []
	if _node_word_at(_p):
		var spec := _object_to(_t.size())
		if spec.is_empty():
			return _bad(usage)
		target = ["obj", spec]
	else:
		var e := _list_until([])
		if _fail != "":
			return ["bad", _fail]
		target = ["value", e]
	_p = _t.size()
	return ["lookat", who, target]


## attach3D <3D node> to <figure model3D> at "bone" | attach3D <3D node> to none (TTalk's)
func _attach3d() -> Array:
	var to := -1
	var at := -1
	for k in range(_p + 1, _t.size()):
		if _t[k][0] == "w":
			if to < 0 and _t[k][2] == "to":
				to = k
			elif to >= 0 and _t[k][2] == "at":
				at = k
	if to < 0:
		return _bad_tween(hz._t("Use attach3D <model3D, camera3D or light3D> to <figure model3D> at \"bone\"",
			"attach3D <model3D・camera3D・light3D> to <人・動物の model3D> at \"骨\" の形で使ってください"))
	var who := _node_ref_to(to)
	if who.is_empty():
		return ["bad", _fail] if _fail != "" else _bad_tween(_attach3d_who())
	if to == _t.size() - 2 and _t[to + 1][0] == "w" and _t[to + 1][2] == "none":
		_p = _t.size()
		return ["attach3d", who, [], []]
	if at < 0:
		return _bad_tween(hz._t("attach3D needs at \"bone\" (leftHand, rightHand, head …)",
			"attach3D には at \"骨\" が要ります(leftHand・rightHand・head …)"))
	_p = to + 1
	var fig := _node_ref_to(at)
	if fig.is_empty():
		return ["bad", _fail] if _fail != "" else _bad_tween(_attach3d_figure())
	_p = at + 1
	var bone := _expr_to(_t.size())
	if _fail != "":
		return ["bad", _fail]
	_p = _t.size()
	return ["attach3d", who, fig, bone]


func _attach3d_who() -> String:
	return hz._t("attach3D attaches a model3D, camera3D or light3D", "attach3D で付けられるのは model3D・camera3D・light3D です")


func _attach3d_figure() -> String:
	return hz._t("attach3D attaches to a figure model3D (figure/human …)", "attach3D の付け先は人・動物の model3D です(figure/human …)")


## attach3D's run
func _attach3d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var who = await _node3d_of(ctx, st[1])
	if m.stopped:
		return
	if not (who is HZNode3D):
		hz._error(m, _attach3d_who())
		return
	var e := ""
	if st[2].is_empty():
		e = who.let_go()
	else:
		var fig = await _node3d_of(ctx, st[2])
		if m.stopped:
			return
		var f: HZPresets3D.Made = null
		if fig is HZNode3D:
			fig.read()
			f = fig.figure()
		if f == null:
			hz._error(m, _attach3d_figure())
			return
		var bone: String = hz.str_of(await _eval(ctx, st[3]))
		if m.stopped:
			return
		var names: PackedStringArray = (f.rig as HZFigures3D.Figure).rig.names
		if not names.has(bone):
			hz._error(m, hz._t("No such bone: %s. Use one of: %s", "その骨はありません: %s。次のどれかを使ってください: %s") % [bone, ", ".join(names)])
			return
		e = who.attach_to(fig, bone)
	if e != "":
		hz._error(m, e)


## walk3D <model3D> to <3D object or x,y,z> [within d] [at speed s] (3D-RPG-SAMPLE-SPEC-ja.md §4.1, TTalk's)
func _walk3d() -> Array:
	var to_k := -1
	var within_k := -1
	var speed_k := -1
	for k in range(_p + 1, _t.size()):
		if _t[k][0] != "w":
			continue
		var w: String = _t[k][2]
		if to_k < 0 and w == "to":
			to_k = k
		elif to_k > 0 and within_k < 0 and w == "within":
			within_k = k
		elif to_k > 0 and speed_k < 0 and w == "at" and k + 2 < _t.size() and _t[k + 1][0] == "w" and _t[k + 1][2] == "speed":
			speed_k = k
	if to_k < 0 or to_k + 1 >= _t.size():
		return _bad(hz._t("Use walk3D <model3D> to <3D object or x,y,z> [within d] [at speed s]",
			"walk3D <model3D> to <3D オブジェクトか x,y,z> [within d] [at speed s] と書きます"))
	var end := _t.size()
	if within_k > 0:
		end = mini(end, within_k)
	if speed_k > 0:
		end = mini(end, speed_k)
	var who := _node_ref_to(to_k)
	if who.is_empty():
		return ["bad", _fail] if _fail != "" else _bad(hz._t("walk3D moves a model3D", "walk3D で歩かせられるのは model3D です"))
	_p = to_k + 1
	var target := []
	if _node_word_at(_p):
		var spec := _object_to(end)
		if spec.is_empty():
			return _bad(hz._t("walk3D goes to a 3D object or to x,y,z", "walk3D の行き先は 3D オブジェクトか x,y,z です"))
		target = ["obj", spec]
	else:
		var keep := _t
		_t = _t.slice(0, end)
		var e := _list_until([])
		_t = keep
		if _fail != "":
			return ["bad", _fail]
		target = ["value", e]
	var within = null
	if within_k > 0:
		_p = within_k + 1
		within = _expr_to(speed_k if speed_k > within_k else _t.size())
	var spd = null
	if speed_k > 0:
		_p = speed_k + 2
		spd = _expr_to(within_k if within_k > speed_k else _t.size())
	if _fail != "":
		return ["bad", _fail]
	_p = _t.size()
	return ["walk3d", who, target, within, spd]


## push3D <node> with x,y,z [at x,y,z] (an impulse, N·s, at a point in the space) / push3D <node> turning x,y,z (a turning
## impulse): to a body of the 3D physics (TTalk's push3D, 3D-BASIC-SPEC-ja.md §14.1)
func _push3d() -> Array:
	var with_k := -1
	var at_k := -1
	var turning := false
	for k in range(_p, _t.size()):
		var t: Array = _t[k]
		if t[0] != "w":
			continue
		if with_k < 0 and (t[2] == "with" or t[2] == "turning"):
			with_k = k
			turning = t[2] == "turning"
		elif with_k > 0 and not turning and t[2] == "at":
			at_k = k
	if with_k <= _p or with_k == _t.size() - 1 or at_k == _t.size() - 1:
		return _bad(hz._t("Use push3D <node> with x,y,z [at x,y,z]", "push3D <ノード> with x,y,z [at x,y,z] と書いてください"))
	var who := _node_ref_to(with_k)
	if who.is_empty():
		return ["bad", _fail] if _fail != "" else _bad(hz._t("push3D pushes a model3D", "push3D で押せるのは model3D です"))
	_p = with_k + 1
	var keep := _t
	_t = _t.slice(0, at_k if at_k > 0 else _t.size())
	var e := _list_until([])
	_t = keep
	var at_e = null
	if at_k > 0 and _fail == "":
		_p = at_k + 1
		at_e = _list_until([])
	if _fail != "":
		return ["bad", _fail]
	_p = _t.size()
	return ["push3d", who, e, at_e, turning]


## x,y,z from a list of three or one value "x,y,z": a Vector3, or null
func _vec3_eval(ctx: Dictionary, e: Array) -> Variant:
	var text := ""
	if e[0] == "list":
		var vals := PackedStringArray()
		for x in e[1]:
			vals.append(hz.str_of(await _eval(ctx, x)))
		text = ",".join(vals)
	else:
		text = hz.str_of(await _eval(ctx, e))
	var v = HZNode3D.numbers(text)
	return Vector3(v[0], v[1], v[2]) if v != null and v.size() == 3 else null


func _push3d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var who = await _node3d_of(ctx, st[1])
	if m.stopped:
		return
	if not (who is HZNode3D):
		hz._error(m, hz._t("push3D pushes a model3D", "push3D で押せるのは model3D です"))
		return
	var imp = await _vec3_eval(ctx, st[2])
	var at = null
	if st[3] != null and not m.stopped:
		at = await _vec3_eval(ctx, st[3])
		if at == null and not m.stopped:
			hz._error(m, HZNode3D._need("push3D", 3))
			return
	if m.stopped:
		return
	if imp == null:
		hz._error(m, HZNode3D._need("push3D", 3))
		return
	hz.physics3d.push(who, imp, at, st[4])


## create [card | bkgnd] model3D | camera3D | light3D | emitter3D ["name"] [from file <f> | from asset <a> | from mesh |
## from preset <recipe> [with <parameters>]] [in <card>] (TTalk's create: 3D-BASIC-SPEC-ja.md §4.5, 3D-MODELER-SPEC-ja.md §2):
## ["create3d", in background, kind word, name expression or null, from, in]
func _create3d() -> Array:
	var in_bg := false
	if LAYER_WORDS.has(_word()):
		in_bg = LAYER_WORDS[_word()] == "background"
		_p += 1
	var word: String = _t[_p][2]
	_p += 1
	var end := _t.size()
	var in_k := -1
	var from_k := -1
	var depth := 0
	for k in range(_p, end):
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"] and depth > 0:
			depth -= 1
		elif depth == 0 and tk[0] == "w":
			if in_k < 0 and tk[2] == "in" and k + 1 < end:
				in_k = k
			elif from_k < 0 and in_k < 0 and tk[2] == "from":
				from_k = k
	var name_end := from_k if from_k >= 0 else (in_k if in_k >= 0 else end)
	var nm = null
	if name_end > _p:
		nm = _expr_to(name_end)
		if _fail != "":
			return ["bad", _fail]
	var from := []
	if from_k >= 0:
		_p = from_k + 1
		var f_end := in_k if in_k >= 0 else end
		var w0 := _word()
		if _node_word_at(_p) or w0 == "template3d":
			var spec := _object_to(f_end)
			if spec.is_empty():
				return _bad("Use create model3D [name] from template3D …")
			from = ["object", spec]
		elif w0 == "mesh" and _p + 1 == f_end and word == "model3d":
			from = ["mesh"]
		elif w0 in ["lathe", "extrude", "heightmap"] and _word(1) == "of" and word == "model3d":
			return _bad(hz._t("Not in Godot yet: create model3D from " + w0, "Godot ではまだ動きません: create model3D from " + w0))
		elif w0 == "preset" and (word == "model3d" or word == "emitter3d"):
			_p += 1
			var with_k := -1
			for k in range(_p + 1, f_end):
				if _t[k][0] == "w" and _t[k][2] == "with":
					with_k = k
					break
			var what := _expr_to(with_k if with_k > 0 else f_end)
			var with = null
			if with_k > 0:
				_p = with_k + 1
				with = _expr_to(f_end)
			from = ["preset", what, with]
		elif w0 == "obj" and word == "model3d" and _p + 1 < f_end:
			# create model3D [name] from obj <OBJ text> [with mtl <MTL text>] (TTalk's)
			_p += 1
			var mtl_k := -1
			for k in range(_p + 1, f_end - 1):
				if _t[k][0] == "w" and _t[k][2] == "with" and _t[k + 1][0] == "w" and _t[k + 1][2] == "mtl":
					mtl_k = k
					break
			var obj_e := _expr_to(mtl_k if mtl_k > 0 else f_end)
			var mtl_e = null
			if mtl_k > 0:
				_p = mtl_k + 2
				mtl_e = _expr_to(f_end)
			from = ["obj", obj_e, mtl_e]
		elif w0 == "asset" and word == "model3d" and _p + 1 < f_end:
			_p += 1
			from = ["asset", _expr_to(f_end)]
		else:
			if w0 == "file":
				_p += 1
			if word != "model3d" or _p >= f_end:
				return _bad("Use create emitter3D [name] from preset <preset>" if word == "emitter3d" else "Use create model3D [name] from file <path>")
			from = ["file", _expr_to(f_end)]
		if _fail != "":
			return ["bad", _fail]
	var inside := []
	if in_k >= 0:
		_p = in_k + 1
		inside = _node_ref_to(end)
		if inside.is_empty():
			var spec := _object_to(end)
			if spec.is_empty():
				return _bad(hz._t("No such scene3D", "その scene3D はありません"))
			inside = ["obj", spec]
	_p = end
	return ["create3d", in_bg, word, nm, from, inside]


## create model3D …'s run (TTalk's create): the node made in the card's 3D space (the background's), it the new node
func _create3d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var word: String = st[2]
	if word == "template3d":
		# create template3D [name] from model3D …: it the template (Scene3DTemplates.make)
		var src = null
		if (st[4] as Array).size() > 1 and st[4][0] == "object":
			src = await object(ctx, st[4][1], false)
			if m.stopped:
				return
		if not (src is HZNode3D):
			hz._error(m, hz._t("Use create template3D [name] from model3D …", "create template3D [名前] from model3D … のように書いてください"))
			return
		var tn := ""
		if st[3] != null:
			tn = hz.str_of(await _eval(ctx, st[3]))
			if m.stopped:
				return
		var made = hz.game.make_template3d(tn, src)
		if made is String:
			hz._error(m, made)
			return
		ctx.L["it"] = "template3D id " + str(made.hz_id)
		return
	if word == "scene3d":
		hz._error(m, hz._t("Not in Godot yet: create " + word, "Godot ではまだ動きません: create " + word))
		return
	if word == "node3d":
		hz._error(m, hz._t("Create a model3D, camera3D, light3D or emitter3D", "model3D、camera3D、light3D、emitter3D のどれかを作ってください"))
		return
	var from: Array = st[4]
	var what := ""
	if from.size() > 1 and from[0] in ["preset", "file", "asset"]:
		what = hz.str_of(await _eval(ctx, from[1]))
		if m.stopped:
			return
		if from[0] == "preset" and from[2] != null:
			var with: String = hz.str_of(await _eval(ctx, from[2])).strip_edges()
			if m.stopped:
				return
			if not with.is_empty():
				what = what.strip_edges() + " " + with
	var tmpl = null
	if not from.is_empty() and from[0] == "object":
		tmpl = await object(ctx, from[1], false)
		if m.stopped:
			return
		if not (tmpl is HZTemplate) or tmpl.prototype == null or word != "model3d":
			hz._error(m, "Use create model3D [name] from template3D …")
			return
	var nm := ""
	if st[3] != null:
		nm = hz.str_of(await _eval(ctx, st[3]))
		if m.stopped:
			return
	var owner: Node = hz.background_of() if st[1] else hz.this_card
	if not (st[5] as Array).is_empty():
		var inside = await _node3d_of(ctx, st[5]) if st[5][0] == "named" else await object(ctx, st[5][1], false)
		if m.stopped:
			return
		if inside is HZStack:
			inside = hz.this_card
		inside = hz.node_of(inside)
		if inside is HZCard or inside is HZBackground or inside is HZShape and inside.is_scene3d():
			owner = inside # (… in scene3D "View": that window's world, TTalk's create)
		else:
			hz._error(m, hz._t("No such scene3D", "その scene3D はありません"))
			return
	else:
		# (a card that shows a scene3D window and has nothing in its 3D space yet puts it in that window, as 0.1 to 0.4 did;
		# the background's space in use: the card's then: TTalk's create)
		var into := HZWorld3D.of(owner, false)
		if into == null or into.nodes.is_empty():
			var window: Node = null
			for o in ([hz.background_of()] if st[1] else [hz.this_card, hz.background_of()]):
				if window == null:
					var shapes: Array = hz.scene3d_shapes(o)
					if not shapes.is_empty():
						window = shapes[0]
			var bgw := HZWorld3D.of(hz.background_of(), false) if not st[1] and hz.background_of() != null else null
			if bgw != null and not bgw.nodes.is_empty():
				window = null
			if window != null:
				owner = window
	var w := HZWorld3D.of(owner, true)
	if tmpl != null:
		# (a copy of the template's model, its script the template's: Scene3DTemplates.instantiate)
		var made: HZNode3D = hz.game.instantiate_template3d(tmpl, w, nm)
		ctx.L["it"] = hz.node_made_name(made)
		return
	var kind: int = {"model3d": HZNode3D.MODEL, "camera3d": HZNode3D.CAMERA, "light3d": HZNode3D.LIGHT, "emitter3d": HZNode3D.EMITTER}[word]
	var n := w.add_node(kind, nm)
	var e := ""
	if kind == HZNode3D.EMITTER:
		# (with no preset: an emitter of the default settings, as TTalk's create makes one)
		e = n.particles().apply_preset(what) if not from.is_empty() else ""
	elif not from.is_empty():
		match from[0]:
			"obj":
				var obj_text: String = hz.str_of(await _eval(ctx, from[1]))
				var mtl_text: String = "" if from[2] == null else hz.str_of(await _eval(ctx, from[2]))
				if m.stopped:
					w.remove_node(n)
					return
				var made = HZObj3D.mesh(obj_text, mtl_text)
				if made is String:
					e = hz._t("Cannot use the model: ", "そのモデルは使えません: ") + made
				else:
					n.set_obj_mesh(made)
			"mesh":
				n.set_property("vertices", "")
			"file":
				var r = n.set_property("file", what)
				e = r if r is String else ""
			"asset":
				var r = n.set_property("asset", what)
				e = r if r is String else ""
			"preset":
				e = n.apply_recipe(what)
	if e != "":
		w.remove_node(n)
		hz._error(m, e)
		return
	ctx.L["it"] = hz.node_made_name(n) # (card model3D id 4: ONode3D.getIdName; model3D id 5 of card scene3D id 4)


## add vertex x,y,z [normal nx,ny,nz] [uv u,v] to <model3D> / add triangle a,b,c[,slot] to <model3D> (TTalk.meshAdd3D, a
## model's script mesh, 3D-BASIC-SPEC-ja.md §6.3): ["meshadd", word, positions' items, normal's or null, uv's or null, spec];
## [] when the words are not that
func _mesh_add3d() -> Array:
	var what := _word()
	var to := -1
	for k in range(_t.size() - 2, _p, -1):
		if _t[k][0] == "w" and _t[k][2] == "to" and _node_word_at(k + 1):
			to = k
			break
	if to < 0:
		return []
	var save := _p
	_p = to + 1
	var spec := _object_to(_t.size())
	if spec.is_empty():
		_p = save
		_fail = ""
		return []
	var start := save + 1
	if what == "triangle":
		var items := _items_to(start, to)
		if _fail != "":
			return ["bad", _fail]
		_p = _t.size()
		return ["meshadd", what, items, null, null, spec]
	var normal_at := -1
	var uv_at := -1
	var depth := 0
	for k in range(start, to):
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"] and depth > 0:
			depth -= 1
		elif depth == 0 and tk[0] == "w" and tk[2] == "normal" and normal_at < 0:
			normal_at = k
		elif depth == 0 and tk[0] == "w" and tk[2] == "uv" and uv_at < 0:
			uv_at = k
	var pos_end := mini(to if normal_at < 0 else normal_at, to if uv_at < 0 else uv_at)
	var pos := _items_to(start, pos_end)
	var nrm = null
	var uv = null
	if _fail == "" and normal_at >= 0:
		nrm = _items_to(normal_at + 1, uv_at if uv_at > normal_at else to)
	if _fail == "" and uv_at >= 0:
		uv = _items_to(uv_at + 1, normal_at if normal_at > uv_at else to)
	if _fail != "":
		return ["bad", _fail]
	_p = _t.size()
	return ["meshadd", what, pos, nrm, uv, spec]


## The values from..end apart by commas outside brackets, each an expression (TTalk.itemsOf3D)
func _items_to(from: int, end: int) -> Array:
	var out := []
	var depth := 0
	var start := from
	for k in range(from, end + 1):
		var last := k == end
		if not last:
			var tk: Array = _t[k]
			if tk[0] == "o" and tk[1] in ["(", "["]:
				depth += 1
			elif tk[0] == "o" and tk[1] in [")", "]"] and depth > 0:
				depth -= 1
		if last or depth == 0 and _t[k][0] == "o" and _t[k][1] == ",":
			if k <= start:
				_bad(hz._t("Numbers are missing here", "ここに数がありません"))
				return []
			_p = start
			out.append(_expr_to(k))
			if _fail != "":
				return []
			start = k + 1
	return out


## The items' values joined by commas, as numbers (HZNode3D.numbers); null: one is not a number
func _items_numbers(ctx: Dictionary, items) -> Variant:
	if items == null:
		return null
	var parts: PackedStringArray = []
	for e in items:
		parts.append(hz.str_of(await _eval(ctx, e)).strip_edges())
	return HZNode3D.numbers(",".join(parts))


## add vertex / add triangle's run: it the new vertex's or triangle's number
func _mesh_add3d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var who = await object(ctx, st[5], false)
	if m.stopped:
		return
	if not (who is HZNode3D) or who.kind != HZNode3D.MODEL:
		hz._error(m, hz._t("add %s adds to a model3D's mesh" % st[1], "add %s はモデル(model3D)のメッシュに足します" % st[1]))
		return
	var r: Variant
	if st[1] == "triangle":
		var v = await _items_numbers(ctx, st[2])
		if m.stopped:
			return
		r = who.add_triangle(Array(v) if v != null else [])
	else:
		var p = await _items_numbers(ctx, st[2])
		var n = await _items_numbers(ctx, st[3])
		var uv = await _items_numbers(ctx, st[4])
		if m.stopped:
			return
		if p == null or p.size() != 3 or st[3] != null and (n == null or n.size() != 3) or st[4] != null and (uv == null or uv.size() != 2):
			hz._error(m, hz._t("Use add vertex x,y,z [normal nx,ny,nz] [uv u,v] to model3D …",
				"add vertex x,y,z [normal nx,ny,nz] [uv u,v] to model3D … のように書いてください"))
			return
		r = who.add_vertex(Array(p), null if n == null else Array(n), null if uv == null else Array(uv))
	if r is String:
		hz._error(m, r)
		return
	ctx.L["it"] = str(r)


## The node a _node_ref_to names (null: none)
func _node3d_of(ctx: Dictionary, ref: Array) -> Variant:
	if ref[0] == "obj":
		return await object(ctx, ref[1], false)
	var v = await _eval(ctx, ref[1])
	if ctx.m.stopped:
		return null
	return HZWords3D.node(hz, hz.str_of(v))


## lookAt's run: a figure's head and eyes turn (its gaze), anything else turns its -Z toward the point
func _lookat_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var who = await _node3d_of(ctx, st[1])
	if m.stopped:
		return
	if not (who is HZNode3D):
		hz._error(m, hz._t("lookAt turns a model3D, camera3D or light3D", "lookAt で向きを変えられるのは model3D・camera3D・light3D です"))
		return
	var need: String = hz._t("lookAt needs a 3D object or x,y,z after toward", "lookAt の toward の後には 3D のオブジェクトか x,y,z が必要です")
	var at = null
	var tg: Array = st[2]
	if tg[0] == "obj":
		var o = await object(ctx, tg[1], false)
		if m.stopped:
			return
		if o is HZNode3D:
			at = o.world_position()
	if at == null:
		var text := ""
		if tg[0] == "value":
			var e: Array = tg[1]
			if e[0] == "list":
				var vals := PackedStringArray()
				for x in e[1]:
					vals.append(hz.str_of(await _eval(ctx, x)))
				text = ",".join(vals)
			else:
				text = hz.str_of(await _eval(ctx, e))
			if m.stopped:
				return
		var v = HZNode3D.numbers(text)
		if v == null or v.size() != 3:
			hz._error(m, need)
			return
		at = Vector3(v[0], v[1], v[2])
	var n: HZNode3D = who
	if n.has_bone("head"):
		n.gaze = at
		n.changed()
		return
	n.set_world_rotation(HZNode3D.quat_look_at(n.world_position(), at))


## walk3D's run: the walker, where to, how near and how fast; the result "" or "unreachable"
func _walk3d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var who = await _node3d_of(ctx, st[1])
	if m.stopped:
		return
	if not (who is HZNode3D):
		hz._error(m, hz._t("walk3D moves a model3D", "walk3D で歩かせられるのは model3D です"))
		return
	var need: String = hz._t("walk3D needs a 3D object or x,y,z after to", "walk3D の to の後には 3D オブジェクトか x,y,z が要ります")
	var toward: HZNode3D = null
	var at = null
	var tg: Array = st[2]
	if tg[0] == "obj":
		var o = await object(ctx, tg[1], false)
		if m.stopped:
			return
		if not (o is HZNode3D):
			hz._error(m, hz._t("walk3D goes to a 3D object or to x,y,z", "walk3D の行き先は 3D オブジェクトか x,y,z です"))
			return
		toward = o
	else:
		var e: Array = tg[1]
		var text := ""
		var single := true
		if e[0] == "list":
			if e[1].size() != 3:
				hz._error(m, need)
				return
			var vals := PackedStringArray()
			for x in e[1]:
				vals.append(hz.str_of(await _eval(ctx, x)))
			text = ",".join(vals)
			single = false
		else:
			text = hz.str_of(await _eval(ctx, e))
		if m.stopped:
			return
		var v = HZNode3D.numbers(text)
		if v != null and v.size() == 3:
			at = Vector3(v[0], v[1], v[2])
		else:
			# (a value that names a 3D object: a long id in a variable, nodesNear3D's lines, a name)
			toward = HZWords3D.node(hz, text) if single else null
			if toward == null:
				hz._error(m, need)
				return
	var d := -1.0
	if st[3] != null:
		var dv = HZNode3D.one_number(hz.str_of(await _eval(ctx, st[3])))
		if m.stopped:
			return
		if dv == null:
			hz._error(m, HZNode3D._need_number("within"))
			return
		d = dv
		if toward == null:
			hz._error(m, hz._t("within goes with walking to a 3D object", "within は 3D オブジェクトへ歩くときに使います"))
			return
	if st[4] != null:
		var sv: String = hz.str_of(await _eval(ctx, st[4]))
		if m.stopped:
			return
		var se = who.set_property("walkspeed", sv)
		if se is String and se != "":
			hz._error(m, se)
			return
	var r = HZWalk3D.start(who, at, toward, d)
	if r is Dictionary:
		hz._error(m, str(r.error))
		return
	hz.result = r


## The 3D statements (3D-BASIC-SPEC-ja.md, TTalk's): [] when the line is none of them
func _statement3d(c: String) -> Array:
	match c:
		"walk3d":
			return _walk3d()
		"push3d":
			return _push3d()
		"duplicate":
			# duplicate model3D|camera3D|light3D|node3D …: a copy beside it, it its long id; duplicate sprite …: a copy over it, it
			# its id (TTalk's duplicate)
			if _at_end():
				return _usage("Cannot understand the arguments of duplicate", "“duplicate”の引数がわかりません。")
			var ref := _node_ref_to(_t.size()) if _node_word_at(_p) else _sprite_to(_t.size())
			if ref.is_empty():
				return ["bad", _fail] if _fail != "" else _bad(hz._t("duplicate copies a model3D, camera3D or light3D",
					"duplicate で複製できるのは model3D・camera3D・light3D です"))
			_p = _t.size()
			return ["duplicate", ref]
		"lookat":
			return _lookat()
		"attach3d":
			return _attach3d()
		"create":
			var at := _p
			if LAYER_WORDS.has(_word()) and _word(1) in NODE3D_WORDS + ["template3d", "scene3d"]:
				at += 1
			if at < _t.size() and _t[at][0] == "w" and _t[at][2] in NODE3D_WORDS + ["template3d", "scene3d"]:
				return _create3d()
		"stop":
			# stop walk3D model3D …; stop animation [clip] of model3D …
			if _peek("walk3d"):
				_p += 1
				var ref := _node_ref_to(_t.size())
				if ref.is_empty():
					return ["bad", _fail] if _fail != "" else _bad(hz._t("stop walk3D stops a model3D", "stop walk3D で止められるのは model3D です"))
				_p = _t.size()
				return ["stopwalk3d", ref]
			if _peek("animation"):
				var of_at := _word_before_node("of", _p + 1, _t.size())
				if of_at > 0:
					_p = of_at + 1
					var spec := _object_to(_t.size())
					if spec.is_empty():
						return _bad(hz._t("stop animation stops a model3D's animation", "stop animation はモデル(model3D)のアニメーションを止めます"))
					_p = _t.size()
					return ["stopanim", spec]
	return []


func _game_statement(c: String) -> Array:
	match c:
		"spawn":
			return _spawn()
		"shake":
			return _shake()
		"tween":
			return _tween()
		"walk2d":
			return _walk2d()
		"emit":
			var usage := "Use emit <number> from emitter2D <emitter> [at x,y]"
			var n := _expr_until(["from"])
			if not _peek("from"):
				return _bad(usage)
			_p += 1
			var spec = _object()
			if spec.is_empty():
				# (a value that names one: emit 9 from it)
				spec = _expr_until(["at"])
				if _fail != "":
					return _bad(usage)
			var at = null
			if _peek("at"):
				_p += 1
				at = _list_until([])
			return ["emit", n, spec, at]
		"advance":
			if _peek("dialogue"):
				return _dialogue(c)
		"start", "stop":
			if _peek("dialogue"):
				return _dialogue(c)
			if c == "stop" and _word() in ["tween", "tweens"]:
				return _stop_tween()
			if c == "stop" and _word() == "shaking" and _p + 2 == _t.size() and _word(1) in ["camera", "card", "cd"]:
				# stop shaking camera | card (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2)
				var whole := _word(1) != "camera"
				_p = _t.size()
				return ["stopshake", whole]
			if c == "stop" and _word() == "walk2d":
				_p += 1
				var who := _sprite_to(_t.size())
				_p = _t.size()
				return ["stopwalk2d", who]
			# start emitter2D "Rain", stop card emitter2D 2 (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
			if _word() == "emitter2d" or (LAYER_WORDS.has(_word()) and _word(1) == "emitter2d"):
				var spec := _object()
				if spec.is_empty():
					return _bad(hz._t("No such emitter2D", "その emitter2D はありません"))
				return ["emitter", c, spec]
			# start emitter3D "Fire", stop emitter3D "Fire" [now] (PARTICLE-3D-SPEC-ja.md §4.2)
			if _word() == "emitter3d" or (LAYER_WORDS.has(_word()) and _word(1) == "emitter3d"):
				var end := _t.size()
				var now: bool = c == "stop" and end - _p > 2 and _t[end - 1][0] == "w" and _t[end - 1][2] == "now"
				var spec := _object_to(end - 1 if now else end)
				if spec.is_empty():
					return _bad(hz._t("No such emitter3D", "その emitter3D はありません"))
				_p = end
				return ["emitter3d", c, spec, now]
		"create":
			# create [card | bkgnd] button | field ["name"]: a new part (HyperZebra's create button: the middle of the card);
			# create shape | graphic ["name"]: OpenXTalk's new graphic, a rectangle (TTalk)
			var pk := _p + (1 if LAYER_WORDS.has(_word()) else 0)
			if pk < _t.size() and _t[pk][0] == "w" and _t[pk][2] in ["button", "btn", "field", "fld", "shape", "graphic"]:
				var bg: bool = LAYER_WORDS.has(_word()) and LAYER_WORDS[_word()] == "background"
				var kind := "field" if _t[pk][2] in ["field", "fld"] else ("shape" if _t[pk][2] in ["shape", "graphic"] else "button")
				_p = pk + 1
				for k in range(_p, _t.size() - 1):
					if _t[k][0] == "w" and _t[k][2] == "in" and _t[k + 1][0] == "w" and _t[k + 1][2] == "panel":
						return _bad(hz._t("Not in Godot yet: create %s … in panel" % kind, "Godot ではまだ動きません: create %s … in panel" % kind))
				var pn = null if _at_end() else _expr_to(_t.size())
				if _fail != "":
					return ["bad", _fail]
				_p = _t.size()
				return ["createpart", bg, kind, pn]
			# create sprite, template2D, tileset2D, tileLayer2D, pictureLayer2D …
			if pk < _t.size() and _t[pk][0] == "w" and _t[pk][2] in CREATED_2D:
				return _create2d()
			# create [card | bkgnd] emitter2D ["name"] [from [preset] <preset>] (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
			var at := _p
			var in_bg := false
			if LAYER_WORDS.has(_word()) and _word(1) == "emitter2d":
				in_bg = LAYER_WORDS[_word()] == "background"
				at += 1
			if at < _t.size() and _t[at][0] == "w" and _t[at][2] == "emitter2d":
				_p = at + 1
				var nm = null
				if not _at_end() and not _peek("from"):
					nm = _expr_until(["from"])
				var preset = null
				if _peek("from"):
					_p += 1
					if _peek("preset"):
						_p += 1
					if _at_end():
						return _bad("Use create emitter2D [name] from preset <preset>")
					preset = _expr()
				return ["createemitter", in_bg, nm, preset]
		"reveal":
			# reveal field <field> [at <n> chars per second] [from <k>] (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4)
			var usage: String = hz._t("Use reveal field <field> [at <n> chars per second] [from <n>]",
				"reveal field <フィールド> [at <数> chars per second] [from <数>] と書いてください")
			var spec = _object()
			if spec.is_empty():
				return _bad(usage)
			var speed = null
			var from = null
			while _p < _t.size():
				if _peek("at") and speed == null:
					_p += 1
					speed = _expr_until(["chars", "characters", "char", "from"])
					if _peek("chars") or _peek("characters") or _peek("char"):
						while _p < _t.size() and not _peek("from"):
							_p += 1
				elif _peek("from") and from == null:
					_p += 1
					from = _expr_until(["at"])
				else:
					return _bad(usage)
				if _fail != "":
					return _bad(usage)
			return ["reveal", spec, speed, from, usage]
		"pause":
			if _peek("game") and _p + 1 == _t.size():
				_p += 1
				return ["pausegame"]
		"save":
			if _peek("game") and _p + 1 == _t.size():
				_p += 1
				return ["savegame"]
		"copy":
			if _peek("save") and _peek("slot", 1):
				_p += 2
				var a := _expr_until(["to"])
				if not _peek("to"):
					return _bad("Use copy save slot <name> to <name>")
				_p += 1
				return ["saveslot", "copy", a, _expr()]
			# copy [card | bkgnd] panel <panel> [to <card | background>]: OpenXTalk's copy of a group and its controls, it
			# being the copy (TTalk, OPanel.copyTo)
			var pk := _p + (1 if LAYER_WORDS.has(_word()) else 0)
			if pk < _t.size() and _t[pk][0] == "w" and _t[pk][2] in ["panel", "group", "grp"]:
				var to_at := _t.size()
				for k in range(pk + 1, _t.size()):
					if _t[k][0] == "w" and _t[k][2] == "to":
						to_at = k
						break
				var src := _object_to(to_at)
				if src.is_empty():
					return _bad("Cannot identify the panel to copy")
				var dest = null
				if to_at < _t.size():
					_p = to_at + 1
					dest = _object()
					if dest.is_empty() or not _at_end():
						return _bad("A panel is copied to a card or a background")
				_p = _t.size()
				return ["copypanel", src, dest]
	return []


## spawn sprite [name] [from template2D [id] <t> | from icon <i> | from animation <a>] [at x,y] [in background];
## spawn emitter2D [name] [from [preset] <p>] [at x,y] [in background] (SPRITE-GAMELOOP-SPEC-ja.md §4.1)
func _spawn() -> Array:
	var usage := "Use spawn sprite [name] from template2D <template> [at x,y]"
	var kind := _word()
	if kind == "emitter3d":
		return _spawn3d()
	if SPAWN_PARTS.has(kind):
		return _spawn_part()
	if not (kind in ["sprite", "emitter2d"]):
		return _bad(usage)
	_p += 1
	var keep := _t
	var n := _t.size()
	var in_bg := false
	if n - _p >= 2 and _t[n - 2][0] == "w" and _t[n - 2][2] == "in" and _t[n - 1][0] == "w" and _t[n - 1][2] in ["background", "bkgnd", "bg"]:
		in_bg = true
		_t = _t.slice(0, n - 2)
	var nm = null
	if not _at_end() and not _peek("from") and not _peek("at"):
		nm = _expr_until(["from", "at"])
	var from_kind := ""
	var from_what = null
	var by_id := false
	if _peek("from"):
		_p += 1
		if kind == "sprite":
			from_kind = _word()
			if not (from_kind in ["template2d", "icon", "animation"]) or _t[_p][0] != "w":
				_t = keep
				return _bad(usage)
			_p += 1
			if from_kind == "template2d" and _peek("id"):
				by_id = true
				_p += 1
		else:
			from_kind = "preset"
			if _peek("preset"):
				_p += 1
		if _at_end() or _peek("at"):
			_t = keep
			return _bad(usage)
		from_what = _expr_until(["at"])
	var at = null
	if _peek("at"):
		_p += 1
		at = _list_until([])
	var whole := _at_end()
	_t = keep
	if whole:
		_p = _t.size()
	return ["spawn", kind, nm, from_kind, from_what, by_id, at, in_bg]


const SPAWN_PARTS := {"button": "button", "btn": "button", "field": "field", "fld": "field", "shape": "shape", "graphic": "shape"}


## spawn button | field | shape [name] [from <part>] [at x,y] (SPRITE-GAMELOOP-SPEC-ja.md §4.4): ["spawnpart", the type, the
## name's expression or null, the part it is a copy of ([] when it is none, null: a new one), the place's or null]
func _spawn_part() -> Array:
	var type: String = SPAWN_PARTS[_word()]
	_p += 1
	var first := _p
	var end := _t.size()
	var from_at := _first_word(["from"], first, end)
	var at_at := -1
	for k in range(first, end):
		if k != from_at and _t[k][0] == "w" and _t[k][2] == "at":
			at_at = k
	var nm = _made_name(from_at if from_at >= 0 else (at_at if at_at >= 0 else end))
	var from = null
	if from_at >= 0:
		var name_fail := _fail
		_p = from_at + 1
		from = _sprite_to(at_at if at_at > from_at else end)
		_fail = name_fail
	var at = null
	if at_at >= 0:
		_p = at_at + 1
		at = _list_until([])
	if _fail != "":
		return ["bad", _fail]
	_p = end
	return ["spawnpart", type, nm, from, at]


## spawn emitter3D [name] from preset <preset> [at x,y,z | on <node>] (PARTICLE-3D-SPEC-ja.md §4.2)
func _spawn3d() -> Array:
	var usage := "Use spawn emitter3D [name] from preset <preset> [at x,y,z | on <node>]"
	_p += 1
	var end := _t.size()
	var from_k := -1
	var place_k := -1
	for k in range(_p, end):
		if _t[k][0] != "w":
			continue
		var w: String = _t[k][2]
		if from_k < 0 and w == "from":
			from_k = k
		elif place_k < 0 and (w == "at" or w == "on"):
			place_k = k
	var name_end := from_k if from_k >= 0 else (place_k if place_k >= 0 else end)
	var nm = null
	if _p < name_end:
		nm = _expr_to(name_end)
	var what = null
	if from_k >= 0:
		_p = from_k + 1
		var f_end := place_k if place_k > from_k else end
		if _p < f_end and _t[_p][0] == "w" and _t[_p][2] == "preset":
			_p += 1
		if _p >= f_end:
			return _bad(usage)
		what = _expr_to(f_end)
	var at = null
	var on := []
	if place_k >= 0:
		_p = place_k + 1
		if _t[place_k][2] == "at":
			# (x, y, z: the items one at a time, as spawn emitter2D's at)
			at = _list_until([])
		else:
			on = _node_ref_to(end)
			if on.is_empty():
				return _bad(usage)
	if _fail != "":
		return _bad(usage)
	_p = end
	return ["spawn", "emitter3d", nm, what, at, on]


## The first of the words (no text in quotes) from k on, before `before`; -1: none
func _first_word(words: Array, k: int, before: int) -> int:
	for i in range(k, before):
		if _t[i][0] == "w" and _t[i][2] in words:
			return i
	return -1


## The name after the kind word, up to `end` (null: none)
func _made_name(end: int) -> Variant:
	return null if _p >= end else _expr_to(end)


## A size's two values, up to `end`: one expression or a list (TTalk.commaValue); nothing there reads as empty
func _made_size(from: int, end: int) -> Array:
	if from >= end:
		return ["lit", ""]
	_p = from
	var save := _t
	_t = _t.slice(0, end)
	var e := _list_until([])
	_t = save
	return e


## A line not written as HyperZebra reads it: its error when it runs, the words as HyperZebra's
func _usage(en: String, ja: String) -> Array:
	_fail = ""
	_p = _t.size()
	return ["usage", en, ja]


## create [card | bkgnd] sprite | template2D | tileset2D | tileLayer2D | pictureLayer2D … (TTalk's create; SPRITE-GAMELOOP-
## SPEC-ja.md §3.5 and §4.3, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3 and §5.3): ["create2d", the layer said ("": none), the
## kind, its name's expression or null, and what it is made from, by its kind]
func _create2d() -> Array:
	var layer := ""
	if LAYER_WORDS.has(_word()):
		layer = LAYER_WORDS[_word()]
		_p += 1
	var kind := _word()
	_p += 1
	var end := _t.size()
	var st: Array = ["create2d", layer, kind]
	# (from is never the last word: a name may be a variable from)
	var from_at := _first_word(["from"], _p, end - 1)
	match kind:
		"sprite":
			# … ["name"] [from icon <icon> | from animation <animation> | from template2D [id] <template>]
			var what := ""
			if from_at >= 0:
				what = _t[from_at + 1][2] if _t[from_at + 1][0] == "w" and from_at + 2 < end else "?"
			var nm = _made_name(from_at if from_at >= 0 else end)
			var of = null
			var by_id := false
			if what in ["icon", "animation", "template2d"]:
				_p = from_at + 2
				if what == "template2d" and _peek("id"):
					by_id = true
					_p += 1
				of = _expr_to(end)
			elif what != "":
				# (told when it runs, after the name is worked out)
				what = "?"
			st += [nm, what, of, by_id]
		"template2d":
			# … ["name"] from sprite …
			if from_at < 0:
				return _usage("Use create template2D [name] from sprite …", "create template2D [name] from sprite … の形で書いてください")
			var nm = _made_name(from_at)
			var name_fail := _fail
			_p = from_at + 1
			var src := _sprite_to(end)
			_fail = name_fail
			st += [nm, src]
		"picturelayer2d":
			# … ["name"] [from [picture | icon] <picture>]
			var nm = _made_name(from_at if from_at >= 0 else end)
			var pict = null
			if from_at >= 0:
				_p = from_at + 1
				if _word() in ["picture", "icon"]:
					_p += 1
				if _at_end():
					return _usage("Use create pictureLayer2D [name] from picture <picture>", "create pictureLayer2D [名前] from picture <絵> と書いてください")
				pict = _expr_to(end)
			st += [nm, pict]
		"tileset2d":
			# … ["name"] [from [picture | icon | pict] <picture>] [with size w,h]
			var usage := ["Use create tileset2D [name] from picture <picture> with size w,h", "create tileset2D [名前] from picture <絵> with size 幅,高さ と書く"]
			var with_at := -1
			for k in range(_p, end - 1):
				if _t[k][0] == "w" and _t[k][2] == "with" and _t[k + 1][0] != "s" and _t[k + 1][2] == "size":
					with_at = k
					break
			from_at = _first_word(["from"], _p, with_at if with_at >= 0 else end)
			var nm = _made_name(from_at if from_at >= 0 else (with_at if with_at >= 0 else end))
			var pict = null
			if from_at >= 0:
				var p_end := with_at if with_at >= 0 else end
				_p = from_at + 1
				if _p < p_end and _word() in ["picture", "icon", "pict"]:
					_p += 1
				if _p >= p_end:
					return _usage(usage[0], usage[1])
				pict = _expr_to(p_end)
			var size = null
			if with_at >= 0:
				if with_at + 2 >= end:
					return _usage(usage[0], usage[1])
				size = _made_size(with_at + 2, end)
			st += [nm, pict, size]
		"tilelayer2d":
			# … ["name"] [with tileset2D <tileset>] [size cols,rows]
			var with_at := -1
			var size_at := -1
			for k in range(_p, end):
				if _t[k][0] != "w":
					continue
				if with_at < 0 and _t[k][2] == "with" and k + 1 < end and _t[k + 1][0] != "s" and _t[k + 1][2] == "tileset2d":
					with_at = k
				elif _t[k][2] == "size":
					size_at = k
			var nm = _made_name(with_at if with_at >= 0 else (size_at if size_at >= 0 else end))
			var ts = null
			if with_at >= 0:
				_p = with_at + 1
				ts = _object_to(size_at if size_at > with_at else end)
			var size = null if size_at < 0 else _made_size(size_at + 1, end)
			st += [nm, ts, size]
	if _fail != "":
		return ["bad", _fail]
	_p = end
	return st


## create sprite, template2D, tileset2D, tileLayer2D, pictureLayer2D's run: the values in the order HyperZebra works them out;
## it the new one (no message goes to it)
func _create2d_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var game: HZGame = hz.game
	var kind: String = st[2]
	var nm: String = "" if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
	if m.stopped:
		return
	# (without a card or bkgnd word: where the parts are made now, the background while editBkgnd is true)
	var in_bg: bool = st[1] == "background" or (st[1] == "" and hz.truth(m, hz.props.get("editbkgnd", false)))
	var owner: Node = hz.background_of() if in_bg else hz.this_card
	var made: Variant = null
	match kind:
		"sprite":
			if owner == null:
				hz._error(m, hz._t("Cannot create a sprite here", "ここにはスプライトを作れません"))
				return
			if st[4] == "?":
				hz._error(m, hz._t("Use create sprite [name] from icon <icon> or from animation <animation>",
					"create sprite [name] from icon <icon> / from animation <animation> の形で書いてください"))
				return
			var what: String = "" if st[5] == null else hz.str_of(await _eval(ctx, st[5]))
			if m.stopped:
				return
			var tid := 0
			if st[4] == "template2d":
				var ref := ("id " if st[6] else "") + what
				tid = game.template_id_of(ref)
				if tid == 0:
					hz._error(m, hz._t("No such template2D: %s", "その template2D はありません: %s") % ref)
					return
			var sp := game.create_sprite(owner, nm, tid)
			if st[4] in ["icon", "animation"]:
				sp.set_property(st[4], what)
			ctx.L["it"] = "sprite id " + str(sp.hz_id)
		"template2d":
			var src = null if st[4].is_empty() else await hz.tweens.object_of(ctx, st[4])
			if m.stopped:
				return
			if not (src is HZSprite):
				hz._error(m, hz._t("Use create template2D [name] from sprite …", "create template2D [name] from sprite … の形で書いてください"))
				return
			made = game.make_template2d(nm, src)
			if made is HZTemplate:
				ctx.L["it"] = "template2D id " + str(made.hz_id)
		"picturelayer2d":
			var pict: String = "" if st[4] == null else hz.str_of(await _eval(ctx, st[4]))
			if m.stopped:
				return
			if owner == null:
				hz._error(m, hz._t("Cannot create a pictureLayer2D here", "ここには pictureLayer2D を作れません"))
				return
			made = game.create_picture_layer(owner, nm, pict)
			ctx.L["it"] = ("bkgnd" if in_bg else "card") + " pictureLayer2D id " + str(made.hz_id)
		"tileset2d":
			var pict: String = "" if st[4] == null else hz.str_of(await _eval(ctx, st[4]))
			var size = [16, 16] if st[5] == null else await _made_numbers(ctx, st[5])
			if m.stopped:
				return
			made = game.create_tileset(nm, pict, size[0], size[1])
			if made is HZTileset:
				ctx.L["it"] = "tileset2D id " + str(made.id)
		"tilelayer2d":
			var ts = null
			if st[4] != null:
				ts = null if st[4].is_empty() else await object(ctx, st[4], false)
				if m.stopped:
					return
				if not (ts is HZTileset):
					hz._error(m, hz._t("No such tileset2D", "その tileset2D はない"))
					return
			elif not game.tilesets().is_empty():
				# (none named: the stack's first)
				ts = game.tilesets()[0]
			var size = [0, 0] if st[5] == null else await _made_numbers(ctx, st[5])
			if m.stopped:
				return
			if owner == null:
				hz._error(m, hz._t("Cannot create a tileLayer2D here", "ここには tileLayer2D を作れない"))
				return
			made = game.create_tile_layer(owner, nm, 0 if ts == null else ts.id, size[0], size[1])
			if made is HZTileLayer:
				ctx.L["it"] = ("bkgnd" if in_bg else "card") + " tileLayer2D id " + str(made.hz_id)
	if made is String:
		hz._error(m, made)


## The two whole numbers of with size and size; an error (and null) when they are not
func _made_numbers(ctx: Dictionary, e: Array) -> Variant:
	var m: HZMessage = ctx.m
	var it: PackedStringArray = hz.str_of(await _eval(ctx, e)).split(",")
	if m.stopped:
		return null
	if it.size() != 2:
		hz._error(m, hz._t("%s requires %s numbers", "%sには%sつの数値が必要です") % ["size", "2"])
		return null
	var out := []
	for t in it:
		var n = HZTileset.integer(t)
		if n == null:
			hz._error(m, hz._t("%s requires a number", "%sには数値が必要です") % "size")
			return null
		out.append(n)
	return out


## create button / field's run (TTalk's create button): a standard button 128 by 32 named New Button, or a rectangle field
## 128 by 128 with no name, in the middle of the card, its id one more than the layer's last; it is the new part, which gets
## newButton / newField
func _create_part(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var button: bool = st[2] == "button"
	var nm := ""
	if st[3] != null:
		nm = hz.str_of(await _eval(ctx, st[3]))
		if m.stopped:
			return
	elif button:
		nm = hz._t("New Button", "新規ボタン")
	var holder: Node = hz.background_of() if st[1] else hz.this_card
	if holder == null:
		hz._error(m, hz._t("Cannot create a part here", "ここには部品を作れません"))
		return
	var p: HZPart = hz.new_part(holder, st[2])
	p.hz_name = nm
	if st[2] == "shape":
		# (no message)
		ctx.L["it"] = "shape id " + str(p.hz_id)
		return
	ctx.L["it"] = ("bkgnd " if st[1] else "card ") + st[2] + " id " + str(p.hz_id)
	await hz._system(p, &"newButton" if button else &"newField", [])


## spawn emitter3D's run: the name, the preset, the place, the node it goes on, as HyperZebra evaluates them; it is the new
## one, not kept, which gets spawned
func _spawn_emitter3d(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var usage := "Use spawn emitter3D [name] from preset <preset> [at x,y,z | on <node>]"
	var nm: String = "" if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
	if m.stopped:
		return
	var preset_name: String = "" if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
	if m.stopped:
		return
	var at = null if st[4] == null else hz.str_of(await _eval(ctx, st[4]))
	if m.stopped:
		return
	var on = null
	if not (st[5] as Array).is_empty():
		on = await _node3d_of(ctx, st[5])
		if m.stopped:
			return
		if not (on is HZNode3D):
			hz._error(m, usage)
			return
	var cd: HZCard = hz.this_card
	if cd == null:
		hz._error(m, hz._t("Cannot create an emitter3D here", "ここには emitter3D を作れません"))
		return
	var game: HZGame = hz.game
	game.follow(cd)
	if game.spawned_now().size() >= game.spawn_limit():
		hz._error(m, hz._t("Too many things spawned (%d)", "生成物が多すぎます（%d）") % game.spawn_limit())
		return
	var w: HZWorld3D = on.world() if on != null else HZWorld3D.of(cd, true)
	var n := w.add_node(HZNode3D.EMITTER, nm)
	n.spawned = true
	var e := ""
	if not preset_name.strip_edges().is_empty():
		e = n.particles().apply_preset(preset_name)
	if e == "" and on != null:
		w.set_parent_node(n, on)
		n.hz_position = Vector3.ZERO
		n.hz_rotation = Quaternion.IDENTITY
		n._place()
		n.changed()
	if e == "" and at != null:
		var r = n.set_property("position", at)
		e = r if r is String else ""
	if e != "":
		w.remove_node(n)
		hz._error(m, e)
		return
	game.note_spawned(n)
	ctx.L["it"] = "emitter3D id " + str(n.hz_id)
	await hz._system(n, &"spawned", [])


## spawn emitter2D [name] [from [preset] <p>] [at x,y] [in background] (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2): the
## name, the preset, then the place, as HyperZebra evaluates them; it is the new one
func _spawn_emitter(ctx: Dictionary, st: Array, nm: String) -> void:
	var m: HZMessage = ctx.m
	var usage: String = hz._t("Use spawn emitter2D [name] from preset <preset> [at x,y]", "spawn emitter2D [名前] from preset <見本> [at x,y] と書いてください")
	var preset_name := ""
	if st[3] != "":
		preset_name = hz.str_of(await _eval(ctx, st[4]))
	if m.stopped:
		return
	var at = null
	if st[6] != null:
		var xy: PackedStringArray = hz.str_of(await _eval(ctx, st[6])).split(",")
		if m.stopped:
			return
		if xy.size() < 2 or not xy[0].strip_edges().is_valid_float() or not xy[1].strip_edges().is_valid_float():
			hz._error(m, usage)
			return
		at = [xy[0].strip_edges().to_float(), xy[1].strip_edges().to_float()]
	var cd: HZCard = hz.this_card
	if cd == null:
		hz._error(m, hz._t("Cannot create an emitter2D here", "ここには emitter2D を作れません"))
		return
	var owner: Node = hz.background_of() if st[7] and hz.background_of() != null else cd
	var made = hz.game.spawn_emitter(owner, nm, preset_name, at)
	if made is String:
		hz._error(m, made)
		return
	ctx.L["it"] = ("card" if owner == cd else "bkgnd") + " emitter2D id " + str(made.hz_id)


## shake camera|card [strength] [for t seconds|ticks|milliseconds] [with|and frequency f] [with|and rotation r] (§5.2)
func _shake() -> Array:
	var usage := "Use shake camera|card [strength] [for <time> seconds] [with frequency <f>] [and rotation <degrees>]"
	var w := _word()
	if not (w in ["camera", "card", "cd"]) or _t[_p][0] != "w":
		return _bad(usage)
	_p += 1
	var strength = null
	if not _at_end() and not _peek("for") and not ((_peek("with") or _peek("and")) and _word(1) in ["frequency", "rotation"]):
		strength = _expr_until(["for", "with", "and"])
	var secs = null
	var div := 1.0
	var freq = null
	var rot = null
	while not _at_end() and _fail == "":
		if _peek("for"):
			_p += 1
			secs = _expr_until(["seconds", "second", "secs", "sec", "ticks", "tick", "milliseconds", "millisecond", "ms", "with", "and"])
			var u := _word()
			if u in ["seconds", "second", "secs", "sec"]:
				_p += 1
			elif u in ["ticks", "tick"]:
				_p += 1
				div = 60.0
			elif u in ["milliseconds", "millisecond", "ms"]:
				_p += 1
				div = 1000.0
		elif (_peek("with") or _peek("and")) and _word(1) == "frequency":
			_p += 2
			freq = _expr_until(["with", "and", "for"])
		elif (_peek("with") or _peek("and")) and _word(1) == "rotation":
			_p += 2
			rot = _expr_until(["with", "and", "for"])
		else:
			return _bad(usage)
	return ["shake", w != "camera", strength, secs, div, freq, rot]


## The words of a time's unit and how many seconds one is; 0: none of them
static func _tween_unit(tok: Array) -> float:
	if tok[0] != "w":
		return 0.0
	if tok[2] in ["seconds", "second", "secs", "sec"]:
		return 1.0
	if tok[2] in ["ticks", "tick"]:
		return 1 / 60.0
	return 0.001 if tok[2] in ["milliseconds", "millisecond", "millisecs", "millisec", "ms"] else 0.0


## tween the <property> of <object> [from <value>] to|by <value> in <time> seconds … [with easing …] [after …] [looping …]
## [back and forth] [as <name>], tween <name> from <value> to|by <value> in <time> seconds … (TweenWords.tween): the "in" of
## the time is the last one with a unit after its value before the options. [] when the line is a handler's of that name.
func _tween() -> Array:
	var n := _t.size()
	var first := _p
	var property := _peek("the")
	var usage: String = hz._t("Use tween the <property> of <object> to <value> in <time> seconds",
		"tween the <性質> of <物> to <値> in <時間> seconds と書いてください") if property \
		else hz._t("Use tween <name> from <value> to <value> in <time> seconds", "tween <名前> from <値> to <値> in <時間> seconds と書いてください")
	var no_unit: String = hz._t("tween needs a unit for its time: in 0.5 seconds, in 30 ticks", "tween の時間には単位が要ります: in 0.5 seconds、in 30 ticks")
	# (the parentheses open before each word: a word in them is an expression's)
	var depth := PackedInt32Array()
	var open := 0
	for k in n:
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in [")", "]", "}"]:
			open -= 1
		depth.append(open)
		if tk[0] == "o" and tk[1] in ["(", "[", "{"]:
			open += 1
	var at := func(k: int) -> String: return _t[k][2] if k >= 0 and k < n and _t[k][0] == "w" else ""
	if not property:
		# (tween "x", 1, 2: a handler of the stack's own by that name)
		var own := true
		var begun := false
		for k in range(first + 1, n):
			if depth[k] != 0:
				continue
			if _t[k][0] == "o" and _t[k][1] == "," and not begun:
				break
			if at.call(k) in ["from", "to", "by"]:
				begun = true
			elif begun and at.call(k) == "in":
				own = false
				break
		if own:
			return []
	var option := func(k: int) -> bool:
		if depth[k] != 0:
			return false
		match at.call(k):
			"with":
				return at.call(k + 1) == "easing"
			"back":
				return at.call(k + 1) == "and" and at.call(k + 2) == "forth"
			"after", "looping", "as":
				return true
		return false
	var next_option := func(k: int) -> int:
		while k < n and not option.call(k):
			k += 1
		return k
	var in_at := -1
	var options := n
	var any_in := false
	for k in range(n - 2, first, -1):
		if depth[k] != 0 or at.call(k) != "in":
			continue
		any_in = true
		var o: int = next_option.call(k + 1)
		if o - 1 > k + 1 and _tween_unit(_t[o - 1]) > 0:
			in_at = k
			options = o
			break
	if in_at < 0:
		return _bad_tween(no_unit if any_in else usage)
	var from := -1
	var to := -1
	for k in range(first + (3 if property else 1), in_at):
		if depth[k] != 0:
			continue
		var w: String = at.call(k)
		if w == "from" and from < 0 and to < 0:
			from = k
		elif to < 0 and (w == "by" or w == "to" and not _chunk_range_to(k)):
			to = k
	var head := from if from >= 0 else to
	if to < 0 or to + 1 >= in_at or from >= 0 and from + 1 >= to or not property and from < 0:
		return _bad_tween(usage)
	var st := {"property": null, "object": null, "name": null, "from": null, "to": null, "by": at.call(to) == "by", "secs": null,
		"unit": _tween_unit(_t[options - 1]), "back": false, "options": [], "usage": usage}
	var piece := func(a: int, b: int) -> Array:
		_p = a
		return _expr_to(b) if b > a else _bad(usage)
	if property:
		if at.call(first + 2) != "of" or head < first + 4:
			return _bad_tween(usage)
		st.property = _t[first + 1][1]
		_p = first + 3
		var save := _p
		var spec := _object_to(head)
		if spec.is_empty():
			_fail = ""
			st.object = ["value", piece.call(save, head)]
		else:
			st.object = ["obj", spec]
	else:
		st.name = piece.call(first, head)
	if from >= 0:
		st.from = _tween_list(from + 1, to)
	st.to = _tween_list(to + 1, in_at)
	st.secs = piece.call(in_at + 1, options - 1)
	var k := options
	while k < n and _fail == "":
		var end: int = next_option.call(k + 1)
		match at.call(k):
			"with":
				st.options.append(["with", piece.call(k + 2, end)])
			"after":
				var u := _tween_unit(_t[end - 1])
				if u == 0 or end - 1 < k + 2:
					return _bad_tween(no_unit)
				st.options.append(["after", piece.call(k + 1, end - 1), u])
			"looping":
				if end == k + 1:
					st.options.append(["looping", null])
				elif not at.call(end - 1) in ["times", "time"] or end - 1 < k + 2:
					return _bad_tween(usage)
				else:
					st.options.append(["looping", piece.call(k + 1, end - 1)])
			"back":
				if end != k + 3:
					return _bad_tween(usage)
				st.back = true
			"as":
				if end < k + 2 or not property:
					return _bad_tween(usage)
				st.options.append(["as", piece.call(k + 1, end)])
			_:
				return _bad_tween(usage) # (a word after the time that is no option)
		k = end
	if _fail != "":
		return ["bad", _fail]
	_p = n
	return ["tween", st]


## A tween whose form is wrong: the script's error when it runs, as HyperZebra's (not "Not in Godot yet")
## start dialogue name [with value, value …] [in panel name | in field …], advance dialogue [with choice …], stop dialogue
## (DIALOGUE-SPEC-ja.md §3.3): ["dialogue", what, name or choice, values, panel, field]
func _dialogue(what: String) -> Array:
	var usage: String = hz._t("Use start dialogue \"name\" [with <values>] [in panel \"name\"]",
		"start dialogue \"名前\" [with <値>] [in panel \"名前\"] と書いてください")
	_p += 1
	var end := _t.size()
	if what == "stop":
		_p = end
		return ["dialogue", what]
	if what == "advance":
		if _p == end:
			return ["dialogue", what, null]
		if not (_peek("with") and _word(1) == "choice" and _p + 2 < end):
			var say: String = hz._t("Use advance dialogue, or advance dialogue with choice <number or text>",
				"advance dialogue か advance dialogue with choice <番号か文> と書いてください")
			_p = end
			return ["usage", say, say]
		_p += 2
		return ["dialogue", what, _expr_to(end)]
	var part := func(k: int) -> bool: return _word(k - _p) in ["field", "fld"]
	var with := -1
	var at := -1
	var depth := 0
	for k in range(_p, end):
		if _t[k][0] == "o" and _t[k][1] in ["(", "["]:
			depth += 1
		elif _t[k][0] == "o" and _t[k][1] in [")", "]"]:
			depth -= 1
		elif depth == 0 and _t[k][0] == "w" and at < 0:
			if _t[k][2] == "with" and with < 0:
				with = k
			elif _t[k][2] == "in" and k + 2 < end and (_word(k + 1 - _p) == "panel" or part.call(k + 1) or LAYER_WORDS.has(_word(k + 1 - _p)) and part.call(k + 2)):
				at = k
	var to := at if at >= 0 else end
	var name_to := with if with >= 0 else to
	if name_to <= _p or with >= 0 and with + 1 >= to:
		_p = end
		return ["usage", usage, usage]
	var named := _expr_to(name_to)
	var values: Array = []
	if with >= 0:
		values = _items_to(with + 1, to)
	var panel = null
	var field = null
	if at >= 0 and _fail == "":
		_p = at + 1
		if _peek("panel"):
			_p += 1
			panel = _expr_to(end)
		else:
			field = _object_to(end)
			if field.is_empty():
				_fail = usage
	_p = end
	if _fail != "":
		return ["bad", _fail]
	return ["dialogue", what, named, values, panel, field]


func _bad_tween(why: String) -> Array:
	_fail = ""
	_p = _t.size()
	return ["usage", why, why]


## A value with commas of its own (320,200 or x + 1, y): its items worked out one by one
func _tween_list(from: int, end: int) -> Array:
	var items := _items_to(from, end)
	if _fail != "":
		return []
	return items[0] if items.size() == 1 else ["list", items]


## Whether the "to" at k is a chunk's (char 1 to 3 of x, cells c1,r1 to c2,r2; TTalk.chunkRangeTo)
func _chunk_range_to(at: int) -> bool:
	var depth := 0
	for j in range(at - 1, 0, -1):
		var tk: Array = _t[j]
		if tk[0] == "o" and tk[1] in [")", "]"]:
			depth += 1
		elif tk[0] == "o" and tk[1] in ["(", "["]:
			depth -= 1
		elif depth == 0 and tk[0] == "w" and tk[2] in ["of", "in", "to"]:
			break
		elif depth == 0 and tk[0] == "w" and tk[2] == "cells":
			return true
	for j in range(at - 1, maxi(0, at - 5), -1):
		if _t[j][0] != "w":
			continue
		if _t[j][2] in ["of", "in"]:
			return false
		if _t[j][2] in ["char", "character", "word", "item", "line", "cell", "column"]:
			return j < at - 1 and at + 1 < _t.size()
	return false


## stop tween <name> [at end], stop tweens [of <object>] [at end] (TweenWords.stop)
func _stop_tween() -> Array:
	var usage: String = hz._t("Use stop tween <name>, stop tweens of <object> or stop tweens",
		"stop tween <名前>、stop tweens of <物>、stop tweens のどれかで書いてください")
	var one := _word() == "tween"
	_p += 1
	var end := _t.size()
	var at_end: bool = end - _p >= 2 and _t[end - 1][0] == "w" and _t[end - 1][2] == "end" and _t[end - 2][0] == "w" and _t[end - 2][2] == "at"
	if at_end:
		end -= 2
	var name = null
	var obj = null
	if one:
		if _p >= end:
			return _bad_tween(usage)
		name = _expr_to(end)
	elif _p < end:
		if not _peek("of") or _p + 1 >= end:
			return _bad_tween(usage)
		_p += 1
		var save := _p
		var spec := _object_to(end)
		if spec.is_empty():
			_fail = ""
			_p = save
			obj = ["value", _expr_to(end)]
		else:
			obj = ["obj", spec]
	if _fail != "":
		return ["bad", _fail]
	_p = _t.size()
	return ["stoptween", name, obj, at_end]


## The words up to end as an object: ["obj", its spec], or ["value", an expression that names one]; [] none
func _sprite_to(end: int) -> Array:
	if end <= _p:
		return []
	var save := _p
	var spec := _object_to(end)
	if not spec.is_empty():
		return ["obj", spec]
	_fail = ""
	_p = save
	var e := _expr_to(end)
	if _fail != "":
		_fail = ""
		return []
	return ["value", e]


## walk2D <sprite> to <x,y, cell c,r [of tileLayer2D …] or a sprite> [within d] [at speed s] (Walk2DWords.walk)
func _walk2d() -> Array:
	var usage: String = hz._t("Use walk2D <sprite> to <x,y, cell c,r or a sprite> [within d] [at speed s]",
		"walk2D <スプライト> to <x,y か cell 列,行 かスプライト> [within 距離] [at speed 速さ] と書いてください")
	var n := _t.size()
	var first := _p
	var depth := PackedInt32Array()
	var open := 0
	for k in n:
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in [")", "]", "}"]:
			open -= 1
		depth.append(open)
		if tk[0] == "o" and tk[1] in ["(", "[", "{"]:
			open += 1
	var at := func(k: int) -> String: return _t[k][2] if k >= 0 and k < n and _t[k][0] == "w" else ""
	var to := -1
	var within := -1
	var speed := -1
	for k in range(first + 1, n):
		if depth[k] != 0:
			continue
		var w: String = at.call(k)
		if to < 0:
			if w == "to" and not _chunk_range_to(k):
				to = k
		elif k == to + 1:
			continue
		elif within < 0 and w == "within":
			within = k
		elif speed < 0 and w == "at" and at.call(k + 1) == "speed":
			speed = k
	# (end: the first word after where to)
	var end := mini(n if within < 0 else within, n if speed < 0 else speed)
	if to < 0 or end <= to + 1 or within == n - 1 or speed >= n - 2:
		return _bad_tween(usage)
	_p = first
	var st := {"who": _sprite_to(to), "kind": "point", "point": null, "cell": null, "layer": null, "to": null, "within": null, "speed": null,
		"usage": usage}
	var cards := ["card", "cd", "background", "bkgnd", "bg"]
	var word: String = at.call(to + 1)
	if word == "cell" and end > to + 2:
		st.kind = "cell"
		var of := -1
		for k in range(to + 3, end - 1):
			if depth[k] == 0 and at.call(k) == "of" and at.call(k + 2 if at.call(k + 1) in cards else k + 1) == "tilelayer2d":
				of = k
		if of > 0:
			_p = of + 1
			st.layer = _sprite_to(end)
		st.cell = _tween_list(to + 2, of if of > 0 else end)
	elif word == "sprite" or word == "me" or word in cards and at.call(to + 2) == "sprite":
		st.kind = "sprite"
		_p = to + 1
		st.to = _sprite_to(end)
	else:
		st.point = _tween_list(to + 1, end)
	if _fail == "" and within > 0:
		_p = within + 1
		st.within = _expr_to(speed if speed > within else n)
	if _fail == "" and speed > 0:
		_p = speed + 2
		st.speed = _expr_to(within if within > speed else n)
	if _fail != "":
		return ["bad", _fail]
	_p = n
	return ["walk2d", st]


## open file <name> [for [binary|text] read|write|update|append] (HyperZebra's: LiveCode's modes; with none, HyperCard's)
func _open_file() -> Array:
	_p += 1
	var end := _t.size()
	var mode := ""
	var binary := false
	if end - _p >= 2 and _t[end - 1][0] == "w" and _t[end - 1][2] in ["read", "write", "update", "append"]:
		var f := end - 2
		if _t[f][0] == "w" and _t[f][2] in ["binary", "text"]:
			binary = _t[f][2] == "binary"
			f -= 1
		if f > _p and _t[f][0] == "w" and _t[f][2] == "for":
			mode = _t[end - 1][2]
			end = f
		else:
			binary = false
	if end <= _p:
		return _bad("Cannot understand open file")
	var name := _expr_to(end)
	_p = _t.size()
	return ["openfile", name, mode, binary]


## read from file <name> [at <pos>] until <char>|eof|end | for <n> [bytes|chars|characters]
func _read_file() -> Array:
	_p += 2
	var at_k := -1
	var until_k := -1
	var for_k := -1
	for k in range(_p, _t.size()):
		if _t[k][0] != "w":
			continue
		var w: String = _t[k][2]
		if at_k < 0 and until_k < 0 and for_k < 0 and w == "at":
			at_k = k
		elif until_k < 0 and for_k < 0 and w == "until":
			until_k = k
		elif until_k < 0 and for_k < 0 and w == "for":
			for_k = k
	if until_k < 0 and for_k < 0:
		return _bad("read requires until or for")
	var name_end: int = at_k if at_k >= 0 else (until_k if until_k >= 0 else for_k)
	if name_end <= _p:
		return _bad("Missing filename in read from file")
	var name := _expr_to(name_end)
	var at = null
	if at_k >= 0:
		_p = at_k + 1
		at = _expr_to(until_k if until_k >= 0 else for_k)
	var until = null
	var count = null
	if until_k >= 0:
		_p = until_k + 1
		# (until eof, until end: the words; until return, until "," : values)
		if _p + 1 == _t.size() and _t[_p][0] == "w" and _t[_p][2] in ["eof", "end"]:
			until = ["lit", "eof"]
			_p += 1
		else:
			until = _expr_to(_t.size())
	else:
		var last := _t.size()
		if last - 1 > for_k + 1 and _t[last - 1][0] == "w" and _t[last - 1][2] in ["bytes", "byte", "chars", "char", "characters", "character"]:
			last -= 1
		_p = for_k + 1
		count = _expr_to(last)
	_p = _t.size()
	return ["readfile", name, at, until, count]


## write <text> to file <name> [at eof|end|<pos>]
func _write_file() -> Array:
	var to_k := -1
	for k in range(_p, _t.size() - 1):
		if _t[k][0] == "w" and _t[k][2] == "to" and _t[k + 1][0] == "w" and _t[k + 1][2] == "file":
			to_k = k
	if to_k < _p + 1:
		return _bad("write requires to file")
	var text := _expr_to(to_k)
	_p = to_k + 2
	var at_k := -1
	for k in range(_p + 1, _t.size()):
		if _t[k][0] == "w" and _t[k][2] == "at":
			at_k = k
			break
	var name := _expr_to(at_k if at_k >= 0 else _t.size())
	var at = null
	if at_k >= 0:
		_p = at_k + 1
		if _p + 1 == _t.size() and _t[_p][0] == "w" and _t[_p][2] in ["eof", "end"]:
			at = ["lit", "eof"]
		else:
			at = _expr_to(_t.size())
	_p = _t.size()
	return ["writefile", text, name, at]


## play <sound> [tempo <n>] [<notes>] (HyperZebra's TTalk play): commas between the parts are separators, the notes
## are a value when they read as one, else the words as written (play "boing"ab3 abe4, play "harpsichord" tempo 600 72 w);
## c-1, a note with a negative octave, keeps the octave it had (HyperCard J-2.3 plays it)
func _play() -> Array:
	var sound: Array
	if _t[_p][0] == "s" and (_p + 1 >= _t.size() or _t[_p + 1][0] != "o" or _t[_p + 1][1] == ","):
		sound = ["lit", _t[_p][1]]
		_p += 1
	else:
		var at := _p
		sound = _expr_until(["tempo"])
		if _fail != "":
			# (play theSound c d e: the sound, then the notes)
			_fail = ""
			_p = at
			sound = _unary()
			if _fail != "":
				return ["bad", _fail]
	var notes = null
	var tempo = null
	while not _at_end():
		if _is_op(","):
			_p += 1
			continue
		if _peek("tempo") and tempo == null:
			_p += 1
			if _at_end():
				return _bad("a tempo is missing")
			tempo = _expr()
			if _fail != "":
				return ["bad", _fail]
			continue
		var save := _p
		var e := _expr_until(["tempo"])
		if _fail == "":
			notes = e
			continue
		_fail = ""
		_p = save
		var words: Array = []
		while not _at_end() and not (_peek("tempo") and tempo == null) and not _is_op(","):
			var t: Array = _t[_p]
			if t[0] == "o" and t[1] == "-" and not words.is_empty() and _p + 1 < _t.size() and _t[_p + 1][0] == "n" \
					and RegEx.create_from_string("^(?i)[a-g][#b]?[whqestx]?$").search(str(words[-1])) != null:
				_p += 2
				continue
			words.append(t[1])
			_p += 1
		notes = ["lit", " ".join(PackedStringArray(words))]
	return ["play", sound, notes, tempo]


## play <sound> looping, play stop looping (TTalk's play: "looping" the line's last word, the sound all between): ["playloop",
## the sound (null: stop), the line as it is read where a variable is named looping, its text], which of the two is known
## when it runs
func _play_looping() -> Array:
	var first := _p
	var end := _t.size() - 1
	if _peek("stop"):
		_p = _t.size()
		return ["playloop", null, ["playstop"], _src] if end == first + 1 else ["playstop"]
	var sound := _expr_to(end)
	if _fail != "":
		sound = ["bad", _fail]
		_fail = ""
	_p = first
	var plain := _play()
	if _fail != "":
		plain = ["bad", _fail]
		_fail = ""
	_p = _t.size()
	return ["playloop", sound, plain, _src]


## select [before|after] text of <field> / a chunk of a field / empty / a part
func _select() -> Array:
	if _peek("empty") or _at_end():
		_p = _t.size()
		return ["select", "", ["empty"]]
	var where := ""
	if _peek("before") or _peek("after"):
		where = _word()
		_p += 1
	if _peek("text") and _peek("of", 1):
		_p += 2
		var spec := _object()
		if spec.is_empty():
			# (select after text of arcFieldData(): the field a value names)
			var at := _p
			var e := _unary()
			if _fail != "" or _p == at:
				return _bad("select text of what")
			return ["select", where, ["textvalue", e]]
		return ["select", where, ["text", spec]]
	if _peek("the") and _peek("text", 1) and _peek("of", 2):
		_p += 3
		var spec := _object()
		if spec.is_empty():
			return _bad("select text of what")
		return ["select", where, ["text", spec]]
	var c := _container()
	if c[0] == "obj":
		return ["select", where, ["text" if where != "" else "part", c[1]]]
	return ["select", where, c]


## find [whole|string|word|words|chars|characters|normal] [international] text [in field] [of marked cards]
func _find_cmd() -> Array:
	var mode: Variant = "normal"
	if _word() in ["whole", "string", "word", "words", "chars", "characters", "normal"]:
		mode = _word()
		mode = {"words": "word", "characters": "chars"}.get(mode, mode)
		_p += 1
	elif _p + 1 < _t.size() and _t[_p][0] == "w" and not (_word() in ["international", "the", "line", "word", "char", "item"]) \
			and _t[_p + 1][0] in ["w", "s"] and _word(1) != "in" and not KEYWORD_CALLS.has(_word()) and not _is_op("(", 1):
		# find theType theText in theField: the kind of search in a variable (HyperZebra; Readymade Fields "HCStylesHC")
		mode = ["var", _word(), _t[_p][1]]
		_p += 1
	var international := false
	if _peek("international"):
		international = true
		_p += 1
	# the text ends at an "in" a field follows, or at "of marked cards" (its own chunks have of and in): the last such "in"
	# whose text before it reads as a value, else the whole line is the text (find line REG in cd fld 1: HyperZebra reads the
	# chunk's "in" as "of" there)
	var start := _p
	var stop := _t.size()
	var depth := 0
	var cuts: Array = []
	for k in range(_p, _t.size()):
		var t: Array = _t[k]
		if t[0] == "o" and t[1] == "(":
			depth += 1
		elif t[0] == "o" and t[1] == ")":
			depth -= 1
		elif depth == 0 and t[0] == "w" and k + 1 < _t.size() and _t[k + 1][0] == "w":
			if t[2] == "of" and _t[k + 1][2] == "marked":
				stop = k
				break
			if t[2] == "in" and (_t[k + 1][2] in FIELD_START or k + 2 == _t.size()):
				# (find "x" in fname: the last word a variable naming the field)
				cuts.append(k)
	cuts.reverse()
	cuts.append(stop)
	var text: Array = []
	var field = null
	for cut in cuts:
		_p = start
		_fail = ""
		text = _expr_to(cut)
		if _fail != "":
			continue
		field = null
		if _peek("in"):
			_p += 1
			var spec := _object()
			if spec.is_empty() or _fail != "":
				_fail = ""
				if _p + 1 == stop and _t[_p][0] == "w":
					# a variable naming the field (put "card field 2" into fname / find "x" in fname)
					field = ["var", _t[_p][2], _t[_p][1]]
					_p += 1
				else:
					_bad("find in what")
					continue
			else:
				field = spec
		if _p != stop:
			_bad("cannot read " + str(_t[_p][1]) + " here")
			continue
		break
	if _fail != "":
		return ["bad", _fail]
	var marked := false
	if _peek("of") and _peek("marked", 1):
		_p = _t.size()
		marked = true
	return ["find", mode, international, text, field, marked]


## sort [lines|items|words|chars of] container / sort [marked] cards [of bg] — [ascending|descending] [text|numeric|
## international|dateTime] [by expression]
func _sort() -> Array:
	var cards := false
	var kind := "line"
	var target = null
	var marked := false
	var of_bg = null
	if _peek("marked") and (_peek("cards", 1) or _peek("cds", 1)):
		marked = true
		_p += 1
	if _peek("cards") or _peek("cds") or ((_peek("this") or _peek("the")) and _peek("stack", 1)):
		cards = true
		_p += 1
		if _peek("stack"):
			_p += 1
		if _peek("of") or _peek("in"):
			_p += 1
			if _peek("this") and _peek("stack", 1):
				_p += 2
			else:
				var spec := _object()
				if not spec.is_empty() and spec.type == "background":
					of_bg = spec
	elif _word() in ["ascending", "descending", "text", "numeric", "international", "datetime", "by"]:
		# sort [ascending|descending] [text|numeric…] by …: the cards of the stack
		cards = true
	else:
		if _peek("the"):
			_p += 1
		var k := HZChunks.kind_of(_word())
		if k != &"" and (_peek("of", 1) or _peek("in", 1)):
			kind = str(k)
			_p += 2
		target = _container_until(["ascending", "descending", "text", "numeric", "international", "datetime", "by"])
	var order := "ascending"
	var how := "text"
	var by = null
	while not _at_end():
		var w := _word()
		if w == "ascending" or w == "descending":
			order = w
			_p += 1
		elif w in ["text", "numeric", "international", "datetime"]:
			how = w
			_p += 1
		elif w == "by":
			_p += 1
			by = _expr()
		else:
			return _bad("cannot read the sort from " + str(_t[_p][1]))
	return ["sort", cards, kind, target, order, how, by, marked, of_bg]


## mark|unmark card … / all cards / cards where …  / cards by finding …
func _mark(on: bool) -> Array:
	if _peek("all") and (_peek("cards", 1) or _peek("cds", 1)):
		_p += 2
		return ["mark", on, "all", null]
	if (_peek("cards") or _peek("cds")) and _peek("where", 1):
		_p += 2
		return ["mark", on, "where", _expr()]
	if (_peek("cards") or _peek("cds")) and _peek("by", 1) and _peek("finding", 2):
		# mark cards by finding [mode] [international] <text> [in <field>]: read as find reads it
		_p += 3
		var f := _find_cmd()
		if f[0] == "bad":
			return f
		return ["mark", on, "finding", f]
	# (mark card k & 1: the card's name joined of values)
	_owner_key = true
	var spec := _object()
	_owner_key = false
	if spec.is_empty():
		return _bad("mark what")
	return ["mark", on, "one", spec]


const DATE_FORMAT_WORDS := ["seconds", "secs", "dateitems", "short", "long", "abbr", "abbrev", "abbreviated", "date",
	"time", "english", "system"]


## convert <container or value> [from format [and format]] to format [and format]: the "to" that a format follows (not a
## chunk range's: convert char 1 to 8 of v to dateItems)
func _convert() -> Array:
	var start := _p
	var to := -1
	var from := -1
	for k in range(_p, _t.size()):
		var t: Array = _t[k]
		if t[0] == "s" or k + 1 >= _t.size() or _t[k + 1][0] == "s":
			continue
		if t[2] in ["to", "from"] and _t[k + 1][2] in DATE_FORMAT_WORDS:
			if t[2] == "from" and from < 0:
				from = k
			elif t[2] == "to":
				to = k
				break
	if to < 0:
		# convert d to f, convert d to (f): a format that is no date word is no conversion; nothing changes, the result
		# is empty and there is no error (HyperCard J-2.3, probe H Expr ConvertVarFmt)
		for k in range(_p, _t.size()):
			if _t[k][0] == "w" and _t[k][2] == "to" and k > start and k + 1 < _t.size():
				_p = _t.size()
				return ["convertnone"]
		return _bad("Missing to in convert")
	var end := from if from >= 0 else to
	if end <= start:
		return _bad("Missing value to convert")
	var formats: Array = []
	var cur: Array = []
	for k in range(to + 1, _t.size()):
		var w: String = str(_t[k][1])
		if _t[k][0] != "s" and _t[k][2] == "and":
			formats.append(" ".join(PackedStringArray(cur)))
			cur = []
		else:
			cur.append(w)
	formats.append(" ".join(PackedStringArray(cur)))
	for f in formats:
		if not HZDates.is_format(f):
			return _bad("Cannot understand conversion in convert to: " + f)
	# the value goes back where it came from when that is a container, else into it
	var keep := _t
	_t = _t.slice(0, end)
	_p = start
	var fail_was := _fail
	var target: Array = []
	if _t[start][0] != "s" and _t[start][0] != "n":
		var c := _container()
		if _fail == fail_was and _p == end and c[0] in ["var", "it", "chunk", "obj", "msg"]:
			target = c
	_fail = fail_was
	_p = start
	var e := _expr()
	_t = keep
	_p = _t.size()
	return ["convert", e, target, formats]


func _rest_words() -> String:
	var words: Array = []
	while not _at_end():
		words.append(_t[_p][1])
		_p += 1
	return " ".join(PackedStringArray(words))


## The text after "with menuMsg" when it is an unquoted statement of several words (doMenu "Quit HyperCard", go to card 2):
## not a quoted list, an expression with &, or a comma list of messages; null otherwise (HyperZebra's unquotedMenuMessage)
static func unquoted_menu_message(source: String) -> Variant:
	var raw: Variant = _after_menu_messages(source, true)
	if raw == null:
		return null
	var text: String = str(raw).strip_edges()
	if text == "" or not _letter(text[0]) or (not text.contains(" ") and not text.contains("\"")):
		return null
	var first := text.get_slice(" ", 0).get_slice("\"", 0).get_slice("\t", 0).to_lower()
	if first in MENU_MSG_EXPRESSION_STARTS:
		return null
	return text


const MENU_MSG_EXPRESSION_STARTS := ["the", "field", "fld", "fields", "flds", "bg", "bkgnd", "background", "card", "cd", "btn",
	"button", "msg", "message", "line", "lines", "item", "items", "word", "words", "char", "chars", "character", "characters",
	"first", "second", "third", "last", "middle", "any", "url", "me", "target"]


## The text after "with menuMsg(s)/menuMessage(s)" up to a comment; with plain_only, null when it has & , or ( outside quotes
static func _after_menu_messages(source: String, plain_only: bool) -> Variant:
	var re := RegEx.create_from_string("(?i)\\bwith\\s+menu(?:msgs?|messages?)\\s+")
	var found := re.search(source)
	if found == null:
		return null
	var raw := source.substr(found.get_end())
	var quoted := false
	for i in raw.length():
		var c := raw[i]
		if c == "\"":
			quoted = not quoted
		elif not quoted and c == "-" and i + 1 < raw.length() and raw[i + 1] == "-":
			raw = raw.substr(0, i)
			break
		elif plain_only and not quoted and (c == "&" or c == "," or c == "("):
			return null
	return raw


## The menu messages of a list that is no expression, as HyperCard J-2.3 takes them (HyperZebra's put … with menuMsg):
## only bare words and commas → the words; "x "C#",y" → x "c#",y; else the text as written without its first quote
## (with menuMessages "About",,domenu "Open Stack..." gives About", empty, domenu "Open Stack..."); null when none fits
func _menu_messages_as_written(first: int) -> Variant:
	var last := _t.size() - 1
	if first <= last and _unquoted_word_list(first, last):
		var out := ""
		for k in range(first, last + 1):
			var comma: bool = _t[k][0] == "o" and _t[k][1] == ","
			var after_comma: bool = k > first and _t[k - 1][0] == "o" and _t[k - 1][1] == ","
			if out != "" and not comma and not after_comma:
				out += " "
			out += "," if comma else str(_t[k][1])
		return out
	var literal: Variant = _after_menu_messages(_src, false)
	if literal != null:
		literal = str(literal).strip_edges()
		if str(literal).begins_with("\""):
			literal = str(literal).substr(1)
		if literal == "":
			literal = null
	if first > last or _t[first][0] != "s" or _t[last][0] != "s":
		return literal
	var raw := ""
	for k in range(first, last + 1):
		if _t[k][0] == "s":
			raw += str(_t[k][1])
		elif k > first and _t[k - 1][0] == "s" and k < last and _t[k + 1][0] == "s":
			raw += "\"" + str(_t[k][2] if _t[k][2] != "" else _t[k][1]) + "\""
		else:
			return literal
	return raw


## Only bare words, numbers and commas from first to last
func _unquoted_word_list(first: int, last: int) -> bool:
	for k in range(first, last + 1):
		var tok: Array = _t[k]
		if tok[0] == "o" and tok[1] == ",":
			continue
		if tok[0] == "s" and not str(tok[1]).is_valid_float():
			return false
		var w := str(tok[1])
		if w == "" or not (_letter(w[0]) or _digit(w[0]) or w[0] == "-" or w[0] == "_"):
			return false
	return true


## The rest of the line as it was written: words, and texts in their quotes
func _rest_source() -> String:
	var words: Array = []
	while not _at_end():
		words.append("\"" + _t[_p][1] + "\"" if _t[_p][0] == "s" else _t[_p][1])
		_p += 1
	return " ".join(PackedStringArray(words))


## An expression that stops before one of these words (at the top level)
const FIELD_START := ["card", "cd", "bkgnd", "bg", "background", "field", "fld", "me", "the", "target", "first",
	"second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth", "last", "middle", "mid", "any",
	"this", "fields", "flds"]


## An expression of the tokens from _p up to end
func _expr_to(end: int) -> Array:
	var keep := _t
	_t = _t.slice(0, end)
	var e := _expr()
	var stopped_at := _p
	_t = keep
	if stopped_at < end and _fail == "":
		_bad("cannot read " + str(_t[stopped_at][1]) + " here")
	_p = end
	return e


## Values with commas between them up to a stop word (click at 5,5 / drag from a,b to c,d): one value, or ["list", values]
func _list_until(stops: Array) -> Array:
	var end := _p
	var depth := 0
	while end < _t.size():
		var t: Array = _t[end]
		if t[0] == "o" and t[1] == "(":
			depth += 1
		elif t[0] == "o" and t[1] == ")":
			depth -= 1
		elif depth == 0 and t[0] == "w" and t[2] in stops:
			break
		end += 1
	var keep := _t
	_t = _t.slice(0, end)
	var items: Array = [_expr()]
	while _is_op(","):
		_p += 1
		items.append(["lit", ""] if _at_end() or _is_op(",") else _expr())
	var stopped_at := _p
	_t = keep
	if stopped_at < end and _fail == "":
		_bad("cannot read " + str(_t[stopped_at][1]) + " here")
	_p = end
	return items[0] if items.size() == 1 else ["list", items]


func _expr_until(stops: Array) -> Array:
	var end := _p
	var depth := 0
	while end < _t.size():
		var t: Array = _t[end]
		if t[0] == "o" and t[1] == "(":
			depth += 1
		elif t[0] == "o" and t[1] == ")":
			depth -= 1
		elif depth == 0 and t[0] == "w" and t[2] in stops:
			break
		end += 1
	var keep := _t
	_t = _t.slice(0, end)
	var e := _expr()
	var stopped_at := _p
	_t = keep
	if stopped_at < end and _fail == "":
		_bad("cannot read " + str(_t[stopped_at][1]) + " here")
	_p = end
	return e


func _container_until(stops: Array) -> Array:
	var end := _p
	while end < _t.size() and not (_t[end][0] == "w" and _t[end][2] in stops):
		end += 1
	var keep := _t
	_t = _t.slice(0, end)
	var c := _container()
	_t = keep
	_p = end
	return c


## Where a value goes: a variable, it, a chunk of a container, a field or button, the message box, the selection
func _container() -> Array:
	if _at_end():
		return _bad("where to put it")
	if _is_op("("):
		# put … into (v), delete (v), select (v): the container the value names
		_p += 1
		var e := _expr()
		if not _is_op(")"):
			return _bad("\")\" expected")
		_p += 1
		return ["named", e]
	var w := _word()
	if w == "it" and not _is_op("[", 1):
		_p += 1
		return ["it"]
	if w == "msg" or w == "message":
		_p += 1
		if _peek("box") or _peek("window"):
			_p += 1
			return ["msg", true]
		return ["msg"]
	if w == "the" and _peek("selection", 1):
		_p += 2
		return ["selection"]
	# put x into the clipboard: the text on the clipboard (the clipboard alone stays a variable, HyperZebra)
	if w == "the" and _peek("clipboard", 1) and _p + 2 == _t.size():
		_p += 2
		return ["clipboard"]
	# put … into the foundChunk: into the chunk it names (the foundText and the selectedText: the same text)
	if w == "the" and _word(1) in ["foundchunk", "foundtext", "foundline", "selectedchunk", "selectedtext", "selectedline",
			"selectedfield"]:
		var f := _word(1)
		_p += 2
		f = {"foundtext": "foundchunk", "selectedtext": "selectedchunk"}.get(f, f)
		# (the selectedLine of cd fld "Scratch": that field's selection, HyperZebra: probes NAT SelectedLine)
		if f.begins_with("selected") and f != "selectedfield" and _peek("of"):
			_p += 1
			var spec := _object()
			if spec.is_empty():
				return _bad("the " + f + " of what")
			return ["refof", f, spec]
		return ["refof", f]
	if w == "selection":
		_p += 1
		return ["selection"]
	# put x into card field, into background field (no name): the variable "field" (HyperZebra; JHUG ラデアック)
	if w in ["card", "cd", "background", "bkgnd", "bg"] and _word(1) in ["field", "fld", "button", "btn"] and _bare_end(_p + 2) and not _peek("to", 2):
		var bare: Array = _t[_p + 1]
		_p += 2
		return ["var", bare[2], bare[1]]
	# put 2 into card, into cd, into button: a variable by that name (HyperCard J-2.3: probes Aol Var Card, MYS Cd Variable)
	if w in ["stack", "card", "cd", "background", "bkgnd", "bg", "window", "menu", "field", "fld", "button", "btn"] and _bare_end(_p + 1) \
			and not (w in ["field", "fld", "button", "btn"] and _peek("to", 1)):
		_p += 1
		return ["var", w, _t[_p - 1][1]]
	# put 100 into [the] data "score" of panel "Player": one of the panel's named values (TTalk.putIntoPanelData), up to the
	# end of the line
	if w == "data" or w == "the" and _word(1) == "data":
		var pd := _panel_data_at(_p + (1 if w == "the" else 0))
		if not pd.is_empty() and pd.end == _t.size():
			_p = pd.end
			return pd.ref
	# (put 2 into line: the variable named line, HyperZebra: probe Pan Variable Line)
	if HZChunks.kind_of(w) != &"" and _chunk_var_end(_p + 1):
		_p += 1
		return ["var", w, _t[_p - 1][1]]
	if HZChunks.kind_of(w) != &"" or ((ORDINALS.has(w) or w in ["last", "middle", "mid", "any", "the"]) and (HZChunks.kind_of(_word(1)) != &"" or w == "the")):
		if w == "the":
			_p += 1
			w = _word()
		var from: Array
		var to = null
		var kind: StringName
		if ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]:
			from = ["ord", w]
			_p += 1
			kind = HZChunks.kind_of(_word())
			_p += 1
		else:
			kind = HZChunks.kind_of(w)
			_p += 1
			from = _chunk_index()
			if _peek("to") or _peek("thru") or _peek("through"):
				_p += 1
				to = _chunk_index()
		if not (_peek("of") or _peek("in")):
			return _bad("\"of\" expected after the chunk")
		_p += 1
		return ["chunk", str(kind), from, to, _container()]
	# put … into URL "file:…"
	if w == "url" and not _bare_end(_p + 1):
		_p += 1
		return ["url", _unary()]
	var spec := _object()
	if not spec.is_empty():
		return ["obj", spec]
	if _t[_p][0] == "w":
		_p += 1
		var v: Array = ["it"] if w == "it" else ["var", w, _t[_p - 1][1]]
		# v[k1][k2]…: an element (an empty variable becomes a dictionary)
		var keys: Array = []
		while _is_op("["):
			_p += 1
			keys.append(_expr())
			if not _is_op("]"):
				return _bad("] is missing")
			_p += 1
		return ["elemc", v, keys] if not keys.is_empty() else v
	return _bad("cannot put into " + str(_t[_p][1]))


## set … of <this>: an object or a chunk of a field
## The object a value names ("card field 1", "last card field", "card id 3005"), or null
## A list of numbers whose items may be names: each such item is its value ("a,b" is within "r1,r2,r3,r4", max("a,b"):
## HyperCard J-2.3 reads the items as expressions; empty is 0)
func _items_values(ctx: Dictionary, v: Variant) -> Variant:
	if not (v is String):
		return v
	var parts := expression_items(v)
	var changed := false
	var out := PackedStringArray()
	for it in parts:
		var t: String = str(it).strip_edges()
		if hz._is_number(t):
			out.append(t)
			continue
		changed = true
		var val: String = "" if t == "" else hz.str_of(await value_text(ctx.m, t, ctx.L, ctx.g)).strip_edges()
		out.append("0" if val == "" else val)
	return ",".join(out) if changed else v


## The items of a list of expressions: cut at the commas outside quotes and brackets ("max(1,2),5" → max(1,2) and 5)
static func expression_items(text: String) -> Array:
	var out: Array = []
	var cur := ""
	var quoted := false
	var depth := 0
	for ch in text:
		if ch == "\"":
			quoted = not quoted
		elif not quoted and ch == "(":
			depth += 1
		elif not quoted and ch == ")":
			depth -= 1
		if ch == "," and not quoted and depth == 0:
			out.append(cur)
			cur = ""
		else:
			cur += ch
	out.append(cur)
	return out


## How many expressions a text is a list of, -1 when HyperCard J-2.3 would not read it as one (is a point / is a rect:
## nothing is evaluated; "xq,yq", "," and "max(1,2),5" are points, "5a,5", "+5,5", "x y,5" are not; HyperZebra's
## TTalk.isExpressionList)
static func expression_list_count(text: String) -> int:
	if text.strip_edges() == "":
		return -1
	var items := expression_items(text)
	for it in items:
		var t := tokens(str(it))
		if t.is_empty():
			continue
		for k in t.size():
			var tok: Array = t[k]
			# (5a, 1e2: HyperCard's tokenizer takes no such word)
			if tok[0] == "w" and _digit(str(tok[1])[0]):
				return -1
			if k > 0 and _list_value(t[k - 1]) and _list_value(tok):
				return -1
		var first: Array = t[0]
		if first[0] == "o" and not (first[1] in ["-", "("]):
			return -1
		var last: Array = t[t.size() - 1]
		if last[0] == "o" and last[1] != ")":
			return -1
	return items.size()


## A token that is a value of its own in an expression list (two side by side do not compile)
static func _list_value(tok: Array) -> bool:
	if tok[0] == "s" or tok[0] == "n":
		return true
	return tok[0] == "w" and not (tok[2] in ["and", "or", "not", "mod", "div", "is", "contains", "within", "in", "of", "the"])


static var _chunk_descriptor: RegEx = null
static var _sprite_descriptor: RegEx = null


## Is a text a chunk's description ("char 3 to 7 of bkgnd field 2", the clickChunk's value): TTalk.isChunkDescriptor
static func is_chunk_descriptor(text: String) -> bool:
	if _chunk_descriptor == null:
		_chunk_descriptor = RegEx.create_from_string("^(char|character|chars|characters|word|words|item|items|line|lines)\\s+\\S.*\\sof\\s.*$")
	return _chunk_descriptor.search(text.strip_edges().to_lower()) != null


## One line naming a sprite: card sprite id 1000012 of card id 3001 … (spriteHit's other), sprite "Shot" (HyperZebra's
## TTalk.isSpriteDescriptor)
static func is_sprite_descriptor(text: String) -> bool:
	if text.length() > 1000:
		return false
	if _sprite_descriptor == null:
		_sprite_descriptor = RegEx.create_from_string("^((card|cd|background|bkgnd|bg)\\s+)?sprite\\s+\\S[^\\n\\r]*$")
	return _sprite_descriptor.search(text.strip_edges().to_lower()) != null


## Does a text name a chunk or a part (char 2 to 4 of card field 2, card button "OK", the selection)
func names_ref(text: String) -> bool:
	var first: String = text.get_slice(" ", 0).to_lower()
	return HZChunks.kind_of(first) != &"" or PART_WORDS.has(first) or LAYER_WORDS.has(first) or ORDINALS.has(first) \
		or first in ["text", "last", "middle", "mid", "any", "me", "selection"] or (first == "the" and text.length() > 4)


func object_of_value(ctx: Dictionary, v: Variant) -> Variant:
	if v is Object:
		return v
	if v is Dictionary and (v.has("card") or v.has("background") or v.has("part")):
		return v
	var text: String = hz.str_of(v).strip_edges()
	# (a long name may hold a long path: card field "Note" of card "A" of stack "/Volumes/…")
	if text == "" or text.length() > 1000:
		return null
	var e := parse_expression(text)
	if e[0] != "obj":
		return null
	return await object(ctx, e[1], true)


func _target_of() -> Array:
	# set the loc of msg (the message box, msg window): HyperCard's window Message
	var msg_at := _p + (1 if _peek("the") else 0)
	if msg_at < _t.size() and _t[msg_at][0] == "w" and _t[msg_at][2] in ["msg", "message"]:
		_p = msg_at + 1
		if _peek("box") or _peek("window"):
			_p += 1
		return ["obj", {"type": "window", "layer": "", "by": "key", "key": ["lit", "Message"]}]
	var save := _p
	var was_owner_key := _owner_key
	_owner_key = true
	var spec := _object()
	_owner_key = was_owner_key
	if not spec.is_empty():
		return ["obj", spec]
	_p = save
	# (set the textStyle of word 5 of line 3 to n of fld 1 to bold: a range's "to" is the chunk's)
	var w := _word()
	if HZChunks.kind_of(w) != &"" or ((ORDINALS.has(w) or w in ["last", "middle", "mid", "any"]) and HZChunks.kind_of(_word(1)) != &""):
		var c := _chunk_expr()
		if _fail == "" and _peek("to"):
			return c
		_fail = ""
		_p = save
	return _expr_until(["to"])


func _go() -> Array:
	if _peek("to"):
		_p += 1
	if _peek("back") or _peek("forth"):
		var w := _word()
		_p += 1
		return ["go", ["back"], ""]
	if _peek("home"):
		_p += 1
		return ["go", ["home"], ""]
	# (go cd "_"&X: the card's name is the values joined, HyperZebra: probe D Owner Card Expr)
	var was_owner_key := _owner_key
	_owner_key = true
	var spec := _object()
	_owner_key = was_owner_key
	# go cd "Reference" of p: a stack named by a value (its name or path: this stack's, the one stack in Godot)
	if not spec.is_empty() and spec.type == "card" and spec.get("parent") == null and _peek("of"):
		_p += 1
		spec = spec.duplicate()
		spec["stackvalue"] = _expr_until(["with", "in"])
	if spec.is_empty():
		if _at_end():
			return _bad("go where")
		# go next / go prev / go first (card left out) / go stack name
		var w := _word()
		if ORDINALS.has(w) or w in RELATIVE:
			_p += 1
			var kind := "card"
			if _peek("marked"):
				_p += 1
				kind = "markedcard"
			spec = {"type": kind, "layer": "", "by": "ord", "key": "prev" if w == "previous" else w}
		else:
			spec = {"type": "card", "layer": "", "by": "key", "key": _expr_until(["with", "in"])}
	var effect := ""
	if _peek("in"):
		_p = _t.size()
	if _peek("with"):
		_p += 1
		if _peek("visual"):
			_p += 1
		if _peek("effect"):
			_p += 1
		effect = _rest_words()
	return ["go", ["obj", spec], effect]


func _wait() -> Array:
	var st := _wait_for()
	# (a handler cannot wait for a dialogue: HZDialogue.refuses_wait)
	for tk in _t:
		if tk[0] == "w" and tk[2] == "currentdialogue":
			return ["waitdialogue", st]
	return st


func _wait_for() -> Array:
	if _peek("until") or _peek("while"):
		var until := _word() == "until"
		_p += 1
		return ["waituntil", until, _expr()]
	if _peek("for"):
		_p += 1
	var n := _expr_until(["seconds", "second", "secs", "sec", "ticks", "tick", "milliseconds", "millisecond", "ms", "millisecs"])
	var unit := "ticks"
	if not _at_end():
		var w := _word()
		_p += 1
		unit = "seconds" if w.begins_with("sec") else ("milliseconds" if w.begins_with("milli") or w == "ms" else "ticks")
	return ["wait", n, unit]


# ============================================================================================== running

## ctx: {m: HZMessage, L: the handler's variables by lower-case name, g: names of its globals}
func _ctx(m: HZMessage, locals: Dictionary, globals: Array) -> Dictionary:
	return {"m": m, "L": locals, "g": globals}


func run(m: HZMessage, src: String, locals: Dictionary, globals: Array = []) -> Variant:
	var ctx := _ctx(m, locals, globals)
	var head := src.strip_edges().get_slice(" ", 0).to_lower()
	if head == "local" or head == "constant":
		await _declare(ctx, src.strip_edges())
		return null
	var st := parse_statement(src)
	# (a handler takes the command as written, in the built-in syntax or not: convert t,"d->s")
	var taken := await _taken(ctx, src, st)
	if taken == 1:
		return null
	if st[0] == "bad":
		hz.end_replay()
		hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [src.strip_edges(), st[1]])
		return null
	var r: Variant = await _run(ctx, st)
	if taken == 2:
		hz.end_replay()
	return r


## A built-in command that a script handler in the path takes first (on go, on answer…): 1 when one took it, 2 when its
## handlers passed it (the command runs, with the function calls of its params given back), 0 when none has it
func _taken(ctx: Dictionary, src: String, st: Array) -> int:
	if hz._past_handlers:
		# (send … to HyperCard: the built-in command itself)
		hz._past_handlers = false
		return 0
	if st[0] == "cmd" or st[0] == "nop":
		return 0
	var text := src.strip_edges()
	var n := 0
	while n < text.length() and (_letter(text[n]) or _digit(text[n])):
		n += 1
	if n == 0 or not hz.catches(ctx.m, StringName(text.substr(0, n).to_lower())):
		return 0
	return 1 if await hz.caught(ctx.m, text, ctx.L, ctx.g) else 2


func evaluate(m: HZMessage, src: String, locals: Dictionary, globals: Array = []) -> Variant:
	var e := parse_expression(src)
	if e[0] == "bad":
		hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [src.strip_edges(), e[1]])
		return ""
	return await _eval(_ctx(m, locals, globals), e)


## value of a text: the expression it is; a text that is none is its own value (HyperCard J-2.3: value("9+-") = "9+-",
## value("2+3 4") = "2+3 4"), but parentheses that do not pair are an error
func value_text(m: HZMessage, src: String, locals: Dictionary, globals: Array = []) -> Variant:
	if src.strip_edges() == "":
		return ""
	var e := parse_expression(src)
	if e[0] == "bad":
		if src.count("(") != src.count(")"):
			hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [src.strip_edges(), e[1]])
			return ""
		return src
	return await _eval(_ctx(m, locals, globals), e)


## do: a text's lines run as a handler's would (if, repeat, global…); "on h … end h" around them: the lines inside.
## return in it gives the result (HyperCard J-2.3: do "return 5" goes on after the do, the result 5)
func do_text(m: HZMessage, text: String, locals: Dictionary, globals: Array = []) -> Variant:
	var ctx := _ctx(m, locals, globals)
	var lines := script_lines(text)
	var from := 0
	var to := lines.size()
	var hs := handlers_of(lines)
	if not hs.is_empty():
		var first: Dictionary = hs.values()[0]
		from = first.from
		to = first.to
	var flow: Variant = await exec_nodes(ctx, block_of(lines, from, to, text))
	if flow is Dictionary and flow.flow == "return":
		hz.result = flow.value
	return null


## Lines of a compiled handler the interpreter runs as blocks (HZ.run_block): their flow, or null
func run_block(m: HZMessage, text: String, locals: Dictionary, globals: Array = []) -> Variant:
	var lines := script_lines(text)
	return await exec_nodes(_ctx(m, locals, globals), block_of(lines, 0, lines.size(), text))


# ============================================================================================== scripts as text
# A script a game sets while it runs (set the script of …), and do's text: laid out as HyperCard does, made into blocks
# (if, repeat) and run here. Exported scripts are GDScript; these are read each time they change.

## The value a script's handler gives when it has no handler of that name
var NO_HANDLER := RefCounted.new()

var _blocks := {}
var _handlers := {}


## The script as HyperCard shows it (TTalk.formatScript): two spaces a block, no blanks at the ends of lines, a line
## continued with ¬ as deep as the one it continues
static func layout_script(text: String) -> String:
	var lines := HZChunks.normalize_lines(text).split("\n")
	var out := PackedStringArray()
	var blocks: Array = []
	var after_single_if := false
	var continued := false
	for raw in lines:
		var t: String = raw.strip_edges(true, false).strip_edges(false, true)
		if t == "":
			out.append("")
			continue
		if continued:
			out.append("  ".repeat(blocks.size()) + t)
			continued = _continues(t)
			continue
		var code := _without_comment(t).strip_edges()
		var words: PackedStringArray = code.to_lower().split(" ", false) if code != "" else PackedStringArray()
		var first: String = words[0] if words.size() > 0 else ""
		var last: String = words[words.size() - 1] if words.size() > 0 else ""
		var level := blocks.size()
		if first == "end" and not blocks.is_empty():
			var what: String = words[1] if words.size() > 1 else ""
			var top: String = blocks.back()
			if (top == "repeat" if what == "repeat" else (top == "if" if what == "if" else top == "on")):
				blocks.pop_back()
			level = blocks.size()
		elif first == "else":
			if not after_single_if and not blocks.is_empty() and blocks.back() == "if":
				level = blocks.size() - 1
		out.append("  ".repeat(level) + t)
		var single_if := false
		if words.is_empty():
			pass
		elif (first == "on" or first == "function") and words.size() >= 2 and blocks.is_empty():
			blocks.append("on")
		elif first == "repeat" and not blocks.is_empty():
			blocks.append("repeat")
		elif first == "if":
			if last == "then" or (last == "else" and words.has("then")):
				blocks.append("if")
			else:
				single_if = words.size() > 1 and words.has("then")
		elif first == "else":
			var in_block: bool = not after_single_if and not blocks.is_empty() and blocks.back() == "if"
			if words.size() == 1 or last == "then" or last == "else":
				if not in_block:
					blocks.append("if")
			else:
				if in_block:
					blocks.pop_back()
				single_if = words.size() > 1 and words[1] == "if"
		after_single_if = single_if
		continued = _continues(t)
	return "\n".join(out)


## A line without its -- comment (a -- in quotes is text)
static func _without_comment(line: String) -> String:
	var quoted := false
	for i in range(0, line.length() - 1):
		var c := line[i]
		if c == "\"":
			quoted = not quoted
		elif not quoted and c == "-" and line[i + 1] == "-":
			return line.substr(0, i)
	return line


static func _continues(text: String) -> bool:
	var t := _without_comment(text).strip_edges(false, true)
	return t.ends_with("¬")


## A script's lines to run: comments out, a line continued with ¬ joined to the next (at the last of them; the others empty)
static func script_lines(text: String) -> Array:
	var raw := HZChunks.normalize_lines(text).split("\n")
	var out: Array = []
	var i := 0
	while i < raw.size():
		var line := _without_comment(raw[i]).strip_edges()
		while line.ends_with("¬") and i + 1 < raw.size():
			out.append("")
			i += 1
			line = line.substr(0, line.length() - 1).strip_edges() + " " + _without_comment(raw[i]).strip_edges()
		out.append(line)
		i += 1
	return out


## The handlers of a script's lines: "on_name"/"fn_name" → {params, from (first line of the body), to (its end line)}
func handlers_of(lines: Array) -> Dictionary:
	var out := {}
	var i := 0
	while i < lines.size():
		var words: PackedStringArray = str(lines[i]).replace(",", " , ").split(" ", false)
		if words.size() >= 2 and (words[0].to_lower() == "on" or words[0].to_lower() == "function"):
			var name := words[1].to_lower()
			var params: Array = []
			for k in range(2, words.size()):
				if words[k] != ",":
					params.append(words[k].to_lower())
			var j := i + 1
			while j < lines.size():
				var w: PackedStringArray = str(lines[j]).to_lower().split(" ", false)
				if w.size() >= 2 and w[0] == "end" and w[1] == name:
					break
				j += 1
			var key := ("fn_" if words[0].to_lower() == "function" else "on_") + name
			if not out.has(key):
				out[key] = {"params": params, "from": i + 1, "to": j}
			i = j + 1
			continue
		i += 1
	return out


## A script's handlers, read once for each text
func script_handlers(text: String) -> Dictionary:
	if not _handlers.has(text):
		var lines := script_lines(text)
		_handlers[text] = {"lines": lines, "handlers": handlers_of(lines)}
	return _handlers[text]


## A handler of a script set while the game runs: its value, PASS, STOP, or NO_HANDLER when the script has none
func run_script_handler(m: HZMessage, text: String, fname: String) -> Variant:
	var sh: Dictionary = script_handlers(text)
	if not sh.handlers.has(fname):
		return NO_HANDLER
	var h: Dictionary = sh.handlers[fname]
	var L := {}
	for i in h.params.size():
		L[h.params[i]] = m.args[i] if i < m.args.size() else ""
	var ctx := _ctx(m, L, [])
	var flow: Variant = await exec_nodes(ctx, block_of(sh.lines, h.from, h.to, text + "#" + fname))
	if m.stopped:
		return hz.STOP
	if flow is Dictionary:
		match flow.flow:
			"return":
				return flow.value
			"pass":
				return hz.PASS
			"exitall":
				m.stopped = true
				return hz.STOP
	return null


## Lines from…to (not to) as blocks: ["stmt", text], ["if", condition, then blocks, else blocks], ["repeat", header,
## blocks]; read once (key: where they come from)
func block_of(lines: Array, from: int, to: int, key: String) -> Array:
	var k := key + ":" + str(from) + ":" + str(to)
	if not _blocks.has(k):
		_blocks[k] = _parse_block(lines, from, to, [])[0]
	return _blocks[k]


## [blocks, the line it stopped at]: up to "end if"/"else"/"end repeat" (stops) or to
func _parse_block(lines: Array, i: int, to: int, stops: Array) -> Array:
	var nodes: Array = []
	while i < to:
		var line: String = lines[i]
		if line == "":
			i += 1
			continue
		var words: PackedStringArray = line.to_lower().split(" ", false)
		var first: String = words[0]
		if first == "end" and words.size() > 1 and ("end " + words[1]) in stops:
			return [nodes, i]
		if first == "else" and "else" in stops:
			return [nodes, i]
		if (first == "case" or first == "default" or first == "catch" or first == "finally") and first in stops:
			return [nodes, i]
		if first == "if":
			var r := _parse_if(lines, line, i, to)
			nodes.append(r[0])
			i = r[1]
		elif first == "switch":
			var r := _parse_switch(lines, line, i, to)
			nodes.append(r[0])
			i = r[1]
		elif first == "try" and words.size() == 1:
			var r := _parse_try(lines, i, to)
			nodes.append(r[0])
			i = r[1]
		elif first == "repeat":
			var body := _parse_block(lines, i + 1, to, ["end repeat"])
			nodes.append(["repeat", line.substr(6).strip_edges(), body[0]])
			i = body[1] + 1
		else:
			nodes.append(["stmt", line])
			i += 1
	return [nodes, i]


## OpenXTalk's switch at line i: [["switch", its expression ("" when none), [[a case's expression, or null for default,
## its blocks], …]], the line after end switch]
func _parse_switch(lines: Array, text: String, i: int, to: int) -> Array:
	var expr := text.substr(6).strip_edges()
	var branches: Array = []
	# (lines before the first case run in no case)
	var j: int = _parse_block(lines, i + 1, to, ["case", "default", "end switch"])[1]
	while j < to:
		var line: String = lines[j]
		var w := line.to_lower().split(" ", false)
		if w[0] == "end":
			return [["switch", expr, branches], j + 1]
		var label: Variant = line.substr(4).strip_edges() if w[0] == "case" else null
		var body := _parse_block(lines, j + 1, to, ["case", "default", "end switch"])
		branches.append([label, body[0]])
		j = body[1]
	return [["switch", expr, branches], j]


## OpenXTalk's try at line i: [["try", its blocks, the catch variable ("" when none), the catch blocks, the finally blocks],
## the line after end try]
func _parse_try(lines: Array, i: int, to: int) -> Array:
	var body := _parse_block(lines, i + 1, to, ["catch", "finally", "end try"])
	var tried: Array = body[0]
	var j: int = body[1]
	var catch_var := ""
	var caught: Array = []
	var last: Array = []
	while j < to:
		var line: String = lines[j]
		var w := line.split(" ", false)
		var first := w[0].to_lower()
		if first == "end":
			return [["try", tried, catch_var, caught, last], j + 1]
		var part := _parse_block(lines, j + 1, to, ["catch", "finally", "end try"])
		if first == "catch":
			catch_var = w[1].to_lower() if w.size() > 1 else ""
			caught = part[0]
		else:
			last = part[0]
		j = part[1]
	return [["try", tried, catch_var, caught, last], j]


## An if (also "else if …") at line i, written as text: [the block, the line after it]
func _parse_if(lines: Array, text: String, i: int, to: int) -> Array:
	var at_then := _word_at(text, "then")
	if at_then < 0:
		return [["stmt", text], i + 1]
	var cond := text.substr(2, at_then - 2).strip_edges()
	var rest := text.substr(at_then + 4).strip_edges()
	var then_nodes: Array = []
	var else_nodes: Array = []
	var j := i + 1
	if rest == "":
		var body := _parse_block(lines, i + 1, to, ["else", "end if"])
		then_nodes = body[0]
		j = body[1]
		if j < to and str(lines[j]).to_lower().begins_with("end"):
			return [["if", cond, then_nodes, else_nodes], j + 1]
		if j >= to:
			return [["if", cond, then_nodes, else_nodes], j]
		var r := _parse_else(lines, str(lines[j]), j, to, true)
		return [["if", cond, then_nodes, r[0]], r[1]]
	# if … then <statement> [else <statement>]
	var at_else := _word_at(rest, "else")
	if at_else >= 0:
		then_nodes = [["stmt", rest.substr(0, at_else).strip_edges()]]
		var after := rest.substr(at_else + 4).strip_edges()
		if after == "":
			var body := _parse_block(lines, i + 1, to, ["end if"])
			return [["if", cond, then_nodes, body[0]], body[1] + 1]
		if after.to_lower().begins_with("if "):
			var r := _parse_if(lines, after, i, to)
			return [["if", cond, then_nodes, [r[0]]], r[1]]
		return [["if", cond, then_nodes, [["stmt", after]]], i + 1]
	then_nodes = [["stmt", rest]]
	# an else on the next line goes with it
	while j < to and str(lines[j]) == "":
		j += 1
	if j < to and str(lines[j]).to_lower().split(" ", false)[0] == "else":
		var r := _parse_else(lines, str(lines[j]), j, to, false)
		return [["if", cond, then_nodes, r[0]], r[1]]
	return [["if", cond, then_nodes, else_nodes], i + 1]


## An else line: [its blocks, the line after them]; in_block: the if's lines went on to it (an "end if" ends the else)
func _parse_else(lines: Array, text: String, j: int, to: int, in_block: bool) -> Array:
	var after := text.substr(4).strip_edges()
	if after == "":
		var body := _parse_block(lines, j + 1, to, ["end if"])
		return [body[0], body[1] + 1]
	if after.to_lower().begins_with("if "):
		var r := _parse_if(lines, after, j, to)
		return [[r[0]], r[1]]
	return [[["stmt", after]], j + 1]


## Where a word stands in a line on its own (not in quotes), or -1
static func _word_at(text: String, word: String) -> int:
	var low := text.to_lower()
	var quoted := false
	var n := word.length()
	for i in low.length():
		var c := low[i]
		if c == "\"":
			quoted = not quoted
			continue
		if quoted or not low.substr(i).begins_with(word):
			continue
		var before := low[i - 1] if i > 0 else " "
		var behind := low[i + n] if i + n < low.length() else " "
		if (before == " " or before == ")" or before == "\"") and (behind == " " or behind == "(" or behind == "\""):
			return i
	return -1


## Blocks run: null, or how they ended ({flow: exitrepeat, nextrepeat, return, pass, exit, exitall; value})
func exec_nodes(ctx: Dictionary, nodes: Array) -> Variant:
	var m: HZMessage = ctx.m
	for node in nodes:
		if m.stopped:
			return null
		var flow: Variant = null
		match node[0]:
			"stmt":
				flow = await _exec_statement(ctx, node[1])
			"if":
				var e := parse_expression(node[1])
				if e[0] == "bad":
					hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [node[1], e[1]])
					return null
				var c: bool = hz.truth(m, await _eval(ctx, e))
				if m.stopped:
					return null
				flow = await exec_nodes(ctx, node[2] if c else node[3])
			"repeat":
				flow = await _exec_repeat(ctx, node[1], node[2])
			"switch":
				flow = await _exec_switch(ctx, node)
			"try":
				flow = await _exec_try(ctx, node)
		if flow != null:
			return flow
	return null


## switch: its expression read once (none: "true") and compared as text with each case in order, case not minded; the
## matching case (or default) runs on through the cases after it up to break (TTalk's switch)
func _exec_switch(ctx: Dictionary, node: Array) -> Variant:
	var m: HZMessage = ctx.m
	var selector := "true"
	if node[1] != "":
		var e := parse_expression(node[1])
		if e[0] == "bad":
			hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % ["switch " + node[1], e[1]])
			return null
		selector = hz.str_of(await _eval(ctx, e))
		if m.stopped:
			return null
	var branches: Array = node[2]
	var at := -1
	for k in branches.size():
		if branches[k][0] == null:
			continue
		var e := parse_expression(branches[k][0])
		if e[0] == "bad":
			hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % ["case " + branches[k][0], e[1]])
			return null
		var v: String = hz.str_of(await _eval(ctx, e))
		if m.stopped:
			return null
		if v.to_lower() == selector.to_lower():
			at = k
			break
	if at < 0:
		for k in branches.size():
			if branches[k][0] == null:
				at = k
				break
	if at < 0:
		return null
	for k in range(at, branches.size()):
		var flow: Variant = await exec_nodes(ctx, branches[k][1])
		if flow != null:
			return null if flow.flow == "break" else flow
		if m.stopped:
			return null
	return null


## try: an error in its blocks (or in a handler they call) runs the catch blocks, the error's text in the catch variable,
## instead of the error dialog; the finally blocks always run (TTalk's try)
func _exec_try(ctx: Dictionary, node: Array) -> Variant:
	var m: HZMessage = ctx.m
	hz._trapping += 1
	var before: Variant = hz._trapped
	hz._trapped = null
	var flow: Variant = await exec_nodes(ctx, node[1])
	hz._trapping -= 1
	var error: Variant = hz._trapped
	hz._trapped = before
	if error != null:
		m.stopped = false
		flow = null
		if node[2] != "":
			_set_var(ctx, node[2], error)
		flow = await exec_nodes(ctx, node[3])
	if not node[4].is_empty() and not m.stopped:
		var last: Variant = await exec_nodes(ctx, node[4])
		if last != null:
			flow = last
	return flow


## local a, b = 1 / constant k = 5: the handler's own variables, empty unless given a value (TTalk.declareHandlerVariables)
func _declare(ctx: Dictionary, text: String) -> void:
	var rest := text.substr(text.find(" ") + 1) if text.find(" ") > 0 else ""
	for part in _top_level_parts(rest):
		var eq := (part as String).find("=")
		var name := (part as String).strip_edges() if eq < 0 else (part as String).substr(0, eq).strip_edges()
		if name == "":
			continue
		var value: Variant = ""
		if eq >= 0:
			value = await evaluate(ctx.m, (part as String).substr(eq + 1), ctx.L, ctx.g)
			if ctx.m.stopped:
				return
		ctx.L[name.to_lower()] = value


## text cut at the commas outside quotes and brackets
static func _top_level_parts(text: String) -> Array:
	var parts: Array = []
	var depth := 0
	var quoted := false
	var from := 0
	for i in text.length():
		var c := text[i]
		if c == "\"":
			quoted = not quoted
		elif quoted:
			continue
		elif c == "(" or c == "[" or c == "{":
			depth += 1
		elif c == ")" or c == "]" or c == "}":
			depth -= 1
		elif c == "," and depth == 0:
			parts.append(text.substr(from, i - from))
			from = i + 1
	parts.append(text.substr(from))
	return parts


func _exec_statement(ctx: Dictionary, text: String) -> Variant:
	var words: PackedStringArray = text.to_lower().split(" ", false)
	match words[0]:
		"exit":
			if words.size() > 1 and words[1] == "repeat":
				return {"flow": "exitrepeat"}
			if words.size() > 2 and words[1] == "to":
				return {"flow": "exitall"}
			return {"flow": "exit"}
		"next":
			if words.size() > 1 and words[1] == "repeat":
				return {"flow": "nextrepeat"}
		"pass":
			return {"flow": "pass"}
		"break":
			if words.size() == 1:
				return {"flow": "break"}
		"local", "constant":
			await _declare(ctx, text)
			return null
		"return":
			var v: Variant = ""
			if words.size() > 1:
				v = await evaluate(ctx.m, text.substr(6), ctx.L, ctx.g)
			return {"flow": "return", "value": v}
	var st := parse_statement(text)
	var taken := await _taken(ctx, text, st)
	if taken == 1:
		return null
	if st[0] == "bad":
		hz.end_replay()
		hz._error(ctx.m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [text, st[1]])
		return null
	await _run(ctx, st)
	if taken == 2:
		hz.end_replay()
	return null


## repeat [forever | n [times] | for n times | while c | until c | with v = a [down] to b | for each chunk v in x]
func _exec_repeat(ctx: Dictionary, header: String, body: Array) -> Variant:
	var m: HZMessage = ctx.m
	var h := header.strip_edges()
	var low := h.to_lower()
	var kind := "forever"
	var count := 0
	var cond: Array = []
	var var_name := ""
	var from := 0
	var to := 0
	var step := 1
	var items: Array = []
	if low == "" or low == "forever":
		kind = "forever"
	elif low.begins_with("while ") or low.begins_with("until "):
		kind = low.substr(0, 5)
		cond = parse_expression(h.substr(6))
	elif low.begins_with("with "):
		kind = "with"
		var eq := h.find("=")
		var_name = h.substr(5, eq - 5).strip_edges().to_lower()
		var range_text := h.substr(eq + 1)
		var at_to := _word_at(range_text, "to")
		var down := _word_at(range_text, "down")
		var a_text := range_text.substr(0, down if down >= 0 and down < at_to else at_to)
		from = hz.integer(m, await evaluate(m, a_text, ctx.L, ctx.g))
		to = hz.integer(m, await evaluate(m, range_text.substr(at_to + 2), ctx.L, ctx.g))
		step = -1 if down >= 0 and down < at_to else 1
	elif low.begins_with("for each "):
		kind = "each"
		var w: PackedStringArray = h.split(" ", false)
		var chunk := w[2].to_lower()
		var_name = w[3].to_lower()
		if var_name in ["in", "of"] and chunk in ["item", "key"]:
			# repeat for each item in v / each key in v: an array's elements into it, a dictionary's keys into key
			var whole_c = await evaluate(m, h.substr(_word_at(h, var_name) + 2), ctx.L, ctx.g)
			var_name = "it" if chunk == "item" else "key"
			items = hz.each_element(m, whole_c, chunk == "item")
		elif chunk == "key":
			# repeat for each key k in v: the keys in their order (an empty value has none)
			items = hz.each_key(m, await evaluate(m, h.substr(_word_at(h, "in") + 2), ctx.L, ctx.g))
		else:
			var at_in := _word_at(h, "in")
			var whole: String = hz.str_of(await evaluate(m, h.substr(at_in + 2), ctx.L, ctx.g))
			if HZCollection.is_collection(whole):
				# (a collection's text is one value: its chunks as text's, HyperZebra's eachChunks)
				items = HZChunks.each(StringName(chunk), whole, hz._idel())
			else:
				var n: int = hz.number_of_chunks(m, whole, StringName(chunk))
				for k in n:
					items.append(hz.chunk(m, whole, StringName(chunk), k + 1, k + 1))
	else:
		kind = "count"
		var t := h
		if low.begins_with("for "):
			t = h.substr(4)
		if t.to_lower().ends_with(" times"):
			t = t.substr(0, t.length() - 6)
		elif t.to_lower().ends_with(" time"):
			t = t.substr(0, t.length() - 5)
		count = hz.integer(m, await evaluate(m, t, ctx.L, ctx.g))
	if m.stopped:
		return null
	var k := 0
	var v := from
	while true:
		match kind:
			"count":
				if k >= count:
					break
			"while":
				if not hz.truth(m, await _eval(ctx, cond)):
					break
			"until":
				if hz.truth(m, await _eval(ctx, cond)):
					break
			"with":
				if (step > 0 and v > to) or (step < 0 and v < to):
					break
				_set_var(ctx, var_name, v)
			"each":
				if k >= items.size():
					break
				if var_name == "it":
					ctx.L["it"] = items[k]
				else:
					_set_var(ctx, var_name, items[k])
		if m.stopped:
			return null
		var flow: Variant = await exec_nodes(ctx, body)
		if m.stopped:
			return null
		if flow is Dictionary:
			if flow.flow == "exitrepeat":
				break
			if flow.flow != "nextrepeat":
				return flow
		k += 1
		if kind == "with":
			v = hz.integer(m, _get_var(ctx, var_name, var_name)) + step
		if await hz.tick(m):
			return null
	return null


# ---------------------------------------------------------------------------------------------- variables

## (globals "*": every variable is a global, as in the message box and a menu's message: HyperCard)
func _get_var(ctx: Dictionary, name: String, spelled: String) -> Variant:
	if name in ctx.g:
		return hz.global(StringName(name))
	if ctx.L.has(name):
		# (a bare field or button word, spelled "": empty while the variable was never put into)
		if spelled == "" and typeof(ctx.L[name]) == TYPE_STRING_NAME:
			return ""
		return ctx.L[name]
	var member := _member(ctx, name)
	if member != &"":
		return ctx.L["@me"].get(member)
	if "*" in ctx.g and hz.globals.has(StringName(name)):
		return hz.global(StringName(name))
	return spelled


func _set_var(ctx: Dictionary, name: String, v: Variant) -> void:
	if name in ctx.g or ("*" in ctx.g and name != "it" and not ctx.L.has(name)):
		hz.set_global(StringName(name), v)
		return
	var member := _member(ctx, name)
	if member != &"":
		ctx.L["@me"].set(member, v)
	else:
		ctx.L[name] = v


## The member of the object that holds one of its script's own variables (local or constant outside the handlers, which
## the compiled script keeps): the handler's lines give "@me" and "@members" (lower name → member); &"" for a handler's own
## variable or none
func _member(ctx: Dictionary, name: String) -> StringName:
	if ctx.L.has(name):
		return &""
	var members = ctx.L.get("@members")
	if members == null:
		return &""
	return members.get(name, &"")


## Whether a name is a variable that was put into (the handler's, or its script's own): a variable never put into is
## its name, and empty to put after or to sort
func _put_into(ctx: Dictionary, name: String) -> bool:
	if ctx.L.has(name):
		return typeof(ctx.L[name]) != TYPE_STRING_NAME
	return _member(ctx, name) != &""


## Whether the line sees a variable by that name (TTalk.getVariable gives one): the handler's, its script's or a global
func _is_variable(ctx: Dictionary, name: String) -> bool:
	return name in ctx.g or _put_into(ctx, name) or ("*" in ctx.g and hz.globals.has(StringName(name)))


# ---------------------------------------------------------------------------------------------- expressions

func _eval(ctx: Dictionary, e: Array) -> Variant:
	var m: HZMessage = ctx.m
	if m.stopped:
		return ""
	match e[0]:
		"lit":
			return e[1]
		"usage":
			hz._error(m, hz._t(e[1], e[2]))
			return ""
		"trackprop":
			var track: String = hz.str_of(await _eval(ctx, e[2]))
			var anim: String = hz.str_of(await _eval(ctx, e[3]))
			if m.stopped:
				return ""
			var r = hz.timelines.track_level(m, e[1], track, anim, e[4])
			return "" if r == null else r
		"paren":
			return await _eval(ctx, e[1])
		"selbtn":
			var family: Variant = await _eval(ctx, e[2])
			var card = null
			if e[3] != null:
				card = await object(ctx, e[3], false)
				if card == null:
					return ""
			return hz.selected_button(m, bool(e[1]), family, card)
		"thereis":
			var name: String = hz.str_of(await _eval(ctx, e[3]))
			return hz.thing_exists(str(e[2]), name) != bool(e[1])
		"numofvalue":
			var v = await _eval(ctx, e[1])
			var named = await object_of_value(ctx, v)
			if named != null:
				return await hz.get_prop_async(m, named, &"number", &"")
			var text: String = hz.str_of(v).strip_edges()
			var counted: Array = parse_expression("the number of " + text) if text != "" else ["bad", ""]
			if counted[0] in ["numofvalue", "bad"]:
				if not m.stopped:
					hz._error(m, hz._t("Can't understand: the number of ", "わかりません: the number of ") + text)
				return ""
			return await _eval(ctx, counted)
		"cardjoin":
			if await object(ctx, e[3], true) != null:
				return await _eval(ctx, e[1])
			return await _eval(ctx, e[2])
		"var":
			return _get_var(ctx, e[1], e[2])
		"it":
			# (it, never put into, is its name: HyperCard)
			return ctx.L.get("it", &"it")
		"msg":
			# (a parameter or local named msg is that variable: on errorDialog msg)
			if e.size() < 2 and ctx.L.has("msg"):
				return ctx.L["msg"]
			return hz.message_text()
		"list":
			var parts := PackedStringArray()
			for x in e[1]:
				parts.append(hz.str_of(await _eval(ctx, x)))
			return ",".join(parts)
		"bin":
			return await _binary(ctx, e[1], e[2], e[3])
		"or":
			# (both sides are worked out, as in HyperCard J-2.3: true or f() calls f; in a stack from OpenXTalk the right side only
			# when the left does not decide, TTalk.lazyLogic)
			var a: bool = hz.truth(m, await _eval(ctx, e[1]))
			if a and hz._oxt():
				return true
			var b: bool = hz.truth(m, await _eval(ctx, e[2]))
			return a or b
		"and":
			var a: bool = hz.truth(m, await _eval(ctx, e[1]))
			if not a and hz._oxt():
				return false
			var b: bool = hz.truth(m, await _eval(ctx, e[2]))
			return a and b
		"not":
			return not hz.truth(m, await _eval(ctx, e[1]))
		"neg":
			return hz.neg(m, await _eval(ctx, e[1]))
		"isa":
			var v = await _eval(ctx, e[3])
			var r: bool = hz.is_a(v, StringName(e[2]))
			return not r if e[1] else r
		"among":
			var v = await _eval(ctx, e[3])
			var of = await _eval(ctx, e[4])
			var found := false
			for c in hz.chunks(m, of, StringName(e[2])):
				if hz.eq(c, v):
					found = true
					break
			return not found if e[1] else found
		"there":
			# (there is a field "X": the background's only, a button the card's: no fallback to the other layer, as in HyperZebra)
			var spec: Dictionary = e[2]
			if spec.get("layer", "") == "" and spec.get("parent") == null and spec.get("type", "") in ["field", "button"]:
				spec = spec.duplicate()
				spec["layer"] = "background" if spec.type == "field" else "card"
			var obj = await object(ctx, spec, true)
			var r := obj != null
			return not r if e[1] else r
		"chunk":
			var of = await _eval(ctx, e[4])
			var from = await _index(ctx, e[2])
			var to = from if e[3] == null else await _index(ctx, e[3])
			return hz.chunk(m, of, StringName(e[1]), from, to)
		"obj":
			var obj = await object(ctx, e[1], false)
			return hz.value_of(m, obj)
		"targetvalue":
			if ctx.L.has("target"):
				return ctx.L["target"]
			return hz.target_value(m)
		"target":
			if e[1] != "":
				return hz.get_prop(m, m.target, &"name", StringName(e[1]))
			return hz.target_name(m)
		"call":
			var lower := str(e[1]).to_lower()
			if lower in ["matchtext", "matchchunk", "binarydecode"] and e[2].size() > 2 and not hz.has_function_handler(m, StringName(lower)):
				return await _regex_call(ctx, lower, e[2])
			var args: Array = []
			for a in e[2]:
				args.append(await _eval(ctx, a))
			return await call_function(ctx, e[1], args)
		"exists":
			# (OpenXTalk's exists(object): the object written, or the one a value names; never an error)
			var there = null
			if e[1] != null:
				there = await object(ctx, e[1], true)
			elif e[2] != null:
				var ref = await _eval(ctx, e[2])
				if not ctx.m.stopped:
					there = await object_of_value(ctx, ref)
			return there != null
		"kwcall":
			if hz.has_function_handler(m, StringName(e[1])) or e[3][0] == "bad":
				var args: Array = []
				for a in e[2]:
					args.append(await _eval(ctx, a))
				return await call_function(ctx, e[1], args)
			return await _eval(ctx, e[3])
		"fn":
			var args: Array = []
			for a in e[2]:
				args.append(await _eval(ctx, a))
			if e[1] == "value":
				return await value_text(m, hz.str_of(args[0] if args.size() > 0 else ""), ctx.L, ctx.g)
			if e[1] in ["max", "min", "average", "avg", "sum"] and args.size() == 1:
				args[0] = await _items_values(ctx, args[0])
			return hz.fn(m, StringName(e[1]), args)
		"prop":
			if e[3] == null:
				return hz.get_prop(m, m.me, StringName(e[1]), StringName(e[2]))
			if e[3][0] == "obj":
				var obj = await object(ctx, e[3][1], false)
				if obj == null:
					return ""
				return await hz.get_prop_async(m, obj, StringName(e[1]), StringName(e[2]))
			if e[3][0] == "chunk":
				return await _chunk_prop(ctx, e[1], e[3])
			var v = await _eval(ctx, e[3])
			# the name of d, d holding a dictionary: its member (HyperZebra's natural access, the key as written)
			if str(e[2]) == "" and HZCollection.is_collection(v):
				var got = hz.natural_element(m, v, str(e[4]) if e.size() > 4 else str(e[1]), false)
				if got != null:
					return got
			# an object named by a value (put "last card field" into f / the name of f), else a function written as a property
			if not (e[1] in OF_FUNCTIONS):
				var named = await object_of_value(ctx, v)
				if named != null:
					return await hz.get_prop_async(m, named, StringName(e[1]), StringName(e[2]))
				# the textStyle of ch: the chunk a variable names (put "char 1 to 3 of cd fld 1" into ch)
				if _names_chunk(hz.str_of(v)):
					var adj_text: String = (str(e[2]) + " ") if str(e[2]) != "" else ""
					return await evaluate(m, "the " + adj_text + str(e[1]) + " of " + hz.str_of(v).strip_edges(), {})
				# (the textStyle of an empty variable: empty, HyperZebra's)
				if hz.str_of(v).strip_edges() == "" and e[1] in BARE_PROPS:
					return ""
			return hz.fn(m, StringName(e[1]), [v])
		"paneldata":
			# (the panel first, then the key: TTalk.reducePanelData)
			var pn = await _data_panel(ctx, e[2])
			if pn == null:
				return ""
			var dk: String = hz.str_of(await _eval(ctx, e[1]))
			return "" if ctx.m.stopped else hz.panel_data(pn, dk)
		"shaderparam":
			var key: String = hz.str_of(await _eval(ctx, e[1]))
			var o = await object(ctx, e[2], false)
			if ctx.m.stopped:
				return ""
			var v = HZNode3D.shader_param_of(o, key)
			if v is Dictionary:
				hz._error(ctx.m, str(v.error))
				return ""
			return v
		"gprop":
			return hz.get_global_prop(m, StringName(e[1]))
		"arr":
			var values: Array = []
			for x in e[1]:
				values.append(await _eval(ctx, x))
			return hz.make_array(values)
		"dict":
			var keys: Array = []
			var values: Array = []
			for i in e[1].size():
				keys.append(await _eval(ctx, e[1][i]))
				values.append(await _eval(ctx, e[2][i]))
			return hz.make_dictionary(keys, values)
		"elem":
			var base = await _eval(ctx, e[1])
			var key = await _eval(ctx, e[2])
			return hz.element(m, base, key)
		"elemc":
			var v = await _eval(ctx, e[1])
			for k in e[2]:
				v = hz.element(m, v, await _eval(ctx, k))
			return v
		"keyof":
			var v = await _eval(ctx, e[2])
			var got = hz.natural_element(m, v, str(e[1]), false)
			if got == null:
				if not m.stopped:
					hz._error(m, hz._t("Can't understand: ", "わかりません: ") + str(e[1]) + " of " + str(e[2][2]))
				return ""
			return got
		"numelem":
			var v = await _eval(ctx, e[1])
			if not HZCollection.is_collection(v):
				hz._error(m, hz._t("An array or a dictionary is required", "配列または辞書が必要です"))
				return 0
			return HZCollection.size(HZCollection.decode(v))
		"url":
			return await hz.fetch_url(m, await _eval(ctx, e[1]))
		"numchunk":
			return hz.number_of_chunks(m, await _eval(ctx, e[2]), StringName(e[1]))
		"numobj":
			var parent = null
			if e[3] is Dictionary:
				parent = await object(ctx, e[3], false)
				if parent == null:
					return 0
			elif e[3] is Array:
				parent = await _eval(ctx, e[3])
				var named = await object_of_value(ctx, parent)
				if named != null:
					parent = named
			return hz.number_of_objects(m, StringName(e[1]), StringName(e[2]), parent)
		"ord":
			return StringName(e[1])
		"bad":
			hz._error(m, hz._t("Not in Godot yet: ", "Godot ではまだ動きません: ") + str(e[1]))
			return ""
	hz._error(m, "HZTalk: " + str(e[0]))
	return ""


func _index(ctx: Dictionary, e: Array) -> Variant:
	if e[0] == "ord":
		var w: String = e[1]
		if ORDINALS.has(w):
			return ORDINALS[w]
		return StringName("middle" if w == "mid" else w)
	return await _eval(ctx, e)


func _binary(ctx: Dictionary, op: String, ea: Array, eb: Array) -> Variant:
	var m: HZMessage = ctx.m
	var a = await _eval(ctx, ea)
	var b = await _eval(ctx, eb)
	if m.stopped:
		return ""
	match op:
		"&":
			return hz.cat(a, b)
		"&&":
			return hz.cat(a, b, true)
		"+":
			return hz.add(m, a, b)
		"-":
			return hz.sub(m, a, b)
		"*":
			return hz.mul(m, a, b)
		"/":
			return hz.div(m, a, b)
		"div":
			return hz.idiv(m, a, b)
		"mod":
			return hz.mod(m, a, b)
		"^":
			return hz.power(m, a, b)
		"=":
			return hz.eq(a, b)
		"<>":
			return hz.ne(a, b)
		"<":
			return hz.lt(a, b)
		">":
			return hz.gt(a, b)
		"<=":
			return hz.le(a, b)
		">=":
			return hz.ge(a, b)
		"contains":
			return hz.contains(a, b)
		"begins":
			return hz.begins_with(a, b, false)
		"ends":
			return hz.begins_with(a, b, true)
		"in":
			return hz.contains(b, a)
		"notin":
			return not hz.contains(b, a)
		"within":
			return hz.within(m, await _items_values(ctx, a), await _items_values(ctx, b))
		"notwithin":
			return not hz.within(m, await _items_values(ctx, a), await _items_values(ctx, b))
	return ""


## A function by name: the script's own (on the message path) first, then HyperZebra's
func call_function(ctx: Dictionary, spelled: String, args: Array) -> Variant:
	var m: HZMessage = ctx.m
	var name := spelled.to_lower()
	if name == "value":
		return await value_text(m, hz.str_of(args[0] if args.size() > 0 else ""), ctx.L, ctx.g)
	if name == "param":
		var n: int = hz.integer(m, args[0] if args.size() > 0 else 0)
		return ctx.L.get("@param%d" % n, hz.fn(m, &"param", args))
	if hz.has_function_handler(m, StringName(name)):
		return await hz.call_function(m, StringName(spelled), args)
	if name == "exists":
		# exists("card 2"): is there the object the value names (TUtil's exists, after the stack's own handlers)
		if args.size() != 1:
			hz._error(m, "Wrong number of arguments for exists: exists(object)")
			return ""
		var ref: String = hz.str_of(args[0]).strip_edges()
		# (the words an object's description starts with: TTalk.OBJECT_DESCRIPTOR_STARTS)
		if not (ref.get_slice(" ", 0).to_lower() in ["this", "the", "msg", "message", "card", "cd", "background", "bkgnd", "bg",
				"button", "btn", "field", "fld", "part", "panel", "shape", "stack", "window", "menuitem", "last", "middle", "any",
				"next", "prev", "previous"] + ORDINALS.keys() + NODE3D_WORDS + ["scene3d", "material3d", "template3d"]):
			return false
		var named = await object_of_value(ctx, ref)
		return named != null
	if name in ["max", "min", "average", "avg", "sum"] and args.size() == 1:
		# (max("a,b"): the items are expressions, HyperCard J-2.3)
		args[0] = await _items_values(ctx, args[0])
	return hz.fn(m, StringName(name), args)


## matchText(text, pattern, v1, …) / matchChunk(text, pattern, s1, e1, …): the groups' texts or positions into the
## variables (the variables left over are emptied, all of them when nothing matches; HyperZebra's TTalk.regexCall)
func _regex_call(ctx: Dictionary, name: String, nodes: Array) -> Variant:
	var t = await _eval(ctx, nodes[0])
	var pat = await _eval(ctx, nodes[1])
	var args: Array = [t, pat]
	for k in range(2, nodes.size()):
		args.append("")
	var vals: Array = hz.regex_vars(ctx.m, StringName(name), args)
	if ctx.m.stopped:
		return false
	for k in range(2, nodes.size()):
		var n: Array = nodes[k]
		if vals[k - 1] == null:
			continue
		if n[0] == "var":
			_set_var(ctx, n[1], vals[k - 1])
		elif n[0] == "it":
			ctx.L["it"] = vals[k - 1]
	return vals[0]


## The object a chunk of a variable (not of a field or button) names: item 2 of "cd fld id 13,cd btn id 5"; else null
func _chunk_names_object(ctx: Dictionary, e: Array) -> Variant:
	var inner: Array = e
	while inner[0] == "chunk":
		inner = inner[4]
	if inner[0] == "obj":
		return null
	var ref = await _eval(ctx, e)
	if ctx.m.stopped or not names_ref(hz.str_of(ref).strip_edges()):
		return null
	return await object_of_value(ctx, ref)


func _chunk_prop(ctx: Dictionary, prop: String, e: Array) -> Variant:
	var inner: Array = e
	while inner[0] == "chunk":
		inner = inner[4]
	if inner[0] == "obj":
		# the textStyle of word 2 of field 1: the styles of the field's text there
		if prop in ["textstyle", "textfont", "textsize", "formattedtop", "textruby", "color", "textcolor", "forecolor", "foregroundcolor"]:
			var sp = await chunk_span(ctx, e)
			if sp != null:
				return hz.chunk_prop(ctx.m, sp[0], sp[1], sp[2], StringName(prop))
		var obj = await object(ctx, inner[1], false)
		return await hz.get_prop_async(ctx.m, obj, StringName(prop), &"")
	# the rect of item 1 of (a list of objects): the object the chunk's text names
	var v = await _eval(ctx, e)
	var named = await object_of_value(ctx, v)
	if named != null:
		return await hz.get_prop_async(ctx.m, named, StringName(prop), &"")
	if _names_chunk(hz.str_of(v)):
		return await evaluate(ctx.m, "the " + prop + " of " + hz.str_of(v).strip_edges(), {})
	return ""


## A text that names a chunk ("char 12 to 16 of card field 2")
func _names_chunk(text: String) -> bool:
	var first := text.strip_edges().get_slice(" ", 0).to_lower()
	return HZChunks.kind_of(first) != &"" and text.containsn(" of ")


## cell c,r of tileLayer2D …, cells c1,r1 to c2,r2 of …, tile n of tileset2D … (TTalk.tileCellObject): {} unless "of" and a
## tile layer (a tileset for a tile) follow at this level; the words before "of" (and "to") are values apart by commas
func _tile_cell_ref(w: String) -> Dictionary:
	var of_at := -1
	var depth := 0
	var k := _p + 1
	while k + 1 < _t.size():
		var tk: Array = _t[k]
		if tk[0] == "o" and tk[1] in ["(", "["]:
			depth += 1
		elif tk[0] == "o" and tk[1] in [")", "]"]:
			depth -= 1
		elif depth == 0 and tk[0] != "s" and tk[2] == "of" and _t[k + 1][0] != "s":
			var n1: String = _t[k + 1][2]
			var n2: String = _t[k + 2][2] if k + 2 < _t.size() and _t[k + 2][0] != "s" else ""
			var layer_word := n1 == "tilelayer2d" or (n1 in ["card", "cd", "background", "bkgnd", "bg"] and n2 == "tilelayer2d")
			if (n1 == "tileset2d") if w == "tile" else layer_word:
				of_at = k
				break
		k += 1
	if of_at <= _p + 1:
		return {}
	var to_at := -1
	if w == "cells":
		depth = 0
		for j in range(_p + 1, of_at):
			var tk: Array = _t[j]
			if tk[0] == "o" and tk[1] in ["(", "["]:
				depth += 1
			elif tk[0] == "o" and tk[1] in [")", "]"]:
				depth -= 1
			elif depth == 0 and tk[0] != "s" and tk[2] == "to":
				to_at = j
				break
	var keys: Array = [_value_list(_p + 1, to_at if to_at > 0 else of_at)]
	if to_at > 0 and _fail == "":
		keys.append(_value_list(to_at + 1, of_at))
	if _fail != "":
		return {}
	_p = of_at
	return {"type": "tile" if w == "tile" else "cell", "layer": "", "by": "key", "keys": keys}


## The values from token s up to (not with) token e, apart by commas
func _value_list(s: int, e: int) -> Array:
	var keep := _t
	_t = _t.slice(0, e)
	_p = s
	var out: Array = []
	if _at_end():
		_bad("cannot read the cell")
	while _fail == "" and not _at_end():
		out.append(_expr())
		if _is_op(","):
			_p += 1
			continue
		if not _at_end():
			_bad("cannot read the cell")
		break
	_t = keep
	return out


## An object reference made into an object of the runtime (quiet: none is no error, for there is a)
func object(ctx: Dictionary, spec: Dictionary, quiet: bool) -> Variant:
	var m: HZMessage = ctx.m
	var type: String = spec.type
	if type == "me":
		return m.me
	if type == "target":
		return m.target
	if type == "value":
		# (a variable holding a long id, the parent of control i of tCard: the stack's is its card shown)
		var held = await object_of_value(ctx, await _eval(ctx, spec.expr))
		return hz.this_card if held is Object and is_same(held, hz.stack) else held
	var parent = null
	if spec.get("parent") != null:
		parent = await object(ctx, spec.parent, quiet)
		if parent == null:
			return null
	var key = spec.get("key")
	if spec.has("keys"):
		# (a cell's or tile's: each end's values joined with commas)
		key = []
		for list in spec.keys:
			var parts: PackedStringArray = []
			for e in list:
				parts.append(hz.str_of(await _eval(ctx, e)))
			key.append(",".join(parts))
	elif key is Array:
		key = await _eval(ctx, key)
	elif spec.get("by") == "ord":
		key = StringName(key)
	return hz.find_object(m, type, spec.get("layer", ""), spec.get("by", "key"), key, parent, quiet)


## The panel of a Panel Data reference (["obj", spec]: panel "P", me, a variable holding one), or null after an error
func _data_panel(ctx: Dictionary, ref: Array) -> HZPanel:
	var o = await object(ctx, ref[1], false)
	if ctx.m.stopped:
		return null
	if o is HZPanel:
		return o
	if o != null:
		hz._error(ctx.m, hz._t("Only a panel has the data \"…\": ", "data \"…\" はパネルのものです: ") + hz.str_of(o))
	elif not ctx.m.stopped:
		hz._error(ctx.m, hz._t("No such panel", "パネルがありません"))
	return null


# ---------------------------------------------------------------------------------------------- statements

## The channel and the fade of the play line run now ("playon"): {on: null for the soundChannel, fade: -1 for none}
func _play_how(ctx: Dictionary) -> Dictionary:
	var how: Dictionary = ctx.get("play", {})
	return how if not how.is_empty() else {"on": null, "fade": -1.0}


func _run(ctx: Dictionary, st: Array) -> Variant:
	var m: HZMessage = ctx.m
	if m.stopped:
		return null
	match st[0]:
		"nop":
			return null
		"usage":
			hz._error(m, hz._t(st[1], st[2]))
			return null
		"animation":
			# (the time is read before the name, as HyperZebra reads them)
			var ms := 0
			if st[4] != null:
				var value: String = hz.str_of(await _eval(ctx, st[4]))
				if m.stopped:
					return null
				var vt: String = value.strip_edges()
				var top := HZTimelines.MAX_MS if st[3] != "" else 4611686018427387
				if not vt.is_valid_int() or vt.to_int() < 0 or vt.to_int() > top:
					hz._error(m, hz._t("Invalid animation time: %s", "無効なアニメーション時刻：%s") % value)
					return null
				ms = vt.to_int()
			var name: String = hz.str_of(await _eval(ctx, st[2]))
			if m.stopped:
				return null
			var r = hz.timelines.command(m, st[1], name, st[3], ms, st[5])
			if r != null:
				hz.result = r
			return null
		"settrack":
			var track: String = hz.str_of(await _eval(ctx, st[2]))
			var anim: String = hz.str_of(await _eval(ctx, st[3]))
			var value: String = hz.str_of(await _eval(ctx, st[5]))
			if m.stopped:
				return null
			if not value.strip_edges().is_valid_float():
				hz._error(m, hz._t("Expected a number: %s", "数値が必要です: %s") % value)
				return null
			var v := int(floor(value.strip_edges().to_float() + 0.5))
			if (v < 0 or v > 100) if st[1] == "volume" else (v < -100 or v > 100):
				hz._error(m, "The volume of a track is 0 to 100" if st[1] == "volume" else "The pan of a track is -100 (left) to 100 (right)")
				return null
			hz.timelines.track_level(m, st[1], track, anim, st[4], v)
			hz.result = ""
			return null
		"put":
			var v = await _eval(ctx, st[1])
			if m.stopped:
				return null
			if st[3] == null:
				hz.put_message(m, v)
				return null
			if st.size() > 4:
				var msgs = await _eval(ctx, st[4])
				var mobj = await object(ctx, st[3][1], false) if st[3][0] == "obj" else null
				if m.stopped:
					return null
				hz.put_menu(m, mobj, v, st[2], msgs)
				return null
			await store(ctx, st[3], st[2], v)
			# (put and get leave the result empty, as every command: HyperZebra, probe A Handler Results)
			hz.result = ""
		"get":
			ctx.L["it"] = await _eval(ctx, st[1])
			hz.result = ""
		"set":
			var v = await _eval(ctx, st[3])
			if m.stopped:
				return null
			var prop := StringName(st[1])
			if st[1] in ["rect", "rectangle", "loc", "location", "topleft", "bottomright", "botright"]:
				# (set the rect of b to "r1,r2,r1+80,r2+20": the items are values, HyperCard J-2.3)
				v = await _items_values(ctx, v)
			if st[2] == null:
				hz.set_global_prop(m, prop, v)
			elif st[2][0] == "obj":
				var obj = await object(ctx, st[2][1], false)
				if obj != null:
					await hz.set_prop_async(m, obj, prop, v)
			elif st[2][0] == "chunk" and await _chunk_names_object(ctx, st[2]) != null:
				# set the loc of item 2 of ObjectList to …: the object that item of a variable names
				await hz.set_prop_async(m, await _chunk_names_object(ctx, st[2]), prop, v)
			elif st[2][0] == "chunk":
				var sp = await chunk_span(ctx, st[2])
				if sp != null:
					hz.set_chunk_prop(m, sp[0], sp[1], sp[2], prop, v)
				elif not m.stopped:
					hz._warn("chunk prop " + str(prop), hz._t("the %s of a chunk is not in Godot yet", "チャンクの %s は Godot ではまだ使えません") % str(prop))
			else:
				var ref = await _eval(ctx, st[2])
				# set the k of d, d holding a dictionary: its member (HyperZebra's collectionSetCommand)
				if st[2][0] in ["var", "it"] and st.size() > 4 and HZCollection.is_collection(ref):
					var changed = hz.set_key(ref, str(st[4]), v)
					if changed != null:
						if st[2][0] == "it":
							ctx.L["it"] = changed
						else:
							_set_var(ctx, st[2][1], changed)
						return null
				var named = await object_of_value(ctx, ref)
				if named != null:
					await hz.set_prop_async(m, named, prop, v)
				elif _names_chunk(hz.str_of(ref)):
					# set the textStyle of fc to bold: the chunk a variable names (put the foundChunk into fc)
					await run(m, "set the " + str(prop) + " of " + hz.str_of(ref).strip_edges() + " to hz_value", {"hz_value": v})
				elif not m.stopped:
					hz._error(m, hz._t("No such object: ", "そのオブジェクトはありません: ") + hz.str_of(await _eval(ctx, st[2])))
		"replace":
			var find: String = hz.str_of(await _eval(ctx, st[1]))
			var with_: String = hz.str_of(await _eval(ctx, st[2]))
			var old: String = hz.str_of(await _eval(ctx, _as_value(st[3])))
			if m.stopped:
				return null
			await store(ctx, st[3], "into", old if find == "" else old.replace(find, with_))
		"arith":
			var v = await _eval(ctx, st[2])
			var old = await _eval(ctx, _as_value(st[3]))
			if m.stopped:
				return null
			var r: Variant
			match st[1]:
				"add":
					r = hz.add(m, old, v)
				"subtract":
					r = hz.sub(m, old, v)
				"multiply":
					r = hz.mul(m, old, v)
				_:
					r = hz.div(m, old, v)
			await store(ctx, st[3], "into", r)
		"go":
			var fx: Array = hz.effect_parts(st[2])
			if st[1][0] == "back":
				await hz.go(m, hz.card_at(m, &"back"), fx[0], fx[1], fx[2])
			elif st[1][0] == "home":
				return null
			else:
				var spec: Dictionary = st[1][1]
				if spec.has("stackvalue"):
					var sv = await _eval(ctx, spec.stackvalue)
					if not hz.names_this_stack(sv):
						hz.result = "No such stack"
						return null
					spec = spec.duplicate()
					spec.erase("stackvalue")
				var dest = await object(ctx, spec, true)
				if dest == null:
					if spec.type == "card" and spec.get("by") == "key" and spec.get("parent") == null:
						# go "name": a card of that name, else a stack of that name (one stack in Godot)
						var key = spec.key
						if key is Array:
							key = await _eval(ctx, key)
						dest = hz.find_object(m, "card", "", "key", key, null, true)
						if dest == null and hz.str_of(key).to_lower() == hz.stack.data.stack_name.to_lower():
							return null
						# (go to d, d holding "card 4" or "next card": the card it names)
						if dest == null:
							dest = hz.card_of_value(m, key)
					if dest == null:
						hz.result = "No such card"
						return null
				if dest is Node and dest is HZStack:
					return null
				if dest is HZBackground or (dest is Dictionary and dest.has("background")):
					dest = hz.background_first_card(m, dest)
				await hz.go(m, dest, fx[0], fx[1], fx[2])
		"answer":
			var prompt = await _eval(ctx, st[1])
			var buttons: Array = []
			for b in st[2]:
				buttons.append(await _eval(ctx, b))
			ctx.L["it"] = await hz.answer(m, prompt, buttons)
		"ask":
			var prompt = await _eval(ctx, st[1])
			var d = "" if st[2] == null else await _eval(ctx, st[2])
			ctx.L["it"] = await hz.ask(m, prompt, d)
		"send":
			var what = await _eval(ctx, st[1])
			var to = m.me
			if st[2] != null:
				if st[2][0] == "obj":
					to = await object(ctx, st[2][1], false)
				else:
					to = await _eval(ctx, st[2])
				if to == null:
					return null
			await hz.send(m, to, what, null, ctx.L, ctx.g)
		"sendlater":
			var what = await _eval(ctx, st[1])
			var to = m.me
			if st[2] != null:
				if st[2][0] == "obj":
					to = await object(ctx, st[2][1], false)
				else:
					to = await _eval(ctx, st[2])
				if to == null:
					if not m.stopped:
						hz._error(m, hz._t("Cannot identify the object to send the message to", "sendでメッセージを送信するオブジェクトが分かりません"))
					return null
			var amount = await _eval(ctx, st[3])
			if m.stopped:
				return null
			if not hz._is_number(amount):
				hz._error(m, hz._t("The delay of send is not a number", "send の遅れが数ではありません"))
				return null
			var secs: float = hz.to_num(m, amount) * {"ms": 0.001, "tick": 1.0 / 60, "s": 1.0}[st[4]]
			# (the parameters' values now, with the sender's variables; one that cannot be read goes as it is written)
			var text: String = hz.str_of(what).strip_edges()
			var sp: int = text.find(" ")
			var params: Array = []
			if sp > 0:
				for v in hz._split_top(text.substr(sp + 1)):
					var e := parse_expression(v)
					if e[0] == "bad":
						params.append(v.strip_edges())
						continue
					hz._quiet += 1
					hz._quiet_failed = false
					var got = await _eval(ctx, e)
					hz._quiet -= 1
					params.append(v.strip_edges() if hz._quiet_failed else hz.str_of(got))
					hz._quiet_failed = false
			hz.result = str(hz.send_later(to, text.substr(0, sp) if sp > 0 else text, params, secs))
		"showcards":
			await hz.show_cards(m, await _eval(ctx, st[1]))
		"closewindow":
			await hz.close_window(m, await _eval(ctx, st[1]))
		"sendhc":
			await hz.send_to_hypercard(m, await _eval(ctx, st[1]), ctx.L, ctx.g)
		"do":
			var text = await _eval(ctx, st[1])
			return await do_text(m, hz.str_of(text), ctx.L, ctx.g)
		"global":
			for n in st[1]:
				if not (n in ctx.g):
					ctx.g.append(n)
		"delete":
			await delete(ctx, st[1])
		"delkey":
			var key = await _eval(ctx, st[1])
			var c: Array = st[2]
			var old = await _eval(ctx, c)
			if m.stopped:
				return null
			var changed = hz.delete_element(m, old, false, key)
			if changed != null:
				await store(ctx, c, "into", changed)
		"openfile":
			hz.result = hz.files.open_file(hz.str_of(await _eval(ctx, st[1])), st[2], st[3])
		"closefile":
			hz.result = hz.files.close_file(hz.str_of(await _eval(ctx, st[1])))
		"createfolder":
			# (OpenXTalk: the result is empty, or why it could not be made; TTalk)
			hz.result = "" if hz.files.create_folder(hz.str_of(await _eval(ctx, st[1]))) else "can't create folder"
		"deletefile":
			# (OpenXTalk: a file, or an empty folder; the result is empty, or "can't delete that file")
			var gone_name: String = hz.str_of(await _eval(ctx, st[1]))
			if m.stopped:
				return null
			hz.result = "" if hz.files.delete_path(gone_name) else "can't delete that file"
		"readfile":
			var name: String = hz.str_of(await _eval(ctx, st[1]))
			var at = null if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
			var until = null if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
			var count = null if st[4] == null else hz.str_of(await _eval(ctx, st[4]))
			if m.stopped:
				return null
			var got = hz.files.read_file(name, at, until, count)
			if got == null:
				hz._error(m, hz._t(hz.files.err[0], hz.files.err[1]))
				return null
			ctx.L["it"] = got
			hz.result = ""
		"writefile":
			var text: String = hz.str_of(await _eval(ctx, st[1]))
			var name: String = hz.str_of(await _eval(ctx, st[2]))
			var at = null if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
			if m.stopped:
				return null
			if not hz.files.write_file(text, name, at):
				hz._error(m, hz._t(hz.files.err[0], hz.files.err[1]))
				return null
			hz.result = ""
		"showmsg":
			hz.show_message(m, st[1])
		"show":
			var obj = null
			if st[2] is Array:
				var v = await _eval(ctx, st[2][1])
				obj = await object_of_value(ctx, v)
				if obj == null and not m.stopped:
					hz._error(m, hz._t("No such object: ", "そのオブジェクトはありません: ") + hz.str_of(v))
			else:
				obj = await object(ctx, st[2], false)
			if obj == null:
				return null
			if st[3] != null:
				hz.set_prop(m, obj, &"loc", await _items_values(ctx, await _eval(ctx, st[3])))
			hz.set_prop(m, obj, &"visible", st[1])
		"lockscreen":
			hz.lock_screen(m)
		"unlockscreen":
			var fx: Array = hz.effect_parts(st[1])
			await hz.unlock_screen(m, fx[0], fx[1], fx[2])
		"visual":
			var fx: Array = hz.effect_parts(st[1])
			hz.visual(m, fx[0], fx[1], fx[2])
		"beep":
			hz.beep(m, 1 if st[1] == null else await _eval(ctx, st[1]))
		"waitdialogue":
			if not hz.dialogue.refuses_wait(m):
				return await _run(ctx, st[1])
		"wait":
			await hz.wait(m, await _eval(ctx, st[1]), StringName(st[2]))
		"cancel":
			var id: String = hz.str_of(await _eval(ctx, st[1]))
			if not m.stopped:
				hz.cancel_later(id)
		"waituntil":
			while not m.stopped:
				var v: bool = hz.truth(m, await _eval(ctx, st[2]))
				if v == st[1]:
					break
				await hz.next_frame(m)
		"return":
			hz.result = "" if st[1] == null else await _eval(ctx, st[1])
		"playon":
			# (the line, with the channel and the fade it names: _play_channel)
			var channel = null if st[2] == null else await _eval(ctx, st[2])
			var fade := -1.0 if st[3] == null else hz.fade_seconds(m, await _eval(ctx, st[3]), st[4]) as float
			if m.stopped:
				return null
			var was: Dictionary = ctx.get("play", {})
			ctx.play = {"on": channel, "fade": fade}
			var r = await _run(ctx, st[1])
			ctx.play = was
			return r
		"play":
			var how := _play_how(ctx)
			var notes = "" if st[2] == null else await _eval(ctx, st[2])
			var tempo = 0 if st.size() < 4 or st[3] == null else await _eval(ctx, st[3])
			hz.play(m, await _eval(ctx, st[1]), notes, tempo, how.on, how.fade)
		"playstop":
			var how := _play_how(ctx)
			hz.play_stop(m, how.on, how.fade)
		"playloop":
			var named := _is_variable(ctx, "looping")
			var part = st[2] if named else st[1]
			if part != null and part[0] == "bad":
				hz._error(m, hz._t("Not in Godot yet: %s (%s)", "Godot ではまだ動きません: %s(%s)") % [str(st[3]).strip_edges(), part[1]])
			elif named:
				return await _run(ctx, part)
			elif part == null:
				var how := _play_how(ctx)
				hz.play_stop_looping(m, how.on, how.fade)
			else:
				var how := _play_how(ctx)
				hz.play_looping(m, await _eval(ctx, part), how.on, how.fade)
		"playanim":
			var who = await object(ctx, st[2], false)
			if m.stopped:
				return null
			if not (who is HZNode3D) or who.kind != HZNode3D.MODEL:
				hz._error(m, hz._t("play animation plays a model3D's animation", "play animation はモデル(model3D)のアニメーションを再生します"))
				return null
			var clip: String = "" if st[1] == null else hz.str_of(await _eval(ctx, st[1]))
			var e: String = who.play_animation(clip, st[3])
			if e != "":
				hz._error(m, e)
		"stopanim":
			var who = await object(ctx, st[1], false)
			if m.stopped:
				return null
			if not (who is HZNode3D) or who.kind != HZNode3D.MODEL:
				hz._error(m, hz._t("stop animation stops a model3D's animation", "stop animation はモデル(model3D)のアニメーションを止めます"))
				return null
			who.stop_animation()
		"stopwalk3d":
			var who = await _node3d_of(ctx, st[1])
			if m.stopped:
				return null
			if not (who is HZNode3D):
				hz._error(m, hz._t("stop walk3D stops a model3D", "stop walk3D で止められるのは model3D です"))
				return null
			HZWalk3D.stop(who)
		"walk3d":
			await _walk3d_run(ctx, st)
		"push3d":
			await _push3d_run(ctx, st)
		"lookat":
			await _lookat_run(ctx, st)
		"attach3d":
			await _attach3d_run(ctx, st)
		"create3d":
			await _create3d_run(ctx, st)
		"meshadd":
			await _mesh_add3d_run(ctx, st)
		"duplicate":
			var orig = null
			if st[1][0] == "obj":
				orig = await object(ctx, st[1][1], false)
			else:
				# (a value that holds an object's name, else a 3D node's)
				var v = await _eval(ctx, st[1][1])
				if not ctx.m.stopped:
					orig = await object_of_value(ctx, v)
				if orig == null and not ctx.m.stopped:
					orig = HZWords3D.node(hz, hz.str_of(v))
			if ctx.m.stopped:
				return null
			if orig is HZSprite:
				ctx.L["it"] = "sprite id " + str(hz.game.duplicate_sprite(orig).hz_id)
				return null
			if not (orig is HZNode3D):
				hz._error(ctx.m, hz._t("duplicate copies a model3D, camera3D or light3D", "duplicate で複製できるのは model3D・camera3D・light3D です"))
				return null
			var copy: HZNode3D = hz.duplicate_node3d(orig)
			if copy != null:
				ctx.L["it"] = hz.node_long_id(copy)
		"setpaneldata":
			# (the panel and the key, then the value: TTalk.panelDataSetCommand)
			var ref: Array = st[1]
			var pn = await _data_panel(ctx, ref[2])
			if pn == null:
				return null
			var dk: String = hz.str_of(await _eval(ctx, ref[1]))
			var dv = await _eval(ctx, st[2])
			if m.stopped:
				return null
			hz.set_panel_data(m, pn, dk, dv)
		"setshaderparam":
			var key: String = hz.str_of(await _eval(ctx, st[1]))
			var o = await object(ctx, st[2], false)
			var v = await _eval(ctx, st[3])
			if m.stopped:
				return null
			var e := HZNode3D.set_shader_param_of(o, key, hz.str_of(v))
			if e != "":
				hz._error(m, e)
			else:
				hz.changes.dirty = true
		"play3d":
			var who = await object(ctx, st[2], false)
			if m.stopped:
				return null
			if not (who is HZNode3D):
				hz._error(m, hz._t("play … at plays a sound from a model3D, camera3D or light3D", "play … at は model3D・camera3D・light3D から音を鳴らします"))
				return null
			var how := _play_how(ctx)
			if st[1] == null:
				hz.sound3d.stop(who, how.fade)
			else:
				hz.play_at(m, await _eval(ctx, st[1]), who, st[3], how.on, how.fade)
		"select":
			await _do_select(ctx, st[1], st[2])
		"find":
			var found: Array = await _find_args(ctx, st)
			if not found.is_empty():
				await hz.find_text(m, found[0], found[1], st[2], found[2], st[5])
		"sort":
			await _do_sort(ctx, st)
		"mark":
			await _do_mark(ctx, st)
		"push":
			var what = hz.card_at(m, &"this")
			if st[1] != null:
				what = await object(ctx, st[1], false)
			hz.push_card(m, what)
		"pushvalue":
			var v = await _eval(ctx, st[1])
			var named = await object_of_value(ctx, v)
			if named == null:
				named = hz.find_object(m, "card", "", "key", v, null, true)
			if named == null:
				named = hz.card_of_value(m, v)
			if named == null:
				hz._error(m, hz._t("No such card: ", "そのカードはありません: ") + hz.str_of(v))
				return null
			hz.push_card(m, named)
		"pop":
			var card = hz.pop_card(m)
			if st[2] == null:
				if card != null:
					await hz.go(m, card)
			else:
				# (the card's long id: card id 3001 of stack "…")
				await store(ctx, st[2], st[1], hz.get_prop(m, card, &"id", &"long") if card != null else "")
		"choose":
			hz.choose_tool(m, st[1])
		"choosex":
			var named: String = hz.str_of(await _eval(ctx, st[1])).strip_edges().to_lower()
			if m.stopped:
				return null
			hz.choose_tool(m, named if named.is_valid_int() or hz.tool_name(named) != "" else named + " tool")
		"convertnone":
			hz.result = ""
		"convert":
			var v = await _eval(ctx, st[1])
			var secs: Variant = HZDates.parse_for_convert(hz.str_of(v))
			if secs == null:
				# (HyperCard: no script error; the container stays as it was)
				hz.result = "Invalid date"
				return null
			var text: Variant = HZDates.format_all(int(secs), st[3])
			hz.result = ""
			await store(ctx, st[2] if not st[2].is_empty() else ["it"], "into", text)
		"click":
			# (click at "a,b": the items are values, HyperCard J-2.3)
			await hz.click_at(m, await _items_values(ctx, await _eval(ctx, st[1])), st[2])
		"drag":
			await hz.drag(m, await _items_values(ctx, await _eval(ctx, st[1])), await _items_values(ctx, await _eval(ctx, st[2])))
		"type":
			await hz.type_text(m, await _eval(ctx, st[1]), st[2])
		"builtin":
			await hz.builtin_command(m, st[1], st[2], ctx)
		"flash":
			var n: int = 3 if st[1] == null else hz.integer(m, await _eval(ctx, st[1]))
			await hz.wait(m, maxi(0, n) * 2, &"ticks")
		"spawn":
			await _do_spawn(ctx, st)
		"spawnpart":
			await _spawn_part_run(ctx, st)
		"shake":
			# (strength 8 pixels, 0.3 seconds, 25 times a second, no turn: the values in this order)
			var vals := [8.0, 0.3, 25.0, 0.0]
			var whats := ["strength", "time", "frequency", "rotation"]
			var at := [2, 3, 5, 6]
			for i in 4:
				if st[at[i]] == null:
					continue
				var t: String = hz.str_of(await _eval(ctx, st[at[i]])).strip_edges()
				if m.stopped:
					return null
				if not t.is_valid_float():
					hz._error(m, hz._t("shake needs a number for its %s", "shake の %s には数が要ります") % whats[i])
					return null
				vals[i] = t.to_float()
			if hz.this_card != null:
				hz.game.shake(st[1], vals[0], vals[1] / st[4], vals[2], vals[3])
		"stopshake":
			hz.game.stop_shaking(st[1])
		"dialogue":
			if st[1] == "stop":
				hz.dialogue.stop()
			elif st[1] == "advance":
				await hz.dialogue.advance(m, null if st[2] == null else await _eval(ctx, st[2]))
			else:
				var named: Variant = await _eval(ctx, st[2])
				var values: Array = []
				for v in st[3]:
					values.append(await _eval(ctx, v))
				var panel: Variant = null if st[4] == null else await _eval(ctx, st[4])
				var field: Variant = null if st[5] == null else await object(ctx, st[5], false)
				hz.dialogue.start(m, named, values, panel, field)
		"tween":
			await hz.tweens.run(ctx, st[1])
		"stoptween":
			await hz.tweens.run_stop(ctx, st)
		"walk2d":
			await hz.walks.run(ctx, st[1])
		"stopwalk2d":
			var who = null if st[1].is_empty() else await hz.tweens.object_of(ctx, st[1])
			if m.stopped:
				return null
			if who is HZSprite:
				hz.walks.stop(who)
			else:
				hz._error(m, hz._t("stop walk2D stops a sprite", "stop walk2D で止めるのはスプライトです"))
		"emit":
			var made = await hz.game.emit_statement(ctx, st)
			if made is String and made != "":
				hz._error(m, made)
		"emitter3d":
			var e = await object(ctx, st[2], false)
			if m.stopped:
				return null
			if not (e is HZNode3D and e.kind == HZNode3D.EMITTER):
				hz._error(m, hz._t("No such emitter3D", "その emitter3D はありません"))
				return null
			if st[1] == "start":
				e.particles().start()
			else:
				e.particles().stop(st[3])
		"emitter":
			var e = await object(ctx, st[2], false)
			if m.stopped:
				return null
			if not (e is HZEmitter2D):
				hz._error(m, hz._t("No such emitter2D", "その emitter2D はありません"))
				return null
			if st[1] == "start":
				e.start()
			else:
				e.stop()
		"reveal":
			var f = await object(ctx, st[1], false)
			if m.stopped:
				return null
			if not (f is HZField):
				hz._error(m, st[4])
				return null
			var speed := 0.0
			var from := 0
			for k in [2, 3]:
				if st[k] == null:
					continue
				var v: String = hz.str_of(await _eval(ctx, st[k])).strip_edges()
				if m.stopped:
					return null
				if not v.is_valid_float():
					hz._error(m, hz._t("reveal needs a number: %s", "reveal には数が要ります: %s") % v)
					return null
				if k == 2:
					speed = v.to_float()
					if not (speed > 0):
						hz._error(m, hz._t("%s must be above 0", "%s は 0 より大きくしてください") % "reveal")
						return null
				else:
					from = int(round(v.to_float()))
			f.reveal(speed, maxi(0, from))
		"pausegame":
			await hz.game.set_paused(true)
		"savegame":
			hz.result = hz.game.save_flush()
			return null
		"saveslot":
			var a: String = hz.str_of(await _eval(ctx, st[2]))
			var b: String = "" if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
			if m.stopped:
				return null
			var why: String = hz.game.delete_save_slot(a) if st[1] == "delete" else hz.game.copy_save_slot(a, b)
			if why != "":
				hz._error(m, why)
		"setsave":
			var nm: String = "" if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
			var v: String = hz.str_of(await _eval(ctx, st[3]))
			if m.stopped:
				return null
			var why := ""
			match st[1]:
				"savedvalue":
					why = hz.game.set_saved_value(nm, v)
				"savedata":
					why = hz.game.set_save_data(v)
				"saveslot":
					why = hz.game.set_save_slot(v)
			if why != "":
				hz._error(m, why)
		"delspawned":
			await hz.game.delete_spawned()
		"delgroup":
			var g: String = hz.str_of(await _eval(ctx, st[1]))
			if not m.stopped:
				await hz.game.delete_group(g)
		"createmenu":
			hz.create_menu(m, await _eval(ctx, st[1]))
		"createpart":
			await _create_part(ctx, st)
		"create2d":
			await _create2d_run(ctx, st)
		"copypanel":
			var src = await object(ctx, st[1], false)
			if m.stopped:
				return null
			if not (src is HZPanel):
				hz._error(m, hz._t("Cannot identify the panel to copy", "コピーするパネルがわかりません"))
				return null
			var dest = (src as HZPanel).get_parent()
			if st[2] != null:
				dest = await object(ctx, st[2], false)
				if m.stopped or dest == null:
					return null
			var made = hz.copy_panel(m, src, dest)
			if made != null:
				ctx.L["it"] = hz._long_id(made)
		"createemitter":
			var nm: String = "" if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
			var preset_name: String = "" if st[3] == null else hz.str_of(await _eval(ctx, st[3]))
			if m.stopped:
				return null
			var cd: HZCard = hz.this_card
			var owner: Node = hz.background_of() if st[1] else cd
			if cd == null or owner == null:
				hz._error(m, hz._t("Cannot create an emitter2D here", "ここには emitter2D を作れません"))
				return null
			var made = hz.game.create_emitter(owner, nm, preset_name)
			if made is String:
				hz._error(m, made)
				return null
			ctx.L["it"] = ("bkgnd" if st[1] else "card") + " emitter2D id " + str(made.hz_id)
		"resetmenubar":
			hz.menus_model.reset()
		"resetprinting":
			hz.reset_printing()
		"resetpaint":
			hz.reset_paint()
		"cmd":
			var args: Array = []
			for a in st[2]:
				args.append(await _eval(ctx, a))
			await hz.command(m, StringName(st[1]), args)
		"listverb":
			if st[7] != null and hz.has_command_handler(m, StringName(st[1])):
				var args: Array = []
				for a in st[7]:
					args.append(await _eval(ctx, a))
				await hz.command(m, StringName(st[1]), args)
			else:
				await _list_verb(ctx, st)
		"bad":
			hz._error(m, hz._t("Not in Godot yet: ", "Godot ではまだ動きません: ") + str(st[1]))
	return null


## split, filter, combine (the statement read as "listverb"): TTalk.oxtSplitFilter
func _list_verb(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var verb: String = st[1]
	var row: String = hz.str_of(await _eval(ctx, st[4]))
	var col = null if st[5] == null else hz.str_of(await _eval(ctx, st[5]))
	if m.stopped:
		return
	var value = _get_var(ctx, st[2], "")
	var text: String = "" if typeof(value) == TYPE_STRING_NAME else hz.str_of(value)
	match verb:
		"combine":
			if not HZCollection.is_collection(text):
				return
			_set_var(ctx, st[2], _combine(HZCollection.decode(text), row, col))
		"split":
			var dict := HZCollection.new_dictionary()
			if text != "" and row != "":
				var rows := text.split(row, true)
				for i in rows.size():
					if col == null or col == "":
						dict.entries[str(i + 1)] = rows[i]
					else:
						var inner := HZCollection.new_dictionary()
						var cols: PackedStringArray = rows[i].split(col, true)
						for j in cols.size():
							inner.entries[str(j + 1)] = cols[j]
						dict.entries[str(i + 1)] = HZCollection.encode(inner)
			_set_var(ctx, st[2], "" if dict.entries.is_empty() else HZCollection.encode(dict))
		"filter":
			# (* any run of characters, ? one, the rest as it is, without case, the whole line)
			var re := "(?is)^"
			for ch in row:
				re += ".*" if ch == "*" else ("." if ch == "?" else (("\\" + ch) if ch in "\\^$.|+()[]{}" else ch))
			var pat := RegEx.create_from_string(re + "$")
			var keep: bool = st[3] == "with"
			var out := PackedStringArray()
			if text != "":
				for line in text.split("\n", true):
					if (pat.search(line) != null) == keep:
						out.append(line)
			_set_var(ctx, st[6] if st[6] != "" else st[2], "\n".join(out))


## combine's text of a collection: the elements by key order (numbers first as numbers), a nested one by the column
static func _combine(c: Dictionary, row: String, col: Variant) -> String:
	var values: Array = []
	if c.a:
		values = (c.items as Array).duplicate()
	else:
		var keys: Array = (c.entries as Dictionary).keys()
		keys.sort_custom(func(a, b) -> bool:
			var na := str(a).is_valid_float()
			var nb := str(b).is_valid_float()
			if na and nb:
				return str(a).to_float() < str(b).to_float()
			return str(a) < str(b))
		for k in keys:
			values.append(c.entries[k])
	var out := PackedStringArray()
	for v in values:
		out.append(_combine(HZCollection.decode(v), col, null) if col != null and HZCollection.is_collection(v) else str(v))
	return row.join(out)


## spawn sprite / emitter2D (the statement _spawn read): the name, the place, then what it is made from, as HyperZebra
## evaluates them; it is the new one, which gets spawned
func _do_spawn(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var game: HZGame = hz.game
	if st[1] == "emitter3d":
		await _spawn_emitter3d(ctx, st)
		return
	var nm: String = "" if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
	if st[1] == "emitter2d":
		await _spawn_emitter(ctx, st, nm)
		return
	var at = null if st[6] == null else hz.str_of(await _eval(ctx, st[6]))
	if m.stopped:
		return
	var cd: HZCard = hz.this_card
	if cd == null:
		hz._error(m, hz._t("Cannot create a sprite here", "ここにはスプライトを作れません"))
		return
	var owner: Node = hz.background_of() if st[7] and hz.background_of() != null else cd
	var from_what := ""
	if st[3] != "":
		from_what = hz.str_of(await _eval(ctx, st[4]))
		if m.stopped:
			return
	var tid := 0
	if st[3] == "template2d":
		var ref := ("id " if st[5] else "") + from_what
		tid = game.template_id_of(ref)
		if tid == 0:
			hz._error(m, hz._t("No such template2D: ", "その template2D はありません: ") + ref)
			return
	var sp := game.spawn_sprite(owner, nm, tid)
	if sp == null:
		hz._error(m, hz._t("Too many things spawned (%d)", "生成物が多すぎます（%d）") % game.spawn_limit())
		return
	if st[3] in ["icon", "animation"]:
		sp.set_property(st[3], from_what)
	if at != null:
		var why = sp.set_property("loc", at)
		if why is String and why != "":
			hz._error(m, why)
			return
	ctx.L["it"] = "sprite id " + str(sp.hz_id)
	await hz._system(sp, &"spawned", [])
	await hz.states.spawned(sp) # (enterState with its template's state: STATE-MACHINE-SPEC-ja.md §3.2)


## spawn button, field or shape (TTalk.spawnCommand): it is the new one ("card button id 12"), which gets spawned
func _spawn_part_run(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var usage: String = hz._t("Use spawn button|field|shape [name] [from <part>] [at x,y]",
		"spawn button|field|shape [name] [from <part>] [at x,y] の形で書いてください")
	var nm: String = "" if st[2] == null else hz.str_of(await _eval(ctx, st[2]))
	var at = null if m.stopped or st[4] == null else hz.str_of(await _eval(ctx, st[4]))
	if m.stopped:
		return
	if hz.this_card == null:
		hz._error(m, hz._t("Cannot create a sprite here", "ここにはスプライトを作れません"))
		return
	var src = null
	if st[3] != null:
		src = null if st[3].is_empty() else await hz.tweens.object_of(ctx, st[3])
		if m.stopped:
			return
		var from = hz.node_of(src)
		if not (from is HZButton and st[1] == "button" or from is HZField and st[1] == "field" or from is HZShape and st[1] == "shape"):
			hz._error(m, usage)
			return
	var p: HZPart = hz.spawn_part(m, st[1], src, nm)
	if p == null:
		hz._error(m, hz._t("Too many things spawned (%d)", "生成物が多すぎます（%d）") % hz.game.spawn_limit())
		return
	if at != null:
		var xy: PackedFloat64Array = hz._numbers(at)
		if xy.size() < 2:
			hz._error(m, usage)
			return
		hz.set_prop(m, p, &"loc", "%d,%d" % [floori(xy[0] + 0.5), floori(xy[1] + 0.5)])
	ctx.L["it"] = hz._type_word(p) + " id " + str(p.hz_id)
	await hz._system(p, &"spawned", [])


## select: a chunk of a field, its text, before or after them, empty
func _do_select(ctx: Dictionary, where: String, what: Array) -> void:
	var m: HZMessage = ctx.m
	match what[0]:
		"empty":
			await hz.select_text(m, null, 0, 0)
		"part":
			await hz.select_text(m, null, 0, 0)
		"text", "textvalue":
			var obj = await object(ctx, what[1], false) if what[0] == "text" else await object_of_value(ctx, await _eval(ctx, what[1]))
			if obj == null:
				if what[0] == "textvalue" and not m.stopped:
					hz._error(m, hz._t("No such field: ", "そのフィールドはありません: ") + hz.str_of(await _eval(ctx, what[1])))
				return
			var n: int = hz.text_of(m, obj).length()
			if where == "before":
				await hz.select_text(m, obj, 0, 0)
			elif where == "after":
				await hz.select_text(m, obj, n, n)
			else:
				await hz.select_text(m, obj, 0, n)
		"chunk":
			# select line N of a pop-up button: its chosen line (HyperZebra's TTalk select: buttons only by line)
			if what[4][0] == "obj":
				var bobj = await object(ctx, what[4][1], false)
				if bobj is HZButton:
					if str(what[1]) != "line" or what[3] != null:
						hz._error(m, hz._t("Buttons can only be selected by line", "ボタンはlineでのみ選択できます"))
						return
					var n: int = hz.chunk_number(m, await _index(ctx, what[2]))
					if n < 0:
						n = HZChunks._ordinal(n, &"line", hz.text_of(m, bobj), hz._idel(), hz._rng)
					if bobj.style_name() == "popup" and not m.stopped:
						bobj.selected_line = n
					return
			var inner: Array = what
			while inner[0] == "chunk":
				inner = inner[4]
			if inner[0] != "obj":
				# (a chunk of a variable: nothing to select, no error, as HyperZebra)
				await hz.select_text(m, null, 0, 0)
				return
			if what[3] == null and what[4][0] == "obj" and not (what[2] is Array and what[2][0] == "ord"):
				# (select line 0 of a field, line empty: an empty selection at its start, char 1 to 0; HyperZebra)
				var n0: int = hz.chunk_number(m, await _index(ctx, what[2]))
				if n0 < 1 and not m.stopped:
					var fobj = await object(ctx, what[4][1], false)
					if fobj != null:
						await hz.select_text(m, fobj, 0, 0)
					return
			var sp = await chunk_span(ctx, what)
			if sp == null:
				return
			var a: int = sp[1]
			var b: int = sp[2]
			if where == "before":
				b = a
			elif where == "after":
				a = b
			await hz.select_text(m, sp[0], a, b)
		"named":
			var ref: String = hz.str_of(await _eval(ctx, what[1])).strip_edges()
			if names_ref(ref):
				await run(m, "select " + (where + " " if where != "" else "") + ref, ctx.L, ctx.g)
		"var", "it":
			# select sc: the chunk or field a variable names ("char 2 to 4 of card field 2")
			var ref: String = hz.str_of(await _eval(ctx, what)).strip_edges()
			var first: String = ref.get_slice(" ", 0).to_lower()
			if HZChunks.kind_of(first) != &"" or PART_WORDS.has(first) or LAYER_WORDS.has(first) or ORDINALS.has(first) or first in ["text", "last", "middle"]:
				await run(m, "select " + (where + " " if where != "" else "") + ref, {})
			else:
				hz._error(m, hz._t("Not in Godot yet: select this", "Godot ではまだ選べません"))
		_:
			hz._error(m, hz._t("Not in Godot yet: select this", "Godot ではまだ選べません"))


## Where a chunk of a field is: [the field, from, to) in its text, chunks of chunks added up; null when not of a field
func chunk_span(ctx: Dictionary, c: Array) -> Variant:
	var m: HZMessage = ctx.m
	var inner: Array = c[4]
	var base: Array
	if inner[0] == "chunk":
		var sp = await chunk_span(ctx, inner)
		if sp == null:
			return null
		base = sp
	elif inner[0] == "obj":
		var obj = await object(ctx, inner[1], false)
		if obj == null:
			return null
		base = [obj, 0, hz.text_of(m, obj).length()]
	else:
		hz._error(m, hz._t("Expected a field here", "ここにはフィールドが要ります"))
		return null
	var text: String = hz.text_of(m, base[0]).substr(base[1], base[2] - base[1])
	var from = await _index(ctx, c[2])
	var to = from if c[3] == null else await _index(ctx, c[3])
	var a: int = hz.chunk_number(m, from)
	var b: int = a if c[3] == null else hz.chunk_number(m, to)
	var r: Array = HZChunks.span(StringName(c[1]), a, b, c[3] != null, text, hz._idel(), hz._rng)
	return [base[0], base[1] + r[0], base[1] + r[1]]


func _do_sort(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var descending: bool = st[4] == "descending"
	var how: String = st[5]
	var by = st[6]
	if st[1]:
		await hz.sort_cards(m, ctx, self, descending, how, by, st[7], st[8])
		return
	var target: Array = st[3]
	var old = await _eval(ctx, target)
	if typeof(old) == TYPE_STRING_NAME or (target[0] == "var" and not ctx.L.has(target[1]) and _member(ctx, target[1]) == &"" and not (target[1] in ctx.g)):
		# (a variable never put into is empty to sort, not its name: HyperZebra, probes E Err SortUnset, A Sort Unassigned S1)
		old = ""
	var kind := StringName(st[2])
	var items: Array = hz.chunks(m, old, kind)
	var keys: Array = []
	for it_value in items:
		if by == null:
			keys.append(it_value)
		else:
			ctx.L["each"] = it_value
			keys.append(await _eval(ctx, by))
	var sorted: Array = hz.sort_values(m, items, keys, descending, how)
	var delim: String = {&"line": "\n", &"item": hz._idel(), &"word": " ", &"char": ""}[kind]
	var out := delim.join(PackedStringArray(sorted.map(func(x: Variant) -> String: return hz.str_of(x))))
	# (the delimiter that ends the text stays at its end: "b,a," sorts to "a,b,", HyperZebra's)
	if (kind == &"line" or kind == &"item") and delim != "" and hz.str_of(old).ends_with(delim):
		out += delim
	await store(ctx, target, "into", out)


func _do_mark(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var on: bool = st[1]
	match st[2]:
		"all":
			hz.mark_all(m, on)
		"one":
			var card = await object(ctx, st[3], false)
			if card != null:
				hz.set_prop(m, card, &"marked", on)
		"where":
			# each card in turn shown to the condition, as HyperCard does without drawing. A card the condition cannot be
			# evaluated on is left alone (HyperCard J-2.3, probe AR Mark Where: a bg field only one background has marks
			# those cards); when no card could take it, the condition itself is wrong: its error (HyperZebra's markCards)
			var here: int = hz.card_index
			var evaluated := false
			var first_fail := -1
			var was_failed: bool = hz._quiet_failed
			for i in hz.stack.data.card_ids.size():
				hz.show_for_eval(i)
				hz._quiet += 1
				hz._quiet_failed = false
				var r = await _eval(ctx, st[3])
				var failed: bool = hz._quiet_failed
				hz._quiet -= 1
				if m.stopped:
					break
				if failed:
					if first_fail < 0:
						first_fail = i
					continue
				evaluated = true
				var v: bool = hz.truth(m, r)
				if m.stopped:
					break
				if v:
					hz.set_prop(m, {"card": hz.stack.data.card_ids[i]}, &"marked", on)
			hz._quiet_failed = was_failed
			if not evaluated and first_fail >= 0 and not m.stopped:
				hz.show_for_eval(first_fail)
				await _eval(ctx, st[3])
			hz.show_for_eval(here)
		"finding":
			var found: Array = await _find_args(ctx, st[3])
			if not found.is_empty():
				hz.mark_found(m, on, found[0], found[1], found[2])


## A find node's text, kind of search and field (a find field spec looked up on each card, an object, or null); empty when
## an error stopped it
func _find_args(ctx: Dictionary, st: Array) -> Array:
	var m: HZMessage = ctx.m
	var text = await _eval(ctx, st[3])
	var mode: Variant = st[1]
	if mode is Array:
		# (find theType theText: the kind of search a variable holds)
		var held: String = hz.str_of(await _eval(ctx, mode)).strip_edges().to_lower()
		mode = {"words": "word", "characters": "chars"}.get(held, held)
		if not (mode in ["whole", "string", "word", "chars", "normal"]):
			hz._error(m, hz._t("Not a kind of find: ", "検索の種類ではありません: ") + held)
			return []
	var field = null
	if st[4] is Array:
		field = await object_of_value(ctx, await _eval(ctx, st[4]))
		if field == null:
			if not m.stopped:
				hz._error(m, hz._t("No such field: ", "そのフィールドはありません: ") + hz.str_of(await _eval(ctx, st[4])))
			return []
	elif st[4] != null and st[4].type == "field" and st[4].get("parent") == null and st[4].by in ["key", "name", "id"]:
		# find … in [card|bg] field <name|number|id>: the field is looked up on each card searched, so a field this
		# card does not have is searched on the cards that have it (HyperZebra's FindFieldSpec; HyperCard J-2.3: find "x"
		# in bg fld "Note" from a card of another background goes to the card whose Note has it). Field alone: a bg field
		var key = st[4].key
		if key is Array:
			key = await _eval(ctx, key)
		var value: String = hz.str_of(key).strip_edges()
		var kind := "id" if st[4].by == "id" else ("number" if st[4].by != "name" and value.is_valid_int() else "name")
		field = {"find_spec": true, "bg": st[4].layer != "card", "kind": kind, "value": value}
	elif st[4] != null:
		field = await object(ctx, st[4], false)
		if field == null:
			return []
	if m.stopped:
		return []
	return [hz.str_of(text), mode, field]


## A container as a value (add 1 to x reads x)
func _as_value(c: Array) -> Array:
	return c


## put v into / after / before a container
func store(ctx: Dictionary, c: Array, prep: String, v: Variant, partly: bool = false) -> void:
	var m: HZMessage = ctx.m
	match c[0]:
		"named":
			var ref: String = hz.str_of(await _eval(ctx, c[1])).strip_edges()
			if not names_ref(ref):
				hz._error(m, hz._t("Can't put into ", "そこには入れられません: ") + ref)
				return
			ctx.L["__hz_put"] = v
			await run(m, "put __hz_put " + prep + " " + ref, ctx.L, ctx.g)
			ctx.L.erase("__hz_put")
		"var":
			var old = _get_var(ctx, c[1], "") if prep != "into" else ""
			if prep != "into" and not (c[1] in ctx.g) and not _put_into(ctx, c[1]):
				old = ""
			_set_var(ctx, c[1], v if prep == "into" else hz.place(old, StringName(prep), v))
		"it":
			var old = ctx.L.get("it", "")
			if typeof(old) == TYPE_STRING_NAME:
				old = ""
			ctx.L["it"] = v if prep == "into" else hz.place(old, StringName(prep), v)
		"elemc":
			var root: Array = c[1]
			var base = ctx.L.get("it", "") if root[0] == "it" else _get_var(ctx, root[1], "")
			if root[0] == "var" and not (root[1] in ctx.g) and not _put_into(ctx, root[1]):
				base = ""
			var keys: Array = []
			for k in c[2]:
				keys.append(await _eval(ctx, k))
			if m.stopped:
				return
			var changed = hz.put_element(m, base, keys, v, prep)
			if changed == null:
				return
			if root[0] == "it":
				ctx.L["it"] = changed
			else:
				_set_var(ctx, root[1], changed)
		"paneldata":
			var pn = await _data_panel(ctx, c[2])
			if pn == null:
				return
			var dk: String = hz.str_of(await _eval(ctx, c[1]))
			if m.stopped:
				return
			hz.set_panel_data(m, pn, dk, v if prep == "into" else hz.place(hz.panel_data(pn, dk), StringName(prep), v))
		"url":
			var address: String = hz.str_of(await _eval(ctx, c[1]))
			if m.stopped:
				return
			if prep == "before" or not hz.files.store_url_file(address, hz.str_of(v), prep == "after"):
				var e: Array = hz.files.err if prep != "before" else ["Can't put into that", "そこには入れられません"]
				hz._error(m, hz._t(e[0], e[1]))
				return
			hz.result = ""
		"msg" when c.size() < 2 and ctx.L.has("msg"):
			var old = ctx.L["msg"]
			ctx.L["msg"] = v if prep == "into" else (hz.cat(old, v) if prep == "after" else hz.cat(v, old))
		"msg":
			var old: String = hz.message_text()
			hz.put_message(m, v if prep == "into" else (old + hz.str_of(v) if prep == "after" else hz.str_of(v) + old))
		"selection":
			hz.put_selection(m, v, prep)
		"clipboard":
			var was: String = hz.str_of(hz.fn(m, &"clipboard", []))
			hz.set_clipboard(v if prep == "into" else (was + hz.str_of(v) if prep == "after" else hz.str_of(v) + was))
		"refof":
			var ref: String = await _ref_of(ctx, c)
			if m.stopped:
				return
			if ref == "":
				hz._error(m, hz._t("Can't put into nothing (%s is empty)", "%s が空なので入れられません") % c[1])
				return
			await run(m, "put hz_value " + prep + " " + ref, {"hz_value": v})
		"obj":
			var obj = await object(ctx, c[1], false)
			if obj == null:
				return
			if obj is Dictionary and obj.has("hzmenu"):
				hz.put_menu(m, obj, v, prep, null)
				return
			if prep == "into":
				hz.set_text(m, obj, v, partly)
			else:
				var old: String = hz.text_of(m, obj)
				hz.set_text(m, obj, old + hz.str_of(v) if prep == "after" else hz.str_of(v) + old, true)
		"chunk":
			var inner: Array = c[4]
			var old = await _eval(ctx, inner)
			if inner[0] == "var" and not ctx.L.has(inner[1]) and _member(ctx, inner[1]) == &"" and not (inner[1] in ctx.g):
				# (put "x" after word 2 of a variable never put into: from empty, not its name; HyperZebra, probe E UnsetVars)
				old = ""
			var from = await _index(ctx, c[2])
			var to = from if c[3] == null else await _index(ctx, c[3])
			if m.stopped:
				return
			var whole: String
			if inner[0] == "chunk" and await _past_end(ctx, inner):
				# past the end of the line or item around it: the value goes there as it is (padsOuterOnly)
				whole = hz.str_of(v)
			else:
				whole = hz.put_chunk(m, old, StringName(c[1]), from, to, StringName(prep), v)
			await store(ctx, inner, "into", whole, true)
		_:
			hz._error(m, hz._t("Can't put into that", "そこには入れられません"))


## Is a chunk node's line or item past the end of its text
func _past_end(ctx: Dictionary, c: Array) -> bool:
	if not (c[1] in ["line", "item"]):
		return false
	var text = await _eval(ctx, c[4])
	var from = await _index(ctx, c[2])
	return hz.past_end(ctx.m, text, StringName(c[1]), from)


## delete a chunk of a container, a part, a variable
func delete(ctx: Dictionary, c: Array) -> void:
	var m: HZMessage = ctx.m
	match c[0]:
		"chunk":
			var inner: Array = c[4]
			var old = await _eval(ctx, inner)
			var from = await _index(ctx, c[2])
			var to = from if c[3] == null else await _index(ctx, c[3])
			if m.stopped:
				return
			await store(ctx, inner, "into", hz.delete_chunk(m, old, StringName(c[1]), from, to), true)
		"obj":
			var obj = await object(ctx, c[1], false)
			if obj != null and c[1].type in ["me", "target"] and (hz.node_of(obj) is HZButton or hz.node_of(obj) is HZField):
				# (delete me, delete the target: a button or field stays, what is in it goes, as put empty into it does; TTalk's
				# delete takes a part away only by its own words, card button 3)
				hz.set_text(m, obj, "")
			elif obj != null and c[1].type != "target":
				await hz.delete_object(m, obj)
		"named":
			var ref: String = hz.str_of(await _eval(ctx, c[1])).strip_edges()
			if names_ref(ref):
				await run(m, "delete " + ref, ctx.L, ctx.g)
			else:
				hz._error(m, hz._t("Can't delete that", "それは消せません"))
		"var":
			# delete v: the chunk v names ("line 1 of card field 2", the clickLine's value), or the sprite (delete other in
			# spriteHit: HyperZebra's isSpriteDescriptor), v kept; else v is emptied (a part named in it stays, as HyperCard 2.4)
			var held = _get_var(ctx, c[1], "")
			if typeof(held) != TYPE_STRING_NAME and (is_chunk_descriptor(hz.str_of(held)) or is_sprite_descriptor(hz.str_of(held))):
				await run(m, "delete " + hz.str_of(held).strip_edges(), ctx.L, ctx.g)
			else:
				ctx.L.erase(c[1])
		"it":
			# (delete it after spawn sprite / create sprite: that sprite, as a variable's)
			var held_it = ctx.L.get("it", "")
			if typeof(held_it) != TYPE_STRING_NAME and is_sprite_descriptor(hz.str_of(held_it)):
				await run(m, "delete " + hz.str_of(held_it).strip_edges(), ctx.L, ctx.g)
			else:
				ctx.L["it"] = ""
		"msg":
			hz.put_message(m, "")
		"selection":
			hz.put_selection(m, "", "into")
		"refof":
			# delete the foundLine: the chunk it names
			var ref: String = await _ref_of(ctx, c)
			if ref != "":
				await run(m, "delete " + ref, {})
		_:
			hz._error(m, hz._t("Can't delete that", "それは消せません"))
