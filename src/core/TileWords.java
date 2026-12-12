/**
 * The tile functions (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.4), called like an external after the stack's own handlers, as
 * the sprite ones (SpriteWords). A point is a stage point ("h,v" or h, v); without a layer named, the front tile layer the card
 * shows that has a tile there, a visible one first (tileTypeAt: the front one whose tile there has a type; solidAt: any whose
 * tile there is solid, a hidden collision layer too).
 * <pre>
 *   tileAt(h, v [, layer])          the tile number there (0: none)
 *   tileTypeAt(h, v [, layer])      its type (empty: none)
 *   solidAt(h, v [, layer])         whether a solid tile is there
 *   cellAt(h, v [, layer])          the cell there: column,row (from 0)
 *   cellRect(column, row [, layer]) the cell's stage rectangle
 *   tileMapFromText(text, key)      a text map ("#=1,-=2,o=3": one character a cell, others 0) as the cells' CSV
 *   stageLoc(h, v)                  the stage point under a card point (§5.4)
 *   cardLoc(x, y [, parallax])      the card point a stage point is drawn at
 * </pre>
 */
final class TileWords {
	private TileWords() {}

	static final java.util.Set<String> FUNCTIONS = java.util.Set.of("tileat", "tiletypeat", "solidat", "cellat", "cellrect", "tilemapfromtext", "stageloc", "cardloc");

	static boolean handles(String message, boolean isFunc) {
		return isFunc && FUNCTIONS.contains(message.toLowerCase(java.util.Locale.ROOT));
	}

	static String run(String message, String[] params) throws xTalkException {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		String[] p = params == null ? new String[0] : params;
		String m = message.toLowerCase(java.util.Locale.ROOT);
		if (m.equals("stageloc") || m.equals("cardloc")) return loc(cd, m.equals("stageloc"), p, message);
		if (m.equals("tilemapfromtext")) {
			if (p.length < 2) throw new xTalkException("Use tileMapFromText(text, \"#=1,-=2\")");
			return fromText(p[0], p[1]);
		}
		// the point (or cell) and the layer
		double a, b;
		int rest;
		if (p.length >= 1 && p[0].contains(",")) {
			String[] it = p[0].split(",");
			if (it.length != 2) throw new xTalkException("Expected a point here: {0}", p[0]);
			a = num(it[0]); b = num(it[1]); rest = 1;
		} else {
			if (p.length < 2) throw new xTalkException("Use {0}(h, v [, layer])", message);
			a = num(p[0]); b = num(p[1]); rest = 2;
		}
		OTileLayer layer = null;
		if (p.length > rest && !p[rest].isBlank()) {
			layer = TileLayers.find(cd, p[rest]);
			if (layer == null) throw new xTalkException("No such tileLayer2D: {0}", p[rest]);
		}
		if (m.equals("cellrect")) {
			if (layer == null) { java.util.List<OTileLayer> all = TileLayers.shown(cd); if (all.isEmpty()) return ""; layer = all.get(all.size() - 1); }
			double[] r = TileLayers.cellRect(layer, (int) Math.floor(a), (int) Math.floor(b));
			return OSprite.num(r[0]) + "," + OSprite.num(r[1]) + "," + OSprite.num(r[2]) + "," + OSprite.num(r[3]);
		}
		if (layer == null && (m.equals("tiletypeat") || m.equals("solidat"))) {
			// without a layer: the front one whose tile there has a type / any whose tile there is solid
			java.util.List<OTileLayer> all = TileLayers.shown(cd);
			for (int i = all.size() - 1; i >= 0; i--) {
				OTileLayer l = all.get(i);
				OTileset ts = l.tileset();
				int[] c = TileLayers.cellAt(l, a, b);
				int n = l.cell(c[0], c[1]) & OTileLayer.TILE;
				if (ts == null || n == 0) continue;
				if (m.equals("solidat") ? ts.solid(n) : !ts.type(n).isEmpty()) return m.equals("solidat") ? "true" : ts.type(n);
			}
			return m.equals("solidat") ? "false" : "";
		}
		if (layer == null) layer = TileLayers.layerAt(cd, a, b);
		if (layer == null) {
			if (m.equals("cellat")) { java.util.List<OTileLayer> all = TileLayers.shown(cd); if (all.isEmpty()) return ""; layer = all.get(all.size() - 1); }
			else return m.equals("solidat") ? "false" : m.equals("tiletypeat") ? "" : "0";
		}
		int[] c = TileLayers.cellAt(layer, a, b);
		if (m.equals("cellat")) return c[0] + "," + c[1];
		int n = layer.cell(c[0], c[1]) & OTileLayer.TILE;
		OTileset ts = layer.tileset();
		switch (m) {
			case "tileat": return Integer.toString(n);
			case "tiletypeat": return ts == null || n == 0 ? "" : ts.type(n);
			case "solidat": return Boolean.toString(ts != null && n != 0 && ts.solid(n));
		}
		return "";
	}

	/**
	 * stageLoc(h, v): the stage point under a card point (the layer's scroll and zoom taken off; a shake not counted);
	 * cardLoc(x, y [, parallax]): the card point a stage point is drawn at (moving with the scroll times the parallax, 1 as
	 * the sprites) (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.4). A point may be one parameter "h,v".
	 */
	private static String loc(OCard cd, boolean toStage, String[] p, String message) throws xTalkException {
		double a, b;
		int rest;
		if (p.length >= 1 && p[0].contains(",")) {
			String[] it = p[0].split(",");
			if (it.length != 2) throw new xTalkException("Expected a point here: {0}", p[0]);
			a = num(it[0]); b = num(it[1]); rest = 1;
		} else {
			if (p.length < 2) throw new xTalkException("Use {0}(h, v)", message);
			a = num(p[0]); b = num(p[1]); rest = 2;
		}
		if (cd == null) return OSprite.num(a) + "," + OSprite.num(b);
		double z = cd.spriteZoom;
		if (toStage) return OSprite.num(round(a / z + cd.spriteScrollX)) + "," + OSprite.num(round(b / z + cd.spriteScrollY));
		double px = 1, py = 1;
		if (p.length > rest && !p[rest].isBlank()) {
			double[] f = OTileLayer.parallax(p[rest] + (p.length > rest + 1 && !p[rest + 1].isBlank() ? "," + p[rest + 1] : ""));
			if (f == null) throw new xTalkException("parallax is a number or two (x,y): {0}", p[rest]);
			px = f[0]; py = f[1];
		}
		return OSprite.num(round((a - cd.spriteScrollX * px) * z)) + "," + OSprite.num(round((b - cd.spriteScrollY * py) * z));
	}
	private static double round(double v) { return Math.round(v * 1000) / 1000.0; }

	/** A text map as the cells' CSV: each character of each line one cell, by the key ("#=1,-=2"; others 0) */
	static String fromText(String text, String key) throws xTalkException {
		java.util.Map<Integer, String> k = new java.util.HashMap<>();
		for (String pair : key.split(",")) {
			if (pair.isEmpty()) continue;
			int eq = pair.indexOf('=', 1);
			if (eq != 1 && !(eq > 1 && pair.codePointCount(0, eq) == 1)) throw new xTalkException("A key is character=tile, apart by commas: {0}", pair);
			String v = pair.substring(eq + 1).trim();
			OTileLayer.tileValue(v);
			k.put(pair.codePointAt(0), v);
		}
		String[] lines = text.split("\r\n|\r|\n", -1);
		int rows = lines.length;
		while (rows > 0 && lines[rows - 1].isEmpty()) rows--;
		int cols = 0;
		for (int i = 0; i < rows; i++) cols = Math.max(cols, lines[i].codePointCount(0, lines[i].length()));
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < rows; i++) {
			if (i > 0) b.append('\n');
			int[] cps = lines[i].codePoints().toArray();
			for (int x = 0; x < cols; x++) {
				if (x > 0) b.append(',');
				String v = x < cps.length ? k.get(cps[x]) : null;
				b.append(v == null ? "0" : v);
			}
		}
		return b.toString();
	}

	private static double num(String t) throws xTalkException {
		try { return Double.parseDouble(t.trim()); }
		catch (NumberFormatException e) { throw new xTalkException("Expected a number here: {0}", t); }
	}
}
