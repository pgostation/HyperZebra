class_name HZPlace3D
extends RefCounted
## A button, field or shape put in the card's 3D space (HyperZebra's Part3DPlace, 3D-BASIC-SPEC-ja.md §4.6;
## GODOT-INTEROP-SPEC-ja.md §6): space3D world makes the part a board there. The part is drawn as on the card, into a
## SubViewport of its own (its canvas item is put under the viewport's canvas, so it draws there and not on the card), and
## the viewport's picture is on a quad the size of its rect at the card's pixelsPerMeter, facing +Z, placed by position3D /
## rotation3D / scale3D (a billboard turned as the camera is). It keeps its rect: a ray that hits the board is the point of
## the rect it hits, and the part takes the click there (HZView3D.pick). Typing into a field on a board is not in Godot yet.

const PROPERTIES := ["space3d", "position3d", "rotation3d", "scale3d", "billboard", "lit3d", "castsshadow"]

## the board's centre (null: not placed yet, 0,1,0)
var position = null
var rotation := Quaternion.IDENTITY
var scale := Vector3.ONE
var billboard := false
var lit := false
var casts_shadow := false

# ---- drawn (HZView3D)
var viewport: SubViewport = null
var board: MeshInstance3D = null
var material: ShaderMaterial = null
var _mesh_key := Vector2.ZERO
var _mat_key := ""
var _filter := Control.MOUSE_FILTER_STOP
## the board's half size (metres) and pixels a metre, as last drawn
var half := Vector2.ONE
var ppm := 100.0


## The parts that can be put in 3D: buttons, fields and shapes
static func takes(o: Object) -> bool:
	return o is HZButton or o is HZField or o is HZShape


## The part's place in the 3D space, or null when it is on the screen (as the stack keeps it: its <place3d>, read once)
static func of(part: Control) -> HZPlace3D:
	if not part.has_meta("hz_place3d_read"):
		part.set_meta("hz_place3d_read", true)
		var q := _read(str(part.get_meta("hz", "")))
		if q != null:
			part.set_meta("hz_place3d", q)
	return part.get_meta("hz_place3d") if part.has_meta("hz_place3d") else null


## The <place3d …> of a part's text (Part3DPlace.readXML), or null
static func _read(xml: String) -> HZPlace3D:
	var re := RegEx.create_from_string("<place3d\\b([^>]*)>")
	var m := re.search(xml)
	if m == null:
		return null
	var attrs := {}
	for a in RegEx.create_from_string("(\\w+)=\"([^\"]*)\"").search_all(m.get_string(1)):
		attrs[a.get_string(1)] = a.get_string(2)
	var q := HZPlace3D.new()
	var f = HZNode3D.numbers(str(attrs.get("position", "")))
	if f != null and f.size() == 3:
		q.position = Vector3(f[0], f[1], f[2])
	f = HZNode3D.numbers(str(attrs.get("rotation", "")))
	if f != null and f.size() == 4:
		q.rotation = Quaternion(f[0], f[1], f[2], f[3]).normalized()
	f = HZNode3D.numbers(str(attrs.get("scale", "")))
	if f != null and f.size() == 3:
		q.scale = Vector3(f[0], f[1], f[2])
	q.billboard = attrs.get("billboard", "") == "true"
	q.lit = attrs.get("lit", "") == "true"
	q.casts_shadow = attrs.get("castsShadow", "") == "true"
	return q


# ---------------------------------------------------------------------------------------------- properties

## A property of a part's place (Part3DPlace.property), or null when it is not one of them
static func property(part: Control, p: String) -> Variant:
	if not (p in PROPERTIES) or not takes(part):
		return null
	var q := of(part)
	match p:
		"space3d":
			return "screen" if q == null else "world"
		"position3d":
			return "" if q == null or q.position == null else HZNode3D.vnums(q.position)
		"rotation3d":
			return "" if q == null else HZNode3D.vnums(HZNode3D.euler_from_quat(q.rotation))
		"scale3d":
			return "" if q == null else HZNode3D.vnums(q.scale)
		"billboard":
			return str(q != null and q.billboard)
		"lit3d":
			return str(q != null and q.lit)
		"castsshadow":
			return str(q != null and q.casts_shadow)
	return null


## Sets a property of a part's place (Part3DPlace.setProperty): "" when done, null when it is not one, else the error's text
static func set_property(view: HZView3D, part: Control, p: String, value: String) -> Variant:
	if not (p in PROPERTIES) or not takes(part):
		return null
	var v := value.strip_edges()
	var q := of(part)
	if p == "space3d":
		if v.to_lower() == "screen":
			if q != null:
				part.remove_meta("hz_place3d")
				if view != null:
					view.release_board(part, q)
				if part is HZButton:
					part._blend()
			return ""
		if v.to_lower() != "world":
			return HZ._t("space3D must be screen or world", "space3D は screen か world です")
		if q == null:
			q = HZPlace3D.new()
			part.set_meta("hz_place3d", q)
			q._place_as_seen(view, part)
			if part is HZButton:
				part._blend()
		return ""
	if q == null:
		return HZ._t("Set the space3D of the part to world first", "先に部品の space3D を world にしてください")
	match p:
		"position3d":
			var f = HZNode3D.numbers(v)
			if f == null or f.size() != 3:
				return HZNode3D._need(p, 3)
			q.position = Vector3(_f32(f[0]), _f32(f[1]), _f32(f[2]))
		"rotation3d":
			var f = HZNode3D.numbers(v)
			if f == null or f.size() != 3:
				return HZNode3D._need(p, 3)
			q.rotation = HZNode3D.quat_from_euler(_f32(f[0]), _f32(f[1]), _f32(f[2]))
		"scale3d":
			var f = HZNode3D.numbers(v)
			if f != null and f.size() == 1:
				q.scale = Vector3(_f32(f[0]), _f32(f[0]), _f32(f[0]))
			elif f == null or f.size() != 3:
				return HZNode3D._need(p, 3)
			else:
				q.scale = Vector3(_f32(f[0]), _f32(f[1]), _f32(f[2]))
		"billboard", "lit3d", "castsshadow":
			var b = HZNode3D.truth(v)
			if b == null:
				return HZNode3D._need_bool(p)
			if p == "billboard":
				q.billboard = b
			elif p == "lit3d":
				q.lit = b
			else:
				q.casts_shadow = b
	return ""


static func _f32(v: float) -> float:
	return HZPresets3D.f32(v)


## Put where the card's camera sees it as it was on the screen: its centre on the ray through it, at the distance its size
## stays (perspective), facing the camera (Part3DPlace.placeAsSeen)
func _place_as_seen(view: HZView3D, part: Control) -> void:
	if view == null:
		position = Vector3(0, 1, 0)
		return
	var cam := view.camera()
	var e := HZView3D._eye(cam)
	var ppm_now := view.pixels_per_meter()
	var cw := maxi(1, view.card_size().x)
	var ch := maxi(1, view.card_size().y)
	var ray := view.ray_through(cam, part.position.x + part.size.x / 2.0, part.position.y + part.size.y / 2.0, cw, ch)
	var fwd: Vector3 = (e[1] as Quaternion) * Vector3(0, 0, -1)
	var along := 2.0
	if not e[3]:
		along = (ch / 2.0) / (ppm_now * tan(deg_to_rad(e[2]) / 2))
	var cosv := maxf(0.2, (ray[1] as Vector3).dot(fwd))
	var d := along / cosv
	position = ray[0] + ray[1] * d
	rotation = e[1]


# ---------------------------------------------------------------------------------------------- drawing

## Draws the part on its board (made the first time): its picture, the quad's size and place, its material in the look
## (true when a viewport was made: HZView3D orders its viewports again)
func draw(view: HZView3D, part: Control) -> bool:
	var made := false
	var w := maxi(1, int(round(part.size.x)))
	var h := maxi(1, int(round(part.size.y)))
	if viewport == null:
		viewport = SubViewport.new()
		viewport.transparent_bg = true
		viewport.disable_3d = true
		viewport.handle_input_locally = false
		viewport.gui_disable_input = true
		viewport.render_target_update_mode = SubViewport.UPDATE_ALWAYS
		view.add_child(viewport)
		board = MeshInstance3D.new()
		board.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		view.add_child(board)
		_filter = part.mouse_filter
		made = true
	if viewport.size != Vector2i(w, h):
		viewport.size = Vector2i(w, h)
	viewport.canvas_transform = Transform2D(0, -part.position)
	# (drawn in the viewport, not on the card; clicks come by the ray)
	RenderingServer.canvas_item_set_parent(part.get_canvas_item(), viewport.find_world_2d().canvas)
	part.mouse_filter = Control.MOUSE_FILTER_IGNORE
	ppm = view.pixels_per_meter()
	half = Vector2(w / ppm / 2, h / ppm / 2)
	if _mesh_key != half:
		board.mesh = _quad(half)
		_mesh_key = half
	var key := str(view.look.get_instance_id()) + "|" + str(lit)
	if key != _mat_key:
		var m := HZShading3D.Mat.new()
		m.base_texture = HZShading3D.texture(viewport.get_texture(), true, false)
		m.unlit = not lit
		m.double_sided = true
		m.blend = true
		if material == null:
			material = HZShading3D.material(view.look, m)
		else:
			HZShading3D.update(material, view.look, m)
		board.material_override = material
		_mat_key = key
	board.layers = HZView3D.LAYER_CASTER if casts_shadow else HZView3D.LAYER_PLAIN
	board.visible = part.is_visible_in_tree()
	board.global_transform = world(view)
	return made


## The board's place: position3D, rotation3D (a billboard: the camera's), scale3D (Part3DPlace.world)
func world(view: HZView3D) -> Transform3D:
	var r: Quaternion = HZView3D._eye(view.camera())[1] if billboard else rotation
	var p: Vector3 = Vector3(0, 1, 0) if position == null else position
	return Transform3D(Basis(r.normalized()) * Basis.from_scale(scale), p)


## The quad: centred, facing +Z, the picture's top left at the top left (Part3DPlace.mesh)
static func _quad(hs: Vector2) -> ArrayMesh:
	var a := []
	a.resize(Mesh.ARRAY_MAX)
	a[Mesh.ARRAY_VERTEX] = PackedVector3Array([Vector3(-hs.x, -hs.y, 0), Vector3(hs.x, -hs.y, 0), Vector3(hs.x, hs.y, 0), Vector3(-hs.x, hs.y, 0)])
	a[Mesh.ARRAY_NORMAL] = PackedVector3Array([Vector3(0, 0, 1), Vector3(0, 0, 1), Vector3(0, 0, 1), Vector3(0, 0, 1)])
	a[Mesh.ARRAY_TANGENT] = PackedFloat32Array([1, 0, 0, 1, 1, 0, 0, 1, 1, 0, 0, 1, 1, 0, 0, 1])
	a[Mesh.ARRAY_TEX_UV] = PackedVector2Array([Vector2(0, 1), Vector2(1, 1), Vector2(1, 0), Vector2(0, 0)])
	# (Godot's front faces turn the other way from HyperZebra's: both sides are drawn all the same)
	a[Mesh.ARRAY_INDEX] = PackedInt32Array([0, 2, 1, 0, 3, 2])
	var m := ArrayMesh.new()
	m.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, a)
	return m


## Back on the card: drawn there again, clicked there again; the viewport and board gone
func release(part: Control) -> void:
	if is_instance_valid(part) and part.is_inside_tree():
		var up := part.get_parent() as CanvasItem
		if up != null:
			RenderingServer.canvas_item_set_parent(part.get_canvas_item(), up.get_canvas_item())
		part.mouse_filter = _filter
	if viewport != null:
		viewport.queue_free()
		viewport = null
	if board != null:
		board.queue_free()
		board = null
	_mesh_key = Vector2.ZERO
	_mat_key = ""
	material = null


## Where a ray meets the board: {part, point, normal, distance, loc (the card point of its rect)}, or {} (Part3DPlace.rectPoint)
func hit(part: Control, origin: Vector3, dir: Vector3, view: HZView3D) -> Dictionary:
	if board == null or not board.visible:
		return {}
	var t := world(view)
	var inv := t.affine_inverse()
	var a := inv * origin
	var b := inv * (origin + dir)
	var dz := b.z - a.z
	if absf(dz) < 1e-7:
		return {}
	var k := -a.z / dz
	if k < 0:
		return {}
	var l := a + (b - a) * k
	if l.x < -half.x - 1e-4 or l.x > half.x + 1e-4 or l.y < -half.y - 1e-4 or l.y > half.y + 1e-4:
		return {}
	var wp := t * l
	var px := int(floor((l.x + half.x) * ppm))
	var py := int(floor((half.y - l.y) * ppm))
	var w := maxi(1, int(round(part.size.x)))
	var h := maxi(1, int(round(part.size.y)))
	var loc := Vector2(part.position.x + clampi(px, 0, w - 1), part.position.y + clampi(py, 0, h - 1))
	return {"part": part, "point": wp, "normal": (t.basis * Vector3(0, 0, 1)).normalized(), "distance": (wp - origin).length(), "loc": loc}
