class_name HZStats
extends Control
## The numbers of the game over the card (the stack's showStats: SAVE-INSPECT-SPEC-ja.md §4.3), as HyperZebra's GameStats and
## StatsOverlay: "60 fps  4.2 ms  sprites 312" at the card's top right, drawn again twice a second. Nothing is counted while
## they are not shown.

## How many steps are kept, and of how many the time is the average
const RING := 300
const RECENT := 60

var hz
## When each of the last steps ended and how long it took (microseconds), the oldest first
var _ended := PackedInt64Array()
var _took := PackedInt64Array()
var _shown := false
var _next := 0
var _text := ""


func _init(runtime = null) -> void:
	hz = runtime
	name = "Stats"
	set_anchors_preset(Control.PRESET_FULL_RECT)
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	auto_translate_mode = Node.AUTO_TRANSLATE_MODE_DISABLED


func showing() -> bool:
	return _shown


## A step of the game ended (HZGame._tick)
func stepped(usec: int) -> void:
	_ended.append(Time.get_ticks_usec())
	_took.append(usec)
	if _ended.size() > RING:
		_ended = _ended.slice(_ended.size() - RING)
		_took = _took.slice(_took.size() - RING)


func _process(_delta: float) -> void:
	var want: bool = hz.stack != null and hz.this_card != null and bool(hz.stack_setting(&"showstats"))
	if want != _shown:
		_shown = want
		_ended.clear()
		_took.clear()
		_next = 0
		RenderingServer.viewport_set_measure_render_time(get_viewport().get_viewport_rid(), want)
		queue_redraw()
	if want and Time.get_ticks_msec() >= _next:
		_next = Time.get_ticks_msec() + 500
		_text = line(hz.this_card)
		queue_redraw()


## The steps that ended in the last second (0: the game stands still)
func fps() -> int:
	if _ended.is_empty() or Time.get_ticks_usec() - _ended[-1] > 1000000:
		return 0
	var n := 0
	for t in _ended:
		if _ended[-1] - t < 1000000:
			n += 1
	return n


## What a step takes: the average of the last ones, and the drawing (milliseconds)
func step_ms() -> float:
	if _took.is_empty():
		return 0.0
	var last := _took.slice(maxi(0, _took.size() - RECENT))
	var sum := 0
	for t in last:
		sum += t
	return sum / 1000.0 / last.size() + RenderingServer.get_frame_setup_time_cpu() \
		+ RenderingServer.viewport_get_measured_render_time_cpu(get_viewport().get_viewport_rid())


## The line of a card (GameStats.line)
func line(cd: HZCard) -> String:
	var out := "%d fps  %.1f ms" % [fps(), step_ms()]
	var game: HZGame = hz.game
	for k in [["sprites", game.shown(cd).size()], ["particles", game.particles(cd)], ["tweens", hz.tweens.count()],
			["walkers", hz.walks.count()], ["nodes", game.nodes3d(cd).size()]]:
		if k[1] > 0:
			out += "  %s %d" % k
	return out


func _draw() -> void:
	if not _shown or _text == "" or hz.this_card == null:
		return
	var f := HZDraw.font("Monaco", "")
	var w := f.get_string_size(_text, HORIZONTAL_ALIGNMENT_LEFT, -1, 12).x + 12
	var h := f.get_height(12) + 4
	var corner: Vector2 = (hz.this_card as HZCard).get_global_transform_with_canvas() * Vector2(hz.stack.data.card_size.x, 0)
	var at := corner + Vector2(-w - 4, 4)
	draw_style_box(_back(), Rect2(at, Vector2(w, h)))
	draw_string(f, at + Vector2(6, 2 + f.get_ascent(12)), _text, HORIZONTAL_ALIGNMENT_LEFT, -1, 12, Color.WHITE)


static func _back() -> StyleBoxFlat:
	var b := StyleBoxFlat.new()
	b.bg_color = Color(0, 0, 0, 140 / 255.0)
	b.set_corner_radius_all(4)
	return b
