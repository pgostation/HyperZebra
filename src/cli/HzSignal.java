import java.io.File;
import java.net.InetAddress;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * hz signal: the signaling server of the Calls &amp; Network Play extension (RTC-ja.md) by itself, for a computer others reach: it
 * lets those of a room find each other (RtcSignalServer); their voices and messages then go directly between them, not
 * through it. With --web it also serves a stack exported for the web, so that one address gives the page and its room.
 */
final class HzSignal {
	private HzSignal() {}

	private static int usage(String why) {
		if (why != null) System.err.println("hz signal: " + why);
		System.err.println("hz signal [--port <n>] [--bind <address>] [--web <folder>] [--tls | --keystore <file.p12>] [--room <name>] [--max <n>]");
		System.err.println("          [--turn <turn:host:port> --turn-user <name>] [--stun <stun:host:port>]");
		return HzCli.USAGE;
	}

	static int main(String[] args) throws Exception {
		int port = RtcWords.DEFAULT_PORT, most = 16;
		InetAddress bind = null;
		File web = null, keystore = null;
		boolean tls = false;
		String only = null, turn = null, user = null;
		List<Map<String, Object>> ice = new ArrayList<>();
		for (int i = 0; i < args.length; i++) {
			String a = args[i];
			if (a.equals("--tls")) { tls = true; continue; }
			if (!List.of("--port", "--bind", "--web", "--keystore", "--room", "--max", "--turn", "--turn-user", "--stun").contains(a)) return usage("unknown option " + a);
			if (++i >= args.length) return usage(a + " needs a value");
			String v = args[i];
			switch (a) {
				case "--port": case "--max": {
					int n;
					try { n = Integer.parseInt(v); } catch (NumberFormatException e) { return usage(a + " needs a number, not " + v); }
					if (a.equals("--port")) { if (n < 0 || n > 65535) return usage("no such port: " + v); port = n; }
					else { if (n < 2 || n > 64) return usage("--max is 2 to 64"); most = n; }
					break;
				}
				case "--bind": bind = InetAddress.getByName(v); break;
				case "--web": web = new File(v); if (!web.isDirectory()) return usage("no such folder: " + v); break;
				case "--keystore": keystore = new File(v); if (!keystore.isFile()) return usage("no such file: " + v); break;
				case "--room": only = v; break;
				case "--turn": if (!v.matches("turns?:[^\\s@]+")) return usage("--turn needs turn:host:port, not " + v); turn = v; break;
				case "--turn-user": user = v; break;
				default: if (!v.matches("stun:[^\\s@]+")) return usage("--stun needs stun:host:port, not " + v); ice.add(new LinkedHashMap<>(Map.of("urls", v)));
			}
		}
		if (turn != null) {
			if (user == null) return usage("--turn needs --turn-user (and its password in the environment variable HZ_TURN_PASSWORD)"); // (browsers refuse a TURN server without them)
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("urls", turn);
			// (a password on the command line is shown by ps: it comes from the environment)
			String password = System.getenv("HZ_TURN_PASSWORD");
			if (password == null) return usage("--turn-user needs its password in the environment variable HZ_TURN_PASSWORD");
			m.put("username", user); m.put("credential", password);
			ice.add(m);
		}
		javax.net.ssl.SSLContext context = null;
		if (keystore != null) {
			String password = System.getenv("HZ_KEYSTORE_PASSWORD");
			if (password == null) return usage("--keystore needs its password in the environment variable HZ_KEYSTORE_PASSWORD");
			KeyStore ks = KeyStore.getInstance(keystore, password.toCharArray());
			javax.net.ssl.KeyManagerFactory k = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
			k.init(ks, password.toCharArray());
			context = javax.net.ssl.SSLContext.getInstance("TLS");
			context.init(k.getKeyManagers(), null, null);
		}
		else if (tls) context = SelfSignedCertificate.context("HyperZebra signaling server", List.of("localhost"), RtcIce.ownAddresses());
		RtcSignalServer server;
		try { server = new RtcSignalServer(new RtcSignalServer.Options(bind, port, context, web, most, ice, only)); }
		catch (java.net.BindException e) { System.err.println("hz signal: port " + port + " cannot be used: " + e.getMessage()); return HzCli.FAILED; }
		System.out.println("signaling server on port " + server.port() + (only == null ? "" : ", room " + only) + ", up to " + most + " in a room (Ctrl-C stops it)");
		for (String a : (bind == null ? RtcSignalServer.addresses(server.port()) : bind.getHostAddress() + ":" + server.port()).split("\n")) {
			System.out.println("  " + (context == null ? "ws" : "wss") + "://" + a + "/rtc");
			if (web != null) System.out.println("  " + (context == null ? "http" : "https") + "://" + a + "/");
		}
		if (tls && keystore == null) System.out.println("  (the certificate is made here: a browser asks once whether to trust it, HyperZebra's own rtcJoin refuses it)");
		System.out.flush();
		Runtime.getRuntime().addShutdownHook(new Thread(server::close));
		new CountDownLatch(1).await();
		return HzCli.OK;
	}
}
