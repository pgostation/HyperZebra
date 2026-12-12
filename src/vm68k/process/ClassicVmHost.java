/**
 * The host of a classic program run alone in the player (ClassicPlayer: the Web export of an application). The page's
 * canvas is the Mac's screen: the menu bar, the desktop and the program's windows, drawn here from what the Window Manager
 * tells the host of each (its place, its pixels in the VM's memory, shown or hidden, its order), as PlayerVmHost draws an
 * external's windows over the card. The player's input goes to the VM as the desktop's frames pass it: a press in a window's
 * content is a host click (postMouse), its title bar drags it (postWindowMoved when let go), its close box is postGoAway,
 * a press in the menu bar opens the menu here and the item chosen is postMenuSelection; keys go to the program (postKey).
 * Screen coordinates are global coordinates: the canvas starts at (0, 0).
 */
final class ClassicVmHost extends NoWindowsVmHost {
	static final int MENU_BAR = 20, TITLE_BAR = 18;
	private final ClassicPlayer player;

	ClassicVmHost(VmHostListener listener, M68kMemory memory, String name, boolean headless, boolean external, ClassicPlayer player) {
		super(listener, memory, name, headless, external);
		this.player = player;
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
	@Override public java.awt.Point mouseLocation() { return new java.awt.Point(player.host.mouseX(), player.host.mouseY()); }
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
		final int record, procId; final boolean custom; boolean goAway, windoid; String title;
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
	boolean takeChanged() {
		boolean c = changed; changed = false;
		if (c) return true;
		if (memory.deviceWritten() && memory.deviceSerial() != deviceShown) return true;
		for (Shown w : order) if (w.visible && w.imageBase > 0 && w.imageRowBytes > 0 && memory.chunkSerial(w.imageBase, w.imageRowBytes * w.imageHeight) != w.serial) return true;
		return false;
	}

	private VmWindow made(VmWindow made, int record, int left, int top, int width, int height, String title, int procId, boolean visible, boolean goAway, int base, int rowBytes, int depth, boolean custom) {
		Shown old = shown(record); if (old != null) forget(old);
		Shown w = new Shown(record, procId, custom);
		w.goAway = goAway; w.contentLeft = left; w.contentTop = top; w.title = title; w.visible = visible;
		if (visible) w.shownSerial = memory.writeSerial();
		pixels(w, width, height, base, rowBytes, depth);
		order.add(w);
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
	/** -1 in front; 0 (or a window not shown here) at the back */
	@Override public void placeBehind(int record, int behind) {
		Shown w = shown(record); if (w == null) return;
		Shown ref = behind == -1 || behind == 0 ? null : shown(behind);
		order.remove(w);
		if (behind == -1) order.add(w); else if (ref == null) order.add(0, w); else order.add(order.indexOf(ref), w);
		changed = true;
		frontActive();
	}
	@Override public void bringToFront(int record, int behind) { placeBehind(record, behind); }
	@Override public void selectWindow(int record) { Shown w = shown(record); if (w != null) { order.remove(w); order.add(w); activate(w); changed = true; } }
	@Override public boolean isActiveWindow(int record) { return active != null && active.record == record; }
	@Override public VmWindow frontWindow() { for (int i = order.size() - 1; i >= 0; i--) { Shown w = order.get(i); if (w.visible) return windows.get(w.record); } return null; }
	@Override public void beginModalWindow(int record) { Shown w = shown(record); if (w != null && w.visible) activate(w); }

	/** The frame drawn round a window: a WDEF 0 document window has a title bar, a dialog box a line (altDBox a shadow), a
	 *  windoid (WDEF 124) a small bar; a frame the program draws itself none */
	static final int NO_FRAME = 0, LINE = 1, SHADOW = 2, TITLE = 3, WINDOID = 4;
	private static int frame(Shown w) {
		if (w.custom) return NO_FRAME;
		int wdef = w.procId >> 4, variant = w.procId & 15;
		if (wdef == 124) return WINDOID;
		if (wdef == 0 || wdef == 1) return variant == 2 || variant == 1 ? LINE : variant == 3 ? SHADOW : TITLE;
		return LINE;
	}
	private static int bar(int frame) { return frame == TITLE ? TITLE_BAR : frame == WINDOID ? 10 : 0; }

	// ---- the menu bar

	private java.util.List<MenuModel68k> menus = java.util.Collections.emptyList();
	@Override public void setMenuBar(java.util.List<MenuModel68k> menus) { this.menus = new java.util.ArrayList<MenuModel68k>(menus); changed = true; }
	/** The menu open (its index in menus, -1: none), the item under the pointer (1-based, 0: none) */
	private int openMenu = -1, overItem;
	/** The open menu stays open after a quick click on its title (stickyMenu) until the next click; the release of a click that
	 *  closed it is not the program's */
	private boolean stickyMenu, swallowRelease;
	private long menuOpenedAt;
	private static final long STICKY_NANOS = 400_000_000L;
	/** The x of each menu title (and the end), as last drawn */
	private int[] titleX = new int[0];
	private Gfx measure;

	// ---- the input the player gives

	private Shown active, dragged, closing;
	private int dragDX, dragDY;
	private boolean contentPressed;

	/** The front visible window (not a windoid) is the active one, as the OS focuses the frame shown in front on the desktop
	 *  (MacAppHost.activateHost): its activate event, the one before it a deactivate. SimpleText enabled its Font menu and took
	 *  keys only once its document window had been activated. */
	private void frontActive() {
		Shown front = null;
		for (int i = order.size() - 1; i >= 0; i--) { Shown o = order.get(i); if (o.visible && !o.windoid) { front = o; break; } }
		if (front != active) activate(front);
	}
	private void activate(Shown w) {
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
	private static boolean in(int[] r, int x, int y) { return r != null && x >= r[0] && x < r[2] && y >= r[1] && y < r[3]; }
	private Shown windowAt(int x, int y) {
		for (int j = order.size() - 1; j >= 0; j--) {
			Shown w = order.get(j);
			if (!w.visible || w.imageWidth <= 0 || w.imageHeight <= 0) continue;
			int f = frame(w), b = bar(f), m = f == NO_FRAME ? 0 : 1;
			if (x >= w.contentLeft - m && x < w.contentLeft + w.imageWidth + m && y >= w.contentTop - m - b && y < w.contentTop + w.imageHeight + m) return w;
		}
		return null;
	}

	/** A press or release at (x, y) on the screen, the page's modifiers */
	void press(boolean down, int x, int y, int pageModifiers) {
		int mods = KeyCodes68k.macModifiers(pageModifiers, down);
		if (!down) {
			if (swallowRelease) { swallowRelease = false; return; }
			if (openMenu >= 0) {
				// a quick click on a title leaves its menu open (Mac OS 8's sticky menus): the next click chooses or closes it
				if (overItem == 0 && y < MENU_BAR && titleAt(x) == openMenu && player.host.nanoTime() - menuOpenedAt < STICKY_NANOS && !stickyMenu) { stickyMenu = true; return; }
				// the item under the pointer where the button is let go: a click with no move before it (a tap, a synthetic
				// click) has no hover to set overItem - Glider PRO's New Game did nothing that way
				int m = openMenu, item = y >= MENU_BAR ? itemAt(m, x, y) : 0; openMenu = -1; overItem = 0; stickyMenu = false; changed = true; choose(m, item); return;
			}
			if (dragged != null) { Shown w = dragged; dragged = null; listener.postWindowMoved(w.record, w.contentLeft, w.contentTop); return; }
			if (closing != null) { Shown w = closing; closing = null; if (in(closeBox(w), x, y)) listener.postGoAway(w.record); return; }
			if (contentPressed) { contentPressed = false; listener.postMouse(false, x, y, mods | 0x80, System.currentTimeMillis()); }
			return;
		}
		if (stickyMenu && openMenu >= 0) { // a menu left open: a click on an item chooses it when let go, on its title or elsewhere closes it
			stickyMenu = false;
			if (itemAt(openMenu, x, y) > 0) return;
			int m = y < MENU_BAR ? titleAt(x) : -1;
			openMenu = m >= 0 && m != openMenu ? m : -1; overItem = 0; changed = true; menuOpenedAt = player.host.nanoTime();
			if (openMenu < 0) swallowRelease = true;
			return;
		}
		if (y < MENU_BAR) { int m = titleAt(x); if (m >= 0) { openMenu = m; overItem = 0; changed = true; menuOpenedAt = player.host.nanoTime(); } return; }
		pressUnseen = true; pressedAt = player.host.nanoTime();
		Shown w = windowAt(x, y);
		if (w != null && frame(w) != WINDOID) activate(w);
		if (w != null && y < w.contentTop && frame(w) != NO_FRAME) {
			if (in(closeBox(w), x, y)) closing = w;
			else if (y < w.contentTop - 1) { dragged = w; dragDX = x - w.contentLeft; dragDY = y - w.contentTop; }
			return;
		}
		contentPressed = true;
		listener.postMouse(true, x, y, mods & ~0x80, System.currentTimeMillis());
	}
	/** The pointer moved: a window being dragged follows it, the open menu shows the item under it */
	void pointer(int x, int y) {
		if (dragged != null) {
			int left = x - dragDX, top = Math.max(MENU_BAR + TITLE_BAR + 1, y - dragDY);
			if (left != dragged.contentLeft || top != dragged.contentTop) { dragged.contentLeft = left; dragged.contentTop = top; changed = true; }
			return;
		}
		if (openMenu >= 0) {
			if (y < MENU_BAR) { int m = titleAt(x); if (m >= 0 && m != openMenu) { openMenu = m; overItem = 0; changed = true; } else if (overItem != 0) { overItem = 0; changed = true; } return; }
			int item = itemAt(openMenu, x, y);
			if (item != overItem) { overItem = item; changed = true; }
		}
	}
	/** A key: keyDown 3, keyUp 4, autoKey 5 (Mac key code, character, Mac modifiers). Command and a letter is the menu item with that key, as MenuKey finds it. */
	void key(int what, int keyCode, int charCode, int modifiers) { listener.postKey(what, keyCode, charCode, modifiers); }
	private void choose(int menuIndex, int item) {
		if (menuIndex < 0 || menuIndex >= menus.size() || item <= 0) return;
		MenuModel68k m = menus.get(menuIndex);
		if (item > m.items.size()) return;
		ItemModel68k it = m.items.get(item - 1);
		if (it.separator || !it.enabled || !m.enabled) return;
		listener.postMenuSelection(m.id, item + m.itemBase);
	}

	// ---- drawing

	private static final String FONT = "Chicago";
	private static final int MENU_FONT_SIZE = 12, ITEM_HEIGHT = 16;

	private int titleAt(int x) {
		for (int i = 0; i + 1 < titleX.length && i < menus.size(); i++) if (x >= titleX[i] && x < titleX[i + 1]) return i;
		return -1;
	}
	private static String title(MenuModel68k m) { return m.apple ? "" : m.title == null ? "" : m.title; }
	/** {left, top, width, height} of the open menu's list */
	private int[] listRect(int menuIndex) {
		MenuModel68k m = menus.get(menuIndex);
		Gfx g = measure;
		int w = 60;
		if (g != null) {
			g.setFont(FONT, MENU_FONT_SIZE, 0);
			for (ItemModel68k it : m.items) if (!it.separator) w = Math.max(w, g.textWidth(it.text == null ? "" : it.text) + (it.command != 0 ? 44 : 20) + 16);
		}
		int h = 0;
		for (ItemModel68k it : m.items) h += it.separator ? ITEM_HEIGHT / 2 : ITEM_HEIGHT;
		int left = menuIndex < titleX.length ? titleX[menuIndex] : 0;
		return new int[] {left, MENU_BAR - 1, w, h + 2};
	}
	private int itemAt(int menuIndex, int x, int y) {
		int[] r = listRect(menuIndex);
		if (x < r[0] || x >= r[0] + r[2] || y < r[1] + 1 || y >= r[1] + r[3] - 1) return 0;
		MenuModel68k m = menus.get(menuIndex);
		int at = r[1] + 1;
		for (int i = 0; i < m.items.size(); i++) {
			ItemModel68k it = m.items.get(i);
			int h = it.separator ? ITEM_HEIGHT / 2 : ITEM_HEIGHT;
			if (y < at + h) return it.separator || !it.enabled || !m.enabled ? 0 : i + 1;
			at += h;
		}
		return 0;
	}

	/** The screen, width x height, onto g: the desktop, the windows back to front with their frames, the menu bar, the open menu */
	void draw(Gfx g, int width, int height) {
		measure = g;
		// the desktop: the classic grey (System 7's 50% pattern as its colour)
		g.setColor(0xFF808080); g.fillRect(0, 0, width, height);
		boolean canvas = g.canvasOrder();
		HzImage screen = deviceImage(width, height, canvas); // what the program wrote on the screen itself, under its windows
		if (screen != null) g.drawImage(screen, 0, 0);
		byte[] raw = memory.raw();
		for (Shown w : order) {
			if (!w.visible || w.imageWidth <= 0 || w.imageHeight <= 0) continue;
			int f = frame(w), b = bar(f);
			if (f != NO_FRAME) {
				int x0 = w.contentLeft - 1, y0 = w.contentTop - 1 - b, x1 = w.contentLeft + w.imageWidth, y1 = w.contentTop + w.imageHeight;
				if (f == SHADOW || f == TITLE) { g.setColor(0xFF000000); g.fillRect(x0 + 1, y0 + 1, x1 - x0 + 1, y1 - y0 + 1); }
				g.setColor(0xFFFFFFFF); g.fillRect(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
				g.setColor(0xFF000000); g.drawRect(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
				if (b > 0) {
					g.drawLine(x0, w.contentTop - 1, x1, w.contentTop - 1);
					boolean on = w == active || order.size() == 1 || w == order.get(order.size() - 1);
					if (on) for (int yy = y0 + 3; yy < w.contentTop - 3; yy += 2) g.drawLine(x0 + 2, yy, x1 - 2, yy);
					if (f == TITLE && w.title != null && !w.title.isEmpty()) {
						g.setFont(FONT, MENU_FONT_SIZE, 0);
						int tw = g.textWidth(w.title), cx = w.contentLeft + (w.imageWidth - tw) / 2;
						g.setColor(0xFFFFFFFF); g.fillRect(cx - 6, y0 + 1, tw + 12, b - 1);
						g.setColor(0xFF000000); g.drawText(w.title, cx, y0 + 1 + (b - 1 + g.ascent() - g.descent()) / 2);
					}
					int[] cb = closeBox(w);
					if (cb != null && on) { g.setColor(0xFFFFFFFF); g.fillRect(cb[0] - 1, cb[1], cb[2] - cb[0] + 2, cb[3] - cb[1]); g.setColor(0xFF000000); g.drawRect(cb[0], cb[1], cb[2] - cb[0], cb[3] - cb[1]); }
				}
			}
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
					if (runs != null) runs.add(y);
				}
				if (runs == null) w.image.repainted(); else runs.repaint(w.image);
				if (VERIFY_ROWS && !fresh) verifyRows("window", raw, w.imageBase, w.imageRowBytes, w.imageDepth, table, w.imageWidth, w.imageHeight, px, canvas, null, 0);
				w.serial = serial; w.imageBaseSeen = w.imageBase; w.imageRowBytesSeen = w.imageRowBytes; w.imageDepthSeen = w.imageDepth;
				w.clutSeen = clut == null ? null : clut.clone();
			}
			g.drawImage(w.image, w.contentLeft, w.contentTop);
		}
		drawMenuBar(g, width);
	}
	private void drawMenuBar(Gfx g, int width) {
		g.setColor(0xFFFFFFFF); g.fillRect(0, 0, width, MENU_BAR - 1);
		g.setColor(0xFF000000); g.fillRect(0, MENU_BAR - 1, width, 1);
		g.setFont(FONT, MENU_FONT_SIZE, 0);
		int base = (MENU_BAR - 1 + g.ascent() - g.descent()) / 2;
		int[] xs = new int[menus.size() + 1];
		int x = 10;
		for (int i = 0; i < menus.size(); i++) {
			MenuModel68k m = menus.get(i);
			String t = title(m);
			int tw = g.textWidth(t);
			xs[i] = x;
			boolean open = i == openMenu;
			if (open) { g.setColor(0xFF000000); g.fillRect(x, 0, tw + 14, MENU_BAR - 1); }
			g.setColor(open ? 0xFFFFFFFF : m.enabled ? 0xFF000000 : 0xFF888888);
			g.drawText(t, x + 7, base);
			x += tw + 14;
		}
		xs[menus.size()] = x;
		titleX = xs;
		if (openMenu >= 0 && openMenu < menus.size()) drawMenu(g, openMenu);
	}
	private void drawMenu(Gfx g, int menuIndex) {
		MenuModel68k m = menus.get(menuIndex);
		int[] r = listRect(menuIndex);
		g.setColor(0xFF000000); g.fillRect(r[0] + 1, r[1] + 1, r[2] + 1, r[3] + 1);
		g.setColor(0xFFFFFFFF); g.fillRect(r[0], r[1], r[2], r[3]);
		g.setColor(0xFF000000); g.drawRect(r[0], r[1], r[2], r[3]);
		g.setFont(FONT, MENU_FONT_SIZE, 0);
		int at = r[1] + 1;
		for (int i = 0; i < m.items.size(); i++) {
			ItemModel68k it = m.items.get(i);
			if (it.separator) { g.setColor(0xFF888888); g.drawLine(r[0] + 1, at + ITEM_HEIGHT / 4, r[0] + r[2] - 1, at + ITEM_HEIGHT / 4); at += ITEM_HEIGHT / 2; continue; }
			boolean hi = i + 1 == overItem, on = it.enabled && m.enabled;
			if (hi) { g.setColor(0xFF000000); g.fillRect(r[0] + 1, at, r[2] - 1, ITEM_HEIGHT); }
			g.setColor(hi ? 0xFFFFFFFF : on ? 0xFF000000 : 0xFF888888);
			int y = at + (ITEM_HEIGHT + g.ascent() - g.descent()) / 2;
			if (it.checked || it.markText != null) g.drawText(it.markText != null ? it.markText : "✓", r[0] + 4, y);
			g.drawText(it.text == null ? "" : it.text, r[0] + 16, y);
			if (it.command != 0) { String k = "⌘" + it.command; g.drawText(k, r[0] + r[2] - 8 - g.textWidth(k), y); }
			at += ITEM_HEIGHT;
		}
	}
}
