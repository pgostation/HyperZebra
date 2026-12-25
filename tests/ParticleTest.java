import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Particles (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4, stage 4) in the player's loop (PlayerSim), on a stack of level hz1:
 * create emitter2D from a preset (each preset makes particles), its properties read, set and refused, emit a number at
 * once (fewer at maxParticles), the loop sending them out at the emitRate and taking them away at the end of their lifetime,
 * duration and deleteWhenDone (a spawned explosion goes when its last particle does), start and stop, attachTo a sprite,
 * the same particles from the same seed (two runs alike), still while the game is paused, drawn on the card (normal and
 * add), counted by the game monitor's numbers, delete spawned; saved (the kept emitter, needs particles, not the spawned
 * one, not the particles) and read back.
 */
public class ParticleTest {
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
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:")) return sim.posts.get(i);
		throw new AssertionError("no error for " + line);
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }
	private static int rgb(PlayerSim sim, int x, int y) { sim.turns(3); return sim.image.getRGB(x, y) & 0xFFFFFF; }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-particles");
		Path folder = dir.resolve("Particles.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String card = fn(sim, "the id of this card");
		OCard cd = stack.curCard;

		// ---- every preset makes particles
		for (String preset : OEmitter.PRESETS.keySet()) {
			msg(sim, "create emitter2D \"P\" from preset \"" + preset + "\"");
			msg(sim, "set the loc of emitter2D \"P\" to 200,150");
			OEmitter e = Emitters.find(cd, "P", false);
			check(e.preset.equals(preset) && fn(sim, "the preset of emitter2D \"P\"").equals(preset), "the preset " + preset);
			for (int i = 0; i < 6; i++) Emitters.step(cd, 1 / 60.0);
			check(e.count > 0, preset + " makes particles: " + e.count);
			msg(sim, "delete emitter2D \"P\"");
		}
		check(cd.emitters.isEmpty(), "deleted");

		// ---- properties
		msg(sim, "create emitter2D \"Sparks\"");
		check(fn(sim, "it").equals("card emitter2D id " + Emitters.find(cd, "Sparks", false).id), "it is the new one");
		OEmitter sp = Emitters.find(cd, "Sparks", false);
		msg(sim, "set the loc of emitter2D \"Sparks\" to 100,100");
		msg(sim, "set the emitRate of emitter2D \"Sparks\" to 0");
		msg(sim, "set the lifetime of emitter2D \"Sparks\" to 0.5");
		msg(sim, "set the speed of emitter2D \"Sparks\" to 100,200");
		msg(sim, "set the color of emitter2D \"Sparks\" to \"255,0,0 to 0,0,255\"");
		msg(sim, "set the emitShape of emitter2D \"Sparks\" to \"rect 20,10\"");
		check(fn(sim, "the color of emitter2D \"Sparks\"").equals("255,0,0,0,0,255"), "color start and end");
		check(fn(sim, "the speed of emitter2D \"Sparks\"").equals("100,200") && fn(sim, "the lifetime of emitter2D \"Sparks\"").equals("0.5"), "ranges");
		check(fn(sim, "the emitShape of emitter2D \"Sparks\"").equals("rect 20,10"), "emitShape");
		check(error(sim, "set the blend of emitter2D \"Sparks\" to \"multiply\"").contains("blend"), "blend refused");
		check(error(sim, "set the lifetime of emitter2D \"Sparks\" to 0").contains("lifetime"), "lifetime above 0");
		check(error(sim, "set the emitShape of emitter2D \"Sparks\" to \"oval 3\"").contains("emitShape"), "emitShape refused");
		check(error(sim, "set the preset of emitter2D \"Sparks\" to \"lava\"").contains("lava"), "no such preset");
		check(fn(sim, "the properties of emitter2D \"Sparks\"").contains("emitRate: 0"), "the properties as lines");
		msg(sim, "set the properties of emitter2D \"Sparks\" to \"spread: 360\" & return & \"maxParticles: 50\"");
		check(sp.spread == 360 && sp.maxParticles == 50, "the properties set at once");

		// ---- emit, maxParticles
		run(sim, 700_000_000L); // (the ones it sent out at its first emitRate gone)
		check(sp.count == 0, "none left");
		msg(sim, "emit 30 from emitter2D \"Sparks\"");
		check(sp.count == 30 && fn(sim, "the particleCount of emitter2D \"Sparks\"").equals("30"), "emit 30: " + sp.count);
		cd.setScript("function emitSome\n  emit 40 from emitter2D \"Sparks\" at 300,200\n  return the result\nend emitSome");
		String came = fn(sim, "emitSome()");
		check(sp.count == 50 && came.equals("20"), "at most maxParticles; the result says how many came: " + sp.count + " " + came);
		boolean far = false;
		for (int i = 30; i < 50; i++) if (Math.abs(sp.parts[i * Emitters.STRIDE] - 300) < 20) far = true;
		check(far, "emit at a point");
		// (they live 0.5 seconds)
		run(sim, 700_000_000L);
		check(sp.count == 0, "gone after their lifetime: " + sp.count);

		// ---- the rate, duration, start and stop
		msg(sim, "set the emitRate of emitter2D \"Sparks\" to 60");
		msg(sim, "set the duration of emitter2D \"Sparks\" to 0.25");
		msg(sim, "start emitter2D \"Sparks\"");
		run(sim, 400_000_000L);
		check(sp.finished, "the duration ended it");
		msg(sim, "set the duration of emitter2D \"Sparks\" to 0");
		msg(sim, "start emitter2D \"Sparks\"");
		run(sim, 300_000_000L);
		check(sp.count > 5 && sp.emitting, "started again: " + sp.count);
		msg(sim, "stop emitter2D \"Sparks\"");
		check(fn(sim, "the emitting of emitter2D \"Sparks\"").equals("false"), "stopped");
		run(sim, 700_000_000L);
		check(sp.count == 0, "stopped: the ones out live out their time");

		// ---- the same seed, the same particles (a replay, hz movie, the browser)
		msg(sim, "set the seed of emitter2D \"Sparks\" to 42");
		msg(sim, "start emitter2D \"Sparks\"");
		Emitters.visit(cd);
		for (int i = 0; i < 20; i++) Emitters.step(cd, 1 / 60.0);
		float[] first = java.util.Arrays.copyOf(sp.parts, sp.count * Emitters.STRIDE);
		Emitters.visit(cd);
		sp.emitting = true;
		for (int i = 0; i < 20; i++) Emitters.step(cd, 1 / 60.0);
		check(java.util.Arrays.equals(first, java.util.Arrays.copyOf(sp.parts, sp.count * Emitters.STRIDE)) && first.length > 0, "the same particles from the same seed");

		// ---- paused: still
		msg(sim, "pause game");
		float x0 = sp.parts[0];
		int n0 = sp.count;
		run(sim, 300_000_000L);
		check(sp.count == n0 && sp.parts[0] == x0, "still while the game is paused");
		CorePlayerTest.msg(sim, "resume game");
		msg(sim, "stop emitter2D \"Sparks\"");
		run(sim, 700_000_000L);

		// ---- drawn on the card
		int before = rgb(sim, 100, 100);
		msg(sim, "set the color of emitter2D \"Sparks\" to \"0,255,0\"");
		msg(sim, "set the speed of emitter2D \"Sparks\" to 0");
		msg(sim, "set the size of emitter2D \"Sparks\" to 20");
		msg(sim, "set the opacity of emitter2D \"Sparks\" to 100");
		msg(sim, "set the emitShape of emitter2D \"Sparks\" to \"point\"");
		msg(sim, "set the lifetime of emitter2D \"Sparks\" to 5");
		msg(sim, "emit 5 from emitter2D \"Sparks\"");
		int green = rgb(sim, 100, 100);
		check(((green >> 8) & 255) > 200 && (green >> 16 & 255) < 60, "a green particle drawn: " + Integer.toHexString(green) + " (was " + Integer.toHexString(before) + ")");
		check(GameStats.line(cd).contains("particles 5"), "the game monitor counts them: " + GameStats.line(cd));
		msg(sim, "set the blend of emitter2D \"Sparks\" to \"add\"");
		msg(sim, "set the color of emitter2D \"Sparks\" to \"0,0,120\"");
		check((rgb(sim, 100, 100) & 255) > 200, "add: overlapping ones add up");
		msg(sim, "set the visible of emitter2D \"Sparks\" to false");
		check(rgb(sim, 100, 100) == before, "hidden: not drawn");
		msg(sim, "set the visible of emitter2D \"Sparks\" to true");

		// ---- the part of an emitter's picture on the card has few sizes, also at the card's edges (Java2D keeps a GPU texture for
		// each size it sends: 2 GB in 100 seconds of Hozuki Night 2's title, whose smoke moves at the bottom edge)
		java.util.Set<String> sizes = new java.util.HashSet<>();
		msg(sim, "create emitter2D \"Edge\" from preset \"smoke\"");
		OEmitter edge = Emitters.find(cd, "Edge", false);
		int pieces = 0;
		for (int i = 0; i < 300; i++) {
			edge.x = stack.width - 150 + i / 2.0; edge.y = stack.height - 90 + i / 4.0;
			Emitters.step(cd, 1 / 60.0); edge.steps++;
			TileLayers.Piece pc = Emitters.piece(cd, edge);
			if (pc == null) continue;
			pieces++;
			check(pc.x() % Emitters.STEP == 0 && pc.y() % Emitters.STEP == 0, "the picture's place in steps: " + pc.x() + "," + pc.y());
			int w = Math.min(stack.width, pc.x() + pc.picture().width) - pc.x(), h = Math.min(stack.height, pc.y() + pc.picture().height) - pc.y();
			check(pc.x() + w == stack.width || w % Emitters.STEP == 0, "its width on the card: " + w);
			check(pc.y() + h == stack.height || h % Emitters.STEP == 0, "its height on the card: " + h);
			sizes.add(w + "x" + h);
		}
		check(pieces > 200 && sizes.size() <= 24, "few sizes on the card: " + sizes.size() + " of " + pieces + " pictures");
		msg(sim, "delete emitter2D \"Edge\"");

		// ---- values between the start and the end (spread evenly over the life), the turn they come out at, a picture coloured
		msg(sim, "create emitter2D \"Mid\"");
		OEmitter mid = Emitters.find(cd, "Mid", false);
		msg(sim, "set the properties of emitter2D \"Mid\" to \"loc: 300,200\" & return & \"emitRate: 0\" & return & \"speed: 0\" & return & \"lifetime: 2\"");
		msg(sim, "set the size of emitter2D \"Mid\" to \"2, 30,2\"");
		msg(sim, "set the opacity of emitter2D \"Mid\" to \"0,100,0\"");
		msg(sim, "set the color of emitter2D \"Mid\" to \"255,0,0 to 0,255,0 to 0,0,255\"");
		check(fn(sim, "the size of emitter2D \"Mid\"").equals("2,30,2") && fn(sim, "the opacity of emitter2D \"Mid\"").equals("0,100,0")
			&& fn(sim, "the color of emitter2D \"Mid\"").equals("255,0,0,0,255,0,0,0,255"), "three values each, read back");
		check(error(sim, "set the size of emitter2D \"Mid\" to \"1,2,3,4,5,6,7,8,9\"").contains("size"), "at most 8 values");
		check(error(sim, "set the color of emitter2D \"Mid\" to \"1,2,3,4\"").contains("color"), "colours of three numbers");
		msg(sim, "emit 1 from emitter2D \"Mid\"");
		for (int i = 0; i < 60; i++) Emitters.step(cd, 1 / 60.0);
		int halfway = rgb(sim, 300, 200);
		check(((halfway >> 8) & 255) > 200 && (halfway >> 16 & 255) < 60 && (halfway & 255) < 60, "halfway through its life: the middle colour, full opacity: " + Integer.toHexString(halfway));
		check(((rgb(sim, 311, 200) >> 16) & 255) < 240 && ((rgb(sim, 320, 200) >> 16) & 255) == (before >> 16 & 255), "and the middle size (30): drawn 11 pixels out, not 20: "
			+ Integer.toHexString(rgb(sim, 311, 200)) + " " + Integer.toHexString(rgb(sim, 320, 200)));
		check(Math.abs(ParticleCore.at(2, new double[] {30}, 2, 0.25) - 16) < 1e-9 && ParticleCore.colorAt(0xff0000, new int[] {0x00ff00}, 0x0000ff, 0.75) == 0x008080,
			"between two values: a straight line");
		msg(sim, "set the size of emitter2D \"Mid\" to 8");
		check(fn(sim, "the size of emitter2D \"Mid\"").equals("8") && mid.sizeMiddle.length == 0, "one value again: the same all its life");
		msg(sim, "set the particle of emitter2D \"Mid\" to \"square\"");
		check(fn(sim, "the angle of emitter2D \"Mid\"").equals("0,360"), "any turn at first");
		msg(sim, "set the angle of emitter2D \"Mid\" to 45");
		msg(sim, "emit 3 from emitter2D \"Mid\"");
		check(mid.parts[(mid.count - 1) * Emitters.STRIDE + 6] == 45f, "the turn it came out at: " + mid.parts[(mid.count - 1) * Emitters.STRIDE + 6]);
		// (a picture: its own colours, or times the particle's colour when tinted)
		java.awt.image.BufferedImage white = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) white.setRGB(x, y, 0xffffffff);
		javax.imageio.ImageIO.write(white, "png", folder.resolve("white.png").toFile());
		msg(sim, "set the properties of emitter2D \"Mid\" to \"particle: white.png\" & return & \"color: 255,0,0\" & return & \"opacity: 100\" & return & \"size: 16\" & return & \"angle: 0\"");
		msg(sim, "emit 1 from emitter2D \"Mid\"");
		int own = rgb(sim, 300, 200);
		msg(sim, "set the tint of emitter2D \"Mid\" to true");
		int tinted = rgb(sim, 300, 200);
		check(own == 0xffffff && tinted == 0xff0000, "a picture's own colours (" + Integer.toHexString(own) + "), tinted the particle's (" + Integer.toHexString(tinted) + ")");

		// ---- bursts again every cycle; warmed up when the card opens
		msg(sim, "create emitter2D \"Burst\"");
		OEmitter burst = Emitters.find(cd, "Burst", false);
		msg(sim, "set the properties of emitter2D \"Burst\" to \"loc: 60,250\" & return & \"emitRate: 600\" & return & \"duration: 0.05\" & return & \"cycle: 0.5\" & return & \"lifetime: 0.2\" & return & \"speed: 0\"");
		check(fn(sim, "the cycle of emitter2D \"Burst\"").equals("0.5") && fn(sim, "the warmUp of emitter2D \"Burst\"").equals("0"), "cycle and warmUp read");
		check(error(sim, "set the cycle of emitter2D \"Burst\" to -1").contains("cycle"), "a cycle not below 0");
		check(error(sim, "set the warmUp of emitter2D \"Burst\" to 61").contains("warmUp"), "a warm-up of at most 60 seconds");
		// (each step a 60th of a second, as the loop's: 30 in the first 0.05 s of each half second, living 0.2 s)
		Emitters.visit(cd);
		int[] at = {3, 24, 33, 54, 63};
		int[] want = {30, 0, 30, 0, 30};
		for (int i = 0, steps = 0; i < at.length; i++) {
			while (steps < at[i]) { Emitters.step(cd, 1 / 60.0); steps++; }
			check(burst.count == want[i], "after " + at[i] + " steps: " + want[i] + " out, not " + burst.count);
		}
		check(!burst.finished && burst.emitting, "a cycle never ends");
		msg(sim, "set the warmUp of emitter2D \"Burst\" to 0.55");
		Emitters.visit(cd);
		Emitters.step(cd, 1 / 60.0);
		check(burst.count == 30 && burst.parts[4] > 0.05f, "warmed up 0.55 s: the second burst already out and older: " + burst.count + " " + burst.parts[4]);
		msg(sim, "set the warmUp of emitter2D \"Burst\" to 0");
		msg(sim, "set the properties of emitter2D \"Burst\" to \"cycle: 0\" & return & \"duration: 0\" & return & \"emitRate: 60\" & return & \"lifetime: 2\" & return & \"warmUp: 1\"");
		Emitters.visit(cd);
		Emitters.step(cd, 1 / 60.0);
		check(burst.count >= 60 && burst.count <= 62, "a steady stream warmed up a second: a second's worth out at once: " + burst.count);
		msg(sim, "set the properties of emitter2D \"Burst\" to \"cycle: 0.5\" & return & \"warmUp: 0.25\"");

		// ---- attachTo
		msg(sim, "create sprite \"Ship\"");
		msg(sim, "set the loc of sprite \"Ship\" to 50,60");
		msg(sim, "create emitter2D \"Trail\" from preset \"trail\"");
		msg(sim, "set the attachTo of emitter2D \"Trail\" to \"Ship\"");
		msg(sim, "set the offset of emitter2D \"Trail\" to -10,0");
		msg(sim, "set the velocity of sprite \"Ship\" to 120,0");
		run(sim, 300_000_000L);
		OEmitter trail = Emitters.find(cd, "Trail", false);
		OSprite ship = SpriteLayer.find(cd, "Ship", false);
		check(Math.abs(trail.x - (ship.x - 10)) < 0.01 && Math.abs(trail.y - 60) < 0.01 && trail.count > 0, "attached: " + trail.x + " " + ship.x);
		msg(sim, "set the velocity of sprite \"Ship\" to 0,0");

		// ---- spawn: gone when done; delete spawned
		msg(sim, "spawn emitter2D \"Boom\" from preset \"explosion\" at 200,100");
		OEmitter boom = Emitters.find(cd, "Boom", false);
		check(boom != null && boom.spawned && boom.id >= SpriteLayer.SPAWN_IDS && fn(sim, "it").equals("card emitter2D id " + boom.id), "spawned");
		run(sim, 200_000_000L);
		check(boom.count > 10, "the explosion: " + boom.count);
		run(sim, 1_200_000_000L);
		check(Emitters.find(cd, "Boom", false) == null, "deleteWhenDone: gone after its last particle");
		msg(sim, "spawn emitter2D \"Smoke\" from preset \"smoke\"");
		check(Emitters.find(cd, "Smoke", false) != null, "spawned smoke");
		msg(sim, "delete spawned");
		check(Emitters.find(cd, "Smoke", false) == null, "delete spawned takes it");
		msg(sim, "spawn emitter2D \"Smoke2\" from preset \"smoke\"");

		// ---- saved and read back (the kept ones, needs particles; not the spawned one)
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<emitter id=") && xml.contains("name=\"Sparks\"") && xml.contains("blend=\"add\"") && xml.contains("attachTo=\"Ship\""), "the emitters saved: " + xml.contains("<sprites") + " " + xml.contains("Ship") + " " + cd.emitters.size() + " " + java.util.regex.Pattern.compile("<emitter[^>]*>").matcher(xml).results().map(m -> m.group()).toList());
		check(!xml.contains("Smoke2") && xml.contains("particles"), "not the spawned one; needs particles");
		check(java.util.regex.Pattern.compile("<emitter [^>]*name=\"Mid\"[^>]*angle=\"0\"[^>]*tint=\"true\"").matcher(xml).find(), "the angle and tint saved: " + xml);
		check(java.util.regex.Pattern.compile("<emitter [^>]*name=\"Burst\"[^>]*cycle=\"0.5\" warmUp=\"0.25\"").matcher(xml).find(), "the cycle and warm-up saved");
		check(StackFormat.needsToWrite(stack).contains("particles"), "needs particles");
		byte[] xmlBytes = xml.getBytes(StandardCharsets.UTF_8);
		java.util.LinkedHashMap<String, byte[]> textFiles = StackText.split(xmlBytes);
		check(StackText.canonical(StackText.assemble(textFiles::get)).equals(StackText.canonical(xmlBytes)), "the text form round trip");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the blend of emitter2D \"Sparks\"").equals("add") && fn(again, "the seed of emitter2D \"Sparks\"").equals("42")
			&& fn(again, "the attachTo of emitter2D \"Trail\"").equals("Ship") && fn(again, "the preset of emitter2D \"Trail\"").equals("trail"), "read back");
		check(fn(again, "the particleCount of emitter2D \"Sparks\"").equals("0"), "no particles kept");
		check(fn(again, "the tint of emitter2D \"Mid\"").equals("true") && fn(again, "the color of emitter2D \"Mid\"").equals("255,0,0"), "the tint read back");
		check(fn(again, "the cycle of emitter2D \"Burst\"").equals("0.5") && fn(again, "the warmUp of emitter2D \"Burst\"").equals("0.25"), "the cycle and warm-up read back");
		// ---- OXT export (§11): the emitter lines made comments, the emitters dropped
		OStack st2 = HZ.stack();
		OCard c2 = st2.cdCacheList.get(0);
		c2.setScript("on mouseUp\n  emit 30 from emitter2D \"Sparks\" at 10,10\n  start emitter2D \"Trail\"\n  put 1 into x\n  spawn emitter2D from preset \"hit\" at 5,5\nend mouseUp");
		int lines2 = SpriteExport.emittersToScripts(st2);
		check(lines2 >= 3, "the particle lines made comments: " + lines2 + " " + String.join("/", c2.scriptList));
		String s2 = String.join("\n", c2.scriptList);
		check(s2.contains("  -- (particles are not carried to OpenXTalk) emit 30") && s2.contains("\n  put 1 into x"), "comments: " + s2);
		System.out.println("ParticleTest: OK");
		System.exit(0);
	}
}
