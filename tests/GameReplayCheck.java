import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * The G3 replay check (GODOT-INTEROP-SPEC-ja.md §15 G3), HyperZebra's side: a game stack played in the player's loop
 * (PlayerSim) tick by tick with a fixed input and randomSeed, as tests/data/godot/game.gd plays the exported project in
 * Godot. Each tick prints "T <tick> <sprites> <sum x> <sum y> <particles>", the end "END <ticks> <score> <lives>" (the card
 * fields score: and lives: name, Score and Lives when not named; input: shooter or runner, keys): the two outputs
 * are the same line for line when Godot runs the game as HyperZebra does (tools/godot/replay.sh and GodotInteropTest compare
 * them). dump:a,b also prints each sprite of those ticks ("S <tick> <id> <name> <x> <y> <group>"), as game.gd does.
 *   java -Djava.awt.headless=true -Dhz.sandbox=allow -cp build/classes:build/test-classes GameReplayCheck \
 *     <stack> seed:42 ticks:1800 card:"Sprite Shooter" away:Speed
 */
public class GameReplayCheck {
	/**
	 * The keys of a tick (game.gd's keys): from tick 30 on. "shooter": Space held, left and right in turns of 50 ticks;
	 * "runner": right held 200 ticks of every 240, then left 30, then none; Space down 12 ticks of every 45 (a platformer's jumps)
	 */
	static boolean[] keys(long t, String input) {
		boolean[] k = new boolean[3]; // left, right, space
		if (t < 30) return k;
		if (input.equals("runner")) {
			long p = (t - 30) % 240;
			if (p >= 200 && p < 230) k[0] = true;
			else if (p < 200) k[1] = true;
			k[2] = (t - 30) % 45 < 12;
			return k;
		}
		boolean left = ((t - 30) / 50) % 2 == 0;
		k[left ? 0 : 1] = true;
		k[2] = true;
		return k;
	}
	static final int[] CODES = {37, 39, 32};
	static final int[] CHARS = {0, 0, ' '};

	static String fn(PlayerSim sim, String e) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + e);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		return "";
	}

	public static void main(String[] a) throws Exception {
		java.util.HashMap<String, String> args = new java.util.HashMap<>();
		for (int i = 1; i < a.length; i++) { int c = a[i].indexOf(':'); if (c > 0) args.put(a[i].substring(0, c), a[i].substring(c + 1)); }
		int ticks = Integer.parseInt(args.getOrDefault("ticks", "1800"));
		Path dir = Files.createTempDirectory("game-replay");
		if (System.getProperty("hz.saves.dir") == null) System.setProperty("hz.saves.dir", dir.resolve("Saves").toString());
		Path folder = dir.resolve("S.hzb");
		java.io.File src = new java.io.File(a[0]);
		if (src.isDirectory()) NavigationTest.copyDir(src.toPath(), folder);
		else NavigationTest.copyDir(HzMigrate.unzipped(src).toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go card \"" + args.getOrDefault("away", "Speed") + "\"");
		CorePlayerTest.msg(sim, "set the randomSeed to " + args.getOrDefault("seed", "42"));
		CorePlayerTest.msg(sim, "go card \"" + args.getOrDefault("card", "Sprite Shooter") + "\"");
		boolean[] held = new boolean[3];
		int twice = 0;
		long started = System.nanoTime();
		int ran = 0;
		for (int guard = 0; guard < ticks * 50 && GameLoop.frameCount() < ticks; guard++) {
			long f = GameLoop.frameCount();
			boolean[] want = keys(f + 1, args.getOrDefault("input", "shooter"));
			for (int k = 0; k < 3; k++) {
				if (want[k] == held[k]) continue;
				sim.events.add(new int[]{want[k] ? PlayerHost.KEY_DOWN : PlayerHost.KEY_UP, 0, 0, 0, CODES[k], CHARS[k], 0});
				held[k] = want[k];
			}
			sim.turns(1);
			long g = GameLoop.frameCount();
			if (g == f) { if (GameLoop.paused()) break; continue; }
			if (g > f + 1) twice++;
			ran++;
			OCard cd = HZ.stack().curCard;
			double sx = 0, sy = 0;
			int n = 0;
			for (OSprite s : SpriteLayer.shown(cd)) { n++; sx += s.x; sy += s.y; }
			System.out.println(String.format(Locale.ROOT, "T %d %d %.3f %.3f %d", g, n, sx, sy, Emitters.particles(cd)));
			// (dump:a,b: each sprite of those ticks, "S <tick> <id> <name> <x> <y>", to find where the two part)
			if (("," + args.getOrDefault("dump", "") + ",").contains("," + g + ","))
				for (OSprite s : SpriteLayer.shown(cd)) System.out.println(String.format(Locale.ROOT, "S %d %d %s %.3f %.3f %s", g, s.id, s.name.isEmpty() ? "-" : s.name, s.x, s.y, s.property("group")));
		}
		double secs = (System.nanoTime() - started) / 1e9;
		GameLoop.setPaused(true);
		long end = GameLoop.frameCount();
		String score = fn(sim, "card field \"" + args.getOrDefault("score", "Score") + "\""), lives = fn(sim, "card field \"" + args.getOrDefault("lives", "Lives") + "\"");
		System.out.println("END " + end + " " + score + " " + lives);
		if (twice > 0) System.err.println("(" + twice + " turn(s) ran more than one tick: their input was the same)");
		System.err.println(String.format(Locale.ROOT, "HZ %d ticks in %.2f s", ran, secs));
		System.exit(0);
	}
}
