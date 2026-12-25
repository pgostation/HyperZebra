import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperZebra's 2D physics words (Physics2D, BOX2D-ja.md) in the player's loop on the JVM (PlayerSim): joints (hinge with a
 * limit and a motor, fixed, slider, distance, wheel), triggers and their messages both ways, collision groups, the card's
 * walls2D and gravity2D, push2D (with and turning), force, velocity and angularVelocity, the character (walk, grounded),
 * rayCastBody2D / bodiesNear2D / bodiesIn2D with groups, blast2D, grab2D and release2D, a sprite of the layer as a body,
 * the errors a script gets, and that nothing of it is saved.
 */
public class Physics2DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static PlayerSim sim;
	private static OStack stack;

	private static OShape shape(OCard card, String name, String kind, int x, int y, int w, int h) {
		OShape s = OShape.create(card, card.newPartId(), kind);
		s.name = name; s.left = x; s.top = y; s.width = w; s.height = h;
		card.shapeList.add(s);
		return s;
	}
	private static void run(int frames) { for (int i = 0; i < frames; i++) { sim.sleep(16_666_667L); sim.turns(1); } }
	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static String fn(String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	/** The error a line gives (posts and dialogs), "" when none */
	private static String error(String line) {
		int posts = sim.posts.size(), dialogs = sim.dialogs.size();
		CorePlayerTest.msg(sim, line);
		return String.join("\n", sim.posts.subList(posts, sim.posts.size())).replaceAll("(?m)^msg: .*$", "") + String.join("\n", sim.dialogs.subList(dialogs, sim.dialogs.size()));
	}
	private static double num(String expression) { return Double.parseDouble(fn(expression)); }
	private static double[] xy(String text) { String[] p = text.split(","); return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])}; }
	private static double[] loc(String part) { return xy(fn("the loc of " + part)); }
	private static OCard newCard(String script) {
		msg("doMenu \"New Card\"");
		OCard card = stack.curCard;
		card.setScript(script);
		return card;
	}
	private static void reopen(OCard card) { msg("go next card"); msg("go card id " + card.id); check(stack.curCard == card, "on the card"); }

	public static void main(String[] args) throws Exception {
		WasmVm.install();
		Path root = Files.createTempDirectory("hz-physics2d"), folder = root.resolve("Physics2D.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		stack = HZ.stack();
		joints();
		triggersGroupsWalls();
		pushesAndQueries();
		character();
		errorsAndSaving();
		System.out.println("Physics2DTest: OK");
		System.exit(0);
	}

	private static void joints() throws Exception {
		OCard card = newCard(String.join("\n",
			"on openCard",
			"  set the physics of shape \"Bob\" to dynamic",
			"  set the jointPoint of shape \"Bob\" to 100,40",
			"  set the joint of shape \"Bob\" to hinge",
			"  set the physics of shape \"Door\" to dynamic",
			"  set the jointPoint of shape \"Door\" to 300,40",
			"  set the jointLimits of shape \"Door\" to -30,30",
			"  set the jointMotor of shape \"Door\" to 90,20000",
			"  set the joint of shape \"Door\" to hinge",
			"  set the physics of shape \"Base\" to dynamic",
			"  set the physics of shape \"Top\" to dynamic",
			"  set the jointTo of shape \"Top\" to shape \"Base\"",
			"  set the joint of shape \"Top\" to fixed",
			"  set the physics of shape \"Lift\" to dynamic",
			"  set the jointAxis of shape \"Lift\" to 0,1",
			"  set the jointLimits of shape \"Lift\" to 0,60",
			"  set the joint of shape \"Lift\" to slider",
			"  set the physics of shape \"Weight\" to dynamic",
			"  set the jointPoint of shape \"Weight\" to 230,150",
			"  set the joint of shape \"Weight\" to distance",
			"end openCard"));
		OShape bob = shape(card, "Bob", "ellipse", 180, 20, 40, 40); // the hinge 100 px left of its centre: it swings down
		shape(card, "Door", "rectangle", 300, 30, 80, 20); // turned clockwise by its motor, stopped at 30°
		shape(card, "Base", "rectangle", 440, 100, 40, 20);
		shape(card, "Top", "rectangle", 440, 80, 40, 20);
		shape(card, "Lift", "rectangle", 20, 100, 30, 10); // falls on its slider, held by the limit 60 px below
		shape(card, "Weight", "ellipse", 220, 200, 20, 20); // a rod of 60 px to the card's point above it: it hangs
		reopen(card);
		check(fn("the joint of shape \"Bob\"").equals("hinge") && fn("the jointPoint of shape \"Bob\"").equals("100,40"), "the joint's properties read back");
		run(20);
		double angle = num("the jointValue of shape \"Bob\"");
		check(angle > 10, "the pendulum swings down, clockwise: " + angle);
		run(60);
		double[] b = loc("shape \"Bob\"");
		check(Math.abs(Math.hypot(b[0] - 100, b[1] - 40) - 100) < 2, "and keeps 100 px from its hinge: " + b[0] + "," + b[1]);
		check(stack.animations.pose(bob, card).transform != null, "it is shown where it is");
		double door = num("the jointValue of shape \"Door\"");
		check(Math.abs(door - 30) < 5, "the door's motor turns it to its limit, 30°: " + door);
		String[] both = fn("the loc of shape \"Base\" & \"|\" & the loc of shape \"Top\"").split("\\|"); // (one message: the same moment)
		double[] base = xy(both[0]), top = xy(both[1]);
		check(base[1] > 150 && Math.abs(top[0] - base[0]) < 1 && Math.abs(top[1] - base[1] + 20) < 1, "fixed: the two fall as one: " + base[0] + "," + base[1] + " " + top[0] + "," + top[1]);
		double[] lift = loc("shape \"Lift\"");
		check(Math.abs(lift[0] - 35) < 0.5 && Math.abs(lift[1] - 165) < 1.5, "the slider goes straight down to its limit (60 px): " + lift[0] + "," + lift[1]);
		check(Math.abs(num("the jointValue of shape \"Lift\"") - 60) < 1.5, "its jointValue is how far: " + fn("the jointValue of shape \"Lift\""));
		double[] weight = loc("shape \"Weight\"");
		check(Math.abs(weight[0] - 230) < 1 && Math.abs(weight[1] - 210) < 1, "a rod of 60 px to the card's point above it: it hangs there: " + weight[0] + "," + weight[1]);
		msg("set the joint of shape \"Weight\" to none");
		run(20);
		check(loc("shape \"Weight\"")[1] > 230, "joint none: it falls");
	}

	private static void triggersGroupsWalls() throws Exception {
		OCard card = newCard(String.join("\n",
			"on openCard",
			"  global gSeen",
			"  put empty into gSeen",
			"  set the walls2D of this card to true",
			"  set the physics of shape \"Zone\" to static",
			"  set the trigger of shape \"Zone\" to true",
			"  set the physics of shape \"Ball\" to dynamic",
			"  set the physics of shape \"Ghost\" to dynamic",
			"  set the collisionGroup of shape \"Ghost\" to 2",
			"  set the physics of shape \"Shelf\" to static",
			"  set the collidesWith of shape \"Shelf\" to 1",
			"end openCard",
			"on enterTrigger2D other",
			"  global gSeen",
			"  put \"in:\" & the short name of the target & \"/\" & the short name of other & return after gSeen",
			"end enterTrigger2D",
			"on exitTrigger2D other",
			"  global gSeen",
			"  put \"out:\" & the short name of the target & \"/\" & the short name of other & return after gSeen",
			"end exitTrigger2D"));
		shape(card, "Zone", "rectangle", 80, 100, 80, 40);
		shape(card, "Ball", "ellipse", 110, 20, 20, 20);
		shape(card, "Shelf", "rectangle", 200, 150, 200, 20);
		shape(card, "Ghost", "rectangle", 290, 100, 20, 20);
		reopen(card);
		check(fn("the walls2D of this card").equals("true") && fn("the gravity2D of this card").equals("0,980"), "the card's settings");
		run(120);
		String seen = fn("gSeen");
		check(seen.contains("in:Zone/Ball") && seen.contains("in:Ball/Zone") && seen.contains("out:Zone/Ball") && seen.contains("out:Ball/Zone"),
			"enterTrigger2D and exitTrigger2D to both: " + seen);
		double[] ball = loc("shape \"Ball\"");
		check(Math.abs(ball[1] - (stack.height - 10)) < 1.5, "the ball went through the trigger and rests on the card's bottom wall: " + ball[1]);
		check(loc("shape \"Ghost\"")[1] > 170, "group 2 falls through a shelf that collides with group 1 only: " + fn("the loc of shape \"Ghost\""));
		msg("set the gravity2D of this card to 0,-980");
		run(90);
		check(Math.abs(loc("shape \"Ball\"")[1] - 10) < 1.5, "gravity2D up: the ball rests on the top wall: " + fn("the loc of shape \"Ball\""));
	}

	private static void pushesAndQueries() throws Exception {
		OCard card = newCard(String.join("\n",
			"on openCard",
			"  set the gravity2D of this card to 0,0",
			"  set the physics of shape \"Puck\" to dynamic",
			"  set the physics of shape \"Wheel\" to dynamic",
			"  set the physics of shape \"Rock\" to static",
			"  set the collisionGroup of shape \"Rock\" to 3",
			"  set the physics of shape \"Pebble\" to dynamic",
			"end openCard"));
		shape(card, "Puck", "ellipse", 40, 40, 20, 20);
		shape(card, "Wheel", "rectangle", 200, 100, 40, 40);
		shape(card, "Rock", "rectangle", 300, 200, 100, 40);
		shape(card, "Pebble", "ellipse", 120, 200, 20, 20);
		reopen(card);
		double mass = num("the mass of shape \"Puck\"");
		check(Math.abs(mass - Math.PI * 0.16 / 4) < 0.002, "a 20 px puck: 0.4 m across, 1 kg a square metre: " + mass);
		msg("set the mass of shape \"Puck\" to 2");
		check(Math.abs(num("the mass of shape \"Puck\"") - 2) < 0.01, "mass set: " + fn("the mass of shape \"Puck\""));
		msg("push2D shape \"Puck\" with 200,0");
		check(Math.abs(xy(fn("the velocity of shape \"Puck\""))[0] - 100) < 0.5, "an impulse of 200 kg·px/s on 2 kg: 100 px/s: " + fn("the velocity of shape \"Puck\""));
		run(60);
		check(loc("shape \"Puck\"")[0] > 140 && Math.abs(xy(fn("the velocity of shape \"Puck\""))[0] - 100) < 0.5, "it slides on at 100 px/s (no gravity, no damping): " + fn("the loc of shape \"Puck\""));
		msg("set the velocity of shape \"Puck\" to 0,0");
		msg("set the force of shape \"Puck\" to 0,-200"); // (up: it slid over the rock)
		run(60);
		double[] v = xy(fn("the velocity of shape \"Puck\""));
		check(v[1] < -90 && Math.abs(v[0]) < 0.5, "a force of 200 up on 2 kg (100 px/s² a second, and the messages' time): faster up: " + v[0] + "," + v[1]);
		msg("set the force of shape \"Puck\" to empty");
		msg("set the angularVelocity of shape \"Wheel\" to 90");
		check(Math.abs(num("the angularVelocity of shape \"Wheel\"") - 90) < 0.5, "angularVelocity reads back (clockwise)");
		msg("set the angularVelocity of shape \"Wheel\" to 0");
		msg("push2D shape \"Wheel\" turning 1000");
		check(num("the angularVelocity of shape \"Wheel\"") > 0, "push2D turning: clockwise: " + fn("the angularVelocity of shape \"Wheel\""));
		// queries
		String hit = fn("rayCastBody2D(350, 100, 350, 300)");
		String[] h = hit.split(",", 6);
		check(h.length == 6 && Math.abs(Double.parseDouble(h[1]) - 200) < 0.5 && Math.abs(Double.parseDouble(h[2]) - 100) < 0.5 && h[4].equals("-1") && h[5].contains("shape id"),
			"the ray hits the rock's top at 200, 100 px on, facing up: " + hit);
		check(fn("rayCastBody2D(0, 300, 10, 300)").isEmpty(), "a ray that hits nothing: empty");
		String near = fn("bodiesNear2D(130, 210, 15)");
		check(near.contains(TTalk.getObject("shape \"Pebble\"", null, card).getLongId()) && !near.contains("\n"), "bodiesNear2D: the pebble: " + near);
		check(fn("the number of lines of bodiesIn2D(0, 150, 480, 300)").equals("2"), "bodiesIn2D: the rock and the pebble");
		check(fn("the number of lines of bodiesIn2D(0, 150, 480, 300, 3)").equals("1"), "group 3 only: the rock");
		// blast2D pushes the pebble away from the blast
		msg("blast2D 110, 210, 100, 600");
		run(2);
		check(loc("shape \"Pebble\"")[0] > 250, "blast2D: the pebble flies off to the right (to the rock): " + fn("the loc of shape \"Pebble\""));
		msg("grab2D shape \"Pebble\"");
		msg("release2D");
		check(fn("the awake of shape \"Pebble\"").equals("true"), "awake");
	}

	private static void character() throws Exception {
		OCard card = newCard(String.join("\n",
			"on openCard",
			"  set the physics of shape \"Ground\" to static",
			"  set the physics of shape \"Hero\" to character",
			"end openCard"));
		shape(card, "Ground", "rectangle", 0, 280, stack.width, 40);
		OShape hero = shape(card, "Hero", "rectangle", 50, 200, 20, 40);
		hero.rotation = 0;
		reopen(card);
		run(60);
		check(fn("the grounded of shape \"Hero\"").equals("true") && fn("the physics of shape \"Hero\"").equals("character"), "it stands on the ground");
		double x0 = loc("shape \"Hero\"")[0];
		msg("set the walk of shape \"Hero\" to 120");
		run(60);
		double x1 = loc("shape \"Hero\"")[0];
		check(x1 - x0 > 100 && Math.abs(xy(fn("the velocity of shape \"Hero\""))[0] - 120) < 0.5, "walk 120: it walks at 120 px/s: " + (x1 - x0) + " " + fn("the velocity of shape \"Hero\""));
		check(stack.animations.pose(hero, card).transform == null || Math.abs(num("the angularVelocity of shape \"Hero\"")) < 0.01, "it does not turn");
		msg("set the walk of shape \"Hero\" to 0");
		msg("set the velocity of shape \"Hero\" to 0,-400");
		run(6);
		check(fn("the grounded of shape \"Hero\"").equals("false"), "a jump: in the air");
		run(90);
		check(fn("the grounded of shape \"Hero\"").equals("true") && Math.abs(xy(fn("the velocity of shape \"Hero\""))[0]) < 0.01, "and down again, standing");
	}

	private static void errorsAndSaving() throws Exception {
		OCard card = newCard("");
		OShape box = shape(card, "Box", "rectangle", 10, 10, 20, 20);
		reopen(card);
		check(error("set the bounce of shape \"Box\" to 0.5").contains("physics first"), "a property before physics: an error that says what to do");
		check(error("set the physics of shape \"Box\" to wobbly").contains("dynamic"), "a wrong physics value");
		msg("set the physics of shape \"Box\" to dynamic");
		check(error("set the joint of shape \"Box\" to spring").contains("hinge"), "a wrong joint");
		check(error("set the collisionGroup of shape \"Box\" to 40").contains("1 to 32"), "a group out of range");
		check(error("set the grounded of shape \"Box\" to true").contains("read only"), "grounded is read only");
		check(error("set the jointTo of shape \"Box\" to shape \"Box\"").contains("itself"), "a joint to itself");
		shape(card, "Plain", "rectangle", 200, 10, 20, 20);
		check(fn("the physics of shape \"Plain\"").equals("none") && fn("the velocity of shape \"Plain\"").equals("0,0"), "a part without physics reads none");
		msg("set the physics of shape \"Box\" to dynamic");
		check(box.userProp("physics") == null && box.userProp("velocity") == null, "physics is not a custom property of the part");
	}
}
