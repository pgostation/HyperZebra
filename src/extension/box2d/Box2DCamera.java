import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * The Box2D extension's camera (Box2Dxt Kit's scrolling viewport): while it is on, the parts it holds (the Kit's spawned
 * parts and sprites, and the parts b2kCamAdopt gives it) keep their places in world pixels, and are shown scrolled: a world
 * point (x, y) is drawn at the viewport's top left + (x, y) − the scroll. The physics and every b2k… position stay in world
 * pixels; the scroll is only how the card shows them (as a timeline's poses: the stack is not changed). Other parts stay on the
 * card where they are (the "chrome": a score field, a backdrop behind).
 *
 * Parts that are wholly outside the viewport are hidden; a part across its edge is not cut (HyperZebra draws parts whole).
 */
final class Box2DCamera {
	static final Set<String> COMMANDS = Set.of("b2kcamon", "b2kcamoff", "b2kcamadopt", "b2kcamfollow", "b2kcamunfollow", "b2kcamdeadzone",
		"b2kcambounds", "b2kcamgoto", "b2kcamshake", "b2kcamtick", "b2kcamapply");
	static final Set<String> FUNCTIONS = Set.of("b2kcamison", "b2kcamgroup", "b2kcampos", "b2kcamstatus", "b2kcamlocsemantics",
		"b2kcammousex", "b2kcammousey", "b2kcamshiftx", "b2kcamshifty", "b2kcamhscroll", "b2kcamvscroll");

	private final Physics2D p;
	Box2DCamera(Physics2D p) { this.p = p; }

	private boolean on;
	private double vx, vy, vw, vh;          // the viewport on the card
	private double scrollX, scrollY;        // the world point at its top left
	private double shakeX, shakeY;
	private final Set<OObject> adopted = Collections.newSetFromMap(new IdentityHashMap<>());
	private OObject followed;
	private double lerp = 0.15, deadW, deadH;
	private double[] bounds;                // x1, y1, x2, y2 or null
	private double shakeAmp; private long shakeUntil, shakeStart;
	private final java.util.Random random = new java.util.Random(1);

	boolean on() { return on; }
	/** (also before b2kCamOn: a card that adopts its parts first and then turns the camera on shows them scrolled; b2kCamOff and
	 *  leaving the card forget them) */
	void adopt(OObject part) { if (part != null) adopted.add(part); }
	void forget(OObject part) { adopted.remove(part); if (followed == part) followed = null; }
	boolean moves(OObject part) { return on && adopted.contains(part); }
	void off() { on = false; adopted.clear(); followed = null; bounds = null; shakeAmp = 0; shakeX = shakeY = 0; scrollX = scrollY = 0; }

	/** A world point where the card shows it */
	double[] toCard(double x, double y) { return new double[]{vx + x - scrollX + shakeX, vy + y - scrollY + shakeY}; }
	/** Whether a part of this size centred there on the card is (partly) inside the viewport */
	boolean shows(double cx, double cy, double w, double h) {
		return cx + w / 2 >= vx && cx - w / 2 <= vx + vw && cy + h / 2 >= vy && cy - h / 2 <= vy + vh;
	}
	/** The mouse in world pixels (the card's when the camera is off), or null when it is not known */
	double[] mouseWorld() {
		double[] m = mouseCard();
		if (m == null || !on) return m;
		return new double[]{m[0] - vx + scrollX - shakeX, m[1] - vy + scrollY - shakeY};
	}
	static double[] mouseCard() {
		try {
			Result r = new Result();
			if (!UiHost.get().inputFunctions("mouseloc", new String[0], null, null, true, r) || r.theResult == null) return null;
			String[] xy = r.theResult.split(",");
			return new double[]{Double.parseDouble(xy[0].trim()), Double.parseDouble(xy[1].trim())};
		} catch (xTalkException | RuntimeException e) { return null; }
	}

	/** Once a frame (Physics2D.frame): chase the followed part, clamp to the bounds, shake */
	void tick() {
		if (!on) return;
		if (followed != null) {
			double[] c = centre(followed);
			if (c != null) {
				double cx = scrollX + vw / 2, cy = scrollY + vh / 2;
				double tx = chase(cx, c[0], deadW), ty = chase(cy, c[1], deadH);
				double nx = cx + (tx - cx) * lerp, ny = cy + (ty - cy) * lerp;
				// (snapped when the target would otherwise leave the view)
				if (Math.abs(c[0] - nx) > vw / 2) nx = tx;
				if (Math.abs(c[1] - ny) > vh / 2) ny = ty;
				scrollX = nx - vw / 2; scrollY = ny - vh / 2;
			}
		}
		clamp();
		long now = p.simUs;
		if (shakeAmp > 0 && now < shakeUntil) {
			double a = shakeAmp * (shakeUntil - now) / Math.max(1, shakeUntil - shakeStart);
			shakeX = (random.nextDouble() * 2 - 1) * a; shakeY = (random.nextDouble() * 2 - 1) * a;
		} else { shakeX = shakeY = 0; shakeAmp = 0; }
	}
	private static double chase(double centre, double target, double dead) {
		if (dead <= 0) return target;
		if (target > centre + dead / 2) return target - dead / 2;
		if (target < centre - dead / 2) return target + dead / 2;
		return centre;
	}
	private void clamp() {
		if (bounds == null) return;
		double minX = bounds[0], minY = bounds[1], maxX = bounds[2] - vw, maxY = bounds[3] - vh;
		scrollX = maxX < minX ? minX : Math.max(minX, Math.min(maxX, scrollX));
		scrollY = maxY < minY ? minY : Math.max(minY, Math.min(maxY, scrollY));
	}
	/** A part's centre in world pixels: its body's, its sprite place, or its own */
	private double[] centre(OObject part) {
		Physics2D.Body b = p.bodies.get(part);
		if (b != null) return new double[]{p.screenX(b.x), p.screenY(b.y)};
		double[] at = p.sprites.placed(part);
		return at != null ? at : new double[]{part.left + part.width / 2.0, part.top + part.height / 2.0};
	}

	String word(String w, Physics2D.Args a) throws xTalkException {
		switch (w) {
			case "b2kcamon" -> {
				double[] r = rect(a.text(0));
				on = true;
				if (r != null) { vx = r[0]; vy = r[1]; vw = r[2] - r[0]; vh = r[3] - r[1]; }
				else { vx = 0; vy = 0; vw = p.stack.width; vh = p.stack.height; }
				scrollX = scrollY = 0;
			}
			case "b2kcamoff" -> off();
			case "b2kcamadopt" -> { OObject o = p.part(a, 0); adopt(o); }
			case "b2kcamfollow" -> { followed = Physics2D.object(a.text(0), a); lerp = Physics2D.clamp(a.number(1, 0.15), 0.01, 1); }
			case "b2kcamunfollow" -> followed = null;
			case "b2kcamdeadzone" -> { deadW = Math.max(0, a.number(0, 0)); deadH = Math.max(0, a.number(1, 0)); }
			case "b2kcambounds" -> {
				double x1 = a.number(0, 0), y1 = a.number(1, 0), x2 = a.number(2, 0), y2 = a.number(3, 0);
				bounds = new double[]{Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2)};
				clamp();
			}
			case "b2kcamgoto" -> { scrollX = a.number(0, 0) - vw / 2; scrollY = a.number(1, 0) - vh / 2; clamp(); }
			case "b2kcamshake" -> { shakeAmp = Math.max(0, a.number(0, 0)); shakeStart = p.simUs; shakeUntil = p.simUs + (long) (Math.max(0, a.number(1, 0)) * 1000); }
			case "b2kcamtick", "b2kcamapply" -> tick();
			case "b2kcamison" -> { return Physics2D.bool(on); }
			case "b2kcamhscroll" -> { return Physics2D.num(Math.round(scrollX)); } // (the hScroll of the Kit's camera group)
			case "b2kcamvscroll" -> { return Physics2D.num(Math.round(scrollY)); }
			case "b2kcamgroup" -> { return ""; } // (no group: HyperZebra scrolls the parts it holds)
			case "b2kcampos" -> { return Physics2D.num(scrollX + vw / 2) + "," + Physics2D.num(scrollY + vh / 2); }
			case "b2kcamstatus" -> { return ""; }
			case "b2kcamlocsemantics" -> { return "content"; }
			case "b2kcammousex", "b2kcammousey" -> {
				double[] m = mouseWorld();
				return m == null ? "0" : Physics2D.num(Math.round(m[w.endsWith("x") ? 0 : 1]));
			}
			case "b2kcamshiftx", "b2kcamshifty" -> { return "0"; } // (positions are world pixels already)
			default -> { return null; }
		}
		return "";
	}
	private static double[] rect(String text) {
		String[] items = text.split(",");
		if (items.length != 4) return null;
		try {
			double[] r = new double[4];
			for (int i = 0; i < 4; i++) r[i] = Double.parseDouble(items[i].trim());
			return r[2] > r[0] && r[3] > r[1] ? r : null;
		} catch (NumberFormatException e) { return null; }
	}
}
