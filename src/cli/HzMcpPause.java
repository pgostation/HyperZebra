import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * hz mcp's debugger that pauses (debug_start, debug_step, debug_evaluate, debug_stop): the run goes on a thread of its own,
 * so that a tool call can answer while the run waits at a breakpoint, a step or an error, and the next call takes it on. The
 * run waits on its own thread (the script thread of the headless core, which is whichever thread runs it), inside
 * HzMcpDebug.Recorder's watching of the statements; what debug_evaluate asks is done there too, in the paused handler.
 * <p>
 * While it waits, the run's time limit does not count (CliSession.held) and the stack's clock does not move
 * (Platform.takeBack). Tools that would run scripts or change the stack are refused meanwhile (HzMcp.PAUSED_OK lists those
 * that only look); cancelling a call, debug_stop or the time limit ends the run as Command-period does.
 */
final class HzMcpPause {
	/** What the run does until it waits again */
	enum How { INTO, OVER, OUT, CONTINUE }

	/** The paused handler, for the tools (called on the run's thread) */
	interface Here {
		String evaluate(String expression);
		boolean set(String name, String value);
		Map<String, Object> state();
	}

	private final Object lock = new Object();
	private final CliSession session;
	/** It waits at a script error (as the error dialog's Debug button), the variables there */
	final boolean stopOnError;

	// what the run does next (set while it waits, read on its thread)
	private volatile How how = How.CONTINUE;
	private volatile int depth;
	private volatile boolean stopAsked;

	// the pause now (under lock)
	private Map<String, Object> pausedState;
	private String reason;
	private int pauses;
	private Here here;
	private boolean resume;
	/** a look the tool thread asked for, done by the waiting run */
	private Task task;

	// the run (under lock)
	private boolean ended;
	private HzMcp.Reply endReply;

	private static final class Task {
		final java.util.function.Function<Here, Object> work;
		Object answer;
		boolean done;
		Task(java.util.function.Function<Here, Object> work) { this.work = work; }
	}

	HzMcpPause(CliSession session, boolean stopOnError) {
		this.session = session;
		this.stopOnError = stopOnError;
	}

	// ------------------------------------------------------------------------------------------------ the run's thread

	/** Before the run: with no breakpoints it waits at its first statement */
	void firstStop(boolean noBreakpoints) { if (noBreakpoints) { how = How.INTO; depth = Integer.MAX_VALUE; } }

	/** Whether the run waits at this statement (depth: the handlers running) as it steps */
	boolean stepsHere(int d) {
		if (stopAsked) return false;
		return switch (how) {
			case INTO -> true;
			case OVER -> d <= depth;
			case OUT -> d < depth;
			case CONTINUE -> false;
		};
	}

	boolean stopAsked() { return stopAsked; }

	/** The run waits here until it is told to go on (or is stopped) */
	void pause(String why, Map<String, Object> state, int d, Here h) {
		if (stopAsked || TTalk.stop) return; // (being stopped: it waits nowhere)
		long t0 = System.nanoTime();
		synchronized (lock) {
			reason = why;
			pausedState = state;
			here = h;
			depth = d;
			resume = false;
			pauses++;
			session.held = true;
			lock.notifyAll();
			try {
				while (!resume && !TTalk.stop) {
					Task t = task;
					if (t != null) {
						task = null;
						session.held = false; // (what it evaluates runs under the time limit)
						try { t.answer = t.work.apply(h); }
						catch (RuntimeException | StackOverflowError e) { t.answer = "error: " + e; }
						finally { session.held = true; }
						t.done = true;
						lock.notifyAll();
						continue;
					}
					try { lock.wait(100); } catch (InterruptedException e) { TTalk.stop = true; break; }
				}
			} finally {
				pausedState = null;
				here = null;
				session.held = false;
				lock.notifyAll();
			}
		}
		Platform.get().takeBack(System.nanoTime() - t0); // (the stack's clock does not move while it waits)
	}

	// ------------------------------------------------------------------------------------------------ the tool thread

	/** The run starts on a thread of its own; its reply comes when it ends */
	void start(Supplier<HzMcp.Reply> run) {
		Thread t = new Thread(() -> {
			HzMcp.Reply r;
			try { r = run.get(); }
			catch (RuntimeException | StackOverflowError | OutOfMemoryError e) { r = new HzMcp.Reply().text("HyperZebra failed: " + e); r.error = true; } // (it always ends: next waits for it)
			synchronized (lock) { endReply = r; ended = true; lock.notifyAll(); }
		}, "hz mcp: debug run");
		t.setDaemon(true);
		t.start();
	}

	boolean ended() { synchronized (lock) { return ended; } }
	boolean paused() { synchronized (lock) { return pausedState != null; } }
	int pauses() { synchronized (lock) { return pauses; } }
	String where() {
		synchronized (lock) {
			if (pausedState == null) return "";
			Object line = pausedState.get("line");
			return pausedState.get("object") + (line != null ? " line " + line : " (the start of " + pausedState.get("handler") + ")");
		}
	}

	/** Until the run waits again or ends: the pause (where, why, the variables) or the run's reply. cancelled: the call was
	 *  cancelled (the run is stopped, as Command-period) */
	HzMcp.Reply next(int seen, java.util.function.BooleanSupplier cancelled) {
		synchronized (lock) {
			while (!ended && (pausedState == null || pauses <= seen)) {
				if (cancelled.getAsBoolean() && !stopAsked) { stopAsked = true; TTalk.stop = true; resume = true; lock.notifyAll(); }
				try { lock.wait(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
			}
			if (ended) return endReply;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("paused", true);
			m.put("pause", pauses);
			m.put("reason", reason);
			m.putAll(pausedState);
			m.put("next", NEXT);
			return new HzMcp.Reply().json(m);
		}
	}
	static final String NEXT = "debug_step goes on (how: over, the default: to the next statement of this handler or the one that called it; into: "
		+ "into what it calls; out: back to the handler that called it; continue: to the next breakpoint); debug_evaluate looks at "
		+ "an expression or sets a variable here; debug_stop ends the run. Other tools only look while it waits.";

	/** The run goes on as how says, until it waits again or ends */
	HzMcp.Reply step(How h, java.util.function.BooleanSupplier cancelled) throws HzMcp.ToolError {
		int seen;
		synchronized (lock) {
			if (pausedState == null) throw new HzMcp.ToolError("The run is not waiting");
			seen = pauses;
			how = h;
			resume = true;
			lock.notifyAll();
		}
		return next(seen, cancelled);
	}

	/** The run is ended where it waits (as Command-period); its reply */
	HzMcp.Reply stop() {
		int seen;
		synchronized (lock) {
			seen = pauses;
			stopAsked = true;
			TTalk.stop = true;
			resume = true;
			lock.notifyAll();
		}
		return next(seen, () -> false);
	}

	/** What the waiting run does for the tool: an expression's value, a variable set; the place's state after it */
	Object ask(java.util.function.Function<Here, Object> work) throws HzMcp.ToolError {
		Task t = new Task(work);
		synchronized (lock) {
			if (pausedState == null) throw new HzMcp.ToolError("The run is not waiting");
			task = t;
			lock.notifyAll();
			while (!t.done && pausedState != null) {
				try { lock.wait(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
			}
		}
		if (!t.done) throw new HzMcp.ToolError("The run stopped waiting before it answered");
		return t.answer;
	}

	/** debug_evaluate: expressions' values in the paused handler, variables set ({name: value}), and the variables after */
	HzMcp.Reply evaluate(Map<String, Object> a) throws HzMcp.ToolError {
		Map<String, Object> m = new LinkedHashMap<>();
		Object set = a.get("set");
		if (set != null && !(set instanceof Map)) throw new HzMcp.ToolError("set: {\"name\": \"value\", …}, the paused handler's variables (or globals) to change");
		if (set instanceof Map<?, ?> sm) {
			Map<String, Object> done = new LinkedHashMap<>();
			for (Map.Entry<?, ?> e : sm.entrySet()) {
				String name = String.valueOf(e.getKey()), value = e.getValue() == null ? "" : e.getValue() instanceof String str ? str : LspJson.write(e.getValue());
				Object ok = ask(h -> h.set(name, value));
				done.put(name, Boolean.TRUE.equals(ok) ? value : "no variable of that name here (a global needs its global line in the handler)");
			}
			m.put("set", done);
		}
		List<?> exprs = a.get("expression") instanceof List<?> l ? l : a.get("expression") == null ? List.of() : List.of(a.get("expression"));
		if (exprs.isEmpty() && set == null) throw new HzMcp.ToolError("debug_evaluate needs expression (one, or a list) or set");
		if (!exprs.isEmpty()) {
			Map<String, Object> values = new LinkedHashMap<>();
			for (Object e : exprs) {
				String expr = String.valueOf(e);
				values.put(expr, ask(h -> h.evaluate(expr)));
			}
			m.put("values", values);
		}
		@SuppressWarnings("unchecked") Map<String, Object> now = (Map<String, Object>) ask(Here::state);
		m.put("at", where());
		m.put("variables", now.get("variables"));
		if (now.get("globals") != null) m.put("globals", now.get("globals"));
		return new HzMcp.Reply().json(m);
	}
}
