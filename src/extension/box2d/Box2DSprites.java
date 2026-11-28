import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Box2D extension's sprites (Box2Dxt Kit's Sprites & animation module). A sheet is one picture (a PNG beside the stack, an
 * atlas with its TextureAtlas XML, a shape's texture or a button's icon) with named or numbered frame regions; a sprite is a
 * temporary shape (never saved) that shows one frame over its rectangle (OShape.spriteFrame), animated on the card's clock.
 * Frames are cut (and mirrored for b2kSpriteFlipH) once and shared by all the sprites of a sheet.
 *
 * Sprites go with the world (b2kTeardown, leaving the card); sheets go too unless b2kSheetPersist is on.
 */
final class Box2DSprites {
	static final Set<String> COMMANDS = Set.of("b2ksheetload", "b2ksheetloadatlas", "b2ksheetfromimage", "b2ksheetaddframe", "b2ksheetscale",
		"b2ksheetpersist", "b2ksheetswipe", "b2ksheetensureicon", "b2ksheetensureflip", "b2kanimdef", "b2kspritenew", "b2kspritefromgif",
		"b2kspriteplay", "b2kspritestop", "b2kspritesetframe", "b2kspritefps", "b2kspritefliph", "b2kspriteonfinish",
		"b2kspritemoveto", "b2kspritebind", "b2kspriteunbind", "b2kspriteremove");
	static final Set<String> FUNCTIONS = Set.of("b2ksheetframes", "b2ksheethasframe", "b2ksheetframenames", "b2ksheetatlasrows",
		"b2ksheetframesize", "b2ksheetpersists", "b2kspriteanim", "b2kspriteframe", "b2kspriteflipped");

	private final Physics2D p;
	Box2DSprites(Physics2D p) { this.p = p; }

	private static final class Anim { final List<String> frames; final double fps; final boolean loop; Anim(List<String> f, double fps, boolean loop) { frames = f; this.fps = fps; this.loop = loop; } }
	private static final class Sheet {
		BufferedImage source; final Map<String,int[]> regions = new LinkedHashMap<>(); double scale = 1;
		final Map<String,BufferedImage> frames = new HashMap<>(), flipped = new HashMap<>(); final Map<String,Anim> anims = new HashMap<>();
		String key; // where it came from (a reload of the same is nothing to do)
	}
	private static final class Sprite {
		final OShape shape; Sheet sheet; String frame; String animName; Anim anim; long startUs = -1; Double fps; boolean flipped;
		String finish; OObject bound; double dx, dy;
		Sprite(OShape shape) { this.shape = shape; }
	}
	private final Map<String,Sheet> sheets = new HashMap<>();
	private final Map<OObject,Sprite> sprites = new IdentityHashMap<>();
	/** Presentation centres in world pixels, keyed by the part. */
	private final Map<OObject,double[]> placed = new IdentityHashMap<>();
	private boolean persist;
	private long nowUs;

	double[] placed(OObject part) { return placed.get(part); }
	/** The world ended (all: b2kTeardown, the card left) or b2kClear */
	void clear(boolean all) {
		for (Sprite s : new ArrayList<>(sprites.values())) if (p.isMade(s.shape)) p.removeMade(s.shape);
		sprites.clear();
		placed.clear();
		if (all && !persist) sheets.clear();
	}
	void forget(OObject part) { sprites.remove(part); placed.remove(part); }

	/** Once a frame: animations advance on the card's clock, bound sprites follow their part */
	void tick(long us) {
		nowUs = us;
		for (Sprite s : new ArrayList<>(sprites.values())) {
			if (s.anim != null && !s.anim.frames.isEmpty()) {
				if (s.startUs < 0) s.startUs = us;
				double fps = s.fps != null ? s.fps : s.anim.fps;
				int n = s.anim.frames.size();
				int i = fps <= 0 ? 0 : (int) Math.floor((us - s.startUs) / 1e6 * fps);
				if (!s.anim.loop && i >= n) {
					String name = s.animName;
					show(s, s.anim.frames.get(n - 1));
					s.anim = null; s.animName = null;
					if (s.finish != null && !s.finish.isEmpty()) p.send(s.finish, p.frameTarget, false, s.shape.getLongId(), name);
				} else show(s, s.anim.frames.get(Math.floorMod(i, n)));
			}
			if (s.bound != null) {
				double[] c = centre(s.bound);
				if (c != null) place(s.shape, c[0] + s.dx, c[1] + s.dy);
			}
		}
	}
	private double[] centre(OObject part) {
		Physics2D.Body b = p.bodies.get(part);
		if (b != null) return new double[]{p.screenX(b.x), p.screenY(b.y)};
		double[] at = placed.get(part);
		return at != null ? at : new double[]{part.left + part.width / 2.0, part.top + part.height / 2.0};
	}
	/** Places the part in world pixels and keeps its model rectangle aligned with its view. */
	private void place(OObject part, double x, double y) {
		Physics2D.Body b = p.bodies.get(part);
		if (b != null) { p.moveTo(b, x, y, Math.toDegrees(b.angle)); return; }
		// The renderer applies the pose from the model rectangle even while the same cel stays on screen.
		double[] centre = placed.computeIfAbsent(part, ignored -> new double[2]);
		centre[0] = x;
		centre[1] = y;
	}

	private void show(Sprite s, String frame) {
		if (frame == null) return;
		String key = s.sheet.regions.containsKey(frame) ? frame : null;
		if (key == null) return;
		if (key.equals(s.frame) && s.shape.spriteFrame != null && (s.flipped == (s.shape.spriteFrame == s.sheet.flipped.get(key)))) return;
		s.frame = key;
		BufferedImage img = image(s.sheet, key, s.flipped);
		if (img != null && s.shape.spriteFrame != img) { s.shape.spriteFrame = img; s.shape.updateView(); }
	}
	private static BufferedImage image(Sheet sh, String key, boolean flip) {
		BufferedImage f = sh.frames.get(key);
		if (f == null) {
			int[] r = sh.regions.get(key);
			if (r == null || sh.source == null) return null;
			int x = Math.max(0, r[0]), y = Math.max(0, r[1]);
			int w = Math.min(r[2], sh.source.getWidth() - x), h = Math.min(r[3], sh.source.getHeight() - y);
			if (w <= 0 || h <= 0) return null;
			int dw = Math.max(1, (int) Math.round(w * sh.scale)), dh = Math.max(1, (int) Math.round(h * sh.scale));
			int[] src = sh.source.getRGB(x, y, w, h, null, 0, w), out = new int[dw * dh];
			for (int j = 0; j < dh; j++) for (int i = 0; i < dw; i++) out[j * dw + i] = src[Math.min(h - 1, j * h / dh) * w + Math.min(w - 1, i * w / dw)];
			f = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_ARGB);
			f.setRGB(0, 0, dw, dh, out, 0, dw);
			sh.frames.put(key, f);
		}
		if (!flip) return f;
		BufferedImage m = sh.flipped.get(key);
		if (m == null) {
			int w = f.getWidth(), h = f.getHeight();
			int[] px = f.getRGB(0, 0, w, h, null, 0, w), out = new int[w * h];
			for (int j = 0; j < h; j++) for (int i = 0; i < w; i++) out[j * w + i] = px[j * w + (w - 1 - i)];
			m = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			m.setRGB(0, 0, w, h, out, 0, w);
			sh.flipped.put(key, m);
		}
		return m;
	}

	String word(String w, Physics2D.Args a) throws xTalkException {
		switch (w) {
			case "b2ksheetload" -> {
				String name = a.text(0).trim();
				String key = "file:" + a.text(1) + "|" + a.text(2) + "|" + a.text(3) + "|" + a.text(4) + "|" + a.text(5) + "|" + a.text(6);
				Sheet sh = sheets.get(name);
				if (sh != null && key.equals(sh.key)) return Integer.toString(sh.regions.size());
				BufferedImage img = picture(a.text(1));
				if (img == null) return "0";
				sh = newSheet(name, img, key);
				grid(sh, (int) a.number(2, 0), (int) a.number(3, 0), (int) a.number(4, 0), (int) a.number(5, 0), (int) a.number(6, 0));
				return Integer.toString(sh.regions.size());
			}
			case "b2ksheetloadatlas" -> {
				String name = a.text(0).trim(), png = a.text(1).trim();
				String xml = a.empty(2) ? png.replaceAll("(?i)\\.png$", "") + ".xml" : a.text(2).trim();
				String key = "atlas:" + png + "|" + xml;
				Sheet sh = sheets.get(name);
				if (sh != null && key.equals(sh.key)) return Integer.toString(sh.regions.size());
				BufferedImage img = picture(png);
				byte[] x = readQuietly(xml);
				if (img == null || x == null) {
					//a stack that holds the import (the OpenXTalk Platformer): the source image b2ksheet_<name> with the stamps its first
					//load left (uB2kSrcPath, uB2kAtlasXml, uB2kAtlasRows); adopted when they are for this png and xml
					Sheet adopted = adopt(name, png, xml, key, a);
					return adopted == null ? "0" : Integer.toString(adopted.regions.size());
				}
				sh = newSheet(name, img, key);
				Matcher m = Pattern.compile("<SubTexture\\b([^>]*)>").matcher(new String(x, java.nio.charset.StandardCharsets.UTF_8));
				while (m.find()) {
					String at = m.group(1), n = attr(at, "name");
					if (n == null) continue;
					sh.regions.put(n, new int[]{intAttr(at, "x"), intAttr(at, "y"), intAttr(at, "width"), intAttr(at, "height")});
				}
				return Integer.toString(sh.regions.size());
			}
			case "b2ksheetfromimage" -> {
				BufferedImage img = pictureOf(Physics2D.object(a.text(1), a));
				if (img == null) return "0";
				Sheet sh = newSheet(a.text(0).trim(), img, "image:" + a.text(1));
				grid(sh, (int) a.number(2, 0), (int) a.number(3, 0), (int) a.number(4, 0), (int) a.number(5, 0), (int) a.number(6, 0));
				return Integer.toString(sh.regions.size());
			}
			case "b2ksheetaddframe" -> {
				Sheet sh = sheet(a.text(0));
				if (sh != null) {
					String f = a.text(1).trim();
					sh.regions.put(f, new int[]{(int) a.number(2, 0), (int) a.number(3, 0), (int) a.number(4, 0), (int) a.number(5, 0)});
					sh.frames.remove(f); sh.flipped.remove(f);
				}
			}
			case "b2ksheetscale" -> { Sheet sh = sheet(a.text(0)); if (sh != null) { sh.scale = Physics2D.clamp(a.number(1, 1), 0.05, 8); sh.frames.clear(); sh.flipped.clear(); } }
			case "b2ksheetpersist" -> persist = a.bool(0);
			case "b2ksheetswipe" -> { clear(false); sheets.clear(); }
			case "b2ksheetensureicon", "b2ksheetensureflip" -> {
				Sheet sh = sheet(a.text(0));
				String f = sh == null ? null : frameKey(sh, a.text(1));
				if (f != null) image(sh, f, w.endsWith("flip"));
			}
			case "b2kanimdef" -> {
				Sheet sh = sheet(a.text(0));
				if (sh != null) {
					List<String> frames = new ArrayList<>();
					for (String item : a.text(2).split(",")) {
						String t = item.trim();
						Matcher range = Pattern.compile("(\\d+)\\s*-\\s*(\\d+)").matcher(t);
						if (range.matches()) {
							int from = Integer.parseInt(range.group(1)), to = Integer.parseInt(range.group(2));
							for (int i = from; from <= to ? i <= to : i >= to; i += from <= to ? 1 : -1) { String k = frameKey(sh, Integer.toString(i)); if (k != null) frames.add(k); }
						} else { String k = frameKey(sh, t); if (k != null) frames.add(k); }
					}
					sh.anims.put(a.text(1).trim().toLowerCase(Locale.ROOT), new Anim(frames, a.number(3, 8), a.empty(4) || a.notFalse(4)));
				}
			}
			case "b2kspritenew" -> {
				Sheet sh = sheet(a.text(0));
				if (sh == null || sh.regions.isEmpty()) return "";
				String f = a.empty(1) ? sh.regions.keySet().iterator().next() : frameKey(sh, a.text(1));
				if (f == null) f = sh.regions.keySet().iterator().next();
				return newSprite(sh, f, a.number(2, p.stack.width / 2.0), a.number(3, p.stack.height / 2.0), a.card).getLongId();
			}
			case "b2kspritefromgif" -> {
				byte[] bytes = readQuietly(a.text(0));
				FrameAnimation gif = null;
				if (bytes != null) {
					try { gif = FrameAnimation.read(UiHost.get().animatedPicture(bytes)); } catch (java.io.IOException | RuntimeException e) { gif = null; }
				}
				if (gif == null) return "";
				Sheet sh = newSheet("gif:" + a.text(0).trim(), null, "gif:" + a.text(0));
				// (the frames side by side in one picture: a sheet like the others)
				int n = gif.ends.length;
				BufferedImage strip = new BufferedImage(gif.width * n, gif.height, BufferedImage.TYPE_INT_ARGB);
				List<String> keys = new ArrayList<>();
				for (int i = 0; i < n; i++) {
					HzImage f = gif.frame(i);
					if (f != null) strip.setRGB(i * gif.width, 0, f.width, f.height, f.argb, 0, f.width);
					sh.regions.put(Integer.toString(i + 1), new int[]{i * gif.width, 0, gif.width, gif.height});
					keys.add(Integer.toString(i + 1));
				}
				sh.source = strip;
				double fps = n * 1e6 / Math.max(1, gif.durationUs);
				sh.anims.put("gif", new Anim(keys, fps, gif.plays == 0));
				OShape s = newSprite(sh, "1", a.number(1, p.stack.width / 2.0), a.number(2, p.stack.height / 2.0), a.card);
				Sprite sp = sprites.get(s);
				sp.anim = sh.anims.get("gif"); sp.animName = "gif"; sp.startUs = -1;
				return s.getLongId();
			}
			case "b2kspriteplay" -> {
				Sprite s = sprite(a);
				if (s != null) {
					String name = a.text(1).trim().toLowerCase(Locale.ROOT);
					Anim an = s.sheet.anims.get(name);
					if (an != null && (!name.equals(s.animName) || a.bool(2))) { s.anim = an; s.animName = name; s.startUs = -1; }
				}
			}
			case "b2kspritestop" -> { Sprite s = sprite(a); if (s != null) { s.anim = null; s.animName = null; } }
			case "b2kspritesetframe" -> {
				Sprite s = sprite(a);
				if (s != null) { s.anim = null; s.animName = null; String f = frameKey(s.sheet, a.text(1)); if (f != null) show(s, f); }
			}
			case "b2kspritefps" -> { Sprite s = sprite(a); if (s != null) s.fps = a.empty(1) ? null : a.number(1, 8); }
			case "b2kspritefliph" -> {
				Sprite s = sprite(a);
				if (s != null && s.flipped != a.bool(1)) { s.flipped = a.bool(1); String f = s.frame; s.frame = null; show(s, f); }
			}
			case "b2kspriteonfinish" -> { Sprite s = sprite(a); if (s != null) { s.finish = a.text(1).trim(); Physics2D.quietMessage(s.finish); } }
			case "b2kspritemoveto" -> { OObject o = Physics2D.object(a.text(0), a); if (o != null) place(o, a.number(1, 0), a.number(2, 0)); }
			case "b2kspritebind" -> {
				Sprite s = sprite(a);
				OObject to = Physics2D.object(a.text(1), a);
				if (s != null && to != null) { s.bound = to; s.dx = a.number(2, 0); s.dy = a.number(3, 0); double[] c = centre(to); place(s.shape, c[0] + s.dx, c[1] + s.dy); }
			}
			case "b2kspriteunbind" -> { Sprite s = sprite(a); if (s != null) s.bound = null; }
			case "b2kspriteremove" -> {
				Sprite s = sprite(a);
				if (s != null) {
					Physics2D.Body b = p.bodies.get(s.shape);
					if (b != null) p.remove(b);
					forget(s.shape);
					if (p.isMade(s.shape)) p.removeMade(s.shape);
				}
			}
			case "b2ksheetframes" -> { Sheet sh = sheet(a.text(0)); return Integer.toString(sh == null ? 0 : sh.regions.size()); }
			case "b2ksheethasframe" -> { Sheet sh = sheet(a.text(0)); return Physics2D.bool(sh != null && frameKey(sh, a.text(1)) != null); }
			case "b2ksheetframenames" -> { Sheet sh = sheet(a.text(0)); return sh == null ? "" : String.join("\n", sh.regions.keySet()); }
			case "b2ksheetatlasrows" -> {
				Sheet sh = sheet(a.text(0));
				if (sh == null) return "";
				StringBuilder b = new StringBuilder();
				for (var e : sh.regions.entrySet()) { int[] r = e.getValue(); b.append(r[0]).append(',').append(r[1]).append(',').append(r[2]).append(',').append(r[3]).append(',').append(e.getKey()).append('\n'); }
				return b.toString();
			}
			case "b2ksheetframesize" -> {
				Sheet sh = sheet(a.text(0));
				String f = sh == null ? null : frameKey(sh, a.text(1));
				if (f == null) return "0,0";
				int[] r = sh.regions.get(f);
				return Math.max(1, Math.round(r[2] * sh.scale)) + "," + Math.max(1, Math.round(r[3] * sh.scale));
			}
			case "b2ksheetpersists" -> { return Physics2D.bool(persist); }
			case "b2kspriteanim" -> { Sprite s = sprite(a); return s == null || s.animName == null ? "" : s.animName; }
			case "b2kspriteframe" -> { Sprite s = sprite(a); return s == null || s.frame == null ? "" : s.frame; }
			case "b2kspriteflipped" -> { Sprite s = sprite(a); return Physics2D.bool(s != null && s.flipped); }
			default -> { return null; }
		}
		return "";
	}

	/** The sprite that shows a part: the part itself if it is one, else the first sprite bound to it (the player's art) */
	OObject artOf(OObject part) {
		if (sprites.containsKey(part)) return part;
		for (Sprite s : sprites.values()) if (s.bound == part) return s.shape;
		return null;
	}
	void play(OObject spr, String anim) {
		Sprite s = sprites.get(spr);
		if (s == null) return;
		String name = anim.trim().toLowerCase(Locale.ROOT);
		Anim an = s.sheet.anims.get(name);
		if (an != null) { if (!name.equals(s.animName)) { s.anim = an; s.animName = name; s.startUs = -1; } }
		else { String f = frameKey(s.sheet, anim); if (f != null) { s.anim = null; s.animName = null; show(s, f); } }
	}
	void flip(OObject spr, boolean on) {
		Sprite s = sprites.get(spr);
		if (s != null && s.flipped != on) { s.flipped = on; String f = s.frame; s.frame = null; show(s, f); }
	}
	/** A sprite of the sheet's first frame bound to a part, its feet on the part's (b2kPlayerMake with a sheet); null: no sheet */
	String spriteOn(String sheetName, OObject host, OCard cd) {
		Sheet sh = sheet(sheetName);
		if (sh == null || sh.regions.isEmpty()) return null;
		String f = sh.regions.keySet().iterator().next();
		int[] r = sh.regions.get(f);
		double h = Math.max(1, Math.round(r[3] * sh.scale));
		double dy = host.height / 2.0 - h / 2;
		OShape s = newSprite(sh, f, host.left + host.width / 2.0, host.top + host.height / 2.0 + dy, cd);
		Sprite sp = sprites.get(s);
		sp.bound = host; sp.dx = 0; sp.dy = dy;
		return s.getLongId();
	}

	private Sheet newSheet(String name, BufferedImage img, String key) {
		Sheet sh = new Sheet();
		sh.source = img; sh.key = key;
		sheets.put(name.toLowerCase(Locale.ROOT), sh);
		return sh;
	}
	private Sheet sheet(String name) { return sheets.get(name.trim().toLowerCase(Locale.ROOT)); }
	private static void grid(Sheet sh, int fw, int fh, int count, int margin, int spacing) {
		if (fw < 1 || fh < 1 || sh.source == null) return;
		int n = 0, W = sh.source.getWidth(), H = sh.source.getHeight();
		for (int y = margin; y + fh <= H - margin || y + fh <= H && margin == 0; y += fh + spacing)
			for (int x = margin; x + fw <= W - margin || x + fw <= W && margin == 0; x += fw + spacing) {
				if (count > 0 && n >= count) return;
				sh.regions.put(Integer.toString(++n), new int[]{x, y, fw, fh});
			}
	}
	/** A frame by its name, or its number (a frame named so, or the n-th region) */
	private static String frameKey(Sheet sh, String frame) {
		String f = frame.trim();
		if (sh.regions.containsKey(f)) return f;
		try {
			int i = Integer.parseInt(f);
			if (i >= 1 && i <= sh.regions.size()) return new ArrayList<>(sh.regions.keySet()).get(i - 1);
		} catch (NumberFormatException e) { /* a name it does not have */ }
		return null;
	}
	private OShape newSprite(Sheet sh, String frame, double x, double y, OCard cd) {
		p.ensureWorld(cd);
		int[] r = sh.regions.get(frame);
		double w = Math.max(1, Math.round(r[2] * sh.scale)), h = Math.max(1, Math.round(r[3] * sh.scale));
		OShape s = p.makeShape("sprite", x, y, w, h, "", cd);
		Sprite sp = new Sprite(s);
		sp.sheet = sh;
		sprites.put(s, sp);
		show(sp, frame);
		return s;
	}
	private Sprite sprite(Physics2D.Args a) throws xTalkException {
		OObject o = Physics2D.object(a.text(0), a);
		return o == null ? null : sprites.get(o);
	}
	private BufferedImage picture(String path) {
		byte[] b = readQuietly(path);
		return b == null ? null : UiHost.get().shapeTexture(b);
	}
	/** A shape's texture or a button's icon as a picture */
	private Sheet adopt(String name, String png, String xml, String key, Physics2D.Args a) {
		OShape src = null;
		String want = "b2ksheet_" + name;
		for (OCardBase owner : new OCardBase[]{a.card, a.card == null ? null : a.card.bg}) {
			if (owner == null || owner.shapeList == null) continue;
			for (OShape sp : new ArrayList<>(owner.shapeList)) if (want.equalsIgnoreCase(sp.name)) { src = sp; break; }
			if (src != null) break;
		}
		if (src == null || src.texturePng == null) return null;
		if (!png.equals(src.userProp("uB2kSrcPath")) || !xml.equals(src.userProp("uB2kAtlasXml"))) return null;
		String rows = src.userProp("uB2kAtlasRows");
		if (rows == null || rows.isEmpty()) return null;
		BufferedImage img = UiHost.get().shapeTexture(src.texturePng);
		if (img == null) return null;
		Sheet sh = newSheet(name, img, key);
		for (String line : rows.split("\n")) {
			String[] f = line.split(",", 5);
			if (f.length < 5) continue;
			try { sh.regions.put(f[4].trim(), new int[]{Integer.parseInt(f[0].trim()), Integer.parseInt(f[1].trim()), Integer.parseInt(f[2].trim()), Integer.parseInt(f[3].trim())}); }
			catch (NumberFormatException e) { /* a malformed row adopts nothing more */ }
		}
		return sh;
	}
	private BufferedImage pictureOf(OObject o) {
		if (o instanceof OShape s && s.texturePng != null) return UiHost.get().shapeTexture(s.texturePng);
		if (o instanceof OButton b && b.icon != 0) {
			HzImage img = HzImages.resource(p.stack, b.icon, "ICON");
			if (img == null) return null;
			BufferedImage out = new BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB);
			out.setRGB(0, 0, img.width, img.height, img.argb, 0, img.width);
			return out;
		}
		return null;
	}
	private byte[] readQuietly(String path) {
		try { return readFile(p.stack, path); } catch (java.io.IOException | RuntimeException e) { return null; }
	}
	/** A file a script names (a Mac or host path; a relative one beside the stack or in its folder), if the script may read it */
	static byte[] readFile(OStack stack, String supplied) throws java.io.IOException {
		String s = supplied == null ? "" : supplied.trim();
		if (s.isEmpty()) return null;
		String path = s.indexOf(':') >= 0 && s.indexOf('/') < 0 ? TTalk.convertFromMacPath(s) : s;
		List<File> candidates = new ArrayList<>();
		File given = new File(path);
		if (given.isAbsolute()) candidates.add(given);
		if (stack != null && stack.file != null) {
			File beside = UiHost.get().stackFolderOf(stack.file), contents = stack.file.getParentFile();
			String rel = path.startsWith("/") && !given.isFile() ? path.substring(1) : path;
			if (beside != null) candidates.add(new File(beside, rel));
			if (contents != null) candidates.add(new File(contents, rel));
		}
		candidates.add(given);
		for (File f : candidates) {
			if (!f.isFile()) continue;
			if (!UiHost.get().allowScriptFile(f, "READ")) throw new java.io.IOException("File access was denied: " + f.getPath());
			try (java.io.InputStream in = new java.io.FileInputStream(f)) {
				java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
				byte[] buf = new byte[65536];
				for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
				return out.toByteArray();
			}
		}
		return null;
	}
	private static String attr(String attrs, String name) {
		Matcher m = Pattern.compile("\\b" + name + "\\s*=\\s*\"([^\"]*)\"").matcher(attrs);
		return m.find() ? m.group(1).replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&") : null;
	}
	private static int intAttr(String attrs, String name) {
		String v = attr(attrs, name);
		try { return v == null ? 0 : (int) Math.round(Double.parseDouble(v)); } catch (NumberFormatException e) { return 0; }
	}
}
