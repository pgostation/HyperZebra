class_name HZView3D
extends Control
## The 3D picture of the card shown (HyperZebra's CardRenderer: over the background's picture, under its parts;
## GODOT-INTEROP-SPEC-ja.md §6.1). Its background's space and its own are one world here: the Node3Ds stay in the card's and
## the background's scenes, and the views (a SubViewport each, on the root's World3D) look at them through a Camera3D put
## where HyperZebra's camera is: the main one over the whole card, and every other shown camera with a rect in its rect,
## drawn in the order of their layers (Scene3DPart.views / drawViews). The lights, the ambient light, fog and the stack's look
## are the frame's (Shading3DWgsl.frameUniform) in the global texture hz_frame3d the shading reads.
## A scene3D window (a shape of kind scene3d, 3D-BASIC-SPEC-ja.md §4.1.1) has a view of its own over its rect (window): its
## world in a World3D of its own, its camera over the whole rect, no light when it has none, no shadows yet, and its frame in
## a row of hz_frame3d of its own (its models' materials read that row: hz_frame_row).

const FRAME_VEC4S := 159
const MAX_LIGHTS := 16
const LOOK_AT := 155
## The rows of hz_frame3d: the card's (0) and the scene3D windows' (one a window; past the last, they share it)
const FRAME_ROWS := 8

var card: Node = null
var bg: Node = null
var look := HZShading3D.Look.new()
## a scene3D window's view: its world (null: the card's view), and its row of the frame
var window: HZWorld3D = null
var frame_row := 0
static var _frame: Image
static var _frame_tex: ImageTexture
static var _frame_data := PackedFloat32Array()
## the windows' rows taken (index: row)
static var _rows_taken: Array = []
var _views: Array = []
## tween the camera (HZFollow3D.Blend): the change of camera the picture is on its way through, or null
var blend: Variant = null
var _size := Vector2i(512, 342)
var _drawn_look := -1
## the sky shown (sky3D, HZSky3D) and its material in the look it was made for
var _sky: HZSky3D.Made = null
var _sky_mat: ShaderMaterial = null
var _sky_key := ""
## the scene's ambient light (linear) and lights as the frame has them (the particles read them too): each {type 0
## directional, 1 point, 2 spot; dir: the way it shines; pos; rad: linear colour × intensity; range; cos_outer; cos_inner}
var scene_ambient := Vector3.ZERO
var scene_lights: Array = []

## The Godot layers (bits): what casts no shadow, what casts one (HZNode3D), each view's sky (bits 10-15: a view sees its
## own sky only) and the shadow views (bits 16-19: the shader draws depths for a camera with one of them)
const LAYER_PLAIN := 1
const LAYER_CASTER := 4
## what a camera that follows too near it hides (HZFollow3D): drawn by the other cameras only, casting no shadow
const LAYER_HIDDEN := 32
const SKY_LAYER := 10
const MAX_SKY_VIEWS := 6
const SHADOW_LAYER := 16
## Shading3DWgsl's frame: the shadow views' view·projection, their params, the shadow settings
const SHADOW_AT := 9 + 4 * MAX_LIGHTS
const VIEW_PARAMS := SHADOW_AT + 4 * 16
const SHADOW_PARAMS := VIEW_PARAMS + 16
## The shadow views drawn here (a texture each: GodotShading3D.MAX_GODOT_SHADOW_VIEWS) and their size (Shading3D)
const MAX_SHADOW_VIEWS := 4
const SHADOW_SIZE := 2048
const SHADOW_BIAS := 0.002
const SHADOW_SLOPE := 0.006
const PERSPECTIVE_BIAS := 0.004
const PERSPECTIVE_SLOPE := 0.02
## the shadow views' viewports: {"viewport", "camera"}
var _shadow_vps: Array = []


func _init() -> void:
	name = "View3D"
	# (after the models' AnimationPlayers: their expressions go on the shape keys the clips have set)
	process_priority = 1
	mouse_filter = Control.MOUSE_FILTER_IGNORE
	if _frame == null:
		_frame = Image.create(FRAME_VEC4S, FRAME_ROWS, false, Image.FORMAT_RGBAF)
		_frame_tex = ImageTexture.create_from_image(_frame)
		_frame_data.resize(FRAME_VEC4S * 4 * FRAME_ROWS)


## A scene3D window's view (HZShape of kind scene3d): over its rect, drawing its world (Scene3DPart's own picture)
static func for_window(w: HZWorld3D, size: Vector2i) -> HZView3D:
	var v := HZView3D.new()
	v.name = "Window3D"
	v.window = w
	v._size = Vector2i(maxi(1, size.x), maxi(1, size.y))
	v.size = Vector2(v._size)
	if _rows_taken.size() < FRAME_ROWS:
		_rows_taken.resize(FRAME_ROWS)
	v.frame_row = FRAME_ROWS - 1
	for r in range(1, FRAME_ROWS):
		if not _rows_taken[r]:
			v.frame_row = r
			break
	_rows_taken[v.frame_row] = true
	w.frame_row = v.frame_row
	if ProjectSettings.has_setting("shader_globals/hz_frame3d"):
		RenderingServer.global_shader_parameter_set(&"hz_frame3d", _frame_tex)
	return v


## A window's rect changed size
func fit_window(size: Vector2i) -> void:
	_size = Vector2i(maxi(1, size.x), maxi(1, size.y))
	self.size = Vector2(_size)


func _exit_tree() -> void:
	if window != null and frame_row > 0 and frame_row < _rows_taken.size():
		_rows_taken[frame_row] = false


func _enter_tree() -> void:
	if window != null and frame_row > 0 and frame_row < _rows_taken.size():
		_rows_taken[frame_row] = true


## Puts the view in the card shown: in its background after the background's pictures (before its parts), or first in the
## card when it has no background
static func place(view: HZView3D, cd: Node, bgn: Node, size: Vector2i) -> void:
	view.card = cd
	view.bg = bgn
	view._size = size
	view.size = Vector2(size)
	var into: Node = bgn if bgn != null else cd
	if view.get_parent() != into:
		if view.get_parent() != null:
			view.get_parent().remove_child(view)
		into.add_child(view, false, Node.INTERNAL_MODE_DISABLED)
	var at := 0
	for i in into.get_child_count():
		var k := into.get_child(i)
		if k == view:
			continue
		if k is TextureRect and not (k is HZPart):
			at = i + 1
		elif k is HZPart or k is HZWorld3D:
			break
	var cur := view.get_index()
	into.move_child(view, at if at <= cur else at - 1)
	# (a project without 3D has no such global: the export writes it only for stacks with a 3D space or 3D words)
	if ProjectSettings.has_setting("shader_globals/hz_frame3d"):
		RenderingServer.global_shader_parameter_set(&"hz_frame3d", view._frame_tex)


func _process(_delta: float) -> void:
	draw_now()


func worlds() -> Array:
	if window != null:
		return [window]
	var out := []
	var bw := HZWorld3D.of(bg, false)
	var cw := HZWorld3D.of(card, false)
	if bw != null:
		out.append(bw)
	if cw != null:
		out.append(cw)
	return out


## The nodes shown on the card: the background's, then the card's own (Scene3DPart.shownNodes)
func shown_nodes() -> Array:
	var out := []
	for w in worlds():
		out.append_array(w.nodes)
	return out


func setting_world(p: String) -> HZWorld3D:
	if window != null:
		return window
	return HZWorld3D.settings_of(HZWorld3D.of(card, false), HZWorld3D.of(bg, false), p)


## The camera the card's 3D is seen through (Scene3DPart.camera): the one the camera setting names, else the card's first
## camera, else its background's
func camera() -> HZNode3D:
	var first: HZNode3D = null
	var sw := setting_world("camera")
	var want := sw.camera_name if sw != null else ""
	var cw := window if window != null else HZWorld3D.of(card, false)
	if cw != null:
		for n in cw.nodes:
			if n.kind == HZNode3D.CAMERA:
				first = n
				break
	for n in shown_nodes():
		if n.kind == HZNode3D.CAMERA:
			if first == null:
				first = n
			if want != "" and n.hz_name.to_lower() == want.to_lower():
				return n
	return first


## A shown camera by name (the camera setting checks it)
func shown_camera(nm: String) -> HZNode3D:
	for n in shown_nodes():
		if n.kind == HZNode3D.CAMERA and n.hz_name.to_lower() == nm.to_lower():
			return n
	return null


## The cameras drawn: the main one, and the shown ones with a rect, by their layers
func views() -> Array:
	var main := camera()
	var out := [main]
	if window != null:
		return out # (a window: its camera over its rect)
	for n in shown_nodes():
		if n.kind == HZNode3D.CAMERA and n != main and not n.view_rect.is_empty() and n.is_shown():
			out.append(n)
	if out.size() > 1:
		out.sort_custom(func(a, b): return (0 if a == null else a.layer) < (0 if b == null else b.layer))
	return out


## The default view (no camera): where it stands and what it looks at, as last drawn (Scene3DPart.defaultView)
static var default_eye := Vector3(0, 1.6, 5)
static var default_look := Vector3(0, 0.5, 0)


## Where the default view stands and what it looks at (Scene3DPart.defaultView): 1.6 m up at 0,0,5 looking at 0,0.5,0, those
## heights over the hills when the space has hills there (a terrain's flat place is at the hills' height, metres above y = 0)
func _fit_default_view() -> void:
	var eye := hills_under(0, 5)
	var at := hills_under(0, 0)
	default_eye = Vector3(0, 1.6 if is_nan(eye) else maxf(1.6, eye + 1.6), 5)
	default_look = Vector3(0, 0.5 if is_nan(at) else maxf(0.5, at + 0.5), 0)


## The height of the hills (a ground with heights: terrain, island, height map) under a point of the space, the highest where
## several are; NAN off them all (Scene3DPresets.hillsUnder)
func hills_under(x: float, z: float) -> float:
	var best := NAN
	for g: HZNode3D in shown_nodes():
		if not g.recipe.begins_with("ground/"): # (only grounds have heights)
			continue
		var m := g.preset_made()
		if m == null or m.heights == null:
			continue
		var t := g.world_transform()
		if is_zero_approx(t.basis.determinant()):
			continue
		var lp := t.affine_inverse() * Vector3(x, 0, z)
		var h := m.height_at(lp.x, lp.z)
		if is_nan(h):
			continue
		var y := (t * Vector3(lp.x, h, lp.z)).y
		if is_nan(best) or y > best:
			best = y
	return best


func draw_now() -> void:
	var ws := worlds()
	var any := window != null # (a window shows its sky's colour with nothing in it)
	for w in ws:
		if not w.nodes.is_empty() or w.own.size() > 0:
			any = true
	visible = any
	if window != null and not (get_parent() as CanvasItem).is_visible_in_tree():
		_fit_views(0) # (a hidden scene3D window draws nothing)
		return
	if window != null and HZ.view3d != null and HZ.view3d != self:
		look = HZ.view3d.look # (the stack's look, as the card's view has it)
	if not any:
		_fit_views(0)
		_place_parts(false)
		return
	var nodes := shown_nodes()
	var look_id := look.get_instance_id()
	for n in nodes:
		if n.kind == HZNode3D.MODEL and (n.dirty or _drawn_look != look_id or n.flow != null):
			n.draw(look)
			n.dirty = false
		if n.kind == HZNode3D.MODEL:
			n.apply_expression()
		if n.spin != 0:
			n._place() # (a wheel or a propeller turning)
	for n in nodes:
		if not n.attach_bone.is_empty():
			n.follow_bone() # (held in a hand: where the pose just made has it)
	var sw := setting_world("sky3d")
	_sky = HZSky3D.made(sw.sky3d if sw != null else "")
	if _sky == null:
		_sky_mat = null
		_sky_key = ""
	else:
		var key := str(_sky.get_instance_id()) + "|" + str(look_id)
		if key != _sky_key:
			_sky_mat = HZSky3D.material(look, _sky)
			_sky_key = key
	_drawn_look = look_id
	var vs := views()
	if vs[0] == null and window == null:
		_fit_default_view()
	_write_frame(nodes)
	_fit_views(vs.size())
	var sky := setting_world("skycolor")
	var aa := setting_world("antialias")
	for i in vs.size():
		_set_view(_views[i], vs[i], sky, aa.antialias if aa != null else 2)
		_set_post(_views[i])
	_place_parts(true)


## The World3D the views draw: the root's (the card's 3D), or a window's own
func _world_3d() -> World3D:
	if window != null:
		var vp := window.get_viewport()
		if vp != null:
			return vp.find_world_3d()
	return get_viewport().world_3d


## As many views as cameras drawn
func _fit_views(n: int) -> void:
	while _views.size() > n:
		var v: Dictionary = _views.pop_back()
		(v.box as Node).queue_free()
		for st in v.get("post", []):
			(st.viewport as Node).queue_free()
	while _views.size() < n:
		var box := SubViewportContainer.new()
		box.stretch = true
		box.mouse_filter = Control.MOUSE_FILTER_IGNORE
		var vp := SubViewport.new()
		vp.world_3d = _world_3d()
		vp.render_target_update_mode = SubViewport.UPDATE_ALWAYS
		vp.handle_input_locally = false
		vp.gui_disable_input = true
		var cam := Camera3D.new()
		cam.current = true
		var env := Environment.new()
		env.background_mode = Environment.BG_COLOR
		env.tonemap_mode = Environment.TONE_MAPPER_LINEAR
		env.ambient_light_source = Environment.AMBIENT_SOURCE_DISABLED
		env.reflected_light_source = Environment.REFLECTION_SOURCE_DISABLED
		cam.environment = env
		var i := _views.size()
		cam.cull_mask = LAYER_PLAIN | LAYER_CASTER | LAYER_HIDDEN | ((1 << (SKY_LAYER + i)) if i < MAX_SKY_VIEWS else 0)
		vp.add_child(cam)
		var sk := MeshInstance3D.new()
		sk.mesh = HZSky3D.sphere()
		sk.layers = 1 << (SKY_LAYER + i) if i < MAX_SKY_VIEWS else 0
		sk.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		sk.extra_cull_margin = 16384
		sk.visible = false
		vp.add_child(sk)
		box.add_child(vp)
		add_child(box)
		_views.append({"box": box, "viewport": vp, "camera": cam, "env": env, "sky": sk})


func _set_view(v: Dictionary, cam: HZNode3D, sky: HZWorld3D, aa: int) -> void:
	var r := Rect2i(0, 0, _size.x, _size.y)
	if cam != null and not cam.view_rect.is_empty():
		var vr := cam.view_rect
		r = Rect2i(vr[0], vr[1], vr[2] - vr[0], vr[3] - vr[1])
	var box: SubViewportContainer = v.box
	box.position = Vector2(r.position)
	box.size = Vector2(r.size)
	var vp: SubViewport = v.viewport
	if vp.size != r.size:
		vp.size = r.size
	vp.msaa_3d = Viewport.MSAA_4X if aa > 1 else Viewport.MSAA_DISABLED
	var see_through := sky == null or sky.transparent
	vp.transparent_bg = see_through
	var env: Environment = v.env
	if not see_through:
		var c := sky.background_color
		env.background_color = Color8((c >> 16) & 255, (c >> 8) & 255, c & 255)
	var c3: Camera3D = v.camera
	if cam != null:
		# (its place and turn, a change of camera on its way, a timeline's camera, its viewOffset and a shake: _eye)
		var e := _eye(cam, self)
		c3.global_transform = Transform3D(Basis((e[1] as Quaternion).normalized()), e[0])
		if cam.orthographic:
			c3.projection = Camera3D.PROJECTION_ORTHOGONAL
			c3.size = maxf(0.001, e[4])
		else:
			c3.projection = Camera3D.PROJECTION_PERSPECTIVE
			c3.fov = clampf(e[2], 1, 179)
		c3.near = maxf(0.001, cam.near)
		c3.far = cam.far if cam.far > cam.near else 1e6
		# (what it follows from too near: not drawn by this camera, HZFollow3D)
		c3.cull_mask = (c3.cull_mask & ~LAYER_HIDDEN) if HZFollow3D.hides(cam) else (c3.cull_mask | LAYER_HIDDEN)
	else:
		# (no camera: HyperZebra's default view)
		var eye := default_eye
		c3.global_transform = Transform3D(Basis(HZNode3D.quat_look_at(eye, default_look)), eye)
		c3.projection = Camera3D.PROJECTION_PERSPECTIVE
		c3.fov = 50
		c3.near = 0.05
		c3.far = 1000
	# the sky round the camera, just inside its far plane, turned with nothing (Scene3DPart.placeSky)
	var sk: MeshInstance3D = v.sky
	sk.visible = _sky_mat != null and c3.projection == Camera3D.PROJECTION_PERSPECTIVE
	if sk.visible:
		if sk.material_override != _sky_mat:
			sk.material_override = _sky_mat
		var rad := maxf(c3.near * 4, c3.far * 0.9)
		sk.global_transform = Transform3D(Basis.from_scale(Vector3(rad, rad, rad)), c3.global_position)


# ---------------------------------------------------------------------------------------------- clicks (Scene3DPart, Pick3D)

## The last click on the card's 3D: the node it hit (null: none), the point and the face's normal there (null: none)
var click_node: HZNode3D = null
var click_point = null
var click_normal = null


## A camera's place on the card (its rect; the whole card when it has none)
func rect_of(cam: HZNode3D) -> Rect2i:
	if window == null and cam != null and not cam.view_rect.is_empty(): # (a scene3D window's camera covers all of it)
		var vr := cam.view_rect
		return Rect2i(vr[0], vr[1], vr[2] - vr[0], vr[3] - vr[1])
	return Rect2i(0, 0, _size.x, _size.y)


## Where a camera looks from and its turn as the picture is drawn ([place, turn, field of view, orthographic, ortho height];
## none: the default view): the card's main camera with a change of camera on its way (tween the camera), a timeline's
## camera, its viewOffset and the camera's shake (Scene3DPart.sceneMade), so a click, screenLoc3D and ray3D answer for the
## picture shown; another camera with its viewOffset (sceneFor). view: the view it is drawn in (null: the card's)
static func _eye(cam: HZNode3D, view: HZView3D = null) -> Array:
	if cam == null:
		return [default_eye, HZNode3D.quat_look_at(default_eye, default_look), 50.0, false, 4.0]
	var e := pose_of(cam)
	var v: HZView3D = view if view != null else HZ.view3d
	var main: bool = v != null and is_instance_valid(v) and v.camera() == cam
	if main:
		HZFollow3D.mix(v.blend, e)
	# (a timeline moving the camera: where it puts the camera drawn from, Camera3DTrack.apply)
	var cv = HZ.timelines.camera_of(cam) if HZ.timelines != null else null
	if cv != null:
		if cv.has("POSITION3D"):
			e[0] = Vector3(cv.POSITION3D[0], cv.POSITION3D[1], cv.POSITION3D[2])
		if cv.has("TURN3D"):
			e[1] = HZNode3D.turn_of(cv.TURN3D[0], cv.TURN3D[1], 0).normalized()
	HZFollow3D.offset(cam, e)
	if main and v.window == null and HZ.game != null and HZ.stack != null:
		var sh = HZ.game.shake_offset(false)
		if sh != null:
			HZFollow3D.shake(e, sh, HZ.stack.data.card_size.y)
	return e


## Where a camera node draws from, nothing added: [place, turn, field of view, orthographic, ortho height]
static func pose_of(cam: HZNode3D) -> Array:
	return [cam.world_position(), cam.world_rotation().normalized(), cam.field_of_view, cam.orthographic, cam.ortho_height]


## The picture the card's camera shows now, before a timeline's, the viewOffset and a shake (what a change of camera starts from)
static func picture_of(cam: HZNode3D) -> Array:
	var e := pose_of(cam)
	var v: HZView3D = HZ.view3d
	if v != null and is_instance_valid(v) and v.camera() == cam:
		HZFollow3D.mix(v.blend, e)
	return e


## The ray from a camera through a point of its view (px, py from its top left, pixel middles at +0.5; the view w × h):
## [origin, unit direction] (Pick3D.rayThrough)
func ray_through(cam: HZNode3D, px: float, py: float, w: int, h: int) -> Array:
	var e := _eye(cam, self)
	var aspect := float(w) / maxi(1, h)
	var nx := px / w * 2 - 1
	var ny := 1 - py / h * 2
	var q: Quaternion = e[1]
	if e[3]:
		var hh: float = e[4] / 2
		var ww := hh * aspect
		return [e[0] + q * Vector3(nx * ww, ny * hh, 0), (q * Vector3(0, 0, -1)).normalized()]
	var t := tan(deg_to_rad(e[2]) / 2)
	var d := q * Vector3(nx * t * aspect, ny * t, -1)
	return [e[0], Vector3(0, 0, -1) if d.length() == 0 else d.normalized()]


## Where a point of the space falls in a camera's view (pixels from its top left), or null behind the camera (Pick3D.project)
func project(cam: HZNode3D, p: Vector3, w: int, h: int) -> Variant:
	var e := _eye(cam, self)
	var aspect := float(w) / maxi(1, h)
	var v: Vector3 = (e[1] as Quaternion).inverse() * (p - e[0])
	var x := 0.0
	var y := 0.0
	if e[3]:
		var hh: float = e[4] / 2
		x = v.x / (hh * aspect)
		y = v.y / hh
	else:
		if -v.z <= 0:
			return null
		var t := tan(deg_to_rad(e[2]) / 2)
		x = v.x / (-v.z * t * aspect)
		y = v.y / (-v.z * t)
	return Vector2((x + 1) / 2 * w, (1 - y) / 2 * h)


## The ray through a card point: through the front camera whose rect has it; [] when none has
func ray_at(x: float, y: float) -> Array:
	var vs := views()
	for i in range(vs.size() - 1, -1, -1):
		var r := rect_of(vs[i])
		if x >= r.position.x and y >= r.position.y and x < r.end.x and y < r.end.y:
			return ray_through(vs[i], x - r.position.x, y - r.position.y, maxi(1, r.size.x), maxi(1, r.size.y))
	return []


## The nearest hit of a ray among the shown models one can click: {node, point, normal, distance}, or {}; with boards, the
## parts put in the 3D space too (Part3DPlace: {part, point, normal, distance, loc})
func cast(origin: Vector3, dir: Vector3, boards: bool = false) -> Dictionary:
	var best := cast_nodes(origin, dir)
	if boards:
		for part in _boards:
			if not is_instance_valid(part) or not part.is_visible_in_tree():
				continue
			var h: Dictionary = (_boards[part] as HZPlace3D).hit(part, origin, dir, self)
			if not h.is_empty() and h.distance < best.get("distance", INF):
				best = h
	return best


func cast_nodes(origin: Vector3, dir: Vector3) -> Dictionary:
	var best := {}
	for n in shown_nodes():
		if n.kind != HZNode3D.MODEL or not n.pickable or not n.is_shown():
			continue
		var h: Dictionary = n.cast_ray(origin, dir, best.get("distance", INF))
		if not h.is_empty():
			best = h
	return best


## What is under a card point (x, y: the pixel's middle): {node, point, normal, distance}, or {}
func pick(x: float, y: float) -> Dictionary:
	if not visible:
		return {}
	var ray := ray_at(x, y)
	return {} if ray.is_empty() else cast(ray[0], ray[1], true)


## A click hit this (pick's answer): clickNode3D, clickPoint3D and clickNormal3D give it
func note_click(h: Dictionary) -> void:
	click_node = h.get("node")
	click_point = h.get("point")
	click_normal = h.get("normal")


# ---------------------------------------------------------------------------------------------- the frame (Shading3DWgsl.frameUniform)

func _write_frame(nodes: Array) -> void:
	var u := PackedFloat32Array()
	u.resize(FRAME_VEC4S * 4)
	var amb_w := setting_world("ambientcolor")
	var ambk_w := setting_world("ambientintensity")
	var fog_w := setting_world("fog")
	var k: float = ambk_w.ambient_intensity if ambk_w != null else 0.25
	var ac: int = amb_w.ambient_color if amb_w != null else 0xffffffff
	var amb := Vector3(HZShading3D.lin(ac >> 16), HZShading3D.lin(ac >> 8), HZShading3D.lin(ac)) * k
	var fc: int = fog_w.fog_color if fog_w != null else 0
	var sk := _sky
	var sun_name := ""
	if sk != null and sk.sun != null:
		var sw := setting_world("sunlight3d")
		sun_name = sw.sun_light3d if sw != null else ""
	if sk != null:
		# (no ambient colour of its own: the sky's)
		if fog_w != null and fog_w.fog_sky:
			fc = sk.fog
		if window == null and (amb_w == null or not ("ambientcolor" in amb_w.own)):
			var a := HZSky3D.mix_colour(sk.ambient, 0xC8C8C8, 0.5)
			amb = Vector3(HZShading3D.lin(a >> 16), HZShading3D.lin(a >> 8), HZShading3D.lin(a)) * k
	scene_ambient = amb
	u[24] = amb.x
	u[25] = amb.y
	u[26] = amb.z
	var fogged := fog_w != null and fog_w.fog_far > fog_w.fog_near
	u[27] = 1.0 if fogged else 0.0
	if fog_w != null:
		u[28] = HZShading3D.lin(fc >> 16)
		u[29] = HZShading3D.lin(fc >> 8)
		u[30] = HZShading3D.lin(fc)
		u[32] = fog_w.fog_near
		u[33] = fog_w.fog_far
	# the lights: the shown ones in the nodes' order, the sky's sun, else a sun from above (Scene3DPart.sceneMade,
	# Shading3D.Lights)
	var lights := []
	var directional := false
	for n in nodes:
		if n.kind != HZNode3D.LIGHT or not n.is_shown():
			continue
		var l := {"type": 2 if n.spot_light else 1 if n.point_light else 0, "dir": n.world_rotation() * Vector3(0, 0, -1),
			"pos": n.world_position(), "range": n.light_range, "cos_outer": 0.0, "cos_inner": 0.0, "shadows": n.shadows,
			"outer": clampf(deg_to_rad(n.outer_cone), 0.001, PI / 2)}
		var lc: int = n.drawn_light_color()
		l.rad = Vector3(HZShading3D.lin(lc >> 16), HZShading3D.lin(lc >> 8), HZShading3D.lin(lc)) * n.drawn_intensity()
		if l.type == 2:
			var outer := clampf(deg_to_rad(n.outer_cone), 0.001, PI / 2)
			var inner := clampf(deg_to_rad(n.inner_cone), 0, outer)
			l.cos_outer = cos(outer)
			l.cos_inner = cos(inner)
		if sun_name != "" and n.hz_name.to_lower() == sun_name.to_lower() and not n.point_light:
			# the sky's sun (sunLight3D)
			l.dir = -(sk.sun as Vector3)
			l.rad = sk.sun_color * n.drawn_intensity() * sk.sun_intensity
		if l.type == 0:
			directional = true
		lights.append(l)
	if sk != null and sk.sun != null and sun_name == "" and not directional:
		# a sky with a sun and no light named to follow it: its sun lights the scene unless a directional light of the
		# author's does (3D-MODELER-SPEC-ja.md §3.1)
		lights.append({"type": 0, "dir": -(sk.sun as Vector3), "pos": Vector3.ZERO, "rad": sk.sun_color * maxf(0.05, sk.sun_intensity),
			"range": 0.0, "cos_outer": 0.0, "cos_inner": 0.0})
	if lights.is_empty() and window == null:
		# a card's world with no light of its own: a sun from above, as a new scene has (3D-BASIC-SPEC-ja.md §4.1), under a
		# sky with a sun from there (a scene3D window has none: Scene3DPart.sceneMade)
		var l := {"type": 0, "dir": HZNode3D.quat_from_euler(-50, 30, 0) * Vector3(0, 0, -1), "pos": Vector3.ZERO, "rad": Vector3.ONE,
			"range": 0.0, "cos_outer": 0.0, "cos_inner": 0.0}
		if sk != null and sk.sun != null:
			l.dir = -(sk.sun as Vector3)
			l.rad = sk.sun_color * maxf(0.05, sk.sun_intensity)
		lights.append(l)
	scene_lights = lights
	var count := mini(MAX_LIGHTS, lights.size())
	u[23] = count
	# the shadow views (Shading3D.Lights): a directional light's fitted round the casters, a spot light's from it
	var views := []
	for i in count:
		var l: Dictionary = lights[i]
		l.slot = -1
		# (a window draws no shadows yet: the shadow maps are the card's)
		if not l.get("shadows", false) or views.size() >= MAX_SHADOW_VIEWS or window != null:
			continue
		var sv = null
		if l.type == 0:
			sv = _fit_shadow(nodes, l.dir)
		elif l.type == 2:
			var f := _caster_far(nodes, l.pos, l.range)
			if f > 0:
				var fov := minf(170, rad_to_deg(2 * minf(PI / 2, l.outer)) + 4)
				sv = _perspective_view(l.pos, l.dir, fov, maxf(0.02, f / 4000), f)
		if sv != null:
			l.slot = views.size()
			views.append(sv)
	for s in views.size():
		var vp: Projection = views[s].vp
		var at := (SHADOW_AT + 4 * s) * 4
		for c in 4:
			var col: Vector4 = vp[c]
			u[at + c * 4] = col.x
			u[at + c * 4 + 1] = col.y
			u[at + c * 4 + 2] = col.z
			u[at + c * 4 + 3] = col.w
		var pa := (VIEW_PARAMS + s) * 4
		u[pa] = 1.0 if views[s].persp else 0.0
		u[pa + 1] = views[s].near
		u[pa + 2] = views[s].far
	var sp := SHADOW_PARAMS * 4
	u[sp] = views.size()
	u[sp + 1] = 1.0 / SHADOW_SIZE
	u[sp + 2] = SHADOW_BIAS
	u[sp + 3] = SHADOW_SLOPE
	u[sp + 4] = 1
	u[sp + 5] = PERSPECTIVE_BIAS
	u[sp + 6] = PERSPECTIVE_SLOPE
	_fit_shadow_views(views)
	for i in count:
		var o := (9 + i * 4) * 4
		var l: Dictionary = lights[i]
		var type: int = l.type
		var dir: Vector3 = l.dir
		var vec: Vector3 = l.pos
		if type == 0:
			var d := -dir
			vec = d.normalized() if d.length() > 0 else Vector3(0, 1, 0)
		var rad: Vector3 = l.rad
		u[o] = vec.x
		u[o + 1] = vec.y
		u[o + 2] = vec.z
		u[o + 3] = type
		u[o + 4] = rad.x
		u[o + 5] = rad.y
		u[o + 6] = rad.z
		u[o + 7] = l.range
		if type == 2:
			var sd := dir.normalized() if dir.length() > 0 else Vector3(0, -1, 0)
			u[o + 8] = sd.x
			u[o + 9] = sd.y
			u[o + 10] = sd.z
			u[o + 11] = l.cos_outer
			u[o + 12] = l.cos_inner
		u[o + 13] = l.get("slot", -1)
		u[o + 14] = 1 if l.get("slot", -1) >= 0 else 0
	var lk := LOOK_AT * 4
	u[lk] = look.mul[0]
	u[lk + 1] = look.mul[1]
	u[lk + 2] = look.mul[2]
	u[lk + 3] = 1.0 if look.filmic else 0.0
	u[lk + 4] = look.contrast
	u[lk + 5] = look.saturation
	u[lk + 6] = look.vignette
	u[lk + 7] = fmod(HZWorld3D.clock(), 100000.0)
	u[lk + 8] = look.sky[0]
	u[lk + 9] = look.sky[1]
	u[lk + 10] = look.sky[2]
	u[lk + 11] = _size.x
	u[lk + 12] = look.ground[0]
	u[lk + 13] = look.ground[1]
	u[lk + 14] = look.ground[2]
	u[lk + 15] = _size.y
	# (its row of the frame: the card's 0, a window's its own)
	var at0 := frame_row * FRAME_VEC4S * 4
	for i in u.size():
		_frame_data[at0 + i] = u[i]
	_frame.set_data(FRAME_VEC4S, FRAME_ROWS, false, Image.FORMAT_RGBAF, _frame_data.to_byte_array())
	_frame_tex.update(_frame)


# ---------------------------------------------------------------------------------------------- shadows (Shading3D)

## The world box of each shown model's meshes: [[lo, hi, casts], …]
static func _boxes(nodes: Array) -> Array:
	var out := []
	for n in nodes:
		if n.kind != HZNode3D.MODEL or not n.is_shown() or n._visual == null:
			continue
		var lo := Vector3(INF, INF, INF)
		var hi := -lo
		var geoms: Array = n._visual.find_children("*", "GeometryInstance3D", true, false)
		if n._visual is GeometryInstance3D:
			geoms.append(n._visual)
		for gi in geoms:
			var b: AABB = gi.get_aabb()
			if b.size == Vector3.ZERO and b.position == Vector3.ZERO:
				continue
			var t: Transform3D = gi.global_transform
			for k in 8:
				var p := t * b.get_endpoint(k)
				lo = lo.min(p)
				hi = hi.max(p)
		if lo.x <= hi.x:
			out.append([lo, hi, n.casts_shadow])
	return out


## A directional light's shadow view (Shading3D.fitShadow): orthographic along the light, round the sphere that holds every
## shown model's box; null when nothing casts
static func _fit_shadow(nodes: Array, dir: Vector3) -> Variant:
	var lo := Vector3(INF, INF, INF)
	var hi := -lo
	var any := false
	for b in _boxes(nodes):
		lo = lo.min(b[0])
		hi = hi.max(b[1])
		if b[2]:
			any = true
	if not any or dir.length() == 0:
		return null
	var c := (lo + hi) / 2
	var r := (hi - lo).length() / 2 * 1.02 + 1e-3
	var d := dir.normalized()
	var eye := c - d * r * 2
	var view := Transform3D(Basis(HZNode3D.quat_look_at(eye, c)), eye)
	var near := r
	var far := 3 * r
	var proj := Projection(Vector4(1 / r, 0, 0, 0), Vector4(0, 1 / r, 0, 0), Vector4(0, 0, 1 / (near - far), 0),
		Vector4(0, 0, near / (near - far), 1))
	return {"vp": proj * Projection(view.affine_inverse()), "persp": false, "near": near, "far": far, "view": view, "size": 2 * r}


## How far a spot light's view must reach (Shading3D.casterFar): to the farthest caster's box, its range when nearer; 0 none
static func _caster_far(nodes: Array, pos: Vector3, rng: float) -> float:
	var far := 0.0
	for b in _boxes(nodes):
		if not b[2]:
			continue
		for k in 8:
			var p := Vector3(b[1].x if k & 1 else b[0].x, b[1].y if k & 2 else b[0].y, b[1].z if k & 4 else b[0].z)
			far = maxf(far, p.distance_to(pos))
	if far <= 0:
		return 0.0
	far = far * 1.05 + 0.1
	return minf(far, rng) if rng > 0 else far


## A perspective shadow view from pos along dir (square, fov degrees: Shading3D.perspectiveView)
static func _perspective_view(pos: Vector3, dir: Vector3, fov: float, near: float, far: float) -> Dictionary:
	var view := Transform3D(Basis(HZNode3D.quat_look_at(pos, pos + dir)), pos)
	var f := 1.0 / tan(deg_to_rad(fov) / 2)
	var proj := Projection(Vector4(f, 0, 0, 0), Vector4(0, f, 0, 0), Vector4(0, 0, far / (near - far), -1),
		Vector4(0, 0, near * far / (near - far), 0))
	return {"vp": proj * Projection(view.affine_inverse()), "persp": true, "near": near, "far": far, "view": view, "fov": fov}


## A viewport for each shadow view: its camera where the light's view is, seeing the casters and its own layer (the
## shader then draws depths); the others stopped
func _fit_shadow_views(views: Array) -> void:
	var grew := _shadow_vps.size() < views.size()
	while _shadow_vps.size() < views.size():
		var i := _shadow_vps.size()
		var vp := SubViewport.new()
		vp.world_3d = _world_3d()
		vp.size = Vector2i(SHADOW_SIZE, SHADOW_SIZE)
		vp.msaa_3d = Viewport.MSAA_DISABLED
		vp.handle_input_locally = false
		vp.gui_disable_input = true
		var cam := Camera3D.new()
		cam.current = true
		cam.cull_mask = LAYER_CASTER | (1 << (SHADOW_LAYER + i))
		var env := Environment.new()
		env.background_mode = Environment.BG_COLOR
		env.background_color = Color(1, 1, 1)
		env.tonemap_mode = Environment.TONE_MAPPER_LINEAR
		env.ambient_light_source = Environment.AMBIENT_SOURCE_DISABLED
		env.reflected_light_source = Environment.REFLECTION_SOURCE_DISABLED
		cam.environment = env
		vp.add_child(cam)
		add_child(vp)
		move_child(vp, 0)
		_shadow_vps.append({"viewport": vp, "camera": cam})
		RenderingServer.global_shader_parameter_set(StringName("hz_shadow%d" % i), vp.get_texture())
	if grew:
		_order_viewports()
	for i in _shadow_vps.size():
		var vp: SubViewport = _shadow_vps[i].viewport
		if i >= views.size():
			vp.render_target_update_mode = SubViewport.UPDATE_DISABLED
			continue
		vp.render_target_update_mode = SubViewport.UPDATE_ALWAYS
		var cam: Camera3D = _shadow_vps[i].camera
		var v: Dictionary = views[i]
		cam.global_transform = v.view
		if v.persp:
			cam.projection = Camera3D.PROJECTION_PERSPECTIVE
			cam.fov = v.fov
			cam.near = v.near
			cam.far = v.far
		else:
			cam.projection = Camera3D.PROJECTION_ORTHOGONAL
			cam.size = v.size
			cam.near = 0.01
			cam.far = v.far + v.size


## Godot draws viewports that are siblings in the order they came into the tree: the shadow views first, then each view and
## after it its post stages, so that each reads what was drawn in this frame (not the one before)
func _order_viewports() -> void:
	for v in _views:
		var vp: SubViewport = v.viewport
		var box: Node = v.box
		box.remove_child(vp)
		box.add_child(vp)
		for st in v.get("post", []):
			remove_child(st.viewport)
			add_child(st.viewport)


# ---------------------------------------------------------------------------------------------- after the 3D (Post3D)

## The stack's bloom3D on a view's picture (Post3D.bloom, in card pixels): what is brighter than the threshold, past it in
## proportion, taken at a smaller size (a block a pixel), blurred by three box blurs across and down (one kernel here, the
## three boxes' together), grown back (bilinear) and laid over the picture as a screen, in stages a viewport each. A view
## its own (HyperZebra blooms the card's views together). Paper and dither are not drawn yet.
func _set_post(v: Dictionary) -> void:
	var l: HZLook3D = HZ.drawn_look3d if HZ.drawn_look3d != null else HZ.look3d
	var box: SubViewportContainer = v.box
	if l == null or l.bloom <= 0:
		if box.material != null:
			box.material = null
		for st in v.get("post", []):
			(st.viewport as SubViewport).render_target_update_mode = SubViewport.UPDATE_DISABLED
		return
	var vp: SubViewport = v.viewport
	var w := vp.size.x
	var h := vp.size.y
	var radius := l.bloom_radius
	var ds := maxi(1, roundi(radius / 6))
	var bw := (w + ds - 1) / ds
	var bh := (h + ds - 1) / ds
	var sigma := maxf(0.5, radius / ds / 2)
	var half := mini(10, maxi(1, roundi(sqrt(12 * sigma * sigma / 3 + 1))) / 2)
	if not v.has("post"):
		var stages := []
		for kind in ["pick", "blur", "blur"]:
			var sv := SubViewport.new()
			sv.disable_3d = true
			sv.handle_input_locally = false
			sv.gui_disable_input = true
			var rect := ColorRect.new()
			var sm := ShaderMaterial.new()
			sm.shader = _post_shader(kind)
			rect.material = sm
			sv.add_child(rect)
			add_child(sv)
			stages.append({"viewport": sv, "rect": rect, "mat": sm})
		v.post = stages
		var cm := ShaderMaterial.new()
		cm.shader = _post_shader("compose")
		v.compose = cm
	var bsize := Vector2i(bw, bh)
	for st in v.post:
		var sv: SubViewport = st.viewport
		sv.render_target_update_mode = SubViewport.UPDATE_ALWAYS
		if sv.size != bsize:
			sv.size = bsize
		(st.rect as ColorRect).size = Vector2(bsize)
	var pick: ShaderMaterial = v.post[0].mat
	pick.set_shader_parameter("src", vp.get_texture())
	pick.set_shader_parameter("src_size", Vector2(w, h))
	pick.set_shader_parameter("bsize", Vector2(bsize))
	pick.set_shader_parameter("ds", ds)
	pick.set_shader_parameter("threshold", l.bloom_threshold)
	var weights := _box3(half)
	for k in 2:
		var bm: ShaderMaterial = v.post[1 + k].mat
		bm.set_shader_parameter("src", (v.post[k].viewport as SubViewport).get_texture())
		bm.set_shader_parameter("size", Vector2(bsize))
		bm.set_shader_parameter("reach", 3 * half)
		bm.set_shader_parameter("down", k == 1)
		bm.set_shader_parameter("weights", weights)
	var cm: ShaderMaterial = v.compose
	cm.set_shader_parameter("glow", (v.post[2].viewport as SubViewport).get_texture())
	cm.set_shader_parameter("glow_scale", Vector2(float(w) / (ds * bw), float(h) / (ds * bh)))
	cm.set_shader_parameter("strength", l.bloom)
	if box.material != cm:
		box.material = cm


## Three box blurs (2·half + 1 wide) as one kernel: its weights, 6·half + 1 of them
static func _box3(half: int) -> PackedFloat32Array:
	var m := 2 * half + 1
	var k := PackedFloat32Array([1.0])
	for p in 3:
		var nk := PackedFloat32Array()
		nk.resize(k.size() + m - 1)
		for i in k.size():
			for j in m:
				nk[i + j] += k[i]
		k = nk
	var all := float(m * m * m)
	var out := PackedFloat32Array()
	out.resize(64)
	for i in k.size():
		out[i] = k[i] / all
	return out


static var _post_shaders := {}


static func _post_shader(kind: String) -> Shader:
	if not _post_shaders.has(kind):
		var sh := Shader.new()
		sh.code = {"pick": POST_PICK, "blur": POST_BLUR, "compose": POST_COMPOSE}[kind]
		_post_shaders[kind] = sh
	return _post_shaders[kind]


## the bright part of a block of ds × ds pixels (Post3D.bloom)
const POST_PICK := """shader_type canvas_item;
render_mode unshaded, blend_disabled;
uniform sampler2D src : filter_nearest, repeat_disable;
uniform vec2 src_size = vec2(1.0);
uniform vec2 bsize = vec2(1.0);
uniform int ds = 1;
uniform float threshold = 0.7;
void fragment() {
	ivec2 b = ivec2(floor(UV * bsize));
	int x0 = b.x * ds;
	int y0 = b.y * ds;
	int x1 = min(int(src_size.x), x0 + ds);
	int y1 = min(int(src_size.y), y0 + ds);
	float knee = max(1e-3, 1.0 - threshold);
	vec3 s = vec3(0.0);
	for (int y = y0; y < y1; y++) {
		for (int x = x0; x < x1; x++) {
			vec4 p = texture(src, (vec2(float(x), float(y)) + 0.5) / src_size);
			float k = (max(p.r, max(p.g, p.b)) - threshold) / knee;
			if (p.a > 0.0 && k > 0.0) {
				s += p.rgb * (min(1.0, k) * p.a);
			}
		}
	}
	COLOR = vec4(s / max(1.0, float((x1 - x0) * (y1 - y0))), 1.0);
}
"""

## across (down: down) by the three boxes' kernel, the ends held (Post3D.boxLine)
const POST_BLUR := """shader_type canvas_item;
render_mode unshaded, blend_disabled;
uniform sampler2D src : filter_nearest, repeat_disable;
uniform vec2 size = vec2(1.0);
uniform int reach = 0;
uniform bool down = false;
uniform float weights[64];
void fragment() {
	ivec2 p = ivec2(floor(UV * size));
	ivec2 hi = ivec2(size) - 1;
	vec3 s = vec3(0.0);
	for (int d = -reach; d <= reach; d++) {
		ivec2 q = clamp(p + (down ? ivec2(0, d) : ivec2(d, 0)), ivec2(0), hi);
		s += texture(src, (vec2(q) + 0.5) / size).rgb * weights[d + reach];
	}
	COLOR = vec4(s, 1.0);
}
"""

## the glow grown back and laid over the picture as a screen (premultiplied: over see-through parts it is seen over the card)
const POST_COMPOSE := """shader_type canvas_item;
uniform sampler2D glow : filter_linear, repeat_disable;
uniform vec2 glow_scale = vec2(1.0);
uniform float strength = 0.0;
void fragment() {
	vec4 p = texture(TEXTURE, UV);
	vec3 g = strength * texture(glow, UV * glow_scale).rgb;
	if (g.r > 0.002 || g.g > 0.002 || g.b > 0.002) {
		g = min(g, vec3(1.0));
		vec3 pc = p.rgb * p.a;
		float ga = max(g.r, max(g.g, g.b));
		float oa = p.a + ga - p.a * ga;
		if (oa > 0.0) {
			p = vec4((pc + g - pc * g) / oa, oa);
		}
	}
	COLOR = p;
}
"""


# ---------------------------------------------------------------------------------------------- parts in the 3D space

## the parts shown on boards (Part3DPlace) and their places
var _boards := {}


## The card's pixels a metre (pixelsPerMeter, the card's or its background's)
func pixels_per_meter() -> float:
	var w := setting_world("pixelspermeter")
	return w.pixels_per_meter if w != null else 100.0


func card_size() -> Vector2i:
	return _size


## The card's and its background's parts whose space3D is world drawn on their boards; the others back on the card
func _place_parts(shown: bool) -> void:
	var now := {}
	if shown:
		for owner in [card, bg]:
			if owner == null:
				continue
			for p in owner.get_children():
				if p is HZPart and HZPlace3D.takes(p):
					var q := HZPlace3D.of(p)
					if q != null:
						now[p] = q
	for p in _boards:
		if not now.has(p) or now[p] != _boards[p]:
			(_boards[p] as HZPlace3D).release(p)
	var made := false
	for p in now:
		if (now[p] as HZPlace3D).draw(self, p):
			made = true
	_boards = now
	if made:
		_order_viewports()


## A part back on the screen (space3D screen)
func release_board(part: Control, q: HZPlace3D) -> void:
	q.release(part)
	_boards.erase(part)
