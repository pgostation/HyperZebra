import java.nio.file.*;

/**
 * P2: the browser player's loop (PlayerLoop, run on the JVM through tools/wasm-core/PlayerSim with a scripted host and the
 * sim's clock). Real presses and releases at the points CorePointerTest clicks give the parts the same messages
 * (mouseDown/StillDown/Up, open/close/exitField, in order), hilites and clickLoc as the core's click at, which CorePointerTest
 * holds to the desktop's. And: typing into the field clicked (Return, Backspace, closeField when the card is clicked), wait
 * takes its time, answer and ask take the host's reply, a click while a handler runs ends repeat until the mouseClick,
 * Command-period stops a handler that never ends, the menu bar goes to the page (a choice and a Command key reach doMenu, a
 * choice while a handler runs is dropped and the page told to grey the bar,
 * create menu, hide menubar), play gives the host the sound once and each note (pitch, length, rests; the sound, play
 * stop), AddColor colours the card (PICT, its QuickTime JPEG, and cicn decoded as the desktop does),
 * an external the stack carries but the browser cannot run does nothing, idle comes every 1/60 s while an idle handler runs.
 */
public class CorePlayerTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String HANDLERS = String.join("\n",
		"on mouseDown", "global gClicks", "put \"D:\" & the short name of the target & \",\" after gClicks", "pass mouseDown", "end mouseDown",
		"on mouseStillDown", "global gClicks", "put \"S:\" & the short name of the target & \",\" after gClicks", "pass mouseStillDown", "end mouseStillDown",
		"on mouseUp", "global gClicks", "put \"U:\" & the short name of the target & \",\" after gClicks", "pass mouseUp", "end mouseUp",
		"on openField", "global gClicks", "put \"O:\" & the short name of the target & \",\" after gClicks", "pass openField", "end openField",
		"on closeField", "global gClicks", "put \"C:\" & the short name of the target & \",\" after gClicks", "pass closeField", "end closeField",
		"on exitField", "global gClicks", "put \"X:\" & the short name of the target & \",\" after gClicks", "pass exitField", "end exitField",
		"on resetClicks", "global gClicks", "put empty into gClicks", "end resetClicks",
		"on reportClicks p", "global gClicks, gReport",
		"put return & p & \" \" & gClicks & \" hilites \" & the hilite of cd btn \"Check\" & \",\" & the hilite of cd btn \"Radio\" & \" clickLoc \" & the clickLoc after gReport",
		"end reportClicks",
		"on mouseEnter", "global gPointer", "put \"E:\" & the short name of the target & \",\" after gPointer", "end mouseEnter",
		"on mouseLeave", "global gPointer", "put \"L:\" & the short name of the target & \",\" after gPointer", "end mouseLeave",
		"on mouseWithin", "global gPointer", "put \"W:\" & the short name of the target & \",\" after gPointer", "end mouseWithin",
		"on spin", "global gSpin", "put 0 into gSpin", "repeat forever", "add 1 to gSpin", "end repeat", "end spin",
		"on waitClick", "global gWaited", "put 0 into gWaited", "repeat until the mouseClick", "add 1 to gWaited", "end repeat",
		"put \"clicked\" && the clickLoc into gWaited", "end waitClick");

	/** The points CorePointerTest clicks, and its click at of each (the reference). */
	static final String PROBE = String.join("\n",
		"on pointerProbe",
		"global gClicks, gPointerResult, gPoints",
		"set the hilite of cd btn \"Check\" to false",
		"set the hilite of cd btn \"Radio\" to false",
		"click at 2,2",
		"put empty into r",
		"put empty into gPoints",
		"repeat with p = 1 to 10",
		"  put empty into gClicks",
		"  if p = 1 then put the loc of cd btn \"Check\" into pt",
		"  if p = 2 then put the loc of cd btn \"Radio\" into pt",
		"  if p = 3 then put the loc of cd btn \"Icon Target\" into pt",
		"  if p = 4 then put the loc of cd fld \"Scratch\" into pt",
		"  if p = 5 then put the loc of cd fld \"Hint\" into pt",
		"  if p = 6 then put the loc of cd fld \"Log\" into pt",
		"  if p = 7 then put \"2,2\" into pt",
		"  if p = 8 then put \"-5,-5\" into pt",
		"  if p = 9 then put the loc of cd btn \"Check\" into pt",
		"  if p = 10 then put (the right of cd btn \"Check\" - 1) & \",\" & (the bottom of cd btn \"Check\" - 1) into pt",
		"  put pt into line p of gPoints",
		"  click at pt",
		"  put return & p & \" \" & gClicks & \" hilites \" & the hilite of cd btn \"Check\" & \",\" & the hilite of cd btn \"Radio\" & \" clickLoc \" & the clickLoc after r",
		"end repeat",
		"click at 2,2",
		"put r into gPointerResult",
		"end pointerProbe");

	static String global(String name) {
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase(name)) return g.valueList.get(i);
		return "";
	}

	/** A line typed into the message box (Return), and turns of the loop until it has run. */
	static void msg(PlayerSim sim, String line) {
		sim.typed = line;
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, line.length()});
		sim.turns(10);
	}

	/** A version 2 PICT file (its 512-byte header first): one BitsRect of 8-bit pixels w x h, all colour index 1 = rgb, 0 white */
	static byte[] pict(int w, int h, int rgb) {
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		java.util.function.IntConsumer word = v -> { o.write((v >> 8) & 0xFF); o.write(v & 0xFF); };
		o.writeBytes(new byte[512]);
		word.accept(0); word.accept(0); word.accept(0); word.accept(h); word.accept(w); // size, frame
		word.accept(0x0011); word.accept(0x02FF);
		word.accept(0x0C00); word.accept(0xFFFF); word.accept(0xFFFF);
		for (int v : new int[]{0, 0, 0, 0, w, 0, h, 0, 0, 0}) word.accept(v);
		word.accept(0x0090);
		word.accept(0x8000 | w); // a PixMap, rowBytes w
		word.accept(0); word.accept(0); word.accept(h); word.accept(w); // bounds
		word.accept(0); word.accept(0); word.accept(0); word.accept(0); // version, packType, packSize
		word.accept(0x48); word.accept(0); word.accept(0x48); word.accept(0); // resolution
		word.accept(0); word.accept(8); word.accept(1); word.accept(8); // pixelType, pixelSize, cmpCount, cmpSize
		for (int i = 0; i < 6; i++) word.accept(0); // planeBytes, pmTable, pmReserved
		word.accept(0); word.accept(0); word.accept(0); word.accept(1); // ctSeed, ctFlags, two entries
		word.accept(0); word.accept(0xFFFF); word.accept(0xFFFF); word.accept(0xFFFF);
		word.accept(1); word.accept(((rgb >> 16) & 0xFF) * 257); word.accept(((rgb >> 8) & 0xFF) * 257); word.accept((rgb & 0xFF) * 257);
		for (int rect = 0; rect < 2; rect++) { word.accept(0); word.accept(0); word.accept(h); word.accept(w); } // srcRect, dstRect
		word.accept(0); // srcCopy
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o.write(1);
		if ((w * h) % 2 != 0) o.write(0);
		word.accept(0x00FF);
		return o.toByteArray();
	}

	/** A version 2 PICT file holding one CompressedQuickTime opcode: a w x h JPEG of one colour (written by ImageIO) at 0,0 */
	static byte[] jpegPict(int w, int h, int rgb) throws java.io.IOException {
		java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) im.setRGB(x, y, rgb);
		java.io.ByteArrayOutputStream jpg = new java.io.ByteArrayOutputStream();
		javax.imageio.ImageIO.write(im, "jpeg", jpg);
		byte[] data = jpg.toByteArray();
		java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
		java.util.function.IntConsumer word = v -> { body.write((v >> 8) & 0xFF); body.write(v & 0xFF); };
		java.util.function.IntConsumer lng = v -> { word.accept(v >>> 16); word.accept(v & 0xFFFF); };
		word.accept(0); // version
		int[] matrix = {0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000};
		for (int m : matrix) lng.accept(m);
		lng.accept(0); for (int i = 0; i < 4; i++) word.accept(0); // matte size, rect
		word.accept(0); // mode
		word.accept(0); word.accept(0); word.accept(h); word.accept(w); // srcRect
		lng.accept(0); lng.accept(0); // accuracy, mask size
		lng.accept(86); body.writeBytes("jpeg".getBytes()); lng.accept(0); word.accept(0); word.accept(1); // size, codec, reserved, data ref
		word.accept(1); word.accept(1); body.writeBytes("appl".getBytes()); lng.accept(0); lng.accept(512); // versions, vendor, quality
		word.accept(w); word.accept(h); lng.accept(0x480000); lng.accept(0x480000); lng.accept(data.length); word.accept(1); // size, res, data size, frames
		body.writeBytes(new byte[32]); word.accept(24); word.accept(-1 & 0xFFFF); // name, depth, clut
		body.writeBytes(data);
		if (body.size() % 2 != 0) body.write(0);
		byte[] b = body.toByteArray();
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		java.util.function.IntConsumer ow = v -> { o.write((v >> 8) & 0xFF); o.write(v & 0xFF); };
		o.writeBytes(new byte[512]);
		ow.accept(0); ow.accept(0); ow.accept(0); ow.accept(h); ow.accept(w);
		ow.accept(0x0011); ow.accept(0x02FF);
		ow.accept(0x0C00); ow.accept(0xFFFF); ow.accept(0xFFFF);
		for (int v : new int[]{0, 0, 0, 0, w, 0, h, 0, 0, 0}) ow.accept(v);
		ow.accept(0x8200); ow.accept(b.length >>> 16); ow.accept(b.length & 0xFFFF);
		o.writeBytes(b);
		ow.accept(0x00FF);
		return o.toByteArray();
	}

	/** A cicn of 8 x 8 4-bit pixels: colour index (x+y)%3 of white, red and blue, the mask's top-left 4 x 4 clear */
	static byte[] cicn() {
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		java.util.function.IntConsumer word = v -> { o.write((v >> 8) & 0xFF); o.write(v & 0xFF); };
		word.accept(0); word.accept(0); word.accept(0x8000 | 4); word.accept(0); word.accept(0); word.accept(8); word.accept(8); // iconPMap
		word.accept(0); word.accept(0); word.accept(0); word.accept(0); // pmVersion, packType, packSize
		word.accept(0x48); word.accept(0); word.accept(0x48); word.accept(0);
		word.accept(0); word.accept(4); word.accept(1); word.accept(4);
		for (int i = 0; i < 6; i++) word.accept(0);
		word.accept(0); word.accept(0); word.accept(2); word.accept(0); word.accept(0); word.accept(8); word.accept(8); // maskBMap
		word.accept(0); word.accept(0); word.accept(2); word.accept(0); word.accept(0); word.accept(8); word.accept(8); // iconBMap
		for (int y = 0; y < 8; y++) { o.write(y < 4 ? 0x0F : 0xFF); o.write(0); } // mask
		for (int y = 0; y < 8; y++) { o.write(0xAA); o.write(0); } // the 1-bit icon
		word.accept(0); word.accept(0); word.accept(0); word.accept(0); word.accept(0); word.accept(2); // iconData, ctSeed, ctFlag, ctSize
		word.accept(0); word.accept(0xFFFF); word.accept(0xFFFF); word.accept(0xFFFF);
		word.accept(1); word.accept(0xFFFF); word.accept(0); word.accept(0);
		word.accept(2); word.accept(0); word.accept(0); word.accept(0xFFFF);
		for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x += 2) o.write(((x + y) % 3) << 4 | ((x + 1 + y) % 3));
		return o.toByteArray();
	}

	/** A 'snd ' resource of format 2: one bufferCmd, a standard sound header, frames 8-bit samples of a square wave */
	/** A plain AIFF (COMM and SSND only: no INST chunk, so no base note), 8-bit mono at rate, frames of a ramp */
	static byte[] aiff(int rate, int frames) {
		java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
		java.io.DataOutputStream d = new java.io.DataOutputStream(o);
		try {
			d.writeBytes("FORM"); d.writeInt(4 + 8 + 18 + 8 + 8 + frames); d.writeBytes("AIFF");
			d.writeBytes("COMM"); d.writeInt(18); d.writeShort(1); d.writeInt(frames); d.writeShort(8);
			// the rate as an 80-bit extended number
			int e = 63 - Long.numberOfLeadingZeros(rate);
			d.writeShort(16383 + e); d.writeLong((long) rate << (63 - e));
			d.writeBytes("SSND"); d.writeInt(8 + frames); d.writeInt(0); d.writeInt(0);
			for (int i = 0; i < frames; i++) d.writeByte((i % 64) - 32);
		} catch (java.io.IOException x) { throw new RuntimeException(x); }
		return o.toByteArray();
	}

	static byte[] snd(int rate, int baseNote, int frames) {
		java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(14 + 22 + frames);
		b.putShort((short) 2).putShort((short) 0).putShort((short) 1).putShort((short) 0x8051).putShort((short) 0).putInt(14);
		b.putInt(0).putInt(frames).putInt(rate << 16).putInt(0).putInt(0).put((byte) 0).put((byte) baseNote);
		for (int i = 0; i < frames; i++) b.put((byte) ((i / 25) % 2 == 0 ? 0xC0 : 0x40));
		return b.array();
	}

	/** The text of the last post of a kind ("menus: "), or null */
	static String lastPost(PlayerSim sim, String kind) {
		for (int i = sim.posts.size() - 1; i >= 0; i--) if (sim.posts.get(i).startsWith(kind)) return sim.posts.get(i).substring(kind.length());
		return null;
	}

	/** One mouseStillDown for any number of them in a row: a real press is held for some turns, click at for one. */
	static String stillDownsOnce(String s) { return s.replaceAll("(S:[^,]*,)(\\1)+", "$1"); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzplayer");
		Path stack = dir.resolve("Player.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack);
		PlayerSim sim = PlayerSim.open(stack.toString());
		TTalk.lockErrorDialogs = true;
		OCard card = HZ.stack().curCard;
		HZ.stack().setScript(HANDLERS + "\n" + PROBE);
		card.setScript("");
		if (card.bg != null) card.bg.setScript("");
		for (OButton b : card.btnList) if (!b.name.startsWith("T:")) b.setScript("");
		for (OField f : card.fldList) f.setScript("");

		// clicks: the reference (click at), then the same points pressed and released through the player
		msg(sim, "pointerProbe");
		String reference = global("gPointerResult");
		String[] points = global("gPoints").split("\n");
		check(points.length == 10 && reference.contains("U:Check"), "the reference ran: " + reference.replace('\n', '|'));
		msg(sim, "set the hilite of cd btn \"Check\" to false");
		msg(sim, "set the hilite of cd btn \"Radio\" to false");
		sim.click(2, 2);
		msg(sim, "put empty into gReport");
		for (int p = 1; p <= 10; p++) {
			msg(sim, "resetClicks");
			String[] xy = points[p - 1].split(",");
			sim.click(Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim()));
			msg(sim, "reportClicks " + p);
		}
		sim.click(2, 2);
		String player = global("gReport");
		String[] a = stillDownsOnce(reference).split("\n", -1), b = stillDownsOnce(player).split("\n", -1);
		StringBuilder diff = new StringBuilder();
		for (int i = 0; i < Math.max(a.length, b.length); i++) {
			String x = i < a.length ? a[i] : "(none)", y = i < b.length ? b[i] : "(none)";
			if (!x.equals(y)) diff.append("\n  line ").append(i + 1).append(": click at [").append(x).append("] player [").append(y).append("]");
		}
		check(diff.length() == 0, "the player's clicks answer otherwise than click at:" + diff);

		// the pointer over parts: mouseEnter, mouseWithin with the idles, mouseLeave (to the next part, off the card)
		msg(sim, "put empty into gPointer");
		String[] check1 = points[0].split(","), radio = points[1].split(",");
		sim.mouseX = Integer.parseInt(check1[0].trim()); sim.mouseY = Integer.parseInt(check1[1].trim());
		long p0 = sim.now;
		while (sim.now - p0 < 350_000_000L) sim.turns(1);
		sim.mouseX = Integer.parseInt(radio[0].trim()); sim.mouseY = Integer.parseInt(radio[1].trim());
		sim.turns(3);
		sim.mouseX = -5; sim.mouseY = -5;
		sim.turns(3);
		String pointerLog = global("gPointer").replaceAll("(W:[^,]*,)(\\1)+", "$1");
		check(pointerLog.equals("E:Check,W:Check,L:Check,E:Radio,W:Radio,L:Radio,") || pointerLog.equals("E:Check,W:Check,L:Check,E:Radio,L:Radio,"),
			"mouseEnter, mouseWithin, mouseLeave: " + global("gPointer"));
		int withins = global("gPointer").split("W:Check", -1).length - 1;
		check(withins >= 3 && withins <= 4, "mouseWithin with each idle (every 100 ms) for 350 ms: " + withins);

		// typing into the field clicked: the keys, Return, Backspace; a click on the card closes it (closeField)
		msg(sim, "put empty into cd fld \"Scratch\"");
		msg(sim, "resetClicks");
		String[] scratch = points[3].split(",");
		sim.click(Integer.parseInt(scratch[0].trim()), Integer.parseInt(scratch[1].trim()));
		for (char c : "Hi".toCharArray()) sim.key(0, c);
		sim.key(13, 0);
		sim.key(0, 'x');
		sim.key(8, 0);
		OField field = null;
		for (OField f : card.fldList) if (f.name.equals("Scratch")) field = f;
		check(field != null && "Hi\n".equals(field.getText()), "typed into Scratch: [" + (field == null ? null : field.getText()) + "]");
		check(TTalk.openField == field, "Scratch is still open while typing");
		sim.click(2, 2);
		check(TTalk.openField == null, "the click on the card closed Scratch");
		check(global("gClicks").contains("O:Scratch") && global("gClicks").contains("C:Scratch"), "openField and closeField: " + global("gClicks"));

		// wait takes its time (the sim's clock moves only while the player sleeps)
		sim.typed = "wait 30 ticks";
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		long t0 = sim.now;
		sim.loop.step(); // the turn that runs it (its own sleeps only)
		long waited = (sim.now - t0) / 1_000_000L;
		sim.turns(5);
		// (until the ticks have gone 30 on, as HyperCard: 29 to 30 ticks)
		check(waited >= 480 && waited < 700, "wait 30 ticks took " + waited + " ms");

		// answer and ask: the host's reply
		sim.dialogReplies.add(2);
		msg(sim, "answer \"Pick\" with \"A\" or \"B\" or \"C\"");
		msg(sim, "put it into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: B"), "answer gave B: " + sim.posts.get(sim.posts.size() - 1));
		check(sim.dialogs.contains("answer: Pick A/B/C"), "the answer dialog: " + sim.dialogs);
		sim.dialogReplies.add(2);
		msg(sim, "ask \"Name?\" with \"Zebra\"");
		msg(sim, "put it into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: Zebra"), "ask gave Zebra: " + sim.posts.get(sim.posts.size() - 1));

		// input while a handler runs: a click ends repeat until the mouseClick (and sets the clickLoc)
		sim.nanosPerLook = 10_000;
		sim.at(50_000_000L, new int[]{PlayerHost.DOWN, 7, 9, 0, 0, 0, 1});
		sim.at(60_000_000L, new int[]{PlayerHost.UP, 7, 9, 0, 0, 0, 1});
		msg(sim, "waitClick");
		sim.turns(10);
		check(global("gWaited").equals("clicked 7,9"), "repeat until the mouseClick: " + global("gWaited"));
		// a click off the card (the page round it: the card window moved off the page) is the running handler's mouseClick too
		sim.at(50_000_000L, new int[]{PlayerHost.DOWN, -30, 600, 0, 0, 0, 1});
		sim.at(60_000_000L, new int[]{PlayerHost.UP, -30, 600, 0, 0, 0, 1});
		msg(sim, "waitClick");
		sim.turns(10);
		check(global("gWaited").equals("clicked -30,600"), "a click off the card ends repeat until the mouseClick: " + global("gWaited"));
		PlayerUiHost.mouseClicked = false;
		sim.click(-30, 600); // idle: off the card is nothing (no mouseClick left for the next handler)
		sim.turns(3);
		check(!PlayerUiHost.mouseClicked, "an idle click off the card is nothing");

		// Command-period stops a handler that never ends; what comes after runs
		sim.abortAt = sim.now + 50_000_000L;
		msg(sim, "spin");
		msg(sim, "put \"after\" into msg");
		check(TTalk.idle, "spin was stopped");
		check(Integer.parseInt(global("gSpin")) > 100, "spin ran: " + global("gSpin"));
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: after"), "the next line ran: " + sim.posts.get(sim.posts.size() - 1));
		sim.nanosPerLook = 0;

		// visual effects: a go with a queued effect takes HyperCard's time (wipe left fast: 13 ticks) in frames, and ends on the card
		int framesBefore = sim.frames;
		sim.typed = "do \"visual effect wipe left fast\" & return & \"go next card\""; // (one handler: the queue ends with it)
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		long e0 = sim.now;
		sim.loop.step();
		long effectMs = (sim.now - e0) / 1_000_000L;
		int effectFrames = sim.frames - framesBefore;
		check(effectMs >= 200 && effectMs < 300 && effectFrames >= 10, "wipe left fast: " + effectMs + " ms, " + effectFrames + " frames");
		check(!HZ.lockedScreen, "the screen is unlocked after the effect");
		int[] shown = sim.image.getRGB(0, 0, sim.image.getWidth(), sim.image.getHeight(), null, 0, sim.image.getWidth());
		sim.loop.draw();
		int[] card2 = sim.image.getRGB(0, 0, sim.image.getWidth(), sim.image.getHeight(), null, 0, sim.image.getWidth());
		check(java.util.Arrays.equals(shown, card2), "the effect ended on the card");
		// lock screen: nothing is shown until the unlock, which plays its effect (dissolve fast: 17 ticks)
		sim.typed = "do \"lock screen\" & return & \"go prev card\" & return & \"wait 10 ticks\" & return & \"unlock screen with dissolve fast\"";
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		framesBefore = sim.frames;
		e0 = sim.now;
		sim.loop.step();
		effectMs = (sim.now - e0) / 1_000_000L;
		effectFrames = sim.frames - framesBefore;
		check(effectMs >= 150 + 280 && effectMs < 160 + 380 && effectFrames >= 15, "lock screen, wait 10 ticks, unlock screen with dissolve fast: " + effectMs + " ms, " + effectFrames + " frames");
		check(!HZ.lockedScreen && HZ.stack().curCard == card, "unlocked, on the first card again");

		// menus: the bar goes to the page when it changes; an item chosen there and a Command key reach doMenu
		String menus = lastPost(sim, "menus: ");
		check(menus != null && menus.contains("M\tGo\n") && menus.contains("I\tNext\t1\t0\t3\n"), "the menu bar was sent: " + menus);
		int cards = HZ.stack().cardIdList.size();
		sim.typed = "Go\nNext";
		sim.events.add(new int[]{PlayerHost.MENU, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(10);
		check(HZ.stack().curCard.id == HZ.stack().cardIdList.get(1 % cards), "Go > Next went to card 2");
		sim.mods = PlayerHost.COMMAND; sim.key(49, '1'); sim.mods = 0; sim.turns(5);
		check(HZ.stack().curCard.id == HZ.stack().cardIdList.get(0), "Command-1 (Go > First) went back to card 1");
		// chosen while a handler runs (wait 30): dropped, as the desktop's menus do; the page is told to grey its bar meanwhile
		final boolean[] chosen = {false};
		int busyFrom = sim.posts.size();
		sim.onPresent = p -> { if (!chosen[0] && !TTalk.idle) { chosen[0] = true; p.typed = "Go\nNext"; p.events.add(new int[]{PlayerHost.MENU, 0, 0, 0, 0, 0, p.typed.length()}); } };
		sim.typed = "wait 30";
		sim.events.add(new int[]{PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.turns(20);
		sim.onPresent = null;
		check(chosen[0] && HZ.stack().curCard.id == HZ.stack().cardIdList.get(0), "Go > Next chosen while a handler waited was dropped");
		java.util.List<String> busyPosts = sim.posts.subList(busyFrom, sim.posts.size()).stream().filter(x -> x.startsWith("busy: ")).toList();
		check(busyPosts.equals(java.util.List.of("busy: true", "busy: false")), "the page told the handler ran and ended: " + busyPosts);
		sim.mods = PlayerHost.COMMAND; sim.key(49, '1'); sim.mods = 0; sim.turns(5);
		msg(sim, "create menu \"Game\"");
		msg(sim, "put \"Start,-,Quit\" into menu \"Game\"");
		menus = lastPost(sim, "menus: ");
		check(menus.contains("M\tGame\nI\tStart\t1\t0\t\nS\nI\tQuit\t1\t0\t\n"), "the stack's own menu: " + menus);
		msg(sim, "hide menubar");
		check(lastPost(sim, "menus: ").startsWith("hidden\n"), "hide menubar");
		msg(sim, "show menubar");
		msg(sim, "delete menu \"Game\"");
		// the Game menu gone (File's "Import Game Assets…" has the word too: the menu's own line)
		check(!lastPost(sim, "menus: ").startsWith("hidden") && !("\n" + lastPost(sim, "menus: ")).contains("\nM\tGame\n"), "show menubar, delete menu: " + lastPost(sim, "menus: "));

		// play: the stack's 'snd ' (a standard header, 8-bit, base note 60) given to the host once, each note at its pitch and
		// length, a rest, the sound while it plays, play stop, a sound that is not there
		java.io.File sndFile = new java.io.File(HZ.stack().file.getParentFile(), "SND_9001.data");
		java.nio.file.Files.write(sndFile.toPath(), snd(22050, 60, 11025));
		HZ.stack().rsrc.addResource(9001, "SND", "Bleep", "SND_9001.data", "0", "0");
		msg(sim, "play \"Bleep\" \"c4q d4e r e\"");
		check(sim.sounds.equals(java.util.List.of("1: 11025 mono at 22050")), "the sound's samples given once: " + sim.sounds);
		check(sim.notes.equals(java.util.List.of("1 1.0000 0.5000 0-0 1.00", "1 1.1225 0.2500 0-0 1.00", "0 1.0000 0.2500 0-0 1.00", "1 1.2599 0.2500 0-0 1.00")),
			"the notes (pitch against base note 60, quarter = 0.5 s at tempo 120): " + sim.notes);
		msg(sim, "put the sound into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: Bleep"), "the sound while it plays: " + sim.posts.get(sim.posts.size() - 1));
		long s0 = sim.now;
		while (sim.now - s0 < 1_400_000_000L) sim.turns(1);
		msg(sim, "put the sound into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: done"), "the sound when the notes have played: " + sim.posts.get(sim.posts.size() - 1));
		msg(sim, "play \"bleep\"");
		check(sim.sounds.size() == 1 && sim.notes.get(sim.notes.size() - 1).equals("1 1.0000 0.5000 0-0 1.00"), "the whole sound by its name in any case, decoded once: " + sim.notes);
		msg(sim, "play stop");
		check(sim.notes.get(sim.notes.size() - 1).equals("stop"), "play stop");
		msg(sim, "put the sound into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: done"), "nothing plays after play stop");
		// HyperCard's own Harpsichord as Export for Web adds it (Home's SND_128.aiff: a plain AIFF, no INST chunk) plays from
		// its base note 67 as on the desktop (TSound.builtInNoteInfo), not middle C: HyperPiece 2's notes were 7 semitones high
		java.io.File harpFile = new java.io.File(HZ.stack().file.getParentFile(), "SND_9002.aiff");
		java.nio.file.Files.write(harpFile.toPath(), aiff(22050, 4000));
		HZ.stack().rsrc.addResource(9002, "SND", "Harpsichord", "SND_9002.aiff", "0", "0");
		int harpFrom = sim.notes.size();
		msg(sim, "play harpsichord c4 a5");
		check(sim.notes.subList(harpFrom, sim.notes.size()).equals(java.util.List.of("2 0.6674 0.5000 0-0 1.00", "2 2.2449 0.5000 0-0 1.00")),
			"Harpsichord against base note 67: " + sim.notes.subList(harpFrom, sim.notes.size()));
		msg(sim, "play stop");
		msg(sim, "do \"play \" & quote & \"No Such Sound\" & quote & return & \"put the result into msg\"");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: Couldn't load sound"), "a missing sound: " + sim.posts.get(sim.posts.size() - 1));
		// sound data in place of a name: a WAV (two seconds at 50 Hz)'s bytes made with binaryEncode (an array's samples at once) given to the host
		// once and played as a sound of its own, the sound "data"; the same bytes again are not sent again; play … looping
		// beside the queue (a voice of its own at full gain), play stop looping, play stop ends it too
		msg(sim, "do \"global gS\" & return & \"repeat with i = 0 to 99\" & return & \"put (i mod 10) * 1000 - 5000 into gS[i]\" & return & \"end repeat\"");
		msg(sim, "global gS, gW");
		msg(sim, "put binaryEncode(\"a4ia4a4issiissa4is*\", \"RIFF\", 236, \"WAVE\", \"fmt \", 16, 1, 1, 50, 100, 2, 16, \"data\", 200, gS) into gW");
		int dataSounds = sim.sounds.size(), dataNotes = sim.notes.size();
		msg(sim, "play gW");
		check(sim.sounds.size() == dataSounds + 1 && sim.sounds.get(dataSounds).equals("3: 100 mono at 50")
			&& sim.notes.subList(dataNotes, sim.notes.size()).equals(java.util.List.of("3 1.0000 2.0000 0-0 1.00")), "sound data played: " + sim.sounds + " " + sim.notes);
		msg(sim, "put the sound into msg");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: data"), "the sound of sound data: " + sim.posts.get(sim.posts.size() - 1));
		msg(sim, "play gW");
		check(sim.sounds.size() == dataSounds + 1 && sim.notes.size() == dataNotes + 2, "the same sound data again, not sent again: " + sim.sounds);
		int dataVoices = sim.voices.size();
		msg(sim, "play gW looping");
		msg(sim, "play \"bleep\"");
		msg(sim, "play stop looping");
		msg(sim, "play gW looping");
		msg(sim, "play stop");
		check(sim.voices.subList(dataVoices, sim.voices.size()).equals(java.util.List.of("start 1 3 looping", "gains 1 1.000 1.000", "stop 1",
				"start 2 3 looping", "gains 2 1.000 1.000", "stop 2")) && sim.notes.get(sim.notes.size() - 1).equals("stop")
				&& sim.notes.get(sim.notes.size() - 2).equals("1 1.0000 0.5000 0-0 1.00"),
			"play … looping beside the queue (bleep queued as before), play stop looping, play stop: " + sim.voices + " " + sim.notes);

		// colour (P3): PICT and cicn as the desktop decodes them; AddColor's colorPict, colorRect with a bevel, colorCard from the
		// card's colour objects, effects inside the picture's rectangle in its ticks, remove; an external the stack carries
		// but the browser cannot run does nothing
		byte[] redPict = pict(16, 8, 0xFF0000);
		java.awt.image.BufferedImage deskPict = PictureFile.loadPICT(redPict == null ? null : java.util.Arrays.copyOfRange(redPict, 512, redPict.length));
		HzImage corePict = HzPict.decode(redPict, null);
		check(corePict != null && deskPict != null && corePict.width == 16 && corePict.height == 8 && corePict.get(3, 3) == deskPict.getRGB(3, 3) && corePict.get(3, 3) == 0xFFFF0000,
			"a PICT's bits as the desktop reads them: " + (corePict == null ? "none" : Integer.toHexString(corePict.get(3, 3))));
		byte[] jpeg = jpegPict(16, 8, 0x3366CC);
		java.awt.image.BufferedImage deskJpeg = PictureFile.loadPICT(java.util.Arrays.copyOfRange(jpeg, 512, jpeg.length));
		HzImage coreJpeg = HzPict.decode(jpeg, null);
		boolean jpegNear = coreJpeg != null && deskJpeg != null && coreJpeg.width == 16 && coreJpeg.height == 8;
		for (int y = 0; jpegNear && y < 8; y++) for (int x = 0; x < 16; x++)
			for (int sh = 0; sh <= 16; sh += 8) if (Math.abs(((coreJpeg.get(x, y) >> sh) & 0xFF) - ((deskJpeg.getRGB(x, y) >> sh) & 0xFF)) > 8) jpegNear = false;
		check(jpegNear, "a QuickTime JPEG in a PICT, within a few levels of the desktop's ImageIO: " + (coreJpeg == null ? "none" : Integer.toHexString(coreJpeg.get(3, 3)) + " / " + (deskJpeg == null ? "none" : Integer.toHexString(deskJpeg.getRGB(3, 3)))));
		byte[] icon = cicn();
		java.awt.image.BufferedImage deskIcon = HCResource.decodeCicn(icon);
		HzImage coreIcon = HzImages.cicn(icon);
		boolean iconSame = coreIcon != null && deskIcon != null && coreIcon.width == 8;
		for (int y = 0; iconSame && y < 8; y++) for (int x = 0; x < 8; x++) {
			int c = coreIcon.get(x, y), d = deskIcon.getRGB(x, y);
			if (c != d && !((c >>> 24) == 0 && (d >>> 24) == 0)) iconSame = false;
		}
		check(iconSame && (coreIcon.get(1, 1) >>> 24) == 0 && coreIcon.get(5, 5) == 0xFFFF0000, "a cicn as HCResource.decodeCicn reads it");
		java.nio.file.Files.write(new java.io.File(HZ.stack().file.getParentFile(), "PICT_9100.pict").toPath(), redPict);
		HZ.stack().rsrc.addResource(9100, "PICT", "Redbox", "PICT_9100.pict", "0", "0");
		msg(sim, "AddColor colorPict,cd,Redbox,\"0,0\",o");
		HzImage layer = HzAddColor.layer(HZ.stack());
		check(layer != null && layer.get(3, 3) == 0xFFFF0000 && (layer.get(20, 3) >>> 24) == 0, "colorPict at 0,0 in the colour picture");
		check(sim.image.getRGB(3, 3) == 0xFFFF0000, "the colour over the white card: " + Integer.toHexString(sim.image.getRGB(3, 3)));
		msg(sim, "AddColor colorRect,cd,\"30,30,50,40\",\"0,0,65535\",1");
		layer = HzAddColor.layer(HZ.stack());
		check(layer.get(30, 30) == 0xFF0000FF && layer.get(31, 31) == 0xFF7F7FFF && layer.get(40, 38) == 0xFF0000BF && layer.get(3, 3) == 0xFFFF0000,
			"colorRect: the outer ring, the light and dark bevel, over the colours there: " + Integer.toHexString(layer.get(31, 31)) + " " + Integer.toHexString(layer.get(40, 38)));
		java.util.List<String> traced = new java.util.ArrayList<>();
		PlayerLoop.trace = traced::add;
		msg(sim, "AddColor colorPict,cd,Redbox,\"100,100\",o,fromLeft,30");
		String effect = traced.stream().filter(l -> l.startsWith("addcolor effect")).findFirst().orElse("");
		check(effect.startsWith("addcolor effect " + HzAddColor.effectNumber("fromLeft") + " in 100,100,16x8 in 500 ms") && HzAddColor.effectNumber("fromLeft") == HzAddColor.effectNumber("wipe right") && Integer.parseInt(effect.replaceAll(".*ms, (\\d+) frames.*", "$1")) >= 20,
			"fromLeft (wipe right) inside the picture, 30 ticks: " + effect);
		traced.clear();
		msg(sim, "AddColor colorPict,cd,Redbox,\"200,100\",o,dissolve,60");
		effect = traced.stream().filter(l -> l.startsWith("addcolor effect")).findFirst().orElse("");
		check(effect.startsWith("addcolor effect 111 in 200,100,16x8 in 500 ms"), "dissolve shows it in half its 60 ticks: " + effect);
		PlayerLoop.trace = null;
		msg(sim, "AddColor remove");
		check(HzAddColor.layer(HZ.stack()) == null && sim.image.getRGB(3, 3) != 0xFFFF0000, "remove: black and white again");
		Rsrc.addcolorClass colors = HZ.stack().rsrc.new addcolorClass(Integer.toString(HZ.stack().curCard.id), false);
		colors.objList.add(HZ.stack().rsrc.new RectObject(new java.awt.Rectangle(0, 0, 10, 10), 0, java.awt.Color.GREEN, true));
		HZ.stack().rsrc.addcolorList.add(colors);
		msg(sim, "AddColor colorCard");
		check(HzAddColor.layer(HZ.stack()) != null && HzAddColor.layer(HZ.stack()).get(3, 3) == 0xFF00FF00 && sim.image.getRGB(3, 3) == 0xFF00FF00, "colorCard: the card's colour objects");
		msg(sim, "AddColor disableObject,cd,1");
		msg(sim, "AddColor colorCard");
		check((HzAddColor.layer(HZ.stack()).get(3, 3) >>> 24) == 0, "a disabled colour object is not drawn");
		msg(sim, "AddColor remove");
		HZ.stack().rsrc.addXcmd(new Rsrc.xcmdClass("9300", "command", "NotHereXCMD", "XCMD_68k_9300.data", "mac68k", "0"));
		msg(sim, "do \"NotHereXCMD 1,2\" & return & \"put \" & quote & \"after:\" & quote & \" & the result into msg\"");
		check(sim.posts.get(sim.posts.size() - 1).equals("msg: after:"), "an external of the stack the browser cannot run does nothing: " + sim.posts.get(sim.posts.size() - 1));

		// the long name of the stack: a full path on the player's disk, as the desktop names the root (HyperPiece 2 card 50),
		// and the path finds the stack again
		msg(sim, "put the long name of this stack into gLong");
		check(global("gLong").startsWith("stack \"Macintosh HD:") && !global("gLong").contains("::"), "the long name is a full path: " + global("gLong"));
		msg(sim, "put there is a stack (value of word 2 of the long name of this stack) into gThere");
		check(global("gThere").equals("true"), "the long name's path is the stack: " + global("gThere"));

		// Osaka as the desktop draws it: every two-byte glyph an em, the full-width space too (macOS's own Osaka is proportional,
		// its full-width space a third of an em: HyperPiece 2 card 93's hidden answers showed)
		check(HzFonts.families("Osaka").startsWith("'Hiragino Kaku Gothic ProN'") && HzFonts.families("Osaka").contains("Osaka"), "Osaka: an em-wide family first, Osaka itself after: " + HzFonts.families("Osaka"));
		if (java.util.Arrays.asList(java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()).contains("Hiragino Kaku Gothic ProN")) {
			Java2DGfx fg = new Java2DGfx(new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB));
			CardRenderer.setRunFont(fg, "Osaka", 12, 0);
			check(fg.textWidth("日本　　　") == 60, "Osaka 12: two kanji and three full-width spaces are 60 pixels: " + fg.textWidth("日本　　　"));
		}

		// idle: every 1/60 s while an idle handler runs
		HZ.stack().setScript(HZ.stack().getScript() + "\non idle\nglobal gIdle\nadd 1 to gIdle\npass idle\nend idle");
		msg(sim, "put 0 into gIdle");
		int before = Integer.parseInt(global("gIdle"));
		long start = sim.now;
		while (sim.now - start < 1_000_000_000L) sim.turns(1);
		int idles = Integer.parseInt(global("gIdle")) - before;
		check(idles >= 58 && idles <= 62, "idle in one second with an idle handler: " + idles);

		System.out.println(player);
		System.out.println("CorePlayerTest OK (" + a.length + " lines alike, wait " + waited + " ms, " + idles + " idles a second)");
		System.exit(0);
	}
}
