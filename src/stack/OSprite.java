/**
 * A sprite (SPRITE-GAMELOOP-SPEC-ja.md §3): a light moving picture of a card or a background, not a part. It has no part
 * number and is not among the parts; its id is its own among its owner's sprites. All the sprites the card shows (its own
 * and its background's) are drawn together in one layer (SpriteLayer), in the order of their depth, at the card's
 * spriteLayer among its parts. Its owner (parent) is the card or background, so messages go sprite → card → background →
 * stack; its HyperTalk word is sprite.
 * <p>
 * The picture is a stack icon (by name or id) or an animation resource (ANIM, as imported sprite sheets and frame sequences
 * are), else a filled rectangle of its fill colour, else nothing (a sprite only for its hits). Its place is the centre (loc,
 * fractions kept); its size is the picture's unless width and height are set.
 */
public class OSprite extends OObject {
	double x, y;
	/** The size drawn; -1: the picture's (or 32 with no picture) */
	double w = -1, h = -1;
	double rotation, scaleX = 1, scaleY = 1;
	boolean flipH, flipV, smooth, pickable = true, looping = true;
	/** 0-100 */
	double opacity = 100;
	/** How it goes over what is under it: BlendModes' copy, or a mode drawn over it (add, multiply, screen …) */
	int blendMode;
	double depth;
	/** A stack icon (name or id), an animation resource's name or id; empty: none */
	String icon = "", animation = "";
	/** The frame shown when set (from 1); 0: the animation plays */
	int frame;
	/** The part of the picture drawn (left, top, right, bottom in its pixels), or null: all of it (region, §9.6 of
	 *  GODOT-NODES-SPEC-ja.md: one frame of a sprite sheet) */
	double[] region;
	/** A colour its picture is multiplied by (0xFFRRGGBB), or 0: none (tint) */
	int tint;
	/** Colours of its picture made transparent (0xRRGGBB each), or null: none (keyColor, GODOT-NODES-SPEC-ja.md §11: a sprite
	 *  sheet drawn on a plain or checked background). A pixel as near as keyTolerance to one (the root mean square of the
	 *  three differences, 0-255, as ChromaKey) goes; over keyFeather more it comes back */
	int[] keyColors;
	int keyTolerance, keyFeather;
	/** The most key colours */
	static final int MOST_KEYS = 8;
	/** Frames a second; 0: the animation's own times */
	double animationRate;
	/** The animation's time so far (seconds of game time, SpriteLayer.step) */
	double animationTime;
	/** ARGB, or 0: no fill */
	int fill;
	/** Pixels a second the game loop adds to loc */
	double vx, vy;
	/** Stopped by the solid and platform tiles of the card's tile layers (tileCollide solid, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.3) */
	boolean tileCollide;
	/** The sides it touched tiles on in the last step (tileContacts) */
	transient int tileContacts;
	static final int LEFT = 1, RIGHT = 2, UP = 4, DOWN = 8;
	/** Walking by itself (walk2D, PATHFINDING-2D-SPEC-ja.md §3.2): pixels a second; 0: any way (free), 8 or 4: from the centre of
	 *  a cell to the next; the way it faces (stays when it stands). OObject.obstacle: others go round it (a door, a rock) */
	double walkSpeed = 100;
	int walkWays;
	transient String walkDirection = "down";
	/** The animations it shows while it walks and when it stands (a * in them is the way it faces); empty: none */
	String walkAnimation = "", idleAnimation = "";
	/** The side it went to last (for a way it has no animation for); where its walk clip was when it stood, and when (GameClock) */
	transient String walkSide = "right";
	transient double walkPhase;
	transient long walkStood = Long.MIN_VALUE / 2;
	/** Group names, lower case, without spaces round them */
	String[] groups = new String[0];
	/** The hit box round the centre (left, top, right, bottom), or null: the drawn rectangle */
	double[] hitBox;
	/** Clicks by its picture's opaque pixels, not its box */
	boolean hitPixels;
	/** Its hit box is a circle (the biggest one in the box) for spriteHit, spriteHits and spritesTouch (hitShape circle) */
	boolean hitCircle;
	/** A later HyperZebra's attributes and elements, written back as they came (FORMAT-VERSIONING-SPEC-ja.md 2.2) */
	java.util.List<String[]> keptAttrs;
	/** Off the layer's rectangle (and this margin round it) at the end of a step: delete (§4.2); else kept */
	boolean offscreenDelete;
	double offscreenMargin = 64;
	/** A change to what it shows (SpriteLayer's picture cache, the desktop's view) */
	transient int revision;
	/** Where it was drawn last (card pixels: left, top, right, bottom), drawn again when it changes; null: not yet */
	transient int[] drawn;
	/** A number of its own among every sprite made in this run (SpriteLayer's touches are kept by the pair of them) */
	final transient long serial = nextSerial();
	private static long serials;
	private static synchronized long nextSerial() { return ++serials; }

	public OSprite(OCardBase owner, int id) {
		this.parent = owner;
		this.id = id;
		this.objectType = "sprite";
		this.scriptList = new java.util.ArrayList<String>();
	}

	OCardBase owner() { return parent instanceof OCardBase cb ? cb : null; }
	OStack stack() { OCardBase o = owner(); return o == null ? null : o.stack; }

	@Override public String typeName() {
		return parent != null && parent.objectType.equals("background") ? "bkgnd sprite" : "card sprite";
	}
	@Override public String getShortShortName() {
		return "sprite " + (name.isEmpty() ? "id " + id : "\"" + (name.length() > 9 ? name.substring(0, 8) + "..." : name) + "\"");
	}

	/** Something it shows changed: the stack has a change, the layer draws it again */
	/** Its rectangle as a part's fields (left, top, width, height): what the timelines' poses turn and scale it about */
	void syncBounds() {
		double ww = width(), hh = height();
		left = (int) Math.floor(x - ww / 2); top = (int) Math.floor(y - hh / 2);
		width = (int) Math.round(ww); height = (int) Math.round(hh);
	}
	void changed() {
		syncBounds();
		revision++;
		OCardBase o = owner();
		if (o != null && !spawned) o.changed = true;
		SpriteLayer.changed(this);
	}

	// ================================================================== size, place, hits

	/** The picture's size (w, h), or 32 x 32 when it has none */
	double[] pictureSize() {
		HzImage p = SpriteLayer.picture(this);
		return p == null ? new double[]{32, 32} : new double[]{p.width, p.height};
	}
	double width() { return w >= 0 ? w : pictureSize()[0]; }
	double height() { return h >= 0 ? h : pictureSize()[1]; }

	/** Where it is drawn: its rectangle (unrotated, unscaled) round its centre turned and scaled about the centre, moved by the
	 *  layer's scroll */
	PartTransform transform(double scrollX, double scrollY) {
		double sx = scaleX * (flipH ? -1 : 1), sy = scaleY * (flipV ? -1 : 1);
		return PartTransform.of(x, y, -scrollX, -scrollY, rotation, sx, sy);
	}
	/** The card pixels it covers (left, top, right, bottom) */
	int[] bounds(double scrollX, double scrollY) {
		double hw = width() / 2, hh = height() / 2;
		return transform(scrollX, scrollY).bounds((int) Math.floor(x - hw), (int) Math.floor(y - hh), (int) Math.ceil(x + hw), (int) Math.ceil(y + hh));
	}
	/** Whether a card point (h, v) is on it for a click */
	boolean hits(double px, double py, double scrollX, double scrollY) { return hits(px, py, transform(scrollX, scrollY)); }
	/** The same where it is drawn by t (SpriteLayer.placed: a timeline's pose of it too) */
	boolean hits(double px, double py, PartTransform t) {
		if (!getVisible() || !pickable || t == null) return false;
		double lx = t.inverseX(px, py), ly = t.inverseY(px, py);
		double hw = width() / 2, hh = height() / 2;
		if (lx < x - hw || lx >= x + hw || ly < y - hh || ly >= y + hh) return false;
		if (!hitPixels) return true;
		HzImage p = SpriteLayer.picture(this);
		if (p == null) return fill != 0;
		int ix = (int) Math.floor((lx - (x - hw)) / Math.max(1e-9, width()) * p.width), iy = (int) Math.floor((ly - (y - hh)) / Math.max(1e-9, height()) * p.height);
		if (ix < 0 || iy < 0 || ix >= p.width || iy >= p.height) return false;
		return (p.argb[iy * p.width + ix] >>> 24) > 0;
	}
	/** The hit box in stage coordinates (left, top, right, bottom): spriteHits, spritesTouch */
	double[] hitRect() {
		double ax = Math.abs(scaleX), ay = Math.abs(scaleY);
		if (hitBox != null) return new double[]{x + hitBox[0] * ax, y + hitBox[1] * ay, x + hitBox[2] * ax, y + hitBox[3] * ay};
		double hw = width() * ax / 2, hh = height() * ay / 2;
		return new double[]{x - hw, y - hh, x + hw, y + hh};
	}
	/** How far the middle of its hit box is from its loc */
	double[] hitOffset() {
		return hitBox == null ? new double[] {0, 0} : new double[] {(hitBox[0] + hitBox[2]) / 2 * Math.abs(scaleX), (hitBox[1] + hitBox[3]) / 2 * Math.abs(scaleY)};
	}
	boolean inGroup(String g) {
		if (g == null || g.isBlank()) return true;
		String k = g.trim().toLowerCase(java.util.Locale.ROOT);
		for (String s : groups) if (s.equals(k)) return true;
		return false;
	}

	// ================================================================== properties (§3.1)

	/** The properties sprites have (lower case): the script checker and TTalk's property words */
	static final java.util.Set<String> PROPERTIES = java.util.Set.of("loc", "location", "width", "height", "rect", "rectangle",
		"rotation", "scale", "fliph", "flipv", "opacity", "visible", "depth", "icon", "animation", "frame", "animationrate",
		"looping", "fill", "velocity", "group", "hitbox", "hittest", "hitshape", "pickable", "smooth", "number", "spawned", "template",
		"blendingmode", "left", "top", "right", "bottom", "topleft", "bottomright", "offscreen", "offscreenmargin", "tilecollide", "tilecontacts",
		"region", "tint", "keycolor", "keytolerance", "keyfeather",
		"walkspeed", "walkways", "walking", "walkdirection", "walkanimation", "idleanimation", "obstacle");

	/** A property's value, or null when it is not one of a sprite's (name, id, script: the object's own) */
	String property(String p) {
		switch (p) {
			case "loc": case "location": return num(x) + "," + num(y);
			case "width": return num(width());
			case "height": return num(height());
			case "rect": case "rectangle": { double hw = width() / 2, hh = height() / 2; return num(x - hw) + "," + num(y - hh) + "," + num(x + hw) + "," + num(y + hh); }
			case "left": return num(x - width() / 2);
			case "top": return num(y - height() / 2);
			case "right": return num(x + width() / 2);
			case "bottom": return num(y + height() / 2);
			case "topleft": return num(x - width() / 2) + "," + num(y - height() / 2);
			case "bottomright": return num(x + width() / 2) + "," + num(y + height() / 2);
			case "rotation": return num(rotation);
			case "scale": return scaleX == scaleY ? num(scaleX) : num(scaleX) + "," + num(scaleY);
			case "fliph": return Boolean.toString(flipH);
			case "flipv": return Boolean.toString(flipV);
			case "opacity": return num(opacity);
			case "blendingmode": return BlendModes.name(blendMode);
			case "visible": return Boolean.toString(getVisible());
			case "depth": return num(depth);
			case "icon": return icon;
			case "animation": return animation;
			case "frame": return Integer.toString(SpriteLayer.frameShown(this) + 1);
			case "animationrate": return animationRate > 0 ? num(animationRate) : "";
			case "looping": return Boolean.toString(looping);
			case "fill": return fill == 0 ? "" : ((fill >> 16) & 255) + "," + ((fill >> 8) & 255) + "," + (fill & 255);
			case "region": return region == null ? "" : num(region[0]) + "," + num(region[1]) + "," + num(region[2]) + "," + num(region[3]);
			case "tint": return tint == 0 ? "" : ((tint >> 16) & 255) + "," + ((tint >> 8) & 255) + "," + (tint & 255);
			case "keycolor": { // (a colour a line)
				if (keyColors == null) return "";
				StringBuilder b = new StringBuilder();
				for (int k : keyColors) b.append(b.length() == 0 ? "" : "\n").append((k >> 16) & 255).append(',').append((k >> 8) & 255).append(',').append(k & 255);
				return b.toString();
			}
			case "keytolerance": return Integer.toString(keyTolerance);
			case "keyfeather": return Integer.toString(keyFeather);
			case "velocity": return num(vx) + "," + num(vy);
			case "group": return String.join(",", groups);
			case "hitbox": return hitBox == null ? "" : num(hitBox[0]) + "," + num(hitBox[1]) + "," + num(hitBox[2]) + "," + num(hitBox[3]);
			case "hittest": return hitPixels ? "pixels" : "box";
			case "hitshape": return hitCircle ? "circle" : "box";
			case "pickable": return Boolean.toString(pickable);
			case "smooth": return Boolean.toString(smooth);
			case "number": return Integer.toString(SpriteLayer.numberOf(this));
			case "spawned": return Boolean.toString(spawned);
			case "template": { OBehavior t = OBehavior.of(this); return t == null || !t.isTemplate2D() ? "" : t.name; }
			case "offscreen": return offscreenDelete ? "delete" : "keep";
			case "offscreenmargin": return num(offscreenMargin);
			case "walkspeed": return num(walkSpeed);
			case "walkways": return walkWays == 0 ? "free" : Integer.toString(walkWays);
			case "walking": return Boolean.toString(Walk2D.walking(this));
			case "walkdirection": return walkDirection;
			case "walkanimation": return walkAnimation;
			case "idleanimation": return idleAnimation;
			case "obstacle": return Boolean.toString(obstacle);
			case "tilecollide": return tileCollide ? "solid" : "none";
			case "tilecontacts": { // the sides it touched tiles on in the last step: left, right, top, bottom (a list)
				StringBuilder b = new StringBuilder();
				if ((tileContacts & LEFT) != 0) b.append("left,");
				if ((tileContacts & RIGHT) != 0) b.append("right,");
				if ((tileContacts & UP) != 0) b.append("top,");
				if ((tileContacts & DOWN) != 0) b.append("bottom,");
				return b.length() == 0 ? "" : b.substring(0, b.length() - 1);
			}
		}
		return null;
	}

	/** Sets a property; false when it is not one of a sprite's */
	boolean setProperty(String p, String value) throws xTalkException {
		String v = value.trim();
		switch (p) {
			case "name": name = v; changed(); return true;
			case "loc": case "location": { double[] n = numbers(p, v, 2); x = n[0]; y = n[1]; changed(); return true; }
			case "width": w = Math.max(0, number(p, v)); changed(); return true;
			case "height": h = Math.max(0, number(p, v)); changed(); return true;
			case "rect": case "rectangle": {
				double[] n = numbers(p, v, 4);
				w = Math.abs(n[2] - n[0]); h = Math.abs(n[3] - n[1]); x = (n[0] + n[2]) / 2; y = (n[1] + n[3]) / 2;
				changed(); return true;
			}
			case "left": x = number(p, v) + width() / 2; changed(); return true;
			case "top": y = number(p, v) + height() / 2; changed(); return true;
			case "right": x = number(p, v) - width() / 2; changed(); return true;
			case "bottom": y = number(p, v) - height() / 2; changed(); return true;
			case "topleft": { double[] n = numbers(p, v, 2); x = n[0] + width() / 2; y = n[1] + height() / 2; changed(); return true; }
			case "bottomright": { double[] n = numbers(p, v, 2); x = n[0] - width() / 2; y = n[1] - height() / 2; changed(); return true; }
			case "rotation": rotation = number(p, v); changed(); return true;
			case "scale": {
				String[] it = v.split(",");
				if (it.length == 1) { scaleX = scaleY = number(p, v); }
				else { double[] n = numbers(p, v, 2); scaleX = n[0]; scaleY = n[1]; }
				changed(); return true;
			}
			case "fliph": flipH = bool(p, v); changed(); return true;
			case "flipv": flipV = bool(p, v); changed(); return true;
			case "opacity": opacity = Math.max(0, Math.min(100, number(p, v))); changed(); return true;
			case "blendingmode": {
				int m = BlendModes.pictureSettable(unquote(v));
				if (m < 0) throw new xTalkException("Invalid value for property {1} of {0}", getShortName(), "blendingMode");
				blendMode = m; changed(); return true;
			}
			case "visible": setVisible(bool(p, v)); return true;
			case "depth": depth = number(p, v); changed(); return true;
			case "icon": icon = unquote(v); changed(); return true;
			case "animation": animation = unquote(v); animationTime = 0; frame = 0; changed(); return true;
			case "frame": frame = v.isEmpty() ? 0 : Math.max(0, (int) Math.round(number(p, v))); changed(); return true;
			case "animationrate": animationRate = v.isEmpty() ? 0 : Math.max(0, number(p, v)); changed(); return true;
			case "looping": looping = bool(p, v); changed(); return true;
			case "fill": {
				if (v.isEmpty() || v.equalsIgnoreCase("none")) fill = 0;
				else fill = ONode3D.colour(p, v);
				changed(); return true;
			}
			case "region": {
				double[] n = v.isEmpty() ? null : numbers(p, v, 4);
				if (n != null && (n[2] <= n[0] || n[3] <= n[1])) throw new xTalkException("region requires left,top,right,bottom with right > left and bottom > top");
				if (java.util.Arrays.equals(n, region)) return true;
				region = n; changed(); return true;
			}
			case "tint": {
				int t = tintOf(p, v);
				if (t == tint) return true;
				tint = t; changed(); return true;
			}
			case "keycolor": {
				int[] k = keyColorsOf(p, v);
				if (java.util.Arrays.equals(k, keyColors)) return true;
				keyColors = k; changed(); return true;
			}
			case "keytolerance": case "keyfeather": {
				int n = (int) Math.round(Math.max(0, Math.min(255, number(p, v))));
				if (n == (p.equals("keytolerance") ? keyTolerance : keyFeather)) return true;
				if (p.equals("keytolerance")) keyTolerance = n; else keyFeather = n;
				changed(); return true;
			}
			case "velocity": { double[] n = numbers(p, v, 2); vx = n[0]; vy = n[1]; changed(); return true; }
			case "group": groups = groupsOf(v); changed(); return true;
			case "hitbox": hitBox = v.isEmpty() ? null : numbers(p, v, 4); changed(); return true;
			case "hittest": {
				if (v.equalsIgnoreCase("box")) hitPixels = false;
				else if (v.equalsIgnoreCase("pixels")) hitPixels = true;
				else throw new xTalkException("hitTest is box or pixels");
				changed(); return true;
			}
			case "hitshape": {
				if (v.equalsIgnoreCase("box")) hitCircle = false;
				else if (v.equalsIgnoreCase("circle")) hitCircle = true;
				else throw new xTalkException("hitShape is box or circle");
				changed(); return true;
			}
			case "pickable": pickable = bool(p, v); changed(); return true;
			case "smooth": smooth = bool(p, v); changed(); return true;
			case "number": case "spawned": throw new xTalkException("{0} cannot be set", p);
			case "template": { // a template2D (its script runs for this sprite), or empty: none. Its look stays as it is
				if (v.isEmpty()) { OBehavior.assign(this, null); changed(); return true; }
				OBehavior t = SpriteLayer.template(stack(), v);
				if (t == null) throw new xTalkException("No such template2D: {0}", v);
				OBehavior.assign(this, t); changed(); return true;
			}
			case "offscreen": {
				if (v.equalsIgnoreCase("delete")) offscreenDelete = true;
				else if (v.equalsIgnoreCase("keep")) offscreenDelete = false;
				else throw new xTalkException("offscreen is keep or delete");
				changed(); return true;
			}
			case "offscreenmargin": offscreenMargin = Math.max(0, number(p, v)); changed(); return true;
			case "tilecollide": {
				if (v.equalsIgnoreCase("solid") || v.equalsIgnoreCase("true")) tileCollide = true;
				else if (v.equalsIgnoreCase("none") || v.equalsIgnoreCase("false") || v.isEmpty()) { tileCollide = false; tileContacts = 0; }
				else throw new xTalkException("tileCollide is solid or none");
				changed(); return true;
			}
			case "tilecontacts": throw new xTalkException("Can't set the {0} of a {1}", "tileContacts", "sprite");
			case "walkspeed": {
				double s = number(p, v);
				if (!(s > 0) || Double.isInfinite(s)) throw new xTalkException("{0} must be above 0", "walkSpeed");
				if (s != walkSpeed) { Walk2D.speed(this, s); changed(); }
				return true;
			}
			case "walkways": { // (the next walk2D, or a new way on the way, goes by it)
				if (v.equalsIgnoreCase("free") || v.isEmpty()) walkWays = 0;
				else if (v.equals("8") || v.equals("4")) walkWays = v.charAt(0) - '0';
				else throw new xTalkException("walkWays is free, 8 or 4");
				changed(); return true;
			}
			case "walking": {
				if (!bool(p, v)) Walk2D.stop(this);
				else if (!Walk2D.walking(this)) throw new xTalkException("Use walk2D sprite … to … to set it walking");
				return true;
			}
			case "walkdirection": throw new xTalkException("Can't set the {0} of a {1}", "walkDirection", "sprite");
			case "obstacle": obstacle = bool(p, v); changed(); return true;
			case "walkanimation": walkAnimation = unquote(v); changed(); return true; // (from the next walk2D or turn on)
			case "idleanimation": idleAnimation = unquote(v); changed(); return true;
		}
		return false;
	}
	@Override public void setVisible(boolean in) { setVisibleInternal(in); changed(); }
	@Override public void setScript(String str) { super.setScript(str); changed(); }

	/** A tint's colour (0xFFRRGGBB), 0: none (empty, none or white, which multiplies by 1) */
	static int tintOf(String p, String v) throws xTalkException {
		int t = v.isEmpty() || v.equalsIgnoreCase("none") ? 0 : ONode3D.colour(p, v) | 0xFF000000;
		return t == 0xFFFFFFFF ? 0 : t;
	}
	/** Key colours (0xRRGGBB each) from a colour a line (or ; between them): r,g,b 0-255 or a colour's name; null: none */
	static int[] keyColorsOf(String p, String v) throws xTalkException {
		if (v.isEmpty() || v.equalsIgnoreCase("none")) return null;
		java.util.List<Integer> got = new java.util.ArrayList<>();
		for (String one : v.split("[\\r\\n;]+")) {
			String c = unquote(one.trim());
			if (c.isEmpty()) continue;
			int rgb = ONode3D.colour(p, c) & 0xFFFFFF;
			if (!got.contains(rgb)) got.add(rgb);
		}
		if (got.size() > MOST_KEYS) throw new xTalkException("keyColor takes 1 to 8 colours");
		if (got.isEmpty()) return null;
		int[] k = new int[got.size()];
		for (int i = 0; i < k.length; i++) k[i] = got.get(i);
		return k;
	}
	/** Group names, lower case, each once */
	static String[] groupsOf(String v) {
		java.util.List<String> g = new java.util.ArrayList<>();
		for (String s : v.split(",")) { String t = s.trim().toLowerCase(java.util.Locale.ROOT); if (!t.isEmpty() && !g.contains(t)) g.add(t); }
		return g.toArray(new String[0]);
	}
	private static String unquote(String v) { return v.length() > 1 && v.startsWith("\"") && v.endsWith("\"") ? v.substring(1, v.length() - 1) : v; }
	static String num(double v) { return ONode3D.num(v); }
	private static double number(String p, String v) throws xTalkException {
		try { return Double.parseDouble(v.trim()); }
		catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", p); }
	}
	private static double[] numbers(String p, String v, int count) throws xTalkException {
		String[] it = v.split(",");
		if (it.length != count) throw new xTalkException("{0} requires {1} numbers", p, Integer.toString(count));
		double[] out = new double[count];
		for (int i = 0; i < count; i++) out[i] = number(p, it[i]);
		return out;
	}
	private static boolean bool(String p, String v) throws xTalkException { return ONode3D.bool(p, v); }

	/** A copy with a new id in the same owner (duplicate sprite) */
	OSprite copy(int newId) {
		OSprite c = new OSprite(owner(), newId);
		c.name = name; c.x = x; c.y = y; c.w = w; c.h = h; c.rotation = rotation; c.scaleX = scaleX; c.scaleY = scaleY;
		c.flipH = flipH; c.flipV = flipV; c.smooth = smooth; c.pickable = pickable; c.looping = looping; c.opacity = opacity; c.blendMode = blendMode;
		c.depth = depth; c.icon = icon; c.animation = animation; c.frame = frame; c.animationRate = animationRate; c.fill = fill;
		c.region = region == null ? null : region.clone(); c.tint = tint;
		c.keyColors = keyColors == null ? null : keyColors.clone(); c.keyTolerance = keyTolerance; c.keyFeather = keyFeather;
		c.vx = vx; c.vy = vy; c.groups = groups.clone(); c.hitBox = hitBox == null ? null : hitBox.clone(); c.hitPixels = hitPixels; c.hitCircle = hitCircle;
		c.setVisibleInternal(getVisible());
		c.offscreenDelete = offscreenDelete; c.offscreenMargin = offscreenMargin; c.tileCollide = tileCollide; c.behaviorId = behaviorId;
		c.walkSpeed = walkSpeed; c.walkWays = walkWays; c.obstacle = obstacle; c.walkAnimation = walkAnimation; c.idleAnimation = idleAnimation;
		if (userProps != null) c.userProps = new java.util.LinkedHashMap<>(userProps);
		States.copy(this, c); // (its state and states, its time from 0: STATE-MACHINE-SPEC-ja.md §3.2)
		c.setScriptQuietly(String.join("\n", scriptList));
		return c;
	}
	private void setScriptQuietly(String s) { boolean was = owner() != null && owner().changed; setScript(s); if (owner() != null) owner().changed = was; }

	// ================================================================== saving (§7.1)

	static final java.util.Set<String> KNOWN_ATTRIBUTES = java.util.Set.of("id", "name", "loc", "width", "height", "rotation",
		"scale", "flipH", "flipV", "opacity", "visible", "depth", "icon", "animation", "frame", "animationRate", "looping",
		"fill", "velocity", "group", "hitBox", "hitTest", "hitShape", "pickable", "smooth", "offscreen", "offscreenMargin", "template", "tileCollide",
		"blendingMode", "region", "tint", "keyColor", "keyTolerance", "keyFeather", "walkSpeed", "walkWays", "obstacle", "walkAnimation", "idleAnimation");

	void writeXML(XmlOut w2) throws XmlException {
		w2.writeStartElement("sprite");
		w2.writeAttribute("id", Integer.toString(id));
		if (!name.isEmpty()) w2.writeAttribute("name", name);
		w2.writeAttribute("loc", num(x) + "," + num(y));
		if (w >= 0) w2.writeAttribute("width", num(w));
		if (h >= 0) w2.writeAttribute("height", num(h));
		if (rotation != 0) w2.writeAttribute("rotation", num(rotation));
		if (scaleX != 1 || scaleY != 1) w2.writeAttribute("scale", property("scale"));
		if (flipH) w2.writeAttribute("flipH", "true");
		if (flipV) w2.writeAttribute("flipV", "true");
		if (opacity != 100) w2.writeAttribute("opacity", num(opacity));
		if (blendMode != BlendModes.COPY) w2.writeAttribute("blendingMode", BlendModes.name(blendMode));
		if (!getVisible()) w2.writeAttribute("visible", "false");
		if (depth != 0) w2.writeAttribute("depth", num(depth));
		if (!icon.isEmpty()) w2.writeAttribute("icon", icon);
		if (!animation.isEmpty()) w2.writeAttribute("animation", animation);
		if (frame > 0) w2.writeAttribute("frame", Integer.toString(frame));
		if (animationRate > 0) w2.writeAttribute("animationRate", num(animationRate));
		if (!looping) w2.writeAttribute("looping", "false");
		if (fill != 0) w2.writeAttribute("fill", property("fill"));
		if (region != null) w2.writeAttribute("region", property("region"));
		if (tint != 0) w2.writeAttribute("tint", property("tint"));
		if (keyColors != null) w2.writeAttribute("keyColor", property("keycolor").replace('\n', ';'));
		if (keyTolerance != 0) w2.writeAttribute("keyTolerance", Integer.toString(keyTolerance));
		if (keyFeather != 0) w2.writeAttribute("keyFeather", Integer.toString(keyFeather));
		if (vx != 0 || vy != 0) w2.writeAttribute("velocity", property("velocity"));
		if (groups.length > 0) w2.writeAttribute("group", property("group"));
		if (hitBox != null) w2.writeAttribute("hitBox", property("hitbox"));
		if (hitPixels) w2.writeAttribute("hitTest", "pixels");
		if (hitCircle) w2.writeAttribute("hitShape", "circle");
		if (!pickable) w2.writeAttribute("pickable", "false");
		if (smooth) w2.writeAttribute("smooth", "true");
		if (offscreenDelete) w2.writeAttribute("offscreen", "delete");
		if (tileCollide) w2.writeAttribute("tileCollide", "solid");
		if (offscreenMargin != 64) w2.writeAttribute("offscreenMargin", num(offscreenMargin));
		if (walkSpeed != 100) w2.writeAttribute("walkSpeed", num(walkSpeed)); // (PATHFINDING-2D-SPEC-ja.md §6; an older reader keeps them unknown)
		if (walkWays != 0) w2.writeAttribute("walkWays", Integer.toString(walkWays));
		if (obstacle) w2.writeAttribute("obstacle", "true");
		if (!walkAnimation.isEmpty()) w2.writeAttribute("walkAnimation", walkAnimation);
		if (!idleAnimation.isEmpty()) w2.writeAttribute("idleAnimation", idleAnimation);
		if (behaviorId != 0) w2.writeAttribute("template", Integer.toString(behaviorId));
		XmlKeep.writeAttributes(w2, keptAttrs);
		if (scriptList != null && !String.join("", scriptList).isEmpty()) { w2.writeStartElement("script"); w2.writeCharacters(String.join("\n", scriptList)); w2.writeEndElement(); }
		writeUserProps(w2);
		XmlKeep.write(w2, keptXml, null);
		w2.writeEndElement();
	}

	/** The owner's sprites element (§7.1): written only when it has sprites or a layer setting of its own */
	static void writeLayer(OCardBase owner, XmlOut w) throws XmlException {
		boolean settings = owner.spriteLayer != 0 || owner.spriteScrollX != 0 || owner.spriteScrollY != 0 || !owner.hitGroups.isEmpty()
			|| owner.spriteZoom != 1 || !owner.spriteFollow.isEmpty() || owner.spriteBounds != null || owner.spriteFollowRect != null || owner.walkCell != 0 || cameraSettings(owner);
		boolean kept = false;
		for (OSprite s : owner.sprites) if (!s.spawned) kept = true;
		for (OTileLayer l : owner.tileLayers) if (!l.spawned) kept = true;
		if (!owner.pictureLayers.isEmpty()) kept = true;
		for (OEmitter e : owner.emitters) if (!e.spawned) kept = true;
		if (!kept && !settings && owner.lastSpriteId == 0 && owner.keptSpriteAttrs == null && owner.keptSpriteXml == null) return;
		w.writeStartElement("sprites");
		if (owner.spriteLayer != 0) w.writeAttribute("layer", Integer.toString(owner.spriteLayer));
		if (owner.spriteScrollX != 0 || owner.spriteScrollY != 0) w.writeAttribute("scroll", num(owner.spriteScrollX) + "," + num(owner.spriteScrollY));
		if (owner.spriteZoom != 1) w.writeAttribute("zoom", num(owner.spriteZoom));
		if (!owner.spriteFollow.isEmpty()) w.writeAttribute("follow", owner.spriteFollow);
		if (owner.spriteBounds != null) w.writeAttribute("bounds", num(owner.spriteBounds[0]) + "," + num(owner.spriteBounds[1]) + "," + num(owner.spriteBounds[2]) + "," + num(owner.spriteBounds[3]));
		if (!owner.hitGroups.isEmpty()) w.writeAttribute("hitGroups", owner.hitGroups);
		// how the view follows (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1, §7): written only when not the default
		if (owner.spriteFollowLag != 0) w.writeAttribute("followLag", num(owner.spriteFollowLag));
		if (owner.spriteDeadzoneW != 0 || owner.spriteDeadzoneH != 0) w.writeAttribute("deadzone", num(owner.spriteDeadzoneW) + "," + num(owner.spriteDeadzoneH));
		if (owner.spriteLookAheadX != 0 || owner.spriteLookAheadY != 0) w.writeAttribute("lookAhead", num(owner.spriteLookAheadX) + "," + num(owner.spriteLookAheadY));
		if (!owner.spritePixelSnap) w.writeAttribute("pixelSnap", "false");
		double[] fr = owner.spriteFollowRect; // (an older reader keeps it unknown: the view centred on the whole card)
		if (fr != null) w.writeAttribute("followRect", num(fr[0]) + "," + num(fr[1]) + "," + num(fr[2]) + "," + num(fr[3]));
		if (owner.walkCell != 0) w.writeAttribute("walkCell", num(owner.walkCell)); // (walk2D on a card without tile layers)
		int top = owner.lastSpriteId;
		for (OSprite s : owner.sprites) if (!s.spawned) top = Math.max(top, s.id);
		for (OTileLayer l : owner.tileLayers) if (!l.spawned) top = Math.max(top, l.id);
		for (OPictureLayer l : owner.pictureLayers) top = Math.max(top, l.id);
		for (OEmitter e : owner.emitters) if (!e.spawned) top = Math.max(top, e.id);
		if (top > 0) w.writeAttribute("lastId", Integer.toString(top));
		XmlKeep.writeAttributes(w, owner.keptSpriteAttrs);
		for (OTileLayer l : owner.tileLayers) { if (l.spawned) continue; w.writeCharacters("\n\t\t\t"); l.writeXML(w); }
		for (OPictureLayer l : owner.pictureLayers) { w.writeCharacters("\n\t\t\t"); l.writeXML(w); }
		for (OEmitter e : owner.emitters) { if (e.spawned) continue; w.writeCharacters("\n\t\t\t"); e.writeXML(w); } // (particle emitters: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4)
		for (OSprite s : owner.sprites) { if (s.spawned) continue; w.writeCharacters("\n\t\t\t"); s.writeXML(w); } // (spawned ones are not kept)
		XmlKeep.write(w, owner.keptSpriteXml, null);
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
		w.writeCharacters("\n\t\t");
	}
	static final java.util.Set<String> LAYER_ATTRIBUTES = java.util.Set.of("layer", "scroll", "lastId", "hitGroups", "zoom", "follow", "bounds", "followLag", "deadzone", "lookAhead", "pixelSnap", "followRect", "walkCell");
	private static boolean cameraSettings(OCardBase o) {
		return o.spriteFollowLag != 0 || o.spriteDeadzoneW != 0 || o.spriteDeadzoneH != 0 || o.spriteLookAheadX != 0 || o.spriteLookAheadY != 0 || !o.spritePixelSnap;
	}
	/** Reads the sprites element (the reader at its start, left at its end) */
	static void readLayer(XmlIn r, OCardBase owner) throws XmlException {
		try { owner.spriteLayer = Math.max(0, Integer.parseInt(attr(r, "layer", "0").trim())); } catch (NumberFormatException e) { }
		double[] sc = decimals(attr(r, "scroll", ""), 2);
		if (sc != null) { owner.spriteScrollX = sc[0]; owner.spriteScrollY = sc[1]; }
		double z = decimal(attr(r, "zoom", "1"), 1);
		owner.spriteZoom = z >= 0.1 && z <= 10 ? z : 1;
		owner.spriteFollow = attr(r, "follow", "");
		owner.spriteBounds = decimals(attr(r, "bounds", ""), 4);
		try { owner.lastSpriteId = Math.max(0, Integer.parseInt(attr(r, "lastId", "0").trim())); } catch (NumberFormatException e) { }
		owner.hitGroups = attr(r, "hitGroups", "");
		double lag = decimal(attr(r, "followLag", "0"), 0);
		owner.spriteFollowLag = lag >= 0 && lag <= 0.99 ? lag : 0;
		double[] dz = decimals(attr(r, "deadzone", ""), 2);
		if (dz != null && dz[0] >= 0 && dz[1] >= 0) { owner.spriteDeadzoneW = dz[0]; owner.spriteDeadzoneH = dz[1]; }
		double[] la = decimals(attr(r, "lookAhead", ""), 2);
		if (la != null) { owner.spriteLookAheadX = la[0]; owner.spriteLookAheadY = la[1]; }
		owner.spritePixelSnap = !"false".equals(attr(r, "pixelSnap", "true"));
		double[] fr = decimals(attr(r, "followRect", ""), 4);
		owner.spriteFollowRect = fr != null && fr[2] > fr[0] && fr[3] > fr[1] ? fr : null;
		double wc = decimal(attr(r, "walkCell", "0"), 0);
		owner.walkCell = wc >= 2 && wc <= 1000 ? wc : 0;
		owner.keptSpriteAttrs = XmlKeep.unknownAttributes(r, LAYER_ATTRIBUTES);
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				if (r.getLocalName().equals("sprite")) owner.sprites.add(readXML(r, owner));
				else if (r.getLocalName().equals("tilelayer")) { OTileLayer l = OTileLayer.readXML(r, owner); if (l != null) owner.tileLayers.add(l); }
				else if (r.getLocalName().equals("picturelayer")) owner.pictureLayers.add(OPictureLayer.readXML(r, owner)); // (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3)
				else if (r.getLocalName().equals("emitter")) owner.emitters.add(OEmitter.readXML(r, owner)); // (particle emitters: §4)
				else owner.keptSpriteXml = XmlKeep.add(owner.keptSpriteXml, r); // (a later HyperZebra's element in it: kept)
			} else if (e == XmlIn.END_ELEMENT && r.getLocalName().equals("sprites")) break;
		}
	}

	static OSprite readXML(XmlIn r, OCardBase owner) throws XmlException {
		int id = 0;
		try { id = Integer.parseInt(attr(r, "id", "0").trim()); } catch (NumberFormatException e) { }
		OSprite s = new OSprite(owner, id);
		s.name = attr(r, "name", "");
		double[] loc = decimals(attr(r, "loc", "0,0"), 2);
		if (loc != null) { s.x = loc[0]; s.y = loc[1]; }
		s.w = decimal(attr(r, "width", "-1"), -1); s.h = decimal(attr(r, "height", "-1"), -1);
		s.rotation = decimal(attr(r, "rotation", "0"), 0);
		String sc = attr(r, "scale", "1");
		double[] sc2 = decimals(sc, 2);
		if (sc2 != null) { s.scaleX = sc2[0]; s.scaleY = sc2[1]; } else s.scaleX = s.scaleY = decimal(sc, 1);
		s.flipH = "true".equals(attr(r, "flipH", "")); s.flipV = "true".equals(attr(r, "flipV", ""));
		s.opacity = Math.max(0, Math.min(100, decimal(attr(r, "opacity", "100"), 100)));
		s.blendMode = BlendModes.read(attr(r, "blendingMode", "copy"));
		s.setVisibleInternal(!"false".equals(attr(r, "visible", "")));
		s.depth = decimal(attr(r, "depth", "0"), 0);
		s.icon = attr(r, "icon", ""); s.animation = attr(r, "animation", "");
		s.frame = (int) Math.max(0, decimal(attr(r, "frame", "0"), 0));
		s.animationRate = Math.max(0, decimal(attr(r, "animationRate", "0"), 0));
		s.looping = !"false".equals(attr(r, "looping", ""));
		String f = attr(r, "fill", "");
		if (!f.isEmpty()) try { s.fill = ONode3D.colour("fill", f); } catch (xTalkException e) { }
		double[] rg = decimals(attr(r, "region", ""), 4);
		if (rg != null && rg[2] > rg[0] && rg[3] > rg[1]) s.region = rg;
		String tn = attr(r, "tint", "");
		// (not by setProperty: its changed() would look for the picture before the stack's icons are read, and keep none)
		if (!tn.isEmpty()) try { s.tint = tintOf("tint", tn.trim()); } catch (xTalkException e) { }
		String kc = attr(r, "keyColor", "");
		if (!kc.isEmpty()) try { s.keyColors = keyColorsOf("keyColor", kc.trim()); } catch (xTalkException e) { }
		s.keyTolerance = (int) Math.max(0, Math.min(255, decimal(attr(r, "keyTolerance", "0"), 0)));
		s.keyFeather = (int) Math.max(0, Math.min(255, decimal(attr(r, "keyFeather", "0"), 0)));
		double[] v = decimals(attr(r, "velocity", ""), 2);
		if (v != null) { s.vx = v[0]; s.vy = v[1]; }
		String g = attr(r, "group", "");
		if (!g.isEmpty()) s.groups = groupsOf(g);
		s.hitBox = decimals(attr(r, "hitBox", ""), 4);
		s.hitPixels = "pixels".equals(attr(r, "hitTest", ""));
		s.hitCircle = "circle".equals(attr(r, "hitShape", ""));
		s.pickable = !"false".equals(attr(r, "pickable", ""));
		s.smooth = "true".equals(attr(r, "smooth", ""));
		s.offscreenDelete = "delete".equals(attr(r, "offscreen", ""));
		s.tileCollide = "solid".equals(attr(r, "tileCollide", ""));
		s.offscreenMargin = Math.max(0, decimal(attr(r, "offscreenMargin", "64"), 64));
		s.behaviorId = (int) Math.max(0, decimal(attr(r, "template", "0"), 0));
		double ws = decimal(attr(r, "walkSpeed", "100"), 100);
		s.walkSpeed = ws > 0 && !Double.isInfinite(ws) ? ws : 100;
		String ww = attr(r, "walkWays", "").trim();
		s.walkWays = ww.equals("8") ? 8 : ww.equals("4") ? 4 : 0;
		s.obstacle = "true".equals(attr(r, "obstacle", ""));
		s.walkAnimation = attr(r, "walkAnimation", ""); s.idleAnimation = attr(r, "idleAnimation", "");
		s.keptAttrs = XmlKeep.unknownAttributes(r, KNOWN_ATTRIBUTES);
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				String n = r.getLocalName();
				if (n.equals("script")) { String t = r.getElementText(); s.scriptList = new java.util.ArrayList<String>(java.util.Arrays.asList(t.split("\n", -1))); }
				else if (n.equals("userProps")) s.readUserProps(r);
				else s.keptXml = XmlKeep.add(s.keptXml, r); // (a later HyperZebra's: kept)
			} else if (e == XmlIn.END_ELEMENT && r.getLocalName().equals("sprite")) break;
		}
		s.revision = 0; // (its part rectangle is made when first needed: the stack's pictures are not all read yet)
		return s;
	}
	private static String attr(XmlIn r, String k, String fallback) { String v = r.getAttributeValue(null, k); return v == null ? fallback : v; }
	private static double decimal(String t, double fallback) { try { return Double.parseDouble(t.trim()); } catch (NumberFormatException e) { return fallback; } }
	private static double[] decimals(String t, int count) {
		if (t == null || t.isBlank()) return null;
		String[] it = t.split(",");
		if (it.length != count) return null;
		double[] out = new double[count];
		for (int i = 0; i < count; i++) { try { out[i] = Double.parseDouble(it[i].trim()); } catch (NumberFormatException e) { return null; } }
		return out;
	}
}
