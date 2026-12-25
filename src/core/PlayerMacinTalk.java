import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The speaking externals of the MacinTalk days in the web player: Speak, Talk, MacinTalkSay, Say (some hundred stacks of the
 * Info-Mac, AOL and user group collections carry one). Their code opens MacinTalk's driver (".SPEECH", in the file "MacinTalk" of
 * the System Folder), which a page does not have, so they answered "Cannot find MacinTalk speech driver" and stayed silent.
 * The browser's speech engine (PlayerSpeech) says their text instead, and the handler waits for its end, as the driver did. Where
 * the work brings the file along, its own code runs. All take the text first, then the rate (words a minute) and the pitch (Hz):
 * "Speak <string>, <Rate>, <Pitch>". MacinTalk Stack's Speak has other forms too: Speak rate,125 / Speak pitch,150 /
 * Speak voice,natural / Speak words,text / Speak convert,text / Speak phonemes,"MIY4…" (phonemes: nothing to say them with).
 */
final class PlayerMacinTalk {
	private PlayerMacinTalk() {}
	/** MacinTalk's own start values */
	private static final double RATE = 150, PITCH = 110;

	/** Whether each stack's externals of that name speak through the driver (its code is looked at once) */
	private static final Map<OStack, Map<String, Boolean>> driven = new WeakHashMap<>();
	private static double rate = RATE, pitch = PITCH;

	/** Says what the external would have, when it is one of these and MacinTalk is not there; false: its code is to run */
	static boolean call(PlayerHost host, OStack owner, String name, String[] params, boolean isFunc, Result result) {
		String n = name.toLowerCase(Locale.ROOT);
		switch (n) {
			case "speak": case "talk": case "say": case "macintalksay": case "talkstring": case "talkphonetic": case "turnspeechon": case "turnspeechoff": break;
			default: return false;
		}
		if (!usesDriver(owner, n, isFunc ? "function" : "command") || installed(owner)) return false;
		result.theResult = ""; result.ret = 0;
		if (n.equals("talkphonetic") || n.startsWith("turnspeech") || params.length == 0) return true;
		String first = params[0] == null ? "" : params[0].trim();
		double r = number(params, 1, rate), p = number(params, 2, pitch);
		if (n.equals("speak") && params.length == 2) { // MacinTalk Stack's forms, as its card "Speak" tells them
			String second = params[1] == null ? "" : params[1].trim();
			switch (first.toLowerCase(Locale.ROOT)) {
				case "rate": rate = r; result.theResult = Integer.toString((int) r); return true;
				case "pitch": pitch = number(params, 1, pitch); result.theResult = Integer.toString((int) pitch); return true;
				case "voice": return true;
				case "convert": result.theResult = second; return true; // (the text stays as it is, and phonemes says it)
				case "phonemes": result.theResult = "Ok"; if (second.equals(second.toUpperCase(Locale.ROOT))) return true; // fall through
				case "words": first = second; r = rate; break;
				default:
			}
		}
		PlayerSpeech.speak(host, first, "", Math.max(0.5, Math.min(2.5, r / RATE)), Math.max(0.3, Math.min(2, p / PITCH)));
		// (the driver came back when all was said; a page that is not allowed to speak yet, or an engine that never tells of
		// the end, does not hold the stack: a slow reader's time for the text at most)
		long until = host.nanoTime() + (long) ((3 + first.length() * 0.12 * Math.max(1, RATE / r)) * 1e9);
		while (host.speaking() && host.nanoTime() < until) {
			try { Platform.get().sleep(30); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
		}
		return true;
	}

	private static double number(String[] params, int i, double other) {
		if (i >= params.length || params[i] == null) return other;
		try { double v = Double.parseDouble(params[i].trim()); return v >= 10 && v <= 1000 ? v : other; } catch (NumberFormatException e) { return other; }
	}
	/** Whether the stack's external of that name opens the driver itself, or speaks through the one TurnSpeechOn opened */
	private static boolean usesDriver(OStack owner, String name, String kind) {
		synchronized (driven) {
			Map<String, Boolean> of = driven.computeIfAbsent(owner, k -> new java.util.HashMap<>());
			Boolean known = of.get(name);
			if (known == null) {
				String code = code(owner, name, kind);
				known = code.contains(".speech") || code.contains("macintalk") || code.contains("thespeech") && code(owner, "turnspeechon", "command").contains(".speech");
				of.put(name, known);
			}
			return known;
		}
	}
	private static String code(OStack owner, String name, String kind) {
		Rsrc r = owner.rsrc != null ? owner.rsrc : owner.closedResources;
		Rsrc.xcmdClass x = r == null ? null : r.getXcmd(name, kind);
		byte[] b = x == null || x.filename == null ? null : HzImages.bytes(owner, x.filename);
		return b == null ? "" : new String(b, StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
	}
	/** The file "MacinTalk" beside the stack or in the page's System Folder */
	private static boolean installed(OStack owner) {
		File stack = owner.file != null ? owner.file : owner.path == null ? null : new File(owner.path);
		File folder = stack == null ? null : stack.getAbsoluteFile().getParentFile();
		return folder != null && new File(folder, "MacinTalk").isFile()
			|| new File(UiHost.get().appPathsBootVolumeDirectory(), "System Folder/MacinTalk").isFile();
	}
}
