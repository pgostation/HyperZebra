import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The user interface of the command line (hz run, hz test): no windows. What a script puts into the message box is a line of
 * output; answer and ask take the replies given beforehand (--answer/--ask, a test's respondWith), else their default
 * button, and every dialog is written down so that a test can look at it.
 */
class CliUiHost extends UiHost {
	/** Where the message box's lines go (hz run: standard output; hz test: the test's captured output) */
	interface Output { void line(String text); }
	volatile Output output = text -> {};

	/** The host of a session: with the desktop's services when HyperZebra has them (CliDesktopHost, the app layer: found by name,
	 *  as UiHost finds SwingUiHost), else this one */
	static CliUiHost make() {
		try { return (CliUiHost) Class.forName("CliDesktopHost").getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | LinkageError | ClassCastException e) { return new CliUiHost(); }
	}
	/** The platform of a run on the real clock (the desktop's JdkPlatform there) */
	Platform realTimePlatform() { return new PortablePlatform(); }
	/** What the desktop adds to the core before a session runs (WasmVm, the extensions' interpreter; the third-party extensions,
	 *  ExtensionStore); nothing here */
	void installDesktop() {}

	/** The user's stack a path of the session's copy of it stands for, else null (CliSession.originalOf) */
	volatile java.util.function.Function<java.io.File, java.io.File> originals = f -> null;
	/** a stack is the user's stack it is a copy of when stacks are compared (the current one, go back, the windows) */
	@Override java.io.File stackIdentity(java.io.File f) { java.io.File o = originals.apply(f); return o != null ? o : super.stackIdentity(f); }
	/** a copy is beside the user's stack it is of: go stack "Other" finds the stacks there, as HyperCard does */
	@Override java.io.File stackBundlePackedOf(java.io.File f) { java.io.File o = originals.apply(f); return o != null ? o : super.stackBundlePackedOf(f); }
	@Override java.io.File stackBundleFolderAround(java.io.File f) {
		java.io.File o = originals.apply(f);
		return o != null ? o.getAbsoluteFile().getParentFile() : super.stackBundleFolderAround(f);
	}
	/** A stack left for another: what it changed kept for the session (PlayerSaving.keptInSession), read when the scripts come
	 *  back to it; HyperCard writes it, the browser keeps it, the user's file stays as it is */
	@Override boolean savedBeforeLeave(OStack s) { PlayerSaving.keepInSession(s); return true; }

	/** The language the card is shown in for a while (hz mcp's screenshot with language: the stack's own translations,
	 *  StackLanguages); null: the session's own */
	volatile String shownLanguage;
	@Override String cardWindowLanguage() { String l = shownLanguage; return l != null ? l : super.cardWindowLanguage(); }


	/** The password of a stack with Private Access (hz mcp's open_stack password): the desktop's host unseals its _stack.xml
	 *  with it (CliDesktopHost.unsealStack); null: none given */
	volatile String stackPassword;

	/** The keys held down while hz mcp's play runs (their places in TUtil.KEYS_DOWN_QUERY: keyHeld, actionHeld, the keysDown
	 *  read them); null: the base host's answer (no keys) */
	volatile boolean[] heldKeys;
	/** hz mcp's touch: the fingers, the touch controls and the first finger's mouse while a gesture goes on (HeadlessTouch) */
	@Override int[] touchesNow() { return HeadlessTouch.active() ? HeadlessTouch.fingersNow() : super.touchesNow(); }
	@Override int[] touchControlsNow() { int[] c = HeadlessTouch.controlsNow(); return c != null ? c : super.touchControlsNow(); }
	@Override boolean mouseHeldNow() { return HeadlessTouch.mouseDown() || super.mouseHeldNow(); }
	@Override String heldKeys(String keys) {
		boolean[] held = heldKeys;
		if (held == null || !TUtil.KEYS_DOWN_QUERY.equals(keys)) return super.heldKeys(keys);
		StringBuilder b = new StringBuilder(held.length);
		for (boolean h : held) b.append(h ? '1' : '0');
		return b.toString();
	}

	/** The replies for the next dialogs, in order: {button, typed text or null} */
	final ArrayDeque<String[]> replies = new ArrayDeque<>();
	/** Each dialog shown: "answer: <prompt> [buttons] -> <button>" */
	final List<String> dialogs = new ArrayList<>();
	/** The message box's lines put so far */
	final List<String> lines = new ArrayList<>();

	void reset() { replies.clear(); dialogs.clear(); lines.clear(); heard.clear(); heardDropped = 0; heardFrom = Platform.get().nanoTime(); }

	// ---- what a run made heard (hz mcp lists it: an assistant cannot listen): play, beep, speak, stops; nothing is played

	/** The sounds of the run going on (since reset), in order: each a map for hz mcp's reply */
	final List<Map<String, Object>> heard = java.util.Collections.synchronizedList(new ArrayList<>());
	/** sounds left out of heard (more than HEARD_MAX) */
	volatile int heardDropped;
	private volatile long heardFrom = Platform.get().nanoTime();
	static final int HEARD_MAX = 200;

	private Map<String, Object> last() { synchronized (heard) { return heard.isEmpty() ? null : heard.get(heard.size() - 1); } }
	private long heardMs() {
		java.util.function.LongSupplier c = playClock;
		return c != null ? c.getAsLong() / 1_000_000L : Math.max(0, (Platform.get().nanoTime() - heardFrom) / 1_000_000L);
	}
	/** During a play: its clock (nanos played), so that the sounds' times are those of its inputs and frames (CliSession) */
	volatile java.util.function.LongSupplier playClock;

	/** Where TTalk's trace goes while hz mcp's make_recording keeps one (HzMcpRecorder: ReplayTrace), as the app's host sends it */
	interface Trace {
		void send(String message, String[] params, boolean isFunc, OObject object, OObject target);
		void sendEnd();
		void visit(OObject object, boolean handler);
		void handlerEnd(int ret);
		void error(String text, String statement, OObject object, int line);
	}
	volatile Trace trace;
	@Override void traceSend(String message, String[] params, boolean isFunc, OObject object, OObject target) { Trace t = trace; if (t != null) t.send(message, params, isFunc, object, target); }
	@Override void traceSendEnd() { Trace t = trace; if (t != null) t.sendEnd(); }
	@Override void traceVisit(OObject object, boolean handler) { Trace t = trace; if (t != null) t.visit(object, handler); }
	@Override void traceHandlerEnd(int ret) { Trace t = trace; if (t != null) t.handlerEnd(ret); }
	@Override void traceError(String text, String statement, OObject object, int line) { Trace t = trace; if (t != null) t.error(text, statement, object, line); }
	/** the entry of the last play command's notes, and that command (TTalk.playStatements) */
	private Map<String, Object> notesEntry;
	private int notesOf;
	private void hear(Map<String, Object> e) {
		synchronized (heard) {
			if (heard.size() >= HEARD_MAX) { heardDropped++; return; }
			heard.add(e);
		}
	}
	private static double rounded(double seconds) { return Math.round(seconds * 1000) / 1000.0; }
	private static Map<String, Object> obj(Object... kv) {
		Map<String, Object> m = new java.util.LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
		return m;
	}

	@Override boolean playNotes(OStack s, String sound, String[] notes, int tempo, int volume, int channel, double fade) throws xTalkException {
		long at = heardMs();
		boolean note = notes != null && notes.length > 5 && notes[1] != null && !notes[1].isEmpty();
		String shown = HzSound.isData(sound) ? "(sound data)" : sound;
		Map<String, Object> before = last();
		double[] length = {0};
		if (note) {
			String text = notes[1] + notes[2] + notes[3] + notes[4] + notes[5];
			double secs = PlayerSound.noteSeconds(notes, tempo);
			// the notes of one play command: one entry
			if (before != null && before == notesEntry && notesOf == TTalk.playStatements) {
				before.put("notes", before.get("notes") + " " + text);
				before.put("seconds", rounded(((Number) before.get("seconds")).doubleValue() + secs));
				return super.playNotes(s, sound, notes, tempo, volume, channel, fade);
			}
			Map<String, Object> e = obj("atMs", at, "play", shown, "notes", text, "seconds", rounded(secs));
			if (tempo != 120) e.put("tempo", tempo);
			where(e, s, sound, null);
			hear(on(e, channel, fade));
			notesEntry = e;
			notesOf = TTalk.playStatements;
		} else {
			Map<String, Object> e = obj("atMs", at, "play", shown);
			where(e, s, sound, length);
			if (length[0] > 0) e.put("seconds", rounded(length[0]));
			hear(on(e, channel, fade));
		}
		return super.playNotes(s, sound, notes, tempo, volume, channel, fade);
	}
	/** the sound channel (its name or number; the first one is not said) and the fade of the line */
	private static Map<String, Object> on(Map<String, Object> e, Object channel, double fade) {
		if (!Integer.valueOf(1).equals(channel)) e.put("channel", channel);
		if (fade > 0) e.put("fade", rounded(fade));
		return e;
	}
	private static Object channel(OSoundChannel c) { return c.named() ? c.name : (Object) c.number; }
	/** where the sound is found (from), or that the stack has none of that name (notFound: in HyperZebra the result is
	 *  "Couldn't load sound") */
	private static void where(Map<String, Object> e, OStack s, String sound, double[] length) {
		OStack st = s != null ? s : HZ.stack();
		String from = PlayerSound.whereIs(st, sound, length);
		if (from == null) e.put("notFound", true);
		else if (!from.equals("stack")) e.put("from", from);
	}
	@Override boolean playLooping(OStack s, String sound, int channel, double fade) {
		Map<String, Object> e = obj("atMs", heardMs(), "play", HzSound.isData(sound) ? "(sound data)" : sound, "looping", true);
		where(e, s, sound, null);
		hear(on(e, channel, fade));
		return super.playLooping(s, sound, channel, fade);
	}
	@Override void playStop(int channel, double fade) { hear(on(obj("atMs", heardMs(), "stop", "play stop"), channel, fade)); super.playStop(channel, fade); }
	@Override void playStopLooping(int channel, double fade) { hear(on(obj("atMs", heardMs(), "stop", "play stop looping"), channel, fade)); super.playStopLooping(channel, fade); }
	/** the sound channels with a name and the sounds from 3D nodes: how long each would last is kept, nothing is played */
	private final SoundChannels.Output heardOutput = new SoundChannels.Silent() {
		@Override public void started(SoundChannels.Cue q) {
			boolean data = q.name().equals(HzSound.DATA_NAME) && q.sound() != null;
			Map<String, Object> e = obj("atMs", heardMs(), "play", data ? "(sound data)" : q.name());
			if (q.in3D()) e.put("from3D", true);
			if (!q.text().isEmpty()) e.put("notes", q.text());
			if (q.looping()) e.put("looping", true);
			else if (!q.in3D() && q.seconds() > 0) e.put("seconds", rounded(q.seconds()));
			if (data) e.put("from", "data");
			else where(e, q.stack(), q.name(), null);
			hear(on(e, channel(q.channel()), q.fade()));
		}
		@Override public void stopped(OSoundChannel c, boolean loopingOnly, double fade) {
			hear(on(obj("atMs", heardMs(), "stop", loopingOnly ? "play stop looping" : "play stop"), channel(c), fade));
		}
	};
	@Override SoundChannels.Output soundOutput() { return heardOutput; }
	@Override void beep() { beeped(); }
	@Override void beepOnce(TTalk self, ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) {
		beeped();
	}
	/** beeps close together (beep 3) are one entry with their count */
	private long lastBeepAt;
	private void beeped() {
		long at = heardMs();
		Map<String, Object> before = last();
		if (before != null && before.get("beep") instanceof Number n && at - lastBeepAt <= 400) {
			before.put("beep", n.intValue() + 1);
			lastBeepAt = at;
			return;
		}
		lastBeepAt = at;
		hear(obj("atMs", at, "beep", 1));
	}
	/** speak says the text (there is a speech program here, so that it is not left out) */
	@Override String speechProgramName() { return "hz"; }
	@Override void speechSpeak(String text, String voice) {
		Map<String, Object> e = obj("atMs", heardMs(), "speak", text);
		if (voice != null && !voice.isBlank()) e.put("voice", voice);
		hear(e);
	}
	@Override void speechStop() { hear(obj("atMs", heardMs(), "stop", "speech")); }

	/** type: into the unlocked field with the insertion point, as the player does (the base host lost the letters: hz run, hz mcp) */
	@Override boolean typeIntoViews(String text, int[] modKeys, OField f) throws xTalkException {
		if (f == null || f.locked()) return false;
		boolean shift = false;
		for (int k : modKeys) if (k == 11) shift = true;
		String typed = shift ? text.toUpperCase() : text;
		int from = 0;
		for (int i = 0; i <= typed.length(); i++) {
			if (i < typed.length() && typed.charAt(i) != '\b') continue;
			if (i > from) TTalk.insertAtCaret(f, typed.substring(from, i));
			if (i < typed.length()) TTalk.deleteBeforeCaret(f);
			from = i + 1;
		}
		return true;
	}

	@Override void setMsgText(String text) {
		super.setMsgText(text);
		String t = text == null ? "" : text;
		lines.add(t);
		output.line(t);
	}

	@Override String answer(OStack stack, String text, String b1, String b2, String b3) { return answer(replies, dialogs, text, b1, b2, b3); }

	@Override String[] ask(OStack stack, String text, String input, String cancel, String ok, boolean hidden) { return ask(replies, dialogs, text, input, cancel, ok, hidden); }

	/** answer with the next reply, else the default button, written down in dialogs (also the live link's runs: LiveRun) */
	static String answer(ArrayDeque<String[]> replies, List<String> dialogs, String text, String b1, String b2, String b3) {
		List<String> buttons = new ArrayList<>();
		for (String b : new String[] {b1, b2, b3}) if (b != null && !b.isEmpty()) buttons.add(b);
		if (buttons.isEmpty()) buttons.add("OK");
		String chosen = buttons.get(buttons.size() - 1); // the default: the last button, as HyperCard draws it
		String[] reply = replies.poll();
		if (reply != null && reply[0] != null && !reply[0].isEmpty()) chosen = reply[0];
		dialogs.add("answer: " + oneLine(text) + " " + buttons + " -> " + chosen);
		return chosen;
	}

	/** ask [password] with the next reply, else OK and the default text, written down in dialogs */
	static String[] ask(ArrayDeque<String[]> replies, List<String> dialogs, String text, String input, String cancel, String ok, boolean hidden) {
		String button = ok == null || ok.isEmpty() ? "OK" : ok;
		String typed = input == null ? "" : input;
		String[] reply = replies.poll();
		if (reply != null) {
			if (reply[0] != null && !reply[0].isEmpty()) button = reply[0];
			if (reply[1] != null) typed = reply[1];
		}
		boolean cancelled = cancel != null && button.equalsIgnoreCase(cancel) || button.equalsIgnoreCase("Cancel");
		dialogs.add((hidden ? "ask password: " : "ask: ") + oneLine(text) + " -> " + (cancelled ? button : button + " \"" + (hidden ? "***" : typed) + "\""));
		return new String[] {button, cancelled ? "" : typed};
	}

	@Override void readOnlyNotice(OStack stack, String message) {}

	static String oneLine(String s) { return s == null ? "" : s.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' '); }
}
