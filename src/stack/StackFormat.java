import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The version of the stack file format this HyperZebra reads and writes (FORMAT-VERSIONING-SPEC-ja.md 2.2).
 *
 * {@code <format>} (an integer) goes up only when the meaning of what is written changes, so that an older reader would
 * read it wrongly; {@code <needs>} names the added features a reader must understand (an older one ignoring them would
 * show the cards or run the scripts differently). A stack with a higher format, or a need this HyperZebra does not know,
 * opens read-only ({@link OStack#tooNew}): it is never written here, so nothing in it is lost. Anything else a later
 * HyperZebra added is kept as read and written back (XmlKeep).
 */
final class StackFormat {
	private StackFormat() {}

	/** The format this HyperZebra writes, and the highest it can change without losing anything. */
	static final int FORMAT = 11;

	/** The needs this HyperZebra understands: sprites (SPRITE-GAMELOOP-SPEC-ja.md §7.1: a card or background with sprites; an
	 *  older reader would show the cards without them and fail the scripts that name them); tiles (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md
	 *  §7: tilesets or tile layers; an older reader would lose the levels drawn with them); particles (2D emitters); particles3D
	 *  (PARTICLE-3D-SPEC-ja.md §8: emitter3D nodes; an older reader would read them as models, boxes); bigTimelines (a card or
	 *  stack timeline with more than Show.OLD_MAX_MOTIONS motions; an older reader would keep only the first ones and lose the
	 *  rest when it saved: MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.1); timelineMusic (a timeline with a tempo, or a sound with a track
	 *  name, volume, pan or fades: an older reader would play every sound at full volume in the centre and drop them, and the
	 *  tempo, when it saved: §4.2); timelineValues (a motion of a value added in December 2026, such as an effect's amount, a
	 *  field's text colour, a 3D node's size, a light or the 3D look, or with the overshoot curve: an older reader drops the
	 *  motion, or plays the curve as a straight line, and saves it so: §4.2); screenEffects (effects with a screen effect,
	 *  such as glitch, rgbShift or pixelate: an older reader cannot read the effects text, draws the part plain and saves it
	 *  without them: §4.4). */
	static final Set<String> KNOWN_NEEDS = Set.of("sprites", "tiles", "particles", "particles3D", "bigTimelines", "timelineMusic",
		"timelineValues", "screenEffects", "spriteRegion");

	/** The needs written: those read (kept, as a card not loaded may still use them) and those the stack uses now */
	static List<String> needsToWrite(OStack s) {
		List<String> out = new ArrayList<>(s.needs);
		if (!out.contains("sprites") && usesSprites(s)) out.add("sprites");
		if (!out.contains("tiles") && usesTiles(s)) out.add("tiles");
		if (!out.contains("particles") && usesParticles(s)) out.add("particles"); // (an emitter: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §7)
		if (!out.contains("particles3D") && usesParticles3D(s)) out.add("particles3D"); // (an emitter3D: PARTICLE-3D-SPEC-ja.md §8)
		if (!out.contains("bigTimelines") && usesBigTimelines(s)) out.add("bigTimelines");
		if (!out.contains("timelineMusic") && usesTimelineMusic(s)) out.add("timelineMusic");
		if (!out.contains("timelineValues") && usesTimelineValues(s)) out.add("timelineValues");
		if (!out.contains("screenEffects") && usesScreenEffects(s)) out.add("screenEffects");
		if (!out.contains("spriteRegion") && usesSpriteRegion(s)) out.add("spriteRegion"); // (GODOT-NODES-SPEC-ja.md §9.6)
		return out;
	}
	/** The effects of the stack, a loaded card or background, or one of their parts, shapes or panels with a screen effect */
	static boolean usesScreenEffects(OStack s) {
		if (s.effects.screenEffects()) return true;
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) if (screenEffects(bg)) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (screenEffects(cd)) return true;
		return false;
	}
	private static boolean screenEffects(OCardBase cb) {
		if (cb.effects.screenEffects() || cb.pictureEffects.screenEffects()) return true;
		if (cb.partsList != null) for (OObject p : cb.partsList) if (p.effects.screenEffects()) return true;
		if (cb.shapeList != null) for (OShape sh : cb.shapeList) if (sh.effects.screenEffects()) return true;
		if (cb.panelList != null) for (OPanel p : cb.panelList) if (p.effects.screenEffects()) return true;
		return false;
	}
	/** A timeline of the stack or of a loaded card that moves a value an older HyperZebra does not know (Timeline.Track.added) */
	static boolean usesTimelineValues(OStack s) {
		if (s.shows != null) for (Show.Def d : s.shows) if (d.addedValues()) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (cd.shows != null) for (Show.Def d : cd.shows) if (d.addedValues()) return true;
		return false;
	}
	/** A timeline of the stack or of a loaded card with a tempo or sound settings (Show.Def.music) */
	static boolean usesTimelineMusic(OStack s) {
		if (s.shows != null) for (Show.Def d : s.shows) if (d.music()) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (cd.shows != null) for (Show.Def d : cd.shows) if (d.music()) return true;
		return false;
	}
	/** A timeline of the stack or of a loaded card with more motions than an older HyperZebra reads */
	static boolean usesBigTimelines(OStack s) {
		if (s.shows != null) for (Show.Def d : s.shows) if (d.big()) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (cd.shows != null) for (Show.Def d : cd.shows) if (d.big()) return true;
		return false;
	}
	static boolean usesSprites(OStack s) {
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) for (OSprite sp : bg.sprites) if (!sp.spawned) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) for (OSprite sp : cd.sprites) if (!sp.spawned) return true;
		if (s.behaviors != null) for (OBehavior b : s.behaviors) if (b.isTemplate2D()) return true; // (a template2D: sprites, §4.3)
		return false;
	}

	/** A kept sprite that shows a part of its picture (region): an older reader would draw all of the picture */
	static boolean usesSpriteRegion(OStack s) {
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) for (OSprite sp : bg.sprites) if (!sp.spawned && sp.region != null) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) for (OSprite sp : cd.sprites) if (!sp.spawned && sp.region != null) return true;
		return false;
	}

	static boolean usesParticles(OStack s) {
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) for (OEmitter e : bg.emitters) if (!e.spawned) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) for (OEmitter e : cd.emitters) if (!e.spawned) return true;
		return false;
	}

	/** A kept emitter3D node in a card's or background's 3D space or in a scene3D part */
	static boolean usesParticles3D(OStack s) {
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) if (hasEmitter3D(bg)) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (hasEmitter3D(cd)) return true;
		return false;
	}
	private static boolean hasEmitter3D(OCardBase cb) {
		if (cb.world3d != null && hasEmitter3D(cb.world3d)) return true;
		if (cb.shapeList != null) for (OShape sh : cb.shapeList) if (hasEmitter3D(sh)) return true;
		return false;
	}
	private static boolean hasEmitter3D(OShape sh) {
		if (sh.scene3d == null) return false;
		synchronized (sh.scene3d) { for (ONode3D n : sh.scene3d.nodes) if (n.kind == ONode3D.EMITTER && !n.spawned) return true; }
		return false;
	}

	/** The kept emitter3D nodes of the stack's 3D spaces, by name (HCExport's warning, the OpenXTalk export's comments) */
	static java.util.List<String> emitters3D(OCardBase cb) {
		java.util.List<String> out = new java.util.ArrayList<>();
		java.util.List<OShape> spaces = new java.util.ArrayList<>();
		if (cb.world3d != null) spaces.add(cb.world3d);
		if (cb.shapeList != null) for (OShape sh : cb.shapeList) if (sh != cb.world3d) spaces.add(sh);
		for (OShape sh : spaces) {
			if (sh.scene3d == null) continue;
			synchronized (sh.scene3d) { for (ONode3D n : sh.scene3d.nodes) if (n.kind == ONode3D.EMITTER && !n.spawned) out.add(n.name); }
		}
		return out;
	}
	static int emitters3D(OStack s) {
		int n = 0;
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) n += emitters3D(bg).size();
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) n += emitters3D(cd).size();
		return n;
	}

	static boolean usesTiles(OStack s) {
		if (s.tilesets2d != null) for (OTileset t : s.tilesets2d) if (!t.spawned) return true;
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) if (keptTiles(bg)) return true;
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) if (keptTiles(cd)) return true;
		return false;
	}
	/** A kept tile layer or a picture layer (a picture layer too: §7; spawned layers are not kept) */
	private static boolean keptTiles(OCardBase o) {
		if (!o.pictureLayers.isEmpty()) return true;
		for (OTileLayer l : o.tileLayers) if (!l.spawned) return true;
		return false;
	}

	/** The needs of a {@code <needs>} element: names apart by spaces or commas. */
	static List<String> parseNeeds(String text) {
		List<String> out = new ArrayList<>();
		if (text != null) for (String s : text.trim().split("[\\s,]+")) if (!s.isEmpty() && !out.contains(s)) out.add(s);
		return Collections.unmodifiableList(out);
	}

	/** The needs of a stack this HyperZebra does not understand (empty when none). */
	static List<String> unknownNeeds(List<String> needs) {
		List<String> out = new ArrayList<>();
		for (String n : needs) if (!KNOWN_NEEDS.contains(n)) out.add(n);
		return out;
	}

	/** Why this HyperZebra must not write the stack it has just read (shown to the user), or null when it may. */
	static String tooNewReason(OStack s) {
		List<String> unknown = unknownNeeds(s.needs);
		if (s.fileFormat <= FORMAT && unknown.isEmpty()) return null;
		String by = s.lastEditedVersion == null || s.lastEditedVersion.isEmpty() ? "?" : s.lastEditedVersion;
		return International.t("This stack was saved by a newer HyperZebra ({0}) and uses things this one does not know. Saving it here could lose them.", by);
	}

	/** One line on the stack's format for hz check: the format, its needs, and how many elements were kept unread. */
	static String describe(OStack s) {
		StringBuilder b = new StringBuilder("format ").append(s.fileFormat);
		if (!s.needs.isEmpty()) b.append(", needs ").append(String.join(" ", s.needs));
		StackCompat level = s.compat();
		if (s.compatText == null) b.append(", compat ").append(level.id).append(" (worked out: the file does not say)");
		else if (StackCompat.known(s.compatText) == null) b.append(", compat ").append(s.compatText).append(" (not known here: runs as ").append(level.id).append(")");
		else b.append(", compat ").append(level.id);
		if (s.migrated != null) b.append(", brought up to date when read (").append(String.join(", ", s.migrated)).append(")");
		int kept = keptCount(s);
		if (kept > 0) b.append(", ").append(kept).append(kept == 1 ? " element" : " elements").append(" of a newer HyperZebra kept unread");
		if (s.tooNew != null) b.append(" - too new for HyperZebra ").append(HZ.longVersion).append(" (format ").append(FORMAT).append("): read-only");
		return b.toString();
	}

	/** How many elements of the stack file were not understood and are kept (the stack's, its cards', parts', …). */
	static int keptCount(OStack s) {
		int n = XmlKeep.count(s.keptTopXml) + XmlKeep.count(s.keptXml) + XmlKeep.count(s.keptBehaviorsXml);
		if (s.behaviors != null) for (OBehavior b : s.behaviors) n += XmlKeep.count(b.keptXml);
		if (s.assetLedger != null) n += XmlKeep.count(s.assetLedger.kept);
		n += XmlKeep.count(s.keptTilesetsXml);
		if (s.tilesets2d != null) for (OTileset t : s.tilesets2d) n += XmlKeep.count(t.keptXml) + (t.keptAttrs == null ? 0 : t.keptAttrs.size());
		if (s.bgCacheList != null) for (OBackground bg : s.bgCacheList) n += keptCount(bg);
		if (s.cdCacheList != null) for (OCard cd : s.cdCacheList) n += keptCount(cd);
		return n;
	}

	private static int keptCount(OCardBase c) {
		int n = XmlKeep.count(c.keptXml) + XmlKeep.count(c.keptSpriteXml) + (c.keptSpriteAttrs == null ? 0 : c.keptSpriteAttrs.size());
		for (OSprite sp : c.sprites) n += XmlKeep.count(sp.keptXml) + (sp.keptAttrs == null ? 0 : sp.keptAttrs.size());
		for (OTileLayer l : c.tileLayers) n += XmlKeep.count(l.keptXml) + (l.keptAttrs == null ? 0 : l.keptAttrs.size());
		for (OPictureLayer l : c.pictureLayers) n += XmlKeep.count(l.keptXml) + (l.keptAttrs == null ? 0 : l.keptAttrs.size());
		for (OEmitter e : c.emitters) n += XmlKeep.count(e.keptXml) + (e.keptAttrs == null ? 0 : e.keptAttrs.size());
		if (c.partsList != null) for (OObject p : c.partsList) n += XmlKeep.count(p.keptXml);
		if (c.shapeList != null) for (OShape sh : c.shapeList) n += XmlKeep.count(sh.keptXml) + (sh.keptAttrs == null ? 0 : sh.keptAttrs.size());
		if (c.panelList != null) for (OPanel p : c.panelList) n += XmlKeep.count(p.keptXml) + (p.keptAttrs == null ? 0 : p.keptAttrs.size());
		// (an emitter3D's attributes of a later HyperZebra: PARTICLE-3D-SPEC-ja.md §8)
		java.util.List<OShape> scenes = new java.util.ArrayList<>();
		if (c.world3d != null) scenes.add(c.world3d);
		if (c.shapeList != null) scenes.addAll(c.shapeList);
		for (OShape sh : scenes) if (sh.scene3d != null) synchronized (sh.scene3d) {
			for (ONode3D nd : sh.scene3d.nodes) if (nd.emitter != null && nd.emitter.keptAttrs != null) n += nd.emitter.keptAttrs.size();
		}
		return n;
	}
}
