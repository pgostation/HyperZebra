import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Calls and network games (the WebRTC extension, RTC-ja.md): its words, and the hook by which the rest of HyperZebra reaches
 * it. The extension's code (RtcWords, RtcRoom…) is named only by its installer (RtcExtension), so that a web player built
 * for a stack that does not declare it leaves it out.
 */
final class Rtc {
	private Rtc() {}

	/** What the extension does, set by RtcExtension.install */
	interface Runtime {
		/** A command (the answer is the result: empty, or why not) or a function; word in lower case */
		String run(String word, String[] params) throws xTalkException;
		void stackClosed(OStack stack);
		void stackSuspended(OStack stack, String key);
		void stackResumed(OStack stack, String key);
		void windowStackClosed(String key);
		/** The browser's connections (RtcPage), null when the page has none; and something happened in them */
		RtcBackend page(PlayerHost host);
		void pageEvent();
	}
	static volatile Runtime runtime;
	/** An rtcMessage or rtcChanged is running: they come many times a second in a game and the user waits on none of them, so a
	 *  click meanwhile is a click, sent when it has ended (TTalk.idleForClicks, PlayerLoop.pressWaits), as during a game tick */
	static volatile boolean telling;

	static final List<String> COMMANDS = List.of("rtcJoin", "rtcHost", "rtcInvite", "rtcAccept", "rtcLeave", "rtcSend", "rtcSendFast", "rtcSet", "rtcMicrophone", "rtcVolume");
	static final List<String> FUNCTIONS = List.of("rtcPeers", "rtcMe", "rtcHostID", "rtcName", "rtcGet", "rtcState", "rtcAddress", "rtcPing", "rtcLevel", "rtcWaiting");
	static final List<String> MESSAGES = List.of("rtcJoined", "rtcLeft", "rtcFailed", "rtcPeerJoined", "rtcPeerLeft", "rtcMessage", "rtcChanged", "rtcInvitation", "rtcReply");
	private static final Set<String> commands = lower(COMMANDS), functions = lower(FUNCTIONS), messages = lower(MESSAGES);
	/** All of them in lower case (Extensions.RTC) */
	static final Set<String> WORDS = all();

	private static Set<String> lower(List<String> words) {
		Set<String> out = new java.util.HashSet<>();
		for (String w : words) out.add(w.toLowerCase(Locale.ROOT));
		return Set.copyOf(out);
	}
	private static Set<String> all() { Set<String> out = new java.util.HashSet<>(commands); out.addAll(functions); out.addAll(messages); return Set.copyOf(out); }

	private static boolean mayBe(String word) { return word.length() >= 5 && word.regionMatches(true, 0, "rtc", 0, 3); }
	static boolean handles(String word, boolean isFunction) { return mayBe(word) && (isFunction ? functions : commands).contains(word.toLowerCase(Locale.ROOT)); }
	/** One of the messages the extension sends: no handler for it is no error */
	static boolean isNotification(String word) { return mayBe(word) && messages.contains(word.toLowerCase(Locale.ROOT)); }

	static String run(String word, String[] params) throws xTalkException {
		Extensions.check(HZ.stack(), Extensions.RTC);
		Runtime r = runtime;
		if (r == null) throw new xTalkException("The {0} extension is missing from this copy of HyperZebra.", Extensions.RTC.shownName());
		return r.run(word.toLowerCase(Locale.ROOT), params);
	}

	static RtcBackend page(PlayerHost host) { Runtime r = runtime; return r == null ? null : r.page(host); }
	static void pageEvent() { Runtime r = runtime; if (r != null) r.pageEvent(); }

	// the stack of the room left, closed, or put in a window of its own (with ScriptTasks')
	static void stackClosed(OStack stack) { Runtime r = runtime; if (r != null) r.stackClosed(stack); }
	static void stackSuspended(OStack stack, String key) { Runtime r = runtime; if (r != null) r.stackSuspended(stack, key); }
	static void stackResumed(OStack stack, String key) { Runtime r = runtime; if (r != null) r.stackResumed(stack, key); }
	static void windowStackClosed(String key) { Runtime r = runtime; if (r != null) r.windowStackClosed(key); }
}
