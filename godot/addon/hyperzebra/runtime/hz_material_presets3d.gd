@tool
class_name HZMaterialPresets3D
extends RefCounted
## Material presets (HyperZebra's MaterialPresets3D, 3D-MODELER-SPEC-ja.md §7): a colour, metallic, roughness, see-through and
## glow, and maybe a made texture that gives the bumps too, set together by one name (materialPreset of a model3D, preset of a
## material3D). The export writes HyperZebra's table (res://stack/3d/materials3d.json: each preset's values, its texture's
## text) and the made textures' pictures the stack's text names (HZTextures3D reads them); a look made of a colour ("skin
## r,g,b", "fabric r,g,b" …) is worked out here as HyperZebra does.

const TABLE := "res://stack/3d/materials3d.json"

static var _looks := {}
static var _order := PackedStringArray()


static func _load() -> void:
	if not _order.is_empty():
		return
	var t = null
	if FileAccess.file_exists(TABLE):
		t = JSON.parse_string(FileAccess.get_file_as_string(TABLE))
	if t is Array:
		for l in t:
			if l is Dictionary:
				_looks[str(l.id)] = l
				if not bool(l.get("made", false)):
					_order.append(str(l.id))
	if _order.is_empty():
		_order.append("")


static func ids() -> PackedStringArray:
	_load()
	return PackedStringArray(Array(_order).filter(func(s): return s != ""))


## A preset by its id (case does not matter), or null: {"id", "color" (sRGB), "metallic", "roughness", "alpha", "emissive",
## "texture" (its made texture's text, or empty), "bumps", "doubleSided", "cutout", "unlit"}
static func look(id: String):
	_load()
	var key := id.strip_edges().to_lower()
	if _looks.has(key):
		return _looks[key]
	return _made(key)


static func _made(key: String):
	var sp := key.find(" ")
	if sp < 0:
		return null
	var kind := key.substr(0, sp)
	var rough := {"skin": 0.55, "fabric": 0.95, "cloth": 0.85, "leather": 0.5, "hair": 0.6, "fur": 0.9, "plain": 0.35,
		"figure/iris": 0.12, "figure/brow": 0.8, "figure/skin": 0.55}.get(kind, -1.0)
	if rough < 0:
		return null
	var c := key.substr(sp + 1).replace(" ", "").split(",")
	if c.size() != 3:
		return null
	for x in c:
		if not x.is_valid_int():
			return null
	var rgb := clampi(c[0].to_int(), 0, 255) << 16 | clampi(c[1].to_int(), 0, 255) << 8 | clampi(c[2].to_int(), 0, 255)
	return {"id": key, "color": rgb, "metallic": 0.0, "roughness": rough, "alpha": 1.0, "emissive": 0, "texture": "", "bumps": false,
		"doubleSided": false, "cutout": false, "unlit": false}


## The colour a textured preset multiplies its texture by (white: the texture as it is)
static func tint(l: Dictionary) -> int:
	return 0xffffff if str(l.texture) != "" else int(l.color)


## A model's own material made of a preset (Scene3DPresets.lookInto)
static func into_node(n: HZNode3D, l: Dictionary) -> void:
	n.color = int(round(float(l.alpha) * 255)) << 24 | tint(l)
	n.metallic = float(l.metallic)
	n.roughness = float(l.roughness)
	n.emissive = 0xff000000 | int(l.emissive)
	var t := str(l.texture)
	n.texture = t
	n.normal_texture = t if bool(l.bumps) else ""
	n.occlusion_texture = ""
	n.unlit = false
	n.specular = -1
	n.double_sided = bool(l.doubleSided)
	n.cutout = bool(l.cutout)
	n.roughness_texture = t if bool(l.bumps) else ""
	n.changed()


## A slot's changes made of a preset (OMaterial3D.setProperty "preset")
static func into_slot(m: HZNode3D.Material3D, l: Dictionary) -> void:
	m.color = tint(l)
	m.metallic = float(l.metallic)
	m.roughness = float(l.roughness)
	m.alpha = float(l.alpha)
	m.emissive = int(l.emissive)
	var t := str(l.texture)
	m.texture = "none" if t.is_empty() else t
	m.normal_texture = t if bool(l.bumps) and not t.is_empty() else "none"
	m.occlusion_texture = null
	m.unlit = null
	m.specular = null
	m.shininess = null
