class_name HZSound3D
extends Node
## Sounds placed in 3D (HyperZebra's Scene3DSound, 3D-BASIC-SPEC-ja.md §4.5): play "name" at <node> [looping] plays a sound
## of the stack from a node, heard from the camera of the card shown: louder the nearer (the inverse of the distance from 1 m
## on, nothing past the node's soundRange, fading over its last fifth, its soundVolume on top), to the left or right as it
## is seen. One sound a node (a new one stops the one before); play stop at <node> stops it, play stop stops them all. The
## gains follow the node and the camera as they move; a node no longer shown stops. Each sound plays on a bus of its own
## whose panner gives the two gains (exactly for a mono sound; a stereo one's sides mix a little).

const NEAR := 1.0

## {node, name, looping, player, bus, left, right}
var _playing: Array = []
var _free_buses: Array = []
var _bus_count := 0


func play(n: HZNode3D, name: String, looping: bool, stream: AudioStream) -> void:
	stop(n)
	var bus := _bus()
	var p := AudioStreamPlayer.new()
	p.stream = stream
	p.bus = bus
	add_child(p)
	var e := {"node": n, "name": name, "looping": looping, "player": p, "bus": bus, "left": -1.0, "right": -1.0}
	p.finished.connect(func(): _finished(e))
	_playing.append(e)
	_tune(e)
	p.play()


func _finished(e: Dictionary) -> void:
	if e.looping and _playing.has(e):
		(e.player as AudioStreamPlayer).play()
	else:
		_drop(e)


func stop(n: HZNode3D) -> void:
	for e in _playing.duplicate():
		if e.node == n:
			_drop(e)


func stop_all() -> void:
	for e in _playing.duplicate():
		_drop(e)


func _drop(e: Dictionary) -> void:
	_playing.erase(e)
	var p: AudioStreamPlayer = e.player
	if is_instance_valid(p):
		p.stop()
		p.queue_free()
	_free_buses.append(e.bus)


## The sound a node plays now (its sound3D), "done" when none
func sound_of(n: HZNode3D) -> String:
	for e in _playing:
		if e.node == n and (e.player as AudioStreamPlayer).playing:
			return e.name
	return "done"


## The gains a node's sound plays at now ("left,right"), or empty
func gains_of(n: HZNode3D) -> String:
	for e in _playing:
		if e.node == n:
			return HZNode3D.num(e.left) + "," + HZNode3D.num(e.right)
	return ""


## Each frame: the gains for where things are now; a sound whose node is not shown on the card any more stops
func poll(view: HZView3D) -> void:
	if _playing.is_empty():
		return
	var shown := view.shown_nodes()
	var cam := view.camera()
	for e in _playing.duplicate():
		var n: HZNode3D = e.node
		if not is_instance_valid(n) or not n.is_inside_tree() or not n.is_shown() or not shown.has(n):
			_drop(e)
			continue
		_tune(e, cam)


func _tune(e: Dictionary, cam: HZNode3D = null) -> void:
	var g := gains(e.node, cam)
	if absf(g.x - e.left) < 1e-3 and absf(g.y - e.right) < 1e-3:
		return
	e.left = g.x
	e.right = g.y
	# (Godot's panner moves one side's sound to the other: a mono sound at volume v and pan p is v·(1-p) left and v·(1+p)
	# right, so v is the gains' mean and p their difference over their sum)
	var sum := g.x + g.y
	var p: AudioStreamPlayer = e.player
	p.volume_db = linear_to_db(sum / 2) if sum > 0 else -80.0
	var pan := 0.0 if sum <= 0 else (g.y - g.x) / sum
	var bi := AudioServer.get_bus_index(e.bus)
	if bi >= 0:
		(AudioServer.get_bus_effect(bi, 0) as AudioEffectPanner).pan = pan


## How loud a node's sound is in each ear (x left, y right): heard from the camera (none: the space's origin, looking along -z)
static func gains(n: HZNode3D, cam: HZNode3D) -> Vector2:
	var src := n.world_position()
	var at := Vector3.ZERO if cam == null else cam.world_position()
	var right := Vector3(1, 0, 0) if cam == null else cam.world_rotation() * Vector3(1, 0, 0)
	var dv := src - at
	var d := dv.length()
	var rng := maxf(NEAR, n.sound_range)
	var loud := NEAR / maxf(NEAR, d)
	if d >= rng:
		loud = 0.0
	elif d > rng * 0.8:
		loud *= (rng - d) / (rng * 0.2)
	loud *= clampf(n.sound_volume / 100.0, 0, 1)
	var pan := 0.0 if d < 1e-4 else clampf(dv.dot(right) / d, -1, 1)
	var a := (pan + 1) * PI / 4
	return Vector2(minf(1, sqrt(2) * cos(a)) * loud, minf(1, sqrt(2) * sin(a)) * loud)


## A bus with a panner for one sound (made once, used again)
func _bus() -> String:
	if not _free_buses.is_empty():
		return _free_buses.pop_back()
	_bus_count += 1
	var nm := "HZ Sound3D %d" % _bus_count
	var i := AudioServer.bus_count
	AudioServer.add_bus(i)
	AudioServer.set_bus_name(i, nm)
	AudioServer.set_bus_send(i, &"Master")
	AudioServer.add_bus_effect(i, AudioEffectPanner.new(), 0)
	return nm
