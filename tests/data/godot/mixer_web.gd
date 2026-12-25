extends Node
## How the sound channels sound in a browser (SOUND-MIXER-SPEC-ja.md §16; tools/godot/mixer.sh web): an autoload of the exported
## page, what the page sends out asked of its recorder (mixer_web.js). Once with the sounds mixed by Godot (a stack that uses
## muffle or reverb), once by the page, which knows the volumes but no effect. A line for each check, "WEB OK …" or "WEB BAD …".

var hz
var plain := 0.0


func _ready() -> void:
	for i in 60:
		await get_tree().process_frame
	hz = get_node("/root/HZ")
	var mixes: bool = hz.stack.data.sound_effects
	# (4 s long: its rounds begin where a tone's round does)
	var rate := 44100.0
	var d := PackedByteArray()
	d.resize(int(rate) * 8)
	for i in int(rate) * 4:
		var v := 0.0
		for f in [200, 630, 2000, 6300]:
			v += 0.1 * sin(TAU * f * i / rate)
		d.encode_s16(i * 2, int(v * 32767))
	var w := AudioStreamWAV.new()
	w.format = AudioStreamWAV.FORMAT_16_BITS
	w.mix_rate = int(rate)
	w.data = d
	ResourceSaver.save(w, "user://tones.res")
	hz.stack.data.sounds["tones"] = "user://tones.res"
	plain = (await heard("play \"tones\" looping on soundChannel \"A\""))[4]
	tell("play", plain > -20, plain)
	await near("volume 50", "set the volume of soundChannel \"A\" to 50", -6.02)
	await near("volume 100", "set the volume of soundChannel \"A\" to 100", 0)
	var shut := await heard("set the muffle of soundChannel \"A\" to 70")
	if mixes:
		tell("muffle 70", absf(shut[0] - (plain - 3)) < 1 and shut[2] < shut[0] - 14 and shut[2] > shut[0] - 18, shut)
	else:
		tell("muffle 70 is not heard, its sound is", absf(shut[4] - plain) < 0.5, shut)
	await near("muffle 0", "set the muffle of soundChannel \"A\" to 0", 0)
	tell("muted", (await heard("set the muted of soundChannel \"A\" to true"))[4] < -80, "")
	await near("muted no more", "set the muted of soundChannel \"A\" to false", 0)
	tell("stopped with a fade", (await heard("play stop on soundChannel \"A\" with fade 0.5 seconds"))[4] < -80, "")
	# a 3D node's sound, then another channel's: the buses made for them must quiet nothing
	plain = (await heard("play \"tones\" at model3D \"Crate\" looping on soundChannel \"A\""))[4]
	tell("from a 3D node", plain > -50, plain)
	await near("from a 3D node at volume 50", "set the volume of soundChannel \"A\" to 50", -6.02)
	await heard("play stop on soundChannel \"A\"")
	plain = (await heard("play \"tones\" looping on soundChannel \"B\""))[4]
	tell("another channel after it", plain > -20, plain)
	tell("stopped", (await heard("play stop on soundChannel \"B\""))[4] < -80, "")
	print("WEB END")


## The line run, then what is heard 1.2 s later: the four tones and the whole in dB
func heard(line: String) -> PackedFloat64Array:
	var M = load("res://addons/hyperzebra/runtime/hz_message.gd")
	hz.talk.run(M.new(&"", [], hz.this_card, hz.this_card), line, {})
	await get_tree().create_timer(1.2).timeout
	var v := PackedFloat64Array()
	for t in str(JavaScriptBridge.eval("hzHeard()")).split(" ", false):
		v.append(t.to_float())
	while v.size() < 5:
		v.append(-120)
	return v


func near(what: String, line: String, want: float) -> void:
	var got := (await heard(line))[4] - plain
	tell(what, absf(got - want) < 0.5, "%.2f (want %.2f)" % [got, want])


func tell(what: String, ok: bool, value: Variant) -> void:
	print("WEB ", "OK  " if ok else "BAD ", what, " ", value)
