class_name HZAnimation
extends RefCounted
## A stack's animation (an ANIM resource, its .hza file), as HyperZebra's FrameAnimation reads it: "HZA1", width, height,
## how many frames, how many plays, the length of the file it was made from and that file, then for each frame its
## milliseconds, its length and a PNG. The frames become textures when they are first shown.

var width := 0
var height := 0
## Where each frame ends (microseconds)
var ends := PackedInt64Array()
var _png: Array[PackedByteArray] = []
var _textures := {}


## null: not an animation it can read
static func read(b: PackedByteArray) -> HZAnimation:
	if b.size() < 24 or b.slice(0, 4).get_string_from_ascii() != "HZA1":
		return null
	var s := StreamPeerBuffer.new()
	s.big_endian = true
	s.data_array = b
	s.seek(4)
	var a := HZAnimation.new()
	a.width = s.get_32()
	a.height = s.get_32()
	var count := s.get_32()
	s.get_32()
	var original := s.get_32()
	if a.width < 1 or a.height < 1 or count < 1 or count > 2048 or original < 0 or original > s.get_available_bytes():
		return null
	s.seek(s.get_position() + original)
	var end := 0
	for i in count:
		if s.get_available_bytes() < 8:
			return null
		var ms := s.get_32()
		var n := s.get_32()
		if ms < 20 or n < 24 or n > s.get_available_bytes():
			return null
		a._png.append(b.slice(s.get_position(), s.get_position() + n))
		s.seek(s.get_position() + n)
		end += ms * 1000
		a.ends.append(end)
	return a


## The frame (from 0) as a texture; null: its picture can't be read
func frame(i: int) -> Texture2D:
	if not _textures.has(i):
		var img := Image.new()
		_textures[i] = ImageTexture.create_from_image(img) if img.load_png_from_buffer(_png[i]) == OK else null
	return _textures[i]


## The frame a sprite shows (from 0): SpriteLayer.frameShown
func shown(s: HZSprite) -> int:
	var n := ends.size()
	if s.frame > 0:
		return mini(n, s.frame) - 1
	if s.animation_rate > 0:
		var k := int(floorf(s.animation_time * s.animation_rate))
		return k % n if s.looping else mini(n - 1, k)
	var us := int(s.animation_time * 1e6)
	if s.looping:
		us %= ends[n - 1]
	for i in n:
		if us < ends[i]:
			return i
	return n - 1


## Whether it goes on by itself (SpriteLayer.moves)
func plays(s: HZSprite) -> bool:
	return s.frame == 0 and ends.size() > 1 and (s.looping or shown(s) < ends.size() - 1)
