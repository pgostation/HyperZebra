import java.util.ArrayList;
import java.util.List;

/**
 * Fingers on the card without a screen (hz mcp's touch), as the web player's touch pointers (INPUT-TOUCH-PWA-SPEC-ja.md §4):
 * a gesture is fingers, each a path walked evenly over its time, and the touch controls held. hz's play loop
 * (CliSession.play) gives a turn while one goes on: the fingers are where the stack's clock puts them (the host's touchesNow:
 * the touches, touchLoc), TouchInput sends touchStart, touchMove and touchEnd as the player's loop does, and the first finger
 * is the mouse too (mouseDown to what is under it, mouseStillDown while it is held, mouseUp when it is let go inside it), as
 * the page sends it. A handler that waits on the mouse ("repeat while the mouse is down") moves the gesture on as it reads,
 * as a drag's path does (HeadlessPointer): without a screen there is no time the finger takes, only what the scripts read.
 */
final class HeadlessTouch {
	private HeadlessTouch() {}

	/** One finger: its number (the touches' id), its path (x, y a point) and when it touches, in nanoseconds of the gesture */
	static final class Finger {
		final int id;
		final int[] xs, ys;
		final long start, length;
		/** A turn has shown it at its last point (it is let go at the next): the loop's turns need not land on its end */
		boolean endShown;
		/** The last turn showed it past its end (at its last point): the next turn lets it go. Until then the handlers of the
		 *  turn's messages see it there, as a page's handlers do before the pointer goes up */
		boolean endTold;
		Finger(int id, int[] xs, int[] ys, long start, long length) {
			if (xs.length == 0 || xs.length != ys.length) throw new IllegalArgumentException("a finger's path needs points");
			this.id = id; this.xs = xs; this.ys = ys; this.start = Math.max(0, start); this.length = Math.max(0, length);
		}
		long end() { return start + length; }
		/** Where it is at t (null: not on the card then) */
		int[] at(long t) {
			if (t < start || t > end()) return null;
			if (xs.length == 1) return new int[] {xs[0], ys[0]};
			double f = length == 0 ? 1 : (t - start) / (double) length;
			double p = f * (xs.length - 1);
			int i = Math.min(xs.length - 2, (int) Math.floor(p));
			double r = p - i;
			return new int[] {(int) Math.round(xs[i] + (xs[i + 1] - xs[i]) * r), (int) Math.round(ys[i] + (ys[i + 1] - ys[i]) * r)};
		}
		/** Where the turns show it at t: at its last point until a turn has shown it there, as a page gets the last move
		 *  before the finger is let go */
		int[] shown(long t) {
			if (t > end() && !endShown) return new int[] {xs[xs.length - 1], ys[ys.length - 1]};
			return at(t);
		}
	}

	/** What a run holds: the fingers, whether the first is the mouse, the touch controls' buttons (actions) and stick */
	static final class Gesture {
		final List<Finger> fingers;
		final boolean mouse;
		final List<String> buttons;
		final double stickX, stickY;
		Gesture(List<Finger> fingers, boolean mouse, List<String> buttons, double stickX, double stickY) {
			this.fingers = fingers; this.mouse = mouse; this.buttons = buttons == null ? List.of() : buttons;
			this.stickX = Math.max(-1, Math.min(1, stickX)); this.stickY = Math.max(-1, Math.min(1, stickY));
		}
		/** When the last finger is let go */
		long length() { long n = 0; for (Finger f : fingers) n = Math.max(n, f.end()); return n; }
		boolean controls() { return !buttons.isEmpty() || stickX != 0 || stickY != 0; }
	}

	private static volatile Gesture current;
	private static final long FRAME = 16_666_667L;
	private static long startNanos, ahead, lastRead = Long.MIN_VALUE;
	/** The finger that is the mouse now (0: none), the object its mouseDown went to, where it was last; a script saw it let go */
	private static int mouseFinger;
	private static boolean mouseSeenUp;
	private static OObject mouseTarget;
	private static boolean mouseSent;
	private static int lastX, lastY;
	/** The fingers on the card at the last turn (to know a finger that comes when none was there) */
	private static List<Integer> before = new ArrayList<>();
	/** The message names the gesture sent, in order (for the tool's reply), and the touch messages counted */
	static final List<String> sent = new ArrayList<>();

	static boolean active() { return current != null; }

	/** A gesture starts at the stack's clock now */
	static synchronized void begin(Gesture g) {
		current = g;
		startNanos = Platform.get().nanoTime();
		ahead = 0;
		lastRead = Long.MIN_VALUE;
		mouseFinger = 0; mouseTarget = null; mouseSent = false; mouseSeenUp = false;
		before = new ArrayList<>();
		sent.clear();
		TouchInput.forgetFingers();
	}

	/** The gesture is over (the run ended, or stopped): no finger stays down, the mouse is up where the first finger left it */
	static synchronized void end() {
		boolean wasMouse = mouseFinger != 0;
		current = null;
		mouseFinger = 0; mouseTarget = null;
		TouchInput.forgetFingers();
		if (wasMouse || mouseSent) HeadlessPointer.pointerAt(lastX, lastY);
	}

	/** The gesture's time: in whole frames of the stack's clock (which moves a little for each statement run: a handler of the
	 *  turn's message sees the fingers where the turn did) */
	private static long now() { long t = Platform.get().nanoTime() - startNanos + ahead; return t - Math.floorMod(t, FRAME); }

	/** The fingers on the card now: id, h, v each (the host's touchesNow) */
	static synchronized int[] fingersNow() {
		Gesture g = current;
		if (g == null) return new int[0];
		long t = now();
		int[] out = new int[g.fingers.size() * 3];
		int n = 0;
		for (Finger f : g.fingers) {
			int[] p = f.shown(t);
			if (p == null) continue;
			out[n++] = f.id; out[n++] = p[0]; out[n++] = p[1];
		}
		return java.util.Arrays.copyOf(out, n);
	}

	/** The touch controls held (the host's touchControlsNow): the version of the list the card shows, the buttons held (bits in
	 *  its order), the stick ×10000; null when the gesture holds none */
	static int[] controlsNow() {
		Gesture g = current;
		if (g == null || !g.controls()) return null;
		int bits = 0, button = 0;
		for (TouchInput.Control c : TouchInput.shown()) {
			if (c.stick) continue;
			for (String k : c.keys) if (g.buttons.contains(k)) bits |= 1 << button;
			button++;
		}
		return new int[] {TouchInput.version(), bits, (int) Math.round(g.stickX * 10000), (int) Math.round(g.stickY * 10000)};
	}

	/** Whether the first finger holds the mouse down now (the host's mouseHeldNow) */
	static synchronized boolean mouseDown() { return current != null && mouseFinger != 0 && fingerAt(mouseFinger, now()) != null; }

	private static int[] fingerAt(int id, long t) { Finger f = finger(id); return f == null ? null : f.at(t); }
	private static Finger finger(int id) {
		Gesture g = current;
		if (g == null) return null;
		for (Finger f : g.fingers) if (f.id == id) return f;
		return null;
	}

	/**
	 * HeadlessProps asks for the pointer while a gesture goes on (null: not the gesture's). Looks at the mouse are a sixtieth of
	 * a second apart at least (a handler that loops on it moves the gesture on as it looks).
	 */
	static synchronized String read(String name) {
		if (current == null || mouseFinger == 0) return null;
		switch (name) {
			case "mouse": {
				// (the stack's clock moves a little for each statement run: a loop on the mouse still goes a frame a look)
				long t = now();
				if (lastRead != Long.MIN_VALUE && t - lastRead < FRAME) { ahead += FRAME - (t - lastRead); t = lastRead + FRAME; }
				lastRead = t;
				int[] p = fingerAt(mouseFinger, t);
				if (p != null) { lastX = p[0]; lastY = p[1]; }
				else { mouseSeenUp = true; Finger f = finger(mouseFinger); if (f != null) { lastX = f.xs[f.xs.length - 1]; lastY = f.ys[f.ys.length - 1]; } }
				return p != null ? "down" : "up";
			}
			case "mouseloc": case "mouseh": case "mousev": {
				int[] p = fingerAt(mouseFinger, now());
				if (p != null) { lastX = p[0]; lastY = p[1]; }
				return name.equals("mouseloc") ? lastX + "," + lastY : Integer.toString(name.equals("mouseh") ? lastX : lastY);
			}
			default: return null;
		}
	}

	/**
	 * A turn of hz's play loop while a gesture goes on (no handler running): the first finger's mouse messages, then the
	 * touch messages (TouchInput.poll) and the touch controls the card shows (TouchInput.syncControls). Whether it queued any.
	 */
	static boolean turn(OCard cd) {
		if (current == null || cd == null) return false;
		boolean queued = false;
		TouchInput.syncControls(cd);
		synchronized (HeadlessTouch.class) {
			Gesture g = current;
			for (Finger f : g.fingers) if (f.endTold) f.endShown = true;
			long t = now();
			List<Integer> on = new ArrayList<>();
			for (Finger f : g.fingers) if (f.shown(t) != null) on.add(f.id);
			// the first finger is the mouse: one that comes when no other finger was on the card (the page's first pointer)
			if (g.mouse && mouseFinger == 0 && before.isEmpty() && !on.isEmpty()) {
				mouseFinger = on.get(0);
				mouseSeenUp = false;
				int[] p = finger(mouseFinger).shown(t);
				lastX = p[0]; lastY = p[1];
				queued |= press(cd, p[0], p[1]);
			} else if (mouseFinger != 0) {
				// (a handler that waited for the mouse to go up saw it let go: mouseUp now, no mouseStillDown after it)
				int[] p = mouseSeenUp ? null : finger(mouseFinger).shown(t);
				if (p != null) {
					lastX = p[0]; lastY = p[1];
					HeadlessPointer.pointerAt(p[0], p[1]);
					HeadlessProps.set("mouse", "down");
					if (mouseSent && mouseTarget != null) { TTalk.CallMessage("mouseStillDown", mouseTarget); sent.add("mouseStillDown"); queued = true; }
				} else {
					Finger f = finger(mouseFinger); // (let go where its path ends)
					lastX = f.xs[f.xs.length - 1]; lastY = f.ys[f.ys.length - 1];
					queued |= release(cd);
					mouseFinger = 0;
				}
			}
			before = on;
		}
		int count = sent.size();
		if (TouchInput.poll(cd)) { queued = true; }
		synchronized (HeadlessTouch.class) {
			long t = now();
			Gesture g = current;
			if (g != null) for (Finger f : g.fingers) if (t > f.end()) f.endTold = true;
		}
		return queued || sent.size() != count;
	}

	/** The first finger comes down at x, y: as a press of the mouse there (HeadlessPointer.click's first half) */
	private static boolean press(OCard cd, int x, int y) {
		HeadlessPointer.pointerAt(x, y);
		HeadlessProps.set("mouse", "down");
		HeadlessProps.set("clickh", Integer.toString(x));
		HeadlessProps.set("clickv", Integer.toString(y));
		HeadlessProps.set("clickloc", x + "," + y);
		HeadlessProps.set("mouseclick", "true");
		mouseSent = false;
		boolean[] absorbed = {false};
		OObject obj = HeadlessPointer.partAt(x, y, absorbed);
		if (absorbed[0]) { mouseTarget = null; return false; }
		OStack st = cd.stack;
		if (obj == null && (st == null || x < 0 || y < 0 || x >= st.width || y >= st.height)) { mouseTarget = null; return false; }
		if (obj instanceof OField f && !f.enabled) {
			// an unlocked field: the insertion point goes there, no messages (HeadlessPointer.click)
			HZ.clickField = f;
			UiHost.get().fieldInsertionPointAt(f, x, y);
			try { TTalk.openFieldNow(f, true); } catch (xTalkException e) { /* (as a click that opens nothing) */ }
			mouseTarget = null;
			return false;
		}
		if (!(obj instanceof OField) && !(obj instanceof OButton b && !b.getAutoHilite())) {
			try { TTalk.closeOpenField(true, true); } catch (xTalkException e) { /* (its closeField's error: the press goes on) */ }
		}
		mouseTarget = obj == null ? cd : obj;
		TTalk.CallMessage("mouseDown", mouseTarget);
		sent.add("mouseDown");
		mouseSent = !(obj instanceof OButton b && b.style == 8); // (a pop-up button pulls its menu down: nothing more)
		return true;
	}

	/** The first finger is let go where it was last: mouseUp when that is inside what it pressed (a button's click hilite) */
	private static boolean release(OCard cd) {
		HeadlessPointer.pointerAt(lastX, lastY);
		OObject obj = mouseTarget;
		mouseTarget = null;
		if (!mouseSent || obj == null) return false;
		mouseSent = false;
		boolean inside = obj == cd || lastX >= obj.getLeft() && lastY >= obj.getTop() && lastX < obj.getLeft() + obj.getWidth() && lastY < obj.getTop() + obj.getHeight();
		if (!inside) return false;
		if (obj instanceof OButton b) TTalk.clickHilite(b);
		TTalk.CallMessage("mouseUp", obj);
		sent.add("mouseUp");
		return true;
	}
}
