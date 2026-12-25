import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * The export's test server for VR headsets (WebTestServer.startOnNetwork, SelfSignedCertificate; VR-SPEC-ja.md §3): a
 * certificate this computer makes names its addresses and localhost, is for a server, lasts under Apple's 398 days and is
 * signed by its own key; the server speaks https with it and sends the page with the isolation headers the player needs,
 * nothing outside the folder, and never an export's sw.js (its own worker that keeps nothing). (Bound to loopback here: no firewall question on the test machine.)
 */
public class HeadsetServerTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
		g.initialize(new ECGenParameterSpec("secp256r1"));
		KeyPair pair = g.generateKeyPair();
		InetAddress lan = InetAddress.getByAddress(new byte[]{(byte) 192, (byte) 168, 1, 23});
		X509Certificate c = SelfSignedCertificate.certificate(pair, "HyperZebra test server", List.of("localhost"), List.of(lan, InetAddress.getLoopbackAddress()));
		c.checkValidity();
		c.verify(pair.getPublic());
		check(c.getSubjectX500Principal().getName().equals("CN=HyperZebra test server"), "its name: " + c.getSubjectX500Principal());
		check(c.getVersion() == 3, "an X.509 v3 certificate");
		check(c.getSigAlgName().equals("SHA256withECDSA"), "signed with ECDSA: " + c.getSigAlgName());
		String alt = String.valueOf(c.getSubjectAlternativeNames());
		check(alt.contains("[2, localhost]") && alt.contains("[7, 192.168.1.23]") && alt.contains("[7, 127.0.0.1]"), "the names it is used at: " + alt);
		check(c.getExtendedKeyUsage().contains("1.3.6.1.5.5.7.3.1"), "for a server: " + c.getExtendedKeyUsage());
		check(c.getKeyUsage() != null && c.getKeyUsage()[0], "digitalSignature");
		check(c.getBasicConstraints() == -1, "not an authority");
		long days = (c.getNotAfter().getTime() - c.getNotBefore().getTime()) / 86_400_000L;
		check(days < 398, "under Apple's 398 days: " + days);

		// the server on loopback, over https
		Path folder = Files.createTempDirectory("hz-headset-server");
		Files.writeString(folder.resolve("index.html"), "<!doctype html><title>VR</title>");
		Files.writeString(folder.resolve("sw.js"), "const VERSION = \"1\";\nconst FILES = [\"index.html\"];\nself.addEventListener(\"fetch\", () => {});\n");
		Files.writeString(folder.getParent().resolve("outside-" + folder.getFileName() + ".txt"), "secret");
		InetAddress loop = InetAddress.getLoopbackAddress();
		WebTestServer server = WebTestServer.startOnNetwork(folder.toFile(), loop, List.of(loop));
		try {
			List<String> urls = server.networkUrls();
			check(urls.size() == 1 && urls.get(0).matches("https://127\\.0\\.0\\.1:\\d+/"), "its address: " + urls);
			X509Certificate[] seen = new X509Certificate[1];
			TrustManager trust = new X509TrustManager() { // (the browser's "go on to the page": the certificate looked at, not refused)
				public void checkClientTrusted(X509Certificate[] chain, String auth) {}
				public void checkServerTrusted(X509Certificate[] chain, String auth) { seen[0] = chain[0]; }
				public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
			};
			SSLContext ctx = SSLContext.getInstance("TLS");
			ctx.init(null, new TrustManager[]{trust}, null);
			HttpClient client = HttpClient.newBuilder().sslContext(ctx).build();
			HttpResponse<String> r = client.send(HttpRequest.newBuilder(URI.create(urls.get(0))).build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			check(r.statusCode() == 200 && r.body().contains("<title>VR</title>"), "the page: " + r.statusCode() + " " + r.body());
			check(r.headers().firstValue("Cross-Origin-Opener-Policy").orElse("").equals("same-origin")
				&& r.headers().firstValue("Cross-Origin-Embedder-Policy").orElse("").equals("require-corp"), "the isolation headers: " + r.headers().map());
			check(seen[0] != null && String.valueOf(seen[0].getSubjectAlternativeNames()).contains("[7, 127.0.0.1]"), "the certificate names the address");
			HttpResponse<String> out = client.send(HttpRequest.newBuilder(URI.create(urls.get(0) + "../outside-" + folder.getFileName() + ".txt")).build(),
				HttpResponse.BodyHandlers.ofString());
			check(out.statusCode() == 404, "nothing outside the folder: " + out.statusCode());
			// an export's sw.js (one made an app keeps its files offline) is never given out: the headset's address stays the same
			// for every export tried, and a worker keeping one export's files showed it in place of the next (2026-12-14)
			HttpResponse<String> sw = client.send(HttpRequest.newBuilder(URI.create(urls.get(0) + "sw.js")).header("Service-Worker", "script").build(),
				HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			check(sw.statusCode() == 200 && sw.body().equals(WebTestServer.SERVICE_WORKER), "the test server's own worker: " + sw.body());
			check(sw.headers().firstValue("Content-Type").orElse("").startsWith("text/javascript"), "a script: " + sw.headers().map());
			check(sw.body().contains("unregister()") && sw.body().contains("caches.delete") && !sw.body().contains("\"fetch\""),
				"keeps nothing, answers nothing, takes itself away");
		} finally {
			server.stop();
		}
		System.out.println("HeadsetServerTest: OK");
	}
}
