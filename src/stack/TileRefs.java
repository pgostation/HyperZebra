/**
 * What a script names inside tile layers and tilesets (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.3, §3.4), made for the one
 * statement that names them: {@code cell 3,10 of tileLayer2D "Ground"} or {@code cells 0,10 to 199,12 of …} (OTileCell:
 * its tile read and set, a range set all at once; its type, solid, platform and rect read), and {@code tile 12 of tileset2D
 * "Forest"} (OTile: the tile's properties: solid, platform, type, frames, rate and the author's own).
 */
final class TileRefs {
	private TileRefs() {}
}

final class OTileCell extends OObject {
	final OTileLayer layer;
	final int c0, r0, c1, r1;

	OTileCell(OTileLayer layer, int c0, int r0, int c1, int r1) {
		this.layer = layer;
		this.c0 = Math.min(c0, c1); this.r0 = Math.min(r0, r1); this.c1 = Math.max(c0, c1); this.r1 = Math.max(r0, r1);
		this.parent = layer;
		this.objectType = "cell";
		this.scriptList = new java.util.ArrayList<String>();
	}
	boolean single() { return c0 == c1 && r0 == r1; }
	@Override public String typeName() { return single() ? "cell" : "cells"; }
	@Override public String getShortName() { return single() ? "cell " + c0 + "," + r0 : "cells " + c0 + "," + r0 + " to " + c1 + "," + r1; }
	@Override public String getLongName() { return getShortName() + " of " + layer.getLongName(); }
	@Override public String getLongId() { return getShortName() + " of " + layer.getLongId(); }

	String property(String p) {
		OTileset ts = layer.tileset();
		int v = layer.cell(c0, r0), n = v & OTileLayer.TILE;
		switch (p) {
			case "tile": return single() ? Integer.toUnsignedString(v) : layer.cellsText(c0, r0, c1, r1);
			case "type": return ts == null || n == 0 ? "" : ts.type(n);
			case "solid": return Boolean.toString(ts != null && n != 0 && ts.solid(n));
			case "platform": return Boolean.toString(ts != null && n != 0 && ts.platform(n));
			case "rect": case "rectangle": {
				double[] r = TileLayers.cellRect(layer, c0, r0);
				double[] e = TileLayers.cellRect(layer, c1, r1);
				return OSprite.num(r[0]) + "," + OSprite.num(r[1]) + "," + OSprite.num(e[2]) + "," + OSprite.num(e[3]);
			}
			case "loc": case "location": { double[] r = TileLayers.cellRect(layer, c0, r0); return OSprite.num((r[0] + r[2]) / 2) + "," + OSprite.num((r[1] + r[3]) / 2); }
			case "name": case "short name": return getShortName();
		}
		if (ts != null && n != 0 && single()) { String t = ts.tileProperty(n, p); if (!t.isEmpty()) return t; }
		return null;
	}
	boolean setProperty(String p, String value) throws xTalkException {
		if (!p.equals("tile")) return false;
		int v = OTileLayer.tileValue(value);
		boolean any = false;
		for (int r = r0; r <= r1; r++) for (int c = c0; c <= c1; c++) any |= layer.setCell(c, r, v);
		if (any) layer.changed(c0, r0, c1, r1);
		return true;
	}
}

final class OTile extends OObject {
	final OTileset tileset;
	final int n;

	OTile(OTileset tileset, int n) {
		this.tileset = tileset;
		this.n = n;
		this.parent = tileset;
		this.objectType = "tile";
		this.scriptList = new java.util.ArrayList<String>();
	}
	@Override public String typeName() { return "tile"; }
	@Override public String getShortName() { return "tile " + n; }
	@Override public String getLongName() { return getShortName() + " of " + tileset.getLongName(); }
	@Override public String getLongId() { return getShortName() + " of " + tileset.getLongId(); }

	String property(String p) {
		if (p.equals("number")) return Integer.toString(n);
		if (p.equals("name") || p.equals("short name")) return getShortName();
		if (p.equals("properties")) {
			StringBuilder b = new StringBuilder();
			java.util.Map<String, String> m = tileset.tiles.get(n);
			if (m != null) for (java.util.Map.Entry<String, String> e : m.entrySet()) { if (b.length() > 0) b.append('\n'); b.append(e.getKey()).append(',').append(e.getValue()); }
			return b.toString();
		}
		return tileset.tileProperty(n, p);
	}
	boolean setProperty(String p, String value) throws xTalkException {
		if (p.equals("number") || p.equals("properties") || p.equals("name")) throw new xTalkException("Can't set the {0} of a {1}", p, "tile");
		if (!TTalk.CUSTOM_NAME.matcher(p).matches()) return false;
		if (p.equals("frames") && !value.isBlank()) {
			for (String f : value.split(",")) if (!f.trim().matches("[0-9]+")) throw new xTalkException("frames is tile numbers apart by commas");
		}
		if (p.equals("rate") && !value.isBlank()) { try { Double.parseDouble(value.trim()); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "rate"); } }
		if (p.equals("walkcost") && !value.isBlank()) { // (for walk2D: PATHFINDING-2D-SPEC-ja.md §3.2)
			double c;
			try { c = Double.parseDouble(value.trim()); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "walkCost"); }
			if (!(c >= 0)) throw new xTalkException("{0} cannot be below 0", "walkCost");
		}
		tileset.setTileProperty(n, p, value.trim());
		return true;
	}
}
