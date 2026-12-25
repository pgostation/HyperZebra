import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's media tools: list_media (the stack's own icons, sounds, cursors, fonts, GIFs, movies, PICTs and the pictures of
 * its cards and backgrounds, with what uses each), delete_media, rename_media (a new name or id; the parts that use it follow)
 * and export_media (the file as the stack keeps it). A deletion or a renaming is a change like the other authoring tools'
 * (save_stack mode "changes" does it again on the stack's file); a deleted resource's file goes as the Resource editor's does.
 */
final class HzMcpMedia {
	private HzMcpMedia() {}

	/** The kinds the tools name and the resource types each one covers */
	static final Map<String, List<String>> KINDS = new LinkedHashMap<>();
	static {
		KINDS.put("icon", List.of("ICON", "cicn"));
		KINDS.put("sound", List.of("SND", "snd", "snd "));
		KINDS.put("cursor", List.of("crsr", "CURS"));
		KINDS.put("font", List.of("sfnt", "font", "FONT", "NFNT"));
		KINDS.put("animation", List.of("ANIM"));
		KINDS.put("movie", List.of("VIDE"));
		KINDS.put("pict", List.of("PICT"));
	}

	/** The kind a resource type is listed as ("other" for the rest: STR#, snd lists of an imported stack …) */
	static String kindOf(String type) {
		for (Map.Entry<String, List<String>> e : KINDS.entrySet()) if (e.getValue().contains(type)) return e.getKey();
		return "other";
	}

	/** The stack's own resources (not those of the stacks it uses, Home's icons), in the resource map's order */
	static List<Rsrc.rsrcClass> own(OStack st) {
		return st.rsrc == null ? new ArrayList<>() : new ArrayList<>(st.rsrc.rsrcIdMap.values());
	}

	// ------------------------------------------------------------------------------------------------ what uses what

	/** One place a resource is used: the object's key and how (icon, media, poster, sprite, picture, font) */
	record Use(String key, String how) {}

	/** Where the parts use resources: "TYPE id" and "kind:name" (lower case) to the places (scripts are not read) */
	static Map<String, List<Use>> uses(OStack st) {
		Map<String, List<Use>> m = new LinkedHashMap<>();
		for (OObject o : HzMcp.allObjects(st)) {
			String k = HzMcp.key(o);
			if (k == null) continue;
			if (o instanceof OButton b) {
				if (b.icon != 0) { add(m, "ICON " + b.icon, k, "icon"); add(m, "cicn " + b.icon, k, "icon"); }
				if (b.media != null && b.media != ButtonMedia.NONE) {
					if (b.media.resource != 0) add(m, b.media.resourceType() + " " + b.media.resource, k, "media");
					if (b.media.poster != 0) { add(m, "ICON " + b.media.poster, k, "poster"); add(m, "cicn " + b.media.poster, k, "poster"); }
				}
				font(m, b.textFont, k);
			} else if (o instanceof OField f) {
				font(m, f.textFont, k);
			} else if (o instanceof OSprite sp) {
				named(m, "icon", sp.icon, k, "sprite");
				named(m, "animation", sp.animation, k, "sprite");
				for (String walk : new String[]{sp.walkAnimation, sp.idleAnimation}) // (PATHFINDING-2D-SPEC-ja.md §3.2: a * is any of the four ways)
					if (walk.indexOf('*') < 0) named(m, "animation", walk, k, "sprite");
					else for (String way : new String[]{"up", "down", "left", "right"}) named(m, "animation", walk.replace("*", way), k, "sprite");
			} else if (o instanceof OPictureLayer l) {
				named(m, "icon", l.picture, k, "picture layer");
				named(m, "pict", l.picture, k, "picture layer");
			}
		}
		if (st.tilesets2d != null) for (OTileset t : new ArrayList<>(st.tilesets2d)) {
			String k = "tileset2D:" + t.id;
			named(m, "icon", t.picture, k, "tileset");
			named(m, "pict", t.picture, k, "tileset");
		}
		return m;
	}

	private static void add(Map<String, List<Use>> m, String what, String key, String how) {
		List<Use> l = m.computeIfAbsent(what, x -> new ArrayList<>());
		for (Use u : l) if (u.key.equals(key) && u.how.equals(how)) return;
		l.add(new Use(key, how));
	}

	/** A reference that is a resource's id or its name (sprites, picture layers, tilesets) */
	private static void named(Map<String, List<Use>> m, String kind, String ref, String key, String how) {
		if (ref == null || ref.isBlank()) return;
		String r = ref.trim();
		if (r.matches("-?\\d+")) for (String t : KINDS.get(kind)) add(m, t + " " + Integer.parseInt(r), key, how);
		else add(m, kind + ":" + r.toLowerCase(Locale.ROOT), key, how);
	}

	private static void font(Map<String, List<Use>> m, String family, String key) {
		if (family != null && !family.isBlank()) add(m, "font:" + family.trim().toLowerCase(Locale.ROOT), key, "textFont");
	}

	/** The places the parts use r (by id, and by name for those that name it) */
	static List<Use> usesOf(Map<String, List<Use>> uses, Rsrc.rsrcClass r) {
		List<Use> l = new ArrayList<>(uses.getOrDefault(r.type + " " + r.id, List.of()));
		if (r.name != null && !r.name.isBlank()) {
			for (Use u : uses.getOrDefault(kindOf(r.type) + ":" + r.name.trim().toLowerCase(Locale.ROOT), List.of())) if (!l.contains(u)) l.add(u);
		}
		return l;
	}

	/** The scripts that name r in quotes ("Beep", "Arrow"): a script may use it so (play, set the cursor, the icon …) */
	static List<String> scriptsNaming(OStack st, Rsrc.rsrcClass r) {
		List<String> l = new ArrayList<>();
		if (r.name == null || r.name.isBlank()) return l;
		String quoted = ("\"" + r.name + "\"").toLowerCase(Locale.ROOT);
		for (OObject o : HzMcp.allObjects(st)) {
			String text = HzMcp.scriptText(o);
			if (!text.isEmpty() && text.toLowerCase(Locale.ROOT).contains(quoted)) { String k = HzMcp.key(o); if (k != null) l.add(k); }
		}
		return l;
	}

	private static List<Object> keys(List<Use> l) {
		List<Object> out = new ArrayList<>();
		for (Use u : l) out.add(LspJson.obj("key", u.key, "as", u.how));
		return out;
	}

	// ------------------------------------------------------------------------------------------------ list_media

	/** list_media: the stack's own media, each with its file, size and the parts that use it */
	static Map<String, Object> list(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String only = kindArg(HzMcp.str(a, "type"), true);
		boolean withUses = HzMcp.bool(a, "uses", true);
		Map<String, List<Use>> uses = withUses ? uses(st) : Map.of();
		List<Object> out = new ArrayList<>();
		int unused = 0;
		Map<String, Integer> counts = new LinkedHashMap<>();
		if (!"picture".equals(only)) {
			for (Rsrc.rsrcClass r : own(st)) {
				String kind = kindOf(r.type);
				if (only != null && !only.equals(kind) && !only.equals(r.type)) continue;
				counts.merge(kind, 1, Integer::sum);
				Map<String, Object> e = LspJson.obj("kind", kind, "type", r.type, "id", r.id, "name", r.name == null ? "" : r.name, "file", r.filename);
				File f = fileOf(st, r);
				if (f != null && f.isFile()) e.put("bytes", f.length());
				if (kind.equals("icon") || kind.equals("cursor") || kind.equals("pict")) {
					try {
						HzImage img = HzImages.resource(st, r.id, r.type);
						if (img != null) e.put("size", List.of(img.width, img.height));
					} catch (RuntimeException ignored) { /* (no size for a picture that does not read) */ }
				}
				if (withUses) {
					List<Use> l = usesOf(uses, r);
					List<String> s = scriptsNaming(st, r);
					if (!l.isEmpty()) e.put("usedBy", keys(l));
					if (!s.isEmpty()) e.put("namedInScripts", s);
					if (l.isEmpty() && s.isEmpty()) { e.put("unused", true); unused++; }
				}
				out.add(e);
			}
		}
		if (only == null || "picture".equals(only)) {
			List<OCardBase> owners = new ArrayList<>(st.backgroundsInOrder());
			for (int id : new ArrayList<>(st.cardIdList)) { OCard cd = st.GetCardbyId(id); if (cd != null) owners.add(cd); }
			for (OCardBase cb : owners) {
				if (cb.bitmapName == null || cb.bitmapName.isBlank()) continue;
				counts.merge("picture", 1, Integer::sum);
				Map<String, Object> e = LspJson.obj("kind", "picture", "owner", HzMcp.key(cb), "file", cb.bitmapName);
				File f = pictureFile(st, cb);
				if (f != null && f.isFile()) e.put("bytes", f.length());
				out.add(e);
			}
		}
		Map<String, Object> m = LspJson.obj("media", out, "counts", counts);
		if (withUses) m.put("unused", unused);
		m.put("note", "The stack's own media (the stacks it uses, Home among them, keep their own). usedBy: the parts that show it "
			+ "(a button's icon or GIF/movie, a sprite, a picture layer, a tileset, a font named in textFont); namedInScripts: scripts "
			+ "that name it in quotes (play \"x\", set the cursor to \"x\"); a script may also use one by its id. delete_media, "
			+ "rename_media and export_media take kind (or type) with id or name; a picture: kind picture with owner");
		return m;
	}

	/** The kind given ("icon" …, a resource type such as "STR#", or "picture"); null for all when allowed */
	static String kindArg(String given, boolean allAllowed) throws HzMcp.ToolError {
		if (given == null || given.isBlank() || given.trim().equalsIgnoreCase("all")) {
			if (allAllowed) return null;
			throw new HzMcp.ToolError("type: icon, sound, cursor, font, animation, movie, pict, picture or a resource type (STR#)");
		}
		String t = given.trim();
		String lower = t.toLowerCase(Locale.ROOT);
		if (KINDS.containsKey(lower) || lower.equals("picture") || lower.equals("other")) return lower;
		if (lower.equals("gif")) return "animation";
		if (lower.equals("video") || lower.equals("mp4")) return "movie";
		return t; // a resource type as it is (case kept: ICON and icns differ)
	}

	/** The resource that type (kind or resource type) with id or name names; an error that says which there are when not one */
	static Rsrc.rsrcClass find(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String kind = kindArg(HzMcp.str(a, "type"), false);
		if (kind.equals("picture")) throw new HzMcp.ToolError("A card's or background's picture is not a resource: paint changes it (clear), export_media writes it (owner)");
		Object idArg = a.get("id");
		String name = HzMcp.str(a, "name");
		if (idArg == null && (name == null || name.isBlank())) throw new HzMcp.ToolError("Give id or name (list_media lists them)");
		int id = 0;
		if (idArg != null) {
			try { id = (int) Math.round(Double.parseDouble(HzMcpAuthoring.value(idArg))); }
			catch (NumberFormatException e) { throw new HzMcp.ToolError("id: a resource id (a number)"); }
		}
		List<Rsrc.rsrcClass> found = new ArrayList<>();
		for (Rsrc.rsrcClass r : own(st)) {
			if (!kind.equals(kindOf(r.type)) && !kind.equals(r.type)) continue;
			if (idArg != null ? r.id == id : r.name != null && r.name.equalsIgnoreCase(name.trim())) found.add(r);
		}
		String what = kind + (idArg != null ? " id " + id : " \"" + name + "\"");
		if (found.isEmpty()) throw new HzMcp.ToolError("The stack has no " + what + " of its own (list_media lists its media; a stack it uses keeps its own)");
		if (found.size() > 1) {
			List<String> l = new ArrayList<>();
			for (Rsrc.rsrcClass r : found) l.add(r.type + " " + r.id + (r.name == null || r.name.isEmpty() ? "" : " \"" + r.name + "\""));
			throw new HzMcp.ToolError("More than one " + what + ": " + String.join(", ", l) + " (give type and id)");
		}
		return found.get(0);
	}

	static String label(Rsrc.rsrcClass r) { return r.type + " " + r.id + (r.name == null || r.name.isEmpty() ? "" : " \"" + r.name + "\""); }

	/** The file the stack keeps r in (the working copy's own when it has one), or null */
	static File fileOf(OStack st, Rsrc.rsrcClass r) {
		if (r.filename == null || r.filename.isEmpty()) return null;
		File w = st.rsrc.fileToWrite(r.filename);
		if (w.isFile()) return w;
		File d = st.rsrc.ownDirectory();
		return d == null ? null : new File(d, r.filename);
	}

	static File pictureFile(OStack st, OCardBase cb) {
		if (cb.bitmapName == null || cb.bitmapName.isEmpty()) return null;
		File w = st.rsrc.fileToWrite(cb.bitmapName);
		if (w.isFile()) return w;
		File d = st.rsrc.ownDirectory();
		return d == null ? null : new File(d, cb.bitmapName);
	}

	// ------------------------------------------------------------------------------------------------ delete_media

	record DeleteMedia(String type, int id) implements HzMcpAuthoring.Op {
		public String what() { return "delete " + type + " " + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (st.rsrc == null || st.rsrc.rsrcIdMap.get(type + id) == null) throw new HzMcp.ToolError(type + " " + id + " is not in the stack");
			if (!st.rsrc.deleteResource(type, id)) throw new HzMcp.ToolError(type + " " + id + " could not be deleted (its file could not be moved away)");
			st.changed = true;
		}
	}

	/** delete_media: refused while parts show it, unless force (they then show nothing) */
	static Map<String, Object> delete(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Rsrc.rsrcClass r = find(st, a);
		List<Use> used = usesOf(uses(st), r);
		List<String> scripts = scriptsNaming(st, r);
		if (!used.isEmpty() && !HzMcp.bool(a, "force", false)) {
			List<String> l = new ArrayList<>();
			for (Use u : used) l.add(u.key + " (" + u.how + ")");
			throw new HzMcp.ToolError(label(r) + " is used by " + String.join(", ", l) + ": force: true deletes it anyway (they then show "
				+ "nothing), or change them first (set_properties)");
		}
		String was = label(r);
		au.did(st, new DeleteMedia(r.type, r.id));
		Map<String, Object> m = LspJson.obj("deleted", was);
		if (!used.isEmpty()) m.put("wasUsedBy", keys(used));
		if (!scripts.isEmpty()) m.put("namedInScripts", scripts);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ rename_media

	/** A resource's new name and id; follow: the parts that used the old id or name use the new one */
	record RenameMedia(String type, int id, int newId, String newName, boolean follow) implements HzMcpAuthoring.Op {
		public String what() { return "rename " + type + " " + id + " to " + newId + " \"" + newName + "\""; }
		public void apply(OStack st) throws HzMcp.ToolError {
			Rsrc.rsrcClass r = st.rsrc == null ? null : st.rsrc.rsrcIdMap.get(type + id);
			if (r == null) throw new HzMcp.ToolError(type + " " + id + " is not in the stack");
			if (newId != id && st.rsrc.rsrcIdMap.get(type + newId) != null) throw new HzMcp.ToolError(type + " " + newId + " is taken in the stack");
			String oldName = r.name == null ? "" : r.name;
			Map<String, List<Use>> before = follow ? uses(st) : Map.of();
			List<Use> users = follow ? usesOf(before, r) : List.of();
			st.rsrc.setIdAndName(r, newId, newName);
			if (follow) HzMcpMedia.follow(st, users, type, id, newId, oldName, newName);
			st.changed = true;
		}
	}

	/** The parts that used type's old id or name changed to the new ones */
	static void follow(OStack st, List<Use> users, String type, int oldId, int newId, String oldName, String newName) {
		for (Use u : users) {
			OObject o = u.key.startsWith("tileset2D:") ? tileset(st, Integer.parseInt(u.key.substring(10))) : HzMcp.byKey(st, u.key);
			if (o == null) continue;
			switch (u.how) {
				case "icon": if (o instanceof OButton b && b.icon == oldId) b.icon = newId; break;
				case "poster": case "media": {
					if (!(o instanceof OButton b)) break;
					ButtonMedia x = b.media;
					int res = u.how.equals("media") && x.resource == oldId ? newId : x.resource;
					int poster = u.how.equals("poster") && x.poster == oldId ? newId : x.poster;
					b.media = new ButtonMedia(res, x.uri, x.fit, x.start, x.repeat, x.kind, x.videoWidth, x.videoHeight, x.videoDurationMs,
						x.audio, x.volume, x.muted, x.inMs, x.outMs, poster, x.key, x.controller);
					break;
				}
				case "sprite": {
					if (!(o instanceof OSprite sp)) break;
					boolean anim = kindOf(type).equals("animation");
					String now = anim ? sp.animation : sp.icon;
					String moved = renamedRef(now, oldId, newId, oldName, newName);
					if (anim) {
						sp.animation = moved;
						sp.walkAnimation = renamedRef(sp.walkAnimation, oldId, newId, oldName, newName);
						sp.idleAnimation = renamedRef(sp.idleAnimation, oldId, newId, oldName, newName);
					} else sp.icon = moved;
					break;
				}
				case "picture layer": if (o instanceof OPictureLayer l) l.picture = renamedRef(l.picture, oldId, newId, oldName, newName); break;
				case "tileset": if (o instanceof OTileset t) t.picture = renamedRef(t.picture, oldId, newId, oldName, newName); break;
				default: break; // (a font's family is the font file's own: textFont keeps naming it)
			}
			OCardBase owner = HzMcp.ownerOf(o);
			if (owner != null) owner.changed = true;
		}
	}

	private static String renamedRef(String ref, int oldId, int newId, String oldName, String newName) {
		if (ref == null) return null;
		String r = ref.trim();
		if (r.matches("-?\\d+") && Integer.parseInt(r) == oldId) return String.valueOf(newId);
		if (!oldName.isEmpty() && r.equalsIgnoreCase(oldName)) return newName;
		return ref;
	}

	private static OTileset tileset(OStack st, int id) {
		if (st.tilesets2d != null) for (OTileset t : st.tilesets2d) if (t.id == id) return t;
		return null;
	}

	/** rename_media: name, id or both; the parts that use it follow (follow: false leaves them) */
	static Map<String, Object> rename(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Rsrc.rsrcClass r = find(st, a);
		String newName = HzMcp.str(a, "newName");
		Object newIdArg = a.get("newId");
		if ((newName == null) && newIdArg == null) throw new HzMcp.ToolError("Give newName, newId or both");
		int newId = r.id;
		if (newIdArg != null) {
			try { newId = (int) Math.round(Double.parseDouble(HzMcpAuthoring.value(newIdArg))); }
			catch (NumberFormatException e) { throw new HzMcp.ToolError("newId: a number from 1 to 32767"); }
			if (newId < 1 || newId > 32767) throw new HzMcp.ToolError("newId: a number from 1 to 32767");
			if (newId != r.id && st.rsrc.rsrcIdMap.get(r.type + newId) != null) throw new HzMcp.ToolError(r.type + " " + newId + " is taken in the stack");
		}
		String name = newName == null ? (r.name == null ? "" : r.name) : newName.trim();
		boolean follow = HzMcp.bool(a, "follow", true);
		Map<String, List<Use>> uses = uses(st);
		List<Use> users = usesOf(uses, r);
		List<String> scripts = scriptsNaming(st, r);
		String was = label(r);
		au.did(st, new RenameMedia(r.type, r.id, newId, name, follow));
		Map<String, Object> m = LspJson.obj("renamed", label(r), "was", was);
		if (!users.isEmpty()) m.put(follow ? "followed" : "stillUsingTheOld", keys(users));
		if (!scripts.isEmpty()) {
			m.put("namedInScripts", scripts);
			m.put("note", "Scripts that name it are not changed: edit_script them when they use the old name");
		}
		return m;
	}

	// ------------------------------------------------------------------------------------------------ export_media

	/** export_media: the file the stack keeps a resource or a picture in, written to a file or into a folder */
	static Map<String, Object> export(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		return write(source(mcp, st, a), a);
	}

	/** The file export_media writes and what it is (found with the stack still; the copy is made after: write) */
	record Source(File from, String what) {}

	static Source source(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		HzMcp.need(a, "to");
		String kind = kindArg(HzMcp.str(a, "type"), false);
		File from;
		String what;
		if (kind.equals("picture")) {
			String ownerRef = HzMcp.str(a, "owner");
			if (ownerRef == null || ownerRef.isBlank()) throw new HzMcp.ToolError("owner: the card or background whose picture (card:3001, bg:2305)");
			OObject o = mcp.objectOf(ownerRef);
			if (!(o instanceof OCardBase cb)) throw new HzMcp.ToolError(ownerRef + " is not a card or a background");
			from = pictureFile(st, cb);
			if (from == null) throw new HzMcp.ToolError(HzMcp.key(cb) + " has no picture");
			what = "the picture of " + HzMcp.key(cb);
		} else {
			Rsrc.rsrcClass r = find(st, a);
			from = fileOf(st, r);
			what = label(r);
		}
		if (from == null || !from.isFile()) throw new HzMcp.ToolError("The file of " + what + " is not there");
		return new Source(from, what);
	}

	/** The copy export_media makes (attached: off the app's event thread, a movie may be large) */
	static Map<String, Object> write(Source src, Map<String, Object> a) throws HzMcp.ToolError {
		File from = src.from();
		String what = src.what();
		String to = HzMcp.need(a, "to");
		File target = new File(to).getAbsoluteFile();
		boolean folder = to.endsWith("/") || to.endsWith(File.separator);
		if (folder && !target.isDirectory()) throw new HzMcp.ToolError("No such folder: " + target.getPath());
		if (target.isDirectory()) target = new File(target, from.getName());
		if (target.exists() && !HzMcp.bool(a, "overwrite", false)) throw new HzMcp.ToolError(target.getPath() + " is there already: overwrite: true writes over it");
		File parent = target.getParentFile();
		if (parent != null && !parent.isDirectory()) throw new HzMcp.ToolError("No such folder: " + parent.getPath());
		try { Files.copy(from.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING); }
		catch (IOException e) { throw new HzMcp.ToolError("Could not write " + target.getPath() + ": " + e.getMessage()); }
		String name = from.getName();
		int dot = name.lastIndexOf('.');
		return LspJson.obj("exported", what, "written", target.getPath(), "bytes", target.length(),
			"format", dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT),
			"note", "The file as the stack keeps it (an icon or a picture: PNG; a sound, a GIF, a movie, a font: the file imported)");
	}
}
