class_name HZNavGrid3D
extends RefCounted
## Where models can walk in a 3D space (HyperZebra's NavGrid3D, 3D-RPG-SAMPLE-SPEC-ja.md §4.1): a height field over the
## floor seen from above. The faces of the models that are walkable (no steeper than MAX_SLOPE) give each cell of the grid a
## floor height (the highest floor over the cell's middle); the models that are an obstacle take away the cells under them
## where they stand between a step and a head above that floor. A cell also knows how far it is from the nearest cell that
## cannot be walked on (its clearance), so one grid serves walkers of any radius.
## A path is A* over the cells (eight ways, no corner cut, no step up or down higher than STEP), then pulled straight: from
## each corner the furthest later cell that can be seen across walkable ground. The numbers are kept as HyperZebra keeps
## them (32-bit), so the same space gives the same paths.

const MAX_SLOPE := 50.0
const STEP := 0.35
const HEAD := 1.8
const MAX_SIDE := 512
## √2 and √2 - 1 as 32-bit floats (Java's (float)Math.sqrt(2))
const DIAG := 1.4142135381698608
const DIAG1 := 0.41421356797218323
const BIG := 1e9

var x0 := 0.0
var z0 := 0.0
var cell := 0.1
var nx := 0
var nz := 0
## each cell's floor height (NaN: no floor)
var height := PackedFloat32Array()
## each cell's distance to the nearest cell that cannot be walked on (m); 0 for those
var clearance := PackedFloat32Array()
## what it was made from (HZWalk3D's key)
var key := ""
var _blocked := PackedByteArray()


## The grid of the floors and the obstacles given (triangles in world space, 9 numbers each); null when there is no floor
static func build(floors: PackedFloat32Array, walls: PackedFloat32Array, made_from: String) -> HZNavGrid3D:
	if floors.size() < 9:
		return null
	var min_x := INF
	var min_z := INF
	var max_x := -INF
	var max_z := -INF
	for i in range(0, floors.size(), 3):
		min_x = minf(min_x, floors[i])
		max_x = maxf(max_x, floors[i])
		min_z = minf(min_z, floors[i + 2])
		max_z = maxf(max_z, floors[i + 2])
	var side := maxf(max_x - min_x, max_z - min_z)
	var c := _f32(maxf(0.1, side / MAX_SIDE))
	# a border cell round it: the edge of the floor is always a cell that cannot be walked on
	var g := HZNavGrid3D.new()
	g.cell = c
	g.nx = mini(MAX_SIDE + 2, int(ceil(_f32((max_x - min_x) / c))) + 2)
	g.nz = mini(MAX_SIDE + 2, int(ceil(_f32((max_z - min_z) / c))) + 2)
	g.x0 = _f32(min_x - c)
	g.z0 = _f32(min_z - c)
	g.key = made_from
	g.height.resize(g.nx * g.nz)
	g.height.fill(NAN)
	g.clearance.resize(g.nx * g.nz)
	var cos_max := cos(deg_to_rad(MAX_SLOPE))
	for o in range(0, floors.size() - 8, 9):
		var ux := floors[o + 3] - floors[o]
		var uy := floors[o + 4] - floors[o + 1]
		var uz := floors[o + 5] - floors[o + 2]
		var wx := floors[o + 6] - floors[o]
		var wy := floors[o + 7] - floors[o + 1]
		var wz := floors[o + 8] - floors[o + 2]
		var n_x := uy * wz - uz * wy
		var n_y := uz * wx - ux * wz
		var n_z := ux * wy - uy * wx
		var ln := sqrt(n_x * n_x + n_y * n_y + n_z * n_z)
		if ln < 1e-9 or absf(n_y) / ln < cos_max:
			continue  # (either winding: a face seen from below is floor too)
		g._fill(floors, o, false)
	g._blocked.resize(g.nx * g.nz)
	for o in range(0, walls.size() - 8, 9):
		g._fill(walls, o, true)
	g._clearances()
	g._blocked = PackedByteArray()
	return g


## A number as a 32-bit float holds it
static func _f32(v: float) -> float:
	var a := PackedFloat32Array([v])
	return a[0]


## A triangle's cells: floor raises their heights; an obstacle blocks those whose floor it stands over between a step and a
## head. Its inside by the cells' middles, its edges walked in half cells (a thin wall seen from above is a line).
func _fill(v: PackedFloat32Array, o: int, blocking: bool) -> void:
	var ax := v[o]
	var ay := v[o + 1]
	var az := v[o + 2]
	var bx := v[o + 3]
	var by := v[o + 4]
	var bz := v[o + 5]
	var cx := v[o + 6]
	var cy := v[o + 7]
	var cz := v[o + 8]
	var lo := minf(ay, minf(by, cy))
	var hi := maxf(ay, maxf(by, cy))
	var i0 := maxi(0, int(floor((minf(ax, minf(bx, cx)) - x0) / cell)))
	var i1 := mini(nx - 1, int(floor((maxf(ax, maxf(bx, cx)) - x0) / cell)))
	var j0 := maxi(0, int(floor((minf(az, minf(bz, cz)) - z0) / cell)))
	var j1 := mini(nz - 1, int(floor((maxf(az, maxf(bz, cz)) - z0) / cell)))
	if i0 > i1 or j0 > j1:
		return
	var d := (bz - cz) * (ax - cx) + (cx - bx) * (az - cz)
	if absf(d) > 1e-12:
		for j in range(j0, j1 + 1):
			var pz := z0 + (j + 0.5) * cell
			for i in range(i0, i1 + 1):
				var px := x0 + (i + 0.5) * cell
				var l1 := ((bz - cz) * (px - cx) + (cx - bx) * (pz - cz)) / d
				var l2 := ((cz - az) * (px - cx) + (ax - cx) * (pz - cz)) / d
				var l3 := 1.0 - l1 - l2
				if l1 < -1e-5 or l2 < -1e-5 or l3 < -1e-5:
					continue
				if not blocking:
					var y := l1 * ay + l2 * by + l3 * cy
					var k := j * nx + i
					if is_nan(height[k]) or y > height[k]:
						height[k] = y
				else:
					_block(i, j, lo, hi)
	if blocking:
		_edge(ax, az, bx, bz, lo, hi)
		_edge(bx, bz, cx, cz, lo, hi)
		_edge(cx, cz, ax, az, lo, hi)


func _edge(ax: float, az: float, bx: float, bz: float, lo: float, hi: float) -> void:
	var ln := sqrt((bx - ax) * (bx - ax) + (bz - az) * (bz - az))
	var steps := maxi(1, int(ceil(ln / (cell * 0.5))))
	for s in steps + 1:
		var t := float(s) / steps
		var i := int(floor((ax + (bx - ax) * t - x0) / cell))
		var j := int(floor((az + (bz - az) * t - z0) / cell))
		if i >= 0 and j >= 0 and i < nx and j < nz:
			_block(i, j, lo, hi)


func _block(i: int, j: int, lo: float, hi: float) -> void:
	var k := j * nx + i
	var f := height[k]
	if is_nan(f):
		return
	if hi > f + STEP * 0.5 and lo < f + HEAD:
		_blocked[k] = 1


## Each cell's distance to the nearest cell that cannot be walked on (two passes, steps of 1 and √2 cells)
func _clearances() -> void:
	for k in clearance.size():
		clearance[k] = 0.0 if is_nan(height[k]) or _blocked[k] != 0 else BIG
	for j in nz:
		for i in nx:
			var k := j * nx + i
			if clearance[k] == 0:
				continue
			if i == 0 or j == 0 or i == nx - 1 or j == nz - 1:
				clearance[k] = 0.0
				continue
			var c := clearance[k]
			c = minf(c, _near(k - 1, k) + 1)
			c = minf(c, _near(k - nx, k) + 1)
			c = minf(c, _near(k - nx - 1, k) + DIAG)
			c = minf(c, _near(k - nx + 1, k) + DIAG)
			clearance[k] = c
	for j in range(nz - 1, -1, -1):
		for i in range(nx - 1, -1, -1):
			var k := j * nx + i
			if clearance[k] == 0:
				continue
			var c := clearance[k]
			c = minf(c, _near(k + 1, k) + 1)
			c = minf(c, _near(k + nx, k) + 1)
			c = minf(c, _near(k + nx + 1, k) + DIAG)
			c = minf(c, _near(k + nx - 1, k) + DIAG)
			clearance[k] = c
	# in metres; a cell next to the wall is half a cell from it
	for k in clearance.size():
		if clearance[k] > 0:
			clearance[k] = (clearance[k] - 0.5) * cell


## a neighbour's distance, or 0 when a step too high lies between them (the edge of a ledge is a wall)
func _near(n: int, k: int) -> float:
	var hn := height[n]
	if is_nan(hn) or absf(hn - height[k]) > STEP:
		return 0.0
	return clearance[n]


# ---------------------------------------------------------------------------------------------- asking it

func cell_x(x: float) -> int:
	return int(floor((x - x0) / cell))


func cell_z(z: float) -> int:
	return int(floor((z - z0) / cell))


func inside(i: int, j: int) -> bool:
	return i >= 0 and j >= 0 and i < nx and j < nz


## A walker of radius r can stand there
func is_open(k: int, r: float) -> bool:
	return clearance[k] >= r and clearance[k] > 0


func mid_x(i: int) -> float:
	return x0 + (i + 0.5) * cell


func mid_z(j: int) -> float:
	return z0 + (j + 0.5) * cell


## The floor height under x,z: between the middles of the floor cells round it (NaN: no floor there)
func height_at(x: float, z: float) -> float:
	var fx := (x - x0) / cell - 0.5
	var fz := (z - z0) / cell - 0.5
	var i := int(floor(fx))
	var j := int(floor(fz))
	var u := fx - i
	var w := fz - j
	var near_h := NAN
	var ni := cell_x(x)
	var nj := cell_z(z)
	if inside(ni, nj):
		near_h = height[nj * nx + ni]
	var sum := 0.0
	var weights := 0.0
	for dj in 2:
		for di in 2:
			var a := i + di
			var b := j + dj
			if not inside(a, b):
				continue
			var h := height[b * nx + a]
			if is_nan(h) or not is_nan(near_h) and absf(h - near_h) > STEP:
				continue  # (not across a ledge)
			var wt := (1 - u if di == 0 else u) * (1 - w if dj == 0 else w)
			sum += h * wt
			weights += wt
	return sum / weights if weights > 1e-6 else near_h


## The cell a walker of radius r can stand on nearest to x,z (by distance across the ground), or -1
func nearest_open(x: float, z: float, r: float) -> int:
	var ci := cell_x(x)
	var cj := cell_z(z)
	if inside(ci, cj) and is_open(cj * nx + ci, r):
		return cj * nx + ci
	var best := -1
	var best_d := INF
	for k in clearance.size():
		if not is_open(k, r):
			continue
		var dx := mid_x(k % nx) - x
		var dz := mid_z(k / nx) - z
		var d := dx * dx + dz * dz
		if d < best_d:
			best_d = d
			best = k
	return best


## The point a walker of radius r can stand on nearest to x,z, or null when there is none
func nearest_point(x: float, z: float, r: float) -> Variant:
	var k := nearest_open(x, z, r)
	if k < 0:
		return null
	var ci := cell_x(x)
	var cj := cell_z(z)
	var px := x
	var pz := z
	if not (inside(ci, cj) and cj * nx + ci == k):
		px = mid_x(k % nx)
		pz = mid_z(k / nx)
	return Vector3(px, height_at(px, pz), pz)


## A path for a walker of radius r from one point to another, as the points it turns at (the first where it starts, the last
## where it ends). When the goal cannot be reached, the path ends at the reachable cell nearest to it and reached[0] is false.
## null: it does not stand on walkable ground and none is near.
func path(from: Vector3, to: Vector3, r: float, reached: Array = []) -> Variant:
	var s := nearest_open(from.x, from.z, r)
	var goal_point = nearest_point(to.x, to.z, r)
	if s < 0 or goal_point == null:
		return null
	var g := nearest_open(goal_point.x, goal_point.z, r)
	var n := nx * nz
	var cost := PackedFloat32Array()
	cost.resize(n)
	cost.fill(3.4028234663852886e38)
	var came := PackedInt32Array()
	came.resize(n)
	var done := PackedByteArray()
	done.resize(n)
	var heap := _Heap.new()
	cost[s] = 0
	came[s] = s
	var gi := g % nx
	var gj := g / nx
	heap.push(s, _h(s, gi, gj))
	var closest := s
	var closest_h := _h(s, gi, gj)
	var di := [1, -1, 0, 0, 1, 1, -1, -1]
	var dj := [0, 0, 1, -1, 1, -1, 1, -1]
	while heap.size > 0:
		var k := heap.pop()
		if done[k] != 0:
			continue
		done[k] = 1
		var hk := _h(k, gi, gj)
		if hk < closest_h:
			closest_h = hk
			closest = k
		if k == g:
			break
		var i := k % nx
		var j := k / nx
		for d in 8:
			var a: int = i + di[d]
			var b: int = j + dj[d]
			if not inside(a, b):
				continue
			var m := b * nx + a
			if done[m] != 0 or not is_open(m, r) or absf(height[m] - height[k]) > STEP:
				continue
			if d >= 4 and (not is_open(j * nx + a, r) or not is_open(b * nx + i, r)):
				continue  # (no corner cut)
			var c := _f32(cost[k] + (DIAG if d >= 4 else 1.0))
			if c < cost[m]:
				cost[m] = c
				came[m] = k
				heap.push(m, _f32(c + _h(m, gi, gj)))
	var ok := done[g] != 0
	if reached.size() > 0:
		reached[0] = ok and absf(goal_point.x - to.x) < cell and absf(goal_point.z - to.z) < cell
	var end := g if ok else closest
	var cells := []
	var k := end
	while true:
		cells.append(k)
		if k == s:
			break
		k = came[k]
	cells.reverse()
	# the points: where it stands now, the cells, the goal itself (or the last cell's middle)
	var pts := []
	pts.append(nearest_point(from.x, from.z, r))
	for c in cells:
		pts.append(Vector3(mid_x(c % nx), height[c], mid_z(c / nx)))
	if ok:
		pts.append(goal_point)
	return _pull(pts, r)


func _h(k: int, gi: int, gj: int) -> float:
	var dx := absi(k % nx - gi)
	var dz := absi(k / nx - gj)
	return _f32(maxi(dx, dz) + DIAG1 * mini(dx, dz))


## The path pulled straight: from each point on, to the furthest later one in sight
func _pull(pts: Array, r: float) -> Array:
	var out := [pts[0]]
	var at := 0
	while at < pts.size() - 1:
		var nxt := at + 1
		for k in range(pts.size() - 1, at + 1, -1):
			if clear(pts[at], pts[k], r):
				nxt = k
				break
		out.append(pts[nxt])
		at = nxt
	# drop points on top of each other
	for i in range(out.size() - 1, 0, -1):
		var a: Vector3 = out[i]
		var b: Vector3 = out[i - 1]
		if absf(a.x - b.x) < 1e-4 and absf(a.z - b.z) < 1e-4 and out.size() > 2:
			out.remove_at(i)
	for i in out.size():
		var p: Vector3 = out[i]
		var y := height_at(p.x, p.z)
		if not is_nan(y):
			out[i] = Vector3(p.x, y, p.z)
	return out


## A walker of radius r can go straight from a to b (every half cell on the way open, no step too high)
func clear(a: Vector3, b: Vector3, r: float) -> bool:
	var ln := sqrt((b.x - a.x) * (b.x - a.x) + (b.z - a.z) * (b.z - a.z))
	var steps := maxi(1, int(ceil(ln / (cell * 0.5))))
	var last := -1
	for s in steps + 1:
		var t := float(s) / steps
		var i := cell_x(a.x + (b.x - a.x) * t)
		var j := cell_z(a.z + (b.z - a.z) * t)
		if not inside(i, j):
			return false
		var k := j * nx + i
		if k == last:
			continue
		if not is_open(k, r):
			return false
		if last >= 0 and absf(height[k] - height[last]) > STEP:
			return false
		# a diagonal step between cells: both cells beside it must be open too (no corner cut)
		if last >= 0 and k != last + 1 and k != last - 1 and k != last + nx and k != last - nx:
			var li := last % nx
			var lj := last / nx
			if not is_open(lj * nx + i, r) or not is_open(j * nx + li, r):
				return false
		last = k
	return true


## A binary heap of cells by their priority (NavGrid3D.Heap: the same order of ties)
class _Heap:
	var cells := PackedInt32Array()
	var pri := PackedFloat32Array()
	var size := 0

	func push(c: int, p: float) -> void:
		if size == cells.size():
			cells.resize(maxi(256, size * 2))
			pri.resize(maxi(256, size * 2))
		var i := size
		size += 1
		while i > 0:
			var up := (i - 1) / 2
			if pri[up] <= p:
				break
			cells[i] = cells[up]
			pri[i] = pri[up]
			i = up
		cells[i] = c
		pri[i] = p

	func pop() -> int:
		var top := cells[0]
		size -= 1
		var c := cells[size]
		var p := pri[size]
		var i := 0
		while true:
			var l := 2 * i + 1
			if l >= size:
				break
			var m := l + 1 if l + 1 < size and pri[l + 1] < pri[l] else l
			if pri[m] >= p:
				break
			cells[i] = cells[m]
			pri[i] = pri[m]
			i = m
		cells[i] = c
		pri[i] = p
		return top
