class_name HZMenus
extends RefCounted
## The menus as scripts see them (HyperZebra's TTalk.scriptMenus): menu 1 is the Apple menu, then HyperZebra's standard
## menus (in a Japanese run with HyperCard J's half-width titles: ﾌｧｲﾙ 編集 ｺﾞｰ ﾂｰﾙ ｵﾌﾞｼﾞｪｸﾄ), then the stand-ins for
## HyperCard's Font and Style, and the menus a script made (create menu). Godot shows none of them: the scripts read and
## change them (put into menu, the menuMsg of menuItem 2, delete menu, reset menuBar), and doMenu sends their messages.
##
## A menu is a Dictionary {name, aliases (other names it answers to), items, script (made by create menu)}; an item
## {name, aliases, msg, key (commandChar), on (enabled), checked, style, mark}.

## HyperCard J's titles of HyperZebra's own menus (TTalk.HC_J_MENU_TITLES)
const HC_J_TITLES := {"ファイル": "ﾌｧｲﾙ", "ゴー": "ｺﾞｰ", "ツール": "ﾂｰﾙ", "オブジェクト": "ｵﾌﾞｼﾞｪｸﾄ", "フォント": "ﾌｫﾝﾄ",
	"スタイル": "ｽﾀｲﾙ", "ペイント": "ﾍﾟｲﾝﾄ", "オプション": "ｵﾌﾟｼｮﾝ", "パターン": "ﾊﾟﾀｰﾝ"}
const STYLE_ITEMS := ["Plain", "Bold", "Italic", "Underline", "Outline", "Shadow", "Condense", "Extend", "Group", "-", "9",
	"10", "12", "14", "18", "24", "-", "Other…"]
const FONT_ITEMS := ["Chicago", "Courier", "Geneva", "Helvetica", "Monaco", "New York", "Osaka", "Symbol", "Times"]

var menus: Array = []
var japanese := false
var _standard: Array = []


func _init(menus_json: String, ja: bool) -> void:
	japanese = ja
	var parsed = JSON.parse_string(menus_json)
	_standard = parsed if parsed is Array else []
	reset()


## reset menuBar: the standard menus again
func reset() -> void:
	menus.clear()
	menus.append(_menu("Apple", [""], [_item("About HyperCard…", [], "", true)]))
	for sm in _standard:
		var en: String = sm.get("en", "")
		var ja: String = sm.get("ja", en)
		var title: String = HC_J_TITLES.get(ja, ja) if japanese else ("Tools" if en == "Tool" else en)
		var items: Array = []
		for it in sm.get("items", []):
			if it.get("sep", false):
				items.append(_item("-", [], "", true))
				continue
			var ien: String = it.get("en", "")
			var ija: String = it.get("ja", ien)
			var item := _item(ija if japanese else ien, [ien, ija], it.get("key", ""), it.get("on", true))
			item.checked = it.get("checked", false)
			items.append(item)
		menus.append(_menu(title, [en, ja, HC_J_TITLES.get(ja, ja), "Tools" if en == "Tool" else en], items))
	var font: Array = []
	for f in FONT_ITEMS:
		font.append(_item(f, [], "", true))
	var style: Array = []
	for st in STYLE_ITEMS:
		style.append(_item(st, [], "", true))
	menus.append(_menu("ﾌｫﾝﾄ" if japanese else "Font", ["Font", "フォント", "ﾌｫﾝﾄ"], font))
	menus.append(_menu("ｽﾀｲﾙ" if japanese else "Style", ["Style", "スタイル", "ｽﾀｲﾙ"], style))


func _menu(name: String, aliases: Array, items: Array) -> Dictionary:
	return {"name": name, "aliases": aliases, "items": items, "script": false, "on": true}


static func _item(name: String, aliases: Array, key: String, on: bool) -> Dictionary:
	return {"name": name, "aliases": aliases, "msg": "", "key": key, "on": on, "checked": false, "style": "plain", "mark": ""}


static func _same(a: String, b: String) -> bool:
	return a.strip_edges().to_lower().replace("...", "…") == b.strip_edges().to_lower().replace("...", "…")


static func _answers_to(thing: Dictionary, key: String) -> bool:
	if _same(thing.name, key):
		return true
	for a in thing.get("aliases", []):
		if a != "" and _same(a, key):
			return true
	return false


## The menu a key names: a number (1 = Apple), an ordinal (last…), or a name; null when there is none
func menu(key: Variant) -> Variant:
	var k := str(key).strip_edges()
	if k.is_valid_int():
		var i := k.to_int()
		return menus[i - 1] if i >= 1 and i <= menus.size() else null
	match k.to_lower():
		"last":
			return menus.back() if not menus.is_empty() else null
		"middle":
			return menus[menus.size() / 2] if not menus.is_empty() else null
	for m in menus:
		if _answers_to(m, k):
			return m
	return null


## The item of a menu a key names: a number, an ordinal, or a name (also its English or Japanese text)
static func item(m: Dictionary, key: Variant) -> Variant:
	var items: Array = m.items
	var k := str(key).strip_edges()
	if k.is_valid_int():
		var i := k.to_int()
		return items[i - 1] if i >= 1 and i <= items.size() else null
	match k.to_lower():
		"last":
			return items.back() if not items.is_empty() else null
		"middle":
			return items[items.size() / 2] if not items.is_empty() else null
	for it in items:
		if _answers_to(it, k):
			return it
	return null


## The item doMenu names, in the menu named or in every menu (the Apple menu last), or null
func find_item(name: String, in_menu: String = "") -> Variant:
	var list: Array = []
	if in_menu.strip_edges() != "":
		var m: Variant = menu(in_menu)
		if m != null:
			list.append(m)
	else:
		list = menus.slice(1)
		if not menus.is_empty():
			list.append(menus[0])
	for m in list:
		for it in m.items:
			if _answers_to(it, name):
				return it
	return null


func names() -> Array:
	return menus.map(func(m: Dictionary) -> String: return m.name)


## create menu: a new menu at the end (an error when one of that name is there)
func create(name: String) -> bool:
	if menu(name) != null:
		return false
	var m := _menu(name, [], [])
	m.script = true
	menus.append(m)
	return true


func delete_menu(m: Dictionary) -> void:
	menus.erase(m)


## The text of a menu as a container: its items, each line ending with return
static func text_of(m: Dictionary) -> String:
	var out := ""
	for it in m.items:
		out += str(it.name) + "\n"
	return out


## put … into/after/before a menu, with the items' messages (a list cut by commas, or lines)
static func put_items(m: Dictionary, text: String, prep: String, msgs: Variant, delim: String = ",") -> void:
	var names := _list(text, delim)
	var messages := _messages(names, msgs, delim)
	var made: Array = []
	for i in names.size():
		var it := _item(names[i], [], "", true)
		if i < messages.size():
			it.msg = messages[i]
		made.append(it)
	match prep:
		"into":
			m.items = made
		"after":
			m.items.append_array(made)
		"before":
			var keep: Array = m.items.duplicate()
			m.items = made
			m.items.append_array(keep)


## put … into/after/before a menuItem
static func put_item(m: Dictionary, at: Dictionary, text: String, prep: String, msgs: Variant, delim: String = ",") -> void:
	var names := _list(text, delim)
	var messages := _messages(names, msgs, delim)
	var made: Array = []
	for i in names.size():
		var it := _item(names[i], [], "", true)
		if i < messages.size():
			it.msg = messages[i]
		made.append(it)
	var i: int = m.items.find(at)
	if i < 0:
		return
	match prep:
		"into":
			if made.size() == 1:
				at.name = made[0].name
				at.aliases = []
				if msgs != null:
					at.msg = made[0].msg
			else:
				m.items.remove_at(i)
				for k in made.size():
					m.items.insert(i + k, made[k])
		"after":
			for k in made.size():
				m.items.insert(i + 1 + k, made[k])
		"before":
			for k in made.size():
				m.items.insert(i + k, made[k])


## A list of item names or messages: lines, else items cut by commas (an empty text: none)
## The items of a menu list (HyperZebra's TTalk.menuList): return-separated when it has returns (a trailing return makes
## no empty item), else split at the itemDelimiter, a trailing one ending the last item ("a,b,c," is three)
static func _list(text: String, delim: String = ",") -> Array:
	if text == "":
		return []
	if not (text.contains("\n") or text.contains("\r")):
		var d := delim if delim != "" else ","
		var v := text.substr(0, text.length() - d.length()) if text.ends_with(d) else text
		return Array(v.split(d))
	var t := text.replace("\r\n", "\n").replace("\r", "\n")
	if t.ends_with("\n"):
		t = t.substr(0, t.length() - 1)
	return Array(t.split("\n"))


## The messages of the items put into a menu: one item takes the whole text ("go next,go prev"), none are all empty; each
## without the blanks round it, the word empty as nothing (HyperZebra's setMenuItems)
static func _messages(names: Array, msgs: Variant, delim: String) -> Array:
	if msgs == null:
		return []
	var whole := str(msgs)
	var out := _list(whole, delim)
	if names.size() == 1 and out.size() > 1:
		out = [whole]
	if out.is_empty():
		for i in names.size():
			out.append("")
	for i in out.size():
		var t := str(out[i]).strip_edges()
		out[i] = "" if t.to_lower() == "empty" else t
	return out
