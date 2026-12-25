import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A tileset of the stack (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.1): one picture (a stack icon or picture resource, by
 * name or id) cut into a grid of tiles numbered 1, 2, 3… from the top left (0 is no tile), and each tile's properties:
 * solid (a wall on every side), platform (stood on from above only), type (the name spriteHitTile tells), frames and rate
 * (an animated tile), and any others of the author's. Tile layers (OTileLayer) of cards and backgrounds draw with it. Its
 * HyperTalk word is tileset2D; it is kept with the stack ({@code <tilesets2d>}).
 */
public class OTileset extends OObject {
	/** the picture: a stack icon or picture resource, by name or id */
	String picture = "";
	int tileW = 16, tileH = 16, spacing, margin;
	/** tile number → its properties (lower-case names → values as set) */
	Map<Integer, Map<String, String>> tiles = new LinkedHashMap<>();
	/** The autotile terrains (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5): painting one picks each cell's tile from its neighbours (TileEdit) */
	List<Terrain> terrains = new ArrayList<>();
	/** A terrain: its name, its kind (16: the four sides, 47: the sides and the corners) and its tiles in the order of their
	 *  neighbour masks (TileEdit.maskOrder) */
	record Terrain(String name, int kind, int[] tiles) {
		boolean has(int n) { for (int t : tiles) if (t == n) return true; return false; }
		@Override public boolean equals(Object o) { return o instanceof Terrain t && t.name.equals(name) && t.kind == kind && java.util.Arrays.equals(t.tiles, tiles); }
		@Override public int hashCode() { return name.hashCode() * 31 + java.util.Arrays.hashCode(tiles); }
		String text() { StringBuilder b = new StringBuilder(); for (int t : tiles) { if (b.length() > 0) b.append(','); b.append(t); } return b.toString(); }
	}
	Terrain terrain(String name) { for (Terrain t : terrains) if (t.name.equalsIgnoreCase(name)) return t; return null; }
	/** The terrain a tile belongs to, or null */
	Terrain terrainOf(int n) { if (n == 0) return null; for (Terrain t : terrains) if (t.has(n)) return t; return null; }
	List<String[]> keptAttrs;
	List<XmlKeep.Node> keptXml;
	/** a change to what it shows (the tile layers' pictures are made again) */
	transient int revision;

	public OTileset(OStack stack, int id, String name) {
		this.parent = stack;
		this.id = id;
		this.name = name == null ? "" : name;
		this.objectType = "tileset2d";
		this.scriptList = new ArrayList<String>();
	}

	OStack stack() { return parent instanceof OStack st ? st : null; }

	@Override public String typeName() { return "tileset2D"; }
	@Override public String getShortName() { return name.isEmpty() ? getIdName() : typeName() + " \"" + name + "\""; }
	@Override public String getShortShortName() { return getShortName(); }

	/** A tile's property ("" when it has none); solid and platform read "true"/"false" */
	String tileProperty(int n, String p) {
		Map<String, String> m = tiles.get(n);
		String v = m == null ? null : m.get(p);
		if (v != null) return v;
		return p.equals("solid") || p.equals("platform") ? "false" : p.equals("walkcost") ? "1" : "";
	}
	void setTileProperty(int n, String p, String v) {
		Map<String, String> m = tiles.computeIfAbsent(n, k -> new LinkedHashMap<>());
		boolean empty = v == null || v.isEmpty() || (p.equals("solid") || p.equals("platform")) && v.equalsIgnoreCase("false") || p.equals("walkcost") && v.equals("1");
		if (empty) m.remove(p); else m.put(p, p.equals("solid") || p.equals("platform") ? "true" : v);
		if (m.isEmpty()) tiles.remove(n);
		changed();
	}
	boolean solid(int n) { Map<String, String> m = tiles.get(n); return m != null && "true".equals(m.get("solid")); }
	boolean platform(int n) { Map<String, String> m = tiles.get(n); return m != null && "true".equals(m.get("platform")); }
	String type(int n) { Map<String, String> m = tiles.get(n); String t = m == null ? null : m.get("type"); return t == null ? "" : t; }
	/** Whether any tile has solid or platform (its layers count for the sprites' collisions) */
	boolean anyHits() { for (Map<String, String> m : tiles.values()) if (m.containsKey("solid") || m.containsKey("platform") || m.containsKey("type")) return true; return false; }

	/** How dear a tile is to walk on for walk2D (0: nothing walks there, 1: as usual), -1 when nothing is said of it (PATHFINDING-2D-SPEC-ja.md §3.2) */
	float walkCost(int n) {
		Map<String, String> m = tiles.get(n);
		String v = m == null ? null : m.get("walkcost");
		if (v == null) return -1;
		double c;
		try { c = Double.parseDouble(v.trim()); } catch (NumberFormatException e) { return -1; } // (an author's property of that name from before)
		return !(c >= 0) ? -1 : c == 0 ? 0 : (float) Math.max(0.01, Math.min(1000, c));
	}
	/** Whether its layers count for walk2D: they stop sprites, or a tile has a walkCost */
	boolean anyGround() { if (anyHits()) return true; for (Map<String, String> m : tiles.values()) if (m.containsKey("walkcost")) return true; return false; }

	void changed() {
		revision++;
		OStack st = stack();
		if (st != null && !spawned) st.changed = true; // (a spawned tileset is not kept: GODOT-NODES-SPEC-ja.md §9.6)
		TileLayers.tilesetChanged(this);
	}

	// ================================================================== properties

	static final java.util.Set<String> PROPERTIES = java.util.Set.of("name", "id", "picture", "tilesize", "spacing", "margin", "tilecount", "columns", "terrains");

	String property(String p) {
		switch (p) {
			case "name": case "short name": return name;
			case "id": return Integer.toString(id);
			case "picture": return picture;
			case "tilesize": return tileW + "," + tileH;
			case "spacing": return Integer.toString(spacing);
			case "margin": return Integer.toString(margin);
			case "tilecount": return Integer.toString(TileLayers.tileCount(this));
			case "columns": return Integer.toString(TileLayers.columns(this));
			case "terrains": {
				StringBuilder b = new StringBuilder();
				for (Terrain t : terrains) { if (b.length() > 0) b.append('\n'); b.append(t.name).append('|').append(t.kind).append('|').append(t.text()); }
				return b.toString();
			}
		}
		return null;
	}
	boolean setProperty(String p, String value) throws xTalkException {
		String v = value == null ? "" : value.trim();
		switch (p) {
			case "name": name = v; changed(); return true;
			case "picture": picture = v; changed(); return true;
			case "tilesize": {
				String[] it = v.split(",");
				if (it.length != 2) throw new xTalkException("{0} requires {1} numbers", "tileSize", "2");
				int w = integer(it[0], "tileSize"), h = integer(it[1], "tileSize");
				if (w < 1 || h < 1 || w > 1024 || h > 1024) throw new xTalkException("tileSize is 1 to 1024");
				tileW = w; tileH = h; changed(); return true;
			}
			case "spacing": spacing = Math.max(0, integer(v, "spacing")); changed(); return true;
			case "margin": margin = Math.max(0, integer(v, "margin")); changed(); return true;
			case "terrains": {
				List<Terrain> list = new ArrayList<>();
				for (String line : v.split("\r\n|\r|\n")) {
					if (line.isBlank()) continue;
					String[] it = line.split("\\|");
					if (it.length != 3) throw new xTalkException("A terrain is name|16 or 47|its tiles: {0}", line);
					int kind = integer(it[1], "terrains");
					String[] ns = it[2].split(",");
					if (kind != 16 && kind != 47 || ns.length != kind) throw new xTalkException("A terrain of {0} needs {0} tiles: {1}", Integer.toString(kind), line);
					int[] tiles = new int[kind];
					for (int i = 0; i < kind; i++) { tiles[i] = integer(ns[i], "terrains"); if (tiles[i] < 1) throw new xTalkException("Not a tile number: {0}", ns[i]); }
					list.add(new Terrain(it[0].trim(), kind, tiles));
				}
				terrains = list; changed(); return true;
			}
		}
		return false;
	}
	static int integer(String t, String what) throws xTalkException {
		try { return (int) Math.round(Double.parseDouble(t.trim())); } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", what); }
	}

	// ================================================================== XML (<tilesets2d> of the stack)

	static final java.util.Set<String> ATTRIBUTES = java.util.Set.of("id", "name", "picture", "tileSize", "spacing", "margin");

	static void writeAll(XmlOut w, OStack stack) throws XmlException {
		boolean kept = false;
		for (OTileset t : stack.tilesets2d) if (!t.spawned) kept = true;
		if (!kept && stack.keptTilesetsXml == null) return;
		w.writeStartElement("tilesets2d");
		for (OTileset t : stack.tilesets2d) {
			if (t.spawned) continue; // (spawned ones are not kept)
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("tileset2d");
			w.writeAttribute("id", Integer.toString(t.id));
			w.writeAttribute("name", t.name);
			w.writeAttribute("picture", t.picture);
			w.writeAttribute("tileSize", t.tileW + "," + t.tileH);
			if (t.spacing != 0) w.writeAttribute("spacing", Integer.toString(t.spacing));
			if (t.margin != 0) w.writeAttribute("margin", Integer.toString(t.margin));
			XmlKeep.writeAttributes(w, t.keptAttrs);
			for (Map.Entry<Integer, Map<String, String>> e : t.tiles.entrySet()) {
				if (e.getValue().isEmpty()) continue;
				w.writeCharacters("\n\t\t\t\t");
				w.writeStartElement("tile");
				w.writeAttribute("n", Integer.toString(e.getKey()));
				for (Map.Entry<String, String> p : e.getValue().entrySet()) w.writeAttribute(xmlName(p.getKey()), p.getValue());
				w.writeEndElement();
			}
			for (Terrain tr : t.terrains) {
				w.writeCharacters("\n\t\t\t\t");
				w.writeStartElement("terrain");
				w.writeAttribute("name", tr.name);
				w.writeAttribute("kind", Integer.toString(tr.kind));
				w.writeAttribute("tiles", tr.text());
				w.writeEndElement();
			}
			XmlKeep.write(w, t.keptXml, null);
			w.writeCharacters("\n\t\t\t");
			w.writeEndElement();
		}
		XmlKeep.write(w, stack.keptTilesetsXml, null);
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
		w.writeCharacters("\n\t\t");
	}
	/** A property's name as an XML attribute (the author's names are words already: CUSTOM_NAME) */
	private static String xmlName(String p) { return p.matches("[A-Za-z_][A-Za-z0-9_]*") ? p : "x_" + p.replaceAll("[^A-Za-z0-9_]", "_"); }

	/** Reads the tilesets2d element (the reader on its start tag) up to its end tag */
	static void readAll(XmlIn r, OStack stack) throws XmlException {
		List<OTileset> list = new ArrayList<>();
		stack.keptTilesetsXml = null;
		OTileset current = null;
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				String elm = r.getLocalName();
				if (elm.equals("tileset2d")) {
					int id = 0;
					try { id = Integer.parseInt(attr(r, "id", "0").trim()); } catch (NumberFormatException x) { }
					current = new OTileset(stack, id, attr(r, "name", ""));
					current.picture = attr(r, "picture", "");
					String[] ts = attr(r, "tileSize", "16,16").split(",");
					try { current.tileW = Math.max(1, Integer.parseInt(ts[0].trim())); current.tileH = Math.max(1, Integer.parseInt(ts[ts.length - 1].trim())); } catch (NumberFormatException x) { }
					try { current.spacing = Math.max(0, Integer.parseInt(attr(r, "spacing", "0").trim())); } catch (NumberFormatException x) { }
					try { current.margin = Math.max(0, Integer.parseInt(attr(r, "margin", "0").trim())); } catch (NumberFormatException x) { }
					current.keptAttrs = XmlKeep.unknownAttributes(r, ATTRIBUTES);
					if (id > 0) list.add(current); else current = null;
				}
				else if (elm.equals("tile") && current != null) {
					int n = 0;
					try { n = Integer.parseInt(attr(r, "n", "0").trim()); } catch (NumberFormatException x) { }
					Map<String, String> m = new LinkedHashMap<>();
					for (int i = 0; i < r.getAttributeCount(); i++) {
						String k = r.getAttributeLocalName(i);
						if (!k.equals("n")) m.put(k.toLowerCase(java.util.Locale.ROOT), r.getAttributeValue(i));
					}
					if (n > 0 && !m.isEmpty()) current.tiles.put(n, m);
				}
				else if (elm.equals("terrain") && current != null) {
					String[] ns = attr(r, "tiles", "").split(",");
					int kind = 0;
					try { kind = Integer.parseInt(attr(r, "kind", "0").trim()); } catch (NumberFormatException x) { }
					if ((kind == 16 || kind == 47) && ns.length == kind) {
						int[] tiles = new int[kind];
						try { for (int i = 0; i < kind; i++) tiles[i] = Integer.parseInt(ns[i].trim()); current.terrains.add(new Terrain(attr(r, "name", ""), kind, tiles)); }
						catch (NumberFormatException x) { current.keptXml = XmlKeep.add(current.keptXml, r); }
					} else current.keptXml = XmlKeep.add(current.keptXml, r);
				}
				else if (current != null) current.keptXml = XmlKeep.add(current.keptXml, r);
				else stack.keptTilesetsXml = XmlKeep.add(stack.keptTilesetsXml, r);
			} else if (e == XmlIn.END_ELEMENT) {
				String elm = r.getLocalName();
				if (elm.equals("tileset2d")) current = null;
				else if (elm.equals("tilesets2d")) break;
			}
		}
		stack.tilesets2d = list;
	}
	private static String attr(XmlIn r, String k, String fallback) { String v = r.getAttributeValue(null, k); return v == null ? fallback : v; }
}
