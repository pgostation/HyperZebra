class_name HZObj3D
extends RefCounted
## Wavefront OBJ text made into a model's mesh (create model3D … from obj <text> [with mtl <text>]; HyperZebra's ObjReader,
## 3D-BASIC-SPEC-ja.md §6.2): v, vt (v turned for the top-left origin), vn, f with v, v/vt, v//vn, v/vt/vn and negative
## indices, polygons as fans, usemtl (one slot a material, in the order first used), s (smoothing groups: a face with no group
## and no normal its own vertices and normal, the others the average over their group where the text gives none).
## HyperZebra keeps the model as a .glb in the stack; here it is the node's own mesh, as a script's (the same triangles,
## normals and slots). Of the MTL only each material's Kd (its colour), d / Tr (its alpha) and Ke (its glow) are taken.

const MAX_VERTICES := 1000000
const MAX_TRIANGLES := 2000000


## The mesh ({positions, normals, uvs, indices, slots, materials: [{name, color, alpha, emissive} or null a slot]}), or the
## error's text
static func mesh(obj: String, mtl: String) -> Variant:
	var v: Array = []
	var vt: Array = []
	var vn: Array = []
	var parts := {}
	var order: Array = []
	var material := ""
	var group := 0
	var triangles := 0
	var lines := obj.replace("\r\n", "\n").replace("\r", "\n").split("\n")
	var ln := 0
	while ln < lines.size():
		var line: String = lines[ln]
		while line.ends_with("\\") and ln + 1 < lines.size():
			ln += 1
			line = line.substr(0, line.length() - 1) + " " + lines[ln]
		var hash := line.find("#")
		if hash >= 0:
			line = line.substr(0, hash)
		line = line.strip_edges()
		ln += 1
		if line.is_empty():
			continue
		var w := line.split(" ", false) if not line.contains("\t") else line.replace("\t", " ").split(" ", false)
		match w[0]:
			"v":
				v.append(_floats(w, 3))
				if v.size() > MAX_VERTICES:
					return HZ._t("The model has too many vertices", "モデルの頂点が多すぎます")
			"vt":
				var t := _floats(w, 2)
				t[1] = 1.0 - t[1]
				vt.append(t)
			"vn":
				vn.append(_floats(w, 3))
			"usemtl":
				material = line.substr(6).strip_edges()
			"s":
				group = (w[1].to_int() if w[1].is_valid_int() else 1) if w.size() > 1 and w[1].to_lower() != "off" else 0
			"f":
				if w.size() < 4:
					continue
				var n := w.size() - 1
				var c := PackedInt32Array()
				c.resize(n * 3)
				for i in n:
					var p := w[i + 1].split("/")
					c[i * 3] = _index(p[0], v.size())
					c[i * 3 + 1] = _index(p[1], vt.size()) if p.size() > 1 and not p[1].is_empty() else -1
					c[i * 3 + 2] = _index(p[2], vn.size()) if p.size() > 2 and not p[2].is_empty() else -1
					if c[i * 3] < 0:
						return HZ._t("An OBJ face refers to a vertex that is not there (line %d)" % ln,
							"OBJ の面が、ない頂点を指しています(%d 行目)" % ln)
				if not parts.has(material):
					parts[material] = {"corners": [], "groups": []}
					order.append(material)
				var part: Dictionary = parts[material]
				for i in range(1, n - 1):
					part.corners.append(PackedInt32Array([c[0], c[1], c[2], c[i * 3], c[i * 3 + 1], c[i * 3 + 2],
						c[i * 3 + 3], c[i * 3 + 4], c[i * 3 + 5]]))
					part.groups.append(group)
					triangles += 1
					if triangles > MAX_TRIANGLES:
						return HZ._t("The model has too many triangles", "モデルの三角形が多すぎます")
	if parts.is_empty():
		return HZ._t("The OBJ file has no faces", "OBJ ファイルに面がありません")
	var mtls := _mtl(mtl)
	var pos := PackedFloat32Array()
	var nrm := PackedFloat32Array()
	var uvs := PackedFloat32Array()
	var idx := PackedInt32Array()
	var slots := PackedInt32Array()
	var any_uv := false
	var mats: Array = []
	for s in order.size():
		var part: Dictionary = parts[order[s]]
		mats.append(mtls.get(order[s]))
		# (the corners made into vertices: one per distinct v/vt/vn, and smoothing group where normals are made; a flat face
		# with no group and no normal its own)
		var seen := {}
		var base := pos.size() / 3
		var given: Array = []
		var first_idx := idx.size()
		for t in part.corners.size():
			var c: PackedInt32Array = part.corners[t]
			var g: int = part.groups[t]
			for k in 3:
				var pv := c[k * 3]
				var pt := c[k * 3 + 1]
				var pn := c[k * 3 + 2]
				if pt >= 0:
					any_uv = true
				var key := ("f%d/%d" % [t, k]) if pn < 0 and g == 0 else "%d/%d/%d/%d" % [pv, pt, pn, g if pn < 0 else 0]
				var at = seen.get(key)
				if at == null:
					at = pos.size() / 3
					seen[key] = at
					var a: PackedFloat32Array = v[pv]
					pos.append_array(a)
					if pt >= 0:
						uvs.append_array(vt[pt])
					else:
						uvs.append_array(PackedFloat32Array([0, 0]))
					if pn >= 0:
						nrm.append_array(vn[pn])
					else:
						nrm.append_array(PackedFloat32Array([0, 0, 0]))
					given.append(pn >= 0)
				idx.append(at)
			slots.append(s)
		_make_normals(pos, nrm, idx, first_idx, base, given)
	# (each slot's material name, the usemtl's, and the picture its MTL names, map_Kd: the glb's material names and
	# HZ_phong map_Kd that ObjReader writes, read back as slot names and material3D textureFile)
	var names := PackedStringArray()
	var maps := PackedStringArray()
	for s in order.size():
		names.append(order[s])
		var mt = mtls.get(order[s])
		maps.append("" if mt == null else str(mt.get("map_kd", "")))
	return {"positions": pos, "normals": nrm, "uvs": uvs if any_uv else null, "indices": idx, "slots": slots, "materials": mats,
		"names": names, "maps": maps}


## Normals where the text has none: a face's own (flat faces have their own vertices), else summed over the vertex's faces
static func _make_normals(p: PackedFloat32Array, no: PackedFloat32Array, idx: PackedInt32Array, from: int, base: int, given: Array) -> void:
	if not given.has(false):
		return
	for t in range(from, idx.size(), 3):
		var a := idx[t] * 3
		var b := idx[t + 1] * 3
		var c := idx[t + 2] * 3
		var u := Vector3(p[b] - p[a], p[b + 1] - p[a + 1], p[b + 2] - p[a + 2])
		var w := Vector3(p[c] - p[a], p[c + 1] - p[a + 1], p[c + 2] - p[a + 2])
		var n := u.cross(w)
		for q in [idx[t], idx[t + 1], idx[t + 2]]:
			if not given[q - base]:
				no[q * 3] += n.x
				no[q * 3 + 1] += n.y
				no[q * 3 + 2] += n.z
	for i in given.size():
		if given[i]:
			continue
		var q := (base + i) * 3
		var l := sqrt(no[q] * no[q] + no[q + 1] * no[q + 1] + no[q + 2] * no[q + 2])
		if l > 0:
			no[q] /= l
			no[q + 1] /= l
			no[q + 2] /= l
		else:
			no[q + 1] = 1


## The MTL's materials by name: {color (0xRRGGBB), alpha (0-1), emissive (0xRRGGBB or null)}
static func _mtl(text: String) -> Dictionary:
	var out := {}
	var m = null
	for raw in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
		var line: String = raw
		var hash := line.find("#")
		if hash >= 0:
			line = line.substr(0, hash)
		line = line.strip_edges()
		if line.is_empty():
			continue
		var w := line.replace("\t", " ").split(" ", false)
		var key := w[0].to_lower()
		if key == "newmtl":
			m = {"color": 0xcccccc, "alpha": 1.0, "emissive": null}
			out[line.substr(6).strip_edges()] = m
			continue
		if m == null:
			continue
		match key:
			"kd":
				m.color = _rgb(_floats(w, 3))
			"ke":
				m.emissive = _rgb(_floats(w, 3))
			"d":
				m.alpha = clampf(_floats(w, 1)[0], 0, 1)
			"tr":
				m.alpha = 1.0 - clampf(_floats(w, 1)[0], 0, 1)
			"map_kd":
				m["map_kd"] = _map_file(w)
	return out


## map_Kd [options] file: the options and their argument counts, then the rest is the file name (ObjReader.texture)
static func _map_file(w: PackedStringArray) -> String:
	var args := {"-s": 3, "-o": 3, "-t": 3, "-bm": 1, "-blendu": 1, "-blendv": 1, "-clamp": 1, "-mm": 2, "-texres": 1, "-imfchan": 1,
		"-boost": 1, "-cc": 1, "-type": 1}
	var i := 1
	while i < w.size() and args.has(w[i].to_lower()):
		var n: int = args[w[i].to_lower()]
		var took := 0
		while took < n and i + 1 + took < w.size() and (n == 1 or w[i + 1 + took].is_valid_float()):
			took += 1
		i += 1 + maxi(1, took)
	return " ".join(w.slice(i)) if i < w.size() else ""


static func _rgb(f: PackedFloat32Array) -> int:
	var c := 0
	for k in 3:
		c = (c << 8) | clampi(int(round(clampf(f[k], 0, 1) * 255)), 0, 255)
	return c


static func _index(s: String, count: int) -> int:
	var i := s.strip_edges().to_int() if s.strip_edges().is_valid_int() else 0
	if i > 0 and i <= count:
		return i - 1
	if i < 0 and count + i >= 0:
		return count + i
	return -1


static func _floats(w: PackedStringArray, n: int) -> PackedFloat32Array:
	var out := PackedFloat32Array()
	out.resize(n)
	for i in n:
		var f := 0.0
		if i + 1 < w.size() and w[i + 1].is_valid_float():
			f = w[i + 1].to_float()
		out[i] = f if is_finite(f) else 0.0
	return out
