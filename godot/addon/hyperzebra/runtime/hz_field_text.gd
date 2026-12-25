@tool
class_name HZFieldText
extends Control
## A locked field's text in more than one style, or with readings (rubies) over it, laid out and drawn as HyperZebra does
## (CardRenderer.layout and runShown; TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.2): a Label has one style and no rubies. A
## field of one style keeps its Label or TextEdit (HZField._build).

var field: HZField
var _lines: Array = []
var _made := false
var _bar: VScrollBar

## Punctuation that hangs at the end of a line instead of starting the next
const HANGING := "、。，．,.」』）)！？!?ー"


func _init() -> void:
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	clip_contents = true


## The text, its styles or its place changed: laid out again when it is next drawn or asked for
func changed() -> void:
	_made = false
	queue_redraw()
	_place_bar.call_deferred()


# ============================================================================================== the layout

## The lines: {start, runs, width, ascent, height}; a run {text, start, x, width, font, size, style, color, ruby, pad}
func lines() -> Array:
	if not _made:
		_made = true
		_lines = _layout(HZChunks.normalize_lines(field.text), 1e9 if field.dont_wrap else maxf(1.0, _room()))
	return _lines


func _left() -> float:
	return (8.0 if field.wide_margins else 3.0) + _view()


## A scrolling field's text starts 2 in (CardRenderer.SCROLL_DX, SCROLL_DY)
func _view() -> float:
	return 2.0 if field.style_name() == "scrolling" else 0.0


func _top() -> float:
	return (5.0 if field.wide_margins else 1.0) + _view()


## The width the lines have
func _room() -> float:
	var right := field.size.x
	match field.style_name():
		"scrolling":
			right -= 16.0
		"shadow":
			right -= 2.0
	return right - _left() + _view() - (8.0 if field.wide_margins else 4.0)


func _look(at: int) -> Dictionary:
	var name := field.text_font
	var style := field.text_style
	var size := field.text_size
	var color := field.posed_color("text", field.fore_color)
	for r in field.runs:
		if at >= r.from and at < r.to:
			name = str(r.get("font", name))
			style = str(r.get("style", style))
			size = int(r.get("size", size))
			if r.has("color"):
				color = Color.from_string(str(r.color), color)
	size = maxi(1, size)
	style = style.to_lower()
	var rim := style.contains("outline") or style.contains("shadow")
	var font := HZDraw.font(name, style.replace("bold", "") if rim else style)
	var m := HZDraw.metrics(name, font, size)
	return {"font": font, "size": size, "style": style, "color": color,
		"name": name, "ascent": m.x, "descent": m.y}


static func _width(look: Dictionary, s: String) -> float:
	return look.font.get_string_size(s, HORIZONTAL_ALIGNMENT_LEFT, -1, look.size).x


## A reading's size: half its base's, at least 6
static func _ruby_size(size: int) -> int:
	return maxi(6, size / 2)


static func _breaks_anywhere(c: int) -> bool:
	return (c >= 0x3000 and c < 0xA000) or (c >= 0xF900 and c < 0xFB00) or (c >= 0xFF00 and c < 0xFFF0) or c >= 0x20000


static func _new_line(at: int) -> Dictionary:
	return {"start": at, "runs": [], "width": 0.0, "ascent": 0.0, "height": 0.0}


static func _run(look: Dictionary, s: String, at: int, x: float, w: float) -> Dictionary:
	return {"text": s, "start": at, "x": x, "width": w, "look": look, "ruby": null, "pad": 0.0}


static func _grow(line: Dictionary, ascent: float, descent: float) -> void:
	line.ascent = maxf(line.ascent, ascent)
	line.height = maxf(line.height, ascent + descent)


## Where a style or a ruby starts or ends (a ruby's base is one piece, in the style it starts with)
func _bounds(n: int) -> Array:
	var at := {0: true, n: true}
	for r in field.runs:
		at[clampi(r.from, 0, n)] = true
		at[clampi(r.to, 0, n)] = true
	for r in field.rubies:
		if r[0] + r[1] > n:
			continue
		for k in range(r[0] + 1, r[0] + r[1]):
			at.erase(k)
		at[r[0]] = true
		at[r[0] + r[1]] = true
	var out := at.keys()
	out.sort()
	return out


func _layout(text: String, width: float) -> Array:
	var out: Array = []
	var bounds := _bounds(text.length())
	var readings := {}
	for r in field.rubies:
		if r[0] + r[1] <= text.length():
			readings[r[0]] = r
	var line := _new_line(0)
	var x := 0.0
	var look := _look(0)
	for k in bounds.size() - 1:
		var a: int = bounds[k]
		var z: int = bounds[k + 1]
		look = _look(a)
		if readings.has(a):
			var laid := _lay_ruby(out, line, x, look, text, readings[a], width)
			line = laid[0]
			x = laid[1]
			continue
		var i := a
		var seg = null
		while i < z:
			# the next piece: up to a line break, a space (with it) or a character lines break after
			var c := text.unicode_at(i)
			if c == 10:
				_grow(line, look.ascent, look.descent)
				line.width = x
				out.append(line)
				line = _new_line(i + 1)
				x = 0.0
				seg = null
				i += 1
				continue
			var j := i
			while j < z and text.unicode_at(j) != 10 and text.unicode_at(j) != 32 and not _breaks_anywhere(text.unicode_at(j)):
				j += 1
			if j < z and (text.unicode_at(j) == 32 or (j == i and text.unicode_at(j) != 10)):
				j += 1
			var piece := text.substr(i, j - i)
			var w: float = _width(look, piece) if seg == null else _width(look, seg.text + piece) - seg.width
			var hangs := piece.length() == 1 and HANGING.contains(piece)
			if x > 0 and x + w > width and not hangs:
				var carried := _carried(line, text, i) if i == a else []
				if carried.is_empty():
					line.width = x
					out.append(line)
					line = _new_line(i)
					x = 0.0
				else:
					# (a word in two styles goes to the next line whole)
					var last = line.runs.back() if not line.runs.is_empty() else null
					line.width = last.x + last.width if last != null else 0.0
					out.append(line)
					line = _new_line(carried[0].start)
					x = 0.0
					for r in carried:
						r.x = x
						r.width = _width(r.look, r.text)
						x += r.width
						_grow(line, r.look.ascent, r.look.descent)
						line.runs.append(r)
				seg = null
				w = _width(look, piece)
			var hung: bool = hangs and x > 0 and x + w > width
			if x == 0 and piece.length() > 1 and _width(look, piece.strip_edges(false, true)) > width:
				# (a word wider than a line: as many characters as fit)
				var n := 1
				while n < piece.length() and _width(look, piece.substr(0, n + 1)) <= width:
					n += 1
				piece = piece.substr(0, n)
				w = _width(look, piece)
				j = i + n
			if seg != null:
				seg.text += piece
				seg.width += w
			else:
				seg = _run(look, piece, i, x, w)
				line.runs.append(seg)
			x = seg.x + seg.width
			_grow(line, look.ascent, look.descent)
			i = j
			if hung and j < text.length():
				line.width = x
				out.append(line)
				line = _new_line(j)
				x = 0.0
				seg = null
	if line.height == 0:
		_grow(line, look.ascent, look.descent)
	line.width = x
	out.append(line)
	return out


## A ruby's base: whole on this line or the next, widened to its reading; one longer than a line is broken, its reading
## shared out. [the line now, x]
func _lay_ruby(out: Array, line: Dictionary, x: float, look: Dictionary, text: String, ruby: Array, width: float) -> Array:
	var base := text.substr(ruby[0], ruby[1])
	var small := _ruby_size(look.size)
	var bw := _width(look, base)
	var pad := maxf(0.0, look.font.get_string_size(ruby[2], HORIZONTAL_ALIGNMENT_LEFT, -1, small).x - bw)
	var rm := HZDraw.metrics(look.name, look.font, small)
	var over := 0.0 if field.fixed_line_height else rm.x + rm.y
	if x > 0 and x + bw + pad > width:
		line.width = x
		out.append(line)
		line = _new_line(ruby[0])
		x = 0.0
	if bw + pad <= width:
		var r := _run(look, base, ruby[0], x, bw + pad)
		r.ruby = ruby
		r.pad = pad
		line.runs.append(r)
		_grow(line, look.ascent + over, look.descent)
		return [line, x + bw + pad]
	var at := 0
	while at < base.length():
		var n := 1
		while at + n < base.length() and _width(look, base.substr(at, n + 1)) <= width:
			n += 1
		if at > 0:
			line.width = x
			out.append(line)
			line = _new_line(ruby[0] + at)
		var r := _run(look, base.substr(at, n), ruby[0] + at, 0.0, _width(look, base.substr(at, n)))
		r.ruby = ruby
		line.runs.append(r)
		_grow(line, look.ascent + over, look.descent)
		x = r.width
		at += n
	return [line, x]


## The start of a word the line ends with that goes on at i in another style, taken off the line; [] when the text breaks
## there anyway or the word is all the line has
func _carried(line: Dictionary, text: String, i: int) -> Array:
	if i <= 0 or text.unicode_at(i - 1) in [10, 32] or _breaks_anywhere(text.unicode_at(i - 1)) or _breaks_anywhere(text.unicode_at(i)):
		return []
	var runs: Array = line.runs
	var k := runs.size()
	while k > 0 and (runs[k - 1].ruby == null and _last_break(runs[k - 1].text) < 0):
		k -= 1
	if k == 0:
		return []
	var out: Array = []
	var r: Dictionary = runs[k - 1]
	var b: int = _last_break(r.text) if r.ruby == null else r.text.length() - 1
	if b + 1 < r.text.length():
		out.append(_run(r.look, r.text.substr(b + 1), r.start + b + 1, 0.0, 0.0))
		r.text = r.text.substr(0, b + 1)
		r.width = _width(r.look, r.text)
	out.append_array(runs.slice(k))
	runs.resize(k)
	return out


static func _last_break(s: String) -> int:
	for q in range(s.length() - 1, -1, -1):
		if s.unicode_at(q) == 32 or _breaks_anywhere(s.unicode_at(q)):
			return q
	return -1


# ============================================================================================== where things are

func _line_height(line: Dictionary) -> float:
	return float(maxi(field.text_height, field.text_size)) if field.fixed_line_height else line.height


func content_height() -> float:
	var h := _top()
	for line in lines():
		h += _line_height(line)
	return h


func _line_x(line: Dictionary) -> float:
	match field.hz_align("left"):
		HORIZONTAL_ALIGNMENT_CENTER:
			return _left() + floorf((_room() + 1.0 - line.width) / 2.0)
		HORIZONTAL_ALIGNMENT_RIGHT:
			return _left() + _room() - line.width
	return _left()


## Where a click at a point of the field falls, as HZField.hit_click
func hit(p: Vector2) -> Array:
	var length := field.text.length()
	if length == 0:
		return [-1, 0, 0]
	var y := _top() - field.scroll_now()
	var all := lines()
	for li in all.size():
		var line: Dictionary = all[li]
		var h := maxf(1.0, _line_height(line))
		var last: bool = li == all.size() - 1
		if p.y < y + h or last:
			var below := int((p.y - y - h) / h) + 1 if last and p.y >= y + h else 0
			var x := p.x - _line_x(line)
			var end: int = line.start
			for r in line.runs:
				for k in r.text.length():
					if x < r.x + _to(r, k + 1):
						return [r.start + k, 0, below]
				end = r.start + r.text.length()
			return [mini(line.start, length), 0, below] if line.runs.is_empty() else [end - 1, 1, below]
		y += h
	return [-1, 0, 0]


## The width of a run's first k characters, a widened base's share of the room with them
static func _to(r: Dictionary, k: int) -> float:
	return _width(r.look, r.text.substr(0, k)) + r.pad * k / r.text.length()


# ============================================================================================== drawing

func _draw() -> void:
	if field == null:
		return
	var y := _top() - field.scroll_now()
	var limit := field.shown_chars()
	for line in lines():
		var h := _line_height(line)
		if y + h > 0 and y < size.y:
			var base: float = y + (h - floorf(h / 4.0) if field.fixed_line_height else line.ascent)
			var x := _line_x(line)
			# (the outline round the letters first, under all the line's letters)
			if field.text_outline_width > 0:
				for r in line.runs:
					_draw_run(r, x, base, limit, true)
			for r in line.runs:
				_draw_run(r, x, base, limit, false)
		y += h


func _draw_run(r: Dictionary, left: float, base: float, limit: int, rim: bool) -> void:
	var n: int = r.text.length()
	var seen := n if limit < 0 else clampi(limit - r.start, 0, n)
	var x: float = left + r.x
	if seen > 0:
		if r.pad > 0:
			for k in seen:
				_letters(r.look, r.text[k], x + _width(r.look, r.text.substr(0, k)) + r.pad * (2 * k + 1) / (2 * n), base, rim)
		else:
			_letters(r.look, r.text.substr(0, seen), x, base, rim)
		if not rim and r.look.style.contains("underline"):
			draw_rect(Rect2(x, base + 1, _to(r, seen), 1), r.look.color)
	# (a reading shows when its whole base does)
	if r.ruby != null and (limit < 0 or r.ruby[0] + r.ruby[1] <= limit):
		var reading: String = r.ruby[2]
		if n < r.ruby[1]:
			var a := roundi(float(r.start - r.ruby[0]) * reading.length() / r.ruby[1])
			reading = reading.substr(a, roundi(float(r.start + n - r.ruby[0]) * reading.length() / r.ruby[1]) - a)
		var small := _ruby_size(r.look.size)
		var w: float = r.look.font.get_string_size(reading, HORIZONTAL_ALIGNMENT_LEFT, -1, small).x
		var look := {"font": r.look.font, "size": small, "style": "", "color": r.look.color}
		_letters(look, reading, x + (r.width - w) / 2.0, base - r.look.ascent - HZDraw.metrics(r.look.name, r.look.font, small).y, rim)


func _letters(look: Dictionary, s: String, x: float, y: float, rim: bool) -> void:
	var at := Vector2(x, y)
	if rim:
		draw_string_outline(look.font, at, s, HORIZONTAL_ALIGNMENT_LEFT, -1, look.size, int(round(field.text_outline_width * 2.0)), field.text_outline_color)
		return
	var shadow: bool = look.style.contains("shadow")
	if shadow or look.style.contains("outline"):
		# HyperCard's drawn styles (CardRenderer.styledText): the rim in the colour, the letters white
		var round_it := [Vector2(-1, 0), Vector2(0, -1), Vector2(1, 0), Vector2(0, 1)]
		if shadow:
			round_it += [Vector2(1, 1), Vector2(2, 1), Vector2(1, 2)]
		for d in round_it:
			draw_string(look.font, at + d, s, HORIZONTAL_ALIGNMENT_LEFT, -1, look.size, look.color)
		draw_string(look.font, at, s, HORIZONTAL_ALIGNMENT_LEFT, -1, look.size, Color.WHITE)
		return
	draw_string(look.font, at, s, HORIZONTAL_ALIGNMENT_LEFT, -1, look.size, look.color)


# ============================================================================================== a scrolling field's bar

## The bar at the right of a scrolling field; the wheel over the field turns it too (HZField._gui_input)
func _place_bar() -> void:
	if field == null or not is_inside_tree():
		return
	if field.style_name() != "scrolling":
		if _bar != null:
			_bar.queue_free()
			_bar = null
		return
	if _bar == null:
		_bar = VScrollBar.new()
		_bar.step = 1.0
		add_child(_bar)
		_bar.value_changed.connect(func(v: float) -> void: field.scrolled(int(v)))
	_bar.position = Vector2(size.x - 16, 1)
	_bar.size = Vector2(15, maxf(0.0, size.y - 2))
	_bar.max_value = content_height()
	_bar.page = maxf(1.0, field.size.y - 5)
	_bar.set_value_no_signal(field.scroll_now())


## The furthest the text scrolls
func most() -> int:
	return maxi(0, int(content_height() - (field.size.y - 5)))
