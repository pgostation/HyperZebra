class_name HZChanges
extends RefCounted
## What the player and the scripts change in the stack, kept as HyperCard keeps it in the stack's file (its autosave): an
## exported game cannot write res://, so the runtime keeps the changes in user://hz/<stack>/changes.json and lays them over
## the stack the next time it starts, as HyperZebra's browser player keeps the stack it was given (PlayerSaving).
##
## A card's and a background's node, and each of their parts, are noted when the runtime first makes them (the export's
## state); what differs from that when the changes are written is what is kept: the parts' properties (their texts,
## highlights, rects, visible, names, styles, colours…, the properties scripts set, a script set by set script), their
## order, the texts and highlights of the background's parts on each card, and the marked cards. When the changes are
## written: when the game goes to another card (HyperCard writes then), on save stack, when the game is put away (hidden,
## to the background) or quits, and a second after a change while the game waits (10 seconds at most while idle handlers
## keep running). A stack that can't be modified (cantModify) keeps nothing but what save stack writes.
## The file goes with the export it was made for (the stack's fingerprint): a new export of a changed stack starts afresh.

const FORMAT := 1

var hz: Node
## Where the changes go, "" for none (no stack)
var path := ""
## The export's state of each node made so far: key ("card:3001", "bg:2305", "card:3001/f:2", "stack") → {property: value}
var _pristine := {}
## The nodes of those keys
var _nodes := {}
## The export's texts and highlights of the background's parts on each card made so far: card id → {field id: text, "h"+id: bool}
var _values := {}
## What the file had: key → {property: value}, card id → values, the marked cards
var _kept_objects := {}
var _kept_values := {}
var _kept_marked: Variant = null
## The text last written (or read): nothing is written while it is the same
var _last := ""
## Something ran (a handler, a key, a click) since the changes were last written: they may have changed
var dirty := false
var _due_since := -1

## (per script: the properties a node of it keeps)
var _props := {}


func _init(runtime: Node) -> void:
	hz = runtime


# ---------------------------------------------------------------------------------------------- reading

## The stack opens: the changes kept for this export, if any
func open(stack_folder: String) -> void:
	path = stack_folder + "changes.json"
	_kept_objects = {}
	_kept_values = {}
	_kept_marked = null
	_last = ""
	if not FileAccess.file_exists(path):
		return
	var text := FileAccess.get_file_as_string(path)
	var d = JSON.parse_string(text)
	if not (d is Dictionary) or int(d.get("format", 0)) != FORMAT:
		return
	if str(d.get("fingerprint", "")) != str(hz.stack.data.fingerprint):
		# (another export of the stack: what was kept was for the old one)
		return
	_last = text
	var objects = d.get("objects", {})
	if objects is Dictionary:
		for k in objects:
			if objects[k] is Dictionary:
				var props := {}
				for p in objects[k]:
					props[p] = JSON.to_native(objects[k][p])
				_kept_objects[str(k)] = props
	var values = d.get("values", {})
	if values is Dictionary:
		for id in values:
			if values[id] is Dictionary:
				var v := {}
				for key in values[id]:
					v[_value_key(str(key))] = JSON.to_native(values[id][key])
				_kept_values[int(id)] = v
	if d.get("marked") is Array:
		_kept_marked = d.marked


## The marked cards as kept (or null)
func kept_marked() -> Variant:
	return _kept_marked


## A node the runtime made (a card's, a background's, the stack's): noted with its parts as the export has them, then given
## what was kept of them
func made(key: String, n: Node) -> void:
	_note(key, n)
	_give(key, n)
	if n is HZLayer:
		var parts: Array = []
		for p in n.get_children():
			if p is HZPart:
				parts.append(p)
				_note(key + "/" + _part_key(p), p)
			elif p is HZPanel:
				# (a panel: its visibility, contents, values, effects and the properties scripts set; no place of its own)
				_note(key + "/" + _part_key(p), p)
				_give(key + "/" + _part_key(p), p)
		# (each part given its own after all are noted, the order last: from the front-most place to the back)
		var moves: Array = []
		for p in parts:
			var k: String = key + "/" + _part_key(p)
			_give(k, p)
			var kept = _kept_objects.get(k)
			if kept is Dictionary and kept.has("@index"):
				moves.append([int(kept["@index"]), p])
		moves.sort_custom(func(a, b): return a[0] < b[0])
		for mv in moves:
			var now := _parts_of(n)
			var target: Node = now[clampi(mv[0], 0, now.size() - 1)]
			if target != mv[1]:
				n.move_child(mv[1], target.get_index())


## The background's texts and highlights on a card the runtime made: noted, then given what was kept
func made_values(id: int, values: Dictionary) -> void:
	_values[id] = values.duplicate()
	var kept = _kept_values.get(id)
	if kept is Dictionary:
		for k in kept:
			values[k] = kept[k]


func _note(key: String, n: Node) -> void:
	_pristine[key] = _state(n)
	_nodes[key] = weakref(n)


func _give(key: String, n: Node) -> void:
	var kept = _kept_objects.get(key)
	if not (kept is Dictionary):
		return
	for p in kept:
		var v = kept[p]
		if p == "@index":
			continue
		elif p == "@hz_script_text":
			hz.set_script_text(n, str(v))
		elif str(p).begins_with("@"):
			n.set_meta(StringName(str(p).substr(1)), v)
		elif p == "icon_id":
			n.icon_id = int(v)
			var picture: String = hz.stack.data.icons.get(str(int(v)), "")
			n.icon = load(picture) if picture != "" else null
		elif p in n:
			n.set(p, v)


# ---------------------------------------------------------------------------------------------- what a node keeps

func _part_key(p: Node) -> String:
	if p is HZButton:
		return "b:%d" % p.hz_id
	if p is HZField:
		return "f:%d" % p.hz_id
	if p is HZShape:
		return "s:%d" % p.hz_id
	if p is HZPanel:
		return "pn:%d" % p.hz_id
	return "p:" + str(p.name)


static func _value_key(k: String) -> Variant:
	return k if k.begins_with("h") or k.begins_with("r") else int(k)


## The parts of a card or background, back to front (its background node is no part, and what spawn made is not kept)
static func _parts_of(layer: Node) -> Array:
	var out: Array = []
	for p in layer.get_children():
		if p is HZPart and not p.spawned:
			out.append(p)
	return out


func _state(n: Node) -> Dictionary:
	var s := {}
	# (a background field's text that is each card's own, a button's highlight: the card's values, not the node's)
	var own: Array = []
	if n is HZField and not n.shared_text and n.on_background():
		own = ["text", "runs", "rubies"]
	elif n is HZButton and not n.shared_hilite and n.on_background():
		own = ["hilite"]
	for p in _props_of(n):
		if p in own:
			continue
		var v = n.get(p)
		# (a part a timeline moves: its own place and visibility, not where the timeline has it now)
		if n is HZPart and n.hz_own != null and (p == "position" or p == "visible"):
			v = n.hz_own[p]
		if typeof(v) != TYPE_OBJECT:
			s[p] = v.duplicate(true) if v is Array or v is Dictionary else v
	for k in n.get_meta_list():
		if str(k).begins_with("hz_"):
			var v = n.get_meta(k)
			if typeof(v) != TYPE_OBJECT:
				s["@" + str(k)] = v
	if n is HZPart and n.get_parent() != null:
		s["@index"] = _index_of(n)
	# (the window of a dialogue that goes on: as its author left it)
	if hz.dialogue.now != null:
		var kept: Dictionary = hz.dialogue.kept(n)
		for p in kept:
			if kept[p] == null:
				s.erase(p)
			elif s.has(p):
				s[p] = kept[p]
	return s


## Where a part is among its layer's parts (_parts_of(layer).find(n)), the layer's order kept while its children and the
## frame are the same: a snapshot of 1300 parts looked through them all for each (Beyond Beats)
var _order_of := {}
var _order_key := {}


func _index_of(n: Node) -> int:
	var layer := n.get_parent()
	var id := layer.get_instance_id()
	var key := [Engine.get_process_frames(), layer.get_child_count()]
	if _order_key.get(id) != key:
		var order := {}
		var parts := _parts_of(layer)
		for i in parts.size():
			order[parts[i]] = i
		_order_of[id] = order
		_order_key[id] = key
	return _order_of[id].get(n, -1)


## The script's stored properties (what the export sets), the place and size, visible, and the texts that are no export
## (a button's contents, a field's style runs)
func _props_of(n: Node) -> Array:
	var gd: Script = n.get_script()
	var key: Variant = gd if gd != null else n.get_class()
	if _props.has(key):
		return _props[key]
	var out: Array = []
	# (the stack's node is placed by the window, not by the stack)
	if n is Control and not n is HZStack:
		out += ["position", "size", "visible"]
	for p in n.get_property_list():
		var usage: int = p.usage
		if usage & PROPERTY_USAGE_SCRIPT_VARIABLE and (usage & PROPERTY_USAGE_STORAGE or p.name in ["contents", "runs", "selected_line"]):
			# (the sprites, layers and emitters scripts make are not kept: the next run counts their ids from the export's again)
			if p.name != "data" and p.name != "last_sprite_id" and not p.name.begins_with("_"):
				out.append(p.name)
	_props[key] = out
	return out


# ---------------------------------------------------------------------------------------------- writing

## The changes as the file has them (nothing past the export: {})
func snapshot() -> Dictionary:
	var objects := {}
	for key in _pristine:
		var n = _nodes[key].get_ref()
		if n == null:
			continue
		var was: Dictionary = _pristine[key]
		var now := _state(n)
		var diff := {}
		for p in now:
			if not was.has(p) or not _same(was[p], now[p]):
				diff[p] = JSON.from_native(now[p])
		# (a property a script set that the export did not have, taken away again: its default)
		if not diff.is_empty():
			objects[key] = diff
	var values := {}
	for id in _values:
		var now = hz.card_values.get(id)
		if not (now is Dictionary):
			continue
		var was: Dictionary = _values[id]
		var diff := {}
		for k in now:
			if not was.has(k) or not _same(was[k], now[k]):
				diff[str(k)] = JSON.from_native(now[k])
		if not diff.is_empty():
			values[str(id)] = diff
	var out := {}
	if not objects.is_empty():
		out.objects = objects
	if not values.is_empty():
		out.values = values
	if not hz.marked.is_empty() or _kept_marked != null:
		var ids: Array = hz.marked.keys()
		ids.sort()
		out.marked = ids
	return out


static func _same(a: Variant, b: Variant) -> bool:
	return typeof(a) == typeof(b) and a == b


## Writes the changes if there are any new ones: false when they could not be written
func save(even_locked: bool = false) -> bool:
	if not dirty and not even_locked:
		return true
	dirty = false
	_due_since = -1
	if path == "" or hz.stack == null:
		return true
	var locked = hz.stack.get_meta(&"hz_cantmodify", false)
	if not even_locked and (locked is bool and locked or str(locked).to_lower() == "true"):
		return true
	hz.keep_card_values()
	var d := snapshot()
	var text := ""
	if not d.is_empty():
		d.format = FORMAT
		d.fingerprint = str(hz.stack.data.fingerprint)
		text = JSON.stringify(d, "\t", true)
	if text == _last:
		return true
	if text == "":
		DirAccess.remove_absolute(path)
		_last = ""
		return true
	DirAccess.make_dir_recursive_absolute(path.get_base_dir())
	var f := FileAccess.open(path, FileAccess.WRITE)
	if f == null:
		push_warning("HyperZebra: cannot keep the stack's changes in " + path)
		return false
	f.store_string(text)
	f.close()
	_last = text
	return true


## A turn of the runtime with nothing running (idle: the card has an idle handler, which keeps the game running): the
## changes written a second after they come, every 10 seconds while idle handlers keep running
func tick(idle: bool) -> void:
	if not dirty:
		return
	var now := Time.get_ticks_msec()
	if _due_since < 0:
		_due_since = now
		return
	if now - _due_since < (10000 if idle else 1000):
		return
	save()
