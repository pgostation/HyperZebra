import java.util.LinkedHashMap;

/**
 * start task "fetchURL" in the player (ScriptTasks.Backend): the page fetches (player.js, the browser's fetch with its own
 * rules - CORS, mixed content - whose refusals are networkError), and tells the end as an input event (PlayerHost.NET,
 * NET_DONE). The body then comes over a piece at a time, each asked for when the one before has been taken (NET_PIECE):
 * the player goes back to its input and messages between two pieces, and the worker never waits for the page.
 * All of it runs on the player's one thread (PlayerLoop), as the scripts do.
 */
final class PlayerNet implements ScriptTasks.Backend {
	private static PlayerNet current;
	private final PlayerHost host;
	private int serial;
	private final LinkedHashMap<Integer, Fetch> fetches = new LinkedHashMap<>();
	/** the fetch whose piece the page was asked for (one at a time: the net buffer holds one) */
	private Fetch pulling;

	private static final class Fetch {
		final int id;
		final ScriptTasks.Work work;
		byte[] body;
		int got;
		/** the HTTP status when it is an error's: the body is what the server says of it (0: success) */
		int errorStatus;
		String contentType = "";
		Fetch(int id, ScriptTasks.Work work) { this.id = id; this.work = work; }
	}

	private PlayerNet(PlayerHost host) { this.host = host; }

	/** The player's (null when its page cannot fetch) */
	static PlayerNet of(PlayerHost host) {
		if (host == null || !host.netAvailable()) return null;
		if (current == null || current.host != host) current = new PlayerNet(host);
		return current;
	}

	/** start task function's computations going on, by number */
	private final java.util.HashMap<Integer, ScriptTasks.Work> computing = new java.util.HashMap<>();

	@Override public boolean runs(ScriptTasks.Work work) { return work.function == null || host.computeAvailable(); }

	@Override public void start(ScriptTasks.Work work) {
		if (work.function != null) {
			int id = ++serial;
			work.handle = id;
			computing.put(id, work);
			byte[] module = work.function.module(TaskFunction.pages(work.numbers.length), TaskFunction.maxSteps());
			host.computeStart(id, module, TaskFunction.io(work.numbers), Integer.toHexString(java.util.Arrays.hashCode(module)) + "-" + module.length);
			return;
		}
		int id = ++serial;
		Fetch f = new Fetch(id, work);
		fetches.put(id, f);
		work.handle = id;
		WebRequest r = work.request;
		host.netFetch(id, work.input, r.method, r.headerLines(), r.body, work.maxBytes, work.timeoutMillis);
	}

	@Override public void cancel(ScriptTasks.Work work) {
		if (!(work.handle instanceof Integer)) return;
		int id = (Integer) work.handle;
		if (computing.remove(id) != null) { host.computeCancel(id); return; }
		Fetch f = fetches.remove(id);
		if (f == null) return;
		host.netCancel(id);
		if (pulling == f) { pulling = null; pullNext(); }
	}

	/** A NET event from the page */
	static void event(PlayerHost host, int[] e) {
		PlayerNet net = current;
		if (net == null || net.host != host) { host.netCancel(e[1]); return; }
		net.take(e);
	}

	private void take(int[] e) {
		int id = e[1], what = e[2];
		if (what == PlayerHost.NET_COMPUTED) {
			ScriptTasks.Work work = computing.remove(id);
			if (work == null) return; // (cancelled meanwhile)
			int code = e[4] & 15, line = e[4] >>> 4;
			double value = Double.longBitsToDouble((long) e[5] << 32 | e[6] & 0xffffffffL);
			ScriptTasks.Outcome outcome = code == 15 ? ScriptTasks.Outcome.failed(TaskFunction.COMPUTATION_ERROR, work.function.faultText(-1, 0, 0))
				: work.function.outcome(value, code, line, value);
			if (outcome != null) report(work, outcome);
			return;
		}
		Fetch f = fetches.get(id);
		if (what == PlayerHost.NET_DONE) {
			if (f == null) { host.netCancel(id); return; } // (cancelled meanwhile: the page forgets it)
			int outcome = e[4], status = e[5], length = e[6];
			boolean said = outcome == PlayerHost.NET_HTTP && length > 0 && length <= f.work.maxBytes;
			if (said) f.errorStatus = status;
			else if (outcome != PlayerHost.NET_OK || length > f.work.maxBytes || length < 0) {
				fetches.remove(id);
				host.netCancel(id);
				report(f.work, failure(outcome == PlayerHost.NET_OK ? PlayerHost.NET_TOO_LARGE : outcome, status, f.work));
				return;
			}
			f.body = new byte[length];
			if (length == 0) { fetches.remove(id); report(f.work, ScriptTasks.Outcome.done("")); return; }
			pullNext();
			return;
		}
		if (what == PlayerHost.NET_PIECE) {
			if (f == null || pulling != f) { pullNext(); return; } // (a piece of a fetch cancelled meanwhile)
			pulling = null;
			int at = e[4], n = e[5];
			if (at != f.got || n <= 0 || at + n > f.body.length) {
				fetches.remove(id);
				host.netCancel(id);
				report(f.work, ScriptTasks.Outcome.failed(ScriptTasks.NETWORK_ERROR, new xTalkException("Could not fetch URL: {0}", "the page lost the response").getMessage()));
				pullNext();
				return;
			}
			byte[] piece = host.netBytes(n);
			System.arraycopy(piece, 0, f.body, at, Math.min(n, piece.length));
			f.got += n;
			if (e[6] > 0) f.contentType = host.netContentType(e[6]);
			if (f.got >= f.body.length) {
				fetches.remove(id);
				host.netCancel(id); // (the page has given it all: it forgets it)
				ScriptTasks.Outcome outcome;
				if (f.errorStatus != 0) outcome = ScriptTasks.Outcome.failed(ScriptTasks.HTTP_ERROR, ScriptTasks.httpErrorText(f.errorStatus), ScriptTasks.errorBody(f.body, f.contentType));
				else try { outcome = ScriptTasks.Outcome.done(ScriptTasks.decode(f.body, f.contentType)); }
				catch (ScriptTasks.Failure fail) { outcome = ScriptTasks.Outcome.failed(fail.code, fail.getMessage()); }
				report(f.work, outcome);
			}
			pullNext();
		}
	}

	/** Requests a handler waits for itself (request), and their ends */
	private final java.util.IdentityHashMap<ScriptTasks.Work, ScriptTasks.Outcome> awaited = new java.util.IdentityHashMap<>();
	private void report(ScriptTasks.Work work, ScriptTasks.Outcome outcome) {
		if (awaited.containsKey(work)) awaited.put(work, outcome); else ScriptTasks.report(work, outcome);
	}

	/**
	 * get URL "https://…", URL "https://…", post … and get URL … with headers …: the page fetches and the handler waits for the
	 * end (PlayerLoop.awaitNet). As ScriptWeb.request: a host refused and Command-period are errors, anything else that goes
	 * wrong comes back in the answer.
	 */
	WebRequest.Answer request(PlayerLoop loop, WebRequest request) throws xTalkException {
		ScriptTasks.Work work = new ScriptTasks.Work(0, request);
		if (work.refused) throw new xTalkException("URL access was denied: {0}", ScriptTasks.hostOf(request.url));
		awaited.put(work, null);
		try {
			start(work);
			loop.awaitNet(() -> awaited.get(work) != null);
			ScriptTasks.Outcome o = awaited.get(work);
			if (o == null) { cancel(work); throw new xTalkException("user abort."); }
			return o.ok() ? new WebRequest.Answer(o.value, null) : new WebRequest.Answer(o.body, new xTalkException(o.text));
		} finally { awaited.remove(work); }
	}

	/** Asks for the next piece of a body that is there (one at a time). */
	private void pullNext() {
		if (pulling != null) return;
		int size = Math.max(1, host.netPieceSize());
		for (Fetch f : fetches.values()) {
			if (f.body == null || f.got >= f.body.length) continue;
			pulling = f;
			host.netPiece(f.id, f.got, Math.min(size, f.body.length - f.got));
			return;
		}
	}

	private static ScriptTasks.Outcome failure(int outcome, int status, ScriptTasks.Work work) {
		switch (outcome) {
			case PlayerHost.NET_HTTP: return ScriptTasks.Outcome.failed(ScriptTasks.HTTP_ERROR, ScriptTasks.httpErrorText(status));
			case PlayerHost.NET_TIMEOUT: return ScriptTasks.Outcome.failed(ScriptTasks.TIMEOUT, ScriptTasks.timeoutText(work.timeoutMillis));
			case PlayerHost.NET_TOO_LARGE: return ScriptTasks.Outcome.failed(ScriptTasks.TOO_LARGE, ScriptTasks.tooLargeText(work.maxBytes));
			default: return ScriptTasks.Outcome.failed(ScriptTasks.NETWORK_ERROR,
				new xTalkException("Could not fetch URL: {0}", "the browser could not reach it or refused it (CORS)").getMessage());
		}
	}
}
