@tool
class_name HZField
extends HZPart
## A field: its frame (transparent, opaque, rectangle, shadow, scrolling) drawn here, its text shown by a Label (locked,
## not scrolling), a TextEdit (typed into, or scrolling), or, locked and in more than one style or with rubies, an
## HZFieldText, made when it is ready.

@export_multiline var text: String = "":
	set(value):
		if text == value:
			return
		_follow_runs(text, value)
		_follow_rubies(text, value)
		text = value
		# (the text changed while it revealed: it all shows, no revealDone; Reveals.textChanged)
		if _revealing or _shown_fixed >= 0:
			_revealing = false
			_shown_fixed = -1
			set_process(false)
		_show_text()
## The styles of its text where they are not the field's own: {from, to, style, font, size, color} (each only when it is
## another; to not in it). They move with the text as it changes; a script reads and sets them (the textStyle of word 2 of …)
@export var runs: Array = []:
	set(value):
		runs = value
		_look_changed()
## The readings over its text: [start, length, reading], in order (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.1)
@export var rubies: Array = []:
	set(value):
		rubies = value
		_look_changed()
@export var lock_text: bool = false:
	set(value):
		lock_text = value
		_build()
@export var dont_wrap: bool = false:
	set(value):
		dont_wrap = value
		_build()
@export var show_lines: bool = false:
	set(value):
		show_lines = value
		_changed()
@export var wide_margins: bool = false:
	set(value):
		wide_margins = value
		_build()
@export var fixed_line_height: bool = false:
	set(value):
		fixed_line_height = value
		_look_changed()
@export var auto_tab: bool = false
## A background field: its text is the same on every card (false: each card has its own)
@export var shared_text: bool = false
## The height of a line (0: the font's)
@export var text_height: int = 0:
	set(value):
		text_height = value
		_build()
## The typewriter (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4): characters a second, the waits after characters
## ("、=0.1,。=0.3": a line break waits as 。), the sound each character makes
@export var reveal_speed: float = 30.0
@export var reveal_pause: String = REVEAL_PAUSE
@export var reveal_sound: String = ""
## The outline round the letters (HyperZebra's textOutlineWidth and textOutlineColor): card pixels past their edge (0: none),
## drawn as Godot's own font outline, whose outline_size is the whole stroke (twice this)
@export var text_outline_width: float = 0.0:
	set(value):
		text_outline_width = value
		_build()
@export var text_outline_color: Color = Color.BLACK:
	set(value):
		text_outline_color = value
		_build()

const REVEAL_PAUSE := "、=0.1,。=0.3,!=0.3,?=0.3,…=0.3"
## the characters shown when not revealing (-1: all)
var _shown_fixed := -1
var _revealing := false
var _reveal_from := 0
var _reveal_total := 0
## the game clock's seconds after the start that character from+i comes out
var _reveal_at := PackedFloat64Array()
var _reveal_start := 0.0
var _reveal_last := -1
var _reveal_sound_at := -1e9

var _label: Label
var _edit: TextEdit
var _rich: HZFieldText
var _hold := false


## The styles or the readings changed: the view that shows them now
func _look_changed() -> void:
	if _hold or not is_inside_tree():
		return
	if (_rich != null) != _is_rich():
		_build()
	elif _rich != null:
		_rich.changed()


## Shown with its styles and readings (HZFieldText): a locked field that has some, in its own words (a translation has none)
func _is_rich() -> bool:
	return lock_text and not (runs.is_empty() and rubies.is_empty()) and _shown() == text


## A run's value (key: style, font, size) at a character, or null where the field's own goes
func run_at(i: int, key: String) -> Variant:
	for r in runs:
		if i >= r.from and i < r.to and r.has(key):
			return r[key]
	return null


## A value (key: style, font, size, color) for characters from…to (null: the field's own again): the runs there are cut
## round it, their other values kept
func set_run(from: int, to: int, key: String, value: Variant) -> void:
	if to <= from:
		return
	var out: Array = []
	for r in runs:
		if r.to <= from or r.from >= to or not r.has(key):
			out.append(r)
			continue
		for cut in [[r.from, from], [maxi(r.from, from), mini(r.to, to)], [to, r.to]]:
			if cut[1] <= cut[0]:
				continue
			var part: Dictionary = r.duplicate()
			part.from = cut[0]
			part.to = cut[1]
			if cut[0] >= from and cut[1] <= to:
				part.erase(key)
				if part.size() == 2:
					continue
			out.append(part)
	if value != null:
		out.append({"from": from, "to": to, key: value})
	runs = out


## Where two texts differ: [start, the end of what went, how many came] (OField.textChange)
static func _change(old: String, now: String) -> Array:
	var most := mini(old.length(), now.length())
	var pre := 0
	while pre < most and old.unicode_at(pre) == now.unicode_at(pre):
		pre += 1
	var post := 0
	while post < most - pre and old.unicode_at(old.length() - 1 - post) == now.unicode_at(now.length() - 1 - post):
		post += 1
	return [pre, old.length() - post, now.length() - post - pre]


## The runs after the text changed from old to now: what the change leaves keeps its look, what is new takes that of the
## character after it, at the end the last one's (OField.splicedRuns)
func _follow_runs(old: String, now: String) -> void:
	if runs.is_empty():
		return
	var ch := _change(old, now)
	var pre: int = ch[0]
	var old_end: int = ch[1]
	var came: int = ch[2]
	var delta := now.length() - old.length()
	var next := mini(old_end, old.length() - 1)
	var out: Array = []
	for r in runs:
		var pieces: Array = []
		if r.from < pre:
			pieces.append([r.from, mini(r.to, pre)])
		if came > 0 and next >= r.from and next < r.to:
			pieces.append([pre, pre + came])
		if r.to > old_end:
			pieces.append([maxi(r.from, old_end) + delta, r.to + delta])
		var last = null
		for piece in pieces:
			if piece[1] <= piece[0]:
				continue
			if last != null and last.to == piece[0]:
				last.to = piece[1]
				continue
			last = r.duplicate()
			last.from = piece[0]
			last.to = piece[1]
			out.append(last)
	runs = out


## The readings after the text changed from old to now (Ruby.spliced): one whose base the change touches is gone
func _follow_rubies(old: String, now: String) -> void:
	if rubies.is_empty():
		return
	var ch := _change(old, now)
	var pre: int = ch[0]
	var old_end: int = ch[1]
	var out: Array = []
	for r in rubies:
		if old_end <= r[0]:
			out.append([r[0] + now.length() - old.length(), r[1], r[2]])
		elif pre >= r[0] + r[1]:
			out.append(r)
	rubies = out


## The reading over characters from…to ("": none there any more); the readings it overlaps go
func set_ruby(from: int, to: int, reading: String) -> void:
	var out := rubies.filter(func(r: Array) -> bool: return r[0] + r[1] <= from or r[0] >= to)
	if reading != "" and to > from:
		out.append([from, to - from, reading])
		out.sort_custom(func(a: Array, b: Array) -> bool: return a[0] < b[0])
	rubies = out


## The reading of characters from…to: one ruby's, "" with none there, "mixed" over different ones (Ruby.over)
func ruby_over(from: int, to: int) -> String:
	var first = _ruby_at(from)
	for i in range(from + 1, to):
		if not is_same(_ruby_at(i), first):
			return "mixed"
	return first[2] if first != null else ""


func _ruby_at(i: int) -> Variant:
	for r in rubies:
		if i >= r[0] and i < r[0] + r[1]:
			return r
	return null


## A text with its own styles and readings, in place of all the field had
func set_all(now: String, with_runs: Array = [], with_rubies: Array = []) -> void:
	_hold = true
	runs = []
	rubies = []
	text = now
	runs = with_runs
	rubies = with_rubies
	_hold = false
	_look_changed()


## The text of a notation (|漢字《かんじ》) and its readings, in place of all it had
func set_ruby_text(notation: String) -> void:
	var got := from_notation(notation)
	set_all(got[0], [], got[1])


# ---- the scroll

## How far the text is scrolled, in card pixels (0 unless it is a scrolling field)
func scroll_now() -> int:
	if style_name() != "scrolling":
		return 0
	if _edit != null and _rich == null and is_inside_tree():
		var bar := _edit.get_v_scroll_bar()
		if bar != null and bar.max_value > bar.page:
			# (a TextEdit scrolls by lines: its scroll is lines, the field's pixels)
			set_meta(&"hz_scroll", roundi(_edit.scroll_vertical * _edit.get_line_height()))
	return int(get_meta(&"hz_scroll", 0))


## set the scroll of the field
func set_scroll(to: int) -> void:
	to = maxi(0, to)
	if _rich != null:
		to = mini(to, _rich.most())
	set_meta(&"hz_scroll", to)
	_show_scroll()


## The bar or the wheel moved the text
func scrolled(to: int) -> void:
	set_meta(&"hz_scroll", clampi(to, 0, _rich.most()) if _rich != null else to)
	if _rich != null:
		_rich.changed()


func _show_scroll() -> void:
	if _rich != null:
		_rich.changed()
	elif _edit != null and style_name() == "scrolling":
		_edit.scroll_vertical = float(get_meta(&"hz_scroll", 0)) / maxf(1.0, _edit.get_line_height())


func _ready() -> void:
	_build()


func _changed() -> void:
	queue_redraw()
	if is_inside_tree():
		_build()


func style_name() -> String:
	var s := hz_style.to_lower()
	return s if s != "" else "transparent"


## The distance between its lines: the textHeight only when they are fixed, else the font's own (OField.rowHeight)
func line_height() -> int:
	if fixed_line_height:
		return maxi(1, maxi(text_height, text_size))
	var m := HZDraw.metrics(text_font, hz_font(), text_size)
	return int(m.x + m.y)


## How far Godot's Label and TextEdit put a line's baseline below where HyperZebra has it
func _lower() -> float:
	var h := line_height()
	var up := float(h - h / 4) if fixed_line_height else HZDraw.metrics(text_font, hz_font(), text_size).x
	return roundf(hz_font().get_ascent(text_size)) - up


## The lines of the text as the field lays them out: [{start (its first character), text}], wrapped at its width unless
## dontWrap (HyperZebra's CardRenderer: margins 3 wide, 8 with wideMargins, a scrolling field's bar 16)
func laid_lines() -> Array:
	var t := HZChunks.normalize_lines(text)
	var left := 8 if wide_margins else 3
	var right := size.x - 16 if style_name() == "scrolling" else (size.x - 2 if style_name() == "shadow" else size.x)
	var wrap := right - left - (8 if wide_margins else 4)
	var f := hz_font()
	var out: Array = []
	var start := 0
	for hard in t.split("\n"):
		var line: String = hard
		var at := start
		while not dont_wrap and line.length() > 1 and f.get_string_size(line, HORIZONTAL_ALIGNMENT_LEFT, -1, text_size).x > wrap:
			# (the most of it that fits, cut after a space when there is one)
			var k := 1
			while k < line.length() and f.get_string_size(line.substr(0, k + 1), HORIZONTAL_ALIGNMENT_LEFT, -1, text_size).x <= wrap:
				k += 1
			var sp := line.substr(0, k + 1).rfind(" ")
			if sp > 0:
				k = sp + 1
			out.append({"start": at, "text": line.substr(0, k)})
			at += k
			line = line.substr(k)
		out.append({"start": at, "text": line})
		start += hard.length() + 1
	return out


## Where a click at a point of the field (its own coordinates) falls, as HyperZebra's CardRenderer.hitClick: [the character
## (-1: no text), 1 when the click is right of it (past its line's end), the lines below the last line]
func hit_click(p: Vector2) -> Array:
	if _rich != null:
		return _rich.hit(p)
	var x := p.x
	var y := p.y
	var scrolling := style_name() == "scrolling"
	if scrolling:
		x -= 2
		y -= 2
	var t := HZChunks.normalize_lines(text)
	if t == "":
		return [-1, 0, 0]
	var left := 8 if wide_margins else 3
	var top := 5 if wide_margins else 1
	var lines := laid_lines()
	var lh: int = maxi(1, line_height())
	var yy: int = top - scroll_now()
	var f := hz_font()
	for li in lines.size():
		var line: Dictionary = lines[li]
		var last: bool = li == lines.size() - 1
		if y < yy + lh or last:
			var below: int = int((y - (yy + lh)) / lh) + 1 if last and y >= yy + lh else 0
			var s: String = line.text
			var w := f.get_string_size(s, HORIZONTAL_ALIGNMENT_LEFT, -1, text_size).x
			var wrap_width := size.x - left - (8 if wide_margins else 4) - (16 if scrolling else 0)
			var lx := float(left)
			match text_align.to_lower():
				"center", "centre":
					lx = left + (wrap_width + 1 - w) / 2
				"right":
					lx = left + wrap_width - w
			for k in s.length():
				if s[k] == "\n":
					break
				if x - lx < f.get_string_size(s.substr(0, k + 1), HORIZONTAL_ALIGNMENT_LEFT, -1, text_size).x:
					return [line.start + k, 0, below]
			var visible := s.length()
			if visible == 0:
				return [mini(line.start, t.length()), 0, below]
			return [line.start + visible - 1, 1, below]
		yy += lh
	return [-1, 0, 0]


func _inset() -> Rect2:
	var left := 8.0 if wide_margins else 3.0
	var top := 5.0 if wide_margins else 1.0
	var right := 8.0 if wide_margins else 4.0
	match style_name():
		"scrolling":
			# (HyperZebra's view starts 2 in; the TextEdit's own scroll bar takes its place at the right)
			left += 2.0
			top += 2.0
			right = 1.0
		"shadow":
			right += 2.0
	return Rect2(left, top, maxf(0.0, size.x - left - right), maxf(0.0, size.y - top - 1.0))


## Where the Label or TextEdit goes: its lines' baselines where HyperZebra has them
func _place_text(c: Control) -> void:
	var r := _inset()
	var lower := _lower()
	c.position = r.position - Vector2(0, lower)
	c.size = r.size + Vector2(0, lower)


## The Label or TextEdit that shows the text, made again when the field's kind changes
func _build() -> void:
	if not is_inside_tree():
		return
	var rich := _is_rich()
	var editable := not rich and (not lock_text or style_name() == "scrolling")
	_text_due = false
	if not rich and _rich != null:
		_rich.queue_free()
		_rich = null
	if (editable or rich) and _label != null:
		_label.queue_free()
		_label = null
	if not editable and _edit != null:
		_edit.queue_free()
		_edit = null
	if rich:
		if _rich == null:
			_rich = HZFieldText.new()
			_rich.name = "Text"
			_rich.field = self
			add_child(_rich, false, Node.INTERNAL_MODE_BACK)
		_rich.position = Vector2.ZERO
		_rich.size = size
		_rich.changed()
		queue_redraw()
		return
	var f := hz_font()
	var spacing := roundi(line_height() - f.get_height(text_size))
	if editable:
		if _edit == null:
			_edit = TextEdit.new()
			_edit.name = "Text"
			add_child(_edit, false, Node.INTERNAL_MODE_BACK)
			_edit.text_changed.connect(_typed)
			_edit.gui_input.connect(_edit_input)
			var empty := StyleBoxEmpty.new()
			for s in ["normal", "focus", "read_only"]:
				_edit.add_theme_stylebox_override(s, empty)
		_edit.editable = not lock_text and not Engine.is_editor_hint()
		_edit.context_menu_enabled = false
		_edit.wrap_mode = TextEdit.LINE_WRAPPING_NONE if dont_wrap else TextEdit.LINE_WRAPPING_BOUNDARY
		_edit.add_theme_font_override("font", f)
		_edit.add_theme_font_size_override("font_size", text_size)
		_edit.add_theme_constant_override("line_spacing", spacing)
		var fc := posed_color("text", fore_color)
		_edit.add_theme_color_override("font_color", fc)
		_edit.add_theme_color_override("font_readonly_color", fc)
		_edit.add_theme_color_override("caret_color", fc)
		_edit.add_theme_color_override("selection_color", Color(0.65, 0.8, 1.0))
		_outline(_edit)
		_edit.mouse_filter = Control.MOUSE_FILTER_STOP if not Engine.is_editor_hint() else Control.MOUSE_FILTER_IGNORE
		_place_text(_edit)
		if _edit.text != _shown():
			_edit.text = _shown()
		if int(get_meta(&"hz_scroll", 0)) != 0:
			_show_scroll.call_deferred()
	else:
		if _label == null:
			_label = Label.new()
			_label.name = "Text"
			add_child(_label, false, Node.INTERNAL_MODE_BACK)
			_label.mouse_filter = Control.MOUSE_FILTER_IGNORE
			# (the stack's own translations, not Godot's, translate it: _shown)
			_label.auto_translate_mode = Node.AUTO_TRANSLATE_MODE_DISABLED
			_label.clip_text = true
			_label.vertical_alignment = VERTICAL_ALIGNMENT_TOP
		_label.autowrap_mode = TextServer.AUTOWRAP_OFF if dont_wrap else TextServer.AUTOWRAP_WORD_SMART
		_label.horizontal_alignment = hz_align("left")
		_label.add_theme_font_override("font", f)
		_label.add_theme_font_size_override("font_size", text_size)
		_label.add_theme_constant_override("line_spacing", spacing)
		_label.add_theme_color_override("font_color", posed_color("text", fore_color))
		_outline(_label)
		_place_text(_label)
		_label.text = _shown()
		_show_chars()
	queue_redraw()


## The outline round the letters on the Label or TextEdit (none: the theme's, 0)
func _outline(c: Control) -> void:
	if text_outline_width > 0.0:
		c.add_theme_constant_override("outline_size", int(round(text_outline_width * 2.0)))
		c.add_theme_color_override("font_outline_color", text_outline_color)
	else:
		c.remove_theme_constant_override("outline_size")
		c.remove_theme_color_override("font_outline_color")


## The text as shown: line by line in the stack's own translation for the language in use (HZLanguages), unless it can be
## typed into (it shows and keeps its own text); the field still holds its own text
func _shown() -> String:
	if Engine.is_editor_hint() or not lock_text or text == "":
		return text
	return HZ.shown_lines(text)


## The text set goes to the Label or TextEdit once, at the end of the frame: setting a TextEdit's text takes some 10 µs,
## and a loop putting into a field thousands of times draws it once anyway
var _text_due := false


func _show_text() -> void:
	if _text_due:
		return
	_text_due = true
	_show_text_now.call_deferred()


func _show_text_now() -> void:
	if not _text_due:
		return
	_text_due = false
	if (_rich != null) != _is_rich():
		_build()
		return
	if _rich != null:
		_rich.changed()
		return
	if _label != null:
		_label.text = _shown()
	if _edit != null and _edit.text != _shown():
		_edit.text = _shown()
	_show_chars()


# ---- the typewriter (HyperZebra's Reveals)

## The clock reveals go by: the game's (still while it is paused)
func _clock() -> float:
	return HZ.game.clock if HZ.game != null else Time.get_ticks_msec() / 1000.0


## How many characters show now; -1: all
func shown_chars() -> int:
	if not _revealing:
		return _shown_fixed
	var t := _clock() - _reveal_start
	var lo := 0
	var hi := _reveal_at.size()
	while lo < hi:
		var mid := (lo + hi) >> 1
		if _reveal_at[mid] <= t:
			lo = mid + 1
		else:
			hi = mid
	return mini(_reveal_total, _reveal_from + lo)


## The text of the Aozora notation of rubyText (HyperZebra's Ruby.fromNotation): |base《reading》 gives the base, a 《 after kanji
## takes them; |《 and || are the characters themselves
static func ruby_base(notation: String) -> String:
	var out := ""
	var k := 0
	var n := notation.length()
	while k < n:
		var c := notation[k]
		if (c == "|" or c == "｜") and k + 1 < n:
			var nxt := notation[k + 1]
			if nxt == "《" or nxt == "|" or nxt == "｜":
				out += nxt
				k += 2
				continue
			k += 1
			continue
		if c == "《":
			var close := notation.find("》", k + 1)
			if close > k:
				k = close + 1
				continue
		out += c
		k += 1
	return out


## 漢字 for the notation without |: a CJK ideograph, 々 〆 ヶ ヵ 〇
static func _kanji(c: int) -> bool:
	return (c >= 0x4E00 and c <= 0x9FFF) or (c >= 0x3400 and c <= 0x4DBF) or (c >= 0xF900 and c <= 0xFAFF) \
		or c in [0x3005, 0x3006, 0x30F6, 0x30F5, 0x3007]


## The text and its readings from the notation (Ruby.fromNotation): [text, [[start, length, reading]…]]
static func from_notation(s: String) -> Array:
	var out := ""
	var found: Array = []
	var bar := -1
	var k := 0
	while k < s.length():
		var c := s[k]
		if (c == "|" or c == "｜") and k + 1 < s.length():
			if s[k + 1] in ["《", "|", "｜"]:
				out += s[k + 1]
				k += 2
				continue
			bar = out.length()
			k += 1
			continue
		if c == "《":
			var close := s.find("》", k + 1)
			if close > k:
				var reading := s.substr(k + 1, close - k - 1)
				var from := bar
				if from < 0:
					from = out.length()
					while from > 0 and _kanji(out.unicode_at(from - 1)):
						from -= 1
				if not found.is_empty():
					from = maxi(from, found.back()[0] + found.back()[1])
				if from < out.length() and reading != "":
					found.append([from, out.length() - from, reading])
				bar = -1
				k = close + 1
				continue
		if c == "\n" or c == "\r":
			bar = -1
		out += c
		k += 1
	# (a base does not go over a line break)
	return [out, found.filter(func(r: Array) -> bool:
		var base := out.substr(r[0], r[1])
		return not base.contains("\n") and not base.contains("\r"))]


## The text with its readings in the notation (Ruby.toNotation): the | left out when the base is the kanji just before 《
func ruby_text() -> String:
	var out := ""
	var at := 0
	for r in rubies:
		out += ruby_escape(text.substr(at, r[0] - at))
		var base := text.substr(r[0], r[1])
		var bare: bool = r[0] == 0 or not _kanji(text.unicode_at(r[0] - 1)) or out.ends_with("》")
		for c in base:
			bare = bare and _kanji(c.unicode_at(0))
		out += ("" if bare else "|") + base + "《" + r[2] + "》"
		at = r[0] + r[1]
	return out + ruby_escape(text.substr(at))


## The field's htmlText: its paragraphs, its readings as <ruby>base<rt>reading</rt></ruby> (Ruby.toHtml)
func html_text() -> String:
	var html := html_of_text(text)
	if rubies.is_empty():
		return html
	var out := "<p>"
	var at := 0
	for r in rubies:
		out += _html_inside(text.substr(at, r[0] - at)) + "<ruby>" + _html_inside(text.substr(r[0], r[1])) \
			+ "<rt>" + _html_inside(r[2]) + "</rt></ruby>"
		at = r[0] + r[1]
	return out + _html_inside(text.substr(at)) + "</p>"


## A text's HTML without the <p> it starts with and the </p> it ends with
static func _html_inside(t: String) -> String:
	return html_of_text(t).trim_prefix("<p>").trim_suffix("</p>")


## HTML into the field: its text, and the readings of its <ruby>s (Ruby.fromHtml; <rp> dropped)
func set_html(html: String) -> void:
	html = RegEx.create_from_string("(?is)<\\s*rp\\b[^>]*>.*?<\\s*/\\s*rp\\s*>").sub(html, "", true)
	var each := RegEx.create_from_string("(?is)<\\s*ruby\\b[^>]*>(.*?)<\\s*/\\s*ruby\\s*>")
	var rt := RegEx.create_from_string("(?is)<\\s*rt\\b[^>]*>(.*?)(?:<\\s*/\\s*rt\\s*>|$)")
	var out := ""
	var found: Array = []
	var at := 0
	for m in each.search_all(html):
		# (the mark keeps the line ends before a ruby: text_of_html drops those at the end)
		out += text_of_html(html.substr(at, m.get_start() - at) + "\u0001").trim_suffix("\u0001")
		var reading := ""
		for t in rt.search_all(m.get_string(1)):
			reading += text_of_html(t.get_string(1))
		var base := text_of_html(rt.sub(m.get_string(1), "", true))
		if base != "" and reading != "" and not base.contains("\n"):
			found.append([out.length(), base.length(), reading])
		out += base
		at = m.get_end()
	out += text_of_html(html.substr(at))
	set_all(out, [], found)


## OpenXTalk's htmlText of a text (TUtil.htmlOfText): a <p> paragraph a line, < > & and the characters past ~ as entities
static func html_of_text(t: String) -> String:
	if t == "":
		return ""
	var out := PackedStringArray()
	for line in t.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		out.append("<p>")
		for c in line:
			var u := c.unicode_at(0)
			if c == "<":
				out.append("&lt;")
			elif c == ">":
				out.append("&gt;")
			elif c == "&":
				out.append("&amp;")
			elif u > 126:
				out.append("&#%d;" % u)
			else:
				out.append(c)
		out.append("</p>")
	return "".join(out)


static var _html_res: Array = []

## The plain text of HTML (TUtil.textOfHtml): tags dropped, </p> and <br> as line ends, entities read, no line end at the end
static func text_of_html(html: String) -> String:
	if _html_res.is_empty():
		for p in ["(?is)<\\s*(script|style)[^>]*>.*?<\\s*/\\s*\\1\\s*>", "(?i)<\\s*br\\s*/?\\s*>",
				"(?i)<\\s*/\\s*(p|div|li|h[1-6]|tr)\\s*>", "(?s)<[^>]*>", "&#(\\d+);"]:
			_html_res.append(RegEx.create_from_string(p))
	var t: String = _html_res[0].sub(html, "", true)
	t = _html_res[1].sub(t, "\n", true)
	t = _html_res[2].sub(t, "\n", true)
	t = _html_res[3].sub(t, "", true)
	t = t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&amp;", "&")
	var parts := PackedStringArray()
	var at := 0
	for r in _html_res[4].search_all(t):
		parts.append(t.substr(at, r.get_start() - at))
		parts.append(char(r.get_string(1).to_int()))
		at = r.get_end()
	parts.append(t.substr(at))
	t = "".join(parts)
	while t.ends_with("\n"):
		t = t.substr(0, t.length() - 1)
	return t


## A text with no rubies in the notation (its 《 | ｜ written after a |)
static func ruby_escape(text: String) -> String:
	var out := ""
	for c in text:
		if c == "《" or c == "|" or c == "｜":
			out += "|"
		out += c
	return out


func revealing() -> bool:
	return _revealing and shown_chars() < _reveal_total


## reveal field … [at speed chars per second] [from k]: speed 0 or less is the field's revealSpeed
func reveal(speed: float, from: int) -> void:
	var n := text.length()
	from = clampi(from, 0, n)
	if not (speed > 0):
		speed = reveal_speed if reveal_speed > 0 else 30.0
	_reveal_at = _out_times(speed, from)
	var t := _reveal_at[-1]
	_reveal_at.resize(n - from)
	_reveal_from = from
	_reveal_total = n
	_reveal_start = _clock()
	_reveal_last = -1
	_revealing = true
	if n == from:
		# (all out now: the next look sends revealDone)
		_reveal_start -= t + 1.0
	set_process(true)
	_show_chars()


## When each character from a place on comes out, and when all have: seconds after the start
func _out_times(speed: float, from: int) -> PackedFloat64Array:
	var pauses := pauses_of(reveal_pause)
	var out := PackedFloat64Array()
	var t := 0.0
	for i in range(from, text.length()):
		out.append(t)
		t += 1.0 / speed
		var k := pause_key(text[i])
		if pauses.has(k):
			t += pauses[k]
	out.append(t)
	return out


## How long its text takes to come out at its own revealSpeed (a dialogue's line shown at once: HZDialogue)
func reveal_time() -> float:
	return _out_times(reveal_speed if reveal_speed > 0 else 30.0, 0)[-1]


## set the shownChars to n (-1: all; a reveal going on ends, and revealDone goes)
func set_shown_chars(n: int) -> void:
	var was := _revealing
	_revealing = false
	set_process(false)
	if n < 0:
		_shown_fixed = -1
		if was:
			_done()
	else:
		_shown_fixed = mini(n, text.length())
	_show_chars()


## Another card is shown: a reveal of this field ends where it is (all shown)
func end_reveal() -> void:
	if _revealing:
		_revealing = false
		_shown_fixed = -1
		set_process(false)
		_show_chars()


func _process(_delta: float) -> void:
	if not _revealing or Engine.is_editor_hint():
		set_process(false)
		return
	var n := shown_chars()
	if n != _reveal_last:
		if _reveal_last >= 0 and n > _reveal_last:
			_sound(_reveal_last, n)
		_reveal_last = n
		_show_chars()
	if n >= _reveal_total:
		_revealing = false
		_shown_fixed = -1
		set_process(false)
		_show_chars()
		_done()


func _done() -> void:
	HZ.post(self, &"revealDone")


## revealSound for characters [a, b) that came out: once for those with ink, at most once a 20th of a second
func _sound(a: int, b: int) -> void:
	if reveal_sound == "":
		return
	var now := Time.get_ticks_msec() / 1000.0
	if now - _reveal_sound_at < 0.05:
		return
	for i in range(a, mini(b, text.length())):
		var c := text[i]
		if c.strip_edges() != "" and c != "　" and not _quiet(c):
			_reveal_sound_at = now
			HZ.play_sound(reveal_sound)
			return


## Punctuation, quotes and brackets: no sound (Java's punctuation types)
static func _quiet(c: String) -> bool:
	return c in ["、", "。", "，", "．", ",", ".", "!", "?", "！", "？", "…", "「", "」", "『", "』", "（", "）", "(", ")", "-", "‐",
		"—", "―", "\"", "'", "“", "”", "‘", "’", ":", ";", "：", "；", "・", "[", "]", "【", "】", "〈", "〉", "《", "》", "〔", "〕", "&", "*", "/", "#", "%", "@", "\\"]


## Draws the characters shown (the lines laid out with all the text: they do not move as they fill)
func _show_chars() -> void:
	if _rich != null:
		_rich.queue_redraw()
		return
	if _label == null:
		return
	if _text_due:
		# (the Label has the text before: it gets the text first, then its characters)
		_show_text_now()
		return
	var n := shown_chars()
	if n >= 0 and _label.text != text and text.length() > 0:
		# (a translation shown: as far through it as through the field's own text)
		n = int(n * _label.text.length() / text.length()) if n < text.length() else -1
	_label.visible_characters_behavior = TextServer.VC_CHARS_AFTER_SHAPING
	_label.visible_characters = n


## revealPause "、=0.1,。=0.3,…": the wait after each character; a line break waits as 。 does
static func pauses_of(spec: String) -> Dictionary:
	var out := {}
	for part in spec.replace("\n", ",").split(","):
		var eq := part.rfind("=")
		if eq < 1:
			continue
		var key := part.substr(0, eq).strip_edges()
		var v := part.substr(eq + 1).strip_edges()
		if key == "" or not v.is_valid_float():
			continue
		out[pause_key(key[0])] = maxf(0.0, v.to_float())
	if not out.has("\n") and out.has("。"):
		out["\n"] = out["。"]
	return out


## A character's half- or full-width twin as revealPause names it: ！ is !, ． and . are 。, ， and , are 、
static func pause_key(c: String) -> String:
	match c:
		"！":
			return "!"
		"？":
			return "?"
		".", "．", "｡":
			return "。"
		",", "，", "､":
			return "、"
		"\r":
			return "\n"
	return c


## Whether a revealPause is one it takes: lines or commas of character=seconds (empty: no waits)
static func valid_pauses(spec: String) -> bool:
	if spec.strip_edges() == "":
		return true
	for part in spec.replace("\n", ",").split(","):
		if part.strip_edges() == "":
			continue
		var eq := part.rfind("=")
		if eq < 1:
			return false
		var v := part.substr(eq + 1).strip_edges()
		if not v.is_valid_float() or v.to_float() < 0:
			return false
	return true


func _typed() -> void:
	text = _edit.text
	# (what the player types is kept as the stack's change: HZChanges)
	if HZ.changes != null:
		HZ.changes.dirty = true


## A locked scrolling field still gets its clicks (the TextEdit only scrolls it)
func _edit_input(event: InputEvent) -> void:
	if lock_text and event is InputEventMouseButton:
		HZ.mouse_event(self, event)


func _notification(what: int) -> void:
	# (HZPart's _notification runs too: Godot calls it for each script of the object)
	if what == NOTIFICATION_TRANSLATION_CHANGED and is_inside_tree() and not Engine.is_editor_hint():
		_show_text()
	if what == NOTIFICATION_RESIZED and is_inside_tree():
		for c in [_label, _edit]:
			if c != null:
				_place_text(c)
		if _rich != null:
			_rich.size = size
			_rich.changed()


func _draw() -> void:
	HZDraw.field(self)
