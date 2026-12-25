import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * One run of the command line (HzCli): HyperZebra's headless core (the one the browser player runs: no windows, its own
 * message loop on this thread) with a stack opened from a copy, so that nothing a script does is written to the
 * user's file. Scripts run through {@link #runScript}, which gives back the first script error with its place, and stops
 * a script that runs longer than the time limit.
 */
final class CliSession {
	/** The process's own output, kept before the interpreter's prints are taken aside */
	final PrintStream out, err;
	/** What the interpreter prints for itself (stack traces, "Error occurred at:"): shown only with --verbose */
	final ByteArrayOutputStream engineLog = new ByteArrayOutputStream();
	final boolean verbose;
	final CliUiHost ui = CliUiHost.make();
	/** The time limit of one script, in milliseconds (0: none) */
	long timeoutMillis = 60_000;
	private Path workDir;
	/** the work folder's canonical path (where the copies are) */
	private volatile String workCanonical;
	private final java.util.Map<String, File> copies = new java.util.HashMap<>();
	/** each copy made (its canonical path) and the user's stack it is of */
	private final java.util.Map<String, File> originals = new java.util.concurrent.ConcurrentHashMap<>();
	/** the user's stack (canonical path) as it was when copied: its size and time (stampOf) */
	private final java.util.Map<String, String> stamps = new java.util.HashMap<>();

	/** A script error where it happened: the statement's object and line (0-based), and the handlers running then */
	static final class ScriptError {
		String message;
		OObject object;
		ArrayList<String> script;
		int line = -1;
		String statement = "";
		List<Object[]> frames = new ArrayList<>();
		boolean timedOut;
		/** the exception itself (a test's assertion: HzTest.Failure) */
		xTalkException cause;
	}

	private volatile ScriptError firstError;
	private volatile boolean timedOut;

	/** The error as TTalk.scriptErrorListener tells it, with the handlers running then (on the script thread); also the live
	 *  link's runs in the app (LiveRun) */
	static ScriptError scriptError(xTalkException e, OObject object, ArrayList<String> script, int line, boolean timedOut) {
		ScriptError s = new ScriptError();
		s.message = e.getMessage() == null ? "" : e.getMessage();
		s.cause = e;
		s.object = object;
		s.script = script;
		s.line = line;
		if (script != null && line >= 0 && line < script.size()) s.statement = script.get(line).trim();
		s.frames = ScriptDebugger.frameSnapshot();
		s.timedOut = timedOut;
		return s;
	}

	CliSession(boolean verbose) {
		this.out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
		this.err = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true, StandardCharsets.UTF_8);
		this.verbose = verbose;
	}

	/** The core set up as the browser player's: its own platform (waits take no real time unless realTime), no windows. */
	void setUp(String lang, boolean realTime) throws Exception {
		// the interpreter's own prints go aside (to stderr with --verbose): standard output is the run's output alone
		OutputStream aside = verbose ? err : engineLog;
		PrintStream engine = new PrintStream(new OutputStream() {
			@Override public void write(int b) throws IOException { synchronized (engineLog) { aside.write(b); } }
			@Override public void write(byte[] b, int off, int len) throws IOException { synchronized (engineLog) { aside.write(b, off, len); } }
		}, true, StandardCharsets.UTF_8);
		System.setOut(engine);
		System.setErr(engine);

		if (realTime) Platform.set(ui.realTimePlatform());
		else Platform.set(new PortablePlatform());
		Host.set(new HeadlessHost());
		UiHost.set(ui);
		MenuNodes.set(new PlainMenus());
		BuiltInExtensions.installAll();
		ui.installDesktop();
		// the stacks the scripts go to, open or use are read from copies as well (HeadlessStacks.opening; scripts see them as
		// the user's stacks: CliUiHost.originals), and what a stack left changed is kept for the session as HyperCard keeps it
		// (PlayerSaving.keptInSession): nothing of the user's is written, nothing is written beside the user's stacks
		HeadlessStacks.opening = this::copyForScripts;
		PlayerSaving.keptInSession = true;
		ui.originals = this::originalOf;
		HZ.setIntl(new International(lang));
		TTalk.errorDialogForTest = () -> TTalk.ERROR_CANCEL;
		TTalk.lockErrorDialogs = true;
		TTalk.scriptErrorListener = (e, object, script, line) -> {
			if (firstError != null) return;
			firstError = scriptError(e, object, script, line, timedOut);
		};
		Dialogues.atOnce = true; // (a dialogue waits for advance dialogue, not for its letters or its ! wait: no time goes by here)
		TalkPump.start();
		Runtime.getRuntime().addShutdownHook(new Thread(this::removeWorkDir, "hz: work folder"));
		// the save data the scripts write (savedValue, save game: SaveData) goes to this run's work folder, as the stack is a
		// copy: a run must not change a player's saves (best scores …). HZ_JAVA_OPTIONS=-Dhz.saves.dir=<folder> chooses another.
		if (System.getProperty("hz.saves.dir") == null) System.setProperty("hz.saves.dir", workDir().resolve("saves").toString());
	}

	/** This run's work folder (the copies, the save data), made when first needed; removed when the process ends */
	private Path workDir() throws IOException {
		if (workDir == null) {
			workDir = Files.createTempDirectory("hz-cli-");
			workCanonical = workDir.toFile().getCanonicalPath();
		}
		return workDir;
	}

	/** The copy a stack the scripts open is read from (HeadlessStacks.opening): this run's copy of it, made the first time;
	 *  a stack in the work folder (a copy already) as it is. A stack that cannot be copied is not opened (not the user's file). */
	private synchronized File copyForScripts(File f) {
		File g = f.getAbsoluteFile();
		if (g.getName().equals("_stack.xml") && g.getParentFile() != null) g = g.getParentFile();
		if (!g.exists() || inWorkDir(g)) return f;
		try {
			// the copy made before, unless the user's stack has changed since (another copy then, as the file has it now: hz mcp's
			// save_stack wrote it, or the user did; what the session kept of it is then not read, being of the stack before)
			String key = g.getCanonicalPath();
			File known = copies.get(key);
			if (known != null && stampOf(g).equals(stamps.get(key))) return known;
			return copyOf(g, true);
		} catch (IOException | RuntimeException e) {
			err.println("hz: could not copy the stack " + g + " to open it: " + e.getMessage());
			return new File(workCanonical == null ? g.getPath() + ".not-copied" : workCanonical + File.separator + "not-copied");
		}
	}

	private boolean inWorkDir(File f) {
		String w = workCanonical;
		if (w == null) return false;
		String p = canonicalPath(f);
		return p.equals(w) || p.startsWith(w + File.separator);
	}

	private static String canonicalPath(File f) {
		try { return f.getCanonicalPath(); } catch (IOException | RuntimeException e) { return f.getAbsolutePath(); }
	}

	/** A stack's file as it is: its size and time (a folder's: its stack file's, which every save writes) */
	private static String stampOf(File f) {
		if (f.isFile()) return f.length() + "@" + f.lastModified();
		StringBuilder b = new StringBuilder("dir");
		for (String n : new String[] {"_stack.xml", "stack.xml", StackText.MARKER}) {
			File m = new File(f, n);
			if (m.isFile()) b.append(' ').append(n).append(m.length()).append('@').append(m.lastModified());
		}
		return b.toString();
	}

	/** The user's stack a path in one of this run's copies stands for (the copy, a file in it, hz mcp's folder it is read
	 *  through: …/_unpacked/X.hzb), or null for any other path */
	File originalOf(File f) {
		String w = workCanonical;
		if (f == null || w == null || originals.isEmpty()) return null;
		File g = f.getAbsoluteFile();
		File packed = HeadlessStacks.packedOf(g);
		if (packed != null) g = packed;
		String p = canonicalPath(g);
		if (!p.startsWith(w + File.separator)) return null;
		for (File d = new File(p); d != null && !d.getPath().equals(w); d = d.getParentFile()) {
			File o = originals.get(d.getPath());
			if (o != null) return o;
		}
		return null;
	}

	/** A copy of the stack (an .hzb folder or file, or a HyperZebra stack's _stack.xml) in this run's work folder: opened
	 *  instead of the file, so that what the scripts change stays there. One copy per stack and run (fresh: new copy). */
	synchronized File copyOf(File stack, boolean fresh) throws IOException {
		File f = stack.getAbsoluteFile();
		if (f.getName().equals("_stack.xml") && f.getParentFile() != null) f = f.getParentFile();
		if (!f.exists()) throw new IOException("No such stack: " + stack.getPath());
		String key = f.getCanonicalPath();
		File known = copies.get(key);
		if (known != null && !fresh) return known;
		Path into = workDir().resolve("s" + copies.size() + "-" + System.nanoTime());
		Files.createDirectories(into);
		Path to = into.resolve(f.getName());
		copyTree(f.toPath(), to);
		File copy = to.toFile();
		copies.put(key, copy);
		originals.put(canonicalPath(copy), f);
		stamps.put(key, stampOf(f));
		return copy;
	}

	/** A new empty folder named name in this run's work folder (hz mcp's new_stack writes the stack there before packing it) */
	File scratchFolder(String name) throws IOException {
		Path into = workDir().resolve("new-" + System.nanoTime()).resolve(name);
		Files.createDirectories(into);
		return into.toFile();
	}

	/** A new empty stack (one background, one card, 512 x 342) in the work folder, for tests that need no stack of their own */
	File blankStack(boolean fresh) throws IOException {
		File known = copies.get("(blank)");
		if (known != null && !fresh) return known;
		File hzb = workDir().resolve("blank-" + System.nanoTime()).resolve("Untitled.hzb").toFile();
		hzb.mkdirs();
		OStack keep = HZ.stack();
		try {
			OStack stack = NewStack.make(null, new File(hzb, "_stack.xml"), 512, 342, 3001, 2305, 0, null);
			HZ.setStack(stack);
			stack.name = "Untitled";
			for (int i = 0; i < stack.Pattern.length; i++) stack.Pattern[i] = ""; // (HyperCard's own patterns)
			if (!XMLwrite.withoutAutosave(stack).saveStackNow()) throw new IOException("Cannot make an empty stack in " + hzb);
		} finally {
			HZ.setStack(keep);
		}
		copies.put("(blank)", hzb);
		return hzb;
	}

	/** What the copy holds now (names, sizes, times): a test that wrote into it gets a fresh copy for the next one */
	static String contents(File copy) {
		StringBuilder b = new StringBuilder();
		try (java.util.stream.Stream<Path> w = Files.walk(copy.toPath())) {
			w.sorted().forEach(p -> {
				File f = p.toFile();
				b.append(p).append(' ').append(f.length()).append(' ').append(f.lastModified()).append('\n');
			});
		} catch (IOException | java.io.UncheckedIOException e) {
			b.append("unreadable ").append(System.nanoTime());
		}
		return b.toString();
	}

	/** Opens the stack (a copy of it, see copyOf) as the current stack and shows its first card. With startUp, the opening
	 *  messages (startUp, openStack, openBackground, openCard) run, as when HyperCard opens it. */
	OStack open(File copy, boolean startUp) throws IOException {
		synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
		PlayerSaving.forgetKept(); // (a new start: the stacks the scripts left before open as their copies have them)
		OStack stack = new OStack();
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		if (!HeadlessStacks.open(stack, copy.getPath(), false)) throw new IOException("Cannot open the stack " + copy.getName());
		if (!startUp) synchronized (TTalk.messageList) { TTalk.messageList.clear(); }
		return stack;
	}

	/** Something to run on the script thread (this one): may throw a script error */
	interface ScriptWork { String run(MemoryData memData) throws xTalkException; }

	/** What a run gave: its value (the result, the function's value), the first script error (null: none) */
	static final class Outcome {
		String value = "";
		ScriptError error;
		boolean timedOut;
		/** stopped by cancel() (hz mcp: the client's notifications/cancelled) */
		boolean cancelled;
		boolean ok() { return error == null && !timedOut && !cancelled; }
	}

	/** set by cancel(), until the next run starts */
	private volatile boolean cancelled;
	/** While play runs: told how much of the stack's clock has played (nanos), at each turn (hz mcp's progress) */
	volatile java.util.function.LongConsumer playProgress;

	/**
	 * What happens at times of play's clock (hz mcp: keys pressed and let go, the pointer moving with its mouseEnter and
	 * mouseLeave, a click, a frame filmed: HzMcpPlay). On the script thread, between the messages.
	 */
	interface PlayHook {
		/** at each turn of the loop, before idle: the clock has played this far (nanos) */
		void at(long played);
		/** the time it wants its next turn at (nanos of the clock), or -1 */
		long next(long played);
		/** just before each idle message (mouseWithin goes with it, as the player sends it) */
		default void idle() {}
		/** the play has ended at this time (the last frame) */
		default void end(long played) {}
	}
	/** While play runs: its PlayHook, or null */
	volatile PlayHook playHook;

	/** Stops the run going on now, as Command-period does (any thread): its outcome says it was cancelled */
	void cancel() {
		cancelled = true;
		TTalk.stop = true;
		TTalk.requestUserAbort();
	}
	/** The end of a run: a cancel() during it in its outcome */
	private void ended(Outcome o) {
		if (!cancelled) return;
		o.cancelled = true;
		if (o.error == null) { o.error = new ScriptError(); o.error.message = "Cancelled"; }
		cancelled = false;
	}

	/**
	 * Runs work as a message of its own on the script thread (the core's: this thread), then whatever it queued (a send in
	 * 0 ticks, the messages of a go), under the time limit. The error is the first one the work met, at the statement that
	 * failed; a run stopped by the time limit gives an error that says so.
	 */
	Outcome runScript(ScriptWork work) {
		Outcome o = new Outcome();
		firstError = null;
		timedOut = false;
		cancelled = false;
		TTalk.stop = false;
		TTalk.resumeIdleMessages(); // (an earlier run's time limit or cancel held them back: no click comes here to undo it)
		Thread watchdog = startWatchdog();
		try {
			String[] value = {""};
			xTalkException[] thrown = {null};
			RuntimeException[] crashed = {null};
			TTalk.runOnScriptThread(() -> {
				MemoryData memData = newMemory();
				try { value[0] = work.run(memData); }
				catch (xTalkException e) { thrown[0] = e; }
				catch (RuntimeException e) { crashed[0] = e; }
			}, true);
			// in rounds, so that a handler that keeps queueing messages (send … to me, without a delay) still stops at the limit
			while (TalkPump.drain(1000) > 0) {
				if (timedOut || cancelled) { synchronized (TTalk.messageList) { TTalk.messageList.clear(); } break; }
			}
			o.value = value[0] == null ? "" : value[0];
			o.error = firstError;
			if (o.error == null && crashed[0] != null) {
				o.error = new ScriptError();
				o.error.message = "HyperZebra failed: " + crashed[0];
				if (verbose) crashed[0].printStackTrace(err);
			}
			if (o.error == null && thrown[0] != null) {
				o.error = new ScriptError();
				o.error.message = thrown[0].getMessage() == null ? "" : thrown[0].getMessage();
			}
		} finally {
			watchdog.interrupt();
			o.timedOut = timedOut;
			if (timedOut) {
				if (o.error == null) o.error = new ScriptError();
				o.error.timedOut = true;
				o.error.message = "Timed out after " + seconds(timeoutMillis) + " (--timeout)";
			}
			ended(o);
			TTalk.stop = false;
		}
		return o;
	}

	/** Works run one after another as runScript runs one, what each queued run before the next (keys typed in turn); stops at
	 *  the first that fails. The last one's outcome. */
	Outcome runInTurn(List<ScriptWork> works) {
		Outcome last = null;
		for (ScriptWork w : works) {
			last = runScript(w);
			if (!last.ok()) return last;
		}
		return last == null ? runQueued() : last;
	}

	/** A run of the messages queued now (the opening messages of a stack), as runScript. */
	Outcome runQueued() { return runScript(memData -> ""); }

	/**
	 * The stack runs on for nanos of its clock, as the player runs it (PlayerLoop.step, without input or drawing): idle every
	 * 100 ms (every 1/60 s while an idle handler takes it), the game loop's ticks (stepFrame to the 3D nodes, the sprites and
	 * the card; sprites moving, physics, particles: GameLoop), the timelines and card animations, the 3D clips, and the
	 * messages sent later (send … in 2 seconds). The clock moves by itself (a wait takes no real time) unless the platform is
	 * the real one (--real-time). Stops at the first script error, or at the time limit as runScript does. Gives the ticks run.
	 */
	Outcome play(long nanos, long[] framesRun) {
		Outcome o = new Outcome();
		firstError = null;
		timedOut = false;
		cancelled = false;
		TTalk.stop = false;
		TTalk.resumeIdleMessages(); // (an earlier run's time limit or cancel held them back: no click comes here to undo it)
		Thread watchdog = startWatchdog();
		Dialogues.atOnce = false; // (here time goes by: their letters and waits take it)
		try {
			Platform p = Platform.get();
			long played = 0, lastIdle = Long.MIN_VALUE / 2, idleHandlerAt = Long.MIN_VALUE / 2;
			long[] playedNow = {0};
			ui.playClock = () -> playedNow[0]; // (the sounds' times on the play's clock, as its inputs')
			// the ticks run (the frameCount counts them per card: a step that goes to another card starts it again)
			long frames = 0, counted = GameLoop.frameCount();
			while (true) {
				TalkPump.drain(1000);
				if (timedOut || cancelled || firstError != null) break;
				// hz mcp's touch: the fingers where the clock puts them, their messages (as the player's loop: PlayerLoop)
				boolean touching = HeadlessTouch.active();
				if (touching && HZ.stack() != null && HeadlessTouch.turn(HZ.stack().curCard)) {
					TalkPump.drain(1000);
					if (timedOut || cancelled || firstError != null) break;
				}
				// hz mcp's timed inputs, the pointer and the frames filmed (HzMcpPlay)
				PlayHook hook = playHook;
				if (hook != null) {
					hook.at(played);
					TalkPump.drain(1000);
					if (timedOut || cancelled || firstError != null) break;
				}
				OStack st = HZ.stack();
				OCard cd = st == null ? null : st.curCard;
				long now = p.nanoTime();
				long period = now - idleHandlerAt < 1_000_000_000L ? 16_666_667L : 100_000_000L;
				if (cd != null && TTalk.messageList.isEmpty() && now - lastIdle >= period) {
					lastIdle = now;
					long handled = TTalk.idleHandlerAt;
					if (hook != null) hook.idle();
					TTalk.CallMessage("idle", "", cd, true, false);
					TalkPump.drain(1000);
					if (TTalk.idleHandlerAt != handled) idleHandlerAt = now;
				}
				long step = GameLoop.poll(); // (queues the tick that is due)
				TalkPump.drain(1000);
				boolean animating = st != null && st.animations.tick();
				if (Scene3DPart.animateTick()) animating = true;
				if (timedOut || cancelled || firstError != null) break;
				long count = GameLoop.frameCount();
				frames += count >= counted ? count - counted : count;
				counted = count;
				if (played >= nanos) break;
				long next = Math.max(1_000_000L, period - (p.nanoTime() - lastIdle));
				if (step >= 0) next = Math.min(next, Math.max(1_000_000L, step));
				long due = TTalk.nanosToFirstDue();
				if (due > 0) next = Math.min(next, due);
				else if (due == 0) next = 1_000_000L; // (one due now: at the next turn, the clock moved a little so nothing spins)
				if (animating || touching || st != null && st.animations.showsRunning()) next = Math.min(next, 16_666_667L);
				if (hook != null) {
					long wanted = hook.next(played);
					if (wanted >= 0) next = Math.min(next, Math.max(1, wanted - played));
				}
				next = Math.max(1, Math.min(next, nanos - played));
				p.parkNanos(next);
				played += next;
				playedNow[0] = Math.min(played, nanos);
				java.util.function.LongConsumer told = playProgress;
				if (told != null) told.accept(Math.min(played, nanos));
			}
			framesRun[0] = frames;
			PlayHook hook = playHook;
			if (hook != null) hook.end(Math.min(played, nanos));
			o.error = firstError;
		} finally {
			Dialogues.atOnce = true;
			ui.playClock = null;
			watchdog.interrupt();
			o.timedOut = timedOut;
			if (timedOut) {
				if (o.error == null) o.error = new ScriptError();
				o.error.timedOut = true;
				o.error.message = "Timed out after " + seconds(timeoutMillis) + " (--timeout)";
			}
			ended(o);
			TTalk.stop = false;
		}
		return o;
	}

	/** Stops the running script at the time limit (as Command-period, even in a stack that cannot be aborted); if it does
	 *  not come back within 10 s more (held up outside the scripts), the run ends with exit code 124. */
	private Thread startWatchdog() {
		long limit = timeoutMillis;
		Thread t = new Thread(() -> {
			if (limit <= 0) return;
			// (the time a run waits at a pause of hz mcp's debugger does not count: held)
			long left = limit * 1_000_000L, before = System.nanoTime();
			try {
				while (left > 0) {
					Thread.sleep(Math.max(1, Math.min(100, left / 1_000_000L)));
					long now = System.nanoTime();
					if (!held) left -= now - before;
					before = now;
				}
			} catch (InterruptedException e) { return; }
			timedOut = true;
			TTalk.stop = true;
			TTalk.requestUserAbort();
			try { Thread.sleep(10_000); } catch (InterruptedException e) { return; }
			Runnable last = onHardTimeout;
			if (last != null) try { last.run(); } catch (RuntimeException ignored) {}
			err.println("hz: the script did not stop within 10 s of the time limit; giving up");
			Runtime.getRuntime().halt(124);
		}, "hz: time limit");
		t.setDaemon(true);
		t.start();
		return t;
	}
	/** The run waits at a pause of hz mcp's debugger (HzMcpPause): the time limit does not count meanwhile */
	volatile boolean held;
	/** What to do before the process ends at a hard time-out (the test runner writes its report) */
	volatile Runnable onHardTimeout;

	static MemoryData newMemory() {
		MemoryData m = new MemoryData();
		m.treeset = new java.util.TreeSet<String>();
		m.nameList = new ArrayList<String>();
		m.valueList = new ValueList();
		return m;
	}

	/** The globals emptied (a fresh run of the same process) */
	static void clearGlobals() {
		MemoryData g = TTalk.globalData;
		g.treeset = new java.util.TreeSet<String>();
		g.nameList = new ArrayList<String>();
		g.valueList = new ValueList();
		g.namesRemoved();
	}

	/** Where a script error was, as a reader finds it: "card button "OK" of card "Main", line 12" */
	static String place(OObject object, int line) {
		String where = describe(object);
		return line >= 0 ? where + ", line " + (line + 1) : where;
	}

	static String describe(OObject object) {
		if (object == null) return "a statement given to hz";
		try {
			String name = object.getShortName();
			if (object instanceof OStack) return "stack \"" + ((OStack) object).name + "\"";
			OObject owner = object.parent;
			if ((object instanceof OButton || object instanceof OField) && owner != null) return name + " of " + owner.getShortName();
			return name;
		} catch (RuntimeException e) {
			return object.objectType;
		}
	}

	static String seconds(long millis) {
		return millis % 1000 == 0 ? millis / 1000 + " s" : String.format(java.util.Locale.ROOT, "%.1f s", millis / 1000.0);
	}

	private void removeWorkDir() {
		Path w = workDir;
		if (w == null || Boolean.getBoolean("hz.cli.keep")) return;
		try { deleteTree(w); } catch (IOException ignored) {}
	}

	static void copyTree(Path from, Path to) throws IOException {
		if (Files.isRegularFile(from)) { Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES); return; }
		Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
			@Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
				Files.createDirectories(to.resolve(from.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}
			@Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
				Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.REPLACE_EXISTING);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	static void deleteTree(Path p) throws IOException {
		if (!Files.exists(p)) return;
		Files.walkFileTree(p, new SimpleFileVisitor<Path>() {
			@Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException { Files.delete(file); return FileVisitResult.CONTINUE; }
			@Override public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException { Files.delete(dir); return FileVisitResult.CONTINUE; }
		});
	}
}
