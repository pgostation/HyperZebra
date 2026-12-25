import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 3D physics in a card's 3D space from scripts (3D-BASIC-SPEC-ja.md §14): a crate set dynamic falls onto a static floor and
 * rests on it, collide3D comes to both, it sleeps (awake), velocity and push3D move it, a script putting it somewhere moves
 * it there, gravity is the space's, a capsule collider rests at its own height, and the physics properties are saved.
 */
public class Physics3DSceneTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression);
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + Math.round(seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static double y(PlayerSim sim, String node) { return Double.parseDouble(fn(sim, "item 2 of the position of " + node)); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-physics3d");
		Path folder = dir.resolve("Physics.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		msg(sim, "create model3D \"Floor\"");
		msg(sim, "set the primitive of model3D \"Floor\" to \"box 5,0.25,5\"");
		msg(sim, "set the position of model3D \"Floor\" to 0,-0.25,0");
		msg(sim, "set the physics of model3D \"Floor\" to static");
		msg(sim, "create model3D \"Crate\"");
		msg(sim, "set the primitive of model3D \"Crate\" to \"box 0.25,0.25,0.25\"");
		msg(sim, "set the position of model3D \"Crate\" to 0,3,0");
		msg(sim, "set the script of model3D \"Crate\" to \"on collide3D who\" & return & \"global gHit\" & return & \"put who into gHit\" & return & \"end collide3D\"");
		msg(sim, "set the script of model3D \"Floor\" to \"on collide3D who\" & return & \"global gFloorHit\" & return & \"put who into gFloorHit\" & return & \"end collide3D\"");
		msg(sim, "put empty into gHit");
		msg(sim, "set the physics of model3D \"Crate\" to dynamic");
		check(fn(sim, "the physics of model3D \"Crate\"").equals("dynamic") && fn(sim, "the collider of model3D \"Crate\"").equals("auto"), "physics and collider read back");

		// it falls and rests on the floor (its centre a quarter metre up)
		run(sim, 0.3);
		check(y(sim, "model3D \"Crate\"") < 2.9, "it falls: " + y(sim, "model3D \"Crate\""));
		run(sim, 3);
		double rest = y(sim, "model3D \"Crate\"");
		check(Math.abs(rest - 0.25) < 0.03, "it rests on the floor: " + rest);
		check(fn(sim, "gHit").contains("Floor") && fn(sim, "gFloorHit").contains("Crate"), "collide3D to both: " + fn(sim, "gHit") + " / " + fn(sim, "gFloorHit"));
		check(fn(sim, "the awake of model3D \"Crate\"").equals("false"), "it sleeps");

		// velocity and push3D wake it and move it
		msg(sim, "set the velocity of model3D \"Crate\" to 0,4,0");
		check(fn(sim, "the awake of model3D \"Crate\"").equals("true"), "a velocity wakes it");
		run(sim, 0.2);
		check(y(sim, "model3D \"Crate\"") > 0.8, "thrown up: " + y(sim, "model3D \"Crate\""));
		run(sim, 3);
		msg(sim, "push3D model3D \"Crate\" with 3,0,0");
		run(sim, 0.3);
		double x = Double.parseDouble(fn(sim, "item 1 of the position of model3D \"Crate\""));
		check(x > 0.3, "push3D slides it: x " + x);

		// a script puts it somewhere: it goes on from there
		msg(sim, "set the position of model3D \"Crate\" to -1,2,0");
		run(sim, 0.05);
		check(Math.abs(Double.parseDouble(fn(sim, "item 1 of the position of model3D \"Crate\"")) + 1) < 0.05, "moved by the script");
		run(sim, 3);
		check(Math.abs(y(sim, "model3D \"Crate\"") - 0.25) < 0.03, "and falls again from there");

		// the space's gravity
		msg(sim, "set the gravity of this card to 0,2,0");
		check(fn(sim, "the gravity of this card").equals("0,2,0"), "gravity reads back");
		msg(sim, "set the awake of model3D \"Crate\" to true");
		run(sim, 1);
		check(y(sim, "model3D \"Crate\"") > 0.6, "it falls up: " + y(sim, "model3D \"Crate\""));
		msg(sim, "set the gravity of this card to 0,-9.81,0");

		// a capsule collider: a ball on its end rests at its half height
		msg(sim, "create model3D \"Pill\"");
		msg(sim, "set the primitive of model3D \"Pill\" to \"capsule 0.2,0.3\"");
		msg(sim, "set the position of model3D \"Pill\" to 2,1,0");
		msg(sim, "set the physics of model3D \"Pill\" to dynamic");
		msg(sim, "set the mass of model3D \"Pill\" to 2");
		msg(sim, "set the bounce of model3D \"Pill\" to 0.2");
		run(sim, 4);
		double pill = y(sim, "model3D \"Pill\"");
		check(pill > 0.15 && pill < 0.55, "the capsule rests on the floor: " + pill);

		// a force holds a crate up; push3D … turning spins it
		msg(sim, "create model3D \"Lift\"");
		msg(sim, "set the primitive of model3D \"Lift\" to \"box 0.2,0.2,0.2\"");
		msg(sim, "set the position of model3D \"Lift\" to -2,2,0");
		msg(sim, "set the force of model3D \"Lift\" to 0,9.81,0"); // (before it moves: from then on it neither falls nor rises)
		msg(sim, "set the physics of model3D \"Lift\" to dynamic");
		run(sim, 1);
		check(Math.abs(y(sim, "model3D \"Lift\"") - 2) < 0.02, "force holds it up: " + y(sim, "model3D \"Lift\""));
		msg(sim, "push3D model3D \"Lift\" turning 0,0.5,0");
		run(sim, 0.1);
		check(Math.abs(Double.parseDouble(fn(sim, "item 2 of the angularVelocity of model3D \"Lift\""))) > 30, "push3D … turning spins it: " + fn(sim, "the angularVelocity of model3D \"Lift\""));
		msg(sim, "set the force of model3D \"Lift\" to empty");
		check(fn(sim, "the force of model3D \"Lift\"").equals("0,0,0"), "empty: no force");

		// a collider of two parts: a slab with a ball on top lies on its slab
		msg(sim, "create model3D \"Lamp\"");
		msg(sim, "set the position of model3D \"Lamp\" to 3,1,0");
		msg(sim, "set the collider of model3D \"Lamp\" to \"box 0.4,0.05,0.4; sphere 0.15 at 0,0.3,0\"");
		msg(sim, "set the physics of model3D \"Lamp\" to dynamic");
		run(sim, 3);
		check(Math.abs(y(sim, "model3D \"Lamp\"") - 0.05) < 0.03, "a two-part body rests on its slab: " + y(sim, "model3D \"Lamp\""));

		// joints: a ball on a string (to the scene) swings and keeps its length; a hinge keeps its axis
		msg(sim, "create model3D \"Bob\"");
		msg(sim, "set the primitive of model3D \"Bob\" to \"sphere 0.1\"");
		msg(sim, "set the position of model3D \"Bob\" to -3,3,1");
		msg(sim, "set the jointPoint of model3D \"Bob\" to -3,3,0");
		msg(sim, "set the joint of model3D \"Bob\" to ball");
		msg(sim, "set the physics of model3D \"Bob\" to dynamic");
		run(sim, 0.6);
		String[] bp = fn(sim, "the position of model3D \"Bob\"").split(",");
		double reach = Math.sqrt(Math.pow(Double.parseDouble(bp[0]) + 3, 2) + Math.pow(Double.parseDouble(bp[1]) - 3, 2) + Math.pow(Double.parseDouble(bp[2]), 2));
		check(Math.abs(reach - 1) < 0.06 && Double.parseDouble(bp[1]) < 2.9, "a ball joint to the scene: a pendulum of 1 m: " + String.join(",", bp));
		msg(sim, "set the jointAxis of model3D \"Bob\" to 1,0,0");
		check(fn(sim, "the joint of model3D \"Bob\"").equals("ball") && fn(sim, "the jointAxis of model3D \"Bob\"").equals("1,0,0"), "joint properties read back");

		// a hinge's motor turns a gate; its limits stop it at 30 degrees
		msg(sim, "set the gravity of this card to 0,0,0");
		msg(sim, "create model3D \"Gate\"");
		msg(sim, "set the primitive of model3D \"Gate\" to \"box 0.5,1,0.05\"");
		msg(sim, "set the position of model3D \"Gate\" to 4.5,1.5,-3");
		msg(sim, "set the jointPoint of model3D \"Gate\" to 4,1.5,-3");
		msg(sim, "set the joint of model3D \"Gate\" to hinge");
		msg(sim, "set the jointMotor of model3D \"Gate\" to 90,100");
		msg(sim, "set the jointLimits of model3D \"Gate\" to -30,30");
		msg(sim, "set the physics of model3D \"Gate\" to dynamic");
		run(sim, 1.5);
		double turned = Math.abs(Double.parseDouble(fn(sim, "item 2 of the rotation of model3D \"Gate\"")));
		check(turned > 25 && turned < 33, "the motor turns the gate until its 30-degree limit: " + turned);
		msg(sim, "set the gravity of this card to 0,-9.81,0");

		// collision groups: a ghost that meets only its own group falls through the floor
		msg(sim, "create model3D \"Ghost\"");
		msg(sim, "set the primitive of model3D \"Ghost\" to \"box 0.1,0.1,0.1\"");
		msg(sim, "set the position of model3D \"Ghost\" to 4,1,4");
		msg(sim, "set the collisionGroup of model3D \"Ghost\" to 2");
		msg(sim, "set the collidesWith of model3D \"Ghost\" to 2");
		msg(sim, "set the physics of model3D \"Ghost\" to dynamic");
		check(fn(sim, "the collisionGroup of model3D \"Ghost\"").equals("2") && fn(sim, "the collidesWith of model3D \"Ghost\"").equals("2")
			&& fn(sim, "the collidesWith of model3D \"Floor\"").equals("all"), "groups read back");
		// a mesh collider: a marble rests on a static table's triangles
		msg(sim, "create model3D \"Table\"");
		msg(sim, "set the primitive of model3D \"Table\" to \"box 0.5,0.1,0.5\"");
		msg(sim, "set the position of model3D \"Table\" to 0,0.1,-3");
		msg(sim, "set the collider of model3D \"Table\" to mesh");
		msg(sim, "set the physics of model3D \"Table\" to static");
		msg(sim, "create model3D \"Marble\"");
		msg(sim, "set the primitive of model3D \"Marble\" to \"sphere 0.1\"");
		msg(sim, "set the position of model3D \"Marble\" to 0,1,-3");
		msg(sim, "set the physics of model3D \"Marble\" to dynamic");
		// a character walks
		msg(sim, "create model3D \"Hero\"");
		msg(sim, "set the primitive of model3D \"Hero\" to \"box 0.25,0.9,0.25\"");
		msg(sim, "set the position of model3D \"Hero\" to -4,1,3");
		msg(sim, "set the physics of model3D \"Hero\" to character");
		msg(sim, "set the stepHeight of model3D \"Hero\" to 0.25");
		// a weld that breaks
		msg(sim, "create model3D \"Weak\"");
		msg(sim, "set the primitive of model3D \"Weak\" to \"box 0.1,0.1,0.1\"");
		msg(sim, "set the position of model3D \"Weak\" to -4,3,-4");
		msg(sim, "set the jointPoint of model3D \"Weak\" to -4,3.2,-4");
		msg(sim, "set the joint of model3D \"Weak\" to fixed");
		msg(sim, "set the jointBreak of model3D \"Weak\" to 5");
		msg(sim, "set the script of model3D \"Weak\" to \"on breakJoint3D\" & return & \"global gBroke\" & return & \"put true into gBroke\" & return & \"end breakJoint3D\"");
		msg(sim, "set the physics of model3D \"Weak\" to dynamic");
		run(sim, 1);
		check(y(sim, "model3D \"Ghost\"") < -1, "the ghost falls through the floor: " + y(sim, "model3D \"Ghost\""));
		double marble = y(sim, "model3D \"Marble\"");
		check(Math.abs(marble - 0.3) < 0.03, "the marble rests on the table's mesh: " + marble);
		check(fn(sim, "the grounded of model3D \"Hero\"").equals("true"), "the character stands");
		msg(sim, "set the walk of model3D \"Hero\" to 2,0,0");
		run(sim, 1);
		double hero = Double.parseDouble(fn(sim, "item 1 of the position of model3D \"Hero\""));
		check(hero > -2.4 && hero < -1.7, "the character walks 2 m/s: " + hero);
		msg(sim, "set the walk of model3D \"Hero\" to empty");
		check(fn(sim, "the joint of model3D \"Weak\"").equals("none") && fn(sim, "gBroke").equals("true"), "the weld broke: breakJoint3D");
		// asking the physics
		String hit = fn(sim, "rayCastBody3D(0,5,-3, 0,-10,0)");
		String marbleId = fn(sim, "the long id of model3D \"Marble\"");
		check(hit.contains(marbleId) && Math.abs(Double.parseDouble(hit.split(",")[1]) - 0.4) < 0.03 && hit.startsWith("0,0.39") && hit.contains(",0,1,0,"), "a ray down meets the marble's top: " + hit);
		hit = fn(sim, "sphereCastBody3D(0.05, 0,5,-3.3, 0,-10,0)");
		check(hit.contains(fn(sim, "the long id of model3D \"Table\"")), "a small ball beside the marble falls onto the table: " + hit);
		check(fn(sim, "bodiesNear3D(0,0.3,-3,0.05)").equals(marbleId), "what is near: the marble");
		check(fn(sim, "bodiesIn3D(-0.6,0,-3.6, 0.6,0.5,-2.4)").contains(marbleId) && fn(sim, "bodiesIn3D(-0.6,0,-3.6, 0.6,0.5,-2.4)").contains("\n"), "what is in a box: the table and the marble");
		check(fn(sim, "rayCastBody3D(20,5,20, 0,-1,0)").isEmpty(), "a ray that meets nothing: empty");
		// only some collision groups (after the scene, "" for the card's)
		check(fn(sim, "rayCastBody3D(0,5,-3, 0,-10,0, \"\", 2)").isEmpty(), "a ray for group 2 passes the group-1 marble and table");
		check(fn(sim, "rayCastBody3D(0,5,-3, 0,-10,0, \"\", \"1,2\")").contains(marbleId), "groups 1 and 2: the marble");
		check(fn(sim, "sphereCastBody3D(0.05, 0,5,-3.3, 0,-10,0, \"\", \"none\")").isEmpty(), "groups none: nothing");
		check(fn(sim, "bodiesNear3D(0,0.3,-3,0.05, \"\", \"all\")").equals(marbleId), "groups all: as without");
		check(fn(sim, "bodiesIn3D(-0.6,0,-3.6, 0.6,0.5,-2.4, \"\", 2)").isEmpty(), "a box for group 2: empty");
		// a ball joint's cone and twist, its spin motor, a spring: they read back
		msg(sim, "set the jointLimits of model3D \"Bob\" to 30");
		msg(sim, "set the jointMotor of model3D \"Bob\" to 0,90,0,10");
		msg(sim, "set the jointSpring of model3D \"Bob\" to 2");
		check(fn(sim, "the jointLimits of model3D \"Bob\"").equals("30") && fn(sim, "the jointMotor of model3D \"Bob\"").equals("0,90,0,10")
			&& fn(sim, "the jointSpring of model3D \"Bob\"").equals("2,0.7"), "ball joint limits, motor and spring read back");
		run(sim, 0.5);
		msg(sim, "set the jointMotor of model3D \"Bob\" to empty");
		msg(sim, "set the jointLimits of model3D \"Bob\" to 30,-10,10");
		check(fn(sim, "the jointLimits of model3D \"Bob\"").equals("30,-10,10"), "cone and twist");

		// a cloth: a curtain of a split plane stood up, hanging from its top; a soft ball; what they do and how they are asked
		msg(sim, "create model3D \"Curtain\"");
		msg(sim, "set the primitive of model3D \"Curtain\" to \"plane 0.5,0.5,1,1,12\"");
		msg(sim, "set the rotation of model3D \"Curtain\" to 90,0,0");
		msg(sim, "set the position of model3D \"Curtain\" to 3,2.5,3");
		msg(sim, "set the pinned of model3D \"Curtain\" to \"top\"");
		msg(sim, "set the mass of model3D \"Curtain\" to 0.3");
		msg(sim, "set the physics of model3D \"Curtain\" to cloth");
		check(fn(sim, "the physics of model3D \"Curtain\"").equals("cloth") && fn(sim, "the pinned of model3D \"Curtain\"").equals("top")
			&& fn(sim, "the stiffness of model3D \"Curtain\"").equals("1") && fn(sim, "the bendStiffness of model3D \"Curtain\"").equals("0.2")
			&& fn(sim, "the thickness of model3D \"Curtain\"").equals("0.02") && fn(sim, "the wind of model3D \"Curtain\"").equals("0,0,0"), "cloth properties read back");
		msg(sim, "create model3D \"Jelly\"");
		msg(sim, "set the primitive of model3D \"Jelly\" to \"sphere 0.3,16,10\"");
		msg(sim, "set the position of model3D \"Jelly\" to -3,1,3");
		msg(sim, "set the pressure of model3D \"Jelly\" to 1.2");
		msg(sim, "set the physics of model3D \"Jelly\" to soft");
		msg(sim, "set the script of model3D \"Jelly\" to \"on collide3D who\" & return & \"global gJelly\" & return & \"put who into gJelly\" & return & \"end collide3D\"");
		msg(sim, "put empty into gJelly");
		run(sim, 2.5);
		// the curtain's bottom hangs a metre under its top: rayCast across where it hangs meets it; the node itself stays put
		check(fn(sim, "the position of model3D \"Curtain\"").equals("3,2.5,3"), "the cloth's node stays where it is put");
		String curtainId = fn(sim, "the long id of model3D \"Curtain\"");
		String through = fn(sim, "rayCastBody3D(3,2.2,5, 0,0,-4)");
		check(through.endsWith(curtainId) && Math.abs(Double.parseDouble(through.split(",")[2]) - 3) < 0.1, "a ray meets the hanging curtain: " + through);
		check(fn(sim, "rayCastBody3D(3,1.2,5, 0,0,-4)").isEmpty() || !fn(sim, "rayCastBody3D(3,1.2,5, 0,0,-4)").endsWith(curtainId), "not under its bottom");
		check(fn(sim, "rayCast3D(3,2.3,5, 0,0,-1)").endsWith(curtainId), "a click's ray meets the curtain: " + fn(sim, "rayCast3D(3,2.3,5, 0,0,-1)"));
		// the jelly fell to the floor, keeping its round (its highest point about 0.6 m up), and touched the floor
		String low = fn(sim, "bodiesNear3D(-3,0.1,3,0.15)");
		check(low.contains(fn(sim, "the long id of model3D \"Jelly\"")), "the jelly lies on the floor: " + low);
		check(fn(sim, "gJelly").contains("Floor"), "collide3D from the soft body: " + fn(sim, "gJelly"));
		check(fn(sim, "bodiesNear3D(-3,0.66,3,0.1)").contains(fn(sim, "the long id of model3D \"Jelly\"")) || fn(sim, "bodiesNear3D(-3,0.56,3,0.1)").contains(fn(sim, "the long id of model3D \"Jelly\"")), "and is about as tall as it is (pressure 1.2)");
		// the wind blows the curtain along +z
		msg(sim, "set the wind of model3D \"Curtain\" to 0,0,6");
		run(sim, 2);
		String blown = fn(sim, "rayCastBody3D(3,1.7,3.5, 0,0,-1)");
		check(blown.isEmpty() || Double.parseDouble(blown.split(",")[2]) > 3.05, "the wind blows the bottom along: " + blown);
		// what is drawn (and clicked) is the cloth where the wind put it, not the plane it was made from
		String clicked = fn(sim, "rayCast3D(3,2.3,5, 0,0,-1)");
		check(clicked.isEmpty() || Double.parseDouble(clicked.split(",")[2]) > 3.05, "a click's ray meets the drawn cloth where it is: " + clicked);
		// push3D throws the jelly up
		msg(sim, "push3D model3D \"Jelly\" with 0,8,0");
		run(sim, 0.15);
		check(!fn(sim, "bodiesNear3D(-3,0.1,3,0.12)").contains(fn(sim, "the long id of model3D \"Jelly\"")), "push3D lifts the jelly off the floor");

		// saved
		OStack st = HZ.stack();
		st.changed = true;
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + card);
		check(fn(sim, "the physics of model3D \"Pill\"").equals("dynamic") && fn(sim, "the mass of model3D \"Pill\"").equals("2")
			&& fn(sim, "the bounce of model3D \"Pill\"").equals("0.2") && fn(sim, "the physics of model3D \"Floor\"").equals("static"),
			"the physics properties are kept");
		check(fn(sim, "the joint of model3D \"Bob\"").equals("ball") && fn(sim, "the jointPoint of model3D \"Bob\"").equals("-3,3,0")
			&& fn(sim, "the collider of model3D \"Lamp\"").contains("at 0,0.3,0"), "joints and two-part colliders are kept");
		check(fn(sim, "the jointLimits of model3D \"Gate\"").equals("-30,30") && fn(sim, "the jointMotor of model3D \"Gate\"").equals("90,100"), "limits and motor are kept");
		check(fn(sim, "the collisionGroup of model3D \"Ghost\"").equals("2") && fn(sim, "the collidesWith of model3D \"Ghost\"").equals("2")
			&& fn(sim, "the collider of model3D \"Table\"").equals("mesh") && fn(sim, "the physics of model3D \"Hero\"").equals("character")
			&& fn(sim, "the stepHeight of model3D \"Hero\"").equals("0.25") && fn(sim, "the jointSpring of model3D \"Bob\"").equals("2,0.7")
			&& fn(sim, "the jointLimits of model3D \"Bob\"").equals("30,-10,10"), "groups, mesh, character, spring and ball limits are kept");
		check(fn(sim, "the physics of model3D \"Jelly\"").equals("soft") && fn(sim, "the pressure of model3D \"Jelly\"").equals("1.2")
			&& fn(sim, "the pinned of model3D \"Curtain\"").equals("top") && fn(sim, "the wind of model3D \"Curtain\"").equals("0,0,6")
			&& fn(sim, "the primitive of model3D \"Curtain\"").equals("plane 0.5,0.5,1,1,12"), "cloth and soft body properties are kept");
		System.out.println("Physics3DSceneTest ok");
	}
}
