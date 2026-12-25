class_name HZStates
extends RefCounted
## State machines (STATE-MACHINE-SPEC-ja.md §7, HyperZebra's States): the state of a stack, background, card, button, field,
## shape, panel, sprite or 3D node, and how long it has been in it.
##
## set the state of X to "b": X gets exitState a, b (unless a is empty), then its state is b, its previousState a and its
## stateTime 0, then it gets enterState b, a (unless b is empty). The same state set again enters it again. A state set from an
## exitState or enterState handler waits until the change under way is done, then they follow in turn; 100 in a row is an
## error. lock messages: the states change, the messages are not sent. The stateTime is seconds on the game clock (HZGame's
## clock: still under pause game), times the stateSpeed, counted only while the object is on the card shown (a background's
## while one of its cards is, a stack's always). The record is the object's metadata state_rec; the state and the states
## the stack was saved with come as hz_state_saved and hz_states_saved (GodotExport), and they are kept there as they change,
## so that HZChanges keeps them with the player's changes as HyperZebra saves them with the stack (not the time, not the
## speed). Not in a stack made by HyperCard or from OpenXTalk, and not where a custom property of the name is (TUtil: the words
## come after it).
##
## The stateTimeout (stage 4, §15) "0.5,slash": once the stateTime comes to the seconds the state is set to that one, as a
## script sets it; a change takes it away (after exitState: enterState sets the next state's). On a card whose game runs it
## is looked at in each step after the stepFrames (HZGame._tick), elsewhere in each frame by the game clock; those due go in
## the order they were set. Kept as hz_statetimeout_saved, as the state is.

const WORDS := ["state", "statetime", "previousstate", "states", "statespeed", "statetimeout"]
const MOST_IN_A_ROW := 100
## A second's millionth: a stateTime that comes to the timeout but for the steps' rounding goes on time (States.LEEWAY)
const LEEWAY := 0.000001

var hz: Node
## The objects with a record (weak: a spawned sprite goes)
var _live: Array = []
## The card the counts were settled for
var _shown: Object = null
var _stack_seen := false
## Changes waiting for the one under way: [object, state]
var _waiting: Array = []
var _changing := false
## How many timeouts were set (their order)
var _timeouts_set := 0


func _init(runtime: Node) -> void:
	hz = runtime


static func is_word(p: String) -> bool:
	return p.to_lower() in WORDS


## The object the words are about (its record's holder), or null: not one that has a state here
func holder(obj: Variant) -> Object:
	if hz.stack == null or hz.stack.data.made_by_hypercard or hz.stack.data.oxt_origin:
		return null
	if obj is HZSprite or obj is HZNode3D:
		return obj
	var n: Object = hz._script_node(obj)
	if n is HZPart or n is HZPanel or n is HZCard or n is HZBackground or n is HZStack:
		return n
	return null


## Whether the word is the state machine's for this object: one that has a state, without a custom property of that name
func takes(obj: Variant, p: String) -> bool:
	var o := holder(obj)
	if o == null:
		return false
	var low := p.to_lower()
	return not hz._user_props_of(o).has(low) and not o.has_meta(StringName("hz_" + low))


# ---------------------------------------------------------------------------------------------- the record

func _now() -> float:
	return hz.game.clock


## The object's record ({state, previous, states, banked, since (NAN: held), speed, after (-1: no timeout), then, set_at});
## null when it has none and make is false
func rec(o: Object, make: bool) -> Variant:
	if o.has_meta(&"state_rec"):
		return o.get_meta(&"state_rec")
	var saved: String = str(o.get_meta(&"hz_state_saved", ""))
	var names: String = str(o.get_meta(&"hz_states_saved", ""))
	var timeout: String = str(o.get_meta(&"hz_statetimeout_saved", ""))
	if not make and saved == "" and names == "" and timeout == "":
		return null
	var r := {"state": saved, "previous": "", "states": names, "banked": 0.0, "since": _now() if present(o) else NAN, "speed": 1.0,
		"after": -1.0, "then": "", "set_at": 0}
	var comma := timeout.find(",")
	if comma > 0 and timeout.substr(0, comma).strip_edges().is_valid_float() and timeout.substr(0, comma).to_float() >= 0:
		r.after = timeout.substr(0, comma).to_float()
		r.then = timeout.substr(comma + 1).strip_edges()
		_timeouts_set += 1
		r.set_at = _timeouts_set
	o.set_meta(&"state_rec", r)
	_live.append(weakref(o))
	return r


## The stateTimeout as it reads: "0.5,slash", or empty
static func timeout_text(r: Variant) -> String:
	return "" if r == null or r.after < 0 else HZGame.seconds_text(r.after) + "," + r.then


func _timeout_to(o: Object, r: Dictionary, after: float, then: String) -> void:
	r.after = after
	r.then = then
	if after >= 0:
		_timeouts_set += 1
		r.set_at = _timeouts_set
	o.set_meta(&"hz_statetimeout_saved", timeout_text(r))


func _run(r: Dictionary, t: float) -> float:
	return 0.0 if is_nan(r.since) else maxf(0.0, t - r.since) * r.speed


func time(o: Object, r: Dictionary) -> float:
	if is_nan(r.since) and present(o):
		r.since = _now()
	return r.banked + _run(r, _now())


## Whether the object is on the card shown: a part or a sprite of it or of its background, a 3D node in it, the card, its
## background, the stack
func present(o: Object) -> bool:
	var cd: HZCard = hz.this_card
	if o is HZStack:
		return true
	if cd == null:
		return false
	var up: Object = o
	if o is HZSprite:
		up = o.owner_layer()
	elif o is HZPart or o is HZPanel:
		up = o.get_parent()
	for guard in 16:
		if up == null:
			return false
		if up is HZCard:
			return up == cd
		if up is HZBackground:
			return up == hz.background_of()
		if up is HZStack:
			return true
		up = up.get_parent() if up is Node else null
	return false


## The card shown changed: the records of what is no longer shown stop counting, those of what is shown now go on; the
## states the stack was saved with start counting when their card is first shown
func follow() -> void:
	var cd: Object = hz.this_card
	if cd == _shown:
		return
	_shown = cd
	var t := _now()
	var keep: Array = []
	for w in _live:
		var o = w.get_ref()
		if o == null or not o.has_meta(&"state_rec"):
			continue
		keep.append(w)
		var r: Dictionary = o.get_meta(&"state_rec")
		var on := present(o)
		if not on and not is_nan(r.since):
			r.banked += _run(r, t)
			r.since = NAN
		elif on and is_nan(r.since):
			r.since = t
	_live = keep
	if not _stack_seen and hz.stack != null:
		_stack_seen = true
		rec(hz.stack, false)
	if cd == null:
		return
	var holders: Array = [cd, hz.background_of()]
	for h in holders:
		if h == null:
			continue
		rec(h, false)
		for k in h.get_children():
			if k is HZPart or k is HZPanel:
				rec(k, false)
		for sp in hz.game.sprites_of(h):
			rec(sp, false)
	for n in hz.game.nodes3d(cd):
		rec(n, false)


# ---------------------------------------------------------------------------------------------- the words

func get_word(obj: Variant, p: String) -> String:
	follow()
	var o := holder(obj)
	var r = rec(o, false)
	match p.to_lower():
		"state":
			return "" if r == null else r.state
		"previousstate":
			return "" if r == null else r.previous
		"states":
			return "" if r == null else r.states
		"statespeed":
			return "1" if r == null else HZGame.seconds_text(r.speed)
		"statetimeout":
			return timeout_text(r)
	return "0" if r == null else HZGame.seconds_text(time(o, r))


## set the state|stateTime|states|stateSpeed of the object (previousState: an error), from a script: a state set sends
## exitState and enterState and waits for them
func set_word(m: HZMessage, obj: Variant, p: String, value: Variant) -> void:
	follow()
	var o := holder(obj)
	if p.to_lower() == "state":
		await _change(m, o, hz.str_of(value))
	else:
		_set_other(m, o, p, hz.str_of(value))


## The same set from what cannot wait (HZ.set_prop): the state changes, no message is sent (as from an info window)
func set_now(m: HZMessage, obj: Variant, p: String, value: Variant) -> void:
	follow()
	var o := holder(obj)
	var v: String = hz.str_of(value)
	if p.to_lower() == "state":
		if _checked(m, o, v):
			_apply(o, v)
	else:
		_set_other(m, o, p, v)


func _set_other(m: HZMessage, o: Object, p: String, v: String) -> void:
	match p.to_lower():
		"statetime":
			var t := _number(v)
			if is_nan(t):
				hz._error(m, hz._t("The %s must be a number, not %s" % ["stateTime", v], "%s は数にしてください(%s ではなく)" % ["stateTime", v]))
				return
			var r: Dictionary = rec(o, true)
			r.banked = t
			r.since = _now() if present(o) else NAN
		"states":
			var r: Dictionary = rec(o, true)
			r.states = listed(v)
			o.set_meta(&"hz_states_saved", r.states)
		"statespeed":
			var s := _number(v)
			if is_nan(s):
				hz._error(m, hz._t("The %s must be a number, not %s" % ["stateSpeed", v], "%s は数にしてください(%s ではなく)" % ["stateSpeed", v]))
				return
			if s < 0:
				hz._error(m, hz._t("The %s must be 0 or more, not %s" % ["stateSpeed", v], "%s は 0 以上にしてください(%s ではなく)" % ["stateSpeed", v]))
				return
			var r: Dictionary = rec(o, true)
			if not is_nan(r.since):
				var t := _now()
				r.banked += _run(r, t)
				r.since = t
			r.speed = s
		"statetimeout":
			var v2 := v.strip_edges()
			var r: Dictionary = rec(o, true)
			if v2 == "":
				_timeout_to(o, r, -1.0, "")
				return
			var comma := v2.find(",")
			if comma < 0:
				hz._error(m, hz._t("The %s is seconds and a state, as %s, not %s" % ["stateTimeout", "\"0.5,slash\"", v],
					"%s は秒と状態にしてください(%s のように。%s ではなく)" % ["stateTimeout", "\"0.5,slash\"", v]))
				return
			var secs := v2.substr(0, comma).strip_edges()
			var t := _number(secs)
			if is_nan(t):
				hz._error(m, hz._t("The %s must be a number, not %s" % ["stateTimeout", secs], "%s は数にしてください(%s ではなく)" % ["stateTimeout", secs]))
				return
			if t < 0:
				hz._error(m, hz._t("The %s must be 0 or more, not %s" % ["stateTimeout", secs], "%s は 0 以上にしてください(%s ではなく)" % ["stateTimeout", secs]))
				return
			var to := v2.substr(comma + 1).strip_edges()
			if not _checked(m, o, to):
				return
			_timeout_to(o, r, t, to)
		_:
			hz._error(m, hz._t("Can't set the %s of a %s" % ["previousState", hz._type_word(o)], "%s の %s は変えられません" % [hz._type_word(o), "previousState"]))


static func _number(v: String) -> float:
	var t := v.strip_edges()
	if not t.is_valid_float():
		return NAN
	var f := t.to_float()
	return NAN if is_inf(f) else f


## The names as a script gives them: a line each, or in one line as items ("sleep,walk,rest")
static func listed(value: String) -> String:
	return names(value.replace(",", "\n") if not ("\n" in value or "\r" in value) else value)


## The names a line each, trimmed, without empty lines or the same name twice (case not told apart)
static func names(value: String) -> String:
	var out: PackedStringArray = []
	var seen := {}
	for line in value.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		var n := line.strip_edges()
		if n != "" and not seen.has(n.to_lower()):
			seen[n.to_lower()] = true
			out.append(n)
	return "\n".join(out)


static func _among(name: String, states: String) -> bool:
	for s in states.split("\n"):
		if s.to_lower() == name.to_lower():
			return true
	return false


# ---------------------------------------------------------------------------------------------- a change (§4.1)

## Whether the name may be set (one line; one of the object's states when it has a list), else the error
func _checked(m: HZMessage, o: Object, to: String) -> bool:
	if "\n" in to or "\r" in to:
		var shown := to.replace("\r\n", "\n").replace("\r", "\n")
		while "\n\n" in shown:
			shown = shown.replace("\n\n", "\n")
		hz._error(m, hz._t("A state's name is one line: %s" % shown.replace("\n", " / "), "状態の名前は 1 行です: %s" % shown.replace("\n", " / ")))
		return false
	var has = rec(o, false)
	if to != "" and has != null and has.states != "" and not _among(to, has.states):
		# (its name as the name of it gives it: card "Plain", card sprite id 4; HyperZebra's getShortName)
		var who: String = hz.str_of(hz.get_prop(m, o, &"name"))
		hz._error(m, hz._t("%s has no state %s" % [who, "\"" + to + "\""], "%s には状態 %s がありません" % [who, "\"" + to + "\""]))
		return false
	return true


func _change(m: HZMessage, o: Object, to: String) -> void:
	if not _checked(m, o, to):
		return
	if _changing:
		_waiting.append([o, to])
		return
	_changing = true
	await _step(o, to)
	var n := 1
	while not _waiting.is_empty() and not m.stopped:
		var next: Array = _waiting.pop_front()
		if n >= MOST_IN_A_ROW:
			hz._error(m, hz._t("The states changed %d times in a row: one enterState or exitState sets another state each time" % MOST_IN_A_ROW,
				"状態が続けて %d 回変わりました。enterState か exitState が毎回別の状態にしています" % MOST_IN_A_ROW))
			break
		n += 1
		if is_instance_valid(next[0]):
			await _step(next[0], next[1])
	_waiting.clear()
	_changing = false


## One change: exitState, the state, enterState
func _step(o: Object, to: String) -> void:
	var r: Dictionary = rec(o, true)
	var from: String = r.state
	if from != "" and not bool(hz.props.lockmessages):
		await hz._system(o, &"exitState", [from, to])
	if r.after >= 0:
		_timeout_to(o, r, -1.0, "") # (the timeout was the state's: enterState sets the next one's)
	_apply(o, to)
	if to != "" and not bool(hz.props.lockmessages):
		await hz._system(o, &"enterState", [to, from])


## A copy made of an object (a spawned part, a sprite's copy): the state and the states it has now, its time from 0 at
## speed 1 when it is first asked (HyperZebra copies them with the object's XML, States.Rec.fresh)
static func copied(from: Object, to: Object) -> void:
	if to.has_meta(&"state_rec"):
		to.remove_meta(&"state_rec") # (a node's duplicate has its metadata)
	if from.has_meta(&"state_rec"):
		var r: Dictionary = from.get_meta(&"state_rec")
		to.set_meta(&"hz_state_saved", r.state)
		to.set_meta(&"hz_states_saved", r.states)
		to.set_meta(&"hz_statetimeout_saved", timeout_text(r))


## The state is to from now: the one before it its previousState, its time from 0
func _apply(o: Object, to: String) -> void:
	var r: Dictionary = rec(o, true)
	r.previous = r.state
	r.state = to
	r.banked = 0.0
	r.since = _now() if present(o) else NAN
	o.set_meta(&"hz_state_saved", to)


## Just spawned (after its spawned message): its time from now, enterState with its state, unless it has none
func spawned(o: Object) -> void:
	if holder(o) == null:
		return
	var r = rec(o, false)
	if r == null or r.state == "":
		return
	r.banked = 0.0
	r.since = _now() if present(o) else NAN
	if not bool(hz.props.lockmessages):
		await hz._system(o, &"enterState", [r.state, ""])


# ---------------------------------------------------------------------------------------------- the stateTimeouts (§15)

func _alive(o: Object) -> bool:
	if not is_instance_valid(o):
		return false
	if o is HZSprite:
		return hz.game.alive(o)
	if o is HZNode3D:
		return o.is_shown()
	return true


## Whether a timeout waits on the card shown
func pending() -> bool:
	for w in _live:
		var o = w.get_ref()
		if o != null and o.has_meta(&"state_rec") and o.get_meta(&"state_rec").after >= 0 and present(o):
			return true
	return false


## The timeouts due now go, in the order they were set: each object's state set to its timeout's, with exitState and
## enterState. One set by these changes' handlers waits for the next look; false after an error (shown as a script's)
func timeouts() -> bool:
	follow()
	var due: Array = []
	for w in _live:
		var o = w.get_ref()
		if o == null or not o.has_meta(&"state_rec"):
			continue
		var r: Dictionary = o.get_meta(&"state_rec")
		if r.after < 0 or not present(o) or not _alive(o):
			continue
		if time(o, r) >= r.after - LEEWAY:
			due.append([o, r.set_at])
	if due.is_empty():
		return true
	due.sort_custom(func(a: Array, b: Array) -> bool: return a[1] < b[1])
	for d in due:
		var o = d[0]
		if not is_instance_valid(o) or not o.has_meta(&"state_rec"):
			continue
		var r: Dictionary = o.get_meta(&"state_rec")
		if r.after < 0 or r.set_at != d[1] or not present(o):
			continue # (taken away or set again meanwhile)
		if time(o, r) < r.after - LEEWAY:
			continue # (its time set back meanwhile)
		var to: String = r.then
		_timeout_to(o, r, -1.0, "")
		var m := HZMessage.new(&"", [], hz.this_card, hz.this_card)
		var errors: int = hz.error_count
		await _change(m, o, to)
		if m.stopped or hz.error_count != errors:
			return false
	return true


## The same on a card whose game does not run (each frame, by the game clock): as a handler of its own, when none runs
func timeouts_alone() -> void:
	if hz._busy > 0 or not pending():
		return
	hz._busy += 1
	await timeouts()
	hz._busy -= 1
	hz._settle()
