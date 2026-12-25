import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;

/**
 * What a stack's timelines and card animations give its parts, 3D nodes and card at chosen times, as HyperZebra's player
 * gives them (GodotInteropTest's timeline checks: tests/data/godot/timeline.gd prints the same from the Godot runtime).
 * <pre>
 *   java TimelineDump plan &lt;stack&gt;            the steps: each card animation and timeline sought to times through it
 *   java TimelineDump run &lt;stack&gt; &lt;steps file&gt;  the steps run, what they give printed
 *   java TimelineDump checks &lt;folder&gt; [steps]     the checks stack written there (its path), or its own steps
 * </pre>
 * Steps, one a line: {@code go:<card id>} (go to the card), {@code msg:<line>} (a line run as the message box runs it),
 * {@code eval:<expression>} (its value: "VAL <value>"), {@code wait:<ms>} (the clock on by that much, the player running),
 * {@code dump:<label>} ("DUMP <label>", then a line a part: "P
 * bg|type|id" and the corners of its rectangle as drawn, its opacity, whether it shows, the fill, stroke and text colours
 * and the icon a timeline gives it (-1 and none: its own); then a line a value the timelines give a 3D node or the card:
 * "N bg|type|id PROPERTY x,y,z").
 */
public class TimelineDump {
	public static void main(String[] args) throws Exception {
		if (args[0].equals("checks")) {
			// (the checks stack written into a folder: its path; then its steps after the plan, with "steps")
			if (args.length > 2) for (String s : checkSteps()) System.out.println(s);
			else if (args.length > 1 && args[1].equals("first")) System.out.println(CHECK_FIRST);
			else System.out.println(checksStack(Path.of(args[1])));
			return;
		}
		PlayerSim sim = PlayerSim.open(args[1]);
		OStack stack = HZ.stack();
		if (args[0].equals("plan")) {
			for (String s : plan(stack)) System.out.println(s);
			return;
		}
		StringBuilder out = new StringBuilder();
		for (String step : Files.readAllLines(Path.of(args[2]), StandardCharsets.UTF_8)) {
			if (step.isBlank()) continue;
			String kind = step.substring(0, step.indexOf(':')), what = step.substring(step.indexOf(':') + 1);
			int posts = sim.posts.size();
			switch (kind) {
				case "go" -> CorePlayerTest.msg(sim, "go to card id " + what);
				case "msg" -> CorePlayerTest.msg(sim, what);
				case "eval" -> {
					CorePlayerTest.msg(sim, "put " + what);
					String value = "";
					for (int i = sim.posts.size() - 1; i >= posts; i--) if (sim.posts.get(i).startsWith("msg: ")) { value = sim.posts.get(i).substring(5); break; }
					out.append("VAL ").append(value).append('\n');
				}
				case "dump" -> dump(out, stack, what);
				case "wait" -> {
					// (the player's clock on by this many ms, the loop turning meanwhile: cues and triggers come as they would)
					long end = sim.now + Long.parseLong(what.trim()) * 1_000_000L;
					while (sim.now < end) {
						long before = sim.now;
						sim.turns(1);
						if (sim.now == before) sim.now += 1_000_000L;
					}
					sim.turns(5);
				}
				default -> throw new IllegalArgumentException(step);
			}
			for (int i = posts; i < sim.posts.size(); i++) {
				String p = sim.posts.get(i);
				if (p.toLowerCase(Locale.ROOT).contains("error")) out.append("ERR ").append(step).append(": ").append(p).append('\n');
			}
		}
		System.out.print(out);
		System.out.flush();
		System.exit(0);
	}

	static String quoted(String name) { return "\"" + name + "\""; }

	/** The stack's handlers the steps use (its own scripts are taken out): the result of animation status or time of a card
	 *  animation or timeline (in a handler: the message box leaves no result), and the words that ask for the sound's
	 *  analysis (the export puts it in for scripts that do) */
	static final String SCRIPT = String.join("\n",
		"function timelineAsk act, nm, sc",
		"  if sc is empty then",
		"    if act is \"status\" then animation status nm",
		"    else animation time nm",
		"  else if sc is \"card\" then",
		"    if act is \"status\" then animation status nm of this card",
		"    else animation time nm of this card",
		"  else",
		"    if act is \"status\" then animation status nm of this stack",
		"    else animation time nm of this stack",
		"  end if",
		"  return the result",
		"end timelineAsk",
		"on timelineCheckAnalysis",
		"  get audioLevel(\"x\") && audioBands(2, \"x\")",
		"  set the volume of track \"x\" of animation \"x\" of this stack to 100",
		"end timelineCheckAnalysis", "");

	static String ask(String action, String name, String of) {
		return "timelineAsk(" + quoted(action) + ", " + quoted(name) + ", " + quoted(of) + ")";
	}

	/** Times through a length (ms): its start and end, ten between (a little past the even steps, between keys) */
	static List<Integer> times(long length, int between) {
		Set<Integer> t = new LinkedHashSet<>();
		t.add(0);
		t.add(1);
		for (int i = 1; i <= between; i++) t.add((int) Math.min(length, length * i / (between + 1) + 13));
		t.add((int) Math.max(0, length - 1));
		t.add((int) length);
		return new ArrayList<>(new java.util.TreeSet<>(t));
	}

	/** Each card animation of each card and each timeline sought to times through it, the others stopped meanwhile */
	static List<String> plan(OStack stack) {
		List<String> steps = new ArrayList<>();
		Set<Integer> stackCards = new LinkedHashSet<>();
		for (Show.Def d : stack.shows) for (Show.Motion m : d.motions()) stackCards.add(m.card());
		boolean big = 0 < stack.shows.stream().mapToInt(d -> d.motions().size()).sum() / 500;
		boolean first = true;
		for (int id : new ArrayList<>(stack.cardIdList)) {
			OCard cd = stack.GetCardbyId(id);
			if (cd == null) continue;
			boolean stackHere = stackCards.contains(cd.id) || first && !stack.shows.isEmpty();
			if (cd.timelines.isEmpty() && cd.shows.isEmpty() && !stackHere) continue;
			first = false;
			steps.add("go:" + cd.id);
			for (Timeline.Clip c : cd.timelines) steps.add("msg:animation reset " + quoted(c.name()));
			for (Show.Def d : cd.shows) steps.add("msg:animation stop " + quoted(d.name()) + " of this card");
			for (Show.Def d : stack.shows) steps.add("msg:animation stop " + quoted(d.name()) + " of this stack");
			// (a card of many parts: a few of its card animations at a few times, so the check stays short)
			int parts = cd.stacking().size() + (cd.bg == null ? 0 : cd.bg.stacking().size());
			List<Timeline.Clip> clips = parts > 300 ? cd.timelines.subList(0, Math.min(4, cd.timelines.size())) : cd.timelines;
			for (Timeline.Clip c : clips) {
				long length = c.repeat() == 0 ? c.delay() + 2L * c.duration() : c.playbackEnd() / 1000;
				for (int t : times(length, parts > 300 ? 3 : 10)) {
					steps.add("msg:animation seek " + quoted(c.name()) + " to " + t);
					steps.add("dump:clip " + c.name() + " @" + t);
					steps.add("eval:" + ask("status", c.name(), ""));
				}
				steps.add("msg:animation reset " + quoted(c.name()));
			}
			for (Show.Def d : cd.shows) show(steps, d, "card", big);
			if (stackHere) for (Show.Def d : stack.shows) show(steps, d, "stack", big);
		}
		return steps;
	}

	static void show(List<String> steps, Show.Def d, String of, boolean big) {
		String n = quoted(d.name());
		boolean sounds = d.bgm() != null || !d.sounds().isEmpty();
		for (int t : times(d.duration(), big ? 6 : 10)) {
			steps.add("msg:animation seek " + n + " of this " + of + " to " + t);
			steps.add("dump:" + of + " timeline " + d.name() + " @" + t);
			steps.add("eval:the beat of this " + of);
			steps.add("eval:" + ask("time", d.name(), of) + " & \"/\" & " + ask("status", d.name(), of));
			if (sounds) {
				steps.add("eval:audioLevel() & \"/\" & audioOnset() & \"/\" & audioBands(8)");
				steps.add("eval:audioBands(32)");
				for (String track : d.trackNames()) {
					steps.add("eval:audioLevel(" + quoted(track) + ") & \"/\" & audioBands(4, " + quoted(track) + ")");
					break;
				}
			}
		}
		for (String track : d.trackNames()) {
			String ref = "track " + quoted(track) + " of animation " + n + " of this " + of;
			steps.add("msg:set the volume of " + ref + " to 70");
			steps.add("msg:set the pan of " + ref + " to -25.6");
			steps.add("eval:the volume of " + ref + " & \",\" & the pan of " + ref);
			steps.add("msg:set the volume of " + ref + " to 100");
			steps.add("msg:set the pan of " + ref + " to 0");
			steps.add("eval:the volume of " + ref + " & \",\" & the pan of " + ref);
			break;
		}
		steps.add("msg:animation stop " + n + " of this " + of);
		steps.add("eval:" + ask("status", d.name(), of));
	}

	static String f(double v) { return String.format(Locale.ROOT, "%.3f", v); }

	static void dump(StringBuilder out, OStack stack, String label) {
		OCard cd = stack.curCard;
		out.append("DUMP ").append(label).append('\n');
		TreeMap<String, String> parts = new TreeMap<>();
		List<OObject> all = new ArrayList<>();
		if (cd.bg != null) all.addAll(cd.bg.stacking());
		all.addAll(cd.stacking());
		for (OObject p : all) {
			if (!Timeline.Target.supports(p)) continue;
			Timeline.Target t = Timeline.Target.of(p);
			if (!Set.of("button", "field", "shape").contains(t.type())) continue;
			AnimationSession.Pose pose = stack.animations.pose(p, cd);
			PartTransform m = pose.transform;
			double l = p.left, tp = p.top, r = p.left + p.width, b = p.top + p.height;
			StringBuilder s = new StringBuilder("P ").append(t.background()).append('|').append(t.type()).append('|').append(t.id());
			for (double[] c : new double[][] {{l, tp}, {r, tp}, {r, b}, {l, b}})
				s.append(' ').append(f(m.px(c[0], c[1]))).append(',').append(f(m.py(c[0], c[1])));
			s.append(" a=").append(f(pose.alpha)).append(" v=").append(pose.visible ? 1 : 0).append(" f=").append(pose.fill)
				.append(" s=").append(pose.stroke).append(" t=").append(pose.text).append(" i=")
				.append(pose.icon == AnimationSession.Pose.NO_ICON ? "none" : Integer.toString(pose.icon))
				.append(" e=").append(effects(AnimationSession.effects(p)));
			parts.put(s.toString(), "");
		}
		// the panels: shown or not, and their effects as drawn now
		for (OCardBase owner : cd.bg == null ? List.<OCardBase>of(cd) : List.of(cd.bg, cd))
			for (OPanel pn : owner.panelList)
				parts.put("G " + (owner == cd ? 0 : owner.id) + "|panel|" + pn.id + " v=" + (pn.getVisible() ? 1 : 0)
					+ " e=" + effects(AnimationSession.effects(pn)), "");
		parts.put("C e=" + effects(AnimationSession.effects(cd)), "");
		for (String s : parts.keySet()) out.append(s).append('\n');
		TreeMap<String, String> values = new TreeMap<>();
		Set<Timeline.Target> targets = new LinkedHashSet<>();
		List<Show.Def> defs = new ArrayList<>(stack.shows);
		defs.addAll(cd.shows);
		for (Show.Def d : defs) for (Show.Motion mo : d.motions()) {
			Timeline.Target t = mo.track().target();
			if (t.type().equals(Timeline.NODE3D) || t.type().equals(Timeline.CARD)) targets.add(t);
		}
		for (Timeline.Target t : targets) {
			var v = stack.animations.showValues(cd, t);
			if (v == null) continue;
			for (var e : v.entrySet())
				values.put("N " + t.background() + "|" + t.type() + "|" + t.id() + " " + e.getKey().name() + " " + f(e.getValue().x()) + ","
					+ f(e.getValue().y()) + "," + f(e.getValue().z()), "");
		}
		// the 3D models' expressions: the names and weights now (the property's with the timelines'), and the morph weights drawn
		// (glTF node:target: the clip's or at rest, the expression's added; a figure's node 0 its morphs)
		Scene3DPart part3 = Scene3DPanorama.shown(cd);
		if (part3 != null) {
			Node3DTrack.prepare(part3, part3.shownNodes());
			for (ONode3D n : part3.shownNodes()) {
				List<String> names = Expressions3D.names(n);
				if (names == null) continue;
				StringBuilder x = new StringBuilder("X " + n.id);
				for (var e : new TreeMap<>(Expressions3D.current(n, names)).entrySet()) x.append(' ').append(e.getKey()).append('=').append(f(e.getValue()));
				Presets3D.Made made = Scene3DFigures.figure(n);
				GltfAnimation rig = made != null ? made.rig : n.model().animation;
				int clip = n.animation.isEmpty() ? -1 : rig.clip(n.animation);
				float time = n.clipTime();
				GltfAnimation.Adjust adjust = made != null ? Scene3DFigures.adjust(n, made, clip, time)
					: Expressions3D.adjust(n.model(), Expressions3D.current(n, names));
				float[][][] got = {null};
				StringBuilder hands = new StringBuilder();
				rig.worlds(clip, time, (t, r, s, w) -> {
					if (adjust != null) adjust.adjust(t, r, s, w);
					got[0] = w;
					// a person's finger bones as they are turned now (the clip's, the hand pose's put over it), w ≥ 0
					if (made != null && made.handPoses != null)
						for (int b = 0; b < made.bones.size(); b++) {
							String bn = made.bones.get(b);
							if (!bn.matches(".*(Thumb|Index|Middle|Ring|Little).*")) continue;
							float[] q = r[b + 1];
							float g = q[3] < 0 ? -1 : 1;
							hands.append(' ').append(bn).append('=').append(f(g * q[0])).append(',').append(f(g * q[1])).append(',')
								.append(f(g * q[2])).append(',').append(f(g * q[3]));
						}
				});
				x.append(" W");
				for (int i = 0; i < got[0].length; i++)
					if (got[0][i] != null) for (int k = 0; k < got[0][i].length; k++) x.append(' ').append(i).append(':').append(k).append('=').append(f(got[0][i][k]));
				if (hands.length() > 0) x.append(" H").append(hands);
				values.put(x.toString(), "");
			}
		}
		for (String s : values.keySet()) out.append(s).append('\n');
	}

	/** Display effects as the dump has them: their text (its line breaks as \\n) and strength */
	static String effects(VisualEffects e) {
		return e.text.replace("\n", "\\n") + "@" + f(e.strength);
	}

	// ------------------------------------------------------------------ a stack made for what the samples do not have

	/** The checks stack's own handlers (with SCRIPT): the cues and card openings a timeline brings, logged in order */
	static final String CHECK_SCRIPT = String.join("\n",
		"global gLog",
		"on animationMarker tl, mk, ms",
		"  put \"M:\" & tl & \":\" & mk & \"@\" & ms & \" \" after gLog",
		"end animationMarker",
		"on animationBeat tl, bar, beat",
		"  put \"B:\" & tl & \":\" & bar & \".\" & beat & \" \" after gLog",
		"end animationBeat",
		"on openCard",
		"  put \"O:\" & the short name of this card & \" \" after gLog",
		"end openCard",
		"function theLog",
		"  get gLog",
		"  put empty into gLog",
		"  return it",
		"end theLog", "");

	static String argb(long c) { return Double.toString((double) c); }
	static String key(int ms, double x, double y, String curve) {
		return "<key ms=\"" + ms + "\" x=\"" + x + "\" y=\"" + y + "\" curve=\"" + curve + "\"></key>";
	}
	static String key(int ms, String x, String curve) {
		return "<key ms=\"" + ms + "\" x=\"" + x + "\" y=\"0.0\" curve=\"" + curve + "\"></key>";
	}
	static String track(int bg, String type, int id, String property, String... keys) {
		return "<track background=\"" + bg + "\" type=\"" + type + "\" id=\"" + id + "\" property=\"" + property + "\">"
			+ String.join("", keys) + "</track>";
	}
	static String face(int id, String channel, String... keys) {
		return "<track background=\"0\" type=\"node3d\" id=\"" + id + "\" property=\"EXPRESSION3D\" channel=\"" + channel + "\">"
			+ String.join("", keys) + "</track>";
	}
	static String part(String type, int id, String name, int l, int t, int r, int b, String more) {
		return "\t\t<part>\n\t\t\t<id>" + id + "</id>\n\t\t\t<type>" + type + "</type>\n\t\t\t<visible> <true /> </visible>\n"
			+ "\t\t\t<rect>\n\t\t\t\t<left>" + l + "</left>\n\t\t\t\t<top>" + t + "</top>\n\t\t\t\t<right>" + r + "</right>\n"
			+ "\t\t\t\t<bottom>" + b + "</bottom>\n\t\t\t</rect>\n" + more
			+ "\t\t\t<textSize>12</textSize>\n\t\t\t<name>" + name + "</name>\n\t\t\t<script></script>\n\t\t</part>\n";
	}
	static String button(int id, String name, int l, int t, int r, int b, int icon) {
		return part("button", id, name, l, t, r, b, "\t\t\t<style>rectangle</style>\n\t\t\t<showName> <true /> </showName>\n"
			+ "\t\t\t<autoHighlight> <false /> </autoHighlight>\n\t\t\t<icon>" + icon + "</icon>\n");
	}
	static String layer(String tag, int id, String name, String bg, String inside) {
		return "\t<" + tag + ">\n\t\t<id>" + id + "</id>\n\t\t<bitmap></bitmap>\n" + (bg != null ? "\t\t<background>" + bg + "</background>\n" : "")
			+ inside + "\t\t<name>" + name + "</name>\n\t\t<script></script>\n\t</" + tag + ">\n";
	}

	/**
	 * "Timeline Checks.hzb" (a stack folder) in dir: what the sample stacks do not have. Card animations on card 200 with
	 * each curve (overshoot too), turning, size, opacity, hiding; fill, stroke, text colour and icon frames; a motion
	 * along a guide that turns with it at changing speed, with markers; a background button moved on each opening; a click
	 * on a button and the card's idle starting one each. Timelines of card 201: one with a tempo and markers, one that
	 * starts when the card opens, one a button's click starts. Timelines of the stack: one that starts with the stack, one
	 * with a tempo, markers and card switches. The handlers log the cues and card openings ({@link #CHECK_SCRIPT}).
	 */
	/**
	 * A face with expressions (VRM 1.0) for card 204: node 0 "Head" holding node 1 "Face" (mesh 0: a quad with three targets,
	 * the top up, the bottom left corner left, the top left corner forward; weights at rest 0, 0, 0.25) and node 2 "Brow" (mesh
	 * 1: a quad with one target, the top up). Expressions aa (Face 0), blinkLeft (Face 1), blinkRight (Brow 0) and a custom
	 * Pout (Face 2 at half); clip "Talk" moves Face's first weight from 0 to 1 in a second (the others as at rest).
	 */
	static byte[] faceGlb() {
		GltfAnimationTest.Bin b = new GltfAnimationTest.Bin();
		int pos = b.floats(new float[] {-0.5f, -0.5f, 0, 0.5f, -0.5f, 0, 0.5f, 0.5f, 0, -0.5f, 0.5f, 0}, "VEC3");
		int nrm = b.floats(new float[] {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1}, "VEC3");
		int idx = b.shorts(new int[] {0, 1, 2, 0, 2, 3}, "SCALAR");
		int up = b.floats(new float[] {0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 0}, "VEC3");
		int left = b.floats(new float[] {-1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}, "VEC3");
		int forward = b.floats(new float[] {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1}, "VEC3");
		int times = b.floats(new float[] {0, 1}, "SCALAR");
		int values = b.floats(new float[] {0, 0, 0.25f, 1, 0, 0.25f}, "SCALAR");
		b.accessors.set(pos, b.accessors.get(pos).replace("}", ",\"min\":[-0.5,-0.5,0],\"max\":[0.5,0.5,0]}"));
		b.accessors.set(times, b.accessors.get(times).replace("}", ",\"min\":[0],\"max\":[1]}"));
		byte[] bin = b.out.toByteArray();
		String prim = "{\"attributes\":{\"POSITION\":" + pos + ",\"NORMAL\":" + nrm + "},\"indices\":" + idx + ",\"targets\":[";
		String json = "{\"asset\":{\"version\":\"2.0\"},\"extensionsUsed\":[\"VRMC_vrm\"],"
			+ "\"extensions\":{\"VRMC_vrm\":{\"specVersion\":\"1.0\",\"expressions\":{\"preset\":{"
			+ "\"aa\":{\"morphTargetBinds\":[{\"node\":1,\"index\":0,\"weight\":1}]},"
			+ "\"blinkLeft\":{\"morphTargetBinds\":[{\"node\":1,\"index\":1,\"weight\":1}]},"
			+ "\"blinkRight\":{\"morphTargetBinds\":[{\"node\":2,\"index\":0,\"weight\":1}]}},"
			+ "\"custom\":{\"Pout\":{\"morphTargetBinds\":[{\"node\":1,\"index\":2,\"weight\":0.5}]}}}}},"
			+ "\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
			+ "\"nodes\":[{\"name\":\"Head\",\"children\":[1,2]},{\"name\":\"Face\",\"mesh\":0},{\"name\":\"Brow\",\"mesh\":1,\"translation\":[0,1.2,0]}],"
			+ "\"meshes\":[{\"primitives\":[" + prim + "{\"POSITION\":" + up + "},{\"POSITION\":" + left + "},{\"POSITION\":" + forward + "}]}],"
			+ "\"weights\":[0,0,0.25]},{\"primitives\":[" + prim + "{\"POSITION\":" + up + "}]}]}],"
			+ "\"animations\":[{\"name\":\"Talk\",\"channels\":[{\"sampler\":0,\"target\":{\"node\":1,\"path\":\"weights\"}}],"
			+ "\"samplers\":[{\"input\":" + times + ",\"output\":" + values + ",\"interpolation\":\"LINEAR\"}]}],"
			+ "\"accessors\":[" + String.join(",", b.accessors) + "],\"bufferViews\":[" + String.join(",", b.views) + "],"
			+ "\"buffers\":[{\"byteLength\":" + bin.length + "}]}";
		return GltfTest.glb(json, bin);
	}

	static String hex(byte[] bytes) throws Exception {
		StringBuilder s = new StringBuilder();
		for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(bytes)) s.append(String.format("%02x", x));
		return s.toString();
	}

	static Path checksStack(Path dir) throws Exception {
		Path st = dir.resolve("Timeline Checks.hzb");
		Files.createDirectories(st);
		byte[] face = faceGlb();
		String faceAsset = "assets/3d/" + hex(face) + ".glb";
		Files.createDirectories(st.resolve("assets/3d"));
		Files.write(st.resolve(faceAsset), face);
		String dog = Presets3D.recipe("figure/dog", null).canonical();
		String kid = Presets3D.recipe("figure/human height 1.3, heads 5, hair short, top tshirt", null).canonical();
		for (int[] icon : new int[][] {{16000, 0xFF2266AA}, {16001, 0xFFAA4422}}) {
			java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) im.setRGB(x, y, (x / 8 + y / 8) % 2 == 0 ? icon[1] : 0xFFFFFFFF);
			javax.imageio.ImageIO.write(im, "png", st.resolve("icon-" + icon[0] + ".png").toFile());
		}
		String clips = "\t\t<timelines>"
			+ "<timeline name=\"Curves\" duration=\"1200\" delay=\"0\" repeat=\"1\" trigger=\"SCRIPT\">"
			+ track(0, "button", 1, "POSITION", key(0, 80, 60, "HOLD"), key(200, 120, 60, "LINEAR"), key(400, 160, 80, "EASE"),
				key(600, 200, 100, "EASE_IN"), key(800, 240, 120, "EASE_OUT"), key(1000, 280, 140, "OVERSHOOT"), key(1200, 320, 160, "LINEAR"))
			+ track(0, "button", 1, "ROTATION", key(0, 0, 0, "EASE"), key(1200, 180, 0, "LINEAR"))
			+ track(0, "button", 1, "SCALE", key(0, 100, 100, "OVERSHOOT"), key(1200, 150, 60, "LINEAR"))
			+ track(0, "button", 1, "OPACITY", key(0, 100, 0, "LINEAR"), key(1200, 25, 0, "LINEAR"))
			+ track(0, "button", 1, "VISIBLE", key(0, 1, 0, "HOLD"), key(700, 0, 0, "HOLD"), key(1100, 1, 0, "HOLD"))
			+ "</timeline>"
			+ "<timeline name=\"Colours\" duration=\"1000\" delay=\"0\" repeat=\"2\" trigger=\"SCRIPT\">"
			+ track(0, "shape", 1000, "FILL", key(0, argb(0xFF3366CCL), "LINEAR"), key(1000, argb(0xFFFFCC00L), "LINEAR"))
			+ track(0, "shape", 1000, "STROKE", key(0, argb(0xFF000000L), "EASE"), key(1000, argb(0x80FF0000L), "LINEAR"))
			+ track(0, "field", 2, "TEXT_COLOR", key(0, argb(0xFF000000L), "LINEAR"), key(1000, argb(0xFF0099FFL), "LINEAR"))
			+ track(0, "button", 3, "ICON", key(0, "16001", "HOLD"), key(500, "16000", "HOLD"), key(900, "16001", "HOLD"))
			+ "</timeline>"
			+ "<timeline name=\"Path\" duration=\"1500\" delay=\"200\" repeat=\"1\" trigger=\"SCRIPT\">"
			+ "<marker ms=\"300\" name=\"p1\"></marker><marker ms=\"900\" name=\"p2\"></marker>"
			+ "<track background=\"0\" type=\"shape\" id=\"1002\" property=\"PATH\"><path background=\"0\" type=\"shape\" id=\"1001\""
			+ " constantSpeed=\"false\" tangent=\"true\" x=\"0.0\" y=\"0.0\"></path>" + key(0, 0, 0, "EASE") + key(1500, 100, 0, "LINEAR") + "</track>"
			+ "</timeline>"
			+ "<timeline name=\"BgMove\" duration=\"800\" delay=\"0\" repeat=\"1\" trigger=\"OPEN_CARD_EACH\">"
			+ track(2000, "button", 1, "POSITION", key(0, 60, 360, "EASE_OUT"), key(800, 300, 360, "LINEAR"))
			+ track(2000, "button", 1, "OPACITY", key(0, 50, 0, "LINEAR"), key(800, 100, 0, "LINEAR"))
			+ "</timeline>"
			+ "<timeline name=\"Spin\" duration=\"600\" delay=\"0\" repeat=\"1\" trigger=\"MOUSE_UP\">"
			+ "<source background=\"0\" type=\"button\" id=\"1\"></source>"
			+ track(0, "shape", 1000, "ROTATION", key(0, 0, 0, "LINEAR"), key(600, 90, 0, "LINEAR"))
			+ "</timeline>"
			+ "<timeline name=\"Breathe\" duration=\"1000\" delay=\"0\" repeat=\"0\" trigger=\"IDLE\">"
			+ track(0, "field", 2, "SCALE", key(0, 100, 100, "EASE"), key(500, 120, 120, "EASE"), key(1000, 110, 110, "LINEAR"))
			+ "</timeline>"
			+ "</timelines>\n";
		String clipParts = button(1, "Ball", 40, 40, 120, 80, 0)
			+ part("field", 2, "Label", 200, 40, 360, 80, "\t\t\t<lockText> <true /> </lockText>\n\t\t\t<style>rectangle</style>\n")
			+ button(3, "Pic", 400, 120, 464, 184, 16000)
			+ "\t\t<shape id=\"1000\" name=\"Box\" kind=\"rectangle\" x=\"400\" y=\"40\" width=\"80\" height=\"60\" fill=\"#FF3366CC\" stroke=\"#FF000000\" strokeWidth=\"2\"></shape>\n"
			+ "\t\t<shape id=\"1001\" name=\"Guide\" kind=\"motionPath\" x=\"0\" y=\"0\" width=\"640\" height=\"400\" pathGuide=\"true\""
			+ " path=\"M 60,300 C 160,200 260,200 360,300 C 460,400 560,380 600,250\" fill=\"none\" stroke=\"#FF999999\"></shape>\n"
			+ "\t\t<shape id=\"1002\" name=\"Rider\" kind=\"ellipse\" x=\"50\" y=\"290\" width=\"20\" height=\"20\" fill=\"#FFFF8800\"></shape>\n"
			+ "\t\t<content>\n\t\t\t<layer>card</layer>\n\t\t\t<id>2</id>\n\t\t\t<text>Hello</text>\n\t\t</content>\n";
		String cardShows = "\t\t<shows>"
			+ "<show name=\"Cues\" scope=\"card\" start=\"MANUAL\" end=\"3000\"><tempo ms=\"0\" bpm=\"120\" beats=\"4\"></tempo>"
			+ "<motion card=\"0\">" + track(0, "button", 1, "POSITION", key(0, 80, 60, "EASE"), key(3000, 480, 260, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "button", 1, "ROTATION", key(0, 0, 0, "LINEAR"), key(3000, 360, 0, "LINEAR")) + "</motion>"
			+ "<marker ms=\"250\" name=\"m1\"></marker><marker ms=\"1000\" name=\"m2\"></marker><marker ms=\"2250\" name=\"m3\"></marker></show>"
			+ "<show name=\"Auto\" scope=\"card\" start=\"OPEN_CARD\" end=\"2000\">"
			+ "<motion card=\"0\">" + track(0, "field", 2, "OPACITY", key(0, 0, 0, "LINEAR"), key(1500, 100, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "field", 2, "SCALE", key(0, 50, 50, "EASE_OUT"), key(1500, 100, 100, "LINEAR")) + "</motion></show>"
			+ "<show name=\"Clicky\" scope=\"card\" start=\"CLICK\" end=\"1500\"><source background=\"0\" type=\"button\" id=\"3\"></source>"
			+ "<motion card=\"0\">" + track(0, "shape", 1000, "FILL", key(0, argb(0xFFFF0000L), "LINEAR"), key(1200, argb(0xFF0000FFL), "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "shape", 1000, "SCALE", key(0, 100, 100, "OVERSHOOT"), key(1200, 140, 140, "LINEAR")) + "</motion></show>"
			+ "</shows>\n";
		String showParts = button(1, "Star", 40, 40, 120, 80, 0)
			+ part("field", 2, "Caption", 200, 40, 400, 80, "\t\t\t<lockText> <true /> </lockText>\n\t\t\t<style>rectangle</style>\n")
			+ button(3, "Go", 40, 300, 140, 330, 0)
			+ "\t\t<shape id=\"1000\" name=\"Disc\" kind=\"ellipse\" x=\"300\" y=\"200\" width=\"60\" height=\"60\" fill=\"#FF22AA66\"></shape>\n"
			+ "\t\t<content>\n\t\t\t<layer>card</layer>\n\t\t\t<id>2</id>\n\t\t\t<text>Shows</text>\n\t\t</content>\n";
		String stackShows = "\t\t<shows>"
			+ "<show name=\"Opening\" scope=\"stack\" start=\"OPEN_STACK\" end=\"5000\">"
			+ "<motion card=\"200\">" + track(2000, "button", 1, "ROTATION", key(0, 0, 0, "LINEAR"), key(5000, 720, 0, "LINEAR")) + "</motion></show>"
			+ "<show name=\"Story\" scope=\"stack\" start=\"MANUAL\" end=\"4000\"><tempo ms=\"0\" bpm=\"60\" beats=\"3\"></tempo>"
			+ "<motion card=\"202\">" + track(0, "button", 1, "POSITION", key(1500, 80, 60, "EASE"), key(3500, 400, 300, "LINEAR")) + "</motion>"
			+ "<motion card=\"201\">" + track(0, "button", 1, "OPACITY", key(0, 100, 0, "LINEAR"), key(4000, 30, 0, "LINEAR")) + "</motion>"
			+ "<cut ms=\"1500\" card=\"202\" effect=\"dissolve\"></cut><cut ms=\"3500\" card=\"201\"></cut>"
			+ "<marker ms=\"500\" name=\"a\"></marker><marker ms=\"2000\" name=\"b\"></marker></show>"
			+ "</shows>\n";
		// card 203: panels (moved, hidden, shown by a timeline, a click on a part starting one) and display effects (a part's,
		// a panel's, the card's: their own amounts moved, kinds added, screen effects, by card animations and timelines)
		String fxClips = "\t\t<timelines>"
			+ "<timeline name=\"FxClip\" duration=\"1000\" delay=\"0\" repeat=\"1\" trigger=\"SCRIPT\">"
			+ track(0, "button", 3, "HUE", key(0, 0, 0, "LINEAR"), key(1000, 180, 0, "LINEAR"))
			+ track(0, "button", 1, "GRAYSCALE", key(0, 0, 0, "EASE"), key(1000, 100, 0, "LINEAR"))
			+ track(0, "panel", 1, "OPACITY", key(0, 100, 0, "LINEAR"), key(1000, 50, 0, "LINEAR"))
			+ track(0, "panel", 1, "ROTATION", key(0, 0, 0, "LINEAR"), key(1000, 45, 0, "LINEAR"))
			+ "</timeline></timelines>\n";
		String fxShows = "\t\t<shows>"
			+ "<show name=\"PanelMove\" scope=\"card\" start=\"MANUAL\" end=\"2000\">"
			+ "<motion card=\"0\">" + track(0, "panel", 1, "POSITION", key(0, 120, 60, "EASE"), key(2000, 320, 200, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "panel", 1, "SCALE", key(0, 100, 100, "LINEAR"), key(2000, 150, 80, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "panel", 1, "BRIGHTNESS", key(0, 120, 0, "LINEAR"), key(2000, 60, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "panel", 2, "VISIBLE", key(0, 0, 0, "HOLD"), key(1000, 1, 0, "HOLD")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "button", 1, "BLUR", key(0, 2, 0, "LINEAR"), key(2000, 8, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "button", 3, "SEPIA", key(0, 0, 0, "LINEAR"), key(2000, 80, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "button", 3, "RGBSHIFT", key(0, 0, 0, "LINEAR"), key(2000, 10, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "shape", 1000, "INVERT", key(500, 0, 0, "LINEAR"), key(1500, 100, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "card", 0, "SEPIA", key(0, 20, 0, "LINEAR"), key(2000, 60, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + track(0, "card", 0, "PIXELATE", key(0, 1, 0, "LINEAR"), key(2000, 6, 0, "LINEAR")) + "</motion></show>"
			+ "<show name=\"PanelClick\" scope=\"card\" start=\"CLICK\" end=\"1000\"><source background=\"0\" type=\"panel\" id=\"1\"></source>"
			+ "<motion card=\"0\">" + track(0, "button", 3, "OPACITY", key(0, 100, 0, "LINEAR"), key(1000, 20, 0, "LINEAR")) + "</motion></show>"
			+ "</shows>\n";
		String fxParts = "\t\t<effects strength=\"100.0\">sepia 20</effects>\n"
			+ button(1, "A", 40, 40, 120, 80, 0).replace("\t\t\t<textSize>", "\t\t\t<panel>1</panel>\n\t\t\t<effects strength=\"100.0\">blur 2</effects>\n\t\t\t<textSize>")
			+ button(2, "B", 40, 200, 120, 240, 0).replace("\t\t\t<textSize>", "\t\t\t<panel>2</panel>\n\t\t\t<textSize>")
			+ button(3, "Free", 300, 200, 380, 240, 0).replace("\t\t\t<textSize>", "\t\t\t<effects strength=\"80.0\">saturate 150</effects>\n\t\t\t<textSize>")
			+ "\t\t<shape id=\"1000\" name=\"Tag\" panel=\"1\" kind=\"rectangle\" x=\"140\" y=\"40\" width=\"60\" height=\"40\" fill=\"#FF3366CC\"></shape>\n"
			+ "\t\t<panel id=\"1\" name=\"Group\"><effects strength=\"100.0\">brightness 120</effects></panel>\n"
			+ "\t\t<panel id=\"2\" name=\"Hidden\" visible=\"false\"></panel>\n";
		// card 204: expressions of 3D models (a file model's, VRM 1.0, and a figure's), by the property and by timelines
		String faceShows = "\t\t<shows>"
			+ "<show name=\"Faces\" scope=\"card\" start=\"MANUAL\" end=\"2000\">"
			+ "<motion card=\"0\">" + face(3, "aa", key(0, 0, 0, "LINEAR"), key(2000, 100, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + face(3, "blink", key(500, 0, 0, "EASE"), key(1500, 100, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + face(3, "Pout", key(0, 0, 0, "LINEAR"), key(2000, 40, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + face(4, "まばたき", key(0, 0, 0, "LINEAR"), key(1000, 100, 0, "HOLD"), key(2000, 30, 0, "LINEAR")) + "</motion>"
			+ "<motion card=\"0\">" + face(5, "smile", key(0, 0, 0, "LINEAR"), key(2000, 100, 0, "EASE")) + "</motion>"
			+ "<motion card=\"0\">" + face(5, "open", key(1000, 0, 0, "LINEAR"), key(2000, 70, 0, "LINEAR")) + "</motion>"
			+ "</show></shows>\n";
		String faceScene = "\t\t<world3d>\n<scene3d camera=\"Eye\" ambient=\"#FFFFFFFF\" ambientIntensity=\"0.4\" background=\"#FF202830\" lastNodeId=\"5\">\n"
			+ "<node3d kind=\"camera\" id=\"1\" name=\"Eye\" position=\"0,0.8,4\" rotation=\"0,0,0,1\" fieldOfView=\"40\" near=\"0.05\" far=\"50\"></node3d>\n"
			+ "<node3d kind=\"light\" id=\"2\" name=\"Sun\" position=\"0,0,0\" rotation=\"-0.35836795,0,0,0.9335804\" lightType=\"directional\" color=\"#FFFFFFFF\" intensity=\"1\"></node3d>\n"
			+ "<node3d kind=\"model\" id=\"3\" name=\"Face\" position=\"-1,0,0\" rotation=\"0,0,0,1\" asset=\"" + faceAsset + "\" file=\"face.glb\""
			+ " primitive=\"box 0.5,0.5,0.5\" color=\"#FFCCCCCC\" metallic=\"0\" roughness=\"0.8\" expression=\"Pout 0.5\"></node3d>\n"
			+ "<node3d kind=\"model\" id=\"4\" name=\"Dog\" position=\"1,0,0\" rotation=\"0,0,0,1\" recipe=\"" + dog + "\""
			+ " primitive=\"box 0.5,0.5,0.5\" color=\"#FFCCCCCC\" metallic=\"0\" roughness=\"0.8\"></node3d>\n"
			+ "<node3d kind=\"model\" id=\"5\" name=\"Kid\" position=\"0,0,-1\" rotation=\"0,0,0,1\" recipe=\"" + kid + "\""
			+ " primitive=\"box 0.5,0.5,0.5\" color=\"#FFCCCCCC\" metallic=\"0\" roughness=\"0.8\" expression=\"blink 0.25\" handPose=\"point\"></node3d>\n"
			+ "</scene3d>\n</world3d>\n";
		String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n\n<stackfile>\n\t<stack>\n\t\t<stackID>-1</stackID>\n\t\t<format>11</format>\n"
			+ "\t\t<backgroundCount>1</backgroundCount>\n\t\t<firstBackgroundID>2000</firstBackgroundID>\n\t\t<cardCount>5</cardCount>\n"
			+ "\t\t<firstCardID>200</firstCardID>\n\t\t<userLevel>5</userLevel>\n\t\t<cardSize>\n\t\t\t<width>640</width>\n\t\t\t<height>400</height>\n"
			+ "\t\t</cardSize>\n\t\t<extensions>timeline/1</extensions>\n\t\t<needs>timelineValues screenEffects</needs>\n" + stackShows
			+ "\t\t<script>" + StackText.escape(SCRIPT + CHECK_SCRIPT) + "</script>\n\t</stack>\n"
			+ layer("background", 2000, "Plain", null, button(1, "BgBall", 20, 340, 100, 380, 0))
			+ layer("card", 200, "Clips", "2000", clips + clipParts)
			+ layer("card", 201, "Shows", "2000", cardShows + showParts)
			+ layer("card", 202, "End", "2000", button(1, "Flag", 40, 40, 120, 80, 0))
			+ layer("card", 203, "Panels", "2000", fxClips + fxShows + fxParts)
			+ layer("card", 204, "Faces", "2000", faceShows + faceScene)
			+ "\t<media>\n\t\t<id>16000</id>\n\t\t<type>ICON</type>\n\t\t<name>One</name>\n\t\t<file>icon-16000.png</file>\n\t</media>\n"
			+ "\t<media>\n\t\t<id>16001</id>\n\t\t<type>ICON</type>\n\t\t<name>Two</name>\n\t\t<file>icon-16001.png</file>\n\t</media>\n"
			+ "</stackfile>\n";
		Files.writeString(st.resolve("_stack.xml"), xml, StandardCharsets.UTF_8);
		return st;
	}

	/** The checks stack's step before the plan: the card's idle started its animation when the stack opened */
	static final String CHECK_FIRST = "eval:timelineAsk(\"status\", \"Breathe\", \"\")";

	/** The checks stack's steps after the plan: triggers, clicks, the cues in order, a script's change taking a value over,
	 *  the animation properties, pausing and seeking, the stack timeline's card switches */
	static List<String> checkSteps() {
		String s = "timelineAsk(\"status\", ";
		return List.of(
			// triggers on card 200: opening it (each time), its idle, a click on a button
			"go:201", "go:200",
			"eval:" + s + "\"BgMove\", \"\") & \"/\" & " + s + "\"Breathe\", \"\")",
			"wait:1500", "dump:opened and idle, ended",
			"eval:" + s + "\"BgMove\", \"\") & \"/\" & " + s + "\"Breathe\", \"\")",
			"msg:animation reset \"Curves\"", "msg:click at 80,60",
			"eval:" + s + "\"Spin\", \"\")", "wait:1000", "dump:spin ended", "eval:" + s + "\"Spin\", \"\")",
			// a card animation's markers
			"eval:theLog()", "msg:animation play \"Path\"", "wait:2000", "eval:theLog()", "dump:path ended",
			// a script's change takes the value over until the animation is reset
			"msg:animation seek \"Curves\" to 500", "msg:set the loc of button \"Ball\" to 300,300", "dump:override set",
			"msg:animation seek \"Curves\" to 900", "dump:override kept",
			"eval:the loc of button \"Ball\" & \"/\" & the rect of button \"Ball\"",
			"msg:animation reset \"Curves\"", "dump:override reset", "eval:the loc of button \"Ball\"",
			// the animation properties of a button
			"msg:set the animationDuration of button \"Ball\" to 0", "msg:set the animationLoc of button \"Ball\" to 200,150", "dump:tween loc",
			"eval:the animationLoc of button \"Ball\" & \"/\" & the loc of button \"Ball\" & \"/\" & the animationDuration of button \"Ball\"",
			"msg:set the animationOpacity of button \"Ball\" to 40", "dump:tween opacity", "eval:the animationOpacity of button \"Ball\"",
			"msg:set the animationDuration of button \"Ball\" to 400", "msg:set the animationLoc of button \"Ball\" to 100,100",
			"wait:800", "dump:tween timed", "eval:the animationLoc of button \"Ball\" & \"/\" & the animationDuration of button \"Ball\"",
			"msg:set the animationReset of button \"Ball\" to true", "dump:tween reset",
			"eval:the animationLoc of button \"Ball\" & \"/\" & the animationOpacity of button \"Ball\"",
			// card 201's timelines: on opening, on a click, the cues of a tempo and markers
			"go:201", "eval:" + s + "\"Auto\", \"card\")", "wait:2500", "dump:auto ended", "eval:" + s + "\"Auto\", \"card\")",
			"msg:click at 90,315", "eval:" + s + "\"Clicky\", \"card\")", "wait:2000", "dump:clicky ended", "eval:theLog()",
			"msg:animation play \"Cues\" of this card", "wait:3500", "eval:theLog()", "dump:cues ended", "eval:" + s + "\"Cues\", \"card\")",
			// paused, sought, played on
			"msg:animation play \"Cues\" of this card", "msg:animation pause \"Cues\" of this card", "eval:" + s + "\"Cues\", \"card\")",
			"msg:animation seek \"Cues\" of this card to 1200", "dump:cues paused at 1200", "msg:animation play \"Cues\" of this card",
			"wait:2500", "eval:theLog()", "eval:" + s + "\"Cues\", \"card\")",
			// the stack's timeline: a tempo, markers, card switches
			"msg:animation play \"Story\" of this stack", "wait:6500", "eval:theLog()", "eval:the short name of this card",
			"dump:story ended", "eval:" + s + "\"Story\", \"stack\")",
			// card 203: panels and display effects as scripts see and change them
			"go:203", "dump:panels opened",
			"eval:the number of panels & \"/\" & the number of bkgnd panels & \"/\" & the number of panels of card id 200",
			"eval:the panel of button \"A\" & \"/\" & the panel of card shape \"Tag\" & \"/\" & the panel of button \"Free\"",
			"eval:the rect of panel \"Group\" & \"/\" & the loc of panel 1 & \"/\" & the visible of panel \"Hidden\" & \"/\" & the id of panel 2",
			"eval:the name of panel 1 & \"/\" & word 1 to 6 of the long name of panel id 2 & \"/\" & the number of panel \"Hidden\"",
			"eval:the effects of panel 1 & \"/\" & the effects of button \"A\" & \"/\" & the effects of this card & \"/\" & the effectStrength of button \"Free\"",
			"msg:click at 80,60", "eval:" + s + "\"PanelClick\", \"card\")", "wait:1200", "dump:panel clicked",
			"msg:set the loc of button \"A\" to 100,100", "dump:panel peers moved", "eval:the rect of panel \"Group\" & \"/\" & the rect of card shape \"Tag\"",
			"msg:set the topLeft of panel \"Group\" to 30,30", "dump:panel moved", "eval:the rect of panel 1 & \"/\" & the loc of button \"A\"",
			"msg:hide panel \"Group\"", "dump:panel hidden", "eval:the visible of panel 1 & \"/\" & the visible of button \"A\"",
			"msg:show panel \"Group\"", "msg:show panel \"Hidden\"", "dump:panels shown",
			"msg:set the panel of button \"Free\" to \"Group\"", "msg:hide panel 1", "dump:joined a hidden panel",
			"eval:the panel of button \"Free\" & \"/\" & the rect of panel 1", "msg:set the panel of button \"Free\" to empty",
			"msg:show panel 1", "dump:left the panel", "eval:the panel of button \"Free\"",
			"msg:set the panel of button \"Free\" to \"panel id 2\"", "eval:the panel of button \"Free\"",
			"msg:set the name of panel 2 to empty", "eval:the panel of button \"Free\"",
			"msg:set the effects of button \"Free\" to \"blur 3; sepia 40\"", "msg:set the effectStrength of panel \"Group\" to 50",
			"msg:set the effects of this card to \"grayscale 30\"", "dump:effects set",
			"eval:the effects of button \"Free\" & \"/\" & the effectStrength of panel 1 & \"/\" & the effects of this card",
			"msg:animation play \"PanelMove\" of this card", "msg:animation pause \"PanelMove\" of this card",
			"msg:animation seek \"PanelMove\" of this card to 700", "dump:own effects under a timeline",
			"msg:set the effects of button \"Free\" to empty", "dump:own effects gone under a timeline",
			"msg:set the contents of panel 1 to \"Hello\" & return & \"World\"", "eval:the contents of panel 1 & \"/\" & the text of panel \"Group\"",
			// card 204: expressions of a file model (VRM 1.0) and a figure, by the property and by a timeline over it
			"go:204", "dump:faces opened",
			"eval:the expression of model3D \"Face\" & \"/\" & the expressions of model3D \"Face\" & \"/\" & the expressions of model3D \"Dog\"",
			"msg:set the expression of model3D \"Face\" to \"aa 0.5, blink\"", "dump:face set", "eval:the expression of model3D \"Face\"",
			"msg:set the expression of model3D \"Face\" to \"open,0.3 ,Pout 2\"", "msg:set the expression of model3D \"Dog\" to \"まばたき 0.6\"",
			"dump:face and dog set", "eval:the expression of model3D \"Face\" & \"/\" & the expression of model3D \"Dog\"",
			"msg:animation play \"Faces\" of this card", "msg:animation pause \"Faces\" of this card",
			"msg:animation seek \"Faces\" of this card to 300", "dump:faces at 300",
			"msg:animation seek \"Faces\" of this card to 1200", "dump:faces at 1200",
			"msg:play animation \"Talk\" of model3D \"Face\"", "msg:stop animation of model3D \"Face\"",
			"msg:set the animationTime of model3D \"Face\" to 0.5", "dump:talk held at half a second",
			"msg:animation seek \"Faces\" of this card to 2000", "dump:faces at the end",
			"msg:animation stop \"Faces\" of this card", "dump:faces stopped",
			"msg:set the expression of model3D \"Face\" to empty", "dump:face none",
			// a person: its expressions and hand poses, at rest and over a clip
			"eval:the expressions of model3D \"Kid\" & \"/\" & the handPoses of model3D \"Kid\" & \"/\" & the handPose of model3D \"Kid\"",
			"eval:the number of lines of the bones of model3D \"Kid\" & \"/\" & line 1 to 3 of the bones of model3D \"Kid\" & \"/\" & the handPoses of model3D \"Dog\"",
			"msg:set the handPose of model3D \"Kid\" to \"peace left, thumbsup right\"", "msg:set the expression of model3D \"Kid\" to \"smile 0.5, angry\"",
			"dump:kid set", "eval:the handPose of model3D \"Kid\" & \"/\" & the expression of model3D \"Kid\"",
			"msg:set the handPose of model3D \"Kid\" to \"grip\"", "dump:kid grips",
			"msg:set the handPose of model3D \"Kid\" to \"open left\"", "dump:kid open left",
			"msg:play animation \"wave\" of model3D \"Kid\"", "msg:stop animation of model3D \"Kid\"",
			"msg:set the animationTime of model3D \"Kid\" to 0.4", "dump:kid waving, open left",
			"msg:set the handPose of model3D \"Kid\" to empty", "dump:kid waving, no hand pose",
			"msg:animation play \"Faces\" of this card", "msg:animation pause \"Faces\" of this card",
			"msg:animation seek \"Faces\" of this card to 1500", "dump:kid at 1500",
			"msg:animation stop \"Faces\" of this card", "msg:set the animation of model3D \"Kid\" to empty",
			"msg:set the gaze of model3D \"Kid\" to \"0,1.5,4\"", "eval:the gaze of model3D \"Kid\"",
			"msg:set the expression of model3D \"Kid\" to empty", "dump:kid at rest");
	}
}
