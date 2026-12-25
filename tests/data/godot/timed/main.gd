extends Control
## Timed: a run of awaits (a timer, a tween, the next frame, a signal, a function that waits) and two Timer nodes

var steps: Array = []
var box: ColorRect
var ticker: Timer
var ticks := 0


func _ready() -> void:
	box = ColorRect.new()
	box.size = Vector2(20, 20)
	add_child(box)
	ticker = Timer.new()
	ticker.wait_time = 0.25
	ticker.timeout.connect(_on_tick)
	add_child(ticker)
	ticker.start()
	var once := Timer.new()
	once.one_shot = true
	once.autostart = true
	once.wait_time = 0.15
	once.timeout.connect(func() -> void: steps.append("once"))
	add_child(once)
	_listen()
	_run(3)


func _on_tick() -> void:
	ticks += 1
	if ticks == 3:
		ticker.stop()


func _listen() -> void:
	await Bus.done
	steps.append("heard")


func _run(n: int) -> void:
	var where := "start"
	steps.append(where)
	await get_tree().create_timer(0.5).timeout
	steps.append("timer %d" % n)
	if n > 2:
		var tween := create_tween()
		tween.tween_property(box, "position:x", 100.0, 0.3).set_trans(Tween.TRANS_QUAD)
		await tween.finished
		steps.append("tween %d" % int(box.position.x))
	await get_tree().process_frame
	await Bus.job(n)
	steps.append("job done " + where)
	get_tree().create_timer(0.2).timeout.connect(box.queue_free)
