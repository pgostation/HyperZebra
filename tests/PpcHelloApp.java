import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * A small PowerPC-only application, hand-built: a PEF code fragment (cfrg 'pwpc', no CODE resources) whose main imports
 * InterfaceLib's classic Toolbox and runs
 *   InitGraf(&qd.thePort) … InitCursor(); w = NewWindow(nil, {60,60,260,360}, "Hello PPC", true, documentProc, -1, true, 0);
 *   SetPort(w); loop: WaitNextEvent(everyEvent, &event, 10, nil)
 *     updateEvt: BeginUpdate(w); MoveTo(20, 40); DrawString("Hello, PowerPC!"); EndUpdate(w)
 *     keyDown 'q': ExitToShell()
 * (the Web export's step 5: the classic player's PowerPC path, ClassicPlayerPpcTest; the same as App68kSmokeTest's HelloApp).
 */
public final class PpcHelloApp {
	private PpcHelloApp(){}

	static final String[] IMPORTS = {"InitGraf", "InitFonts", "InitWindows", "InitMenus", "TEInit", "InitDialogs", "InitCursor",
		"NewWindow", "SetPort", "WaitNextEvent", "BeginUpdate", "EndUpdate", "MoveTo", "DrawString", "ExitToShell"};
	// the data section (r2 points at it): main's transition vector, the import slots, then the program's own data
	static final int TV_MAIN = 0, SLOTS = 8, OWN = SLOTS + 4 * IMPORTS.length;
	static final int QD = OWN, EVENT = QD + 208, BOUNDS = EVENT + 16, TITLE = BOUNDS + 8, HELLO = TITLE + 16, K = (HELLO + 20 + 7) & ~7, SCRATCH = K + 24, DATA_SIZE = SCRATCH + 8;
	/** The busy variant (buildBusy): between event calls a loop of a million rounds of integer and floating-point work, a
	 *  speed test of the PowerPC interpreter (7 instructions a round) */
	static boolean busy;

	static int d(int op, int rt, int ra, int imm) { return op << 26 | rt << 21 | ra << 16 | (imm & 0xffff); }
	static int slot(String name) { for (int i = 0; i < IMPORTS.length; i++) if (IMPORTS[i].equals(name)) return SLOTS + 4 * i; throw new IllegalArgumentException(name); }

	/** The code, with labels for the branches */
	static final class Code {
		final java.util.List<Integer> words = new java.util.ArrayList<>();
		final java.util.Map<String, Integer> labels = new java.util.HashMap<>();
		final java.util.List<Object[]> fixups = new java.util.ArrayList<>();
		Code w(int... ws) { for (int x : ws) words.add(x); return this; }
		Code label(String l) { labels.put(l, words.size() * 4); return this; }
		/** bc BO,BI to l (bo 12: branch if true, 4: if false; bi 2: cr0 eq) */
		Code bc(int bo, int bi, String l) { fixups.add(new Object[] {words.size(), l, 0}); return w(16 << 26 | bo << 21 | bi << 16); }
		Code b(String l) { fixups.add(new Object[] {words.size(), l, 1}); return w(18 << 26); }
		/** a call through the import's slot (the PowerPC calling convention's glue: r2 saved and restored) */
		Code call(String name) { return w(d(32, 12, 2, slot(name)), d(36, 2, 1, 20), d(32, 0, 12, 0), d(32, 2, 12, 4), 0x7c0903a6, 0x4e800421, d(32, 2, 1, 20)); }
		Code li(int r, int v) { return w(d(14, r, 0, v)); }
		Code la(int r, int off) { return w(d(14, r, 2, off)); } // addi r,r2,off
		int[] done() {
			int[] out = words.stream().mapToInt(Integer::intValue).toArray();
			for (Object[] f : fixups) {
				int at = (Integer) f[0], target = labels.get((String) f[1]), disp = target - at * 4;
				out[at] |= ((Integer) f[2] == 0 ? disp & 0xfffc : disp & 0x3fffffc);
			}
			return out;
		}
	}

	static int[] code() {
		Code c = new Code();
		c.w(0x7c0802a6, d(36, 0, 1, 8), d(36, 31, 1, -4), d(37, 1, 1, -96)); // mflr r0; stw r0,8(r1); stw r31,-4(r1); stwu r1,-96(r1)
		c.la(3, QD + 202).call("InitGraf");                                     // &qd.thePort
		c.call("InitFonts").call("InitWindows").call("InitMenus").call("TEInit");
		c.li(3, 0).call("InitDialogs").call("InitCursor");
		c.li(3, 0).la(4, BOUNDS).la(5, TITLE).li(6, 1).li(7, 0).li(8, -1).li(9, 1).li(10, 0).call("NewWindow");
		c.w(31 << 26 | 3 << 21 | 31 << 16 | 3 << 11 | 444 << 1);                // mr r31,r3
		c.w(31 << 26 | 31 << 21 | 3 << 16 | 31 << 11 | 444 << 1).call("SetPort"); // mr r3,r31
		if (busy) c.w(d(50, 1, 2, K), d(50, 2, 2, K + 8), d(50, 3, 2, K + 16)); // lfd f1..f3 (the loop's constants)
		c.label("loop");
		if (busy) {
			c.w(d(15, 0, 0, 0xF), 24 << 26 | 0 << 21 | 0 << 16 | 0x4240, 0x7c0903a6); // lis r0,$F; ori r0,r0,$4240; mtctr r0 (1,000,000)
			c.label("work");
			c.w(d(32, 5, 2, EVENT));                                              // lwz r5,event
			c.w(31 << 26 | 6 << 21 | 6 << 16 | 5 << 11 | 266 << 1);               // add r6,r6,r5
			c.w(21 << 26 | 6 << 21 | 7 << 16 | 3 << 11 | 0 << 6 | 31 << 1);      // rlwinm r7,r6,3,0,31
			c.w(31 << 26 | 6 << 21 | 6 << 16 | 7 << 11 | 316 << 1);               // xor r6,r6,r7
			c.w(63 << 26 | 1 << 21 | 1 << 16 | 3 << 11 | 2 << 6 | 29 << 1);      // fmadd f1,f1,f2,f3
			c.w(d(36, 6, 2, SCRATCH));                                            // stw r6,scratch
			c.bc(16, 0, "work");                                                  // bdnz work
		}
		c.li(3, -1).la(4, EVENT).li(5, busy ? 0 : 10).li(6, 0).call("WaitNextEvent");
		c.w(d(40, 0, 2, EVENT));                                                // lhz r0,event.what
		c.w(11 << 26 | 0 << 16 | 6).bc(12, 2, "update");                         // cmpwi r0,6; beq
		c.w(11 << 26 | 0 << 16 | 3).bc(12, 2, "key");                            // cmpwi r0,3; beq
		c.b("loop");
		c.label("update");
		c.w(31 << 26 | 31 << 21 | 3 << 16 | 31 << 11 | 444 << 1).call("BeginUpdate");
		c.li(3, 20).li(4, 40).call("MoveTo");
		c.la(3, HELLO).call("DrawString");
		c.w(31 << 26 | 31 << 21 | 3 << 16 | 31 << 11 | 444 << 1).call("EndUpdate");
		c.b("loop");
		c.label("key");
		c.w(d(32, 0, 2, EVENT + 2), 28 << 26 | 0 << 21 | 0 << 16 | 0xff);       // lwz r0,event.message; andi. r0,r0,$FF
		c.w(11 << 26 | 0 << 16 | 'q').bc(4, 2, "loop");                         // cmpwi r0,'q'; bne loop
		c.call("ExitToShell");
		c.b("loop");
		return c.done();
	}

	static void put(byte[] b, int o, int v) { b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >>> 16); b[o + 2] = (byte) (v >>> 8); b[o + 3] = (byte) v; }
	static void put2(byte[] b, int o, int v) { b[o] = (byte) (v >>> 8); b[o + 1] = (byte) v; }
	static void pstr(byte[] b, int o, String s) { byte[] t = s.getBytes(StandardCharsets.ISO_8859_1); b[o] = (byte) t.length; System.arraycopy(t, 0, b, o + 1, t.length); }

	/** The PEF container: code, data (main's TVector and the import slots relocated), loader (InterfaceLib's imports) */
	static byte[] pef() {
		int[] code = code();
		byte[] codeSection = new byte[code.length * 4];
		for (int i = 0; i < code.length; i++) put(codeSection, 4 * i, code[i]);
		byte[] data = new byte[DATA_SIZE];
		put(data, TV_MAIN, 0); // code offset 0; the TOC (word 2) is the data section's base: RelocTVector8 adds both
		put2(data, BOUNDS, 60); put2(data, BOUNDS + 2, 60); put2(data, BOUNDS + 4, 260); put2(data, BOUNDS + 6, 360);
		pstr(data, TITLE, busy ? "Busy PPC" : "Hello PPC"); pstr(data, HELLO, busy ? "Busy, PowerPC!" : "Hello, PowerPC!");
		long[] k = {Double.doubleToLongBits(1.0), Double.doubleToLongBits(0.999999), Double.doubleToLongBits(1e-6)};
		for (int i = 0; i < 3; i++) { put(data, K + 8 * i, (int) (k[i] >>> 32)); put(data, K + 8 * i + 4, (int) k[i]); }
		ByteArrayOutputStream strings = new ByteArrayOutputStream();
		int libName = strings.size(); write(strings, "InterfaceLib\0");
		int[] names = new int[IMPORTS.length];
		for (int i = 0; i < IMPORTS.length; i++) { names[i] = strings.size(); write(strings, IMPORTS[i] + "\0"); }
		short[] relocs = {(short) (0x4000 | (3 << 9) | 0), (short) (0x4000 | (5 << 9) | (IMPORTS.length - 1))}; // RelocTVector8 x1, RelocImportRun xN
		int relocInstrOffset = 56 + 24 + 4 * IMPORTS.length + 12, stringsOffset = relocInstrOffset + relocs.length * 2, hashOffset = (stringsOffset + strings.size() + 3) & ~3;
		ByteArrayOutputStream loader = new ByteArrayOutputStream();
		byte[] lh = new byte[56]; put(lh, 0, 1); put(lh, 4, TV_MAIN); put(lh, 8, -1); put(lh, 16, -1);
		put(lh, 24, 1); put(lh, 28, IMPORTS.length); put(lh, 32, 1); put(lh, 36, relocInstrOffset); put(lh, 40, stringsOffset); put(lh, 44, hashOffset);
		loader.write(lh, 0, 56);
		byte[] lib = new byte[24]; put(lib, 0, libName); put(lib, 12, IMPORTS.length); put(lib, 16, 0); loader.write(lib, 0, 24);
		for (int n : names) { byte[] s = new byte[4]; put(s, 0, (Pef.CLASS_TVECTOR << 24) | n); loader.write(s, 0, 4); }
		byte[] rh = new byte[12]; rh[1] = 1; put(rh, 4, relocs.length); loader.write(rh, 0, 12);
		for (short r : relocs) { loader.write(r >>> 8); loader.write(r); }
		loader.write(strings.toByteArray(), 0, strings.size());
		while (loader.size() < hashOffset) loader.write(0);
		loader.write(new byte[4], 0, 4);
		byte[] loaderSection = loader.toByteArray();
		int headers = 40 + 3 * 28, codeOff = headers, dataOff = (codeOff + codeSection.length + 15) & ~15, loaderOff = (dataOff + data.length + 15) & ~15;
		byte[] f = new byte[loaderOff + loaderSection.length];
		put(f, 0, 0x4a6f7921); put(f, 4, 0x70656666); put(f, 8, 0x70777063); put(f, 12, 1); f[33] = 3; f[35] = 2;
		int h = 40; put(f, h, -1); put(f, h + 8, codeSection.length); put(f, h + 12, codeSection.length); put(f, h + 16, codeSection.length); put(f, h + 20, codeOff); f[h + 24] = Pef.KIND_CODE; f[h + 26] = 4;
		h += 28; put(f, h, -1); put(f, h + 8, data.length); put(f, h + 12, data.length); put(f, h + 16, data.length); put(f, h + 20, dataOff); f[h + 24] = Pef.KIND_UNPACKED_DATA; f[h + 26] = 4;
		h += 28; put(f, h, -1); put(f, h + 16, loaderSection.length); put(f, h + 20, loaderOff); f[h + 24] = Pef.KIND_LOADER;
		System.arraycopy(codeSection, 0, f, codeOff, codeSection.length); System.arraycopy(data, 0, f, dataOff, data.length); System.arraycopy(loaderSection, 0, f, loaderOff, loaderSection.length);
		return f;
	}
	static void write(ByteArrayOutputStream out, String s) { byte[] b = s.getBytes(StandardCharsets.ISO_8859_1); out.write(b, 0, b.length); }

	static byte[] cfrg() {
		String name = "HelloPPC"; int entrySize = (43 + name.length() + 3) & ~3;
		byte[] b = new byte[32 + entrySize]; put(b, 8, 1); b[31] = 1;
		int p = 32; put(b, p, 0x70777063); put(b, p + 8, 1); put(b, p + 12, 1); b[p + 22] = 1; b[p + 23] = 1;
		b[p + 40] = (byte) (entrySize >>> 8); b[p + 41] = (byte) entrySize; b[p + 42] = (byte) name.length();
		for (int i = 0; i < name.length(); i++) b[p + 43 + i] = (byte) name.charAt(i);
		return b;
	}

	/** The busy variant at file */
	static File buildBusy(File file) throws Exception { busy = true; try { return build(file); } finally { busy = false; } }

	/** The application at file (its data fork the PEF, its resource fork cfrg 0 and SIZE) */
	static File build(File file) throws Exception {
		java.nio.file.Files.write(file.toPath(), pef());
		ResourceFile68k rf = new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"), 0, null, 0, cfrg()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"), -1, null, 0, new byte[] {0x58, 0, 0, 0x40, 0, 0, 0, 0x40, 0, 0}));
		rf.write();
		FinderInfo68k.write(file, new byte[] {'A', 'P', 'P', 'L', 'H', 'P', 'P', 'C', 0, 0, 0, 0, 0, 0, 0, 0});
		return file;
	}
}
