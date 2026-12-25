class_name HZDialogue
extends RefCounted
## Dialogues (DIALOGUE-SPEC-ja.md), as HyperZebra's Dialogues: start dialogue "Gate" plays the lines a script has between
## dialogue "Gate" and end dialogue - talk, choices and HyperZebraTalk - in the author's panel, one dialogue at a time.
##
## The export makes a dialogue a function of its object's script (GodotScriptCompiler), which reads as the dialogue does:
##     await m.say("Guard", "Worried", "Halt! The toll is {1} gold.", [price])
##     if m.stopped: return HZ.STOP
## m is the dialogue that goes on (Talk): it waits in say, choose and wait, and the game goes on behind it, because no handler
## runs meanwhile (HZ._busy). What ends it from outside (stop dialogue, another one, a card its script does not belong to)
## sets m.stopped and wakes it, and the function returns.
##
## While its window shows, a click on the card, ok, cancel and the directions are the dialogue's (§3.5): takes keeps the
## click's messages, takes_key the keys', and the game's actionHeld says the actions are not held, until they were let go
## after the window went (taken).

## The panel a dialogue is shown in when it is not said where, and how many choice buttons it may have
const PANEL := "Dialogue"
const CHOICES := 8
## Seconds between two looks of wait until; how long a line of the dialogueSkip is seen
const PERIOD := 0.016
const SKIP_SECONDS := 0.05
const LOG_LINES := 200
## The sound channel of the voices
const VOICE := "Voice"
## The save data's value with the [once] lines had
const ONCE := "dialogueOnce"

enum {STARTING, GOING, TALK, CHOOSING, WAITING}

var hz: Node
## The one that is going on
var now: Talk = null
## The player's choices (§3.5): the dialogueAuto (below 0: the player goes on), the dialogueSkip, the dialogueLog
var auto := -1.0
var skip := false
var log_lines := PackedStringArray()

## Another card was shown: whether the dialogue goes on there is looked at when no handler runs
var _moved := false
## What the player asked for: [what (its place in ACTIONS, then the digits), the serial of what was shown then]
var _acts: Array = []
## The button went down on something of the dialogue's
var _pressed := false
## For what sets and reads properties of the window's parts
var _quiet := HZMessage.new()


func _init(runtime: Node) -> void:
	hz = runtime


# ============================================================================================== the words (§3.3)

## start dialogue name [with values] [in panel name | in field …]: it starts once the handlers that run now have ended; the
## one before ends
func start(m: HZMessage, name: Variant, values: Array = [], panel: Variant = null, field: Variant = null) -> void:
	if m.stopped:
		return
	var f := _found(m, hz.str_of(name).strip_edges(), m.me)
	if f.is_empty():
		return
	var t := Talk.new()
	t.all = self
	t.hz = hz
	t.take_up(f, values)
	t.place(panel, hz.node_of(field))
	if m.stopped:
		return
	var old := now
	if old != null:
		if old.window != null:
			if t.same_place(old.panel_name, old.field):
				t.window = old.window
				t.up = old.up
				t.card = old.card
			else:
				old.away()
		old.window = null
		old.hush()
	now = t
	if old != null:
		old.drop()


## stop dialogue: no dialogueDone
func stop() -> void:
	if now != null:
		end(now)


## advance dialogue: what ok does; with choice …: that one, by its number among those shown or its words. The handler goes on
## when the dialogue waits again
func advance(m: HZMessage, choice: Variant = null) -> void:
	if m.stopped or now == null:
		return
	var t := now
	if t.busy:
		# (one of its own lines, or a handler of its messages)
		if choice == null:
			t.pending = true
		return
	if choice == null:
		t.press()
		await at_rest(t)
		return
	if t.state == STARTING:
		_run(t)
		await at_rest(t)
	if now == t and t.state == TALK and not t.settled:
		t.press()
		await at_rest(t)
	if now != t or t.state != CHOOSING:
		hz._error(m, hz._t("There is nothing to choose now", "今は選ぶものがありません"))
		return
	var said: String = hz.str_of(choice).strip_edges()
	var at := -1
	for i in t.options.size():
		if t.options[i].text.nocasecmp_to(said) == 0 or t.options[i].shown.nocasecmp_to(said) == 0:
			at = i
			break
	if at < 0 and said.is_valid_float():
		at = roundi(said.to_float()) - 1
	if at < 0 or at >= t.options.size():
		hz._error(m, hz._t("There is no choice %s", "%s という選択肢はありません") % said)
		return
	if not t.options[at].enabled:
		hz._error(m, hz._t("The choice %s cannot be chosen now", "選択肢 %s は今は選べません") % t.options[at].text)
		return
	t.pick(at)
	await at_rest(t)


## Until it waits for the player, for time, or has ended
func at_rest(t: Talk) -> void:
	while t.going and t.busy:
		await hz.get_tree().process_frame


## the currentDialogue, the dialogueAuto, the dialogueSkip, the dialogueLog
func property(name: String) -> Variant:
	match name:
		"currentdialogue":
			return now.title if now != null else ""
		"dialogueauto":
			return HZSprite.num(auto) if auto >= 0 else ""
		"dialogueskip":
			hz.game.keep_read = true
			return skip
	return "\n".join(log_lines)


func set_property(m: HZMessage, name: String, value: Variant) -> void:
	var v: String = hz.str_of(value)
	var s := v.strip_edges()
	match name:
		"dialogueauto":
			if s != "" and not (s.is_valid_float() and s.to_float() >= 0 and s.to_float() < 1e6):
				hz._error(m, hz._t("dialogueAuto is a number of seconds, or empty: %s", "dialogueAuto は秒数か、空にします: %s") % s)
				return
			auto = s.to_float() if s != "" else -1.0
		"dialogueskip":
			if not s.to_lower() in ["true", "false"]:
				hz._error(m, hz._t("dialogueSkip is true or false: %s", "dialogueSkip は true か false です: %s") % s)
				return
			hz.game.keep_read = true
			skip = s.to_lower() == "true"
		"dialoguelog":
			log_lines.clear()
			if v != "":
				for line in v.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
					_logged(line)


## A handler cannot wait for a dialogue, which goes on only after it: true when it must not
func refuses_wait(m: HZMessage) -> bool:
	if now == null or m is Talk:
		return m.stopped
	hz._error(m, hz._t("A handler cannot wait for a dialogue, which goes on only after it. Write what comes next in the dialogue, or in on dialogueDone",
			"ハンドラの中で会話を待つことはできません。会話はハンドラが終わってから進みます。続きは会話の中か on dialogueDone に書いてください"))
	return true


func _logged(line: String) -> void:
	log_lines.append(line)
	while log_lines.size() > LOG_LINES:
		log_lines.remove_at(0)


## A line shown: name: text, in one line
func log_line(who: String, says: String) -> void:
	var b := who + ": " if who != "" else ""
	for part in says.split("\n"):
		var p := part.strip_edges()
		# (words of letters need a space where the line broke, Japanese does not)
		if b != "" and p != "" and b.unicode_at(b.length() - 1) < 0x2E80 and not b.ends_with(" "):
			b += " "
		b += p
	_logged(b)


# ============================================================================================== finding them

## The dialogue along the message path from an object, then the current card's: {me, code, fname, title}, or {} (an error told)
func _found(m: HZMessage, name: String, from: Object) -> Dictionary:
	var low := name.to_lower()
	for first in [from, hz.this_card]:
		if first == null or not is_instance_valid(first):
			continue
		var owner: Object = null
		for o in hz._path(first):
			if o == null or not is_instance_valid(o):
				continue
			if not (o is HZTemplate):
				owner = o
			var named := _of(o)
			for title in named:
				if title.to_lower() == low:
					# (a behavior's: me is the object before it on the path, as _dispatch has it)
					return {"me": owner if o is HZTemplate and owner != null else o, "code": o, "fname": named[title], "title": title}
	hz._error(m, hz._t("There is no dialogue named %s", "%s という名前の会話はありません") % name)
	return {}


## The dialogues of an object's script: name → its function. Of a script set while the game runs, those the exported one has
## too (a dialogue is made into GDScript by the export)
func _of(o: Object) -> Dictionary:
	var gd: Script = o.get_script()
	var all: Dictionary = gd.get_script_constant_map().get("_HZ_DIALOGUES", {}) if gd != null else {}
	if all.is_empty() or not o.has_meta(&"hz_script_text"):
		return all
	var here := {}
	for r in RegEx.create_from_string("(?im)^[ \\t]*dialogue[ \\t]+\"([^\"]*)\"").search_all(str(o.get_meta(&"hz_script_text"))):
		here[r.get_string(1).strip_edges().to_lower()] = true
	var out := {}
	for title in all:
		if here.has(title.to_lower()):
			out[title] = all[title]
	return out


# ============================================================================================== running

## One dialogue, and those that follow it in the same window (=>), from its start to its end
func _run(t: Talk) -> void:
	t.busy = true
	t.going = true
	t.state = GOING
	hz._busy += 1
	hz._frame_start = Time.get_ticks_usec()
	hz.changes.dirty = true
	while t.goes_on():
		t.next = {}
		# (its object is not freed while its function waits: HZ.free_node)
		hz._running.append(t.code)
		hz._running.append(t)
		await t.code.call(t.fname, t)
		var at: int = hz._running.rfind(t)
		hz._running.remove_at(at)
		hz._running.remove_at(at - 1)
		if not hz._leaving.is_empty():
			hz._free_left()
		if now != t or t.stopped or t.next.is_empty() or not _follow_up(t):
			break
	var over := now == t and not t.stopped
	if now == t:
		end(t)
	if over:
		await tell(t.me, &"dialogueDone", [t.title])
	t.going = false
	t.busy = false
	hz._busy -= 1
	hz._settle()


## On to another dialogue, in the same window unless it says another
func _follow_up(t: Talk) -> bool:
	var r := t.next
	var f := _found(t, hz.str_of(r.name).strip_edges(), t.me)
	if f.is_empty():
		return false
	var panel := t.panel_name
	var field := t.field
	t.take_up(f, r.values)
	t.place(r.panel, hz.node_of(r.field))
	if t.window != null and not t.same_place(panel, field):
		t.away()
		t.window = null
	return true


## A message of the dialogue (dialogueLine, dialogueChoice, dialogueDone) to the object whose script has it
func tell(to: Object, name: StringName, args: Array) -> void:
	if to == null or not is_instance_valid(to):
		return
	await hz._dispatch(HZMessage.new(name, args, to, to), hz._path(to), "on_" + str(name).to_lower())


func end(t: Talk) -> void:
	if now == t:
		now = null
	t.hush()
	t.away()
	t.window = null
	t.drop()


## Before another card is shown: its texts are not kept with the card left
func leave_card() -> void:
	if now != null and now.window != null:
		now.away()
	_moved = now != null


## The stack goes
func leave() -> void:
	skip = false
	auto = -1.0
	log_lines.clear()
	if now != null:
		end(now)


## What of a part is the author's while the window shows it otherwise, for the changes kept (HZChanges): {property: value}
func kept(n: Object) -> Dictionary:
	if now == null or now.window == null:
		return {}
	return now.window.kept(n)


# ============================================================================================== time

## A turn with no handler running: what is due - the player's ok, a line all out, a wait over, its start. True: something ran
func poll() -> bool:
	var t := now
	if t == null:
		_acts.clear()
		_moved = false
		return false
	if hz.game.still() or t.busy:
		return false
	if _moved:
		_moved = false
		if t.state != STARTING and not t.follow():
			end(t)
			return true
	while not _acts.is_empty():
		var a: Array = _acts.pop_front()
		if a[1] == t.serial:
			t.act(a[0])
			return true
	match t.state:
		STARTING:
			_run(t)
			return true
		TALK:
			if not t.settled:
				if t.window == null or not t.window.text.revealing():
					t.settle()
					return true
			return t.by_itself()
		CHOOSING:
			t.mouse()
		WAITING:
			if skip and not t.looks:
				t.until = hz.game.clock
			if hz.game.clock >= t.until:
				t.go_on(0)
				return true
	return false


# ============================================================================================== the player's input (§3.5)

## What it looks at: these actions, then the digits 1 to 8; what of them was held at the last look
const ACTIONS := ["ok", "up", "left", "down", "right", "cancel"]
var _before := PackedByteArray()
## The actions that are a dialogue's while its window shows, and those of them not let go yet since it went: the press that
## ended the dialogue is not one in the game
const TAKEN := ["ok", "cancel", "up", "down", "left", "right", "move x", "move y"]
var _muted := {}


## The window shows: ok, cancel and the directions are the dialogue's
func holds() -> bool:
	return now != null and now.up


func _held() -> PackedByteArray:
	var g: HZGame = hz.game
	# (the keys are for the field being typed in)
	var keys: String = g.held_now() if hz._open_field == null else ""
	var pad := g.pad_now()
	var axes := g.pad_axes_now()
	var controls := g.controls_now()
	var all := g.actions()
	var out := PackedByteArray()
	for n in ACTIONS:
		out.append(1 if all.has(n) and _action_now(all[n], keys, pad, axes, controls) else 0)
	for i in CHOICES:
		var place := g.key_index(str(i + 1))
		out.append(1 if place < keys.length() and keys[place] == "1" else 0)
	return out


## Whether an action is held by the keys, the controllers or the touch controls; the mouse is a click for a dialogue
func _action_now(a: Dictionary, keys: String, pad: int, axes: PackedFloat64Array, controls: PackedInt32Array) -> bool:
	for b in a.bindings:
		match b[0]:
			HZGame.B_KEY:
				if b[1] < keys.length() and keys[b[1]] == "1":
					return true
			HZGame.B_PAD:
				if (pad & b[3]) != 0:
					return true
			HZGame.B_PAD_SIDE:
				if hz.game._axis(axes, b[1]) * b[5] >= 0.5:
					return true
	return a.touch and hz.touch != null and absf(hz.touch.action_value(HZGame.action_key(a.name), controls)) >= 0.5


## What is held as the window comes is not for it (the key that started the dialogue)
func reset_keys() -> void:
	_before = _held()


## Looks at the keys, the controllers and the touch controls, in each frame and when a key goes down: what was pressed for
## the dialogue waits until no handler runs (poll)
func look() -> void:
	if now == null or not now.up:
		return
	var h := _held()
	for i in h.size():
		if h[i] == 1 and (i >= _before.size() or _before[i] == 0) and not hz.game.still() and (i == 0 or now.state == CHOOSING):
			_acts.append([i, now.serial])
	_before = h


## The window went: the actions are the game's again once they were let go
func mute() -> void:
	for n in TAKEN:
		_muted[n] = true


func _is_muted(n: String) -> bool:
	if not _muted.has(n):
		return false
	if hz.game.in_tick:
		return true # (released looks, at the start of a tick)
	var a = hz.game.actions().get(n)
	if a != null and hz.game.action_held(a, false):
		return true
	_muted.erase(n)
	return false


## A tick took its picture: an action let go in it and in the one before is the game's again
func released() -> void:
	if _muted.is_empty():
		return
	for n in _muted.keys():
		var a = hz.game.actions().get(n)
		if a == null or not hz.game.action_held(a, false) and not hz.game.action_held(a, true):
			_muted.erase(n)


## Whether an action is the dialogue's, not the game's
func taken(name: String) -> bool:
	if now == null and _muted.is_empty():
		return false
	var n := HZGame.action_key(name)
	return n in TAKEN and (holds() or _is_muted(n))


## A key typed on the card: whether it is the dialogue's, then the card gets no message for it
func takes_key(k: InputEventKey) -> bool:
	if now == null and _muted.is_empty():
		return false
	look()
	var place: int = hz.game.key_place(k.keycode)
	if place < 0:
		return false
	var action := _action_of(place)
	if not holds():
		return action != "" and _is_muted(action) # (still held since the dialogue ended)
	if action != "":
		return true
	if now.state == CHOOSING:
		for i in CHOICES:
			if hz.game.key_index(str(i + 1)) == place:
				return true
	return false


## Which of a dialogue's actions the key is bound to, or ""
func _action_of(place: int) -> String:
	for n in ["ok", "up", "down", "left", "right", "cancel", "move x", "move y"]:
		var a = hz.game.actions().get(n)
		if a != null:
			for b in a.bindings:
				if b[0] == HZGame.B_KEY and b[1] == place or b[0] == HZGame.B_KEYS and (b[1] == place or b[2] == place):
					return n
	return ""


## A character a script types on the card (type): whether it is the dialogue's, then it does what its key does
func typed(ch: String) -> bool:
	if now == null or not holds() or ch.length() != 1:
		return false
	var named: String = {"\n": "return", "\r": "return", char(3): "return", char(28): "left", char(29): "right", char(30): "up", char(31): "down",
		char(27): "escape", char(8): "backspace", " ": "space"}.get(ch, ch)
	var place: int = hz.game.key_index(named)
	if place < 0:
		return false
	var action := _action_of(place)
	var digit := ch.unicode_at(0) - 49
	var number: bool = digit >= 0 and digit < CHOICES and now.state == CHOOSING
	if action == "" and not number:
		return false
	var what := ACTIONS.size() + digit if number else ACTIONS.find(action)
	if not hz.game.still() and (what == 0 or what > 0 and now.state == CHOOSING):
		_acts.append([what, now.serial])
	return true


## A message of the mouse to an object: whether it is the dialogue's. Buttons get theirs, but for the dialogue's own
func takes(o: Object, name: StringName) -> bool:
	if now == null and not _pressed:
		return false
	var w: Box = now.window if now != null else null
	var ours: bool = w != null and now.up and not hz.game.still() \
			and (not (o is HZButton) or o == w.next or o == w.face_button or o in w.choices)
	match name:
		&"mouseDown":
			_pressed = ours
			return ours
		&"mouseStillDown", &"mouseDoubleClick":
			return _pressed
		&"mouseUp":
			var take := _pressed
			_pressed = false
			if take and ours:
				if o in w.choices:
					now.pick(w.choices.find(o))
				elif now.state == TALK:
					now.ok()
			return take
		&"mouseEnter", &"mouseLeave":
			if w != null and o != null and o in w.choices:
				var i := w.choices.find(o)
				if name == &"mouseEnter":
					now.under = i
				elif now.under == i:
					now.under = -1
	return false


# ============================================================================================== texts

## A text of the generated code: {1}, {2} … stand for the values, {{ for a {. Its pieces: what stands before, between and
## after the values
static func pieces(text: String) -> PackedStringArray:
	var out := PackedStringArray()
	var b := ""
	var i := 0
	while i < text.length():
		if text[i] == "{" and i + 1 < text.length():
			if text[i + 1] == "{":
				b += "{"
				i += 2
				continue
			var to := text.find("}", i)
			if to > i:
				out.append(b)
				b = ""
				i = to + 1
				continue
		b += text[i]
		i += 1
	out.append(b)
	return out


## The text a translation is found by: the values as {1}, {2} …, the readings of the rubies left out
static func key(text: String) -> String:
	var p := pieces(text)
	var b := p[0]
	for i in range(1, p.size()):
		b += "{%d}%s" % [i, p[i]]
	return HZField.ruby_base(b)


## The text with the values in it, in ruby notation (a value is plain text: a 《 in it is that character)
func filled(text: String, values: Array) -> String:
	var p := pieces(text)
	var b := p[0]
	for i in range(1, p.size()):
		b += HZField.ruby_escape(hz.str_of(values[i - 1]) if i <= values.size() else "") + p[i]
	return b


## A text as the player sees it, in ruby notation: the stack's translation (no rubies), or the text itself
func shown(text: String, values: Array) -> String:
	var t = hz.stack_languages().lookup(key(text))
	if t == null:
		return filled(text, values)
	var v := []
	for x in values:
		v.append(hz.str_of(x))
	return HZField.ruby_escape(HZLanguages._fill_values(t, v))


## 64 bits of a text, as 11 characters (DialogueScript.print: FNV-1a, its bits mixed)
static func print_of(text: String) -> String:
	var h := -3750763034362895579
	for u in text.to_utf16_buffer():
		h = (h ^ u) * 0x100000001b3
	h = (h ^ _right(h, 33)) * -49064778989728563
	h = (h ^ _right(h, 33)) * -4265267296055464877
	h ^= _right(h, 33)
	var out := ""
	for i in 11:
		out += "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz-_"[h & 63]
		h = _right(h, 6)
	return out


static func _right(h: int, by: int) -> int:
	return (h >> by) & ((1 << (64 - by)) - 1)


# ============================================================================================== one dialogue

## The dialogue that goes on: what its function (and the lines of HyperZebraTalk in it) has as its message
class Talk:
	extends HZMessage

	var all: HZDialogue
	var hz: Node
	## The object whose script has it (the object, or its behavior's) and the function it is there
	var code: Object = null
	var fname: StringName = &""
	var title := ""
	var state: int = STARTING
	## Its function runs (or waits for something of its own); it was started and has not ended
	var busy := false
	var going := false
	## One of its own lines asked to go on
	var pending := false
	## Where it is shown
	var panel_name := PANEL
	var field: HZField = null
	var window: Box = null
	## The window shows: the input is the dialogue's
	var up := false
	## The card it is shown on
	var card: HZCard = null
	## The line shown: the speaker and the text in ruby notation; all its characters are out; choices come after it
	var who := ""
	var says := ""
	var settled := false
	var asks := false
	## Its speaker as written and the face, for the Face button; what it is kept as once read
	var speaker := ""
	var expression := ""
	var mark := ""
	## Its voice was started; when it was all out, when the voice was heard last and, for a line shown at once, by when it
	## would have come out (on the game clock: the dialogueAuto)
	var voiced := false
	var settled_at := 0.0
	var heard_at := 0.0
	var read_by := 0.0
	## The choices shown ({text, shown, enabled, number, cancel, once}), and the one pointed at (-1: none can be chosen)
	var options: Array = []
	var pointed := -1
	var _asked: Array = []
	## Where the mouse was as the choices came and as it last pointed at one (a mouse that rests points at nothing), and the
	## choice it is on
	var pointer := ""
	var under := -1
	## wait: until this time of the game clock; for a condition, which is looked at again then
	var until := 0.0
	var looks := false
	## The dialogue that follows (=>)
	var next := {}
	## Counts what was shown, so that a press meant for a line does not choose
	var serial := 0
	## [once]: the mark of the line or choice that comes next
	var _once := ""

	signal resumed
	var _answer: Variant = null

	func take_up(f: Dictionary, values: Array) -> void:
		name = &"dialogue"
		args = values
		me = f.me
		target = f.me
		code = f.code
		fname = f.fname
		title = f.title

	func place(panel: Variant, in_field: Variant) -> void:
		if panel != null:
			panel_name = hz.str_of(panel).strip_edges()
			field = null
		if in_field is HZField:
			field = in_field

	func same_place(panel: String, in_field: HZField) -> bool:
		return field == in_field and panel_name.to_lower() == panel.to_lower()

	## Whether the function goes on: the dialogue is still the one, on a card its script belongs to
	func goes_on() -> bool:
		if stopped:
			return false
		if all.now != self or not follow():
			stopped = true
		return not stopped

	func fail(text: String) -> void:
		hz._error(self, text)
		stopped = true

	# ---- waiting

	## Until the player, the time or a condition lets it go on. Meanwhile no handler runs: the game goes on
	func _rest() -> Variant:
		busy = false
		hz._busy -= 1
		if pending:
			pending = false
			press()
		if _answer == null:
			hz._settle()
			await resumed
		hz._busy += 1
		hz._frame_start = Time.get_ticks_usec()
		busy = true
		var r = _answer
		_answer = null
		if all.now != self:
			stopped = true
		return r

	func go_on(with: Variant) -> void:
		_answer = with
		resumed.emit()

	## It ended while it waits: its function returns
	func drop() -> void:
		if going and not busy:
			stopped = true
			go_on(0)

	# ---- a line of talk: what the generated code calls

	## Whether a line or a choice with [once] comes: not when it was had already
	func once(print: String) -> bool:
		_once = HZDialogue.print_of(_where() + print)
		return not str(hz.game.save_function("savedvalue", [ONCE])).contains(_once)

	func _where() -> String:
		var b := ""
		var o: Node = me
		while o != null:
			b += hz._type_word(o) + (" %d/" % hz._id_of(o) if not (o is HZStack) else "/")
			if o is HZStack or o is HZLayer:
				break
			o = (o as HZSprite).owner_layer() if o is HZSprite else o.get_parent()
		return b

	func _have(print: String) -> void:
		var had := str(hz.game.save_function("savedvalue", [ONCE]))
		if print != "" and not had.contains(print):
			hz.game.set_saved_value(ONCE, print if had == "" else had + " " + print)

	## A line, until the player goes on: who speaks ("": nobody; with values: [text, value …]), the face, the words and
	## their values
	func say(speaks: Variant, face: String, text: String, values: Array = []) -> void:
		await show(speaks, face, text, values)
		await read()

	## A line with choices after it, until it is all out
	func ask(speaks: Variant, face: String, text: String, values: Array = []) -> void:
		await show(speaks, face, text, values)
		await out()

	func show(speaks: Variant, face: String, text: String, values: Array = []) -> void:
		var had := _once
		_once = ""
		if not goes_on():
			return
		var by: String = str(speaks[0]) if speaks is Array else str(speaks)
		var by_values: Array = speaks.slice(1) if speaks is Array else []
		var name_now := HZField.ruby_base(all.filled(by, by_values))
		if not _find_window():
			return
		who = "" if by == "" else all.shown(by, by_values)
		says = all.shown(text, values)
		speaker = name_now
		expression = face
		mark = HZDialogue.print_of(HZDialogue.key(by) + ":" + HZDialogue.key(text))
		if all.skip and not hz.game.was_read(mark):
			all.skip = false
		all.log_line(who, says)
		_have(had)
		hush()
		var words := HZField.ruby_base(says)
		await all.tell(me, &"dialogueLine", [name_now, face, words])
		if not goes_on() or window == null and not _find_window():
			return
		state = TALK
		settled = false
		serial += 1
		options = []
		window.line(who, says, not all.skip)
		window.face(speaker, expression)
		_show_window()
		read_by = hz.game.clock + window.text.reveal_time() if all.skip else 0.0
		heard_at = 0.0

	## Whether the line shown has its voice now ([voice …]): not while the lines read go by
	func speaks() -> bool:
		return not stopped and not all.skip

	func voice(sound: Variant) -> void:
		var named: String = hz.str_of(sound).strip_edges()
		if named == "" or stopped or all.now != self:
			return
		voiced = hz.channels.play(hz.channels.of(self, VOICE), named) == ""
		if not voiced:
			push_warning("HyperZebra: no sound named \"%s\" for the voice of a line of the dialogue \"%s\"" % [named, title])

	## Until the player goes on
	func read() -> void:
		asks = false
		if not goes_on():
			return
		if all.skip:
			settle()
		await _rest()
		_next_line()

	## Until the line is all out: its choices come then
	func out() -> void:
		asks = true
		if not goes_on():
			return
		if all.skip:
			settle()
		await _rest()

	func _next_line() -> void:
		if stopped:
			return
		hush()
		state = GOING

	## All its characters are out: the choices come when they are next, else the mark to go on
	func settle() -> void:
		if state != TALK or settled:
			return
		settled = true
		settled_at = hz.game.clock
		hz.game.read_line(mark)
		serial += 1
		if asks:
			go_on(1)
		elif window != null:
			window.mark_next(true)

	# ---- choices

	func choices() -> void:
		_asked = []

	## One of the choices: its number in the script, its words, whether it can be chosen, the values in its words, whether
	## the action cancel takes it
	func option(number: int, text: String, enabled: bool = true, values: Array = [], cancel: bool = false) -> void:
		_asked.append({"number": number, "text": HZField.ruby_base(all.filled(text, values)),
				"shown": HZField.ruby_base(all.shown(text, values)), "enabled": enabled, "cancel": cancel, "once": _once})
		_once = ""

	## The choice taken, by its number in the script; 0: there was none to show; -1: none, and the player went on from the line
	## before (they are looked at once more)
	func choose() -> int:
		var list := _asked
		_asked = []
		if not goes_on():
			return 0
		if list.is_empty():
			if state != TALK:
				return 0
			asks = false
			if window != null:
				window.mark_next(true)
			await _rest()
			_next_line()
			return 0 if stopped else -1
		if not _find_window():
			return 0
		if window.panel == null:
			fail(hz._t("A dialogue shown in a field cannot have choices", "フィールドに表示する会話では、選択肢を使えません"))
			return 0
		for i in list.size():
			if i >= CHOICES:
				fail(hz._t("A choose shows %s choices at most", "choose に出せる選択肢は %s 個までです") % CHOICES)
				return 0
			if window.choices[i] == null:
				fail(hz._t("The panel %s has no button \"%s\"", "パネル %s にボタン \"%s\" がありません") % [window.panel.hz_name, "Choice %d" % (i + 1)])
				return 0
		all.skip = false
		options = list
		pointed = -1
		for i in list.size():
			if list[i].enabled:
				pointed = i
				break
		state = CHOOSING
		serial += 1
		pointer = hz.game.mouse_loc_now()
		window.mark_next(false)
		window.options(list, pointed)
		_show_window()
		var i: int = await _rest()
		options = []
		serial += 1
		if stopped:
			return 0
		state = GOING
		if window != null:
			window.options([], -1)
		hush()
		_have(list[i].once)
		await all.tell(me, &"dialogueChoice", [str(i + 1), list[i].text])
		if all.now != self:
			stopped = true
		return 0 if stopped else list[i].number

	func point(by: int) -> void:
		if pointed < 0:
			return
		var i := pointed
		while true:
			i = posmod(i + by, options.size())
			if options[i].enabled:
				break
		point_at(i)

	func point_at(i: int) -> void:
		if i == pointed or i < 0 or i >= options.size() or not options[i].enabled or window == null:
			return
		pointed = i
		window.point(i)

	## The mouse on a choice points at it when it moved there (left where a choice was clicked before, it would point again for
	## who goes on with the keys or a controller)
	func mouse() -> void:
		if under < 0:
			return
		var at: String = hz.game.mouse_loc_now()
		if at != pointer:
			pointer = at
			point_at(under)

	func pick(i: int) -> void:
		if not busy and state == CHOOSING and i >= 0 and i < options.size() and options[i].enabled:
			go_on(i)

	# ---- the player

	## The player's ok or click: it stops the dialogueSkip first
	func ok() -> void:
		if all.skip:
			all.skip = false
		else:
			press()

	## ok, a click, advance dialogue
	func press() -> void:
		if busy:
			pending = true
			return
		match state:
			STARTING:
				all._run(self)
			TALK:
				if not settled:
					if window != null and window.text.revealing():
						window.text.set_shown_chars(-1)
					settle()
				else:
					go_on(1)
			CHOOSING:
				pick(pointed)

	## One of HZDialogue.ACTIONS, or a digit after them. Choices may stand under or beside one another: left and up go to the
	## one before
	func act(what: int) -> void:
		match what:
			0:
				ok()
			1, 2:
				point(-1)
			3, 4:
				point(1)
			5:
				for i in options.size():
					if options[i].cancel and options[i].enabled:
						pick(i)
						break
			_:
				pick(what - ACTIONS.size())

	## The line goes on by itself: the dialogueSkip after a moment, the dialogueAuto after its seconds
	func by_itself() -> bool:
		var t: float = hz.game.clock
		var due := false
		if all.skip:
			due = t - settled_at >= SKIP_SECONDS
		elif all.auto >= 0:
			if _speaking():
				heard_at = t
			due = t - maxf(settled_at, maxf(heard_at, read_by)) >= all.auto
		if due:
			press()
		return due

	func _speaking() -> bool:
		return voiced and hz.channels.sound(hz.channels.of(self, VOICE)) != "done"

	## The line is left: its voice stops
	func hush() -> void:
		if voiced:
			voiced = false
			hz.channels.stop(hz.channels._named_one(VOICE), 0.05)

	# ---- wait

	## Its window goes meanwhile, so that what moves is seen
	func wait(n: Variant, unit: StringName) -> void:
		if not goes_on():
			return
		var t := 0.0 if hz.str_of(n).strip_edges() == "" else float(hz.to_num(self, n))
		if stopped or all.skip:
			return # (the dialogueSkip: time goes by at once; what it waits for has to come all the same)
		if unit == &"ticks":
			t /= 60.0
		elif unit == &"milliseconds":
			t /= 1000.0
		if t > 0:
			await _wait_till(hz.game.clock + t, false)

	## wait until, wait while: its condition is looked at again after a moment
	func wait_look() -> void:
		if goes_on():
			await _wait_till(hz.game.clock + PERIOD, true)

	func _wait_till(t: float, for_that: bool) -> void:
		until = t
		looks = for_that
		state = WAITING
		_hide()
		await _rest()
		if not stopped:
			state = GOING

	# ---- another dialogue after this one

	## => name [with values], and a start dialogue in a dialogue: in the same window unless it says another
	func jump(to: Variant, values: Array = [], panel: Variant = null, in_field: Variant = null) -> Variant:
		if goes_on():
			next = {"name": to, "values": values, "panel": panel, "field": in_field}
		return null

	# ---- the window, the card

	## The window on the card shown now; an error when there is none
	func _find_window() -> bool:
		card = hz.this_card
		if window != null and window.is_on(card):
			return true
		window = Box.of(all, card, panel_name, field)
		if window != null:
			return true
		if field != null:
			fail(hz._t("The field of the dialogue is not on this card", "会話のフィールドがこのカードにありません"))
		elif Box.panel_of(hz, card, panel_name) != null:
			fail(hz._t("The panel %s has no field \"Text\"", "パネル %s にフィールド \"Text\" がありません") % panel_name)
		else:
			fail(hz._t("There is no panel %s for the dialogue on this card. Make one with Objects > New Dialogue Window in HyperZebra",
					"このカードに、会話を表示するパネル %s がありません。HyperZebra の「オブジェクト」>「新規会話の窓」で作ってください") % panel_name)
		return false

	func _show_window() -> void:
		window.show()
		if not up:
			all.reset_keys()
			up = true

	func _hide() -> void:
		if window != null:
			window.hide()
		if up:
			up = false
			all.mute()

	## The window is emptied and put back as the author left it, hidden
	func away() -> void:
		_hide()
		if window != null:
			window.clear()

	## It goes on on another card when its script is on that card's message path and the window is there too (§5)
	func follow() -> bool:
		var cd: HZCard = hz.this_card
		if cd == card and cd != null:
			return true
		if cd == null or not _on_path(cd):
			return false
		if card == null:
			return true
		card = cd
		if window == null:
			return true
		window = Box.of(all, cd, panel_name, field)
		if window == null:
			return false
		if state == TALK or state == CHOOSING:
			window.line(who, says, false)
			window.face(speaker, expression)
			if state == CHOOSING:
				window.options(options, pointed)
			elif settled:
				window.mark_next(true)
			_show_window()
		return true

	## Whether messages sent on the card come to the object whose script has the dialogue
	func _on_path(cd: HZCard) -> bool:
		var o: Node = me if is_instance_valid(me) else null
		while o != null and not (o is HZLayer):
			if o is HZStack:
				return true
			o = (o as HZSprite).owner_layer() if o is HZSprite else o.get_parent()
		return o != null and (o == cd or o == hz.background_of_card(cd))


# ============================================================================================== its window

## The parts of the author's panel by their names (§3.4), or the one field
class Box:
	extends RefCounted

	var all: HZDialogue
	var hz: Node
	var panel: HZPanel = null
	var text: HZField = null
	var name_field: HZField = null
	var next: HZPart = null
	## The speaker's face, and the icon the author left in it
	var face_button: HZButton = null
	var _icon_id := 0
	var _icon: Texture2D = null
	var choices: Array = []
	## The parts it shows and hides, and how the author left them: [part, visible, enabled, hilite, label]
	var _parts: Array = []
	var cleared := false

	static func panel_of(hz: Node, cd: HZCard, named: String) -> HZPanel:
		for layer in [cd, hz.background_of_card(cd) if cd != null else null]:
			for pn in hz.panels_of(layer):
				if pn.hz_name.to_lower() == named.to_lower():
					return pn
		return null

	## Null: the card has no such window
	static func of(dialogues: HZDialogue, cd: HZCard, named: String, field: HZField) -> Box:
		var b := Box.new()
		b.all = dialogues
		b.hz = dialogues.hz
		b.choices.resize(CHOICES)
		if cd == null:
			return null
		if field != null:
			if not is_instance_valid(field) or field.get_parent() != cd and field.get_parent() != b.hz.background_of_card(cd):
				return null
			b.text = field
			b._keep(field)
			return b
		b.panel = panel_of(b.hz, cd, named)
		if b.panel == null:
			return null
		for o in b.hz.panel_members(b.panel):
			var k: String = o.hz_name.strip_edges().to_lower()
			if o is HZField and k == "text" and b.text == null:
				b.text = o
			elif o is HZField and k == "name" and b.name_field == null:
				b.name_field = o
			if k == "next" and b.next == null:
				b.next = o
			if o is HZButton and k == "face" and b.face_button == null:
				b.face_button = o
			if o is HZButton and k.begins_with("choice ") and k.substr(7).strip_edges().is_valid_int():
				var i := k.substr(7).strip_edges().to_int() - 1
				if i >= 0 and i < CHOICES and b.choices[i] == null:
					b.choices[i] = o
		if b.text == null:
			return null
		if b.face_button != null:
			b._icon_id = b.face_button.icon_id
			b._icon = b.face_button.icon
		for o in [b.name_field, b.next, b.face_button] + b.choices:
			b._keep(o)
		return b

	func _keep(o: Variant) -> void:
		if o is HZButton:
			_parts.append([o, _seen(o), o.enabled, o.hilite, o.label])
		elif o != null:
			_parts.append([o, _seen(o)])

	func is_on(cd: HZCard) -> bool:
		if cd == null or not is_instance_valid(text) or text.get_parent() == null or panel != null and not is_instance_valid(panel):
			return false
		var o: Node = panel.get_parent() if panel != null else text.get_parent()
		return o == cd or o == hz.background_of_card(cd)

	func _seen(o: Object) -> bool:
		return hz.truth(all._quiet, hz.get_prop(all._quiet, o, &"visible"))

	func _visible(o: Object, v: bool) -> void:
		if o != null and is_instance_valid(o) and _seen(o) != v:
			hz.set_prop(all._quiet, o, &"visible", v)

	func _put(f: HZField, notation: String) -> void:
		f.set_ruby_text(notation)

	func line(who: String, says: String, reveal: bool) -> void:
		cleared = false
		mark_next(false)
		options([], -1)
		if name_field != null:
			if who != "":
				_put(name_field, who)
			_visible(name_field, who != "")
		_put(text, says)
		if reveal:
			text.reveal(0, 0) # (its own revealSpeed, revealPause, revealSound)
		else:
			text.set_shown_chars(-1)

	func mark_next(v: bool) -> void:
		_visible(next, v)

	## The icon named "name face", else "name"; without one the button is hidden
	func face(who: String, how: String) -> void:
		if face_button == null:
			return
		var icons: Dictionary = hz.stack.data.icons
		var named := ""
		for k in [who + " " + how, who]:
			if named == "" and who != "" and icons.has(k.strip_edges().to_lower()):
				named = k.strip_edges()
		if named != "":
			hz.set_prop(all._quiet, face_button, &"icon", named)
		_visible(face_button, named != "")

	func options(list: Array, pointed: int) -> void:
		cleared = false
		for i in choices.size():
			var b: HZButton = choices[i]
			if b == null:
				continue
			if i < list.size():
				b.label = list[i].shown
				b.enabled = list[i].enabled
				b.hilite = i == pointed
			_visible(b, i < list.size())

	func point(i: int) -> void:
		for k in choices.size():
			if choices[k] != null:
				choices[k].hilite = k == i

	func show() -> void:
		_visible(panel if panel != null else text, true)

	func hide() -> void:
		_visible(panel, false)

	func clear() -> void:
		if cleared:
			return
		cleared = true
		text.set_shown_chars(-1)
		_put(text, "")
		if name_field != null:
			_put(name_field, "")
		if face_button != null:
			face_button.icon_id = _icon_id
			face_button.icon = _icon
		for p in _parts:
			if p[0] is HZButton:
				p[0].enabled = p[2]
				p[0].hilite = p[3]
				p[0].label = p[4]
			_visible(p[0], p[1])

	## What the changes keep of a part while the window shows: what clear leaves
	func kept(n: Object) -> Dictionary:
		if cleared:
			return {}
		if n == panel:
			return {"visible": false}
		var out := {}
		if n == text or n == name_field:
			out = {"text": "", "runs": [], "rubies": []}
		for p in _parts:
			if p[0] == n:
				out.visible = p[1]
				if n is HZButton:
					out.enabled = p[2]
					out.hilite = p[3]
					out.label = p[4]
				if n == face_button:
					out.icon_id = _icon_id
		return out
