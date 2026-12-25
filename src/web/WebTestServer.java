import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * A throw-away web server for trying a folder made by "Export for Web…": it serves one folder on this computer only
 * (127.0.0.1, a free port), read-only, until stop() or the end of the application. http://localhost:<port>/ is a secure
 * context, and the server sends the cross-origin isolation headers the players need (COOP, COEP), so no service worker is needed.
 * <p>
 * startOnNetwork serves it to the other computers and headsets on this computer's networks too, over https with a certificate
 * made for this computer (SelfSignedCertificate): a VR headset's browser runs WebXR only on an https page (VR-SPEC-ja.md §3).
 * <p>
 * An export's sw.js is never given out as it is (SERVICE_WORKER): the files just exported, always.
 */
final class WebTestServer {
	private static final Map<String, String> TYPES = Map.ofEntries(
		Map.entry("html", "text/html; charset=utf-8"), Map.entry("js", "text/javascript; charset=utf-8"),
		Map.entry("mjs", "text/javascript; charset=utf-8"), Map.entry("wasm", "application/wasm"),
		Map.entry("json", "application/json"), Map.entry("css", "text/css; charset=utf-8"),
		Map.entry("txt", "text/plain; charset=utf-8"), Map.entry("xml", "application/xml"),
		Map.entry("po", "text/plain; charset=utf-8"), Map.entry("png", "image/png"), Map.entry("svg", "image/svg+xml"),
		Map.entry("mp3", "audio/mpeg"), Map.entry("wav", "audio/wav"), Map.entry("mid", "audio/midi"));

	private final File root;
	private final HttpServer server;
	/** the network addresses it is reached at (startOnNetwork), empty for this computer only */
	private final java.util.List<InetAddress> addresses;

	private WebTestServer(File root, HttpServer server) { this(root, server, java.util.List.of()); }
	private WebTestServer(File root, HttpServer server, java.util.List<InetAddress> addresses) { this.root = root; this.server = server; this.addresses = addresses; }

	/**
	 * What the server gives for an export's sw.js: a worker that keeps nothing and takes itself away. The headset server is
	 * one address whatever folder it serves (https://<address>:8443/): the sw.js of an export made an app kept that export's
	 * files and answered the page from them, so an export tried later showed the stack tried before - even with the server
	 * stopped, and the browser could not fetch a new sw.js over the next run's new certificate (2026-12-14). This one deletes
	 * what such a worker kept, unregisters, and opens the pages it answered again from the server; the server's own isolation
	 * headers are all the players need of a worker here. A page opened fresh is not controlled by it: nothing is reloaded then.
	 */
	static final String SERVICE_WORKER = String.join("\n",
		"// HyperZebra's test server: nothing is kept offline here (WebTestServer.SERVICE_WORKER, in place of the export's sw.js)",
		"self.addEventListener(\"install\", () => self.skipWaiting());",
		"self.addEventListener(\"activate\", (e) => e.waitUntil((async () => {",
		"  for (const k of await caches.keys()) if (k.startsWith(\"hz-\")) await caches.delete(k);",
		"  await self.registration.unregister();",
		"  const pages = await self.clients.matchAll({ type: \"window\" });",
		"  await Promise.all(pages.map((c) => c.navigate(c.url).catch(() => {})));",
		"})()));",
		"");

	/** The port asked for first on the network (easy to type in a headset), else any free one */
	static final int NETWORK_PORT = 8443;

	/**
	 * Starts serving {@code folder} on every address of this computer over https (the port NETWORK_PORT when free), for a
	 * headset or another computer on the same network. IOException when this computer is on no network.
	 */
	static WebTestServer startOnNetwork(File folder) throws IOException { return startOnNetwork(folder, null, networkAddresses()); }
	/** startOnNetwork listening at bind (null: every address) and naming addresses in its certificate and urls (tests: loopback) */
	static WebTestServer startOnNetwork(File folder, InetAddress bind, java.util.List<InetAddress> addresses) throws IOException {
		File root = folder.getCanonicalFile();
		if (addresses.isEmpty()) throw new IOException("This computer is not on a network.");
		java.util.List<InetAddress> named = new java.util.ArrayList<>(addresses);
		named.add(InetAddress.getLoopbackAddress());
		javax.net.ssl.SSLContext tls;
		try { tls = SelfSignedCertificate.context("HyperZebra test server", java.util.List.of("localhost"), named); }
		catch (java.security.GeneralSecurityException e) { throw new IOException("Could not make the server's certificate: " + e.getMessage(), e); }
		HttpsServer s;
		try { s = HttpsServer.create(new InetSocketAddress(bind, NETWORK_PORT), 0); }
		catch (java.net.BindException e) { s = HttpsServer.create(new InetSocketAddress(bind, 0), 0); }
		s.setHttpsConfigurator(new HttpsConfigurator(tls));
		WebTestServer w = new WebTestServer(root, s, addresses);
		s.createContext("/", w::handle);
		s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "WebTestServer-network"); t.setDaemon(true); return t; }));
		s.start();
		return w;
	}

	/** This computer's IPv4 addresses on its networks (Wi-Fi, Ethernet), the private ones first; none on loopback or link-local */
	static java.util.List<InetAddress> networkAddresses() {
		java.util.List<InetAddress> out = new java.util.ArrayList<>();
		try {
			for (java.net.NetworkInterface n : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
				if (!n.isUp() || n.isLoopback() || n.isVirtual() || n.isPointToPoint()) continue;
				for (InetAddress a : java.util.Collections.list(n.getInetAddresses()))
					if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress() && !a.isLinkLocalAddress()) out.add(a);
			}
		} catch (java.net.SocketException ignored) {}
		out.sort(java.util.Comparator.comparing(a -> a.isSiteLocalAddress() ? 0 : 1));
		return out;
	}

	/** The page's addresses on the network (startOnNetwork): https://<address>:<port>/ for each */
	java.util.List<String> networkUrls() {
		java.util.List<String> out = new java.util.ArrayList<>();
		for (InetAddress a : addresses) out.add("https://" + a.getHostAddress() + ":" + server.getAddress().getPort() + "/");
		return out;
	}

	/** Starts serving {@code folder} on a free port of the loopback address. */
	static WebTestServer start(File folder) throws IOException {
		File root = folder.getCanonicalFile();
		HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		WebTestServer w = new WebTestServer(root, s);
		s.createContext("/", w::handle);
		s.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "WebTestServer"); t.setDaemon(true); return t; }));
		s.start();
		return w;
	}

	String url() { return "http://localhost:" + server.getAddress().getPort() + "/"; }

	void stop() { server.stop(0); }

	private void handle(HttpExchange ex) throws IOException {
		try {
			String m = ex.getRequestMethod();
			if (!m.equals("GET") && !m.equals("HEAD")) { send(ex, 405, "text/plain", "Method Not Allowed".getBytes(StandardCharsets.UTF_8), true); return; }
			String path = URLDecoder.decode(ex.getRequestURI().getRawPath(), StandardCharsets.UTF_8);
			File f = new File(root, path).getCanonicalFile();
			if (f.isDirectory()) f = new File(f, "index.html");
			// nothing outside the folder (../ and symbolic links)
			if (!f.getPath().startsWith(root.getPath() + File.separator) || !f.isFile()) { send(ex, 404, "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8), m.equals("HEAD")); return; }
			String name = f.getName();
			String type = TYPES.getOrDefault(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT), "application/octet-stream");
			ex.getResponseHeaders().set("Cache-Control", "no-store"); // always the files just exported
			// cross-origin isolation (SharedArrayBuffer) from the server itself: the page need not wait for sw.js and reload
			// (a browser that runs no service worker for this address runs it too)
			ex.getResponseHeaders().set("Cross-Origin-Opener-Policy", "same-origin");
			ex.getResponseHeaders().set("Cross-Origin-Embedder-Policy", "require-corp");
			byte[] body = name.equals("sw.js") ? SERVICE_WORKER.getBytes(StandardCharsets.UTF_8) : Files.readAllBytes(f.toPath());
			send(ex, 200, type, body, m.equals("HEAD"));
		} catch (RuntimeException e) {
			send(ex, 500, "text/plain", "Error".getBytes(StandardCharsets.UTF_8), true);
		}
	}

	private static void send(HttpExchange ex, int code, String type, byte[] body, boolean headOnly) throws IOException {
		ex.getResponseHeaders().set("Content-Type", type);
		if (headOnly) { ex.sendResponseHeaders(code, -1); ex.close(); return; }
		ex.sendResponseHeaders(code, body.length);
		try (OutputStream o = ex.getResponseBody()) { o.write(body); }
	}
}
