@tool
class_name HZGlb3D
extends RefCounted
## A model's file (GODOT-INTEROP-SPEC-ja.md §6.1): a GLB of the stack's assets/3d, kept in the project as it is
## (stack/assets/3d/<hash>.hzglb: Godot does not import it, the export takes it as a file) and read when first shown with
## Godot's GLTFDocument. Its slots are HyperZebra's (GltfReader): one per glTF material in the file's order, and one more
## at the end when a part of it has none; each slot's material is read from the file's JSON as GltfReader reads it (base
## colour, metallic, roughness, the five textures on the first UVs, emissive and its strength, unlit, MASK as cutout, BLEND,
## both sides). The cameras and lights of the file are left out of the scene made (HyperZebra keeps them as nodes of their
## own). One reading a file; each model shows a copy of its scene.

static var _cache := {}


## The file's model: {"scene": Node3D (to copy), "slots": Array of HZShading3D.Mat, "names": PackedStringArray (each slot's
## material name), "slot_of": {Material: slot}, "animations": PackedStringArray}, or {"error": text}
static func model(path: String) -> Dictionary:
	if _cache.has(path):
		return _cache[path]
	var out := _read(path)
	_cache[path] = out
	return out


## The scenes read (kept out of the tree to copy) freed: the game is closing (HZ._exit_tree)
static func clear() -> void:
	for d in _cache.values():
		var sc = (d as Dictionary).get("scene", null)
		if sc is Node and is_instance_valid(sc) and not (sc as Node).is_inside_tree():
			(sc as Node).free()
	_cache.clear()


static func _read(path: String) -> Dictionary:
	if not FileAccess.file_exists(path):
		return {"error": "No such model file: " + path}
	var bytes := _plain_pictures(FileAccess.get_file_as_bytes(path))
	var doc := GLTFDocument.new()
	var state := GLTFState.new()
	state.handle_binary_image = GLTFState.HANDLE_BINARY_EMBED_AS_UNCOMPRESSED
	var err := doc.append_from_buffer(bytes, path.get_base_dir(), state)
	if err != OK:
		return {"error": "Cannot read the model %s (%s)" % [path, error_string(err)]}
	var scene = doc.generate_scene(state)
	if not (scene is Node3D):
		return {"error": "The model %s has no scene" % path}
	_strip(scene)
	var json: Dictionary = state.json
	var mats: Array = json.get("materials", [])
	var slots := []
	var names := PackedStringArray()
	var images: Array = state.get_images()
	for i in mats.size():
		var mj: Dictionary = mats[i] if mats[i] is Dictionary else {}
		slots.append(_material(mj, json, images))
		names.append(str(mj.get("name", "")))
	var slot_of := {}
	var gm: Array = state.get_materials()
	for i in gm.size():
		if gm[i] != null:
			slot_of[gm[i]] = i
	# a part with no material: HyperZebra's default slot after the file's
	var needs_default := false
	for mesh in json.get("meshes", []):
		for p in (mesh as Dictionary).get("primitives", []):
			if not (p as Dictionary).has("material"):
				needs_default = true
	if needs_default:
		slots.append(HZShading3D.Mat.new())
		names.append("")
	# the clips in the file's order (GltfAnimation), with their lengths
	var anims := PackedStringArray()
	var lengths := PackedFloat32Array()
	var player := _player(scene)
	var js: Array = json.get("animations", [])
	for i in js.size():
		var nm := str((js[i] as Dictionary).get("name", "")) if js[i] is Dictionary else ""
		var found := ""
		if player != null:
			for a in player.get_animation_list():
				if str(a) == nm or (found == "" and str(a).to_lower() == nm.to_lower()):
					found = a
			if found == "" and i < player.get_animation_list().size():
				found = player.get_animation_list()[i]
		if found == "":
			continue
		anims.append(found)
		lengths.append(player.get_animation(found).length)
	var out := {"scene": scene, "slots": slots, "names": names, "slot_of": slot_of, "default_slot": slots.size() - 1 if needs_default else -1,
		"animations": anims, "lengths": lengths}
	_expressions(json, state, scene, out)
	return out


## The GLB with the JPEGs in it as Godot reads them (HZTextures3D.plain_jpeg)
static func _plain_pictures(bytes: PackedByteArray) -> PackedByteArray:
	if bytes.size() < 28 or bytes.decode_u32(0) != 0x46546C67:
		return bytes
	var length := bytes.decode_u32(12)
	var data := 20 + length + 8
	if data > bytes.size():
		return bytes
	var json = JSON.parse_string(bytes.slice(20, 20 + length).get_string_from_utf8())
	if not json is Dictionary:
		return bytes
	var views: Array = json.get("bufferViews", [])
	for i in json.get("images", []):
		var k := int(i.get("bufferView", -1)) if i is Dictionary else -1
		if k < 0 or k >= views.size() or int(views[k].get("buffer", 0)) != 0:
			continue
		var at := data + int(views[k].get("byteOffset", 0))
		var end := at + int(views[k].get("byteLength", 0))
		if at >= data and end <= bytes.size():
			bytes = HZTextures3D.plain_jpeg(bytes, at, end)
	return bytes


## The model's expressions (GltfReader.expressions) into out: "expressions" {name: [[glTF node, morph index, weight] …]} from
## VRM 1.0's, VRM 0.x's, then the meshes' target names; "morph_nodes" {glTF node: {"path": its MeshInstance3D in the scene,
## "names": its blend shapes}} for each node with morph weights; "rest" {glTF node: its weights at rest (the node's, else its
## mesh's)}
static func _expressions(json: Dictionary, state: GLTFState, scene: Node, out: Dictionary) -> void:
	var nodes: Array = json.get("nodes", [])
	var meshes: Array = json.get("meshes", [])
	var roots := []
	var scenes: Array = json.get("scenes", [])
	if not scenes.is_empty():
		var si := int(_num(json, "scene", 0))
		if si < 0 or si >= scenes.size():
			si = 0
		if scenes[si] is Dictionary:
			roots = _list(scenes[si], "nodes")
	else:
		# (no scene: every node that is no one's child)
		var children := {}
		for n in nodes:
			if n is Dictionary:
				for c in _list(n, "children"):
					children[int(c)] = true
		for i in nodes.size():
			if not children.has(i):
				roots.append(i)
	var mesh_nodes := {}
	var rest := {}
	for r in roots:
		if r is float or r is int:
			_mesh_nodes(nodes, meshes, int(r), 0, {}, mesh_nodes, rest)
	var found := {}
	var bind := func(name: String, node: int, index: int, weight: float) -> void:
		if not rest.has(node) or index < 0 or index >= (rest[node] as PackedFloat32Array).size():
			return
		if found.size() >= 1024 and not found.has(name):
			return
		if not found.has(name):
			found[name] = []
		found[name].append([node, index, clampf(weight, 0.0, 1.0)])
	var ext = json.get("extensions")
	var v1 = ext.get("VRMC_vrm") if ext is Dictionary else null
	var exs = v1.get("expressions") if v1 is Dictionary else null
	if exs is Dictionary:
		for group in ["preset", "custom"]:
			var named = exs.get(group)
			if not (named is Dictionary):
				continue
			for k in named:
				if not (named[k] is Dictionary):
					continue
				for b in _list(named[k], "morphTargetBinds"):
					if b is Dictionary:
						bind.call(str(k), int(_num(b, "node", -1)), int(_num(b, "index", -1)), _num(b, "weight", 1))
	var v0 = ext.get("VRM") if ext is Dictionary else null
	var master = v0.get("blendShapeMaster") if v0 is Dictionary else null
	if master is Dictionary:
		for g in _list(master, "blendShapeGroups"):
			if not (g is Dictionary):
				continue
			var preset = g.get("presetName")
			var name = g.get("name") if not (preset is String) or preset == "" or preset == "unknown" else preset
			if not (name is String) or name == "":
				continue
			for b in _list(g, "binds"):
				if b is Dictionary:
					for node in mesh_nodes.get(int(_num(b, "mesh", -1)), []):
						bind.call(name, node, int(_num(b, "index", -1)), _num(b, "weight", 100) / 100)
	var order := mesh_nodes.keys()
	order.sort()
	for mi in order:
		var mj = meshes[mi]
		var ex = mj.get("extras")
		var tn: Array = _list(ex, "targetNames") if ex is Dictionary else []
		if tn.is_empty():
			for p in _list(mj, "primitives"):
				var pex = p.get("extras") if p is Dictionary else null
				if pex is Dictionary and not _list(pex, "targetNames").is_empty():
					tn = _list(pex, "targetNames")
					break
		for i in tn.size():
			if tn[i] is String and tn[i] != "":
				for node in mesh_nodes[mi]:
					bind.call(tn[i], node, i, 1.0)
	# where each node with morph weights is in the scene made
	var morph := {}
	var gnodes := state.get_nodes()
	for node in rest:
		if node >= gnodes.size():
			continue
		var path: NodePath = (gnodes[node] as GLTFNode).get_scene_node_path(state)
		var mi := scene.get_node_or_null(path) as MeshInstance3D
		if mi == null or mi.mesh == null:
			continue
		var bnames := PackedStringArray()
		for i in mi.mesh.get_blend_shape_count():
			bnames.append(str(mi.mesh.get_blend_shape_name(i)))
		morph[node] = {"path": path, "names": bnames}
	out["expressions"] = found
	out["morph_nodes"] = morph
	out["rest"] = rest


## The nodes showing each mesh (mesh: [nodes]) and each such node's weights at rest, from a node down as the scene places
## them (GltfReader.node, mesh)
static func _mesh_nodes(nodes: Array, meshes: Array, index: int, depth: int, path: Dictionary, mesh_nodes: Dictionary,
		rest: Dictionary) -> void:
	if index < 0 or index >= nodes.size() or depth > 256 or path.has(index) or not (nodes[index] is Dictionary):
		return
	path[index] = true
	var n: Dictionary = nodes[index]
	if n.has("mesh"):
		var mi := int(_num(n, "mesh", -1))
		if mi >= 0 and mi < meshes.size() and meshes[mi] is Dictionary:
			if not mesh_nodes.has(mi):
				mesh_nodes[mi] = []
			if not (mesh_nodes[mi] as Array).has(index):
				mesh_nodes[mi].append(index)
			if not rest.has(index):
				var targets := 0
				for p in _list(meshes[mi], "primitives"):
					if p is Dictionary:
						targets = maxi(targets, _list(p, "targets").size())
				if targets > 0:
					var w := PackedFloat32Array()
					w.resize(targets)
					var given := _list(n, "weights")
					if given.is_empty():
						given = _list(meshes[mi], "weights")
					for i in mini(targets, given.size()):
						if given[i] is float or given[i] is int:
							w[i] = float(given[i])
					rest[index] = w
	for c in _list(n, "children"):
		if c is float or c is int:
			_mesh_nodes(nodes, meshes, int(c), depth + 1, path, mesh_nodes, rest)
	path.erase(index)


static func _list(d: Variant, key: String) -> Array:
	if not (d is Dictionary):
		return []
	var v = d.get(key)
	return v if v is Array else []


## The model's triangles in its own space, three points each (its meshes as the file places them; a skinned one at rest)
static func faces(m: Dictionary) -> PackedVector3Array:
	if m.has("faces"):
		return m.faces
	var out := _faces(m.scene, Transform3D.IDENTITY)
	m["faces"] = out
	return out


static func _faces(n: Node, up: Transform3D) -> PackedVector3Array:
	var t := up
	if n is Node3D:
		t = up * (n as Node3D).transform
	var out := PackedVector3Array()
	if n is MeshInstance3D and (n as MeshInstance3D).mesh != null:
		for v in HZShapes3D.faces((n as MeshInstance3D).mesh):
			out.append(t * v)
	for k in n.get_children():
		out.append_array(_faces(k, t))
	return out


## The file's cameras and lights out of its scene (they would draw or light the card's view themselves)
static func _strip(n: Node) -> void:
	for k in n.get_children():
		if k is Camera3D or k is Light3D:
			n.remove_child(k)
			k.free()
		else:
			_strip(k)


static func _player(n: Node) -> AnimationPlayer:
	if n is AnimationPlayer:
		return n
	for k in n.get_children():
		var p := _player(k)
		if p != null:
			return p
	return null


## The AnimationPlayer of a model's copy (null: it has none)
static func player_of(n: Node) -> AnimationPlayer:
	return _player(n)


## GltfReader.material: a slot's material from the file's JSON
static func _material(mj: Dictionary, json: Dictionary, images: Array) -> HZShading3D.Mat:
	var m := HZShading3D.Mat.new()
	var pbr = mj.get("pbrMetallicRoughness")
	if pbr is Dictionary:
		m.base = _floats(pbr.get("baseColorFactor"), [1.0, 1.0, 1.0, 1.0])
		m.metallic = _num(pbr, "metallicFactor", 1)
		m.roughness = _num(pbr, "roughnessFactor", 1)
		m.base_texture = _texture(pbr.get("baseColorTexture"), json, images)
		m.mr_texture = _texture(pbr.get("metallicRoughnessTexture"), json, images)
	else:
		m.metallic = 1.0
		m.roughness = 1.0
	var nt = mj.get("normalTexture")
	m.normal_texture = _texture(nt, json, images)
	if nt is Dictionary:
		m.normal_scale = _num(nt, "scale", 1)
	var ot = mj.get("occlusionTexture")
	m.occlusion_texture = _texture(ot, json, images)
	if ot is Dictionary:
		m.occlusion_strength = _num(ot, "strength", 1)
	m.emissive = _floats(mj.get("emissiveFactor"), [0.0, 0.0, 0.0])
	m.emissive_texture = _texture(mj.get("emissiveTexture"), json, images)
	var ext = mj.get("extensions")
	if ext is Dictionary:
		if ext.has("KHR_materials_unlit"):
			m.unlit = true
		var es = ext.get("KHR_materials_emissive_strength")
		if es is Dictionary:
			var k := _num(es, "emissiveStrength", 1)
			for i in 3:
				m.emissive[i] = float(m.emissive[i]) * k
	var mode := str(mj.get("alphaMode", ""))
	if mode == "MASK":
		m.cutout = true
		m.cutoff = _num(mj, "alphaCutoff", 0.5)
	elif mode == "BLEND":
		m.blend = true
	m.double_sided = mj.get("doubleSided", false) == true
	return m


## A texture on the first UVs (HyperZebra leaves out one on another), with its sampler's smooth and repeat
static func _texture(info, json: Dictionary, images: Array):
	if not (info is Dictionary):
		return null
	var index := int(_num(info, "index", -1))
	var texs: Array = json.get("textures", [])
	if index < 0 or index >= texs.size():
		return null
	if int(_num(info, "texCoord", 0)) != 0:
		return null
	var t: Dictionary = texs[index]
	var source := int(_num(t, "source", -1))
	if source < 0 or source >= images.size() or not (images[source] is Texture2D):
		return null
	var smooth := true
	var rep := true
	var samplers: Array = json.get("samplers", [])
	var si := int(_num(t, "sampler", -1))
	if si >= 0 and si < samplers.size():
		var s: Dictionary = samplers[si]
		smooth = int(_num(s, "magFilter", 9729)) != 9728
		rep = not (int(_num(s, "wrapS", 10497)) == 33071 and int(_num(s, "wrapT", 10497)) == 33071)
	return {"texture": images[source], "smooth": smooth, "repeat": rep}


static func _num(d: Dictionary, key: String, fallback: float) -> float:
	var v = d.get(key)
	return float(v) if (v is float or v is int) and is_finite(float(v)) else fallback


static func _floats(l, fallback: Array) -> Array:
	if not (l is Array) or l.size() != fallback.size():
		return fallback.duplicate()
	var out := []
	for v in l:
		if not (v is float or v is int):
			return fallback.duplicate()
		out.append(float(v))
	return out


## A copy of the model's scene with each part drawn in its slot's Godot material (mats: ShaderMaterial by slot)
static func instance(model: Dictionary, mats: Array) -> Node3D:
	var n: Node3D = model.scene.duplicate()
	apply(n, model, mats)
	return n


## The slots' materials put on every part of a copy
static func apply(n: Node, model: Dictionary, mats: Array) -> void:
	if n is MeshInstance3D and n.mesh != null:
		for s in n.mesh.get_surface_count():
			var src: Material = n.mesh.surface_get_material(s)
			var slot := int(model.slot_of.get(src, model.default_slot))
			n.set_surface_override_material(s, mats[slot] if slot >= 0 and slot < mats.size() else null)
	for k in n.get_children():
		apply(k, model, mats)
