import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Box2D extension's HyperTalk words (Extensions.BOX2D), after Box2Dxt's Kit (its b2k… names, argument order, units and
 * results; HyperZebra's own code over Box2D 3.1 itself, box2d.wasm). Parts of the card shown become bodies: a box is the part's
 * rectangle, a ball has its width for diameter, a capsule its long side for axis; a shape turns with its body, other parts
 * keep upright (Box2Dxt's rule). The Kit's other modules are Box2DInput (keyboard), Box2DCamera (scrolling), Box2DSprites
 * (sprite sheets), Box2DSound (sound effects) and Box2DPlayer (the platformer controller).
 *
 * Units: the card's pixels (y down), px/s, degrees; Box2D's metres (40 px a metre by default) with y up, so gravity is given
 * y up: b2kSetup 0, -10 (the default) falls. Positions given and read are of the part's centre in world pixels (the card's,
 * unless the camera scrolls); b2kAngle() is Box2D's angle (counter-clockwise), drawn as HyperZebra's clockwise rotation.
 *
 * One world, for the card shown: it steps from the card's animation clock (AnimationSession.tick: the desktop's frames, the
 * web player's loop) at a fixed 1/60 s, at most 12 steps to catch up. The parts' places and turns while it runs are what is
 * shown and clicked (the card's poses, as a timeline's), never their saved rectangles. Leaving the card ends the world
 * (closeCard or not): the parts are shown where the stack has them, the parts the Kit made (spawned shapes, sprites) go.
 *
 * Events: after each step the contacts and sensor overlaps that began or ended are kept for the frame (b2kContactCount() …)
 * and sent as b2kContact / b2kEndContact / b2kSensorEnter / b2kSensorExit (the two parts' long ids; empty for a wall) to the
 * b2kContactTarget, through the script queue, dropped if they come after the card was left.
 *
 * Locking: everything is done holding the stack's AnimationSession (the clock's tick holds it, and asks for poses).
 */
final class Physics2D {
	final AnimationSession session;
	final OStack stack;
	final Box2DInput input = new Box2DInput();
	final Box2DCamera camera = new Box2DCamera(this);
	final Box2DSprites sprites = new Box2DSprites(this);
	final Box2DSound sound = new Box2DSound(this);
	final Box2DPlayer player = new Box2DPlayer(this);
	Physics2D(AnimationSession session, OStack stack) { this.session = session; this.stack = stack; }

	static final double STEP = 1.0 / 60;
	static final long STEP_US = 16667;
	private static final long MAX_CATCH_UP_US = 200000;
	/** The Kit's reserved collision layer of one-way chains (b2kChain): the player's drop-through masks it out */
	static final double ONE_WAY = 2147483648.0;

	/** What a body's shape is, kept to make it again (b2kReshape, b2kSetSensor) */
	enum Kind { BOX, BALL, CAPSULE, POLY, CHAIN, SEGMENT }
	static final class Body {
		final OObject part; final int handle;
		boolean rotates; double rotation; int type; // 0 static, 1 kinematic, 2 dynamic
		Kind kind; boolean sensor; double density, friction, restitution;
		double category = 1, mask = -1; int group;
		/** a part the Kit made (b2kSpawn…, a sprite): it goes with its body */
		boolean spawned;
		/** the shape's size in card pixels when it is not the part's (the player's crawl), -1: the part's */
		double shapeW = -1, shapeH = -1;
		float x, y, angle; // metres, radians (Box2D's)
		Body(OObject part, int handle) { this.part = part; this.handle = handle; }
	}
	/** Where physics shows a part: its centre on the card, its clockwise turn in degrees (the shape's own included), shown */
	record Pose(double x, double y, double degrees, boolean visible) {}

	Extensions.Module m;
	OCard card;               // the world's card, null: no world
	boolean running, paused;
	double scale = 40, originX, originY;
	private int substeps = 4;
	private long lastUs = -1, accumulatedUs, lastFrameUs = -1;
	/** the simulation's own clock: 1/60 s a step (the player's coyote and buffer windows run on it) */
	long simUs;
	double frameMs;
	final Map<OObject,Body> bodies = new IdentityHashMap<>();
	private final List<Body> byHandle = new ArrayList<>(); // handle - 1 → body (null: a wall, the ground, a chain)
	private final java.util.Set<Integer> oneWayHandles = new java.util.HashSet<>();
	OObject contactTarget, frameTarget;
	private final List<int[]> begins = new ArrayList<>(), ends = new ArrayList<>(), sensorBegins = new ArrayList<>(), sensorEnds = new ArrayList<>();
	private float[] poses = new float[0];
	private final int[] eventHead = new int[4];
	/** b2kGrab's mouse joint, 0: none */
	private int dragJoint;
	private Double killY;
	private final Map<String,Integer> layers = new LinkedHashMap<>();
	private int nextLayerBit = 1;
	private double rayX, rayY, rayNX, rayNY, rayDist;
	private boolean rayHit;
	private double profileMs;
	/** parts the Kit made that are on the card now (spawned shapes, sprites): they go when the world ends */
	private final List<OShape> made = new ArrayList<>();
	/** message names the Kit sends that a script need not handle (b2kSpriteOnFinish's) */
	private static final Set<String> notifications = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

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

	/** The stack whose world box2d.wasm holds now (the module has one): another stack's setup took it from this one */
	private static volatile Physics2D owner;
	/** Forgets a world another stack's b2kSetup replaced (this stack was left without its card being left) */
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
		card = null; running = false; paused = false;
		for (OShape s : new ArrayList<>(made)) removeMade(s);
		made.clear();
		bodies.clear(); byHandle.clear(); oneWayHandles.clear();
		begins.clear(); ends.clear(); sensorBegins.clear(); sensorEnds.clear();
		contactTarget = null; frameTarget = null; dragJoint = 0; killY = null;
		layers.clear(); nextLayerBit = 1; rayHit = false;
		sprites.clear(true);
		camera.off();
		player.forget(true);
	}
	boolean active(OCard cd) { checkOwner(); return card != null && card == cd; }
	boolean running(OCard cd) { return active(cd) && running && !paused; }
	boolean hasWorld() { return card != null; }

	/** One frame of the card's clock: the fixed steps due by now; true while it keeps moving */
	boolean advance(OCard cd, long us) {
		if (!active(cd) || !running || paused) { lastUs = -1; lastFrameUs = -1; return false; }
		if (lastUs < 0 || us < lastUs) lastUs = us;
		accumulatedUs = Math.min(MAX_CATCH_UP_US, accumulatedUs + (us - lastUs));
		lastUs = us;
		frameMs = lastFrameUs < 0 ? 0 : (us - lastFrameUs) / 1000.0;
		lastFrameUs = us;
		int steps = 0;
		long t0 = System.nanoTime();
		while (accumulatedUs >= STEP_US && card != null) {
			if (steps == 0) clearEvents();
			if (dragJoint > 0) { double[] mouse = camera.mouseWorld(); if (mouse != null) call("hz_mouse_target", dragJoint, worldX(mouse[0]), worldY(mouse[1])); }
			step();
			accumulatedUs -= STEP_US;
			steps++;
		}
		if (steps > 0) profileMs = (System.nanoTime() - t0) / 1e6 / steps;
		if (steps > 0 && card != null) frame(us);
		return card != null;
	}
	private void clearEvents() { begins.clear(); ends.clear(); sensorBegins.clear(); sensorEnds.clear(); }
	private void step() {
		call("hz_step", STEP, substeps);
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
	/** After a frame's steps (the Kit's order): the bodies synced and the kill floor, the keyboard, the player, the sprites,
	 *  the camera, then the contact and sensor messages and b2kFrame */
	private void frame(long us) {
		readPoses();
		if (killY != null) killFloor();
		input.tick(stack, us);
		player.tick();
		sprites.tick(us);
		camera.tick();
		sound.tick();
		if (card == null) return;
		if (contactTarget != null) {
			for (int[] p : begins) send("b2kContact", contactTarget, false, longId(p[0]), longId(p[1]));
			for (int[] p : ends) send("b2kEndContact", contactTarget, false, longId(p[0]), longId(p[1]));
			for (int[] p : sensorBegins) send("b2kSensorEnter", contactTarget, false, longId(p[0]), longId(p[1]));
			for (int[] p : sensorEnds) send("b2kSensorExit", contactTarget, false, longId(p[0]), longId(p[1]));
		}
		if (frameTarget != null) send("b2kFrame", frameTarget, true);
	}
	/** A message to an object of the card shown, through the script queue (dropped after a go) */
	void send(String message, OObject to, boolean once, String... params) {
		if (to != null && card != null) TTalk.CallCardMessage(message, params, to, card, once);
	}
	static void quietMessage(String name) { if (name != null && !name.isBlank()) notifications.add(name.toLowerCase(Locale.ROOT)); }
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
	private void killFloor() {
		for (Body b : new ArrayList<>(bodies.values())) {
			if (b.type == 0 || b.part == player.part() || screenY(b.y) <= killY) continue;
			send("b2kFell", frameTarget, false, b.part.getLongId());
			remove(b);
		}
	}
	String longId(int handle) {
		Body b = handle >= 1 && handle <= byHandle.size() ? byHandle.get(handle - 1) : null;
		return b == null ? "" : b.part.getLongId();
	}
	Body bodyOfHandle(int handle) { return handle >= 1 && handle <= byHandle.size() ? byHandle.get(handle - 1) : null; }

	/** Where physics (or the camera, or a sprite's binding) puts this part on the card shown, or null (its own place) */
	Pose pose(OObject part, OCard cd) {
		if (cd == null || card != cd || owner != this) return null;
		Body b = bodies.get(part);
		double cx, cy, degrees;
		if (b != null) { cx = screenX(b.x); cy = screenY(b.y); degrees = b.rotates ? -Math.toDegrees(b.angle) - b.rotation : 0; }
		else {
			double[] at = sprites.placed(part);
			if (at == null && !camera.moves(part)) return null;
			cx = at != null ? at[0] : part.left + part.width / 2.0;
			cy = at != null ? at[1] : part.top + part.height / 2.0;
			degrees = 0;
		}
		if (camera.moves(part)) {
			double[] shown = camera.toCard(cx, cy);
			boolean visible = camera.shows(shown[0], shown[1], part.width, part.height);
			return new Pose(shown[0], shown[1], degrees, visible);
		}
		return new Pose(cx, cy, degrees, true);
	}

	double screenX(double wx) { return originX + wx * scale; }
	double screenY(double wy) { return originY - wy * scale; }
	double worldX(double sx) { return (sx - originX) / scale; }
	double worldY(double sy) { return (originY - sy) / scale; }

	// ------------------------------------------------------------------ the words

	/** The physics words (commands; the functions below) */
	private static final Set<String> COMMANDS = Set.of(
		"b2ksetup", "b2kquickstart", "b2kstart", "b2kstop", "b2kpause", "b2kresume", "b2ksteponce", "b2kteardown", "b2kclear",
		"b2kaddwalls", "b2kaddground", "b2kwall", "b2kkillfloor", "b2ksync", "b2ksyncall", "b2kensurenativelib",
		"b2kaddbox", "b2kaddball", "b2kaddcapsule", "b2kaddpolygon", "b2kaddstatic", "b2kremove", "b2kreshape",
		"b2kspawnbox", "b2kspawnball", "b2kspawncapsule",
		"b2ksetbounce", "b2ksetfriction", "b2ksetdensity", "b2ksetvelocity", "b2kpush", "b2kimpulse", "b2kforce", "b2ktorque",
		"b2kangularimpulse", "b2kspin", "b2kspinby", "b2kmoveto", "b2ksetgravity", "b2ksetscale", "b2ksetorigin",
		"b2ksetsubsteps", "b2kenablesleeping", "b2kenablecontinuous", "b2kcontacttarget", "b2kframetarget", "b2ksetbullet",
		"b2ksetfixedrotation", "b2ksetgravityscale", "b2ksetdamping", "b2kwake", "b2ksleep", "b2ksetsleepenabled",
		"b2ksetsleepthreshold", "b2ksetstatic", "b2ksetdynamic", "b2ksetkinematic", "b2ksettype", "b2kdisable", "b2kenable",
		"b2kexplode", "b2kexplodelegacy", "b2ksetrestitutionthreshold", "b2ksetcontacttuning", "b2ksetjointtuning",
		"b2ksetmaxspeed", "b2kenablewarmstarting",
		// joints
		"b2khinge", "b2kweld", "b2krope", "b2kslider", "b2kwheel", "b2kremovejoint", "b2kmotor", "b2khingelimit",
		"b2kslidermotor", "b2ksliderlimit", "b2kwheelmotor", "b2kwheelspring", "b2kroperange", "b2kropesetlength", "b2kspring",
		"b2kweldspring", "b2kmotoroff", "b2khingelimitoff", "b2kslidermotoroff", "b2ksliderlimitoff", "b2kwheelmotoroff",
		"b2kmotorto", "b2knocollide", "b2krelease",
		// sensors, layers, chains
		"b2kaddsensor", "b2ksetsensor", "b2kdefinelayer", "b2ksetcategory", "b2ksetmask", "b2ksetcollisiongroup",
		"b2kchain", "b2ksmoothground", "b2kaddchain");
	private static final Set<String> FUNCTIONS = Set.of(
		"b2kposition", "b2kworldcenter", "b2kvelocity", "b2kspeed", "b2kangle", "b2kspinrate", "b2kmass", "b2kgravityscale",
		"b2kdamping", "b2kisawake", "b2kisbullet", "b2kisenabled", "b2kisrunning", "b2kbodycount", "b2kawakecount",
		"b2kawakebodycount", "b2kbodytype", "b2kbodyof", "b2kworld", "b2kversion", "b2ktoworldx", "b2ktoworldy", "b2ktoscreenx",
		"b2ktoscreeny", "b2kcontactcount", "b2kcontacta", "b2kcontactb", "b2kendcontactcount", "b2kendcontacta",
		"b2kendcontactb", "b2ksensorcount", "b2ksensorentersensor", "b2ksensorentervisitor", "b2ksensorexitcount",
		"b2ksensorexitsensor", "b2ksensorexitvisitor", "b2kcontrolat", "b2kcontrolcontains", "b2krayhit", "b2krayhitx",
		"b2krayhity", "b2krayhitnormalx", "b2krayhitnormaly", "b2kraydist", "b2krayhitall", "b2koverlap", "b2koverlapmoving",
		"b2koverlapcircle", "b2kgrab", "b2khingeangle", "b2ksliderpos", "b2kropelength", "b2klayerbits", "b2kprofile",
		"b2kframems", "b2ktime", "b2knumberor", "b2kclamp");

	/** Whether the shown card's Box2D keyboard is armed (b2kInputOn with a world): the arrow keys are the game's then */
	static boolean keyboardArmed() {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) return false;
		Physics2D p = st.animations.physics();
		return p.input.isOn() && p.card == st.curCard;
	}

	/** The messages the world sends (Box2Dxt dispatches them): one no handler takes is no error */
	static boolean isNotification(String message) {
		String w = message.toLowerCase(Locale.ROOT);
		return w.equals("b2kcontact") || w.equals("b2kendcontact") || w.equals("b2kframe") || w.equals("b2ksensorenter")
			|| w.equals("b2ksensorexit") || w.equals("b2kfell") || notifications.contains(w);
	}

	/** Whether this is one of the words (a command, or a function when isFunc) */
	static boolean handles(String word, boolean isFunc) {
		String w = word.toLowerCase(Locale.ROOT);
		if (isFunc) return FUNCTIONS.contains(w) || Box2DInput.FUNCTIONS.contains(w) || Box2DCamera.FUNCTIONS.contains(w)
			|| Box2DSprites.FUNCTIONS.contains(w) || Box2DSound.FUNCTIONS.contains(w) || Box2DPlayer.FUNCTIONS.contains(w);
		return COMMANDS.contains(w) || Box2DInput.COMMANDS.contains(w) || Box2DCamera.COMMANDS.contains(w)
			|| Box2DSprites.COMMANDS.contains(w) || Box2DSound.COMMANDS.contains(w) || Box2DPlayer.COMMANDS.contains(w)
			// (Box2Dxt's builders are commands that also answer: put b2kGrab(…) or b2kGrab …)
			|| w.equals("b2kgrab");
	}

	/** A b2k… command or function from the script: its result text (a command's goes to the result) */
	static String run(String word, String[] params, OObject target, MemoryData memData) throws xTalkException {
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) throw new xTalkException("There is no card for {0}", word);
		Extensions.Module module = Extensions.require(st, Extensions.BOX2D);
		Physics2D p = st.animations.physics();
		String result;
		synchronized (p.session) {
			p.bind(module);
			p.checkOwner();
			if (p.card != null && p.card != st.curCard) p.cardLeft(); // (a world of another card that was not left through the clock)
			p.session.physicsChanged();
			Args a = new Args(params, memData, target, st.curCard);
			String w = word.toLowerCase(Locale.ROOT);
			result = p.word(w, a);
			if (result == null) result = p.input.word(w, a);
			if (result == null) result = p.camera.word(w, a);
			if (result == null) result = p.sprites.word(w, a);
			if (result == null) result = p.sound.word(w, a);
			if (result == null) result = p.player.word(w, a);
			if (result == null) throw new xTalkException("Unknown Box2D word: {0}", word);
		}
		UiHost.get().animationChanged(st);
		return result;
	}

	/** A word's parameters (HyperTalk values), and where it was called */
	static final class Args {
		final String[] v; final MemoryData memData; final OObject target; final OCard card;
		Args(String[] v, MemoryData memData, OObject target, OCard card) { this.v = v == null ? new String[0] : v; this.memData = memData; this.target = target; this.card = card; }
		String text(int i) { return i < v.length && v[i] != null ? v[i] : ""; }
		boolean empty(int i) { return text(i).trim().isEmpty(); }
		double number(int i, double otherwise) {
			String s = text(i).trim();
			if (s.isEmpty()) return otherwise;
			try { double d = Double.parseDouble(s); return Double.isFinite(d) ? d : otherwise; } catch (NumberFormatException e) { return otherwise; }
		}
		boolean bool(int i) { return "true".equalsIgnoreCase(text(i).trim()); }
		/** false only when it says false (Box2Dxt's optional dyn flag) */
		boolean notFalse(int i) { return !"false".equalsIgnoreCase(text(i).trim()); }
		int count() { return v.length; }
	}

	/** The physics words; null: not one of them */
	private String word(String w, Args a) throws xTalkException {
		OCard cd = a.card;
		switch (w) {
			case "b2ksetup" -> setup(a.number(0, 0), a.number(1, -10), cd);
			case "b2kquickstart" -> { setup(0, a.number(0, -10), cd); walls(); start(cd); }
			case "b2kstart" -> start(cd);
			case "b2kstop" -> running = false;
			case "b2kpause" -> paused = true;
			case "b2kresume" -> { paused = false; lastUs = -1; }
			case "b2ksteponce" -> {
				if (card != null && running) { clearEvents(); step(); if (card != null) { frameMs = 1000.0 / 60; frame(lastFrameUs < 0 ? 0 : lastFrameUs + STEP_US); } }
			}
			case "b2kteardown" -> cardLeft();
			case "b2kclear" -> clear();
			case "b2kaddwalls" -> { if (card != null) walls(); }
			case "b2kaddground" -> {
				if (card != null) {
					int h = newBody(null, 0, 0, worldY(a.number(0, stack.height - 40)), 0, false);
					if (h > 0) call("hz_segment", h, -500, 0, 500, 0, 0.7, 0.1);
				}
			}
			case "b2kwall" -> { if (card != null) edge(worldX(a.number(0, 0)), worldY(a.number(1, 0)), worldX(a.number(2, 0)), worldY(a.number(3, 0))); }
			case "b2kkillfloor" -> killY = a.empty(0) ? null : a.number(0, 0);
			case "b2ksync", "b2ksyncall" -> { if (card != null) readPoses(); }
			case "b2kensurenativelib" -> { } // (HyperZebra carries the module itself)
			case "b2kaddbox" -> { return handleText(addBox(part(a, 0), a.notFalse(1), false)); }
			case "b2kaddstatic" -> { return handleText(addBox(part(a, 0), false, false)); }
			case "b2kaddball" -> { return handleText(addBall(part(a, 0), a.notFalse(1), false)); }
			case "b2kaddcapsule" -> { return handleText(addCapsule(part(a, 0), a.notFalse(1), false)); }
			case "b2kaddpolygon" -> { return handleText(addPolygon(part(a, 0), a.notFalse(1), false)); }
			case "b2kaddsensor" -> {
				OObject p = part(a, 0);
				String kind = a.text(1).trim().toLowerCase(Locale.ROOT);
				Body b = kind.equals("ball") ? addBall(p, false, true) : kind.equals("capsule") ? addCapsule(p, false, true) : addBox(p, false, true);
				return handleText(b);
			}
			case "b2ksetsensor" -> { Body b = body(a, 0); if (b != null && b.sensor != a.bool(1)) { b.sensor = a.bool(1); rebuild(b); } }
			case "b2kreshape" -> {
				Body b = body(a, 0);
				if (b != null) {
					String kind = a.text(1).trim().toLowerCase(Locale.ROOT);
					b.kind = switch (kind) { case "ball" -> Kind.BALL; case "capsule" -> Kind.CAPSULE; case "poly", "polygon" -> Kind.POLY; default -> Kind.BOX; };
					defaultMaterial(b);
					b.category = 1; b.mask = -1; b.group = 0;
					rebuild(b);
				}
			}
			case "b2kremove" -> { Body b = body(a, 0); if (b != null) remove(b); }
			case "b2kspawnbox" -> { return spawn("rectangle", a.number(0, originX), a.number(1, originY), clamp(a.number(2, 40), 1, 10000), clamp(a.number(3, a.number(2, 40)), 1, 10000), a.text(4), Kind.BOX); }
			case "b2kspawnball" -> { double d = clamp(a.number(2, 40), 1, 10000); return spawn("ellipse", a.number(0, originX), a.number(1, originY), d, d, a.text(3), Kind.BALL); }
			case "b2kspawncapsule" -> {
				double len = clamp(a.number(2, 80), 1, 10000), thick = clamp(a.number(3, 40), 1, 10000);
				return spawn("capsule", a.number(0, originX), a.number(1, originY), Math.max(len, thick), Math.min(len, thick), a.text(4), Kind.CAPSULE);
			}
			case "b2ksetbounce" -> { Body b = body(a, 0); if (b != null) { b.restitution = clamp(a.number(1, 0), 0, 2); call("hz_set_restitution", b.handle, b.restitution); } }
			case "b2ksetfriction" -> { Body b = body(a, 0); if (b != null) { b.friction = clamp(a.number(1, 0), 0, 10); call("hz_set_friction", b.handle, b.friction); } }
			case "b2ksetdensity" -> { Body b = body(a, 0); if (b != null) { b.density = clamp(a.number(1, 0), 0, 10000); call("hz_set_density", b.handle, b.density); } }
			case "b2ksetvelocity" -> { Body b = body(a, 0); if (b != null) call("hz_set_velocity", b.handle, a.number(1, 0) / scale, -a.number(2, 0) / scale); }
			case "b2kpush" -> { Body b = body(a, 0); if (b != null) call("hz_push", b.handle, a.number(1, 0) / scale, -a.number(2, 0) / scale); }
			case "b2kimpulse" -> { Body b = body(a, 0); if (b != null) call("hz_impulse", b.handle, a.number(1, 0) / scale, -a.number(2, 0) / scale); }
			case "b2kforce" -> { Body b = body(a, 0); if (b != null) call("hz_force", b.handle, a.number(1, 0) / scale, -a.number(2, 0) / scale); }
			case "b2ktorque" -> { Body b = body(a, 0); if (b != null) call("hz_torque", b.handle, a.number(1, 0)); }
			case "b2kangularimpulse" -> { Body b = body(a, 0); if (b != null) call("hz_angular_impulse", b.handle, a.number(1, 0)); }
			case "b2kspin" -> { Body b = body(a, 0); if (b != null) call("hz_set_spin", b.handle, Math.toRadians(a.number(1, 0))); }
			case "b2kspinby" -> { Body b = body(a, 0); if (b != null) call("hz_set_spin", b.handle, call("hz_spin", b.handle) + Math.toRadians(a.number(1, 0))); }
			case "b2kmoveto" -> { Body b = body(a, 0); if (b != null) moveTo(b, a.number(1, 0), a.number(2, 0), a.number(3, 0)); }
			case "b2ksetgravity" -> { if (card != null) call("hz_world_gravity", a.number(0, 0), a.number(1, -10)); }
			case "b2ksetscale" -> scale = clamp(a.number(0, scale), 1, 10000);
			case "b2ksetorigin" -> { originX = a.number(0, originX); originY = a.number(1, originY); }
			case "b2ksetsubsteps" -> substeps = (int) Math.round(clamp(a.number(0, substeps), 1, 64));
			case "b2kenablesleeping" -> { if (card != null) call("hz_world_sleeping", a.bool(0) ? 1 : 0); }
			case "b2kenablecontinuous" -> { if (card != null) call("hz_world_continuous", a.bool(0) ? 1 : 0); }
			case "b2kcontacttarget" -> contactTarget = object(a.text(0), a);
			case "b2kframetarget" -> frameTarget = object(a.text(0), a);
			case "b2ksetbullet" -> { Body b = body(a, 0); if (b != null) call("hz_set_bullet", b.handle, a.bool(1) ? 1 : 0); }
			case "b2ksetfixedrotation" -> { Body b = body(a, 0); if (b != null) call("hz_set_fixed_rotation", b.handle, a.bool(1) ? 1 : 0); }
			case "b2ksetgravityscale" -> { Body b = body(a, 0); if (b != null) call("hz_set_gravity_scale", b.handle, a.number(1, 1)); }
			case "b2ksetdamping" -> { Body b = body(a, 0); if (b != null) call("hz_set_damping", b.handle, a.number(1, 0), a.number(2, call("hz_body_value", b.handle, 4))); }
			case "b2kwake" -> { Body b = body(a, 0); if (b != null) call("hz_set_awake", b.handle, 1); }
			case "b2ksleep" -> { Body b = body(a, 0); if (b != null) call("hz_set_awake", b.handle, 0); }
			case "b2ksetsleepenabled" -> { Body b = body(a, 0); if (b != null) call("hz_set_sleep_enabled", b.handle, a.bool(1) ? 1 : 0); }
			case "b2ksetsleepthreshold" -> { Body b = body(a, 0); if (b != null) call("hz_set_sleep_threshold", b.handle, a.number(1, 0) / scale); }
			case "b2kdisable" -> { Body b = body(a, 0); if (b != null) call("hz_set_enabled", b.handle, 0); }
			case "b2kenable" -> { Body b = body(a, 0); if (b != null) call("hz_set_enabled", b.handle, 1); }
			case "b2ksetstatic" -> setType(body(a, 0), 0);
			case "b2ksetkinematic" -> setType(body(a, 0), 1);
			case "b2ksetdynamic" -> setType(body(a, 0), 2);
			case "b2ksettype" -> {
				String t = a.text(1).trim().toLowerCase(Locale.ROOT);
				setType(body(a, 0), t.equals("static") ? 0 : t.equals("kinematic") ? 1 : 2);
			}
			case "b2kexplode" -> {
				if (card != null) {
					double r = a.number(2, 180), power = a.number(3, 900);
					call("hz_explode", worldX(a.number(0, 0)), worldY(a.number(1, 0)), r / scale, r / scale * 0.5, power / scale);
				}
			}
			case "b2kexplodelegacy" -> { if (card != null) explodeLegacy(a.number(0, 0), a.number(1, 0), a.number(2, 180), a.number(3, 900)); }
			case "b2ksetrestitutionthreshold" -> call("hz_world_tuning", 0, a.number(0, 40) / scale, 0, 0);
			case "b2ksetcontacttuning" -> call("hz_world_tuning", 1, a.number(0, 30), a.number(1, 10), a.number(2, 120) / scale);
			case "b2ksetjointtuning" -> call("hz_world_tuning", 2, a.number(0, 60), a.number(1, 2), 0);
			case "b2ksetmaxspeed" -> call("hz_world_tuning", 3, a.number(0, 4 * scale * 100) / scale, 0, 0);
			case "b2kenablewarmstarting" -> call("hz_world_tuning", 4, a.bool(0) ? 1 : 0, 0, 0);
			// joints
			case "b2khinge" -> {
				Body A = body(a, 0); Integer B = otherBody(a, 1);
				return Integer.toString(A == null || B == null ? 0 : (int) call("hz_joint_hinge", A.handle, B, worldX(a.number(2, 0)), worldY(a.number(3, 0))));
			}
			case "b2kweld" -> { Body A = body(a, 0), B = body(a, 1); return Integer.toString(A == null || B == null ? 0 : (int) call("hz_joint_weld", A.handle, B.handle)); }
			case "b2krope" -> {
				Body A = body(a, 0), B = body(a, 1);
				return Integer.toString(A == null || B == null ? 0 : (int) call("hz_joint_distance", A.handle, B.handle, a.empty(2) ? 0 : a.number(2, 0) / scale));
			}
			case "b2kslider" -> {
				Body mover = body(a, 0); Integer fixed = otherBody(a, 1);
				double d = Math.toRadians(a.number(2, 90));
				return Integer.toString(mover == null || fixed == null ? 0 : (int) call("hz_joint_slider", fixed, mover.handle, Math.cos(d), -Math.sin(d)));
			}
			case "b2kwheel" -> {
				Body A = body(a, 0), B = body(a, 1);
				if (A == null || B == null) return "0";
				double x = a.empty(2) ? B.x : worldX(a.number(2, 0)), y = a.empty(3) ? B.y : worldY(a.number(3, 0));
				double ax = 0, ay = 1;
				if (!a.empty(4)) { double d = Math.toRadians(a.number(4, 90)); ax = Math.cos(d); ay = -Math.sin(d); }
				return Integer.toString((int) call("hz_joint_wheel", A.handle, B.handle, x, y, ax, ay));
			}
			case "b2kmotorto" -> {
				Body mover = body(a, 0); Integer ref = otherBody(a, 1);
				return Integer.toString(mover == null || ref == null ? 0 : (int) call("hz_joint_motor", ref, mover.handle, a.number(2, 0) / scale,
					-a.number(3, 0) / scale, Math.toRadians(a.number(4, 0)), a.number(5, 1000), a.number(6, 1000), 0.3));
			}
			case "b2knocollide" -> { Body A = body(a, 0), B = body(a, 1); return Integer.toString(A == null || B == null ? 0 : (int) call("hz_joint_filter", A.handle, B.handle)); }
			case "b2kremovejoint" -> call("hz_joint_destroy", joint(a));
			case "b2kmotor", "b2kwheelmotor" -> call("hz_joint_set_motor", joint(a), 1, Math.toRadians(a.number(1, 0)), a.number(2, 1000));
			case "b2kslidermotor" -> call("hz_joint_set_motor", joint(a), 1, a.number(1, 0) / scale, a.number(2, 1000));
			case "b2kmotoroff", "b2kslidermotoroff", "b2kwheelmotoroff" -> call("hz_joint_set_motor", joint(a), 0, 0, 0);
			case "b2khingelimit" -> call("hz_joint_set_limit", joint(a), 1, Math.toRadians(a.number(1, 0)), Math.toRadians(a.number(2, 0)));
			case "b2ksliderlimit" -> call("hz_joint_set_limit", joint(a), 1, a.number(1, 0) / scale, a.number(2, 0) / scale);
			case "b2kroperange" -> call("hz_joint_set_limit", joint(a), 1, a.number(1, 0) / scale, a.number(2, 0) / scale);
			case "b2khingelimitoff", "b2ksliderlimitoff" -> call("hz_joint_set_limit", joint(a), 0, 0, 0);
			case "b2kwheelspring" -> call("hz_joint_set_spring", joint(a), 1, a.number(1, 4), a.number(2, 0.7));
			case "b2kspring" -> call("hz_joint_set_spring", joint(a), 1, a.number(1, 0), a.number(2, 0.5));
			case "b2kweldspring" -> { double hz = a.number(1, 0); call("hz_joint_set_spring", joint(a), hz > 0 ? 1 : 0, hz, a.number(2, 0.5)); }
			case "b2kropesetlength" -> {
				int j = joint(a);
				double len = Math.max(0.005, a.number(1, 0) / scale);
				call("hz_joint_set_length", j, len);
				call("hz_joint_set_limit", j, 1, 0, len);
			}
			case "b2krelease" -> { if (dragJoint > 0) call("hz_joint_destroy", dragJoint); dragJoint = 0; }
			// layers
			case "b2kdefinelayer" -> { return Integer.toString(defineLayer(a.text(0).trim())); }
			case "b2ksetcategory" -> { Body b = body(a, 0); if (b != null) { b.category = layerBits(a.text(1)); call("hz_set_filter", b.handle, b.category, b.mask, b.group); } }
			case "b2ksetmask" -> {
				Body b = body(a, 0);
				// (the Kit's one-way layer is always in a mask set this way: a body with rules of its own still stands on chains)
				if (b != null) { b.mask = (long) layerBits(a.text(1)) | (long) ONE_WAY; call("hz_set_filter", b.handle, b.category, b.mask, b.group); }
			}
			case "b2ksetcollisiongroup" -> { Body b = body(a, 0); if (b != null) { b.group = (int) a.number(1, 0); call("hz_set_filter", b.handle, b.category, b.mask, b.group); } }
			// chains
			case "b2kchain", "b2ksmoothground" -> {
				if (card == null) return "0";
				List<double[]> pts = points(a.text(0));
				int h = newBody(null, 0, 0, 0, 0, false);
				if (h <= 0) return "0";
				call("hz_points_clear");
				for (double[] p : pts) call("hz_point", worldX(p[0]), worldY(p[1]));
				boolean ok = call("hz_chain", h, w.equals("b2kchain") && a.bool(1) ? 1 : 0, 0.6, 0.1, ONE_WAY, -1) != 0;
				if (ok) oneWayHandles.add(h);
				return Integer.toString(ok ? h : 0);
			}
			case "b2kaddchain" -> {
				OObject p = part(a, 0);
				if (card == null) return "0";
				double cx = p.left + p.width / 2.0, cy = p.top + p.height / 2.0;
				int h = newBody(p, 0, worldX(cx), worldY(cy), 0, false);
				if (h <= 0) return "0";
				Body b = bodies.get(p);
				b.kind = Kind.CHAIN;
				call("hz_points_clear");
				for (double[] q : points(a.text(1))) call("hz_point", (q[0] - cx) / scale, -(q[1] - cy) / scale);
				call("hz_chain", h, a.bool(2) ? 1 : 0, 0.6, 0.1, 1, -1);
				return Integer.toString(h);
			}
			// functions
			case "b2kposition" -> { Body b = body(a, 0); return b == null ? "0,0" : num(screenX(b.x)) + "," + num(screenY(b.y)); }
			case "b2kworldcenter" -> { Body b = body(a, 0); return b == null ? "0,0" : num(screenX(call("hz_body_value", b.handle, 0))) + "," + num(screenY(call("hz_body_value", b.handle, 1))); }
			case "b2kvelocity" -> { Body b = body(a, 0); return b == null ? "0,0" : num(call("hz_vx", b.handle) * scale) + "," + num(-call("hz_vy", b.handle) * scale); }
			case "b2kspeed" -> { Body b = body(a, 0); return b == null ? "0" : num(Math.hypot(call("hz_vx", b.handle), call("hz_vy", b.handle)) * scale); }
			case "b2kangle" -> { Body b = body(a, 0); return b == null ? "0" : num(Math.toDegrees(b.angle)); }
			case "b2kspinrate" -> { Body b = body(a, 0); return b == null ? "0" : num(Math.toDegrees(call("hz_spin", b.handle))); }
			case "b2kmass" -> { Body b = body(a, 0); return b == null ? "0" : num(call("hz_mass", b.handle)); }
			case "b2kgravityscale" -> { Body b = body(a, 0); return b == null ? "1" : num(call("hz_body_value", b.handle, 2)); }
			case "b2kdamping" -> { Body b = body(a, 0); return b == null ? "0,0" : num(call("hz_body_value", b.handle, 3)) + "," + num(call("hz_body_value", b.handle, 4)); }
			case "b2kisawake" -> { Body b = body(a, 0); return bool(b != null && call("hz_awake", b.handle) != 0); }
			case "b2kisbullet" -> { Body b = body(a, 0); return bool(b != null && call("hz_body_value", b.handle, 5) != 0); }
			case "b2kisenabled" -> { Body b = body(a, 0); return bool(b != null && call("hz_body_value", b.handle, 6) != 0); }
			case "b2kbodytype" -> { Body b = body(a, 0); return b == null ? "" : b.type == 2 ? "dynamic" : b.type == 1 ? "kinematic" : "static"; }
			case "b2kbodyof" -> { Body b = body(a, 0); return b == null ? "" : Integer.toString(b.handle); }
			case "b2kworld" -> { return card == null ? "" : "1"; }
			case "b2kisrunning" -> { return bool(running && !paused && card != null); }
			case "b2kbodycount" -> { return Integer.toString(bodies.size()); }
			case "b2kawakecount", "b2kawakebodycount" -> { return card == null ? "0" : num(call("hz_awake_count")); }
			case "b2kversion" -> { return Integer.toString(Extensions.BOX2D.api()); }
			case "b2ktoworldx" -> { return num(worldX(a.number(0, 0))); }
			case "b2ktoworldy" -> { return num(worldY(a.number(0, 0))); }
			case "b2ktoscreenx" -> { return num(screenX(a.number(0, 0))); }
			case "b2ktoscreeny" -> { return num(screenY(a.number(0, 0))); }
			case "b2kcontactcount" -> { return Integer.toString(begins.size()); }
			case "b2kendcontactcount" -> { return Integer.toString(ends.size()); }
			case "b2ksensorcount" -> { return Integer.toString(sensorBegins.size()); }
			case "b2ksensorexitcount" -> { return Integer.toString(sensorEnds.size()); }
			case "b2kcontacta", "b2kcontactb" -> { return pairPart(begins, a, w.endsWith("a") ? 0 : 1); }
			case "b2kendcontacta", "b2kendcontactb" -> { return pairPart(ends, a, w.endsWith("a") ? 0 : 1); }
			case "b2ksensorentersensor", "b2ksensorentervisitor" -> { return pairPart(sensorBegins, a, w.endsWith("sensor") ? 0 : 1); }
			case "b2ksensorexitsensor", "b2ksensorexitvisitor" -> { return pairPart(sensorEnds, a, w.endsWith("sensor") ? 0 : 1); }
			case "b2kcontrolat" -> { return card == null ? "" : longId((int) call("hz_body_at", worldX(a.number(0, 0)), worldY(a.number(1, 0)), 0)); }
			case "b2kcontrolcontains" -> { Body b = body(a, 0); return bool(b != null && call("hz_test_point", b.handle, worldX(a.number(1, 0)), worldY(a.number(2, 0))) != 0); }
			case "b2krayhit" -> { return rayHit(a.number(0, 0), a.number(1, 0), a.number(2, 0), a.number(3, 0)); }
			case "b2krayhitx" -> { return rayHit ? num(rayX) : ""; }
			case "b2krayhity" -> { return rayHit ? num(rayY) : ""; }
			case "b2krayhitnormalx" -> { return rayHit ? num(rayNX) : ""; }
			case "b2krayhitnormaly" -> { return rayHit ? num(rayNY) : ""; }
			case "b2kraydist" -> { return rayHit ? num(rayDist) : ""; }
			case "b2krayhitall" -> { return card == null ? "" : found((int) call("hz_ray_all", worldX(a.number(0, 0)), worldY(a.number(1, 0)), worldX(a.number(2, 0)), worldY(a.number(3, 0)))); }
			case "b2koverlap", "b2koverlapmoving" -> {
				return card == null ? "" : found((int) call("hz_overlap_box", worldX(a.number(0, 0)), worldY(a.number(1, 0)), worldX(a.number(2, 0)), worldY(a.number(3, 0)), w.endsWith("moving") ? 1 : 0));
			}
			case "b2koverlapcircle" -> { return card == null ? "" : found((int) call("hz_overlap_circle", worldX(a.number(0, 0)), worldY(a.number(1, 0)), a.number(2, 0) / scale, 0)); }
			case "b2kgrab" -> { return grab(a.number(0, 0), a.number(1, 0)); }
			case "b2khingeangle" -> { return num(Math.toDegrees(call("hz_joint_value", joint(a)))); }
			case "b2ksliderpos", "b2kropelength" -> { return num(call("hz_joint_value", joint(a)) * scale); }
			case "b2klayerbits" -> { return num(layerBits(a.text(0))); }
			case "b2kprofile" -> { return num(profileMs) + ",0,0"; }
			case "b2kframems" -> { return num(frameMs); }
			//the world's own clock: 1/60 s a step since b2kStart (a game's ticks follow the steps on any display, and in tests)
			case "b2ktime" -> { return num(simUs / 1000.0); }
			case "b2knumberor" -> { return a.empty(0) || !isNumber(a.text(0)) ? a.text(1) : a.text(0).trim(); }
			case "b2kclamp" -> { return num(isNumber(a.text(0)) ? clamp(a.number(0, 0), a.number(1, 0), a.number(2, 0)) : a.number(1, 0)); }
			default -> { return null; }
		}
		return "";
	}

	// ------------------------------------------------------------------ the world and its bodies

	private void setup(double gx, double gy, OCard cd) {
		cardLeft();
		call("hz_world_create", gx, gy);
		owner = this;
		card = cd;
		scale = 40; originX = stack.width / 2; originY = stack.height - 40; substeps = 4;
		running = false; paused = false; lastUs = -1; lastFrameUs = -1; accumulatedUs = 0; simUs = 0;
	}
	/** b2kSetup when there is no world yet (the Kit's builders start one) */
	void ensureWorld(OCard cd) { if (card == null) setup(0, -10, cd); }
	private void start(OCard cd) {
		if (card == null) setup(0, -10, cd);
		running = true; paused = false; lastUs = -1; lastFrameUs = -1; accumulatedUs = 0;
	}
	private void walls() {
		double l = worldX(0), r = worldX(stack.width), t = worldY(0), b = worldY(stack.height);
		edge(l, b, r, b); edge(l, t, r, t); edge(l, b, l, t); edge(r, b, r, t);
	}
	private void edge(double x1, double y1, double x2, double y2) {
		int h = newBody(null, 0, 0, 0, 0, false);
		if (h > 0) call("hz_segment", h, x1, y1, x2, y2, 0.6, 0.1);
	}
	/** b2kClear: the moving bodies go (and the parts the Kit made for them), the sprites, the player; the world stays */
	private void clear() {
		sprites.clear(false);
		player.forget(false);
		for (Body b : new ArrayList<>(bodies.values())) if (b.type != 0) remove(b);
		if (dragJoint > 0) { call("hz_joint_destroy", dragJoint); dragJoint = 0; }
	}
	/** A body (part null: a wall's, a chain's); its handle, 0 when there is no world */
	int newBody(OObject part, int type, double x, double y, double angle, boolean fixedRotation) {
		if (card == null) return 0;
		int h = (int) call("hz_body", type, x, y, angle, fixedRotation ? 1 : 0);
		if (h <= 0 || card == null) return 0;
		while (byHandle.size() < h) byHandle.add(null);
		if (part != null) {
			Body old = bodies.remove(part);
			if (old != null) { call("hz_destroy", old.handle); byHandle.set(old.handle - 1, null); }
			Body b = new Body(part, h);
			b.type = type;
			b.x = (float) x; b.y = (float) y; b.angle = (float) angle;
			bodies.put(part, b);
			byHandle.set(h - 1, b);
		}
		return h;
	}
	void remove(Body b) {
		call("hz_destroy", b.handle);
		bodies.remove(b.part);
		if (b.handle - 1 < byHandle.size()) byHandle.set(b.handle - 1, null);
		if (b.spawned && b.part instanceof OShape s) removeMade(s);
		sprites.forget(b.part);
	}
	private static void defaultMaterial(Body b) {
		b.density = 1; b.friction = 0.4; b.restitution = b.kind == Kind.BALL ? 0.4 : 0.2;
	}
	/** A body for a part: its centre, its turn (a shape's own rotation), Box2Dxt's rule for which parts turn */
	private Body attach(OObject p, Kind kind, boolean dynamic, boolean sensor) {
		if (card == null || p.width <= 0 || p.height <= 0) return null;
		boolean shape = p instanceof OShape;
		double rotation = shape ? ((OShape) p).rotation : 0;
		double cx = p.left + p.width / 2.0, cy = p.top + p.height / 2.0;
		double[] placed = sprites.placed(p);
		if (placed != null) { cx = placed[0]; cy = placed[1]; }
		// (Box2Dxt: a graphic turns with its body; another part keeps upright, a box's or capsule's rotation fixed)
		boolean fixed = !shape && kind != Kind.BALL;
		int h = newBody(p, dynamic ? 2 : 0, worldX(cx), worldY(cy), Math.toRadians(-rotation), fixed);
		if (h <= 0) return null;
		Body b = bodies.get(p);
		b.rotates = shape; b.rotation = rotation; b.kind = kind; b.sensor = sensor;
		defaultMaterial(b);
		if (!makeShape(b)) { remove(b); return null; }
		return b;
	}
	Body addBox(OObject p, boolean dynamic, boolean sensor) { return attach(p, Kind.BOX, dynamic, sensor); }
	Body addBall(OObject p, boolean dynamic, boolean sensor) { return attach(p, Kind.BALL, dynamic, sensor); }
	Body addCapsule(OObject p, boolean dynamic, boolean sensor) { return attach(p, Kind.CAPSULE, dynamic, sensor); }
	private Body addPolygon(OObject p, boolean dynamic, boolean sensor) { return attach(p, Kind.POLY, dynamic, sensor); }
	/** The body's shape from its part's size now (and the kind, the sensor flag, the material and filter kept) */
	boolean makeShape(Body b) {
		OObject p = b.part;
		call("hz_shape_options", b.sensor ? 1 : 0, b.category, b.mask, b.group);
		double w = (b.shapeW > 0 ? b.shapeW : p.width) / scale, h = (b.shapeH > 0 ? b.shapeH : p.height) / scale;
		return switch (b.kind) {
			case BALL -> call("hz_circle", b.handle, w / 2, b.density, b.friction, b.restitution) != 0;
			case CAPSULE -> {
				boolean horizontal = w >= h;
				double r = (horizontal ? h : w) / 2, half = Math.max(0, (horizontal ? w : h) / 2 - r);
				yield call("hz_capsule", b.handle, half, r, horizontal ? 1 : 0, b.density, b.friction, b.restitution) != 0;
			}
			case POLY -> {
				call("hz_points_clear");
				for (double[] q : outline(p)) call("hz_point", q[0] / scale, -q[1] / scale);
				yield call("hz_polygon", b.handle, b.density, b.friction, b.restitution) != 0;
			}
			default -> call("hz_box", b.handle, w / 2, h / 2, b.density, b.friction, b.restitution) != 0;
		};
	}
	/** The shape made again (b2kReshape, b2kSetSensor, the player's crawl): the same body, its joints kept */
	void rebuild(Body b) {
		call("hz_clear_shape", b.handle);
		makeShape(b);
	}
	/** A shape's outline about its centre (card pixels, unrotated): the convex hull of its points, at most 8 corners */
	private static List<double[]> outline(OObject p) {
		List<double[]> pts = new ArrayList<>();
		double cx = p.width / 2.0, cy = p.height / 2.0;
		if (p instanceof OShape s) {
			java.awt.geom.PathIterator it = s.geometry().getPathIterator(null, 0.5);
			double[] c = new double[6];
			while (!it.isDone()) {
				int t = it.currentSegment(c);
				if (t == java.awt.geom.PathIterator.SEG_MOVETO || t == java.awt.geom.PathIterator.SEG_LINETO) pts.add(new double[]{c[0] - cx, c[1] - cy});
				it.next();
			}
		}
		if (pts.size() < 3) { pts.clear(); pts.add(new double[]{-cx, -cy}); pts.add(new double[]{cx, -cy}); pts.add(new double[]{cx, cy}); pts.add(new double[]{-cx, cy}); }
		List<double[]> hull = hull(pts);
		while (hull.size() > 8) { // (Box2D's polygons have at most 8 corners: the one that adds least goes)
			int least = 0; double area = Double.MAX_VALUE;
			for (int i = 0; i < hull.size(); i++) {
				double[] a = hull.get((i + hull.size() - 1) % hull.size()), b = hull.get(i), c = hull.get((i + 1) % hull.size());
				double t = Math.abs((b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1]));
				if (t < area) { area = t; least = i; }
			}
			hull.remove(least);
		}
		return hull;
	}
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
		return h;
	}
	void setType(Body b, int type) {
		if (b == null) return;
		b.type = type;
		call("hz_set_type", b.handle, type);
	}
	void moveTo(Body b, double x, double y, double degrees) {
		b.x = (float) worldX(x); b.y = (float) worldY(y);
		b.angle = (float) Math.toRadians(degrees);
		call("hz_set_transform", b.handle, b.x, b.y, b.angle);
		if (card != null) readPoses();
	}
	private void explodeLegacy(double x, double y, double radius, double power) {
		for (Body b : bodies.values()) {
			if (b.type != 2) continue;
			double dx = screenX(b.x) - x, dy = screenY(b.y) - y, d = Math.hypot(dx, dy);
			if (d >= radius || d < 1e-6) continue;
			double f = power * (1 - d / radius) / d;
			call("hz_push", b.handle, dx * f / scale, -dy * f / scale);
		}
	}
	private String grab(double x, double y) {
		if (card == null) return "";
		int h = (int) call("hz_body_at", worldX(x), worldY(y), 1);
		Body b = bodyOfHandle(h);
		if (b == null) return "";
		if (dragJoint > 0) call("hz_joint_destroy", dragJoint);
		dragJoint = (int) call("hz_joint_mouse", h, worldX(x), worldY(y), 6, 0.7, 4000);
		return b.part.getLongId();
	}
	private String rayHit(double x1, double y1, double x2, double y2) {
		rayHit = false;
		if (card == null) return "";
		int h = (int) call("hz_ray", worldX(x1), worldY(y1), worldX(x2), worldY(y2));
		if (h < 0) return "";
		rayHit = true;
		rayX = Math.round(screenX(call("hz_ray_value", 0)));
		rayY = Math.round(screenY(call("hz_ray_value", 1)));
		rayNX = call("hz_ray_value", 2);
		rayNY = -call("hz_ray_value", 3);
		rayDist = call("hz_ray_value", 4) * Math.hypot(x2 - x1, y2 - y1);
		return longId(h);
	}
	/** The query's bodies (hz_found) as the long ids of their parts, a line each (walls and chains left out) */
	private String found(int count) {
		if (count <= 0) return "";
		int at = (int) call("hz_found");
		if (at == 0) return "";
		int[] hs = new int[count];
		m.readInts(at, hs, count);
		StringBuilder out = new StringBuilder();
		for (int h : hs) { String id = longId(h); if (!id.isEmpty()) out.append(id).append('\n'); }
		return out.toString();
	}
	private String pairPart(List<int[]> list, Args a, int which) {
		int i = (int) a.number(0, 0);
		return i < 1 || i > list.size() ? "" : longId(list.get(i - 1)[which]);
	}
	private int defineLayer(String name) {
		if (name.isEmpty()) return 0;
		Integer bit = layers.get(name.toLowerCase(Locale.ROOT));
		if (bit != null) return bit;
		if (nextLayerBit > 1073741824 || nextLayerBit < 1) return 0;
		layers.put(name.toLowerCase(Locale.ROOT), nextLayerBit);
		int b = nextLayerBit;
		nextLayerBit *= 2;
		return b;
	}
	/** A comma or space list of layer names (defined as they come) or numbers as one bit mask; "oneway" is the Kit's 2^31 */
	double layerBits(String list) {
		long bits = 0;
		for (String item : list.split("[,\\s]+")) {
			String t = item.trim();
			if (t.isEmpty()) continue;
			if (t.equalsIgnoreCase("oneway")) { bits |= (long) ONE_WAY; continue; }
			if (isNumber(t)) { bits |= (long) Double.parseDouble(t); continue; }
			bits |= defineLayer(t);
		}
		return bits & 0xFFFFFFFFL;
	}
	boolean standsOnOneWay(int handle) { return oneWayHandles.contains(handle); }

	// ------------------------------------------------------------------ parts the Kit makes (spawn, sprites)

	/** A temporary shape on the card shown (never saved): it goes when the world ends. Under the camera, it scrolls. */
	OShape makeShape(String kind, double x, double y, double w, double h, String color, OCard cd) {
		OShape s = OShape.create(cd, cd.newPartId(), kind.equals("capsule") ? "polygon" : kind.equals("sprite") ? "rectangle" : kind);
		s.temporary = true;
		s.name = "b2kspawn_" + s.id;
		s.width = (int) Math.round(w); s.height = (int) Math.round(h);
		s.left = (int) Math.round(x - w / 2); s.top = (int) Math.round(y - h / 2);
		s.strokeColor = new java.awt.Color(20, 20, 24); s.strokeWidth = 1;
		java.awt.Color fill = colour(color);
		s.fillColor = fill != null ? fill : new java.awt.Color(200, 200, 205);
		if (kind.equals("capsule")) s.pathData = capsulePath(w, h);
		if (kind.equals("sprite")) { s.strokeColor = null; s.fillColor = null; }
		ArrayList<OShape> list = new ArrayList<>(cd.shapeList == null ? List.of() : cd.shapeList);
		list.add(s);
		cd.shapeList = list; // (copy on write: the painting thread may be going through the old list)
		made.add(s);
		if (camera.on()) camera.adopt(s);
		UiHost.get().temporaryShapeView(s, true);
		return s;
	}
	void removeMade(OShape s) {
		made.remove(s);
		camera.forget(s);
		if (s.parent instanceof OCardBase owner && owner.shapeList != null && owner.shapeList.contains(s)) {
			ArrayList<OShape> list = new ArrayList<>(owner.shapeList);
			list.remove(s);
			owner.shapeList = list;
		}
		UiHost.get().temporaryShapeView(s, false);
	}
	boolean isMade(OObject p) { return p instanceof OShape s && made.contains(s); }
	private String spawn(String kind, double x, double y, double w, double h, String color, Kind body) {
		if (card == null) return "";
		OShape s = makeShape(kind, x, y, w, h, color, card);
		Body b = attach(s, body, true, false);
		if (b == null) { removeMade(s); return ""; }
		b.spawned = true;
		return s.getLongId();
	}
	/** A capsule's outline as a polygon path (18 points: two half circles) in the shape's own frame */
	private static String capsulePath(double w, double h) {
		StringBuilder d = new StringBuilder();
		double r = Math.min(w, h) / 2;
		boolean horizontal = w >= h;
		for (int i = 0; i < 18; i++) {
			boolean first = i < 9;
			double t = Math.PI * (i % 9) / 8;
			double x, y;
			if (horizontal) { double c = first ? w - r : r; double a = first ? -Math.PI / 2 + t : Math.PI / 2 + t; x = c + r * Math.cos(a); y = h / 2 + r * Math.sin(a); }
			else { double c = first ? r : h - r; double a = first ? Math.PI + t : t; x = w / 2 + r * Math.cos(a); y = c + r * Math.sin(a); }
			d.append(i == 0 ? "M " : " L ").append(OShape.num(x)).append(',').append(OShape.num(y));
		}
		return d.append(" Z").toString();
	}
	private static final Map<String,java.awt.Color> COLOURS = Map.ofEntries(
		Map.entry("orange", new java.awt.Color(255, 165, 0)), Map.entry("gold", new java.awt.Color(255, 215, 0)),
		Map.entry("purple", new java.awt.Color(128, 0, 128)), Map.entry("brown", new java.awt.Color(165, 42, 42)),
		Map.entry("pink", new java.awt.Color(255, 192, 203)), Map.entry("cyan", java.awt.Color.CYAN), Map.entry("magenta", java.awt.Color.MAGENTA),
		Map.entry("navy", new java.awt.Color(0, 0, 128)), Map.entry("teal", new java.awt.Color(0, 128, 128)), Map.entry("olive", new java.awt.Color(128, 128, 0)),
		Map.entry("maroon", new java.awt.Color(128, 0, 0)), Map.entry("silver", new java.awt.Color(192, 192, 192)), Map.entry("lime", new java.awt.Color(0, 255, 0)),
		Map.entry("violet", new java.awt.Color(238, 130, 238)), Map.entry("tan", new java.awt.Color(210, 180, 140)), Map.entry("coral", new java.awt.Color(255, 127, 80)),
		Map.entry("salmon", new java.awt.Color(250, 128, 114)), Map.entry("khaki", new java.awt.Color(240, 230, 140)), Map.entry("indigo", new java.awt.Color(75, 0, 130)),
		Map.entry("crimson", new java.awt.Color(220, 20, 60)), Map.entry("skyblue", new java.awt.Color(135, 206, 235)), Map.entry("darkgreen", new java.awt.Color(0, 100, 0)),
		Map.entry("lightgray", new java.awt.Color(211, 211, 211)), Map.entry("darkgray", new java.awt.Color(169, 169, 169)));
	/** A colour as HyperTalk scripts give it: "r,g,b" (0-255), a name, #rrggbb */
	static java.awt.Color colour(String text) {
		String t = text == null ? "" : text.trim();
		if (t.isEmpty()) return null;
		String[] rgb = t.split(",");
		if (rgb.length == 3) {
			try { return new java.awt.Color(c255(rgb[0]), c255(rgb[1]), c255(rgb[2])); } catch (NumberFormatException e) { return null; }
		}
		java.awt.Color c = COLOURS.get(t.toLowerCase(Locale.ROOT).replace(" ", ""));
		return c != null ? c : OShape.color(t);
	}
	private static int c255(String s) { return (int) Math.max(0, Math.min(255, Math.round(Double.parseDouble(s.trim())))); }

	// ------------------------------------------------------------------ parameters

	static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
	static String bool(boolean b) { return b ? "true" : "false"; }
	static boolean isNumber(String s) {
		try { return Double.isFinite(Double.parseDouble(s.trim())); } catch (NumberFormatException e) { return false; }
	}
	static String num(double v) {
		if (v == Math.rint(v) && Math.abs(v) < 1e15) return Long.toString((long) v);
		return TTalk.numFormat.format(v);
	}
	private static String handleText(Body b) { return b == null ? "0" : Integer.toString(b.handle); }
	/** "x,y" a line each (or all on one line, x,y,x,y…) */
	static List<double[]> points(String text) {
		List<double[]> out = new ArrayList<>();
		String[] items = text.replace('\r', '\n').replace('\n', ',').split(",");
		for (int i = 0; i + 1 < items.length; i += 2) {
			if (items[i].trim().isEmpty() || items[i + 1].trim().isEmpty()) { i--; continue; }
			try { out.add(new double[]{Double.parseDouble(items[i].trim()), Double.parseDouble(items[i + 1].trim())}); }
			catch (NumberFormatException e) { /* left out */ }
		}
		return out;
	}
	static OObject object(String reference, Args a) throws xTalkException {
		String r = reference.trim();
		if (r.isEmpty()) return null;
		OObject o = TTalk.getObject(r, a.memData, a.target);
		if (o == null) throw new xTalkException("No such object: {0}", r);
		return o;
	}
	/** A part of the card shown (or of its background) */
	OObject part(Args a, int i) throws xTalkException {
		OObject o = object(a.text(i), a);
		if (o == null) throw new xTalkException("No such object: {0}", a.text(i));
		if (!(o instanceof OButton || o instanceof OField || o instanceof OShape) || o.parent != a.card && o.parent != a.card.bg)
			throw new xTalkException("Box2D needs a button, field or shape of this card: {0}", a.text(i));
		return o;
	}
	/** The body of the part a parameter names, or null (a part without one is left alone, as Box2Dxt does) */
	Body body(Args a, int i) throws xTalkException {
		if (card == null) return null;
		OObject o = object(a.text(i), a);
		return o == null ? null : bodies.get(o);
	}
	/** A joint's other body: empty = the world (0), else the part's body handle; null when that part has no body */
	private Integer otherBody(Args a, int i) throws xTalkException {
		if (a.empty(i)) return 0;
		Body b = body(a, i);
		return b == null ? null : b.handle;
	}
	private static int joint(Args a) { return (int) a.number(0, 0); }
}
