import java.nio.file.Files;
import java.nio.file.Path;

/**
 * HyperCard's Picture and Palette XCMDs in the browser player (PictureWindows through PlayerSim): picture opens a window of
 * a PICT resource (hidden when asked), openPicture before the next statement, show/hide/loc/rect of window, the window over
 * the card, mouseDownInPicture/mouseUpInPicture and the mouseClick, close window and closePicture; palette opens a PLTE's
 * windoid at its place with openPalette, its buttons send their messages, its properties, a drag by its title bar, the
 * close box with closePalette, palette again shows the same window.
 */
public class CorePlayerPictureTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String HANDLERS = String.join("\n",
		"on openPicture n", "global gLog", "put \"open:\" & n & \";\" after gLog", "end openPicture",
		"on closePicture n", "global gLog", "put \"close:\" & n & \";\" after gLog", "end closePicture",
		"on mouseDownInPicture n, p", "global gLog", "put \"down:\" & n & \"@\" & p & \";\" after gLog", "end mouseDownInPicture",
		"on mouseUpInPicture n, p", "global gLog", "put \"up:\" & n & \"@\" & p & \";\" after gLog", "end mouseUpInPicture",
		"on openPalette n, i", "global gLog", "put \"openPal:\" & n & \",\" & (i is a number) & \";\" after gLog", "end openPalette",
		"on closePalette n, i", "global gLog", "put \"closePal:\" & n & \",\" & (there is a window n) & \";\" after gLog", "end closePalette",
		"on palOne", "global gLog", "put \"one;\" after gLog", "end palOne",
		"on palTwo", "global gLog", "put \"two;\" after gLog", "end palTwo",
		"on probe e", "global gResult", "put value(e) into gResult", "end probe",
		"on noPicture", "global gResult", "picture \"Nothing\",resource", "put the result into gResult", "end noPicture");

	static String eval(PlayerSim sim, String expr) {
		CorePlayerTest.msg(sim, "probe " + TTalk.quoteLiteral(expr));
		return CorePlayerTest.global("gResult");
	}
	static String log() {
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase("gLog")) { String l = g.valueList.get(i); g.valueList.set(i, ""); return l; }
		return "";
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayerpict");
		Path stack = dir.resolve("Pictures.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		OCard card = st.curCard;
		st.setScript(HANDLERS);
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		CorePlayerTest.msg(sim, "global gLog; put empty into gLog");
		// a 16x8 red PICT resource, and a PLTE of it with two buttons (absolute coordinates: the picture's top-left is 0,0)
		Files.write(new java.io.File(st.file.getParentFile(), "PICT_9200.pict").toPath(), CorePlayerTest.pict(16, 8, 0xFF0000));
		st.rsrc.addResource(9200, "PICT", "Redbox", "PICT_9200.pict", "0", "0");
		Rsrc.PlteClass plte = st.rsrc.new PlteClass(9300, "Pal", 2052, true, 0, 9200, new java.awt.Point(0, 0));
		plte.addRectBtn(new java.awt.Rectangle(0, 0, 8, 8), "palOne");
		plte.addRectBtn(new java.awt.Rectangle(8, 0, 8, 8), "palTwo");
		st.rsrc.plteList.add(plte);
		int white = 0xFFFFFFFF, red = 0xFFFF0000;

		// picture: a hidden window, openPicture at once
		CorePlayerTest.msg(sim, "picture \"Redbox\",resource,rect,false");
		check(log().equals("open:Redbox;"), "openPicture");
		check(eval(sim, "there is a window \"Redbox\"").equals("true") && eval(sim, "the visible of window \"Redbox\"").equals("false"), "the window is there, hidden");
		check(eval(sim, "the owner of window \"Redbox\"").equals("Picture"), "its owner");
		int cx = (st.width - 16) / 2, cy = (st.height - 8) / 2;
		check(sim.image.getRGB(cx + 3, cy + 3) != red, "hidden: not on the card");
		CorePlayerTest.msg(sim, "show window \"Redbox\"");
		sim.turns(3);
		check(eval(sim, "the visible of window \"Redbox\"").equals("true"), "shown");
		check(sim.image.getRGB(cx + 3, cy + 3) == red, "over the middle of the card: " + Integer.toHexString(sim.image.getRGB(cx + 3, cy + 3)));
		CorePlayerTest.msg(sim, "set the loc of window \"Redbox\" to 10,20");
		sim.turns(3);
		check(eval(sim, "the rect of window \"Redbox\"").equals("10,20,26,28") && eval(sim, "the loc of window \"Redbox\"").equals("10,20"), "loc: its top-left " + eval(sim, "the rect of window \"Redbox\""));
		check(sim.image.getRGB(12, 22) == red && sim.image.getRGB(cx + 3, cy + 3) != red, "moved");
		// a click in it: mouseDownInPicture/mouseUpInPicture with the point in the picture, the mouseClick
		sim.click(12, 22);
		check(log().equals("down:Redbox@2,2;up:Redbox@2,2;"), "the picture's click messages");
		// the click is the mouseClick of a handler that runs meanwhile; a handler started after it does not get it (the
		// desktop's GUI.forgetClicks, HyperCard)
		check(eval(sim, "the mouseClick").equals("false"), "a handler started after the click does not get it");
		sim.nanosPerLook = 1_000_000L;
		CorePlayerTest.msg(sim, "put empty into gLog");
		sim.at(50_000_000L, new int[] {PlayerHost.DOWN, 12, 22, 0, 0, 0, 1});
		sim.at(60_000_000L, new int[] {PlayerHost.UP, 12, 22, 0, 0, 0, 1});
		CorePlayerTest.msg(sim, "global gLog\nwait until the mouseClick\nput \"clicked;\" after gLog");
		for (int i = 0; i < 2000 && !CorePlayerTest.global("gLog").contains("clicked"); i++) sim.turns(1);
		sim.nanosPerLook = 0;
		String waited = log();
		check(waited.equals("clicked;down:Redbox@2,2;up:Redbox@2,2;"), "a click in the picture while a handler waits is its mouseClick (its messages after): " + waited);
		CorePlayerTest.msg(sim, "put empty into gLog");
		CorePlayerTest.msg(sim, "hide window \"Redbox\"");
		sim.turns(3);
		check(sim.image.getRGB(12, 22) != red, "hidden again");
		CorePlayerTest.msg(sim, "set the rect of window \"Redbox\" to 0,0,8,4");
		CorePlayerTest.msg(sim, "show window \"Redbox\"");
		sim.turns(3);
		check(sim.image.getRGB(2, 2) == red && sim.image.getRGB(10, 2) != red, "rect: the part of the picture on show " + Integer.toHexString(sim.image.getRGB(10, 2)));
		check(eval(sim, "the pictureWidth of window \"Redbox\"").equals("16"), "pictureWidth");
		CorePlayerTest.msg(sim, "set the globalRect of window \"Redbox\" to 4,4,12,8"); // (GG REMIX: the card is the screen here)
		check(eval(sim, "the rect of window \"Redbox\"").equals("4,4,12,8") && eval(sim, "the globalLoc of window \"Redbox\"").equals("4,4"), "globalRect " + eval(sim, "the rect of window \"Redbox\""));
		// the scale: the picture at 2^scale from the content's top-left, the window's size kept (秘密結社ゲーム's cover grows
		// from -5 to 2: it stayed the same in the player)
		CorePlayerTest.msg(sim, "set the rect of window \"Redbox\" to 0,0,18,10");
		CorePlayerTest.msg(sim, "set the scale of window \"Redbox\" to -1");
		sim.turns(3);
		check(eval(sim, "the scale of window \"Redbox\"").equals("-1") && eval(sim, "the rect of window \"Redbox\"").equals("0,0,18,10"), "scale -1, the window as it was");
		check(sim.image.getRGB(3, 3) == red && sim.image.getRGB(13, 3) == white && sim.image.getRGB(3, 7) == white, "scale -1: the picture at half its size " + Integer.toHexString(sim.image.getRGB(13, 3)));
		CorePlayerTest.msg(sim, "set the scale of window \"Redbox\" to 0");
		sim.turns(3);
		check(sim.image.getRGB(13, 3) == red && sim.image.getRGB(3, 7) == red, "scale 0: the whole picture again");
		CorePlayerTest.msg(sim, "close window \"Redbox\"");
		sim.turns(3);
		check(log().equals("close:Redbox;"), "closePicture");
		check(eval(sim, "there is a window \"Redbox\"").equals("false") && sim.image.getRGB(2, 2) != red, "closed");
		CorePlayerTest.msg(sim, "noPicture");
		check(CorePlayerTest.global("gResult").equals("Couldn't display picture.") && log().isEmpty(), "no such picture: the result " + CorePlayerTest.global("gResult"));
		CorePlayerTest.msg(sim, "picture \"Redbox\",resource,dialog");
		sim.turns(3);
		cx = (st.width - 16 - 16) / 2; cy = (st.height - 8 - 16) / 2;
		check(sim.image.getRGB(cx, cy) == 0xFF000000 && sim.image.getRGB(cx + 1, cy + 1) == white && sim.image.getRGB(cx + 3, cy + 3) == 0xFF000000 && sim.image.getRGB(cx + 8, cy + 8) == red,
			"style dialog: dBoxProc's frame round it " + Integer.toHexString(sim.image.getRGB(cx + 3, cy + 3)));
		CorePlayerTest.msg(sim, "close window \"Redbox\"");
		log();

		// palette: a windoid at 100,100 (its bar 10 high above the picture), openPalette with the window's id
		CorePlayerTest.msg(sim, "palette \"Pal\",\"100,100\"");
		check(log().equals("openPal:Pal,true;"), "openPalette");
		sim.turns(3);
		check(sim.image.getRGB(101 + 3, 111 + 3) == red, "the palette's picture under its bar: " + Integer.toHexString(sim.image.getRGB(104, 114)));
		check(eval(sim, "the commands of window \"Pal\"").equals("palOne\npalTwo") && eval(sim, "the buttonCount of window \"Pal\"").equals("2"), "commands, buttonCount");
		check(eval(sim, "the owner of window \"Pal\"").equals("Palette") && eval(sim, "the rect of window \"Pal\"").equals("100,100,118,120"), "owner, rect " + eval(sim, "the rect of window \"Pal\""));
		sim.click(101 + 12, 111 + 3);
		check(log().equals("two;"), "its second button sent its message");
		sim.click(101 + 2, 111 + 3);
		check(log().equals("one;"), "its first");
		// a card click elsewhere still goes to the card, not the palette
		check(eval(sim, "the hilitedButton of window \"Pal\"").equals("-1"), "lit only while pressed");
		// a drag by its title bar
		sim.mouseX = 115; sim.mouseY = 105; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, 115, 105, 0, 0, 0, 1});
		sim.turns(2);
		sim.mouseX = 150; sim.mouseY = 205;
		sim.turns(2);
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 150, 205, 0, 0, 0, 1});
		sim.turns(3);
		check(eval(sim, "the loc of window \"Pal\"").equals("135,200"), "dragged: " + eval(sim, "the loc of window \"Pal\""));
		check(log().isEmpty(), "a drag sends nothing");
		// palette again: the same window, moved and shown
		CorePlayerTest.msg(sim, "hide window \"Pal\"");
		CorePlayerTest.msg(sim, "palette \"Pal\",\"30,40\"");
		check(log().isEmpty() && eval(sim, "the loc of window \"Pal\"").equals("30,40") && eval(sim, "the visible of window \"Pal\"").equals("true"), "palette again shows it");
		// a place past the card's edge (HyperPiece 2: palette "HyperPieceNav","265,300" on a 416x290 card): moved in, all on the card
		String inside = (st.width - 18) + "," + (st.height - 20) + "," + st.width + "," + st.height;
		CorePlayerTest.msg(sim, "palette \"Pal\",\"" + (st.width - 5) + "," + (st.height + 10) + "\"");
		check(eval(sim, "the rect of window \"Pal\"").equals(inside), "palette past the card's bottom right: moved in " + eval(sim, "the rect of window \"Pal\""));
		CorePlayerTest.msg(sim, "set the loc of window \"Pal\" to -40,-40");
		check(eval(sim, "the loc of window \"Pal\"").equals("0,0"), "set the loc past the top left: moved in " + eval(sim, "the loc of window \"Pal\""));
		CorePlayerTest.msg(sim, "palette \"Pal\",\"30,40\"");
		sim.turns(3);
		// its close box (at the bar's left): closePalette while the window is still there, then it goes
		sim.click(31 + 3, 40 + 4);
		sim.turns(3);
		check(log().equals("closePal:Pal,true;"), "closePalette from the close box");
		check(eval(sim, "there is a window \"Pal\"").equals("false"), "the palette is gone");
		check(PictureWindows.list.isEmpty(), "no window left");
		// a PICT file beside the stack (Favorite Story's ST button: picture "ミーユ",file,rect,false, the file next to the stack):
		// only the stack's own files were looked at
		Files.write(dir.resolve("ミーユ"), CorePlayerTest.pict(12, 6, 0x0000FF));
		CorePlayerTest.msg(sim, "picture \"ミーユ\",file,rect,false");
		String[] fr = eval(sim, "the rect of window \"ミーユ\"").split(",");
		check(eval(sim, "there is a window \"ミーユ\"").equals("true") && fr.length == 4 && Integer.parseInt(fr[2].trim()) - Integer.parseInt(fr[0].trim()) == 12,
			"picture of a file beside the stack: " + String.join(",", fr));
		CorePlayerTest.msg(sim, "close window \"ミーユ\"");
		System.out.println("CorePlayerPictureTest OK");
		System.exit(0);
	}
}
