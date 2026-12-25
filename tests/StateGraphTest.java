import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The state tools (STATE-MACHINE-SPEC-ja.md §8, stage 2), with Starwell's warden (tools/starwell/rooms/10-warden.ht, its
 * card script as it is) on a model3D "Warden" in the player's loop (PlayerSim): its graph has the 15 states and the 26 arrows
 * the script makes (and 2 of the test's own handler) (from a case, an if, a call from those, a guard at the top of a handler, any state), none of its states
 * without a way in; drawn, the state it is in is coloured and so is the arrow it came by; the rows of the arrows. The Game
 * Monitor's States tab (the object, its state and seconds; the last changes with the line that made them). The script check:
 * a state not among the states, a state set at every step, a state no line sets; the warden's own script has none.
 * Running Objects' rows, and a state typed there; the replay window's "Only state changes".
 */
public class StateGraphTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}

	static final String WARDEN = "model3D \"Warden\"";
	static final String STATES = "sleep,wake,walk,wind,slash,crouch,leap,roar,rest,tired,rise,dying,star,end,gone";

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hz-state-graph");
		Path folder = dir.resolve("Graph.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard cd = stack.curCard;
		cd.setName("Hall");
		msg(sim, "create " + WARDEN);
		String warden = Files.readString(Path.of("tools/starwell/rooms/10-warden.ht"), StandardCharsets.UTF_8);
		cd.setScript(warden + "\n\non goRise\n  lock messages\n  set the state of " + WARDEN + " to \"rise\"\n  set the state of " + WARDEN + " to \"walk\"\n  unlock messages\nend goRise\n");
		msg(sim, "set the states of " + WARDEN + " to replaceText(\"" + STATES + "\", comma, return)");
		ONode3D w = null;
		for (ONode3D n : Scene3DWorld.of(cd, false).nodes) if ("Warden".equals(n.name)) w = n;
		check(w != null, "the warden");

		graph(w);
		drawn(sim, w, cd);
		monitor(sim, w, cd);
		lint(sim, cd);
		check(RunningObjects.propertyNames(w).containsAll(List.of("state", "stateTime", "previousState")), "Running Objects shows its state: " + RunningObjects.propertyNames(w));
		// a state typed in there is set as a script sets it: exitState, then enterState
		msg(sim, "global gSeen; put empty into gSeen");
		// from here a small script of the test's own (the warden's enterState plays animations this bare model has none of)
		cd.setScript("on exitState leaving, coming\n  global gSeen\n  put \"exit \" & leaving & \">\" & coming & \";\" after gSeen\nend exitState\n"
			+ "on goRise\n  lock messages\n  set the state of " + WARDEN + " to \"rise\"\n  unlock messages\nend goRise\n");
		check(RunningObjects.setNow(w, "state", "rest").isEmpty() && w.stateRec.state.equals("rest"), "typed in Running Objects");
		check(fn(sim, "gSeen").equals("exit walk>rest;"), "exitState sent: " + fn(sim, "gSeen"));
		check(!RunningObjects.setNow(w, "previousState", "walk").isEmpty() && w.stateRec.previous.equals("walk"), "previousState is only read");
		replay(sim, w, cd);
		System.out.println("StateGraphTest: OK");
		System.exit(0);
	}

	/** The warden's arrows, as its script makes them */
	private static void graph(ONode3D w) {
		StateGraph.Graph g = StateGraph.of(w);
		check(String.join(",", g.states).equals(STATES), "the 15 states in their order: " + g.states);
		Set<String> keys = new TreeSet<>();
		for (StateGraph.Edge e : g.edges) keys.add((e.from == null ? "*" + (e.except.isEmpty() ? "" : "-" + String.join("/", new TreeSet<>(e.except))) : e.from) + ">" + e.to);
		Set<String> want = new TreeSet<>(List.of(
			"*>gone", "*>sleep", // roomEnter: a message, from any state
			"sleep>wake", // wakeWarden, called in if s is "sleep" (s put from the state)
			"walk>wind", "roar>rest", // roomTick's cases
			"wind>slash", "slash>rest", "crouch>leap", "tired>rise", "rise>walk", // enterState's cases: their stateTimeout (§15)
			"leap>rest", // slam, called in case "leap"
			"dying>star", "star>end", // dyingTick in if s is "dying"; starTick's own if
			"*-dying/end/gone/sleep/star>dying", // wardenDown from bossHit, under its guard
			"*>rise", "*>walk")); // this test's own goRise: a message, from any state
		for (String from : List.of("wake", "walk", "rest")) for (String to : List.of("tired", "crouch", "roar", "walk")) want.add(from + ">" + to); // nextMove from 3 cases
		check(keys.equals(want), "the arrows: " + keys + "\n  not there: " + minus(want, keys) + "\n  more: " + minus(keys, want));
		check(g.edges.size() == 26 + 2, "26 arrows (and the test's 2): " + g.edges.size());
		Set<String> timed = new TreeSet<>();
		for (StateGraph.Edge e : g.edges) if (e.timed()) timed.add(e.from + ">" + e.to + "@" + e.places.get(0).after());
		check(timed.equals(new TreeSet<>(List.of("wind>slash@", "slash>rest@0.22", "crouch>leap@", "tired>rise@2.2", "rise>walk@0.5"))), "the time's arrows: " + timed);
		check(g.neverEntered.isEmpty() && g.unknown.isEmpty() && g.unknownTo.isEmpty(), "every state has a way in: " + g.neverEntered + g.unknown + g.unknownTo.size());
		for (StateGraph.Edge e : g.edges)
			if (e.from != null && e.from.equals("sleep")) check(e.places.size() == 1 && e.places.get(0).handler().equals("wakeWarden")
				&& e.places.get(0).owner().scriptList.get(e.places.get(0).line()).contains("\"wake\""), "sleep → wake at its line in wakeWarden");
	}
	private static Set<String> minus(Set<String> a, Set<String> b) { Set<String> out = new TreeSet<>(a); out.removeAll(b); return out; }

	/** Drawn: the state it is in coloured, the arrow it came by too; the rows */
	private static void drawn(PlayerSim sim, ONode3D w, OCard cd) {
		msg(sim, "send \"goRise\" to this card");
		check(w.stateRec.state.equals("walk") && w.stateRec.previous.equals("rise"), "walk, from rise");
		StateGraphWindow.Panel p = new StateGraphWindow.Panel(w);
		check(p.rows.getRowCount() == 26 + 2, "a row an arrow's line: " + p.rows.getRowCount());
		BufferedImage img = p.view.picture();
		java.awt.geom.Rectangle2D walk = p.view.boxes.get("walk"), sleep = p.view.boxes.get("sleep");
		check(walk != null && sleep != null && p.view.boxes.size() == 15, "15 boxes: " + p.view.boxes.keySet());
		int now = img.getRGB((int) walk.getX() + 5, (int) walk.getCenterY()) & 0xFFFFFF, other = img.getRGB((int) sleep.getX() + 5, (int) sleep.getCenterY()) & 0xFFFFFF;
		check(now == (StateGraphWindow.View.NOW.getRGB() & 0xFFFFFF), "the state it is in is coloured: " + Integer.toHexString(now));
		check(other != now, "the others are not: " + Integer.toHexString(other));
		// the arrow from rise is drawn in the colour too: some pixel of it near its head
		StateGraphWindow.View.Shape came = null;
		for (StateGraphWindow.View.Shape a : p.view.arrows) if ("rise".equals(a.edge().from) && "walk".equals(a.edge().to)) came = a;
		check(came != null, "the arrow rise → walk");
		boolean blue = false;
		double hx = came.head().getX() - 4 * Math.cos(came.angle()), hy = came.head().getY() - 4 * Math.sin(came.angle());
		for (int dx = -2; dx <= 2; dx++) for (int dy = -2; dy <= 2; dy++) {
			int c = img.getRGB((int) Math.round(hx) + dx, (int) Math.round(hy) + dy) & 0xFFFFFF;
			if (Math.abs(((c >> 16) & 255) - 0x0A) < 40 && Math.abs(((c >> 8) & 255) - 0x84) < 40 && (c & 255) > 200) blue = true;
		}
		check(blue, "the arrow it came by is coloured");
		// clicked: an arrow's rows chosen
		p.view.onEdge.accept(came.edge(), false);
		check(p.table.getSelectedRowCount() == 1 && String.valueOf(p.rows.getValueAt(p.table.getSelectedRow(), 0)).equals("rise"), "its row chosen");
		p.view.onState.accept("rest");
		check(p.table.getSelectedRowCount() == 7, "rest's 7 arrows' rows (in 3, out 4): " + p.table.getSelectedRowCount());
		p.timer.stop();
	}

	/** The Game Monitor's States tab */
	private static void monitor(PlayerSim sim, ONode3D w, OCard cd) {
		GameMonitorWindow.hostInTab(true);
		GameMonitorWindow.refresh();
		List<String[]> rows = GameMonitorWindow.stateRowsNow(false);
		String[] row = null;
		for (String[] r : rows) if (r[0].contains("Warden")) row = r;
		check(row != null && row[1].equals("walk") && row[3].equals("rise") && Double.parseDouble(row[2]) >= 0, "the warden's row: " + (row == null ? rows.size() + " rows" : String.join("|", row)));
		List<String[]> changes = GameMonitorWindow.stateRowsNow(true);
		check(changes.size() >= 2 && changes.get(0)[2].equals("rise → walk") && changes.get(1)[2].equals("– → rise"), "the last changes, the newest first: " + (changes.isEmpty() ? "" : String.join("|", changes.get(0))));
		List<States.Change> recent = States.recent();
		States.Change last = recent.get(recent.size() - 1);
		check(last.code() == cd && cd.scriptList.get(last.line()).contains("to \"walk\"") && changes.get(0)[3].contains("line " + (last.line() + 1)), "the line that made it: " + changes.get(0)[3]);
		GameMonitorWindow.hostInTab(false);
	}

	/** The replay window's "Only state changes": the enterState lines of a recording, no other */
	private static void replay(PlayerSim sim, ONode3D w, OCard cd) throws Exception {
		UiHost player = UiHost.get();
		UiHost.set(new ReplayTraceTest.TraceHost()); //(the desktop's host passes the messages on to the recording like this)
		ReplayTrace trace;
		try {
			ReplayTrace.Recorder recorder = ReplayTrace.begin(System.nanoTime());
			msg(sim, "set the state of " + WARDEN + " to \"roar\"");
			TTalk.talk.ReceiveMessage("goRise", new String[0], cd, cd, null); //(a message; its changes under lock messages send none)
			trace = recorder.end(1_000_000);
		} finally { UiHost.set(player); }
		ReplayDebugPanel panel = new ReplayDebugPanel(trace, 1_000_000, us -> {});
		javax.swing.JTable table = (javax.swing.JTable) find(panel, "replayMessages");
		int all = table.getRowCount();
		((javax.swing.JCheckBox) find(panel, "replayStatesOnly")).doClick();
		List<String> rows = new ArrayList<>();
		for (int i = 0; i < table.getRowCount(); i++) rows.add(String.valueOf(table.getValueAt(i, 1)).trim());
		check(rows.size() == 1 && rows.get(0).startsWith("enterState") && rows.get(0).contains("roar") && all > rows.size(), "only the change: " + rows + " of " + all);
	}
	private static java.awt.Component find(java.awt.Container in, String name) {
		for (java.awt.Component c : in.getComponents()) {
			if (name.equals(c.getName())) return c;
			if (c instanceof java.awt.Container k) { java.awt.Component f = find(k, name); if (f != null) return f; }
		}
		return null;
	}

	/** The script check */
	private static void lint(PlayerSim sim, OCard cd) {
		check(states(cd, cd.scriptList).isEmpty(), "the warden's script: no state warnings: " + states(cd, cd.scriptList));
		List<String> typo = new ArrayList<>(cd.scriptList);
		int at = -1;
		// (the warden goes to slash by his stateTimeout: STATE-MACHINE-SPEC-ja.md §15)
		for (int i = 0; i < typo.size(); i++) if (typo.get(i).contains("\",slash\"")) { at = i; typo.set(i, typo.get(i).replace("\",slash\"", "\",slahs\"")); break; }
		typo.addAll(List.of("on stepFrame dt", "  set the state of " + WARDEN + " to \"walk\"", "  if the state of " + WARDEN + " is \"slepe\" then beep", "end stepFrame",
			"on nests", "  set the states of sprite \"Bat\" to \"home\" & return & \"nowhere\"", "  set the state of sprite \"Bat\" to \"home\"", "end nests"));
		List<String> said = states(cd, typo);
		check(said.contains((at + 1) + ": There is no state \"slahs\" among its states (" + STATES.replace(",", ", ") + ")"), "a state not among them: " + said);
		int step = typo.lastIndexOf("  set the state of " + WARDEN + " to \"walk\"");
		check(said.stream().anyMatch(s -> s.startsWith((step + 1) + ": Setting the state here")), "set at every step: " + said);
		check(said.stream().anyMatch(s -> s.startsWith((step + 2) + ": There is no state \"slepe\"")), "a name compared: " + said);
		int nest = typo.indexOf("  set the states of sprite \"Bat\" to \"home\" & return & \"nowhere\"");
		check(said.contains((nest + 1) + ": No line of this stack's scripts sets the state \"nowhere\"") && said.stream().noneMatch(s -> s.contains("\"home\"")), "a state no line sets: " + said);
		// (and with the typo no line goes to slash any more: the warden's line of states says so)
		check(said.stream().anyMatch(x -> x.endsWith(": No line of this stack's scripts sets the state \"slash\"")), "slash no longer set: " + said);
		check(said.size() == 5, "nothing else: " + said);
	}
	private static List<String> states(OCard cd, List<String> lines) {
		List<String> out = new ArrayList<>();
		ScriptLint.check(new ArrayList<>(lines), ScriptLint.namesFor(cd), (line, warning, message, args) -> {
			if (message.contains("state")) out.add((line + 1) + ": " + International.t(message, args));
		});
		return out;
	}
}
