import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * hz mcp's check_web: the stack exported for the web (as export_stack format web, into a folder of its own that goes
 * afterwards), served on this computer only (WebTestServer: 127.0.0.1) and opened in a headless Chrome (or Chromium, Edge)
 * with a profile of its own, never the user's: what the page wrote to its console (the player's script errors, files that
 * could not be loaded, its warnings), the page's own errors, the requests that failed, how long the first frame took, and the
 * page as a picture after some seconds of running. Without such a browser: the export's notes only, and what is missing.
 * Chrome is driven over its DevTools protocol (a WebSocket on the loopback address); it and the server are stopped at the end.
 */
final class HzMcpWebCheck {
	private HzMcpWebCheck() {}

	/** The browser to use: HZ_CHROME, else Chrome, Chromium or Edge where they are usually installed; null: none */
	static File browser() {
		String env = System.getenv("HZ_CHROME");
		if (env != null && !env.isBlank() && new File(env).canExecute()) return new File(env);
		List<String> places = new ArrayList<>();
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("mac")) {
			for (String app : List.of("Google Chrome", "Chromium", "Microsoft Edge", "Google Chrome Canary")) {
				places.add("/Applications/" + app + ".app/Contents/MacOS/" + app);
				places.add(System.getProperty("user.home") + "/Applications/" + app + ".app/Contents/MacOS/" + app);
			}
		} else if (os.contains("win")) {
			for (String base : new String[] {System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA")}) {
				if (base == null) continue;
				places.add(base + "\\Google\\Chrome\\Application\\chrome.exe");
				places.add(base + "\\Microsoft\\Edge\\Application\\msedge.exe");
				places.add(base + "\\Chromium\\Application\\chrome.exe");
			}
		} else {
			for (String n : List.of("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge"))
				for (String dir : List.of("/usr/bin/", "/usr/local/bin/", "/snap/bin/")) places.add(dir + n);
		}
		for (String p : places) { File f = new File(p); if (f.canExecute()) return f; }
		return null;
	}

	/** The check of an export folder (made by the caller): into m, the page's picture returned (null: none) */
	static byte[] check(HzMcp server, File site, Map<String, Object> a, Map<String, Object> m) throws HzMcp.ToolError, IOException {
		double seconds = a.get("seconds") instanceof Number n ? n.doubleValue() : 3;
		if (!(seconds >= 0) || seconds > 30) throw new HzMcp.ToolError("seconds: how long it runs after its first frame, 0 to 30 (default 3)");
		int loadLimit = HzMcp.num(a, "load_timeout", 60);
		if (loadLimit < 5 || loadLimit > 300) throw new HzMcp.ToolError("load_timeout: 5 to 300 seconds (default 60)");
		int w = 1280, h = 800;
		if (a.get("size") instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number x && l.get(1) instanceof Number y) {
			w = x.intValue(); h = y.intValue();
			if (w < 320 || h < 240 || w > 2560 || h > 1600) throw new HzMcp.ToolError("size: [width, height] of the browser's window, 320×240 to 2560×1600");
		}
		File chrome = browser();
		if (chrome == null) {
			m.put("browser", null);
			m.put("browserNote", "No Chrome, Chromium or Edge was found (HZ_CHROME names one): the export was checked, not run. export_stack "
				+ "format web writes it, and HyperZebra's File ▸ Export for Web… can open it in the user's browser.");
			return null;
		}
		m.put("browser", chrome.getName());
		File profile = Files.createTempDirectory("hz-webcheck-profile-").toFile();
		WebTestServer web = WebTestServer.start(site);
		Process p = null;
		Cdp cdp = null;
		boolean[] cancelled = {false};
		try {
			List<String> cmd = new ArrayList<>(List.of(chrome.getPath(), "--headless=new", "--remote-debugging-port=0",
				"--remote-debugging-address=127.0.0.1", "--user-data-dir=" + profile.getPath(), "--no-first-run", "--no-default-browser-check",
				"--disable-extensions", "--disable-background-networking", "--disable-sync", "--disable-component-update",
				"--disable-default-apps", "--mute-audio", "--autoplay-policy=no-user-gesture-required", "--window-size=" + w + "," + h,
				"--enable-unsafe-swiftshader", "about:blank"));
			p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(new File(profile, "chrome.log")).start();
			Process started = p;
			server.onCancel = () -> { cancelled[0] = true; started.destroyForcibly(); };
			File portFile = new File(profile, "DevToolsActivePort");
			long until = System.currentTimeMillis() + 20_000;
			while (!portFile.isFile() || portFile.length() == 0) {
				if (cancelled[0]) throw new HzMcp.ToolError("Cancelled");
				if (!p.isAlive()) throw new HzMcp.ToolError(chrome.getName() + " ended at once (exit " + p.exitValue() + "): " + tail(new File(profile, "chrome.log")));
				if (System.currentTimeMillis() > until) throw new HzMcp.ToolError(chrome.getName() + " did not open its DevTools port within 20 s");
				sleep(100);
			}
			sleep(100);
			int port = Integer.parseInt(Files.readAllLines(portFile.toPath(), StandardCharsets.UTF_8).get(0).trim());
			String ws = pageSocket(port);
			cdp = Cdp.open(ws);
			cdp.call("Runtime.enable", null);
			cdp.call("Log.enable", null);
			cdp.call("Network.enable", null);
			cdp.call("Page.enable", null);
			String url = web.url() + "?click=0";
			long t0 = System.nanoTime();
			cdp.call("Page.navigate", LspJson.obj("url", url));
			// the first frame of the card (the page sets hzShownAt then), or the page's status if it stops
			Object shown = null;
			long limit = System.nanoTime() + loadLimit * 1_000_000_000L;
			while (System.nanoTime() < limit) {
				if (cancelled[0]) throw new HzMcp.ToolError("Cancelled");
				shown = cdp.evaluate("window.hzShownAt");
				if (shown instanceof Number) break;
				sleep(200);
			}
			if (shown instanceof Number n) m.put("firstFrameMs", Math.round(n.doubleValue()));
			else m.put("firstFrame", "no frame of the card within " + loadLimit + " s (load_timeout)");
			if (shown instanceof Number) {
				long end = System.nanoTime() + Math.round(seconds * 1e9);
				while (System.nanoTime() < end) { if (cancelled[0]) throw new HzMcp.ToolError("Cancelled"); sleep(100); }
				m.put("ranSeconds", seconds);
			}
			m.put("wallSeconds", Math.round((System.nanoTime() - t0) / 1e7) / 100.0);
			Object status = cdp.evaluate("window.hzStatus || ''");
			if (status instanceof String st && !st.isBlank()) m.put("pageStatus", st);
			Object title = cdp.evaluate("document.title");
			if (title instanceof String t) m.put("title", t);
			byte[] png = null;
			Object shot = cdp.call("Page.captureScreenshot", LspJson.obj("format", "png"));
			String data = LspJson.str(shot, "data");
			if (data != null) png = Base64.getDecoder().decode(data);
			cdp.report(m);
			return png;
		} finally {
			server.onCancel = null;
			if (cdp != null) cdp.close();
			if (p != null) {
				p.destroy();
				try { if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly().waitFor(5, TimeUnit.SECONDS); }
				catch (InterruptedException e) { p.destroyForcibly(); Thread.currentThread().interrupt(); }
			}
			web.stop();
			try { CliSession.deleteTree(profile.toPath()); } catch (IOException ignored) { }
		}
	}

	/** The page's DevTools socket (the tab about:blank opened in) */
	private static String pageSocket(int port) throws HzMcp.ToolError {
		HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
		long until = System.currentTimeMillis() + 10_000;
		String why = "no page";
		while (System.currentTimeMillis() < until) {
			try {
				HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/json/list")).timeout(Duration.ofSeconds(5)).build(),
					HttpResponse.BodyHandlers.ofString());
				if (LspJson.parse(r.body()) instanceof List<?> targets)
					for (Object t : targets) if ("page".equals(LspJson.str(t, "type")) && LspJson.str(t, "webSocketDebuggerUrl") != null)
						return LspJson.str(t, "webSocketDebuggerUrl");
			} catch (IOException e) { why = e.toString(); }
			catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
			sleep(200);
		}
		throw new HzMcp.ToolError("The browser's page could not be reached: " + why);
	}

	private static void sleep(long ms) {
		try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
	}

	private static String tail(File log) {
		try {
			String s = Files.readString(log.toPath(), StandardCharsets.UTF_8).strip();
			return s.length() > 600 ? "…" + s.substring(s.length() - 600) : s;
		} catch (IOException e) { return ""; }
	}

	/** A DevTools connection: calls by id, and the page's console, errors and failed requests as they come */
	static final class Cdp implements WebSocket.Listener {
		private WebSocket socket;
		private final AtomicInteger ids = new AtomicInteger();
		private final Map<Integer, CompletableFuture<Object>> waiting = new ConcurrentHashMap<>();
		private final StringBuilder part = new StringBuilder();
		final List<Map<String, Object>> console = new ArrayList<>(), exceptions = new ArrayList<>(), failed = new ArrayList<>();
		final Map<String, String> urls = new ConcurrentHashMap<>();
		int consoleDropped, logs;
		static final int MAX = 100;

		static Cdp open(String url) throws HzMcp.ToolError {
			Cdp c = new Cdp();
			try {
				c.socket = HttpClient.newHttpClient().newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10))
					.buildAsync(URI.create(url), c).get(15, TimeUnit.SECONDS);
			} catch (Exception e) { throw new HzMcp.ToolError("The browser's DevTools could not be reached: " + e); }
			return c;
		}

		/** A method's result (an error: ToolError) */
		Object call(String method, Map<String, Object> params) throws HzMcp.ToolError {
			int id = ids.incrementAndGet();
			CompletableFuture<Object> f = new CompletableFuture<>();
			waiting.put(id, f);
			Map<String, Object> msg = LspJson.obj("id", id, "method", method);
			if (params != null) msg.put("params", params);
			try {
				socket.sendText(LspJson.write(msg), true).get(10, TimeUnit.SECONDS);
				Object r = f.get(30, TimeUnit.SECONDS);
				if (r instanceof Map<?, ?> mm && mm.get("error") != null) throw new HzMcp.ToolError(method + ": " + LspJson.write(mm.get("error")));
				return r instanceof Map<?, ?> mm ? mm.get("result") : null;
			} catch (HzMcp.ToolError e) { throw e; }
			catch (Exception e) { throw new HzMcp.ToolError(method + " got no answer from the browser: " + e); }
			finally { waiting.remove(id); }
		}

		/** An expression's value in the page (null when it has none) */
		Object evaluate(String expression) throws HzMcp.ToolError {
			Object r = call("Runtime.evaluate", LspJson.obj("expression", expression, "returnByValue", true));
			return LspJson.map(r, "result") == null ? null : LspJson.map(r, "result").get("value");
		}

		@Override public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
			synchronized (part) {
				part.append(data);
				if (last) {
					String text = part.toString();
					part.setLength(0);
					try { received(LspJson.parse(text)); } catch (RuntimeException ignored) { }
				}
			}
			ws.request(1);
			return null;
		}

		private void received(Object o) {
			if (!(o instanceof Map<?, ?> msg)) return;
			if (msg.get("id") instanceof Number n) {
				CompletableFuture<Object> f = waiting.get(n.intValue());
				if (f != null) f.complete(msg);
				return;
			}
			String method = LspJson.str(msg, "method");
			Map<String, Object> p = LspJson.map(msg, "params");
			if (method == null || p == null) return;
			synchronized (this) {
				switch (method) {
					case "Runtime.consoleAPICalled": {
						String type = LspJson.str(p, "type");
						StringBuilder b = new StringBuilder();
						for (Object arg : LspJson.list(p, "args")) {
							Object v = arg instanceof Map<?, ?> am ? (am.get("value") != null ? am.get("value") : am.get("description")) : arg;
							if (b.length() > 0) b.append(' ');
							b.append(v);
						}
						if ("log".equals(type) || "info".equals(type) || "debug".equals(type)) logs++;
						add(console, LspJson.obj("level", type, "text", shorten(b.toString()), "scriptError", looksLikeScriptError(b.toString())));
						break;
					}
					case "Runtime.exceptionThrown": {
						Map<String, Object> d = LspJson.map(p, "exceptionDetails");
						Map<String, Object> ex = d == null ? null : LspJson.map(d, "exception");
						String text = ex != null && LspJson.str(ex, "description") != null ? LspJson.str(ex, "description") : d == null ? "?" : LspJson.str(d, "text");
						add(exceptions, LspJson.obj("text", shorten(text), "url", d == null ? null : LspJson.str(d, "url"), "line", d == null ? null : d.get("lineNumber")));
						break;
					}
					case "Log.entryAdded": {
						Map<String, Object> e = LspJson.map(p, "entry");
						if (e == null || !"error".equals(LspJson.str(e, "level")) || "network".equals(LspJson.str(e, "source"))) break; // (failed requests: below)
						add(console, LspJson.obj("level", "error", "text", shorten(LspJson.str(e, "text")), "source", LspJson.str(e, "source")));
						break;
					}
					case "Network.requestWillBeSent": {
						Map<String, Object> r = LspJson.map(p, "request");
						if (r != null && LspJson.str(p, "requestId") != null) urls.put(LspJson.str(p, "requestId"), String.valueOf(LspJson.str(r, "url")));
						break;
					}
					case "Network.responseReceived": {
						Map<String, Object> r = LspJson.map(p, "response");
						int status = r == null ? 0 : LspJson.num(r, "status", 0);
						String u = r == null ? null : LspJson.str(r, "url");
						if (status >= 400 && (u == null || !u.endsWith("/favicon.ico"))) add(failed, LspJson.obj("url", u, "status", status));
						break;
					}
					case "Network.loadingFailed": {
						if (Boolean.TRUE.equals(p.get("canceled"))) break;
						add(failed, LspJson.obj("url", urls.get(String.valueOf(LspJson.str(p, "requestId"))), "error", LspJson.str(p, "errorText")));
						break;
					}
					default:
				}
			}
		}

		private void add(List<Map<String, Object>> list, Map<String, Object> e) {
			// (the same again: counted on the one before)
			for (Map<String, Object> was : list) {
				Map<String, Object> same = new LinkedHashMap<>(was);
				same.remove("times");
				if (same.equals(e)) { was.put("times", (was.get("times") instanceof Integer n ? n : 1) + 1); return; }
			}
			if (list.size() < MAX) list.add(e); else consoleDropped++;
		}

		private static boolean looksLikeScriptError(String s) {
			String t = s.toLowerCase(Locale.ROOT);
			return t.contains("script error") || t.contains("xtalkexception") || t.contains("can't understand") || t.contains("cannot understand") || t.contains("never heard of");
		}

		private static String shorten(String s) { return s == null ? "" : s.length() > 500 ? s.substring(0, 500) + " …" : s; }

		synchronized void report(Map<String, Object> m) {
			List<Map<String, Object>> problems = new ArrayList<>(), others = new ArrayList<>();
			for (Map<String, Object> c : console) {
				String level = LspJson.str(c, "level");
				if (!Boolean.TRUE.equals(c.get("scriptError"))) c.remove("scriptError");
				if ("error".equals(level) || "warning".equals(level) || "assert".equals(level)) problems.add(c); else others.add(c);
			}
			m.put("console", problems);
			if (!others.isEmpty()) m.put("consoleLog", others.size() > 30 ? others.subList(0, 30) : others);
			if (!exceptions.isEmpty()) m.put("pageErrors", exceptions);
			if (!failed.isEmpty()) m.put("failedRequests", failed);
			if (consoleDropped > 0) m.put("consoleLeftOut", consoleDropped);
			boolean scriptErrors = problems.stream().anyMatch(c -> Boolean.TRUE.equals(c.get("scriptError")));
			m.put("ok", problems.isEmpty() && exceptions.isEmpty() && failed.isEmpty() && m.get("firstFrameMs") != null);
			if (scriptErrors) m.put("scriptErrorNote", "The player wrote a script error: it shows it in a dialog as HyperZebra does (the picture). "
				+ "One that HyperZebra does not give (run_handler, play) is something the web player lacks (an XCMD, a classic program, a "
				+ "file of the disk, a host feature): the message names it.");
		}

		void close() {
			try { socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(2, TimeUnit.SECONDS); } catch (Exception ignored) { }
			socket.abort();
		}

		@Override public void onError(WebSocket ws, Throwable error) {
			for (CompletableFuture<Object> f : waiting.values()) f.completeExceptionally(error);
		}
	}

	/**
	 * check_web on a stack as saved (asSaved: its folder; original: where it is, for the stacks around it): exported into a
	 * folder of its own, checked, the folder gone afterwards
	 */
	static HzMcp.Reply run(HzMcp server, File asSaved, File original, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		File base = Files.createTempDirectory("hz-webcheck-").toFile();
		try {
			Map<String, Object> b = new LinkedHashMap<>();
			b.put("format", "web");
			b.put("to", new File(base, "site").getPath());
			b.put("pwa", false);
			b.put("menuBar", HzMcp.bool(a, "menuBar", true));
			b.put("compile", HzMcp.bool(a, "compile", false));
			Map<String, Object> exported = HzMcpExport.exportStack(server, asSaved, original, b);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("exportNotes", exported.get("notes") == null ? List.of() : exported.get("notes"));
			if (exported.get("compiled") != null) m.put("compiled", exported.get("compiled"));
			byte[] png = check(server, new File(base, "site"), a, m);
			if (!m.containsKey("ok")) m.put("ok", null);
			m.put("note", "The stack as save_stack would write it, exported as export_stack format web does into a folder that is gone now, "
				+ "served on this computer only and run in a headless browser with a profile of its own. export_stack format web writes "
				+ "one to keep.");
			HzMcp.Reply r = new HzMcp.Reply().json(m);
			if (png != null) r.image(png);
			return r;
		} finally {
			try { CliSession.deleteTree(base.toPath()); } catch (IOException ignored) { }
		}
	}
}
