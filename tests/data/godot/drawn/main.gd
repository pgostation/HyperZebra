extends Node2D
## Draws a board, a moving spot, the best score and an icon; keeps the best score in a ConfigFile.

const ICON: Texture2D = preload("res://icon.svg")
const INK: Color = Color("#20304a")

var font: SystemFont = SystemFont.new()
var best: int = 0
var spot: Dictionary = {"at": Vector2(40, 50), "step": Vector2(10, 0)}
var away: int = 0


func _ready() -> void:
	font.font_names = PackedStringArray(["sans-serif"])
	var data: ConfigFile = ConfigFile.new()
	if data.load("user://best.cfg") == OK:
		best = int(data.get_value("record", "best", 0))


func keep(score: int) -> void:
	best = maxi(best, score)
	var data: ConfigFile = ConfigFile.new()
	data.set_value("record", "best", best)
	data.save("user://best.cfg")


func _process(_delta: float) -> void:
	spot["at"] += spot["step"]
	queue_redraw()


func _notification(what: int) -> void:
	if what == NOTIFICATION_APPLICATION_FOCUS_OUT:
		away += 1


func _draw() -> void:
	draw_rect(Rect2(10, 20, 100, 40), INK)
	draw_rect(Rect2(10, 20, 100, 40), Color(1, 1, 1), false, 2.0)
	draw_circle(spot["at"], 8, Color(1, 0.5, 0))
	draw_string(font, Vector2(20, 120), "Best %d" % best, HORIZONTAL_ALIGNMENT_LEFT, -1, 18, INK.lightened(0.5))
	draw_texture(ICON, Vector2(200, 40))


# Sounds: a tone made from samples, a sound file played over and over, its volume.
var beep: AudioStreamPlayer = AudioStreamPlayer.new()
var music: AudioStreamPlayer = AudioStreamPlayer.new()


func tone() -> void:
	add_child(beep)
	var data := PackedByteArray()
	data.resize(8)
	for i: int in range(data.size() / 2):
		data.encode_s16(i * 2, -300 + i * 200)
	var stream: AudioStreamWAV = AudioStreamWAV.new()
	stream.format = AudioStreamWAV.FORMAT_16_BITS
	stream.mix_rate = 8000
	stream.data = data
	beep.stream = stream
	beep.volume_db = -6
	beep.play()


func start_music() -> void:
	var tick: AudioStreamWAV = load("res://tick.wav")
	tick.loop_mode = AudioStreamWAV.LOOP_FORWARD
	music.stream = tick
	music.play()


func mute(on: bool) -> void:
	music.volume_db = -80 if on else 0


func stop_music() -> void:
	music.stop()
