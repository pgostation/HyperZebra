import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The stack file format's versions (StackFormat, XmlKeep; FORMAT-VERSIONING-SPEC-ja.md, stage 1):
 * - elements and attributes this HyperZebra does not know (a later one's), at every level - the stack file, the stack, a
 *   background, a card, a button, a field, a part of an unknown type, a shape, a panel - are kept as read and written back,
 *   and the stack reads the same as without them (an unknown element with children no longer stops a part's reading);
 * - a stack with a higher format, or a need this HyperZebra does not know, opens read-only and is never written (the
 *   save, the autosave's check and hz mcp's save leave its file as it was);
 * - a file without a format and the stacks of this version open as before.
 * Data: tests/data/stacktext/Sample.hzb (copied to a temporary folder), with elements put into its XML here.
 */
public class FormatCompatTest {
	static int failures;
	static java.io.PrintStream err = System.err;
	static void check(boolean ok, String what) { if (!ok) { failures++; err.println("FAIL: " + what); } }
	static String s(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

	static String insertAfter(String xml, String mark, String what) {
		int i = xml.indexOf(mark);
		if (i < 0) throw new IllegalStateException("not in the sample: " + mark);
		return xml.substring(0, i + mark.length()) + what + xml.substring(i + mark.length());
	}

	public static void main(String[] args) throws Exception {
		CliSession session = new CliSession(false);
		session.setUp("en", false);
		err = session.err;
		File data = new File("tests/data/stacktext/Sample.hzb");
		String plain = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack base = open(session, data, plain);
		check(base.tooNew == null && base.fileFormat == StackFormat.FORMAT, "this version's stack: format " + StackFormat.FORMAT + ", writable");
		check(StackFormat.keptCount(base) == 0, "nothing kept from this version's stack: " + StackFormat.keptCount(base));
		byte[] baseXml = StackXml.snapshot(base);
		int baseParts = base.cdCacheList.get(0).partsList.size();

		// ---- what a later HyperZebra wrote, at every level (a file kept as it is: tests/data/formats)
		File formats = new File("tests/data/formats");
		check(s(Files.readAllBytes(new File(formats, "format-11.hzb/_stack.xml").toPath())).equals(plain), "(format-11.hzb is the sample)");
		String x = s(Files.readAllBytes(new File(formats, "format-11-future.hzb/_stack.xml").toPath()));
		OStack st = open(session, data, x);
		check(st.tooNew == null, "unknown elements alone leave the stack writable");
		int kept = StackFormat.keptCount(st);
		check(kept == 11, "11 unknown things kept (stack file, stack, background, card, button, field, sprite part, shape attribute, shape child, panel attribute, panel child): " + kept);
		OCard card = st.cdCacheList.get(0);
		check(card.partsList.size() == baseParts, "the card's own parts read as before: " + card.partsList.size());
		check(card.partsList.get(0) instanceof OButton && ((OButton) card.partsList.get(0)).name.equals(((OButton) base.cdCacheList.get(0).partsList.get(0)).name),
			"the button after its unknown child read whole");
		check(StackFormat.describe(st).contains("11 elements of a newer HyperZebra kept unread"), "hz check's line: " + StackFormat.describe(st));

		String written = s(StackXml.snapshot(st));
		for (String keep : new String[] {"<futureStack v=\"2\">a &amp; b</futureStack>", "<futureBg><deep k=\"v\">t<deeper/>u</deep></futureBg>",
				"<futureCard n=\"1\"/>", "<futureButton><nested>1</nested></futureButton>", "<futureField>x</futureField>", "glow=\"3\"",
				"<futureShape q=\"1\"/>", "<type>sprite</type>", "<frames>3</frames>", "<futurePanel/>", "tint=\"red\"", "<futureTop a=\"1\"><x>top</x></futureTop>"})
			check(written.contains(keep), "written back: " + keep);
		// read and written again: the same file (nothing more lost or added at the second save)
		OStack again = open(session, data, written);
		check(StackFormat.keptCount(again) == 11, "still 11 kept after a save");
		check(s(StackXml.snapshot(again)).equals(written), "a second save writes the same");
		// and without the unknown things the stack is the one without them
		check(s(StackXml.snapshot(again)).length() > s(baseXml).length(), "(the kept things make the file longer)");

		// the text form for git (StackText) keeps them too
		byte[] assembled = StackText.assemble(StackText.split(written.getBytes(StandardCharsets.UTF_8))::get);
		check(s(assembled).equals(StackText.canonical(written.getBytes(StandardCharsets.UTF_8))), "the text form puts the same XML together");
		check(StackFormat.keptCount(open(session, data, s(assembled))) == 11, "the text form's stack keeps the 11");

		// ---- a file without <format>: an older HyperZebra's, writable
		OStack noFormat = open(session, data, plain.replace("<format>11</format>", ""));
		check(noFormat.tooNew == null && noFormat.fileFormat == StackFormat.FORMAT, "no <format>: read as this format");

		// ---- too new: a higher format or an unknown need opens read-only and is never written
		tooNew(session, data, plain.replace("<format>11</format>", "<format>12</format>"), "format 12");
		tooNew(session, data, plain.replace("<format>11</format>", "<format>11</format><needs>teleport</needs>"), "needs teleport");
		tooNew(session, data, plain.replace("<format>11</format>", "<format>x</format>"), "a format that is not a number");
		OStack none = open(session, data, plain.replace("<format>11</format>", "<format>11</format><needs> </needs>"));
		check(none.tooNew == null, "an empty needs element changes nothing");

		legacyPanels(session, formats);
		compatLevels(session, formats);
		spritesSample(session, formats);
		spriteRegionSample(session, formats);
		spriteKeySample(session, formats);
		templatesSample(session, formats);
		hitsSample(session, formats);
		cameraSample(session, formats);
		tilesSample(session, formats);
		spriteWalkSample(session, formats);
		spriteWalkAnimationSample(session, formats);
		walkPartsSample(session, formats);
		tileEditorSample(session, formats);
		camera2dSample(session, formats);
		cameraFollowRectSample(session, formats);
		particlesSample(session, formats);
		particles3DSample(session, formats);
		walk3DSample(session, formats);
		follow3DSample(session, formats);
		follow3DWallsSample(session, formats);
		follow3DGroupSample(session, formats);
		spatial3DSample(session, formats);
		spatialVideo3DSample(session, formats);
		watercolor3DSample(session, formats);
		shaders3DSample(session, formats);
		stackShaders3DSample(session, formats);
		keyLight3DSample(session, formats);
		cooldownSample(session, formats);
		textOutlineSample(session, formats);
		godotKeptSample(session, formats);
		rubySample(session, formats);
		actionsSample(session, formats);
		touchSample(session, formats);
		webAppSample(session, formats);
		saveDataSample(session, formats);
		showStatsSample(session, formats);
		bigTimelineSample(session, formats);
		timelineMusicSample(session, formats);
		timelineValuesSample(session, formats);
		screenEffectsSample(session, formats);

		if (failures > 0) { err.println(failures + " failure(s)"); System.exit(1); }
		System.out.println("FormatCompatTest: OK");
		System.exit(0);
	}

	/** The panels of before October 2026 (StackMigration's legacy-panels step) and the copy kept before the first save. */
	static void legacyPanels(CliSession session, File formats) throws Exception {
		File data = new File(formats, "legacy-panels.hzb");
		byte[] original = Files.readAllBytes(new File(data, "_stack.xml").toPath());
		Path hzb = folder(data, s(original));
		OStack st = session.open(hzb.toFile(), false);
		check(st.migrated != null && st.migrated.equals(java.util.List.of("legacy-panels")), "legacy panels: brought up to date: " + st.migrated);
		check(StackFormat.describe(st).contains("brought up to date when read (legacy-panels)"), "hz check says so: " + StackFormat.describe(st));
		check(StackFormat.keptCount(st) == 0, "nothing left unread: " + StackFormat.keptCount(st));
		check(st.tooNew == null && !st.cantModify, "writable");
		OCard card = st.cdCacheList.get(0);
		check(card.panelList.size() == 2, "two panels: " + card.panelList.size());
		OPanel a = card.panelList.size() > 0 ? card.panelList.get(0) : null, b = card.panelList.size() > 1 ? card.panelList.get(1) : null;
		check(a != null && a.id == 1 && a.name.equals("Group & A"), "panel 1 \"Group & A\" (its name unescaped once): " + (a == null ? null : a.id + " " + a.name));
		check(b != null && b.id == 2 && b.name.equals("Group B"), "panel 2 \"Group B\" (a shape's only): " + (b == null ? null : b.id + " " + b.name));
		check(a != null && a.getText().equals("hello") && "7".equals(a.values.get("score")) && a.getScriptText().startsWith("on addScore"), "the panelData's text, value and script");
		check(card.partsList.get(0).panelId == 1 && card.partsList.get(1).panelId == 1, "the button and the field in panel 1");
		check(card.shapeList.get(0).panelId == 2, "the shape in panel 2");

		// the first save: the file as it was is copied first, then written in the current form
		st.changed = true;
		st.userEdited = true;
		XMLwrite w = XMLwrite.withoutAutosave(st);
		check(w.saveStackNow(), "saved: " + w.lastError);
		File kept = st.migrationBackup;
		check(kept != null && kept.getPath().startsWith(StackBackup.folder().getPath()) && kept.getParentFile().getName().startsWith("S (legacy-panels) "),
			"the copy in Stack Backups: " + kept);
		check(kept != null && Arrays.equals(Files.readAllBytes(new File(kept, "_stack.xml").toPath()), original), "the copy is the file as it was");
		String now = s(Files.readAllBytes(hzb.resolve("_stack.xml")));
		check(!now.contains("panelData") && now.contains("<panel id=\"1\" name=\"Group &amp; A\">") && now.contains("<panel>1</panel>") && now.contains("panel=\"2\""),
			"written in the current form");
		w.saveStackNow();
		check(StackBackup.folder().listFiles().length == 1, "one copy, however often it is saved");
		OStack again = session.open(hzb.toFile(), false);
		check(again.migrated == null && again.cdCacheList.get(0).panelList.size() == 2, "read again: nothing to bring up to date, the same panels");
		// a stack of this version is never converted (nor copied)
		check(StackMigration.migrate(Files.readAllBytes(new File(formats, "format-11.hzb/_stack.xml").toPath())) == null, "format-11.hzb: nothing to do");
	}

	/** The compat level (StackCompat): worked out for files without one, written from the first save, a later one kept. */
	static void compatLevels(CliSession session, File formats) throws Exception {
		OStack hz = open(session, new File(formats, "format-11.hzb"), s(Files.readAllBytes(new File(formats, "format-11.hzb/_stack.xml").toPath())));
		check(hz.compatText == null && hz.compat() == StackCompat.HZ1 && !TTalk.madeByHyperCard(hz), "a HyperZebra 3.0 stack without <compat>: hz1");
		check(StackFormat.describe(hz).contains("compat hz1 (worked out"), "hz check says it was worked out: " + StackFormat.describe(hz));
		String written = s(StackXml.snapshot(hz));
		check(written.contains("<compat>hz1</compat>"), "written from the first save");
		OStack hzAgain = open(session, new File(formats, "format-11.hzb"), written);
		check("hz1".equals(hzAgain.compatText) && hzAgain.compat() == StackCompat.HZ1, "read again: hz1 from the file");

		File hcData = new File(formats, "hc2-no-compat.hzb");
		OStack hc = open(session, hcData, s(Files.readAllBytes(new File(hcData, "_stack.xml").toPath())));
		check(hc.compat() == StackCompat.HC2 && TTalk.madeByHyperCard(hc), "a HyperCard 2.4.1 stack without <compat>: hc2, HyperCard's");
		check(s(StackXml.snapshot(hc)).contains("<compat>hc2</compat>"), "hc2 written");
		check(StackText.split(StackXml.snapshot(hc)).get("stack.xml") != null
			&& s(StackText.split(StackXml.snapshot(hc)).get("stack.xml")).contains("<compat>hc2</compat>"), "the text form keeps it");

		File laterData = new File(formats, "compat-later.hzb");
		OStack later = open(session, laterData, s(Files.readAllBytes(new File(laterData, "_stack.xml").toPath())));
		check(later.tooNew == null && later.compat() == StackCompat.HZ1, "a later level hz7: runs as hz1, writable");
		check(StackFormat.describe(later).contains("compat hz7 (not known here: runs as hz1)"), "hz check says so: " + StackFormat.describe(later));
		check(s(StackXml.snapshot(later)).contains("<compat>hz7</compat>"), "hz7 written back as it was");

		// the other levels, worked out as before levels existed
		String plain = s(Files.readAllBytes(new File(formats, "format-11.hzb/_stack.xml").toPath()));
		check(open(session, hcData, plain.replace("<createdByVersion>3.0.0</createdByVersion>", "<createdByVersion>1.2.5</createdByVersion>")).compat() == StackCompat.HC1, "created by 1.2.5: hc1");
		check(open(session, hcData, plain.replace("<createdByVersion>3.0.0</createdByVersion>", "")).compat() == StackCompat.HZ1, "no createdByVersion: hz1");
		OStack oxt = open(session, hcData, plain.replace("<stackfile>", "<stackfile origin=\"OXT\">"));
		check(oxt.compat() == StackCompat.OXT && s(StackXml.snapshot(oxt)).contains("<compat>oxt</compat>"), "an OpenXTalk stack: oxt");
		OStack oxtByLevel = open(session, hcData, plain.replace("<format>11</format>", "<format>11</format><compat>oxt</compat>"));
		check(oxtByLevel.oxtOrigin, "<compat>oxt</compat> alone: OpenXTalk's behaviour");
	}

	/** sprites.hzb (SPRITE-GAMELOOP-SPEC-ja.md §7.1): needs sprites, known here; the sprites read; a later HyperZebra's attribute
	 *  and element on a sprite kept; written back with needs sprites; with another need besides, read-only. */
	static void spritesSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprites.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "needs sprites: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.sprites.size() == 2 && cd.lastSpriteId == 3 && cd.spriteScrollX == 10, "the sprites and the layer read");
		OSprite ship = cd.sprites.get(0), rock = cd.sprites.get(1);
		check(ship.name.equals("Ship") && ship.x == 100 && ship.w == 20 && ship.depth == 2 && ship.fill == 0xffff0000 && ship.inGroup("hero"), "Ship's properties");
		check(String.join("\n", ship.scriptList).contains("add dt to gTime"), "Ship's script");
		check(rock.x == 40.5 && rock.rotation == 30 && rock.vx == -20 && rock.hitBox[2] == 4 && !rock.getVisible(), "Rock's properties");
		check(StackFormat.keptCount(st) == 2, "the later attribute and element kept: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites</needs>") && written.contains("later=\"kept\"") && written.contains("<later-element a=\"1\">text</later-element>"), "written back with them");
		check(written.contains("lastId=\"3\"") && written.contains("scroll=\"10,0\""), "the layer written back");
		tooNew(session, data, xml.replace("<needs>sprites</needs>", "<needs>sprites teleport</needs>"), "needs sprites teleport");
	}

	/** sprite-region.hzb (GODOT-NODES-SPEC-ja.md §9.6, decided 2026-12-09): a sprite showing a part of its picture (region,
	 *  needs spriteRegion: an older reader would draw all of it) and a tint (a plain addition: an older reader draws it untinted) */
	static void spriteRegionSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-region.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "needs spriteRegion: writable here");
		OSprite ship = st.cdCacheList.get(0).sprites.get(0);
		check(ship.region != null && ship.region[0] == 16 && ship.region[3] == 16 && ship.tint == 0xFFFF8000, "region and tint read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites spriteRegion</needs>") && written.contains("region=\"16,0,32,16\"") && written.contains("tint=\"255,128,0\""), "written back with them");
		tooNew(session, data, xml.replace("<needs>sprites spriteRegion</needs>", "<needs>sprites spriteRegion laterRegion</needs>"), "needs sprites spriteRegion laterRegion");
		// (a need read is kept) a sprite of format 11 with a tint and no region needs nothing more than sprites
		OStack plain = open(session, new File(formats, "sprites.hzb"), s(Files.readAllBytes(new File(formats, "sprites.hzb/_stack.xml").toPath())));
		OSprite s1 = plain.cdCacheList.get(0).sprites.get(0);
		s1.setProperty("tint", "0,0,255");
		check(s(StackXml.snapshot(plain)).contains("<needs>sprites</needs>"), "a tint: no need written");
		s1.setProperty("region", "0,0,8,8");
		check(s(StackXml.snapshot(plain)).contains("<needs>sprites spriteRegion</needs>"), "a region: needs spriteRegion");
	}

	/** sprite-key.hzb (GODOT-NODES-SPEC-ja.md §11, decided 2026-12-10): a sprite whose picture has colours taken out (keyColor,
	 *  keyTolerance, keyFeather): a plain addition, no need (an older reader draws the picture with its background) */
	static void spriteKeySample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-key.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "writable");
		OSprite ship = st.cdCacheList.get(0).sprites.get(0);
		check(java.util.Arrays.equals(ship.keyColors, new int[]{0xFF00FF, 0xF1F1F1}) && ship.keyTolerance == 12 && ship.keyFeather == 20, "the key read: " + java.util.Arrays.toString(ship.keyColors));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites</needs>") && written.contains("keyColor=\"255,0,255;241,241,241\" keyTolerance=\"12\" keyFeather=\"20\""), "written back with it, no need");
		OSprite again = open(session, data, written).cdCacheList.get(0).sprites.get(0);
		check(java.util.Arrays.equals(again.keyColors, ship.keyColors) && again.keyTolerance == 12 && again.keyFeather == 20, "read back the same");
	}

	/** sprite-templates.hzb (SPRITE-GAMELOOP-SPEC-ja.md §4.3, §5.2 ⑥, §4.2): a template2D, a sprite of it, hitGroups,
	 *  offscreen delete; read, a sprite made from the template, written back the same */
	static void templatesSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-templates.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "writable");
		OBehavior t = SpriteLayer.template(st, "Enemy");
		check(t != null && t.isTemplate2D() && String.join("\n", t.scriptList).contains("gEnemySteps"), "the template2D read");
		OCard cd = st.cdCacheList.get(0);
		OSprite grunt = SpriteLayer.find(cd, "Grunt", false);
		check(grunt != null && OBehavior.of(grunt) == t && grunt.offscreenDelete && cd.hitGroups.equals("player:enemy"), "the sprite of it, offscreen, hitGroups");
		OSprite made = SpriteLayer.fromTemplate(t, cd, 99);
		check(made.fill == 0xff0080ff && made.hitBox[2] == 6 && made.offscreenMargin == 10 && "3".equals(made.userProp("uhp")) && OBehavior.of(made) == t, "a sprite made from it");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<prototype2d>") && written.contains("template=\"1\"") && written.contains("hitGroups=\"player:enemy\"") && written.contains("offscreen=\"delete\""), "written back");
	}

	/** sprite-hits.hzb (SPRITE-GAMELOOP-SPEC-ja.md §11, decided 2026-12-02): a round hit shape and the stack's spawnLimit, read
	 *  and written back (additions an older reader may ignore: it keeps boxes and the usual limit) */
	static void hitsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-hits.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		OSprite ship = st.cdCacheList.get(0).sprites.get(0);
		check(ship.hitCircle && st.spawnLimit == 500, "hitShape circle and spawnLimit read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("hitShape=\"circle\"") && written.contains("<spawnLimit>500</spawnLimit>"), "written back");
	}

	/** sprite-camera.hzb (SPRITE-GAMELOOP-SPEC-ja.md §11, decided 2026-12-02): the layer's zoom, the sprite it follows and the
	 *  bounds it keeps to, read and written back (additions an older reader may ignore: a fixed view) */
	static void cameraSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-camera.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		OCard cd = st.cdCacheList.get(0);
		check(cd.spriteZoom == 2 && cd.spriteFollow.equals("Ship") && cd.spriteBounds != null && cd.spriteBounds[2] == 1000, "zoom, follow and bounds read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("zoom=\"2\"") && written.contains("follow=\"Ship\"") && written.contains("bounds=\"0,0,1000,600\""), "written back");
	}

	/** tiles.hzb (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3, §7): needs tiles, known here; the tileset, its tiles, the tile layer
	 *  and its cells read; a later HyperZebra's attributes and element kept; written back; with another need besides, read-only */
	static void tilesSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "tiles.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "needs tiles: writable here");
		OTileset ts = st.tilesets2d.isEmpty() ? null : st.tilesets2d.get(0);
		check(ts != null && ts.name.equals("Blocks") && ts.tileW == 16 && ts.spacing == 1 && ts.solid(1) && ts.platform(4) && ts.type(5).equals("coin")
			&& ts.tileProperty(5, "frames").equals("5,6") && ts.tileProperty(5, "uworth").equals("10"), "the tileset read");
		OCard cd = st.cdCacheList.get(0);
		OTileLayer l = cd.tileLayers.isEmpty() ? null : cd.tileLayers.get(0);
		check(l != null && l.id == 4 && l.cols == 4 && l.rows == 2 && l.originY == 8 && l.depth == -1 && l.opacity == 50 && l.tileset() == ts, "the tile layer read");
		check(l.cell(2, 0) == 5 && l.cell(2, 1) == (OTileLayer.FLIP_H | 1) && l.cell(3, 1) == 4, "its cells");
		check(cd.sprites.get(0).tileCollide && cd.sprites.size() == 2, "tileCollide read; the layer is not a sprite");
		check(StackFormat.keptCount(st) == 5, "the later attributes and elements counted: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites tiles</needs>") && written.contains("<tileset2d id=\"1\" name=\"Blocks\"") && written.contains("uworth=\"10\""), "the tileset written back");
		check(written.contains("parallax=\"kept\"") && written.contains("<later-tile-element") && written.contains("later=\"kept\""), "a later HyperZebra's kept");
		check(written.contains("1,1,2147483649,4") && written.contains("tileCollide=\"solid\""), "the cells and tileCollide written back");
		tooNew(session, data, xml.replace("<needs>sprites tiles</needs>", "<needs>sprites tiles emitters</needs>"), "needs tiles emitters");
	}

	/** sprite-walk.hzb (PATHFINDING-2D-SPEC-ja.md §6): tiles.hzb with a sprite's walkSpeed and walkWays, an obstacle, tiles with a
	 *  walkCost and the card's walkCell, read and written back; plain additions, no need (an older reader keeps them) */
	static void spriteWalkAnimationSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-walk-animation.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "writable");
		OSprite ship = st.cdCacheList.get(0).sprites.get(0), rock = st.cdCacheList.get(0).sprites.get(1);
		check(ship.walkAnimation.equals("ship-walk-*") && ship.idleAnimation.equals("ship-idle") && rock.walkAnimation.isEmpty() && rock.idleAnimation.isEmpty(), "walkAnimation, idleAnimation read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites tiles</needs>") && written.contains("walkAnimation=\"ship-walk-*\" idleAnimation=\"ship-idle\"") && !written.contains("Animation=\"\""), "written back, no need");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "sprite-walk.hzb"), s(Files.readAllBytes(new File(formats, "sprite-walk.hzb/_stack.xml").toPath())))));
		check(!plain.contains("walkAnimation") && !plain.contains("idleAnimation"), "one without them is written as before");
	}

	/** walk-parts.hzb (PATHFINDING-2D-SPEC-ja.md §4.1): sprite-walk.hzb with a hidden walkable shape, and a shape, a button and a
	 *  field with obstacle; plain additions, no need (an older reader keeps them) */
	static void walkPartsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "walk-parts.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "writable");
		OCard cd = st.cdCacheList.get(0);
		OShape floor = cd.getShape("Floor", false), pond = cd.getShape("Pond", false), other = cd.getShape("Plain", false);
		check(floor.walkable && !floor.obstacle && !floor.getVisible() && pond.obstacle && !pond.walkable && !other.walkable && !other.obstacle, "walkable and obstacle of the shapes read");
		check(cd.btnList.stream().anyMatch(b -> b.name.equals("Gate") && b.obstacle) && cd.fldList.stream().anyMatch(f -> f.name.equals("Wall") && f.obstacle)
			&& cd.btnList.stream().filter(b -> b.obstacle).count() == 1 && cd.fldList.stream().filter(f -> f.obstacle).count() == 1, "obstacle of the button and the field read");
		check(WalkParts.floors(cd).equals(java.util.List.of(floor)) && WalkParts.obstacles(cd).size() == 3, "a floor though it is hidden, three to go round");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites tiles</needs>") && written.split("walkable=\"true\"", -1).length == 2 && written.split("<obstacle>true</obstacle>", -1).length == 3
			&& !written.contains("walkable=\"false\"") && !written.contains("obstacle=\"false\"") && !written.contains("<obstacle>false"), "written back, no need");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "sprite-walk.hzb"), s(Files.readAllBytes(new File(formats, "sprite-walk.hzb/_stack.xml").toPath())))));
		check(!plain.contains("walkable") && !plain.contains("<obstacle>"), "one without them is written as before");
	}

	static void spriteWalkSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "sprite-walk.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "writable");
		OCard cd = st.cdCacheList.get(0);
		OSprite ship = cd.sprites.get(0), rock = cd.sprites.get(1);
		OTileset ts = st.tilesets2d.get(0);
		check(ship.walkSpeed == 72.5 && ship.walkWays == 4 && !ship.obstacle && rock.walkSpeed == 100 && rock.walkWays == 0 && rock.obstacle, "walkSpeed, walkWays, obstacle read");
		check(ts.walkCost(5) == 4 && ts.walkCost(6) == 0 && ts.walkCost(1) == -1 && ts.tileProperty(5, "walkcost").equals("4") && cd.walkCell == 24, "walkCost and walkCell read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>sprites tiles</needs>") && written.contains("walkSpeed=\"72.5\" walkWays=\"4\"") && written.contains("obstacle=\"true\"")
			&& written.contains("walkCell=\"24\"") && written.contains("walkcost=\"4\"") && written.contains("walkcost=\"0\"") && !written.contains("walkSpeed=\"100\""), "written back, no need");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "tiles.hzb"), s(Files.readAllBytes(new File(formats, "tiles.hzb/_stack.xml").toPath())))));
		check(!plain.toLowerCase().contains("walk") && !plain.contains("obstacle"), "one without them is written as before");
	}

	/** tile-editor.hzb (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §10 stage 2): tiles.hzb with a terrain (16) on the tileset, one of a
	 *  kind not known here (kept as it is) and a locked tile layer - additions an older reader may ignore: still needs tiles only */
	static void tileEditorSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "tile-editor.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "tile-editor: writable here");
		OTileset ts = st.tilesets2d.get(0);
		check(ts.terrains.size() == 1 && ts.terrains.get(0).name().equals("Grass") && ts.terrains.get(0).kind() == 16 && ts.terrains.get(0).tiles()[15] == 16, "the terrain read");
		check(ts.terrainOf(3) == ts.terrains.get(0), "a tile's terrain");
		OTileLayer l = st.cdCacheList.get(0).tileLayers.get(0);
		check(l.locked, "the locked layer read");
		check(StackFormat.keptCount(st) == 6, "the later attributes and elements and the unknown terrain kept: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<terrain name=\"Grass\" kind=\"16\" tiles=\"1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16\"") && written.contains("kind=\"9\""), "the terrains written back");
		check(written.contains("locked=\"true\"") && written.contains("<needs>sprites tiles</needs>"), "locked written back; needs unchanged");
	}

	/** camera2d.hzb (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §10 stage 3): tile-editor.hzb with the camera's followLag, deadzone,
	 *  lookAhead and pixelSnap, a tile layer's parallax and a picture layer (with a later attribute, kept) - additions an older
	 *  reader may ignore: still needs tiles only */
	static void camera2dSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "camera2d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "camera2d: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.spriteFollowLag == 0.8 && cd.spriteDeadzoneW == 40 && cd.spriteDeadzoneH == 20 && cd.spriteLookAheadX == 0.25
			&& cd.spriteLookAheadY == 0 && !cd.spritePixelSnap, "the camera read");
		check(cd.tileLayers.get(0).parallaxX == 0.5 && cd.tileLayers.get(0).parallaxY == 1, "the tile layer's parallax read");
		check(cd.pictureLayers.size() == 1, "the picture layer read");
		OPictureLayer p = cd.pictureLayers.get(0);
		check(p.name.equals("Sky") && p.picture.equals("Ship") && p.repeat.equals("x") && p.originY == -20 && p.depth == -100
			&& p.parallaxX == 0 && p.scrollSpeedX == -10, "the picture layer's properties");
		check(StackFormat.keptCount(st) == 6, "the later attributes and elements kept: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("followLag=\"0.8\"") && written.contains("deadzone=\"40,20\"") && written.contains("lookAhead=\"0.25,0\"")
			&& written.contains("pixelSnap=\"false\"") && written.contains("parallax=\"0.5,1\""), "the camera written back");
		check(written.contains("<picturelayer id=\"5\" name=\"Sky\" picture=\"Ship\" repeat=\"x\"") && written.contains("glow=\"soft\"")
			&& written.contains("<needs>sprites tiles</needs>"), "the picture layer written back; needs unchanged");
	}

	/** camera-follow-rect.hzb: camera2d.hzb with the layer's followRect (the part of the card the following view is seen in,
	 *  TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1) - an addition an older reader may ignore (it keeps it, the view centred on the
	 *  whole card): still needs tiles only, nothing else kept */
	static void cameraFollowRectSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "camera-follow-rect.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "camera-follow-rect: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.spriteFollowRect != null && cd.spriteFollowRect[0] == 16 && cd.spriteFollowRect[1] == 72 && cd.spriteFollowRect[2] == 736
			&& cd.spriteFollowRect[3] == 600 && cd.spriteFollowLag == 0.8, "the follow rect read");
		check(StackFormat.keptCount(st) == 6, "the later attributes and elements kept as in camera2d: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("followRect=\"16,72,736,600\"") && written.contains("<needs>sprites tiles</needs>"), "written back; needs unchanged");
	}

	/** particles.hzb (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §10 stage 4): camera2d.hzb with an emitter (needs particles, a later
	 *  attribute kept); read and written back the same, no particles saved */
	static void particlesSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "particles.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "particles: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.emitters.size() == 1, "the emitter read");
		OEmitter e = cd.emitters.get(0);
		check(e.name.equals("Fire") && e.preset.equals("fire") && e.emitRate == 60 && e.lifeMin == 0.4 && e.lifeMax == 0.9
			&& e.blend.equals("add") && "Ship".equals(e.attachTo) && e.offsetY == 8 && e.seed == 7 && !e.emitting
			&& e.colorStart == 0xFFC83C && e.colorEnd == 0xC82800, "the emitter's properties");
		check(StackFormat.keptCount(st) == 7, "the later attributes and elements kept: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<emitter id=\"6\" name=\"Fire\"") && written.contains("trailGlow=\"soft\"") && written.contains("blend=\"add\"")
			&& written.contains("emitting=\"false\"") && written.contains("<needs>sprites tiles particles</needs>"), "the emitter written back; needs particles");
	}

	/** particles3d.hzb (PARTICLE-3D-SPEC-ja.md §8, §12 stage 1): needs particles3D, known here; the emitter3D node in the card's 3D
	 *  space and its settings read; a later HyperZebra's attribute and a particle shape not known here kept and written back */
	static void particles3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "particles3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "particles3D: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.world3d != null && cd.world3d.scene3d != null, "the card's 3D space read");
		ONode3D fire = cd.world3d.scene3d.find(ONode3D.EMITTER, "Fire", false);
		check(fire != null && fire.parentId == 1, "the emitter3D read, in its parent");
		Emitter3D e = fire.emitter;
		check(e.emitRate == 80 && e.shape.equals("cone") && e.shapeArgs[0] == 30 && e.lifeMin == 0.4 && e.lifeMax == 0.9
			&& e.facing.equals("velocity") && e.blend.equals("add") && e.space.equals("local") && e.seed == 7 && e.preset.equals("fire")
			&& !e.emitting && e.colorStart == 0xFFD25A && e.colorEnd == 0xE62800 && e.particle.equals("circle"), "the emitter's settings");
		check(StackFormat.keptCount(st) == 2, "the later attribute and particle kept: " + StackFormat.keptCount(st));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<node3d kind=\"emitter\" id=\"2\" name=\"Fire\"") && written.contains("glowTrail=\"soft\"") && written.contains("particle=\"lightning\"")
			&& written.contains("emitting=\"false\"") && written.contains("space=\"local\"") && written.contains("<needs>particles3D</needs>"), "the emitter written back; needs particles3D");
		tooNew(session, data, xml.replace("<needs>particles3D</needs>", "<needs>particles3D fluids3D</needs>"), "needs particles3D fluids3D");
	}

	/** The stack's bloom3D and paper3D, the watercolour shader as the default and a model's own (stage 2 of the 3D RPG sample) */
	static void watercolor3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "watercolor3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "watercolor3d: writable here");
		Look3D l = st.look3D;
		check(l.shader == Shaders3D.WATERCOLOR && Shaders3D.params(l.shader, l.shaderParams)[2] == 0.8f, "the default watercolour read: " + l.get("defaultShaderParams"));
		check(l.bloom == 0.6f && l.bloomThreshold == 0.65f && l.bloomRadius == 16 && l.paper == 0.5f && l.paperKind == Post3D.WASHI, "bloom and paper read");
		OCard cd = st.cdCacheList.get(0);
		ONode3D cat = cd.world3d.scene3d.find(ONode3D.MODEL, "Cat", false);
		check(cat.property("shader").equals("watercolor") && cat.property("shaderparams").equals("steps=2,bleed=0.5,edges=1.2,grain=0.6,mottle=0.7,outline=0.01"), "the cat's own: " + cat.property("shaderparams"));
		String written = s(StackXml.snapshot(st));
		check(written.contains("bloom=0.6,0.65,16") && written.contains("paper=0.5,washi") && written.contains("defaultShader=watercolor")
			&& written.contains("shader=\"watercolor\"") && !written.contains("<needs>"), "written back, no needs");
	}

	/** shaders3d.hzb (SHADER-SPEC-ja.md H1): the shaders H1 added (glow on a model, water on another with a dissolve slot, the
	 *  stack's default pixelate) and one this version does not know ("sparkle"); a plain addition (no needs): read, drawn, and
	 *  the unknown one written back as it was */
	static void shaders3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "shaders3d.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "shaders3d: writable here");
		check(st.look3D.shader == Shaders3D.PIXELATE && st.look3D.get("defaultShaderParams").equals("cells=48,levels=5"), "the default pixelate read: " + st.look3D.get("defaultShaderParams"));
		OCard cd = st.cdCacheList.get(0);
		ONode3D lantern = cd.world3d.scene3d.find(ONode3D.MODEL, "Lantern", false);
		ONode3D pond = cd.world3d.scene3d.find(ONode3D.MODEL, "Pond", false);
		ONode3D statue = cd.world3d.scene3d.find(ONode3D.MODEL, "Statue", false);
		check(lantern.property("shader").equals("glow") && lantern.property("shaderparams").equals("strength=2,edge=3,speed=0.5"), "the lantern's glow: " + lantern.property("shaderparams"));
		check(pond.property("shader").equals("water") && pond.property("shaderparams").startsWith("scale=8,speed=0.3,strength=0.7,opacity=0.6"), "the pond's water: " + pond.property("shaderparams"));
		OMaterial3D slot = pond.materials.get(0);
		check(slot != null && slot.property("shader").equals("dissolve") && slot.property("shaderparams").startsWith("progress=0.25,scale=10,edge=0.05"), "the pond's slot: " + (slot == null ? "none" : slot.property("shaderparams")));
		check(statue.property("shader").equals("sparkle") && statue.shaders.drawnId(st) == Shaders3D.INHERIT,
			"an unknown shader: its name read back (H2), drawn as none chosen");
		String written = s(StackXml.snapshot(st));
		check(written.contains("shader=\"glow\" shaderParams=\"2,3,0.5\"") && written.contains("shader=\"water\"") && written.contains("shader=\"dissolve\"")
			&& written.contains("defaultShader=pixelate") && !written.contains("<needs>"), "written back, no needs");
		check(written.contains("shader=\"sparkle\" shaderParams=\"speed=2,amount=0.4\" shaderColor=\"#FF112233\""), "the unknown shader written back as it was");
	}

	/** stack-shaders3d.hzb (SHADER-SPEC-ja.md H2): the stack's own shaders - "pulse" (its text and graph; the Orb chose it with
	 *  speed=3), "rings" (a later version's text this one can't read: drawn from its saved graph; an attribute and an element it
	 *  does not know), "sparkle" (neither its text nor a graph: kept with its error; the Statue that chose it drawn as none
	 *  chosen); a plain addition (no needs): read, and written back with all of it */
	static void stackShaders3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "stack-shaders3d.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "stack-shaders3d: writable here");
		StackShaders3D own = StackShaders3D.peek(st);
		check(own != null && own.entries().size() == 3, "three stack shaders read");
		StackShaders3D.Entry pulse = own.get("pulse"), rings = own.get("rings"), sparkle = own.get("sparkle");
		check(pulse.graph() != null && pulse.error == null && pulse.graph().params.size() == 2, "pulse made from its text");
		check(rings.graph() != null && rings.error != null && rings.error.startsWith("line 3:"), "rings drawn from its saved graph: " + rings.error);
		check(sparkle.graph() == null && sparkle.error != null, "sparkle kept with its error: " + sparkle.error);
		OCard cd = st.cdCacheList.get(0);
		ONode3D orb = cd.world3d.scene3d.find(ONode3D.MODEL, "Orb", false), disc = cd.world3d.scene3d.find(ONode3D.MODEL, "Disc", false),
			statue = cd.world3d.scene3d.find(ONode3D.MODEL, "Statue", false);
		check(orb.property("shader").equals("pulse") && orb.property("shaderparams").equals("speed=3") && orb.property("shadercolor").equals("255,32,16")
			&& orb.shaders.drawnId(st) == pulse.id(), "the orb's pulse: " + orb.property("shaderparams"));
		OMaterial3D slot = disc.materials.get(0);
		check(slot != null && slot.property("shader").equals("rings") && slot.property("shaderparams").equals("count=20") && slot.shaders.drawnId(st) == rings.id(),
			"the disc's slot: rings");
		check(statue.property("shader").equals("sparkle") && statue.shaders.drawnId(st) == Shaders3D.INHERIT, "the statue's sparkle drawn as none chosen");
		check(Scene3DWorld.of(cd, false).scene() != null, "the scene made");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		String written = s(StackXml.snapshot(st));
		for (String keep : new String[] {"<shader3d name=\"pulse\" version=\"1\">", "author=\"later\"", "<preview size=\"64\">rings.png</preview>",
				"  wobble 0.2", "<shader3d name=\"sparkle\" version=\"3\">", "starfield(uv, speed)", "shader=\"pulse\" shaderParams=\"speed=3\"",
				"shader=\"rings\" shaderParams=\"count=20\"", "shader=\"sparkle\" shaderParams=\"speed=2,amount=0.4\""})
			check(written.contains(keep), "written back: " + keep);
		int at = xml.indexOf("<shader3d name=\"rings\""), wat = written.indexOf("<shader3d name=\"rings\"");
		String graphIn = xml.substring(xml.indexOf("<graph>", at), xml.indexOf("</graph>", at)), graphOut = written.substring(written.indexOf("<graph>", wat), written.indexOf("</graph>", wat));
		check(graphIn.equals(graphOut), "rings' graph written back as it was");
		check(!written.contains("<needs>"), "no needs");
	}

	/** key-light3d.hzb (SHADER-SPEC-ja.md §13, H4): the stack's default cel (the built-in that lights itself from the key light)
	 *  and its parameters, a model's and a material slot's own cel, and the stack's own "sunlit" that reads lightDirection,
	 *  lightColor, lightShadow and ambientLight (its text and graph); a plain addition (no needs): an older reader keeps the
	 *  names it does not know and the shader it cannot read, and draws them as none chosen */
	static void keyLight3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "key-light3d.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "key-light3d: writable here");
		check(st.look3D.shader == Shaders3D.CEL && Shaders3D.params(Shaders3D.CEL, st.look3D.shaderParams)[0] == 0.25f
			&& Shaders3D.params(Shaders3D.CEL, st.look3D.shaderParams)[3] == 0.5f, "the default cel read: " + st.look3D.get("defaultShaderParams"));
		StackShaders3D own = StackShaders3D.peek(st);
		StackShaders3D.Entry sunlit = own == null ? null : own.get("sunlit");
		check(sunlit != null && sunlit.graph() != null && sunlit.error == null && sunlit.graph().readsLight(), "sunlit made from its text, reading the key light");
		OCard cd = st.cdCacheList.get(0);
		ONode3D hero = cd.world3d.scene3d.find(ONode3D.MODEL, "Hero", false), lamp = cd.world3d.scene3d.find(ONode3D.MODEL, "Lamp", false),
			crate = cd.world3d.scene3d.find(ONode3D.MODEL, "Crate", false), floor = cd.world3d.scene3d.find(ONode3D.MODEL, "Floor", false);
		check(hero.property("shader").equals("cel") && hero.shaders.drawnId(st) == Shaders3D.CEL
			&& hero.property("shaderparams").equals("border=0.1,border2=-0.4,blur=0.02,rim=0.5,rimWidth=3,outline=0.004")
			&& hero.property("shadercolor").equals("200,160,180"), "the hero's cel: " + hero.property("shaderparams") + " " + hero.property("shadercolor"));
		check(hero.toonOutline().equals("0.004, 25,25,35") && floor.toonOutline().equals("0.006, 25,25,35"), "cel's outline parameter outlines the model: "
			+ hero.toonOutline() + " / " + floor.toonOutline());
		check(lamp.shaders.drawnId(st) == sunlit.id(), "the lamp's sunlit");
		OMaterial3D slot = crate.materials.get(0);
		check(slot != null && slot.property("shader").equals("cel") && slot.shaders.drawnId(st) == Shaders3D.CEL, "the crate's slot: cel");
		check(Scene3DWorld.of(cd, false).scene() != null, "the scene made");
		String written = s(StackXml.snapshot(st));
		for (String keep : new String[] {"defaultShader=cel", "shader=\"cel\" shaderParams=\"0.1,-0.4,0.02,0.5,3,0.004\" shaderColor=\"#FFC8A0B4\"",
				"shader=\"sunlit\" shaderColor=\"#FFFFB080\"", "<shader3d name=\"sunlit\" version=\"1\">", "dot(worldNormal, lightDirection) * lightShadow"})
			check(written.contains(keep), "written back: " + keep);
		check(!written.contains("<needs>"), "no needs");
	}

	/** cooldown.hzb (3D-RPG-SAMPLE-SPEC-ja.md §4.5, N5): format-11 with a card button's <cooldown> (seconds); a plain addition
	 *  (no needs): read and written back (a button keeps elements it does not know: XmlKeep) */
	static void cooldownSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "cooldown.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "cooldown: writable here");
		OButton b = null;
		for (OButton x : st.cdCacheList.get(0).btnList) if (x.id == 1) b = x;
		check(b != null && b.cooldown == 2.5 && !b.coolingDown(), "the cooldown read: " + (b == null ? "no button" : b.cooldown));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<cooldown>2.5</cooldown>") && !written.contains("<needs>"), "written back, no needs");
	}

	/** text-outline.hzb (decided 2026-12-11, GODOT-INTEROP-SPEC-ja.md §17): format-11 with an outline round the letters of
	 *  card field 2 (textOutlineWidth 2.5, textOutlineColor orange); a plain addition, no needs (an older reader draws the
	 *  letters without it and keeps the elements: XmlKeep) */
	static void textOutlineSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "text-outline.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "text outline: writable here");
		OField f = null;
		for (OField x : st.cdCacheList.get(0).fldList) if (x.id == 2) f = x;
		check(f != null && f.textOutlineWidth == 2.5f && f.textOutlineColor.getRGB() == 0xFFFF8000, "the outline read: " + (f == null ? "no field" : f.textOutlineWidth + " " + f.textOutlineColor));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<textOutlineWidth>2.5</textOutlineWidth>") && written.contains("<textOutlineColor>#FFFF8000</textOutlineColor>")
			&& !written.contains("<needs>"), "written back, no needs");
		OField back = null;
		for (OField x : open(session, data, written).cdCacheList.get(0).fldList) if (x.id == 2) back = x;
		check(back != null && back.textOutlineWidth == 2.5f && back.textOutlineColor.equals(f.textOutlineColor), "read back the same");
	}

	/** godot-kept.hzb (GODOT-INTEROP-SPEC-ja.md §9.3, G5): format-11 with the stack's <godotKept> (the author's Godot files the
	 *  stack keeps: a script on a button's node, a shader, one only named, one of a later HyperZebra with an attribute and an
	 *  element) and their bytes in the folder godot/; a plain addition (no needs): kept as it is (XmlKeep), and an export for
	 *  Godot puts the files back where they were and the script back on the button's node */
	static void godotKeptSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "godot-kept.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.tooNew == null, "godot-kept: writable here");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<godotKept>") && written.contains("path=\"ui/run_test_plus.gd\" node=\"card 1447 button 1\"")
			&& written.contains("own=\"false\"") && written.contains("kind=\"later\"") && written.contains("<later") && !written.contains("<needs>"),
			"godotKept written back as it was, no needs");
		Path out = Files.createTempDirectory("hz-godot-kept");
		try {
			GodotExport.Written w = GodotExport.export(data, out.resolve("p").toFile(), false);
			Path p = out.resolve("p");
			check(Arrays.equals(Files.readAllBytes(p.resolve("ui/run_test_plus.gd")), Files.readAllBytes(data.toPath().resolve("godot/ui/run_test_plus.gd")))
				&& Arrays.equals(Files.readAllBytes(p.resolve("shaders/glow.gdshader")), Files.readAllBytes(data.toPath().resolve("godot/shaders/glow.gdshader"))),
				"the kept files back in their places, as they were");
			check(!Files.exists(p.resolve("addons/other")) && !Files.exists(p.resolve("godot")), "only kept files, nothing named only");
			String card = s(Files.readAllBytes(p.resolve("stack/cards/1447/card.tscn")));
			check(card.contains("path=\"res://ui/run_test_plus.gd\""), "the author's script on the button's node again");
			String issues = w.result.issues.toString();
			check(issues.contains("only the name of addons/other/plugin.gd") && issues.contains("later/thing.gd is not in the stack's folder"), "reported: " + issues);
		} finally {
			try (var walk = Files.walk(out)) { walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete()); }
		}
	}

	/** walk3d.hzb (3D-RPG-SAMPLE-SPEC-ja.md §4.1-4.2): format-11 with a walkable floor, an obstacle and a walker's settings on
	 *  the card's 3D models; a plain addition (no needs): read and written back (a node3d keeps no attribute it does not know:
	 *  an older HyperZebra reads these as plain models and writes them without them) */
	static void walk3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "walk3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "walk3d: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.world3d != null && cd.world3d.scene3d != null, "the card's 3D space read");
		ONode3D ground = cd.world3d.scene3d.find(ONode3D.MODEL, "Ground", false), rock = cd.world3d.scene3d.find(ONode3D.MODEL, "Rock", false),
			boy = cd.world3d.scene3d.find(ONode3D.MODEL, "Boy", false);
		check(ground.walkable && !ground.obstacle && rock.obstacle && !rock.walkable, "walkable and obstacle read");
		check(boy.walkSpeed == 2.5f && boy.turnSpeed == 360 && boy.walkRadius == 0.25f && boy.walkStride == 0.8f
			&& boy.walkAnimation.equals("walk") && boy.idleAnimation.equals("idle") && boy.animationBlend == 0.2f, "the walker's settings read");
		check(ground.walkSpeed == 1.4f && ground.turnSpeed == 540 && ground.walkRadius == 0.3f && ground.animationBlend == 0, "the defaults");
		String written = s(StackXml.snapshot(st));
		check(written.contains("walkable=\"true\"") && written.contains("obstacle=\"true\"") && written.contains("walkSpeed=\"2.5\"")
			&& written.contains("walkAnimation=\"walk\"") && written.contains("animationBlend=\"0.2\"") && written.contains("walkStride=\"0.8\"")
			&& !written.contains("<needs>"), "written back, no needs");
	}

	/** follow3d.hzb (FOLLOW-CAMERA-3D-SPEC-ja.md §6): walk3d.hzb with a camera3D that follows the boy - each follow… property
	 *  not as a new camera has it - and an attribute and an element of a later HyperZebra in its node3d; a plain addition (no
	 *  needs): read and written back, the later ones kept as they were (an older HyperZebra leaves the camera where it was saved) */
	static void follow3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "follow3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "follow3d: writable here");
		OCard cd = st.cdCacheList.get(0);
		ONode3D eye = cd.world3d.scene3d.find(ONode3D.CAMERA, "Eye", false);
		check(eye != null && eye.followTarget.equals("Boy") && eye.followDistance == 6 && eye.followPitch == 30 && eye.followYaw == 15
			&& java.util.Arrays.equals(eye.followOffset, new float[]{0.5f, 1.4f, 0}) && eye.followBehind == FollowView3D.MOVING
			&& java.util.Arrays.equals(eye.followLag, new float[]{0.9f, 0.97f}) && eye.followTurnLag == 0.93f && eye.followLookAhead == 0.25f
			&& eye.followDeadzone == 0.4f && ONode3D.boundsText(eye.followBounds).equals("-3,,-3,3,,3"), "the follow settings read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("followTarget=\"Boy\" followDistance=\"6\" followPitch=\"30\" followYaw=\"15\" followOffset=\"0.5,1.4,0\" followBehind=\"moving\""
			+ " followLag=\"0.9,0.97\" followTurnLag=\"0.93\" followLookAhead=\"0.25\" followDeadzone=\"0.4\" followBounds=\"-3,,-3,3,,3\"")
			&& !written.contains("<needs>"), "written back, no needs");
		check(written.contains("laterLens=\"anamorphic\"") && written.replaceAll("\\s+<", "<").contains("<laterRig arm=\"spring\"><stiffness>4</stiffness></laterRig>"), "a later version's attribute and element kept");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "walk3d.hzb"), s(Files.readAllBytes(new File(formats, "walk3d.hzb/_stack.xml").toPath())))));
		check(!plain.contains("follow"), "one without them is written as before");
	}

	/** follow3d-walls.hzb (FOLLOW-CAMERA-3D-SPEC-ja.md §3.1, §3.3, §4.2): follow3d.hzb with stage 2's properties - the camera
	 *  comes in before walls and the player turns it (followTurnSpeed -120,90), the rock is never a wall, a small post always
	 *  is, the boy turns the way he walks; a plain addition (no needs): read and written back (an older HyperZebra keeps the
	 *  camera at its distance, the player cannot turn it, the boy does not turn) */
	static void follow3DWallsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "follow3d-walls.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "follow3d-walls: writable here");
		ONode3D eye = st.cdCacheList.get(0).world3d.scene3d.find(ONode3D.CAMERA, "Eye", false);
		ONode3D rock = st.cdCacheList.get(0).world3d.scene3d.find(ONode3D.MODEL, "Rock", false);
		ONode3D post = st.cdCacheList.get(0).world3d.scene3d.find(ONode3D.MODEL, "Post", false);
		ONode3D boy = st.cdCacheList.get(0).world3d.scene3d.find(ONode3D.MODEL, "Boy", false);
		check(eye != null && eye.followAvoid && eye.followControl && java.util.Arrays.equals(eye.followTurnSpeed, new float[]{-120, 90})
			&& eye.followTarget.equals("Boy") && eye.followDistance == 6, "the camera's settings read");
		check(rock.blocksCamera == ONode3D.BLOCKS_NO && post.blocksCamera == ONode3D.BLOCKS_YES && boy.blocksCamera == ONode3D.BLOCKS_AUTO
			&& boy.turnToWalk && !rock.turnToWalk, "the models' settings read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("followBounds=\"-3,,-3,3,,3\" followAvoid=\"true\" followControl=\"true\" followTurnSpeed=\"-120,90\"")
			&& written.contains("obstacle=\"true\" blocksCamera=\"false\"") && written.contains("blocksCamera=\"true\"")
			&& written.contains("walkStride=\"0.8\" turnToWalk=\"true\" walkAnimation") && !written.contains("<needs>"), "written back, no needs");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "follow3d.hzb"), s(Files.readAllBytes(new File(formats, "follow3d.hzb/_stack.xml").toPath())))));
		check(!plain.contains("followAvoid") && !plain.contains("followControl") && !plain.contains("followTurnSpeed") && !plain.contains("blocksCamera")
			&& !plain.contains("turnToWalk"), "one without them is written as before");
	}

	/** follow3d-group.hzb (FOLLOW-CAMERA-3D-SPEC-ja.md §3.6, §6): follow3d-walls.hzb whose camera follows two (followTarget the
	 *  first, followTarget2 the second: an older HyperZebra follows the first and keeps the other as it was) as far as 12 m
	 *  (followDistanceMax); a plain addition (no needs): read and written back once each */
	static void follow3DGroupSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "follow3d-group.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "follow3d-group: writable here");
		ONode3D eye = st.cdCacheList.get(0).world3d.scene3d.find(ONode3D.CAMERA, "Eye", false);
		check(eye != null && eye.followTarget.equals("Boy\nPost") && eye.followDistance == 6 && eye.followDistanceMax == 12 && eye.keptAttrs == null,
			"two to follow and the furthest read (not kept as unknown)");
		String written = s(StackXml.snapshot(st));
		check(written.contains("followTarget=\"Boy\" followTarget2=\"Post\" followDistance=\"6\" followDistanceMax=\"12\"")
			&& written.indexOf("followTarget2") == written.lastIndexOf("followTarget2") && !written.contains("<needs>"), "written back once, no needs");
		String plain = s(StackXml.snapshot(open(session, new File(formats, "follow3d-walls.hzb"), s(Files.readAllBytes(new File(formats, "follow3d-walls.hzb/_stack.xml").toPath())))));
		check(!plain.contains("followTarget2") && !plain.contains("followDistanceMax"), "one following one is written as before");
	}

	/** spatial3d.hzb (VR-SPEC-ja.md §9): format-11 with a spatial photo's board in the card's 3D space - a model's texture the
	 *  left eye's picture and its rightTexture the right eye's, both in assets/3d - and a material3d slot with the same; a
	 *  plain addition (no needs): read and written back (an older HyperZebra shows the left picture to both eyes and writes
	 *  the node without rightTexture) */
	static void spatial3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "spatial3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "spatial3d: writable here");
		OCard cd = st.cdCacheList.get(0);
		check(cd.world3d != null && cd.world3d.scene3d != null, "the card's 3D space read");
		ONode3D photo = cd.world3d.scene3d.find(ONode3D.MODEL, "Photo", false), frame = cd.world3d.scene3d.find(ONode3D.MODEL, "Frame", false);
		String left = "assets/3d/e5ab49b9d4142aa3fa41faeafa640ef3a35ae0e4d03f34dfc32904e6014640a7.jpg", right = "assets/3d/43f15de85eb5b51ffd05fcca92d51bb745c41c721807ce7743b2b055165b7505.jpg";
		check(photo != null && photo.texture.equals(left) && photo.rightTexture.equals(right) && photo.unlit, "the board's two pictures read");
		OMaterial3D slot = frame == null ? null : frame.materials.get(0); // (slot="1": the first, 0 here)
		check(slot != null && left.equals(slot.texture) && right.equals(slot.rightTexture), "the material slot's two pictures read");
		// the right eye's picture is in the scene drawn: blue, the left red
		int seen = 0;
		for (Render3DScene.Node n : cd.world3d.scene3d.scene().nodes) {
			if (n.mesh == null) continue;
			Render3DScene.Material m = n.material(0);
			if (m.rightTexture == null) continue;
			seen++;
			check((m.rightTexture.argb[0] & 0xff) > 200 && ((m.rightTexture.argb[0] >> 16) & 0xff) < 60 && ((m.baseTexture.argb[0] >> 16) & 0xff) > 200, "blue for the right eye, red for the left");
		}
		check(seen == 2, "both models have a right eye's picture: " + seen);
		String written = s(StackXml.snapshot(st));
		check(written.contains("rightTexture=\"" + right + "\"") && written.indexOf("rightTexture=") != written.lastIndexOf("rightTexture=") && !written.contains("<needs>"), "written back, no needs");
	}

	/** spatial-video3d.hzb (VR-SPEC-ja.md §9.6): a spatial video's board (its MP4 a VIDE resource, side by side, not looping,
	 *  at 30%) and a box with the same MP4 as one picture, not playing; a plain addition: read and written back */
	static void spatialVideo3DSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "spatial-video3d.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "spatial-video3d: writable here");
		check(st.rsrc.getFileName1(16000, "VIDE") != null, "its MP4 a VIDE resource");
		OCard cd = st.cdCacheList.get(0);
		ONode3D clip = cd.world3d.scene3d.find(ONode3D.MODEL, "Clip", false), screen = cd.world3d.scene3d.find(ONode3D.MODEL, "Screen", false);
		check(clip != null && clip.video == 16000 && clip.videoSideBySide && clip.videoPlaying && !clip.videoLoop && clip.videoVolume == 30
			&& clip.videoInfo != null && clip.videoInfo[0] == 64 && clip.videoInfo[1] == 24 && clip.videoInfo[2] == 1000 && clip.videoInfo[3] == 0, "the board's video read");
		check(!clip.rightTexture.isEmpty() && !clip.texture.isEmpty(), "its poster's two pictures read");
		check(screen != null && screen.video == 16000 && !screen.videoSideBySide && !screen.videoPlaying && screen.videoLoop && screen.videoVolume == 100 && screen.videoInfo == null,
			"the box's video read (its size not saved: read from the MP4 when it plays)");
		long[] own = Scene3DVideo.mp4Info(Files.readAllBytes(new File(data, "VIDE_16000.mp4").toPath()));
		check(own != null && own[0] == 64 && own[1] == 24 && own[3] == 0, "the MP4's own boxes give its size: " + java.util.Arrays.toString(own));
		check(!StackFormat.needsToWrite(st).contains("video"), "a plain addition: no needs");
		String written = s(StackXml.snapshot(st));
		check(written.contains("video=\"16000\" videoInfo=\"64,24,1000,0\" videoLayout=\"sideBySide\" videoLoop=\"false\" videoVolume=\"30\"")
			&& written.split("video=\"16000\"", -1).length == 3 && written.contains("videoPlaying=\"false\"") && !written.contains("<needs>"), "written back, no needs");
	}

	/** ruby.hzb (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §10 stage 5): format-11 with rubies on a card field (its <rubies> and
	 *  <ruby> in the card's <content>) and its typewriter settings; a plain addition (no needs): read and written back */
	static void rubySample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "ruby.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "ruby: writable here");
		OCard cd = st.cdCacheList.get(0);
		OField f = null;
		for (OField x : cd.fldList) if (x.id == 2) f = x;
		check(f != null && f.rubyList != null && f.rubyList.size() == 2, "the rubies read");
		check(Ruby.toNotation(f.getText(), f.rubyList).startsWith("日本語《にほんご》の入力《にゅうりょく》テスト"), "the rubies over the text: " + Ruby.toNotation(f.getText(), f.rubyList));
		check(f.revealSpeed == 20 && f.revealPause.equals("。=0.5,、=0.2") && f.revealSound.equals("Click"), "the typewriter's settings read");
		check(!StackFormat.needsToWrite(st).contains("ruby"), "a plain addition: no needs");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<ruby start=\"0\" length=\"3\">にほんご</ruby>") && written.contains("<ruby start=\"4\" length=\"2\">にゅうりょく</ruby>")
			&& written.contains("<revealSpeed>20</revealSpeed>") && written.contains("<revealSound>Click</revealSound>"), "written back");
	}

	/** input-actions.hzb (INPUT-TOUCH-PWA-SPEC-ja.md §6): the stack's own action names, read and written back as they are (an
	 *  addition an older reader may ignore: it has no words that read them) */
	static void actionsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "input-actions.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.actions.equals("jump: space, pad 1, touch, \"Jump\"\nmove x: left right, pad x\nok: return"), "the actions read: " + st.actions);
		String written = s(StackXml.snapshot(st));
		check(written.contains("<actions>jump: space, pad 1, touch, &quot;Jump&quot;\nmove x: left right, pad x\nok: return</actions>")
			|| written.contains("<actions>jump: space, pad 1, touch, \"Jump\"\nmove x: left right, pad x\nok: return</actions>"), "written back");
	}

	/** touch-controls.hzb (INPUT-TOUCH-PWA-SPEC-ja.md §6): input-actions.hzb with the stack's touch controls and feedback and a
	 *  card's own touch controls, read and written back (additions an older reader may ignore: no touch controls) */
	static void touchSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "touch-controls.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		OCard cd = st.cdCacheList.get(0);
		check(st.touchControls.equals("jump, move") && !st.touchFeedback && "none".equals(cd.touchControls), "the touch controls read: " + st.touchControls + " / " + cd.touchControls);
		String written = s(StackXml.snapshot(st));
		check(written.contains("<touchControls>jump, move</touchControls>") && written.contains("<touchFeedback>false</touchFeedback>")
			&& written.contains("<touchControls>none</touchControls>"), "written back");
	}

	/** web-app.hzb (INPUT-TOUCH-PWA-SPEC-ja.md §5.4): the stack's orientation and webDisplay for its web export as an app, read and
	 *  written back (additions an older reader may ignore: the export as before) */
	static void webAppSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "web-app.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.orientation.equals("landscape") && st.webDisplay.equals("standalone"), "orientation and webDisplay read: " + st.orientation + " / " + st.webDisplay);
		String written = s(StackXml.snapshot(st));
		check(written.contains("<orientation>landscape</orientation>") && written.contains("<webDisplay>standalone</webDisplay>"), "written back");
	}

	/** save-data.hzb (SAVE-INSPECT-SPEC-ja.md §6): the stack's saveId, saveVersion and keepChanges, read and written back
	 *  (additions an older reader may ignore: it has no save data words, and it keeps the stack's changes as before) */
	static void saveDataSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "save-data.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.saveId.equals("mygame-2026") && st.saveVersion == 3 && !st.keepChanges, "saveId, saveVersion, keepChanges read");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<saveId>mygame-2026</saveId>") && written.contains("<saveVersion>3</saveVersion>") && written.contains("<keepChanges>false</keepChanges>"), "written back");
	}

	/** show-stats.hzb (SAVE-INSPECT-SPEC-ja.md §4.3): the stack's showStats, read and written back (an addition an older reader
	 *  may ignore: it draws no numbers over the card) */
	static void showStatsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "show-stats.hzb");
		OStack st = open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
		check(st.showStats, "showStats read");
		check(s(StackXml.snapshot(st)).contains("<showStats>true</showStats>"), "written back");
		st.showStats = false;
		check(!s(StackXml.snapshot(st)).contains("showStats"), "not written when false");
	}

	/** big-timeline.hzb (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.1): needs bigTimelines, known here; a stack timeline with 2050 motions,
	 *  more than an older HyperZebra reads (Show.OLD_MAX_MOTIONS), all read and written back. The need is written only when a
	 *  stack or card timeline has more than that. */
	static void bigTimelineSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "big-timeline.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "bigTimelines: writable here");
		check(st.shows.size() == 1 && st.shows.get(0).motions().size() == 2050 && st.shows.get(0).big(),
			"all 2050 motions read: " + (st.shows.isEmpty() ? 0 : st.shows.get(0).motions().size()));
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>bigTimelines</needs>") && written.split("<motion card=", -1).length - 1 == 2050, "written back; needs bigTimelines");
		tooNew(session, data, xml.replace("<needs>bigTimelines</needs>", "<needs>bigTimelines hugeTimelines</needs>"), "needs bigTimelines hugeTimelines");

		File plainData = new File(formats, "format-11.hzb");
		OStack plain = open(session, plainData, s(Files.readAllBytes(new File(plainData, "_stack.xml").toPath())));
		int card = plain.cdCacheList.get(0).id;
		plain.shows = java.util.List.of(lyrics(true, card, Show.OLD_MAX_MOTIONS));
		check(!s(StackXml.snapshot(plain)).contains("bigTimelines"), "2048 motions: no need written");
		plain.shows = java.util.List.of(lyrics(true, card, Show.OLD_MAX_MOTIONS + 1));
		check(s(StackXml.snapshot(plain)).contains("<needs>bigTimelines</needs>"), "2049 motions: needs bigTimelines");
		plain.shows = java.util.List.of();
		plain.cdCacheList.get(0).shows = java.util.List.of(lyrics(false, 0, Show.OLD_MAX_MOTIONS + 1));
		check(s(StackXml.snapshot(plain)).contains("<needs>bigTimelines</needs>"), "a card timeline of 2049 motions: needs bigTimelines");
		boolean refused = false;
		try { lyrics(true, card, Show.MAX_MOTIONS + 1); } catch (IllegalArgumentException e) { refused = true; }
		check(refused && lyrics(true, card, Show.MAX_MOTIONS).motions().size() == Show.MAX_MOTIONS, "up to " + Show.MAX_MOTIONS + " motions a timeline");
	}
	/** A stack timeline with a tempo and named lines (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2): read, written back with its need. */
	static void timelineMusicSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "timeline-music.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "timelineMusic: writable here");
		Show.Def show = st.shows.isEmpty() ? null : st.shows.get(0);
		check(show != null && show.tempo().size() == 2 && show.tempo().get(1).ms() == 8000 && show.tempo().get(1).bpm() == 90 && show.tempo().get(1).beats() == 3,
			"the tempo and its change: " + (show == null ? null : show.tempo()));
		check(show != null && show.trackNames().equals(java.util.List.of("backing", "vocal", "harmony")), "three named lines: " + (show == null ? null : show.trackNames()));
		Show.Sound harmony = show == null ? null : show.sounds().get(2);
		check(harmony != null && harmony.volume() == 60 && harmony.pan() == 40 && harmony.fadeIn() == 250 && harmony.fadeOut() == 1000 && harmony.at() == 4000,
			"a line's volume, pan and fades: " + harmony);
		check(show != null && show.music() && show.beat(8000) != null, "a timeline of music, with beats");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>timelineMusic</needs>") && written.contains("<tempo ms=\"8000\" bpm=\"90\" beats=\"3\">")
			&& written.contains("name=\"harmony\" volume=\"60\" pan=\"40\" fadeIn=\"250\" fadeOut=\"1000\""), "written back; needs timelineMusic");
		tooNew(session, data, xml.replace("<needs>timelineMusic</needs>", "<needs>timelineMusic laterMusic</needs>"), "needs timelineMusic laterMusic");
		// (a need read is kept) a stack of format 11: plain sounds and no tempo need nothing, a tempo or a line's volume does
		OStack plain = plainSample(session, formats);
		plain.shows = java.util.List.of(show.withTempo(java.util.List.of()).withItems(null,
			java.util.List.of(new Show.Sound(Show.WAV, 1001, 0, 12000)), show.motions(), show.cuts(), show.markers()));
		check(!s(StackXml.snapshot(plain)).contains("timelineMusic"), "plain sounds without a tempo: no need written");
		plain.shows = java.util.List.of(plain.shows.get(0).withTempo(show.tempo()));
		check(s(StackXml.snapshot(plain)).contains("<needs>timelineMusic</needs>"), "a tempo: needs timelineMusic");
		plain.shows = java.util.List.of(show.withTempo(java.util.List.of()).withItems(null,
			java.util.List.of(new Show.Sound(Show.WAV, 1001, 0, 12000).mixed("", 50, 0, 0, 0)), show.motions(), show.cuts(), show.markers()));
		check(s(StackXml.snapshot(plain)).contains("<needs>timelineMusic</needs>"), "a sound at half volume: needs timelineMusic");
	}

	/** A card timeline of the values added in December 2026 and the overshoot curve (§4.2): read, written back with its need. */
	static void timelineValuesSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "timeline-values.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "timelineValues: writable here");
		OCard card = st.cdCacheList.get(0);
		Show.Def show = card.shows.isEmpty() ? null : card.shows.get(0);
		java.util.List<Timeline.Property> props = new java.util.ArrayList<>();
		if (show != null) for (Show.Motion m : show.motions()) props.add(m.track().property());
		check(props.equals(java.util.List.of(Timeline.Property.BRIGHTNESS, Timeline.Property.BLOOM3D, Timeline.Property.TEXT_COLOR, Timeline.Property.BLUR,
			Timeline.Property.SCALE3D, Timeline.Property.TURN3D, Timeline.Property.LIGHT3D, Timeline.Property.LIGHT_COLOR3D)), "all eight motions read: " + props);
		Timeline.Track brightness = show.motions().get(0).track(), turn = show.motions().get(5).track(), colour = show.motions().get(2).track();
		check(brightness.target().equals(Timeline.CARD_TARGET) && brightness.keys().get(0).curve() == Timeline.Curve.OVERSHOOT, "the card's brightness, overshooting");
		check(turn.keys().get(1).z() == 30, "the box's roll: " + turn.keys().get(1));
		check((long) colour.keys().get(1).x() == 0xFFFF0000L, "the text colour: " + colour.keys().get(1));
		check(show.motions().get(6).track().target().type().equals(Timeline.NODE3D), "the lamp is a 3D node");
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>timelineValues</needs>") && written.contains("property=\"LIGHT_COLOR3D\"") && written.contains("curve=\"OVERSHOOT\""),
			"written back; needs timelineValues");
		tooNew(session, data, xml.replace("<needs>timelineValues</needs>", "<needs>timelineValues laterValues</needs>"), "needs timelineValues laterValues");
		// the values an older HyperZebra plays (a 3D node's place too: it keeps the motion and leaves the node still): no need
		// (a need read is kept) a stack of format 11: the values an older HyperZebra plays need nothing (a 3D node's turn too: it
		// keeps the motion and leaves the node still); each added value or the overshoot curve does
		OStack plain = plainSample(session, formats);
		OCard plainCard = plain.cdCacheList.get(0);
		Show.Motion opacity = new Show.Motion(0, new Timeline.Track(new Timeline.Target(0, "field", 2), Timeline.Property.OPACITY,
			java.util.List.of(new Timeline.Key(0, 0, 0, Timeline.Curve.EASE), new Timeline.Key(500, 100, 0, Timeline.Curve.LINEAR))));
		plainCard.shows = java.util.List.of(show.withItems(null, java.util.List.of(), java.util.List.of(show.motions().get(5), opacity), java.util.List.of(), java.util.List.of()));
		check(!s(StackXml.snapshot(plain)).contains("timelineValues"), "a node's turn and a field's opacity: no need written");
		for (int i : new int[] {0, 1, 2, 3, 4, 6, 7}) {
			plainCard.shows = java.util.List.of(show.withItems(null, java.util.List.of(), java.util.List.of(opacity, show.motions().get(i)), java.util.List.of(), java.util.List.of()));
			check(s(StackXml.snapshot(plain)).contains("<needs>timelineValues</needs>"), show.motions().get(i).track().property() + ": needs timelineValues");
		}
		Show.Motion overshoot = new Show.Motion(0, new Timeline.Track(new Timeline.Target(0, "field", 2), Timeline.Property.OPACITY,
			java.util.List.of(new Timeline.Key(0, 0, 0, Timeline.Curve.OVERSHOOT), new Timeline.Key(500, 100, 0, Timeline.Curve.LINEAR))));
		plainCard.shows = java.util.List.of(show.withItems(null, java.util.List.of(), java.util.List.of(overshoot), java.util.List.of(), java.util.List.of()));
		check(s(StackXml.snapshot(plain)).contains("<needs>timelineValues</needs>"), "an opacity overshooting: needs timelineValues");
	}
	/** Screen effects in effects texts, a button added over the card, and a card timeline of screen effect amounts, a button's
	 *  icon and a 3D node's expressions (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.4-4.5): read, written back with their needs. */
	static void screenEffectsSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "screen-effects.hzb");
		String xml = s(Files.readAllBytes(new File(data, "_stack.xml").toPath()));
		OStack st = open(session, data, xml);
		check(st.tooNew == null, "screenEffects: writable here");
		OCard card = st.cdCacheList.get(0);
		check(card.effects.text.equals("glitch 40; rgbShift 6") && card.effects.screenEffects() && card.effects.active(), "the card's effects: " + card.effects.text);
		OShape shape = card.shapeList.get(0);
		check(shape.effects.text.equals("mirror kaleidoscope; vignette 60") && shape.effects.strength == 80, "the shape's effects: " + shape.effects.text);
		OButton button = (OButton) card.partsList.get(0);
		check(button.blendMode == BlendModes.ADD, "the button is added over the card: " + button.blendMode);
		Show.Def show = card.shows.isEmpty() ? null : card.shows.get(0);
		java.util.List<String> read = new java.util.ArrayList<>();
		if (show != null) for (Show.Motion m : show.motions()) read.add(m.track().property() + (m.track().channel() == null ? "" : " " + m.track().channel()));
		check(read.equals(java.util.List.of("GLITCH", "PIXELATE", "RGBSHIFT", "ICON", "EXPRESSION3D aa", "EXPRESSION3D blink")), "all six motions read: " + read);
		if (show != null && show.motions().size() == 6) {
			Timeline.Track icon = show.motions().get(3).track();
			check(icon.at(700_000).x() == 1001 && icon.at(1_000_000).x() == 1002, "the icon is held between keys: " + icon.at(700_000));
			check(show.motions().get(4).track().at(250_000).x() == 50, "aa half open at 250 ms: " + show.motions().get(4).track().at(250_000));
		}
		String written = s(StackXml.snapshot(st));
		check(written.contains("<needs>timelineValues screenEffects</needs>") && written.contains("channel=\"blink\"") && written.contains("property=\"ICON\"")
			&& written.contains(">glitch 40; rgbShift 6</effects>") && written.contains(">mirror kaleidoscope; vignette 60</effects>") && written.contains("<blendingMode> add </blendingMode>"),
			"written back; needs timelineValues screenEffects");
		tooNew(session, data, xml.replace("<needs>timelineValues screenEffects</needs>", "<needs>timelineValues screenEffects laterEffects</needs>"),
			"needs timelineValues screenEffects laterEffects");
		// (a need read is kept) a stack of format 11: the effects an older HyperZebra draws need nothing; a screen effect on the
		// card, a part, a shape, a panel or the stack does
		OStack plain = plainSample(session, formats);
		OCard plainCard = plain.cdCacheList.get(0);
		plainCard.effects = VisualEffects.parse("blur 2; sepia 40", 100);
		check(!s(StackXml.snapshot(plain)).contains("screenEffects"), "blur and sepia: no need written");
		plainCard.effects = VisualEffects.parse("grain 30", 100);
		check(s(StackXml.snapshot(plain)).contains("<needs>screenEffects</needs>"), "grain on the card: needs screenEffects");
		plainCard.effects = VisualEffects.NONE;
		plainCard.partsList.get(0).effects = VisualEffects.parse("pixelate 8", 100);
		check(s(StackXml.snapshot(plain)).contains("<needs>screenEffects</needs>"), "pixelate on a button: needs screenEffects");
		plainCard.partsList.get(0).effects = VisualEffects.NONE;
		plain.effects = VisualEffects.parse("scanlines 50; brightness 110", 100);
		check(s(StackXml.snapshot(plain)).contains("<needs>screenEffects</needs>"), "scan lines on the stack: needs screenEffects");
		plain.effects = VisualEffects.NONE;
		check(!s(StackXml.snapshot(plain)).contains("screenEffects"), "none left: no need written");
		// the effects of a later HyperZebra, which this one cannot read: kept as written (not drawn) and written back
		String later = xml.replace("<effects strength=\"100.0\">glitch 40; rgbShift 6</effects>", "<effects strength=\"50.0\">sparkle 5; blur 2</effects>");
		OStack laterStack = open(session, data, later);
		VisualEffects kept = laterStack.cdCacheList.get(0).effects;
		check(kept.text.equals("sparkle 5; blur 2") && kept.strength == 50 && !kept.active(), "effects not known here: kept, not drawn: " + kept.text);
		check(s(StackXml.snapshot(laterStack)).contains("<effects strength=\"50.0\">sparkle 5; blur 2</effects>"), "effects not known here: written back");
	}
	static OStack plainSample(CliSession session, File formats) throws Exception {
		File data = new File(formats, "format-11.hzb");
		return open(session, data, s(Files.readAllBytes(new File(data, "_stack.xml").toPath())));
	}

	/** A timeline of n opacity motions, each on a field of its own */
	static Show.Def lyrics(boolean stack, int card, int n) {
		java.util.List<Show.Motion> motions = new java.util.ArrayList<>();
		for (int i = 1; i <= n; i++)
			motions.add(new Show.Motion(card, new Timeline.Track(new Timeline.Target(0, "field", i), Timeline.Property.OPACITY,
				java.util.List.of(new Timeline.Key(i, 100, 0, Timeline.Curve.HOLD)))));
		return new Show.Def("Lyrics", stack, Show.Start.MANUAL, null, false, -1, null, java.util.List.of(), motions, java.util.List.of(), java.util.List.of());
	}

	static void tooNew(CliSession session, File data, String xml, String what) throws Exception {
		Path hzb = folder(data, xml);
		byte[] before = Files.readAllBytes(hzb.resolve("_stack.xml"));
		OStack st = session.open(hzb.toFile(), false);
		check(st.tooNew != null && st.cantModify, what + ": opened read-only");
		check(StackFormat.describe(st).contains("read-only"), what + ": hz check says so: " + StackFormat.describe(st));
		st.changed = true;
		st.userEdited = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), what + ": the save does not fail");
		check(Arrays.equals(Files.readAllBytes(hzb.resolve("_stack.xml")), before), what + ": the file is not written");
		st.cantModify = false; // (a script could clear it: the stack is still never written)
		XMLwrite.withoutAutosave(st).saveStackNow();
		check(Arrays.equals(Files.readAllBytes(hzb.resolve("_stack.xml")), before), what + ": not written with cantModify cleared either");
	}

	static Path folder(File data, String xml) throws Exception {
		Path dir = Files.createTempDirectory("hz-format-test-");
		Path hzb = dir.resolve("S.hzb");
		CliSession.copyTree(data.toPath(), hzb);
		Files.write(hzb.resolve("_stack.xml"), xml.getBytes(StandardCharsets.UTF_8));
		return hzb;
	}

	static OStack open(CliSession session, File data, String xml) throws Exception {
		return session.open(folder(data, xml).toFile(), false);
	}
}
