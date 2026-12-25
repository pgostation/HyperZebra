import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A run of the live link (run_handler, evaluate, run_script, go_card, the input tools, play: LIVE-LINK-SPEC-ja.md §5.1, §5.3) on the app's own script thread: a message of its
 * own after those queued before it, then what it queued (the messages of a go, a send without a time).
 *
 * While it runs it stands in for the user (SwingUiHost asks standingIn()): answer and ask take the replies it was given, else
 * their default button, and show no dialog; a file, folder or program dialog is cancelled; a script error shows no dialog
 * (the Script Editor still marks the line); what is put into the message box is shown there and written down. The Sandbox
 * still asks the user about files, the network and programs, and the time limit waits while it asks.
 *
 * The time limit stops the run as Command-period does (a stack that can't be aborted too). A run that has not started by
 * then - the user's own handler or dialog holds the script thread - is dropped and never runs. cancel() (the client's
 * notifications/cancelled, or the client gone) stops it at once. A run that does not stop within 10 s more is left to the
 * user (its dialogs show again; Command-period stops it), and no other run starts until it has ended. One run at a time.
 *
 * A run may be several works in turn (type_text's keys, double_click's two clicks): each starts after what the one before it
 * queued, and the first error ends them. play (§5.3) is a run without a work of its own: for some seconds of the real clock it
 * stands in for the user while the stack goes on running (idle, stepFrame, timers), with keys held down for keyHeld,
 * actionHeld and the keysDown (heldKeys: added to the user's own); the time, the client's cancel or the first script error
 * ends it, and the stack keeps running afterwards as it did.
 */
final class LiveRun {
	private static final int WAITING = 0, RUNNING = 1, DONE = 2, DROPPED = 3;
	/** the run going on, or waiting for the script thread, now; null: none */
	private static LiveRun current;

	/** Whether an assistant's run is going on or waiting now (its errors are the assistant's: AppErrorLog) */
	static boolean active() { synchronized (LiveRun.class) { return current != null; } }

	/** The run whose dialogs and message box lines are taken now (SwingUiHost), or null */
	static LiveRun standingIn() {
		LiveRun r;
		synchronized (LiveRun.class) { r = current; }
		return r != null && r.state.get() == RUNNING && !r.abandoned ? r : null;
	}

	/** whose run it is (a live link connection): cancel(owner) stops only its own */
	private final Object owner;
	private final long limitMillis;
	private final AtomicInteger state = new AtomicInteger(WAITING);
	private final CountDownLatch ended = new CountDownLatch(1);
	private final ArrayDeque<String[]> replies = new ArrayDeque<>();
	private final List<String> dialogs = Collections.synchronizedList(new ArrayList<>());
	private final List<String> output = Collections.synchronizedList(new ArrayList<>());
	private final List<TalkWarnings.Warning> warned = Collections.synchronizedList(new ArrayList<>());
	private volatile CliSession.ScriptError firstError;
	private volatile boolean timedOut, cancelled, abandoned;
	private volatile String value = "";
	/** play: the keys held down meanwhile (TUtil.KEYS_DOWN_CODES' places), or null; its length of time */
	private boolean[] held;
	private boolean playing;
	private volatile long playedNanos;
	private volatile xTalkException thrown;
	private volatile Throwable crashed;
	// what the run set aside on the script thread, put back at its end
	private TTalk.ScriptErrorListener keptErrorListener;
	private java.util.function.IntSupplier keptErrorDialog;
	private TalkWarnings.Listener keptWarnings;

	private LiveRun(Object owner, long limitMillis) {
		this.owner = owner;
		this.limitMillis = limitMillis;
	}

	/**
	 * Runs work for owner under the time limit (0: none) with the replies for its dialogs ({button, text}); returns when it
	 * has ended, was dropped or was given up. Refused while another run is going on.
	 */
	static LiveRun run(Object owner, java.util.Collection<String[]> replies, long limitMillis, CliSession.ScriptWork work) throws HzMcp.ToolError {
		return run(owner, replies, limitMillis, List.of(work));
	}

	/** run with several works, each after what the one before it queued (the first error ends them) */
	static LiveRun run(Object owner, java.util.Collection<String[]> replies, long limitMillis, List<CliSession.ScriptWork> works) throws HzMcp.ToolError {
		LiveRun r = start(owner, replies, limitMillis);
		try {
			TTalk.runOnScriptThread(() -> r.body(works), true); // (kept when the handlers before it end in an error)
			r.await();
		} finally {
			// (a run given up keeps its place until it ends: finish() clears it)
			synchronized (LiveRun.class) { if (current == r && r.state.get() != RUNNING) current = null; }
		}
		return r;
	}

	/**
	 * play: stands in for the user for millis of the real clock (not counted while the Sandbox asks the user something) with
	 * held down (null: no keys), while the stack runs on; ends early at the client's cancel or the first script error
	 */
	static LiveRun play(Object owner, java.util.Collection<String[]> replies, long millis, boolean[] held) throws HzMcp.ToolError {
		LiveRun r = start(owner, replies, 0);
		r.held = held;
		r.playing = true;
		try {
			r.state.set(RUNNING);
			r.install(); // (the hooks are read on the script thread as the stack's handlers go on)
			GameLoop.assistantPlays = true; // (and idle: PCARD.idleWindowActive) - with HyperZebra in the back too
			long counted = 0, last = System.nanoTime(), limit = millis * 1_000_000L;
			while (counted < limit && !r.cancelled && r.firstError == null) {
				try { Thread.sleep(20); }
				catch (InterruptedException e) { Thread.currentThread().interrupt(); r.cancelled = true; break; }
				long now = System.nanoTime();
				if (!Sandbox.asking()) counted += now - last;
				last = now;
			}
			r.playedNanos = counted;
		} finally {
			GameLoop.assistantPlays = false;
			r.uninstall();
			r.state.set(DONE);
			synchronized (LiveRun.class) { if (current == r) current = null; }
			r.ended.countDown();
		}
		return r;
	}

	/** An AI assistant's play is going on: the stack runs as with its window in front (idle, the game loop) */
	static boolean playing() {
		LiveRun r = standingIn();
		return r != null && r.playing;
	}

	/** The keys an AI assistant's play holds down now (SwingUiHost.heldKeys adds them to the user's), or null */
	static boolean[] heldKeys() {
		LiveRun r = standingIn();
		return r == null ? null : r.held;
	}

	private static LiveRun start(Object owner, java.util.Collection<String[]> replies, long limitMillis) throws HzMcp.ToolError {
		LiveRun r = new LiveRun(owner, limitMillis);
		r.replies.addAll(replies);
		synchronized (LiveRun.class) {
			if (current != null) throw new HzMcp.ToolError(current.abandoned
				? "An earlier run has not stopped in HyperZebra (the user can stop it with Command-period): try again when it has ended"
				: "Another run of an AI assistant is going on in HyperZebra: try again when it has ended");
			current = r;
		}
		return r;
	}

	/** Stops owner's run (any thread): at once when it runs, never when it has not started */
	static void cancel(Object owner) {
		LiveRun r;
		synchronized (LiveRun.class) { r = current; }
		if (r == null || r.owner != owner || r.abandoned) return;
		r.cancelled = true;
		if (r.playing) return; // (play ends; the stack goes on running as it did)
		if (!r.state.compareAndSet(WAITING, DROPPED) && r.state.get() == RUNNING) stopScripts();
	}

	/** A script error's text in English (the app may show it in another language) */
	static String english(xTalkException e) {
		String s = e.sourceMessage();
		if (s == null) s = e.getMessage();
		return s == null ? "" : s;
	}

	private static void stopScripts() {
		TTalk.stop = true; // (even in a stack that can't be aborted: requestUserAbort leaves those)
		TTalk.requestUserAbort();
	}

	// ------------------------------------------------------------------------------------------------ on the script thread

	private void body(List<CliSession.ScriptWork> works) {
		if (!state.compareAndSet(WAITING, RUNNING)) return; // dropped: the time ran out (or it was cancelled) before it could start
		install();
		TTalk.stop = false;
		step(works, 0);
	}

	/** works.get(i), then the next after what it queued, or the end */
	private void step(List<CliSession.ScriptWork> works, int i) {
		boolean more = false;
		try {
			value = works.get(i).run(CliSession.newMemory());
			more = i + 1 < works.size();
		} catch (xTalkException e) {
			thrown = e;
		} catch (RuntimeException | StackOverflowError e) {
			crashed = e;
		} finally {
			// what it queued runs first: the next work, or the end, after it
			if (more && !cancelled && !timedOut && firstError == null) TTalk.runOnScriptThread(() -> step(works, i + 1), true);
			else TTalk.runOnScriptThread(this::finish, true);
		}
	}

	/** The app's error, error dialog and warning hooks taken over (put back by uninstall) */
	private void install() {
		keptErrorListener = TTalk.scriptErrorListener;
		keptErrorDialog = TTalk.errorDialogForTest;
		keptWarnings = TalkWarnings.listener;
		TTalk.ScriptErrorListener kept = keptErrorListener;
		TTalk.scriptErrorListener = (e, object, script, line) -> {
			if (!abandoned && firstError == null) {
				CliSession.ScriptError s = CliSession.scriptError(e, object, script, line, timedOut);
				s.message = english(e); // (the assistant reads it as hz mcp's own runs give it; the user's app shows their language)
				firstError = s;
			}
			if (kept != null) kept.scriptError(e, object, script, line);
		};
		TTalk.errorDialogForTest = () -> TTalk.ERROR_CANCEL; // (no error dialog: the error goes to the assistant)
		TalkWarnings.Listener keptW = keptWarnings;
		TalkWarnings.listener = (w, first) -> {
			if (!abandoned) HzCli.collect(warned, w);
			if (keptW != null) keptW.warned(w, first);
		};
	}

	private void uninstall() {
		TTalk.scriptErrorListener = keptErrorListener;
		TTalk.errorDialogForTest = keptErrorDialog;
		TalkWarnings.listener = keptWarnings;
	}

	private void finish() {
		uninstall();
		state.set(DONE);
		synchronized (LiveRun.class) { if (current == this) current = null; }
		ended.countDown();
	}

	// ------------------------------------------------------------------------------------------------ on the link's thread

	/** Until the run has ended, or its time is up (not counted while the Sandbox asks the user something) */
	private void await() {
		long counted = 0, last = System.nanoTime(), stoppedAt = -1;
		long limit = limitMillis * 1_000_000L;
		for (;;) {
			try {
				if (ended.await(50, TimeUnit.MILLISECONDS)) return;
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				cancelled = true;
				if (!state.compareAndSet(WAITING, DROPPED)) { stopScripts(); abandoned = state.get() == RUNNING; }
				return;
			}
			long now = System.nanoTime();
			if (!Sandbox.asking()) counted += now - last;
			last = now;
			if (state.get() == DROPPED) return; // (cancelled before it started)
			if (stoppedAt < 0 && (cancelled || limit > 0 && counted >= limit)) {
				if (!cancelled) timedOut = true;
				if (state.compareAndSet(WAITING, DROPPED)) return; // never started: it never will
				stopScripts();
				stoppedAt = now;
			}
			if (stoppedAt >= 0 && now - stoppedAt > 10_000_000_000L) {
				abandoned = true; // (its dialogs show again; it ends when the user stops it)
				return;
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ standing in (SwingUiHost)

	String answer(String text, String b1, String b2, String b3) {
		synchronized (replies) { return CliUiHost.answer(replies, dialogs, text, b1, b2, b3); }
	}

	String[] ask(String text, String input, String cancel, String ok, boolean hidden) {
		synchronized (replies) { return CliUiHost.ask(replies, dialogs, text, input, cancel, ok, hidden); }
	}

	/** A file, folder or program dialog, or the Where is …? of a stack not found: cancelled, written down */
	void cancelledDialog(String what) { dialogs.add(CliUiHost.oneLine(what) + " -> Cancel"); }

	void messageBox(String text) { output.add(text == null ? "" : text); }

	// ------------------------------------------------------------------------------------------------ what it gave

	boolean started() { return state.get() != DROPPED; }

	/** play: the seconds it stood in */
	double playedSeconds() { return playedNanos / 1e9; }
	boolean cancelled() { return cancelled; }

	List<String> output() { synchronized (output) { return new ArrayList<>(output); } }
	List<String> dialogs() { synchronized (dialogs) { return new ArrayList<>(dialogs); } }
	List<TalkWarnings.Warning> warned() { return warned; }

	/** As hz mcp's own runs give it (CliSession.runScript) */
	/** The run was ended on purpose at a breakpoint (debug_run's stopAtHit): it did what it was asked, no error */
	volatile boolean endedAsAsked;

	CliSession.Outcome outcome() {
		CliSession.Outcome o = outcome0();
		if (endedAsAsked) { o.error = null; o.cancelled = false; o.timedOut = false; }
		return o;
	}
	private CliSession.Outcome outcome0() {
		CliSession.Outcome o = new CliSession.Outcome();
		boolean ran = state.get() == DONE;
		o.value = ran && value != null ? value : "";
		o.error = firstError;
		if (o.error == null && crashed != null) {
			o.error = new CliSession.ScriptError();
			o.error.message = "HyperZebra failed: " + crashed;
		}
		if (o.error == null && thrown != null) {
			o.error = new CliSession.ScriptError();
			o.error.message = english(thrown);
		}
		if (timedOut) {
			o.timedOut = true;
			if (o.error == null) o.error = new CliSession.ScriptError();
			o.error.timedOut = true;
			o.error.message = !started()
				? "Did not start within " + CliSession.seconds(limitMillis) + ": HyperZebra's scripts were busy all that time (a handler or a dialog of the user's); it will not run"
				: "Timed out after " + CliSession.seconds(limitMillis) + " (timeout)";
		}
		if (cancelled) {
			o.cancelled = true;
			if (o.error == null) { o.error = new CliSession.ScriptError(); o.error.message = "Cancelled"; }
		}
		if (abandoned && o.error != null)
			o.error.message += " - it has not stopped yet (held up outside the scripts, or in a dialog): the user can stop it with Command-period";
		return o;
	}
}
