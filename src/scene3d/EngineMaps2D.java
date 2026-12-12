import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The tile maps of game-engine scenes (ENGINE-ASSETS-SPEC-ja.md §5.2, F4) made into the form TileMaps draws, then placed as
 * Tiled maps are (EngineImport2D.placeMaps): Unity's Tilemap components (the cells, the Tile assets and the sprites they
 * show, their flips, the Grid's cell size) and Godot 4's TileMapLayer nodes and the layers of a TileMap node (the cells,
 * the TileSet's atlas sources, their physics and custom data).
 */
final class EngineMaps2D {
	/**
	 * The lights of a scene's own canvas, drawn into the pictures of its maps: a picture lit, each pixel's colour times the
	 * light at its place on the stage (toStage: the picture's pixels there). Godot's are GodotLights, made by
	 * GodotProjectImport: the import of maps does not need to know them (src/layers.txt: the godot layer is above this one).
	 */
	interface CanvasLights { java.awt.image.BufferedImage bake(java.awt.image.BufferedImage img, java.awt.geom.AffineTransform toStage, int mask); }

	private EngineMaps2D() {}

	// ================================================================== Unity

	/** A Unity sprite's pixels, or null */
	static final class Picture { int w, h; int[] argb; String name; }

	/**
	 * The sprite a reference ({fileID, guid}) names in a texture's .meta: one of a sheet's (by its internal id, or the
	 * recycle name table), or the whole picture for a single sprite.
	 */
	@SuppressWarnings("unchecked")
	static Picture unitySprite(EngineAssetImport.Run run, EngineAssetImport.Choice c, Object ref, Map<String,BufferedImage> cache, int[] ppu) throws IOException {
		String guid = UnityYaml.text(ref, "guid");
		long fileId = UnityPrefabImport.id(ref);
		String path = guid == null ? null : run.pkg.guids.get(guid);
		if (path == null) return null;
		run.coverLedger(c, path);
		BufferedImage img = cache.get(path);
		if (img == null && !cache.containsKey(path)) {
			File f = run.pkg.file(path);
			img = f == null ? null : MediaFiles.readPicture(f);
			cache.put(path, img);
			run.usedByScenes.add(path);
		}
		if (img == null) return null;
		Object ti = null;
		String meta = run.pkg.text(path + ".meta");
		if (meta != null) {
			List<UnityYaml.Document> docs = UnityYaml.documents(meta);
			if (!docs.isEmpty()) ti = docs.get(0).body.get("TextureImporter");
		}
		if (ti != null && ppu != null) { String p = UnityYaml.text(ti, "spritePixelsToUnits"); if (p != null) try { ppu[0] = (int) Math.round(Double.parseDouble(p)); } catch (NumberFormatException e) { /* 100 */ } }
		Picture out = new Picture();
		int x = 0, y = 0, w = img.getWidth(), h = img.getHeight();
		out.name = TileMaps.stem(path);
		if (ti != null && "2".equals(UnityYaml.text(ti, "spriteMode"))) {
			// the name of this file id: the internal id table (new) or the recycle names (old)
			String name = null;
			Object table = UnityYaml.get(ti, "internalIDToNameTable");
			if (table instanceof List<?> l) for (Object o : l) {
				Object first = UnityYaml.get(o, "first");
				if (first instanceof Map<?, ?> fm) for (Object v : fm.values()) if (String.valueOf(v).equals(Long.toString(fileId))) name = UnityYaml.text(o, "second");
			}
			Object recycle = UnityYaml.get(ti, "fileIDToRecycleName");
			if (name == null && recycle instanceof Map<?, ?> rm) { Object v = rm.get(Long.toString(fileId)); if (v != null) name = String.valueOf(v); }
			Object sprites = UnityYaml.get(ti, "spriteSheet", "sprites");
			Object found = null;
			if (sprites instanceof List<?> l) for (Object o : l) {
				String n = UnityYaml.text(o, "name"), iid = UnityYaml.text(o, "internalID");
				if (Long.toString(fileId).equals(iid) || name != null && name.equals(n)) { found = o; break; }
			}
			if (found == null) return null;
			out.name = UnityYaml.text(found, "name");
			x = num(UnityYaml.text(found, "rect", "x")); w = num(UnityYaml.text(found, "rect", "width")); h = num(UnityYaml.text(found, "rect", "height"));
			y = img.getHeight() - num(UnityYaml.text(found, "rect", "y")) - h; // Unity counts from the bottom
			if (x < 0 || y < 0 || w < 1 || h < 1 || x + w > img.getWidth() || y + h > img.getHeight()) return null;
		}
		out.w = w; out.h = h;
		out.argb = img.getRGB(x, y, w, h, null, 0, w);
		return out;
	}

	/** A Unity Tilemap component as a map: the GameObject's name, its Grid's cell size (in units) */
	@SuppressWarnings("unchecked")
	static TileMaps.Map2D unityTilemap(EngineAssetImport.Run run, EngineAssetImport.Choice c, String name, Map<String,Object> tilemap, double[] cell) throws IOException {
		TileMaps.Map2D m = new TileMaps.Map2D();
		m.name = name;
		List<Object> cells = list(tilemap.get("m_Tiles"));
		List<Object> assets = list(tilemap.get("m_TileAssetArray")), sprites = list(tilemap.get("m_TileSpriteArray")), matrices = list(tilemap.get("m_TileMatrixArray"));
		if (cells.isEmpty()) return null;
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
		for (Object o : cells) {
			int x = num(UnityYaml.text(o, "first", "x")), y = num(UnityYaml.text(o, "first", "y"));
			minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y);
		}
		m.width = maxX - minX + 1; m.height = maxY - minY + 1;
		if ((long) m.width * m.height > TileMaps.MAX_CELLS) throw new IOException(International.t("The map is too large: {0} cards", "?"));
		TileMaps.Tileset t = new TileMaps.Tileset();
		t.name = name;
		Map<String,BufferedImage> cache = new HashMap<>();
		Map<Integer,Picture> pictureOfTile = new HashMap<>();
		int[] ppu = {100};
		TileMaps.Layer ly = new TileMaps.Layer();
		ly.name = name;
		ly.cells = new int[m.width * m.height];
		for (Object o : cells) {
			int x = num(UnityYaml.text(o, "first", "x")), y = num(UnityYaml.text(o, "first", "y"));
			int tile = num(UnityYaml.text(o, "second", "m_TileIndex")), sprite = num(UnityYaml.text(o, "second", "m_TileSpriteIndex")), matrix = num(UnityYaml.text(o, "second", "m_TileMatrixIndex"));
			if (tile < 0 || tile >= assets.size()) continue;
			if (!pictureOfTile.containsKey(tile) && sprite >= 0 && sprite < sprites.size()) {
				Picture p = unitySprite(run, c, UnityYaml.get(sprites.get(sprite), "m_Data"), cache, ppu);
				pictureOfTile.put(tile, p);
				if (p != null) { t.own.put(tile, p.argb); t.ownSize.put(tile, new int[]{p.w, p.h}); }
			}
			int flags = 0;
			if (matrix >= 0 && matrix < matrices.size()) {
				Object d = UnityYaml.get(matrices.get(matrix), "m_Data");
				if (UnityPrefabImport.d(UnityYaml.get(d, "e00"), 1) < 0) flags |= TileMaps.FLIP_H;
				if (UnityPrefabImport.d(UnityYaml.get(d, "e11"), 1) < 0) flags |= TileMaps.FLIP_V;
			}
			ly.cells[(maxY - y) * m.width + (x - minX)] = (tile + 1) | flags; // Unity's y goes up
		}
		// a cell's size in pixels: the Grid's cell at the sprites' pixels per unit
		int tw = (int) Math.round(cell[0] * ppu[0]), th = (int) Math.round(cell[1] * ppu[0]);
		if (tw < 1 || th < 1) { tw = th = 16; for (Picture p : pictureOfTile.values()) if (p != null) { tw = p.w; th = p.h; break; } }
		m.tileW = t.tileW = tw; m.tileH = t.tileH = th;
		// what a tile is: its Tile asset's name and collider
		for (int i = 0; i < assets.size(); i++) {
			Object ref = UnityYaml.get(assets.get(i), "m_Data");
			String g = UnityYaml.text(ref, "guid");
			String p = g == null ? null : run.pkg.guids.get(g);
			if (p == null) continue;
			run.usedByScenes.add(p);
			String text = run.pkg.text(p);
			if (text == null) continue;
			Map<String,String> props = new LinkedHashMap<>();
			try {
				for (UnityYaml.Document d : UnityYaml.documents(text)) {
					String n = UnityYaml.text(d.body, "m_Name");
					if (n != null && !n.isEmpty()) props.put("name", n);
					String col = UnityYaml.text(d.body, "m_ColliderType");
					if (col != null && !col.equals("0")) props.put("collision", "true");
				}
			} catch (IllegalArgumentException e) { /* not read */ }
			if (!props.isEmpty()) t.props.put(i, props);
		}
		t.firstGid = 1;
		m.tilesets.add(t);
		m.layers.add(ly);
		return m;
	}

	// ================================================================== Godot

	/**
	 * One TileMapLayer (or a TileMap's layer) of a scene: its cells (x, y, source, atlas x, atlas y, alternative tile) and tile
	 * set; where it is on the stage (its own position and its parents'), its z_index, whether it sorts its tiles by y (and its
	 * y_sort_origin) and its modulate (ARGB)
	 */
	static final class GodotLayer {
		String name; List<int[]> cells = new ArrayList<>(); GodotText.Section tileSet; String setFile; Map<String,GodotText.Section> setSubs; Map<String,String> setExt;
		double ox, oy; boolean visible = true;
		double z; boolean ySort; double ySortOrigin; int modulate = 0xffffffff;
		/**
		 * A y-sorted layer drawn in pieces among the nodes it is sorted with (null: one piece, at z): the y (stage pixels) of
		 * each of those nodes, sorted, and each piece's depth (one more than cuts). A tile whose y with its y_sort_origin is
		 * past n of the cuts is in piece n.
		 */
		double[] cuts, depths;
		/** The lights of its canvas drawn into its pictures (null: none), its light_mask */
		CanvasLights lights; int lightMask = 1;
		/** The piece a tile is in by its y (stage pixels, its y_sort_origin added) */
		int piece(double y) {
			if (cuts == null) return 0;
			int n = 0;
			while (n < cuts.length && cuts[n] < y) n++;
			return n;
		}
	}

	/** The flip bits of an alternative tile's number (TileSetAtlasSource.TRANSFORM_FLIP_H, _FLIP_V, _TRANSPOSE: Godot 4.2) */
	private static final int ALT_FLIP_H = 1 << 12, ALT_FLIP_V = 1 << 13, ALT_TRANSPOSE = 1 << 14, ALT_ID = 0xfff;

	/** The cells of a TileMapLayer's tile_map_data (Godot 4.3: a version, then 12 bytes a cell) */
	static List<int[]> cellsOfData(Object data) {
		List<int[]> out = new ArrayList<>();
		if (!(data instanceof GodotText.Call call) || call.args.isEmpty()) return out;
		byte[] b;
		Object a = call.args.get(0);
		if (a instanceof String s) b = java.util.Base64.getMimeDecoder().decode(s);
		else { double[] v = call.numbers(); b = new byte[v.length]; for (int i = 0; i < v.length; i++) b[i] = (byte) v[i]; }
		for (int at = 2; at + 12 <= b.length; at += 12) {
			int x = (short) (b[at] & 0xff | (b[at + 1] & 0xff) << 8), y = (short) (b[at + 2] & 0xff | (b[at + 3] & 0xff) << 8);
			int src = b[at + 4] & 0xff | (b[at + 5] & 0xff) << 8, ax = b[at + 6] & 0xff | (b[at + 7] & 0xff) << 8, ay = b[at + 8] & 0xff | (b[at + 9] & 0xff) << 8;
			int alt = b[at + 10] & 0xff | (b[at + 11] & 0xff) << 8;
			if (src == 0xffff) continue;
			out.add(new int[]{x, y, src, ax, ay, alt});
		}
		return out;
	}
	/** The cells of a Godot 4.0-4.2 TileMap layer's tile_data (three numbers a cell) */
	static List<int[]> cellsOfTileData(Object data) {
		List<int[]> out = new ArrayList<>();
		if (!(data instanceof GodotText.Call call)) return out;
		double[] v = call.numbers();
		for (int i = 0; i + 2 < v.length; i += 3) {
			int a = (int) (long) v[i], b = (int) (long) v[i + 1], c = (int) (long) v[i + 2];
			out.add(new int[]{(short) (a & 0xffff), a >> 16, b & 0xffff, (b >>> 16) & 0xffff, c & 0xffff, (c >>> 16) & 0xffff});
		}
		return out;
	}

	/** Godot layers of one scene as one map (layers in scene order), their tile sets' atlas sources as tilesets */
	static TileMaps.Map2D godotMap(EngineAssetImport.Run run, EngineAssetImport.Choice c, String name, List<GodotLayer> layers, java.util.function.BiFunction<String,String,String> resPath) throws IOException {
		TileMaps.Map2D m = new TileMaps.Map2D();
		m.name = name;
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
		for (GodotLayer l : layers) for (int[] cl : l.cells) { minX = Math.min(minX, cl[0]); maxX = Math.max(maxX, cl[0]); minY = Math.min(minY, cl[1]); maxY = Math.max(maxY, cl[1]); }
		if (minX == Integer.MAX_VALUE) return null;
		m.width = maxX - minX + 1; m.height = maxY - minY + 1;
		m.cellX = minX; m.cellY = minY;
		if ((long) m.width * m.height > TileMaps.MAX_CELLS) throw new IOException(International.t("The map is too large: {0} cards", "?"));
		Map<String,Map<Integer,TileMaps.Tileset>> setsOf = new HashMap<>(); // tile set (by its section) → source id → tileset
		int nextGid = 1;
		for (GodotLayer l : layers) {
			if (l.tileSet == null) continue;
			String key = l.setFile + "#" + System.identityHashCode(l.tileSet);
			Map<Integer,TileMaps.Tileset> sources = setsOf.get(key);
			if (sources == null) {
				sources = new LinkedHashMap<>();
				double[] ts = vec(l.tileSet.props.get("tile_size"), 16, 16);
				if (m.tileW == 0) { m.tileW = (int) ts[0]; m.tileH = (int) ts[1]; }
				Map<Integer,String> customNames = new HashMap<>();
				for (Map.Entry<String,Object> e : l.tileSet.props.entrySet()) {
					String k = e.getKey();
					if (k.startsWith("custom_data_layer_") && k.endsWith("/name")) try { customNames.put(Integer.parseInt(k.substring(18, k.length() - 5)), String.valueOf(e.getValue())); } catch (NumberFormatException x) { /* skip */ }
				}
				for (Map.Entry<String,Object> e : l.tileSet.props.entrySet()) {
					if (!e.getKey().startsWith("sources/")) continue;
					int id;
					try { id = Integer.parseInt(e.getKey().substring(8)); } catch (NumberFormatException x) { continue; }
					GodotText.Section src = e.getValue() instanceof GodotText.Call call && call.name.equals("SubResource") ? l.setSubs.get(call.first()) : null;
					if (src == null || !"TileSetAtlasSource".equals(src.attr("type"))) { m.notes.add("tile source " + id + " is not an atlas: left"); continue; }
					TileMaps.Tileset t = new TileMaps.Tileset();
					Object tex = src.props.get("texture");
					String texPath = tex instanceof GodotText.Call tc && tc.name.equals("ExtResource") ? l.setExt.get(tc.first()) : null;
					if (texPath != null) { t.image = texPath; run.usedByScenes.add(texPath); }
					double[] region = vec(src.props.get("texture_region_size"), ts[0], ts[1]);
					double[] margin = vec(src.props.get("margins"), 0, 0), sep = vec(src.props.get("separation"), 0, 0);
					t.tileW = (int) region[0]; t.tileH = (int) region[1];
					t.margin = (int) margin[0]; t.spacing = (int) sep[0];
					int texW = 0;
					if (texPath != null) { File f = run.pkg.file(texPath); if (f != null) { BufferedImage img = MediaFiles.readPicture(f); texW = img.getWidth(); } }
					t.columns = Math.max(1, (texW - t.margin + t.spacing) / Math.max(1, t.tileW + t.spacing));
					t.firstGid = nextGid;
					nextGid += t.columns * 4096;
					// the tiles' physics and custom data ("x:y/0/physics_layer_0/polygon_0/points", "x:y/0/custom_data_0")
					for (Map.Entry<String,Object> p : src.props.entrySet()) {
						String k = p.getKey();
						int colon = k.indexOf(':'), slash = k.indexOf('/');
						if (colon < 0 || slash < colon) continue;
						int ax, ay;
						try { ax = Integer.parseInt(k.substring(0, colon)); ay = Integer.parseInt(k.substring(colon + 1, slash)); } catch (NumberFormatException x) { continue; }
						int local = ay * t.columns + ax;
						if (k.contains("/physics_layer_")) t.props.computeIfAbsent(local, q -> new LinkedHashMap<>()).put("collision", "true");
						int cd = k.indexOf("/custom_data_");
						if (cd >= 0) {
							try {
								int n = Integer.parseInt(k.substring(cd + 13));
								t.props.computeIfAbsent(local, q -> new LinkedHashMap<>()).put(customNames.getOrDefault(n, "data" + n), String.valueOf(p.getValue()));
							} catch (NumberFormatException x) { /* skip */ }
						}
					}
					sources.put(id, t);
					m.tilesets.add(t);
				}
				setsOf.put(key, sources);
			}
			TileMaps.Layer ly = new TileMaps.Layer();
			ly.name = l.name; ly.visible = l.visible; ly.ox = l.ox; ly.oy = l.oy;
			ly.depth = l.z; // (under the sprites of its z_index: Godot's player over the map it walks on)
			ly.cells = new int[m.width * m.height];
			for (int[] cl : l.cells) {
				TileMaps.Tileset t = sources.get(cl[2]);
				if (t == null) continue;
				// (an alternative tile: its flips, as Tiled's flip bits)
				int[] f = flips(source(l, cl[2]), cl[3], cl[4], cl.length > 5 ? cl[5] : 0);
				int bits = (f[0] != 0 ? TileMaps.FLIP_H : 0) | (f[1] != 0 ? TileMaps.FLIP_V : 0) | (f[2] != 0 ? TileMaps.FLIP_D : 0);
				ly.cells[(cl[1] - minY) * m.width + (cl[0] - minX)] = (t.firstGid + cl[4] * t.columns + cl[3]) | bits;
			}
			m.layers.add(ly);
		}
		if (m.tileW == 0) { m.tileW = m.tileH = 16; }
		return m;
	}

	/** A TileSet's source by its id (a sub resource of the scene or of the TileSet's file), or null */
	static GodotText.Section source(GodotLayer l, int id) {
		Object v = l.tileSet == null ? null : l.tileSet.props.get("sources/" + id);
		return v instanceof GodotText.Call c && c.name.equals("SubResource") && l.setSubs != null ? l.setSubs.get(c.first()) : null;
	}

	/** A value of an atlas tile's alternative ("x:y/alternative/key"), or null */
	private static Object tileValue(GodotText.Section src, int ax, int ay, int alt, String key) {
		return src == null ? null : src.props.get(ax + ":" + ay + "/" + alt + "/" + key);
	}

	/** {flip h, flip v, transpose} (1 or 0) of a cell's alternative tile: the alternative's own, turned by the flip bits of its number */
	static int[] flips(GodotText.Section src, int ax, int ay, int alt) {
		int id = alt & ALT_ID;
		boolean h = Boolean.TRUE.equals(tileValue(src, ax, ay, id, "flip_h")) ^ (alt & ALT_FLIP_H) != 0;
		boolean v = Boolean.TRUE.equals(tileValue(src, ax, ay, id, "flip_v")) ^ (alt & ALT_FLIP_V) != 0;
		boolean t = Boolean.TRUE.equals(tileValue(src, ax, ay, id, "transpose")) ^ (alt & ALT_TRANSPOSE) != 0;
		return new int[]{h ? 1 : 0, v ? 1 : 0, t ? 1 : 0};
	}

	/**
	 * Where Godot puts the centre of cell (x, y) on its layer (TileSet.map_to_local), by the tile shape (0 square, 1 isometric,
	 * 2 half-offset square, 3 hexagon), the other shapes' layout (0 stacked, 1 stacked offset, 2 stairs right, 3 stairs down,
	 * 4 diamond right, 5 diamond down) and offset axis (0 horizontal, 1 vertical). Checked against Godot 4.7 for every shape,
	 * layout and axis (tests/data/godot-map-to-local.txt).
	 */
	static double[] godotCentre(int shape, int layout, int axis, double tw, double th, int x, int y) {
		double rx = x, ry = y;
		if (shape != 0) {
			if (axis == 0) switch (layout) {
				case 0 -> rx = x + (Math.floorMod(y, 2) == 0 ? 0 : 0.5);
				case 1 -> rx = x + (Math.floorMod(y, 2) == 1 ? 0 : 0.5);
				case 2 -> rx = x + y / 2.0;
				case 3 -> { rx = x / 2.0; ry = y * 2 + x; }
				case 4 -> { rx = (x + y) / 2.0; ry = y - x; }
				case 5 -> { rx = (x - y) / 2.0; ry = y + x; }
				default -> { }
			} else switch (layout) {
				case 0 -> ry = y + (Math.floorMod(x, 2) == 0 ? 0 : 0.5);
				case 1 -> ry = y + (Math.floorMod(x, 2) == 1 ? 0 : 0.5);
				case 2 -> { rx = x * 2 + y; ry = y / 2.0; }
				case 3 -> ry = y + x / 2.0;
				case 4 -> { rx = x + y; ry = (y - x) / 2.0; }
				case 5 -> { rx = x - y; ry = (x + y) / 2.0; }
				default -> { }
			}
			// (the rows or columns overlap: by half a tile for isometric cells, a quarter for hexagons)
			double ratio = shape == 1 ? 0.5 : shape == 3 ? 0.75 : 1;
			if (axis == 0) ry *= ratio; else rx *= ratio;
		}
		return new double[]{(rx + 0.5) * tw, (ry + 0.5) * th};
	}

	/** A Godot tile layer drawn as Godot draws it: its picture and where the picture's top left is on the stage */
	static final class Drawn { String name = ""; BufferedImage picture; double x, y, depth; boolean visible = true; }

	/** The most pixels a drawn layer has (a layer larger is left, with a note) */
	static final int MAX_DRAWN = 1 << 24;

	/**
	 * Why a scene's Godot layers are drawn as pictures rather than made tile layers, or null: they can be tile layers. Tile
	 * layers are square cells, each showing a tile of the cell's size; Godot also lays isometric, hexagonal and half-offset
	 * cells, and centres a tile's picture (of any size, moved by its texture_origin) on its cell.
	 */
	static String godotDrawnWhy(List<GodotLayer> layers) {
		for (GodotLayer l : layers) {
			if (l.tileSet == null) continue;
			switch (whole(l.tileSet.props.get("tile_shape"), 0)) {
				case 1: return "an isometric map";
				case 2: return "a map of half-offset squares";
				case 3: return "a hexagonal map";
				default: break;
			}
		}
		for (GodotLayer l : layers) if (l.tileSet != null && l.lights != null && !l.cells.isEmpty()) return "a lit map: Godot's lights drawn into it";
		for (GodotLayer l : layers) {
			if (l.tileSet == null || l.cuts == null || l.cuts.length == 0) continue;
			// (a y-sorted layer with nodes between its rows: drawn in pieces, each at its place among them)
			double[] ts = vec(l.tileSet.props.get("tile_size"), 16, 16);
			int first = -1;
			for (int[] cl : l.cells) {
				GodotText.Section src = source(l, cl[2]);
				if (src == null) continue;
				double[] c = godotCentre(0, 0, 0, ts[0], ts[1], cl[0], cl[1]);
				int p = l.piece(l.oy + c[1] + whole(tileValue(src, cl[3], cl[4], (cl.length > 5 ? cl[5] : 0) & ALT_ID, "y_sort_origin"), 0) + l.ySortOrigin);
				if (first < 0) first = p; else if (p != first) return "a y-sorted map drawn among its sprites";
			}
		}
		for (GodotLayer l : layers) {
			if (l.tileSet == null) continue;
			double[] ts = vec(l.tileSet.props.get("tile_size"), 16, 16);
			for (int[] cl : l.cells) {
				GodotText.Section src = source(l, cl[2]);
				if (src == null || !"TileSetAtlasSource".equals(src.attr("type"))) continue;
				double[] region = vec(src.props.get("texture_region_size"), 16, 16);
				double[] size = vec(src.props.get(cl[3] + ":" + cl[4] + "/size_in_atlas"), 1, 1);
				double[] origin = vec(tileValue(src, cl[3], cl[4], (cl.length > 5 ? cl[5] : 0) & ALT_ID, "texture_origin"), 0, 0);
				if (region[0] != ts[0] || region[1] != ts[1] || size[0] != 1 || size[1] != 1 || origin[0] != 0 || origin[1] != 0) return "tiles of another size than the grid";
			}
		}
		return null;
	}

	/** One tile as it is drawn: where (stage pixels), its picture's region, its flips and tint, and its place in the drawing order */
	private record Tile(double left, double top, int w, int h, int[] px, int pw, int sx, int sy, boolean fh, boolean fv, boolean tr, int tint, double order, double cx, int piece) {}

	/**
	 * The layers drawn as Godot draws them, a picture each: a cell's tile (its region of the atlas, size_in_atlas cells big)
	 * centred on the cell (godotCentre) and moved by its texture_origin, flipped and transposed as its alternative says,
	 * tinted by its modulate and the layer's; a y-sorted layer's tiles by their y plus their y_sort_origin, the others row by
	 * row (and each row from the left). A layer with cuts is a picture a piece (GodotLayer.cuts), each at its depth.
	 */
	static List<Drawn> godotDrawn(EngineAssetImport.Run run, List<GodotLayer> layers, List<String> notes) throws IOException {
		List<Drawn> out = new ArrayList<>();
		Map<String,int[]> pictures = new HashMap<>(), sizes = new HashMap<>();
		for (GodotLayer l : layers) {
			if (l.tileSet == null || l.cells.isEmpty()) continue;
			int shape = whole(l.tileSet.props.get("tile_shape"), 0), layout = whole(l.tileSet.props.get("tile_layout"), 0), axis = whole(l.tileSet.props.get("tile_offset_axis"), 0);
			double[] ts = vec(l.tileSet.props.get("tile_size"), 16, 16);
			List<Tile> tiles = new ArrayList<>();
			double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
			for (int[] cl : l.cells) {
				GodotText.Section src = source(l, cl[2]);
				if (src == null || !"TileSetAtlasSource".equals(src.attr("type"))) continue;
				Object tex = src.props.get("texture");
				String texPath = tex instanceof GodotText.Call tc && tc.name.equals("ExtResource") && l.setExt != null ? l.setExt.get(tc.first()) : null;
				if (texPath == null) continue;
				int[] px = pictures.get(texPath);
				if (px == null && !pictures.containsKey(texPath)) {
					File f = run.pkg.file(texPath);
					BufferedImage img = f == null ? null : MediaFiles.readPicture(f);
					if (img == null) notes.add("tileset picture " + texPath + " is missing");
					else { px = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth()); sizes.put(texPath, new int[]{img.getWidth(), img.getHeight()}); run.usedByScenes.add(texPath); }
					pictures.put(texPath, px);
				}
				if (px == null) continue;
				int ax = cl[3], ay = cl[4], alt = cl.length > 5 ? cl[5] : 0, id = alt & ALT_ID;
				double[] region = vec(src.props.get("texture_region_size"), 16, 16), margin = vec(src.props.get("margins"), 0, 0), sep = vec(src.props.get("separation"), 0, 0);
				double[] in = vec(src.props.get(ax + ":" + ay + "/size_in_atlas"), 1, 1);
				int rw = (int) (region[0] * in[0] + sep[0] * (in[0] - 1)), rh = (int) (region[1] * in[1] + sep[1] * (in[1] - 1));
				int sx = (int) (margin[0] + ax * (region[0] + sep[0])), sy = (int) (margin[1] + ay * (region[1] + sep[1]));
				int[] f = flips(src, ax, ay, alt);
				int w = f[2] != 0 ? rh : rw, h = f[2] != 0 ? rw : rh;
				double[] c = godotCentre(shape, layout, axis, ts[0], ts[1], cl[0], cl[1]);
				double[] o = vec(tileValue(src, ax, ay, id, "texture_origin"), 0, 0);
				double left = l.ox + c[0] - w / 2.0 - o[0], top = l.oy + c[1] - h / 2.0 - o[1];
				double order = c[1] + (l.ySort ? whole(tileValue(src, ax, ay, id, "y_sort_origin"), 0) : 0);
				int tint = times(colour(tileValue(src, ax, ay, id, "modulate"), 0xffffffff), l.modulate);
				tiles.add(new Tile(left, top, w, h, px, sizes.get(texPath)[0], sx, sy, f[0] != 0, f[1] != 0, f[2] != 0, tint, order, c[0], l.piece(l.oy + order + l.ySortOrigin)));
			}
			if (tiles.isEmpty()) continue;
			tiles.sort((a, b) -> a.order != b.order ? Double.compare(a.order, b.order) : Double.compare(a.cx, b.cx));
			java.util.TreeMap<Integer, List<Tile>> pieces = new java.util.TreeMap<>();
			for (Tile t : tiles) pieces.computeIfAbsent(t.piece, k -> new ArrayList<>()).add(t);
			for (Map.Entry<Integer, List<Tile>> pe : pieces.entrySet()) {
				Drawn d = drawn(pe.getValue(), l.name + (pieces.size() > 1 ? " " + (pe.getKey() + 1) : ""), notes);
				if (d == null) continue;
				d.depth = l.depths != null && pe.getKey() < l.depths.length ? l.depths[pe.getKey()] : l.z;
				if (l.lights != null) d.picture = l.lights.bake(d.picture, java.awt.geom.AffineTransform.getTranslateInstance(d.x, d.y), l.lightMask);
				d.visible = l.visible;
				out.add(d);
			}
		}
		return out;
	}

	/** Tiles drawn in their order into one picture (its place the tiles' corner), or null when too large */
	private static Drawn drawn(List<Tile> tiles, String name, List<String> notes) {
		double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
		for (Tile t : tiles) {
			x0 = Math.min(x0, Math.ceil(t.left - 0.5)); y0 = Math.min(y0, Math.ceil(t.top - 0.5));
			x1 = Math.max(x1, Math.ceil(t.left - 0.5) + t.w); y1 = Math.max(y1, Math.ceil(t.top - 0.5) + t.h);
		}
		int W = (int) (x1 - x0), H = (int) (y1 - y0);
		if ((long) W * H > MAX_DRAWN) { notes.add("layer " + name + " is too large to draw (" + W + "×" + H + "): left"); return null; }
		int[] dst = new int[W * H];
		for (Tile t : tiles) {
			int dx = (int) (Math.ceil(t.left - 0.5) - x0), dy = (int) (Math.ceil(t.top - 0.5) - y0);
			int sh = t.px.length / t.pw;
			for (int y = 0; y < t.h; y++) for (int x = 0; x < t.w; x++) {
				// (Godot flips the tile where it is drawn, then reads the region across for down when transposed)
				int u = t.fh ? t.w - 1 - x : x, v = t.fv ? t.h - 1 - y : y;
				int px = t.sx + (t.tr ? v : u), py = t.sy + (t.tr ? u : v);
				if (px < 0 || py < 0 || px >= t.pw || py >= sh) continue;
				int col = times(t.px[py * t.pw + px], t.tint);
				if ((col >>> 24) == 0) continue;
				int at = (dy + y) * W + dx + x;
				dst[at] = WebpDecoder.over(col, dst[at]);
			}
		}
		Drawn d = new Drawn();
		d.name = name; d.x = x0; d.y = y0;
		d.picture = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
		d.picture.setRGB(0, 0, W, H, dst, 0, W);
		return d;
	}

	/** Two ARGB colours multiplied (a Godot modulate) */
	static int times(int a, int b) {
		if (b == 0xffffffff) return a;
		int r = 0;
		for (int sh = 0; sh < 32; sh += 8) r |= (((a >>> sh) & 255) * ((b >>> sh) & 255) + 127) / 255 << sh;
		return r;
	}
	/** A Color(r, g, b[, a]) as ARGB, or def */
	static int colour(Object v, int def) {
		if (!(v instanceof GodotText.Call c) || !c.name.equals("Color")) return def;
		double[] n = c.numbers();
		if (n.length < 3) return def;
		int a = n.length > 3 ? clamp(n[3]) : 255;
		return a << 24 | clamp(n[0]) << 16 | clamp(n[1]) << 8 | clamp(n[2]);
	}
	private static int clamp(double v) { return (int) Math.round(Math.max(0, Math.min(1, v)) * 255); }
	private static int whole(Object v, int def) { return v instanceof Double d ? (int) Math.round(d) : v instanceof Integer i ? i : def; }

	private static double[] vec(Object v, double x, double y) {
		if (v instanceof GodotText.Call call) { double[] n = call.numbers(); if (n.length >= 2 && !Double.isNaN(n[0]) && !Double.isNaN(n[1])) return new double[]{n[0], n[1]}; }
		return new double[]{x, y};
	}
	@SuppressWarnings("unchecked")
	private static List<Object> list(Object o) { return o instanceof List ? (List<Object>) o : new ArrayList<>(); }
	private static int num(String s) { try { return (int) Math.round(Double.parseDouble(s)); } catch (RuntimeException e) { return 0; } }
}
