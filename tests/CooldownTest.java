import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A button that waits after each press (3D-RPG-SAMPLE-SPEC-ja.md §4.5, N5; Cooldowns): the player's click sends mouseUp and
 * starts the wait; clicks meanwhile send nothing; the shadow is drawn over it and clears clockwise; cooldownEnd comes at the
 * end; the cooldownLeft read and set (0: ready, no cooldownEnd); the wait stands still while the game is paused; send
 * mouseUp from a script starts none; saved and read again.
 */
public class CooldownTest {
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
			if (sim.posts.get(i).toLowerCase().contains("error")) throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static boolean fails(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return true;
		return false;
	}
	private static void run(PlayerSim sim, double seconds) {
		long end = sim.nanoTime() + Math.round(seconds * 1e9);
		while (sim.nanoTime() < end) sim.turns(1);
	}
	private static int presses(PlayerSim sim) { String v = fn(sim, "gPress"); return v.isEmpty() ? 0 : Integer.parseInt(v); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-cooldown");
		Path folder = dir.resolve("Cool.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "doMenu \"New Button\"");
		String b = "card button \"Special\"";
		msg(sim, "set the name of last card button to \"Special\"");
		msg(sim, "set the style of " + b + " to rectangle");
		msg(sim, "set the rect of " + b + " to 100,100,160,160");
		CorePlayerTest.msg(sim, "set the script of " + b + " to \"on mouseUp\" & return & \"global gPress\" & return & \"add 1 to gPress\" & return & \"end mouseUp\""
			+ " & return & \"on cooldownEnd\" & return & \"global gEnd\" & return & \"add 1 to gEnd\" & return & \"end cooldownEnd\"");
		msg(sim, "choose browse tool");
		msg(sim, "put 0 into gEnd");
		check(fn(sim, "the cooldown of " + b).equals("0") && fn(sim, "the cooldownLeft of " + b).equals("0"), "none to begin with");

		// without a cooldown every click goes through
		sim.click(130, 130); sim.click(130, 130);
		check(presses(sim) == 2, "two clicks, two mouseUps: " + presses(sim));

		// with one: the first click goes, the next ones wait
		msg(sim, "put 0 into gPress");
		msg(sim, "set the cooldown of " + b + " to 2");
		check(fn(sim, "the cooldown of " + b).equals("2"), "cooldown read back");
		sim.click(130, 130);
		check(presses(sim) == 1, "the first press: " + presses(sim));
		double left = Double.parseDouble(fn(sim, "the cooldownLeft of " + b));
		check(left > 1 && left <= 2, "waiting: " + left);
		sim.click(130, 130);
		check(presses(sim) == 1, "a click while it waits sends nothing: " + presses(sim));
		// the shadow over it, clearing clockwise: more of it cleared later
		OButton btn = (OButton) stack.curCard.partsList.stream().filter(p -> p instanceof OButton && p.name.equals("Special")).findFirst().get();
		float f1 = Cooldowns.fraction(btn);
		int[] shade = Cooldowns.shade(60, 60, 0.75f, false);
		check(shade[10 * 60 + 40] == 0 && (shade[10 * 60 + 20] >>> 24) > 0 && (shade[50 * 60 + 40] >>> 24) > 0, "a quarter cleared: the top right clear, the top left and bottom shaded");
		check((Cooldowns.shade(60, 60, 1, true)[0] >>> 24) == 0 && (Cooldowns.shade(60, 60, 1, true)[30 * 60 + 30] >>> 24) > 0, "an oval's corners stay clear");
		java.awt.image.BufferedImage shot = sim.shown();
		int mid = shot.getRGB(130 * shot.getWidth() / stack.width, 140 * shot.getHeight() / stack.height);
		check((mid & 0xff) < 0xe0, "the button drawn darker while it waits: " + Integer.toHexString(mid));
		run(sim, 0.8);
		check(Cooldowns.fraction(btn) < f1, "the shadow clears as time goes");
		// paused: the wait stands still
		msg(sim, "pause game");
		double held = Double.parseDouble(fn(sim, "the cooldownLeft of " + b));
		run(sim, 3);
		double still = Double.parseDouble(fn(sim, "the cooldownLeft of " + b));
		check(Math.abs(held - still) < 0.05 && fn(sim, "gEnd").equals("0"), "paused: the wait stands still: " + held + " " + still + " end=" + fn(sim, "gEnd"));
		msg(sim, "resume game");
		run(sim, 2);
		check(fn(sim, "gEnd").equals("1") && fn(sim, "the cooldownLeft of " + b).equals("0"), "cooldownEnd at the end: " + fn(sim, "gEnd"));
		sim.click(130, 130);
		check(presses(sim) == 2, "it takes a click again: " + presses(sim));

		// the cooldownLeft set by a script: 0 ready at once (no cooldownEnd), more starts a wait
		msg(sim, "set the cooldownLeft of " + b + " to 0");
		sim.click(130, 130);
		check(presses(sim) == 3 && fn(sim, "gEnd").equals("1"), "ready again at once, no cooldownEnd: " + presses(sim));
		msg(sim, "set the cooldownLeft of " + b + " to 0");
		msg(sim, "set the cooldownLeft of " + b + " to 5");
		sim.click(130, 130);
		check(presses(sim) == 3, "a wait the script started");
		msg(sim, "set the cooldownLeft of " + b + " to 0");
		// a script's send starts none
		msg(sim, "send mouseUp to " + b);
		check(presses(sim) == 4 && fn(sim, "the cooldownLeft of " + b).equals("0"), "send mouseUp: no wait");
		check(fails(sim, "set the cooldown of " + b + " to -1"), "no negative wait");
		check(fails(sim, "set the cooldown of " + b + " to \"soon\""), "a number");

		// saved and read again
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		check(Files.readString(folder.resolve("_stack.xml")).contains("<cooldown>2</cooldown>") || anyCooldown(folder), "written as <cooldown>");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the cooldown of " + b).equals("2") && fn(sim, "the cooldownLeft of " + b).equals("0"), "the cooldown back, no wait");
		System.out.println("CooldownTest ok");
	}
	private static boolean anyCooldown(Path folder) throws Exception {
		try (var s = Files.walk(folder)) { return s.filter(p -> p.toString().endsWith(".xml")).anyMatch(p -> { try { return Files.readString(p).contains("<cooldown>2</cooldown>"); } catch (Exception e) { return false; } }); }
	}
}
