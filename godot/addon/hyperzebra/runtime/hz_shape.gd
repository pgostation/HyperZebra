@tool
class_name HZShape
extends HZPart
## A shape of HyperZebra (rectangle, ellipse, line, regularPolygon, polygon, freehand, bezier, motionPath, text), drawn as
## HyperZebra's OShape.renderOpaque draws it: its shadows (each the shape, widened by its spread, filled in its colour, moved
## by its offset and blurred), its outlines (the last first, each a stroke twice its width with round ends and joins), its
## fill (a colour, or a linear or radial gradient from gradient_from to gradient_to, fractions of the rectangle), its stroke.
## A text shape's letters fill its rectangle (OShape.geometry: the ink of the text at its size, stretched to the rectangle).
## Opacity and rotation on the whole. The shadows are CanvasGroups behind the shape (their shader blurs), a gradient is drawn
## clipped to the fill (clip_children) and the stroke over it: internal children, made when the shape needs them.
## A scene3D window (kind scene3d, 3D-BASIC-SPEC-ja.md §4.1.1) draws no shape: its own small 3D world (the "World3D" child
## the export writes, HZWorld3D) is moved into a viewport of its own (its own Godot World3D, never drawn itself), and a view
## of it (HZView3D.for_window) fills the rect.

@export var kind: String = "line":
	set(value):
		kind = value
		_changed()
@export var fill: Color = Color(1, 1, 1, 0):
	set(value):
		fill = value
		_changed()
@export var stroke: Color = Color.BLACK:
	set(value):
		stroke = value
		_changed()
@export var stroke_width: float = 1.0:
	set(value):
		stroke_width = value
		_changed()
@export var shape_opacity: float = 1.0:
	set(value):
		shape_opacity = value
		modulate.a = value
## HyperZebra's blendingMode ("" copy; add and multiply drawn so, the others as copy: HZDraw.blend_material)
@export var blending_mode: String = "":
	set(value):
		blending_mode = value
		material = HZDraw.blend_material(value)
## HyperZebra's rotation (degrees, round the shape's centre)
@export var rotation_degrees_hz: float = 0.0:
	set(value):
		rotation_degrees_hz = value
		_turn()
		_changed()
## A motion path's guide (pathGuide): not drawn, takes no clicks (the path a timeline moves a part along)
@export var path_guide: bool = false:
	set(value):
		path_guide = value
		mouse_filter = Control.MOUSE_FILTER_IGNORE if value else Control.MOUSE_FILTER_STOP
		_changed()
## The path (M x,y L x,y C … Z) of a polygon, freehand, bezier or line with points
@export var path: String = "":
	set(value):
		path = value
		_changed()
## A floor: with one on the card sprites walk (walk2D) inside the walkable shapes only (PATHFINDING-2D-SPEC-ja.md §3.2)
@export var walkable: bool = false
@export var sides: int = 5:
	set(value):
		sides = value
		_changed()
## The corner radius of a rectangle
@export var radius: float = 0.0:
	set(value):
		radius = value
		_changed()
@export var shape_text: String = "":
	set(value):
		shape_text = value
		_changed()
## A gradient fill in place of the fill colour (gradientStart … gradientEnd)
@export var gradient: bool = false:
	set(value):
		gradient = value
		_changed()
@export var gradient_start: Color = Color.WHITE:
	set(value):
		gradient_start = value
		_changed()
@export var gradient_end: Color = Color.BLACK:
	set(value):
		gradient_end = value
		_changed()
## Round gradient_from, out to gradient_to (else along the line from one to the other)
@export var gradient_radial: bool = false:
	set(value):
		gradient_radial = value
		_changed()
@export var gradient_from: Vector2 = Vector2.ZERO:
	set(value):
		gradient_from = value
		_changed()
@export var gradient_to: Vector2 = Vector2(1, 0):
	set(value):
		gradient_to = value
		_changed()
## The outlines: how far each reaches past the shape's edge (pixels), and its colour; the first is drawn on top
@export var outline_widths: PackedFloat32Array = PackedFloat32Array():
	set(value):
		outline_widths = value
		_changed()
@export var outline_colors: PackedColorArray = PackedColorArray():
	set(value):
		outline_colors = value
		_changed()
## The shadows: dx, dy, blur, spread for each (pixels), and their colours
@export var shadows: PackedFloat32Array = PackedFloat32Array():
	set(value):
		shadows = value
		_changed()
@export var shadow_colors: PackedColorArray = PackedColorArray():
	set(value):
		shadow_colors = value
		_changed()

## The blur of a shadow (HyperZebra: a Gaussian of sigma blur, cut at twice that) over the CanvasGroup's picture of it
const SHADOW_SHADER := """shader_type canvas_item;
render_mode unshaded;
uniform sampler2D group : hint_screen_texture, repeat_disable, filter_linear;
uniform float sigma = 0.0;
uniform vec4 tint : source_color = vec4(0.0, 0.0, 0.0, 0.5);
void fragment() {
	float a = 0.0;
	if (sigma < 0.05) {
		a = texture(group, SCREEN_UV).a;
	} else {
		float wsum = 0.0;
		float stp = 2.0 * sigma / 6.0;
		for (int i = -6; i <= 6; i++) {
			for (int j = -6; j <= 6; j++) {
				vec2 o = vec2(float(i), float(j)) * stp;
				float w = exp(-dot(o, o) / (2.0 * sigma * sigma));
				a += texture(group, SCREEN_UV + o * SCREEN_PIXEL_SIZE).a * w;
				wsum += w;
			}
		}
		a /= wsum;
	}
	COLOR = vec4(tint.rgb, tint.a * a) * COLOR;
}
"""
static var _shadow_shader: Shader = null

## A picture drawn for the shape by one of its parts: what (shadow, fill, gradient, stroke) and which shadow
class Layer extends Control:
	var shape: HZShape
	var what := ""
	var index := 0
	func _init(s: HZShape, w: String, i: int = 0) -> void:
		shape = s
		what = w
		index = i
		mouse_filter = Control.MOUSE_FILTER_IGNORE
	func _draw() -> void:
		shape._draw_layer(self)

## the internal children: a CanvasGroup a shadow, the fill's mask (its child the gradient), the stroke
var _shadow_groups: Array = []
var _fill_mask: Layer = null
var _stroke_layer: Layer = null
## the text shape's lettering as drawn ({key, font, size, at, scale}), kept until what it comes from changes
var _lettering := {}
## (the gradient's picture: kept while it is drawn, or Godot frees its texture as the draw ends; made again when it changes)
var _gradient_texture: GradientTexture2D = null
var _gradient_key := ""


## a scene3D window's viewport holding its world, the world, and its view
var _window_holder: SubViewport = null
var _window_world: HZWorld3D = null
var _window_view: HZView3D = null


func _ready() -> void:
	modulate.a = shape_opacity
	if blending_mode != "":
		material = HZDraw.blend_material(blending_mode)
	_turn()
	_layers()
	if is_scene3d():
		window_world()


## A scene3D window (OShape.scene3d)
func is_scene3d() -> bool:
	return kind.to_lower() == "scene3d"


## A scene3D window's world (made with its view when first wanted)
func window_world() -> HZWorld3D:
	if _window_world == null or not is_instance_valid(_window_world):
		_make_window()
	return _window_world


func _make_window() -> void:
	if _window_holder == null or not is_instance_valid(_window_holder):
		_window_holder = SubViewport.new()
		_window_holder.name = "Scene3D"
		_window_holder.own_world_3d = true
		_window_holder.size = Vector2i(2, 2)
		_window_holder.render_target_update_mode = SubViewport.UPDATE_DISABLED
		_window_holder.handle_input_locally = false
		_window_holder.gui_disable_input = true
		_window_holder.disable_3d = false
		add_child(_window_holder, false, Node.INTERNAL_MODE_BACK)
	var w := get_node_or_null(^"World3D") as HZWorld3D
	if w == null:
		w = _window_holder.get_node_or_null(^"World3D") as HZWorld3D
	if w == null:
		# (a window made by a script, or one saved with nothing in it: Scene3DPart's start)
		w = HZWorld3D.new()
		w.name = "World3D"
		_window_holder.add_child(w)
	elif w.get_parent() != _window_holder:
		w.reparent(_window_holder, false)
	w.window_shape = self
	w.read()
	_window_world = w
	if not Engine.is_editor_hint() and (_window_view == null or not is_instance_valid(_window_view)):
		_window_view = HZView3D.for_window(w, Vector2i(size))
		add_child(_window_view, false, Node.INTERNAL_MODE_FRONT)


## A scene3D window's view (null: not a window, or not made yet)
func window_view() -> HZView3D:
	return _window_view if _window_view != null and is_instance_valid(_window_view) else null


func _turn() -> void:
	pivot_offset = size / 2
	rotation_degrees = rotation_degrees_hz


func _notification(what: int) -> void:
	# (HZPart's _notification runs too: Godot calls it for each script of the object)
	if what == NOTIFICATION_RESIZED:
		pivot_offset = size / 2
		_layers()
		if window_view() != null:
			_window_view.fit_window(Vector2i(size))


func _changed() -> void:
	queue_redraw()
	if is_inside_tree():
		_layers()


func _draw() -> void:
	if path_guide and not Engine.is_editor_hint():
		return
	if is_scene3d():
		return # (a 3D scene window: its view draws it, Scene3DPart.paint)
	# outlines, the last first (the first on top)
	for i in range(mini(outline_widths.size(), outline_colors.size()) - 1, -1, -1):
		if outline_widths[i] > 0 and outline_colors[i].a > 0:
			outline_geometry(self, outline_colors[i], outline_widths[i] * 2.0)
	if not gradient:
		var f := posed_color("fill", fill)
		var s := posed_color("stroke", stroke)
		if f.a > 0:
			fill_geometry(self, f)
		if s.a > 0 and stroke_width > 0:
			stroke_geometry(self, s, stroke_width)


## The children the shape needs now: a CanvasGroup for each shadow, the gradient's mask and the stroke over it
func _layers() -> void:
	var n := mini(shadows.size() / 4, shadow_colors.size())
	while _shadow_groups.size() > n:
		(_shadow_groups.pop_back() as Node).queue_free()
	if _shadow_shader == null:
		_shadow_shader = Shader.new()
		_shadow_shader.code = SHADOW_SHADER
	while _shadow_groups.size() < n:
		var g := CanvasGroup.new()
		g.show_behind_parent = true
		var m := ShaderMaterial.new()
		m.shader = _shadow_shader
		g.material = m
		g.add_child(Layer.new(self, "shadow", _shadow_groups.size()))
		add_child(g, false, Node.INTERNAL_MODE_FRONT)
		_shadow_groups.append(g)
	var k := _canvas_scale()
	for i in n:
		var g: CanvasGroup = _shadow_groups[i]
		var dx := shadows[i * 4]
		var dy := shadows[i * 4 + 1]
		var blur := maxf(0.0, shadows[i * 4 + 2])
		var spread := maxf(0.0, shadows[i * 4 + 3])
		# (room round the shape for the shadow's offset, spread and blur, OShape.padding)
		var pad := maxf(absf(dx), absf(dy)) + spread + blur * 3.0 + 8.0
		g.fit_margin = pad
		g.clear_margin = pad
		var m := g.material as ShaderMaterial
		m.set_shader_parameter("sigma", (maxf(0.5, blur) if blur > 0 else 0.0) * k)
		m.set_shader_parameter("tint", shadow_colors[i])
		var l: Layer = g.get_child(0)
		l.index = i
		l.size = size
		l.queue_redraw()
	if gradient:
		if _fill_mask == null:
			_fill_mask = Layer.new(self, "fill")
			_fill_mask.clip_children = CanvasItem.CLIP_CHILDREN_ONLY
			_fill_mask.add_child(Layer.new(self, "gradient"))
			add_child(_fill_mask, false, Node.INTERNAL_MODE_BACK)
			_stroke_layer = Layer.new(self, "stroke")
			add_child(_stroke_layer, false, Node.INTERNAL_MODE_BACK)
		_fill_mask.size = size
		(_fill_mask.get_child(0) as Control).size = size
		_stroke_layer.size = size
		_fill_mask.queue_redraw()
		(_fill_mask.get_child(0) as Control).queue_redraw()
		_stroke_layer.queue_redraw()
	elif _fill_mask != null:
		_fill_mask.queue_free()
		_stroke_layer.queue_free()
		_fill_mask = null
		_stroke_layer = null


## How many screen pixels a card pixel is here (a shadow's blur is in the card's pixels)
func _canvas_scale() -> float:
	if not is_inside_tree():
		return 1.0
	var t := get_viewport().get_final_transform() * get_global_transform_with_canvas()
	return maxf(0.01, (absf(t.get_scale().x) + absf(t.get_scale().y)) / 2.0)


func _draw_layer(l: Layer) -> void:
	match l.what:
		"shadow":
			var i := l.index
			if i * 4 + 3 >= shadows.size():
				return
			# (the offset falls the same way on the card whatever the rotation: turned back into the shape's own)
			var r := deg_to_rad(rotation_degrees_hz + (0.0 if hz_pose == null else float(hz_pose.angle)))
			var dx := shadows[i * 4] * cos(r) + shadows[i * 4 + 1] * sin(r)
			var dy := -shadows[i * 4] * sin(r) + shadows[i * 4 + 1] * cos(r)
			var spread := maxf(0.0, shadows[i * 4 + 3])
			l.draw_set_transform(Vector2(dx, dy))
			# (white: the group's shader gives it the shadow's colour, so the spread and the fill make one area)
			fill_geometry(l, Color.WHITE, true)
			if spread > 0:
				outline_geometry(l, Color.WHITE, spread * 2.0)
			l.draw_set_transform(Vector2.ZERO)
			_canvas_scale_check()
		"fill":
			fill_geometry(l, Color.WHITE, true)
		"gradient":
			var side := maxf(1.0, maxf(size.x, size.y))
			l.draw_texture_rect(_gradient_now(side), Rect2(Vector2.ZERO, Vector2(side, side)), false)
		"stroke":
			var s := posed_color("stroke", stroke)
			if s.a > 0 and stroke_width > 0:
				stroke_geometry(l, s, stroke_width)


## The gradient on a square from the top left over the whole rectangle, so it keeps its shape in pixels as Java's paints do: a
## radial one round (x1, y1) of the rectangle, gradientX2 times its longer side out; a linear one across the line from one
## point to the other (the mask cuts it to the fill)
func _gradient_now(side: float) -> GradientTexture2D:
	var key := "%s|%s|%s|%s|%s|%s|%s" % [gradient_start, gradient_end, gradient_radial, gradient_from, gradient_to, size, side]
	if _gradient_texture != null and _gradient_key == key:
		return _gradient_texture
	var g := Gradient.new()
	g.set_color(0, gradient_start)
	g.set_color(1, gradient_end)
	var t := GradientTexture2D.new()
	t.gradient = g
	t.width = maxi(2, int(ceil(side)))
	t.height = t.width
	var from := Vector2(gradient_from.x * size.x, gradient_from.y * size.y)
	if gradient_radial:
		t.fill = GradientTexture2D.FILL_RADIAL
		from = from.clamp(Vector2.ZERO, size)
		t.fill_from = from / side
		t.fill_to = (from + Vector2(maxf(1.0, gradient_to.x * side), 0)) / side
	else:
		t.fill = GradientTexture2D.FILL_LINEAR
		var to := Vector2(gradient_to.x * size.x, gradient_to.y * size.y)
		if to.is_equal_approx(from):
			to.x += 1.0
		t.fill_from = from / side
		t.fill_to = to / side
	_gradient_texture = t
	_gradient_key = key
	return t


## (a blur set when the shape was made may have had no window to measure: set again once drawn)
func _canvas_scale_check() -> void:
	var k := _canvas_scale()
	for i in _shadow_groups.size():
		var m := (_shadow_groups[i] as CanvasGroup).material as ShaderMaterial
		var blur := maxf(0.0, shadows[i * 4 + 2]) if i * 4 + 2 < shadows.size() else 0.0
		var want := (maxf(0.5, blur) if blur > 0 else 0.0) * k
		if not is_equal_approx(float(m.get_shader_parameter("sigma")), want):
			m.set_shader_parameter("sigma", want)


## The shape's area filled in a colour on c (a text shape's letters): its fill, a shadow's or the gradient's mask
func fill_geometry(c: CanvasItem, color: Color, _mask := false) -> void:
	var r := Rect2(Vector2.ZERO, size)
	match kind.to_lower():
		"rectangle":
			if radius > 0:
				c.draw_colored_polygon(_round_rect(r, radius), color)
			else:
				c.draw_rect(r, color)
		"ellipse":
			c.draw_colored_polygon(_ellipse(r), color)
		"regularpolygon":
			c.draw_colored_polygon(_regular(r), color)
		"line":
			if path != "":
				_fill_path(c, color)
		"text":
			_letters(c, color, 0.0)
		_:
			_fill_path(c, color)


## The shape's edge stroked on c, the stroke width wide (round ends and joins): an outline is twice its width
func outline_geometry(c: CanvasItem, color: Color, width: float) -> void:
	if kind.to_lower() == "text":
		_letters(c, color, width)
		return
	for pts in _edges():
		_round_line(c, pts, color, width)


## The stroke as HyperZebra draws it over the fill
func stroke_geometry(c: CanvasItem, color: Color, width: float) -> void:
	var r := Rect2(Vector2.ZERO, size)
	match kind.to_lower():
		"rectangle":
			if radius > 0:
				HZDraw._round(c, r.grow(-width / 2.0), color, false, radius, width)
			else:
				c.draw_rect(r.grow(-width / 2.0), color, false, width)
		"line":
			if path != "":
				for pts in HZDraw.path_points(path):
					if (pts as PackedVector2Array).size() >= 2:
						c.draw_polyline(pts, color, width, true)
			else:
				c.draw_line(Vector2.ZERO, r.size, color, maxf(1.0, width), true)
		"text":
			_letters(c, color, width)
		_:
			for pts in _edges():
				c.draw_polyline(pts, color, width, true)


## The edges as closed lists of points (a path's figures as they are)
func _edges() -> Array:
	var r := Rect2(Vector2.ZERO, size)
	var out: Array = []
	match kind.to_lower():
		"rectangle":
			var p := _round_rect(r, radius) if radius > 0 else PackedVector2Array([r.position, Vector2(r.end.x, 0), r.end, Vector2(0, r.end.y)])
			p.append(p[0])
			out.append(p)
		"ellipse":
			var p := _ellipse(r)
			p.append(p[0])
			out.append(p)
		"regularpolygon":
			var p := _regular(r)
			p.append(p[0])
			out.append(p)
		"line":
			if path != "":
				out = HZDraw.path_points(path)
			else:
				out.append(PackedVector2Array([Vector2.ZERO, r.size]))
		_:
			out = HZDraw.path_points(path)
	return out


func _fill_path(c: CanvasItem, color: Color) -> void:
	for fig in HZDraw.path_points(path):
		var pts: PackedVector2Array = fig
		if pts.size() < 3:
			continue
		var poly := pts
		if poly[0].is_equal_approx(poly[poly.size() - 1]):
			poly = poly.slice(0, poly.size() - 1)
		if Geometry2D.triangulate_polygon(poly).size() > 0:
			c.draw_colored_polygon(poly, color)


## A line w wide with round ends and joins (Java's BasicStroke CAP_ROUND, JOIN_ROUND)
static func _round_line(c: CanvasItem, pts: PackedVector2Array, color: Color, w: float) -> void:
	if pts.size() < 2 or w <= 0:
		return
	c.draw_polyline(pts, color, w, true)
	for p in pts:
		c.draw_circle(p, w / 2.0, color, true, -1.0, true)


static func _ellipse(r: Rect2) -> PackedVector2Array:
	var pts := PackedVector2Array()
	var c := r.get_center()
	for k in range(64):
		var a := TAU * k / 64.0
		pts.append(c + Vector2(cos(a) * r.size.x / 2.0, sin(a) * r.size.y / 2.0))
	return pts


func _regular(r: Rect2) -> PackedVector2Array:
	var pts := PackedVector2Array()
	var c := r.get_center()
	var n := maxi(3, sides)
	for k in range(n):
		var a := -PI / 2.0 + TAU * k / n
		pts.append(c + Vector2(cos(a) * r.size.x / 2.0, sin(a) * r.size.y / 2.0))
	return pts


## A rectangle with round corners of that radius (Java's RoundRectangle2D with arcs twice it), as points
static func _round_rect(r: Rect2, rad: float) -> PackedVector2Array:
	var q := minf(rad, minf(r.size.x, r.size.y) / 2.0)
	var pts := PackedVector2Array()
	var corners := [[r.end.x - q, r.position.y + q, -PI / 2.0], [r.end.x - q, r.end.y - q, 0.0],
		[r.position.x + q, r.end.y - q, PI / 2.0], [r.position.x + q, r.position.y + q, PI]]
	for c in corners:
		for k in 9:
			var a: float = c[2] + PI / 2.0 * k / 8.0
			pts.append(Vector2(c[0] + cos(a) * q, c[1] + sin(a) * q))
	return pts


## A text shape's letters on c: filled (outline 0) or stroked that wide round them. The text's ink at its size fills the
## rectangle (OShape.geometry); it is drawn at the size that makes its height the rectangle's, so the letters are not a
## stretched picture of small ones.
func _letters(c: CanvasItem, color: Color, outline: float) -> void:
	var l := _lettering_now()
	if l.is_empty():
		return
	var sc: Vector2 = l.scale
	c.draw_set_transform(l.at, 0.0, sc)
	if outline > 0:
		# (Godot's outline size is the stroke's whole width, in the letters' own pixels)
		c.draw_string_outline(l.font, Vector2.ZERO, shape_text, HORIZONTAL_ALIGNMENT_LEFT, -1, l.size,
			maxi(1, int(round(outline / ((sc.x + sc.y) / 2.0)))), color)
	else:
		c.draw_string(l.font, Vector2.ZERO, shape_text, HORIZONTAL_ALIGNMENT_LEFT, -1, l.size, color)
	c.draw_set_transform(Vector2.ZERO)


func _lettering_now() -> Dictionary:
	var f := HZDraw.font(text_font, "bold" if text_style.to_lower().contains("bold") else "")
	var fs := maxi(1, text_size)
	var key := "%s|%s|%d|%s|%s" % [shape_text, text_font, fs, text_style, str(size)]
	if _lettering.get("key", "") == key:
		return _lettering
	_lettering = {"key": key}
	if shape_text.is_empty():
		return {}
	var ink := _ink(f, shape_text, fs)
	if ink.size.x <= 0 or ink.size.y <= 0:
		return {}
	var at_size := fs
	if size.x > 0 and size.y > 0:
		at_size = clampi(int(round(fs * size.y / ink.size.y)), 1, 2048)
		ink = _ink(f, shape_text, at_size)
		if ink.size.x <= 0 or ink.size.y <= 0:
			return {}
	var sc := Vector2(size.x / ink.size.x, size.y / ink.size.y) if size.x > 0 and size.y > 0 else Vector2.ONE
	_lettering.merge({"font": f, "size": at_size, "scale": sc, "at": -ink.position * sc}, true)
	return _lettering


## The ink of a text at a size, from the baseline's start (its glyphs' outlines: the points on them)
static func _ink(f: Font, text: String, fs: int) -> Rect2:
	var ts := TextServerManager.get_primary_interface()
	var line := TextLine.new()
	line.add_string(text, f, fs)
	var x := 0.0
	var lo := Vector2(INF, INF)
	var hi := Vector2(-INF, -INF)
	for g in ts.shaped_text_get_glyphs(line.get_rid()):
		var at := Vector2(x, 0) + (g.get("offset", Vector2.ZERO) as Vector2)
		var frid: RID = g.get("font_rid", RID())
		if frid.is_valid():
			var c: Dictionary = ts.font_get_glyph_contours(frid, int(g.get("font_size", fs)), int(g.get("index", 0)))
			var pts: PackedVector3Array = c.get("points", PackedVector3Array())
			var on := false
			for p in pts:
				if int(p.z) == 1:
					on = true
					break
			for p in pts:
				if on and int(p.z) != 1:
					continue
				lo = lo.min(at + Vector2(p.x, p.y))
				hi = hi.max(at + Vector2(p.x, p.y))
		x += float(g.get("advance", 0.0)) * maxi(1, int(g.get("repeat", 1)))
	if lo.x == INF:
		return Rect2()
	return Rect2(lo, hi - lo)
