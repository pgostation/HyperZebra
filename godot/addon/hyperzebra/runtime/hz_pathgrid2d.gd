class_name HZPathGrid2D
extends RefCounted
## Finding a way over a grid of cells (PATHFINDING-2D-SPEC-ja.md §4, §7), as HyperZebra's PathGrid2D: the same arithmetic in
## the same order, so the same grid and the same start give the same way (not AStarGrid2D, which chooses others among ways as
## long). Each cell costs something to walk on (1: as usual, 3: as far as three, 0: closed); a cell may have a top edge that
## stops what comes down onto it (a platform tile, as tileCollide). A box walks so that all the cells under it are open: for a
## box of n x m cells the grid is seen as a Room, its places the cell at the box's top left.
##
## A way is looked for by A* (way), or, when many want to go to one place, down a map of how far every place is from it
## (Distances); for walkWays free it is then pulled straight as far as the box itself slides past every closed cell. When the
## goal cannot be reached it goes to the place nearest to it.
##
## Places and sizes here are from the grid's top left corner, in the units of its cells' sizes; HZWalk2D adds the corner.
## Points are two numbers of a PackedFloat64Array (a Vector2 has 32-bit ones). The loops are written out where they are hot:
## a call for each of a place's eight neighbours would take most of the time.

## A grid with more cells than this is not made (2048 x 2048)
const MAX_CELLS := 1 << 22
## How far into a closed cell a box may reach and still not touch it
const SKIN := 0.01
## This many ways to one place: a map of the distances to it, not a search for each
const MANY := 10
## Right, down, left, up, then the four between them
const DI := [1, 0, -1, 0, 1, -1, -1, 1]
const DJ := [0, 1, 0, -1, 1, 1, -1, -1]

var cols := 0
var rows := 0
## a cell's width and height; what a step across, down and between costs (times the cell's cost), and a turn
var cw := 1.0
var ch := 1.0
var across := 1.0
var down := 1.0
var between := 1.0
var turn := 0.0
## what each cell costs, 0: closed
var cost := PackedFloat32Array()
## cells whose top edge stops what comes down onto it (1), or empty: none
var edge := PackedByteArray()
## the least a step costs here (1, less with a cell cheaper than 1)
var least := 1.0
var _rooms := {}

## Places looked at by the searches and the maps so far (the game's steps share out their work by it)
static var looked := 0


static func make(columns: int, lines: int, cell_w: float, cell_h: float, costs: PackedFloat32Array, edges: PackedByteArray,
		slant: float = -1.0, turns_cost: float = -1.0) -> HZPathGrid2D:
	var g := HZPathGrid2D.new()
	g.cols = columns
	g.rows = lines
	g.cw = cell_w
	g.ch = cell_h
	g.across = cell_w
	g.down = cell_h
	g.between = slant if slant >= 0 else sqrt(cell_w * cell_w + cell_h * cell_h)
	g.turn = turns_cost if turns_cost >= 0 else 1e-6 * minf(cell_w, cell_h)
	g.cost = costs
	g.edge = edges
	var low := 1.0
	for c in costs:
		if c > 0 and c < low:
			low = c
	g.least = low
	return g


static func _round(v: float) -> int:
	return int(floorf(v + 0.5))


static func _clamped(v: int, most: int) -> int:
	return maxi(0, mini(maxi(0, most), v))


# ---------------------------------------------------------------------------------------------- boxes

## The grid for a box of n x m cells: a place is the cell at its top left, k = row * cols + column
class Room extends RefCounted:
	var n := 1
	var m := 1
	## the dearest cell under the box at each place, 0: a closed one there, or the box would leave the grid
	var open := PackedFloat32Array()
	## places the box cannot go down from (a platform's top edge is under it), or empty
	var held := PackedByteArray()
	## which places hang together (from 1; 0: closed), made when first asked for
	var regions := PackedInt32Array()
	var nearest := {}
	var maps := {}
	var cols := 0
	var cw := 1.0
	var ch := 1.0

	## The centre of the box at a place
	func x(k: int) -> float:
		return (k % cols + n / 2.0) * cw

	func y(k: int) -> float:
		@warning_ignore("integer_division")
		return (k / cols + m / 2.0) * ch


## How many cells a box of a size takes
static func cells(size: float, cell: float) -> int:
	return maxi(1, int(ceilf((size - 2 * SKIN) / cell)))


## The grid for a box w x h big
func room(w: float, h: float) -> Room:
	var n := cells(w, cw)
	var m := cells(h, ch)
	var key := n * 65536 + m
	var r: Room = _rooms.get(key)
	if r != null:
		return r
	r = Room.new()
	r.n = n
	r.m = m
	r.cols = cols
	r.cw = cw
	r.ch = ch
	r.open = cost if n == 1 and m == 1 else _dearest(n, m)
	if not edge.is_empty():
		r.held.resize(cols * rows)
		for j in rows - m:
			for i in cols - n + 1:
				for a in n:
					if edge[(j + m) * cols + i + a] != 0:
						r.held[j * cols + i] = 1
						break
	_rooms[key] = r
	return r


func _dearest(n: int, m: int) -> PackedFloat32Array:
	var line := PackedFloat32Array()
	line.resize(cost.size())
	var out := PackedFloat32Array()
	out.resize(cost.size())
	var from := cost
	var wide := cols
	for j in rows:
		for i in wide - n + 1:
			var c := 0.0
			for a in n:
				var v := from[j * wide + i + a]
				if v == 0:
					c = 0.0
					break
				if v > c:
					c = v
			line[j * wide + i] = c
	for j in rows - m + 1:
		for i in wide - n + 1:
			var c := 0.0
			for b in m:
				var v := line[(j + b) * wide + i]
				if v == 0:
					c = 0.0
					break
				if v > c:
					c = v
			out[j * wide + i] = c
	return out


## Whether the box may step from place k (i, j) the way d: the place is open, no corner is cut, no platform is in the way
func _step(r: Room, k: int, i: int, j: int, d: int) -> bool:
	var a: int = i + DI[d]
	var b: int = j + DJ[d]
	if a < 0 or b < 0 or a >= cols or b >= rows or r.open[b * cols + a] == 0:
		return false
	if d >= 4 and (r.open[j * cols + a] == 0 or r.open[b * cols + i] == 0):
		return false
	return r.held.is_empty() or DJ[d] <= 0 or r.held[k] == 0 and (d < 4 or r.held[j * cols + a] == 0)


func _length(d: int) -> float:
	return between if d >= 4 else (across if (d & 1) == 0 else down)


## The places that hang together, one-way edges or not (a step between two needs both sides open, so the four sides do)
func region(room_of: Room, k: int) -> int:
	if room_of.regions.is_empty():
		var open := room_of.open
		var r := PackedInt32Array()
		r.resize(cols * rows)
		var queue := PackedInt32Array()
		queue.resize(1024)
		var wide := cols
		var total := r.size()
		var next := 0
		for s in total:
			if open[s] == 0 or r[s] != 0:
				continue
			next += 1
			r[s] = next
			var size := 1
			queue[0] = s
			while size > 0:
				size -= 1
				var c := queue[size]
				var i := c % wide
				if size + 4 > queue.size():
					queue.resize(queue.size() * 2)
				if i + 1 < wide and open[c + 1] != 0 and r[c + 1] == 0:
					r[c + 1] = next
					queue[size] = c + 1
					size += 1
				if i > 0 and open[c - 1] != 0 and r[c - 1] == 0:
					r[c - 1] = next
					queue[size] = c - 1
					size += 1
				if c + wide < total and open[c + wide] != 0 and r[c + wide] == 0:
					r[c + wide] = next
					queue[size] = c + wide
					size += 1
				if c >= wide and open[c - wide] != 0 and r[c - wide] == 0:
					r[c - wide] = next
					queue[size] = c - wide
					size += 1
		room_of.regions = r
	return room_of.regions[k]


## The open place whose centre is nearest to a point, of one region (0: of any); -1: none. Looked for in rings round it
func nearest(r: Room, x: float, y: float, of: int) -> int:
	var n := r.n
	var m := r.m
	var ci := _clamped(_round(x / cw - n / 2.0), cols - n)
	var cj := _clamped(_round(y / ch - m / 2.0), rows - m)
	if cols < n or rows < m:
		return -1
	var key := [x, y, of]
	if of != 0: # (many that chase one who cannot be reached ask the same)
		var was = r.nearest.get(key)
		if was != null:
			return was
	var best := -1
	var best_d := INF
	var off := maxf(absf(x - (ci + n / 2.0) * cw), absf(y - (cj + m / 2.0) * ch))
	for q in cols + rows:
		# (the nearest a centre in this ring can be)
		var near := q * minf(cw, ch) - off
		if best >= 0 and near > 0 and near * near > best_d:
			break
		if ci - q < 0 and cj - q < 0 and ci + q > cols and cj + q > rows:
			break
		for j in range(maxi(0, cj - q), mini(rows - m, cj + q) + 1):
			var whole := j == cj - q or j == cj + q
			for i in range(ci - q, ci + q + 1, 1 if whole or q == 0 else 2 * q):
				if i < 0 or i > cols - n:
					continue
				var k := j * cols + i
				looked += 1
				if r.open[k] == 0 or of != 0 and region(r, k) != of:
					continue
				var dx := r.x(k) - x
				var dy := r.y(k) - y
				var d := dx * dx + dy * dy
				if d < best_d:
					best_d = d
					best = k
	if of != 0:
		if r.nearest.size() > 4000:
			r.nearest.clear()
		r.nearest[key] = best
	return best


## The map of the distances to a place; the last few are kept (one chased moves on)
func _map(r: Room, goal: int, ways: int) -> Distances:
	var key := goal * 2 + (1 if ways == 4 else 0)
	var d: Distances = r.maps.get(key)
	if d == null:
		if r.maps.size() >= 4:
			r.maps.erase(r.maps.keys()[0])
		d = Distances.new()
		d.begin(cols * rows, goal, 4 if ways == 4 else 8)
		r.maps[key] = d
	return d


# ---------------------------------------------------------------------------------------------- a box sliding straight (§4.3)

## What it costs a box (half its size: hw, hh) to slide straight from a to b: the length times the dearest cell it touches;
## INF when it touches a closed one, leaves the grid or comes down onto a platform's edge
func slide(ax: float, ay: float, bx: float, by: float, hw: float, hh: float) -> float:
	var dx := bx - ax
	var dy := by - ay
	var dear := 0.0
	hw = maxf(0, hw - SKIN)
	hh = maxf(0, hh - SKIN)
	var edges := not edge.is_empty() and dy > 0
	for c in range(int(floorf((minf(ax, bx) - hw) / cw)), int(floorf((maxf(ax, bx) + hw) / cw)) + 1):
		# the part of the way (0 to 1) the box is over this column
		var t0 := 0.0
		var t1 := 1.0
		var l := c * cw - hw
		var r := (c + 1) * cw + hw
		if absf(dx) < 1e-9:
			if ax <= l or ax >= r:
				continue
		else:
			var u := (l - ax) / dx
			var v := (r - ax) / dx
			if u > v:
				var s := u
				u = v
				v = s
			t0 = maxf(0, u)
			t1 = minf(1, v)
			if t0 >= t1:
				continue
		if c < 0 or c >= cols:
			return INF
		var y0 := ay + dy * t0
		var y1 := ay + dy * t1
		for j in range(int(floorf((minf(y0, y1) - hh) / ch)), int(floorf((maxf(y0, y1) + hh) / ch)) + 1):
			if j < 0 or j >= rows:
				return INF
			var k := cost[j * cols + c]
			if k == 0:
				return INF
			if k > dear:
				dear = k
			if edges and edge[j * cols + c] != 0 and j * ch >= y0 + hh - SKIN and j * ch < y1 + hh:
				return INF
	return sqrt(dx * dx + dy * dy) * dear


func _stands(x: float, y: float, hw: float, hh: float) -> bool:
	return slide(x, y, x, y, hw, hh) != INF


# ---------------------------------------------------------------------------------------------- a way

## A way from where a box is: the centres it goes through (xs, ys; the first: where it is) and the place each is the centre of
## (-1: none); whether it ends at the goal. cost: its length times what it walks on
class Way extends RefCounted:
	var xs := PackedFloat64Array()
	var ys := PackedFloat64Array()
	var places := PackedInt32Array()
	var reached := false
	var cost := 0.0

	func add(x: float, y: float, place: int) -> void:
		var last := xs.size() - 1
		if last >= 0 and absf(xs[last] - x) < 1e-9 and absf(ys[last] - y) < 1e-9:
			if place >= 0:
				places[last] = place
			return
		xs.append(x)
		ys.append(y)
		places.append(place)

	## The way cut after a point
	func cut(size: int) -> void:
		xs.resize(size)
		ys.resize(size)
		places.resize(size)


## The way of a box w x h big from its centre sx, sy to gx, gy: ways 0 any way, as straight as it can (free); 8 or 4 from the
## centre of a cell to the centre of the next. many: how many are on their way there (MANY: one map for all of them). Always
## one, if only to where it stands.
func way(w: float, h: float, sx: float, sy: float, gx: float, gy: float, ways: int, many: int) -> Way:
	var r := room(w, h)
	var hw := w / 2
	var hh := h / 2
	var out := Way.new()
	out.add(sx, sy, -1)
	# where it starts: the places round it that it slides to without touching anything; inside a wall or off the grid: the
	# nearest open one, straight
	var from := PackedInt32Array()
	var first := PackedFloat64Array()
	for k in _around(r, sx, sy):
		var c := _corner(sx, sy, r.x(k), r.y(k), hw, hh, null) if ways == 4 else slide(sx, sy, r.x(k), r.y(k), hw, hh)
		if c != INF:
			from.append(k)
			first.append(c)
	if from.is_empty():
		var k := nearest(r, sx, sy, 0)
		if k < 0:
			return out # (nowhere to stand: it stays)
		from.append(k)
		first.append(0.0)
	# where it goes: exactly there when it can stand there; the point at a wall: beside it; a closed place: the nearest to it
	var goal := -1
	var exact := _stands(gx, gy, hw, hh)
	if exact:
		for k in _around(r, gx, gy):
			if slide(r.x(k), r.y(k), gx, gy, hw, hh) != INF:
				goal = k
				break
		if goal < 0:
			exact = false
		elif ways == 0: # (straight there over the cheapest there is: no way can be better)
			var c := slide(sx, sy, gx, gy, hw, hh)
			var dx := gx - sx
			var dy := gy - sy
			if c <= sqrt(dx * dx + dy * dy) * least + 1e-9:
				out.add(gx, gy, -1)
				out.reached = true
				out.cost = c
				return out
	if not exact:
		var i := _round(gx / cw - r.n / 2.0)
		var j := _round(gy / ch - r.m / 2.0)
		if i >= 0 and j >= 0 and i <= cols - r.n and j <= rows - r.m and r.open[j * cols + i] != 0:
			goal = j * cols + i
	out.reached = goal >= 0
	if goal < 0 or region(r, goal) != region(r, from[0]):
		out.reached = false
		goal = nearest(r, gx, gy, region(r, from[0]))
	var line := _go(r, from, first, goal, ways, many)
	if line.is_empty(): # (one way only: the nearest place the search came to)
		out.reached = false
		goal = _nearest_done(r, gx, gy, ways)
		line = _trail(goal, ways)
	# from the first place to the last
	var start := line[0]
	if ways == 4:
		_corner(sx, sy, r.x(start), r.y(start), hw, hh, out)
	for k in line:
		out.add(r.x(k), r.y(k), k)
	if ways != 0:
		var c := 0.0
		for q in range(1, line.size()):
			c += _step_length(line[q - 1], line[q]) * r.open[line[q]]
		out.cost = c
		return out
	var end := PackedFloat64Array([gx, gy]) if exact and out.reached else _beside(r, goal, gx, gy, hw, hh)
	out.add(end[0], end[1], -1)
	_pull(out, r, hw, hh)
	return out


@warning_ignore("integer_division")
func _step_length(a: int, b: int) -> float:
	return across if a / cols == b / cols else (down if a % cols == b % cols else between)


## The open places whose centres are less than a cell from a point across and down, the nearest first
func _around(r: Room, x: float, y: float) -> PackedInt32Array:
	var u := x / cw - r.n / 2.0
	var v := y / ch - r.m / 2.0
	var i0 := int(floorf(u + 1e-9))
	var j0 := int(floorf(v + 1e-9))
	var k := PackedInt32Array()
	var far := PackedFloat64Array()
	for b in 2:
		for a in 2:
			var i := i0 + a
			var j := j0 + b
			if a == 1 and u - i0 < 1e-9 or b == 1 and v - j0 < 1e-9:
				continue # (on the centre line: only that one)
			if i < 0 or j < 0 or i > cols - r.n or j > rows - r.m or r.open[j * cols + i] == 0:
				continue
			var dx := (u - i) * cw
			var dy := (v - j) * ch
			var d := dx * dx + dy * dy
			var at := k.size()
			while at > 0 and far[at - 1] > d:
				at -= 1
			far.insert(at, d)
			k.insert(at, j * cols + i)
	return k


## Across and down to a place (walkWays 4 from off the centres): what it costs; the corner goes into out
func _corner(sx: float, sy: float, x: float, y: float, hw: float, hh: float, out: Way) -> float:
	var a := slide(sx, sy, x, sy, hw, hh)
	var b := INF if a == INF else slide(x, sy, x, y, hw, hh)
	if b != INF:
		if out != null:
			out.add(x, sy, -1)
		return a + b
	a = slide(sx, sy, sx, y, hw, hh)
	b = INF if a == INF else slide(sx, y, x, y, hw, hh)
	if b == INF:
		return INF
	if out != null:
		out.add(sx, y, -1)
	return a + b


## Where in an open place a box stands nearest to a point
func _beside(r: Room, k: int, gx: float, gy: float, hw: float, hh: float) -> PackedFloat64Array:
	var kx := r.x(k)
	var ky := r.y(k)
	var room_x := maxf(0, r.n * cw / 2 - hw)
	var room_y := maxf(0, r.m * ch / 2 - hh)
	var x := maxf(kx - room_x, minf(kx + room_x, gx))
	var y := maxf(ky - room_y, minf(ky + room_y, gy))
	# (along a wall the point itself one way)
	if absf(gy - ky) < ch and slide(kx, ky, x, gy, hw, hh) != INF:
		return PackedFloat64Array([x, gy])
	if absf(gx - kx) < cw and slide(kx, ky, gx, y, hw, hh) != INF:
		return PackedFloat64Array([gx, y])
	return PackedFloat64Array([x, y])


## Pulls a way straight: from each point on to the last one in a row the box slides to and that is no dearer that way
func _pull(w: Way, r: Room, hw: float, hh: float) -> void:
	var px := w.xs
	var py := w.ys
	var places := w.places
	var n := px.size()
	var along := PackedFloat64Array()
	along.resize(n)
	for q in range(1, n):
		var a := places[q - 1]
		var b := places[q]
		var c := _step_length(a, b) * r.open[b] if a >= 0 and b >= 0 else slide(px[q - 1], py[q - 1], px[q], py[q], hw, hh)
		if c == INF:
			c = sqrt((px[q - 1] - px[q]) * (px[q - 1] - px[q]) + (py[q - 1] - py[q]) * (py[q - 1] - py[q]))
		along[q] = along[q - 1] + c
	w.xs = PackedFloat64Array([px[0]])
	w.ys = PackedFloat64Array([py[0]])
	w.places = PackedInt32Array([-1])
	w.cost = 0.0
	var at := 0
	while at < n - 1:
		var next := at + 1
		var c := along[next] - along[at]
		while next + 1 < n:
			var s := slide(px[at], py[at], px[next + 1], py[next + 1], hw, hh)
			if s == INF or s > along[next + 1] - along[at] + 1e-9:
				break
			next += 1
			c = s
		var last := w.xs.size() - 1
		if last > 0 and _onward(w.xs[last - 1], w.ys[last - 1], w.xs[last], w.ys[last], px[next], py[next]): # (into mud and out, straight on)
			w.xs[last] = px[next]
			w.ys[last] = py[next]
		else:
			w.xs.append(px[next])
			w.ys.append(py[next])
			w.places.append(-1)
		w.cost += c
		at = next


## Whether the way goes straight on at b
static func _onward(ax: float, ay: float, bx: float, by: float, cx: float, cy: float) -> bool:
	var ux := bx - ax
	var uy := by - ay
	var vx := cx - bx
	var vy := cy - by
	return absf(ux * vy - uy * vx) < 1e-9 and ux * vx + uy * vy > 0


# ---------------------------------------------------------------------------------------------- searching

## What a search keeps for each place (or each place and the way it was come to), used again by the next
static var _best := PackedFloat64Array()
static var _came := PackedInt32Array()
static var _seen := PackedInt32Array()
static var _done := PackedByteArray()
static var _search := 0
static var _item := PackedInt32Array()
static var _pri := PackedFloat64Array()
## the way the four-way search came to its goal
static var _came4 := -1


static func _begin(size: int) -> void:
	if _seen.size() < size:
		_best = PackedFloat64Array()
		_best.resize(size)
		_came = PackedInt32Array()
		_came.resize(size)
		_seen = PackedInt32Array()
		_seen.resize(size)
		_done = PackedByteArray()
		_done.resize(size)
		_search = 0
	_search += 1
	if _item.is_empty():
		_item.resize(256)
		_pri.resize(256)


## The queue: the least first; equals in the order this makes of them, the same every time. An item put in at size (the
## arrays have room for it), the first taken out (what is left: size - 1)
static func _push(item: PackedInt32Array, pri: PackedFloat64Array, size: int, c: int, p: float) -> void:
	var i := size
	while i > 0:
		var up := (i - 1) >> 1
		if pri[up] <= p:
			break
		item[i] = item[up]
		pri[i] = pri[up]
		i = up
	item[i] = c
	pri[i] = p


static func _pop(item: PackedInt32Array, pri: PackedFloat64Array, size: int) -> int:
	var top := item[0]
	size -= 1
	var c := item[size]
	var p := pri[size]
	var i := 0
	while true:
		var l := 2 * i + 1
		if l >= size:
			break
		if l + 1 < size and pri[l + 1] < pri[l]:
			l += 1
		var q := pri[l]
		if q >= p:
			break
		item[i] = item[l]
		pri[i] = q
		i = l
	item[i] = c
	pri[i] = p
	return top


## The places from one of the starts to the goal, or empty: it cannot be reached (what the search came to is still there)
func _go(r: Room, from: PackedInt32Array, first: PackedFloat64Array, goal: int, ways: int, many: int) -> PackedInt32Array:
	if many >= MANY:
		var map := _map(r, goal, ways)
		var s := -1
		var c := INF
		for q in from.size():
			if map.to(self, r, from[q]) and first[q] + map.far[from[q]] < c:
				c = first[q] + map.far[from[q]]
				s = from[q]
		if s >= 0:
			return map.down(self, r, s)
	return _turns(r, from, first, goal) if ways == 4 else _find(r, from, first, goal, turn if ways == 8 else 0.0)


## A*: eight ways. A turn costs next to nothing, but of two ways as long the one with fewer is taken (nearly always)
@warning_ignore("integer_division")
func _find(r: Room, from: PackedInt32Array, first: PackedFloat64Array, goal: int, turning: float) -> PackedInt32Array:
	var wide := cols
	var high := rows
	var gi := goal % wide
	var gj := goal / wide
	_begin(wide * high)
	var best := _best
	var came := _came
	var seen := _seen
	var done := _done
	var search := _search
	var item := _item
	var pri := _pri
	var room_for := item.size()
	var open := r.open
	var held := r.held
	var holds := not held.is_empty()
	var ea := across
	var ed := down
	var eb := between
	var low := least
	var di := PackedInt32Array(DI)
	var dj := PackedInt32Array(DJ)
	var length := PackedFloat64Array([ea, ed, ea, ed, eb, eb, eb, eb])
	var size := 0
	var count := 0
	for q in from.size():
		var s := from[q]
		if seen[s] == search and first[q] >= best[s]:
			continue
		seen[s] = search
		done[s] = 0
		best[s] = first[q]
		came[s] = -1
		var dx := absi(s % wide - gi)
		var dy := absi(s / wide - gj)
		var both := mini(dx, dy)
		_push(item, pri, size, s, first[q] + (both * eb + (dx - both) * ea + (dy - both) * ed) * low)
		size += 1
	while size > 0:
		var k := _pop(item, pri, size)
		size -= 1
		if done[k] != 0:
			continue
		done[k] = 1
		count += 1
		if k == goal:
			looked += count
			return _trail(goal, 8)
		var i := k % wide
		var j := k / wide
		var was := came[k]
		var so_far := best[k]
		if size + 8 > room_for:
			room_for *= 2
			item.resize(room_for)
			pri.resize(room_for)
		for d in 8:
			var a := i + di[d]
			var b := j + dj[d]
			if a < 0 or b < 0 or a >= wide or b >= high:
				continue
			var to := b * wide + a
			var price := open[to]
			if price == 0:
				continue
			if d >= 4 and (open[j * wide + a] == 0 or open[b * wide + i] == 0):
				continue
			if holds and b > j and (held[k] != 0 or d >= 4 and held[j * wide + a] != 0):
				continue
			var c := so_far + length[d] * price
			if turning > 0 and was >= 0 and k - was != to - k:
				c += turning
			if seen[to] == search:
				if done[to] != 0 or c >= best[to]:
					continue
			else:
				seen[to] = search
				done[to] = 0
			best[to] = c
			came[to] = k
			var dx := absi(a - gi)
			var dy := absi(b - gj)
			var both := mini(dx, dy)
			_push(item, pri, size, to, c + (both * eb + (dx - both) * ea + (dy - both) * ed) * low)
			size += 1
	looked += count
	return PackedInt32Array()


## A*: four ways, of the ways as long the one with the fewest turns - each place once for each way it is come to
@warning_ignore("integer_division")
func _turns(r: Room, from: PackedInt32Array, first: PackedFloat64Array, goal: int) -> PackedInt32Array:
	var wide := cols
	var high := rows
	var gi := goal % wide
	var gj := goal / wide
	_begin(wide * high * 4)
	var best := _best
	var came := _came
	var seen := _seen
	var done := _done
	var search := _search
	var item := _item
	var pri := _pri
	var room_for := item.size()
	var open := r.open
	var held := r.held
	var holds := not held.is_empty()
	var length := PackedFloat64Array([across, down, across, down])
	var di := PackedInt32Array(DI)
	var dj := PackedInt32Array(DJ)
	var turning := turn
	var size := 0
	var count := 0
	for q in from.size():
		for d in 4:
			var s := from[q] * 4 + d
			if seen[s] == search and first[q] >= best[s]:
				continue
			seen[s] = search
			done[s] = 0
			best[s] = first[q]
			came[s] = -1
			_push(item, pri, size, s, first[q] + _estimate4(from[q] % wide, from[q] / wide, d, gi, gj))
			size += 1
	while size > 0:
		var s := _pop(item, pri, size)
		size -= 1
		if done[s] != 0:
			continue
		done[s] = 1
		count += 1
		var k := s >> 2
		if k == goal:
			_came4 = s
			looked += count
			return _trail(goal, 4)
		var i := k % wide
		var j := k / wide
		var so_far := best[s]
		if size + 4 > room_for:
			room_for *= 2
			item.resize(room_for)
			pri.resize(room_for)
		for d in 4:
			var a := i + di[d]
			var b := j + dj[d]
			if a < 0 or b < 0 or a >= wide or b >= high:
				continue
			var to := b * wide + a
			var price := open[to]
			if price == 0 or holds and b > j and held[k] != 0:
				continue
			var c := so_far + length[d] * price + (0.0 if d == (s & 3) else turning)
			var t := to * 4 + d
			if seen[t] == search:
				if done[t] != 0 or c >= best[t]:
					continue
			else:
				seen[t] = search
				done[t] = 0
			best[t] = c
			came[t] = s
			_push(item, pri, size, t, c + _estimate4(a, b, d, gi, gj))
			size += 1
	looked += count
	return PackedInt32Array()


func _estimate4(i: int, j: int, d: int, gi: int, gj: int) -> float:
	var dx := gi - i
	var dy := gj - j
	# (the turns it needs at least: so an open floor is not searched all over for ways as long)
	var turned := 1
	if dx == 0 and dy == 0:
		turned = 0
	elif DI[d] * dx > 0 or DJ[d] * dy > 0:
		turned = 1 if dx != 0 and dy != 0 else 0
	elif DI[d] * dx < 0 or DJ[d] * dy < 0:
		turned = 2
	return (absi(dx) * across + absi(dy) * down) * least + turned * turn


## The places the last search came through to one
static func _trail(end: int, ways: int) -> PackedInt32Array:
	var s := end
	if ways == 4:
		s = _came4
		if s < 0 or s >> 2 != end or _seen[s] != _search or _done[s] == 0:
			s = -1
			for d in 4:
				var t := end * 4 + d
				if _seen[t] == _search and _done[t] != 0 and (s < 0 or _best[t] < _best[s]):
					s = t
	var out := PackedInt32Array()
	while s >= 0:
		out.append(s >> 2 if ways == 4 else s)
		s = _came[s]
	out.reverse()
	return out


## Of the places the last search came to, the one nearest to a point
@warning_ignore("integer_division")
func _nearest_done(r: Room, x: float, y: float, ways: int) -> int:
	var out := -1
	var per := 4 if ways == 4 else 1
	var best_d := INF
	for s in cols * rows * per:
		if _seen[s] != _search or _done[s] == 0:
			continue
		var k := s / per
		var dx := r.x(k) - x
		var dy := r.y(k) - y
		var d := dx * dx + dy * dy
		if d < best_d:
			best_d = d
			out = k
	return out


## How far every place is from one, spread from it only as far as it was asked for (§7.3)
class Distances extends RefCounted:
	var dirs := 8
	var far := PackedFloat64Array()
	var known := PackedByteArray()
	var item := PackedInt32Array()
	var pri := PackedFloat64Array()
	var size := 0

	func begin(places: int, goal: int, ways: int) -> void:
		dirs = ways
		far.resize(places)
		far.fill(INF)
		known.resize(places)
		item.resize(256)
		pri.resize(256)
		far[goal] = 0.0
		HZPathGrid2D._push(item, pri, 0, goal, 0.0)
		size = 1

	## Whether one can come from a place; its distance is known then
	@warning_ignore("integer_division")
	func to(g: HZPathGrid2D, r: Room, place: int) -> bool:
		var wide := g.cols
		var high := g.rows
		var open := r.open
		var held := r.held
		var holds := not held.is_empty()
		var count := 0
		while known[place] == 0 and size > 0:
			var k := HZPathGrid2D._pop(item, pri, size)
			size -= 1
			if known[k] != 0:
				continue
			known[k] = 1
			count += 1
			var i := k % wide
			var j := k / wide
			var price := open[k]
			if size + 8 > item.size():
				item.resize(item.size() * 2)
				pri.resize(pri.size() * 2)
			for d in dirs:
				var a: int = i + HZPathGrid2D.DI[d]
				var b: int = j + HZPathGrid2D.DJ[d]
				if a < 0 or b < 0 or a >= wide or b >= high:
					continue
				var from := b * wide + a
				if known[from] != 0 or open[from] == 0 or price == 0:
					continue
				# (the step back from there to k: no corner cut, no platform under it on the way down)
				if d >= 4 and (open[b * wide + i] == 0 or open[j * wide + a] == 0):
					continue
				if holds and j > b and (held[from] != 0 or d >= 4 and held[b * wide + i] != 0):
					continue
				var c := far[k] + g._length(d) * price
				if c < far[from]:
					far[from] = c
					HZPathGrid2D._push(item, pri, size, from, c)
					size += 1
		HZPathGrid2D.looked += count
		return known[place] != 0

	## The places from one down to the goal, straight on where that is as short
	@warning_ignore("integer_division")
	func down(g: HZPathGrid2D, r: Room, place: int) -> PackedInt32Array:
		var out := PackedInt32Array([place])
		var wide := g.cols
		var k := place
		var last := -1
		while far[k] > 0:
			var i := k % wide
			var j := k / wide
			var take := -1
			var least := INF
			for q in range(-1, dirs):
				var d := last if q < 0 else q
				if d < 0 or q == last and q >= 0 or not g._step(r, k, i, j, d):
					continue
				var to_place: int = k + HZPathGrid2D.DJ[d] * wide + HZPathGrid2D.DI[d]
				if known[to_place] == 0:
					continue
				var c := far[to_place] + g._length(d) * r.open[to_place]
				if c < least - 1e-7 or take < 0:
					least = c
					take = d
			if take < 0:
				break
			k += HZPathGrid2D.DJ[take] * wide + HZPathGrid2D.DI[take]
			last = take
			out.append(k)
		return out


# ---------------------------------------------------------------------------------------------- a point to stand on (walkPoint2D)

## Where a box w x h big stands nearest to a point, or empty: nowhere
func stand(w: float, h: float, x: float, y: float) -> PackedFloat64Array:
	if _stands(x, y, w / 2, h / 2):
		return PackedFloat64Array([x, y])
	var r := room(w, h)
	var k := nearest(r, x, y, 0)
	return PackedFloat64Array() if k < 0 else _beside(r, k, x, y, w / 2, h / 2)


# ---------------------------------------------------------------------------------------------- a board written as text (cellPath, cellReach: §3.5)

## A map of characters, a line a row: the characters of walls closed, and what is missing at the end of a short line; null:
## more cells than MAX_CELLS
static func board(map: String, walls: String) -> HZPathGrid2D:
	var lines := map.replace("\r\n", "\n").replace("\r", "\n").split("\n")
	var high := lines.size()
	while high > 0 and lines[high - 1].is_empty():
		high -= 1
	var wide := 0
	for j in high:
		wide = maxi(wide, lines[j].length())
	if wide * high > MAX_CELLS:
		return null
	var costs := PackedFloat32Array()
	costs.resize(wide * high)
	for j in high:
		var s := lines[j]
		for i in s.length():
			costs[j * wide + i] = 0.0 if walls.contains(s[i]) else 1.0
	# (a step between the sides counts as one step too; of the ways with as many steps the one with fewer of them)
	return make(wide, high, 1e8, 1e8, costs, PackedByteArray(), 1.00001e8, 1) # (whole numbers: ways as long are exactly as long)


func _inside(c: int, r: int) -> bool:
	return c >= 0 and r >= 0 and c < cols and r < rows


## The cells from c, r to c2, r2 with the fewest steps, a line each; empty: there is no way
@warning_ignore("integer_division")
func cell_path(c: int, r: int, c2: int, r2: int, ways: int) -> String:
	if not _inside(c, r) or not _inside(c2, r2):
		return ""
	var from := r * cols + c
	var goal := r2 * cols + c2
	if from == goal:
		return "%d,%d" % [c, r]
	var all := room(1, 1)
	if all.open[goal] == 0:
		return ""
	var start := PackedInt32Array([from])
	var nothing := PackedFloat64Array([0.0])
	var line := _turns(all, start, nothing, goal) if ways == 4 else _find(all, start, nothing, goal, turn)
	var out := PackedStringArray()
	for k in line:
		out.append("%d,%d" % [k % cols, k / cols])
	return "\n".join(out)


## The cells within so many steps, a line each with its steps, the near ones first (where it stands: 0)
@warning_ignore("integer_division")
func cell_reach(c: int, r: int, steps: int, ways: int) -> String:
	if not _inside(c, r):
		return ""
	var all := room(1, 1)
	var out := PackedStringArray()
	var there := PackedByteArray()
	there.resize(cols * rows)
	var now := PackedInt32Array([r * cols + c])
	there[now[0]] = 1
	var n := 0
	while not now.is_empty() and n <= steps:
		now.sort()
		var next := PackedInt32Array()
		for k in now:
			out.append("%d,%d,%d" % [k % cols, k / cols, n])
			for d in ways:
				if not _step(all, k, k % cols, k / cols, d):
					continue
				var to: int = k + DJ[d] * cols + DI[d]
				if there[to] != 0:
					continue
				there[to] = 1
				next.append(to)
		now = next
		n += 1
	return "\n".join(out)
