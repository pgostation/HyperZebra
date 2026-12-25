class_name HZWords3D
extends RefCounted
## The 3D functions (HyperZebra's Scene3DWords, 3D-BASIC-SPEC-ja.md §4.4; 3D-RPG-SAMPLE-SPEC-ja.md §4.1), called after the
## stack's own handlers: clickNode3D(), clickPoint3D(), clickNormal3D(); screenLoc3D(x,y,z), ray3D(h,v), rayCast3D(ox,oy,oz,
## dx,dy,dz); walkPoint3D(x,y,z [,radius]), walkPath3D(model, x,y,z), distance3D(a, b), nodesNear3D(a, r [,nameStart]),
## height3D(x, z [,model]), rooms3D(model), bounds3D(model). The
## card's 3D space is the one meant (a scene3D window's name after the numbers is not in Godot yet).

const FUNCTIONS := ["clicknode3d", "clickpoint3d", "clicknormal3d", "screenloc3d", "ray3d", "raycast3d", "texturefromimagedata3d",
	"raycastbody3d", "spherecastbody3d", "bodiesnear3d", "bodiesin3d", "presets3d", "height3d", "bounds3d", "rooms3d",
	"walkpoint3d", "walkpath3d", "distance3d", "nodesnear3d", "shaders3d", "cameravector3d"]


static func handles(lower: String) -> bool:
	return lower in FUNCTIONS


## A function's value, or [error text]
static func run(hz, lower: String, args: Array) -> Variant:
	var params := []
	for a in args:
		params.append(hz.str_of(a))
	var view: HZView3D = hz.view3d
	match lower:
		"clicknode3d":
			var n = view.click_node
			return "" if n == null or not is_instance_valid(n) or not n.is_inside_tree() else hz.node_long_id(n)
		"clickpoint3d":
			return "" if view.click_point == null else HZNode3D.vnums(view.click_point)
		"clicknormal3d":
			return "" if view.click_normal == null else HZNode3D.vnums(view.click_normal)
		"walkpoint3d":
			if params.size() < 3:
				return [_t2("Use walkPoint3D(x, y, z [, radius])", "walkPoint3D(x, y, z [, radius]) と書きます")]
			var p = _numbers("walkPoint3D", params, 3)
			if p is String:
				return [p]
			var used := _number_params(params, 3)
			var r := 0.3
			if used < params.size() and not str(params[used]).strip_edges().is_empty():
				var rv = HZNode3D.one_number(params[used])
				if rv == null:
					return [HZNode3D._need_number("radius")]
				r = rv
			var g := HZWalk3D.grid_of_card(hz.this_card)
			var at = null if g == null else g.nearest_point(p[0], p[2], r)
			return "" if at == null else HZNode3D.vnums(at)
		"walkpath3d":
			if params.size() < 2:
				return [_t2("Use walkPath3D(model3D …, x, y, z)", "walkPath3D(model3D …, x, y, z) と書きます")]
			var n := node(hz, params[0])
			if n == null:
				return [_t2("No such model3D: %s" % params[0], "そのような model3D はありません: %s" % params[0])]
			var p = _numbers("walkPath3D", params.slice(1), 3)
			if p is String:
				return [p]
			var w := n.world()
			var g := HZWalk3D.grid_of(w, n) if w != null else null
			var path = null if g == null else g.path(n.world_position(), Vector3(p[0], p[1], p[2]), n.walk_radius)
			if path == null:
				return ""
			var out := PackedStringArray()
			for q in path:
				out.append(HZNode3D.vnums(q))
			return "\n".join(out)
		"distance3d":
			var at := []
			var i := 0
			while i < params.size() and at.size() < 2:
				var q := str(params[i]).strip_edges()
				var v = HZNode3D.numbers(q)
				if v != null and v.size() == 3:
					at.append(Vector3(v[0], v[1], v[2]))
					i += 1
					continue
				if v != null and v.size() == 1 and i + 2 < params.size():
					var x = HZNode3D.numbers(q + "," + str(params[i + 1]) + "," + str(params[i + 2]))
					if x != null and x.size() == 3:
						at.append(Vector3(x[0], x[1], x[2]))
						i += 3
						continue
				var n := node(hz, q)
				if n == null:
					return [_t2("distance3D takes two 3D objects or points x,y,z: %s" % q, "distance3D に渡すのは 3D オブジェクトか点 x,y,z を 2 つです: %s" % q)]
				at.append(n.world_position())
				i += 1
			if at.size() != 2:
				return [_t2("Use distance3D(a, b): each a 3D object or x,y,z", "distance3D(a, b) と書きます。それぞれ 3D オブジェクトか x,y,z です")]
			return HZNode3D.num(HZNavGrid3D._f32((at[0] as Vector3).distance_to(at[1])))
		"nodesnear3d":
			var e1 := "Use nodesNear3D(a, radius [, nameStart]): a a 3D object or x,y,z"
			if params.size() < 2:
				return [e1]
			var at := Vector3.ZERO
			var me: HZNode3D = null
			var i := 0
			var v = HZNode3D.numbers(str(params[0]).strip_edges())
			if v != null and v.size() == 3:
				at = Vector3(v[0], v[1], v[2])
				i = 1
			elif v != null and v.size() == 1 and params.size() >= 4 and HZNode3D.numbers(params[0] + "," + params[1] + "," + params[2]) != null:
				var x = HZNode3D.numbers(params[0] + "," + params[1] + "," + params[2])
				at = Vector3(x[0], x[1], x[2])
				i = 3
			else:
				me = node(hz, params[0])
				if me == null:
					return ["nodesNear3D takes a 3D object or x,y,z: " + params[0]]
				at = me.world_position()
				i = 1
			if i >= params.size():
				return ["Use nodesNear3D(a, radius [, nameStart])"]
			var r = HZNode3D.numbers(str(params[i]).strip_edges())
			if r == null or r.size() != 1 or not (r[0] >= 0):
				return ["nodesNear3D needs a radius in metres: " + params[i]]
			var start := str(params[i + 1]).strip_edges().to_lower() if i + 1 < params.size() else ""
			var nodes: Array = view.shown_nodes() if me == null else (HZWalk3D._space_nodes(me.world()) if me.world() != null else [])
			var found := []
			for n in nodes:
				if n == me or n.kind != HZNode3D.MODEL or not n.is_shown():
					continue
				if not start.is_empty() and not n.hz_name.to_lower().begins_with(start):
					continue
				var d := HZNavGrid3D._f32(n.world_position().distance_to(at))
				if d <= r[0]:
					found.append([d, found.size(), n])
			found.sort_custom(func(a, b): return a[0] < b[0] or a[0] == b[0] and a[1] < b[1])
			var out := PackedStringArray()
			for f in found:
				out.append(hz.node_long_id(f[2]))
			return "\n".join(out)
		"cameravector3d":
			# a way on the picture (x right, y down: actionVector's) as a way along the ground, x,0,z, times the speed: walking the
			# way the stick is pushed as the camera sees it (FOLLOW-CAMERA-3D-SPEC-ja.md §3.2)
			var xy = _numbers("cameraVector3D", params, 2)
			if xy is String:
				return [xy]
			var used := _number_params(params, 2)
			var speed := 1.0
			if used < params.size() and not str(params[used]).strip_edges().is_empty():
				var sp = HZNode3D.numbers(str(params[used]))
				if sp != null and sp.size() == 1:
					speed = sp[0]
					used += 1
			var cam: HZNode3D = null
			if used < params.size() and not str(params[used]).strip_edges().is_empty():
				var sc = scene(hz, params.slice(used), 0)
				if sc is String:
					return [sc]
				cam = (sc[0] as HZView3D).camera()
			elif view != null:
				cam = view.camera()
			var g := ground_vector(Quaternion.IDENTITY if cam == null else cam.world_rotation(), xy[0], xy[1], speed)
			return HZNode3D.nums(g)
		"screenloc3d":
			var p = _numbers("screenLoc3D", params, 3)
			if p is String:
				return [p]
			var sc = scene(hz, params, 3)
			if sc is String:
				return [sc]
			view = sc[0]
			var cam := view.camera()
			var rr := view.rect_of(cam)
			var at = view.project(cam, Vector3(p[0], p[1], p[2]), maxi(1, rr.size.x), maxi(1, rr.size.y))
			return "" if at == null else "%d,%d" % [_round(sc[1].x + rr.position.x + at.x), _round(sc[1].y + rr.position.y + at.y)]
		"ray3d":
			var p = _numbers("ray3D", params, 2)
			if p is String:
				return [p]
			var sc = scene(hz, params, 2)
			if sc is String:
				return [sc]
			view = sc[0]
			var cam := view.camera()
			var rr := view.rect_of(cam)
			var ray := view.ray_through(cam, p[0] - sc[1].x - rr.position.x + 0.5, p[1] - sc[1].y - rr.position.y + 0.5, maxi(1, rr.size.x),
				maxi(1, rr.size.y))
			return HZNode3D.vnums(ray[0]) + "," + HZNode3D.vnums(ray[1])
		"raycast3d":
			var p = _numbers("rayCast3D", params, 6)
			if p is String:
				return [p]
			var sc = scene(hz, params, 6)
			if sc is String:
				return [sc]
			view = sc[0]
			var d := Vector3(p[3], p[4], p[5])
			d = Vector3(0, 0, -1) if d.length() == 0 else d.normalized()
			var h := view.cast(Vector3(p[0], p[1], p[2]), d)
			if h.is_empty():
				return ""
			return HZNode3D.vnums(h.point) + "," + HZNode3D.num(h.distance) + "," + hz.node_long_id(h.node)
		"texturefromimagedata3d":
			# (PNG data for imageData's bytes, four a pixel: the first unused, then red, green, blue; Scene3DTextures.fromImageData)
			if params.size() != 3:
				return [_t2("Use textureFromImageData3D(data, width, height)", "textureFromImageData3D(data, width, height) のように書いてください")]
			var ws := str(params[1]).strip_edges()
			var hs := str(params[2]).strip_edges()
			if not ws.is_valid_int() or not hs.is_valid_int():
				return [_t2("Use textureFromImageData3D(data, width, height)", "textureFromImageData3D(data, width, height) のように書いてください")]
			var w := ws.to_int()
			var h := hs.to_int()
			if w < 1 or h < 1 or w > HZTextures3D.MAX_TEXTURE or h > HZTextures3D.MAX_TEXTURE:
				return [_t2("A texture can be at most %d pixels across" % HZTextures3D.MAX_TEXTURE, "テクスチャは %d ピクセル四方までです" % HZTextures3D.MAX_TEXTURE)]
			var b := HZ.bytes_of(str(params[0]))
			if b.size() < w * h * 4:
				return [_t2("The imageData is shorter than %d x %d pixels" % [w, h], "imageData が %d x %d ピクセルに足りません" % [w, h])]
			var px := PackedByteArray()
			px.resize(w * h * 3)
			for i in w * h:
				px[i * 3] = b[i * 4 + 1]
				px[i * 3 + 1] = b[i * 4 + 2]
				px[i * 3 + 2] = b[i * 4 + 3]
			return HZ.byte_string(Image.create_from_data(w, h, false, Image.FORMAT_RGB8, px).save_png_to_buffer())
		"bounds3d":
			if params.is_empty():
				return [_t2("Use bounds3D(model3D …)", "bounds3D(model3D …) の形で使ってください")]
			var n := node(hz, params[0])
			if n == null:
				return [_t2("No such model3D: ", "そのような model3D はありません: ") + str(params[0])]
			var bb = bounds_of(n)
			return "" if bb == null else HZNode3D.vnums(bb[0]) + "," + HZNode3D.vnums(bb[1])
		"height3d":
			if params.size() < 2:
				return [_t2("Use height3D(x, z [, model])", "height3D(x, z [, モデル]) の形で使ってください")]
			var g: HZNode3D = null
			if params.size() > 2 and not str(params[2]).strip_edges().is_empty():
				g = node(hz, params[2])
				if g == null:
					return [_t2("No such model3D: ", "そのような model3D はありません: ") + str(params[2])]
			return height3d(hz, params[0], params[1], g)
		"rooms3d":
			if params.is_empty():
				return [_t2("Use rooms3D(model3D …)", "rooms3D(model3D …) の形で使ってください")]
			var n := node(hz, params[0])
			if n == null:
				return [_t2("No such model3D: ", "そのような model3D はありません: ") + str(params[0])]
			var m := n.preset_made()
			if m == null or m.rooms == null:
				return ""
			var t := n.world_transform()
			var out := PackedStringArray()
			for p in m.rooms:
				out.append(HZNode3D.vnums(t * p))
			return "\n".join(out)
		"raycastbody3d", "spherecastbody3d", "bodiesnear3d", "bodiesin3d":
			return _physics(hz, lower, params)
	return ["Not in Godot yet: " + lower]


## height3D(x, z [, model]): the ground's height under a world point (the first ground with heights of the card's 3D space;
## a model given: its own, a flat one's top), empty off every ground (Scene3DPresets.height)
static func height3d(hz, xs: String, zs: String, model: HZNode3D) -> Variant:
	var x = HZNode3D.one_number(xs)
	if x == null:
		return [HZNode3D._need_number("x")]
	var z = HZNode3D.one_number(zs)
	if z == null:
		return [HZNode3D._need_number("z")]
	var grounds := []
	if model != null:
		grounds.append(model)
	else:
		for n in hz.view3d.shown_nodes():
			if not n.recipe.is_empty():
				var made := (n as HZNode3D).preset_made()
				if made != null and made.heights != null:
					grounds.append(n)
	for g: HZNode3D in grounds:
		var m := g.preset_made()
		if m == null:
			continue
		var t := g.world_transform()
		if is_zero_approx(t.basis.determinant()):
			continue
		var lp := t.affine_inverse() * Vector3(x, 0, z)
		if m.heights == null: # a flat ground: its plane (a plane preset, a room's floor)
			var hm := g._preset_hmesh()
			if hm == null:
				continue
			var b: Array = hm.bounds()
			if lp.x < b[0] or lp.x > b[3] or lp.z < b[2] or lp.z > b[5]:
				continue
			return HZNode3D.num((t * Vector3(lp.x, b[4], lp.z)).y)
		var h := m.height_at(lp.x, lp.z)
		if is_nan(h):
			continue
		return HZNode3D.num((t * Vector3(lp.x, h, lp.z)).y)
	return ""


## the physics queries (Scene3DWords.physics): rayCastBody3D(ox,oy,oz, dx,dy,dz [,scene] [,groups]) and sphereCastBody3D(r, …):
## "x,y,z,distance,nx,ny,nz,<the node's long id>"; bodiesNear3D(x,y,z, r …) and bodiesIn3D(x1,y1,z1, x2,y2,z2 …): long ids
static func _physics(hz, m: String, params: Array) -> Variant:
	var count: int = {"raycastbody3d": 6, "bodiesin3d": 6, "spherecastbody3d": 7}.get(m, 4)
	var name: String = {"raycastbody3d": "rayCastBody3D", "spherecastbody3d": "sphereCastBody3D", "bodiesin3d": "bodiesIn3D"}.get(m, "bodiesNear3D")
	var p = _numbers(name, params, count)
	if p is String:
		return [p]
	var at := _number_params(params, count)
	if at < params.size() and not str(params[at]).strip_edges().is_empty():
		return ["Not in Godot yet: " + name + " in a scene3D window"]
	var mask := -1
	if at + 1 < params.size():
		var g = HZNode3D.groups_of(str(params[at + 1]))
		if g is String:
			return [g]
		mask = g
	var ph: HZPhysics3D = hz.physics3d
	match m:
		"raycastbody3d", "spherecastbody3d":
			var o := 0 if m == "raycastbody3d" else 1
			if o == 1 and p[0] <= 0:
				return ["sphereCastBody3D needs a radius above 0"]
			var h := ph.cast(Vector3(p[o], p[o + 1], p[o + 2]), Vector3(p[o + 3], p[o + 4], p[o + 5]), p[0] if o == 1 else 0.0, mask)
			if h.is_empty() or not is_instance_valid(h.node):
				return ""
			var pt: Vector3 = h.point
			var nr: Vector3 = h.normal
			return HZNode3D.nums([pt.x, pt.y, pt.z, h.distance, nr.x, nr.y, nr.z]) + "," + hz.node_long_id(h.node)
		_:
			var shape: Shape3D
			var c: Vector3
			if m == "bodiesnear3d":
				if p[3] <= 0:
					return ["bodiesNear3D needs a radius above 0"]
				var sp := SphereShape3D.new()
				sp.radius = p[3]
				shape = sp
				c = Vector3(p[0], p[1], p[2])
			else:
				var lo := Vector3(minf(p[0], p[3]), minf(p[1], p[4]), minf(p[2], p[5]))
				var hi := Vector3(maxf(p[0], p[3]), maxf(p[1], p[4]), maxf(p[2], p[5]))
				var bx := BoxShape3D.new()
				bx.size = (hi - lo).max(Vector3(1e-3, 1e-3, 1e-3))
				shape = bx
				c = (lo + hi) / 2
			var out := PackedStringArray()
			for n in ph.bodies_touching(shape, c, mask):
				out.append(hz.node_long_id(n))
			return "\n".join(out)


## A node's box in the space, with the nodes in it (Scene3DPresets.worldBounds): its mesh at rest, placed; null when none
static func bounds_of(n: HZNode3D) -> Variant:
	var lo := Vector3(INF, INF, INF)
	var hi := -lo
	if n.kind == HZNode3D.MODEL and n._visual != null:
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
	for c in n.get_children():
		if c is HZNode3D:
			var cb = bounds_of(c)
			if cb != null:
				lo = lo.min(cb[0])
				hi = hi.max(cb[1])
	return [lo, hi] if lo.x <= hi.x else null


static func _t2(en: String, ja: String) -> String:
	return HZ._t(en, ja)


static func _round(v: float) -> int:
	return int(floor(v + 0.5))


## The 3D a function names after its numbers (Scene3DWords.scene): [its view, the top left of the window on the card]; none
## named: the card's 3D when anything is in it, else the first scene3D window (none: the card's); the error's text when
## there is no such window
static func scene(hz, params: Array, numbers: int) -> Variant:
	var used := _number_params(params, numbers)
	var nm: String = str(params[used]).strip_edges() if used < params.size() else ""
	var found = hz.scene3d_named(nm)
	if found is HZView3D:
		return [found, Vector2.ZERO]
	if found is HZShape and found.window_view() != null:
		return [found.window_view(), Vector2(found.position)]
	if found == null and nm.is_empty() and hz.view3d != null:
		return [hz.view3d, Vector2.ZERO] # (no window on the card: its own 3D, as before)
	return hz._scene_error if found == null else _t2("No such scene3D: %s" % nm, "その scene3D はありません: %s" % nm)


## A way on the picture as a way along the ground (Scene3DWords.groundVector): forward is where the camera looks across the
## ground (looking straight down: its top), right across it; x right, y down, times the speed
static func ground_vector(q: Quaternion, x: float, y: float, speed: float) -> Array:
	var f := q * Vector3(0, 0, -1)
	var u := q * Vector3(0, 1, 0)
	var fx: float = f.x
	var fz: float = f.z
	var l := sqrt(fx * fx + fz * fz)
	if l < 1e-3:
		fx = u.x
		fz = u.z
		l = sqrt(fx * fx + fz * fz)
	if l < 1e-9:
		fx = 0
		fz = -1
		l = 1
	fx /= l
	fz /= l
	var rx := -fz
	var rz := fx
	return [HZPresets3D.f32((rx * x - fx * y) * speed) + 0.0, 0, HZPresets3D.f32((rz * x - fz * y) * speed) + 0.0]


## A node of this card's 3D (its space, its background's) from a reference, a name or an id, or null (Scene3DWords.node)
static func node(hz, ref: String) -> HZNode3D:
	if hz.this_card == null or hz.view3d == null:
		return null
	var t := ref.strip_edges()
	var lower := t.to_lower()
	for w in ["card ", "cd ", "bkgnd ", "background ", "bg "]:
		if lower.begins_with(w):
			t = t.substr(w.length()).strip_edges()
			lower = t.to_lower()
			break
	for w in ["model3d ", "node3d ", "camera3d ", "light3d ", "emitter3d "]:
		if lower.begins_with(w):
			t = t.substr(w.length()).strip_edges()
			lower = t.to_lower()
			break
	var id := -1
	var nm := ""
	if lower.begins_with("id "):
		var num := t.substr(3).strip_edges()
		var sp := num.find(" ")
		if sp > 0:
			num = num.substr(0, sp)
		if not num.is_valid_int():
			return null
		id = num.to_int()
	else:
		nm = t.substr(1, t.length() - 2) if t.length() > 1 and t.begins_with("\"") and t.ends_with("\"") else t
	var all: Array = hz.view3d.shown_nodes()
	for o in [hz.this_card, hz.background_of()]:
		for sh in hz.scene3d_shapes(o):
			all.append_array(sh.window_world().nodes) # (then the scene3D windows' nodes, as TTalk.node3D finds them)
	for n in all:
		if n.hz_id == id if id >= 0 else n.hz_name.to_lower() == nm.to_lower():
			return n
	return null


## count numbers from the parameters (one "1,2,3" or apart), or the error's text
static func _numbers(fn: String, params: Array, count: int) -> Variant:
	var b := ""
	for p in params:
		if HZNode3D.numbers(p if b.is_empty() else b + "," + p) == null:
			break
		if not b.is_empty():
			b += ","
		b += str(p).strip_edges()
		var v = HZNode3D.numbers(b)
		if v != null and v.size() >= count:
			break
	var v = HZNode3D.numbers(b)
	if v == null or v.size() != count:
		return HZ._t("%s needs %d numbers" % [fn, count], "%s には数が %d 個必要です" % [fn, count])
	return v


## the parameters that were numbers: as many as it took to make the count
static func _number_params(params: Array, count: int) -> int:
	var used := 0
	var got := 0
	while used < params.size() and got < count:
		var v = HZNode3D.numbers(params[used])
		if v == null:
			break
		got += v.size()
		used += 1
	return used
