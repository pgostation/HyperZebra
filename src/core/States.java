import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Locale;

/**
 * State machines (STATE-MACHINE-SPEC-ja.md, stage 1): the state of any object - a stack, background, card, button, field,
 * shape, panel, sprite, 3D node - and how long it has been in it.
 *
 * <p>{@code set the state of X to "b"}: X gets {@code exitState a, b} (a: the state it leaves, unless empty), then its state
 * is b, its previousState a and its stateTime 0, then it gets {@code enterState b, a} (unless b is empty). The same state set
 * again enters it again. A state set from an exitState or enterState handler (of any object) waits until the change under
 * way is done, then they follow in turn; 100 in a row is an error (states that keep sending each other on). lock messages:
 * the states change, the messages are not sent. A change from outside the script thread (an editor) sends none.
 *
 * <p>The stateTime is seconds on the game clock (GameClock: it stands still while the card is edited and under pause game),
 * counted only while the object is on the card shown (a background's while one of its cards is shown, a stack's while it is
 * the stack shown). In a game step it is the step's time, so that it grows by the steps' dt whatever the screen's rate.
 * The stateSpeed (stage 2, §13) is how fast the object's stateTime goes: 1 unless set, 0 stands it still (a game's own hold:
 * a hit stop, a map over the game), 0.5 half as fast. It is the object's, not a state's: a change keeps it. Like the time it
 * is not saved and not copied (a spawned one starts at 1: a template2D is kept in the stack).
 * The record is made the first time an object's state is set and is kept with it ({@link OObject#stateRec}); the state and
 * the states are saved with the custom properties (OObject.writeUserProps), the times and the speed are not.
 *
 * <p>The stateTimeout (stage 4, §15), "0.5,slash": once the stateTime is 0.5 the engine sets the state to slash, as a script
 * does. A change takes it away (between exitState and enterState, so that enterState sets the next one's). Looked at in each
 * game step after its stepFrames, before the tweens ({@link #timeouts}), in the order they were set; on a card the game loop
 * does not step, when the game clock comes to it ({@link #poll}). Saved and copied with the state.
 */
final class States {
	private States() {}

	/** An object's state machine */
	static final class Rec {
		String state = "", previous = "";
		/** The names it may take, a line each ("": any) */
		String states = "";
		/** Seconds counted before {@link #since}; when the count went on (game clock nanos), or Long.MIN_VALUE: held (away) */
		double banked;
		long since = Long.MIN_VALUE;
		/** How fast the time goes (the stateSpeed): seconds of stateTime a second of the game clock */
		double speed = 1;
		/** The stateTimeout: the stateTime it goes at (-1: none), the state it goes to, and when it was set (their order) */
		double after = -1;
		String then = "";
		long setAt;
		/** A copy for a spawned one or a copied part: the state, the names and the timeout, its time from 0 at speed 1 */
		Rec fresh() { Rec r = new Rec(); r.state = state; r.states = states; r.after = after; r.then = then; r.setAt = after < 0 ? 0 : ++timeoutsSet; return r; }
		/** The seconds counted since {@link #since} until t, at its speed */
		double run(long t) { return since == Long.MIN_VALUE ? 0 : Math.max(0, t - since) / 1e9 * speed; }
	}

	static final int MOST_IN_A_ROW = 100;

	/** The objects that have a record, for the card shown changing (they are few: the ones a script gave a state) */
	private static final java.util.Map<OObject, Boolean> LIVE = new java.util.WeakHashMap<>();
	/** The card the records' counts were last settled for */
	private static OCard shown;
	/** Changes waiting for the one under way (its exitState / enterState handlers set them) */
	private static final ArrayDeque<Object[]> WAITING = new ArrayDeque<>();
	private static boolean changing;

	static boolean isWord(String p) {
		return p.equals("state") || p.equals("statetime") || p.equals("previousstate") || p.equals("states") || p.equals("statespeed") || p.equals("statetimeout");
	}
	/** How many stateTimeouts were set (their order) */
	private static long timeoutsSet;

	static Rec of(OObject o) { return o == null ? null : o.stateRec; }
	private static Rec make(OObject o) {
		Rec r = o.stateRec;
		if (r == null) { r = new Rec(); o.stateRec = r; }
		synchronized (LIVE) { LIVE.put(o, Boolean.TRUE); }
		return r;
	}
	/** A record read from a file or copied (OObject.readUserProps, a spawned copy): it counts once its card is shown */
	static void adopt(OObject o, Rec r) {
		o.stateRec = r;
		if (r != null) synchronized (LIVE) { LIVE.put(o, Boolean.TRUE); }
	}

	/** Undo and Redo (AuthoringUndo): the state, the names and the timeout as they were (null: no record), its time from 0 */
	static void restore(OObject o, Object[] was) {
		if (was == null) { adopt(o, null); return; }
		Rec r = new Rec();
		r.state = (String) was[0]; r.states = (String) was[1]; r.after = (Double) was[2]; r.then = (String) was[3];
		if (r.after >= 0) synchronized (States.class) { r.setAt = ++timeoutsSet; }
		r.since = present(o) ? now() : Long.MIN_VALUE;
		adopt(o, r);
	}

	// ================================================================== the properties

	static String get(OObject o, String p) {
		follow();
		Rec r = o.stateRec;
		switch (p) {
			case "state": return r == null ? "" : r.state;
			case "previousstate": return r == null ? "" : r.previous;
			case "states": return r == null ? "" : r.states;
			case "statespeed": return r == null ? "1" : Scene3DStepper.seconds(r.speed);
			case "statetimeout": return timeout(r);
			default: return r == null ? "0" : Scene3DStepper.seconds(time(o, r));
		}
	}

	/** set the state|stateTime|states|stateSpeed of o; the previousState can't be set */
	static void set(OObject o, String p, String value) throws xTalkException {
		follow();
		switch (p) {
			case "state" -> change(o, value);
			case "statetime" -> {
				double t;
				try { t = Double.parseDouble(value.trim()); } catch (NumberFormatException e) { throw new xTalkException("The {0} must be a number, not {1}", "stateTime", value); }
				if (Double.isNaN(t) || Double.isInfinite(t)) throw new xTalkException("The {0} must be a number, not {1}", "stateTime", value);
				Rec r = make(o);
				r.banked = t;
				r.since = present(o) ? now() : Long.MIN_VALUE;
			}
			case "states" -> {
				Rec r = make(o);
				r.states = listed(value);
				changed(o);
			}
			case "statespeed" -> {
				double v;
				try { v = Double.parseDouble(value.trim()); } catch (NumberFormatException e) { throw new xTalkException("The {0} must be a number, not {1}", "stateSpeed", value); }
				if (Double.isNaN(v) || Double.isInfinite(v) || v < 0) throw new xTalkException("The {0} must be 0 or more, not {1}", "stateSpeed", value);
				Rec r = make(o);
				speed(o, r, v);
			}
			case "statetimeout" -> {
				String v = value.trim();
				Rec r = make(o);
				if (v.isEmpty()) { r.after = -1; r.then = ""; changed(o); return; }
				int comma = v.indexOf(',');
				if (comma < 0) throw new xTalkException("The {0} is seconds and a state, as {1}, not {2}", "stateTimeout", "\"0.5,slash\"", value);
				double t;
				try { t = Double.parseDouble(v.substring(0, comma).trim()); } catch (NumberFormatException e) { throw new xTalkException("The {0} must be a number, not {1}", "stateTimeout", v.substring(0, comma).trim()); }
				if (Double.isNaN(t) || Double.isInfinite(t)) throw new xTalkException("The {0} must be a number, not {1}", "stateTimeout", v.substring(0, comma).trim());
				if (t < 0) throw new xTalkException("The {0} must be 0 or more, not {1}", "stateTimeout", v.substring(0, comma).trim());
				String to = v.substring(comma + 1).trim();
				if (to.indexOf('\n') >= 0 || to.indexOf('\r') >= 0) throw new xTalkException("A state's name is one line: {0}", to.replaceAll("[\r\n]+", " / "));
				if (!to.isEmpty() && !r.states.isEmpty() && !among(to, r.states))
					throw new xTalkException("{0} has no state {1}", o.getShortName().isEmpty() ? o.typeName() : o.getShortName(), "\"" + to + "\"");
				synchronized (States.class) { r.after = t; r.then = to; r.setAt = ++timeoutsSet; }
				changed(o);
			}
			default -> throw new xTalkException("Can't set the {0} of a {1}", "previousState", o.typeName());
		}
	}

	/** The stateTimeout as it reads: "0.5,slash", or empty */
	static String timeout(Rec r) { return r == null || r.after < 0 ? "" : Scene3DStepper.seconds(r.after) + "," + r.then; }

	/** The names as a script gives them: a line each, or, in one line, items ("sleep,walk,rest") */
	static String listed(String value) {
		return value.indexOf('\n') < 0 && value.indexOf('\r') < 0 ? names(value.replace(',', '\n')) : names(value);
	}

	/** The names a line each, trimmed, without empty lines or the same name twice (case not told apart) */
	static String names(String value) {
		ArrayList<String> out = new ArrayList<>();
		java.util.HashSet<String> seen = new java.util.HashSet<>();
		for (String line : value.split("\r\n|\r|\n", -1)) {
			String n = line.trim();
			if (!n.isEmpty() && seen.add(n.toLowerCase(Locale.ROOT))) out.add(n);
		}
		return String.join("\n", out);
	}

	private static boolean among(String name, String states) {
		for (String s : states.split("\n")) if (s.equalsIgnoreCase(name)) return true;
		return false;
	}

	// ================================================================== a change (§4.1)

	private static void change(OObject o, String to) throws xTalkException {
		if (to.indexOf('\n') >= 0 || to.indexOf('\r') >= 0) throw new xTalkException("A state's name is one line: {0}", to.replaceAll("[\r\n]+", " / "));
		Rec has = o.stateRec;
		if (!to.isEmpty() && has != null && !has.states.isEmpty() && !among(to, has.states))
			throw new xTalkException("{0} has no state {1}", o.getShortName().isEmpty() ? o.typeName() : o.getShortName(), "\"" + to + "\"");
		boolean messages = TTalk.onScriptThread() && TTalk.talk != null;
		if (!messages) { step(o, to, false); return; }
		synchronized (WAITING) {
			if (changing) { WAITING.add(new Object[] {o, to}); return; }
			changing = true;
		}
		try {
			step(o, to, true);
			for (int n = 1; ; n++) {
				Object[] next;
				synchronized (WAITING) { next = WAITING.poll(); }
				if (next == null) break;
				if (n >= MOST_IN_A_ROW) throw new xTalkException("The states changed {0} times in a row: one enterState or exitState sets another state each time", Integer.toString(MOST_IN_A_ROW));
				step((OObject) next[0], (String) next[1], true);
			}
		} finally {
			synchronized (WAITING) { WAITING.clear(); changing = false; }
		}
	}

	/** One change: exitState, the state, enterState */
	private static void step(OObject o, String to, boolean messages) throws xTalkException {
		Rec r = make(o);
		String from = r.state;
		if (messages && !from.isEmpty()) send("exitState", new String[] {from, to}, o);
		r.after = -1; r.then = ""; // (the timeout was the state's: enterState sets the next one's)
		r.previous = from;
		r.state = to;
		r.banked = 0;
		r.since = present(o) ? now() : Long.MIN_VALUE;
		changed(o);
		kept(o, from, to, messages);
		if (messages && !to.isEmpty()) send("enterState", new String[] {to, from}, o);
	}

	// ================================================================== the last changes (the Game Monitor, stage 2)

	/** A change: when (System.currentTimeMillis), the object, from, to, and the script line that made it (code null: not a
	 *  script's: an info window, Running Objects) */
	record Change(long at, OObject object, String from, String to, OObject code, int line, boolean timed) {}
	static final int RECENT_MOST = 20;
	private static final ArrayDeque<Change> RECENT = new ArrayDeque<>();

	/** A stateTimeout makes the change now (no script line made it) */
	private static boolean timing;

	private static void kept(OObject o, String from, String to, boolean script) {
		OObject code = null;
		int line = -1;
		ScriptDebugger.Frame f = script && !timing ? ScriptDebugger.currentFrame() : null;
		if (f != null && f.line >= 0) { code = f.code; line = f.line; }
		Change c = new Change(System.currentTimeMillis(), o, from, to, code, line, timing);
		synchronized (RECENT) {
			RECENT.addLast(c);
			while (RECENT.size() > RECENT_MOST) RECENT.removeFirst();
		}
	}
	/** The last changes, the newest last */
	static java.util.List<Change> recent() { synchronized (RECENT) { return new ArrayList<>(RECENT); } }
	static void forgetRecent() { synchronized (RECENT) { RECENT.clear(); } }

	/** The objects with a state on the card shown (and its background and stack), the stack first */
	static java.util.List<OObject> shownNow() {
		follow();
		ArrayList<OObject> out = new ArrayList<>();
		for (OObject o : live()) {
			Rec r = o.stateRec;
			if (r == null || r.state.isEmpty() && r.states.isEmpty() || !present(o)) continue;
			if (!(o instanceof OStack) && !RunningObjects.alive(o)) continue; // (deleted, or a spawned one gone)
			out.add(o);
		}
		out.sort(java.util.Comparator.comparingInt(o -> o instanceof OStack ? 0 : o instanceof OBackground ? 1 : o instanceof OCard ? 2 : 3));
		return out;
	}

	private static void send(String message, String[] params, OObject o) throws xTalkException {
		if (TTalk.lockMessages) return;
		try { TTalk.talk.ReceiveMessage(message, params, o, o, null); }
		catch (xTalkException e) { handlerFailed = true; throw e; }
	}
	/** An exitState or enterState handler ended in an error (shown as its own): not shown again for a timeout */
	private static boolean handlerFailed;

	/** A kept object's state is saved with it: its stack has changes (a spawned one is not kept) */
	private static void changed(OObject o) {
		if (o.spawned) return;
		OStack st = o instanceof OStack s ? s : stackOf(o);
		if (st != null) st.changed = true;
	}

	// ================================================================== spawned copies (§3.2)

	/** A copy made by spawn: the state and the names of what it was made from, its time from now */
	static void copy(OObject from, OObject to) {
		Rec r = from == null ? null : from.stateRec;
		if (r == null || r.state.isEmpty() && r.states.isEmpty()) return;
		Rec c = r.fresh();
		adopt(to, c);
		c.since = present(to) ? now() : Long.MIN_VALUE;
	}

	/** Just spawned (after its spawned message): enterState with its state, unless it has none */
	static void spawned(OObject o) throws xTalkException {
		Rec r = o == null ? null : o.stateRec;
		if (r == null || r.state.isEmpty()) return;
		r.banked = 0;
		r.since = present(o) ? now() : Long.MIN_VALUE;
		if (TTalk.onScriptThread() && TTalk.talk != null) send("enterState", new String[] {r.state, ""}, o);
	}

	// ================================================================== time (§4.2)

	private static long now() { return GameLoop.stateNow(); }

	static synchronized double time(OObject o, Rec r) {
		if (r.since == Long.MIN_VALUE && present(o)) r.since = now(); // (read in, or spawned, on the card shown before follow saw it)
		return r.banked + r.run(now());
	}

	/** A new stateSpeed: the time so far is counted at the old one */
	private static synchronized void speed(OObject o, Rec r, double v) {
		if (r.since != Long.MIN_VALUE) { long t = now(); r.banked += r.run(t); r.since = t; }
		r.speed = v;
	}

	/** A paused game's single step (the Game Monitor's Step): the states on the card count its dt */
	static void stepped(double dt) {
		follow();
		for (OObject o : live()) {
			Rec r = o.stateRec;
			if (r != null && r.since != Long.MIN_VALUE) r.banked += dt * r.speed;
		}
	}

	/** The card shown changed (GameLoop.poll, and before each look): the records of what is no longer shown stop counting,
	 *  those of what is shown now go on */
	static synchronized void follow() {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		if (cd == shown) return;
		shown = cd;
		long t = now();
		for (OObject o : live()) {
			Rec r = o.stateRec;
			if (r == null) continue;
			boolean on = present(o);
			if (!on && r.since != Long.MIN_VALUE) { r.banked += r.run(t); r.since = Long.MIN_VALUE; }
			else if (on && r.since == Long.MIN_VALUE) r.since = t;
		}
	}

	private static ArrayList<OObject> live() {
		synchronized (LIVE) { return new ArrayList<>(LIVE.keySet()); }
	}

	/** Whether the object is on the card shown: a part or a node of it or of its background, the card, its background, its
	 *  stack */
	static boolean present(OObject o) {
		OStack st = HZ.stack();
		OCard cd = st == null ? null : st.curCard;
		if (cd == null) return false;
		OObject up = o;
		for (int guard = 0; up != null && guard < 12; guard++) {
			if (up instanceof OCard c) return c == cd;
			if (up instanceof OBackground b) return b == cd.bg;
			if (up instanceof OStack s) return s == st;
			up = up.parent;
		}
		return true; // (nothing above it: counts all the time)
	}

	private static OStack stackOf(OObject o) {
		OObject up = o;
		for (int guard = 0; up != null && guard < 12; guard++) {
			if (up instanceof OCardBase cb) return cb.stack;
			if (up instanceof OStack s) return s;
			up = up.parent;
		}
		return HZ.stack();
	}

	// ================================================================== the stateTimeouts (stage 4, §15)

	/** A second's millionth: a stateTime that comes to the timeout but for the steps' rounding (144 a second) goes on time */
	private static final double LEEWAY = 1e-6;

	/** The objects on the card shown whose timeout is due now, in the order they were set: each with when it was set */
	private static ArrayList<Object[]> due() {
		ArrayList<Object[]> out = new ArrayList<>();
		for (OObject o : live()) {
			Rec r = o.stateRec;
			if (r == null || r.after < 0 || !present(o)) continue;
			if (!(o instanceof OStack) && !RunningObjects.alive(o)) continue;
			if (time(o, r) >= r.after - LEEWAY) out.add(new Object[] {o, r.setAt});
		}
		out.sort(java.util.Comparator.comparingLong(a -> (Long) a[1]));
		return out;
	}

	/**
	 * The timeouts due now go (on the script thread): each object's state set to its timeout's, with exitState and enterState.
	 * A timeout set by these changes' handlers waits for the next look (a 0 one: the next step), one set again meanwhile is
	 * the new one's. An error (a name no longer among the states, 100 in a row) is shown as a script's; false then
	 */
	static boolean timeouts() {
		follow();
		ArrayList<Object[]> due = due();
		if (due.isEmpty()) return true;
		for (Object[] d : due) {
			if (TTalk.stop) return false;
			OObject o = (OObject) d[0];
			Rec r = o.stateRec;
			if (r == null || r.after < 0 || r.setAt != (Long) d[1] || !present(o)) continue; // (taken away or set again meanwhile)
			if (time(o, r) < r.after - LEEWAY) continue; // (its time set back meanwhile)
			String to = r.then;
			r.after = -1; r.then = "";
			timing = true;
			handlerFailed = false;
			try { change(o, to); }
			catch (xTalkException e) {
				timing = false;
				TTalk talk = TTalk.talk;
				if (talk != null && !handlerFailed) {
					try { talk.handleScriptError(e, o, new ArrayList<>(), -1, null, 0); } catch (xTalkException shown) { /* (shown; the step goes no further) */ }
				}
				return false;
			} finally { timing = false; }
		}
		return true;
	}

	/** Whether a timeout is waiting on the card shown: when the soonest is due on the game clock (nanos), else Long.MAX_VALUE */
	private static long soonest() {
		long best = Long.MAX_VALUE;
		for (OObject o : live()) {
			Rec r = o.stateRec;
			if (r == null || r.after < 0 || !present(o) || r.since == Long.MIN_VALUE) continue;
			if (r.speed <= 0) { if (r.banked >= r.after - LEEWAY) return Long.MIN_VALUE; continue; }
			long at = r.since + (long) Math.ceil(Math.max(0, r.after - LEEWAY - r.banked) / r.speed * 1e9);
			best = Math.min(best, at);
		}
		return best;
	}

	private static volatile boolean queued;

	/**
	 * The timeouts of a card the game loop does not step (GameLoop.poll; loopSteps: it steps this one, they go in its steps):
	 * those due go on the script thread; nanos until the next, -1: none
	 */
	static long poll(boolean loopSteps) {
		if (loopSteps || GameClock.stopped() || TTalk.talk == null) return -1;
		follow();
		long at;
		synchronized (States.class) { at = soonest(); }
		if (at == Long.MAX_VALUE) return -1;
		long now = GameClock.now();
		if (at != Long.MIN_VALUE && at - now > 0) return at - now;
		if (!queued) {
			queued = true;
			TTalk.runOnScriptThread(() -> { queued = false; if (!GameClock.stopped()) timeouts(); }, true);
		}
		return 5_000_000L;
	}

	// ================================================================== saved (§5)

	/** Writes the state and the names inside the custom properties' element: <state>walk</state><states>a&#10;b</states> */
	static void write(OObject o, XmlOut w) throws XmlException {
		Rec r = o.stateRec;
		if (r == null) return;
		if (!r.state.isEmpty()) { w.writeStartElement("state"); w.writeCharacters(r.state); w.writeEndElement(); }
		if (!r.states.isEmpty()) { w.writeStartElement("states"); w.writeCharacters(r.states); w.writeEndElement(); }
		if (r.after >= 0) { w.writeStartElement("stateTimeout"); w.writeCharacters(timeout(r)); w.writeEndElement(); }
	}
	static boolean saved(OObject o) {
		Rec r = o.stateRec;
		return r != null && !(r.state.isEmpty() && r.states.isEmpty() && r.after < 0);
	}

	/** Reads what write wrote (the reader at <state> or <states>) */
	static void read(OObject o, String element, String text) {
		Rec r = o.stateRec;
		if (r == null) { r = new Rec(); adopt(o, r); }
		if (element.equals("state")) r.state = text.replaceAll("[\r\n]+", " ");
		else if (element.equals("stateTimeout")) {
			int comma = text.indexOf(',');
			try {
				double t = comma < 0 ? -1 : Double.parseDouble(text.substring(0, comma).trim());
				if (t >= 0) { r.after = t; r.then = text.substring(comma + 1).trim().replaceAll("[\r\n]+", " "); synchronized (States.class) { r.setAt = ++timeoutsSet; } }
			} catch (NumberFormatException e) { /* (not one: none) */ }
		}
		else r.states = names(text);
	}
}
