class_name HZMacJapanese
extends RefCounted
## Mac OS Japanese, the text encoding of Japanese HyperCard stacks, as HyperZebra's MacJapaneseDecoder and
## MacJapaneseEncoder read and write it: Shift-JIS with Apple's additions (APPLE/JAPANESE.TXT): 0x5C is the yen sign, 0x80
## the backslash, 0xFD-0xFF ©, ™ and …, circled numbers and the like in rows 0x85-0x88, the user-defined characters
## F040-FCFC the private use area from U+E000. The plain Shift-JIS pairs come from the system's converter (iconv, Windows'
## code page 932); where the system has none (the web) a pair that is not in the table here is U+FFFD, a character "?".

## The code (one byte or a lead and trail byte) → its text, from HyperZebra's MacJapaneseDecoder.OVERRIDE_DATA
const OVERRIDES := {
	0x5C: "\u00A5", 0x80: "\u005C", 0xA0: "\u00A0", 0xFD: "\u00A9", 0xFE: "\u2122", 0xFF: "\u2026",
	0x8540: "\u2460", 0x8541: "\u2461", 0x8542: "\u2462", 0x8543: "\u2463", 0x8544: "\u2464", 0x8545: "\u2465",
	0x8546: "\u2466", 0x8547: "\u2467", 0x8548: "\u2468", 0x8549: "\u2469", 0x854A: "\u246A", 0x854B: "\u246B",
	0x854C: "\u246C", 0x854D: "\u246D", 0x854E: "\u246E", 0x854F: "\u246F", 0x8550: "\u2470", 0x8551: "\u2471",
	0x8552: "\u2472", 0x8553: "\u2473", 0x855E: "\u2474", 0x855F: "\u2475", 0x8560: "\u2476", 0x8561: "\u2477",
	0x8562: "\u2478", 0x8563: "\u2479", 0x8564: "\u247A", 0x8565: "\u247B", 0x8566: "\u247C", 0x8567: "\u247D",
	0x8568: "\u247E", 0x8569: "\u247F", 0x856A: "\u2480", 0x856B: "\u2481", 0x856C: "\u2482", 0x856D: "\u2483",
	0x856E: "\u2484", 0x856F: "\u2485", 0x8570: "\u2486", 0x8571: "\u2487", 0x857C: "\u2776", 0x857D: "\u2777",
	0x857E: "\u2778", 0x8580: "\u2779", 0x8581: "\u277A", 0x8582: "\u277B", 0x8583: "\u277C", 0x8584: "\u277D",
	0x8585: "\u277E", 0x8591: "\u0030\u002E", 0x8592: "\u2488", 0x8593: "\u2489", 0x8594: "\u248A", 0x8595: "\u248B",
	0x8596: "\u248C", 0x8597: "\u248D", 0x8598: "\u248E", 0x8599: "\u248F", 0x859A: "\u2490", 0x859F: "\u2160",
	0x85A0: "\u2161", 0x85A1: "\u2162", 0x85A2: "\u2163", 0x85A3: "\u2164", 0x85A4: "\u2165", 0x85A5: "\u2166",
	0x85A6: "\u2167", 0x85A7: "\u2168", 0x85A8: "\u2169", 0x85A9: "\u216A", 0x85AA: "\u216B", 0x85AB: "\u0058\u0049\u0049\u0049",
	0x85AC: "\u0058\u0049\u0056", 0x85AD: "\u0058\u0056", 0x85B3: "\u2170", 0x85B4: "\u2171", 0x85B5: "\u2172", 0x85B6: "\u2173",
	0x85B7: "\u2174", 0x85B8: "\u2175", 0x85B9: "\u2176", 0x85BA: "\u2177", 0x85BB: "\u2178", 0x85BC: "\u2179",
	0x85BD: "\u217A", 0x85BE: "\u217B", 0x85BF: "\u0078\u0069\u0069\u0069", 0x85C0: "\u0078\u0069\u0076", 0x85C1: "\u0078\u0076", 0x85DB: "\u249C",
	0x85DC: "\u249D", 0x85DD: "\u249E", 0x85DE: "\u249F", 0x85DF: "\u24A0", 0x85E0: "\u24A1", 0x85E1: "\u24A2",
	0x85E2: "\u24A3", 0x85E3: "\u24A4", 0x85E4: "\u24A5", 0x85E5: "\u24A6", 0x85E6: "\u24A7", 0x85E7: "\u24A8",
	0x85E8: "\u24A9", 0x85E9: "\u24AA", 0x85EA: "\u24AB", 0x85EB: "\u24AC", 0x85EC: "\u24AD", 0x85ED: "\u24AE",
	0x85EE: "\u24AF", 0x85EF: "\u24B0", 0x85F0: "\u24B1", 0x85F1: "\u24B2", 0x85F2: "\u24B3", 0x85F3: "\u24B4",
	0x85F4: "\u24B5", 0x8640: "\u339C", 0x8641: "\u339F", 0x8642: "\u339D", 0x8643: "\u33A0", 0x8644: "\u33A4",
	0x8645: "\uFF4D", 0x8646: "\u33A1", 0x8647: "\u33A5", 0x8648: "\u339E", 0x8649: "\u33A2", 0x864A: "\u338E",
	0x864B: "\uFF47", 0x864C: "\u338F", 0x864D: "\u33C4", 0x864E: "\u3396", 0x864F: "\u3397", 0x8650: "\u2113",
	0x8651: "\u3398", 0x8652: "\u33B3", 0x8653: "\u33B2", 0x8654: "\u33B1", 0x8655: "\u33B0", 0x8656: "\u2109",
	0x8657: "\u33D4", 0x8658: "\u33CB", 0x8659: "\u3390", 0x865A: "\u3385", 0x865B: "\u3386", 0x865C: "\u3387",
	0x865D: "\u0054\u0042", 0x869B: "\u2116", 0x869C: "\u33CD", 0x869D: "\u2121", 0x869E: "\u0046\u0041\u0058", 0x869F: "\u2664",
	0x86A0: "\u2667", 0x86A1: "\u2661", 0x86A2: "\u2662", 0x86A3: "\u2660", 0x86A4: "\u2663", 0x86A5: "\u2665",
	0x86A6: "\u2666", 0x86B3: "\u3020", 0x86B4: "\u260E", 0x86B5: "\u3004", 0x86C7: "\u261E", 0x86C8: "\u261C",
	0x86C9: "\u261D", 0x86CA: "\u261F", 0x86CB: "\u21C6", 0x86CC: "\u21C4", 0x86CD: "\u21C5", 0x86CE: "\u2193\u2191",
	0x86CF: "\u21E8", 0x86D0: "\u21E6", 0x86D1: "\u21E7", 0x86D2: "\u21E9", 0x86D3: "\u21E8", 0x86D4: "\u21E6",
	0x86D5: "\u21E7", 0x86D6: "\u21E9", 0x8740: "\u3230", 0x8741: "\u322A", 0x8742: "\u322B", 0x8743: "\u322C",
	0x8744: "\u322D", 0x8745: "\u322E", 0x8746: "\u322F", 0x8747: "\u3240", 0x8748: "\u3237", 0x8749: "\u3242",
	0x874A: "\u3243", 0x874B: "\u3239", 0x874C: "\u323A", 0x874D: "\u3231", 0x874E: "\u323E", 0x874F: "\u3234",
	0x8750: "\u3232", 0x8751: "\u323B", 0x8752: "\u3236", 0x8753: "\u3233", 0x8754: "\u3235", 0x8755: "\u323C",
	0x8756: "\u323D", 0x8757: "\u323F", 0x8758: "\u3238", 0x8791: "\u5927\u20DD", 0x8792: "\u5C0F\u20DD", 0x8793: "\u32A4",
	0x8794: "\u32A5", 0x8795: "\u32A6", 0x8796: "\u32A7", 0x8797: "\u32A8", 0x8798: "\u32A9", 0x8799: "\u3296",
	0x879A: "\u329D", 0x879B: "\u3298", 0x879C: "\u329E", 0x879D: "\u63A7\u20DD", 0x879E: "\u3299", 0x879F: "\u3349",
	0x87A0: "\u3322", 0x87A1: "\u334D", 0x87A2: "\u3314", 0x87A3: "\u3316", 0x87A4: "\u3305", 0x87A5: "\u3333",
	0x87A6: "\u334E", 0x87A7: "\u3303", 0x87A8: "\u3336", 0x87A9: "\u3318", 0x87AA: "\u3315", 0x87AB: "\u3327",
	0x87AC: "\u3351", 0x87AD: "\u334A", 0x87AE: "\u3339", 0x87AF: "\u3357", 0x87B0: "\u330D", 0x87B1: "\u3342",
	0x87B2: "\u3323", 0x87B3: "\u3326", 0x87B4: "\u333B", 0x87B5: "\u332B", 0x87BD: "\u3300", 0x87BE: "\u331E",
	0x87BF: "\u332A", 0x87C0: "\u3331", 0x87C1: "\u3347", 0x87E5: "\u337E", 0x87E6: "\u337D", 0x87E7: "\u337C",
	0x87E8: "\u337B", 0x87FA: "\u337F", 0x87FB: "\u6709\u9650\u4F1A\u793E", 0x87FC: "\u8CA1\u56E3\u6CD5\u4EBA", 0x8840: "\u222E", 0x8841: "\u221F",
	0x8842: "\u22BF", 0x8854: "\u301D", 0x8855: "\u301F", 0x8868: "\u3094", 0x886A: "\u30F7", 0x886B: "\u30F8",
	0x886C: "\u30F9", 0x886D: "\u30FA", 0xEB41: "\u3001", 0xEB42: "\u3002", 0xEB50: "\uFFE3", 0xEB51: "\uFE33",
	0xEB5B: "\u30FC", 0xEB5C: "\uFE31", 0xEB5D: "\u2010", 0xEB60: "\u301C", 0xEB61: "\u2016", 0xEB62: "\uFF5C",
	0xEB63: "\u2026", 0xEB64: "\uFE30", 0xEB69: "\uFE35", 0xEB6A: "\uFE36", 0xEB6B: "\uFE39", 0xEB6C: "\uFE3A",
	0xEB6D: "\uFF3B", 0xEB6E: "\uFF3D", 0xEB6F: "\uFE37", 0xEB70: "\uFE38", 0xEB71: "\uFE3F", 0xEB72: "\uFE40",
	0xEB73: "\uFE3D", 0xEB74: "\uFE3E", 0xEB75: "\uFE41", 0xEB76: "\uFE42", 0xEB77: "\uFE43", 0xEB78: "\uFE44",
	0xEB79: "\uFE3B", 0xEB7A: "\uFE3C", 0xEB81: "\uFF1D", 0xEC9F: "\u3041", 0xECA1: "\u3043", 0xECA3: "\u3045",
	0xECA5: "\u3047", 0xECA7: "\u3049", 0xECC1: "\u3063", 0xECE1: "\u3083", 0xECE3: "\u3085", 0xECE5: "\u3087",
	0xECEC: "\u308E", 0xED40: "\u30A1", 0xED42: "\u30A3", 0xED44: "\u30A5", 0xED46: "\u30A7", 0xED48: "\u30A9",
	0xED62: "\u30C3", 0xED83: "\u30E3", 0xED85: "\u30E5", 0xED87: "\u30E7", 0xED8E: "\u30EE", 0xED95: "\u30F5",
	0xED96: "\u30F6",
}

## The JIS X 0208 pairs Windows' code page 932 reads as other characters (Java's Shift_JIS, as HyperZebra, reads JIS's)
const _JIS := {0x8160: 0x301C, 0x8161: 0x2016, 0x817C: 0x2212, 0x8191: 0xA2, 0x8192: 0xA3, 0x81CA: 0xAC}
const _JIS_CHARS := {0x301C: 0x8160, 0x2016: 0x8161, 0x2212: 0x817C, 0xA2: 0x8191, 0xA3: 0x8192, 0xAC: 0x81CA}

## Characters the plain encoder would get wrong, written first (MacJapaneseEncoder.PREFERRED)
const _PREFERRED := {0x5C: 0x80, 0xFF5E: 0x8160, 0xFF0D: 0x817C, 0x2225: 0x8161, 0xFFE2: 0x81CA, 0xFFE0: 0x8191, 0xFFE1: 0x8192}

static var _reverse := {}
static var _longest := 1
static var _pairs := {}
static var _chars := {}
static var _system := ""


## The system's name of Shift-JIS, "" when it has none
static func _system_name() -> String:
	if _system == "":
		_system = "-"
		for name in ["SHIFT_JIS", "shift_jis"]:
			if system_bytes("日", name) == PackedByteArray([0x93, 0xFA]):
				_system = name
				break
	return "" if _system == "-" else _system


## Whether the system converts Shift-JIS (not in a web page)
static func has_system() -> bool:
	return _system_name() != ""


static func _is_lead(b: int) -> bool:
	return (b >= 0x81 and b <= 0x9F) or (b >= 0xE0 and b <= 0xFC)


static func _is_trail(b: int) -> bool:
	return (b >= 0x40 and b <= 0x7E) or (b >= 0x80 and b <= 0xFC)


static func decode(b: PackedByteArray) -> String:
	var out := ""
	var i := 0
	var n := b.size()
	while i < n:
		var first := b[i]
		var code := first
		var count := 1
		if _is_lead(first) and i + 1 < n and _is_trail(b[i + 1]):
			code = (first << 8) | b[i + 1]
			count = 2
		var hit = OVERRIDES.get(code)
		if hit != null:
			out += hit
		elif count == 2:
			out += _pair(first, b[i + 1], code)
		elif first == 0:
			# (a Godot text cannot hold NUL: U+E000, as HZFiles reads it)
			out += char(0xE000)
		elif first < 0x80:
			out += char(first)
		elif first >= 0xA1 and first <= 0xDF:
			out += char(0xFF61 + first - 0xA1)
		else:
			out += char(0xFFFD)
		i += count
	# (HyperCard lays text out across: the vertical comma and full stop are the plain ones)
	return out.replace(char(0xFE11), char(0x3001)).replace(char(0xFE12), char(0x3002))


static func _pair(first: int, second: int, code: int) -> String:
	var hit = _pairs.get(code)
	if hit != null:
		return hit
	var s := ""
	if first >= 0xF0:
		# (the user-defined characters, 188 a lead byte)
		s = char(0xE000 + (first - 0xF0) * 188 + (second - 0x40 if second <= 0x7E else 63 + second - 0x80))
	elif _JIS.has(code):
		s = char(_JIS[code])
	else:
		var name := _system_name()
		if name != "":
			s = system_text(PackedByteArray([first, second]), name)
		if s.length() != 1:
			s = char(0xFFFD)
	_pairs[code] = s
	return s


## A character that is in neither is "?"
static func encode(s: String) -> PackedByteArray:
	if _reverse.is_empty():
		for code in OVERRIDES:
			var t: String = OVERRIDES[code]
			if not _reverse.has(t):
				_reverse[t] = code
			_longest = maxi(_longest, t.length())
	var out := PackedByteArray()
	var i := 0
	while i < s.length():
		var c := s.unicode_at(i)
		var pre = _PREFERRED.get(c)
		if pre != null:
			_put(out, pre)
			i += 1
			continue
		if c < 0x80:
			out.append(c)
			i += 1
			continue
		var plain := _plain(c)
		if not plain.is_empty():
			out.append_array(plain)
			i += 1
			continue
		var code := -1
		var length := mini(_longest, s.length() - i)
		while length >= 1 and code < 0:
			var hit = _reverse.get(s.substr(i, length))
			if hit != null:
				code = hit
			else:
				length -= 1
		if code < 0 and c >= 0xE000 and c < 0xE000 + 13 * 188:
			var index := c - 0xE000
			var trail := index % 188
			code = ((0xF0 + index / 188) << 8) | (0x40 + trail if trail < 63 else 0x80 + trail - 63)
			length = 1
		if code < 0:
			out.append(63)
			i += 1
		else:
			_put(out, code)
			i += length
	return out


static func _put(out: PackedByteArray, code: int) -> void:
	if code > 0xFF:
		out.append(code >> 8)
	out.append(code & 0xFF)


## The characters below U+0370 JIS X 0208 has (¢ £ § ¨ ¬ ° ± ´ ¶ × ÷)
const _JIS_LATIN := [0xA2, 0xA3, 0xA7, 0xA8, 0xAC, 0xB0, 0xB1, 0xB4, 0xB6, 0xD7, 0xF7]


## The character in plain Shift-JIS (yen 0x5C, overline 0x7E, the half-width kana one byte), empty when it is not there
static func _plain(c: int) -> PackedByteArray:
	if c == 0xA5:
		return PackedByteArray([0x5C])
	if c == 0x203E:
		return PackedByteArray([0x7E])
	if c >= 0xFF61 and c <= 0xFF9F:
		return PackedByteArray([c - 0xFF61 + 0xA1])
	if _JIS_CHARS.has(c):
		return PackedByteArray([_JIS_CHARS[c] >> 8, _JIS_CHARS[c] & 0xFF])
	var hit = _chars.get(c)
	if hit != null:
		return hit
	var b := PackedByteArray()
	var name := _system_name()
	# (JIS X 0208's rows only, as Java's Shift_JIS: code page 932's NEC and IBM rows are Apple's characters' places; below
	# Greek it has only these, and asking the system for another Latin letter prints a conversion error)
	if c < 0x370 and not c in _JIS_LATIN:
		_chars[c] = b
		return b
	if name != "" and (c < 0xD800 or c > 0xDFFF) and c < 0x10000:
		b = system_bytes(char(c), name)
		if b.size() != 2 or not ((b[0] >= 0x81 and b[0] <= 0x84) or (b[0] >= 0x88 and b[0] <= 0x9F) or (b[0] >= 0xE0 and b[0] <= 0xEA)):
			b = PackedByteArray()
	_chars[c] = b
	return b


## The system's reading of the bytes ("" when they are no text in it)
static func system_text(b: PackedByteArray, name: String) -> String:
	# (with a NUL after them: Godot 4.7's converter does not return from bytes that do not end with one)
	var z := b.duplicate()
	z.append(0)
	return z.get_string_from_multibyte_char(name)


## The system's conversion of the text (empty when it has no such character), without the NUL Godot ends it with
static func system_bytes(s: String, name: String) -> PackedByteArray:
	var b := s.to_multibyte_char_buffer(name)
	while not b.is_empty() and b[b.size() - 1] == 0:
		b.resize(b.size() - 1)
	return b
