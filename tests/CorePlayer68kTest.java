import java.nio.file.Files;
import java.nio.file.Path;

/**
 * P4-3: a stack's own 68K externals in the browser player, run on the JVM as the 68K player runs them: PlayerSim's loop with
 * the browser's parts of the 68K VM (-Dhz.portable68k=true: PlayerVmHost, no Swing, java.io files, no PowerPC), the stack a
 * packed .hzb unpacked into files (HeadlessStacks.unpack) and PlayerExternals68k running its XFCNs:
 * - GetKeys sees the key held (the page's keyCode 65 is Mac key code 0, 'A'), and not once it is released
 * - Button is the player's button
 * - an external looping on GetNextEvent gets a key typed on the card while it runs (the player's tick takes the input)
 * - P4-4: what an external paints through the card port (thePort at entry) shows on the player's card, over it, also while the
 *   screen is locked; HyperCard's own copies of the card into the window take it away (go, unlock screen), as on the desktop
 * - P4-5: an external that opens an XWindow (App68kXWindowTest's XFCN) keeps its VM, and the window gets null events from the
 *   player's idle; the window shows over the card in a frame, and a click in it is the window's (mouse-down and mouse-up at the
 *   next idle), not HyperCard's; dragged by its title bar it moves (the Window Manager's rect too); clicked, it has the keyboard
 *   (keys go to it, not to the card); its close box sends xCloseEvt and the window goes
 * - the video driver's gamma ramps an external set (CardWindow68k.gamma, a Fade): the player's card shows through them, also
 *   while the screen is locked, without putting them on twice; the stack's close takes them away
 * - P4 sound: SndPlay of the stack's 'snd ' (synchronous) is mixed by the player (SoundMixer68k's driven mode) and streamed to
 *   the host (PlayerHost.audio), and the call returns once it has played; a square-wave synth note ('snd ' format 1) sounds
 *   through the mix too and the call waits for it; SndPlayDoubleBuffer streams the program's buffers, calling its doubleBack
 *   for each one played, until the buffer marked last
 * - the message box (HyperCard's window record "Message"): what an external paints in it reaches the page as the box's overlay
 *   (PlayerHost.messageOverlay), and hiding the box takes it away
 * - recording: SPBOpenDevice + a synchronous SPBRecord of 0.25 s fill the program's buffer from the page's microphone
 *   (PlayerSim's tone), and the microphone is closed again; SndRecord's Record/Stop dialogs make a 'snd ' of what came between
 * - Favorite Story's UxAnswer (GetNewDialog 135 + ModalDialog): the dialog has its frame (drawn through a staged surface: the
 *   browser's java.awt has none over a 32-bit buffer), Return is its default button (the modal dialog has the keyboard), and a
 *   click made while the handler ran is no mouseClick after the dialog (nor after answer)
 */
public class CorePlayer68kTest {
	static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("  ok  " + what); }

	/** Returns D0 to HyperCard as its unsigned decimal text (LongToStr, PasToZero). */
	static void returnD0(Mini68kAssembler a) {
		a.w(0x206f, 0x0004);
		a.w(0x2140, 0x0050);
		a.leaPc("buf", 1); a.w(0x2149, 0x0054);
		a.w(0x317c, 0x000d, 0x004c);
		a.w(0x2268, 0x0048, 0x4e91);
		a.w(0x206f, 0x0004);
		a.leaPc("buf", 1); a.w(0x2149, 0x0050);
		a.w(0x317c, 0x0007, 0x004c);
		a.w(0x2268, 0x0048, 0x4e91);
		a.w(0x206f, 0x0004); a.w(0x2168, 0x0070, 0x0042);
		a.w(0x4e75);
		a.label("buf"); for (int i = 0; i < 128; i++) a.w(0);
	}
	/** KeyHeld(): bit 0 of GetKeys' KeyMap (key code 0, 'A'). */
	static byte[] keyHeld() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.leaPc("km", 1); a.w(0x2f09);          // move.l a1,-(sp)
		a.w(0xa976);                           // _GetKeys
		a.leaPc("km", 1); a.w(0x7000, 0x1011); // moveq #0,d0; move.b (a1),d0
		a.w(0x0280, 0x0000, 0x0001);           // andi.l #1,d0
		returnD0(a);
		a.label("km"); for (int i = 0; i < 8; i++) a.w(0);
		return a.assemble();
	}
	/** ButtonNow(): Button's boolean (256 when down). */
	static byte[] buttonNow() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x554f, 0xa974, 0x301f);           // subq.w #2,sp; _Button; move.w (sp)+,d0
		a.w(0x0280, 0x0000, 0xffff);           // andi.l #$FFFF,d0
		returnD0(a);
		return a.assemble();
	}
	/** WaitKey(): GetNextEvent(keyDownMask) up to 2000 times; the event's message ((key code << 8) | character), 0 when none came. */
	static byte[] waitKey() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x363c, 2000);                     // move.w #2000,d3
		a.label("loop");
		a.w(0x554f, 0x3f3c, 0x0008);           // subq.w #2,sp; move.w #keyDownMask,-(sp)
		a.peaPc("evt"); a.w(0xa970);           // pea evt; _GetNextEvent
		a.w(0x301f, 0x4a40);                   // move.w (sp)+,d0; tst.w d0
		a.branch(0x66, "got");
		a.dbra(3, "loop");
		a.w(0x7000); a.branch(0x60, "ret");    // moveq #0,d0; bra ret
		a.label("got");
		a.leaPc("evt", 1); a.w(0x2029, 0x0002); // move.l message(a1),d0
		a.w(0x0280, 0x0000, 0xffff);
		a.label("ret");
		returnD0(a);
		a.label("evt"); for (int i = 0; i < 8; i++) a.w(0);
		return a.assemble();
	}

	/** PaintBox(): PaintRect of 100,200,120,240 (top, left, bottom, right) in the current port, the card window's at entry. */
	static byte[] paintBox() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.peaPc("r"); a.w(0xa8a2);             // pea r; _PaintRect
		a.w(0x7000);                           // moveq #0,d0
		returnD0(a);
		a.label("r"); a.w(100, 200, 120, 240);
		return a.assemble();
	}
	/** TargetRect(): EvalExpr "the rect of the target", its answer Handle returned as is. */
	static byte[] targetRect() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x206f, 0x0004);                   // movea.l 4(sp),a0 (the XCmdBlock)
		a.leaPc("e", 1); a.w(0x2149, 0x0050);  // lea e,a1; move.l a1,inArgs[1]
		a.w(0x317c, 0x0002, 0x004c);           // move.w #xreqEvalExpr,request
		a.w(0x2268, 0x0048, 0x4e91);           // movea.l entryPoint,a1; jsr (a1)
		a.w(0x206f, 0x0004); a.w(0x2168, 0x0070, 0x0042); // returnValue := outArgs[1]
		a.w(0x4e75);
		a.label("e"); byte[] t = "the rect of the target".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		byte[] pas = new byte[t.length + 2]; pas[0] = (byte) t.length; System.arraycopy(t, 0, pas, 1, t.length);
		for (int i = 0; i < pas.length; i += 2) a.w((pas[i] & 0xff) << 8 | (pas[i + 1] & 0xff));
		return a.assemble();
	}
	/** BarGone(): a scroll bar made in the card port (NewControl, 160,150,176,300) and disposed of at once (DisposeControl). */
	static byte[] barGone() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x598f);                           // subq.l #4,sp (the ControlHandle)
		a.peaPc("port"); a.w(0xa874);          // GetPort(port): the card window's at entry
		a.leaPc("port", 1); a.w(0x2f11);       // move.l (a1),-(sp)
		a.peaPc("r"); a.peaPc("t");            // boundsRect, title
		a.w(0x3f3c, 0x0100);                   // visible
		a.w(0x3f3c, 0x0005, 0x3f3c, 0x0000, 0x3f3c, 0x000a); // value 5, min 0, max 10
		a.w(0x3f3c, 0x0010, 0x42a7);           // scrollBarProc, refCon 0
		a.w(0xa954);                           // _NewControl
		a.w(0x554f, 0x3f3c, 0x0000);           // subq.w #2,sp; move.w #0,-(sp) (no events: the bar is shown first)
		a.peaPc("evt"); a.w(0xa970, 0x544f);   // pea evt; _GetNextEvent; addq.w #2,sp
		a.w(0xa955);                           // _DisposeControl (the Handle on the stack)
		a.w(0x7000);                           // moveq #0,d0
		returnD0(a);
		a.label("r"); a.w(160, 150, 176, 300);
		a.label("t"); a.w(0);
		a.label("evt"); for (int i = 0; i < 8; i++) a.w(0);
		a.label("port"); a.w(0, 0);
		return a.assemble();
	}
	/** Counter i of the XWindoid XFCN (App68kXWindowTest's) in the VM that loaded it, wherever it went there. */
	static int xwGlobal(Xcmd68k.Session s, int index) throws Exception {
		int base = Xcmd68k.CODE_BASE;
		for (java.util.Map.Entry<String, Integer> e : s.codeAt.entrySet()) if (e.getKey().endsWith("XWindoid.data")) base = e.getValue();
		return s.memory.readLong(base + App68kXWindowTest.xfcn().length - 18 - 36 + index * 4);
	}
	/** SpbRec(): SPBOpenDevice, then a synchronous SPBRecord into a 5512-byte buffer (0.25 s at 22050 Hz 8-bit mono); the
	 *  count recorded (SPB.count). */
	static Mini68kAssembler spbRecordCode() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x554f); a.peaPc("name"); a.w(0x4267); a.peaPc("ref");             // subq.w #2,sp; pea name; clr.w -(sp); pea ref
		a.w(0x203c, 0x0518, 0x0014, 0xa800, 0x301f);                        // SPBOpenDevice ($05180014)
		a.leaPc("spb", 1); a.leaPc("ref", 0); a.w(0x2290);                   // spb.inRefNum = ref
		a.leaPc("recbuf", 0); a.w(0x2348, 0x0010);                           // spb.bufferPtr = recbuf (returnD0 has its own "buf")
		a.w(0x554f); a.peaPc("spb"); a.w(0x4267);                            // subq.w #2,sp; pea spb; clr.w -(sp) (synchronous)
		a.w(0x203c, 0x0320, 0x0014, 0xa800, 0x301f);                        // SPBRecord ($03200014)
		a.leaPc("spb", 1); a.w(0x2029, 0x0004);                              // move.l spb.count,d0
		returnD0(a);
		a.label("name"); a.w(0); a.label("ref"); a.l(0);
		a.label("spb"); a.l(0); a.l(0); a.l(0); a.l(5512); a.l(0); a.l(0); a.l(0); a.l(0); a.w(0, 0);
		a.label("recbuf"); for (int i = 0; i < 2756; i++) a.w(0);
		return a;
	}
	/** SndRec(): SndRecord(nil, (0,0), 'good', &h); the size of the 'snd ' it made (0 when it made none). */
	static byte[] sndRecord() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x554f, 0x42a7, 0x42a7, 0x2f3c, 0x676f, 0x6f64); a.peaPc("h");  // subq.w #2,sp; filter nil; corner 0; 'good'; pea h
		a.w(0x203c, 0x0804, 0x0014, 0xa800, 0x301f);                        // SndRecord ($08040014)
		a.w(0x7000); a.leaPc("h", 1); a.w(0x2051, 0x2008); a.branch(0x67, "none"); // moveq #0,d0; movea.l h,a0; move.l a0,d0; beq
		a.w(0xa025);                                                         // _GetHandleSize (d0)
		a.label("none");
		returnD0(a);
		a.label("h"); a.l(0);
		return a.assemble();
	}
	/** ScrapRT(): ZeroScrap, PutScrap of 4 bytes of TEXT, GetScrap(nil, 'TEXT', offset): the length it finds (the browser's
	 *  Scrap Manager, in memory: there was none, and GetScrap stopped PgColorX's PastePict as an unsupported Mac API) */
	static byte[] scrapRoundTrip() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x598f, 0xa9fc, 0x588f);                                  // ZeroScrap
		a.w(0x598f, 0x2f3c, 0x0000, 0x0004, 0x2f3c, 0x5445, 0x5854); // subq.l #4,sp; move.l #4,-(sp); move.l #'TEXT',-(sp)
		a.peaPc("txt"); a.w(0xa9fe, 0x588f);                          // pea txt; _PutScrap; addq.l #4,sp
		a.w(0x598f, 0x42a7, 0x2f3c, 0x5445, 0x5854);                  // subq.l #4,sp; clr.l -(sp) (nil); move.l #'TEXT',-(sp)
		a.peaPc("off"); a.w(0xa9fd, 0x201f);                          // pea off; _GetScrap; move.l (sp)+,d0
		returnD0(a);
		a.label("txt"); a.w(0x6869, 0x6869);
		a.label("off"); a.l(0);
		return a.assemble();
	}
	/** Cover(): The Haunted House's BasicCover - an XWindow of 640x480 (noGrowDocProc) over the whole screen, then
	 *  SelectWindow(the card window) so that it lies behind the card: its window record (0 before) */
	static byte[] cover() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x206f, 0x0004);                         // MOVEA.L 4(SP),A0: paramPtr
		a.w(0x0c50, 0xffff); a.branch(0x67, "event"); // CMPI.W #-1,(A0); BEQ event
		a.leaPc("rect", 1); a.w(0x2149, 0x0064);      // in5 = rect
		a.leaPc("title", 1); a.w(0x2149, 0x0068);     // in6 = title
		a.w(0x217c, 0x0000, 0x0001, 0x0054);          // in1 = visible
		a.w(0x42a8, 0x0050, 0x42a8, 0x006c);          // in0 color, in7 floating = 0
		a.w(0x217c, 0x0000, 0x0004, 0x0060);          // in4 procID = 4
		a.w(0x317c, 0x0064, 0x004c);                  // request 100 NewXWindow
		a.w(0x2268, 0x0048, 0x4e91);                  // MOVEA.L entryPoint(A0),A1; JSR (A1)
		a.w(0x2f08);                                  // MOVE.L A0,-(SP)
		a.w(0x2f3c, 0x0010, 0x0000, 0xa91f);          // MOVE.L #$00100000,-(SP); _SelectWindow (the card window)
		a.w(0x205f);                                  // MOVEA.L (SP)+,A0
		a.w(0x2028, 0x0070);                          // MOVE.L outArgs[0](A0),D0: the window
		returnD0(a);
		a.label("event"); a.w(0x4e75);                // its events: nothing
		a.label("rect"); a.w(0, 0, 480, 640); a.label("title"); a.pstr("DCBackGroundWnd");
		return a.assemble();
	}
	/** PaintMsg(): SetPort(the message box's window record), PaintRect(2,10,12,50) in it. */
	static byte[] paintMessage() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		int rec = Xcmd68k.MESSAGE_WINDOW_RECORD;
		a.w(0x2f3c, rec >>> 16, rec & 0xffff, 0xa873); // move.l #record,-(sp); _SetPort
		a.peaPc("r"); a.w(0xa8a2, 0x7000);           // PaintRect(r); moveq #0,d0
		returnD0(a);
		a.label("r"); a.w(2, 10, 12, 50);
		return a.assemble();
	}
	/** DblBuf(): SndNewChannel(sampledSynth), then SndPlayDoubleBuffer of two 8-bit 11025 Hz buffers (filled, ready); its
	 *  doubleBack counts its calls and marks the buffer ready and last. The OSErr of SndPlayDoubleBuffer. */
	static byte[] doubleBuffer() { return doubleBufferCode().assemble(); }
	/** Where DblBuf keeps its doubleBack's count */
	static int countOffset() { return doubleBufferCode().at("count"); }
	static Mini68kAssembler doubleBufferCode() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x554f); a.peaPc("chan"); a.w(0x3f3c, 0x0005, 0x42a7, 0x42a7, 0xa807, 0x301f); // SndNewChannel(&chan, 5, 0, nil)
		a.leaPc("hdr", 1);
		a.leaPc("buf0", 0); a.w(0x2348, 0x000c); // header bufferPtr[0]
		a.leaPc("buf1", 0); a.w(0x2348, 0x0010); // bufferPtr[1]
		a.leaPc("back", 0); a.w(0x2348, 0x0014); // doubleBack
		a.w(0x554f); a.leaPc("chan", 0); a.w(0x2f10); a.peaPc("hdr"); // subq.w #2,sp; move.l chan,-(sp); pea hdr
		a.w(0x203c, 0x0020, 0x0008, 0xa800, 0x301f, 0x0280, 0x0000, 0xffff); // SndPlayDoubleBuffer ($00200008, _SoundDispatch)
		returnD0(a);
		a.label("back");                                    // doubleBack(chan, buffer)
		a.w(0x225f, 0x205f, 0x588f);                        // movea.l (sp)+,a1; movea.l (sp)+,a0 (buffer); addq.l #4,sp
		a.w(0x217c, 0x0000, 0x0005, 0x0004);                // flags = dbBufferReady | dbLastBuffer
		a.leaPc("count", 0); a.w(0x5290, 0x4ed1);           // count++; jmp (a1)
		a.label("chan"); a.l(0); a.label("count"); a.l(0);
		a.label("hdr"); a.w(1, 8, 0, 0); a.l(0x2b110000); a.l(0); a.l(0); a.l(0);
		for (String b : new String[] {"buf0", "buf1"}) {
			a.label(b); a.l(2200); a.l(1); a.l(0); a.l(0);
			for (int i = 0; i < 1100; i++) a.w((i / 12) % 2 == 0 ? 0xc0c0 : 0x4040);
		}
		return a;
	}
	/** PlaySnd(): GetResource('snd ', 129), SndPlay(nil, it, false); the OSErr. */
	static byte[] playSnd() { return playSnd(129); }
	/** The same with the 'snd ' of that id. */
	static byte[] playSnd(int id) {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x598f, 0x2f3c, 0x736e, 0x6420, 0x3f3c, id, 0xa9a0); // subq.l #4,sp; move.l #'snd ',-(sp); move.w #id,-(sp); _GetResource
		a.w(0x245f);                                               // movea.l (sp)+,a2
		a.w(0x554f, 0x42a7, 0x2f0a, 0x4267, 0xa805);               // subq.w #2,sp; clr.l -(sp); move.l a2,-(sp); clr.w -(sp); _SndPlay
		a.w(0x301f, 0x0280, 0x0000, 0xffff);                       // move.w (sp)+,d0; andi.l #$FFFF,d0
		returnD0(a);
		return a.assemble();
	}
	/** The player's screen at x,y, RGB. */
	static int screen(PlayerSim sim, int x, int y) { return sim.image.getRGB(x, y) & 0xffffff; }

	/** ModalDlg(): Favorite Story's UxAnswer in short - GetNewDialog(135, nil, -1) (HyperCard's answer dialog, which the VM
	 *  gives externals), ShowWindow, one ModalDialog, DisposeDialog: the item hit */
	static byte[] modalDialog() {
		Mini68kAssembler a = new Mini68kAssembler(0);
		a.w(0x598f, 0x3f3c, 135, 0x42a7);            // subq.l #4,sp; move.w #135,-(sp); clr.l -(sp)
		a.w(0x2f3c, 0xffff, 0xffff, 0xa97c);          // move.l #-1,-(sp); _GetNewDialog
		a.w(0x201f); a.leaPc("dlg", 1); a.w(0x2280); // move.l (sp)+,d0; lea dlg,a1; move.l d0,(a1)
		a.leaPc("dlg", 1); a.w(0x2f11, 0xa915);       // move.l dlg,-(sp); _ShowWindow (DLOG 135 is invisible)
		a.w(0x42a7); a.peaPc("item"); a.w(0xa991);    // clr.l -(sp); pea item; _ModalDialog
		a.leaPc("dlg", 1); a.w(0x2f11, 0xa983);       // move.l dlg,-(sp); _DisposeDialog
		a.w(0x7000); a.leaPc("item", 1); a.w(0x3011); // moveq #0,d0; move.w item,d0
		returnD0(a);
		a.label("dlg"); a.l(0); a.label("item"); a.w(0);
		return a.assemble();
	}
	public static void main(String[] args) throws Exception {
		if (!Boolean.getBoolean("hz.portable68k")) throw new AssertionError("run with -Dhz.portable68k=true (the browser's parts)");
		Path dir = Files.createTempDirectory("hzplayer68k");
		Path folder = dir.resolve("src").resolve("Player68k.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		String[][] xfcns = {{"1", "KeyHeld"}, {"2", "ButtonNow"}, {"3", "WaitKey"}, {"4", "PaintBox"}, {"5", "XWindoid"}, {"6", "PlaySnd"}, {"7", "PlaySynth"}, {"8", "DblBuf"}, {"9", "PaintMsg"}, {"10", "SpbRec"}, {"11", "SndRec"}, {"12", "ScrapRT"}, {"13", "Cover"}, {"14", "ModalDlg"}, {"15", "TargetRect"}, {"16", "BarGone"}};
		byte[][] code = {keyHeld(), buttonNow(), waitKey(), paintBox(), App68kXWindowTest.xfcn(), playSnd(), playSnd(130), doubleBuffer(), paintMessage(), spbRecordCode().assemble(), sndRecord(), scrapRoundTrip(), cover(), modalDialog(), targetRect(), barGone()};
		StringBuilder entries = new StringBuilder();
		for (int i = 0; i < xfcns.length; i++) {
			String file = "XFCN_68k_" + xfcns[i][0] + "_" + xfcns[i][1] + ".data";
			Files.write(folder.resolve(file), code[i]);
			entries.append("\t<externalcommand type=\"function\" platform=\"68k\" id=\"").append(xfcns[i][0]).append("\" size=\"").append(code[i].length)
				.append("\" name=\"").append(xfcns[i][1]).append("\" file=\"").append(file).append("\"/>\n");
		}
		// a 'snd ' of the stack (a square wave, 0.2 s at 11025 Hz) for PlaySnd
		Files.write(folder.resolve("SND_129.data"), CorePlayerTest.snd(11025, 60, 2205));
		// and a format 1 'snd ': the square-wave synth, one note (middle C) for 0.2 s
		java.nio.ByteBuffer synth = java.nio.ByteBuffer.allocate(20);
		synth.putShort((short) 1).putShort((short) 1).putShort((short) 1).putInt(0).putShort((short) 1).putShort((short) 40).putShort((short) 400).putInt(60);
		Files.write(folder.resolve("SND_130.data"), synth.array());
		entries.append("\t<media>\n\t\t<id>130</id>\n\t\t<type>SND</type>\n\t\t<name>Note</name>\n\t\t<file>SND_130.data</file>\n\t\t<attrs>32</attrs>\n\t</media>\n");
		entries.append("\t<media>\n\t\t<id>129</id>\n\t\t<type>SND</type>\n\t\t<name>Square</name>\n\t\t<file>SND_129.data</file>\n\t\t<attrs>32</attrs>\n\t</media>\n");
		Path xml = folder.resolve("_stack.xml");
		String s = Files.readString(xml);
		Files.writeString(xml, s.replace("</stackfile>", entries + "</stackfile>"));
		// the stack as the page gives it: one .hzb ZIP
		Path hzb = dir.resolve("Player68k.hzb");
		try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(hzb)); java.util.stream.Stream<Path> w = Files.list(folder)) {
			for (Path p : (Iterable<Path>) w::iterator) { z.putNextEntry(new java.util.zip.ZipEntry(p.getFileName().toString())); z.write(Files.readAllBytes(p)); z.closeEntry(); }
		}
		Externals68k.Runner.current = new PlayerExternals68k();
		HeadlessStacks.unpack = true;
		PlayerSim sim = PlayerSim.open(hzb.toString());
		TTalk.lockErrorDialogs = true;
		check(HZ.stack().path.contains("_unpacked"), "the packed stack is unpacked into files: " + HZ.stack().path);
		check(Files.isRegularFile(dir.resolve("_unpacked").resolve("Player68k.hzb").resolve("XFCN_68k_1_KeyHeld.data")), "with its externals' code");

		// "the target" in an EvalExpr is the target of the message whose handler called the external (TXcmd.callTarget on the
		// desktop): ScrollControl XCMD reads "the rect of the target" from its button's mouseEnter (the card's rect made its scroll
		// bar fill the card and never let go)
		CorePlayerTest.msg(sim, "set the script of cd btn \"Check\" to \"on probeT\" & return & \"global gTR\" & return & \"put TargetRect() into gTR\" & return & \"end probeT\"");
		CorePlayerTest.msg(sim, "send \"probeT\" to cd btn \"Check\"");
		check("430,248,506,266".equals(CorePlayerTest.global("gTR")), "EvalExpr \"the rect of the target\" from a button's handler: the button's (" + CorePlayerTest.global("gTR") + ")");
		// DisposeControl erases the control, and HyperCard updates that part of its card window after the call (the scroll bar of
		// ScrollControl XCMD stayed over its button: dispose took the control out of the table before erasing it, and the card
		// port has no Java2D surface here)
		int[] before = new int[150 * 16];
		for (int y = 0; y < 16; y++) for (int x = 0; x < 150; x++) before[y * 150 + x] = screen(sim, 150 + x, 160 + y);
		CorePlayerTest.msg(sim, "get BarGone()");
		sim.turns(5);
		int differ = 0;
		for (int y = 0; y < 16; y++) for (int x = 0; x < 150; x++) if (screen(sim, 150 + x, 160 + y) != before[y * 150 + x]) differ++;
		check(differ == 0, "NewControl + DisposeControl in the card port: the card as before where the bar was (" + differ + " pixels differ)");

		CorePlayerTest.msg(sim, "put KeyHeld() into gK0");
		check("0".equals(CorePlayerTest.global("gK0")), "GetKeys: no key held (" + CorePlayerTest.global("gK0") + ")");
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 65, 'a', 0});
		sim.turns(3);
		CorePlayerTest.msg(sim, "put KeyHeld() into gK1");
		check("1".equals(CorePlayerTest.global("gK1")), "GetKeys: the A key held (" + CorePlayerTest.global("gK1") + ")");
		sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, 0, 65, 'a', 0});
		sim.turns(3);
		CorePlayerTest.msg(sim, "put KeyHeld() into gK2");
		check("0".equals(CorePlayerTest.global("gK2")), "GetKeys: released (" + CorePlayerTest.global("gK2") + ")");

		sim.down = true;
		CorePlayerTest.msg(sim, "put ButtonNow() into gB1");
		sim.down = false;
		CorePlayerTest.msg(sim, "put ButtonNow() into gB0");
		check("256".equals(CorePlayerTest.global("gB1")) && "0".equals(CorePlayerTest.global("gB0")), "Button: down " + CorePlayerTest.global("gB1") + ", up " + CorePlayerTest.global("gB0"));

		// typed while the external loops: the message box line runs WaitKey, the key comes after it in the same queue
		sim.typed = "put WaitKey() into gW";
		sim.events.add(new int[] {PlayerHost.MESSAGE_BOX, 0, 0, 0, 0, 0, sim.typed.length()});
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 66, 'b', 0});
		sim.turns(20);
		int w = Integer.parseInt(CorePlayerTest.global("gW").isEmpty() ? "0" : CorePlayerTest.global("gW"));
		check((w & 0xff) == 'b' && (w >> 8) == 11, "GetNextEvent: the key typed on the card while it runs ('b', key code 11): " + Integer.toHexString(w));

		// the card window: PaintRect through the card port shows over the card
		CorePlayerTest.msg(sim, "go to card 1");
		sim.turns(5);
		check(screen(sim, 220, 110) == 0xffffff, "the card is white where the box goes (" + Integer.toHexString(screen(sim, 220, 110)) + ")");
		CorePlayerTest.msg(sim, "get PaintBox()");
		sim.turns(5);
		check(screen(sim, 220, 110) == 0 && screen(sim, 199, 110) == 0xffffff && screen(sim, 220, 121) == 0xffffff,
			"PaintRect in the card port shows on the card: " + Integer.toHexString(screen(sim, 220, 110)) + " beside it " + Integer.toHexString(screen(sim, 199, 110)));
		check(CardOverlay.drawn() != null, "as what externals drew over the card (CardOverlay)");
		CorePlayerTest.msg(sim, "go to this card");
		sim.turns(5);
		check(screen(sim, 220, 110) == 0xffffff && CardOverlay.drawn() == null, "go: HyperCard's card again, the drawing gone (" + Integer.toHexString(screen(sim, 220, 110)) + ")");
		// while the screen is locked: shown at once (an external draws straight into the window), gone with the unlock
		final int[] whileLocked = {-1};
		sim.onPresent = p -> { if (HZ.lockedScreen && p.image != null) whileLocked[0] = screen(p, 220, 110); };
		CorePlayerTest.msg(sim, "do \"lock screen\" & return & \"get PaintBox()\" & return & \"put the lockScreen into gL\"");
		sim.onPresent = null;
		check("true".equals(CorePlayerTest.global("gL")) && whileLocked[0] == 0, "through a locked screen (" + CorePlayerTest.global("gL") + ", " + Integer.toHexString(whileLocked[0]) + ")");
		sim.turns(5);
		check(!HZ.lockedScreen && screen(sim, 220, 110) == 0xffffff, "the handler's end unlocks: the card copied into the window again (" + Integer.toHexString(screen(sim, 220, 110)) + ")");

		// XWindows: the VM stays, the window gets null events at the player's idle
		CorePlayerTest.msg(sim, "get XWindoid(\"open\")");
		check(Xcmd68k.sessions().size() == 1, "an external with a window open keeps its VM (" + Xcmd68k.sessions().size() + ")");
		Xcmd68k.Session xs = Xcmd68k.sessions().get(0);
		check(xwGlobal(xs, 1) != 0 && xwGlobal(xs, 2) == 1, "NewXWindow, then xOpenEvt once the call returned");
		for (int i = 0; i < 8; i++) { sim.turns(1); Thread.sleep(60); }
		check(xwGlobal(xs, 4) >= 2, "null events from the player's idle: " + xwGlobal(xs, 4));
		// shown over the card: the window's content at its rect (60,50 - 260,150), a frame line round it, a title bar above
		sim.turns(3);
		check(screen(sim, 59, 100) == 0 && screen(sim, 260, 100) == 0 && screen(sim, 160, 49) == 0 && screen(sim, 160, 150) == 0,
			"a frame round the window " + CardOverlay.windows().stream().map(o -> o.x + "," + o.y + " " + o.pixels.width + "x" + o.pixels.height + " frame " + o.frame).toList() + ": " + Integer.toHexString(screen(sim, 59, 100)) + " " + Integer.toHexString(screen(sim, 260, 100)) + " " + Integer.toHexString(screen(sim, 160, 49)) + " " + Integer.toHexString(screen(sim, 160, 150)));
		check(screen(sim, 160, 100) == 0xffffff && CardOverlay.windows().size() == 1, "its content inside (" + Integer.toHexString(screen(sim, 160, 100)) + ", " + CardOverlay.windows().size() + " window)");
		int others = xwGlobal(xs, 5);
		PlayerUiHost.mouseClicked = false;
		sim.click(160, 100);
		for (int i = 0; i < 3; i++) { sim.turns(1); Thread.sleep(30); }
		check(xwGlobal(xs, 5) == others + 3 && !PlayerUiHost.mouseClicked, "a click in the window is the window's (activate, mouse-down, mouse-up): events " + others + " -> " + xwGlobal(xs, 5) + ", the card's mouseClick " + PlayerUiHost.mouseClicked);
		CorePlayerTest.msg(sim, "go to card 1");
		check(xwGlobal(xs, 3) == 0 && Xcmd68k.sessions().size() == 1, "a go keeps the window (no xCloseEvt)");
		// dragged by the title bar: it follows the pointer, and the Window Manager has it there once it is let go
		OXWindow ow = OXWindow.find("xwindoid");
		check(ow != null && ow.getProperty("rect").equals("60,50,260,150"), "the window's rect: " + (ow == null ? "none" : ow.getProperty("rect")));
		sim.mouseX = 150; sim.mouseY = 40; sim.down = true;
		sim.events.add(new int[] {PlayerHost.DOWN, 150, 40, 0, 0, 0, 1});
		sim.events.add(new int[] {PlayerHost.MOVE, 160, 50, 0, 0, 0, 0});
		sim.events.add(new int[] {PlayerHost.MOVE, 170, 60, 0, 0, 0, 0});
		sim.turns(2);
		check(CardOverlay.windows().get(0).x == 80 && CardOverlay.windows().get(0).y == 70, "the window follows the drag: " + CardOverlay.windows().get(0).x + "," + CardOverlay.windows().get(0).y);
		sim.down = false;
		sim.events.add(new int[] {PlayerHost.UP, 170, 60, 0, 0, 0, 1});
		// (an external that tracks its own drags gets a made-up click on its title bar once the move settled, 250 ms; one that
		// does not call DragWindow, as this one, has the window moved then: WindowManager68k.postPendingDragClick)
		for (int i = 0; i < 12; i++) { sim.turns(1); Thread.sleep(60); }
		check(ow.getProperty("rect").equals("80,70,280,170"), "moved: the window's rect is " + ow.getProperty("rect"));
		check(screen(sim, 79, 120) == 0 && screen(sim, 59, 120) != 0, "drawn at its new place");
		// it has the keyboard since it was clicked: a key goes to its VM, not to the card
		int beforeKey = xwGlobal(xs, 5);
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 65, 'a', 0});
		sim.events.add(new int[] {PlayerHost.KEY_UP, 0, 0, 0, 65, 0, 0});
		for (int i = 0; i < 3; i++) { sim.turns(1); Thread.sleep(30); }
		check(xwGlobal(xs, 5) == beforeKey + 1, "the key reached the window (keyDown; keyUp is not in the system event mask): " + beforeKey + " -> " + xwGlobal(xs, 5));
		// a click on the card takes the keyboard back
		sim.click(400, 300);
		int afterCard = xwGlobal(xs, 5);
		sim.events.add(new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 66, 'b', 0});
		for (int i = 0; i < 3; i++) { sim.turns(1); Thread.sleep(30); }
		check(xwGlobal(xs, 5) == afterCard, "after a click on the card the keys are the card's: " + afterCard + " -> " + xwGlobal(xs, 5));
		// the close box: xCloseEvt, the window and its VM go
		CardOverlay.Window shownNow = CardOverlay.windows().get(0);
		if (shownNow.closeBox) {
			sim.click(shownNow.x + 12, shownNow.y - 9);
			for (int i = 0; i < 3; i++) { sim.turns(1); Thread.sleep(30); }
			// (the VM stays: the other XFCNs of this stack share it, kept by their calls)
			check(xwGlobal(xs, 3) == 1 && CardOverlay.windows().isEmpty() && OXWindow.find("xwindoid") == null, "the close box: xCloseEvt " + xwGlobal(xs, 3) + ", windows " + CardOverlay.windows().size());
		} else System.out.println("  (the XWindoid has no close box: not tried)");
		// gamma: an inverting table, as an external's cscSetGamma leaves it, then the card window repaints (CardWindow68k.followGamma)
		int[] invert = new int[768];
		for (int i = 0; i < 768; i++) invert[i] = 255 - (i & 255);
		CardWindow68k.gamma = invert;
		CardViews68k.IMPL.repaintCardThroughLock();
		check(screen(sim, 220, 110) == 0, "the card through the gamma ramps: white shows black (" + Integer.toHexString(screen(sim, 220, 110)) + ")");
		final int[] lockedGamma = {-1};
		sim.onPresent = p -> { if (HZ.lockedScreen && p.image != null) lockedGamma[0] = screen(p, 220, 110); };
		CorePlayerTest.msg(sim, "do \"lock screen\" & return & \"get PaintBox()\"");
		sim.onPresent = null;
		check(lockedGamma[0] == 0xffffff, "locked, the box drawn through them once (black shows white): " + Integer.toHexString(lockedGamma[0]));
		CardWindow68k.gamma = null;
		CardViews68k.IMPL.repaintCardThroughLock();
		sim.turns(3);
		check(screen(sim, 220, 110) == 0xffffff, "linear again: " + Integer.toHexString(screen(sim, 220, 110)));
		// sound: a synchronous SndPlay plays through the player's mix and returns when it is over
		long t0 = System.nanoTime();
		CorePlayerTest.msg(sim, "put PlaySnd() into gSnd");
		long took = (System.nanoTime() - t0) / 1_000_000;
		check("0".equals(CorePlayerTest.global("gSnd")), "SndPlay: noErr (" + CorePlayerTest.global("gSnd") + ")");
		check(sim.audioFrames >= 2205L * 44100 / 11025 && sim.audioPeak > 4000, "the sound was mixed and streamed: " + sim.audioFrames + " frames, peak " + sim.audioPeak);
		// (it returns once the last frame is mixed, which is the player's 80 ms lead before it is heard)
		check(took >= 100 && took < 5000, "the synchronous play waited for its 0.2 s (less the lead): " + took + " ms");
		// the synthesizer: a square-wave note through the mix, the call waits for it
		long framesBefore = sim.audioFrames; sim.audioPeak = 0;
		t0 = System.nanoTime();
		CorePlayerTest.msg(sim, "put PlaySynth() into gSynth");
		took = (System.nanoTime() - t0) / 1_000_000;
		check("0".equals(CorePlayerTest.global("gSynth")), "SndPlay of a synth note: noErr (" + CorePlayerTest.global("gSynth") + ")");
		check(sim.audioFrames - framesBefore >= 6000 && sim.audioPeak > 4000, "the note was mixed: " + (sim.audioFrames - framesBefore) + " frames, peak " + sim.audioPeak);
		check(took >= 100 && took < 5000, "the call waited for the 0.2 s note (less the lead): " + took + " ms");
		// SndPlayDoubleBuffer: the program's buffers stream, its doubleBack refills them until the last one
		framesBefore = sim.audioFrames; sim.audioPeak = 0;
		CorePlayerTest.msg(sim, "put DblBuf() into gDbl");
		check("0".equals(CorePlayerTest.global("gDbl")), "SndPlayDoubleBuffer: noErr (" + CorePlayerTest.global("gDbl") + ")");
		for (int i = 0; i < 40 && SoundMixer68k.get().sounding(); i++) { sim.turns(1); Thread.sleep(25); }
		Xcmd68k.Session ds = Xcmd68k.sessions().get(0);
		int dblCount = 0;
		for (java.util.Map.Entry<String, Integer> en : ds.codeAt.entrySet()) if (en.getKey().endsWith("DblBuf.data")) dblCount = ds.memory.readLong(en.getValue() + countOffset());
		check(dblCount >= 1, "the doubleBack was called for the buffers played: " + dblCount);
		check(sim.audioFrames - framesBefore >= 8000 && sim.audioPeak > 4000, "the buffers were mixed: " + (sim.audioFrames - framesBefore) + " frames, peak " + sim.audioPeak);
		check(!SoundMixer68k.get().sounding(), "the stream ended at the last buffer");
		// the message box: an external's drawing in it goes to the page over its own box, and goes when the box is hidden
		CorePlayerTest.msg(sim, "show message box");
		check(UiHost.get().msgVisible() && "msgVisible: true".equals("msgVisible: " + CorePlayerTest.lastPost(sim, "msgVisible: ")), "show message box shows the page's box");
		CorePlayerTest.msg(sim, "get PaintMsg()");
		check(sim.messageOverlay != null && sim.messageOverlayWidth == 480, "the drawing in the message box reached the page (" + sim.messageOverlayWidth + "x" + sim.messageOverlayHeight + ")");
		int inBox = sim.messageOverlay[5 * sim.messageOverlayWidth + 20], beside = sim.messageOverlay[5 * sim.messageOverlayWidth + 60];
		check((inBox >>> 24) == 0xff && (inBox & 0xffffff) == 0 && (beside >>> 24) == 0, "PaintRect's black where it painted, nothing beside it: " + Integer.toHexString(inBox) + " " + Integer.toHexString(beside));
		CorePlayerTest.msg(sim, "hide message box");
		check(sim.messageOverlay == null, "hiding the box takes the drawing away");
		// recording from the page's microphone: a synchronous SPBRecord of 0.25 s fills the buffer, then the microphone closes
		t0 = System.nanoTime();
		CorePlayerTest.msg(sim, "put SpbRec() into gRec");
		took = (System.nanoTime() - t0) / 1_000_000;
		check("5512".equals(CorePlayerTest.global("gRec")), "SPBRecord recorded the buffer's 5512 bytes: " + CorePlayerTest.global("gRec"));
		check(took >= 200 && took < 5000 && sim.micOns >= 1 && !sim.micOpen, "it took the 0.25 s (" + took + " ms) and the microphone opened and closed (" + sim.micOns + " opens, open now " + sim.micOpen + ")");
		Xcmd68k.Session rs = Xcmd68k.sessions().get(0);
		int bufAt = -1;
		for (java.util.Map.Entry<String, Integer> en : rs.codeAt.entrySet()) if (en.getKey().endsWith("SpbRec.data")) bufAt = en.getValue() + spbRecordCode().at("recbuf");
		int lo = 255, hi = 0;
		for (int i = 0; i < 5512; i++) { int v = rs.memory.readByte(bufAt + i) & 0xff; lo = Math.min(lo, v); hi = Math.max(hi, v); }
		check(bufAt > 0 && lo < 0x60 && lo > 0x48 && hi > 0xa0 && hi < 0xb8, "the buffer holds the tone, about 0x80 +- 0x2e (8-bit offset binary " + Integer.toHexString(lo) + ".." + Integer.toHexString(hi) + ")");
		// SndRecord: Record, then Stop 0.3 s later (the page's dialogs): a 'snd ' of what came between
		sim.dialogMillis = 300;
		CorePlayerTest.msg(sim, "put SndRec() into gSndRec");
		sim.dialogMillis = 0;
		int sndSize = Integer.parseInt(CorePlayerTest.global("gSndRec").isEmpty() ? "0" : CorePlayerTest.global("gSndRec"));
		check(sndSize > 22050 * 0.25 && sndSize < 22050 * 2, "SndRecord made a 'snd ' of about 0.3 s: " + sndSize + " bytes");
		CorePlayerTest.msg(sim, "put ScrapRT() into gScrap");
		check(CorePlayerTest.global("gScrap").equals("4"), "the scrap in memory: PutScrap, then GetScrap finds its 4 bytes: " + CorePlayerTest.global("gScrap"));
		// a desktop cover the external sends behind the card by selecting the card window: the card shows as before
		sim.turns(5);
		int[] cardBefore = sim.image.getRGB(0, 0, sim.image.getWidth(), sim.image.getHeight(), null, 0, sim.image.getWidth());
		CorePlayerTest.msg(sim, "put Cover() into gCover");
		sim.turns(5);
		check(!CorePlayerTest.global("gCover").isEmpty() && !CorePlayerTest.global("gCover").equals("0"), "Cover made its window: " + CorePlayerTest.global("gCover"));
		check(CardOverlay.windows().isEmpty(), "the cover is behind the card, not drawn over it: " + CardOverlay.windows().size());
		check(java.util.Arrays.equals(cardBefore, sim.image.getRGB(0, 0, sim.image.getWidth(), sim.image.getHeight(), null, 0, sim.image.getWidth())), "the card shows as before");
		// Favorite Story (Nov 11): (1) a dialog's frame is drawn by the Window Manager into the window's buffer through Java2D,
		// which the browser's java.awt cannot lay over a 32-bit buffer: UxAnswer's dialog came without its frame. (2) a click made
		// while the handler ran, before the external's ModalDialog, ended a later wait until the mouseClick at once: HyperCard's
		// dialog takes the queued click (the desktop's answer forgets it too, and so does the player's answer now)
		final CardOverlay.Window[] seen = new CardOverlay.Window[1];
		sim.onPresent = ps -> { for (CardOverlay.Window dw : CardOverlay.windows()) if (dw.pixels.width > 300) seen[0] = dw; };
		HZ.stack().curCard.setScript(String.join("\n", "on dlgTest withDialog", "global gWaited, gItem", "put empty into gWaited", "wait 20 ticks",
			"if withDialog is \"answer\" then answer \"x\"", "else if withDialog then put ModalDlg() into gItem",
			"repeat 30 times", "if the mouseClick then", "put \"clicked\" into gWaited", "exit dlgTest", "end if", "wait 1 tick", "end repeat",
			"put \"waited\" into gWaited", "end dlgTest"));
		int[] spot = CorePlayerTypeAheadTest.emptySpot(HZ.stack());
		String[][] cases = {{"false", "clicked"}, {"true", "waited"}, {"answer", "waited"}};
		for (String[] c : cases) {
			sim.at(100_000_000L, new int[] {PlayerHost.DOWN, spot[0], spot[1], 0, 0, 0, 1}); // in the wait
			sim.at(160_000_000L, new int[] {PlayerHost.UP, spot[0], spot[1], 0, 0, 0, 1});
			if (c[0].equals("true")) sim.at(900_000_000L, new int[] {PlayerHost.KEY_DOWN, 0, 0, 0, 13, 0, 0}); // Return as the page sends it (keyCode 13, no character): the dialog's OK
			CorePlayerTest.msg(sim, "dlgTest " + c[0]);
			for (int i = 0; i < 3000 && CorePlayerTest.global("gWaited").isEmpty(); i++) sim.turns(1);
			check(c[1].equals(CorePlayerTest.global("gWaited")), "a click made before " + (c[0].equals("false") ? "no dialog" : c[0].equals("true") ? "an external's ModalDialog" : "answer") + " -> " + c[1] + ": " + CorePlayerTest.global("gWaited"));
		}
		sim.onPresent = null;
		check("1".equals(CorePlayerTest.global("gItem")), "Return chose the dialog's default item: " + CorePlayerTest.global("gItem"));
		check(seen[0] != null, "the dialog showed over the card");
		HzImage dp = seen[0].pixels; int dark = 0;
		for (int y = 0; y < 3; y++) { int n = 0; for (int x = 0; x < dp.width; x++) { int v = dp.get(x, y) & 0xffffff; if (((v >> 16) & 255) + ((v >> 8) & 255) + (v & 255) < 384) n++; } dark = Math.max(dark, n); }
		check(dark > dp.width / 2, "the dialog has its frame: " + dark + " dark pixels of " + dp.width + " along its top edge");
		System.out.println("CorePlayer68kTest passed");
		System.exit(0);
	}
}
