import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * start task "fetchURL" / cancel task (ScriptTasks, specs/hypertalk-extension/03-async-http.md) against a local server whose
 * answers the test holds back: clicks and card changes while a fetch waits, the end after the starting handler's last line,
 * success, httpError, permissionDenied, responseTooLarge, timeout, decodeError, cancel, both orders of a cancel racing the
 * result, a card left and shown again, a deleted target, a stack closed and opened again. Run twice: with the desktop's
 * threads (ScriptWeb.TASKS) and with the browser player's protocol (PlayerNet, the page played by {@link Page}); the
 * messages the two give must be the same, argument for argument and in the same order.
 */
public class ScriptTasksTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

	// ---- the server ----
	static final Map<String, CountDownLatch> holds = new ConcurrentHashMap<>();
	static String base;
	static final java.util.concurrent.atomic.AtomicInteger counter = new java.util.concurrent.atomic.AtomicInteger();

	static CountDownLatch hold(String name) { CountDownLatch l = new CountDownLatch(1); holds.put(name, l); return l; }

	static void serve() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "test server"); t.setDaemon(true); return t; }));
		server.createContext("/", exchange -> {
			String path = exchange.getRequestURI().getPath();
			String query = exchange.getRequestURI().getQuery();
			byte[] body;
			String type = "text/plain; charset=UTF-8";
			int status = 200;
			switch (path) {
				case "/data.json": body = "{\"name\":\"Taro\",\"age\":20}".getBytes(StandardCharsets.UTF_8); type = "application/json"; break;
				case "/fast": body = "fast, 速い".getBytes(StandardCharsets.UTF_8); break;
				case "/slow": {
					CountDownLatch l = holds.get(query == null ? "" : query);
					try { if (l != null) l.await(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
					body = ("slow " + query).getBytes(StandardCharsets.UTF_8);
					break;
				}
				case "/counter": { // (held while a test holds "counter")
					CountDownLatch l = holds.get("counter");
					try { if (l != null) l.await(20, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
					body = Integer.toString(counter.incrementAndGet()).getBytes(StandardCharsets.UTF_8);
					break;
				}
				case "/big": body = "x".repeat(5000).getBytes(StandardCharsets.UTF_8); break;
				case "/bad": body = new byte[] {(byte) 0xff, (byte) 0xfe, 'a'}; break;
				// what was sent, as the server saw it (the browser's own headers left out)
				case "/echo": case "/refuse": {
					byte[] sent = exchange.getRequestBody().readAllBytes();
					String kind = exchange.getRequestHeaders().getFirst("Content-Type"), key = exchange.getRequestHeaders().getFirst("X-Key");
					StringBuilder b = new StringBuilder(exchange.getRequestMethod()).append(' ').append(sent.length == 0 ? "" : kind).append(' ').append(key).append(' ');
					if (query != null) for (byte c : sent) b.append(String.format("%02x", c & 0xff)); // (?hex)
					else b.append(new String(sent, StandardCharsets.UTF_8));
					body = b.toString().getBytes(StandardCharsets.UTF_8);
					if (path.equals("/refuse")) status = 422;
					break;
				}
				case "/303": case "/307": exchange.getResponseHeaders().add("Location", "/echo"); exchange.sendResponseHeaders(Integer.parseInt(path.substring(1)), -1); exchange.close(); return;
				case "/redirect": exchange.getResponseHeaders().add("Location", "/fast"); exchange.sendResponseHeaders(302, -1); exchange.close(); return;
				default: body = "no".getBytes(StandardCharsets.UTF_8); status = 404;
			}
			exchange.getResponseHeaders().add("Content-Type", type);
			try {
				exchange.sendResponseHeaders(status, body.length);
				try (var out = exchange.getResponseBody()) { out.write(body); }
			} catch (java.io.IOException gone) { /* the client gave up (cancel, timeout) */ }
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort();
	}

	// ---- the browser's page, as player.js does it: fetch, the end as an event, a piece of the body when asked ----
	static final class Page extends PlayerSim {
		final ConcurrentLinkedQueue<int[]> net = new ConcurrentLinkedQueue<>();
		final Map<Integer, Object[]> bodies = new ConcurrentHashMap<>(); // id -> {bytes, type}
		final java.util.Set<Integer> cancelled = ConcurrentHashMap.newKeySet();
		byte[] buffer = new byte[0]; String bufferType = "";
		final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
		@Override public int[] nextEvent() { int[] e = net.poll(); return e != null ? e : super.nextEvent(); }
		@Override public boolean netAvailable() { return true; }
		@Override public int netPieceSize() { return 1000; } // (small: bodies come in several pieces)
		@Override public void netFetch(int id, String url, String method, String headers, byte[] body, int max, int timeout) {
			Thread t = new Thread(() -> {
				int outcome = NET_OK, status = 0, length = 0;
				try {
					HttpRequest.Builder ask = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMillis(timeout)).version(HttpClient.Version.HTTP_1_1);
					for (String line : headers.split("\n")) if (line.indexOf(':') > 0) ask.setHeader(line.substring(0, line.indexOf(':')), line.substring(line.indexOf(':') + 1).trim());
					ask.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
					HttpResponse<byte[]> r = client.send(ask.build(), HttpResponse.BodyHandlers.ofByteArray());
					status = r.statusCode();
					if (status < 200 || status >= 300) outcome = NET_HTTP;
					if (r.body().length > max) outcome = outcome == NET_OK ? NET_TOO_LARGE : outcome;
					else { length = r.body().length; bodies.put(id, new Object[] {r.body(), r.headers().firstValue("Content-Type").orElse("")}); }
				} catch (java.net.http.HttpTimeoutException e) { outcome = NET_TIMEOUT; }
				catch (Exception e) { outcome = NET_NETWORK; }
				if (!cancelled.contains(id)) net.add(new int[] {NET, id, NET_DONE, 0, outcome, status, length});
			}, "page fetch");
			t.setDaemon(true);
			t.start();
		}
		@Override public void netCancel(int id) { cancelled.add(id); bodies.remove(id); }
		@Override public void netPiece(int id, int at, int n) {
			Object[] b = bodies.get(id);
			if (b == null) { net.add(new int[] {NET, id, NET_PIECE, 0, at, 0, 0}); return; }
			byte[] all = (byte[]) b[0];
			n = Math.min(n, all.length - at);
			buffer = java.util.Arrays.copyOfRange(all, at, at + n);
			bufferType = (String) b[1];
			net.add(new int[] {NET, id, NET_PIECE, 0, at, n, bufferType.length()});
		}
		@Override public byte[] netBytes(int n) { return java.util.Arrays.copyOf(buffer, n); }
		// start task function: the page's Worker, played by a thread running the same module (TalkWasmJvm stands for the
		// browser's engine); a cancel sets its cancel word, as ending the Worker stops it
		final Map<Integer, TalkWasm.Code> computing = new ConcurrentHashMap<>();
		@Override public boolean computeAvailable() { return true; }
		@Override public void computeStart(int id, byte[] module, double[] io, String key) {
			Thread t = new Thread(() -> {
				TalkWasm.Code code = TalkWasmJvm.compile(module);
				int failure; double bits; int line = 0;
				if (code == null) { failure = 15; bits = 0; }
				else {
					computing.put(id, code);
					double r = code.runMemory(io);
					failure = (int) io[TaskFunction.ERROR_CODE]; line = (int) io[TaskFunction.ERROR_LINE];
					bits = failure != 0 ? io[TaskFunction.ERROR_VALUE] : r;
				}
				if (computing.remove(id) == null && code != null) return; // (cancelled: the Worker is gone)
				long b = Double.doubleToRawLongBits(bits);
				net.add(new int[] {NET, id, NET_COMPUTED, 0, failure | line << 4, (int) (b >>> 32), (int) b});
			}, "page compute");
			t.setDaemon(true);
			t.start();
		}
		@Override public void computeCancel(int id) { TalkWasm.Code c = computing.remove(id); if (c != null) c.signal(TaskFunction.CANCEL, 1); }
		@Override public String netContentType(int n) { return bufferType.substring(0, Math.min(n, bufferType.length())); }
	}

	// ---- the stack ----
	static PlayerSim sim;
	static OStack stack;
	static OCard first, second;
	static OButton fetchBtn, otherBtn;

	static String global(String name) {
		MemoryData g = TTalk.globalData;
		synchronized (g) { int i = g.nameList == null ? -1 : g.nameList.indexOf(name.toLowerCase()); return i < 0 ? "" : g.valueList.get(i); }
	}
	static void msg(String line) { CorePlayerTest.msg(sim, line); }
	static String log() { return global("gLog"); }
	static void clearLog() { msg("put empty into gLog"); }
	/** turns of the player, in real time too, until the log has a line with that text (or the time is up) */
	static void waitFor(String text, int millis) throws InterruptedException {
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end) {
			sim.turns(1);
			if (log().contains(text)) return;
			Thread.sleep(3);
		}
	}
	/** turns for a while, the work's threads given real time to end (nothing should come) */
	static void settle(int millis) throws InterruptedException {
		long end = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < end) { sim.turns(1); Thread.sleep(3); }
	}

	static OButton button(OCardBase owner, String name, int left, int top, String script) {
		OButton b = new OButton(owner, owner.newPartId());
		b.name = name; b.style = 2; b.showName = true;
		b.left = left; b.top = top; b.width = 80; b.height = 24; b.bgColor = Color.WHITE;
		owner.btnList.add(b); owner.partsList.add(b); owner.changed = true;
		b.setScript(script);
		return b;
	}

	/** Each task message as a line: its name, the short name of the object that took it, whether its id is the one
	 *  started last, its other arguments (taskFailed's text left out: the desktop's and the browser's say it each in its way) */
	static final String RECORDER =
		"on taskCompleted taskID, taskName, taskValue\n global gLog, gReq\n put \"completed|\" & the short name of me & \"|\" & (taskID is gReq) & \"|\" & taskName & \"|\" & taskValue & return after gLog\nend taskCompleted\n" +
		"on taskFailed taskID, taskName, errorCode, errorText\n global gLog, gReq\n put \"failed|\" & the short name of me & \"|\" & (taskID is gReq) & \"|\" & taskName & \"|\" & errorCode & \"|\" & (errorText is not empty) & return after gLog\nend taskFailed\n" +
		"on taskCancelled taskID, taskName\n global gLog, gReq\n put \"cancelled|\" & the short name of me & \"|\" & (taskID is gReq) & \"|\" & taskName & return after gLog\nend taskCancelled\n";

	/** the Other button: a click logs "other"; load URL's handlers */
	static final String OTHER = "on mouseUp\n global gLog\n put \"other\" & return after gLog\nend mouseUp\n" +
			"on loadDone u, s\n global gLog\n set the itemDelimiter to \"/\"\n put \"loadDone|\" & the last item of u & \"|\" & s & return after gLog\nend loadDone\n" +
			"on doLoad u\n load URL u with message \"loadDone\"\nend doLoad\n" +
			"on doUnload u\n global gLog\n unload URL u\n put \"unload=\" & the result & \"|\" & URLStatus(u) & \"|\" & the number of lines of the cachedURLs & return after gLog\nend doUnload\n" +
			"on report u\n global gLog\n put the cachedURLs into c\n put \"status=\" & the URLStatus of u & \"|\" & ((return & c & return) contains (return & u & return)) & \"|\" & (libURLErrorData(u) is not empty) & return after gLog\nend report\n" +
			"on readIt u, n\n global gLog\n put \"url=\" & (URL u - n) & return after gLog\nend readIt\n";

	/** the Post button: a request of each form (start task … sending … using … with headers …), and its ends with the server's answer */
	static final String POSTER = "on askFor how\n global gURL, gData, gHeaders, gReq\n" +
			" if how is \"data\" then start task \"fetchURL\" with gURL sending gData\n" +
			" if how is \"headers\" then start task \"fetchURL\" with gURL sending gData with headers gHeaders notifying me\n" +
			" if how is \"put\" then start task \"fetchURL\" with gURL with headers gHeaders using \"put\" sending gData & \"!\" for this card\n" +
			" if how is \"delete\" then start task \"fetchURL\" with gURL using \"DELETE\"\n" +
			" if how is \"get\" then start task \"fetchURL\" with gURL with headers {\"X-Key\": \"from a dictionary\"}\n" +
			" if how is \"dictionary\" then start task \"fetchURL\" with gURL sending {name: \"Taro\", tags: [\"a\", \"速い\"]}\n" +
			" if how is \"bytes\" then start task \"fetchURL\" with gURL & \"?hex\" sending numToByte(0) & numToByte(13) & numToByte(10) & numToByte(200) & numToByte(255) with headers \"Content-Type: image/png\"\n" +
			" if how is \"words\" then\n  put gURL into sending\n  put \"sending x\" into headers\n  start task \"fetchURL\" with sending sending headers\n end if\n" +
			" if how is \"brackets\" then start task \"fetchURL\" with (gURL & \"?hex\") sending (gData & \"b\") using (\"P\" & \"OST\") with headers {\"X-Key\": (\"a\" & 1)}\n" +
			" put it into gReq\nend askFor\n" +
			"on taskCompleted taskID, taskName, taskValue\n global gLog, gReq\n put \"completed|\" & (taskID is gReq) & \"|\" & taskValue & return after gLog\nend taskCompleted\n" +
			"on taskFailed taskID, taskName, errorCode, errorText, errorBody\n global gLog, gReq\n put \"failed|\" & (taskID is gReq) & \"|\" & errorCode & \"|\" & errorBody & return after gLog\nend taskFailed\n";

	/** {how, path, data, headers, the end wanted}: asked of the desktop, the JVM player and (tasks-browser.cjs) Chrome */
	static final String[][] ASKS = {
		{"data", "/echo", "name=Taro", "", "completed|true|POST application/x-www-form-urlencoded null name=Taro"},
		{"data", "/echo", "速い", "", "completed|true|POST application/x-www-form-urlencoded null 速い"},
		{"data", "/echo", "", "", "completed|true|POST  null "},
		{"headers", "/echo", "x", "Content-Type: text/plain\" & return & \"X-Key: a:b", "completed|true|POST text/plain a:b x"},
		{"put", "/echo", "x", "X-Key: k", "completed|true|PUT application/x-www-form-urlencoded k x!"},
		{"delete", "/echo", "", "", "completed|true|DELETE  null "},
		{"get", "/echo", "", "", "completed|true|GET  from a dictionary "},
		{"dictionary", "/echo", "", "", "completed|true|POST application/json null {\"name\":\"Taro\",\"tags\":[\"a\",\"速い\"]}"},
		{"bytes", "/echo", "", "", "completed|true|POST image/png null 000d0ac8ff"},
		{"words", "/echo", "", "", "completed|true|POST application/x-www-form-urlencoded null sending x"},
		{"brackets", "/echo", "a", "", "completed|true|POST application/x-www-form-urlencoded a1 6162"},
		{"data", "/303", "x", "", "completed|true|GET  null "},
		{"data", "/307", "x", "", "completed|true|POST application/x-www-form-urlencoded null x"},
		{"data", "/refuse", "no name", "", "failed|true|httpError|POST application/x-www-form-urlencoded null no name"},
	};

	static void setUp(PlayerSim s, Path dir, String name) throws Exception {
		Path folder = dir.resolve(name);
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		sim = PlayerSim.open(s, folder.toString(), "en");
		stack = HZ.stack();
		first = stack.curCard;
		first.btnList.clear(); first.fldList.clear(); first.partsList.clear();
		stack.setScript("");
		if (first.bg != null) first.bg.setScript("");
		first.setScript("");
		msg("doMenu \"New Card\"");
		second = stack.curCard;
		second.setScript("");
		msg("go card id " + first.id);
		check(HZ.stack().curCard == first, "on the first card");
		fetchBtn = button(first, "Fetch", 20, 40,
			"on mouseUp\n global gLog, gReq, gURL, gCard\n" +
			" if gCard then start task \"fetchURL\" with gURL notifying me for this card\n" +
			" else start task \"FetchURL\" with gURL\n" +
			" put it into gReq\n put \"started|\" & (it is not empty) & return after gLog\n" +
			" put \"handler end\" & return after gLog\nend mouseUp\n" + RECORDER);
		otherBtn = button(first, "Other", 120, 40, OTHER);
		button(first, "Post", 320, 40, POSTER);
		msg("global gLog, gReq, gURL, gCard");
	}

	/** Clicks the Fetch button for url (card: for this card) */
	static void fetch(String url, boolean card) {
		msg("put \"" + url + "\" into gURL");
		msg("put " + card + " into gCard");
		sim.click(fetchBtn.left + 10, fetchBtn.top + 10);
	}

	/** The scenarios; returns the task messages they brought, in order, for the two players to be compared. */
	static List<String> scenarios(boolean desktop) throws Exception {
		List<String> all = new ArrayList<>();

		// 1. success, its message after the starting handler's last line (the answer is there at once)
		clearLog();
		fetch(base + "/data.json", true);
		waitFor("completed", 5000);
		check(log().equals("started|true\nhandler end\ncompleted|Fetch|true|fetchURL|{\"name\":\"Taro\",\"age\":20}\n"), "success after the handler: " + log());
		all.add(log());

		// 2. a held answer: another button and a card change go on meanwhile; a stack task reaches its button off the card
		clearLog();
		CountDownLatch held = hold("two");
		fetch(base + "/slow?two", false);
		sim.click(otherBtn.left + 10, otherBtn.top + 10);
		msg("go card id " + second.id);
		check(HZ.stack().curCard == second, "went to the second card while the fetch waits");
		check(log().equals("started|true\nhandler end\nother\n"), "input while waiting: " + log());
		held.countDown();
		waitFor("completed", 5000);
		check(log().endsWith("completed|Fetch|true|fetchURL|slow two\n"), "a stack task gets to its button on another card: " + log());
		all.add(log());
		msg("go card id " + first.id);
		fetchBtn = (OButton) partOf(HZ.stack().curCard, fetchBtn.id);

		// 3. for this card: the card left and shown again is a new showing, the task's message is dropped
		clearLog();
		held = hold("three");
		fetch(base + "/slow?three", true);
		check(!ScriptTasks.ids().isEmpty(), "the task goes on");
		msg("go card id " + second.id);
		check(ScriptTasks.ids().isEmpty(), "leaving the card ends its task");
		msg("go card id " + first.id);
		held.countDown();
		settle(400);
		check(log().equals("started|true\nhandler end\n"), "no message for a card left and shown again: " + log());
		all.add(log());
		fetchBtn = (OButton) partOf(HZ.stack().curCard, fetchBtn.id);

		// 4. httpError, redirect followed
		clearLog();
		fetch(base + "/nothing-here", true);
		waitFor("failed", 5000);
		check(log().endsWith("failed|Fetch|true|fetchURL|httpError|true\n"), "httpError: " + log());
		all.add(log());
		clearLog();
		fetch(base + "/redirect", true);
		waitFor("completed", 5000);
		check(log().endsWith("completed|Fetch|true|fetchURL|fast, 速い\n"), "redirect: " + log());
		all.add(log());

		// 5. responseTooLarge, timeout, decodeError
		clearLog();
		System.setProperty("hz.task.maxBytes", "1000");
		fetch(base + "/big", true);
		System.clearProperty("hz.task.maxBytes");
		waitFor("failed", 5000);
		check(log().endsWith("failed|Fetch|true|fetchURL|responseTooLarge|true\n"), "responseTooLarge: " + log());
		all.add(log());
		clearLog();
		held = hold("timeout");
		System.setProperty("hz.task.timeoutMs", "300");
		fetch(base + "/slow?timeout", true);
		System.clearProperty("hz.task.timeoutMs");
		waitFor("failed", 5000);
		held.countDown();
		check(log().endsWith("failed|Fetch|true|fetchURL|timeout|true\n"), "timeout: " + log());
		all.add(log());
		clearLog();
		fetch(base + "/bad", true);
		waitFor("failed", 5000);
		check(log().endsWith("failed|Fetch|true|fetchURL|decodeError|true\n"), "decodeError: " + log());
		all.add(log());

		// 6. cancel task: true once, false after; the answer that comes later is dropped
		clearLog();
		held = hold("cancel");
		fetch(base + "/slow?cancel", true);
		msg("cancel task gReq");
		msg("put \"it=\" & it & return after gLog");
		msg("cancel task gReq");
		msg("put \"again=\" & it & return after gLog");
		msg("cancel task \"task-999999\"");
		msg("put \"unknown=\" & it & return after gLog");
		held.countDown();
		settle(300);
		// (taskCancelled comes once the handler that cancels has ended, before the next line typed)
		check(log().equals("started|true\nhandler end\ncancelled|Fetch|true|fetchURL\nit=true\nagain=false\nunknown=false\n"), "cancel: " + log());
		all.add(log());

		// 7. the race, both orders: the answer taken first (cancel then false), the cancel taken first (the answer dropped).
		// (Each answer held until the click is over, then let in: a quick one could be taken in the click's own turns)
		clearLog();
		held = hold("first");
		fetch(base + "/slow?first", true);
		held.countDown();
		waitReported();
		msg("cancel task gReq"); // (queued behind the answer: the answer is taken first)
		msg("put \"late cancel=\" & it & return after gLog");
		check(log().equals("started|true\nhandler end\ncompleted|Fetch|true|fetchURL|slow first\nlate cancel=false\n"), "answer first: " + log());
		all.add(log());
		clearLog();
		held = hold("second");
		fetch(base + "/slow?second", true);
		held.countDown();
		waitReported(); // the answer is in, not taken yet: the cancel decides (as on the script thread before it)
		check(ScriptTasks.cancel(global("gReq"), fetchBtn), "the cancel taken first wins");
		settle(200);
		check(log().equals("started|true\nhandler end\ncancelled|Fetch|true|fetchURL\n"), "cancel first: " + log());
		all.add(log());

		// 8. a deleted target gets nothing, and its task ends
		clearLog();
		held = hold("deleted");
		msg("put \"" + base + "/slow?deleted\" into gURL");
		OButton temp = button(first, "Temp", 220, 40, RECORDER);
		msg("start task \"fetchURL\" with gURL notifying cd btn \"Temp\"");
		msg("put it into gReq");
		check(!ScriptTasks.ids().isEmpty(), "the task for Temp goes on");
		first.btnList.remove(temp); first.partsList.remove(temp);
		msg("put \"deleted\" & return after gLog");
		check(ScriptTasks.ids().isEmpty(), "deleting the target ends its task");
		held.countDown();
		settle(300);
		check(log().equals("deleted\n"), "no message for a deleted target: " + log());
		all.add(log());

		// 8b. the same for a panel: one that is there gets its message, a deleted one nothing
		clearLog();
		OPanel kept = first.newPanel("Kept");
		kept.setScript(RECORDER);
		// (the reply held until the task's id is in gReq, as in the other cases: a quick one could come between the two lines)
		held = hold("kept");
		msg("start task \"fetchURL\" with \"" + base + "/slow?kept\" notifying panel \"Kept\"");
		msg("put it into gReq");
		held.countDown();
		waitFor("completed", 5000);
		check(log().equals("completed|Kept|true|fetchURL|slow kept\n"), "a panel target gets its message: " + log());
		clearLog();
		held = hold("panel");
		msg("start task \"fetchURL\" with \"" + base + "/slow?panel\" notifying panel \"Kept\"");
		msg("put it into gReq");
		msg("delete panel \"Kept\"");
		msg("put \"panel deleted\" & return after gLog");
		check(ScriptTasks.ids().isEmpty(), "deleting the panel ends its task");
		held.countDown();
		settle(300);
		check(log().equals("panel deleted\n"), "no message for a deleted panel: " + log());
		all.add(log());

		// 9. errors at the start are script errors
		for (String bad : new String[] {"start task \"sleep\" with 1", "start task \"fetchURL\" with \"file:///etc/passwd\"",
				"start task \"fetchURL\" with \"http://user@127.0.0.1/\"", "start task \"fetchURL\" with \"ftp://example.com\""}) {
			sim.dialogs.clear();
			msg(bad);
			check(!sim.dialogs.isEmpty() || sim.posts.stream().anyMatch(p -> p.contains("rror")), "a script error for: " + bad + " " + sim.posts);
		}
		System.setProperty("hz.task.running", "1"); System.setProperty("hz.task.waiting", "1");
		held = hold("limit");
		msg("put \"" + base + "/slow?limit\" into gURL");
		msg("start task \"fetchURL\" with gURL");
		msg("start task \"fetchURL\" with gURL");
		sim.dialogs.clear(); sim.posts.clear();
		msg("start task \"fetchURL\" with gURL");
		check(!sim.dialogs.isEmpty() || sim.posts.stream().anyMatch(p -> p.contains("rror")), "a script error past the limits " + sim.posts);
		check(ScriptTasks.ids().split("\n").length == 2, "one running, one waiting: " + ScriptTasks.ids());
		System.clearProperty("hz.task.running"); System.clearProperty("hz.task.waiting");
		held.countDown();
		settle(500);
		check(ScriptTasks.ids().isEmpty(), "the waiting task ran when the first ended: " + ScriptTasks.ids());

		// 10. OpenXTalk load URL: the cache URL reads use, URLStatus, the cachedURLs, unload, one fetch for two loads
		clearLog();
		int before = counter.get();
		String cu = base + "/counter", missing = base + "/nothing-here";
		java.util.function.BiConsumer<String, String> send = (handler, url) -> msg("send \"" + handler + " \" & quote & \"" + url + "\" & quote to cd btn \"Other\"");
		CountDownLatch counterHeld = hold("counter"); // (the answer held until both loads are asked: a quick one could end the first)
		send.accept("doLoad", cu);
		send.accept("report", cu);
		send.accept("doLoad", cu); // (loading: no second fetch, its message when the first ends)
		counterHeld.countDown();
		waitFor("loadDone|counter|cached\nloadDone", 5000);
		int fetched = counter.get() - before;
		msg("send \"readIt \" & quote & \"" + cu + "\" & quote & \"," + before + "\" to cd btn \"Other\"");
		send.accept("report", cu);
		send.accept("doLoad", cu); // (cached: the message at once, no fetch)
		settle(100);
		send.accept("doUnload", cu);
		send.accept("doUnload", cu);
		send.accept("doLoad", missing);
		waitFor("|error", 5000);
		send.accept("report", missing);
		send.accept("doUnload", missing);
		check(fetched == 1, "two loads of one URL fetch it once: " + fetched + "\n" + log());
		check(log().equals("status=loading|false|false\nloadDone|counter|cached\nloadDone|counter|cached\nurl=1\nstatus=cached|true|false\n" +
			"loadDone|counter|cached\nunload=|empty|0\nunload=can't find url|empty|0\nloadDone|nothing-here|error\nstatus=error|false|true\nunload=|empty|0\n")
			|| log().equals("status=loading|false|false\nloadDone|counter|cached\nloadDone|counter|cached\nurl=1\nstatus=cached|true|false\n" +
			"loadDone|counter|cached\nunload=||0\nunload=can't find url||0\nloadDone|nothing-here|error\nstatus=error|false|true\nunload=||0\n"), "load URL: " + log());
		check(counter.get() - before == 1, "URL reads the cached copy: " + (counter.get() - before));
		all.add(log());

		// 11. data, methods and headers: what the server got, and what it says of an error (taskFailed's fifth parameter)
		msg("global gData, gHeaders");
		for (String[] a : ASKS) {
			clearLog();
			msg("put \"" + base + a[1] + "\" into gURL");
			msg("put \"" + a[2] + "\" into gData");
			msg("put \"" + a[3] + "\" into gHeaders");
			msg("send \"askFor " + a[0] + "\" to cd btn \"Post\"");
			waitFor("|true|", 5000);
			check(log().equals(a[4] + "\n"), "request " + a[0] + " " + a[1] + ": " + log());
			all.add(log());
		}
		// an error's answer past the limit: the error all the same, without it
		clearLog();
		msg("put \"" + base + "/refuse\" into gURL");
		msg("put \"" + "y".repeat(200) + "\" into gData");
		System.setProperty("hz.task.maxBytes", "100");
		msg("send \"askFor data\" to cd btn \"Post\"");
		System.clearProperty("hz.task.maxBytes");
		waitFor("|true|", 5000);
		check(log().equals("failed|true|httpError|\n"), "a large error: " + log());
		all.add(log());
		// wrong at once: a script error, and nothing starts
		for (String bad : new String[] {"sending \"x\" using \"GET\"", "using \"TRACE\"", "with headers \"no colon\"", "with headers \"Host: x\"", "sending", "sending \"x\" using"}) {
			sim.dialogs.clear(); sim.posts.clear();
			msg("start task \"fetchURL\" with \"" + base + "/echo\" " + bad);
			check(!sim.dialogs.isEmpty() || sim.posts.stream().anyMatch(p -> p.contains("rror")), "a script error for: " + bad + " " + sim.posts);
			check(ScriptTasks.ids().isEmpty(), "no task for: " + bad);
		}
		// a player whose page cannot fetch cannot wait for an answer: post says what to use instead (with one: waits)
		if (desktop) {
			sim.dialogs.clear(); sim.posts.clear();
			msg("post \"x\" to URL \"" + base + "/echo\"");
			check((sim.dialogs.toString() + sim.posts).contains("start task"), "post in the player: " + sim.dialogs + sim.posts);
		}
		// a handler of the stack's own named post is called as before
		clearLog();
		HZ.stack().setScript("on post what\n global gLog\n put \"own \" & what & return after gLog\nend post");
		msg("post \"card\"");
		check(log().equals("own card\n"), "the stack's own post: " + log());
		HZ.stack().setScript("");
		return all;
	}

	/** get URL "http…", URL "http…", get URL … with headers and post in the browser player: the handler waits for the page's
	 *  fetch, the screen and input going on; errors as the desktop has them; Command-period ends the wait; in a stepFrame
	 *  handler too, the input of the meantime coming after it */
	static void waits(Page page) throws Exception {
		clearLog();
		msg("get URL \"" + base + "/fast\"\nput it & return after gLog");
		check(log().equals("fast, 速い\n"), "get URL waits: " + log());
		clearLog();
		msg("put \"<\" & URL \"" + base + "/data.json\" & \">\" & return after gLog");
		check(log().equals("<{\"name\":\"Taro\",\"age\":20}>\n"), "URL in an expression: " + log());
		clearLog();
		msg("get URL \"" + base + "/echo\" with headers \"X-Key: k\"\nput it & return after gLog");
		check(log().equals("GET  k \n"), "with headers: " + log());
		clearLog();
		msg("post \"name=Taro\" to URL \"" + base + "/echo\"\nput it & \"|\" & the result & return after gLog");
		check(log().equals("POST application/x-www-form-urlencoded null name=Taro|\n"), "post: " + log());
		clearLog();
		msg("post \"x\" to URL \"" + base + "/refuse\"\nput it & \"|\" & (the result contains \"422\") & return after gLog");
		check(log().equals("POST application/x-www-form-urlencoded null x|true\n"), "an error's answer in it, the error in the result: " + log());
		// errors, each a script error the handler can catch
		for (String[] bad : new String[][] {{base + "/nothing", "404"}, {"http://127.0.0.1:1/", "CORS"}, {"ftp://example.com/", "HTTP or HTTPS"}}) {
			clearLog();
			msg("try\nget URL \"" + bad[0] + "\"\nput \"got\" after gLog\ncatch e\nput e after gLog\nend try");
			check(log().contains(bad[1]) && !log().contains("got"), "the error of " + bad[0] + ": " + log());
		}
		// a click while it waits is not lost, and Command-period ends the wait
		CountDownLatch never = hold("never");
		clearLog();
		page.abortAt = page.now + 2_000_000_000L;
		msg("put \"before\" after gLog\nget URL \"" + base + "/slow?never\"\nput \"after\" after gLog");
		check(log().equals("before"), "Command-period ends the wait: " + log());
		check(page.cancelled.size() > 0 && ScriptTasks.ids().isEmpty(), "and the fetch");
		never.countDown();
		sim.turns(3);
		// in a game loop's tick
		clearLog();
		HZ.stack().curCard.setScript("on stepFrame\n global gLog, gAsked\n if gAsked is empty then\n  put 1 into gAsked\n  get URL \"" + base + "/fast\"\n  put \"tick \" & it & return after gLog\n end if\nend stepFrame");
		msg("set the stepRate of this card to 30");
		page.events.add(new int[] {PlayerHost.DOWN, 160, 52, 0, 0, 0, 1}); page.events.add(new int[] {PlayerHost.UP, 160, 52, 0, 0, 0, 1});
		waitFor("other", 5000);
		check(log().contains("tick fast, 速い\n") && log().contains("other"), "a stepFrame handler waits, the click comes after: " + log());
		msg("set the stepRate of this card to empty");
		HZ.stack().curCard.setScript("");
		// open URL: the page opens it; what is no page of the web is refused as on the desktop
		page.posts.clear(); clearLog();
		msg("open URL \"https://example.com/a?b=1\"\nput \"[\" & the result & \"]\" after gLog");
		check(page.posts.contains("link: https://example.com/a?b=1"), "open URL goes to the page: " + page.posts);
		check(log().equals("[]"), "and has no error: " + log());
		page.posts.clear(); clearLog();
		msg("open URL \"javascript:alert(1)\"\nput the result after gLog");
		check(page.posts.stream().noneMatch(p -> p.startsWith("link")) && log().startsWith("Could not open"), "only web pages and mail: " + log() + page.posts);
	}

	static OObject partOf(OCardBase base, int id) { for (OObject p : base.partsList) if (p.id == id) return p; throw new AssertionError("no part " + id); }

	/** until the work's answer is in (reported, not yet taken by the script thread) */
	static void waitReported() throws InterruptedException {
		long end = System.currentTimeMillis() + 5000;
		while (System.currentTimeMillis() < end) {
			if (sim instanceof Page) { // (the page's end event, then its pieces: the player takes them in its turns)
				Page p = (Page) sim;
				if (!p.net.isEmpty() || ScriptTasks.reportsWaiting() > 0) {
					while (ScriptTasks.reportsWaiting() == 0 && System.currentTimeMillis() < end) { pumpNetOnly(p); Thread.sleep(2); }
					return;
				}
			} else if (ScriptTasks.reportsWaiting() > 0) return;
			Thread.sleep(2);
		}
		throw new AssertionError("no answer came");
	}
	/** the page's events only, no queued message run (the answer stays untaken) */
	static void pumpNetOnly(Page p) { int[] e; while ((e = p.net.poll()) != null) PlayerNet.event(p, e); }

	/** 10. the stack closed and opened again: the old task's answer reaches neither */
	static void stackReopened(Path dir) throws Exception {
		clearLog();
		CountDownLatch held = hold("reopen");
		msg("put \"" + base + "/slow?reopen\" into gURL");
		msg("put false into gCard");
		sim.click(fetchBtn.left + 10, fetchBtn.top + 10);
		check(!ScriptTasks.ids().isEmpty(), "the stack task goes on");
		String path = stack.path;
		Path other = dir.resolve("Other.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), other);
		msg("go stack \"" + other + "\"");
		check(HZ.stack() != stack, "another stack is open");
		check(ScriptTasks.ids().isEmpty(), "closing the stack ends its tasks");
		msg("go stack \"" + path + "\"");
		held.countDown();
		settle(400);
		check(!log().contains("completed"), "no message after the stack was opened again: " + log());
	}

	/** 11. a stack left for another in a new window keeps its stack tasks (their ends wait), ends its card tasks, and gets
	 *  the ends when it is brought back (resumeStack); its window closed: they end */
	static void suspended(Path dir) throws Exception {
		clearLog();
		CountDownLatch held = hold("suspend"), heldCard = hold("suspendcard");
		msg("put \"" + base + "/slow?suspendcard\" into gURL");
		msg("put true into gCard");
		sim.click(fetchBtn.left + 10, fetchBtn.top + 10);
		msg("global gCardReq");
		msg("put gReq into gCardReq");
		msg("put \"" + base + "/slow?suspend\" into gURL");
		msg("put false into gCard");
		sim.click(fetchBtn.left + 10, fetchBtn.top + 10);
		check(ScriptTasks.ids().split("\n").length == 2, "two tasks: " + ScriptTasks.ids());
		String path = stack.path;
		Path other = dir.resolve("Window.hzb");
		if (!Files.exists(other)) NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), other);
		msg("go stack \"" + other + "\" in a new window");
		check(HZ.stack() != stack, "the other stack is shown");
		check(ScriptTasks.ids().split("\n").length == 1 && !ScriptTasks.ids().contains(global("gCardReq")), "the card task ended, the stack task goes on: " + ScriptTasks.ids());
		held.countDown(); heldCard.countDown();
		settle(400);
		check(!log().contains("completed"), "nothing while the stack is in its window: " + log());
		msg("go stack \"" + path + "\"");
		stack = HZ.stack();
		waitFor("completed", 3000);
		check(log().endsWith("completed|Fetch|true|fetchURL|slow suspend\n") && log().split("completed").length == 2, "the end once the stack is back: " + log());
		fetchBtn = (OButton) partOf(HZ.stack().curCard, fetchBtn.id);
		otherBtn = (OButton) partOf(HZ.stack().curCard, otherBtn.id);
		first = HZ.stack().curCard;
	}

	public static void main(String[] args) throws Exception {
		// --web <folder>: the same stack exported for the web (tools/wasm-core/tasks-browser.cjs drives it in Chrome)
		if (args.length == 2 && args[0].equals("--web")) {
			Path dir = Files.createTempDirectory("script-tasks-web");
			setUp(new PlayerSim(), dir, "Tasks.hzb");
			// (and start task function's: ScriptTaskFunctionTest's buttons)
			button(first, "Sum", 20, 80, ScriptTaskFunctionTest.SUM + RECORDER);
			button(first, "Spin", 120, 80, ScriptTaskFunctionTest.LONG + ScriptTaskFunctionTest.START_ONE);
			stack.saveXML = XMLwrite.withoutAutosave(stack);
			check(stack.saveXML.saveStackNow(), "save the Web fixture");
			WebExport.export(stack, new java.io.File("build/wasm-core/web-player"), new java.io.File(args[1]));
			// the requests of the Post button, for tasks-browser.cjs to ask the same in Chrome
			StringBuilder asks = new StringBuilder("[");
			for (String[] a : ASKS) {
				asks.append(asks.length() > 1 ? ",\n[" : "[");
				for (int i = 0; i < a.length; i++) asks.append(i > 0 ? "," : "").append('"').append(a[i].replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
				asks.append("]");
			}
			Files.writeString(Path.of(args[1] + "-asks.json"), asks.append("]\n"));
			System.exit(0);
		}
		try { run(); }
		catch (Throwable t) { t.printStackTrace(); System.exit(1); }
	}

	static void run() throws Exception {
		serve();
		Path dir = Files.createTempDirectory("script-tasks");

		// the desktop: threads, the permission gate (scripted: localhost is refused), redirects (ScriptWeb.TASKS)
		Sandbox.enabled = true;
		Sandbox.decider = r -> r.subject != null && r.subject.startsWith("localhost") ? Sandbox.Answer.DENY : Sandbox.Answer.ALLOW_ONCE;
		ScriptTasks.backendForTest = ScriptWeb.TASKS;
		setUp(new PlayerSim(), dir, "Desktop.hzb");
		List<String> desktop = scenarios(true);
		// permissionDenied: the gate asks for the stack that started it, the redirect's host too
		clearLog();
		fetch(base.replace("127.0.0.1", "localhost") + "/fast", true);
		waitFor("failed", 5000);
		check(log().endsWith("failed|Fetch|true|fetchURL|permissionDenied|true\n"), "permissionDenied: " + log());
		stackReopened(dir);
		suspended(dir);

		// the browser player's protocol (PlayerNet, the page's fetch)
		ScriptTasks.backendForTest = null;
		ScriptTasks.endAll();
		Page page = new Page();
		setUp(page, dir, "Web.hzb");
		check(UiHost.get().scriptTaskBackend() instanceof PlayerNet, "the player's backend is the page's");
		List<String> web = scenarios(false);
		waits(page);
		stackReopened(dir);
		suspended(dir);

		for (int i = 0; i < desktop.size(); i++) check(desktop.get(i).equals(web.get(i)), "scenario " + (i + 1) + " desktop vs browser:\n" + desktop.get(i) + "---\n" + web.get(i));
		check(desktop.size() == web.size(), "as many scenarios");

		// an unhandled task message is let go, as a system message (no script error)
		sim.dialogs.clear(); sim.posts.clear();
		msg("put \"" + base + "/fast\" into gURL");
		msg("start task \"fetchURL\" with gURL notifying this stack");
		settle(300);
		check(sim.dialogs.isEmpty() && sim.posts.stream().noneMatch(p -> p.contains("rror")), "no error for an unhandled taskCompleted " + sim.dialogs + sim.posts);
		System.out.println("ScriptTasksTest passed (" + desktop.size() + " scenarios on both players)");
		System.exit(0);
	}
}
