import java.nio.file.Files;
import java.nio.file.Path;

/**
 * DoodlePaint 1.0's buttons (SampleHyperCardStacks28archive.org) in the browser player: scripts that paint while the mouse
 * is down. Brush: choose brush tool, drag from the last mouseLoc to the new one until the mouse is up, with the pattern
 * HyperCard starts with (12, black). Square/Circle: a rubber band, each turn drag … with shiftKey, doMenu "Select", and
 * if there is a menuItem "Clear Picture" in menu "Edit" then doMenu "Clear picture"; after the mouse is up one last drag
 * stays. Clear: lasso, Select All, Cut Picture. Help: another card and back, the painting kept.
 */
public class CorePlayerDoodlePaintTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put " + expr + " into gResult");
		return CorePlayerTest.global("gResult");
	}
	static int px(OCardBase cb, int x, int y) { HzImage img = HzImages.picture(cb); return img == null ? 0 : img.get(x, y); }
	static boolean black(int c) { return c == 0xFF000000; }
	static int blackCount(OCardBase cb, int l, int t, int r, int b) {
		int n = 0;
		for (int y = t; y < b; y++) for (int x = l; x < r; x++) if (black(px(cb, x, y))) n++;
		return n;
	}

	/** where black is in that rectangle (for a failure's message) */
	static String box(OCardBase cb, int l, int t, int r, int b) {
		int x0 = r, y0 = b, x1 = -1, y1 = -1, n = 0;
		for (int y = t; y < b; y++) for (int x = l; x < r; x++) if (black(px(cb, x, y))) { n++; x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); }
		return ": " + n + " black in " + x0 + "," + y0 + "," + x1 + "," + y1;
	}

	static final String SQUARE = "on mouseUp\nset the hilite of me to \"true\"\nset cursor to 2\nwait until the mouse is \"down\"\n" +
		"put the mouseLoc into startLoc\nchoose rectangle tool\nrepeat until the mouse is \"up\"\n" +
		"drag from startLoc to the mouseLoc with shiftKey\ndoMenu \"Select\"\n" +
		"if there is a menuItem \"Clear Picture\" in menu \"Edit\" then doMenu \"Clear picture\"\nend repeat\n" +
		"drag from startLoc to the mouseLoc with shiftKey\nchoose browse tool\nset the hilite of me to \"false\"\nend mouseUp";
	static final String BRUSH = "on mouseUp\nset the hilite of me to \"true\"\nchoose brush tool\nset cursor to 2\n" +
		"wait until the mouse is \"Down\"\nput the mouseLoc into oldLoc\nrepeat until the mouse is \"up\"\nget the mouseLoc\n" +
		"drag from oldLoc to it\nput it into oldLoc\nend repeat\nchoose browse tool\nset the hilite of me to \"false\"\nunlock screen\nend mouseUp";
	static final String CLEAR = "on mouseUp\nchoose lasso tool\ndomenu \"Select All\"\ndomenu \"Cut Picture\"\nchoose browse tool\nend mouseUp";

	/** a press at x0,y0, moves to x1,y1 in steps 30 ms apart, the release there, while the button's handler runs */
	static void pressDrag(PlayerSim sim, int x0, int y0, int x1, int y1, int steps) {
		long t = 1_000_000_000L; // (after the click on the button that starts it)
		sim.at(t, new int[]{PlayerHost.MOVE, x0, y0, 0, 0, 0, 0});
		sim.at(t += 10_000_000L, new int[]{PlayerHost.DOWN, x0, y0, 0, 0, 0, 1});
		for (int i = 1; i <= steps; i++) sim.at(t += 30_000_000L, new int[]{PlayerHost.MOVE, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, 0, 0, 0, 0});
		sim.at(t += 60_000_000L, new int[]{PlayerHost.UP, x1, y1, 0, 0, 0, 1});
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzdoodle");
		Path stack = dir.resolve("Doodle.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		sim.nanosPerLook = 200_000L;
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.setScript("");
		CorePlayerTest.msg(sim, "global gResult");
		check(eval(sim, "the pattern").equals("12"), "HyperCard starts with pattern 12 (black): " + eval(sim, "the pattern"));
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OCard card = st.curCard;
		card.setScript("");
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "go prev card");
		check(st.curCard == card, "back on the painting card");
		CorePlayerTest.msg(sim, "set the userLevel to 5");
		String[][] buttons = {{"Square", SQUARE, "470,180,505,215"}, {"Brush", BRUSH, "470,220,505,255"}, {"Clear", CLEAR, "470,260,505,295"}};
		for (String[] b : buttons) {
			CorePlayerTest.msg(sim, "doMenu \"New Button\"");
			CorePlayerTest.msg(sim, "set the name of last cd btn to \"" + b[0] + "\"");
			CorePlayerTest.msg(sim, "set the rect of cd btn \"" + b[0] + "\" to " + b[2]);
			card.btnList.get(card.btnList.size() - 1).setScript(b[1]);
		}
		CorePlayerTest.msg(sim, "choose browse tool");

		// HyperCard's Edit menu says "Clear Picture" while a selection is up (HyperZebra's Clear Selection), "Clear" without
		// one; Select closes in on the last shape painted, or on all of the picture after a tool was chosen (HC 2.4 measured)
		check(eval(sim, "there is a menuItem \"Clear Picture\" in menu \"Edit\"").equals("false"), "no Clear Picture with the browse tool");
		CorePlayerTest.msg(sim, "choose rectangle tool");
		check(eval(sim, "there is a menuItem \"Clear Picture\" in menu \"Edit\"").equals("false"), "no Clear Picture without a selection");
		CorePlayerTest.msg(sim, "drag from 20,20 to 60,60");
		CorePlayerTest.msg(sim, "drag from 100,100 to 140,140");
		CorePlayerTest.msg(sim, "doMenu \"Select\"");
		check(eval(sim, "the tool").equals("lasso tool"), "Select: the lasso tool: " + eval(sim, "the tool"));
		check(eval(sim, "there is a menuItem \"Clear Picture\" in menu \"Edit\"").equals("true"), "Clear Picture with a selection up");
		CorePlayerTest.msg(sim, "doMenu \"Clear Picture\"");
		check(eval(sim, "the tool").equals("rectangle tool"), "Clear: the tool in use comes back: " + eval(sim, "the tool"));
		check(black(px(card, 20, 40)) && blackCount(card, 90, 90, 150, 150) == 0, "Select took the last rectangle only" + box(card, 0, 0, 200, 200));
		CorePlayerTest.msg(sim, "drag from 100,100 to 140,140");
		CorePlayerTest.msg(sim, "choose rectangle tool");
		CorePlayerTest.msg(sim, "doMenu \"Select\"");
		CorePlayerTest.msg(sim, "doMenu \"Clear Picture\"");
		check(blackCount(card, 0, 0, 200, 200) == 0, "Select after choose: all of the picture" + box(card, 0, 0, 200, 200));
		// only what the last shape painted: a line through the rectangle's bounds stays (HC 2.4)
		CorePlayerTest.msg(sim, "choose line tool");
		CorePlayerTest.msg(sim, "drag from 10,120 to 250,120");
		CorePlayerTest.msg(sim, "choose rectangle tool");
		CorePlayerTest.msg(sim, "drag from 100,100 to 140,140");
		CorePlayerTest.msg(sim, "doMenu \"Select\"");
		CorePlayerTest.msg(sim, "doMenu \"Clear Picture\"");
		check(black(px(card, 120, 120)) && black(px(card, 50, 120)) && !black(px(card, 120, 100)) && !black(px(card, 100, 130)), "the line inside the rectangle's bounds stays, the rectangle goes" + box(card, 90, 90, 150, 150));
		CorePlayerTest.msg(sim, "doMenu \"Select All\"");
		CorePlayerTest.msg(sim, "doMenu \"Clear Picture\"");
		check(blackCount(card, 0, 0, 300, 300) == 0, "Select All, Clear: clean");
		CorePlayerTest.msg(sim, "choose browse tool");

		// Brush: a black stroke along the drag
		pressDrag(sim, 40, 280, 240, 310, 10);
		sim.click(487, 237);
		sim.turns(80);
		check(eval(sim, "the tool").equals("browse tool"), "the Brush button ends with the browse tool: " + eval(sim, "the tool"));
		check(blackCount(card, 40, 260, 250, 330) > 200, "the brush stroke is black: " + blackCount(card, 40, 260, 250, 330));

		// Square: the rubber band leaves only the last square (shift: a square), nothing of the shapes on the way
		int[] bandShown = {0, 0};
		sim.onPresent = ps -> { if (ps.down) { bandShown[1]++; if (ps.image.getRGB(225, 100) == 0xFF000000) bandShown[0]++; } };
		pressDrag(sim, 220, 100, 340, 200, 12);
		sim.click(487, 197);
		sim.turns(80);
		sim.onPresent = null;
		// the band on the screen while the mouse is down (HyperCard paints each drag on it): frames right after a drag
		check(bandShown[0] > 0, "the rubber band shows while the mouse is down: " + bandShown[0] + " of " + bandShown[1] + " frames");
		check(eval(sim, "the tool").equals("browse tool"), "the Square button ends with the browse tool: " + eval(sim, "the tool"));
		check(black(px(card, 220, 150)) && black(px(card, 270, 100)), "the last square's left and top edges" + box(card, 150, 60, 460, 260));
		int side = 0;
		for (int x = 221; x < 360; x++) if (black(px(card, x, 150))) { side = x - 220; break; }
		check(side == 100, "a square from the drag's smaller side (100): " + side);
		check(black(px(card, 270, 200)), "its bottom edge");
		check(blackCount(card, 222, 102, 319, 199) == 0, "nothing left inside: the rubber band's shapes cleared");
		check(blackCount(card, 322, 100, 360, 210) == 0 && blackCount(card, 220, 202, 360, 220) == 0, "nothing past the last square");

		// Help: another card and back, the painting still there
		CorePlayerTest.msg(sim, "go next card");
		CorePlayerTest.msg(sim, "go prev card");
		check(st.curCard == card && black(px(card, 220, 150)) && blackCount(card, 40, 260, 250, 330) > 200, "kept after another card");
		sim.turns(5);
		check(sim.image.getRGB(220, 150) == 0xFF000000, "and shown");

		// Clear: Select All, Cut Picture
		sim.click(487, 277);
		sim.turns(20);
		check(eval(sim, "the tool").equals("browse tool"), "the Clear button ends with the browse tool");
		check(blackCount(card, 0, 0, 460, 342) == 0, "the picture cut away: " + blackCount(card, 0, 0, 460, 342));
		System.out.println("CorePlayerDoodlePaintTest OK");
		System.exit(0);
	}
}
