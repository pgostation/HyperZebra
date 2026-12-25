import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's play, touch and hover on the stack's clock (CliSession.PlayHook):
 * <ul>
 * <li>inputs at their times: a key pressed and let go (its messages, as the player sends them, and held for keyHeld,
 *     actionHeld and the keysDown), the pointer moved, a click, text typed;</li>
 * <li>the pointer's messages as the player sends them (PlayerLoop.pointer): mouseLeave and mouseEnter when the part under it
 *     changes while nothing runs, mouseWithin to it with each idle. The pointer stays where it was put (HzMcp keeps it):
 *     later plays send mouseWithin to the part under it;</li>
 * <li>frames filmed at even times: a sheet of them, the frames, an animated GIF.</li>
 * </ul>
 */
final class HzMcpPlay implements CliSession.PlayHook {
	static final long FRAME = 16_666_667L;

	/** Where the pointer is on the card (HzMcp keeps it from the first hover or move on, until the stack is opened again) */
	static final class Pointer {
		int x, y;
		/** the part it is over (mouseEnter sent), or null */
		OObject within;
	}

	/** Puts a point of the card for an argument: [x, y] or an object (its centre) */
	interface Points { int[] of(Object at, String what) throws HzMcp.ToolError; }

	/** One input at its time */
	private record Input(long at, String kind, String key, int[] point, long over, String text) {}

	private final List<Input> inputs = new ArrayList<>();
	private int nextInput;
	private final CliUiHost ui;
	private Pointer pointer;
	private final java.util.function.Consumer<Pointer> placed;
	/** the move going on: from, to, start and length (nanos) */
	private int[] moveFrom, moveTo;
	private long moveStart, moveOver;
	/** the keys held now: their places in TUtil.KEYS_DOWN_QUERY (shared with the host's heldKeys) */
	private boolean[] held;
	private final java.util.Set<String> modifiersDown = new java.util.HashSet<>();
	/** what was done, for the reply */
	final List<Map<String, Object>> done = new ArrayList<>();
	final List<Map<String, Object>> pointerMessages = new ArrayList<>();
	final Map<String, Integer> within = new LinkedHashMap<>();
	int pointerDropped;
	final List<String> problems = new ArrayList<>();
	Film film;
	/** make_recording's take, or null */
	HzMcpRecorder recorder;

	/**
	 * pointer: the session's pointer (null: none placed yet; placed is told when a move or click puts one); held: the keys
	 * held all the while (null: none), shared with the host.
	 */
	HzMcpPlay(CliUiHost ui, Pointer pointer, java.util.function.Consumer<Pointer> placed, boolean[] held) {
		this.ui = ui;
		this.pointer = pointer;
		this.placed = placed;
		this.held = held;
	}

	// ------------------------------------------------------------------------------------------------ inputs

	/** play's inputs (in seconds of its clock): press (for), down, up, move (over), click, type */
	void inputs(List<Object> list, double seconds, Points points) throws HzMcp.ToolError {
		int n = 0;
		for (Object o : list) {
			n++;
			if (!(o instanceof Map)) throw new HzMcp.ToolError("inputs: item " + n + " is not an object such as {\"at\": 0.5, \"press\": \"space\"}");
			@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
			double at = m.get("at") instanceof Number v ? v.doubleValue() : m.get("at") == null ? 0 : Double.NaN;
			if (!(at >= 0) || at > seconds) throw new HzMcp.ToolError("inputs: item " + n + "'s at is a time from 0 to the play's seconds (" + seconds + ")");
			long t = Math.round(at * 1e9);
			int kinds = 0;
			for (String k : new String[] {"press", "down", "up", "move", "click", "type"}) if (m.containsKey(k)) kinds++;
			if (kinds != 1) throw new HzMcp.ToolError("inputs: item " + n + " has one of press, down, up, move, click or type");
			if (m.containsKey("press") || m.containsKey("down") || m.containsKey("up")) {
				String kind = m.containsKey("press") ? "press" : m.containsKey("down") ? "down" : "up";
				List<String> keys = keysOf(m.get(kind), n);
				double hold = m.get("for") instanceof Number v ? v.doubleValue() : 0.1;
				if (!(hold > 0) || hold > 600) throw new HzMcp.ToolError("inputs: item " + n + "'s for is the seconds the key is held (more than 0)");
				for (String k : keys) {
					if (!kind.equals("up")) inputs.add(new Input(t, "down", k, null, 0, null));
					if (kind.equals("press")) inputs.add(new Input(t + Math.round(hold * 1e9), "up", k, null, 0, null));
					if (kind.equals("up")) inputs.add(new Input(t, "up", k, null, 0, null));
				}
			} else if (m.containsKey("move")) {
				int[] to = points.of(m.get("move"), "inputs: item " + n + "'s move");
				double over = m.get("over") instanceof Number v ? v.doubleValue() : 0.25;
				if (!(over >= 0) || over > 600) throw new HzMcp.ToolError("inputs: item " + n + "'s over is the seconds the move takes (0 or more)");
				inputs.add(new Input(t, "move", null, to, Math.round(over * 1e9), null));
			} else if (m.containsKey("click")) {
				inputs.add(new Input(t, "click", null, points.of(m.get("click"), "inputs: item " + n + "'s click"), 0, null));
			} else {
				Object text = m.get("type");
				if (!(text instanceof String) || ((String) text).isEmpty()) throw new HzMcp.ToolError("inputs: item " + n + "'s type is the text typed");
				inputs.add(new Input(t, "type", null, null, 0, (String) text));
			}
		}
		// in time order, a key let go before one pressed at the same time (a press for the time of the step before it)
		inputs.sort((p, q) -> p.at != q.at ? Long.compare(p.at, q.at) : Integer.compare(order(p.kind), order(q.kind)));
	}
	private static int order(String kind) { return kind.equals("up") ? 0 : kind.equals("move") ? 1 : 2; }

	private static List<String> keysOf(Object v, int n) throws HzMcp.ToolError {
		List<String> keys = new ArrayList<>();
		if (v instanceof String s) keys.add(s);
		else if (v instanceof List<?> l) for (Object k : l) keys.add(String.valueOf(k));
		if (keys.isEmpty()) throw new HzMcp.ToolError("inputs: item " + n + " names no key");
		for (String k : keys) if (gameKey(k) < 0 && !HeadlessKeys.known(k) && !isModifier(k))
			throw new HzMcp.ToolError("inputs: item " + n + ": there is no key named " + k + " (left, right, up, down, space, return, enter, tab, escape, delete, shift, option, control, command, a … z, 0 … 9)");
		return keys;
	}

	/** The key's place among the keys held (TUtil.KEYS_DOWN_CODES), or -1 */
	static int gameKey(String k) {
		try { return GameInput.key("keyHeld", new String[] {k}); } catch (xTalkException e) { return -1; }
	}
	private static boolean isModifier(String k) { return k.matches("(?i)shift|option|control|command|cmd"); }

	/** A pointer moved to a point over some seconds from where it is (hover): the input of a move at 0 */
	void moveAtStart(int[] to, double over) { inputs.add(0, new Input(0, "move", null, to, Math.round(over * 1e9), null)); }

	// ------------------------------------------------------------------------------------------------ the hook

	@Override public void at(long played) {
		while (nextInput < inputs.size() && inputs.get(nextInput).at <= played) {
			Input in = inputs.get(nextInput++);
			try { act(in, played); }
			catch (xTalkException | RuntimeException e) { problems.add(ms(played) + " ms: " + in.kind + ": " + e.getMessage()); }
		}
		if (moveTo != null) {
			double f = moveOver <= 0 ? 1 : Math.min(1, (played - moveStart) / (double) moveOver);
			pointer.x = (int) Math.round(moveFrom[0] + (moveTo[0] - moveFrom[0]) * f);
			pointer.y = (int) Math.round(moveFrom[1] + (moveTo[1] - moveFrom[1]) * f);
			if (f >= 1) moveTo = null;
			HeadlessPointer.pointerAt(pointer.x, pointer.y);
		}
		track(played);
		if (film != null) film.at(played);
		if (recorder != null) recorder.at(played);
	}

	@Override public long next(long played) {
		long n = -1;
		if (nextInput < inputs.size()) n = inputs.get(nextInput).at;
		if (moveTo != null) n = n < 0 ? played + FRAME : Math.min(n, played + FRAME);
		if (film != null) { long f = film.next(); if (f >= 0) n = n < 0 ? f : Math.min(n, f); }
		if (recorder != null) { long f = recorder.next(); if (f >= 0) n = n < 0 ? f : Math.min(n, f); }
		return n;
	}

	@Override public void idle() {
		Pointer p = pointer;
		if (p == null || p.within == null) return;
		OStack st = HZ.stack();
		if (st == null || !onCard(p.within, st.curCard)) return;
		TTalk.CallMessage("mouseWithin", "", p.within, true, false);
		within.merge(named(p.within), 1, Integer::sum);
	}

	@Override public void end(long played) {
		if (film != null) film.end(played);
		if (recorder != null) recorder.end(played);
	}

	/** After the play: the modifier keys an input left down are up again */
	void release() {
		for (String k : modifiersDown) HeadlessProps.set(k + "key", "up");
		modifiersDown.clear();
	}

	/** what an input does at its time */
	private void act(Input in, long played) throws xTalkException {
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("atMs", ms(played));
		switch (in.kind) {
			case "down": case "up": {
				boolean down = in.kind.equals("down");
				d.put(in.kind, in.key);
				int g = gameKey(in.key);
				if (g >= 0) {
					if (held == null) { held = new boolean[TUtil.KEYS_DOWN_CODES.length]; ui.heldKeys = held; }
					if (g < held.length) held[g] = down;
				}
				if (isModifier(in.key)) {
					String name = in.key.toLowerCase(Locale.ROOT).replace("cmd", "command");
					if (down) modifiersDown.add(name); else modifiersDown.remove(name);
					HeadlessProps.set(name + "key", down ? "down" : "up");
				} else if (down && HeadlessKeys.known(in.key)) {
					HeadlessKeys.press(in.key, modifiersDown.contains("command"), modifiersDown.contains("control"),
						modifiersDown.contains("option"), modifiersDown.contains("shift"));
				}
				break;
			}
			case "type": {
				d.put("type", in.text);
				for (int i = 0; i < in.text.length(); i = in.text.offsetByCodePoints(i, 1))
					HeadlessKeys.press(in.text.substring(i, in.text.offsetByCodePoints(i, 1)), false, false, false, false);
				break;
			}
			case "move": {
				d.put("move", List.of(in.point[0], in.point[1]));
				if (pointer == null) {
					// (no pointer on the card yet: it starts where it goes)
					pointer = new Pointer();
					pointer.x = in.point[0];
					pointer.y = in.point[1];
					placed.accept(pointer);
				}
				moveFrom = new int[] {pointer.x, pointer.y};
				moveTo = in.point;
				moveStart = played;
				moveOver = in.over;
				break;
			}
			case "click": {
				d.put("click", List.of(in.point[0], in.point[1]));
				if (pointer == null) { pointer = new Pointer(); placed.accept(pointer); }
				moveTo = null;
				pointer.x = in.point[0];
				pointer.y = in.point[1];
				HeadlessPointer.pointerAt(pointer.x, pointer.y);
				track(played);
				TalkPump.drain(1000); // (its mouseEnter before the click, as a real pointer gets there first)
				HeadlessPointer.click(in.point[0], in.point[1]);
				break;
			}
			default: break;
		}
		if (done.size() < 200) done.add(d);
	}

	/** mouseLeave and mouseEnter when the part under the pointer changed, while nothing runs (PlayerLoop.pointer) */
	void track(long played) {
		Pointer p = pointer;
		if (p == null) return;
		OStack st = HZ.stack();
		if (st == null || st.curCard == null || !TTalk.messageList.isEmpty()) return;
		boolean[] absorbed = {false};
		OObject part = p.x < 0 || p.y < 0 || p.x >= st.width || p.y >= st.height ? null : HeadlessPointer.partAt(p.x, p.y, absorbed);
		if (absorbed[0] || part instanceof OCardBase) part = null;
		if (part == p.within) return;
		OObject left = p.within;
		p.within = part;
		if (left != null && onCard(left, st.curCard)) { TTalk.CallMessage("mouseLeave", left); note(played, "mouseLeave", left); }
		if (part != null) { TTalk.CallMessage("mouseEnter", part); note(played, "mouseEnter", part); }
	}

	private void note(long played, String message, OObject to) {
		if (pointerMessages.size() >= 100) { pointerDropped++; return; }
		pointerMessages.add(LspJson.obj("atMs", ms(played), "message", message, "to", named(to)));
	}

	/** whether a part is still on the card (its own or its background's, or in them) */
	static boolean onCard(OObject o, OCard cd) {
		if (cd == null) return false;
		for (int i = 0; o != null && i < 8; i++) {
			if (o == cd || o == cd.bg) return true;
			o = o.parent;
		}
		return false;
	}

	static long ms(long nanos) { return Math.round(nanos / 1e6); }

	/** The reply's account of the inputs and the pointer */
	void report(Map<String, Object> m) {
		if (!done.isEmpty()) m.put("inputsDone", done);
		if (nextInput < inputs.size()) m.put("inputsNotDone", inputs.size() - nextInput);
		if (!problems.isEmpty()) m.put("inputProblems", problems);
		Pointer p = pointer;
		if (p != null) {
			Map<String, Object> pm = new LinkedHashMap<>();
			pm.put("at", List.of(p.x, p.y));
			OStack st = HZ.stack();
			pm.put("over", p.within != null && st != null && onCard(p.within, st.curCard) ? named(p.within)
				: st != null && p.x >= 0 && p.y >= 0 && p.x < st.width && p.y < st.height ? "card" : "off the card");
			if (!pointerMessages.isEmpty()) pm.put("messages", pointerMessages);
			if (pointerDropped > 0) pm.put("messagesLeftOut", pointerDropped);
			if (!within.isEmpty()) pm.put("mouseWithin", within);
			m.put("pointer", pm);
		}
	}

	// ------------------------------------------------------------------------------------------------ the film

	/** A card picture at its time */
	record Frame(long ms, String card, BufferedImage image) {}

	/** Frames filmed at even times of the play (and its end) */
	static final class Film {
		final long every;
		final int max, scale;
		final List<Frame> frames = new ArrayList<>();
		private long nextAt;
		private final java.util.function.IntFunction<BufferedImage> shot;

		/** shot: the card now at a scale; every: nanos between frames */
		Film(long every, int max, int scale, java.util.function.IntFunction<BufferedImage> shot) {
			this.every = Math.max(FRAME, every);
			this.max = max;
			this.scale = scale;
			this.shot = shot;
		}

		long next() { return frames.size() >= max ? -1 : nextAt; }

		void at(long played) {
			if (frames.size() < max && played >= nextAt) {
				take(played);
				nextAt = (played / every + 1) * every;
			}
		}

		/** the last frame at the end, unless one was filmed then or close to it */
		void end(long played) {
			if (frames.isEmpty() || frames.size() < max && ms(played) - frames.get(frames.size() - 1).ms >= ms(every) / 2) take(played);
		}

		void take(long played) {
			OStack st = HZ.stack();
			BufferedImage img = shot.apply(scale);
			if (img != null) frames.add(new Frame(ms(played), st == null || st.curCard == null ? "" : HzMcp.key(st.curCard), img));
		}
	}

	/** film's arguments: every (seconds), max, scale; defaults spread max frames over the seconds */
	static Film film(Map<String, Object> f, double seconds, java.util.function.IntFunction<BufferedImage> shot) throws HzMcp.ToolError {
		int max = f.get("max") instanceof Number n ? n.intValue() : 12;
		if (max < 1 || max > 60) throw new HzMcp.ToolError("film: max is 1 to 60 frames (default 12)");
		double every = f.get("every") instanceof Number n ? n.doubleValue() : max <= 1 ? seconds : seconds / (max - 1);
		if (!(every > 0)) throw new HzMcp.ToolError("film: every is the seconds between frames (more than 0)");
		int scale = f.get("scale") instanceof Number n ? n.intValue() : 1;
		if (scale < 1 || scale > 2) throw new HzMcp.ToolError("film: scale is 1 or 2");
		String as = f.get("as") == null ? "sheet" : String.valueOf(f.get("as"));
		if (!as.equals("sheet") && !as.equals("frames")) throw new HzMcp.ToolError("film: as is sheet (one picture of the frames) or frames (a picture each)");
		return new Film(Math.round(every * 1e9), max, scale, shot);
	}

	/** film's argument: true (the defaults) or an object; null when there is none */
	@SuppressWarnings("unchecked")
	static Map<String, Object> filmArgs(Map<String, Object> a) throws HzMcp.ToolError {
		Object f = a.get("film");
		if (f == null || Boolean.FALSE.equals(f)) return null;
		if (Boolean.TRUE.equals(f)) return new LinkedHashMap<>();
		if (f instanceof Map) return (Map<String, Object>) f;
		throw new HzMcp.ToolError("film: true, or {every, max, scale, as, gif}");
	}

	/**
	 * The film into the reply: the frames' times and cards into m, an animated GIF of them written to gif (a new file:
	 * relative, beside the stack); the pictures to add: one sheet of them (as "sheet") or each frame (as "frames").
	 */
	static List<byte[]> filmReply(Map<String, Object> m, Film film, Map<String, Object> f, File stackFolder) throws HzMcp.ToolError {
		List<byte[]> images = new ArrayList<>();
		if (film == null) return images;
		List<Map<String, Object>> list = new ArrayList<>();
		for (Frame fr : film.frames) list.add(LspJson.obj("atMs", fr.ms, "card", fr.card));
		m.put("film", list);
		Object gif = f.get("gif");
		if (gif instanceof String path && !path.isBlank()) {
			File out = new File(path);
			if (!out.isAbsolute()) {
				if (stackFolder == null) throw new HzMcp.ToolError("film: gif needs a whole path here");
				out = new File(stackFolder, path);
			}
			if (!out.getName().toLowerCase(Locale.ROOT).endsWith(".gif")) throw new HzMcp.ToolError("film: gif is a .gif file");
			if (out.exists()) throw new HzMcp.ToolError("film: " + out + " is there already: nothing is written over");
			try { writeGif(film.frames, out); } catch (IOException e) { throw new HzMcp.ToolError("film: the GIF could not be written: " + e.getMessage()); }
			m.put("gif", out.getAbsolutePath());
		}
		if ("frames".equals(f.get("as"))) for (Frame fr : film.frames) images.add(png(fr.image));
		else if (!film.frames.isEmpty()) images.add(png(sheet(film.frames)));
		return images;
	}

	static byte[] png(BufferedImage img) throws HzMcp.ToolError {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try { javax.imageio.ImageIO.write(img, "png", out); } catch (IOException e) { throw new HzMcp.ToolError("Could not make the PNG: " + e.getMessage()); }
		return out.toByteArray();
	}

	/** The frames side by side in rows (at most 4 a row, at most 1568 points wide), each with its time over it */
	static BufferedImage sheet(List<Frame> frames) {
		int n = frames.size();
		int cols = Math.min(4, Math.max(1, (int) Math.ceil(Math.sqrt(n))));
		int rows = (n + cols - 1) / cols;
		int fw = frames.get(0).image.getWidth(), fh = frames.get(0).image.getHeight();
		int gap = 6, label = 16;
		double fit = Math.min(1.0, (1568.0 - gap * (cols + 1)) / (cols * (double) fw));
		int cw = Math.max(1, (int) Math.floor(fw * fit)), ch = Math.max(1, (int) Math.floor(fh * fit));
		BufferedImage sheet = new BufferedImage(gap + cols * (cw + gap), gap + rows * (ch + label + gap), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = sheet.createGraphics();
		g.setColor(new Color(40, 40, 44));
		g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
		String card = null;
		for (int i = 0; i < n; i++) {
			Frame fr = frames.get(i);
			int x = gap + (i % cols) * (cw + gap), y = gap + (i / cols) * (ch + label + gap);
			String text = String.format(Locale.ROOT, "%.2f s", fr.ms / 1000.0) + (fr.card.equals(card) ? "" : "  " + fr.card);
			card = fr.card;
			g.setColor(new Color(225, 225, 230));
			g.drawString(text, x + 2, y + 12);
			g.drawImage(fr.image, x, y + label, cw, ch, null);
			g.setColor(new Color(90, 90, 96));
			g.drawRect(x - 1, y + label - 1, cw + 1, ch + 1);
		}
		g.dispose();
		return sheet;
	}

	/** The frames as an animated GIF, each shown until the next (the last for the time between frames), played round */
	static void writeGif(List<Frame> frames, File out) throws IOException {
		if (frames.isEmpty()) throw new IOException("no frames");
		int w = frames.get(0).image.getWidth(), h = frames.get(0).image.getHeight();
		File tmp = new File(out.getParentFile(), out.getName() + ".part");
		try (java.io.OutputStream o = new java.io.BufferedOutputStream(new java.io.FileOutputStream(tmp))) {
			GifWriter gw = new GifWriter(o, w, h, 0);
			long first = frames.get(0).ms, last = first;
			for (Frame fr : frames) {
				BufferedImage img = fr.image;
				if (img.getWidth() != w || img.getHeight() != h) continue;
				gw.frame(img.getRGB(0, 0, w, h, null, 0, w), (fr.ms - first) * 1000);
				last = fr.ms;
			}
			long step = frames.size() > 1 ? (frames.get(frames.size() - 1).ms - first) / (frames.size() - 1) : 100;
			gw.finish((last - first + Math.max(20, step)) * 1000);
		}
		java.nio.file.Files.move(tmp.toPath(), out.toPath());
	}

	/** The card as hz mcp draws it (screenshot), at a scale */
	static BufferedImage render(OStack stack, int scale) {
		int w = Math.max(1, stack.width), h = Math.max(1, stack.height);
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		SwingMediaGfx g = new SwingMediaGfx(img);
		try { CardRenderer.screen(g, stack); } finally { g.dispose(); }
		if (scale > 1) {
			BufferedImage big = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g2 = big.createGraphics();
			g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			g2.drawImage(img, 0, 0, w * scale, h * scale, null);
			g2.dispose();
			img = big;
		}
		return img;
	}

	/** An object's key, or what it is when it has none (one made by spawn) */
	static String named(OObject o) { String k = HzMcp.key(o); return k != null ? k : "spawned " + CliSession.describe(o); }
}
