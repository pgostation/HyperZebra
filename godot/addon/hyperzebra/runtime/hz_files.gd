class_name HZFiles
extends RefCounted
## open file / read from file / write to file / close file, URL "file:…" and "binfile:…", and get URL over HTTP(S)
## (HyperZebra's TTalk, OpenFile and ScriptWeb) for an exported stack. A name with no folder is in the stack's folder: what
## the game writes goes to user://hz/<stack>/files/ (res:// cannot be written), what came with the stack is read from
## res://stack/files/ until the game writes over it. An absolute path is the computer's own (desktop). A new text file is
## written in the stack's encoding, a file read is UTF-8 when it is that (a character past ASCII or a byte-order mark), else
## the stack's encoding, as HyperZebra's OpenFile (TTalk.fileEncoding): Mac Roman from the table here, Mac Japanese from
## HZMacJapanese, the others from the system's converter (UTF-8 written, Mac Roman read where it has none). Lines
## end with return (\n) for the script, with the file's own line end (CR for a new file, as HyperCard's) on the disk.
## Binary data (binfile:, open file … for binary) is one character a byte as HyperZebra's TalkBinary (13 is return, 10
## linefeed) but a Godot text cannot hold NUL: byte 0 is U+E000.
## Errors: false/null, the error in err as [English, Japanese]; HyperCard's results ("Can't open that file.") are texts.

const MAX_BYTES := 16 * 1024 * 1024
const NUL := 0xE000
const MAC_ROMAN := "\u00C4\u00C5\u00C7\u00C9\u00D1\u00D6\u00DC\u00E1\u00E0\u00E2\u00E4\u00E3\u00E5\u00E7\u00E9\u00E8\u00EA\u00EB\u00ED\u00EC\u00EE\u00EF\u00F1\u00F3\u00F2\u00F4\u00F6\u00F5\u00FA\u00F9\u00FB\u00FC\u2020\u00B0\u00A2\u00A3\u00A7\u2022\u00B6\u00DF\u00AE\u00A9\u2122\u00B4\u00A8\u2260\u00C6\u00D8\u221E\u00B1\u2264\u2265\u00A5\u00B5\u2202\u2211\u220F\u03C0\u222B\u00AA\u00BA\u03A9\u00E6\u00F8\u00BF\u00A1\u00AC\u221A\u0192\u2248\u2206\u00AB\u00BB\u2026\u00A0\u00C0\u00C3\u00D5\u0152\u0153\u2013\u2014\u201C\u201D\u2018\u2019\u00F7\u25CA\u00FF\u0178\u2044\u20AC\u2039\u203A\uFB01\uFB02\u2021\u00B7\u201A\u201E\u2030\u00C2\u00CA\u00C1\u00CB\u00C8\u00CD\u00CE\u00CF\u00CC\u00D3\u00D4\uF8FF\u00D2\u00DA\u00DB\u00D9\u0131\u02C6\u02DC\u00AF\u02D8\u02D9\u02DA\u00B8\u02DD\u02DB\u02C7"

## The stack's text encoding (HZStackData.text_encoding): japanese, roman, simplified_chinese, …
static var encoding := "japanese"
static var _systems := {}

## The system's names (iconv, Windows) of HyperZebra's other encodings (StackTextEncoding)
const _SYSTEM_NAMES := {"simplified_chinese": ["GBK", "gb2312"], "traditional_chinese": ["BIG5", "big5"],
	"korean": ["EUC-KR", "euc-kr"], "central_europe": ["MACCENTRALEUROPE", "x-mac-ce"], "croatian": ["MACCROATIAN", "x-mac-croatian"],
	"cyrillic": ["MACCYRILLIC", "x-mac-cyrillic"], "greek": ["MACGREEK", "x-mac-greek"], "hebrew": ["MACHEBREW", "x-mac-hebrew"],
	"icelandic": ["MACICELAND", "x-mac-icelandic"], "romanian": ["MACROMANIA", "x-mac-romanian"], "thai": ["MACTHAI", "x-mac-thai"],
	"turkish": ["MACTURKISH", "x-mac-turkish"], "ukrainian": ["MACUKRAINE", "x-mac-ukrainian"], "arabic": ["MACARABIC", "x-mac-arabic"]}

var hz: Node
var err: Array = []
var _open: Array = []


class _File:
	extends RefCounted
	var given := ""
	var path := ""
	var data := PackedByteArray()
	var read_pos := 0
	var write_pos := 0
	var write_end := 0
	var wrote := false
	var utf8 := false
	var newline := "\r"
	var binary := false
	var read_only := false
	var deferred := false
	var keep_tail := false


func _init(runtime: Node) -> void:
	hz = runtime


func _fail(en: String, ja: String) -> Variant:
	err = [en, ja]
	return null


# ============================================================================================== where a file is

## The stack's folder in user:// (what the game wrote)
func user_folder() -> String:
	var n: String = hz.stack.data.stack_name if hz.stack != null and hz.stack.data != null else "stack"
	for c in ["/", "\\", ":", "*", "?", "\"", "<", ">", "|"]:
		n = n.replace(c, "_")
	return "user://hz/" + (n if n != "" else "stack") + "/"


## The name as a path relative to the stack's folder (":fix:plain.txt" and "fix:plain.txt" are fix/plain.txt), or an
## absolute path as it is
static func relative(name: String) -> String:
	var n := name.strip_edges()
	if n.begins_with("/") or (n.length() > 2 and n[1] == ":" and (n[2] == "/" or n[2] == "\\")):
		return n
	if n.contains(":"):
		n = n.trim_prefix(":").replace(":", "/")
	return n


static func _absolute(rel: String) -> bool:
	return rel.begins_with("/") or (rel.length() > 2 and rel[1] == ":")


## Where the file is written (and read once written)
func write_path(name: String) -> String:
	var rel := relative(name)
	return rel if _absolute(rel) else user_folder() + "files/" + rel


## Where the file is read: the game's copy, else the stack's own
func read_path(name: String) -> String:
	var rel := relative(name)
	if _absolute(rel):
		return rel
	var w := user_folder() + "files/" + rel
	if FileAccess.file_exists(w) or DirAccess.dir_exists_absolute(w):
		return w
	return "res://stack/files/" + rel


func file_exists(name: String) -> bool:
	return name.strip_edges() != "" and FileAccess.file_exists(read_path(name))


func folder_exists(name: String) -> bool:
	return name.strip_edges() != "" and DirAccess.dir_exists_absolute(read_path(name))


## create folder (OpenXTalk): the folder and the ones it is in; true when it is there afterwards
func create_folder(name: String) -> bool:
	if name.strip_edges() == "":
		return false
	var w := write_path(name)
	return DirAccess.dir_exists_absolute(w) or DirAccess.make_dir_recursive_absolute(w) == OK


## delete file / delete folder (OpenXTalk): a file, or a folder with nothing in it, only among this program's own files in
## user:// (a name with no folder is in user://hz/<stack>/files/; an absolute path only inside the user data folder, never
## the computer's other files); true when it was there and is gone
func delete_path(name: String) -> bool:
	if name.strip_edges() == "":
		return false
	var w := write_path(name)
	var path: String = (ProjectSettings.globalize_path(w) if w.begins_with("user://") else w).simplify_path()
	var home: String = ProjectSettings.globalize_path("user://").simplify_path()
	if home == "" or path == home or not path.begins_with(home + "/"):
		return false
	if FileAccess.file_exists(path):
		return DirAccess.remove_absolute(path) == OK
	if DirAccess.dir_exists_absolute(path):
		var d := DirAccess.open(path)
		if d == null or not d.get_files().is_empty() or not d.get_directories().is_empty():
			return false
		return DirAccess.remove_absolute(path) == OK
	return false


## The folder a new file goes in is there (or can be: the stack's folders are made in user:// when needed)
func _can_create(name: String) -> bool:
	var w := write_path(name)
	var dir := w.get_base_dir()
	if DirAccess.dir_exists_absolute(dir):
		return true
	if _absolute(relative(name)):
		return false
	var rel_dir := relative(name).get_base_dir()
	if rel_dir == "" or DirAccess.dir_exists_absolute("res://stack/files/" + rel_dir):
		return DirAccess.make_dir_recursive_absolute(dir) == OK
	return false


static func _read_all(path: String) -> Variant:
	if not FileAccess.file_exists(path):
		return null
	return FileAccess.get_file_as_bytes(path)


func _write_all(path: String, data: PackedByteArray) -> bool:
	DirAccess.make_dir_recursive_absolute(path.get_base_dir())
	var f := FileAccess.open(path, FileAccess.WRITE)
	if f == null:
		return false
	f.store_buffer(data)
	f.close()
	return true


# ============================================================================================== text and bytes

## Is it UTF-8 with a character past ASCII (or a byte-order mark): HyperZebra reads such a file as UTF-8
static func utf8_text(b: PackedByteArray) -> bool:
	if b.size() >= 3 and b[0] == 0xEF and b[1] == 0xBB and b[2] == 0xBF:
		return true
	var multi := false
	for i in b.size():
		if b[i] >= 0x80:
			multi = true
			break
	return multi and _valid_utf8(b)


static func _newline_of(b: PackedByteArray) -> String:
	for i in b.size():
		if b[i] == 10:
			return "\n"
		if b[i] == 13:
			return "\r\n" if i + 1 < b.size() and b[i + 1] == 10 else "\r"
	return "\n"


## Bytes as text: UTF-8, else the stack's encoding (NUL as U+E000)
static func decode(b: PackedByteArray, utf8: bool) -> String:
	if utf8:
		var s := b.get_string_from_utf8()
		return s.substr(1) if s.begins_with("﻿") else s
	var plain := true
	for i in b.size():
		if b[i] >= 0x80 or b[i] == 0:
			plain = false
			break
	if plain:
		return b.get_string_from_ascii()
	if encoding == "japanese":
		return HZMacJapanese.decode(b)
	var system := _system_name()
	if system != "" and not b.has(0):
		var s := HZMacJapanese.system_text(b, system)
		if s != "":
			return s
	var out := PackedStringArray()
	for i in b.size():
		var c := b[i]
		out.append(char(NUL) if c == 0 else char(c) if c < 0x80 else MAC_ROMAN[c - 0x80])
	return "".join(out)


## Text as the bytes of a new file in the stack's encoding: a character it does not have is "?"
static func encode(s: String) -> PackedByteArray:
	var plain := true
	for i in s.length():
		if s.unicode_at(i) >= 0x80:
			plain = false
			break
	if plain:
		return s.to_ascii_buffer()
	if encoding == "japanese":
		# (where the system has no Shift-JIS, the web: UTF-8, which HyperZebra reads as well, not "?" for every kanji)
		return HZMacJapanese.encode(s) if HZMacJapanese.has_system() else s.to_utf8_buffer()
	if encoding != "roman" and _SYSTEM_NAMES.has(encoding):
		var system := _system_name()
		if system == "":
			return s.to_utf8_buffer()
		var out := PackedByteArray()
		for i in s.length():
			var c := s.unicode_at(i)
			if c < 0x80:
				out.append(c)
				continue
			var b := HZMacJapanese.system_bytes(s[i], system)
			if b.is_empty():
				out.append(63)
			else:
				out.append_array(b)
		return out
	var out := PackedByteArray()
	for i in s.length():
		var c := s.unicode_at(i)
		if c < 0x80:
			out.append(c)
		else:
			var at := MAC_ROMAN.find(s[i])
			out.append(0x80 + at if at >= 0 else 63)
	return out


## The system's name of the stack's encoding (not Mac Roman or Japanese), "" when it has none
static func _system_name() -> String:
	if not _SYSTEM_NAMES.has(encoding):
		return ""
	if not _systems.has(encoding):
		_systems[encoding] = ""
		for name in _SYSTEM_NAMES[encoding]:
			if HZMacJapanese.system_bytes("A", name) == PackedByteArray([65]):
				_systems[encoding] = name
				break
	return _systems[encoding]


## Binary data as a script's text: a character a byte (13 return, 10 linefeed, 0 U+E000)
static func binary_text(b: PackedByteArray) -> String:
	var out := PackedStringArray()
	out.resize(b.size())
	for i in b.size():
		var v := b[i]
		out[i] = "\n" if v == 13 else "\r" if v == 10 else char(NUL) if v == 0 else char(v)
	return "".join(out)


static func binary_bytes(s: String) -> PackedByteArray:
	var out := PackedByteArray()
	out.resize(s.length())
	var o := 0
	for i in s.length():
		var c := s.unicode_at(i)
		if c == 10:
			out[o] = 13
		elif c == 13:
			out[o] = 10
		elif c == NUL:
			out[o] = 0
		elif c <= 0xFF:
			out[o] = c
		elif c >= 0xEF00 and c <= 0xEFFF:
			out[o] = c & 255
		else:
			# (text in binary data: its bytes in the stack's encoding, as TalkBinary.bytes)
			var more := encode(s[i])
			out.resize(out.size() + more.size() - 1)
			for k in more.size():
				out[o] = more[k]
				o += 1
			continue
		o += 1
	out.resize(o)
	return out


static func _lines(s: String) -> String:
	return s.replace("\r\n", "\n").replace("\r", "\n")


# ============================================================================================== open, read, write, close

func _find(name: String) -> _File:
	for f in _open:
		if f.given == name:
			return f
	var p := write_path(name)
	for f in _open:
		if f.path == p:
			return f
	return null


## open file <name> [for [binary|text] read|write|update|append]: the result ("" or HyperCard's "Can't open that file.")
func open_file(name: String, mode: String, binary: bool) -> String:
	var path := write_path(name)
	for f in _open:
		if f.path == path:
			return "File is already open."
	var source := read_path(name)
	if DirAccess.dir_exists_absolute(source):
		return "Can't open that file."
	var had = _read_all(source)
	# (a bare open file of a file that is there reads it, and writes only when the script writes: HyperRopoko's rankings)
	var deferred: bool = mode == "" and had != null and source.begins_with("res://")
	var read_only: bool = mode == "read" or deferred
	if read_only and had == null:
		return "Can't open that file."
	if had == null and not _can_create(name):
		return "Can't create that file."
	var f := _File.new()
	f.given = name
	f.path = path
	f.binary = binary
	f.read_only = read_only
	f.deferred = deferred
	f.keep_tail = mode == "update" or mode == "append"
	f.data = PackedByteArray() if had == null or mode == "write" else had
	if had == null or mode == "write":
		if not _write_all(path, PackedByteArray()):
			return "Can't create that file." if had == null else "Can't open that file."
	elif not binary:
		f.utf8 = utf8_text(f.data)
		if f.utf8:
			f.newline = _newline_of(f.data)
	if mode == "append":
		f.write_pos = f.data.size()
	_open.append(f)
	return ""


## close file <name>: the result ("File not open" when it was not); the file is cut after the last write unless it was
## opened for update or append
func close_file(name: String) -> String:
	var f := _find(name)
	if f == null:
		return "File not open"
	_open.erase(f)
	if f.wrote:
		if not f.keep_tail:
			f.data = f.data.slice(0, f.write_end)
		_write_all(f.path, f.data)
	return ""


func close_all() -> void:
	for f in _open.duplicate():
		close_file(f.given)


func _offset(v: String, f: _File) -> Variant:
	var t := v.strip_edges()
	if not t.is_valid_float():
		return _fail("A number is required here: " + v, "ここには数値が必要です:" + v)
	var n := int(floor(t.to_float()))
	if n < 0:
		return maxi(0, f.data.size() + n)
	if n <= 1:
		return 0
	return mini(f.data.size(), n - 1)


## read from file <name> [at <pos>] until <char>|eof|end | for <n>: the text read, or null with err
func read_file(name: String, at: Variant, until: Variant, count: Variant) -> Variant:
	err = []
	var f := _find(name)
	if f == null:
		return _fail("File is not open: " + write_path(name), "ファイルが開かれていません:" + write_path(name))
	var pos := f.read_pos
	if at != null:
		var o = _offset(str(at), f)
		if o == null:
			return null
		pos = o
	pos = mini(pos, f.data.size())
	var end := f.data.size()
	if count != null:
		var t := str(count).strip_edges()
		if not t.is_valid_float():
			return _fail("A number is required here: " + str(count), "ここには数値が必要です:" + str(count))
		var n := int(floor(t.to_float()))
		if n < 0:
			return _fail("A nonnegative number is required here: " + str(count), "ここには0以上の数値が必要です:" + str(count))
		end = mini(f.data.size(), pos + n)
		# (a UTF-8 file: the last character is read whole)
		while f.utf8 and not f.binary and end > pos and end < f.data.size() and (f.data[end] & 0xC0) == 0x80:
			end += 1
	else:
		var d := str(until)
		if not (d.to_lower() in ["eof", "end", ""]):
			var delim: PackedByteArray
			var newline := false
			if f.binary:
				delim = binary_bytes(d)
				if delim.size() != 1:
					return _fail("A single character is required here: " + d, "ここには1文字を指定してください:" + d)
			elif d == "\n" or d == "\r":
				newline = true
			else:
				if d.length() != 1:
					return _fail("A single character is required here: " + d, "ここには1文字を指定してください:" + d)
				delim = d.to_utf8_buffer() if f.utf8 else encode(d)
			end = f.data.size()
			var i := pos
			while i < f.data.size():
				var c := f.data[i]
				if newline:
					if c == 10:
						end = i + 1
						break
					if c == 13:
						end = i + 2 if i + 1 < f.data.size() and f.data[i + 1] == 10 else i + 1
						break
				elif i + 1 - pos >= delim.size() and f.data.slice(i + 1 - delim.size(), i + 1) == delim:
					end = i + 1
					break
				i += 1
	f.read_pos = end
	var bytes := f.data.slice(pos, end)
	return binary_text(bytes) if f.binary else _lines(decode(bytes, f.utf8))


## write <text> to file <name> [at eof|end|<pos>]: true, or false with err
func write_file(text: String, name: String, at: Variant) -> bool:
	err = []
	var f := _find(name)
	if f == null:
		_fail("File is not open: " + write_path(name), "ファイルが開かれていません:" + write_path(name))
		return false
	if f.read_only and not f.deferred:
		_fail("The file was opened for read: " + f.path, "このファイルは読み込み専用 (for read) で開いています: " + f.path)
		return false
	var pos := f.write_pos
	if at != null:
		var w := str(at).strip_edges().to_lower()
		if w == "eof" or w == "end":
			pos = f.data.size()
		else:
			var o = _offset(str(at), f)
			if o == null:
				return false
			pos = o
	pos = mini(pos, f.data.size())
	var lines := text.replace("\r\n", "\n").replace("\n", f.newline if f.utf8 else "\r")
	var bytes := binary_bytes(text) if f.binary else lines.to_utf8_buffer() if f.utf8 else encode(lines)
	if pos + bytes.size() > f.data.size():
		f.data.resize(pos + bytes.size())
	for i in bytes.size():
		f.data[pos + i] = bytes[i]
	f.read_only = false
	f.write_pos = pos + bytes.size()
	f.write_end = f.write_pos
	f.wrote = true
	if not _write_all(f.path, f.data):
		_fail("Error writing to file: " + f.path, "ファイルに書き込めません: " + f.path)
		return false
	return true


# ============================================================================================== URL

## The file of a file: or binfile: URL (file:/path, file:///path, or a name in the stack's folder); "" for other URLs
static func local_name(address: String) -> String:
	var a := address.strip_edges()
	var rest := ""
	if a.to_lower().begins_with("binfile:"):
		rest = a.substr(8)
	elif a.to_lower().begins_with("file:"):
		rest = a.substr(5)
	else:
		return ""
	if rest.begins_with("///"):
		rest = rest.substr(2)
	elif rest.begins_with("//localhost/"):
		rest = rest.substr(11)
	if rest.contains("%"):
		rest = rest.replace("+", "%2B").uri_decode()
	return rest


static func is_binary_url(address: String) -> bool:
	return address.strip_edges().to_lower().begins_with("binfile:")


## URL "file:…" / "binfile:…" as a value: the text or the bytes (a file that is not there is empty); null with err
func read_url_file(address: String) -> Variant:
	err = []
	var name := local_name(address)
	var path := read_path(name)
	if DirAccess.dir_exists_absolute(path):
		return _fail("No such file: " + path, "そのファイルはありません: " + path)
	var b = _read_all(path)
	if b == null:
		return ""
	if (b as PackedByteArray).size() > MAX_BYTES * 32:
		return _fail("The file is too large: " + path, "ファイルが大きすぎます: " + path)
	if is_binary_url(address):
		return binary_text(b)
	return _lines(decode(b, utf8_text(b)))


## put … into|after URL "file:…"|"binfile:…": true, or false with err
func store_url_file(address: String, value: String, append: bool) -> bool:
	err = []
	var name := local_name(address)
	if name == "":
		_fail("put into URL writes only file: and binfile: URLs", "put into URL で書き込めるのは file: と binfile: の URL だけです")
		return false
	var path := write_path(name)
	if DirAccess.dir_exists_absolute(path) or not (FileAccess.file_exists(read_path(name)) or _can_create(name)):
		_fail("Can't create that file.", "Can't create that file.")
		return false
	var was = _read_all(read_path(name))
	var bytes: PackedByteArray
	if is_binary_url(address):
		bytes = binary_bytes(value)
	else:
		# (a file that is UTF-8 stays that, with its line end; a new one or another is the stack's encoding with CR)
		var utf8: bool = was != null and utf8_text(was)
		var lines := value.replace("\r\n", "\n").replace("\n", _newline_of(was) if utf8 else "\r")
		bytes = lines.to_utf8_buffer() if utf8 else encode(lines)
	var data: PackedByteArray = (was as PackedByteArray) + bytes if append and was != null else bytes
	if not _write_all(path, data):
		_fail("Cannot write the file: " + path, "ファイルに書き込めません: " + path)
		return false
	return true


## get URL "http(s)://…": the text (or the bytes of a picture, a sound…), or null with err (HyperZebra's ScriptWeb.get:
## up to 5 redirects, 16 MB, 30 seconds)
func fetch(address: String) -> Variant:
	err = []
	var local := local_name(address)
	if local != "":
		return read_url_file(address)
	var a := address.strip_edges()
	var low := a.to_lower()
	var host := a.substr(a.find("://") + 3).get_slice("/", 0) if a.contains("://") else ""
	if not (low.begins_with("http://") or low.begins_with("https://")) or host == "" or host.contains("@"):
		return _fail("An HTTP or HTTPS URL is required", "HTTPまたはHTTPSのURLが必要です")
	var req := HTTPRequest.new()
	req.max_redirects = 5
	req.timeout = 30.0
	req.body_size_limit = MAX_BYTES
	req.use_threads = true
	hz.add_child(req)
	if req.request(a, PackedStringArray(["Accept: text/plain, application/json, */*"])) != OK:
		req.queue_free()
		return _fail("Invalid URL", "URLが不正です")
	var r: Array = await req.request_completed
	req.queue_free()
	match int(r[0]):
		HTTPRequest.RESULT_SUCCESS:
			pass
		HTTPRequest.RESULT_REDIRECT_LIMIT_REACHED:
			return _fail("Too many redirects", "リダイレクトが多すぎます")
		HTTPRequest.RESULT_BODY_SIZE_LIMIT_EXCEEDED:
			return _fail("URL content is too large (16 MB limit)", "URLの内容が大きすぎます (16 MB上限)")
		HTTPRequest.RESULT_TIMEOUT:
			return _fail("Could not fetch URL: timed out", "URLの取得に失敗しました: timed out")
		_:
			return _fail("Could not fetch URL: error %d" % int(r[0]), "URLの取得に失敗しました: error %d" % int(r[0]))
	var code := int(r[1])
	if code < 200 or code >= 300:
		return _fail("Could not fetch URL (HTTP %d)" % code, "URLの取得に失敗しました (HTTP %d)" % code)
	var type := ""
	for h in r[2]:
		if str(h).to_lower().begins_with("content-type:"):
			type = str(h).substr(13).strip_edges()
	return _response_text(r[3], type)


## The body as text by its charset (UTF-8 when none), or as bytes (a picture, a sound, text that is no UTF-8)
func _response_text(b: PackedByteArray, type: String) -> Variant:
	var charset := ""
	for part in type.split(";"):
		var p := part.strip_edges()
		if p.to_lower().begins_with("charset="):
			charset = p.substr(8).strip_edges().replace("\"", "").to_lower()
	var kind := type.split(";")[0].strip_edges().to_lower()
	var declared := charset != ""
	if not declared and (kind.begins_with("image/") or kind.begins_with("audio/") or kind.begins_with("video/") or kind in
			["application/octet-stream", "application/zip", "application/gzip", "application/pdf", "application/x-gzip"]):
		return binary_text(b)
	var bom := b.size() >= 3 and b[0] == 0xEF and b[1] == 0xBB and b[2] == 0xBF
	if bom or charset in ["", "utf-8", "utf8"]:
		var body := b.slice(3) if bom else b
		if _valid_utf8(body):
			return body.get_string_from_utf8()
		if declared:
			return _fail("Cannot read URL content as text", "URLの内容を文字列として読めません")
		return binary_text(b)
	if charset in ["us-ascii", "ascii", "iso-8859-1", "latin1", "latin-1", "windows-1252"]:
		return _latin1(b)
	if charset in ["macintosh", "x-mac-roman", "macroman"]:
		return decode(b, false)
	return _fail("Unknown character encoding: " + charset, "文字コードが不明です: " + charset)


static func _latin1(b: PackedByteArray) -> String:
	var out := PackedStringArray()
	for i in b.size():
		out.append(char(NUL) if b[i] == 0 else char(b[i]))
	return "".join(out)


static func _valid_utf8(b: PackedByteArray) -> bool:
	var i := 0
	while i < b.size():
		var c := b[i]
		if c < 0x80:
			i += 1
			continue
		var n := 1 if (c & 0xE0) == 0xC0 else 2 if (c & 0xF0) == 0xE0 else 3 if (c & 0xF8) == 0xF0 else -1
		if n < 0 or c == 0xC0 or c == 0xC1:
			return false
		for k in range(1, n + 1):
			if i + k >= b.size() or (b[i + k] & 0xC0) != 0x80:
				return false
		i += n + 1
	return true
