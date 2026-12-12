class_name HZSpriteView
extends Control
## The sprite layer of the card shown (SPRITE-GAMELOOP-SPEC-ja.md §3.2): one view among the card's parts, over the first
## spriteLayer of them, that draws every sprite the card shows (HZGame.stacked) as HyperZebra's SpriteLayer.draw does:
## each turned and scaled about its centre, then the layer's scroll and zoom, then shake camera's offset. The sprites'
## own nodes (in the card's and background's "Sprites" holders) are hidden; they keep the values.
## It draws into canvas items of its own, in order: the sprites between two emitters share one; an emitter's particles
## (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.3) get one (two for blend add), each particle a quad of one MultiMesh whose shader
## makes the shapes as HyperZebra's Emitters paints them (a soft disc, a square, a spark, a star, a picture's pixels).

## The whole card moved by shake card: where it was before
var _card_moved: HZCard = null

## A picture drawn smooth (the sprite's smooth): the same picture with linear filtering; the view's own is nearest
var _smoothed := {}

## The canvas items it draws into (children of its own, in their order) and how many the last drawing used
var _items: Array[RID] = []
var _materials: Array = []
var _used := 0
## The item the next sprites go into (none after an emitter)
var _plain := RID()
## Each emitter's particles: emitter → MultiMesh
var _meshes := {}

static var _quad: ArrayMesh = null
static var _shaders := {}


func _init() -> void:
	name = "SpriteView"
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	clip_contents = true
	texture_filter = CanvasItem.TEXTURE_FILTER_NEAREST


func _exit_tree() -> void:
	for it in _items:
		RenderingServer.free_rid(it)
	_items.clear()
	_materials.clear()
	_meshes.clear()


func _smooth(p: Texture2D) -> Texture2D:
	var t = _smoothed.get(p)
	if t == null:
		t = CanvasTexture.new()
		t.diffuse_texture = p
		t.texture_filter = CanvasItem.TEXTURE_FILTER_LINEAR
		_smoothed[p] = t
	return t


func _process(_delta: float) -> void:
	var cd: HZCard = HZ.this_card
	if cd == null or get_parent() != cd:
		return
	size = cd.size
	position = Vector2.ZERO
	_shake_card(cd)
	_redraw(cd)


## shake card: the whole card drawn moved and turned about its middle (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2)
func _shake_card(cd: HZCard) -> void:
	var o = HZ.game.shake_offset(true)
	if o == null:
		if _card_moved != null:
			_card_moved.position = Vector2.ZERO
			_card_moved.rotation = 0
			_card_moved = null
		return
	if _card_moved != null and _card_moved != cd:
		_card_moved.position = Vector2.ZERO
		_card_moved.rotation = 0
	_card_moved = cd
	cd.pivot_offset = cd.size / 2
	cd.position = Vector2(o[0], o[1])
	cd.rotation = deg_to_rad(o[2])


## The next canvas item of the drawing, cleared, with the material it draws with ("" none, normal, erase, add)
func _next_item(mat: String) -> RID:
	var rs := RenderingServer
	if _used == _items.size():
		var it := rs.canvas_item_create()
		rs.canvas_item_set_parent(it, get_canvas_item())
		rs.canvas_item_set_default_texture_filter(it, RenderingServer.CANVAS_ITEM_TEXTURE_FILTER_NEAREST)
		_items.append(it)
		_materials.append("")
	var it := _items[_used]
	rs.canvas_item_clear(it)
	rs.canvas_item_set_draw_index(it, _used)
	rs.canvas_item_set_visible(it, true)
	if _materials[_used] != mat:
		_materials[_used] = mat
		var m: Material = null if mat == "" else HZDraw.blend_material(mat.substr(6)) if mat.begins_with("blend:") \
			else HZDraw.key_material(mat.substr(4)) if mat.begins_with("key:") else _material(mat)
		rs.canvas_item_set_material(it, RID() if m == null else m.get_rid())
	_used += 1
	return it


func _redraw(cd: HZCard) -> void:
	var game: HZGame = HZ.game
	_used = 0
	_plain = RID()
	var layer := Transform2D.IDENTITY
	var o = game.shake_offset(false)
	if o != null:
		var z0 := cd.sprite_zoom
		var c := cd.size / 2
		layer = Transform2D(deg_to_rad(o[2]), c + Vector2(o[0] * z0, o[1] * z0)) * Transform2D(0.0, -c)
	var vx := game.view_x(cd, 1)
	var vy := game.view_y(cd, 1)
	var z := cd.sprite_zoom
	var view := Transform2D(0.0, Vector2(z, z), 0.0, Vector2(-vx * z, -vy * z))
	var drawn := {}
	for it in game.stacked(cd):
		if it is HZSprite:
			_sprite(it, layer * view)
		elif it is HZEmitter2D:
			drawn[it] = true
			_emitter(it, layer, z, vx, vy)
		elif it is HZPictureLayer2D:
			_picture_layer(it, cd, layer)
		elif it is HZTileLayer:
			if not _plain.is_valid():
				_plain = _next_item("")
			game.draw_tile_layer(_plain, cd, it, layer)
	for i in range(_used, _items.size()):
		RenderingServer.canvas_item_clear(_items[i])
		RenderingServer.canvas_item_set_visible(_items[i], false)
	for e in _meshes.keys():
		if not drawn.has(e):
			_meshes.erase(e)


## One sprite: its picture (or fill) over its rectangle at whole pixels, turned and scaled about its centre
func _sprite(s: HZSprite, outer: Transform2D) -> void:
	if not s.visible or s.opacity <= 0 or s.dead:
		return
	var p := s.picture()
	if p == null and s.fill.a <= 0:
		return
	# (a blendingMode Godot draws: the sprite in a canvas item of its own with the mode's material; the sprites after it in
	# a new plain one, so that the order stays)
	var blended := HZDraw.blend_material(s.blending_mode) != null
	var item: RID
	if p != null and s.key_colors.size() > 0:
		# (key colours taken out of its picture: a canvas item of its own with their material, OSprite.keyColors)
		var bm := s.blending_mode.strip_edges().to_lower() if blended else ""
		item = _next_item("key:" + bm + "|" + str(s.key_tolerance) + "|" + str(s.key_feather) + "|" + ";".join(s.key_colors))
		_plain = RID()
	elif blended:
		item = _next_item("blend:" + s.blending_mode.strip_edges().to_lower())
		_plain = RID()
	else:
		if not _plain.is_valid():
			_plain = _next_item("")
		item = _plain
	var w := s.width()
	var h := s.height()
	var t := outer * s.local_transform() * Transform2D(0.0, Vector2(-s.x, -s.y))
	RenderingServer.canvas_item_add_set_transform(item, t)
	var alpha := minf(1.0, s.opacity / 100.0)
	var r := Rect2(roundf(s.x - w / 2), roundf(s.y - h / 2), roundf(w), roundf(h))
	if p != null:
		# (its region: the part of the picture drawn; its tint: the colour multiplied in: OSprite.region, tint)
		var c := Color(1, 1, 1, alpha) if s.tint.a <= 0 else Color(s.tint.r, s.tint.g, s.tint.b, alpha)
		var tex := (_smooth(p) if s.smooth else p).get_rid()
		if s.region.size() == 4:
			var src := Rect2(s.region[0], s.region[1], s.region[2] - s.region[0], s.region[3] - s.region[1])
			RenderingServer.canvas_item_add_texture_rect_region(item, r, tex, src, c)
		else:
			RenderingServer.canvas_item_add_texture_rect(item, r, tex, false, c)
	else:
		RenderingServer.canvas_item_add_rect(item, r, Color(s.fill.r, s.fill.g, s.fill.b, s.fill.a * alpha))


## A picture layer (PictureLayers.draw): its copies of the picture at card pixels ((origin + flow − scroll × parallax) ×
## zoom), its opacity, under the layer's shake
func _picture_layer(l: HZPictureLayer2D, cd: HZCard, layer: Transform2D) -> void:
	var game: HZGame = HZ.game
	var z := cd.sprite_zoom
	var x0 := (l.origin_x + l.flow_x - game.view_x(cd, l.parallax_x)) * z
	var y0 := (l.origin_y + l.flow_y - game.view_y(cd, l.parallax_y)) * z
	var rects := l.pieces(HZ.stack.data.card_size, x0, y0, z)
	if rects.is_empty():
		return
	if not _plain.is_valid():
		_plain = _next_item("")
	RenderingServer.canvas_item_add_set_transform(_plain, layer)
	var tex := l.texture().get_rid()
	var c := Color(1, 1, 1, minf(1.0, l.opacity / 100.0))
	for r in rects:
		RenderingServer.canvas_item_add_texture_rect(_plain, r, tex, false, c)


# ---------------------------------------------------------------------------------------------- particles

## An emitter's particles (Emitters.paint): each as HyperZebra paints it, at card pixels ((place − view) × zoom) under the
## layer's shake; blend add as two passes, what is under dimmed by their joined opacity, then their colours added
func _emitter(e: HZEmitter2D, layer: Transform2D, z: float, vx0: float, vy0: float) -> void:
	_plain = RID()
	if e.count == 0 or not e.visible:
		return
	var pic: Texture2D = HZ.game.picture_texture(e.particle) if e.is_picture() else null
	var kind := 0
	match e.particle:
		"square":
			kind = 1
		"spark":
			kind = 2
		"star":
			kind = 3
		_:
			kind = 4 if pic != null else 0
	var buf := PackedFloat32Array()
	buf.resize(e.count * 16)
	var n := 0
	var local := e.space == "local"
	var bx := e.x if local else 0.0
	var by := e.y if local else 0.0
	var stops := not e.color_middle.is_empty()
	var c0 := e.color_start
	var c1 := e.color_end
	var r0 := (c0 >> 16) & 255
	var g0 := (c0 >> 8) & 255
	var b0 := c0 & 255
	var r1 := (c1 >> 16) & 255
	var g1 := (c1 >> 8) & 255
	var b1 := c1 & 255
	var p := e.parts
	for i in e.count:
		var k := i * HZEmitter2D.STRIDE
		var f := minf(1.0, p[k + 4] / p[k + 5])
		# (start to end, through the values between when it has them: evenly over its life)
		var sz := HZEmitter2D.stop_at(e.size_start, e.size_middle, e.size_end, f) * z
		var alpha := HZEmitter2D.stop_at(e.opacity_start, e.opacity_middle, e.opacity_end, f) / 100.0
		if sz <= 0 or alpha <= 0:
			continue
		var cx := (p[k] + bx - vx0) * z
		var cy := (p[k + 1] + by - vy0) * z
		var turn := deg_to_rad(p[k + 6])
		var kk := kind
		var a := sz / 2
		var b := 0.0
		var ux := cos(turn)
		var uy := sin(turn)
		var qw := 0.0
		var qh := 0.0
		if kk == 3 and a < 1:
			kk = 0
		if kk == 0 and a < 0.75:
			# (smaller than a pixel: one pixel, as much as it covers)
			kk = 5
			alpha *= minf(1.0, a * a * PI)
			cx = floorf(cx) + 0.5
			cy = floorf(cy) + 0.5
		match kk:
			0:
				qw = 2 * a + 2
				qh = qw
				ux = 1.0
				uy = 0.0
			1, 3:
				qw = 2 * a + 2
				qh = qw
			2:
				var sp := Vector2(p[k + 2], p[k + 3]).length()
				var ln := sz + sp * HZEmitter2D.SPARK * z
				ux = p[k + 2] / sp if sp > 0 else 1.0
				uy = p[k + 3] / sp if sp > 0 else 0.0
				a = maxf(0.5, sz / 4)
				b = ln
				qw = ln + 2 * a + 2
				qh = 2 * a + 2
				cx -= ux * ln / 2
				cy -= uy * ln / 2
			4:
				var sc := sz / maxf(1.0, pic.get_width())
				a = pic.get_width() * sc / 2
				b = pic.get_height() * sc / 2
				qw = 2 * a + 2
				qh = 2 * b + 2
			5:
				qw = 1.0
				qh = 1.0
				ux = 1.0
				uy = 0.0
		var o := n * 16
		buf[o] = ux * qw
		buf[o + 1] = -uy * qh
		buf[o + 3] = cx
		buf[o + 4] = uy * qw
		buf[o + 5] = ux * qh
		buf[o + 7] = cy
		if stops:
			var c := HZEmitter2D.color_at(e.color_start, e.color_middle, e.color_end, f)
			buf[o + 8] = ((c >> 16) & 255) / 255.0
			buf[o + 9] = ((c >> 8) & 255) / 255.0
			buf[o + 10] = (c & 255) / 255.0
		else:
			buf[o + 8] = (r0 + (r1 - r0) * f) / 255.0
			buf[o + 9] = (g0 + (g1 - g0) * f) / 255.0
			buf[o + 10] = (b0 + (b1 - b0) * f) / 255.0
		buf[o + 11] = alpha
		buf[o + 12] = kk
		buf[o + 13] = a
		buf[o + 14] = b
		buf[o + 15] = 1.0 if e.tint else 0.0
		n += 1
	if n == 0:
		return
	var mm: MultiMesh = _meshes.get(e)
	if mm == null:
		mm = MultiMesh.new()
		mm.transform_format = MultiMesh.TRANSFORM_2D
		mm.use_colors = true
		mm.use_custom_data = true
		mm.mesh = _quad_mesh()
		_meshes[e] = mm
	if mm.instance_count < n or mm.instance_count > n * 4 + 64:
		mm.instance_count = maxi(n, 64)
	if mm.instance_count > n:
		buf.resize(mm.instance_count * 16)
	mm.buffer = buf
	mm.visible_instance_count = n
	var tex := pic.get_rid() if kind == 4 else RID()
	for mat in (["erase", "add"] if e.blend == "add" else ["normal"]):
		var it := _next_item(mat)
		RenderingServer.canvas_item_add_set_transform(it, layer)
		RenderingServer.canvas_item_add_multimesh(it, mm.get_rid(), tex)
	_plain = RID()


## A square of side 1 about the origin, its UVs from 0 to 1 (y down, as the card)
static func _quad_mesh() -> ArrayMesh:
	if _quad == null:
		var a := []
		a.resize(Mesh.ARRAY_MAX)
		a[Mesh.ARRAY_VERTEX] = PackedVector2Array([Vector2(-0.5, -0.5), Vector2(0.5, -0.5), Vector2(0.5, 0.5), Vector2(-0.5, 0.5)])
		a[Mesh.ARRAY_TEX_UV] = PackedVector2Array([Vector2(0, 0), Vector2(1, 0), Vector2(1, 1), Vector2(0, 1)])
		a[Mesh.ARRAY_INDEX] = PackedInt32Array([0, 1, 2, 0, 2, 3])
		_quad = ArrayMesh.new()
		_quad.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, a, [], {}, Mesh.ARRAY_FLAG_USE_2D_VERTICES)
	return _quad


## The particles' materials: normal (over what is under), erase (what is under dimmed by a particle's opacity: the first
## pass of add), add (their colours added)
static func _material(kind: String) -> ShaderMaterial:
	if _shaders.has(kind):
		return _shaders[kind]
	var sh := Shader.new()
	var mode := "blend_add" if kind == "add" else "blend_premul_alpha"
	var out: String = {
		"normal": "COLOR = vec4(c * al, al);",
		"erase": "COLOR = vec4(0.0, 0.0, 0.0, al);",
		"add": "COLOR = vec4(c, al);",
	}[kind]
	sh.code = PARTICLE_SHADER.replace("MODE", mode).replace("OUT", out)
	var m := ShaderMaterial.new()
	m.shader = sh
	_shaders[kind] = m
	return m


## Each particle's quad (custom: kind, a, b; colour: its colour and opacity) painted as HyperZebra's Emitters does: disc,
## square, spark (head at +x), star, a picture's pixels, one pixel
const PARTICLE_SHADER := """
shader_type canvas_item;
render_mode MODE;
varying vec4 tint;
varying vec4 info;
void vertex() {
	tint = COLOR;
	info = INSTANCE_CUSTOM;
}
float c01(float v) { return clamp(v, 0.0, 1.0); }
void fragment() {
	int kind = int(info.x + 0.5);
	float a = info.y;
	float b = info.z;
	vec2 q = vec2(2.0 * a + 2.0);
	if (kind == 2) q = vec2(b + 2.0 * a + 2.0, 2.0 * a + 2.0);
	else if (kind == 4) q = vec2(2.0 * a + 2.0, 2.0 * b + 2.0);
	else if (kind == 5) q = vec2(1.0);
	vec2 p = (UV - 0.5) * q;
	float v = 0.0;
	vec4 pic = vec4(1.0);
	if (kind == 0) {
		float d = length(p);
		float inner = max(0.0, a - max(1.0, a * 0.6));
		if (d < a) {
			v = d <= inner ? 1.0 : 1.0 - (d - inner) / (a - inner);
			v = v * v * (3.0 - 2.0 * v);
		}
	} else if (kind == 1) {
		v = c01(a + 0.5 - abs(p.x)) * c01(a + 0.5 - abs(p.y));
	} else if (kind == 2) {
		float hx = b * 0.5;
		float u = b <= 0.0 ? 0.0 : clamp((hx - p.x) / b, 0.0, 1.0);
		float d = length(vec2(p.x - (hx - u * b), p.y));
		v = c01(a + 0.5 - d) * (1.0 - u * 0.85);
	} else if (kind == 3) {
		float lx = abs(p.x) / a;
		float ly = abs(p.y) / a;
		v = max(c01((1.0 - lx - ly * 4.0) * a), c01((1.0 - ly - lx * 4.0) * a));
		v = max(v, c01((0.3 - length(vec2(lx, ly))) * a));
	} else if (kind == 4) {
		vec2 ts = vec2(textureSize(TEXTURE, 0));
		float sc = 2.0 * a / ts.x;
		vec2 ix = floor((p + vec2(a, b)) / sc);
		if (ix.x >= 0.0 && ix.y >= 0.0 && ix.x < ts.x && ix.y < ts.y) {
			pic = texelFetch(TEXTURE, ivec2(ix), 0);
			v = 1.0;
		}
	} else {
		v = 1.0;
	}
	float al = tint.a * v * pic.a;
	vec3 c = kind == 4 ? (info.w > 0.5 ? pic.rgb * tint.rgb : pic.rgb) : tint.rgb;
	OUT
}
"""
