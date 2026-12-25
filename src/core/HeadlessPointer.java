import java.util.ArrayList;

/**
 * click at / drag without a screen (the headless core and the browser; the desktop's PointerUI finds the part among the
 * Swing views). The part under the point is found on the model as HyperCard's layers stack them: the card's parts over the
 * background's, a later part over an earlier one; a shape only where it is drawn. The messages are the desktop's: a
 * disabled button takes the click and sends nothing; an unlocked field opens for typing; a pop-up button gets mouseDown;
 * any other part, or the card, gets mouseDown, mouseStillDown and mouseUp (a button its click hilite between them).
 */
final class HeadlessPointer {
	private HeadlessPointer() {}

	static boolean clickAndDrag(TTalk self, ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target,
			MemoryData memData, Result result, String str) throws xTalkException {
		if (str == "click") {
			int next = 1;
			if (next < stringList.size() && stringList.get(next).equalsIgnoreCase("at")) {
				TTalk.resetFindResume();
				next++;
				if (next >= stringList.size()) throw new xTalkException("Missing coordinates for click at");
				int[] stop = new int[1];
				String param = TTalk.evalPointList(stringList, typeAry, next, "with", stop, memData, object, target);
				next = stop[0];
				int[] at = TTalk.commandPoint(param, "Cannot interpret the coordinates for click at", memData, object, target);
				int[] modKeys = TTalk.clickModifierKeys(stringList, typeAry, next, memData, object, target);
				// a paint tool takes the click (HzPaint: the text tool's insertion point, a bucket fill, a dot…)
				if (HzPaint.active()) { HzPaint.click(at[0], at[1], modKeys); PlayerLoop.scriptPainted(); return true; }
				String[] held = hold(modKeys);
				try { click(at[0], at[1]); }
				finally { release(held); }
				return true;
			}
			throw new xTalkException("Cannot understand click");
		}
		if (str == "drag") {
			// drag from p to q [with keys] (PointerUI's on the desktop): the button and field tools make or move parts
			// (UiHost.authToolDrag), a paint tool paints (HzPaint), the browse tool presses, moves and lets go (browseDrag)
			int next = 1;
			if (next >= stringList.size() || !stringList.get(next).equalsIgnoreCase("from")) throw new xTalkException("Missing from");
			next++;
			if (next >= stringList.size()) throw new xTalkException("Missing coordinates for drag from");
			int[] stop = new int[1];
			String param = TTalk.evalPointList(stringList, typeAry, next, "to", stop, memData, object, target);
			next = stop[0];
			int[] from = TTalk.commandPoint(param, "Cannot interpret the coordinates for drag from", memData, object, target);
			if (next >= stringList.size() || !stringList.get(next).equalsIgnoreCase("to")) throw new xTalkException("Missing to");
			next++;
			if (next >= stringList.size()) throw new xTalkException("Missing coordinates for drag to");
			param = TTalk.evalPointList(stringList, typeAry, next, "with", stop, memData, object, target);
			next = stop[0];
			int[] to = TTalk.commandPoint(param, "Cannot interpret the coordinates for drag to", memData, object, target);
			int[] modKeys = TTalk.clickModifierKeys(stringList, typeAry, next, memData, object, target);
			if (HzPaint.active()) { HzPaint.drag(from[0], from[1], to[0], to[1], modKeys); PlayerLoop.scriptPainted(); return true; }
			if (self.authToolDrag(from[0], from[1], to[0], to[1], modKeys, memData)) return true;
			String[] held = hold(modKeys);
			try { browseDrag(from[0], from[1], to[0], to[1]); }
			finally { release(held); }
			return true;
		}
		return false;
	}

	/** The part a click at (x, y) of the card goes to, null for the card itself; absorbed[0]: a disabled button took it. */
	static OObject partAt(int x, int y, boolean[] absorbed) {
		OStack stack = HZ.stack();
		if (stack == null || stack.curCard == null) return null;
		OCard cd = stack.curCard;
		// a VR pointer (PlayerHost.RAY): the screen's parts are not seen, the ray picks in the scene the headset shows
		if (Scene3DPart.pointerRay != null) return Scene3DPart.pointerTarget(cd, x, y);
		for (OCardBase layer : new OCardBase[]{cd, cd.bg}) {
			if (layer == null || layer.partsList == null) continue;
			// the parts and the shapes as they lie (a shape is not in partsList: OCardBase.stacking), the front one first
			java.util.List<OObject> parts = layer.stacking();
			// the sprite layer among the card's parts (SPRITE-GAMELOOP-SPEC-ja.md §3.2, §3.4): over the first spriteLayer of them
			boolean sprites = layer == cd && SpriteLayer.any(cd);
			for (int i = parts.size() - 1; i >= -1; i--) {
				if (sprites && i < cd.spriteLayer) {
					sprites = false;
					OSprite s = SpriteLayer.at(cd, x, y);
					if (s != null) return s;
				}
				if (i < 0) break;
				OObject p = parts.get(i);
				if (p.place3d != null) continue; // (a part put in the 3D space: a ray hits it there)
				if (!stack.animations.pose(p,cd).hits(p,x,y)) continue;
				if (p instanceof OButton && !((OButton) p).enabled) { absorbed[0] = true; return null; }
				// a 3D scene: the node under the point, as a ray from its camera picks it (3D-BASIC-SPEC-ja.md §5)
				if (p instanceof OShape && ((OShape) p).scene3d != null) return Scene3DPart.pointTarget((OShape) p, x, y);
				return p;
			}
		}
		// the card's 3D space under its parts: the node a ray from its camera hits, else the card (3D-BASIC-SPEC-ja.md §5)
		return Scene3DWorld.targetAt(cd, x, y);
	}

	static void click(int x, int y) throws xTalkException {
		OStack stack = HZ.stack();
		boolean[] absorbed = {false};
		OObject obj = partAt(x, y, absorbed);
		if (absorbed[0]) return;
		Scene3DPart.noteClick(obj, x, y);
		SpriteLayer.noteClick(obj);
		if (obj != null && obj.place3d != null && Scene3DWorld.lastBoardPoint != null) { x = Scene3DWorld.lastBoardPoint[0]; y = Scene3DWorld.lastBoardPoint[1]; }
		if (obj == null && (stack == null || x < 0 || y < 0 || x >= stack.width || y >= stack.height)) return;
		HeadlessProps.set("clickh", Integer.toString(x));
		HeadlessProps.set("clickv", Integer.toString(y));
		HeadlessProps.set("clickloc", x + "," + y);
		HeadlessProps.set("mouseclick", "true");
		TTalk talk = TTalk.talk;
		if (obj == null) {
			TTalk.closeOpenField(true, true);
			talk.ReceiveMessage("mouseDown", "", stack.curCard, null, false);
			talk.ReceiveMessage("mouseStillDown", "", stack.curCard, null, false);
			talk.ReceiveMessage("mouseUp", "", stack.curCard, null, false);
			return;
		}
		if (obj instanceof OField && !((OField) obj).enabled) {
			// an unlocked field: the insertion point goes there, no messages (the field opens), as PointerUI: it is the field the
			// selection functions name (HZ.clickField). Without it typing went nowhere: DiskLibrary's FInfo (set lockText of me
			// to false, click at the clickLoc) lost the selection to its background's idle, which selects the file list then
			OField f = (OField) obj;
			HZ.clickField = f;
			UiHost.get().fieldInsertionPointAt(f, x, y);
			TTalk.openFieldNow(f, true);
			return;
		}
		if (obj instanceof OButton && ((OButton) obj).style == 8) {
			// a pop-up button pulls its menu down; without a screen nothing is chosen, so no mouseUp
			talk.ReceiveMessage("mouseDown", "", obj, null, false);
			return;
		}
		if (!(obj instanceof OField) && !(obj instanceof OButton && !((OButton) obj).getAutoHilite())) TTalk.closeOpenField(true, true);
		talk.ReceiveMessage("mouseDown", "", obj, null, false);
		talk.ReceiveMessage("mouseStillDown", "", obj, null, false);
		if (obj instanceof OButton) TTalk.clickHilite((OButton) obj);
		talk.ReceiveMessage("mouseUp", "", obj, null, false);
	}

	// ------------------------------------------------------------------------------------------------ drag, double click

	/**
	 * A drag going on (browseDrag): the pointer is down at its start and moves to its end a step at a time as scripts look:
	 * each time the mouse is read it moves one step (down while steps remain, then up), so a mouseDown handler's
	 * "repeat while the mouse is down … the mouseLoc" follows it to the end; a script that reads only the mouseLoc moves it
	 * at every second read. Without a screen there is no time the pointer takes, only what the scripts read.
	 */
	private static final class DragPath {
		final int sx, sy, ex, ey, steps;
		int at;
		boolean mouseRead, locRead;
		DragPath(int sx, int sy, int ex, int ey, int steps) { this.sx = sx; this.sy = sy; this.ex = ex; this.ey = ey; this.steps = steps; }
		int x() { return Math.round(sx + (ex - sx) * (float) at / steps); }
		int y() { return Math.round(sy + (ey - sy) * (float) at / steps); }
	}
	private static volatile DragPath dragging;

	/** HeadlessProps.get asks: the pointer while a drag goes on (null: no drag, or not the pointer's) */
	static String dragRead(String name) {
		DragPath d = dragging;
		if (d == null) return null;
		switch (name) {
			case "mouse":
				d.mouseRead = true;
				if (d.at < d.steps) { d.at++; return "down"; }
				return "up";
			case "mouseloc": case "mouseh": case "mousev":
				if (!d.mouseRead && d.locRead && d.at < d.steps) d.at++;
				d.locRead = true;
				d.mouseRead = false;
				return name.equals("mouseloc") ? d.x() + "," + d.y() : Integer.toString(name.equals("mouseh") ? d.x() : d.y());
			default: return null;
		}
	}

	/**
	 * A drag with the browse tool from (sx, sy) to (ex, ey), as the desktop's drag (a Robot's press, moves, release): mouseDown
	 * to the part under the start (or the card), mouseStillDown for each step its handlers did not take, the pointer then at
	 * the end; mouseUp when the end is inside the part (where it is then: a part the drag moved along). An unlocked field opens.
	 */
	static void browseDrag(int sx, int sy, int ex, int ey) throws xTalkException {
		OStack stack = HZ.stack();
		boolean[] absorbed = {false};
		OObject obj = partAt(sx, sy, absorbed);
		if (absorbed[0]) return;
		if (obj == null && (stack == null || sx < 0 || sy < 0 || sx >= stack.width || sy >= stack.height)) return;
		HeadlessProps.set("clickh", Integer.toString(sx));
		HeadlessProps.set("clickv", Integer.toString(sy));
		HeadlessProps.set("clickloc", sx + "," + sy);
		HeadlessProps.set("mouseclick", "true");
		int steps = Math.max(4, Math.min(40, (int) Math.round(Math.hypot(ex - sx, ey - sy) / 8)));
		DragPath d = new DragPath(sx, sy, ex, ey, steps);
		TTalk talk = TTalk.talk;
		OObject to = obj == null ? stack.curCard : obj;
		dragging = d;
		try {
			if (obj instanceof OField && !((OField) obj).enabled) {
				OField f = (OField) obj;
				HZ.clickField = f;
				UiHost.get().fieldInsertionPointAt(f, sx, sy);
				TTalk.openFieldNow(f, true);
				return;
			}
			if (obj instanceof OButton && ((OButton) obj).style == 8) { talk.ReceiveMessage("mouseDown", "", obj, null, false); return; }
			if (!(obj instanceof OField) && !(obj instanceof OButton && !((OButton) obj).getAutoHilite())) TTalk.closeOpenField(true, true);
			talk.ReceiveMessage("mouseDown", "", to, null, false);
			if (!(obj instanceof OButton) && !(obj instanceof OField) && !(obj instanceof OSprite) && (obj == null || obj.place3d == null)) Follow3D.lookPress(to, sx, sy); // (a drag may turn a camera that follows: FOLLOW-CAMERA-3D-SPEC-ja.md §3.3)
			while (d.at < d.steps && !TTalk.stop) {
				d.at++;
				d.locRead = false; // (the step is this one: a handler's first look at the mouseLoc does not move it again)
				Follow3D.lookDrag(d.x(), d.y());
				talk.ReceiveMessage("mouseStillDown", "", to, null, false);
			}
			dragging = null;
			pointerAt(ex, ey);
			if (Follow3D.lookRelease(ex, ey)) return; // (it turned the camera: no mouseUp)
			boolean inside = obj == null || ex >= obj.getLeft() && ey >= obj.getTop() && ex < obj.getLeft() + obj.getWidth() && ey < obj.getTop() + obj.getHeight();
			if (inside) {
				if (obj instanceof OButton) TTalk.clickHilite((OButton) obj);
				talk.ReceiveMessage("mouseUp", "", to, null, false);
			}
		} finally {
			dragging = null;
			pointerAt(ex, ey);
		}
	}

	/** The pointer (the mouseLoc) at a point of the card, the button up */
	static void pointerAt(int x, int y) {
		HeadlessProps.set("mouseloc", x + "," + y);
		HeadlessProps.set("mouseh", Integer.toString(x));
		HeadlessProps.set("mousev", Integer.toString(y));
		HeadlessProps.set("mouse", "up");
	}

	/** Draws a field's text to find a point's character (CardRenderer.hitClick), where there is a way to draw (hz mcp sets it) */
	static volatile java.util.function.Supplier<Gfx> textGfx;

	/**
	 * A double click at (x, y): the first click as click does, the second as HyperCard 2.4 sends it (GUI.doublePress): only
	 * mouseDoubleClick at its release, to the part the first went to (or the card); in an unlocked field the word there is
	 * selected (when the text can be measured), no message.
	 */
	static void doubleClick(int x, int y) throws xTalkException {
		click(x, y);
		OStack stack = HZ.stack();
		boolean[] absorbed = {false};
		OObject obj = partAt(x, y, absorbed);
		if (absorbed[0] || stack == null) return;
		if (obj == null && (x < 0 || y < 0 || x >= stack.width || y >= stack.height)) return;
		if (obj instanceof OField && !((OField) obj).enabled) {
			OField f = (OField) obj;
			java.util.function.Supplier<Gfx> gs = textGfx;
			Gfx g = gs == null ? null : gs.get();
			if (g == null) return;
			String text = f.getText() == null ? "" : f.getText().replace("\r\n", "\n").replace('\r', '\n');
			int[] r = TUtil.clickedTextRange(f, text, CardRenderer.hitClick(g, f, stack, x - f.left, y - f.top), true);
			if (r != null && r.length >= 2) { f.view().setSelectionStart(r[0]); f.view().setSelectionEnd(Math.min(r[1], text.length())); }
			return;
		}
		if (obj instanceof OButton && ((OButton) obj).style == 8) return;
		TTalk.talk.ReceiveMessage("mouseDoubleClick", "", obj == null ? stack.curCard : obj, null, false);
	}

	// the modifier keys of "with shiftKey, …" are down while the click goes on (the shiftKey function says so)
	private static final String[] KEY_NAMES = new String[15];
	static { KEY_NAMES[11] = "shiftkey"; KEY_NAMES[12] = "optionkey"; KEY_NAMES[13] = "controlkey"; KEY_NAMES[14] = "commandkey"; }
	static String[] hold(int[] keys) {
		String[] was = new String[15];
		for (int k : keys) {
			if (k < 0 || k >= KEY_NAMES.length || KEY_NAMES[k] == null) continue;
			was[k] = HeadlessProps.get(KEY_NAMES[k]);
			HeadlessProps.set(KEY_NAMES[k], "down");
			if (k == 14) HeadlessProps.set("cmdkey", "down");
		}
		return was;
	}
	static void release(String[] was) {
		for (int k = 0; k < was.length; k++) {
			if (was[k] == null) continue;
			HeadlessProps.set(KEY_NAMES[k], was[k]);
			if (k == 14) HeadlessProps.set("cmdkey", was[k]);
		}
	}
}
