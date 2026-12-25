@tool
class_name HZWorld3D
extends Node3D
## A card's or a background's 3D space (HyperZebra's Scene3DPart as a world, Scene3DWorld; 3D-BASIC-SPEC-ja.md §4.1,
## GODOT-INTEROP-SPEC-ja.md §6.1): the "World3D" node of a card's or background's scene, its settings (the sky's colour, the
## ambient light, fog, the camera named, antialias …) as HyperZebra saved them (hz: the scene3d element's attributes), its
## nodes (HZNode3D) under it, placed in each other as HyperZebra places them. A card shows its background's space and its
## own as one (the background's nodes first); a setting is the card's own when it set it, else its background's when that
## did, else the card's (its default). HZView3D draws it.
## A scene3D window (a shape of kind scene3d, 3D-BASIC-SPEC-ja.md §4.1.1: Scene3DPart not a world) has one too: the "World3D"
## node the export puts in the shape, which the shape moves into a viewport of its own (its own Godot World3D); window_shape
## is that shape, and its settings are all its own.

const SETTINGS := ["camera", "ambientcolor", "ambientintensity", "skycolor", "fog", "antialias", "steprate", "pixelspermeter",
	"gravity", "sky3d", "sunlight3d"]

@export var hz: Dictionary = {}

var camera_name := ""
var ambient_color := 0xffffffff
var ambient_intensity := 0.25
var background_color := 0xff1e2229
var transparent := false
var fog_color := 0xffffffff
var fog_near := 0.0
var fog_far := 0.0
var fog_sky := false
var antialias := 2
var click_nodes := true
var step_rate := 60.0
var gravity := Vector3(0, -9.81, 0)
var sky3d := ""
var sun_light3d := ""
## the settings this space set itself (a card's over its background's)
var own := PackedStringArray()
var pixels_per_meter := 100.0
var last_node_id := 0
## its nodes in HyperZebra's order (numbers, the first of a name)
var nodes: Array = []
## counted up when anything in it changes (the view draws again)
var revision := 0
## the scene3D window it is the world of (HZShape), or null: a card's or background's space
var window_shape: Control = null
## the row of the frame its view writes (HZView3D: a window's own, the card's 0)
var frame_row := 0

var _read := false

static var _start_usec := -1


func _ready() -> void:
	read()


## The settings from the attributes and the nodes in their order (Scene3DPart.readXML), once
func read() -> void:
	if _read:
		return
	_read = true
	var a := hz
	camera_name = str(a.get("camera", ""))
	ambient_color = HZNode3D.argb(str(a.get("ambient", "#FFFFFFFF")), 0xffffffff)
	ambient_intensity = HZNode3D._f(a, "ambientIntensity", 0.25)
	background_color = HZNode3D.argb(str(a.get("background", "#FF1E2229")), 0xff1e2229)
	transparent = str(a.get("transparent", "")) == "true"
	if a.has("fog"):
		fog_color = HZNode3D.argb(str(a.fog), 0xffffffff)
		fog_near = HZNode3D._f(a, "fogNear", 0)
		fog_far = HZNode3D._f(a, "fogFar", 0)
		fog_sky = str(a.get("fogSky", "")) == "true"
	antialias = clampi(int(HZNode3D._f(a, "antialias", 2)), 1, 4)
	step_rate = HZNode3D._f(a, "stepRate", 60)
	gravity = HZNode3D._vec(a, "gravity", Vector3(0, -9.81, 0))
	click_nodes = str(a.get("clickNodes", "")) != "false"
	sky3d = str(a.get("sky3d", ""))
	sun_light3d = str(a.get("sunLight3D", ""))
	for o in str(a.get("own", "")).split(",", false):
		own.append(o.strip_edges())
	pixels_per_meter = HZNode3D._f(a, "pixelsPerMeter", 100)
	last_node_id = int(HZNode3D._f(a, "lastNodeId", 0))
	nodes.clear()
	_collect(self)
	if not nodes.is_empty() and (nodes[0] as Node).has_meta(&"hz_order"):
		nodes.sort_custom(func(x, y): return int(x.get_meta(&"hz_order", 0)) < int(y.get_meta(&"hz_order", 0)))
	for n in nodes:
		n.read()


func _collect(n: Node) -> void:
	for k in n.get_children():
		if k is HZNode3D:
			nodes.append(k)
			_collect(k)


## The world of a card or background (its "World3D" child); made when make and it has none (a script set a 3D setting or made
## a node)
static func of(owner: Node, make: bool) -> HZWorld3D:
	if owner == null:
		return null
	if owner is HZShape:
		return (owner as HZShape).window_world() if (owner as HZShape).is_scene3d() else null
	var w := owner.get_node_or_null(^"World3D") as HZWorld3D
	if w == null and make:
		w = HZWorld3D.new()
		w.name = "World3D"
		owner.add_child(w)
		w.read()
	return w


## The game's clock for moving things (seconds): HyperZebra's GameClock
static func clock() -> float:
	if _start_usec < 0:
		_start_usec = Time.get_ticks_usec()
	return (Time.get_ticks_usec() - _start_usec) / 1e6


func changed() -> void:
	revision += 1


func is_background() -> bool:
	return get_parent() is HZBackground


## A scene3D window's world (not a card's or background's space)
func is_window() -> bool:
	return window_shape != null


## The card, background or scene3D window it is of
func owner_object() -> Node:
	return window_shape if window_shape != null else get_parent()


## A scene3D window's property (Scene3DPart.property), or null when p is none of them
func window_property(p: String) -> Variant:
	match p:
		"camera":
			var c := _first_camera()
			return "" if c == null else c.hz_name
		"backgroundcolor":
			return HZNode3D.colour_text(background_color)
		"transparent":
			return str(transparent)
		"ambientcolor", "ambientintensity", "fog", "antialias", "sky3d", "sunlight3d", "steprate", "gravity", "clicknodes":
			return setting(p)
		"renderer":
			return "Godot"
		"drawstats":
			return "0,0,0"
		"nodes":
			var out := PackedStringArray()
			for n in nodes:
				out.append(n.bare_name())
			return "\n".join(out)
	return null


## Sets a scene3D window's property (Scene3DPart.setProperty): "" when done, the error's text, or null when p is none of them
func set_window_property(p: String, value: String) -> Variant:
	var v := value.strip_edges()
	match p:
		"camera":
			if not v.is_empty() and find(HZNode3D.CAMERA, v, false) == null:
				return HZ._t("No such camera: %s" % v, "そのカメラはありません: %s" % v)
			camera_name = v
		"backgroundcolor":
			var c := HZNode3D.colour(v)
			if c == -1:
				return HZNode3D._need_colour(p)
			background_color = c
		"transparent":
			var b = HZNode3D.truth(v)
			if b == null:
				return HZNode3D._need_bool(p)
			transparent = b
		"ambientcolor", "ambientintensity", "fog", "antialias", "sky3d", "sunlight3d", "steprate", "gravity", "clicknodes":
			return set_setting(p, value)
		"renderer":
			return HZ._t("renderer cannot be set", "renderer は設定できません")
		_:
			return null
	changed()
	return ""


## The camera it is seen through (Scene3DPart.camera): the one named, else its first
func _first_camera() -> HZNode3D:
	var first: HZNode3D = null
	for n in nodes:
		if n.kind == HZNode3D.CAMERA:
			if first == null:
				first = n
			if camera_name != "" and n.hz_name.to_lower() == camera_name.to_lower():
				return n
	return first


# ---------------------------------------------------------------------------------------------- the settings

## A setting as its card property reads it (Scene3DPart.setting / property)
func setting(p: String) -> String:
	match p:
		"skycolor":
			return "" if transparent else HZNode3D.colour_text(background_color)
		"pixelspermeter":
			return HZNode3D.num(pixels_per_meter)
		"camera":
			return camera_name
		"ambientcolor":
			return HZNode3D.colour_text(ambient_color)
		"ambientintensity":
			return HZNode3D.num(ambient_intensity)
		"fog":
			if fog_far > fog_near:
				return ("sky" if fog_sky else HZNode3D.colour_text(fog_color)) + "," + HZNode3D.num(fog_near) + "," + HZNode3D.num(fog_far)
			return ""
		"antialias":
			return str(antialias)
		"sky3d":
			return sky3d
		"sunlight3d":
			return sun_light3d
		"steprate":
			return HZNode3D.num(step_rate)
		"gravity":
			return HZNode3D.vnums(gravity)
		"clicknodes":
			return str(click_nodes)
	return ""


## Sets a setting (it becomes this space's own): "" when done, else the error's text (Scene3DPart.setSetting / setProperty)
func set_setting(p: String, v: String, shown: Callable = Callable()) -> String:
	match p:
		"skycolor":
			if v.is_empty() or v.to_lower() == "none":
				transparent = true
			else:
				var c := HZNode3D.colour(v)
				if c == -1:
					return HZNode3D._need_colour(p)
				background_color = c
				transparent = false
		"pixelspermeter":
			var f = HZNode3D.one_number(v)
			if f == null:
				return HZNode3D._need_number(p)
			if f <= 0:
				return HZ._t("pixelsPerMeter must be more than 0", "pixelsPerMeter は 0 より大きくしてください")
			pixels_per_meter = f
		"camera":
			if not v.is_empty() and shown.is_valid() and shown.call(v) == null:
				return HZ._t("No such camera: %s" % v, "そのカメラはありません: %s" % v)
			camera_name = v
		"ambientcolor":
			var c := HZNode3D.colour(v)
			if c == -1:
				return HZNode3D._need_colour(p)
			ambient_color = c
		"ambientintensity":
			var f = HZNode3D.one_number(v)
			if f == null:
				return HZNode3D._need_number(p)
			ambient_intensity = maxf(0, f)
		"fog":
			if v.is_empty() or v.to_lower() == "none":
				fog_near = 0
				fog_far = 0
				fog_sky = false
			elif v.to_lower().begins_with("sky"):
				var rest := v.substr(3).strip_edges()
				if rest.begins_with(","):
					rest = rest.substr(1)
				var f = HZNode3D.numbers(rest)
				if f == null or f.size() != 2:
					return HZNode3D._need(p, 2)
				fog_sky = true
				fog_near = f[0]
				fog_far = f[1]
			else:
				var f = HZNode3D.numbers(v)
				if f == null or f.size() != 5:
					return HZNode3D._need(p, 5)
				fog_sky = false
				fog_color = 0xff000000 | HZNode3D._c(f[0]) << 16 | HZNode3D._c(f[1]) << 8 | HZNode3D._c(f[2])
				fog_near = f[3]
				fog_far = f[4]
		"clicknodes":
			var b = HZNode3D.truth(v)
			if b == null:
				return HZNode3D._need_bool(p)
			click_nodes = b
		"sky3d":
			var sv = HZSky3D.value_of(v)
			if sv is Dictionary:
				return str(sv.error)
			sky3d = sv
		"sunlight3d":
			sun_light3d = v
		"gravity":
			var g = HZNode3D.vec3(v)
			if g == null:
				return HZNode3D._need(p, 3)
			gravity = g
		"steprate":
			var r = HZNode3D.one_number(v)
			if r == null:
				return HZNode3D._need_number(p)
			if r < 0 or r > 1000:
				return HZ._t("stepRate must be 0 to 1000", "stepRate は 0 から 1000 です")
			step_rate = r
		"antialias":
			var f = HZNode3D.one_number(v)
			if f == null:
				return HZNode3D._need_number(p)
			var aa := int(round(f))
			if aa < 1 or aa > 4:
				return HZ._t("antialias must be 1 to 4", "antialias は 1〜4 にしてください")
			antialias = aa
		_:
			return HZ._t("Unknown 3D setting %s" % p, "3D の設定に %s はありません" % p)
	if not p in own:
		own.append(p)
	changed()
	return ""


## The space whose setting p is shown on the card (Scene3DPart.settings): the card's when it set it, else its background's
## when that did, else the card's
static func settings_of(card_world: HZWorld3D, bg_world: HZWorld3D, p: String) -> HZWorld3D:
	if card_world != null and p in card_world.own:
		return card_world
	if bg_world != null and p in bg_world.own:
		return bg_world
	return card_world if card_world != null else bg_world


# ---------------------------------------------------------------------------------------------- the nodes

## A node by name, number among its kind (kind -1: any) or id (Scene3DPart.find): the first of that name, ignoring case,
## else the nth of that kind
func find(kind: int, ref: String, by_id: bool) -> HZNode3D:
	var r := ref.strip_edges()
	if by_id:
		if not r.is_valid_int():
			return null
		var id := r.to_int()
		for n in nodes:
			if n.hz_id == id and (kind < 0 or n.kind == kind):
				return n
		return null
	var low := r.to_lower()
	for n in nodes:
		if (kind < 0 or n.kind == kind) and n.hz_name.to_lower() == low:
			return n
	if not r.is_valid_int() or r.begins_with("+") or r.begins_with("-"):
		return null
	var want := r.to_int()
	var i := 0
	for n in nodes:
		if kind < 0 or n.kind == kind:
			i += 1
			if i == want:
				return n
	return null


## Its number among the nodes of its kind (from 1)
func number_of(node: HZNode3D) -> int:
	var i := 0
	for n in nodes:
		if n.kind == node.kind:
			i += 1
		if n == node:
			return i
	return 0


func count(kind: int) -> int:
	var c := 0
	for n in nodes:
		if kind < 0 or n.kind == kind:
			c += 1
	return c


## A node named by a script's text: a name, "id 5", or a reference ("model3D id 5", "model3D \"Body\"") (ONode3D.nodeNamed)
func node_named(text: String) -> HZNode3D:
	var t := text.strip_edges()
	if t.is_empty():
		return null
	var rest := t
	var kind := -1
	for i in 5:
		var w: String = ["model3d ", "camera3d ", "light3d ", "emitter3d ", "node3d "][i]
		if rest.to_lower().begins_with(w):
			rest = rest.substr(w.length()).strip_edges()
			kind = i if i < 4 else -1
			break
	if rest.to_lower().begins_with("id "):
		var num := ""
		for ch in rest.substr(3).strip_edges():
			if ch >= "0" and ch <= "9":
				num += ch
			else:
				break
		if num != "":
			return find(-1, num, true)
	if rest.length() > 1 and rest.begins_with("\"") and rest.ends_with("\""):
		rest = rest.substr(1, rest.length() - 2)
	return find(kind, rest, false)


## A new node's id: past every id it has had
func new_node_id() -> int:
	var top := last_node_id
	for n in nodes:
		top = maxi(top, n.hz_id)
	last_node_id = top + 1
	return last_node_id


## A new node of a kind, after the others (Scene3DPart.addNode)
func add_node(kind: int, nm: String) -> HZNode3D:
	var n := HZNode3D.new()
	n.hz_kind = HZNode3D.KIND_NAMES[kind]
	n.hz_id = new_node_id()
	n.hz_name = nm
	n.name = "N%d" % n.hz_id
	# (ONode3D's start: a camera at eye height 5 m back, a light from above at the side)
	if kind == HZNode3D.CAMERA:
		n.hz_position = Vector3(0, 1.6, 5)
	elif kind == HZNode3D.LIGHT:
		n.hz_rotation = HZNode3D.quat_from_euler(-50, 30, 0)
	add_child(n)
	n.read()
	nodes.append(n)
	changed()
	return n


## Takes a node out (and the nodes placed in it)
func remove_node(n: HZNode3D) -> void:
	var gone := [n]
	var i := 0
	while i < gone.size():
		for k in gone[i].get_children():
			if k is HZNode3D:
				gone.append(k)
		i += 1
	for g in gone:
		nodes.erase(g)
	if n.get_parent() != null:
		n.get_parent().remove_child(n)
	HZ.free_node(n)
	changed()


## Deletes a node as delete model3D does (Scene3DPart.removeNode): a preset's parts and an emitter's emitters go with it; what
## else is in it stays where it is in the world, in the deleted node's parent
func delete_node(n: HZNode3D) -> void:
	if not n.recipe.is_empty() or not n.part_key.is_empty():
		for c in n.get_children():
			if c is HZNode3D and not c.part_key.is_empty():
				delete_node(c)
	if n.kind == HZNode3D.EMITTER:
		for c in n.get_children():
			if c is HZNode3D and c.kind == HZNode3D.EMITTER:
				delete_node(c)
	HZWalk3D.stop(n)
	for c in n.get_children():
		if c is HZNode3D:
			set_parent_node(c, n.parent_node())
	remove_node(n)


## Places a node in another (null: the space), where it is in the world kept (ONode3D.setParentNode): "" or the error's text
func set_parent_node(n: HZNode3D, up: HZNode3D) -> String:
	if up != null and (up.world() != self or _inside(up, n)):
		return HZ._t("A node cannot be put inside itself or another scene's node", "ノードは自分の中や別のシーンのノードの中には入れられません")
	var wt := n.world_transform() if n.is_inside_tree() else n.transform
	var target: Node = self if up == null else up
	if n.get_parent() != target:
		n.reparent(target, false)
	n.hz_parent = 0 if up == null else up.hz_id
	var local := wt if up == null else up.world_transform().affine_inverse() * wt
	n.hz_position = local.origin
	n.hz_scale = local.basis.get_scale()
	n.hz_rotation = local.basis.orthonormalized().get_rotation_quaternion()
	n.changed()
	return ""


static func _inside(n: HZNode3D, of: HZNode3D) -> bool:
	var q: Node = n
	while q != null:
		if q == of:
			return true
		q = q.get_parent()
	return false


## A walk ends where the walker is (Walk3D.stop: the walking comes with walk3D)
func stop_walk(n: HZNode3D) -> void:
	HZWalk3D.stop(n)
