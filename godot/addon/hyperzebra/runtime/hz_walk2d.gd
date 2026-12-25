class_name HZWalk2D
extends RefCounted
## Sprites walking by themselves (PATHFINDING-2D-SPEC-ja.md), as HyperZebra's Walk2D: walk2D sprite "Cat" to x,y | to cell c,r |
## to sprite "Hero" [within d] looks for a way round the walls (HZPathGrid2D) and goes along it at the sprite's walkSpeed. The
## walls are those of tileCollide - the solid and platform tiles of the card's tile layers - and cells whose tile has a walkCost
## of 0 or that a sprite or a part with obstacle is on; on a card without such layers the card in squares of its walkCell. Where
## a shape is walkable they stay inside the walkable shapes (HZWalkParts).
##
## What walks is the sprite's hit box: the way is the way of its centre. Where it is comes from the time since it set off (the
## game clock, HZGame.clock), never from the place before; it is put there in the card's game loop after the tweens and before
## the sprites' own motion (step), and while a handler waits (wait_step). At the end the sprite gets walkEnd2D true (false: as
## near as it could get); with walkWays 4 or 8 walkStep2D column, row at the centre of each next cell.
##
## One that walks to a sprite follows it: it looks every LOOK seconds and takes a new way when that one has moved. When the
## ground changes (a tile, an obstacle) a way that is shut is looked for again from where the walker is.

## How often one that follows looks where the other is (seconds)
const LOOK := 0.25
## Places the searches of one step may look at, all together; at least one search is done, the rest in the next steps. (Fewer
## than HyperZebra's 30000: a script of Godot's looks at about a thousand in a millisecond)
const WORK := 3000
## A card without tile layers is walked on in squares so big (its walkCell); with a walkable shape in smaller ones
const DEFAULT_CELL := 16.0
const FLOOR_CELL := 8.0


class Walk extends RefCounted:
	var sprite: HZSprite
	## the sprite's instance id (the key it is kept by, also when the sprite is gone)
	var id := 0
	## the one it follows (null: a point), how near to it it stops; whether that one was deleted
	var target: HZSprite
	var target_id := 0
	var within := 0.0
	var target_gone := false
	## where that one's middle was when it was last there
	var seen_x := 0.0
	var seen_y := 0.0
	## where it goes (the centre of its box), for one that follows: where the other was when it last looked
	var goal_x := 0.0
	var goal_y := 0.0
	## the way: the centres of its box on the stage, the cell each is the middle of (null: none), how far along each is
	var xs := PackedFloat64Array()
	var ys := PackedFloat64Array()
	var cells: Array = []
	var along := PackedFloat64Array()
	var reached := false
	## the next of the points it has not come to
	var next := 1
	## the ground it was made on, and its box then
	var grid: HZPathGrid2D
	var box_w := 0.0
	var box_h := 0.0
	## on the game clock: when it set off (as if at the walkSpeed it has now), when it last looked; left: its card was left then (-1: it is shown)
	var begins := 0.0
	var looked := 0.0
	var left := -1.0
	## it needs a new way (there was no time left for it in the step); how far along the way it was put last
	var waits := false
	var at := 0.0
	## the walk clip it was given last (§3.2; empty: none)
	var clip := ""
	var last_cell: Variant = null

	func length() -> float:
		return along[along.size() - 1]

	func follows() -> bool:
		return target_id != 0

	func see() -> void:
		var r := target.hit_rect()
		seen_x = (r[0] + r[2]) / 2
		seen_y = (r[1] + r[3]) / 2


## A message to send once all are in their places; end: walkEnd2D
class Say extends RefCounted:
	var to: HZSprite
	var message: StringName
	var params: Array
	var walk: Walk
	var end := false

	func _init(t: HZSprite, m: StringName, p: Array, w: Walk, e: bool) -> void:
		to = t
		message = m
		params = p
		walk = w
		end = e


var hz: Node
## Those that walk, in the order they set off: the sprite's instance id → Walk
var _walks := {}
## Those whose walk is over and whose walkEnd2D is not sent yet: a stop, a set or another walk2D before it keeps it from being sent
var _ending := {}
var _advancing := false
var _ground: Ground = null


func _init(runtime: Node) -> void:
	hz = runtime


func none() -> bool:
	return _walks.is_empty()


func count() -> int:
	return _walks.size()


func _of(s: HZSprite) -> Walk:
	return _walks.get(s.get_instance_id())


func _remove(w: Walk) -> bool:
	return _walks.get(w.id) == w and _walks.erase(w.id)


## Whether a sprite of the card or its background walks (the game loop ticks for it: HZGame._moving)
func on(cd: HZCard) -> bool:
	for w: Walk in _walks.values():
		if is_instance_valid(w.sprite) and _shown(w.sprite, cd):
			return true
	return false


func _shown(s: HZSprite, cd: HZCard) -> bool:
	var o := s.owner_layer()
	return cd != null and o != null and (o == cd or o == hz.background_of())


# ---------------------------------------------------------------------------------------------- walk2D … (§3.1)

## walk2D …, read by HZTalk (its _walk2d): who, where to, within, speed (Walk2DWords.walk)
func run(ctx: Dictionary, st: Dictionary) -> void:
	var m: HZMessage = ctx.m
	var who = null if st.who.is_empty() else await hz.tweens.object_of(ctx, st.who)
	if m.stopped:
		return
	if not who is HZSprite:
		hz._error(m, hz._t("walk2D moves a sprite", "walk2D で歩かせるのはスプライトです"))
		return
	var no_goal: String = hz._t("walk2D goes to a sprite, a cell or x,y", "walk2D の行き先は、スプライトかマス(cell)か x,y です")
	var to = null
	var cell = null
	var layer: HZTileLayer = null
	var toward: HZSprite = null
	match st.kind:
		"cell":
			if st.layer != null:
				var l = null if st.layer.is_empty() else await hz.tweens.object_of(ctx, st.layer)
				if m.stopped:
					return
				if not l is HZTileLayer or l.tileset() == null:
					hz._error(m, st.usage)
					return
				layer = l
			var c = _two(hz.str_of(await hz.talk._eval(ctx, st.cell)))
			if m.stopped:
				return
			if c == null:
				hz._error(m, hz._t("walk2D needs a cell's column,row after cell", "walk2D の cell の後には、マスの 列,行 が要ります"))
				return
			cell = Vector2i(int(floorf(c[0])), int(floorf(c[1])))
		"sprite":
			var o = null if st.to.is_empty() else await hz.tweens.object_of(ctx, st.to)
			if m.stopped:
				return
			if not o is HZSprite:
				hz._error(m, no_goal)
				return
			toward = o
		_:
			var v: String = hz.str_of(await hz.talk._eval(ctx, st.point))
			if m.stopped:
				return
			to = _two(v)
			if to == null:
				var o = await hz.talk.object_of_value(ctx, v)
				if m.stopped:
					return
				if not o is HZSprite:
					hz._error(m, no_goal)
					return
				toward = o
	var near := 0.0
	if st.within != null:
		var v: String = hz.str_of(await hz.talk._eval(ctx, st.within)).strip_edges()
		if m.stopped:
			return
		if not v.is_valid_float():
			hz._error(m, hz._t("%s requires a number", "%sには数値が必要です") % "within")
			return
		near = v.to_float()
		if near < 0:
			hz._error(m, hz._t("%s cannot be below 0", "%s は 0 より小さくできません") % "within")
			return
		if toward == null:
			hz._error(m, hz._t("within goes with walking to a sprite", "within は、スプライトへ歩くときに使います"))
			return
	if st.speed != null:
		var v = await hz.talk._eval(ctx, st.speed)
		if m.stopped:
			return
		hz.set_prop(m, who, &"walkspeed", v)
		if m.stopped:
			return
	start(m, who, to, cell, layer, toward, near)


## Two numbers apart by a comma, or null
static func _two(v: String) -> Variant:
	var it := v.split(",")
	if it.size() != 2 or not it[0].strip_edges().is_valid_float() or not it[1].strip_edges().is_valid_float():
		return null
	return PackedFloat64Array([it[0].strip_edges().to_float(), it[1].strip_edges().to_float()])


## A sprite set walking to a point (its loc goes there), to a cell of a layer (the middle of its box goes there; layer null:
## the one the ways are made by) or to a sprite (its box to that one's, stopping within so far); the result is empty, or
## "unreachable"
func start(m: HZMessage, s: HZSprite, to: Variant, cell: Variant, layer: HZTileLayer, target: HZSprite, within: float) -> void:
	var cd: HZCard = hz.this_card
	if not hz.game.alive(s) or not _shown(s, cd):
		hz._error(m, hz._t("walk2D moves a sprite of the card shown", "walk2D で歩かせるのは、今見えているカードのスプライトです"))
		return
	if target != null and not _shown(target, cd):
		hz._error(m, hz._t("walk2D goes to a sprite of the card shown", "walk2D の行き先は、今見えているカードのスプライトです"))
		return
	if target == s:
		hz._error(m, hz._t("A sprite can't walk to itself", "スプライトを自分自身へ歩かせることはできません"))
		return
	var box := s.hit_rect()
	var w := Walk.new()
	var id := s.get_instance_id()
	w.sprite = s
	w.id = id
	w.within = within
	if target != null:
		w.target = target
		w.target_id = target.get_instance_id()
		w.see()
	var was: Walk = _walks.get(id)
	if was != null: # (one walk after another: the cell it came to was told)
		w.last_cell = was.last_cell
		w.clip = was.clip
		_walks.erase(id)
	_ending.erase(id)
	_walks[id] = w # (one that walks is no obstacle, not to itself either)
	var ground := ground_of(cd, null)
	if ground == null:
		_too_big(m)
		_walks.erase(id)
		_stand(w)
		return
	if target != null:
		pass # (_plan looks where it is)
	elif cell != null:
		if layer != null:
			var r := layer.cell_rect(cell.x, cell.y)
			w.goal_x = (r[0] + r[2]) / 2
			w.goal_y = (r[1] + r[3]) / 2
		else:
			w.goal_x = ground.left + (cell.x - ground.first_col + 0.5) * ground.cw
			w.goal_y = ground.top + (cell.y - ground.first_row + 0.5) * ground.ch
	else:
		w.goal_x = to[0] + (box[0] + box[2]) / 2 - s.x
		w.goal_y = to[1] + (box[1] + box[3]) / 2 - s.y
	_plan(w, ground, false)
	if not hz.tweens.none():
		hz.tweens.was_set(s, "loc") # (the walk places it from here on)
	s.vx = 0
	s.vy = 0
	hz.result = "" if w.reached else "unreachable"


func _too_big(m: HZMessage) -> void:
	hz._error(m, hz._t("This map is too big to walk on: %s cells at most", "この地図は大きすぎて歩く道を探せません。マスは %s までです") % str(HZPathGrid2D.MAX_CELLS))


func _many(w: Walk) -> int:
	var n := 0
	for o: Walk in _walks.values():
		if o.target_id == w.target_id and (w.follows() or o.goal_x == w.goal_x and o.goal_y == w.goal_y):
			n += 1
	return n


## A new way from where it is now; onward: it walks already (its cell and its time go on)
func _plan(w: Walk, ground: Ground, onward: bool) -> void:
	var s := w.sprite
	var now: float = hz.game.clock
	var box := s.hit_rect()
	var x := (box[0] + box[2]) / 2
	var y := (box[1] + box[3]) / 2
	if onward:
		var d := _walked(w, now)
		var end := w.length()
		var at := _place_at(w, d)
		x = at[0]
		y = at[1]
		w.begins = w.begins + end / s.walk_speed if d > end else now # (the way was over some time ago: on from there)
	else:
		w.begins = now
	w.box_w = box[2] - box[0]
	w.box_h = box[3] - box[1]
	if w.follows() and not w.target_gone:
		w.see()
		w.goal_x = w.seen_x
		w.goal_y = w.seen_y
	var g := ground.without(w.target_id)
	w.grid = g
	var left := ground.left
	var top := ground.top
	var way := g.way(w.box_w, w.box_h, x - left, y - top, w.goal_x - left, w.goal_y - top, s.walk_ways, _many(w))
	if w.follows() and w.within > 0:
		_stop_short(w, way, w.goal_x - left, w.goal_y - top)
	var n := way.xs.size()
	var room := g.room(w.box_w, w.box_h)
	w.xs = PackedFloat64Array()
	w.ys = PackedFloat64Array()
	w.cells = []
	w.along = PackedFloat64Array()
	for q in n:
		w.xs.append(way.xs[q] + left)
		w.ys.append(way.ys[q] + top)
		var k := way.places[q]
		@warning_ignore("integer_division")
		w.cells.append(null if k < 0 or s.walk_ways == 0 else Vector2i(k % g.cols + (room.n - 1) / 2 + ground.first_col, k / g.cols + (room.m - 1) / 2 + ground.first_row))
		w.along.append(0.0 if q == 0 else w.along[q - 1] + _far(w.xs[q - 1], w.ys[q - 1], w.xs[q], w.ys[q]))
	if w.last_cell == null and s.walk_ways != 0: # (the cell it stands in is not one it comes to)
		w.last_cell = Vector2i(int(floorf((x - left) / ground.cw)) + ground.first_col, int(floorf((y - top) / ground.ch)) + ground.first_row)
	if w.cells[0] != null:
		w.last_cell = w.cells[0]
	w.reached = way.reached
	w.next = 1
	w.at = 0.0
	w.waits = false
	w.looked = now
	if n > 1:
		_turn(w, 1)


static func _far(ax: float, ay: float, bx: float, by: float) -> float:
	var dx := bx - ax
	var dy := by - ay
	return sqrt(dx * dx + dy * dy)


## The way cut where it first comes as near to the goal as within says (by the cells: at the first centre that is as near)
func _stop_short(w: Walk, way: HZPathGrid2D.Way, gx: float, gy: float) -> void:
	var free := w.sprite.walk_ways == 0
	for q in way.xs.size():
		if _far(way.xs[q], way.ys[q], gx, gy) > w.within and not (q > 0 and free):
			continue
		if q > 0 and free:
			var ax := way.xs[q - 1]
			var ay := way.ys[q - 1]
			var dx := way.xs[q] - ax
			var dy := way.ys[q] - ay
			var fx := ax - gx
			var fy := ay - gy
			var aa := dx * dx + dy * dy
			var half := fx * dx + fy * dy
			var root := half * half - aa * (fx * fx + fy * fy - w.within * w.within)
			var t := 2.0 if aa < 1e-12 or root < 0 else (-half - sqrt(root)) / aa # (where it goes into the circle round the goal)
			if not (t >= 0 and t <= 1):
				continue
			way.xs[q] = ax + dx * t
			way.ys[q] = ay + dy * t
		way.cut(q + 1)
		way.reached = true # (as near as it was to come, whether one can stand there or not)
		return


# ---------------------------------------------------------------------------------------------- stop, set, delete (§5)

## stop walk2D: it stays where it is (a change as a set's), no walkEnd2D
func stop(s: HZSprite) -> void:
	if _drop(s):
		_kept(s)


func _drop(s: HZSprite) -> bool:
	var id := s.get_instance_id()
	_ending.erase(id)
	var w: Walk = _walks.get(id)
	if w == null:
		return false
	_walks.erase(id)
	_stand(w)
	return true


func _kept(s: HZSprite) -> void:
	if not s.spawned:
		hz.changes.dirty = true


## The properties that put a sprite somewhere or give it a speed: set or tweened, they end its walk
const PLACES := ["loc", "location", "left", "right", "top", "bottom", "topleft", "botright", "bottomright", "rect", "rectangle", "velocity"]


func was_set(s: HZSprite, property: String) -> void:
	if (not _walks.is_empty() or not _ending.is_empty()) and property.to_lower() in PLACES:
		_drop(s)


## the walking of a sprite (one whose way is over by the clock is done first: a loop that asks comes to its end)
func walking(s: HZSprite) -> bool:
	var w := _of(s)
	if w == null:
		return false
	var cd: HZCard = hz.this_card
	if cd != null and w.left < 0 and _shown(s, cd) and _walked(w, hz.game.clock) >= w.length():
		_post(cd, _advance(cd, [w], 0))
		return _of(s) != null
	return true


## Another walkSpeed: from here on
func speed(s: HZSprite, to: float) -> void:
	var w := _of(s)
	if w != null:
		var now: float = hz.game.clock if w.left < 0 else w.left
		w.begins = now - minf(_walked(w, now), w.length()) / to
	s.walk_speed = to


## The card is left for another whose background is bg, before it is kept: those on it stay where they are, and go on when it is
## shown again; those of a background the next card has too go on. closing: the stack closes
func leave(bg: HZBackground, closing: bool) -> void:
	if closing:
		_ending.clear()
	if _walks.is_empty():
		return
	for w: Walk in _walks.values():
		var there: bool = hz.game.alive(w.sprite)
		if closing:
			if there:
				_stand(w)
				_kept(w.sprite)
			continue
		if there and bg != null and w.sprite.owner_layer() == bg:
			continue
		if w.left < 0:
			w.left = hz.game.clock
			if there: # (kept standing: the game may be started next on it)
				_stand(w)
				_kept(w.sprite)
	if closing:
		_walks.clear()


## The stack's changes are written while some walk (the game put away for now): what is written has them standing
func at_rest(write: Callable) -> void:
	var held: Array = []
	for w: Walk in _walks.values():
		if hz.game.alive(w.sprite) and w.left < 0:
			var s := w.sprite
			held.append([w, s.animation, s.frame, s.animation_time, w.clip, s.walk_phase, s.walk_stood])
			_stand(w)
	write.call()
	for h in held:
		var w: Walk = h[0]
		var s := w.sprite
		s.animation = h[1]
		s.frame = h[2]
		s.animation_time = h[3]
		w.clip = h[4]
		s.walk_phase = h[5]
		s.walk_stood = h[6]


# ---------------------------------------------------------------------------------------------- where it is

## How far it has come at a time on the game clock (a sum of the ticks' lengths: to the millionth, so sixty ticks of a 60th are a second)
func _walked(w: Walk, now: float) -> float:
	return maxf(0, roundf((now - w.begins) * 1e6) / 1e6 * w.sprite.walk_speed)


func _place_at(w: Walk, d: float) -> PackedFloat64Array:
	var last := w.xs.size() - 1
	if last == 0 or d >= w.along[last]:
		return PackedFloat64Array([w.xs[last], w.ys[last]])
	var q := maxi(1, mini(w.next, last))
	while q > 1 and w.along[q - 1] > d:
		q -= 1
	while q < last and w.along[q] <= d:
		q += 1
	var leg := w.along[q] - w.along[q - 1]
	var u := (d - w.along[q - 1]) / leg if leg > 0 else 1.0
	return PackedFloat64Array([w.xs[q - 1] + (w.xs[q] - w.xs[q - 1]) * u, w.ys[q - 1] + (w.ys[q] - w.ys[q - 1]) * u])


## The way it faces on the leg to a point; between two ways the one it has, when it is one of them
func _turn(w: Walk, q: int) -> void:
	var s := w.sprite
	var dx := w.xs[q] - w.xs[q - 1]
	var dy := w.ys[q] - w.ys[q - 1]
	var ax := absf(dx)
	var ay := absf(dy)
	if ax < 1e-9 and ay < 1e-9:
		return
	var across := "right" if dx > 0 else "left"
	var down := "down" if dy > 0 else "up"
	if absf(ax - ay) < 1e-3 * (ax + ay):
		if s.walk_direction != down:
			s.walk_direction = across
	else:
		s.walk_direction = across if ax > ay else down
	if ax > 1e-3 * ay:
		s.walk_side = across
	_show(w)


# ---------------------------------------------------------------------------------------------- what it shows (§3.2)

## The stack's animation a name stands for with the way the sprite faces for its * (a way there is none for: the side it went
## to last); empty: none
func _clip_of(s: HZSprite, clip: String) -> String:
	if clip == "":
		return ""
	for way in [s.walk_direction, s.walk_side]:
		var n := clip.replace("*", way)
		if hz.game.animation(n) != null:
			return n
	return ""


static func _same(a: String, b: String) -> bool:
	return a.to_lower() == b.to_lower()


## The walkAnimation for the way it faces: when it sets off and when that changes (one a script sets meanwhile stays until
## then). Another way's clip goes on from where the one before was, and so does a walk right after another
func _show(w: Walk) -> void:
	var s := w.sprite
	var n := _clip_of(s, s.walk_animation)
	if n == "" or n == w.clip:
		return
	var from := 0.0
	if w.clip != "" and _same(s.animation, w.clip):
		from = s.animation_time
	elif w.clip == "" and hz.game.clock - s.walk_stood < 0.1:
		from = s.walk_phase
	w.clip = n
	if _same(s.animation, n) and s.frame == 0:
		return # (it plays already)
	s.animation = n
	s.frame = 0
	s.animation_time = from


## It walks no more, or its card is left: its idleAnimation; with none the walk clip's first frame
func _stand(w: Walk) -> void:
	var s := w.sprite
	var walked := w.clip != "" and _same(s.animation, w.clip)
	if walked:
		s.walk_phase = s.animation_time
		s.walk_stood = hz.game.clock
	w.clip = ""
	var n := _clip_of(s, s.idle_animation)
	if n == "" and not walked or n != "" and _same(s.animation, n) and s.frame == 0:
		return
	if n != "":
		s.animation = n
		s.frame = 0
	else:
		s.frame = 1
	s.animation_time = 0.0


## The centres it has come past (walkStep2D), and the way it faces after them
func _pass(w: Walk, d: float, says: Array) -> void:
	var last := w.xs.size() - 1
	while w.next <= last and w.along[w.next] <= d:
		var c = w.cells[w.next]
		if c != null and c != w.last_cell:
			w.last_cell = c
			says.append(Say.new(w.sprite, &"walkStep2D", [str(c.x), str(c.y)], w, false))
		w.next += 1
		if w.next <= last:
			_turn(w, w.next)


# ---------------------------------------------------------------------------------------------- moving

## Whether the way from here on is still open on a ground that has changed
func _open(w: Walk, g: Ground, now: HZPathGrid2D, d: float) -> bool:
	var at := _place_at(w, d)
	var q := w.next
	while q < w.xs.size() and w.along[q] <= d:
		q += 1
	while q < w.xs.size():
		if now.slide(at[0] - g.left, at[1] - g.top, w.xs[q] - g.left, w.ys[q] - g.top, w.box_w / 2, w.box_h / 2) == INF:
			return false
		at = PackedFloat64Array([w.xs[q], w.ys[q]])
		q += 1
	return true


## Every walker where the game clock says: first the new ways (those whose way is shut, then those that follow, the ones that
## have waited longest first) as far as the work goes, then all in their places, then what there is to send
func _advance(cd: HZCard, which: Array, work: int) -> Array:
	if _advancing or which.is_empty():
		return []
	_advancing = true
	var says: Array = []
	var now: float = hz.game.clock
	var here: Array = []
	for w: Walk in which:
		if _walks.get(w.id) != w:
			continue
		if not hz.game.alive(w.sprite):
			_remove(w) # (deleted: quietly)
			continue
		if not _shown(w.sprite, cd):
			if w.left < 0:
				w.left = now
			continue
		if w.left >= 0: # (its card is shown again)
			w.begins += now - w.left
			w.looked += now - w.left
			w.left = -1.0
			_show(w)
		here.append(w)
	var ground := ground_of(cd, null) if not here.is_empty() else null
	if ground == null:
		for w: Walk in here: # (the map has grown too big meanwhile)
			w.reached = false
			_end(w, says)
		_advancing = false
		return says
	var shut: Array = []
	var follow: Array = []
	for w: Walk in here:
		if w.follows() and not w.target_gone and is_instance_valid(w.target):
			w.see()
		var d := _walked(w, now)
		var ended := d >= w.length()
		var look := _since(w, now) >= LOOK
		var gone: bool = w.follows() and not w.target_gone and not (hz.game.alive(w.target) and _shown(w.target, cd))
		var g := ground.without(w.target_id)
		if g != w.grid:
			if not _open(w, ground, g, minf(d, w.at)): # (from where it was put last: what came since may be in the door)
				shut.append(w)
				if gone: # (to where that one was last)
					w.target_gone = true
					w.goal_x = w.seen_x
					w.goal_y = w.seen_y
				continue
			if w.reached or w.target_gone:
				w.grid = g # (one that could not get there looks again: it may be open now)
			elif look:
				follow.append(w)
				continue
		if w.waits:
			follow.append(w)
			continue
		if not w.follows() or w.target_gone:
			continue
		if not gone and not look and not (ended and w.reached):
			continue
		var moved := maxf(absf(w.seen_x - w.goal_x) / ground.cw, absf(w.seen_y - w.goal_y) / ground.ch)
		if gone:
			w.target_gone = true
			w.goal_x = w.seen_x
			w.goal_y = w.seen_y
		if moved > 0.5:
			follow.append(w)
		elif look:
			w.looked = now
	if follow.size() > 1:
		follow = _longest_first(follow)
	var from := HZPathGrid2D.looked
	var first := true
	for q in shut.size() + follow.size():
		var w: Walk = shut[q] if q < shut.size() else follow[q - shut.size()]
		if q < shut.size(): # (its way is shut: it goes on from where it stands, and stands until it has another way)
			w.begins = maxf(w.begins, now - w.at / w.sprite.walk_speed)
		if not first and work > 0 and HZPathGrid2D.looked - from >= work:
			w.waits = true
			continue
		first = false
		_pass(w, _walked(w, now), says)
		_plan(w, ground, true)
	var was: bool = hz.changes.dirty
	var over: Array = []
	for w: Walk in here:
		var d := _walked(w, now)
		var s := w.sprite
		# (the middle of its box, as big as it is now, where its walk has brought it: one whose box is at its feet stays on its
		# way when its scale changes as it comes nearer)
		var at := _place_at(w, d)
		if s.hit_box.size() == 4:
			at[0] -= (s.hit_box[0] + s.hit_box[2]) / 2 * absf(s.scale_x)
			at[1] -= (s.hit_box[1] + s.hit_box[3]) / 2 * absf(s.scale_y)
		if s.x != at[0] or s.y != at[1]:
			s.x = at[0]
			s.y = at[1]
		w.at = minf(d, w.length())
		_pass(w, d, says)
		if d >= w.length() and not w.waits:
			over.append(w)
	hz.changes.dirty = was # (the places on the way are not changes to save; the last one is)
	for w: Walk in over:
		_end(w, says)
	_advancing = false
	return says


func _since(w: Walk, now: float) -> float:
	return roundf((now - w.looked) * 1e6) / 1e6


## Those that have waited longest first, of the same time in their order (Array.sort_custom does not keep it)
static func _longest_first(a: Array) -> Array:
	var order: Array = []
	for i in a.size():
		order.append([a[i].looked, i])
	order.sort()
	return order.map(func(o: Array) -> Walk: return a[o[1]])


func _end(w: Walk, says: Array) -> void:
	if not _remove(w):
		return
	_ending[w.id] = w
	_stand(w)
	_kept(w.sprite)
	says.append(Say.new(w.sprite, &"walkEnd2D", ["true" if w.reached and not w.target_gone else "false"], w, true))


# ---------------------------------------------------------------------------------------------- when

## In a step of the card's game (HZGame._tick), after the tweens and before the sprites' own motion
func step(cd: HZCard) -> void:
	if not _walks.is_empty():
		await _deliver(cd, _advance(cd, _walks.values(), WORK))


## A handler waits: they walk on, what there is to send is sent after it
func wait_step() -> void:
	var cd: HZCard = hz.this_card
	if cd != null and on(cd):
		_post(cd, _advance(cd, _walks.values(), WORK))


## To send when the handler that runs is done (HZ._process takes it from the queue)
func _post(cd: HZCard, says: Array) -> void:
	if not says.is_empty():
		hz._queue.append([null, &"walks", [[cd, says]]])


func run_posted(what: Array) -> void:
	hz._busy += 1
	await _deliver(what[0], what[1])
	hz._busy -= 1
	hz._settle()


func _deliver(cd: HZCard, says: Array) -> void:
	for i in says.size():
		var s: Say = says[i]
		var id := s.walk.id
		# (a message before may have stopped it, or set it walking somewhere else)
		var still: bool = _ending.get(id) == s.walk or not s.end and _walks.get(id) == s.walk
		if s.end and still:
			_ending.erase(id)
		if not still or not hz.game.alive(s.to) or not _shown(s.to, hz.this_card):
			continue # (deleted, or another card)
		var m := HZMessage.new(s.message, s.params, s.to, s.to)
		var errors: int = hz.error_count
		await hz._dispatch(m, hz._path(s.to), "on_" + str(s.message).to_lower())
		if hz.error_count != errors:
			_post(cd, says.slice(i + 1)) # (the error was shown: the rest after it)
			return


# ---------------------------------------------------------------------------------------------- asking for a way only (§3.4)

## walkPath2D: where the sprite's loc would turn on its way to a point (the first: where it is), a line each; empty: there is
## none; [error]
func path(s: HZSprite, x: float, y: float) -> Variant:
	var cd: HZCard = hz.this_card
	if s == null or not _shown(s, cd):
		return [hz._t("walk2D moves a sprite of the card shown", "walk2D で歩かせるのは、今見えているカードのスプライトです")]
	var g := ground_of(cd, s)
	if g == null:
		return [hz._t("This map is too big to walk on: %s cells at most", "この地図は大きすぎて歩く道を探せません。マスは %s までです") % str(HZPathGrid2D.MAX_CELLS)]
	var box := s.hit_rect()
	var cx := (box[0] + box[2]) / 2
	var cy := (box[1] + box[3]) / 2
	var ox := cx - s.x
	var oy := cy - s.y
	var way := g.without(0).way(box[2] - box[0], box[3] - box[1], cx - g.left, cy - g.top, x + ox - g.left, y + oy - g.top, s.walk_ways, 0)
	if not way.reached:
		return ""
	var out := PackedStringArray()
	var n := way.xs.size()
	for q in n:
		if q > 0 and q < n - 1: # (by the cells: only where it turns)
			if absf((way.xs[q] - way.xs[q - 1]) * (way.ys[q + 1] - way.ys[q]) - (way.ys[q] - way.ys[q - 1]) * (way.xs[q + 1] - way.xs[q])) < 1e-9:
				continue
		out.append(HZSprite.num(way.xs[q] + g.left - ox) + "," + HZSprite.num(way.ys[q] + g.top - oy))
	return "\n".join(out)


## walkPoint2D: the point nearest to one where a box so big stands (w 0: a cell); empty: there is none; [error]
func point(x: float, y: float, w: float, h: float) -> Variant:
	var cd: HZCard = hz.this_card
	if cd == null:
		return ""
	var g := ground_of(cd, null)
	if g == null:
		return [hz._t("This map is too big to walk on: %s cells at most", "この地図は大きすぎて歩く道を探せません。マスは %s までです") % str(HZPathGrid2D.MAX_CELLS)]
	var p := g.without(0).stand(w if w > 0 else g.cw, h if h > 0 else g.ch, x - g.left, y - g.top)
	return "" if p.is_empty() else HZSprite.num(p[0] + g.left) + "," + HZSprite.num(p[1] + g.top)


## (tests) the places its way goes through now: x, y each; empty: it does not walk
func way_of(s: HZSprite) -> PackedFloat64Array:
	var w := _of(s)
	var out := PackedFloat64Array()
	if w != null:
		for q in w.xs.size():
			out.append(w.xs[q])
			out.append(w.ys[q])
	return out


# ---------------------------------------------------------------------------------------------- the ground (§4.1)

## The cells of a card: the tile layers' (or the card in squares of its walkCell), and the obstacles that stand on them now
class Ground extends RefCounted:
	## the cells' corner on the stage and their size, and the number of the first column and row in the layer they are from
	var left := 0.0
	var top := 0.0
	var cw := 1.0
	var ch := 1.0
	var cols := 0
	var rows := 0
	var first_col := 0
	var first_row := 0
	var key: Array = []
	var _cost := PackedFloat32Array()
	var _edge := PackedByteArray()
	## The cells with the obstacles of some rectangles closed: the last few, so the same stays the same object
	var _grids := {}
	## the obstacles now and the cells each is over (its instance id → rectangles of columns and rows), and the grid of all of them
	var _stones := {}
	var _touched := {}
	var _whole: HZPathGrid2D = null

	## How many cells: at least one; -1: more than are walked on
	static func count(many: float, other: int) -> int:
		var n := maxf(1, ceilf(many - 1e-6))
		return -1 if n * other > HZPathGrid2D.MAX_CELLS else int(n)

	## A card without tile layers: area in squares of a cell (reach: as far as the floors go)
	func squares(area: PackedFloat64Array, cell: float, reach: bool, floors: Array) -> bool:
		cw = cell
		ch = cell
		var b := HZWalkParts.bounds(floors) if reach else PackedFloat64Array() # (the cells stay where the card's are, on past its edges)
		var right := area[2]
		var bottom := area[3]
		if not b.is_empty():
			first_col = int(maxf(-1e6, minf(0, floorf(b[0] / cell))))
			first_row = int(maxf(-1e6, minf(0, floorf(b[1] / cell))))
			right = maxf(right, b[2])
			bottom = maxf(bottom, b[3])
		left = area[0] + first_col * cell
		top = area[1] + first_row * cell
		cols = count((right - left) / cell, 1)
		rows = count((bottom - top) / cell, cols) if cols > 0 else -1
		if cols < 0 or rows < 0:
			return false
		_cost.resize(cols * rows)
		_cost.fill(1.0)
		if not floors.is_empty():
			HZWalkParts.keep_inside(floors, _cost, cols, rows, left, top, cw, ch)
		return true

	## All the layers on the cells of the finest of them (of several as fine the biggest), as far as any of them goes
	func tiled(layers: Array, floors: Array) -> bool:
		var fine: HZTileLayer = null
		var l := INF
		var t := INF
		var r := -INF
		var b := -INF
		for y: HZTileLayer in layers:
			var s := y.tileset()
			if fine == null or _area(s) < _area(fine.tileset()) or _area(s) == _area(fine.tileset()) and y.cols * y.rows > fine.cols * fine.rows:
				fine = y
			l = minf(l, y.origin_x)
			t = minf(t, y.origin_y)
			r = maxf(r, y.origin_x + float(y.cols) * s.tile_w)
			b = maxf(b, y.origin_y + float(y.rows) * s.tile_h)
		if not floors.is_empty(): # (with walkable shapes as far as those go: past the layers they alone say where)
			var f := HZWalkParts.bounds(floors)
			if not f.is_empty():
				l = minf(l, f[0])
				t = minf(t, f[1])
				r = maxf(r, f[2])
				b = maxf(b, f[3])
		cw = fine.tileset().tile_w
		ch = fine.tileset().tile_h
		first_col = int(floorf((l - fine.origin_x) / cw + 1e-6))
		first_row = int(floorf((t - fine.origin_y) / ch + 1e-6))
		left = fine.origin_x + first_col * cw
		top = fine.origin_y + first_row * ch
		cols = count((r - left) / cw, 1)
		rows = count((b - top) / ch, cols) if cols > 0 else -1
		if cols < 0 or rows < 0:
			return false
		var cost := PackedFloat32Array()
		cost.resize(cols * rows)
		cost.fill(-1.0) # (nothing said: 1)
		var edge := PackedByteArray()
		for y: HZTileLayer in layers:
			var s := y.tileset()
			var most := 0
			for n: int in s.tiles:
				most = maxi(most, n)
			var costs := PackedFloat32Array()
			var stops := PackedByteArray()
			for n in most + 1:
				costs.append(-1.0 if n == 0 else (0.0 if s.solid(n) else s.walk_cost(n)))
				stops.append(1 if n > 0 and not s.solid(n) and s.platform(n) else 0)
			var tiles := y.cells
			var wide := y.cols
			for j in y.rows:
				var j0 := int(floorf((y.origin_y + float(j) * s.tile_h - top) / ch + 1e-6))
				var j1 := int(ceilf((y.origin_y + (j + 1.0) * s.tile_h - top) / ch - 1e-6)) - 1
				for i in wide:
					var n := tiles[j * wide + i] & HZTileLayer.TILE
					if n == 0 or n > most or costs[n] < 0 and stops[n] == 0:
						continue
					var i0 := int(floorf((y.origin_x + float(i) * s.tile_w - left) / cw + 1e-6))
					var i1 := int(ceilf((y.origin_x + (i + 1.0) * s.tile_w - left) / cw - 1e-6)) - 1
					var price := costs[n]
					for q in range(j0, j1 + 1):
						for p in range(i0, i1 + 1):
							var k := q * cols + p
							if price == 0:
								cost[k] = 0.0
							elif cost[k] != 0 and price > cost[k]:
								cost[k] = price
							if stops[n] != 0 and q == j0:
								if edge.is_empty():
									edge.resize(cols * rows)
								edge[k] = 1
		for k in cost.size():
			if cost[k] < 0:
				cost[k] = 1.0
		if not floors.is_empty():
			HZWalkParts.keep_inside(floors, cost, cols, rows, left, top, cw, ch)
		_cost = cost
		_edge = edge
		return true

	static func _area(s: HZTileset) -> int:
		return s.tile_w * s.tile_h

	## The obstacles that stand on it now: the visible sprites with obstacle, but not those that walk themselves (walkers: by
	## their instance ids), and the buttons, fields and shapes with obstacle
	func stones_now(owners: Array, but: HZSprite, walkers: Dictionary) -> void:
		_stones = {}
		_whole = null
		var skin := HZPathGrid2D.SKIN
		for o in owners:
			for s: HZSprite in HZ.game.sprites_of(o):
				if not s.obstacle or s == but or not s.visible or walkers.has(s.get_instance_id()):
					continue
				var b := s.hit_rect()
				var c0 := maxi(0, int(floorf((b[0] + skin - left) / cw)))
				var c1 := mini(cols - 1, int(floorf((b[2] - skin - left) / cw)))
				var r0 := maxi(0, int(floorf((b[1] + skin - top) / ch)))
				var r1 := mini(rows - 1, int(floorf((b[3] - skin - top) / ch)))
				if c0 <= c1 and r0 <= r1:
					_stones[s.get_instance_id()] = PackedInt32Array([c0, r0, c1, r1])
		for p: HZPart in HZWalkParts.obstacles(owners):
			var id := p.get_instance_id()
			var k := HZWalkParts.key(p)
			var was = _touched.get(id)
			if was == null or was[0] != k:
				was = [k, HZWalkParts.touched(HZWalkParts.outline(p, false), cols, rows, left, top, cw, ch)]
				_touched[id] = was
			if not was[1].is_empty():
				_stones[id] = was[1]

	## The cells with the obstacles closed, but not the one that is walked to (its instance id; 0: all of them)
	func without(skip: int) -> HZPathGrid2D:
		var one := _stones.has(skip)
		if not one and _whole != null:
			return _whole
		var k := PackedInt32Array()
		for id in _stones:
			if id != skip:
				k.append_array(_stones[id])
		var g: HZPathGrid2D = _grids.get(k)
		if g == null:
			var c := _cost
			if not k.is_empty():
				c = _cost.duplicate()
				for q in range(0, k.size(), 4):
					for r in range(k[q + 1], k[q + 3] + 1):
						for i in range(r * cols + k[q], r * cols + k[q + 2] + 1):
							c[i] = 0.0
			if _grids.size() >= 16:
				_grids.erase(_grids.keys()[0])
			g = HZPathGrid2D.make(cols, rows, cw, ch, c, _edge)
			_grids[k] = g
		if not one:
			_whole = g
		return g


## The ground of a card as it is now (the same object while its tiles, its floors and its cells are the same); but: a sprite
## that is no obstacle for this; null: it has more cells than are walked on
func ground_of(cd: HZCard, but: HZSprite) -> Ground:
	var owners: Array = [cd]
	var bg: HZBackground = hz.background_of()
	if bg != null:
		owners.push_front(bg)
	# (the layers that count: those that stop a sprite, HZGame.tile_hit_layers - the hidden ones too - and those with a walkCost)
	var layers: Array = []
	for l: HZTileLayer in hz.game.tile_layers_shown(cd):
		var ts := l.tileset()
		if ts != null and l.cols > 0 and l.rows > 0 and ts.any_ground():
			layers.append(l)
	var floors := HZWalkParts.floors(owners)
	var key: Array = []
	for f in floors:
		key.append(HZWalkParts.key(f))
	var area := PackedFloat64Array()
	var reach := false
	var cell := 0.0
	if layers.is_empty():
		var b := cd.sprite_bounds
		if b.size() == 4 and b[2] > b[0] and b[3] > b[1]:
			area = b.duplicate()
		else:
			area = PackedFloat64Array([0, 0, hz.stack.data.card_size.x, hz.stack.data.card_size.y])
			reach = not floors.is_empty()
		cell = _cell(cd, not floors.is_empty())
		key.append_array([area, reach, cell])
	for l: HZTileLayer in layers:
		var ts := l.tileset()
		key.append([l.get_instance_id(), l.revision, ts.get_instance_id(), ts.revision, l.origin_x, l.origin_y, l.cols, l.rows])
	if _ground == null or _ground.key != key:
		var g := Ground.new()
		g.key = key
		if not (g.squares(area, cell, reach, floors) if layers.is_empty() else g.tiled(layers, floors)):
			return null
		_ground = g
	_ground.stones_now(owners, but, _walks)
	return _ground


## The walkCell of a card: its own, its background's, else smaller where a shape is walkable
func cell_of(cd: HZCard) -> float:
	var owners: Array = [cd]
	if hz.background_of_card(cd) != null:
		owners.append(hz.background_of_card(cd))
	return _cell(cd, not HZWalkParts.floors(owners).is_empty())


func _cell(cd: HZCard, floors: bool) -> float:
	if cd.walk_cell > 0:
		return cd.walk_cell
	var bg: HZBackground = hz.background_of_card(cd)
	if bg != null and bg.walk_cell > 0:
		return bg.walk_cell
	return FLOOR_CELL if floors else DEFAULT_CELL
