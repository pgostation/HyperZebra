extends SceneTree
## How the sound channels sound in Godot (SOUND-MIXER-SPEC-ja.md §16): what comes out of the Master bus is recorded while the
## runtime's channels play (tests/SoundExportCheck.java's stack, exported), and looked at: the volume, the muffle's curve, the
## reverb's length, no click at a new volume or a stop, a cross-fade as loud all along. It goes by the real clock (about 25 s):
##   godot --headless --path <project> --script mixer-sound.gd
## A line for each check, "OK …" or "BAD …", then END.

var hz
var ch
var cap: AudioEffectCapture
var rate := 44100.0


func _init() -> void:
	process_frame.connect(_start, CONNECT_ONE_SHOT)


func _start() -> void:
	create_timer(120).timeout.connect(func() -> void: print("TIMEOUT"); quit(3))
	Engine.max_fps = 60
	hz = root.get_node("HZ")
	hz.set_language("en")
	root.add_child((load(ProjectSettings.get_setting("application/run/main_scene")) as PackedScene).instantiate())
	for i in 10:
		await process_frame
	ch = hz.channels
	rate = AudioServer.get_mix_rate()
	var rng := RandomNumberGenerator.new()
	rng.seed = 7
	_sound("noise", 4, func(_t: float) -> float: return rng.randf_range(-0.25, 0.25))
	_sound("noise two", 4, func(_t: float) -> float: return rng.randf_range(-0.25, 0.25))
	_sound("tones", 4, func(t: float) -> float: return _tones(t))
	_sound("low", 4, func(t: float) -> float: return 0.5 * sin(TAU * 100 * t))
	_sound("ping", 0.04, func(t: float) -> float: return 0.6 * sin(TAU * 500 * t) * pow(sin(PI * t / 0.04), 2))
	cap = AudioEffectCapture.new()
	cap.buffer_length = 8
	AudioServer.add_bus_effect(0, cap)

	# the volume, muted, sounds over each other
	run("play \"noise\" looping on soundChannel \"A\"")
	var plain := rms(await settled(0.4))
	run("set the volume of soundChannel \"A\" to 50")
	near("volume 50", db(rms(await settled(0.4)) / plain), -6.02, 0.3)
	run("set the muted of soundChannel \"A\" to true")
	var still := rms(await settled(0.3))
	tell("muted", still < 1e-4, still)
	run("set the muted of soundChannel \"A\" to false")
	run("set the volume of soundChannel \"A\" to 100")
	run("play \"noise two\" on soundChannel \"B\"")
	near("two sounds", db(rms(await settled(0.4)) / plain), 3.01, 0.4)
	run("play stop on soundChannel \"B\"")
	# a channel of the project's own bus of that name (default_bus_layout.tres: Music, 6 dB quieter)
	if AudioServer.get_bus_index("Music") > 0:
		run("play stop on soundChannel \"A\"")
		run("play \"noise\" looping on soundChannel \"Music\"")
		near("the project's bus Music", db(rms(await settled(0.4)) / plain), -6.02, 0.3)
		run("play stop on soundChannel \"Music\"")
	# one from a 3D node goes through the channel too
	run("play stop on soundChannel \"A\"")
	run("play \"noise\" at model3D \"Crate\" looping on soundChannel \"A\"")
	var there := rms(await settled(0.4))
	run("set the volume of soundChannel \"A\" to 25")
	near("a 3D node's sound at volume 25", db(rms(await settled(0.4)) / there), -12.04, 0.3)
	run("play stop on soundChannel \"A\"")
	# a volume set while nothing plays: from the first sample on
	await rec(0.1)
	run("set the volume of soundChannel \"A\" to 100")
	run("play \"noise\" on soundChannel \"A\"")
	run("play stop on soundChannel \"A\"")
	await rec(0.1)
	run("set the volume of soundChannel \"A\" to 10")
	run("play \"noise\" on soundChannel \"A\"")
	var first := await rec(0.4)
	var from := 0
	while from < first.size() and absf(first[from].x) < 1e-5:
		from += 1
	near("the first 5 ms at volume 10", db(rms(first.slice(from, from + int(rate / 200))) / plain), -20, 1.5)
	run("play stop on soundChannel \"A\"")
	run("set the volume of soundChannel \"A\" to 100")

	# the muffle: HyperZebra's low-pass filter
	run("play \"tones\" looping on soundChannel \"A\"")
	var open := await rec(0.6)
	for m in [30.0, 70.0]:
		run("set the muffle of soundChannel \"A\" to %d" % m)
		await rec(0.1)
		var shut := await rec(0.6)
		for f in [200.0, 630.0, 2000.0, 6300.0]:
			var want := maxf(-60, db(_lowpass(f, 20000.0 * pow(0.01, m / 100))))
			if want > -45:
				near("muffle %d at %d Hz" % [m, f], db(tone(shut, f) / tone(open, f)), want, 0.5)
	run("set the muffle of soundChannel \"A\" to 0")
	run("play stop on soundChannel \"A\"")

	# the reverb: as loud with it as without, how long it rings
	run("play \"noise\" looping on soundChannel \"A\"")
	run("set the reverb of soundChannel \"A\" to 60")
	await rec(1.5)
	near("noise with reverb 60", db(rms(await rec(1)) / plain), 0, 1.2)
	run("play stop on soundChannel \"A\"")
	for size in [50, 100]:
		run("set the reverbSize of soundChannel \"C%d\" to %d" % [size, size])
		run("set the reverb of soundChannel \"C%d\" to 100" % size)
		await rec(1.2)
		run("play \"ping\" on soundChannel \"C%d\"" % size)
		near("the length of reverbSize %d" % size, length(await rec(2.2)), HZChannelsSeconds(size), 0.25 * HZChannelsSeconds(size))
		AudioServer.set_bus_mute(AudioServer.get_bus_index("HZ C%d" % size), true)

	# no clicks: a new volume, the reverb's start, a stop, a fade out
	await rec(0.2)
	run("play \"low\" looping on soundChannel \"D\"")
	await rec(0.2)
	for line in ["set the volume of soundChannel \"D\" to 20", "set the volume of soundChannel \"D\" to 100", "set the reverb of soundChannel \"D\" to 50",
			"set the reverb of soundChannel \"D\" to 0", "play stop on soundChannel \"D\" with fade 0.3 seconds"]:
		run(line)
		smooth(line, await rec(0.5), 0.02)
	run("play \"low\" looping on soundChannel \"E\"")
	await rec(0.3)
	run("play stop on soundChannel \"E\"")
	smooth("play stop", await rec(0.3), 0.02)

	# one looping sound in place of another over a second: as loud all along
	run("play \"noise\" looping on soundChannel \"F\"")
	await rec(0.3)
	run("play \"noise two\" looping on soundChannel \"F\" with fade 1 second")
	var across := await rec(1.4)
	var low := 99.0
	var high := -99.0
	var part := int(rate / 20)
	for k in across.size() / part:
		var l := db(rms(across.slice(k * part, (k + 1) * part)) / plain)
		low = minf(low, l)
		high = maxf(high, l)
	tell("a cross-fade", low > -1.2 and high < 1.2, "%.2f to %.2f dB" % [low, high])
	tell("then the new one alone", ch.sounds(ch.of(null, "F")) == PackedStringArray(["noise two"]), ch.sounds(ch.of(null, "F")))
	run("play stop on soundChannel \"F\"")
	print("END")
	quit()


## A sound of the stack, made here: so many seconds of a function of the time
func _sound(named: String, seconds: float, f: Callable) -> void:
	var n := int(seconds * rate)
	var d := PackedByteArray()
	d.resize(n * 2)
	for i in n:
		d.encode_s16(i * 2, int(clampf(f.call(i / rate), -1, 1) * 32767))
	var w := AudioStreamWAV.new()
	w.format = AudioStreamWAV.FORMAT_16_BITS
	w.mix_rate = int(rate)
	w.data = d
	var path := "user://%s.res" % named.replace(" ", "-")
	ResourceSaver.save(w, path)
	hz.stack.data.sounds[named] = path


func _tones(t: float) -> float:
	var v := 0.0
	for f in [200, 630, 2000, 6300]:
		v += 0.1 * sin(TAU * f * t)
	return v


func run(line: String) -> void:
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	hz.talk.run(M.new(&"", [], hz.this_card, hz.this_card), line, {})


## What is heard in the next so many seconds
func rec(seconds: float) -> PackedVector2Array:
	# (what was mixed before the last line reached the mixer)
	for i in 3:
		await process_frame
	cap.clear_buffer()
	var n := int(seconds * rate)
	while cap.get_frames_available() < n:
		await process_frame
	return cap.get_buffer(n)


## The same once what the last line changed has got there
func settled(seconds: float) -> PackedVector2Array:
	await rec(0.1)
	return await rec(seconds)


func rms(a: PackedVector2Array) -> float:
	var s := 0.0
	for v in a:
		s += v.x * v.x
	return sqrt(s / maxi(1, a.size()))


func db(v: float) -> float:
	return 20 * log(maxf(v, 1e-9)) / log(10)


## How loud one tone is in it
func tone(a: PackedVector2Array, f: float) -> float:
	var c := 0.0
	var s := 0.0
	var n := int(rate / 10) * 5 # (whole rounds of all the tones)
	for i in n:
		c += a[i].x * cos(TAU * f * i / rate)
		s += a[i].x * sin(TAU * f * i / rate)
	return sqrt(c * c + s * s) / n


## WebAudio's low-pass filter without a peak (SoundFx.lowpass): its gain at f
func _lowpass(f: float, cut: float) -> float:
	var w := TAU * cut / rate
	var alpha := sin(w) / sqrt(2)
	var b0 := (1 - cos(w)) / 2
	var z := TAU * f / rate
	var num := Vector2(b0 + 2 * b0 * cos(z) + b0 * cos(2 * z), -2 * b0 * sin(z) - b0 * sin(2 * z)).length()
	var den := Vector2(1 + alpha - 2 * cos(w) * cos(z) + (1 - alpha) * cos(2 * z), 2 * cos(w) * sin(z) - (1 - alpha) * sin(2 * z)).length()
	return num / den


func HZChannelsSeconds(size: int) -> float:
	return ch.room_seconds(size)


## Until it is 60 dB quieter, from how its sound dies away between 5 and 25 dB below (of what is still to come)
func length(a: PackedVector2Array) -> float:
	var still: PackedFloat64Array = []
	still.resize(a.size() + 1)
	for i in range(a.size() - 1, -1, -1):
		still[i] = still[i + 1] + a[i].x * a[i].x
	var start := 0
	while start < a.size() and absf(a[start].x) < 1e-4:
		start += 1
	start += int(0.05 * rate) # (past the sound itself)
	var at := []
	for level in [5.0, 25.0]:
		var i := start
		while i < a.size() and still[i] > still[start] * pow(10, -level / 10):
			i += 1
		at.append(i)
	return (at[1] - at[0]) / rate * 3


func near(what: String, got: float, want: float, by: float) -> void:
	tell(what, absf(got - want) <= by, "%.2f (want %.2f)" % [got, want])


## No step between two samples a sound of 100 Hz does not make
func smooth(what: String, a: PackedVector2Array, most: float) -> void:
	var step := 0.0
	for i in range(1, a.size()):
		step = maxf(step, absf(a[i].x - a[i - 1].x))
	tell("no click: " + what, step < most, "%.4f" % step)


func tell(what: String, ok: bool, value: Variant) -> void:
	print("OK  " if ok else "BAD ", what, " ", value)
