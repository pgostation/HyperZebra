class_name HZRandom
extends RefCounted
## The scripts' random numbers (random(), any …), as HyperZebra's HzRandom: the system's until a script sets the
## randomSeed, then java.util.Random's numbers from that seed, the same ones HyperZebra gives (a game replayed with the
## same seed and input comes out the same in both).

var _seeded := false
## java.util.Random's 48 bits
var _seed := 0
var _system := RandomNumberGenerator.new()
## What the randomSeed gives: the number it was last set to
var seed_text := "0"

const _MULT := 0x5DEECE66D
const _MASK := (1 << 48) - 1


func _init() -> void:
	_system.randomize()


## set the randomSeed to n (a fraction cut off); empty: the system's numbers again
func set_seed(v: String) -> bool:
	var t := v.strip_edges()
	if t == "":
		_seeded = false
		seed_text = "0"
		return true
	if not t.is_valid_float():
		return false
	var d := t.to_float()
	var n := int(d) if absf(d) < 9.2e18 else (0x7FFFFFFFFFFFFFFF if d > 0 else -0x7FFFFFFFFFFFFFFF - 1)
	_seed = (n ^ _MULT) & _MASK
	_seeded = true
	seed_text = str(n)
	return true


func seeded() -> bool:
	return _seeded


## java.util.Random.next(bits): the 48-bit step without 64-bit overflow (24-bit halves)
func _next(bits: int) -> int:
	var lo := _seed & 0xFFFFFF
	var hi := _seed >> 24
	_seed = (lo * _MULT + (((hi * _MULT) & 0xFFFFFF) << 24) + 0xB) & _MASK
	return _seed >> (48 - bits)


## A number from 0 (included) to 1 (not included)
func unit() -> float:
	if not _seeded:
		return _system.randf()
	var a := _next(26)
	var b := _next(27)
	return float((a << 27) + b) * (1.0 / 9007199254740992.0)


## lo + a whole number below hi - lo + 1, as HyperZebra's 1 + (int)(random * n): what RandomNumberGenerator.randi_range
## was used for. One choice still takes a number (random(1), any item of "7": the numbers after it come as in HyperZebra)
func randi_range(lo: int, hi: int) -> int:
	var n := hi - lo + 1
	if n < 1:
		return lo
	return lo + int(floor(unit() * n))


## The seed of RandomNumberGenerator (kept for older calls): sets the randomSeed
var seed: int:
	set(value):
		set_seed(str(value))
	get:
		return int(seed_text)
