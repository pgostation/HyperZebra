class_name HZChannels
extends Node
## The sound channels (SOUND-MIXER-SPEC-ja.md), as HyperZebra's SoundChannels: which sound starts, which one stops and how
## loud each channel is. On a channel with a name (play "Coin" on soundChannel "Effects", set the soundChannel to "Effects")
## the sounds play over each other, and one looping sound is replaced by another; on HyperCard's numbered ones they wait for
## each other in a queue, one looping beside it.
##
## Each channel is an audio bus of Godot's, "HZ Music": a low-pass filter (the same as HyperZebra's) for its muffle, Godot's
## reverb for its reverb (near HyperZebra's, not the same: Godot's is another computation), then its volume. The bus goes to
## the project's own bus of the channel's name when Godot's audio panel has one (a "Music" bus with effects of the author's),
## else to Master. It is made by the channel's first sound or setting.

## Sounds at once on a channel with a name: one more ends the oldest that does not loop
const MAX_SOUNDS := 16
## Sounds waiting at most on a numbered one
const MAX_QUEUED := 500
## The same sound again within this time (µs) is not played: twenty coins in one frame are not twenty times as loud
const SAME_USEC := 30000
## No fade was asked for
const NO_FADE := -1.0
## A changed reverb gets there over this (the volume and the muffle glide in Godot's own mixing)
const GLIDE_SECONDS := 0.05
const NONE := "Couldn't load sound"

## The reverb of Godot (its damping at 0, where the high sounds go as early as HyperZebra's; nothing before the room): its
## room_size → how loud it is against the sound itself, for music and voices (measured, 2026-12-20)
const ROOM_GAIN := [[0.0, 1.251], [0.2, 1.425], [0.4, 1.642], [0.6, 1.933], [0.8, 2.389], [0.9, 2.776], [1.0, 3.554]]


## A sound channel: an object a script names (soundChannel "Music", soundChannel 1)
class Channel:
	extends RefCounted
	var name := ""
	## 1 or more: HyperCard's channel of that number; 0: one with a name
	var number := 0
	var volume := 100.0
	var muted := false
	var muffle := 0.0
	var reverb := 0.0
	var reverb_size := 50.0
	## a script played on it or set something of it (the soundChannels lists those)
	var used := false
	var bus := &""
	## a numbered one's: the sounds waiting (the first one plays) and the one looping
	var line: Array = []
	var loop: Voice = null
	## the bus's effects
	var filter: AudioEffectLowPassFilter = null
	var room: AudioEffectReverb = null
	var level: AudioEffectAmplify = null
	## the reverb as it is now, on its way to where it was set
	var wet := 0.0
	var glides := false
	## its volume was set while nothing sounded: the next sound starts at it (the bus would glide there)
	var fresh := false
	## until then (µs) its reverb rings after its last sound
	var rings := 0

	func named() -> bool:
		return number == 0

	## The gain of all its sounds together, 0 to 1
	func gain() -> float:
		return 0.0 if muted else volume / 100.0


## One sound: started, or waiting in a numbered channel's queue
class Voice:
	extends RefCounted
	var channel: Channel = null
	var name := ""
	## what it plays, to know the same again
	var what: Variant = null
	var looping := false
	var in3d := false
	## it goes out (with fade); it is over
	var stopped := false
	var over := false
	var stream: AudioStream = null
	var player: AudioStreamPlayer = null
	## how loud (the playLoudness when it started; a 3D one's as it is heard now)
	var loud := 1.0
	## its notes one after another, {at, rest, pitch}; empty with no notes: the whole sound
	var notes: Array = []
	var with_notes := false
	var seconds := 0.0
	var note := -1
	var since := 0
	var fade_in := 0.0
	var out_at := 0
	var out_secs := 0.0
	## called once when it is over (a 3D sound's bus is free again)
	var ended := Callable()


var hz: Node

## name (lower case) → Channel, number → Channel
var _named := {}
var _numbered := {}
## The sounds started and not over, the oldest first
var _voices: Array = []
## The buses the project had before: the channels' own are put after them, the runtime's other ones are behind those
var _first_bus := 0
var _buses := 0
## What play gave the player last (the checks: tests/data/godot/drive.gd)
var last: Voice = null


func _init(runtime: Node) -> void:
	hz = runtime
	_first_bus = AudioServer.bus_count


func _exit_tree() -> void:
	for v: Voice in _voices:
		v.channel = null
	for all: Dictionary in [_named, _numbered]:
		for c: Channel in all.values():
			for v: Voice in c.line:
				v.channel = null
			c.line = []
			c.loop = null
	_voices.clear()
	last = null


# ---------------------------------------------------------------------------------------------- the channels

static func _is_number(s: String) -> bool:
	return s.is_valid_float()


## The channel a script names: a whole number is HyperCard's, anything else a name; null, with the error told, for neither
func of(m: HZMessage, ref: Variant) -> Channel:
	if ref is Channel:
		return ref
	var r: String = hz.str_of(ref).strip_edges()
	var n := int(r.to_float()) if _is_number(r) else 0
	if r == "" or _is_number(r) and n < 1:
		hz._error(m, hz._t("soundChannel needs a name or a number", "soundChannel には名前か番号が要ります"))
		return null
	return _numbered_one(n) if n > 0 else _named_one(r)


func _named_one(nm: String) -> Channel:
	var key := nm.to_lower()
	if not _named.has(key):
		var c := Channel.new()
		c.name = nm
		_named[key] = c
	return _named[key]


func _numbered_one(n: int) -> Channel:
	if not _numbered.has(n):
		var c := Channel.new()
		c.name = str(n)
		c.number = n
		_numbered[n] = c
	return _numbered[n]


## The channel play uses now (the soundChannel)
func current() -> Channel:
	var v := str(hz.props.soundchannel)
	return _numbered_one(maxi(1, int(v.to_float()))) if _is_number(v) or v == "" else _named_one(v)


## set the soundChannel to a name: what the property holds from now on, or "" when the value is no name
func choose(value: String) -> String:
	var v := value.strip_edges()
	if v == "" or _is_number(v) or not words_on():
		return ""
	var c := _named_one(v)
	c.used = true
	return c.name


## Channels with a name are no words of a HyperCard or OpenXTalk stack (TTalk.spritesOn)
func words_on() -> bool:
	return hz.stack == null or hz.stack.data == null or not (hz.stack.data.made_by_hypercard or hz.stack.data.oxt_origin)


## the soundChannels: the names used so far, a line each
func list() -> String:
	var out := PackedStringArray()
	for c: Channel in _named.values():
		if c.used:
			out.append(c.name)
	return "\n".join(out)


# ---------------------------------------------------------------------------------------------- its properties (OSoundChannel)

## null: it has none of that name
func property(c: Channel, p: String) -> Variant:
	match p:
		"name":
			return c.name
		"volume":
			return HZNode3D.num(c.volume)
		"muted":
			return c.muted
		"muffle":
			return HZNode3D.num(c.muffle)
		"reverb":
			return HZNode3D.num(c.reverb)
		"reverbsize":
			return HZNode3D.num(c.reverb_size)
		"playing":
			return not sounds(c).is_empty()
		"playingsounds":
			return "\n".join(sounds(c))
	return null


## false: not one a script sets
func set_property(m: HZMessage, c: Channel, p: String, value: Variant) -> bool:
	if p == "muted":
		var t: String = hz.str_of(value).to_lower()
		if not t in ["true", "false"]:
			hz._error(m, hz._t("%s requires true or false", "%sにはtrueまたはfalseを指定してください") % p)
			return true
		c.muted = t == "true"
	elif p in ["volume", "muffle", "reverb", "reverbsize"]:
		var s: String = hz.str_of(value).strip_edges()
		if not s.is_valid_float() or not is_finite(s.to_float()):
			var shown: String = "reverbSize" if p == "reverbsize" else p
			hz._error(m, hz._t("Specify a number for %s" % shown, "%sには数値を指定してください" % shown))
			return true
		# (a tween whose curve goes past its end: no more than 100)
		var v := clampf(s.to_float(), 0, 100)
		match p:
			"volume":
				c.volume = v
			"muffle":
				c.muffle = v
			"reverb":
				c.reverb = v
			_:
				c.reverb_size = v
	else:
		return false
	c.used = true
	_bus_of(c)
	_tune(c)
	return true


# ---------------------------------------------------------------------------------------------- its bus

## The muffle (above 0 to 100) as the frequency the sound is cut off above (SoundFx.muffleHz)
static func muffle_hz(muffle: float) -> float:
	return 20000.0 * pow(0.01, muffle / 100.0)


## How long a room of this reverbSize rings (SoundFx.seconds): 0.3 s, 1.5 s, 4 s
static func room_seconds(size: float) -> float:
	var x := size / 100.0
	return exp(-1.20397 + x * (3.84770 - x * 1.25744))


## Godot's room_size that rings for so long (none shorter than about half a second): its echoes repeat each 0.0286 s, by 0.7
## (room_size 0) to 0.98 (1), and lose a little more in its damping
static func godot_room(seconds: float) -> float:
	return clampf((pow(10.0, 0.00664 - 0.08585 / seconds) - 0.7) / 0.28, 0.0, 1.0)


static func _room_gain(room: float) -> float:
	for i in range(1, ROOM_GAIN.size()):
		if room <= ROOM_GAIN[i][0]:
			return remap(room, ROOM_GAIN[i - 1][0], ROOM_GAIN[i][0], ROOM_GAIN[i - 1][1], ROOM_GAIN[i][1])
	return ROOM_GAIN[-1][1]


## Whether a channel's effects can be heard: in a browser Godot hands the sounds to the page (its playback type "Sample"),
## which knows the buses' volumes but no effect. A stack that uses muffle or reverb has its sounds mixed by Godot there
## (HZStackData.sound_effects: they take a little longer to start), any other leaves them to the page.
func _mixes() -> bool:
	return not OS.has_feature("web") or hz.stack != null and hz.stack.data != null and hz.stack.data.sound_effects


## A new bus at this place (-1: the last): its index. In a browser Godot's page (4.7) puts a bus of AudioServer.add_bus, and one
## moved to an earlier place, one place too early: the Master then sends to itself and nothing is heard any more. One more by
## the count, and the ones after its place moved behind it, is right there too.
static func add_bus(at := -1) -> int:
	var n := AudioServer.bus_count
	if at < 0 or at > n:
		at = n
	if not OS.has_feature("web"):
		AudioServer.add_bus(at)
		return at
	AudioServer.bus_count = n + 1
	for k in n - at:
		AudioServer.move_bus(at, n + 1)
	return at


func _bus_of(c: Channel) -> StringName:
	if c.bus != &"":
		return c.bus
	var to := &"Master"
	for i in range(1, _first_bus):
		if AudioServer.get_bus_name(i).to_lower() == c.name.to_lower():
			to = StringName(AudioServer.get_bus_name(i))
	# (a bus sends only to one before it: after the project's, before those of the 3D sounds, which send to this one)
	var i := _first_bus + _buses
	_buses += 1
	add_bus(i)
	AudioServer.set_bus_name(i, "HZ " + c.name)
	AudioServer.set_bus_send(i, to)
	c.bus = StringName(AudioServer.get_bus_name(i))
	if _mixes():
		c.filter = AudioEffectLowPassFilter.new()
		c.filter.resonance = sqrt(0.5) # (no peak: the filter of HyperZebra, SoundFx.lowpass)
		c.filter.db = AudioEffectFilter.FILTER_6DB
		AudioServer.add_bus_effect(i, c.filter, 0)
		AudioServer.set_bus_effect_enabled(i, 0, false)
		c.room = AudioEffectReverb.new()
		c.room.predelay_msec = 0
		c.room.predelay_feedback = 0
		c.room.hipass = 0
		c.room.damping = 0
		c.room.spread = 1
		c.room.dry = 1
		c.room.wet = 0
		AudioServer.add_bus_effect(i, c.room, 1)
		AudioServer.set_bus_effect_enabled(i, 1, false)
		# (its volume as the last of its effects: Godot's AudioEffectAmplify glides where a bus's own volume jumps)
		c.level = AudioEffectAmplify.new()
		AudioServer.add_bus_effect(i, c.level, 2)
	_tune(c)
	return c.bus


static func _db(gain: float) -> float:
	return linear_to_db(gain) if gain > 0.0001 else -80.0


## Its values given to its bus
func _tune(c: Channel) -> void:
	var i := AudioServer.get_bus_index(c.bus)
	if i < 0:
		return
	if c.level == null:
		AudioServer.set_bus_volume_db(i, _db(c.gain()))
		AudioServer.set_bus_mute(i, c.gain() <= 0)
		return
	c.level.volume_db = _db(c.gain())
	if c.muffle > 0:
		c.filter.cutoff_hz = muffle_hz(c.muffle)
	AudioServer.set_bus_effect_enabled(i, 0, c.muffle > 0)
	if c.reverb > 0:
		c.room.room_size = godot_room(room_seconds(c.reverb_size))
		AudioServer.set_bus_effect_enabled(i, 1, true) # (from now on: a tail does not stop when it is 0 again)
	if _quiet(c):
		c.fresh = true
		_reverb(c, c.reverb)
	elif c.wet != c.reverb:
		c.glides = true


## How much of the reverb is heard, and how much of the sound itself then: together as loud as before (SoundFx.wet, dry)
func _reverb(c: Channel, reverb: float) -> void:
	c.wet = reverb
	var w := 0.8 * reverb / 100.0
	c.room.dry = sqrt(1 - w * w)
	c.room.wet = w / _room_gain(c.room.room_size)


## Nothing sounds on it, and nothing rings
func _quiet(c: Channel) -> bool:
	for v: Voice in _voices:
		if v.channel == c:
			return false
	return Time.get_ticks_usec() >= c.rings


# ---------------------------------------------------------------------------------------------- what sounds

## The names of the sounds heard on it now, the oldest first (playingSounds)
func sounds(c: Channel) -> PackedStringArray:
	_drop()
	var out := PackedStringArray()
	for v: Voice in c.line:
		out.append(v.name)
	if c.loop != null:
		out.append(c.loop.name)
	for v: Voice in _voices:
		if v.channel == c and (c.named() or v.in3d):
			out.append(v.name)
	return out


## the sound: the one a numbered channel's queue plays, the newest of a channel with a name that does not loop; else done
func sound(c: Channel) -> String:
	_drop()
	if not c.named():
		return "done" if c.line.is_empty() else c.line[0].name
	for k in range(_voices.size() - 1, -1, -1):
		var v: Voice = _voices[k]
		if v.channel == c and not v.looping and not v.stopped:
			return v.name
	return "done"


## Whether it sounds and was not told to stop
func playing(v: Voice) -> bool:
	_look(v)
	return not v.over and not v.stopped


func _drop() -> void:
	for v: Voice in _voices.duplicate():
		_look(v)


## Whether it has come to its end by now
func _look(v: Voice) -> void:
	if v.over or v.player == null or v.looping:
		return
	if v.with_notes and Time.get_ticks_usec() - v.since < int(v.seconds * 1e6):
		return
	if v.with_notes or not v.player.playing:
		_over(v)


func _over(v: Voice) -> void:
	if v.over:
		return
	v.over = true
	var c := v.channel
	_voices.erase(v)
	if v.player != null:
		v.player.stop()
		v.player.queue_free()
		v.player = null
		if c.reverb > 0 or c.wet > 0:
			c.rings = maxi(c.rings, Time.get_ticks_usec() + int(room_seconds(c.reverb_size) * 1.6e6))
	if v.ended.is_valid():
		v.ended.call()
	if c.loop == v:
		c.loop = null
	if not c.line.is_empty() and c.line[0] == v:
		c.line.pop_front()
		if not c.line.is_empty():
			_begin(c.line[0])


## A sound that does not go on: at once, or over a fade from as loud as it is now
func _end(v: Voice, fade: float) -> void:
	if v.over:
		return
	if fade <= 0.005 or v.player == null:
		_over(v)
		return
	if v.stopped:
		return
	var now := Time.get_ticks_usec()
	v.loud = _gain(v, now)
	v.fade_in = 0
	v.out_at = now
	v.out_secs = fade
	v.stopped = true


static func _gain(v: Voice, now: int) -> float:
	var g := v.loud
	if v.fade_in > 0:
		var t := (now - v.since) / 1e6 / v.fade_in
		if t < 1:
			g *= sin(maxf(0, t) * PI / 2)
	if v.out_secs > 0:
		g *= cos(clampf((now - v.out_at) / 1e6 / v.out_secs, 0, 1) * PI / 2)
	return g


## Its player made, its first note begun
func _begin(v: Voice, bus := &"") -> void:
	var c := v.channel
	var out := _bus_of(c)
	if c.fresh:
		# (the volume it has now from the first sample on: made again, the effect does not glide there)
		c.fresh = false
		var i := AudioServer.get_bus_index(c.bus)
		if c.level != null and i >= 0:
			AudioServer.remove_bus_effect(i, 2)
			AudioServer.add_bus_effect(i, c.level, 2)
	c.used = true
	v.since = Time.get_ticks_usec()
	var p := AudioStreamPlayer.new()
	p.bus = out if bus == &"" else bus
	if OS.has_feature("web") and (_mixes() or v.in3d):
		p.playback_type = AudioServer.PLAYBACK_TYPE_STREAM
	p.volume_db = _db(_gain(v, v.since))
	add_child(p)
	v.player = p
	_voices.append(v)
	last = v
	if v.with_notes:
		_step(v, v.since)
	else:
		p.stream = v.stream
		p.play()


## The note that is due
func _step(v: Voice, now: int) -> void:
	var t := (now - v.since) / 1e6
	var k := v.note
	while k + 1 < v.notes.size() and v.notes[k + 1].at <= t:
		k += 1
	if k == v.note:
		return
	v.note = k
	v.player.stop()
	if not v.notes[k].rest:
		v.player.stream = v.stream
		v.player.pitch_scale = v.notes[k].pitch
		v.player.play()


func _process(delta: float) -> void:
	if not _voices.is_empty():
		var now := Time.get_ticks_usec()
		for v: Voice in _voices.duplicate():
			if v.over:
				continue
			if v.out_secs > 0 and now - v.out_at >= int(v.out_secs * 1e6):
				_over(v)
				continue
			_look(v)
			if v.over:
				continue
			if v.with_notes:
				_step(v, now)
			if v.fade_in > 0 or v.out_secs > 0 or v.in3d:
				v.player.volume_db = _db(_gain(v, now))
			if v.fade_in > 0 and now - v.since >= int(v.fade_in * 1e6):
				v.fade_in = 0
	for all: Dictionary in [_named, _numbered]:
		for c: Channel in all.values():
			if c.glides:
				_reverb(c, move_toward(c.wet, c.reverb, 100.0 * delta / GLIDE_SECONDS))
				c.glides = c.wet != c.reverb


# ---------------------------------------------------------------------------------------------- play

func _voice(c: Channel, named: String, stream: AudioStream, what: Variant, fade: float) -> Voice:
	var v := Voice.new()
	v.channel = c
	v.name = "data" if hz._is_sound_data(named) else named
	v.stream = stream
	v.what = what
	v.loud = float(hz.props.playloudness) / 100.0
	v.fade_in = maxf(0, fade)
	return v


## One play on a channel: a sound of the stack or sound data, or its notes (c d e, c#4q, rests r) played with it. On a
## numbered channel it goes to the queue; with a name it sounds at once, beside the others there. What the result says
func play(c: Channel, named: String, notes: String = "", tempo: int = 120, fade: float = NO_FADE) -> String:
	var stream: AudioStream = hz._playable(named)
	if stream == null:
		return NONE
	var what := [named.to_lower(), notes, tempo, hz.props.playloudness]
	var v := _voice(c, named, stream, what, fade)
	if notes != "":
		v.with_notes = true
		var base := 60 if v.name == "data" and hz._is_sound_data(named) else int(hz.stack.data.sound_notes.get(named.to_lower(), 60))
		v.notes = read_notes(notes, tempo, base)
		if not v.notes.is_empty():
			v.seconds = v.notes[-1].at + v.notes[-1].seconds
	_drop()
	if not c.named():
		if c.line.size() >= MAX_QUEUED:
			return ""
		c.line.append(v)
		if c.line.size() == 1:
			_begin(v)
		return ""
	# the same sound, as high and as loud, again in the same moment
	var now := Time.get_ticks_usec()
	var count := 0
	var oldest: Voice = null
	for o: Voice in _voices:
		if o.channel != c or o.stopped:
			continue
		if not o.looping and not o.in3d and now - o.since < SAME_USEC and o.what == what:
			return ""
		count += 1
		if oldest == null and not o.looping:
			oldest = o
	if count >= MAX_SOUNDS and oldest != null:
		_over(oldest)
	_begin(v)
	return ""


## play <sound> looping: in place of the one looping on the channel, which goes out as the new one comes in. On a channel
## with a name the sound looping there already goes on (a line in each card's openCard does not start the tune again)
func play_looping(c: Channel, named: String, fade: float = NO_FADE) -> String:
	_drop()
	var before := c.loop
	for v: Voice in _voices:
		if c.named() and v.channel == c and v.looping and not v.in3d and not v.stopped:
			before = v
	var what := named.to_lower()
	if c.named() and before != null and before.what == what:
		return ""
	if not c.named() and fade < 0 and before != null:
		_end(before, 0)
		before = null
	var stream: AudioStream = hz._playable(named)
	if stream == null:
		return NONE # (the one playing goes on)
	var v := _voice(c, named, hz._looped(stream), what, fade)
	v.looping = true
	if before != null:
		_end(before, fade)
	if not c.named():
		c.loop = v
	_begin(v)
	return ""


## A sound placed in 3D (HZSound3D), on a bus of its own which goes to the channel's; how loud it is is HZSound3D's
func play_3d(c: Channel, named: String, looping: bool, stream: AudioStream, fade: float, bus: StringName) -> Voice:
	_drop()
	var v := _voice(c, named, hz._looped(stream) if looping else stream, named.to_lower(), fade)
	v.looping = looping
	v.in3d = true
	v.loud = 0
	if c.named():
		var count := 0
		var oldest: Voice = null
		for o: Voice in _voices:
			if o.channel == c and not o.stopped:
				count += 1
				if oldest == null and not o.looping:
					oldest = o
		if count >= MAX_SOUNDS and oldest != null:
			_over(oldest)
	_begin(v, bus)
	return v


## A 3D sound's loudness for where it is now (not while it goes out)
func loudness(v: Voice, loud: float) -> void:
	if v.over or v.stopped:
		return
	v.loud = loud
	v.player.volume_db = _db(_gain(v, Time.get_ticks_usec()))


## play stop on a channel: all its sounds (a numbered one's queue, its looping sound and those of the 3D nodes)
func stop(c: Channel, fade: float = NO_FADE) -> void:
	if c.named():
		for v: Voice in _voices.duplicate():
			if v.channel == c:
				_end(v, fade)
		return
	stop_looping(c, fade)
	var line := c.line
	c.line = []
	if not line.is_empty():
		_end(line[0], fade)
	hz.sound3d.stop_numbered(fade)


## play stop looping
func stop_looping(c: Channel, fade: float = NO_FADE) -> void:
	if not c.named():
		var v := c.loop
		c.loop = null
		if v != null:
			_end(v, fade)
		return
	for v: Voice in _voices.duplicate():
		if v.channel == c and v.looping and not v.in3d:
			_end(v, fade)


func end(v: Voice, fade: float = NO_FADE) -> void:
	_end(v, fade)


# ---------------------------------------------------------------------------------------------- notes

## The notes of a play, each with when it starts and how high the sound plays it (base: the note the sound was recorded at,
## HZStackData.sound_notes: c4 plays it as it is when that is 60)
static func read_notes(notes: String, tempo: int, base: int = 60) -> Array:
	var out := []
	var quarter := 60.0 / maxf(1.0, tempo)
	var octave := 4
	var dur := quarter
	var at := 0.0
	for word in notes.split(" ", false):
		var w := word.to_lower()
		var k := 0
		var midi := -1
		if w[0] in "abcdefg":
			midi = {"c": 0, "d": 2, "e": 4, "f": 5, "g": 7, "a": 9, "b": 11}[w[0]]
			k = 1
			while k < w.length() and (w[k] == "#" or w[k] == "b"):
				midi += 1 if w[k] == "#" else -1
				k += 1
		elif w[0] == "r":
			k = 1
		else:
			continue
		var digits := ""
		while k < w.length() and w[k] >= "0" and w[k] <= "9":
			digits += w[k]
			k += 1
		if digits != "":
			octave = int(digits)
		if k < w.length():
			match w[k]:
				"w":
					dur = quarter * 4
				"h":
					dur = quarter * 2
				"q":
					dur = quarter
				"e":
					dur = quarter / 2
				"s":
					dur = quarter / 4
				"t":
					dur = quarter / 8
				"x":
					dur = quarter / 16
			k += 1
			if k < w.length() and w[k] == ".":
				dur *= 1.5
			elif k < w.length() and w[k] == "3":
				dur *= 2.0 / 3.0
		out.append({"at": at, "rest": midi < 0, "seconds": dur,
			"pitch": clampf(pow(2.0, ((octave + 1) * 12 + midi - base) / 12.0), 0.05, 16.0)})
		at += dur
	return out
