class_name HZDates
extends RefCounted
## Dates and times as HyperZebra reads and writes them (HCDateTime): the date, the time, convert, is a date, sort dateTime.
## HyperCard's seconds count the local wall clock from 1904-01-01 0:00 with no time zone (convert "1/1/2000" to seconds is
## 3029529600 anywhere), so a date here is a count of wall-clock seconds and no time zone comes into it.
##
## Formats: seconds, dateItems (year,month,day,hour,minute,second,weekday 1 = Sunday), short date (9/14/26; Japanese
## 26.9.14), abbrev date (Mon, Sep 14, 2026; 2026年 9月 14日 月曜), long date (Monday, September 14, 2026;
## 2026年 9月 14日 月曜日), short time (6:24 PM), long time (6:24:30 PM). A date and a time go together with a space.

const MAC_EPOCH := 2082844800
const MONTHS := ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
	"November", "December"]
const SHORT_MONTHS := ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
const WEEKDAYS := ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]
const SHORT_WEEKDAYS := ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]
const JAPANESE_WEEKDAYS := ["日曜日", "月曜日", "火曜日", "水曜日", "木曜日", "金曜日", "土曜日"]

## Japanese formats (the runtime sets it from its language, as HyperZebra takes the card window's)
static var japanese := false

static var _re := {}


static func _rx(key: String, pattern: String) -> RegEx:
	if not _re.has(key):
		var r := RegEx.new()
		r.compile(pattern)
		_re[key] = r
	return _re[key]


# ------------------------------------------------------------------------------------------------ the calendar

## Days from 1970-01-01 of a Gregorian date (months and days may run over: 2000,13,1 is 2001,1,1)
static func days_of(y: int, m: int, d: int) -> int:
	y += floori((m - 1) / 12.0)
	m = posmod(m - 1, 12) + 1
	# (Howard Hinnant's days_from_civil)
	var yy := y - (1 if m <= 2 else 0)
	var era := floori(yy / 400.0)
	var yoe := yy - era * 400
	var mp := (m + 9) % 12
	var doy := (153 * mp + 2) / 5
	var doe := yoe * 365 + yoe / 4 - yoe / 100 + doy
	return era * 146097 + doe - 719468 + (d - 1)


## [year, month, day] of days from 1970-01-01
static func civil_of(z: int) -> Array:
	z += 719468
	var era := floori(z / 146097.0)
	var doe := z - era * 146097
	var yoe := (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
	var y := yoe + era * 400
	var doy := doe - (365 * yoe + yoe / 4 - yoe / 100)
	var mp := (5 * doy + 2) / 153
	var d := doy - (153 * mp + 2) / 5 + 1
	var m := mp + 3 if mp < 10 else mp - 9
	return [y + (1 if m <= 2 else 0), m, d]


## The wall-clock seconds (HyperCard's) of a date and time; every part may run over
static func seconds_at(y: int, mo: int, d: int, h: int, mi: int, s: int) -> int:
	return (days_of(y, mo, d) * 86400 + h * 3600 + mi * 60 + s) + MAC_EPOCH


## {year, month, day, hour, minute, second, weekday (0 = Sunday)} of wall-clock seconds
static func parts_of(secs: int) -> Dictionary:
	var u := secs - MAC_EPOCH
	var days := floori(u / 86400.0)
	var rest := u - days * 86400
	var c := civil_of(days)
	return {"year": c[0], "month": c[1], "day": c[2], "hour": rest / 3600, "minute": (rest / 60) % 60,
		"second": rest % 60, "weekday": posmod(days + 4, 7)}


## The seconds now: the system's clock on the local wall
static func now() -> int:
	var tz := Time.get_time_zone_from_system()
	return int(Time.get_unix_time_from_system()) + int(tz.get("bias", 0)) * 60 + MAC_EPOCH


static func days_in_month(y: int, m: int) -> int:
	if m == 2:
		return 29 if (y % 4 == 0 and y % 100 != 0) or y % 400 == 0 else 28
	return 30 if m in [4, 6, 9, 11] else 31


# ------------------------------------------------------------------------------------------------ reading

## The seconds of a date/time text, or null when it is none (is a date, sort dateTime)
static func seconds_of(text: String) -> Variant:
	return parse(text)


## convert's reading: also empty (0 seconds, as HyperCard J-2.3) and a date with more after it ("4/23/60,my birth")
static func parse_for_convert(text: String) -> Variant:
	if text.strip_edges() == "":
		return 0
	var whole: Variant = parse(text)
	if whole != null:
		return whole
	var m := _rx("lead", "^([0-9]{1,4}/[0-9]{1,2}/[0-9]{1,4}|[0-9]{1,4}\\.[0-9]{1,2}\\.[0-9]{1,4})[\\s,]").search(text.strip_edges())
	return parse(m.get_string(1)) if m else null


static func parse(text: String) -> Variant:
	var s := text.strip_edges()
	if s == "":
		return null
	if _rx("secs", "^-?[0-9]+$").search(s):
		return s.to_int()
	if _rx("items", "^-?[0-9]+(\\s*,\\s*-?[0-9]+){5,6}$").search(s):
		var v: Array = []
		for p in s.split(","):
			v.append(p.strip_edges().to_int())
		return seconds_at(v[0], v[1], v[2], v[3], v[4], v[5])
	var date_part := s
	var hour := 0
	var minute := 0
	var second := 0
	var has_time := false
	var tm := _rx("time", "(?:^|\\s+)([0-9]{1,2}):([0-9]{1,2})(?::([0-9]{1,2}))?(?:\\s*([AaPp][Mm]))?$").search(s)
	if tm:
		has_time = true
		hour = tm.get_string(1).to_int()
		minute = tm.get_string(2).to_int()
		if tm.get_string(3) != "":
			second = tm.get_string(3).to_int()
		if tm.get_string(4) != "":
			var pm := tm.get_string(4).to_upper().begins_with("P")
			if hour > 12:
				return null
			hour = hour % 12 + (12 if pm else 0)
		if hour > 23 or minute > 59 or second > 59:
			return null
		date_part = s.substr(0, tm.get_start()).strip_edges()
	var y := 0
	var mo := 0
	var d := 0
	if date_part == "":
		if not has_time:
			return null
		var p := parts_of(now())
		y = p.year
		mo = p.month
		d = p.day
	else:
		var ymd: Variant = _date_part(date_part)
		if ymd == null:
			return null
		y = ymd[0]
		mo = ymd[1]
		d = ymd[2]
	# a day the month does not have is no date (HyperCard J-2.3: "Invalid date"); dateItems roll over
	if mo < 1 or mo > 12 or d < 1 or d > days_in_month(y, mo):
		return null
	return seconds_at(y, mo, d, hour, minute, second)


static func _date_part(s: String) -> Variant:
	var m := _rx("slash", "^([0-9]{1,4})/([0-9]{1,2})/([0-9]{1,4})$").search(s)
	if m:
		var a := m.get_string(1).to_int()
		var b := m.get_string(2).to_int()
		var c := m.get_string(3).to_int()
		if m.get_string(1).length() == 4:
			return [a, b, c]
		return [_year(c, m.get_string(3).length()), a, b]
	m = _rx("dot", "^([0-9]{1,4})\\.([0-9]{1,2})\\.([0-9]{1,4})$").search(s)
	if m:
		return [_year(m.get_string(1).to_int(), m.get_string(1).length()), m.get_string(2).to_int(), m.get_string(3).to_int()]
	m = _rx("ja", "^([0-9]{1,4})年\\s*([0-9]{1,2})月\\s*([0-9]{1,2})日(?:\\s*\\(?([日月火水木金土])曜?日?\\)?)?$").search(s)
	if m:
		return [_year(m.get_string(1).to_int(), m.get_string(1).length()), m.get_string(2).to_int(), m.get_string(3).to_int()]
	m = _rx("en", "^(?:([A-Za-z]+),?\\s+)?([A-Za-z]+)\\.?\\s+([0-9]{1,2}),?\\s+([0-9]{1,4})$").search(s)
	if m:
		var month := _month(m.get_string(2))
		if month < 0:
			return null
		return [_year(m.get_string(4).to_int(), m.get_string(4).length()), month, m.get_string(3).to_int()]
	return null


## two-digit years: 00-39 are 2000s, 40-99 1900s (the 68K VM's StringToDate, which HyperCard J-2.3 converts through)
static func _year(y: int, digits: int) -> int:
	if digits > 2:
		return y
	return 2000 + y if y < 40 else 1900 + y


static func _month(name: String) -> int:
	var n := name.to_lower()
	for i in 12:
		if MONTHS[i].to_lower() == n or SHORT_MONTHS[i].to_lower() == n:
			return i + 1
	return -1


# ------------------------------------------------------------------------------------------------ writing

## "abbr"/"abbreviated" → "abbrev", "date"/"time" alone → short, system/English dates as the plain ones
static func normalize_format(format: String) -> String:
	var f := " ".join(format.strip_edges().to_lower().split(" ", false))
	if f.begins_with("abbr "):
		f = "abbrev " + f.substr(5)
	elif f.begins_with("abbreviated "):
		f = "abbrev " + f.substr(12)
	if f == "date":
		f = "short date"
	if f == "time" or f == "abbrev time":
		f = "short time"
	if _rx("sys", "^(short|abbrev|long)? ?system (date|time)$").search(f):
		f = " ".join(f.replace("system", "").split(" ", false))
	if _rx("eng", "^(short|abbrev|long) english (date|time)$").search(f):
		f = f.replace(" english", "")
	if f == "english date":
		f = "long date"
	if f == "english time":
		f = "long time"
	return f


static func is_format(format: String) -> bool:
	return normalize_format(format) in ["seconds", "secs", "dateitems", "short date", "abbrev date", "long date",
		"short time", "long time"]


## secs in a format, or null for a format that is none
static func format(secs: int, fmt: String) -> Variant:
	var f := normalize_format(fmt)
	if f == "seconds" or f == "secs":
		return str(secs)
	var p := parts_of(secs)
	var wd: int = p.weekday
	match f:
		"dateitems":
			return "%d,%d,%d,%d,%d,%d,%d" % [p.year, p.month, p.day, p.hour, p.minute, p.second, wd + 1]
		"short date":
			var yy := "%02d" % posmod(p.year, 100)
			if japanese:
				return "%s.%d.%d" % [yy, p.month, p.day]
			return "%d/%d/%s" % [p.month, p.day, yy]
		"abbrev date":
			if japanese:
				return "%d年 %d月 %d日 %s" % [p.year, p.month, p.day, JAPANESE_WEEKDAYS[wd].substr(0, 2)]
			return "%s, %s %d, %d" % [SHORT_WEEKDAYS[wd], SHORT_MONTHS[p.month - 1], p.day, p.year]
		"long date":
			if japanese:
				return "%d年 %d月 %d日 %s" % [p.year, p.month, p.day, JAPANESE_WEEKDAYS[wd]]
			return "%s, %s %d, %d" % [WEEKDAYS[wd], MONTHS[p.month - 1], p.day, p.year]
		"short time", "long time":
			var h: int = p.hour % 12
			var t := "%d:%02d" % [12 if h == 0 else h, p.minute]
			if f == "long time":
				t += ":%02d" % p.second
			return t + (" PM" if p.hour >= 12 else " AM")
	return null


## "short date and long time": the formats one after another with a space, or null
static func format_all(secs: int, formats: Array) -> Variant:
	var out := PackedStringArray()
	for f in formats:
		var t: Variant = format(secs, str(f))
		if t == null:
			return null
		out.append(t)
	return " ".join(out)
