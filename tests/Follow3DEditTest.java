import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The 3D editor's guides for a camera that follows (FOLLOW-CAMERA-3D-SPEC-ja.md §9): the point it looks at when it has come
 * to rest, the arm to where it stands then, the followBounds box; dragging a face of the box changes followBounds (an open
 * side's handle gives it an edge), Shift snapping to 0.1 m; the scene chosen, the card's camera's guides; none for a camera
 * whose target is not there.
 */
public class Follow3DEditTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	/** What the editor drew: lines and rings in view pixels */
	static final class Drawn implements Scene3DEditor.Painter {
		final List<int[]> lines = new ArrayList<>(), ovals = new ArrayList<>(), boxes = new ArrayList<>();
		public void color(int argb) {}
		public void stroke(float width, boolean dashed) {}
		public void line(int x1, int y1, int x2, int y2) { lines.add(new int[]{x1, y1, x2, y2}); }
		public void rect(int x, int y, int w, int h) { boxes.add(new int[]{x, y, w, h}); }
		public void fillRect(int x, int y, int w, int h) { boxes.add(new int[]{x, y, w, h}); }
		public void oval(int x, int y, int w, int h) { ovals.add(new int[]{x, y, w, h}); }
		public void fillPolygon(int[] xs, int[] ys) {}
		public void text(String s, int x, int y, float size) {}
		public int textWidth(String s, float size) { return s.length() * 6; }
		public int textHeight(float size) { return 10; }
		boolean ring(float[] at, int size) {
			for (int[] o : ovals) if (o[2] == size && Math.abs(o[0] + size / 2 - at[0]) <= 1 && Math.abs(o[1] + size / 2 - at[1]) <= 1) return true;
			return false;
		}
		boolean line(float[] a, float[] b) {
			for (int[] l : lines) if (Math.abs(l[0] - a[0]) <= 1 && Math.abs(l[1] - a[1]) <= 1 && Math.abs(l[2] - b[0]) <= 1 && Math.abs(l[3] - b[1]) <= 1) return true;
			return false;
		}
	}

	private static float[] at(Scene3DEditor ed, double x, double y, double z) { ed.camera(); return ed.screen((float) x, (float) y, (float) z); }

	private static void drag(Scene3DEditor ed, float[] from, float[] to) {
		ed.press(Math.round(from[0]), Math.round(from[1]), false, false);
		ed.drag(Math.round((from[0] + to[0]) / 2), Math.round((from[1] + to[1]) / 2), true);
		ed.drag(Math.round(to[0]), Math.round(to[1]), true);
		ed.release();
	}

	private static List<String> lint(ScriptLint.Names names, String... lines) {
		List<String> said = new ArrayList<>();
		ScriptLint.check(new ArrayList<>(List.of(lines)), names, (line, warning, message, args) -> said.add(line + (warning ? " " : " ERROR ") + International.format(message, args)));
		return said;
	}

	/** The script check (§9): a camera that follows placed by set the position in stepFrame */
	private static void lint(OCard card) {
		String says = "camera3D \"Eye\" follows (followTarget): setting its place here stops the following at every step. Leave it to followDistance, followYaw and followPitch, or set its followTarget to empty first";
		// the stack's camera3D "Eye" follows the hero: names known from the stack (its 3D world)
		ScriptLint.Names names = ScriptLint.namesFor(card);
		check(names != null && names.followers != null && names.followers.contains("eye"), "the stack's cameras that follow: " + (names == null ? null : names.followers));
		check(lint(names, "on stepFrame dt", "  set the position of camera3D \"Eye\" to 0,3,9", "end stepFrame").toString().equals("[1 " + says + "]"),
			"set the position in stepFrame: " + lint(names, "on stepFrame dt", "  set the position of camera3D \"Eye\" to 0,3,9", "end stepFrame"));
		check(lint(names, "on stepFrame", "  set rotation of camera3D \"eye\" to -20,0,0", "end stepFrame").size() == 1, "its rotation too, the name in any case");
		// a camera the same script gives a followTarget to
		ScriptLint.Names none = new ScriptLint.Names();
		none.followers = new java.util.HashSet<>();
		check(lint(none, "on openCard", "  set the followTarget of camera3D \"Side\" to \"Hero\"", "end openCard", "on stepFrame dt", "  set the position of camera3D \"Side\" to 1,2,3", "end stepFrame").size() == 1,
			"a camera the script makes follow");
		// right: not in stepFrame, after an if, a camera that does not follow, one whose followTarget the script empties, names not known
		for (String[] right : new String[][]{
			{"on mouseUp", "  set the position of camera3D \"Eye\" to 0,3,9", "end mouseUp"},
			{"on stepFrame dt", "  if the cutScene of this card then", "    set the position of camera3D \"Eye\" to 0,3,9", "  end if", "end stepFrame"},
			{"on stepFrame dt", "  set the position of camera3D \"Lost2\" to 0,3,9", "end stepFrame"},
			{"on stepFrame dt", "  set the followYaw of camera3D \"Eye\" to 10", "end stepFrame"},
			{"on stepFrame dt", "  set the position of model3D \"Eye\" to 0,3,9", "end stepFrame"}})
			check(lint(names, right).isEmpty(), "nothing said: " + String.join(" / ", right) + " " + lint(names, right));
		check(lint(none, "on openCard", "  set the followTarget of camera3D \"Side\" to empty", "end openCard", "on stepFrame dt", "  set the position of camera3D \"Side\" to 1,2,3", "end stepFrame").isEmpty(),
			"followTarget emptied: it does not follow");
		check(lint(new ScriptLint.Names(), "on stepFrame dt", "  set the position of camera3D \"Eye\" to 0,3,9", "end stepFrame").isEmpty(), "names not known: nothing said");
	}

	public static void main(String[] args) throws Exception {
		Path folder = Files.createTempDirectory("hz-follow-edit").resolve("Edit.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		for (String l : new String[] {"create model3D \"Floor\"", "set the primitive of model3D \"Floor\" to \"box 20,0.2,20\"",
			"set the position of model3D \"Floor\" to 0,-0.1,0", "create model3D \"Hero\"", "set the primitive of model3D \"Hero\" to \"box 0.5,1,0.5\"",
			"set the position of model3D \"Hero\" to 0,0.5,0", "create camera3D \"Eye\"", "set the position of camera3D \"Eye\" to 0,3,9",
			"set the camera of this card to \"Eye\"", "set the followTarget of camera3D \"Eye\" to \"Hero\"", "set the followDistance of camera3D \"Eye\" to 5",
			"set the followPitch of camera3D \"Eye\" to 20", "set the followBounds of camera3D \"Eye\" to \"-3,,-2,3,,\"", "create camera3D \"Lost\"",
			"set the followTarget of camera3D \"Lost\" to \"Nobody\""}) {
			int before = sim.posts.size();
			CorePlayerTest.msg(sim, l);
			for (int i = before; i < sim.posts.size(); i++) check(!sim.posts.get(i).toLowerCase(java.util.Locale.ROOT).contains("error"), l + " → " + sim.posts.get(i));
		}
		Scene3DPart part = Scene3DWorld.of(HZ.stack().curCard, false);
		ONode3D eye = ONode3D.nodeNamedIn(part, "Eye"), lost = ONode3D.nodeNamedIn(part, "Lost");
		Scene3DEditor ed = new Scene3DEditor(part);
		ed.width = 640; ed.height = 480;
		ed.target = new float[]{0, 1, 0}; ed.yaw = 30; ed.pitch = 25; ed.distance = 14;
		ed.chosen = eye;

		// the point it looks at (the hero and followOffset 0,1,0), the arm 5 m back and 20° up to where it stands
		Drawn d = new Drawn();
		ed.draw(d);
		float[] look = at(ed, 0, 1.5, 0), hero = at(ed, 0, 0.5, 0);
		double p = Math.toRadians(20);
		float[] stand = at(ed, 0, 1.5 + 5 * Math.sin(p), 5 * Math.cos(p));
		check(d.ring(look, 12), "the point it looks at: a ring there");
		check(d.ring(stand, 8), "where it stands when it has come to rest: a small ring");
		check(d.line(look, stand), "the arm from the point it looks at to where it stands");
		check(d.line(hero, look), "followOffset: from the hero to the point it looks at");
		// the box: x -3…3; y open both ways, flat at the point's height; z from -2, open beyond (drawn 2 m past the point)
		check(d.line(at(ed, -3, 1.5, -2), at(ed, 3, 1.5, -2)), "the box's near edge");
		check(d.line(at(ed, -3, 1.5, 2), at(ed, 3, 1.5, 2)), "the open side's edge (dashed)");

		// drag the high x face out by 1 m (Shift: 0.1 m)
		float[] face = at(ed, 3, 1.5, 0);
		check(ed.handleAt(Math.round(face[0]), Math.round(face[1])) == 11, "the high x face's handle: " + ed.handleAt(Math.round(face[0]), Math.round(face[1])));
		drag(ed, face, at(ed, 4, 1.5, 0));
		check(eye.property("followbounds").equals("-3,,-2,4,,"), "the face dragged: " + eye.property("followbounds"));
		// the open high z face given an edge
		face = at(ed, 0.5, 1.5, 2); // (x now -3…4)
		check(ed.handleAt(Math.round(face[0]), Math.round(face[1])) == 15, "the open z face's handle");
		drag(ed, face, at(ed, 0.5, 1.5, 3));
		check(eye.property("followbounds").equals("-3,,-2,4,,3"), "the open side given an edge: " + eye.property("followbounds"));
		check(eye.property("followtarget").equals("Hero"), "the rest as it was");

		// the scene chosen: the card's camera's guides; a camera whose target is not there: none, nothing to drag
		ed.chosen = null;
		d = new Drawn();
		ed.draw(d);
		check(d.ring(look, 12), "the scene chosen: the card's camera's guides");
		ed.chosen = lost;
		d = new Drawn();
		ed.draw(d);
		check(!d.ring(look, 12) && ed.handleAt(Math.round(face[0]), Math.round(face[1])) < 10, "no target there: no guides");
		lint(HZ.stack().curCard);
		System.out.println("Follow3DEditTest: OK");
		System.exit(0);
	}
}
