@tool
extends RefCounted
## What the HyperZebra dock does (GODOT-INTEROP-SPEC-ja.md §11.3), apart from the editor so that a script run without it can
## call it too: the stack's cards and backgrounds (stack/stack.tres), a card added (its scene, an HZCard with the background's
## scene as its Background, and the stack's lists), and a script's .hts made into its .hz.gd by HyperZebra's command line
## (hz godot compile --write). HyperZebra takes the cards added and the .hts changed back with the project.

const STACK_DATA := "res://stack/stack.tres"
const CARD_SCRIPT := "res://addons/hyperzebra/runtime/hz_card.gd"


## A text in the editor's language (English, or Japanese when the editor is in Japanese)
static func t(en: String, ja: String) -> String:
	return ja if TranslationServer.get_tool_locale().begins_with("ja") else en


## The stack's data as the file has it now, or null when the project has none (not exported by HyperZebra)
static func stack_data() -> Resource:
	if not ResourceLoader.exists(STACK_DATA):
		return null
	return ResourceLoader.load(STACK_DATA, "", ResourceLoader.CACHE_MODE_REPLACE)


## The cards in their order: [{id, name, scene, background}]
static func cards(data: Resource) -> Array[Dictionary]:
	var out: Array[Dictionary] = []
	if data == null:
		return out
	var ids: PackedInt32Array = data.get("card_ids")
	var names: PackedStringArray = data.get("card_names")
	var scenes: PackedStringArray = data.get("card_scenes")
	var bgs: PackedInt32Array = data.get("card_backgrounds")
	for i in ids.size():
		out.append({
			"id": ids[i],
			"name": names[i] if i < names.size() else "",
			"scene": scenes[i] if i < scenes.size() else "",
			"background": bgs[i] if i < bgs.size() else 0,
		})
	return out


## The backgrounds: [{id, name, scene}]
static func backgrounds(data: Resource) -> Array[Dictionary]:
	var out: Array[Dictionary] = []
	if data == null:
		return out
	var ids: PackedInt32Array = data.get("background_ids")
	var names: PackedStringArray = data.get("background_names")
	for i in ids.size():
		out.append({
			"id": ids[i],
			"name": names[i] if i < names.size() else "",
			"scene": "res://stack/backgrounds/%d/background.tscn" % ids[i],
		})
	return out


## A card's or background's name as the dock shows it
static func label(title: String, kind: String, id: int) -> String:
	return ("%s %d" % [kind, id]) if title.is_empty() else ("%s (%d)" % [title, id])


## An id no card or background has (nor a folder of one): one more than the largest
static func new_id(data: Resource) -> int:
	var top := 0
	var card_ids: PackedInt32Array = data.get("card_ids")
	var background_ids: PackedInt32Array = data.get("background_ids")
	for i in card_ids:
		top = maxi(top, i)
	for i in background_ids:
		top = maxi(top, i)
	var id := top + 1
	while DirAccess.dir_exists_absolute("res://stack/cards/%d" % id) or DirAccess.dir_exists_absolute("res://stack/backgrounds/%d" % id):
		id += 1
	return id


## A card added after the card at index after (-1: at the end) with the background bg: its scene written
## (stack/cards/<id>/card.tscn) and the stack's lists saved. Returns {id, scene, index} or {error}
static func add_card(card_name: String, bg: int, after: int = -1) -> Dictionary:
	var data := stack_data()
	if data == null:
		return {"error": t("This project has no stack (stack/stack.tres): HyperZebra did not export it", "このプロジェクトにはスタック(stack/stack.tres)がありません: HyperZebra で書き出したものではありません")}
	var bg_scene := "res://stack/backgrounds/%d/background.tscn" % bg
	if not ResourceLoader.exists(bg_scene):
		return {"error": t("There is no background %d (%s)", "背景 %d がありません(%s)") % [bg, bg_scene]}
	var id := new_id(data)
	var scene_path := "res://stack/cards/%d/card.tscn" % id
	var card := (load(CARD_SCRIPT) as GDScript).new() as Control
	var node_name := card_name.validate_node_name()
	card.name = node_name if not node_name.is_empty() else "Card %d" % id
	card.set("hz_id", id)
	card.set("hz_name", card_name)
	card.size = Vector2(data.get("card_size") as Vector2i)
	var back := (load(bg_scene) as PackedScene).instantiate(PackedScene.GEN_EDIT_STATE_INSTANCE)
	back.name = "Background"
	card.add_child(back)
	back.owner = card
	var packed := PackedScene.new()
	var err := packed.pack(card)
	card.free()
	if err == OK:
		err = DirAccess.make_dir_recursive_absolute(scene_path.get_base_dir())
	if err == OK:
		err = save(packed, scene_path)
	if err != OK:
		return {"error": t("The card's scene was not written: %s", "カードのシーンを書けませんでした: %s") % error_string(err)}
	var ids: PackedInt32Array = data.get("card_ids")
	var names: PackedStringArray = data.get("card_names")
	var scenes: PackedStringArray = data.get("card_scenes")
	var bgs: PackedInt32Array = data.get("card_backgrounds")
	var at := ids.size() if after < 0 or after >= ids.size() else after + 1
	ids.insert(at, id)
	names.insert(at, card_name)
	scenes.insert(at, scene_path)
	bgs.insert(at, bg)
	data.set("card_ids", ids)
	data.set("card_names", names)
	data.set("card_scenes", scenes)
	data.set("card_backgrounds", bgs)
	err = save(data, STACK_DATA)
	if err != OK:
		return {"error": t("The stack's list of cards was not saved: %s", "スタックのカードの一覧を保存できませんでした: %s") % error_string(err)}
	return {"id": id, "scene": scene_path, "index": at}


## A resource saved with the uid its file had (a new file a new one): Godot run without its editor saves none, and the
## scenes that name the file by its uid would warn
static func save(res: Resource, path: String) -> Error:
	var uid := ResourceLoader.get_resource_uid(path) if FileAccess.file_exists(path) else ResourceUID.INVALID_ID
	var err := ResourceSaver.save(res, path)
	if err != OK:
		return err
	var head := FileAccess.open(path, FileAccess.READ)
	if head != null and head.get_line().contains(" uid=\""):
		return OK
	if uid == ResourceUID.INVALID_ID:
		uid = ResourceUID.create_id()
	err = ResourceSaver.set_uid(path, uid)
	if err == OK and not ResourceUID.has_id(uid):
		ResourceUID.add_id(uid, path)
	return err


## HyperZebra's command line as a program and the arguments before its own ([program, …]), empty when it is not found:
## setting (the editor's HyperZebra > Hz Command), HZ_COMMAND, hz on the PATH (a login shell's: an editor opened from the
## Finder has a short one), then HyperZebra.app's own Java and jar (macOS)
static func hz_command(setting: String) -> PackedStringArray:
	if not setting.is_empty():
		return PackedStringArray([setting]) if FileAccess.file_exists(setting) else PackedStringArray()
	var env := OS.get_environment("HZ_COMMAND")
	if not env.is_empty() and FileAccess.file_exists(env):
		return PackedStringArray([env])
	var out: Array = []
	if OS.get_name() == "Windows":
		if OS.execute("where", ["hz.cmd"], out) == 0 and not out.is_empty():
			var found: String = String(out[0]).strip_edges().get_slice("\n", 0).strip_edges()
			if not found.is_empty():
				return PackedStringArray([found])
	else:
		if OS.execute("/bin/sh", ["-lc", "command -v hz"], out) == 0 and not out.is_empty():
			var found: String = String(out[0]).strip_edges().get_slice("\n", 0).strip_edges()
			if found.begins_with("/"):
				return PackedStringArray([found])
		for app in ["/Applications/HyperZebra.app", OS.get_environment("HOME").path_join("Applications/HyperZebra.app")]:
			var jar: String = app.path_join("Contents/app/HyperZebra.jar")
			var java: String = app.path_join("Contents/runtime/Contents/Home/bin/java")
			if FileAccess.file_exists(jar) and FileAccess.file_exists(java):
				return PackedStringArray([java, "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true", "-cp", jar, "HzCli"])
	return PackedStringArray()


## A script's .hts (res://…) made into its .hz.gd with the command (hz_command): {ok, gd, text}. Without a command it is
## not made here: the text says it is made when the project goes back to HyperZebra
static func compile(hts: String, command: PackedStringArray) -> Dictionary:
	var gd := hts.get_basename() + ".hz.gd"
	if command.is_empty():
		return {"ok": false, "gd": gd, "text": t(
			"%s: not converted here (HyperZebra's command line hz was not found; Editor Settings > HyperZebra > Hz Command names it). It is converted when the project goes back to HyperZebra.",
			"%s: ここでは変換しません(HyperZebra のコマンドライン hz が見つかりません。エディタ設定の HyperZebra > Hz Command で指定できます)。HyperZebra に戻すときに変換されます。") % hts.get_file()}
	var args := command.slice(1)
	args.append_array(PackedStringArray(["godot", "compile", ProjectSettings.globalize_path(hts), "--write"]))
	var out: Array = []
	var code := OS.execute(command[0], args, out, true)
	# (Java's own "Picked up JDK_JAVA_OPTIONS: …" notes on the error stream are not hz's)
	var lines := PackedStringArray()
	for l in (String(out[0]) if not out.is_empty() else "").split("\n"):
		if not (l.begins_with("NOTE: Picked up ") or l.begins_with("Picked up ")):
			lines.append(l)
	var text := "\n".join(lines).strip_edges()
	if code != 0:
		return {"ok": false, "gd": gd, "text": t("%s: hz did not convert it (exit %d)", "%s: hz で変換できませんでした(終了コード %d)") % [hts.get_file(), code] + ("\n" + text if not text.is_empty() else "")}
	return {"ok": true, "gd": gd, "text": text}
