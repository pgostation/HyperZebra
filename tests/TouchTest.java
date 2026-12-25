import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Touch (INPUT-TOUCH-PWA-SPEC-ja.md §4) in the player's loop: the touches and touchLoc; touchStart, touchMove and touchEnd to
 * the part a finger started on (else the card); the touch controls a card shows ("auto": the touch actions its scripts read,
 * the directions as one stick; a list; none), told to the host with a version; the actions read the buttons and the stick of
 * that version only; touchControls of a stack and a card saved and read back; an action that is not there refused.
 */
public class TouchTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static boolean fails(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).toLowerCase().contains("error")) return true;
		return false;
	}
	private static void run(PlayerSim sim, long nanos) { long end = sim.nanoTime() + nanos; while (sim.nanoTime() < end) sim.turns(1); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-touch");
		Path folder = dir.resolve("Touch.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "create button \"Pad\"");
		CorePlayerTest.msg(sim, "set the rect of button \"Pad\" to 10,10,110,60");
		OButton pad = stack.curCard.btnList.get(stack.curCard.btnList.size() - 1);
		pad.setScript("on touchStart n\n  global gT\n  put \"S\" & n & \",\" after gT\nend touchStart\non touchMove n\n  global gT\n  put \"M\" & n & \",\" after gT\nend touchMove\non touchEnd n\n  global gT\n  put \"E\" & n & \",\" after gT\nend touchEnd");
		stack.curCard.setScript(String.join("\n", "on touchStart n", "  global gT", "  put \"cardS\" & n & \",\" after gT", "end touchStart",
			"on touchEnd n", "  global gT", "  put \"cardE\" & n & \",\" after gT", "end touchEnd",
			"on stepFrame", "  global gOk, gMove", "  put actionHeld(\"ok\") into gOk", "  put actionVector(\"move\") into gMove", "end stepFrame",
			"on arrowKey", "end arrowKey"));
		CorePlayerTest.msg(sim, "put empty into gT");

		// fingers: the touches, touchLoc, the messages
		sim.fingers = new int[]{3, 50, 30, 7, 300, 200};
		run(sim, 50_000_000L);
		check(fn(sim, "the touches").equals("3,50,30\n7,300,200"), "the touches: " + fn(sim, "the touches"));
		check(fn(sim, "touchLoc(7)").equals("300,200") && fn(sim, "touchLoc(9)").isEmpty(), "touchLoc");
		check(fn(sim, "gT").equals("S3,cardS7,"), "touchStart to the button under it and the card: " + fn(sim, "gT"));
		sim.fingers = new int[]{3, 60, 30, 7, 300, 200};
		run(sim, 50_000_000L);
		check(fn(sim, "gT").equals("S3,cardS7,M3,"), "touchMove for the one that moved: " + fn(sim, "gT"));
		sim.fingers = new int[]{7, 300, 200};
		run(sim, 50_000_000L);
		check(fn(sim, "gT").endsWith("E3,"), "touchEnd to where it started: " + fn(sim, "gT"));
		sim.fingers = new int[0];
		run(sim, 50_000_000L);
		check(fn(sim, "gT").endsWith("cardE7,") && fn(sim, "the touches").isEmpty(), "all lifted: " + fn(sim, "gT"));

		// no handler for them anywhere: touchStart/touchMove/touchEnd do nothing (they were an unknown command, an error that
		// stopped the web player at every touch: Vision Pro app, 2026-12-03)
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		int quiet = sim.posts.size(), quietDialogs = sim.dialogs.size();
		sim.fingers = new int[]{1, 200, 200};
		run(sim, 50_000_000L);
		sim.fingers = new int[]{1, 210, 200};
		run(sim, 50_000_000L);
		sim.fingers = new int[0];
		run(sim, 50_000_000L);
		check(sim.posts.subList(quiet, sim.posts.size()).stream().noneMatch(x -> x.toLowerCase().contains("error")),
			"unhandled touch messages: " + sim.posts.subList(quiet, sim.posts.size()));
		check(sim.dialogs.size() == quietDialogs, "no error dialog: " + sim.dialogs.subList(quietDialogs, sim.dialogs.size()));
		check(TTalk.idle, "the script engine idle again (it stayed busy: the player's loop stopped)");
		check(fn(sim, "1 + 1").equals("2"), "the player goes on after them");
		CorePlayerTest.msg(sim, "go prev card");

		// the touch controls: auto (the touch actions the scripts read), the stick and a button
		CorePlayerTest.msg(sim, "set the stepRate of this card to 60");
		run(sim, 200_000_000L);
		check(sim.controlsText.contains("stick\tleft,right,up,down,move x,move y") && sim.controlsText.contains("button\tok\t"),
			"auto: a stick for move, a button for ok: " + sim.controlsText.replace("\n", " | "));
		check(sim.controlsText.startsWith("feedback\t1"), "with the buttons' feedback");
		int v = sim.controlsVersion;
		sim.touchControlState = new int[]{v, 1, 0, 0};
		run(sim, 100_000_000L);
		check(fn(sim, "gOk").equals("true") && fn(sim, "the actionDevice").equals("touch"), "the ok button: " + fn(sim, "gOk") + " " + fn(sim, "the actionDevice"));
		sim.touchControlState = new int[]{v, 0, 10000, -10000};
		run(sim, 100_000_000L);
		check(fn(sim, "gMove").equals("0.7071,-0.7071"), "the stick up right: " + fn(sim, "gMove"));
		sim.touchControlState = new int[]{v + 5, 1, 0, 0};
		run(sim, 100_000_000L);
		check(fn(sim, "gOk").equals("false"), "the state of another list is not read");
		sim.touchControlState = new int[4];

		// a list, none, the stack's and the card's
		CorePlayerTest.msg(sim, "set the actions of this stack to \"fire: f, touch, \" & quote & \"Fire\" & quote");
		CorePlayerTest.msg(sim, "set the touchControls of this card to \"fire, ok, move\"");
		run(sim, 50_000_000L);
		check(sim.controlsText.equals("feedback\t1\nstick\tmove x,move y\nbutton\tfire\tFire\nbutton\tok\tOK"), "a list: " + sim.controlsText.replace("\n", " | "));
		CorePlayerTest.msg(sim, "set the touchFeedback of this stack to false");
		CorePlayerTest.msg(sim, "set the touchControls of this card to \"none\"");
		run(sim, 50_000_000L);
		check(sim.controlsText.isEmpty(), "none: no controls");
		CorePlayerTest.msg(sim, "set the touchControls of this stack to \"cancel\"");
		CorePlayerTest.msg(sim, "set the touchControls of this card to empty");
		run(sim, 50_000_000L);
		check(sim.controlsText.equals("feedback\t0\nbutton\tcancel\tCancel"), "the stack's, no feedback: " + sim.controlsText.replace("\n", " | "));
		check(fn(sim, "the touchControls of this card").isEmpty() && fn(sim, "the touchControls of this stack").equals("cancel"), "read");
		check(fails(sim, "set the touchControls of this card to \"nope\""), "an action that is not there");

		// saved and read back
		CorePlayerTest.msg(sim, "set the touchControls of this card to \"ok\"");
		check(XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		StringBuilder all = new StringBuilder(xml);
		try (var files = Files.walk(folder)) { for (Path f : files.toList()) if (f.toString().endsWith(".xml") && !f.endsWith("_stack.xml")) all.append(new String(Files.readAllBytes(f), StandardCharsets.UTF_8)); }
		check(xml.contains("<touchControls>cancel</touchControls>") && xml.contains("<touchFeedback>false</touchFeedback>"), "the stack's written");
		check(all.toString().contains("<touchControls>ok</touchControls>"), "the card's written");
		String card = fn(sim, "the id of this card");
		PlayerSim again = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(again, "go " + card);
		check(fn(again, "the touchControls of this card").equals("ok") && fn(again, "the touchControls of this stack").equals("cancel") && fn(again, "the touchFeedback of this stack").equals("false"), "read back: " + fn(again, "the touchControls of this card") + " / " + fn(again, "the touchControls of this stack") + " / " + fn(again, "the touchFeedback of this stack") + " / " + fn(again, "the id of this card"));
		System.out.println("TouchTest: OK");
		System.exit(0);
	}
}
