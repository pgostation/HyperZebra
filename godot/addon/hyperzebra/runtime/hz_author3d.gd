@tool
class_name HZAuthor3D
extends RefCounted
## Shapes the author makes from 2D (HyperZebra's Author3D and Polygons2D, 3D-MODELER-SPEC-ja.md §8.1): an extrusion (outlines
## with holes given a thickness and maybe a bevel) and a height map (a picture's brightness as heights). The lathe is in
## HZDecor3D. The code is HyperZebra's, so the same recipe makes the same mesh; where a choice turns on a sum (which point is
## inside, which corner is an ear) the sums are rounded as HyperZebra's floats are.


static func register(makers: Dictionary) -> void:
	makers["shape/extrude"] = extrude
	makers["ground/heightmap"] = heightmap


static func f32(v: float) -> float:
	return HZPresets3D.f32(v)


## A star's outline (Author3D.star): the extrusion's outline when it has none
static func star(points: int, outer: float, inner: float) -> Array:
	var out := []
	for i in points * 2:
		var a := PI / 2 + PI * i / points
		var r := outer if i % 2 == 0 else inner
		out.append(Vector2(f32(HZPresets3D.jround(f32(f32(cos(a)) * r) * 1000) / 1000.0), f32(HZPresets3D.jround(f32(f32(sin(a)) * r) * 1000) / 1000.0)))
	return out


# ---------------------------------------------------------------------------------------------- extrude

static func extrude(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var cs := r.contours("outline")
	if cs.is_empty():
		cs = [star(5, 0.3, 0.13)]
	var d := r.number("depth")
	var bevel := minf(r.number("bevel"), f32(f32(d / 2) * f32(0.95)))
	var smooth := r.flag("smooth")
	# which outline is in which: an even depth of nesting is an outside (counter-clockwise), an odd one a hole (clockwise)
	var nc := cs.size()
	var loops := []
	for c in cs:
		loops.append(_clean(c))
	var depth := PackedInt32Array()
	depth.resize(nc)
	var parent := PackedInt32Array()
	parent.resize(nc)
	for i in nc:
		parent[i] = -1
		var best := INF
		for j in nc:
			if j != i and not (loops[i] as Array).is_empty() and inside(loops[i][0], loops[j]):
				depth[i] += 1
				var a := absf(area(loops[j]))
				if a < best:
					best = a
					parent[i] = j
	for i in nc:
		var outer := depth[i] % 2 == 0
		if (area(loops[i]) > 0) != outer:
			var rev: Array = (loops[i] as Array).duplicate()
			rev.reverse()
			loops[i] = rev
	var b := HZPresets3D.Builder.new()
	var zf := d / 2
	var zb := -d / 2
	for i in nc:
		if depth[i] % 2 != 0 or (loops[i] as Array).size() < 3:
			continue
		var holes := []
		for j in nc:
			if parent[j] == i and depth[j] % 2 == 1 and (loops[j] as Array).size() >= 3:
				holes.append(loops[j])
		# the faces (inset by the bevel), front and back
		var outer_face: Array = inset(loops[i], bevel) if bevel > 0 else loops[i]
		var hole_faces := []
		for h in holes:
			hole_faces.append(inset(h, bevel) if bevel > 0 else h)
		_face(b, outer_face, hole_faces, zf, 1)
		_face(b, outer_face, hole_faces, zb, -1)
		# the sides (and the bevels' slopes)
		var all := [loops[i]]
		all.append_array(holes)
		var all_face := [outer_face]
		all_face.append_array(hole_faces)
		for k in all.size():
			var c: Array = all[k]
			var f: Array = all_face[k]
			if bevel > 0:
				_band(b, f, c, zf, zf - bevel, smooth, true)
				_band(b, c, c, zf - bevel, zb + bevel, smooth, false)
				_band(b, c, f, zb + bevel, zb, smooth, true)
			else:
				_band(b, c, c, zf, zb, smooth, false)
	return HZPresets3D.Made.new(b.made_mesh())


## A flat face at height z of an outline and its holes, facing +z (side 1) or -z
static func _face(b: HZPresets3D.Builder, outer: Array, holes: Array, z: float, side: int) -> void:
	var pts := []
	var tri := triangulate(outer, holes, pts)
	var base := b.vertex_count()
	for p in pts:
		b.vertex(p.x, p.y, z, 0, 0, side, p.x, -p.y)
	for t in tri.size() / 3:
		b.facing(base + tri[t * 3], base + tri[t * 3 + 1], base + tri[t * 3 + 2], 0, 0, side)


## The side between two copies of an outline: top at z0, bottom at z1 (the same outline, or the bevel's inset one), its normals
## out from the outline (sloped for a bevel); smooth where neighbouring edges meet at under 40°
static func _band(b: HZPresets3D.Builder, top: Array, bottom: Array, z0: float, z1: float, smooth: bool, slope: bool) -> void:
	var n := bottom.size()
	var en := []
	for i in n:
		var a: Vector2 = bottom[i]
		var c: Vector2 = bottom[(i + 1) % n]
		var dx := f32(c.x - a.x)
		var dy := f32(c.y - a.y)
		var l := f32(sqrt(dx * dx + dy * dy))
		en.append(Vector2(dy / l, -dx / l) if l > 0 else Vector2(1, 0))
	var dz := absf(z0 - z1)
	var zs := signf(z0 + z1) # (a bevel's slope leans toward its face)
	var u := 0.0
	for i in n:
		var j := (i + 1) % n
		var na := _edge_normal(en, i, true, smooth)
		var nb := _edge_normal(en, i, false, smooth)
		var len := (bottom[j] as Vector2).distance_to(bottom[i])
		var k := 0.7071 if slope else 1.0
		var kz := 0.7071 * zs if slope else 0.0
		var v0 := b.vertex(top[i].x, top[i].y, z0, na.x * k, na.y * k, kz, u, z0)
		var v1 := b.vertex(top[j].x, top[j].y, z0, nb.x * k, nb.y * k, kz, u + len, z0)
		var v2 := b.vertex(bottom[j].x, bottom[j].y, z1, nb.x * k, nb.y * k, kz, u + len, z1)
		var v3 := b.vertex(bottom[i].x, bottom[i].y, z1, na.x * k, na.y * k, kz, u, z1)
		b.quadf(v0, v1, v2, v3, en[i].x * k, en[i].y * k, kz)
		u += len


static func _edge_normal(en: Array, i: int, start: bool, smooth: bool) -> Vector2:
	var n := en.size()
	var own: Vector2 = en[i]
	var o: Vector2 = en[(i - 1 + n) % n if start else (i + 1) % n]
	if not smooth or own.x * o.x + own.y * o.y < cos(deg_to_rad(40)):
		return own
	var s := own + o
	var l := s.length()
	return s / l if l > 0 else own


## An outline moved in from its edges by d (each corner along its mitre, at most 3·d)
static func inset(c: Array, d: float) -> Array:
	var n := c.size()
	var out := []
	for i in n:
		var p: Vector2 = c[(i - 1 + n) % n]
		var q: Vector2 = c[i]
		var s: Vector2 = c[(i + 1) % n]
		var n1 := _unit_normal(p, q)
		var n2 := _unit_normal(q, s)
		var mx := f32(n1.x + n2.x)
		var my := f32(n1.y + n2.y)
		var ml := f32(sqrt(mx * mx + my * my))
		if ml < f32(1e-6):
			mx = n1.x
			my = n1.y
			ml = 1
		mx = f32(mx / ml)
		my = f32(my / ml)
		var cs := f32(f32(mx * n1.x) + f32(my * n1.y))
		var k := minf(f32(3 * d), f32(d / maxf(f32(1e-3), cs)))
		out.append(Vector2(f32(q.x - f32(mx * k)), f32(q.y - f32(my * k)))) # (the normal points out of the material: in is against it)
	return out


static func _unit_normal(a: Vector2, b: Vector2) -> Vector2:
	var dx := f32(b.x - a.x)
	var dy := f32(b.y - a.y)
	var l := f32(sqrt(dx * dx + dy * dy))
	return Vector2(f32(dy / l), f32(-dx / l)) if l > 0 else Vector2.ZERO


## an outline's area, positive counter-clockwise (the products as floats, the sum as a double: Author3D.area)
static func area(c: Array) -> float:
	var a := 0.0
	for i in c.size():
		var p: Vector2 = c[i]
		var q: Vector2 = c[(i + 1) % c.size()]
		a += f32(f32(p.x * q.y) - f32(q.x * p.y))
	return a / 2


static func inside(p: Vector2, c: Array) -> bool:
	var inn := false
	var j := c.size() - 1
	for i in c.size():
		var ci: Vector2 = c[i]
		var cj: Vector2 = c[j]
		if (ci.y > p.y) != (cj.y > p.y):
			var x := f32(f32(f32(f32(cj.x - ci.x) * f32(p.y - ci.y)) / f32(cj.y - ci.y)) + ci.x)
			if p.x < x:
				inn = not inn
		j = i
	return inn


## An outline without repeated points (nor its end repeating its start)
static func _clean(c: Array) -> Array:
	var o := []
	for p in c:
		if o.is_empty() or _d2(o[o.size() - 1], p) > f32(1e-7):
			o.append(p)
	while o.size() > 1 and _d2(o[0], o[o.size() - 1]) <= f32(1e-7):
		o.remove_at(o.size() - 1)
	return o


static func _d2(a: Vector2, b: Vector2) -> float:
	var x := f32(a.x - b.x)
	var y := f32(a.y - b.y)
	return f32(sqrt(x * x + y * y))


# ---------------------------------------------------------------------------------------------- triangles of a polygon with holes (Polygons2D)

## Triangles (3 indices each) of the points added to pts: each hole joined to the outline by a cut to the nearest point it can
## see, then ears cut off one by one. The outline goes counter-clockwise, the holes clockwise.
static func triangulate(outer: Array, holes: Array, pts: Array) -> PackedInt32Array:
	var poly := []
	for p in outer:
		poly.append(pts.size())
		pts.append(p)
	# holes from the one furthest right (its rightmost point) in
	var hs := HZPresets3D.stable_sort(holes, func(a, b) -> bool: return _max_x(a) > _max_x(b))
	for h in hs:
		var base := pts.size()
		for p in h:
			pts.append(p)
		var m := 0
		for i in range(1, h.size()):
			if h[i].x > h[m].x:
				m = i
		var mp: Vector2 = h[m]
		# the nearest point of the polygon so far that the cut to it crosses no edge
		var best := -1
		var bd := INF
		for k in poly.size():
			var v: Vector2 = pts[poly[k]]
			var dx := f32(v.x - mp.x)
			var dy := f32(v.y - mp.y)
			var d := f32(f32(dx * dx) + f32(dy * dy))
			if d >= bd:
				continue
			if _crosses(mp, v, pts, poly, h):
				continue
			bd = d
			best = k
		if best < 0:
			continue # (a hole it cannot reach: left out)
		var joined := poly.slice(0, best + 1)
		for i in h.size() + 1:
			joined.append(base + (m + i) % h.size())
		joined.append(poly[best])
		joined.append_array(poly.slice(best + 1))
		poly = joined
	return _ear_clip(poly, pts)


static func _max_x(h: Array) -> float:
	var m := -INF
	for p in h:
		m = maxf(m, p.x)
	return m


## Whether the segment a-b crosses an edge of the polygon or of the hole (edges touching a or b do not count)
static func _crosses(a: Vector2, b: Vector2, pts: Array, poly: Array, hole: Array) -> bool:
	var n := poly.size()
	for i in n:
		var p: Vector2 = pts[poly[i]]
		var q: Vector2 = pts[poly[(i + 1) % n]]
		if p == a or p == b or q == a or q == b:
			continue
		if _intersect(a, b, p, q):
			return true
	for i in hole.size():
		var p: Vector2 = hole[i]
		var q: Vector2 = hole[(i + 1) % hole.size()]
		if p == a or p == b or q == a or q == b:
			continue
		if _intersect(a, b, p, q):
			return true
	return false


## (Polygons2D.cross: the differences as floats, the products as doubles)
static func _cross(o: Vector2, a: Vector2, b: Vector2) -> float:
	return f32(a.x - o.x) * f32(b.y - o.y) - f32(a.y - o.y) * f32(b.x - o.x)


static func _intersect(a: Vector2, b: Vector2, c: Vector2, d: Vector2) -> bool:
	var d1 := _cross(c, d, a)
	var d2 := _cross(c, d, b)
	var d3 := _cross(a, b, c)
	var d4 := _cross(a, b, d)
	return (d1 > 0 and d2 < 0 or d1 < 0 and d2 > 0) and (d3 > 0 and d4 < 0 or d3 < 0 and d4 > 0)


## Ears cut off a counter-clockwise polygon (its points may repeat where holes were joined)
static func _ear_clip(poly: Array, pts: Array) -> PackedInt32Array:
	var v := poly.duplicate()
	var out := PackedInt32Array()
	var guard := 0
	var i := 0
	while v.size() > 3 and guard < v.size() * 2:
		var n := v.size()
		var ia := (i - 1 + n) % n
		var ib := i % n
		var ic := (i + 1) % n
		var a: Vector2 = pts[v[ia]]
		var b: Vector2 = pts[v[ib]]
		var c: Vector2 = pts[v[ic]]
		if _cross(a, b, c) > 1e-12 and not _any_inside(v, pts, ia, ib, ic, a, b, c):
			out.append(v[ia])
			out.append(v[ib])
			out.append(v[ic])
			v.remove_at(ib)
			guard = 0
			i = maxi(0, ib - 1)
		else:
			i = (i + 1) % n
			guard += 1
	if v.size() > 3: # (no ear left: a twisted outline) a fan of what is left, so something is drawn
		for j in range(1, v.size() - 1):
			out.append(v[0])
			out.append(v[j])
			out.append(v[j + 1])
	elif v.size() == 3 and _cross(pts[v[0]], pts[v[1]], pts[v[2]]) > 0:
		out.append(v[0])
		out.append(v[1])
		out.append(v[2])
	return out


static func _any_inside(v: Array, pts: Array, ia: int, ib: int, ic: int, a: Vector2, b: Vector2, c: Vector2) -> bool:
	for j in v.size():
		if j == ia or j == ib or j == ic:
			continue
		var p: Vector2 = pts[v[j]]
		if p == a or p == b or p == c:
			continue
		if _cross(a, b, p) >= 0 and _cross(b, c, p) >= 0 and _cross(c, a, p) >= 0:
			return true
	return false


# ---------------------------------------------------------------------------------------------- height map

## A small hill: the heights a height map without a picture has
static func hill(res: int) -> PackedByteArray:
	var h := PackedByteArray()
	h.resize(res * res)
	for z in res:
		for x in res:
			var dx := (x - (res - 1) / 2.0) / (res / 2.0)
			var dz := (z - (res - 1) / 2.0) / (res / 2.0)
			h[z * res + x] = HZPresets3D.jround(255 * maxf(0, cos(minf(1, sqrt(dx * dx + dz * dz)) * PI / 2))) & 255
	return h


static func heightmap(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var data := hill(16) if r.text("heights").is_empty() else r.data("heights")
	var res := int(floor(sqrt(float(data.size()))))
	if res < 2:
		data = hill(16)
		res = 16
	var w := r.number("width")
	var dp := r.number("depth")
	var big_h := r.number("height")
	var base := r.number("base")
	var y := PackedFloat32Array()
	y.resize(res * res)
	for i in res * res:
		y[i] = f32(data[i] / 255.0) * big_h
	var b := HZPresets3D.Builder.new()
	var sx := w / (res - 1)
	var sz := dp / (res - 1)
	for z in res:
		for x in res:
			var hl := y[z * res + maxi(0, x - 1)]
			var hr := y[z * res + mini(res - 1, x + 1)]
			var hu := y[maxi(0, z - 1) * res + x]
			var hd := y[mini(res - 1, z + 1) * res + x]
			var nx := -(hr - hl) / (sx * (mini(res - 1, x + 1) - maxi(0, x - 1)))
			var nz := -(hd - hu) / (sz * (mini(res - 1, z + 1) - maxi(0, z - 1)))
			var l := sqrt(nx * nx + 1 + nz * nz)
			b.vertex(-w / 2 + x * sx, y[z * res + x], -dp / 2 + z * sz, nx / l, 1 / l, nz / l, float(x) / (res - 1), float(z) / (res - 1))
	for z in res - 1:
		for x in res - 1:
			var a := z * res + x
			b.quadf(a, a + 1, a + res + 1, a + res, 0, 1, 0)
	if base > 0: # a relief: its sides down to the base and a bottom
		var bottom := -base
		var edges := [[0, 1], [res * (res - 1), 1], [0, res], [res - 1, res]]
		var out := [Vector3(0, 0, -1), Vector3(0, 0, 1), Vector3(-1, 0, 0), Vector3(1, 0, 0)]
		for e in 4:
			var start: int = edges[e][0]
			var step: int = edges[e][1]
			var o: Vector3 = out[e]
			for k in res - 1:
				var pa := b.position(start + k * step)
				var pc := b.position(start + (k + 1) * step)
				var v0 := b.vertex(pa.x, pa.y, pa.z, o.x, 0, o.z, k, pa.y)
				var v1 := b.vertex(pc.x, pc.y, pc.z, o.x, 0, o.z, k + 1, pc.y)
				var v2 := b.vertex(pc.x, bottom, pc.z, o.x, 0, o.z, k + 1, bottom)
				var v3 := b.vertex(pa.x, bottom, pa.z, o.x, 0, o.z, k, bottom)
				b.quadf(v0, v1, v2, v3, o.x, 0, o.z)
		b.rect(0, bottom, 0, w / 2, 0, 0, 0, 0, dp / 2, 0, -1, 0, 0, 0)
	var m := HZPresets3D.Made.new(b.made_mesh())
	if absf(w - dp) < 1e-4 and base == 0: # (height3D: a square grid of heights)
		m.heights = y
		m.res = res - 1
		m.size = w
	return m
