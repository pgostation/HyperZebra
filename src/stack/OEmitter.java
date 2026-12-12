import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A particle emitter of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4): it sends out particles, which are not
 * objects (the core's {@link Emitters} keeps them in number arrays and moves them at each game step), drawn in the sprite layer
 * among the sprites by depth. It has no script. Its HyperTalk word is emitter2D; it is kept in the owner's {@code <sprites>}
 * element (as {@code <emitter>}), unless spawned (spawn emitter2D: gone with the card).
 * <p>
 * How it sends them out is a set of properties, each kept as numbers here and read and written as text (a range "a,b", a
 * start and end "start,end"); a preset ({@link #PRESETS}) sets many at once.
 */
public class OEmitter extends OObject {
	double x, y, depth;
	/** particles a second (0: only emit sends them) and for how long (seconds; 0: ever) */
	double emitRate = 20, duration;
	/** cycle: it starts again every so many seconds (0: never), sending out for its duration in each (0: all of it) */
	double cycle;
	/** warmUp: the seconds it has run already when it begins (a card's visit, made), at most ParticleCore.MOST_WARM_UP */
	double warmUp;
	boolean deleteWhenDone;
	/** point, circle (a = radius), rect (a,b = width, height), line (a,b to c,d, from its loc) */
	String shape = "point";
	double shapeA, shapeB, shapeC, shapeD;
	double lifeMin = 0.6, lifeMax = 1.2, speedMin = 40, speedMax = 80, direction = 270, spread = 30;
	double gravityX, gravityY, drag;
	double sizeStart = 8, sizeEnd = 2;
	int colorStart = 0xFFFFFF, colorEnd = 0xFFFFFF;
	double opacityStart = 100, opacityEnd;
	/** the values between the start and the end, spread evenly over the life (none: from the start straight to the end) */
	double[] sizeMiddle = NONE, opacityMiddle = NONE;
	int[] colorMiddle = NO_COLORS;
	static final double[] NONE = new double[0];
	static final int[] NO_COLORS = new int[0];
	double spinMin, spinMax;
	/** the turn a particle comes out at (degrees, a range): 0,360 any */
	double angleMin = 0, angleMax = 360;
	/** a picture particle's pixels times the particle's colour (false: the picture's own colours) */
	boolean tint;
	/** circle, square, spark, star, or a picture of the stack (an icon, colour icon or PICT by name or id, or a picture file) */
	String particle = "circle";
	/** normal or add */
	String blend = "normal";
	String attachTo = "";
	double offsetX, offsetY;
	/** stage (a particle stays where it came out) or local (they move with the emitter) */
	String space = "stage";
	int maxParticles = 2000, seed;
	/** whether it sends particles out now (start / stop emitter2D) */
	boolean emitting = true;
	/** the preset last set (only a name: the properties hold what it set) */
	String preset = "";
	boolean spawned;

	// ------------------------------------------------------------------ the particles (a playing state: not kept)
	/** each particle: x, y (stage, or from the emitter's loc when local), vx, vy, age, life, turn, spin */
	transient float[] parts = new float[0];
	transient int count;
	/** particles owed by the rate, time since it started, the random numbers' state, the card the state belongs to */
	transient double owed, elapsed;
	transient long random;
	transient boolean started, finished, emittedAny;
	/** where the particles were drawn (card pixels: left, top, right, bottom) and a count of the steps (the picture made again) */
	transient int[] drawn;
	transient int steps;

	List<String[]> keptAttrs;
	List<XmlKeep.Node> keptXml;

	public OEmitter(OCardBase owner, int id) {
		this.parent = owner;
		this.id = id;
		this.objectType = "emitter2d";
		this.scriptList = new ArrayList<String>();
	}

	OCardBase owner() { return parent instanceof OCardBase cb ? cb : null; }
	OStack stack() { OCardBase o = owner(); return o == null ? null : o.stack; }

	@Override public String typeName() { return parent != null && parent.objectType.equals("background") ? "bkgnd emitter2D" : "card emitter2D"; }
	@Override public String getShortName() { return name.isEmpty() ? getIdName() : typeName() + " \"" + name + "\""; }
	@Override public String getShortShortName() { return "emitter2D " + (name.isEmpty() ? "id " + id : "\"" + name + "\""); }

	void changed() {
		if (quiet) return;
		OCardBase o = owner();
		if (o != null && !spawned) o.changed = true;
		Emitters.repaint(this);
	}

	// ================================================================== presets (§4.2)

	/** The presets: what each sets (the others go back to their defaults) */
	static final Map<String, String[]> PRESETS = new LinkedHashMap<>();
	static {
		PRESETS.put("fire", new String[]{"emitRate", "60", "emitShape", "rect 14,4", "lifetime", "0.4,0.9", "speed", "30,70", "direction", "270", "spread", "25",
			"gravity", "0,-40", "size", "14,3", "color", "255,210,90,230,40,0", "opacity", "90,0", "blend", "add"});
		PRESETS.put("smoke", new String[]{"emitRate", "18", "emitShape", "circle 6", "lifetime", "1.5,2.5", "speed", "15,35", "direction", "270", "spread", "30",
			"gravity", "6,-10", "drag", "0.3", "size", "10,36", "color", "120,120,120,170,170,170", "opacity", "45,0"});
		PRESETS.put("explosion", new String[]{"emitRate", "900", "duration", "0.06", "deleteWhenDone", "true", "emitShape", "circle 4", "lifetime", "0.3,0.8",
			"speed", "80,260", "spread", "360", "drag", "0.85", "size", "10,2", "color", "255,240,160,230,60,0", "opacity", "100,0", "blend", "add"});
		PRESETS.put("sparkle", new String[]{"emitRate", "14", "emitShape", "circle 16", "lifetime", "0.4,0.9", "speed", "5,20", "spread", "360",
			"size", "7,0", "color", "255,255,200", "opacity", "100,0", "spin", "90,180", "particle", "star", "blend", "add"});
		PRESETS.put("rain", new String[]{"emitRate", "120", "emitShape", "line -400,0,400,0", "lifetime", "1,1.4", "speed", "380,460", "direction", "100",
			"spread", "2", "size", "2,2", "color", "160,190,255", "opacity", "70,50", "particle", "spark"});
		PRESETS.put("snow", new String[]{"emitRate", "30", "emitShape", "line -400,0,400,0", "lifetime", "5,7", "speed", "20,45", "direction", "90",
			"spread", "40", "gravity", "0,4", "size", "4,3", "color", "255,255,255", "opacity", "90,70"});
		PRESETS.put("dust", new String[]{"emitRate", "25", "emitShape", "rect 20,2", "lifetime", "0.4,0.8", "speed", "10,40", "direction", "270",
			"spread", "120", "gravity", "0,60", "drag", "0.5", "size", "5,9", "color", "190,170,140", "opacity", "60,0"});
		PRESETS.put("confetti", new String[]{"emitRate", "400", "duration", "0.1", "deleteWhenDone", "true", "lifetime", "1.8,2.8", "speed", "120,280",
			"direction", "270", "spread", "70", "gravity", "0,220", "drag", "0.6", "size", "7,7", "color", "255,80,120,80,170,255", "opacity", "100,100",
			"spin", "-360,360", "particle", "square"});
		PRESETS.put("trail", new String[]{"emitRate", "50", "lifetime", "0.3,0.5", "speed", "0,10", "spread", "360", "size", "8,0",
			"color", "120,200,255,60,90,255", "opacity", "70,0", "blend", "add"});
		PRESETS.put("bubbles", new String[]{"emitRate", "6", "emitShape", "rect 30,2", "lifetime", "2,3.5", "speed", "20,40", "direction", "270",
			"spread", "15", "size", "4,12", "color", "200,235,255", "opacity", "70,20"});
		PRESETS.put("magic", new String[]{"emitRate", "40", "emitShape", "circle 10", "lifetime", "0.6,1.2", "speed", "15,40", "direction", "270",
			"spread", "360", "gravity", "0,-30", "size", "6,1", "color", "220,140,255,90,200,255", "opacity", "100,0", "spin", "-180,180",
			"particle", "star", "blend", "add"});
		PRESETS.put("hit", new String[]{"emitRate", "600", "duration", "0.04", "deleteWhenDone", "true", "lifetime", "0.15,0.35", "speed", "120,240",
			"spread", "360", "drag", "0.9", "size", "5,1", "color", "255,255,255,255,200,60", "opacity", "100,0", "particle", "spark", "blend", "add"});
	}

	/** The properties a preset sets (and those it leaves at their defaults), in the order they are read */
	static final String[] SETTINGS = {"emitRate", "duration", "cycle", "warmUp", "deleteWhenDone", "emitShape", "lifetime", "speed", "direction", "spread", "gravity",
		"drag", "size", "color", "opacity", "spin", "angle", "particle", "tint", "blend", "space", "maxParticles"};

	/** Sets a preset: every setting back to its default, then the preset's */
	void applyPreset(String name) throws xTalkException {
		String[] p = PRESETS.get(name.trim().toLowerCase(java.util.Locale.ROOT));
		if (p == null) throw new xTalkException("No such preset: {0}", name);
		OEmitter fresh = new OEmitter(null, 0);
		for (String s : SETTINGS) setProperty(s.toLowerCase(java.util.Locale.ROOT), fresh.property(s.toLowerCase(java.util.Locale.ROOT)));
		for (int i = 0; i < p.length; i += 2) setProperty(p[i].toLowerCase(java.util.Locale.ROOT), p[i + 1]);
		preset = name.trim().toLowerCase(java.util.Locale.ROOT);
		changed();
	}

	// ================================================================== properties

	/** The names (lower case) of the emitter's properties */
	static final java.util.Set<String> PROPERTIES = java.util.Set.of("name", "id", "number", "loc", "location", "depth", "visible", "emitrate",
		"duration", "cycle", "warmup", "deletewhendone", "emitshape", "lifetime", "speed", "direction", "spread", "gravity", "drag", "size", "color",
		"colour", "opacity", "spin", "angle", "particle", "tint", "blend", "attachto", "offset", "space", "maxparticles", "seed", "emitting", "preset",
		"particlecount", "properties");

	String property(String p) {
		switch (p) {
			case "name": case "short name": return name;
			case "id": return Integer.toString(id);
			case "number": { OCardBase o = owner(); return o == null ? "0" : Integer.toString(o.emitters.indexOf(this) + 1); }
			case "loc": case "location": return OSprite.num(x) + "," + OSprite.num(y);
			case "depth": return OSprite.num(depth);
			case "visible": return Boolean.toString(getVisible());
			case "emitrate": return OSprite.num(emitRate);
			case "duration": return OSprite.num(duration);
			case "cycle": return OSprite.num(cycle);
			case "warmup": return OSprite.num(warmUp);
			case "deletewhendone": return Boolean.toString(deleteWhenDone);
			case "emitshape": switch (shape) {
				case "circle": return "circle " + OSprite.num(shapeA);
				case "rect": return "rect " + OSprite.num(shapeA) + "," + OSprite.num(shapeB);
				case "line": return "line " + OSprite.num(shapeA) + "," + OSprite.num(shapeB) + "," + OSprite.num(shapeC) + "," + OSprite.num(shapeD);
				default: return "point";
			}
			case "lifetime": return range(lifeMin, lifeMax);
			case "speed": return range(speedMin, speedMax);
			case "direction": return OSprite.num(direction);
			case "spread": return OSprite.num(spread);
			case "gravity": return OSprite.num(gravityX) + "," + OSprite.num(gravityY);
			case "drag": return OSprite.num(drag);
			case "size": return stops(sizeStart, sizeMiddle, sizeEnd);
			case "color": case "colour": {
				if (colorMiddle.length == 0) return colorStart == colorEnd ? rgb(colorStart) : rgb(colorStart) + "," + rgb(colorEnd);
				StringBuilder b = new StringBuilder(rgb(colorStart));
				for (int c : colorMiddle) b.append(',').append(rgb(c));
				return b.append(',').append(rgb(colorEnd)).toString();
			}
			case "opacity": return stops(opacityStart, opacityMiddle, opacityEnd);
			case "spin": return range(spinMin, spinMax);
			case "angle": return range(angleMin, angleMax);
			case "particle": return particle;
			case "tint": return Boolean.toString(tint);
			case "blend": return blend;
			case "attachto": return attachTo;
			case "offset": return OSprite.num(offsetX) + "," + OSprite.num(offsetY);
			case "space": return space;
			case "maxparticles": return Integer.toString(maxParticles);
			case "seed": return Integer.toString(seed);
			case "emitting": return Boolean.toString(emitting);
			case "preset": return preset;
			case "particlecount": return Integer.toString(count);
			case "properties": {
				// (every setting a line, "name: value": read, changed and set back at once)
				StringBuilder b = new StringBuilder();
				for (String a : ATTRIBUTE_NAMES) { if (b.length() > 0) b.append('\n'); b.append(a).append(": ").append(property(a.toLowerCase(java.util.Locale.ROOT))); }
				return b.toString();
			}
		}
		return null;
	}
	private static String range(double a, double b) { return a == b ? OSprite.num(a) : OSprite.num(a) + "," + OSprite.num(b); }
	private static String stops(double a, double[] middle, double b) {
		if (middle.length == 0) return range(a, b);
		StringBuilder s = new StringBuilder(OSprite.num(a));
		for (double m : middle) s.append(',').append(OSprite.num(m));
		return s.append(',').append(OSprite.num(b)).toString();
	}
	/**
	 * A start and an end (as the Particles window gives them) with this emitter's values between them kept: size, opacity
	 * ("a,b") or color ("r,g,b,r,g,b"); anything else as it is
	 */
	public String keepMiddle(String p, String v) {
		String k = p.toLowerCase(java.util.Locale.ROOT);
		String[] it = v.split(",");
		if ((k.equals("size") || k.equals("opacity")) && it.length == 2) {
			double[] m = k.equals("size") ? sizeMiddle : opacityMiddle;
			if (m.length == 0) return v;
			StringBuilder s = new StringBuilder(it[0].trim());
			for (double d : m) s.append(',').append(OSprite.num(d));
			return s.append(',').append(it[1].trim()).toString();
		}
		if ((k.equals("color") || k.equals("colour")) && it.length == 6 && colorMiddle.length > 0) {
			StringBuilder s = new StringBuilder(it[0].trim() + "," + it[1].trim() + "," + it[2].trim());
			for (int c : colorMiddle) s.append(',').append(rgb(c));
			return s.append(',').append(it[3].trim()).append(',').append(it[4].trim()).append(',').append(it[5].trim()).toString();
		}
		return v;
	}
	private static String rgb(int c) { return ParticleCore.rgb(c); }

	boolean setProperty(String p, String value) throws xTalkException {
		String v = value == null ? "" : value.trim();
		if (!quiet && keptAttrs != null) for (String[] k : keptAttrs) if (k[0].equalsIgnoreCase(p)) { keptAttrs = XmlKeep.without(keptAttrs, k[0]); break; } // (set now: the kept value goes)
		switch (p) {
			case "name": name = v; changed(); return true;
			case "loc": case "location": { double[] o = numbers(v, 2, 2, "loc"); x = o[0]; y = o[1]; changed(); return true; }
			case "depth": depth = numbers(v, 1, 1, "depth")[0]; changed(); return true;
			case "visible": setVisibleInternal(v.equalsIgnoreCase("true")); changed(); return true;
			case "emitrate": emitRate = atLeast0(numbers(v, 1, 1, "emitRate")[0], "emitRate"); changed(); return true;
			case "duration": duration = atLeast0(numbers(v, 1, 1, "duration")[0], "duration"); changed(); return true;
			case "cycle": cycle = atLeast0(numbers(v, 1, 1, "cycle")[0], "cycle"); changed(); return true;
			case "warmup": warmUp = ParticleCore.warmUp(numbers(v, 1, 1, "warmUp")[0]); changed(); return true;
			case "deletewhendone": deleteWhenDone = bool(v, "deleteWhenDone"); changed(); return true;
			case "emitshape": setShape(v); changed(); return true;
			case "lifetime": { double[] r = range(v, "lifetime"); if (r[0] <= 0 || r[1] <= 0) throw new xTalkException("{0} must be above 0", "lifetime"); lifeMin = r[0]; lifeMax = r[1]; changed(); return true; }
			case "speed": { double[] r = range(v, "speed"); speedMin = r[0]; speedMax = r[1]; changed(); return true; }
			case "direction": direction = numbers(v, 1, 1, "direction")[0]; changed(); return true;
			case "spread": spread = Math.max(0, Math.min(360, numbers(v, 1, 1, "spread")[0])); changed(); return true;
			case "gravity": { double[] o = numbers(v, 2, 2, "gravity"); gravityX = o[0]; gravityY = o[1]; changed(); return true; }
			case "drag": drag = Math.max(0, Math.min(1, numbers(v, 1, 1, "drag")[0])); changed(); return true;
			case "size": {
				double[] r = ParticleCore.stops(v, "size");
				for (double d : r) atLeast0(d, "size");
				sizeStart = r[0]; sizeEnd = r[r.length - 1]; sizeMiddle = r.length > 2 ? java.util.Arrays.copyOfRange(r, 1, r.length - 1) : NONE; changed(); return true;
			}
			case "color": case "colour": {
				int[] c = ParticleCore.colorStops(v);
				colorStart = c[0]; colorEnd = c[c.length - 1]; colorMiddle = c.length > 2 ? java.util.Arrays.copyOfRange(c, 1, c.length - 1) : NO_COLORS; changed(); return true;
			}
			case "opacity": {
				double[] r = ParticleCore.stops(v, "opacity");
				for (int i = 0; i < r.length; i++) r[i] = Math.max(0, Math.min(100, r[i]));
				opacityStart = r[0]; opacityEnd = r[r.length - 1]; opacityMiddle = r.length > 2 ? java.util.Arrays.copyOfRange(r, 1, r.length - 1) : NONE; changed(); return true;
			}
			case "spin": { double[] r = range(v, "spin"); spinMin = r[0]; spinMax = r[1]; changed(); return true; }
			case "angle": { double[] r = range(v, "angle"); angleMin = r[0]; angleMax = r[1]; changed(); return true; }
			case "tint": tint = bool(v, "tint"); changed(); return true;
			case "particle": particle = v.isEmpty() ? "circle" : java.util.Set.of("circle", "square", "spark", "star").contains(v.toLowerCase(java.util.Locale.ROOT)) ? v.toLowerCase(java.util.Locale.ROOT) : v; changed(); return true;
			case "blend": {
				String b = v.toLowerCase(java.util.Locale.ROOT);
				if (b.isEmpty()) b = "normal";
				if (!b.equals("normal") && !b.equals("add")) throw new xTalkException("blend is normal or add");
				blend = b; changed(); return true;
			}
			case "attachto": attachTo = v; changed(); return true;
			case "offset": { double[] o = numbers(v, 2, 2, "offset"); offsetX = o[0]; offsetY = o[1]; changed(); return true; }
			case "space": {
				String s = v.toLowerCase(java.util.Locale.ROOT);
				if (!s.equals("stage") && !s.equals("local")) throw new xTalkException("space is stage or local");
				space = s; changed(); return true;
			}
			case "maxparticles": maxParticles = (int) Math.max(1, Math.min(Emitters.CARD_MAX, numbers(v, 1, 1, "maxParticles")[0])); changed(); return true;
			case "seed": seed = (int) numbers(v, 1, 1, "seed")[0]; changed(); return true;
			case "emitting": if (bool(v, "emitting")) Emitters.start(this); else Emitters.stop(this); return true;
			case "preset": if (v.isEmpty()) { preset = ""; changed(); } else applyPreset(v); return true;
			case "properties": {
				for (String line : v.split("\r\n|\r|\n")) {
					if (line.isBlank()) continue;
					int c = line.indexOf(':');
					if (c < 0) throw new xTalkException("properties are lines of name: value");
					String k = line.substring(0, c).trim().toLowerCase(java.util.Locale.ROOT);
					if (k.equals("properties") || !PROPERTIES.contains(k) || k.equals("id") || k.equals("number") || k.equals("particlecount")) throw new xTalkException("Can't set the {0} of a {1}", k, "emitter2D");
					setProperty(k, line.substring(c + 1).trim());
				}
				return true;
			}
		}
		return false;
	}
	private void setShape(String v) throws xTalkException {
		String[] w = v.trim().split("\\s+", 2);
		String kind = w[0].toLowerCase(java.util.Locale.ROOT);
		String rest = w.length > 1 ? w[1] : "";
		switch (kind) {
			case "": case "point": shape = "point"; shapeA = shapeB = shapeC = shapeD = 0; return;
			case "circle": { double[] o = numbers(rest, 1, 1, "emitShape"); shape = "circle"; shapeA = Math.abs(o[0]); return; }
			case "rect": case "rectangle": { double[] o = numbers(rest, 2, 2, "emitShape"); shape = "rect"; shapeA = Math.abs(o[0]); shapeB = Math.abs(o[1]); return; }
			case "line": { double[] o = numbers(rest, 4, 4, "emitShape"); shape = "line"; shapeA = o[0]; shapeB = o[1]; shapeC = o[2]; shapeD = o[3]; return; }
		}
		throw new xTalkException("emitShape is point, circle r, rect w,h or line x1,y1,x2,y2");
	}
	private static boolean bool(String v, String name) throws xTalkException { return ParticleCore.bool(v, name); }
	private static double atLeast0(double d, String name) throws xTalkException { return ParticleCore.atLeast0(d, name); }
	/** one number or two ("a,b": a range, or a start and an end) */
	private static double[] range(String v, String name) throws xTalkException { return ParticleCore.range(v, name); }
	private static double[] numbers(String v, int least, int most, String name) throws xTalkException { return ParticleCore.numbers(v, least, most, name); }
	/** r,g,b (one colour) or r,g,b,r,g,b (the start and the end); "to", "->" or a return may come between the two */
	private static int[] colors(String v) throws xTalkException { return ParticleCore.colors(v); }

	/** A copy of its settings (not its particles), with another id */
	OEmitter copy(OCardBase owner, int newId) {
		OEmitter e = new OEmitter(owner, newId);
		for (String s : ATTRIBUTE_NAMES) {
			String p = s.toLowerCase(java.util.Locale.ROOT);
			try { e.setPropertyQuietly(p, property(p)); } catch (xTalkException x) { }
		}
		e.name = name;
		e.setVisibleInternal(getVisible());
		e.emitting = emitting;
		return e;
	}
	/** Sets a property without drawing (reading, copying) */
	void setPropertyQuietly(String p, String v) throws xTalkException {
		boolean was = quiet;
		quiet = true;
		try { if (p.equals("emitting")) emitting = v.trim().equalsIgnoreCase("true"); else if (p.equals("preset")) preset = v.trim(); else setProperty(p, v); }
		finally { quiet = was; }
	}
	transient boolean quiet;

	// ================================================================== XML (in the owner's <sprites>)

	/** The settings kept as attributes, in the order written (each only when not its default) */
	static final String[] ATTRIBUTE_NAMES = {"loc", "depth", "emitRate", "duration", "cycle", "warmUp", "deleteWhenDone", "emitShape", "lifetime", "speed", "direction",
		"spread", "gravity", "drag", "size", "color", "opacity", "spin", "angle", "particle", "tint", "blend", "attachTo", "offset", "space", "maxParticles",
		"seed", "preset"};
	static final java.util.Set<String> ATTRIBUTES;
	static {
		java.util.Set<String> a = new java.util.HashSet<>(java.util.Arrays.asList(ATTRIBUTE_NAMES));
		a.add("id"); a.add("name"); a.add("visible"); a.add("emitting");
		ATTRIBUTES = java.util.Collections.unmodifiableSet(a);
	}

	void writeXML(XmlOut w) throws XmlException {
		OEmitter fresh = new OEmitter(null, 0);
		w.writeStartElement("emitter");
		w.writeAttribute("id", Integer.toString(id));
		if (!name.isEmpty()) w.writeAttribute("name", name);
		for (String a : ATTRIBUTE_NAMES) {
			String p = a.toLowerCase(java.util.Locale.ROOT);
			String v = property(p);
			if (keeps(a)) continue; // (a value of a later HyperZebra kept as it was read)
			if (a.equals("loc") || !v.equals(fresh.property(p))) w.writeAttribute(a, v);
		}
		if (!getVisible()) w.writeAttribute("visible", "false");
		if (!emitting) w.writeAttribute("emitting", "false");
		XmlKeep.writeAttributes(w, keptAttrs);
		writeUserProps(w);
		XmlKeep.write(w, keptXml, null);
		w.writeEndElement();
	}

	private boolean keeps(String a) {
		if (keptAttrs != null) for (String[] k : keptAttrs) if (k[0].equals(a)) return true;
		return false;
	}

	static OEmitter readXML(XmlIn r, OCardBase owner) throws XmlException {
		int id = 0;
		try { id = Integer.parseInt(attr(r, "id", "0").trim()); } catch (NumberFormatException e) { }
		OEmitter e = new OEmitter(owner, id);
		e.name = attr(r, "name", "");
		List<String[]> bad = null;
		for (String a : ATTRIBUTE_NAMES) {
			String v = r.getAttributeValue(null, a);
			if (v == null) continue;
			try { e.setPropertyQuietly(a.toLowerCase(java.util.Locale.ROOT), v); }
			catch (xTalkException x) { if (bad == null) bad = new ArrayList<>(); bad.add(new String[]{a, v}); } // (a value of a later HyperZebra: kept as it is)
		}
		e.setVisibleInternal(!"false".equals(attr(r, "visible", "")));
		e.emitting = !"false".equals(attr(r, "emitting", ""));
		e.keptAttrs = XmlKeep.unknownAttributes(r, ATTRIBUTES);
		if (bad != null) { List<String[]> all = e.keptAttrs == null ? new ArrayList<>() : new ArrayList<>(e.keptAttrs); all.addAll(bad); e.keptAttrs = all; }
		while (r.hasNext()) {
			int ev = r.next();
			if (ev == XmlIn.START_ELEMENT) {
				if (r.getLocalName().equals("userProps")) e.readUserProps(r);
				else e.keptXml = XmlKeep.add(e.keptXml, r);
			} else if (ev == XmlIn.END_ELEMENT && r.getLocalName().equals("emitter")) break;
		}
		return e;
	}
	private static String attr(XmlIn r, String k, String fallback) { String v = r.getAttributeValue(null, k); return v == null ? fallback : v; }
}
