@tool
extends EditorPlugin
## The HyperZebra runtime as an editor plugin (GODOT-INTEROP-SPEC-ja.md §11.3). The game does not need it turned on: the
## runtime is the HZ autoload and the classes in runtime/. In the editor it adds the HyperZebra dock (the stack's cards:
## open one, add one with a background) and lets the scripts' .hts files open in the script editor as text; when one is
## saved, its .hz.gd is made again by HyperZebra's command line (hz godot compile --write), or the dock says it is made
## when the project goes back to HyperZebra. What the dock does is in editor/hz_stack_tools.gd.

const Tools := preload("res://addons/hyperzebra/editor/hz_stack_tools.gd")
## The editor setting naming HyperZebra's command line (hz, hz.cmd), when it is not found by itself
const SETTING := "hyperzebra/hz_command"
const TEXT_FILES := "docks/filesystem/textfile_extensions"
## EditorDock.DOCK_SLOT_RIGHT_UL (the old API's DOCK_SLOT_RIGHT_UL has the same number)
const SLOT := 4

var _dock: Control
var _holder: Control
var _cards: ItemList
var _backgrounds: OptionButton
var _name: LineEdit
var _status: Label
var _timer: Timer
## .hts file → the modified time it had when last seen or made
var _times := {}
## hts is one of the editor's text files (its setting is there once the editor has made its docks)
var _hts_is_text := false


func _enter_tree() -> void:
	var settings := EditorInterface.get_editor_settings()
	if not settings.has_setting(SETTING):
		settings.set_setting(SETTING, "")
	settings.set_initial_value(SETTING, "", false)
	settings.add_property_info({"name": SETTING, "type": TYPE_STRING, "hint": PROPERTY_HINT_GLOBAL_FILE})
	_text_files()
	_dock = _make_dock()
	if ClassDB.class_exists(&"EditorDock"):
		# (Godot 4.6 on: the dock as an EditorDock)
		_holder = ClassDB.instantiate(&"EditorDock") as Control
		_holder.set(&"title", "HyperZebra")
		_holder.set(&"default_slot", SLOT)
		_holder.add_child(_dock)
		call(&"add_dock", _holder)
	else:
		add_control_to_dock(DOCK_SLOT_RIGHT_UL, _dock)
	resource_saved.connect(_saved)
	EditorInterface.get_resource_filesystem().filesystem_changed.connect(_refresh)
	_timer = Timer.new()
	_timer.wait_time = 1.0
	_timer.timeout.connect(_check_scripts)
	add_child(_timer)
	_timer.start()
	_refresh()


func _exit_tree() -> void:
	if _timer != null:
		_timer.queue_free()
	if EditorInterface.get_resource_filesystem().filesystem_changed.is_connected(_refresh):
		EditorInterface.get_resource_filesystem().filesystem_changed.disconnect(_refresh)
	if resource_saved.is_connected(_saved):
		resource_saved.disconnect(_saved)
	if _holder != null:
		call(&"remove_dock", _holder)
		_holder.queue_free()
	elif _dock != null:
		remove_control_from_docks(_dock)
		_dock.queue_free()


func _make_dock() -> Control:
	var box := VBoxContainer.new()
	box.name = "HyperZebra"
	var head := Label.new()
	head.text = Tools.t("Cards (double-click opens one)", "カード(ダブルクリックで開く)")
	box.add_child(head)
	_cards = ItemList.new()
	_cards.size_flags_vertical = Control.SIZE_EXPAND_FILL
	_cards.custom_minimum_size = Vector2(0, 160)
	_cards.item_activated.connect(_open_card)
	box.add_child(_cards)
	var row := HBoxContainer.new()
	_name = LineEdit.new()
	_name.placeholder_text = Tools.t("New card's name", "新しいカードの名前")
	_name.size_flags_horizontal = Control.SIZE_EXPAND_FILL
	row.add_child(_name)
	_backgrounds = OptionButton.new()
	_backgrounds.tooltip_text = Tools.t("The new card's background", "新しいカードの背景")
	row.add_child(_backgrounds)
	box.add_child(row)
	var add := Button.new()
	add.text = Tools.t("Add Card", "カードを足す")
	add.tooltip_text = Tools.t("After the card selected (else at the end)", "選んだカードの後に(無ければ最後に)")
	add.pressed.connect(_add_card)
	box.add_child(add)
	_status = Label.new()
	_status.autowrap_mode = TextServer.AUTOWRAP_WORD_SMART
	_status.custom_minimum_size = Vector2(120, 0)
	box.add_child(_status)
	return box


## The cards and backgrounds as stack.tres has them now, and the .hts files to watch
func _refresh() -> void:
	if _cards == null:
		return
	var data := Tools.stack_data()
	var selected := _cards.get_selected_items()
	_cards.clear()
	for c in Tools.cards(data):
		var i := _cards.add_item(Tools.label(c.name, Tools.t("Card", "カード"), c.id))
		_cards.set_item_metadata(i, c.scene)
	if not selected.is_empty() and selected[0] < _cards.item_count:
		_cards.select(selected[0])
	var bg := _backgrounds.get_selected_id()
	_backgrounds.clear()
	for b in Tools.backgrounds(data):
		_backgrounds.add_item(Tools.label(b.name, Tools.t("Background", "背景"), b.id), b.id)
	if bg >= 0 and _backgrounds.get_item_index(bg) >= 0:
		_backgrounds.select(_backgrounds.get_item_index(bg))
	if data == null:
		_status.text = Tools.t("This project has no stack: HyperZebra did not export it.", "このプロジェクトにはスタックがありません(HyperZebra で書き出したものではありません)。")
	for f in _scripts("res://stack"):
		if not _times.has(f):
			_times[f] = FileAccess.get_modified_time(f)


func _scripts(dir: String) -> PackedStringArray:
	var out := PackedStringArray()
	if not DirAccess.dir_exists_absolute(dir):
		return out
	for f in DirAccess.get_files_at(dir):
		if f.ends_with(".hts"):
			out.append(dir.path_join(f))
	for d in DirAccess.get_directories_at(dir):
		out.append_array(_scripts(dir.path_join(d)))
	return out


func _open_card(index: int) -> void:
	var scene: String = _cards.get_item_metadata(index)
	if not scene.is_empty():
		EditorInterface.open_scene_from_path(scene)


func _add_card() -> void:
	if _backgrounds.item_count == 0:
		_status.text = Tools.t("The stack has no background.", "スタックに背景がありません。")
		return
	var selected := _cards.get_selected_items()
	var r := Tools.add_card(_name.text.strip_edges(), _backgrounds.get_selected_id(), selected[0] if not selected.is_empty() else -1)
	if r.has("error"):
		_status.text = r.error
		return
	_name.text = ""
	_status.text = Tools.t("Card %d added: HyperZebra takes it when the project goes back.", "カード %d を足しました。プロジェクトを HyperZebra に戻すと入ります。") % r.id
	EditorInterface.get_resource_filesystem().scan()
	_refresh()
	_cards.select(r.index)
	EditorInterface.open_scene_from_path(r.scene)


## A .hts saved in the script editor
func _saved(resource: Resource) -> void:
	if resource != null and resource.resource_path.ends_with(".hts"):
		_make(resource.resource_path)


## A .hts opens in the script editor as text: hts added to the editor's text files, once the setting is there
func _text_files() -> void:
	var settings := EditorInterface.get_editor_settings()
	if _hts_is_text or not settings.has_setting(TEXT_FILES):
		return
	var kinds := String(settings.get_setting(TEXT_FILES))
	if not "hts" in kinds.split(",", false):
		settings.set_setting(TEXT_FILES, "hts" if kinds.is_empty() else kinds + ",hts")
	_hts_is_text = true


## A .hts changed on disk (saved here or by another editor)
func _check_scripts() -> void:
	_text_files()
	for f in _times.keys():
		var now := FileAccess.get_modified_time(f)
		if now != _times[f]:
			_make(f)


func _make(hts: String) -> void:
	_times[hts] = FileAccess.get_modified_time(hts)
	var setting: String = EditorInterface.get_editor_settings().get_setting(SETTING)
	var r := Tools.compile(hts, Tools.hz_command(setting))
	_status.text = r.text
	print("HyperZebra: ", r.text)
	if r.ok:
		# (a scan sees the .hz.gd newer on disk: the editor reloads it where it is used)
		EditorInterface.get_resource_filesystem().scan()
