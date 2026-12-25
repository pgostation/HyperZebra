@tool
class_name HZNode3D
extends Node3D
## A node of a card's or a background's 3D space (HyperZebra's ONode3D, 3D-BASIC-SPEC-ja.md §4; GODOT-INTEROP-SPEC-ja.md
## §6.1): a model3D (a built-in shape, a model's file of the stack's assets/3d, a mesh a script made), a camera3D, a light3D
## or an emitter3D. Its values are HyperZebra's, read from the node3d element's attributes the export kept (hz) and
## checked as HyperZebra reads them; its place, turn and size are kept exactly (hz_position, hz_rotation, hz_scale: the
## node's transform is made of them). A node placed in another is its Godot child. A model is drawn with HyperZebra's
## shading (HZShading3D): its slots' materials are the file's or its own colour and finish, with the changes of its
## material3D objects, the shader it or a node it is in chose, its toon steps; the world (HZWorld3D) puts in the lights.
## Its own script (a .hz.gd) extends this class.

const MODEL := 0
const CAMERA := 1
const LIGHT := 2
const EMITTER := 3
const KIND_NAMES := ["model", "camera", "light", "emitter"]
const KIND_WORDS := ["model3D", "camera3D", "light3D", "emitter3D"]
const PHYSICS := ["none", "static", "dynamic", "kinematic", "character", "cloth", "soft"]
const ASSETS := "assets/3d/"
const FILES := "res://stack/files/"
const MATERIAL_PROPERTIES := ["color", "colour", "alpha", "metallic", "roughness", "emissive", "unlit", "doublesided", "flat",
	"cutout", "texture", "texturesmooth", "texturerepeat", "specular", "normaltexture", "occlusiontexture", "emissivetexture",
	"roughnesstexture"]
const CARD_PROPERTIES := ["position", "rotation", "scale", "visible"]

@export var hz_kind: String = "model"
@export var hz_id: int = 0
@export var hz_name: String = ""
## The node it is placed in (0: the space itself)
@export var hz_parent: int = 0
## Where it is, how it is turned and sized, in its parent's space (HyperZebra's floats, kept as they are)
@export var hz_position := Vector3.ZERO:
	set(v):
		hz_position = v
		_place()
@export var hz_rotation := Quaternion.IDENTITY:
	set(v):
		hz_rotation = v
		_place()
@export var hz_scale := Vector3.ONE:
	set(v):
		hz_scale = v
		_place()
## The node3d element's other attributes as HyperZebra saved them (name: text)
@export var hz: Dictionary = {}
## Its material3d elements' attributes, one a slot changed (slot: from 1)
@export var hz_materials: Array = []
## Its emitter element's attributes (an emitter3D's settings)
@export var hz_emitter: Dictionary = {}

var kind := MODEL
var pickable := true
var shared := PackedStringArray()
var sound_volume := 100.0
var sound_range := 20.0
var behavior_id := 0
var attach_bone := ""
var part_key := ""
# a model's
var asset := ""
var file_name := ""
var primitive := "box 0.5,0.5,0.5"
var recipe := ""
var open := 0.0
var orphan_scripts := ""
var spin := 0.0
var path_from := ""
var walkable := false
var obstacle := false
var walk_speed := 1.4
var turn_speed := 540.0
var walk_radius := 0.3
var walk_stride := 0.0
var walk_animation := ""
var idle_animation := ""
var animation_blend := 0.0
## a mesh a script made: {"positions": PackedFloat32Array, "normals": (or null), "uvs": (or null), "indices": PackedInt32Array,
## "slots": PackedInt32Array}, or null
var script_mesh = null
var mesh_asset := ""
var color := 0xffcccccc
var metallic := 0.0
var roughness := 0.8
var emissive := 0xff000000
var unlit := false
var double_sided := false
var flat := false
var toon_steps := 0
var baked_from := ""
var shaders := Shaders.new()
var outline := ""
var cutout := false
var texture := ""
var normal_texture := ""
var occlusion_texture := ""
var emissive_texture := ""
var roughness_texture := ""
var texture_smooth := true
var texture_repeat := true
var triplanar := false
var mapping_size := 2.0
var flow = null
var specular := -1.0
var shininess := 32.0
var casts_shadow := true
var trigger := false
var physics := "none"
var mass := 1.0
var friction := 0.5
var bounce := 0.0
var damping := 0.05
var collider := "auto"
var force := Vector3.ZERO
var torque := Vector3.ZERO
var joint := "none"
var joint_to := ""
var joint_point = null
var joint_axis := Vector3(0, 1, 0)
var joint_limits = null
var joint_motor = null
var joint_spring = null
var joint_break = null
var collision_group := 1
var collides_with := -1
var step_height := 0.3
var max_slope := 45.0
var pinned := ""
var stiffness := 1.0
var bend_stiffness := 0.2
var pressure := 1.0
var thickness := 0.02
var wind := Vector3.ZERO
var velocity := Vector3.ZERO
var angular_velocity := Vector3.ZERO
var walk := Vector3.ZERO
var animation := ""
var animation_time := 0.0
var animation_speed := 1.0
var animation_looping := false
var expression := ""
var hand_pose := ""
var gaze = null
## the expression weights (channel: %) a timeline playing gives it (EXPRESSION3D tracks: HZTimelines), or null; not kept
var animated_expressions = null
# a camera's
var orthographic := false
var ortho_height := 4.0
var field_of_view := 50.0
var near := 0.05
var far := 1000.0
## left,top,right,bottom on the card (empty: the whole card when it is the camera)
var view_rect := PackedInt32Array()
var layer := 0
var from_file := false
## following (FOLLOW-CAMERA-3D-SPEC-ja.md, HZFollow3D): what it follows (several: one a line), how far (and at most, to show
## several), how high and round, the point it looks at from what it follows, how it turns behind it, its lags, how far ahead it
## looks, the deadzone, the bounds of the point it looks at, walls, the player's turn and how fast
var follow_target := ""
var follow_distance := 5.0
var follow_distance_max := NAN
var follow_pitch := 20.0
var follow_yaw := 0.0
var follow_offset := PackedFloat64Array([0, 1, 0])
var follow_behind := 0
var follow_lag := PackedFloat64Array([0.9])
var follow_turn_lag := 0.96
var follow_look_ahead := 0.0
var follow_deadzone := 0.0
var follow_bounds: Variant = null
var follow_avoid := false
var follow_control := false
var follow_turn_speed := PackedFloat64Array([150, 100])
## what the picture alone is moved by: x,y,z, degrees x,y,z, field of view (not kept with the stack)
var view_offset := PackedFloat64Array([0, 0, 0, 0, 0, 0, 0])
## a model: whether a camera that follows comes in before it (0 auto, 1 true, 2 false); a character turned toward its walk
var blocks_camera := 0
var turn_to_walk := false
# a light's
var point_light := false
var spot_light := false
var inner_cone := 0.0
var outer_cone := 45.0
var light_color := 0xffffffff
var intensity := 1.0
var light_range := 0.0
var shadows := false
## the material3D objects made (slot: Material3D)
var materials := {}
## spawned (a template's copy made while playing: not saved)
var spawned := false

var _read := false
var _particles: HZParticles3D = null
var _visual: Node3D = null
## its cloth or soft body as seen while the physics moves it (HZPhysics3D): the node's mesh where its points are, drawn with
## the node's materials in place of its own
var soft_body: MeshInstance3D = null
## whether the visual's layers say it casts a shadow (null: not set yet)
var _layered = null
var _visual_key := ""
var _slot_mats: Array = []
var _mats_key := ""
## what the world drew it with last (made again when that changes)
var dirty := true


func _init() -> void:
	set_notify_local_transform(true)


func _ready() -> void:
	read()
	_place()


func _notification(what: int) -> void:
	if what == NOTIFICATION_LOCAL_TRANSFORM_CHANGED and Engine.is_editor_hint() and not _placing:
		# (moved in Godot's editor: its exact values follow)
		var t := _hold().affine_inverse() * transform
		hz_position = t.origin
		hz_scale = t.basis.get_scale()
		hz_rotation = t.basis.orthonormalized().get_rotation_quaternion()


var _placing := false
## What a timeline playing gives the node now (HZTimelines: POSITION3D, TURN3D, SCALE3D, LIGHT3D, LIGHT_COLOR3D → [x, y, z]):
## drawn in place of its own values, which stay as they are (ONode3D.animated)
var tl := {}


## The timeline's values for the node now (empty: its own back)
func set_timeline(values: Dictionary) -> void:
	if values == tl:
		return
	tl = values
	_place()


## The turn for a heading (degrees right of looking along -z), a pitch (up) and a roll (about its -z) (Node3DTrack.rotation)
static func turn_of(heading: float, pitch: float, roll: float) -> Quaternion:
	var q := Quaternion(Vector3(0, 1, 0), deg_to_rad(-heading)) * Quaternion(Vector3(1, 0, 0), deg_to_rad(pitch))
	return q if roll == 0 else q * Quaternion(Vector3(0, 0, 1), deg_to_rad(roll))


## Its turn as drawn: a timeline's, else its own
func drawn_rotation() -> Quaternion:
	var t = tl.get("TURN3D")
	var q := hz_rotation if t == null else turn_of(t[0], t[1], t[2])
	return q if spin == 0 else q * spin_turn()


## a wheel or a propeller turning (ONode3D.spinTurn): spin turns a second about its axis, by the game's clock
func spin_turn() -> Quaternion:
	var turns := HZWorld3D.clock() * spin
	var ax := spin_axis()
	return HZPresets3D.qaa(1 if ax == "x" else 0, 1 if ax == "y" else 0, 1 if ax == "z" else 0, HZPresets3D.f32((turns - floor(turns)) * 360))


## the axis it spins about: its preset part's (a wheel: x), else y (ONode3D.spinAxis)
func spin_axis() -> String:
	if not part_key.is_empty():
		var p := preset_part()
		if p != null and not p.spin_axis.is_empty():
			return p.spin_axis
	return "y"


## A light's intensity and colour as drawn (Node3DTrack.intensity, lightColour)
func drawn_intensity() -> float:
	var k = tl.get("LIGHT3D")
	return intensity if k == null else float(k[0])


func drawn_light_color() -> int:
	var k = tl.get("LIGHT_COLOR3D")
	return light_color if k == null else int(k[0]) & 0xFFFFFF


func _place(drawn := false) -> void:
	if not is_inside_tree() and not _read:
		return
	_placing = true
	var q := drawn_rotation()
	var p = tl.get("POSITION3D")
	var sc = tl.get("SCALE3D")
	var b := Basis(q.normalized() if q.length_squared() > 0 else Quaternion.IDENTITY)
	transform = _hold(drawn) * Transform3D(b * Basis.from_scale(hz_scale if sc == null else Vector3(sc[0], sc[1], sc[2]) / 100),
		hz_position if p == null else Vector3(p[0], p[1], p[2]))
	_placing = false


# ---------------------------------------------------------------------------------------------- held at a bone (attach3D)

## whether any node has been held at a bone (the others need not look for one)
static var _any_held := false
## the frame it was last placed at its bone as drawn
var _held_frame := -1


## Where the bone it is held at is, in the figure it is in (Scene3DFigures.bone: the figure's pose now); none: the figure's own
## place. drawn: by the figure's skeleton as it is drawn this frame, so a held thing stays in the hand also while one clip
## blends into another
func _hold(drawn := false) -> Transform3D:
	if attach_bone.is_empty():
		return Transform3D.IDENTITY
	_any_held = true
	var up := parent_node()
	return Transform3D.IDENTITY if up == null else up.bone_place(attach_bone, drawn)


## Where a bone of this figure holds things, in the model's space (as it is when it has no such bone)
func bone_place(bone: String, drawn := false) -> Transform3D:
	read()
	var f := figure()
	if f == null:
		return Transform3D.IDENTITY
	var fig: HZFigures3D.Figure = f.rig
	var b := int(fig.rig.index.get(bone, -1))
	if b < 0:
		return Transform3D.IDENTITY
	var sk := _visual.get_node_or_null("Skeleton3D") as Skeleton3D if drawn and _visual != null else null
	if sk != null and b < sk.get_bone_count():
		return sk.get_bone_global_pose(b) * (fig.sockets.get(bone, Transform3D.IDENTITY) as Transform3D)
	var c := clip_index(animation) if not animation.is_empty() else -1
	return fig.bone_at(b, fig.clips[c] if c >= 0 else null, clip_time(), _hand_turns(fig, c >= 0))


## Placed at its bone as the figure is drawn now (HZView3D, each frame after the figures' poses)
func follow_bone() -> void:
	_place(true)
	_held_frame = Engine.get_process_frames()


## Its place as it is now, before a script reads it: it, and the nodes it is in, at the bones they are held at
func _settle() -> void:
	if not _any_held:
		return
	var n: Node = self
	while n is HZNode3D:
		var up := n.get_parent()
		if not n.attach_bone.is_empty() and (n._held_frame != Engine.get_process_frames() or up is HZNode3D and up.dirty):
			n._place()
		n = up


## Held at a figure's bone (ONode3D.attachTo): put in the figure, at the bone's grip, not turned; "" or the error's text
func attach_to(fig: HZNode3D, bone: String) -> String:
	if HZWorld3D._inside(fig, self):
		return HZ._t("A node cannot be attached to itself or to what is in it", "ノードは自分自身や自分の中のものには付けられません")
	var w := world()
	var e: String = w.set_parent_node(self, fig) if w != null else ""
	if e != "":
		return e
	attach_bone = bone
	hz_position = Vector3.ZERO
	hz_rotation = Quaternion.IDENTITY
	_place()
	changed()
	fig.changed()
	return ""


## Let go (attach3D … to none): it stays where it is, in the space
func let_go() -> String:
	var p := world_position()
	var q := world_rotation()
	attach_bone = ""
	var w := world()
	var e: String = w.set_parent_node(self, null) if w != null else ""
	if e != "":
		return e
	set_world_position(p)
	set_world_rotation(q)
	return ""


# ---------------------------------------------------------------------------------------------- read from the stack

## The values from the attributes (ONode3D.readXML), once
func read() -> void:
	if _read:
		return
	_read = true
	kind = maxi(0, KIND_NAMES.find(hz_kind))
	var a := hz
	sound_volume = clampf(_f(a, "soundVolume", 100), 0, 100)
	sound_range = maxf(0.25, _f(a, "soundRange", 20))
	behavior_id = int(_f(a, "behavior", 0))
	pickable = kind != EMITTER and str(a.get("pickable", "")) != "false"
	attach_bone = str(a.get("attachBone", ""))
	part_key = str(a.get("presetPart", ""))
	for sk in str(a.get("shared", "")).split(","):
		if sk.strip_edges() in CARD_PROPERTIES:
			shared.append(sk.strip_edges())
	if kind == MODEL:
		var prim := str(a.get("primitive", "box 0.5,0.5,0.5"))
		primitive = prim if HZShapes3D.is_primitive(prim) else "box 0.5,0.5,0.5"
		walkable = str(a.get("walkable", "")) == "true"
		obstacle = str(a.get("obstacle", "")) == "true"
		blocks_camera = maxi(0, HZFollow3D.BLOCKS_NAMES.find(str(a.get("blocksCamera", "auto"))))
		turn_to_walk = str(a.get("turnToWalk", "")) == "true"
		walk_speed = _f(a, "walkSpeed", 1.4)
		if not (walk_speed > 0):
			walk_speed = 1.4
		turn_speed = _f(a, "turnSpeed", 540)
		if not (turn_speed > 0):
			turn_speed = 540
		walk_radius = maxf(0, _f(a, "walkRadius", 0.3))
		walk_stride = maxf(0, _f(a, "walkStride", 0))
		walk_animation = str(a.get("walkAnimation", ""))
		idle_animation = str(a.get("idleAnimation", ""))
		animation_blend = maxf(0, _f(a, "animationBlend", 0))
		recipe = str(a.get("recipe", ""))
		open = clampf(_f(a, "open", 0), 0, 1)
		orphan_scripts = str(a.get("orphanScripts", ""))
		spin = _f(a, "spin", 0)
		path_from = str(a.get("pathFrom3D", ""))
		var ast := str(a.get("asset", ""))
		if ast.begins_with(ASSETS) and not ast.contains("..") and ast.ends_with(".glb"):
			asset = ast
			file_name = str(a.get("file", ""))
		if str(a.get("mesh", "")) == "script":
			var ma := str(a.get("meshAsset", ""))
			if ma.begins_with(ASSETS) and not ma.contains("..") and ma.ends_with(".glb"):
				mesh_asset = ma
				script_mesh = _empty_mesh()
			else:
				script_mesh = _empty_mesh()
				if _mesh_set("vertices", str(a.get("vertices", ""))) != "" or _mesh_set("triangles", str(a.get("triangles", ""))) != "" \
						or _mesh_set("normals", str(a.get("normals", ""))) != "" or _mesh_set("uvs", str(a.get("uvs", ""))) != "":
					script_mesh = _empty_mesh()
		color = argb(str(a.get("color", "#FFCCCCCC")), 0xffcccccc)
		metallic = _f(a, "metallic", 0)
		roughness = _f(a, "roughness", 0.8)
		emissive = argb(str(a.get("emissive", "#FF000000")), 0xff000000)
		unlit = str(a.get("unlit", "")) == "true"
		double_sided = str(a.get("doubleSided", "")) == "true"
		flat = str(a.get("flat", "")) == "true"
		toon_steps = clampi(int(_f(a, "toonSteps", 0)), 0, 8)
		baked_from = str(a.get("bakedFrom", ""))
		shaders = Shaders.read(a)
		outline = str(a.get("outline", ""))
		cutout = str(a.get("cutout", "")) == "true"
		var tx := str(a.get("texture", ""))
		if tx == "preset" or tx.begins_with("checker ") or tx.begins_with("noise ") or tx.begins_with(ASSETS) and not tx.contains(".."):
			texture = tx
		normal_texture = _map(a, "normalTexture")
		occlusion_texture = _map(a, "occlusionTexture")
		emissive_texture = _map(a, "emissiveTexture")
		texture_smooth = str(a.get("textureSmooth", "")) != "false"
		triplanar = str(a.get("mapping", "")) == "triplanar"
		mapping_size = maxf(0.01, _f(a, "mappingSize", 2))
		var fl = numbers(str(a.get("textureFlow", "")))
		flow = Vector2(fl[0], fl[1]) if fl != null and fl.size() == 2 else null
		roughness_texture = _map(a, "roughnessTexture")
		texture_repeat = str(a.get("textureRepeat", "")) != "false"
		var sp = numbers(str(a.get("specular", "")))
		if sp != null and sp.size() == 2:
			specular = clampf(sp[0], 0, 1)
			shininess = clampf(sp[1], 1, 1000)
		casts_shadow = str(a.get("castsShadow", "")) != "false"
		trigger = str(a.get("trigger", "")) == "true"
		physics = str(a.get("physics", "none"))
		if not physics in PHYSICS:
			physics = "none"
		mass = maxf(0.0001, _f(a, "mass", 1))
		friction = maxf(0, _f(a, "friction", 0.5))
		bounce = clampf(_f(a, "bounce", 0), 0, 1)
		damping = maxf(0, _f(a, "damping", 0.05))
		collider = str(a.get("collider", "auto"))
		force = _vec(a, "force", Vector3.ZERO)
		torque = _vec(a, "torque", Vector3.ZERO)
		joint = str(a.get("joint", "none"))
		if not joint in ["fixed", "hinge", "ball", "slider", "distance"]:
			joint = "none"
		joint_to = str(a.get("jointTo", ""))
		if a.has("jointPoint"):
			var jp = numbers(str(a.jointPoint))
			joint_point = Vector3(jp[0], jp[1], jp[2]) if jp != null and jp.size() == 3 else null
		joint_axis = _vec(a, "jointAxis", Vector3(0, 1, 0))
		for k in ["jointLimits", "jointMotor", "jointSpring", "jointBreak"]:
			var jv = numbers(str(a.get(k, "")))
			if jv != null and not jv.is_empty():
				set(_snake(k), jv)
		var g := _f(a, "collisionGroup", 1)
		collision_group = int(g) if g >= 1 and g <= 32 else 1
		var cw = groups_of(str(a.get("collidesWith", "all")))
		collides_with = cw if cw is int else -1
		step_height = maxf(0, _f(a, "stepHeight", 0.3))
		max_slope = clampf(_f(a, "maxSlope", 45), 0, 89)
		pinned = str(a.get("pinned", ""))
		stiffness = clampf(_f(a, "stiffness", 1), 0, 1)
		bend_stiffness = clampf(_f(a, "bendStiffness", 0.2), 0, 1)
		pressure = clampf(_f(a, "pressure", 1), 0, 10)
		thickness = clampf(_f(a, "thickness", 0.02), 0.001, 1)
		wind = _vec(a, "wind", Vector3.ZERO)
		animation = str(a.get("animation", ""))
		animation_time = maxf(0, _f(a, "animationTime", 0))
		animation_speed = _f(a, "animationSpeed", 1)
		animation_looping = str(a.get("animationLooping", "")) == "true"
		expression = str(a.get("expression", ""))
		hand_pose = str(a.get("handPose", ""))
		if a.has("gaze"):
			var gz = numbers(str(a.gaze))
			gaze = Vector3(gz[0], gz[1], gz[2]) if gz != null and gz.size() == 3 else null
		for md in hz_materials:
			if md is Dictionary:
				Material3D.read(md, self)
	elif kind == CAMERA:
		orthographic = str(a.get("projection", "")) == "orthographic"
		ortho_height = _f(a, "height", 4)
		field_of_view = _f(a, "fieldOfView", 50)
		near = _f(a, "near", 0.05)
		far = _f(a, "far", 1000)
		var vr = numbers(str(a.get("viewRect", "")))
		if vr != null and vr.size() == 4 and vr[2] > vr[0] and vr[3] > vr[1]:
			view_rect = PackedInt32Array([int(vr[0]), int(vr[1]), int(vr[2]), int(vr[3])])
		layer = int(_f(a, "layer", 0))
		from_file = str(a.get("fromFile", "")) == "true"
		_read_follow(a)
	elif kind == LIGHT:
		var lt := str(a.get("lightType", ""))
		point_light = lt == "point" or lt == "spot"
		spot_light = lt == "spot"
		inner_cone = clampf(_f(a, "innerConeAngle", 0), 0, 90)
		outer_cone = clampf(_f(a, "outerConeAngle", 45), 0.1, 90)
		light_color = argb(str(a.get("color", "#FFFFFFFF")), 0xffffffff)
		intensity = _f(a, "intensity", 1)
		light_range = _f(a, "range", 0)
		shadows = str(a.get("shadows", "")) == "true"
		from_file = str(a.get("fromFile", "")) == "true"


## A camera's follow… attributes (ONode3D.readXML: a value this version cannot take is as a new camera has it)
func _read_follow(a: Dictionary) -> void:
	var ft := str(a.get("followTarget", ""))
	follow_target = ft.strip_edges() if not ft.contains("\n") and not ft.contains("\r") else ""
	var i := 2
	while not follow_target.is_empty():
		var more := str(a.get("followTarget" + str(i), "")).strip_edges()
		if more.is_empty():
			break
		follow_target += "\n" + more
		i += 1
	follow_distance = maxf(0, _f(a, "followDistance", 5))
	var m := _f(a, "followDistanceMax", NAN)
	follow_distance_max = maxf(m, follow_distance) if m >= 0 else NAN
	follow_pitch = clampf(_f(a, "followPitch", 20), -90, 90)
	follow_yaw = _f(a, "followYaw", 0)
	var o = numbers(str(a.get("followOffset", "")))
	if o != null and o.size() == 3:
		follow_offset = o
	follow_behind = maxi(0, HZFollow3D.BEHIND_NAMES.find(str(a.get("followBehind", "none"))))
	var lg = numbers(str(a.get("followLag", "")))
	if lg != null and lg.size() >= 1 and lg.size() <= 2:
		var ok := true
		for x in lg:
			ok = ok and x >= 0 and x <= 0.99
		if ok:
			follow_lag = lg
	follow_turn_lag = clampf(_f(a, "followTurnLag", 0.96), 0, 0.99)
	follow_look_ahead = maxf(0, _f(a, "followLookAhead", 0))
	follow_deadzone = maxf(0, _f(a, "followDeadzone", 0))
	var b = bounds_of(str(a.get("followBounds", "")))
	follow_bounds = null if b == null or b.is_empty() else b
	follow_avoid = str(a.get("followAvoid", "")) == "true"
	follow_control = str(a.get("followControl", "")) == "true"
	var ts = numbers(str(a.get("followTurnSpeed", "")))
	if ts != null and (ts.size() == 1 or ts.size() == 2):
		follow_turn_speed = ts if ts.size() == 2 else PackedFloat64Array([ts[0], ts[0]])


## followBounds from its text: six items, each a number or empty (NAN: open that way); empty: none (an empty array); null: not that
static func bounds_of(text: String) -> Variant:
	var t := text.strip_edges()
	if t.is_empty():
		return PackedFloat64Array()
	var items := t.split(",", true)
	if items.size() != 6:
		return null
	var b := PackedFloat64Array()
	var any := false
	for x in items:
		var w := x.strip_edges()
		if w.is_empty():
			b.append(NAN)
			continue
		if not w.is_valid_float() or not is_finite(w.to_float()):
			return null
		b.append(w.to_float())
		any = true
	return b if any else PackedFloat64Array()


static func bounds_text(b: Variant) -> String:
	if b == null:
		return ""
	var out := PackedStringArray()
	for x in b:
		out.append("" if is_nan(x) else num(x))
	return ",".join(out)


static func _snake(k: String) -> String:
	return k.to_snake_case()


static func _f(a: Dictionary, k: String, d: float) -> float:
	var v := str(a.get(k, "")).strip_edges()
	if v.is_valid_float():
		var f := v.to_float()
		if is_finite(f):
			return f
	return d


static func _vec(a: Dictionary, k: String, d: Vector3) -> Vector3:
	var n = numbers(str(a.get(k, "")))
	return Vector3(n[0], n[1], n[2]) if n != null and n.size() == 3 else d


static func _map(a: Dictionary, k: String) -> String:
	var t := str(a.get(k, ""))
	return t if t == "none" or t.begins_with("checker ") or t.begins_with("noise ") or t.begins_with(ASSETS) and not t.contains("..") else ""


# ---------------------------------------------------------------------------------------------- values as scripts see them

## ONode3D.num: four places at most, no -0
static func num(v: float) -> String:
	return HZSprite.num(v)


static func nums(v: Array) -> String:
	var out := PackedStringArray()
	for x in v:
		out.append(num(float(x)))
	return ",".join(out)


static func vnums(v: Vector3) -> String:
	return num(v.x) + "," + num(v.y) + "," + num(v.z)


## ONode3D.numbers: the numbers of a text apart by commas (empty: none); null when one is not a number
static func numbers(text: String):
	if text.strip_edges().is_empty():
		return PackedFloat64Array()
	var out := PackedFloat64Array()
	for part in text.split(","):
		var p := part.strip_edges()
		if not p.is_valid_float():
			return null
		var f := p.to_float()
		if not is_finite(f):
			return null
		out.append(f)
	return out


## OShape.color as ONode3D reads it (r,g,b first): the colour 0xAARRGGBB, or -1 when there is none (empty, none)
static func colour(text: String) -> int:
	var t := text.strip_edges()
	var v = numbers(t)
	if v != null and v.size() == 3:
		return 0xff000000 | _c(v[0]) << 16 | _c(v[1]) << 8 | _c(v[2])
	return shape_colour(t)


static func _c(f: float) -> int:
	return clampi(int(floor(f + 0.5)), 0, 255)


## OShape.color: a name, r,g,b[,a] (whole numbers), #RGB / #RRGGBB / #AARRGGBB, a number; black when it cannot be read; -1
## for none
static func shape_colour(s: String) -> int:
	if s.strip_edges().is_empty() or s.to_lower() == "none":
		return -1
	match s.to_lower():
		"black":
			return 0xff000000
		"white":
			return 0xffffffff
		"red":
			return 0xffff0000
		"green":
			return 0xff00ff00
		"blue":
			return 0xff0000ff
		"yellow":
			return 0xffffff00
		"gray", "grey":
			return 0xff808080
		"transparent":
			return 0
	if s.find(",") > 0:
		var c := s.split(",")
		if c.size() == 3 or c.size() == 4:
			var v := [0, 0, 0, 255]
			for i in c.size():
				var p := c[i].strip_edges()
				if not p.is_valid_int():
					return 0xff000000
				v[i] = clampi(p.to_int(), 0, 255)
			return v[3] << 24 | v[0] << 16 | v[1] << 8 | v[2]
	if s.begins_with("#"):
		var h := s.substr(1)
		if h.length() == 3 and h.is_valid_hex_number():
			return 0xff000000 | ("0x" + h[0] + h[0]).hex_to_int() << 16 | ("0x" + h[1] + h[1]).hex_to_int() << 8 | ("0x" + h[2] + h[2]).hex_to_int()
		if h.length() == 6 and h.is_valid_hex_number():
			return 0xff000000 | h.hex_to_int()
		if h.length() == 8 and h.is_valid_hex_number():
			return h.hex_to_int() & 0xffffffff
	# (Color.decode: a whole number, 0x… or #…; opaque)
	var d := s.strip_edges()
	if d.is_valid_int():
		return 0xff000000 | (d.to_int() & 0xffffff)
	if (d.begins_with("0x") or d.begins_with("0X")) and d.substr(2).is_valid_hex_number():
		return 0xff000000 | (d.substr(2).hex_to_int() & 0xffffff)
	return 0xff000000


static func argb(s: String, fallback: int) -> int:
	var c := shape_colour(s)
	return fallback if c == -1 else c


static func colour_text(c: int) -> String:
	return "%d,%d,%d" % [(c >> 16) & 255, (c >> 8) & 255, c & 255]


## ONode3D.groupsOf: all, none or group numbers 1-32 → a mask; an error's text when not
static func groups_of(text: String):
	var t := text.strip_edges().to_lower()
	if t == "all" or t.is_empty():
		return -1
	if t == "none":
		return 0
	var m := 0
	for p in t.split(","):
		var s := p.strip_edges()
		if not s.is_valid_int() or s.to_int() < 1 or s.to_int() > 32:
			return HZ._t("collidesWith is all, none or groups from 1 to 32", "collidesWith は all、none、1〜32 の組の番号です")
		m |= 1 << (s.to_int() - 1)
	return m


static func groups_text(m: int) -> String:
	if m == -1:
		return "all"
	if m == 0:
		return "none"
	var out := PackedStringArray()
	for i in 32:
		if m & (1 << i):
			out.append(str(i + 1))
	return ",".join(out)


## Math3D.quatFromEuler: degrees, turned about Y, then X, then Z
static func quat_from_euler(x: float, y: float, z: float) -> Quaternion:
	return Quaternion(Vector3(0, 1, 0), deg_to_rad(y)) * Quaternion(Vector3(1, 0, 0), deg_to_rad(x)) * Quaternion(Vector3(0, 0, 1), deg_to_rad(z))


## Math3D.eulerFromQuat: degrees x,y,z (pitch in -90..90)
static func euler_from_quat(q: Quaternion) -> Vector3:
	var x := q.x
	var y := q.y
	var z := q.z
	var w := q.w
	var m12 := 2 * (y * z - w * x)
	var pitch := asin(clampf(-m12, -1, 1))
	var yaw: float
	var roll: float
	if absf(m12) < 0.999999:
		yaw = atan2(2 * (x * z + w * y), 1 - 2 * (x * x + y * y))
		roll = atan2(2 * (x * y + w * z), 1 - 2 * (x * x + z * z))
	else:
		yaw = atan2(-2 * (x * z - w * y), 1 - 2 * (y * y + z * z))
		roll = 0
	return Vector3(rad_to_deg(pitch), rad_to_deg(yaw), rad_to_deg(roll))


## Math3D.quatLookAt: -Z toward target from eye, +Y kept up as far as it can be
static func quat_look_at(eye: Vector3, target: Vector3) -> Quaternion:
	var f := target - eye
	if f.length() < 1e-9:
		return Quaternion.IDENTITY
	f = f.normalized()
	var up := Vector3(0, 1, 0)
	if absf(f.dot(up)) > 0.999:
		up = Vector3(0, 0, 1)
	var r := f.cross(up).normalized()
	var u := r.cross(f)
	return Basis(r, u, -f).get_rotation_quaternion()


## An emitter3D's particles and settings (its emitter element's, read once)
func particles() -> HZParticles3D:
	if _particles == null:
		_particles = HZParticles3D.new(self)
		if not hz_emitter.is_empty():
			_particles.read_attributes(hz_emitter)
	return _particles


# ---------------------------------------------------------------------------------------------- the space it is in

## The node it is placed in, or null (the space)
func parent_node() -> HZNode3D:
	var p := get_parent()
	return p as HZNode3D


## The row of the frame its materials read: its scene3D window's, else the card's (0)
func frame_row() -> int:
	var w := world()
	return w.frame_row if w != null else 0


func world() -> HZWorld3D:
	var p := get_parent()
	while p != null and not (p is HZWorld3D):
		p = p.get_parent()
	return p as HZWorld3D


## Shown: itself and every node it is in
func is_shown() -> bool:
	return is_visible_in_tree()


func world_position() -> Vector3:
	_settle()
	return global_transform.origin if is_inside_tree() else hz_position


func world_rotation() -> Quaternion:
	var q := drawn_rotation()
	var n: HZNode3D = self
	var p := parent_node()
	while p != null:
		if not n.attach_bone.is_empty():
			q = n._hold(n._held_frame == Engine.get_process_frames() and not p.dirty).basis.get_rotation_quaternion() * q
		q = p.drawn_rotation() * q
		n = p
		p = p.parent_node()
	return q


func short_name() -> String:
	# (in a card's or background's 3D space: card model3D / bkgnd model3D, as card button: ONode3D.typeName)
	var w := world()
	var layer := "" if w == null else ("bkgnd " if w.is_background() else "card ")
	return layer + bare_name()


## model3D "name" (model3D id n): without the layer's word (ONode3D.getShortShortName: the 3D space's nodes)
func bare_name() -> String:
	return KIND_WORDS[kind] + (" id " + str(hz_id) if hz_name.is_empty() else " \"" + hz_name + "\"")


## The nodes in it to be drawn again (what they take from it changed: its shader)
func _dirty_inside() -> void:
	for c in get_children():
		if c is HZNode3D:
			c.dirty = true
			c._dirty_inside()


func changed() -> void:
	dirty = true
	var w := world()
	if w != null:
		w.changed()


## The model OBJ text made (HZObj3D.mesh; ONode3D.setObjText): its own mesh, one slot a material; with no MTL colour the white
## of the .glb HyperZebra makes of it
func set_obj_mesh(made: Dictionary) -> void:
	read()
	asset = ""
	file_name = ""
	mesh_asset = ""
	clear_preset()
	materials.clear()
	script_mesh = {"positions": made.positions, "normals": made.normals, "uvs": made.uvs, "indices": made.indices,
		"slots": made.slots, "names": made.get("names", PackedStringArray()), "maps": made.get("maps", PackedStringArray())}
	color = 0xffffffff
	roughness = 0.8
	metallic = 0.0
	var mats: Array = made.materials
	for s in mats.size():
		var mt = mats[s]
		if mt == null:
			continue
		var mo := material_object(s)
		mo.set_property("color", "%d,%d,%d" % [(mt.color >> 16) & 255, (mt.color >> 8) & 255, mt.color & 255])
		if mt.alpha < 1.0:
			mo.set_property("alpha", str(mt.alpha))
		if mt.emissive != null:
			mo.set_property("emissive", "%d,%d,%d" % [(mt.emissive >> 16) & 255, (mt.emissive >> 8) & 255, mt.emissive & 255])
	changed()


## What a copy keeps (ONode3D.copyInto): every value of the node but these, which the copy has its own of or are set apart
const _NOT_COPIED := ["hz_kind", "hz_id", "hz_name", "hz_parent", "hz", "hz_materials", "hz_emitter", "hz_position", "hz_rotation",
	"hz_scale", "kind", "materials", "spawned", "dirty", "behavior_id", "soft_body", "animated_expressions"]


## Puts this node's values on n, a new node of the same kind (ONode3D.copyInto: duplicate, a template3D's model and its copies):
## its shape, finish, material3D changes, physics, walking, camera, light and emitter values, its place, turn and size; not its
## id, name, parent, template or script (the caller's)
func copy_values_to(n: HZNode3D) -> void:
	read()
	n.read()
	n.hz_kind = hz_kind
	n.kind = kind
	n.hz = hz.duplicate(true)
	n.hz_materials = hz_materials.duplicate(true)
	n.hz_emitter = hz_emitter.duplicate(true)
	for pr in n.get_property_list():
		if not (pr.usage & PROPERTY_USAGE_SCRIPT_VARIABLE):
			continue
		var k: String = pr.name
		if k.begins_with("_") or k in _NOT_COPIED:
			continue
		n.set(k, _copied(get(k)))
	n.materials = {}
	for s in materials:
		var m: Material3D = materials[s]
		var c := Material3D.new(n, m.slot)
		for pr in c.get_property_list():
			if pr.usage & PROPERTY_USAGE_SCRIPT_VARIABLE and not pr.name in ["node", "slot"]:
				c.set(pr.name, _copied(m.get(pr.name)))
		n.materials[s] = c
	if kind == EMITTER:
		var from := particles()
		var to := n.particles()
		for k in HZParticles3D.PROPERTIES:
			var v = from.property(k)
			if v != null:
				to.set_property(k, str(v))
	n.visible = visible
	n.hz_position = hz_position
	n.hz_rotation = hz_rotation
	n.hz_scale = hz_scale
	n.changed()


## A value as a copy keeps it: lists and objects of values copied, not shared
static func _copied(v: Variant) -> Variant:
	if v is Array or v is Dictionary:
		return v.duplicate(true)
	if v is RefCounted and not (v is Resource):
		var c = v.get_script().new() if v.get_script() != null else null
		if c == null:
			return v
		for pr in c.get_property_list():
			if pr.usage & PROPERTY_USAGE_SCRIPT_VARIABLE:
				c.set(pr.name, _copied(v.get(pr.name)))
		return c
	return v


# ---------------------------------------------------------------------------------------------- properties (ONode3D.property)

## A property's value, or null when it is not one of a node's
func property(p: String) -> Variant:
	read()
	if kind == EMITTER and p in HZParticles3D.PROPERTIES:
		return particles().property(p)
	if kind == MODEL:
		HZWalk3D.catch_up(self)  # (a walker read where its walk has taken it)
	if kind == CAMERA:
		HZFollow3D.catch_up(self)  # (a camera that follows: where it is now)
	match p:
		"nodetype":
			return KIND_NAMES[kind]
		"sharedproperties":
			return ",".join(shared)
		"position", "loc3d":
			return vnums(hz_position)
		"rotation":
			return vnums(euler_from_quat(hz_rotation))
		"quaternion":
			return nums([hz_rotation.x, hz_rotation.y, hz_rotation.z, hz_rotation.w])
		"transform":
			return nums([hz_position.x, hz_position.y, hz_position.z, hz_rotation.x, hz_rotation.y, hz_rotation.z, hz_rotation.w])
		"scale":
			return num(hz_scale.x) if hz_scale.x == hz_scale.y and hz_scale.y == hz_scale.z else vnums(hz_scale)
		"visible":
			return str(visible)
		"pickable":
			return str(pickable)
		"parent":
			var up := parent_node()
			return "" if up == null else up.short_name()
		"attachbone":
			return attach_bone
		"children":
			var out := PackedStringArray()
			for c in get_children():
				if c is HZNode3D:
					out.append(c.short_name())
			return "\n".join(out)
		"soundvolume":
			return num(sound_volume)
		"soundrange":
			return num(sound_range)
		"worldposition":
			return vnums(world_position())
		"worldrotation":
			return vnums(euler_from_quat(world_rotation()))
		"name":
			return hz_name
	if kind == MODEL:
		if not asset.is_empty() and p in MATERIAL_PROPERTIES:
			return "" if slot_count() == 0 else material_object(0).property(p)
		match p:
			"walkable":
				return str(walkable)
			"obstacle":
				return str(obstacle)
			"blockscamera":
				return HZFollow3D.BLOCKS_NAMES[blocks_camera]
			"turntowalk":
				return str(turn_to_walk)
			"walking":
				return str(HZWalk3D.walking(self))
			"walkspeed":
				return num(walk_speed)
			"turnspeed":
				return num(turn_speed)
			"walkradius":
				return num(walk_radius)
			"walkstride":
				return num(walk_stride)
			"walkanimation":
				return walk_animation
			"idleanimation":
				return idle_animation
			"animationblend":
				return num(animation_blend)
			"physics":
				return physics
			"mass":
				return num(mass)
			"friction":
				return num(friction)
			"bounce":
				return num(bounce)
			"damping":
				return num(damping)
			"collider":
				return collider
			"velocity":
				var b: HZPhysics3D.Body = HZ.physics3d.rigid_of(self) if HZ.physics3d != null else null
				return vnums(velocity if b == null else b.linear_velocity)
			"angularvelocity":
				var b: HZPhysics3D.Body = HZ.physics3d.rigid_of(self) if HZ.physics3d != null else null
				return vnums(angular_velocity if b == null else b.angular_velocity * (180 / PI))
			"awake":
				return str(HZ.physics3d != null and HZ.physics3d.awake(self))
			"grounded":
				return str(HZ.physics3d != null and HZ.physics3d.grounded(self))
			"occupants":
				return "" if HZ.physics3d == null else HZ.physics3d.occupants(self)
			"force":
				return vnums(force)
			"torque":
				return vnums(torque)
			"joint":
				return joint
			"jointto":
				return joint_to
			"jointpoint":
				return "" if joint_point == null else vnums(joint_point)
			"jointaxis":
				return vnums(joint_axis)
			"jointlimits":
				return "" if joint_limits == null else nums(Array(joint_limits))
			"jointmotor":
				return "" if joint_motor == null else nums(Array(joint_motor))
			"jointspring":
				return "" if joint_spring == null else nums(Array(joint_spring))
			"jointbreak":
				return "" if joint_break == null else nums(Array(joint_break))
			"collisiongroup":
				return str(collision_group)
			"collideswith":
				return groups_text(collides_with)
			"walk":
				return vnums(walk)
			"stepheight":
				return num(step_height)
			"maxslope":
				return num(max_slope)
			"pinned":
				return pinned
			"stiffness":
				return num(stiffness)
			"bendstiffness":
				return num(bend_stiffness)
			"pressure":
				return num(pressure)
			"thickness":
				return num(thickness)
			"wind":
				return vnums(wind)
			"asset":
				return asset
			"file":
				return file_name
			"materials":
				var out := PackedStringArray()
				for i in slot_count():
					out.append(slot_name(i))
				return "\n".join(out)
			"primitive":
				return "mesh" if script_mesh != null else primitive if asset.is_empty() and recipe.is_empty() and part_key.is_empty() else ""
			"recipe":
				return recipe
			"seed":
				var rs := HZPresets3D.recipe(recipe) if not recipe.is_empty() else null
				return "" if rs == null else str(rs.seed)
			"preset":
				var rp := HZPresets3D.recipe(recipe) if not recipe.is_empty() else null
				return "" if rp == null else rp.kind.id
			"open":
				return num(open) if is_hinge() else ""
			"path3d":
				var rq := HZPresets3D.recipe(recipe) if not recipe.is_empty() else null
				return "" if rq == null or rq.kind.param("path") == null else rq.text("path").replace(";", "\n")
			"presetpart":
				return part_key
			"orphanscripts":
				return orphan_scripts
			"spin":
				return num(spin)
			"pathfrom3d":
				return path_from
			"materialpreset":
				return ""
			"vertices":
				return _mesh_text("positions") if script_mesh != null else ""
			"triangles":
				return _mesh_text("indices") if script_mesh != null else ""
			"normals":
				return _mesh_text("normals") if script_mesh != null else ""
			"uvs":
				return _mesh_text("uvs") if script_mesh != null else ""
			"color", "colour":
				return colour_text(color)
			"alpha":
				return num(((color >> 24) & 255) / 255.0)
			"metallic":
				return num(metallic)
			"roughness":
				return num(roughness)
			"emissive":
				return colour_text(emissive)
			"unlit":
				return str(unlit)
			"doublesided":
				return str(double_sided)
			"flat":
				return str(flat)
			"toonsteps":
				return str(toon_steps)
			"bakedfrom":
				return baked_from
			"shader", "shaderparams", "shadercolor":
				return shaders.property(p)
			"outline":
				return outline
			"cutout":
				return str(cutout)
			"texture":
				return texture
			"normaltexture":
				return normal_texture
			"occlusiontexture":
				return occlusion_texture
			"emissivetexture":
				return emissive_texture
			"texturesmooth":
				return str(texture_smooth)
			"texturerepeat":
				return str(texture_repeat)
			"mapping":
				return "triplanar" if triplanar else "uv"
			"mappingsize":
				return num(mapping_size)
			"textureflow":
				return "" if flow == null else num(flow.x) + "," + num(flow.y)
			"roughnesstexture":
				return roughness_texture
			"specular":
				return specular_text(specular, shininess)
			"castsshadow":
				return str(casts_shadow)
			"trigger":
				return str(trigger)
			"animations":
				return "\n".join(animation_names())
			"expression":
				return expression
			"expressions":
				var names = expression_names()
				return "" if names == null else "\n".join(names)
			"handpose":
				return hand_pose
			"handposes":
				var f := figure()
				return "" if f == null else "\n".join((f.rig as HZFigures3D.Figure).hand_poses)
			"bones":
				var f := figure()
				return "" if f == null else "\n".join((f.rig as HZFigures3D.Figure).rig.names)
			"gaze":
				return "" if gaze == null else vnums(gaze)
			"animation":
				return animation
			"animationtime":
				return num(clip_time())
			"animationduration":
				return num(animation_duration())
			"animationspeed":
				return num(animation_speed)
			"animationlooping":
				return str(animation_looping)
			"animationplaying":
				return str(animation_playing())
	if kind == CAMERA:
		match p:
			"projection":
				return "orthographic" if orthographic else "perspective"
			"fieldofview":
				return num(field_of_view)
			"near":
				return num(near)
			"far":
				return num(far)
			"height":
				return num(ortho_height)
			"rect", "rectangle":
				return "" if view_rect.is_empty() else "%d,%d,%d,%d" % [view_rect[0], view_rect[1], view_rect[2], view_rect[3]]
			"layer":
				return str(layer)
			"view":
				return vnums(hz_position) + "," + vnums(euler_from_quat(hz_rotation)) + "," + num(field_of_view)
			"viewoffset":
				return nums(Array(view_offset))
			"followtarget":
				return follow_target
			"following":
				return str(HZFollow3D.following(self))
			"followdistance":
				return num(follow_distance) if is_nan(follow_distance_max) else num(follow_distance) + "," + num(follow_distance_max)
			"followpitch":
				return num(follow_pitch)
			"followyaw":
				return num(follow_yaw)
			"followoffset":
				return nums(Array(follow_offset))
			"followbehind":
				return HZFollow3D.BEHIND_NAMES[follow_behind]
			"followlag":
				return nums(Array(follow_lag))
			"followturnlag":
				return num(follow_turn_lag)
			"followlookahead":
				return num(follow_look_ahead)
			"followdeadzone":
				return num(follow_deadzone)
			"followbounds":
				return bounds_text(follow_bounds)
			"followavoid":
				return str(follow_avoid)
			"followcontrol":
				return str(follow_control)
			"followturnspeed":
				return nums(Array(follow_turn_speed))
	if kind == LIGHT:
		match p:
			"lighttype":
				return "spot" if spot_light else "point" if point_light else "directional"
			"innerconeangle":
				return num(inner_cone)
			"outerconeangle":
				return num(outer_cone)
			"color", "colour":
				return colour_text(light_color)
			"intensity":
				return num(intensity)
			"range":
				return num(light_range)
			"shadows":
				return str(shadows)
			"direction":
				return vnums(hz_rotation * Vector3(0, 0, -1))
	return null


static func specular_text(strength: float, shine: float) -> String:
	return "" if strength < 0 else num(strength) + "," + num(shine)


# ---------------------------------------------------------------------------------------------- setting them

static func _need(p: String, n: int) -> String:
	return HZ._t("%s needs %d numbers" % [p, n], "%s には数が %d 個必要です" % [p, n])


static func _need_number(p: String) -> String:
	return HZ._t("%s requires a number" % p, "%sには数値が必要です" % p)


static func _need_bool(p: String) -> String:
	return HZ._t("%s must be true or false" % p, "%s は true か false にしてください" % p)


static func _need_colour(p: String) -> String:
	return HZ._t("%s needs a colour (r,g,b)" % p, "%s には色(r,g,b)が必要です" % p)


static func _cannot_set(p: String) -> String:
	return HZ._t("%s cannot be set" % p, "%s は変えられません" % p)


## A number of a value (null: not one)
static func one_number(v: String):
	var n = numbers(v)
	return n[0] if n != null and n.size() == 1 else null


static func vec3(v: String):
	var n = numbers(v)
	return Vector3(n[0], n[1], n[2]) if n != null and n.size() == 3 else null


static func truth(v: String):
	var t := v.strip_edges().to_lower()
	return true if t == "true" else false if t == "false" else null


## Sets a property: "" when done, null when it is not one of a node's, else the error's text (ONode3D.setProperty)
func set_property(p: String, value: String) -> Variant:
	read()
	var v := value.strip_edges()
	if kind == EMITTER and p in HZParticles3D.PROPERTIES:
		return particles().set_property(p, value)
	if p in ["position", "loc3d", "rotation", "quaternion", "transform", "worldposition", "worldrotation", "parent", "walk"] and kind == MODEL:
		var w := world()
		if w != null:
			w.stop_walk(self)
	if p in ["position", "loc3d", "rotation", "quaternion", "transform", "worldposition", "worldrotation", "view"] and kind == CAMERA:
		HZFollow3D.placed(self) # (a script that places a camera that follows sets it aside where it is: §5)
	if kind == MODEL:
		match p:
			"blockscamera":
				var k := HZFollow3D.BLOCKS_NAMES.find(v.to_lower())
				if k < 0:
					return HZ._t("blocksCamera is auto, true or false", "blocksCamera は auto・true・false です")
				blocks_camera = k
				changed()
				return ""
			"turntowalk":
				var b = truth(v)
				if b == null:
					return _need_bool(p)
				turn_to_walk = b
				changed()
				return ""
			"walkable", "obstacle":
				var b = truth(v)
				if b == null:
					return _need_bool(p)
				if p == "walkable":
					walkable = b
				else:
					obstacle = b
				changed()
				return ""
			"walking":
				var b = truth(v)
				if b == null:
					return _need_bool(p)
				if b:
					if not HZWalk3D.walking(self):
						return HZ._t("Use walk3D model3D … to … to set it walking", "歩かせるには walk3D model3D … to … を使います")
				else:
					HZWalk3D.stop(self)
				return ""
			"walkspeed", "turnspeed":
				var f = one_number(v)
				if f == null:
					return _need_number(p)
				if not (f > 0):
					return HZ._t("%s must be above 0" % p, "%s は 0 より大きくしてください" % p)
				if p == "walkspeed":
					walk_speed = f
				else:
					turn_speed = f
				return ""
			"walkradius", "walkstride", "animationblend":
				var f = one_number(v)
				if f == null:
					return _need_number(p)
				set({"walkradius": "walk_radius", "walkstride": "walk_stride", "animationblend": "animation_blend"}[p], maxf(0, f))
				return ""
			"walkanimation", "idleanimation":
				if not v.is_empty():
					var c := clip_index(v)
					if c < 0:
						return HZ._t("No such animation: %s" % v, "そのアニメーションはありません: %s" % v)
					v = animation_names()[c]
				if p == "walkanimation":
					walk_animation = v
				else:
					idle_animation = v
				return ""
	match p:
		"sharedproperties":
			var s := PackedStringArray()
			for w in v.split(","):
				var k := w.strip_edges().to_lower()
				if k.is_empty():
					continue
				if k == "transform":
					for t in ["position", "rotation", "scale"]:
						if not t in s:
							s.append(t)
					continue
				if not k in CARD_PROPERTIES:
					return HZ._t("sharedProperties takes position, rotation, scale and visible: %s" % w.strip_edges(), "sharedProperties は position・rotation・scale・visible です: %s" % w.strip_edges())
				if not k in s:
					s.append(k)
			s.sort()
			shared = s
			changed()
			return ""
		"name":
			hz_name = v
			changed()
			return ""
		"position", "loc3d":
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			hz_position = n
			changed()
			return ""
		"rotation":
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			hz_rotation = quat_from_euler(n.x, n.y, n.z)
			changed()
			return ""
		"quaternion":
			var n = numbers(v)
			if n == null or n.size() != 4:
				return _need(p, 4)
			hz_rotation = _qnorm(n[0], n[1], n[2], n[3])
			changed()
			return ""
		"transform":
			var n = numbers(v)
			if n == null or n.size() != 7:
				return _need(p, 7)
			hz_position = Vector3(n[0], n[1], n[2])
			hz_rotation = _qnorm(n[3], n[4], n[5], n[6])
			changed()
			return ""
		"scale":
			var n = numbers(v)
			if n != null and n.size() == 1:
				n = PackedFloat64Array([n[0], n[0], n[0]])
			if n == null or n.size() != 3:
				return HZ._t("scale needs 1 or 3 numbers", "scale には数が 1 つか 3 つ必要です")
			hz_scale = Vector3(n[0], n[1], n[2])
			changed()
			return ""
		"visible":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			visible = b
			changed()
			return ""
		"pickable":
			if kind == EMITTER:
				return HZ._t("An emitter3D is never hit by clicks", "emitter3D はクリックに当たりません")
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			pickable = b
			changed()
			return ""
		"nodetype":
			return HZ._t("nodeType cannot be set", "nodeType は変えられません")
		"parent":
			var w := world()
			if v.is_empty() or v.to_lower() == "none":
				if w != null:
					w.set_parent_node(self, null)
				return ""
			var up: HZNode3D = w.node_named(v) if w != null else null
			if up == null:
				return HZ._t("No such node in this scene: %s" % v, "このシーンにそのノードはありません: %s" % v)
			return w.set_parent_node(self, up)
		"attachbone":
			if v.is_empty():
				attach_bone = ""
				_place()
				changed()
				return ""
			var up := parent_node()
			var f := up.figure() if up != null else null
			if f == null or not (f.rig as HZFigures3D.Figure).rig.index.has(v):
				return HZ._t("No such bone in the model3D it is in: %s" % v, "入っている model3D にその骨はありません: %s" % v)
			attach_bone = v
			_place()
			changed()
			up.changed()
			return ""
		"worldposition":
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			set_world_position(n)
			return ""
		"worldrotation":
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			set_world_rotation(quat_from_euler(n.x, n.y, n.z))
			return ""
		"soundvolume":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			sound_volume = clampf(f, 0, 100)
			return ""
		"soundrange":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			sound_range = maxf(0.25, f)
			return ""
		"sound3d", "children":
			return _cannot_set(p)
	if kind == MODEL and not asset.is_empty() and p in MATERIAL_PROPERTIES:
		# (a model from a file: its colour and finish set for every slot at once; material3D sets one)
		for i in slot_count():
			var e = material_object(i).set_property(p, value)
			if e is String and e != "":
				return e
		changed()
		return ""
	if kind == MODEL:
		var r = _set_model(p, v, value)
		if r != null:
			if r == "":
				changed()
			return r
	if kind == CAMERA:
		var r = _set_camera(p, v)
		if r != null:
			if r == "":
				changed()
			return r
	if kind == LIGHT:
		var r = _set_light(p, v)
		if r != null:
			if r == "":
				changed()
			return r
	return null


static func _qnorm(x: float, y: float, z: float, w: float) -> Quaternion:
	var l := sqrt(x * x + y * y + z * z + w * w)
	return Quaternion.IDENTITY if l == 0 else Quaternion(x / l, y / l, z / l, w / l)


func _set_model(p: String, v: String, value: String) -> Variant:
	match p:
		"primitive":
			if not HZShapes3D.is_primitive(v):
				return HZ._t("primitive must be box, plane, sphere, cylinder or capsule (with its sizes)",
					"primitive は box、plane、sphere、cylinder、capsule のどれか(と大きさ)にしてください")
			var e := _check_pieces(v)
			if e != "":
				return e
			recipe = ""
			part_key = ""
			primitive = v
			asset = ""
			file_name = ""
			materials.clear()
			script_mesh = null
			mesh_asset = ""
			return ""
		"asset":
			if v.is_empty():
				asset = ""
				file_name = ""
				materials.clear()
				script_mesh = null
				return ""
			if not v.begins_with(ASSETS) or v.contains("..") or not v.ends_with(".glb") or not FileAccess.file_exists(FILES + v):
				return HZ._t("No such model in the stack: %s" % v, "スタックにそのモデルはありません: %s" % v)
			if v != asset:
				asset = v
				materials.clear()
			script_mesh = null
			return ""
		"color", "colour":
			var c := colour(v)
			if c == -1:
				return _need_colour(p)
			color = (color & 0xff000000) | (c & 0xffffff)
			return ""
		"alpha":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			color = (color & 0xffffff) | (int(round(clampf(f, 0, 1) * 255)) << 24)
			return ""
		"metallic", "roughness":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			set(p, clampf(f, 0, 1))
			return ""
		"emissive":
			var c := colour(v)
			if c == -1:
				return _need_colour(p)
			emissive = c
			return ""
		"unlit", "doublesided", "flat", "cutout", "castsshadow", "trigger", "texturesmooth", "texturerepeat":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			set({"unlit": "unlit", "doublesided": "double_sided", "flat": "flat", "cutout": "cutout", "castsshadow": "casts_shadow",
				"trigger": "trigger", "texturesmooth": "texture_smooth", "texturerepeat": "texture_repeat"}[p], b)
			return ""
		"bakedfrom":
			return _cannot_set(p)
		"toonsteps":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			toon_steps = clampi(int(round(f)), 0, 8)
			return ""
		"shader", "shaderparams", "shadercolor", "shadercolour":
			var r = shaders.set_property(p, value)
			_dirty_inside() # (the nodes in it without a shader of their own draw with its: drawn_shaders)
			return r
		"outline":
			if not v.strip_edges().is_empty() and outline_of(v).is_empty():
				return HZ._t("An outline is a width in metres (above 0), and maybe a colour: 0.01, 0,0,0",
					"outline はメートル単位の太さ(0 より大きい)と、あれば色です: 0.01, 0,0,0")
			outline = v
			return ""
		"texture", "normaltexture", "occlusiontexture", "emissivetexture", "roughnesstexture":
			var t = HZTextures3D.canonical(value)
			if t is Dictionary:
				return t.error
			set({"texture": "texture", "normaltexture": "normal_texture", "occlusiontexture": "occlusion_texture",
				"emissivetexture": "emissive_texture", "roughnesstexture": "roughness_texture"}[p], "" if t == "none" else t)
			return ""
		"mapping":
			if v.to_lower() == "triplanar":
				triplanar = true
			elif v.to_lower() == "uv" or v.is_empty():
				triplanar = false
			else:
				return HZ._t("mapping is uv or triplanar", "mapping は uv か triplanar です")
			return ""
		"mappingsize":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			mapping_size = maxf(0.01, f)
			return ""
		"textureflow":
			if v.is_empty() or v.to_lower() == "none":
				flow = null
				return ""
			var n = numbers(v)
			if n == null or n.size() != 2:
				return _need(p, 2)
			flow = null if n[0] == 0 and n[1] == 0 else Vector2(n[0], n[1])
			return ""
		"specular":
			var sp = specular_value(p, v, shininess)
			if sp is String:
				return sp
			specular = sp[0]
			shininess = sp[1]
			return ""
		"physics":
			var t := v.to_lower()
			if not t in PHYSICS:
				return HZ._t("physics is none, static, dynamic, kinematic, character, cloth or soft", "physics は none・static・dynamic・kinematic・character・cloth・soft のどれかです")
			physics = t
			return ""
		"mass":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			mass = maxf(0.0001, f)
			return ""
		"friction", "damping", "stepheight", "bounce", "maxslope", "stiffness", "bendstiffness", "pressure", "thickness":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			match p:
				"bounce":
					bounce = clampf(f, 0, 1)
				"maxslope":
					max_slope = clampf(f, 0, 89)
				"stiffness":
					stiffness = clampf(f, 0, 1)
				"bendstiffness":
					bend_stiffness = clampf(f, 0, 1)
				"pressure":
					pressure = clampf(f, 0, 10)
				"thickness":
					thickness = clampf(f, 0.001, 1)
				_:
					set({"friction": "friction", "damping": "damping", "stepheight": "step_height"}[p], maxf(0, f))
			return ""
		"collider":
			# (each part a kind HyperZebra knows, its sizes before " at x,y,z" none below 0: ONode3D's collider)
			var c := v.to_lower() if not v.is_empty() else "auto"
			for part in c.split(";"):
				var pt := part.strip_edges()
				var w0 := pt.get_slice(" ", 0)
				if not w0 in ["auto", "box", "sphere", "capsule", "hull", "mesh"]:
					return HZ._t("collider is auto, box hx,hy,hz, sphere r, capsule r,halfHeight, hull or mesh",
						"collider は auto・box hx,hy,hz・sphere r・capsule r,halfHeight・hull・mesh のどれかです")
				var sizes := pt.substr(w0.length()).strip_edges() if pt.length() > w0.length() else ""
				if sizes.begins_with("at "):
					sizes = ""
				elif sizes.find(" at ") >= 0:
					sizes = sizes.substr(0, sizes.find(" at "))
				for f in sizes.replace(" ", "").split(",", false):
					if f.is_valid_float() and (f.to_float() < 0 or is_nan(f.to_float()) or is_inf(f.to_float())):
						return HZ._t("A collider's sizes cannot be below 0: ", "当たりの大きさは 0 より小さくできません: ") + pt
			collider = c
			return ""
		"velocity", "angularvelocity", "force", "torque", "wind", "walk", "jointaxis":
			# (empty: none, for the ones a script turns off)
			var n = Vector3.ZERO if v.strip_edges().is_empty() and p in ["force", "torque", "wind", "walk"] else vec3(v)
			if n == null:
				return _need(p, 3)
			set({"velocity": "velocity", "angularvelocity": "angular_velocity", "force": "force", "torque": "torque", "wind": "wind",
				"walk": "walk", "jointaxis": "joint_axis"}[p], n)
			# (a body of the physics now: told at once)
			var b: HZPhysics3D.Body = HZ.physics3d.rigid_of(self) if HZ.physics3d != null else null
			if b != null and p in ["velocity", "angularvelocity", "walk"]:
				if p == "velocity":
					b.told(n - b.linear_velocity, Vector3.ZERO)
					b.linear_velocity = n
				elif p == "angularvelocity":
					b.told(Vector3.ZERO, n * (PI / 180) - b.angular_velocity)
					b.angular_velocity = n * (PI / 180)
				else:
					b.walk = Vector3(n.x, 0, n.z)
				b.sleeping = false
			return ""
		"awake":
			var on = truth(v)
			if on == null:
				return _need_bool(p)
			if HZ.physics3d != null:
				HZ.physics3d.set_awake(self, on)
			return ""
		"grounded", "occupants":
			return _cannot_set(p)
		"joint":
			var t := v.to_lower()
			if not t in ["none", "fixed", "hinge", "ball", "slider", "distance"]:
				return HZ._t("joint is none, fixed, hinge, ball, slider or distance", "joint は none・fixed・hinge・ball・slider・distance のどれかです")
			joint = t
			return ""
		"jointto":
			# (a node of this scene, not itself: ONode3D's jointTo)
			if not v.strip_edges().is_empty():
				var to := HZPhysics3D._node_named(self, v, true)
				if to == null:
					return HZ._t("No such node in this scene: ", "このシーンにそのノードはありません: ") + v
				if to == self:
					return HZ._t("A node cannot be joined to itself", "ノードを自分自身にはつなげません")
			joint_to = v
			return ""
		"jointpoint":
			if v.is_empty():
				joint_point = null
				return ""
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			joint_point = n
			return ""
		"jointlimits", "jointmotor", "jointspring", "jointbreak":
			if v.is_empty():
				set(_snake(p.replace("joint", "joint_")), null)
				return ""
			var n = numbers(v)
			if n == null or n.is_empty():
				return _need_number(p)
			set({"jointlimits": "joint_limits", "jointmotor": "joint_motor", "jointspring": "joint_spring", "jointbreak": "joint_break"}[p], n)
			return ""
		"collisiongroup":
			var f = one_number(v)
			if f == null or f < 1 or f > 32 or f != floor(f):
				return HZ._t("collisionGroup is a group from 1 to 32", "collisionGroup は 1〜32 の組の番号です")
			collision_group = int(f)
			return ""
		"collideswith":
			var g = groups_of(v)
			if g is String:
				return g
			collides_with = g
			return ""
		"pinned":
			pinned = v
			return ""
		"spin":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			spin = f
			return ""
		"orphanscripts":
			orphan_scripts = value
			return ""
		"vertices", "triangles", "normals", "uvs":
			make_script_mesh()
			return _mesh_set(p, value)
		"animation":
			stop_animation()
			_blend = animation_blend > 0
			if v.is_empty():
				animation = ""
				animation_time = 0
				_animate()
				changed()
				return ""
			var c := clip_index(v)
			if c < 0:
				return HZ._t("No such animation: %s" % v, "そのアニメーションはありません: %s" % v)
			animation = animation_names()[c]
			animation_time = 0
			_animate()
			changed()
			return ""
		"animationtime":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			var d := animation_duration()
			var t: float = maxf(0, minf(d, f) if d > 0 else 0.0)
			if _playing:
				_start_playing(t)
			else:
				animation_time = t
				_animate()
				changed()
			return ""
		"animationspeed":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if _playing:
				var t := clip_time()
				animation_speed = f
				_start_playing(t)
			else:
				animation_speed = f
			return ""
		"animationlooping":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			if _playing:
				var t := clip_time()
				animation_looping = b
				_start_playing(t)
			else:
				animation_looping = b
			return ""
		"animationplaying":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			if not b:
				stop_animation()
				return ""
			if _playing:
				return ""
			if animation.is_empty():
				return play_animation("", animation_looping)
			var t := animation_time
			var d := animation_duration()
			if not animation_looping and ((t >= d) if animation_speed >= 0 else (t <= 0)):
				t = 0.0 if animation_speed >= 0 else d
			_start_playing(t)
			return ""
		"animations", "animationduration", "expressions", "handposes", "bones":
			return _cannot_set(p)
		"expression":
			var names = expression_names()
			if names == null:
				return HZ._t("Only a figure preset or a model with shape keys has an expression",
					"表情があるのは人物のプリセットとシェイプキーのあるモデルだけです")
			var parsed := HZExpressions3D.parse(names, v)
			if parsed.has("bad"):
				return HZ._t("No such expression: %s. Use one of: %s" % [parsed.bad, ", ".join(names)],
					"その表情はありません: %s。次のどれかを使ってください: %s" % [parsed.bad, ", ".join(names)])
			expression = v.strip_edges()
			changed()
			return ""
		"handpose":
			var f := figure()
			if f == null or (f.rig as HZFigures3D.Figure).hand_poses.is_empty():
				return HZ._t("Only a figure with hands has a handPose", "handPose があるのは手のある人だけです")
			var poses := (f.rig as HZFigures3D.Figure).hand_poses
			var hp := HZFigures3D.hand_pose(f.rig, v)
			if hp.has("bad"):
				return HZ._t("No such hand pose: %s. Use one of: %s (and left, right)" % [hp.bad, ", ".join(poses)],
					"その手の形はありません: %s。次のどれかを使ってください: %s(と left・right)" % [hp.bad, ", ".join(poses)])
			hand_pose = v.strip_edges()
			changed()
			return ""
		"gaze":
			# (kept and read back as HyperZebra has it; the head and eyes do not turn to it in Godot yet)
			if figure() == null:
				return HZ._t("Only a figure preset has a gaze", "視線があるのは人・動物のプリセットだけです")
			if v.is_empty():
				gaze = null
			else:
				var g = vec3(v)
				if g == null:
					return _need(p, 3)
				gaze = g
			changed()
			return ""
		"materialpreset":
			var look = HZMaterialPresets3D.look(v)
			if look == null:
				return HZ._t("No such material preset: %s. Use one of: %s" % [v, ", ".join(HZMaterialPresets3D.ids())],
					"そのような質感のプリセットはありません: %s。次のどれかにしてください: %s" % [v, ", ".join(HZMaterialPresets3D.ids())])
			if not asset.is_empty():
				for i in slot_count():
					material_object(i).set_property("preset", v)
				return ""
			HZMaterialPresets3D.into_node(self, look)
			return ""
		"recipe":
			if v.is_empty():
				# (what it makes stays as a primitive box: the parts go)
				clear_preset()
				changed()
				return ""
			return apply_recipe(v)
		"seed":
			if recipe.is_empty():
				return HZ._t("The seed is a preset's: this model3D has no recipe", "seed はプリセットのものです。この model3D にはレシピがありません")
			if not v.strip_edges().is_valid_int():
				return HZ._t("A seed is a whole number", "seed は整数です")
			var r := HZPresets3D.recipe(recipe)
			return apply_recipe(r.with_values({}, v.strip_edges().to_int()).canonical())
		"preset":
			return HZ._t("Set the recipe of a model3D to make it a preset's (set the recipe of model3D 1 to \"room/box\")",
				"プリセットで作るには model3D の recipe を設定します(set the recipe of model3D 1 to \"room/box\")")
		"open":
			if not is_hinge():
				return HZ._t("Only a door of a preset opens", "開けられるのはプリセットのドアだけです")
			var o = one_number(v)
			if o == null:
				return _need_number(p)
			open = clampf(o, 0, 1)
			var part := preset_part()
			hz_rotation = _part_turn(part, open)
			_place()
			changed()
			return ""
		"path3d":
			return HZ._t("The %s of a model3D is not in the Godot runtime yet" % p, "model3D の %s は Godot のランタイムにまだありません" % p)
	return null


func _set_camera(p: String, v: String) -> Variant:
	match p:
		"projection":
			if v.to_lower() == "orthographic":
				orthographic = true
			elif v.to_lower() == "perspective":
				orthographic = false
			else:
				return HZ._t("projection is perspective or orthographic", "projection は perspective か orthographic です")
			return ""
		"fieldofview":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if f <= 0 or f >= 180:
				return HZ._t("fieldOfView must be between 0 and 180", "fieldOfView は 0 と 180 の間にしてください")
			field_of_view = f
			return ""
		"near", "far", "height":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if not (f > 0):
				return HZ._t("%s must be above 0" % p, "%s は 0 より大きくしてください" % p)
			set({"near": "near", "far": "far", "height": "ortho_height"}[p], f)
			return ""
		"rect", "rectangle":
			if v.is_empty():
				view_rect = PackedInt32Array()
				return ""
			var n = numbers(v)
			if n == null or n.size() != 4 or not (n[2] > n[0] and n[3] > n[1]):
				return HZ._t("rect needs left,top,right,bottom", "rect には left,top,right,bottom が必要です")
			view_rect = PackedInt32Array([int(n[0]), int(n[1]), int(n[2]), int(n[3])])
			return ""
		"layer":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			layer = int(f)
			return ""
		"view":
			# x,y,z, the rotation's degrees and the field of view at once (FOLLOW-CAMERA-3D-SPEC-ja.md §3.5)
			var n = numbers(v)
			if n == null or n.size() != 7:
				return _need(p, 7)
			if n[6] <= 0 or n[6] >= 180:
				return HZ._t("fieldOfView must be between 0 and 180", "fieldOfView は 0 と 180 の間にしてください")
			hz_position = Vector3(n[0], n[1], n[2])
			hz_rotation = quat_from_euler(n[3], n[4], n[5])
			field_of_view = n[6]
			return ""
		"viewoffset":
			# what the picture alone is moved by (not kept: the stack is not changed by it)
			var n = PackedFloat64Array([0, 0, 0, 0, 0, 0, 0]) if v.is_empty() else numbers(v)
			if n == null or n.size() != 7:
				return _need(p, 7)
			view_offset = n
			return ""
	var f = _set_follow(p, v)
	if f != null:
		return f
	return null


## Sets one of a camera's follow… properties (ONode3D.followProperty): "" or the error; null when p is not one
func _set_follow(p: String, v: String) -> Variant:
	match p:
		"followtarget":
			var t := v
			if t.length() > 1 and t.begins_with("\"") and t.ends_with("\"") and t.find("\"", 1) == t.length() - 1:
				t = t.substr(1, t.length() - 2).strip_edges()
			var all := PackedStringArray()
			for line in t.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
				var one := line.strip_edges()
				if one.length() > 1 and one.begins_with("\"") and one.ends_with("\"") and one.find("\"", 1) == one.length() - 1:
					one = one.substr(1, one.length() - 2).strip_edges()
				if one.is_empty():
					continue
				if one.contains(",") and HZFollow3D.point(one) == null and not one.contains("\""):
					return HZ._t("followTarget is 3D objects or points x,y,z, one a line", "followTarget は 3D オブジェクトか点 x,y,z で、1 行に 1 つです")
				var w := world()
				if w != null and w.node_named(one) == self:
					return HZ._t("A camera3D cannot follow itself", "camera3D は自分を追えません")
				all.append(one)
			var was := follow_target
			follow_target = "\n".join(all)
			HZFollow3D.target_set(self, was, follow_target)
			if not follow_target.is_empty() and HZ.tweens != null:
				HZ.tweens.was_set(self, "transform") # (a tween that places it would set it aside again: the later one has it)
			return ""
		"following":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			if b and not follow_target.is_empty() and HZ.tweens != null:
				HZ.tweens.was_set(self, "transform")
			HZFollow3D.set_following(self, b)
			return ""
		"followdistance":
			var f = numbers(v)
			if f == null or f.size() < 1 or f.size() > 2:
				return HZ._t("followDistance is a distance, or the nearest and the furthest (m)", "followDistance は距離、または一番近いところと遠いところ (m) です")
			for x in f:
				if not (x >= 0):
					return HZ._t("%s cannot be below 0" % "followDistance", "%s は 0 より小さくできません" % "followDistance")
			follow_distance = minf(f[0], f[1]) if f.size() == 2 else f[0]
			follow_distance_max = maxf(f[0], f[1]) if f.size() == 2 else NAN
			return ""
		"followpitch":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if f < -90 or f > 90:
				return HZ._t("followPitch is -90 to 90", "followPitch は -90 から 90 です")
			follow_pitch = f
			return ""
		"followyaw":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			follow_yaw = f
			HZFollow3D.control_set(self)
			return ""
		"followoffset":
			var f = numbers(v)
			if f == null or f.size() != 3:
				return _need(p, 3)
			follow_offset = f
			return ""
		"followbehind":
			var k := HZFollow3D.BEHIND_NAMES.find(v.to_lower())
			if k < 0:
				return HZ._t("followBehind is none, moving or front", "followBehind は none・moving・front です")
			follow_behind = k
			return ""
		"followlag":
			var f = numbers(v)
			if f == null or f.size() < 1 or f.size() > 2:
				return HZ._t("%s needs %s numbers" % [p, "1-2"], "%s には数が %s 個必要です" % [p, "1-2"])
			for x in f:
				if not (x >= 0 and x <= 0.99):
					return HZ._t("followLag is 0 to 0.99", "followLag は 0 から 0.99 です")
			follow_lag = f
			return ""
		"followturnlag":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if not (f >= 0 and f <= 0.99):
				return HZ._t("followTurnLag is 0 to 0.99", "followTurnLag は 0 から 0.99 です")
			follow_turn_lag = f
			return ""
		"followlookahead", "followdeadzone":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			var nm := "followLookAhead" if p == "followlookahead" else "followDeadzone"
			if f < 0:
				return HZ._t("%s cannot be below 0" % nm, "%s は 0 より小さくできません" % nm)
			if p == "followlookahead":
				follow_look_ahead = f
			else:
				follow_deadzone = f
			return ""
		"followbounds":
			var b = bounds_of(v)
			if b == null:
				return HZ._t("followBounds is x1,y1,z1,x2,y2,z2 (an item left empty: no edge that way)", "followBounds は x1,y1,z1,x2,y2,z2 です(空の項目: その向きには端なし)")
			follow_bounds = null if b.is_empty() else b
			return ""
		"followavoid", "followcontrol":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			if p == "followavoid":
				follow_avoid = b
			else:
				follow_control = b
				HZFollow3D.control_set(self)
			return ""
		"followturnspeed":
			var f = numbers(v)
			if f == null or f.size() < 1 or f.size() > 2:
				return HZ._t("%s needs %s numbers" % [p, "1-2"], "%s には数が %s 個必要です" % [p, "1-2"])
			follow_turn_speed = f if f.size() == 2 else PackedFloat64Array([f[0], f[0]])
			return ""
	return null


func _set_light(p: String, v: String) -> Variant:
	match p:
		"lighttype":
			match v.to_lower():
				"directional":
					point_light = false
					spot_light = false
				"point":
					point_light = true
					spot_light = false
				"spot":
					point_light = true
					spot_light = true
				_:
					return HZ._t("lightType is directional, point or spot", "lightType は directional・point・spot のどれかです")
			return ""
		"innerconeangle", "outerconeangle":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			if p == "innerconeangle":
				inner_cone = clampf(f, 0, 90)
			else:
				outer_cone = clampf(f, 0.1, 90)
			return ""
		"color", "colour":
			var c := colour(v)
			if c == -1:
				return _need_colour(p)
			light_color = c
			return ""
		"intensity":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			intensity = maxf(0, f)
			return ""
		"range":
			var f = one_number(v)
			if f == null:
				return _need_number(p)
			light_range = maxf(0, f)
			return ""
		"shadows":
			var b = truth(v)
			if b == null:
				return _need_bool(p)
			shadows = b
			return ""
		"direction":
			var n = vec3(v)
			if n == null:
				return _need(p, 3)
			hz_rotation = quat_look_at(Vector3.ZERO, n)
			return ""
	return null


## specular as a script sets it: strength[,shininess] or empty / none → [strength (-1 none), shininess], else the error's text
static func specular_value(p: String, v: String, shine: float) -> Variant:
	if v.is_empty() or v.to_lower() == "none":
		return [-1.0, shine]
	var f = numbers(v)
	if f == null or f.size() < 1 or f.size() > 2:
		return HZ._t("specular needs a strength from 0 to 1, and a shininess from 1 to 1000", "specular には強さ(0〜1)と鋭さ(1〜1000)が必要です")
	return [clampf(f[0], 0, 1), clampf(f[1], 1, 1000) if f.size() > 1 else shine]


static func _check_pieces(text: String) -> String:
	var w := text.strip_edges().split(" ", false, 1)
	var n = numbers(w[1] if w.size() > 1 else "")
	if n == null:
		return ""
	var k := w[0].to_lower()
	var r := 1 if k == "sphere" else 2 if k in ["cylinder", "capsule"] else -1
	var b := 2 if k == "sphere" else 3 if k == "capsule" else -1
	if r >= 0 and n.size() > r and n[r] > HZShapes3D.MAX_ROUND or b >= 0 and n.size() > b and n[b] > HZShapes3D.MAX_BANDS:
		return HZ._t("A %s can have at most %d pieces round and %d bands" % [k, HZShapes3D.MAX_ROUND, HZShapes3D.MAX_BANDS],
			"%s は周りに %d、帯に %d までです" % [k, HZShapes3D.MAX_ROUND, HZShapes3D.MAX_BANDS])
	if k == "box" and n.size() > 3 and n[3] > 128 or k == "plane" and n.size() > 4 and n[4] > 256:
		return HZ._t("A %s can be split at most %s times" % [k, "128" if k == "box" else "256"], "%s は %s 回までしか分けられません" % [k, "128" if k == "box" else "256"])
	return ""


func set_world_position(wp: Vector3) -> void:
	var up := parent_node()
	hz_position = wp if up == null else up.world_transform().affine_inverse() * wp
	changed()


func set_world_rotation(q: Quaternion) -> void:
	var up := parent_node()
	hz_rotation = q if up == null else (up.world_rotation().inverse() * q).normalized()
	changed()


## Turns the node toward a point (lookAt)
func look_at_point(target: Vector3) -> void:
	HZFollow3D.placed(self)
	hz_rotation = quat_look_at(hz_position, target)
	changed()


## Where following has put it: a world place and turn (ONode3D.followPlace; the stack is not changed by it)
func follow_place(at: Vector3, turn: Quaternion) -> void:
	var up := parent_node()
	hz_position = at if up == null else up.world_transform().affine_inverse() * at
	hz_rotation = (turn if up == null else up.world_rotation().inverse() * turn).normalized()


## The box round its mesh in its own space (Render3DScene.Mesh.bounds), or null with no mesh
func mesh_box() -> Variant:
	var f := mesh_faces()
	if f.is_empty():
		return null
	var b := AABB(f[0], Vector3.ZERO)
	for v in f:
		b = b.expand(v)
	return b


## The longest side of its mesh's box in the space
func longest_side() -> float:
	var b = mesh_box()
	if b == null:
		return 0.0
	var w := world_transform()
	var box := b as AABB
	var lo := Vector3(INF, INF, INF)
	var hi := Vector3(-INF, -INF, -INF)
	for c in 8:
		var q := w * Vector3(box.position.x if (c & 1) == 0 else box.end.x, box.position.y if (c & 2) == 0 else box.end.y,
			box.position.z if (c & 4) == 0 else box.end.z)
		lo = lo.min(q)
		hi = hi.max(q)
	return maxf(hi.x - lo.x, maxf(hi.y - lo.y, hi.z - lo.z))


## Whether any of its materials is drawn solid (a model all see-through is no wall for a camera that follows)
func solid() -> bool:
	var look: HZShading3D.Look = HZ.view3d.look if HZ.view3d != null else HZShading3D.Look.new()
	var mats := drawn_materials()
	if mats.is_empty():
		return true
	for m in mats:
		if not HZShading3D.blended(look, m):
			return true
	return false


## Its drawn meshes' layers again (a camera that follows too near it hides it: HZFollow3D)
func put_layers() -> void:
	if _visual != null and is_instance_valid(_visual):
		_set_shadow(_visual)


# ---------------------------------------------------------------------------------------------- a script's mesh (ScriptMesh)

const MAX_VERTICES := 65536 * 4
const MAX_TRIANGLES := 65536 * 4


static func _empty_mesh() -> Dictionary:
	return {"positions": PackedFloat32Array(), "normals": null, "uvs": null, "indices": PackedInt32Array(), "slots": PackedInt32Array()}


static func _lines(text: String) -> PackedStringArray:
	var out := PackedStringArray()
	for l in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		if not l.strip_edges().is_empty():
			out.append(l)
	return out


## Makes this model a script's mesh (empty) in place of its primitive, file or preset, when it is not one (ONode3D.makeScriptMesh)
func make_script_mesh() -> void:
	if script_mesh == null:
		recipe = ""
		part_key = ""
		asset = ""
		file_name = ""
		materials.clear()
		script_mesh = _empty_mesh()


## add vertex x,y,z [normal nx,ny,nz] [uv u,v] to model3D … (ScriptMesh.addVertex): its number from 1, or the error's text.
## A normal for every vertex or none (one without makes them all computed again); UVs for all once one has one
func add_vertex(pos: Array, nrm, uv) -> Variant:
	read()
	make_script_mesh()
	var sm: Dictionary = script_mesh
	var count: int = sm.positions.size() / 3
	if count >= MAX_VERTICES:
		return HZ._t("A mesh can have at most %d vertices" % MAX_VERTICES, "メッシュの頂点は %d 個までです" % MAX_VERTICES)
	var ps: PackedFloat32Array = sm.positions
	ps.append_array(PackedFloat32Array([pos[0], pos[1], pos[2]]))
	sm.positions = ps
	if nrm != null and (sm.normals != null or count == 0):
		var ns: PackedFloat32Array = sm.normals if sm.normals != null else PackedFloat32Array()
		ns.append_array(PackedFloat32Array([nrm[0], nrm[1], nrm[2]]))
		sm.normals = ns
	else:
		sm.normals = null
	if uv != null or sm.uvs != null:
		var us: PackedFloat32Array = sm.uvs if sm.uvs != null else PackedFloat32Array()
		if sm.uvs == null:
			us.resize(count * 2)
		us.append_array(PackedFloat32Array([uv[0], uv[1]]) if uv != null else PackedFloat32Array([0, 0]))
		sm.uvs = us
	_visual_key = ""
	changed()
	return count + 1


## add triangle a,b,c[,slot] to model3D … (vertex numbers and slot from 1; ONode3D.addTriangle): its number, or the error's text
func add_triangle(v: Array) -> Variant:
	read()
	var usage := HZ._t("Use add triangle a,b,c[,slot] to model3D …", "add triangle a,b,c[,slot] to model3D … のように書いてください")
	if v.size() != 3 and v.size() != 4:
		return usage
	for x in v:
		if x != round(x):
			return usage
	make_script_mesh()
	var sm: Dictionary = script_mesh
	var t: int = sm.slots.size()
	if t >= MAX_TRIANGLES:
		return HZ._t("A mesh can have at most %d triangles" % MAX_TRIANGLES, "メッシュの三角形は %d 個までです" % MAX_TRIANGLES)
	var n_v: int = sm.positions.size() / 3
	for k in 3:
		var i := int(v[k]) - 1
		if i < 0 or i >= n_v:
			return HZ._t("No such vertex: %d (the mesh has %d)" % [i + 1, n_v], "その頂点はありません: %d(メッシュには %d)" % [i + 1, n_v])
	var slot := int(v[3]) - 1 if v.size() == 4 else 0
	if slot < 0 or slot >= 256:
		return HZ._t("The slot of a triangle must be 1 to 256", "三角形のスロットは 1 から 256 です")
	var ix: PackedInt32Array = sm.indices
	ix.append_array(PackedInt32Array([int(v[0]) - 1, int(v[1]) - 1, int(v[2]) - 1]))
	sm.indices = ix
	var sl: PackedInt32Array = sm.slots
	sl.append(slot)
	sm.slots = sl
	_visual_key = ""
	changed()
	return t + 1


func _mesh_set(p: String, text: String) -> String:
	var sm: Dictionary = script_mesh
	var n_v: int = sm.positions.size() / 3
	match p:
		"vertices":
			var ls := _lines(text)
			var out := PackedFloat32Array()
			for l in ls:
				var v = numbers(l)
				if v == null or v.size() != 3:
					return HZ._t("Each line of vertices must be x,y,z: %s" % l, "vertices の行は x,y,z です: %s" % l)
				out.append_array(PackedFloat32Array([v[0], v[1], v[2]]))
			var n := out.size() / 3
			for i in sm.indices:
				if i >= n:
					return HZ._t("A triangle uses vertex %d: set the triangles first" % (i + 1), "三角形が頂点 %d を使っています: 先に triangles を変えてください" % (i + 1))
			if n != n_v:
				sm.normals = null
				sm.uvs = null
			sm.positions = out
		"triangles":
			var ls := _lines(text)
			var ix := PackedInt32Array()
			var sl := PackedInt32Array()
			for l in ls:
				var v = numbers(l)
				if v == null or (v.size() != 3 and v.size() != 4):
					return HZ._t("Each line of triangles must be a,b,c or a,b,c,slot: %s" % l, "triangles の行は a,b,c か a,b,c,slot です: %s" % l)
				for k in 3:
					if v[k] != floor(v[k]):
						return HZ._t("Each line of triangles must be a,b,c or a,b,c,slot: %s" % l, "triangles の行は a,b,c か a,b,c,slot です: %s" % l)
					var i := int(v[k]) - 1
					if i < 0 or i >= n_v:
						return HZ._t("No such vertex: %d (the mesh has %d)" % [i + 1, n_v], "その頂点はありません: %d(メッシュには %d)" % [i + 1, n_v])
					ix.append(i)
				var s := int(v[3]) - 1 if v.size() == 4 else 0
				if v.size() == 4 and (v[3] != floor(v[3]) or s < 0 or s >= 256):
					return HZ._t("The slot of a triangle must be 1 to 256", "三角形のスロットは 1 から 256 です")
				sl.append(s)
			sm.indices = ix
			sm.slots = sl
		"normals", "uvs":
			if text.strip_edges().is_empty():
				sm[p] = null
				return ""
			var per := 3 if p == "normals" else 2
			var out := PackedFloat32Array()
			for l in _lines(text):
				var v = numbers(l)
				if v == null or v.size() != per:
					return HZ._t("Each line of %s must have %d numbers: %s" % [p, per, l], "%s の行には数が %d 個要ります: %s" % [p, per, l])
				for x in v:
					out.append(x)
			if out.size() != n_v * per:
				return HZ._t("%s needs one line for each vertex (%d)" % [p, n_v], "%s には頂点ごとに 1 行要ります(%d)" % [p, n_v])
			sm[p] = out
	_visual_key = ""
	return ""


func _mesh_text(k: String) -> String:
	var sm: Dictionary = script_mesh
	var a = sm.get(k)
	if a == null:
		return ""
	var out := PackedStringArray()
	if k == "indices":
		for t in range(0, a.size(), 3):
			var line := "%d,%d,%d" % [a[t] + 1, a[t + 1] + 1, a[t + 2] + 1]
			var s: int = sm.slots[t / 3] if t / 3 < sm.slots.size() else 0
			if s != 0:
				line += "," + str(s + 1)
			out.append(line)
		return "\n".join(out)
	var per := 2 if k == "uvs" else 3
	for i in range(0, a.size(), per):
		var row := []
		for j in per:
			row.append(a[i + j])
		out.append(nums(row))
	return "\n".join(out)


## The script mesh as Godot's: a surface a slot, HyperZebra's triangles turned to Godot's front faces, area-weighted normals
## when it has none
func _script_array_mesh() -> ArrayMesh:
	var sm: Dictionary = script_mesh
	var p: PackedFloat32Array = sm.positions
	var idx: PackedInt32Array = sm.indices
	var nrm = sm.normals
	if nrm == null:
		nrm = PackedFloat32Array()
		nrm.resize(p.size())
		for t in range(0, idx.size(), 3):
			var a := idx[t] * 3
			var b := idx[t + 1] * 3
			var c := idx[t + 2] * 3
			var u := Vector3(p[b] - p[a], p[b + 1] - p[a + 1], p[b + 2] - p[a + 2])
			var w := Vector3(p[c] - p[a], p[c + 1] - p[a + 1], p[c + 2] - p[a + 2])
			var n := u.cross(w)
			for vv in [a, b, c]:
				nrm[vv] += n.x
				nrm[vv + 1] += n.y
				nrm[vv + 2] += n.z
		for i in range(0, nrm.size(), 3):
			var l := sqrt(nrm[i] * nrm[i] + nrm[i + 1] * nrm[i + 1] + nrm[i + 2] * nrm[i + 2])
			if l > 0:
				nrm[i] /= l
				nrm[i + 1] /= l
				nrm[i + 2] /= l
			else:
				nrm[i + 1] = 1
	var verts := PackedVector3Array()
	var norms := PackedVector3Array()
	var uvs := PackedVector2Array()
	var n_v := p.size() / 3
	for i in n_v:
		verts.append(Vector3(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]))
		norms.append(Vector3(nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]))
		uvs.append(Vector2(sm.uvs[i * 2], sm.uvs[i * 2 + 1]) if sm.uvs != null else Vector2.ZERO)
	var mesh := ArrayMesh.new()
	var slots: PackedInt32Array = sm.slots
	var count := 1
	for s in slots:
		count = maxi(count, s + 1)
	for s in count:
		var ix := PackedInt32Array()
		for t in range(0, idx.size(), 3):
			if (slots[t / 3] if t / 3 < slots.size() else 0) == s:
				ix.append(idx[t])
				ix.append(idx[t + 2])
				ix.append(idx[t + 1])
		var arrays := []
		arrays.resize(Mesh.ARRAY_MAX)
		arrays[Mesh.ARRAY_VERTEX] = verts
		arrays[Mesh.ARRAY_NORMAL] = norms
		arrays[Mesh.ARRAY_TEX_UV] = uvs
		arrays[Mesh.ARRAY_INDEX] = ix
		if ix.is_empty() or verts.is_empty():
			# (a slot with no triangles: a surface of nothing keeps the slots' places)
			arrays[Mesh.ARRAY_VERTEX] = PackedVector3Array([Vector3.ZERO, Vector3.ZERO, Vector3.ZERO])
			arrays[Mesh.ARRAY_NORMAL] = PackedVector3Array([Vector3.UP, Vector3.UP, Vector3.UP])
			arrays[Mesh.ARRAY_TEX_UV] = PackedVector2Array([Vector2.ZERO, Vector2.ZERO, Vector2.ZERO])
			arrays[Mesh.ARRAY_INDEX] = PackedInt32Array([0, 1, 2])
		mesh.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, arrays)
	return mesh


# ---------------------------------------------------------------------------------------------- slots and materials

## Its model file's (null: none, or one that cannot be read)
func model_file() -> Dictionary:
	if asset.is_empty():
		# (a figure preset: its skeleton and clips, as a file's)
		if recipe.is_empty() or kind != MODEL:
			return {}
		var made := preset_made()
		return HZFigures3D.model(made) if made != null and made.rig != null else {}
	var m := HZGlb3D.model(FILES + asset)
	return {} if m.has("error") else m


## A figure preset with this bone (Scene3DFigures.hasBone)
func has_bone(bone: String) -> bool:
	if recipe.is_empty() or kind != MODEL:
		return false
	var made := preset_made()
	return made != null and made.rig != null and made.rig.rig.names.has(bone)


func slot_count() -> int:
	if kind != MODEL:
		return 0
	if script_mesh != null:
		var c := 1
		for s in script_mesh.slots:
			c = maxi(c, s + 1)
		return c
	if asset.is_empty():
		return 1 if recipe.is_empty() and part_key.is_empty() else 1 + slot_looks().size()
	var m := model_file()
	return 0 if m.is_empty() else m.slots.size()


func slot_name(slot: int) -> String:
	if script_mesh != null:
		# (a model from OBJ text: its usemtl names, as the glb HyperZebra keeps it in names them)
		var nm: PackedStringArray = script_mesh.get("names", PackedStringArray())
		return nm[slot] if slot >= 0 and slot < nm.size() else ""
	if asset.is_empty() and slot > 0 and not (recipe.is_empty() and part_key.is_empty()):
		var l := slot_looks()
		return l[slot - 1] if slot - 1 < l.size() else ""
	var m := model_file()
	return str(m.names[slot]) if not m.is_empty() and slot >= 0 and slot < m.names.size() else ""


## A slot by number (from 1) or material name, or -1
func find_slot(ref: String) -> int:
	var r := ref.strip_edges()
	var n := slot_count()
	for i in n:
		if not slot_name(i).is_empty() and slot_name(i).to_lower() == r.to_lower():
			return i
	if r.is_valid_int():
		var i := r.to_int() - 1
		if i >= 0 and i < n:
			return i
	return -1


func material_object(slot: int) -> Material3D:
	if not materials.has(slot):
		materials[slot] = Material3D.new(self, slot)
	return materials[slot]


## The node's own material (ONode3D.updateMaterial): colours sRGB → linear
func own_material() -> HZShading3D.Mat:
	var m := HZShading3D.Mat.new()
	m.base = [HZShading3D.lin(color >> 16), HZShading3D.lin(color >> 8), HZShading3D.lin(color), ((color >> 24) & 255) / 255.0]
	m.metallic = metallic
	m.roughness = roughness
	m.emissive = HZShading3D.lin_rgb(emissive)
	m.unlit = unlit
	m.double_sided = double_sided
	m.flat = flat
	m.cutout = cutout
	m.cutoff = 0.5
	m.base_texture = preset_texture() if texture == "preset" else HZTextures3D.texture(texture, texture_smooth, texture_repeat)
	m.normal_texture = HZTextures3D.texture(normal_texture, texture_smooth, texture_repeat, HZTextures3D.NORMAL)
	m.occlusion_texture = HZTextures3D.texture(occlusion_texture, texture_smooth, texture_repeat, HZTextures3D.OCCLUSION)
	m.emissive_texture = HZTextures3D.texture(emissive_texture, texture_smooth, texture_repeat)
	m.mr_texture = HZTextures3D.texture(roughness_texture, texture_smooth, texture_repeat, HZTextures3D.ROUGHNESS)
	m.triplanar = triplanar
	m.triplanar_size = mapping_size
	if flow != null:
		var t := HZWorld3D.clock()
		var ou: float = t * flow.x
		var ov: float = t * flow.y
		m.uv_offset_u = ou - floor(ou)
		m.uv_offset_v = ov - floor(ov)
	if m.emissive_texture != null and (emissive & 0xffffff) == 0:
		m.emissive = [1.0, 1.0, 1.0]
	m.specular = specular
	m.shininess = shininess
	drawn_shaders().apply_to(m)
	return m


## A slot's material before the node's changes (ONode3D.baseMaterial)
func base_material(slot: int) -> HZShading3D.Mat:
	if asset.is_empty() and slot > 0 and not (recipe.is_empty() and part_key.is_empty()):
		# (a preset's other slots: their material presets)
		var l := slot_looks()
		return look_material(l[slot - 1]) if slot - 1 < l.size() else HZShading3D.Mat.new()
	if asset.is_empty():
		return own_material()
	var m := model_file()
	return (m.slots[slot] as HZShading3D.Mat) if not m.is_empty() and slot >= 0 and slot < m.slots.size() else HZShading3D.Mat.new()


## The shader it is drawn with: its own, else the nearest one a node it is in chose
func drawn_shaders() -> Shaders:
	if shaders.chosen():
		return shaders
	var up := parent_node()
	var depth := 0
	while up != null and depth < 256:
		if up.kind == MODEL and up.shaders.chosen():
			return up.shaders
		up = up.parent_node()
		depth += 1
	return shaders


## The slots' materials as drawn (ONode3D.overrides, then toRender's own copies for toon steps, flat and a shader)
func drawn_materials() -> Array:
	var n := slot_count()
	var out := []
	var sh := drawn_shaders()
	var wide_flat := flat and not recipe.is_empty()
	for i in n:
		var m := base_material(i)
		if materials.has(i):
			m = (materials[i] as Material3D).apply(m)
		if toon_steps > 0 or wide_flat or sh.chosen():
			if not (m.sky or m.unlit and not sh.chosen()):
				var w := m.copy()
				if not m.unlit:
					w.toon_steps = toon_steps
				w.flat = m.flat or wide_flat
				if m.shader < 0:
					sh.apply_to(w)
				m = w
		out.append(m)
	return out


# ---------------------------------------------------------------------------------------------- drawn

## What its mesh is made from (a model: its script's mesh, its file, its preset's recipe or its built-in shape; else "")
func mesh_key() -> String:
	if kind != MODEL:
		return ""
	if script_mesh != null:
		return "mesh:" + str(script_mesh.positions.size()) + ":" + str(script_mesh.indices.size()) + ":" + str(script_mesh.hash())
	if not asset.is_empty():
		return "asset:" + asset if not model_file().is_empty() else ""
	if not recipe.is_empty() or not part_key.is_empty():
		var root := preset_root()
		return "" if root == null else "preset:" + root.recipe + "|" + part_key
	return "prim:" + primitive.strip_edges().to_lower()


# ---------------------------------------------------------------------------------------------- presets (Scene3DPresets)

## The model whose recipe a part node's mesh comes from (it, or the nearest node it is in that has a recipe), or null
func preset_root() -> HZNode3D:
	var q: HZNode3D = self
	var guard := 0
	while q != null and guard < 64:
		if not q.recipe.is_empty():
			return q
		if q.part_key.is_empty():
			return null
		q = q.parent_node()
		guard += 1
	return null


## texture "preset": the texture its recipe (or its root's) makes, or null (Scene3DPresets.presetTexture)
func preset_texture():
	var m := preset_made()
	var t: ImageTexture = null if m == null else m.godot_texture()
	return null if t == null else {"texture": t, "smooth": texture_smooth, "repeat": texture_repeat}


## What its recipe (or its root's) makes, or null
func preset_made() -> HZPresets3D.Made:
	var root := preset_root()
	if root == null:
		return null
	var r := HZPresets3D.recipe(root.recipe)
	return null if r == null else HZPresets3D.made(r)


func preset_part() -> HZPresets3D.Part:
	var m := preset_made()
	return null if m == null or part_key.is_empty() else m.part(part_key)


## A door of a preset's model (it turns by open)
func is_hinge() -> bool:
	var p := preset_part()
	return p != null and p.hinge


## The material presets of the other slots of the mesh it draws (empty: one slot, its own material)
func slot_looks() -> PackedStringArray:
	var m := preset_made()
	if m == null:
		return PackedStringArray()
	if not recipe.is_empty():
		return m.slot_looks
	var p := m.part(part_key)
	return PackedStringArray() if p == null else p.slot_looks


func _preset_hmesh() -> HZPresets3D.HMesh:
	var m := preset_made()
	if m == null:
		return null
	if not recipe.is_empty():
		return m.mesh
	var p := m.part(part_key)
	return null if p == null else p.mesh


func _preset_godot_mesh() -> ArrayMesh:
	var m := preset_made()
	if m == null:
		return null
	if not recipe.is_empty():
		return m.godot_mesh()
	var p := m.part(part_key)
	return null if p == null else p.godot_mesh()


## a part's turn: its own, then its hinge's by open
static func _part_turn(part: HZPresets3D.Part, how_open: float) -> Quaternion:
	var base := Vector3.ZERO if part == null else part.rotation
	var q := quat_from_euler(base.x, base.y, base.z)
	if part == null:
		return q * HZPresets3D.qaa(0, 1, 0, -95 * how_open)
	if not part.hinge:
		return q
	return q * HZPresets3D.qaa(part.hinge_axis.x, part.hinge_axis.y, part.hinge_axis.z, part.hinge_angle * how_open)


## Makes it what a recipe makes (Scene3DPresets.apply): "" or the error's text
func apply_recipe(text: String) -> String:
	if kind != MODEL:
		return HZ._t("Only a model3D has a recipe", "recipe を持つのは model3D だけです")
	var r := HZPresets3D.recipe(text)
	if r == null:
		var ids := ", ".join(HZPresets3D.ids())
		return HZ._t("No such preset: %s. Use one of: %s" % [HZPresets3D.id_of(text), ids],
			"そのようなプリセットはありません: %s。次のどれかにしてください: %s" % [HZPresets3D.id_of(text), ids])
	if not HZPresets3D.has_maker(r.kind.id):
		return HZ._t("Not in Godot yet: the preset %s" % r.kind.id, "Godot ではまだ作れないプリセットです: %s" % r.kind.id)
	var old := HZPresets3D.recipe(recipe) if not recipe.is_empty() else null
	var made := HZPresets3D.made(r)
	var was := HZPresets3D.made(old) if old != null else null
	var new_look := old == null or old.kind.id != r.kind.id or HZPresets3D.material_for(old) != HZPresets3D.material_for(r)
	recipe = r.canonical()
	part_key = ""
	asset = ""
	file_name = ""
	script_mesh = null
	mesh_asset = ""
	if new_look:
		_look_into(HZPresets3D.material_for(r))
		# (water moves: a lake slowly, a river along its path)
		flow = Vector2(0.02, 0.012) if r.kind.id == "ground/water" else (Vector2(0, 0.12) if r.kind.id == "road/river" else null)
		if made.texture != null:
			texture = "preset"
			color = 0xffffffff
		elif texture == "preset":
			texture = ""
	if made.rig != null and r.kind.param("style") != null:
		HZFigures3D.style_into(self, r, old, made)
	_sync_parts(made, was)
	changed()
	return ""


## Its material made of a material preset (Scene3DPresets.lookInto)
func _look_into(preset: String) -> void:
	var l = HZMaterialPresets3D.look(preset)
	if l == null:
		color = 0xffcccccc
		metallic = 0.0
		roughness = 0.8
		emissive = 0xff000000
		texture = ""
		normal_texture = ""
		return
	HZMaterialPresets3D.into_node(self, l)


## What a preset made stops being (its parts go)
func clear_preset() -> void:
	if not recipe.is_empty():
		recipe = ""
		_sync_parts(HZPresets3D.Made.new(), null)
	part_key = ""
	open = 0.0
	if texture == "preset":
		texture = ""


## The nodes of a made model's parts, made, moved or removed to match it (Scene3DPresets.syncParts; boards, buttons there, are
## not made here yet)
func _sync_parts(made: HZPresets3D.Made, was: HZPresets3D.Made) -> void:
	var w := world()
	if w == null:
		return
	var have := {}
	_collect_parts(self, have)
	var made2 := {}
	for part in made.parts:
		if part.board != null:
			continue # (a board is a button in the card: Scene3DPresets.board, not in Godot yet)
		var under: HZNode3D = self if part.under.is_empty() else made2.get(part.under, self)
		var node: HZNode3D = have.get(part.key, null)
		have.erase(part.key)
		if node != null and (node.kind == LIGHT) != (part.light > 0):
			w.remove_node(node)
			node = null
		if node == null:
			var nm := HZPresets3D.part_name(part.name) + (" " + str(part.number) if part.number > 0 else "")
			node = w.add_node(LIGHT if part.light > 0 else MODEL, nm)
			node.part_key = part.key
			if part.light > 0:
				node.point_light = true
				node.intensity = part.light
				var c = numbers(part.material)
				if c != null and c.size() == 3:
					node.light_color = 0xff000000 | jround(c[0]) << 16 | jround(c[1]) << 8 | jround(c[2])
			else:
				node._look_into(part.material)
				if part.material == "glass":
					node.casts_shadow = false
		elif was != null:
			var before := was.part(part.key)
			if before != null and part.light <= 0 and before.material != part.material:
				node._look_into(part.material)
				if part.material == "glass":
					node.casts_shadow = false
				elif before.material == "glass":
					node.casts_shadow = true
		if node.get_parent() != under:
			node.reparent(under, false)
		node.hz_parent = under.hz_id
		node.hz_position = part.position
		node.hz_rotation = _part_turn(part, node.open) if part.hinge else quat_from_euler(part.rotation.x, part.rotation.y, part.rotation.z)
		node.hz_scale = Vector3.ONE
		node._place()
		node.changed()
		made2[part.key] = node
	# parts no longer made go; what the author put in them stays, in the model
	for gone in have.values():
		for c in gone.get_children():
			if c is HZNode3D and c.part_key.is_empty():
				c.reparent(self, false)
				c.hz_parent = hz_id
		w.remove_node(gone)


static func _collect_parts(n: HZNode3D, into: Dictionary) -> void:
	for c in n.get_children():
		if c is HZNode3D and not c.part_key.is_empty():
			if not into.has(c.part_key):
				into[c.part_key] = c
			_collect_parts(c, into)


static func jround(v: float) -> int:
	return int(floor(v + 0.5))


static var _look_mats := {}


## The material of a preset's other slot (Scene3DPresets.lookMaterial)
static func look_material(preset: String) -> HZShading3D.Mat:
	if _look_mats.has(preset):
		return (_look_mats[preset] as HZShading3D.Mat).copy()
	var m := HZShading3D.Mat.new()
	var l = HZMaterialPresets3D.look(preset)
	var c := 0xcccccc if l == null else HZMaterialPresets3D.tint(l)
	m.base = [HZShading3D.lin(c >> 16), HZShading3D.lin(c >> 8), HZShading3D.lin(c), 1.0 if l == null else float(l.alpha)]
	m.roughness = 0.8
	if l != null:
		m.metallic = float(l.metallic)
		m.roughness = float(l.roughness)
		m.emissive = HZShading3D.lin_rgb(int(l.emissive))
		var t := str(l.texture)
		if not t.is_empty():
			m.base_texture = HZTextures3D.texture(t, true, true)
			if bool(l.bumps):
				m.normal_texture = HZTextures3D.texture(t, true, true, HZTextures3D.NORMAL)
				m.mr_texture = HZTextures3D.texture(t, true, true, HZTextures3D.ROUGHNESS)
		m.double_sided = bool(l.doubleSided)
		m.cutout = bool(l.cutout)
		m.unlit = bool(l.unlit)
	m.blend = m.base[3] < 1
	m.no_outline = preset.begins_with("figure/")
	_look_mats[preset] = m
	return m.copy()


var _faces_key := ""
var _faces := PackedVector3Array()


## Its mesh's triangles in its own space, three points each (the walking grid's, the clicks')
func mesh_faces() -> PackedVector3Array:
	var k := mesh_key()
	if k != _faces_key:
		_faces_key = k
		if k.is_empty():
			_faces = PackedVector3Array()
		elif script_mesh != null:
			_faces = HZShapes3D.faces(_script_array_mesh())
		elif not asset.is_empty():
			_faces = HZGlb3D.faces(model_file())
		elif k.begins_with("preset:"):
			var hm := _preset_hmesh()
			_faces = PackedVector3Array() if hm == null else hm.faces()
		else:
			_faces = HZShapes3D.faces(HZShapes3D.primitive(primitive))
	return _faces


## the shaderParam "name" of a model3D or a material3D (Scene3DShaders.paramOf): its value, or {"error": text}
static func shader_param_of(o: Variant, name: String) -> Variant:
	if o is HZNode3D and o.kind == MODEL:
		o.read()
		return o.shaders.param(name)
	if o is Material3D:
		return "" if o.shaders == null else o.shaders.param(name)
	return {"error": HZ._t("Only a model3D or a material3D has a shaderParam", "shaderParam があるのは model3D と material3D だけです")}


## set the shaderParam "name" of a model3D or material3D to value: as its shaderParams or shaderColor ("" or the error's text)
static func set_shader_param_of(o: Variant, name: String, value: String) -> String:
	if not (o is HZNode3D and o.kind == MODEL) and not (o is Material3D):
		return HZ._t("Only a model3D or a material3D has a shaderParam", "shaderParam があるのは model3D と material3D だけです")
	if o is HZNode3D:
		o.read()
	var s = o.shaders
	if s == null or not s.chosen():
		return HZ._t("Choose its shader first (set the shader to …)", "先にシェーダーを選んでください(set the shader to …)")
	var pv = s.param_setting(name, value)
	if pv is Dictionary:
		return str(pv.error)
	var done = o.set_property(pv[0], pv[1])
	if done is String and done != "":
		return done
	if o is Material3D:
		o.node.changed()
	return ""


## The meshes clicks are tried on, by what they are made from (shared by the models of one file or shape)
static var _pick_meshes := {}


## A ray (from origin, unit direction) against its triangles, nearer than max_d: {node, point, normal, distance}, or {}
func cast_ray(origin: Vector3, dir: Vector3, max_d: float) -> Dictionary:
	var k := mesh_key()
	if k.is_empty():
		return {}
	if not _pick_meshes.has(k):
		var f := mesh_faces()
		var tm: TriangleMesh = null
		if f.size() >= 3:
			tm = TriangleMesh.new()
			if not tm.create_from_faces(f):
				tm = null
		_pick_meshes[k] = tm
	var tri: TriangleMesh = _pick_meshes[k]
	if tri == null:
		return {}
	var t := world_transform()
	var inv := t.affine_inverse()
	var r := tri.intersect_ray(inv * origin, inv.basis * dir)
	if r.is_empty():
		return {}
	var at: Vector3 = t * (r.position as Vector3)
	var dist := (at - origin).length()
	if dist >= max_d or (at - origin).dot(dir) < 0:
		return {}
	var nrm: Vector3 = (t.basis.inverse().transposed() * (r.normal as Vector3)).normalized()
	if nrm.dot(dir) > 0:
		nrm = -nrm
	return {"node": self, "distance": dist, "point": origin + dir * dist, "normal": nrm}


## Its place, turn and size in the space (its parents' with its own)
func world_transform() -> Transform3D:
	_settle()
	if is_inside_tree():
		return global_transform
	return own_world_transform()


## Its place in the space made from its own position, rotation and scale and its parents' (ONode3D.world), not read back
## from the drawn tree: the same sums as HyperZebra's, so a box just touching another touches here too
func own_world_transform() -> Transform3D:
	var b := Basis(hz_rotation.normalized() if hz_rotation.length_squared() > 0 else Quaternion.IDENTITY)
	var t := Transform3D(b * Basis.from_scale(hz_scale), hz_position)
	var up := parent_node()
	return t if up == null else up.own_world_transform() * _hold() * t


## Makes its mesh again when what it shows changed, and puts its slots' materials on it (look: the stack's)
func draw(look: HZShading3D.Look) -> void:
	if kind != MODEL:
		return
	var key := mesh_key()
	if key.is_empty() and not asset.is_empty():
		key = "asset:" + asset
	if key != _visual_key:
		if _visual != null:
			_visual.queue_free()
			remove_child(_visual)
		_visual = _make_visual()
		if _visual != null:
			_visual.name = "_hz_mesh"
			add_child(_visual, false, Node.INTERNAL_MODE_FRONT)
		_visual_key = key
		_mats_key = ""
		if not asset.is_empty() or not model_file().is_empty():
			_animate()
	var mats := drawn_materials()
	var line := outline if not outline.is_empty() else toon_outline(look)
	var mk := _mats_hash(look, mats) + "|" + line + "|" + str(frame_row())
	if mk == _mats_key:
		if _visual != null and _layered != casts_shadow:
			_set_shadow(_visual)
			_layered = casts_shadow
		if _visual != null and _visual.visible != (soft_body == null or not is_instance_valid(soft_body)):
			_show_soft()
		return
	_mats_key = mk
	while _slot_mats.size() < mats.size():
		_slot_mats.append(ShaderMaterial.new())
	var row := frame_row()
	for i in mats.size():
		HZShading3D.update(_slot_mats[i], look, mats[i])
		_slot_mats[i].set_shader_parameter(&"hz_frame_row", row)
	if _visual == null:
		return
	var ol := outline_of(line)
	if not ol.is_empty():
		if _outline_mat == null:
			_outline_mat = ShaderMaterial.new()
		HZShading3D.update(_outline_mat, look, outline_material(ol[1]))
		_outline_mat.set_shader_parameter(&"hz_frame_row", row)
	_outline_meshes(_visual, mats, ol)
	if not asset.is_empty():
		HZGlb3D.apply(_visual, model_file(), _slot_mats)
	else:
		_put_slot_mats(_visual)
	if not ol.is_empty():
		_put_outline_mat(_visual)
	_set_shadow(_visual)
	_layered = casts_shadow
	_show_soft()


## A cloth drawn by its soft body (the physics moves its points), the node's own mesh hidden
func _show_soft() -> void:
	var soft := soft_body if soft_body != null and is_instance_valid(soft_body) else null
	if _visual != null:
		_visual.visible = soft == null
	if soft != null:
		_put_slot_mats(soft)
		_set_shadow(soft)


# ---------------------------------------------------------------------------------------------- outline (Scene3DFigures)

var _outline_mat: ShaderMaterial = null
static var _hulls := {}
static var _outline_mats := {}


## The outline a shader with an outline parameter (toon, watercolor) gives a model with none of its own, the stack's default
## shader when it chose none (ONode3D.toonOutline): "" when its shader has none or the width is 0
func toon_outline(look: HZShading3D.Look) -> String:
	var own := drawn_shaders()
	var sh: int = own.drawn_id() if own.chosen() else look.shader
	var p = own.drawn_params() if own.chosen() else look.shader_params
	if sh < 0:
		return ""
	var at := HZShading3D.param_names(sh).find("outline")
	if at < 0:
		return ""
	var w := HZShading3D.params(sh, p)[at]
	return num(w) + ", 25,25,35" if w > 0 else ""


## An outline's width (m) and colour (sRGB 0xRRGGBB) from "0.01" / "0.01, 40,20,10" (Scene3DFigures.outline); [] for none
static func outline_of(text: String) -> Array:
	if text.strip_edges().is_empty():
		return []
	var p := text.replace(" ", "").split(",")
	if not p[0].is_valid_float():
		return []
	var w := p[0].to_float()
	if not (w > 0) or w > 1:
		return []
	if p.size() == 1:
		return [w, 0]
	if p.size() != 4:
		return []
	var c := 0
	for i in range(1, 4):
		if not p[i].is_valid_float():
			return []
		c = c << 8 | clampi(roundi(p[i].to_float()), 0, 255)
	return [w, c]


## The outline's material: its colour, unlit (Scene3DFigures.outlineMaterial)
static func outline_material(rgb: int) -> HZShading3D.Mat:
	if not _outline_mats.has(rgb):
		var m := HZShading3D.Mat.new()
		m.base = [HZShading3D.lin(rgb >> 16), HZShading3D.lin(rgb >> 8), HZShading3D.lin(rgb), 1.0]
		m.unlit = true
		m.no_outline = true
		_outline_mats[rgb] = m
	return _outline_mats[rgb]


## Each mesh with its outline, or back to its own without (ol: outline_of's)
func _outline_meshes(n: Node, mats: Array, ol: Array) -> void:
	if n is MeshInstance3D:
		var mi := n as MeshInstance3D
		if mi.has_meta("hz_plain"):
			mi.mesh = mi.get_meta("hz_plain")
		if not ol.is_empty() and mi.mesh is ArrayMesh:
			var skip := []
			for s in mi.mesh.get_surface_count():
				var slot := _surface_slot(mi.mesh, s)
				var m: HZShading3D.Mat = mats[slot] if slot >= 0 and slot < mats.size() else null
				if m != null and (m.no_outline or m.blend or m.sky):
					skip.append(s)
			var hull := hull_mesh(mi.mesh, ol[0], skip)
			if hull != null:
				mi.set_meta("hz_plain", mi.mesh)
				mi.mesh = hull
	for k in n.get_children():
		_outline_meshes(k, mats, ol)


## The slot a surface of its mesh is drawn with (its hz_slots, a model file's material's, else its number)
func _surface_slot(m: Mesh, s: int) -> int:
	if m.has_meta("hz_slots"):
		var which = m.get_meta("hz_slots")
		return int(which[s]) if s < which.size() else s
	if not asset.is_empty():
		var f := model_file()
		return int(f.slot_of.get(m.surface_get_material(s), f.default_slot)) if not f.is_empty() else s
	return s


func _put_outline_mat(n: Node) -> void:
	if n is MeshInstance3D and (n as MeshInstance3D).mesh != null and (n as MeshInstance3D).mesh.has_meta("hz_hull_from"):
		var mi := n as MeshInstance3D
		for s in range(int(mi.mesh.get_meta("hz_hull_from")), mi.mesh.get_surface_count()):
			mi.set_surface_override_material(s, _outline_mat)
	for k in n.get_children():
		_put_outline_mat(k)


## A mesh with its outline (Scene3DFigures.withOutline, the inverted hull): every vertex pushed out along its normal by the
## width, every triangle turned the other way, in surfaces of their own after the mesh's (those of the surfaces in skip left
## out: a figure's eyes and mouth, see-through ones); drawn on the far side of the model it shows as a rim round it, and a
## figure's follows its pose (the same bones). null when nothing has an outline
static func hull_mesh(m: ArrayMesh, width: float, skip: Array) -> ArrayMesh:
	var key := "%d|%s|%s" % [m.get_instance_id(), width, skip]
	if _hulls.has(key):
		return _hulls[key]
	if _hulls.size() > 512:
		_hulls.clear()
	var out := m.duplicate() as ArrayMesh
	var n0 := m.get_surface_count()
	var made := 0
	for s in n0:
		if s in skip or m.surface_get_primitive_type(s) != Mesh.PRIMITIVE_TRIANGLES:
			continue
		var a := m.surface_get_arrays(s)
		var pos: PackedVector3Array = a[Mesh.ARRAY_VERTEX]
		var nrm = a[Mesh.ARRAY_NORMAL]
		if not (nrm is PackedVector3Array) or nrm.size() != pos.size():
			continue
		var np := PackedVector3Array()
		var nn := PackedVector3Array()
		np.resize(pos.size())
		nn.resize(pos.size())
		for v in pos.size():
			np[v] = pos[v] + nrm[v] * width
			nn[v] = -nrm[v]
		a[Mesh.ARRAY_VERTEX] = np
		a[Mesh.ARRAY_NORMAL] = nn
		var idx = a[Mesh.ARRAY_INDEX]
		if not (idx is PackedInt32Array) or idx.is_empty():
			idx = PackedInt32Array(range(pos.size()))
		var ni := PackedInt32Array()
		ni.resize(idx.size() - idx.size() % 3)
		for t in range(0, ni.size(), 3):
			ni[t] = idx[t]
			ni[t + 1] = idx[t + 2]
			ni[t + 2] = idx[t + 1]
		a[Mesh.ARRAY_INDEX] = ni
		var blends := []
		for b in m.surface_get_blend_shape_arrays(s):
			var bp: PackedVector3Array = b[Mesh.ARRAY_VERTEX]
			var bn = b[Mesh.ARRAY_NORMAL]
			var bq := PackedVector3Array()
			var bm := PackedVector3Array()
			bq.resize(bp.size())
			bm.resize(bp.size())
			for v in bp.size():
				var nv: Vector3 = bn[v] if bn is PackedVector3Array and v < bn.size() else nrm[v]
				bq[v] = bp[v] + nv * width
				bm[v] = -nv
			b[Mesh.ARRAY_VERTEX] = bq
			if bn is PackedVector3Array:
				b[Mesh.ARRAY_NORMAL] = bm
			blends.append(b)
		out.add_surface_from_arrays(Mesh.PRIMITIVE_TRIANGLES, a, blends, {}, m.surface_get_format(s) & Mesh.ARRAY_FLAG_USE_8_BONE_WEIGHTS)
		made += 1
	if made == 0:
		out = null
	else:
		out.set_meta("hz_hull_from", n0)
		if m.has_meta("hz_slots"):
			out.set_meta("hz_slots", m.get_meta("hz_slots"))
	_hulls[key] = out
	return out


## Each surface its slot's material (the mesh's hz_slots says a surface's slot)
func _put_slot_mats(n: Node) -> void:
	if n is MeshInstance3D and (n as MeshInstance3D).mesh != null:
		var mi := n as MeshInstance3D
		var which = mi.mesh.get_meta("hz_slots") if mi.mesh.has_meta("hz_slots") else null
		for s in mi.mesh.get_surface_count():
			var slot: int = which[s] if which != null and s < which.size() else s
			mi.set_surface_override_material(s, _slot_mats[slot] if slot < _slot_mats.size() else _slot_mats[0])
	for k in n.get_children():
		_put_slot_mats(k)


## Godot's shadows off (the shading draws HyperZebra's), and the layer that says whether it is drawn into the shadow views
func _set_shadow(n: Node) -> void:
	if n is GeometryInstance3D:
		(n as GeometryInstance3D).cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		(n as GeometryInstance3D).layers = HZView3D.LAYER_HIDDEN if HZFollow3D.hidden(self) \
			else HZView3D.LAYER_CASTER if casts_shadow else HZView3D.LAYER_PLAIN
	for k in n.get_children():
		_set_shadow(k)


func _mats_hash(look: HZShading3D.Look, mats: Array) -> String:
	var parts := PackedStringArray([str(look.get_instance_id()), str(look.shader)])
	for m in mats:
		var d := HZShading3D.draw_uniform(look, m)
		parts.append(str(Array(d).hash()))
		parts.append(str([m.base_texture, m.mr_texture, m.normal_texture, m.occlusion_texture, m.emissive_texture, m.double_sided,
			HZShading3D.added(look, m), HZShading3D.blended(look, m)].hash()))
	return ",".join(parts)


func _make_visual() -> Node3D:
	if script_mesh != null:
		var mi := MeshInstance3D.new()
		mi.mesh = _script_array_mesh()
		return mi
	if not asset.is_empty():
		var m := model_file()
		if m.is_empty():
			return null
		return _own_clips(HZGlb3D.instance(m, []))
	if not recipe.is_empty() or not part_key.is_empty():
		var made := preset_made() if not recipe.is_empty() else null
		if made != null and made.rig != null:
			return _own_clips(HZFigures3D.scene(made).duplicate())
		var gm := _preset_godot_mesh()
		if gm == null:
			return null
		var mi := MeshInstance3D.new()
		mi.mesh = gm
		return mi
	var pm := MeshInstance3D.new()
	pm.mesh = HZShapes3D.primitive(primitive)
	return pm


## A copy's clips its own (each model sets its clip's looping on them)
static func _own_clips(n: Node3D) -> Node3D:
	var p := HZGlb3D.player_of(n)
	if p != null:
		for ln in p.get_animation_library_list():
			var lib := p.get_animation_library(ln)
			p.remove_animation_library(ln)
			p.add_animation_library(ln, lib.duplicate(true))
	return n


# ---------------------------------------------------------------------------------------------- animation

func animation_names() -> PackedStringArray:
	var m := model_file()
	return PackedStringArray() if m.is_empty() else m.animations


func _player() -> AnimationPlayer:
	return HZGlb3D.player_of(_visual) if _visual != null else null


# ---------------------------------------------------------------------------------------------- expressions (Expressions3D)

var _figure_of := ""
var _figure: HZPresets3D.Made = null


## The figure preset it is (Scene3DFigures.figure: a preset's made model with a skeleton), or null
func figure() -> HZPresets3D.Made:
	if recipe.is_empty() or kind != MODEL:
		return null
	if recipe != _figure_of:
		_figure_of = recipe
		var m := preset_made()
		_figure = m if m != null and m.rig != null else null
	return _figure


## Its expression names as it has them (Expressions3D.names): a figure's morphs, a file model's expressions; null when it has
## none
func expression_names() -> Variant:
	if kind != MODEL:
		return null
	var f := figure()
	if f != null:
		return (f.rig as HZFigures3D.Figure).morph_names
	if asset.is_empty():
		return null
	var m := model_file()
	var all: Dictionary = m.get("expressions", {})
	return null if all.is_empty() else PackedStringArray(all.keys())


## What a timeline playing gives its expressions (channel: %), or null (HZTimelines; ONode3D.animatedExpressions)
func set_expressions(values: Variant) -> void:
	animated_expressions = values


## Its expression on its shape keys, made after the clips each frame (HZView3D runs after the AnimationPlayers): a figure's
## morph weights are its expression's (Scene3DFigures.adjust); a file model's are its clip's, or its weights at rest, with
## each expression's binds added and held to 0-1 (Expressions3D.adjust: GltfAnimation.pose). The weights at rest are the
## file's too when it has no expression (Godot's import leaves them out).
func apply_expression() -> void:
	if _visual == null or kind != MODEL:
		return
	var f := figure()
	if f != null:
		var fig: HZFigures3D.Figure = f.rig
		var names: PackedStringArray = fig.morph_names
		var body := _visual.get_node_or_null("Skeleton3D/Body") as MeshInstance3D
		if not names.is_empty() and body != null and body.mesh != null:
			var face := HZExpressions3D.current(self, names)
			for i in mini(names.size(), body.mesh.get_blend_shape_count()):
				body.set_blend_shape_value(i, float(face.get(names[i], 0.0)))
		_put_hands(fig)
		return
	if asset.is_empty():
		return
	var m := model_file()
	var morph: Dictionary = m.get("morph_nodes", {})
	if morph.is_empty():
		return
	var w := morph_weights(m)
	for node in morph:
		var mi := _visual.get_node_or_null(morph[node].path) as MeshInstance3D
		if mi == null or mi.mesh == null:
			continue
		var ws: Array = w[node]
		for i in mini(ws.size(), mi.mesh.get_blend_shape_count()):
			mi.set_blend_shape_value(i, ws[i])


## the finger bones the hand poses turned in the last frame (bone: true)
var _hands_put := {}


## The finger bones its hand poses turn (bone: Quaternion; Scene3DFigures.adjust): its handPose's, a hand that holds something
## closed on it, and at rest (no clip) relaxed hands, not stiff ones
func _hand_turns(fig: HZFigures3D.Figure, clip: bool) -> Dictionary:
	var put := {}
	if fig.hand_poses.is_empty():
		return put
	var hands := HZFigures3D.hand_pose(fig, hand_pose)
	if hands.has("bad"):
		hands = {}
	for c in get_children():
		if c is HZNode3D and not c.attach_bone.is_empty():
			for side: String in ["left", "right"]:
				if c.attach_bone.begins_with(side) and c.attach_bone.contains("Hand") and not hands.has(side):
					hands[side] = "grip"
	if not clip:
		for side in ["left", "right"]:
			if not hands.has(side):
				hands[side] = "relaxed"
	for side in hands:
		var pose := HZFigures3D.Pose.new(fig.rig)
		var c: Array = HZFigures3D.curl_of(hands[side])
		HZFigures3D.curl(pose, side, 1, [c[0], c[1], c[2], c[3]], c[4])
		for b in pose.turn.size():
			if pose.turn[b] != null:
				put[b] = HZFigures3D.turn_of(pose.turn[b])
	return put


## A figure's hand poses on its finger bones after its clip. Bones turned before and not now get the clip's turn again (or
## none at rest).
func _put_hands(fig: HZFigures3D.Figure) -> void:
	if fig.hand_poses.is_empty():
		return
	var sk := _visual.get_node_or_null("Skeleton3D") as Skeleton3D
	if sk == null:
		return
	var p := _player()
	var clip := not animation.is_empty() and p != null and p.has_animation(animation)
	var put := _hand_turns(fig, clip)
	var back := false
	for b in _hands_put:
		if not put.has(b) and b < sk.get_bone_count():
			if clip:
				back = true
			else:
				sk.set_bone_pose_rotation(b, Quaternion.IDENTITY)
	if back:
		# (the clip's turns again where it is now: a paused clip does not set them itself)
		p.seek(clip_time(), true)
	for b in put:
		sk.set_bone_pose_rotation(b, put[b])
	_hands_put = put


## A file model's morph weights now (glTF node: its weights): at rest, the clip's where it moves them, the expression's binds
## added
func morph_weights(m: Dictionary) -> Dictionary:
	var morph: Dictionary = m.get("morph_nodes", {})
	var w := {}
	for node in morph:
		w[node] = Array(m.rest[node])
	var p := _player()
	if not animation.is_empty() and p != null and p.has_animation(animation):
		var a := p.get_animation(animation)
		var t := clip_time()
		for node in morph:
			var path := str(morph[node].path)
			var names: PackedStringArray = morph[node].names
			var ws: Array = w[node]
			for i in mini(names.size(), ws.size()):
				var tr := a.find_track(NodePath(path + ":" + names[i]), Animation.TYPE_BLEND_SHAPE)
				if tr >= 0:
					ws[i] = a.blend_shape_track_interpolate(tr, t)
	var all: Dictionary = m.get("expressions", {})
	if not all.is_empty():
		var face := HZExpressions3D.current(self, PackedStringArray(all.keys()))
		for b in HZExpressions3D.binds(m, face):
			var ws: Array = w.get(b[0], [])
			var i := int(b[1])
			if i < ws.size():
				ws[i] = clampf(float(ws[i]) + float(b[2]), 0.0, 1.0)
	return w


## Whether its clip plays now (a clip that ran to its end stops there)
func animation_playing() -> bool:
	clip_time()
	return _playing


## The playing of a clip, as ONode3D keeps it: from where (seconds in the clip), since when (HZWorld3D.clock), the message
## at its end (send_later's id)
var _playing := false
var _play_from := 0.0
var _play_start := 0.0
var _end_id := 0
## a change of clip blends from the pose before over animationBlend seconds (the AnimationPlayer blends)
var _blend := false


## A clip by its name (case does not matter) or number, as GltfAnimation.clip; -1: none
func clip_index(ref: String) -> int:
	var names := animation_names()
	var r := ref.strip_edges()
	for i in names.size():
		if names[i].to_lower() == r.to_lower():
			return i
	if r.is_valid_int() and r.length() < 9:
		var i := r.to_int() - 1
		if i >= 0 and i < names.size():
			return i
	return -1


func animation_duration() -> float:
	var m := model_file()
	if m.is_empty() or animation.is_empty() or not m.has("lengths"):
		return 0.0
	var c := clip_index(animation)
	return 0.0 if c < 0 else float(m.lengths[c])


## Where in the clip the pose is now, in seconds (ONode3D.clipTime)
func clip_time() -> float:
	if not _playing:
		return animation_time
	var d := animation_duration()
	var t := _play_from + (HZWorld3D.clock() - _play_start) * animation_speed
	if d <= 0:
		_playing = false
		animation_time = 0
		return 0.0
	if animation_looping:
		return fposmod(t, d)
	if (t >= d) if animation_speed >= 0 else (t <= 0):
		_playing = false
		animation_time = d if animation_speed >= 0 else 0.0
		return animation_time
	return clampf(t, 0, d)


## How fast a figure's clip carries it, in metres a second (Presets3D.Made.paces); 0: it is no walk or run of a figure
func pace_of(clip: String) -> float:
	var f := figure()
	return 0.0 if f == null else float((f.rig as HZFigures3D.Figure).paces.get(clip.strip_edges().to_lower(), 0.0))


## play animation [clip] of model3D … [looping]: from its start (its end when the speed is below 0); "" or the error's text.
## A figure's walk at a speed: "walk speed 1.4" (m/s) plays it as fast as its steps carry it that far
func play_animation(clip: String, looping: bool) -> String:
	read()
	if animation_names().is_empty():
		return HZ._t("This model has no animations", "このモデルにはアニメーションがありません")
	var c := 0 if clip.strip_edges().is_empty() else clip_index(clip)
	if c < 0:
		var sp := RegEx.create_from_string("(?i)^(.*?)\\s+speed\\s+(-?[0-9.]+)\\s*$").search(clip)
		if sp == null:
			return HZ._t("No such animation: %s" % clip, "そのアニメーションはありません: %s" % clip)
		var pace := pace_of(sp.get_string(1))
		if pace <= 0:
			return HZ._t("Only a figure's walk or run has a speed: %s" % clip, "速さを付けられるのは人形の歩き・走りだけです: %s" % clip)
		if not sp.get_string(2).is_valid_float():
			return HZ._t("A speed is a number: %s" % clip, "速さは数値です: %s" % clip)
		c = clip_index(sp.get_string(1))
		animation_speed = sp.get_string(2).to_float() / pace
	_blend = animation_blend > 0
	animation = animation_names()[c]
	animation_looping = looping
	_start_playing(0.0 if animation_speed >= 0 else animation_duration())
	return ""


func _start_playing(from: float) -> void:
	_play_from = from
	_play_start = HZWorld3D.clock()
	_playing = true
	_schedule_end()
	_animate()
	changed()


## The clip's end sends animationEnd3D to the node (not when it loops)
func _schedule_end() -> void:
	if _end_id != 0:
		HZ.cancel_later(str(_end_id))
		_end_id = 0
	if not _playing or animation_looping or animation_speed == 0:
		return
	var d := animation_duration()
	var t := clip_time()
	if not _playing:
		return
	var left := (d - t) / animation_speed if animation_speed > 0 else t / -animation_speed
	_end_id = HZ.send_later(self, "animationEnd3D", [animation], maxf(left, 0.000001))


## stop animation of model3D …: it stays in the pose it reached
func stop_animation() -> void:
	if _playing:
		animation_time = clip_time()
		_playing = false
	if _end_id != 0:
		HZ.cancel_later(str(_end_id))
		_end_id = 0
	_animate()
	changed()


## The clip it shows, where it is in it: playing from there, or held in that pose
func _animate() -> void:
	var p := _player()
	if p == null:
		return
	if animation.is_empty() or not p.has_animation(animation):
		p.stop()
		return
	var a := p.get_animation(animation)
	a.loop_mode = Animation.LOOP_LINEAR if animation_looping else Animation.LOOP_NONE
	p.play(animation, animation_blend if _blend else 0.0, animation_speed if _playing else 0.0)
	_blend = false
	p.seek(clip_time(), true)
	if not _playing:
		p.pause()


# ---------------------------------------------------------------------------------------------- walking (HZWalk3D)

## A walk begins: its walk clip, looping, as fast as the walk takes it
func walk_started() -> void:
	if walk_animation.is_empty():
		return
	var c := clip_index(walk_animation)
	if c < 0:
		return
	var m := model_file()
	var d: float = float(m.lengths[c]) if m.has("lengths") and c < m.lengths.size() else 0.0
	var sp := 1.0
	if walk_stride > 0 and d > 0:
		sp = walk_speed * d / walk_stride
	elif pace_of(animation_names()[c]) > 0:
		sp = walk_speed / pace_of(animation_names()[c])
	var nm: String = animation_names()[c]
	var same := _playing and animation == nm
	if same and animation_speed == sp:
		return
	if same:
		var t := clip_time()
		animation_speed = sp
		_start_playing(t)
		return
	animation_speed = sp
	play_animation(nm, true)


## A walk ends or is stopped: its idle clip, or at rest when it has only a walk clip
func walk_stopped() -> void:
	if animation_names().is_empty():
		return
	var idle := -1 if idle_animation.is_empty() else clip_index(idle_animation)
	if idle >= 0:
		animation_speed = 1
		play_animation(animation_names()[idle], true)
	elif not walk_animation.is_empty() and animation.to_lower() == walk_animation.to_lower():
		stop_animation()
		_blend = animation_blend > 0
		animation = ""
		animation_time = 0
		animation_speed = 1
		_animate()
		changed()


## A physics character's walk (m/s along the ground) set by its walk3D
func set_walk_velocity(x: float, z: float) -> void:
	walk = Vector3(x, 0, z)
	var b: HZPhysics3D.Body = HZ.physics3d.rigid_of(self) if HZ.physics3d != null else null
	if b != null:
		b.walk = walk
		if x != 0 or z != 0:
			b.sleeping = false


## Turned about Y to face yaw degrees (+Z ahead), where it is
func walk_turn(yaw: float) -> void:
	set_world_rotation(Quaternion(Vector3.UP, deg_to_rad(yaw)))


## Where its walk has taken it: a place in the space, turned about Y to face yaw degrees (+Z ahead)
func walk_place(at: Vector3, yaw: float) -> void:
	set_world_position(at)
	set_world_rotation(Quaternion(Vector3.UP, deg_to_rad(yaw)))


# ---------------------------------------------------------------------------------------------- a material slot (OMaterial3D)

## A material slot of a model (material3D n of model3D …): the model's changes over its file's material
class Material3D:
	extends RefCounted
	var node: HZNode3D
	var slot := 0
	var color = null
	var emissive = null
	var alpha = null
	var metallic = null
	var roughness = null
	var unlit = null
	var double_sided = null
	var cutout = null
	var flat = null
	var texture = null
	var normal_texture = null
	var occlusion_texture = null
	var emissive_texture = null
	var roughness_texture = null
	var texture_smooth = null
	var texture_repeat = null
	var specular = null
	var shininess = null
	var shaders = null

	func _init(n: HZNode3D, s: int) -> void:
		node = n
		slot = s

	func short_name() -> String:
		var nm := node.slot_name(slot)
		return "material3D " + str(slot + 1) if nm.is_empty() else "material3D \"" + nm + "\""

	func overrides_anything() -> bool:
		for v in [color, emissive, alpha, metallic, roughness, unlit, double_sided, cutout, flat, texture, texture_smooth, texture_repeat,
				specular, normal_texture, occlusion_texture, emissive_texture, roughness_texture]:
			if v != null:
				return true
		return shaders != null and shaders.chosen()

	func apply(base: HZShading3D.Mat) -> HZShading3D.Mat:
		if not overrides_anything():
			return base
		var m := base.copy()
		if color != null:
			m.base[0] = HZShading3D.lin(color >> 16)
			m.base[1] = HZShading3D.lin(color >> 8)
			m.base[2] = HZShading3D.lin(color)
		if alpha != null:
			m.base[3] = alpha
			if alpha < 1:
				m.blend = true
		if metallic != null:
			m.metallic = metallic
		if roughness != null:
			m.roughness = roughness
		if emissive != null:
			m.emissive = HZShading3D.lin_rgb(emissive)
		if unlit != null:
			m.unlit = unlit
		if double_sided != null:
			m.double_sided = double_sided
		if cutout != null:
			m.cutout = cutout
		if flat != null:
			m.flat = flat
		var smooth: bool = texture_smooth if texture_smooth != null else base.base_texture == null or bool(base.base_texture.smooth)
		var rep: bool = texture_repeat if texture_repeat != null else base.base_texture == null or bool(base.base_texture.repeat)
		if texture != null:
			m.base_texture = HZTextures3D.texture(texture, smooth, rep)
		elif base.base_texture != null:
			m.base_texture = {"texture": base.base_texture.texture, "smooth": smooth, "repeat": rep}
		if normal_texture != null:
			m.normal_texture = HZTextures3D.texture(normal_texture, smooth, rep, HZTextures3D.NORMAL)
		if roughness_texture != null:
			m.mr_texture = HZTextures3D.texture(roughness_texture, smooth, rep, HZTextures3D.ROUGHNESS)
		if occlusion_texture != null:
			m.occlusion_texture = HZTextures3D.texture(occlusion_texture, smooth, rep, HZTextures3D.OCCLUSION)
		if emissive_texture != null:
			m.emissive_texture = HZTextures3D.texture(emissive_texture, smooth, rep)
			if m.emissive_texture != null and m.emissive[0] == 0 and m.emissive[1] == 0 and m.emissive[2] == 0:
				m.emissive = [1.0, 1.0, 1.0]
		if specular != null:
			m.specular = specular
			m.shininess = shininess if shininess != null else 32.0
		if shaders != null and shaders.chosen():
			shaders.apply_to(m)
		return m

	func property(p: String) -> Variant:
		var m := apply(node.base_material(slot))
		match p:
			"number", "id":
				return str(slot + 1)
			"name":
				return node.slot_name(slot)
			"color", "colour":
				return "%d,%d,%d" % [HZShading3D.srgb_byte(m.base[0]), HZShading3D.srgb_byte(m.base[1]), HZShading3D.srgb_byte(m.base[2])]
			"alpha":
				return HZNode3D.num(m.base[3] if m.base.size() > 3 else 1.0)
			"metallic":
				return HZNode3D.num(m.metallic)
			"roughness":
				return HZNode3D.num(m.roughness)
			"emissive":
				return "%d,%d,%d" % [HZShading3D.srgb_byte(m.emissive[0]), HZShading3D.srgb_byte(m.emissive[1]), HZShading3D.srgb_byte(m.emissive[2])]
			"unlit":
				return str(m.unlit)
			"doublesided":
				return str(m.double_sided)
			"cutout":
				return str(m.cutout)
			"flat":
				return str(m.flat)
			"textured":
				return str(m.base_texture != null)
			"texture":
				return "" if texture == null else texture
			"normaltexture":
				return "" if normal_texture == null else normal_texture
			"occlusiontexture":
				return "" if occlusion_texture == null else occlusion_texture
			"emissivetexture":
				return "" if emissive_texture == null else emissive_texture
			"roughnesstexture":
				return "" if roughness_texture == null else roughness_texture
			"preset":
				return ""
			"texturefile":
				# (the picture the model's MTL named for this slot: an OBJ's map_Kd, OMaterial3D)
				var sm = node.script_mesh
				var maps: PackedStringArray = PackedStringArray() if sm == null else sm.get("maps", PackedStringArray())
				return maps[slot] if slot < maps.size() else ""
			"texturesmooth":
				return str((texture_smooth == null or texture_smooth) if m.base_texture == null else bool(m.base_texture.smooth))
			"texturerepeat":
				return str((texture_repeat == null or texture_repeat) if m.base_texture == null else bool(m.base_texture.repeat))
			"specular":
				return HZNode3D.specular_text(m.specular, m.shininess)
			"shader", "shaderparams", "shadercolor":
				return "" if shaders == null else shaders.property(p)
		return null

	func set_property(p: String, value: String) -> Variant:
		var v := value.strip_edges()
		var clear := v.is_empty()
		match p:
			"color", "colour", "emissive":
				var c := -1
				if not clear:
					c = HZNode3D.colour(v)
					if c == -1:
						return HZNode3D._need_colour(p)
				if p == "emissive":
					emissive = null if clear else c & 0xffffff
				else:
					color = null if clear else c & 0xffffff
			"alpha", "metallic", "roughness":
				var f = null
				if not clear:
					f = HZNode3D.one_number(v)
					if f == null:
						return HZNode3D._need_number(p)
					f = clampf(f, 0, 1)
				set(p, f)
			"unlit", "doublesided", "cutout", "flat", "texturesmooth", "texturerepeat":
				var b = null
				if not clear:
					b = HZNode3D.truth(v)
					if b == null:
						return HZNode3D._need_bool(p)
				set({"unlit": "unlit", "doublesided": "double_sided", "cutout": "cutout", "flat": "flat", "texturesmooth": "texture_smooth",
					"texturerepeat": "texture_repeat"}[p], b)
			"texture", "normaltexture", "occlusiontexture", "emissivetexture", "roughnesstexture":
				var t = null
				if not clear:
					t = HZTextures3D.canonical(value)
					if t is Dictionary:
						return t.error
				set({"texture": "texture", "normaltexture": "normal_texture", "occlusiontexture": "occlusion_texture",
					"emissivetexture": "emissive_texture", "roughnesstexture": "roughness_texture"}[p], t)
			"specular":
				if clear:
					specular = null
					shininess = null
				else:
					var sp = HZNode3D.specular_value(p, v, shininess if shininess != null else 32.0)
					if sp is String:
						return sp
					specular = sp[0]
					shininess = sp[1]
			"preset":
				var l = HZMaterialPresets3D.look(v)
				if l == null:
					return HZ._t("No such material preset: %s. Use one of: %s" % [v, ", ".join(HZMaterialPresets3D.ids())],
						"そのような質感のプリセットはありません: %s。次のどれかにしてください: %s" % [v, ", ".join(HZMaterialPresets3D.ids())])
				HZMaterialPresets3D.into_slot(self, l)
			"shader", "shaderparams", "shadercolor", "shadercolour":
				if shaders == null:
					shaders = HZNode3D.Shaders.new()
				var e = shaders.set_property(p, value)
				if e is String and e != "":
					return e
				if not shaders.chosen():
					shaders = null
			"name", "number", "id", "textured", "texturefile":
				return HZ._t("The %s of a material3D cannot be set" % p, "material3D の %s は変えられません" % p)
			_:
				return null
		node.changed()
		return ""

	static func read(a: Dictionary, n: HZNode3D) -> void:
		var s := str(a.get("slot", "")).strip_edges()
		if not s.is_valid_int():
			return
		var slot := s.to_int() - 1
		if slot < 0 or slot > 4096:
			return
		var m := n.material_object(slot)
		if a.has("color"):
			var c := HZNode3D.shape_colour(str(a.color))
			if c != -1:
				m.color = c & 0xffffff
		if a.has("emissive"):
			var c := HZNode3D.shape_colour(str(a.emissive))
			if c != -1:
				m.emissive = c & 0xffffff
		m.alpha = _fl(a, "alpha")
		m.metallic = _fl(a, "metallic")
		m.roughness = _fl(a, "roughness")
		m.unlit = _bo(a, "unlit")
		m.double_sided = _bo(a, "doubleSided")
		m.cutout = _bo(a, "cutout")
		m.flat = _bo(a, "flat")
		var tx = a.get("texture")
		if tx != null:
			var t := str(tx)
			if t == "none" or t.begins_with("checker ") or t.begins_with("noise ") or t.begins_with(HZNode3D.ASSETS) and not t.contains(".."):
				m.texture = t
		m.texture_smooth = _bo(a, "textureSmooth")
		m.texture_repeat = _bo(a, "textureRepeat")
		for k in ["normalTexture", "occlusionTexture", "emissiveTexture", "roughnessTexture"]:
			var t := HZNode3D._map(a, k)
			if not t.is_empty():
				m.set(k.to_snake_case(), t)
		var sp = HZNode3D.numbers(str(a.get("specular", "")))
		if sp != null and sp.size() == 2:
			m.specular = clampf(sp[0], -1, 1)
			m.shininess = clampf(sp[1], 1, 1000)
		var sh := HZNode3D.Shaders.read(a)
		m.shaders = sh if sh.chosen() else null

	static func _fl(a: Dictionary, k: String):
		var v := str(a.get(k, "")).strip_edges()
		return v.to_float() if v.is_valid_float() and is_finite(v.to_float()) else null

	static func _bo(a: Dictionary, k: String):
		return null if not a.has(k) else str(a[k]).to_lower() == "true"


# ---------------------------------------------------------------------------------------------- the shader chosen (Scene3DShaders)

## The shader a model or a slot chooses: a built-in one by its id, or one of the stack's by its name (looked up when drawn;
## a name the stack has not drawn as if none were chosen)
class Shaders:
	extends RefCounted
	## a built-in shader's id (-1: none, or the stack's)
	var shader := -1
	## by position, NaN: its default (null: all the defaults)
	var params = null
	## sRGB 0xRRGGBB (null: the default)
	var colour = null
	## the stack's shader's name, its parameters as written (name=value…), its colour as written when not one
	var custom = null
	var custom_params = null
	var custom_colour = null

	func chosen() -> bool:
		return shader >= 0 or custom != null

	func drawn_id() -> int:
		if custom == null:
			return shader
		var id := HZShading3D.shader_id(custom)
		return id if id >= HZShading3D.builtin_count() else -1

	func drawn_params():
		if custom == null:
			return params
		if custom_params == null:
			return null
		var id := drawn_id()
		if id < HZShading3D.builtin_count():
			return null
		var p = HZShading3D.parse_params(id, custom_params, true)
		return null if p is Dictionary else p

	func apply_to(m: HZShading3D.Mat) -> void:
		m.shader = drawn_id()
		var p = drawn_params()
		m.shader_params = null if p == null else p.duplicate()
		m.shader_colour = colour

	func property(p: String) -> String:
		match p:
			"shader":
				return custom if custom != null else HZShading3D.shader_name(shader) if chosen() else ""
			"shaderparams":
				if not chosen():
					return ""
				var id := drawn_id()
				if custom != null and id < HZShading3D.builtin_count():
					return "" if custom_params == null else custom_params
				return HZShading3D.params_text(id, drawn_params())
			"shadercolor":
				if not chosen():
					return ""
				var id := drawn_id()
				if custom != null and colour == null and custom_colour != null:
					return custom_colour
				return HZNode3D.colour_text(HZShading3D.colour(id, colour))
		return ""

	## the shaderParam "name": one of its numbers, or its colour by the colour's name (Scene3DShaders.param); or {"error"}
	func param(name: String) -> Variant:
		if not chosen():
			return ""
		var id = _params_id()
		if id is String:
			return {"error": id}
		var i = _param_index(id, name)
		if i is String:
			return {"error": i}
		if i >= 0:
			return HZShading3D.look_num(HZShading3D.params(id, drawn_params())[i])
		return HZNode3D.colour_text(HZShading3D.colour(id, colour))

	## What sets that one parameter, the others kept: ["shaderparams", name=value…] or ["shadercolor", value]; or {"error"}
	func param_setting(name: String, value: String) -> Variant:
		var id = _params_id()
		if id is String:
			return {"error": id}
		var i = _param_index(id, name)
		if i is String:
			return {"error": i}
		if i < 0:
			return ["shadercolor", value]
		var names := HZShading3D.param_names(id)
		var t := value.strip_edges()
		var f := t.to_float() if t.is_valid_float() else NAN
		if not is_finite(f):
			return {"error": HZ._t("The shaderParam %s is a number" % names[i], "shaderParam %s は数です" % names[i])}
		var now = drawn_params()
		var sb := PackedStringArray()
		for k in names.size():
			var v: float = f if k == i else (float(now[k]) if now != null and k < now.size() else NAN)
			if is_finite(v):
				sb.append(names[k] + "=" + HZNode3D.num(v))
		return ["shaderparams", ",".join(sb)]

	## Its number parameter of that name (-1: the colour's), or the error's text
	static func _param_index(id: int, name: String) -> Variant:
		var n := name.strip_edges()
		var names := HZShading3D.param_names(id)
		for i in names.size():
			if names[i].to_lower() == n.to_lower():
				return i
		var c = HZShading3D._info(id).get("colour", null)
		if c != null and str(c[0]).to_lower() == n.to_lower():
			return -1
		var all := Array(names)
		if c != null:
			all.append(str(c[0]))
		return HZ._t("The %s shader has no parameter %s. It has: %s" % [HZShading3D.shader_name(id), n, ", ".join(all)],
			"%s シェーダーに %s というパラメーターはありません。あるのは: %s" % [HZShading3D.shader_name(id), n, ", ".join(all)])

	func _params_id():
		if not chosen():
			return HZ._t("Choose its shader first (set the shader to …)", "先にシェーダーを選んでください(set the shader to …)")
		var id := drawn_id()
		if custom != null and id < HZShading3D.builtin_count():
			return HZ._t("No such shader: %s. Use one of: %s" % [custom, ", ".join(HZShading3D.names())],
				"そのシェーダーはありません: %s。次のどれかを使ってください: %s" % [custom, ", ".join(HZShading3D.names())])
		return id

	## "" when set, else the error's text
	func set_property(p: String, value: String) -> String:
		var v := value.strip_edges()
		match p:
			"shader":
				if v.is_empty():
					shader = -1
					custom = null
					params = null
					colour = null
					custom_params = null
					custom_colour = null
					return ""
				var s := HZShading3D.builtin_id(v)
				if s >= 0:
					if s != shader or custom != null:
						params = null
						colour = null
						custom_params = null
						custom_colour = null
					shader = s
					custom = null
					return ""
				var id := HZShading3D.shader_id(v)
				if id < HZShading3D.builtin_count():
					return HZ._t("No such shader: %s. Use one of: %s" % [v, ", ".join(HZShading3D.names())],
						"そのシェーダーはありません: %s。次のどれかを使ってください: %s" % [v, ", ".join(HZShading3D.names())])
				var nm := HZShading3D.shader_name(id)
				if custom == null or str(custom).to_lower() != nm.to_lower():
					params = null
					colour = null
					custom_params = null
					custom_colour = null
				shader = -1
				custom = nm
				return ""
			"shaderparams":
				if v.is_empty():
					params = null
					custom_params = null
					return ""
				var id = _params_id()
				if id is String:
					return id
				var ps = HZShading3D.parse_params(id, v)
				if ps is Dictionary:
					return ps.error
				if custom == null:
					params = ps
					return ""
				var names := HZShading3D.param_names(id)
				var sb := PackedStringArray()
				for i in names.size():
					if is_finite(float(ps[i])):
						sb.append(names[i] + "=" + HZNode3D.num(ps[i]))
				custom_params = null if sb.is_empty() else ",".join(sb)
				return ""
			"shadercolor", "shadercolour":
				if v.is_empty():
					colour = null
					custom_colour = null
					return ""
				if not chosen():
					return HZ._t("Choose its shader first (set the shader to …)", "先にシェーダーを選んでください(set the shader to …)")
				var c := HZNode3D.colour(v)
				if c == -1:
					return HZNode3D._need_colour(p)
				colour = c & 0xffffff
				custom_colour = null
				return ""
		return ""

	static func read(a: Dictionary) -> Shaders:
		var s := Shaders.new()
		var v := str(a.get("shader", ""))
		if v.strip_edges().is_empty():
			return s
		var c = a.get("shaderColor")
		var col := -1 if c == null else HZNode3D.shape_colour(str(c))
		s.shader = HZShading3D.builtin_id(v)
		if s.shader < 0:
			s.shader = -1
			s.custom = v.strip_edges()
			s.custom_params = a.get("shaderParams")
			if col != -1:
				s.colour = col & 0xffffff
			else:
				s.custom_colour = c
			return s
		var ps = a.get("shaderParams")
		if ps != null:
			var p = HZShading3D.parse_params(s.shader, str(ps))
			if not (p is Dictionary):
				s.params = p
		if col != -1:
			s.colour = col & 0xffffff
		return s
