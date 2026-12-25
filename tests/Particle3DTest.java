import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 3D particles (PARTICLE-3D-SPEC-ja.md, stages 1 to 3) in the player's loop (PlayerSim): create emitter3D from each preset (each
 * makes particles), its properties read, set and refused (2D-style values get a clear error), the properties as lines, emit
 * a number at once (fewer at maxParticles), the steps sending them out at the emitRate and taking them away at the end of
 * their lifetime, duration, emitterDone3D and deleteWhenDone (a spawned explosion goes when its last particle does, a kept
 * one stops), start and stop [now], following its parent (world: the particles stay where they came out; local: they move
 * with it), the same particles from the same seed, started again when the card is shown again, drawn in the card's 3D
 * space, duplicate, spawn at and on, delete spawned; saved (the kept emitter, needs particles3D, not the spawned one, not
 * the particles), the text form round trip, and read back; stage 2's facing flat / up, lit, wind, turbulence, a texture with
 * its frames (a flipbook); MCP make_emitter3d and Running Objects; stage 2.5's "tone down flashy effects", the export's
 * clock, the capture's centre (360°/VR180) and the headset's GLSL; stage 3's collisions (the ground's level, static bodies,
 collideBounce, collideLife), the subEmitter and the splash preset.
 */
public class Particle3DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror")) throw new AssertionError(expression + " → " + sim.posts.get(i));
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
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + Math.round(seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static ONode3D node(OCard cd, String name) {
		Scene3DPart w = Scene3DWorld.of(cd, false);
		return w == null ? null : w.find(ONode3D.EMITTER, name, false);
	}
	private static int count(PlayerSim sim, String name) { return Integer.parseInt(fn(sim, "the particleCount of emitter3D \"" + name + "\"")); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-particles3d");
		Path folder = dir.resolve("Particles3D.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;

		// ---- every preset makes particles (the same names as 2D)
		check(Emitter3D.PRESETS.keySet().containsAll(OEmitter.PRESETS.keySet()), "the 2D presets' names: " + Emitter3D.PRESETS.keySet());
		check(Emitter3D.PRESETS.keySet().containsAll(java.util.List.of("fountain", "waterfall", "campfire", "fireflies", "jet", "portal", "leaves")), "3D's own presets");
		int nodesBefore = Scene3DWorld.of(cd, true).nodes.size();
		for (String preset : Emitter3D.PRESETS.keySet()) {
			msg(sim, "create emitter3D \"P\" from preset \"" + preset + "\"");
			ONode3D e = node(cd, "P");
			check(e != null && e.kind == ONode3D.EMITTER && fn(sim, "the preset of emitter3D \"P\"").equals(preset), "the preset " + preset);
			int most = 0;
			for (int k = 0; k < 20; k++) {
				run(sim, 1 / 60.0);
				int n = e.emitter.count;
				for (ONode3D c : e.children()) n += c.emitter.count; // (a group's: its emitters inside)
				most = Math.max(most, n);
			}
			check(most > 0, preset + " makes particles");
			check(most <= 600, preset + ": a burst stays small (a prewarmed waterfall: about 450): " + most);
			msg(sim, "delete emitter3D \"P\"");
			check(node(cd, "P") == null && Scene3DWorld.of(cd, true).nodes.size() == nodesBefore, "deleted " + preset + ", with what is inside it");
		}
		// a group (§3.5): its emitters inside it; stop and start reach them; another preset takes them away
		msg(sim, "create emitter3D \"Camp\" from preset \"campfire\"");
		ONode3D camp = node(cd, "Camp");
		check(camp.children().size() == 3 && camp.emitter.emitRate == 0, "campfire: flames, smoke and embers inside it");
		check(node(cd, "Smoke").emitter.lit && node(cd, "Flames").emitter.blend.equals("add"), "each its own settings");
		msg(sim, "stop emitter3D \"Camp\"");
		check(!node(cd, "Flames").emitter.emitting && !node(cd, "Embers").emitter.emitting, "stop reaches the ones inside");
		msg(sim, "start emitter3D \"Camp\"");
		check(node(cd, "Smoke").emitter.emitting, "start too");
		msg(sim, "set the preset of emitter3D \"Camp\" to \"fire\"");
		check(camp.children().isEmpty() && node(cd, "Flames") == null, "another preset: the group's emitters go");
		msg(sim, "delete emitter3D \"Camp\"");
		msg(sim, "spawn emitter3D \"Fire2\" from preset \"campfire\" at 0,0,0");
		ONode3D fire2 = node(cd, "Fire2");
		check(fire2.spawned && fire2.children().size() == 3 && fire2.children().get(0).spawned, "spawned with its group");
		msg(sim, "delete emitter3D \"Fire2\"");
		check(Scene3DWorld.of(cd, true).nodes.size() == nodesBefore, "the spawned group deleted whole");

		// ---- properties
		msg(sim, "create emitter3D \"Sparks\"");
		ONode3D sp = node(cd, "Sparks");
		check(fn(sim, "it").equals(sp.getIdName()) && fn(sim, "the nodeType of emitter3D \"Sparks\"").equals("emitter"), "it is the new one: " + fn(sim, "it"));
		check(fn(sim, "the pickable of emitter3D \"Sparks\"").equals("false"), "never hit by clicks");
		msg(sim, "set the emitRate of emitter3D \"Sparks\" to 0");
		msg(sim, "set the lifetime of emitter3D \"Sparks\" to 0.5");
		msg(sim, "set the speed of emitter3D \"Sparks\" to 1,2");
		msg(sim, "set the color of emitter3D \"Sparks\" to \"255,0,0 to 0,0,255\"");
		msg(sim, "set the emitShape of emitter3D \"Sparks\" to \"box 1,0.5,2\"");
		msg(sim, "set the direction of emitter3D \"Sparks\" to 0,0,2");
		msg(sim, "set the gravity of emitter3D \"Sparks\" to scene");
		check(fn(sim, "the color of emitter3D \"Sparks\"").equals("255,0,0,0,0,255"), "color start and end");
		check(fn(sim, "the speed of emitter3D \"Sparks\"").equals("1,2") && fn(sim, "the lifetime of emitter3D \"Sparks\"").equals("0.5"), "ranges");
		check(fn(sim, "the emitShape of emitter3D \"Sparks\"").equals("box 1,0.5,2"), "emitShape: " + fn(sim, "the emitShape of emitter3D \"Sparks\""));
		check(fn(sim, "the direction of emitter3D \"Sparks\"").equals("0,0,1"), "direction made a unit: " + fn(sim, "the direction of emitter3D \"Sparks\""));
		check(fn(sim, "the gravity of emitter3D \"Sparks\"").equals("scene"), "gravity scene");
		check(error(sim, "set the direction of emitter3D \"Sparks\" to 90").contains("x,y,z"), "a 2D direction refused clearly");
		check(error(sim, "set the gravity of emitter3D \"Sparks\" to 0,100").contains("x,y,z"), "a 2D gravity refused clearly");
		check(error(sim, "set the emitShape of emitter3D \"Sparks\" to \"rect 20,10\"").contains("emitShape"), "a 2D emitShape refused");
		check(error(sim, "set the blend of emitter3D \"Sparks\" to \"multiply\"").contains("blend"), "blend refused");
		check(error(sim, "set the lifetime of emitter3D \"Sparks\" to 0").contains("lifetime"), "lifetime above 0");
		check(error(sim, "set the preset of emitter3D \"Sparks\" to \"lava\"").contains("lava"), "no such preset");
		check(error(sim, "set the particleCount of emitter3D \"Sparks\" to 3").contains("particleCount"), "particleCount is read only");
		msg(sim, "set the space of emitter3D \"Sparks\" to stage");
		check(fn(sim, "the space of emitter3D \"Sparks\"").equals("world"), "stage reads as world");
		check(fn(sim, "the properties of emitter3D \"Sparks\"").contains("emitRate: 0"), "the properties as lines");
		msg(sim, "set the properties of emitter3D \"Sparks\" to \"spread: 180\" & return & \"maxParticles: 50\"");
		check(sp.emitter.spread == 180 && sp.emitter.maxParticles == 50, "the properties set at once");

		// ---- stage 2's settings: facing flat and up, lit, wind, turbulence, a texture and its frames
		msg(sim, "set the facing of emitter3D \"Sparks\" to flat");
		check(fn(sim, "the facing of emitter3D \"Sparks\"").equals("flat"), "facing flat");
		msg(sim, "set the facing of emitter3D \"Sparks\" to up");
		check(error(sim, "set the facing of emitter3D \"Sparks\" to sideways").contains("facing"), "facing refused");
		msg(sim, "set the facing of emitter3D \"Sparks\" to camera");
		msg(sim, "set the lit of emitter3D \"Sparks\" to true");
		check(fn(sim, "the lit of emitter3D \"Sparks\"").equals("true"), "lit");
		msg(sim, "set the lit of emitter3D \"Sparks\" to false");
		check(error(sim, "set the wind of emitter3D \"Sparks\" to 3").contains("x,y,z"), "a wind of one number refused");
		check(fn(sim, "the turbulence of emitter3D \"Sparks\"").equals("0") && fn(sim, "the wind of emitter3D \"Sparks\"").isEmpty(), "no wind, no turbulence");
		msg(sim, "create emitter3D \"Windy\"");
		msg(sim, "set the properties of emitter3D \"Windy\" to \"emitRate: 0\" & return & \"speed: 0\" & return & \"lifetime: 30\" & return & \"drag: 0.9\" & return & \"wind: 3,0,0\"");
		msg(sim, "emit 20 from emitter3D \"Windy\"");
		run(sim, 1);
		Render3DScene.Particles windy = node(cd, "Windy").emitter.toRender();
		check(windy.data[3] > 2.5 && Math.abs(windy.data[4]) < 0.01, "carried by the wind: " + windy.data[3]);
		msg(sim, "set the properties of emitter3D \"Windy\" to \"wind: none\" & return & \"drag: 0\" & return & \"turbulence: 4,1.5\" & return & \"emitShape: sphere 2\"");
		check(fn(sim, "the turbulence of emitter3D \"Windy\"").equals("4,1.5"), "turbulence: " + fn(sim, "the turbulence of emitter3D \"Windy\""));
		msg(sim, "stop emitter3D \"Windy\" now");
		msg(sim, "start emitter3D \"Windy\"");
		msg(sim, "emit 20 from emitter3D \"Windy\"");
		run(sim, 0.5);
		float[] stirred = node(cd, "Windy").emitter.toRender().data;
		boolean moved = false, differ = false;
		for (int i = 0; i < 20; i++) {
			int o = i * Particles3D.FLOATS;
			if (Math.abs(stirred[o + 3]) + Math.abs(stirred[o + 4]) + Math.abs(stirred[o + 5]) > 0.05) moved = true;
			if (i > 0 && Math.abs(stirred[o + 3] - stirred[3]) > 0.01) differ = true;
		}
		check(moved && differ, "stirred by the turbulence, each its own way");
		check(Emitter3D.noise(5, 1.25f, 2.5f, 3.75f) == Emitter3D.noise(5, 1.25f, 2.5f, 3.75f) && Emitter3D.noise(5, 1.25f, 2.5f, 3.75f) != Emitter3D.noise(6, 1.25f, 2.5f, 3.75f), "the noise from its seed");
		msg(sim, "set the particle of emitter3D \"Windy\" to \"checker 16,2,255,0,0,0,0,255\"");
		msg(sim, "set the particleFrames of emitter3D \"Windy\" to 2,1");
		check(fn(sim, "the particleFrames of emitter3D \"Windy\"").equals("2,1"), "particleFrames: " + fn(sim, "the particleFrames of emitter3D \"Windy\""));
		check(error(sim, "set the particleFrames of emitter3D \"Windy\" to 0,1").contains("particleFrames"), "particleFrames refused");
		check(error(sim, "set the particle of emitter3D \"Windy\" to \"blob\"").contains("texture"), "a particle that is neither a shape nor a picture");
		msg(sim, "set the properties of emitter3D \"Windy\" to \"turbulence: 0\" & return & \"lifetime: 1\"");
		msg(sim, "stop emitter3D \"Windy\" now");
		msg(sim, "start emitter3D \"Windy\"");
		msg(sim, "emit 1 from emitter3D \"Windy\"");
		Render3DScene.Particles book = node(cd, "Windy").emitter.toRender();
		check(book.texture != null && book.cols == 2 && book.rows == 1 && book.data[9] == 0, "a texture's first frame while young");
		run(sim, 0.6);
		check(node(cd, "Windy").emitter.toRender().data[9] == 1, "its second frame past half its life");
		msg(sim, "set the particleFrames of emitter3D \"Windy\" to 2,1,1");
		check(fn(sim, "the particleFrames of emitter3D \"Windy\"").equals("2,1,1"), "with frames a second");
		msg(sim, "delete emitter3D \"Windy\"");

		// ---- emit: at once, at most maxParticles; lifetime takes them away
		msg(sim, "set the lifetime of emitter3D \"Sparks\" to 30");
		msg(sim, "emit 30 from emitter3D \"Sparks\"");
		check(count(sim, "Sparks") == 30, "emit 30: " + count(sim, "Sparks"));
		cd.setScript("function emitSome\n  emit 40 from emitter3D \"Sparks\" at 10,20,30\n  return the result\nend emitSome");
		String came = fn(sim, "emitSome()");
		check(count(sim, "Sparks") == 50 && came.equals("20"), "fewer at maxParticles; the result says how many came: " + count(sim, "Sparks") + " / " + came);
		Render3DScene.Particles out = sp.emitter.toRender();
		check(Math.abs(out.data[40 * Particles3D.FLOATS] - 10) < 1.5 && Math.abs(out.data[40 * Particles3D.FLOATS + 2] - 30) < 1.5, "emitted at the point given: " + out.data[40 * Particles3D.FLOATS]);
		msg(sim, "set the lifetime of emitter3D \"Sparks\" to 0.5");
		msg(sim, "stop emitter3D \"Sparks\" now");
		msg(sim, "start emitter3D \"Sparks\"");
		msg(sim, "emit 10 from emitter3D \"Sparks\"");
		run(sim, 0.7);
		check(count(sim, "Sparks") == 0, "gone at the end of their lifetime: " + count(sim, "Sparks"));

		// ---- the rate: about emitRate a second
		msg(sim, "set the properties of emitter3D \"Sparks\" to \"emitRate: 60\" & return & \"lifetime: 5\" & return & \"maxParticles: 4000\"");
		long t0 = sim.nanoTime();
		int c0 = sp.emitter.count;
		run(sim, 1.0);
		int n1 = sp.emitter.count;
		double rate = (n1 - c0) / ((sim.nanoTime() - t0) / 1e9);
		check(rate >= 54 && rate <= 66, "about 60 a second: " + rate);

		// ---- stop, stop now, start
		msg(sim, "stop emitter3D \"Sparks\"");
		check(fn(sim, "the emitting of emitter3D \"Sparks\"").equals("false"), "stopped");
		run(sim, 0.3);
		int n2 = count(sim, "Sparks");
		check(n2 > 0 && n2 <= n1 + 2, "stopped: none new, those out stay: " + n2);
		msg(sim, "stop emitter3D \"Sparks\" now");
		check(count(sim, "Sparks") == 0, "stop now: those out go too");
		msg(sim, "start emitter3D \"Sparks\"");
		run(sim, 0.25);
		check(count(sim, "Sparks") > 5, "started again: " + count(sim, "Sparks"));

		// ---- the same particles from the same seed
		msg(sim, "set the seed of emitter3D \"Sparks\" to 42");
		sp.emitter.reset();
		for (int i = 0; i < 20; i++) sp.emitter.step(1 / 60.0, 50_000, new float[]{0, -9.81f, 0});
		float[] first = java.util.Arrays.copyOf(sp.emitter.parts, sp.emitter.count * Emitter3D.STRIDE);
		sp.emitter.reset();
		for (int i = 0; i < 20; i++) sp.emitter.step(1 / 60.0, 50_000, new float[]{0, -9.81f, 0});
		check(first.length > 0 && java.util.Arrays.equals(first, java.util.Arrays.copyOf(sp.emitter.parts, sp.emitter.count * Emitter3D.STRIDE)), "the same particles from the same seed");
		msg(sim, "stop emitter3D \"Sparks\" now");

		// ---- world and local space as its parent moves
		msg(sim, "create model3D \"Ship\"");
		msg(sim, "create emitter3D \"Trail\" from preset \"trail\"");
		msg(sim, "set the parent of emitter3D \"Trail\" to model3D \"Ship\"");
		msg(sim, "set the properties of emitter3D \"Trail\" to \"speed: 0\" & return & \"lifetime: 5\" & return & \"spread: 0\"");
		run(sim, 0.3);
		ONode3D trail = node(cd, "Trail");
		Render3DScene.Particles before = trail.emitter.toRender();
		float x0 = before.data[0];
		msg(sim, "set the position of model3D \"Ship\" to 5,0,0");
		run(sim, 0.05);
		Render3DScene.Particles after = trail.emitter.toRender();
		check(Math.abs(after.data[0] - x0) < 0.01, "world: a particle stays where it came out: " + x0 + " → " + after.data[0]);
		check(Math.abs(after.data[(after.count - 1) * Particles3D.FLOATS] - 5) < 0.01, "world: new ones come out where it is now");
		msg(sim, "set the space of emitter3D \"Trail\" to local");
		run(sim, 0.3);
		float lx = trail.emitter.toRender().data[0];
		msg(sim, "set the position of model3D \"Ship\" to 0,0,0");
		run(sim, 0.02);
		check(Math.abs(trail.emitter.toRender().data[0] - (lx - 5)) < 0.01, "local: they move with it");

		// ---- duration, emitterDone3D, deleteWhenDone (a kept one stops)
		msg(sim, "set the script of this card to \"on emitterDone3D\" & return & \"global gDone\" & return & \"put the short name of the target after gDone\" & return & \"end emitterDone3D\"");
		msg(sim, "put empty into gDone");
		msg(sim, "create emitter3D \"Puff\" from preset \"explosion\"");
		run(sim, 0.2);
		check(count(sim, "Puff") > 50, "the burst: " + count(sim, "Puff"));
		run(sim, 1.2);
		check(count(sim, "Puff") == 0 && fn(sim, "gDone").equals("Puff"), "emitterDone3D after the last one: " + fn(sim, "gDone"));
		check(node(cd, "Puff") != null && fn(sim, "the emitting of emitter3D \"Puff\"").equals("false"), "a kept one with deleteWhenDone stops, stays");

		// ---- spawn at, on; gone when done; delete spawned
		msg(sim, "put empty into gDone");
		msg(sim, "spawn emitter3D \"Boom\" from preset \"explosion\" at 1,2,3");
		ONode3D boom = node(cd, "Boom");
		check(boom != null && boom.spawned && fn(sim, "it").equals(boom.getIdName()) && fn(sim, "the position of emitter3D \"Boom\"").equals("1,2,3"), "spawned at");
		run(sim, 1.4);
		check(node(cd, "Boom") == null && fn(sim, "gDone").equals("Boom"), "deleteWhenDone: a spawned one goes after its last particle");
		msg(sim, "spawn emitter3D \"Smoke\" from preset \"smoke\" on model3D \"Ship\"");
		check(node(cd, "Smoke") != null && fn(sim, "the parent of emitter3D \"Smoke\"").contains("Ship"), "spawned on a node: in it");
		msg(sim, "delete spawned");
		check(node(cd, "Smoke") == null, "delete spawned takes it");
		msg(sim, "spawn emitter3D \"Smoke2\" from preset \"smoke\"");

		// ---- duplicate
		msg(sim, "set the blend of emitter3D \"Sparks\" to add");
		msg(sim, "duplicate emitter3D \"Sparks\"");
		int sparks = 0;
		for (ONode3D n : Scene3DWorld.of(cd, false).nodes) if (n.kind == ONode3D.EMITTER && n.name.equals("Sparks")) { sparks++; check(n.emitter.blend.equals("add") && n.emitter.seed == 42, "the copy has its settings"); }
		check(sparks == 2, "duplicated: " + sparks);

		// ---- drawn in the card's 3D space: big green squares where the camera looks
		msg(sim, "create emitter3D \"Green\"");
		msg(sim, "set the properties of emitter3D \"Green\" to \"emitRate: 0\" & return & \"speed: 0\" & return & \"lifetime: 30\" & return & \"size: 3\" & return & \"color: 0,255,0\" & return & \"opacity: 100\" & return & \"particle: square\"");
		msg(sim, "set the visible of model3D \"Ship\" to false");
		msg(sim, "emit 1 from emitter3D \"Green\" at 0,0.5,0");
		sim.turns(3);
		int mid = sim.image.getRGB(sim.image.getWidth() / 2, sim.image.getHeight() / 2) & 0xFFFFFF;
		check((mid >> 8 & 255) > 200 && (mid >> 16 & 255) < 80, "a green particle drawn in the middle: " + Integer.toHexString(mid));

		// ---- shown again: started afresh
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go " + card);
		run(sim, 0.05);
		check(count(sim, "Green") == 0, "the card shown again: started afresh");

		// ---- MCP make_emitter3d, Running Objects
		@SuppressWarnings("unchecked")
		java.util.Map<String, Object> made = (java.util.Map<String, Object>) HzMcp3D.makeEmitter(stack, new java.util.LinkedHashMap<>(java.util.Map.of("preset", "smoke",
			"name", "Chimney", "position", java.util.List.of(1, 2, 3), "props", java.util.Map.of("wind", "1,0,0", "size", "huge"))));
		@SuppressWarnings("unchecked")
		java.util.Map<String, Object> settings = (java.util.Map<String, Object>) made.get("emitter");
		check("emitter".equals(made.get("kind")) && "smoke".equals(settings.get("preset")) && "1,0,0".equals(settings.get("wind")), "made over MCP: " + made);
		check(String.valueOf(made.get("errors")).contains("size"), "a bad setting reported: " + made.get("errors"));
		ONode3D chimney = node(cd, "Chimney");
		check(chimney != null && chimney.position[1] == 2, "placed");
		check(RunningObjects.propertyNames(chimney).contains("particleCount"), "Running Objects follows its particle count");
		boolean failed = false;
		try { HzMcp3D.makeEmitter(stack, new java.util.LinkedHashMap<>(java.util.Map.of("preset", "lava"))); } catch (HzMcp.ToolError e) { failed = e.getMessage().contains("lava"); }
		check(failed, "no such preset over MCP");
		msg(sim, "delete emitter3D \"Chimney\"");

		// ---- stage 2.5 (§7): "tone down flashy effects", the export's clock, the capture's centre, the headset's shaders
		msg(sim, "create emitter3D \"Calm\"");
		msg(sim, "set the properties of emitter3D \"Calm\" to \"emitRate: 0\" & return & \"lifetime: 30\" & return & \"blend: add\" & return & \"opacity: 80,80\"");
		ONode3D calmNode = node(cd, "Calm");
		synchronized (calmNode.emitter) { calmNode.emitter.reset(); }
		Emitter3D.calm = true;
		try {
			msg(sim, "emit 10 from emitter3D \"Calm\"");
			check(calmNode.emitter.count == 5, "toned down: half as many come out: " + calmNode.emitter.count);
			Render3DScene.Particles dim = calmNode.emitter.toRender();
			check(Math.abs((Float.floatToRawIntBits(dim.data[8]) >>> 24) - 102) <= 1, "toned down: an added one half as bright (80% → 40%): " + (Float.floatToRawIntBits(dim.data[8]) >>> 24));
		} finally { Emitter3D.calm = false; }
		msg(sim, "emit 10 from emitter3D \"Calm\"");
		check(calmNode.emitter.count == 15, "as the stack shows them again: " + calmNode.emitter.count);
		Render3DScene.Particles bright = calmNode.emitter.toRender();
		check(Math.abs((Float.floatToRawIntBits(bright.data[8 + 10 * Particles3D.FLOATS]) >>> 24) - 204) <= 1, "full brightness again");
		msg(sim, "delete emitter3D \"Calm\"");
		// a fixed-time export (§7.5): from nothing where first seen, 1/60 s steps up to the time, the same each time; back: again
		msg(sim, "create emitter3D \"Clock\"");
		msg(sim, "set the properties of emitter3D \"Clock\" to \"emitRate: 60\" & return & \"lifetime: 30\" & return & \"speed: 1,3\"");
		ONode3D clock = node(cd, "Clock");
		java.util.Map<Emitter3D, double[]> exp = new java.util.IdentityHashMap<>();
		Emitters3D.exportAt(cd, 2.0, exp);
		Emitters3D.exportAt(cd, 2.5, exp);
		int steps = (int) exp.get(clock.emitter)[1], at25 = clock.emitter.count;
		float x25 = clock.emitter.toRender().data[0];
		check(steps == 30 && at25 == 30, "half a second on the export's clock from where it was first seen: 30 steps, 30 out: " + steps + ", " + at25);
		java.util.Map<Emitter3D, double[]> exp2 = new java.util.IdentityHashMap<>();
		Emitters3D.exportAt(cd, 0.0, exp2);
		Emitters3D.exportAt(cd, 0.5, exp2);
		check(clock.emitter.count == at25 && clock.emitter.toRender().data[0] == x25, "the same particles each time");
		Emitters3D.exportAt(cd, 0.25, exp2);
		check(clock.emitter.count == 15, "an earlier time: from the start again: " + clock.emitter.count);
		Emitters3D.exportAt(cd, 0.26, exp2);
		check(clock.emitter.count == 15, "not past the time (0.26 s: still 15 steps)");
		// the capture's centre (§7.5): every face and both eyes of a VR180 picture face the same place; put back after
		Render3DScene scene = Scene3DWorld.of(cd, true).scene();
		float[] centre = scene.camera.position.clone();
		java.util.List<float[]> eyes = new java.util.ArrayList<>(), cams = new java.util.ArrayList<>();
		Renderer3D seen = new Renderer3D() {
			public String name() { return "seen"; }
			public boolean gpu() { return false; }
			public void render(Render3DScene s, int w, int h, int[] out) { eyes.add(s.particleEye == null ? null : s.particleEye.clone()); cams.add(s.camera.position.clone()); }
			public void close() {}
		};
		Panorama3D.render180(seen, scene, 64, 0.064);
		Panorama3D.render(seen, scene, 64);
		check(!eyes.isEmpty() && eyes.stream().allMatch(e -> e != null && java.util.Arrays.equals(e, centre)), "the particles face the capture's centre");
		check(cams.stream().anyMatch(c -> !java.util.Arrays.equals(c, centre)), "(while the eyes' cameras are apart)");
		check(scene.particleEye == null && java.util.Arrays.equals(scene.camera.position, centre), "put back after");
		Render3DScene.Particles ps = clock.emitter.toRender();
		float[] u = Shading3DWgsl.particleUniform(scene, ps);
		check(u.length == 12 && u[11] == 0, "no eye of its own: the camera's");
		scene.particleEye = new float[]{1, 2, 3};
		u = Shading3DWgsl.particleUniform(scene, ps);
		check(u[8] == 1 && u[9] == 2 && u[10] == 3 && u[11] == 1, "the capture's centre in the emitter's uniform (D.v[2])");
		scene.particleEye = null;
		check(Shading3DWgsl.SOURCE.contains("D.v[2].w > 0.5"), "WGSL reads it");
		String[] glsl = Shading3DGlsl.sources();
		check(glsl.length == 8 && glsl[6].contains("uniform vec4 uEye;") && glsl[6].contains("aVel * uAhead") && glsl[6].contains("gl_VertexID % 6")
			&& glsl[7].contains("dithered(") && !glsl[6].contains("%COLOUR%") && !glsl[6].contains("%FRAME%") && !glsl[7].contains("%COLOUR%"), "the headset's particle shaders (GLSL)");
		msg(sim, "delete emitter3D \"Clock\"");

		// ---- stage 3 (§5.3): what the particles meet - the ground's level, static bodies - and the subEmitter where they hit
		msg(sim, "create emitter3D \"Faller\"");
		msg(sim, "set the properties of emitter3D \"Faller\" to \"emitRate: 0\" & return & \"speed: 0\" & return & \"lifetime: 30\" & return & \"gravity: 0,-9.81,0\"");
		msg(sim, "set the position of emitter3D \"Faller\" to 0,2,0");
		check(fn(sim, "the collide of emitter3D \"Faller\"").equals("none") && fn(sim, "the collideBounce of emitter3D \"Faller\"").equals("0.3"), "meets nothing at first");
		msg(sim, "set the collide of emitter3D \"Faller\" to ground");
		check(fn(sim, "the collide of emitter3D \"Faller\"").equals("ground 0"), "ground: at 0");
		msg(sim, "set the collide of emitter3D \"Faller\" to \"ground 0.5\"");
		check(fn(sim, "the collide of emitter3D \"Faller\"").equals("ground 0.5"), "ground at a level");
		check(error(sim, "set the collide of emitter3D \"Faller\" to walls").contains("collide"), "collide refused");
		check(error(sim, "set the subEmitCount of emitter3D \"Faller\" to 0").contains("subEmitCount"), "subEmitCount refused");
		msg(sim, "set the collideBounce of emitter3D \"Faller\" to 5");
		check(fn(sim, "the collideBounce of emitter3D \"Faller\"").equals("1"), "collideBounce at most 1");
		msg(sim, "set the collideBounce of emitter3D \"Faller\" to 0.5");
		ONode3D faller = node(cd, "Faller");
		msg(sim, "emit 10 from emitter3D \"Faller\"");
		run(sim, 2);
		float lowest = Float.MAX_VALUE;
		synchronized (faller.emitter) { for (int i = 0; i < faller.emitter.count; i++) lowest = Math.min(lowest, faller.emitter.parts[i * Emitter3D.STRIDE + 1]); }
		check(faller.emitter.count == 10 && lowest >= 0.49f && lowest < 0.6f, "they bounce and come to rest on the ground's level: " + faller.emitter.count + ", " + lowest);
		// collideLife 0: they go where they hit; the subEmitter sends 2 to 4 out at each
		msg(sim, "create emitter3D \"Drip\"");
		msg(sim, "set the properties of emitter3D \"Drip\" to \"emitRate: 0\" & return & \"speed: 0\" & return & \"lifetime: 5\"");
		msg(sim, "set the properties of emitter3D \"Faller\" to \"collideLife: 0\" & return & \"subEmitter: Drip\" & return & \"subEmitCount: 2,4\"");
		check(fn(sim, "the subEmitter of emitter3D \"Faller\"").equals("Drip") && fn(sim, "the subEmitCount of emitter3D \"Faller\"").equals("2,4"), "subEmitter read back");
		msg(sim, "stop emitter3D \"Faller\" now");
		msg(sim, "emit 5 from emitter3D \"Faller\"");
		run(sim, 1.5);
		ONode3D drip = node(cd, "Drip");
		check(faller.emitter.count == 0, "collideLife 0: gone where they hit: " + faller.emitter.count);
		check(drip.emitter.count >= 10 && drip.emitter.count <= 20, "the subEmitter's particles where they hit (2 to 4 each): " + drip.emitter.count);
		float dripLow = Float.MAX_VALUE, dripHigh = -Float.MAX_VALUE;
		synchronized (drip.emitter) { for (int i = 0; i < drip.emitter.count; i++) { float y = drip.emitter.parts[i * Emitter3D.STRIDE + 1]; dripLow = Math.min(dripLow, y); dripHigh = Math.max(dripHigh, y); } }
		check(dripLow > 0.45f && dripHigh < 0.55f, "they came out at the ground's level: " + dripLow + ".." + dripHigh);
		msg(sim, "delete emitter3D \"Drip\"");
		// physics: a static shelf at 1 m catches them (a ground at 0.5 would be lower)
		msg(sim, "create model3D \"Shelf\"");
		msg(sim, "set the primitive of model3D \"Shelf\" to \"box 4,0.1,4\"");
		msg(sim, "set the position of model3D \"Shelf\" to 0,1,0");
		msg(sim, "set the physics of model3D \"Shelf\" to static");
		msg(sim, "set the properties of emitter3D \"Faller\" to \"collide: physics\" & return & \"collideLife: 1\" & return & \"subEmitter: \"");
		msg(sim, "emit 10 from emitter3D \"Faller\"");
		run(sim, 2);
		lowest = Float.MAX_VALUE;
		synchronized (faller.emitter) { for (int i = 0; i < faller.emitter.count; i++) lowest = Math.min(lowest, faller.emitter.parts[i * Emitter3D.STRIDE + 1]); }
		check(faller.emitter.count == 10 && lowest > 1.0f && lowest < 1.15f, "a static body catches them: " + faller.emitter.count + ", " + lowest);
		msg(sim, "delete model3D \"Shelf\"");
		msg(sim, "delete emitter3D \"Faller\"");
		// the splash preset: drops that splash on the ground
		msg(sim, "create emitter3D \"Shower\" from preset \"splash\"");
		run(sim, 1.2);
		ONode3D splashes = node(cd, "Splashes");
		check(node(cd, "Drops").emitter.collide.equals("ground") && splashes != null && splashes.emitter.count > 0, "splash: the drops splash where they meet the ground");
		msg(sim, "delete emitter3D \"Shower\"");
		check(node(cd, "Splashes") == null, "the splash group deleted whole");

		// ---- saved and read back (the kept ones, needs particles3D; not the spawned one, not the particles)
		msg(sim, "set the properties of emitter3D \"Green\" to \"lit: true\" & return & \"wind: 1,0,-2\" & return & \"turbulence: 0.5,2\" & return & \"facing: flat\" & return & \"particleFrameRandom: true\"");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		StringBuilder all = new StringBuilder();
		try (var files = Files.walk(folder)) { for (Path p : (Iterable<Path>) files::iterator) if (p.toString().endsWith(".xml")) all.append(new String(Files.readAllBytes(p), StandardCharsets.UTF_8)); }
		String xml = all.toString();
		check(xml.contains("kind=\"emitter\"") && xml.contains("<emitter ") && xml.contains("blend=\"add\"") && xml.contains("seed=\"42\""), "the emitters saved");
		check(!xml.contains("Smoke2"), "not the spawned one");
		check(xml.contains("particles3D") && StackFormat.needsToWrite(stack).contains("particles3D"), "needs particles3D");
		check(!xml.contains("pickable=\"false\""), "pickable not written for an emitter");
		byte[] xmlBytes = Files.readAllBytes(folder.resolve("_stack.xml"));
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the blend of emitter3D \"Green\"").equals("normal") && fn(again, "the size of emitter3D \"Green\"").equals("3")
			&& fn(again, "the preset of emitter3D \"Trail\"").equals("trail") && fn(again, "the space of emitter3D \"Trail\"").equals("local")
			&& fn(again, "the emitting of emitter3D \"Puff\"").equals("false"), "read back");
		check(fn(again, "the lit of emitter3D \"Green\"").equals("true") && fn(again, "the wind of emitter3D \"Green\"").equals("1,0,-2")
			&& fn(again, "the turbulence of emitter3D \"Green\"").equals("0.5,2") && fn(again, "the facing of emitter3D \"Green\"").equals("flat")
			&& fn(again, "the particleFrameRandom of emitter3D \"Green\"").equals("true"), "stage 2's settings read back");
		check(fn(again, "the parent of emitter3D \"Trail\"").contains("Ship"), "its parent read back");
		System.out.println("Particle3DTest: OK");
		System.exit(0);
	}
}
