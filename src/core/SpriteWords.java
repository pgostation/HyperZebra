import java.util.List;

/**
 * The sprite functions (SPRITE-GAMELOOP-SPEC-ja.md §3.4, §3.5), called like an external after the stack's own handlers and
 * externals, as the 3D ones (Scene3DWords). They look at the sprites the current card shows (its own and its background's);
 * a sprite comes back as its long id, several one a line, the front one first.
 * <pre>
 *   spritesAt(h, v [, group])                  the sprites at the card point (pickable or not)
 *   spritesIn(left, top, right, bottom [, group])  those whose hit box meets the rectangle (stage coordinates)
 *   spritesOf(group)                           those of a group
 *   nearestSprite(h, v, group [, most])        the nearest one of a group (centre to point), not further than most
 *   spriteHits(sprite [, group])               the sprites whose hit box meets its own now
 *   spritesTouch(sprite, sprite)               whether their hit boxes meet
 *   the clickSprite                            the sprite the last click went to (empty: none)
 * </pre>
 */
final class SpriteWords {
	private SpriteWords() {}

	static final java.util.Set<String> FUNCTIONS = java.util.Set.of("spritesat", "spritesin", "spritesof", "nearestsprite",
		"spritehits", "spritestouch", "clicksprite");

	static boolean handles(String message, boolean isFunc) {
		return isFunc && FUNCTIONS.contains(message.toLowerCase(java.util.Locale.ROOT));
	}

	static String run(String message, String[] params) throws xTalkException {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		String[] p = params == null ? new String[0] : params;
		switch (message.toLowerCase(java.util.Locale.ROOT)) {
			case "clicksprite": return SpriteLayer.clickSprite();
			case "spritesat": {
				if (p.length < 2) throw new xTalkException("Use spritesAt(h, v [, group])");
				double h = num(p[0]), v = num(p[1]);
				String g = p.length > 2 ? p[2] : "";
				StringBuilder b = new StringBuilder();
				List<OSprite> all = SpriteLayer.shown(cd);
				for (int i = all.size() - 1; i >= 0; i--) {
					OSprite s = all.get(i);
					if (!s.inGroup(g) || !s.getVisible()) continue;
					boolean pick = s.pickable;
					s.pickable = true;
					try { if (SpriteLayer.hitsNow(s, cd, h, v)) line(b, s); } finally { s.pickable = pick; }
				}
				return b.toString();
			}
			case "spritesin": {
				if (p.length < 4) throw new xTalkException("Use spritesIn(left, top, right, bottom [, group])");
				double l = num(p[0]), t = num(p[1]), r = num(p[2]), bt = num(p[3]);
				String g = p.length > 4 ? p[4] : "";
				StringBuilder b = new StringBuilder();
				for (OSprite s : front(cd)) if (s.inGroup(g) && meets(s.hitRect(), new double[]{Math.min(l, r), Math.min(t, bt), Math.max(l, r), Math.max(t, bt)})) line(b, s);
				return b.toString();
			}
			case "spritesof": {
				if (p.length < 1) throw new xTalkException("Use spritesOf(group)");
				StringBuilder b = new StringBuilder();
				for (OSprite s : front(cd)) if (s.inGroup(p[0]) && !p[0].isBlank()) line(b, s);
				return b.toString();
			}
			case "nearestsprite": {
				if (p.length < 3) throw new xTalkException("Use nearestSprite(h, v, group [, most])");
				double h = num(p[0]), v = num(p[1]);
				double most = p.length > 3 && !p[3].isBlank() ? num(p[3]) : Double.POSITIVE_INFINITY;
				OSprite best = null;
				double bestD = most * most;
				for (OSprite s : SpriteLayer.shown(cd)) {
					if (!s.inGroup(p[2])) continue;
					double d = (s.x - h) * (s.x - h) + (s.y - v) * (s.y - v);
					if (d <= bestD) { bestD = d; best = s; }
				}
				return best == null ? "" : best.getLongId();
			}
			case "spritehits": {
				if (p.length < 1) throw new xTalkException("Use spriteHits(sprite [, group])");
				OSprite me = sprite(p[0]);
				String g = p.length > 1 ? p[1] : "";
				double[] mine = me.hitRect();
				StringBuilder b = new StringBuilder();
				for (OSprite s : front(cd)) if (s != me && s.inGroup(g) && s.getVisible() && SpriteLayer.meets(me, mine, s, s.hitRect())) line(b, s);
				return b.toString();
			}
			case "spritestouch": {
				if (p.length < 2) throw new xTalkException("Use spritesTouch(sprite, sprite)");
				OSprite a = sprite(p[0]), b = sprite(p[1]);
				return Boolean.toString(a != b && SpriteLayer.meets(a, a.hitRect(), b, b.hitRect()));
			}
		}
		throw new xTalkException("Unknown function {0}", message);
	}

	private static List<OSprite> front(OCard cd) {
		List<OSprite> all = SpriteLayer.shown(cd);
		java.util.Collections.reverse(all);
		return all;
	}
	private static boolean meets(double[] a, double[] b) { return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]; }
	private static void line(StringBuilder b, OSprite s) { if (b.length() > 0) b.append('\n'); b.append(s.getLongId()); }
	private static double num(String t) throws xTalkException {
		try { return Double.parseDouble(t.trim()); }
		catch (NumberFormatException e) { throw new xTalkException("Expected a number here: {0}", t); }
	}

	/** A sprite of the card shown named in text: [card|bkgnd] sprite <"name"|number|id n> [of …] (a long id too) */
	static OSprite sprite(String ref) throws xTalkException {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		String t = ref.trim(), lower = t.toLowerCase(java.util.Locale.ROOT);
		boolean bg = false, card = false;
		for (String w : new String[]{"card ", "cd "}) if (lower.startsWith(w)) { card = true; t = t.substring(w.length()).trim(); lower = t.toLowerCase(java.util.Locale.ROOT); }
		for (String w : new String[]{"bkgnd ", "background ", "bg "}) if (lower.startsWith(w)) { bg = true; t = t.substring(w.length()).trim(); lower = t.toLowerCase(java.util.Locale.ROOT); }
		if (lower.startsWith("sprite ")) { t = t.substring(7).trim(); lower = t.toLowerCase(java.util.Locale.ROOT); }
		boolean byId = lower.startsWith("id ");
		if (byId) { t = t.substring(3).trim(); }
		String key;
		if (t.startsWith("\"")) { int end = t.indexOf('"', 1); key = end < 0 ? t.substring(1) : t.substring(1, end); }
		else { int sp = t.indexOf(' '); key = sp < 0 ? t : t.substring(0, sp); }
		OSprite s = null;
		if (cd != null) {
			if (!bg) s = SpriteLayer.find(cd, key, byId);
			if (s == null && !card) s = SpriteLayer.find(cd.bg, key, byId);
		}
		if (s == null) throw new xTalkException("No such sprite: {0}", ref);
		return s;
	}
}
