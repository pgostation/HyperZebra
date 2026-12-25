/**
 * The host of a classic program run alone in the player (ClassicPlayer: the Web export of an application). The page's
 * canvas is the Mac's screen: the menu bar, the desktop and the program's windows, drawn here from what the Window Manager
 * tells the host of each (its place, its pixels in the VM's memory, shown or hidden, its order), as PlayerVmHost draws an
 * external's windows over the card. The player's input goes to the VM as the desktop's frames pass it: a press in a window's
 * content is a host click (postMouse), its title bar drags it (postWindowMoved when let go), its close box is postGoAway, its
 * zoom box postZoom and its size box postWindowResized; a press in the menu bar is the program's mouse-down there, and its
 * MenuSelect opens the menus here (ClassicMenus), as its PopUpMenuSelect does pop-ups; keys go to the program (postKey).
 * Screen coordinates are global coordinates: the canvas starts at (0, 0).
 */
final class ClassicVmHost extends NoWindowsVmHost {
	static final int MENU_BAR = 20, TITLE_BAR = 18;
	private final ClassicPlayer player;

	ClassicVmHost(VmHostListener listener, M68kMemory memory, String name, boolean headless, boolean external, ClassicPlayer player) {
		super(listener, memory, name, headless, external);
		this.player = player;
		menuTracking = new ClassicMenus(this, player);
		player.attach(this);
		screenWrites = new ScreenWrites68k(memory, new ScreenWrites68k.Owner() {
			public QuickDraw68k screenSource() { return ClassicVmHost.this.screenSource(); }
			public int[] devicePalette(int depth, int[] reuse) { return ClassicVmHost.this.devicePalette(depth, reuse); }
			public java.util.List<Shown> surfacesFrontToBack() { java.util.List<Shown> l = new java.util.ArrayList<Shown>(order); java.util.Collections.reverse(l); return l; }
		});
	}

	// ---- the screen memory (programs that write it themselves: games, HyperCard's visual effects), as MacAppHost keeps it

	/** The windows' buffers and the device PixMap in step (ScreenWrites68k, the desktop's own bookkeeping) */
	private final ScreenWrites68k screenWrites;
	private volatile QuickDraw68k screenSource;
	/** The QuickDraw whose main device a program writes itself (or the one the screen was written through) */
	private QuickDraw68k screenSource() { QuickDraw68k s = screenSource; return s != null ? s : memory.deviceWritten() ? quickDraw : null; }
	@Override public void directScreenAccess(QuickDraw68k quickDraw) { screenSource = quickDraw; }
	/** The extensions' INIT icons are not the program's own screen drawing (MacAppHost.extensionsLoaded) */
	@Override public void extensionsLoaded() { memory.forgetAllDeviceWrites(); memory.resetDeviceWritten(); }
	@Override public boolean extensionsDone() { return true; }
	@Override public boolean adoptDeviceWrites(int record) { Shown w = shown(record); return w != null && adopt(w); }
	@Override public boolean adoptDeviceWrites() {
		if (!memory.deviceWritten()) return false;
		boolean any = false;
		for (int i = order.size() - 1; i >= 0; i--) if (adopt(order.get(i))) any = true;
		return any;
	}
	private boolean adopt(Shown w) { return !w.ignoresDeviceWrites && w.visible && w.imageBase > 0 && memory.deviceWritten() && screenWrites.adopt(w); }
	@Override public void setIgnoresDeviceWrites(int record, boolean ignore) { Shown w = shown(record); if (w != null) w.ignoresDeviceWrites = ignore; }
	@Override public void publishWindowDrawing() { if (memory.deviceWritten()) screenWrites.publish(); }
	/** The CPU's scheduler poll: a program that never waits (a game's loop) still gets its input, its frames and its sound */
	@Override public void schedulerPoll() { player.pumpIfDue(); }
	/** Command-period on the page: the program's own Cmd-. (Cancel), not a stop (the page's Stop ends the worker) */
	void commandPeriod() { listener.postKey(3, 47, '.', 0x0100); listener.postKey(4, 47, '.', 0x0100); }

	/** The screen memory as last drawn: the device's serial it was read at, the frame, colour table and forgotten writes it had */
	private HzImage device; private long deviceShown = -1; private int deviceForgetsSeen = -1;
	private int[] deviceFrame, deviceClut;
	/** The main device's pixels, where the program wrote the screen itself (null: it never did); canvas: in the canvas's byte
	 *  order (Gfx.canvasOrder). Only the rows written since are read again (the memory's chunk serials), and the picture is told
	 *  which rows changed, so the page copies only those */
	private HzImage deviceImage(int width, int height, boolean canvas) {
		if (!memory.deviceWritten()) return null;
		QuickDraw68k qd = screenSource(); if (qd == null) return null;
		int[] f;
		try { f = qd.mainDeviceFrame(); } catch (M68kCpuException e) { return null; }
		if (f == null || f[0] <= 0) return null;
		long serial = memory.deviceSerial();
		int forgets = memory.deviceForgets();
		int w = Math.min(width, f[5] - f[3]), h = Math.min(height, f[6] - f[4]);
		if (w <= 0 || h <= 0) return null;
		int[] clut = f[2] <= 8 ? devicePalette(f[2]) : null;
		boolean same = device != null && device.width == w && device.height == h && device.canvasOrder == canvas && forgets == deviceForgetsSeen
			&& java.util.Arrays.equals(f, deviceFrame) && java.util.Arrays.equals(clut, deviceClut);
		if (same && serial == deviceShown) return device;
		byte[] raw = memory.raw();
		if ((long) f[0] + (long) f[1] * h > raw.length) return null;
		if (device == null || device.width != w || device.height != h) device = new HzImage(w, h);
		device.canvasOrder = canvas;
		int[] table = clut == null ? null : canvas ? canvasTable(clut) : clut, px = device.argb;
		// only the bytes the program wrote (the memory's device write bits): the desktop shows elsewhere, as the INITs' and the
		// Window Manager's own drawing there is not the program's (the bits of bytes adopted into a window are cleared: the window shows them)
		long[] bits = memory.deviceWriteBits(); int start = memory.deviceStart(), depth = f[2], rowLength = rowLength(w, depth);
		Runs runs = same ? this.runs.reset() : null;
		for (int y = 0; y < h; y++) {
			int row = f[0] + y * f[1];
			if (same && memory.chunkSerial(row, rowLength) <= deviceShown) continue;
			int i = y * w;
			if (canvas) Pixels68k.readPixelsCanvas(raw, row, depth, table, w, px, i); else Pixels68k.readPixels(raw, row, depth, table, w, px, i);
			for (int x = 0; x < w; x++, i++) {
				int o = (depth < 8 ? row + (x * depth >>> 3) : row + x * (depth >>> 3)) - start;
				boolean written = bits != null && o >= 0 && (o >>> 6) < bits.length && (bits[o >>> 6] & (1L << (o & 63))) != 0;
				px[i] = written ? px[i] | 0xFF000000 : 0;
			}
			if (runs != null) runs.add(y);
		}
		if (runs == null) device.repainted(); else runs.repaint(device);
		if (VERIFY_ROWS && same) verifyRows("device", raw, f[0], f[1], depth, table, w, h, px, canvas, bits, start);
		deviceShown = serial; deviceForgetsSeen = forgets; deviceFrame = f.clone(); deviceClut = clut == null ? null : clut.clone();
		return device;
	}
	/** -Dhz.classic.verifyrows=true (?prop= on the page): each picture read only in its changed rows is compared with all of it
	 *  read again; differences are printed (a write the memory's chunk serials missed) */
	private static final boolean VERIFY_ROWS = Boolean.getBoolean("hz.classic.verifyrows");
	private int verifyReports;
	private void verifyRows(String what, byte[] raw, int base, int rowBytes, int depth, int[] table, int w, int h, int[] px, boolean canvas, long[] bits, int start) {
		int[] row = new int[w]; int bad = 0, firstBad = -1;
		for (int y = 0; y < h; y++) {
			int at = base + y * rowBytes;
			if (canvas) Pixels68k.readPixelsCanvas(raw, at, depth, table, w, row, 0); else { Pixels68k.readPixels(raw, at, depth, table, w, row, 0); for (int x = 0; x < w; x++) row[x] |= 0xFF000000; }
			for (int x = 0; x < w; x++) {
				int v = row[x];
				if (start != 0 || bits != null) { int o = (depth < 8 ? at + (x * depth >>> 3) : at + x * (depth >>> 3)) - start;
					if (!(bits != null && o >= 0 && (o >>> 6) < bits.length && (bits[o >>> 6] & (1L << (o & 63))) != 0)) v = 0; }
				if (v != px[y * w + x]) { bad++; if (firstBad < 0) firstBad = y; }
			}
		}
		if (bad > 0 && verifyReports++ < 20) System.err.println("[classic] " + what + " read by rows differs from a whole read: " + bad + " pixels, first in row " + firstBad);
		else if (bad == 0 && verifyReports == 0) { verifyReports = -1; System.err.println("[classic] " + what + " read by rows: same as a whole read"); }
	}
	/** Bytes of a row of width pixels at depth */
	private static int rowLength(int width, int depth) { return depth >= 8 ? width * (depth >>> 3) : (width * depth + 7) >>> 3; }
	/** A colour table in the canvas's byte order (Pixels68k.canvasOrder) */
	private int[] canvasClut = new int[0];
	private int[] canvasTable(int[] clut) {
		if (canvasClut.length != clut.length) canvasClut = new int[clut.length];
		for (int i = 0; i < clut.length; i++) canvasClut[i] = Pixels68k.canvasOrder(clut[i]);
		return canvasClut;
	}
	/** The rows read again, as runs: the regions HzImage.repainted takes (all of the rows from the first to the last past a few) */
	private static final class Runs {
		final int[] regions = new int[4 * 16];
		int count, first = -1, last = -1, width;
		Runs reset() { count = 0; first = last = -1; return this; }
		void add(int y) {
			if (first < 0) first = y;
			if (count == Integer.MAX_VALUE) {}
			else if (count > 0 && regions[4 * (count - 1) + 1] + regions[4 * (count - 1) + 3] == y) regions[4 * (count - 1) + 3]++;
			else if (count < 16) { regions[4 * count] = 0; regions[4 * count + 1] = y; regions[4 * count + 3] = 1; count++; }
			else count = Integer.MAX_VALUE; // (too many: one region from the first to the last)
			last = y;
		}
		/** Tells the picture: nothing (no row changed), these rows, or (too many runs) the span of them */
		void repaint(HzImage img) {
			if (first < 0) return;
			if (count == Integer.MAX_VALUE) { img.repainted(new int[] {0, first, img.width, last - first + 1}, 1); return; }
			int[] r = java.util.Arrays.copyOf(regions, 4 * count);
			for (int k = 0; k < count; k++) r[4 * k + 2] = img.width;
			img.repainted(r, count);
		}
	}
	private final Runs runs = new Runs();

	// ---- the input, as the program polls it

	/** A press the program has not seen the button down for yet: a tap shorter than one pass of a loop polling Button() (a
	 *  touchpad's tap, a quick click) still reads as down once, as a real button held for the length of a click would; for a
	 *  click's length only (a program that takes its clicks as events never asks, and a later Button() must not see it) */
	private volatile boolean pressUnseen;
	private volatile long pressedAt;
	private static final long CLICK_NANOS = 150_000_000L;
	@Override public boolean isMouseDown() {
		if (player.host.mouseIsDown()) { pressUnseen = false; return true; }
		if (pressUnseen) { pressUnseen = false; return player.host.nanoTime() - pressedAt < CLICK_NANOS; }
		return false;
	}
	@Override public java.awt.Point mouseLocation() { return place(player.host.mouseX(), player.host.mouseY()); }

	// ---- a program that puts the pointer somewhere (RawMouse and the cursor task, CursorDeviceMove) or reads its movement

	/** Added to the page's pointer, which a page cannot move: the place a program gave it and where the page's was then */
	private int warpH, warpV, warpFromX, warpFromY;
	private boolean warped;
	/** Mouse look: the cursor is hidden and the program keeps putting the pointer back (Marathon, Wolfenstein 3D) or asks for the hand's
	 *  movement (InputSprocket, a routine on the ADB mouse). The page then locks the pointer (mouseLook): its place goes on past the
	 *  screen's edges, and {@link #place} keeps it on the screen */
	private boolean looking;
	private int warps;
	private long lastWarp, handAsked;
	private static final long LOOK_NANOS = 2_000_000_000L, TURN_NANOS = 250_000_000L;
	@Override public void warpMouse(int h, int v) {
		int x = player.host.mouseX(), y = player.host.mouseY();
		warpH = h - x; warpV = v - y; warpFromX = x; warpFromY = y; warped = true;
		long now = player.host.nanoTime();
		warps = now - lastWarp < LOOK_NANOS ? warps + 1 : 1; lastWarp = now;
	}
	/** The page's point as the program's */
	java.awt.Point place(int x, int y) {
		if (!warped && !looking) return new java.awt.Point(x, y);
		if (!cursorHidden && !looking) { // the cursor is the page's, at its own place: the program's holds until the hand moves it
			if (x == warpFromX && y == warpFromY) return new java.awt.Point(x + warpH, y + warpV);
			warped = false; warpH = warpV = 0;
			return new java.awt.Point(x, y);
		}
		int h = x + warpH, v = y + warpV, right = player.width - 1, bottom = player.height - 1;
		// at the screen's edge the pointer stops, and comes back at once when the hand does
		if (h < 0) { warpH -= h; h = 0; } else if (h > right) { warpH -= h - right; h = right; }
		if (v < 0) { warpV -= v; v = 0; } else if (v > bottom) { warpV -= v - bottom; v = bottom; }
		return new java.awt.Point(h, v);
	}
	@Override public java.awt.Point rawPointerLocation() { handAsked = player.host.nanoTime(); return new java.awt.Point(player.host.mouseX(), player.host.mouseY()); }
	@Override public java.awt.Point handPointer() { return rawPointerLocation(); }
	/** Whether the page should lock the pointer now (each pump) */
	void look(long now) {
		if (now - cursorTurned < TURN_NANOS) return; // (a program that hides the cursor only while it draws)
		boolean want = cursorHidden && (warps >= 3 && now - lastWarp < LOOK_NANOS || handAsked != 0 && now - handAsked < LOOK_NANOS);
		if (want == looking) return;
		looking = want;
		player.host.post("mouseLook", want ? "on" : "");
	}
	@Override public int modifiers() { return KeyCodes68k.macModifiers(player.host.modifiers(), player.host.mouseIsDown()); }
	@Override public boolean capsLocked() { return (player.host.modifiers() & PlayerHost.CAPS_LOCK) != 0; }
	@Override public boolean isKeyDown(int keyCode) {
		int[] k = PlayerInput.heldKeys();
		for (int i = 0; i < k.length; i += 2) if (KeyCodes68k.macKeyCodeOfDom(k[i], k[i + 1]) == keyCode) return true;
		return false;
	}
	/** A 16-byte KeyMap (bit n of byte n/8 = key code n), as MacAppHost fills it. */
	@Override public void keyMap(byte[] map) {
		int[] k = PlayerInput.heldKeys();
		for (int i = 0; i < k.length; i += 2) { int c = KeyCodes68k.macKeyCodeOfDom(k[i], k[i + 1]); if (c >= 0 && c < 128) map[c >>> 3] |= (byte) (1 << (c & 7)); }
	}
	/** WaitNextEvent/GetNextEvent and the Toolbox's polls: the input that came goes to the VM, the screen is shown when a frame is due */
	@Override public void eventCall() { player.pump(); }
	@Override public void mousePoll() { player.pumpIfDue(); } // (a loop polling Button() calls it thousands of times a second)
	@Override public void programWaiting() { player.pumpIfDue(); }

	// ---- the windows

	/** A window as the Window Manager gave it to the host: content rectangle (global: contentLeft/Top), pixels (imageBase...), state */
	static final class Shown extends ScreenWrites68k.Surface {
		final int record, procId; boolean custom, goAway, windoid, floating, resizable; String title;
		/** The variant the program's own frame calls switched to (-1: the window's: HyperCard's hide titleBar) */
		int variant = -1;
		/** A frame that is no rectangle: its shape from the frame's top left, and the columns of each row in it (null: all) */
		QdRegion region; int[][] spans;
		/** The frame in true colours over the buffer, which has the screen's depth (null: none) */
		HzImage overlay;
		long serial = -1; HzImage image;
		/** The buffer and colour table the picture was read from */
		int imageBaseSeen, imageRowBytesSeen, imageDepthSeen; int[] clutSeen;
		Shown(int record, int procId, boolean custom) { this.record = record; this.procId = procId; this.custom = custom; }
		@Override public int record() { return record; }
	}
	/** Back to front */
	final java.util.ArrayList<Shown> order = new java.util.ArrayList<Shown>();
	private Shown shown(int record) { for (Shown w : order) if (w.record == record) return w; return null; }
	/** Something the screen shows changed (a window made, moved, hidden; the menu bar) */
	private boolean changed = true;
	/** The whole screen again at the next frame (the launcher's, when the program it ran has ended) */
	void repaint() { changed = true; }
	boolean takeChanged() {
		lookAtMenuBar();
		boolean c = changed; changed = false;
		if (c) return true;
		if (memory.deviceWritten() && memory.deviceSerial() != deviceShown) return true;
		for (Shown w : order) if (w.visible && w.imageBase > 0 && w.imageRowBytes > 0 && memory.chunkSerial(w.imageBase, w.imageRowBytes * w.imageHeight) != w.serial) return true;
		return paletteChanged();
	}
	/** Whether an indexed window was painted with other colours than the screen's table holds now: a palette animation (SetEntries,
	 *  AnimateEntry) writes no window's pixels */
	private boolean paletteChanged() {
		int[] table = null; int depth = 0;
		for (Shown w : order) {
			if (!w.visible || w.imageBase <= 0 || w.imageDepth > 8 || w.clutSeen == null) continue;
			if (w.imageDepth != depth) { depth = w.imageDepth; table = paletteNow = devicePalette(depth, paletteNow); }
			if (!java.util.Arrays.equals(table, w.clutSeen)) return true;
		}
		return false;
	}
	private int[] paletteNow;

	private VmWindow made(VmWindow made, int record, int left, int top, int width, int height, String title, int procId, boolean visible, boolean goAway, int base, int rowBytes, int depth, boolean custom) {
		Shown old = shown(record); if (old != null) forget(old);
		Shown w = new Shown(record, procId, custom);
		w.goAway = goAway; w.contentLeft = left; w.contentTop = top; w.title = title; w.visible = visible;
		if (visible) w.shownSerial = memory.writeSerial();
		pixels(w, width, height, base, rowBytes, depth);
		raise(w);
		changed = true;
		frontActive();
		return made;
	}
	private void pixels(Shown w, int width, int height, int base, int rowBytes, int depth) {
		if (w.imageBase > 0 && w.imageRowBytes > 0) memory.untrackBuffer(w.imageBase, w.imageRowBytes * w.imageHeight);
		w.imageWidth = width; w.imageHeight = height; w.imageBase = base; w.imageRowBytes = rowBytes; w.imageDepth = depth; w.serial = -1;
		if (base > 0 && rowBytes > 0 && height > 0) memory.trackBuffer(base, rowBytes * height);
	}
	private void forget(Shown w) {
		if (w.imageBase > 0 && w.imageRowBytes > 0) memory.untrackBuffer(w.imageBase, w.imageRowBytes * w.imageHeight);
		order.remove(w);
		if (active == w) active = null;
		frontActive();
		if (dragged == w) dragged = null;
		if (closing == w) closing = null;
		if (zooming == w) zooming = null;
		if (growing == w) { growing = null; outline = null; }
		changed = true;
	}
	@Override public VmWindow createWindow(int record, int left, int top, int width, int height, String title, int procId, boolean visible, boolean goAway, int pixelBase, int rowBytes, int depth) {
		return made(super.createWindow(record, left, top, width, height, title, procId, visible, goAway, pixelBase, rowBytes, depth), record, left, top, width, height, title, procId, visible, goAway, pixelBase, rowBytes, depth, false);
	}
	@Override public VmWindow createWindow(int record, int left, int top, int width, int height, String title, int procId, boolean visible, boolean goAway, int pixelBase, int rowBytes, int depth, boolean customFrame) {
		return made(super.createWindow(record, left, top, width, height, title, procId, visible, goAway, pixelBase, rowBytes, depth, customFrame), record, left, top, width, height, title, procId, visible, goAway, pixelBase, rowBytes, depth, customFrame);
	}
	@Override public void disposeWindow(int record) { super.disposeWindow(record); Shown w = shown(record); if (w != null) forget(w); }
	@Override public void showWindow(int record) { Shown w = shown(record); if (w != null && !w.visible) { w.visible = true; w.shownSerial = memory.writeSerial(); changed = true; frontActive(); } }
	@Override public void hideWindow(int record) { Shown w = shown(record); if (w != null && w.visible) { w.visible = false; changed = true; frontActive(); } }
	private void moved(int record, int left, int top) { Shown w = shown(record); if (w != null && (w.contentLeft != left || w.contentTop != top)) { w.contentLeft = left; w.contentTop = top; changed = true; } }
	@Override public void moveWindow(int record, int left, int top) { moved(record, left, top); }
	@Override public void moveWindow(int record, int left, int top, boolean byUser) { moved(record, left, top); }
	@Override public void moveWindow(int record, int left, int top, boolean byUser, int dispX, int dispY) { moved(record, left, top); }
	@Override public void moveFrame(int record, int left, int top) { moved(record, left, top); }
	@Override public void resizeWindow(int record, int width, int height, int pixelBase, int rowBytes, int depth) { Shown w = shown(record); if (w != null) { pixels(w, width, height, pixelBase, rowBytes, depth); changed = true; } }
	@Override public void setTitle(int record, String title) { Shown w = shown(record); if (w != null) { w.title = title; changed = true; } }
	@Override public void setWindoid(int record) { Shown w = shown(record); if (w != null) { w.windoid = true; changed = true; } }
	/** The window shown from now on in the frame its definition draws (a window made hidden takes a scheme's, or the program's
	 *  own, when it is shown: WindowManager68k.show): its buffer is the frame's */
	@Override public void setCustomFrame(int record) { Shown w = shown(record); if (w != null) { w.custom = true; changed = true; } }
	@Override public void setWindowVariant(int record, int kind) { Shown w = shown(record); if (w != null) { w.variant = kind; changed = true; } }
	@Override public void setWindowResizable(int record, boolean resizable) { Shown w = shown(record); if (w != null) w.resizable = resizable; }
	/** A floating window (Carbon's classes, system windows) stays in front of the others */
	@Override public void setFloatingLayer(int record) { Shown w = shown(record); if (w != null && !w.floating) { w.floating = true; raise(w); changed = true; frontActive(); } }
	@Override public void setOverlay(int record, java.awt.Image image) {
		Shown w = shown(record);
		if (w != null) { w.overlay = image instanceof java.awt.image.BufferedImage b ? picture(b) : null; changed = true; }
	}
	@Override public void setWindowRegion(int record, QdRegion shape) {
		Shown w = shown(record); if (w == null) return;
		w.region = shape; w.spans = shape == null ? null : spans(shape); w.serial = -1; w.image = null; changed = true;
	}
	/** The columns of a region's rows: {left, right, left, right ...} each, from its top left (row 0 is the frame's first) */
	private static int[][] spans(QdRegion shape) {
		int[] b = shape.bounds();
		int[][] rows = new int[Math.max(0, b[2])][];
		for (int[] r : shape.rects()) for (int y = Math.max(0, r[0]); y < Math.min(rows.length, r[2]); y++) {
			int[] was = rows[y], now = was == null ? new int[2] : java.util.Arrays.copyOf(was, was.length + 2);
			now[now.length - 2] = r[1]; now[now.length - 1] = r[3]; rows[y] = now;
		}
		return rows;
	}
	private static boolean inSpans(int[][] spans, int x, int y) {
		if (y < 0 || y >= spans.length || spans[y] == null) return false;
		for (int i = 0; i < spans[y].length; i += 2) if (x >= spans[y][i] && x < spans[y][i + 1]) return true;
		return false;
	}
	/** Puts a window in front - of the others of its layer: the floating ones stay over it */
	private void raise(Shown w) {
		order.remove(w);
		int at = order.size();
		if (!w.floating) while (at > 0 && order.get(at - 1).floating) at--;
		order.add(at, w);
	}
	/** A java.awt picture as one the canvas draws */
	static HzImage picture(java.awt.image.BufferedImage b) {
		int w = b.getWidth(), h = b.getHeight();
		HzImage img = new HzImage(w, h);
		b.getRGB(0, 0, w, h, img.argb, 0, w);
		return img;
	}
	/** -1 in front; 0 (or a window not shown here) at the back */
	@Override public void placeBehind(int record, int behind) {
		Shown w = shown(record); if (w == null) return;
		Shown ref = behind == -1 || behind == 0 ? null : shown(behind);
		order.remove(w);
		if (behind == -1) raise(w); else if (ref == null) order.add(0, w); else order.add(order.indexOf(ref), w);
		changed = true;
		frontActive();
	}
	/** BringToFront changes the stacking only, the active window stays the active one (MacAppHost.bringToFront): AppleWorks 5 brings its
	 *  button bar over its document, Excel 1.0 its formula bar over the worksheet, and each expects the document to stay active. A
	 *  hidden window becomes the active one when it is shown, as the ROM's ShowWindow of the front window does */
	@Override public void bringToFront(int record, int behind) {
		Shown w = shown(record);
		if (w != null && w.visible && w != active && active != null && active.visible) quiet.add(record); else quiet.remove((Integer) record);
		placeBehind(record, behind);
	}
	/** The windows BringToFront put over the active one, which stays active */
	private final java.util.HashSet<Integer> quiet = new java.util.HashSet<Integer>();
	@Override public void selectWindow(int record) { Shown w = shown(record); if (w != null) { raise(w); if (!w.floating) activate(w); changed = true; } }
	@Override public boolean isActiveWindow(int record) { return active != null && active.record == record; }
	@Override public VmWindow frontWindow() { for (int i = order.size() - 1; i >= 0; i--) { Shown w = order.get(i); if (w.visible) return windows.get(w.record); } return null; }
	/** The dialogs the program waits in (ModalDialog), the last one innermost */
	private final java.util.ArrayList<Integer> modal = new java.util.ArrayList<Integer>();
	@Override public void beginModalWindow(int record) { modal.add(record); Shown w = shown(record); if (w != null && w.visible) activate(w); }
	@Override public void endModalWindow(int record) { modal.remove((Integer) record); }
	@Override public boolean modalWindowUp() { for (int r : modal) { Shown w = shown(r); if (w != null && w.visible) return true; } return false; }

	/** The frame drawn round a window: a WDEF 0 document window has a title bar, a dialog box a line (altDBox a shadow), a
	 *  windoid (WDEF 124) a small bar; a frame the program draws itself none */
	static final int NO_FRAME = 0, LINE = 1, SHADOW = 2, TITLE = 3, WINDOID = 4;
	private static int frame(Shown w) {
		if (w.custom) return NO_FRAME;
		int wdef = w.procId >> 4, variant = w.variant >= 0 ? w.variant : w.procId & 15;
		if (wdef == 124) return WINDOID;
		if (wdef == 0) return variant == 2 || variant == 1 ? LINE : variant == 3 ? SHADOW : TITLE;
		if (wdef == 65) return variant == 1 ? SHADOW : variant == 3 || variant == 5 || variant == 6 ? TITLE : LINE; // the Appearance Manager's dialogs and alerts
		return TITLE; // (rounded ones, the Appearance Manager's documents: as the desktop's frames)
	}
	private static int bar(int frame) { return frame == TITLE ? TITLE_BAR : frame == WINDOID ? 10 : 0; }

	// ---- the menu bar

	private java.util.List<MenuModel68k> menus = java.util.Collections.emptyList();
	@Override public void setMenuBar(java.util.List<MenuModel68k> menus) { this.menus = new java.util.ArrayList<MenuModel68k>(menus); changed = true; }
	private final ClassicMenus menuTracking;
	/** The release of a click that closed a menu is not the program's */
	private boolean swallowRelease;
	/** The x of each menu title (and the end), as last drawn */
	private int[] titleX = new int[0];
	private Gfx measure;
	Gfx measure() { return measure != null ? measure : player.gfx(); }
	MenuModel68k menuAt(int index) { return index >= 0 && index < menus.size() ? menus.get(index) : null; }
	int menuCount() { return menus.size(); }
	int indexOfMenu(int id) { for (int i = 0; i < menus.size(); i++) if (menus.get(i).id == id) return i; return -1; }
	int titleX(int index) { return index < titleX.length ? titleX[index] : 0; }
	void menusChanged() { changed = true; }
	void menusClosed(boolean held) { swallowRelease = held; changed = true; }
	/** The last look at MBarHeight ($BAA: 0 while a game hides the menu bar) and at the title hilited (TheMenu, $A26) */
	private boolean barShown = true;
	private int titleHilited;
	private static final int MBAR_HEIGHT = 0xBAA, THE_MENU = 0xA26;
	/** The height of the menu bar now: 0 while the program hides it */
	int barHeight() { return barShown ? MENU_BAR : 0; }
	/** GrayRgn ($9EE), the desktop the windows may cover, takes in the menu bar's rows: a game made its screen of them (with
	 *  MBarHeight as it was), and its windows lie over the bar */
	private boolean barCovered;
	private static final int GRAY_RGN = 0x9EE;
	private void lookAtMenuBar() {
		boolean shown = true, covered = false; int hilited = 0;
		try {
			shown = memory.readWord(MBAR_HEIGHT) != 0; hilited = (short) memory.readWord(THE_MENU);
			int h = memory.readLong(GRAY_RGN), r = h > 0 ? memory.readLong(h) : 0;
			covered = r > 0 && (short) memory.readWord(r + 2) < MENU_BAR / 2 && (short) memory.readWord(r + 6) > MENU_BAR;
		} catch (M68kCpuException e) {}
		if (shown != barShown || hilited != titleHilited || covered != barCovered) { barShown = shown; titleHilited = hilited; barCovered = covered; changed = true; }
	}
	@Override public boolean tracksMenuBar() { return true; }
	@Override public int trackMenuBar(int startH, int startV, MenuTracker68k vm) throws M68kException { return menuTracking.bar(startH, startV, vm); }
	@Override public int popUpMenuSelect(MenuModel68k model, int globalLeft, int globalTop, int initialItem) { int r = menuTracking.popUp(model, globalLeft, globalTop, initialItem); contentPressed = false; return r; }
	@Override public int popUpLiveMenu(java.awt.image.BufferedImage image, LiveMenu68k live, int globalLeft, int globalTop) { int r = menuTracking.popUpLive(image, live, globalLeft, globalTop); contentPressed = false; return r; }
	/** The Command key of an item of the bar (EventManager68k.pressAsKeyEquivalent) */
	@Override public char menuCommand(int menuId, int item) {
		MenuModel68k m = menuAt(indexOfMenu(menuId));
		int i = m == null ? -1 : item - m.itemBase;
		return i < 1 || i > m.items.size() || m.items.get(i - 1).command < 0x20 ? 0 : m.items.get(i - 1).command;
	}
	void tearOff(int menuId) { listener.postTearOff(menuId); }
	/** What a Mac's interrupts do while the program waits in the Menu Manager */
	void serviceWhileBlocked() { MacApp68k app = owner; if (app != null && app.toolbox != null) app.toolbox.serviceWhileBlocked(); }
	/** The menus' tracking (tests) */
	ClassicMenus menuTracking() { return menuTracking; }

	// ---- the input the player gives

	private Shown active, dragged, closing, zooming, growing;
	/** The outline the user or the program drags {left, top, width, height}, null: none */
	private int[] outline;
	private int dragDX, dragDY;
	private boolean contentPressed;

	/** The front visible window (not a windoid) is the active one, as the OS focuses the frame shown in front on the desktop
	 *  (MacAppHost.activateHost): its activate event, the one before it a deactivate. SimpleText enabled its Font menu and took
	 *  keys only once its document window had been activated. */
	private void frontActive() {
		Shown front = null;
		if (modalWindowUp()) return; // (the dialog the program waits in stays the active one)
		if (active == null || !active.visible || !order.contains(active)) quiet.clear(); // nothing left for them to leave active
		int ghost = ghostWindow();
		for (int i = order.size() - 1; i >= 0; i--) { Shown o = order.get(i); if (o.visible && !o.windoid && !o.floating && o.record != ghost && !quiet.contains(o.record)) { front = o; break; } }
		if (front != active) activate(front);
	}
	/** The window the program declares never to be the front one (WindowManager68k.ghostWindow): Excel 1.0's formula bar */
	private int ghostWindow() { try { return memory.readLong(0xa84); } catch (M68kCpuException e) { return 0; } }
	private void activate(Shown w) {
		if (w != null) quiet.remove((Integer) w.record);
		if (active == w) return;
		if (active != null) listener.postActivate(active.record, false);
		active = w;
		if (w != null) listener.postActivate(w.record, true);
		changed = true;
	}
	private static int[] closeBox(Shown w) {
		int f = frame(w); if (!w.goAway || f != TITLE && f != WINDOID) return null;
		int top = w.contentTop - 1 - bar(f);
		return f == TITLE ? new int[] {w.contentLeft + 8, top + 4, w.contentLeft + 19, top + 15} : new int[] {w.contentLeft + 1, top + 2, w.contentLeft + 8, top + 9};
	}
	/** The zoom box of a window that has one (zoomDocProc, zoomNoGrow), at the right end of its title bar */
	private static int[] zoomBox(Shown w) {
		int wdef = w.procId >> 4, variant = w.variant >= 0 ? w.variant : w.procId & 15;
		if (frame(w) != TITLE || wdef != 0 || variant != 8 && variant != 12) return null;
		int top = w.contentTop - 1 - TITLE_BAR, right = w.contentLeft + w.imageWidth;
		return new int[] {right - 19, top + 4, right - 8, top + 15};
	}
	/** The size box of a window whose program draws the grow icon (DrawGrowIcon: it sizes its window) */
	private static int[] sizeBox(Shown w) {
		if (!w.resizable || frame(w) == NO_FRAME) return null;
		int right = w.contentLeft + w.imageWidth, bottom = w.contentTop + w.imageHeight;
		return new int[] {right - 15, bottom - 15, right, bottom};
	}
	private static boolean in(int[] r, int x, int y) { return r != null && x >= r[0] && x < r[2] && y >= r[1] && y < r[3]; }
	private Shown windowAt(int x, int y) {
		for (int j = order.size() - 1; j >= 0; j--) {
			Shown w = order.get(j);
			if (!w.visible || w.imageWidth <= 0 || w.imageHeight <= 0) continue;
			int f = frame(w), b = bar(f), m = f == NO_FRAME ? 0 : 1;
			if (w.spans != null && !inSpans(w.spans, x - w.contentLeft, y - w.contentTop)) continue;
			if (x >= w.contentLeft - m && x < w.contentLeft + w.imageWidth + m && y >= w.contentTop - m - b && y < w.contentTop + w.imageHeight + m) return w;
		}
		return null;
	}

	/** A press or release at (x, y) on the screen, the page's modifiers */
	void press(boolean down, int x, int y, int pageModifiers) {
		int mods = KeyCodes68k.macModifiers(pageModifiers, down);
		if (menuTracking.tracking()) { menuTracking.press(down, x, y); return; }
		if (!down) {
			if (swallowRelease) { swallowRelease = false; return; }
			if (dragged != null) {
				Shown w = dragged; dragged = null;
				if (outline != null) { // (a window that follows the pointer itself has its place already)
					w.contentLeft = outline[0] - outlineDX; w.contentTop = outline[1] - outlineDY; outline = null; changed = true;
				}
				listener.postWindowMoved(w.record, w.contentLeft, w.contentTop); return;
			}
			if (growing != null) {
				Shown w = growing; growing = null; outline = null; changed = true;
				int width = Math.max(16, w.imageWidth + x - growH), height = Math.max(16, w.imageHeight + y - growV);
				if (width != w.imageWidth || height != w.imageHeight) listener.postWindowResized(w.record, width, height);
				else { listener.postMouse(true, growH, growV, mods & ~0x80, System.currentTimeMillis()); listener.postMouse(false, x, y, mods | 0x80, System.currentTimeMillis()); }
				return;
			}
			if (closing != null) { Shown w = closing; closing = null; changed = true; if (in(closeBox(w), x, y)) listener.postGoAway(w.record); return; }
			if (zooming != null) { Shown w = zooming; zooming = null; changed = true; if (in(zoomBox(w), x, y)) listener.postZoom(w.record); return; }
			if (contentPressed) { contentPressed = false; listener.postMouse(false, x, y, mods | 0x80, System.currentTimeMillis()); }
			return;
		}
		swallowRelease = false;
		lookAtMenuBar();
		if (y < barHeight() && (menus.size() > 0 || windowAt(x, y) == null) && !(barCovered && windowAt(x, y) != null)) { listener.postMenuBarPress(x, y, mods & ~0x80); return; } // its MenuSelect opens the menus (trackMenuBar)
		pressUnseen = true; pressedAt = player.host.nanoTime();
		Shown w = windowAt(x, y);
		boolean shut = modalWindowUp() && w != null && !modal.contains(w.record); // a dialog waits: the windows behind it stay behind
		if (w != null && frame(w) != WINDOID && !w.floating && !shut) activate(w);
		if (w != null && y < w.contentTop && frame(w) != NO_FRAME && !shut) {
			if (in(closeBox(w), x, y)) { closing = w; changed = true; }
			else if (in(zoomBox(w), x, y)) { zooming = w; changed = true; }
			else if (y < w.contentTop - 1) { dragged = w; dragDX = x - w.contentLeft; dragDY = y - w.contentTop; }
			return;
		}
		if (w != null && in(sizeBox(w), x, y) && w == active && !shut) { growing = w; growH = x; growV = y; return; }
		contentPressed = true;
		listener.postMouse(true, x, y, mods & ~0x80, System.currentTimeMillis());
	}
	private int growH, growV, outlineDX, outlineDY;
	/** The pointer moved: a window being dragged follows it, the outline of one being sized too */
	void pointer(int x, int y) {
		if (menuTracking.tracking()) return; // (it looks at the pointer itself)
		if (dragged != null) {
			int left = x - dragDX, top = Math.max(barHeight() + TITLE_BAR + 1, y - dragDY);
			if (left != dragged.contentLeft || top != dragged.contentTop) { dragged.contentLeft = left; dragged.contentTop = top; changed = true; }
			return;
		}
		if (growing != null) {
			Shown w = growing;
			outline = new int[] {w.contentLeft - 1, w.contentTop - 1 - bar(frame(w)), Math.max(16, w.imageWidth + x - growH) + 2, Math.max(16, w.imageHeight + y - growV) + 2 + bar(frame(w))};
			changed = true;
		}
	}
	/** A key: keyDown 3, keyUp 4, autoKey 5 (Mac key code, character, Mac modifiers). Command and a letter is the menu item with that key, as MenuKey finds it. */
	void key(int what, int keyCode, int charCode, int modifiers) {
		if (menuTracking.tracking()) { menuTracking.key(what, keyCode, charCode, modifiers); return; }
		listener.postKey(what, keyCode, charCode, modifiers);
	}
	/** The wheel turned over (x, y): lines of the scroll bar near the pointer (EventManager68k.postWheel), what is left of one kept for the next */
	void wheel(int x, int y, int pixels) {
		wheelRest += pixels;
		int lines = wheelRest / 16;
		if (lines == 0) return;
		wheelRest -= lines * 16;
		if (!menuTracking.tracking()) listener.postWheel(x, y, lines, false);
	}
	private int wheelRest;
	/** Text the page's input method made (Japanese), or a character the keyboard cannot type: to the Text Services Manager's
	 *  document when the program has one, else a key-down for each byte in the program's encoding, as the Script Manager gives it */
	void text(int codePoint, int modifiers) {
		String t = new String(Character.toChars(codePoint));
		if (listener.postInputMethodText(t, "", new int[0], 0)) return;
		for (byte b : encoding.encodeReplacing(t)) { listener.postKey(3, 0, b & 0xFF, modifiers); listener.postKey(4, 0, b & 0xFF, modifiers | 0x80); }
	}
	@Override public void postText(String text) { text.codePoints().forEach(c -> text(c, 0)); }
	private StackTextEncoding encoding = StackTextEncoding.ROMAN;
	@Override public void setEncoding(StackTextEncoding encoding) { this.encoding = encoding; }

	// ---- what the program drags itself, its balloons

	@Override public void showDragOutline(int[] rect) { outline = rect == null ? null : rect.clone(); changed = true; }
	@Override public void setDragOutline(int x, int y, int width, int height) { outline = new int[] {x, y, width, height}; changed = true; }
	@Override public void moveDragOutline(int x, int y) { if (outline != null && (outline[0] != x || outline[1] != y)) { outline[0] = x; outline[1] = y; changed = true; } }
	@Override public void hideDragOutline() { outline = null; changed = true; }
	/** Balloon Help's balloon: its text in lines or its picture, the point it tells of; null: none */
	private java.util.List<String> balloon; private HzImage balloonImage; private int balloonX, balloonY;
	@Override public void showBalloon(String text, int tipX, int tipY) { balloon = text == null ? null : java.util.Arrays.asList(text.replace('\r', '\n').split("\n")); balloonImage = null; balloonX = tipX; balloonY = tipY; changed = true; }
	@Override public void showBalloonImage(java.awt.image.BufferedImage image, int tipX, int tipY) { balloonImage = image == null ? null : picture(image); balloon = null; balloonX = tipX; balloonY = tipY; changed = true; }
	@Override public void hideBalloon() { if (balloon != null || balloonImage != null) { balloon = null; balloonImage = null; changed = true; } }
	private void drawBalloon(Gfx g, int width, int height) {
		if (balloon == null && balloonImage == null) return;
		java.util.ArrayList<String> lines = new java.util.ArrayList<String>();
		g.setFont("Geneva", 10, 0);
		int row = g.ascent() + g.descent() + 1, w = 0, h;
		if (balloonImage != null) { w = balloonImage.width; h = balloonImage.height; }
		else {
			for (String p : balloon) wrap(g, p, 220, lines);
			for (String l : lines) w = Math.max(w, g.textWidth(l));
			h = lines.size() * row;
		}
		w += 14; h += 10;
		int x = Math.max(2, Math.min(balloonX + 8, width - w - 2)), y = balloonY - h - 8;
		if (y < 2) y = Math.min(balloonY + 10, height - h - 2);
		g.setColor(0xFFFFFFFF); g.fillRoundRect(x, y, w, h, 12);
		g.setColor(0xFF000000); g.drawRoundRect(x, y, w, h, 12); g.drawLine(balloonX, balloonY, x + 10, balloonY < y ? y : y + h);
		if (balloonImage != null) { g.drawImage(balloonImage, x + 7, y + 5); return; }
		for (int i = 0; i < lines.size(); i++) g.drawText(lines.get(i), x + 7, y + 5 + i * row + g.ascent());
	}
	/** Breaks a paragraph into lines no wider than width (between words, or anywhere in text without spaces) */
	private static void wrap(Gfx g, String p, int width, java.util.List<String> lines) {
		while (g.textWidth(p) > width) {
			int n = 1;
			while (n < p.length() && g.textWidth(p.substring(0, n + 1)) <= width) n++;
			int space = p.lastIndexOf(' ', n);
			if (space > 0) n = space;
			lines.add(p.substring(0, n));
			p = p.substring(n).trim();
		}
		lines.add(p);
	}

	// ---- the cursor

	private String cursorShown = "default"; private boolean cursorHidden; private String cursorSent;
	private final java.util.HashMap<String, String> cursors = new java.util.HashMap<String, String>();
	private void showCursor() {
		String css = cursorHidden ? "none" : cursorShown;
		if (!css.equals(cursorSent)) { cursorSent = css; player.host.post("cursor", css); }
	}
	private long cursorTurned;
	@Override public void setCursorHidden(boolean hidden) { if (hidden != cursorHidden) cursorTurned = player.host.nanoTime(); cursorHidden = hidden; showCursor(); }
	@Override public void setCursor(java.awt.Cursor c) {
		int type = c == null ? java.awt.Cursor.DEFAULT_CURSOR : c.getType();
		cursorShown = type == java.awt.Cursor.TEXT_CURSOR ? "text" : type == java.awt.Cursor.CROSSHAIR_CURSOR ? "crosshair" : type == java.awt.Cursor.WAIT_CURSOR ? "wait" : type == java.awt.Cursor.HAND_CURSOR ? "pointer" : "default";
		showCursor();
	}
	/** The program's own cursor, as a CSS cursor (HzCursors, as the stacks' cursors) */
	@Override public boolean setCursorData(byte[] curs, int[] colors) {
		String key = java.util.Arrays.hashCode(curs) + "/" + (colors == null ? 0 : java.util.Arrays.hashCode(colors));
		String css = cursors.get(key);
		if (css == null) {
			if (cursors.size() > 200) cursors.clear(); // (a program that draws its cursor anew each time)
			cursors.put(key, css = HzCursors.css(curs, colors));
		}
		cursorShown = css; showCursor();
		return true;
	}

	// ---- the page's dialogs

	/** The Color Picker (GetColor): the page's colour dialog, as a stack's externals have it (PlayerUiHost.pickColor) */
	@Override public Integer pickColor(String prompt, int rgb) {
		showNow();
		String[] reply = new String[1];
		int n = player.host.dialog("color", prompt == null ? "" : prompt, new String[] {International.t("Cancel"), "OK"}, "#" + Integer.toHexString(0x1000000 | (rgb & 0xFFFFFF)).substring(1), reply);
		String r = reply[0] == null ? "" : reply[0].trim();
		if (n != 2 || r.length() != 7 || r.charAt(0) != '#') return -1;
		try { return Integer.parseInt(r.substring(1), 16); } catch (NumberFormatException e) { return -1; }
	}
	/** The screen as it is now, before the program waits in a dialog of the page */
	void showNow() { changed = true; player.showNow(); }

	// ---- drawing

	private static final String FONT = ClassicMenus.FONT;
	private static final int MENU_FONT_SIZE = ClassicMenus.FONT_SIZE;

	int titleAt(int x) {
		for (int i = 0; i + 1 < titleX.length && i < menus.size(); i++) if (x >= titleX[i] && x < titleX[i + 1]) return i;
		return -1;
	}
	private static String title(MenuModel68k m) { return m.apple ? "\uF8FF" : m.title == null ? "" : m.title; }

	/** The screen, width x height, onto g: the desktop, the windows back to front with their frames, the menu bar, the open menus */
	void draw(Gfx g, int width, int height) {
		measure = g;
		// the desktop: the classic grey (System 7's 50% pattern as its colour)
		g.setColor(0xFF808080); g.fillRect(0, 0, width, height);
		boolean canvas = g.canvasOrder();
		if (barCovered && barShown) drawMenuBar(g, width);
		HzImage screen = deviceImage(width, height, canvas); // what the program wrote on the screen itself, under its windows
		if (screen != null) g.drawImage(screen, 0, 0);
		byte[] raw = memory.raw();
		for (Shown w : order) {
			if (!w.visible || w.imageWidth <= 0 || w.imageHeight <= 0) continue;
			if (frame(w) != NO_FRAME) drawFrame(g, w);
			if (w.imageBase <= 0 || w.imageRowBytes <= 0 || (long) w.imageBase + (long) w.imageRowBytes * w.imageHeight > raw.length) continue;
			long serial = memory.chunkSerial(w.imageBase, w.imageRowBytes * w.imageHeight);
			int[] clut = w.imageDepth <= 8 ? devicePalette(w.imageDepth) : null;
			// the whole picture again when it is new, of another size, order or colour table; else only the rows written since
			// (a game's score line, a text cursor: not the whole window each frame)
			boolean fresh = w.image == null || w.image.width != w.imageWidth || w.image.height != w.imageHeight || w.image.canvasOrder != canvas
				|| w.imageBase != w.imageBaseSeen || w.imageRowBytes != w.imageRowBytesSeen || w.imageDepth != w.imageDepthSeen || !java.util.Arrays.equals(clut, w.clutSeen);
			if (fresh || serial != w.serial) {
				if (w.image == null || w.image.width != w.imageWidth || w.image.height != w.imageHeight) w.image = new HzImage(w.imageWidth, w.imageHeight);
				w.image.canvasOrder = canvas;
				int[] px = w.image.argb, table = clut == null ? null : canvas ? canvasTable(clut) : clut;
				int rowLength = rowLength(w.imageWidth, w.imageDepth);
				Runs runs = fresh ? null : this.runs.reset();
				for (int y = 0; y < w.imageHeight; y++) {
					int row = w.imageBase + y * w.imageRowBytes;
					if (!fresh && memory.chunkSerial(row, rowLength) <= w.serial) continue;
					if (canvas) Pixels68k.readPixelsCanvas(raw, row, w.imageDepth, table, w.imageWidth, px, y * w.imageWidth);
					else { Pixels68k.readPixels(raw, row, w.imageDepth, table, w.imageWidth, px, y * w.imageWidth); for (int i = y * w.imageWidth, e = i + w.imageWidth; i < e; i++) px[i] |= 0xFF000000; }
					if (w.spans != null) cut(px, y * w.imageWidth, w.imageWidth, y < w.spans.length ? w.spans[y] : null);
					if (runs != null) runs.add(y);
				}
				if (runs == null) w.image.repainted(); else runs.repaint(w.image);
				if (VERIFY_ROWS && !fresh && w.spans == null) verifyRows("window", raw, w.imageBase, w.imageRowBytes, w.imageDepth, table, w.imageWidth, w.imageHeight, px, canvas, null, 0);
				w.serial = serial; w.imageBaseSeen = w.imageBase; w.imageRowBytesSeen = w.imageRowBytes; w.imageDepthSeen = w.imageDepth;
				w.clutSeen = clut == null ? null : clut.clone();
			}
			g.drawImage(w.image, w.contentLeft, w.contentTop);
			if (w.overlay != null) g.drawImage(w.overlay, w.contentLeft, w.contentTop);
		}
		if (barShown && !barCovered) drawMenuBar(g, width); else if (!barShown) titleX = new int[0];
		if (outline != null) { g.setColor(0xFF404040); g.drawRect(outline[0], outline[1], Math.max(0, outline[2] - 1), Math.max(0, outline[3] - 1)); }
		drawBalloon(g, width, height);
		if (menuTracking.tracking()) menuTracking.draw(g);
		if (Stereo68k.on()) Stereo68k.show(this::onScreen, width, height); // (where the 3D frames are now: a headset's right eye)
	}
	/** The pixels of a row outside a frame's shape show what is behind the window */
	private static void cut(int[] px, int at, int width, int[] spans) {
		int x = 0;
		if (spans != null) for (int i = 0; i < spans.length; i += 2) {
			int from = Math.max(0, Math.min(width, spans[i]));
			while (x < from) px[at + x++] = 0;
			x = Math.max(x, Math.min(width, spans[i + 1]));
		}
		while (x < width) px[at + x++] = 0;
	}
	/** The frame the host draws round a window: its line, shadow, title bar with the close and zoom boxes */
	private void drawFrame(Gfx g, Shown w) {
		int f = frame(w), b = bar(f);
		int x0 = w.contentLeft - 1, y0 = w.contentTop - 1 - b, x1 = w.contentLeft + w.imageWidth, y1 = w.contentTop + w.imageHeight;
		if (f == SHADOW || f == TITLE) { g.setColor(0xFF000000); g.fillRect(x0 + 1, y0 + 1, x1 - x0 + 1, y1 - y0 + 1); }
		g.setColor(0xFFFFFFFF); g.fillRect(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
		g.setColor(0xFF000000); g.drawRect(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
		if (b <= 0) return;
		g.drawLine(x0, w.contentTop - 1, x1, w.contentTop - 1);
		boolean on = w == active || w.floating || f == WINDOID || order.size() == 1;
		if (on) for (int yy = y0 + 3; yy < w.contentTop - 3; yy += 2) g.drawLine(x0 + 2, yy, x1 - 2, yy);
		int[] cb = closeBox(w), zb = zoomBox(w);
		if (f == TITLE && w.title != null && !w.title.isEmpty()) {
			g.setFont(FONT, MENU_FONT_SIZE, 0);
			String title = w.title;
			int room = w.imageWidth - 12 - (cb != null || zb != null ? 44 : 0);
			if (g.textWidth(title) > room) {
				int n = title.length();
				while (n > 0 && g.textWidth(title.substring(0, n) + "…") > room) n--;
				title = n == 0 ? "" : title.substring(0, n) + "…";
			}
			int tw = g.textWidth(title), cx = w.contentLeft + (w.imageWidth - tw) / 2;
			if (tw > 0) {
				g.setColor(0xFFFFFFFF); g.fillRect(cx - 6, y0 + 1, tw + 12, b - 1);
				g.setColor(on ? 0xFF000000 : 0xFF777777); g.drawText(title, cx, y0 + 1 + (b - 1 + g.ascent() - g.descent()) / 2);
			}
		}
		if (!on) return;
		if (cb != null) drawBox(g, cb, closing == w && in(cb, mouseLocation().x, mouseLocation().y));
		if (zb != null) {
			boolean pressed = zooming == w && in(zb, mouseLocation().x, mouseLocation().y);
			drawBox(g, zb, pressed);
			if (!pressed) g.drawRect(zb[0], zb[1], 6, 6);
		}
	}
	private static void drawBox(Gfx g, int[] box, boolean pressed) {
		g.setColor(0xFFFFFFFF); g.fillRect(box[0] - 1, box[1], box[2] - box[0] + 2, box[3] - box[1]);
		g.setColor(0xFF000000); g.drawRect(box[0], box[1], box[2] - box[0] - 1, box[3] - box[1] - 1);
		if (pressed) g.fillRect(box[0] + 2, box[1] + 2, box[2] - box[0] - 4, box[3] - box[1] - 4);
	}
	/** Where a buffer is on the screen as draw() shows it (Stereo68k.Screen): the main device's pixels at the top left, a
	 *  visible window's in its content rectangle; null for any other buffer */
	private int[] onScreen(int base) {
		for (int i = order.size() - 1; i >= 0; i--) {
			Shown w = order.get(i);
			if (w.visible && w.imageBase == base && w.imageWidth > 0 && w.imageHeight > 0)
				return new int[] {w.contentLeft, w.contentTop, w.contentLeft, w.contentTop, w.contentLeft + w.imageWidth, w.contentTop + w.imageHeight, w.imageDepth};
		}
		if (!memory.deviceWritten()) return null;
		QuickDraw68k qd = screenSource(); if (qd == null) return null;
		int[] f;
		try { f = qd.mainDeviceFrame(); } catch (M68kCpuException e) { return null; }
		if (f == null || f[0] != base) return null;
		return new int[] {0, 0, 0, 0, f[5] - f[3], f[6] - f[4], f[2]};
	}
	private void drawMenuBar(Gfx g, int width) {
		g.setColor(0xFFFFFFFF); g.fillRect(0, 0, width, MENU_BAR - 1);
		g.setColor(0xFF000000); g.fillRect(0, MENU_BAR - 1, width, 1);
		g.setFont(FONT, MENU_FONT_SIZE, 0);
		int base = (MENU_BAR - 1 + g.ascent() - g.descent()) / 2;
		// many menus on a small screen: the space between the titles gives way before they run off its end
		int gap = 14, sum = 10;
		for (MenuModel68k m : menus) sum += g.textWidth(title(m));
		if (menus.size() > 0 && sum + gap * menus.size() > width) gap = Math.max(4, (width - sum) / menus.size());
		int[] xs = new int[menus.size() + 1];
		int x = 10, shown = menuTracking.title();
		for (int i = 0; i < menus.size(); i++) {
			MenuModel68k m = menus.get(i);
			String t = title(m);
			int tw = g.textWidth(t);
			xs[i] = x;
			boolean open = menuTracking.tracking() && shown >= 0 ? i == shown : titleHilited != 0 && m.id == titleHilited;
			if (open) { g.setColor(0xFF000000); g.fillRect(x, 0, tw + gap, MENU_BAR - 1); }
			g.setColor(open ? 0xFFFFFFFF : m.enabled ? 0xFF000000 : 0xFF888888);
			g.drawText(t, x + gap / 2, base);
			x += tw + gap;
		}
		xs[menus.size()] = x;
		titleX = xs;
	}
}
