import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The state machines of a Godot project's scene as GodotProjectImport reads it (STATE-MACHINE-SPEC-ja.md §7, Godot から):
 * <ul>
 * <li>Godot State Charts (the addon's StateChart node, its CompoundState, AtomicState, ParallelState and HistoryState nodes,
 * Transition nodes): the names of its atomic states become the {@code states} of the object the chart is on (its parent
 * node's object, else the one object made of that node's children, else the card), the atomic state it starts in becomes its
 * {@code state}; a transition after a time from an atomic state (no event, no guard: the shortest of a state's) becomes a
 * {@code stateTimeout} set as the state comes (stage 4, §15); the others (from, to, the event, the delay, a guard) go in the
 * report, as the game's scripts send the events.</li>
 * <li>LimboAI's LimboHSM and an AnimationTree's AnimationNodeStateMachine: their states go in the report.</li>
 * </ul>
 * The nodes are known by their scripts' file names (state_chart.gd …) and their types; nothing of the addons is run or read
 * but the scene.
 */
final class GodotStateCharts {
	private GodotStateCharts() {}

	/** What a StateChart's node is, by its script's file name; "" for none of them */
	static String kind(GodotProjectImport.N n) {
		String s = n.res.get("script");
		if (s == null) return "";
		String f = s.substring(s.lastIndexOf('/') + 1);
		return switch (f) {
			case "state_chart.gd" -> "chart";
			case "compound_state.gd" -> "compound";
			case "atomic_state.gd" -> "atomic";
			case "parallel_state.gd" -> "parallel";
			case "history_state.gd" -> "history";
			case "transition.gd" -> "transition";
			default -> "";
		};
	}

	/** A chart read: the node it is on, its atomic states, the one it starts in, its transitions not taken in as text, parallel
	 *  regions, its transitions after a time as stateTimeouts (an atomic state's name → "0.5,Idle", in the states' order) */
	record Chart(GodotProjectImport.N chart, GodotProjectImport.N on, List<String> states, String start, List<String> moves, boolean parallel,
		Map<String, String> timed) {}

	/** The StateCharts among the nodes, in the scene's order */
	static List<Chart> charts(Collection<GodotProjectImport.N> nodes) {
		List<Chart> out = new ArrayList<>();
		for (GodotProjectImport.N n : nodes) {
			if (!kind(n).equals("chart")) continue;
			GodotProjectImport.N top = null;
			for (GodotProjectImport.N k : n.kids) if (isState(k)) { top = k; break; }
			if (top == null) continue;
			List<String> states = new ArrayList<>(), moves = new ArrayList<>();
			Map<String, Object[]> timed = new LinkedHashMap<>();
			boolean[] parallel = {false};
			walk(top, states, moves, parallel, timed);
			Map<String, String> after = new LinkedHashMap<>();
			for (Map.Entry<String, Object[]> e : timed.entrySet()) {
				after.put(e.getKey(), GodotText.num((Double) e.getValue()[0]) + "," + e.getValue()[1]);
				// (a state's other transitions after a time: the shortest goes first and ends the state)
				@SuppressWarnings("unchecked") List<String> longer = (List<String>) e.getValue()[2];
				moves.addAll(longer);
			}
			out.add(new Chart(n, n.parent, names(states), start(top), moves, parallel[0], after));
		}
		return out;
	}

	private static boolean isState(GodotProjectImport.N n) {
		String k = kind(n);
		return k.equals("compound") || k.equals("atomic") || k.equals("parallel");
	}

	private static void walk(GodotProjectImport.N s, List<String> states, List<String> moves, boolean[] parallel, Map<String, Object[]> timed) {
		String k = kind(s);
		if (k.equals("parallel")) parallel[0] = true;
		if (k.equals("atomic")) states.add(s.name);
		for (GodotProjectImport.N c : s.kids) {
			if (kind(c).equals("transition")) {
				double after = k.equals("atomic") ? after(c) : -1;
				String to = after > 0 ? start(at(c, path(c.get("to")))) : "";
				if (to.isEmpty()) { moves.add(move(s, c)); continue; }
				Object[] had = timed.get(s.name);
				if (had == null) timed.put(s.name, new Object[] {after, to, new ArrayList<String>()});
				else if (after < (Double) had[0]) {
					@SuppressWarnings("unchecked") List<String> longer = (List<String>) had[2];
					longer.add(s.name + " → " + had[1] + " (" + International.t("after {0} s", GodotText.num((Double) had[0])) + ")");
					timed.put(s.name, new Object[] {after, to, longer});
				} else {
					@SuppressWarnings("unchecked") List<String> longer = (List<String>) had[2];
					longer.add(move(s, c));
				}
			}
			else if (isState(c)) walk(c, states, moves, parallel, timed);
		}
	}

	/** A transition's time when it goes after one by itself (no event, no guard; above 0 s), else -1 */
	private static double after(GodotProjectImport.N t) {
		if (!text(t.get("event")).isEmpty() || t.get("guard") != null) return -1;
		String delay = text(t.get("delay_in_seconds"));
		if (delay.isEmpty()) delay = text(t.get("delay_seconds"));
		try {
			double d = Double.parseDouble(delay);
			return Double.isFinite(d) && d > 0 ? d : -1;
		} catch (NumberFormatException e) {
			return -1; // (an expression: the report)
		}
	}

	/** The atomic state a state starts in: a compound state's initial_state (else its first state), a parallel state's first region's */
	private static String start(GodotProjectImport.N s) {
		for (int guard = 0; guard < 64 && s != null; guard++) {
			String k = kind(s);
			if (k.equals("atomic")) return s.name;
			GodotProjectImport.N next = null;
			if (k.equals("compound")) next = at(s, path(s.get("initial_state")));
			if (next == null || !isState(next)) for (GodotProjectImport.N c : s.kids) if (isState(c)) { next = c; break; }
			if (next == null) return "";
			s = next;
		}
		return "";
	}

	/** A transition as the report says it: "Idle → Walk (on "move", after 0.5 s, with a guard)" */
	private static String move(GodotProjectImport.N from, GodotProjectImport.N t) {
		GodotProjectImport.N to = at(t, path(t.get("to")));
		List<String> how = new ArrayList<>();
		String event = text(t.get("event"));
		if (!event.isEmpty()) how.add(International.t("on \"{0}\"", event));
		String delay = text(t.get("delay_in_seconds"));
		if (delay.isEmpty()) delay = text(t.get("delay_seconds"));
		if (!delay.isEmpty() && !delay.matches("0+(\\.0*)?")) how.add(International.t("after {0} s", delay));
		if (t.get("guard") != null) how.add(International.t("with a guard"));
		if (how.isEmpty()) how.add(International.t("at once"));
		return from.name + " → " + (to == null ? "?" : to.name) + " (" + String.join(", ", how) + ")";
	}

	private static String text(Object v) {
		if (v == null) return "";
		if (v instanceof Double d) return GodotText.num(d);
		return String.valueOf(v).trim();
	}

	/** A NodePath's text (NodePath("../Walk"), "../Walk"), or null */
	private static String path(Object v) {
		if (v instanceof GodotText.Call c && c.name.equals("NodePath")) return c.first();
		return v instanceof String s ? s : null;
	}

	/** The node a path from n leads to (.., names), or null */
	static GodotProjectImport.N at(GodotProjectImport.N n, String path) {
		if (path == null || path.isEmpty()) return null;
		GodotProjectImport.N here = n;
		for (String step : path.split("/")) {
			if (here == null) return null;
			if (step.isEmpty() || step.equals(".")) continue;
			if (step.equals("..")) { here = here.parent; continue; }
			GodotProjectImport.N next = null;
			for (GodotProjectImport.N k : here.kids) if (k.name.equals(step)) { next = k; break; }
			here = next;
		}
		return here;
	}

	/** The names a line each, without the same name twice (case not told apart: States.names) */
	private static List<String> names(List<String> all) {
		Map<String, String> seen = new LinkedHashMap<>();
		for (String s : all) if (!s.isBlank()) seen.putIfAbsent(s.toLowerCase(java.util.Locale.ROOT), s.strip());
		return new ArrayList<>(seen.values());
	}

	// ------------------------------------------------------------------------------------------------ the others: the report

	/** LimboAI's state machines and the AnimationTrees' as lines of the report (their states), the scene's file first */
	static List<String> others(Collection<GodotProjectImport.N> nodes) {
		List<String> out = new ArrayList<>();
		for (GodotProjectImport.N n : nodes) {
			if (n.type.equals("LimboHSM")) {
				List<String> states = new ArrayList<>();
				for (GodotProjectImport.N k : n.kids) if (k.type.equals("LimboState") || k.type.equals("BTState") || k.type.equals("LimboHSM")) states.add(k.name);
				out.add(International.t("{0}: LimboAI's state machine {1} is not taken in (its states: {2})", n.file, n.path, states.isEmpty() ? "-" : String.join(", ", states)));
			} else if (n.type.equals("AnimationTree")) {
				GodotText.Section root = n.sub == null ? null : subOf(n, n.get("tree_root"));
				if (root == null || !"AnimationNodeStateMachine".equals(root.attr("type"))) continue;
				List<String> states = new ArrayList<>();
				for (String key : root.props.keySet()) {
					if (!key.startsWith("states/") || !key.endsWith("/node")) continue;
					String s = key.substring(7, key.length() - 5);
					if (!s.equals("Start") && !s.equals("End")) states.add(s);
				}
				out.add(International.t("{0}: the AnimationTree {1} has a state machine, not taken in: the animations play as the scripts say (its states: {2})",
					n.file, n.path, states.isEmpty() ? "-" : String.join(", ", states)));
			}
		}
		return out;
	}

	private static GodotText.Section subOf(GodotProjectImport.N n, Object v) {
		return v instanceof GodotText.Call c && c.name.equals("SubResource") ? n.sub.get(c.first()) : null;
	}
}
