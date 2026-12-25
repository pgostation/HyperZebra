extends Node2D

var music_bus: int = AudioServer.get_bus_index(&"Music")
var lost := AudioServer.get_bus_index("Nowhere")

@onready var tune: AudioStreamPlayer = $Tune


func drip() -> void:
	$Drip.play()


func click() -> void:
	$Click.play()


func away() -> void:
	tune.bus = "UI"
	tune.play()


func quieter(db: float) -> void:
	AudioServer.set_bus_volume_db(music_bus, db)


func share(v: float) -> void:
	AudioServer.set_bus_volume_linear(0, v)


func silence(on: bool) -> void:
	AudioServer.set_bus_mute(AudioServer.get_bus_index("Master"), on)


func told() -> String:
	return "%s %d %d %s %s" % [AudioServer.get_bus_name(music_bus), AudioServer.bus_count, lost, AudioServer.is_bus_mute(3), AudioServer.get_bus_volume_db(music_bus)]


func stopped() -> void:
	tune.stop()


func wobble() -> void:
	AudioServer.set_bus_effect_enabled(1, 0, false)
