import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Palettes as windows of their own over the web page (PlayerHost.floatsPalettes, PictureWindows.floating): not drawn on the
 * card, sent to the page with their frame (floatingWindows), may be outside the card within the page's window (opened all
 * on it, moved so that a grip of the title bar stays on it), clicks outside the card reach their buttons, a drag by the
 * title bar moves them, closing one takes it off the page. Pictures stay on the card.
 */
public class CorePlayerFloatingPaletteTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "put " + expr + " into gResult");
		return CorePlayerTest.global("gResult");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerfloat");
		Path stack = dir.resolve("Floating.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = new PlayerSim();
		sim.floats = true;
		PlayerSim.open(sim, stack.toString(), "en");
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard card = st.curCard;
		st.setScript("on palOne\nglobal gLog\nput \"one;\" after gLog\nend palOne\non palTwo\nglobal gLog\nput \"two;\" after gLog\nend palTwo");
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		CorePlayerTest.msg(sim, "global gLog, gResult");
		// the page's window: 100 card pixels round the card
		sim.area = new int[] {-100, -100, st.width + 100, st.height + 100};
		Files.write(new java.io.File(st.file.getParentFile(), "PICT_9200.pict").toPath(), CorePlayerTest.pict(16, 8, 0xFF0000));
		st.rsrc.addResource(9200, "PICT", "Redbox", "PICT_9200.pict", "0", "0");
		Rsrc.PlteClass plte = st.rsrc.new PlteClass(9300, "Pal", 2052, true, 0, 9200, new java.awt.Point(0, 0));
		plte.addRectBtn(new java.awt.Rectangle(0, 0, 8, 8), "palOne");
		plte.addRectBtn(new java.awt.Rectangle(8, 0, 8, 8), "palTwo");
		st.rsrc.plteList.add(plte);
		int red = 0xFFFF0000;

		// opened below the card (HyperPiece 2's "265,300"): it stays there, off the card
		int px = 40, py = st.height + 20;
		CorePlayerTest.msg(sim, "palette \"Pal\",\"" + px + "," + py + "\"");
		sim.turns(3);
		check(eval(sim, "the loc of window \"Pal\"").equals(px + "," + py), "opened below the card: " + eval(sim, "the loc of window \"Pal\""));
		check(sim.floated.size() == 1, "one floating window sent: " + sim.floated.size());
		// in the windows (HyperPiece 2: if "HyperPieceNav" is not in the windows then palette … at each click)
		String windows = eval(sim, "the windows");
		check(windows.startsWith("Message\nPal\n") && windows.endsWith("\n"), "the windows: " + windows.replace("\n", "|"));
		int[] w = sim.floated.get(0);
		check(w[1] == px && w[2] == py && w[3] == 18 && w[4] == 20, "its place and size with the frame: " + java.util.Arrays.toString(w));
		int[] pix = sim.floatedPixels.get(w[0]);
		check(pix != null && pix.length == 18 * 20 && pix[(11 + 3) * 18 + 4] == red && pix[0] == 0xFF000000, "its pixels: the frame, the picture under the bar");
		// on the card it is not drawn
		CorePlayerTest.msg(sim, "palette \"Pal\",\"10,10\"");
		sim.turns(3);
		check(eval(sim, "the loc of window \"Pal\"").equals("10,10") && sim.image.getRGB(11 + 3, 21 + 3) != red, "over the card: the card does not show it");
		check(sim.floated.get(0)[1] == 10 && sim.floated.get(0)[2] == 10, "moved: sent again");
		CorePlayerTest.msg(sim, "set the loc of window \"Pal\" to " + px + "," + py);
		sim.turns(3);
		// a click on its second button, outside the card
		sim.click(px + 1 + 12, py + 11 + 3);
		check(CorePlayerTest.global("gLog").equals("two;"), "its button outside the card: " + CorePlayerTest.global("gLog"));
		// a drag by its title bar far out: a grip of the bar stays in the page's window
		sim.mouseX = px + 15; sim.mouseY = py + 5; sim.down = true; // (the bar right of the close box)
		sim.events.add(new int[]{PlayerHost.DOWN, px + 15, py + 5, 0, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = 5000; sim.mouseY = 5000;
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 5000, 5000, 0, 0, 0, 1});
		sim.turns(3);
		check(eval(sim, "the loc of window \"Pal\"").equals((st.width + 100 - 18) + "," + (st.height + 100 - 10)), "dragged far out: kept in reach " + eval(sim, "the loc of window \"Pal\""));
		sim.mouseX = st.width + 100 - 3; sim.mouseY = st.height + 100 - 5; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, sim.mouseX, sim.mouseY, 0, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = -5000; sim.mouseY = -5000;
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, -5000, -5000, 0, 0, 0, 1});
		sim.turns(3);
		check(eval(sim, "the loc of window \"Pal\"").equals((-100 - 18 + 18) + ",-100"), "dragged far up left: " + eval(sim, "the loc of window \"Pal\""));
		// a picture stays on the card
		CorePlayerTest.msg(sim, "picture \"Redbox\",resource,rect");
		sim.turns(3);
		int cx = (st.width - 16) / 2, cy = (st.height - 8) / 2;
		check(sim.image.getRGB(cx + 3, cy + 3) == red && sim.floated.size() == 1, "a picture window is drawn on the card");
		CorePlayerTest.msg(sim, "close window \"Redbox\"");
		// hidden and shown again (秘密結社ゲーム's "MISSON": closeCard hides it, the next card's openCard shows it): the page
		// dropped its canvas when it left the list, so its pixels go again - they did not, and the palette came back empty
		CorePlayerTest.msg(sim, "hide window \"Pal\"");
		sim.turns(3);
		check(sim.floated.isEmpty(), "hidden: off the page");
		sim.floatedPixels.clear();
		CorePlayerTest.msg(sim, "show window \"Pal\"");
		sim.turns(3);
		check(sim.floated.size() == 1 && sim.floatedPixels.get(sim.floated.get(0)[0]) != null, "shown again: with its pixels " + sim.floatedPixels.keySet());
		// an external's modal dialog (Sedit3.1's About, UxAnswer's dBoxProc) is in front of the palette: the palette floats no
		// more but shows on the card under the dialog, a press on the dialog is the dialog's; back when the dialog goes
		CorePlayerTest.msg(sim, "set the loc of window \"Pal\" to 10,10");
		sim.turns(3);
		HzImage blue = new HzImage(40, 30);
		java.util.Arrays.fill(blue.argb, 0xFF0000FF);
		CardOverlay.Window dialog = new CardOverlay.Window(15, 15, blue, "", CardOverlay.NO_FRAME, false, true, true);
		CardOverlay.source = new CardOverlay.Source() {
			public HzImage drawn() { return null; }
			public java.util.List<CardOverlay.Window> windows() { return java.util.List.of(dialog); }
		};
		PlayerLoop.current.markDirty();
		sim.turns(3);
		check(sim.floated.isEmpty(), "under a modal dialog the palette floats no more: " + sim.floated.size());
		check(sim.image.getRGB(20, 22) == 0xFF0000FF, "the dialog is drawn over the palette");
		check((sim.image.getRGB(12, 26) & 0xFFFFFF) == 0xFF0000, "the palette shows on the card beside the dialog: " + Integer.toHexString(sim.image.getRGB(12, 26)));
		check(CardOverlay.modalAt(20, 22) && !CardOverlay.modalAt(12, 26), "a press on the dialog is the dialog's");
		CardOverlay.source = null;
		PlayerLoop.current.markDirty();
		sim.turns(3);
		check(sim.floated.size() == 1 && sim.floatedPixels.get(sim.floated.get(0)[0]) != null, "the dialog gone: the palette floats again with its pixels");
		// closed: off the page
		CorePlayerTest.msg(sim, "close window \"Pal\"");
		sim.turns(3);
		check(sim.floated.isEmpty(), "closed: no floating window left " + sim.floated.size());
		// the card window: the card is the screen (the screenRect is the card's, the window at 0,0) until a script moves it; the
		// page is told how far (HyperPiece 2 カードフラフラ〜); centred in the screenRect it is back in its place
		int cl = 0, ct = 0;
		check(eval(sim, "the screenRect").equals("0,0," + st.width + "," + st.height), "the screenRect is the card's: " + eval(sim, "the screenRect"));
		check(eval(sim, "the loc of card window").equals("0,0"), "the card window at 0,0: " + eval(sim, "the loc of card window"));
		CorePlayerTest.msg(sim, "set the loc of card window to " + (cl + 10) + "," + (ct - 4));
		check(eval(sim, "the loc of card window").equals((cl + 10) + "," + (ct - 4)), "moved: " + eval(sim, "the loc of card window"));
		check(sim.posts.contains("cardWindowOffset: 10,-4"), "the page told: " + sim.posts);
		CorePlayerTest.msg(sim, "set the loc of card window to (item 3 of the screenRect - the width of card window) div 2,(item 4 of the screenRect - the height of card window) div 2");
		check(sim.posts.contains("cardWindowOffset: 0,0"), "centred again: in its place " + sim.posts);
		PictureWindows.floating = false;
		System.out.println("CorePlayerFloatingPaletteTest OK");
		System.exit(0);
	}
}
