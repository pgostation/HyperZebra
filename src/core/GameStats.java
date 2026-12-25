import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a game's frames cost (SAVE-INSPECT-SPEC-ja.md §4): the game loop's phases of each step (GameLoop.tick) and the card's
 * drawing, the handlers that ran (TTalk, where the stack recording's trace looks: ReceiveMessage and the behaviors) and a few
 * counts. Nothing is counted unless the Game Monitor is open or the stack's showStats is true: each hook is one volatile test
 * then ({@link #on}, {@link #handlers}).
 *
 * <p>The phases of the last {@link #RING} steps are kept (ms), each with when it ended (for fps); the handlers since the
 * counting began (or the card changed): calls, time with what they called, time of their own, the longest call.
 */
final class GameStats {
	private GameStats() {}

	static final int INPUT = 0, STEP = 1, SPRITES = 2, PHYSICS = 3, HITS = 4, OFFSCREEN = 5, DRAW = 6, PHASES = 7;
	static final String[] PHASE_NAMES = {"Input", "stepFrame", "Sprites", "Physics", "Touches", "Offscreen", "Drawing"};
	/** How many steps the graph keeps */
	static final int RING = 300;

	/** Something counts the frames (the monitor is open or the stack shows its stats) */
	static volatile boolean on;
	/** The handlers are counted too (the monitor is open) */
	static volatile boolean handlers;
	private static volatile boolean monitor, showing, monitorShows;

	private static final float[][] phases = new float[RING][PHASES];
	private static final long[] ended = new long[RING];
	/** Steps counted (the next one's place in the ring: frames % RING) */
	private static long frames;
	/** The step being measured: when it started and its last mark, or -1 */
	private static long stepStart = -1, lastMark;

	// ================================================================== on and off

	/** The Game Monitor opened or closed: counting with the handlers while it is open */
	static void monitor(boolean open) {
		monitor = open;
		handlers = open;
		follow();
		if (open) reset();
	}
	/** Whether the Game Monitor is open */
	static boolean monitorOpen() { return monitor; }
	/** The stack in use (its showStats) changed, or it was opened */
	static void showStats(boolean show) { showing = show; follow(); }
	/** Whether the overlay is shown (the stack's showStats, or the monitor's check) */
	static boolean showing() { return showing; }
	/** The monitor's "Show over the card" check */
	static void monitorShows(boolean show) { monitorShows = show; OStack st = HZ.stack(); showStats(show || st != null && st.showStats); }
	static boolean monitorShows() { return monitorShows; }
	/** The stack in use: its showStats followed (GameLoop.poll) */
	static void follow(OStack st) {
		boolean want = monitorShows || st != null && st.showStats;
		if (want != showing) showStats(want);
	}
	private static void follow() { on = monitor || showing; }

	/** Forget what was counted (another card, the monitor opened, its Reset button) */
	static synchronized void reset() {
		frames = 0; stepStart = -1;
		for (float[] p : phases) java.util.Arrays.fill(p, 0);
		java.util.Arrays.fill(ended, 0);
		rows.clear(); byObject.clear(); depth = 0;
	}

	// ================================================================== the game loop's steps (GameLoop.tick)

	/** Durations: the real time (System.nanoTime; the page's performance.now) */
	private static long now() { return System.nanoTime(); }
	/** When steps end (for fps): the player's clock (a headless player's skips its sleeps) */
	private static long clock() { return Platform.get().nanoTime(); }

	/** A step begins (its input is taken next) */
	static void stepBegins() {
		if (!on) return;
		long t = now();
		synchronized (GameStats.class) {
			java.util.Arrays.fill(phases[(int) (frames % RING)], 0);
			stepStart = t; lastMark = t;
		}
	}
	/** The phase that ran since the last mark ended */
	static void mark(int phase) {
		if (!on) return;
		long t = now();
		synchronized (GameStats.class) {
			if (stepStart < 0) return;
			phases[(int) (frames % RING)][phase] += (t - lastMark) / 1e6f;
			lastMark = t;
		}
	}
	/** The step ended */
	static void stepEnds() {
		if (!on) return;
		long t = now();
		synchronized (GameStats.class) {
			if (stepStart < 0) return;
			ended[(int) (frames % RING)] = clock();
			frames++;
			stepStart = -1;
		}
	}
	/** The card was drawn (from start, nanos): counted to the last step ended */
	static void drawn(long start) {
		if (!on || start == 0) return;
		long d = now() - start;
		synchronized (GameStats.class) {
			if (frames == 0) return;
			phases[(int) ((frames - 1) % RING)][DRAW] += d / 1e6f;
		}
	}
	/** A start time for {@link #drawn}, or 0 when nothing counts */
	static long drawStarts() { return on ? now() : 0; }

	// ================================================================== handlers (TTalk)

	/** One handler of one object (or template) */
	static final class Row {
		final OObject object; final String handler;
		long calls, total, own, longest;
		Row(OObject object, String handler) { this.object = object; this.handler = handler; }
	}
	private static final List<Row> rows = new ArrayList<>();
	private static final Map<OObject, Map<String, Row>> byObject = new IdentityHashMap<>();
	private static final int DEEPEST = 512;
	private static final Row[] open = new Row[DEEPEST];
	private static final long[] openAt = new long[DEEPEST], openChildren = new long[DEEPEST];
	private static int depth;

	/** A handler of object starts (the script thread) */
	static void enter(OObject object, String handler) {
		long t = now();
		synchronized (GameStats.class) {
			if (depth >= DEEPEST) { depth++; return; }
			Map<String, Row> m = byObject.computeIfAbsent(object, k -> new java.util.HashMap<>());
			String key = handler.toLowerCase(java.util.Locale.ROOT);
			Row r = m.get(key);
			if (r == null) { r = new Row(object, handler); m.put(key, r); rows.add(r); }
			open[depth] = r; openAt[depth] = t; openChildren[depth] = 0;
			depth++;
		}
	}
	/** The handler that {@link #enter} began ended */
	static void exit() {
		long t = now();
		synchronized (GameStats.class) {
			if (depth <= 0) return;
			depth--;
			if (depth >= DEEPEST) return;
			Row r = open[depth];
			open[depth] = null;
			long d = t - openAt[depth];
			r.calls++; r.total += d; r.own += d - openChildren[depth];
			if (d > r.longest) r.longest = d;
			if (depth > 0) openChildren[depth - 1] += d;
		}
	}

	// ================================================================== reading

	/** The steps kept, oldest first: each its phases (ms) */
	static synchronized float[][] steps() {
		int n = (int) Math.min(frames, RING);
		float[][] out = new float[n][];
		for (int i = 0; i < n; i++) out[i] = phases[(int) ((frames - n + i) % RING)].clone();
		return out;
	}
	/** Steps counted since the counting began */
	static synchronized long frameCount() { return frames; }
	/** Steps that ended in the last second */
	static synchronized int fps() {
		int n = (int) Math.min(frames, RING);
		if (n == 0) return 0;
		long last = ended[(int) ((frames - 1) % RING)], count = 0;
		if (clock() - last > 1_000_000_000L) return 0; // (the game stands still)
		for (int i = 0; i < n; i++) if (last - ended[(int) ((frames - 1 - i) % RING)] < 1_000_000_000L) count++;
		return (int) count;
	}
	/** The steps' average, longest and how many went over 16.7 ms (of the last ones kept, at most 300): {avg, max, over} */
	static synchronized double[] frameTimes() {
		int n = (int) Math.min(frames, RING);
		double sum = 0, max = 0; int over = 0;
		for (int i = 0; i < n; i++) {
			double t = 0;
			for (float f : phases[(int) ((frames - 1 - i) % RING)]) t += f;
			sum += t; max = Math.max(max, t);
			if (t > 1000.0 / 60) over++;
		}
		return new double[]{n == 0 ? 0 : sum / n, max, over};
	}
	/** The recent average (the last 60 steps), ms */
	static synchronized double recentMs() {
		int n = (int) Math.min(frames, 60);
		if (n == 0) return 0;
		double sum = 0;
		for (int i = 0; i < n; i++) for (float f : phases[(int) ((frames - 1 - i) % RING)]) sum += f;
		return sum / n;
	}
	/** The handlers, most time first (copies) */
	static synchronized List<Row> handlerRows() {
		List<Row> out = new ArrayList<>();
		for (Row r : rows) { Row c = new Row(r.object, r.handler); c.calls = r.calls; c.total = r.total; c.own = r.own; c.longest = r.longest; out.add(c); }
		out.sort((a, b) -> Long.compare(b.total, a.total));
		return out;
	}

	/** The card's sprites: {shown, spawned} */
	static int[] sprites(OCard cd) {
		if (cd == null) return new int[2];
		int n = 0, spawned = 0;
		for (List<OSprite> l : List.of(cd.sprites, cd.bg == null ? List.<OSprite>of() : cd.bg.sprites))
			for (OSprite s : l) { n++; if (s.spawned) spawned++; }
		return new int[]{n, spawned};
	}
	/** The card's 3D space's nodes shown */
	static int nodes(OCard cd) {
		Scene3DPart world = cd == null ? null : Scene3DWorld.shown(cd);
		return world == null ? 0 : world.shownNodes().size();
	}

	/** The line drawn over the card: "60 fps  4.2 ms  sprites 312" */
	static String line(OCard cd) {
		StringBuilder b = new StringBuilder();
		b.append(fps()).append(" fps  ");
		double ms = recentMs();
		b.append((int) ms).append('.').append((int) Math.round(ms * 10) % 10).append(" ms");
		int[] s = sprites(cd);
		if (s[0] > 0) b.append("  sprites ").append(s[0]);
		int pc = Emitters.particles(cd); // (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4)
		if (pc > 0) b.append("  particles ").append(pc);
		int tw = Tweens.count(); // (TWEEN-SPEC-ja.md §10 stage 2)
		if (tw > 0) b.append("  tweens ").append(tw);
		int wk = Walk2D.count(); // (PATHFINDING-2D-SPEC-ja.md §9)
		if (wk > 0) b.append("  walkers ").append(wk);
		int so = SoundChannels.sounding(); // (SOUND-MIXER-SPEC-ja.md §9)
		if (so > 0) b.append("  sounds ").append(so);
		int n = nodes(cd);
		if (n > 0) b.append("  nodes ").append(n);
		return b.toString();
	}

	/** A short name of an object for the table: card "Main", sprite "Ship", template2D "Spark"… */
	static String objectName(OObject o) {
		if (o == null) return "";
		String type = o.typeName();
		String name = o.name;
		return (type == null ? "" : type) + (name != null && !name.isEmpty() ? " \"" + name + "\"" : " id " + o.id);
	}

	/** Steps and handlers as tab-separated text (as the recording's trace exports) */
	static String tsv(OCard cd) {
		StringBuilder b = new StringBuilder();
		b.append("step");
		for (String p : PHASE_NAMES) b.append('\t').append(p).append(" ms");
		b.append("\ttotal ms\n");
		float[][] st = steps();
		long first = frameCount() - st.length;
		for (int i = 0; i < st.length; i++) {
			b.append(first + i + 1);
			double t = 0;
			for (float f : st[i]) { b.append('\t').append(ms(f)); t += f; }
			b.append('\t').append(ms(t)).append('\n');
		}
		b.append("\nobject\thandler\tcalls\ttotal ms\town ms\taverage ms\tlongest ms\n");
		for (Row r : handlerRows())
			b.append(objectName(r.object)).append('\t').append(r.handler).append('\t').append(r.calls).append('\t').append(ms(r.total / 1e6))
				.append('\t').append(ms(r.own / 1e6)).append('\t').append(ms(r.calls == 0 ? 0 : r.total / 1e6 / r.calls)).append('\t').append(ms(r.longest / 1e6)).append('\n');
		List<SoundChannels.Shown> channels = SoundChannels.shown(); // (SOUND-MIXER-SPEC-ja.md §9)
		if (!channels.isEmpty()) b.append("\nsound channel\tvolume\tmuted\tsounds\tplaying\n");
		for (SoundChannels.Shown c : channels)
			b.append(c.channel().name).append('\t').append(ONode3D.num(c.channel().volume)).append('\t').append(c.channel().muted)
				.append('\t').append(c.playing().size()).append('\t').append(String.join(", ", c.playing())).append('\n');
		int[] s = sprites(cd);
		b.append("\nfps\t").append(fps()).append("\nsprites\t").append(s[0]).append("\nspawned\t").append(s[1]).append("\nnodes\t").append(nodes(cd)).append("\nparticles\t").append(Emitters.particles(cd))
			.append("\nsounds\t").append(SoundChannels.sounding()).append("\ntweens\t").append(Tweens.count())
			.append("\nwalkers\t").append(Walk2D.count()).append("\ncells searched\t").append(Walk2D.searched()).append('\n');
		return b.toString();
	}
	/** ms with 3 decimals */
	static String ms(double v) {
		long t = Math.round(v * 1000);
		String f = Long.toString(Math.abs(t) % 1000);
		return (t < 0 ? "-" : "") + Math.abs(t) / 1000 + "." + "000".substring(f.length()) + f;
	}
}
