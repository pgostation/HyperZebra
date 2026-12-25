import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * P2: the browser player's loop (PlayerLoop) on the JVM with a scripted host: events put in by the caller, a clock that
 * advances when the player sleeps, the card drawn through Java2DGfx, dialogs answered from a list. For tests
 * (tests/CorePlayerTest) and to try a stack. Input can also come while a handler runs: at(nanos, event) and abortAt are due
 * on the sim's clock, which moves on nanosPerLook at each look at the input.
 *   java -cp <classes> PlayerSim <stack.hzb> <out.png> [click x,y]...     the card after each click, as PNG files
 */
public class PlayerSim implements PlayerHost {
	/** The player's own folder (its startup disk: externals walk the System Folder's path, keep preferences in it): a page has
	 *  it in its own files, here a new temporary one. SysEnvirons (HierPopUp) went up from a folder that was not there for ever */
	static {
		if (System.getProperty("hz.player.folder") == null) try {
			java.nio.file.Path own = java.nio.file.Files.createTempDirectory("hz-player").toRealPath();
			System.setProperty("hz.player.folder", own.toString());
			Runtime.getRuntime().addShutdownHook(new Thread(() -> {
				try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(own)) {
					all.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
				} catch (java.io.IOException | RuntimeException ignored) {}
			}));
		} catch (java.io.IOException e) { System.err.println("No folder for the player: " + e.getMessage()); }
	}
	final ArrayDeque<int[]> events = new ArrayDeque<>();
	final List<String> posts = new ArrayList<>();
	final ArrayDeque<Integer> dialogReplies = new ArrayDeque<>();
	final List<String> dialogs = new ArrayList<>();
	int mouseX, mouseY, mods; boolean down; boolean abort;
	long now = 1_000_000_000L;
	BufferedImage image; Java2DGfx gfx; int frames;
	String typed = "";
	PlayerLoop loop;

	/** Events due at a time (the sim's clock): for input that comes while a handler runs. */
	final java.util.TreeMap<Long, int[]> scheduled = new java.util.TreeMap<>();
	/** Each look at the input moves the clock on this much (a running handler's time passes). */
	long nanosPerLook = 0;
	public int[] nextEvent() {
		now += nanosPerLook;
		if (!scheduled.isEmpty() && scheduled.firstKey() <= now) {
			int[] e = scheduled.pollFirstEntry().getValue();
			if (e[0] == DOWN) { down = true; mouseX = e[1]; mouseY = e[2]; } else if (e[0] == UP) down = false;
			if (e[0] == MOVE || e[0] == UP) { mouseX = e[1]; mouseY = e[2]; } // (the pointer moves while a handler runs)
			return e;
		}
		return events.poll();
	}
	/** An event after nanos from now (DOWN/UP also set the button and the pointer then). */
	void at(long nanos, int[] e) { long t = now + nanos; while (scheduled.containsKey(t)) t++; scheduled.put(t, e); }
	public int mouseX() { return mouseX; }
	public int mouseY() { return mouseY; }
	public boolean mouseIsDown() { return down; }
	/** The game controllers the sim's tests hold (bits as PlayerHost.padButtons) and their axes */
	long pad; float[] padAxes = new float[8];
	public long padButtons() { return pad; }
	public float[] padAxes() { return padAxes.clone(); }
	/** The fingers the sim's tests put on the card (id, h, v each), the touch controls' state they hold and the list shown */
	int[] fingers = new int[0]; int[] touchControlState = new int[4]; int controlsVersion; String controlsText = "";
	public int[] touches() { return fingers.clone(); }
	public int[] touchControls() { return touchControlState.clone(); }
	public void showTouchControls(int version, String text) { controlsVersion = version; controlsText = text; }
	/** The player's own bindings the sim keeps (the page's storage) and the actions it was last shown (the Controls panel) */
	String playerActionsText = ""; String[] actionsShown;
	public String playerActions() { return playerActionsText; }
	public void savePlayerActions(String text) { playerActionsText = text; }
	public void showActions(String author, String player, String read) { actionsShown = new String[]{author, player, read}; }
	public int modifiers() { return mods; }
	/** Command-period at this time of the sim's clock (once). */
	long abortAt = Long.MAX_VALUE;
	public boolean takeAbort() {
		if (now >= abortAt) { abortAt = Long.MAX_VALUE; abort = true; }
		boolean a = abort; abort = false; return a;
	}
	public String eventText(int length) { return typed.substring(0, Math.min(length, typed.length())); }
	public long nanoTime() { return now; }
	/** A check that looks at the screen only now and then (set before open): the frames between are not drawn, everything
	 *  else runs as ever. 0: every frame drawn */
	long framePeriod;
	private long drawnAt = Long.MIN_VALUE / 2;
	/** The frame as it is now, for a look at shown() */
	void drawNow() { long p = framePeriod; framePeriod = 0; loop.markDirty(); loop.draw(); framePeriod = p; }
	private PlayerLoop sparing() throws Exception {
		java.lang.reflect.Field dirty = PlayerLoop.class.getDeclaredField("dirty"), last = PlayerLoop.class.getDeclaredField("lastFrame");
		dirty.setAccessible(true); last.setAccessible(true);
		PlayerLoop l = new PlayerLoop(this) {
			@Override void draw() {
				if (framePeriod > 0 && now - drawnAt < framePeriod) { // (as after a frame drawn, for the loop's own pace)
					try { dirty.setBoolean(this, false); last.setLong(this, now); } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
					return;
				}
				drawnAt = now;
				super.draw();
			}
		};
		PlayerLoop.current = l;
		UiHost.set(new PlayerUiHost(l));
		TTalk.statementTick = l::tick;
		return l;
	}
	public void sleep(long nanos) { now += Math.max(1, nanos); }
	public Gfx canvas(int w, int h) {
		if (image == null || image.getWidth() != w || image.getHeight() != h) { image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); gfx = new Java2DGfx(image); }
		return gfx;
	}
	public Gfx offscreen(int w, int h) { return new Java2DGfx(new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)); }
	// the printer: the pages of each job (a BufferedImage, its size in points beside it, or an Object[] of printText's values)
	final List<Object> printing = new ArrayList<>();
	final List<double[]> printedSizes = new ArrayList<>();
	final List<List<Object>> printed = new ArrayList<>();
	int printScale = 2;
	String quitName;
	@Override public Gfx printCanvas(int w, int h) {
		return new Java2DGfx(new BufferedImage(w * printScale, h * printScale, BufferedImage.TYPE_INT_ARGB), printScale);
	}
	@Override public int[] printedPixels(Gfx canvas) {
		BufferedImage b = ((Java2DGfx) canvas).image;
		return b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth());
	}
	@Override public void printPicture(int[] argb, int w, int h, double pw, double ph) {
		BufferedImage b = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); b.setRGB(0, 0, w, h, argb, 0, w);
		printing.add(b); printedSizes.add(new double[] {pw, ph});
	}
	@Override public void printText(String text, String cssFont, int lineHeight, int align, int[] margins) { printing.add(new Object[] {text, cssFont, lineHeight, align, margins}); }
	@Override public void printEnd(boolean print) { if (print && !printing.isEmpty()) printed.add(new ArrayList<>(printing)); printing.clear(); }
	@Override public void quit(String stackName) { quitName = stackName; }
	/** speak: "voice|language|text" each; the voices a test gives; whether it is still talking */
	final List<String> spoken = new ArrayList<>();
	String speechVoices = "";
	boolean speaking;
	/** how fast and high the last text was asked for; when it ends by itself (0: it goes on till stopped) */
	double speechRate, speechPitch; long speechNanos, speechEnd;
	@Override public void speak(String text, String voice, String language, double rate, double pitch) {
		spoken.add(voice + "|" + language + "|" + text); speaking = true; speechRate = rate; speechPitch = pitch;
		speechEnd = speechNanos == 0 ? Long.MAX_VALUE : nanoTime() + speechNanos;
	}
	@Override public void stopSpeaking() { if (speaking) spoken.add("stop"); speaking = false; }
	@Override public boolean speaking() { if (speaking && nanoTime() >= speechEnd) speaking = false; return speaking; }
	@Override public String voices() { return speechVoices; }
	/** Called at every frame shown (tests that look at the screen in the middle of a handler). */
	java.util.function.Consumer<PlayerSim> onPresent;
	public void present() { frames++; composedScreen = null; views.clear(); if (onPresent != null) onPresent.accept(this); }

	// ---------------------------------------------------------------- the page composing the card's 3D (3D-BASIC-SPEC-ja.md §9)
	/** As the browser's page with WebGPU (enableCompose): the card drawn as two layers, image under the 3D and overImage over
	 *  it, the 3D views drawn between them (in Java) at present */
	boolean compose3d;
	BufferedImage overImage, composedScreen;
	private Java2DGfx overGfx;
	/** the layer of the background's parts when the page applies the background's effects (bgPartsCanvas), and the effects
	 *  the last composed frame was handed (null: none) */
	BufferedImage bgPartsImage;
	private Java2DGfx bgPartsGfx;
	String bgFilter, stackFilter;
	/** the views handed over this frame: scene, x, y, width, height (SimComposer.post) */
	final List<Object[]> views = new ArrayList<>();
	/** frames shown composed: with the layers drawn, with only the 3D */
	int composedFrames, composed3dOnly;
	/** What the page shows now: the composed screen, else the card's canvas */
	BufferedImage shown() { return composedScreen != null ? composedScreen : image; }
	/** From now on the 3D renderer composes as the page's WebGPU does (the views drawn in Java at present) */
	void enableCompose() {
		compose3d = true;
		Renderer3D.GpuState.STATE.host = SimComposer::new;
		Scene3DPart.forgetRenderer();
	}
	@Override public boolean canCompose3D() { return compose3d; }
	@Override public Gfx overCanvas(int w, int h) {
		if (!compose3d) return null;
		if (overImage == null || overImage.getWidth() != w || overImage.getHeight() != h) { overImage = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); overGfx = new Java2DGfx(overImage); }
		return overGfx;
	}
	@Override public boolean canFilterComposed() { return compose3d; }
	@Override public Gfx bgPartsCanvas(int w, int h) {
		if (!compose3d) return null;
		if (bgPartsImage == null || bgPartsImage.getWidth() != w || bgPartsImage.getHeight() != h) { bgPartsImage = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB); bgPartsGfx = new Java2DGfx(bgPartsImage); }
		return bgPartsGfx;
	}
	@Override public void presentComposed(boolean layers) { presentComposed(layers, null, null); }
	/** As player.js composes: the background's effects over its picture, the 3D and its parts, white under them, the layer
	 *  over that, the stack's effects over all, white under them (the filters worked out by HyperZebra's SvgFilter) */
	@Override public void presentComposed(boolean layers, String bgFilter, String stackFilter) {
		frames++;
		if (layers) composedFrames++; else composed3dOnly++;
		this.bgFilter = bgFilter; this.stackFilter = stackFilter;
		BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = out.createGraphics();
		if (bgFilter != null) { g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, out.getWidth(), out.getHeight()); g.dispose(); g = groupOf(out); }
		else g.drawImage(image, 0, 0, null);
		Renderer3D soft = Renderer3D.software();
		for (Object[] v : views) {
			int x = (Integer) v[1], y = (Integer) v[2], w = (Integer) v[3], h = (Integer) v[4], pw = (Integer) v[5], ph = (Integer) v[6];
			int[] px = new int[pw * ph];
			soft.render((Render3DScene) v[0], pw, ph, px);
			BufferedImage b = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
			b.setRGB(0, 0, pw, ph, px, 0, pw);
			g.drawImage(b, x, y, w, h, null);
		}
		soft.close();
		if (bgFilter != null) {
			g.drawImage(bgPartsImage, 0, 0, null);
			g.dispose();
			g = out.createGraphics();
			g.drawImage(filtered(group, bgFilter), 0, 0, null);
		}
		g.drawImage(overImage, 0, 0, null);
		g.dispose();
		if (stackFilter != null) {
			BufferedImage all = filtered(out, stackFilter);
			out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
			g = out.createGraphics();
			g.setColor(java.awt.Color.WHITE); g.fillRect(0, 0, out.getWidth(), out.getHeight());
			g.drawImage(all, 0, 0, null);
			g.dispose();
		}
		composedScreen = out;
		views.clear();
		if (onPresent != null) onPresent.accept(this);
	}
	/** the background's picture, 3D and parts drawn together (bgFilter): image first */
	private BufferedImage group;
	private java.awt.Graphics2D groupOf(BufferedImage like) {
		group = new BufferedImage(like.getWidth(), like.getHeight(), BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = group.createGraphics();
		g.drawImage(image, 0, 0, null);
		return g;
	}
	private static BufferedImage filtered(BufferedImage b, String svg) {
		try { return VisualEffects.parse(svg, 100).apply(b); }
		catch (xTalkException e) { throw new IllegalStateException("the page's filter: " + svg, e); }
	}
	/** The 3D renderer while composing: Java's software drawing for pictures (the frames not composed), the views kept */
	final class SimComposer implements Renderer3D {
		private final Renderer3D soft = Renderer3D.software();
		public String name() { return "software (composed)"; }
		public boolean gpu() { return false; }
		public void render(Render3DScene s, int w, int h, int[] out) { soft.render(s, w, h, out); }
		public void close() { soft.close(); }
		@Override public boolean composes() { return compose3d; }
		@Override public boolean post(Render3DScene s, int x, int y, int w, int h, int pw, int ph) { views.add(new Object[]{s, x, y, w, h, pw, ph}); return true; }
	}
	/** How long a dialog stays up (real time; the user taking their time) */
	long dialogMillis;
	public int dialog(String kind, String prompt, String[] buttons, String text, String[] reply) {
		if (dialogMillis > 0) try { Thread.sleep(dialogMillis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
		dialogs.add(kind + ": " + prompt + " " + String.join("/", buttons));
		dialogTextsShown.add(text);
		String typedReply = dialogTexts.poll();
		reply[0] = typedReply != null ? typedReply : text;
		Integer n = dialogReplies.poll();
		return n == null ? buttons.length : n;
	}
	/** what is typed (or chosen) in the next dialogs, one each; else the dialog's own text */
	final ArrayDeque<String> dialogTexts = new ArrayDeque<>();
	/** the text each dialog came with (ask's default, answer file's list) */
	final List<String> dialogTextsShown = new ArrayList<>();
	/** the file Upload… brings in (answer file), null: none can be read */
	byte[] uploadBytes;
	@Override public byte[] upload(int size) { return uploadBytes != null && uploadBytes.length == size ? uploadBytes.clone() : null; }
	/** the files the page was given to keep (keepFile: written by scripts, uploaded), by path */
	final java.util.Map<String, byte[]> keptDocs = new java.util.LinkedHashMap<>();
	@Override public void keepFile(String path, byte[] bytes) { keptDocs.put(path, bytes.clone()); }
	public void post(String kind, String text) { posts.add(kind + ": " + text); }
	/** the sounds given (id: frames at rate) and the notes played, as text */
	final List<String> sounds = new ArrayList<>(), notes = new ArrayList<>();
	public void soundData(int id, short[] left, short[] right, double rate) { sounds.add(id + ": " + left.length + (right == null ? " mono" : " stereo") + " at " + Math.round(rate)); }
	/** the sounds let go of, by id (null: it keeps them all, as a movie does) */
	List<Integer> dropped = new ArrayList<>();
	@Override public boolean soundDrop(int id) { return dropped != null && dropped.add(id); }
	public void playNote(int id, double pitch, double seconds, int loopStart, int loopEnd, double gain) {
		notes.add(String.format(java.util.Locale.ROOT, "%d %.4f %.4f %d-%d %.2f", id, pitch, seconds, loopStart, loopEnd, gain));
	}
	public void stopSound() { notes.add("stop"); }
	// (the first channel and no fade as above; the others with the channel and the fade)
	private static String on(int channel, double fade) { return (channel == 1 ? "" : " on " + channel) + (fade > SoundChannels.CUT_SECONDS ? String.format(java.util.Locale.ROOT, " fade %.2f", fade) : ""); }
	@Override public void playNote(int channel, int id, double pitch, double seconds, int loopStart, int loopEnd, double gain, double fade) {
		playNote(id, pitch, seconds, loopStart, loopEnd, gain);
		notes.set(notes.size() - 1, notes.get(notes.size() - 1) + on(channel, fade));
	}
	@Override public void stopSound(int channel, double fade) { stopSound(); notes.set(notes.size() - 1, "stop" + on(channel, fade)); }
	/** the level of each channel as it was told */
	final java.util.Map<Integer, Double> levels = new java.util.TreeMap<>();
	@Override public void channel(int channel, double level, double muffle, double reverb, double reverbSize) {
		levels.put(channel, level);
		effects.put(channel, String.format(java.util.Locale.ROOT, "muffle %.1f reverb %.1f size %.1f", muffle, reverb, reverbSize));
	}
	/** the effects of each channel as they were told, and the rooms given (with roomRate set, as the page's) */
	final java.util.Map<Integer, String> effects = new java.util.TreeMap<>();
	final java.util.List<String> rooms = new java.util.ArrayList<>();
	int roomRate;
	@Override public int roomRate() { return roomRate; }
	@Override public void channelRoom(int channel, float[] left, float[] right) { rooms.add(channel + ": " + left.length + " " + right.length); }
	@Override public void voice(int voice, int channel, int sound, double at, double pitch, double seconds, int loopStart, int loopEnd, boolean looping, double gain, double fade) {
		voices.add(String.format(java.util.Locale.ROOT, "play %d %d at %.3f pitch %.4f for %.3f %d-%d gain %.2f%s", voice, sound, at, pitch, seconds, loopStart, loopEnd, gain, looping ? " looping" : "") + on(channel, fade));
	}
	@Override public void voice3D(int voice, int channel, int sound, boolean loop, double left, double right, double fade) {
		voice3D(voice, sound, loop, left, right);
		voices.set(voices.size() - 1, voices.get(voices.size() - 1) + on(channel, fade));
	}
	@Override public void voiceStop(int voice, double seconds) { voices.add("stop " + voice + on(1, seconds)); }
	/** the 3D voices: started, their gains, stopped, as text */
	final List<String> voices = new ArrayList<>();
	@Override public void voice3D(int voice, int sound, boolean loop, double left, double right) { voices.add(String.format(java.util.Locale.ROOT, "start %d %d%s", voice, sound, loop ? " looping" : "")); }
	@Override public void voice3DGains(int voice, double left, double right) { voices.add(String.format(java.util.Locale.ROOT, "gains %d %.3f %.3f", voice, left, right)); }
	@Override public void voice3DStop(int voice) { voices.add("stop " + voice); }
	@Override public void voice3DPlace(int voice, double x, double y, double z, double volume, double range) { voices.add(String.format(java.util.Locale.ROOT, "place %d %.2f %.2f %.2f %.0f %.0f", voice, x, y, z, volume, range)); }
	/** the space styles told (the Apple app's page) and the styles asked for (REALITYKIT-SPEC-ja.md §3) */
	String spaceStylesTold; java.util.List<String> spaceRequests = new java.util.ArrayList<>();
	@Override public void spaceStyles(String text) { spaceStylesTold = text; }
	@Override public void spaceStyleRequest(String style) { spaceRequests.add(style); }
	/** what the player gave the page to keep (PlayerSaving): {name, fingerprint, xml} */
	final java.util.List<Object[]> kept = new java.util.ArrayList<>();
	@Override public void saveStack(String name, String fingerprint, byte[] xml) { kept.add(new Object[] {name, fingerprint, xml}); }
	/** the files kept with the stack the last time (painted pictures) */
	java.util.Map<String, byte[]> keptFiles = new java.util.LinkedHashMap<>();
	@Override public void saveStack(String name, String fingerprint, byte[] xml, java.util.Map<String, byte[]> files) {
		kept.add(new Object[] {name, fingerprint, xml});
		keptFiles = new java.util.LinkedHashMap<>(files);
	}
	/** the files offered for download (Save a Copy…): {name, bytes} */
	final java.util.List<Object[]> downloads = new java.util.ArrayList<>();
	@Override public void download(String fileName, byte[] bytes) { downloads.add(new Object[] {fileName, bytes}); }
	/** what externals drew in the message box, as the page got it last (null: nothing) */
	int[] messageOverlay; int messageOverlayWidth, messageOverlayHeight; int messageOverlays;
	/** floatsPalettes as the web page does (a test sets it before the stack opens), the page's window in card coordinates
	 *  (null: the card), and what came of the floating palettes: the last list {id, left, top, width, height} each, the
	 *  pixels of each window as last sent, how many times a list came */
	boolean floats; int[] area;
	java.util.List<int[]> floated = new java.util.ArrayList<>();
	java.util.Map<Integer, int[]> floatedPixels = new java.util.HashMap<>();
	int floatedLists;
	public boolean floatsPalettes() { return floats; }
	public int[] screenArea() { return area; }
	public void floatingWindows(int[] ids, int[] rects, int[][] argb) {
		floatedLists++;
		floated.clear();
		for (int i = 0; i < ids.length; i++) {
			floated.add(new int[] {ids[i], rects[i * 4], rects[i * 4 + 1], rects[i * 4 + 2], rects[i * 4 + 3]});
			if (argb[i] != null) floatedPixels.put(ids[i], argb[i]);
		}
	}
	public void messageOverlay(int[] argb, int width, int height) { messageOverlay = argb; messageOverlayWidth = width; messageOverlayHeight = height; messageOverlays++; }
	/** a microphone for tests: a 1 kHz tone at 48 kHz, as much as real time since it opened (micOn counts the opens and closes) */
	boolean micAvailable = true; boolean micOpen; int micOns, micOffs; long micStart, micSent;
	public boolean microphoneAvailable() { return micAvailable; }
	public void microphoneOn(boolean on) { if (on) { micOpen = true; micOns++; micStart = System.nanoTime(); micSent = 0; } else { micOpen = false; micOffs++; } }
	public int microphoneRate() { return micOpen ? 48000 : 0; }
	public int microphone(short[] into) {
		if (!micOpen) return 0;
		long due = (System.nanoTime() - micStart) * 48000 / 1_000_000_000L;
		int n = (int) Math.min(into.length, due - micSent);
		for (int i = 0; i < n; i++) into[i] = (short) Math.round(12000 * Math.sin(2 * Math.PI * 1000 * (micSent + i) / 48000.0));
		micSent += Math.max(0, n);
		return Math.max(0, n);
	}
	/** the stream of sound given (PlayerHost.audio): frames in all, and the loudest sample */
	long audioFrames; int audioPeak;
	public void audio(short[] interleaved, int frames, int rate) {
		audioFrames += frames;
		for (int i = 0; i < frames * 2; i++) audioPeak = Math.max(audioPeak, Math.abs(interleaved[i]));
	}

	/** The stack opened in the player (its opening messages run). */
	static PlayerSim open(String path) throws Exception { return open(path, "en"); }
	/** The stack opened in the player in HyperZebra's language {@code lang} (the page's --lang) */
	static PlayerSim open(String path, String lang) throws Exception { return open(new PlayerSim(), path, lang); }
	/** open with a sim set up first (floats, area) */
	static PlayerSim open(PlayerSim sim, String path, String lang) throws Exception {
		sim.loop = PlayerLoop.setUp(sim, lang);
		if (sim.framePeriod > 0) sim.loop = sim.sparing();
		OStack stack = new OStack(null);
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		if (!HeadlessStacks.openPlayerStack(stack, path)) throw new java.io.IOException("cannot open " + path);
		sim.turns(20);
		return sim;
	}

	/** n turns of the loop (each sleeps as the player asks: the clock moves on). */
	void turns(int n) { for (int i = 0; i < n; i++) { long s = loop.step(); if (s > 0) sleep(s); } }

	/** A click at x,y: press, a few turns, release, a few turns. */
	void click(int x, int y) {
		mouseX = x; mouseY = y; down = true;
		events.add(new int[]{DOWN, x, y, 0, 0, 0, 1});
		turns(3);
		down = false;
		events.add(new int[]{UP, x, y, 0, 0, 0, 1});
		turns(10);
	}

	void key(int code, int ch) { events.add(new int[]{KEY_DOWN, 0, 0, mods, code, ch, 0}); turns(5); }

	public static void main(String[] a) throws Exception {
		PlayerSim sim = open(a[0]);
		ImageIO.write(sim.image, "png", new File(a[1].replace(".png", "-0.png")));
		for (int i = 2; i < a.length; i++) {
			String[] xy = a[i].split(",");
			sim.click(Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim()));
			ImageIO.write(sim.image, "png", new File(a[1].replace(".png", "-" + (i - 1) + ".png")));
			System.out.println("after click " + a[i] + ": card " + HZ.stack().curCard.id + " \"" + HZ.stack().curCard.name + "\"");
		}
		System.out.println("posts " + sim.posts + "\ndialogs " + sim.dialogs);
		System.exit(0);
	}
}
