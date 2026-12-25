import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * hz mcp's debug_run and profile: a run watched as it goes (ScriptDebugger.Probe), never stopped to wait: an assistant asks
 * and is answered, so a run that waited at a breakpoint would hold the answer back. debug_run notes, at each breakpoint it
 * passes, where the run is, the handlers that called it and their variables (and watch expressions' values); with trace, each
 * statement in turn with the variables it changed; the variables where a script error happened and where the run was stopped
 * (the time limit, a cancel). stopAtHit ends the run at a hit, as Command-period does, so that what came after does not
 * change what was noted. profile times the handlers (and with lines, each line) of a run or of seconds of play.
 * <p>
 * The same watching serves the working copy (HzMcp) and the stack open in the app (LiveLinkTools): arm() on the script thread
 * as the run starts, disarm() when it has ended. While it watches the statements, compiled code steps aside, so the run is
 * slower than usual (profile without lines keeps it).
 */
final class HzMcpDebug {
	private HzMcpDebug() {}

	/** The most characters of a value shown */
	static final int VALUE_CHARS = 200;
	/** The most variables shown for a handler */
	static final int MAX_VARIABLES = 64;

	/** The run of debug_run or profile: a handler as run_handler sends it (message), an expression as evaluate (expression), or
	 *  statements as run_script (script) */
	static CliSession.ScriptWork work(HzMcp v, Map<String, Object> a) throws HzMcp.ToolError {
		if (present(a, "message")) return v.handlerWork(a);
		if (present(a, "expression")) return v.evaluateWork(a);
		String script = HzMcp.str(a, "script");
		if (script != null && !script.isBlank()) return memData -> HzCli.scriptValue(HzMcp.normalize(script), memData);
		throw new HzMcp.ToolError("Give what to run: message (a handler, as run_handler sends it), expression (as evaluate) or script (statements, as run_script)"
			+ " - profile also seconds (of play)");
	}
	private static boolean present(Map<String, Object> a, String k) { String v = HzMcp.str(a, k); return v != null && !v.isBlank(); }

	/** The watching for the tool (objects found by v: on the script thread, or the app's event thread) */
	static Watch forTool(HzMcp v, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		return tool.equals("profile") ? new Profiler(HzMcp.bool(a, "lines", false), Math.max(1, Math.min(200, HzMcp.num(a, "limit", 20))))
			: Recorder.of(v, a);
	}

	/** A probe for one tool's run, and what it found for the reply */
	abstract static class Watch implements ScriptDebugger.Probe {
		private volatile boolean armed;
		final long started = System.nanoTime();
		long armedAt, ended;
		/** From now on (the run starts): the runs are watched */
		synchronized void arm() { armed = true; armedAt = System.nanoTime(); ScriptDebugger.probe = this; }
		/** The run has ended: no more watching */
		void disarm() {
			synchronized (this) { if (ended == 0) ended = System.nanoTime(); armed = false; }
			if (ScriptDebugger.probe == this) ScriptDebugger.probe = null;
		}
		boolean armed() { return armed; }
		/** The work, watched from its start */
		CliSession.ScriptWork around(CliSession.ScriptWork w) { return memData -> { arm(); return w.run(memData); }; }
		/** What it found, into the run's reply */
		abstract void report(Map<String, Object> m);
		/** The run was ended at a hit as asked (stopAtHit): not an error of the run's */
		boolean stoppedAsAsked() { return false; }
		/** The run's outcome: ended at a hit as asked, it did what it was asked to (no error, no abort) */
		CliSession.Outcome settle(CliSession.Outcome o) {
			if (o != null && stoppedAsAsked()) { o.error = null; o.cancelled = false; o.timedOut = false; }
			return o;
		}
		public void stopped(OObject object, int line, MemoryData memData) {}
		public void error(OObject object, int line, MemoryData memData, String message) {}
	}

	// ------------------------------------------------------------------------------------------------ debug_run

	/** debug_run's watching: breakpoints, watch expressions, the trace, the error, where it stopped */
	static final class Recorder extends Watch {
		/** Breakpoints at lines (0-based) of a script's owner, and at the start of a handler (lower case) */
		private final Map<OObject, Map<Integer, Break>> lines = new IdentityHashMap<>();
		private final Map<OObject, Map<String, Break>> handlers = new IdentityHashMap<>();
		private final List<Break> all = new ArrayList<>();
		private final List<String> watch;
		private final int maxHits, stopAtHit, traceMax;
		private final boolean trace;
		private final List<Map<String, Object>> hits = new ArrayList<>();
		private final List<Map<String, Object>> steps = new ArrayList<>();
		private int hitCount, stepCount;
		private Map<String, Object> errorState, stoppedState;
		private boolean stoppedByUs, inside;
		/** The trace's handlers: their last step and the variables then */
		private final Map<MemoryData, Object[]> traced = new IdentityHashMap<>();

		private static final class Break {
			final OObject object; final int line; final String handler, when, label;
			int hits;
			Break(OObject object, int line, String handler, String when, String label) { this.object = object; this.line = line; this.handler = handler; this.when = when; this.label = label; }
		}

		/** debug_start's pauses (null: debug_run, which never waits) */
		private final HzMcpPause pausing;

		private Recorder(List<String> watch, int maxHits, int stopAtHit, boolean trace, int traceMax, HzMcpPause pausing) {
			this.watch = watch; this.maxHits = maxHits; this.stopAtHit = stopAtHit; this.trace = trace; this.traceMax = traceMax;
			this.pausing = pausing;
		}

		static Recorder of(HzMcp v, Map<String, Object> a) throws HzMcp.ToolError { return of(v, a, null); }

		/** debug_run's watching, or debug_start's (pausing: it waits at its breakpoints and steps) */
		static Recorder of(HzMcp v, Map<String, Object> a, HzMcpPause pausing) throws HzMcp.ToolError {
			List<String> watch = new ArrayList<>();
			for (Object w : LspJson.list(a, "watch")) if (w != null && !String.valueOf(w).isBlank()) watch.add(HzMcp.normalize(String.valueOf(w)));
			if (watch.size() > 20) throw new HzMcp.ToolError("watch: at most 20 expressions");
			Object tr = a.get("trace");
			boolean trace = tr instanceof Boolean b ? b : tr instanceof Number;
			int traceMax = tr instanceof Number n ? n.intValue() : 200;
			if (trace && (traceMax < 1 || traceMax > 5000)) throw new HzMcp.ToolError("trace: true (200 statements) or the most statements to note, 1 to 5000");
			int maxHits = HzMcp.num(a, "maxHits", 20);
			if (maxHits < 1 || maxHits > 500) throw new HzMcp.ToolError("maxHits: 1 to 500 (default 20)");
			int stopAtHit = HzMcp.num(a, "stopAtHit", 0);
			if (stopAtHit < 0) throw new HzMcp.ToolError("stopAtHit: the hit (1 on) at which the run ends; 0 or none: it runs on");
			Recorder r = new Recorder(watch, maxHits, stopAtHit, trace, traceMax, pausing);
			List<?> bps = LspJson.list(a, "breakpoints");
			if (bps.size() > 100) throw new HzMcp.ToolError("breakpoints: at most 100");
			for (Object b : bps) {
				if (!(b instanceof Map<?, ?>)) throw new HzMcp.ToolError("A breakpoint is {\"object\": a key or a reference, \"line\": n} or {\"object\": …, \"handler\": name}, with \"when\": an expression if it should stop only then");
				@SuppressWarnings("unchecked") Map<String, Object> bm = (Map<String, Object>) b;
				String ref = HzMcp.str(bm, "object");
				if (ref == null || ref.isBlank()) throw new HzMcp.ToolError("A breakpoint needs its object (a key such as card:3001:button:2, or a reference)");
				OObject o = v.objectOf(ref);
				String when = HzMcp.str(bm, "when");
				if (when != null && when.isBlank()) when = null;
				String handler = HzMcp.str(bm, "handler");
				if (handler != null && !handler.isBlank()) {
					String h = handler.trim().toLowerCase(Locale.ROOT);
					if (!handles(o, h)) throw new HzMcp.ToolError(label(o) + " has no handler " + handler.trim() + " (list_scripts lists the handlers)");
					Break br = new Break(o, -1, h, when, label(o) + " " + handler.trim());
					r.handlers.computeIfAbsent(o, k -> new HashMap<>()).put(h, br);
					r.all.add(br);
					continue;
				}
				int line = HzMcp.num(bm, "line", 0);
				int count = o.scriptList == null ? 0 : o.scriptList.size();
				if (line < 1 || line > count) throw new HzMcp.ToolError("line " + line + " is not in the script of " + label(o) + " (lines 1 to " + count + "; get_script with line_numbers shows them)");
				String text = o.scriptList.get(line - 1).trim();
				if (text.isEmpty() || text.startsWith("--")) throw new HzMcp.ToolError("line " + line + " of " + label(o) + " is " + (text.isEmpty() ? "empty" : "a comment") + ": a breakpoint goes on a statement");
				Break br = new Break(o, line - 1, null, when, label(o) + " line " + line);
				r.lines.computeIfAbsent(o, k -> new HashMap<>()).put(line - 1, br);
				r.all.add(br);
			}
			if (r.all.isEmpty() && !trace && watch.isEmpty() && pausing == null)
				throw new HzMcp.ToolError("Give breakpoints, trace or watch (else run_handler, evaluate and run_script run it the same; an error's variables come with any of them)");
			if (pausing != null) pausing.firstStop(r.all.isEmpty()); // (no breakpoints: it waits at the first statement)
			return r;
		}
		private static boolean handles(OObject o, String lower) {
			if (o.scriptList == null) return false;
			for (String l : o.scriptList) {
				String[] w = l.trim().toLowerCase(Locale.ROOT).split("\\s+");
				if (w.length >= 2 && (w[0].equals("on") || w[0].equals("function") || w[0].equals("getprop") || w[0].equals("setprop") || w[0].equals("private"))
					&& (w[1].equals(lower) || w[0].equals("private") && w.length >= 3 && w[2].equals(lower))) return true;
			}
			return false;
		}

		@Override public boolean statements() { return pausing != null || !lines.isEmpty() || trace; }

		@Override public synchronized void entered(ScriptDebugger.Frame frame) {
			if (!armed() || inside || frame.code == null) return;
			Map<String, Break> hs = handlers.get(frame.code);
			if (hs == null) return;
			Break b = hs.get(frame.message == null ? "" : frame.message.toLowerCase(Locale.ROOT));
			if (b != null) hit(b, frame.code, -1, frame.memData, frame);
		}

		@Override public synchronized void left(ScriptDebugger.Frame frame) {
			if (!trace || frame.memData == null) return;
			Object[] t = traced.remove(frame.memData);
			if (t != null) changed(t, frame.memData);
		}

		@Override public synchronized void statement(OObject object, int line, MemoryData memData) {
			if (!armed() || inside) return;
			if (trace) step(object, line, memData);
			Map<Integer, Break> ls = lines.get(object);
			Break b = ls == null ? null : ls.get(line);
			if (b != null && hit(b, object, line, memData, ScriptDebugger.currentFrame())) return;
			if (pausing != null && pausing.stepsHere(ScriptDebugger.depth())) pauseHere("step", object, line, memData, ScriptDebugger.currentFrame(), null);
		}

		@Override public synchronized void stopped(OObject object, int line, MemoryData memData) {
			if (!armed() || stoppedByUs || stoppedState != null || inside || pausing != null && pausing.stopAsked()) return;
			stoppedState = state(object, line, memData, ScriptDebugger.currentFrame(), false);
		}

		@Override public synchronized void error(OObject object, int line, MemoryData memData, String message) {
			if (!armed() || stoppedByUs || errorState != null || inside || pausing != null && pausing.stopAsked()) return;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("message", message == null ? "" : message);
			m.putAll(state(object, line, memData, ScriptDebugger.currentFrame(), true));
			errorState = m;
			if (pausing != null && pausing.stopOnError && !pausing.stopAsked())
				pauseHere("error", object, line, memData, ScriptDebugger.currentFrame(), message == null ? "" : message);
		}

		/** A breakpoint reached (its when true): noted; debug_start waits there (true) */
		private boolean hit(Break b, OObject object, int line, MemoryData memData, ScriptDebugger.Frame frame) {
			if (stoppedByUs) return false;
			if (b.when != null) {
				String v = evaluate(b.when, memData, frame);
				if (!v.trim().equalsIgnoreCase("true")) return false;
			}
			b.hits++;
			hitCount++;
			if (pausing != null) {
				pauseHere("breakpoint " + b.label + (b.when != null ? " when " + b.when : ""), object, line, memData, frame, null);
				return true;
			}
			if (hits.size() < maxHits) {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("hit", hitCount);
				m.put("breakpoint", b.label);
				m.putAll(state(object, line, memData, frame, true));
				hits.add(m);
			}
			if (stopAtHit > 0 && hitCount >= stopAtHit) {
				stoppedByUs = true;
				TTalk.stop = true; // (only the run ends: requestUserAbort would hold the stack's idle messages back too, in the app
				                   //  until the user's next click or key)
			}
			return false;
		}

		/** debug_start: the run waits here (on the script thread) until debug_step or debug_stop; debug_evaluate looks at the
		 *  handler's variables meanwhile */
		private void pauseHere(String reason, OObject object, int line, MemoryData memData, ScriptDebugger.Frame frame, String error) {
			Map<String, Object> st = state(object, line, memData, frame, true);
			if (error != null) st.put("error", error);
			pausing.pause(reason, st, ScriptDebugger.depth(), new HzMcpPause.Here() {
				@Override public String evaluate(String expression) { return Recorder.this.evaluate(HzMcp.normalize(expression), memData, frame); }
				@Override public boolean set(String name, String value) { return setVariable(memData, name, value); }
				@Override public Map<String, Object> state() {
					Map<String, Object> now = Recorder.this.state(object, line, memData, frame, true);
					if (error != null) now.put("error", error);
					return now;
				}
			});
		}

		/** A variable of the paused handler (else a global) given a value; false: none of that name */
		private static boolean setVariable(MemoryData memData, String name, String value) {
			String key = name.trim().toLowerCase(Locale.ROOT);
			if (memData != null) {
				for (int i = 0; i < memData.nameList.size() && i < memData.valueList.size(); i++)
					if (key.equals(memData.nameList.get(i))) { memData.valueList.set(i, value); return true; }
				if (memData.globals == null || !memData.globals.contains(key)) return false;
			}
			MemoryData g = TTalk.globalData;
			for (int i = 0; i < g.nameList.size() && i < g.valueList.size(); i++)
				if (key.equals(g.nameList.get(i))) { g.valueList.set(i, value); return true; }
			return false;
		}

		/** Where the run is: the object, handler, line and statement; the handlers that called it; the variables, globals,
		 *  parameters and watch expressions (with) */
		private Map<String, Object> state(OObject object, int line, MemoryData memData, ScriptDebugger.Frame frame, boolean with) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("object", label(object));
			if (frame != null && frame.memData == memData && frame.message != null) m.put("handler", frame.message);
			if (line >= 0) {
				m.put("line", line + 1);
				if (object.scriptList != null && line < object.scriptList.size()) m.put("statement", shortText(object.scriptList.get(line).trim(), 160));
			} else m.put("at", "the start of the handler");
			m.put("calls", calls());
			if (memData != null) {
				m.put("variables", variables(memData));
				Map<String, Object> g = globals(memData);
				if (!g.isEmpty()) m.put("globals", g);
				if (memData.params != null && memData.params.length > 0) {
					List<Object> ps = new ArrayList<>();
					for (String p : memData.params) ps.add(shortText(p, VALUE_CHARS));
					m.put("params", ps);
				}
			}
			if (with && !watch.isEmpty()) {
				Map<String, Object> w = new LinkedHashMap<>();
				for (String e : watch) w.put(e, evaluate(e, memData, frame));
				m.put("watch", w);
			}
			return m;
		}

		/** An expression's value in the handler (its variables seen), "error: …" when it fails; its own statements are not
		 *  watched, and an error in it is not the run's */
		private String evaluate(String expr, MemoryData memData, ScriptDebugger.Frame frame) {
			OObject me = frame != null ? frame.object : HZ.stack() == null ? null : HZ.stack().curCard;
			boolean was = inside;
			inside = true;
			TTalk.quietErrors++;
			try {
				String v = TTalk.evaluateValueText(expr, memData == null ? CliSession.newMemory() : memData, me, me);
				return shortText(v == null ? "" : v, VALUE_CHARS);
			} catch (xTalkException | RuntimeException e) {
				return "error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
			} finally {
				TTalk.quietErrors--;
				inside = was;
			}
		}

		/** One statement of the trace; the variables the handler's previous statement changed go on that one */
		private void step(OObject object, int line, MemoryData memData) {
			stepCount++;
			Object[] t = memData == null ? null : traced.get(memData);
			if (t != null) changed(t, memData);
			if (steps.size() >= traceMax) { if (memData != null) traced.remove(memData); return; }
			Map<String, Object> s = new LinkedHashMap<>();
			s.put("object", label(object));
			ScriptDebugger.Frame f = ScriptDebugger.currentFrame();
			if (f != null && f.memData == memData && f.message != null) s.put("handler", f.message);
			s.put("line", line + 1);
			if (object.scriptList != null && line < object.scriptList.size()) s.put("statement", shortText(object.scriptList.get(line).trim(), 100));
			steps.add(s);
			if (memData != null) traced.put(memData, new Object[] {s, values(memData)});
		}
		/** What changed since the step t was noted, on that step */
		private void changed(Object[] t, MemoryData memData) {
			@SuppressWarnings("unchecked") Map<String, Object> s = (Map<String, Object>) t[0];
			@SuppressWarnings("unchecked") Map<String, String> before = (Map<String, String>) t[1];
			Map<String, String> now = values(memData);
			Map<String, Object> diff = new LinkedHashMap<>();
			for (Map.Entry<String, String> e : now.entrySet())
				if (!e.getValue().equals(before.get(e.getKey()))) diff.put(e.getKey(), shortText(e.getValue(), 100));
			if (!diff.isEmpty()) s.put("changed", diff);
		}
		/** The handler's variables and the globals it declared ("global name"), as text */
		private static Map<String, String> values(MemoryData memData) {
			Map<String, String> m = new LinkedHashMap<>();
			int n = Math.min(memData.nameList.size(), MAX_VARIABLES);
			for (int i = 0; i < n && i < memData.valueList.size(); i++) m.put(memData.nameList.get(i), String.valueOf(memData.valueList.get(i)));
			if (memData.globals != null) for (String g : memData.globals) m.put("global " + g, globalValue(g));
			return m;
		}

		@Override synchronized void report(Map<String, Object> m) {
			Map<String, Object> d = new LinkedHashMap<>();
			if (!all.isEmpty()) {
				d.put("hitCount", hitCount);
				if (pausing == null) { // (debug_start gave each where it waited)
					d.put("hits", hits);
					if (hitCount > hits.size()) d.put("hitsNote", "the first " + hits.size() + " of " + hitCount + " hits (maxHits)");
				}
				List<String> never = new ArrayList<>();
				for (Break b : all) if (b.hits == 0) never.add(b.label + (b.when != null ? " when " + b.when : ""));
				if (!never.isEmpty()) d.put("neverHit", never);
			} else if (!watch.isEmpty() && !trace) d.put("note", "no breakpoints: the watch expressions are given where the run was stopped or failed");
			if (trace) {
				d.put("trace", steps);
				d.put("statements", stepCount);
				if (stepCount > steps.size()) d.put("traceNote", "the first " + steps.size() + " of " + stepCount + " statements (trace: a larger number notes more)");
			}
			if (stoppedByUs) d.put("stopped", "the run was ended at hit " + stopAtHit + " (stopAtHit), as Command-period ends it: what came after did not run");
			if (pausing != null) {
				d.put("ended", true);
				d.put("pauses", pausing.pauses());
				if (pausing.stopAsked()) d.put("stopped", "the run was ended at its pause (debug_stop), as Command-period ends it: what came after did not run");
			}
			if (errorState != null) d.put("error", errorState);
			if (stoppedState != null) d.put("stoppedAt", stoppedState);
			d.put("note2", "watched without compiled code: slower than a usual run");
			m.put("debug", d);
		}
		@Override boolean stoppedAsAsked() { return stoppedByUs || pausing != null && pausing.stopAsked(); }
	}

	// ------------------------------------------------------------------------------------------------ profile

	/** profile's watching: the time in each handler (and line), its own and with what it called */
	static final class Profiler extends Watch {
		private final boolean lines;
		private final int limit;
		private static final class Stat { final String object, handler; final OObject owner; final int line; long calls, selfNs, totalNs; int active;
			Stat(String object, String handler, OObject owner, int line) { this.object = object; this.handler = handler; this.owner = owner; this.line = line; } }
		private static final class Running { final ScriptDebugger.Frame frame; final Stat handler; final long at; final boolean outermost; Stat line;
			Running(ScriptDebugger.Frame frame, Stat handler, long at, boolean outermost) { this.frame = frame; this.handler = handler; this.at = at; this.outermost = outermost; } }
		private final Map<OObject, Map<String, Stat>> handlers = new IdentityHashMap<>();
		private final Map<OObject, Map<Integer, Stat>> lineStats = new IdentityHashMap<>();
		private final ArrayList<Running> stack = new ArrayList<>();
		private long last, outsideNs;

		Profiler(boolean lines, int limit) { this.lines = lines; this.limit = limit; }

		@Override synchronized void arm() { super.arm(); last = System.nanoTime(); }
		@Override public boolean statements() { return lines; }

		private void charge(long now) {
			long d = now - last;
			last = now;
			if (stack.isEmpty()) { outsideNs += d; return; }
			Running r = stack.get(stack.size() - 1);
			r.handler.selfNs += d;
			if (r.line != null) r.line.selfNs += d;
		}

		@Override public synchronized void entered(ScriptDebugger.Frame frame) {
			if (!armed()) return;
			long now = System.nanoTime();
			charge(now);
			OObject owner = frame.code == null ? frame.object : frame.code;
			String h = frame.message == null ? "?" : frame.message;
			Stat s = handlers.computeIfAbsent(owner, k -> new HashMap<>()).computeIfAbsent(h.toLowerCase(Locale.ROOT),
				k -> new Stat(label(owner), (frame.isFunction ? "function " : "") + h, owner, -1));
			s.calls++;
			stack.add(new Running(frame, s, now, s.active++ == 0));
		}

		@Override public synchronized void left(ScriptDebugger.Frame frame) {
			if (!armed()) return;
			long now = System.nanoTime();
			charge(now);
			for (int i = stack.size() - 1; i >= 0; i--) {
				Running r = stack.get(i);
				if (r.frame != frame) continue;
				while (stack.size() > i) {
					Running x = stack.remove(stack.size() - 1);
					x.handler.active--;
					if (x.outermost) x.handler.totalNs += now - x.at;
				}
				return;
			}
		}

		@Override public synchronized void statement(OObject object, int line, MemoryData memData) {
			if (!armed() || !lines) return;
			charge(System.nanoTime());
			if (stack.isEmpty()) return;
			Stat s = lineStats.computeIfAbsent(object, k -> new HashMap<>()).computeIfAbsent(line, k -> new Stat(label(object), null, object, line));
			s.calls++;
			stack.get(stack.size() - 1).line = s;
		}

		@Override synchronized void report(Map<String, Object> m) {
			long end = ended != 0 ? ended : System.nanoTime();
			charge(end);
			Map<String, Object> p = new LinkedHashMap<>();
			long ran = end - armedAt, inHandlers = 0;
			List<Stat> hs = new ArrayList<>();
			for (Map<String, Stat> x : handlers.values()) hs.addAll(x.values());
			for (Stat s : hs) inHandlers += s.selfNs;
			hs.sort((x, y) -> Long.compare(y.selfNs, x.selfNs));
			p.put("ranMs", ms(ran));
			p.put("inHandlersMs", ms(inHandlers));
			p.put("outsideHandlersMs", ms(Math.max(0, ran - inHandlers)));
			List<Object> out = new ArrayList<>();
			for (Stat s : hs.subList(0, Math.min(limit, hs.size()))) {
				Map<String, Object> e = LspJson.obj("handler", s.handler, "object", s.object, "calls", s.calls, "selfMs", ms(s.selfNs), "totalMs", ms(s.totalNs));
				e.put("avgMs", ms(s.calls == 0 ? 0 : s.totalNs / s.calls));
				out.add(e);
			}
			p.put("handlers", out);
			if (hs.size() > limit) p.put("handlersNote", hs.size() + " handlers ran; the " + limit + " with the most time of their own (limit)");
			if (lines) {
				List<Stat> ls = new ArrayList<>();
				for (Map<Integer, Stat> x : lineStats.values()) ls.addAll(x.values());
				ls.sort((x, y) -> Long.compare(y.selfNs, x.selfNs));
				List<Object> lo = new ArrayList<>();
				for (Stat s : ls.subList(0, Math.min(limit, ls.size()))) {
					Map<String, Object> e = LspJson.obj("object", s.object, "line", s.line + 1, "count", s.calls, "selfMs", ms(s.selfNs));
					if (s.owner.scriptList != null && s.line < s.owner.scriptList.size()) e.put("statement", shortText(s.owner.scriptList.get(s.line).trim(), 100));
					lo.add(e);
				}
				p.put("lines", lo);
				p.put("note", "timed without compiled code (lines: true): each line is timed, all of it runs slower than usual; "
					+ "selfMs is a line's or handler's own time, totalMs a handler's with what it called");
			} else p.put("note", "timed as it usually runs (compiled code too): selfMs is a handler's own time, totalMs with what it called; "
				+ "a handler that compiled code calls inside itself counts as its caller's. lines: true times each line (without compiled code)");
			m.put("profile", p);
		}
		private static double ms(long ns) { return Math.round(ns / 1e4) / 100.0; }
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** The handlers running now, outermost first: object, handler, line (1-based; absent: not known) */
	static List<Object> calls() {
		List<Object> out = new ArrayList<>();
		for (Object[] f : ScriptDebugger.frameSnapshot()) {
			OObject code = (OObject) f[1];
			Map<String, Object> m = LspJson.obj("object", label(code == null ? (OObject) f[0] : code), "handler", f[2]);
			if (code != null && f[0] != code && f[0] != null) m.put("me", label((OObject) f[0]));
			int line = (Integer) f[3];
			if (line >= 0) m.put("line", line + 1);
			out.add(m);
		}
		return out;
	}

	/** The handler's local variables, as text (the first MAX_VARIABLES) */
	static Map<String, Object> variables(MemoryData memData) {
		Map<String, Object> m = new LinkedHashMap<>();
		int n = memData.nameList.size();
		for (int i = 0; i < n && i < memData.valueList.size() && i < MAX_VARIABLES; i++) m.put(memData.nameList.get(i), shortText(String.valueOf(memData.valueList.get(i)), VALUE_CHARS));
		if (n > MAX_VARIABLES) m.put("…", (n - MAX_VARIABLES) + " more");
		return m;
	}
	/** The globals the handler declared, with their values */
	static Map<String, Object> globals(MemoryData memData) {
		Map<String, Object> m = new LinkedHashMap<>();
		Set<String> gs = memData.globals;
		if (gs != null) for (String g : gs) { if (m.size() >= MAX_VARIABLES) break; m.put(g, shortText(globalValue(g), VALUE_CHARS)); }
		return m;
	}
	static String globalValue(String name) {
		MemoryData g = TTalk.globalData;
		int i = g.indexOfName(name.toLowerCase(Locale.ROOT));
		return i >= 0 && i < g.valueList.size() ? String.valueOf(g.valueList.get(i)) : "";
	}

	static String label(OObject o) {
		if (o == null) return "?";
		String k = HzMcp.key(o);
		return k != null ? k : CliSession.describe(o);
	}

	static String shortText(String s, int max) {
		if (s == null) return "";
		return s.length() <= max ? s : s.substring(0, max) + "… (" + s.length() + " characters)";
	}
}
