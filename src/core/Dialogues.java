import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Dialogues (DIALOGUE-SPEC-ja.md): {@code start dialogue "Gate"} plays the lines {@link DialogueScript} read — talk, choices
 * and HyperZebraTalk — in the author's panel, one dialogue at a time. The handler that starts it ends; the dialogue goes on by
 * itself, so the game loop, the walkers and the sounds go on behind it, also during its {@code ! wait}.
 * <p>
 * A dialogue is the number of its step and its variables. Its steps run on the script thread, as many as there are until one
 * has to wait: for the player (a line of talk, a choice), or for time or a condition ({@code ! wait}). {@link #poll} (from
 * GameLoop.poll) looks whether that is over, on the game clock ({@link GameClock}: still while the game is paused or the card
 * edited).
 * <p>
 * While its window shows, a click on the card, ok, cancel and the directions are the dialogue's (§3.5): {@link #takes} keeps
 * the click's messages, {@link #takesKey} the keys', and {@link InputActions} says the actions are not held, until they were
 * let go after the window went.
 * <p>
 * The dialogueAuto goes on by itself so many seconds after a line and its voice, the dialogueSkip goes through the lines read
 * before (SaveData keeps which, whatever the slot), the dialogueLog has the lines shown. They are the player's choices: they
 * stay from one dialogue to the next, until the stack closes.
 */
final class Dialogues {
	private Dialogues() {}

	/** The panel a dialogue is shown in when it is not said where, and how many choice buttons it may have */
	static final String PANEL = "Dialogue";
	static final int CHOICES = 8;
	/** Between two looks */
	private static final long PERIOD = 16_000_000L;

	/** hz run and hz test: a line shows all at once and a wait is an ordinary one, so that a script can go through it line by
	 *  line (§5) */
	static volatile boolean atOnce;

	/** The one that is going on */
	private static volatile Dialogues now;

	private enum State { STARTING, GOING, TALK, CHOOSING, WAITING }

	private DialogueScript script;
	/** The object whose script has it, and that script (the object, or its behavior's) */
	private OObject me, code;
	private MemoryData mem;
	private boolean first;
	private int step;
	private volatile State state = State.STARTING;
	/** Where it is shown */
	private String panelName = PANEL;
	private OField field;
	private volatile Window window;
	/** The window shows: the input is the dialogue's */
	private volatile boolean up;
	/** The card it is shown on */
	private OCard card;
	/** The line shown: the speaker and the text in ruby notation; all its characters are out */
	private String who, says;
	private boolean settled;
	/** Its speaker as written and the face, for the Face button; what it is kept as once read */
	private String speaker = "", expression = "", print;
	/** Its voice was started; when it was all out, when the voice was heard last and, for a line shown at once, by when it
	 *  would have come out (on the game clock: the dialogueAuto) */
	private boolean voiced;
	private long settledAt, heardAt, readBy;
	/** The choices shown, and the one pointed at (-1: none can be chosen) */
	private List<Option> options = List.of();
	private int pointed = -1;
	/** ! wait: until this time of the game clock, or a condition (until: when it is worked out next) */
	private long until;
	private String condition;
	private boolean whileTrue;
	/** The repeats it is in, by their step */
	private final HashMap<Integer, Loop> loops = new HashMap<>();
	/** Its steps are running; one of its own lines asked to go on; another dialogue follows (=>); it came to its end */
	private boolean busy, pending, again, over;
	private volatile boolean queued;
	/** Counts what was shown, so that a press meant for a line does not choose */
	private volatile int serial;

	private record Option(DialogueScript.Choice choice, String text, String shown, boolean enabled) { }

	// ================================================================== auto, skip, log (§3.5)

	/** the dialogueAuto: seconds after which a line goes on by itself (below 0: the player goes on) */
	private static volatile double auto = -1;
	/** the dialogueSkip: the lines read before go by, each seen for a moment */
	private static volatile boolean skip;
	private static final long SKIP_NANOS = 50_000_000L;
	/** the dialogueLog: the lines shown, in ruby notation, the oldest first */
	private static final java.util.ArrayDeque<String> log = new java.util.ArrayDeque<>();
	private static final int LOG_LINES = 200;
	/** The sound channel of the voices */
	static final String VOICE = "Voice";

	/** the dialogueAuto, the dialogueSkip, the dialogueLog (null: another name) */
	static String property(String name) {
		switch (name) {
			case "dialogueauto": return auto < 0 ? "" : ONode3D.num(auto);
			case "dialogueskip": SaveData.keepRead(); return Boolean.toString(skip);
			case "dialoguelog": synchronized (log) { return String.join("\n", log); }
			default: return null;
		}
	}
	static void set(String name, String value) throws xTalkException {
		String v = value.strip();
		switch (name) {
			case "dialogueauto": {
				double seconds = -1;
				if (!v.isEmpty()) try { seconds = Double.parseDouble(v); } catch (NumberFormatException e) { seconds = Double.NaN; }
				if (!v.isEmpty() && !(seconds >= 0 && seconds < 1e6)) throw new xTalkException("dialogueAuto is a number of seconds, or empty: {0}", v);
				auto = seconds;
				break;
			}
			case "dialogueskip":
				if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) throw new xTalkException("dialogueSkip is true or false: {0}", v);
				SaveData.keepRead();
				skip = v.equalsIgnoreCase("true");
				break;
			default:
				synchronized (log) { log.clear(); if (!value.isEmpty()) for (String line : value.split("\r\n|\r|\n", -1)) logged(line); }
		}
	}
	private static void logged(String line) { log.addLast(line); while (log.size() > LOG_LINES) log.removeFirst(); }
	/** A line shown: name: text, in one line */
	private static void log(String who, String says) {
		StringBuilder b = new StringBuilder(who.isEmpty() ? "" : who + ": ");
		for (String part : says.split("\n")) {
			String p = part.strip();
			// (words of letters need a space where the line broke, Japanese does not)
			if (b.length() > 0 && !p.isEmpty() && b.charAt(b.length() - 1) < 0x2E80 && b.charAt(b.length() - 1) != ' ') b.append(' ');
			b.append(p);
		}
		synchronized (log) { logged(b.toString()); }
	}

	// ---- [once]: kept in the slot of the save data in use, under this name (§7)

	private static final String ONCE = "dialogueOnce";
	private static String seen() throws xTalkException { return SaveData.function("savedvalue", new String[] {ONCE}); }
	private String mark(DialogueScript.Row r) {
		StringBuilder b = new StringBuilder();
		int guard = 0;
		for (OObject o = me; o != null && guard < 8; o = o.ownerObject(), guard++) {
			b.append(o instanceof OStack ? "stack" : o.objectType + " " + o.id).append('/');
			if (o instanceof OStack || o instanceof OCardBase) break;
		}
		return DialogueScript.print(b + script.mark(r));
	}
	/** Whether a line or a choice with [once] was had already */
	private boolean had(DialogueScript.Row r) throws xTalkException { return r.once && seen().contains(mark(r)); }
	private void have(DialogueScript.Row r) throws xTalkException {
		if (!r.once) return;
		String all = seen(), mark = mark(r);
		if (!all.contains(mark)) SaveData.setValue(ONCE, all.isEmpty() ? mark : all + " " + mark);
	}

	// ---- [voice …]

	private void speak(int line, String expression) throws xTalkException {
		String name = value(line, expression).strip();
		if (name.isEmpty() || now != this) return;
		String problem = SoundChannels.play(HZ.stack(), SoundChannels.of(VOICE), name, List.of(new SoundChannels.Written(new String[] {"", "", "", "", "", ""}, 120, 100)), SoundChannels.NO_FADE);
		voiced = problem.isEmpty();
		if (!voiced) TalkWarnings.voiceFailed(code, line, name);
	}
	private boolean speaking() {
		if (!voiced) return false;
		try { return !SoundChannels.sound(SoundChannels.of(VOICE)).equals("done"); } catch (xTalkException e) { return false; }
	}
	/** The line is left: its voice stops */
	private void hush() {
		if (!voiced) return;
		voiced = false;
		try { SoundChannels.stop(SoundChannels.of(VOICE), 0.05); } catch (xTalkException e) { }
	}

	// ================================================================== the words

	/** the currentDialogue: its name, or empty */
	static String current() { Dialogues d = now; return d == null ? "" : d.script.name; }
	static boolean none() { return now == null; }
	/** The one that goes on: the object whose script has it and its first line there; null: none (the Dialogue Flow window) */
	static Object[] here() { Dialogues d = now; return d == null ? null : new Object[] {d.code, d.script.first}; }

	/** What the IDE shows of it while the game runs (Running Objects): {name, value} each, its variables after the empty row.
	 *  Read on the script thread. Empty: none goes on */
	static List<String[]> state() {
		Dialogues d = now;
		ArrayList<String[]> out = new ArrayList<>();
		if (d == null) return out;
		List<DialogueScript.Step> steps = d.script.steps();
		int line = d.state == State.STARTING || steps.isEmpty() ? d.script.first : d.step < steps.size() ? steps.get(Math.max(0, d.step)).line : d.script.last;
		String written = line < d.script.code.source.size() && d.script.code.source.get(line) != null ? d.script.code.source.get(line).strip() : "";
		out.add(new String[] {"dialogue", d.script.name});
		out.add(new String[] {"script", d.me == null ? "" : d.me.getShortName()});
		out.add(new String[] {"line", (line + 1) + ": " + written});
		out.add(new String[] {"state", switch (d.state) {
			case STARTING -> "starting";
			case GOING -> "running";
			case TALK -> d.settled ? "waiting for a press" : "showing the text";
			case CHOOSING -> "choosing";
			case WAITING -> d.condition != null ? "waiting" : String.format(Locale.ROOT, "waiting (%.1f s)", Math.max(0, d.until - GameClock.now()) / 1e9);
		}});
		MemoryData m = d.mem;
		if (m != null) synchronized (m) {
			for (int i = 0; i < m.nameList.size(); i++) if (!m.nameList.get(i).equals("it")) out.add(new String[] {m.nameList.get(i), String.valueOf(m.valueList.get(i))});
		}
		return out;
	}
	/** How many rows of {@link #state} come before the variables */
	static final int STATE_ROWS = 4;
	/** One of its variables set from the IDE, between two steps (on the script thread) */
	static void setVariable(String name, String value) {
		Dialogues d = now;
		MemoryData m = d == null ? null : d.mem;
		if (m == null) return;
		for (int i = 0; i < m.nameList.size(); i++) if (m.nameList.get(i).equalsIgnoreCase(name)) { m.valueList.set(i, value); return; }
	}

	/** What its window says now, for a screen reader: the line with its speaker, and the choices with their numbers; null:
	 *  there is no window */
	static String[] spoken() {
		Dialogues d = now;
		if (d == null || !d.up || d.says == null) return null;
		StringBuilder choices = new StringBuilder();
		int n = 0;
		for (Option o : d.options) choices.append(choices.length() > 0 ? ", " : "").append(++n).append(": ").append(DialogueScript.plain(o.shown));
		String who = d.who == null ? "" : DialogueScript.plain(d.who);
		return new String[] {(who.isEmpty() ? "" : who + ": ") + DialogueScript.plain(d.says), choices.toString()};
	}

	private record Found(OObject me, OObject code, DialogueScript script) { }

	/** The dialogue along the message path from an object, then the current card's, then the stacks in use */
	private static Found find(String name, OObject from) {
		OStack st = HZ.stack();
		for (OObject start : new OObject[] {from, st == null ? null : st.curCard}) {
			int guard = 0;
			for (OObject o = start; o != null && guard < 64; o = TTalk.nextInPath(o), guard++) { Found f = in(o, name); if (f != null) return f; }
		}
		if (st != null && st.usingStacks != null) for (OStack u : st.usingStacks) { Found f = in(u, name); if (f != null) return f; }
		return null;
	}
	private static Found in(OObject o, String name) {
		if (o == null) return null;
		for (OObject code : new OObject[] {o, TTalk.behaviorCode(o)}) {
			if (code == null) continue;
			for (DialogueScript d : TTalk.dialogues(code)) if (d.name.equalsIgnoreCase(name)) return new Found(o, code, d);
		}
		return null;
	}

	/** start dialogue: it starts once the handlers that run now have ended; the one before ends */
	static void start(DialogueWords.Request r, OObject from) throws xTalkException {
		Found f = found(r.name(), from);
		Dialogues d = new Dialogues(), old = now;
		d.takeUp(f, r.values());
		d.place(r);
		if (old != null) {
			if (old.window != null) {
				if (d.field == old.field && d.panelName.equalsIgnoreCase(old.panelName)) { d.window = old.window; d.up = old.up; d.card = old.card; }
				else old.away();
			}
			old.window = null;
			old.hush();
		}
		now = d;
		d.post(d::begin);
	}
	private void place(DialogueWords.Request r) {
		if (r.panel() != null) { panelName = r.panel(); field = null; }
		if (r.field() != null) field = r.field();
	}
	private static Found found(String name, OObject from) throws xTalkException {
		Found f = find(name, from);
		if (f == null) throw new xTalkException("There is no dialogue named {0}", name);
		f.script.steps();
		if (!f.script.problems.isEmpty()) {
			DialogueScript.Problem p = f.script.problems.get(0);
			throw new xTalkException("The dialogue {0} cannot be read at line {1}: {2}", f.script.name, p.line() + 1, p.error().getMessage());
		}
		return f;
	}
	private void takeUp(Found f, List<String> values) throws xTalkException {
		script = f.script; me = f.me; code = f.code;
		MemoryData m = TTalk.newMemory();
		for (int i = 0; i < script.parameters.length; i++) TTalk.setVariable(m, script.parameters[i], i < values.size() ? values.get(i) : "");
		m.message = "dialogue";
		m.params = values.toArray(new String[0]);
		mem = m;
		first = true;
		step = 0;
		loops.clear();
	}

	/** stop dialogue: no dialogueDone */
	static void stop() { Dialogues d = now; if (d != null) d.end(); }

	/** advance dialogue: what ok does; with a choice: that one, by its number among those shown or its words */
	static void advance(String choice) throws xTalkException {
		Dialogues d = now;
		if (d == null) return;
		if (choice == null) { d.press(); return; }
		if (d.busy) return;
		if (d.state == State.STARTING) d.go();
		if (now == d && d.state == State.TALK && !d.settled) d.press();
		if (now != d || d.state != State.CHOOSING) throw new xTalkException("There is nothing to choose now");
		int at = -1;
		for (int i = 0; i < d.options.size() && at < 0; i++) if (d.options.get(i).text.equalsIgnoreCase(choice) || d.options.get(i).shown.equalsIgnoreCase(choice)) at = i;
		if (at < 0) try { at = (int) Math.round(Double.parseDouble(choice)) - 1; } catch (NumberFormatException e) { }
		if (at < 0 || at >= d.options.size()) throw new xTalkException("There is no choice {0}", choice);
		if (!d.options.get(at).enabled) throw new xTalkException("The choice {0} cannot be chosen now", d.options.get(at).text);
		d.pick(at);
	}

	// ================================================================== the steps

	/** Runs it on from its step until it waits for something; on the script thread */
	private void go() throws xTalkException { work(this::steps); }
	/** Its start, unless an advance dialogue in the handler that started it was before it: its line is not said again */
	private void begin() throws xTalkException { if (state == State.STARTING) go(); }
	private void work(TTalk.DialogueWork what) throws xTalkException {
		if (busy || now != this) return;
		TTalk talk = TTalk.talk;
		if (talk == null) return;
		busy = true;
		try {
			do {
				again = false;
				boolean f = first;
				first = false;
				talk.inDialogue(me, code, script.name, mem, f, what);
				what = this::steps;
			} while (again && now == this);
		}
		catch (xTalkException e) { end(); throw e; } // (the error was shown)
		finally { busy = false; }
		if (now == this && over) {
			String name = script.name;
			end();
			talk.ReceiveMessage("dialogueDone", new String[] {name}, me, me, null);
			return;
		}
		if (pending) { pending = false; if (now == this) press(); }
	}

	private void steps() throws xTalkException {
		if (state == State.WAITING) { if (!waited()) return; step++; }
		state = State.GOING;
		List<DialogueScript.Step> all = script.steps();
		while (now == this && !again && follow()) {
			if (TTalk.stop) throw new xTalkException("user abort.");
			if (step >= all.size()) { over = true; return; }
			DialogueScript.Step s = all.get(step);
			switch (s.op) {
				case GO: step = s.to; break;
				case UNLESS: step = isTrue(s.line, s.text, "if") ? step + 1 : s.to; break;
				case LOOP: step = round(s) ? step + 1 : s.to; break;
				case RUN: run(s); break;
				case WAIT: if (waits(s)) return; break;
				case START: follow(request(s)); break;
				case JUMP: follow(jump(s)); break;
				case CHOOSE: if (choose(s)) return; if (now == this) step = s.to; break;
				case SAY: if (say(s)) return; break;
			}
		}
	}

	private void run(DialogueScript.Step s) throws xTalkException {
		ArrayList<String> lines = script.code;
		if (s.text != null) { // (what a one-line if does: alone on its line)
			DialogueScript.Lines one = new DialogueScript.Lines(script.code.source);
			one.set(s.line, s.text);
			lines = one;
		}
		Result r = TTalk.talk.doScriptLines(me, me, "dialogue", lines, s.line, s.last, mem, mem.params, 0);
		if (now != this) return;
		switch (r.ret) {
			case 0: step++; break;
			case 4: step = s.loop < 0 ? step + 1 : s.loop; break; // (next repeat)
			case 2: if (s.loop < 0) step++; else step = leave(s.loop); break; // (exit repeat)
			case -1: end(); break; // (exit to HyperCard, or an error that was shown)
			default: over = true; step = Integer.MAX_VALUE; break; // (exit dialogue, return)
		}
	}

	private ArrayList<String> source() { return (ArrayList<String>) script.code.source; }
	/** An error in a line of the dialogue: shown with the line, as a handler's; it ends there */
	private void fail(int line, xTalkException e) throws xTalkException { TTalk.talk.handleScriptError(e, me, source(), line, mem, 0); }

	private String value(int line, String expression) throws xTalkException {
		try { return TTalk.evaluateValueText(expression, mem, me, me); }
		catch (xTalkException e) { fail(line, e); return ""; }
	}
	private boolean isTrue(int line, String expression, String context) throws xTalkException {
		String v = value(line, expression);
		try { return TTalk.conditionIsTrue(v, context); }
		catch (xTalkException e) { fail(line, e); return false; }
	}
	private List<String> values(int line, DialogueScript.Words w) throws xTalkException {
		ArrayList<String> v = new ArrayList<>();
		if (w != null) for (String e : w.expressions) v.add(value(line, e));
		return v;
	}

	// ---- another dialogue after this one

	private TweenWords.Words words(int line, String statement) throws xTalkException {
		ArrayList<String> list = new ArrayList<>();
		ArrayList<TTalk.wordType> types = new ArrayList<>();
		TTalk.tokenize(TTalk.withoutComment(statement), list, types, mem, true);
		return new TweenWords.Words(list, types.toArray(new TTalk.wordType[0]), mem, me, me);
	}
	private DialogueWords.Request request(DialogueScript.Step s) throws xTalkException {
		try { return DialogueWords.request(words(s.line, s.text)); }
		catch (xTalkException e) { fail(s.line, e); return null; }
	}
	private DialogueWords.Request jump(DialogueScript.Step s) throws xTalkException {
		try {
			List<String> v = List.of();
			if (!s.row.with.isEmpty()) {
				TweenWords.Words w = words(s.line, "get " + s.row.with);
				v = DialogueWords.values(w, 1, w.size() - 1, w.depths());
			}
			return new DialogueWords.Request(s.row.code, v, null, null);
		}
		catch (xTalkException e) { fail(s.line, e); return null; }
	}
	/** On to another dialogue, in the same window unless it says another */
	private void follow(DialogueWords.Request r) throws xTalkException {
		int line = script.steps().get(step).line;
		Found f = null;
		if (r != null) try { f = found(r.name(), me); } catch (xTalkException e) { fail(line, e); }
		if (f == null) { end(); return; }
		String panel = panelName;
		OField in = field;
		takeUp(f, r.values());
		place(r);
		if (window != null && (in != field || !panel.equalsIgnoreCase(panelName))) { away(); window = null; }
		again = true;
	}

	// ---- repeat

	private static final class Loop {
		int left, at, end, by;
		String variable, condition;
		boolean whileTrue;
		java.util.Iterator<String> each;
	}
	/** Whether the repeat goes round (again) */
	private boolean round(DialogueScript.Step s) throws xTalkException {
		Loop l = loops.get(step);
		try {
			if (l == null) loops.put(step, l = loop(s));
			boolean on;
			if (l.condition != null) on = TTalk.conditionIsTrue(TTalk.evaluateValueText(l.condition, mem, me, me), l.whileTrue ? "repeat while" : "repeat until") == l.whileTrue;
			else if (l.each != null) { on = l.each.hasNext(); if (on) TTalk.setVariable(mem, l.variable, l.each.next()); }
			else if (l.variable != null) {
				on = l.by > 0 ? l.at <= l.end : l.at >= l.end;
				if (on) { TTalk.setVariable(mem, l.variable, Integer.toString(l.at)); l.at += l.by; }
			}
			else on = l.left < 0 || l.left-- > 0;
			if (!on) leave(step);
			return on;
		}
		catch (xTalkException e) { fail(s.line, e); leave(step); return false; }
	}
	private Loop loop(DialogueScript.Step s) throws xTalkException {
		TweenWords.Words w = words(s.line, s.text);
		Loop l = new Loop();
		int n = w.size();
		String one = w.at(1);
		if (n == 1 || one.equals("forever")) { l.left = -1; return l; }
		if (one.equals("while") || one.equals("until")) {
			l.whileTrue = one.equals("while");
			l.condition = afterWord(afterWord(TTalk.withoutComment(s.text)));
			return l;
		}
		if (one.equals("for") && w.at(2).equals("each")) {
			if (n < 7 || !TTalk.isEachChunkKind(w.at(3)) || !w.at(5).equals("in") && !w.at(5).equals("of")) throw new xTalkException("Cannot understand the arguments to repeat for each");
			l.variable = w.list().get(4);
			l.each = TTalk.eachChunks(w.at(3), w.value(6, n - 1)).iterator();
			return l;
		}
		if (one.equals("with")) {
			int to = -1;
			for (int k = 4; k < n && to < 0; k++) if (w.at(k).equals("to")) to = k;
			if (to < 5 || to + 1 >= n || !w.list().get(3).equals("=")) throw new xTalkException("Cannot understand the arguments to repeat with");
			boolean down = w.at(to - 1).equals("down");
			l.variable = w.list().get(2);
			l.by = down ? -1 : 1;
			l.at = whole(w.value(4, down ? to - 2 : to - 1));
			l.end = whole(w.value(to + 1, n - 1));
			return l;
		}
		int from = one.equals("for") ? 2 : 1, end = w.at(n - 1).equals("times") ? n - 2 : n - 1;
		String count = w.value(from, end).strip();
		try { l.left = count.isEmpty() ? 0 : Math.max(0, (int) Math.floor(Double.parseDouble(count))); }
		catch (NumberFormatException e) { throw new xTalkException("The repeat count is not a number: {0}", count); }
		return l;
	}
	private static int whole(String v) throws xTalkException {
		try { return v.isBlank() ? 0 : TTalk.wholeNumber(v); }
		catch (NumberFormatException e) { throw new xTalkException("repeat with requires integer bounds"); }
	}
	/** Out of a repeat (and those inside it); the step after it */
	private int leave(int loop) {
		int end = script.steps().get(loop).to;
		loops.keySet().removeIf(k -> k >= loop && k < end);
		return end;
	}
	/** The text after its first word */
	private static String afterWord(String text) {
		String t = text.strip();
		int i = 0;
		while (i < t.length() && !Character.isWhitespace(t.charAt(i))) i++;
		return t.substring(i).strip();
	}

	// ---- wait

	/** ! wait: whether it has to; its window goes meanwhile, so that what moves is seen */
	private boolean waits(DialogueScript.Step s) throws xTalkException {
		String rest = afterWord(TTalk.withoutComment(s.text)), lower = rest.toLowerCase(Locale.ROOT);
		boolean forThat = lower.startsWith("until ") || lower.startsWith("while ");
		// (the dialogueSkip: time goes by at once; what it waits for has to come all the same)
		if (skip && !forThat) { step++; return false; }
		if (atOnce) { run(s); return false; }
		try {
			condition = null;
			if (forThat) {
				condition = afterWord(rest);
				until = GameClock.now() + PERIOD;
				whileTrue = lower.startsWith("while ");
			}
			else {
				TweenWords.Words w = words(s.line, s.text);
				int from = w.at(1).equals("for") ? 2 : 1, last = w.size() - 1;
				double unit = TweenWords.unit(w.at(last));
				if (unit > 0) last--;
				else unit = 1 / 60.0;
				if (last < from) throw new xTalkException("Cannot understand wait");
				until = GameClock.now() + TTalk.waitNanos(w.value(from, last), unit * 1000);
			}
		}
		catch (xTalkException e) { fail(s.line, e); step++; return false; }
		if (waited()) { step++; return false; }
		state = State.WAITING;
		hide();
		return true;
	}
	private boolean waited() throws xTalkException {
		if (condition == null) return GameClock.now() >= until;
		return isTrue(script.steps().get(step).line, condition, whileTrue ? "wait while" : "wait until") != whileTrue;
	}

	// ---- a line of talk

	/** Whether it is shown (and waits for the player); not when its [if …] is not true */
	private boolean say(DialogueScript.Step s) throws xTalkException {
		if (s.row.condition != null && !isTrue(s.line, s.row.condition, "if") || had(s.row)) { step++; return false; }
		List<String> nameValues = values(s.line, s.row.name), textValues = values(s.line, s.words);
		String name = s.row.name == null ? "" : DialogueScript.plain(s.row.name.filled(nameValues));
		if (!findWindow(s.line)) return true;
		who = s.row.name == null ? "" : shown(s.row.name, nameValues);
		says = shown(s.words, textValues);
		speaker = name;
		expression = s.row.face;
		print = DialogueScript.print((s.row.name == null ? "" : s.row.name.key()) + ":" + s.words.key());
		if (skip && !SaveData.wasRead(print)) skip = false;
		log(who, says);
		have(s.row);
		hush();
		TTalk.talk.ReceiveMessage("dialogueLine", new String[] {name, s.row.face, DialogueScript.plain(says)}, me, me, null);
		if (now != this || !follow()) return true;
		if (window == null && !findWindow(s.line)) return true;
		state = State.TALK;
		settled = false;
		serial++;
		options = List.of();
		boolean all = atOnce || Reveals.instant || skip;
		window.line(who, says, !all);
		window.face(speaker, expression);
		show();
		readBy = all ? GameClock.now() + Reveals.nanos(window.text) : 0;
		heardAt = 0;
		if (s.row.voice != null && !skip) { speak(s.line, s.row.voice); if (now != this) return true; }
		if (all) settle();
		// (hz run, hz test: no time goes by in which it would be seen)
		if (atOnce && skip && now == this && state == State.TALK) { state = State.GOING; step++; return false; }
		return true;
	}

	/** A text as the player sees it, in ruby notation: the stack's translation (no rubies), or the text itself */
	private static String shown(DialogueScript.Words w, List<String> values) {
		String t = StackLanguages.translation(HZ.stack(), w.key());
		if (t == null) return w.filled(values);
		Object[] a = new Object[values.size() + 1];
		a[0] = "{0}";
		for (int i = 0; i < values.size(); i++) a[i + 1] = values.get(i);
		return Ruby.toNotation(values.isEmpty() ? t : International.format(t, a), null);
	}

	/** All its characters are out: the choices come when they are next, else the mark to go on */
	private void settle() throws xTalkException {
		if (state != State.TALK || settled) return;
		settled = true;
		settledAt = GameClock.now();
		SaveData.read(print);
		serial++;
		List<DialogueScript.Step> all = script.steps();
		int at = step + 1;
		for (int guard = 0; at < all.size() && all.get(at).op == DialogueScript.Op.GO && guard < all.size(); guard++) at = all.get(at).to;
		if (at < all.size() && all.get(at).op == DialogueScript.Op.CHOOSE) {
			int line = step;
			step = at;
			if (choose(all.get(at))) return;
			if (now != this) return;
			step = line;
		}
		window.next(true);
	}

	// ---- choices

	/** Shows the choices there are; false: none */
	private boolean choose(DialogueScript.Step s) throws xTalkException {
		ArrayList<Option> list = new ArrayList<>();
		for (DialogueScript.Choice c : s.choices) {
			DialogueScript.Row r = c.row;
			if (r.condition != null && !isTrue(r.line, r.condition, "if") || had(r)) continue;
			boolean enabled = r.enabled == null || isTrue(r.line, r.enabled, "if");
			List<String> v = values(r.line, r.text);
			list.add(new Option(c, DialogueScript.plain(r.text.filled(v)), DialogueScript.plain(shown(r.text, v)), enabled));
		}
		if (now != this) return false;
		if (list.isEmpty()) return false;
		if (!findWindow(s.line)) return true;
		if (window.panel == null) { fail(s.line, new xTalkException("A dialogue shown in a field cannot have choices")); return false; }
		for (int i = 0; i < list.size(); i++) if (i >= CHOICES || window.choices[i] == null) {
			fail(list.get(i).choice.row.line, i >= CHOICES ? new xTalkException("A choose shows {0} choices at most", CHOICES)
				: new xTalkException("The panel {0} has no button \"{1}\"", window.panel.name, "Choice " + (i + 1)));
			return false;
		}
		skip = false;
		options = list;
		pointed = -1;
		for (int i = 0; i < list.size() && pointed < 0; i++) if (list.get(i).enabled) pointed = i;
		state = State.CHOOSING;
		serial++;
		pointer = GameInput.mouseLocNow();
		window.next(false);
		window.options(list, pointed);
		show();
		return true;
	}
	private void point(int by) {
		if (pointed < 0) return;
		int i = pointed;
		do i = Math.floorMod(i + by, options.size()); while (!options.get(i).enabled);
		pointAt(i);
	}
	/** Where the mouse was as the choices came, and as it last pointed at one: a mouse that rests points at nothing (left where a
	 *  choice was clicked before, it had that one hilited again for who goes on with the keys or a controller) */
	private volatile String pointer = "";
	/** The choice the mouse is on, or -1 */
	private volatile int under = -1;
	/** Looked at as it comes on a choice and at each look while it is there (the player sends a panel's button no mouseWithin) */
	private void mouse() {
		int i = under;
		if (i < 0) return;
		String at = GameInput.mouseLocNow();
		if (at.equals(pointer)) return;
		pointer = at;
		int shownNow = serial;
		post(() -> { if (serial == shownNow) pointAt(i); });
	}
	private void pointAt(int i) {
		if (i == pointed || i < 0 || i >= options.size() || !options.get(i).enabled || window == null) return;
		pointed = i;
		window.point(i);
	}
	private void pick(int i) throws xTalkException {
		if (busy || state != State.CHOOSING || i < 0 || i >= options.size() || !options.get(i).enabled) return;
		Option o = options.get(i);
		state = State.GOING;
		options = List.of();
		serial++;
		if (window != null) window.options(List.of(), -1);
		hush();
		have(o.choice.row);
		if (now != this) return;
		TTalk.talk.ReceiveMessage("dialogueChoice", new String[] {Integer.toString(i + 1), o.text}, me, me, null);
		if (now != this) return;
		step = o.choice.to;
		go();
	}

	/** The player's ok or click: it stops the dialogueSkip first */
	private void ok() throws xTalkException { if (skip) skip = false; else press(); }

	/** ok, a click, advance dialogue */
	private void press() throws xTalkException {
		if (busy) { pending = true; return; }
		switch (state) {
			case STARTING: go(); break;
			case TALK:
				if (!settled) {
					if (window != null && Reveals.revealing(window.text)) Reveals.setShown(window.text, -1);
					work(this::settle);
				}
				else { hush(); step++; go(); }
				break;
			case CHOOSING: pick(pointed); break;
			default: break;
		}
	}

	// ================================================================== the window, the card

	/** The window on the card shown now; an error when there is none */
	private boolean findWindow(int line) throws xTalkException {
		OStack st = HZ.stack();
		card = st == null ? null : st.curCard;
		if (window != null && window.on(card)) return true;
		window = Window.of(card, panelName, field);
		if (window != null) return true;
		fail(line, field != null ? new xTalkException("The field of the dialogue is not on this card")
			: Window.panel(card, panelName) != null ? new xTalkException("The panel {0} has no field \"Text\"", panelName)
			: new xTalkException("There is no panel {0} for the dialogue on this card. Make one with Objects > New Dialogue Window", panelName));
		end();
		return false;
	}
	private void show() {
		if (window == null) return;
		window.show();
		if (!up) { resetKeys(); up = true; }
	}
	/** The window goes while the dialogue waits or ends; its input is the game's again once what is held was let go */
	private void hide() {
		if (window != null) window.hide();
		if (up) { up = false; InputActions.mute(); }
	}
	/** The window is emptied and put back as the author left it, hidden */
	private void away() {
		hide();
		if (window != null) window.clear();
	}
	private void end() {
		if (now == this) now = null;
		hush();
		away();
		window = null;
		over = false;
	}

	/** Before another card is shown (null: the stack goes): its texts are not kept with the card left */
	static void leave(OCard next) {
		Dialogues d = now;
		if (next == null) { skip = false; auto = -1; synchronized (log) { log.clear(); } }
		if (d == null) return;
		if (next == null) { d.end(); return; }
		if (d.window != null) d.away();
	}
	/** Another card is shown (GameLoop.poll) */
	static void visit() { Dialogues d = now; if (d != null && d.state != State.STARTING) d.post(d::go0); }
	private void go0() throws xTalkException { if (!busy) follow(); }

	/** It goes on on another card when its script is on that card's message path and the window is there too (§5), else it ends */
	private boolean follow() {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		if (card == null) { if (cd == null || !onPath(cd)) { end(); return false; } return true; }
		if (cd == card) return true;
		if (cd == null || !onPath(cd)) { end(); return false; }
		card = cd;
		if (window == null) return true;
		Window w = Window.of(cd, panelName, field);
		if (w == null) { end(); return false; }
		window = w;
		if (state == State.TALK || state == State.CHOOSING) {
			window.line(who == null ? "" : who, says == null ? "" : says, false);
			window.face(speaker, expression);
			if (state == State.CHOOSING) window.options(options, pointed);
			else if (settled) window.next(true);
			show();
		}
		return true;
	}
	/** Whether messages sent on the card come to the object whose script has the dialogue */
	private boolean onPath(OCard cd) {
		OStack st = cd.stack;
		if (me instanceof OStack) return me == st || st != null && st.usingStacks != null && st.usingStacks.contains(me);
		int guard = 0;
		for (OObject o = me; o != null && guard < 64; o = TTalk.nextInPath(o), guard++) {
			if (o instanceof OCard) return o == cd;
			if (o instanceof OBackground) return o == cd.bg;
		}
		return false;
	}

	/** The parts of the author's panel by their names (§3.4), or the one field */
	private static final class Window {
		final OPanel panel;
		final OField text, name;
		final OObject next;
		/** The speaker's face, and the icon the author left in it */
		final OButton face;
		private int faceIcon;
		private java.net.URI faceURI;
		final OButton[] choices = new OButton[CHOICES];
		/** The parts it shows and hides, and how the author left them */
		private final ArrayList<OObject> parts = new ArrayList<>();
		private final ArrayList<Boolean> seen = new ArrayList<>(), enabled = new ArrayList<>(), hilited = new ArrayList<>();
		private final ArrayList<String> labels = new ArrayList<>();
		private boolean cleared;

		private Window(OPanel panel, OField text) {
			this.panel = panel;
			OField n = null;
			OObject x = null;
			OButton look = null;
			if (panel != null) for (OObject o : panel.members()) {
				String k = o.name == null ? "" : o.name.strip().toLowerCase(Locale.ROOT);
				if (o instanceof OField f) {
					if (k.equals("text") && text == null) text = f;
					else if (k.equals("name") && n == null) n = f;
				}
				if (k.equals("next") && x == null) x = o;
				if (o instanceof OButton b && k.equals("face") && look == null) look = b;
				if (o instanceof OButton b && k.startsWith("choice ")) try {
					int i = Integer.parseInt(k.substring(7).strip()) - 1;
					if (i >= 0 && i < CHOICES && choices[i] == null) choices[i] = b;
				} catch (NumberFormatException e) { }
			}
			this.text = text;
			this.name = n;
			this.next = x;
			this.face = look;
			if (look != null) { faceIcon = look.icon; faceURI = look.iconURI; }
			if (panel == null) keep(text);
			keep(n);
			keep(x);
			keep(look);
			for (OButton b : choices) keep(b);
		}
		private void keep(OObject o) {
			if (o == null) return;
			parts.add(o);
			seen.add(o.getVisible());
			OButton b = o instanceof OButton k ? k : null;
			enabled.add(b == null || b.enabled);
			hilited.add(b != null && b.getHilite());
			labels.add(b == null || b.label == null ? "" : b.label);
		}
		static OPanel panel(OCard cd, String name) {
			if (cd == null) return null;
			OPanel p = cd.panelNamed(name);
			return p != null || cd.bg == null ? p : cd.bg.panelNamed(name);
		}
		/** Null: the card has no such window */
		static Window of(OCard cd, String panelName, OField field) {
			if (cd == null) return null;
			if (field != null) return field.parent == cd || field.parent == cd.bg ? new Window(null, field) : null;
			OPanel p = panel(cd, panelName);
			Window w = p == null ? null : new Window(p, null);
			return w == null || w.text == null ? null : w;
		}
		boolean on(OCard cd) {
			if (cd == null) return false;
			OObject o = panel != null ? panel.owner : text.parent;
			return (o == cd || o == cd.bg) && (panel == null || panel.owner.panelList.contains(panel)) && text.parent != null;
		}
		boolean isChoice(OObject o) { for (OButton b : choices) if (b != null && b == o) return true; return false; }

		private static void put(OField f, String notation) {
			Object[] t = Ruby.fromNotation(notation);
			@SuppressWarnings("unchecked") ArrayList<Ruby> r = (ArrayList<Ruby>) t[1];
			if (f.getText().equals(t[0]) && !Ruby.any(r) && !Ruby.any(f.rubiesNow())) return;
			f.setTextWithRubies((String) t[0], r);
		}
		private static void visible(OObject o, boolean v) { if (o != null && o.getVisible() != v) o.setVisible(v); }

		void line(String who, String says, boolean reveal) {
			cleared = false;
			next(false);
			options(List.of(), -1);
			if (name != null) { if (!who.isEmpty()) put(name, who); visible(name, !who.isEmpty()); }
			if (reveal) Reveals.hold(text);
			put(text, says);
			if (reveal) Reveals.reveal(text, 0, 0); // (its own revealSpeed, revealPause, revealSound)
			else Reveals.setShown(text, -1);
		}
		void next(boolean v) { visible(next, v); }
		/** The icon named "name face", else "name"; without one the button is hidden */
		void face(String who, String how) {
			if (face == null) return;
			int id = 0;
			Rsrc rsrc = HZ.stack() == null ? null : HZ.stack().rsrc;
			if (rsrc != null && !who.isEmpty()) {
				if (!how.isEmpty()) id = rsrc.getRsrcIdAll(who + " " + how, "ICON");
				if (id == 0) id = rsrc.getRsrcIdAll(who, "ICON");
			}
			if (id != 0 && (face.icon != id || face.iconURI != null)) face.setIcon(id);
			visible(face, id != 0);
		}
		void options(List<Option> list, int pointed) {
			cleared = false;
			for (int i = 0; i < choices.length; i++) {
				OButton b = choices[i];
				if (b == null) continue;
				if (i < list.size()) {
					Option o = list.get(i);
					b.setLabel(o.shown);
					if (b.enabled != o.enabled) b.setEnabled(o.enabled);
					if (b.getHilite() != (i == pointed)) b.setHilite(i == pointed);
				}
				visible(b, i < list.size());
			}
		}
		void point(int i) { for (int k = 0; k < choices.length; k++) if (choices[k] != null && choices[k].getHilite() != (k == i)) choices[k].setHilite(k == i); }
		void show() { if (panel != null) visible(panel, true); else visible(text, true); }
		void hide() { if (panel != null) visible(panel, false); }
		void clear() {
			if (cleared) return;
			cleared = true;
			Reveals.setShown(text, -1);
			put(text, "");
			if (name != null) put(name, "");
			if (face != null && (face.icon != faceIcon || face.iconURI != faceURI)) { if (faceURI != null) face.setIconURI(faceURI); else face.setIcon(faceIcon); }
			for (int i = 0; i < parts.size(); i++) {
				OObject o = parts.get(i);
				if (o instanceof OButton b) {
					if (!labels.get(i).equals(b.label == null ? "" : b.label)) b.setLabel(labels.get(i));
					if (b.enabled != enabled.get(i)) b.setEnabled(enabled.get(i));
					if (b.getHilite() != hilited.get(i)) b.setHilite(hilited.get(i));
				}
				visible(o, seen.get(i));
			}
		}
	}

	// ================================================================== time

	/** The line goes on by itself: the dialogueSkip after a moment, the dialogueAuto after its seconds */
	private void byItself() {
		long t = GameClock.now();
		boolean due;
		if (skip) due = !settled || t - settledAt >= SKIP_NANOS;
		else {
			if (auto < 0 || !settled) return;
			if (speaking()) heardAt = t;
			due = t - Math.max(settledAt, Math.max(heardAt, readBy)) >= (long) (auto * 1e9);
		}
		if (!due) return;
		int shownNow = serial;
		post(() -> { if (serial == shownNow && state == State.TALK) press(); });
	}

	/** What is due: a line all out, a wait over, the player's ok; how long until the next look (nanos), or -1 when none goes on */
	static long poll() {
		Dialogues d = now;
		if (d == null) return -1;
		if (GameClock.stopped()) return 50_000_000L; // (edited or paused: look whether it goes on)
		switch (d.state) {
			case TALK: {
				input();
				Window w = d.window;
				if (!d.settled && !d.queued && (w == null || !Reveals.revealing(w.text))) d.post(() -> d.work(d::settle));
				else if (!d.queued && !atOnce && (skip || auto >= 0)) d.byItself();
				break;
			}
			case CHOOSING: input(); d.mouse(); break;
			case WAITING: {
				// (a condition is worked out every 16 ms, not at each look: a message that waits keeps the loop from sleeping)
				if (skip && d.condition == null) d.until = GameClock.now();
				long left = d.until - GameClock.now();
				if (left > 0) return left;
				if (d.condition != null) d.until = GameClock.now() + PERIOD;
				if (!d.queued) d.post(d::go);
				break;
			}
			case STARTING: if (!d.queued) d.post(d::begin); break; // (it was started while the game was paused)
			default: break;
		}
		return PERIOD;
	}
	/** Something for the script thread, after the messages that wait; kept when an error throws those away */
	private void post(TTalk.DialogueWork what) {
		queued = true;
		TTalk.runOnScriptThread(() -> {
			queued = false;
			if (now != this) return;
			if (GameClock.stopped()) return; // (poll asks again when it goes on)
			try { what.run(); }
			catch (xTalkException e) { /* (it was shown) */ }
		}, true);
	}

	// ================================================================== the player's input (§3.5)

	/** The window shows: ok, cancel and the directions are the dialogue's */
	static boolean holds() { Dialogues d = now; return d != null && d.up; }

	/** What it looks at: these actions, then the digits 1 to 8; what of them was held at the last look */
	private static final String[] ACTIONS = {"ok", "up", "left", "down", "right", "cancel"};
	private static final int DIGITS = ACTIONS.length;
	private static boolean[] before = new boolean[DIGITS + CHOICES];
	private static boolean[] heldNow() {
		boolean[] h = new boolean[DIGITS + CHOICES];
		OStack st = HZ.stack();
		boolean keys = TTalk.openField == null; // (the keys are for the field being typed in)
		for (int i = 0; i < DIGITS; i++) h[i] = InputActions.heldNow(st, ACTIONS[i], keys);
		if (keys) for (int i = 0; i < CHOICES; i++) h[DIGITS + i] = InputActions.keyNow((char) ('1' + i));
		return h;
	}
	/** What is held as the window comes is not for it (the key that started the dialogue) */
	private static void resetKeys() { boolean[] h = heldNow(); synchronized (Dialogues.class) { before = h; } }

	/** Looks at the keys, the controllers and the touch controls: whether something was pressed for the dialogue. Called at each
	 *  look (poll) and when a key goes down (GameInput.noteKeys) */
	static boolean input() {
		Dialogues d = now;
		if (d == null || !d.up) return false;
		boolean[] h = heldNow(), was;
		synchronized (Dialogues.class) { was = before; before = h; }
		boolean any = false;
		for (int i = 0; i < h.length; i++) if (h[i] && !was[i]) any |= d.act(i);
		return any;
	}
	/** One of the actions or a digit (by its place in heldNow) for what is shown now. Choices may stand under or beside one
	 *  another: left and up go to the one before */
	private boolean act(int what) {
		if (GameClock.stopped()) return false;
		int shownNow = serial;
		boolean choosing = state == State.CHOOSING;
		if (what > 0 && !choosing) return false;
		post(() -> {
			if (serial != shownNow) return; // (something else is shown by now)
			switch (what) {
				case 0: ok(); break;
				case 1: case 2: point(-1); break;
				case 3: case 4: point(1); break;
				case 5: for (int i = 0; i < options.size(); i++) if (options.get(i).choice.row.cancel && options.get(i).enabled) { pick(i); break; } break;
				default: pick(what - DIGITS); break;
			}
		});
		return true;
	}

	/** A key typed on the card: whether it is the dialogue's, then no keyDown is sent for it */
	static boolean takesKey(String key, OObject target) {
		if (now == null && !InputActions.muting()) return false;
		if (key == null || key.length() != 1 || target instanceof OField) return false;
		int place = InputActions.keyPlace(key.charAt(0));
		if (place < 0) return false;
		String action = InputActions.dialogueAction(HZ.stack(), place);
		if (!holds()) return action != null && InputActions.muted(action); // (still held since the dialogue ended)
		Dialogues d = now;
		int digit = key.charAt(0) - '1';
		boolean number = digit >= 0 && digit < CHOICES && d != null && d.state == State.CHOOSING;
		if (d == null || action == null && !number) return false;
		if (!input() && !InputActions.keyNow(place)) { // (typed by a script: no key is down)
			if (number) d.act(DIGITS + digit);
			else for (int i = 0; i < DIGITS; i++) if (ACTIONS[i].equals(action)) d.act(i);
		}
		return true;
	}

	/** The button went down on something of the dialogue's */
	private static boolean pressed;

	/** Whether a click anywhere is the dialogue's now */
	static boolean takesClicks() { Dialogues d = now; return d != null && d.up && !GameClock.stopped() && d.window != null; }

	/** A message of the mouse to an object: whether it is the dialogue's. Buttons get theirs, but for the dialogue's own */
	static boolean takes(String message, OObject o) {
		Dialogues d = now;
		if (d == null && !pressed || message == null || !message.regionMatches(true, 0, "mouse", 0, 5)) return false;
		boolean ours = d != null && d.up && !GameClock.stopped() && d.window != null
			&& (!(o instanceof OButton) || o == d.window.next || o == d.window.face || d.window.isChoice(o));
		switch (message.toLowerCase(Locale.ROOT)) {
			case "mousedown": return pressed = ours;
			case "mousestilldown": return pressed;
			case "mouserelease": { boolean p = pressed; pressed = false; return p; }
			case "mouseup": case "mousedoubleclick": {
				// (the second click of two quick ones sends no mouseDown)
				boolean take = pressed || ours && message.equalsIgnoreCase("mouseDoubleClick");
				pressed = false;
				if (take && ours) try { d.clicked(o); } catch (xTalkException e) { /* (it was shown) */ }
				return take;
			}
			case "mouseenter": case "mouseleave":
				if (o != null && d != null && d.window != null) for (int i = 0; i < CHOICES; i++) if (d.window.choices[i] == o) {
					if (message.equalsIgnoreCase("mouseEnter")) { d.under = i; if (d.up && d.state == State.CHOOSING) d.mouse(); }
					else if (d.under == i) d.under = -1;
				}
				return false;
			default: return false;
		}
	}
	private void clicked(OObject o) throws xTalkException {
		if (window != null && window.isChoice(o)) {
			int i = 0;
			while (window.choices[i] != o) i++;
			pick(i); // (the last of it: what is picked may end the dialogue, and its window is gone then)
		}
		else if (state == State.TALK) ok();
	}
}
