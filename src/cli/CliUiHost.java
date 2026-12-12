import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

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





	/** The password of a stack with Private Access (hz mcp's open_stack password): the desktop's host unseals its _stack.xml
	 *  with it (CliDesktopHost.unsealStack); null: none given */
	volatile String stackPassword;

	/** The keys held down while hz mcp's play runs (their places in TUtil.KEYS_DOWN_QUERY: keyHeld, actionHeld, the keysDown
	 *  read them); null: the base host's answer (no keys) */
	volatile boolean[] heldKeys;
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

	void reset() { replies.clear(); dialogs.clear(); lines.clear(); }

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

	@Override String answer(OStack stack, String text, String b1, String b2, String b3) {
		List<String> buttons = new ArrayList<>();
		for (String b : new String[] {b1, b2, b3}) if (b != null && !b.isEmpty()) buttons.add(b);
		if (buttons.isEmpty()) buttons.add("OK");
		String chosen = buttons.get(buttons.size() - 1); // the default: the last button, as HyperCard draws it
		String[] reply = replies.poll();
		if (reply != null && reply[0] != null && !reply[0].isEmpty()) chosen = reply[0];
		dialogs.add("answer: " + oneLine(text) + " " + buttons + " -> " + chosen);
		return chosen;
	}

	@Override String[] ask(OStack stack, String text, String input, String cancel, String ok, boolean hidden) {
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
