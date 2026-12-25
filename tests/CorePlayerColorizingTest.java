import java.nio.file.Files;
import java.nio.file.Path;

/**
 * What Colorizing HyperCard's cards showed differently in the browser player than on the desktop (besides its 68K
 * externals, CorePlayerColorizing68kTest):
 * - palette "Navigator": HyperCard's own PLTE 128 for a stack without one (HcNavigatorPalette, as the desktop's WindowUI);
 *   it opened nothing. Its buttons go to cards (Next) and the desktop's picture is the same pixels
 * - text in the group style is underlined while groups are shown (show groups; OField.drawsUnderline): the player drew
 *   group text plain. An underline is OField's: on the baseline row, from the run's start to 1 px past its end
 * - a button's name in bold in a font without a bold face (Geneva 9 bold: the Command Index title) is QuickDraw's smear,
 *   as OButton draws it: the player drew it plain
 * - a word that goes on across a style change wraps whole (the plain quote of "Stack Disclaimer" in group stayed at the
 *   end of the line, the name went on the next)
 */
public class CorePlayerColorizingTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("  ok  " + what); }
	static int px(PlayerSim sim, int x, int y) { return sim.image.getRGB(x, y) & 0xffffff; }
	/** black pixels in a rectangle of the card */
	static int ink(PlayerSim sim, int left, int top, int right, int bottom) {
		int n = 0;
		for (int y = top; y < bottom; y++) for (int x = left; x < right; x++) { int p = px(sim, x, y); if ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255) < 3 * 100) n++; }
		return n;
	}
	/** the longest run of black pixels along row y between left and right */
	static int blackRun(PlayerSim sim, int y, int left, int right) {
		int best = 0, run = 0;
		for (int x = left; x < right; x++) { int p = px(sim, x, y); if ((p >> 16 & 255) + (p >> 8 & 255) + (p & 255) < 3 * 100) best = Math.max(best, ++run); else run = 0; }
		return best;
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzcolorizing");
		Path folder = dir.resolve("Colorizing.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		TTalk.lockErrorDialogs = true;
		CorePlayerTest.msg(sim, "go to card 1");

		// ---- the Navigator palette
		check(java.util.Arrays.equals(HcNavigatorPalette.argb(), navigatorOnDesktop()), "the player's Navigator picture is the desktop's");
		CorePlayerTest.msg(sim, "palette \"Navigator\",\"215,158\"");
		sim.turns(5);
		PictureWindows.Pict nav = PictureWindows.palette("Navigator");
		check(nav != null && nav.visible && nav.left == 215 && nav.top == 158 && nav.buttons.size() == 11, "palette \"Navigator\" opens HyperCard's own at 215,158 with 11 buttons");
		check(nav.commands.get(6).equals("doMenu \"Next\""), "its 7th button is Next (" + nav.commands.get(6) + ")");
		CorePlayerTest.msg(sim, "put the number of this card into gN1");
		int[] next = nav.buttons.get(6);
		sim.click(nav.contentX() + next[0] + next[2] / 2, nav.contentY() + next[1] + next[3] / 2);
		sim.turns(20);
		CorePlayerTest.msg(sim, "put the number of this card into gN2");
		check(Integer.parseInt(CorePlayerTest.global("gN2")) == Integer.parseInt(CorePlayerTest.global("gN1")) + 1, "a click on Next goes to the next card (" + CorePlayerTest.global("gN1") + " -> " + CorePlayerTest.global("gN2") + ")");
		CorePlayerTest.msg(sim, "close window \"Navigator\"");
		check(PictureWindows.palette("Navigator") == null, "close window \"Navigator\"");

		// ---- a new card with a field and a button of the styles
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the name of last cd fld to \"F\"");
		CorePlayerTest.msg(sim, "set the rect of cd fld \"F\" to 10,10,400,100");
		CorePlayerTest.msg(sim, "set the style of cd fld \"F\" to transparent");
		CorePlayerTest.msg(sim, "set the textFont of cd fld \"F\" to \"Geneva\"");
		CorePlayerTest.msg(sim, "set the textSize of cd fld \"F\" to 12");
		CorePlayerTest.msg(sim, "put \"aaaa\" && quote & \"Stack Disclaimer\" & quote && \"bbb\" into cd fld \"F\"");
		CorePlayerTest.msg(sim, "set the textStyle of char 7 to 22 of cd fld \"F\" to group");
		OField f = null;
		for (OField o : HZ.stack().curCard.fldList) if ("F".equals(o.getName())) f = o;
		check(f != null && f.getText().startsWith("aaaa \"Stack"), "a field with a word across two styles: " + (f == null ? null : f.getText()));
		sim.turns(5);

		// group underline
		CorePlayerTest.msg(sim, "hide groups");
		sim.turns(5);
		int plainRun = 0;
		for (int y = 12; y < 40; y++) plainRun = Math.max(plainRun, blackRun(sim, y, 10, 400));
		CorePlayerTest.msg(sim, "show groups");
		sim.turns(5);
		int groupRun = 0, groupRow = -1;
		for (int y = 12; y < 40; y++) { int r = blackRun(sim, y, 10, 400); if (r > groupRun) { groupRun = r; groupRow = y; } }
		check(plainRun < 15 && groupRun > 60, "show groups: the group text underlined (longest black run " + plainRun + " -> " + groupRun + " px at row " + groupRow + ")");

		// the word across the style change wraps whole: a field just too narrow for "aaaa "Sta
		Gfx g = sim.offscreen(10, 10);
		CardRenderer.setRunFont(g, "Geneva", 12, 0);
		int narrow = CardRenderer.runWidth(g, "aaaa \"Sta", "Geneva", 0);
		java.util.List<CardRenderer.Line> lines = CardRenderer.layout(g, f, HZ.stack(), f.getText(), narrow);
		String first = lines.get(0).runs.stream().map(r -> r.text).reduce("", String::concat);
		String second = lines.size() > 1 ? lines.get(1).runs.stream().map(r -> r.text).reduce("", String::concat) : "";
		check(first.equals("aaaa ") && second.startsWith("\"Stack"), "the quote wraps with the word it begins: [" + first + "] [" + second + "]");

		// a bold Geneva 9 button name: the smear (more ink, 1 px wider a glyph)
		CorePlayerTest.msg(sim, "doMenu \"New Button\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the name of last cd btn to \"Command Index\"");
		CorePlayerTest.msg(sim, "set the style of cd btn \"Command Index\" to transparent");
		CorePlayerTest.msg(sim, "set the rect of cd btn \"Command Index\" to 10,200,200,220");
		CorePlayerTest.msg(sim, "set the textFont of cd btn \"Command Index\" to \"Geneva\"");
		CorePlayerTest.msg(sim, "set the textSize of cd btn \"Command Index\" to 9");
		CorePlayerTest.msg(sim, "set the textStyle of cd btn \"Command Index\" to plain");
		sim.turns(5);
		int plainInk = ink(sim, 10, 200, 200, 220);
		CorePlayerTest.msg(sim, "set the textStyle of cd btn \"Command Index\" to bold");
		sim.turns(5);
		int boldInk = ink(sim, 10, 200, 200, 220);
		check(plainInk > 0 && boldInk > plainInk * 13 / 10, "bold Geneva: QuickDraw's smear (ink " + plainInk + " -> " + boldInk + ")");

		// ---- select scrolls a scrolling list so that the line shows (ColorizeHC Technical Scripts' drawing modes: line 12 of 16)
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		CorePlayerTest.msg(sim, "set the name of last cd fld to \"Modes\"");
		CorePlayerTest.msg(sim, "set the rect of cd fld \"Modes\" to 10,230,160,295");
		CorePlayerTest.msg(sim, "set the style of cd fld \"Modes\" to scrolling");
		CorePlayerTest.msg(sim, "set the textHeight of cd fld \"Modes\" to 16");
		CorePlayerTest.msg(sim, "set the dontWrap of cd fld \"Modes\" to true");
		CorePlayerTest.msg(sim, "set the lockText of cd fld \"Modes\" to true");
		CorePlayerTest.msg(sim, "set the autoSelect of cd fld \"Modes\" to true");
		StringBuilder modes = new StringBuilder("put \"m1\"");
		for (int i = 2; i <= 16; i++) modes.append(" & return & \"m").append(i).append("\"");
		CorePlayerTest.msg(sim, modes + " into cd fld \"Modes\"");
		CorePlayerTest.msg(sim, "select line 12 of cd fld \"Modes\"");
		CorePlayerTest.msg(sim, "put the scroll of cd fld \"Modes\" into gS1");
		int s12 = Integer.parseInt(CorePlayerTest.global("gS1"));
		check(s12 == 12 * 16 + 1 - CardRenderer.scrollVisible(HZ.stack().curCard.fldList.get(HZ.stack().curCard.fldList.size() - 1)), "select line 12 scrolls it into the field, wholly above the bottom (scroll " + s12 + ")");
		CorePlayerTest.msg(sim, "select line 13 of cd fld \"Modes\"");
		CorePlayerTest.msg(sim, "put the scroll of cd fld \"Modes\" into gS2");
		check(Integer.parseInt(CorePlayerTest.global("gS2")) == s12 + 16, "the next line scrolls one line on (" + CorePlayerTest.global("gS2") + ")");
		CorePlayerTest.msg(sim, "select line 2 of cd fld \"Modes\"");
		CorePlayerTest.msg(sim, "put the scroll of cd fld \"Modes\" into gS3");
		check(Integer.parseInt(CorePlayerTest.global("gS3")) == 16, "a line above scrolls back to show it at the top (" + CorePlayerTest.global("gS3") + ")");
		System.out.println("CorePlayerColorizingTest passed");
		System.exit(0);
	}

	/** The desktop's NavigatorPalette.image() as ARGB */
	static int[] navigatorOnDesktop() {
		java.awt.image.BufferedImage bi = NavigatorPalette.image();
		return bi.getRGB(0, 0, bi.getWidth(), bi.getHeight(), null, 0, bi.getWidth());
	}
}
