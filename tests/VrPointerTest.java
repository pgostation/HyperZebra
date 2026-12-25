import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A VR headset's pointer (VR-SPEC-ja.md §4, 3D-BASIC-SPEC-ja.md §5; the browser's xr.js sends PlayerHost.RAY): a controller's ray, a hand's
 * or Vision Pro's look-and-pinch is the pointer while it is there. Its press and release click the node it points at in the
 * card's 3D space (mouseDown / mouseUp, clickNode3D, clickPoint3D), even where a button covers the card on the screen (the
 * headset shows the space, not the screen); a ray into the sky clicks the card; mouseWithin follows the ray; when it is gone
 * the mouse is the pointer again. Also the browser's GLSL (Shading3DGlsl) has every layout number put in.
 */
public class VrPointerTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String script(String... lines) { return "\"" + String.join("\" & return & \"", lines) + "\""; }

	/** a RAY event: phase, origin, direction (as xr.js writes it) */
	private static int[] ray(int phase, float[] o, float[] d) {
		return new int[]{PlayerHost.RAY, phase, Float.floatToIntBits(o[0]), Float.floatToIntBits(o[1]), Float.floatToIntBits(o[2]),
			Float.floatToIntBits(d[0]), Float.floatToIntBits(d[1]), Float.floatToIntBits(d[2])};
	}
	private static void rayClick(PlayerSim sim, float[] o, float[] d) {
		sim.down = true;
		sim.events.add(ray(PlayerHost.RAY_PRESS, o, d));
		sim.turns(3);
		sim.down = false;
		sim.events.add(ray(PlayerHost.RAY_RELEASE, o, d));
		sim.turns(5);
	}

	public static void main(String[] args) throws Exception {
		String[] glsl = Shading3DGlsl.sources();
		for (String g : glsl) check(!g.matches("(?s).*%[A-Z0-9]+%.*") && g.startsWith("#version 300 es"), "the GLSL has its numbers: " + g.substring(0, 60));
		check(glsl[0].contains("vec4 F[" + Shading3DWgsl.FRAME_VEC4S + "]") && glsl[1].contains("F[" + Shading3DWgsl.SHADOW_PARAMS + "]"), "the frame's layout");

		Path dir = Files.createTempDirectory("hz-vr-pointer");
		Path folder = dir.resolve("VR.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		msg(sim, "create camera3D \"Eye\"");
		msg(sim, "set the position of camera3D \"Eye\" to 0,1.6,4");
		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the primitive of model3D \"Box\" to \"box 0.6,0.6,0.6\"");
		msg(sim, "set the position of model3D \"Box\" to 0,1,0");
		String box = fn(sim, "the id of model3D \"Box\"");
		msg(sim, "set the script of model3D \"Box\" to " + script("on mouseDown", "set the uDown of this card to box", "end mouseDown",
			"on mouseUp", "set the uHit of this card to box", "end mouseUp",
			"on mouseWithin", "set the uWithin of this card to the uWithin of this card + 1", "end mouseWithin"));
		msg(sim, "set the uWithin of this card to 0"); // (before any ray rests on the box: its mouseWithin adds to it)
		msg(sim, "set the script of this card to " + script("on mouseUp", "set the uHit of this card to card1", "end mouseUp"));
		// a button over the whole card: on the screen it takes the clicks
		msg(sim, "create button \"HUD\"");
		msg(sim, "set the rect of button \"HUD\" to 0,0,512,342");
		msg(sim, "set the script of button \"HUD\" to " + script("on mouseUp", "set the uHit of this card to hud1", "end mouseUp"));
		sim.click(256, 171);
		check(fn(sim, "the uHit of this card").equals("hud1"), "the mouse clicks the button on the screen: " + fn(sim, "the uHit of this card"));

		// a ray from the headset at the camera to the box: the box's, through the button
		float[] eye = {0, 1.6f, 4}, toBox = {0, -0.6f, -4};
		rayClick(sim, eye, toBox);
		check(fn(sim, "the uDown of this card").equals("box") && fn(sim, "the uHit of this card").equals("box"),
			"the ray's press and release go to the box: " + fn(sim, "the uDown of this card") + " / " + fn(sim, "the uHit of this card"));
		check(fn(sim, "clickNode3D()").contains("model3D id " + box), "clickNode3D: " + fn(sim, "clickNode3D()"));
		String[] at = fn(sim, "clickPoint3D()").split(",");
		// (box 0.6,0.6,0.6: half sizes, so its front face is at z 0.6, where the ray is at y 1.6 - 0.6 * 0.85)
		check(Math.abs(Float.parseFloat(at[2]) - 0.6f) < 0.02f && Math.abs(Float.parseFloat(at[1]) - 1.09f) < 0.02f,
			"clickPoint3D on the box's front face: " + String.join(",", at));
		// one from another place (a headset moved off the camera) still finds it
		rayClick(sim, new float[]{1.5f, 1, 2}, new float[]{-1.5f, 0, -2});
		check(fn(sim, "the uHit of this card").equals("box"), "from beside: " + fn(sim, "the uHit of this card"));
		// into the sky: the card's
		rayClick(sim, eye, new float[]{0, 1, -1});
		check(fn(sim, "the uHit of this card").equals("card1"), "a ray at nothing clicks the card: " + fn(sim, "the uHit of this card"));

		// mouseWithin follows the ray
		msg(sim, "set the uWithin of this card to 0");
		sim.events.add(ray(PlayerHost.RAY_MOVE, eye, toBox));
		sim.turns(40);
		int within = Integer.parseInt(fn(sim, "the uWithin of this card"));
		check(within > 0, "mouseWithin while the ray rests on the box: " + within);
		sim.events.add(ray(PlayerHost.RAY_MOVE, eye, new float[]{0, 1, -1}));
		sim.turns(5);
		int after = Integer.parseInt(fn(sim, "the uWithin of this card"));
		sim.turns(40);
		check(Integer.parseInt(fn(sim, "the uWithin of this card")) == after, "and stops when it points away");

		// gone: the mouse again
		sim.events.add(ray(PlayerHost.RAY_GONE, eye, toBox));
		sim.turns(3);
		check(Scene3DPart.pointerRay == null, "the ray let go");
		sim.click(256, 171);
		check(fn(sim, "the uHit of this card").equals("hud1"), "the mouse clicks the button again: " + fn(sim, "the uHit of this card"));
		System.out.println("VrPointerTest: OK");
	}
}
