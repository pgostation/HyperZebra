import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Action names (INPUT-TOUCH-PWA-SPEC-ja.md §3) in the player's loop: the standard actions; held outside a tick (now) and in
 * the tick's picture; pressed and released once; an axis from two keys, a vector from two axes (no longer than 1); a controller
 * button and axis (its dead zone), the actionDevice; a stack's own lines replace and add actions; a line that cannot be read and
 * an action that is not there are errors; saved as the stack's {@code <actions>} without the standard lines; the stack reads
 * the controller through its actions (the desktop then does not also make it keys).
 */
public class ActionsTest {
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
	private static void key(PlayerSim sim, boolean down, int code, char ch) { sim.events.add(new int[]{down ? PlayerHost.KEY_DOWN : PlayerHost.KEY_UP, 0, 0, 0, code, ch, 0}); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-actions");
		Path folder = dir.resolve("Actions.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");

		// the standard actions
		check(fn(sim, "the actions of this stack").contains("ok: space, z, return, pad 1, touch"), "the standard ok: " + fn(sim, "the actions of this stack"));
		check(fn(sim, "actionHeld(\"ok\")").equals("false") && fn(sim, "actionHeld(\"Move X\")").equals("false"), "nothing held");
		// outside a tick: what is held now, nothing pressed
		key(sim, true, 32, ' ');
		sim.turns(2);
		check(fn(sim, "actionHeld(\"ok\")").equals("true"), "Space holds ok (outside a tick: now)");
		check(fn(sim, "actionPressed(\"ok\")").equals("false"), "pressed only in a tick");
		key(sim, false, 32, (char) 0);
		sim.turns(2);

		// in the game loop: pressed and released once, the axis and the vector of the tick
		stack.curCard.setScript(String.join("\n", "on stepFrame", "  global gLog, gAx, gVec",
			"  if actionPressed(\"ok\") then put \"P\" after gLog", "  if actionReleased(\"ok\") then put \"R\" after gLog",
			"  put actionAxis(\"move x\") into gAx", "  put actionVector(\"move\") into gVec", "end stepFrame",
			"on arrowKey", "end arrowKey"));
		check(fn(sim, "the script of this card").contains("actionPressed(\"ok\")"), "the card's stepFrame: " + fn(sim, "the script of this card"));
		CorePlayerTest.msg(sim, "set the stepRate of this card to 60");
		CorePlayerTest.msg(sim, "put empty into gLog");
		run(sim, 100_000_000L);
		key(sim, true, 90, 'z');
		run(sim, 150_000_000L);
		check(fn(sim, "gLog").equals("P"), "pressed once: " + fn(sim, "gLog"));
		key(sim, false, 90, (char) 0);
		run(sim, 100_000_000L);
		check(fn(sim, "gLog").equals("PR"), "released once: " + fn(sim, "gLog"));
		check(fn(sim, "the actionDevice").equals("keyboard"), "the keyboard: " + fn(sim, "the actionDevice"));
		key(sim, true, 39, (char) 0);
		run(sim, 100_000_000L);
		check(fn(sim, "gAx").equals("1"), "→ is move x 1: " + fn(sim, "gAx"));
		key(sim, true, 40, (char) 0);
		run(sim, 100_000_000L);
		check(fn(sim, "gVec").equals("0.7071,0.7071"), "→↓: the vector no longer than 1: " + fn(sim, "gVec"));
		key(sim, false, 39, (char) 0);
		key(sim, false, 40, (char) 0);
		run(sim, 100_000_000L);
		check(fn(sim, "gVec").equals("0,0"), "let go: " + fn(sim, "gVec"));

		// a game controller: button 1 is ok, the stick past its dead zone
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.pad = 1L;
		run(sim, 100_000_000L);
		check(fn(sim, "gLog").equals("P") && fn(sim, "the actionDevice").equals("pad"), "pad 1 presses ok: " + fn(sim, "gLog") + " " + fn(sim, "the actionDevice"));
		sim.pad = 0;
		sim.padAxes[0] = 0.6f;
		run(sim, 100_000_000L);
		check(fn(sim, "gAx").equals("0.5"), "the stick at 0.6: 0.5 after the dead zone: " + fn(sim, "gAx"));
		sim.padAxes[0] = 0.1f;
		run(sim, 100_000_000L);
		check(fn(sim, "gAx").equals("0"), "inside the dead zone: " + fn(sim, "gAx"));
		sim.padAxes[0] = 0;
		check(InputActions.readsPad(stack), "the stack reads the controller through its actions");

		// the stack's own lines
		CorePlayerTest.msg(sim, "set the actions of this stack to \"jump: k, pad 3, touch, \" & quote & \"Jump\" & quote & return & \"ok: return\"");
		check(stack.actions.equals("jump: k, pad 3, touch, \"Jump\"\nok: return"), "kept as written: " + stack.actions);
		check(fn(sim, "line 1 of the actions of this stack").equals("jump: k, pad 3, touch, \"Jump\"") && fn(sim, "the actions of this stack").contains("cancel: x"),
			"its own first, then the standard ones: " + fn(sim, "the actions of this stack"));
		key(sim, true, 75, 'k');
		key(sim, true, 32, ' ');
		sim.turns(2);
		check(fn(sim, "actionHeld(\"jump\")").equals("true"), "k holds jump");
		check(fn(sim, "actionHeld(\"ok\")").equals("false"), "ok is Return only now");
		key(sim, false, 75, (char) 0);
		key(sim, false, 32, (char) 0);
		sim.turns(2);

		// the script editor: the names in actionHeld("…") and actionVector("…"), and a name that is not there
		String text = "on stepFrame\n  if actionHeld(\"ju";
		ScriptCompletion.Result r = ScriptCompletion.complete(text, text.length(), new ScriptCompletionScope(stack.curCard));
		check(r.items.stream().anyMatch(i -> i.label.equals("jump")), "completion offers jump: " + r.items.stream().map(i -> i.label).toList());
		text = "on stepFrame\n  get actionVector(\"";
		r = ScriptCompletion.complete(text, text.length(), new ScriptCompletionScope(stack.curCard));
		check(r.items.stream().map(i -> i.label).toList().equals(java.util.List.of("move", "look")), "actionVector offers the pairs (look: the right stick): " + r.items.stream().map(i -> i.label).toList());
		java.util.List<String> warnings = new java.util.ArrayList<>();
		ScriptLint.check(new java.util.ArrayList<>(java.util.List.of("on stepFrame", "  if actionHeld(\"jmup\") then beep", "  get actionVector(\"move\")",
			"  get actionPressed(\"Jump\") -- actionHeld(\"nothere\") in a comment", "end stepFrame")), ScriptLint.namesFor(stack.curCard),
			(line, warning, message, a) -> warnings.add(line + ":" + International.format(message, a)));
		check(warnings.size() == 1 && warnings.get(0).startsWith("1:") && warnings.get(0).contains("jmup"), "lint: the misspelt name only: " + warnings);

		// the player's own bindings (§3.5): kept by the host, not in the stack; in place of the author's for that action
		CorePlayerTest.msg(sim, "set the playerActions of this stack to \"jump: j, pad 4, touch, \" & quote & \"Hop\" & quote");
		check(sim.playerActionsText.equals("jump: j, pad 4"), "kept by the host without touch and label: " + sim.playerActionsText);
		check(fn(sim, "the playerActions of this stack").equals("jump: j, pad 4") && stack.actions.startsWith("jump: k, pad 3, touch"), "the stack's own unchanged: " + stack.actions);
		key(sim, true, 74, 'j');
		sim.turns(2);
		check(fn(sim, "actionHeld(\"jump\")").equals("true"), "j holds jump now");
		key(sim, false, 74, (char) 0);
		key(sim, true, 75, 'k');
		sim.turns(2);
		check(fn(sim, "actionHeld(\"jump\")").equals("false"), "k no longer");
		key(sim, false, 75, (char) 0);
		sim.turns(2);
		check(InputActions.of(stack).get("jump").touch && InputActions.of(stack).get("jump").label.equals("Jump"), "its label and touch stay the author's");
		check(fails(sim, "set the playerActions of this stack to \"nothere: x\""), "an action the stack does not have");
		run(sim, 100_000_000L);
		check(sim.actionsShown != null && sim.actionsShown[1].equals("jump: j, pad 4") && sim.actionsShown[0].contains("jump: k"), "the page's Controls panel is told");
		CorePlayerTest.msg(sim, "set the playerActions of this stack to empty");
		check(sim.playerActionsText.isEmpty(), "empty: the author's again");

		// errors
		check(fails(sim, "set the actions of this stack to \"bad: nosuchkey\""), "a key that is not there");
		check(fails(sim, "set the actions of this stack to \"no colon\""), "a line without name:");
		check(fails(sim, "get actionHeld(\"nope\")"), "an action that is not there");
		check(stack.actions.startsWith("jump:"), "a refused setting changes nothing");

		// saved without the standard lines
		CorePlayerTest.msg(sim, "set the actions of this stack to the actions of this stack");
		check(stack.actions.equals("jump: k, pad 3, touch, \"Jump\"\nok: return"), "the standard lines given back are not kept: " + stack.actions);
		check(XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), StandardCharsets.UTF_8);
		check(xml.contains("<actions>jump: k, pad 3, touch, &quot;Jump&quot;\nok: return</actions>") || xml.contains("<actions>jump: k, pad 3, touch, \"Jump\"\nok: return</actions>"), "<actions> written");
		check(!xml.contains("cancel: x"), "the standard ones are not written");
		PlayerSim again = PlayerSim.open(folder.toString());
		check(HZ.stack().actions.equals("jump: k, pad 3, touch, \"Jump\"\nok: return"), "read back: " + HZ.stack().actions);
		CorePlayerTest.msg(again, "set the actions of this stack to empty");
		check(HZ.stack().actions.isEmpty() && fn(again, "the actions of this stack").startsWith("left: "), "empty: the standard ones only");
		System.out.println("ActionsTest: OK");
		System.exit(0);
	}
}
