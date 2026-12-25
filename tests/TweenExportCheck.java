import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The tween checks of the exports (TWEEN-SPEC-ja.md §14), HyperZebra's side: the same stack and the same steps
 * (tests/data/tween/) played here in the player's loop (PlayerSim), in Godot (tests/data/godot/tween.gd, on the exported
 * project) and in OpenXTalk (on the converted stack): the last values and the order of the tweenDones have to be the same.
 * <pre>
 * TweenExportCheck make &lt;stack folder.hzb&gt; [steps.txt]   the stack (with the steps: for OpenXTalk, each step a handler of the
 *     stack's script, without the card of sprites and 3D)
 * TweenExportCheck play &lt;stack folder.hzb&gt; &lt;steps.txt&gt; [card names…]   "&lt;line&gt; SHOW|NEAR … | expression | value" for each show
 * TweenExportCheck compare &lt;play output&gt; &lt;the other's output&gt; [oxt]   what differs; exit 1 when anything does
 * TweenExportCheck steps &lt;steps.txt&gt; &lt;stack.oxtstack&gt; &lt;log.txt&gt;   the OpenXTalk script that plays the converted stack
 * </pre>
 * tools/godot/tween.sh and tools/oxt-export/tween-check.sh run them; GodotInteropTest too.
 */
public class TweenExportCheck {
	static PlayerSim sim;

	public static void main(String[] a) throws Exception {
		switch (a[0]) {
			case "make": make(Path.of(a[1]), a.length > 2 ? Path.of(a[2]) : null); break;
			case "play": for (String l : play(Path.of(a[1]), Path.of(a[2]), List.of(a).subList(3, a.length))) System.out.println(l); break;
			case "compare": {
				boolean oxt = a.length > 3 && a[3].equals("oxt");
				List<String> hz = Files.readAllLines(Path.of(a[1])), other = Files.readAllLines(Path.of(a[2]));
				if (oxt) { hz = asOxt(hz); other = asOxt(other); }
				List<String> bad = compare(hz, other);
				bad.forEach(System.out::println);
				System.out.println(bad.isEmpty() ? "TWEENS SAME (" + values(hz).size() + " values)" : "TWEENS DIFFER (" + bad.size() + ")");
				System.exit(bad.isEmpty() ? 0 : 1);
			}
			case "steps": System.out.println(driver(Files.readAllLines(Path.of(a[1])), a[2], a[3])); break;
			default: throw new IllegalArgumentException(a[0]);
		}
		System.exit(0);
	}

	// ------------------------------------------------------------------------------------------------ the stack

	private static void msg(String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase(Locale.ROOT).contains("error")) throw new AssertionError(line + " → " + sim.posts.get(i));
	}
	private static String script(String name) throws Exception {
		return Files.readString(Path.of(System.getProperty("hz.root", "."), "tests/data/tween", name), StandardCharsets.UTF_8).stripTrailing();
	}

	/** Plain and Other of one background with a button both have, Far of another; Game with two sprites and 3D nodes */
	static void make(Path folder, Path steps) throws Exception {
		Path blank = Files.createTempDirectory("hz-tween-blank").resolve("Blank.hzb");
		if (!PlayerSaving.newStack(blank.toFile(), 512, 342, null)) throw new AssertionError("no new stack");
		NavigationTest.copyDir(HzMigrate.unzipped(blank.toFile()).toPath(), folder);
		sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		msg("set the name of this card to \"Plain\"");
		msg("create bkgnd button \"Shared\"");
		msg("create card button \"B\"");
		msg("create card field \"F\"");
		msg("create shape \"Box\"");
		msg("set the kind of card shape \"Box\" to rectangle");
		msg("put \"Text\" into card field \"F\"");
		stack.curCard.setScript(script("plain.ht"));
		msg("putBack");
		msg("doMenu \"New Card\"");
		msg("set the name of this card to \"Other\"");
		msg("doMenu \"New Background\"");
		CorePlayerTest.msg(sim, "set the editBkgnd to false");
		msg("set the name of this card to \"Far\"");
		if (steps == null) {
			msg("doMenu \"New Background\"");
			CorePlayerTest.msg(sim, "set the editBkgnd to false");
			msg("set the name of this card to \"Game\"");
			msg("create sprite \"Boy\"");
			msg("create sprite \"Gone\"");
			msg("create model3D \"Crate\"");
			msg("set the mesh of model3D \"Crate\" to \"box\"");
			msg("create camera3D \"Eye\"");
			msg("set the width of sprite \"Boy\" to 20");
			msg("set the height of sprite \"Boy\" to 20");
			stack.curCard.setScript(script("game.ht"));
			msg("set the stepRate of this card to 60");
		}
		stack.setScript(script("stack.ht") + (steps == null ? "" : handlers(Files.readAllLines(steps))));
		msg("go card \"Plain\"");
		msg("choose browse tool");
		stack.saveXML = XMLwrite.withoutAutosave(stack);
		if (!stack.saveXML.saveStackNow()) throw new AssertionError("not saved");
		System.out.println("made " + folder);
	}

	// ------------------------------------------------------------------------------------------------ the steps

	private static String name;
	private static boolean ran;
	/** A handler sent to the card shown, and turns of the loop until it has ended */
	private static void send(String handler) {
		ran = false;
		// (a loop without a wait: the simulated clock has to go on while the handler runs)
		sim.nanosPerLook = handler.startsWith("spin") ? 1_000_000L : 0;
		TTalk.runOnScriptThread(() -> {
			TTalk.lockErrorDialogs = true; // (off again when the handlers before it ended; an error goes to the stack's errorDialog)
			try { TTalk.talk.ReceiveMessage(handler, new String[0], HZ.stack().curCard, null, false); }
			catch (xTalkException e) { /* (the errorDialog has it) */ }
			finally { ran = true; TTalk.stop = false; }
		}, true);
		for (int i = 0; i < 100_000 && !ran; i++) sim.turns(1);
		sim.nanosPerLook = 0;
		if (!ran) throw new AssertionError(handler + " did not end");
	}
	private static void global(String name, String value) {
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase(name)) { g.valueList.set(i, value); return; }
		g.nameList.add(name);
		g.valueList.add(value);
	}

	static List<String> play(Path folder, Path steps, List<String> cards) throws Exception {
		sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "global gLog, gSteps, gValue, gSaw, gErr, gTicks, gOut, gExpr, gLine");
		List<String> out = curves(), lines = Files.readAllLines(steps);
		boolean on = true;
		long from = sim.nanoTime(), ticks = 0;
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i).strip();
			if (l.isEmpty() || l.startsWith("#")) continue;
			int sp = l.indexOf(' ');
			String verb = l.substring(0, sp), rest = l.substring(sp + 1).strip();
			if (verb.equals("case")) name = rest;
			if (verb.equals("card") && !cards.isEmpty()) on = cards.contains(rest);
			if (!on) continue;
			switch (verb) {
				case "card": CorePlayerTest.msg(sim, "go card \"" + rest + "\""); from = sim.nanoTime(); ticks = 0; break;
				case "case": send("clean"); if (!rest.equals("clean")) { send("putBack"); from = sim.nanoTime(); ticks = 0; send(rest); } break;
				case "send": send(rest); break;
				case "do": global("gLine", rest); send("runLine"); sim.turns(2); break;
				case "ticks":
					ticks += Integer.parseInt(rest);
					for (long end = from + ticks * 1_000_000_000L / 60; sim.nanoTime() < end; ) sim.turns(1);
					break;
				case "real": // (so long from now: here there is one clock)
					for (long end = sim.nanoTime() + Math.round(Double.parseDouble(rest) * 1e9); sim.nanoTime() < end; ) sim.turns(1);
					from = sim.nanoTime();
					ticks = 0;
					break;
				case "show": case "near": {
					String by = verb.equals("near") ? rest.substring(0, rest.indexOf(' ')) : "", e = by.isEmpty() ? rest : rest.substring(by.length() + 1);
					global("gExpr", e);
					send("tell");
					out.add((i + 1) + (by.isEmpty() ? " SHOW" : " NEAR " + by) + " | " + name + ": " + e + " | " + CorePlayerTest.global("gOut").replace("\n", " / "));
					break;
				}
				default: throw new AssertionError("no such step: " + l);
			}
		}
		out.add("END");
		return out;
	}

	/** Each curve at 41 places of its time */
	private static List<String> curves() {
		List<String> out = new ArrayList<>();
		for (Easing e : Easing.values())
			for (int k = 0; k <= 40; k++) out.add(String.format(Locale.ROOT, "CURVE NEAR 0.000001 | %s %d | %.9f", e.word, k, e.apply(k / 40.0)));
		return out;
	}

	// ------------------------------------------------------------------------------------------------ OpenXTalk

	/** The steps OpenXTalk takes: those of the plain cards, up to the errors (their texts are HyperZebra's own) */
	static List<String[]> steps(List<String> lines) {
		List<String[]> out = new ArrayList<>();
		String at = "";
		for (int i = 0; i < lines.size(); i++) {
			String l = lines.get(i).strip();
			if (l.startsWith("# the errors")) break;
			if (l.isEmpty() || l.startsWith("#")) continue;
			int sp = l.indexOf(' ');
			String verb = l.substring(0, sp), rest = l.substring(sp + 1).strip(), by = "";
			if (verb.equals("case")) at = rest;
			if (verb.equals("near")) { by = rest.substring(0, rest.indexOf(' ')); rest = rest.substring(by.length() + 1); }
			out.add(new String[] {Integer.toString(i + 1), verb, rest, by, at});
		}
		return out;
	}
	/** Each do and show a handler of the stack's script: the export rewrites them with the rest */
	static String handlers(List<String> lines) {
		StringBuilder b = new StringBuilder();
		for (String[] s : steps(lines)) {
			if (!s[1].equals("do") && !s[1].equals("show") && !s[1].equals("near")) continue;
			b.append("\n\non hzCheck").append(s[0]).append("\n  global gOut, gLog, gSteps, gValue, gSaw, gTimes, gHeld\n  ");
			b.append(s[1].equals("do") ? s[2] : "put " + (s[2].contains(" is ") ? "(" + s[2] + ")"
				: s[2].replaceFirst("^the (fill|stroke|opacity) of (.*)$", "hzTweenGet(the long id of $2, \"$1\")")) + " into gOut").append("\nend hzCheck").append(s[0]);
		}
		return b.toString();
	}
	/** The steps as a script of OpenXTalk's (-ui mode): the output of play, line for line, into the log */
	static String driver(List<String> lines, String stack, String log) { return driver(lines, stack, log, true); }
	/** The same; curves: the tweens' curves logged first (a stack with tweens) */
	static String driver(List<String> lines, String stack, String log, boolean curves) {
		StringBuilder b = new StringBuilder("script \"hzTweenCheck\"\nlocal sFrom, sTicks\non startup\n  global gOut\n  try\n    go stack \"" + stack + "\"\n"
			+ "    wait 200 milliseconds with messages\n");
		if (curves) for (Easing e : Easing.values())
			b.append("    repeat with k = 0 to 40\n      hzLog \"CURVE NEAR 0.000001 | ").append(e.word).append(" \" & k & \" | \" & value(\"hzTweenCurve(\" & quote & \"").append(e.word)
				.append("\" & quote & \",\" & k / 40 & \")\", this stack)\n    end repeat\n");
		for (String[] s : steps(lines)) {
			switch (s[1]) {
				case "card": b.append("    go card \"").append(s[2]).append("\"\n    hzBegin\n"); break;
				case "case": b.append("    hzTo \"clean\"\n"); if (!s[2].equals("clean")) b.append("    hzTo \"putBack\"\n    hzBegin\n    hzTo \"").append(s[2]).append("\"\n"); break;
				case "send": b.append("    hzTo \"").append(s[2]).append("\"\n"); break;
				case "ticks": b.append("    hzTicks ").append(s[2]).append('\n'); break;
				case "do": b.append("    hzTo \"hzCheck").append(s[0]).append("\"\n    wait 5 milliseconds with messages\n"); break;
				default: {
					String label = s[0] + (s[3].isEmpty() ? " SHOW" : " NEAR " + s[3]) + " | " + s[4] + ": " + s[2].replace("\"", "\" & quote & \"") + " | ";
					b.append("    put empty into gOut\n    hzTo \"hzCheck").append(s[0]).append("\"\n    replace return with \" / \" in gOut\n    hzLog \"").append(label).append("\" & gOut\n");
				}
			}
		}
		return b.append("    hzLog \"END\"\n  catch tError\n    hzLog \"ERROR \" & tError\n  end try\n  quit 0\nend startup\n"
			+ "on hzBegin\n  put the milliseconds into sFrom\n  put 0 into sTicks\nend hzBegin\n"
			+ "on hzTo pHandler\n  try\n    send pHandler to this card\n  catch tError\n    hzLog \"ERROR \" & pHandler & \": \" & tError\n  end try\nend hzTo\n"
			+ "on hzTicks pCount\n  add pCount to sTicks\n  put sFrom + sTicks * 1000 / 60 - the milliseconds into tLeft\n  wait max(0, tLeft) milliseconds with messages\nend hzTicks\n"
			+ "on errorDialog pError\n  hzLog \"ERROR dialog \" & pError\nend errorDialog\n"
			+ "on hzLog pText\n  put pText & return after URL \"file:" + log + "\"\nend hzLog").toString();
	}

	/** The values as both can write them: colours as red,green,blue; the tweens without their objects' ids */
	static List<String> asOxt(List<String> lines) {
		List<String> out = new ArrayList<>();
		for (String l : values(lines)) {
			String[] p = l.split(" \\| ", 3);
			if (p.length == 3 && !p[0].startsWith("CURVE")) {
				if (p[1].contains("gErr") || p[1].startsWith("clean:")) break; // (from the errors on: HyperZebra's alone)
				java.util.regex.Matcher m = java.util.regex.Pattern.compile("#([0-9A-F]{2})?([0-9A-F]{2})([0-9A-F]{2})([0-9A-F]{2})\\b").matcher(p[2]);
				String v = m.replaceAll(x -> Integer.parseInt(x.group(2), 16) + "," + Integer.parseInt(x.group(3), 16) + "," + Integer.parseInt(x.group(4), 16));
				if (p[1].endsWith(": the tweens")) v = v.replaceAll("([^,/]*,[^,/]*),[^/]*", "$1");
				l = p[0] + " | " + p[1] + " | " + v;
			} else if (p.length < 3 && !l.equals("END") && (l.contains("gErr") || l.contains("| clean:"))) break;
			if (!l.equals("END")) out.add(l);
		}
		out.add("END");
		return out;
	}

	// ------------------------------------------------------------------------------------------------ the two side by side

	static List<String> values(List<String> lines) {
		List<String> out = new ArrayList<>();
		for (String l : lines) if (l.contains(" SHOW | ") || l.contains(" NEAR ") || l.equals("END")) out.add(l);
		return out;
	}
	/** What differs between HyperZebra's output and the other's */
	static List<String> compare(List<String> hz, List<String> other) {
		List<String> a = values(hz), b = values(other), bad = new ArrayList<>();
		if (a.size() != b.size()) bad.add("HyperZebra has " + a.size() + " values, the other " + b.size());
		for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
			String[] x = a.get(i).split(" \\| ", 3), y = b.get(i).split(" \\| ", 3);
			boolean same = x.length == y.length && x[0].equals(y[0]) && (x.length < 2 || x[1].equals(y[1]));
			if (same && x.length == 3) same = x[0].contains(" NEAR ") ? near(x[2], y[2], Double.parseDouble(x[0].substring(x[0].lastIndexOf(' ') + 1))) : x[2].equals(y[2]);
			if (!same) bad.add("HyperZebra " + a.get(i) + "\n     other " + b.get(i));
		}
		return bad;
	}
	private static boolean near(String a, String b, double by) {
		String[] x = a.split(","), y = b.split(",");
		if (x.length != y.length) return false;
		try { for (int i = 0; i < x.length; i++) if (Math.abs(Double.parseDouble(x[i]) - Double.parseDouble(y[i])) > by) return false; }
		catch (NumberFormatException e) { return false; }
		return true;
	}
}
