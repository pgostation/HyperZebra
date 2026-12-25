@tool
class_name HZDraw
extends RefCounted
## How the parts look: HyperCard's button and field styles and HyperZebra's shapes, drawn with the host's fonts (as
## HyperZebra draws them: no bitmap fonts). Works in the editor too (no autoload needed).

static var _fonts: Dictionary = {}
## The materials of the blending modes (blend_material)
static var _blends: Dictionary = {}

## Classic Mac fonts and what to use for them where they are missing
const FALLBACKS := {
	"osaka": ["Osaka", "Hiragino Sans", "Hiragino Kaku Gothic ProN", "Yu Gothic", "Meiryo", "Noto Sans CJK JP"],
	"chicago": ["Chicago", "Charcoal", "Helvetica Neue", "Arial"],
	"charcoal": ["Charcoal", "Chicago", "Helvetica Neue", "Arial"],
	"geneva": ["Geneva", "Helvetica Neue", "Helvetica", "Arial"],
	"helvetica": ["Helvetica", "Helvetica Neue", "Arial"],
	"monaco": ["Monaco", "Menlo", "Consolas", "DejaVu Sans Mono"],
	"courier": ["Courier", "Courier New", "Menlo"],
	"times": ["Times", "Times New Roman", "DejaVu Serif"],
	"new york": ["New York", "Times", "Times New Roman"],
	"palatino": ["Palatino", "Book Antiqua", "Times New Roman"],
	# (Java's logical fonts, as stacks made in HyperZebra name them: Menlo and Times are what Java draws them with on the Mac)
	"monospaced": ["Menlo", "Monaco", "Consolas", "DejaVu Sans Mono", "monospace"],
	"dialoginput": ["Menlo", "Monaco", "Consolas", "DejaVu Sans Mono", "monospace"],
	"serif": ["Times", "Times New Roman", "DejaVu Serif", "serif"],
}
const DEFAULT_FONTS := ["Helvetica Neue", "Helvetica", "Arial", "Hiragino Sans", "Yu Gothic", "Noto Sans CJK JP", "sans-serif"]
## Where Japanese letters come from when the font has none, in the font's weight (Godot's own fallback is always the regular
## face: Java takes the bold one for a bold font)
const CJK_FONTS := ["Hiragino Sans", "Hiragino Kaku Gothic ProN", "Yu Gothic", "Meiryo", "Noto Sans CJK JP"]
## Fonts Java (HyperZebra on the Mac) finds no bold face in when they are named: their bold is drawn with the plain face
## (Hiragino Sans: its faces are W0 to W9; Java's bold of it is W3, while Hiragino Kaku Gothic ProN's is W6)
const NO_BOLD_FACE := ["hiragino sans"]


## A font by its name and style (bold, italic…), from the system
## A sprite's or a shape's blendingMode as a material (HyperZebra's BlendModes.mix: what is under it and its colour mixed by
## its alpha): add (its colour times its alpha added) and multiply (its colour, white where it is see-through, times what is
## under it); null for copy and the modes drawn as they are (screen, darken, lighten, difference: GodotExport notes them)
static func blend_material(mode: String) -> Material:
	var m := mode.strip_edges().to_lower()
	if m != "add" and m != "multiply":
		return null
	if _blends.has(m):
		return _blends[m]
	var mat: Material
	if m == "add":
		var c := CanvasItemMaterial.new()
		c.blend_mode = CanvasItemMaterial.BLEND_MODE_ADD
		mat = c
	else:
		var sh := Shader.new()
		sh.code = "shader_type canvas_item;\nrender_mode blend_mul;\nvoid fragment() {\n\tCOLOR = vec4(mix(vec3(1.0), COLOR.rgb, COLOR.a), 1.0);\n}\n"
		var s := ShaderMaterial.new()
		s.shader = sh
		mat = s
	_blends[m] = mat
	return mat


## The material of a sprite whose key colours are taken out of its picture (OSprite.keyColors, ChromaKey.kept): spec is
## "blend|tolerance|feather|r,g,b;r,g,b…" (blend: "", add or multiply, as blend_material)
static func key_material(spec: String) -> Material:
	if _blends.has("key:" + spec):
		return _blends["key:" + spec]
	var it := spec.split("|")
	var blend: String = it[0]
	var keys := PackedVector3Array()
	for one in it[3].split(";", false):
		var c := one.split(",")
		if c.size() == 3:
			keys.append(Vector3(c[0].to_float(), c[1].to_float(), c[2].to_float()) / 255.0)
	while keys.size() < 8:
		keys.append(Vector3(-10, -10, -10))
	var sh := Shader.new()
	var mode := "blend_add" if blend == "add" else "blend_mul" if blend == "multiply" else "blend_mix"
	var out := "\tCOLOR = vec4(mix(vec3(1.0), COLOR.rgb, COLOR.a), 1.0);\n" if blend == "multiply" else ""
	sh.code = "shader_type canvas_item;\nrender_mode " + mode + ";\nuniform vec3 keys[8];\nuniform float tolerance;\nuniform float feather;\n" \
		+ "void fragment() {\n\tvec3 t = texture(TEXTURE, UV).rgb;\n\tfloat k = 1.0;\n\tfor (int i = 0; i < 8; i++) {\n" \
		+ "\t\tvec3 d = (t - keys[i]) * 255.0;\n\t\tfloat dist = sqrt(dot(d, d) / 3.0);\n" \
		+ "\t\tk = min(k, dist <= tolerance ? 0.0 : feather <= 0.0 ? 1.0 : min(1.0, (dist - tolerance) / feather));\n\t}\n" \
		+ "\tCOLOR.a *= k;\n" + out + "}\n"
	var m := ShaderMaterial.new()
	m.shader = sh
	m.set_shader_parameter("keys", keys)
	m.set_shader_parameter("tolerance", it[1].to_float())
	m.set_shader_parameter("feather", it[2].to_float())
	_blends["key:" + spec] = m
	return m


static func font(name: String, style: String) -> Font:
	var key := name.to_lower() + "|" + style.to_lower()
	if _fonts.has(key):
		return _fonts[key]
	var f := SystemFont.new()
	var names: Array = FALLBACKS.get(name.to_lower(), [name] if name != "" else [])
	var all := PackedStringArray()
	for n in names:
		all.append(n)
	for n in DEFAULT_FONTS:
		all.append(n)
	f.font_names = all
	var s := style.to_lower()
	var bold := s.contains("bold") and not NO_BOLD_FACE.has(name.to_lower())
	if bold:
		f.font_weight = 700
	if s.contains("italic"):
		f.font_italic = true
	if s.contains("condense"):
		f.font_stretch = 75
	elif s.contains("extend"):
		f.font_stretch = 125
	f.antialiasing = TextServer.FONT_ANTIALIASING_GRAY
	var out: Font = f
	if bold or s.contains("italic"):
		out = _face(f, bold, s.contains("italic"))
	var cjk := SystemFont.new()
	cjk.font_names = PackedStringArray(CJK_FONTS)
	cjk.font_weight = f.font_weight
	cjk.antialiasing = TextServer.FONT_ANTIALIASING_GRAY
	out.fallbacks = [cjk]
	if s.contains("italic"):
		out.get_string_size("A")  # (the face is found when it is first used: then its style is known)
		if (out.get_font_style() & TextServer.FONT_ITALIC) == 0:
			# (a font with no italic face is slanted, as Java draws it: the slant as Godot's FontVariation takes it)
			var v := FontVariation.new()
			v.base_font = out
			v.variation_transform = Transform2D(Vector2(1, 0.2), Vector2(0, 1), Vector2.ZERO)
			out = v
	_fonts[key] = out
	return out


## The face of the style asked. Godot's SystemFont takes a font collection's (.ttc) first face whatever the weight asked
## (Helvetica Neue's Regular for bold): then the face from the same file whose style is the one asked; f when none is better.
static func _face(f: SystemFont, bold: bool, italic: bool) -> Font:
	f.get_string_size("A")
	var st := f.get_font_style()
	if ((st & TextServer.FONT_BOLD) != 0) == bold and (((st & TextServer.FONT_ITALIC) != 0) == italic):
		return f
	var path := OS.get_system_font_path(f.get_font_name(), f.font_weight, f.font_stretch, f.font_italic)
	if path == "" or not FileAccess.file_exists(path):
		return f
	var data := FileAccess.get_file_as_bytes(path)
	if data.is_empty():
		return f
	var all := FontFile.new()
	all.data = data
	var want := ("Bold Italic" if italic else "Bold") if bold else ("Italic" if italic else "Regular")
	var best: FontFile = null
	var best_score := -1
	for i in all.get_face_count():
		var g := FontFile.new()
		g.set_face_index(0, i)
		g.data = data
		var gs := g.get_font_style()
		var score := 0
		if g.get_font_style_name() == want:
			score += 8
		if ((gs & TextServer.FONT_BOLD) != 0) == bold:
			score += 4
		if ((gs & TextServer.FONT_ITALIC) != 0) == italic:
			score += 2
		if not g.get_font_style_name().to_lower().contains("condensed"):
			score += 1
		if score > best_score:
			best_score = score
			best = g
	if best == null or best_score < 6:
		return f
	best.antialiasing = f.antialiasing
	return best


## A font's ascent and descent at a size, whole pixels, as HyperZebra lays a field's lines out (CardRenderer.metrics): its own
## face's, where Godot's get_ascent and get_height take the tallest of the fonts it falls back to (17 for Helvetica 14, not 15)
static var _metrics := {}
## HyperCard's own, of its bitmap fonts: name → size → ascent, descent and leading (OField.CLASSIC_METRICS)
const CLASSIC_METRICS := {
	"geneva": {9: Vector2(10, 2), 10: Vector2(10, 3), 12: Vector2(12, 4), 14: Vector2(14, 5), 18: Vector2(18, 5), 20: Vector2(20, 4), 24: Vector2(22, 7)},
	"chicago": {12: Vector2(12, 4)},
	"monaco": {9: Vector2(9, 2)},
	"helvetica": {9: Vector2(8, 3), 10: Vector2(9, 3), 12: Vector2(10, 4), 14: Vector2(11, 4), 18: Vector2(14, 4), 24: Vector2(20, 5)},
	"osaka": {9: Vector2(10, 2), 10: Vector2(11, 3), 12: Vector2(12, 4), 14: Vector2(14, 5)},
}


static func metrics(name: String, f: Font, size: int) -> Vector2:
	var classic: Dictionary = CLASSIC_METRICS.get("geneva" if name == "" else name.to_lower(), {})
	if classic.has(size):
		return classic[size]
	if name.to_lower() == "osaka":
		return Vector2(size, maxi(2, size / 4))
	var key := [f, size]
	if not _metrics.has(key):
		f.get_string_size("A", HORIZONTAL_ALIGNMENT_LEFT, -1, size)  # (a SystemFont finds its face when it is first used)
		var rids := f.get_rids()
		var ts := TextServerManager.get_primary_interface()
		_metrics[key] = Vector2(ceilf(f.get_ascent(size)), ceilf(f.get_descent(size))) if rids.is_empty() \
			else Vector2(ceilf(ts.font_get_ascent(rids[0], size)), ceilf(ts.font_get_descent(rids[0], size)))
	return _metrics[key]


static func _baseline(f: Font, size: int, top: float, height: float) -> float:
	return top + (height - f.get_height(size)) / 2.0 + f.get_ascent(size)


## The button's name, in its rectangle (r), as its alignment says
static func _name(b: HZButton, r: Rect2, color: Color) -> void:
	var st := b.text_style.to_lower()
	var outline := st.contains("outline")
	var shadow := st.contains("shadow")
	# (outline and shadow: the face without bold, a bold one smeared 1 px to the right, CardRenderer.setRunFont and smears)
	var smear := (outline or shadow) and st.contains("bold")
	var f := font(b.text_font, ",".join(Array(st.split(",")).filter(func(w): return w.strip_edges() != "bold"))) if smear else b.hz_font()
	var y := _baseline(f, b.text_size, r.position.y, r.size.y)
	# (the name in the stack's own translation for the language in use, HZLanguages: the scripts still find it by its own)
	var label := b.caption() if Engine.is_editor_hint() else HZ.shown_name(b.caption())
	var at := Vector2(r.position.x, y)
	var align := b.hz_align("center")
	if outline or shadow:
		# HyperCard's drawn styles (CardRenderer.styledText): the letters' rim in the colour all round (shadow: and below and to
		# the right), white inside
		var around := [Vector2(-1, 0), Vector2(0, -1), Vector2(0, 1), Vector2(1, 0), Vector2(1, 1), Vector2(2, 1), Vector2(1, 2)] \
			if shadow else [Vector2(-1, 0), Vector2(0, -1), Vector2(1, 0), Vector2(0, 1)]
		for k in (2 if smear else 1):
			for d in around:
				b.draw_string(f, at + d + Vector2(k, 0), label, align, r.size.x, b.text_size, color)
		for k in (2 if smear else 1):
			b.draw_string(f, at + Vector2(k, 0), label, align, r.size.x, b.text_size, Color.WHITE)
	else:
		b.draw_string(f, at, label, align, r.size.x, b.text_size, color)
	if b.text_style.to_lower().contains("underline"):
		var w := f.get_string_size(label, HORIZONTAL_ALIGNMENT_LEFT, -1, b.text_size).x
		var x := r.position.x
		match b.hz_align("center"):
			HORIZONTAL_ALIGNMENT_CENTER:
				x += (r.size.x - w) / 2.0
			HORIZONTAL_ALIGNMENT_RIGHT:
				x += r.size.x - w
		b.draw_line(Vector2(x, y + 2), Vector2(x + w, y + 2), color, 1.0)


static func button(b: HZButton) -> void:
	var r := Rect2(Vector2.ZERO, b.size)
	var style := b.style_name()
	var fore := b.fore_color
	var back := b.back_color
	var text_color := fore if b.enabled else Color(0.55, 0.55, 0.55)
	var inverted := b.hilite and style != "checkbox" and style != "radio"
	var radius := minf(10.0, minf(r.size.x, r.size.y) / 2.0)
	match style:
		"opaque":
			b.draw_rect(r, fore if inverted else back)
		"rectangle":
			b.draw_rect(r, fore if inverted else back)
			b.draw_rect(r.grow(-0.5), fore, false, 1.0)
		"shadow":
			var body := Rect2(r.position, r.size - Vector2(2, 2))
			b.draw_rect(Rect2(body.position + Vector2(2, 2), body.size), fore)
			b.draw_rect(body, fore if inverted else back)
			b.draw_rect(body.grow(-0.5), fore, false, 1.0)
		"roundrect", "round rect":
			var body := Rect2(r.position, r.size - Vector2(1, 2))
			_round(b, Rect2(body.position + Vector2(1, 2), body.size), fore, true, radius)
			_round(b, body, fore if inverted else back, true, radius)
			_round(b, body, fore, false, radius)
		"standard", "default":
			var body := r.grow(-3.0) if style == "default" else r
			_round(b, body, fore if inverted else back, true, radius)
			_round(b, body, fore, false, radius)
			if style == "default":
				_round(b, r.grow(-1.0), fore, false, radius + 2.0, 2.5)
		"popup":
			b.draw_rect(r, back)
			b.draw_rect(Rect2(r.position, r.size - Vector2(1, 1)).grow(-0.5), fore, false, 1.0)
			b.draw_line(Vector2(r.position.x + 1, r.end.y - 0.5), Vector2(r.end.x, r.end.y - 0.5), fore, 1.0)
			var cx := r.end.x - 12.0
			var cy := r.get_center().y
			b.draw_colored_polygon(PackedVector2Array([Vector2(cx - 5, cy - 2), Vector2(cx + 5, cy - 2), Vector2(cx, cy + 3)]), fore)
		"checkbox":
			var box := Rect2(Vector2(3, r.get_center().y - 6), Vector2(12, 12))
			b.draw_rect(box, back)
			b.draw_rect(box.grow(-0.5), fore, false, 1.0)
			if b.hilite:
				b.draw_line(box.position, box.end, fore, 1.2)
				b.draw_line(Vector2(box.end.x, box.position.y), Vector2(box.position.x, box.end.y), fore, 1.2)
			if b.show_name:
				_name(b, Rect2(Vector2(20, 0), Vector2(maxf(0, r.size.x - 20), r.size.y)), text_color if b.text_align != "" else text_color)
			return
		"radio":
			var c := Vector2(9, r.get_center().y)
			b.draw_circle(c, 6.0, back)
			b.draw_arc(c, 5.5, 0, TAU, 24, fore, 1.0, true)
			if b.hilite:
				b.draw_circle(c, 3.0, fore)
			if b.show_name:
				_name(b, Rect2(Vector2(20, 0), Vector2(maxf(0, r.size.x - 20), r.size.y)), text_color)
			return
		_:
			# transparent, oval: no frame (the highlight still shows)
			if inverted:
				if style == "oval":
					b.draw_set_transform(r.get_center(), 0, Vector2(r.size.x / maxf(1, r.size.y), 1))
					b.draw_circle(Vector2.ZERO, r.size.y / 2.0, fore)
					b.draw_set_transform(Vector2.ZERO)
				else:
					b.draw_rect(r, fore)
	var name_color := back if inverted else text_color
	var name_rect := r
	var shown_icon := b.shown_icon()
	if shown_icon != null:
		var tex := shown_icon
		var ts := tex.get_size()
		var top := 2.0 if b.show_name and b.hz_name != "" else (r.size.y - ts.y) / 2.0
		var pos := Vector2((r.size.x - ts.x) / 2.0, top)
		b.draw_texture(tex, pos, Color(1, 1, 1) if not inverted else Color(1, 1, 1, 0.6))
		name_rect = Rect2(Vector2(0, pos.y + ts.y), Vector2(r.size.x, maxf(0.0, r.size.y - pos.y - ts.y)))
		if name_rect.size.y < b.text_size + 2:
			name_rect = Rect2(Vector2(0, r.size.y - b.text_size - 4), Vector2(r.size.x, b.text_size + 4))
	if b.show_name and b.hz_name != "":
		_name(b, name_rect.grow_individual(-4, 0, -4, 0), name_color)
	if b.cool_until >= 0 and not Engine.is_editor_hint():
		_cool_shade(b, r, style == "oval")


## The shadow over a button waiting after a press (Cooldowns.shade): half dark where it has not cleared yet, from twelve
## o'clock clockwise round to where the wait has come, inside the oval of an oval button
static func _cool_shade(b: HZButton, r: Rect2, oval: bool) -> void:
	var f := b.cool_fraction(HZ.game.clock)
	if f <= 0.0:
		return
	var c := r.get_center()
	var h := r.size / 2.0
	var from := (1.0 - f) * TAU
	var shade := Color(0, 0, 0, float(0x90) / 255.0)
	if from < 0.001 and not oval:
		b.draw_rect(r, shade)
		return
	# (the angles: every 3 degrees, and the rect's corners, clockwise from up)
	var angles: Array = []
	var a := from
	while a < TAU:
		angles.append(a)
		a += deg_to_rad(3.0)
	angles.append(TAU)
	if not oval:
		for k in [atan2(h.x, -h.y), atan2(h.x, h.y), atan2(-h.x, h.y) + TAU, atan2(-h.x, -h.y) + TAU]:
			if k > from and k < TAU:
				angles.append(k)
		angles.sort()
	var pts := PackedVector2Array([c]) if from >= 0.001 else PackedVector2Array()
	if from < 0.001:
		angles.pop_back()
	for t in angles:
		var d := Vector2(sin(t), -cos(t))
		var s: float
		if oval:
			s = 1.0 / sqrt((d.x / maxf(h.x, 0.001)) ** 2 + (d.y / maxf(h.y, 0.001)) ** 2)
		else:
			s = minf(h.x / absf(d.x) if absf(d.x) > 1e-6 else INF, h.y / absf(d.y) if absf(d.y) > 1e-6 else INF)
		pts.append(c + d * s)
	if pts.size() >= 3:
		b.draw_colored_polygon(pts, shade)


static func _round(c: CanvasItem, r: Rect2, color: Color, filled: bool, radius: float, width: float = 1.0) -> void:
	var sb := StyleBoxFlat.new()
	sb.set_corner_radius_all(int(radius))
	sb.anti_aliasing = true
	if filled:
		sb.bg_color = color
	else:
		sb.draw_center = false
		sb.border_color = color
		sb.set_border_width_all(int(ceil(width)))
	c.draw_style_box(sb, r)


static func field(f: HZField) -> void:
	var r := Rect2(Vector2.ZERO, f.size)
	var style := f.style_name()
	var fore := f.fore_color
	match style:
		"opaque":
			f.draw_rect(r, f.back_color)
		"rectangle", "scrolling":
			f.draw_rect(r, f.back_color)
			f.draw_rect(r.grow(-0.5), fore, false, 1.0)
		"shadow":
			var body := Rect2(r.position, r.size - Vector2(2, 2))
			f.draw_rect(Rect2(body.position + Vector2(2, 2), body.size), fore)
			f.draw_rect(body, f.back_color)
			f.draw_rect(body.grow(-0.5), fore, false, 1.0)
	if f.show_lines and f.fixed_line_height and style != "scrolling":
		# (light lines one pixel below each fixed line's baseline, across the field: CardRenderer.field)
		var h := f.line_height()
		var y := (5 if f.wide_margins else 1) + h - h / 4 + 1
		while y < r.size.y - (3 if style == "shadow" else 1):
			f.draw_rect(Rect2(1, y, r.size.x - (4 if style == "shadow" else 2), 1), f.back_color.lerp(fore, 0.25))
			y += h


## A path of HyperZebra's (M x,y L x,y Q … C … Z) as lists of points (one list a figure)
static func path_points(d: String) -> Array:
	var figures: Array = []
	var pts := PackedVector2Array()
	var cmd := "M"
	var cur := Vector2.ZERO
	var start := Vector2.ZERO
	var tokens := PackedStringArray()
	var word := ""
	for ch in d:
		if ch in "MLCQZHVmlcqzhv":
			if word != "":
				tokens.append(word)
				word = ""
			tokens.append(ch)
		elif ch == " " or ch == "," or ch == "\n" or ch == "\t":
			if word != "":
				tokens.append(word)
				word = ""
		elif ch == "-" and word != "" and not word.ends_with("e"):
			tokens.append(word)
			word = ch
		else:
			word += ch
	if word != "":
		tokens.append(word)
	var i := 0
	var nums := []
	while i < tokens.size():
		var t := tokens[i]
		if t.length() == 1 and t in "MLCQZHVmlcqzhv":
			cmd = t
			i += 1
			if cmd == "Z" or cmd == "z":
				if pts.size() > 0:
					pts.append(start)
					figures.append(pts)
					pts = PackedVector2Array()
				cur = start
			continue
		nums.clear()
		var need := 2
		match cmd.to_upper():
			"C":
				need = 6
			"Q":
				need = 4
			"H", "V":
				need = 1
		while nums.size() < need and i < tokens.size() and not (tokens[i].length() == 1 and tokens[i] in "MLCQZHVmlcqzhv"):
			nums.append(tokens[i].to_float())
			i += 1
		if nums.size() < need:
			break
		var rel := cmd == cmd.to_lower()
		var o := cur if rel else Vector2.ZERO
		match cmd.to_upper():
			"M":
				if pts.size() > 1:
					figures.append(pts)
				pts = PackedVector2Array()
				cur = o + Vector2(nums[0], nums[1])
				start = cur
				pts.append(cur)
				cmd = "l" if rel else "L"
			"L":
				cur = o + Vector2(nums[0], nums[1])
				pts.append(cur)
			"H":
				cur = Vector2((cur.x if rel else 0.0) + nums[0], cur.y)
				pts.append(cur)
			"V":
				cur = Vector2(cur.x, (cur.y if rel else 0.0) + nums[0])
				pts.append(cur)
			"Q":
				var c1 := o + Vector2(nums[0], nums[1])
				var e := o + Vector2(nums[2], nums[3])
				for k in range(1, 13):
					var s := k / 12.0
					pts.append(cur.lerp(c1, s).lerp(c1.lerp(e, s), s))
				cur = e
			"C":
				var c1 := o + Vector2(nums[0], nums[1])
				var c2 := o + Vector2(nums[2], nums[3])
				var e := o + Vector2(nums[4], nums[5])
				for k in range(1, 17):
					var s := k / 16.0
					var a := cur.lerp(c1, s)
					var bb := c1.lerp(c2, s)
					var c := c2.lerp(e, s)
					pts.append(a.lerp(bb, s).lerp(bb.lerp(c, s), s))
				cur = e
	if pts.size() > 1:
		figures.append(pts)
	return figures
