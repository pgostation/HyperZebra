class_name HZTweens
extends RefCounted
## Tweens (TWEEN-SPEC-ja.md), as HyperZebra's Tweens, Easing and the running half of TweenWords:
## tween the loc of sprite "Boy" to 320,200 in 0.5 seconds takes a property from its value now to another over a time, as a
## set that takes its time; tween "score" from 0 to 1200 in 1 second does it with a value of its own, which goes to the object
## whose script wrote it (tweenStep). At the end tweenDone.
##
## The values are HyperZebra's own computation, not Godot's Tween: its TRANS_QUAD there and back is not the curve "ease", and
## the rules (one tween a property, a set takes it over, all the last values in before the first tweenDone) are the same here
## as in the stack the author tried. Where a tween is comes from the game clock (HZGame.clock: still while the game is paused)
## at each look, never from the value before. On a card whose game runs they are stepped in the tick, after stepFrame and
## before the sprites' own motion; on any other card at each physics tick; and while a handler waits (wait_step).

## At most this many at once
const MAX := 20000

## BLEND: the 3D picture from one camera to another (tween the camera of this card: HZFollow3D.Blend)
enum {NUMBERS, COLOUR, TURN, SPIN, BLEND}

## The curves by their name (Easing: the five of the timelines, then two that only tweens have)
const CURVES := {"linear": HZTimelines.LINEAR, "ease": HZTimelines.EASE, "easein": HZTimelines.EASE_IN,
	"easeout": HZTimelines.EASE_OUT, "overshoot": HZTimelines.OVERSHOOT, "bounce": 100, "elastic": 101}
const CURVE_WORDS := "linear, ease, easeIn, easeOut, overshoot, bounce, elastic"


## One tween (not "Tween": Godot's own class)
class Motion:
	extends RefCounted
	## the object as the script named it (a node, or a card's part as {part, card}), its node, and its property (lower case);
	## null and "" for a value of its own
	var object: Variant = null
	var node: Object = null
	var property := ""
	var name := ""
	## the object whose script wrote it, and the card shown then
	var asker: Object = null
	var home: HZCard = null
	## seconds one way, the delay, how many times (0: until stopped), there and back, the curve
	var secs := 0.0
	var delay := 0.0
	var loops := 1
	var back := false
	var curve := HZTimelines.EASE
	var kind := NUMBERS
	var from := PackedFloat64Array()
	var to := PackedFloat64Array()
	var by := PackedFloat64Array()
	## the first value as written or read, the last one as written (null: worked out)
	var from_text := ""
	var to_text: Variant = null
	var from_given := false
	## on the game clock: when it starts to move (after its delay)
	var begins := 0.0
	var moving := false
	## takes whole numbers only (rounded as it is set); its colour is written #AARRGGBB; set without text
	var whole := false
	var hash := false
	var direct := false
	## what it holds (claim)
	var bits := 0
	var key: Variant = null
	var gone := false
	## BLEND: the change of camera it steps
	var blend: Variant = null

	func once() -> float:
		return 2 * secs if back else secs

	func total() -> float:
		return INF if loops == 0 else loops * once()


## A message to send once the values are in; last: of a tween that is over
class Say:
	extends RefCounted
	var to: Object
	var message: StringName
	var params: Array
	var tween: Motion
	var last: bool
	func _init(p_to: Object, p_message: StringName, p_params: Array, p_tween: Motion, p_last: bool) -> void:
		to = p_to
		message = p_message
		params = p_params
		tween = p_tween
		last = p_last


var hz: Node
## All of them, in the order they were started; those of a node by its instance id
var _all: Array[Motion] = []
var _of := {}
## The one whose value is being set now (its own set does not end it)
var _applying: Motion = null
var _advancing := false


func _init(runtime: Node) -> void:
	hz = runtime


func none() -> bool:
	return _all.is_empty()


func count() -> int:
	return _all.size()


func _add(t: Motion) -> void:
	_all.append(t)
	if t.node != null:
		var id: int = t.node.get_instance_id()
		if not _of.has(id):
			_of[id] = []
		_of[id].append(t)


## Those that go (many at once: the list is gone through one time)
func _remove(some: Array) -> void:
	if some.is_empty():
		return
	for t: Motion in some:
		if t.gone:
			continue
		t.gone = true
		if t.kind == BLEND:
			HZFollow3D.blend_end(t.blend) # (over, stopped or taken over: the new camera's own picture)
		for id in _ids(t):
			var mine = _of.get(id)
			if mine != null:
				mine.erase(t)
				if mine.is_empty():
					_of.erase(id)
	_all.assign(_all.filter(func(t: Motion) -> bool: return not t.gone))


## The instance id its node is kept by (a node freed since: looked for)
func _ids(t: Motion) -> Array:
	if t.object == null:
		return []
	if is_instance_valid(t.node):
		return [t.node.get_instance_id()]
	var out := []
	for id in _of:
		if _of[id].has(t):
			out.append(id)
	return out


# ---------------------------------------------------------------------------------------------- tween … (§3.1, §3.2)

## Properties that are a number at times but nothing to go through on the way (what a thing is, not how it looks)
const NOT_MOVED := ["text", "script", "name", "id", "number", "partnumber", "icon", "family", "layer", "menuhistory",
	"selectedline", "htmltext", "rtftext", "visible", "behavior", "template", "tweening", "reverbsize"]


## Where the time of a tween comes from: {secs, delay, loops, back, curve, name}
func _timed(t: Motion, time: Dictionary) -> void:
	t.name = time.name
	t.secs = time.secs
	t.delay = time.delay
	t.loops = time.loops
	t.back = time.back
	t.curve = time.curve


## tween the property of object [from] to|by …: the property now, checked here: an error is the statement's, none comes on
## the way. With from the object has that value at once, also while the delay lasts.
func start(m: HZMessage, obj: Variant, written: String, from: Variant, to: String, by: bool, time: Dictionary) -> void:
	var cd: HZCard = hz.this_card
	if cd == null:
		return
	var p := written.to_lower()
	if not _time_ok(m, time):
		return
	var n: Object = _node(obj)
	if n == null:
		_cannot(m, written, obj)
		return
	if p in NOT_MOVED and not _own(n, p):
		_cannot(m, written, obj)
		return
	var t := Motion.new()
	t.object = obj
	t.node = n
	t.property = p
	t.asker = m.me
	t.home = cd
	_timed(t, time)
	_claim(t)
	if n is HZSprite and t.bits & (_X | _Y) != 0:
		hz.walks.was_set(n, "loc") # (a sprite that walks by itself: the later one has it, PATHFINDING-2D-SPEC-ja.md §5)
	t.from_given = from != null
	_settle() # (one of its own that is over by now is done first)
	if p == "camera" and (n == cd or n is HZBackground and n == hz.background_of()) and hz.view3d != null:
		_blend(m, t, obj, written, from, to, by, cd)
		return
	var now: String = hz.str_of(hz.get_prop(m, obj, StringName(p)))
	if m.stopped:
		return
	if now == "" and from == null and not (n is HZShape) and (n is HZPart or n is HZLayer or n is HZStack) and not _own(n, p) \
			and not _colour_property(n, p, now, to):
		hz._error(m, hz._t("Cannot understand property %s of %s" % [written, hz._name_of(obj, "")], "%sのプロパティ%sがわかりません" % [hz._name_of(obj, ""), written]))
		return
	if n is HZNode3D and p in ["rotation", "quaternion", "worldrotation"]:
		t.kind = SPIN if by else TURN
		var wanted := 4 if p == "quaternion" else 3
		if by:
			var d = numbers(to)
			if d == null or d.size() != 3:
				_counts(m, written, 3, to)
				return
			t.by = d
		else:
			var q = _turn(to, wanted)
			if q == null:
				_counts(m, written, wanted, to)
				return
			t.to = q
			t.to_text = to
		if from == null:
			t.from = _turn_now(n, p)
		else:
			var q = _turn(from, wanted)
			if q == null:
				_counts(m, written, wanted, from)
				return
			t.from = q
	elif _colour_property(n, p, now, to):
		if by:
			_cannot(m, written, obj)
			return
		t.kind = COLOUR
		t.hash = n is HZShape or now.begins_with("#")
		var c = colour(to)
		if c == null:
			hz._error(m, hz._t("%s needs a colour (r,g,b)", "%s には色(r,g,b)が必要です") % written)
			return
		t.to = c
		t.to_text = to
		c = colour(now if from == null else from)
		if c == null:
			if from == null:
				_no_value(m, written, now)
			else:
				hz._error(m, hz._t("%s needs a colour (r,g,b)", "%s には色(r,g,b)が必要です") % written)
			return
		t.from = c
	else:
		t.kind = NUMBERS
		t.whole = _whole_numbers(n, p)
		var a = numbers(now if from == null else from)
		var goal = numbers(to)
		if goal == null:
			_needs_number(m, "by" if by else "to", to)
			return
		if a == null:
			if from == null:
				_no_value(m, written, now)
			else:
				_needs_number(m, "from", from)
			return
		# (one number is all its axes)
		if p == "scale" and goal.size() == 1 and a.size() > 1:
			goal = _same(goal[0], a.size())
		if p == "scale" and a.size() == 1 and goal.size() > 1:
			a = _same(a[0], goal.size())
		t.from = a
		if goal.size() != a.size():
			_counts(m, written, a.size(), to)
			return
		if by:
			t.by = goal
		else:
			if t.whole: # (as set takes them)
				for i in goal.size():
					goal[i] = float(int(goal[i]))
			if n is HZNode3D and p == "view" and goal.size() == 7: # (a camera's turn the near way round: FOLLOW-CAMERA-3D-SPEC-ja.md §3.5)
				for i in range(3, 6):
					goal[i] = a[i] + HZFollow3D.View.wrap_deg(goal[i] - a[i])
			t.to = goal
			t.to_text = to if not t.whole else _joined(goal, true)
		if n is HZShape and p == "opacity":
			var end: float = a[0] + goal[0] if by else goal[0]
			if end < 0 or end > 100:
				hz._error(m, hz._t("opacity must be between 0 and 100", "opacityは0から100で指定してください"))
				return
		t.direct = n is HZSprite and p in ["loc", "location", "rotation", "scale", "opacity"] \
			or n is HZNode3D and p in ["position", "loc3d", "scale"]
	t.from_text = now if from == null else from
	_work(t)
	# the first value in: with from the object goes there; without it the same value again, to see that it can be set
	var was: bool = hz.changes.dirty
	_applying = t
	hz.set_prop(m, obj, StringName(p), t.from_text)
	_applying = null
	if m.stopped:
		return
	if not t.from_given:
		hz.changes.dirty = was
	_remove(_conflicting(n, t.bits, t.key, null))
	_begin(t, cd)


## tween the camera of this card [from "A"] to "B": the camera is B at once, and the picture goes from what was shown (from A's)
## to B's over the time (FOLLOW-CAMERA-3D-SPEC-ja.md §3.4). A later change of the camera ends it, as a set ends a tween.
func _blend(m: HZMessage, t: Motion, obj: Variant, written: String, from: Variant, to: String, by: bool, cd: HZCard) -> void:
	if by:
		_cannot(m, written, obj)
		return
	t.kind = BLEND
	t.from = PackedFloat64Array([0])
	t.to = PackedFloat64Array([1])
	t.from_text = hz.str_of(hz.get_prop(m, obj, StringName(t.property)))
	t.to_text = to
	t.from_given = true
	var b = HZFollow3D.blend_before("" if from == null else str(from))
	if b is String:
		hz._error(m, b)
		return
	hz.set_prop(m, obj, StringName(t.property), to) # (the camera from now on: an error is the statement's)
	if m.stopped:
		return
	t.blend = b
	HZFollow3D.blend_begin(b)
	_remove(_conflicting(t.node, t.bits, t.key, null))
	_begin(t, cd)


## tween name from … to … in …: a value of its own, sent to the object whose script wrote it
func start_value(m: HZMessage, from: String, to: String, by: bool, time: Dictionary) -> void:
	var cd: HZCard = hz.this_card
	if cd == null or not _time_ok(m, time):
		return
	_settle()
	var t := Motion.new()
	t.asker = m.me
	t.home = cd
	_timed(t, time)
	t.from_given = true
	var a = numbers(from)
	var goal = numbers(to)
	if a != null and goal != null:
		t.kind = NUMBERS
		t.from = a
		if goal.size() != a.size():
			_counts(m, "from", a.size(), to)
			return
		if by:
			t.by = goal
		else:
			t.to = goal
			t.to_text = to
	else:
		t.kind = COLOUR
		var c = colour(from)
		if c == null:
			_needs_number(m, "from", from)
			return
		var d = null if by else colour(to)
		if d == null:
			_needs_number(m, "by" if by else "to", to)
			return
		t.from = c
		t.to = d
		t.to_text = to
	t.from_text = from
	_work(t)
	var low := t.name.to_lower()
	_remove(_all.filter(func(o: Motion) -> bool: return o.object == null and o.name.to_lower() == low))
	_begin(t, cd)


func _time_ok(m: HZMessage, time: Dictionary) -> bool:
	if time.loops == 0 and not time.secs > 0:
		hz._error(m, hz._t("A tween that loops until it is stopped needs a time above 0", "止めるまで繰り返す tween には 0 より長い時間が要ります"))
		return false
	if _all.size() >= MAX:
		hz._error(m, hz._t("Too many tweens (%s)", "tween が多すぎます(%s まで)") % str(MAX))
		return false
	return true


func _begin(t: Motion, cd: HZCard) -> void:
	t.begins = hz.game.clock + t.delay
	t.moving = not t.delay > 0
	if not t.delay > 0 and not t.total() > 0 or not _shown(t, cd):
		# (no time, or an object of a card not shown: as a set)
		if t.object != null:
			_put(t, 0.0 if t.back else 1.0, true)
		var says: Array = []
		_says(t, says, says)
		_post(cd, says)
		return
	_add(t)


## Where by ends, from where it starts
func _work(t: Motion) -> void:
	if t.by.is_empty() or t.kind != NUMBERS:
		return
	t.to = PackedFloat64Array()
	for i in t.from.size():
		t.to.append(roundi_even(t.from[i] + t.by[i]) if t.whole else t.from[i] + t.by[i])


static func roundi_even(x: float) -> float:
	return HZ._rint(x)


## Its delay is over: without from it starts at what the property is now
func _start_moving(t: Motion) -> void:
	t.moving = true
	if t.object == null or t.from_given or not t.delay > 0:
		return
	if t.kind == TURN or t.kind == SPIN:
		t.from = _turn_now(t.node, t.property)
		return
	var m := HZMessage.new(&"", [], hz.this_card, hz.this_card)
	var quiet := _hush()
	var now: String = hz.str_of(hz.get_prop(m, t.object, StringName(t.property)))
	if _hushed(quiet):
		return
	var v = colour(now) if t.kind == COLOUR else numbers(now)
	if v != null and t.kind == NUMBERS and v.size() == 1 and t.from.size() > 1 and t.property == "scale":
		v = _same(v[0], t.from.size())
	if v == null or v.size() != t.from.size():
		return # (what it was when the tween was written, then)
	t.from = v
	t.from_text = now
	_work(t)


func _cannot(m: HZMessage, written: String, obj: Variant) -> void:
	hz._error(m, hz._t("tween can't move the %s of a %s" % [written, _type_name(obj)], "tween では %s の %s を動かせません" % [_type_name(obj), written]))


func _counts(m: HZMessage, property: String, wanted: int, value: String) -> void:
	hz._error(m, hz._t("tween needs as many numbers as the %s has (%s): %s", "tween には %s と同じ個数の数(%s 個)が要ります: %s") % [property, str(wanted), value])


func _no_value(m: HZMessage, property: String, now: String) -> void:
	hz._error(m, hz._t("The %s is no number or colour now (%s): give the tween its first value with from",
		"今の %s は数でも色でもありません(%s)。from で始めの値を書いてください") % [property, now])


func _needs_number(m: HZMessage, word: String, value: String) -> void:
	hz._error(m, hz._t("tween needs a number for its %s: %s", "tween の %s には数が要ります: %s") % [word, value])


func _type_name(obj: Variant) -> String:
	var n: Object = _node(obj)
	if n is HZSprite:
		return ("bkgnd" if n.owner_layer() is HZBackground else "card") + " sprite"
	if n is HZNode3D:
		return hz.node_type_name(n)
	return hz._type_word(obj)


static func _same(v: float, n: int) -> PackedFloat64Array:
	var a := PackedFloat64Array()
	a.resize(n)
	a.fill(v)
	return a


# ---------------------------------------------------------------------------------------------- values

## The numbers of a comma list, or null when one of them is none
static func numbers(s: String) -> Variant:
	if s.strip_edges() == "":
		return null
	var out := PackedFloat64Array()
	for part in s.split(","):
		var x := part.strip_edges()
		if not x.is_valid_float():
			return null
		var v := x.to_float()
		if not is_finite(v):
			return null
		out.append(v)
	return out


## A number as a script sees it: six decimals at most, no exponent (Tweens.text)
static func text(v: float) -> String:
	var u := int(floor(v * 1e6 + 0.5))
	var a := absi(u)
	var s := ("-" if u < 0 else "") + str(a / 1000000)
	var frac := a % 1000000
	if frac == 0:
		return s
	var digits := str(frac + 1000000).substr(1)
	while digits.ends_with("0"):
		digits = digits.substr(0, digits.length() - 1)
	return s + "." + digits


static func _joined(v: PackedFloat64Array, whole: bool) -> String:
	var out := PackedStringArray()
	for x in v:
		out.append(str(int(floor(x + 0.5))) if whole else text(x))
	return ",".join(out)


## The built-in colours of a part, card or background (one of the author's own ends in "color" too)
const PART_COLOURS := ["color", "colour", "textcolor", "forecolor", "foregroundcolor", "backcolor", "backgroundcolor",
	"hilitecolor", "textoutlinecolor", "fill", "stroke", "gradientstart", "gradientend"]


## A property of the author's the object has now (OObject.userProp)
func _own(n: Object, p: String) -> bool:
	if n is HZSprite or n is HZNode3D or n is HZTileLayer or n is HZTileset:
		return hz._user_props_of(n).has(p)
	return n.has_meta(StringName("hz_" + p)) and not p in PART_COLOURS and not p in WHOLE


func _colour_property(n: Object, p: String, now: String, to: String) -> bool:
	if p == "keycolor":
		return false
	if _own(n, p):
		# (a script's own property: a colour only when it is not numbers: theColor "red", "#ff0000")
		return numbers(now) == null and colour(now) != null and colour(to) != null
	return p.ends_with("color") or p.ends_with("colour") or p in ["fill", "stroke", "tint", "emissive", "gradientstart", "gradientend"]


## red, green, blue and alpha (0 to 255) of a colour's text, or null when it is none
static func colour(s: String) -> Variant:
	var v := s.strip_edges()
	if v == "" or v.to_lower() == "none":
		return null
	if v.find(",") > 0:
		var n = numbers(v)
		if n == null or n.size() != 3 and n.size() != 4:
			return null
		var most := 0.0
		for x: float in n:
			if x < 0 or x > 65535:
				return null
			most = maxf(most, x)
		var by := 256.0 if most > 255 else 1.0 # (the older 16-bit form)
		return PackedFloat64Array([floorf(n[0] / by), floorf(n[1] / by), floorf(n[2] / by), floorf(n[3] / by) if n.size() == 4 else 255.0])
	var c := HZNode3D.shape_colour(v)
	if c == -1:
		return null
	# (shape_colour gives black for a word that is no colour)
	if c == 0xff000000 and v.to_lower() != "black" and not _black(v):
		return null
	return PackedFloat64Array([(c >> 16) & 255, (c >> 8) & 255, c & 255, (c >> 24) & 255])


## (#|0x)?[fF]{0,2}0+ : black written as a number
static func _black(v: String) -> bool:
	var t := v.to_lower()
	if t.begins_with("#"):
		t = t.substr(1)
	elif t.begins_with("0x"):
		t = t.substr(2)
	for i in 2:
		if t.begins_with("f"):
			t = t.substr(1)
	return t != "" and t.lstrip("0") == ""


static func _colour_text(c: PackedFloat64Array, hashed: bool) -> String:
	var v: Array[int] = []
	for x in c:
		v.append(clampi(int(floor(x + 0.5)), 0, 255))
	return "#%02X%02X%02X%02X" % [v[3], v[0], v[1], v[2]] if hashed else "%d,%d,%d" % [v[0], v[1], v[2]]


## A 3D turn written as degrees x,y,z or as a quaternion (its four numbers), or null
static func _turn(value: String, wanted: int) -> Variant:
	var v = numbers(value)
	if v == null or v.size() != wanted:
		return null
	if wanted == 4:
		return _quat(HZNode3D._qnorm(v[0], v[1], v[2], v[3]))
	return _quat(HZNode3D.quat_from_euler(v[0], v[1], v[2]))


static func _quat(q: Quaternion) -> PackedFloat64Array:
	return PackedFloat64Array([q.x, q.y, q.z, q.w])


func _turn_now(n: HZNode3D, p: String) -> PackedFloat64Array:
	n.read()
	if n.kind == HZNode3D.MODEL:
		HZWalk3D.catch_up(n)
	return _quat(n.world_rotation() if p == "worldrotation" else n.hz_rotation)


## Between two turns the short way (Math3D.quatSlerp)
static func slerp_turn(a: PackedFloat64Array, b: PackedFloat64Array, u: float) -> Quaternion:
	var d := a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]
	var flip := 1.0
	if d < 0:
		d = -d
		flip = -1.0
	var s0 := 1 - u
	var s1 := u
	if d <= 0.9995:
		var th := acos(minf(1, d))
		var sn := sin(th)
		s0 = sin((1 - u) * th) / sn
		s1 = sin(u * th) / sn
	s1 *= flip
	return HZNode3D._qnorm(s0 * a[0] + s1 * b[0], s0 * a[1] + s1 * b[1], s0 * a[2] + s1 * b[2], s0 * a[3] + s1 * b[3])


## The properties of parts, cards and windows that hold whole numbers
const WHOLE := ["loc", "location", "left", "top", "right", "bottom", "topleft", "botright", "bottomright", "rect", "rectangle",
	"width", "height", "textsize", "textheight", "titlewidth", "linesize", "opacity", "blendlevel", "blendinglevel", "scroll",
	"hscroll", "vscroll", "startvalue", "endvalue", "thumbsize", "thumbposition", "lineinc", "pageinc"]


func _whole_numbers(n: Object, p: String) -> bool:
	return p in WHOLE and not (n is HZSprite or n is HZNode3D or n is HZEmitter2D or n is HZPictureLayer2D or n is HZTileLayer)


# ---------------------------------------------------------------------------------------------- what a property holds (§5)

const _X := 1
const _Y := 2
const _W := 4
const _H := 8
const _PLACE3D := 16
const _TURN3D := 32


## The properties that are the same thing: the place of a part across and down, its width and height, a 3D node's place and
## turn; the rest by their name (an object's two names for one property as one)
func _claim(t: Motion) -> void:
	t.bits = 0 if _own(t.node, t.property) else _bits(t.node, t.property)
	t.key = null if t.bits != 0 else _alias(t.node, t.property)


static func _bits(n: Object, p: String) -> int:
	if n is HZNode3D:
		match p:
			"position", "loc3d", "worldposition":
				return _PLACE3D
			"rotation", "quaternion", "worldrotation":
				return _TURN3D
			"transform", "view":
				return _PLACE3D | _TURN3D
		return 0
	match p:
		"left", "right":
			return _X
		"top", "bottom":
			return _Y
		"loc", "location", "topleft", "botright", "bottomright":
			return _X | _Y
		"width":
			return _W
		"height":
			return _H
		"rect", "rectangle":
			return _X | _Y | _W | _H
	return 0


static func _alias(n: Object, p: String) -> String:
	var shape := n is HZShape
	match p:
		"colour":
			return "color"
		"blendlevel":
			return "opacity" if shape else "blendinglevel"
		"foregroundcolor", "forecolor", "textcolor":
			return "stroke" if shape else "color"
		"backgroundcolor", "backcolor":
			return "fill" if shape else "backcolor"
	return p


## The tweens of the node that hold one of these, but not this one
func _conflicting(n: Object, bits: int, key: Variant, but: Motion) -> Array:
	var out := []
	for t: Motion in _of.get(n.get_instance_id(), []):
		if t != but and (t.bits & bits != 0 or t.key != null and key != null and t.key == key):
			out.append(t)
	return out


## A property was set (HZ.set_prop, before it is): its tween ends there, without tweenDone
func was_set(obj: Variant, prop: String) -> void:
	if _all.is_empty():
		return
	var n: Object = _node(obj)
	if n == null or not _of.has(n.get_instance_id()):
		return
	var p := prop.to_lower()
	var bits := 0 if _own(n, p) else _bits(n, p)
	_remove(_conflicting(n, bits, null if bits != 0 else _alias(n, p), _applying))


# ---------------------------------------------------------------------------------------------- moving

## The errors of a set or a get kept quiet: what was going on before, and whether there was one
func _hush() -> bool:
	var was: bool = hz._quiet_failed
	hz._quiet += 1
	hz._quiet_failed = false
	return was


func _hushed(was: bool) -> bool:
	var failed: bool = hz._quiet_failed
	hz._quiet -= 1
	hz._quiet_failed = was
	return failed


## Sets its property from a text; false when it does not take the value
func _set_text(t: Motion, value: String) -> bool:
	var was := _applying
	_applying = t
	var m := HZMessage.new(&"", [], hz.this_card, hz.this_card)
	var quiet := _hush()
	hz.set_prop(m, t.object, StringName(t.property), value)
	var failed := _hushed(quiet)
	_applying = was
	return not failed


## Where it is at the part k of its way (0 to 1; past it for overshoot and elastic), or its first or last value as written
func _put(t: Motion, k: float, end: bool) -> void:
	if t.kind == BLEND:
		if not end:
			HZFollow3D.blend_at(t.blend, k)
			return
		HZFollow3D.blend_end(t.blend)
		if k < 1:
			_set_text(t, t.from_text) # (stopped at its start: the camera it came from)
		return
	if end:
		var exact: Variant = t.to_text if k >= 1 else t.from_text
		if exact != null and (t.kind != TURN and t.kind != SPIN or k >= 1 or t.from_given):
			_set_text(t, exact)
			return
	if not _value(t, k):
		# a property that takes whole numbers only (not one of WHOLE): those from here on; a value it does not take: not this one
		if t.kind == NUMBERS and not t.whole:
			t.whole = true
			_value(t, k)


static func _mixed(t: Motion, k: float) -> PackedFloat64Array:
	var v := PackedFloat64Array()
	for i in t.from.size():
		v.append(t.from[i] + (t.to[i] - t.from[i]) * k)
	return v


static func _value_text(t: Motion, k: float) -> String:
	return _colour_text(_mixed(t, k), t.hash) if t.kind == COLOUR else _joined(_mixed(t, k), t.whole)


func _value(t: Motion, k: float) -> bool:
	if t.kind == TURN or t.kind == SPIN:
		var q: Quaternion
		if t.kind == TURN:
			q = slerp_turn(t.from, t.to, k)
		else:
			q = HZNode3D.quat_from_euler(t.by[0] * k, t.by[1] * k, t.by[2] * k) * Quaternion(t.from[0], t.from[1], t.from[2], t.from[3])
		var n := t.node as HZNode3D
		_stop_walk(n)
		if t.property == "worldrotation":
			n.set_world_rotation(q)
		else:
			n.hz_rotation = HZNode3D._qnorm(q.x, q.y, q.z, q.w)
			n.changed()
		return true
	if t.kind == COLOUR:
		return _set_text(t, _value_text(t, k))
	var v := _mixed(t, k)
	if k < 0 or k > 1:
		# (past the end: not below 0 for a size, not out of 0 to 100)
		var size: bool = t.property in ["scale", "width", "height", "textsize"]
		var percent: bool = t.property in ["opacity", "blendlevel", "blendinglevel"]
		if size or percent:
			for i in v.size():
				if percent:
					v[i] = clampf(v[i], 0, 100)
				elif t.from[i] >= 0 and t.to[i] >= 0:
					v[i] = maxf(0, v[i])
	return _put_numbers(t, v)


func _put_numbers(t: Motion, v: PackedFloat64Array) -> bool:
	if not t.direct:
		return _set_text(t, _joined(v, t.whole))
	if t.node is HZSprite:
		var s := t.node as HZSprite
		match t.property:
			"rotation":
				s.turn = v[0]
			"opacity":
				s.opacity = clampf(v[0], 0, 100)
			"scale":
				s.scale_x = v[0]
				s.scale_y = v[1] if v.size() > 1 else v[0]
			_:
				s.x = v[0]
				s.y = v[1]
		return true
	var n := t.node as HZNode3D
	if t.property == "scale":
		n.hz_scale = Vector3(v[0], v[0], v[0]) if v.size() < 3 else Vector3(v[0], v[1], v[2])
	else:
		_stop_walk(n)
		n.hz_position = Vector3(v[0], v[1], v[2])
	n.changed()
	return true


func _stop_walk(n: HZNode3D) -> void:
	if n.kind == HZNode3D.MODEL and n.world() != null:
		n.world().stop_walk(n)
	HZFollow3D.placed(n) # (a camera that follows: set aside where it is, FOLLOW-CAMERA-3D-SPEC-ja.md §5)


## How far it is now: seconds since it started to move (below 0: its delay). The clock is a sum of the ticks' lengths: to the
## millionth, so thirty ticks of a 60th are half a second.
func _elapsed(t: Motion) -> float:
	return roundf((hz.game.clock - t.begins) * 1e6) / 1e6


## The part of its way covered after e seconds
static func _way(t: Motion, e: float) -> float:
	var p: float = fmod(e, t.once()) / t.secs
	if p > 1:
		p = 2 - p # (on the way back: the same curve backwards)
	return curve(t.curve, p)


## The part of the way covered at this part (0 to 1) of the time (Easing.apply)
static func curve(kind: int, t: float) -> float:
	if t <= 0:
		return 0.0
	if t >= 1:
		return 1.0
	if kind == 100:
		# four parabolas: the fall, then rebounds to 1/4, 1/16 and 1/64 of the height
		var a := 7.5625
		var d := 2.75
		if t < 1 / d:
			return a * t * t
		if t < 2 / d:
			t -= 1.5 / d
			return a * t * t + 0.75
		if t < 2.5 / d:
			t -= 2.25 / d
			return a * t * t + 0.9375
		t -= 2.625 / d
		return a * t * t + 0.984375
	if kind == 101:
		return pow(2, -10 * t) * sin((t - 0.075) * (2 * PI) / 0.3) + 1
	return HZTimelines.curve(kind, t)


## Every tween where the game clock says: the values on the way (with moves), those that are over at their last value and
## gone. What there is to send comes back, the tweenSteps (with values) first, then the tweenDones, in the order the tweens
## were started: all the values are in by then.
func _advance(moves: bool, values: bool) -> Array:
	if _advancing or _all.is_empty():
		return []
	_advancing = true
	var steps: Array = []
	var dones: Array = []
	var over: Array = []
	var lost: Array = []
	var was: bool = hz.changes.dirty
	for t: Motion in _all.duplicate():
		if t.gone:
			continue
		if t.object != null and not _alive(t):
			lost.append(t)
			continue
		var e := _elapsed(t)
		if e < 0:
			continue
		if not t.moving:
			_start_moving(t)
		if e >= t.total():
			over.append(t)
			continue
		if t.object == null:
			if values:
				steps.append(Say.new(t.asker, &"tweenStep", [t.name, _value_text(t, _way(t, e))], t, false))
			continue
		if moves:
			_put(t, _way(t, e), false)
	hz.changes.dirty = was # (the values on the way are not changes to save: §6)
	_remove(lost)
	over = over.filter(func(t: Motion) -> bool: return not t.gone)
	_remove(over)
	for t: Motion in over:
		if t.object != null:
			_put(t, 0.0 if t.back else 1.0, true)
			_changed(t)
		_says(t, steps, dones)
	_advancing = false
	steps.append_array(dones)
	return steps


func _says(t: Motion, steps: Array, dones: Array) -> void:
	if t.object == null:
		var last: String = _value_text(t, 0.0 if t.back else 1.0)
		if t.kind != COLOUR:
			last = t.from_text if t.back else (t.to_text if t.to_text != null else last)
		steps.append(Say.new(t.asker, &"tweenStep", [t.name, last], t, true))
	dones.append(Say.new(t.asker if t.object == null else t.node, &"tweenDone", [t.name, t.property], t, true))


## Its last value is a change to keep, as a set's (not of an object spawned for the run)
func _changed(t: Motion) -> void:
	if not (t.node is HZSprite and t.node.spawned):
		hz.changes.dirty = true


# ---------------------------------------------------------------------------------------------- objects

## The node of an object a script named (a background's part seen from another card: that part)
func _node(obj: Variant) -> Object:
	var n: Variant = hz.node_of(obj)
	if n is Dictionary:
		return hz._script_node(n)
	return n if n is Object else null


## Whether the object is still there
func _alive(t: Motion) -> bool:
	if not is_instance_valid(t.node):
		return false
	if t.node is HZSprite:
		return hz.game.alive(t.node)
	if t.node is HZNode3D.Material3D:
		return is_instance_valid((t.node as HZNode3D.Material3D).node)
	if t.node is Node:
		var n := t.node as Node
		if hz.is_leaving(n):
			return false
		return n is HZLayer or n is HZStack or n.get_parent() != null
	return true


## The card or background its object is on (null: the stack, a value)
func _place(t: Motion) -> HZLayer:
	var n: Variant = t.node
	if n is HZNode3D.Material3D:
		n = n.node
	if n is HZSprite:
		return n.owner_layer() as HZLayer
	if n is HZNode3D:
		n = hz._node_owner(n)
	while n is Node:
		if n is HZLayer:
			return n
		n = n.get_parent()
	return null


func _shown(t: Motion, cd: HZCard) -> bool:
	if cd == null:
		return false
	var on := _place(t)
	if t.object is Dictionary and t.object.has("part") and int(t.object.card) != cd.hz_id:
		return false # (the part on another card of the background)
	if on == null:
		return t.home == cd
	return on == cd or on == hz.background_of()


# ---------------------------------------------------------------------------------------------- when (§7.2)

## In a step of the card's game (HZGame._tick), or at a physics tick of a card whose game does not run
func step(cd: HZCard) -> void:
	if _all.is_empty():
		return
	await _deliver(cd, _advance(true, true))


## The same when no tick of the game is round it: the messages are handlers of their own
func step_alone(cd: HZCard) -> void:
	if _all.is_empty():
		return
	var says := _advance(true, true)
	if not says.is_empty():
		await run_posted([cd, says])


## A handler waits: the properties go on, what there is to send is sent after it
func wait_step() -> void:
	if not _all.is_empty() and hz.this_card != null:
		_post(hz.this_card, _advance(true, false))


## Those that are over by the clock put at their last value (a script asks, or stops one)
func _settle() -> void:
	if not _all.is_empty() and hz.this_card != null:
		_post(hz.this_card, _advance(false, false))


## To send when the handler that runs is done (HZ._process takes it from the queue)
func _post(cd: HZCard, says: Array) -> void:
	if not says.is_empty():
		hz._queue.append([null, &"tweens", [[cd, says]]])


func run_posted(what: Array) -> void:
	hz._busy += 1
	await _deliver(what[0], what[1])
	hz._busy -= 1
	hz._settle()


func _deliver(cd: HZCard, says: Array) -> void:
	for i in says.size():
		var s: Say = says[i]
		var now: HZCard = hz.this_card
		var t := s.tween
		if now != cd and not (now != null and t.object != null and _alive(t) and _shown(t, now)):
			continue # (a message before went to another card)
		if not is_instance_valid(s.to) or t.object != null and not _alive(t):
			continue
		if t.gone and not s.last:
			continue # (stopped by a message before)
		# (a sound channel has no script and nothing above it: the card hears of it)
		var to: Variant = now if s.to is HZChannels.Channel else s.to
		var m := HZMessage.new(s.message, s.params, to, to)
		var errors: int = hz.error_count
		await hz._dispatch(m, hz._path(to), "on_" + str(s.message).to_lower())
		if hz.error_count != errors:
			# (the error was shown: a value whose tweenStep fails goes no further)
			if s.message == &"tweenStep":
				_remove([t])
			_post(cd, says.slice(i + 1))
			return


# ---------------------------------------------------------------------------------------------- another card

## The card is left for another whose background is bg (null: the stack closes), before it is kept: its tweens are over, at
## their last value - one that loops until it is stopped back at its first - without tweenDone (§5). Those of a background
## the next card has go on.
func leave(bg: HZBackground) -> void:
	if not _all.is_empty():
		_end(_all.filter(func(t: Motion) -> bool: return bg == null or not _alive(t) or _place(t) != bg))


## Another card is shown: what leave did not see
func visit(cd: HZCard) -> void:
	if not _all.is_empty():
		_end(_all.filter(func(t: Motion) -> bool: return not _alive(t) or not _shown(t, cd)))


func _end(over: Array) -> void:
	_remove(over)
	for t: Motion in over:
		if t.object == null or not _alive(t):
			continue
		if t.loops > 0:
			_put(t, 0.0 if t.back else 1.0, true)
			_changed(t)
		else:
			var was: bool = hz.changes.dirty
			_put(t, 0.0, true)
			if not t.from_given:
				hz.changes.dirty = was # (as it was before the tween: nothing to save)


## The stack's changes are written while some go on (the game put away for now: a phone may end it there): what is written has
## them where the card would be left with them, then they are where they were
func at_rest(write: Callable) -> void:
	var held := _all.filter(func(t: Motion) -> bool: return t.object != null and t.moving and _alive(t))
	for t: Motion in held:
		_put(t, 0.0 if t.back or t.loops == 0 else 1.0, true)
	write.call()
	for t: Motion in held:
		_put(t, _way(t, maxf(0, minf(_elapsed(t), t.total()))) if t.secs > 0 else 1.0, false)


# ---------------------------------------------------------------------------------------------- stop tween, the tweening, the tweens (§3.3)

## stop tween name | stop tweens of object | stop tweens (name and object null: all of the card shown) [at end]
func stop(name: Variant, obj: Variant, at_end: bool) -> void:
	_settle()
	var low: String = str(name).strip_edges().to_lower() if name != null else ""
	var n: Object = _node(obj) if obj != null else null
	var over := _all.filter(func(t: Motion) -> bool:
		if name != null:
			return low != "" and t.name.to_lower() == low
		return obj == null or t.object != null and t.node == n)
	_remove(over)
	for t: Motion in over:
		if t.object == null or not _alive(t):
			continue
		if at_end:
			_put(t, 0.0 if t.back else 1.0, true)
		if at_end or t.moving:
			_changed(t) # (it stays where it is: a change as a set's)


## the tweening of an object: whether one of its properties is on its way (or waits for its delay)
func tweening(obj: Variant) -> bool:
	_settle()
	var n: Object = _node(obj)
	return n != null and _of.has(n.get_instance_id())


## the tweens: a line each, name,property,object (the first two may be empty), in the order they were started
func list() -> String:
	_settle()
	var out := PackedStringArray()
	for t: Motion in _all:
		if t.object == null:
			out.append(t.name + ",,")
		elif _alive(t):
			out.append(t.name + "," + t.property + "," + _id_name(t))
	return "\n".join(out)


func _id_name(t: Motion) -> String:
	if t.node is HZNode3D.Material3D:
		return "material3D %d" % (t.node.slot + 1)
	if t.node is HZStack:
		return hz._type_word(t.node)
	return _type_name(t.object) + " id " + str(t.node.hz_id if "hz_id" in t.node else 0)


# ---------------------------------------------------------------------------------------------- the statements (TweenWords)

## tween …, read by HZTalk: ["tween", property or null, object spec, name, from, to, by, secs, unit, options]
func run(ctx: Dictionary, st: Dictionary) -> void:
	var m: HZMessage = ctx.m
	var secs = await _number(ctx, st.secs, "in")
	if secs == null:
		return
	var time := {"secs": maxf(0, secs * st.unit), "delay": 0.0, "loops": 1, "back": st.back, "curve": HZTimelines.EASE, "name": ""}
	for o in st.options:
		match o[0]:
			"with":
				var curve_name: String = hz.str_of(await hz.talk._eval(ctx, o[1]))
				if m.stopped:
					return
				var k = CURVES.get(curve_name.strip_edges().to_lower())
				if k == null:
					hz._error(m, hz._t("No such easing: %s. Use one of: %s", "%s という曲線はありません。次のどれかを使ってください: %s") % [curve_name, CURVE_WORDS])
					return
				time.curve = k
			"after":
				var d = await _number(ctx, o[1], "after")
				if d == null:
					return
				time.delay = maxf(0, d * o[2])
			"looping":
				if o[1] == null:
					time.loops = 0
					continue
				var d = await _number(ctx, o[1], "looping")
				if d == null:
					return
				time.loops = mini(1000000000, int(floor(d + 0.5)))
				if time.loops < 1:
					hz._error(m, hz._t("%s must be above 0", "%s は 0 より大きくしてください") % "looping")
					return
			"as":
				time.name = hz.str_of(await hz.talk._eval(ctx, o[1])).strip_edges()
				if m.stopped:
					return
	var from = null if st.from == null else hz.str_of(await hz.talk._eval(ctx, st.from))
	var to: String = hz.str_of(await hz.talk._eval(ctx, st.to))
	if m.stopped:
		return
	if st.property == null:
		time.name = hz.str_of(await hz.talk._eval(ctx, st.name)).strip_edges()
		if m.stopped:
			return
		if time.name == "":
			hz._error(m, st.usage)
			return
		start_value(m, from, to, st.by, time)
		return
	var obj = await object_of(ctx, st.object)
	if m.stopped:
		return
	if obj == null:
		hz._error(m, hz._t("Cannot identify the object to change with %s", "%s で変える物が分かりません") % "tween")
		return
	start(m, obj, st.property, from, to, st.by, time)


func _number(ctx: Dictionary, e: Array, what: String) -> Variant:
	var v: String = hz.str_of(await hz.talk._eval(ctx, e)).strip_edges()
	if ctx.m.stopped:
		return null
	if not v.is_valid_float() or not is_finite(v.to_float()):
		_needs_number(ctx.m, what, v)
		return null
	return v.to_float()


## The object the words name, as set takes them: ["obj", spec], or ["value", expression] that holds one's name
func object_of(ctx: Dictionary, ref: Array) -> Variant:
	if ref[0] == "obj":
		return await hz.talk.object(ctx, ref[1], false)
	return await hz.talk.object_of_value(ctx, await hz.talk._eval(ctx, ref[1]))


## stop tween <name> | stop tweens [of <object>] [at end], read by HZTalk: ["stoptween", name, object, at end]
func run_stop(ctx: Dictionary, st: Array) -> void:
	var m: HZMessage = ctx.m
	var name = null
	var obj = null
	if st[1] != null:
		name = hz.str_of(await hz.talk._eval(ctx, st[1]))
	elif st[2] != null:
		obj = await object_of(ctx, st[2])
		if obj == null and not m.stopped:
			hz._error(m, hz._t("Cannot identify the object to change with %s", "%s で変える物が分かりません") % "stop tweens")
	if not m.stopped:
		stop(name, obj, st[3])
