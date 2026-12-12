import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 2D physics on the card (Extensions.BOX2D: Box2D 3.1 itself in box2d.wasm, under HyperZebra's own C boundary hzbox2d.c).
 * HyperZebra's own words (BOX2D-ja.md), the same as its 3D physics' (3D-BASIC-SPEC-ja.md §14) where they can be: a part's
 * physics (none, static, dynamic, kinematic, character), mass, friction, bounce, damping, collider, velocity,
 * angularVelocity, force, torque, trigger, collisionGroup, collidesWith, walk, grounded, keepUpright and its joint…
 * properties; the card's gravity2D and walls2D; push2D, grab2D, release2D, blast2D; rayCastBody2D(), bodiesNear2D(),
 * bodiesIn2D(), bodies2D(); the messages collide2D, endCollide2D, enterTrigger2D, exitTrigger2D.
 *
 * Units are the card's: pixels (y down), px/s, degrees clockwise, kg. Box2D works in metres with y up, SCALE pixels a metre.
 *
 * One world, for the card shown, made when a part of it is first given physics (or the card's gravity2D / walls2D set): it
 * steps from the card's animation clock (AnimationSession.tick: the desktop's frames, the web player's loop), or from the
 * game loop's ticks on a card the loop runs, at a fixed 1/60 s, at most 12 steps to catch up; it stands still while the card
 * is edited or its game paused (GameClock). The parts' places and turns are what is shown and clicked (the card's poses, as a
 * timeline's), never their saved rectangles. Nothing of it is saved: leaving the card ends the world and the parts are shown
 * where the stack has them again, so a card sets its physics up in openCard.
 *
 * Locking: everything is done holding the stack's AnimationSession (the clock's tick holds it, and asks for poses).
 */
final class Physics2D {
	final AnimationSession session;
	final OStack stack;
	Physics2D(AnimationSession session, OStack stack) { this.session = session; this.stack = stack; }

	/** Card pixels a metre (Box2D is made for bodies of 0.1 to 10 m: 5 to 500 pixels) */
	static final double SCALE = 50;
	static final double STEP = 1.0 / 60;
	static final long STEP_US = 16667;
	private static final long MAX_CATCH_UP_US = 200000;
	private static final int SUBSTEPS = 4;
	static final String DEFAULT_GRAVITY = "0,980";

	/** A collider's shape */
	enum Kind { BOX, CIRCLE, CAPSULE, HULL, CHAIN, LOOP }
	static final class Body {
		final OObject part; final int handle;
		int type; // 0 static, 1 kinematic, 2 dynamic
		boolean character, trigger, keepUpright, turns;
		double rotation; // the part's own turn when it was given its body (a shape's or sprite's rotation)
		Kind kind; String collider = "auto";
		double mass = -1; // -1: 1 kg a square metre
		double friction = 0.5, bounce = 0, damping = 0;
		int group = 1; String collidesWith = "all";
		double walk;
		double[] force; double torque;
		String joint = "none"; OObject jointTo; double[] jointPoint, jointAxis; String jointLimits = "", jointMotor = "", jointSpring = "";
		int jointHandle;
		/** a distance joint to the card: the bodiless static body at its point (Box2D's distance joints join body centres) */
		int anchorHandle;
		float x, y, angle; // metres, radians (Box2D's)
		Body(OObject part, int handle) { this.part = part; this.handle = handle; }
	}
	/** Where physics shows a part: its centre on the card, its clockwise turn in degrees (the part's own included), shown */
	record Pose(double x, double y, double degrees, boolean visible) {}

	Extensions.Module m;
	OCard card;               // the world's card, null: no world
	private String gravity = DEFAULT_GRAVITY;
	private boolean walls;
	private final List<Integer> wallHandles = new ArrayList<>();
	private long lastUs = -1, accumulatedUs;
	/** the world's own clock: 1/60 s a step */
	long simUs;
	final Map<OObject,Body> bodies = new IdentityHashMap<>();
	private final List<Body> byHandle = new ArrayList<>(); // handle - 1 → body (null: a wall)
	private final List<int[]> begins = new ArrayList<>(), ends = new ArrayList<>(), sensorBegins = new ArrayList<>(), sensorEnds = new ArrayList<>();
	private float[] poses = new float[0];
	private final int[] eventHead = new int[4];
	/** A new world waits for its card's scripts to finish setting it up: it starts at the first frame in which no body or
	 *  joint was added (so parts given physics one after the other in openCard start together) */
	private boolean settling;
	private boolean builtThisFrame;
	/** grab2D's joint, 0: none */
	private int dragJoint;

	// ------------------------------------------------------------------ box2d.wasm's functions (hzbox2d.c)

	private final Map<String,Integer> functions = new HashMap<>();
	private void bind(Extensions.Module module) throws xTalkException {
		if (m == module) return;
		m = module;
		functions.clear();
		if (m.function("hz_joint_hinge") < 0) { m = null; throw new xTalkException("The {0} extension cannot be started: {1}", Extensions.BOX2D.name(), "box2d.wasm is too old"); }
	}
	/** Calls a function of the module by name (indices cached); a trap ends the world (it cannot be trusted any more) */
	double call(String name, double... args) {
		if (m == null) return 0;
		Integer f = functions.get(name);
		if (f == null) { f = m.function(name); functions.put(name, f); }
		if (f < 0) { System.err.println("Box2D: no " + name); return 0; }
		try { return m.call(f, args); }
		catch (RuntimeException e) {
			System.err.println("Box2D: " + e);
			dropWorld();
			return 0;
		}
	}

	// ------------------------------------------------------------------ the card's clock (AnimationSession, holding it)

	/** The stack whose world box2d.wasm holds now (the module has one): another stack's world took it from this one */
	private static volatile Physics2D owner;
	private void checkOwner() { if (card != null && owner != this) dropWorld(); }

	/** The card left (or the stack closed): the world ends, the parts are shown where they are */
	void cardLeft() {
		checkOwner();
		if (card == null) return;
		if (m != null) call("hz_world_destroy");
		if (owner == this) owner = null;
		dropWorld();
	}
	private void dropWorld() {
		card = null;
		bodies.clear(); byHandle.clear(); wallHandles.clear();
		clearEvents();
		dragJoint = 0; gravity = DEFAULT_GRAVITY; walls = false;
	}
	boolean active(OCard cd) { checkOwner(); return card != null && card == cd; }
	boolean running(OCard cd) { return active(cd) && !GameClock.stopped(); }
	boolean hasWorld() { return card != null; }

	/** One frame of the card's clock: the fixed steps due by now; true while it keeps moving. On a card the engine's game
	 *  loop runs (GameLoop.drives), the world goes on in its ticks instead (gameStep, SPRITE-GAMELOOP-SPEC-ja.md §5.2 ⑤) */
	boolean advance(OCard cd, long us) {
		if (GameLoop.drives(cd)) return active(cd);
		if (inGame) { inGame = false; lastUs = -1; } // (back on the card's clock: from now, nothing to catch up)
		return advanceNow(cd, us);
	}
	private long gameUs;
	private boolean inGame;
	/** A tick of the game loop on the world's card: its steps of 1/60 s due after dt more seconds, holding the stack's session */
	void gameStep(OCard cd, double dt) {
		synchronized (session) {
			if (!running(cd)) { inGame = false; return; }
			if (!inGame) { inGame = true; lastUs = -1; gameUs = 0; }
			gameUs += Math.round(dt * 1e6);
			advanceNow(cd, gameUs);
		}
	}
	private boolean advanceNow(OCard cd, long us) {
		if (!active(cd)) { lastUs = -1; return false; }
		if (GameClock.stopped()) { lastUs = -1; return true; }
		if (settling) {
			if (builtThisFrame) { builtThisFrame = false; lastUs = -1; return true; }
			settling = false;
		}
		if (lastUs < 0 || us < lastUs) lastUs = us;
		accumulatedUs = Math.min(MAX_CATCH_UP_US, accumulatedUs + (us - lastUs));
		lastUs = us;
		int steps = 0;
		while (accumulatedUs >= STEP_US && card != null) {
			if (steps == 0) clearEvents();
			step();
			accumulatedUs -= STEP_US;
			steps++;
		}
		if (steps > 0 && card != null) frame();
		return card != null;
	}
	private void clearEvents() { begins.clear(); ends.clear(); sensorBegins.clear(); sensorEnds.clear(); }
	/** One step of 1/60 s: the forces and walking that last, the mouse's pull, Box2D's step, the contacts it reports */
	private void step() {
		for (Body b : bodies.values()) {
			if (b.type != 2) continue;
			if (b.force != null) call("hz_force", b.handle, b.force[0] / SCALE, -b.force[1] / SCALE);
			if (b.torque != 0) call("hz_torque", b.handle, -Math.toRadians(b.torque) / (SCALE * SCALE));
			if (b.character) call("hz_set_velocity", b.handle, b.walk / SCALE, call("hz_vy", b.handle));
		}
		if (dragJoint > 0) { double[] mouse = mouseCard(); if (mouse != null) call("hz_mouse_target", dragJoint, worldX(mouse[0]), worldY(mouse[1])); }
		call("hz_step", STEP, SUBSTEPS);
		simUs += STEP_US;
		if (card == null) return;
		int at = (int) call("hz_events");
		if (at == 0) return;
		m.readInts(at, eventHead, 4);
		int total = eventHead[0] + eventHead[1] + eventHead[2] + eventHead[3];
		if (total == 0) return;
		int[] pairs = new int[2 * total];
		m.readInts(at + 16, pairs, pairs.length);
		int i = 0;
		for (int k = 0; k < 4; k++) {
			List<int[]> to = k == 0 ? begins : k == 1 ? ends : k == 2 ? sensorBegins : sensorEnds;
			for (int n = 0; n < eventHead[k]; n++, i++) to.add(new int[]{pairs[2 * i], pairs[2 * i + 1]});
		}
	}
	/** After a frame's steps: the bodies' places read, the bodies of parts that are gone dropped, then the messages */
	private void frame() {
		readPoses();
		session.physicsChanged(); // (the poses asked for this frame are the bodies' new places)
		for (Body b : new ArrayList<>(bodies.values())) if (!present(b.part)) remove(b);
		if (card == null) return;
		for (int[] p : begins) { tell("collide2D", p[0], p[1]); tell("collide2D", p[1], p[0]); }
		for (int[] p : ends) { tell("endCollide2D", p[0], p[1]); tell("endCollide2D", p[1], p[0]); }
		for (int[] p : sensorBegins) { tell("enterTrigger2D", p[0], p[1]); tell("enterTrigger2D", p[1], p[0]); }
		for (int[] p : sensorEnds) { tell("exitTrigger2D", p[0], p[1]); tell("exitTrigger2D", p[1], p[0]); }
	}
	/** A message to the part of a body about the other (empty for a wall), through the script queue (dropped after a go) */
	private void tell(String message, int to, int other) {
		Body b = bodyOfHandle(to);
		if (b != null && card != null) TTalk.CallCardMessage(message, new String[]{longId(other)}, b.part, card, false);
	}
	/** Whether the part is still on the world's card (a sprite not deleted, a part not deleted) */
	private boolean present(OObject p) {
		if (p instanceof OSprite sp) return SpriteLayer.alive(sp);
		if (p instanceof OShape s) return s.parent instanceof OCardBase o && o.shapeList != null && o.shapeList.contains(s);
		return p.parent instanceof OCardBase o && o.partsList != null && o.partsList.contains(p);
	}
	void readPoses() {
		int count = (int) call("hz_count");
		if (card == null || count <= 0) return;
		int at = (int) call("hz_poses");
		if (at == 0) return;
		if (poses.length < 3 * count) poses = new float[3 * count + 48];
		m.readFloats(at, poses, 3 * count);
		for (int h = 1; h <= count && h <= byHandle.size(); h++) {
			Body b = byHandle.get(h - 1);
			if (b == null || Float.isNaN(poses[3 * h - 3])) continue;
			b.x = poses[3 * h - 3]; b.y = poses[3 * h - 2]; b.angle = poses[3 * h - 1];
		}
	}
	String longId(int handle) {
		Body b = bodyOfHandle(handle);
		return b == null ? "" : b.part.getLongId();
	}
	Body bodyOfHandle(int handle) { return handle >= 1 && handle <= byHandle.size() ? byHandle.get(handle - 1) : null; }

	/** Where physics puts this part on the card shown, or null (its own place) */
	Pose pose(OObject part, OCard cd) {
		if (cd == null || card != cd || owner != this) return null;
		Body b = bodies.get(part);
		if (b == null) return null;
		return new Pose(screenX(b.x), screenY(b.y), b.turns ? -Math.toDegrees(b.angle) - b.rotation : 0, true);
	}

	static double screenX(double wx) { return wx * SCALE; }
	static double screenY(double wy) { return -wy * SCALE; }
	static double worldX(double sx) { return sx / SCALE; }
	static double worldY(double sy) { return -sy / SCALE; }

	// ------------------------------------------------------------------ the words

	/** A part's physics properties (lower case) */
	static final Set<String> PART_PROPERTIES = Set.of("physics", "mass", "friction", "bounce", "damping", "collider", "velocity",
		"angularvelocity", "awake", "force", "torque", "trigger", "collisiongroup", "collideswith", "walk", "grounded", "keepupright",
		"joint", "jointto", "jointpoint", "jointaxis", "jointlimits", "jointmotor", "jointspring", "jointvalue");
	/** The card's */
	static final Set<String> CARD_PROPERTIES = Set.of("gravity2d", "walls2d");
	/** Commands through the externals' path (push2D has a syntax of its own in TTalk) */
	static final Set<String> COMMANDS = Set.of("grab2d", "release2d", "blast2d");
	static final Set<String> FUNCTIONS = Set.of("raycastbody2d", "bodiesnear2d", "bodiesin2d", "bodies2d");
	/** The messages the world sends: one no handler takes is no error */
	static final Set<String> MESSAGES = Set.of("collide2d", "endcollide2d", "entertrigger2d", "exittrigger2d");
	/** Every word of the extension (Extensions.BOX2D's words: what tells a script uses it) */
	static final Set<String> WORDS;
	static {
		java.util.HashSet<String> all = new java.util.HashSet<>();
		all.addAll(CARD_PROPERTIES); all.addAll(COMMANDS); all.addAll(FUNCTIONS); all.addAll(MESSAGES); all.add("push2d");
		WORDS = java.util.Collections.unmodifiableSet(all);
	}

	static boolean isNotification(String message) { return MESSAGES.contains(message.toLowerCase(Locale.ROOT)); }
	/** Whether this is one of the words run through the externals' path (a command, or a function when isFunc) */
	static boolean handles(String word, boolean isFunc) {
		String w = word.toLowerCase(Locale.ROOT);
		return isFunc ? FUNCTIONS.contains(w) : COMMANDS.contains(w);
	}
	/** Whether a property of this object is physics' (a part's of a card, or the card's) */
	/** A background part's view for one card (bg fld "x" of a card) is the part itself here */
	static OObject own(OObject o) {
		if (o instanceof OField f && f.viewOf != null) return f.viewOf;
		if (o instanceof OButton b && b.viewOf != null) return b.viewOf;
		return o;
	}
	static boolean isProperty(OObject o, String p) {
		if (o instanceof OCard) return CARD_PROPERTIES.contains(p);
		return (o instanceof OButton || o instanceof OField || o instanceof OShape || o instanceof OSprite) && PART_PROPERTIES.contains(p);
	}
	/** An old word of the Box2D extension's first words (b2k…): they are gone, the error says so */
	static boolean isOldWord(String word) { return word != null && word.length() > 3 && word.regionMatches(true, 0, "b2k", 0, 3) && Character.isLetter(word.charAt(3)); } // (the name comes lowercased)

	/** The world of the stack shown, bound to its module (the extension declared or checked first), on its card */
	private static Physics2D ready(OCard cd) throws xTalkException {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) throw new xTalkException("There is no card for physics");
		Extensions.Module module = Extensions.require(st, Extensions.BOX2D);
		Physics2D p = st.animations.physics();
		p.bind(module);
		p.checkOwner();
		if (p.card != null && p.card != st.curCard) p.cardLeft(); // (a world of another card that was not left through the clock)
		return p;
	}
	/** The physics of the stack shown when it has a world on its card, else null (reading needs no world) */
	private static Physics2D existing() {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) return null;
		Physics2D p = st.animations.physics();
		return p.active(st.curCard) ? p : null;
	}

	/** A grab2D / release2D / blast2D command or a function's value */
	static String run(String word, String[] params, OObject target, MemoryData memData) throws xTalkException {
		String w = word.toLowerCase(Locale.ROOT);
		String[] v = params == null ? new String[0] : params;
		if (FUNCTIONS.contains(w)) {
			Physics2D p = existing();
			if (p == null) return "";
			synchronized (p.session) { return p.function(w, v); }
		}
		OStack st = HZ.stack();
		Physics2D p = ready(st == null ? null : st.curCard);
		synchronized (p.session) {
			if (p.card == null) p.setup(st.curCard);
			switch (w) {
				case "grab2d" -> {
					OObject o = object(text(v, 0), memData, target);
					p.grabBody(o, v.length >= 3 ? new double[]{number(v, 1, 0), number(v, 2, 0)} : null);
				}
				case "release2d" -> { if (p.dragJoint > 0) p.call("hz_joint_destroy", p.dragJoint); p.dragJoint = 0; }
				case "blast2d" -> {
					double r = Math.max(1, number(v, 2, 150)), strength = number(v, 3, 300);
					p.call("hz_explode", worldX(number(v, 0, 0)), worldY(number(v, 1, 0)), r / SCALE, r / SCALE * 0.5, strength / SCALE);
				}
				default -> throw new xTalkException("Unknown physics word: {0}", word);
			}
			p.session.physicsChanged();
		}
		UiHost.get().animationChanged(st);
		return "";
	}
	private String function(String w, String[] v) throws xTalkException {
		// (the bodies of parts deleted since the last frame - delete spawned - are not found)
		for (Body b : new ArrayList<>(bodies.values())) if (!present(b.part)) remove(b);
		return switch (w) {
			case "raycastbody2d" -> {
				double x1 = number(v, 0, 0), y1 = number(v, 1, 0), x2 = number(v, 2, 0), y2 = number(v, 3, 0);
				int h = (int) call("hz_ray", worldX(x1), worldY(y1), worldX(x2), worldY(y2));
				if (h < 0 || bodyOfHandle(h) == null) yield "";
				yield num(Math.round(screenX(call("hz_ray_value", 0)) * 100) / 100.0) + "," + num(Math.round(screenY(call("hz_ray_value", 1)) * 100) / 100.0)
					+ "," + num(Math.round(call("hz_ray_value", 4) * Math.hypot(x2 - x1, y2 - y1) * 100) / 100.0)
					+ "," + num(Math.round(call("hz_ray_value", 2) * 1000) / 1000.0) + "," + num(Math.round(-call("hz_ray_value", 3) * 1000) / 1000.0)
					+ "," + longId(h);
			}
			case "bodiesnear2d" -> found((int) call("hz_overlap_circle", worldX(number(v, 0, 0)), worldY(number(v, 1, 0)), Math.max(0, number(v, 2, 0)) / SCALE, 0), text(v, 3));
			case "bodiesin2d" -> found((int) call("hz_overlap_box", worldX(number(v, 0, 0)), worldY(number(v, 1, 0)), worldX(number(v, 2, 0)), worldY(number(v, 3, 0)), 0), text(v, 4));
			case "bodies2d" -> {
				StringBuilder out = new StringBuilder();
				for (Body b : byHandle) if (b != null) out.append(b.part.getLongId()).append('\n');
				yield out.toString().stripTrailing();
			}
			default -> "";
		};
	}
	/** The query's bodies (hz_found) as the long ids of their parts, a line each (walls left out; only those groups if given) */
	private String found(int count, String groups) throws xTalkException {
		if (count <= 0) return "";
		int at = (int) call("hz_found");
		if (at == 0) return "";
		int[] hs = new int[count];
		m.readInts(at, hs, count);
		long only = groups.isBlank() ? -1L : groupBits(groups);
		StringBuilder out = new StringBuilder();
		for (int h : hs) {
			Body b = bodyOfHandle(h);
			if (b == null || (only & (1L << (b.group - 1))) == 0) continue;
			out.append(b.part.getLongId()).append('\n');
		}
		return out.toString().stripTrailing();
	}

	/** grab2D <part> [at x,y]: the part's body follows the pointer (from that point of it, else its centre) until release2D */
	static void grab(OObject part, double[] at) throws xTalkException {
		OStack st = HZ.stack();
		Physics2D p = ready(st == null ? null : st.curCard);
		synchronized (p.session) {
			if (p.card == null) p.setup(st.curCard);
			p.grabBody(part, at);
			p.session.physicsChanged();
		}
		UiHost.get().animationChanged(st);
	}
	private void grabBody(OObject o, double[] at) throws xTalkException {
		Body b = o == null ? null : bodies.get(own(o));
		if (b == null) throw new xTalkException("grab2D takes a part with physics: {0}", o == null ? "" : o.getShortName());
		double x = at != null ? at[0] : screenX(b.x), y = at != null ? at[1] : screenY(b.y);
		if (dragJoint > 0) call("hz_joint_destroy", dragJoint);
		double mass = Math.max(0.01, call("hz_mass", b.handle));
		dragJoint = (int) call("hz_joint_mouse", b.handle, worldX(x), worldY(y), 5, 0.7, 1000 * mass);
	}
	/** push2D <part> with x,y [at x,y] (an impulse, kg·px/s, at a point of the card) / push2D <part> turning d (kg·px²·°/s) */
	static void push(OObject part, double[] impulse, double[] at, boolean turning) throws xTalkException {
		Physics2D p = existing();
		Body b = p == null ? null : p.bodies.get(own(part));
		if (b == null) return; // (a part without physics is left alone)
		synchronized (p.session) {
			if (turning) { p.call("hz_angular_impulse", b.handle, -Math.toRadians(impulse[0]) / (SCALE * SCALE)); return; }
			double jx = impulse[0] / SCALE, jy = -(impulse.length > 1 ? impulse[1] : 0) / SCALE;
			p.call("hz_impulse", b.handle, jx, jy);
			if (at != null && at.length >= 2) {
				double rx = worldX(at[0]) - b.x, ry = worldY(at[1]) - b.y;
				p.call("hz_angular_impulse", b.handle, rx * jy - ry * jx);
			}
		}
	}

	// ------------------------------------------------------------------ properties

	/** A physics property's value; null when it is not one (the caller goes on with the object's own) */
	static String get(OObject o, String p) {
		if (!isProperty(o, p)) return null;
		o = own(o);
		Physics2D w = existing();
		if (o instanceof OCard cd) {
			boolean here = w != null && w.card == cd;
			return p.equals("gravity2d") ? (here ? w.gravity : DEFAULT_GRAVITY) : Boolean.toString(here && w.walls);
		}
		Body b = w == null ? null : w.bodies.get(o);
		if (b == null) {
			// a sprite's own velocity (its motion without physics) is the sprite's
			if (o instanceof OSprite && p.equals("velocity")) return null;
			return switch (p) {
				case "physics", "joint" -> "none";
				case "collider" -> "auto";
				case "collideswith" -> "all";
				case "collisiongroup" -> "1";
				case "velocity", "force" -> "0,0";
				case "awake", "grounded", "trigger", "keepupright" -> "false";
				case "friction" -> "0.5";
				case "jointto", "jointpoint", "jointaxis", "jointlimits", "jointmotor", "jointspring", "jointvalue" -> "";
				default -> "0";
			};
		}
		synchronized (w.session) { return w.read(b, p); }
	}
	private String read(Body b, String p) {
		return switch (p) {
			case "physics" -> b.character ? "character" : b.type == 2 ? "dynamic" : b.type == 1 ? "kinematic" : "static";
			case "mass" -> num(round(call("hz_mass", b.handle), 4));
			case "friction" -> num(b.friction);
			case "bounce" -> num(b.bounce);
			case "damping" -> num(b.damping);
			case "collider" -> b.collider;
			case "velocity" -> num(round(call("hz_vx", b.handle) * SCALE, 2)) + "," + num(round(-call("hz_vy", b.handle) * SCALE, 2));
			case "angularvelocity" -> num(round(-Math.toDegrees(call("hz_spin", b.handle)), 2));
			case "awake" -> bool(call("hz_awake", b.handle) != 0);
			case "force" -> b.force == null ? "0,0" : num(b.force[0]) + "," + num(b.force[1]);
			case "torque" -> num(b.torque);
			case "trigger" -> bool(b.trigger);
			case "collisiongroup" -> Integer.toString(b.group);
			case "collideswith" -> b.collidesWith;
			case "walk" -> num(b.walk);
			case "grounded" -> bool(grounded(b));
			case "keepupright" -> bool(b.keepUpright);
			case "joint" -> b.joint;
			case "jointto" -> b.jointTo == null ? "" : b.jointTo.getLongId();
			case "jointpoint" -> b.jointPoint == null ? "" : num(b.jointPoint[0]) + "," + num(b.jointPoint[1]);
			case "jointaxis" -> b.jointAxis == null ? "" : num(b.jointAxis[0]) + "," + num(b.jointAxis[1]);
			case "jointlimits" -> b.jointLimits;
			case "jointmotor" -> b.jointMotor;
			case "jointspring" -> b.jointSpring;
			case "jointvalue" -> b.jointHandle <= 0 ? "" : switch (b.joint) {
				case "hinge" -> num(round(-Math.toDegrees(call("hz_joint_value", b.jointHandle)), 2));
				case "slider", "distance", "wheel" -> num(round(call("hz_joint_value", b.jointHandle) * SCALE, 2));
				default -> "";
			};
			default -> "";
		};
	}

	/** Sets a physics property; false when it is not one (the caller goes on with the object's own) */
	static boolean set(OObject o, String p, String value) throws xTalkException {
		if (!isProperty(o, p)) return false;
		o = own(o);
		String v = value == null ? "" : value.trim();
		if (o instanceof OSprite && p.equals("velocity")) {
			// a sprite's own velocity, unless it has a body
			Physics2D w = existing();
			if (w == null || !w.bodies.containsKey(o)) return false;
		}
		if (p.equals("grounded") || p.equals("jointvalue")) throw new xTalkException("Can't set the {0}: it is read only", p);
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) throw new xTalkException("There is no card for physics");
		if (o instanceof OCard cd) {
			if (cd != st.curCard) throw new xTalkException("Physics works on the card shown");
			Physics2D w = ready(cd);
			synchronized (w.session) {
				if (w.card == null) w.setup(cd);
				if (p.equals("gravity2d")) {
					double[] g = pair(v, "gravity2D");
					w.gravity = num(g[0]) + "," + num(g[1]);
					w.call("hz_world_gravity", g[0] / SCALE, -g[1] / SCALE);
					for (Body b : w.bodies.values()) if (b.type == 2) w.call("hz_set_awake", b.handle, 1); // (resting bodies feel it too)
				} else w.setWalls(truth(v, p));
				w.session.physicsChanged();
			}
			UiHost.get().animationChanged(st);
			return true;
		}
		OCard cd = st.curCard;
		if (o instanceof OSprite sp) sp.syncBounds();
		if (!(o.parent == cd || o.parent == cd.bg)) throw new xTalkException("Physics works on the parts of the card shown");
		if (p.equals("physics") && v.equalsIgnoreCase("none")) {
			Physics2D w = existing();
			if (w != null) synchronized (w.session) { Body b = w.bodies.get(o); if (b != null) w.remove(b); w.session.physicsChanged(); }
			UiHost.get().animationChanged(st);
			return true;
		}
		Physics2D w = ready(cd);
		synchronized (w.session) {
			if (w.card == null) w.setup(cd);
			Body b = w.bodies.get(o);
			if (b == null) {
				if (!p.equals("physics")) throw new xTalkException("Give the part physics first (set the physics of it to dynamic): {0}", p);
				b = w.attach(o, v);
			}
			if (!p.equals("physics") || b.type != typeOf(v) || b.character != v.equalsIgnoreCase("character")) w.write(b, p, v);
			w.session.physicsChanged();
		}
		UiHost.get().animationChanged(st);
		return true;
	}
	private static int typeOf(String v) {
		return switch (v.toLowerCase(Locale.ROOT)) {
			case "static" -> 0;
			case "kinematic" -> 1;
			case "dynamic", "character" -> 2;
			default -> -1;
		};
	}
	private void write(Body b, String p, String v) throws xTalkException {
		switch (p) {
			case "physics" -> {
				int t = typeOf(v);
				if (t < 0) throw new xTalkException("physics is none, static, dynamic, kinematic or character: {0}", v);
				boolean character = v.equalsIgnoreCase("character");
				boolean reshape = character != b.character;
				b.type = t; b.character = character;
				call("hz_set_type", b.handle, t);
				if (reshape) { upright(b); rebuild(b); }
			}
			case "mass" -> { b.mass = Math.max(0.0001, number(v, p)); rebuild(b); }
			case "friction" -> { b.friction = clamp(number(v, p), 0, 10); call("hz_set_friction", b.handle, b.character ? 0 : b.friction); }
			case "bounce" -> { b.bounce = clamp(number(v, p), 0, 1); call("hz_set_restitution", b.handle, b.bounce); }
			case "damping" -> { b.damping = Math.max(0, number(v, p)); call("hz_set_damping", b.handle, b.damping, b.damping); }
			case "collider" -> {
				String c = v.toLowerCase(Locale.ROOT);
				if (!Set.of("auto", "box", "circle", "capsule", "hull", "chain", "loop").contains(c)) throw new xTalkException("collider is auto, box, circle, capsule, hull, chain or loop: {0}", v);
				b.collider = c;
				rebuild(b);
			}
			case "velocity" -> { double[] xy = pair(v, p); call("hz_set_velocity", b.handle, xy[0] / SCALE, -xy[1] / SCALE); call("hz_set_awake", b.handle, 1); }
			case "angularvelocity" -> { call("hz_set_spin", b.handle, -Math.toRadians(number(v, p))); call("hz_set_awake", b.handle, 1); }
			case "awake" -> call("hz_set_awake", b.handle, truth(v, p) ? 1 : 0);
			case "force" -> { if (v.isEmpty()) b.force = null; else { b.force = pair(v, p); if (b.force[0] == 0 && b.force[1] == 0) b.force = null; } call("hz_set_awake", b.handle, 1); }
			case "torque" -> { b.torque = v.isEmpty() ? 0 : number(v, p); call("hz_set_awake", b.handle, 1); }
			case "trigger" -> { b.trigger = truth(v, p); rebuild(b); }
			case "collisiongroup" -> {
				int g = (int) Math.round(number(v, p));
				if (g < 1 || g > 32) throw new xTalkException("collisionGroup is 1 to 32: {0}", v);
				b.group = g;
				filter(b);
			}
			case "collideswith" -> { groupBits(v); b.collidesWith = v.isEmpty() ? "all" : v; filter(b); }
			case "walk" -> b.walk = v.isEmpty() ? 0 : number(v, p);
			case "keepupright" -> { b.keepUpright = truth(v, p); upright(b); }
			case "joint" -> {
				String j = v.isEmpty() ? "none" : v.toLowerCase(Locale.ROOT);
				if (!Set.of("none", "fixed", "hinge", "slider", "distance", "wheel").contains(j)) throw new xTalkException("joint is none, fixed, hinge, slider, distance or wheel: {0}", v);
				b.joint = j;
				joint(b);
			}
			case "jointto" -> {
				OObject to = v.isEmpty() ? null : own(object(v, null, null));
				if (to == b.part) throw new xTalkException("A part cannot be joined to itself");
				b.jointTo = to;
				joint(b);
			}
			case "jointpoint" -> { b.jointPoint = v.isEmpty() ? null : pair(v, p); joint(b); }
			case "jointaxis" -> { b.jointAxis = v.isEmpty() ? null : pair(v, p); joint(b); }
			case "jointlimits" -> { if (!v.isEmpty()) pair(v, p); b.jointLimits = v; joint(b); }
			case "jointmotor" -> { if (!v.isEmpty()) pair(v, p); b.jointMotor = v; joint(b); }
			case "jointspring" -> { if (!v.isEmpty()) numbers(v, p, 1); b.jointSpring = v; joint(b); }
			default -> { }
		}
	}

	/** The part's place (loc, rect …) or turn (rotation) set by a script: a part with a body goes there, its speed kept */
	static boolean moved(OObject o, String p) {
		o = own(o);
		Physics2D w = existing();
		Body b = w == null ? null : w.bodies.get(o);
		if (b == null) return false;
		synchronized (w.session) {
			if (o instanceof OSprite sp) sp.syncBounds();
			double cx = o.left + o.width / 2.0, cy = o.top + o.height / 2.0;
			double turn = o instanceof OShape s ? s.rotation : o instanceof OSprite sp ? sp.rotation : 0;
			if (p.equals("rotation")) { cx = screenX(b.x); cy = screenY(b.y); }
			b.x = (float) worldX(cx); b.y = (float) worldY(cy);
			if (b.turns) { b.rotation = turn; b.angle = (float) Math.toRadians(-turn); }
			call(w, "hz_set_transform", b.handle, b.x, b.y, b.angle);
			w.session.physicsChanged();
		}
		return true;
	}
	private static void call(Physics2D w, String f, double... a) { w.call(f, a); }

	// ------------------------------------------------------------------ the world and its bodies

	private void setup(OCard cd) {
		cardLeft();
		double[] g = pairOr(DEFAULT_GRAVITY);
		call("hz_world_create", g[0] / SCALE, -g[1] / SCALE);
		owner = this;
		card = cd;
		gravity = DEFAULT_GRAVITY; walls = false;
		lastUs = -1; accumulatedUs = 0; simUs = 0;
		settling = true; builtThisFrame = true;
	}
	private void setWalls(boolean on) {
		if (on == walls) return;
		walls = on;
		for (int h : wallHandles) { call("hz_destroy", h); if (h - 1 < byHandle.size()) byHandle.set(h - 1, null); }
		wallHandles.clear();
		if (!on) return;
		double l = worldX(0), r = worldX(stack.width), t = worldY(0), bt = worldY(stack.height);
		edge(l, bt, r, bt); edge(l, t, r, t); edge(l, bt, l, t); edge(r, bt, r, t);
	}
	private void edge(double x1, double y1, double x2, double y2) {
		int h = (int) call("hz_body", 0, 0, 0, 0, 0);
		if (h <= 0) return;
		while (byHandle.size() < h) byHandle.add(null);
		wallHandles.add(h);
		call("hz_segment", h, x1, y1, x2, y2, 0.5, 0);
	}
	/** A part's body: at its centre, turned as the part is (a shape's or sprite's rotation) */
	private Body attach(OObject p, String physics) throws xTalkException {
		int type = typeOf(physics);
		if (type < 0) throw new xTalkException("physics is none, static, dynamic, kinematic or character: {0}", physics);
		if (p.width <= 0 || p.height <= 0) throw new xTalkException("A part without a size cannot have physics");
		double rotation = p instanceof OShape s ? s.rotation : p instanceof OSprite sp ? sp.rotation : 0;
		double cx = p.left + p.width / 2.0, cy = p.top + p.height / 2.0;
		int h = (int) call("hz_body", type, worldX(cx), worldY(cy), Math.toRadians(-rotation), 0);
		if (h <= 0 || card == null) throw new xTalkException("The {0} extension cannot be started: {1}", Extensions.BOX2D.name(), "no body");
		while (byHandle.size() < h) byHandle.add(null);
		Body b = new Body(p, h);
		b.type = type; b.character = physics.equalsIgnoreCase("character");
		b.rotation = rotation;
		b.x = (float) worldX(cx); b.y = (float) worldY(cy); b.angle = (float) Math.toRadians(-rotation);
		bodies.put(p, b);
		byHandle.set(h - 1, b);
		builtThisFrame = true;
		upright(b);
		if (!makeShape(b)) { remove(b); throw new xTalkException("This part's collider cannot be made: {0}", p.getLongId()); }
		return b;
	}
	/** Whether the body turns: a shape's or sprite's does unless it keeps upright or is a character; a button or field cannot
	 *  be drawn turned, so it never does */
	private void upright(Body b) {
		b.turns = (b.part instanceof OShape || b.part instanceof OSprite) && !b.keepUpright && !b.character;
		call("hz_set_fixed_rotation", b.handle, b.turns ? 0 : 1);
	}
	private void dropAnchor(Body b) {
		if (b.anchorHandle > 0) { call("hz_destroy", b.anchorHandle); b.anchorHandle = 0; }
	}
	void remove(Body b) {
		for (Body o : bodies.values()) if (o != b && o.jointTo == b.part && o.jointHandle > 0) { call("hz_joint_destroy", o.jointHandle); o.jointHandle = 0; }
		if (b.jointHandle > 0) { call("hz_joint_destroy", b.jointHandle); b.jointHandle = 0; }
		dropAnchor(b);
		call("hz_destroy", b.handle);
		bodies.remove(b.part);
		if (b.handle - 1 < byHandle.size()) byHandle.set(b.handle - 1, null);
	}
	/** The collider's kind for the body now (auto: by the part) */
	private Kind kind(Body b) {
		OObject p = b.part;
		String c = b.collider;
		if (b.character && c.equals("auto")) return Kind.CAPSULE;
		switch (c) {
			case "box": return Kind.BOX;
			case "circle": return Kind.CIRCLE;
			case "capsule": return Kind.CAPSULE;
			case "hull": return Kind.HULL;
			case "chain": return b.type == 0 ? Kind.CHAIN : Kind.HULL;
			case "loop": return b.type == 0 ? Kind.LOOP : Kind.HULL;
			default: break;
		}
		if (p instanceof OSprite sp) return sp.hitCircle ? Kind.CIRCLE : Kind.BOX;
		if (p instanceof OShape s) {
			switch (s.kind) {
				case "rectangle", "text": return Kind.BOX;
				case "ellipse": return Math.abs(s.width - s.height) <= 1 ? Kind.CIRCLE : Kind.HULL;
				default: {
					boolean[] closed = new boolean[1];
					outline(s, closed);
					if (!closed[0]) return b.type == 0 ? Kind.CHAIN : Kind.HULL;
					return Kind.HULL;
				}
			}
		}
		return Kind.BOX;
	}
	/** The body's shape from its part's size now (the collider, the trigger flag, the material and the groups kept) */
	private boolean makeShape(Body b) {
		OObject p = b.part;
		b.kind = kind(b);
		double w = p.width / SCALE, h = p.height / SCALE;
		double friction = b.character ? 0 : b.friction;
		double area = switch (b.kind) {
			case CIRCLE -> Math.PI * w * w / 4;
			case CAPSULE -> { double r = Math.min(w, h) / 2; yield Math.PI * r * r + 2 * r * (Math.max(w, h) - 2 * r); }
			default -> w * h;
		};
		double density = b.mass > 0 ? b.mass / Math.max(1e-6, area) : 1;
		call("hz_shape_options", b.trigger ? 1 : 0, category(b), mask(b), 0);
		boolean ok = switch (b.kind) {
			case CIRCLE -> call("hz_circle", b.handle, Math.min(w, h) / 2, density, friction, b.bounce) != 0;
			case CAPSULE -> {
				boolean horizontal = w > h;
				double r = (horizontal ? h : w) / 2, half = Math.max(0, (horizontal ? w : h) / 2 - r);
				yield call("hz_capsule", b.handle, half, r, horizontal ? 1 : 0, density, friction, b.bounce) != 0;
			}
			case HULL -> {
				call("hz_points_clear");
				for (double[] q : hull(outline(p, new boolean[1]))) call("hz_point", q[0] / SCALE, -q[1] / SCALE);
				yield call("hz_polygon", b.handle, density, friction, b.bounce) != 0;
			}
			case CHAIN, LOOP -> {
				call("hz_points_clear");
				List<double[]> pts = outline(p, new boolean[1]);
				if (pts.size() < 2) yield false;
				for (double[] q : pts) call("hz_point", q[0] / SCALE, -q[1] / SCALE);
				yield call("hz_chain", b.handle, b.kind == Kind.LOOP ? 1 : 0, friction, b.bounce, category(b), mask(b)) != 0;
			}
			default -> call("hz_box", b.handle, w / 2, h / 2, density, friction, b.bounce) != 0;
		};
		if (ok && b.damping > 0) call("hz_set_damping", b.handle, b.damping, b.damping);
		return ok;
	}
	/** The shape made again: the same body, its joints kept */
	private void rebuild(Body b) {
		call("hz_clear_shape", b.handle);
		makeShape(b);
	}
	private void filter(Body b) {
		if (b.kind == Kind.CHAIN || b.kind == Kind.LOOP) { rebuild(b); return; }
		call("hz_set_filter", b.handle, category(b), mask(b), 0);
	}
	private static double category(Body b) { return (double) (1L << (b.group - 1)); }
	private static double mask(Body b) {
		try { return (double) groupBits(b.collidesWith); } catch (xTalkException e) { return (double) 0xFFFFFFFFL; }
	}
	/** all, none, or group numbers (1-32) between commas or spaces, as one bit mask */
	static long groupBits(String list) throws xTalkException {
		String t = list == null ? "" : list.trim().toLowerCase(Locale.ROOT);
		if (t.isEmpty() || t.equals("all")) return 0xFFFFFFFFL;
		if (t.equals("none")) return 0;
		long bits = 0;
		for (String item : t.split("[,\\s]+")) {
			if (item.isEmpty()) continue;
			int g;
			try { g = (int) Math.round(Double.parseDouble(item)); } catch (NumberFormatException e) { throw new xTalkException("Groups are all, none or numbers 1 to 32: {0}", list); }
			if (g < 1 || g > 32) throw new xTalkException("Groups are all, none or numbers 1 to 32: {0}", list);
			bits |= 1L << (g - 1);
		}
		return bits;
	}

	/** The part's joint made again from its properties (none: taken away) */
	private void joint(Body b) throws xTalkException {
		if (b.jointHandle > 0) { call("hz_joint_destroy", b.jointHandle); b.jointHandle = 0; }
		dropAnchor(b);
		if (b.joint.equals("none")) return;
		int other = 0;
		if (b.jointTo != null) {
			Body o = bodies.get(b.jointTo);
			if (o == null) throw new xTalkException("jointTo needs a part with physics on this card: {0}", b.jointTo.getLongId());
			other = o.handle;
		}
		double px = b.jointPoint != null ? b.jointPoint[0] : screenX(b.x), py = b.jointPoint != null ? b.jointPoint[1] : screenY(b.y);
		double[] axis = b.jointAxis != null ? b.jointAxis : b.joint.equals("wheel") ? new double[]{0, 1} : new double[]{1, 0};
		double len = Math.hypot(axis[0], axis[1]);
		if (len < 1e-9) throw new xTalkException("jointAxis needs a direction: {0}", num(axis[0]) + "," + num(axis[1]));
		double ax = axis[0] / len, ay = -axis[1] / len;
		int j = switch (b.joint) {
			case "fixed" -> (int) call("hz_joint_weld", other, b.handle);
			case "hinge" -> (int) call("hz_joint_hinge", other, b.handle, worldX(px), worldY(py));
			case "slider" -> (int) call("hz_joint_slider", other, b.handle, ax, ay);
			case "wheel" -> (int) call("hz_joint_wheel", other, b.handle, worldX(px), worldY(py), ax, ay);
			case "distance" -> {
				if (other == 0) { // (to the card: a point of it, a body of no shape there)
					other = (int) call("hz_body", 0, worldX(px), worldY(py), 0, 1);
					if (other <= 0) yield 0;
					while (byHandle.size() < other) byHandle.add(null);
					b.anchorHandle = other;
				}
				yield (int) call("hz_joint_distance", other, b.handle, 0);
			}
			default -> 0;
		};
		if (j <= 0) throw new xTalkException("The joint cannot be made: {0}", b.joint);
		b.jointHandle = j;
		builtThisFrame = true;
		if (b.joint.equals("distance")) call("hz_joint_set_spring", j, 0, 0, 0); // (a rod: the length kept, until jointLimits)
		if (!b.jointLimits.isEmpty()) {
			double[] mm = pair(b.jointLimits, "jointLimits");
			double lo = Math.min(mm[0], mm[1]), hi = Math.max(mm[0], mm[1]);
			switch (b.joint) {
				case "hinge" -> call("hz_joint_set_limit", j, 1, -Math.toRadians(hi), -Math.toRadians(lo));
				case "slider", "wheel" -> call("hz_joint_set_limit", j, 1, lo / SCALE, hi / SCALE);
				case "distance" -> { call("hz_joint_set_limit", j, 1, Math.max(0.005, lo / SCALE), Math.max(0.005, hi / SCALE)); call("hz_joint_set_spring", j, 1, 0, 0); }
				default -> { }
			}
		}
		if (!b.jointMotor.isEmpty()) {
			double[] sm = pair(b.jointMotor, "jointMotor");
			switch (b.joint) {
				case "hinge", "wheel" -> call("hz_joint_set_motor", j, 1, -Math.toRadians(sm[0]), Math.abs(sm[1]) / (SCALE * SCALE));
				case "slider" -> call("hz_joint_set_motor", j, 1, sm[0] / SCALE, Math.abs(sm[1]) / SCALE);
				default -> { }
			}
		}
		if (!b.jointSpring.isEmpty()) {
			double[] s = numbers(b.jointSpring, "jointSpring", 1);
			call("hz_joint_set_spring", j, s[0] > 0 ? 1 : 0, Math.max(0, s[0]), s.length > 1 ? Math.max(0, s[1]) : 0.7);
		}
	}

	/** A character stands on something: a short look below its feet, at its middle and near its sides */
	private boolean grounded(Body b) {
		double cx = screenX(b.x), bottom = screenY(b.y) + b.part.height / 2.0, half = Math.max(1, b.part.width / 2.0 - 2);
		for (double dx : new double[]{0, -half, half}) {
			int n = (int) call("hz_ray_all", worldX(cx + dx), worldY(bottom - 2), worldX(cx + dx), worldY(bottom + 3));
			if (n <= 0) continue;
			int at = (int) call("hz_found");
			if (at == 0) continue;
			int[] hs = new int[n];
			m.readInts(at, hs, n);
			for (int h : hs) {
				if (h == b.handle) continue;
				Body o = bodyOfHandle(h);
				if (o != null && o.trigger) continue;
				return true;
			}
		}
		return false;
	}

	/** A shape's outline about its centre (card pixels, unturned), and whether the path closes */
	private static List<double[]> outline(OObject p, boolean[] closed) {
		List<double[]> pts = new ArrayList<>();
		double cx = p.width / 2.0, cy = p.height / 2.0;
		closed[0] = true;
		if (p instanceof OShape s && !s.kind.equals("rectangle")) {
			java.awt.geom.PathIterator it = s.geometry().getPathIterator(null, 0.5);
			double[] c = new double[6];
			boolean closes = false;
			while (!it.isDone()) {
				int t = it.currentSegment(c);
				if (t == java.awt.geom.PathIterator.SEG_MOVETO || t == java.awt.geom.PathIterator.SEG_LINETO) pts.add(new double[]{c[0] - cx, c[1] - cy});
				else if (t == java.awt.geom.PathIterator.SEG_CLOSE) closes = true;
				it.next();
			}
			closed[0] = closes;
		}
		if (pts.size() < 2) { pts.clear(); pts.add(new double[]{-cx, -cy}); pts.add(new double[]{cx, -cy}); pts.add(new double[]{cx, cy}); pts.add(new double[]{-cx, cy}); closed[0] = true; }
		return pts;
	}
	/** The convex hull of points, at most 8 corners (Box2D's polygons): the corner that adds least goes */
	private static List<double[]> hull(List<double[]> pts) {
		List<double[]> s = new ArrayList<>(pts);
		s.sort((a, b) -> a[0] != b[0] ? Double.compare(a[0], b[0]) : Double.compare(a[1], b[1]));
		List<double[]> h = new ArrayList<>();
		for (int pass = 0; pass < 2; pass++) {
			int start = h.size();
			for (double[] p : s) {
				while (h.size() >= start + 2) {
					double[] a = h.get(h.size() - 2), b = h.get(h.size() - 1);
					if ((b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0]) <= 0) h.remove(h.size() - 1); else break;
				}
				h.add(p);
			}
			h.remove(h.size() - 1);
			java.util.Collections.reverse(s);
		}
		while (h.size() > 8) {
			int least = 0; double area = Double.MAX_VALUE;
			for (int i = 0; i < h.size(); i++) {
				double[] a = h.get((i + h.size() - 1) % h.size()), b = h.get(i), c = h.get((i + 1) % h.size());
				double t = Math.abs((b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1]));
				if (t < area) { area = t; least = i; }
			}
			h.remove(least);
		}
		return h;
	}

	/** The pointer on the card */
	static double[] mouseCard() {
		try {
			Result r = new Result();
			if (!UiHost.get().inputFunctions("mouseloc", new String[0], null, null, true, r) || r.theResult == null) return null;
			String[] xy = r.theResult.split(",");
			return new double[]{Double.parseDouble(xy[0].trim()), Double.parseDouble(xy[1].trim())};
		} catch (xTalkException | RuntimeException e) { return null; }
	}

	// ------------------------------------------------------------------ values

	static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
	private static double round(double v, int places) { double f = Math.pow(10, places); return Math.round(v * f) / f; }
	static String bool(boolean b) { return b ? "true" : "false"; }
	static String num(double v) {
		if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
		return TTalk.numFormat.format(v);
	}
	private static String text(String[] v, int i) { return i < v.length && v[i] != null ? v[i].trim() : ""; }
	private static double number(String[] v, int i, double otherwise) {
		String s = text(v, i);
		if (s.isEmpty()) return otherwise;
		try { double d = Double.parseDouble(s); return Double.isFinite(d) ? d : otherwise; } catch (NumberFormatException e) { return otherwise; }
	}
	private static double number(String v, String property) throws xTalkException {
		try { double d = Double.parseDouble(v.trim()); if (Double.isFinite(d)) return d; } catch (NumberFormatException e) { /* below */ }
		throw new xTalkException("The {0} needs a number: {1}", property, v);
	}
	private static double[] numbers(String v, String property, int least) throws xTalkException {
		String[] items = v.split(",");
		if (items.length < least) throw new xTalkException("The {0} needs {1} numbers: {2}", property, least, v);
		double[] out = new double[items.length];
		for (int i = 0; i < items.length; i++) out[i] = number(items[i], property);
		return out;
	}
	/** A command's list of numbers (push2D's), at least least of them */
	static double[] numbers2(String v, int least) throws xTalkException { return numbers(v, "push2D", least); }
	private static double[] pair(String v, String property) throws xTalkException {
		double[] n = numbers(v, property, 2);
		return new double[]{n[0], n[1]};
	}
	private static double[] pairOr(String v) { try { return pair(v, ""); } catch (xTalkException e) { return new double[]{0, 980}; } }
	private static boolean truth(String v, String property) throws xTalkException {
		if (v.equalsIgnoreCase("true")) return true;
		if (v.equalsIgnoreCase("false") || v.isEmpty()) return false;
		throw new xTalkException("The {0} is true or false: {1}", property, v);
	}
	private static OObject object(String reference, MemoryData memData, OObject target) throws xTalkException {
		String r = reference.trim();
		if (r.isEmpty()) return null;
		OObject o = TTalk.getObject(r, memData, target);
		if (o == null) throw new xTalkException("No such object: {0}", r);
		return o;
	}
}
