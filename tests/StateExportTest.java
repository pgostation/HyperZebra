/**
 * State machines for OpenXTalk (StateExport, STATE-MACHINE-SPEC-ja.md §7): set the state of … → hzStateSet, what is asked →
 * hzStateGet and hzStateTime, the objects as long ids (a sprite the button it became, a 3D node by its name), what stays as it
 * was; the handlers once in the stack script, each game loop's step the clock's; the saved states as the scripts' last lines;
 * how many lines HyperCard's export names, and its warning. tools/oxt-export/states-check.sh plays them in OXT-Beyond.
 */
public class StateExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void line(String hz, String oxt, int count) {
		int[] n = new int[1];
		String now = StateExport.rewrite(hz, n);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
		check(n[0] == count, "counted: " + hz + " " + n[0]);
	}

	public static void main(String[] args) throws Exception {
		line("  set the state of card button \"Lamp\" to \"on\"", "  hzStateSet the long id of card button \"Lamp\", \"on\"", 1);
		line("set the stateSpeed of me to 0.5", "hzStateSet the long id of me, 0.5, \"stateSpeed\"", 1);
		line("set stateTime of me to 0 -- again", "hzStateSet the long id of me, 0, \"stateTime\" -- again", 1);
		line("set the states of this card to \"sit,stand\"", "hzStateSet the long id of this card, \"sit,stand\", \"states\"", 1);
		line("set the state of me to \"go\" & n", "hzStateSet the long id of me, (\"go\" & n)", 1);
		line("put the stateTime of me into t", "put hzStateTime(the long id of me) into t", 1);
		line("put the previousState of sprite \"Bug\" & the states of this stack into s",
			"put hzStateGet(hzStateSprite(\"Bug\"), \"previousState\") & hzStateGet(the long id of this stack, \"states\") into s", 2);
		line("if the state of the target is \"on\" then set the state of me to \"off\" else beep",
			"if hzStateGet(the long id of the target, \"state\") is \"on\" then hzStateSet the long id of me, \"off\" else beep", 2);
		line("set the state of model3D \"Cube\" to \"spin\"", "hzStateSet \"model3D Cube\", \"spin\"", 1);
		line("set the state of card button \"Lamp\" to ¬\n  \"on\"\nbeep", "hzStateSet the long id of card button \"Lamp\", \"on\"\nbeep", 1);
		line("put the stateSpeed of sprite id 4 into v", "put hzStateGet((\"sprite id \" & (4)), \"stateSpeed\") into v", 1);
		for (String same : new String[] {"-- set the state of me to \"x\"", "put \"state\" into p", "on enterState newState, oldState", "put the state into s",
			"set the hilite of me to the state is 1", "put the statement of me", "set the name of me to \"state\"", ""}) line(same, same, 0);

		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  set the state of this stack to \"title\"\nend openStack");
		String own = "on hzGameTick\n  if the long id of me is not the long id of this card then exit hzGameTick\n  send \"stepFrame 0.016667\" to me\nend hzGameTick\n"
			+ "on stepFrame\n  if the stateTime of me > 2 then set the state of me to \"next\"\nend stepFrame";
		cd.setScript(own);
		States.read(cd, "states", "first\nnext");
		States.read(cd, "state", "first");
		// HyperCard's export says how many lines stop there, and leaves them
		check(StateExport.lines(java.util.List.of(st, bg, cd)) == 2 && String.join("\n", cd.scriptList).equals(own), "the lines counted, left as they are: " + StateExport.lines(java.util.List.of(st, bg, cd)));
		// the saved state and states as the script's last lines
		check(StateExport.saved(st) == 1 && String.join("\n", cd.scriptList).equals(own + "\n\n-- the state it was saved in (HyperZebra's StateExport)\n-- hzState: first\n-- hzStates: first\tnext"),
			"saved: " + cd.scriptList);
		check(StateExport.toScripts(st) == 3, "counted");
		check(cd.scriptList.get(2).equals("  hzStatesTick 0.016667") && cd.scriptList.get(6).equals("  if hzStateTime(the long id of me) > 2 then hzStateSet the long id of me, \"next\"")
			&& cd.scriptList.get(cd.scriptList.size() - 2).equals("-- hzState: first"), "the card: " + cd.scriptList);
		String stack = String.join("\n", st.scriptList);
		check(st.scriptList.get(1).equals("  hzStateSet the long id of this stack, \"title\"") && stack.contains("\non hzStateSet pObject, pValue, pWord\n")
			&& stack.indexOf("function hzStateTime pObject") == stack.lastIndexOf("function hzStateTime pObject"), "the stack: " + stack.substring(0, 200));
		// once only
		check(StateExport.toScripts(st) == 0 && String.join("\n", st.scriptList).equals(stack), "a second time");
		// HyperCard's export: the warning with the count
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("hz-states-hc"), folder = dir.resolve("States.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim.open(folder.toString());
		OStack hs = HZ.stack();
		hs.curCard.setScript(own);
		HCExport.Result r = HCExport.exportStack(hs, dir.resolve("States.stack").toFile(), StackTextEncoding.ROMAN);
		check(r.warnings.contains("1 script line(s) with the state, stateTime, states… of an object do not run in HyperCard (it has no state machines)."), "HyperCard's warning: " + r.warnings);
		System.out.println("StateExportTest: OK");
		System.exit(0);
	}
}
