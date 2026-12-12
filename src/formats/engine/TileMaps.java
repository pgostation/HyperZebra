import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 2D tile maps (ENGINE-ASSETS-SPEC-ja.md §5.2, F3): Tiled (.tmx with its .tsx tilesets: CSV, XML and base64 data, zlib
 * and gzip, infinite maps' chunks, flipped tiles, group layers, object and image layers, tile properties and collision
 * shapes) and LDtk (.ldtk with its levels, external .ldtkl levels too: tile, auto and IntGrid layers, entities, tileset
 * custom data and enum tags) read into one form, and drawn into pixels: orthogonal and isometric Tiled maps, LDtk levels.
 * The pictures of the tilesets come from the caller (the package's files). Broken data is an IllegalArgumentException.
 */
final class TileMaps {
	private TileMaps() {}

	static final int MAX_CELLS = 1 << 22, MAX_PIXELS = 1 << 26;
	static final int FLIP_H = 0x80000000, FLIP_V = 0x40000000, FLIP_D = 0x20000000, GID = 0x0FFFFFFF;

	/** The pixels of a picture file of the package (path relative to the package), or null */
	interface Pictures { int[] picture(String path, int[] size); }
	/** The text of another file of the package, or null */
	interface Texts { String text(String path); }

	static final class Tileset {
		int firstGid = 1, tileW, tileH, spacing, margin, columns, count;
		String name = "", image;
		/** a collection's own pictures, by local id */
		final Map<Integer,String> images = new LinkedHashMap<>();
		/** a tile's properties ("type" and "collision" among them) */
		final Map<Integer,Map<String,String>> props = new LinkedHashMap<>();
		int[] pixels; int pw, ph;
		final Map<Integer,int[]> own = new LinkedHashMap<>(); final Map<Integer,int[]> ownSize = new LinkedHashMap<>();
	}
	static final class Obj { String name = "", type = ""; double x, y, w, h; boolean point; final Map<String,String> props = new LinkedHashMap<>(); }
	static final class Layer {
		String name = "", kind = "tiles"; boolean visible = true; double opacity = 1; double ox, oy;
		/** its depth among the sprites (Godot: its z_index); NaN: one more than the layer under it */
		double depth = Double.NaN;
		int[] cells; // gids, w*h (tile layers); LDtk: placed tiles instead
		final List<int[]> placed = new ArrayList<>(); // LDtk: {px x, px y, src x, src y, flip bits, tileset index}
		int[] values; // LDtk IntGrid
		final List<Obj> objects = new ArrayList<>();
		String image;
	}
	static final class Map2D {
		String name = "", orientation = "orthogonal";
		int width, height, tileW, tileH, background = 0;
		final List<Tileset> tilesets = new ArrayList<>(); final List<Layer> layers = new ArrayList<>();
		/** names of LDtk IntGrid values (value → name) */
		final Map<Integer,String> valueNames = new LinkedHashMap<>();
		final List<String> notes = new ArrayList<>();
		/** The column and row of the source map the first cell is (Godot's cells before the used ones are cut away) */
		int cellX, cellY;
		int pixelWidth() { return orientation.equals("isometric") ? (width + height) * tileW / 2 : width * tileW; }
		int pixelHeight() { return orientation.equals("isometric") ? (width + height) * tileH / 2 + maxTileH() - tileH : height * tileH + maxTileH() - tileH; }
		int maxTileH() { int m = tileH; for (Tileset t : tilesets) m = Math.max(m, t.tileH); return m; }
	}

	// ============================================================ Tiled

	static Map2D tmx(String text, String path, Texts texts) {
		Node root = xml(text);
		if (!root.name.equals("map")) throw new IllegalArgumentException("This is not a Tiled map");
		Map2D m = new Map2D();
		m.name = stem(path);
		m.orientation = root.attr("orientation", "orthogonal");
		m.width = root.num("width", 0); m.height = root.num("height", 0);
		m.tileW = root.num("tilewidth", 16); m.tileH = root.num("tileheight", 16);
		m.background = colour(root.attr("backgroundcolor", ""), 0);
		boolean infinite = root.num("infinite", 0) == 1;
		if (!m.orientation.equals("orthogonal") && !m.orientation.equals("isometric")) m.notes.add("orientation " + m.orientation + " drawn as orthogonal");
		String dir = dir(path);
		for (Node c : root.kids) if (c.name.equals("tileset")) {
			Tileset t;
			String src = c.attr("source", "");
			if (!src.isEmpty()) {
				String p = join(dir, src);
				String tsx = texts.text(p);
				if (tsx == null) { m.notes.add("tileset " + src + " is missing"); continue; }
				t = tileset(xml(tsx), dir(p));
			} else t = tileset(c, dir);
			t.firstGid = c.num("firstgid", 1);
			m.tilesets.add(t);
		}
		// infinite maps: the chunks' extent
		int minX = 0, minY = 0;
		if (infinite) {
			int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
			for (Node l : flat(root)) if (l.name.equals("layer")) { Node d = l.child("data"); if (d != null) for (Node ch : d.kids) if (ch.name.equals("chunk")) {
				x0 = Math.min(x0, ch.num("x", 0)); y0 = Math.min(y0, ch.num("y", 0));
				x1 = Math.max(x1, ch.num("x", 0) + ch.num("width", 0)); y1 = Math.max(y1, ch.num("y", 0) + ch.num("height", 0));
			} }
			if (x0 != Integer.MAX_VALUE) { minX = x0; minY = y0; m.width = x1 - x0; m.height = y1 - y0; }
		}
		if (m.width < 1 || m.height < 1 || (long) m.width * m.height > MAX_CELLS) throw new IllegalArgumentException("The map is too large");
		for (Node l : flat(root)) {
			switch (l.name) {
				case "layer": {
					Layer ly = layer(l);
					ly.cells = new int[m.width * m.height];
					Node d = l.child("data");
					if (d != null) {
						if (infinite) {
							for (Node ch : d.kids) if (ch.name.equals("chunk")) {
								int cw = ch.num("width", 0), cx = ch.num("x", 0) - minX, cy = ch.num("y", 0) - minY;
								int[] g = data(ch, d.attr("encoding", ""), d.attr("compression", ""), cw * ch.num("height", 0));
								for (int i = 0; i < g.length; i++) { int x = cx + i % cw, y = cy + i / cw; if (x >= 0 && y >= 0 && x < m.width && y < m.height) ly.cells[y * m.width + x] = g[i]; }
							}
						} else {
							int[] g = data(d, d.attr("encoding", ""), d.attr("compression", ""), m.width * m.height);
							System.arraycopy(g, 0, ly.cells, 0, Math.min(g.length, ly.cells.length));
						}
					}
					m.layers.add(ly);
					break;
				}
				case "objectgroup": {
					Layer ly = layer(l);
					ly.kind = "objects";
					for (Node o : l.kids) if (o.name.equals("object")) {
						Obj ob = new Obj();
						ob.name = o.attr("name", ""); ob.type = o.attr("type", o.attr("class", ""));
						ob.x = o.dbl("x", 0); ob.y = o.dbl("y", 0); ob.w = o.dbl("width", 0); ob.h = o.dbl("height", 0);
						ob.point = o.child("point") != null;
						if (o.attr("gid", null) != null && ob.h > 0) ob.y -= ob.h; // a tile object stands on its point
						props(o, ob.props);
						ly.objects.add(ob);
					}
					m.layers.add(ly);
					break;
				}
				case "imagelayer": {
					Layer ly = layer(l);
					ly.kind = "image";
					Node img = l.child("image");
					if (img != null) ly.image = join(dir, img.attr("source", ""));
					m.layers.add(ly);
					break;
				}
				default:
			}
		}
		return m;
	}

	private static Tileset tileset(Node n, String dir) {
		Tileset t = new Tileset();
		t.name = n.attr("name", "");
		t.tileW = n.num("tilewidth", 16); t.tileH = n.num("tileheight", 16);
		t.spacing = n.num("spacing", 0); t.margin = n.num("margin", 0);
		t.columns = n.num("columns", 0); t.count = n.num("tilecount", 0);
		Node img = n.child("image");
		if (img != null) t.image = join(dir, img.attr("source", ""));
		for (Node tile : n.kids) if (tile.name.equals("tile")) {
			int id = tile.num("id", 0);
			Map<String,String> p = new LinkedHashMap<>();
			String type = tile.attr("type", tile.attr("class", ""));
			if (!type.isEmpty()) p.put("type", type);
			props(tile, p);
			if (tile.child("objectgroup") != null) p.put("collision", "true");
			if (!p.isEmpty()) t.props.put(id, p);
			Node ti = tile.child("image");
			if (ti != null) t.images.put(id, join(dir, ti.attr("source", "")));
		}
		return t;
	}
	private static Layer layer(Node l) {
		Layer ly = new Layer();
		ly.name = l.attr("name", "");
		ly.visible = l.num("visible", 1) != 0 && !l.hiddenByGroup;
		ly.opacity = l.dbl("opacity", 1) * l.groupOpacity;
		ly.ox = l.dbl("offsetx", 0) + l.groupX; ly.oy = l.dbl("offsety", 0) + l.groupY;
		return ly;
	}
	private static void props(Node n, Map<String,String> into) {
		Node ps = n.child("properties");
		if (ps != null) for (Node p : ps.kids) if (p.name.equals("property")) {
			String v = p.attr("value", null);
			if (v == null) v = p.text.trim();
			into.put(p.attr("name", ""), v);
		}
	}
	/** Layers in drawing order, groups opened (their visibility, opacity and offsets passed down) */
	private static List<Node> flat(Node root) {
		List<Node> out = new ArrayList<>();
		walk(root, out, false, 1, 0, 0, 0);
		return out;
	}
	private static void walk(Node n, List<Node> out, boolean hidden, double op, double x, double y, int depth) {
		if (depth > 32) return;
		for (Node c : n.kids) {
			if (c.name.equals("group")) walk(c, out, hidden || c.num("visible", 1) == 0, op * c.dbl("opacity", 1), x + c.dbl("offsetx", 0), y + c.dbl("offsety", 0), depth + 1);
			else if (c.name.equals("layer") || c.name.equals("objectgroup") || c.name.equals("imagelayer")) {
				c.hiddenByGroup = hidden; c.groupOpacity = op; c.groupX = x; c.groupY = y;
				out.add(c);
			}
		}
	}

	private static int[] data(Node d, String enc, String comp, int n) {
		int[] out = new int[Math.max(0, n)];
		if (enc.isEmpty()) {
			int i = 0;
			for (Node t : d.kids) if (t.name.equals("tile") && i < out.length) out[i++] = (int) Long.parseLong(t.attr("gid", "0"));
			return out;
		}
		String text = d.text.trim();
		if (enc.equals("csv")) {
			int i = 0;
			for (String s : text.split(",")) { s = s.trim(); if (s.isEmpty()) continue; if (i < out.length) out[i++] = (int) Long.parseLong(s); }
			return out;
		}
		if (!enc.equals("base64")) throw new IllegalArgumentException("Unknown map data encoding: " + enc);
		byte[] raw = java.util.Base64.getMimeDecoder().decode(text);
		if (comp.equals("zlib")) raw = inflate(raw, false, n * 4);
		else if (comp.equals("gzip")) raw = inflate(raw, true, n * 4);
		else if (!comp.isEmpty()) throw new IllegalArgumentException("Map data compressed with " + comp + " cannot be read: save the map with zlib or CSV");
		for (int i = 0; i < out.length && i * 4 + 3 < raw.length; i++)
			out[i] = (raw[i * 4] & 0xff) | (raw[i * 4 + 1] & 0xff) << 8 | (raw[i * 4 + 2] & 0xff) << 16 | (raw[i * 4 + 3] & 0xff) << 24;
		return out;
	}
	private static byte[] inflate(byte[] b, boolean gzip, int size) {
		int at = 0;
		if (gzip) {
			if (b.length < 18 || (b[0] & 0xff) != 0x1f || (b[1] & 0xff) != 0x8b) throw new IllegalArgumentException("The map data is broken");
			int flags = b[3] & 0xff; at = 10;
			if ((flags & 4) != 0) at += 2 + ((b[at] & 0xff) | (b[at + 1] & 0xff) << 8);
			if ((flags & 8) != 0) while (at < b.length && b[at++] != 0) { }
			if ((flags & 16) != 0) while (at < b.length && b[at++] != 0) { }
			if ((flags & 2) != 0) at += 2;
		}
		java.util.zip.Inflater inf = new java.util.zip.Inflater(gzip);
		inf.setInput(b, at, b.length - at);
		byte[] out = new byte[size];
		try {
			int n = 0;
			while (n < size && !inf.finished()) { int k = inf.inflate(out, n, size - n); if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break; n += k; }
		} catch (java.util.zip.DataFormatException e) { throw new IllegalArgumentException("The map data is broken");
		} finally { inf.end(); }
		return out;
	}

	// ============================================================ LDtk

	/** Every level of an LDtk project */
	@SuppressWarnings("unchecked")
	static List<Map2D> ldtk(String text, String path, Texts texts) {
		Map<String,Object> root = HzJson.object(text);
		String dir = dir(path);
		Map<String,Object> defs = map(root.get("defs"));
		Map<Integer,Tileset> sets = new LinkedHashMap<>();
		for (Object o : list(defs.get("tilesets"))) {
			Map<String,Object> t = map(o);
			Tileset s = new Tileset();
			s.name = str(t.get("identifier"));
			int grid = num(t.get("tileGridSize"));
			s.tileW = s.tileH = grid;
			s.spacing = num(t.get("spacing")); s.margin = num(t.get("padding"));
			Object rel = t.get("relPath");
			if (rel instanceof String r && !r.isEmpty()) s.image = join(dir, r);
			int pw = num(t.get("pxWid"));
			s.columns = grid > 0 ? (pw - 2 * s.margin + s.spacing) / (grid + s.spacing) : 0;
			for (Object cd : list(t.get("customData"))) { Map<String,Object> c = map(cd); s.props.computeIfAbsent(num(c.get("tileId")), k -> new LinkedHashMap<>()).put("data", str(c.get("data"))); }
			for (Object et : list(t.get("enumTags"))) {
				Map<String,Object> e = map(et);
				for (Object id : list(e.get("tileIds"))) s.props.computeIfAbsent(num(id), k -> new LinkedHashMap<>()).put("tag", str(e.get("enumValueId")));
			}
			sets.put(num(t.get("uid")), s);
		}
		Map<Integer,String> names = new LinkedHashMap<>();
		for (Object o : list(defs.get("layers"))) for (Object v : list(map(o).get("intGridValues"))) {
			Map<String,Object> iv = map(v);
			String id = str(iv.get("identifier"));
			if (!id.isEmpty()) names.put(num(iv.get("value")), id);
		}
		List<Map2D> out = new ArrayList<>();
		for (Object lo : list(root.get("levels"))) {
			Map<String,Object> lv = map(lo);
			Object ext = lv.get("externalRelPath");
			if (lv.get("layerInstances") == null && ext instanceof String e && !e.isEmpty()) {
				String t = texts.text(join(dir, e));
				if (t == null) continue;
				lv = HzJson.object(t);
			}
			Map2D m = new Map2D();
			m.name = str(lv.get("identifier"));
			m.background = colour(str(lv.get("__bgColor")), 0);
			int pw = num(lv.get("pxWid")), ph = num(lv.get("pxHei"));
			List<Object> insts = list(lv.get("layerInstances"));
			int grid = 16;
			for (Object io : insts) { int g = num(map(io).get("__gridSize")); if (g > 0) { grid = g; break; } }
			m.tileW = m.tileH = grid;
			m.width = Math.max(1, (pw + grid - 1) / grid); m.height = Math.max(1, (ph + grid - 1) / grid);
			m.valueNames.putAll(names);
			List<Tileset> used = new ArrayList<>();
			// layer instances are listed top first
			for (int k = insts.size() - 1; k >= 0; k--) {
				Map<String,Object> li = map(insts.get(k));
				Layer ly = new Layer();
				ly.name = str(li.get("__identifier"));
				ly.visible = !Boolean.FALSE.equals(li.get("visible"));
				ly.opacity = li.get("__opacity") instanceof Double d ? d : 1;
				ly.ox = num(li.get("__pxTotalOffsetX")); ly.oy = num(li.get("__pxTotalOffsetY"));
				String type = str(li.get("__type"));
				int cw = num(li.get("__cWid")), lg = num(li.get("__gridSize"));
				if (type.equals("IntGrid") || type.equals("AutoLayer")) {
					List<Object> csv = list(li.get("intGridCsv"));
					if (!csv.isEmpty()) {
						ly.values = new int[m.width * m.height];
						for (int i = 0; i < csv.size(); i++) {
							int x = cw > 0 ? i % cw : 0, y = cw > 0 ? i / cw : 0;
							int cx = x * lg / grid, cy = y * lg / grid;
							if (cx < m.width && cy < m.height) ly.values[cy * m.width + cx] = num(csv.get(i));
						}
					}
				}
				Tileset ts = li.get("__tilesetDefUid") instanceof Double u ? sets.get(u.intValue()) : null;
				int tsIndex = -1;
				if (ts != null) { tsIndex = used.indexOf(ts); if (tsIndex < 0) { used.add(ts); tsIndex = used.size() - 1; } }
				for (String key : new String[]{"autoLayerTiles", "gridTiles"}) for (Object to : list(li.get(key))) {
					Map<String,Object> t = map(to);
					List<Object> px = list(t.get("px")), src = list(t.get("src"));
					if (px.size() < 2 || src.size() < 2 || tsIndex < 0) continue;
					ly.placed.add(new int[]{num(px.get(0)), num(px.get(1)), num(src.get(0)), num(src.get(1)), num(t.get("f")), tsIndex, num(t.get("t"))});
				}
				if (type.equals("Entities")) {
					ly.kind = "objects";
					for (Object eo : list(li.get("entityInstances"))) {
						Map<String,Object> e = map(eo);
						Obj ob = new Obj();
						ob.name = str(e.get("__identifier")); ob.type = ob.name;
						List<Object> px = list(e.get("px")), pv = list(e.get("__pivot"));
						ob.w = num(e.get("width")); ob.h = num(e.get("height"));
						double pvx = pv.size() > 1 && pv.get(0) instanceof Double d ? d : 0, pvy = pv.size() > 1 && pv.get(1) instanceof Double d2 ? d2 : 0;
						ob.x = (px.isEmpty() ? 0 : num(px.get(0))) - pvx * ob.w; ob.y = (px.size() < 2 ? 0 : num(px.get(1))) - pvy * ob.h;
						for (Object fo : list(e.get("fieldInstances"))) { Map<String,Object> f = map(fo); Object v = f.get("__value"); if (v != null && !(v instanceof Map) && !(v instanceof List)) ob.props.put(str(f.get("__identifier")), fmt(v)); }
						ly.objects.add(ob);
					}
				} else if (ly.values == null && ly.placed.isEmpty()) continue;
				m.layers.add(ly);
			}
			m.tilesets.addAll(used);
			// LDtk tile numbers: the tileset's own ids, one tileset counted after another
			int first = 1;
			for (Tileset t : used) { t.firstGid = first; first += Math.max(1, t.columns) * 4096; }
			out.add(m);
		}
		if (out.isEmpty()) throw new IllegalArgumentException("The LDtk project has no level");
		return out;
	}

	// ============================================================ drawing and the tile table

	/** The map's pixels (layers in order, flips, opacity, offsets); tileset pictures through pictures */
	static int[] draw(Map2D m, Pictures pictures) {
		int W = m.pixelWidth(), H = m.pixelHeight();
		if (W < 1 || H < 1 || (long) W * H > MAX_PIXELS) throw new IllegalArgumentException("The map is too large to draw");
		int[] out = new int[W * H];
		if ((m.background >>> 24) != 0) java.util.Arrays.fill(out, m.background);
		for (Tileset t : m.tilesets) {
			if (t.image != null) { int[] sz = new int[2]; t.pixels = pictures.picture(t.image, sz); t.pw = sz[0]; t.ph = sz[1]; if (t.pixels == null) m.notes.add("tileset picture " + t.image + " is missing"); }
			for (Map.Entry<Integer,String> e : t.images.entrySet()) { int[] sz = new int[2]; int[] px = pictures.picture(e.getValue(), sz); if (px != null) { t.own.put(e.getKey(), px); t.ownSize.put(e.getKey(), sz); } }
			if (t.columns <= 0 && t.pw > 0) t.columns = Math.max(1, (t.pw - 2 * t.margin + t.spacing) / (t.tileW + t.spacing));
		}
		boolean iso = m.orientation.equals("isometric");
		for (Layer ly : m.layers) {
			if (!ly.visible) continue;
			int alpha = (int) Math.round(Math.max(0, Math.min(1, ly.opacity)) * 255);
			if (ly.kind.equals("image") && ly.image != null) {
				int[] sz = new int[2]; int[] px = pictures.picture(ly.image, sz);
				if (px != null) blit(out, W, H, px, sz[0], 0, 0, sz[0], sz[1], (int) ly.ox, (int) ly.oy, 0, alpha);
				continue;
			}
			if (ly.cells != null) for (int y = 0; y < m.height; y++) for (int x = 0; x < m.width; x++) {
				int g = ly.cells[y * m.width + x];
				if ((g & GID) == 0) continue;
				Tileset t = setOf(m, g & GID);
				if (t == null) continue;
				int local = (g & GID) - t.firstGid;
				int dx, dy;
				if (iso) { dx = (x - y) * m.tileW / 2 + (m.height - 1) * m.tileW / 2; dy = (x + y) * m.tileH / 2; }
				else { dx = x * m.tileW; dy = y * m.tileH; }
				int[] own = t.own.get(local);
				if (own != null) { int[] sz = t.ownSize.get(local); blit(out, W, H, own, sz[0], 0, 0, sz[0], sz[1], dx + (int) ly.ox, dy + m.tileH - sz[1] + m.maxTileH() - m.tileH + (int) ly.oy, g, alpha); continue; }
				if (t.pixels == null || t.columns <= 0) continue;
				int sx = t.margin + (local % t.columns) * (t.tileW + t.spacing), sy = t.margin + (local / t.columns) * (t.tileH + t.spacing);
				blit(out, W, H, t.pixels, t.pw, sx, sy, t.tileW, t.tileH, dx + (int) ly.ox, dy + m.tileH - t.tileH + m.maxTileH() - m.tileH + (int) ly.oy, g, alpha);
			}
			for (int[] p : ly.placed) {
				Tileset t = m.tilesets.get(p[5]);
				if (t.pixels == null) continue;
				int flips = ((p[4] & 1) != 0 ? FLIP_H : 0) | ((p[4] & 2) != 0 ? FLIP_V : 0);
				blit(out, W, H, t.pixels, t.pw, p[2], p[3], t.tileW, t.tileH, p[0] + (int) ly.ox, p[1] + (int) ly.oy, flips | 1, alpha);
			}
		}
		return out;
	}
	private static void blit(int[] out, int W, int H, int[] src, int sw, int sx, int sy, int w, int h, int dx, int dy, int flags, int alpha) {
		boolean fh = (flags & FLIP_H) != 0, fv = (flags & FLIP_V) != 0, fd = (flags & FLIP_D) != 0;
		int sh = src.length / Math.max(1, sw);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
			// Tiled flips the anti-diagonal (a transpose) first, then horizontally, then vertically: undone the other way round
			int u = x, v = y;
			if (fv) v = h - 1 - v;
			if (fh) u = w - 1 - u;
			if (fd) { int t = u; u = v; v = t; }
			int ox = dx + x, oy = dy + y;
			if (ox < 0 || oy < 0 || ox >= W || oy >= H) continue;
			int px = sx + u, py = sy + v;
			if (px < 0 || py < 0 || px >= sw || py >= sh) continue;
			int c = src[py * sw + px];
			int a = (c >>> 24) * alpha / 255;
			if (a == 0) continue;
			out[oy * W + ox] = WebpDecoder.over(a << 24 | c & 0xffffff, out[oy * W + ox]);
		}
	}
	static Tileset setOf(Map2D m, int gid) {
		Tileset best = null;
		for (Tileset t : m.tilesets) if (t.firstGid <= gid && (best == null || t.firstGid > best.firstGid)) best = t;
		return best;
	}

	/**
	 * The tile table of the cells (x0, y0)–(x1, y1): one line a row, the cells' numbers after commas. A cell's number is
	 * the top tile layer's tile there (Tiled: its gid without the flip bits; LDtk: an IntGrid value when the level has an
	 * IntGrid layer, else the tile's number); 0 is empty.
	 */
	static String table(Map2D m, int x0, int y0, int x1, int y1) {
		StringBuilder b = new StringBuilder();
		boolean ints = false;
		for (Layer l : m.layers) if (l.values != null) ints = true;
		int[] top = new int[m.width * m.height];
		for (Layer l : m.layers) {
			if (ints) { if (l.values != null) for (int i = 0; i < top.length; i++) if (l.values[i] != 0) top[i] = l.values[i]; }
			else if (l.cells != null) { for (int i = 0; i < top.length; i++) if ((l.cells[i] & GID) != 0) top[i] = l.cells[i] & GID; }
			else for (int[] p : l.placed) {
				int cx = p[0] / Math.max(1, m.tileW), cy = p[1] / Math.max(1, m.tileH);
				if (cx < m.width && cy < m.height && cx >= 0 && cy >= 0) top[cy * m.width + cx] = m.tilesets.get(p[5]).firstGid + p[6];
			}
		}
		for (int y = y0; y < y1; y++) {
			if (y > y0) b.append('\n');
			for (int x = x0; x < x1; x++) { if (x > x0) b.append(','); b.append(top[y * m.width + x]); }
		}
		return b.toString();
	}

	/** One line a tile number that has properties: the number, a tab, name=value pairs after commas */
	static String info(Map2D m) {
		StringBuilder b = new StringBuilder();
		for (Map.Entry<Integer,String> e : m.valueNames.entrySet()) line(b, e.getKey(), Map.of("name", e.getValue()));
		for (Tileset t : m.tilesets) for (Map.Entry<Integer,Map<String,String>> e : t.props.entrySet()) line(b, t.firstGid + e.getKey(), e.getValue());
		return b.toString().trim();
	}
	private static void line(StringBuilder b, int n, Map<String,String> p) {
		b.append(n).append('\t');
		boolean first = true;
		for (Map.Entry<String,String> e : p.entrySet()) { if (!first) b.append(','); first = false; b.append(e.getKey().replace(',', ' ').replace('=', ' ')).append('=').append(e.getValue().replace(',', ' ').replace('\n', ' ')); }
		b.append('\n');
	}

	// ============================================================ small helpers

	/** A small XML tree (TMX and TSX are small and regular) */
	static final class Node {
		final String name; final Map<String,String> attrs = new LinkedHashMap<>(); final List<Node> kids = new ArrayList<>(); String text = "";
		boolean hiddenByGroup; double groupOpacity = 1, groupX, groupY;
		Node(String n) { name = n; }
		String attr(String k, String d) { String v = attrs.get(k); return v == null ? d : v; }
		int num(String k, int d) { try { return (int) Math.round(Double.parseDouble(attr(k, ""))); } catch (NumberFormatException e) { return d; } }
		double dbl(String k, double d) { try { return Double.parseDouble(attr(k, "")); } catch (NumberFormatException e) { return d; } }
		Node child(String n) { for (Node k : kids) if (k.name.equals(n)) return k; return null; }
	}
	static Node xml(String text) {
		try {
			XmlIn r = Platform.get().xmlIn(new java.io.StringReader(text));
			Node root = null;
			java.util.ArrayDeque<Node> stack = new java.util.ArrayDeque<>();
			int count = 0;
			while (r.hasNext()) {
				int ev = r.next();
				if (ev == XmlIn.START_ELEMENT) {
					if (++count > 1 << 22) throw new IllegalArgumentException("The map file is too large");
					Node n = new Node(r.getLocalName());
					for (int i = 0; i < r.getAttributeCount(); i++) n.attrs.put(r.getAttributeLocalName(i), r.getAttributeValue(i));
					if (stack.isEmpty()) root = n; else stack.peek().kids.add(n);
					stack.push(n);
				} else if (ev == XmlIn.END_ELEMENT) { if (!stack.isEmpty()) stack.pop(); }
				else if (ev == XmlIn.CHARACTERS && !stack.isEmpty() && r.hasText()) stack.peek().text += r.getText();
			}
			if (root == null) throw new IllegalArgumentException("The map file is empty");
			return root;
		} catch (XmlException e) {
			throw new IllegalArgumentException("The map file is not well-formed XML: " + e.getMessage());
		}
	}

	static int colour(String s, int d) {
		if (s == null) return d;
		s = s.trim();
		if (s.startsWith("#")) s = s.substring(1);
		try {
			if (s.length() == 6) return 0xff000000 | Integer.parseInt(s, 16);
			if (s.length() == 8) return (int) Long.parseLong(s, 16); // Tiled: #AARRGGBB
		} catch (NumberFormatException e) { /* none */ }
		return d;
	}
	static String dir(String path) { int i = path.lastIndexOf('/'); return i < 0 ? "" : path.substring(0, i + 1); }
	static String stem(String path) { String n = path.substring(path.lastIndexOf('/') + 1); int d = n.lastIndexOf('.'); return d > 0 ? n.substring(0, d) : n; }
	/** A relative path from a folder of the package, ".." resolved (never above the package) */
	static String join(String dir, String rel) {
		String p = rel.replace('\\', '/');
		if (p.startsWith("/")) p = p.substring(1);
		List<String> parts = new ArrayList<>();
		for (String s : (dir + p).split("/")) {
			if (s.isEmpty() || s.equals(".")) continue;
			if (s.equals("..")) { if (!parts.isEmpty()) parts.remove(parts.size() - 1); continue; }
			parts.add(s);
		}
		return String.join("/", parts);
	}
	@SuppressWarnings("unchecked")
	private static Map<String,Object> map(Object o) { return o instanceof Map ? (Map<String,Object>) o : new LinkedHashMap<>(); }
	@SuppressWarnings("unchecked")
	private static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<>(); }
	private static int num(Object o) { return o instanceof Double d ? (int) Math.round(d) : 0; }
	private static String str(Object o) { return o == null ? "" : o instanceof String s ? s : fmt(o); }
	private static String fmt(Object v) { if (v instanceof Double d) { double x = d; return x == Math.rint(x) && Math.abs(x) < 1e15 ? Long.toString((long) x) : Double.toString(x); } return String.valueOf(v); }
}
