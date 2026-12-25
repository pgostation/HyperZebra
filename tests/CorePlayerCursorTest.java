import java.nio.file.Files;
import java.nio.file.Path;

/**
 * set the cursor in the browser player (PlayerUiHost.cursorSetters through PlayerSim, HzCursors): HyperCard's named cursors
 * as the browser's (watch = wait, plus = cell, none), the page's own again at idle; a cursor set while the mouse is down
 * stays until it goes up (HyperPiece 2 card 10's mouseStillDown); the stack's own CURS by name and ID as a PNG at its hot
 * spot, its crsr of the same ID first; a cursor the stack does not have changes nothing.
 */
public class CorePlayerCursorTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static String cursors(PlayerSim sim, int from) {
		StringBuilder b = new StringBuilder();
		for (int i = from; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("cursor:")) b.append('[').append(sim.posts.get(i).substring(7).trim()).append(']');
		return b.toString();
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayercursor");
		Path stack = dir.resolve("Cursors.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		// a CURS 200 "Dot" (a 2x2 black square with a white rim at 7,7, hot spot 8,8) and a crsr 201 beside a CURS 201
		byte[] curs = new byte[68];
		for (int y = 6; y <= 9; y++) { curs[32 + y * 2] = (byte) 0x01; curs[33 + y * 2] = (byte) 0xE0; } // mask x 7..10
		for (int y = 7; y <= 8; y++) curs[y * 2 + 1] = (byte) 0xC0; // data x 8,9
		Files.write(stack.resolve("CURS_200.data"), curs);
		Files.write(stack.resolve("CURS_201.data"), curs);
		byte[] crsr = new byte[96 + 50 + 32 + 8 + 16];
		int map = 96, data = map + 50, table = data + 32;
		crsr[0] = (byte) 0x80; crsr[1] = 1;
		crsr[2] = 0; crsr[5] = (byte) map; crsr[9] = (byte) data;
		System.arraycopy(curs, 0, crsr, 18, 64);
		crsr[map + 4] = (byte) 0x80; crsr[map + 5] = 2; // rowBytes 2 (a pixel map)
		crsr[map + 11] = 16; crsr[map + 13] = 16; // bounds 0,0,16,16
		crsr[map + 33] = 1; // pixelSize 1
		crsr[map + 44] = (byte) (table >> 8); crsr[map + 45] = (byte) table;
		for (int y = 0; y < 16; y++) { crsr[data + y * 2] = (byte) 0xFF; crsr[data + y * 2 + 1] = (byte) 0xFF; } // all index 1
		crsr[table + 7] = 1; // ctSize 1: two entries
		crsr[table + 8 + 1] = 0; crsr[table + 10] = (byte) 0xFF; crsr[table + 12] = (byte) 0xFF; crsr[table + 14] = (byte) 0xFF; // 0 white
		crsr[table + 16 + 1] = 1; crsr[table + 18] = (byte) 0xFF; // 1 red
		Files.write(stack.resolve("crsr_201.data"), crsr);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OStack st = HZ.stack();
		st.rsrc.addResource(200, "CURS", "Dot", "CURS_200.data", "8", "8");
		st.rsrc.addResource(201, "CURS", "", "CURS_201.data", "8", "8");
		st.rsrc.addResource(201, "crsr", "", "crsr_201.data", "8", "8");
		st.setScript("on watchIt\nset the cursor to watch\nwait 2 ticks\nset the cursor to plus\nend watchIt");
		// at idle the browse tool's hand (the stack's CURS 128, else the browser's), as the desktop's card window
		String hand = "[" + HzCursors.css(st, "hand") + "]";
		check(hand.equals("[pointer]"), "the browser's hand without a CURS 128: " + hand);

		// named cursors while the handler runs, the page's own at idle
		int p = sim.posts.size();
		CorePlayerTest.msg(sim, "watchIt");
		sim.turns(5);
		check(cursors(sim, p).equals("[wait][cell]" + hand), "watch, plus, then the hand at idle: " + cursors(sim, p));
		p = sim.posts.size();
		CorePlayerTest.msg(sim, "set the cursor to none");
		check(cursors(sim, p).equals("[none]" + hand), "none: " + cursors(sim, p));
		// a cursor the stack does not have: nothing
		p = sim.posts.size();
		CorePlayerTest.msg(sim, "set the cursor to \"NoSuchCursor\"");
		check(cursors(sim, p).isEmpty(), "an unknown cursor changes nothing: " + cursors(sim, p));

		// the stack's CURS by name and by ID: a PNG at its hot spot; its crsr first
		String dot = HzCursors.css(st, "Dot"), byId = HzCursors.css(st, "200"), colour = HzCursors.css(st, "201");
		check(dot != null && dot.startsWith("url(\"data:image/png;base64,") && dot.endsWith("\") 8 8, auto"), "CURS by name: " + dot);
		check(dot.equals(byId), "the same CURS by ID");
		check(colour != null && !colour.equals(dot), "crsr 201 before CURS 201");
		HzImage c = HzCursors.curs(curs), r = HzCursors.crsr(crsr);
		check(c.get(8, 8) == 0xFF000000 && c.get(7, 7) == 0xFFFFFFFF && c.get(0, 0) == 0, "CURS pixels: black, white rim, transparent " + Integer.toHexString(c.get(8, 8)) + " " + Integer.toHexString(c.get(7, 7)) + " " + Integer.toHexString(c.get(0, 0)));
		check(r.get(8, 8) == 0xFFFF0000 && r.get(0, 0) == 0, "crsr pixels: the colour where the mask is, transparent elsewhere " + Integer.toHexString(r.get(8, 8)) + " " + Integer.toHexString(r.get(0, 0)));

		// set during a press (mouseStillDown): it stays until the mouse goes up
		OCard cd = st.curCard;
		for (OField f : new java.util.ArrayList<>(cd.fldList)) f.setVisible(false);
		for (OButton b : new java.util.ArrayList<>(cd.btnList)) b.setVisible(false);
		if (cd.bg != null) {
			cd.bg.setScript("");
			for (OField f : new java.util.ArrayList<>(cd.bg.fldList)) f.setVisible(false);
			for (OButton b : new java.util.ArrayList<>(cd.bg.btnList)) b.setVisible(false);
		}
		cd.setScript("on mouseStillDown\nset the cursor to cross\nend mouseStillDown");
		sim.loop.markDirty();
		sim.turns(3);
		p = sim.posts.size();
		sim.mouseX = 300; sim.mouseY = 200; sim.down = true;
		sim.events.add(new int[]{PlayerHost.DOWN, 300, 200, 0, 0, 0, 1});
		sim.turns(20);
		check(cursors(sim, p).equals("[crosshair]"), "the press's cursor stays while the mouse is down: " + cursors(sim, p));
		sim.down = false;
		sim.events.add(new int[]{PlayerHost.UP, 300, 200, 0, 0, 0, 1});
		sim.turns(10);
		check(cursors(sim, p).equals("[crosshair]" + hand), "and goes at the release: " + cursors(sim, p));

		// the I-beam over an unlocked field, the hand again off it; the button tool: the page's own arrow
		cd.setScript("");
		sim.mouseX = 5; sim.mouseY = 5; // (off the new field, which the press above was on)
		CorePlayerTest.msg(sim, "doMenu \"New Field\"");
		CorePlayerTest.msg(sim, "choose browse tool");
		OField nf = cd.fldList.get(cd.fldList.size() - 1);
		p = sim.posts.size();
		sim.mouseX = nf.left + 10; sim.mouseY = nf.top + 10;
		sim.events.add(new int[]{PlayerHost.MOVE, sim.mouseX, sim.mouseY, 0, 0, 0, 0});
		sim.turns(3);
		sim.mouseX = 5; sim.mouseY = 5;
		sim.events.add(new int[]{PlayerHost.MOVE, 5, 5, 0, 0, 0, 0});
		sim.turns(3);
		check(cursors(sim, p).equals("[text]" + hand), "the I-beam over an unlocked field, then the hand: " + cursors(sim, p));
		p = sim.posts.size();
		CorePlayerTest.msg(sim, "choose button tool");
		sim.events.add(new int[]{PlayerHost.MOVE, 6, 6, 0, 0, 0, 0});
		sim.turns(3);
		check(cursors(sim, p).equals("[]"), "the button tool: the page's own arrow: " + cursors(sim, p));
		CorePlayerTest.msg(sim, "choose browse tool");
		System.out.println("CorePlayerCursorTest OK");
		System.exit(0);
	}
}
