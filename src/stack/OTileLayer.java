import java.util.ArrayList;
import java.util.List;

/**
 * A tile layer of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.2): a grid of cells, each a tile number of
 * its tileset (0: empty; the top three bits flip it as Tiled does), in the sprite layer among the sprites by depth, moved by
 * the layer's scroll and zoom with them. Its top left is at origin (stage pixels); a cell is the tileset's tile size. Its
 * HyperTalk word is tileLayer2D; it is kept in the owner's {@code <sprites>} element.
 */
public class OTileLayer extends OObject {
	static final int FLIP_H = 0x80000000, FLIP_V = 0x40000000, FLIP_D = 0x20000000, TILE = 0x0FFFFFFF;
	static final int MAX_CELLS = 1 << 24;

	/** the tileset's id (OTileset) */
	int tilesetId;
	int cols, rows;
	int[] cells = new int[0];
	double originX, originY, depth, opacity = 100;
	/** how fast it moves with the layer's scroll (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3): 1 with the sprites, 0 still, 0.5 far */
	double parallaxX = 1, parallaxY = 1;
	/** locked in the tile editor (its cells are not painted there; scripts still set them) */
	boolean locked;
	List<String[]> keptAttrs;
	List<XmlKeep.Node> keptXml;
	/** a change to its cells (the pictures of the chunks changed are made again: TileLayers) */
	transient int revision;

	public OTileLayer(OCardBase owner, int id) {
		this.parent = owner;
		this.id = id;
		this.objectType = "tilelayer2d";
		this.scriptList = new ArrayList<String>();
	}

	OCardBase owner() { return parent instanceof OCardBase cb ? cb : null; }
	OStack stack() { OCardBase o = owner(); return o == null ? null : o.stack; }
	OTileset tileset() { return TileLayers.tileset(stack(), tilesetId); }

	@Override public String typeName() { return parent != null && parent.objectType.equals("background") ? "bkgnd tileLayer2D" : "card tileLayer2D"; }
	@Override public String getShortName() { return name.isEmpty() ? getIdName() : typeName() + " \"" + name + "\""; }
	@Override public String getShortShortName() { return "tileLayer2D " + (name.isEmpty() ? "id " + id : "\"" + name + "\""); }

	int cell(int c, int r) { return c < 0 || r < 0 || c >= cols || r >= rows ? 0 : cells[r * cols + c]; }
	/** Sets a cell (outside: nothing); whether it changed */
	boolean setCell(int c, int r, int v) {
		if (c < 0 || r < 0 || c >= cols || r >= rows) return false;
		int i = r * cols + c;
		if (cells[i] == v) return false;
		cells[i] = v;
		return true;
	}
	/** Something it shows changed: the owner has a change (a kept layer), the layer is drawn again there */
	void changed(int c0, int r0, int c1, int r1) {
		revision++;
		OCardBase o = owner();
		if (o != null && !spawned) o.changed = true; // (a spawned layer is not kept: GODOT-NODES-SPEC-ja.md §9.6)
		TileLayers.cellsChanged(this, c0, r0, c1, r1);
	}
	void changedAll() { changed(0, 0, cols - 1, rows - 1); }

	void resize(int c, int r) throws xTalkException {
		if (c < 0 || r < 0 || (long) c * r > MAX_CELLS) throw new xTalkException("A tile layer has at most {0} cells", Integer.toString(MAX_CELLS));
		int[] n = new int[c * r];
		for (int y = 0; y < Math.min(r, rows); y++) System.arraycopy(cells, y * cols, n, y * c, Math.min(c, cols));
		cells = n; cols = c; rows = r;
		changedAll();
	}

	// ================================================================== properties

	static final java.util.Set<String> PROPERTIES = java.util.Set.of("name", "id", "tileset", "size", "origin", "depth", "visible",
		"opacity", "cells", "rect", "rectangle", "cellsize", "tilecount", "number", "locked", "parallax");

	String property(String p) {
		OTileset ts = tileset();
		switch (p) {
			case "name": case "short name": return name;
			case "id": return Integer.toString(id);
			case "number": { OCardBase o = owner(); return o == null ? "0" : Integer.toString(o.tileLayers.indexOf(this) + 1); }
			case "tileset": return ts == null ? "" : ts.name.isEmpty() ? Integer.toString(ts.id) : ts.name;
			case "size": return cols + "," + rows;
			case "origin": return OSprite.num(originX) + "," + OSprite.num(originY);
			case "depth": return OSprite.num(depth);
			case "visible": return Boolean.toString(getVisible());
			case "opacity": return OSprite.num(opacity);
			case "cells": return cellsText(0, 0, cols - 1, rows - 1);
			case "cellsize": return ts == null ? "" : ts.tileW + "," + ts.tileH;
			case "rect": case "rectangle": {
				int tw = ts == null ? 0 : ts.tileW, th = ts == null ? 0 : ts.tileH;
				return OSprite.num(originX) + "," + OSprite.num(originY) + "," + OSprite.num(originX + (double) cols * tw) + "," + OSprite.num(originY + (double) rows * th);
			}
			case "tilecount": { int n = 0; for (int v : cells) if (v != 0) n++; return Integer.toString(n); }
			case "locked": return Boolean.toString(locked);
			case "parallax": return parallaxText(parallaxX, parallaxY);
		}
		return null;
	}

	boolean setProperty(String p, String value) throws xTalkException {
		String v = value == null ? "" : value.trim();
		switch (p) {
			case "name": name = v; changedAll(); return true;
			case "tileset": {
				OTileset t = TileLayers.tileset(stack(), v);
				if (t == null) throw new xTalkException("No such tileset2D: {0}", v);
				tilesetId = t.id; changedAll(); return true;
			}
			case "size": {
				String[] it = v.split(",");
				if (it.length != 2) throw new xTalkException("{0} requires {1} numbers", "size", "2");
				resize(OTileset.integer(it[0], "size"), OTileset.integer(it[1], "size"));
				return true;
			}
			case "origin": {
				String[] it = v.split(",");
				if (it.length != 2) throw new xTalkException("{0} requires {1} numbers", "origin", "2");
				try { originX = Double.parseDouble(it[0].trim()); originY = Double.parseDouble(it[1].trim()); }
				catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", "origin", "2"); }
				changedAll(); return true;
			}
			case "depth": try { depth = Double.parseDouble(v); changedAll(); return true; } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "depth"); }
			case "opacity": try { opacity = Math.max(0, Math.min(100, Double.parseDouble(v))); changedAll(); return true; } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "opacity"); }
			case "visible": setVisibleInternal(v.equalsIgnoreCase("true")); changedAll(); return true;
			case "cells": setCellsText(v); return true;
			case "locked": locked = v.equalsIgnoreCase("true"); OCardBase o = owner(); if (o != null && !spawned) o.changed = true; return true;
			case "parallax": {
				double[] f = parallax(v);
				if (f == null) throw new xTalkException("parallax is a number or two (x,y): {0}", v);
				parallaxX = f[0]; parallaxY = f[1];
				keptAttrs = XmlKeep.without(keptAttrs, "parallax"); // (a value of a later HyperZebra kept before: this one now)
				changedAll(); return true;
			}
		}
		return false;
	}

	/** Cells c0..c1, r0..r1 as text: a line a row, the tiles apart by commas (flipped tiles as Tiled writes them) */
	String cellsText(int c0, int r0, int c1, int r1) {
		StringBuilder b = new StringBuilder();
		for (int r = Math.max(0, r0); r <= Math.min(rows - 1, r1); r++) {
			if (b.length() > 0) b.append('\n');
			for (int c = Math.max(0, c0); c <= Math.min(cols - 1, c1); c++) {
				if (c > Math.max(0, c0)) b.append(',');
				b.append(Integer.toUnsignedString(cells[r * cols + c]));
			}
		}
		return b.toString();
	}
	/** Sets every cell from text as cellsText writes it; the layer takes the text's size when it is empty, else keeps its own */
	void setCellsText(String text) throws xTalkException {
		String[] lines = text.isEmpty() ? new String[0] : text.split("\r\n|\r|\n", -1);
		int n = lines.length;
		while (n > 0 && lines[n - 1].isBlank()) n--;
		int width = 0;
		int[][] rowsRead = new int[n][];
		for (int r = 0; r < n; r++) {
			String line = lines[r].trim();
			if (line.endsWith(",")) line = line.substring(0, line.length() - 1);
			String[] it = line.isEmpty() ? new String[0] : line.split(",");
			rowsRead[r] = new int[it.length];
			for (int c = 0; c < it.length; c++) rowsRead[r][c] = tileValue(it[c]);
			width = Math.max(width, it.length);
		}
		if (cols == 0 || rows == 0) { if ((long) width * n > MAX_CELLS) throw new xTalkException("A tile layer has at most {0} cells", Integer.toString(MAX_CELLS)); cols = width; rows = n; cells = new int[cols * rows]; }
		java.util.Arrays.fill(cells, 0);
		for (int r = 0; r < Math.min(n, rows); r++) for (int c = 0; c < Math.min(rowsRead[r].length, cols); c++) cells[r * cols + c] = rowsRead[r][c];
		changedAll();
	}
	static int tileValue(String t) throws xTalkException {
		String s = t.trim();
		if (s.isEmpty()) return 0;
		try {
			long v = s.contains(".") ? Math.round(Double.parseDouble(s)) : Long.parseLong(s);
			if (v < 0 || v > 0xFFFFFFFFL) throw new NumberFormatException();
			return (int) v;
		} catch (NumberFormatException e) { throw new xTalkException("Not a tile number: {0}", s); }
	}

	// ================================================================== XML (in the owner's <sprites>)

	static final java.util.Set<String> ATTRIBUTES = java.util.Set.of("id", "name", "tileset", "size", "origin", "depth", "opacity", "visible", "locked");

	static final java.util.Set<String> WITH_PARALLAX = plus(ATTRIBUTES, "parallax");
	static java.util.Set<String> plus(java.util.Set<String> a, String b) { java.util.Set<String> s = new java.util.HashSet<>(a); s.add(b); return java.util.Collections.unmodifiableSet(s); }
	/** "f" or "fx,fy" as two factors (-10 to 10), or null */
	static double[] parallax(String v) {
		String[] it = v.trim().split(",");
		try {
			double x = Double.parseDouble(it[0].trim()), y = it.length == 2 ? Double.parseDouble(it[1].trim()) : x;
			if (it.length > 2 || !(Math.abs(x) <= 10 && Math.abs(y) <= 10)) return null;
			return new double[]{x, y};
		} catch (NumberFormatException e) { return null; }
	}
	static String parallaxText(double x, double y) { return x == y ? OSprite.num(x) : OSprite.num(x) + "," + OSprite.num(y); }

	void writeXML(XmlOut w) throws XmlException {
		w.writeStartElement("tilelayer");
		w.writeAttribute("id", Integer.toString(id));
		if (!name.isEmpty()) w.writeAttribute("name", name);
		w.writeAttribute("tileset", Integer.toString(tilesetId));
		w.writeAttribute("size", cols + "," + rows);
		if (originX != 0 || originY != 0) w.writeAttribute("origin", OSprite.num(originX) + "," + OSprite.num(originY));
		if (depth != 0) w.writeAttribute("depth", OSprite.num(depth));
		if (opacity != 100) w.writeAttribute("opacity", OSprite.num(opacity));
		if (!getVisible()) w.writeAttribute("visible", "false");
		if (locked) w.writeAttribute("locked", "true");
		if (parallaxX != 1 || parallaxY != 1) w.writeAttribute("parallax", parallaxText(parallaxX, parallaxY));
		XmlKeep.writeAttributes(w, keptAttrs);
		w.writeStartElement("cells");
		w.writeCharacters("\n" + cellsText(0, 0, cols - 1, rows - 1) + "\n");
		w.writeEndElement();
		writeUserProps(w);
		XmlKeep.write(w, keptXml, null);
		w.writeEndElement();
	}

	static OTileLayer readXML(XmlIn r, OCardBase owner) throws XmlException {
		int id = 0;
		try { id = Integer.parseInt(attr(r, "id", "0").trim()); } catch (NumberFormatException e) { }
		OTileLayer l = new OTileLayer(owner, id);
		l.name = attr(r, "name", "");
		try { l.tilesetId = Integer.parseInt(attr(r, "tileset", "0").trim()); } catch (NumberFormatException e) { }
		String[] sz = attr(r, "size", "0,0").split(",");
		int c = 0, rw = 0;
		try { c = Math.max(0, Integer.parseInt(sz[0].trim())); rw = Math.max(0, Integer.parseInt(sz[sz.length - 1].trim())); } catch (NumberFormatException e) { }
		if ((long) c * rw > MAX_CELLS) { c = 0; rw = 0; }
		String[] o = attr(r, "origin", "0,0").split(",");
		try { l.originX = Double.parseDouble(o[0].trim()); l.originY = Double.parseDouble(o[o.length - 1].trim()); } catch (NumberFormatException e) { }
		try { l.depth = Double.parseDouble(attr(r, "depth", "0").trim()); } catch (NumberFormatException e) { }
		try { l.opacity = Math.max(0, Math.min(100, Double.parseDouble(attr(r, "opacity", "100").trim()))); } catch (NumberFormatException e) { }
		l.setVisibleInternal(!"false".equals(attr(r, "visible", "")));
		l.locked = "true".equals(attr(r, "locked", ""));
		// (a parallax this HyperZebra cannot read, a later one's, is kept as it came)
		double[] px = parallax(attr(r, "parallax", "1"));
		if (px != null) { l.parallaxX = px[0]; l.parallaxY = px[1]; }
		l.keptAttrs = XmlKeep.unknownAttributes(r, px != null ? WITH_PARALLAX : ATTRIBUTES);
		l.cols = c; l.rows = rw; l.cells = new int[c * rw];
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				String elm = r.getLocalName();
				if (elm.equals("cells")) {
					String text = r.getElementText();
					String[] lines = text.trim().isEmpty() ? new String[0] : text.trim().split("\r\n|\r|\n");
					for (int y = 0; y < Math.min(lines.length, rw); y++) {
						String[] it = lines[y].trim().split(",");
						for (int x = 0; x < Math.min(it.length, c); x++) try { l.cells[y * c + x] = tileValue(it[x]); } catch (xTalkException ex) { }
					}
				}
				else if (elm.equals("userProps")) l.readUserProps(r);
				else l.keptXml = XmlKeep.add(l.keptXml, r);
			} else if (e == XmlIn.END_ELEMENT && r.getLocalName().equals("tilelayer")) break;
		}
		return l;
	}
	private static String attr(XmlIn r, String k, String fallback) { String v = r.getAttributeValue(null, k); return v == null ? fallback : v; }
}
