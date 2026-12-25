import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tweens (TWEEN-SPEC-ja.md): {@code tween the loc of sprite "Boy" to 320,200 in 0.5 seconds} takes a property from its value
 * now to another over a time, as a set that takes its time; {@code tween "score" from 0 to 1200 in 1 second} does it with a
 * value of its own, which goes to the object whose script wrote it ({@code tweenStep}). At the end {@code tweenDone}.
 * <p>
 * Where a tween is comes from the game clock ({@link GameClock}: still while the game is paused or the card edited) at each
 * look, never from the value before, so a part whose place is a whole number does not drift. On a card whose game loop ticks
 * they are stepped in the tick, after stepFrame and before the sprites' own motion ({@link #step}); on any other card about 60
 * times a second by an action of their own ({@link #poll}); and while a handler waits ({@link #pollInWait}).
 * <p>
 * The values on the way do not make the card one with changes to save; the last one does, as a set. A property has one tween
 * at a time: a later tween or a set of it takes it over ({@link #wasSet}). When the card is left its tweens end at their last
 * value ({@link #leave}), so a stack is never left with a part halfway.
 */
final class Tweens {
	private Tweens() {}

	/** At most this many at once (the spawnLimit's default) */
	static final int MAX = 20_000;
	/** Between two looks on a card whose game loop does not tick */
	private static final long PERIOD = 16_000_000L;

	/** How long, after what wait, how many times (0: until stopped), there and back, the curve */
	record Timing(double seconds, double delay, int loops, boolean back, Easing easing) {
		double once() { return back ? 2 * seconds : seconds; }
		double total() { return loops == 0 ? Double.POSITIVE_INFINITY : loops * once(); }
	}

	/** TURN: a 3D node's turn to another the short way; SPIN: by an angle about each axis (more than a whole turn too); BLEND:
	 *  the 3D picture from one camera to another (tween the camera of this card: CameraBlend3D) */
	private enum Kind { NUMBERS, COLOUR, TURN, SPIN, BLEND }

	private static final class Tween {
		/** the object and its property (lower case); null and "" for a value of its own */
		final OObject object;
		final String property, name;
		/** the object whose script wrote it, and the card shown then */
		final OObject asker;
		final OCard home;
		final Timing time;
		Kind kind;
		double[] from, to, by;
		/** the first value as it was written or read, the last one as it was written (null: worked out) */
		String fromText, toText;
		boolean fromGiven;
		/** on the game clock: when it starts to move (after its delay) */
		long begins;
		/** it has started to move */
		boolean moving;
		/** takes whole numbers only (rounded as it is set); its colour is written #AARRGGBB; set without text */
		boolean whole, hash, direct;
		/** a setProp handler takes it: what that handler changes is the script's own change */
		boolean handled;
		/** what it holds (see {@link #claim}) */
		int bits;
		/** BLEND: the change of camera it steps */
		CameraBlend3D.Blend blend;
		String key;
		boolean gone;
		Tween(OObject object, String property, String name, OObject asker, OCard home, Timing time) {
			this.object = object; this.property = property; this.name = name; this.asker = asker; this.home = home; this.time = time;
		}
	}
	/** A message to send once the values are in; last: of a tween that is over */
	private record Say(OObject to, String message, String[] params, Tween tween, boolean last) {}

	/** All of them, in the order they were started; those of an object */
	private static final List<Tween> all = new ArrayList<>();
	private static final IdentityHashMap<OObject, List<Tween>> of = new IdentityHashMap<>();
	/** The one whose value is being set now, and by which thread (its own set does not end it) */
	private static volatile Tween applying;
	private static volatile Thread applyingThread;
	private static volatile boolean queued;
	private static long queuedAt;
	private static volatile long lastStep = Long.MIN_VALUE / 2;
	private static boolean advancing;
	private static int looks;

	static synchronized boolean none() { return all.isEmpty(); }
	static synchronized int count() { return all.size(); }
	private static synchronized List<Tween> snapshot() { return all.isEmpty() ? List.of() : new ArrayList<>(all); }
	private static synchronized void add(Tween t) {
		all.add(t);
		if (t.object != null) of.computeIfAbsent(t.object, o -> new ArrayList<>(2)).add(t);
	}
	private static synchronized void remove(Tween t) {
		if (t.gone) return;
		t.gone = true;
		all.remove(t);
		forget(t);
	}
	private static void forget(Tween t) {
		if (t.kind == Kind.BLEND) CameraBlend3D.end(t.blend); // (over, stopped or taken over: the new camera's own picture)
		List<Tween> mine = t.object == null ? null : of.get(t.object);
		if (mine != null && mine.remove(t) && mine.isEmpty()) of.remove(t.object);
	}
	/** Many at once (all.remove of each was a search of its own) */
	private static synchronized void removeAll(List<Tween> some) {
		if (some.isEmpty()) return;
		for (Tween t : some) if (!t.gone) { t.gone = true; forget(t); }
		all.removeIf(t -> t.gone);
	}

	// ================================================================== tween … (§3.1, §3.2)

	/** Properties that are a number at times but nothing to go through on the way (what a thing is, not how it looks) */
	private static final Set<String> NOT_MOVED = Set.of("text", "script", "name", "id", "number", "partnumber", "icon", "family",
		"layer", "menuhistory", "selectedline", "htmltext", "rtftext", "visible", "behavior", "template", "tweening", "reverbsize");

	/**
	 * tween the property of object [from] to|by …: the property now, checked here - an error is the statement's, none comes on
	 * the way. With from the object has that value at once, also while the delay lasts.
	 */
	static void start(OObject o, String written, String name, String from, String to, boolean by, Timing time, OObject asker, OObject target,
			MemoryData mem) throws xTalkException {
		OCard cd = current();
		if (cd == null) return;
		String p = written.toLowerCase(Locale.ROOT);
		checkTime(time);
		if (NOT_MOVED.contains(p) && o.userProp(p) == null) throw new xTalkException("tween can't move the {0} of a {1}", written, o.typeName());
		Tween t = new Tween(o, p, name, asker, cd, time);
		claim(t);
		if (o instanceof OSprite && (t.bits & (X | Y)) != 0) Walk2D.wasSet(o, "loc"); // (a sprite that walks by itself: the later one has it, PATHFINDING-2D-SPEC-ja.md §5)
		t.fromGiven = from != null;
		t.handled = TTalk.setPropHandled(o, p);
		settle(); // (one of its own that is over by now is done first)
		if (p.equals("camera") && CameraBlend3D.partOf(o) != null) { blend(t, o, written, from, to, by, cd); return; }
		String now = TUtil.getProperty(written, o, target, mem);
		if (now == null) now = "";
		if (o instanceof ONode3D n && (p.equals("rotation") || p.equals("quaternion") || p.equals("worldrotation"))) {
			t.kind = by ? Kind.SPIN : Kind.TURN;
			int count = p.equals("quaternion") ? 4 : 3;
			if (by) { t.by = numbers(to); if (t.by == null || t.by.length != 3) throw counts(written, 3, to); }
			else { t.to = turn(written, to, count); t.toText = to; }
			t.from = from == null ? turnNow(n, p) : turn(written, from, count);
		} else if (colourProperty(o, p, now, to)) {
			if (by) throw new xTalkException("tween can't move the {0} of a {1}", written, o.typeName());
			t.kind = Kind.COLOUR;
			t.hash = o instanceof OShape || now.startsWith("#");
			t.to = colour(to);
			if (t.to == null) throw new xTalkException("{0} needs a colour (r,g,b)", written);
			t.toText = to;
			t.from = colour(from == null ? now : from);
			if (t.from == null) throw from == null ? noValueNow(written, now) : new xTalkException("{0} needs a colour (r,g,b)", written);
		} else {
			t.kind = Kind.NUMBERS;
			t.whole = wholeNumbers(o, p);
			t.from = numbers(from == null ? now : from);
			double[] goal = numbers(to);
			if (goal == null) throw new xTalkException("tween needs a number for its {0}: {1}", by ? "by" : "to", to);
			if (t.from == null) throw from == null ? noValueNow(written, now) : new xTalkException("tween needs a number for its {0}: {1}", "from", from);
			boolean spread = p.equals("scale"); // (one number is all its axes)
			if (spread && goal.length == 1 && t.from.length > 1) goal = same(goal[0], t.from.length);
			if (spread && t.from.length == 1 && goal.length > 1) t.from = same(t.from[0], goal.length);
			if (goal.length != t.from.length) throw counts(written, t.from.length, to);
			if (by) t.by = goal;
			else {
				if (t.whole) for (int i = 0; i < goal.length; i++) goal[i] = (double) (long) goal[i]; // (as set takes them)
				if (o instanceof ONode3D && p.equals("view") && goal.length == 7) // (a camera's turn the near way round: FOLLOW-CAMERA-3D-SPEC-ja.md §3.5)
					for (int i = 3; i < 6; i++) goal[i] = t.from[i] + FollowView3D.wrap(goal[i] - t.from[i]);
				t.to = goal; t.toText = to;
			}
			if (o instanceof OShape && p.equals("opacity") && o.userProp(p) == null) {
				double end = by ? t.from[0] + goal[0] : goal[0];
				if (end < 0 || end > 100) throw new xTalkException("opacity must be between 0 and 100");
			}
			t.direct = o.userProp(p) == null && (o instanceof OSprite && (p.equals("loc") || p.equals("location") || p.equals("rotation") || p.equals("scale") || p.equals("opacity"))
				|| o instanceof ONode3D && (p.equals("position") || p.equals("loc3d") || p.equals("scale") || p.equals("view") && t.from.length == 7));
		}
		t.fromText = from == null ? now : from;
		work(t);
		// the first value in: with from the object goes there; without it the same value again, to see that it can be set
		if (!t.handled || from != null) {
			boolean[] was = marks(cd);
			try { setText(t, t.fromText); }
			finally { if (!t.handled) unmark(cd, was); }
		}
		List<Tween> over = new ArrayList<>();
		synchronized (Tweens.class) {
			List<Tween> mine = of.get(o);
			if (mine != null) for (Tween other : mine) if (conflicts(other, t.bits, t.key)) over.add(other);
		}
		removeAll(over);
		begin(t, cd);
	}

	/**
	 * tween the camera of this card [from "A"] to "B": the camera is B at once, and the picture goes from what was shown (from
	 * A's) to B's over the time (FOLLOW-CAMERA-3D-SPEC-ja.md §3.4). A later change of the camera ends it, as a set ends a tween.
	 */
	private static void blend(Tween t, OObject o, String written, String from, String to, boolean by, OCard cd) throws xTalkException {
		if (by) throw new xTalkException("tween can't move the {0} of a {1}", written, o.typeName());
		t.kind = Kind.BLEND;
		t.from = new double[] {0};
		t.to = new double[] {1};
		t.fromText = TUtil.getProperty(written, o, o, null);
		t.toText = to;
		t.fromGiven = true;
		CameraBlend3D.Blend b = CameraBlend3D.before(o, from);
		setText(t, to); // (the camera from now on: an error is the statement's; a blend of it on the way ends here)
		t.blend = b;
		CameraBlend3D.begin(b);
		List<Tween> over = new ArrayList<>();
		synchronized (Tweens.class) {
			List<Tween> mine = of.get(o);
			if (mine != null) for (Tween other : mine) if (conflicts(other, t.bits, t.key)) over.add(other);
		}
		removeAll(over);
		begin(t, cd);
	}

	/** tween name from … to … in …: a value of its own, sent to the object whose script wrote it */
	static void startValue(String name, String from, String to, boolean by, Timing time, OObject asker) throws xTalkException {
		OCard cd = current();
		if (cd == null) return;
		checkTime(time);
		settle();
		Tween t = new Tween(null, "", name, asker, cd, time);
		t.fromGiven = true;
		t.from = numbers(from);
		double[] goal = numbers(to);
		if (t.from != null && goal != null) {
			t.kind = Kind.NUMBERS;
			if (goal.length != t.from.length) throw new xTalkException("tween needs as many numbers as the {0} has ({1}): {2}", "from", Integer.toString(t.from.length), to);
			if (by) t.by = goal; else { t.to = goal; t.toText = to; }
		} else {
			t.kind = Kind.COLOUR;
			double[] a = t.from == null ? colour(from) : t.from, b = by ? null : colour(to);
			if (a == null || colour(from) == null) throw new xTalkException("tween needs a number for its {0}: {1}", "from", from);
			if (b == null) throw new xTalkException("tween needs a number for its {0}: {1}", by ? "by" : "to", to);
			t.from = colour(from); t.to = b; t.toText = to;
		}
		t.fromText = from;
		work(t);
		List<Tween> over = new ArrayList<>();
		for (Tween other : snapshot()) if (other.object == null && other.name.equalsIgnoreCase(name)) over.add(other);
		removeAll(over);
		begin(t, cd);
	}

	private static void checkTime(Timing time) throws xTalkException {
		if (time.loops == 0 && !(time.seconds > 0)) throw new xTalkException("A tween that loops until it is stopped needs a time above 0");
		if (count() >= MAX) throw new xTalkException("Too many tweens ({0})", Integer.toString(MAX));
	}
	private static void begin(Tween t, OCard cd) {
		t.begins = GameClock.now() + Math.round(t.time.delay * 1e9);
		t.moving = !(t.time.delay > 0);
		if (!(t.time.delay > 0) && !(t.time.total() > 0) || !shown(t, cd)) { // (no time, or an object of a card not shown: as a set)
			if (t.object != null) put(t, t.time.back ? 0 : 1, true);
			List<Say> says = new ArrayList<>();
			says(t, says, says);
			post(cd, says);
			return;
		}
		add(t);
	}
	/** Where by ends, from where it starts */
	private static void work(Tween t) {
		if (t.by == null || t.kind != Kind.NUMBERS) return;
		t.to = new double[t.from.length];
		for (int i = 0; i < t.to.length; i++) t.to[i] = t.whole ? Math.rint(t.from[i] + t.by[i]) : t.from[i] + t.by[i];
	}
	/** Its delay is over: without from it starts at what the property is now */
	private static void startMoving(Tween t) {
		t.moving = true;
		if (t.object == null || t.fromGiven || !(t.time.delay > 0)) return;
		try {
			if (t.kind == Kind.TURN || t.kind == Kind.SPIN) { t.from = turnNow((ONode3D) t.object, t.property); return; }
			String now = TUtil.getProperty(t.property, t.object, t.object, null);
			double[] v = t.kind == Kind.COLOUR ? colour(now) : numbers(now);
			if (v != null && t.kind == Kind.NUMBERS && v.length == 1 && t.from.length > 1 && t.property.equals("scale")) v = same(v[0], t.from.length);
			if (v == null || v.length != t.from.length) return; // (what it was when the tween was written, then)
			t.from = v; t.fromText = now;
			work(t);
		} catch (xTalkException | RuntimeException e) { /* (as above) */ }
	}

	private static xTalkException counts(String property, int wanted, String value) {
		return new xTalkException("tween needs as many numbers as the {0} has ({1}): {2}", property, Integer.toString(wanted), value);
	}
	private static xTalkException noValueNow(String property, String now) {
		return new xTalkException("The {0} is no number or colour now ({1}): give the tween its first value with from", property, now);
	}
	private static double[] same(double v, int n) { double[] a = new double[n]; java.util.Arrays.fill(a, v); return a; }

	// ================================================================== values

	/** The numbers of a comma list, or null when one of them is none */
	private static double[] numbers(String s) {
		if (s == null || s.isBlank()) return null;
		String[] it = s.split(",", -1);
		double[] v = new double[it.length];
		for (int i = 0; i < v.length; i++) {
			String x = it[i].trim();
			if (x.isEmpty() || !(Character.isDigit(x.charAt(x.length() - 1)) || x.charAt(x.length() - 1) == '.')) return null; // (Java also takes 1d, 1f, NaN)
			try { v[i] = Double.parseDouble(x); } catch (NumberFormatException e) { return null; }
			if (!Double.isFinite(v[i])) return null;
		}
		return v;
	}
	/** A number as a script sees it: six decimals at most, no exponent */
	static String text(double v) {
		double r = Math.round(v * 1e6) / 1e6 + 0.0; // (no "-0")
		if (r == Math.floor(r) && Math.abs(r) < 1e15) return Long.toString((long) r);
		String s = Double.toString(r);
		return s.indexOf('E') < 0 ? s : java.math.BigDecimal.valueOf(r).stripTrailingZeros().toPlainString();
	}

	private static boolean colourProperty(OObject o, String p, String now, String to) {
		boolean own = o.userProp(p) != null;
		if (p.equals("keycolor")) return false;
		boolean named = p.endsWith("color") || p.endsWith("colour") || p.equals("fill") || p.equals("stroke") || p.equals("tint") || p.equals("emissive")
			|| p.equals("gradientstart") || p.equals("gradientend");
		// (a script's own property: a colour only when it is not numbers - theColor "red", "#ff0000")
		return own ? numbers(now) == null && colour(now) != null && colour(to) != null : named;
	}
	/** red, green, blue and alpha (0 to 255) of a colour's text, or null when it is none */
	private static double[] colour(String s) {
		String v = s == null ? "" : s.trim();
		if (v.isEmpty() || v.equalsIgnoreCase("none")) return null;
		if (v.indexOf(',') > 0) {
			double[] n = numbers(v);
			if (n == null || n.length != 3 && n.length != 4) return null;
			double most = 0;
			for (double x : n) { if (x < 0 || x > 65535) return null; most = Math.max(most, x); }
			double by = most > 255 ? 256 : 1; // (the older 16-bit form: TUtil.colorValue)
			return new double[] {Math.floor(n[0] / by), Math.floor(n[1] / by), Math.floor(n[2] / by), n.length == 4 ? Math.floor(n[3] / by) : 255};
		}
		java.awt.Color c = OShape.color(v);
		if (c == null) return null;
		// (OShape.color gives black for a word that is no colour)
		if ((c.getRGB() & 0xFFFFFF) == 0 && c.getAlpha() == 255 && !v.equalsIgnoreCase("black") && !v.matches("(#|0[xX])?[fF]{0,2}0+")) return null;
		return new double[] {c.getRed(), c.getGreen(), c.getBlue(), c.getAlpha()};
	}
	private static String colourText(double[] c, boolean hash) {
		int r = channel(c[0]), g = channel(c[1]), b = channel(c[2]), a = channel(c[3]);
		if (!hash) return r + "," + g + "," + b;
		String h = Long.toHexString(0x100000000L | (long) a << 24 | r << 16 | g << 8 | b).substring(1);
		return "#" + h.toUpperCase(Locale.ROOT);
	}
	private static int channel(double v) { return (int) Math.max(0, Math.min(255, Math.round(v))); }

	/** A 3D turn written as degrees x,y,z or as a quaternion */
	private static double[] turn(String property, String value, int count) throws xTalkException {
		double[] v = numbers(value);
		if (v == null || v.length != count) throw counts(property, count, value);
		return doubles(count == 4 ? Math3D.quatNormalize(floats(v)) : Math3D.quatFromEuler((float) v[0], (float) v[1], (float) v[2]));
	}
	private static double[] turnNow(ONode3D n, String p) { return doubles(n.turnNow(p.equals("worldrotation"))); }
	private static float[] floats(double[] v) { float[] f = new float[v.length]; for (int i = 0; i < f.length; i++) f[i] = (float) v[i]; return f; }
	private static double[] doubles(float[] v) { double[] d = new double[v.length]; for (int i = 0; i < d.length; i++) d[i] = v[i]; return d; }

	/** The properties of parts, cards and windows that hold whole numbers (TUtil.setPropertyNow cuts a fraction off) */
	private static final Set<String> WHOLE = Set.of("loc", "location", "left", "top", "right", "bottom", "topleft", "botright", "bottomright",
		"rect", "rectangle", "width", "height", "textsize", "textheight", "titlewidth", "linesize", "opacity", "blendlevel", "blendinglevel",
		"scroll", "hscroll", "vscroll", "startvalue", "endvalue", "thumbsize", "thumbposition", "lineinc", "pageinc");
	private static boolean wholeNumbers(OObject o, String p) {
		return WHOLE.contains(p) && o.userProp(p) == null && !(o instanceof OSprite || o instanceof ONode3D || o instanceof OEmitter || o instanceof OPictureLayer || o instanceof OTileLayer);
	}

	// ================================================================== what a property holds (§5)

	private static final int X = 1, Y = 2, W = 4, H = 8, PLACE3D = 16, TURN3D = 32;

	/** The properties that are the same thing: the place of a part across and down, its width and height, a 3D node's place
	 *  and turn; the rest by their name (an object's two names for one property as one) */
	private static void claim(Tween t) { t.bits = t.object.userProp(t.property) != null ? 0 : bits(t.object, t.property); t.key = t.bits != 0 ? null : alias(t.object, t.property); }
	private static int bits(OObject o, String p) {
		if (o instanceof ONode3D) switch (p) {
			case "position": case "loc3d": case "worldposition": return PLACE3D;
			case "rotation": case "quaternion": case "worldrotation": return TURN3D;
			case "transform": case "view": return PLACE3D | TURN3D;
			default: return 0;
		}
		switch (p) {
			case "left": case "right": return X;
			case "top": case "bottom": return Y;
			case "loc": case "location": case "topleft": case "botright": case "bottomright": return X | Y;
			case "width": return W;
			case "height": return H;
			case "rect": case "rectangle": return X | Y | W | H;
			default: return 0;
		}
	}
	private static String alias(OObject o, String p) {
		if (o.userProp(p) != null) return p;
		switch (p) {
			case "colour": return "color";
			case "blendlevel": return o instanceof OShape ? "opacity" : "blendinglevel";
			case "foregroundcolor": case "forecolor": case "textcolor": return o instanceof OShape ? "stroke" : "color";
			case "backgroundcolor": case "backcolor": return o instanceof OShape ? "fill" : "backcolor";
			default: return p;
		}
	}
	private static boolean conflicts(Tween t, int bits, String key) { return (t.bits & bits) != 0 || t.key != null && t.key.equals(key); }

	/** A property was set (TUtil.SetProperty, before it is): its tween ends there, without tweenDone */
	static void wasSet(OObject o, String property) {
		List<Tween> over = null;
		synchronized (Tweens.class) {
			List<Tween> mine = all.isEmpty() || o == null ? null : of.get(o);
			if (mine == null) return;
			String p = property.toLowerCase(Locale.ROOT);
			int bits = o.userProp(p) != null ? 0 : bits(o, p);
			String key = bits != 0 ? null : alias(o, p);
			Tween own = Thread.currentThread() == applyingThread ? applying : null;
			for (Tween t : mine) if (t != own && conflicts(t, bits, key)) { if (over == null) over = new ArrayList<>(2); over.add(t); }
		}
		if (over != null) removeAll(over);
	}

	// ================================================================== moving

	/** Where it is at the part k of its way (0 to 1; past it for overshoot and elastic), or its first or last value as written */
	private static void put(Tween t, double k, boolean end) {
		if (t.kind == Kind.BLEND) {
			if (!end) { CameraBlend3D.at(t.blend, k); return; }
			CameraBlend3D.end(t.blend);
			if (k < 1) try { setText(t, t.fromText); } catch (xTalkException | RuntimeException e) { /* (the camera it came from is gone) */ }
			return;
		}
		try {
			if (end) {
				String exact = k >= 1 ? t.toText : t.fromText;
				if (exact != null && (t.kind != Kind.TURN && t.kind != Kind.SPIN || k >= 1 || t.fromGiven)) { setText(t, exact); return; }
			}
			value(t, k);
		} catch (xTalkException | RuntimeException e) {
			// a property that takes whole numbers only (not one of WHOLE): those from here on; a value it does not take: not this one
			if (t.kind != Kind.NUMBERS || t.whole) return;
			t.whole = true;
			try { value(t, k); } catch (xTalkException | RuntimeException again) { /* (it stays where it is) */ }
		}
	}
	private static void setText(Tween t, String value) throws xTalkException { holding(t, () -> TUtil.SetProperty(t.object, t.property, value)); }

	private interface Change { void run() throws xTalkException; }
	private static void holding(Tween t, Change c) throws xTalkException {
		Tween was = applying; Thread by = applyingThread;
		applying = t; applyingThread = Thread.currentThread();
		try { c.run(); }
		finally { applying = was; applyingThread = by; }
	}

	private static double[] mixed(Tween t, double k) {
		double[] v = new double[t.from.length];
		for (int i = 0; i < v.length; i++) v[i] = t.from[i] + (t.to[i] - t.from[i]) * k;
		return v;
	}
	private static String valueText(Tween t, double k) {
		double[] v = mixed(t, k);
		if (t.kind == Kind.COLOUR) return colourText(v, t.hash);
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < v.length; i++) { if (i > 0) b.append(','); b.append(t.whole ? Long.toString(Math.round(v[i])) : text(v[i])); }
		return b.toString();
	}
	private static void value(Tween t, double k) throws xTalkException {
		if (t.kind == Kind.TURN || t.kind == Kind.SPIN) {
			float[] a = floats(t.from), q;
			if (t.kind == Kind.TURN) q = Math3D.quatSlerp(a, floats(t.to), (float) k);
			else q = Math3D.quatMul(Math3D.quatFromEuler((float) (t.by[0] * k), (float) (t.by[1] * k), (float) (t.by[2] * k)), a);
			((ONode3D) t.object).tweenTurn(q, t.property.equals("worldrotation"));
			return;
		}
		if (t.kind == Kind.NUMBERS && (k < 0 || k > 1)) { // (past the end: not below 0 for a size, not out of 0 to 100)
			double[] v = mixed(t, k);
			boolean size = t.property.equals("scale") || t.property.equals("width") || t.property.equals("height") || t.property.equals("textsize");
			boolean percent = t.property.equals("opacity") || t.property.equals("blendlevel") || t.property.equals("blendinglevel");
			if (size || percent) {
				for (int i = 0; i < v.length; i++) if (percent || t.from[i] >= 0 && t.to[i] >= 0) v[i] = Math.max(0, percent ? Math.min(100, v[i]) : v[i]);
				putNumbers(t, v);
				return;
			}
		}
		if (t.kind == Kind.COLOUR) { String s = valueText(t, k); setText(t, s); }
		else putNumbers(t, mixed(t, k));
	}
	private static void putNumbers(Tween t, double[] v) throws xTalkException {
		if (t.direct && t.object instanceof OSprite s) { // (as OSprite.setProperty and TUtil.SetProperty do, without the text)
			switch (t.property) {
				case "rotation": s.rotation = v[0]; break;
				case "opacity": s.opacity = Math.max(0, Math.min(100, v[0])); break;
				case "scale": s.scaleX = v[0]; s.scaleY = v.length > 1 ? v[1] : v[0]; break;
				default: s.x = v[0]; s.y = v[1]; break;
			}
			s.changed();
			if (!t.property.equals("scale") && !t.property.equals("opacity")) Physics2D.moved(s, t.property);
			AnimationSession.modelPropertyChanged(s, t.property);
			return;
		}
		if (t.direct && t.object instanceof ONode3D n) { n.tweenNumbers(t.property, v); return; }
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < v.length; i++) { if (i > 0) b.append(','); b.append(t.whole ? Long.toString(Math.round(v[i])) : text(v[i])); }
		setText(t, b.toString());
	}

	/** How far it is now: seconds since it started to move (below 0: its delay) */
	private static double elapsed(Tween t, long clock) { return (clock - t.begins) / 1e9; }
	/** The part of its way covered after e seconds */
	private static double way(Tween t, double e) {
		double once = t.time.once(), p = (e % once) / t.time.seconds;
		if (p > 1) p = 2 - p; // (on the way back: the same curve backwards)
		return t.time.easing.apply(p);
	}

	/**
	 * Every tween where the game clock says: the values on the way (with moves), those that are over at their last value and
	 * gone. What there is to send comes back, the tweenSteps (with values) first, then the tweenDones, in the order the tweens
	 * were started: all the values are in by then.
	 */
	private static List<Say> advance(OCard cd, boolean moves, boolean values) {
		synchronized (Tweens.class) { if (advancing || all.isEmpty()) return List.of(); advancing = true; }
		List<Say> steps = new ArrayList<>(), dones = new ArrayList<>();
		try {
			long clock = GameClock.now();
			List<Tween> over = new ArrayList<>(), handled = null;
			boolean look = moves && (++looks & 63) == 0;
			List<Tween> now = snapshot();
			boolean[] was = marks(cd);
			for (Tween t : now) {
				double e = elapsed(t, clock);
				if (e < 0) continue;
				if (!t.moving) startMoving(t);
				if (e >= t.time.total()) { over.add(t); continue; }
				if (t.object == null) { if (values) steps.add(new Say(t.asker, "tweenStep", new String[] {t.name, valueText(t, way(t, e))}, t, false)); continue; }
				if (!moves) continue;
				if (look && t.time.loops == 0 && !alive(t.object)) { remove(t); continue; } // (one that never ends, its object deleted)
				if (t.handled) { if (handled == null) handled = new ArrayList<>(); handled.add(t); continue; }
				if (!t.gone) put(t, way(t, e), false);
			}
			unmark(cd, was); // (the values on the way are not changes to save: §6)
			if (handled != null) for (Tween t : handled) if (!t.gone) put(t, way(t, elapsed(t, clock)), false);
			List<Tween> ended = new ArrayList<>();
			for (Tween t : over) if (!t.gone) ended.add(t); // (a setProp handler may have stopped it)
			removeAll(ended);
			for (Tween t : ended) {
				if (t.object != null && !alive(t.object)) continue;
				if (t.object != null) put(t, t.time.back ? 0 : 1, true);
				says(t, steps, dones);
			}
		} finally { synchronized (Tweens.class) { advancing = false; } }
		steps.addAll(dones);
		return steps;
	}
	private static void says(Tween t, List<Say> steps, List<Say> dones) {
		if (t.object == null) {
			String last = t.time.back ? t.fromText : t.toText != null ? t.toText : valueText(t, 1);
			steps.add(new Say(t.asker, "tweenStep", new String[] {t.name, t.kind == Kind.COLOUR ? valueText(t, t.time.back ? 0 : 1) : last}, t, true));
		}
		dones.add(new Say(t.object == null ? t.asker : t.object, "tweenDone", new String[] {t.name, t.property}, t, true));
	}

	/** The marks of the card shown, its background and its stack that they have changes to save */
	private static boolean[] marks(OCard cd) { return new boolean[] {cd.changed, cd.bg != null && cd.bg.changed, cd.stack != null && cd.stack.changed}; }
	private static void unmark(OCard cd, boolean[] was) {
		if (!was[0]) cd.changed = false;
		if (!was[1] && cd.bg != null) cd.bg.changed = false;
		if (!was[2] && cd.stack != null) cd.stack.changed = false;
	}

	/** Whether the object is still there */
	private static boolean alive(OObject o) {
		if (o instanceof OSprite s) return SpriteLayer.alive(s);
		if (o instanceof ONode3D n) { Scene3DPart p = n.part(); if (p == null) return false; synchronized (p) { return p.nodes.contains(n); } }
		if (!(o.parent instanceof OCardBase cb)) return true;
		List<? extends OObject> there = o instanceof OButton ? cb.btnList : o instanceof OField ? cb.fldList : o instanceof OShape ? cb.shapeList
			: o instanceof OPanel ? cb.panelList : o instanceof OTileLayer ? cb.tileLayers : o instanceof OPictureLayer ? cb.pictureLayers
			: o instanceof OEmitter ? cb.emitters : null;
		return there == null || there.contains(o);
	}

	// ================================================================== when (§7.2)

	/** In a step of the card's game loop (GameLoop.tick, on the script thread); shift: the seconds the Game Monitor's "Step"
	 *  goes on while the clock stands still */
	static void step(OCard cd, double shift) {
		if (none()) return;
		if (shift > 0) for (Tween t : snapshot()) t.begins -= Math.round(shift * 1e9);
		lastStep = Platform.get().nanoTime();
		deliver(cd, advance(cd, true, true));
	}

	/** The card's loop does not tick: the tweens' own steps, queued for the script thread; how long until the next look, or -1 */
	static long poll(boolean ticking) {
		if (none()) return -1;
		if (GameClock.stopped()) return 50_000_000L; // (edited or paused: look whether it goes on)
		if (ticking) return -1;
		OCard cd = current();
		if (cd == null) return -1;
		long left = lastStep + PERIOD - Platform.get().nanoTime();
		if (left > 0) return left;
		long now = Platform.get().nanoTime();
		if (!queued || now - queuedAt > 1_000_000_000L) { // (one that never ran: thrown away with a script thread that was stuck)
			queued = true; queuedAt = now;
			// (kept when the pending messages go, as the game loop's ticks are: GameLoop.pollCard)
			TTalk.runOnScriptThread(() -> {
				queued = false;
				if (current() != cd || GameClock.stopped()) return;
				TTalk.lockForTick();
				step(cd, 0);
			}, true);
		}
		return PERIOD;
	}

	/** A handler waits: the properties go on, what there is to send is sent after it; whether any is going on */
	static boolean pollInWait() {
		if (none() || GameClock.stopped()) return false;
		OCard cd = current();
		if (cd == null) return false;
		long now = Platform.get().nanoTime();
		if (now - lastStep >= PERIOD - 1_000_000L) { lastStep = now; post(cd, advance(cd, true, false)); }
		return true;
	}

	/** Those that are over by the clock put at their last value (a script asks, or stops one) */
	private static void settle() {
		OCard cd = current();
		if (cd != null && !none() && TTalk.onScriptThread()) post(cd, advance(cd, false, false));
	}

	private static void post(OCard cd, List<Say> says) { if (!says.isEmpty()) TTalk.runOnScriptThread(() -> deliver(cd, says), true); }
	private static void deliver(OCard cd, List<Say> says) {
		TTalk talk = TTalk.talk;
		if (talk == null) return;
		for (int i = 0; i < says.size(); i++) {
			Say s = says.get(i);
			if (TTalk.stop) { post(cd, new ArrayList<>(says.subList(i, says.size()))); return; } // (Command-period: the rest after it)
			OCard now = current();
			if (now != cd && !(now != null && s.tween.object != null && shown(s.tween, now))) continue; // (a message before went to another card)
			if (s.to == null || s.tween.object != null && !alive(s.tween.object)) continue;
			boolean step = s.message.equals("tweenStep");
			if (s.tween.gone && !s.last) continue; // (stopped by a message before)
			OObject to = s.to instanceof OSoundChannel ? now : s.to; // (a sound channel has no script and nothing above it: the card hears of it)
			try { talk.ReceiveMessage(s.message, s.params, to, null, false); }
			catch (xTalkException e) { // (the error was shown: a value whose tweenStep fails goes no further)
				if (step) remove(s.tween);
				post(cd, new ArrayList<>(says.subList(i + 1, says.size())));
				return;
			}
		}
	}

	// ================================================================== another card

	private static OCard current() { OStack st = HZ.stack(); return st == null || !Host.get().hasCardWindow() ? null : st.curCard; }
	/** The card or background its object is on (null: the stack, a value) */
	private static OCardBase place(Tween t) {
		for (OObject o = t.object; o != null; o = o.parent) {
			if (o instanceof OCardBase cb) return cb;
			if (o instanceof OStack) return null;
		}
		return null;
	}
	private static boolean shown(Tween t, OCard cd) {
		if (cd == null) return false;
		OCardBase on = place(t);
		if (on == null) return t.home == cd || t.home.id == cd.id && t.home.stack == cd.stack;
		return on == cd || on == cd.bg;
	}

	/**
	 * The card is left for another (null: the stack closes), before it is kept: its tweens are over, at their last value - one
	 * that loops until it is stopped back at its first - without tweenDone (§5). Those of a background the next card has go on.
	 */
	static void leave(OCard next) {
		if (none()) return;
		List<Tween> over = new ArrayList<>();
		for (Tween t : snapshot()) {
			OCardBase on = place(t);
			if (next != null && on instanceof OBackground && on.id == next.bgid && on.stack == next.stack) continue;
			over.add(t);
		}
		end(over);
	}
	/** Another card is shown: what leave did not see (the stack's card set by other means) */
	static void visit(OCard cd) {
		if (none()) return;
		List<Tween> over = new ArrayList<>();
		for (Tween t : snapshot()) if (!shown(t, cd)) over.add(t);
		end(over);
	}
	private static void end(List<Tween> over) {
		removeAll(over);
		for (Tween t : over) {
			if (t.object == null || !alive(t.object)) continue;
			if (t.time.loops > 0) { put(t, t.time.back ? 0 : 1, true); continue; }
			OCardBase on = place(t);
			boolean card = on != null && on.changed, stack = on != null && on.stack != null && on.stack.changed;
			put(t, 0, true);
			if (t.fromGiven || on == null) continue;
			if (!card) on.changed = false; // (as it was before the tween: nothing to save)
			if (!stack && on.stack != null) on.stack.changed = false;
		}
	}

	// ================================================================== stop tween, the tweening, the tweens (§3.3)

	/** stop tween name | stop tweens of object | stop tweens (name and object null: all of the card shown) [at end] */
	static void stop(String name, OObject o, boolean atEnd) {
		settle();
		List<Tween> over = new ArrayList<>();
		for (Tween t : snapshot()) if (name != null ? t.name.equalsIgnoreCase(name.trim()) && !name.isBlank() : o == null || t.object == o) over.add(t);
		removeAll(over);
		for (Tween t : over) {
			if (t.object == null) continue;
			if (atEnd) put(t, t.time.back ? 0 : 1, true);
			else if (t.moving && !t.object.spawned) { // (it stays where it is: a change as a set's)
				OCardBase on = place(t);
				if (on != null) on.changed = true;
				else if (t.object instanceof OStack st) st.changed = true;
			}
		}
	}

	/** the tweening of an object: whether one of its properties is on its way (or waits for its delay) */
	static boolean tweening(OObject o) {
		settle();
		synchronized (Tweens.class) { return of.containsKey(o); }
	}

	/** the tweens: a line each, name,property,object (the first two may be empty), in the order they were started */
	static String list() {
		settle();
		StringBuilder b = new StringBuilder();
		for (Tween t : snapshot()) {
			if (t.object != null && !alive(t.object)) continue;
			if (b.length() > 0) b.append('\n');
			b.append(t.name).append(',').append(t.property).append(',').append(t.object == null ? "" : t.object.getIdName());
		}
		return b.toString();
	}

	/** (tests) */
	static synchronized void clear() { all.clear(); of.clear(); queued = false; }
}
