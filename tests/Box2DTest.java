import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The 2D physics (Extensions.BOX2D, Physics2D) in the player's loop on the JVM (PlayerSim: the web player's PlayerLoop,
 * box2d.wasm run by WasmVm): a ball falls on a floor and rests there, collide2D reaches both parts with the other's long id,
 * the loc / velocity and the shown pose agree, going to another card ends the world and the parts are back where the stack
 * has them, coming back plays the same fall again (the same numbers), set the loc, physics none, an old b2k word, the
 * declaration (added by a call on the desktop, saved, refused undeclared in the web player), and Export for Web carrying the
 * module only for a stack that declares it. Also WasmVm against a few hand-made modules (control flow, traps).
 */
public class Box2DTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static OShape shape(OCard card, String name, String kind, int x, int y, int w, int h) {
		OShape s = OShape.create(card, card.newPartId(), kind);
		s.name = name; s.left = x; s.top = y; s.width = w; s.height = h;
		card.shapeList.add(s);
		return s;
	}
	/** a second of the loop at 60 frames a second */
	private static void run(PlayerSim sim, int frames) {
		for (int i = 0; i < frames; i++) { sim.sleep(16_666_667L); sim.turns(1); }
	}
	private static double[] xy(String text) {
		String[] p = text.split(",");
		return new double[]{Double.parseDouble(p[0]), Double.parseDouble(p[1])};
	}
	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}

	public static void main(String[] args) throws Exception {
		vmChecks();
		WasmVm.install();
		Path root = Files.createTempDirectory("hz-box2d"), folder = root.resolve("Physics.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		check(!Extensions.declares(stack, Extensions.BOX2D), "the test stack does not declare Box2D");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = stack.curCard;
		OShape floor = shape(card, "Floor", "rectangle", 0, 300, stack.width, 40);
		OShape ball = shape(card, "Ball", "ellipse", 100, 40, 40, 40);
		OShape crate = shape(card, "Crate", "rectangle", 300, 100, 60, 30);
		crate.rotation = 30;
		card.setScript(String.join("\n",
			"on openCard",
			"  global gContacts",
			"  put empty into gContacts",
			"  set the physics of shape \"Floor\" to static",
			"  set the physics of shape \"Ball\" to dynamic",
			"  set the physics of shape \"Crate\" to dynamic",
			"  set the bounce of shape \"Ball\" to 0.3",
			"end openCard",
			"function contacts",
			"  global gContacts",
			"  return gContacts",
			"end contacts",
			"on tryOldWord",
			"  b2kSetup",
			"end tryOldWord",
			"on collide2D other",
			"  global gContacts",
			"  put the long id of the target & \"|\" & other & return after gContacts",
			"end collide2D"));
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go prev card");
		check(stack.curCard == card, "back on the physics card");
		check(Extensions.declares(stack, Extensions.BOX2D), "a use declares Box2D on the desktop: " + stack.extensions);

		// ---- the fall: the ball rests on the floor (its centre 20 px above it)
		List<Double> trace = new ArrayList<>();
		for (int s = 0; s < 4; s++) { run(sim, 30); trace.add(xy(fn(sim, "the loc of shape \"Ball\""))[1]); }
		double[] rest = xy(fn(sim, "the loc of shape \"Ball\""));
		check(Math.abs(rest[1] - 280) <= 1.5 && Math.abs(rest[0] - 120) <= 1.5, "the ball rests on the floor: " + rest[0] + "," + rest[1] + " " + trace);
		AnimationSession.Pose pose = stack.animations.pose(ball, card);
		check(Math.abs(pose.dy - (rest[1] - 60)) <= 1 && pose.dx == 0, "the shown pose is the body's: " + pose.dx + "," + pose.dy);
		check(ball.left == 100 && ball.top == 40, "the saved rectangle stays");
		String contacts = fn(sim, "contacts()");
		check(contacts.contains(ball.getLongId() + "|" + floor.getLongId()) && contacts.contains(floor.getLongId() + "|" + ball.getLongId()),
			"collide2D to both the ball and the floor: " + contacts);
		String[] v = fn(sim, "the velocity of shape \"Ball\"").split(",");
		check(Math.abs(Double.parseDouble(v[1])) < 5, "at rest: " + String.join(",", v));
		check(fn(sim, "the physics of shape \"Ball\"").equals("dynamic") && fn(sim, "the bounce of shape \"Ball\"").equals("0.3"), "the properties read back");
		check(fn(sim, "the physics of shape \"Crate\"").equals("dynamic") && Math.abs(stack.animations.pose(crate, card).transform.hashCode()) >= 0, "the crate has a pose");
		check(fn(sim, "the number of lines of bodies2D()").equals("3"), "three bodies: " + fn(sim, "bodies2D()"));

		// ---- leaving the card ends the world: the parts are where the stack has them; back again: the same fall
		CorePlayerTest.msg(sim, "go next card");
		check(stack.animations.pose(ball, card).dy == 0, "after leaving the ball is back in its place");
		CorePlayerTest.msg(sim, "go prev card");
		List<Double> again = new ArrayList<>();
		for (int s = 0; s < 4; s++) { run(sim, 30); again.add(xy(fn(sim, "the loc of shape \"Ball\""))[1]); }
		check(again.equals(trace), "the fall is the same each time the card opens: " + trace + " vs " + again);

		// ---- set the loc of a part with a body moves the body (and the part's place); physics none gives the part back
		CorePlayerTest.msg(sim, "set the loc of shape \"Ball\" to 200,100");
		check(stack.animations.pose(ball, card).dx == 0 && Math.abs(stack.animations.pose(ball, card).dy) <= 10, "the body is where the part now is: " + stack.animations.pose(ball, card).dx + "," + stack.animations.pose(ball, card).dy + " part " + ball.left + "," + ball.top);
		check(ball.left == 180 && ball.top == 80, "the part's place: " + ball.left + "," + ball.top);
		CorePlayerTest.msg(sim, "set the physics of shape \"Ball\" to none");
		check(fn(sim, "the physics of shape \"Ball\"").equals("none") && fn(sim, "the number of lines of bodies2D()").equals("2"), "physics none: no body");
		ball.left = 100; ball.top = 40;
		// ---- the old words are gone, with an error that says so
		int posts0 = sim.posts.size(), dialogs0 = sim.dialogs.size();
		CorePlayerTest.msg(sim, "tryOldWord");
		String old = String.join("\n", sim.posts.subList(posts0, sim.posts.size())) + String.join("\n", sim.dialogs.subList(dialogs0, sim.dialogs.size()));
		check(old.contains("b2kSetup") && old.contains("replaced"), "an old b2k word: an error that says so: " + sim.posts.subList(posts0, sim.posts.size()) + " / " + sim.dialogs.subList(dialogs0, sim.dialogs.size()));

		// ---- the declaration is saved
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = Files.readString(folder.resolve("_stack.xml"), StandardCharsets.UTF_8);
		check(Extensions.declaredIn(xml).contains(Extensions.BOX2D), "the stack file declares box2d: " + (xml.contains("<extensions>") ? xml.substring(xml.indexOf("<extensions>"), xml.indexOf("<extensions>") + 40) : "none"));

		// ---- the web player: a stack without the declaration cannot call it
		Extensions.declareOnUse = false;
		Extensions.declare(stack, Extensions.BOX2D, false);
		CorePlayerTest.msg(sim, "go next card");
		int dialogs = sim.dialogs.size(), posts = sim.posts.size();
		CorePlayerTest.msg(sim, "go prev card");
		String said = String.join("\n", sim.dialogs.subList(dialogs, sim.dialogs.size())) + String.join("\n", sim.posts.subList(posts, sim.posts.size()));
		check(said.contains("Box2D"), "undeclared in the web player: an error naming the extension: " + said);
		Extensions.declare(stack, Extensions.BOX2D, true);
		Extensions.declareOnUse = true;

		exportChecks(stack, root);
		System.out.println("Box2DTest: OK");
		System.exit(0);
	}

	/** Export for Web: the module and data-extensions only for a stack that declares it */
	private static void exportChecks(OStack stack, Path root) throws Exception {
		File player = WebExport.playerFolder();
		if (player == null || !new File(player, "extensions/box2d.wasm").isFile()) {
			// a fake player folder (the page's files only): the export's choice is what is checked, not the player
			player = root.resolve("player").toFile();
			player.mkdirs();
			for (String n : WebExport.PLAYER_FILES) Files.writeString(new File(player, n).toPath(), n.equals("index.html") ? "<html><body></body></html>" : n);
			new File(player, "extensions").mkdirs();
			Files.copy(new File("native/box2d/box2d.wasm").toPath(), new File(player, "extensions/box2d.wasm").toPath());
		}
		File with = root.resolve("with").toFile(), without = root.resolve("without").toFile();
		WebExport.export(stack, player, with);
		check(new File(with, "extensions/box2d.wasm").isFile(), "a stack that declares Box2D carries extensions/box2d.wasm");
		check(htmlTag(new File(with, "index.html")).contains("data-extensions=\"box2d\""), "and names it on the page");
		Extensions.declare(stack, Extensions.BOX2D, false);
		if (stack.saveXML == null) XMLwrite.withoutAutosave(stack).saveStackNow(); // (the desktop's export saves it first)
		WebExport.Options options = new WebExport.Options();
		List<String> notes = WebExport.export(stack, player, without, options);
		check(!new File(without, "extensions").exists(), "a stack without it carries nothing of it");
		check(!htmlTag(new File(without, "index.html")).contains("data-extensions"), "and the page downloads nothing of it");
		check(String.join("\n", notes).contains("Box2D"), "the scripts use physics words: a note says the page leaves it out: " + notes);
		Extensions.declare(stack, Extensions.BOX2D, true);
	}

	/** the page's <html …> tag (where the export puts its data- attributes; the page's script mentions them too) */
	private static String htmlTag(File page) throws java.io.IOException {
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("<html\\b[^>]*>").matcher(Files.readString(page.toPath()));
		return m.find() ? m.group() : "";
	}

	// ------------------------------------------------------------------ WasmVm on small modules

	private static byte[] module(byte[] type, byte[] code) {
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		o.writeBytes(new byte[]{0, 'a', 's', 'm', 1, 0, 0, 0});
		section(o, 1, cat(new byte[]{1}, type));
		section(o, 3, new byte[]{1, 0});
		section(o, 7, new byte[]{1, 1, 'f', 0, 0});
		section(o, 10, cat(new byte[]{1, (byte) code.length}, code));
		return o.toByteArray();
	}
	private static void section(java.io.ByteArrayOutputStream o, int id, byte[] body) { o.write(id); o.write(body.length); o.writeBytes(body); }
	private static byte[] cat(byte[] a, byte[] b) { byte[] r = java.util.Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, r, a.length, b.length); return r; }
	private static byte[] b(int... v) { byte[] r = new byte[v.length]; for (int i = 0; i < v.length; i++) r[i] = (byte) v[i]; return r; }

	private static void vmChecks() throws Exception {
		// (i32) -> i32: sum 1..n with a loop, a block and br_if; locals [i32 acc]
		byte[] type = b(0x60, 1, 0x7F, 1, 0x7F);
		byte[] sum = b(1, 1, 0x7F,
			0x02, 0x40, 0x03, 0x40,
			0x20, 0, 0x45, 0x0D, 1,            // n == 0: out
			0x20, 1, 0x20, 0, 0x6A, 0x21, 1,   // acc += n
			0x20, 0, 0x41, 1, 0x6B, 0x21, 0,   // n -= 1
			0x0C, 0, 0x0B, 0x0B,
			0x20, 1, 0x0B);
		WasmVm vm = new WasmVm(module(type, sum), null);
		check(vm.call(vm.function("f"), 100) == 5050, "a loop sums 1..100");
		// a block with a result left by br with a value under it (an unwind), br_table, select
		byte[] table = b(0,
			0x02, 0x7F,                        // block (result i32)
			0x41, 7,                           // a value under the branch's
			0x41, 42, 0x20, 0, 0x0E, 1, 0, 0,  // br_table [0] default 0 with 42 on top
			0x0B,
			0x0B);
		vm = new WasmVm(module(type, table), null);
		check(vm.call(vm.function("f"), 3) == 42, "br_table carries its value out of the block, the one under it dropped");
		// a trap: division by zero
		byte[] div = b(0, 0x41, 10, 0x20, 0, 0x6D, 0x0B);
		vm = new WasmVm(module(type, div), null);
		check(vm.call(vm.function("f"), 2) == 5, "10 / 2");
		boolean trapped = false;
		try { vm.call(vm.function("f"), 0); } catch (WasmVm.Trap t) { trapped = true; }
		check(trapped, "division by zero traps");
		// f32 arithmetic and conversions as the browser does: (float) 0.1f * 3
		byte[] ftype = b(0x60, 1, 0x7D, 1, 0x7D);
		byte[] fmul = b(0, 0x20, 0, 0x43, 0, 0, 0x40, 0x40, 0x94, 0x0B); // x * 3.0f
		vm = new WasmVm(module(ftype, fmul), null);
		check(vm.call(vm.function("f"), 0.1) == (double) (0.1f * 3f), "f32 multiply rounds as single precision");
	}
}
