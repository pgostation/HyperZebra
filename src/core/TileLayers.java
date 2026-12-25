import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tile layers in the sprite layer (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3): the stack's tilesets (OTileset) found by name,
 * number or id and their pictures; a layer drawn from chunks of about 256 x 256 stage pixels, each made once from its cells
 * and made again in place when a cell in it changes or an animated tile in it turns (only chunks on the screen are made);
 * what a script asks (the tile at a stage point, a cell's rectangle); and the game loop's collisions of the sprites whose
 * tileCollide is solid (§3.3): moved along x then y, stopped before solid tiles (platform tiles only from above), their
 * contacts kept, and the typed tiles they come onto told (spriteHitTile).
 */
final class TileLayers {
	private TileLayers() {}

	static final int CHUNK = 256;

	// ================================================================== tilesets

	static OTileset tileset(OStack st, int id) {
		if (st == null) return null;
		for (OTileset t : st.tilesets2d) if (t.id == id) return t;
		return null;
	}
	/** A tileset by name, number (from 1) or id ("id 3"; "tileset2D …" in front is skipped) */
	static OTileset tileset(OStack st, String ref) {
		if (st == null || ref == null) return null;
		String r = ref.trim();
		if (r.toLowerCase(java.util.Locale.ROOT).startsWith("tileset2d ")) r = r.substring(10).trim();
		if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
		boolean byId = r.toLowerCase(java.util.Locale.ROOT).startsWith("id ");
		if (byId) r = r.substring(3).trim();
		if (r.length() > 1 && r.startsWith("\"") && r.endsWith("\"")) r = r.substring(1, r.length() - 1);
		if (byId) { try { return tileset(st, Integer.parseInt(r)); } catch (NumberFormatException e) { return null; } }
		for (OTileset t : st.tilesets2d) if (!t.name.isEmpty() && t.name.equalsIgnoreCase(r)) return t;
		if (!r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int n = Integer.parseInt(r);
			if (n >= 1 && n <= st.tilesets2d.size()) return st.tilesets2d.get(n - 1);
		}
		return null;
	}
	static OTileset createTileset(OStack st, String name, String picture, int tw, int th) throws xTalkException {
		if (st == null) throw new xTalkException("No stack");
		if (!name.isEmpty() && tileset(st, name) != null && tileset(st, name).name.equalsIgnoreCase(name)) throw new xTalkException("There is already a tileset2D named {0}", name);
		if (tw < 1 || th < 1 || tw > 1024 || th > 1024) throw new xTalkException("tileSize is 1 to 1024");
		int id = 1;
		for (OTileset t : st.tilesets2d) id = Math.max(id, t.id + 1);
		Integer again = GivenIds.partAgain(); // (hz mcp doing a change again: the id it gave the first time, when free)
		if (again != null && again > 0 && tileset(st, again) == null) id = again;
		GivenIds.gavePart(id);
		OTileset t = new OTileset(st, id, name);
		t.picture = picture == null ? "" : picture.trim();
		t.tileW = tw; t.tileH = th;
		java.util.ArrayList<OTileset> list = new java.util.ArrayList<>(st.tilesets2d);
		list.add(t);
		st.tilesets2d = list;
		st.changed = true;
		return t;
	}
	/** spawn tileset2D (GODOT-NODES-SPEC-ja.md §9.6): as create tileset2D, for this visit of the card: not saved, the stack not
	 *  changed by it, gone when the card is left (the stack's, as all tilesets, while it lasts) */
	static OTileset spawnTileset(OCard cd, String name, String picture, int tw, int th) throws xTalkException {
		OStack st = cd == null ? null : cd.stack;
		if (st == null) throw new xTalkException("No stack");
		if (!name.isEmpty() && tileset(st, name) != null && tileset(st, name).name.equalsIgnoreCase(name)) throw new xTalkException("There is already a tileset2D named {0}", name);
		if (tw < 1 || th < 1 || tw > 1024 || th > 1024) throw new xTalkException("tileSize is 1 to 1024");
		SpriteLayer.follow(cd);
		OTileset t = new OTileset(st, SpriteLayer.spawnIdFor(), name);
		t.spawned = true;
		t.picture = picture == null ? "" : picture.trim();
		t.tileW = tw; t.tileH = th;
		java.util.ArrayList<OTileset> list = new java.util.ArrayList<>(st.tilesets2d);
		list.add(t);
		st.tilesets2d = list;
		SpriteLayer.noteSpawned(t);
		return t;
	}
	/** A spawned layer or tileset taken away: its card was left (SpriteLayer.follow) */
	static void dropSpawned(OObject o) {
		if (o instanceof OTileLayer l) {
			OCardBase ow = l.owner();
			if (ow != null) ow.tileLayers.remove(l);
			synchronized (CHUNKS) { CHUNKS.remove(l); }
		} else if (o instanceof OTileset t) {
			OStack st = t.stack();
			if (st == null) return;
			java.util.ArrayList<OTileset> list = new java.util.ArrayList<>(st.tilesets2d);
			list.remove(t);
			st.tilesets2d = list;
		}
	}
	/** delete tileset2D: refused while a layer of a card or background loaded uses it */
	static void deleteTileset(OTileset t) throws xTalkException {
		OStack st = t.stack();
		if (st == null) return;
		for (OCardBase o : owners(st)) for (OTileLayer l : o.tileLayers) if (l.tilesetId == t.id) throw new xTalkException("{0} is used by {1}", t.getShortName(), l.getShortName());
		java.util.ArrayList<OTileset> list = new java.util.ArrayList<>(st.tilesets2d);
		list.remove(t);
		st.tilesets2d = list;
		if (t.spawned) SpriteLayer.forgetSpawned(t); else st.changed = true;
	}
	private static List<OCardBase> owners(OStack st) {
		List<OCardBase> out = new ArrayList<>();
		if (st.bgCacheList != null) out.addAll(st.bgCacheList);
		if (st.cdCacheList != null) out.addAll(st.cdCacheList);
		return out;
	}

	/** The tileset's picture, or null (a stack icon, colour icon or picture resource, by name or id) */
	private static final Map<OTileset, Object[]> PICTURES = new java.util.WeakHashMap<>();
	static HzImage picture(OTileset t) {
		if (t == null || t.picture.isEmpty()) return null;
		synchronized (PICTURES) {
			Object[] kept = PICTURES.get(t);
			if (kept != null && (Integer) kept[0] == t.revision && kept[1].equals(t.picture)) return (HzImage) kept[2];
			OStack st = t.stack();
			HzImage img = null;
			if (st != null) for (String type : new String[]{"ICON", "cicn", "PICT"}) {
				int id = SpriteLayer.resourceId(st, t.picture, type);
				if (id != 0) { img = type.equals("ICON") ? HzImages.icon(st, id) : HzImages.resource(st, id, type); if (img != null) break; }
			}
			if (img == null && st != null) img = HzImages.file(st, t.picture); // (a picture file of the stack by its name)
			PICTURES.put(t, new Object[]{t.revision, t.picture, img});
			return img;
		}
	}
	static int columns(OTileset t) {
		HzImage p = picture(t);
		if (p == null) return 0;
		return Math.max(0, (p.width - 2 * t.margin + t.spacing) / (t.tileW + t.spacing));
	}
	static int tileCount(OTileset t) {
		HzImage p = picture(t);
		if (p == null) return 0;
		int rows = Math.max(0, (p.height - 2 * t.margin + t.spacing) / (t.tileH + t.spacing));
		return columns(t) * rows;
	}

	// ================================================================== the tile editor (§3.5)

	/** The layer the IDE's tile tool paints (drawn even when hidden; the game clock stands still), or null */
	static volatile OTileLayer editLayer;
	/** The tile tool is on (the game clock stands still, as with the other editing tools) */
	static volatile boolean editing;
	/** The other layers drawn faint while one is painted */
	static volatile boolean dimOthers;
	/** How faint the other layers are drawn while one is painted (0..1), or 1 */
	static float editAlpha(OTileLayer l) { OTileLayer e = editLayer; return e != null && dimOthers && l != e ? 0.35f : 1f; }

	// ================================================================== layers of a card

	/** The tile layers a card shows: its background's, then its own */
	static List<OTileLayer> shown(OCard cd) {
		List<OTileLayer> out = new ArrayList<>();
		if (cd == null) return out;
		if (cd.bg != null) out.addAll(cd.bg.tileLayers);
		out.addAll(cd.tileLayers);
		return out;
	}
	static boolean any(OCard cd) { return cd != null && (!cd.tileLayers.isEmpty() || cd.bg != null && !cd.bg.tileLayers.isEmpty()); }

	static OTileLayer find(OCardBase owner, String ref, boolean byId) {
		if (owner == null) return null;
		String r = ref.trim();
		if (byId) { for (OTileLayer l : owner.tileLayers) if (Integer.toString(l.id).equals(r)) return l; return null; }
		for (OTileLayer l : owner.tileLayers) if (!l.name.isEmpty() && l.name.equalsIgnoreCase(r)) return l;
		if (!r.isEmpty() && r.length() < 9 && r.chars().allMatch(Character::isDigit)) {
			int n = Integer.parseInt(r);
			if (n >= 1 && n <= owner.tileLayers.size()) return owner.tileLayers.get(n - 1);
		}
		return null;
	}
	/** A layer the card shows by name, number or id (its own first), or by long id text; null: none */
	static OTileLayer find(OCard cd, String ref) {
		if (cd == null || ref == null) return null;
		String r = ref.trim();
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^(card |bkgnd |background |bg )?tilelayer2d (id )?(\"?)([^\"]*)\\3").matcher(r);
		boolean byId = false;
		OCardBase only = null;
		if (m.find()) {
			if (m.group(1) != null) only = m.group(1).toLowerCase(java.util.Locale.ROOT).startsWith("card") ? cd : cd.bg;
			byId = m.group(2) != null;
			r = m.group(4);
		}
		for (OCardBase o : only != null ? new OCardBase[]{only} : new OCardBase[]{cd, cd.bg}) {
			OTileLayer l = find(o, r, byId);
			if (l != null) return l;
		}
		return null;
	}

	static OTileLayer create(OCardBase owner, String name, OTileset ts, int cols, int rows) throws xTalkException {
		if ((long) cols * rows > OTileLayer.MAX_CELLS || cols < 0 || rows < 0) throw new xTalkException("A tile layer has at most {0} cells", Integer.toString(OTileLayer.MAX_CELLS));
		int id = SpriteLayer.nextId(owner);
		OTileLayer l = new OTileLayer(owner, id);
		l.name = name == null ? "" : name;
		l.tilesetId = ts == null ? 0 : ts.id;
		l.cols = cols; l.rows = rows; l.cells = new int[cols * rows];
		owner.tileLayers.add(l);
		owner.changed = true;
		if (owner instanceof OCard cd && cd.stack != null && cd.stack.curCard == cd || owner instanceof OBackground && owner.stack != null && owner.stack.curCard != null && owner.stack.curCard.bg == owner)
			UiHost.get().spriteLayerBuilt(owner.stack.curCard);
		return l;
	}
	/** spawn tileLayer2D (GODOT-NODES-SPEC-ja.md §9.6): as create tileLayer2D, for this visit of the card: not saved, the card
	 *  not changed by it or its cells, gone when the card is left */
	static OTileLayer spawn(OCardBase owner, OCard cd, String name, OTileset ts, int cols, int rows) throws xTalkException {
		if ((long) cols * rows > OTileLayer.MAX_CELLS || cols < 0 || rows < 0) throw new xTalkException("A tile layer has at most {0} cells", Integer.toString(OTileLayer.MAX_CELLS));
		SpriteLayer.follow(cd);
		OTileLayer l = new OTileLayer(owner, SpriteLayer.spawnIdFor());
		l.spawned = true;
		l.name = name == null ? "" : name;
		l.tilesetId = ts == null ? 0 : ts.id;
		l.cols = cols; l.rows = rows; l.cells = new int[cols * rows];
		owner.tileLayers.add(l);
		SpriteLayer.noteSpawned(l);
		UiHost.get().spriteLayerBuilt(cd);
		return l;
	}
	static void delete(OTileLayer l) {
		OCardBase o = l.owner();
		if (o == null) return;
		repaint(l);
		o.tileLayers.remove(l);
		if (l.spawned) SpriteLayer.forgetSpawned(l); else o.changed = true;
		synchronized (CHUNKS) { CHUNKS.remove(l); }
	}

	// ================================================================== cells and the stage

	/** The stage rectangle of a cell (left, top, right, bottom) */
	static double[] cellRect(OTileLayer l, int c, int r) {
		OTileset ts = l.tileset();
		int tw = ts == null ? 16 : ts.tileW, th = ts == null ? 16 : ts.tileH;
		double x = l.originX + (double) c * tw, y = l.originY + (double) r * th;
		return new double[]{x, y, x + tw, y + th};
	}
	/** The cell at a stage point (col, row; may be outside the layer) */
	static int[] cellAt(OTileLayer l, double x, double y) {
		OTileset ts = l.tileset();
		int tw = ts == null ? 16 : ts.tileW, th = ts == null ? 16 : ts.tileH;
		return new int[]{(int) Math.floor((x - l.originX) / tw), (int) Math.floor((y - l.originY) / th)};
	}
	/** The layer a point question goes to without one named: the front visible layer with a tile there, else the front hidden one */
	static OTileLayer layerAt(OCard cd, double x, double y) {
		List<OTileLayer> all = shown(cd);
		OTileLayer hidden = null;
		for (int i = all.size() - 1; i >= 0; i--) {
			OTileLayer l = all.get(i);
			int[] c = cellAt(l, x, y);
			if (l.cell(c[0], c[1]) == 0) continue;
			if (l.getVisible()) return l;
			if (hidden == null) hidden = l;
		}
		return hidden;
	}

	// ================================================================== drawing: chunks

	/** A layer's chunks: chunk index → its picture (null: empty), which need making again */
	private static final class Chunks {
		int tilesetRevision = -1, cols, rows, tw, th;
		final Map<Long, HzImage> pictures = new HashMap<>();
		final java.util.Set<Long> stale = new java.util.HashSet<>();
		/** chunks that have an animated tile, and the tile frames they were made with */
		final Map<Long, Long> animatedAt = new HashMap<>();
	}
	private static final Map<OTileLayer, Chunks> CHUNKS = new java.util.WeakHashMap<>();
	private static long key(int cx, int cy) { return ((long) cx << 32) ^ (cy & 0xffffffffL); }

	static int chunkCols(OTileset ts) { return Math.max(1, CHUNK / Math.max(1, ts.tileW)); }
	static int chunkRows(OTileset ts) { return Math.max(1, CHUNK / Math.max(1, ts.tileH)); }

	/** Cells changed: their chunks are made again (in place) when next drawn, and drawn again there */
	static void cellsChanged(OTileLayer l, int c0, int r0, int c1, int r1) {
		OTileset ts = l.tileset();
		synchronized (CHUNKS) {
			Chunks ch = CHUNKS.get(l);
			if (ch != null && ts != null && ch.cols == l.cols && ch.rows == l.rows) {
				int ccx = chunkCols(ts), ccy = chunkRows(ts);
				for (int cy = Math.max(0, r0) / ccy; cy <= Math.max(0, r1) / ccy; cy++)
					for (int cx = Math.max(0, c0) / ccx; cx <= Math.max(0, c1) / ccx; cx++) ch.stale.add(key(cx, cy));
			} else CHUNKS.remove(l);
		}
		if (ts == null) { repaint(l); return; }
		double[] a = cellRect(l, Math.max(0, c0), Math.max(0, r0)), b = cellRect(l, Math.min(l.cols - 1, c1), Math.min(l.rows - 1, r1));
		repaintStage(l, a[0], a[1], b[2], b[3]);
	}
	static void tilesetChanged(OTileset t) {
		synchronized (CHUNKS) { CHUNKS.entrySet().removeIf(e -> e.getKey().tilesetId == t.id); }
		OStack st = t.stack();
		if (st != null && st.curCard != null && Host.get().hasCardWindow()) UiHost.get().spritesChanged(st.curCard, 0, 0, st.width, st.height);
	}
	static void repaint(OTileLayer l) {
		OStack st = l.stack();
		if (st != null && st.curCard != null && Host.get().hasCardWindow()) UiHost.get().spritesChanged(st.curCard, 0, 0, st.width, st.height);
	}
	/** Draws a stage rectangle of the layer again (where it is on the card now) */
	private static void repaintStage(OTileLayer l, double left, double top, double right, double bottom) {
		OStack st = l.stack();
		OCardBase o = l.owner();
		if (st == null || st.curCard == null || o != st.curCard && o != st.curCard.bg || !Host.get().hasCardWindow()) return;
		OCard cd = st.curCard;
		if (CameraShake.active(cd)) return; // (the whole layer is drawn again at each step while it shakes)
		double z = cd.spriteZoom, sx = SpriteLayer.viewX(cd, l.parallaxX), sy = SpriteLayer.viewY(cd, l.parallaxY);
		int x0 = (int) Math.floor((left - sx) * z) - 1, y0 = (int) Math.floor((top - sy) * z) - 1;
		int x1 = (int) Math.ceil((right - sx) * z) + 1, y1 = (int) Math.ceil((bottom - sy) * z) + 1;
		x0 = Math.max(0, x0); y0 = Math.max(0, y0); x1 = Math.min(st.width, x1); y1 = Math.min(st.height, y1);
		if (x1 > x0 && y1 > y0) UiHost.get().spritesChanged(cd, x0, y0, x1 - x0, y1 - y0);
	}

	/** A chunk to draw: its picture and where on the card (card pixels, the layer's scroll and zoom in) */
	record Piece(HzImage picture, int x, int y, int w, int h) {}

	/** The chunks of a layer on the card's screen now, made or made again as needed */
	static List<Piece> pieces(OCard cd, OTileLayer l) {
		List<Piece> out = new ArrayList<>();
		OTileset ts = l.tileset();
		OStack st = cd.stack;
		if (ts == null || st == null || l.cols == 0 || l.rows == 0 || !l.getVisible() && l != editLayer || l.opacity <= 0 && l != editLayer) return out;
		HzImage pic = picture(ts);
		if (pic == null) return out;
		double z = cd.spriteZoom, sx = SpriteLayer.viewX(cd, l.parallaxX), sy = SpriteLayer.viewY(cd, l.parallaxY); // (its parallax and pixel snap, §5.1, §5.3)
		int ccx = chunkCols(ts), ccy = chunkRows(ts), cw = ccx * ts.tileW, chh = ccy * ts.tileH;
		// the stage rectangle on the screen
		double vl = sx, vt = sy, vr = sx + st.width / z, vb = sy + st.height / z;
		int cx0 = (int) Math.floor((vl - l.originX) / cw), cy0 = (int) Math.floor((vt - l.originY) / chh);
		int cx1 = (int) Math.floor((vr - l.originX) / cw), cy1 = (int) Math.floor((vb - l.originY) / chh);
		int nx = (l.cols + ccx - 1) / ccx, ny = (l.rows + ccy - 1) / ccy;
		cx0 = Math.max(0, cx0); cy0 = Math.max(0, cy0); cx1 = Math.min(nx - 1, cx1); cy1 = Math.min(ny - 1, cy1);
		long frameKey = animationKey(ts);
		synchronized (CHUNKS) {
			Chunks ch = CHUNKS.get(l);
			if (ch == null || ch.tilesetRevision != ts.revision || ch.cols != l.cols || ch.rows != l.rows || ch.tw != ts.tileW || ch.th != ts.tileH) {
				ch = new Chunks();
				ch.tilesetRevision = ts.revision; ch.cols = l.cols; ch.rows = l.rows; ch.tw = ts.tileW; ch.th = ts.tileH;
				CHUNKS.put(l, ch);
			}
			for (int cy = cy0; cy <= cy1; cy++) for (int cx = cx0; cx <= cx1; cx++) {
				long k = key(cx, cy);
				HzImage img = ch.pictures.get(k);
				boolean made = ch.pictures.containsKey(k);
				Long anim = ch.animatedAt.get(k);
				if (!made || ch.stale.remove(k) || anim != null && anim != frameKey) {
					img = make(l, ts, pic, cx * ccx, cy * ccy, ccx, ccy, img, ch, k, frameKey);
					ch.pictures.put(k, img);
				}
				if (img == null) continue;
				double stageX = l.originX + (double) cx * cw, stageY = l.originY + (double) cy * chh;
				int x0 = (int) Math.round((stageX - sx) * z), y0 = (int) Math.round((stageY - sy) * z);
				int x1 = (int) Math.round((stageX + img.width - sx) * z), y1 = (int) Math.round((stageY + img.height - sy) * z);
				out.add(new Piece(img, x0, y0, x1 - x0, y1 - y0));
			}
		}
		return out;
	}

	/** Makes a chunk's picture (into the one it had, when it had one of that size); null when it has no tile */
	private static HzImage make(OTileLayer l, OTileset ts, HzImage pic, int c0, int r0, int ccx, int ccy, HzImage into, Chunks ch, long k, long frameKey) {
		int cols = Math.min(ccx, l.cols - c0), rows = Math.min(ccy, l.rows - r0);
		int tw = ts.tileW, th = ts.tileH, w = cols * tw, h = rows * th;
		int pcols = Math.max(1, (pic.width - 2 * ts.margin + ts.spacing) / (tw + ts.spacing));
		boolean any = false, animated = false;
		for (int r = 0; r < rows && !any; r++) for (int c = 0; c < cols; c++) if (l.cells[(r0 + r) * l.cols + c0 + c] != 0) { any = true; break; }
		if (!any) { ch.animatedAt.remove(k); return null; }
		HzImage img = into != null && into.width == w && into.height == h ? into : new HzImage(w, h);
		int[] px = img.argb;
		java.util.Arrays.fill(px, 0);
		for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
			int v = l.cells[(r0 + r) * l.cols + c0 + c];
			int n = v & OTileLayer.TILE;
			if (n == 0) continue;
			int shown = shownTile(ts, n);
			if (shown != n) animated = true;
			else if (!ts.tileProperty(n, "frames").isEmpty()) animated = true;
			int idx = shown - 1;
			int sx0 = ts.margin + (idx % pcols) * (tw + ts.spacing), sy0 = ts.margin + (idx / pcols) * (th + ts.spacing);
			if (sx0 + tw > pic.width || sy0 + th > pic.height || idx < 0) continue;
			boolean fh = (v & OTileLayer.FLIP_H) != 0, fv = (v & OTileLayer.FLIP_V) != 0, fd = (v & OTileLayer.FLIP_D) != 0;
			int dx0 = c * tw, dy0 = r * th;
			for (int y = 0; y < th; y++) for (int x = 0; x < tw; x++) {
				// (Tiled flips the anti-diagonal first, then horizontally, then vertically: undone the other way round, as TileMaps draws)
				int u = x, t = y;
				if (fv) t = th - 1 - t;
				if (fh) u = tw - 1 - u;
				if (fd) { int s = u; u = t; t = s; if (tw != th) { u = Math.min(u, tw - 1); t = Math.min(t, th - 1); } }
				int p = pic.argb[(sy0 + t) * pic.width + sx0 + u];
				if ((p >>> 24) == 0) continue;
				px[(dy0 + y) * w + dx0 + x] = p;
			}
		}
		if (animated) ch.animatedAt.put(k, frameKey); else ch.animatedAt.remove(k);
		if (img == into) img.repainted(); else img.changed();
		return img;
	}

	// ================================================================== animated tiles (frames, rate)

	/** The game's tile time (seconds), moved by the loop's steps */
	private static volatile double animSeconds;
	static void step(OCard cd, double dt) {
		if (!animated(cd)) return;
		Map<OTileset, Long> before = new HashMap<>();
		for (OTileLayer l : shown(cd)) { OTileset ts = l.tileset(); if (ts != null) before.putIfAbsent(ts, animationKey(ts)); }
		animSeconds += dt;
		for (OTileLayer l : shown(cd)) {
			OTileset ts = l.tileset();
			if (ts != null && before.containsKey(ts) && before.get(ts) != animationKey(ts)) {
				synchronized (CHUNKS) { if (!CHUNKS.containsKey(l) || CHUNKS.get(l).animatedAt.isEmpty()) continue; }
				repaint(l);
			}
		}
	}
	/** Whether the card shows a layer whose tileset animates a tile (the game loop runs for it) */
	static boolean animated(OCard cd) {
		for (OTileLayer l : shown(cd)) {
			OTileset ts = l.tileset();
			if (ts == null) continue;
			for (Map<String, String> m : ts.tiles.values()) if (m.containsKey("frames")) return true;
		}
		return false;
	}
	/** The tile an animated tile shows now (itself when it is not animated) */
	static int shownTile(OTileset ts, int n) {
		Map<String, String> m = ts.tiles.get(n);
		String f = m == null ? null : m.get("frames");
		if (f == null || f.isBlank()) return n;
		String[] it = f.split(",");
		double rate = 8;
		String rt = m.get("rate");
		if (rt != null) try { rate = Double.parseDouble(rt.trim()); } catch (NumberFormatException e) { }
		if (!(rate > 0)) return n;
		int i = (int) (Math.floor(animSeconds * rate) % it.length);
		try { return Integer.parseInt(it[i].trim()); } catch (NumberFormatException e) { return n; }
	}
	/** A number that changes when any animated tile of the tileset shows another frame */
	private static long animationKey(OTileset ts) {
		long k = 17;
		for (Map.Entry<Integer, Map<String, String>> e : ts.tiles.entrySet()) if (e.getValue().containsKey("frames")) k = k * 31 + shownTile(ts, e.getKey());
		return k;
	}

	/** Draws a layer (CardRenderer, the browser and the headless core; the desktop's SpriteView draws the same pieces) */
	static void draw(Gfx g, OCard cd, OTileLayer l) {
		List<Piece> ps = pieces(cd, l);
		if (ps.isEmpty()) return;
		FrameKey key = g instanceof FrameKey k ? k : null;
		int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
		for (Piece p : ps) { left = Math.min(left, p.x()); top = Math.min(top, p.y()); right = Math.max(right, p.x() + p.w()); bottom = Math.max(bottom, p.y() + p.h()); }
		if (key != null) key.beginItem(l, left, top, right, bottom);
		g.save();
		try {
			float alpha = (float) Math.min(1, l.opacity / 100);
			if (alpha < 1) g.setAlpha(alpha);
			for (Piece p : ps) {
				if (p.w() == p.picture().width && p.h() == p.picture().height) g.drawImage(p.picture(), p.x(), p.y());
				else g.drawImage(p.picture(), p.x(), p.y(), p.w(), p.h(), false);
			}
		} finally {
			g.restore();
			if (key != null) key.endItem();
		}
	}

	// ================================================================== collisions (§3.3)

	/** A typed tile a sprite came onto in this step: the sprite, the type, the cell and the layer */
	record TileHit(OSprite sprite, String type, int col, int row, OTileLayer layer) {}
	/** The typed cells each sprite's hit box is on (to tell only those it came onto) */
	private static final Map<OSprite, java.util.Set<Long>> ON = new java.util.WeakHashMap<>();
	private static final double EPS = 1e-6;

	/** The layers that count for hits on the card (their tileset has solid, platform or typed tiles) */
	static List<OTileLayer> hitLayers(OCard cd) {
		List<OTileLayer> out = new ArrayList<>();
		for (OTileLayer l : shown(cd)) { OTileset ts = l.tileset(); if (ts != null && ts.anyHits()) out.add(l); } // (a hidden layer still hits: a collision layer)
		return out;
	}

	/**
	 * Moves a sprite whose tileCollide is solid by dx, dy: x first, then y, stopped before the solid tiles of the card's layers
	 * (platform tiles only when it comes down onto them from above), the speed towards a wall it stopped at made 0; then its
	 * contacts (the sides it touches) are kept in it.
	 */
	static void move(OSprite s, OCard cd, double dx, double dy, List<OTileLayer> layers) {
		s.tileContacts = 0;
		if (dx != 0) {
			double[] box = s.hitRect();
			double stop = sweepX(layers, box, dx);
			s.x += stop;
			if (Math.abs(stop - dx) > EPS) { s.vx = 0; s.tileContacts |= dx > 0 ? OSprite.RIGHT : OSprite.LEFT; }
		}
		if (dy != 0) {
			double[] box = s.hitRect();
			double stop = sweepY(layers, box, dy);
			s.y += stop;
			if (Math.abs(stop - dy) > EPS) { s.vy = 0; s.tileContacts |= dy > 0 ? OSprite.DOWN : OSprite.UP; }
		}
		// touching without moving into it (standing still on the ground, against a wall)
		double[] b = s.hitRect();
		if (blocked(layers, new double[]{b[0], b[3], b[2], b[3] + 0.5}, true, b[3])) s.tileContacts |= OSprite.DOWN;
		if (blocked(layers, new double[]{b[0], b[1] - 0.5, b[2], b[1]}, false, 0)) s.tileContacts |= OSprite.UP;
		if (blocked(layers, new double[]{b[0] - 0.5, b[1], b[0], b[3]}, false, 0)) s.tileContacts |= OSprite.LEFT;
		if (blocked(layers, new double[]{b[2], b[1], b[2] + 0.5, b[3]}, false, 0)) s.tileContacts |= OSprite.RIGHT;
	}

	/** How far a box may move along x (towards dx) before a solid tile */
	private static double sweepX(List<OTileLayer> layers, double[] box, double dx) {
		double allowed = dx;
		for (OTileLayer l : layers) {
			OTileset ts = l.tileset();
			int tw = ts.tileW, th = ts.tileH;
			double from = dx > 0 ? box[2] : box[0], to = from + dx;
			int r0 = (int) Math.floor((box[1] - l.originY) / th), r1 = (int) Math.floor((box[3] - EPS - l.originY) / th);
			int c0 = (int) Math.floor(((dx > 0 ? from : to) - l.originX) / tw), c1 = (int) Math.floor(((dx > 0 ? to : from) - EPS - l.originX) / tw);
			for (int r = Math.max(0, r0); r <= Math.min(l.rows - 1, r1); r++) for (int c = Math.max(0, c0); c <= Math.min(l.cols - 1, c1); c++) {
				int n = l.cells[r * l.cols + c] & OTileLayer.TILE;
				if (n == 0 || !ts.solid(n)) continue;
				double left = l.originX + (double) c * tw, right = left + tw;
				if (dx > 0 && left >= from - EPS) allowed = Math.min(allowed, left - from);
				if (dx < 0 && right <= from + EPS) allowed = Math.max(allowed, right - from);
			}
		}
		return allowed;
	}
	/** How far a box may move along y before a solid tile, or a platform tile it comes down onto from above */
	private static double sweepY(List<OTileLayer> layers, double[] box, double dy) {
		double allowed = dy;
		for (OTileLayer l : layers) {
			OTileset ts = l.tileset();
			int tw = ts.tileW, th = ts.tileH;
			double from = dy > 0 ? box[3] : box[1], to = from + dy;
			int c0 = (int) Math.floor((box[0] - l.originX) / tw), c1 = (int) Math.floor((box[2] - EPS - l.originX) / tw);
			int r0 = (int) Math.floor(((dy > 0 ? from : to) - l.originY) / th), r1 = (int) Math.floor(((dy > 0 ? to : from) - EPS - l.originY) / th);
			for (int r = Math.max(0, r0); r <= Math.min(l.rows - 1, r1); r++) for (int c = Math.max(0, c0); c <= Math.min(l.cols - 1, c1); c++) {
				int n = l.cells[r * l.cols + c] & OTileLayer.TILE;
				if (n == 0) continue;
				boolean solid = ts.solid(n), platform = !solid && ts.platform(n);
				if (!solid && !platform) continue;
				double top = l.originY + (double) r * th, bottom = top + th;
				if (dy > 0 && top >= from - EPS) allowed = Math.min(allowed, top - from); // (a platform only from above: its top below the feet)
				if (dy < 0 && solid && bottom <= from + EPS) allowed = Math.max(allowed, bottom - from);
			}
		}
		return allowed;
	}
	/** Whether a thin box meets a solid tile (or, with platforms, a platform whose top is at feet) */
	private static boolean blocked(List<OTileLayer> layers, double[] box, boolean platforms, double feet) {
		for (OTileLayer l : layers) {
			OTileset ts = l.tileset();
			int tw = ts.tileW, th = ts.tileH;
			int c0 = (int) Math.floor((box[0] + EPS - l.originX) / tw), c1 = (int) Math.floor((box[2] - EPS - l.originX) / tw);
			int r0 = (int) Math.floor((box[1] + EPS - l.originY) / th), r1 = (int) Math.floor((box[3] - EPS - l.originY) / th);
			for (int r = Math.max(0, r0); r <= Math.min(l.rows - 1, r1); r++) for (int c = Math.max(0, c0); c <= Math.min(l.cols - 1, c1); c++) {
				int n = l.cells[r * l.cols + c] & OTileLayer.TILE;
				if (n == 0) continue;
				if (ts.solid(n)) return true;
				if (platforms && ts.platform(n) && Math.abs(l.originY + (double) r * th - feet) < 0.01) return true;
			}
		}
		return false;
	}

	/** The typed tiles a sprite's hit box came onto since the last step (each told once until it leaves and comes again) */
	static void typedHits(OSprite s, List<OTileLayer> layers, List<TileHit> out) {
		double[] b = s.hitRect();
		java.util.Set<Long> now = new java.util.HashSet<>();
		java.util.Set<Long> was = ON.get(s);
		for (int li = 0; li < layers.size(); li++) {
			OTileLayer l = layers.get(li);
			OTileset ts = l.tileset();
			int tw = ts.tileW, th = ts.tileH;
			int c0 = (int) Math.floor((b[0] - l.originX) / tw), c1 = (int) Math.floor((b[2] - EPS - l.originX) / tw);
			int r0 = (int) Math.floor((b[1] - l.originY) / th), r1 = (int) Math.floor((b[3] - EPS - l.originY) / th);
			for (int r = Math.max(0, r0); r <= Math.min(l.rows - 1, r1); r++) for (int c = Math.max(0, c0); c <= Math.min(l.cols - 1, c1); c++) {
				int n = l.cells[r * l.cols + c] & OTileLayer.TILE;
				if (n == 0) continue;
				String type = ts.type(n);
				if (type.isEmpty()) continue;
				long k = ((long) li << 48) ^ ((long) c << 24) ^ r;
				now.add(k);
				if (was == null || !was.contains(k)) out.add(new TileHit(s, type, c, r, l));
			}
		}
		if (now.isEmpty()) ON.remove(s); else ON.put(s, now);
	}
}
