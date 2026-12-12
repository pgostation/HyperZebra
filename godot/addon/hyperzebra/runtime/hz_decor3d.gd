@tool
class_name HZDecor3D
extends RefCounted
## The decoration presets (HyperZebra's Decor3D, 3D-MODELER-SPEC-ja.md §6.2): furniture, small things, nature and the town's
## things, and the lathe (Author3D, §8.1). Each stands on y = 0 with its middle at x = z = 0, its front toward +Z. Slot 1 is
## the preset's own material, the others material presets (Made.slot_looks). Trees, rocks, bushes and grass change with the
## seed. The code is HyperZebra's, so the same recipe makes the same mesh.


static func register(makers: Dictionary) -> void:
	makers["furniture/chair"] = chair
	makers["furniture/table"] = table
	makers["furniture/desk"] = desk
	makers["furniture/sofa"] = sofa
	makers["furniture/bed"] = bed
	makers["furniture/bookshelf"] = bookshelf
	makers["furniture/dresser"] = dresser
	makers["furniture/floorlamp"] = floorlamp
	makers["furniture/curtain"] = curtain
	makers["furniture/clock"] = clock
	makers["furniture/tv"] = tv
	makers["furniture/counter"] = counter
	makers["prop/cup"] = cup
	makers["prop/plate"] = func(r: HZPresets3D.Recipe) -> HZPresets3D.Made: return HZPresets3D.made_of(HZPresets3D.Kit.new().cone(0, 0, 0, r.number("radius") * 0.6, r.number("radius"), 0.02, 32))
	makers["prop/bottle"] = bottle
	makers["prop/book"] = book
	makers["prop/crate"] = crate
	makers["prop/barrel"] = barrel
	makers["prop/key"] = key
	makers["prop/coin"] = func(r: HZPresets3D.Recipe) -> HZPresets3D.Made: return HZPresets3D.made_of(HZPresets3D.Kit.new().cylinder(0, 0, 0, r.number("radius"), r.number("radius") * 0.15, 32))
	makers["prop/chest"] = chest
	makers["prop/sword"] = sword
	makers["prop/shield"] = shield
	makers["prop/staff"] = staff
	makers["prop/flag"] = flag
	makers["prop/sign"] = sign
	makers["prop/flowerpot"] = flowerpot
	makers["prop/candle"] = candle
	makers["nature/tree"] = tree
	makers["nature/bush"] = func(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
		return HZPresets3D.made_of(HZPresets3D.Kit.new().mesh(HZPresets3D.lump(r.seed, r.number("size") / 2, 0.35, 2, 1, 0.75, 1), Vector3(0, r.number("size") * 0.33, 0), Quaternion.IDENTITY, Vector3.ONE))
	makers["nature/grass"] = grass
	makers["nature/flower"] = flower
	makers["nature/rock"] = rock
	makers["nature/stump"] = func(r: HZPresets3D.Recipe) -> HZPresets3D.Made: return HZPresets3D.made_of(HZPresets3D.Kit.new().cone(0, 0, 0, r.number("radius") * 1.15, r.number("radius"), r.number("height"), 20))
	makers["nature/mushroom"] = mushroom
	makers["nature/cloud"] = cloud
	makers["town/streetlight"] = streetlight
	makers["town/trafficlight"] = trafficlight
	makers["town/bench"] = bench
	makers["town/mailbox"] = mailbox
	makers["town/vending"] = vending
	makers["town/trashcan"] = func(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
		return HZPresets3D.made_of(HZPresets3D.Kit.new().cylinder(0, 0, 0, 0.25, 0.8, 24).slot(1).cylinder(0, 0.8, 0, 0.27, 0.05, 24), ["plastic/black"])
	makers["town/hydrant"] = hydrant
	makers["town/pole"] = pole
	makers["shape/lathe"] = lathe_preset


static func _v(x: float, y: float, z: float) -> Vector3:
	return Vector3(x, y, z)


# ---------------------------------------------------------------------------------------------- furniture

static func chair(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var sh := r.number("seatheight")
	var w := r.number("width")
	var d := r.number("depth")
	var bh := r.number("back")
	var t := 0.04
	var leg := 0.035
	var k := HZPresets3D.Kit.new()
	for x in [-1, 1]:
		for z in [-1, 1]:
			var h := sh - t + (bh if z < 0 and bh > 0 else 0.0)
			k.block(x * (w / 2 - leg / 2), 0, z * (d / 2 - leg / 2), leg, h, leg)
	k.block(0, sh - t, 0, w, t, d)
	if bh > 0:
		k.block(0, sh + bh * 0.45, -d / 2 + leg / 2, w, bh * 0.5, 0.025)
	if r.flag("cushion"):
		k.slot(1).block(0, sh, 0.01, w - 0.04, 0.05, d - 0.06)
		return HZPresets3D.made_of(k, ["fabric/red"])
	return HZPresets3D.made_of(k)


static func table(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var round_top := r.is_choice("shape", "round")
	var one := r.is_choice("legs", "one")
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var t := 0.04
	var k := HZPresets3D.Kit.new()
	if round_top:
		k.mesh(HZPresets3D.prim_cylinder(1, t / 2, 48), _v(0, h - t / 2, 0), Quaternion.IDENTITY, _v(w / 2, 1, d / 2))
	else:
		k.block(0, h - t, 0, w, t, d)
	k.slot(1)
	if one:
		k.cylinder(0, 0, 0, 0.05, h - t, 16).cone(0, 0, 0, minf(w, d) * 0.3, 0.06, 0.05, 24)
	else:
		for x in [-1, 1]:
			for z in [-1, 1]:
				var lx: float = x * w * 0.3 if round_top else x * (w / 2 - 0.05)
				var lz: float = z * d * 0.3 if round_top else z * (d / 2 - 0.05)
				k.block(lx, 0, lz, 0.05, h - t, 0.05)
	return HZPresets3D.made_of(k, ["metal/iron" if one else "wood/light"])


static func desk(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var t := 0.03
	var dr := r.integer("drawers")
	var k := HZPresets3D.Kit.new()
	k.block(0, h - t, 0, w, t, d)
	var cw := minf(0.45, w * 0.4)
	k.block(w / 2 - cw / 2, 0, 0, cw, h - t, d - 0.02)
	k.block(-w / 2 + 0.02, 0, 0, 0.04, h - t, d - 0.02)
	k.slot(1)
	for j in dr:
		var y := (h - t) * (j + 0.5) / dr
		k.box(w / 2 - cw / 2, y, d / 2 - 0.005, 0.08, 0.02, 0.02)
	return HZPresets3D.made_of(k, ["metal/brass"])


static func sofa(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var seats := r.integer("seats")
	var arms := r.flag("arms")
	var arm := 0.18 if arms else 0.0
	var sh := 0.42
	var k := HZPresets3D.Kit.new()
	k.block(0, 0.08, 0, w, sh - 0.16, d)
	var sw := (w - 2 * arm) / seats
	for s in seats:
		k.mesh(HZPresets3D.rounded_box(sw - 0.02, 0.14, d - 0.25, 0.05, 3), _v(-w / 2 + arm + sw * (s + 0.5), sh - 0.01, 0.1), Quaternion.IDENTITY, Vector3.ONE)
	k.mesh(HZPresets3D.rounded_box(w - 2 * arm, h - sh + 0.05, 0.22, 0.06, 3), _v(0, sh + (h - sh) / 2, -d / 2 + 0.11), Quaternion.IDENTITY, Vector3.ONE)
	if arms:
		for x in [-1, 1]:
			k.mesh(HZPresets3D.rounded_box(arm, h * 0.75, d, 0.05, 3), _v(x * (w / 2 - arm / 2), 0.08 + h * 0.375, 0), Quaternion.IDENTITY, Vector3.ONE)
	k.slot(1)
	for x in [-1, 1]:
		for z in [-1, 1]:
			k.cone(x * (w / 2 - 0.06), 0, z * (d / 2 - 0.06), 0.025, 0.03, 0.08, 10)
	return HZPresets3D.made_of(k, ["wood/dark"])


static func bed(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var l := r.number("length")
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0.1, 0, w, h - 0.3, l)
	for x in [-1, 1]:
		for z in [-1, 1]:
			k.block(x * (w / 2 - 0.04), 0, z * (l / 2 - 0.04), 0.08, 0.1, 0.08)
	if r.flag("headboard"):
		k.block(0, 0, -l / 2 - 0.03, w + 0.06, h + 0.55, 0.06)
	k.slot(1).mesh(HZPresets3D.rounded_box(w - 0.04, 0.22, l - 0.04, 0.05, 3), _v(0, h - 0.09, 0), Quaternion.IDENTITY, Vector3.ONE)
	k.slot(2).mesh(HZPresets3D.rounded_box(w * 0.7, 0.12, 0.38, 0.05, 3), _v(0, h + 0.07, -l / 2 + 0.3), Quaternion.IDENTITY, Vector3.ONE)
	k.slot(3).mesh(HZPresets3D.rounded_box(w + 0.02, 0.06, l * 0.62, 0.03, 3), _v(0, h + 0.02, l * 0.19), Quaternion.IDENTITY, Vector3.ONE)
	return HZPresets3D.made_of(k, ["fabric/white", "fabric/white", "fabric/blue"])


static func bookshelf(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := r.number("height")
	var d := r.number("depth")
	var t := 0.02
	var n := r.integer("shelves")
	var k := HZPresets3D.Kit.new()
	k.block(-w / 2 + t / 2, 0, 0, t, h, d).block(w / 2 - t / 2, 0, 0, t, h, d).block(0, 0, -d / 2 + 0.005, w, h, 0.01)
	for s in n + 1:
		k.block(0, (h - t) * s / n, 0, w - 2 * t, t, d)
	if r.flag("books"):
		var rng := HZPresets3D.Rng.new(r.seed)
		var gap := (h - t) / n
		for s in n:
			var x := -w / 2 + t + 0.01
			while true:
				var bw := rng.range(0.02, 0.05)
				var bh := gap * rng.range(0.6, 0.85)
				if x + bw > w / 2 - t - 0.01:
					break
				if rng.next_float() < 0.08:
					x += bw
					continue
				k.slot(1 + rng.next_int(3)).block(x + bw / 2, (h - t) * s / n + t, 0.01, bw, bh, d * 0.8)
				x += bw + 0.002
			k.slot(0)
		return HZPresets3D.made_of(k, ["fabric/red", "fabric/blue", "paper"])
	return HZPresets3D.made_of(k)


static func dresser(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := r.number("height")
	var d := r.number("depth")
	var n := r.integer("drawers")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0.05, 0, w, h - 0.05, d)
	for x in [-1, 1]:
		for z in [-1, 1]:
			k.block(x * (w / 2 - 0.03), 0, z * (d / 2 - 0.03), 0.05, 0.05, 0.05)
	var dh := (h - 0.09) / n
	for j in n:
		k.block(0, 0.07 + dh * j, d / 2, w - 0.04, dh - 0.02, 0.015)
	k.slot(1)
	for j in n:
		for x in [-1, 1]:
			k.ball(x * w * 0.25, 0.07 + dh * (j + 0.5), d / 2 + 0.025, 0.015, 1, 1, 1, 10)
	return HZPresets3D.made_of(k, ["metal/brass"])


static func floorlamp(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, 0.16, 0.14, 0.03, 24).cylinder(0, 0.03, 0, 0.012, h - 0.3, 12)
	k.slot(1).cone(0, h - 0.32, 0, 0.22, 0.13, 0.3, 24)
	var m := HZPresets3D.made_of(k, ["fabric/white"])
	m.light("light", "", _v(0, h - 0.2, 0), r.number("brightness"), 0xFFE2B8)
	return m


static func curtain(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := r.number("height")
	var folds := r.integer("folds")
	var b := HZPresets3D.Builder.new()
	var seg := folds * 8
	var q := []
	for i in seg + 1:
		var x := -w / 2 + w * i / seg
		var z := sin(PI * 2 * folds * i / seg) * 0.05
		var nx := -cos(PI * 2 * folds * i / seg) * 0.3
		var l := sqrt(nx * nx + 1)
		q.append([b.vertex(x, h, z, nx / l, 0, 1 / l, float(i) / seg, 0), b.vertex(x, 0.02, z, nx / l, 0, 1 / l, float(i) / seg, 1)])
	for i in seg:
		b.quadf(q[i][0], q[i + 1][0], q[i + 1][1], q[i][1], 0, 0, 1)
	b.slot = 1
	b.add(HZPresets3D.prim_cylinder(0.015, w / 2 + 0.05, 12), _v(0, h + 0.03, 0), HZPresets3D.qaa(0, 0, 1, 90), Vector3.ONE)
	var m := HZPresets3D.Made.new(b.made_mesh())
	m.slot_looks.append("metal/iron")
	return m


static func clock(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var rad := r.number("radius")
	var k := HZPresets3D.Kit.new()
	var face := HZPresets3D.qaa(1, 0, 0, 90)
	k.mesh(HZPresets3D.tube(rad, rad * 0.12, rad * 0.2, 40), _v(0, rad, 0), face, Vector3.ONE)
	k.slot(1).mesh(HZPresets3D.prim_cylinder(rad * 0.9, rad * 0.04, 40), _v(0, rad, -rad * 0.04), face, Vector3.ONE)
	k.slot(2).box(0, rad * 1.25, rad * 0.02, rad * 0.06, rad * 0.5, rad * 0.02).box(rad * 0.3, rad, rad * 0.03, rad * 0.6, rad * 0.04, rad * 0.02)
	for hr in 12:
		var a := PI * 2 * hr / 12
		k.box_turned(sin(a) * rad * 0.75, rad + cos(a) * rad * 0.75, rad * 0.01, rad * 0.05, rad * 0.12, rad * 0.01, 0)
	return HZPresets3D.made_of(k, ["paper", "plastic/black"])


static func tv(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := w * 0.58
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, w * 0.35, 0.02, 0.22).block(0, 0.02, -0.02, 0.06, 0.12, 0.04)
	k.block(0, 0.12, 0, w, h, 0.05)
	k.slot(1).block(0, 0.12 + 0.02, 0.026, w - 0.04, h - 0.04, 0.002)
	return HZPresets3D.made_of(k, ["glass/tinted"])


static func counter(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := r.number("height")
	var d := r.number("depth")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0.1, 0, w, h - 0.14, d - 0.03)
	var doors := maxi(1, HZPresets3D.jround(w / 0.5))
	for j in doors:
		k.block(-w / 2 + w * (j + 0.5) / doors, 0.13, d / 2 - 0.015, w / doors - 0.01, h - 0.2, 0.02)
	k.slot(1).block(0, h - 0.04, 0, w + 0.02, 0.04, d)
	k.slot(2).block(0, 0, 0, w, 0.1, d - 0.08)
	if r.flag("sink"):
		k.slot(3).block(w * 0.2, h - 0.005, 0, 0.5, 0.01, d * 0.6) \
			.rod(_v(w * 0.2, h, -d * 0.35), _v(w * 0.2, h + 0.3, -d * 0.35), 0.015, 0.015, 12) \
			.rod(_v(w * 0.2, h + 0.3, -d * 0.35), _v(w * 0.2, h + 0.3, -d * 0.15), 0.015, 0.015, 12)
	return HZPresets3D.made_of(k, ["stone/granite", "plastic/black", "metal/chrome"])


# ---------------------------------------------------------------------------------------------- small things

static func cup(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var rad := r.number("radius")
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.mesh(HZPresets3D.tube(rad, rad * 0.1, h, 32), _v(0, h / 2, 0), Quaternion.IDENTITY, Vector3.ONE).cylinder(0, 0, 0, rad * 0.95, rad * 0.12, 32)
	k.ring(rad * 1.05, h * 0.55, 0, h * 0.22, rad * 0.18, HZPresets3D.qaa(1, 0, 0, 90))
	return HZPresets3D.made_of(k)


static func bottle(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var rad := r.number("radius")
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, rad, h * 0.6, 24).cone(0, h * 0.6, 0, rad, rad * 0.35, h * 0.15, 24).cylinder(0, h * 0.75, 0, rad * 0.35, h * 0.25, 16)
	k.slot(1).cylinder(0, h * 0.2, 0, rad * 1.01, h * 0.25, 24)
	return HZPresets3D.made_of(k, ["paper"])


static func book(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var h := r.number("height")
	var t := r.number("thickness")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, w, 0.004, h).block(0, t - 0.004, 0, w, 0.004, h).block(-w / 2 + 0.002, 0, 0, 0.004, t, h)
	k.slot(1).block(0.003, 0.004, 0, w - 0.012, t - 0.008, h - 0.01)
	return HZPresets3D.made_of(k, ["paper"])


static func crate(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var e := s * 0.08
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, s - 0.01, s - 0.01, s - 0.01)
	k.slot(1)
	for x in [-1, 1]:
		for z in [-1, 1]:
			k.block(x * (s / 2 - e / 2), 0, z * (s / 2 - e / 2), e + 0.004, s, e + 0.004)
	for y in 2:
		for x in [-1, 1]:
			k.block(x * (s / 2 - e / 2), y * (s - e), 0, e + 0.004, e, s)
			k.block(0, y * (s - e), x * (s / 2 - e / 2), s, e, e + 0.004)
	return HZPresets3D.made_of(k, ["wood/dark"])


static func barrel(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var rad := r.number("radius")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, rad * 0.85, rad, h / 2, 24).cone(0, h / 2, 0, rad, rad * 0.85, h / 2, 24)
	k.slot(1)
	for y in [0.08, 0.3, 0.7, 0.92]:
		var rr: float = rad * (0.85 + 0.3 * y) if y < 0.5 else rad * (0.85 + 0.3 * (1 - y))
		k.mesh(HZPresets3D.tube(rr + 0.006, 0.008, 0.03, 24), _v(0, h * y, 0), Quaternion.IDENTITY, Vector3.ONE)
	return HZPresets3D.made_of(k, ["metal/iron"])


static func key(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var k := HZPresets3D.Kit.new()
	k.ring(0, l * 0.85, 0, l * 0.13, l * 0.06, HZPresets3D.qaa(1, 0, 0, 90))
	k.box(0, l * 0.38, 0, l * 0.06, l * 0.6, l * 0.04)
	k.box(l * 0.06, l * 0.15, 0, l * 0.1, l * 0.06, l * 0.04).box(l * 0.05, l * 0.28, 0, l * 0.08, l * 0.05, l * 0.04)
	return HZPresets3D.made_of(k)


static func chest(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var d := r.number("depth")
	var h := r.number("height")
	var body := h * 0.62
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, w, body, d)
	k.slot(1).block(-w / 2 + 0.03, 0, 0, 0.03, body + 0.002, d + 0.01).block(w / 2 - 0.03, 0, 0, 0.03, body + 0.002, d + 0.01).box(0, body * 0.85, d / 2 + 0.01, 0.08, 0.1, 0.02)
	var m := HZPresets3D.made_of(k, ["metal/iron"])
	var lid := HZPresets3D.Kit.new()
	var lh := h - body
	lid.mesh(HZPresets3D.prim_cylinder(1, 0.5, 24), _v(0, 0, d / 2), HZPresets3D.qaa(0, 0, 1, 90), _v(lh, w, d / 2))
	lid.slot(1).block(-w / 2 + 0.03, 0, d / 2, 0.032, lh + 0.004, d + 0.012).block(w / 2 - 0.03, 0, d / 2, 0.032, lh + 0.004, d + 0.012)
	var p := HZPresets3D.Part.new()
	p.key = "lid"
	p.name = "Lid"
	p.position = _v(0, body, -d / 2)
	p.mesh = lid.made_mesh()
	p.material = "wood/planks"
	p.hinge = true
	p.hinge_axis = Vector3(1, 0, 0)
	p.hinge_angle = -100
	p.slot_looks.append("metal/iron")
	m.parts.append(p)
	return m


static func sword(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var l := r.number("length")
	var k := HZPresets3D.Kit.new()
	k.box(0, l * 0.2 + l * 0.4, 0, l * 0.05, l * 0.8, l * 0.008).cone(0, l, 0, l * 0.025, 0, l * 0.05, 4)
	k.slot(1).box(0, l * 0.2, 0, l * 0.22, l * 0.025, l * 0.04).ball(0, 0, 0, l * 0.03, 1, 1, 1, 12)
	k.slot(2).cylinder(0, 0.01, 0, l * 0.018, l * 0.18, 12)
	return HZPresets3D.made_of(k, ["metal/brass", "fabric/leather"])


static func shield(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var k := HZPresets3D.Kit.new()
	var face := HZPresets3D.qaa(1, 0, 0, 90)
	if r.is_choice("shape", "round"):
		k.mesh(HZPresets3D.prim_cylinder(s / 2, 0.015, 40), _v(0, s / 2, 0), face, Vector3.ONE)
		k.slot(1).mesh(HZPresets3D.tube(s / 2 + 0.01, 0.025, 0.04, 40), _v(0, s / 2, 0), face, Vector3.ONE).ball(0, s / 2, 0.03, s * 0.08, 1, 1, 0.5, 16)
	else:
		var pt := []
		for i in 24:
			var a := PI * 2 * i / 24
			var x := sin(a) * s / 2
			var y := cos(a) * s / 2
			if y < 0:
				x *= (1 + y / (s / 2)) * 0.9 + 0.1
			else:
				y = minf(y, s * 0.35)
			pt.append(Vector2(x, y))
		k.mesh(HZPresets3D.extrude(pt, 0.03), _v(0, s / 2, 0), Quaternion.IDENTITY, Vector3.ONE)
		k.slot(1).ball(0, s / 2, 0.02, s * 0.07, 1, 1, 0.5, 16)
	return HZPresets3D.made_of(k, ["metal/iron"])


static func staff(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, 0.018, 0.024, h, 12)
	k.slot(1).mesh(HZPresets3D.gem(0.05, 0.08, 8), _v(0, h + 0.05, 0), HZPresets3D.qaa(1, 0, 0, 180), Vector3.ONE)
	return HZPresets3D.made_of(k, ["glow/blue"])


static func flag(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var w := r.number("width")
	var fh := w * 0.66
	var b := HZPresets3D.Builder.new()
	var seg := 16
	var q := []
	for i in seg + 1:
		var x := w * i / seg
		var z := sin(PI * 1.5 * i / seg) * w * 0.08 * i / seg
		q.append([b.vertex(x + 0.03, h - 0.05, z, 0, 0, 1, float(i) / seg, 0), b.vertex(x + 0.03, h - 0.05 - fh, z, 0, 0, 1, float(i) / seg, 1)])
	for i in seg:
		b.quadf(q[i][0], q[i + 1][0], q[i + 1][1], q[i][1], 0, 0, 1)
	b.slot = 1
	b.add(HZPresets3D.prim_cylinder(0.025, h / 2, 12), _v(0, h / 2, 0), Quaternion.IDENTITY, Vector3.ONE)
	b.add(HZPresets3D.prim_sphere(0.04, 12, 6), _v(0, h, 0), Quaternion.IDENTITY, Vector3.ONE)
	var m := HZPresets3D.Made.new(b.smoothed())
	m.slot_looks.append("metal/silver")
	return m


static func sign(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var w := r.number("width")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, 0.07, h, 0.07).block(0, h - w * 0.55 - 0.05, 0.05, w, w * 0.5, 0.03)
	return HZPresets3D.made_of(k)


static func flowerpot(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, s * 0.35, s * 0.5, s * 0.8, 24)
	k.slot(1).cylinder(0, s * 0.7, 0, s * 0.45, s * 0.06, 24)
	k.slot(2).mesh(HZPresets3D.lump(r.seed, s * 0.5, 0.35, 2, 1, 0.9, 1), _v(0, s * 1.25, 0), Quaternion.IDENTITY, Vector3.ONE)
	return HZPresets3D.made_of(k, ["ground/dirt", "nature/leaves"])


static func candle(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, 0.012 + h * 0.05, h, 16)
	k.slot(1).ball(0, h + 0.02, 0, 0.008, 1, 2.2, 1, 10)
	var m := HZPresets3D.made_of(k, ["glow/warm"])
	m.light("light", "", _v(0, h + 0.05, 0), r.number("brightness"), 0xFFC070)
	return m


# ---------------------------------------------------------------------------------------------- nature

static func tree(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var kind := r.text("kind")
	var h := r.number("height")
	var crown := r.number("crown")
	var rng := HZPresets3D.Rng.new(r.seed)
	var k := HZPresets3D.Kit.new()
	var trunk_r := h * 0.035
	match kind:
		"conifer":
			k.cone(0, 0, 0, trunk_r, trunk_r * 0.3, h * 0.95, 10)
			k.slot(1)
			var layers := 4 + rng.next_int(3)
			for i in layers:
				var y := h * (0.2 + 0.7 * i / layers)
				var rad := h * 0.28 * crown * (1 - 0.75 * i / layers) * rng.range(0.85, 1.1)
				k.cone(rng.range(-0.05, 0.05) * h * 0.1, y, 0, rad, 0, h * 0.35, 12)
			return HZPresets3D.made_of(k, ["nature/pine"])
		"palm":
			var at := Vector3.ZERO
			var lean := rng.range(0.05, 0.18)
			var dir := rng.range(0, PI * 2)
			var seg := 8
			for i in seg:
				var t := float(i + 1) / seg
				var next := _v(sin(dir) * lean * h * t * t, h * t, cos(dir) * lean * h * t * t)
				k.rod(at, next, trunk_r * (1.1 - 0.4 * t + 0.4 / seg), trunk_r * (1.1 - 0.4 * t), 8)
				at = next
			k.slot(1)
			var fronds := 7 + rng.next_int(3)
			for f in fronds:
				var a := PI * 2 * f / fronds + rng.range(-0.2, 0.2)
				_frond(k.b, at, sin(a), cos(a), h * 0.38 * crown, h * 0.09 * crown, rng)
			return HZPresets3D.made_of(k, ["nature/palm"])
		"bare":
			_branch(k, Vector3.ZERO, Vector3(0, 1, 0), h * 0.45, trunk_r, 4, rng)
			return HZPresets3D.made_of(k)
	# broadleaf
	var top := h * 0.55
	k.rod(Vector3.ZERO, _v(rng.range(-0.1, 0.1), top, rng.range(-0.1, 0.1)), trunk_r * 1.2, trunk_r * 0.7, 10)
	var limbs := 3 + rng.next_int(3)
	for i in limbs:
		var a := PI * 2 * i / limbs + rng.range(0, 1)
		var len := h * 0.25
		k.rod(_v(0, top * 0.8, 0), _v(sin(a) * len * 0.7, top + len * 0.5, cos(a) * len * 0.7), trunk_r * 0.5, trunk_r * 0.2, 8)
	k.slot(1)
	var blobs := 4 + rng.next_int(4)
	var cr := h * 0.27 * crown
	k.mesh(HZPresets3D.lump(r.seed, cr, 0.3, 2, 1, 0.85, 1), _v(0, top + cr * 0.7, 0), Quaternion.IDENTITY, Vector3.ONE)
	for i in blobs:
		var a := rng.range(0, PI * 2)
		var d := cr * rng.range(0.4, 0.75)
		var rr := cr * rng.range(0.45, 0.7)
		k.mesh(HZPresets3D.lump(r.seed + i + 1, rr, 0.3, 2, 1, 0.85, 1), _v(sin(a) * d, top + cr * rng.range(0.3, 1.1), cos(a) * d), Quaternion.IDENTITY, Vector3.ONE)
	return HZPresets3D.made_of(k, ["nature/leaves"])


## a bare tree's branches: each splits in two or three, thinner, depth times
static func _branch(k: HZPresets3D.Kit, from: Vector3, way: Vector3, len: float, r: float, depth: int, rng: HZPresets3D.Rng) -> void:
	var to := from + way * len
	k.rod(from, to, r, r * 0.65, 8 if depth > 2 else 5)
	if depth == 0:
		return
	var n := 2 + rng.next_int(2)
	for i in n:
		var w := _v(way.x + rng.range(-0.8, 0.8), way.y + rng.range(0.1, 0.6), way.z + rng.range(-0.8, 0.8))
		var l := sqrt(w.x * w.x + w.y * w.y + w.z * w.z)
		w /= l
		_branch(k, to, w, len * rng.range(0.55, 0.75), r * 0.62, depth - 1, rng)


## a palm leaf: a strip arching out and down, a little wider in the middle
static func _frond(b: HZPresets3D.Builder, at: Vector3, dx: float, dz: float, len: float, width: float, rng: HZPresets3D.Rng) -> void:
	var seg := 8
	var prev_l := -1
	var prev_r := -1
	var droop := rng.range(0.6, 1.1)
	for i in seg + 1:
		var t := float(i) / seg
		var x := at.x + dx * len * t
		var z := at.z + dz * len * t
		var y := at.y + len * (0.35 * t - droop * t * t * 0.7)
		var hw := width * sin(PI * minf(1, t * 1.1)) * 0.5 + 0.01
		var sx := -dz * hw
		var sz := dx * hw
		var li := b.vertex(x + sx, y, z + sz, 0, 1, 0, 0, t)
		var ri := b.vertex(x - sx, y, z - sz, 0, 1, 0, 1, t)
		if prev_l >= 0:
			b.quadf(prev_l, prev_r, ri, li, 0, 1, 0)
		prev_l = li
		prev_r = ri


static func grass(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var n := r.integer("blades")
	var rng := HZPresets3D.Rng.new(r.seed)
	var b := HZPresets3D.Builder.new()
	for i in n:
		var a := rng.range(0, PI * 2)
		var d := rng.range(0, h * 0.25)
		var x := sin(a) * d
		var z := cos(a) * d
		var bh := h * rng.range(0.6, 1.1)
		var bend := rng.range(0.1, 0.35) * bh
		var w := h * 0.04
		var ox := sin(a) * bend
		var oz := cos(a) * bend
		var sx := cos(a) * w
		var sz := -sin(a) * w
		var p0 := b.vertex(x - sx, 0, z - sz, 0, 1, 0, 0, 1)
		var p1 := b.vertex(x + sx, 0, z + sz, 0, 1, 0, 1, 1)
		var p2 := b.vertex(x + ox * 0.4 + sx * 0.6, bh * 0.55, z + oz * 0.4 + sz * 0.6, 0, 1, 0, 1, 0.5)
		var p3 := b.vertex(x + ox * 0.4 - sx * 0.6, bh * 0.55, z + oz * 0.4 - sz * 0.6, 0, 1, 0, 0, 0.5)
		var p4 := b.vertex(x + ox, bh, z + oz, 0, 1, 0, 0.5, 0)
		b.quadf(p0, p1, p2, p3, sin(a), 0.3, cos(a))
		b.facing(p3, p2, p4, sin(a), 0.3, cos(a))
	return HZPresets3D.Made.new(b.made_mesh())


static func flower(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var petals := r.integer("petals")
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, h * 0.015, h, 8)
	k.mesh(HZPresets3D.prim_sphere(1, 8, 4), _v(h * 0.08, h * 0.35, 0), HZPresets3D.qaa(0, 0, 1, -50), _v(h * 0.03, h * 0.1, h * 0.012))
	k.slot(1)
	for p in petals:
		var a := PI * 2 * p / petals
		k.mesh(HZPresets3D.prim_sphere(1, 10, 5), _v(sin(a) * h * 0.09, h, cos(a) * h * 0.09), HZPresets3D.from_y(sin(a) * 0.9, 0.45, cos(a) * 0.9), _v(h * 0.06, h * 0.1, h * 0.015))
	k.slot(2).ball(0, h + h * 0.01, 0, h * 0.04, 1, 0.6, 1, 10)
	return HZPresets3D.made_of(k, ["nature/petals-" + r.text("color"), "plastic/yellow"])


static func rock(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var flat := r.number("flat")
	var rng := HZPresets3D.Rng.new(r.seed)
	var m := HZPresets3D.lump(r.seed, s / 2, r.number("bumpy"), 3, rng.range(0.8, 1.2), flat, rng.range(0.8, 1.2))
	var low: float = m.bounds()[1]
	var k := HZPresets3D.Kit.new().mesh(m, _v(0, -low - s * 0.05, 0), HZPresets3D.qaa(0, 1, 0, rng.range(0, 360)), Vector3.ONE)
	return HZPresets3D.made_of(k)


static func mushroom(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, h * 0.14, h * 0.1, h * 0.8, 12)
	k.slot(1).mesh(HZPresets3D.hemisphere(h * 0.4, 20), _v(0, h * 0.8 + h * 0.1, 0), Quaternion.IDENTITY, _v(1, 0.9, 1))
	return HZPresets3D.made_of(k, ["nature/mushroom"])


static func cloud(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var s := r.number("size")
	var n := r.integer("puffs")
	var rng := HZPresets3D.Rng.new(r.seed)
	var k := HZPresets3D.Kit.new()
	for i in n:
		var x := rng.range(-0.5, 0.5) * s
		var z := rng.range(-0.2, 0.2) * s
		var rr := s * rng.range(0.15, 0.3)
		k.mesh(HZPresets3D.lump(r.seed + i, rr, 0.15, 2, 1, 0.7, 1), _v(x, rr * 0.5, z), Quaternion.IDENTITY, Vector3.ONE)
	return HZPresets3D.made_of(k)


# ---------------------------------------------------------------------------------------------- the town

static func streetlight(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, 0.09, 0.06, h, 12).rod(_v(0, h, 0), _v(0, h + 0.15, 0.6), 0.04, 0.04, 10)
	k.box(0, h + 0.12, 0.75, 0.2, 0.08, 0.4)
	k.slot(1).box(0, h + 0.075, 0.75, 0.16, 0.01, 0.32)
	var m := HZPresets3D.made_of(k, ["glow/warm"])
	m.light("light", "", _v(0, h, 0.75), r.number("brightness"), 0xFFD8A0)
	return m


static func trafficlight(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var lit := r.text("lit")
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, 0.07, h, 12).block(0, h, 0.1, 0.32, 0.95, 0.25)
	var colours := ["red", "yellow", "green"]
	for i in 3:
		k.slot(1 if colours[i] == lit else 2).mesh(HZPresets3D.prim_cylinder(0.1, 0.01, 20), _v(0, h + 0.78 - 0.3 * i, 0.23), HZPresets3D.qaa(1, 0, 0, 90), Vector3.ONE)
	var on := "light/tail" if lit == "red" else ("glow/warm" if lit == "yellow" else "glow/green")
	return HZPresets3D.made_of(k, [on, "plastic/black"])


static func bench(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var w := r.number("width")
	var k := HZPresets3D.Kit.new()
	for i in 3:
		k.block(0, 0.42, -0.15 + i * 0.13, w, 0.03, 0.1)
	for i in 2:
		k.box(0, 0.6 + i * 0.15, -0.25, w, 0.1, 0.03)
	k.slot(1)
	for x in [-1, 1]:
		k.block(x * (w / 2 - 0.1), 0, -0.02, 0.05, 0.42, 0.45)
		k.block(x * (w / 2 - 0.1), 0.42, -0.27, 0.05, 0.45, 0.04)
	return HZPresets3D.made_of(k, ["metal/iron"])


static func mailbox(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, 0.2, h * 0.85, 24).mesh(HZPresets3D.hemisphere(0.2, 24), _v(0, h * 0.85 + 0.05, 0), Quaternion.IDENTITY, Vector3.ONE)
	k.slot(1).box(0, h * 0.7, 0.19, 0.2, 0.025, 0.03)
	return HZPresets3D.made_of(k, ["plastic/black"])


static func vending(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.block(0, 0, 0, 0.9, h, 0.75)
	k.slot(1).block(-0.1, h * 0.35, 0.376, 0.55, h * 0.55, 0.005)
	k.slot(2).block(0.3, h * 0.45, 0.38, 0.12, 0.2, 0.01).block(-0.1, 0.12, 0.38, 0.5, 0.15, 0.01)
	return HZPresets3D.made_of(k, ["glow/white", "plastic/black"])


static func hydrant(_r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var k := HZPresets3D.Kit.new()
	k.cylinder(0, 0, 0, 0.13, 0.08, 20).cylinder(0, 0.08, 0, 0.1, 0.5, 20).mesh(HZPresets3D.hemisphere(0.11, 20), _v(0, 0.6, 0), Quaternion.IDENTITY, Vector3.ONE)
	for x in [-1, 1]:
		k.rod(_v(0, 0.4, 0), _v(x * 0.17, 0.4, 0), 0.04, 0.04, 12)
	k.rod(_v(0, 0.4, 0), _v(0, 0.4, 0.17), 0.05, 0.05, 12)
	return HZPresets3D.made_of(k)


static func pole(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var h := r.number("height")
	var k := HZPresets3D.Kit.new()
	k.cone(0, 0, 0, 0.17, 0.11, h, 14)
	k.slot(1).box(0, h - 0.5, 0, 1.8, 0.1, 0.1)
	for x in [-1, 0, 1]:
		k.slot(2).cylinder(x * 0.7, h - 0.45, 0, 0.04, 0.12, 10)
	return HZPresets3D.made_of(k, ["metal/iron", "ceramic"])


# ---------------------------------------------------------------------------------------------- the lathe (Author3D)

## A vase's profile: out and up the outside, back down the inside to the floor
const VASE := "0,0;0.12,0;0.18,0.08;0.2,0.2;0.15,0.36;0.09,0.46;0.1,0.55;0.085,0.55;0.075,0.46;0.135,0.36;0.185,0.2;0.165,0.09;0.11,0.025;0,0.025"


static func lathe_preset(r: HZPresets3D.Recipe) -> HZPresets3D.Made:
	var pts := []
	for p in r.points("profile"):
		# (Recipe3D.points: x,y is x,0,y; the lathe takes x and the last number)
		pts.append(Vector2(maxf(0, p.x), p.z))
	return HZPresets3D.Made.new(_lathe(pts, r.integer("segments"), r.flag("caps"), r.flag("smooth")))


## an outline turned round the vertical axis (profile: x the radius, y the height)
static func lathe(profile: Array, seg: int) -> HZPresets3D.HMesh:
	return _lathe(profile, seg, true, true)


static func _lathe(profile: Array, seg: int, caps: bool, smooth: bool) -> HZPresets3D.HMesh:
	var pts := []
	for q in profile:
		if pts.is_empty() or (pts[pts.size() - 1] as Vector2).distance_to(q) > 1e-6:
			pts.append(q)
	if pts.size() < 2:
		pts.clear()
		for g in VASE.split(";"):
			var c := g.split(",")
			pts.append(Vector2(c[0].to_float(), c[1].to_float()))
	var loop := pts.duplicate()
	if caps and loop[0].x > 1e-5:
		loop.insert(0, Vector2(0, loop[0].y))
	if caps and loop[loop.size() - 1].x > 1e-5:
		loop.append(Vector2(0, loop[loop.size() - 1].y))
	var area := 0.0
	for i in loop.size():
		var a: Vector2 = loop[i]
		var b: Vector2 = loop[(i + 1) % loop.size()]
		area += a.x * b.y - b.x * a.y
	if area < 0:
		loop.reverse()
	var n := loop.size()
	var sn := []
	var total := 0.0
	var along := PackedFloat64Array()
	along.resize(n)
	for i in n - 1:
		var d: Vector2 = loop[i + 1] - loop[i]
		var l := d.length()
		sn.append(Vector2(d.y / l, -d.x / l) if l > 0 else Vector2(1, 0))
		total += l
		along[i + 1] = total
	var bd := HZPresets3D.Builder.new()
	for i in n - 1:
		var a: Vector2 = loop[i]
		var c: Vector2 = loop[i + 1]
		if a.x < 1e-6 and c.x < 1e-6:
			continue
		var na := _normal_at(sn, i, true, smooth)
		var nc := _normal_at(sn, i, false, smooth)
		var ra := bd.vertex_count()
		_lathe_ring(bd, a, na, seg, along[i] / total if total > 0 else 0.0)
		var rc := bd.vertex_count()
		_lathe_ring(bd, c, nc, seg, along[i + 1] / total if total > 0 else 1.0)
		for k in seg:
			var mid := (a.x + c.x) / 2
			var mx := mid * cos(PI * 2 * (k + 0.5) / seg)
			var mz := mid * sin(PI * 2 * (k + 0.5) / seg)
			var fx: float = sn[i].x * mx / maxf(1e-6, mid)
			var fz: float = sn[i].x * mz / maxf(1e-6, mid)
			var fy: float = sn[i].y
			if a.x < 1e-6:
				bd.facing(ra + k, rc + k + 1, rc + k, fx, fy, fz)
			elif c.x < 1e-6:
				bd.facing(ra + k, ra + k + 1, rc + k, fx, fy, fz)
			else:
				bd.quadf(ra + k, ra + k + 1, rc + k + 1, rc + k, fx, fy, fz)
	return bd.made_mesh()


static func _lathe_ring(b: HZPresets3D.Builder, p: Vector2, nrm: Vector2, seg: int, v: float) -> void:
	for k in seg + 1:
		var t := PI * 2 * k / seg
		var c := cos(t)
		var s := sin(t)
		b.vertex(p.x * c, p.y, p.x * s, nrm.x * c, nrm.y, nrm.x * s, float(k) / seg, 1 - v)


static func _normal_at(sn: Array, i: int, start: bool, smooth: bool) -> Vector2:
	var own: Vector2 = sn[i]
	var j := i - 1 if start else i + 1
	if not smooth or j < 0 or j >= sn.size():
		return own
	var o: Vector2 = sn[j]
	if own.x * o.x + own.y * o.y < cos(deg_to_rad(40)):
		return own
	var s := own + o
	var l := s.length()
	return s / l if l > 0 else own
