extends Node
## The HyperZebra runtime (the HZ autoload): the card shown and going between cards, the message path, values and chunks
## as HyperZebra has them, the parts' properties, dialogs, visual effects and sound. The GDScript HyperZebra makes from
## a stack's scripts calls these (GODOT-INTEROP-SPEC-ja.md §7-§8).

const VERSION := "1"

## A handler gives PASS back for "pass": the message goes on along the path
var PASS := RefCounted.new()
## … and STOP when everything stops (exit to HyperCard, an error)
var STOP := RefCounted.new()
var _UNHANDLED := RefCounted.new()

var stack: HZStack
## The card shown and where it is in the stack
var this_card: HZCard
var card_index := -1
## Cards made so far (card id → HZCard): a card keeps what changed on it, as on HyperCard
var cards := {}
## Background id → the one HZBackground its cards share
var shared_bg := {}
## Card id → this card's texts of the background's fields (field id) and highlights of its buttons ("h" + id)
var card_values := {}
var history: Array[int] = []
var globals := {}
var props := {"itemdelimiter": ",", "numberformat": "0.######", "lockscreen": false, "lockmessages": false, "cursor": "", "userlevel": 5,
	# (HyperCard's painting and editing properties, as a new HyperCard has them)
	"linesize": 1, "polysides": 4, "brush": 8, "filled": false, "centered": false, "multiple": false, "multispace": 1,
	"pattern": 12, "grid": false, "textarrows": false, "powerkeys": false, "blindtyping": false, "editbkgnd": false,
	"longwindowtitles": false, "scripttextfont": "", "scripttextsize": 12, "dragspeed": 0, "textsize": 12, "lockrecent": false,
	"language": "English", "usermodify": false, "suspended": false, "stacksinuse": "",
	# (HyperZebra's TUtil.compatibilityProperties: HyperCard's defaults)
	"printmargins": "0,0,0,0", "printtextalign": "left", "printtextfont": "Geneva", "printtextheight": 16, "printtextsize": 10,
	"printtextstyle": "plain", "soundchannel": 1, "playloudness": 100, "dialingtime": 30, "dialingvolume": 3, "textalign": "left", "textheight": 16,
	"environment": "development", "scriptinglanguage": "HyperTalk", "debugger": false, "reporttemplates": "",
	"scripteditor": false, "tracedelay": 0, "randomseed": "0"}
var result: Variant = ""

var _busy := 0
## The handlers running now: each one's object and its message, one after the other (_dispatch)
var _running: Array = []
## Deleted while a handler of theirs ran: freed when it has ended (free_node)
var _leaving: Array[Node] = []
var _queue: Array = []
var _frame_start := 0
## the frame a loop that only computes began (tick): nothing on the screen has changed since
var _quiet_frame := -1
## the part or 3D node pressed, and the one the pointer is over
var _down_on = null
var _hover = null
var _click := Vector2.ZERO
var _effects: Array = []
var _layer: CanvasLayer
var _frozen: TextureRect
var _msg: PanelContainer
var _headless := DisplayServer.get_name() == "headless"
var _msg_line: LineEdit
var _rng := HZRandom.new()
var _warned := {}
var _ja := false
## The interpreter: do, value, and the lines not made into GDScript
var talk: HZTalk
## open file, read, write, URL "file:…" and get URL (hz_files.gd)
var files: HZFiles
## The player's changes kept in user:// (HyperCard's autosave)
var changes: HZChanges
## Marked cards (their ids)
var marked := {}
## The menus scripts see (HZMenus) and the windows' places and visibility (window name lower case → {loc, visible})
var menus_model: HZMenus
var _windows := {}
## The game objects (GODOT-INTEROP-SPEC-ja.md §5.5): the loop, the input, the sprites, the save data
var game: HZGame
## the fingers and the touch controls (INPUT-TOUCH-PWA-SPEC-ja.md §4)
var touch: HZTouch
## The numbers of the game over the card (the stack's showStats)
var stats: HZStats
## The sprite layer of the card shown (it draws the sprites, tile layers and particles)
var _view: HZSpriteView
## The card's 3D (its background's space and its own, over the background's picture: GODOT-INTEROP-SPEC-ja.md §6)
var view3d: HZView3D
## The stack's look of its 3D (look3D, exposure3D …: HZLook3D)
var look3d := HZLook3D.new()
## The sound channels and what plays on them (play, HZChannels: SOUND-MIXER-SPEC-ja.md)
var channels: HZChannels
## The sounds played at 3D nodes (play … at model3D …)
var sound3d: HZSound3D
## The 3D physics of the card shown (Godot's bodies for the nodes, the triggers)
var physics3d: HZPhysics3D
## The stack's timelines and card animations (HZTimelines: GODOT-INTEROP-SPEC-ja.md §5.6)
var timelines: HZTimelines
## The tweens going on (tween the loc of … to … in … seconds: TWEEN-SPEC-ja.md)
var tweens: HZTweens
## The sprites that walk by themselves (walk2D: PATHFINDING-2D-SPEC-ja.md)
var walks: HZWalk2D
## The objects' state machines (STATE-MACHINE-SPEC-ja.md §7)
var states: HZStates
## The dialogue going on (start dialogue "Gate": DIALOGUE-SPEC-ja.md)
var dialogue: HZDialogue
## The 3D look as a timeline playing has it now (EXPOSURE3D …), or null: the stack's own (look3d)
var drawn_look3d: HZLook3D = null
## The display effects drawn on the card shown (HZEffects: the effects properties, a timeline's amounts)
var drawn_effects: HZEffects


func _ready() -> void:
	talk = HZTalk.new(self)
	timelines = HZTimelines.new(self)
	tweens = HZTweens.new(self)
	walks = HZWalk2D.new(self)
	states = HZStates.new(self)
	dialogue = HZDialogue.new(self)
	drawn_effects = HZEffects.new(self)
	files = HZFiles.new(self)
	changes = HZChanges.new(self)
	game = HZGame.new(self)
	add_child(game)
	_view = HZSpriteView.new()
	view3d = HZView3D.new()
	channels = HZChannels.new(self)
	channels.name = "SoundChannels"
	add_child(channels)
	sound3d = HZSound3D.new(self)
	add_child(sound3d)
	physics3d = HZPhysics3D.new()
	physics3d.name = "Physics3D"
	add_child(physics3d)
	set_language(OS.get_locale_language())
	_layer = CanvasLayer.new()
	_layer.layer = 100
	add_child(_layer)
	touch = HZTouch.new(self)
	_layer.add_child(touch)
	stats = HZStats.new(self)
	_layer.add_child(stats)


## The cards and backgrounds not shown (out of the tree, kept for going back to them) go with the stack
func _exit_tree() -> void:
	if changes != null and stack != null and is_instance_valid(stack):
		dialogue.leave()
		# (the tweens are over, at their last values, before the stack's changes are kept: TWEEN-SPEC-ja.md §5)
		tweens.leave(null)
		walks.leave(null, true)
		changes.save()
	if files != null:
		files.close_all()
	for n in cards.values() + shared_bg.values():
		if n != null and is_instance_valid(n) and not n.is_inside_tree():
			n.free()
	for n in _leaving:
		n.free()
	_leaving.clear()
	# (the sprite layer when no card holds it: no stack opened, or the cards freed above took it with them)
	if _view != null and is_instance_valid(_view) and _view.get_parent() == null:
		_view.free()
	if view3d != null and is_instance_valid(view3d) and view3d.get_parent() == null:
		view3d.free()
	HZWalk3D.clear()
	HZFollow3D.clear()
	# (the 3D models' scenes kept to copy: out of the tree, they would be left at exit)
	HZGlb3D.clear()
	HZPresets3D.clear()
	cards.clear()
	shared_bg.clear()
	stack = null
	this_card = null


## The game is put away or quits: the changes are written now
func _notification(what: int) -> void:
	if game != null:
		# (the stack's pauseWhenInactive: HZGame.still)
		if what == NOTIFICATION_APPLICATION_FOCUS_OUT or what == NOTIFICATION_APPLICATION_PAUSED:
			game.in_back = true
		elif what == NOTIFICATION_APPLICATION_FOCUS_IN or what == NOTIFICATION_APPLICATION_RESUMED:
			game.in_back = false
	if what in [NOTIFICATION_WM_CLOSE_REQUEST, NOTIFICATION_APPLICATION_PAUSED, NOTIFICATION_APPLICATION_FOCUS_OUT,
			NOTIFICATION_WM_GO_BACK_REQUEST]:
		if changes != null and stack != null and this_card != null and _busy == 0:
			if tweens.none() and walks.none():
				changes.save()
			else:
				walks.at_rest(func() -> void: tweens.at_rest(changes.save))


func _process(_delta: float) -> void:
	_frame_start = Time.get_ticks_usec()
	var halted := _error_box != null and is_instance_valid(_error_box)
	if not _later.is_empty() and not halted:
		_send_due()
	if not _cooling.is_empty():
		_cool_poll()
	if view3d != null:
		HZWalk3D.poll(view3d)
		HZFollow3D.poll(view3d) # (the cameras that follow, after what they follow: FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
		HZParticles3D.poll(view3d)
	if sound3d != null and view3d != null:
		sound3d.poll(view3d)
	if stack != null and this_card != null:
		# (the timelines' clocks go on while a handler runs, as HyperZebra's animation timer does)
		timelines.tick()
		drawn_effects.tick()
		if dialogue.now != null:
			if halted or _dialogs > 0:
				dialogue.reset_keys() # (what is typed there is not for it)
			else:
				dialogue.look()
	if stack == null or this_card == null or _busy > 0 or halted:
		return
	changes.tick(_handles(this_card, &"idle"))
	while not _queue.is_empty():
		var q = _queue.pop_front()
		# (a timeline's cue is dropped when its run was stopped or sought, or the card changed, by now: post_cue)
		if q.size() > 3 and not q[3].call():
			continue
		if q[0] == null and q[1] == &"tweens":
			# (what tweens had to send while a handler ran: HZTweens._post)
			tweens.run_posted(q[2][0])
		elif q[0] == null and q[1] == &"walks":
			# (what those that walk by themselves had to send while a handler ran: HZWalk2D._post)
			walks.run_posted(q[2][0])
		elif q[0] == null:
			_run_cue(q[2][0])
		else:
			post(q[0], q[1], q[2], true)
		return
	if dialogue.poll():
		return
	touch.sync(this_card)
	if touch.poll(this_card):
		return
	# (each idle starts the card animations set to start at idle, handled or not: AnimationSession.event)
	timelines.event(&"idle", this_card)
	if _down_on != null and is_instance_valid(_down_on) and Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT) and _handles(_down_on, &"mousestilldown"):
		post(_down_on, &"mouseStillDown")
	elif _hover != null and is_instance_valid(_hover) and _hover.is_visible_in_tree() and _handles(_hover, &"mousewithin"):
		post(_hover, &"mouseWithin")
	elif _handles(this_card, &"idle"):
		post(this_card, &"idle")


## The language of the runtime's own texts and of the date formats (as HyperZebra's card window language): "ja" or another
func set_language(tag: String) -> void:
	_ja = tag.begins_with("ja")
	HZDates.japanese = _ja


func _t(en: String, ja: String) -> String:
	return ja if _ja else en


## The stack's own translations (HZLanguages: its Languages/<tag>.po) for Godot's locale
var languages := HZLanguages.new()


func stack_languages() -> HZLanguages:
	languages.load_for(HZLanguages.locale_tag())
	return languages


## A name as shown (a button's, a dialog button's): its translation in the stack's catalog, or itself
func shown_name(s: String) -> String:
	if s == "":
		return s
	var t = stack_languages().lookup(s)
	return s if t == null else t


## A text as shown, line by line (a field's, a dialog's prompt): each line's translation, or the line itself
func shown_lines(s: String) -> String:
	return stack_languages().lines(s)


# ---------------------------------------------------------------------------------------------- the stack and its cards

## The stack's look now this one: the 3D drawn again in it (Scene3DLook.set)
func set_look3d(l: HZLook3D) -> void:
	look3d = l
	if view3d != null:
		view3d.look = l.shading()


func open_stack(s: HZStack) -> void:
	stack = s
	timelines = HZTimelines.new(self)
	drawn_effects = HZEffects.new(self)
	if s.data == null or s.data.card_ids.is_empty():
		push_error("HyperZebra: the stack has no cards")
		return
	get_window().title = s.data.stack_name
	set_look3d(HZLook3D.parse(s.data.look3d))
	HZChunks.japanese_words = s.data.text_encoding == "japanese"
	HZFind.encoding = s.data.text_encoding
	HZFiles.encoding = s.data.text_encoding
	menus_model = HZMenus.new(s.data.menus_json, _ja)
	if s.data.cant_modify:
		s.set_meta(&"hz_cantmodify", true)
	changes.open(files.user_folder())
	changes.made("stack", s)
	var kept_marked = changes.kept_marked()
	if kept_marked is Array:
		for id in kept_marked:
			marked[int(id)] = true
	_busy += 1
	_show(0, false)
	await _pre_open(&"preOpenStack")
	await _pre_open(&"preOpenBackground")
	await _pre_open(&"preOpenCard")
	await _system(this_card, &"openStack")
	await _system(this_card, &"openBackground")
	await _system(this_card, &"openCard")
	_busy -= 1
	_settle()


## A card's node, made the first time (its background node taken out: the cards of a background share one)
func _card_node(i: int) -> HZCard:
	var id: int = stack.data.card_ids[i]
	if cards.has(id):
		return cards[id]
	var scene := load(stack.data.card_scenes[i]) as PackedScene
	var c := scene.instantiate() as HZCard
	var values := {}
	var bg := c.get_node_or_null(^"Background") as HZBackground
	if bg != null:
		_keep_values(bg, values)
		_unown(bg)
		c.remove_child(bg)
		var bid: int = stack.data.card_backgrounds[i]
		if shared_bg.has(bid):
			bg.free()
		else:
			shared_bg[bid] = bg
			changes.made("bg:%d" % bid, bg)
	changes.made("card:%d" % id, c)
	changes.made_values(id, values)
	card_values[id] = values
	cards[id] = c
	return c


## A node taken out of the scene it came in, and its own nodes: no owner (it goes from card to card)
func _unown(n: Node) -> void:
	n.owner = null
	for k in n.get_children(true):
		_unown(k)


## This card's values of the background's parts that are not shared, kept from the background node
func _keep_values(bg: HZBackground, values: Dictionary) -> void:
	for p in bg.get_children():
		# (the window of a dialogue that goes on: its texts are not the card's)
		if p is HZField and not p.shared_text:
			var kept: Dictionary = dialogue.kept(p)
			values[p.hz_id] = kept.get("text", p.text)
			_keep_look(values, p.hz_id, kept.get("runs", p.runs), kept.get("rubies", p.rubies))
		elif p is HZButton and not p.shared_hilite:
			values["h%d" % p.hz_id] = dialogue.kept(p).get("hilite", p.hilite)


## The styles and readings of a background field's text on a card ("r" and the field's id), once it has had any
static func _keep_look(values: Dictionary, id: int, runs: Array, rubies: Array) -> void:
	var key := "r%d" % id
	if values.has(key) or not runs.is_empty() or not rubies.is_empty():
		values[key] = [runs.duplicate(true), rubies.duplicate(true)]


## What a script does (what: a call on the field) to a background field's text, styles and readings on a card not shown
func _on_card_field(obj: Dictionary, what: Callable) -> void:
	var values := values_of_card(int(obj.card))
	var id: int = obj.part.hz_id
	var f := HZField.new()
	var look: Array = values.get("r%d" % id, [[], []])
	f.set_all(str(values.get(id, "")), look[0], look[1])
	what.call(f)
	values[id] = f.text
	_keep_look(values, id, f.runs, f.rubies)
	f.free()


## Is an object a background field on a card not shown (its text is the card's, not the node's)?
static func _is_card_field(obj: Variant) -> bool:
	return obj is Dictionary and obj.has("part") and obj.part is HZField and not obj.part.shared_text


func _give_values(bg: HZBackground, values: Dictionary) -> void:
	for p in bg.get_children():
		if p is HZField and not p.shared_text:
			var look: Array = values.get("r%d" % p.hz_id, [[], []])
			p.set_all(str(values.get(p.hz_id, "")), look[0], look[1])
		elif p is HZButton and not p.shared_hilite:
			p.hilite = bool(values.get("h%d" % p.hz_id, false))


## The texts and highlights of the background's parts on the card shown, kept for it
func keep_card_values() -> void:
	if this_card == null or card_index < 0:
		return
	var bg = shared_bg.get(stack.data.card_backgrounds[card_index])
	if bg != null and bg.get_parent() == this_card:
		_keep_values(bg, card_values[stack.data.card_ids[card_index]])


## The card at i shown in place of the one shown
func _show(i: int, remember: bool) -> void:
	if this_card != null:
		var old_id: int = stack.data.card_ids[card_index]
		var old_bg = shared_bg.get(stack.data.card_backgrounds[card_index])
		# (a dialogue's window is put back before the card is kept; whether it goes on there is looked at later: HZDialogue)
		dialogue.leave_card()
		# (the card's animations stop where they are; its parts get their own places back before they are written)
		timelines.leave_card()
		# (its tweens end at their last value, kept with it; those of a background the next card has go on)
		tweens.leave(old_bg if stack.data.card_backgrounds[card_index] == stack.data.card_backgrounds[i] else null)
		# (its sprites that walk stay where they are, and go on when it is shown again)
		walks.leave(old_bg if stack.data.card_backgrounds[card_index] == stack.data.card_backgrounds[i] else null, false)
		# (HyperCard writes the stack's changes when it leaves a card)
		changes.save()
		if old_bg != null and old_bg.get_parent() == this_card:
			_keep_values(old_bg, card_values[old_id])
			this_card.remove_child(old_bg)
		stack.remove_child(this_card)
		if remember:
			history.append(old_id)
	var c := _card_node(i)
	var bg = shared_bg.get(stack.data.card_backgrounds[i])
	if bg != null:
		if bg.get_parent() != null:
			bg.get_parent().remove_child(bg)
		c.add_child(bg)
		c.move_child(bg, 0)
		_give_values(bg, card_values[stack.data.card_ids[i]])
	stack.add_child(c)
	this_card = c
	card_index = i
	_hover = null
	_down_on = null
	# (what was spawned on the card left goes; the counts and the pause start again; the sprite layer in this card)
	game.follow(c)
	game.place_view(c)
	HZView3D.place(view3d, c, bg, stack.data.card_size)
	# (the parts of a hidden panel hidden before the card is first drawn)
	if timelines._panel_hidden():
		timelines.panel_changed(null)
	drawn_effects.card_shown()


## The background node of the card shown
func background_of(_m: HZMessage = null) -> HZBackground:
	if this_card == null:
		return null
	return this_card.get_node_or_null(^"Background") as HZBackground


func stack_of(_m: HZMessage = null) -> HZStack:
	return stack


## go: to a card (a card as card(), card_at() and the like give it), with a visual effect
## go's card that is not there: no script error, the result says so (HyperCard). going() comes before go's card is looked up
var _quiet_go := false


func going(_m: HZMessage) -> bool:
	_quiet_go = true
	return true


## The card go looks for is not there: true when go asked (the result says so), else false (a script error follows)
func _no_card_for_go() -> bool:
	if not _quiet_go:
		return false
	_quiet_go = false
	result = "No such card"
	return true


func go(m: HZMessage, dest: Variant, e_name: String = "", e_speed: String = "", e_to: String = "") -> void:
	_quiet_go = false
	if m.stopped or dest == null:
		return
	result = ""
	var i := _index(dest)
	if i < 0:
		return
	if e_name != "":
		visual(m, e_name, e_speed, e_to)
	await _go_to(i, not (dest is Dictionary and dest.get("back", false)))


func _go_to(i: int, remember: bool) -> void:
	# (the open field closes first, going to this card too: exitField, then closeCard)
	await close_open_field(true, true)
	if i == card_index:
		_effects.clear()
		return
	var lock: bool = props.lockmessages
	var old_bg: int = stack.data.card_backgrounds[card_index]
	var new_bg: int = stack.data.card_backgrounds[i]
	if not lock:
		await _system(this_card, &"closeCard")
		if old_bg != new_bg:
			await _system(this_card, &"closeBackground")
	var before: Texture2D = null
	var unseen := false
	if not _effects.is_empty() and _frozen == null:
		before = _capture()
		unseen = before == null
	_show(i, remember)
	if before != null:
		await _transition(before, _effects.duplicate())
	elif unseen:
		# (no picture to draw from, as without a window: the effects still take their time)
		await _wait_effects(_effects.duplicate())
	_effects.clear()
	if not lock:
		if old_bg != new_bg:
			await _pre_open(&"preOpenBackground")
			await _system(this_card, &"openBackground")
		await _pre_open(&"preOpenCard")
		await _system(this_card, &"openCard")


func _index(dest: Variant) -> int:
	if dest is Dictionary and dest.has("card"):
		return stack.data.card_ids.find(int(dest.card))
	if dest is HZCard:
		return stack.data.card_ids.find(dest.hz_id)
	return -1


func _card_ref(i: int) -> Dictionary:
	return {"card": stack.data.card_ids[i]}


## A card by its name or number
## card key: a number or a name; named (a quoted literal in the script): a name only (card "28" is the card named 28)
func card(m: HZMessage, key: Variant, named: bool = false, named_or_value: bool = false) -> Variant:
	if m.stopped:
		return null
	var d := stack.data
	if _is_number(key) and not named:
		var n := int(to_num(m, key))
		if n >= 1 and n <= d.card_ids.size():
			return _card_ref(n - 1)
	else:
		var name := str_of(key).to_lower()
		for i in d.card_names.size():
			if d.card_names[i].to_lower() == name:
				return _card_ref(i)
		# a long id or name: card id 2817 of stack "…", card "Probe" of stack "…"
		var found = _find_card(m, "key", key, null)
		if found != null:
			return found
		if named_or_value:
			found = card_of_value(m, key)
			if found != null:
				return found
	if not _no_card_for_go():
		_error(m, _t("No such card: ", "そのカードはありません: ") + str_of(key))
	return null


func card_id(m: HZMessage, id: Variant) -> Variant:
	if m.stopped:
		return null
	var i := stack.data.card_ids.find(int(to_num(m, id)))
	if i < 0:
		if not _no_card_for_go():
			_error(m, _t("No such card: id ", "そのカードはありません: id ") + str_of(id))
		return null
	return _card_ref(i)


## next, prev, first, last, this, any, middle, back, or a number (the second card…)
func card_at(m: HZMessage, which: StringName) -> Variant:
	if m.stopped:
		return null
	var n := stack.data.card_ids.size()
	match which:
		&"next":
			return _card_ref((card_index + 1) % n)
		&"prev":
			return _card_ref((card_index - 1 + n) % n)
		&"first":
			return _card_ref(0)
		&"last":
			return _card_ref(n - 1)
		&"this":
			return _card_ref(card_index)
		&"any":
			return _card_ref(_rng.randi_range(0, n - 1))
		&"middle":
			return _card_ref(n / 2)
		&"back":
			if history.is_empty():
				return _card_ref(card_index)
			var id: int = history.pop_back()
			var r := _card_ref(stack.data.card_ids.find(id))
			r["back"] = true
			return r
		_:
			var k := int(str(which))
			if k >= 1 and k <= n:
				return _card_ref(k - 1)
	if not _no_card_for_go():
		_error(m, _t("No such card", "カードがありません"))
	return null


## The first card of a background (by its id, or its name or number)
func background_card(m: HZMessage, by: StringName, key: Variant) -> Variant:
	var bid := _background_id(m, by, key)
	if bid == null:
		return null
	var i := stack.data.card_backgrounds.find(int(bid))
	return _card_ref(i) if i >= 0 else null


func _background_id(m: HZMessage, by: StringName, key: Variant) -> Variant:
	if m.stopped:
		return null
	var d := stack.data
	if by == &"id":
		var id := int(to_num(m, key))
		if d.background_ids.has(id):
			return id
	elif _is_number(key):
		var n := int(to_num(m, key))
		if n >= 1 and n <= d.background_ids.size():
			return d.background_ids[n - 1]
	else:
		var name := str_of(key).to_lower()
		for i in d.background_names.size():
			if d.background_names[i].to_lower() == name:
				return d.background_ids[i]
	_error(m, _t("No such background: ", "その背景はありません: ") + str_of(key))
	return null


func background(m: HZMessage, by: StringName, key: Variant) -> Variant:
	var bid = _background_id(m, by, key)
	if bid == null:
		return null
	if int(bid) == stack.data.card_backgrounds[card_index]:
		return background_of(m)
	return {"background": int(bid)}


# ---------------------------------------------------------------------------------------------- messages

## The objects a message sent to obj goes through: a part, the card shown, its background, the stack
func _path(obj: Variant) -> Array:
	if obj is HZPart:
		# (a part of a panel: its panel before the card, OPanel; each one's shared behavior right after it,
		# TTalk.receiveInBehavior: button → its behavior → panel → its behavior → card)
		var pn := panel_of(obj)
		if pn != null:
			return [obj, game.behavior_of(obj), pn, game.behavior_of(pn), this_card, background_of(), stack]
		return [obj, game.behavior_of(obj), this_card, background_of(), stack]
	if obj is HZPanel:
		return [obj, game.behavior_of(obj), this_card, background_of(), stack]
	if obj is HZSprite:
		# (sprite → its template2D's script → its owner: a card's sprite goes on to the card, a background's to the background)
		var o := (obj as HZSprite).owner_layer()
		if o is HZBackground:
			return [obj, game.template_of(obj), o, stack]
		return [obj, game.template_of(obj), this_card, background_of(), stack]
	if obj is HZCard:
		var bg = background_of() if obj == this_card else null
		return [obj, bg, stack]
	if obj is HZNode3D:
		# (a node → its template3D's script → the nodes it is in (each with its template's) → the card → its background → the
		# stack: 3D-BASIC-SPEC-ja.md §4.4, §8; TTalk's BehaviorCode after the object)
		var out := [obj]
		var t3 := game.template_of(obj)
		if t3 != null:
			out.append(t3)
		var up := (obj as HZNode3D).parent_node()
		while up != null:
			out.append(up)
			var tu := game.template_of(up)
			if tu != null:
				out.append(tu)
			up = up.parent_node()
		var w3 := (obj as HZNode3D).world()
		if w3 != null and w3.is_window():
			out.append(w3.window_shape) # (a scene3D window's node: then its window, TTalk's path through the owner)
		out.append_array([this_card, background_of(), stack])
		return out
	if obj is HZBackground:
		return [obj, stack]
	if obj is HZStack:
		return [obj]
	if obj is Dictionary and obj.has("card"):
		return [stack]
	return [this_card, background_of(), stack]


## Does something on obj's path handle the message (lower case name)
func _handles(obj: Object, lower: StringName) -> bool:
	var f := "on_" + str(lower)
	for o in _path(obj):
		if _has_handler(o, f):
			return true
	return false


## The script a game set while it ran (set the script of …), or null: it takes the place of the exported one
func _script_text(o: Object) -> Variant:
	if o != null and o.has_meta(&"hz_script_text"):
		return o.get_meta(&"hz_script_text")
	return null


## Has the object a handler ("on_name"/"fn_name"): in the script set while the game runs, else the exported one
func _has_handler(o: Object, fname: String) -> bool:
	if o == null or not is_instance_valid(o):
		return false
	var t: Variant = _script_text(o)
	if t != null:
		return talk.script_handlers(t).handlers.has(fname)
	return o.has_method(fname)


## The built-in commands some script has a handler for (on go, on answer…): from the export, and the scripts set while
## the game runs
var _caught_commands: Variant = null
## The user function calls made while a taken built-in command's params are read ([name, args, value]), and those its
## built-in, run after a handler passed it, takes back instead of calling again
var _call_record: Variant = null
var _call_replay: Variant = null
## How the params of a taken built-in command write an object: the form of the last name read (0 its name, 1 short, 2 long)
var name_form := 0


## May a script handler in the path take this built-in command first (on go, on answer…)?
func catches(m: HZMessage, name: StringName) -> bool:
	if m.stopped:
		return false
	if _caught_commands == null:
		_caught_commands = {}
		for w in stack.data.caught_commands:
			_caught_commands[w] = true
	if not _caught_commands.has(str(name)):
		return false
	var fname := "on_" + str(name)
	for o in _path(m.me):
		if _has_handler(o, fname):
			return true
	return false


## The clipboard's text where the display has none (headless)
var _clipboard := ""


## put x into the clipboard
func set_clipboard(v: Variant) -> void:
	_clipboard = str_of(v)
	if DisplayServer.has_feature(DisplayServer.FEATURE_CLIPBOARD):
		DisplayServer.clipboard_set(_clipboard)


## Set for the next statement the interpreter runs: send … to HyperCard runs the built-in command past the handlers
var _past_handlers := false


## send <command> to HyperCard: the built-in command itself, past every handler of the same name (HyperZebra; JokerSystem's
## JkKillClip, Cannons and Castles' on choose / send params() to HyperCard)
func send_to_hypercard(m: HZMessage, text: Variant, locals: Variant = null, globals: Array = []) -> void:
	var s := str_of(text).strip_edges()
	if m.stopped or s == "":
		return
	_past_handlers = true
	await talk.run(m, s, locals if locals is Dictionary else {}, globals)
	_past_handlers = false


## A built-in command sent up the message path first, with the params HyperZebra gives it: true when a handler took it
## (did not pass), false when the command is to run
func caught(m: HZMessage, src: String, locals: Dictionary, globals: Array = []) -> bool:
	# (the function calls made for the params: a handler that passes gets the command run with these results, HyperZebra's
	# funcRecord: on put … pass put and put bump() into x call bump once)
	var outer_record: Variant = _call_record
	_call_record = []
	_call_replay = null
	var made: Array = await HZCommandMessage.new().build(self, talk, m, src, locals, globals)
	var calls: Array = _call_record
	_call_record = outer_record
	if m.stopped:
		return true
	var cm := HZMessage.new(StringName(made[0]), made[1], m.me, m.me)
	cm.params_text = made[2]
	var r = await _dispatch(cm, _path(m.me), "on_" + str(made[0]).to_lower())
	if cm.stopped:
		m.stopped = true
		return true
	if is_same(r, _UNHANDLED):
		_call_replay = calls if not calls.is_empty() else null
		return false
	result = r if r != null else ""
	return true


## After a built-in command a handler passed: its calls are not given again
func end_replay() -> void:
	_call_replay = null


## Through the path: the first handler that does not pass gives the value back (_UNHANDLED: nobody did)
## (m is made for this call by every caller: the first handler of the object that is m.me gets m itself, no copy)
func _dispatch(m: HZMessage, path: Array, fname: String) -> Variant:
	changes.dirty = true
	var fresh := true
	if stack != _oxt_for and stack != null and stack.data != null:
		_oxt_for = stack
		_oxt_is = stack.data.oxt_origin
	var owner: Object = null
	for o in path:
		# (_has_handler, without a call for each object on the path)
		if o == null or not is_instance_valid(o):
			continue
		if not (o is HZTemplate):
			owner = o
		var own: Variant = o.get_meta(&"hz_script_text") if o.has_meta(&"hz_script_text") else null
		if own != null:
			if not talk.script_handlers(own).handlers.has(fname):
				continue
		elif not o.has_method(fname):
			continue
		# (a behavior's script — a template2D's, a template3D's — runs for the object before it on the path: me is that object,
		# as TTalk.receiveInBehavior)
		var me_o: Object = owner if o is HZTemplate and owner != null else o
		var hm: HZMessage = m
		if not fresh or me_o != m.me:
			hm = HZMessage.new(m.name, m.args, me_o, m.target)
			hm.params_text = m.params_text
		fresh = false
		hm.is_function = fname.begins_with("fn_")
		_busy += 1
		# (OpenXTalk: the itemDelimiter belongs to the handler, a comma at its start and the caller's again at its end, as
		# TTalk.ReceiveMessage for a stack of OXT origin)
		var own_delimiter: bool = stack != null and stack == _oxt_for and _oxt_is
		var caller_delimiter = props.itemdelimiter
		if own_delimiter:
			props.itemdelimiter = ","
		var t: Variant = _script_text(o)
		var r: Variant = null
		_running.append(o)
		_running.append(hm)
		if t != null:
			r = await talk.run_script_handler(hm, t, fname)
		else:
			r = await o.call(fname, hm)
		if is_same(_running.back(), hm):
			_running.resize(_running.size() - 2)
		else:
			# (another handler that waits began after this one)
			var at := _running.rfind(hm)
			_running.remove_at(at)
			_running.remove_at(at - 1)
		if not _leaving.is_empty():
			_free_left()
		if own_delimiter:
			props.itemdelimiter = caller_delimiter
		_busy -= 1
		if hm.stopped:
			m.stopped = true
			return STOP
		if is_same(r, PASS):
			continue
		return r
	return _UNHANDLED


## Frees a node a script deleted, out of the tree already. While a handler of it (or of something in it) runs, or one it is the
## target of, it waits for that handler's end: Godot never goes on with a function of a freed object, and whoever waits for it
## (the click that ran it) would wait for ever
func free_node(n: Node) -> void:
	if _in_handler(n):
		if not _leaving.has(n):
			_leaving.append(n)
	else:
		n.queue_free()


## Whether a script deleted it (it is freed at the frame's end, or when its handler has ended)
func is_leaving(n: Node) -> bool:
	return n.is_queued_for_deletion() or _leaving.has(n)


func _in_handler(n: Node) -> bool:
	for x in _running:
		for o in [x.me, x.target] if x is HZMessage else [x]:
			if o == n or o is Node and n.is_ancestor_of(o):
				return true
	return false


func _free_left() -> void:
	for n in _leaving.duplicate():
		if not _in_handler(n):
			_leaving.erase(n)
			n.queue_free()


## The stack _oxt_is was read of (_dispatch: whether the stack is of OpenXTalk origin, read once)
var _oxt_for: Object = null
var _oxt_is := false


## A message the runtime sends (openCard, mouseUp…): handled or not, no error; the timelines set to start on it start
## first (TTalk.receiveEvent: AnimationSession.event)
func _system(target: Object, name: StringName, args: Array = []) -> void:
	if timelines != null:
		timelines.event(name, target)
	var m := HZMessage.new(name, args, target, target)
	var r = await _dispatch(m, _path(target), "on_" + str(name).to_lower())
	if is_same(r, _UNHANDLED):
		await _builtin(m, str(name).to_lower(), args)


## OpenXTalk preOpenStack / preOpenBackground / preOpenCard: only to a handler of that name on the card's path,
## and nothing takes one passed on (TTalk.sendPreOpen)
func _pre_open(name: StringName) -> void:
	var m := HZMessage.new(name, [], this_card, this_card)
	await _dispatch(m, _path(this_card), "on_" + str(name).to_lower())


## The messages sent to come later (send … in n seconds): [due µs, id, target, name, params]
var _later: Array = []
var _later_id := 0


## A message that goes to its object in secs seconds, its parameters as given (TTalk.sendLater); its id
func send_later(to: Variant, name: String, params: Array, secs: float) -> int:
	var target: Variant = to
	if to is Dictionary and to.has("part"):
		target = to.part
	elif to is Dictionary and to.has("card"):
		var ci := card_index_of(to)
		target = this_card if ci == card_index else (_card_node(ci) if ci >= 0 else null)
	elif to is Dictionary and to.has("background"):
		target = background_node(int(to.background))
	elif not (to is Object):
		target = stack
	_later_id += 1
	_later.append([Time.get_ticks_usec() + int(maxf(secs, 0.0) * 1e6), _later_id, target, StringName(name), params])
	return _later_id


## cancel <id>: the message of that send does not go; cancel all: none of them
func cancel_later(id: String) -> void:
	if id.strip_edges().to_lower() == "all":
		_later.clear()
	else:
		_later = _later.filter(func(e): return str(e[1]) != id.strip_edges())


## The messages due now go, in the order they fell due
func _send_due() -> void:
	var now := Time.get_ticks_usec()
	var due: Array = []
	var rest: Array = []
	for e in _later:
		(due if e[0] <= now else rest).append(e)
	if due.is_empty():
		return
	_later = rest
	due.sort_custom(func(a, b): return a[0] < b[0] or (a[0] == b[0] and a[1] < b[1]))
	for e in due:
		# (is_instance_valid first: `is` on an object freed since the send is itself an error)
		if is_instance_valid(e[2]):
			_post_later(e[2], e[3], e[4])


## A message from the player (a click, a key): waits while a handler runs, as HyperCard does
## (again: it waited in the queue)
func post(target: Object, name: StringName, args: Array = [], again: bool = false) -> void:
	if target == null or not is_instance_valid(target):
		return
	# (a click while a dialogue's window shows)
	if not again and dialogue.takes(target, name):
		return
	if _busy > 0:
		if name != &"idle" and name != &"mouseWithin" and name != &"mouseStillDown":
			_queue.append([target, name, args])
		return
	# (a button waiting after a press takes no clicks; a click's mouseUp starts its wait: Cooldowns)
	if target is HZButton and name in _CLICKS:
		if target.cool_until >= 0 and game.clock < target.cool_until:
			return
		if (name == &"mouseUp" or name == &"mouseDoubleClick") and target.cooldown > 0:
			cool_start(target, target.cooldown)
	# (the handlers' own 8 ms before a long loop lets a frame be drawn count from here: tick)
	_frame_start = Time.get_ticks_usec()
	_busy += 1
	var guard := name == &"errorDialog"
	if guard:
		_in_error_dialog = true
	await _system(target, name, args)
	if guard:
		_in_error_dialog = false
	_busy -= 1
	_settle()


## A timeline's cue for the player's queue (TTalk.queueTimelineCue): a message to target, or with target null a card
## switch's command (args [command]) run on the card shown; valid says by then whether it still goes
func post_cue(valid: Callable, target: Object, name: StringName, args: Array) -> void:
	_queue.append([target, name, args, valid])


## A timeline's card switch: its lines (visual effect …, go to card id …) run on the card shown
func _run_cue(command: String) -> void:
	if this_card == null:
		return
	var m := HZMessage.new(&"", [], this_card, this_card)
	_busy += 1
	for line in command.split("\n"):
		await run(m, line, {})
	# (an effect the go did not use is not kept for the next go)
	_effects.clear()
	_busy -= 1
	_settle()


## The player's clicks a waiting button does not take (Cooldowns.isClick)
const _CLICKS := [&"mouseDown", &"mouseStillDown", &"mouseUp", &"mouseDoubleClick", &"mouseRelease"]
## The buttons waiting after a press (Cooldowns: 3D-RPG-SAMPLE-SPEC-ja.md §4.5)
var _cooling: Array = []


## The button waits so many seconds from now on the game clock (0 or less: not at all, and no cooldownEnd; Cooldowns.start)
func cool_start(b: HZButton, secs: float) -> void:
	if secs <= 0:
		b.cool_until = -1.0
		_cooling.erase(b)
	else:
		b.cool_start = game.clock
		b.cool_until = game.clock + maxf(1e-9, secs)
		if not _cooling.has(b):
			_cooling.append(b)
	b.queue_redraw()


## Seconds left of a button's wait (0: none)
func cool_left(b: HZButton) -> float:
	return 0.0 if b.cool_until < 0 else maxf(0.0, b.cool_until - game.clock)


## The waits that are over end (cooldownEnd to each); the others' shadows are drawn again (Cooldowns.poll)
func _cool_poll() -> void:
	var ended: Array = []
	for i in range(_cooling.size() - 1, -1, -1):
		var b = _cooling[i]
		if not is_instance_valid(b) or b.cool_until < 0:
			_cooling.remove_at(i)
			continue
		if game.clock >= b.cool_until:
			_cooling.remove_at(i)
			b.cool_until = -1.0
			ended.append(b)
		b.queue_redraw()
	for b in ended:
		_post_later(b, &"cooldownEnd", [])


## A shape's colour from a script (OShape.color): null for none (empty, "none"); black, white, red, green, blue, yellow, gray,
## transparent; r,g,b[,a] of 0-255; #RGB, #RRGGBB, #AARRGGBB; a number; one it cannot read is black
static func _shape_color(v: String) -> Variant:
	var t := v.strip_edges()
	if t.is_empty() or t.to_lower() == "none":
		return null
	match t.to_lower():
		"black":
			return Color.BLACK
		"white":
			return Color.WHITE
		"red":
			return Color8(255, 0, 0)
		"green":
			return Color8(0, 255, 0)
		"blue":
			return Color8(0, 0, 255)
		"yellow":
			return Color8(255, 255, 0)
		"gray", "grey":
			return Color8(128, 128, 128)
		"transparent":
			return Color(0, 0, 0, 0)
	if t.find(",") > 0:
		var p := t.split(",")
		if p.size() == 3 or p.size() == 4:
			var c := [0, 0, 0, 255]
			for i in p.size():
				if not p[i].strip_edges().is_valid_int():
					return Color.BLACK
				c[i] = clampi(p[i].strip_edges().to_int(), 0, 255)
			return Color8(c[0], c[1], c[2], c[3])
	if t.begins_with("#"):
		var h := t.substr(1)
		if not h.is_valid_hex_number():
			return Color.BLACK
		if h.length() == 3:
			return Color8(("0x" + h[0] + h[0]).hex_to_int(), ("0x" + h[1] + h[1]).hex_to_int(), ("0x" + h[2] + h[2]).hex_to_int())
		if h.length() == 6:
			var n := ("0x" + h).hex_to_int()
			return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255)
		if h.length() == 8:
			var n := ("0x" + h).hex_to_int()
			return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255, (n >> 24) & 255)
	if t.is_valid_int():
		var n := t.to_int()
		return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255)
	return Color.BLACK


## #AARRGGBB, as HyperZebra writes a shape's colour; "none" for none
static func _shape_hex(c: Variant) -> String:
	if c == null:
		return "none"
	var k: Color = c
	return "#%02X%02X%02X%02X" % [k.a8, k.r8, k.g8, k.b8]


## A number as a shape's properties give one (ShapeFilterPanel.num): whole, or 4 places with the trailing zeros dropped
static func _shape_num(v: float) -> String:
	if absf(v - roundf(v)) < 1e-9:
		return str(int(roundf(v)))
	var t := "%.4f" % v
	while t.ends_with("0"):
		t = t.substr(0, t.length() - 1)
	return t


## A shape's property (TUtil.getProperty for an OShape, then OShape.scriptProperty), or null when it is none of these
## OpenXTalk: what a graphic keeps of a text look set on it (not drawn), TUtil
const OXT_SHAPE_TEXT_PROPS := ["textalign", "textsize", "textfont", "textstyle", "textheight", "label", "showname"]


func _shape_prop(s: HZShape, p: String) -> Variant:
	if p in OXT_SHAPE_TEXT_PROPS and s.has_meta("hz_" + p) and _oxt():
		return s.get_meta("hz_" + p)
	match p:
		"backcolor", "backgroundcolor":
			p = "fill"
		"forecolor", "foregroundcolor":
			p = "stroke"
	match p:
		"blendlevel":
			return str(100 - int(round(s.shape_opacity * 100)))
		"text":
			return s.shape_text
		"path":
			return s.path
		"fill":
			# (no fill: exported and set as all 0)
			return _shape_hex(s.fill if s.fill != Color(0, 0, 0, 0) else null)
		"stroke":
			return _shape_hex(s.stroke if s.stroke != Color(0, 0, 0, 0) else null)
		"strokewidth":
			# (Java's Float.toString)
			return str(s.stroke_width) if s.stroke_width != roundf(s.stroke_width) else str(int(s.stroke_width)) + ".0"
		"opacity":
			return str(int(round(s.shape_opacity * 100)))
		"blendingmode":
			return "copy" if s.blending_mode == "" else s.blending_mode
		"rotation":
			return _shape_num(s.rotation_degrees_hz)
		"kind":
			return s.kind
		"style":
			# (OpenXTalk: the graphic's style, the name set the style takes; TUtil)
			if _oxt():
				match s.kind:
					"rectangle":
						return "roundrect" if s.radius > 0 else "rectangle"
					"ellipse":
						return "oval"
					"regularPolygon":
						return "regular"
					"bezier", "freehand":
						return "curve"
				return s.kind
		"filled":
			# (OpenXTalk: whether it is filled, and its lineSize: what set filled / set the lineSize give it; TUtil)
			return "false" if s.fill.a == 0.0 else "true"
		"linesize":
			return str(int(roundf(s.stroke_width)))
		"textfont":
			return s.text_font if s.text_font != "" else "SansSerif"
		"textsize":
			return str(s.text_size)
		"textstyle":
			return "bold" if s.text_style.to_lower().contains("bold") else "plain"
		"sides", "polysides":
			return str(s.sides)
		"roundradius":
			return _shape_num(s.radius)
		"gradientstart":
			return _shape_hex(s.gradient_start) if s.gradient else "none"
		"gradientend":
			return _shape_hex(s.gradient_end) if s.gradient else "none"
		"gradienttype":
			return "none" if not s.gradient else ("radial" if s.gradient_radial else "linear")
		"outlinewidth":
			return "0" if s.outline_widths.is_empty() else _shape_num(s.outline_widths[0])
		"outlinecolor":
			return "none" if s.outline_colors.is_empty() else _shape_hex(s.outline_colors[0])
		"shadowoffset":
			return "0,0" if s.shadows.size() < 4 else _shape_num(s.shadows[0]) + "," + _shape_num(s.shadows[1])
		"shadowwidth":
			return "0" if s.shadows.size() < 4 else _shape_num(s.shadows[3])
		"shadowblur":
			return "0" if s.shadows.size() < 4 else _shape_num(s.shadows[2])
		"shadowcolor":
			return "none" if s.shadow_colors.is_empty() else _shape_hex(s.shadow_colors[0])
		"gradientangle":
			return _shape_num(rad_to_deg(atan2(s.gradient_to.y - s.gradient_from.y, s.gradient_to.x - s.gradient_from.x)))
		"gradientpoints":
			return "%s,%s,%s,%s" % [_shape_num(s.gradient_from.x), _shape_num(s.gradient_from.y), _shape_num(s.gradient_to.x), _shape_num(s.gradient_to.y)]
		"outlines":
			var o := PackedStringArray()
			for i in mini(s.outline_widths.size(), s.outline_colors.size()):
				o.append(_shape_num(s.outline_widths[i]) + "," + _shape_hex(s.outline_colors[i]))
			return "\n".join(o)
		"shadows":
			var o := PackedStringArray()
			for i in mini(s.shadows.size() / 4, s.shadow_colors.size()):
				o.append("%s,%s,%s,%s,%s" % [_shape_num(s.shadows[i * 4]), _shape_num(s.shadows[i * 4 + 1]), _shape_num(s.shadows[i * 4 + 3]),
					_shape_num(s.shadows[i * 4 + 2]), _shape_hex(s.shadow_colors[i])])
			return "\n".join(o)
	return null


## Sets a shape's property as HyperZebra does (TUtil.setPropertyNow for an OShape, OShape.setScriptProperty); false when it is
## none of these. A text shape takes its lettering's natural size when its text, font, size or style is set (fitText).
## set the points of a graphic (OpenXTalk): one "x,y" a line (or x1,y1,x2,y2… on one), on the card; the shape's box becomes
## theirs and its path is relative to it, closed for a polygon (TUtil's)
func _set_points(m: HZMessage, s: HZShape, v: String) -> void:
	var text := v.strip_edges()
	var nums_re := RegEx.create_from_string("^-?[\\d.]+(\\s*,\\s*-?[\\d.]+){3,}$")
	if nums_re.search(text) != null:
		var nums := text.split(",")
		if nums.size() % 2 == 0:
			var lines := PackedStringArray()
			for k in range(0, nums.size(), 2):
				lines.append(nums[k].strip_edges() + "," + nums[k + 1].strip_edges())
			text = "\n".join(lines)
	var pts: Array[Vector2] = []
	for line in text.replace("\r", "\n").split("\n", false):
		if line.strip_edges() == "":
			continue
		var xy := line.split(",")
		if xy.size() != 2:
			_error(m, _t("Coordinates are required here", "ここには座標が要ります"))
			return
		if not xy[0].strip_edges().is_valid_float() or not xy[1].strip_edges().is_valid_float():
			_error(m, _t("A number is required here", "ここには数値が要ります"))
			return
		pts.append(Vector2(xy[0].strip_edges().to_float(), xy[1].strip_edges().to_float()))
	if pts.size() < 2:
		_error(m, _t("A graphic needs at least two points", "グラフィックには点が2つ以上要ります"))
		return
	var lo := pts[0]
	var hi := pts[0]
	for pt in pts:
		lo = lo.min(pt)
		hi = hi.max(pt)
	var path := ""
	for k in pts.size():
		path += ("M " if k == 0 else " L ") + HZTimelines._java_double(pts[k].x - lo.x) + "," + HZTimelines._java_double(pts[k].y - lo.y)
	if s.kind.to_lower() == "polygon":
		path += " Z"
	s.path = path
	s.size = Vector2(maxf(1, ceilf(hi.x - lo.x)), maxf(1, ceilf(hi.y - lo.y)))
	s.position = Vector2(floorf(lo.x), floorf(lo.y))


func _set_shape_prop(m: HZMessage, s: HZShape, p: String, v: String) -> bool:
	match p:
		"backcolor", "backgroundcolor":
			p = "fill"
		"forecolor", "foregroundcolor":
			p = "stroke"
	var t := v.strip_edges()
	if _oxt() and p in OXT_SHAPE_TEXT_PROPS:
		# (OpenXTalk: a graphic's own text look, kept for the script, not drawn: TUtil)
		s.set_meta("hz_" + p, v)
		return true
	match p:
		"style":
			# (OpenXTalk: the graphic's style, its kind: TUtil, OShape.setKind; a path kind keeps the path it has)
			var k: String = {"rectangle": "rectangle", "rect": "rectangle", "roundrect": "rectangle", "roundrectangle": "rectangle",
				"oval": "ellipse", "ellipse": "ellipse", "circle": "ellipse", "line": "line", "polygon": "polygon", "regular": "regularPolygon",
				"regularpolygon": "regularPolygon", "curve": "bezier", "bezier": "bezier"}.get(t.to_lower(), "")
			if k == "":
				_error(m, _t("Cannot understand this style", "そのスタイルはわかりません"))
				return true
			if t.to_lower() in ["rectangle", "rect"]:
				s.radius = 0
			elif t.to_lower() in ["roundrect", "roundrectangle"]:
				s.radius = maxf(1, minf(s.size.x, s.size.y) / 8.0)
			if k != s.kind:
				if k in ["rectangle", "ellipse", "regularPolygon"]:
					s.path = ""
				s.kind = k
		"filled":
			if truth(m, t):
				if s.fill == Color(0, 0, 0, 0):
					s.fill = Color(192 / 255.0, 192 / 255.0, 192 / 255.0)
			else:
				s.fill = Color(0, 0, 0, 0)
		"showborder":
			if truth(m, t):
				if s.stroke == Color(0, 0, 0, 0):
					s.stroke = Color.BLACK
			else:
				s.stroke = Color(0, 0, 0, 0)
		"linesize":
			if not _is_number(t):
				_error(m, _t("Specify a number for %s" % p, "%sには数値を指定してください" % p))
				return true
			s.stroke_width = maxf(0, int(t.to_float()))
		"text":
			if s.kind.to_lower() != "text":
				_error(m, _t("text can only be set on text shapes", "textはテキストシェイプにのみ設定できます"))
				return true
			s.shape_text = v
			_fit_text(s)
		"path":
			if v == s.path and s.kind == "bezier":
				return true
			s.path = v
			s.kind = "bezier"
		"points":
			_set_points(m, s, v)
		"rotation":
			if not t.is_valid_float() or not is_finite(t.to_float()):
				_error(m, _t("rotation requires a number", "rotationには数値が必要です"))
				return true
			var a := fmod(t.to_float(), 360.0)
			if a <= -180:
				a += 360
			if a > 180:
				a -= 360
			s.rotation_degrees_hz = a
		"opacity":
			if not t.is_valid_float():
				_error(m, _t("Specify a number for %s" % p, "%sには数値を指定してください" % p))
				return true
			var n := int(t.to_float())
			if n < 0 or n > 100:
				_error(m, _t("opacity must be between 0 and 100", "opacityは0から100で指定してください"))
				return true
			s.shape_opacity = n / 100.0
		"blendlevel":
			# (OpenXTalk's blendLevel of a graphic: how far it lets through, 100 - its opacity, TUtil.setProperty)
			if not t.is_valid_float():
				_error(m, _t("Specify a number for %s" % p, "%sには数値を指定してください" % p))
				return true
			s.shape_opacity = (100 - clampi(int(t.to_float()), 0, 100)) / 100.0
		"blendingmode":
			# (copy, or a blend over what is under it; blend is the opacity's: TUtil)
			var bm := t.to_lower()
			if not bm in ["copy", "add", "multiply", "screen", "darken", "lighten", "difference"]:
				_error(m, _t("Invalid value for property %s of %s" % ["blendingMode", _short_name(s)],
					"%sのプロパティ%sの値が不正です" % [_short_name(s), "blendingMode"]))
				return true
			s.blending_mode = "" if bm == "copy" else bm
		"fill":
			var c = _shape_color(v)
			s.fill = c if c != null else Color(0, 0, 0, 0)
			s.gradient = false
		"stroke":
			var c = _shape_color(v)
			s.stroke = c if c != null else Color(0, 0, 0, 0)
		"strokewidth":
			if not t.is_valid_float():
				_error(m, _t("strokeWidth requires a number", "strokeWidthには数値が必要です"))
				return true
			s.stroke_width = t.to_float()
		"textfont":
			if t.is_empty():
				_error(m, _t("textFont requires a font name", "textFontにはフォント名が必要です"))
				return true
			s.text_font = "" if t == "SansSerif" else t
			_fit_text(s)
		"textsize":
			if not t.is_valid_float():
				_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
				return true
			if int(t.to_float()) < 1:
				_error(m, _t("textSize must be at least 1", "textSizeは1以上で指定してください"))
				return true
			s.text_size = int(t.to_float())
			_fit_text(s)
		"textstyle":
			var l := t.to_lower()
			var ok := true
			for w in l.split(",", false):
				ok = ok and w.strip_edges() in ["plain", "bold"]
			if not ok:
				_error(m, _t("A shape's textStyle must be bold or plain", "シェイプのtextStyleはboldかplainです"))
				return true
			s.text_style = "bold" if l.contains("bold") else ""
			_fit_text(s)
		"roundradius":
			if not t.is_valid_float():
				_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
				return true
			if t.to_float() < 0:
				_error(m, "roundRadius must not be negative")
				return true
			s.radius = t.to_float()
		"sides", "polysides":
			if not t.is_valid_float():
				_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
				return true
			var n := int(t.to_float())
			if n < 3 or n > 100:
				_error(m, _t("sides must be between 3 and 100", "sidesは3から100で指定してください"))
				return true
			s.sides = n
		"gradientstart", "gradientend":
			var c = _shape_color(v)
			if c == null:
				s.gradient = false
				return true
			if not s.gradient:
				s.gradient_start = s.fill if s.fill.a > 0 else Color.WHITE
				s.gradient_end = Color.BLACK
				s.gradient = true
			if p == "gradientstart":
				s.gradient_start = c
			else:
				s.gradient_end = c
		"gradienttype":
			var l := t.to_lower()
			if l == "none" or l == "":
				s.gradient = false
				return true
			if l != "linear" and l != "radial":
				_error(m, _t("gradientType must be linear, radial or none", "gradientTypeはlinear、radial、noneのどれかです"))
				return true
			var radial := l == "radial"
			var had := s.gradient
			if not had:
				s.gradient_start = s.fill if s.fill.a > 0 else Color.WHITE
				s.gradient_end = Color.BLACK
			# (as Shape Info does: a radial gradient starts at the centre, a linear one runs left to right)
			if not had or radial != s.gradient_radial:
				s.gradient_from = Vector2(0.5, 0.5) if radial else Vector2(0, 0.5)
				s.gradient_to = Vector2(0.5, 0) if radial else Vector2(1, 0.5)
			s.gradient_radial = radial
			s.gradient = true
		"gradientpoints":
			var n := _shape_numbers(m, p, t, 4, 4)
			if n.is_empty():
				return true
			s.gradient_from = Vector2(n[0], n[1])
			s.gradient_to = Vector2(n[2], n[3])
		"gradientangle":
			if not t.is_valid_float():
				_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
				return true
			var r := deg_to_rad(t.to_float())
			var d := Vector2(cos(r) / 2.0, sin(r) / 2.0)
			s.gradient_from = Vector2(0.5, 0.5) - d
			s.gradient_to = Vector2(0.5, 0.5) + d
		"outlinewidth", "outlinecolor":
			# (the first outline, made when there is none: 0 wide, black)
			var w := s.outline_widths.duplicate()
			var cs := s.outline_colors.duplicate()
			if w.is_empty() or cs.is_empty():
				w = PackedFloat32Array([0.0])
				cs = PackedColorArray([Color.BLACK])
			if p == "outlinewidth":
				if not t.is_valid_float():
					_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
					return true
				w[0] = maxf(0, t.to_float())
			else:
				var c = _shape_color(t)
				cs[0] = c if c != null else Color(0, 0, 0, 0)
			s.outline_colors = cs
			s.outline_widths = w
		"shadowoffset", "shadowwidth", "shadowblur", "shadowcolor":
			# (the first shadow, made when there is none: no offset, spread or blur, black at 160)
			var f := s.shadows.duplicate()
			var cs := s.shadow_colors.duplicate()
			if f.size() < 4 or cs.is_empty():
				f = PackedFloat32Array([0.0, 0.0, 0.0, 0.0])
				cs = PackedColorArray([Color8(0, 0, 0, 160)])
			match p:
				"shadowoffset":
					var n := _shape_numbers(m, p, t, 2, 2)
					if n.is_empty():
						return true
					f[0] = n[0]
					f[1] = n[1]
				"shadowcolor":
					var c = _shape_color(t)
					cs[0] = c if c != null else Color(0, 0, 0, 0)
				_:
					if not t.is_valid_float():
						_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
						return true
					f[3 if p == "shadowwidth" else 2] = maxf(0, t.to_float())
			s.shadow_colors = cs
			s.shadows = f
		"outlines":
			# (OShape: each line "width,color", one item or two; the colour one item: a name or #hex)
			var w := PackedFloat32Array()
			var cs := PackedColorArray()
			for line in v.split("\n", false):
				if line.strip_edges().is_empty():
					continue
				var it := line.split(",")
				if it.size() < 1 or it.size() > 2:
					_error(m, _t("Each outlines line must be \"width,color\"", "outlinesの各行は「太さ,色」です"))
					return true
				if not it[0].strip_edges().is_valid_float():
					_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
					return true
				w.append(maxf(0, it[0].strip_edges().to_float()))
				var c = _shape_color(it[1]) if it.size() > 1 else Color.BLACK
				cs.append(c if c != null else Color(0, 0, 0, 0))
			s.outline_colors = cs
			s.outline_widths = w
		"shadows":
			# (OShape: each line "x,y,width,blur,color", two items to five)
			var f := PackedFloat32Array()
			var cs := PackedColorArray()
			for line in v.split("\n", false):
				if line.strip_edges().is_empty():
					continue
				var it := line.split(",")
				if it.size() < 2 or it.size() > 5:
					_error(m, _t("Each shadows line must be \"x,y,width,blur,color\"", "shadowsの各行は「横,縦,太さ,ぼかし,色」です"))
					return true
				var n := []
				for k in mini(4, it.size()):
					if not it[k].strip_edges().is_valid_float():
						_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
						return true
					n.append(it[k].strip_edges().to_float())
				f.append_array([n[0], n[1], maxf(0, n[3]) if n.size() > 3 else 0.0, maxf(0, n[2]) if n.size() > 2 else 0.0])
				var c = _shape_color(it[4]) if it.size() > 4 else Color8(0, 0, 0, 160)
				cs.append(c if c != null else Color(0, 0, 0, 0))
			s.shadow_colors = cs
			s.shadows = f
		_:
			return false
	return true


## min to max numbers of a shape property, one item each (OShape.numbers); empty after an error
func _shape_numbers(m: HZMessage, p: String, t: String, lo: int, hi: int) -> Array:
	var it := t.split(",")
	if it.size() < lo or it.size() > hi:
		_error(m, _t("%s requires %d numbers" % [p, hi], "%sには%dつの数値が必要です" % [p, hi]))
		return []
	var n := []
	for x in it:
		if not x.strip_edges().is_valid_float():
			_error(m, _t("%s requires a number" % p, "%sには数値が必要です" % p))
			return []
		n.append(x.strip_edges().to_float())
	return n


## A text shape at its lettering's natural size (UiHost.shapeTextSize: the ink's, rounded up), its top left kept
static func _fit_text(s: HZShape) -> void:
	if s.kind.to_lower() != "text":
		return
	var ink := HZShape._ink(HZDraw.font(s.text_font, "bold" if s.text_style.to_lower().contains("bold") else ""), s.shape_text, maxi(1, s.text_size))
	if ink.size.x > 0 and ink.size.y > 0:
		s.size = Vector2(maxf(1, ceilf(ink.size.x)), maxf(1, ceilf(ink.size.y)))


## A part's colour from a script (TUtil.colorValue): r,g,b of 0-255 (a number over 255: the older 16-bit form, /256), or a
## word: black, white, red, green, blue, yellow, gray, #RGB, #RRGGBB, a number (OShape.color; one it cannot read is black).
## null after the error.
func _part_color(m: HZMessage, v: Variant) -> Variant:
	var t := str_of(v).strip_edges()
	if t != "" and not t.contains(","):
		var w := t.to_lower()
		match w:
			"black":
				return Color.BLACK
			"white":
				return Color.WHITE
			"red":
				return Color8(255, 0, 0)
			"green":
				return Color8(0, 255, 0)
			"blue":
				return Color8(0, 0, 255)
			"yellow":
				return Color8(255, 255, 0)
			"gray", "grey":
				return Color8(128, 128, 128)
		if t.begins_with("#"):
			var h := t.substr(1)
			if h.length() == 3 and h.is_valid_hex_number():
				return Color8(("0x" + h[0] + h[0]).hex_to_int(), ("0x" + h[1] + h[1]).hex_to_int(), ("0x" + h[2] + h[2]).hex_to_int())
			if h.length() == 6 and h.is_valid_hex_number():
				var n := ("0x" + h).hex_to_int()
				return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255)
			if h.length() == 8 and h.is_valid_hex_number():
				var n := ("0x" + h).hex_to_int()
				return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255)
		if t.is_valid_int():
			var n := t.to_int()
			return Color8((n >> 16) & 255, (n >> 8) & 255, n & 255)
		return Color.BLACK
	var p := t.split(",")
	var c: Array = []
	for x in p:
		if not x.strip_edges().is_valid_int():
			break
		c.append(x.strip_edges().to_int())
	if p.size() != 3 or c.size() != 3:
		_error(m, _t("Color must be specified as r,g,b", "色はr,g,bで指定してください"))
		return null
	var most := 0
	for x in c:
		if x < 0 or x > 65535:
			_error(m, _t("Color components must be between 0 and 255", "色は0から255の範囲で指定してください"))
			return null
		most = maxi(most, x)
	if most > 255:
		return Color8(c[0] / 256, c[1] / 256, c[2] / 256)
	return Color8(c[0], c[1], c[2])


## A number as HyperZebra's OButton.number writes it (a whole one without its point)
static func _whole_or_real(d: float) -> String:
	return str(int(d)) if d == roundf(d) and absf(d) < 1e9 else str(d)


## errorDialog runs: an error in its handlers is printed, not sent again
var _in_error_dialog := false


## A message for the player's queue (it runs when no handler runs)
func _post_later(target: Object, name: StringName, args: Array) -> void:
	if _busy > 0:
		_queue.append([target, name, args])
	else:
		post(target, name, args)


## When no handler runs any more: the screen is unlocked (HyperCard does it at idle) and what a handler set for itself
## goes back (idle_reset)
func _settle() -> void:
	if _busy == 0:
		idle_reset()
	if _busy == 0 and _frozen != null:
		_unfreeze()


## Keep lockErrorDialogs when the handlers end (a test that collects the errors, as HyperZebra's errorDialogForTest)
var keep_error_lock := false


## The end of all handlers: the numberFormat, the itemDelimiter and lockMessages (and lockErrorDialogs) as they start
func idle_reset() -> void:
	props.numberformat = "0.######"
	props.itemdelimiter = ","
	props.dragspeed = 0
	props.lockmessages = false
	props.lockscreen = false
	_locks = 0
	if not keep_error_lock:
		props.lockerrordialogs = false


## A command of a script that is not built in: sent along the path from the object whose script runs
func command(m: HZMessage, name: StringName, args: Array) -> Variant:
	if m.stopped:
		return null
	var cm := HZMessage.new(name, args, m.me, m.me)
	var lower := str(name).to_lower()
	# (a message a script sends starts what a timeline starts on it too: mouseUp, openCard … TTalk.ReceiveMessage;
	# HZTimelines.event looks at no other message)
	if lower == "mouseup" or lower == "opencard" or lower == "openstack" or lower == "idle":
		timelines.event(name, m.me)
	var r = await _dispatch(cm, _path(m.me), "on_" + lower)
	if cm.stopped:
		m.stopped = true
		return STOP
	if is_same(r, _UNHANDLED):
		if not await _builtin(cm, lower, args):
			_error(m, _t("Can't understand ", "わかりません: ") + str(name))
		return null
	result = r if r != null else ""
	return r


## A function of a script (name(…)): its value
func call_function(m: HZMessage, name: StringName, args: Array) -> Variant:
	if m.stopped:
		return ""
	if _call_replay != null:
		# (a built-in command a handler passed: the calls made for its params are not made again)
		for i in (_call_replay as Array).size():
			var e: Array = _call_replay[i]
			if str(e[0]).to_lower() == str(name).to_lower() and _same_values(e[1], args):
				(_call_replay as Array).remove_at(i)
				return e[2]
	var v: Variant = await _call_function(m, name, args)
	if _call_record != null:
		(_call_record as Array).append([name, args.duplicate(), v])
	return v


func _same_values(a: Array, b: Array) -> bool:
	if a.size() != b.size():
		return false
	for i in a.size():
		if str_of(a[i]) != str_of(b[i]):
			return false
	return true


func _call_function(m: HZMessage, name: StringName, args: Array) -> Variant:
	var cm := HZMessage.new(name, args, m.me, m.me)
	cm.is_function = true
	var r = await _dispatch(cm, _path(m.me), "fn_" + str(name).to_lower())
	if cm.stopped:
		m.stopped = true
		return ""
	if is_same(r, _UNHANDLED) and _is_game_function(str(name).to_lower()):
		# (the game's functions come after the stack's own handlers, as HyperZebra's SpriteWords)
		return game_fn(m, str(name).to_lower(), args)
	if is_same(r, _UNHANDLED) and HZWords3D.handles(str(name).to_lower()):
		return words3d_fn(m, str(name).to_lower(), args)
	if is_same(r, _UNHANDLED) and HZData.handles(str(name).to_lower()):
		return _data_fn(m, str(name).to_lower(), args)
	if is_same(r, _UNHANDLED):
		_error(m, _t("No such function: ", "その関数はありません: ") + str(name))
		return ""
	# (a function handler leaves the result empty, as HyperCard)
	result = ""
	return r if r != null else ""


## One of the functions for data (HZData)
func _data_fn(m: HZMessage, lower: String, args: Array) -> Variant:
	var v = HZData.run(self, lower, args)
	if v == null:
		_error(m, _t(HZData.err[0], HZData.err[1]))
		return ""
	return v


## send "name values" to an object (the values: numbers, quoted texts, words)
func send(m: HZMessage, to: Variant, text: Variant, args: Variant = null, locals: Variant = null, globals: Array = []) -> void:
	if m.stopped or to == null:
		return
	var s := str_of(text).strip_edges()
	var name := s
	var values: Array = []
	var sp := s.find(" ")
	if sp > 0:
		name = s.substr(0, sp)
		if args == null:
			for v in _split_top(s.substr(sp + 1)):
				# (each value an expression read with the sender's variables: send "double n" gives n's value)
				if locals is Dictionary:
					values.append(await talk.value_text(m, v, locals, globals))
					if m.stopped:
						return
				else:
					values.append(_literal(v))
	if args != null:
		values = args
	var target: Object = to if to is Object else stack
	var path: Array = []
	if to is Dictionary and to.has("part"):
		target = to.part
	elif to is Dictionary and to.has("card"):
		# a card not shown: its node, its background's, the stack (HyperCard sends to it where it is)
		var ci := card_index_of(to)
		if ci == card_index:
			target = this_card
		elif ci >= 0:
			target = _card_node(ci)
			path = [target, background_node(int(stack.data.card_backgrounds[ci])), stack]
	elif to is Dictionary and to.has("background"):
		target = background_node(int(to.background))
	if path.is_empty():
		path = _path(target)
	var sm := HZMessage.new(StringName(name), values, target, target)
	timelines.event(StringName(name), target)
	var r = await _dispatch(sm, path, "on_" + name.to_lower())
	if sm.stopped:
		m.stopped = true
		return
	if is_same(r, _UNHANDLED):
		if not await _builtin(sm, name.to_lower(), values) and locals is Dictionary:
			# a built-in command that no handler takes runs as the sender: its me, its target, its variables (HyperZebra's
			# reading of HyperCard J-2.3: send "set the hilite of me to true" to btn 1 hilites the sender)
			var st: Array = talk.parse_statement(s)
			if not str(st[0]) in ["cmd", "bad", "nop"]:
				await talk.run(m, s, locals, globals)
	else:
		# (the value a handler returns is the result, as after a command)
		result = r if r != null else ""


func _split_top(s: String) -> Array:
	var out: Array = []
	var cur := ""
	var q := false
	for ch in s:
		if ch == "\"":
			q = not q
		if ch == "," and not q:
			out.append(cur.strip_edges())
			cur = ""
		else:
			cur += ch
	if cur.strip_edges() != "" or not out.is_empty():
		out.append(cur.strip_edges())
	return out


func _literal(v: String) -> Variant:
	if v.length() >= 2 and v.begins_with("\"") and v.ends_with("\""):
		return v.substr(1, v.length() - 2)
	return v


## HyperCard's own behaviour at the end of the path; false: not one of its messages
func _builtin(m: HZMessage, lower: String, args: Array) -> bool:
	match lower:
		"resume":
			# (HyperCard's resume: nothing more; resume game is this message with "game": SPRITE-GAMELOOP-SPEC-ja.md §5.3)
			if args.size() == 1 and str_of(args[0]).strip_edges().to_lower() == "game":
				await game.set_paused(false)
			return true
		"tabkey":
			await tab_to_next_field()
			return true
		"enterinfield":
			await close_open_field(true, true)
			return true
		"returninfield":
			if not _sel.is_empty() and node_of(_sel.obj) is HZField:
				var was := _open_field
				put_selection(m, "\n", "into")
				if was != null and node_of(_sel.obj) == was:
					_open_edited = true
			return true
		"arrowkey":
			var dir := str_of(args[0] if args.size() > 0 else "").to_lower()
			var to: Variant = null
			match dir:
				"left":
					to = card_at(m, &"prev")
				"right":
					to = card_at(m, &"next")
				"down":
					to = card_at(m, &"back")
			if to != null:
				await _go_to(_index(to), dir != "down")
			return true
		"domenu":
			var raw := str_of(args[0] if args.size() > 0 else "")
			var in_menu := str_of(args[1]) if args.size() > 1 else ""
			# an item with a menu message (put … with menuMsg, a script's menu): its message runs
			var picked: Variant = menus_model.find_item(raw, in_menu)
			if picked != null and str(picked.msg) != "":
				# (as typed into the message box: its variables are globals)
				await do_text(m, picked.msg, {}, ["*"])
				return true
			var item := raw.to_lower().strip_edges()
			match item:
				"next", "next card":
					await _go_to(_index(card_at(m, &"next")), true)
				"prev", "previous", "prev card", "previous card":
					await _go_to(_index(card_at(m, &"prev")), true)
				"first", "first card":
					await _go_to(_index(card_at(m, &"first")), true)
				"last", "last card":
					await _go_to(_index(card_at(m, &"last")), true)
				"back":
					await _go_to(_index(card_at(m, &"back")), false)
				"quit hypercard", "quit hyperzebra", "quit":
					get_tree().quit()
				_:
					_warn("doMenu " + item, _t("doMenu \"%s\" does nothing in Godot yet", "doMenu \"%s\" は Godot ではまだ何もしません") % item)
			return true
	return lower in QUIET


## HyperCard's messages that do nothing when no script handles them
const QUIET := ["tabkey", "returnkey", "enterkey", "functionkey", "returninfield", "enterinfield", "commandkeydown", "controlkey",
	"help", "keydown", "tabkeyinfield", "mousedown", "mouseup", "mousestilldown", "mouseenter", "mouseleave", "mousewithin",
	"mousedoubleclick", "idle", "opencard", "closecard", "openbackground", "closebackground", "openstack", "closestack", "startup",
	"resume", "suspend", "openfield", "closefield", "exitfield", "newcard", "deletecard", "newbutton", "newfield", "newbackground",
	"quit"]


func mouse_event(obj: Control, event: InputEvent) -> void:
	changes.dirty = true
	if event is InputEventMouseMotion and _oxt():
		_mouse_move(obj)
	if event is InputEventMouseMotion and (obj is HZCard or obj is HZBackground):
		if this_card != null and Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
			HZFollow3D.look_drag(this_card.get_local_mouse_position()) # (a camera that follows turned by the drag: §3.3)
		_hover_3d()
		return
	if not (event is InputEventMouseButton) or event.button_index != MOUSE_BUTTON_LEFT:
		return
	var b := event as InputEventMouseButton
	if obj is HZButton and not obj.enabled:
		obj.accept_event()
		return
	var to: Node = obj
	var board_loc: Variant = null
	if obj is HZCard or obj is HZBackground:
		# (a click on the card's 3D: the node under it, remembered for clickNode3D; none: the card. A part put in the 3D space
		# takes it at the point of its rect the ray hits, Part3DPlace)
		var h := _pick3d(this_card.get_local_mouse_position() if this_card != null else b.position)
		if b.pressed and view3d != null and view3d.visible:
			view3d.note_click(h)
		if not h.is_empty():
			to = h.part if h.has("part") else h.node
			board_loc = h.get("loc")
	if not b.pressed and this_card != null and HZFollow3D.look_release(this_card.get_local_mouse_position()):
		_down_on = null # (a drag that turned a camera that follows: no mouseUp, FOLLOW-CAMERA-3D-SPEC-ja.md §3.3)
		obj.accept_event()
		return
	if b.pressed and this_card != null and (to is HZNode3D or to is HZCard or to is HZBackground):
		HZFollow3D.look_press(this_card.get_local_mouse_position()) # (a drag may turn a camera that follows: §3.3)
	if b.pressed:
		_down_on = to
		_click = board_loc if board_loc != null else (this_card.get_local_mouse_position() if this_card != null else b.position)
		_note_click(to)
		if to is HZButton and to.auto_hilite and to.style_name() != "checkbox" and to.style_name() != "radio":
			to.hilite = true
		post(to, &"mouseDown")
		if b.double_click:
			post(to, &"mouseDoubleClick")
	elif to is HZNode3D or _down_on is HZNode3D:
		if _down_on == to:
			post(to, &"mouseUp")
		_down_on = null
	elif (obj is HZCard or obj is HZBackground) and is_instance_valid(_down_on) and _down_on is HZPart and HZPlace3D.of(_down_on) != null:
		# (a part on a board: let go over it is the ray hitting it again)
		_let_go(_down_on, to == _down_on)
		_down_on = null
	else:
		if _down_on == obj:
			_let_go(obj, Rect2(Vector2.ZERO, obj.size).has_point(obj.get_local_mouse_position()))
		_down_on = null
	obj.accept_event()


## MetaCard's mouseMove x, y (card coordinates) for a stack from OpenXTalk (MouseMoveMessage): to the part pressed while the
## button is down, else the one under the pointer (the card for none), when its path or the card's has a handler; one still
## waiting takes the newer place
func _mouse_move(obj: Control) -> void:
	if this_card == null:
		return
	var t: Object = obj
	if _down_on != null and is_instance_valid(_down_on) and Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT):
		t = _down_on
	if t is HZBackground or not (t is HZPart or t is HZCard):
		t = this_card
	if not _handles(t, &"mousemove") and not _handles(this_card, &"mousemove"):
		return
	var at := this_card.get_local_mouse_position()
	var args := [int(floor(at.x)), int(floor(at.y))]
	for q in _queue:
		if q[0] == t and q[1] == &"mouseMove":
			q[2] = args
			return
	post(t, &"mouseMove", args)


## The mouse let go of the part it went down on: a button's highlight as HyperCard has it, and mouseUp when over it
func _let_go(obj: Control, inside: bool) -> void:
	if obj is HZButton and obj.auto_hilite:
		var st: String = obj.style_name()
		if st == "checkbox":
			if inside:
				obj.hilite = not obj.hilite
		elif st == "radio" or obj.family != 0:
			if inside:
				_family(obj)
		else:
			obj.hilite = false
	if inside:
		post(obj, &"mouseUp")


## A button of a family (or a radio button) clicked: it is the one highlighted
func _family(b: HZButton) -> void:
	if b.family != 0:
		for p in b.get_parent().get_children():
			if p is HZButton and p != b and p.family == b.family:
				p.hilite = false
	b.hilite = true


func mouse_enter(obj: Control) -> void:
	if _hover is HZNode3D and _hover != obj:
		post(_hover, &"mouseLeave")
	_hover = obj
	post(obj, &"mouseEnter")


## What is under a card point in the card's 3D (HZView3D.pick: the pixel's middle), or {}
func _pick3d(at: Vector2) -> Dictionary:
	if view3d == null or not view3d.visible:
		return {}
	return view3d.pick(floorf(at.x) + 0.5, floorf(at.y) + 0.5)


## The pointer moved over the card: mouseLeave and mouseEnter as it goes from node to node of the card's 3D
func _hover_3d() -> void:
	if this_card == null:
		return
	var h := _pick3d(this_card.get_local_mouse_position())
	var n: Node = h.get("part", h.get("node"))
	var was_3d := is_instance_valid(_hover) and (_hover is HZNode3D or (_hover is HZPart and HZPlace3D.of(_hover) != null))
	if n == _hover or not (n != null or was_3d):
		return
	if was_3d and is_instance_valid(_hover):
		post(_hover, &"mouseLeave")
	_hover = n
	if n != null:
		post(n, &"mouseEnter")


func mouse_leave(obj: Control) -> void:
	if _hover == obj:
		_hover = null
	post(obj, &"mouseLeave")


func key_event(event: InputEvent) -> void:
	changes.dirty = true
	if this_card == null or not (event is InputEventKey) or not event.pressed:
		return
	var k := event as InputEventKey
	var name: StringName = &""
	var args: Array = []
	match k.keycode:
		KEY_LEFT:
			name = &"arrowKey"; args = ["left"]
		KEY_RIGHT:
			name = &"arrowKey"; args = ["right"]
		KEY_UP:
			name = &"arrowKey"; args = ["up"]
		KEY_DOWN:
			name = &"arrowKey"; args = ["down"]
		KEY_TAB:
			name = &"tabKey"
		KEY_ENTER:
			name = &"returnKey"
		KEY_KP_ENTER:
			name = &"enterKey"
		_:
			if k.unicode >= 32:
				name = &"keyDown"; args = [char(k.unicode)]
	if dialogue.takes_key(k):
		get_viewport().set_input_as_handled()
		return
	if name == &"":
		return
	get_viewport().set_input_as_handled()
	post(this_card, name, args)


# ---------------------------------------------------------------------------------------------- values

## A value as HyperZebra writes it (numbers by the numberFormat)
func str_of(v: Variant) -> String:
	match typeof(v):
		TYPE_NIL:
			return ""
		TYPE_STRING:
			return v
		TYPE_STRING_NAME:
			return str(v)
		TYPE_BOOL:
			return "true" if v else "false"
		TYPE_INT:
			return str(v) if props.numberformat == "0.######" else _format(float(v))
		TYPE_FLOAT:
			return _format(v)
		TYPE_ARRAY:
			return ",".join(PackedStringArray((v as Array).map(func(x: Variant) -> String: return str_of(x))))
		TYPE_DICTIONARY:
			return JSON.stringify(v)
	if v is Object and v != null:
		return _name_of(v, "")
	return str(v)


## A number as text by the numberFormat, as HyperZebra writes it (TTalk.applyNumberFormat: the JDK's DecimalFormat on
## the shortest decimal, a tie in its digits settled by the exact value; below 1 the minus sign takes the zero: "-.5")
func _format(f: float) -> String:
	if is_nan(f):
		return "NAN"
	if is_inf(f):
		return "INF" if f > 0 else "-INF"
	var fmt: String = str(props.numberformat)
	if fmt == "0.######":
		if f == floor(f) and absf(f) < 1e15 and not (f == 0.0 and 1.0 / f < 0):
			return str(int(f))
		if absf(f) < 1099511.0:
			return _text6(f)
	return _sign_takes_zero(_decimal_format(fmt, f), fmt)


## The default numberFormat's text of |d| < 1099511 (TalkNumbers.text): 6 decimals, ties to even on the exact value
static func _text6(d: float) -> String:
	var u := _round6(d)
	var minus := d < 0 or (d == 0.0 and 1.0 / d < 0)
	u = absi(u)
	var whole := u / 1000000
	var frac := u % 1000000
	if frac == 0:
		return ("-" if minus else "") + str(whole)
	var s := "-" if minus else ""
	if whole != 0 or not minus:
		s += str(whole)
	var digits := str(frac + 1000000).substr(1)
	while digits.ends_with("0"):
		digits = digits.substr(0, digits.length() - 1)
	return s + "." + digits


static func _round6(d: float) -> int:
	var p := d * 1e6
	var lo := floorf(p)
	if p - lo != 0.5:
		return int(_rint(p))
	var hi := d * 134217729.0
	hi = hi - (hi - d)
	var err := (hi * 1e6 - p) + (d - hi) * 1e6
	return int(lo + 1 if err > 0 or (err == 0 and floorf(lo * 0.5) * 2 != lo) else lo)


## Rounded to a whole number, a half to the even one (Math.rint)
static func _rint(x: float) -> float:
	var f := floorf(x)
	var diff := x - f
	if diff > 0.5:
		return f + 1
	if diff < 0.5:
		return f
	return f if fmod(f, 2.0) == 0.0 else f + 1


## The shortest decimal that reads back as a (a >= 0): [digits without leading or trailing zeros, the power of ten of the first]
static func _shortest(a: float) -> Array:
	var t := String.num_scientific(a)
	var e := 0
	var at := t.findn("e")
	if at >= 0:
		e = t.substr(at + 1).to_int()
		t = t.substr(0, at)
	var dot := t.find(".")
	var ip := t if dot < 0 else t.substr(0, dot)
	var fp := "" if dot < 0 else t.substr(dot + 1)
	var digits := ip + fp
	var exp10 := ip.length() - 1 + e
	while digits.begins_with("0") and digits.length() > 1:
		digits = digits.substr(1)
		exp10 -= 1
	while digits.ends_with("0") and digits.length() > 1:
		digits = digits.substr(0, digits.length() - 1)
	return [digits, exp10]


## The JDK's DecimalFormat with a pattern (0, #, a point; text before and after kept) on v
func _decimal_format(fmt: String, v: float) -> String:
	var body_start := -1
	var body_end := -1
	for i in fmt.length():
		if fmt[i] in "0#.,":
			if body_start < 0:
				body_start = i
			body_end = i + 1
	var prefix := "" if body_start < 0 else fmt.substr(0, body_start)
	var suffix := "" if body_end < 0 else fmt.substr(body_end)
	var body := "0" if body_start < 0 else fmt.substr(body_start, body_end - body_start).replace(",", "")
	var dot := body.find(".")
	var ipat := body if dot < 0 else body.substr(0, dot)
	var fpat := "" if dot < 0 else body.substr(dot + 1)
	var min_int := ipat.count("0")
	var min_frac := fpat.count("0")
	var max_frac := min_frac + fpat.count("#")
	var neg := v < 0 or (v == 0.0 and 1.0 / v < 0)
	var a := absf(v)
	var ip := "0"
	var fp := ""
	if a != 0.0:
		var sd := _shortest(a)
		var digits: String = sd[0]
		var exp10: int = sd[1]
		if exp10 >= 0:
			ip = digits.substr(0, exp10 + 1) if digits.length() > exp10 + 1 else digits + "0".repeat(exp10 + 1 - digits.length())
			fp = digits.substr(exp10 + 1) if digits.length() > exp10 + 1 else ""
		else:
			ip = "0"
			fp = "0".repeat(-exp10 - 1) + digits
		if fp.length() > max_frac:
			var kept := ip + fp.substr(0, max_frac)
			var rest := fp.substr(max_frac)
			var up := false
			if rest[0] > "5":
				up = true
			elif rest[0] == "5":
				if rest.length() > 1:
					up = true
				else:
					# a tie in the digits: the exact value decides (0.35 is 0.34999…: "0.3")
					var c := _exact_vs(a, kept + "5", max_frac + 1)
					up = c > 0 or (c == 0 and int(kept[kept.length() - 1]) % 2 == 1)
			if up:
				kept = _increment(kept)
			var il := kept.length() - max_frac
			ip = kept.substr(0, il)
			fp = kept.substr(il)
	ip = ip.lstrip("0")
	while ip.length() < min_int:
		ip = "0" + ip
	while fp.length() > min_frac and fp.ends_with("0"):
		fp = fp.substr(0, fp.length() - 1)
	while fp.length() < min_frac:
		fp += "0"
	var out := ip + ("." + fp if fp != "" else "")
	if out == "":
		out = "0"
	return ("-" if neg else "") + prefix + out + suffix


## Compares a with the decimal digits / 10^places exactly: -1, 0, 1 (a * 10^places against the whole number, the
## product's rounding error from Dekker's split)
static func _exact_vs(a: float, digits: String, places: int) -> int:
	if digits.length() > 15 or places > 22:
		return 0
	var t := float(digits.to_int())
	var p10 := pow(10.0, places)
	var p := a * p10
	if p != t:
		return 1 if p > t else -1
	var c := 134217729.0
	var ah := a * c
	ah = ah - (ah - a)
	var al := a - ah
	var bh := p10 * c
	bh = bh - (bh - p10)
	var bl := p10 - bh
	var err := ((ah * bh - p) + ah * bl + al * bh) + al * bl
	return 0 if err == 0 else (1 if err > 0 else -1)


## A string of digits plus one (9 → 10)
static func _increment(d: String) -> String:
	var chars := d.split("")
	var i := chars.size() - 1
	while i >= 0:
		if chars[i] == "9":
			chars[i] = "0"
			i -= 1
		else:
			chars[i] = str(int(chars[i]) + 1)
			return "".join(chars)
	return "1" + "".join(chars)


## HyperCard counts the minus sign in the numberFormat's whole digits: "-0.5" is "-.5" with "0.00", "-0.3" with "00.0"
static func _sign_takes_zero(formatted: String, pattern: String) -> String:
	if not formatted.begins_with("-"):
		return formatted
	var dot := formatted.find(".")
	if dot < 0:
		return formatted
	var ip := formatted.substr(1, dot - 1)
	if ip == "" or ip.lstrip("0") != "":
		return formatted
	var pd := pattern.find(".")
	var pint := pattern if pd < 0 else pattern.substr(0, pd)
	if ip.length() != pint.count("0"):
		return formatted
	return "-" + ip.substr(1) + formatted.substr(dot)


func _is_number(v: Variant) -> bool:
	match typeof(v):
		TYPE_INT, TYPE_FLOAT:
			return true
		TYPE_STRING, TYPE_STRING_NAME:
			# (HyperCard's numbers: digits with a point and a minus sign; no + and no exponent: "1e3", "+3" are texts)
			var s := str(v).strip_edges()
			if s == "":
				return false
			# (digits with a minus sign or none, the commonest: without the walk through the letters)
			if s.is_valid_int() and not s.begins_with("+"):
				return true
			var at := 1 if s.begins_with("-") else 0
			var digits := 0
			var points := 0
			for i in range(at, s.length()):
				var ch := s[i]
				if ch == ".":
					points += 1
				elif ch >= "0" and ch <= "9":
					digits += 1
				else:
					# (INF and NAN are numbers as computed values, not as text: "INF" is a number = false, HyperZebra's isAType)
					return false
			return digits > 0 and points <= 1
	return false


## A number for arithmetic: HyperCard's numbers, and also "+3" and "1e3"
func _is_number_loose(s: String) -> bool:
	if _is_number(s):
		return true
	for ch in s:
		if not (ch in "0123456789.+-eE"):
			return false
	return s.is_valid_float()


## A value as a number (an error when it is not one)
func to_num(m: HZMessage, v: Variant) -> Variant:
	match typeof(v):
		TYPE_INT, TYPE_FLOAT:
			return v
		TYPE_BOOL:
			pass
		_:
			var s := str_of(v).strip_edges()
			# (a whole number of up to 15 digits is itself; a longer one goes the way below)
			if s.length() < 16 and s.is_valid_int():
				return s.to_int()
			if _is_number_loose(s):
				var f := s.to_float()
				return int(f) if f == floor(f) and absf(f) < 9e15 and not s.contains("e") and not s.contains("E") and not s.contains(".") else f
			if s == "":
				# (empty and blanks count as 0, as in HyperCard: space + 1 is 1, abs(empty) is 0)
				return 0
	if m != null:
		_error(m, _t("Expected a number here: ", "ここには数が要ります: ") + str_of(v))
	return 0


## A number back as a whole number when it is one
func number(f: Variant) -> Variant:
	if typeof(f) == TYPE_FLOAT and f == floor(f) and absf(f) < 9e15:
		return int(f)
	return f


func integer(m: HZMessage, v: Variant) -> int:
	var n = to_num(m, v)
	return int(floor(n)) if n >= 0 else int(ceil(n))


## A whole result of whole numbers: a whole number while it fits 32 bits, else a real (HyperCard)
## A whole number as SANE gives it to a 32-bit integer: NaN and below -2^31 are -2147483648, above 2^31-1 2147483647
## (HyperCard J-2.3: trunc(0/0), round(1/0))
static func _sat32(x: float) -> Variant:
	if is_nan(x) or x < -2147483648.0:
		return -2147483648
	if x > 2147483647.0:
		return 2147483647
	return int(x)


static func _whole(r: int) -> Variant:
	return r if r >= -2147483648 and r <= 2147483647 else float(r)


# Arithmetic and comparisons try numbers first (a script's counters and sums are numbers already): the same answers as
# the way through to_num, without its calls.

func add(m: HZMessage, a: Variant, b: Variant) -> Variant:
	var ta := typeof(a)
	var tb := typeof(b)
	if ta == TYPE_INT and tb == TYPE_INT:
		var r: int = a + b
		return r if r >= -2147483648 and r <= 2147483647 else float(r)
	if (ta == TYPE_FLOAT and (tb == TYPE_FLOAT or tb == TYPE_INT)) or (ta == TYPE_INT and tb == TYPE_FLOAT):
		return a + b
	var x = to_num(m, a)
	var y = to_num(m, b)
	if typeof(x) == TYPE_INT and typeof(y) == TYPE_INT:
		return _whole(x + y)
	return float(x) + float(y)


func sub(m: HZMessage, a: Variant, b: Variant) -> Variant:
	var ta := typeof(a)
	var tb := typeof(b)
	if ta == TYPE_INT and tb == TYPE_INT:
		var r: int = a - b
		return r if r >= -2147483648 and r <= 2147483647 else float(r)
	if (ta == TYPE_FLOAT and (tb == TYPE_FLOAT or tb == TYPE_INT)) or (ta == TYPE_INT and tb == TYPE_FLOAT):
		return a - b
	var x = to_num(m, a)
	var y = to_num(m, b)
	if typeof(x) == TYPE_INT and typeof(y) == TYPE_INT:
		return _whole(x - y)
	return float(x) - float(y)


func mul(m: HZMessage, a: Variant, b: Variant) -> Variant:
	var ta := typeof(a)
	var tb := typeof(b)
	if (ta == TYPE_FLOAT and (tb == TYPE_FLOAT or tb == TYPE_INT)) or (ta == TYPE_INT and tb == TYPE_FLOAT):
		return a * b
	var x = to_num(m, a)
	var y = to_num(m, b)
	if typeof(x) == TYPE_INT and typeof(y) == TYPE_INT:
		if absi(x) < 3037000499 and absi(y) < 3037000499:
			return _whole(x * y)
	return float(x) * float(y)


func div(m: HZMessage, a: Variant, b: Variant) -> Variant:
	var x: float
	var y: float
	var ta := typeof(a)
	var tb := typeof(b)
	if (ta == TYPE_INT or ta == TYPE_FLOAT) and (tb == TYPE_INT or tb == TYPE_FLOAT):
		x = float(a)
		y = float(b)
	else:
		x = float(to_num(m, a))
		y = float(to_num(m, b))
	if y == 0.0:
		return INF if x > 0 else (-INF if x < 0 else NAN)
	return x / y


## div: the whole part of a / b
func idiv(m: HZMessage, a: Variant, b: Variant) -> Variant:
	var x := float(to_num(m, a))
	var y := float(to_num(m, b))
	if y == 0.0:
		return INF if x > 0 else (-INF if x < 0 else NAN)
	var q := x / y
	return _whole(int(floor(q)) if q >= 0 else int(ceil(q)))


## mod: of whole numbers with the sign of a (-7 mod 2 = -1); with a real, HyperCard's (-7.0 mod 2 = 1)
func mod(m: HZMessage, a: Variant, b: Variant) -> Variant:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT:
		return NAN if b == 0 else a % b
	var x = to_num(m, a)
	var y = to_num(m, b)
	if typeof(x) == TYPE_INT and typeof(y) == TYPE_INT:
		if y == 0:
			return NAN
		return x % y
	# (a real: the IEEE remainder, plus b when it is negative: -7.5 mod 2 = 0.5, 7.5 mod -2 = -2.5)
	var fx := float(x)
	var fy := float(y)
	if fy == 0.0:
		return NAN
	# (the remainder exactly, from fmod: 1e20 mod 7 = 2; then the nearest quotient's, IEEE's)
	var r := fmod(fx, fy)
	var half := absf(fy) / 2.0
	if absf(r) > half or (absf(r) == half and int(_rint((fx - r) / fy)) % 2 != 0):
		r -= signf(r) * absf(fy)
	if r < 0:
		r += fy
	elif r == 0:
		r = 0.0
	return r


func power(m: HZMessage, a: Variant, b: Variant) -> Variant:
	return pow(float(to_num(m, a)), float(to_num(m, b)))


func neg(m: HZMessage, a: Variant) -> Variant:
	var x = to_num(m, a)
	return -x


## & (and && with a space); an array or a dictionary as a script writes it ([1, 2]), as HyperZebra joins them
func cat(a: Variant, b: Variant, space: bool = false) -> String:
	# (two texts that are no array or dictionary: as they are)
	if typeof(a) == TYPE_STRING and typeof(b) == TYPE_STRING and not (a as String).begins_with(HZCollection.PREFIX) \
			and not (b as String).begins_with(HZCollection.PREFIX):
		return a + " " + b if space else a + b
	return str_of(HZCollection.display(a)) + (" " if space else "") + str_of(HZCollection.display(b))


## put … after/before: a local never put into (its name as a StringName, as the compiler starts it) starts from empty
func place(old: Variant, prep: StringName, v: Variant) -> String:
	if typeof(old) == TYPE_STRING_NAME:
		old = ""
	# (an array: the value is a new element at its end or start, HyperZebra's collectionPutCommand)
	if HZCollection.is_collection(old):
		var c := HZCollection.for_update(old)
		if not c.is_empty() and c.a:
			if prep == &"before":
				c.items.insert(0, str_of(v))
			else:
				c.items.append(str_of(v))
			return HZCollection.encode(c)
	return str_of(v) + str_of(old) if prep == &"before" else str_of(old) + str_of(v)


func join_items(values: Array) -> String:
	return ",".join(PackedStringArray(values.map(func(x: Variant) -> String: return str_of(x))))


## Comparing as HyperZebra does: as numbers when both are numbers, else as texts without case
func _compare(a: Variant, b: Variant) -> int:
	var x: float
	var y: float
	var ta := typeof(a)
	var tb := typeof(b)
	if (ta == TYPE_INT or ta == TYPE_FLOAT) and (tb == TYPE_INT or tb == TYPE_FLOAT):
		x = float(a)
		y = float(b)
	elif _is_number(a) and _is_number(b):
		x = float(to_num(null, a))
		y = float(to_num(null, b))
	else:
		return compare_text(str_of(a), str_of(b))
	# (NAN is in no order: every comparison with it is false but <>, as SANE's)
	if is_nan(x) or is_nan(y):
		return 2
	return 0 if _nearly_equal(x, y) else (-1 if x < y else 1)


## Two texts compared as HyperZebra's TTalk.compareText: without case; a Japanese stack folds only the one-byte letters A-Z
## (HyperCard J-2.3: "ａ" = "Ａ" and "α" = "Α" are false, "ａ" < "Ａ" is true: sort gives ａａ ＡＡ ｂｂ ＢＢ) and looks at
## the voiced marks only between otherwise equal texts (ぱあ, ばい, はう)
static func compare_text(a: String, b: String) -> int:
	var la := a.to_lower()
	var lb := b.to_lower()
	var c := 0 if la == lb else (-1 if la < lb else 1)
	if HZFind.encoding != "japanese":
		return c
	if c == 0:
		return _wide_case_order(a, b)
	var ua := _unvoiced(a).to_lower()
	var ub := _unvoiced(b).to_lower()
	var base := 0 if ua == ub else (-1 if ua < ub else 1)
	return base if base != 0 else c


## Two texts that differ only in the case of letters: a full-width (two-byte) lower-case letter first, one-byte ones equal
static func _wide_case_order(a: String, b: String) -> int:
	for i in mini(a.length(), b.length()):
		var x := a.unicode_at(i)
		var y := b.unicode_at(i)
		if x == y or (x < 0x80 and y < 0x80):
			continue
		var xs := String.chr(x)
		var ys := String.chr(y)
		var x_lower := xs != xs.to_upper()
		var y_lower := ys != ys.to_upper()
		var x_upper := xs != xs.to_lower()
		var y_upper := ys != ys.to_lower()
		if x_lower and y_upper:
			return -1
		if x_upper and y_lower:
			return 1
	return 0


## The kana a voiced one is made from (ガ → カ, パ → ハ), as Unicode's decomposition
const _VOICED := {12460: 12459, 12462: 12461, 12464: 12463, 12466: 12465, 12468: 12467, 12470: 12469, 12472: 12471,
	12474: 12473, 12476: 12475, 12478: 12477, 12480: 12479, 12482: 12481, 12485: 12484, 12487: 12486, 12489: 12488,
	12496: 12495, 12497: 12495, 12499: 12498, 12500: 12498, 12502: 12501, 12503: 12501, 12505: 12504, 12506: 12504,
	12508: 12507, 12509: 12507, 12532: 12454, 12535: 12527, 12536: 12528, 12537: 12529, 12538: 12530, 12542: 12541}


## か for が, は for ば and ぱ; the marks on their own (ﾞ ﾟ) left out
static func _unvoiced(text: String) -> String:
	var out := ""
	var changed := false
	for i in text.length():
		var c := text.unicode_at(i)
		if c == 0xFF9E or c == 0xFF9F or c == 0x3099 or c == 0x309A:
			changed = true
			continue
		var plain := c
		if c >= 0x3040 and c < 0x30A0:
			plain = int(_VOICED.get(c + 0x60, c + 0x60)) - 0x60
		elif c >= 0x30A0 and c < 0x3100:
			plain = int(_VOICED.get(c, c))
		if plain != c:
			changed = true
		out += String.chr(plain)
	return out if changed else text


## Numbers a few units in the last place apart are equal (HyperCard's 80-bit numbers: 0.1+0.2 = 0.3, 1/3*3 = 1)
static func _nearly_equal(a: float, b: float) -> bool:
	if a == b:
		return true
	if is_inf(a) or is_inf(b) or is_nan(a) or is_nan(b):
		return false
	var size := maxf(absf(a), absf(b))
	var apart := absf(a - b)
	# (4 ulp are less than a 1e-15th of the number: further apart needs no logarithm)
	if apart > size * 1e-15 and size > 1e-290:
		return false
	return apart <= 4.0 * _ulp(size)


static func _ulp(x: float) -> float:
	if x == 0.0:
		return 4.9e-324
	var e := floorf(log(x) / log(2.0))
	if pow(2.0, e) > x:
		e -= 1
	elif pow(2.0, e + 1) <= x:
		e += 1
	return pow(2.0, maxf(e - 52, -1074))


## and, or with both sides worked out (HyperCard J-2.3 evaluates both)
static func both(a: bool, b: bool) -> bool:
	return a and b


static func either(a: bool, b: bool) -> bool:
	return a or b


## Whole numbers below this compare as they are: from about 1e15 neighbours are within 4 ulp, so equal (_nearly_equal)
const _EXACT := 1000000000000000


func eq(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a == b
	return _compare(a, b) == 0


func ne(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a != b
	return _compare(a, b) != 0


## (_compare gives 2 for a NAN: no order)
func lt(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a < b
	return _order(a, b) == -1


func gt(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a > b
	return _order(a, b) == 1


func le(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a <= b
	var c := _order(a, b)
	return c == -1 or c == 0


func ge(a: Variant, b: Variant) -> bool:
	if typeof(a) == TYPE_INT and typeof(b) == TYPE_INT and a < _EXACT and a > -_EXACT and b < _EXACT and b > -_EXACT:
		return a >= b
	var c := _order(a, b)
	return c == 1 or c == 0


## < > <= >=: empty on either side is 0, as HyperZebra compares (0 > empty is false; "a" > empty compares "a" with "0")
func _order(a: Variant, b: Variant) -> int:
	return _compare(0 if _empty_text(a) else a, 0 if _empty_text(b) else b)


static func _empty_text(v: Variant) -> bool:
	return (v is String or v is StringName) and v == ""


## contains / is in: empty is in no text (HyperCard); a Japanese stack folds only A-Z (HyperZebra's containsText)
func contains(a: Variant, b: Variant) -> bool:
	var needle := str_of(b)
	if needle == "":
		return false
	return HZFind.fold(str_of(a)).find(HZFind.fold(needle)) >= 0


## x begins with y, x ends with y (OpenXTalk; TTalk: ignoring case, numbers as numberFormat writes them)
func begins_with(a: Variant, b: Variant, ends: bool) -> bool:
	var x := str_of(a).to_lower()
	var y := str_of(b).to_lower()
	return x.ends_with(y) if ends else x.begins_with(y)


func is_empty(v: Variant) -> bool:
	return str_of(v) == ""


func is_a(v: Variant, type: StringName) -> bool:
	if type == &"array":
		return HZCollection.is_collection(v)
	var s := str_of(v).strip_edges()
	match type:
		&"number":
			# (a computed INF or NAN is a number: (1/0) is a number, HyperCard J-2.3)
			return typeof(v) == TYPE_INT or typeof(v) == TYPE_FLOAT or _is_number(s)
		&"integer":
			return _is_number(s) and s.to_float() == floor(s.to_float())
		&"logical", &"boolean":
			return s.to_lower() == "true" or s.to_lower() == "false"
		&"point":
			var p := s.split(",")
			if p.size() == 2 and _is_number(p[0].strip_edges()) and _is_number(p[1].strip_edges()):
				return true
			return HZTalk.expression_list_count(s) == 2
		&"rect", &"rectangle":
			var p := s.split(",")
			if p.size() == 4 and p.size() == Array(p).filter(func(x: String) -> bool: return _is_number(x.strip_edges())).size():
				return true
			return HZTalk.expression_list_count(s) == 4
		&"array":
			return v is Dictionary
		&"color":
			return Color.html_is_valid(s) or s.split(",").size() == 3
		&"date":
			return HZDates.parse(s) != null
	return false


## A value as true or false (an error when it is neither)
func truth(m: HZMessage, v: Variant) -> bool:
	if typeof(v) == TYPE_BOOL:
		return v
	var s := str_of(v).strip_edges().to_lower()
	if s == "true":
		return true
	if s == "false":
		return false
	# (OpenXTalk reads anything that is not true as false: if sTest then, with sTest empty)
	if stack != null and stack.data != null and stack.data.oxt_origin:
		return false
	_error(m, _t("Expected true or false here: ", "ここには true か false が要ります: ") + str_of(v))
	return false


# ---------------------------------------------------------------------------------------------- chunks

## A chunk number as HZChunks takes it: last, middle, any as their codes, a number cut to a whole one (blank: 0)
func chunk_number(m: HZMessage, v: Variant) -> int:
	if v is StringName:
		match v:
			&"last":
				return -2
			&"middle", &"mid":
				return -3
			&"any":
				return -4
			&"first":
				return 1
	if typeof(v) == TYPE_INT:
		return v
	if typeof(v) == TYPE_FLOAT:
		return int(floor(v))
	var s := str_of(v).strip_edges()
	if s == "":
		return 0
	if not _is_number(s):
		_error(m, _t("An integer is required here", "ここには整数が必要です"))
		return 0
	return int(floor(s.to_float()))


func _idel() -> String:
	return str(props.itemdelimiter)


## Whether the stack was converted from OpenXTalk (origin OXT: OStack.oxtOrigin), where LiveCode's meaning goes
func _oxt() -> bool:
	return stack != null and stack.data != null and stack.data.oxt_origin


## lineOffset / itemOffset / wordOffset(text, in [, skip]) (OpenXTalk, TUtil's): the number of the line, item or word where the
## text first comes (without case), counted from the start after skip of them; 0 when it does not come
func _unit_offset(m: HZMessage, name: String, args: Array) -> int:
	if args.size() < 2:
		_error(m, _t("An argument is required", "引数が要ります"))
		return 0
	var line := name.begins_with("line")
	var word := name.begins_with("word")
	var hay := str_of(args[1])
	var needle := str_of(args[0])
	var skip := 0
	if args.size() > 2 and str_of(args[2]).strip_edges().is_valid_float():
		skip = maxi(0, int(str_of(args[2]).strip_edges().to_float()))
	var pattern := "\\r\\n|\\r|\\n" if line else "\\s+"
	if not line and not word:
		pattern = ""
		for ch in _idel():
			pattern += ("\\" + ch) if ch in "\\^$.|?*+()[]{}" else ch
	var re := RegEx.create_from_string(pattern)
	var starts: Array[int] = []
	var first := 0
	if word:
		while first < hay.length() and hay[first] in " \t\n\r\f\v":
			first += 1
	starts.append(first)
	var at := first
	while re != null and pattern != "":
		var r := re.search(hay, at)
		if r == null or (word and r.get_end() >= hay.length()) or r.get_end() == r.get_start():
			break
		starts.append(r.get_end())
		at = r.get_end()
	var from: int = starts[mini(skip, starts.size() - 1)]
	var idx := -1 if needle == "" else HZFind.fold(hay.substr(from)).find(HZFind.fold(needle))
	var found := 0
	if idx >= 0:
		for k in starts.size():
			if starts[k] <= from + idx:
				found = k + 1
	return found


## char 2 to 3 of v, the last word of v, any item of v (to the same as from: one chunk)
## One chunk whose number is worked out once (it calls a handler: char nextRandom(n) of x)
func chunk1(m: HZMessage, v: Variant, kind: StringName, at: Variant) -> String:
	return chunk(m, v, kind, at, at)


func chunk(m: HZMessage, v: Variant, kind: StringName, from: Variant, to: Variant) -> String:
	if m.stopped:
		return ""
	var one := is_same(from, to)
	var a := chunk_number(m, from)
	var b := a if one else chunk_number(m, to)
	if m.stopped:
		return ""
	if ((a < 0 and not from is StringName) or (not one and b < 0 and not to is StringName)) and _oxt():
		# (OpenXTalk counts negative chunk numbers from the end: char 1 to -2 of x is all but the last character; TTalk.getChunk)
		var count := number_of_chunks(m, v, kind)
		if a < 0 and not from is StringName:
			a = maxi(0, count + a + 1)
		if not one and b < 0 and not to is StringName:
			b = count + b + 1
		if a < 1 or (not one and b < a):
			return ""
		if one:
			b = a
	# (item n of an array: its element, HyperZebra's natural access to a collection)
	if one and kind == &"item" and HZCollection.is_collection(v):
		var c := HZCollection.decode(v)
		if not c.is_empty() and c.a:
			return str(c.items[a - 1]) if a >= 1 and a <= c.items.size() else ""
	# (a whole number is its digits, whatever the numberFormat: line 1 of (the number of cards))
	var text := str(v) if typeof(v) == TYPE_INT else str_of(v)
	return HZChunks.get_chunk(kind, a, b, not one, text, _idel(), _rng)


## A list given as one value whose items may be expressions ("a,b", "r1,r2,r1+80,r2+20"): their values in the handler's
## variables, as HyperCard J-2.3 reads them (max(v), set the rect of b to v); a list of numbers as it is
func items_values(m: HZMessage, v: Variant, locals: Dictionary, globals: Array = []) -> Variant:
	if not (v is String or v is StringName):
		return v
	var s := str(v)
	var plain := true
	for it in s.split(","):
		if it.strip_edges() != "" and not _is_number(it):
			plain = false
			break
	if plain:
		return v
	return await talk._items_values(talk._ctx(m, locals, globals), s)


## A variable's value, empty while it was never put into (&"name" in the generated code)
static func set_or_empty(v: Variant) -> Variant:
	return "" if typeof(v) == TYPE_STRING_NAME else v


## Is line or item from past the end of a text (its delimiter before it is not there: empty text has line 1, "a,b"&return
## an empty line 2)? A chunk put into such a line or item goes there as it is (HyperZebra's TTalk.padsOuterOnly)
func past_end(m: HZMessage, text: Variant, kind: StringName, from: Variant) -> bool:
	if kind != &"line" and kind != &"item":
		return false
	var n := chunk_number(m, from)
	var chunks := str_of(text).count("\n" if kind == &"line" else _idel()) + 1
	return maxi(n, 1) > chunks


## v with a chunk of it put into, after or before
func put_chunk(m: HZMessage, old: Variant, kind: StringName, from: Variant, to: Variant, prep: StringName, value: Variant) -> String:
	if m.stopped:
		return str_of(old)
	# (a variable never put into, &"name" in the generated code, is empty here: HyperZebra, probe E UnsetVars)
	var s := "" if typeof(old) == TYPE_STRING_NAME else str_of(old)
	var one := is_same(from, to)
	var a := chunk_number(m, from)
	var b := a if one else chunk_number(m, to)
	var val := str_of(value)
	if prep != &"into":
		var was := HZChunks.get_chunk(kind, a, b, not one, s, _idel(), _rng)
		val = was + val if prep == &"after" else val + was
	return HZChunks.replace(kind, a, b, val, s, _idel(), _rng)


## v without a chunk of it (delete)
func delete_chunk(m: HZMessage, old: Variant, kind: StringName, from: Variant, to: Variant) -> String:
	if m.stopped:
		return str_of(old)
	var one := is_same(from, to)
	var a := chunk_number(m, from)
	var b := a if one else chunk_number(m, to)
	if ((a < 0 and not from is StringName) or (not one and b < 0 and not to is StringName)) and _oxt() \
			and not (one and kind == &"item" and HZCollection.is_collection(old)):
		# (OpenXTalk counts negative chunk numbers from the end: delete char -2 to -1 of x takes the last two characters, a
		# number before the first deletes nothing; TTalk.chunkFromEnd)
		var count := number_of_chunks(m, old, kind)
		if a < 0 and not from is StringName:
			a = count + a + 1
		if one:
			b = a
		elif b < 0 and not to is StringName:
			b = count + b + 1
		if a < 1 or b < a or a > count:
			return str_of(old)
	# (delete item n of an array: the element; of a dictionary: an error, HyperZebra's collectionDeleteCommand)
	if one and kind == &"item" and HZCollection.is_collection(old):
		var r = delete_element(m, old, true, a)
		return str_of(old) if r == null else r
	return HZChunks.delete(kind, a, b, str_of(old), _idel(), _rng)


## repeat for each: the chunks of v
func chunks(m: HZMessage, v: Variant, kind: StringName) -> Array:
	return HZChunks.each(kind, str_of(v), _idel())


func number_of_chunks(m: HZMessage, v: Variant, kind: StringName) -> int:
	if m.stopped:
		return 0
	# (the number of items of a collection: how many elements it has)
	if kind == &"item" and HZCollection.is_collection(v):
		var c := HZCollection.decode(v)
		if not c.is_empty():
			return HZCollection.size(c)
	return HZChunks.count(kind, str_of(v), _idel())


# ---------------------------------------------------------------------------------------------- arrays and dictionaries

func _collection_error(m: HZMessage) -> void:
	var e: Array = HZCollection.err if not HZCollection.err.is_empty() else ["An array or a dictionary is required", "配列または辞書が必要です"]
	_error(m, _t(e[0], e[1]))


## [a, b, …]
func make_array(values: Array) -> String:
	return HZCollection.encode(HZCollection.new_array(values.map(func(x: Variant) -> String: return str_of(x))))


## {key: value, …}
func make_dictionary(keys: Array, values: Array) -> String:
	var d := HZCollection.new_dictionary()
	for i in keys.size():
		d.entries[str_of(keys[i])] = str_of(values[i])
	return HZCollection.encode(d)


## v[k]: the element (empty when v holds no array or dictionary: an element of an empty variable is empty)
func element(m: HZMessage, v: Variant, key: Variant) -> Variant:
	if m.stopped or not HZCollection.is_collection(v):
		return ""
	var c := HZCollection.decode(v)
	if c.is_empty():
		HZCollection.err = ["Invalid collection data", "コレクションのデータが不正です"]
		_collection_error(m)
		return ""
	var r = HZCollection.get_element(c, HZCollection.element_key(str_of(key)))
	if r == null:
		_collection_error(m)
		return ""
	return r


## put value into|after|before v[k1][k2]…: the new text of v, or null when it failed (an empty variable becomes a
## dictionary, an empty element on the way too; HyperZebra's collectionPutCommand)
func put_element(m: HZMessage, base: Variant, keys: Array, value: Variant, prep: String) -> Variant:
	if m.stopped:
		return null
	var b := "" if typeof(base) == TYPE_STRING_NAME or base == null else str_of(base)
	if not HZCollection.is_collection(b):
		if b != "":
			HZCollection.err = []
			_collection_error(m)
			return null
		b = HZCollection.encode(HZCollection.new_dictionary())
	var ks: Array = keys.map(func(k: Variant) -> String: return HZCollection.element_key(str_of(k)))
	var v := str_of(value)
	if prep != "into":
		var cur: Variant = b
		for k in ks:
			cur = element(m, cur, k)
		if m.stopped:
			return null
		v = str_of(cur) + v if prep == "after" else v + str_of(cur)
	if ks.size() == 1:
		var written = HZCollection.write(b, ks[0], v)
		if written != null:
			return written
	var chain: Array = [HZCollection.for_update(b)]
	for i in ks.size() - 1:
		var existing = HZCollection.get_element(chain[i], ks[i])
		if existing == null or existing == "":
			chain.append(HZCollection.new_dictionary())
		elif HZCollection.is_collection(existing):
			chain.append(HZCollection.for_update(existing))
		else:
			HZCollection.err = []
			_collection_error(m)
			return null
	HZCollection.err = []
	if not HZCollection.put_element(chain[-1], ks[-1], v):
		_collection_error(m)
		return null
	for i in range(chain.size() - 2, -1, -1):
		if not HZCollection.put_element(chain[i], ks[i], HZCollection.encode(chain[i + 1])):
			_collection_error(m)
			return null
	return HZCollection.encode(chain[0])


## delete item n of an array, delete key k of a dictionary: the new text, or null when it failed
func delete_element(m: HZMessage, base: Variant, item: bool, key: Variant) -> Variant:
	var c := HZCollection.for_update(str_of(base))
	if c.is_empty():
		HZCollection.err = []
		_collection_error(m)
		return null
	if item != c.a:
		_error(m, _t("An array is required", "配列が必要です") if item else _t("A dictionary is required", "辞書が必要です"))
		return null
	HZCollection.err = []
	if not HZCollection.delete_element(c, str_of(key)):
		_collection_error(m)
		return null
	return HZCollection.encode(c)


## set the k of a dictionary to v: the new text, or null when base holds no dictionary (the set is an object's then)
func set_key(base: Variant, key: String, v: Variant) -> Variant:
	if not HZCollection.is_collection(base):
		return null
	var c := HZCollection.for_update(base)
	if c.is_empty() or c.a:
		return null
	c.entries[key] = str_of(v)
	return HZCollection.encode(c)


## the keys of v: one a line (an array's are 1…n, empty has none); null when v is neither empty nor a collection
func keys_of(v: Variant) -> Variant:
	var s := str_of(v)
	if s == "":
		return ""
	if not HZCollection.is_collection(s):
		return null
	return "\n".join(PackedStringArray(HZCollection.keys_of(HZCollection.decode(s))))


## the <key> of a dictionary, item n of an array (HyperZebra's natural access): the element, or null when v is no such collection
func natural_element(m: HZMessage, v: Variant, key: String, item: bool) -> Variant:
	if not HZCollection.is_collection(v):
		return null
	var c := HZCollection.decode(v)
	if c.is_empty() or c.a != item:
		return null
	return element(m, v, key)


## repeat for each key k in v: the keys (empty has none)
func each_key(m: HZMessage, v: Variant) -> Array:
	var s := str_of(v)
	if s == "":
		return []
	var c := HZCollection.decode(s)
	if c.is_empty():
		HZCollection.err = []
		_collection_error(m)
		return []
	return HZCollection.keys_of(c)


## repeat for each item in v (its elements, into it) / each key in v (its keys, into key)
func each_element(m: HZMessage, v: Variant, items: bool) -> Array:
	var c := HZCollection.decode(str_of(v))
	if c.is_empty():
		HZCollection.err = []
		_collection_error(m)
		return []
	if items != c.a:
		_error(m, _t("An array is required", "配列が必要です") if items else _t("A dictionary is required", "辞書が必要です"))
		return []
	return (c.items as Array).duplicate() if items else (c.entries as Dictionary).keys()


## the keysDown (LiveCode's, as TUtil.keysDown): the codes of the keys held now, comma separated, empty when none. Arrows
## 65361-65364 (left, up, right, down), Return 65293, Escape 65307, Backspace 65288, Delete 65535, Shift 65505, Control
## 65507, Option/Alt 65513, Command 65511; space 32, letters their lower-case code (97-122), digits 48-57
const _KEYS_DOWN := [[KEY_LEFT, 65361], [KEY_UP, 65362], [KEY_RIGHT, 65363], [KEY_DOWN, 65364], [KEY_ENTER, 65293],
	[KEY_ESCAPE, 65307], [KEY_BACKSPACE, 65288], [KEY_DELETE, 65535], [KEY_SHIFT, 65505], [KEY_CTRL, 65507], [KEY_ALT, 65513],
	[KEY_META, 65511], [KEY_SPACE, 32]]


static func keys_down() -> String:
	var out := PackedStringArray()
	for k in _KEYS_DOWN:
		if Input.is_key_pressed(k[0]) or k[0] == KEY_ENTER and Input.is_key_pressed(KEY_KP_ENTER):
			out.append(str(k[1]))
	for c in range(KEY_A, KEY_Z + 1):
		if Input.is_key_pressed(c):
			out.append(str(c + 32))
	for c in range(KEY_0, KEY_9 + 1):
		if Input.is_key_pressed(c):
			out.append(str(c))
	return ",".join(out)


## format(fmt, args…) (OpenXTalk's, as TUtil's): printf's %d %i %u %s %f %e %g %x %X %o %c %%, with the flags - + space # 0, a
## width and a precision, numbers as Java's String.format writes them; a value that is no number is put as it is
static func format_text(fmt: String, args: Array) -> String:
	var out := ""
	var arg := 0
	var i := 0
	while i < fmt.length():
		var c := fmt[i]
		if c != "%":
			out += c
			i += 1
			continue
		var j := i + 1
		while j < fmt.length() and "-+ #0123456789.".contains(fmt[j]):
			j += 1
		if j >= fmt.length():
			out += fmt.substr(i)
			break
		var conv := fmt[j]
		var spec := fmt.substr(i + 1, j - i - 1)
		i = j + 1
		if conv == "%":
			out += "%"
			continue
		var value: String = args[arg] if arg < args.size() else ""
		arg += 1
		# (the flags, the width and the precision)
		var k := 0
		var flags := ""
		while k < spec.length() and "-+ #0".contains(spec[k]):
			flags += spec[k]
			k += 1
		var rest := spec.substr(k)
		var width := 0
		var prec := -1
		var dot := rest.find(".")
		if dot >= 0:
			width = rest.substr(0, dot).to_int()
			prec = rest.substr(dot + 1).to_int()
		else:
			width = rest.to_int()
		var t := value.strip_edges()
		var numeric := "diuxXoeEfgG".contains(conv)
		if numeric and not t.is_valid_float():
			out += value
			continue
		var body := ""
		var negative := false
		match conv:
			"d", "i", "u":
				var n := int(t.to_float())
				negative = n < 0
				body = str(absi(n))
			"x", "X", "o":
				var n := int(t.to_float())
				negative = n < 0
				body = ("%x" % absi(n)) if conv != "o" else ("%o" % absi(n))
				if conv == "X":
					body = body.to_upper()
				if flags.contains("#"):
					body = ("0x" if conv == "x" else "0X" if conv == "X" else "0") + body
			"f", "e", "E", "g", "G":
				var f := t.to_float()
				negative = f < 0 or (f == 0 and t.begins_with("-"))
				body = _format_real(absf(f), conv, 6 if prec < 0 else prec, flags.contains("#"))
			"c":
				body = value.substr(0, 1)
			_:
				body = value if prec < 0 else value.substr(0, prec)
		if numeric:
			var sign := "-" if negative else "+" if flags.contains("+") else " " if flags.contains(" ") else ""
			if flags.contains("0") and not flags.contains("-") and sign.length() + body.length() < width:
				body = "0".repeat(width - sign.length() - body.length()) + body
			body = sign + body
		if body.length() < width:
			body = body + " ".repeat(width - body.length()) if flags.contains("-") else " ".repeat(width - body.length()) + body
		out += body
	return out


static func _format_real(f: float, conv: String, prec: int, sharp: bool) -> String:
	if is_inf(f):
		return "Infinity"
	if is_nan(f):
		return "NaN"
	match conv:
		"f":
			var s := String.num(f, prec) if prec > 0 else str(int(round(f)))
			if prec > 0 and not s.contains("."):
				s += "."
			if prec > 0:
				s += "0".repeat(prec - (s.length() - s.find(".") - 1))
			elif sharp:
				s += "."
			return s
		"e", "E":
			var e := 0 if f == 0 else int(floor(log(f) / log(10.0)))
			var mant := f / pow(10.0, e)
			if float(_format_real(mant, "f", prec, false)) >= 10.0:
				e += 1
				mant = f / pow(10.0, e)
			var s := _format_real(mant, "f", prec, sharp) + "e" + ("-" if e < 0 else "+") + ("%02d" % absi(e))
			return s.to_upper() if conv == "E" else s
		_:
			# (Java's %g: the precision is the significant digits; plain from 10^-4 up to 10^precision, else as %e)
			var p := maxi(1, prec)
			var r := float(_format_real(f, "e", p - 1, false))
			if f != 0 and (r < 0.0001 or r >= pow(10.0, p)):
				return _format_real(f, "E" if conv == "G" else "e", p - 1, sharp)
			var e := 0 if r == 0 else int(floor(log(r) / log(10.0) + 1e-12))
			return _format_real(f, "f", maxi(0, p - 1 - e), sharp)


## matchText(t, p, v1, …) / matchChunk(t, p, s1, e1, …): [true or false, the values for the variables in order]
## binaryDecode(format, data, v1, …): [how many were converted, the values (null: that variable stays as it is)]
func regex_vars(m: HZMessage, name: StringName, args: Array) -> Array:
	if name == &"binarydecode":
		var got = HZData.binary_decode(self, str_of(args[0]), str_of(args[1]), args.size() - 2)
		if got == null:
			_error(m, _t(HZData.err[0], HZData.err[1]))
			return [""]
		return got
	var count := args.size() - 2
	var found = HZRegex.match_text(str_of(args[0]), str_of(args[1])) if name == &"matchtext" else HZRegex.match_chunk(str_of(args[0]), str_of(args[1]))
	if found == null:
		_error(m, _t(HZRegex.err[0], HZRegex.err[1]))
		return [false]
	var out: Array = [not (found as Array).is_empty()]
	var from := 1 if name == &"matchtext" else 0
	for k in count:
		out.append(found[from + k] if from + k < found.size() else "")
	return out


# ---------------------------------------------------------------------------------------------- objects

func _parts(holder: Node, type: StringName) -> Array:
	if holder == null:
		return []
	return (_parts_index(holder)[type] as Array).duplicate()


## A holder's parts by type (button, field, shape, part) and the first of each name (lower case) by type, kept until a child
## comes, goes or moves or a part is renamed (HZPart.names_version): a script setting 600 pads by name looked through
## 1300 parts for each (Beyond Beats)
var _parts_cache := {}


func _parts_index(holder: Node) -> Dictionary:
	var key := holder.get_instance_id()
	var c = _parts_cache.get(key)
	if c != null and c.v == HZPart.names_version:
		return c
	if c == null:
		var drop := func() -> void: _parts_cache.erase(key)
		if not holder.child_order_changed.is_connected(drop):
			holder.child_order_changed.connect(drop)
			holder.tree_exiting.connect(drop)
	# (control: OpenXTalk's word for the buttons, fields and shapes in their stacking, as OCardBase.stacking)
	c = {"v": HZPart.names_version, &"button": [], &"field": [], &"shape": [], &"part": [], &"control": [], "names": {}, "panels": {},
		"members": null}
	for p in holder.get_children():
		if p is HZPanel:
			if not c.panels.has(p.hz_id):
				c.panels[p.hz_id] = p
		elif p is HZButton:
			c[&"button"].append(p)
			c[&"part"].append(p)
			c[&"control"].append(p)
		elif p is HZField:
			c[&"field"].append(p)
			c[&"part"].append(p)
			c[&"control"].append(p)
		elif p is HZShape:
			c[&"shape"].append(p)
			c[&"control"].append(p)
	_parts_cache[key] = c
	return c


## The first part of that type and name (lower case) in the holder, or null
func _part_named(holder: Node, type: StringName, lower_name: String) -> Variant:
	var c := _parts_index(holder)
	var names: Dictionary = c.names
	if not names.has(type):
		var by := {}
		for p in c[type]:
			var n: String = p.hz_name.to_lower()
			if not by.has(n):
				by[n] = p
		names[type] = by
	var p = names[type].get(lower_name)
	return p if p != null and is_instance_valid(p) else null


func _holder(type: StringName, layer: StringName) -> Node:
	if layer == &"card":
		return this_card
	if layer == &"background":
		return background_of()
	return background_of() if type == &"field" else this_card


## A part of the card shown (layer: card, background, or empty for HyperCard's default: buttons on the card, fields on
## the background) by its number, name, or last / middle / any. Without a layer, the other layer is looked in when the
## default one has none (HyperZebra: a field alone is a background field, then a card field; a button the other way)
func part(m: HZMessage, type: StringName, layer: StringName, key: Variant, named: bool = false) -> Variant:
	if m.stopped:
		return null
	var found = _part_in_index(m, _holder(type, layer), type, key, named)
	if found == null and layer == &"" and (type == &"field" or type == &"button"):
		found = _part_in_index(m, _holder(type, &"card" if type == &"field" else &"background"), type, key, named)
	if found != null:
		return found
	_error(m, _t("No such %s %s: ", "その%s%sはありません: ") % [_layer_word(type, layer), str(type)] + str_of(key))
	return null


## _part_in in a holder's parts: a name from the holder's index
func _part_in_index(m: HZMessage, holder: Node, type: StringName, key: Variant, named: bool) -> Variant:
	if holder == null:
		return null
	if not (key is StringName and (key == &"last" or key == &"middle" or key == &"any")) and not (_is_number(key) and not named):
		var p = _part_named(holder, type, str_of(key).to_lower())
		if p != null:
			return p
	return _part_in(m, _parts_index(holder)[type], key, named)


func _part_in(m: HZMessage, list: Array, key: Variant, named: bool = false) -> Variant:
	if key is StringName and (key == &"last" or key == &"middle" or key == &"any"):
		if not list.is_empty():
			var n := list.size()
			return list[n - 1] if key == &"last" else (list[n / 2] if key == &"middle" else list[_rng.randi_range(0, n - 1)])
	elif _is_number(key) and not named:
		var n := int(to_num(m, key))
		if n >= 1 and n <= list.size():
			return list[n - 1]
	else:
		var name := str_of(key).to_lower()
		for p in list:
			if p.hz_name.to_lower() == name:
				return p
		# (cd btn "2" with no button of that name: button 2, HyperZebra's answer; HyperCard J-2.3 stops: probe C Err Quoted Btn)
		if named and name.is_valid_int() and name.to_int() >= 1 and name.to_int() <= list.size():
			return list[name.to_int() - 1]
	return null


func part_id(m: HZMessage, type: StringName, layer: StringName, id: Variant) -> Variant:
	if m.stopped:
		return null
	var want := int(to_num(m, id))
	var holders := [_holder(type, layer)]
	if layer == &"" and (type == &"field" or type == &"button"):
		holders.append(_holder(type, &"card" if type == &"field" else &"background"))
	for h in holders:
		for p in _parts(h, type):
			if p.hz_id == want:
				return p
	_error(m, _t("No such %s %s: id ", "その%s%sはありません: id ") % [_layer_word(type, layer), str(type)] + str_of(id))
	return null


func _layer_word(type: StringName, layer: StringName) -> String:
	if layer == &"":
		layer = &"background" if type == &"field" else &"card"
	return ("card" if layer == &"card" else "bkgnd") if not _ja else ("カード" if layer == &"card" else "背景")


## An object's value: a field's text, a button's contents
func value_of(m: HZMessage, obj: Variant) -> Variant:
	if m.stopped or obj == null:
		return ""
	if obj is Dictionary and obj.has("part"):
		var n = obj.part
		if n is HZField and not n.shared_text:
			return str(values_of_card(int(obj.card)).get(n.hz_id, ""))
		obj = n
	if obj is HZField:
		return obj.text
	if obj is HZButton:
		return obj.contents
	if obj is HZPanel:
		# (a panel's value is its contents: put … into panel "P", OPanel.getText)
		return obj.contents
	if obj is Dictionary and obj.has("hzitem"):
		return obj.hzitem.name
	if obj is Dictionary and obj.has("hzmenu"):
		return HZMenus.text_of(obj.hzmenu)
	if obj is Dictionary and obj.has("window"):
		return _window_prop(m, obj.window, &"name")
	if obj is Object or obj is Dictionary:
		return _name_of(obj, "")
	return str_of(obj)


func text_of(m: HZMessage, obj: Variant) -> String:
	return str_of(value_of(m, obj))


## The text of a field, button, menu…; partly: only a chunk of it was put into, or something before or after it (a field's
## styles and readings stay with what is left; a put into all of it takes them away, as HyperCard)
func set_text(m: HZMessage, obj: Variant, v: Variant, partly: bool = false) -> void:
	if m.stopped or obj == null:
		return
	v = HZCollection.display(v)
	_put_into_field(node_of(obj))
	if _is_card_field(obj):
		_on_card_field(obj, _give_text.bind(str_of(v), partly))
		return
	if obj is Dictionary and obj.has("part"):
		obj = obj.part
	if obj is HZField:
		_give_text(obj, str_of(v), partly)
	elif obj is HZButton:
		obj.contents = str_of(v)
	elif obj is Dictionary and obj.has("hzitem"):
		HZMenus.put_item(obj.hzmenu, obj.hzitem, str_of(v), "into", null)
	elif obj is Dictionary and obj.has("hzmenu"):
		HZMenus.put_items(obj.hzmenu, str_of(v), "into", null)
	else:
		_error(m, _t("Can't put into that", "そこには入れられません"))


static func _give_text(f: HZField, s: String, partly: bool) -> void:
	if partly or (f.runs.is_empty() and f.rubies.is_empty()):
		f.text = s
	elif f.text == s:
		f.runs = []  # (the readings follow the text: the same text keeps them, HyperZebra's OField.setText)
	else:
		f.set_all(s)


## create menu: a new menu at the end of the bar (an error when there is one of that name)
func create_menu(m: HZMessage, name: Variant) -> void:
	if m.stopped:
		return
	var n := str_of(name)
	if n == "":
		_error(m, _t("Missing menu name", "メニュー名がありません"))
	elif not menus_model.create(n):
		_error(m, _t("Menu already exists: %s", "そのメニューはすでにあります:%s") % n)


## put … into/after/before a menu or menuItem [with menuMsg …]
func put_menu(m: HZMessage, obj: Variant, v: Variant, prep: String, msgs: Variant) -> void:
	if m.stopped or obj == null:
		return
	if obj is Dictionary and obj.has("hzitem"):
		HZMenus.put_item(obj.hzmenu, obj.hzitem, str_of(v), prep, msgs, _idel())
	elif obj is Dictionary and obj.has("hzmenu"):
		HZMenus.put_items(obj.hzmenu, str_of(v), prep, msgs, _idel())
	else:
		_error(m, _t("with menuMsg goes with a menu", "with menuMsg はメニューに使います"))


## The styles HyperCard has, in the order it names them (bold,condense)
const TEXT_STYLES := ["bold", "italic", "underline", "outline", "shadow", "condense", "extend", "group"]


## A textStyle as HyperCard gives it back: its styles in HyperCard's order, or plain
func style_text(v: Variant) -> String:
	var have := PackedStringArray()
	for w in str_of(v).to_lower().replace(" ", "").split(","):
		if w in TEXT_STYLES and not have.has(w):
			have.append(w)
	var out := PackedStringArray()
	for st in TEXT_STYLES:
		if have.has(st):
			out.append(st)
	return ",".join(out) if not out.is_empty() else "plain"


## set the textStyle (textFont, textSize) of a chunk of a field: chars from…to (0-based, to not in it)
func set_chunk_prop(m: HZMessage, obj: Variant, from: int, to: int, prop: StringName, v: Variant) -> void:
	if m.stopped:
		return
	if _is_card_field(obj):
		_on_card_field(obj, func(on: HZField) -> void: set_chunk_prop(m, on, from, to, prop, v))
		return
	var f = node_of(obj)
	if not (f is HZField):
		return
	match prop:
		&"textruby":
			# (the reading over the chunk, empty: none; TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3)
			var base: String = f.text.substr(from, to - from)
			if base.contains("\n") or base.contains("\r"):
				_error(m, _t("A ruby cannot go over a line break", "ルビは改行をまたげません"))
				return
			f.set_ruby(from, to, str_of(v))
		&"color", &"textcolor", &"forecolor", &"foregroundcolor":
			var pc = null
			if str_of(v).strip_edges() != "":
				pc = _part_color(m, v)
				if pc == null:
					return
			f.set_run(from, to, "color", null if pc == null else "#" + pc.to_html(false).to_upper())
		&"backcolor", &"backgroundcolor":
			pass # (a chunk's back colour is not drawn, HyperZebra's own fields neither)
		&"textstyle":
			f.set_run(from, maxi(to, from + 1) if to <= from else to, "style", style_text(v))
		&"textfont":
			f.set_run(from, to, "font", str_of(v))
		&"textsize":
			f.set_run(from, to, "size", str(integer(m, v)))
		_:
			_warn("chunk prop " + str(prop), _t("the %s of a chunk is not in Godot yet", "チャンクの %s は Godot ではまだ使えません") % str(prop))


## the textStyle (textFont, textSize) of a chunk of a field: one value, or "mixed" when its characters differ
func chunk_prop(m: HZMessage, obj: Variant, from: int, to: int, prop: StringName) -> Variant:
	if _is_card_field(obj) and prop != &"formattedtop":
		var got: Array = []
		_on_card_field(obj, func(on: HZField) -> void:
			on.text_font = obj.part.text_font
			on.text_size = obj.part.text_size
			on.text_style = obj.part.text_style
			on.fore_color = obj.part.fore_color
			got.append(chunk_prop(m, on, from, to, prop)))
		return got[0]
	var f = node_of(obj)
	if not (f is HZField):
		return ""
	if prop == &"textruby":
		return f.ruby_over(from, maxi(to, from + 1))
	if prop == &"formattedtop":
		return _formatted_top_at(f, from)
	var key: String = {&"textstyle": "style", &"textfont": "font", &"textsize": "size", &"color": "color", &"textcolor": "color",
		&"forecolor": "color", &"foregroundcolor": "color"}.get(prop, "")
	if key == "":
		return get_prop(m, obj, prop)
	var own: Variant = get_prop(m, obj, prop)
	var seen: Variant = null
	for i in range(from, maxi(to, from + 1)):
		var here: Variant = f.run_at(i, key)
		if here == null:
			here = own
		elif key == "color":
			var pc := Color.from_string(str(here), Color.BLACK)
			here = "%d,%d,%d" % [pc.r8, pc.g8, pc.b8]
		if seen == null:
			seen = here
		elif str(seen) != str(here):
			return "mixed"
	if seen == null:
		return own
	return integer(m, seen) if key == "size" else seen


## The values of a background's parts on a card not shown (its texts, highlights), the card's node made if need be
func values_of_card(id: int) -> Dictionary:
	if not card_values.has(id):
		var i := stack.data.card_ids.find(id)
		if i >= 0:
			_card_node(i)
	return card_values.get(id, {})


func _type_word(obj: Variant) -> String:
	obj = node_of(obj)
	if obj is HZChannels.Channel:
		return "soundChannel"
	if _oxt() and (obj is HZPart or obj is HZPanel):
		# (OpenXTalk: button id 5 of card id 7, no card or bkgnd word; a graphic with a picture is an image: OObject.typeName)
		if obj is HZButton:
			return "button"
		if obj is HZField:
			return "field"
		if obj is HZShape:
			return "image" if obj.has_meta(&"hz_has_texture") else "graphic"
		if obj is HZPanel:
			return "panel"
	if obj is HZButton:
		return ("card " if not obj.on_background() else "bkgnd ") + "button"
	if obj is HZField:
		return ("card " if not obj.on_background() else "bkgnd ") + "field"
	if obj is HZShape:
		# (card shape "Road", bkgnd shape id 4; a 3D scene window is a scene3D: OObject.typeName)
		return ("card " if not obj.on_background() else "bkgnd ") + ("scene3D" if obj.kind.to_lower() == "scene3d" else "shape")
	if obj is HZPanel:
		return ("bkgnd " if obj.get_parent() is HZBackground else "card ") + "panel"
	if obj is HZCard or (obj is Dictionary and obj.has("card")):
		return "card"
	if obj is HZBackground or (obj is Dictionary and obj.has("background")):
		return "bkgnd"
	return "stack"


## OpenXTalk's formattedHeight / formattedWidth of a field (TUtil.formattedSize): its text in its font, a line that wraps as
## many lines as its width over the room (the field's width less 8) takes; 4 more than the lines' height, 8 more than the
## widest line (no wider than the room when it wraps)
func _formatted_size(f: HZField, height: bool) -> String:
	var font := f.hz_font()
	var size := maxi(1, f.text_size)
	var high := HZDraw.metrics(f.text_font, font, size)
	var wraps := not f.dont_wrap
	var room := maxi(1, int(f.size.x) - 8)
	var lines := 0
	var widest := 0
	for line in HZChunks.normalize_lines(f.text).split("\n"):
		var w := int(font.get_string_size(line, HORIZONTAL_ALIGNMENT_LEFT, -1, size).x)
		widest = maxi(widest, mini(w, room) if wraps else w)
		lines += maxi(1, (w + room - 1) / room) if wraps else 1
	return str(lines * int(high.x + high.y) + 4) if height else str(widest + 8)


## OpenXTalk's formattedTop of a char of a field (TUtil.formattedTopAt): the top of the line it is on, the text wrapped to the
## field's width less 8 (a line breaks after a space; a word wider than that breaks where it must)
func _formatted_top_at(f: HZField, pos: int) -> String:
	var font := HZDraw.font(f.text_font, "")
	var size := maxi(1, f.text_size)
	var high := HZDraw.metrics(f.text_font, font, size)
	var text := HZChunks.normalize_lines(f.text)
	var room := maxi(1, int(f.size.x) - 8)
	var line := 0
	var used := 0
	var i := 0
	var n := text.length()
	pos = clampi(pos, 0, n)
	while i < n and i <= pos:
		if text[i] == "\n":
			if i == pos:
				break
			line += 1
			used = 0
			i += 1
			continue
		var j := i
		while j < n and text[j] != " " and text[j] != "\n":
			j += 1
		var word_end := j
		while j < n and text[j] == " ":
			j += 1
		var word_width := int(font.get_string_size(text.substr(i, word_end - i), HORIZONTAL_ALIGNMENT_LEFT, -1, size).x)
		if used > 0 and used + word_width > room:
			line += 1
			used = 0
		if pos < j:
			if pos < word_end and word_width > room:
				var w := 0
				var extra := 0
				for k in range(i, pos + 1):
					var cw := int(font.get_string_size(text[k], HORIZONTAL_ALIGNMENT_LEFT, -1, size).x)
					if w + cw > room:
						extra += 1
						w = 0
					w += cw
				line += extra
			break
		used += int(font.get_string_size(text.substr(i, j - i), HORIZONTAL_ALIGNMENT_LEFT, -1, size).x)
		if used > room:
			line += used / room
			used = used % room
		i = j
	return str(line * int(high.x + high.y) + 2)


## OObject.getLongId: the object's type and id, of its owner's long id (a background's part: of the card shown), up to the
## stack's long name
func _long_id(obj: Variant) -> String:
	var tail := " of " + _name_of(stack, "long")
	if obj is Dictionary and obj.has("part"):
		return _type_word(obj.part) + " id " + str(obj.part.hz_id) + " of card id " + str(obj.card) + tail
	var n = node_of(obj)
	if n is HZCard or (obj is Dictionary and obj.has("card")):
		return "card id " + str(_id_of(obj)) + tail
	if n is HZBackground or (obj is Dictionary and obj.has("background")):
		return "bkgnd id " + str(_id_of(obj)) + tail
	if n is HZPart or n is HZPanel:
		var holder: Node = n.get_parent()
		var card_id: int = _id_of(holder) if holder is HZCard else int(stack.data.card_ids[card_index])
		if holder is HZBackground or holder is HZCard:
			return _type_word(n) + " id " + str(n.hz_id) + " of card id " + str(card_id) + tail
	return str(_id_of(obj))


func _short_name(obj: Variant) -> String:
	obj = node_of(obj)
	if obj is HZPart or obj is HZLayer or obj is HZPanel:
		return obj.hz_name
	if obj is Dictionary and obj.has("card"):
		var i := stack.data.card_ids.find(int(obj.card))
		return stack.data.card_names[i] if i >= 0 else ""
	if obj is Dictionary and obj.has("background"):
		var i := stack.data.background_ids.find(int(obj.background))
		return stack.data.background_names[i] if i >= 0 else ""
	if obj is HZStack:
		return stack.data.stack_name
	return ""


func _id_of(obj: Variant) -> int:
	obj = node_of(obj)
	if obj is HZPart or obj is HZLayer or obj is HZPanel:
		return obj.hz_id
	if obj is Dictionary:
		return int(obj.get("card", obj.get("background", 0)))
	return 0


## the [short | long] name of an object, as HyperCard gives it
func _name_of(obj: Variant, adj: String) -> String:
	if obj is HZChannels.Channel:
		return "soundChannel \"" + obj.name + "\"" if obj.named() else "soundChannel " + obj.name
	var short := _short_name(obj)
	if obj is HZStack:
		return short if adj == "short" else "stack \"" + short + "\""
	if adj == "short":
		return short if short != "" else _type_word(obj) + " id " + str(_id_of(obj))
	var abbr := _type_word(obj) + (" \"" + short + "\"" if short != "" else " id " + str(_id_of(obj)))
	if adj == "long":
		if obj is Dictionary and obj.has("part"):
			abbr += " of " + _name_of({"card": obj.card}, "")
		elif obj is HZPart or obj is HZPanel:
			var holder = obj.get_parent()
			if holder is HZCard:
				abbr += " of " + _name_of(holder, "")
			else:
				abbr += " of " + _name_of(_card_ref(card_index), "")
		if not (obj is HZStack):
			abbr += " of stack \"" + stack.data.stack_name + "\""
	return abbr


## A sprite's name, id and other properties (HZSprite.property)
func _sprite_prop(m: HZMessage, sp: HZSprite, prop: StringName, adj: StringName) -> Variant:
	var o := sp.owner_layer()
	var word := ("bkgnd" if o is HZBackground else "card") + " sprite"
	match prop:
		&"name":
			var short := sp.hz_name
			if adj == &"short":
				return short if short != "" else word + " id " + str(sp.hz_id)
			var nm := word + (" \"" + short + "\"" if short != "" else " id " + str(sp.hz_id))
			if adj == &"long":
				nm += " of " + game._owner_long_id(o)
			return nm
		&"id":
			return game.long_id(sp) if adj == &"long" else sp.hz_id
		&"script":
			return script_of(sp)
		&"owner":
			return _name_of(o, "")
	# (a property of the author's, else its own; one nobody set is empty: TUtil.getProperty)
	var up: Dictionary = _user_props_of(sp)
	if up.has(str(prop)):
		return up[str(prop)]
	var v: Variant = sp.property(str(prop))
	return "" if v == null else v


## the prop of an object
func get_prop(m: HZMessage, obj: Variant, prop: StringName, adj: StringName = &"") -> Variant:
	if m.stopped or obj == null:
		return ""
	if adj == &"" and HZStates.is_word(str(prop)) and states.takes(obj, str(prop)):
		# (state, stateTime, previousState, states, stateSpeed: STATE-MACHINE-SPEC-ja.md §3.1)
		return states.get_word(obj, str(prop))
	name_form = 1 if adj == &"short" else (2 if adj == &"long" else 0)
	if prop == &"tweening":
		# (whether one of its properties is on its way: TWEEN-SPEC-ja.md §3.3)
		return tweens.tweening(obj)
	if obj is HZChannels.Channel:
		var cv: Variant = channels.property(obj, str(prop).to_lower()) if adj in [&"", &"short"] else null
		if cv == null:
			var asked := str(prop) if adj == &"" else ("abbreviated" if adj == &"abbr" else str(adj)) + " " + str(prop)
			_error(m, _t("Unknown property %s of soundChannel" % asked, "soundChannel に %s というプロパティはない" % asked))
			return ""
		return cv
	if obj is HZSprite:
		return _sprite_prop(m, obj, prop, adj)
	if obj is HZNode3D:
		return _node3d_prop(m, obj, prop, adj)
	if obj is HZTemplate:
		return _template_prop(m, obj, prop)
	if node_of(obj) is HZShape and node_of(obj).is_scene3d():
		# (a scene3D window: its settings and nodes first, then the shape's own; TUtil, Scene3DPart.property)
		var wv: Variant = (node_of(obj) as HZShape).window_world().window_property(str(prop).to_lower())
		if wv != null:
			return wv
	if obj is HZStack and HZLook3D.is_property(str(prop)):
		return look3d.property(str(prop))
	if obj is HZStack and STACK_SETTINGS.has(prop):
		return stack_setting(prop)
	if prop in EFFECT_PROPS:
		var fxn := _script_node(obj)
		if fxn is HZPart or fxn is HZLayer or fxn is HZStack or fxn is HZPanel:
			return _effects_prop(m, fxn, prop)
	if prop == &"panel":
		# (the panel of a button, field or shape: its name, or "panel id N" for one with none; empty when in none)
		var ppart := _script_node(obj)
		if ppart is HZPart:
			var ppn := panel_of(ppart)
			return "" if ppn == null else (ppn.hz_name if ppn.hz_name != "" else "panel id %d" % ppn.hz_id)
	if prop == &"behavior":
		# (the shared behavior of a button, field, shape or panel: its name, empty for none; OBehavior.nameOf)
		var bo := _script_node(obj)
		if bo is HZPart or bo is HZPanel:
			return game.behavior_name(bo.behavior_id)
	if obj is HZPanel and not (prop in [&"name", &"id", &"script"]):
		var pv: Variant = _panel_prop(m, obj, prop)
		return pv if pv != null else obj.get_meta("hz_" + str(prop), "")
	if prop == &"beat" and (obj is HZStack or obj is HZCard or obj is Dictionary and obj.has("card") and not obj.has("part")):
		# (the beat of this stack or of this card: of the timeline playing, TimelineWords.beat)
		if this_card == null:
			return ""
		if obj is HZStack:
			return timelines.beat(true)
		return timelines.beat(false) if _id_of(obj) == int(this_card.hz_id) else ""
	var pn: Variant = node_of(obj)
	if pn is HZPart and str(prop).to_lower() in HZPlace3D.PROPERTIES and HZPlace3D.takes(pn):
		# (a part put in the 3D space: space3D, position3D …, Part3DPlace)
		return HZPlace3D.property(pn, str(prop).to_lower())
	if pn is HZButton and str(prop).to_lower() in HZTimelines.ANIMATION_PROPERTIES:
		# (animationLoc, animationOpacity, animationDuration, animationReset: AnimationProperties.get)
		return timelines.get_anim(pn, str(prop).to_lower())
	if obj is HZNode3D.Material3D:
		# (a slot of a model's: OMaterial3D.property)
		if prop == &"name":
			return (obj as HZNode3D.Material3D).short_name() # (the short name of the target: OMaterial3D.getShortName)
		var mv: Variant = (obj as HZNode3D.Material3D).property(str(prop))
		if mv == null:
			_error(m, _t("Unknown property %s of material3D" % str(prop), "material3D に %s というプロパティはない" % str(prop)))
			return ""
		return mv
	if obj is HZTileLayer or obj is HZTileset:
		# (a tile layer's or a tileset's: OTileLayer.property, OTileset.property; a custom one of the author's; §3.1, §3.2)
		var up: Dictionary = _user_props_of(obj)
		if up.has(str(prop)):
			return up[str(prop)]
		# (one nobody set is empty: TUtil.getProperty)
		var tv: Variant = obj.property(str(prop))
		return "" if tv == null else tv
	if obj is Dictionary and obj.has("tilecell"):
		var cv: Variant = _cell_prop(obj, str(prop))
		if cv == null:
			_error(m, _t("Unknown property %s of %s" % [str(prop), "cell"], "%s に %s というプロパティはない" % ["cell", str(prop)]))
			return ""
		return cv
	if obj is Dictionary and obj.has("tileof"):
		return (obj.tileof as HZTileset).tile_ref_property(obj.n, str(prop))
	if obj is HZPictureLayer2D:
		# (a picture layer's: OPictureLayer.property; TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3)
		var pup: Dictionary = _user_props_of(obj)
		if pup.has(str(prop)):
			return pup[str(prop)]
		# (one nobody set is empty, as a sprite's)
		var lv: Variant = (obj as HZPictureLayer2D).property(str(prop))
		return "" if lv == null else lv
	if obj is HZEmitter2D:
		# (an emitter's settings as text: OEmitter.property; TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2)
		(obj as HZEmitter2D).read_settings()
		var ev: Variant = (obj as HZEmitter2D).property(str(prop))
		if ev == null:
			_error(m, _t("Unknown property %s of emitter2D" % str(prop), "emitter2D に %s というプロパティはない" % str(prop)))
			return ""
		return ev
	if HZGame.LAYER_PROPS.has(str(prop)):
		# (the sprite layer's settings, of a card or background node or a reference to one: "this card" is {card: id})
		var lay: Variant = obj if obj is HZLayer else (_script_node(obj) if obj is Dictionary and not obj.has("part") else null)
		if lay is HZLayer:
			return game.layer_property(lay, str(prop))
	if obj is Dictionary and obj.has("card") and not obj.has("part") and int(obj.card) == stack.data.card_ids[card_index]:
		obj = this_card
	if (str(prop) in HZWorld3D.SETTINGS or prop == &"nodes") and layer_node(obj) != null:
		# (a card's or background's 3D space: its settings; Scene3DWorld.property)
		return world_setting(layer_node(obj), str(prop))
	if obj is Dictionary and obj.has("part"):
		var n = obj.part
		if prop in [&"hilite", &"highlight", &"hilight"] and n is HZButton and not n.shared_hilite:
			return bool(values_of_card(int(obj.card)).get("h%d" % n.hz_id, false))
		if prop == &"text":
			return value_of(m, obj)
		if prop == &"name" or prop == &"id":
			pass
		else:
			obj = n
	if prop == &"script":
		return script_of(obj)
	if prop == &"marked":
		var cid := _id_of(obj) if (obj is HZCard or (obj is Dictionary and obj.has("card"))) else -1
		return marked.has(cid)
	if obj is Dictionary and obj.has("window"):
		return _window_prop(m, obj.window, prop)
	if obj is Dictionary and obj.has("hzitem"):
		var it: Dictionary = obj.hzitem
		match prop:
			&"name":
				return it.name
			&"menumsg", &"menumessage":
				return it.msg
			&"checkmark", &"checked":
				return it.checked
			&"commandchar", &"cmdchar":
				return it.key
			&"enabled":
				return it.on and obj.hzmenu.get("on", true)
			&"textstyle":
				return it.style
			&"markchar":
				# (empty, the char set, or numToChar(18), Chicago's check mark, for an item checked with checkMark)
				if not it.checked:
					return ""
				return it.mark if str(it.mark) != "" else String.chr(18)
			&"number":
				return obj.hzmenu.items.find(it) + 1
		return ""
	if obj is Dictionary and obj.has("hzmenu"):
		match prop:
			&"name":
				return obj.hzmenu.name
			&"enabled":
				return obj.hzmenu.get("on", true)
			&"number":
				return menus_model.menus.find(obj.hzmenu) + 1
		return ""
	match prop:
		&"name":
			return _name_of(obj, str(adj))
		&"id":
			# a card's id is "card id 2817" (HyperCard 2.x), its short id the number; other objects' ids are numbers
			var on = node_of(obj)
			if _oxt() and (on is HZPart or on is HZLayer or on is HZPanel or obj is Dictionary and (obj.has("card") or obj.has("background"))):
				# (OpenXTalk: every id is a number, every long id the whole path: field id 52 of card id 1002 of stack …; TUtil)
				return _long_id(obj) if adj == &"long" else str(_id_of(obj))
			if adj == &"long" and (on is HZPart or on is HZPanel or obj is Dictionary and obj.has("part")):
				# (card shape id 1 of card id 3001 of stack …, a background's part by the card it is seen on: OObject.getLongId)
				return _long_id(obj)
			if obj is HZCard or (obj is Dictionary and obj.has("card") and not obj.has("part")):
				if adj == &"short":
					# (a text, as the long id's last word: the numberFormat does not change it, HyperZebra)
					return str(_id_of(obj))
				var cid := "card id " + str(_id_of(obj))
				return cid + " of " + _name_of(stack, "long") if adj == &"long" else cid
			if obj is HZStack:
				# (the long id of a stack: its long name, OObject.getLongId)
				return _name_of(obj, "long") if adj == &"long" else 0
			return _id_of(obj)
		&"owner":
			# a card's owner is its background, a background's the stack
			if obj is HZCard or (obj is Dictionary and obj.has("card") and not obj.has("part")):
				var bi := stack.data.card_ids.find(_id_of(obj))
				if bi >= 0:
					return _name_of({"background": int(stack.data.card_backgrounds[bi])}, "")
			if obj is HZBackground or (obj is Dictionary and obj.has("background")):
				return _name_of(stack, "")
		&"number":
			if obj is Dictionary and obj.has("card"):
				return stack.data.card_ids.find(int(obj.card)) + 1
			if obj is HZCard:
				return stack.data.card_ids.find(obj.hz_id) + 1
			if obj is HZPart:
				var type: StringName = &"button" if obj is HZButton else (&"field" if obj is HZField else &"shape")
				return _parts(obj.get_parent(), type).find(obj) + 1
			return 1
	if not (obj is Control):
		_warn("prop " + str(prop), _t("the %s of a card not shown is not in Godot yet", "表示していないカードの %s は Godot ではまだ使えません") % str(prop))
		return ""
	var c := obj as Control
	var r := Rect2(c.position, c.size)
	var shown := c.visible
	var moved := false
	if c is HZPart and c.hz_own != null:
		# (a part a timeline moves: its own values; where it is drawn for the place it is shown at, AnimationProperties.presented)
		r = Rect2(c.hz_own.position, c.size)
		shown = c.hz_own.visible
		if c.hz_pose != null and (c.hz_pose.rdx != 0 or c.hz_pose.rdy != 0) and prop in [&"loc", &"location", &"left", &"top",
				&"right", &"bottom", &"topleft", &"rect", &"rectangle"]:
			r.position += Vector2(c.hz_pose.rdx, c.hz_pose.rdy)
			moved = true
	if obj is HZShape:
		var sv: Variant = _shape_prop(obj, str(prop).to_lower())
		if sv != null:
			return sv
	match prop:
		&"obstacle", &"walkable": # (walk2D; a script's own property of that name is that: WalkParts.get)
			if _walk_prop(c, prop):
				return c.obstacle if prop == &"obstacle" else c.walkable
		&"visible":
			return shown
		&"rect", &"rectangle":
			if c.has_meta("hz_rect_as_set") and not moved:
				return c.get_meta("hz_rect_as_set")
			return "%d,%d,%d,%d" % [r.position.x, r.position.y, r.end.x, r.end.y]
		&"loc", &"location":
			return "%d,%d" % [r.get_center().x, r.get_center().y]
		&"left":
			return int(r.position.x)
		&"top":
			return int(r.position.y)
		&"right":
			return int(r.end.x)
		&"bottom":
			return int(r.end.y)
		&"width":
			return int(r.size.x)
		&"height":
			return int(r.size.y)
		&"topleft":
			return "%d,%d" % [r.position.x, r.position.y]
		&"bottomright", &"botright":
			return "%d,%d" % [r.end.x, r.end.y]
		&"version":
			if obj is HZStack:
				# (HyperCard's five items: the versions that made, compacted and changed it, then when it was changed)
				var vs: String = stack.data.stack_versions
				if vs == "":
					vs = ",".join([stack.data.hz_long_version, stack.data.hz_long_version, stack.data.hz_long_version,
						stack.data.hz_long_version])
				return vs + "," + str(HZDates.now())
		&"freesize":
			if obj is HZStack:
				return 0
		&"size":
			if obj is HZStack:
				# (bytes on the disk in HyperCard: a game has no stack file of its own)
				return 0
		&"partnumber":
			if obj is HZPart:
				return _parts(obj.get_parent(), &"part").find(obj) + 1
			return ""
		&"hilite", &"highlight", &"hilight":
			return obj.hilite if obj is HZButton else false
		&"enabled":
			return obj.enabled if obj is HZButton else true
		&"textfont":
			return obj.text_font if obj is HZPart else ""
		&"textsize":
			return obj.text_size if obj is HZPart else 12
		&"textstyle":
			return (obj.text_style if obj.text_style != "" else "plain") if obj is HZPart else "plain"
		&"textalign":
			return (obj.text_align if obj.text_align != "" else ("center" if obj is HZButton else "left")) if obj is HZPart else "left"
		&"style":
			return STYLE_NAMES.get(str(obj.hz_style).to_lower(), obj.hz_style) if obj is HZPart else ""
		&"locktext":
			return obj.lock_text if obj is HZField else false
		&"formattedheight", &"formattedwidth":
			return _formatted_size(obj, prop == &"formattedheight") if obj is HZField else ""
		&"shownchars":
			# (the typewriter: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4)
			return obj.shown_chars() if obj is HZField else ""
		&"htmltext":
			# (OpenXTalk's: the text as HTML paragraphs, TUtil.htmlOfText)
			if obj is HZField:
				return obj.html_text()
		&"rubytext":
			# (the text with its readings in the Aozora notation: |漢字《かんじ》)
			return obj.ruby_text() if obj is HZField else ""
		&"revealing":
			return obj.revealing() if obj is HZField else false
		&"revealspeed":
			return HZSprite.num(obj.reveal_speed) if obj is HZField else ""
		&"revealpause":
			return obj.reveal_pause if obj is HZField else ""
		&"revealsound":
			return obj.reveal_sound if obj is HZField else ""
		&"textoutlinewidth":
			return HZSprite.num(obj.text_outline_width) if obj is HZField else ""
		&"textoutlinecolor":
			if obj is HZField:
				var oc: Color = obj.text_outline_color
				return "%d,%d,%d" % [oc.r8, oc.g8, oc.b8]
			return ""
		&"showname":
			return obj.show_name if obj is HZButton else false
		&"autohilite", &"autohighlight":
			return obj.auto_hilite if obj is HZButton else false
		&"icon":
			return obj.icon_id if obj is HZButton else 0
		&"textheight":
			if obj is HZField:
				# (HyperCard's: four thirds of the text size unless it was set)
				return obj.text_height if obj.text_height > 0 else int(obj.text_size * 4 / 3)
			return int(obj.text_size * 4 / 3) if obj is HZPart else 16
		&"dontwrap":
			return obj.dont_wrap if obj is HZField else false
		&"text":
			return value_of(m, obj)
		&"family":
			return obj.family if obj is HZButton else 0
		&"label":
			if obj is HZButton:
				return obj.caption()
		&"color", &"textcolor", &"forecolor", &"foregroundcolor", &"backcolor", &"backgroundcolor":
			# (a button's or field's text and back colours, r,g,b 0-255: TUtil.colorText; textColor and foregroundColor are
			# OpenXTalk's names of the color, backgroundColor of the backColor)
			if obj is HZButton or obj is HZField:
				var pc: Color = obj.back_color if prop in [&"backcolor", &"backgroundcolor"] else obj.fore_color
				return "%d,%d,%d" % [pc.r8, pc.g8, pc.b8]
		&"blendingmode":
			if obj is HZButton:
				var bm: String = obj.blend_mode.strip_edges().to_lower()
				return "copy" if bm == "" else bm
		&"blendinglevel", &"blendlevel":
			if obj is HZButton:
				return obj.blend_level
		&"cooldown":
			if obj is HZButton:
				return _whole_or_real(obj.cooldown)
		&"cooldownleft":
			if obj is HZButton:
				return _whole_or_real(roundf(cool_left(obj) * 1000.0) / 1000.0)
		&"sharedtext":
			return obj.shared_text if obj is HZField else false
		&"sharedhilite":
			return obj.shared_hilite if obj is HZButton else false
		&"showlines":
			return obj.show_lines if obj is HZField else false
		&"widemargins":
			return obj.wide_margins if obj is HZField else false
		&"fixedlineheight":
			if obj is HZField:
				return obj.fixed_line_height
		&"autotab":
			if obj is HZField:
				return obj.auto_tab
		&"autoselect", &"multiplelines":
			if obj is HZField:
				return obj.get_meta("hz_" + str(prop), false)
		&"selectedline", &"selectedlines", &"selectedtext", &"selectedchunk", &"selection":
			if obj is HZField:
				# (selectedLines: the selectedLine, HyperZebra's TUtil for a field that is not a table)
				return field_selection(obj, str(prop).trim_prefix("selected").trim_suffix("s"))
			if obj is HZButton and prop != &"selectedchunk" and prop != &"selection":
				return popup_selected(m, obj, prop == &"selectedtext")
		&"scroll":
			if obj is HZField:
				return obj.scroll_now()
	return c.get_meta("hz_" + str(prop), PROP_DEFAULTS.get(prop, ""))


## Properties of stacks, cards and backgrounds the game keeps as they were set, before they are: HyperCard's defaults
const PROP_DEFAULTS := {&"cantmodify": false, &"cantabort": false, &"cantdelete": false, &"cantpeek": false,
	&"dontsearch": false, &"showpict": true, &"dontshowpict": false}
## The styles as HyperCard spells them (the style of a button: roundRect, checkBox), also from their short forms
const STYLE_NAMES := {"roundrect": "roundRect", "checkbox": "checkBox", "radiobutton": "radioButton", "popup": "popup",
	"rect": "rectangle", "radio": "radioButton", "check": "checkBox", "scroll": "scrolling"}


## A style as HyperCard keeps it (set the style of btn 1 to rect: rectangle)
func style_name(s: String) -> String:
	var k := s.strip_edges().to_lower()
	return STYLE_NAMES.get(k, k)


func _numbers(v: Variant) -> PackedFloat64Array:
	var out := PackedFloat64Array()
	for p in str_of(v).split(","):
		out.append(p.strip_edges().to_float())
	return out


func set_prop(m: HZMessage, obj: Variant, prop: StringName, v: Variant) -> void:
	if m.stopped or obj == null:
		return
	if HZStates.is_word(str(prop)) and states.takes(obj, str(prop)):
		# (a state set where nothing waits: no exitState or enterState; a script's goes to set_prop_async)
		states.set_now(m, obj, str(prop), v)
		return
	if not tweens.none():
		# (a tween of it ends here, unless it is the one setting it: TWEEN-SPEC-ja.md §5)
		tweens.was_set(obj, str(prop))
	if obj is HZChannels.Channel:
		if not channels.set_property(m, obj, str(prop).to_lower(), v):
			_error(m, _t("Can't set the %s of a soundChannel" % str(prop), "soundChannel の %s は変えられません" % str(prop)))
		return
	if obj is HZSprite:
		# (a place or a speed given to a sprite that walks ends its walk: PATHFINDING-2D-SPEC-ja.md §5)
		walks.was_set(obj, str(prop))
	if node_of(obj) is HZShape and node_of(obj).is_scene3d():
		# (a scene3D window's settings: Scene3DPart.setProperty, before the shape's own)
		var we: Variant = (node_of(obj) as HZShape).window_world().set_window_property(str(prop).to_lower(), str_of(v))
		if we != null:
			if we != "":
				_error(m, we)
			return
	if prop in EFFECT_PROPS:
		var fxn := _script_node(obj)
		if fxn is HZPart or fxn is HZLayer or fxn is HZStack or fxn is HZPanel:
			_set_effects_prop(m, fxn, prop, v)
			return
	if prop == &"panel":
		var spart := _script_node(obj)
		if spart is HZPart:
			_set_part_panel(m, spart, str_of(v))
			return
	if prop == &"behavior":
		# (set the behavior of a button, field, shape or panel to a behavior's name, or empty: OBehavior.setByName)
		var bs := _script_node(obj)
		if bs is HZPart or bs is HZPanel:
			var why: String = game.set_behavior(bs, str_of(v))
			if why != "":
				_error(m, why)
			changes.dirty = true
			return
	var pn: Variant = node_of(obj)
	if pn is HZButton and str(prop).to_lower() in HZTimelines.ANIMATION_PROPERTIES:
		# (animationLoc, animationOpacity, animationDuration, animationReset: AnimationProperties.set)
		if not timelines.set_anim(pn, str(prop).to_lower(), str_of(v)):
			_error(m, _t("Invalid value for %s", "%sに指定した値が不正です") % str(prop))
		return
	if pn is HZPart and pn.hz_own != null:
		# (a part a timeline moves: set from its own values, then the timeline leaves what was set alone)
		timelines.before_set(pn)
		_set_prop(m, obj, prop, v)
		timelines.after_set(pn, str(prop))
		return
	_set_prop(m, obj, prop, v)
	if pn is HZPart and timelines.has_any():
		timelines.after_set(pn, str(prop))


## The stack's settings of its game, as scripts name them: how many things spawn may make, whether the game stands still
## while its window is in the back, whether its numbers are shown (SPRITE-GAMELOOP-SPEC-ja.md §4.1 and §5.3,
## SAVE-INSPECT-SPEC-ja.md §4.3)
const STACK_SETTINGS := {&"spawnlimit": "spawnLimit", &"pausewheninactive": "pauseWhenInactive", &"showstats": "showStats"}


## One of them: what a script set (kept with the stack's changes), else the stack's own
func stack_setting(prop: StringName) -> Variant:
	if stack != null and stack.has_meta("hz_" + str(prop)):
		var v: Variant = stack.get_meta("hz_" + str(prop))
		return clampi(int(v), 1, 1000000) if prop == &"spawnlimit" else str(v).to_lower() == "true"
	var d: HZStackData = stack.data if stack != null else null
	match prop:
		&"spawnlimit":
			return d.spawn_limit if d != null and d.spawn_limit > 0 else HZGame.MAX_SPAWNED
		&"pausewheninactive":
			return d == null or d.pause_when_inactive
	return d != null and d.show_stats


func _set_stack_setting(m: HZMessage, prop: StringName, v: String) -> void:
	var nm: String = STACK_SETTINGS[prop]
	if prop == &"spawnlimit":
		if not v.strip_edges().is_valid_float():
			_error(m, _t("Specify a number for %s", "%sには数値を指定してください") % nm)
			return
		var n := int(v.strip_edges().to_float())
		if n < 1 or n > 1000000:
			_error(m, _t("spawnLimit is 1 to 1000000", "spawnLimit は 1〜1000000 です"))
			return
		stack.set_meta(&"hz_spawnlimit", n)
	elif v.to_lower() in ["true", "false"]:
		stack.set_meta("hz_" + str(prop), v.to_lower() == "true")
	else:
		_error(m, _t("%s requires true or false", "%sにはtrueまたはfalseを指定してください") % nm)
		return
	changes.dirty = true


## Whether the obstacle or walkable of an object is walk2D's (PATHFINDING-2D-SPEC-ja.md §3.2)
func _walk_prop(c: Variant, prop: StringName) -> bool:
	if not c is HZPart or c.has_meta("hz_" + str(prop)):
		return false
	return not (c is HZShape and c.is_scene3d()) and (prop == &"obstacle" or c is HZShape)


func _set_prop(m: HZMessage, obj: Variant, prop: StringName, v: Variant) -> void:
	if prop == &"visible" and _open_field != null and node_of(obj) == _open_field and not truth(m, v):
		# (hiding the open field closes it: HyperCard J-2.3; its handler runs here unless it waits)
		close_open_field(true, true)
	if obj is Dictionary and obj.has("card") and not obj.has("part") and int(obj.card) == stack.data.card_ids[card_index]:
		obj = this_card
	if obj is HZNode3D:
		_set_node3d_prop(m, obj, prop, v)
		return
	if obj is HZTemplate:
		_set_template_prop(m, obj, prop, v)
		return
	var placed: Variant = node_of(obj)
	if placed is HZPart and str(prop).to_lower() in HZPlace3D.PROPERTIES and HZPlace3D.takes(placed):
		var pr: Variant = HZPlace3D.set_property(view3d, placed, str(prop).to_lower(), str_of(v))
		if pr is String and pr != "":
			_error(m, pr)
		return
	if obj is HZStack and STACK_SETTINGS.has(prop):
		_set_stack_setting(m, prop, str_of(v))
		return
	if obj is HZStack and HZLook3D.is_property(str(prop)):
		var lr: Variant = look3d.set_property(str(prop), str_of(v))
		if lr is Dictionary:
			_error(m, str(lr.error))
		elif not (lr.same_as(look3d) and lr.preset == look3d.preset):
			set_look3d(lr)
		return
	if obj is HZNode3D.Material3D:
		var me: Variant = (obj as HZNode3D.Material3D).set_property(str(prop), str_of(v))
		if me == null:
			_error(m, _t("Can't set the %s of a material3D" % str(prop), "material3D の %s は設定できません" % str(prop)))
		elif me != "":
			_error(m, me)
		else:
			(obj as HZNode3D.Material3D).node.changed()
			changes.dirty = true
		return
	if str(prop) in HZWorld3D.SETTINGS and layer_node(obj) != null and not (obj is HZLayer and HZGame.LAYER_PROPS.has(str(prop))):
		var we := set_world_setting(layer_node(obj), str(prop), str_of(v))
		if we != "":
			_error(m, we)
		return
	if obj is Dictionary and obj.has("window"):
		_set_window_prop(m, obj.window, prop, v)
		return
	if obj is Dictionary and obj.has("hzitem"):
		var it: Dictionary = obj.hzitem
		match prop:
			&"name":
				it.name = str_of(v)
				it.aliases = []
			&"menumsg", &"menumessage":
				it.msg = str_of(v)
			&"checkmark", &"checked":
				it.checked = truth(m, v)
				it.mark = ""
			&"commandchar", &"cmdchar":
				it.key = str_of(v).substr(0, 1)
			&"enabled":
				it.on = truth(m, v)
			&"textstyle":
				it.style = str_of(v)
			&"markchar":
				# (set the markChar to "x": the item is checked, empty unchecks it; HyperZebra's setMenuItemProperty)
				var mark := str_of(v).substr(0, 1)
				it.checked = mark != ""
				it.mark = "" if mark == String.chr(18) else mark
		return
	if obj is Dictionary and obj.has("hzmenu"):
		match prop:
			&"name":
				obj.hzmenu.name = str_of(v)
			&"enabled":
				obj.hzmenu["on"] = truth(m, v)
		return
	if obj is HZTileLayer or obj is HZTileset:
		# (its own property, then a custom one of the author's: TUtil.setProperty)
		var what := "tileLayer2D" if obj is HZTileLayer else "tileset2D"
		var up: Dictionary = _user_props_of(obj)
		var twhy: Variant = null if up.has(str(prop)) else obj.set_property(str(prop), str_of(v))
		if twhy == null:
			var own: Array = HZTileLayer.PROPERTIES if obj is HZTileLayer else HZTileset.PROPERTIES
			if str(prop) != "id" and HZTileset._custom_name(str(prop)) and not own.has(str(prop)):
				up[str(prop)] = str_of(v)
			else:
				_error(m, _t("Can't set the %s of a %s" % [str(prop), what], "%s の %s は変えられません" % [what, str(prop)]))
		elif twhy != "":
			_error(m, twhy)
		return
	if obj is Dictionary and obj.has("tilecell"):
		if str(prop) != "tile":
			_error(m, _t("Can't set the %s of a %s" % [str(prop), "cell"], "%s の %s は変えられません" % ["cell", str(prop)]))
			return
		var tval = HZTileLayer.tile_value(str_of(v))
		if tval is String:
			_error(m, tval)
			return
		var cl: HZTileLayer = obj.tilecell
		var any := false
		for r in range(obj.r0, obj.r1 + 1):
			for c in range(obj.c0, obj.c1 + 1):
				if cl.set_cell(c, r, tval):
					any = true
		if any:
			cl.changed()
		return
	if obj is Dictionary and obj.has("tileof"):
		var tw: Variant = (obj.tileof as HZTileset).set_tile_ref_property(obj.n, str(prop), str_of(v))
		if tw == null:
			_error(m, _t("Can't set the %s of a %s" % [str(prop), "tile"], "%s の %s は変えられません" % ["tile", str(prop)]))
		elif tw != "":
			_error(m, tw)
		return
	if obj is HZPictureLayer2D:
		var pup: Dictionary = _user_props_of(obj)
		var pwhy: Variant = null if pup.has(str(prop)) else (obj as HZPictureLayer2D).set_property(str(prop), str_of(v))
		if pwhy == null:
			# (a property of the author's: TUtil.setProperty)
			if str(prop) != "id" and HZTileset._custom_name(str(prop)) and not HZPictureLayer2D.PROPERTIES.has(str(prop)):
				pup[str(prop)] = str_of(v)
			else:
				_error(m, _t("Can't set the %s of a %s" % [str(prop), "pictureLayer2D"], "pictureLayer2D の %s は変えられません" % str(prop)))
		elif pwhy != "":
			_error(m, pwhy)
		else:
			changes.dirty = true
		return
	if obj is HZEmitter2D:
		var em := obj as HZEmitter2D
		em.read_settings()
		var why: Variant = em.set_property(str(prop), str_of(v))
		if why == null:
			_error(m, _t("Can't set the %s of a %s" % [str(prop), "emitter2D"], "emitter2D の %s は変えられません" % str(prop)))
		elif why != "":
			_error(m, why)
		elif not em.spawned:
			changes.dirty = true
		return
	if obj is HZSprite:
		if prop == &"script":
			set_script_text(obj, str_of(v))
			return
		var sup: Dictionary = _user_props_of(obj)
		var e: Variant = null if sup.has(str(prop)) else (obj as HZSprite).set_property(str(prop), str_of(v))
		if e == null:
			# (a property of the author's, the uHome of a ghost: TUtil.setProperty)
			if str(prop) != "id" and HZTileset._custom_name(str(prop)):
				sup[str(prop)] = str_of(v)
			else:
				_error(m, _t("Can't set the %s of a sprite", "スプライトの %s は設定できません") % str(prop))
		elif e != "":
			_error(m, e)
		else:
			changes.dirty = true
		return
	if HZGame.LAYER_PROPS.has(str(prop)):
		var lay: Variant = obj if obj is HZLayer else (_script_node(obj) if obj is Dictionary and not obj.has("part") else null)
		if lay is HZLayer:
			var e2: Variant = game.set_layer_property(lay, str(prop), str_of(v))
			if e2 is String and e2 != "":
				_error(m, e2)
			return
	if prop == &"script":
		set_script_text(obj, str_of(v))
		return
	if obj is HZPanel:
		if not _set_panel_prop(m, obj, prop, v):
			obj.set_meta("hz_" + str(prop), str_of(v))
		changes.dirty = true
		return
	if prop == &"partnumber":
		# the part moves to that place among the card's or background's parts (its button or field number with it)
		var pn: Variant = obj.part if obj is Dictionary and obj.has("part") else obj
		if pn is HZPart:
			var parent: Node = pn.get_parent()
			var parts: Array = _parts(parent, &"part")
			var k := clampi(integer(m, v), 1, parts.size())
			if parts[k - 1] != pn:
				parent.move_child(pn, parts[k - 1].get_index())
		return
	if prop == &"marked" and (obj is HZCard or (obj is Dictionary and obj.has("card") and not obj.has("part"))):
		if truth(m, v):
			marked[_id_of(obj)] = true
		else:
			marked.erase(_id_of(obj))
		return
	if obj is Dictionary and obj.has("part"):
		var n = obj.part
		if prop in [&"hilite", &"highlight", &"hilight"] and n is HZButton and not n.shared_hilite:
			values_of_card(int(obj.card))["h%d" % n.hz_id] = truth(m, v)
			return
		if prop == &"text" and not (n is HZShape):
			set_text(m, obj, v)
			return
		obj = n
	if prop == &"name":
		if obj is HZPart or obj is HZLayer:
			obj.hz_name = str_of(v)
			if obj is HZLayer and obj is HZCard:
				stack.data.card_names[stack.data.card_ids.find(obj.hz_id)] = obj.hz_name
		return
	if not (obj is Control):
		_warn("set " + str(prop), _t("setting the %s of a card not shown is not in Godot yet", "表示していないカードの %s を変えるのは Godot ではまだできません") % str(prop))
		return
	var c := obj as Control
	var r := Rect2(c.position, c.size)
	if prop in [&"rect", &"rectangle", &"loc", &"location", &"left", &"top", &"right", &"bottom", &"width", &"height",
			&"topleft", &"bottomright", &"botright"]:
		c.remove_meta("hz_rect_as_set")
	if obj is HZShape and _set_shape_prop(m, obj, str(prop).to_lower(), str_of(v)):
		return
	match prop:
		&"obstacle", &"walkable":
			if _walk_prop(c, prop):
				var t := str_of(v).strip_edges().to_lower()
				if t != "true" and t != "false":
					_error(m, _t("%s requires true or false", "%sにはtrueまたはfalseを指定してください") % str(prop))
				elif prop == &"obstacle":
					c.obstacle = t == "true"
				else:
					c.walkable = t == "true"
				return
		&"visible":
			c.visible = truth(m, v)
			return
		&"rect", &"rectangle":
			var n := _numbers(v)
			if n.size() == 4:
				c.position = Vector2(n[0], n[1])
				c.size = Vector2(maxf(0, n[2] - n[0]), maxf(0, n[3] - n[1]))
				# (corners the wrong way round: HyperCard keeps the rect as it was set)
				if n[2] < n[0] or n[3] < n[1]:
					c.set_meta("hz_rect_as_set", "%d,%d,%d,%d" % [n[0], n[1], n[2], n[3]])
			return
		&"loc", &"location":
			var n := _numbers(v)
			if n.size() == 2:
				c.position = Vector2(n[0], n[1]) - (r.size / 2.0).floor()
			return
		&"left":
			c.position.x = float(to_num(m, v))
			return
		&"top":
			c.position.y = float(to_num(m, v))
			return
		&"right":
			c.position.x = float(to_num(m, v)) - r.size.x
			return
		&"bottom":
			c.position.y = float(to_num(m, v)) - r.size.y
			return
		&"width":
			var w := float(to_num(m, v))
			if not obj is HZShape: # (a shape grows to the right and down: its top left stays, OShape.setSize)
				c.position.x = r.position.x + floor(r.size.x / 2.0) - floor(w / 2.0) # (the middle in whole numbers: no drift)
			c.size.x = w
			return
		&"height":
			var h := float(to_num(m, v))
			if not obj is HZShape:
				c.position.y = r.position.y + floor(r.size.y / 2.0) - floor(h / 2.0) # (the middle in whole numbers: no drift)
			c.size.y = h
			return
		&"topleft":
			var n := _numbers(v)
			if n.size() == 2:
				c.position = Vector2(n[0], n[1])
			return
		&"bottomright", &"botright":
			# (the part moves: its size stays, as HyperCard)
			var n := _numbers(v)
			if n.size() == 2:
				c.position = Vector2(n[0], n[1]) - c.size
			return
	if obj is HZPart:
		# (a field's own font, size or style is all its characters': OField.clearRunAttribute)
		if obj is HZField and prop in [&"textfont", &"textsize", &"textstyle"] and not obj.runs.is_empty():
			obj.set_run(0, obj.text.length(), {&"textfont": "font", &"textsize": "size", &"textstyle": "style"}[prop], null)
		match prop:
			&"textfont":
				obj.text_font = str_of(v)
				return
			&"textsize":
				# (0 and empty are 1: HyperZebra, HyperCard J-2.3)
				obj.text_size = maxi(1, int(to_num(m, v)) if str_of(v).strip_edges() != "" else 1)
				if obj is HZField:
					obj.text_height = obj.text_size + obj.text_size / 3  # (the new size's own: HyperCard)
				return
			&"textstyle":
				obj.text_style = str_of(v)
				return
			&"textalign":
				obj.text_align = str_of(v)
				return
			&"style":
				obj.hz_style = style_name(str_of(v))
				return
	if (obj is HZButton or obj is HZField) and prop in [&"color", &"textcolor", &"forecolor", &"foregroundcolor", &"backcolor", &"backgroundcolor"]:
		var pc = _part_color(m, v)
		if pc == null:
			return
		if prop in [&"backcolor", &"backgroundcolor"]:
			obj.back_color = pc
		else:
			obj.fore_color = pc
		return
	if obj is HZButton:
		match prop:
			&"hilite", &"highlight", &"hilight":
				obj.hilite = truth(m, v)
				return
			&"enabled":
				obj.enabled = truth(m, v)
				return
			&"showname":
				obj.show_name = truth(m, v)
				return
			&"autohilite", &"autohighlight":
				obj.auto_hilite = truth(m, v)
				return
			&"family":
				obj.family = int(to_num(m, v))
				return
			&"label":
				obj.label = str_of(v)
				return
			&"blendingmode":
				# (copy, blend and the modes HyperZebra draws: BlendModes.settable)
				var bm := str_of(v).strip_edges().to_lower()
				if not (bm == "copy" or bm in HZButton.BLENDS):
					_error(m, _t("Invalid value for property %s of %s" % ["blendingMode", _short_name(obj)],
						"%sのプロパティ%sの値が不正です" % [_short_name(obj), "blendingMode"]))
					return
				obj.blend_mode = "" if bm == "copy" else bm
				return
			&"blendinglevel", &"blendlevel":
				var lv := str_of(v).strip_edges()
				if not lv.is_valid_int() or lv.to_int() < 0 or lv.to_int() > 100:
					_error(m, _t("Invalid value for property %s of %s" % ["blendingLevel", _short_name(obj)],
						"%sのプロパティ%sの値が不正です" % [_short_name(obj), "blendingLevel"]))
					return
				obj.blend_level = lv.to_int()
				return
			&"cooldown", &"cooldownleft":
				var word := "cooldown" if prop == &"cooldown" else "cooldownLeft"
				var t := str_of(v).strip_edges()
				var n := 0.0 if t == "" else float(to_num(m, v))
				if m.stopped:
					return
				if not (n >= 0) or n > 86400:
					_error(m, _t("%s is seconds from 0 to 86400" % word, "%s is seconds from 0 to 86400" % word))
					return
				if prop == &"cooldown":
					obj.cooldown = n
				else:
					cool_start(obj, n)
				return
			&"icon":
				var key := str_of(v).strip_edges().to_lower()
				if key == "" or key == "0":
					obj.icon_id = 0
					obj.icon = null
					return
				var path: String = stack.data.icons.get(key, "")
				if path == "":
					# (no such icon: from a handler HyperCard leaves the button's icon as it was)
					return
				var id := key.to_int() if _is_number(key) else 0
				if id == 0:
					# an icon by its name: its number
					for k in stack.data.icons:
						if str(k).is_valid_int() and stack.data.icons[k] == path:
							id = str(k).to_int()
							break
				obj.icon_id = id
				obj.icon = load(path) as Texture2D
				return
			&"text":
				obj.contents = str_of(v)
				return
	if obj is HZField:
		match prop:
			&"locktext":
				obj.lock_text = truth(m, v)
				return
			&"htmltext":
				# (OpenXTalk's: the text of the HTML, its tags dropped, its paragraphs and breaks as lines: TUtil.textOfHtml)
				set_text(m, obj, "")
				obj.set_html(str_of(v))
				return
			&"rubytext":
				# the text the Aozora notation gives (|漢字《かんじ》), and its readings
				set_text(m, obj, "")
				obj.set_ruby_text(str_of(v))
				return
			&"shownchars":
				var n := float(to_num(m, v))
				if m.stopped:
					return
				obj.set_shown_chars(-1 if n < 0 else int(round(n)))
				return
			&"revealing":
				_error(m, _t("Can't set the %s of a %s" % ["revealing", "field"], "%s の %s は変えられません" % ["field", "revealing"]))
				return
			&"revealspeed":
				var n := float(to_num(m, v))
				if m.stopped:
					return
				if not (n > 0):
					_error(m, _t("%s must be above 0", "%s は 0 より大きくしてください") % "revealSpeed")
					return
				obj.reveal_speed = n
				changes.dirty = true
				return
			&"revealpause":
				if not HZField.valid_pauses(str_of(v)):
					_error(m, _t("revealPause is character=seconds, apart by commas", "revealPause は 文字=秒 をカンマで区切って書きます"))
					return
				obj.reveal_pause = str_of(v)
				changes.dirty = true
				return
			&"textoutlinewidth":
				# (the outline round the letters: card pixels past them, 0 none; HyperZebra's textOutlineWidth)
				var w := 0.0 if str_of(v).strip_edges() == "" else float(to_num(m, v))
				if m.stopped:
					return
				if not (w >= 0.0 and w <= 100.0):
					_error(m, _t("%s must be between 0 and 100", "%s は 0 から 100 までにしてください") % "textOutlineWidth")
					return
				obj.text_outline_width = w
				changes.dirty = true
				return
			&"textoutlinecolor":
				var oc = _part_color(m, v)
				if oc == null:
					return
				obj.text_outline_color = oc
				changes.dirty = true
				return
			&"revealsound":
				obj.reveal_sound = str_of(v).strip_edges()
				changes.dirty = true
				return
			&"dontwrap":
				obj.dont_wrap = truth(m, v)
				return
			&"textheight":
				obj.text_height = int(to_num(m, v))
				return
			&"showlines":
				obj.show_lines = truth(m, v)
				if obj.show_lines:
					obj.fixed_line_height = true  # (off leaves it on: HyperCard J-2.3)
				return
			&"widemargins":
				obj.wide_margins = truth(m, v)
				return
			&"fixedlineheight":
				obj.fixed_line_height = truth(m, v)
				return
			&"autotab":
				obj.auto_tab = truth(m, v)
				return
			&"autoselect", &"multiplelines":
				obj.set_meta("hz_" + str(prop), truth(m, v))
				return
			&"scroll":
				obj.set_scroll(integer(m, v))
				return
			&"text":
				set_text(m, obj, v)
				return
	c.set_meta("hz_" + str(prop), v)


## the number of cards, backgrounds, (card | background) buttons, fields, parts
func number_of(m: HZMessage, kind: StringName) -> int:
	if m.stopped:
		return 0
	match kind:
		&"cards":
			return stack.data.card_ids.size()
		&"backgrounds":
			return stack.data.background_ids.size()
		&"marked cards":
			return marked_ids().size()
		&"buttons", &"card buttons":
			return _parts(this_card, &"button").size()
		&"background buttons":
			return _parts(background_of(), &"button").size()
		&"fields", &"background fields":
			return _parts(background_of(), &"field").size()
		&"card fields":
			return _parts(this_card, &"field").size()
		&"parts", &"card parts":
			return _parts(this_card, &"part").size()
		&"background parts":
			return _parts(background_of(), &"part").size()
		&"sprites":
			# (the sprites the card shows: its own and its background's, SPRITE-GAMELOOP-SPEC-ja.md §3.4)
			return game.sprites_of(this_card).size() + game.sprites_of(background_of()).size()
		&"card sprites":
			return game.sprites_of(this_card).size()
		&"background sprites":
			return game.sprites_of(background_of()).size()
	return 0


# ---------------------------------------------------------------------------------------------- globals and HyperCard's properties

func global(name: StringName) -> Variant:
	return globals.get(name, "")


func set_global(name: StringName, v: Variant) -> void:
	globals[name] = v


func get_global_prop(m: HZMessage, prop: StringName) -> Variant:
	if prop == &"clipboard" or prop in [&"clicknode3d", &"clickpoint3d", &"clicknormal3d", &"presets3d", &"shaders3d"]:
		return fn(m, prop, [])
	if prop in [&"currentdialogue", &"dialogueauto", &"dialogueskip", &"dialoguelog"]:
		return dialogue.property(str(prop))
	# (the id alone: HyperCard's, its creator, as HyperZebra gives it)
	if prop in [&"id", &"shortid", &"longid"]:
		return "WILD"
	return props.get(str(prop), "")


func set_global_prop(m: HZMessage, prop: StringName, v: Variant) -> void:
	if m.stopped:
		return
	match prop:
		&"dialogueauto", &"dialogueskip", &"dialoguelog":
			dialogue.set_property(m, str(prop), v)
			return
		&"lockscreen":
			if truth(m, v):
				if _locks == 0:
					lock_screen(m)
			else:
				await unlock_screen(m, "", "", "", true)
			return
		&"userlevel":
			# (1 to 5: HyperCard keeps it in its range; empty is 1)
			props.userlevel = clampi(integer(m, v) if str_of(v).strip_edges() != "" else 1, 1, 5)
			return
		&"lockmessages", &"lockrecent", &"blindtyping", &"powerkeys", &"textarrows", &"lockerrordialogs":
			props[str(prop)] = truth(m, v)
			return
		&"randomseed":
			# (random() and any go by this seed from now on: the same numbers as HyperZebra's HzRandom)
			if not _rng.set_seed(str_of(v)):
				_error(m, _t("randomSeed requires a number", "randomSeed には数が要ります"))
				return
			props.randomseed = _rng.seed_text
			return
		&"dragspeed":
			# (empty is 0)
			props.dragspeed = integer(m, v) if str_of(v).strip_edges() != "" else 0
			return
		&"polysides":
			# (HyperCard J-2.3 keeps 0 and brings the others into 3..50: -1 → 3, 60 → 50; HyperZebra's ToolsUI)
			var sides := integer(m, v)
			props.polysides = sides if sides == 0 else clampi(sides, 3, 50)
			return
		&"soundchannel":
			# (a name: SOUND-MIXER-SPEC-ja.md §3.1; a channel below 1 is ignored, no error: HyperCard J-2.3)
			var named := channels.choose(str_of(v))
			if named != "":
				props.soundchannel = named
			elif integer(m, v) >= 1:
				props.soundchannel = integer(m, v)
			return
		&"playloudness":
			# (0 to 100; empty is no number here: TUtil)
			if str_of(v).strip_edges() == "" or not _is_number_loose(str_of(v).strip_edges()):
				_error(m, _t("Specify a number for playLoudness", "playLoudnessには数値を指定してください"))
				return
			props.playloudness = clampi(integer(m, v), 0, 100)
			return
	props[str(prop)] = v


## reset paint: the painting properties back to HyperCard's defaults (HyperZebra's reset paint)
func reset_paint() -> void:
	props.merge({"brush": 8, "centered": false, "filled": false, "grid": false, "linesize": 1, "multiple": false,
		"multispace": 1, "pattern": 12, "polysides": 4, "textalign": "left", "textfont": "Geneva", "textheight": 16,
		"textsize": 12, "textstyle": "plain"}, true)


## reset printing: HyperCard's print settings (HyperZebra's TUtil.resetPrinting)
func reset_printing() -> void:
	props.merge({"printmargins": "0,0,0,0", "printtextalign": "left", "printtextfont": "Geneva", "printtextheight": 16,
		"printtextsize": 10, "printtextstyle": "plain"}, true)


# ---------------------------------------------------------------------------------------------- functions

## The game's functions (HZGame.FUNCTIONS) by name
var _game_functions := {}


func _is_game_function(lower: String) -> bool:
	if _game_functions.is_empty():
		for f in HZGame.FUNCTIONS:
			_game_functions[f] = true
	return _game_functions.has(lower)


## A 3D function's value (HZWords3D; an error reported)
func words3d_fn(m: HZMessage, lower: String, args: Array) -> Variant:
	var r: Variant = HZWords3D.run(self, lower, args)
	if r is Array:
		_error(m, str(r[0]))
		return ""
	return r


## A game function's value (an error reported)
func game_fn(m: HZMessage, lower: String, args: Array) -> Variant:
	var r: Variant = game.function(m, lower, args)
	if r is Array:
		_error(m, str(r[0]))
		return ""
	return "" if r == null else r


# The number functions the generated code calls straight (GodotScriptCompiler.DIRECT_FUNCTIONS), without fn's walk
# through every name and a list of the values; fn comes to them too.

func f_random(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	var n := integer(m, v)
	return _rng.randi_range(1, n) if n >= 1 else 1


func f_length(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return str_of(v).length()


func f_abs(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	var n = to_num(m, v)
	return absf(n) if typeof(n) == TYPE_FLOAT else absi(n)


func f_round(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return _sat32(_rint(float(to_num(m, v))))


func f_trunc(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	var x := float(to_num(m, v))
	return _sat32(floorf(x) if x >= 0 else ceilf(x))


func f_sqrt(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	# (a real, as HyperZebra's realFuncSet: sqrt(49)*-1 mod 2 = 1)
	return sqrt(float(to_num(m, v)))


func f_sin(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return sin(float(to_num(m, v)))


func f_cos(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return cos(float(to_num(m, v)))


func f_tan(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return tan(float(to_num(m, v)))


func f_atan(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return atan(float(to_num(m, v)))


func f_atan2(m: HZMessage, v: Variant, w: Variant) -> Variant:
	if m.stopped:
		return ""
	return atan2(float(to_num(m, v)), float(to_num(m, w)))


func f_exp(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return exp(float(to_num(m, v)))


func f_exp1(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return _expm1(float(to_num(m, v)))


func f_exp2(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return pow(2.0, float(to_num(m, v)))


func f_ln(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return log(float(to_num(m, v)))


func f_ln1(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return _log1p(float(to_num(m, v)))


func f_log2(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return _log2(float(to_num(m, v)))


func f_log10(m: HZMessage, v: Variant) -> Variant:
	if m.stopped:
		return ""
	return log(float(to_num(m, v))) / log(10.0)


## e^x - 1 and ln(1 + x) without the digits a 1 takes from a small x (Godot has no expm1 and log1p): what the rounding of
## e^x and 1 + x did to x is taken back by the quotient
static func _expm1(x: float) -> float:
	var u := exp(x)
	if u == 1.0:
		return x
	if u == INF or u - 1.0 == -1.0:
		return u - 1.0
	return (u - 1.0) * x / log(u)


static func _log1p(x: float) -> float:
	var u := 1.0 + x
	if u == 1.0:
		return x
	return log(u) if u == INF or u <= 0.0 else log(u) * x / (u - 1.0)


## log2 by the exponent and the rest, so a power of two gives a whole number (SaneMath.log2)
static func _log2(x: float) -> float:
	if not (x > 0.0 and x < INF):
		return log(x)
	var e := clampf(roundf(log(x) / log(2.0)), -1022.0, 1023.0)
	return e + log(x / pow(2.0, e)) / log(2.0)


## HyperTalk's compound and annuity, which are SANE's (SaneMath.compound, SaneMath.annuity)
static func _compound(rate: float, periods: float) -> float:
	if is_nan(rate) or is_nan(periods) or rate < -1.0:
		return NAN
	if is_inf(periods):
		return NAN if rate == 0.0 else INF if (rate > 0.0) == (periods > 0.0) else 0.0
	var base := 1.0 + rate
	var added := base - 1.0
	var lost := (1.0 - (base - added)) + (rate - added)
	if lost == 0.0 or is_inf(rate):
		return pow(base, periods)
	var rest := periods * (lost / base)
	return pow(base, periods) * exp(rest) if absf(rest) < 1.0 else exp(periods * _log1p(rate))


static func _annuity(rate: float, periods: float) -> float:
	if is_nan(rate) or is_nan(periods) or rate < -1.0:
		return NAN
	if rate == 0.0:
		return periods
	if periods == 0.0:
		return 0.0
	if rate == INF:
		return 0.0 if periods > 0.0 else -INF
	var power := -periods * _log1p(rate)
	return (-_expm1(power) if absf(power) < 1.0 else 1.0 - _compound(rate, -periods)) / rate


## audioLevel([track]), audioOnset([track]), audioBands(n [, track]) of the timeline playing (TimelineWords.function)
func _audio_fn(m: HZMessage, name: String, args: Array) -> Variant:
	var bands := name == "audiobands"
	var n := 0
	var track = null
	var track_at := 1 if bands else 0
	if bands:
		if args.size() < 1 or str_of(args[0]).strip_edges() == "":
			_error(m, _t("Use audioBands(<count> [, <track>])", "audioBands(<数> [, <トラック>]) と書きます"))
			return ""
		var t0 := str_of(args[0]).strip_edges()
		if not t0.is_valid_float():
			_error(m, _t("Expected a number: %s", "数値が必要です: %s") % str_of(args[0]))
			return ""
		n = int(floor(t0.to_float() + 0.5))
		if n < 1 or n > 32:
			_error(m, _t("audioBands gives 1 to %d bands", "audioBands の帯域数は 1〜%d です") % 32)
			return ""
	if args.size() > track_at + 1:
		_error(m, _t("Too many parameters for %s", "%s の引数が多すぎます") % name)
		return ""
	if args.size() > track_at and str_of(args[track_at]).strip_edges() != "":
		track = str_of(args[track_at])
	var kind := "bands" if bands else ("level" if name == "audiolevel" else "onset")
	if stack == null:
		return HZTimelines.silence(kind, n)
	var r = timelines.audio(m, kind, track, n)
	return "" if r == null else r


func fn(m: HZMessage, name: StringName, args: Array) -> Variant:
	if m.stopped:
		return ""
	if _is_game_function(str(name)):
		return game_fn(m, str(name), args)
	if HZWords3D.handles(str(name)):
		return words3d_fn(m, str(name), args)
	if HZData.handles(str(name)):
		return _data_fn(m, str(name), args)
	var a0: Variant = args[0] if args.size() > 0 else ""
	match name:
		&"audiolevel", &"audioonset", &"audiobands":
			return _audio_fn(m, str(name), args)
		&"ticks":
			return Time.get_ticks_msec() * 60 / 1000
		&"seconds", &"secs":
			return HZDates.now()
		&"milliseconds", &"millisecs":
			var tz := Time.get_time_zone_from_system()
			return int((Time.get_unix_time_from_system() + int(tz.get("bias", 0)) * 60 + HZDates.MAC_EPOCH) * 1000.0)
		&"date", &"shortdate":
			return HZDates.format(HZDates.now(), "short date")
		&"longdate", &"englishdate":
			return HZDates.format(HZDates.now(), "long date")
		&"abbrdate", &"abbrevdate", &"abbreviateddate":
			return HZDates.format(HZDates.now(), "abbrev date")
		&"time", &"shorttime", &"abbrtime", &"abbrevtime":
			return HZDates.format(HZDates.now(), "short time")
		&"longtime", &"englishtime":
			return HZDates.format(HZDates.now(), "long time")
		&"mouse":
			return "down" if Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT) else "up"
		&"mouseh":
			return int(this_card.get_local_mouse_position().x) if this_card else 0
		&"mousev":
			return int(this_card.get_local_mouse_position().y) if this_card else 0
		&"mouseloc":
			var p := this_card.get_local_mouse_position() if this_card else Vector2.ZERO
			return "%d,%d" % [p.x, p.y]
		&"mouseclick":
			return Input.is_mouse_button_pressed(MOUSE_BUTTON_LEFT)
		&"clickh":
			return int(_click.x)
		&"clickv":
			return int(_click.y)
		&"clickloc":
			return "%d,%d" % [_click.x, _click.y]
		&"shiftkey":
			return "down" if Input.is_key_pressed(KEY_SHIFT) else "up"
		&"optionkey":
			return "down" if Input.is_key_pressed(KEY_ALT) else "up"
		&"commandkey", &"cmdkey":
			return "down" if Input.is_key_pressed(KEY_META) or Input.is_key_pressed(KEY_CTRL) else "up"
		&"controlkey":
			return "down" if Input.is_key_pressed(KEY_CTRL) else "up"
		&"capslockkey":
			return "down" if Input.is_key_label_pressed(KEY_CAPSLOCK) else "up"
		&"keysdown":
			return keys_down()
		&"result":
			return result
		&"selection", &"selectedtext":
			return _text_state(_sel, "text")
		&"selectedchunk":
			return _text_state(_sel, "chunk")
		&"selectedline":
			return _text_state(_sel, "line")
		&"clickline":
			return _click_text.line
		&"clickchunk":
			return _click_text.chunk
		&"clicktext":
			return _click_text.text
		&"selectedfield":
			return _text_state(_sel, "field")
		&"foundtext":
			return _text_state(_found, "text")
		&"foundchunk":
			return _text_state(_found, "chunk")
		&"foundline":
			return _text_state(_found, "line")
		&"foundfield":
			return _text_state(_found, "field")
		&"tool":
			return tool + " tool"
		&"paramcount":
			return m.args.size()
		&"clipboard":
			if DisplayServer.has_feature(DisplayServer.FEATURE_CLIPBOARD):
				return DisplayServer.clipboard_get()
			return _clipboard
		&"params":
			if m.params_text != null:
				return m.params_text
			# the message as it was sent: probe "a","b c" / f("1","a b")
			var quoted := PackedStringArray()
			for v in m.args:
				quoted.append("\"" + str_of(v) + "\"")
			if m.is_function:
				return str(m.name) + "(" + ",".join(quoted) + ")"
			return str(m.name) + ("" if quoted.is_empty() else " " + ",".join(quoted))
		&"param":
			var n := integer(m, a0)
			return m.name if n == 0 else m.arg(n - 1)
		&"random":
			return f_random(m, a0)
		&"length", &"len":
			return f_length(m, a0)
		&"abs":
			return f_abs(m, a0)
		&"round":
			if args.size() > 1:
				var p := pow(10.0, float(to_num(m, args[1])))
				return float(round(float(to_num(m, a0)) * p) / p)
			return f_round(m, a0)
		&"trunc":
			return f_trunc(m, a0)
		&"sqrt":
			return f_sqrt(m, a0)
		&"sin":
			return f_sin(m, a0)
		&"cos":
			return f_cos(m, a0)
		&"tan":
			return f_tan(m, a0)
		&"atan":
			return f_atan(m, a0)
		&"acos", &"asin":
			# (OpenXTalk / LiveCode: in radians, NAN outside -1 to 1, as TUtil's; Godot's own clamp)
			var v := float(to_num(m, a0))
			if absf(v) > 1.0:
				return NAN
			return acos(v) if name == &"acos" else asin(v)
		&"atan2":
			return f_atan2(m, a0, args[1] if args.size() > 1 else 1)
		&"exp":
			return f_exp(m, a0)
		&"exp1":
			return f_exp1(m, a0)
		&"exp2":
			return f_exp2(m, a0)
		&"ln":
			return f_ln(m, a0)
		&"ln1":
			return f_ln1(m, a0)
		&"log2":
			return f_log2(m, a0)
		&"log10":
			return f_log10(m, a0)
		&"chartonum":
			# HyperCard's return is CR (13), HyperZebra's line end \n; a Japanese stack counts Shift-JIS bytes (ｱ = 177,
			# あ = 130: the first byte)
			var s := str_of(a0)
			if s.length() == 0:
				return 0
			var c := s.unicode_at(0)
			if c == 10:
				return 13
			if c == 13:
				return 10
			if c >= 128 and _oxt():
				# (an OpenXTalk stack's bytes are Mac OS Roman, the engine's native text on a Mac: charToNum("•") = 165)
				var at := HZFiles.MAC_ROMAN.find(char(c))
				return 0x80 + at if at >= 0 else c
			if c >= 128 and stack != null and stack.data.text_encoding == "japanese":
				# (the character's first Shift-JIS byte: 漢 = 138, ¥ = 92; where the system has no Shift-JIS, the table below)
				var sj := HZMacJapanese.encode(String.chr(c))
				if sj.size() >= 1 and sj[0] != 0 and sj[0] != 63:
					return sj[0]
				if c >= 0xFF61 and c <= 0xFF9F:
					return c - 0xFF61 + 0xA1
				if (c >= 0x3041 and c <= 0x3093) or (c >= 0xFF10 and c <= 0xFF19) or (c >= 0xFF21 and c <= 0xFF5A):
					return 0x82
				if c >= 0x30A1 and c <= 0x30F6:
					return 0x83
			return c
		&"numtochar":
			var i := integer(m, a0)
			if i <= 0 or i > 65535:
				return ""
			if i == 13:
				return "\n"
			if i == 10:
				return "\r"
			# (92 is the yen sign of a Japanese stack, as its text reads that byte: numToChar(92) = "¥")
			if i == 92 and stack != null and stack.data.text_encoding == "japanese":
				return "¥"
			# (an OpenXTalk stack's bytes are Mac OS Roman: numToChar(165) = "•")
			if i >= 128 and i <= 255 and _oxt():
				return HZFiles.MAC_ROMAN[i - 128]
			if i >= 0xA1 and i <= 0xDF and stack != null and stack.data.text_encoding == "japanese":
				return char(0xFF61 + i - 0xA1)
			return char(i)
		&"annuity":
			var rate := float(to_num(m, a0))
			var n := float(to_num(m, args[1] if args.size() > 1 else 0))
			return _annuity(rate, n)
		&"compound":
			var rate := float(to_num(m, a0))
			return _compound(rate, float(to_num(m, args[1] if args.size() > 1 else 0)))
		&"localizedtext":
			# (the stack's own translation into the language in use, {1}, {2}… replaced by the values: HZLanguages)
			if args.is_empty():
				_error(m, _t("localizedText requires a text and optional values for {1}, {2}…",
					"localizedTextには文と、{1}、{2}…に入れる値(省略可)が必要です"))
				return ""
			return stack_languages().localized_text(str_of(a0), args.slice(1).map(str_of))
		&"toupper", &"upper":
			return str_of(a0).to_upper()
		&"tolower", &"lower":
			return str_of(a0).to_lower()
		&"trim":
			return str_of(a0).strip_edges()
		&"format":
			return format_text(str_of(a0), args.slice(1).map(str_of))
		&"isnumber":
			return _is_number(a0)
		&"lineoffset", &"itemoffset", &"wordoffset":
			return _unit_offset(m, str(name), args)
		&"offset":
			var needle := str_of(a0)
			if needle == "":
				return 0
			return HZFind.fold(str_of(args[1] if args.size() > 1 else "")).find(HZFind.fold(needle)) + 1
		&"max", &"min", &"sum", &"average", &"avg":
			var nums: Array = []
			var values: Array = args
			if args.size() == 1:
				values = Array(str_of(a0).split(","))
				# (the items as Java's split gives them: no empty ones at the end)
				while values.size() > 1 and str(values[values.size() - 1]) == "":
					values.pop_back()
			for v in values:
				# empty or blanks count as 0 (HyperCard J-2.3: max(-3, " ") = 0, average(empty, 4) = 2)
				nums.append(0.0 if str_of(v).strip_edges() == "" else float(to_num(m, v)))
			if nums.is_empty():
				return 0
			# (reals, as HyperCard computes them in SANE: max(-7,-9) mod 2 = 1; HyperZebra's realFuncSet)
			match name:
				&"max":
					return float(nums.max())
				&"min":
					return float(nums.min())
				&"sum":
					return float(nums.reduce(func(a: float, b: float) -> float: return a + b, 0.0))
				_:
					return float(nums.reduce(func(a: float, b: float) -> float: return a + b, 0.0) / nums.size())
		&"number":
			return to_num(m, a0)
		&"space":
			return " ".repeat(maxi(0, integer(m, a0))) if args.size() > 0 else " "
		&"urlencode":
			# (as Java's URLEncoder: a space is +, * stays)
			return str_of(a0).uri_encode().replace("%20", "+").replace("~", "%7E").replace("%2A", "*")
		&"urldecode":
			return str_of(a0).replace("+", " ").uri_decode()
		&"numtobyte":
			return byte_char(int(floor(float(to_num(m, a0)))) & 255)
		&"bytetonum":
			var bs := str_of(a0)
			return 0 if bs.is_empty() else bytes_of(bs.substr(0, 1))[0]
		&"base64encode":
			return _base64_encode(str_of(a0))
		&"base64decode":
			var raw = _base64_decode(str_of(a0))
			if raw == null:
				_error(m, _t("base64Decode: not base 64 data", "base64Decode: base 64 のデータではありません"))
				return ""
			return byte_string(raw)
		&"textencode", &"textdecode":
			if args.size() < 1 or args.size() > 2:
				_error(m, _t("%s requires one or two arguments: %s" % [("textEncode" if name == &"textencode" else "textDecode"),
					("textEncode(text, \"UTF-8\")" if name == &"textencode" else "textDecode(data, \"UTF-8\")")],
					"%sには1つか2つの引数が必要です: %s" % [("textEncode" if name == &"textencode" else "textDecode"),
					("textEncode(text, \"UTF-8\")" if name == &"textencode" else "textDecode(data, \"UTF-8\")")]))
				return ""
			var enc := str_of(args[1]) if args.size() > 1 else "native"
			var t = text_encode(str_of(a0), enc) if name == &"textencode" else text_decode(str_of(a0), enc)
			if t == null:
				_error(m, _t("Unknown text encoding: %s" % enc, "知らないテキストエンコーディングです: %s" % enc))
				return ""
			return t
		&"md5digest":
			return HZData.digest(self, str_of(a0), "MD5")
		&"sha1digest":
			return HZData.digest(self, str_of(a0), "SHA-1")
		&"replace":
			return str_of(a0).replace(str_of(args[1] if args.size() > 1 else ""), str_of(args[2] if args.size() > 2 else ""))
		&"replacetext":
			if args.size() != 3:
				_error(m, _t("replaceText requires three arguments: a string, a regular expression and replacement text",
					"replaceTextには文字列、正規表現、置き換える文字列の3つの引数が必要です"))
				return ""
			var r = HZRegex.replace_text(str_of(a0), str_of(args[1]), str_of(args[2]))
			if r == null:
				_error(m, _t(HZRegex.err[0], HZRegex.err[1]))
				return ""
			return r
		&"matchtext", &"matchchunk":
			if args.size() < 2:
				_error(m, _t("matchText requires a string, a regular expression and optional result variables",
					"matchTextには文字列と正規表現(と結果を入れる変数)が必要です") if name == &"matchtext" else
					_t("matchChunk requires a string, a regular expression and optional position variables",
					"matchChunkには文字列と正規表現(と位置を入れる変数)が必要です"))
				return ""
			return regex_vars(m, name, args.slice(0, 2))[0]
		&"jsonvalue":
			if args.size() != 2:
				_error(m, _t("JSONValue requires two arguments: a JSON string and a key", "JSONValueにはJSON文字列とキーの2つの引数が必要です"))
				return ""
			var r = HZCollection.json_value(str_of(a0), str_of(args[1]))
			if r == null:
				_collection_error(m)
				return ""
			return r
		&"stacks":
			# (the open stacks, each on a line: the one stack the game is made of)
			return (stack.data.stack_name if stack != null else "") + "\n"
		&"diskspace", &"heapspace", &"stackspace", &"freesize":
			return 1073741824 if name == &"diskspace" else 67108864
		&"suspended":
			return false
		&"language":
			return props.get("language", "English")
		&"menus":
			# (each name on a line of its own, the last one too: HyperCard)
			var out := ""
			for n in menus_model.names():
				out += n + "\n"
			return out
		&"windows":
			var out := ""
			for n in window_names():
				out += n + "\n"
			return out
		&"interpreter", &"xionname":
			return "HyperZebra"
		&"version", &"shortversion", &"xionversion":
			return stack.data.hz_version if stack != null else "3.0"
		&"longversion":
			return stack.data.hz_long_version if stack != null else "03008000"
		&"systemversion":
			# (the Macintosh System HyperCard's scripts expect, one number as HyperZebra gives it: 7.5.5 → 7.55, so
			# the systemVersion < 10 compares)
			return "7.55"
		&"environment":
			return "development" if OS.has_feature("editor") else "player"
		&"platform":
			# (OpenXTalk's names, as HyperZebra gives them (TUtil); a browser is HTML5)
			match OS.get_name():
				"macOS":
					return "MacOS"
				"Windows":
					return "Win32"
				"Web":
					return "HTML5"
			return "Linux"
		&"specialfolderpath":
			return special_folder(str_of(a0))
		&"screenrect":
			var s := DisplayServer.screen_get_size()
			return "0,0,%d,%d" % [s.x, s.y]
		&"screenloc":
			# (OpenXTalk: the centre of the screenRect, TUtil)
			var sl := DisplayServer.screen_get_size()
			return "%d,%d" % [sl.x / 2, sl.y / 2]
		&"screenrects", &"workingscreenrects", &"workingscreenrect":
			# (OpenXTalk: one rect a line, each screen's; the working ones without the menu bar and dock; the working
			# screenRect the main screen's, SwingUiHost.screenRects)
			var working := name != &"screenrects"
			var rects: PackedStringArray = []
			var screens: Array = [DisplayServer.get_primary_screen()] if name == &"workingscreenrect" else range(maxi(1, DisplayServer.get_screen_count()))
			for i in screens:
				var r := DisplayServer.screen_get_usable_rect(i) if working else Rect2i(DisplayServer.screen_get_position(i), DisplayServer.screen_get_size(i))
				rects.append("%d,%d,%d,%d" % [r.position.x, r.position.y, r.end.x, r.end.y])
			return "\n".join(rects)
		&"sound":
			return channels.sound(channels.current())
		&"key", &"keys":
			# (the keys of v: a collection's keys; the keys alone: none pressed)
			if args.size() > 0 and name == &"keys":
				var k = keys_of(a0)
				if k == null:
					HZCollection.err = []
					_collection_error(m)
					return ""
				return k
			return ""
		&"char":
			return char(integer(m, a0))
	_error(m, _t("Not in Godot yet: the function ", "Godot ではまだ使えない関数です: ") + str(name))
	return ""


# ---------------------------------------------------------------------------------------------- dialogs, the message box, errors

## The answer and ask dialogs open now
var _dialogs := 0


func answer(m: HZMessage, prompt: Variant, buttons: Array = []) -> String:
	if m.stopped:
		return ""
	var names: Array = buttons.map(func(b: Variant) -> String: return str_of(b))
	if names.is_empty():
		names = ["OK"]
	if _headless:
		# (no window: the default button, the last one named, as hz run answers)
		print("answer: ", str_of(prompt), " -> ", names[-1])
		result = ""
		return names[-1]
	var d := HZDialog.make(shown_lines(str_of(prompt)), names, null, names.map(shown_name))
	_layer.add_child(d)
	_dialogs += 1
	var r: String = await d.closed
	_dialogs -= 1
	d.queue_free()
	result = ""
	return r


func ask(m: HZMessage, prompt: Variant, default_text: Variant = "") -> String:
	if m.stopped:
		return ""
	if _headless:
		# (no window: OK with the default text, as hz run answers)
		print("ask: ", str_of(prompt), " -> ", str_of(default_text))
		result = ""
		return str_of(default_text)
	var d := HZDialog.make(shown_lines(str_of(prompt)), ["OK", _t("Cancel", "キャンセル")], str_of(default_text))
	_layer.add_child(d)
	_dialogs += 1
	var r: String = await d.closed
	_dialogs -= 1
	d.queue_free()
	if r == HZDialog.CANCELLED:
		result = "Cancel"
		return ""
	result = ""
	return r


func _message_box() -> void:
	if _msg != null:
		return
	_msg = PanelContainer.new()
	var sb := StyleBoxFlat.new()
	sb.bg_color = Color.WHITE
	sb.border_color = Color.BLACK
	sb.set_border_width_all(1)
	sb.set_content_margin_all(3)
	_msg.add_theme_stylebox_override("panel", sb)
	_msg.set_anchors_preset(Control.PRESET_BOTTOM_WIDE)
	_msg.offset_top = -30
	_msg_line = LineEdit.new()
	_msg_line.editable = false
	_msg_line.add_theme_color_override("font_uneditable_color", Color.BLACK)
	_msg_line.add_theme_stylebox_override("read_only", StyleBoxEmpty.new())
	_msg_line.add_theme_font_override("font", HZDraw.font("", ""))
	_msg.add_child(_msg_line)
	_layer.add_child(_msg)


func put_message(m: HZMessage, v: Variant) -> void:
	if m.stopped:
		return
	_message_box()
	_msg.visible = true
	_msg_line.text = str_of(HZCollection.display(v))
	if _headless:
		print(_msg_line.text) # (no window: what goes into the message box is a line of output, as hz run prints it)


func message_text() -> String:
	return _msg_line.text if _msg_line != null else ""


func show_message(m: HZMessage, show: bool) -> void:
	if m.stopped:
		return
	_message_box()
	_msg.visible = show


## An error of a script: everything stops, as on HyperCard
## The script errors told so far (HZTweens: whether a handler it called ended in one)
var error_count := 0


func _error(m: HZMessage, text: String) -> void:
	if _trapping > 0:
		# (inside an OpenXTalk try: the catch part runs, no dialog; the first error is the one it gets)
		if _trapped == null:
			_trapped = text
		if m != null:
			m.stopped = true
		return
	if _quiet > 0:
		# (sort's key on a card that has no such field: an empty key, no error; HyperCard J-2.3)
		_quiet_failed = true
		return
	if m != null:
		if m.stopped:
			return
		m.stopped = true
	error_count += 1
	if props.get("lockerrordialogs", false) and not _in_error_dialog:
		# (HyperCard 2: no dialog, the message errorDialog with the text goes to the card, once the handlers have ended)
		_post_later.call_deferred(this_card, &"errorDialog", [text])
		return
	if _headless or _in_error_dialog:
		# (no window: the error is a line of output, no dialog waits)
		printerr("HyperZebra: " + text)
		return
	push_error("HyperZebra: " + text)
	if _error_box != null and is_instance_valid(_error_box):
		# (one dialog at a time: what comes while it is up is a line of output)
		printerr("HyperZebra: " + text)
		return
	var d := HZDialog.make(_t("Script error: ", "スクリプトのエラー: ") + text, ["OK"])
	_error_box = d
	_layer.add_child(d)
	d.closed.connect(func(_v: String) -> void:
		_error_box = null
		d.queue_free())


## The script error's dialog while it is up: as HyperCard's, nothing else runs till it is closed (no idle, no message sent
## in time, nothing queued; _process), so an error in idle is not a dialog every frame, each one's shade over the last
var _error_box: Node = null


## Above 0: inside a try (HZTalk._exec_try): an error stops the handlers up to it and is kept in _trapped for its catch
var _trapping := 0
var _trapped: Variant = null


## Above 0: an error leaves no dialog and stops nothing, it only sets _quiet_failed (sort's keys)
var _quiet := 0
var _quiet_failed := false


## A line HyperZebra could not make into GDScript
func unsupported(m: HZMessage, line: String, at: int) -> void:
	var where := ""
	if m.me is Node:
		where = str((m.me as Node).get_script().resource_path.get_file()) if (m.me as Node).get_script() != null else ""
	_error(m, _t("Not in Godot yet (%s, line %d): %s", "Godot ではまだ動きません(%s の %d 行目): %s") % [where, at, line.strip_edges()])


## Something approximated, told once in the output
func _warn(key: String, text: String) -> void:
	if _warned.has(key):
		return
	_warned[key] = true
	push_warning("HyperZebra: " + text)


## exit to HyperCard
func stop(m: HZMessage) -> Variant:
	m.stopped = true
	return STOP


# ---------------------------------------------------------------------------------------------- waiting

func wait(m: HZMessage, n: Variant, unit: StringName) -> void:
	if m.stopped:
		return
	var t := float(to_num(m, n))
	if m.stopped:
		return
	var secs := t if unit == &"seconds" else (t / 1000.0 if unit == &"milliseconds" else t / 60.0)
	if secs > 0:
		await get_tree().create_timer(secs).timeout


## Between the rounds of a repeat: lets the screen draw when the loop has run long enough (8 ms). Command-period stops.
## quiet: the loop only computes (the compiler found it: nothing it does shows, and it reads no input or clock). Such a
## loop draws at 8 ms the first time, which shows what was changed before it, and then every 30 ms: waiting for a frame
## every 8 ms took half of a Web export's time.
func tick(m: HZMessage, quiet: bool = false) -> bool:
	var budget := 8000
	if not quiet:
		_quiet_frame = -1
	elif _quiet_frame == Engine.get_process_frames():
		budget = 30000
	if Time.get_ticks_usec() - _frame_start > budget:
		await get_tree().process_frame
		_frame_start = Time.get_ticks_usec()
		_quiet_frame = Engine.get_process_frames() if quiet else -1
		if Input.is_key_pressed(KEY_PERIOD) and (Input.is_key_pressed(KEY_META) or Input.is_key_pressed(KEY_CTRL)):
			m.stopped = true
	return m.stopped


func next_frame(m: HZMessage) -> bool:
	await get_tree().process_frame
	_frame_start = Time.get_ticks_usec()
	return m.stopped


# ---------------------------------------------------------------------------------------------- the screen

## The card as it is on the screen now
func _capture() -> Texture2D:
	if DisplayServer.get_name() == "headless":
		return null
	var img := get_viewport().get_texture().get_image()
	if img == null or img.is_empty():
		return null
	var xf := get_viewport().get_final_transform() * stack.get_global_transform_with_canvas()
	var r := Rect2i(xf * Rect2(Vector2.ZERO, stack.size))
	r = r.intersection(Rect2i(Vector2i.ZERO, img.get_size()))
	if r.size.x > 0 and r.size.y > 0:
		img = img.get_region(r)
	return ImageTexture.create_from_image(img)


func _overlay(tex: Texture2D) -> TextureRect:
	var t := TextureRect.new()
	t.texture = tex
	t.expand_mode = TextureRect.EXPAND_IGNORE_SIZE
	t.stretch_mode = TextureRect.STRETCH_SCALE
	t.mouse_filter = Control.MOUSE_FILTER_STOP
	var xf := stack.get_global_transform_with_canvas()
	t.position = xf.origin
	t.size = stack.size * xf.get_scale()
	_layer.add_child(t)
	return t


## lock screen counts: each unlock takes one back (HyperCard 2)
var _locks := 0


func lock_screen(m: HZMessage) -> void:
	if m.stopped or stack == null:
		return
	_locks += 1
	props.lockscreen = true
	if _frozen != null:
		return
	_frozen = _overlay(_capture())


func unlock_screen(m: HZMessage, e_name: String = "", e_speed: String = "", e_to: String = "", all: bool = false) -> void:
	_locks = 0 if all else maxi(0, _locks - 1)
	if _locks > 0:
		return
	if _frozen == null:
		props.lockscreen = false
		return
	if e_name != "" and not m.stopped:
		var f := _frozen
		_frozen = null
		props.lockscreen = false
		await _animate(f, [[e_name, e_speed, e_to]])
		return
	if _effects.size() > 0:
		var f := _frozen
		_frozen = null
		props.lockscreen = false
		await _animate(f, _effects.duplicate())
		_effects.clear()
		return
	_unfreeze()


func _unfreeze() -> void:
	if _frozen != null:
		_frozen.queue_free()
		_frozen = null
	props.lockscreen = false


## visual effect: for the next go (or unlock screen)
func visual(m: HZMessage, e_name: String, e_speed: String = "", e_to: String = "") -> void:
	if m.stopped:
		return
	_effects.append([e_name, e_speed, e_to])


func _transition(before: Texture2D, effects: Array) -> void:
	await _animate(_overlay(before), effects)


const _EFFECT_SHADER := """
shader_type canvas_item;
uniform float progress = 0.0;
uniform int mode = 0;
uniform vec2 cells = vec2(128.0, 86.0);
float rnd(vec2 c) { return fract(sin(dot(c, vec2(12.9898, 78.233))) * 43758.5453); }
void fragment() {
	vec2 p = UV;
	vec2 q = UV;
	bool old = true;
	float d = length((p - 0.5) * vec2(1.0, 0.67)) / 0.6;
	if (mode == 0) { old = rnd(floor(p * cells)) >= progress; }
	else if (mode == 1) { old = p.x < 1.0 - progress; }
	else if (mode == 2) { old = p.x > progress; }
	else if (mode == 3) { old = p.y < 1.0 - progress; }
	else if (mode == 4) { old = p.y > progress; }
	else if (mode == 5) { old = d > progress; }
	else if (mode == 6) { old = d < 1.0 - progress; }
	else if (mode == 7) { old = abs(p.x - 0.5) > progress * 0.5; }
	else if (mode == 8) { old = abs(p.x - 0.5) < 0.5 - progress * 0.5; }
	else if (mode == 9) { old = fract(p.y * 12.0) > progress; }
	else if (mode == 10) { vec2 c = floor(p * 8.0); float ph = mod(c.x + c.y, 2.0) * 0.5; old = fract(p.y * 8.0) > clamp(progress * 2.0 - ph * 2.0, 0.0, 1.0); }
	else if (mode == 11) { old = max(abs(p.x - 0.5), abs(p.y - 0.5)) * 2.0 > progress; }
	else if (mode == 12) { old = max(abs(p.x - 0.5), abs(p.y - 0.5)) * 2.0 < 1.0 - progress; }
	else if (mode == 13) { q = p + vec2(progress, 0.0); old = q.x <= 1.0; }
	else if (mode == 14) { q = p - vec2(progress, 0.0); old = q.x >= 0.0; }
	else if (mode == 15) { q = p + vec2(0.0, progress); old = q.y <= 1.0; }
	else if (mode == 16) { q = p - vec2(0.0, progress); old = q.y >= 0.0; }
	else if (mode == 17) { old = p.y < 1.0 - progress; q = vec2(p.x, p.y / max(0.001, 1.0 - progress)); }
	else if (mode == 18) { old = p.y > progress; q = vec2(p.x, (p.y - progress) / max(0.001, 1.0 - progress)); }
	else if (mode == 19) { old = abs(p.y - 0.5) < 0.5 - progress * 0.5; q = vec2(p.x, 0.5 + (p.y - 0.5) / max(0.001, 1.0 - progress)); }
	else if (mode == 20) { old = progress < 0.5; }
	COLOR = old ? texture(TEXTURE, q) : vec4(0.0);
}
"""
var _effect_shader: Shader


func _mode(e_name: String) -> int:
	var n := e_name.to_lower().replace("venetian blinds", "blinds").replace("barn door", "barndoor")
	if n.begins_with("dissolve") or n.begins_with("fade"):
		return 0
	if n.contains("wipe"):
		return 2 if n.contains("right") else (3 if n.contains("up") else (4 if n.contains("down") else 1))
	if n.contains("scroll") or n.contains("push"):
		return 14 if n.contains("right") else (15 if n.contains("up") else (16 if n.contains("down") else 13))
	if n.contains("iris"):
		return 6 if n.contains("close") else 5
	if n.contains("barndoor"):
		return 8 if n.contains("close") else 7
	if n.contains("blinds"):
		return 9
	if n.contains("checkerboard"):
		return 10
	if n.contains("zoom"):
		return 12 if n.contains("close") or n.contains("in") else 11
	if n.contains("shrink"):
		return 18 if n.contains("bottom") else (19 if n.contains("center") or n.contains("centre") else 17)
	if n.contains("stretch"):
		return 4 if n.contains("top") else (3 if n.contains("bottom") else 7)
	if n.contains("plain") or n.contains("cut"):
		return -1
	return 0


## HyperCard J-2.3's own effects: the ticks (1/60 s) each takes at very fast, fast, normal, slow, very slow (HyperZebra's
## HzEffects.HC_TICKS, measured in HyperCard J-2.3), in the order of _hc_effect
const HC_TICKS := [
	[2, 15, 30, 66, 197], [1, 12, 25, 53, 158], [1, 12, 24, 53, 157], [3, 17, 32, 69, 203], [1, 6, 12, 26, 75],
	[1, 24, 46, 101, 299], [1, 13, 26, 57, 169], [1, 13, 26, 57, 168], [2, 9, 18, 40, 118], [2, 9, 18, 40, 119],
	[2, 9, 18, 40, 118], [2, 9, 18, 40, 119], [1, 12, 25, 53, 158], [1, 13, 24, 54, 157], [1, 10, 20, 42, 126],
	[1, 10, 20, 42, 126], [1, 21, 42, 92, 273], [1, 7, 13, 27, 77], [4, 14, 27, 59, 173], [4, 14, 27, 59, 173],
	[5, 14, 27, 59, 173], [3, 15, 28, 61, 180], [3, 15, 29, 61, 179], [3, 15, 28, 61, 180], [4, 9, 19, 40, 118],
	[4, 9, 18, 40, 119], [3, 10, 18, 40, 119], [4, 10, 18, 40, 118]]


## The number of a HyperCard effect in HC_TICKS (plain 0 … push down 27), -1 for HyperZebra's own ones
func _hc_effect(e_name: String) -> int:
	var n := e_name.to_lower().replace("venetian blinds", "blinds").replace("barn door", "barndoor").replace("centre", "center")
	var dir := 0 if n.contains("left") else (1 if n.contains("right") else (2 if n.contains("up") else (3 if n.contains("down") else -1)))
	if n.begins_with("plain") or n.begins_with("cut"):
		return 0
	if n.contains("barndoor"):
		return 2 if n.contains("close") else 1
	if n.begins_with("dissolve"):
		return 3
	if n.contains("blinds"):
		return 4
	if n.contains("checkerboard"):
		return 5
	if n.contains("iris"):
		return 7 if n.contains("close") else 6
	if n.contains("scroll") and dir >= 0:
		return 8 + dir
	if n.contains("wipe") and dir >= 0:
		return 12 + dir
	if n.contains("zoom"):
		return 17 if n.contains("close") or n.contains(" in") else 16
	if n.contains("shrink"):
		return 18 if n.contains("top") else (19 if n.contains("bottom") else 20)
	if n.contains("stretch"):
		return 21 if n.contains("top") else (22 if n.contains("bottom") else 23)
	if n.contains("push") and dir >= 0:
		return 24 + dir
	return -1


## The speed of an effect: 0 very fast, 1 fast, 2 normal, 3 slow(ly), 4 very slow(ly)
static func _speed_of(speed: String) -> int:
	var s := speed.to_lower()
	if s.contains("fast") or s.contains("quick"):
		return 0 if s.contains("very") else 1
	if s.contains("slow"):
		return 4 if s.contains("very") else 3
	return 2


## The seconds an effect takes: HyperCard's own ones HyperCard's time, HyperZebra's own 0.1, 0.25, 0.5, 1 or 2 seconds
func _effect_time(e_name: String, speed: String) -> float:
	var k := _hc_effect(e_name)
	var sp := _speed_of(speed)
	if k >= 0:
		return float(HC_TICKS[k][sp]) / 60.0
	return [0.1, 0.25, 0.5, 1.0, 2.0][sp]


## Effects with no picture to draw: their time passes
func _wait_effects(effects: Array) -> void:
	var total := 0.0
	for e in effects:
		total += _effect_time(str(e[0]), str(e[1]))
	if total > 0.0:
		await get_tree().create_timer(total).timeout


## The card shown under over (the picture before), over taken away by the effects one after another
func _animate(over: TextureRect, effects: Array) -> void:
	if _effect_shader == null:
		_effect_shader = Shader.new()
		_effect_shader.code = _EFFECT_SHADER
	var i := 0
	while i < effects.size():
		var e: Array = effects[i]
		var to := str(e[2]).to_lower()
		var colour := Color.BLACK if to == "black" else (Color.WHITE if to == "white" else (Color(0.5, 0.5, 0.5) if to == "gray" or to == "grey" else Color(0, 0, 0, 0)))
		var under: ColorRect = null
		if colour.a > 0:
			under = ColorRect.new()
			under.color = colour
			under.position = over.position
			under.size = over.size
			_layer.add_child(under)
			_layer.move_child(under, over.get_index())
		var mode := _mode(str(e[0]))
		if mode < 0:
			# visual effect plain or cut: HyperCard lets the speed's time pass with nothing drawn
			await get_tree().create_timer(_effect_time(str(e[0]), str(e[1]))).timeout
		if mode >= 0:
			var mat := ShaderMaterial.new()
			mat.shader = _effect_shader
			mat.set_shader_parameter("mode", mode)
			mat.set_shader_parameter("progress", 0.0)
			over.material = mat
			var tw := create_tween()
			tw.tween_method(func(v: float) -> void: mat.set_shader_parameter("progress", v), 0.0, 1.0, _effect_time(str(e[0]), str(e[1])))
			await tw.finished
		if under != null:
			# then from the colour to the card: the colour is what goes away next
			var img := Image.create(4, 4, false, Image.FORMAT_RGBA8)
			img.fill(colour)
			over.texture = ImageTexture.create_from_image(img)
			over.material = null
			under.queue_free()
			if i == effects.size() - 1:
				effects = effects + [[e[0], e[1], ""]]
		elif i < effects.size() - 1:
			over.material = null
		i += 1
	over.queue_free()


# ---------------------------------------------------------------------------------------------- sound

func _sound(name: String) -> AudioStream:
	var key := name.to_lower()
	var path = stack.data.sounds.get(key, "")
	if path == "":
		return null
	return load(path) as AudioStream


## A sound of the stack played as play plays it, on the soundChannel; quiet when there is none (a field's revealSound)
func play_sound(name: String) -> void:
	if _sound(name) != null:
		channels.play(channels.current(), name)


## The sound channel a play line names (on soundChannel "Music", a number), or the soundChannel; null after an error
func _channel(m: HZMessage, on: Variant) -> HZChannels.Channel:
	if on == null:
		return channels.current()
	return channels.of(m, on)


## The seconds of "with fade 2 seconds": the time in its unit (1: seconds, 1/60: ticks, 0.001: milliseconds)
func fade_seconds(m: HZMessage, time: Variant, unit: float) -> float:
	var s := str_of(time).strip_edges()
	if m.stopped:
		return HZChannels.NO_FADE
	if not s.is_valid_float() or not is_finite(s.to_float()) or s.to_float() < 0:
		_error(m, _t("with fade needs a number", "with fade には数が要ります"))
		return HZChannels.NO_FADE
	return s.to_float() * unit


## play: a sound of the stack or sound data, or its notes (c d e, c#4q, rests r) played with it, on a sound channel (none
## named: the soundChannel). Sound data is "data" to the sound (HzSound.DATA_NAME), and the result tells of one it cannot play
func play(m: HZMessage, sound: Variant, notes: Variant = "", tempo: Variant = 0, on: Variant = null, fade: float = -1.0) -> void:
	if m.stopped:
		return
	var c := _channel(m, on)
	var speed := int(to_num(m, tempo)) if str_of(tempo) != "0" else 120
	if not m.stopped:
		result = channels.play(c, str_of(sound), str_of(notes).strip_edges(), speed, fade)


## play stop: the sounds of the channel (a numbered one's: those from the 3D nodes too)
func play_stop(m: HZMessage, on: Variant = null, fade: float = -1.0) -> void:
	if m.stopped:
		return
	var c := _channel(m, on)
	if not m.stopped:
		channels.stop(c, fade)


## play <sound> looping: the sound over and over beside what play gives the channel, in place of the one looping before
## (SoundChannels.loop); a sound of the stack, or the bytes of a WAV or Ogg Vorbis file. The result tells one it cannot play
func play_looping(m: HZMessage, sound: Variant, on: Variant = null, fade: float = -1.0) -> void:
	if m.stopped:
		return
	var c := _channel(m, on)
	if not m.stopped:
		result = channels.play_looping(c, str_of(sound), fade)


## play stop looping: only the looping sound
func play_stop_looping(m: HZMessage, on: Variant = null, fade: float = -1.0) -> void:
	if m.stopped:
		return
	var c := _channel(m, on)
	if not m.stopped:
		channels.stop_looping(c, fade)


## play <sound> at <3D node> [looping]: from where the node is (HZSound3D)
func play_at(m: HZMessage, sound: Variant, node: HZNode3D, looping: bool, on: Variant = null, fade: float = -1.0) -> void:
	if m.stopped:
		return
	var c := _channel(m, on)
	if m.stopped:
		return
	var named := str_of(sound)
	if not c.named():
		sound3d.stop(node, fade) # (on a channel with a name the one before goes on when there is no such sound)
	var stream := _playable(named)
	if stream == null:
		result = HZChannels.NONE
		return
	sound3d.play(node, named, looping, stream, c, fade)
	result = ""


## The whole sound round after round with no gap (a copy: the sound itself plays once when play gives it)
static func _looped(stream: AudioStream) -> AudioStream:
	var s := stream.duplicate() as AudioStream
	if s is AudioStreamWAV:
		s.loop_mode = AudioStreamWAV.LOOP_FORWARD
		s.loop_begin = 0
		s.loop_end = roundi(s.get_length() * s.mix_rate)
	elif s is AudioStreamOggVorbis or s is AudioStreamMP3:
		s.loop = true
		s.loop_offset = 0.0
	return s


## What play plays by that name: the bytes of a WAV or Ogg Vorbis file, a sound of the stack, one of HyperCard's own; null, with
## a warning, when there is none
func _playable(name: String) -> AudioStream:
	if _is_sound_data(name):
		var made := _sound_of_data(name)
		if made == null:
			_warn("sound data", _t("Sound data Godot cannot play (only WAV and Ogg Vorbis)", "Godot で鳴らせない音のデータです(WAV と Ogg Vorbis だけ)"))
		return made
	var stream := _sound(name)
	if stream == null and name.to_lower() in ["boing", "harpsichord", "flute"]:
		stream = _tone()
	if stream == null:
		_warn("sound " + name, _t("No sound \"%s\" in the stack", "スタックに音「%s」がありません") % name)
	return stream


## Whether a text begins as a WAV, AIFF or Ogg file does: sound data in place of a sound's name (HzSound.isData)
static func _is_sound_data(s: String) -> bool:
	return s.length() >= 12 and (s.begins_with("RIFF") and s.substr(8, 4) == "WAVE"
		or s.begins_with("FORM") and s.substr(8, 4) in ["AIFF", "AIFC"] or s.begins_with("OggS"))


## The sound in a WAV or Ogg Vorbis file's bytes, null when Godot does not read them (an AIFF file's)
static func _sound_of_data(s: String) -> AudioStream:
	if s.begins_with("RIFF"):
		return AudioStreamWAV.load_from_buffer(bytes_of(s))
	if s.begins_with("OggS"):
		return AudioStreamOggVorbis.load_from_buffer(bytes_of(s))
	return null


var _tone_stream: AudioStreamWAV


func _tone() -> AudioStreamWAV:
	if _tone_stream != null:
		return _tone_stream
	var rate := 22050
	var n := int(rate * 0.18)
	var data := PackedByteArray()
	data.resize(n * 2)
	for i in n:
		var env := 1.0 - float(i) / n
		data.encode_s16(i * 2, int(sin(TAU * 261.63 * i / rate) * 9000.0 * env))
	_tone_stream = AudioStreamWAV.new()
	_tone_stream.format = AudioStreamWAV.FORMAT_16_BITS
	_tone_stream.mix_rate = rate
	_tone_stream.data = data
	return _tone_stream


func beep(m: HZMessage, times: Variant = 1) -> void:
	if m.stopped:
		return
	var n := maxi(1, integer(m, times))
	var p := AudioStreamPlayer.new()
	add_child(p)
	p.stream = _tone()
	p.pitch_scale = 3.0
	for i in n:
		p.play()
		await get_tree().create_timer(0.2).timeout
	p.queue_free()


# ---------------------------------------------------------------------------------------------- the interpreter

## A line HyperZebra did not make into GDScript, run by the interpreter (locals: the handler's variables by lower-case
## name, given back changed)
func run(m: HZMessage, src: String, locals: Dictionary, globals: Array = []) -> Variant:
	if m.stopped:
		return null
	return await talk.run(m, src, locals, globals)


## Lines HyperZebra did not make into GDScript that hold a block (repeat … end repeat, an if of a form it does not read),
## run by the interpreter: null, or how they ended ({flow: exitrepeat, nextrepeat, return, pass, exit, exitall; value})
func run_block(m: HZMessage, text: String, locals: Dictionary, globals: Array = []) -> Variant:
	if m.stopped:
		return null
	return await talk.run_block(m, text, locals, globals)


## What a handler gives when lines the interpreter ran ended it (run_block's flow)
func flow_result(m: HZMessage, flow: Dictionary) -> Variant:
	match flow.flow:
		"return":
			return flow.value
		"pass":
			return PASS
		"exitall":
			m.stopped = true
			return STOP
	return "" if m.is_function else null


## value(text), and a condition HyperZebra did not make into GDScript
func eval(m: HZMessage, src: Variant, locals: Dictionary = {}, globals: Array = []) -> Variant:
	if m.stopped:
		return ""
	return await talk.evaluate(m, str_of(src), locals, globals)


## do text
func do_text(m: HZMessage, text: Variant, locals: Dictionary = {}, globals: Array = []) -> Variant:
	if m.stopped:
		return null
	return await talk.do_text(m, str_of(text), locals, globals)


## A visual effect written as words (dissolve slowly to black): [name, speed, to]
func effect_parts(words: String) -> Array:
	var w := words.strip_edges()
	if w == "":
		return ["", "", ""]
	var lower := w.to_lower()
	if lower.begins_with("visual "):
		w = w.substr(7)
		lower = lower.substr(7)
	if lower.begins_with("effect "):
		w = w.substr(7)
		lower = lower.substr(7)
	var to := ""
	var at := lower.rfind(" to ")
	if at >= 0:
		to = w.substr(at + 4).strip_edges()
		w = w.substr(0, at)
		lower = lower.substr(0, at)
	var speed := ""
	for sp in ["very slowly", "very slow", "very fast", "slowly", "slow", "fast"]:
		if lower.ends_with(" " + sp):
			speed = sp
			w = w.substr(0, w.length() - sp.length() - 1)
			break
	return [w.strip_edges(), speed, to]


## Has a handler on m.me's path the command (on name)
func has_command_handler(m: HZMessage, name: StringName) -> bool:
	var f := "on_" + str(name).to_lower()
	for o in _path(m.me):
		if _has_handler(o, f):
			return true
	return false


## Has a handler on m.me's path the function (function name)
func has_function_handler(m: HZMessage, name: StringName) -> bool:
	var f := "fn_" + str(name).to_lower()
	for o in _path(m.me):
		if _has_handler(o, f):
			return true
	return false


## the target: its name, as HyperCard gives it
func target_name(m: HZMessage) -> String:
	if m.target == null:
		return ""
	return _name_of(m.target, "")


## target without "the": the text of a field, else the target's name
func target_value(m: HZMessage) -> Variant:
	if m.target is HZField:
		return value_of(m, m.target)
	return target_name(m)


## Is the point within the rectangle (left <= h < right, top <= v < bottom)
func within(m: HZMessage, point: Variant, rect: Variant) -> bool:
	var p := _numbers(point)
	var r := _numbers(rect)
	if p.size() != 2 or r.size() != 4:
		_error(m, _t("Expected a point and a rectangle", "点と四角形が要ります"))
		return false
	# (QuickDraw's coordinates: 16-bit, 40000 is -25536 and 65537 is 1, as in HyperCard J-2.3)
	for k in 2:
		p[k] = _int16(p[k])
	for k in 4:
		r[k] = _int16(r[k])
	return p[0] >= r[0] and p[0] < r[2] and p[1] >= r[1] and p[1] < r[3]


## A coordinate as a 16-bit QuickDraw integer
static func _int16(v: float) -> float:
	var n := int(v)
	if float(n) != v or (n >= -32768 and n <= 32767):
		return v
	return float(posmod(n + 32768, 65536) - 32768)


# ---------------------------------------------------------------------------------------------- objects of any card

## The node of a part (a background part seen from another card is {part: node, card: id})
func node_of(obj: Variant) -> Variant:
	if obj is Dictionary and obj.has("part"):
		return obj.part
	return obj


## The node whose script an object has: a part's, a card's (made when it was not shown), a background's, the stack's
func _script_node(obj: Variant) -> Object:
	if obj is Dictionary:
		if obj.has("part"):
			return obj.part
		if obj.has("card"):
			var ci := card_index_of(obj)
			return (this_card if ci == card_index else _card_node(ci)) if ci >= 0 else null
		if obj.has("background"):
			return background_node(int(obj.background))
		return null
	return obj if obj is Node else null


## the script of an object, as HyperZebra shows it (laid out: two spaces a block); the exported text is the .hts file
## beside the object's GDScript (a game exported without its .hts files has none)
func script_of(obj: Variant) -> String:
	var n := _script_node(obj)
	if n == null:
		return ""
	var t: Variant = _script_text(n)
	if t == null:
		var gd: Script = n.get_script()
		var path := gd.resource_path if gd != null else ""
		if not path.ends_with(".hz.gd"):
			return ""
		# (the file is the text with one line feed added at its end: StackText)
		t = FileAccess.get_file_as_string(path.substr(0, path.length() - 6) + ".hts").trim_suffix("\n")
	return HZTalk.layout_script(str(t))


## set the script of an object: its handlers are read from the text from now on (the exported GDScript no longer runs)
func set_script_text(obj: Variant, text: String) -> void:
	var n := _script_node(obj)
	if n != null:
		n.set_meta(&"hz_script_text", text)
		# (its handlers of built-in commands take them from now on in the interpreted lines)
		if _caught_commands == null:
			_caught_commands = {}
			for w in stack.data.caught_commands:
				_caught_commands[w] = true
		for k in talk.script_handlers(text).handlers:
			if str(k).begins_with("on_"):
				_caught_commands[str(k).substr(3)] = true


## The index of a card (a card's node, {card: id}), or -1
func card_index_of(obj: Variant) -> int:
	if obj is HZCard:
		return stack.data.card_ids.find(obj.hz_id)
	if obj is Dictionary and obj.has("card") and not obj.has("part"):
		return stack.data.card_ids.find(int(obj.card))
	return -1


## The node that holds a background's parts (made from one of its cards when no card of it was shown yet)
func background_node(bid: int) -> HZBackground:
	if int(stack.data.card_backgrounds[card_index]) == bid:
		return background_of()
	if shared_bg.has(bid):
		return shared_bg[bid]
	var i := stack.data.card_backgrounds.find(bid)
	if i < 0:
		return null
	_card_node(i)
	return shared_bg.get(bid)


## The first card of a background (node or {background: id})
func background_first_card(m: HZMessage, bg: Variant) -> Variant:
	var bid := _id_of(bg)
	var i := stack.data.card_backgrounds.find(bid)
	return _card_ref(i) if i >= 0 else null


## An object a script names: type card/background/stack/button/field/part, by key (a number or a name), id or ord
## (first … last, next, prev, this, any, middle), of a parent (a card, a background, the stack). quiet: none is no
## error (there is a …).
func find_object(m: HZMessage, type: String, layer: String, by: String, key: Variant, parent: Variant, quiet: bool) -> Variant:
	if m.stopped:
		return null
	var r = _find(m, type, layer, by, key, parent)
	if r == null and not quiet:
		var what := type
		if layer != "" and type in ["button", "field", "part"]:
			what = ("card " if layer == "card" else "bkgnd ") + type
		_error(m, _t("No such %s: ", "その%sはありません: ") % what + ("id " if by == "id" else "") + str_of(key))
	return r


## The marked cards' ids in the order of the stack
func marked_ids() -> Array:
	return Array(stack.data.card_ids).filter(func(id: int) -> bool: return marked.has(id))


## A marked card: next/prev from the card shown (round the stack), first, last, any, or the Nth
func _marked_card(m: HZMessage, by: String, key: Variant) -> Variant:
	var ids := marked_ids()
	if ids.is_empty():
		return null
	var ids_all: PackedInt32Array = stack.data.card_ids
	var n := -1
	if by == "ord":
		match str(key):
			"next":
				for k in range(1, ids_all.size() + 1):
					var id: int = ids_all[(card_index + k) % ids_all.size()]
					if marked.has(id):
						return {"card": id}
				return null
			"prev":
				for k in range(1, ids_all.size() + 1):
					var id: int = ids_all[posmod(card_index - k, ids_all.size())]
					if marked.has(id):
						return {"card": id}
				return null
			"this":
				var here: int = ids_all[card_index]
				return {"card": here} if marked.has(here) else null
			"first":
				n = 1
			"last":
				n = ids.size()
			"middle", "mid":
				n = ids.size() / 2 + 1
			"any":
				n = _rng.randi_range(1, ids.size())
			_:
				n = int(talk.ORDINALS.get(str(key), 0))
	else:
		n = int(to_num(m, key))
	return {"card": ids[n - 1]} if n >= 1 and n <= ids.size() else null


func _find(m: HZMessage, type: String, layer: String, by: String, key: Variant, parent: Variant) -> Variant:
	match type:
		"stack":
			if by == "this" or by == "ord" or str_of(key).to_lower() == stack.data.stack_name.to_lower() or str_of(key) == "":
				return stack
			return null
		"card":
			return _find_card(m, by, key, parent)
		"background":
			return _find_background(m, by, key)
		"button", "field", "part", "shape", "control":
			return _find_part(m, type, layer, by, key, parent)
		"panel":
			return _find_panel(m, layer, by, key, parent)
		"markedcard":
			return _marked_card(m, by, key)
		"menu":
			var mk = key
			if by == "ord":
				mk = talk.ORDINALS.get(str(key), str(key))
			var mn = menus_model.menu(mk)
			return {"hzmenu": mn} if mn != null else null
		"menuitem":
			if not (parent is Dictionary and parent.has("hzmenu")):
				return null
			var ik = key
			if by == "ord":
				ik = talk.ORDINALS.get(str(key), str(key))
			var it = HZMenus.item(parent.hzmenu, ik)
			return {"hzmenu": parent.hzmenu, "hzitem": it} if it != null else null
		"window":
			return _find_window(str_of(key) if by != "ord" else str(key))
		"sprite":
			return _find_sprite(m, layer, by, key)
		"emitter2d":
			if by == "ord":
				var list: Array = game.emitters_of(background_of() if layer == "background" else this_card)
				if layer == "" and list.is_empty():
					list = game.emitters_of(background_of())
				var n := list.size()
				if n == 0:
					return null
				match str(key):
					"last":
						return list[n - 1]
					"middle", "mid":
						return list[n / 2]
					"any":
						return list[_rng.randi_range(0, n - 1)]
				var k := int(talk.ORDINALS.get(str(key), 0))
				return list[k - 1] if k >= 1 and k <= n else null
			return game.find_emitter(key, by == "id", layer)
		"picturelayer2d":
			if by == "ord":
				var pl: Array = game.picture_layers_of(background_of() if layer == "background" else this_card)
				if layer == "" and pl.is_empty():
					pl = game.picture_layers_of(background_of())
				var pn := pl.size()
				if pn == 0:
					return null
				match str(key):
					"last":
						return pl[pn - 1]
					"middle", "mid":
						return pl[pn / 2]
					"any":
						return pl[_rng.randi_range(0, pn - 1)]
				var pk := int(talk.ORDINALS.get(str(key), 0))
				return pl[pk - 1] if pk >= 1 and pk <= pn else null
			return game.find_picture_layer(key, by == "id", layer)
		"tilelayer2d":
			if by == "ord":
				var tl: Array = game.tile_layers_of(background_of() if layer == "background" else this_card)
				if layer == "" and tl.is_empty():
					tl = game.tile_layers_of(background_of())
				return _nth(tl, str(key))
			return game.find_tile_layer(key, by == "id", layer)
		"tileset2d":
			if by == "ord":
				return _nth(game.tilesets(), str(key))
			return game.find_tileset(("id " if by == "id" else "") + str_of(key))
		"cell", "tile":
			return _tile_ref(m, type, key, parent)
		"model3d", "camera3d", "light3d", "emitter3d", "node3d":
			return _find_node3d(m, ["model3d", "camera3d", "light3d", "emitter3d"].find(type), layer, by, key, parent)
		"scene3d":
			return _find_scene3d(layer, by, key, parent)
		"soundchannel":
			return channels.of(m, key)
		"template2d":
			# (the stack's template2Ds: by name, id or number among them; SpriteLayer.template)
			var t2d: Variant
			if by == "ord":
				t2d = _nth(game.templates2d(), str(key))
				t2d = null if t2d == null else t2d.id
			else:
				t2d = game.template_id_of(("id " if by == "id" else "") + str_of(key))
			return null if t2d == null or t2d == 0 else game.template2d_object(t2d)
		"template3d":
			# (the stack's template3Ds: by name, id or number among them; Scene3DTemplates.find)
			if by == "ord":
				return _nth(game.templates3d(), str(key))
			return game.find_template3d(str_of(key), by == "id")
		"material3d":
			# material3D <number|name> of <model3D …>: a slot of that model (TTalk's material3D object)
			if not (parent is HZNode3D) or parent.kind != HZNode3D.MODEL:
				_error(m, _t("A material3D belongs to a model3D", "material3D は model3D に属します"))
				return null
			var slot: int = parent.find_slot(str_of(key))
			return null if slot < 0 else parent.material_object(slot)
	return null


# ---------------------------------------------------------------------------------------------- 3D (G4)

## A template2D's or template3D's name, id, number and script (OBehavior's properties)
func _template_prop(m: HZMessage, t: HZTemplate, prop: StringName) -> Variant:
	var word := _template_word(t)
	match prop:
		&"name":
			return t.hz_name if name_form == 1 else word + " \"" + t.hz_name + "\""
		&"id":
			return t.hz_id
		&"number":
			return game.templates3d().find(t) + 1 if t.prototype != null else game.template2d_number(t)
		&"script":
			return script_of(t)
	_error(m, _t("Unknown property %s of %s" % [str(prop), word], "%s に %s というプロパティはない" % [word, str(prop)]))
	return ""


func _template_word(t: HZTemplate) -> String:
	return "template3D" if t.prototype != null else ("behavior" if game.template2d_number(t) == 0 else "template2D")


func _set_template_prop(m: HZMessage, t: HZTemplate, prop: StringName, v: Variant) -> void:
	match prop:
		&"script":
			set_script_text(t, str_of(v))
			return
		&"name":
			var n := str_of(v).strip_edges()
			var why := game.behavior_name_refused(n, t)
			if why != "":
				_error(m, why)
			elif game.template2d_number(t) > 0:
				game.rename_template2d(t, n)
			else:
				t.hz_name = n
			return
	var word := _template_word(t)
	_error(m, _t("Can't set the %s of a %s" % [str(prop), word], "%s の %s は設定できません" % [word, str(prop)]))


## duplicate model3D …: a copy beside it, with copies of the nodes in it, new ids, the same script and changes
## (ONode3D.duplicate)
func duplicate_node3d(n: HZNode3D) -> HZNode3D:
	var w := n.world()
	if w == null:
		return null
	var c := _copy_node3d(w, n, n.parent_node())
	w.changed()
	return c


func _copy_node3d(w: HZWorld3D, n: HZNode3D, up: HZNode3D) -> HZNode3D:
	var c := w.add_node(n.kind, n.hz_name)
	n.copy_values_to(c)
	c.behavior_id = n.behavior_id
	if up != null:
		c.get_parent().remove_child(c)
		up.add_child(c)
		c.hz_parent = up.hz_id
	var text := script_of(n)
	if not text.strip_edges().is_empty():
		set_script_text(c, text)
	if n.has_meta(&"hz_user_props"):
		c.set_meta(&"hz_user_props", (n.get_meta(&"hz_user_props") as Dictionary).duplicate())
	for k in n.get_children():
		if k is HZNode3D and k != c:
			_copy_node3d(w, k, c)
	c.changed()
	return c

## The node of a card or background (as _find gives them), made if need be; null: neither
func layer_node(o: Variant) -> HZLayer:
	if o is HZLayer:
		return o
	if o is Dictionary and o.has("card") and not o.has("part"):
		var i := stack.data.card_ids.find(int(o.card))
		return _card_node(i) if i >= 0 else null
	if o is Dictionary and o.has("background") and not o.has("part"):
		var bid := int(o.background)
		if not shared_bg.has(bid):
			var i := Array(stack.data.card_backgrounds).find(bid)
			if i < 0:
				return null
			_card_node(i)
		return shared_bg.get(bid)
	return null


## The background node of a card's node
func background_of_card(cd: HZCard) -> HZBackground:
	if cd == this_card:
		return background_of()
	var i := stack.data.card_ids.find(cd.hz_id)
	return shared_bg.get(stack.data.card_backgrounds[i]) if i >= 0 else null


## A node of the 3D spaces (TTalk's model3D … object): of the card shown and then its background, or of the card or
## background named; kind -1: any kind (node3D)
func _find_node3d(m: HZMessage, kind: int, layer: String, by: String, key: Variant, parent: Variant) -> Variant:
	var owners := []
	if node_of(parent) is HZShape and node_of(parent).is_scene3d():
		# (model3D id 5 of scene3D "View": that window's)
		return (node_of(parent) as HZShape).window_world().find(kind, str_of(key), by == "id")
	if parent != null:
		if parent is HZStack:
			parent = this_card
		var o := layer_node(parent)
		if o == null:
			_error(m, _t("A %s belongs to a scene3D, a card or a background" % _node_word(kind), "%s は scene3D・カード・背景のものです" % _node_word(kind)))
			return null
		owners.append(background_of_card(o) if o is HZCard and layer == "background" else o)
	else:
		if layer != "background":
			owners.append(this_card)
		if layer != "card" and background_of() != null:
			owners.append(background_of())
	var ref := str_of(key)
	for o in owners:
		var w := HZWorld3D.of(o, false)
		if w == null:
			continue
		w.read()
		var n := w.find(kind, ref, by == "id")
		if n != null:
			return n
	# then the scene3D windows of the card and its background, as 0.1 to 0.4 had them (TTalk's model3D object)
	for o in owners:
		for sh in scene3d_shapes(o):
			var n: HZNode3D = sh.window_world().find(kind, ref, by == "id")
			if n != null:
				return n
	return null


## The scene3D windows of a card or background (shapes of kind scene3d), in the order of its parts
func scene3d_shapes(owner: Node) -> Array:
	var out := []
	if owner == null:
		return out
	for k in owner.get_children():
		if k is HZShape and k.is_scene3d():
			out.append(k)
	return out


## A scene3D window (TTalk's scene3D object): by name, id or its number among the scene3D windows, the card's before its
## background's
func _find_scene3d(layer: String, by: String, key: Variant, parent: Variant) -> Variant:
	var owners := []
	if parent != null:
		if parent is HZStack:
			parent = this_card
		var o := layer_node(parent)
		if o == null:
			return null
		owners.append(background_of_card(o) if o is HZCard and layer == "background" else o)
	else:
		if layer != "background":
			owners.append(this_card)
		if layer != "card" and background_of() != null:
			owners.append(background_of())
	for o in owners:
		var sh = _part_by(null, scene3d_shapes(o), by, key)
		if sh != null:
			return sh
	return null


## The scene3D window a 3D function names after its numbers (Scene3DWords.scene): by name or number, the card's then its
## background's; none named: the card's 3D space (view3d) when anything is in it, else the first window (its HZShape). Null:
## none (the error's text in _scene_error)
func scene3d_named(name: String) -> Variant:
	var nm := name.strip_edges()
	_scene_error = ""
	if nm.is_empty() and view3d != null:
		var any := false
		for w in view3d.worlds():
			if not w.nodes.is_empty():
				any = true
		if any:
			return view3d
	for o in [this_card, background_of()]:
		var number := 0
		for sh in scene3d_shapes(o):
			number += 1
			if nm.is_empty() or sh.hz_name.to_lower() == nm.to_lower() or nm == str(number):
				return sh
	_scene_error = _t("There is no scene3D on this card", "このカードには scene3D がありません") if nm.is_empty() \
		else _t("No such scene3D: %s" % nm, "その scene3D はありません: %s" % nm)
	return null
var _scene_error := ""


static func _node_word(kind: int) -> String:
	return "node3D" if kind < 0 else HZNode3D.KIND_WORDS[kind]


## "card model3D" or "bkgnd model3D": a node's kind as its names begin; a scene3D window's node: "model3D" (ONode3D.typeName)
func node_type_name(n: HZNode3D) -> String:
	var w := n.world()
	if w != null and w.is_window():
		return HZNode3D.KIND_WORDS[n.kind]
	return ("bkgnd " if w != null and w.is_background() else "card ") + HZNode3D.KIND_WORDS[n.kind]


## The card a node's long name and id go on with (a background's node: the card shown; a window's node: its window)
func _node_owner(n: HZNode3D) -> Node:
	var w := n.world()
	if w == null:
		return null
	if w.is_window():
		return w.window_shape
	return this_card if w.is_background() else w.get_parent()


## A node's long name (card model3D "Bell" of card id 1008 of stack "…"), as collide3D gives it
func node_long_name(n: HZNode3D) -> String:
	var word := node_type_name(n)
	var nm := word + (" \"" + n.hz_name + "\"" if n.hz_name != "" else " id " + str(n.hz_id))
	var o := _node_owner(n)
	return nm if o == null else nm + " of " + _name_of(o, "long")


## A node's long id (card model3D id 4 of card id 1001 of stack "…"), as clickNode3D and nodesNear3D give it
func node_long_id(n: HZNode3D) -> String:
	var lo := _node_owner(n)
	var id := node_type_name(n) + " id " + str(n.hz_id)
	if lo is HZShape:
		return id + " of " + _long_id(lo) # (a window's node: model3D id 5 of graphic id 4 of card id …)
	return id if lo == null else id + " of " + game._owner_long_id(lo)


## What it is after create … in a scene3D window: model3D id 5 of card scene3D id 4 (TTalk's create: the node's id name of
## the window's); in a card's space the node's alone
func node_made_name(n: HZNode3D) -> String:
	var lo := _node_owner(n)
	var id := node_type_name(n) + " id " + str(n.hz_id)
	if lo is HZShape:
		return id + " of " + _type_word(lo) + " id " + str(lo.hz_id)
	return id


func _node3d_prop(m: HZMessage, n: HZNode3D, prop: StringName, adj: StringName) -> Variant:
	var word := node_type_name(n)
	match prop:
		&"name":
			var short := n.hz_name
			if adj == &"short":
				return short if short != "" else word + " id " + str(n.hz_id)
			var nm := word + (" \"" + short + "\"" if short != "" else " id " + str(n.hz_id))
			var o := _node_owner(n)
			if adj == &"long" and o != null:
				nm += " of " + _name_of(o, "long")
			return nm
		&"id":
			var lo := _node_owner(n)
			if adj == &"long" and lo != null:
				return node_long_id(n)
			return n.hz_id
		&"number":
			var nw := n.world()
			return 0 if nw == null else nw.number_of(n)
		&"script":
			return script_of(n)
		&"sound3d":
			return sound3d.sound_of(n)
		&"owner":
			var oo := _node_owner(n)
			if oo is HZShape:
				return oo.hz_name # (a window's node: its window's name, OObject.owner)
			return "" if oo == null else _name_of(oo, "")
	var v: Variant = n.property(str(prop))
	if v != null:
		return v
	var up: Dictionary = _user_props_of(n)
	if up.has(str(prop)):
		return up[str(prop)]
	# (a custom property not set yet: empty, as TUtil.getProperty gives it for anything but a card, background, stack, button
	# or field: the uR3Tag of a camera3D)
	return ""


func _set_node3d_prop(m: HZMessage, n: HZNode3D, prop: StringName, v: Variant) -> void:
	var p := str(prop)
	var e: Variant = n.set_property(p, str_of(v))
	if e is String and e != "":
		_error(m, e)
		return
	if e != null:
		changes.dirty = true
		return
	if p == "script":
		set_script_text(n, str_of(v))
		return
	if HZTileset._custom_name(p):
		# (a property of the author's)
		_user_props_of(n)[p] = str_of(v)
		n.changed()
		return
	_error(m, _t("Can't set the %s of a %s" % [p, node_type_name(n)], "%s の %s は設定できません" % [node_type_name(n), p]))


## A 3D setting as a card or background shows it (Scene3DWorld.property): its own, else (a card) its background's, else its
## own default
static var _default_world: HZWorld3D = null


func world_setting(o: HZLayer, p: String) -> String:
	var own := HZWorld3D.of(o, false)
	if own != null:
		own.read()
	if p == "nodes":
		if own == null:
			return ""
		var out := PackedStringArray()
		for n in own.nodes:
			out.append(n.bare_name())
		return "\n".join(out)
	if own != null and p in own.own:
		return own.setting(p)
	if o is HZCard:
		var bgw := HZWorld3D.of(background_of_card(o), false)
		if bgw != null:
			bgw.read()
			if p in bgw.own:
				return bgw.setting(p)
	if own == null:
		if _default_world == null:
			_default_world = HZWorld3D.new()
			_default_world.read()
		return _default_world.setting(p)
	return own.setting(p)


## Sets a 3D setting of a card or background (Scene3DWorld.setProperty): "" or the error's text. Empty takes a card's own value
## away (its background's shows again), but for skyColor, fog and camera
func set_world_setting(o: HZLayer, p: String, value: String) -> String:
	var w := HZWorld3D.of(o, true)
	w.read()
	var v := value.strip_edges()
	if v.is_empty() and o is HZCard and not p in ["skycolor", "fog", "camera"]:
		var at := w.own.find(p)
		if at >= 0:
			w.own.remove_at(at)
		w.changed()
		return ""
	var e := w.set_setting(p, v, func(nm: String): return view3d.shown_camera(nm))
	if e == "":
		changes.dirty = true
	return e


## Binary data as HyperZebra keeps it (TalkBinary): one character a byte, byte b the character U+00bb, but 13 and 10 are
## return and linefeed (return is "\n" inside) and 0, which a Godot text cannot hold, U+E000 as HZFiles' binary data
static func byte_char(b: int) -> String:
	if b == 13:
		return "\n"
	if b == 10:
		return "\r"
	return String.chr(HZFiles.NUL if b == 0 else b)


## The bytes binary data (or text) stands for, as TalkBinary.bytes: a run of characters past U+00FF gives the stack
## encoding's bytes (U+EF00+b: the raw byte b; U+E000: byte 0)
static func bytes_of(s: String) -> PackedByteArray:
	var out := PackedByteArray()
	var i := 0
	var n := s.length()
	while i < n:
		var c := s.unicode_at(i)
		if c == 10:
			out.append(13)
		elif c == 13:
			out.append(10)
		elif c < 256:
			out.append(c)
		elif c == HZFiles.NUL:
			out.append(0)
		elif c >= 0xEF00 and c <= 0xEFFF:
			out.append(c & 255)
		else:
			var j := i
			while j < n and s.unicode_at(j) > 0xFF and s.unicode_at(j) != HZFiles.NUL \
					and not (s.unicode_at(j) >= 0xEF00 and s.unicode_at(j) <= 0xEFFF):
				j += 1
			out.append_array(HZFiles.encode(s.substr(i, j - i)))
			i = j
			continue
		i += 1
	return out


## base64Encode as TalkBinary: the bytes the data stands for, in lines of 72 characters (LiveCode)
static func _base64_encode(data: String) -> String:
	var s := Marshalls.raw_to_base64(bytes_of(data))
	if s.length() <= 72:
		return s
	var lines := PackedStringArray()
	for i in range(0, s.length(), 72):
		lines.append(s.substr(i, 72))
	return "\n".join(lines)


## base64Decode as TalkBinary: spaces and line breaks left out, the URL-safe alphabet read too; null when it is not base 64
static func _base64_decode(text: String) -> Variant:
	var t := PackedStringArray()
	for i in text.length():
		var c := text.unicode_at(i)
		if c == 45:
			t.append("+")
		elif c == 95:
			t.append("/")
		elif c > 32:
			t.append(text[i])
	var s := "".join(t)
	while s.length() % 4 != 0 and not s.ends_with("="):
		s += "="
	if s.length() % 4 != 0:
		return null
	var ok := RegEx.create_from_string("^[A-Za-z0-9+/]*={0,2}$")
	if ok.search(s) == null:
		return null
	return Marshalls.base64_to_raw(s)


## textEncode's and textDecode's encodings (TalkBinary.encoding): [kind, Mac lines]; kind "stack", "roman", "japanese",
## "utf-8", "utf-16le", "utf-16be", "utf-32le", "utf-32be", "us-ascii", "iso-8859-1", "windows-1252", or null (unknown)
static func _text_encoding(name: String) -> Variant:
	var n := name.strip_edges().to_lower().replace("_", "-")
	match n:
		"", "native":
			return ["stack", true]
		"macroman", "mac", "x-macroman":
			return ["roman", true]
		"shift-jis", "sjis", "macjapanese", "x-macjapanese", "japanese":
			return ["japanese", true]
		"utf-8", "utf8":
			return ["utf-8", false]
		"utf-16", "utf16", "utf-16le":
			return ["utf-16le", false]
		"utf-16be":
			return ["utf-16be", false]
		"utf-32", "utf32", "utf-32le":
			return ["utf-32le", false]
		"utf-32be":
			return ["utf-32be", false]
		"ascii", "us-ascii":
			return ["us-ascii", false]
		"latin1", "iso-8859-1":
			return ["iso-8859-1", false]
		"cp1252", "windows-1252":
			return ["windows-1252", false]
	return null


const _CP1252 := "\u20AC\uFFFD\u201A\u0192\u201E\u2026\u2020\u2021\u02C6\u2030\u0160\u2039\u0152\uFFFD\u017D\uFFFD\uFFFD\u2018\u2019\u201C\u201D\u2022\u2013\u2014\u02DC\u2122\u0161\u203A\u0153\uFFFD\u017E\u0178"


## textEncode(text, encoding) as TalkBinary: return becomes CR for the Mac encodings and LF for the others; null: unknown
static func text_encode(text: String, encoding_name: String) -> Variant:
	var e = _text_encoding(encoding_name)
	if e == null:
		return null
	var t := text.replace("\r", "\u0001").replace("\n", "\r" if e[1] else "\n").replace("\u0001", "\n")
	var b := PackedByteArray()
	match e[0]:
		"stack":
			b = HZFiles.encode(t)
		"roman", "japanese":
			var keep := HZFiles.encoding
			HZFiles.encoding = e[0]
			b = HZFiles.encode(t)
			HZFiles.encoding = keep
		"utf-8":
			b = t.to_utf8_buffer()
		"utf-16le", "utf-16be":
			b = t.to_utf16_buffer()
			if e[0] == "utf-16be":
				for i in range(0, b.size() - 1, 2):
					var x := b[i]
					b[i] = b[i + 1]
					b[i + 1] = x
		"utf-32le", "utf-32be":
			b = t.to_utf32_buffer()
			if e[0] == "utf-32be":
				for i in range(0, b.size() - 3, 4):
					var w := b.slice(i, i + 4)
					for k in 4:
						b[i + k] = w[3 - k]
		_:
			var top := 0x7F if e[0] == "us-ascii" else 0xFF
			for i in t.length():
				var c := t.unicode_at(i)
				if e[0] == "windows-1252" and c > 0x7F:
					var at := _CP1252.find(t[i])
					b.append(0x80 + at if at >= 0 and c != 0xFFFD else c if c >= 0xA0 and c <= 0xFF else 63)
				else:
					b.append(c if c <= top else 63)
	# (stack text holds return as "\n": a byte 13 is "\n" and 10 "\r" in binary data)
	return byte_string(b)


## textDecode(data, encoding) as TalkBinary: CR, LF and CR LF all become return; a byte-order mark is left out; null: unknown
static func text_decode(data: String, encoding_name: String) -> Variant:
	var e = _text_encoding(encoding_name)
	if e == null:
		return null
	var b := bytes_of(data)
	var s := ""
	match e[0]:
		"stack":
			s = HZFiles.decode(b, false)
		"roman", "japanese":
			var keep := HZFiles.encoding
			HZFiles.encoding = e[0]
			s = HZFiles.decode(b, false)
			HZFiles.encoding = keep
		"utf-8":
			s = b.get_string_from_utf8()
		"utf-16le", "utf-16be":
			if e[0] == "utf-16be":
				b = b.duplicate()
				for i in range(0, b.size() - 1, 2):
					var x := b[i]
					b[i] = b[i + 1]
					b[i + 1] = x
			s = b.get_string_from_utf16()
		"utf-32le", "utf-32be":
			if e[0] == "utf-32be":
				b = b.duplicate()
				for i in range(0, b.size() - 3, 4):
					var w := b.slice(i, i + 4)
					for k in 4:
						b[i + k] = w[3 - k]
			s = b.get_string_from_utf32()
		_:
			var parts := PackedStringArray()
			for i in b.size():
				var c := b[i]
				if c == 0:
					parts.append(char(HZFiles.NUL))
				elif e[0] == "us-ascii" and c > 0x7F:
					parts.append("\uFFFD")
				elif e[0] == "windows-1252" and c >= 0x80 and c < 0xA0:
					parts.append(_CP1252[c - 0x80])
				else:
					parts.append(char(c))
			s = "".join(parts)
	if s.begins_with("\uFEFF"):
		s = s.substr(1)
	return s.replace("\r\n", "\n").replace("\r", "\n")


## Binary data for these bytes
static func byte_string(b: PackedByteArray) -> String:
	var parts := PackedStringArray()
	parts.resize(b.size())
	for i in b.size():
		parts[i] = byte_char(b[i])
	return "".join(parts)


## The Nth of a list by an ordinal word (first … tenth, last, middle, any), or null
func _nth(list: Array, w: String) -> Variant:
	var n := list.size()
	if n == 0:
		return null
	match w:
		"last":
			return list[n - 1]
		"middle", "mid":
			return list[n / 2]
		"any":
			return list[_rng.randi_range(0, n - 1)]
	var k := int(talk.ORDINALS.get(w, 0))
	return list[k - 1] if k >= 1 and k <= n else null


## cell c,r of tileLayer2D …, cells c1,r1 to c2,r2 of …, tile n of tileset2D … (TTalk.tileCellObject): key is the cell's
## "c,r" (and the range's other end), or the tile's number. A cell is {"tilecell": layer, "c0", "r0", "c1", "r1"}, a tile
## {"tileof": tileset, "n"}
func _tile_ref(m: HZMessage, type: String, key: Variant, parent: Variant) -> Variant:
	if parent == null:
		return null
	var keys: Array = key if key is Array else [key]
	if type == "tile":
		if not (parent is HZTileset):
			_error(m, _t("A tile belongs to a tileset2D", "tile は tileset2D のもの"))
			return null
		var v: String = str_of(keys[0]).strip_edges()
		if not v.is_valid_float() or floor(v.to_float() + 0.5) < 1:
			_error(m, _t("Not a tile number: %s", "タイル番号ではない: %s") % v)
			return null
		return {"tileof": parent, "n": int(floor(v.to_float() + 0.5))}
	if not (parent is HZTileLayer):
		_error(m, _t("A cell belongs to a tileLayer2D", "cell は tileLayer2D のもの"))
		return null
	var l: HZTileLayer = parent
	var ends: Array = []
	for k in keys:
		var it := str_of(k).split(",")
		if it.size() != 2 or not it[0].strip_edges().is_valid_float() or not it[1].strip_edges().is_valid_float():
			_error(m, _t("A cell is column,row: %s", "セルは 列,行: %s") % str_of(k))
			return null
		ends.append(Vector2i(int(floor(it[0].strip_edges().to_float())), int(floor(it[1].strip_edges().to_float()))))
	var a: Vector2i = ends[0]
	var b: Vector2i = ends[ends.size() - 1]
	if a.x < 0 or a.y < 0 or b.x < 0 or b.y < 0 or maxi(a.x, b.x) >= l.cols or maxi(a.y, b.y) >= l.rows:
		_error(m, _t("No such cell: %s (the layer has %s by %s)", "そのセルはない: %s（層は %s × %s）") % ["%d,%d" % [a.x, a.y], str(l.cols), str(l.rows)])
		return null
	return {"tilecell": l, "c0": mini(a.x, b.x), "r0": mini(a.y, b.y), "c1": maxi(a.x, b.x), "r1": maxi(a.y, b.y)}


## A property of a cell or cells (OTileCell.property); null: none
func _cell_prop(c: Dictionary, p: String) -> Variant:
	var l: HZTileLayer = c.tilecell
	var ts := l.tileset()
	var single: bool = c.c0 == c.c1 and c.r0 == c.r1
	var v := l.cell(c.c0, c.r0)
	var n := v & HZTileLayer.TILE
	match p:
		"tile":
			return str(v & 0xFFFFFFFF) if single else l.cells_text(c.c0, c.r0, c.c1, c.r1)
		"type":
			return "" if ts == null or n == 0 else ts.type(n)
		"solid":
			return "true" if ts != null and n != 0 and ts.solid(n) else "false"
		"platform":
			return "true" if ts != null and n != 0 and ts.platform(n) else "false"
		"rect", "rectangle":
			var r := l.cell_rect(c.c0, c.r0)
			var e := l.cell_rect(c.c1, c.r1)
			return HZSprite.num(r[0]) + "," + HZSprite.num(r[1]) + "," + HZSprite.num(e[2]) + "," + HZSprite.num(e[3])
		"loc", "location":
			var r := l.cell_rect(c.c0, c.r0)
			return HZSprite.num((r[0] + r[2]) / 2) + "," + HZSprite.num((r[1] + r[3]) / 2)
		"name", "short name":
			return "cell %d,%d" % [c.c0, c.r0] if single else "cells %d,%d to %d,%d" % [c.c0, c.r0, c.c1, c.r1]
	if ts != null and n != 0 and single:
		var t := ts.tile_property(n, p)
		if t != "":
			return t
	return null


## The custom properties of a tile layer or tileset (the author's own: a property name of no built-in property)
func _user_props_of(o: Object) -> Dictionary:
	var d = o.get_meta(&"hz_user_props") if o.has_meta(&"hz_user_props") else null
	if d == null:
		d = {}
		o.set_meta(&"hz_user_props", d)
	return d


## sprite "Ship", card sprite 2, sprite id 1000003, the last sprite (of the card shown; its own, then its background's)
func _find_sprite(m: HZMessage, layer: String, by: String, key: Variant) -> Variant:
	if by == "ord":
		var list: Array = game.sprites_of(background_of() if layer == "background" else this_card)
		if layer == "" and list.is_empty():
			list = game.sprites_of(background_of())
		var n := list.size()
		if n == 0:
			return null
		match str(key):
			"last":
				return list[n - 1]
			"middle", "mid":
				return list[n / 2]
			"any":
				return list[_rng.randi_range(0, n - 1)]
		var k := int(talk.ORDINALS.get(str(key), 0))
		return list[k - 1] if k >= 1 and k <= n else null
	return game.find_sprite(key, by == "id", layer)


# ---------------------------------------------------------------------------------------------- windows

## The windows a script sees front to back, as HyperZebra lists them: the message box, its palettes, then the card window
## (named as the stack)
func window_names() -> Array:
	return ["Message", _t("Variable Watcher", "変数表示"), _t("Message Watcher", "メッセージ表示"), "Scroll", "FatBits",
		"Patterns", "Tools", stack.data.stack_name]


## The key of the card window written as such (card window, hide card window): a window named "card" is none (HyperZebra:
## probes B17 Window Expr, B17 Window Stack Name), the stack's name is the card window's
const CARD_WINDOW := "\u001fcard"


## show n cards: the next card n times with messages locked, ending on the last (HyperZebra)
func show_cards(m: HZMessage, count: Variant) -> void:
	var text := str_of(count).strip_edges()
	var n := int(talk.ORDINALS.get(text.to_lower(), 0))
	if n <= 0:
		if not _is_number(text):
			_error(m, _t("The card count for show … cards is not a number: ", "show … cards の枚数が数ではありません: ") + text)
			return
		n = int(floor(float(to_num(m, text))))
	if n < 1:
		_error(m, _t("The card count for show … cards must be at least 1: ", "show … cards の枚数は 1 以上です: ") + text)
		return
	var locked: bool = props.lockmessages
	props.lockmessages = true
	for i in n:
		await go(m, card_at(m, &"next"))
		if m.stopped:
			break
	props.lockmessages = locked


## A card a value names for go: "card 4", "next card", "card id 3073", "last card" (go to d, HyperZebra: probes H Expr
## GoVarCard, H Expr GoVarNext); null when it names none
func card_of_value(m: HZMessage, v: Variant) -> Variant:
	var w := str_of(v).strip_edges().to_lower().split(" ", false)
	if w.is_empty():
		return null
	var card_word := func(i: int) -> bool: return i < w.size() and w[i] in ["card", "cd"]
	if card_word.call(0):
		if w.size() == 2 and w[1].is_valid_int():
			var k := w[1].to_int()
			return _card_ref(k - 1) if k >= 1 and k <= stack.data.card_ids.size() else null
		if w.size() == 3 and w[1] == "id" and w[2].is_valid_int():
			var i := stack.data.card_ids.find(w[2].to_int())
			return _card_ref(i) if i >= 0 else null
		return null
	if w.size() > 2 or (w.size() == 2 and not card_word.call(1)):
		return null
	var rel := {"next": &"next", "prev": &"prev", "previous": &"prev", "first": &"first", "last": &"last", "this": &"this",
		"any": &"any", "middle": &"middle", "mid": &"middle"}
	if rel.has(w[0]):
		return card_at(m, rel[w[0]])
	var o := int(talk.ORDINALS.get(w[0], 0))
	if o >= 1 and o <= stack.data.card_ids.size():
		return _card_ref(o - 1)
	return null


## Does a value name this stack: its name, stack "name", or a path that ends in it (with .hzb or none)
func names_this_stack(v: Variant) -> bool:
	var s := str_of(v).strip_edges()
	if s.to_lower().begins_with("stack "):
		s = s.substr(6).strip_edges()
	if s.length() >= 2 and s.begins_with("\"") and s.ends_with("\""):
		s = s.substr(1, s.length() - 2)
	var name: String = stack.data.stack_name.to_lower()
	var last := s.replace("\\", "/").replace(":", "/").get_file().to_lower()
	return s.to_lower() == name or last == name or last == name + ".hzb" or last.get_basename() == name


## close window X: a palette hides; the card window, the one stack's, stays open (HyperZebra with no other stack's window:
## probe B17 Close Window Stack); a window that is not there is an error
func close_window(m: HZMessage, name: Variant) -> void:
	var w: Variant = _find_window(str_of(name))
	if w == null:
		_error(m, _t("No such window: ", "そのウィンドウはありません: ") + str_of(name))
		return
	if str(w.window) == "card":
		return
	set_prop(m, w, &"visible", false)


func _find_window(key: String) -> Variant:
	var k := key.strip_edges().to_lower()
	if key == CARD_WINDOW or k == stack.data.stack_name.to_lower():
		return {"window": "card"}
	if k == "msg" or k == "message" or k == "message box" or k == "message window":
		return {"window": "Message"}
	if k in ["tool", "tools", "pattern", "patterns"]:
		return {"window": "Tools" if k.begins_with("tool") else "Patterns"}
	if k.is_valid_int():
		var i := k.to_int()
		var names := window_names()
		return _find_window(names[i - 1]) if i >= 1 and i <= names.size() else null
	for n in window_names():
		if n.to_lower() == k:
			return {"window": n}
	return null


func _window_prop(m: HZMessage, w: String, prop: StringName) -> Variant:
	var size: Vector2i = stack.data.card_size
	var st: Dictionary = _windows.get(w.to_lower(), {})
	# (as HyperZebra has them at the start: the patterns shown, the tools not; the message box below the card, HyperCard 2.2's)
	var visible: bool = st.get("visible", w == "card" or w == "Message" and _msg_visible() or w == "Patterns")
	var loc: Vector2i = st.get("loc", Vector2i(16, size.y) if w == "Message" else Vector2i.ZERO)
	var wsize := size if w == "card" else (Vector2i(472, 35) if w == "Message" else Vector2i(200, 100))
	var r := Rect2i(loc, wsize)
	match prop:
		&"name":
			return stack.data.stack_name if w == "card" else w
		&"visible":
			return visible
		&"loc", &"location", &"topleft":
			return "%d,%d" % [r.position.x, r.position.y]
		&"rect", &"rectangle":
			return "%d,%d,%d,%d" % [r.position.x, r.position.y, r.end.x, r.end.y]
		&"left":
			return r.position.x
		&"top":
			return r.position.y
		&"right":
			return r.end.x
		&"bottom":
			return r.end.y
		&"width":
			return r.size.x
		&"height":
			return r.size.y
		&"bottomright", &"botright":
			return "%d,%d" % [r.end.x, r.end.y]
		&"scroll":
			return "0,0"
		&"owner":
			return "HyperCard" if w != "card" else _name_of(stack, "long")
		&"id":
			return window_names().find(stack.data.stack_name if w == "card" else w) + 1
		&"number":
			return window_names().find(stack.data.stack_name if w == "card" else w) + 1
	return ""


func _msg_visible() -> bool:
	return _msg != null and _msg.visible


func _set_window_prop(m: HZMessage, w: String, prop: StringName, v: Variant) -> void:
	var st: Dictionary = _windows.get(w.to_lower(), {})
	match prop:
		&"visible":
			st["visible"] = truth(m, v)
			if w == "Message":
				show_message(m, st.visible)
		&"loc", &"location", &"topleft":
			var p := _numbers(v)
			if p.size() >= 2:
				st["loc"] = Vector2i(int(p[0]), int(p[1]))
		&"rect", &"rectangle":
			var p := _numbers(v)
			if p.size() >= 4:
				st["loc"] = Vector2i(int(p[0]), int(p[1]))
		&"left", &"top":
			var at: Vector2i = st.get("loc", Vector2i(16, stack.data.card_size.y) if w == "Message" else Vector2i.ZERO)
			var n := int(to_num(m, v))
			st["loc"] = Vector2i(n, at.y) if prop == &"left" else Vector2i(at.x, n)
	_windows[w.to_lower()] = st


func _find_card(m: HZMessage, by: String, key: Variant, parent: Variant) -> Variant:
	var d := stack.data
	var among: Array = range(d.card_ids.size())
	if parent is HZBackground or (parent is Dictionary and parent.has("background")):
		var bid := _id_of(parent)
		among = among.filter(func(i: int) -> bool: return int(d.card_backgrounds[i]) == bid)
	var n := among.size()
	if n == 0:
		return null
	if by == "id":
		if not _is_number(key):
			return null
		var i := d.card_ids.find(int(to_num(null, key)))
		return _card_ref(i) if i >= 0 and i in among else null
	if by == "ord":
		var here := among.find(card_index)
		match str(key):
			"this":
				return _card_ref(card_index)
			"next":
				return _card_ref(among[(here + 1) % n] if here >= 0 else among[0])
			"prev":
				return _card_ref(among[(here - 1 + n) % n] if here >= 0 else among[n - 1])
			"last":
				return _card_ref(among[n - 1])
			"middle":
				return _card_ref(among[n / 2])
			"any":
				return _card_ref(among[_rng.randi_range(0, n - 1)])
		var k: int = talk.ORDINALS.get(str(key), 0)
		return _card_ref(among[k - 1]) if k >= 1 and k <= n else null
	if _is_number(key) and by != "name":
		var k := int(to_num(null, key))
		return _card_ref(among[k - 1]) if k >= 1 and k <= n else null
	var name := str_of(key).to_lower()
	for i in among:
		if str(d.card_names[i]).to_lower() == name:
			return _card_ref(i)
	# card "card id 3005", a long id or name (… of stack "x")
	var of_stack := name.find(" of stack ")
	if of_stack > 0:
		name = name.substr(0, of_stack).strip_edges()
	if name.begins_with("card id ") or name.begins_with("cd id "):
		return _find_card(m, "id", name.get_slice(" id ", 1).strip_edges(), parent)
	if (name.begins_with("card \"") or name.begins_with("cd \"")) and name.ends_with("\""):
		var inner := name.substr(name.find("\"") + 1)
		return _find_card(m, "name", inner.substr(0, inner.length() - 1), parent)
	if of_stack > 0:
		for i in among:
			if str(d.card_names[i]).to_lower() == name:
				return _card_ref(i)
	return null


func _find_background(m: HZMessage, by: String, key: Variant) -> Variant:
	var d := stack.data
	var ids: Array = d.background_ids
	var n := ids.size()
	var bid = null
	if by == "id":
		if _is_number(key) and ids.has(int(to_num(null, key))):
			bid = int(to_num(null, key))
	elif by == "ord":
		var here := ids.find(int(d.card_backgrounds[card_index]))
		match str(key):
			"this":
				bid = ids[here]
			"next":
				bid = ids[(here + 1) % n]
			"prev":
				bid = ids[(here - 1 + n) % n]
			"last":
				bid = ids[n - 1]
			"middle":
				bid = ids[n / 2]
			"any":
				bid = ids[_rng.randi_range(0, n - 1)]
			_:
				var k: int = talk.ORDINALS.get(str(key), 0)
				if k >= 1 and k <= n:
					bid = ids[k - 1]
	elif _is_number(key) and by != "name":
		var k := int(to_num(null, key))
		if k >= 1 and k <= n:
			bid = ids[k - 1]
	else:
		var name := str_of(key).to_lower()
		for i in n:
			if str(d.background_names[i]).to_lower() == name:
				bid = ids[i]
	if bid == null:
		return null
	if int(bid) == int(d.card_backgrounds[card_index]):
		return background_of()
	return {"background": int(bid)}


## A part: of the card shown, or of the card or background given
func _find_part(m: HZMessage, type: String, layer: String, by: String, key: Variant, parent: Variant) -> Variant:
	if parent is HZPanel:
		return _part_in_panel(m, parent, type, by, key)
	var ci := card_index
	var holder: Node = null
	if parent != null:
		if parent is HZBackground or (parent is Dictionary and parent.has("background")):
			holder = background_node(_id_of(parent))
			layer = "background"
			ci = stack.data.card_backgrounds.find(_id_of(parent))
			if int(stack.data.card_backgrounds[card_index]) == _id_of(parent):
				ci = card_index
		else:
			ci = card_index_of(parent)
			if ci < 0:
				return null
	# (no card or bkgnd word, and not of a background: field "X" of card "Y" looks in Y's background too, as HZ.part does)
	var bare := layer == "" and holder == null
	if holder == null:
		if layer == "":
			layer = "background" if type == "field" else "card"
		if layer == "card":
			holder = this_card if ci == card_index else _card_node(ci)
		else:
			holder = background_node(int(stack.data.card_backgrounds[ci]))
	var found = _part_in_holder(m, holder, StringName(type), by, key)
	if found == null and bare and type == "control" and by != "ord" and not (_is_number(key) and by != "name") and ci == card_index:
		# (control "Name" with no card or bkgnd word: the card's, then the background's, as TTalk's control)
		found = _part_in_holder(m, background_node(int(stack.data.card_backgrounds[ci])), &"control", by, key)
	if found == null and bare and (type == "field" or type == "button") and by != "ord":
		# (HyperZebra: a field alone is a background field, then a card field; a button the other way, as HZ.part; also of a
		# card named: TTalk.getObject's unqualified)
		var other: Node = (this_card if ci == card_index else _card_node(ci)) if type == "field" \
			else background_node(int(stack.data.card_backgrounds[ci]))
		if other != null:
			found = _part_in_holder(m, other, StringName(type), by, key)
	if found == null:
		return null
	if found.on_background() and ci != card_index:
		return {"part": found, "card": stack.data.card_ids[ci]}
	return found


## button "x" of panel P (OpenXTalk's control of a group): among the panel's members of that type, by id, number or name;
## its controls are its buttons and fields, then its shapes (OPanel.members, TTalk)
func _part_in_panel(m: HZMessage, panel: HZPanel, type: String, by: String, key: Variant) -> Variant:
	var holder := panel.get_parent()
	if holder == null:
		return null
	var list: Array = []
	if type == "control":
		var shapes: Array = []
		for k in holder.get_children():
			if k is HZPart and k.panel_id == panel.hz_id:
				if k is HZShape:
					shapes.append(k)
				elif k is HZButton or k is HZField:
					list.append(k)
		list.append_array(shapes)
	else:
		for k in _parts_index(holder)[StringName(type)]:
			if k.panel_id == panel.hz_id:
				list.append(k)
	return _part_by(m, list, by, key)


## _part_by in a holder's parts: a name from the holder's index
func _part_in_holder(m: HZMessage, holder: Node, type: StringName, by: String, key: Variant) -> Variant:
	if holder == null:
		return null
	if by != "id" and by != "ord" and not (_is_number(key) and by != "name"):
		var p = _part_named(holder, type, str_of(key).to_lower())
		if p != null:
			return p
	return _part_by(m, _parts_index(holder)[type], by, key)


func _part_by(m: HZMessage, list: Array, by: String, key: Variant) -> Variant:
	var n := list.size()
	if by == "id":
		if not _is_number(key):
			return null
		var id := int(to_num(null, key))
		for p in list:
			if p.hz_id == id:
				return p
		return null
	if by == "ord":
		if n == 0:
			return null
		match str(key):
			"last":
				return list[n - 1]
			"middle":
				return list[n / 2]
			"any":
				return list[_rng.randi_range(0, n - 1)]
			"this", "next", "prev":
				return null
		var k: int = talk.ORDINALS.get(str(key), 0)
		return list[k - 1] if k >= 1 and k <= n else null
	if _is_number(key) and by != "name":
		var k := int(to_num(null, key))
		return list[k - 1] if k >= 1 and k <= n else null
	var name := str_of(key).to_lower()
	for p in list:
		if p.hz_name.to_lower() == name:
			return p
	# (cd btn "2" with no button of that name: button 2, HyperZebra's answer; HyperCard J-2.3 stops: probe C Err Quoted Btn)
	if name.is_valid_int():
		var k := name.to_int()
		return list[k - 1] if k >= 1 and k <= n else null
	return null


# ---------------------------------------------------------------------------------------------- display effects

const EFFECT_PROPS := [&"effects", &"effectstrength", &"pictureeffects", &"pictureeffectstrength"]


## the effects, effectStrength, pictureEffects or pictureEffectStrength of an object (EffectProperties.get)
func _effects_prop(m: HZMessage, n: Object, prop: StringName) -> Variant:
	if prop == &"pictureeffects" or prop == &"pictureeffectstrength":
		if not (n is HZLayer):
			_error(m, _t("pictureEffects requires a card or background", "pictureEffectsにはカードまたはバックグラウンドを指定してください"))
			return ""
		return n.picture_effects if prop == &"pictureeffects" else HZEffects.num(n.picture_effect_strength)
	return n.effects if prop == &"effects" else HZEffects.num(n.effect_strength)


## set the effects … of an object (EffectProperties.set): the text read as HyperZebra reads it, kept as it was written
func _set_effects_prop(m: HZMessage, n: Object, prop: StringName, v: Variant) -> void:
	var picture := prop == &"pictureeffects" or prop == &"pictureeffectstrength"
	if picture and not (n is HZLayer):
		_error(m, _t("pictureEffects requires a card or background", "pictureEffectsにはカードまたはバックグラウンドを指定してください"))
		return
	var strength: float = n.picture_effect_strength if picture else n.effect_strength
	if prop == &"effectstrength" or prop == &"pictureeffectstrength":
		var sv: Variant = HZEffects.strength_of(str_of(v))
		if sv is Dictionary:
			_error(m, _t(sv.error[0], sv.error[1]))
			return
		if picture:
			n.picture_effect_strength = sv
		else:
			n.effect_strength = sv
	else:
		var fx := HZEffects.parse(str_of(v), strength)
		if fx.has("error"):
			_error(m, _t(fx.error[0], fx.error[1]))
			return
		if picture:
			n.picture_effects = fx.text
		else:
			n.effects = fx.text
	changes.dirty = true
	drawn_effects.changed(n)


# ---------------------------------------------------------------------------------------------- panels (OPanel)

## The panels of a card's or background's node, in their order (panel 1 first)
func panels_of(layer: Variant) -> Array:
	var out := []
	if layer is Node:
		for k in layer.get_children():
			if k is HZPanel:
				out.append(k)
	return out


## The panel a part is in (of its card or background), or null
func panel_of(p: Variant) -> HZPanel:
	if not (p is HZPart) or p.panel_id == 0 or p.get_parent() == null:
		return null
	var pn = _parts_index(p.get_parent()).panels.get(p.panel_id)
	return pn if pn != null and is_instance_valid(pn) else null


## A panel's parts: its buttons and fields in their order, then its shapes (OPanel.members)
func panel_members(pn: HZPanel) -> Array:
	if pn == null or pn.get_parent() == null:
		return []
	var c := _parts_index(pn.get_parent())
	if c.members == null:
		# (each panel's parts, made once for the layer: the timelines ask for every panel's in every frame)
		var by := {}
		for k in pn.get_parent().get_children():
			if k is HZPart and k.panel_id != 0:
				if not by.has(k.panel_id):
					by[k.panel_id] = [[], []]
				by[k.panel_id][1 if k is HZShape else 0].append(k)
		c.members = by
	var m = c.members.get(pn.hz_id)
	return [] if m == null else m[0] + m[1]


## The rectangle round a panel's parts, at their own places (OPanel.updateBounds; 0,0,0,0 while it has none)
func panel_rect(pn: HZPanel) -> Rect2i:
	var first := true
	var r := Rect2i()
	for p in panel_members(pn):
		var at: Vector2 = p.hz_own.position if p.hz_own != null else p.position
		var pr := Rect2i(Vector2i(roundi(at.x), roundi(at.y)), Vector2i(roundi(p.size.x), roundi(p.size.y)))
		if first:
			r = pr
			first = false
		else:
			var x1 := mini(r.position.x, pr.position.x)
			var y1 := mini(r.position.y, pr.position.y)
			var x2 := maxi(r.end.x, pr.end.x)
			var y2 := maxi(r.end.y, pr.end.y)
			r = Rect2i(x1, y1, x2 - x1, y2 - y1)
	return r


## Moves a panel's parts together so the rectangle round them starts at x, y (OPanel.setTopLeft); a part moved itself leaves the others
func move_panel(m: HZMessage, pn: HZPanel, x: int, y: int) -> void:
	var r := panel_rect(pn)
	var d := Vector2i(x, y) - r.position
	if d == Vector2i.ZERO:
		return
	for p in panel_members(pn):
		var at := _own_topleft(p)
		set_prop(m, p, &"topleft", "%d,%d" % [at.x + d.x, at.y + d.y])


## A part's top left at its own place (a timeline's pose aside)
func _own_topleft(p: HZPart) -> Vector2i:
	var at: Vector2 = p.hz_own.position if p.hz_own != null else p.position
	return Vector2i(roundi(at.x), roundi(at.y))


## panel "name", panel N (its number), panel id N of a card or background (TTalk.findPanel): a quoted number is a name;
## a panel of the card is looked for first, then of its background when no layer or owner was written
func _find_panel(_m: HZMessage, layer: String, by: String, key: Variant, parent: Variant) -> Variant:
	var owner: Variant = this_card
	if parent != null:
		owner = _script_node(parent)
		if not (owner is HZLayer):
			return null
	elif layer == "background":
		owner = background_of()
	var found = _panel_by(panels_of(owner), by, key)
	if found == null and layer == "" and parent == null and owner == this_card:
		found = _panel_by(panels_of(background_of()), by, key)
	return found


func _panel_by(list: Array, by: String, key: Variant) -> Variant:
	if by == "ord":
		return _nth(list, str(key))
	var r := str_of(key).strip_edges()
	if by == "id":
		if not r.is_valid_int():
			return null
		for pn in list:
			if pn.hz_id == r.to_int() and r.to_int() != 0:
				return pn
		return null
	if by != "name" and r.length() > 0 and r.is_valid_int() and not r.begins_with("-") and not r.begins_with("+"):
		var n := r.to_int()
		return list[n - 1] if n >= 1 and n <= list.size() else null
	for pn in list:
		if pn.hz_name.to_lower() == r.to_lower():
			return pn
	return null


## set the panel of a part (TUtil.setPanelOfPart): a panel of its own card or background by its name, "panel 2",
## "panel id 3", or empty to take it out
func _set_part_panel(m: HZMessage, p: HZPart, value: String) -> void:
	var v := value.strip_edges()
	var found: Variant = null
	if v != "":
		var list := panels_of(p.get_parent())
		found = _panel_by(list, "name", v)
		if found == null:
			var re := RegEx.create_from_string("(?is)^(?:(?:card|cd|bkgnd|bg|background)\\s+)?panel\\s+(id\\s+)?(\"?)(.*?)\\2$")
			var rm := re.search(v)
			if rm != null:
				var quoted := rm.get_string(2) != ""
				found = _panel_by(list, "id" if rm.get_string(1) != "" else ("name" if quoted else "key"), rm.get_string(3))
		if found == null:
			_error(m, _t("No such panel: ", "パネルがありません:") + v)
			return
	var next: int = 0 if found == null else int(found.hz_id)
	if next == p.panel_id:
		return
	p.panel_id = next
	timelines.panel_changed(null)
	drawn_effects.changed(p)
	changes.dirty = true


## The key of a panel's named values that is key but for its case, or null (OPanel.key)
static func _panel_key(pn: HZPanel, key: String) -> Variant:
	var lower := key.to_lower()
	for k in pn.values:
		if str(k).to_lower() == lower:
			return k
	return null


## the data "k" of a panel: one of its named values, empty when it has none (OPanel.getData)
func panel_data(pn: HZPanel, key: String) -> String:
	var k: Variant = _panel_key(pn, key)
	return "" if k == null else str_of(pn.values[k])


## set the data "k" of a panel to v (OPanel.setData): empty takes the key away; a key there in another case keeps its own
## spelling
func set_panel_data(m: HZMessage, pn: HZPanel, key: String, v: Variant) -> void:
	if key.is_empty():
		_error(m, _t("Panel Data key is empty", "Panel Dataのキーが空です"))
		return
	var value := str_of(v)
	var k: Variant = _panel_key(pn, key)
	# (a new Dictionary: the one the scene gave is not changed in place)
	var vals: Dictionary = pn.values.duplicate()
	if value.is_empty():
		if k != null:
			vals.erase(k)
	else:
		vals[key if k == null else k] = value
	pn.values = vals
	changes.dirty = true


## A panel's property (TUtil.getProperty for an OPanel), or null when it has none of that name
func _panel_prop(m: HZMessage, pn: HZPanel, prop: StringName) -> Variant:
	var r := panel_rect(pn)
	match prop:
		&"visible":
			return pn.visible
		&"left":
			return r.position.x
		&"top":
			return r.position.y
		&"right":
			return r.end.x
		&"bottom":
			return r.end.y
		&"width":
			return r.size.x
		&"height":
			return r.size.y
		&"loc", &"location":
			return "%d,%d" % [r.position.x + r.size.x / 2, r.position.y + r.size.y / 2]
		&"topleft":
			return "%d,%d" % [r.position.x, r.position.y]
		&"rect", &"rectangle":
			return "%d,%d,%d,%d" % [r.position.x, r.position.y, r.end.x, r.end.y]
		&"number":
			return panels_of(pn.get_parent()).find(pn) + 1
		&"hilitedbuttonname", &"hilitedbutton", &"hilitedbuttonid":
			# (OpenXTalk group: the member radio button that is highlighted)
			var at := 0
			for p in panel_members(pn):
				if not (p is HZButton):
					continue
				at += 1
				if p.hilite:
					return p.hz_name if prop == &"hilitedbuttonname" else (at if prop == &"hilitedbutton" else p.hz_id)
			return "" if prop == &"hilitedbuttonname" else 0
		&"hscroll", &"vscroll":
			return pn.get_meta("hz_" + str(prop), "0")
		&"text":
			# (contents is no property of a panel: a custom one, as in TUtil)
			return pn.contents
		&"data":
			return HZCollection.encode({"a": false, "entries": pn.values.duplicate()}) if not pn.values.is_empty() else ""
		&"datakeys":
			return "\n".join(PackedStringArray(pn.values.keys()))
	return null


## Sets a panel's property (TUtil.setProperty for an OPanel); false when it has none of that name
func _set_panel_prop(m: HZMessage, pn: HZPanel, prop: StringName, v: Variant) -> bool:
	match prop:
		&"visible":
			pn.visible = truth(m, v)
			timelines.panel_changed(pn)
			return true
		&"text":
			pn.contents = str_of(v)
			return true
		&"name":
			pn.hz_name = str_of(v)
			return true
		&"left", &"top", &"right", &"bottom":
			var r := panel_rect(pn)
			var n := integer(m, v)
			var x := r.position.x
			var y := r.position.y
			match prop:
				&"left":
					x = n
				&"top":
					y = n
				&"right":
					x = n - r.size.x
				_:
					y = n - r.size.y
			move_panel(m, pn, x, y)
			return true
		&"loc", &"location", &"topleft":
			var xy := str_of(v).split(",")
			if xy.size() != 2:
				_error(m, _t("Coordinates are required here", "ここには座標が要ります"))
				return true
			var r2 := panel_rect(pn)
			var x2 := integer(m, xy[0].strip_edges())
			var y2 := integer(m, xy[1].strip_edges())
			if prop != &"topleft":
				x2 -= r2.size.x / 2
				y2 -= r2.size.y / 2
			move_panel(m, pn, x2, y2)
			return true
		&"rect", &"rectangle":
			var q := str_of(v).split(",")
			if q.size() != 4:
				_error(m, _t("A rectangle is required here", "ここには長方形が要ります"))
				return true
			move_panel(m, pn, integer(m, q[0].strip_edges()), integer(m, q[1].strip_edges()))
			return true
		&"width", &"height", &"showborder", &"borderwidth", &"opaque", &"backcolor", &"backgroundcolor", &"shadow", &"hilite":
			# (OpenXTalk group's: a panel's size is its parts' bounds, and it draws no look of its own)
			return true
		&"hscroll", &"vscroll":
			pn.set_meta("hz_" + str(prop), str(integer(m, v)))
			return true
		&"enabled":
			for p in panel_members(pn):
				_set_prop(m, p, &"enabled", v)
			return true
		&"data":
			# (a dictionary, a JSON object or empty: all the named values replaced; OPanel.setAllData)
			var t := str_of(v)
			var next := {}
			if t.strip_edges() != "":
				if HZCollection.is_collection(t):
					var c := HZCollection.decode(t)
					if c.is_empty() or c.a:
						_error(m, _t("the data requires a dictionary", "data には辞書が要ります"))
						return true
					next = c.entries
				elif t.strip_edges().begins_with("{"):
					var j = JSON.parse_string(t)
					if not (j is Dictionary):
						_error(m, _t("the data requires a dictionary (such as {score: 100}), a JSON object, or empty",
							"data には辞書({score: 100} など)・JSON のオブジェクト・空のどれかが要ります"))
						return true
					for k in j:
						var jv = j[k]
						next[str(k)] = jv if jv is String else JSON.stringify(jv)
				else:
					_error(m, _t("the data requires a dictionary (such as {score: 100}), a JSON object, or empty",
						"data には辞書({score: 100} など)・JSON のオブジェクト・空のどれかが要ります"))
					return true
			var vals := {}
			for k in next:
				var kv := str_of(next[k])
				if kv == "":
					continue
				var have := ""
				for e in vals:
					if str(e).to_lower() == str(k).to_lower():
						have = e
				vals[have if have != "" else str(k)] = kv
			pn.values = vals
			return true
	return false


## Whether a part is one "the number of <kind>s" counts
func _counted(p: Node, kind: StringName) -> bool:
	match kind:
		&"button":
			return p is HZButton
		&"field":
			return p is HZField
		&"part":
			return p is HZButton or p is HZField
		&"shape":
			return p is HZShape
		&"graphic":
			return p is HZShape and not p.has_meta(&"hz_has_texture")
		&"image":
			return p is HZShape and p.has_meta(&"hz_has_texture")
	return true


## the number of cards, backgrounds, buttons, fields, parts, marked cards (of a parent)
func number_of_objects(m: HZMessage, kind: StringName, layer: StringName, parent: Variant) -> int:
	if m.stopped:
		return 0
	var d := stack.data
	match kind:
		&"card":
			if parent is HZBackground or (parent is Dictionary and parent.has("background")):
				var bid := _id_of(parent)
				return Array(d.card_backgrounds).filter(func(b: int) -> bool: return b == bid).size()
			return d.card_ids.size()
		&"background":
			return d.background_ids.size()
		&"markedcard":
			return marked.size()
		&"menus":
			return menus_model.menus.size()
		&"menuitems":
			if parent is Dictionary and parent.has("hzmenu"):
				return parent.hzmenu.items.size()
			var mn = menus_model.menu(str_of(parent))
			return mn.items.size() if mn != null else 0
		&"windows":
			return window_names().size()
		&"sprite":
			# (the number of sprites: the card's and its background's; card sprites, bkgnd sprites: the one's own)
			var n := 0
			if layer != &"background":
				n += game.sprites_of(this_card).size()
			if layer != &"card":
				n += game.sprites_of(background_of()).size()
			return n
		&"panel":
			# (the number of panels: the card's; bkgnd panels: its background's; of a card or background: that one's)
			var owner: Variant = background_of() if layer == &"background" else this_card
			if parent != null:
				owner = _script_node(parent)
				if layer == &"background" and owner is HZCard:
					owner = background_of()
			return panels_of(owner).size()
		&"button", &"field", &"part", &"shape", &"control", &"graphic", &"image":
			var holder: Node = null
			if parent is HZPanel:
				# (the controls of a group: its members, buttons and fields then shapes, OPanel.members)
				var members: Array = _parts_index(parent.get_parent())[&"control"].filter(func(p: Node) -> bool: return p.panel_id == parent.hz_id)
				return members.filter(func(p: Node) -> bool: return _counted(p, kind)).size()
			if parent != null:
				if parent is HZBackground or (parent is Dictionary and parent.has("background")):
					holder = background_node(_id_of(parent))
				else:
					var ci := card_index_of(parent)
					if ci < 0:
						return 0
					if layer == &"background":
						holder = background_node(int(d.card_backgrounds[ci]))
					else:
						holder = this_card if ci == card_index else _card_node(ci)
			else:
				var l := layer
				if l == &"":
					l = &"background" if kind == &"field" else &"card"
				holder = this_card if l == &"card" else background_of()
			if kind == &"control":
				# (the controls: the buttons, fields and shapes, as TTalk counts a card's or background's stacking)
				return _parts(holder, &"part").size() + _parts(holder, &"shape").size()
			if kind == &"graphic" or kind == &"image":
				# (OpenXTalk: the graphics are the shapes without a picture, the images those with one)
				return _parts(holder, &"shape").filter(func(p: Node) -> bool: return _counted(p, kind)).size()
			return _parts(holder, kind).size()
	_error(m, _t("Not in Godot yet: the number of ", "Godot ではまだ使えません: the number of ") + str(kind))
	return 0


## A command HyperCard has that the interpreter passes as words (sort, find, select…)
func builtin_command(m: HZMessage, name: String, words: Array, ctx: Dictionary) -> void:
	var lw: Array = words.map(func(w): return str(w).to_lower())
	if name == "save" and (lw == ["stack"] or lw == ["this", "stack"]):
		# save [this] stack: the changes written now, a locked stack's too (HyperZebra's save writes the stack's file)
		changes.save(true)
		return
	if (name == "start" or name == "stop") and words.size() >= 2 and str(words[0]).to_lower() == "using" and str(words[1]).to_lower() == "stack":
		# start using stack: with no name, nothing (HyperZebra: probe MYS Start Using Stack); with one, the stacksInUse
		# lists it (an exported stack has no others to read scripts from)
		if words.size() == 2:
			return
		var nm := " ".join(PackedStringArray(words.slice(2))).strip_edges()
		if nm.begins_with("\"") and nm.ends_with("\"") and nm.length() >= 2:
			nm = nm.substr(1, nm.length() - 2)
		var lines: Array = Array(str(props.get("stacksinuse", "")).split("\n", false))
		lines.erase(nm)
		if name == "start":
			lines.push_front(nm)
		props["stacksinuse"] = "\n".join(PackedStringArray(lines))
		return
	_error(m, _t("Not in Godot yet: ", "Godot ではまだ動きません: ") + name + " " + " ".join(PackedStringArray(words)))


## delete a part, a menu or a menuItem (a card: later)
func delete_object(m: HZMessage, obj: Variant) -> void:
	if obj is Dictionary and obj.has("hzitem"):
		obj.hzmenu.items.erase(obj.hzitem)
		return
	if obj is Dictionary and obj.has("hzmenu"):
		menus_model.delete_menu(obj.hzmenu)
		return
	if obj is HZSprite:
		await game.delete_sprite(obj)
		return
	if obj is HZEmitter2D:
		game.remove_emitter(obj)
		return
	if obj is HZTileLayer:
		(obj as HZTileLayer).dead = true
		obj.get_parent().remove_child(obj)
		obj.queue_free()
		return
	if obj is HZTileset:
		var used: String = game.delete_tileset(obj)
		if used != "":
			_error(m, used)
		return
	if obj is HZTemplate and game.template2d_number(obj) > 0:
		var kept: String = game.delete_template2d(obj)
		if kept != "":
			_error(m, kept)
		return
	if obj is HZPictureLayer2D:
		(obj as HZPictureLayer2D).dead = true
		obj.get_parent().remove_child(obj)
		obj.queue_free()
		changes.dirty = true
		return
	if obj is HZNode3D:
		# delete model3D "Key": a preset's parts go with it (Scene3DPart.removeNode)
		var w: HZWorld3D = (obj as HZNode3D).world()
		if w != null:
			if view3d != null and view3d.click_node == obj:
				view3d.click_node = null
			w.delete_node(obj)
		return
	var n = node_of(obj)
	if n is HZPanel:
		# delete panel: deletePanel to it, its members stay out of any panel; in a stack from OpenXTalk delete group takes its
		# controls with it (TTalk.deletePanelCommand)
		await _system(n, &"deletePanel", [])
		var holder: Node = n.get_parent()
		if holder == null:
			return
		var members: Array = []
		for k in holder.get_children():
			if k is HZPart and k.panel_id == n.hz_id and (k is HZButton or k is HZField or k is HZShape):
				members.append(k)
		holder.remove_child(n)
		free_node(n)
		for k in members:
			if _oxt():
				await delete_object(m, k)
			elif is_instance_valid(k):
				k.panel_id = 0
		return
	if n is HZPart:
		# (a button or field gets deleteButton / deleteField first, its deletion goes on whatever the handler does: TTalk)
		if n is HZButton or n is HZField:
			await _system(n, &"deleteButton" if n is HZButton else &"deleteField", [])
			if not is_instance_valid(n) or n.get_parent() == null:
				return
		if n.spawned:
			game.remove_part(n)
			return
		n.get_parent().remove_child(n)
		free_node(n)
		return
	_error(m, _t("Not in Godot yet: deleting this", "Godot ではまだ消せません: ") + _name_of(obj, ""))


## The id of a new part of a card or background: past every part's and shape's and past the last one made here, which a
## deleted part does not give back (OCardBase.newPartId)
func new_part_id(holder: Node) -> int:
	var id: int = maxi(1, int(holder.get_meta(&"hz_next_part_id", 0)))
	for k in holder.get_children():
		if k is HZPart:
			id = maxi(id, (k as HZPart).hz_id + 1)
	holder.set_meta(&"hz_next_part_id", id + 1)
	return id


## A new button (standard, autoHilite, 128 by 32), field (rectangle, 128 by 128) in the middle of the card, or shape
## (OShape.create's rectangle: 40,40 and 160 by 100, white with a black line 2 wide) over the other parts, with no name
func new_part(holder: Node, type: String) -> HZPart:
	var id := new_part_id(holder)
	var p: HZPart
	if type == "shape":
		var sh := HZShape.new()
		sh.kind = "rectangle"
		sh.fill = Color.WHITE
		sh.stroke = Color.BLACK
		sh.stroke_width = 2.0
		sh.position = Vector2(40, 40)
		sh.size = Vector2(160, 100)
		sh.name = "shape" + str(id)
		p = sh
	else:
		var button := type == "button"
		p = HZButton.new() if button else HZField.new()
		p.hz_style = "standard" if button else "rectangle"
		if button:
			p.auto_hilite = true
		var cs: Vector2i = stack.data.card_size if stack != null else Vector2i(512, 342)
		var sz := Vector2i(128, 32 if button else 128)
		p.position = Vector2(cs.x / 2 - sz.x / 2, cs.y / 2 - sz.y / 2)
		p.size = Vector2(sz)
		p.name = ("Button " if button else "Field ") + str(id)
	p.hz_id = id
	holder.add_child(p, true)
	return p


## spawn button, field or shape (SpriteLayer.spawnPart, spawnNewPart): a copy of a part, with its contents and script (else a
## new one), on the card shown over its parts, in no panel; it is not kept and goes when the card is left. Null: too many
func spawn_part(m: HZMessage, type: String, src: Variant, part_name: String) -> HZPart:
	var cd := this_card
	game.follow(cd)
	if game.spawned_now().size() >= game.spawn_limit():
		return null
	var p: HZPart
	if src == null:
		p = new_part(cd, type)
	else:
		var from: HZPart = node_of(src)
		var id := new_part_id(cd)
		p = from.duplicate()
		HZStates.copied(from, p) # (its state and states as they are now, its time from 0)
		# (its behavior's object is each part's own)
		if p.has_meta(&"behavior_code"):
			p.remove_meta(&"behavior_code")
		p.hz_id = id
		p.panel_id = 0
		p.name = type + str(id)
		if from.hz_own != null:
			# (a part a timeline moves: its own place and look, not what the timeline gives it now)
			p.hz_own = from.hz_own.duplicate()
			timelines.unpose(p)
		# (what the export does not store, duplicate leaves out)
		if p is HZButton:
			p.contents = from.contents
			p.selected_line = from.selected_line
		elif p is HZField:
			p.text = text_of(m, src)
			p.runs = from.runs.duplicate(true)
			p.rubies = from.rubies.duplicate(true)
		cd.add_child(p, true)
	p.spawned = true
	if part_name != "":
		p.hz_name = part_name
	game.note_spawned(p)
	# (the sprite layer among the card's parts as before)
	game.place_view(cd)
	return p


## copy panel (OpenXTalk's copy of a group, OPanel.copyTo): a new panel on that card or background with copies of the members,
## over the parts there in the order they had; the buttons and fields get new part ids (OCardBase.newPartId), then the shapes
## ids past every id there; the copy keeps names, contents, values, custom properties, scripts, looks and visible. Null when it
## cannot be made
func copy_panel(m: HZMessage, src: HZPanel, dest: Variant) -> Variant:
	var holder: HZLayer = layer_node(dest)
	if holder == null:
		if dest is Dictionary and (dest.has("card") or dest.has("background")):
			_error(m, _t("Not in Godot yet: copying a panel to a card not shown", "Godot ではまだ動きません: 表示していないカードへのパネルのコピー"))
		else:
			_error(m, _t("A panel is copied to a card or a background", "パネルはカードかバックグラウンドへコピーします"))
		return null
	var from: Node = src.get_parent()
	var members: Array = []
	for k in from.get_children():
		if k is HZPart and k.panel_id == src.hz_id and (k is HZButton or k is HZField or k is HZShape):
			members.append(k)
	# (the panel's id: past the panels there and the last one given there, OCardBase.adoptPanel)
	var pid: int = int(holder.get_meta(&"hz_last_panel_id", 0)) + 1
	for k in holder.get_children():
		if k is HZPanel:
			pid = maxi(pid, k.hz_id + 1)
	holder.set_meta(&"hz_last_panel_id", pid)
	var top := 1
	for k in holder.get_children():
		if k is HZPart:
			top = maxi(top, k.hz_id + 1)
	var ids := {}
	for k in members:
		if not (k is HZShape):
			var id: int = maxi(maxi(1, int(holder.get_meta(&"hz_next_part_id", 0))), top)
			ids[k] = id
			holder.set_meta(&"hz_next_part_id", id + 1)
			top = id + 1
	for k in members:
		if k is HZShape:
			ids[k] = top
			top += 1
	var panel: HZPanel = src.duplicate()
	panel.hz_id = pid
	panel.name = "panel" + str(pid)
	holder.add_child(panel, true)
	for k in members:
		var c: HZPart = k.duplicate()
		c.hz_id = ids[k]
		c.panel_id = pid
		c.name = ("shape" if k is HZShape else ("button" if k is HZButton else "field")) + str(ids[k])
		holder.add_child(c, true)
	return panel


func get_prop_async(m: HZMessage, obj: Variant, prop: StringName, adj: StringName = &"") -> Variant:
	return get_prop(m, obj, prop, adj)


func set_prop_async(m: HZMessage, obj: Variant, prop: StringName, v: Variant) -> void:
	if not m.stopped and obj != null and HZStates.is_word(str(prop)) and states.takes(obj, str(prop)):
		# (a state set sends exitState and enterState before the next line: STATE-MACHINE-SPEC-ja.md §4.1)
		await states.set_word(m, obj, str(prop), v)
		return
	set_prop(m, obj, prop, v)


# ---------------------------------------------------------------------------------------------- selection, find, sort, marks

## The selection a script made: {obj (a field), from, to} in its text, or empty
var _sel := {}
## What find found last: {obj, from, to, ref ("bkgnd field 1"), card (id)}
var _found := {}
## Where the next find on the same card goes on (HyperCard): the card, the field, after which character
var _find_resume := {}
## push card
var _pushed: Array = []
var tool := "browse"


## A field as HyperCard names it in the selectedChunk and the foundChunk: card field 2, bkgnd field 1
func field_ref(obj: Variant) -> String:
	var n = node_of(obj)
	if not (n is HZField):
		return _name_of(obj, "")
	var holder: Node = n.get_parent()
	var k := _parts(holder, &"field").find(n) + 1
	var bg: bool = n.on_background()
	if k <= 0:
		return ("bkgnd field id " if bg else "card field id ") + str(n.hz_id)
	return ("bkgnd field " if bg else "card field ") + str(k)


func select_text(m: HZMessage, obj: Variant, from: int, to: int) -> void:
	if m.stopped:
		return
	if obj == null:
		await close_open_field(true, true)
		_sel = {}
		return
	var n = node_of(obj)
	# (select opens an unlocked field without openField; the one open before closes)
	if n is HZField and not n.lock_text:
		await open_field_now(n, false)
	elif _open_field != null and n != _open_field:
		await close_open_field(true, false)
	_sel = {"obj": obj, "from": from, "to": maxi(from, to)}
	if n is HZField and n.has_method("show_selection"):
		n.show_selection(from, to)


func put_selection(m: HZMessage, v: Variant, prep: String) -> void:
	if m.stopped or _sel.is_empty():
		return
	var text := text_of(m, _sel.obj)
	var val := str_of(v)
	var a: int = _sel.from
	var b: int = _sel.to
	if prep == "after":
		a = b
	elif prep == "before":
		b = a
	var keep := _open_field
	var sel := _sel
	set_text(m, _sel.obj, text.substr(0, a) + val + text.substr(b), true)
	_open_field = keep
	_sel = sel
	_sel.from = a + val.length()
	_sel.to = _sel.from


## the selectedLine (selectedLines) or selectedText of a pop-up button: "line 2 of card button 3" (its number among the
## buttons of its card or background) and the chosen line, empty with none chosen (HyperZebra's TUtil)
func popup_selected(m: HZMessage, b: HZButton, text: bool) -> String:
	var line: int = b.selected_line
	if text:
		var lines := text_of(m, b).split("\n")
		return lines[line - 1] if line >= 1 and line <= lines.size() else ""
	if line < 1:
		return ""
	var k := _parts(b.get_parent(), &"button").find(b) + 1
	return "line %d of %s %d" % [line, "background button" if b.on_background() else "card button", k]


## the selectedLine, selectedText, selectedChunk of a field (kind: line, text, chunk): a list field's (autoSelect) line,
## "line 2 to 2 of card field 2" (HyperCard J-2.3 / 2.4), else the selection when it is in the field
func field_selection(f: HZField, kind: String) -> String:
	var n: int = f.get_meta(&"hz_list_line", 0)
	var ref := field_ref(_field_obj(f))
	if n > 0 and f.get_meta(&"hz_autoselect", false):
		var text := HZChunks.normalize_lines(f.text)
		var lines := text.split("\n")
		if n > lines.size():
			return ""
		var a := 0
		for k in n - 1:
			a += lines[k].length() + 1
		match kind:
			"line":
				return "line %d to %d of %s" % [n, n, ref]
			"text", "ion":
				return lines[n - 1]
			"chunk":
				return "char %d to %d of %s" % [a + 1, a + lines[n - 1].length(), ref]
	if not _sel.is_empty() and node_of(_sel.obj) == f:
		return _text_state(_sel, "text" if kind == "ion" else kind)
	return ""


## the selectedText, selectedChunk, selectedLine, selectedField (kind: text, chunk, line, field, loc) of a selection or found text
func _text_state(st: Dictionary, kind: String) -> String:
	if st.is_empty() or st.obj == null:
		return ""
	var text := text_of(null if false else HZMessage.new(), st.obj)
	var ref: String = st.get("ref", field_ref(st.obj))
	match kind:
		"text":
			return text.substr(st.from, st.to - st.from)
		"chunk":
			return "char %d to %d of %s" % [st.from + 1, st.to, ref]
		"line":
			return "line %d of %s" % [text.substr(0, st.from).count("\n") + 1, ref]
		"field":
			return ref
	return ""


## find: from the card shown on (after what was found on it last), each card's background fields, then its card fields
func find_text(m: HZMessage, query: String, mode: String, international: bool, only: Variant, marked_only: bool) -> void:
	if m.stopped:
		return
	if query.strip_edges() == "":
		_found = {}
		result = "Not found"
		return
	var d := stack.data
	var count := d.card_ids.size()
	var here_id: int = d.card_ids[card_index]
	var resume := not _find_resume.is_empty() and int(_find_resume.card) == here_id
	var fields: Array = []
	var resume_at := -1
	if only is Dictionary and only.has("find_spec"):
		# a field named by its kind and key: the matching field on each card searched (HyperZebra's FindFieldSpec)
		for k in count:
			var i := (card_index + k) % count
			if marked_only and not marked.has(int(d.card_ids[i])):
				continue
			var holder: Node = background_node(int(d.card_backgrounds[i])) if only.bg else (this_card if i == card_index else _card_node(i))
			var list := _parts(holder, &"field")
			for n in list.size():
				var f = list[n]
				if not _spec_hit(only, f, n):
					continue
				if k == 0 and resume and _find_resume.bg == only.bg and f.hz_id == int(_find_resume.field):
					resume_at = fields.size()
				fields.append([i, f])
	elif only != null:
		# (a card field of another card: find … in cd fld "CF" in cd "_2" searches it there)
		var at := card_index
		var node = node_of(only)
		if node.on_background() and node.get_parent() is HZBackground:
			# a bkgnd field: searched on every card of its background, from this card on (bg fld "Note" of first card of
			# bg "Data": HyperZebra's FindFieldSpec with the background's id)
			var bid := int(node.get_parent().hz_id)
			for k in count:
				var i := (card_index + k) % count
				if int(d.card_backgrounds[i]) != bid or (marked_only and not marked.has(int(d.card_ids[i]))):
					continue
				if k == 0 and resume and _find_resume.bg and node.hz_id == int(_find_resume.field):
					resume_at = fields.size()
				fields.append([i, node])
		else:
			# (a card field of another card: find … in cd fld "CF" in cd "_2" searches it there)
			if node.get_parent() is HZCard and node.get_parent() != this_card:
				var ix := Array(d.card_ids).find(int(node.get_parent().hz_id))
				if ix >= 0:
					at = ix
			fields.append([at, node])
			if resume and node.hz_id == int(_find_resume.field):
				resume_at = 0
	else:
		for k in count:
			var i := (card_index + k) % count
			if marked_only and not marked.has(int(d.card_ids[i])):
				continue
			var bg := background_node(int(d.card_backgrounds[i]))
			for f in _parts(bg, &"field"):
				if f.get_meta("hz_dontsearch", false):
					continue
				if k == 0 and resume and _find_resume.bg and f.hz_id == int(_find_resume.field):
					resume_at = fields.size()
				fields.append([i, f])
			var holder: Node = this_card if i == card_index else _card_node(i)
			for f in _parts(holder, &"field"):
				if f.get_meta("hz_dontsearch", false):
					continue
				if k == 0 and resume and not _find_resume.bg and f.hz_id == int(_find_resume.field):
					resume_at = fields.size()
				fields.append([i, f])
	var total := fields.size()
	var first := resume_at if resume_at >= 0 else 0
	for k in total + 1:
		if k == total and resume_at < 0:
			break
		if total == 0:
			break
		var e: Array = fields[(first + k) % total]
		var i: int = e[0]
		var f = e[1]
		var obj: Variant = f
		if f is HZField and f.on_background() and i != card_index:
			obj = {"part": f, "card": d.card_ids[i]}
		var text := text_of(m, obj)
		var from: int = int(_find_resume.after) if k == 0 and resume_at >= 0 else 0
		var r: Variant = HZFind.find_in(text, query, mode, from)
		if r != null:
			var ref := field_ref(f)
			if i != card_index:
				await _go_to(i, true)
			var node = f
			_sel = {}
			_found = {"obj": node, "from": r[0], "to": r[1], "ref": ref, "card": d.card_ids[card_index]}
			_find_resume = {"card": d.card_ids[card_index], "field": node.hz_id, "bg": node.on_background(), "after": r[1]}
			result = ""
			return
	_found = {}
	result = "Not found"


## the selectedButton of [card|bg] family N [of <card>]: "card button 3" (with " of card id …" for another card's), empty
## when none of the family is hilited (HyperZebra's TUtil selectedbutton)
func selected_button(m: HZMessage, bg: bool, family: Variant, card: Variant) -> String:
	var f_text := str_of(family).replace("\"", "").strip_edges()
	if not f_text.is_valid_int():
		_error(m, _t("The family number is not a number: ", "ファミリーの番号が数ではありません: ") + f_text)
		return ""
	var f := f_text.to_int()
	if f < 1 or f > 15:
		_error(m, _t("family must be between 1 and 15: ", "ファミリーは1から15までです: ") + f_text)
		return ""
	var ci := card_index
	if card != null:
		ci = card_index_of(card)
		if ci < 0:
			return ""
	var cid: int = stack.data.card_ids[ci]
	var holder: Node = background_node(int(stack.data.card_backgrounds[ci])) if bg else (this_card if ci == card_index else _card_node(ci))
	var list := _parts(holder, &"button")
	for i in list.size():
		var b = list[i]
		var obj: Variant = {"part": b, "card": cid} if bg and ci != card_index else b
		if int(to_num(null, get_prop(m, obj, &"family", &""))) == f and truth(m, get_prop(m, obj, &"hilite", &"")):
			var out := ("background button " if bg else "card button ") + str(i + 1)
			if card != null and ci != card_index:
				out += " of card id " + str(cid)
			return out
	return ""


## there is a file / folder / document / disk / application / program: as HyperZebra's existenceOf sees them from an
## exported stack (an empty name is none; a relative name in the stack's folder: what the game wrote, what came with it;
## only this program)
## specialFolderPath(name) (OpenXTalk; HyperZebra's TUtil): the computer's temporary, home, documents, desktop, downloads
## and support folders, empty for one it does not know; in a browser every one is the game's own storage (user://)
func special_folder(name: String) -> String:
	var n := name.strip_edges().to_lower()
	if not n in ["temporary", "temp", "home", "documents", "desktop", "downloads", "preferences", "support", "cache"]:
		return ""
	if OS.has_feature("web"):
		return OS.get_user_data_dir()
	var home := OS.get_environment("USERPROFILE" if OS.get_name() == "Windows" else "HOME")
	match n:
		"temporary", "temp":
			var t := OS.get_environment("TMPDIR") if OS.get_name() != "Windows" else OS.get_environment("TEMP")
			return (t if t != "" else "/tmp").trim_suffix("/").trim_suffix("\\")
		"home":
			return home
		"documents":
			return OS.get_system_dir(OS.SYSTEM_DIR_DOCUMENTS)
		"desktop":
			return OS.get_system_dir(OS.SYSTEM_DIR_DESKTOP)
		"downloads":
			return OS.get_system_dir(OS.SYSTEM_DIR_DOWNLOADS)
	return home + "/Library/Application Support" if OS.get_name() == "macOS" else OS.get_data_dir()


func thing_exists(kind: String, name: String) -> bool:
	if name.strip_edges() == "":
		return false
	match kind:
		"file", "document":
			return files.file_exists(name)
		"folder":
			return files.folder_exists(name)
		"program":
			return name.to_lower() in ["hypercard", "wild", "hyperzebra"]
	return false


## URL "…" as a value: a file's text or bytes, a page's text (waits for it); an error stops the handler
func fetch_url(m: HZMessage, address: Variant) -> Variant:
	if m.stopped:
		return ""
	var r = await files.fetch(str_of(address))
	if r == null:
		_error(m, _t(files.err[0], files.err[1]))
		return ""
	return r


## Is field f (number n + 1 of its card's or background's) the one a find field spec names (by id, number or name)
static func _spec_hit(spec: Dictionary, f: Variant, n: int) -> bool:
	match str(spec.kind):
		"id":
			return str(f.hz_id) == str(spec.value)
		"number":
			return str(n + 1) == str(spec.value)
	return str(f.hz_name) != "" and str(f.hz_name).to_lower() == str(spec.value).to_lower()


## mark cards by finding: each card on which find would find the text, in the field named (a spec looked up on each card, or
## one field) or in any field find searches (HyperZebra's markCards)
func mark_found(m: HZMessage, on: bool, query: String, mode: String, only: Variant) -> void:
	if m.stopped or query.strip_edges() == "":
		return
	var d := stack.data
	for i in d.card_ids.size():
		var bg := background_node(int(d.card_backgrounds[i]))
		var holder: Node = this_card if i == card_index else _card_node(i)
		var objs: Array = []
		if only is Dictionary and only.has("find_spec"):
			var list := _parts(bg if only.bg else holder, &"field")
			for n in list.size():
				if _spec_hit(only, list[n], n):
					objs.append(list[n])
		elif only != null:
			var node = node_of(only)
			if node.get_parent() == (bg if node.on_background() else holder):
				objs.append(node)
		else:
			for f in _parts(bg, &"field") + _parts(holder, &"field"):
				if not f.get_meta("hz_dontsearch", false):
					objs.append(f)
		for f in objs:
			var obj: Variant = f
			if f.on_background() and i != card_index:
				obj = {"part": f, "card": d.card_ids[i]}
			if HZFind.find_in(text_of(m, obj), query, mode, 0) != null:
				set_prop(m, {"card": d.card_ids[i]}, &"marked", on)
				break


## The values in the order a sort gives them (keys beside them: by …), stable; numeric with a key that is no number keeps the order
func sort_values(m: HZMessage, items: Array, keys: Array, descending: bool, how: String) -> Array:
	var order: Array = range(items.size())
	var nums: Array = []
	if how == "numeric":
		for k in keys:
			var t := str_of(k).strip_edges()
			if not t.is_valid_float():
				return items
			nums.append(t.to_float())
	var cmp := func(a: int, b: int) -> int:
		var c := 0
		if how == "numeric":
			c = 0 if nums[a] == nums[b] else (-1 if nums[a] < nums[b] else 1)
		elif how == "datetime":
			var x: Variant = HZDates.seconds_of(str_of(keys[a]))
			var y: Variant = HZDates.seconds_of(str_of(keys[b]))
			if x != null and y != null:
				c = 0 if x == y else (-1 if x < y else 1)
			elif x != null:
				c = -1
			elif y != null:
				c = 1
		else:
			c = compare_text(str_of(keys[a]), str_of(keys[b]))
		return -c if descending else c
	# (a merge sort: stable, as the JDK's)
	order = _merge_sort(order, cmp)
	return order.map(func(i: int) -> Variant: return items[i])


func _merge_sort(a: Array, cmp: Callable) -> Array:
	if a.size() <= 1:
		return a
	var mid := a.size() / 2
	var l := _merge_sort(a.slice(0, mid), cmp)
	var r := _merge_sort(a.slice(mid), cmp)
	var out: Array = []
	var i := 0
	var j := 0
	while i < l.size() and j < r.size():
		if cmp.call(r[j], l[i]) < 0:
			out.append(r[j])
			j += 1
		else:
			out.append(l[i])
			i += 1
	out.append_array(l.slice(i))
	out.append_array(r.slice(j))
	return out


## Shows card i for reading a condition on it (sort cards by, mark cards where), without messages or drawing
func show_for_eval(i: int) -> void:
	if i != card_index:
		_show(i, false)


## sort cards [of a background] by a key read on each card
func sort_cards(m: HZMessage, ctx: Dictionary, talk_: HZTalk, descending: bool, how: String, by: Variant, marked_only: bool, of_bg: Variant) -> void:
	if by == null:
		_error(m, _t("sort cards needs by", "sort cards には by が要ります"))
		return
	var d := stack.data
	var here := card_index
	var here_id: int = d.card_ids[card_index]
	var bid := -1
	if of_bg != null:
		var bg = await talk_.object(ctx, of_bg, false)
		if bg == null:
			return
		bid = _id_of(bg)
	var which: Array = []
	for i in d.card_ids.size():
		if (bid < 0 or int(d.card_backgrounds[i]) == bid) and (not marked_only or marked.has(int(d.card_ids[i]))):
			which.append(i)
	# a card the key fails on (no such field on its background) is no error: in a text sort its key is empty, numeric and
	# dateTime sorts put those cards after the others in their order (HyperZebra: probes VEC Sort Err *)
	var last_ones := how == "numeric" or how == "datetime"
	var keys: Array = []
	var keyed: Array = []
	var failed: Array = []
	for i in which:
		show_for_eval(i)
		_quiet += 1
		_quiet_failed = false
		var key = await talk_._eval(ctx, by)
		_quiet -= 1
		if _quiet_failed and last_ones:
			failed.append(i)
		else:
			keyed.append(i)
			keys.append("" if _quiet_failed else key)
		_quiet_failed = false
		if m.stopped:
			break
	show_for_eval(here)
	if m.stopped:
		return
	var sorted: Array = sort_values(m, keyed, keys, descending, how) + failed
	# the cards sorted take the places the sorted ones had
	var slots: Array = which.duplicate()
	var ids := d.card_ids.duplicate()
	var names := d.card_names.duplicate()
	var bgs := d.card_backgrounds.duplicate()
	var scenes := d.card_scenes.duplicate()
	for k in slots.size():
		var from: int = sorted[k]
		var to: int = slots[k]
		d.card_ids[to] = ids[from]
		d.card_names[to] = names[from]
		d.card_backgrounds[to] = bgs[from]
		d.card_scenes[to] = scenes[from]
	card_index = d.card_ids.find(here_id)


func mark_all(m: HZMessage, on: bool) -> void:
	if m.stopped:
		return
	if on:
		for id in stack.data.card_ids:
			marked[int(id)] = true
	else:
		marked.clear()


func push_card(m: HZMessage, card: Variant) -> void:
	if m.stopped or card == null:
		return
	var i := card_index_of(card)
	if i >= 0:
		_pushed.append(int(stack.data.card_ids[i]))


func pop_card(m: HZMessage) -> Variant:
	if m.stopped or _pushed.is_empty():
		return null
	var id: int = _pushed.pop_back()
	var i := stack.data.card_ids.find(id)
	return _card_ref(i) if i >= 0 else null


## choose tool: the tool (only browse runs scripts' clicks)
const TOOL_NAMES := ["browse", "button", "field", "select", "lasso", "pencil", "brush", "eraser", "line", "spray",
	"rectangle", "round rect", "bucket", "oval", "curve", "text", "regular polygon", "polygon"]


## The tool words name (brush tool, tool 3, reg poly, spray can), "" when they name none
func tool_name(words: String) -> String:
	var w := words.strip_edges().to_lower()
	if w.begins_with("the "):
		w = w.substr(4).strip_edges()
	if w.ends_with(" tool"):
		w = w.substr(0, w.length() - 5).strip_edges()
	elif w.begins_with("tool "):
		w = w.substr(5).strip_edges()
	w = {"fld": "field", "btn": "button", "rect": "rectangle", "poly": "polygon", "reg poly": "regular polygon",
		"regular poly": "regular polygon", "reg polygon": "regular polygon", "round rectangle": "round rect",
		"roundrect": "round rect", "spraycan": "spray", "spray can": "spray"}.get(w, w)
	if w.is_valid_int():
		var k := w.to_int()
		return TOOL_NAMES[k - 1] if k >= 1 and k <= TOOL_NAMES.size() else ""
	return w if w in TOOL_NAMES else ""


func choose_tool(m: HZMessage, words: String) -> void:
	if m.stopped:
		return
	var w := tool_name(words)
	if w == "":
		w = words.replace(" tool", "").replace("tool ", "").strip_edges()
	tool = w
	if w != "browse":
		# (another tool closes the open field: HyperCard J-2.3)
		close_open_field(true, true)


## click at a point: mouseDown and mouseUp to the part there (or the card), as a player's click
func click_at(m: HZMessage, at: Variant, mods: Array) -> void:
	if m.stopped:
		return
	var p := _numbers(at)
	if p.size() != 2:
		_error(m, _t("Expected a point here: ", "ここには点が要ります: ") + str_of(at))
		return
	_click = Vector2(p[0], p[1])
	var hit: Object = _part_at(_click)
	if hit == null and view3d != null and view3d.visible:
		# (the card's 3D under it: the node hit gets the click, as a player's)
		var h := _pick3d(_click)
		view3d.note_click(h)
		if not h.is_empty():
			# (a part put in the 3D space takes the click at the point of its rect the ray hits, as a player's click)
			hit = h.part if h.has("part") else h.node
			if h.get("loc") != null:
				_click = h.loc
	_note_click(hit)
	if hit is HZNode3D:
		await _click_message(hit, &"mouseDown")
		await _click_message(hit, &"mouseUp")
		return
	if hit == null:
		await close_open_field(true, true)
		await _click_message(this_card, &"mouseDown")
		await _click_message(this_card, &"mouseUp")
		return
	if hit is HZField and not hit.lock_text:
		# an unlocked field: the insertion point goes there and it opens (openField), no mouse messages (HyperZebra's
		# HeadlessPointer; HyperCard J-2.3)
		var spot: Array = hit.hit_click(_click - hit.position)
		var i: int = hit.text.length() if spot[0] < 0 else spot[0] + spot[1]
		if hit == _open_field:
			_sel = {"obj": _field_obj(hit), "from": i, "to": i}
			return
		await open_field_now(hit, false)
		_sel = {"obj": _field_obj(hit), "from": i, "to": i}
		if _open_field == hit:
			await _system(hit, &"openField")
		return
	if not (hit is HZField) and not (hit is HZButton and not hit.auto_hilite and hit.family == 0):
		await close_open_field(true, true)
	await _click_message(hit, &"mouseDown")
	if hit is HZButton:
		_click_hilite(hit)
	await _click_message(hit, &"mouseUp")


## A message of click at, unless a dialogue's window takes it: then the handler goes on when the dialogue waits again
func _click_message(to: Object, name: StringName) -> void:
	if dialogue.takes(to, name):
		if dialogue.now != null:
			await dialogue.at_rest(dialogue.now)
	else:
		await _system(to, name)


## What a click at leaves on a button (HyperZebra's TTalk.clickHilite, HyperCard J-2.3): a button of a family becomes the
## highlighted one whatever its autoHilite, an autoHilite check box or radio button toggles, others keep theirs
func _click_hilite(b: HZButton) -> void:
	if b.family != 0:
		_family(b)
	elif b.auto_hilite and b.style_name() in ["checkbox", "radio"]:
		b.hilite = not b.hilite


## A field node as scripts name it: a background field seen from this card is {part, card}
func _field_obj(n: HZField) -> Variant:
	if n.on_background() and not n.shared_text:
		return {"part": n, "card": stack.data.card_ids[card_index]}
	return n


## The clickLine, clickChunk and clickText a click in a field leaves, and a list field's line (HyperZebra's
## PlayerLoop.noteClick, TUtil.clickedTextRange and clickedLineRef: a click right of a line's end is its return, below the
## text the lines count on)
func _note_click(part: Object) -> void:
	_click_text = {"line": "", "chunk": "", "text": ""}
	if not (part is HZField):
		return
	var f: HZField = part
	var text := HZChunks.normalize_lines(f.text)
	var hit: Array = f.hit_click(_click - f.position)
	var ref := field_ref(_field_obj(f))
	var line := 1
	if hit[0] >= 0:
		line = text.substr(0, hit[0]).count("\n") + 1 + hit[2]
	else:
		var lh: int = maxi(1, f.line_height())
		line = maxi(1, int((_click.y - f.position.y - (5 if f.wide_margins else 1)) / lh) + 1)
	_click_text.line = "line %d of %s" % [line, ref]
	var r := _clicked_range(text, hit)
	if not r.is_empty():
		_click_text.chunk = "char %d to %d of %s" % [r[0] + 1, r[1], ref]
		if r.size() == 2:
			_click_text.text = text.substr(r[0], mini(r[1], text.length()) - r[0])
	if f.lock_text and f.get_meta(&"hz_autoselect", false) and f.dont_wrap and hit[0] >= 0:
		var lines := text.count("\n") + 1
		f.set_meta(&"hz_list_line", mini(lines, text.substr(0, hit[0]).count("\n") + 1))


## The characters a click names: [from, to] (a word), or [from, to, 1] for a space, a return or past a line's end (no
## clickText); empty off the text
func _clicked_range(text: String, hit: Array) -> Array:
	var pos: int = hit[0]
	if pos < 0 or pos >= text.length():
		return []
	if text[pos] == "\n":
		return [pos, pos + 1, 1]
	if hit[1] != 0 and (pos + 1 == text.length() or text[pos + 1] == "\n"):
		return [pos + 1, pos + 2, 1]
	if _click_space(text[pos]):
		return [pos, pos + 1, 1]
	var a := pos
	var b := pos + 1
	var jp: bool = stack.data.text_encoding == "japanese"
	var wide := text.unicode_at(pos) > 0xff
	while a > 0 and not _click_space(text[a - 1]) and not (jp and (text.unicode_at(a - 1) > 0xff) != wide):
		a -= 1
	while b < text.length() and not _click_space(text[b]) and not (jp and (text.unicode_at(b) > 0xff) != wide):
		b += 1
	return [a, b]


## A space that ends the clicked word (the ideographic space is not one: HyperCard J-2.3)
static func _click_space(c: String) -> bool:
	return c != "　" and c.strip_edges() == ""


# ---------------------------------------------------------------------------------------------- the open field
# The unlocked field with the insertion point (HyperZebra's TTalk.openField; HyperCard J-2.3 measured). A click into it or
# tabKey opens it with openField; select opens it without one. It closes with closeField when it was typed into since it
# opened (even back to the same text), else exitField: on a click on the card, a button or another unlocked field, tabKey,
# enterInField, select empty or a selection in another field, a tool other than Browse, hiding it, and going to a card
# (this one too) before closeCard. A script's put into it closes it without a message; a click on a locked field, setting
# its lockText and send closeField leave it open.

var _open_field: HZField = null
var _open_edited := false
## What the last click in a field gave: {line, chunk, text} (the clickLine, clickChunk, clickText)
var _click_text := {"line": "", "chunk": "", "text": ""}


## The field gets the insertion point: the one open before closes, then this one opens, with openField when message
func open_field_now(n: Object, message: bool) -> void:
	if not (n is HZField) or n.lock_text or n == _open_field:
		return
	await close_open_field(true, false)
	_open_field = n
	_open_edited = false
	if message:
		await _system(n, &"openField")


## The open field closes: closeField or exitField when message (none while lockMessages, nor for a field of a card that
## was left); deselect takes its insertion point away (not when another field takes it)
func close_open_field(message: bool, deselect: bool) -> void:
	var f := _open_field
	if f == null:
		return
	var edited := _open_edited
	_open_field = null
	_open_edited = false
	if deselect and not _sel.is_empty() and node_of(_sel.obj) == f:
		_sel = {}
	if message and not bool(props.lockmessages) and is_instance_valid(f) and _shown_here(f):
		await _system(f, &"closeField" if edited else &"exitField")


## A script's put into the open field: it closes without a message (the selectedField is empty after it)
func _put_into_field(n: Variant) -> void:
	if n == null or not (n is HZField) or n != _open_field:
		return
	_open_field = null
	_open_edited = false
	if not _sel.is_empty() and node_of(_sel.obj) == n:
		_sel = {}


## Is a part on the card shown (its own or its background's)
func _shown_here(n: Node) -> bool:
	var holder := n.get_parent()
	return holder == this_card or holder == background_of()


## tabKey: the next unlocked field shown (background fields first, then the card's) gets all its text selected and opens
func tab_to_next_field() -> void:
	var order: Array = []
	for holder in [background_of(), this_card]:
		if holder == null:
			continue
		for k in holder.get_children():
			if k is HZField and not k.lock_text and k.visible:
				order.append(k)
	if order.is_empty():
		return
	var from: Variant = _open_field if _open_field != null else (node_of(_sel.obj) if not _sel.is_empty() else null)
	var next: HZField = order[(order.find(from) + 1) % order.size()]
	await close_open_field(true, false)
	_sel = {"obj": _field_obj(next), "from": 0, "to": next.text.length()}
	_open_field = next
	_open_edited = false
	await _system(next, &"openField")


## The top part (shown, a button or field) at a point of the card, or null
func _part_at(at: Vector2) -> Object:
	var layers: Array = [this_card, background_of()]
	for holder in layers:
		if holder == null:
			continue
		var kids: Array = holder.get_children()
		kids.reverse()
		for k in kids:
			# (a part put in the 3D space is a board there: its old rect is not it, the ray to its board finds it)
			if (k is HZButton or k is HZField) and k.visible and Rect2(k.position, k.size).has_point(at) and HZPlace3D.of(k) == null:
				return k
	return null


func drag(m: HZMessage, from: Variant, to: Variant) -> void:
	if m.stopped:
		return
	var a := _numbers(from)
	if a.size() == 2:
		_click = Vector2(a[0], a[1])


## type: the text into the selection (keyDown for each character)
func type_text(m: HZMessage, text: Variant, mods: Array) -> void:
	if m.stopped:
		return
	for ch in str_of(text):
		# (keyDown goes to the field with the insertion point, else the card)
		var to: Object = node_of(_sel.obj) if not _sel.is_empty() and node_of(_sel.obj) is HZField else this_card
		if to == this_card and dialogue.typed(ch):
			continue
		var r = await _dispatch(HZMessage.new(&"keyDown", [ch], to, to), _path(to), "on_keydown")
		if m.stopped:
			return
		if is_same(r, _UNHANDLED) or is_same(r, PASS):
			if not _sel.is_empty():
				if ch == char(8):
					# backspace: the selection, else the character before the insertion point
					if _sel.from == _sel.to and _sel.from > 0:
						_sel.from -= 1
					put_selection(m, "", "into")
				else:
					put_selection(m, ch, "into")
				if _open_field != null and node_of(_sel.obj) == _open_field:
					_open_edited = true
