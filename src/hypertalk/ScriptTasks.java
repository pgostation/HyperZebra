import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * start task / cancel task (HyperZebra extension, specs/hypertalk-extension/03-async-http.md): work that goes on while the
 * stack is used, whose end comes back as a message - taskCompleted, taskFailed or taskCancelled - to the object it names.
 *
 * <p>Only the script thread touches the tasks (start, cancel, the card and stack changes, the delivery); the work itself is
 * the {@link Backend}'s - the desktop's threads (ScriptWeb.TASKS), the browser's page (PlayerNet) - which sees a copy of the
 * input and never the scripts. Its end is {@link #report}ed from any thread and taken in between top-level messages (an
 * action queued with keep, TTalk.runOnScriptThread), so a handler that starts a task always ends before the task's message
 * comes, however soon the answer is there.
 *
 * <p>A task ends once: the first of its report and its cancel task to be taken on the script thread decides, and the other
 * is dropped. A task "for this card" belongs to the card's showing: leaving the card (coming back is a new showing) cancels
 * it without a message. Others belong to the stack: they go on across the stack's cards, and the stack's close cancels them
 * without a message. A target that is gone (deleted, or its stack closed and opened again) gets nothing.
 */
final class ScriptTasks {
	private ScriptTasks() {}

	static final String COMPLETED = "taskCompleted", FAILED = "taskFailed", CANCELLED = "taskCancelled";
	/** taskFailed's errorCode */
	static final String HTTP_ERROR = "httpError", NETWORK_ERROR = "networkError", TIMEOUT = "timeout",
		PERMISSION_DENIED = "permissionDenied", TOO_LARGE = "responseTooLarge", DECODE_ERROR = "decodeError";
	/** The kinds of task (start task "fetchURL" …): the name taskCompleted and the others give */
	static final String FETCH_URL = "fetchURL";

	// ---- limits (-Dhz.task.…, in the browser ?prop=hz.task.…=…): read at each start ----
	/** tasks whose work runs at the same time */
	static int maxRunning() { return intProperty("hz.task.running", 4, 1, 64); }
	/** tasks started while that many run, waiting for their turn; one more is a script error */
	static int maxWaiting() { return intProperty("hz.task.waiting", 16, 0, 1024); }
	/** the longest input (fetchURL: the URL), in characters */
	static int maxInput() { return intProperty("hz.task.maxInput", 8192, 16, 1 << 20); }
	/** the largest response, in bytes (as get URL) */
	static int maxBytes() { return intProperty("hz.task.maxBytes", 16 * 1024 * 1024, 1, 256 * 1024 * 1024); }
	/** the time a fetch may take, connection and body together, in milliseconds */
	static int timeoutMillis() { return intProperty("hz.task.timeoutMs", 30000, 1, 3_600_000); }
	/** the same for a request that sends data (post …, start task … sending): many services work on it before they answer */
	static int sendTimeoutMillis() { return intProperty("hz.task.sendTimeoutMs", 120000, 1, 3_600_000); }
	static int timeoutMillis(WebRequest request) { return request.body != null ? sendTimeoutMillis() : timeoutMillis(); }
	/** the most data a request sends, in bytes */
	static int maxSend() { return intProperty("hz.task.maxSend", 16 * 1024 * 1024, 1, 256 * 1024 * 1024); }

	private static int intProperty(String name, int byDefault, int min, int max) {
		String v = System.getProperty(name);
		if (v == null || v.trim().isEmpty()) return byDefault;
		try { return Math.max(min, Math.min(max, Integer.parseInt(v.trim()))); }
		catch (NumberFormatException e) { return byDefault; }
	}

	/** What does the work of a task. start and cancel are called on the script thread; the end goes to {@link #report}. */
	interface Backend {
		/** Begins the work (it may report at once, from this thread too: the report is taken later anyway). */
		void start(Work work);
		/** The work is no longer wanted: its report, if one still comes, is dropped. Stop it if it can be. */
		void cancel(Work work);
		/** It can do this kind of work (start task function needs a place to compute) */
		default boolean runs(Work work) { return true; }
	}

	/** What the backend gets: the input as it was at the start, and the limits. */
	static final class Work {
		final long serial;
		final String kind;
		final String input;
		final int maxBytes;
		final int timeoutMillis;
		/** set once the task has ended here (cancelled, or the card or stack left): the backend may look */
		volatile boolean cancelled;
		/** the backend's own (its thread, its request number…) */
		Object handle;
		/** start task function: the function as it was when the task started, and a copy of its numbers (else null) */
		final TaskFunction function;
		final double[] numbers;
		/** fetchURL: what to ask for (its URL is the input), and whether the extension that started it may not use this host */
		final WebRequest request;
		final boolean refused;
		/** the compiled code while it runs (its cancel word: TalkWasm.Code.signal) */
		volatile Object running;
		/** fetchURL */
		Work(long serial, WebRequest request) {
			this(serial, FETCH_URL, request.url, ScriptTasks.maxBytes(), ScriptTasks.timeoutMillis(request), null, null, request);
		}
		Work(long serial, String kind, String input, int maxBytes, int timeoutMillis, TaskFunction function, double[] numbers) {
			this(serial, kind, input, maxBytes, timeoutMillis, function, numbers, null);
		}
		private Work(long serial, String kind, String input, int maxBytes, int timeoutMillis, TaskFunction function, double[] numbers, WebRequest request) {
			this.request = request;
			this.refused = request != null && Boolean.FALSE.equals(StackExtensions.permits("network", hostOf(request.url)));
			this.serial = serial; this.kind = kind; this.input = input; this.maxBytes = maxBytes; this.timeoutMillis = timeoutMillis;
			this.function = function; this.numbers = numbers;
		}
	}

	/** How the work ended: a value, or a failure's code and text, and what the server answered with it (httpError; else empty). */
	static final class Outcome {
		final String value, code, text, body;
		private Outcome(String value, String code, String text, String body) { this.value = value; this.code = code; this.text = text; this.body = body; }
		static Outcome done(String value) { return new Outcome(value == null ? "" : value, null, null, ""); }
		static Outcome failed(String code, String text) { return failed(code, text, ""); }
		static Outcome failed(String code, String text, String body) { return new Outcome(null, code, text == null ? "" : text, body == null ? "" : body); }
		boolean ok() { return code == null; }
	}

	/** A failure with taskFailed's code (the desktop's HTTP, the decoding of a body). */
	static final class Failure extends Exception {
		private static final long serialVersionUID = 1L;
		final String code;
		final xTalkException error;
		/** httpError: what the server answered, as text */
		final String body;
		Failure(String code, xTalkException error) { this(code, error, ""); }
		Failure(String code, xTalkException error, String body) { super(error.getMessage()); this.code = code; this.error = error; this.body = body; }
	}

	private enum State { WAITING, RUNNING }

	private static final class Task {
		final String id;
		final String name;
		final Work work;
		/** (another OStack when the stack comes back from a window of its own: stackResumed) */
		OStack stack;
		final Target target;
		/** the stack is in a window of its own (suspended): the key it is remembered under; the end waits in held */
		String suspendedKey;
		String heldMessage;
		String[] heldParams;
		/** for this card: the card's stack, its id and its showing */
		final OStack cardStack;
		final int cardId;
		final long cardShowing;
		State state = State.WAITING;
		/** load URL: the URL it caches and the message it sends when done (null: none) */
		String loadUrl, loadMessage;
		Task(String id, String name, Work work, OStack stack, Target target, OStack cardStack, int cardId, long cardShowing) {
			this.id = id; this.name = name; this.work = work; this.stack = stack; this.target = target;
			this.cardStack = cardStack; this.cardId = cardId; this.cardShowing = cardShowing;
		}
		boolean forCard() { return cardStack != null; }
	}

	/** The tasks not ended yet, in the order they started (script thread only) */
	private static final LinkedHashMap<String, Task> tasks = new LinkedHashMap<>();
	private static long serials = 0;
	/** counts the cards shown: a card left and shown again is another showing */
	private static long showings = 0;
	/** set by tests (null: UiHost's) */
	static volatile Backend backendForTest;

	/** reports not taken yet (any thread) */
	private static final ArrayList<Object[]> reports = new ArrayList<>();

	/** Tasks are going on: the script thread looks at the cards and stacks before each message (TTalk.dispatch) */
	static boolean active() { return !tasks.isEmpty(); }

	// ---------------------------------------------------------------- start task

	/**
	 * start task <kind> with <input> [sending <data>] [using <method>] [with headers <headers>] [notifying <object>] [for this
	 * card]: checks it all and begins it; returns its id (it). {@code me} is the object whose handler runs, {@code notify} the
	 * object named (null: me); data, method and headers are null when not given.
	 */
	static String start(String kind, String input, String data, String method, String headers, OObject me, OObject notify, boolean forThisCard) throws xTalkException {
		String name = kindName(kind);
		if (name == null) throw new xTalkException("Unknown task kind: {0}", kind);
		if (input == null) input = "";
		if (input.length() > maxInput()) throw new xTalkException("The input of the task is too large ({0} characters at most)", maxInput());
		String url = input.trim();
		if (!httpUrl(url)) throw new xTalkException("fetchURL needs an HTTP or HTTPS URL: {0}", shortText(url));
		WebRequest request = data == null && method == null && headers == null ? WebRequest.get(url) : WebRequest.make(url, method, headers, data, maxSend());
		return begin(name, me, notify, forThisCard, serial -> new Work(serial, request));
	}

	/**
	 * start task function <name> with <list> …: the function of the script that runs the statement (a behavior's, when it
	 * runs there), checked now; the list copied now. script: those lines.
	 */
	static String startFunction(String functionName, String input, ArrayList<String> script, OObject me, OObject notify, boolean forThisCard) throws xTalkException {
		TaskFunction function;
		try { function = TaskFunction.parse(script, functionName); }
		catch (TaskFunction.Problem p) {
			if (p.line > 0) throw new xTalkException("The function {0} cannot run as a task (line {1}): {2}", functionName, p.line, p.getMessage());
			throw new xTalkException(p.template, p.args);
		}
		double[] numbers = TaskFunction.numbers(input);
		return begin(function.name, me, notify, forThisCard, serial -> new Work(serial, "function", "", 0, 0, function, numbers));
	}

	private static String begin(String name, OObject me, OObject notify, boolean forThisCard, java.util.function.LongFunction<Work> make) throws xTalkException {
		OStack stack = TTalk.stackOf(me);
		if (stack == null) stack = HZ.stack();
		if (stack == null) throw new xTalkException("start task needs an open stack");
		OObject to = notify != null ? notify : me;
		if (to == null) to = stack == HZ.stack() && stack.curCard != null ? stack.curCard : stack;
		if (TTalk.stackOf(to) != stack) throw new xTalkException("A task can only notify an object of the stack that starts it");
		if (!stackOpen(stack)) throw new xTalkException("start task needs an open stack");
		Target target = Target.of(to, stack);
		if (target == null) throw new xTalkException("A task cannot notify this object");
		OStack cardStack = null;
		int cardId = 0;
		if (forThisCard) {
			cardStack = HZ.stack();
			if (cardStack == null || cardStack.curCard == null) throw new xTalkException("start task … for this card needs a card");
			cardId = cardStack.curCard.id;
		}
		Backend backend = backend();
		if (backend == null) throw new xTalkException("Tasks are not available in this player");
		sweep(); // (the tasks of cards and stacks left are no longer counted)
		int running = 0, waiting = 0;
		for (Task t : tasks.values()) { if (t.state == State.RUNNING) running++; else waiting++; }
		if (running >= maxRunning() && waiting >= maxWaiting())
			throw new xTalkException("Too many tasks: {0} running and {1} waiting at most", maxRunning(), maxWaiting());
		long serial = serials + 1;
		Work work = make.apply(serial);
		if (!backend.runs(work)) throw new xTalkException("This player cannot run start task function");
		serials = serial;
		String id = "task-" + serial;
		Task task = new Task(id, name, work, stack, target, cardStack, cardId, showings);
		tasks.put(id, task);
		if (running < maxRunning()) run(task, backend);
		return id;
	}

	/** The canonical name of a kind of task (any case), or null. */
	static String kindName(String kind) {
		String k = kind == null ? "" : kind.trim();
		return k.equalsIgnoreCase(FETCH_URL) ? FETCH_URL : null;
	}

	/** An http: or https: URL with a host and no user name (as get URL takes, ScriptWeb.validate). */
	static boolean httpUrl(String url) {
		String lower = url.toLowerCase(Locale.ROOT);
		int start = lower.startsWith("http://") ? 7 : lower.startsWith("https://") ? 8 : -1;
		if (start < 0) return false;
		for (int i = 0; i < url.length(); i++) { char c = url.charAt(i); if (c <= ' ' || c == 127) return false; }
		int end = start;
		while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
		String authority = url.substring(start, end);
		if (authority.isEmpty() || authority.indexOf('@') >= 0) return false;
		String host = authority.startsWith("[") ? authority.substring(0, Math.max(1, authority.indexOf(']') + 1)) : authority.replaceFirst(":[0-9]*$", "");
		return !host.isEmpty() && !host.equals("[") && authority.matches("(\\[[0-9A-Fa-f:.]+\\]|[^:\\[\\]]+)(:[0-9]{0,5})?");
	}

	/** The host of an http(s) URL as a permission names it (no port), or empty */
	static String hostOf(String url) {
		int start = url.indexOf("://");
		if (start < 0) return "";
		int end = start += 3;
		while (end < url.length() && "/?#".indexOf(url.charAt(end)) < 0) end++;
		return url.substring(start, end).replaceFirst(":[0-9]*$", "");
	}

	private static String shortText(String s) { return s.length() > 80 ? s.substring(0, 80) + "…" : s; }

	private static Backend backend() {
		Backend b = backendForTest;
		return b != null ? b : UiHost.get().scriptTaskBackend();
	}

	private static void run(Task task, Backend backend) {
		task.state = State.RUNNING;
		if (task.work.refused) { // (an extension without the permission: refused with no question, in the browser too)
			report(task.work, Outcome.failed(PERMISSION_DENIED, new xTalkException("URL access was denied: {0}", hostOf(task.work.input)).getMessage()));
			return;
		}
		try { backend.start(task.work); }
		catch (RuntimeException e) { report(task.work, Outcome.failed(NETWORK_ERROR, String.valueOf(e.getMessage()))); }
	}

	/** The tasks that waited for their turn, while there is room. */
	private static void runWaiting() {
		Backend backend = null;
		int running = 0;
		for (Task t : tasks.values()) if (t.state == State.RUNNING) running++;
		for (Task t : new ArrayList<>(tasks.values())) {
			if (running >= maxRunning()) return;
			if (t.state != State.WAITING) continue;
			if (backend == null) backend = backend();
			if (backend == null) return;
			run(t, backend);
			running++;
		}
	}

	// ---------------------------------------------------------------- cancel task

	/** cancel task <id>: true when the task was still going and the stack of {@code me} started it; its taskCancelled
	 *  follows. false for a task that has ended, an id never given, another stack's. */
	static boolean cancel(String id, OObject me) {
		sweep();
		Task task = tasks.get(id == null ? "" : id.trim());
		if (task == null) return false;
		OStack stack = TTalk.stackOf(me);
		if (stack == null) stack = HZ.stack();
		if (stack != task.stack) return false;
		end(task);
		TTalk.runOnScriptThread(() -> deliver(task, CANCELLED, new String[] {task.id, task.name}), true);
		return true;
	}

	/** The task has ended here: no more report is taken, the work is told to stop. */
	private static void end(Task task) {
		if (tasks.remove(task.id) == null) return;
		if (task.loadUrl != null) { UrlEntry u = urls.get(task.loadUrl); if (u != null && u.task == task) urls.remove(task.loadUrl); }
		boolean wasRunning = task.state == State.RUNNING;
		task.work.cancelled = true;
		if (wasRunning) {
			try { Backend b = backend(); if (b != null) b.cancel(task.work); }
			catch (RuntimeException e) { e.printStackTrace(); }
		}
		runWaiting();
	}

	// ---------------------------------------------------------------- the end of the work

	/** The work ended (any thread): taken on the script thread between messages. */
	static void report(Work work, Outcome outcome) {
		synchronized (reports) { reports.add(new Object[] {work, outcome}); }
		TTalk.runOnScriptThread(ScriptTasks::takeReports, true);
	}

	private static void takeReports() {
		while (true) {
			Object[] r;
			synchronized (reports) { if (reports.isEmpty()) return; r = reports.remove(0); }
			Work work = (Work) r[0];
			Outcome outcome = (Outcome) r[1];
			Task task = null;
			for (Task t : tasks.values()) if (t.work == work) { task = t; break; }
			if (task == null || task.state != State.RUNNING) continue; // cancelled first, or its card or stack left
			tasks.remove(task.id);
			runWaiting();
			if (task.suspendedKey != null) { hold(task, outcome); continue; }
			if (task.loadUrl != null) { loaded(task, outcome); continue; }
			if (outcome.ok()) deliver(task, COMPLETED, new String[] {task.id, task.name, outcome.value});
			else deliver(task, FAILED, new String[] {task.id, task.name, outcome.code, outcome.text, outcome.body});
		}
	}

	/** The task's last message to its target, when the target, its stack and (for this card) its card's showing are still
	 *  there; nothing otherwise. An error in the handler is the handler's (no message is sent again). */
	private static void deliver(Task task, String message, String[] params) {
		if (!stackOpen(task.stack)) return;
		if (task.forCard() && !cardShowing(task)) return;
		OObject to = task.target.resolve();
		if (to == null) return;
		Message msg = new Message();
		msg.message = message;
		msg.object = to;
		msg.params = params;
		TTalk t = TTalk.talk;
		if (t != null) t.dispatch(msg);
	}

	// ---------------------------------------------------------------- cards and stacks left

	/** The card window shows another card (TTalk's go): the tasks of the card left are cancelled without a message. */
	static void cardShown(OCard before, OCard now) {
		if (before == null || now == null || before.id != now.id || before.stack != now.stack) showings++;
		if (!tasks.isEmpty()) sweep();
	}

	/** A stack closes (OStack.clean): its tasks end without a message, its undelivered results are dropped - but for a stack
	 *  that stays in a window of its own (stackSuspended first). */
	static void stackClosed(OStack stack) {
		showings++;
		if (tasks.isEmpty()) return;
		for (Task t : new ArrayList<>(tasks.values())) if ((t.stack == stack && t.suspendedKey == null) || t.cardStack == stack) end(t);
	}

	/** The ends that came while their stack was in a window of its own: given when it comes back */
	private static final ArrayList<Task> held = new ArrayList<>();

	/**
	 * The stack is left for another but stays open in a window of its own (go … in a new window; HyperCard suspends it):
	 * its tasks for this card end (the card is no longer shown), the others go on, and their ends wait until it comes back.
	 */
	static void stackSuspended(OStack stack, String key) {
		if (key == null) return;
		for (Task t : new ArrayList<>(tasks.values())) {
			if (t.stack != stack) continue;
			if (t.forCard()) end(t); else t.suspendedKey = key;
		}
	}

	/** The stack in the window remembered as key is shown again (resumeStack), as another OStack: its tasks are its again,
	 *  and the ends that waited are given now (after the messages queued). */
	static void stackResumed(OStack stack, String key) {
		if (key == null || stack == null) return;
		for (Task t : tasks.values()) if (key.equals(t.suspendedKey)) { t.suspendedKey = null; t.stack = stack; t.target.stack = stack; }
		for (Task t : new ArrayList<>(held)) {
			if (!key.equals(t.suspendedKey)) continue;
			held.remove(t);
			t.suspendedKey = null; t.stack = stack; t.target.stack = stack;
			String message = t.heldMessage; String[] params = t.heldParams;
			TTalk.runOnScriptThread(() -> deliver(t, message, params), true);
		}
	}

	/** A stack's own window closed (key; null: all of them): its tasks end, the ends that waited are dropped */
	static void windowStackClosed(String key) {
		for (Task t : new ArrayList<>(tasks.values())) if (t.suspendedKey != null && (key == null || key.equals(t.suspendedKey))) end(t);
		held.removeIf(t -> key == null || key.equals(t.suspendedKey));
	}

	private static void hold(Task task, Outcome outcome) {
		if (task.loadUrl != null) { loaded(task, outcome); return; } // (the cache is the player's: the messages need the stack)
		task.heldMessage = outcome.ok() ? COMPLETED : FAILED;
		task.heldParams = outcome.ok() ? new String[] {task.id, task.name, outcome.value} : new String[] {task.id, task.name, outcome.code, outcome.text, outcome.body};
		held.add(task);
	}

	/** The player ends: every task ends without a message (and the URLs load cached go). */
	static void endAll() {
		for (Task t : new ArrayList<>(tasks.values())) end(t);
		urls.clear();
		held.clear();
		synchronized (reports) { reports.clear(); }
	}

	/** Ends the tasks whose stack closed, whose card was left, or whose target on the card shown was deleted. */
	static void sweep() {
		if (tasks.isEmpty()) return;
		for (Task t : new ArrayList<>(tasks.values())) {
			if (t.suspendedKey != null) continue; // (in a window of its own: windowStackClosed ends it)
			if (!stackOpen(t.stack) || (t.forCard() && !cardShowing(t)) || t.target.goneFromCardShown()) end(t);
		}
	}

	private static boolean cardShowing(Task t) {
		OStack s = HZ.stack();
		return s == t.cardStack && s.curCard != null && s.curCard.id == t.cardId && showings == t.cardShowing;
	}

	/** The stack is open: the one shown, or a stack it uses (start using) */
	static boolean stackOpen(OStack stack) {
		OStack s = HZ.stack();
		if (stack == null || s == null) return false;
		if (stack == s) return stack.curCard != null;
		return s.usingStacks != null && s.usingStacks.contains(stack);
	}

	/** Reports in, not taken yet (tests) */
	static int reportsWaiting() { synchronized (reports) { return reports.size(); } }

	/** The ids of the tasks going on, a line each (tests) */
	static String ids() {
		StringBuilder b = new StringBuilder();
		for (String id : tasks.keySet()) { if (b.length() > 0) b.append('\n'); b.append(id); }
		return b.toString();
	}

	// ---------------------------------------------------------------- OpenXTalk's load URL

	/**
	 * load [URL] <url> [with message <message>] (OpenXTalk): fetches the URL as start task "fetchURL" does, into a cache that URL
	 * expressions and get URL read from; then sends the message (url, its URLStatus) to me, when a handler there takes it.
	 * A URL already cached or loading is not fetched again (unload it first to load it anew): a message then follows at once,
	 * with "cached", or when the loading ends. The cache is the player's, all stacks', until unload or the player ends.
	 */
	private static final class UrlEntry {
		String status; // loading, cached, error, timeout
		String value, error;
		Task task;
		/** messages to send when the loading ends: {message, Target} */
		final ArrayList<Object[]> waiting = new ArrayList<>();
	}
	private static final LinkedHashMap<String, UrlEntry> urls = new LinkedHashMap<>();

	static void load(String url, String message, OObject me) throws xTalkException {
		String u = url == null ? "" : url.trim();
		if (!httpUrl(u)) throw new xTalkException("load URL needs an HTTP or HTTPS URL: {0}", shortText(u));
		String m = message == null || message.trim().isEmpty() ? null : message.trim();
		OStack stack = TTalk.stackOf(me);
		if (stack == null) stack = HZ.stack();
		OObject to = me != null ? me : stack != null && stack.curCard != null ? stack.curCard : stack;
		UrlEntry e = urls.get(u);
		if (e != null && ("cached".equals(e.status) || "loading".equals(e.status))) {
			if (m == null) return;
			Target target = to == null ? null : Target.of(to, TTalk.stackOf(to));
			if (target == null) return;
			if ("loading".equals(e.status)) { e.waiting.add(new Object[] {m, target}); return; }
			TTalk.runOnScriptThread(() -> callback(target, m, u), true);
			return;
		}
		String id = begin(FETCH_URL, me, null, false, serial -> new Work(serial, WebRequest.get(u)));
		Task t = tasks.get(id);
		e = new UrlEntry();
		e.status = "loading";
		e.task = t;
		if (m != null) e.waiting.add(new Object[] {m, t.target});
		urls.put(u, e);
		if (t != null) { t.loadUrl = u; t.loadMessage = m; }
	}

	/** unload [URL] <url>: false when it is neither cached nor loading (the result is then "can't find url") */
	static boolean unload(String url) {
		String u = url == null ? "" : url.trim();
		UrlEntry e = urls.remove(u);
		if (e == null) return false;
		if (e.task != null && tasks.containsKey(e.task.id)) end(e.task);
		return true;
	}

	/** URLStatus(url): loading, cached, error, timeout, or empty */
	static String urlStatus(String url) { UrlEntry e = urls.get(url == null ? "" : url.trim()); return e == null ? "" : e.status; }
	/** libURLErrorData(url): why the loading failed (empty otherwise) */
	static String urlError(String url) { UrlEntry e = urls.get(url == null ? "" : url.trim()); return e == null || e.error == null ? "" : e.error; }
	/** the cachedURLs: a line each */
	static String cachedUrls() {
		StringBuilder b = new StringBuilder();
		for (java.util.Map.Entry<String, UrlEntry> e : urls.entrySet()) if ("cached".equals(e.getValue().status)) { if (b.length() > 0) b.append('\n'); b.append(e.getKey()); }
		return b.toString();
	}
	/** What URL "…" and get URL read: the cached copy when load put one there, else null (fetched as before) */
	static String cachedUrl(String url) { UrlEntry e = urls.get(url == null ? "" : url.trim()); return e != null && "cached".equals(e.status) ? e.value : null; }

	private static void loaded(Task task, Outcome outcome) {
		UrlEntry e = urls.get(task.loadUrl);
		if (e == null || e.task != task) return; // (unloaded meanwhile)
		e.task = null;
		if (outcome.ok()) { e.status = "cached"; e.value = outcome.value; }
		else { e.status = TIMEOUT.equals(outcome.code) ? "timeout" : "error"; e.error = outcome.text; }
		ArrayList<Object[]> waiting = new ArrayList<>(e.waiting);
		e.waiting.clear();
		for (Object[] w : waiting) {
			Target target = (Target) w[1];
			if (stackOpen(target.stack)) callback(target, (String) w[0], task.loadUrl);
		}
	}

	/** load's message, when the target is there and a handler on its path takes it (OpenXTalk: no error for one that is not) */
	private static void callback(Target target, String message, String url) {
		OObject to = target.resolve();
		if (to == null || TTalk.commandHandlerKind(message.toLowerCase(Locale.ROOT).intern(), to) == 0) return;
		Message msg = new Message();
		msg.message = message;
		msg.object = to;
		msg.params = new String[] {url, urlStatus(url)};
		TTalk t = TTalk.talk;
		if (t != null) t.dispatch(msg);
	}

	// ---------------------------------------------------------------- the target

	/**
	 * The object a task notifies, by what names it in its stack (the stack, a card's or background's id, a part's id
	 * on it): the object found again when the message goes, so a part made again when its card was shown again still
	 * gets it, and a deleted one does not (part ids are never given again in a card or background).
	 */
	private static final class Target {
		static final int STACK = 0, CARD = 1, BACKGROUND = 2, CARD_PART = 3, BG_PART = 4, OTHER = 5, CARD_PANEL = 6, BG_PANEL = 7;
		OStack stack;
		final int kind, cardId, bgId, partId;
		final Class<?> partClass;
		final OObject original;
		private Target(OStack stack, int kind, int cardId, int bgId, int partId, Class<?> partClass, OObject original) {
			this.stack = stack; this.kind = kind; this.cardId = cardId; this.bgId = bgId; this.partId = partId;
			this.partClass = partClass; this.original = original;
		}

		static Target of(OObject o, OStack stack) {
			if (o instanceof OStack) return new Target(stack, STACK, 0, 0, 0, null, o);
			if (o instanceof OCard) return new Target(stack, CARD, o.id, 0, 0, null, o);
			if (o instanceof OBackground) return new Target(stack, BACKGROUND, 0, o.id, 0, null, o);
			if (o instanceof OButton || o instanceof OField) {
				OCardBase base = baseOf(o);
				if (base instanceof OCard) return new Target(stack, CARD_PART, base.id, 0, o.id, o.getClass(), o);
				if (base instanceof OBackground) {
					int card = stack.curCard != null && stack.curCard.bg == base ? stack.curCard.id : 0;
					return new Target(stack, BG_PART, card, base.id, o.id, o.getClass(), o);
				}
			}
			if (o instanceof OPanel p) { // (a panel's id is its card's or background's, as a part's)
				if (p.owner instanceof OCard) return new Target(stack, CARD_PANEL, p.owner.id, 0, p.id, OPanel.class, o);
				if (p.owner instanceof OBackground) return new Target(stack, BG_PANEL, 0, p.owner.id, p.id, OPanel.class, o);
			}
			if (TTalk.stackOf(o) == stack) return new Target(stack, OTHER, 0, 0, 0, null, o);
			return null;
		}

		private static OCardBase baseOf(OObject o) {
			for (OObject p = o.parent; p != null; p = p.parent) if (p instanceof OCardBase) return (OCardBase) p;
			return null;
		}

		/** The object now; null when it is gone. */
		OObject resolve() {
			OStack shown = HZ.stack();
			OCard cur = shown == stack ? stack.curCard : null;
			switch (kind) {
				case STACK: return stack;
				case CARD:
					if (cur != null && cur.id == cardId) return cur;
					return byReference("card id " + cardId, OCard.class, cardId);
				case BACKGROUND:
					if (cur != null && cur.bg != null && cur.bg.id == bgId) return cur.bg;
					return byReference("bkgnd id " + bgId, OBackground.class, bgId);
				case CARD_PART:
					if (cur != null && cur.id == cardId) return partOf(cur);
					return byReference("card " + partWord() + " id " + partId + " of card id " + cardId, partClass, partId);
				case BG_PART:
					if (cur != null && cur.bg != null && cur.bg.id == bgId) return partOf(cur.bg);
					if (cardId == 0) return null;
					return byReference("bkgnd " + partWord() + " id " + partId + " of card id " + cardId, partClass, partId);
				case CARD_PANEL:
					if (cur != null && cur.id == cardId) return cur.panelById(partId);
					return keptPanel();
				case BG_PANEL:
					if (cur != null && cur.bg != null && cur.bg.id == bgId) return cur.bg.panelById(partId);
					return keptPanel();
				default:
					return TTalk.stackOf(original) == stack ? original : null;
			}
		}

		/** The card shown is the target's, or holds it, and the target is no longer there. */
		boolean goneFromCardShown() {
			OStack shown = HZ.stack();
			if (shown != stack || stack.curCard == null) return false;
			OCard cur = stack.curCard;
			if (kind == CARD_PART && cur.id == cardId) return partOf(cur) == null;
			if (kind == BG_PART && cur.bg != null && cur.bg.id == bgId) return partOf(cur.bg) == null;
			if (kind == CARD_PANEL && cur.id == cardId) return cur.panelById(partId) == null;
			if (kind == BG_PANEL && cur.bg != null && cur.bg.id == bgId) return cur.bg.panelById(partId) == null;
			return false;
		}

		/** A panel off the card shown: the one named, while its card or background still has it (a deleted one gets nothing) */
		private OObject keptPanel() {
			OPanel p = (OPanel) original;
			return p.owner.panelList.contains(p) && TTalk.stackOf(p) == stack ? p : null;
		}

		private String partWord() { return partClass == OField.class ? "field" : "button"; }

		private OObject partOf(OCardBase base) {
			ArrayList<OObject> parts = base.partsList;
			if (parts == null) return null;
			for (OObject p : parts) if (p != null && p.id == partId && partClass.isInstance(p)) return p;
			return null;
		}

		/** A target off the card shown, as a script names it (send … to card button id 3 of card id 1002) */
		private OObject byReference(String reference, Class<?> type, int id) {
			if (HZ.stack() != stack) return TTalk.stackOf(original) == stack ? original : null;
			try {
				OObject o = TTalk.getObject(reference, new MemoryData(), null);
				return o != null && type.isInstance(o) && o.id == id && TTalk.stackOf(o) == stack ? o : null;
			} catch (xTalkException | RuntimeException e) { return null; }
		}
	}

	// ---------------------------------------------------------------- the body as text (both players)

	/**
	 * A response body as the task's value: text in the charset the Content-Type names (UTF-8 when none, a byte order mark
	 * read), the bytes as binary data (TalkBinary) for pictures, sounds, archives and bytes that are no text with no charset
	 * named - as get URL gives them (ScriptWeb.decode). A charset that is not known, or text that is not of it: decodeError.
	 */
	static String decode(byte[] bytes, String contentType) throws Failure {
		if (contentType == null) contentType = "";
		java.nio.charset.Charset charset = java.nio.charset.StandardCharsets.UTF_8;
		for (String parameter : contentType.split(";")) {
			String part = parameter.trim();
			if (part.toLowerCase(Locale.ROOT).startsWith("charset=")) {
				String name = part.substring(8).trim().replace("\"", "");
				java.nio.charset.Charset c = Platform.get().optionalCharset(name);
				if (c == null) throw new Failure(DECODE_ERROR, new xTalkException("Unknown character encoding: {0}", name));
				charset = c;
			}
		}
		int offset = 0;
		if (bytes.length >= 3 && (bytes[0] & 255) == 0xef && (bytes[1] & 255) == 0xbb && (bytes[2] & 255) == 0xbf) {
			charset = java.nio.charset.StandardCharsets.UTF_8;
			offset = 3;
		}
		String type = contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
		boolean declared = contentType.toLowerCase(Locale.ROOT).contains("charset=");
		if (!declared && (type.startsWith("image/") || type.startsWith("audio/") || type.startsWith("video/") ||
				type.equals("application/octet-stream") || type.equals("application/zip") || type.equals("application/gzip") ||
				type.equals("application/pdf") || type.equals("application/x-gzip")))
			return TalkBinary.string(bytes);
		try {
			return charset.newDecoder()
				.onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
				.onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
				.decode(java.nio.ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
		} catch (java.nio.charset.CharacterCodingException e) {
			if (declared) throw new Failure(DECODE_ERROR, new xTalkException("Cannot read URL content as text"));
			return TalkBinary.string(bytes);
		}
	}

	/** What a server answered with an error, as text (an API says the reason there); nothing when it cannot be read */
	static String errorBody(byte[] bytes, String contentType) {
		try { return decode(bytes, contentType); }
		catch (Failure e) { return ""; }
	}

	/** taskFailed's text for responseTooLarge (as get URL says it at its own limit) */
	static String tooLargeText(int maxBytes) {
		return (maxBytes == 16 * 1024 * 1024 ? new xTalkException("URL content is too large (16 MB limit)")
			: new xTalkException("URL content is too large ({0} bytes at most)", maxBytes)).getMessage();
	}
	/** taskFailed's text for timeout */
	static String timeoutText(int millis) { return new xTalkException("Fetching URL took too long ({0} ms)", millis).getMessage(); }
	/** taskFailed's text for an HTTP status that is not success */
	static String httpErrorText(int status) { return new xTalkException("Could not fetch URL (HTTP {0})", status).getMessage(); }
}
