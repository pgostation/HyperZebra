/**
 * A classic Macintosh program run alone in the player (the Web export of an application, step 1): one 68K program on the
 * calling thread (the browser's worker), its screen the page's canvas (ClassicVmHost), its input the page's (PlayerHost's
 * events). The program runs as on the desktop (MacApp68k's set-up and CPU); where it waits (WaitNextEvent's sleep, the
 * Toolbox's polls) the player takes the input that came, shows the screen when a frame is due and sleeps in the host until
 * input comes (ClassicPlatform).
 *
 *   ClassicPlayer p = ClassicPlayer.setUp(host, "en", 640, 480);
 *   MacApp68k app = p.run(file);   // returns when the program has quit
 */
final class ClassicPlayer {
	/** The player running (Toolbox68kParts makes its VM's host a ClassicVmHost); null: none */
	static volatile ClassicPlayer current;
	final PlayerHost host;
	final int width, height;
	private ClassicVmHost vm;
	private Gfx gfx;
	private long lastFrame;
	private int lastX = Integer.MIN_VALUE, lastY;
	/** Frames shown, presses and keys given to the VM, the time the first frame came (nanoTime) and the time the run started */
	int frames, inputs;
	long startedAt, firstFrameAt, firstWindowAt;
	/** The disks' changes the page keeps (step 3: keepFiles), null: none kept */
	ClassicFiles files;
	private long lastFilesCheck;
	/** How often the disks are looked over for changes (a stat of each file in the browser's memory: cheap) */
	static final long FILES_EVERY_NANOS = 250_000_000L;
	/** The program closed a file it wrote (ClassicUiHost.scriptFileWritten): the next pump keeps what changed at once */
	volatile boolean filesWritten;
	/** Each input event as it is handled (the page's ?trace) */
	java.util.function.Consumer<String> trace;

	private ClassicPlayer(PlayerHost host, int width, int height) { this.host = host; this.width = width; this.height = height; }

	/** The platform of the classic player: the host's real time; a wait takes the input that came, shows the screen and sleeps in the host */
	static final class ClassicPlatform extends PortablePlatform {
		final PlayerHost host;
		ClassicPlatform(PlayerHost host) { this.host = host; }
		@Override long nanoTime() { return host.nanoTime(); }
		@Override void parkNanos(long nanos) { ClassicPlayer p = current; if (p != null) p.park(nanos); else if (nanos > 0) host.sleep(nanos); }
		@Override void sleep(long millis) { parkNanos(millis * 1_000_000L); }
		@Override void waitOn(Object lock, long millis) { parkNanos(millis * 1_000_000L); }
	}
	/** The screen the program sees: the page's canvas */
	static final class ClassicUiHost extends UiHost {
		final java.awt.Rectangle screen;
		ClassicUiHost(int width, int height) { screen = new java.awt.Rectangle(0, 0, width, height); }
		@Override java.awt.Rectangle macAppHostScreenBounds() { return new java.awt.Rectangle(screen); }
		@Override java.awt.Rectangle macAppHostScreenBounds(boolean a0) { return new java.awt.Rectangle(screen); }
		/** A file the program closed after writing it, or a resource fork the Resource Manager wrote (FileManager68k): the
		 *  page keeps the changes at the next pump, without waiting for the next look (a reload right after a save) */
		@Override void scriptFileWritten(java.io.File f) { ClassicPlayer p = current; if (p != null) p.filesWritten = true; }
		/** The startup disk (its System Folder: the program's preferences): -Dhz.classic.boot, else the player's own */
		@Override java.io.File appPathsBootVolumeDirectory() {
			String b = System.getProperty("hz.classic.boot");
			return b != null && !b.isEmpty() ? new java.io.File(b) : super.appPathsBootVolumeDirectory();
		}
	}

	/** Sets the core up for one classic program on a screen of width x height (the 68K VM with the player's parts). */
	static ClassicPlayer setUp(PlayerHost host, String lang, int width, int height) throws Exception {
		Platform.set(new ClassicPlatform(host));
		Host.set(new HeadlessHost());
		UiHost.set(new ClassicUiHost(width, height));
		PlayerInput.host = host; PlayerInput.reset();
		DeletedFiles.keepDeleted = false; // (the program's disks are its own copy in the page: no Deleted Files kept there)
		SoundMixer68k.driven = true; // no mixer thread: the player mixes on its own loop and hands the samples to the page (audio)
		HZ.setIntl(new International(lang));
		ClassicPlayer p = new ClassicPlayer(host, width, height);
		current = p;
		if (Toolbox68kParts.override == null) Toolbox68kParts.override = new ClassicParts();
		if (Toolbox68k.PARTS != Toolbox68kParts.override) Toolbox68k.PARTS = Toolbox68kParts.override; // (the Toolbox was used before: its parts were chosen then)
		Ppc68k.use(new Ppc68kRuntime()); // (PowerPC: the interpreter, Mixed Mode between 68K and PowerPC code)
		PpcAot.install(); // (the PowerPC code an export for the web compiled ahead of time: none in the prebuilt player)
		return p;
	}

	/**
	 * Keeps what the program changes in the folders roots (its disks: the application's, the startup disk's System Folder
	 * where preferences go): the host's keepFile / dropFile (the page's IndexedDB). freeBytes: what the page may still keep
	 * (the browser's storage estimate), the free space the program's disks show; negative: not known.
	 */
	ClassicPlayer keepFiles(java.util.List<java.io.File> roots, long freeBytes) {
		files = new ClassicFiles(roots, new ClassicFiles.Sink() {
			public void keep(String path, byte[] bytes) { host.keepFile(path, bytes); freeSpace(); }
			public void drop(String path) { host.dropFile(path); }
		});
		files.clock = host::nanoTime;
		this.freeBytes = freeBytes;
		freeSpace();
		return this;
	}
	private long freeBytes = -1;
	private void freeSpace() { Files68k.freeSpaceLimit = freeBytes < 0 ? -1 : Math.max(0, freeBytes - (files == null ? 0 : files.keptBytes)); }

	/** Runs the program in file (its resource fork beside it as the player's files keep it) until it quits */
	MacApp68k run(java.io.File file) throws java.io.IOException {
		startedAt = host.nanoTime();
		gfx = host.canvas(width, height);
		gfx.setColor(0xFF808080); gfx.fillRect(0, 0, width, height); host.present();
		if (files != null) { files.start(); lastFilesCheck = startedAt; }
		try { return MacApp68k.runInPlayer(file, null); }
		finally { if (files != null) files.check(true); Files68k.freeSpaceLimit = -1; } // (what changed at the end, the quit's own save)
	}

	void attach(ClassicVmHost h) { vm = h; }
	/** The VM's host (null until the Toolbox made it) */
	ClassicVmHost vm() { return vm; }

	/** The input that came goes to the VM; the screen is shown when a frame is due and it changed */
	void pump() {
		int[] e;
		while ((e = host.nextEvent()) != null) event(e);
		if (host.takeAbort() && vm != null) vm.commandPeriod(); // (the page sends Command-period as its stop key)
		// the pointer's place (the page moves it without events): a dragged window, the open menu follow it
		int x = host.mouseX(), y = host.mouseY();
		if ((x != lastX || y != lastY) && vm != null) { lastX = x; lastY = y; vm.pointer(x, y); }
		long now = host.nanoTime();
		lastPump = now;
		audio(now);
		if (now - lastSpeedAt >= 1_000_000_000L) speed(now);
		if (files != null && (filesWritten || now - lastFilesCheck >= FILES_EVERY_NANOS)) { boolean all = filesWritten; filesWritten = false; lastFilesCheck = now; files.check(all); }
		if (now - lastFrame >= host.framePeriodNanos() * 9 / 10) frame(now);
	}
	private long lastPump;
	// ---- the CPUs' speed, a second at a time (the page's figures): millions of instructions a second, PowerPC and 68K
	private long lastSpeedAt, lastPpc, last68k;
	/** The last second's MIPS: PowerPC (0 for a 68K program) and 68K; the run's peak */
	double ppcMips, m68kMips, ppcMipsPeak;
	private void speed(long now) {
		MacApp68k app = MacApp68k.activeApplication;
		long ppc = app != null && app.ppc != null ? app.ppc.cpu.instructions : 0, m68k = app != null && app.cpu != null ? app.cpu.instructions : 0;
		if (lastSpeedAt != 0) {
			double secs = (now - lastSpeedAt) / 1e9;
			ppcMips = (ppc - lastPpc) / secs / 1e6; m68kMips = (m68k - last68k) / secs / 1e6;
			ppcMipsPeak = Math.max(ppcMipsPeak, ppcMips);
			host.post("speed", (app != null && app.ppc != null ? "PowerPC " + Math.round(ppcMips * 10) / 10.0 + " MIPS, " : "") + "68K " + Math.round(m68kMips * 10) / 10.0 + " MIPS");
		}
		lastSpeedAt = now; lastPpc = ppc; last68k = m68k;
	}
	/** pump() unless one ran in the last 4 ms (the CPU's scheduler poll: a program that never waits) */
	void pumpIfDue() { if (host.nanoTime() - lastPump >= 4_000_000L) pump(); }

	// ---- sound: the 68K mixer's output, a little ahead of now, to the page (as PlayerExternals68k streams an external's)
	private static final double LEAD_SECONDS = 0.08;
	private static final int MIN_FRAMES = 512, MAX_FRAMES = 4096;
	private static final long SILENCE_NANOS = 400_000_000L;
	private final short[] mixed = new short[MAX_FRAMES * 2];
	private boolean streaming;
	private long streamStart, framesSent, lastSound;
	/** Audio frames sent to the page so far */
	long audioFrames;
	private void audio(long now) {
		SoundMixer68k m = SoundMixer68k.get();
		if (!streaming) {
			if (!m.sounding()) { if (SoundMixer68k.watching()) m.render(mixed, 0); return; }
			streaming = true; streamStart = now; framesSent = 0; lastSound = now;
		}
		long due = (long) ((now - streamStart) / 1e9 * SoundMixer68k.RATE + LEAD_SECONDS * SoundMixer68k.RATE);
		while (due - framesSent >= MIN_FRAMES) {
			int n = (int) Math.min(MAX_FRAMES, due - framesSent);
			if (m.render(mixed, n)) lastSound = now;
			host.audio(mixed, n, SoundMixer68k.RATE);
			framesSent += n; audioFrames += n;
		}
		if (now - lastSound > SILENCE_NANOS && !m.sounding()) streaming = false;
	}
	private void frame(long now) {
		ClassicVmHost h = vm;
		if (h == null) return;
		if (!h.takeChanged() && !host.redrawWanted()) return;
		lastFrame = now;
		h.draw(gfx, width, height);
		host.presentWhole(); // (draw covers the whole screen: the desktop first)
		frames++;
		if (firstFrameAt == 0) firstFrameAt = now;
		if (firstWindowAt == 0 && !h.order.isEmpty()) firstWindowAt = now;
	}
	/** Waits up to nanos (the program sleeps): the input and the frames go on meanwhile */
	void park(long nanos) {
		pump();
		long end = host.nanoTime() + Math.max(0, nanos);
		while (true) {
			long left = end - host.nanoTime();
			if (left <= 0) break;
			long untilFrame = Math.max(1_000_000L, lastFrame + host.framePeriodNanos() - host.nanoTime());
			if (streaming || SoundMixer68k.watching()) untilFrame = Math.min(untilFrame, 10_000_000L); // the sound keeps coming
			host.sleep(Math.min(left, untilFrame));
			int before = inputs;
			pump();
			if (inputs != before) break; // input came: the program gets it now
		}
	}

	private void event(int[] e) {
		ClassicVmHost h = vm;
		PlayerInput.note(e);
		if (trace != null) trace.accept("event " + e[0] + " " + e[1] + "," + e[2] + " mods " + e[3] + " key " + e[4] + "/" + e[5]);
		if (h == null) return;
		switch (e[0]) {
			case PlayerHost.DOWN: h.press(true, e[1], e[2], e[3]); inputs++; break;
			case PlayerHost.UP: h.press(false, e[1], e[2], e[3]); inputs++; break;
			case PlayerHost.MOVE: h.pointer(e[1], e[2]); break;
			case PlayerHost.KEY_DOWN: case PlayerHost.KEY_UP: {
				int code = e[4], location = e.length > 6 ? e[6] & 1 : 0;
				if (code < 0) break; // the page lost the keyboard
				if (e[0] == PlayerHost.KEY_DOWN && (e[6] & 16) != 0) break; // held only (the input method has it): GetKeys sees it, no keyDown
				int mac = KeyCodes68k.macKeyCodeOfDom(code, location), ch = KeyCodes68k.macCharOfDom(code, location, e[5]);
				h.key(e[0] == PlayerHost.KEY_UP ? 4 : 3, mac, ch, KeyCodes68k.macModifiers(e[3], host.mouseIsDown()));
				inputs++;
				break;
			}
			case PlayerHost.FLUSH: if (files != null) { files.check(true); lastFilesCheck = host.nanoTime(); } break; // (the page hidden or closing: its changes now)
			default: break;
		}
	}
}
