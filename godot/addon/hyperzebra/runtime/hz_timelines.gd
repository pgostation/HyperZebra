class_name HZTimelines
extends RefCounted
## HyperZebra's timelines (Show: a card's or the stack's BGM, sounds, motions, card switches, markers and tempo on one clock)
## and card animations (Timeline.Clip), played as HyperZebra plays them (GODOT-INTEROP-SPEC-ja.md §5.6): the same sums
## (Timeline.Track.at, the curves, the colours mixed a channel at a time, MotionPath's lookup), the same clocks (a card's
## runs only while it is shown: AnimationSession, TimelinePlayer; a timeline's: ShowPlayer), the same order of cues, the
## same rules (a value a script set is left alone until the next play or seek; a motion moves its part from its first key).
## What they give a part is laid on its Control (HZPart.hz_pose, its own values kept in hz_own); a 3D node's on its drawn
## transform (HZNode3D.tl); the card's 3D look on the look drawn. The stack's data: HZStackData.timelines_json (GodotTimelines).

const HOLD := 0
const LINEAR := 1
const EASE := 2
const EASE_IN := 3
const EASE_OUT := 4
const OVERSHOOT := 5
const CUES_PER_TICK := 128
const MARKERS_PER_TICK := 128
const MAX_MS := 86400000
## A button's properties of the legacy tweens (AnimationProperties)
const ANIMATION_PROPERTIES := ["animationloc", "animationopacity", "animationduration", "animationreset"]

## The lowest and highest value of x (Timeline.Property.range)
const RANGES := {"BLUR": [0.0, 32.0], "BRIGHTNESS": [0.0, 400.0], "CONTRAST": [0.0, 400.0], "SATURATE": [0.0, 400.0],
	"HUE": [-360.0, 360.0], "GRAYSCALE": [0.0, 100.0], "SEPIA": [0.0, 100.0], "INVERT": [0.0, 100.0], "OPACITY": [0.0, 100.0],
	"PATH": [0.0, 100.0], "SCALE": [1.0, 1000.0], "SCALE3D": [1.0, 100000.0], "LIGHT3D": [0.0, 100000.0],
	"EXPOSURE3D": [-3.0, 3.0], "CONTRAST3D": [0.5, 2.0], "SATURATION3D": [0.0, 2.0], "WARMTH3D": [-1.0, 1.0],
	"VIGNETTE3D": [0.0, 1.0], "BLOOM3D": [0.0, 4.0], "RGBSHIFT": [0.0, 50.0], "GLITCH": [0.0, 100.0], "SCANLINES": [0.0, 100.0],
	"VIGNETTE": [0.0, 100.0], "GRAIN": [0.0, 100.0], "GLOW": [0.0, 100.0], "ZOOMBLUR": [0.0, 100.0], "EXPRESSION3D": [0.0, 100.0],
	"PIXELATE": [1.0, 64.0]}
const COLOURS := {"FILL": true, "STROKE": true, "TEXT_COLOR": true, "LIGHT_COLOR3D": true}
## The card's 3D look a value changes (Timeline.Property.lookKey)
const LOOK_KEYS := {"EXPOSURE3D": "exposure", "CONTRAST3D": "contrast", "SATURATION3D": "saturation", "WARMTH3D": "warmth",
	"VIGNETTE3D": "vignette", "BLOOM3D": "bloom"}
## What a script setting a part's property stops a timeline moving (AnimationSession.modelPropertyChanged)
const OVERRIDES := {"loc": "POSITION", "location": "POSITION", "topleft": "POSITION", "left": "POSITION", "top": "POSITION",
	"right": "POSITION", "bottom": "POSITION", "rect": "POSITION", "rectangle": "POSITION", "visible": "VISIBLE",
	"rotation": "ROTATION", "opacity": "OPACITY", "fill": "FILL", "stroke": "STROKE"}

var hz
## The stack's timelines as GodotTimelines wrote them: {"stack": [show…], "cards": {"id": {"shows", "clips"}}, "paths": {}}
var data := {}
## A clock for checking (µs): when 0 or more it is the time in place of the monotonic clock (ScriptedMovie.MovieHost's)
var clock_us := -1

## The card animations' state by card id (AnimationSession.Card: its clock, its runs, the clips started once)
var _cards := {}
var _active_id := -0x7fffffff
var _last_now := 0
## The timelines playing (ShowPlayer): at most one of a card, one of the stack
var card_run: ShowRun = null
var stack_run: ShowRun = null
var _order := 0
## The tracks' levels the scripts set, by timeline and track: {levelKey: {trackKey: [volume, pan]}}
var _levels := {}
## The parts posed in the last frame, and the 3D nodes moved
var _posed: Array = []
var _moved3d: Array = []
## the 3D models given expressions in the last frame
var _faced3d: Array = []
var _looked := false
var _look_key := ""
## The values given the card in the last frame (its look, its effects): {property: [x, y, z]}
var card_values := {}
## The camera values of the last frame by node id (Camera3DTrack: in place of where the camera draws from)
var camera_values := {}
var _parsed := false
## Whether a script set a button's animationLoc or animationOpacity
var _tweened := false
## What the timelines give each panel of the card shown in the last frame (HZPanel → values)
var _panel_values := {}


func _init(owner) -> void:
	hz = owner


func now_us() -> int:
	return clock_us if clock_us >= 0 else Time.get_ticks_usec()


## The stack's data read (once)
func load_data(json: String) -> void:
	_parsed = true
	data = {}
	if json.strip_edges() == "":
		return
	var d = JSON.parse_string(json)
	if not (d is Dictionary):
		push_error("HyperZebra: the timelines cannot be read")
		return
	for s in d.get("stack", []):
		_prepare_show(s)
	for c in d.get("cards", {}).values():
		for s in c.get("shows", []):
			_prepare_show(s)
		for cl in c.get("clips", []):
			_prepare_clip(cl)
			cl.source = _whole_target(cl.get("source"))
	data = d


## A target as JSON gives it ([background, type, id], the numbers as floats) with whole numbers: compared with a part's
static func _whole_target(t: Variant) -> Variant:
	return [int(t[0]), str(t[1]), int(t[2])] if t is Array and t.size() == 3 else null


## Whether there is anything to play: timelines, card animations, or a button's tweens a script set
func has_any() -> bool:
	if not _parsed and hz.stack != null and hz.stack.data != null:
		load_data(hz.stack.data.timelines_json)
	return not data.is_empty() or _tweened


# ---------------------------------------------------------------------------------------------- tracks

## A track made ready to sample: its keys in packed arrays, what kind of value it is
static func _prepare_track(t: Dictionary) -> void:
	var keys: Array = t.keys
	var ms := PackedInt64Array()
	var kx := PackedFloat64Array()
	var ky := PackedFloat64Array()
	var kz := PackedFloat64Array()
	var kc := PackedInt32Array()
	for k in keys:
		ms.append(int(k[0]))
		kx.append(float(k[1]))
		ky.append(float(k[2]))
		kz.append(float(k[3]))
		kc.append(int(k[4]))
	t.ms = ms
	t.kx = kx
	t.ky = ky
	t.kz = kz
	t.kc = kc
	var p: String = t.property
	t.held = p == "VISIBLE" or p == "ICON"
	t.colour = COLOURS.has(p)
	t.range = RANGES.get(p, null)
	var g = t.target
	t.key = str(int(g[0])) + "|" + str(g[1]) + "|" + str(int(g[2]))
	t.affected = "POSITION" if p == "PATH" else p
	t.first_ms = ms[0]
	t.last_ms = ms[ms.size() - 1]


func _prepare_show(s: Dictionary) -> void:
	var by_part := {}
	var cards := {}
	for mo in s.get("motions", []):
		_prepare_track(mo)
		var k: String = str(int(mo.card)) + "/" + mo.key
		if not by_part.has(k):
			by_part[k] = []
		by_part[k].append(mo)
		cards[int(mo.card)] = true
	s.by_part = by_part
	s.motion_cards = cards
	s.source = _whole_target(s.get("source"))
	var names := {}
	for n in s.get("tracks", []):
		names[str(n).strip_edges().to_lower()] = true
	s.track_keys = names
	if s.has("analysis"):
		s.analysis.cache = {}


func _prepare_clip(c: Dictionary) -> void:
	for t in c.get("tracks", []):
		_prepare_track(t)


## The share of the way covered at t (0-1) of the time (Timeline.Curve.apply)
static func curve(kind: int, t: float) -> float:
	match kind:
		HOLD:
			return 0.0
		EASE:
			return t * t * (3 - 2 * t)
		EASE_IN:
			return t * t
		EASE_OUT:
			return t * (2 - t)
		OVERSHOOT:
			if t <= 0:
				return 0.0
			if t >= 1:
				return 1.0
			return 1 + 2.70158 * (t - 1) * (t - 1) * (t - 1) + 1.70158 * (t - 1) * (t - 1)
	return t


## Two colours (ARGB as numbers) mixed a channel at a time (Timeline.Track.mix)
static func _mix(a: float, b: float, t: float) -> float:
	var ai := int(a)
	var bi := int(b)
	var result := 0
	for shift in [0, 8, 16, 24]:
		var from: int = (ai >> shift) & 255
		var to: int = (bi >> shift) & 255
		result |= clampi(int(floor(from + (to - from) * t + 0.5)), 0, 255) << shift
	return float(result)


## The track's value at us: [x, y, z] (Timeline.Track.at)
static func at(t: Dictionary, us: int) -> Array:
	var ms: PackedInt64Array = t.ms
	var kx: PackedFloat64Array = t.kx
	var ky: PackedFloat64Array = t.ky
	var kz: PackedFloat64Array = t.kz
	var kc: PackedInt32Array = t.kc
	var n := ms.size()
	var low := 0
	var high := n
	while low < high:
		var mid := (low + high) >> 1
		if ms[mid] * 1000 <= us:
			low = mid + 1
		else:
			high = mid
	var a := maxi(0, low - 1)
	if low == 0 or low == n or t.held or kc[a] == HOLD or us == ms[a] * 1000:
		return [kx[a], ky[a], kz[a]]
	var b := low
	var f := (us - ms[a] * 1000) / ((ms[b] - ms[a]) * 1000.0)
	f = curve(kc[a], f)
	if t.colour:
		return [_mix(kx[a], kx[b], clampf(f, 0.0, 1.0)), 0.0, 0.0]
	var x: float = kx[a] + (kx[b] - kx[a]) * f
	var y: float = ky[a] + (ky[b] - ky[a]) * f
	var z: float = kz[a] + (kz[b] - kz[a]) * f
	var r = t.range
	if r != null:
		x = maxf(r[0], minf(r[1], x))
		if t.property == "SCALE" or t.property == "SCALE3D":
			y = maxf(r[0], minf(r[1], y))
		if t.property == "SCALE3D":
			z = maxf(r[0], minf(r[1], z))
	if t.property == "TURN3D":
		y = maxf(-90.0, minf(90.0, y))
	return [x, y, z]


## The track's value at sample into part (property → [x, y, z]); a motion path gives a position and a direction
## (TimelinePlayer.sampleTrack)
func _sample(t: Dictionary, sample: int, part: Dictionary) -> void:
	var p: String = t.property
	if p == "EXPRESSION3D":
		return
	var key := at(t, sample)
	if p == "PATH":
		var binding: Dictionary = t.path
		var path = data.get("paths", {}).get(binding.guide, null)
		if path == null:
			return
		var point := path_at(path, key[0] / 100, binding.constantSpeed)
		part["POSITION"] = [point[0] + binding.x, point[1] + binding.y, 0.0]
		var direction: float = point[2]
		if sample > 0 and at(t, sample - 1000)[0] > key[0]:
			direction += 180
		part["PATH"] = [direction if binding.tangent else 0.0, 0.0, 0.0]
	else:
		part[p] = key
		if p == "POSITION":
			part.erase("PATH")


# ---------------------------------------------------------------------------------------------- motion paths

## A point of a cubic segment and its direction (MotionPath.Segment.at): [x, y, degrees]
static func _segment_at(s: PackedFloat64Array, i: int, t: float) -> Array:
	var x0 := s[i]
	var y0 := s[i + 1]
	var x1 := s[i + 2]
	var y1 := s[i + 3]
	var x2 := s[i + 4]
	var y2 := s[i + 5]
	var x3 := s[i + 6]
	var y3 := s[i + 7]
	var a := 1 - t
	var dx := a * a * (x1 - x0) + 2 * a * t * (x2 - x1) + t * t * (x3 - x2)
	var dy := a * a * (y1 - y0) + 2 * a * t * (y2 - y1) + t * t * (y3 - y2)
	if dx == 0 and dy == 0:
		var near := minf(1, t + .0001) if t < .5 else maxf(0, t - .0001)
		var b := 1 - near
		dx = b * b * (x1 - x0) + 2 * b * near * (x2 - x1) + near * near * (x3 - x2)
		dy = b * b * (y1 - y0) + 2 * b * near * (y2 - y1) + near * near * (y3 - y2)
	return [a * a * a * x0 + 3 * a * a * t * x1 + 3 * a * t * t * x2 + t * t * t * x3,
		a * a * a * y0 + 3 * a * a * t * y1 + 3 * a * t * t * y2 + t * t * t * y3, atan2(dy, dx) * 180 / PI]


## Where a path is at fraction (0-1) of it, by time or by length (MotionPath.at): [x, y, direction]
static func path_at(path: Array, fraction: float, constant_speed: bool) -> Array:
	if not (path[0] is PackedFloat64Array):
		path[0] = PackedFloat64Array(path[0])
		path[1] = PackedFloat64Array(path[1])
		path[2] = PackedFloat64Array(path[2])
	var seg: PackedFloat64Array = path[0]
	var lengths: PackedFloat64Array = path[1]
	var params: PackedFloat64Array = path[2]
	var count := seg.size() / 8
	var progress := minf(1, maxf(0, fraction))
	var parameter := progress * count
	if constant_speed and progress > 0 and progress < 1 and lengths[lengths.size() - 1] > 0:
		var distance := progress * lengths[lengths.size() - 1]
		var i := lengths.bsearch(distance, true)
		if i < lengths.size() and lengths[i] == distance:
			parameter = params[i]
		else:
			var ratio := (distance - lengths[i - 1]) / (lengths[i] - lengths[i - 1])
			parameter = params[i - 1] + ratio * (params[i] - params[i - 1])
	var index := mini(count - 1, int(parameter))
	return _segment_at(seg, index * 8, parameter - index)


# ---------------------------------------------------------------------------------------------- the card animations

## A run of a card animation (TimelinePlayer.Run); its sound on the monotonic clock
class ClipRun:
	var clip: Dictionary
	var overridden := {}
	var elapsed := 0
	var anchor := 0
	var cycle := 0
	var marker := 0
	var playing := false
	var error := ""
	var voice: AudioStreamPlayer = null

	func _init(c: Dictionary) -> void:
		clip = c

	func cycle_us() -> int:
		return int(clip.duration) * 1000

	func end() -> int:
		return 0x7fffffffffffffff if int(clip.repeat) == 0 else int(clip.delay) * 1000 + cycle_us() * int(clip.repeat)

	func audio_start() -> int:
		return (int(clip.delay) + int(clip.audio.start)) * 1000

	func playback_end() -> int:
		if clip.audio == null:
			return end()
		return mini(end(), audio_start() + int(clip.audio.duration) * 1000)

	## The time in the clip (-1 before its delay, its cycle at the end: Timeline.Clip.sample)
	func sample(t: int) -> int:
		if t < int(clip.delay) * 1000:
			return -1
		if t >= end():
			return cycle_us()
		return (t - int(clip.delay) * 1000) % cycle_us()

	func wall_time(now: int) -> int:
		return mini(playback_end(), elapsed + maxi(0, now - anchor))

	func current(now: int) -> int:
		return wall_time(now) if playing else elapsed

	func finished(now: int) -> bool:
		return current(now) >= playback_end()

	func start(now: int) -> void:
		anchor = now
		playing = true
		error = ""

	func pause(now: int) -> void:
		elapsed = current(now)
		playing = false
		close_audio()

	func close_audio() -> void:
		if voice != null and is_instance_valid(voice):
			voice.queue_free()
		voice = null

	func marker_time() -> int:
		var ms: Array = clip.markers
		if ms.is_empty() or int(clip.repeat) != 0 and cycle >= int(clip.repeat):
			return 0x7fffffffffffffff
		return int(clip.delay) * 1000 + cycle * cycle_us() + int(ms[marker][0]) * 1000

	func next_marker() -> void:
		marker += 1
		if marker == clip.markers.size():
			marker = 0
			cycle += 1

	func skip_markers(us: int) -> void:
		marker = 0
		cycle = maxi(0, us - int(clip.delay) * 1000) / cycle_us()
		while marker_time() <= us:
			next_marker()


## A card's state (AnimationSession.Card): its clock, its card animations' runs (the last promoted last), the clips started
## once (OPEN_CARD), whether idle started one, the legacy tweens of its parts
class CardState:
	var us := 0
	var runs: Array = []
	var started := {}
	var idle_started := false
	var tweens := {}


func _card(id: int) -> CardState:
	if not _cards.has(id):
		_cards[id] = CardState.new()
	return _cards[id]


func _clips_of(id: int) -> Array:
	return data.get("cards", {}).get(str(id), {}).get("clips", [])


func _shows_of(id: int) -> Array:
	return data.get("cards", {}).get(str(id), {}).get("shows", [])


func _card_id() -> int:
	return int(hz.this_card.hz_id) if hz.this_card != null else 0


## The card shown now: the clock goes on for it (AnimationSession.visit); a card left pauses its runs
func visit(now: int) -> void:
	if hz.this_card == null:
		return
	var id := _card_id()
	if _active_id != id:
		if _cards.has(_active_id):
			_leave(_cards[_active_id])
		_active_id = id
		_last_now = now
		card_shown(id)
	var c := _card(id)
	if now >= _last_now:
		c.us += now - _last_now
		_last_now = now


## The card shown is about to be left (hz._show): its clock moves up to now, the parts posed get their own values back and
## the 3D nodes theirs (the card's runs pause when the next card's first frame comes: visit)
func leave_card() -> void:
	if hz.this_card == null:
		return
	visit(now_us())
	if _cards.has(_active_id):
		_leave(_cards[_active_id])
		_active_id = -0x7fffffff
	for p in _posed:
		if is_instance_valid(p):
			unpose(p)
	_posed = []
	for n in _moved3d:
		if is_instance_valid(n):
			n.set_timeline({})
	_moved3d = []
	for n in _faced3d:
		if is_instance_valid(n):
			n.set_expressions(null)
	_faced3d = []
	camera_values = {}


func _leave(c: CardState) -> void:
	for r in c.runs:
		r.pause(c.us)
	c.idle_started = false
	for k in c.tweens:
		var s: Dictionary = c.tweens[k]
		for w in ["x", "y", "opacity"]:
			if s.get(w) != null:
				var tw: Array = s[w]
				var v := _tween(tw, c.us)
				s[w] = [v, v, tw[2], 0]


func _run_of(c: CardState, clip: Dictionary) -> ClipRun:
	for r in c.runs:
		if r.clip == clip:
			return r
	return null


func _promote(c: CardState, r: ClipRun) -> void:
	for i in c.runs.size():
		if c.runs[i].clip == r.clip:
			if c.runs[i] != r:
				c.runs[i].close_audio()
			c.runs.remove_at(i)
			break
	c.runs.append(r)


func _start_clip(c: CardState, r: ClipRun, now: int) -> void:
	if r.clip.audio != null:
		# (a card has one soundtrack at a time; other timed clips keep running)
		for o in c.runs:
			if o != r and o.clip.audio != null and o.playing:
				o.pause(now)
	r.start(now)


## An event starts the clips set to start on it (TimelinePlayer.event): trigger OPEN_CARD, IDLE, MOUSE_UP
func _clip_event(trigger: String, source: Variant, panel_source: Variant = null) -> bool:
	var id := _card_id()
	var clips := _clips_of(id)
	if clips.is_empty():
		return false
	var c := _card(id)
	if trigger == "IDLE":
		if c.idle_started:
			return false
		c.idle_started = true
	var changed := false
	for clip in clips:
		var tr: String = clip.trigger
		if tr != trigger and not (trigger == "OPEN_CARD" and tr == "OPEN_CARD_EACH"):
			continue
		if trigger == "MOUSE_UP" and clip.source != source and (panel_source == null or clip.source != panel_source):
			continue
		if (tr == "OPEN_CARD" or tr == "IDLE"):
			if c.started.has(clip.name):
				continue
			c.started[clip.name] = true
		var r := ClipRun.new(clip)
		_start_clip(c, r, c.us)
		_promote(c, r)
		changed = true
	return changed


## animation play|pause|stop|reset|seek|status|time|error of a card animation (TimelinePlayer.control)
func _clip_control(clip: Dictionary, action: String, us: int) -> String:
	var c := _card(_card_id())
	var now := c.us
	var r := _run_of(c, clip)
	match action:
		"status":
			if r == null:
				return "stopped"
			if r.error != "":
				return "unavailable"
			if r.finished(now):
				return "finished"
			if not r.playing:
				return "paused"
			return "playing"
		"error":
			return "" if r == null else r.error
		"time":
			return str(0 if r == null else r.current(now) / 1000)
		"reset":
			if r != null:
				r.close_audio()
				c.runs.erase(r)
			return ""
		"pause", "stop":
			if r != null:
				r.pause(now)
				r.skip_markers(r.elapsed)
			return ""
	if r == null:
		r = ClipRun.new(clip)
	r.overridden.clear()
	if action == "seek":
		r.pause(now)
		r.elapsed = mini(us, r.playback_end())
		r.skip_markers(r.elapsed)
	elif not r.playing:
		if r.finished(now):
			r.elapsed = 0
			r.cycle = 0
			r.marker = 0
		_start_clip(c, r, now)
	_promote(c, r)
	return ""


## A frame of the card's animations: their sounds, their markers (TimelinePlayer.tick)
func _clips_tick(c: CardState) -> void:
	var now := c.us
	for r in c.runs.duplicate():
		if r.playing:
			_clip_voice(r, now)
			_emit_markers(r, now)
			if r.finished(now) and r.marker_time() > r.current(now):
				r.pause(now)
		elif r.finished(now) and r.marker_time() <= r.elapsed:
			_emit_markers(r, now)


func _emit_markers(r: ClipRun, now: int) -> void:
	var t := r.current(now)
	var count := 0
	while count < MARKERS_PER_TICK and r.marker_time() <= t:
		var m: Array = r.clip.markers[r.marker]
		hz.post(hz.this_card, &"animationMarker", [r.clip.name, m[1], str(int(m[0]))])
		r.next_marker()
		count += 1


## The clip's sound on the monotonic clock: from its start (and compensation) while the clip plays
func _clip_voice(r: ClipRun, now: int) -> void:
	if r.clip.audio == null or str(r.clip.audio.path) == "":
		return
	var t := r.current(now)
	var pos := t - r.audio_start() - int(r.clip.audio.compensation) * 1000
	var ends := r.audio_start() + int(r.clip.audio.duration) * 1000
	if pos < 0 or t >= ends:
		r.close_audio()
		return
	if r.voice == null:
		var stream = load(str(r.clip.audio.path))
		if not (stream is AudioStream):
			return
		r.voice = AudioStreamPlayer.new()
		r.voice.stream = stream
		hz.add_child(r.voice)
		r.voice.play(pos / 1e6)


## What the card's animations give the part (or the card) with this key now (TimelinePlayer.values; the time to the ms)
func _clip_values(c: CardState, key: String) -> Variant:
	var out = null
	var sample_now := c.us / 1000 * 1000
	for r in c.runs:
		var elapsed: int = r.current(sample_now)
		var sample: int = r.sample(elapsed)
		if sample < 0:
			continue
		if sample == 0 and elapsed > int(r.clip.delay) * 1000 and r.finished(sample_now):
			sample = r.cycle_us()
		var skipped: Dictionary = r.overridden.get(key, {})
		for t in r.clip.tracks:
			if t.key != key or skipped.has(t.affected):
				continue
			if out == null:
				out = {}
			_sample(t, sample, out)
	return out


# ---------------------------------------------------------------------------------------------- the timelines

## A timeline playing (ShowPlayer.Run)
class ShowRun:
	var def: Dictionary
	## the card a card timeline belongs to; 0 for the stack's
	var card := 0
	var duration_us := 0
	var overridden := {}
	var elapsed := 0
	var anchor := 0
	var order := 0
	var playing := false
	var finished := false
	var silent := false
	var generation := 0
	var cue := 0
	var error := ""
	## the sounds sounding: index in def.sounds → AudioStreamPlayer
	var voices := {}

	func _init(d: Dictionary, c: int) -> void:
		def = d
		card = c
		duration_us = int(d.duration) * 1000

	func time(now: int) -> int:
		if not playing:
			return elapsed
		return mini(duration_us, elapsed + maxi(0, now - anchor))

	func skip_cues() -> void:
		cue = 0
		var cues: Array = def.cues
		while cue < cues.size() and int(cues[cue][0]) * 1000 <= elapsed:
			cue += 1

	func status() -> String:
		if error != "":
			return "unavailable"
		if finished:
			return "finished"
		if not playing:
			return "paused"
		return "playing"

	func close_audio() -> void:
		for v in voices.values():
			if is_instance_valid(v):
				v.queue_free()
		voices.clear()


func _show_run_of(def: Dictionary, card: int) -> ShowRun:
	var r := stack_run if def.stack else card_run
	return r if r != null and r.def == def and r.card == card else null


func _install(r: ShowRun) -> void:
	var old := stack_run if r.def.stack else card_run
	if old != null and old != r:
		_stop(old)
	if r.def.stack:
		stack_run = r
	else:
		card_run = r


func _stop(r: ShowRun) -> void:
	r.close_audio()
	r.playing = false
	r.generation += 1
	if r == card_run:
		card_run = null
	if r == stack_run:
		stack_run = null


## The card shown is now this one: a card timeline of another card stops (ShowPlayer.cardShown)
func card_shown(id: int) -> void:
	if card_run != null and card_run.card != id:
		_stop(card_run)


## play (silent: without its sound), pause, stop, seek (to us), time, status, error of a timeline (ShowPlayer.control)
func _show_control(def: Dictionary, card: int, action: String, us: int, silent: bool) -> String:
	var r := _show_run_of(def, card)
	var now := now_us()
	match action:
		"status":
			if r != null:
				_advance(r, now, true)
			return "stopped" if r == null else r.status()
		"error":
			return "" if r == null else r.error
		"time":
			if r != null:
				_advance(r, now, true)
			return str(0 if r == null else r.time(now) / 1000)
		"stop":
			if r != null:
				_stop(r)
			return ""
		"pause":
			if r != null and r.playing:
				_advance(r, now, true)
				r.elapsed = r.time(now)
				r.playing = false
				r.close_audio()
			return ""
		"seek":
			if r == null:
				r = ShowRun.new(def, card)
				_install(r)
			r.close_audio()
			r.playing = false
			r.finished = false
			r.error = ""
			r.elapsed = maxi(0, mini(us, r.duration_us))
			r.generation += 1
			r.overridden.clear()
			r.skip_cues()
			_order += 1
			r.order = _order
			return ""
		"play":
			if r == null:
				r = ShowRun.new(def, card)
				_install(r)
			r.overridden.clear()
			_order += 1
			r.order = _order
			if r.playing:
				return ""
			if r.finished or r.elapsed >= r.duration_us:
				r.elapsed = 0
				r.cue = 0
				r.finished = false
			r.silent = silent
			r.error = ""
			r.playing = true
			r.anchor = now
			return ""
	return ""


## The run's time moved on, its end handled (a loop starts again), its cues queued (ShowPlayer.advance)
func _advance(r: ShowRun, now: int, cues: bool) -> void:
	if not r.playing:
		return
	r.elapsed = mini(r.duration_us, r.elapsed + maxi(0, now - r.anchor))
	r.anchor = now
	if cues:
		_queue_cues(r)
	if r.elapsed < r.duration_us:
		return
	if r.def.loop:
		if not cues:
			r.skip_cues()
		r.elapsed = 0
		r.cue = 0
		r.anchor = now
		r.close_audio()
		if cues:
			_queue_cues(r)
	else:
		r.elapsed = r.duration_us
		r.playing = false
		r.finished = true
		r.close_audio()


## The card switches, beats and markers due, as ordinary messages (ShowPlayer.queueCues; dropped when the run was stopped
## or sought, or the card changed, by the time they come up)
func _queue_cues(r: ShowRun) -> void:
	var cues: Array = r.def.cues
	var count := 0
	while count < CUES_PER_TICK and r.cue < cues.size() and int(cues[r.cue][0]) * 1000 <= r.elapsed:
		var q: Array = cues[r.cue]
		r.cue += 1
		count += 1
		var generation := r.generation
		var owner := r
		var valid := func() -> bool:
			return owner.generation == generation and (owner == card_run or owner == stack_run) and hz.this_card != null \
				and (owner.card == 0 or _card_id() == owner.card)
		var kind := int(q[1])
		if kind == 0:
			var to := int(q[2])
			var command: String = q[3]
			hz.post_cue(func() -> bool: return valid.call() and _card_id() != to, null, &"", [command])
			continue
		var receiver = hz.stack if r.card == 0 else hz.this_card
		if kind == 1:
			# (only to a handler there is: a message ten times a second would fill the message watcher)
			hz.post_cue(func() -> bool: return valid.call() and hz._handles(receiver, &"animationbeat"), receiver, &"animationBeat",
				[r.def.name, str(int(q[2])), str(int(q[3]))])
		else:
			hz.post_cue(valid, receiver, &"animationMarker", [r.def.name, q[2], str(int(q[0]))])


## What the timelines playing give the part with this key on the card now (ShowPlayer.values); null when none moves it
func _show_values(card: int, key: String, now: int) -> Variant:
	var runs := [stack_run, card_run]
	if stack_run != null and card_run != null and stack_run.order > card_run.order:
		runs = [card_run, stack_run]
	var out = null
	for r in runs:
		if r == null or r.card != 0 and r.card != card:
			continue
		var t: int = r.time(now)
		var motion_card := card if r.card == 0 else 0
		var own: Array = r.def.by_part.get(str(motion_card) + "/" + key, [])
		if own.is_empty():
			continue
		var skipped: Dictionary = r.overridden.get(str(card) + "/" + key, {})
		for mo in own:
			if t < int(mo.first_ms) * 1000:
				continue
			if skipped.has(mo.affected):
				continue
			if out == null:
				out = {}
			_sample(mo, t, out)
	return out


## The expression weights (channel: %) the timelines give the 3D node with this key on the card now, by channel in order
## (ShowPlayer.expressions); null when none
func _show_expressions(card: int, key: String, now: int) -> Variant:
	var runs := [stack_run, card_run]
	if stack_run != null and card_run != null and stack_run.order > card_run.order:
		runs = [card_run, stack_run]
	var out = null
	for r in runs:
		if r == null or r.card != 0 and r.card != card:
			continue
		var t: int = r.time(now)
		var own: Array = r.def.by_part.get(str(card if r.card == 0 else 0) + "/" + key, [])
		for mo in own:
			if str(mo.property) != "EXPRESSION3D" or t < int(mo.first_ms) * 1000:
				continue
			if out == null:
				out = {}
			out[str(mo.get("channel", ""))] = at(mo, t)[0]
	if out == null:
		return null
	var names: Array = out.keys()
	names.sort()
	var sorted := {}
	for k in names:
		sorted[k] = out[k]
	return sorted


## The keys of the targets of a type the timelines move on the card (ShowPlayer.valuesOfType)
func _show_keys(card: int, type: String) -> Array:
	var out := []
	for r in [stack_run, card_run]:
		if r == null or r.card != 0 and r.card != card:
			continue
		var prefix := str(card if r.card == 0 else 0) + "/"
		for k in r.def.by_part:
			if k.begins_with(prefix):
				var key: String = k.substr(prefix.length())
				if key.split("|")[1] == type and not out.has(key):
					out.append(key)
	return out


func _shows_move(card: int) -> bool:
	for r in [stack_run, card_run]:
		if r == null or r.card != 0 and r.card != card:
			continue
		if r.def.motion_cards.has(card if r.card == 0 else 0):
			return true
	return false


func _shows_active() -> bool:
	return card_run != null or stack_run != null


## The timeline's sounds on the monotonic clock: each placed sound from its time, at its volume, fades and pan with the
## tracks' levels (ShowMix.gainOf, fade)
func _show_voices(r: ShowRun, now: int) -> void:
	if r.silent or not r.playing:
		r.close_audio()
		return
	var t := r.time(now) / 1000.0
	var sounds: Array = r.def.sounds
	var levels: Dictionary = _levels.get(_level_key(r.def, r.card), {})
	for i in sounds.size():
		var s: Dictionary = sounds[i]
		var at_ms := float(s.at)
		var end_ms := at_ms + float(s.duration)
		var on := t >= at_ms and t < end_ms and str(s.path) != ""
		var v: AudioStreamPlayer = r.voices.get(i)
		if not on:
			if v != null:
				v.queue_free()
				r.voices.erase(i)
			continue
		var level = levels.get(str(s.name).strip_edges().to_lower(), null) if str(s.name) != "" else null
		var lv: float = 100.0 if level == null else float(level[0])
		var lp: float = 0.0 if level == null else float(level[1])
		var gain: float = float(s.volume) / 100.0 * lv / 100.0
		var pan := clampf(float(s.pan) + lp, -100, 100) / 100.0
		var g := 1.0
		if int(s.fadeIn) > 0 and t - at_ms < float(s.fadeIn):
			g *= (t - at_ms) / float(s.fadeIn)
		if int(s.fadeOut) > 0 and end_ms - t <= float(s.fadeOut):
			g *= maxf(0.0, (end_ms - t) / float(s.fadeOut))
		var db := linear_to_db(gain * g) if gain * g > 0.00001 else -80.0
		if v == null:
			var stream = load(str(s.path))
			if not (stream is AudioStream):
				continue
			v = AudioStreamPlayer.new()
			v.stream = stream
			v.volume_db = db
			v.bus = _pan_bus(pan)
			hz.add_child(v)
			v.play((t - at_ms) / 1000.0)
			r.voices[i] = v
		else:
			v.volume_db = db
			var bus := _pan_bus(pan)
			if v.bus != bus:
				v.bus = bus


## The bus that pans by this much (-1..1): Master when not at all (Godot's panner: GODOT-INTEROP-SPEC-ja.md §5.6)
func _pan_bus(pan: float) -> StringName:
	var n := roundi(pan * 100)
	if n == 0:
		return &"Master"
	var bus_name := "HZPan%d" % n
	var i := AudioServer.get_bus_index(bus_name)
	if i < 0:
		AudioServer.add_bus()
		i = AudioServer.bus_count - 1
		AudioServer.set_bus_name(i, bus_name)
		AudioServer.set_bus_send(i, &"Master")
		var p := AudioEffectPanner.new()
		p.pan = n / 100.0
		AudioServer.add_bus_effect(i, p)
	return StringName(bus_name)


# ---------------------------------------------------------------------------------------------- frames

## One frame: the clocks move on, cues and markers go, the sounds follow, the poses are laid on the parts and nodes
func tick() -> void:
	if not _parsed:
		load_data(hz.stack.data.timelines_json if hz.stack != null and hz.stack.data != null else "")
	if hz.stack == null or hz.this_card == null:
		return
	if data.is_empty() and _posed.is_empty() and _moved3d.is_empty() and _faced3d.is_empty() and not _tweened and not _panel_hidden():
		return
	var now := now_us()
	visit(now)
	var c := _card(_card_id())
	_clips_tick(c)
	for r in [stack_run, card_run]:
		if r != null:
			_advance(r, now, true)
			_show_voices(r, now)
	apply(now)


## What the card animations and timelines give each part, 3D node and the card now, laid on them
func apply(now: int) -> void:
	var card := _card_id()
	var c := _card(card)
	var clips_on := not c.runs.is_empty()
	var shows_on := _shows_active() and _shows_move(card)
	var keys := {}
	if clips_on:
		for r in c.runs:
			for t in r.clip.tracks:
				keys[t.key] = true
	if shows_on:
		for r in [stack_run, card_run]:
			if r == null or r.card != 0 and r.card != card:
				continue
			var prefix := str(card if r.card == 0 else 0) + "/"
			for k in r.def.by_part:
				if k.begins_with(prefix):
					keys[k.substr(prefix.length())] = true
	for k in c.tweens:
		keys[k] = true
	var posed := []
	var moved := []
	var faced := []
	card_values = {}
	camera_values = {}
	var panel_vals := {}
	var part_vals := {}
	for key in keys:
		var parts: PackedStringArray = key.split("|")
		var type := parts[1]
		# (a 3D node and the card: the timelines' values alone, Node3DTrack.liveValues, Node3DTrack.look)
		var values = (_show_values(card, key, now) if shows_on else null) if type == "card" or type == "node3d" \
			else _values(c, card, key, now, clips_on, shows_on)
		if type == "card":
			if values != null:
				card_values = values
			continue
		if type == "node3d":
			var n = _node3d(int(parts[2]))
			if n == null:
				continue
			# (a model's expressions by name: ShowPlayer.expressions, Node3DTrack.prepare)
			if shows_on and n.kind == HZNode3D.MODEL:
				var faces = _show_expressions(card, key, now)
				if faces != null:
					n.set_expressions(faces)
					faced.append(n)
			if values == null or values.is_empty():
				continue
			if n.kind == HZNode3D.CAMERA:
				camera_values[n.hz_id] = values
				continue
			n.set_timeline(values)
			moved.append(n)
			continue
		if type == "panel":
			var pn = _panel(int(parts[0]), int(parts[2]))
			if pn != null and values != null and not values.is_empty():
				panel_vals[pn] = values
			continue
		var p = _part(int(parts[0]), type, int(parts[2]))
		if p == null:
			continue
		part_vals[p] = values
	# (the parts of a panel a timeline moves or that is hidden: posed with their panel's pose, AnimationSession.pose)
	_panel_values = panel_vals
	var groups := {}
	for layer in [hz.background_of(), hz.this_card]:
		for pn in hz.panels_of(layer):
			var g = _group_pose(pn, panel_vals.get(pn))
			if g == null:
				continue
			groups[pn] = g
			for mp in hz.panel_members(pn):
				if not part_vals.has(mp):
					part_vals[mp] = null
	for p in part_vals:
		var group = null
		if not groups.is_empty() and p.panel_id != 0:
			group = groups.get(hz.panel_of(p))
		if _pose(p, c, part_vals[p], group):
			posed.append(p)
	for p in _posed:
		if is_instance_valid(p) and not posed.has(p):
			unpose(p)
	_posed = posed
	for n in _moved3d:
		if is_instance_valid(n) and not moved.has(n):
			n.set_timeline({})
	_moved3d = moved
	for n in _faced3d:
		if is_instance_valid(n) and not faced.has(n):
			n.set_expressions(null)
	_faced3d = faced
	_apply_look()


## The values for one target: the card animations', with the timelines' over them (AnimationSession.computeOwnPose)
func _values(c: CardState, card: int, key: String, now: int, clips_on: bool, shows_on: bool) -> Variant:
	var values = _clip_values(c, key) if clips_on else null
	var shown = _show_values(card, key, now) if shows_on else null
	if shown != null:
		if values == null:
			values = shown
		else:
			values = values.duplicate()
			if shown.has("POSITION") and not shown.has("PATH"):
				values.erase("PATH")
			values.merge(shown, true)
	return values


## The panel with a target's id on the card shown: the card's (background 0) or its background's
func _panel(bg: int, id: int) -> HZPanel:
	var owner: Node = hz.this_card
	if bg != 0:
		owner = hz.background_of()
		if owner == null or int(owner.hz_id) != bg:
			return null
	for pn in hz.panels_of(owner):
		if int(pn.hz_id) == id:
			return pn
	return null


## Whether a panel of the card shown is hidden (its parts are posed hidden each frame)
func _panel_hidden() -> bool:
	for layer in [hz.background_of(), hz.this_card]:
		for pn in hz.panels_of(layer):
			if not pn.visible:
				return true
	return false


## What the timelines gave a panel in the last frame (property → [x, y, z]), or null
func panel_values(pn: HZPanel) -> Variant:
	return _panel_values.get(pn)


## A panel was shown or hidden: its parts posed again now
func panel_changed(_pn: HZPanel) -> void:
	if hz.this_card != null:
		apply(now_us())


## The parts posed in the last frame
func posed_parts() -> Array:
	return _posed


## The card's playback clock now (µs: AnimationSession's card clock, which runs while the card is shown)
func card_us() -> int:
	if hz.this_card == null:
		return 0
	visit(now_us())
	return _card(_card_id()).us


## A panel's own pose (AnimationSession.computeOwnPose for an OPanel: about the centre of its parts' rectangle), or null
## when it changes nothing for its parts (Pose.active)
func _group_pose(pn: HZPanel, values: Variant) -> Variant:
	if values == null or values.is_empty():
		return null if pn.visible else {"t": Transform2D.IDENTITY, "alpha": 1.0, "visible": false}
	var r: Rect2i = hz.panel_rect(pn)
	var cx := float(r.position.x + r.size.x / 2)
	var cy := float(r.position.y + r.size.y / 2)
	var position = values.get("POSITION")
	var rotation = values.get("ROTATION")
	var scale = values.get("SCALE")
	var opacity = values.get("OPACITY")
	var visible = values.get("VISIBLE")
	var direction = values.get("PATH")
	var dx: float = 0.0 if position == null else position[0] - cx
	var dy: float = 0.0 if position == null else position[1] - cy
	var angle: float = (0.0 if rotation == null else rotation[0]) + (0.0 if direction == null else direction[0])
	var t := affine(cx, cy, dx, dy, angle, 1.0 if scale == null else scale[0] / 100, 1.0 if scale == null else scale[1] / 100)
	var alpha: float = 1.0 if opacity == null else _f32(opacity[0] / 100)
	var shown: bool = pn.visible if visible == null else visible[0] != 0
	if t == Transform2D.IDENTITY and alpha == 1.0 and shown:
		return null
	return {"t": t, "alpha": alpha, "visible": shown}


## A part's or panel's transform in card coordinates (PartTransform.of): moved by dx, dy, turned and sized round cx, cy
static func affine(cx: float, cy: float, dx: float, dy: float, rotation: float, sx: float, sy: float) -> Transform2D:
	if rotation == 0 and sx == 1 and sy == 1:
		return Transform2D.IDENTITY if dx == 0 and dy == 0 else Transform2D(Vector2(1, 0), Vector2(0, 1), Vector2(dx, dy))
	var angle := rotation * PI / 180
	var cs := cos(angle)
	var sn := sin(angle)
	var a := cs * sx
	var b := sn * sx
	var c := -sn * sy
	var d := cs * sy
	return Transform2D(Vector2(a, b), Vector2(c, d), Vector2(cx + dx - a * cx - c * cy, cy + dy - b * cx - d * cy))


## The effect amounts among a target's values (property → [x, y, z]), or null
static func _fx_of(values: Variant) -> Variant:
	if values == null:
		return null
	var out = null
	for k in values:
		if HZEffects.PROPERTIES.has(k):
			if out == null:
				out = {}
			out[k] = values[k]
	return out


## The part with a target's key on the card shown: the card's own (background 0) or its background's
func _part(bg: int, type: String, id: int) -> HZPart:
	var owner: Node = hz.this_card
	if bg != 0:
		owner = hz.background_of()
		if owner == null or int(owner.hz_id) != bg:
			return null
	for k in owner.get_children():
		if k is HZPart and int(k.hz_id) == id:
			var kt := "button" if k is HZButton else ("field" if k is HZField else ("shape" if k is HZShape else ""))
			if kt == type:
				return k
	return null


func _node3d(id: int) -> HZNode3D:
	if hz.view3d == null:
		return null
	for n in hz.view3d.shown_nodes():
		if int(n.hz_id) == id:
			return n
	return null


static func _jround(v: float) -> int:
	return int(floor(v + 0.5))


## A float as Java keeps one (32 bits)
static func _f32(v: float) -> float:
	var a := PackedFloat32Array([v])
	return a[0]


## The part's own place, turn, size and opacity kept before a pose is laid on it
func _own(p: HZPart) -> Dictionary:
	if p.hz_own == null:
		p.hz_own = {"position": p.position, "rotation": p.rotation, "scale": p.scale, "alpha": p.modulate.a, "visible": p.visible,
			"pivot": p.pivot_offset, "size": p.size}
	return p.hz_own


## The pose of a part from the values (AnimationSession.computeOwnPose and its legacy tweens), laid on it; false when it has
## none (its own back)
func _pose(p: HZPart, c: CardState, values, group = null) -> bool:
	var tw: Dictionary = c.tweens.get(_tween_key(p), {})
	var tweened: bool = tw.get("x") != null or tw.get("y") != null or tw.get("opacity") != null
	if (values == null or values.is_empty()) and not tweened and group == null:
		return false
	var own := _own(p)
	var left := int(round(own.position.x))
	var top := int(round(own.position.y))
	var w := int(round(p.size.x))
	var h := int(round(p.size.y))
	var cx := float(left + w / 2)
	var cy := float(top + h / 2)
	# (the legacy tweens: animationLoc, animationOpacity)
	var ldx := 0.0
	var ldy := 0.0
	var lalpha := 1.0
	if tweened:
		if tw.get("x") != null:
			ldx = _jround(_tween(tw.x, c.us)) - left - w / 2
		if tw.get("y") != null:
			ldy = _jround(_tween(tw.y, c.us)) - top - h / 2
		if tw.get("opacity") != null:
			lalpha = _f32(_tween(tw.opacity, c.us))
	if values == null:
		values = {}
	var position = values.get("POSITION")
	var rotation = values.get("ROTATION")
	var scale = values.get("SCALE")
	var opacity = values.get("OPACITY")
	var visible = values.get("VISIBLE")
	var direction = values.get("PATH")
	var dx: float = ldx if position == null else position[0] - cx
	var dy: float = ldy if position == null else position[1] - cy
	var angle: float = (0.0 if rotation == null else rotation[0]) + (0.0 if direction == null else direction[0])
	var sx: float = 1.0 if scale == null else scale[0] / 100
	var sy: float = 1.0 if scale == null else scale[1] / 100
	var alpha: float = lalpha if opacity == null else _f32(opacity[0] / 100)
	var shown: bool = own.visible if visible == null else visible[0] != 0
	var pose := {"dx": dx, "dy": dy, "rdx": _jround(dx), "rdy": _jround(dy), "angle": angle, "sx": sx, "sy": sy, "alpha": alpha,
		"visible": shown}
	pose.fill = values.get("FILL")
	pose.stroke = values.get("STROKE")
	pose.text = values.get("TEXT_COLOR")
	pose.icon = values.get("ICON")
	pose.fx = _fx_of(values)
	var was = p.hz_pose
	p.hz_pose = pose
	if group != null:
		# (a part of a panel a timeline moves or hides: its own pose, then the panel's; AnimationSession.pose)
		var t: Transform2D = group.t * affine(cx, cy, dx, dy, angle, sx, sy)
		var at := t * Vector2(cx, cy)
		pose.rdx = _jround(at.x - cx)
		pose.rdy = _jround(at.y - cy)
		pose.alpha = alpha * group.alpha
		pose.visible = shown and group.visible
		var mine := Transform2D(own.rotation, own.scale, 0.0, own.position + own.pivot) * Transform2D(0.0, -own.pivot)
		var x := t * mine
		p.pivot_offset = own.pivot
		p.rotation = x.get_rotation()
		p.scale = x.get_scale()
		p.position = x.origin - own.pivot + x.basis_xform(own.pivot)
		# (a Control keeps its edges, not its size: put at a place between pixels, it would lose a little of it)
		p.size = own.size
		p.modulate.a = own.alpha * pose.alpha
		p.visible = pose.visible
	else:
		p.position = own.position + Vector2(dx, dy)
		p.size = own.size
		# (turned and sized round the centre HyperZebra takes, its whole pixel: left + width / 2; a part turned of its own,
		# a shape, round its own centre)
		p.pivot_offset = Vector2(w / 2, h / 2) if own.rotation == 0 else own.pivot
		p.rotation = own.rotation + deg_to_rad(angle)
		p.scale = Vector2(sx, sy)
		p.modulate.a = own.alpha * alpha
		p.visible = shown
	if was == null or was.fill != pose.fill or was.stroke != pose.stroke or was.text != pose.text or was.icon != pose.icon:
		p.pose_changed()
	return true


## The part's own place, turn, size, opacity and visibility back (no timeline poses it now)
func unpose(p: HZPart) -> void:
	if p.hz_own == null:
		return
	var own: Dictionary = p.hz_own
	p.hz_own = null
	var had = p.hz_pose
	p.hz_pose = null
	p.position = own.position
	p.size = own.get("size", p.size)
	p.pivot_offset = own.pivot
	p.rotation = own.rotation
	p.scale = own.scale
	p.modulate.a = own.alpha
	p.visible = own.visible
	if had != null and (had.fill != null or had.stroke != null or had.text != null or had.icon != null):
		p.pose_changed()


## A script is about to set a property of the part: its own values back on it first, so the setter starts from them
func before_set(p: HZPart) -> void:
	if p.hz_own != null:
		unpose(p)
		_posed.erase(p)


## A script set a property of the part: a timeline moving that property of it leaves it alone until it is played or
## sought again (AnimationSession.modelPropertyChanged); the pose is laid on again from the part's new own values
func after_set(p: HZPart, prop: String) -> void:
	if not has_any():
		return
	var affected = OVERRIDES.get(prop.to_lower())
	if affected != null:
		var key := _target_key(p)
		var c := _card(_card_id())
		for r in c.runs:
			for t in r.clip.tracks:
				if t.key == key and t.affected == affected:
					if not r.overridden.has(key):
						r.overridden[key] = {}
					r.overridden[key][affected] = true
		var card := _card_id()
		for r in [stack_run, card_run]:
			if r == null or r.card != 0 and r.card != card:
				continue
			var own: Array = r.def.by_part.get(str(card if r.card == 0 else 0) + "/" + key, [])
			for mo in own:
				if mo.affected == affected:
					var ok := str(card) + "/" + key
					if not r.overridden.has(ok):
						r.overridden[ok] = {}
					r.overridden[ok][affected] = true
	if hz.this_card != null:
		apply(now_us())


## Background id | type | id of a part (Timeline.Target.of)
func _target_key(p: HZPart) -> String:
	var bg := 0
	if p.get_parent() is HZBackground:
		bg = int(p.get_parent().hz_id)
	var type := "button" if p is HZButton else ("field" if p is HZField else "shape")
	return str(bg) + "|" + type + "|" + str(int(p.hz_id))


func _tween_key(p: HZPart) -> String:
	return _target_key(p)


# ---------------------------------------------------------------------------------------------- the 3D look

func _apply_look() -> void:
	var look_values := {}
	for k in card_values:
		if LOOK_KEYS.has(k):
			look_values[k] = card_values[k]
	if look_values.is_empty():
		if _looked:
			_looked = false
			_look_key = ""
			hz.drawn_look3d = null
			if hz.view3d != null and hz.look3d != null:
				hz.view3d.look = hz.look3d.shading()
		return
	var own: HZLook3D = hz.look3d
	var key := str(own.get_instance_id()) + str(look_values)
	if _looked and key == _look_key:
		return
	var l: HZLook3D = own
	for k in look_values:
		var value := HZNode3D.num(look_values[k][0])
		if k == "BLOOM3D" and own.bloom > 0:
			value += "," + HZNode3D.num(own.bloom_threshold) + "," + HZNode3D.num(own.bloom_radius)
		var made = l.with_value(LOOK_KEYS[k], value)
		if made is HZLook3D:
			l = made
	_looked = true
	_look_key = key
	hz.drawn_look3d = l
	if hz.view3d != null:
		hz.view3d.look = l.shading()


## The camera values a timeline gives a camera node now ({"POSITION3D": [x, y, z], "TURN3D": [heading, pitch, roll]}), or null
func camera_of(n: HZNode3D) -> Variant:
	return camera_values.get(n.hz_id, null)


# ---------------------------------------------------------------------------------------------- events

## A message reached an object (before its handlers: TTalk.receiveEvent): the timelines and card animations set to start on
## it start (AnimationSession.event)
func event(message: StringName, receiver: Object) -> void:
	if data.is_empty() and not _parsed:
		load_data(hz.stack.data.timelines_json if hz.stack != null and hz.stack.data != null else "")
	if data.is_empty() or receiver == null or hz.this_card == null:
		return
	var lower := str(message).to_lower()
	if not (lower in ["opencard", "openstack", "mouseup", "idle"]):
		return
	var now := now_us()
	visit(now)
	var card := _card_id()
	var cd: Object = hz.this_card
	# the timelines (ShowPlayer.event)
	var chosen = null
	var run_card := card
	var source = null
	var panel_source = null
	if receiver is HZPart and (receiver.get_parent() == cd or receiver.get_parent() == hz.background_of()):
		var k := _target_key(receiver).split("|")
		source = [int(k[0]), k[1], int(k[2])]
		# (a click on a part of a panel starts what is set to start on a click on the panel too)
		var pn: HZPanel = hz.panel_of(receiver)
		if pn != null:
			panel_source = [int(k[0]), "panel", int(pn.hz_id)]
	if receiver == cd and lower == "opencard":
		for d in _shows_of(card):
			if d.start == "OPEN_CARD":
				chosen = d
				break
	elif receiver == cd and lower == "openstack":
		for d in data.get("stack", []):
			if d.start == "OPEN_STACK":
				chosen = d
				run_card = 0
				break
	elif lower == "mouseup" and source != null:
		for d in _shows_of(card):
			if d.start == "CLICK" and (d.source == source or panel_source != null and d.source == panel_source):
				chosen = d
				break
	if chosen != null:
		var r := _show_run_of(chosen, run_card)
		if r != null:
			_stop(r)
		_show_control(chosen, run_card, "play", 0, false)
	# the card animations (TimelinePlayer.event)
	if receiver == cd and lower == "opencard":
		_clip_event("OPEN_CARD", null)
	elif receiver == cd and lower == "idle":
		_clip_event("IDLE", null)
	elif lower == "mouseup" and source != null:
		_clip_event("MOUSE_UP", source, panel_source)


# ---------------------------------------------------------------------------------------------- the script's words

static func _find(list: Array, name: String) -> Variant:
	var want := name.strip_edges().to_lower()
	for d in list:
		if str(d.name).to_lower() == want:
			return d
	return null


## animation <action> <name> [of this card|stack]: the result (status, time, error), or null after an error
func command(m: HZMessage, action: String, name: String, scope: String, ms: int, silent: bool) -> Variant:
	if hz.this_card == null:
		hz._error(m, hz._t("Animation requires a card", "アニメーションにはカードが必要です"))
		return null
	if not _parsed:
		load_data(hz.stack.data.timelines_json)
	var now := now_us()
	visit(now)
	var card := _card_id()
	if scope != "":
		var def = _find(data.get("stack", []) if scope == "stack" else _shows_of(card), name)
		if def == null:
			hz._error(m, hz._t("No timeline named %s", "「%s」という名前のタイムラインはありません") % name)
			return null
		var r := _show_control(def, 0 if scope == "stack" else card, action, ms * 1000, silent)
		apply(now)
		return r
	var clip = _find(_clips_of(card), name)
	if clip == null:
		# (animation play "name" without "of this card/stack": a timeline of that name when no card animation has it)
		var def = _find(_shows_of(card), name)
		if def != null:
			var r1 := _show_control(def, card, action, ms * 1000, false)
			apply(now)
			return r1
		def = _find(data.get("stack", []), name)
		if def != null:
			var r2 := _show_control(def, 0, action, ms * 1000, false)
			apply(now)
			return r2
		hz._error(m, hz._t("No animation named %s", "アニメーション「%s」が見つかりません") % name)
		return null
	var r3 := _clip_control(clip, action, ms * 1000)
	apply(now)
	return r3


static func _level_key(def: Dictionary, card: int) -> String:
	return ("stack " if def.stack else "card " + str(card) + " ") + str(def.name).strip_edges().to_lower()


## the volume|pan of track <track> of animation <name> of this stack|card: get (value null) or set (ShowPlayer.track)
func track_level(m: HZMessage, prop: String, track: String, name: String, of_stack: bool, value: Variant = null) -> Variant:
	if hz.this_card == null:
		hz._error(m, hz._t("Animation requires a card", "アニメーションにはカードが必要です"))
		return null
	if not _parsed:
		load_data(hz.stack.data.timelines_json)
	var card := _card_id()
	var def = _find(data.get("stack", []) if of_stack else _shows_of(card), name)
	if def == null:
		hz._error(m, hz._t("No timeline named %s", "「%s」という名前のタイムラインはありません") % name)
		return null
	if not def.track_keys.has(track.strip_edges().to_lower()):
		hz._error(m, hz._t("No track named %s in the timeline %s", "タイムライン %s に %s という名前のトラックはありません") % (
			[track, def.name] if not hz._ja else [def.name, track]))
		return null
	var lk := _level_key(def, 0 if of_stack else card)
	var tk := track.strip_edges().to_lower()
	var set: Dictionary = _levels.get(lk, {})
	var level: Array = set.get(tk, [100, 0])
	var is_pan := prop.to_lower() == "pan"
	if value == null:
		return str(level[1] if is_pan else level[0])
	var changed := [level[0], int(value)] if is_pan else [int(value), level[1]]
	if changed == level:
		return ""
	if changed == [100, 0]:
		set.erase(tk)
	else:
		set[tk] = changed
	if set.is_empty():
		_levels.erase(lk)
	else:
		_levels[lk] = set
	return ""


## the beat of this stack (of_stack) or of this card: "bar,beat,fraction" of the timeline playing (ShowPlayer.beat)
func beat(of_stack: bool) -> String:
	if hz.this_card == null:
		return ""
	var r: ShowRun = stack_run if of_stack else (card_run if card_run != null and card_run.card == _card_id() else null)
	if r == null:
		return ""
	var b = beat_at(r.def, r.time(now_us()) / 1000.0)
	return "" if b == null else b


## Where a time (ms) falls in the tempo (Show.Def.beat, Show.Beat.toString), or null without one
static func beat_at(def: Dictionary, ms: float) -> Variant:
	var tempo: Array = def.get("tempo", [])
	if tempo.is_empty():
		return null
	var first: Array = tempo[0]
	var t: Array
	var bars := 1
	if ms < float(first[0]):
		t = first
	else:
		var i := 0
		while i + 1 < tempo.size() and float(tempo[i + 1][0]) <= ms:
			bars += _bars_in(tempo, i)
			i += 1
		t = tempo[i]
	var beat_ms := 60000.0 / float(t[1])
	var beats := (ms - float(t[0])) / beat_ms
	var k := int(floor(beats + 1e-6))
	var per := int(t[2])
	var bar := bars + _floor_div(k, per)
	var bt := posmod(k, per) + 1
	var fraction := maxf(0.0, beats - k)
	var f := floorf(fraction * 1000) / 1000
	return str(bar) + "," + str(bt) + "," + (str(int(f)) if f == roundf(f) else _java_double(f))


static func _bars_in(tempo: Array, i: int) -> int:
	var t: Array = tempo[i]
	var beats := (float(tempo[i + 1][0]) - float(t[0])) / (60000.0 / float(t[1]))
	return maxi(1, int(ceil(beats / int(t[2]) - 1e-3)))


static func _floor_div(a: int, b: int) -> int:
	return int(floor(float(a) / b))


## A double as Java's Double.toString writes one of these (a fraction under 1 to three places: 0.25, 0.125)
static func _java_double(v: float) -> String:
	var s := str(v)
	if not s.contains(".") and not s.contains("e"):
		s += ".0"
	return s


## audioLevel([track]), audioOnset([track]), audioBands(n [, track]) of the timeline playing (ShowPlayer.audio); null
## after an error
func audio(m: HZMessage, kind: String, track: Variant, n: int) -> Variant:
	if not _parsed and hz.stack != null:
		load_data(hz.stack.data.timelines_json)
	var runs := [stack_run, card_run]
	if stack_run != null and card_run != null and card_run.order > stack_run.order:
		runs = [card_run, stack_run]
	var any := false
	var now := now_us()
	for r in runs:
		if r == null or r.finished or r.def.sounds.is_empty():
			continue
		any = true
		if track != null and not r.def.track_keys.has(str(track).strip_edges().to_lower()):
			continue
		var an = _analysis(r, track)
		if an == null:
			return silence(kind, n)
		var hops: int = r.def.analysis.hops
		var hop: int = r.time(now) / 10000
		if hop >= hops:
			hop = -1
		if hop < 0:
			return silence(kind, n)
		match kind:
			"level":
				return str(an[hop])
			"onset":
				return str(an[hops + hop])
			_:
				return _bands(an, hops, hop, n)
	if any and track != null:
		hz._error(m, hz._t("No track named %s in the timeline playing", "再生中のタイムラインに %s という名前のトラックはありません") % str(track))
		return null
	return silence(kind, n)


static func silence(kind: String, n: int) -> String:
	if kind != "bands":
		return "0"
	var parts := PackedStringArray(["0"])
	for i in range(1, n):
		parts.append("0")
	return ",".join(parts)


## The analysis for the run's levels: the whole sound, or a track's; a track whose volume is set under 50 counts as
## silenced (the export has the whole sound without each track: an approximation between)
func _analysis(r: ShowRun, track: Variant) -> Variant:
	if not r.def.has("analysis"):
		return null
	var a: Dictionary = r.def.analysis
	var levels: Dictionary = _levels.get(_level_key(r.def, r.card), {})
	var which := "all"
	var name := ""
	if track != null:
		name = str(track).strip_edges().to_lower()
		var lv = levels.get(name)
		if lv != null and int(lv[0]) < 50:
			return PackedByteArray()
		which = "tracks"
	else:
		for k in levels:
			if int(levels[k][0]) < 50:
				which = "without"
				name = k
				break
	var ck := which + "/" + name
	if a.cache.has(ck):
		return a.cache[ck]
	var src = a.all if which == "all" else a.get(which, {}).get(name)
	if src == null:
		a.cache[ck] = null
		return null
	var raw := Marshalls.base64_to_raw(src.data).decompress(int(src.size), FileAccess.COMPRESSION_DEFLATE)
	a.cache[ck] = raw
	return raw


## n bands (1-32) from the 32, each the level of their mean power (AudioAnalysis.bands)
static func _bands(raw: PackedByteArray, hops: int, hop: int, n: int) -> String:
	n = maxi(1, mini(32, n))
	var out := PackedStringArray()
	if raw.is_empty():
		return silence("bands", n)
	var at := 2 * hops + hop * 32
	for i in n:
		var from := i * 32 / n
		var to := (i + 1) * 32 / n
		if n == 32:
			out.append(str(raw[at + i]))
			continue
		var power := 0.0
		for b in range(from, to):
			var v: int = raw[at + b]
			power += 0.0 if v <= 0 else pow(10.0, (v * 0.8 - 80) / 10)
		var db := 10 * log(power / (to - from)) / log(10.0)
		out.append(str(0 if not (db > -80) else int(roundf(minf(100, (db + 80) * 100 / 80)))))
	return ",".join(out)


# ---------------------------------------------------------------------------------------------- the legacy tweens

static func _tween(tw: Array, us: int) -> float:
	var length: int = tw[3]
	if length <= 0:
		return tw[1]
	return tw[0] + (tw[1] - tw[0]) * minf(1, maxf(0, float(us - int(tw[2])) / length))


static func _tween_running(tw: Variant, us: int) -> bool:
	return tw != null and int(tw[3]) > 0 and us < int(tw[2]) + int(tw[3])


## animationLoc, animationOpacity, animationDuration of a part (AnimationProperties.get)
func get_anim(p: HZPart, prop: String) -> Variant:
	visit(now_us())
	var c := _card(_card_id())
	var tw: Dictionary = c.tweens.get(_tween_key(p), {})
	var pose = p.hz_pose
	var own := _own_rect(p)
	var w := int(round(p.size.x))
	var h := int(round(p.size.y))
	match prop:
		"animationloc":
			var dx: int = 0 if pose == null else pose.rdx
			var dy: int = 0 if pose == null else pose.rdy
			return str(int(own.position.x) + w / 2 + dx) + "," + str(int(own.position.y) + h / 2 + dy)
		"animationopacity":
			var a: float = 1.0 if pose == null else pose.alpha
			return _num(_f32(a * 100))
		"animationduration":
			return str(int(tw.get("duration", 0)) / 1000)
	return "false"


## Sets animationLoc, animationOpacity, animationDuration, animationReset (AnimationProperties.set); false when the value
## is not one
func set_anim(p: HZPart, prop: String, v: String) -> bool:
	var now := now_us()
	visit(now)
	var c := _card(_card_id())
	var key := _tween_key(p)
	var tw: Dictionary = c.tweens.get(key, {})
	match prop:
		"animationloc":
			var xy := v.split(",")
			if xy.size() != 2 or not xy[0].strip_edges().is_valid_int() or not xy[1].strip_edges().is_valid_int():
				return false
			var pose = p.hz_pose
			var own := _own_rect(p)
			var w := int(round(p.size.x))
			var h := int(round(p.size.y))
			var fx := float(int(own.position.x) + w / 2 + (0 if pose == null else pose.rdx))
			var fy := float(int(own.position.y) + h / 2 + (0 if pose == null else pose.rdy))
			var d: int = tw.get("duration", 0)
			tw.x = [fx, float(xy[0].strip_edges().to_int()), c.us, d]
			tw.y = [fy, float(xy[1].strip_edges().to_int()), c.us, d]
		"animationopacity":
			if not v.strip_edges().is_valid_float():
				return false
			var n := v.strip_edges().to_float()
			if n < 0 or n > 100:
				return false
			var pose = p.hz_pose
			var a: float = 1.0 if pose == null else pose.alpha
			tw.opacity = [a, _f32(n / 100), c.us, tw.get("duration", 0)]
		"animationduration":
			if not v.strip_edges().is_valid_int():
				return false
			var n := v.strip_edges().to_int()
			if n < 0 or n > 86400000:
				return false
			tw.duration = n * 1000
		"animationreset":
			if v.strip_edges().to_lower() != "true":
				return false
			tw.erase("x")
			tw.erase("y")
			tw.erase("opacity")
		_:
			return false
	c.tweens[key] = tw
	_tweened = true
	apply(now)
	return true


## A number as HyperZebra writes these (UiHost.num): whole without a point, else to 4 places without trailing zeros
static func _num(v: float) -> String:
	if absf(v - roundf(v)) < 1e-9:
		return str(int(roundf(v)))
	var t := "%.4f" % v
	while t.ends_with("0"):
		t = t.substr(0, t.length() - 1)
	return t


## The part's own rectangle (its place before a pose)
func _own_rect(p: HZPart) -> Rect2:
	return Rect2(p.hz_own.position if p.hz_own != null else p.position, p.size)


## Whether the tweens of the card still move (a frame to draw)
func running() -> bool:
	if stack_run != null and stack_run.playing or card_run != null and card_run.playing:
		return true
	var c: CardState = _cards.get(_active_id)
	if c == null:
		return false
	for r in c.runs:
		if r.playing:
			return true
	for k in c.tweens:
		var s: Dictionary = c.tweens[k]
		if _tween_running(s.get("x"), c.us) or _tween_running(s.get("opacity"), c.us):
			return true
	return false
