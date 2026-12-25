import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What the IDE's "Running Objects" pane reads and changes while the game runs (SAVE-INSPECT-SPEC-ja.md §5.1): the card's
 * objects (the card and its background, their parts, sprites - the spawned ones in a group per template - and the 3D space's
 * nodes), a chosen object's properties read on the script thread between the game's steps (as a script reads them: the
 * same words), a property or a global variable set there before the next step, and the object under a point of the card.
 */
final class RunningObjects {
	private RunningObjects() {}

	/** The pane's rows of the card: what each holds */
	static final class Group {
		final String label; final List<OObject> objects;
		Group(String label, List<OObject> objects) { this.label = label; this.objects = objects; }
	}

	/** The card's objects in groups: "Card", "Background", "Sprites", "Spawned: <template>" (one each), "Tile Layers", "3D" */
	static List<Group> groups(OCard cd) {
		List<Group> out = new ArrayList<>();
		if (cd == null) return out;
		List<OObject> card = new ArrayList<>();
		card.add(cd);
		card.addAll(cd.partsList);
		out.add(new Group("Card", card));
		if (cd.bg != null) {
			List<OObject> bg = new ArrayList<>();
			bg.add(cd.bg);
			bg.addAll(cd.bg.partsList);
			out.add(new Group("Background", bg));
		}
		List<OObject> own = new ArrayList<>();
		Map<String, List<OObject>> spawned = new LinkedHashMap<>();
		for (OSprite s : SpriteLayer.shown(cd)) {
			if (!s.spawned) { own.add(s); continue; }
			OBehavior t = OBehavior.of(s);
			spawned.computeIfAbsent(t == null ? "" : t.name, k -> new ArrayList<>()).add(s);
		}
		if (!own.isEmpty()) out.add(new Group("Sprites", own));
		for (Map.Entry<String, List<OObject>> e : spawned.entrySet()) out.add(new Group("Spawned: " + e.getKey(), e.getValue()));
		List<OTileLayer> tiles = TileLayers.shown(cd);
		if (!tiles.isEmpty()) out.add(new Group("Tile Layers", new ArrayList<>(tiles)));
		List<OEmitter> ems = Emitters.shown(cd); // (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4: each with its particle count)
		if (!ems.isEmpty()) out.add(new Group("Emitters", new ArrayList<>(ems)));
		Scene3DPart world = Scene3DWorld.shown(cd);
		if (world != null && !world.shownNodes().isEmpty()) out.add(new Group("3D", new ArrayList<>(world.shownNodes())));
		return out;
	}

	/** The properties the pane follows for an object (its kind's, then its custom ones) */
	static List<String> propertyNames(OObject o) {
		List<String> out = new ArrayList<>();
		if (o instanceof OSprite) out.addAll(List.of("name", "id", "loc", "velocity", "walking", "rotation", "scale", "opacity", "visible", "depth", "animation", "frame", "group", "spawned", "template"));
		else if (o instanceof ONode3D n && n.kind == ONode3D.EMITTER) out.addAll(List.of("name", "id", "position", "particleCount", "emitting", "emitRate", "preset", "visible"));
		else if (o instanceof ONode3D) out.addAll(List.of("name", "id", "position", "rotation", "scale", "visible"));
		else if (o instanceof OTileLayer) out.addAll(List.of("name", "id", "tileset", "size", "origin", "depth", "visible", "opacity", "tileCount"));
		else if (o instanceof OEmitter) out.addAll(List.of("name", "id", "loc", "particleCount", "emitting", "emitRate", "preset", "depth", "visible"));
		else if (o instanceof OTileCell) out.addAll(List.of("tile", "type", "solid", "platform", "rect"));
		else if (o instanceof OButton) out.addAll(List.of("name", "id", "loc", "rect", "visible", "hilite", "icon", "enabled"));
		else if (o instanceof OField) out.addAll(List.of("name", "id", "loc", "rect", "visible", "lockText"));
		else if (o instanceof OShape) out.addAll(List.of("name", "id", "loc", "rect", "visible"));
		else if (o instanceof OCard) out.addAll(List.of("name", "id", "number"));
		else if (o instanceof OBackground) out.addAll(List.of("name", "id"));
		else out.addAll(List.of("name", "id"));
		// its state machine (STATE-MACHINE-SPEC-ja.md §8): a value typed in sets it as a script does (exitState, enterState)
		if (o != null && o.stateRec != null && TTalk.spritesOn()) out.addAll(List.of("state", "stateTime", "previousState", "stateSpeed", "stateTimeout"));
		if (o != null && o.userProps != null) for (String k : o.userProps.keySet()) if (!k.startsWith("hz")) out.add(k);
		return out;
	}

	/** Whether the object is still on the card (a spawned sprite deleted, a part deleted) */
	static boolean alive(OObject o) {
		if (o instanceof OSprite s) return SpriteLayer.alive(s);
		if (o instanceof ONode3D n) { Scene3DPart p = n.part(); return p != null && p.nodes.contains(n); }
		if (o instanceof OTileLayer l) return l.owner() != null && l.owner().tileLayers.contains(l);
		if (o instanceof OEmitter e) return e.owner() != null && e.owner().emitters.contains(e);
		if (o instanceof OTileCell c) return alive(c.layer) && c.c1 < c.layer.cols && c.r1 < c.layer.rows;
		if (o instanceof OCard || o instanceof OBackground) return true;
		OObject parent = o == null ? null : o.parent;
		if (o instanceof OShape && parent instanceof OCardBase cb) { java.util.List<OShape> shapes = cb.shapeList; return shapes != null && shapes.contains(o); }
		return parent instanceof OCardBase cb && cb.partsList.contains(o);
	}

	/** Another object made from the same template as a deleted spawned sprite, or null */
	static OObject sameTemplate(OObject gone, OCard cd) {
		if (!(gone instanceof OSprite s) || cd == null) return null;
		OBehavior t = OBehavior.of(s);
		for (OSprite o : SpriteLayer.shown(cd)) if (o != s && o.spawned && SpriteLayer.alive(o) && OBehavior.of(o) == t) return o;
		return null;
	}

	/** The properties' values, read on the script thread between the steps; then given to {@code done} (on the script thread) */
	static void read(OObject o, List<String> names, Consumer<String[]> done) {
		TTalk.runOnScriptThread(() -> done.accept(readNow(o, names)));
	}
	/** The same, now (the script thread, or a test); the name is the short name (as it is typed in) */
	static String[] readNow(OObject o, List<String> names) {
		String[] out = new String[names.size()];
		if (!alive(o)) return out;
		OStack st = HZ.stack();
		OObject at = st == null ? o : st.curCard;
		String ref = o.getLongId();
		for (int i = 0; i < out.length; i++) {
			try { out[i] = TTalk.evaluateExternalExpression("the " + (names.get(i).equals("name") ? "short name" : names.get(i)) + " of " + ref, at); }
			catch (xTalkException | RuntimeException e) { out[i] = null; }
		}
		return out;
	}

	/** Sets a property before the next step; {@code done} gets "" or the error (on the script thread) */
	static void set(OObject o, String property, String value, Consumer<String> done) {
		TTalk.runOnScriptThread(() -> {
			String r = setNow(o, property, value);
			if (done != null) done.accept(r);
		});
	}
	static String setNow(OObject o, String property, String value) {
		if (!alive(o)) return "It is gone";
		if (!property.matches("[A-Za-z][A-Za-z0-9_]*")) return "No such property";
		try { TTalk.doScriptforMenu("set the " + property + " of " + o.getLongId() + " to " + literal(value)); return ""; }
		catch (xTalkException | RuntimeException e) { return e.getMessage() == null ? "Cannot set it" : e.getMessage(); }
	}

	/** A value as HyperTalk writes it: a number or a list of numbers as it is, else a quoted string */
	static String literal(String v) {
		if (v == null) return "empty";
		if (v.matches("-?[0-9.]+(\\s*,\\s*-?[0-9.]+)*") || v.equals("true") || v.equals("false")) return v.contains(",") ? "\"" + v + "\"" : v;
		StringBuilder b = new StringBuilder("\"");
		for (char c : v.toCharArray()) {
			if (c == '"') b.append("\" & quote & \"");
			else if (c == '\n') b.append("\" & return & \"");
			else b.append(c);
		}
		return b.append('"').toString();
	}

	/** The global variables: {name, value} */
	static List<String[]> globals() {
		List<String[]> out = new ArrayList<>();
		MemoryData g = TTalk.globalData;
		if (g == null) return out;
		synchronized (g) {
			for (int i = 0; i < g.nameList.size(); i++) out.add(new String[]{g.nameList.get(i), String.valueOf(g.valueList.get(i))});
		}
		return out;
	}
	/** A global variable set before the next step */
	static void setGlobal(String name, String value) {
		TTalk.runOnScriptThread(() -> {
			MemoryData g = TTalk.globalData;
			String key = name.toLowerCase(java.util.Locale.ROOT);
			for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equals(key)) { g.valueList.set(i, value); return; }
		});
	}

	/** The object under a point of the card (card coordinates): a sprite, else the frontmost part shown, else the card */
	static OObject at(OCard cd, double x, double y) {
		if (cd == null) return null;
		OSprite s = SpriteLayer.at(cd, x, y);
		if (s == null) s = topSprite(cd, x, y);
		if (s != null) return s;
		List<OObject> order = cd.stacking();
		for (int i = order.size() - 1; i >= 0; i--) {
			OObject o = order.get(i);
			if (!(o instanceof OButton || o instanceof OField || o instanceof OShape) || !o.isShown()) continue;
			if (x >= o.left && x < o.left + o.width && y >= o.top && y < o.top + o.height) return o;
		}
		// a tile there: its cell (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5: the cell's values seen and changed while played)
		double sx = x / cd.spriteZoom + cd.spriteScrollX, sy = y / cd.spriteZoom + cd.spriteScrollY;
		OTileLayer l = TileLayers.layerAt(cd, sx, sy);
		if (l != null) { int[] c = TileLayers.cellAt(l, sx, sy); return new OTileCell(l, c[0], c[1], c[0], c[1]); }
		return cd;
	}
	/** (a sprite that takes no clicks is still picked here) */
	private static OSprite topSprite(OCard cd, double x, double y) {
		List<OSprite> shown = SpriteLayer.shown(cd);
		for (int i = shown.size() - 1; i >= 0; i--) {
			OSprite s = shown.get(i);
			if (!s.getVisible()) continue;
			double w = s.width() / 2, h = s.height() / 2, sx = x / cd.spriteZoom + cd.spriteScrollX, sy = y / cd.spriteZoom + cd.spriteScrollY;
			if (sx >= s.x - w && sx < s.x + w && sy >= s.y - h && sy < s.y + h) return s;
		}
		return null;
	}

	/** Where an object is on the card (card coordinates): {left, top, width, height}, or null */
	static double[] bounds(OObject o) {
		if (!alive(o)) return null;
		if (o instanceof OSprite s) {
			OCard cd = s.stack() == null ? null : s.stack().curCard;
			double z = cd == null ? 1 : cd.spriteZoom, sx = cd == null ? 0 : cd.spriteScrollX, sy = cd == null ? 0 : cd.spriteScrollY;
			return new double[]{(s.x - s.width() / 2 - sx) * z, (s.y - s.height() / 2 - sy) * z, s.width() * z, s.height() * z};
		}
		if (o instanceof OButton || o instanceof OField || o instanceof OShape) return new double[]{o.left, o.top, o.width, o.height};
		if (o instanceof OTileCell c && c.layer.stack() != null && c.layer.stack().curCard != null) {
			OCard cd = c.layer.stack().curCard;
			double[] a = TileLayers.cellRect(c.layer, c.c0, c.r0), b = TileLayers.cellRect(c.layer, c.c1, c.r1);
			double z = cd.spriteZoom;
			return new double[]{(a[0] - cd.spriteScrollX) * z, (a[1] - cd.spriteScrollY) * z, (b[2] - a[0]) * z, (b[3] - a[1]) * z};
		}
		return null;
	}
}
