import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Box2D extension's platformer controller (Box2Dxt Kit's Player module), by its documented behaviour: one player, a
 * capsule with fixed rotation that does not sleep, steered every frame from the keyboard's moveX/moveY axes and the jump and
 * dash actions (Box2DInput). Horizontal speed accelerates toward the axis × moveSpeed; grounding comes from three short rays
 * down whose surface must face up within maxSlopeDeg. Built in: coyote time, jump buffering, jump-cut, a terminal fall speed,
 * a ground snap, the land state for one frame, duck, drop-through one-way chains, ladders, water, hurt knockback; opt-in:
 * air jumps, wall slide and jump, dash, the duck crawl (a smaller capsule), platform carry. The windows run on the
 * simulation's clock. With animations mapped it plays the art's sprite and turns it to the facing.
 */
final class Box2DPlayer {
	static final Set<String> COMMANDS = Set.of("b2kplayermake", "b2kplayerattach", "b2kplayeranims", "b2kplayerset", "b2kplayerrespawn",
		"b2kplayerjump", "b2kplayeraddladder", "b2kplayeraddwater", "b2kplayerhurt", "b2kplayercontrol", "b2kplayerremove", "b2kplayertick",
		"b2kplayerduckset", "b2kplayerstandup", "b2kplayerresolveart", "b2kplayertunecache");
	static final Set<String> FUNCTIONS = Set.of("b2kplayerget", "b2kplayeronground", "b2kplayerstate", "b2kplayerfacing", "b2kplayerhalfh",
		"b2kplayerhalfw", "b2kplayerinladder", "b2kplayerinwater", "b2kplayerhurtis", "b2kplayer", "b2kplayersprite", "b2kplayerdefault");

	private static final Map<String,Double> DEFAULTS = new LinkedHashMap<>();
	static {
		Object[] d = {"moveSpeed", 220, "accel", 1800, "airAccel", 1100, "jumpSpeed", 460, "jumpCut", 0.45, "coyoteMs", 90, "bufferMs", 110,
			"maxFall", 900, "maxSlopeDeg", 50, "dropMs", 260, "climbSpeed", 160, "swimSpeed", 150, "swimJump", 300, "swimGravity", 0.35,
			"swimMaxFall", 150, "hurtPopX", 220, "hurtPopY", 320, "hurtMs", 700, "invulnMs", 900, "airJumps", 0, "wallJumpX", 0,
			"wallJumpY", 0, "wallSlideMax", 0, "dashSpeed", 0, "dashMs", 160, "dashCooldownMs", 500, "airDash", 1, "duckScale", 1,
			"platformCarry", 0};
		for (int i = 0; i < d.length; i += 2) DEFAULTS.put(((String) d[i]).toLowerCase(Locale.ROOT), ((Number) d[i + 1]).doubleValue());
	}

	private final Physics2D p;
	Box2DPlayer(Physics2D p) { this.p = p; }

	private OObject part, art;
	private final Map<String,Double> tune = new HashMap<>(DEFAULTS);
	private final Map<String,String> anims = new HashMap<>();
	private final List<double[]> ladders = new ArrayList<>(), waters = new ArrayList<>();
	private boolean control = true, onGround, wasGround, jumping, climbing, swimming, dashing, ducking, ducked, wallSliding, landFrame;
	private int facing = 1, airJumpsLeft, groundHandle;
	private long lastUs = -1, coyoteUntil, bufferUntil, dropUntil, dashUntil, dashReady, steerUntil, airSince, hurtStart = -1, invulnUntil;
	private double savedGravity = Double.NaN, savedMask = Double.NaN, carryX, standHeight, duckDelta;
	private String state = "idle", shownAnim;

	OObject part() { return part; }
	private double t(String key) { return tune.getOrDefault(key.toLowerCase(Locale.ROOT), 0.0); }
	private Physics2D.Body body() { return part == null ? null : p.bodies.get(part); }

	/** The controller goes (full: its tuning too); a climb, swim, dash or drop in progress gives the body back its gravity and mask */
	void forget(boolean full) {
		Physics2D.Body b = body();
		if (b != null && p.hasWorld()) { endGravity(b); restoreMask(b); }
		part = null; art = null; ladders.clear(); waters.clear();
		climbing = swimming = dashing = ducking = ducked = jumping = onGround = false; state = "idle"; shownAnim = null; hurtStart = -1;
		lastUs = -1; control = true;
		if (full) { tune.clear(); tune.putAll(DEFAULTS); anims.clear(); }
	}
	private void startGravity(Physics2D.Body b, double scale) {
		if (Double.isNaN(savedGravity)) savedGravity = p.call("hz_body_value", b.handle, 2);
		p.call("hz_set_gravity_scale", b.handle, scale);
	}
	private void endGravity(Physics2D.Body b) {
		if (!Double.isNaN(savedGravity)) p.call("hz_set_gravity_scale", b.handle, savedGravity);
		savedGravity = Double.NaN;
	}
	private void restoreMask(Physics2D.Body b) {
		if (Double.isNaN(savedMask)) return;
		b.mask = savedMask; savedMask = Double.NaN;
		p.call("hz_set_filter", b.handle, b.category, b.mask, b.group);
	}
	private void attach(OObject o) {
		forget(false);
		part = o;
		Physics2D.Body b = p.bodies.get(o);
		if (b == null) {
			b = p.addCapsule(o, true, false);
			if (b == null) { part = null; return; }
			b.friction = 0.08; b.restitution = 0;
			p.call("hz_set_friction", b.handle, 0.08); p.call("hz_set_restitution", b.handle, 0);
		}
		p.call("hz_set_fixed_rotation", b.handle, 1);
		p.call("hz_set_sleep_enabled", b.handle, 0);
		standHeight = o.height; duckDelta = 0;
		p.input.turnOn();
		resolveArt();
	}
	private void resolveArt() { art = part == null ? null : p.sprites.artOf(part); }

	private double halfW() { return part == null ? 0 : part.width / 2.0; }
	private double halfH() { Physics2D.Body b = body(); return b == null ? 0 : (b.shapeH > 0 ? b.shapeH : part.height) / 2.0; }
	private double[] centre(Physics2D.Body b) { return new double[]{p.screenX(b.x), p.screenY(b.y)}; }
	private static boolean inside(List<double[]> zones, double x, double y) {
		for (double[] z : zones) if (x >= z[0] && x <= z[2] && y >= z[1] && y <= z[3]) return true;
		return false;
	}
	/** A ray in screen pixels: the hit's handle (0 none or own), its screen normal in n */
	private int ray(double x1, double y1, double x2, double y2, double[] n, int own) {
		int h = (int) p.call("hz_ray", p.worldX(x1), p.worldY(y1), p.worldX(x2), p.worldY(y2));
		if (h < 0 || h == own) return 0;
		n[0] = p.call("hz_ray_value", 2); n[1] = -p.call("hz_ray_value", 3);
		return h == 0 ? -1 : h;
	}

	/** Once a frame (Physics2D.frame, after the keyboard's sample) */
	void tick() {
		Physics2D.Body b = body();
		if (b == null || !p.hasWorld()) return;
		long now = p.simUs;
		double dt = lastUs < 0 ? Physics2D.STEP : Math.max(0, Math.min(0.2, (now - lastUs) / 1e6));
		lastUs = now;
		Box2DInput in = p.input;
		int mx = in.axis("moveX"), my = in.axis("moveY");
		boolean jumpPressed = in.actionPressed("jump"), jumpReleased = in.actionReleased("jump"), dashPressed = in.actionPressed("dash");
		double vx = p.call("hz_vx", b.handle) * p.scale - carryX, vy = -p.call("hz_vy", b.handle) * p.scale;
		double[] c = centre(b);
		double hw = halfW(), hh = halfH();
		// ground: three short rays down
		wasGround = onGround;
		onGround = false; groundHandle = 0;
		double cosSlope = Math.cos(Math.toRadians(t("maxSlopeDeg")));
		if (!(jumping && vy < 0)) {
			double[] n = new double[2];
			for (double f : new double[]{-0.7, 0, 0.7}) {
				int h = ray(c[0] + f * hw, c[1], c[0] + f * hw, c[1] + hh + 4, n, b.handle);
				if (h != 0 && -n[1] >= cosSlope) { onGround = true; groundHandle = Math.max(0, h); break; }
			}
		}
		landFrame = false;
		if (onGround) {
			if (!wasGround && airSince >= 0 && now - airSince > 100_000 && hurtStart < 0) landFrame = true;
			coyoteUntil = now + (long) (t("coyoteMs") * 1000);
			airJumpsLeft = (int) t("airJumps");
			if (vy >= 0) jumping = false;
			airSince = -1;
		} else if (airSince < 0) airSince = now;
		boolean inLadder = inside(ladders, c[0], c[1]), inWater = inside(waters, c[0], c[1]);
		if (now >= dropUntil) restoreMask(b);
		if (!control) { finish(b, vx, Math.min(vy, t("maxFall")), my, false); return; }
		// hurt: no input until hurtMs and a landing after half of it (or twice hurtMs)
		if (hurtStart >= 0) {
			long since = now - hurtStart, span = (long) (t("hurtMs") * 1000);
			if (since >= span && (onGround || since >= 2 * span)) { hurtStart = -1; invulnUntil = now + (long) (t("invulnMs") * 1000); }
			else { finish(b, vx, Math.min(vy, t("maxFall")), 0, false); return; }
		}
		if (jumpPressed) bufferUntil = now + (long) (t("bufferMs") * 1000);
		// drop-through: DOWN + JUMP on a one-way chain
		if (my > 0 && jumpPressed && onGround && t("dropMs") > 0) {
			bufferUntil = 0;
			if (p.standsOnOneWay(groundHandle) && Double.isNaN(savedMask)) {
				savedMask = b.mask;
				long mask = (b.mask < 0 ? 0xFFFFFFFFL : (long) b.mask) & ~(long) Physics2D.ONE_WAY;
				b.mask = mask;
				p.call("hz_set_filter", b.handle, b.category, b.mask, b.group);
				dropUntil = now + (long) (t("dropMs") * 1000);
				onGround = false;
			}
		}
		// ladders
		if (inLadder && !climbing && !swimming && (my < 0 || my > 0 && !onGround)) { climbing = true; startGravity(b, 0); }
		if (climbing && (!inLadder || jumpPressed)) { climbing = false; endGravity(b); if (jumpPressed) { vy = -t("jumpSpeed"); jumping = true; bufferUntil = 0; } }
		if (climbing) { finish(b, mx * t("moveSpeed") / 2, my * t("climbSpeed"), my, false); return; }
		// water
		if (inWater && !swimming && !dashing) { swimming = true; startGravity(b, t("swimGravity")); }
		if (swimming && !inWater) { swimming = false; endGravity(b); }
		if (swimming) {
			vx = toward(vx, mx * t("moveSpeed"), t("airAccel") * dt);
			if (my != 0) vy = my * t("swimSpeed");
			if (jumpPressed) { vy = -t("swimJump"); bufferUntil = 0; }
			if (mx != 0) facing = mx;
			finish(b, vx, Math.min(vy, t("swimMaxFall")), my, false);
			return;
		}
		// dash
		if (dashing && now >= dashUntil) { dashing = false; endGravity(b); }
		if (!dashing && t("dashSpeed") > 0 && dashPressed && now >= dashReady && (onGround || t("airDash") != 0)) {
			dashing = true; startGravity(b, 0);
			dashUntil = now + (long) (t("dashMs") * 1000);
			dashReady = dashUntil + (long) (t("dashCooldownMs") * 1000);
		}
		if (dashing) { finish(b, facing * t("dashSpeed"), 0, my, false); return; }
		// ducking (a brake; a crawl when duckScale < 1)
		ducking = onGround && my > 0;
		if (ducking && t("duckScale") < 1 && !ducked) duckSet(b, true);
		if (!ducking && ducked) duckSet(b, false);
		// running
		if (now >= steerUntil) {
			double target = ducking ? 0 : mx * t("moveSpeed");
			vx = toward(vx, target, (onGround ? t("accel") : t("airAccel")) * dt);
		}
		if (mx != 0) facing = mx;
		// jumps
		boolean canJump = onGround || now < coyoteUntil;
		if (bufferUntil > now && canJump && !jumping) {
			vy = -t("jumpSpeed"); jumping = true; bufferUntil = 0; coyoteUntil = 0; onGround = false;
		} else if (jumpPressed && !canJump && airJumpsLeft > 0) {
			vy = -t("jumpSpeed"); jumping = true; airJumpsLeft--; bufferUntil = 0;
		}
		// walls
		wallSliding = false;
		if (t("wallJumpX") > 0 && !onGround) {
			int side = mx != 0 ? mx : facing;
			double[] n = new double[2];
			int h = ray(c[0], c[1], c[0] + side * (hw + 4), c[1], n, b.handle);
			if (h != 0 && Math.abs(n[0]) > 0.7) {
				if (mx == side && t("wallSlideMax") > 0 && vy > t("wallSlideMax")) { vy = t("wallSlideMax"); wallSliding = true; }
				if (jumpPressed) {
					vx = -side * t("wallJumpX");
					vy = -(t("wallJumpY") > 0 ? t("wallJumpY") : t("jumpSpeed"));
					jumping = true; bufferUntil = 0; facing = -side;
					steerUntil = now + 150_000;
				}
			}
		}
		if (jumpReleased && jumping && vy < 0) vy *= t("jumpCut");
		// the solver's rebound off flat ground after a landing
		if (onGround && !jumping && vy < 0) vy = 0;
		finish(b, vx, Math.min(vy, t("maxFall")), my, true);
	}
	private static double toward(double v, double target, double step) {
		return v < target ? Math.min(target, v + step) : Math.max(target, v - step);
	}
	/** The velocity written (with a moving platform's carried), the state and the art */
	private void finish(Physics2D.Body b, double vx, double vy, int my, boolean carry) {
		carryX = 0;
		if (carry && onGround && t("platformCarry") != 0 && groundHandle > 0) {
			Physics2D.Body g = p.bodyOfHandle(groundHandle);
			if (g != null && g.type == 1) { carryX = p.call("hz_vx", groundHandle) * p.scale; if (!jumping) vy = -p.call("hz_vy", groundHandle) * p.scale; }
		}
		if (control || hurtStart >= 0 || vy != -p.call("hz_vy", b.handle) * p.scale)
			p.call("hz_set_velocity", b.handle, (vx + carryX) / p.scale, -vy / p.scale);
		state = dashing ? "dash" : climbing ? "climb" : swimming ? "swim" : hurtStart >= 0 ? "hurt" : wallSliding ? "wallslide"
			: onGround && my > 0 ? "duck" : landFrame ? "land" : !onGround && vy < 0 ? "jump" : !onGround ? "fall" : Math.abs(vx) > 20 ? "run" : "idle";
		showState();
	}
	private void showState() {
		if (art == null || (!control && hurtStart < 0)) return;
		String anim = anim(state);
		if (anim != null && !anim.equals(shownAnim)) { p.sprites.play(art, anim); shownAnim = anim; }
		p.sprites.flip(art, facing < 0);
	}
	private String anim(String s) {
		String a = anims.get(s);
		if (a != null) return a;
		return switch (s) {
			case "fall", "land" -> anims.getOrDefault("jump", anims.get("idle"));
			case "duck" -> anims.get("idle");
			case "climb", "hurt" -> anims.getOrDefault("jump", anims.get("idle"));
			case "swim", "wallslide" -> anim("fall");
			case "dash" -> anims.get("run");
			default -> anims.get("idle");
		};
	}
	/** The crawl: the capsule made duckScale × as tall with the feet where they are; standing again needs room above */
	private boolean duckSet(Physics2D.Body b, boolean down) {
		if (t("duckScale") >= 1 || down == ducked) return false;
		double[] c = centre(b);
		if (down) {
			double h = Math.max(4, standHeight * t("duckScale"));
			duckDelta = (standHeight - h) / 2;
			b.shapeW = part.width; b.shapeH = h;
			p.rebuild(b);
			p.moveTo(b, c[0], c[1] + duckDelta, 0);
			ducked = true;
		} else {
			double[] n = new double[2];
			double top = c[1] - halfH();
			if (ray(c[0], top - 1, c[0], top - 2 * duckDelta - 2, n, b.handle) != 0) return false; // (no headroom)
			b.shapeW = -1; b.shapeH = -1;
			p.rebuild(b);
			p.moveTo(b, c[0], c[1] - duckDelta, 0);
			ducked = false; duckDelta = 0;
		}
		p.call("hz_set_friction", b.handle, 0.08); p.call("hz_set_restitution", b.handle, 0);
		return true;
	}

	String word(String w, Physics2D.Args a) throws xTalkException {
		switch (w) {
			case "b2kplayermake" -> {
				p.ensureWorld(a.card);
				double x = a.number(0, p.stack.width / 2.0), y = a.number(1, p.stack.height / 2.0), wd = Math.max(4, a.number(2, 32)), ht = Math.max(4, a.number(3, 48));
				OShape host = p.makeShape("capsule", x, y, wd, ht, "gold", a.card);
				if (!a.empty(4)) {
					host.fillColor = null; host.strokeColor = null;
					String sprite = p.sprites.spriteOn(a.text(4), host, a.card);
					if (sprite == null) { host.fillColor = Physics2D.colour("gold"); host.strokeColor = new java.awt.Color(20, 20, 24); }
				}
				attach(host);
				Physics2D.Body b = body();
				if (b != null) b.spawned = true;
				return host.getLongId();
			}
			case "b2kplayerattach" -> attach(p.part(a, 0));
			case "b2kplayeranims" -> {
				String[] keys = {"idle", "run", "jump", "fall", "land", "duck", "climb", "hurt", "swim", "wall", "dash"};
				anims.clear();
				for (int i = 0; i < keys.length; i++) if (!a.empty(i)) anims.put(keys[i].equals("wall") ? "wallslide" : keys[i], a.text(i).trim());
				shownAnim = null;
				resolveArt();
			}
			case "b2kplayerset" -> { String k = a.text(0).trim().toLowerCase(Locale.ROOT); if (DEFAULTS.containsKey(k)) tune.put(k, a.number(1, DEFAULTS.get(k))); }
			case "b2kplayerrespawn" -> {
				Physics2D.Body b = body();
				if (b != null) {
					if (ducked) duckSet(b, false);
					double[] c = centre(b);
					p.moveTo(b, a.number(0, c[0]), a.number(1, c[1]), 0);
					p.call("hz_set_velocity", b.handle, 0, 0);
					endGravity(b); restoreMask(b);
					climbing = swimming = dashing = jumping = false; hurtStart = -1; invulnUntil = 0; bufferUntil = 0; carryX = 0;
					airJumpsLeft = (int) t("airJumps"); state = "idle"; shownAnim = null;
				}
			}
			case "b2kplayerjump" -> {
				Physics2D.Body b = body();
				if (b != null) {
					double vx = p.call("hz_vx", b.handle);
					p.call("hz_set_velocity", b.handle, vx, a.number(0, t("jumpSpeed")) / p.scale);
					jumping = true; onGround = false; coyoteUntil = 0;
				}
			}
			case "b2kplayeraddladder", "b2kplayeraddwater" -> {
				double x1 = a.number(0, 0), y1 = a.number(1, 0), x2 = a.number(2, 0), y2 = a.number(3, 0);
				(w.endsWith("ladder") ? ladders : waters).add(new double[]{Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2), Math.max(y1, y2)});
			}
			case "b2kplayerhurt" -> {
				Physics2D.Body b = body();
				if (b != null && hurtStart < 0 && p.simUs >= invulnUntil) {
					double[] c = centre(b);
					int away = a.empty(0) ? -facing : c[0] >= a.number(0, c[0]) ? 1 : -1;
					endGravity(b); climbing = swimming = dashing = false;
					hurtStart = p.simUs; jumping = false;
					p.call("hz_set_velocity", b.handle, away * t("hurtPopX") / p.scale, t("hurtPopY") / p.scale);
					state = "hurt"; showState();
				}
			}
			case "b2kplayercontrol" -> { control = a.bool(0); hurtStart = -1; shownAnim = null; if (control) showState(); }
			case "b2kplayerremove" -> forget(true);
			case "b2kplayertick" -> tick();
			case "b2kplayerduckset" -> { Physics2D.Body b = body(); if (b != null) duckSet(b, a.bool(0)); }
			case "b2kplayerstandup" -> { Physics2D.Body b = body(); if (b != null && ducked) duckSet(b, false); }
			case "b2kplayerresolveart" -> resolveArt();
			case "b2kplayertunecache" -> { }
			case "b2kplayerget" -> { Double v = tune.get(a.text(0).trim().toLowerCase(Locale.ROOT)); return v == null ? "" : Physics2D.num(v); }
			case "b2kplayerdefault" -> { Double v = DEFAULTS.get(a.text(0).trim().toLowerCase(Locale.ROOT)); return v == null ? "" : Physics2D.num(v); }
			case "b2kplayeronground" -> { return Physics2D.bool(onGround); }
			case "b2kplayerstate" -> { return state; }
			case "b2kplayerfacing" -> { return Integer.toString(facing); }
			case "b2kplayerhalfh" -> { return Physics2D.num(halfH()); }
			case "b2kplayerhalfw" -> { return Physics2D.num(halfW()); }
			case "b2kplayerinladder", "b2kplayerinwater" -> {
				Physics2D.Body b = body();
				if (b == null) return "false";
				double[] c = centre(b);
				return Physics2D.bool(inside(w.endsWith("ladder") ? ladders : waters, c[0], c[1]));
			}
			case "b2kplayerhurtis" -> { return Physics2D.bool(hurtStart >= 0 || p.simUs < invulnUntil); }
			case "b2kplayer" -> { return part == null ? "" : part.getLongId(); }
			case "b2kplayersprite" -> { return art == null ? "" : art.getLongId(); }
			default -> { return null; }
		}
		return "";
	}
}
