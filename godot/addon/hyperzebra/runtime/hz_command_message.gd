class_name HZCommandMessage
extends RefCounted
## A built-in command taken by a script handler of the same name (on answer, on go, on set…): the params HyperZebra gives
## it (HyperZebra's BuiltinCommandMessage, measured in HyperCard J-2.3). HyperCard parses the command first and sends the
## parts it parsed: answer "Q" with "A" → normal,Q,with,A (the params: answer normal "Q" with "A"); go to card 2 → the
## card's long id; show cd btn 1 at 10,20 → card button "Run All",at,10,20; set the loc of cd btn 1 to 10,20 →
## loc,of,card button "Run All",to,10,20; choose button tool → tool,2; get, play, visual… → no params. A command not in
## the built-in syntax (convert t,"d->s") goes as the comma-separated values.

## Commands HyperCard sends without params
const NO_PARAMS := ["get", "play", "print", "type", "speak", "reply", "visual", "unlock", "push", "pop", "wait", "add",
	"subtract", "multiply", "divide", "sort", "select", "click", "drag", "create", "delete", "copy", "edit", "enable",
	"disable", "export", "import", "mark", "unmark", "read", "write", "request", "save", "convert", "tabkey", "returnkey",
	"enterkey", "help"]
## Commands whose syntax has no comma of its own (a comma: the plain message)
const NO_COMMA := ["answer", "ask", "find", "go", "lock", "unlock", "choose", "reset", "convert", "start", "stop",
	"arrowkey", "beep", "dial", "add", "subtract", "multiply", "divide", "copy", "help", "push", "pop", "wait", "edit", "save",
	"create", "delete", "mark", "unmark", "export", "import", "read", "write", "request"]
## The word each of these needs (without it: the plain message)
const NEEDS := {"add": "to", "subtract": "from", "multiply": "by", "divide": "by", "convert": "to", "copy": "to"}
## HyperCard's tool numbers (choose button tool → tool,2)
const TOOLS := ["browse", "button", "field", "select", "lasso", "pencil", "brush", "eraser", "line", "spray", "rectangle",
	"round rect", "bucket", "oval", "curve", "text", "regular polygon", "polygon"]

var hz
var talk
var m: HZMessage
var locals: Dictionary
var globals: Array
var t: Array = []
## [value, quoted] of each param
var parts: Array = []
## A part could not be read: the plain message
var failed := false


## [the message's name as written, its params, "the params" (null: the plain message's own)]
func build(p_hz, p_talk, p_m: HZMessage, src: String, p_locals: Dictionary, p_globals: Array) -> Array:
	hz = p_hz
	talk = p_talk
	m = p_m
	locals = p_locals
	globals = p_globals
	t = talk.tokens(src)
	var name: String = str(t[0][1])
	var cmd := name.to_lower()
	var form: int = hz.name_form
	var made := false
	if not _plain_message(cmd):
		made = await _parse(cmd, form)
	hz.name_form = 0
	if not made or failed:
		return [name, await _plain_values(), null]
	var params: Array = []
	var text := name
	for i in parts.size():
		var p: Array = parts[i]
		params.append(p[0])
		text += "," if i > 0 and p[1] and parts[i - 1][1] else " "
		text += ("\"" + str(p[0]) + "\"") if p[1] else str(p[0])
	return [name, params, text]


func _end() -> int:
	return t.size() - 1


func _is_word(i: int, w: String) -> bool:
	return i >= 1 and i < t.size() and t[i][0] == "w" and t[i][2] == w


## The first word w at parenthesis depth 0 in from..to, else -1
func _find(from: int, to: int, w: String) -> int:
	var depth := 0
	for i in range(from, mini(to, _end()) + 1):
		if t[i][0] == "o" and t[i][1] == "(":
			depth += 1
		elif t[i][0] == "o" and t[i][1] == ")":
			depth -= 1
		elif depth == 0 and _is_word(i, w):
			return i
	return -1


func _find_last(from: int, to: int, w: String) -> int:
	var depth := 0
	var found := -1
	for i in range(from, mini(to, _end()) + 1):
		if t[i][0] == "o" and t[i][1] == "(":
			depth += 1
		elif t[i][0] == "o" and t[i][1] == ")":
			depth -= 1
		elif depth == 0 and _is_word(i, w):
			found = i
	return found


func _find_comma(from: int, to: int) -> int:
	var depth := 0
	for i in range(from, mini(to, _end()) + 1):
		if t[i][0] != "o":
			continue
		if t[i][1] == "(":
			depth += 1
		elif t[i][1] == ")":
			depth -= 1
		elif depth == 0 and t[i][1] == ",":
			return i
	return -1


## The words from..to as written
func _source(from: int, to: int) -> String:
	var out := PackedStringArray()
	for i in range(from, mini(to, _end()) + 1):
		out.append(("\"" + str(t[i][1]) + "\"") if t[i][0] == "s" else str(t[i][1]))
	return " ".join(out)


## The value of from..to; a list (10,20 / x,x+1) is each item's value, joined by commas
func _value(from: int, to: int) -> String:
	if from > to:
		return ""
	var c := _find_comma(from, to)
	if c >= 0:
		var out := ""
		while true:
			out += await _value(from, to if c < 0 else c - 1)
			if c < 0:
				break
			out += ","
			from = c + 1
			c = _find_comma(from, to)
		return out
	var was: bool = hz._quiet_failed
	hz._quiet += 1
	hz._quiet_failed = false
	var v: Variant = await talk.evaluate(m, _source(from, to), locals, globals)
	var bad: bool = hz._quiet_failed
	hz._quiet -= 1
	hz._quiet_failed = was
	if bad:
		failed = true
		return ""
	return hz.str_of(v)


## The values of the plain message: each comma-separated part, the words as written when they are no expression
func _plain_values() -> Array:
	var out: Array = []
	var n := _end()
	var from := 1
	while from <= n:
		var c := _find_comma(from, n)
		var to := n if c < 0 else c - 1
		failed = false
		var v := await _value(from, to)
		out.append(_source(from, to) if failed else v)
		if c < 0:
			break
		from = c + 1
	return out


func _kw(v: String) -> void:
	parts.append([v, false])


func _q(v: String) -> void:
	parts.append([v, true])


func _plain_message(cmd: String) -> bool:
	var n := _end()
	if cmd == "help":
		return n >= 1
	if cmd in NO_COMMA and _find_comma(1, n) > 0:
		return true
	# (unlock withjDissolve, JokerSystem's own effects: the words go as they are)
	if (cmd == "lock" or cmd == "unlock") and n >= 1 and not (_is_word(1, "screen") or _is_word(1, "messages")
			or _is_word(1, "recent") or _is_word(1, "error")):
		return true
	var need: String = NEEDS.get(cmd, "")
	return need != "" and _find(1, n, need) < 0


func _parse(cmd: String, form: int) -> bool:
	var n := _end()
	if cmd in NO_PARAMS:
		return true
	match cmd:
		"answer":
			await _answer()
		"ask":
			await _ask()
		"find":
			await _find_cmd()
		"open", "close":
			await _open_close(cmd == "open")
		"go":
			await _go()
		"show", "hide":
			await _show_hide(cmd == "show", form)
		"lock", "reset":
			if n >= 1:
				_kw(_canonical(_source(1, n)))
		"choose":
			await _choose()
		"start", "stop":
			if not _is_word(1, "using"):
				return false
			_kw("using")
			_kw("stack")
			_q(await _value(3 if _is_word(2, "stack") else 2, n))
		"arrowkey", "beep":
			if n >= 1:
				_kw(await _value(1, n))
		"set":
			if not await _set_cmd(form):
				return false
		"dial":
			var w := _find(1, n, "with")
			_kw(await _value(1, n if w < 0 else w - 1))
			if w > 0:
				_kw("with " + _source(w + 1, n))
		"debug":
			if n >= 1:
				_q(_source(1, n))
		_:
			# flash 2 / functionKey 3: the comma-separated values, quoted in the params
			var from := 1
			while from <= n:
				var c := _find_comma(from, n)
				_q(await _value(from, n if c < 0 else c - 1))
				if c < 0:
					break
				from = c + 1
	return true


## answer "Q" [with b1 [or b2 [or b3]]] / answer file|program "P" [of type t1 [or t2…]] / answer folder "F"
func _answer() -> void:
	var n := _end()
	var i := 1
	var style := "normal"
	if _is_word(1, "file") or _is_word(1, "folder") or _is_word(1, "program"):
		style = str(t[1][2])
		i = 2
	_kw(style)
	if style == "normal":
		var w := _find(i, n, "with")
		_q(await _value(i, n if w < 0 else w - 1))
		_kw("with")
		if w < 0:
			_q("OK")
		else:
			await _or_list(w + 1, n)
	else:
		var o := _find(i, n, "of")
		if o > 0 and not _is_word(o + 1, "type"):
			o = -1
		_q(await _value(i, n if o < 0 else o - 1))
		if o > 0:
			_kw("of type")
			await _or_list(o + 2, n)


func _or_list(from: int, to: int) -> void:
	while from <= to:
		var o := _find(from, to, "or")
		_q(await _value(from, to if o < 0 else o - 1))
		if o < 0:
			break
		from = o + 1


## ask [password [clear]|file] "Q" [with "D"]
func _ask() -> void:
	var n := _end()
	var i := 1
	var style := "normal"
	if _is_word(1, "password"):
		style = "password"
		i = 2
		if _is_word(2, "clear"):
			style = "password clear"
			i = 3
	elif _is_word(1, "file"):
		style = "file"
		i = 2
	_kw(style)
	var w := _find(i, n, "with")
	_q(await _value(i, n if w < 0 else w - 1))
	_kw("with")
	_q("" if w < 0 else await _value(w + 1, n))


## find [whole|chars|word|string|normal] [international] text [in field]
func _find_cmd() -> void:
	var n := _end()
	var i := 1
	var mode := "normal"
	for w in ["whole", "chars", "characters", "word", "words", "string", "normal"]:
		if _is_word(i, w):
			mode = "chars" if w == "characters" else ("word" if w == "words" else w)
			i += 1
			break
	if _is_word(i, "international"):
		i += 1
	_kw(mode + " international")
	var at_in := _find(i, n, "in")
	_q(await _value(i, n if at_in < 0 else at_in - 1))
	if at_in > 0:
		_kw("in " + _object_words(at_in + 1, n))


## in bg fld 1 → field 1, in cd fld "Log" → card field "Log" (the reference spelled out, unresolved)
func _object_words(from: int, to: int) -> String:
	var out := PackedStringArray()
	for k in range(from, mini(to, _end()) + 1):
		var w: String = str(t[k][1])
		if t[k][0] == "s":
			out.append(w if w.is_valid_float() and not w.begins_with("+") else "\"" + w + "\"")
			continue
		if t[k][0] == "n":
			out.append(w)
			continue
		var lw := w.to_lower()
		match lw:
			"cd":
				out.append("card")
			"bg", "bkgnd", "background":
				pass
			"fld":
				out.append("field")
			"btn":
				out.append("button")
			_:
				out.append(lw)
	return " ".join(out)


## open|close "x" [with "y"] / open|close file "x" / open|close printing / close window "x" / close card window
func _open_close(open: bool) -> void:
	var n := _end()
	if _is_word(1, "printing"):
		_kw("printing")
		for k in range(2, n + 1):
			_kw(str(t[k][1]).to_lower())
		return
	if open and _is_word(1, "report") and _is_word(2, "printing"):
		_kw("report")
		_kw("printing")
		var at_t := _find(3, n, "template")
		if at_t > 0:
			_kw("with")
			_kw("template")
			_q(await _value(at_t + 1, n))
		return
	if _is_word(1, "file"):
		_kw("file")
		var v := await _value(2, n)
		if open:
			_q(v)
		else:
			_kw(v)
		return
	if _is_word(1, "application"):
		_q("application \"" + await _value(2, n) + "\"")
		return
	if not open and _is_word(1, "card") and _is_word(2, "window") and n == 2:
		_kw("card window")
		return
	if not open and _is_word(1, "window"):
		_kw(_window_name(await _value(2, n)))
		return
	var w := _find(1, n, "with")
	_q(await _value(1, n if w < 0 else w - 1))
	if w > 0:
		_kw("with")
		_q(await _value(w + 1, n))


static func _window_name(name: String) -> String:
	var w := name.strip_edges().to_lower()
	if w in ["message", "msg", "message box", "message window", "msg box"]:
		return "message window"
	if w in ["tool", "tools"]:
		return "tool window"
	if w in ["pattern", "patterns"]:
		return "pattern window"
	return name


## go [to] <destination> [in a new window] [without dialog]: the card's long id, a relative card, or "unknown destination"
func _go() -> void:
	var n := _end()
	var extra: Array = []
	if n >= 2 and _is_word(n, "dialog") and _is_word(n - 1, "without"):
		extra.push_front("without dialog")
		n -= 2
	if n >= 4 and _is_word(n, "window") and _is_word(n - 1, "new") and _is_word(n - 2, "a") and _is_word(n - 3, "in"):
		extra.push_front("in a new window")
		n -= 4
	elif n >= 3 and _is_word(n, "window") and _is_word(n - 1, "new") and _is_word(n - 2, "in"):
		extra.push_front("in a new window")
		n -= 3
	_kw(await _destination(2 if _is_word(1, "to") else 1, n))
	for e in extra:
		_kw(e)


func _destination(from: int, to: int) -> String:
	if from > to:
		return "unknown destination"
	var count := to - from + 1
	var card_after := count == 2 and (_is_word(to, "card") or _is_word(to, "cd"))
	if count == 1 or card_after:
		if _is_word(from, "next"):
			return "next card"
		if _is_word(from, "prev") or _is_word(from, "previous"):
			return "previous card"
		if _is_word(from, "last"):
			return "last card"
		if _is_word(from, "recent") or _is_word(from, "back"):
			return "back"
		if _is_word(from, "forth"):
			return "forth"
	# (no Home stack in Godot)
	if count == 1 and _is_word(from, "home"):
		return "unknown destination"
	if _is_word(from, "stack") or _find(from, to, "stack") > 0 or _find(from, to, "marked") > 0:
		return "unknown destination"
	var ref := _source(from, to)
	if count == 1 and t[from][0] != "s" and not _is_word(from, "first") and not _is_word(from, "this"):
		ref = "card " + ref
	var was: bool = hz._quiet_failed
	hz._quiet += 1
	hz._quiet_failed = false
	var id: String = hz.str_of(await talk.evaluate(m, "the long id of " + ref, locals, globals))
	var bad: bool = hz._quiet_failed
	hz._quiet -= 1
	hz._quiet_failed = was
	return id if not bad and id.begins_with("card id") else "unknown destination"


## show|hide <object> [at loc] / menuBar / titleBar / msg / tool window / picture / bkgnd picture / [all|marked|N] cards
func _show_hide(show: bool, form: int) -> void:
	var n := _end()
	if n < 1:
		return
	if n == 1 and _is_word(1, "menubar"):
		_kw("menuBar")
		return
	if n == 1 and _is_word(1, "titlebar"):
		_kw("titleBar")
		return
	if _is_word(1, "msg") or _is_word(1, "message"):
		_kw("message window")
		return
	if n == 2 and _is_word(2, "window") and (_is_word(1, "tool") or _is_word(1, "pattern") or _is_word(1, "card")):
		_kw(str(t[1][2]) + " window")
		return
	if _is_word(1, "window"):
		_kw(_window_name(await _value(2, n)))
		return
	if _is_word(1, "picture"):
		if n == 1:
			if show:
				_q("picture")
			else:
				_kw("picture")
			return
		if _is_word(2, "of"):
			_kw("picture")
			_kw("of")
			_kw(await _short_name(3, n, form))
			return
	if n == 2 and _is_word(2, "picture"):
		if _is_word(1, "bg") or _is_word(1, "bkgnd") or _is_word(1, "background"):
			_kw("bkgnd")
			_kw("picture")
			return
		if _is_word(1, "cd") or _is_word(1, "card"):
			_kw("card")
			_kw("picture")
			return
	if _is_word(n, "cards") or _is_word(n, "cds"):
		if n == 1:
			_kw("cards")
			return
		if n == 2 and (_is_word(1, "all") or _is_word(1, "marked")):
			_kw(str(t[1][2]))
			_kw("cards")
			return
		_kw(await _value(1, n - 1))
		_kw("cards")
		return
	var at := _find(1, n, "at")
	# (the values first, then the object: its form may change on the way)
	var loc := await _value(at + 1, n) if at > 0 else ""
	_kw(await _short_name(1, n if at < 0 else at - 1, form))
	if at > 0:
		_kw("at")
		_kw(loc)


## How an object is written: in the form of the last name read (the short name → Run All, the long name → card button
## "Run All" of card …), else its name (card button "Run All")
func _short_name(from: int, to: int, form: int) -> String:
	var obj: Variant = null
	if from == to and _is_word(from, "me"):
		obj = m.me
	else:
		var e: Array = talk.parse_expression(_source(from, to))
		if e[0] == "obj":
			obj = await talk.object(talk._ctx(m, locals, globals), e[1], true)
	if obj == null:
		failed = true
		return ""
	var adj := &"short" if form == 1 else (&"long" if form == 2 else &"")
	return hz.str_of(hz.get_prop(m, obj, &"name", adj))


func _choose() -> void:
	var n := _end()
	if _is_word(1, "tool"):
		_kw("tool")
		_kw(await _value(2, n))
		return
	var at := _find_last(1, n, "tool")
	var name := (_source(1, n) if at < 0 else _source(1, at - 1)).to_lower()
	var k := _tool_number(name)
	if k < 0 and at > 1:
		# (choose item n of toolList tool: the words before tool are an expression)
		var keep := failed
		var v := (await _value(1, at - 1)).strip_edges().to_lower()
		failed = keep
		if v.is_valid_int():
			_kw("tool")
			_kw(v)
			return
		k = _tool_number(v)
		if k >= 0:
			name = v
	_kw("tool")
	_kw(str(k + 1) if k >= 0 else name)


static func _tool_number(name: String) -> int:
	var n := name
	match n:
		"rect":
			n = "rectangle"
		"round rectangle":
			n = "round rect"
		"reg poly", "regular poly":
			n = "regular polygon"
		"poly":
			n = "polygon"
	return TOOLS.find(n)


static func _canonical(words: String) -> String:
	var w := words.strip_edges().to_lower()
	if w == "menubar":
		return "menuBar"
	if w == "titlebar":
		return "titleBar"
	return w


## set [the] prop [of object] to value: prop,of,object,to,value
func _set_cmd(form: int) -> bool:
	var n := _end()
	var to := _find_last(1, n, "to")
	if to < 0:
		return false
	var i := 2 if _is_word(1, "the") else 1
	var of := _find(i, to - 1, "of")
	# (the value first: set the hilite of me to not the hilite of me)
	var v := await _value(to + 1, n)
	_kw(_source(i, (to if of < 0 else of) - 1))
	if of > 0:
		_kw("of")
		if _is_word(of + 1, "window"):
			_kw(_window_name(await _value(of + 2, to - 1)))
		elif _is_word(of + 1, "msg") or _is_word(of + 1, "message"):
			_kw("message window")
		else:
			_kw(await _short_name(of + 1, to - 1, form))
	_kw("to")
	_kw(v)
	return true
