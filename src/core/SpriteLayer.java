import java.util.ArrayList;
import java.util.List;

/**
 * The sprite layer of the card shown (SPRITE-GAMELOOP-SPEC-ja.md §3.2-3.5): the card's and its background's sprites drawn
 * together in one layer, by depth (the background's under the card's at the same depth, then in the order made), at the
 * card's spriteLayer among its parts and moved by its spriteScroll. Here: which sprites the card shows, their pictures
 * (stack icons, animation resources), the drawing (CardRenderer, the browser and the headless core; the desktop's view draws
 * the same way), the hits (clicks, spriteHits), and the game loop's motion of each tick (velocity, animations: §5.2 ④).
 */
final class SpriteLayer {
	private SpriteLayer() {}

	/** The sprites a card shows, bottom first */
	static List<OSprite> shown(OCard cd) {
		List<OSprite> out = new ArrayList<>();
		if (cd == null) return out;
		if (cd.bg != null) out.addAll(cd.bg.sprites);
		int bgCount = out.size();
		out.addAll(cd.sprites);
		if (out.size() > 1) {
			Integer[] order = new Integer[out.size()];
			for (int i = 0; i < order.length; i++) order[i] = i;
			final List<OSprite> all = out;
			java.util.Arrays.sort(order, (a, b) -> { int c = Double.compare(all.get(a).depth, all.get(b).depth); return c != 0 ? c : Integer.compare(a, b); });
			List<OSprite> sorted = new ArrayList<>(out.size());
			for (Integer i : order) sorted.add(all.get(i));
			out = sorted;
		}
		return out;
	}
	static boolean any(OCard cd) { return cd != null && (!cd.sprites.isEmpty() || cd.bg != null && !cd.bg.sprites.isEmpty() || TileLayers.any(cd) || PictureLayers.any(cd) || Emitters.any(cd)); }
	/** What the layer draws, bottom first: the sprites and the tile layers by depth (a tile layer under a sprite of the same
	 *  depth; the background's before the card's) */
	static List<Object> stacked(OCard cd) {
		List<OSprite> sprites = shown(cd);
		List<OObject> ls = new ArrayList<>(TileLayers.shown(cd));
		ls.addAll(PictureLayers.shown(cd)); // (picture layers: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3)
		List<OEmitter> es = Emitters.shown(cd); // (particle emitters: §4)
		List<Object> out = new ArrayList<>(sprites.size() + ls.size());
		if (ls.isEmpty() && es.isEmpty()) { out.addAll(sprites); return out; }
		// (an emitter among the sprites by depth, after the sprites of its depth: the particles over the ship they come from)
		List<OObject> front = new ArrayList<>(es);
		// (both lists are in depth order, ties kept: merged, a layer first at the same depth)
		ls.sort((a, b) -> Double.compare(layerDepth(a), layerDepth(b))); // (stable: the background's first, tile layers before picture layers)
		int i = 0, j = 0;
		List<Object> mid = new ArrayList<>(sprites.size() + ls.size());
		while (i < ls.size() || j < sprites.size()) {
			if (j >= sprites.size() || i < ls.size() && layerDepth(ls.get(i)) <= sprites.get(j).depth) mid.add(ls.get(i++));
			else mid.add(sprites.get(j++));
		}
		if (front.isEmpty()) return mid;
		front.sort((a, b) -> Double.compare(layerDepth(a), layerDepth(b)));
		int k = 0;
		for (Object o : mid) {
			double d = o instanceof OSprite s ? s.depth : layerDepth((OObject) o);
			while (k < front.size() && layerDepth(front.get(k)) < d) out.add(front.get(k++));
			out.add(o);
		}
		while (k < front.size()) out.add(front.get(k++));
		return out;
	}
	static double layerDepth(OObject o) { return o instanceof OTileLayer t ? t.depth : o instanceof OPictureLayer p ? p.depth : o instanceof OEmitter e ? e.depth : 0; }
	/** Whether the card shows sprites: those make the game loop run it (GameLoop §5.1) */
	static boolean anyOwn(OCard cd) {
		if (cd == null) return false;
		for (OCardBase o : new OCardBase[]{cd, cd.bg}) if (o != null) if (!o.sprites.isEmpty()) return true;
		return TileLayers.animated(cd); // (animated tiles: the loop turns them)
	}

	/** Its number among its owner's sprites (from 1) */
	static int numberOf(OSprite s) { OCardBase o = s.owner(); return o == null ? 0 : o.sprites.indexOf(s) + 1; }

	/** The sprite of an owner by name, number or id (null: none) */
	static OSprite find(OCardBase owner, String ref, boolean byId) {
		if (owner == null) return null;
		String r = ref.trim();
		if (byId) { for (OSprite s : owner.sprites) if (Integer.toString(s.id).equals(r)) return s; return null; }
		for (OSprite s : owner.sprites) if (s.name.equalsIgnoreCase(r)) return s;
		if (!r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int n = Integer.parseInt(r);
			if (n >= 1 && n <= owner.sprites.size()) return owner.sprites.get(n - 1);
		}
		return null;
	}

	/** A new sprite of the owner (create sprite): the next id, put in the middle of the card unless placed */
	static OSprite create(OCardBase owner, String name) {
		OSprite s = new OSprite(owner, nextId(owner));
		s.name = name == null ? "" : name;
		OStack st = owner.stack;
		s.x = st == null ? 256 : st.width / 2.0; s.y = st == null ? 171 : st.height / 2.0;
		owner.sprites.add(s);
		s.changed();
		return s;
	}
	/** create sprite … from template2D: a kept sprite made from the template, the next id */
	static OSprite createFrom(OCardBase owner, String name, OBehavior t) throws xTalkException {
		OSprite s = fromTemplate(t, owner, nextId(owner));
		s.name = name == null ? "" : name;
		owner.sprites.add(s);
		s.changed();
		return s;
	}
	/** duplicate sprite: a copy with a new id over the original */
	static OSprite duplicate(OSprite original) {
		OCardBase owner = original.owner();
		OSprite c = original.copy(nextId(owner));
		owner.sprites.add(c);
		c.changed();
		return c;
	}
	/**
	 * A new sprite's id: the next after the highest given (never one given before), or in a stack kept as text for git
	 * (OStack.mergeSafeIds) a free one anywhere in 1…32767, so two copies of the stack do not both take the next
	 * (GIT-TEXT-FORMAT-SPEC-ja.md, as the parts' ids)
	 */
	static int nextId(OCardBase owner) {
		// (hz mcp doing a change again on the stack's file: the id it gave the first time, when it is free: GivenIds)
		Integer again = GivenIds.partAgain();
		int id = again != null && again > 0 && again < SPAWN_IDS && idFree(owner, again) ? again : nextIdAsUsual(owner);
		if (again != null && id == again) owner.lastSpriteId = Math.max(owner.lastSpriteId, id);
		GivenIds.gavePart(id);
		return id;
	}
	private static boolean idFree(OCardBase owner, int id) {
		String s = Integer.toString(id);
		return find(owner, s, true) == null && TileLayers.find(owner, s, true) == null && PictureLayers.find(owner, s, true) == null && Emitters.find(owner, s, true) == null;
	}
	private static int nextIdAsUsual(OCardBase owner) {
		if (owner.stack != null && owner.stack.mergeSafeIds) {
			for (int tries = 0; tries < 1000; tries++) {
				int id = 1 + (int) (Math.random() * 32767);
				if (find(owner, Integer.toString(id), true) == null && TileLayers.find(owner, Integer.toString(id), true) == null && PictureLayers.find(owner, Integer.toString(id), true) == null && Emitters.find(owner, Integer.toString(id), true) == null) { owner.lastSpriteId = Math.max(owner.lastSpriteId, id); return id; }
			}
		}
		// below the spawned ids (SPAWN_IDS…): a spawned sprite's id is not counted, and a kept id up there (made before
		// 2026-12-11, when create counted the spawned ones) does not push the next one up
		int id = (owner.lastSpriteId < SPAWN_IDS ? Math.max(owner.lastSpriteId, 0) : 0) + 1;
		for (OSprite s : owner.sprites) if (!s.spawned && s.id < SPAWN_IDS) id = Math.max(id, s.id + 1);
		for (OTileLayer l : owner.tileLayers) if (!l.spawned && l.id < SPAWN_IDS) id = Math.max(id, l.id + 1);
		for (OPictureLayer l : owner.pictureLayers) if (l.id < SPAWN_IDS) id = Math.max(id, l.id + 1);
		for (OEmitter e : owner.emitters) if (!e.spawned && e.id < SPAWN_IDS) id = Math.max(id, e.id + 1);
		while (keptIdTaken(owner, id)) id++;
		owner.lastSpriteId = id;
		return id;
	}
	/** Whether a kept sprite, layer or emitter of the owner has the id */
	static boolean keptIdTaken(OCardBase owner, int id) {
		if (owner == null) return false;
		for (OSprite s : owner.sprites) if (!s.spawned && s.id == id) return true;
		for (OTileLayer l : owner.tileLayers) if (!l.spawned && l.id == id) return true;
		for (OPictureLayer l : owner.pictureLayers) if (l.id == id) return true;
		for (OEmitter e : owner.emitters) if (!e.spawned && e.id == id) return true;
		return false;
	}
	static void delete(OSprite s) {
		OCardBase owner = s.owner();
		if (owner == null) return;
		s.changed(); // (where it was is drawn again)
		owner.sprites.remove(s);
		if (s.spawned) forgetSpawned(s); else owner.changed = true;
	}

	// ================================================================== the layer's settings: card and background properties (§3.2)

	/** spriteLayer, spriteScroll of a card or background; null when the name is not one */
	static String property(OCardBase o, String p) {
		switch (p) {
			case "spritelayer": return Integer.toString(o.spriteLayer);
			case "spritescroll": return OSprite.num(o.spriteScrollX) + "," + OSprite.num(o.spriteScrollY);
			case "hitgroups": return o.hitGroups;
			case "spritezoom": return OSprite.num(o.spriteZoom);
			case "spritefollow": return o.spriteFollow;
			case "camerashake": return o instanceof OCard cd ? CameraShake.text(cd) : "0,0"; // (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2)
			case "walkcell": return OSprite.num(o instanceof OCard cd ? Walk2D.cellOf(cd) : o.walkCell > 0 ? o.walkCell : Walk2D.DEFAULT_CELL); // (PATHFINDING-2D-SPEC-ja.md §4.1)
			case "spritefollowlag": return OSprite.num(o.spriteFollowLag);
			case "spritedeadzone": return OSprite.num(o.spriteDeadzoneW) + "," + OSprite.num(o.spriteDeadzoneH);
			case "spritelookahead": return OSprite.num(o.spriteLookAheadX) + "," + OSprite.num(o.spriteLookAheadY);
			case "spritepixelsnap": return Boolean.toString(o.spritePixelSnap);
			case "spritebounds": return o.spriteBounds == null ? "" : OSprite.num(o.spriteBounds[0]) + "," + OSprite.num(o.spriteBounds[1]) + "," + OSprite.num(o.spriteBounds[2]) + "," + OSprite.num(o.spriteBounds[3]);
			case "spritefollowrect": { double[] r = o.spriteFollowRect; return r == null ? "" : OSprite.num(r[0]) + "," + OSprite.num(r[1]) + "," + OSprite.num(r[2]) + "," + OSprite.num(r[3]); }
		}
		return null;
	}
	static boolean setProperty(OCardBase o, String p, String value) throws xTalkException {
		String v = value.trim();
		switch (p) {
			case "spritelayer": {
				int n;
				try { n = (int) Math.round(Double.parseDouble(v)); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "spriteLayer"); }
				o.spriteLayer = Math.max(0, n);
				o.changed = true;
				if (o instanceof OCard cd && cd.stack != null && cd.stack.curCard == cd && any(cd)) UiHost.get().spriteLayerBuilt(cd); // (its place among the views)
				repaintAll(o);
				return true;
			}
			case "spritezoom": {
				double z;
				try { z = Double.parseDouble(v); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "spriteZoom"); }
				if (!(z >= 0.1 && z <= 10)) throw new xTalkException("spriteZoom is 0.1 to 10");
				o.spriteZoom = z; o.changed = true; repaintAll(o); return true;
			}
			case "walkcell": {
				double c = 0;
				if (!v.isEmpty()) {
					try { c = Double.parseDouble(v); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "walkCell"); }
					if (!(c >= 2 && c <= 1000)) throw new xTalkException("walkCell is 2 to 1000");
				}
				o.walkCell = c; o.changed = true; return true;
			}
			case "spritefollowlag": {
				double lag;
				try { lag = Double.parseDouble(v); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "spriteFollowLag"); }
				if (!(lag >= 0 && lag <= 0.99)) throw new xTalkException("spriteFollowLag is 0 to 0.99");
				o.spriteFollowLag = lag; o.changed = true; return true;
			}
			case "spritedeadzone": case "spritelookahead": {
				String name = p.equals("spritedeadzone") ? "spriteDeadzone" : "spriteLookAhead";
				double[] two = pair(v, name);
				if (p.equals("spritedeadzone")) {
					if (two[0] < 0 || two[1] < 0) throw new xTalkException("{0} cannot be below 0", name);
					o.spriteDeadzoneW = two[0]; o.spriteDeadzoneH = two[1];
				} else { o.spriteLookAheadX = two[0]; o.spriteLookAheadY = two[1]; }
				o.changed = true; return true;
			}
			case "spritepixelsnap": {
				if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) throw new xTalkException("{0} requires true or false", "spritePixelSnap");
				o.spritePixelSnap = v.equalsIgnoreCase("true"); o.changed = true; repaintAll(o); return true;
			}
			case "spritefollow": {
				String f = v;
				if (f.length() > 1 && f.startsWith("\"") && f.endsWith("\"")) f = f.substring(1, f.length() - 1);
				// (a long id is kept as its short form: the sprite id n, the card being the owner's)
				java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(?:card |bkgnd )?sprite id (\\d+)").matcher(f);
				o.spriteFollow = m.find() ? "id " + m.group(1) : f;
				o.changed = true; return true;
			}
			case "spritebounds": {
				if (v.isEmpty()) { o.spriteBounds = null; o.changed = true; return true; }
				String[] it = v.split(",");
				if (it.length != 4) throw new xTalkException("{0} requires {1} numbers", "spriteBounds", "4");
				double[] b = new double[4];
				try { for (int i = 0; i < 4; i++) b[i] = Double.parseDouble(it[i].trim()); } catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", "spriteBounds", "4"); }
				o.spriteBounds = b; o.changed = true; return true;
			}
			case "spritefollowrect": {
				if (v.isEmpty()) { o.spriteFollowRect = null; o.changed = true; return true; }
				String[] it = v.split(",");
				if (it.length != 4) throw new xTalkException("{0} requires {1} numbers", "spriteFollowRect", "4");
				double[] b = new double[4];
				try { for (int i = 0; i < 4; i++) b[i] = Double.parseDouble(it[i].trim()); } catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", "spriteFollowRect", "4"); }
				if (!(b[2] > b[0] && b[3] > b[1])) throw new xTalkException("Expected a rectangle instead of {0}", v);
				o.spriteFollowRect = b; o.changed = true; return true;
			}
			case "hitgroups": {
				StringBuilder b = new StringBuilder();
				for (String pair : v.split(",")) {
					String t = pair.trim();
					if (t.isEmpty()) continue;
					String[] ab = t.split(":");
					if (ab.length != 2 || ab[0].isBlank() || ab[1].isBlank()) throw new xTalkException("hitGroups is pairs of groups: a:b,c:d");
					if (b.length() > 0) b.append(',');
					b.append(ab[0].trim().toLowerCase(java.util.Locale.ROOT)).append(':').append(ab[1].trim().toLowerCase(java.util.Locale.ROOT));
				}
				o.hitGroups = b.toString();
				o.changed = true;
				return true;
			}
			case "spritescroll": {
				String[] it = v.split(",");
				if (it.length != 2) throw new xTalkException("{0} requires {1} numbers", "spriteScroll", "2");
				try { o.spriteScrollX = Double.parseDouble(it[0].trim()); o.spriteScrollY = Double.parseDouble(it[1].trim()); }
				catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", "spriteScroll", "2"); }
				o.changed = true;
				repaintAll(o);
				return true;
			}
		}
		return false;
	}
	/** The scroll a layer is drawn at: the layer's scroll times its parallax (1: the sprites', 0: still), at whole screen pixels
	 *  with spritePixelSnap (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1, §5.3); in the tile editor every layer as the sprites */
	static double viewX(OCard cd, double parallax) { return view(cd, cd.spriteScrollX * (TileLayers.editing ? 1 : parallax)); }
	static double viewY(OCard cd, double parallax) { return view(cd, cd.spriteScrollY * (TileLayers.editing ? 1 : parallax)); }
	private static double view(OCard cd, double v) {
		if (!cd.spritePixelSnap || TileLayers.editing) return v;
		double z = cd.spriteZoom;
		return Math.round(v * z) / z;
	}
	/** Whether the card's view moves by itself: a shake, a lagging view not there yet, a flowing picture layer (the game loop
	 *  steps it even with nothing else to do) */
	static boolean cameraBusy(OCard cd) { return cd != null && (CameraShake.active(cd) || cd.cameraSettling || PictureLayers.flowing(cd)); }
	/** "x,y" (one number: both) as two numbers */
	private static double[] pair(String v, String name) throws xTalkException {
		String[] it = v.split(",");
		try {
			if (it.length == 1) { double d = Double.parseDouble(it[0].trim()); return new double[]{d, d}; }
			if (it.length == 2) return new double[]{Double.parseDouble(it[0].trim()), Double.parseDouble(it[1].trim())};
		} catch (NumberFormatException e) { }
		throw new xTalkException("{0} requires {1} numbers", name, "2");
	}
	static void repaintAll(OCardBase o) {
		OStack st = o.stack;
		if (st == null || st.curCard == null || !any(st.curCard) || !Host.get().hasCardWindow()) return;
		UiHost.get().spritesChanged(st.curCard, 0, 0, st.width, st.height);
	}

	// ================================================================== templates (template2D, §4.3)

	/** A template2D of the stack by name, number (from 1, among its template2Ds) or id; ref may start with "template2D" */
	static OBehavior template(OStack st, String ref) {
		if (st == null || ref == null) return null;
		String r = ref.trim(), lower = r.toLowerCase(java.util.Locale.ROOT);
		boolean byId = false;
		if (lower.startsWith("template2d ")) { r = r.substring(11).trim(); lower = r.toLowerCase(java.util.Locale.ROOT); }
		if (lower.startsWith("id ")) { byId = true; r = r.substring(3).trim(); }
		if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
		return template(st, r, byId);
	}
	static OBehavior template(OStack st, String ref, boolean byId) {
		if (st == null) return null;
		String r = ref.trim();
		int i = 0;
		for (OBehavior b : st.behaviors) {
			if (!b.isTemplate2D()) continue;
			i++;
			if (byId ? Integer.toString(b.id).equals(r) : b.name.equalsIgnoreCase(r)) return b;
		}
		if (!byId && !r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int want = Integer.parseInt(r), k = 0;
			for (OBehavior b : st.behaviors) if (b.isTemplate2D() && ++k == want) return b;
		}
		return null;
	}

	/** create template2D "name" from sprite …: a template of the sprite as it is; its script becomes the template's, and the
	 *  sprite one made from it */
	static OBehavior makeTemplate(String name, OSprite from) throws xTalkException {
		OStack st = from.stack();
		if (st == null) throw new xTalkException("A template2D needs a stack");
		OBehavior t = OBehavior.create(st, name == null || name.trim().isEmpty() ? (from.name.isEmpty() ? "Sprite" : from.name) : name, String.join("\n", from.scriptList));
		from.setScript("");
		OSprite proto = from.copy(from.id);
		proto.behaviorId = 0;
		proto.setScript("");
		try {
			java.io.StringWriter out = new java.io.StringWriter();
			XmlOut w = Platform.get().xmlOut(out);
			proto.writeXML(w);
			w.flush();
			t.prototype2d = XmlText.encodeControlChars(out.toString());
		} catch (Exception e) { throw new xTalkException("Cannot make the template2D: {0}", String.valueOf(e.getMessage())); }
		OBehavior.assign(from, t);
		from.changed();
		return t;
	}

	/** A sprite made from a template in the owner: a copy of its sprite with the id given, the name given (else none), the
	 *  template's script running for it */
	static OSprite fromTemplate(OBehavior t, OCardBase owner, int id) throws xTalkException {
		OSprite sp;
		try {
			XmlIn r = Platform.get().xmlIn(new java.io.StringReader(t.prototype2d));
			while (r.hasNext() && !(r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("sprite"))) {}
			sp = OSprite.readXML(r, owner);
		} catch (Exception e) { throw new xTalkException("The template2D {0} cannot be read", t.name); }
		sp.id = id;
		sp.name = "";
		sp.scriptList = new ArrayList<String>();
		sp.behaviorId = t.id; sp.behaviorCode = null;
		return sp;
	}

	// ================================================================== spawned (§4.1, §4.2)

	/** The most things spawn may make on one card (sprites and 3D nodes): a loop that never stops making them is stopped */
	static final int MAX_SPAWNED = 20000;
	/** The limit of the stack shown: its spawnLimit (1 to 1,000,000), else MAX_SPAWNED */
	static int spawnLimit() { OStack st = HZ.stack(); return st == null || st.spawnLimit <= 0 ? MAX_SPAWNED : st.spawnLimit; }
	/** The error when the limit is reached */
	static void checkLimit() throws xTalkException {
		if (spawnedCount() >= spawnLimit()) throw new xTalkException("Too many things spawned ({0})", Integer.toString(spawnLimit()));
	}
	/** The first id of a spawned sprite on a visit of a card */
	static final int SPAWN_IDS = 1_000_000;
	private static final List<OObject> SPAWNED = new ArrayList<>();
	private static OCard visit;
	private static int nextSpawnId = SPAWN_IDS;

	/** The card shown now: what was spawned on another one goes (its card was left), and a new visit counts ids afresh */
	static synchronized void follow(OCard cd) {
		if (cd == visit) return;
		// the visit is over before its things are taken away: one that cannot be (an error) is not tried again on every tick
		List<OObject> left = new ArrayList<>(SPAWNED);
		SPAWNED.clear();
		HITS.clear();
		visit = cd;
		nextSpawnId = SPAWN_IDS;
		for (OObject o : left) remove(o);
	}
	private static void remove(OObject o) {
		if (o instanceof OSprite s) { OCardBase ow = s.owner(); if (ow != null) { ow.sprites.remove(s); } }
		else if (o instanceof OEmitter e) { OCardBase ow = e.owner(); if (ow != null) ow.emitters.remove(e); }
		else if (o instanceof ONode3D n && n.part() != null) n.part().removeNode(n);
		else if (o instanceof OTileLayer || o instanceof OTileset) TileLayers.dropSpawned(o); // (GODOT-NODES-SPEC-ja.md §9.6)
		else if (o.parent instanceof OCardBase ow) { // a spawned button, field or shape (§4.4)
			// a card of a stack that was closed has no lists left (OCardBase.clean): its spawned parts went with it. Box2D
			// Stress Lab closed (or left for another stack) killed the script thread here, and nothing opened after it
			if (ow.partsList != null) ow.partsList.remove(o);
			if (ow.btnList != null) ow.btnList.remove(o);
			if (ow.fldList != null) ow.fldList.remove(o);
			if (o instanceof OShape sh && ow.shapeList != null) ow.shapeList.remove(sh);
		}
	}
	/** delete spawned on the card shown: the spawned parts go too (their views with them) */
	static void removeParts(List<OObject> parts) {
		boolean views = false;
		for (OObject o : parts) {
			if (o instanceof OSprite || o instanceof ONode3D || o instanceof OTileLayer || o instanceof OTileset) continue;
			remove(o);
			forgetSpawned(o);
			if (o instanceof OShape sh) UiHost.get().temporaryShapeView(sh, false);
			else views = true;
		}
		if (views && Host.get().hasCardWindow()) OCard.reloadCurrentCard();
	}
	private static synchronized int spawnId() throws xTalkException {
		if (SPAWNED.size() >= spawnLimit()) throw new xTalkException("Too many things spawned ({0})", Integer.toString(spawnLimit()));
		return nextSpawnId++;
	}
	static synchronized void noteSpawned(OObject o) { SPAWNED.add(o); }
	/** A spawned thing's id (spawn emitter2D: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.2), counted against the spawnLimit */
	static int spawnIdFor() throws xTalkException { return spawnId(); }
	static synchronized void forgetSpawned(OObject o) { SPAWNED.remove(o); }
	static synchronized int spawnedCount() { return SPAWNED.size(); }
	/** Whether things spawned on this card's visit are there now (a stack left for another window: TTalk.WindowStack.spawned) */
	static synchronized boolean spawnedOn(OCard cd) { return cd != null && cd == visit && !SPAWNED.isEmpty(); }

	/** spawn sprite: a sprite of the owner that is not saved and goes with the card (§4.1). from: a template2D, else null */
	static OSprite spawn(OCardBase owner, OCard cd, String name, OBehavior from) throws xTalkException {
		follow(cd);
		int id = spawnId();
		while (keptIdTaken(owner, id)) id = spawnId(); // (a kept sprite in the spawned range: an older stack's)
		OSprite s = from != null ? fromTemplate(from, owner, id) : new OSprite(owner, id);
		s.spawned = true;
		if (from != null) States.copy(from, s); // (a state given to the template2D itself: STATE-MACHINE-SPEC-ja.md §3.2)
		s.name = name == null ? "" : name;
		if (from == null) { OStack st = owner.stack; s.x = st == null ? 256 : st.width / 2.0; s.y = st == null ? 171 : st.height / 2.0; }
		owner.sprites.add(s);
		noteSpawned(s);
		s.changed();
		return s;
	}
	/**
	 * spawn button|field|shape from <part> (§4.4): a copy of the part on the card shown, with a part id of its own, out of any
	 * panel, at the top; not saved, gone when the card is left. Its view goes in without building the card again.
	 */
	static OObject spawnPart(OObject src, OCard cd, String name) throws xTalkException {
		follow(cd);
		checkLimit();
		OObject part;
		try {
			java.io.StringWriter out = new java.io.StringWriter();
			XmlOut w = Platform.get().xmlOut(out);
			if (src instanceof OButton b) b.writeXML(w);
			else if (src instanceof OField f) f.writeXML(w);
			else ((OShape) src).writeXML(w);
			w.close();
			XmlIn r = Platform.get().xmlIn(new java.io.StringReader(out.toString()));
			if (src instanceof OShape) {
				while (r.hasNext() && !(r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("shape"))) {}
				OShape sh = OShape.readXML(r, cd);
				int id = cd.newPartId();
				boolean taken = true;
				while (taken) { taken = false; for (OShape other : cd.shapeList) if (other.id == id) { taken = true; id++; break; } }
				sh.id = id;
				sh.panelId = 0;
				cd.addShapeOnTop(sh);
				part = sh;
			} else if (src instanceof OButton) {
				int id = cd.newPartId();
				OButton b = new OButton(cd, id);
				b.readXML(r);
				b.id = id; b.panelId = 0;
				b.setText(src.getText());
				cd.partsList.add(b); cd.btnList.add(b);
				part = b;
			} else {
				int id = cd.newPartId();
				OField f = new OField(cd, id);
				f.readXML(r);
				f.id = id; f.panelId = 0;
				f.setText(src.getText());
				cd.partsList.add(f); cd.fldList.add(f);
				part = f;
			}
		} catch (xTalkException e) { throw e; }
		catch (Exception e) { throw new xTalkException("Cannot spawn a copy of {0}", src.getShortName()); }
		part.spawned = true;
		if (name != null && !name.isEmpty()) part.name = name;
		noteSpawned(part);
		UiHost.get().partAdded(part);
		return part;
	}

	/**
	 * spawn button|field|shape [name] (§4.4): a new one on the card shown as create makes it (a shape a rectangle), over the
	 * card's parts; not saved, gone when the card is left. Its view goes in without building the card again.
	 */
	static OObject spawnNewPart(String kind, OCard cd, String name) throws xTalkException {
		follow(cd);
		checkLimit();
		OStack st = cd.stack;
		int w = st == null ? 512 : st.width, h = st == null ? 342 : st.height;
		OObject part;
		if (kind.startsWith("s") || kind.equals("graphic")) {
			int id = cd.newPartId();
			boolean taken = true;
			while (taken) { taken = false; for (OShape other : cd.shapeList) if (other.id == id) { taken = true; id++; break; } }
			OShape sh = OShape.create(cd, id, "rectangle");
			sh.spawned = true;
			cd.addShapeOnTop(sh); //(over the parts there now, under those made after it)
			part = sh;
		} else if (kind.startsWith("b")) {
			OButton b = new OButton(cd, cd.newPartId());
			b.spawned = true;
			b.setRect(w / 2 - 64, h / 2 - 16, w / 2 + 64, h / 2 + 16);
			b.style = 0;
			cd.partsList.add(b); cd.btnList.add(b);
			part = b;
		} else {
			OField f = new OField(cd, cd.newPartId());
			f.spawned = true;
			f.setRect(w / 2 - 64, h / 2 - 64, w / 2 + 64, h / 2 + 64);
			f.style = 3;
			f.enabled = false;
			cd.partsList.add(f); cd.fldList.add(f);
			part = f;
		}
		part.spawned = true;
		if (name != null && !name.isEmpty()) part.name = name;
		noteSpawned(part);
		UiHost.get().partAdded(part);
		return part;
	}

	/** Every spawned thing of the card shown (delete spawned) */
	static synchronized List<OObject> spawnedNow() { return new ArrayList<>(SPAWNED); }

	// ================================================================== the layer's hits and the end of a step (§5.2 ⑥ ⑦)

	/** The pairs touching at the last step, by a key of the two (SpriteLayer.pairKey) */
	// (in the order the pairs were found, keyed by the sprites' serials: the messages come in the same order on every run, so a
	// replayed game scores the same, and the Godot runtime's HZGame.touches gives them in this order too)
	private static final java.util.Map<Long, OSprite[]> HITS = new java.util.LinkedHashMap<>();
	private static long pairKey(OSprite a, OSprite b) {
		long ha = a.serial & 0xFFFFFFFFL, hb = b.serial & 0xFFFFFFFFL;
		return ha <= hb ? (ha << 32) | hb : (hb << 32) | ha;
	}

	/** The card's hitGroups: its own, else its background's */
	static String hitGroups(OCard cd) {
		if (!cd.hitGroups.isEmpty()) return cd.hitGroups;
		return cd.bg == null ? "" : cd.bg.hitGroups;
	}

	/**
	 * The touches that began and ended at this step: {kind (true: began), a, b}; the hitGroups pairs only. The second group's
	 * sprites are put in a grid of cells (as big as the biggest hit box, at least 32) so each of the first group's looks only
	 * at those in the cells its box covers: 1,000 against 1,000 is not a million pairs.
	 */
	static synchronized List<Object[]> touches(OCard cd) {
		List<Object[]> out = new ArrayList<>();
		String hg = hitGroups(cd);
		if (hg.isBlank()) { HITS.clear(); return out; }
		java.util.Map<Long, OSprite[]> now = new java.util.LinkedHashMap<>();
		List<OSprite> all = shown(cd);
		for (String pair : hg.split(",")) {
			String[] ab = pair.split(":");
			if (ab.length != 2 || ab[0].isBlank() || ab[1].isBlank()) continue;
			List<OSprite> as = new ArrayList<>(), bs = new ArrayList<>();
			List<double[]> bRects = new ArrayList<>();
			double biggest = 32;
			for (OSprite sp : all) {
				if (!sp.getVisible()) continue;
				if (sp.inGroup(ab[0])) as.add(sp);
				if (sp.inGroup(ab[1])) { double[] r = sp.hitRect(); bs.add(sp); bRects.add(r); biggest = Math.max(biggest, Math.max(r[2] - r[0], r[3] - r[1])); }
			}
			if (as.isEmpty() || bs.isEmpty()) continue;
			double cell = Math.min(biggest, 4096);
			java.util.Map<Long, List<Integer>> grid = new java.util.HashMap<>();
			for (int i = 0; i < bs.size(); i++) {
				double[] r = bRects.get(i);
				int x0 = (int) Math.floor(r[0] / cell), x1 = (int) Math.floor(r[2] / cell), y0 = (int) Math.floor(r[1] / cell), y1 = (int) Math.floor(r[3] / cell);
				for (int gx = x0; gx <= x1; gx++) for (int gy = y0; gy <= y1; gy++) grid.computeIfAbsent(((long) gx << 32) ^ (gy & 0xFFFFFFFFL), k -> new ArrayList<>()).add(i);
			}
			for (OSprite a : as) {
				double[] ra = a.hitRect();
				int x0 = (int) Math.floor(ra[0] / cell), x1 = (int) Math.floor(ra[2] / cell), y0 = (int) Math.floor(ra[1] / cell), y1 = (int) Math.floor(ra[3] / cell);
				for (int gx = x0; gx <= x1; gx++) for (int gy = y0; gy <= y1; gy++) {
					List<Integer> there = grid.get(((long) gx << 32) ^ (gy & 0xFFFFFFFFL));
					if (there == null) continue;
					for (int i : there) {
						OSprite b = bs.get(i);
						if (a == b) continue;
						if (meets(a, ra, b, bRects.get(i))) now.putIfAbsent(pairKey(a, b), new OSprite[]{a, b});
					}
				}
			}
		}
		for (java.util.Map.Entry<Long, OSprite[]> e : now.entrySet()) if (!HITS.containsKey(e.getKey())) out.add(new Object[]{true, e.getValue()[0], e.getValue()[1]});
		for (java.util.Map.Entry<Long, OSprite[]> e : HITS.entrySet()) if (!now.containsKey(e.getKey())) out.add(new Object[]{false, e.getValue()[0], e.getValue()[1]});
		HITS.clear();
		HITS.putAll(now);
		return out;
	}

	/** Whether two sprites' hit shapes meet (their boxes, or circles for hitShape circle) */
	static boolean meets(OSprite a, double[] ra, OSprite b, double[] rb) {
		if (!(ra[0] < rb[2] && rb[0] < ra[2] && ra[1] < rb[3] && rb[1] < ra[3])) return false;
		if (!a.hitCircle && !b.hitCircle) return true;
		if (a.hitCircle && b.hitCircle) {
			double dx = (ra[0] + ra[2] - rb[0] - rb[2]) / 2, dy = (ra[1] + ra[3] - rb[1] - rb[3]) / 2;
			double r = Math.min(ra[2] - ra[0], ra[3] - ra[1]) / 2 + Math.min(rb[2] - rb[0], rb[3] - rb[1]) / 2;
			return dx * dx + dy * dy < r * r;
		}
		double[] c = a.hitCircle ? ra : rb, box = a.hitCircle ? rb : ra;
		double cx = (c[0] + c[2]) / 2, cy = (c[1] + c[3]) / 2, rad = Math.min(c[2] - c[0], c[3] - c[1]) / 2;
		double nx = Math.max(box[0], Math.min(cx, box[2])), ny = Math.max(box[1], Math.min(cy, box[3]));
		return (cx - nx) * (cx - nx) + (cy - ny) * (cy - ny) < rad * rad;
	}

	/** The sprites that left the screen with offscreen delete (§4.2) */
	static List<OSprite> offscreen(OCard cd) {
		List<OSprite> out = new ArrayList<>();
		OStack st = cd.stack;
		if (st == null) return out;
		for (OCardBase o : new OCardBase[]{cd.bg, cd}) {
			if (o == null) continue;
			for (OSprite s : o.sprites) {
				if (!s.offscreenDelete) continue;
				int[] b = screenBounds(s, cd);
				double m = s.offscreenMargin;
				if (b[2] < -m || b[3] < -m || b[0] > st.width + m || b[1] > st.height + m) out.add(s);
			}
		}
		return out;
	}

	/** Whether a sprite is still on its owner (not deleted) */
	static boolean alive(OSprite s) { OCardBase o = s.owner(); return o != null && o.sprites.contains(s); }

	// ================================================================== pictures

	/** Per stack: its icons and animations by the text a sprite names them with */
	private static final java.util.Map<OStack, java.util.Map<String, Object>> PICTURES = new java.util.WeakHashMap<>();

	/** What it shows now: its animation's frame, else its icon (the part its region names, its key colours taken out, tinted);
	 *  null: none */
	static HzImage picture(OSprite s) {
		HzImage p = null;
		if (!s.animation.isEmpty()) {
			FrameAnimation a = animation(s);
			if (a != null) p = a.frame(frameShown(s, a));
		}
		if (p == null && !s.icon.isEmpty()) p = icon(s);
		if (p == null || s.region == null && s.tint == 0 && s.keyColors == null) return p;
		return look(p, s.region, s.tint, s.keyColors, s.keyTolerance, s.keyFeather);
	}

	/** The parts of pictures shown and their tints, by the picture (the last ones used) */
	private static final java.util.Map<HzImage, java.util.Map<String, HzImage>> LOOKS = new java.util.WeakHashMap<>();
	/** A picture's part (region: left, top, right, bottom; null: all), its key colours (null: none) made transparent as
	 *  ChromaKey.kept says, then multiplied by a colour (0: none); made once and kept */
	static HzImage look(HzImage p, double[] region, int tint, int[] keys, int tolerance, int feather) {
		int l = 0, t = 0, r = p.width, b = p.height;
		if (region != null) {
			l = (int) Math.max(0, Math.min(p.width - 1, Math.floor(region[0])));
			t = (int) Math.max(0, Math.min(p.height - 1, Math.floor(region[1])));
			r = (int) Math.max(l + 1, Math.min(p.width, Math.round(region[2])));
			b = (int) Math.max(t + 1, Math.min(p.height, Math.round(region[3])));
		}
		String key = l + "," + t + "," + r + "," + b + ":" + Integer.toHexString(tint);
		if (keys != null) {
			StringBuilder kb = new StringBuilder(key).append(':').append(tolerance).append(',').append(feather);
			for (int k : keys) kb.append(',').append(Integer.toHexString(k));
			key = kb.toString();
		}
		java.util.Map<String, HzImage> m;
		synchronized (LOOKS) {
			m = LOOKS.computeIfAbsent(p, k -> new java.util.LinkedHashMap<>(16, 0.75f, true) {
				@Override protected boolean removeEldestEntry(java.util.Map.Entry<String, HzImage> e) { return size() > 256; }
			});
		}
		synchronized (m) {
			HzImage got = m.get(key);
			if (got != null) return got;
			int w = r - l, h = b - t;
			int[] px = new int[w * h];
			int tr = (tint >> 16) & 255, tg = (tint >> 8) & 255, tb = tint & 255;
			for (int y = 0; y < h; y++) {
				int from = (t + y) * p.width + l;
				if (tint == 0 && keys == null) { System.arraycopy(p.argb, from, px, y * w, w); continue; }
				for (int x = 0; x < w; x++) {
					int c = p.argb[from + x];
					if (keys != null && (c >>> 24) != 0) {
						double k = ChromaKey.kept(c, keys, tolerance, feather);
						if (k < 1) c = ((int) Math.round((c >>> 24) * k) << 24) | (c & 0xFFFFFF);
					}
					if (tint != 0) c = (c & 0xFF000000) | ((((c >> 16) & 255) * tr + 127) / 255) << 16 | ((((c >> 8) & 255) * tg + 127) / 255) << 8 | (((c & 255) * tb + 127) / 255);
					px[y * w + x] = c;
				}
			}
			got = new HzImage(w, h, px);
			m.put(key, got);
			return got;
		}
	}
	private static HzImage icon(OSprite s) {
		OStack st = s.stack();
		if (st == null) return null;
		java.util.Map<String, Object> m;
		synchronized (PICTURES) { m = PICTURES.computeIfAbsent(st, k -> new java.util.HashMap<>()); }
		String key = "icon:" + s.icon.toLowerCase(java.util.Locale.ROOT);
		synchronized (m) {
			if (m.containsKey(key)) return (HzImage) m.get(key);
			int id = resourceId(st, s.icon, "ICON");
			if (id == 0) id = resourceId(st, s.icon, "cicn");
			HzImage img = id == 0 ? null : HzImages.icon(st, id);
			m.put(key, img);
			return img;
		}
	}
	static FrameAnimation animation(OSprite s) { return animation(s.stack(), s.animation); }
	static FrameAnimation animation(OStack st, String ref) {
		if (st == null || ref.isEmpty()) return null;
		java.util.Map<String, Object> m;
		synchronized (PICTURES) { m = PICTURES.computeIfAbsent(st, k -> new java.util.HashMap<>()); }
		String key = "anim:" + ref.toLowerCase(java.util.Locale.ROOT);
		synchronized (m) {
			if (m.containsKey(key)) return (FrameAnimation) m.get(key);
			FrameAnimation a = null;
			int id = resourceId(st, ref, "ANIM");
			if (id != 0 && st.rsrc != null) {
				String file = st.rsrc.getFileName1(id, "ANIM");
				try { if (file != null) a = FrameAnimation.read(HzImages.bytes(st, file)); }
				catch (java.io.IOException | RuntimeException e) { a = null; }
			}
			m.put(key, a);
			return a;
		}
	}
	/** The stack's resources changed (an icon or animation added, replaced): pictures are looked up again */
	static void forget(OStack st) { synchronized (PICTURES) { PICTURES.remove(st); } }

	/** A resource by name or id among the stack's (and the stacks in use) */
	static int resourceId(OStack st, String ref, String type) {
		if (st.rsrc == null) return 0;
		String r = ref.trim();
		if (!r.isEmpty() && r.length() < 10 && r.chars().allMatch(c -> Character.isDigit(c) || c == '-')) {
			try {
				int id = Integer.parseInt(r);
				return st.rsrc.getFileName1(id, type) != null || HzImages.resource(st, id, type) != null ? id : 0;
			} catch (NumberFormatException e) { return 0; }
		}
		return st.rsrc.getRsrcIdAll(r, type);
	}

	/** The frame it shows (from 0) */
	static int frameShown(OSprite s) { FrameAnimation a = animation(s); return a == null ? 0 : frameShown(s, a); }
	private static int frameShown(OSprite s, FrameAnimation a) {
		int n = a.ends.length;
		if (s.frame > 0) return Math.min(n, s.frame) - 1;
		if (s.animationRate > 0) {
			long k = (long) Math.floor(s.animationTime * s.animationRate);
			return (int) (s.looping ? k % n : Math.min(n - 1, k));
		}
		long us = (long) (s.animationTime * 1e6);
		if (s.looping && a.durationUs > 0) us %= a.durationUs;
		return a.frameAt(us);
	}

	// ================================================================== the game loop's motion (§5.2 ④)

	/** Whether the card's sprites move by themselves (a velocity, an animation playing): the game loop runs for them */
	static boolean moving(OCard cd) {
		if (cd == null) return false;
		for (OCardBase o : new OCardBase[]{cd.bg, cd}) if (o != null) for (OSprite s : o.sprites) if (moves(s) || s.tileCollide) return true;
		return TileLayers.animated(cd) || Walk2D.on(cd);
	}
	private static boolean moves(OSprite s) {
		if (s.vx != 0 || s.vy != 0) return true;
		if (s.frame > 0 || s.animation.isEmpty()) return false;
		FrameAnimation a = animation(s);
		if (a == null || a.ends.length < 2) return false;
		if (s.looping) return true;
		return frameShown(s, a) < a.ends.length - 1;
	}
	/** One step of dt seconds: the velocities added to the places, the animations on */
	static void step(OCard cd, double dt) {
		if (cd == null) return;
		List<OTileLayer> hitLayers = null;
		for (OCardBase o : new OCardBase[]{cd.bg, cd}) {
			if (o == null) continue;
			for (OSprite s : new ArrayList<>(o.sprites)) {
				boolean change = false;
				if (s.tileCollide) {
					// (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.3: stopped by the solid and platform tiles; the typed tiles it came onto told)
					if (hitLayers == null) hitLayers = TileLayers.hitLayers(cd);
					double bx = s.x, by = s.y;
					TileLayers.move(s, cd, s.vx * dt, s.vy * dt, hitLayers);
					if (s.x != bx || s.y != by) change = true;
					TileLayers.typedHits(s, hitLayers, tileHits);
				}
				else if (s.vx != 0 || s.vy != 0) { s.x += s.vx * dt; s.y += s.vy * dt; change = true; }
				if (s.frame == 0 && !s.animation.isEmpty()) {
					FrameAnimation a = animation(s);
					if (a != null && a.ends.length > 1) {
						int before = frameShown(s, a);
						s.animationTime += dt;
						if (frameShown(s, a) != before) change = true;
					}
				}
				if (change) s.changed();
			}
		}
		TileLayers.step(cd, dt);
	}
	/** The typed tiles the tileCollide sprites came onto in the steps since the game loop last told them (spriteHitTile) */
	static final List<TileLayers.TileHit> tileHits = new ArrayList<>();
	static List<TileLayers.TileHit> takeTileHits() {
		if (tileHits.isEmpty()) return List.of();
		List<TileLayers.TileHit> out = new ArrayList<>(tileHits);
		tileHits.clear();
		return out;
	}

	// ================================================================== hits

	/** The sprite a click at the card point goes to (the front one), or null */
	static OSprite at(OCard cd, double px, double py) {
		if (cd == null || !any(cd)) return null;
		List<OSprite> all = shown(cd);
		for (int i = all.size() - 1; i >= 0; i--) {
			OSprite s = all.get(i);
			if (hitsNow(s, cd, px, py)) return s;
		}
		return null;
	}

	/** Whether a card point is on the sprite where it is drawn now (with a timeline's pose of it while one plays) */
	/** Whether something poses the card's sprites now: a timeline playing, or the Box2D world of the card (its bodies, bound
	 *  sprites and camera hold sprites as they hold parts) */
	static boolean posesActive(OCard cd) {
		OStack st = cd == null ? null : cd.stack;
		return st != null && (st.animations.timelinesActive(cd) || st.animations.physics().active(cd));
	}
	static boolean hitsNow(OSprite s, OCard cd, double px, double py) {
		if (posesActive(cd)) {
			Object[] at = placed(s, cd);
			return at != null && s.hits(px, py, (PartTransform) at[0]);
		}
		if (cd.spriteZoom != 1) { Object[] at = placed(s, cd); return at != null && s.hits(px, py, (PartTransform) at[0]); }
		return s.hits(px, py, cd.spriteScrollX, cd.spriteScrollY);
	}

	/** Where a sprite is drawn on the card (left, top, right, bottom), its zoom and poses included */
	static int[] screenBounds(OSprite s, OCard cd) {
		if (cd.spriteZoom == 1 && !posesActive(cd)) return s.bounds(cd.spriteScrollX, cd.spriteScrollY);
		Object[] at = placed(s, cd);
		double hw = s.width() / 2, hh = s.height() / 2;
		PartTransform t = at == null ? s.transform(cd.spriteScrollX, cd.spriteScrollY) : (PartTransform) at[0];
		return t.bounds((int) Math.floor(s.x - hw), (int) Math.floor(s.y - hh), (int) Math.ceil(s.x + hw), (int) Math.ceil(s.y + hh));
	}

	/**
	 * The layer's scroll after the sprite it follows (spriteFollow) at a game step of dt seconds, after the motions and the
	 * physics (§5.2): its centre (ahead by its velocity times spriteLookAhead) in the middle of the card (of its
	 * spriteFollowRect when set), or anywhere in the spriteDeadzone there; the view goes that way at once, or with spriteFollowLag the part 1 - lag of the way in each
	 * 60th of a second (the same however long the steps: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1); then kept in spriteBounds.
	 */
	static void followCamera(OCard cd, double dt) {
		if (cd == null) return;
		cd.cameraSettling = false;
		if (cd.spriteFollow.isEmpty()) return;
		String f = cd.spriteFollow;
		boolean byId = f.toLowerCase(java.util.Locale.ROOT).startsWith("id ");
		String ref = byId ? f.substring(3).trim() : f;
		OSprite s = find(cd, ref, byId);
		if (s == null) s = find(cd.bg, ref, byId);
		if (s == null || cd.stack == null) return;
		double[] to = cameraGoal(cd, s);
		double sx = to[0], sy = to[1];
		if (cd.spriteFollowLag > 0 && dt > 0) {
			double k = 1 - Math.pow(cd.spriteFollowLag, dt * 60);
			sx = cd.spriteScrollX + (sx - cd.spriteScrollX) * k;
			sy = cd.spriteScrollY + (sy - cd.spriteScrollY) * k;
			if (Math.abs(sx - to[0]) < 0.01 && Math.abs(sy - to[1]) < 0.01) { sx = to[0]; sy = to[1]; }
			else cd.cameraSettling = true;
		}
		double[] kept = keptInBounds(cd, sx, sy);
		sx = kept[0]; sy = kept[1];
		if (sx != cd.spriteScrollX || sy != cd.spriteScrollY) {
			cd.spriteScrollX = sx; cd.spriteScrollY = sy;
			repaintAll(cd);
		} else cd.cameraSettling = false;
	}
	/** Where the view goes for the followed sprite (before the lag and the bounds): its look-ahead point in the middle of the
	 *  view (the card, or its spriteFollowRect), or the view as it is while that point is in the deadzone (to its edge when out) */
	static double[] cameraGoal(OCard cd, OSprite s) {
		double[] v = viewOnStage(cd);
		double l = v[0], t = v[1], vw = v[2], vh = v[3];
		double tx = s.x + s.vx * cd.spriteLookAheadX, ty = s.y + s.vy * cd.spriteLookAheadY;
		double cx = cd.spriteScrollX + l + vw / 2, cy = cd.spriteScrollY + t + vh / 2;
		double hw = Math.min(cd.spriteDeadzoneW, vw) / 2, hh = Math.min(cd.spriteDeadzoneH, vh) / 2;
		cx = tx > cx + hw ? tx - hw : tx < cx - hw ? tx + hw : cx;
		cy = ty > cy + hh ? ty - hh : ty < cy - hh ? ty + hh : cy;
		return new double[]{cx - l - vw / 2, cy - t - vh / 2};
	}
	/** A scroll kept in spriteBounds: the view (the card, or its spriteFollowRect) inside them (a view larger than them: centred
	 *  on them) */
	static double[] keptInBounds(OCard cd, double sx, double sy) {
		double[] b = cd.spriteBounds;
		if (b != null) {
			double[] v = viewOnStage(cd);
			double l = v[0], t = v[1], vw = v[2], vh = v[3];
			sx = (b[2] - b[0] <= vw ? (b[0] + b[2] - vw) / 2 : Math.max(b[0], Math.min(b[2] - vw, sx + l))) - l;
			sy = (b[3] - b[1] <= vh ? (b[1] + b[3] - vh) / 2 : Math.max(b[1], Math.min(b[3] - vh, sy + t))) - t;
		}
		return new double[]{sx, sy};
	}
	/** The view the camera works in, in stage pixels from the scroll: {left, top, width, height}; the whole card unless the
	 *  card's spriteFollowRect names a part of it (a scene shown beside a panel) */
	static double[] viewOnStage(OCard cd) {
		double z = cd.spriteZoom;
		double[] r = cd.spriteFollowRect;
		if (r == null || !(r[2] > r[0] && r[3] > r[1])) return new double[]{0, 0, cd.stack.width / z, cd.stack.height / z};
		return new double[]{r[0] / z, r[1] / z, (r[2] - r[0]) / z, (r[3] - r[1]) / z};
	}

	/** The last sprite a click went to (the clickSprite: its long id), or null */
	private static volatile OSprite clicked;
	static void noteClick(OObject target) { if (target instanceof OSprite s) clicked = s; }
	static String clickSprite() { OSprite s = clicked; return s == null || s.owner() == null || !s.owner().sprites.contains(s) ? "" : s.getLongId(); }

	// ================================================================== drawing

	/** A sprite changed: where it was and where it is now are drawn again (the desktop's view; the browser's frame key finds it) */
	static void changed(OSprite s) {
		OCardBase o = s.owner();
		OStack st = o == null ? null : o.stack;
		if (st == null || st.curCard == null || o != st.curCard && o != st.curCard.bg) return;
		if (!Host.get().hasCardWindow()) return;
		int[] now = screenBounds(s, st.curCard);
		int[] was = s.drawn;
		s.drawn = now;
		int l = now[0], t = now[1], r = now[2], b = now[3];
		if (was != null) { l = Math.min(l, was[0]); t = Math.min(t, was[1]); r = Math.max(r, was[2]); b = Math.max(b, was[3]); }
		UiHost.get().spritesChanged(st.curCard, l - 1, t - 1, r - l + 2, b - t + 2);
	}

	/** The layer: every sprite the card shows, bottom first */
	static void draw(Gfx g, OCard cd) {
		if (!any(cd)) return;
		FrameKey key = g instanceof FrameKey k ? k : null;
		PartTransform shake = shakeTransform(cd);
		if (shake != null) { g.save(); g.transform(shake); }
		try { drawLayer(g, cd, key); }
		finally { if (shake != null) g.restore(); }
	}
	/** How shake camera moves the layer's drawing now (null: still): its offset (stage pixels, zoomed) and turn about the card's
	 *  middle (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2) */
	static PartTransform shakeTransform(OCard cd) {
		double[] o = CameraShake.offset(cd, false);
		if (o == null || cd.stack == null || TileLayers.editing) return null;
		double z = cd.spriteZoom;
		return PartTransform.of(cd.stack.width / 2.0, cd.stack.height / 2.0, o[0] * z, o[1] * z, o[2], 1, 1);
	}
	private static void drawLayer(Gfx g, OCard cd, FrameKey key) {
		for (Object o : stacked(cd)) {
			if (o instanceof OTileLayer l) { TileLayers.draw(g, cd, l); continue; }
			if (o instanceof OPictureLayer l) { PictureLayers.draw(g, cd, l); continue; }
			if (o instanceof OEmitter e) { Emitters.draw(g, cd, e); continue; }
			OSprite s = (OSprite) o;
			if (!s.getVisible() || s.opacity <= 0) continue;
			HzImage p = picture(s);
			if (p == null && s.fill == 0) continue;
			Object[] at = placed(s, cd);
			if (at == null) continue;
			double hw = s.width() / 2, hh = s.height() / 2;
			int[] ink = ((PartTransform) at[0]).bounds((int) Math.floor(s.x - hw), (int) Math.floor(s.y - hh), (int) Math.ceil(s.x + hw), (int) Math.ceil(s.y + hh));
			s.drawn = ink;
			if (key != null) key.beginItem(s, ink[0], ink[1], ink[2], ink[3]);
			try { drawOne(g, s, p, cd, at); }
			finally { if (key != null) key.endItem(); }
		}
	}
	/**
	 * Where and how a sprite is drawn now: its own turn and scale about its centre, a timeline's pose of it (a motion of the
	 * card's or the stack's timeline, SPRITE-GAMELOOP-SPEC-ja.md §5.6), then the layer's scroll; and its opacity (0-1). Null
	 * when a timeline hides it.
	 */
	static Object[] placed(OSprite s, OCard cd) {
		double sx = s.scaleX * (s.flipH ? -1 : 1), sy = s.scaleY * (s.flipV ? -1 : 1);
		PartTransform t = PartTransform.of(s.x, s.y, 0, 0, s.rotation, sx, sy);
		float alpha = (float) Math.min(1, s.opacity / 100);
		OStack st = cd.stack;
		if (posesActive(cd)) {
			s.syncBounds();
			AnimationSession.Pose pose = st.animations.pose(s, cd);
			if (!pose.visible) return null;
			t = t.then(pose.transform);
			alpha *= pose.alpha;
		}
		double vx = viewX(cd, 1), vy = viewY(cd, 1);
		if (vx != 0 || vy != 0) t = t.then(new PartTransform(1, 0, 0, 1, -vx, -vy));
		if (cd.spriteZoom != 1) t = t.then(new PartTransform(cd.spriteZoom, 0, 0, cd.spriteZoom, 0, 0)); // (the layer's zoom, §11)
		return new Object[]{t, alpha};
	}
	private static void drawOne(Gfx g, OSprite s, HzImage p, OCard cd, Object[] at) {
		double w = s.width(), h = s.height();
		g.save();
		try {
			g.transform((PartTransform) at[0]);
			float alpha = (Float) at[1];
			if (alpha < 1) g.setAlpha(alpha);
			if (BlendModes.drawn(s.blendMode)) g.setBlendMode(s.blendMode); // (added, multiplied … over what is under it)
			int x = (int) Math.round(s.x - w / 2), y = (int) Math.round(s.y - h / 2), iw = (int) Math.round(w), ih = (int) Math.round(h);
			if (p != null) {
				if (iw == p.width && ih == p.height) g.drawImage(p, x, y);
				else g.drawImage(p, x, y, iw, ih, s.smooth);
			} else {
				g.setColor(s.fill);
				g.fillRect(x, y, iw, ih);
			}
		} finally { g.restore(); }
	}
}
