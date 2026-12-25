class_name HZWalkParts
extends RefCounted
## The buttons, fields and shapes of a card as ground for walk2D (PATHFINDING-2D-SPEC-ja.md §4.1), as HyperZebra's WalkParts:
## the shapes that are walkable are the floor - with one there, sprites walk inside them only, hidden ones too - and the parts
## that are an obstacle close the cells they touch while they are shown. A shape counts by its outline, turned as it is; an
## open line that is not filled is a wall as thick as its stroke. Parts do not scroll with the sprites: their places are read
## as points of the stage.
## The outlines are made here as HyperZebra makes them (its curves into as many legs), not taken from the drawing: a cell more
## or less is another way.

## The walkable shapes of the layers (the background, then the card)
static func floors(layers: Array) -> Array:
	var out: Array = []
	for o in layers:
		if o != null:
			for s in HZ._parts_index(o)[&"shape"]:
				if s.walkable and _flat(s):
					out.append(s)
	return out


## The parts in the way now: those with obstacle that are shown
static func obstacles(layers: Array) -> Array:
	var out: Array = []
	for o in layers:
		if o == null:
			continue
		var all: Dictionary = HZ._parts_index(o)
		for list in [all[&"part"], all[&"shape"]]:
			for p in list:
				if p.obstacle and _shown(p) and _flat(p):
					out.append(p)
	return out


static func _flat(p: HZPart) -> bool:
	return not (p is HZShape and p.is_scene3d()) and HZPlace3D.of(p) == null


## Its own visible (not what a timeline gives it) and its panel's
static func _shown(p: HZPart) -> bool:
	if not (p.hz_own.visible if p.hz_own != null else p.visible):
		return false
	var pn: HZPanel = HZ.panel_of(p)
	return pn == null or pn.visible


static func _f32(v: float) -> float:
	return PackedFloat32Array([v])[0]


## A shape that counts by its rectangle (a text one as when it is clicked)
static func _box(s: HZShape) -> bool:
	return s.is_scene3d() or s.kind == "text" or s.kind == "rectangle" and s.radius <= 0


## Drawn as a line only (nothing fills it)
static func _lined(s: HZShape) -> bool:
	return s.kind == "line" and s.path == "" or s.fill == Color(0, 0, 0, 0) and not s.gradient and not s.has_meta(&"hz_has_texture")


## What the place and the outline of a part come from: as long as it is equal they are the same
static func key(p: HZPart) -> Array:
	var at: Vector2 = p.hz_own.position if p.hz_own != null else p.position
	if p is HZShape:
		var turned := _f32(p.rotation_degrees_hz)
		if not _box(p):
			return [p.get_instance_id(), at.x, at.y, p.size.x, p.size.y, turned, p.kind, p.path, p.sides, _f32(p.radius),
				_f32(p.stroke_width) if _lined(p) else -1.0]
		return [p.get_instance_id(), at.x, at.y, p.size.x, p.size.y, turned]
	return [p.get_instance_id(), at.x, at.y, p.size.x, p.size.y, 0.0]


# ---------------------------------------------------------------------------------------------- outlines

## The edges of an outline on the stage: x0, y0, x1, y1 each; whether it is filled by its winding (else by even and odd)
class Outline extends RefCounted:
	var edges := PackedFloat64Array()
	var winding := true

	func add(x0: float, y0: float, x1: float, y1: float) -> void:
		if x0 == x1 and y0 == y1:
			return
		edges.append(x0)
		edges.append(y0)
		edges.append(x1)
		edges.append(y1)


## area: an open line counts as closed (a floor); else one that is only a line is as thick as its stroke
static func outline(p: HZPart, area: bool) -> Outline:
	var out := Outline.new()
	var at: Vector2 = p.hz_own.position if p.hz_own != null else p.position
	var w := p.size.x
	var h := p.size.y
	var turned := deg_to_rad(_f32(p.rotation_degrees_hz)) if p is HZShape else 0.0
	var sn := 0.0 if turned == 0 else sin(turned)
	var cs := 1.0 if turned == 0 else cos(turned)
	var cx := w / 2
	var cy := h / 2
	var ox := at.x + cx
	var oy := at.y + cy
	if not (p is HZShape) or _box(p):
		var xs := [-cx, cx, cx, -cx]
		var ys := [-cy, -cy, cy, cy]
		for i in 4:
			var j := (i + 1) % 4
			out.add(ox + xs[i] * cs - ys[i] * sn, oy + xs[i] * sn + ys[i] * cs, ox + xs[j] * cs - ys[j] * sn, oy + xs[j] * sn + ys[j] * cs)
		return out
	var line := not area and _lined(p)
	var stroke := _f32(p.stroke_width)
	var sub := PackedFloat64Array() # (the points of the part of the path there is now: x, y each)
	var x := 0.0
	var y := 0.0
	var x0 := 0.0
	var y0 := 0.0 # (where the path is, and where its part began)
	for seg in _segments(p):
		var c: PackedFloat64Array = seg[1]
		var t: int = seg[0]
		if t == 4: # (what comes next without a move goes on from the part's beginning)
			_finish(out, sub, true, line, stroke)
			if sub.size() > 2:
				sub.resize(2)
			x = x0
			y = y0
			continue
		if t == 0:
			_finish(out, sub, false, line, stroke)
			sub = PackedFloat64Array()
			x0 = c[0]
			y0 = c[1]
		var legs := 1
		if t == 3:
			legs = _legs(maxf(_bend(x, y, c[0], c[1], c[2], c[3]), _bend(c[0], c[1], c[2], c[3], c[4], c[5])) * 3)
		elif t == 2:
			legs = _legs(_bend(x, y, c[0], c[1], c[2], c[3]))
		var to := 4 if t == 3 else (2 if t == 2 else 0)
		for k in range(1, legs + 1):
			var u := float(k) / legs
			var v := 1 - u
			var px := c[to]
			var py := c[to + 1]
			if k < legs and to == 4:
				px = v * v * v * x + 3 * v * v * u * c[0] + 3 * v * u * u * c[2] + u * u * u * c[4]
				py = v * v * v * y + 3 * v * v * u * c[1] + 3 * v * u * u * c[3] + u * u * u * c[5]
			elif k < legs:
				px = v * v * x + 2 * v * u * c[0] + u * u * c[2]
				py = v * v * y + 2 * v * u * c[1] + u * u * c[3]
			px -= cx
			py -= cy
			sub.append(ox + px * cs - py * sn)
			sub.append(oy + px * sn + py * cs)
		x = c[to]
		y = c[to + 1]
	_finish(out, sub, false, line, stroke)
	return out


## How far a point of a curve is from the middle of its neighbours, twice; how many legs keep a curve that bends so within a
## quarter of a pixel of itself
static func _bend(x0: float, y0: float, x1: float, y1: float, x2: float, y2: float) -> float:
	var dx := x0 - 2 * x1 + x2
	var dy := y0 - 2 * y1 + y2
	return sqrt(dx * dx + dy * dy)


static func _legs(bends: float) -> int:
	return maxi(1, mini(256, int(ceilf(sqrt(bends)))))


## One part of a path: a closed one (or one that counts as closed) its edges, a line a thin box along each of its legs
static func _finish(out: Outline, p: PackedFloat64Array, closed: bool, line: bool, stroke: float) -> void:
	@warning_ignore("integer_division")
	var n := p.size() / 2
	if n < 2:
		return
	if not line or closed or n > 3 and p[0] == p[2 * n - 2] and p[1] == p[2 * n - 1]:
		for i in n:
			var j := (i + 1) % n
			out.add(p[2 * i], p[2 * i + 1], p[2 * j], p[2 * j + 1])
		return
	var half := maxf(0.5, stroke / 2)
	for i in range(1, n):
		var qx := p[2 * i - 2]
		var qy := p[2 * i - 1]
		var rx := p[2 * i]
		var ry := p[2 * i + 1]
		var dx := rx - qx
		var dy := ry - qy
		var d := sqrt(dx * dx + dy * dy)
		if d < 1e-9:
			continue
		var nx := -dy / d * half
		var ny := dx / d * half
		out.add(qx + nx, qy + ny, rx + nx, ry + ny)
		out.add(rx + nx, ry + ny, rx - nx, ry - ny)
		out.add(rx - nx, ry - ny, qx - nx, qy - ny)
		out.add(qx - nx, qy - ny, qx + nx, qy + ny)


# ---- the parts of a shape's outline: [0 move | 1 line | 2 quadratic | 3 cubic | 4 close, its points] (Java's shapes)

static func _segments(s: HZShape) -> Array:
	var w := s.size.x
	var h := s.size.y
	match s.kind:
		"rectangle":
			return _round_rectangle(w, h, 2 * _f32(s.radius))
		"ellipse":
			var p := 0.5 + 0.5522847498307933 * 0.5
			var n := 0.5 - 0.5522847498307933 * 0.5
			var out: Array = [[0, PackedFloat64Array([w, 0.5 * h])]]
			for c in [[1.0, p, p, 1.0, 0.5, 1.0], [n, 1.0, 0.0, p, 0.0, 0.5], [0.0, n, n, 0.0, 0.5, 0.0], [p, 0.0, 1.0, n, 1.0, 0.5]]:
				out.append([3, PackedFloat64Array([c[0] * w, c[1] * h, c[2] * w, c[3] * h, c[4] * w, c[5] * h])])
			out.append([4, PackedFloat64Array()])
			return out
		"regularPolygon":
			var n := maxi(3, s.sides)
			var out: Array = []
			for i in n:
				var a := -PI / 2 + i * 2 * PI / n
				out.append([0 if i == 0 else 1, PackedFloat64Array([w / 2.0 + w / 2.0 * cos(a), h / 2.0 + h / 2.0 * sin(a)])])
			out.append([4, PackedFloat64Array()])
			return out
		"line":
			if s.path == "":
				return [[0, PackedFloat64Array([0.0, 0.0])], [1, PackedFloat64Array([w, h])]]
	return path_segments(s.path)


static func _round_rectangle(w: float, h: float, arc: float) -> Array:
	var aw := minf(w, absf(arc))
	var ah := minf(h, absf(arc))
	var a := 1.0 - cos(PI / 4.0)
	var b := tan(PI / 4.0)
	var c := sqrt(1.0 + b * b) - 1 + a
	var v := (1.0 - 4.0 / 3.0 * a * b / c) / 2.0
	# (each point: w * the first + arc * the second, h * the third + arc * the fourth)
	var parts := [[0, [0.0, 0.0, 0.0, 0.5]], [1, [0.0, 0.0, 1.0, -0.5]],
		[3, [0.0, 0.0, 1.0, -v, 0.0, v, 1.0, 0.0, 0.0, 0.5, 1.0, 0.0]], [1, [1.0, -0.5, 1.0, 0.0]],
		[3, [1.0, -v, 1.0, 0.0, 1.0, 0.0, 1.0, -v, 1.0, 0.0, 1.0, -0.5]], [1, [1.0, 0.0, 0.0, 0.5]],
		[3, [1.0, 0.0, 0.0, v, 1.0, -v, 0.0, 0.0, 1.0, -0.5, 0.0, 0.0]], [1, [0.0, 0.5, 0.0, 0.0]],
		[3, [0.0, v, 0.0, 0.0, 0.0, 0.0, 0.0, v, 0.0, 0.0, 0.0, 0.5]], [4, []]]
	var out: Array = []
	for p in parts:
		var at := PackedFloat64Array()
		for i in range(0, p[1].size(), 4):
			at.append(p[1][i] * w + p[1][i + 1] * aw)
			at.append(p[1][i + 2] * h + p[1][i + 3] * ah)
		out.append([p[0], at])
	return out


static var _token: RegEx


## An SVG path's parts (ShapePath.parse)
static func path_segments(d: String) -> Array:
	if _token == null:
		_token = RegEx.create_from_string("[AaCcHhLlMmQqSsTtVvZz]|[-+]?(?:[0-9]*\\.[0-9]+|[0-9]+\\.?[0-9]*)(?:[eE][-+]?[0-9]+)?")
	var tokens := PackedStringArray()
	for m in _token.search_all(d):
		tokens.append(m.get_string())
	var out: Array = []
	var i := 0
	var cmd := ""
	var previous := ""
	var x := 0.0
	var y := 0.0
	var sx := 0.0
	var sy := 0.0
	var cx := 0.0
	var cy := 0.0
	var qx := 0.0
	var qy := 0.0
	while i < tokens.size():
		if _letter(tokens[i]):
			cmd = tokens[i]
			i += 1
			if cmd == "Z" or cmd == "z":
				if not out.is_empty() and out[-1][0] != 4:
					out.append([4, PackedFloat64Array()])
				x = sx
				y = sy
				previous = "Z"
				continue
		if cmd == "":
			break
		var op := cmd.to_upper()
		var bx := 0.0 if op == cmd else x
		var by := 0.0 if op == cmd else y
		var need: int = {"H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "A": 7}.get(op, 2)
		if i + need > tokens.size() or _letter(tokens[i]):
			break
		var v := PackedFloat64Array()
		for k in need:
			if _letter(tokens[i + k]):
				return out
			v.append(tokens[i + k].to_float())
		i += need
		if out.is_empty() and op != "M":
			break
		match op:
			"M":
				x = bx + v[0]
				y = by + v[1]
				out.append([0, PackedFloat64Array([x, y])])
				sx = x
				sy = y
				cmd = "L" if op == cmd else "l"
			"L":
				x = bx + v[0]
				y = by + v[1]
				out.append([1, PackedFloat64Array([x, y])])
			"H":
				x = bx + v[0]
				out.append([1, PackedFloat64Array([x, y])])
			"V":
				y = by + v[0]
				out.append([1, PackedFloat64Array([x, y])])
			"C":
				cx = bx + v[2]
				cy = by + v[3]
				x = bx + v[4]
				y = by + v[5]
				out.append([3, PackedFloat64Array([bx + v[0], by + v[1], cx, cy, x, y])])
			"S":
				var ax := 2 * x - cx if previous in ["C", "S"] else x
				var ay := 2 * y - cy if previous in ["C", "S"] else y
				cx = bx + v[0]
				cy = by + v[1]
				x = bx + v[2]
				y = by + v[3]
				out.append([3, PackedFloat64Array([ax, ay, cx, cy, x, y])])
			"Q":
				qx = bx + v[0]
				qy = by + v[1]
				x = bx + v[2]
				y = by + v[3]
				out.append([2, PackedFloat64Array([qx, qy, x, y])])
			"T":
				qx = 2 * x - qx if previous in ["Q", "T"] else x
				qy = 2 * y - qy if previous in ["Q", "T"] else y
				x = bx + v[0]
				y = by + v[1]
				out.append([2, PackedFloat64Array([qx, qy, x, y])])
			"A":
				_arc(out, x, y, bx + v[5], by + v[6], v[0], v[1], v[2], v[3] != 0, v[4] != 0)
				x = bx + v[5]
				y = by + v[6]
		previous = op
	return out


static func _letter(t: String) -> bool:
	var c := t.unicode_at(0)
	return c >= 65 and c <= 90 or c >= 97 and c <= 122


## An arc as cubics of at most 90 degrees each
static func _arc(out: Array, x1: float, y1: float, x2: float, y2: float, rx: float, ry: float, rotation: float, large: bool, sweep: bool) -> void:
	rx = absf(rx)
	ry = absf(ry)
	if rx == 0 or ry == 0 or x1 == x2 and y1 == y2:
		out.append([1, PackedFloat64Array([x2, y2])])
		return
	var co := cos(deg_to_rad(rotation))
	var si := sin(deg_to_rad(rotation))
	var dx := (x1 - x2) / 2
	var dy := (y1 - y2) / 2
	var xp := co * dx + si * dy
	var yp := -si * dx + co * dy
	var wide := xp * xp / (rx * rx) + yp * yp / (ry * ry)
	if wide > 1:
		rx *= sqrt(wide)
		ry *= sqrt(wide)
	var over := maxf(0, (rx * rx * ry * ry - rx * rx * yp * yp - ry * ry * xp * xp) / (rx * rx * yp * yp + ry * ry * xp * xp))
	var coef := (-1 if large == sweep else 1) * sqrt(over)
	var cxp := coef * rx * yp / ry
	var cyp := -coef * ry * xp / rx
	var cx := co * cxp - si * cyp + (x1 + x2) / 2
	var cy := si * cxp + co * cyp + (y1 + y2) / 2
	var start := atan2((yp - cyp) / ry, (xp - cxp) / rx)
	var delta := atan2((-yp - cyp) / ry, (-xp - cxp) / rx) - start
	if sweep and delta < 0:
		delta += PI * 2
	if not sweep and delta > 0:
		delta -= PI * 2
	var count := int(ceilf(absf(delta) / (PI / 2)))
	var step := delta / count
	for j in count:
		var a := start + j * step
		var b := a + step
		var k := 4.0 / 3 * tan(step / 4)
		var at := PackedFloat64Array()
		for p in [[cos(a) - k * sin(a), sin(a) + k * cos(a)], [cos(b) + k * sin(b), sin(b) - k * cos(b)], [cos(b), sin(b)]]:
			at.append(cx + co * rx * p[0] - si * ry * p[1])
			at.append(cy + si * rx * p[0] + co * ry * p[1])
		out.append([3, at])


## The rectangle round some shapes: left, top, right, bottom; empty: they have no area
static func bounds(shapes: Array) -> PackedFloat64Array:
	var b := PackedFloat64Array()
	for s in shapes:
		var e := outline(s, true).edges
		for i in range(0, e.size(), 2):
			if b.is_empty():
				b = PackedFloat64Array([e[i], e[i + 1], e[i], e[i + 1]])
			b[0] = minf(b[0], e[i])
			b[1] = minf(b[1], e[i + 1])
			b[2] = maxf(b[2], e[i])
			b[3] = maxf(b[3], e[i + 1])
	return b


# ---------------------------------------------------------------------------------------------- outlines on the cells

## Where a row of cells' middles is inside an outline: the first and the last column of each stretch, one after another
static func _across(o: Outline, y: float, left: float, cw: float, cols: int) -> PackedInt32Array:
	var xs := PackedFloat64Array()
	var ways := PackedInt32Array()
	var e := o.edges
	for i in range(0, e.size(), 4):
		var y0 := e[i + 1]
		var y1 := e[i + 3]
		if (y0 <= y) == (y1 <= y):
			continue
		var x := e[i] + (y - y0) * (e[i + 2] - e[i]) / (y1 - y0)
		var k := xs.size() # (kept in order: there are few)
		while k > 0 and xs[k - 1] > x:
			k -= 1
		xs.insert(k, x)
		ways.insert(k, 1 if y1 > y0 else -1)
	var out := PackedInt32Array()
	var wound := 0
	for k in xs.size() - 1:
		wound += ways[k] if o.winding else 1
		if wound == 0 if o.winding else (wound & 1) == 0:
			continue
		var c0 := maxi(0, int(ceilf((xs[k] - left) / cw - 0.5)))
		var c1 := mini(cols - 1, int(ceilf((xs[k + 1] - left) / cw - 0.5)) - 1)
		if c0 <= c1:
			out.append(c0)
			out.append(c1)
	return out


## The cells whose middle is inside one of the floors stay as they are, the others are closed (cost 0)
static func keep_inside(shapes: Array, cost: PackedFloat32Array, cols: int, rows: int, left: float, top: float, cw: float, ch: float) -> void:
	var inside := PackedByteArray()
	inside.resize(cols * rows)
	for s in shapes:
		var o := outline(s, true)
		for j in rows:
			var runs := _across(o, top + (j + 0.5) * ch, left, cw, cols)
			for q in range(0, runs.size(), 2):
				for c in range(j * cols + runs[q], j * cols + runs[q + 1] + 1):
					inside[c] = 1
	for k in cost.size():
		if inside[k] == 0:
			cost[k] = 0.0


## The cells a part in the way touches, as rectangles of cells (column, row, column, row each): a cell is touched when its
## middle is inside, or an edge goes through it (not along its side)
static func touched(o: Outline, cols: int, rows: int, left: float, top: float, cw: float, ch: float) -> PackedInt32Array:
	var skin := HZPathGrid2D.SKIN
	var e := o.edges
	var out := PackedInt32Array()
	if e.is_empty():
		return out
	var y0 := INF
	var y1 := -INF
	for i in range(1, e.size(), 2):
		y0 = minf(y0, e[i])
		y1 = maxf(y1, e[i])
	var before := PackedByteArray()
	var first := -1 # (where the rows that are all the same began: their rectangles go on down)
	for j in range(maxi(0, int(floorf((y0 - top) / ch))), mini(rows - 1, int(floorf((y1 - top) / ch))) + 1):
		var row := PackedByteArray()
		row.resize(cols)
		var a := top + j * ch
		var b := a + ch
		var runs := _across(o, a + ch / 2, left, cw, cols)
		for q in range(0, runs.size(), 2):
			for c in range(runs[q], runs[q + 1] + 1):
				row[c] = 1
		for i in range(0, e.size(), 4):
			var ax := e[i]
			var ay := e[i + 1]
			var bx := e[i + 2]
			var by := e[i + 3]
			var lo := minf(ay, by)
			var hi := maxf(ay, by)
			if int(floorf((lo + skin - top) / ch)) > j or int(floorf((hi - skin - top) / ch)) < j:
				continue
			var xa := ax
			var xb := bx
			if lo < a or hi > b: # (only its part in this row)
				var t := (bx - ax) / (by - ay)
				xa = ax + (maxf(lo, a) - ay) * t
				xb = ax + (minf(hi, b) - ay) * t
			for c in range(maxi(0, int(floorf((minf(xa, xb) + skin - left) / cw))), mini(cols - 1, int(floorf((maxf(xa, xb) - skin - left) / cw))) + 1):
				row[c] = 1
		if first >= 0 and row == before:
			for q in range(first, out.size(), 4):
				out[q + 3] = j
			continue
		first = out.size()
		var c := 0
		while c < cols:
			if row[c] != 0:
				var from := c
				while c + 1 < cols and row[c + 1] != 0:
					c += 1
				out.append_array(PackedInt32Array([from, j, c, j]))
			c += 1
		before = row
	return out
