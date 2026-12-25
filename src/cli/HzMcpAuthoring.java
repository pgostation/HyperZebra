import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * hz mcp's authoring tools: new_card, delete_card, new_part, delete_part, set_properties and import_media change what the
 * stack holds (its cards, backgrounds, buttons, fields, shapes, panels, sprites, 2D layers and emitters, tilesets, icons,
 * sounds, card pictures and their properties), as the IDE does; the 3D tools' changes are kept the same way (Tool3D).
 * <p>
 * Each change is an {@link Op}: done at once on the working copy (so runs and screenshots show it) and kept, so that
 * save_stack does it again - the same way, with the same ids - on the stack as its file holds it, and reset_stack on a
 * fresh copy. What the runs did to the working copy (a field a script filled, a card a script made, the card shown) is
 * therefore never written with them. For the same reason no message is sent (newCard, newButton, deleteCard, a setProp
 * handler …): what a handler did would not be done again when the change is saved.
 * <p>
 * The tools work only on what the stack's file holds (with the changes made by these tools): an object a script made while
 * the stack ran is refused, as a change to it could not be saved.
 */
final class HzMcpAuthoring {

	/** One change, done the same way on any copy of the stack (the working copy, a fresh copy, the stack's file) */
	interface Op {
		/** What it did, for a report ("new card card:1761") */
		String what();
		/** Done on st (the current stack: HZ.stack() == st) on the script thread */
		void apply(OStack st) throws HzMcp.ToolError;
	}

	/** The changes since the stack was opened or saved, in the order they were made */
	final List<Op> ops = new ArrayList<>();
	/**
	 * The stack open in the HyperZebra app (the live link, LIVE-LINK-SPEC-ja.md §5.2): it is what the app saves, so there is no
	 * file to keep apart from it; everything with a key may be changed, only what has none (spawned while the stack ran: it goes
	 * when the card is left) is refused
	 */
	final boolean live;

	HzMcpAuthoring() { this(false); }
	HzMcpAuthoring(boolean live) { this.live = live; }
	/** The keys of the objects the stack's file holds, with the changes in ops: what the tools may change */
	private final Set<String> inFile = new HashSet<>();

	// ------------------------------------------------------------------------------------------------ the changes

	record NewCard(int id, int bgId, int afterId, String name, boolean newBackground, String backgroundName) implements Op {
		public String what() { return "new card card:" + id + (newBackground ? " on a new background bg:" + bgId : ""); }
		public void apply(OStack st) throws HzMcp.ToolError {
			int at = st.cardIdList.indexOf(afterId);
			if (at < 0) throw new HzMcp.ToolError("card:" + afterId + " (the card the new card goes after) is not in the stack");
			if (cardOrBackgroundIdTaken(st, id) || newBackground && cardOrBackgroundIdTaken(st, bgId)) throw new HzMcp.ToolError("the id " + id + " is taken");
			OCard after = st.GetCardbyId(afterId);
			OBackground bg;
			if (newBackground) {
				bg = new OBackground(st);
				bg.id = bgId;
				bg.bitmapName = "";
				if (backgroundName != null) bg.name = backgroundName;
				bg.changed = true;
				st.AddNewBgAfter(bg, after.bgid);
			} else {
				bg = background(st, bgId);
				if (bg == null) throw new HzMcp.ToolError("bg:" + bgId + " is not in the stack");
			}
			OCard cd = new OCard(st);
			cd.id = id;
			cd.bgid = bg.id;
			cd.bg = bg;
			cd.parent = bg;
			cd.bitmapName = "";
			if (name != null) cd.name = name;
			cd.changed = true;
			st.AddNewCard(at + 1, id);
			st.changed = true;
		}
	}

	record DeleteCard(int id) implements Op {
		public String what() { return "delete card:" + id; }
		/** Why the card cannot be deleted (not there, the only card, cantDelete), as a ToolError */
		void check(OStack st) throws HzMcp.ToolError {
			if (!st.cardIdList.contains(id)) throw new HzMcp.ToolError("card:" + id + " is not in the stack");
			if (st.cardIdList.size() <= 1) throw new HzMcp.ToolError("card:" + id + " is the stack's only card");
			OCard cd = st.GetCardbyId(id);
			OBackground bg = background(st, cd.bgid);
			if (st.cantDelete || cd.cantDelete || cardsOn(st, cd.bgid) == 1 && bg != null && bg.cantDelete)
				throw new HzMcp.ToolError("card:" + id + " cannot be deleted (the cantDelete of its " + (st.cantDelete ? "stack" : cd.cantDelete ? "card" : "background") + ")");
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			check(st);
			int at = st.cardIdList.indexOf(id);
			OCard cd = st.GetCardbyId(id);
			boolean lastOfBackground = cardsOn(st, cd.bgid) == 1;
			st.cardIdList.remove(at);
			if (at == 0) st.firstCard = st.cardIdList.get(0);
			st.cdCacheList.removeIf(c -> c.id == id);
			if (lastOfBackground) {
				st.bgCacheList.removeIf(b -> b.id == cd.bgid);
				if (!st.bgCacheList.isEmpty()) st.firstBg = st.bgCacheList.get(0).id;
			}
			st.changed = true;
		}
	}

	record NewPart(String ownerKey, boolean button, int id, String name, int left, int top, int right, int bottom) implements Op {
		public String what() { return "new " + (button ? "button " : "field ") + ownerKey + (button ? ":button:" : ":field:") + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (!(HzMcp.byKey(st, ownerKey) instanceof OCardBase owner)) throw new HzMcp.ToolError(ownerKey + " is not in the stack");
			if (partIdTaken(owner, id)) throw new HzMcp.ToolError("the part id " + id + " is taken on " + ownerKey);
			// (as create button / create field make them: TTalk)
			if (button) {
				OButton b = new OButton(owner, id);
				owner.partsList.add(b);
				owner.btnList.add(b);
				b.setRect(left, top, right, bottom);
				b.style = 0;
				b.setName(name);
			} else {
				OField f = new OField(owner, id);
				owner.partsList.add(f);
				owner.fldList.add(f);
				f.setRect(left, top, right, bottom);
				f.style = 3;
				f.enabled = false; // (lockText false)
				if (!name.isEmpty()) f.setName(name);
			}
			owner.nextPartId = Math.max(owner.nextPartId, id + 1); // (its id is not given again after it is deleted)
			owner.changed = true;
			st.changed = true;
		}
	}

	/** The kinds new_part makes besides buttons and fields (as create … makes them: TTalk), and tileset2D (the stack's) */
	static final List<String> OTHER_KINDS = List.of("shape", "panel", "sprite", "tileLayer2D", "pictureLayer2D", "emitter2D", "tileset2D");

	/**
	 * A shape, panel, sprite, tile layer, picture layer, 2D emitter or tileset made by new_part, as create … makes it (no
	 * message sent), done again with the ids it gave the first time (GivenIds); args: rect (shapes), type (a shape's kind:
	 * rectangle, oval, line …), picture (a picture layer's, a tileset's), preset (an emitter's), tileset and size (a tile
	 * layer's), tileSize (a tileset's)
	 */
	record New2D(String ownerKey, String kind, String name, Map<String, Object> args, List<Integer> ids) implements Op {
		public String what() { return "new " + kind + " " + ownerKey + (ids.isEmpty() ? "" : " id " + ids.get(0)); }
		public void apply(OStack st) throws HzMcp.ToolError {
			GivenIds.replay(List.of(), ids);
			try { make(st, ownerKey, kind, name, args); }
			finally { GivenIds.stop(); }
		}
		/** What it made: the object (a tileset: an OTileset) */
		static Object make(OStack st, String ownerKey, String kind, String name, Map<String, Object> args) throws HzMcp.ToolError {
			try {
				if (kind.equals("tileset2D")) {
					int[] size = numbers(args.get("tileSize"), 2, new int[] {32, 32}, "tileSize");
					return TileLayers.createTileset(st, name, HzMcp.str(args, "picture"), size[0], size[1]);
				}
				if (!(HzMcp.byKey(st, ownerKey) instanceof OCardBase owner)) throw new HzMcp.ToolError(ownerKey + " is not in the stack");
				owner.changed = true;
				st.changed = true;
				switch (kind) {
					case "shape": {
						int id = owner.newPartId();
						boolean taken = true;
						while (taken) { taken = false; for (OShape other : owner.shapeList) if (other.id == id) { taken = true; id++; break; } }
						OShape sh = OShape.create(owner, id, shapeKind(HzMcp.str(args, "type")));
						if (!name.isEmpty()) sh.name = name;
						if (args.get("rect") instanceof List<?>) {
							int[] r = numbers(args.get("rect"), 4, null, "rect");
							if (r[2] < r[0] || r[3] < r[1]) throw new HzMcp.ToolError("rect: right is not less than left, nor bottom less than top");
							sh.left = r[0]; sh.top = r[1]; sh.width = Math.max(1, r[2] - r[0]); sh.height = Math.max(1, r[3] - r[1]);
						}
						owner.addShapeOnTop(sh);
						UiHost.get().partAdded(sh);
						return sh;
					}
					case "panel": return owner.newPanel(name.isEmpty() ? HZ.intl().getDialogText("New Panel") : name);
					case "sprite": return SpriteLayer.create(owner, name);
					case "pictureLayer2D": return PictureLayers.create(owner, name, HzMcp.str(args, "picture"));
					case "emitter2D": return Emitters.create(owner, name, HzMcp.str(args, "preset"));
					case "tileLayer2D": {
						String tsRef = HzMcp.str(args, "tileset");
						OTileset ts = tsRef == null || tsRef.isBlank() ? null : TileLayers.tileset(st, tsRef);
						if (tsRef != null && !tsRef.isBlank() && ts == null) throw new HzMcp.ToolError("No tileset2D " + tsRef + " (new_part kind tileset2D makes one)");
						int[] size = numbers(args.get("size"), 2, new int[] {0, 0}, "size");
						return TileLayers.create(owner, name, ts, size[0], size[1]);
					}
					default: throw new HzMcp.ToolError("Not a kind new_part makes: " + kind);
				}
			} catch (xTalkException e) {
				throw new HzMcp.ToolError(e.getMessage());
			}
		}
	}

	/**
	 * A file put into the stack by import_media: an icon (ICON, a PNG of the picture), a sound (SND, the file as it is) under
	 * the id it was given the first time, or the picture of a card or background (BMAP_<id>.png, drawn from its top left).
	 * source is the server's own copy of the file, taken when the tool ran.
	 */
	/** import_media's kinds; model3D goes through the package import (ImportPackage) */
	static final List<String> MEDIA_KINDS = List.of("icon", "sound", "picture", "cursor", "font", "animation", "movie", "model3D");

	/**
	 * import_media: a file put into the stack as a resource (an icon, sound, cursor, font, GIF animation or movie), or as a
	 * card's or background's picture. extra holds what more it was given: a cursor's hotspot; for an animation or a movie
	 * the button it was put on (button: its key) with fit, start, repeat and controller, and the movie's poster icon's id.
	 */
	record ImportMedia(String as, String ownerKey, String name, int id, File source, Map<String, Object> extra) implements Op {
		public String what() {
			return "import " + as + (as.equals("picture") ? " " + ownerKey : " id " + id + " \"" + name + "\"")
				+ (extra.get("button") != null ? " on " + extra.get("button") : "");
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			Map<String, Object> again = new java.util.LinkedHashMap<>(extra);
			int got = put(st, as, ownerKey, name, id, source, again);
			if (!as.equals("picture") && got != id) throw new HzMcp.ToolError("the " + type(as) + " id " + id + " is taken in the stack");
			if (!java.util.Objects.equals(again.get("posterId"), extra.get("posterId")))
				throw new HzMcp.ToolError("the movie's poster icon id " + extra.get("posterId") + " is taken in the stack");
		}
		static String type(String as) {
			switch (as) {
				case "icon": return "ICON";
				case "sound": return "SND";
				case "cursor": return "crsr";
				case "font": return "sfnt";
				case "animation": return "ANIM";
				case "movie": return "VIDE";
				default: return "picture";
			}
		}
		/** Puts the file in; the resource's id (preferredId when free; a picture: 0). A movie put on a button gets a poster
		 *  icon: its id is put in extra (posterId) */
		static int put(OStack st, String as, String ownerKey, String name, int preferredId, File source, Map<String, Object> extra) throws HzMcp.ToolError {
			try {
				switch (as) {
					case "icon": return MediaImport.addIcon(st.rsrc, name, MediaFiles.readPicture(source), preferredId);
					case "sound": return MediaImport.addFile(st.rsrc, source, "SND", name, preferredId);
					case "cursor": {
						int[] hot = hotspot(extra.get("hotspot"));
						return MediaImport.addCursor(st.rsrc, name, MediaFiles.readPicture(source), hot[0], hot[1], preferredId);
					}
					case "font": {
						byte[] sfnt = FontFiles.sfnt(java.nio.file.Files.readAllBytes(source.toPath()));
						boolean otf = FontFiles.be32(sfnt, 0) == 0x4F54544F;
						File tmp = File.createTempFile("hzfont", otf ? ".otf" : ".ttf");
						try {
							java.nio.file.Files.write(tmp.toPath(), sfnt);
							int id = MediaImport.addFile(st.rsrc, tmp, "sfnt", name, preferredId);
							UiHost.get().stackStrikeFontForget(st.rsrc);
							return id;
						} finally { tmp.delete(); }
					}
					case "animation": {
						int id = MediaImport.addAnimation(st.rsrc, name, GifImport.convert(source), preferredId);
						if (extra.get("button") != null)
							putOn(st, (String) extra.get("button"), new ButtonMedia(id, "", (String) extra.get("fit"), (String) extra.get("start"), ((Number) extra.get("repeat")).intValue()));
						return id;
					}
					case "movie": {
						int id = MediaImport.addFile(st.rsrc, source, "VIDE", name, preferredId);
						if (extra.get("button") != null) {
							ButtonVideoTools.Info info = ButtonVideoTools.probe(source);
							java.awt.image.BufferedImage poster = ButtonVideoTools.poster(source, info, 0);
							int posterId = extra.get("posterId") instanceof Number n ? n.intValue() : 16000;
							posterId = poster == null ? 0 : MediaImport.addIcon(st.rsrc, name + " poster", poster, posterId);
							extra.put("posterId", posterId);
							putOn(st, (String) extra.get("button"), new ButtonMedia(id, "", (String) extra.get("fit"), (String) extra.get("start"),
								((Number) extra.get("repeat")).intValue(), "video", info.width(), info.height(), info.durationMs(), info.audio(), 100, false,
								0, 0, posterId, ChromaKey.NONE, Boolean.TRUE.equals(extra.get("controller"))));
						}
						return id;
					}
					case "picture": {
						if (!(HzMcp.byKey(st, ownerKey) instanceof OCardBase owner)) throw new HzMcp.ToolError(ownerKey + " is not in the stack");
						java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
						if (!javax.imageio.ImageIO.write(MediaFiles.readPicture(source), "png", png)) throw new IOException("PNG encoder unavailable");
						String file = "BMAP_" + owner.id + ".png"; // (as the paint tools name it)
						byte[] bytes = png.toByteArray();
						File target = st.rsrc.fileToWrite(file);
						java.nio.file.Files.write(target.toPath(), bytes);
						HeadlessStacks.writeFile(st, file, bytes); // (a packed stack's own one is read before the folder's)
						HzImages.forget(st, file);
						owner.bitmapName = file;
						owner.pict = null;
						owner.changed = true;
						st.changed = true;
						return 0;
					}
					default: throw new HzMcp.ToolError("as is " + String.join(", ", MEDIA_KINDS));
				}
			} catch (IOException e) {
				throw new HzMcp.ToolError("Could not import " + source.getName() + ": " + e.getMessage());
			}
		}
		/** The button's media (GIF / MP4…, as the Button Media dialog puts it) */
		private static void putOn(OStack st, String buttonKey, ButtonMedia media) throws HzMcp.ToolError {
			if (!(HzMcp.byKey(st, buttonKey) instanceof OButton b)) throw new HzMcp.ToolError(buttonKey + " is not in the stack");
			b.media = media;
			if (b.parent instanceof OCardBase cb) cb.changed = true;
			st.changed = true;
			UiHost.get().animationChanged(st);
		}
		static int[] hotspot(Object v) {
			if (v instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number x && l.get(1) instanceof Number y)
				return new int[] {x.intValue(), y.intValue()};
			return new int[] {0, 0};
		}
	}

	/**
	 * import_package (and import_media's model3D): a package of assets - a .unitypackage, a Godot or Unity project, an asset
	 * pack ZIP or folder - taken in as hz import and the desktop's asset import do (EngineAssetImport): models into the card's
	 * (or background's) 3D space, pictures and sounds as resources, tile maps as tile layers, Godot and Unity scenes as 3D
	 * nodes, each asset in the stack's ledger with its licence. only: the package's paths to take (empty: all). The node and
	 * part ids it gave are given again, so that save_stack takes it in the same way; taken is what it took, to check that.
	 */
	record ImportPackage(File pkg, String cardKey, boolean background, boolean baked, String license, String origin, List<String> only,
			List<Integer> nodeIds, List<Integer> partIds, List<String> taken) implements Op {
		public String what() { return "import " + pkg.getName() + " into " + cardKey + (background ? "'s background" : ""); }
		public void apply(OStack st) throws HzMcp.ToolError {
			GivenIds.replay(nodeIds, partIds);
			EngineAssetImport.Report r;
			try { r = take(st, pkg, cardKey, background, baked, license, origin, only); }
			finally { GivenIds.stop(); }
			if (!r.taken.equals(taken)) throw new HzMcp.ToolError("it came in differently: " + String.join("; ", r.taken));
		}
		static EngineAssetImport.Report take(OStack st, File pkg, String cardKey, boolean background, boolean baked, String license,
				String origin, List<String> only) throws HzMcp.ToolError {
			if (!(HzMcp.byKey(st, cardKey) instanceof OCard card)) throw new HzMcp.ToolError(cardKey + " is not in the stack");
			if (!pkg.exists()) throw new HzMcp.ToolError("The package is not there any more: " + pkg.getPath());
			try (EnginePackage p = EnginePackage.open(pkg)) {
				List<EngineAssetImport.Choice> choices = new ArrayList<>();
				for (EngineAssetImport.Choice c : EngineAssetImport.all(p)) {
					if (only != null && !only.isEmpty() && !only.contains(c.entry.path)) continue;
					if (license != null && !license.isBlank() && !c.entry.license.known()) c.license = license.trim();
					c.origin = origin == null ? "" : origin;
					choices.add(c);
				}
				return EngineAssetImport.run(p, choices, card, background, baked);
			} catch (IOException e) {
				throw new HzMcp.ToolError("Could not read the package " + pkg.getName() + ": " + e.getMessage());
			}
		}
	}

	/** The shapes' kinds (OShape's shapeKind property); oval is taken as ellipse */
	static final List<String> SHAPE_KINDS = List.of("rectangle", "ellipse", "line", "regularPolygon", "polygon", "freehand", "bezier", "motionPath", "text");
	static String shapeKind(String type) throws HzMcp.ToolError {
		if (type == null || type.isBlank()) return "rectangle";
		String t = type.trim();
		if (t.equalsIgnoreCase("oval")) return "ellipse";
		for (String k : SHAPE_KINDS) if (k.equalsIgnoreCase(t)) return k;
		throw new HzMcp.ToolError("A shape's type is " + String.join(", ", SHAPE_KINDS));
	}

	/** n whole numbers from a list ([32, 32]); dflt when none is given */
	static int[] numbers(Object v, int n, int[] dflt, String what) throws HzMcp.ToolError {
		if (v == null && dflt != null) return dflt;
		if (v instanceof List<?> l && l.size() == n) {
			int[] out = new int[n];
			for (int i = 0; i < n; i++) {
				if (!(l.get(i) instanceof Number x)) throw new HzMcp.ToolError(what + ": " + n + " numbers");
				out[i] = (int) Math.round(x.doubleValue());
			}
			return out;
		}
		throw new HzMcp.ToolError(what + ": " + n + " numbers");
	}

	record DeletePart(String key) implements Op {
		public String what() { return "delete " + key; }
		public void apply(OStack st) throws HzMcp.ToolError {
			OObject part = HzMcp.byKey(st, key);
			if (part != null && !(part instanceof OButton || part instanceof OField) && part.parent instanceof OCardBase owner) {
				// (as delete … does: TTalk.deletePart, deletePanel, SpriteLayer.delete …)
				if (part instanceof OShape sh) { owner.shapeList.remove(sh); UiHost.get().temporaryShapeView(sh, false); }
				else if (part instanceof OPanel pn) owner.deletePanel(pn);
				else if (part instanceof OSprite sp) SpriteLayer.delete(sp);
				else if (part instanceof OTileLayer tl) TileLayers.delete(tl);
				else if (part instanceof OPictureLayer pl) PictureLayers.delete(pl);
				else if (part instanceof OEmitter em) Emitters.delete(em);
				else throw new HzMcp.ToolError(key + " is not something delete_part deletes");
				owner.changed = true;
				st.changed = true;
				return;
			}
			if (!(part instanceof OButton || part instanceof OField) || !(part.parent instanceof OCardBase owner)) throw new HzMcp.ToolError(key + " is not in the stack");
			// a background part's text and highlight on each card go too (HeadlessMenus.deletePart)
			if (owner instanceof OBackground) {
				for (OCard cd : st.cdCacheList) {
					if (cd.bgid != owner.id) continue;
					boolean removed = part instanceof OButton ? cd.bgbtnList.removeIf(d -> d.id == part.id) : cd.bgfldList.removeIf(d -> d.id == part.id);
					if (removed) cd.changed = true;
				}
			}
			owner.partsList.remove(part);
			if (part instanceof OButton) owner.btnList.remove(part); else owner.fldList.remove(part);
			owner.changed = true;
			st.changed = true;
		}
	}

	/** set the property of an object; cardId: a background part's text or highlight on that card (0: the part itself) */
	record SetProperty(String key, int cardId, String property, String value) implements Op {
		public String what() { return "set the " + property + " of " + key + (cardId != 0 ? " on card:" + cardId : ""); }
		public void apply(OStack st) throws HzMcp.ToolError {
			OObject o = HzMcp.byKey(st, key);
			if (o == null) throw new HzMcp.ToolError(key + " is not in the stack");
			OCard cd = null;
			if (cardId != 0) {
				cd = st.cardIdList.contains(cardId) ? st.GetCardbyId(cardId) : null;
				if (cd == null) throw new HzMcp.ToolError("card:" + cardId + " is not in the stack");
				if (o instanceof OField f) o = f.forCard(cd);
				else if (o instanceof OButton b) o = b.forCard(cd);
			}
			boolean was = TTalk.setPropHandlersOff;
			TTalk.setPropHandlersOff = true;
			try { TUtil.SetProperty(o, property, value); }
			catch (xTalkException e) { throw new HzMcp.ToolError(property + ": " + e.getMessage()); }
			finally { TTalk.setPropHandlersOff = was; }
			OObject real = o instanceof OField f && f.viewOf != null ? f.viewOf : o instanceof OButton b && b.viewOf != null ? b.viewOf : o;
			if (real instanceof OCardBase cb) cb.changed = true;
			else if (real.parent instanceof OCardBase cb) cb.changed = true;
			if (cd != null) cd.changed = true;
			st.changed = true;
		}
	}

	/**
	 * A 3D tool's change (make_model3d, make_emitter3d, build_scene3d, set_node3d), its args with every place named by key
	 * (target: the card's or background's key; on, inside, node: node keys), done again with the node ids (and a preset's
	 * board button ids) it gave the first time (GivenIds)
	 */
	record Tool3D(String tool, Map<String, Object> args, List<Integer> nodeIds, List<Integer> partIds) implements Op {
		public String what() {
			String on = HzMcp.str(args, "node") != null ? HzMcp.str(args, "node") : HzMcp.str(args, "target");
			String preset = HzMcp.str(args, "preset");
			return tool + (preset != null && !preset.isBlank() ? " " + preset.trim() : "") + " " + on
				+ (nodeIds.isEmpty() ? "" : " (node3D " + nodeIds.get(0) + (nodeIds.size() > 1 ? " … " + nodeIds.get(nodeIds.size() - 1) : "") + ")");
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			GivenIds.replay(nodeIds, partIds);
			try { run(st, tool, args); }
			finally { GivenIds.stop(); }
		}
		static Object run(OStack st, String tool, Map<String, Object> args) throws HzMcp.ToolError {
			switch (tool) {
				case "make_model3d": return HzMcp3D.make(st, args);
				case "make_emitter3d": return HzMcp3D.makeEmitter(st, args);
				case "build_scene3d": return HzMcp3D.build(st, args);
				case "set_node3d": return HzMcp3D.set(st, args);
				default: throw new HzMcp.ToolError("not a 3D change: " + tool);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ the file's objects

	/** The objects the working copy holds now are what the file holds (just opened, the changes done again, or all saved) */
	void know(OStack st) {
		inFile.clear();
		for (OObject o : HzMcp.allObjects(st)) { String k = HzMcp.key(o); if (k != null) inFile.add(k); }
	}

	/** Refuses an object the stack's file does not hold (a script made it while the stack ran) */
	/** Whether the stack's file has the object of key k (made by these tools or read from the file; attached: all of them) */
	boolean isInFile(String k) { return k != null && (k.equals("stack") || live || inFile.contains(k)); }
	boolean isInFile(OObject o) { return isInFile(o == null ? null : HzMcp.key(o)); }

	void needInFile(OObject o) throws HzMcp.ToolError {
		String k = o == null ? null : HzMcp.key(o);
		if (k != null && (k.equals("stack") || live || inFile.contains(k))) return;
		if (live) throw new HzMcp.ToolError(CliSession.describe(o) + " was spawned by the running stack and goes when the card is left: it is not changed here");
		throw new HzMcp.ToolError((k == null ? CliSession.describe(o) : k) + " was made while the stack ran (by a script), not by these tools: "
			+ "the stack's file does not have it, so a change to it could not be saved. reset_stack opens the stack again as its file "
			+ "has it (with the changes the tools made).");
	}

	/** Each change done again on st (a fresh copy, the stack's file); those that could not be done (left out), with why */
	List<String> replay(OStack st, boolean dropFailed) throws HzMcp.ToolError {
		List<String> failed = new ArrayList<>();
		for (Op op : new ArrayList<>(ops)) {
			try { op.apply(st); }
			catch (HzMcp.ToolError e) {
				if (!dropFailed) throw new HzMcp.ToolError("Could not do again \"" + op.what() + "\" on the stack's file: " + e.getMessage());
				failed.add(op.what() + ": " + e.getMessage());
				ops.removeIf(x -> x == op); // (this one: an equal one may have been done)
			}
		}
		// (a deleted current card: the first card is shown)
		if (st.curCard != null && !st.cardIdList.contains(st.curCard.id) && !st.cardIdList.isEmpty()) st.curCard = st.GetCardbyId(st.cardIdList.get(0));
		return failed;
	}

	// ------------------------------------------------------------------------------------------------ the tools

	/** new_card: a card after a card, on its background, another one or a new one */
	Map<String, Object> newCard(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String afterRef = HzMcp.str(a, "after");
		OCard after;
		if (afterRef != null && !afterRef.isBlank()) { after = mcp.cardOf(afterRef); needInFile(after); }
		else after = lastFileCardUpTo(st, st.curCard);
		String bgRef = HzMcp.str(a, "background");
		boolean newBackground = bgRef != null && bgRef.trim().equalsIgnoreCase("new");
		int bgId;
		if (newBackground) bgId = 0;
		else if (bgRef == null || bgRef.isBlank()) bgId = after.bgid;
		else {
			OObject b = mcp.objectOf(bgRef.trim().matches("(?i)\\d+") ? "bg:" + bgRef.trim() : bgRef);
			if (!(b instanceof OBackground)) throw new HzMcp.ToolError(bgRef + " is not a background (get_stack lists them; \"new\" makes one)");
			needInFile(b);
			bgId = b.id;
		}
		int id = freeCardId(st);
		if (newBackground) { bgId = freeCardId(st); while (bgId == id) bgId = freeCardId(st); }
		String name = HzMcp.str(a, "name"), bgName = HzMcp.str(a, "background_name");
		NewCard op = new NewCard(id, bgId, after.id, name, newBackground, newBackground ? bgName : null);
		did(st, op);
		OCard cd = st.GetCardbyId(id);
		Map<String, Object> m = mcp.cardHead(cd);
		OBackground bg = cd.getBg();
		Map<String, Object> b = LspJson.obj("key", "bg:" + bg.id, "id", bg.id, "name", bg.name == null ? "" : bg.name);
		if (newBackground) b.put("new", true);
		m.put("background", b);
		m.put("after", "card:" + after.id);
		return m;
	}

	/** delete_card: the card (and its background when it was the last card on it); "deleted" and "backgroundDeleted" are keys */
	Map<String, Object> deleteCard(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OCard cd = mcp.cardOf(HzMcp.need(a, "card"));
		needInFile(cd);
		int bgId = cd.bgid;
		boolean lastOfBackground = cardsOn(st, bgId) == 1;
		DeleteCard op = new DeleteCard(cd.id);
		op.check(st);
		// the card shown goes: the next one is shown, without messages (no closeCard, openCard …)
		if (st.curCard == cd) {
			int at = st.cardIdList.indexOf(cd.id);
			int next = st.cardIdList.get(at + 1 < st.cardIdList.size() ? at + 1 : 0);
			boolean locked = TTalk.lockMessages;
			TTalk.lockMessages = true;
			try { TTalk.runExternalStatement("go cd id " + next, cd); }
			catch (xTalkException e) { throw new HzMcp.ToolError("Could not leave the card: " + e.getMessage()); }
			finally { TTalk.lockMessages = locked; }
		}
		did(st, op);
		Map<String, Object> m = LspJson.obj("deleted", "card:" + cd.id);
		if (lastOfBackground) m.put("backgroundDeleted", "bg:" + bgId);
		m.put("currentCard", mcp.cardHead(st.curCard));
		return m;
	}

	/** new_part: a button or a field on a card or a background; the part's key (its script and properties are set after) */
	String newPart(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String kind = HzMcp.need(a, "kind").trim().toLowerCase(java.util.Locale.ROOT);
		boolean button = kind.equals("button") || kind.equals("btn");
		for (String k : OTHER_KINDS) if (k.equalsIgnoreCase(kind)) return newOther(mcp, st, a, k);
		if (!button && !kind.equals("field") && !kind.equals("fld"))
			throw new HzMcp.ToolError("kind is button, field, " + String.join(", ", OTHER_KINDS));
		String on = HzMcp.str(a, "on");
		OCardBase owner;
		if (on == null || on.isBlank()) owner = st.curCard;
		else {
			OObject o = mcp.objectOf(on);
			if (!(o instanceof OCardBase)) throw new HzMcp.ToolError(on + " is not a card or a background");
			owner = (OCardBase) o;
		}
		needInFile(owner);
		checkCard(mcp, a, owner, true);
		String ownerKey = HzMcp.key(owner);
		int[] r = rect(a.get("rect"), st, button ? 128 : 128, button ? 32 : 128);
		String name = HzMcp.str(a, "name");
		if (name == null) name = button ? HZ.intl().getDialogText("New Button") : "";
		int id = freePartId(owner, ownerKey);
		did(st, new NewPart(ownerKey, button, id, name, r[0], r[1], r[2], r[3]));
		OObject part = HzMcp.byKey(st, ownerKey + (button ? ":button:" : ":field:") + id);
		UiHost.get().partAdded(part); // (its view, where the host has one)
		return HzMcp.key(part);
	}

	/** new_part's card (a background part's properties are set on it), refused before the part is made when it cannot be used */
	private void checkCard(HzMcp mcp, Map<String, Object> a, OCardBase owner, boolean perCard) throws HzMcp.ToolError {
		String ref = HzMcp.str(a, "card");
		if (ref == null || ref.isBlank()) return;
		OCard cd = mcp.cardOf(ref);
		boolean props = a.get("properties") instanceof Map<?, ?> p && !p.isEmpty();
		if (!perCard || !(owner instanceof OBackground)) {
			if (props || cd != owner) throw new HzMcp.ToolError("card is for a background button or field (its highlight or text on that card): "
				+ "on names the card or background a part is made on");
			return;
		}
		needInFile(cd);
		if (cd.bgid != owner.id) throw new HzMcp.ToolError("card:" + cd.id + " is not on the background " + HzMcp.key(owner));
	}

	/** new_part of a shape, panel, sprite, tile layer, picture layer, 2D emitter (on the card or background) or tileset (the
	 *  stack's): made as create … makes it, the ids it gives noted for doing it again. Its key ("tileset2D:<id>" for a tileset) */
	private String newOther(HzMcp mcp, OStack st, Map<String, Object> a, String kind) throws HzMcp.ToolError {
		String ownerKey = "stack";
		if (!kind.equals("tileset2D")) {
			String on = HzMcp.str(a, "on");
			OCardBase owner;
			if (on == null || on.isBlank()) owner = st.curCard;
			else {
				OObject o = mcp.objectOf(on);
				if (!(o instanceof OCardBase)) throw new HzMcp.ToolError(on + " is not a card or a background");
				owner = (OCardBase) o;
			}
			needInFile(owner);
			checkCard(mcp, a, owner, false);
			ownerKey = HzMcp.key(owner);
		}
		String name = HzMcp.str(a, "name");
		if (name == null) name = "";
		Map<String, Object> args = new java.util.LinkedHashMap<>();
		for (String k : List.of("rect", "type", "picture", "preset", "tileset", "size", "tileSize")) if (a.get(k) != null) args.put(k, a.get(k));
		if (kind.equals("shape")) args.put("type", shapeKind(HzMcp.str(a, "type")));
		GivenIds.record();
		Object made;
		List<List<Integer>> ids;
		try { made = New2D.make(st, ownerKey, kind, name, args); }
		finally { ids = GivenIds.stop(); }
		ops.add(new New2D(ownerKey, kind, name, args, ids.get(1)));
		if (made instanceof OTileset ts) return "tileset2D:" + ts.id;
		String k = HzMcp.key((OObject) made);
		if (k != null) inFile.add(k);
		return k;
	}

	/** What a file is by its first bytes: "picture", "sound", or null (neither for sure: its reader says) */
	private static String contents(File f) {
		byte[] h = new byte[12];
		int n;
		try (java.io.InputStream in = new java.io.FileInputStream(f)) { n = in.readNBytes(h, 0, h.length); }
		catch (IOException e) { return null; }
		if (n < 4) return null;
		String t = new String(h, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1);
		if (t.startsWith("\u0089PNG") || t.startsWith("GIF8") || t.startsWith("\u00ff\u00d8\u00ff") || t.startsWith("8BPS")) return "picture";
		if (t.startsWith("RIFF") && n == 12) return t.endsWith("WEBP") ? "picture" : t.endsWith("WAVE") ? "sound" : null;
		if (t.startsWith("FORM") && n == 12) return t.startsWith("AIF", 8) ? "sound" : null;
		return t.startsWith("ID3") || t.startsWith("OggS") || t.startsWith("fLaC") || t.startsWith("MThd") ? "sound" : null;
	}

	/** import_media: the file (the server's copy) put in as an icon, a sound or a card's or background's picture; what it became */
	Map<String, Object> importMedia(HzMcp mcp, OStack st, Map<String, Object> a, File copy, String originalName) throws HzMcp.ToolError {
		String as = mediaKind(HzMcp.need(a, "as"));
		if (as.equals("model3D")) return importModel(mcp, st, a, copy);
		String ownerKey = null, name = HzMcp.str(a, "name");
		Map<String, Object> extra = new java.util.LinkedHashMap<>();
		if (as.equals("picture")) {
			String on = HzMcp.str(a, "on");
			OObject o = on == null || on.isBlank() ? st.curCard : mcp.objectOf(on);
			if (!(o instanceof OCardBase owner)) throw new HzMcp.ToolError(on + " is not a card or a background");
			needInFile(owner);
			ownerKey = HzMcp.key(owner);
		} else if (as.equals("font")) {
			// (its name is its family, as the Font menu and textFont name it)
			try {
				byte[] sfnt = FontFiles.sfnt(java.nio.file.Files.readAllBytes(copy.toPath()));
				if (sfnt == null || sfnt.length < 12) throw new IOException("not a TrueType, OpenType or WOFF font");
				String family = FontFiles.family(sfnt);
				if (family == null || family.isBlank()) family = stem(originalName);
				if (copy.length() > FontFiles.MAX_BYTES) throw new IOException("the font file is too large");
				File tmp = File.createTempFile("hzfont", ".ttf");
				try {
					java.nio.file.Files.write(tmp.toPath(), sfnt);
					java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, tmp);
				} finally { tmp.delete(); }
				if (name == null || name.isBlank()) name = family;
			} catch (IOException | java.awt.FontFormatException | RuntimeException e) {
				throw new HzMcp.ToolError("Not a font HyperZebra can use (" + originalName + "): " + e.getMessage());
			}
		} else if (name == null || name.isBlank()) name = stem(originalName);
		String is = contents(copy);
		if (is != null && (as.equals("sound") ? is.equals("picture") : is.equals("sound") && List.of("icon", "cursor", "picture").contains(as)))
			throw new HzMcp.ToolError(originalName + " is a " + is + ", not " + (as.equals("icon") ? "an icon's picture" : as.equals("sound") ? "a sound" : "a picture"));
		if (as.equals("cursor")) {
			java.awt.image.BufferedImage img;
			try { img = MediaFiles.readPicture(copy); } catch (IOException e) { throw new HzMcp.ToolError("Could not read " + originalName + ": " + e.getMessage()); }
			if (img == null) throw new HzMcp.ToolError("Not a picture: " + originalName);
			if (img.getWidth() > 64 || img.getHeight() > 64) throw new HzMcp.ToolError("A cursor is at most 64 by 64 pixels (this one is " + img.getWidth() + " by " + img.getHeight() + "; classic ones are 16 by 16)");
			int[] hot = ImportMedia.hotspot(a.get("hotspot"));
			if (a.get("hotspot") != null && !(a.get("hotspot") instanceof List<?>)) throw new HzMcp.ToolError("hotspot is [x, y] in the cursor's picture");
			if (hot[0] < 0 || hot[1] < 0 || hot[0] >= img.getWidth() || hot[1] >= img.getHeight())
				throw new HzMcp.ToolError("hotspot " + hot[0] + "," + hot[1] + " is not in the cursor's picture (" + img.getWidth() + " by " + img.getHeight() + ")");
			extra.put("hotspot", List.of(hot[0], hot[1]));
		}
		if (as.equals("movie") && !isoMedia(copy))
			throw new HzMcp.ToolError("Not a movie HyperZebra plays (" + originalName + "): buttons play MP4 (H.264 / AAC), an ISO media file (MP4, M4V, MOV with an ftyp box)");
		if (as.equals("animation")) {
			byte[] head = new byte[4];
			try (java.io.InputStream in = new java.io.FileInputStream(copy)) { if (in.readNBytes(head, 0, 4) < 4 || head[0] != 'G' || head[1] != 'I' || head[2] != 'F' || head[3] != '8') throw new IOException("no"); }
			catch (IOException e) { throw new HzMcp.ToolError("Not a GIF animation: " + originalName); }
		}
		if (as.equals("animation") || as.equals("movie")) {
			String on = HzMcp.str(a, "on");
			if (on != null && !on.isBlank()) {
				OObject o = mcp.objectOf(on);
				if (!(o instanceof OButton b)) throw new HzMcp.ToolError(on + ": a GIF or a movie is put on a button (on: the button)");
				needInFile(b);
				extra.put("button", HzMcp.key(b));
				String fit = HzMcp.str(a, "fit");
				fit = fit == null || fit.isBlank() ? "contain" : fit.trim();
				if (!List.of("contain", "cover", "stretch", "native").contains(fit)) throw new HzMcp.ToolError("fit is contain, cover, stretch or native");
				String start = HzMcp.str(a, "start");
				start = start == null || start.isBlank() ? "auto" : start.trim();
				if (!List.of("auto", "script", "click").contains(start)) throw new HzMcp.ToolError("start is auto (when the card opens), click or script");
				extra.put("fit", fit);
				extra.put("start", start);
				// loop: 0 again and again; 1 once; not given: a GIF's own count (-1), a movie once
				Object loop = a.get("loop");
				extra.put("repeat", loop instanceof Boolean l ? (l ? 0 : 1) : as.equals("animation") ? -1 : 1);
				if (as.equals("movie")) extra.put("controller", HzMcp.bool(a, "controller", false));
			} else if (as.equals("movie")) extra.put("noButton", true);
		}
		if (name == null) name = "";
		int dflt = switch (as) { case "icon", "font" -> 1000; case "sound" -> 8000; case "cursor" -> 128; default -> 16000; };
		int preferred = a.get("id") instanceof Number n ? n.intValue() : dflt;
		if (preferred < 1 || preferred > 32767) throw new HzMcp.ToolError("id is 1 to 32767");
		extra.remove("noButton");
		int id = ImportMedia.put(st, as, ownerKey, name, preferred, copy, extra);
		ops.add(new ImportMedia(as, ownerKey, name, id, copy, extra));
		if (as.equals("picture")) {
			OCardBase owner = (OCardBase) HzMcp.byKey(st, ownerKey);
			return LspJson.obj("imported", "picture", "on", ownerKey, "file", owner.bitmapName,
				"note", "It is the " + (owner instanceof OBackground ? "background's" : "card's") + " picture now, drawn from its top left (screenshot shows it)");
		}
		String use;
		switch (as) {
			case "icon": use = "set the icon of <button> to " + id + " (or to \"" + name + "\"); a sprite's or picture layer's icon/picture too"; break;
			case "sound": use = "play \"" + name + "\""; break;
			case "cursor": use = "set cursor to " + id + " (or to \"" + name + "\")"; break;
			case "font": use = "set the textFont of <field or button> to \"" + name + "\" (the stack carries the font: it shows on computers without it)"; break;
			case "animation": use = extra.get("button") != null ? "the button " + extra.get("button") + " shows it (start " + extra.get("start") + ")"
				: "create sprite from animation " + id + "; or import_media again with on: a button to show it there"; break;
			default: use = extra.get("button") != null ? "the button " + extra.get("button") + " plays it (start " + extra.get("start") + ")"
				: "import_media again with on: a button to play it there";
		}
		Map<String, Object> m = LspJson.obj("imported", ImportMedia.type(as), "id", id, "name", name, "use", use);
		if (extra.get("posterId") instanceof Number pid && pid.intValue() > 0) m.put("posterIcon", pid);
		if (id != preferred) m.put("note", "id " + preferred + " was taken: it got " + id);
		return m;
	}

	/** import_media's as, any case ("model" and "3d" for model3D, "gif" for animation, "video" for movie) */
	/** An ISO media file (MP4, M4V, a MOV with an ftyp box) by its first box, as the button media dialog tells a movie */
	static boolean isoMedia(File f) {
		byte[] head = new byte[8];
		try (java.io.InputStream in = new java.io.FileInputStream(f)) {
			return in.readNBytes(head, 0, 8) == 8 && head[4] == 'f' && head[5] == 't' && head[6] == 'y' && head[7] == 'p';
		} catch (IOException e) { return false; }
	}

	static String mediaKind(String as) throws HzMcp.ToolError {
		String k = as.trim().toLowerCase(java.util.Locale.ROOT);
		switch (k) {
			case "model3d": case "model": case "3d": return "model3D";
			case "gif": return "animation";
			case "video": case "mp4": return "movie";
			default:
				if (MEDIA_KINDS.contains(k)) return k;
				throw new HzMcp.ToolError("as is " + String.join(", ", MEDIA_KINDS));
		}
	}

	private static String stem(String n) { int dot = n.lastIndexOf('.'); return dot > 0 ? n.substring(0, dot) : n; }

	/** The model files a package takes (EnginePackage) */
	static final List<String> MODEL_EXTENSIONS = List.of("glb", "gltf", "vrm", "obj", "fbx", "vox", "stl", "ply");

	/**
	 * import_media as model3D: one model file into the 3D space of a card or background, through the package import (its
	 * licence in the stack's ledger). The model is copied into a folder of its own first, with the files a .gltf or .obj names
	 * (its buffers, materials and textures), and that folder is the package.
	 */
	private Map<String, Object> importModel(HzMcp mcp, OStack st, Map<String, Object> a, File model) throws HzMcp.ToolError {
		String ext = model.getName().contains(".") ? model.getName().substring(model.getName().lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT) : "";
		if (!MODEL_EXTENSIONS.contains(ext)) throw new HzMcp.ToolError("A 3D model is a ." + String.join(", .", MODEL_EXTENSIONS) + " file (a .blend: export it from Blender as glTF)");
		File folder;
		try { folder = modelPackage(model); }
		catch (IOException e) { throw new HzMcp.ToolError("Could not read the model " + model.getName() + ": " + e.getMessage()); }
		Map<String, Object> b = new java.util.LinkedHashMap<>(a);
		b.put("files", List.of(model.getName()));
		return importPackage(mcp, st, b, folder);
	}

	/** A new folder with the model and the files it names beside it (a .gltf's buffers and images, an .obj's materials and
	 *  their textures), at most 256 MB */
	static File modelPackage(File model) throws IOException {
		File dir = TempFiles.createDirectory("mcp-model");
		File from = model.getAbsoluteFile().getParentFile();
		java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
		names.add(model.getName());
		String lower = model.getName().toLowerCase(java.util.Locale.ROOT);
		if (lower.endsWith(".gltf")) {
			Object json = LspJson.parse(java.nio.file.Files.readString(model.toPath(), java.nio.charset.StandardCharsets.UTF_8));
			if (json instanceof Map<?, ?> m) for (String key : List.of("buffers", "images"))
				if (m.get(key) instanceof List<?> l) for (Object o : l)
					if (o instanceof Map<?, ?> e && e.get("uri") instanceof String u && !u.startsWith("data:")) names.add(java.net.URLDecoder.decode(u, java.nio.charset.StandardCharsets.UTF_8));
		} else if (lower.endsWith(".obj")) {
			for (String line : java.nio.file.Files.readAllLines(model.toPath(), java.nio.charset.StandardCharsets.ISO_8859_1)) {
				if (!line.startsWith("mtllib ")) continue;
				String mtl = line.substring(7).trim();
				names.add(mtl);
				File mf = new File(from, mtl);
				if (mf.isFile()) for (String ml : java.nio.file.Files.readAllLines(mf.toPath(), java.nio.charset.StandardCharsets.ISO_8859_1)) {
					String t = ml.trim();
					if (t.startsWith("map_") || t.startsWith("bump ") || t.startsWith("disp ") || t.startsWith("norm ")) {
						String[] w = t.split("\\s+");
						if (w.length > 1) names.add(w[w.length - 1]);
					}
				}
			}
		}
		long total = 0;
		java.nio.file.Path base = from.toPath().toRealPath();
		for (String n : names) {
			File f = new File(from, n.replace('\\', '/'));
			if (!f.isFile()) continue;
			java.nio.file.Path real = f.toPath().toRealPath();
			if (!real.startsWith(base)) continue; // (only files in the model's folder and below)
			total += f.length();
			if (total > (256L << 20)) throw new IOException("the model and its files are over 256 MB");
			File to = new File(dir, base.relativize(real).toString());
			to.getParentFile().mkdirs();
			java.nio.file.Files.copy(real, to.toPath());
		}
		return dir;
	}

	/**
	 * import_package: the package (its own copy, or a folder) taken in as ImportPackage says, into the card on names (a card,
	 * or a background: its card shown, else its first card, and background true). A package whose files' licences are not
	 * known needs license (the author's choice, never a guess); files whose licence keeps them out are left, as in hz import.
	 */
	Map<String, Object> importPackage(HzMcp mcp, OStack st, Map<String, Object> a, File pkg) throws HzMcp.ToolError {
		String on = HzMcp.str(a, "on");
		OObject o = on == null || on.isBlank() ? st.curCard : mcp.objectOf(on);
		boolean background = HzMcp.bool(a, "background", false);
		OCard card;
		if (o instanceof OBackground bg) {
			background = true;
			card = st.curCard != null && st.curCard.bgid == bg.id ? st.curCard : null;
			if (card == null) for (int id : st.cardIdList) { OCard c = st.GetCardbyId(id); if (c != null && c.bgid == bg.id) { card = c; break; } }
			if (card == null) throw new HzMcp.ToolError(on + " has no card");
		} else if (o instanceof OCard c) card = c;
		else throw new HzMcp.ToolError(on + " is not a card or a background");
		needInFile(card);
		if (background && card.bg != null) needInFile(card.bg);
		String license = HzMcp.str(a, "license");
		if (license != null && !license.isBlank() && AssetLicenses.classOf(license).equals(AssetLicenses.UNKNOWN))
			throw new HzMcp.ToolError("Unknown licence \"" + license + "\": " + licenceNames());
		String origin = HzMcp.str(a, "origin");
		List<String> only = new ArrayList<>();
		for (Object f : LspJson.list(a, "files")) if (f != null && !String.valueOf(f).isBlank()) only.add(String.valueOf(f).replace('\\', '/'));
		boolean baked = HzMcp.bool(a, "baked", false);
		String cardKey = HzMcp.key(card);
		Set<String> before = keys(st);
		if (!live) GivenIds.record();
		EngineAssetImport.Report r;
		List<List<Integer>> ids = List.of(List.of(), List.of());
		try { r = ImportPackage.take(st, pkg, cardKey, background, baked, license, origin, only); }
		finally { if (!live) ids = GivenIds.stop(); }
		if (r.taken.isEmpty()) {
			List<String> left = r.left.size() > 20 ? new ArrayList<>(r.left.subList(0, 20)) : r.left;
			throw new HzMcp.ToolError("Nothing was taken in" + (left.isEmpty() ? (only.isEmpty() ? "" : ": no file of the package is named " + String.join(", ", only))
				: ":\n" + String.join("\n", left)) + (license == null ? "\n(Files whose licence is not known need license: the author's choice, as the user or the package's source says)" : ""));
		}
		Set<String> made = keys(st);
		made.removeAll(before);
		if (!live) {
			ops.add(new ImportPackage(pkg, cardKey, background, baked, license, origin, only, ids.get(0), ids.get(1), List.copyOf(r.taken)));
			inFile.addAll(made);
		}
		Map<String, Object> m = LspJson.obj("into", background && card.bg != null ? HzMcp.key(card.bg) : cardKey, "taken", new ArrayList<Object>(r.taken));
		if (!r.notes.isEmpty()) m.put("changed", new ArrayList<Object>(r.notes));
		if (!r.left.isEmpty()) m.put("left", new ArrayList<Object>(r.left));
		List<Object> nodes = new ArrayList<>();
		for (ONode3D n : r.nodes) { String k = HzMcp.key(n); if (k != null) nodes.add(k); }
		if (!nodes.isEmpty()) m.put("nodes3D", nodes);
		m.put("ledger", "Each asset is in the stack's asset ledger with its licence (File > Asset Credits shows them; a licence that needs credit is credited there)");
		return m;
	}

	/** The keys of everything the stack has now */
	private static Set<String> keys(OStack st) {
		Set<String> k = new HashSet<>();
		for (OObject o : HzMcp.allObjects(st)) { String key = HzMcp.key(o); if (key != null) k.add(key); }
		return k;
	}

	/** The licence names import_package takes */
	static String licenceNames() {
		List<String> n = new ArrayList<>();
		for (String[] c : AssetLicenses.CHOICES) if (!c[1].equals(AssetLicenses.UNKNOWN)) n.add(c[0]);
		return String.join(", ", n);
	}

	/** import_package with list: what the package holds, each file's type and licence, and why one cannot be taken in */
	static Map<String, Object> listPackage(File pkg) throws HzMcp.ToolError {
		try (EnginePackage p = EnginePackage.open(pkg)) {
			List<Object> files = new ArrayList<>();
			int n = 0;
			for (EnginePackage.Entry e : p.entries) {
				if (++n > 500) break;
				Map<String, Object> f = LspJson.obj("path", e.path, "type", e.type, "license", e.license.license, "class", e.license.klass, "bytes", e.size);
				if (!e.author.isEmpty()) f.put("author", e.author);
				if (!e.takenIn()) f.put("notTaken", International.t(e.notTaken));
				files.add(f);
			}
			Map<String, Object> m = LspJson.obj("package", pkg.getName(), "files", files, "count", p.entries.size());
			if (p.entries.size() > 500) m.put("note", "The first 500 files are listed");
			m.put("classes", "A free, B credit needed, C its terms spread to the stack, NC no commercial use, E not taken in, ? not known: give license");
			return m;
		} catch (IOException e) {
			throw new HzMcp.ToolError("Could not read the package " + pkg.getName() + ": " + e.getMessage());
		}
	}

	/** delete_part: a button or a field (a background one's text on every card too), a shape, panel, sprite, tile layer,
	 *  picture layer or 2D emitter; "deleted" is its key */
	Map<String, Object> deletePart(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OObject part = mcp.objectOf(HzMcp.need(a, "object"));
		if (!(part instanceof OButton || part instanceof OField || part instanceof OShape || part instanceof OPanel || part instanceof OSprite
				|| part instanceof OTileLayer || part instanceof OPictureLayer || part instanceof OEmitter))
			throw new HzMcp.ToolError(CliSession.describe(part) + ": delete_part deletes buttons, fields, shapes, panels, sprites, tile and picture layers and 2D emitters");
		needInFile(part);
		String k = HzMcp.key(part);
		did(st, new DeletePart(k));
		return LspJson.obj("deleted", k);
	}

	/** set_properties: each property set, as set does (no setProp handler); the ones that could not be set, with why */
	List<Object> setProperties(HzMcp mcp, OStack st, OObject o, Object props, String cardRef) throws HzMcp.ToolError {
		if (!(props instanceof Map<?, ?> pm) || pm.isEmpty()) throw new HzMcp.ToolError("properties: an object of property names and values ({\"name\": \"OK\", \"rect\": [10,10,90,30]})");
		needInFile(o);
		String key = HzMcp.key(o);
		int cardId = 0;
		boolean backgroundPart = (o instanceof OButton || o instanceof OField) && o.parent instanceof OBackground;
		if (cardRef != null && !cardRef.isBlank()) {
			OCard cd = mcp.cardOf(cardRef);
			needInFile(cd);
			if (!backgroundPart) throw new HzMcp.ToolError("card is for a background button or field (its highlight or text on that card)");
			if (cd.bgid != o.parent.id) throw new HzMcp.ToolError("card:" + cd.id + " is not on the background of " + key);
			cardId = cd.id;
		}
		List<Object> errors = new ArrayList<>();
		for (Map.Entry<?, ?> e : pm.entrySet()) {
			String p = String.valueOf(e.getKey()).trim();
			String lower = p.toLowerCase(java.util.Locale.ROOT);
			try {
				if (lower.equals("script")) throw new HzMcp.ToolError("set_script (or edit_script) changes a script");
				if (lower.equals("id")) throw new HzMcp.ToolError("an object's id is not changed");
				if (backgroundPart && cardId == 0 && perCard(o, lower))
					throw new HzMcp.ToolError("a background " + (o instanceof OField ? "field's text" : "button's highlight") + " is kept for each card: give card"
						+ (o instanceof OField ? " (or set sharedText to true first)" : " (or set sharedHilite to true first)"));
				did(st, new SetProperty(key, cardId, p, value(e.getValue())));
			} catch (HzMcp.ToolError x) {
				errors.add(x.getMessage().startsWith(p + ":") ? x.getMessage() : p + ": " + x.getMessage());
			}
		}
		return errors;
	}

	/**
	 * A 3D tool (make_model3d, make_emitter3d, build_scene3d, set_node3d) on the working copy, kept as a change: its places
	 * named by key first (the current card, a node's name: what they name on the stack's file may not be the same), the
	 * ids it gives noted. One on something a run made (a card, a node; a scene3D part's node) is done on the working copy
	 * as before but not kept, and its reply says so (kept: false): the stack's file has nowhere to do it again. Its reply.
	 */
	Object run3D(OStack st, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		if (live) return Tool3D.run(st, tool, a); // (nothing to do again on a file)
		Map<String, Object> args = new java.util.LinkedHashMap<>(a);
		String ownerKey, notKept = null;
		if (tool.equals("set_node3d")) {
			String ref = HzMcp.need(a, "node");
			ONode3D n = node(st, ref);
			String k = HzMcp.key(n);
			ownerKey = k == null ? null : HzMcp.key(HzMcp3D.ownerOf(n));
			if (k == null) notKept = ref + " is not a node of the card's 3D space (a scene3D part's node, or one a run spawned)";
			else { args.put("node", k); if (!fileHas(k)) notKept = k + " was made while the stack ran"; }
		} else {
			OCardBase owner = HzMcp3D.owner(st, HzMcp.str(a, "target"));
			ownerKey = HzMcp.key(owner);
			if (ownerKey != null) args.put("target", ownerKey);
			if (!fileHas(ownerKey)) notKept = (ownerKey == null ? CliSession.describe(owner) : ownerKey) + " was made while the stack ran";
			for (String ref : new String[] {"on", "inside"}) {
				String r = HzMcp.str(a, ref);
				if (r == null || r.isBlank()) continue;
				String k = HzMcp.key(node(st, r));
				if (k == null) { if (notKept == null) notKept = r + " is not a node of the card's 3D space"; }
				else { args.put(ref, k); if (notKept == null && !fileHas(k)) notKept = k + " was made while the stack ran"; }
			}
		}
		// (a set_node3d that only gave a script: nothing more to keep)
		boolean changes = !tool.equals("set_node3d") || a.get("props") instanceof Map<?, ?> pm && !pm.isEmpty();
		if (!changes) return Tool3D.run(st, tool, args);
		if (notKept != null) {
			Object out = Tool3D.run(st, tool, args);
			Map<String, Object> m = new java.util.LinkedHashMap<>();
			if (out instanceof Map<?, ?> om) for (Map.Entry<?, ?> e : om.entrySet()) m.put(String.valueOf(e.getKey()), e.getValue());
			else m.put("result", out);
			m.put("kept", false);
			m.put("notKept", notKept + ": the stack's file does not have it, so this change is made in the working copy only (save_stack "
				+ "mode \"all\" writes the whole working copy; reset_stack takes it away)");
			return m;
		}
		GivenIds.record();
		Object out;
		List<List<Integer>> ids;
		try { out = Tool3D.run(st, tool, args); }
		finally { ids = GivenIds.stop(); }
		ops.add(new Tool3D(tool, args, ids.get(0), ids.get(1)));
		for (int id : ids.get(0)) inFile.add(ownerKey + ":node3D:" + id);
		OObject owner = HzMcp.byKey(st, ownerKey);
		if (owner instanceof OCardBase cb) for (int id : ids.get(1)) for (OObject p : cb.partsList) if (p.id == id) { String k = HzMcp.key(p); if (k != null) inFile.add(k); }
		return out;
	}

	/** Whether the stack's file has the object with this key */
	private boolean fileHas(String key) { return key != null && (key.equals("stack") || inFile.contains(key)); }

	/** A node (by key, id or name) */
	private static ONode3D node(OStack st, String ref) throws HzMcp.ToolError {
		ONode3D n = HzMcp3D.find(st, ref);
		if (n == null) throw new HzMcp.ToolError("No such node: " + ref + " (get_scene3d lists them)");
		return n;
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** The change done on the working copy and kept; one that fails is not kept */
	void did(OStack st, Op op) throws HzMcp.ToolError {
		op.apply(st);
		ops.add(op);
		if (op instanceof NewCard c) { inFile.add("card:" + c.id()); if (c.newBackground()) inFile.add("bg:" + c.bgId()); }
		else if (op instanceof NewPart p) inFile.add(p.ownerKey() + (p.button() ? ":button:" : ":field:") + p.id());
		else if (op instanceof DeletePart p) inFile.remove(p.key());
		else if (op instanceof HzMcpEdits.CopyPart p) inFile.add(p.toKey() + ":" + p.kind() + ":" + p.id());
		else if (op instanceof HzMcpEdits.CopyCard c) {
			// the copy and everything on it
			for (OObject o : HzMcp.allObjects(st)) { String k = HzMcp.key(o); if (k != null && (k.equals("card:" + c.id()) || k.startsWith("card:" + c.id() + ":"))) inFile.add(k); }
		}
		else if (op instanceof HzMcpEdits.NewBehavior b) inFile.add("behavior:" + b.id());
		else if (op instanceof HzMcpEdits.DeleteBehavior b) inFile.remove("behavior:" + b.id());
		else if (op instanceof DeleteCard c) {
			// the card and its parts, and its background and that one's parts when it went too
			inFile.removeIf(k -> k.equals("card:" + c.id()) || k.startsWith("card:" + c.id() + ":"));
			inFile.removeIf(k -> k.startsWith("bg:") && background(st, Integer.parseInt(k.split(":")[1])) == null);
		}
	}

	/** A text field's text, a background button's highlight: kept per card (unless shared) */
	private static boolean perCard(OObject o, String p) {
		if (o instanceof OField f) return p.equals("text") && !Boolean.TRUE.equals(f.sharedText);
		if (o instanceof OButton b) return (p.equals("hilite") || p.equals("highlight") || p.equals("highlite") || p.equals("hilight")) && !Boolean.TRUE.equals(b.sharedHilite);
		return false;
	}

	/** A JSON value as set takes it: text, a number, true/false, a list (items with commas) */
	static String value(Object v) throws HzMcp.ToolError {
		if (v == null) return "";
		if (v instanceof String s) return HzMcp.normalize(s);
		if (v instanceof Boolean || v instanceof Long || v instanceof Integer) return v.toString();
		if (v instanceof Double d) return d == Math.rint(d) && Math.abs(d) < 1e15 ? Long.toString((long) (double) d) : d.toString();
		if (v instanceof List<?> l) {
			StringBuilder b = new StringBuilder();
			for (Object x : l) { if (b.length() > 0) b.append(','); b.append(value(x)); }
			return b.toString();
		}
		throw new HzMcp.ToolError("a value is text, a number, true or false, or a list");
	}

	/** rect: [left, top, right, bottom] or "l,t,r,b"; none: w x h in the middle of the card */
	static int[] rect(Object v, OStack st, int w, int h) throws HzMcp.ToolError {
		if (v == null || v instanceof String s && s.isBlank()) {
			int l = Math.max(0, st.width / 2 - w / 2), t = Math.max(0, st.height / 2 - h / 2);
			return new int[] {l, t, l + w, t + h};
		}
		String[] items = value(v).split(",");
		if (items.length != 4) throw new HzMcp.ToolError("rect is [left, top, right, bottom] in card coordinates");
		int[] r = new int[4];
		try { for (int i = 0; i < 4; i++) r[i] = (int) Math.round(Double.parseDouble(items[i].trim())); }
		catch (NumberFormatException e) { throw new HzMcp.ToolError("rect is [left, top, right, bottom] in card coordinates"); }
		if (r[2] <= r[0] || r[3] <= r[1]) throw new HzMcp.ToolError("rect: right is more than left and bottom more than top");
		return r;
	}

	/** The card a new card goes after by default: the one shown, else (a script made it) the last card before it that the file has */
	private OCard lastFileCardUpTo(OStack st, OCard shown) {
		if (live && shown != null) return shown;
		int at = shown == null ? st.cardIdList.size() - 1 : st.cardIdList.indexOf(shown.id);
		for (int i = at; i >= 0; i--) if (inFile.contains("card:" + st.cardIdList.get(i))) return st.GetCardbyId(st.cardIdList.get(i));
		for (int i = st.cardIdList.size() - 1; i >= 0; i--) if (inFile.contains("card:" + st.cardIdList.get(i))) return st.GetCardbyId(st.cardIdList.get(i));
		return shown;
	}

	/** An id for a new card or background: free in the working copy and in the file (a card a run deleted keeps its id there) */
	int freeCardId(OStack st) {
		for (;;) {
			int id = st.newCardOrBgId();
			if (!cardOrBackgroundIdTaken(st, id) && !inFile.contains("card:" + id) && !inFile.contains("bg:" + id)) return id;
		}
	}

	/** An id for a new part of owner: free in the working copy and in the file */
	int freePartId(OCardBase owner, String ownerKey) {
		int id = owner.newPartId();
		while (partIdTaken(owner, id) || inFile.contains(ownerKey + ":button:" + id) || inFile.contains(ownerKey + ":field:" + id) || inFile.contains(ownerKey + ":shape:" + id)) id++;
		return id;
	}

	static boolean cardOrBackgroundIdTaken(OStack st, int id) {
		if (st.cardIdList.contains(id)) return true;
		for (OBackground b : st.bgCacheList) if (b.id == id) return true;
		return false;
	}

	static boolean partIdTaken(OCardBase owner, int id) {
		if (owner.partsList != null) for (OObject p : owner.partsList) if (p.id == id) return true;
		if (owner.shapeList != null) for (OShape p : owner.shapeList) if (p.id == id) return true;
		return false;
	}

	private static OBackground background(OStack st, int id) {
		for (OBackground b : st.bgCacheList) if (b.id == id) return b;
		return null;
	}

	private static int cardsOn(OStack st, int bgId) {
		int n = 0;
		for (int id : st.cardIdList) { OCard cd = st.GetCardbyId(id); if (cd != null && cd.bgid == bgId) n++; }
		return n;
	}
}
