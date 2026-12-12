import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The 2D side of a package import (ENGINE-ASSETS-SPEC-ja.md §5, F3), beside EngineAssetImport's 3D: sprite sheets cut into
 * named icons (Unity's TextureImporter sprites, Aseprite slices, Godot AtlasTexture), frame sequences (Aseprite frames and
 * tags, Godot SpriteFrames, WebP animations) as animation resources shown by a button each, tile maps (Tiled, LDtk) as card
 * or background pictures with the tile table in the user properties tiles2D and tileInfo2D and their objects as named
 * transparent buttons, and fonts kept by the stack.
 */
final class EngineImport2D {
	private EngineImport2D() {}

	/** Where the next button made by the import goes (a row from the top left, wrapping at the card's width) */
	static final class Row { int x = 8, y = 8, high; }

	// ============================================================ pictures

	/** A picture file: a WebP animation is an animation, a Unity sprite sheet its sprites, any other an icon */
	static void picture(EngineAssetImport.Run run, EngineAssetImport.Choice c) throws IOException {
		String path = c.entry.path;
		File f = run.pkg.file(path);
		if (f == null) throw new IOException("Not in the package: " + path);
		String lower = path.toLowerCase(java.util.Locale.ROOT);
		if (lower.endsWith(".webp")) {
			byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
			WebpDecoder.Animation a = WebpDecoder.frames(b);
			if (a.frames.size() > 1) {
				List<int[]> frames = new ArrayList<>();
				for (WebpDecoder.Image i : a.frames) frames.add(i.argb);
				animation(run, c, path, EngineAssetImport.stem(path), frames, a.width, a.height, a.durations, a.loops);
				return;
			}
		}
		List<Sprite> sprites = unitySprites(run, path);
		if (!sprites.isEmpty()) {
			BufferedImage img = MediaFiles.readPicture(f);
			for (Sprite s : sprites) {
				int top = img.getHeight() - s.y - s.h; // Unity counts from the bottom
				if (s.w < 1 || s.h < 1 || s.x < 0 || top < 0 || s.x + s.w > img.getWidth() || top + s.h > img.getHeight()) { run.rep.notes.add(path + ": " + International.t("sprite {0} is outside the picture", s.name)); continue; }
				icon(run, c, path, s.name, img.getSubimage(s.x, top, s.w, s.h));
			}
			return;
		}
		icon(run, c, path, EngineAssetImport.stem(path), MediaFiles.readPicture(f));
	}

	private static final class Sprite { String name; int x, y, w, h; }

	/** The sprites a Unity .meta beside a picture cuts it into (spriteMode 2 = Multiple), in its order */
	@SuppressWarnings("unchecked")
	private static List<Sprite> unitySprites(EngineAssetImport.Run run, String path) {
		List<Sprite> out = new ArrayList<>();
		String meta = run.pkg.text(path + ".meta");
		if (meta == null) return out;
		List<UnityYaml.Document> docs;
		try { docs = UnityYaml.documents(meta); } catch (IllegalArgumentException e) { return out; }
		if (docs.isEmpty()) return out;
		Object ti = docs.get(0).body.get("TextureImporter");
		if (ti == null) ti = UnityYaml.get(docs.get(0).body, "TextureImporter");
		if (ti == null && docs.get(0).type.equals("TextureImporter")) ti = docs.get(0).body;
		if (!"2".equals(UnityYaml.text(ti, "spriteMode"))) return out;
		Object list = UnityYaml.get(ti, "spriteSheet", "sprites");
		if (!(list instanceof List)) return out;
		for (Object o : (List<Object>) list) {
			Sprite s = new Sprite();
			s.name = UnityYaml.text(o, "name");
			s.x = num(UnityYaml.text(o, "rect", "x")); s.y = num(UnityYaml.text(o, "rect", "y"));
			s.w = num(UnityYaml.text(o, "rect", "width")); s.h = num(UnityYaml.text(o, "rect", "height"));
			if (s.name == null || s.name.isEmpty()) s.name = EngineAssetImport.stem(path) + "_" + out.size();
			out.add(s);
		}
		return out;
	}

	static int icon(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, String name, BufferedImage img) throws IOException {
		int id = MediaImport.addIcon(run.st.rsrc, name, img, 1000);
		run.ledger(AssetLedger.refResource("ICON", id), c, path);
		run.rep.taken.add(path + " → icon " + id + " \"" + name + "\"");
		return id;
	}

	// ============================================================ frame sequences

	/** An animation resource and a transparent button on the card that shows it (playing at once, round and round) */
	static void animation(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, String name, List<int[]> frames, int w, int h, List<Integer> durations, int plays) throws IOException {
		byte[] bytes = GifImport.fromFrames(frames, w, h, durations, plays);
		int id = MediaImport.addAnimation(run.st.rsrc, name, bytes, 1000);
		run.ledger(AssetLedger.refResource("ANIM", id), c, path);
		OButton b = button(run, name, w, h);
		b.media = new ButtonMedia(id, "", "contain", "auto", -1);
		run.rep.taken.add(path + " → " + International.t("animation {0} ({1} frames) on button \"{2}\"", String.valueOf(id), String.valueOf(frames.size()), name));
	}

	/** A transparent button with no name shown, put in the import's row */
	static OButton button(EngineAssetImport.Run run, String name, int w, int h) {
		OCardBase into = run.into;
		OButton b = new OButton(into, into.newPartId());
		b.name = name;
		b.style = 1;
		b.showName = false;
		int cw = Math.max(64, run.st.width);
		w = Math.max(1, Math.min(w, cw - 16)); h = Math.max(1, h);
		if (run.row.x > 8 && run.row.x + w > cw - 8) { run.row.x = 8; run.row.y += run.row.high + 8; run.row.high = 0; }
		b.left = run.row.x; b.top = run.row.y; b.width = w; b.height = h;
		run.row.x += w + 8; run.row.high = Math.max(run.row.high, h);
		into.partsList.add(b); into.btnList.add(b);
		run.partsMade = true;
		return b;
	}

	/** An Aseprite file: an animation for each tag (all its frames when it has none), its slices as icons of the first frame */
	static void aseprite(EngineAssetImport.Run run, EngineAssetImport.Choice c) throws IOException {
		String path = c.entry.path;
		File f = run.pkg.file(path);
		if (f == null) throw new IOException("Not in the package: " + path);
		AsepriteReader.Sprite s = AsepriteReader.read(java.nio.file.Files.readAllBytes(f.toPath()));
		String stem = EngineAssetImport.stem(path);
		if (s.otherBlends > 0) run.rep.notes.add(path + ": " + International.t("{0} layers blend other than normal: drawn as normal", String.valueOf(s.otherBlends)));
		if (s.tilemaps > 0) run.rep.notes.add(path + ": " + International.t("{0} tilemap layers were left", String.valueOf(s.tilemaps)));
		if (s.tags.isEmpty()) {
			if (s.frames.size() == 1) {
				BufferedImage img = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB);
				img.setRGB(0, 0, s.width, s.height, s.frames.get(0), 0, s.width);
				icon(run, c, path, stem, img);
			} else animation(run, c, path, stem, s.frames, s.width, s.height, s.durations, 0);
		}
		for (AsepriteReader.Tag t : s.tags) {
			List<Integer> order = new ArrayList<>();
			int from = Math.max(0, Math.min(t.from, s.frames.size() - 1)), to = Math.max(from, Math.min(t.to, s.frames.size() - 1));
			switch (t.direction) {
				case 1: for (int i = to; i >= from; i--) order.add(i); break;
				case 2: for (int i = from; i <= to; i++) order.add(i); for (int i = to - 1; i > from; i--) order.add(i); break;
				case 3: for (int i = to; i >= from; i--) order.add(i); for (int i = from + 1; i < to; i++) order.add(i); break;
				default: for (int i = from; i <= to; i++) order.add(i);
			}
			List<int[]> frames = new ArrayList<>(); List<Integer> d = new ArrayList<>();
			for (int i : order) { frames.add(s.frames.get(i)); d.add(s.durations.get(i)); }
			animation(run, c, path, stem + " " + t.name, frames, s.width, s.height, d, t.repeat);
		}
		for (AsepriteReader.Slice sl : s.slices) {
			if (sl.w < 1 || sl.h < 1 || sl.x < 0 || sl.y < 0 || sl.x + sl.w > s.width || sl.y + sl.h > s.height) continue;
			BufferedImage img = new BufferedImage(s.width, s.height, BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, s.width, s.height, s.frames.get(0), 0, s.width);
			icon(run, c, path, sl.name, img.getSubimage(sl.x, sl.y, sl.w, sl.h));
		}
	}

	/** A Godot resource (.tres): SpriteFrames become animations, an AtlasTexture an icon; others are left */
	@SuppressWarnings("unchecked")
	static void godotResource(EngineAssetImport.Run run, EngineAssetImport.Choice c) throws IOException {
		String path = c.entry.path;
		String text = run.pkg.text(path);
		if (text == null) throw new IOException("Not in the package: " + path);
		List<GodotText.Section> sections = GodotText.parse(text);
		if (sections.isEmpty()) throw new IOException(International.t("This kind of Godot resource is not taken in"));
		String type = sections.get(0).attr("type");
		java.util.Map<String,String> ext = new java.util.HashMap<>();
		java.util.Map<String,GodotText.Section> subs = new java.util.HashMap<>();
		GodotText.Section res = null;
		for (GodotText.Section s : sections) {
			if (s.tag.equals("ext_resource")) ext.put(s.attr("id"), s.attr("path"));
			else if (s.tag.equals("sub_resource")) subs.put(s.attr("id"), s);
			else if (s.tag.equals("resource")) res = s;
		}
		if (res == null) throw new IOException(International.t("This kind of Godot resource is not taken in"));
		java.util.Map<String,BufferedImage> pictures = new java.util.HashMap<>();
		String stem = EngineAssetImport.stem(path);
		if ("AtlasTexture".equals(type)) {
			BufferedImage img = atlas(run, c, res.props, ext, pictures, path);
			if (img == null) throw new IOException(International.t("The picture of {0} is missing", path));
			icon(run, c, path, stem, img);
			return;
		}
		if (!"SpriteFrames".equals(type)) throw new IOException(International.t("This kind of Godot resource is not taken in"));
		Object anims = res.props.get("animations");
		if (!(anims instanceof List)) return;
		for (Object ao : (List<Object>) anims) {
			if (!(ao instanceof Map)) continue;
			Map<String,Object> a = (Map<String,Object>) ao;
			String name = String.valueOf(a.getOrDefault("name", "default"));
			double speed = a.get("speed") instanceof Double sp && sp > 0 ? sp : 5;
			boolean loop = !Boolean.FALSE.equals(a.get("loop"));
			List<int[]> frames = new ArrayList<>(); List<Integer> durations = new ArrayList<>();
			int w = 0, h = 0;
			List<BufferedImage> imgs = new ArrayList<>();
			if (a.get("frames") instanceof List<?> fl) for (Object fo : fl) {
				Object tex = fo instanceof Map<?, ?> fm ? fm.get("texture") : fo;
				double dur = fo instanceof Map<?, ?> fm2 && fm2.get("duration") instanceof Double dd ? dd : 1;
				BufferedImage img = texture(run, c, tex, ext, subs, pictures, path);
				if (img == null) continue;
				imgs.add(img);
				w = Math.max(w, img.getWidth()); h = Math.max(h, img.getHeight());
				durations.add((int) Math.round(dur / speed * 1000));
			}
			if (imgs.isEmpty()) { run.rep.notes.add(path + ": " + International.t("animation {0} has no frames", name)); continue; }
			for (BufferedImage img : imgs) {
				// frames of other sizes centred on the largest
				BufferedImage full = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
				java.awt.Graphics2D g = full.createGraphics();
				g.drawImage(img, (w - img.getWidth()) / 2, (h - img.getHeight()) / 2, null);
				g.dispose();
				frames.add(full.getRGB(0, 0, w, h, null, 0, w));
			}
			animation(run, c, path, stem + " " + name, frames, w, h, durations, loop ? 0 : 1);
		}
	}
	private static BufferedImage texture(EngineAssetImport.Run run, EngineAssetImport.Choice c, Object tex, Map<String,String> ext, Map<String,GodotText.Section> subs, Map<String,BufferedImage> pictures, String from) throws IOException {
		if (!(tex instanceof GodotText.Call call)) return null;
		if (call.name.equals("ExtResource")) return godotPicture(run, c, ext.get(call.first()), pictures, from);
		if (call.name.equals("SubResource")) { GodotText.Section s = subs.get(call.first()); return s == null ? null : atlas(run, c, s.props, ext, pictures, from); }
		return null;
	}
	private static BufferedImage atlas(EngineAssetImport.Run run, EngineAssetImport.Choice c, Map<String,Object> p, Map<String,String> ext, Map<String,BufferedImage> pictures, String from) throws IOException {
		Object at = p.get("atlas");
		BufferedImage img = at instanceof GodotText.Call call && call.name.equals("ExtResource") ? godotPicture(run, c, ext.get(call.first()), pictures, from) : null;
		if (img == null) return null;
		if (p.get("region") instanceof GodotText.Call r) {
			double[] v = r.numbers();
			if (v.length >= 4) {
				int x = (int) v[0], y = (int) v[1], w = (int) v[2], h = (int) v[3];
				if (w > 0 && h > 0 && x >= 0 && y >= 0 && x + w <= img.getWidth() && y + h <= img.getHeight()) return img.getSubimage(x, y, w, h);
			}
		}
		return img;
	}
	private static BufferedImage godotPicture(EngineAssetImport.Run run, EngineAssetImport.Choice c, String res, Map<String,BufferedImage> pictures, String from) throws IOException {
		if (res == null) return null;
		String path = new EngineAssetImport.GodotScene(run, c).path(res, from);
		if (path == null) return null;
		if (pictures.containsKey(path)) return pictures.get(path);
		File f = run.pkg.file(path);
		BufferedImage img = f == null ? null : MediaFiles.readPicture(f);
		pictures.put(path, img);
		if (img != null) { run.usedByScenes.add(path); run.coverLedger(c, path); }
		return img;
	}

	// ============================================================ tile maps

	/** A Tiled map or an LDtk project: each map (level) drawn on the card, or on cards of their own when it is larger */
	static void tileMap(EngineAssetImport.Run run, EngineAssetImport.Choice c) throws IOException {
		String path = c.entry.path;
		String text = run.pkg.text(path);
		if (text == null) throw new IOException("Not in the package: " + path);
		TileMaps.Texts texts = p -> { run.usedByScenes.add(p); return run.pkg.text(p); };
		List<TileMaps.Map2D> maps = path.toLowerCase(java.util.Locale.ROOT).endsWith(".ldtk") ? TileMaps.ldtk(text, path, texts) : List.of(TileMaps.tmx(text, path, texts));
		placeMaps(run, c, path, maps, path.toLowerCase(java.util.Locale.ROOT).endsWith(".ldtk"));
	}

	/** The pictures of a package's files for drawing maps (kept out, an error, when a file's licence keeps it out) */
	static TileMaps.Pictures pictures(EngineAssetImport.Run run, EngineAssetImport.Choice c) {
		java.util.Map<String,int[]> cache = new java.util.HashMap<>();
		TileMaps.Pictures pictures = (p, size) -> {
			if (cache.containsKey(p)) { int[] v = cache.get(p); if (v == null) return null; size[0] = v[v.length - 2]; size[1] = v[v.length - 1]; return java.util.Arrays.copyOf(v, v.length - 2); }
			File f = run.pkg.file(p);
			if (f == null) { cache.put(p, null); return null; }
			try { run.coverLedger(c, p); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
			try {
				BufferedImage img = MediaFiles.readPicture(f);
				int w = img.getWidth(), h = img.getHeight();
				int[] px = img.getRGB(0, 0, w, h, null, 0, w);
				int[] keep = java.util.Arrays.copyOf(px, px.length + 2); keep[px.length] = w; keep[px.length + 1] = h;
				cache.put(p, keep);
				size[0] = w; size[1] = h;
				run.usedByScenes.add(p);
				return px;
			} catch (IOException e) { cache.put(p, null); return null; }
		};
		return pictures;
	}

	/**
	 * Maps placed: as tile layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.6, the default since 2026-12-02) when the stack has
	 * sprites (hz1) and the map can be (orthogonal, tilesets of one picture each); else, or with run.baked, drawn into card
	 * pictures: on the card taken into when it fits and has none yet, else on cards of their own (cut at whole tiles)
	 */
	static void placeMaps(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, List<TileMaps.Map2D> maps, boolean named) throws IOException {
		TileMaps.Pictures pictures = pictures(run, c);
		boolean ldtk = named;
		for (TileMaps.Map2D m : maps) {
			String why = run.baked ? null : layersCannot(run, m);
			if (!run.baked && why == null) { tileLayers(run, c, path, m, ldtk, pictures); continue; }
			if (why != null) run.rep.notes.add(path + (m.name.isEmpty() ? "" : " (" + m.name + ")") + ": " + International.t("drawn into the card picture: {0}", International.t(why)));
			int[] px;
			try { px = TileMaps.draw(m, pictures); } catch (java.io.UncheckedIOException e) { throw e.getCause(); }
			for (String n : m.notes) run.rep.notes.add(path + ": " + n);
			int W = m.pixelWidth(), H = m.pixelHeight();
			int cw = Math.max(32, run.st.width), ch = Math.max(32, run.st.height);
			String info = TileMaps.info(m);
			if (W <= cw && H <= ch && !run.mapOnInto) {
				// it fits: the picture, the tiles and the objects of the card (or background) it was taken into
				piece(run, c, path, ldtk ? m.name : "", m, run.into, px, W, H, 0, 0, W, H, 0, 0, m.width, m.height, info, 0, 0);
				run.mapOnInto = true;
				continue;
			}
			// larger: cut at whole tiles into pieces the size of a card, each on a card of its own after this one
			int tw = Math.max(1, m.tileW), th = Math.max(1, m.tileH);
			int cols = m.orientation.equals("isometric") ? 0 : Math.max(1, cw / tw), rows = m.orientation.equals("isometric") ? 0 : Math.max(1, ch / th);
			int pw = cols > 0 ? cols * tw : cw, ph = rows > 0 ? rows * th : ch;
			int nx = (W + pw - 1) / pw, ny = (H + ph - 1) / ph;
			if ((long) nx * ny > 400) throw new IOException(International.t("The map is too large: {0} cards", String.valueOf(nx * ny)));
			int made = 0;
			for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
				OCardBase target;
				if (!run.mapOnInto && made == 0 && run.into instanceof OCard) { target = run.into; run.mapOnInto = true; }
				else target = newCard(run);
				int x0 = cols > 0 ? i * cols : 0, y0 = rows > 0 ? j * rows : 0;
				int x1 = cols > 0 ? Math.min(m.width, x0 + cols) : m.width, y1 = rows > 0 ? Math.min(m.height, y0 + rows) : m.height;
				piece(run, c, path, ldtk ? m.name : "", m, target, px, W, H, i * pw, j * ph, Math.min(pw, W - i * pw), Math.min(ph, H - j * ph), x0, y0, x1, y1, info, i + 1, j + 1);
				made++;
			}
			if (made > 1) run.rep.notes.add(path + ": " + International.t("map {0} is larger than a card: cut into {1} cards", m.name, String.valueOf(made)));
		}
	}

	/** One card-sized piece of a map: its picture, tile table, tile info and objects on the card or background given */
	private static void piece(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, String level, TileMaps.Map2D m, OCardBase on, int[] px, int W, int H,
			int sx, int sy, int pw, int ph, int x0, int y0, int x1, int y1, String info, int col, int row) throws IOException {
		int[] part = new int[pw * ph];
		for (int y = 0; y < ph; y++) System.arraycopy(px, (sy + y) * W + sx, part, y * pw, pw);
		BufferedImage img = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, pw, ph, part, 0, pw);
		String file = cardPicture(run, on, img);
		if (!m.orientation.equals("isometric") || col == 0) on.setUserProp("tiles2D", TileMaps.table(m, x0, y0, x1, y1));
		if (!info.isEmpty()) on.setUserProp("tileInfo2D", info);
		on.setUserProp("tileSize2D", m.tileW + "," + m.tileH);
		if (col > 0) on.setUserProp("mapPiece2D", m.name + "," + col + "," + row);
		run.ledger(AssetLedger.refPicture(file), c, path);
		run.rep.taken.add(path + (level.isEmpty() ? "" : " (" + level + ")") + " → " + (on instanceof OCard ? International.t("the picture of card {0}", String.valueOf(on.id)) : International.t("the picture of background {0}", String.valueOf(on.id))) + (col > 0 ? " [" + col + "," + row + "]" : ""));
		// objects in this piece: transparent buttons at their places
		for (TileMaps.Layer l : m.layers) for (TileMaps.Obj o : l.objects) {
			int ox = (int) Math.round(o.x + l.ox) - sx, oy = (int) Math.round(o.y + l.oy) - sy;
			int ow = (int) Math.max(1, Math.round(o.w)), oh = (int) Math.max(1, Math.round(o.h));
			if (o.point || o.w <= 0 || o.h <= 0) { ox -= 4; oy -= 4; ow = 8; oh = 8; }
			if (ox + ow <= 0 || oy + oh <= 0 || ox >= pw || oy >= ph) continue;
			OButton b = new OButton(on, on.newPartId());
			b.name = o.name.isEmpty() ? o.type : o.name;
			b.style = 1; b.showName = false;
			b.left = ox; b.top = oy; b.width = ow; b.height = oh;
			if (!o.type.isEmpty()) b.setUserProp("type2D", o.type);
			if (!l.name.isEmpty()) b.setUserProp("layer2D", l.name);
			for (Map.Entry<String,String> e : o.props.entrySet()) if (validName(e.getKey())) b.setUserProp(e.getKey(), e.getValue());
			on.partsList.add(b); on.btnList.add(b);
			run.partsMade = true;
		}
	}
	/** A picture made the picture of a card or background (a PNG file of the stack): its file's name */
	private static String cardPicture(EngineAssetImport.Run run, OCardBase on, BufferedImage img) throws IOException {
		String file = "BMAP_" + on.id + ".png";
		for (int k = 2; new File(run.st.rsrc.ownDirectory(), file).exists() && !file.equals(on.bitmapName); k++) file = "BMAP_" + on.id + "_" + k + ".png";
		if (run.st.rsrc.ownDirectory() == null) throw new IOException("The stack has no file");
		javax.imageio.ImageIO.write(img, "png", new File(run.st.rsrc.ownDirectory(), file));
		on.bitmapName = file;
		on.changed = true;
		HzImages.forget(run.st, file);
		run.picturesChanged = true;
		return file;
	}

	/**
	 * Godot layers drawn as pictures (EngineMaps2D.godotDrawn: isometric, hexagonal and half-offset maps, tiles another size
	 * than their cells): on the card taken into, each a picture layer of its picture (an icon) where Godot shows it on the
	 * stage, at its z_index (so under the sprites of that depth). A stack without the sprite layer gets them drawn into the
	 * card's picture instead, where the card shows the stage (its top left).
	 */
	static void placeDrawn(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, List<EngineMaps2D.Drawn> drawn, String why) throws IOException {
		if (drawn.isEmpty()) return;
		OCardBase on;
		if (!run.mapOnInto) { on = run.into; run.mapOnInto = true; } else on = newCard(run);
		StackCompat sc = run.st.compat();
		if (sc.hyperCard() || sc == StackCompat.OXT) {
			int W = Math.max(32, run.st.width), H = Math.max(32, run.st.height);
			BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g = img.createGraphics();
			for (EngineMaps2D.Drawn d : drawn) if (d.visible) g.drawImage(d.picture, (int) Math.round(d.x), (int) Math.round(d.y), null);
			g.dispose();
			String file = cardPicture(run, on, img);
			run.ledger(AssetLedger.refPicture(file), c, path);
			run.rep.notes.add(path + ": " + International.t("drawn into the card picture: {0}", International.t(why)));
			run.rep.taken.add(path + " → " + (on instanceof OCard ? International.t("the picture of card {0}", String.valueOf(on.id)) : International.t("the picture of background {0}", String.valueOf(on.id))));
			return;
		}
		run.rep.notes.add(path + ": " + International.t("drawn as picture layers: {0}", International.t(why)));
		double[] bounds = on.spriteBounds != null ? on.spriteBounds.clone() : new double[]{0, 0, 0, 0};
		for (EngineMaps2D.Drawn d : drawn) {
			String name = d.name.isEmpty() ? stemOf(path) : d.name;
			int id = icon(run, c, path, name, d.picture);
			OPictureLayer l = PictureLayers.create(on, d.name, Integer.toString(id));
			l.originX = d.x; l.originY = d.y; l.depth = d.depth;
			l.setVisibleInternal(d.visible);
			bounds[0] = Math.min(bounds[0], d.x); bounds[1] = Math.min(bounds[1], d.y);
			bounds[2] = Math.max(bounds[2], d.x + d.picture.getWidth()); bounds[3] = Math.max(bounds[3], d.y + d.picture.getHeight());
		}
		on.spriteBounds = bounds;
		on.changed = true;
		run.st.changed = true;
		run.partsMade = true;
		String where = on instanceof OCard ? International.t("card {0}", String.valueOf(on.id)) : International.t("background {0}", String.valueOf(on.id));
		run.rep.taken.add(path + " → " + International.t("{0} picture layers on {1}", String.valueOf(drawn.size()), where));
	}

	/** Why a map cannot come in as tile layers, or null: it can */
	private static String layersCannot(EngineAssetImport.Run run, TileMaps.Map2D m) {
		StackCompat sc = run.st.compat();
		if (sc.hyperCard() || sc == StackCompat.OXT) return "the stack has no sprite layer (a HyperCard or OpenXTalk stack)";
		if (m.orientation.equals("isometric")) return "an isometric map";
		for (TileMaps.Tileset t : m.tilesets) {
			if (!t.images.isEmpty()) return "a tileset of separate pictures";
			// (Unity: a picture a tile, packed into one when each is a cell's size)
			for (int[] sz : t.ownSize.values()) if (sz[0] != m.tileW || sz[1] != m.tileH) return "tiles of another size than the grid";
		}
		if ((long) m.width * m.height > OTileLayer.MAX_CELLS) return "the map is too large";
		return null;
	}

	/**
	 * One map (an LDtk level) as tile layers of a card: the card taken into first, then a card of its own each. Its tilesets
	 * become the stack's tileset2D (the picture an icon; collision shapes and solid make solid tiles, platform, type and the
	 * other properties kept on the tiles); each tile layer a tileLayer2D (one a tileset it uses), an LDtk IntGrid a hidden layer
	 * whose tiles' type is the value's name, an image layer a sprite of that picture, objects (entities) sprites with only a hit
	 * box (their type the group, their properties custom ones); spriteBounds the map's size.
	 */
	private static void tileLayers(EngineAssetImport.Run run, EngineAssetImport.Choice c, String path, TileMaps.Map2D m, boolean ldtk, TileMaps.Pictures pictures) throws IOException {
		OCardBase on;
		if (!run.mapOnInto) { on = run.into; run.mapOnInto = true; } else on = newCard(run);
		for (String n : m.notes) run.rep.notes.add(path + ": " + n);
		int W = m.pixelWidth(), H = m.pixelHeight();
		// the tilesets
		java.util.Map<TileMaps.Tileset, OTileset> sets = new java.util.HashMap<>();
		for (TileMaps.Tileset t : m.tilesets) {
			boolean packed = t.image == null && !t.own.isEmpty();
			if (t.image == null && !packed) continue;
			String key = packed ? "own|" + path + "|" + m.tilesets.indexOf(t) + "|" + m.name : t.image + "|" + t.tileW + "," + t.tileH + "|" + t.spacing + "," + t.margin;
			OTileset ts = run.tilesets2d.get(key);
			if (ts == null) {
				BufferedImage img = null;
				Integer shared = packed ? null : run.tilePictures.get(t.image);
				if (shared != null) { /* (the picture is an icon already: another tile size of it) */ }
				else if (packed) {
					// a picture a tile (Unity): packed into one, tile n at place n-1 of a grid 16 across
					int top = 0;
					for (int k : t.own.keySet()) top = Math.max(top, k);
					int cols = Math.min(16, top + 1), rows = top / cols + 1;
					img = new BufferedImage(cols * m.tileW, rows * m.tileH, BufferedImage.TYPE_INT_ARGB);
					for (Map.Entry<Integer, int[]> e : t.own.entrySet()) {
						int k = e.getKey();
						img.setRGB((k % cols) * m.tileW, (k / cols) * m.tileH, m.tileW, m.tileH, e.getValue(), 0, m.tileW);
					}
					t.tileW = m.tileW; t.tileH = m.tileH; t.spacing = 0; t.margin = 0;
				} else {
					int[] sz = new int[2];
					int[] px;
					try { px = pictures.picture(t.image, sz); } catch (java.io.UncheckedIOException e) { throw e.getCause(); }
					if (px == null) { run.rep.notes.add(path + ": tileset picture " + t.image + " is missing"); continue; }
					img = new BufferedImage(sz[0], sz[1], BufferedImage.TYPE_INT_ARGB);
					img.setRGB(0, 0, sz[0], sz[1], px, 0, sz[0]);
				}
				String name = !t.name.isEmpty() ? t.name : packed ? (m.name.isEmpty() ? "tiles" : m.name) : stemOf(t.image);
				int id = shared != null ? shared : icon(run, c, packed ? path : t.image, name, img);
				if (!packed) run.tilePictures.put(t.image, id);
				String unique = name;
				for (int k = 2; TileLayers.tileset(run.st, unique) != null && TileLayers.tileset(run.st, unique).name.equalsIgnoreCase(unique); k++) unique = name + " " + k;
				try { ts = TileLayers.createTileset(run.st, unique, Integer.toString(id), Math.max(1, t.tileW), Math.max(1, t.tileH)); }
				catch (xTalkException e) { throw new IOException(e.getMessage()); }
				ts.spacing = t.spacing; ts.margin = t.margin;
				for (Map.Entry<Integer, Map<String, String>> e : t.props.entrySet()) {
					Map<String, String> own = new java.util.LinkedHashMap<>();
					for (Map.Entry<String, String> p : e.getValue().entrySet()) {
						String k = p.getKey().toLowerCase(java.util.Locale.ROOT), v = p.getValue();
						if (k.equals("collision") || k.equals("solid")) { if (!"false".equalsIgnoreCase(v)) own.put("solid", "true"); }
						else if (k.equals("platform") || k.equals("oneway") || k.equals("one_way")) { if (!"false".equalsIgnoreCase(v)) own.put("platform", "true"); }
						else if (k.equals("type") && !v.isEmpty()) own.put("type", v);
						else if (validName(p.getKey())) own.put(k, v);
					}
					if (!own.isEmpty()) ts.tiles.put(e.getKey() + 1, own);
				}
				run.tilesets2d.put(key, ts);
				run.rep.taken.add(path + " → tileset2D \"" + ts.name + "\"");
			}
			sets.put(t, ts);
		}
		// the layers, bottom first
		double depth = 0; int layersMade = 0;
		for (TileMaps.Layer ly : m.layers) {
			depth = Double.isNaN(ly.depth) ? depth + 1 : ly.depth;
			if (ly.cells != null) {
				// Tiled: one tile layer a tileset the layer uses
				java.util.Map<TileMaps.Tileset, OTileLayer> made = new java.util.LinkedHashMap<>();
				for (int i = 0; i < ly.cells.length; i++) {
					int g = ly.cells[i], gid = g & TileMaps.GID;
					if (gid == 0) continue;
					TileMaps.Tileset t = TileMaps.setOf(m, gid);
					OTileset ts = t == null ? null : sets.get(t);
					if (ts == null) continue;
					OTileLayer l = made.get(t);
					if (l == null) { l = newLayer(run, on, m, ly, ts, m.width, m.height, depth); made.put(t, l); }
					l.cells[i] = (gid - t.firstGid + 1) | (g & (TileMaps.FLIP_H | TileMaps.FLIP_V | TileMaps.FLIP_D));
				}
				if (made.size() > 1) for (Map.Entry<TileMaps.Tileset, OTileLayer> e : made.entrySet()) e.getValue().name = ly.name + " " + e.getValue().tileset().name;
				layersMade += made.size();
			}
			if (!ly.placed.isEmpty()) {
				// LDtk: the tiles placed at pixels, into the cells of the grid
				java.util.Map<Integer, OTileLayer> made = new java.util.LinkedHashMap<>();
				int off = 0;
				for (int[] p : ly.placed) {
					TileMaps.Tileset t = m.tilesets.get(p[5]);
					OTileset ts = sets.get(t);
					if (ts == null) continue;
					int cw = Math.max(1, m.tileW), chh = Math.max(1, m.tileH);
					if (p[0] % cw != 0 || p[1] % chh != 0) off++;
					int cx = Math.floorDiv(p[0], cw), cy = Math.floorDiv(p[1], chh);
					if (cx < 0 || cy < 0 || cx >= m.width || cy >= m.height) continue;
					OTileLayer l = made.get(p[5]);
					if (l == null) { l = newLayer(run, on, m, ly, ts, m.width, m.height, depth); made.put(p[5], l); }
					int flips = ((p[4] & 1) != 0 ? OTileLayer.FLIP_H : 0) | ((p[4] & 2) != 0 ? OTileLayer.FLIP_V : 0);
					l.cells[cy * m.width + cx] = (p[6] + 1) | flips;
				}
				if (off > 0) run.rep.notes.add(path + ": " + International.t("{0} tiles of layer {1} were off the grid: put in the nearest cell", String.valueOf(off), ly.name));
				if (made.size() > 1) for (OTileLayer l : made.values()) l.name = ly.name + " " + l.tileset().name;
				layersMade += made.size();
			}
			if (ly.values != null) {
				// LDtk IntGrid: a hidden layer whose tiles are the values (their type the value's name)
				String key = "intgrid|" + path;
				OTileset ts = run.tilesets2d.get(key);
				if (ts == null) {
					String name = "IntGrid";
					for (int k = 2; TileLayers.tileset(run.st, name) != null && TileLayers.tileset(run.st, name).name.equalsIgnoreCase(name); k++) name = "IntGrid " + k;
					try { ts = TileLayers.createTileset(run.st, name, "", Math.max(1, m.tileW), Math.max(1, m.tileH)); }
					catch (xTalkException e) { throw new IOException(e.getMessage()); }
					for (Map.Entry<Integer, String> e : m.valueNames.entrySet()) if (e.getKey() > 0) {
						Map<String, String> own = new java.util.LinkedHashMap<>();
						own.put("type", e.getValue().isEmpty() ? "value " + e.getKey() : e.getValue());
						ts.tiles.put(e.getKey(), own);
					}
					run.tilesets2d.put(key, ts);
				}
				OTileLayer l = newLayer(run, on, m, ly, ts, m.width, m.height, depth);
				l.name = ly.name + (ly.placed.isEmpty() ? "" : " values");
				l.setVisibleInternal(false);
				for (int i = 0; i < ly.values.length && i < l.cells.length; i++) l.cells[i] = Math.max(0, ly.values[i]);
				layersMade++;
			}
			if ("image".equals(ly.kind) && ly.image != null) {
				int[] sz = new int[2];
				int[] px;
				try { px = pictures.picture(ly.image, sz); } catch (java.io.UncheckedIOException e) { throw e.getCause(); }
				if (px != null) {
					BufferedImage img = new BufferedImage(sz[0], sz[1], BufferedImage.TYPE_INT_ARGB);
					img.setRGB(0, 0, sz[0], sz[1], px, 0, sz[0]);
					int id = icon(run, c, ly.image, ly.name.isEmpty() ? stemOf(ly.image) : ly.name, img);
					OSprite sp = SpriteLayer.create(on, ly.name);
					sp.icon = Integer.toString(id);
					sp.x = ly.ox + sz[0] / 2.0; sp.y = ly.oy + sz[1] / 2.0;
					sp.depth = depth; sp.pickable = false;
					sp.opacity = Math.max(0, Math.min(100, ly.opacity * 100));
					sp.setVisibleInternal(ly.visible);
				}
			}
			for (TileMaps.Obj o : ly.objects) {
				// an object: a sprite with only its hit box (scrolls with the map, unlike a button)
				OSprite sp = SpriteLayer.create(on, o.name.isEmpty() ? o.type : o.name);
				double ow = o.point || o.w <= 0 || o.h <= 0 ? 8 : o.w, oh = o.point || o.w <= 0 || o.h <= 0 ? 8 : o.h;
				double ox = o.x + ly.ox, oy = o.y + ly.oy;
				if (o.point || o.w <= 0 || o.h <= 0) { sp.x = ox; sp.y = oy; } else { sp.x = ox + ow / 2; sp.y = oy + oh / 2; }
				sp.w = ow; sp.h = oh; sp.depth = depth;
				if (!o.type.isEmpty()) { try { sp.setProperty("group", o.type); } catch (xTalkException e) { } sp.setUserProp("type2d", o.type); }
				if (!ly.name.isEmpty()) sp.setUserProp("layer2d", ly.name);
				for (Map.Entry<String,String> e : o.props.entrySet()) if (validName(e.getKey())) sp.setUserProp(e.getKey().toLowerCase(java.util.Locale.ROOT), e.getValue());
			}
		}
		on.spriteBounds = new double[]{Math.min(0, m.cellX * m.tileW), Math.min(0, m.cellY * m.tileH), Math.max(W, m.cellX * m.tileW + W), Math.max(H, m.cellY * m.tileH + H)};
		on.changed = true;
		run.st.changed = true;
		run.partsMade = true;
		String where = on instanceof OCard ? International.t("card {0}", String.valueOf(on.id)) : International.t("background {0}", String.valueOf(on.id));
		run.rep.taken.add(path + (ldtk && !m.name.isEmpty() ? " (" + m.name + ")" : "") + " → " + International.t("{0} tile layers on {1}", String.valueOf(layersMade), where));
	}
	private static OTileLayer newLayer(EngineAssetImport.Run run, OCardBase on, TileMaps.Map2D m, TileMaps.Layer ly, OTileset ts, int cols, int rows, double depth) throws IOException {
		OTileLayer l;
		try { l = TileLayers.create(on, ly.name, ts, cols, rows); } catch (xTalkException e) { throw new IOException(e.getMessage()); }
		// (where the map's first cell is: a Godot map cut to the cells it uses starts where they do)
		l.originX = ly.ox + m.cellX * m.tileW; l.originY = ly.oy + m.cellY * m.tileH;
		l.depth = depth;
		l.opacity = Math.max(0, Math.min(100, ly.opacity * 100));
		l.setVisibleInternal(ly.visible);
		return l;
	}
	private static String stemOf(String path) {
		String n = path.substring(path.lastIndexOf('/') + 1);
		int dot = n.lastIndexOf('.');
		return dot > 0 ? n.substring(0, dot) : n;
	}

	private static boolean validName(String n) {
		if (n.isEmpty() || !Character.isLetter(n.charAt(0))) return false;
		for (char ch : n.toCharArray()) if (!Character.isLetterOrDigit(ch) && ch != '_') return false;
		return true;
	}

	/** A card of the current background after the last one this import made */
	private static OCard newCard(EngineAssetImport.Run run) {
		OStack st = run.st;
		OCard cd = new OCard(st);
		cd.id = st.newCardOrBgId();
		cd.bgid = st.curCard.bg != null ? st.curCard.bg.id : st.curCard.bgid;
		cd.changed = true;
		int at = run.lastCardIndex < 0 ? st.GetNumberof(st.curCard) : run.lastCardIndex;
		st.AddNewCard(at, cd.id);
		run.lastCardIndex = at + 1; // (the new OCard put itself in cdCacheList)
		st.changed = true;
		return cd;
	}

	// ============================================================ fonts

	/** A TrueType, OpenType or WOFF font kept as the stack's own (an 'sfnt' resource named after its family) */
	static void font(EngineAssetImport.Run run, EngineAssetImport.Choice c) throws IOException {
		String path = c.entry.path;
		File f = run.pkg.file(path);
		if (f == null) throw new IOException("Not in the package: " + path);
		if (f.length() > FontFiles.MAX_BYTES) throw new IOException(International.t("The font file is too large"));
		byte[] sfnt = FontFiles.sfnt(java.nio.file.Files.readAllBytes(f.toPath()));
		String family = FontFiles.family(sfnt);
		if (family == null || family.isEmpty()) family = EngineAssetImport.stem(path);
		boolean otf = FontFiles.be32(sfnt, 0) == 0x4F54544F;
		File tmp = File.createTempFile("hzfont", otf ? ".otf" : ".ttf");
		try {
			java.nio.file.Files.write(tmp.toPath(), sfnt);
			try { java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, tmp); }
			catch (java.awt.FontFormatException e) { throw new IOException(International.t("The font cannot be read: {0}", String.valueOf(e.getMessage()))); }
			int id = MediaImport.addFile(run.st.rsrc, tmp, "sfnt", family, 1000);
			run.ledger(AssetLedger.refResource("sfnt", id), c, path);
			run.rep.taken.add(path + " → " + International.t("font \"{0}\"", family));
			UiHost.get().stackStrikeFontForget(run.st.rsrc);
		} finally { tmp.delete(); }
	}

	private static int num(String s) { try { return (int) Math.round(Double.parseDouble(s)); } catch (RuntimeException e) { return 0; } }
}
