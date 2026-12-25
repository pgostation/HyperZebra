import java.util.ArrayList;
import java.util.List;

/**
 * The typewriter (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4): {@code reveal field … at n chars per second [from k]} shows a
 * field's characters one after another; {@code the shownChars} is how many show (-1: all), {@code the revealing} whether it
 * is still going, {@code revealDone} goes to the field once it has shown them all.
 * <p>
 * The time each character comes out is worked out when the reveal starts (the speed, and the waits after punctuation and
 * line breaks: revealPause), and how many show is read from the game clock ({@link GameClock}: still while the game is
 * paused or the card edited). So the count is right at any moment, also while a handler waits ({@code wait until not the
 * revealing of field "Message"}): nothing has to step it. {@link #poll} (from GameLoop.poll, and from a wait) draws the field
 * again when more show, plays revealSound and sends revealDone.
 * <p>
 * The lines are laid out with all the text; only the characters shown are drawn (OField, CardRenderer), so a line does not
 * change as it fills. A reading shows once its whole base does. The player's "show text at once" ({@link #instant}) shows it
 * all at once (revealDone still goes).
 */
final class Reveals {
	private Reveals() {}

	/** The player's "show text at once" (the stack's settings on the desktop, the page's Controls in the browser) */
	static volatile boolean instant;

	/** A field's reveal, or the characters it was set to show */
	static final class State {
		final OField field;
		/** the characters shown when it is not revealing (-1: all) */
		int fixed = -1;
		boolean running;
		/** nothing shows until the next reveal, whatever text is put in (hold) */
		boolean held;
		int from, total;
		/** seconds after the start that character from+i comes out */
		double[] at;
		long startNanos;
		int lastShown = -1;
		long lastSoundNanos = Long.MIN_VALUE / 2;
		State(OField field) { this.field = field; }
	}

	private static final List<State> running = new ArrayList<>();

	/** How many characters of the field show now; -1: all */
	static int shown(OField f) {
		State s = f.reveal;
		if (s == null) return -1;
		if (!s.running) return s.fixed;
		return Math.min(s.total, s.from + count(s, GameClock.now()));
	}
	private static int count(State s, long now) {
		double t = (now - s.startNanos) / 1e9;
		double[] at = s.at;
		int lo = 0, hi = at.length; // (the first character later than t)
		while (lo < hi) { int mid = (lo + hi) >>> 1; if (at[mid] <= t) lo = mid + 1; else hi = mid; }
		return lo;
	}

	/** How many characters of a translation of the field show (StackTranslation: the stack's own Languages/<tag>.po): as
	 *  far through it as the reveal is through the field's own text (-1: all), so a translated line comes out as its
	 *  original does, in the same time */
	static int shownOver(OField f, int ownLength, int shownLength) {
		int n = shown(f);
		if (n < 0 || n >= ownLength || ownLength <= 0) return -1;
		return (int) ((long) n * shownLength / ownLength);
	}

	/** Whether the field is still revealing */
	static boolean revealing(OField f) {
		State s = f.reveal;
		return s != null && s.running && shown(f) < s.total;
	}

	/** reveal field … [at speed chars per second] [from k]: speed 0 or less is the field's revealSpeed */
	static void reveal(OField f, double speed, int from) {
		String text = f.getText();
		int n = text.length();
		from = Math.max(0, Math.min(from, n));
		if (!(speed > 0)) speed = f.revealSpeed > 0 ? f.revealSpeed : 30;
		State s = new State(f);
		s.from = from; s.total = n;
		s.at = new double[n - from];
		double t = times(text, from, speed, f.revealPause, s.at);
		s.startNanos = GameClock.now();
		s.running = true;
		synchronized (running) {
			running.removeIf(r -> r.field == f);
			f.reveal = s;
			running.add(s);
		}
		UiHost.get().revealStarted();
		if (instant || n == from) { s.startNanos -= (long) ((t + 1) * 1e9); } // (all out now; poll sends revealDone)
		repaint(f);
	}

	/** When each character from one on comes out, in seconds ({@code at}, null: not asked); returns when all are */
	private static double times(String text, int from, double speed, String revealPause, double[] at) {
		java.util.Map<Character, Double> pauses = pauses(revealPause);
		double t = 0, each = 1 / speed;
		for (int i = from; i < text.length(); i++) {
			if (at != null) at[i - from] = t;
			t += each;
			Double wait = pauses.get(pauseKey(text.charAt(i)));
			if (wait != null) t += wait;
		}
		return t;
	}
	/** How long the field's text takes to come out, shown now or not (nanos) */
	static long nanos(OField f) { return (long) (times(f.getText(), 0, f.revealSpeed > 0 ? f.revealSpeed : 30, f.revealPause, null) * 1e9); }

	/** Nothing of the field shows until the reveal that comes next: before its new text is put in (a picture drawn between the
	 *  text and the reveal showed all of it for a moment) */
	static void hold(OField f) {
		synchronized (running) { running.removeIf(r -> r.field == f); }
		State none = new State(f);
		none.fixed = 0;
		none.held = true;
		f.reveal = none;
	}

	/** set the shownChars of field … to n (-1: all; a reveal going on ends, and revealDone goes) */
	static void setShown(OField f, int n) {
		State s = f.reveal;
		boolean wasRunning = s != null && s.running;
		synchronized (running) { running.removeIf(r -> r.field == f); }
		if (n < 0) {
			f.reveal = null;
			if (wasRunning) done(f);
		} else {
			State fixed = new State(f);
			fixed.fixed = Math.min(n, f.getText().length());
			f.reveal = fixed;
		}
		repaint(f);
	}

	/** The text was changed while it revealed: it all shows, no revealDone (another text to reveal comes with its own) */
	static void textChanged(OField f) {
		State s = f.reveal;
		if (s != null && s.held) return;
		synchronized (running) { running.removeIf(r -> r.field == f); }
		f.reveal = null;
	}

	/** Another card is shown: the reveals of the one left end where they are (all shown); one its openCard started stays */
	static void visit(OCard cd) {
		List<State> gone = new ArrayList<>();
		synchronized (running) {
			for (State s : running) if (cd == null || s.field.parent != cd && s.field.parent != cd.bg) gone.add(s);
			running.removeAll(gone);
		}
		for (State s : gone) if (s.field.reveal == s) s.field.reveal = null;
	}

	/** The reveals going on: the fields drawn again as characters come out, revealSound, revealDone; how long until the next
	 *  look (nanos), or -1 when none runs */
	static long poll() {
		List<State> all;
		synchronized (running) { if (running.isEmpty()) return -1; all = new ArrayList<>(running); }
		long now = GameClock.now();
		boolean left = false;
		for (State s : all) {
			int n = Math.min(s.total, s.from + count(s, now));
			if (n != s.lastShown) {
				if (s.lastShown >= 0 && n > s.lastShown) sound(s, s.lastShown, n, now);
				s.lastShown = n;
				repaint(s.field);
			}
			if (n >= s.total) {
				synchronized (running) { running.remove(s); }
				if (s.field.reveal == s) s.field.reveal = null;
				done(s.field);
			} else left = true;
		}
		return left ? 16_000_000L : -1;
	}

	private static void done(OField f) {
		TTalk.runOnScriptThread(() -> {
			TTalk talk = TTalk.talk;
			if (talk == null) return;
			try { talk.ReceiveMessage("revealDone", new String[0], f, null, false); }
			catch (xTalkException e) { /* (shown as any message's error) */ }
		});
	}

	/** revealSound for characters [a, b) that came out: once for those with ink, at most once a 20th of a second */
	private static void sound(State s, int a, int b, long now) {
		String name = s.field.revealSound;
		if (name == null || name.isEmpty() || now - s.lastSoundNanos < 50_000_000L) return;
		String text = s.field.getText();
		boolean ink = false;
		for (int i = a; i < b && i < text.length(); i++) {
			char c = text.charAt(i);
			if (!Character.isWhitespace(c) && c != '　' && !quiet(c)) { ink = true; break; }
		}
		if (!ink) return;
		s.lastSoundNanos = now;
		String[] notes = new String[7];
		java.util.Arrays.fill(notes, "");
		try { SoundChannels.play(HZ.stack(), SoundChannels.current(), name, java.util.List.of(new SoundChannels.Written(notes, 120, 100)), SoundChannels.NO_FADE); } catch (xTalkException e) { /* (a sound it cannot find: quiet) */ }
	}
	private static boolean quiet(char c) {
		int t = Character.getType(c);
		return t == Character.OTHER_PUNCTUATION || t == Character.START_PUNCTUATION || t == Character.END_PUNCTUATION
			|| t == Character.INITIAL_QUOTE_PUNCTUATION || t == Character.FINAL_QUOTE_PUNCTUATION || t == Character.DASH_PUNCTUATION;
	}

	private static void repaint(OField f) {
		UiHost.get().fieldTextShown(f);
	}

	/** revealPause "、=0.1,。=0.3,…": the wait after each character; a line break waits as 。 does */
	static java.util.Map<Character, Double> pauses(String spec) {
		java.util.Map<Character, Double> out = new java.util.HashMap<>();
		if (spec == null) return out;
		for (String part : spec.split("[,\n]")) {
			int eq = part.lastIndexOf('=');
			if (eq < 1) continue;
			String key = part.substring(0, eq).trim();
			if (key.isEmpty()) continue;
			try { out.put(pauseKey(key.charAt(0)), Math.max(0, Double.parseDouble(part.substring(eq + 1).trim()))); }
			catch (NumberFormatException e) { /* (a value that is not a number: no wait) */ }
		}
		if (!out.containsKey('\n') && out.containsKey('。')) out.put('\n', out.get('。'));
		return out;
	}
	/** A character's half- or full-width twin as revealPause names it: ！ is !, ． and . are 。, ， and , are 、 */
	static char pauseKey(char c) {
		switch (c) {
			case '！': return '!';
			case '？': return '?';
			case '.': case '．': case '｡': return '。';
			case ',': case '，': case '､': return '、';
			case '\r': return '\n';
			default: return c;
		}
	}

	/** Whether the revealPause is one revealPause takes: lines or commas of character=seconds (empty: no waits) */
	static boolean validPauses(String spec) {
		if (spec == null || spec.isBlank()) return true;
		for (String part : spec.split("[,\n]")) {
			if (part.isBlank()) continue;
			int eq = part.lastIndexOf('=');
			if (eq < 1) return false;
			try { if (Double.parseDouble(part.substring(eq + 1).trim()) < 0) return false; }
			catch (NumberFormatException e) { return false; }
		}
		return true;
	}
}
