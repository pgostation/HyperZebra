/**
 * 3Dfx Glide 2.x (PpcGlide, GlideRenderer): the pipeline's rules drawn in Java (texel formats, the W buffer's value, the
 * fog table, pixel coverage, the origin, texture memory), then the library called as a PowerPC program calls it: the
 * hardware it answers, a window opened, drawing through GrVertex arrays, a texture downloaded, the linear frame buffer
 * written and read, saved states, the frame shown on the main screen and the screen put back. Headless, -Dhz.gpu=off (the
 * card's drawing is WgpuGpu3dTest's, tests/Gpu3dScenes).
 */
public final class PpcGlideTest {
	static int checks;
	static void eq(String what, long want, long got) {
		checks++;
		if (want != got) throw new AssertionError(what + ": want " + want + " ($" + Long.toHexString(want) + ") got " + got + " ($" + Long.toHexString(got) + ")");
	}
	static void near(String what, double want, double got, double tolerance) {
		checks++;
		if (!(Math.abs(want - got) <= tolerance)) throw new AssertionError(what + ": want " + want + " got " + got);
	}

	public static void main(String[] args) throws Exception {
		formats();
		depthAndFog();
		coverage();
		textureMemory();
		System.out.println("glide pipeline: " + checks + " checks passed");
		library();
	}

	static void formats() {
		int[] pal = new int[256], ncc = new int[40];
		pal[7] = 0x123456;
		ncc[3] = 100; ncc[16 + 2 * 3] = 10; ncc[16 + 2 * 3 + 1] = -20; ncc[16 + 2 * 3 + 2] = 300; ncc[28 + 3] = 5; ncc[28 + 4] = 6; ncc[28 + 5] = -200;
		eq("RGB332", 0xffff0000L, GlideRenderer.texel(0, 0xe0, pal, ncc) & 0xffffffffL);
		eq("RGB332 blue", 0xff0000ffL, GlideRenderer.texel(0, 0x03, pal, ncc) & 0xffffffffL);
		eq("YIQ422 (Y 3, I 2, Q 1)", 0xff7356c8L, GlideRenderer.texel(1, 3 << 4 | 2 << 2 | 1, pal, ncc) & 0xffffffffL);
		eq("A8", 0x80808080L, GlideRenderer.texel(2, 0x80, pal, ncc) & 0xffffffffL);
		eq("I8", 0xff404040L, GlideRenderer.texel(3, 0x40, pal, ncc) & 0xffffffffL);
		eq("AI44", 0x88ffffffL, GlideRenderer.texel(4, 0x8f, pal, ncc) & 0xffffffffL);
		eq("P8", 0xff123456L, GlideRenderer.texel(5, 7, pal, ncc) & 0xffffffffL);
		eq("ARGB8332", 0x40ff0000L, GlideRenderer.texel(8, 0x40e0, pal, ncc) & 0xffffffffL);
		eq("RGB565", 0xffff0000L, GlideRenderer.texel(10, 0xf800, pal, ncc) & 0xffffffffL);
		eq("RGB565 green", 0xff00ff00L, GlideRenderer.texel(10, 0x07e0, pal, ncc) & 0xffffffffL);
		eq("ARGB1555", 0xff0000ffL, GlideRenderer.texel(11, 0x801f, pal, ncc) & 0xffffffffL);
		eq("ARGB1555 clear", 0x00ff0000L, GlideRenderer.texel(11, 0x7c00, pal, ncc) & 0xffffffffL);
		eq("ARGB4444", 0x8800ff00L, GlideRenderer.texel(12, 0x80f0, pal, ncc) & 0xffffffffL);
		eq("AI88", 0x20909090L, GlideRenderer.texel(13, 0x2090, pal, ncc) & 0xffffffffL);
		eq("AP88", 0x55123456L, GlideRenderer.texel(14, 0x5507, pal, ncc) & 0xffffffffL);
	}

	static void depthAndFog() {
		near("W of q 1", 0, GlideRenderer.wDepth(1), 0);
		near("W of q 1/2", 4096 / 65535.0, GlideRenderer.wDepth(0.5f), 1e-7);
		near("W of q 3/4", 2048 / 65535.0, GlideRenderer.wDepth(0.75f), 1e-7);
		near("W of q 1/4", 8192 / 65535.0, GlideRenderer.wDepth(0.25f), 1e-7);
		near("W of q 0 (farthest)", 1, GlideRenderer.wDepth(0), 0);
		checks++;
		if (!(GlideRenderer.wDepth(0.3f) > GlideRenderer.wDepth(0.31f))) throw new AssertionError("the W value grows with w");
		near("fog table w 0", 1, GlideRenderer.fogTableW(0), 0);
		near("fog table w 1", 8 / 7.0, GlideRenderer.fogTableW(1), 1e-6);
		near("fog table w 4", 2, GlideRenderer.fogTableW(4), 0);
		near("fog table w 63", 65536 * 4 / 5.0, GlideRenderer.fogTableW(63), 1e-2);
		GlideRenderer g = new GlideRenderer(8, 8, false, null);
		for (int i = 0; i < 64; i++) g.fogTable[i] = i * 4;
		for (int i : new int[] {0, 1, 5, 22, 40, 62}) near("fog at entry " + i, i * 4 / 255.0, g.fogTable(1 / GlideRenderer.fogTableW(i)), 1e-4);
		float w = (GlideRenderer.fogTableW(21) + GlideRenderer.fogTableW(22)) / 2;
		near("fog between entries 21 and 22", 21.5 * 4 / 255.0, g.fogTable(1 / w), 1e-3);
		near("fog past the table", 63 * 4 / 255.0, g.fogTable(1e-9f), 1e-6);
		// positions snapped by adding 3 * 2^18 (Tomb Raider II): the card keeps 12.4 fixed point
		near("snapped x", 100.5, GlideRenderer.snap(786432f + 100.5f), 0);
		near("snapped x left of the screen", -10, GlideRenderer.snap(786432f - 10f), 0);
		near("plain x kept", 333.3f, GlideRenderer.snap(333.3f), 0);
	}

	static float[] vertex(float[] v, int k, float x, float y, int argb) {
		int o = k * GlideRenderer.VERTEX;
		v[o] = x; v[o + 1] = y; v[o + GlideRenderer.V_OOW] = 1;
		v[o + GlideRenderer.V_A] = argb >>> 24; v[o + GlideRenderer.V_R] = argb >>> 16 & 255; v[o + GlideRenderer.V_G] = argb >>> 8 & 255; v[o + GlideRenderer.V_B] = argb & 255;
		return v;
	}
	static int count(int[] p, int argb) { int n = 0; for (int c : p) if (c == argb) n++; return n; }

	static void coverage() {
		GlideRenderer g = new GlideRenderer(32, 32, false, null);
		g.colorCombine = GlideRenderer.combineWord(GlideRenderer.FUNCTION_LOCAL, 0, GlideRenderer.LOCAL_ITERATED, 0, false);
		g.alphaMask = true;
		g.clear(0xff000000, 0);
		float[] v = new float[3 * GlideRenderer.VERTEX];
		int V = GlideRenderer.VERTEX;
		// a 10 x 10 square on pixel edges, and one on pixel centres: 100 pixels each, none twice
		for (float d : new float[] {0, 0.5f}) {
			int c = d == 0 ? 0xffff0000 : 0xff00ff00;
			vertex(v, 0, 2 + d, 2 + d, c); vertex(v, 1, 12 + d, 2 + d, c); vertex(v, 2, 12 + d, 12 + d, c);
			g.triangle(v, 0, V, 2 * V);
			vertex(v, 1, 2 + d, 12 + d, c);
			g.triangle(v, 0, 2 * V, V);
			if (d == 0) eq("square on pixel edges", 100, count(g.back, 0xffff0000));
		}
		eq("square on pixel centres", 100, count(g.back, 0xff00ff00));
		eq("its first pixel", 0xff00ff00L, g.back[3 * 32 + 3] & 0xffffffffL);
		// culling by the winding as given
		g.clear(0xff000000, 0);
		g.cullMode = GlideRenderer.CULL_POSITIVE;
		vertex(v, 0, 2, 2, -1); vertex(v, 1, 12, 2, -1); vertex(v, 2, 12, 12, -1);
		g.triangle(v, 0, V, 2 * V);
		eq("positive area culled", 0, count(g.back, -1));
		g.triangle(v, 0, 2 * V, V);
		checks++;
		if (count(g.back, -1) == 0) throw new AssertionError("negative area drawn with CULL_POSITIVE");
		// the lower-left origin: y 0 is the bottom row
		GlideRenderer up = new GlideRenderer(16, 16, true, null);
		up.colorCombine = g.colorCombine; up.alphaMask = true;
		vertex(v, 0, 0, 0, -1); vertex(v, 1, 16, 0, -1); vertex(v, 2, 0, 2, -1);
		up.triangle(v, 0, V, 2 * V);
		eq("lower left: bottom row drawn", -1, up.back[15 * 16]);
		eq("lower left: top row not", 0, up.back[0]);
		// the clip window (clears and drawing) and the masks
		g.cullMode = 0;
		g.clear(0xff000000, 0);
		g.clipWindow(4, 4, 8, 6);
		g.clear(0xff0000ff, 0);
		eq("cleared in the clip window", 8, count(g.back, 0xff0000ff));
		g.clipWindow(0, 0, 32, 32);
		g.rgbMask = false;
		g.clear(0x12345678, 0);
		eq("alpha alone cleared", 0x120000ffL, g.back[4 * 32 + 4] & 0xffffffffL);
		// combine: texture times iterated with a constant alpha; the saved state put back
		g.rgbMask = true;
		Object state = g.state();
		g.colorCombine = 0; g.constantColor = 1;
		g.state(state);
		eq("state put back", GlideRenderer.combineWord(GlideRenderer.FUNCTION_LOCAL, 0, GlideRenderer.LOCAL_ITERATED, 0, false), g.colorCombine);
		near("blend: f (other - local) + local", 0.25 + 0.5 * (0.75 - 0.25), GlideRenderer.combine(GlideRenderer.FUNCTION_BLEND, GlideRenderer.FACTOR_LOCAL_ALPHA, false, 0.25f, 0.75f, 0.5f, 0, 0, 0), 1e-6);
		near("one minus local alpha, inverted", 1 - 0.4 * 0.8, GlideRenderer.combine(GlideRenderer.FUNCTION_SCALE_OTHER, GlideRenderer.FACTOR_ONE_MINUS_LOCAL_ALPHA, true, 0, 0.8f, 0.6f, 0, 0, 0), 1e-6);
	}

	static void textureMemory() {
		// a 256 x 256 16-bit texture with all its levels; the odd levels alone
		int all = 0;
		for (int lod = 0; lod <= 8; lod++) all += 2 * GlideRenderer.levelWidth(lod, 3) * GlideRenderer.levelHeight(lod, 3);
		eq("256 x 256 all levels", (all + 7) & ~7, GlideRenderer.memRequired(8, 0, 3, 10, GlideRenderer.BOTH));
		eq("8 x 1 at 256: 256 x 32", 32, GlideRenderer.levelHeight(0, 0));
		eq("1 x 8 at 256: 32 x 256", 32, GlideRenderer.levelWidth(0, 6));
		// a 4 x 4 texture's rows downloaded in two parts, read back as the TMU's source
		GlideRenderer g = new GlideRenderer(8, 8, false, null);
		byte[] rows = new byte[4 * 4];
		for (int i = 0; i < 16; i++) rows[i] = (byte) (i * 16);
		g.download(0, 64, 6, 6, 3, GlideRenderer.TEXFMT_INTENSITY_8, GlideRenderer.BOTH, java.util.Arrays.copyOfRange(rows, 0, 8), 0, 0, 1);
		g.download(0, 64, 6, 6, 3, GlideRenderer.TEXFMT_INTENSITY_8, GlideRenderer.BOTH, java.util.Arrays.copyOfRange(rows, 8, 16), 0, 2, 3);
		g.source(0, 64, GlideRenderer.BOTH, 6, 6, 3, GlideRenderer.TEXFMT_INTENSITY_8);
		GlideRenderer.Texture x = g.current(0);
		eq("texel 0", 0xff000000L, x.levels[0][0] & 0xffffffffL);
		eq("texel 13 (row 3)", 0xffd0d0d0L, x.levels[0][13] & 0xffffffffL);
		// rewritten: read again
		g.download(0, 64, 6, 6, 3, GlideRenderer.TEXFMT_INTENSITY_8, GlideRenderer.BOTH, new byte[] {(byte) 0xff, 0, 0, 0}, 0, 3, 3);
		eq("texel 12 after a new row 3", 0xffffffffL, g.current(0).levels[0][12] & 0xffffffffL);
	}

	// ================================================================== through the library

	static PpcCarbonHarness h; static M68kMemory m;
	static int call(String name, int... a) throws Exception { return h.rt.cpu.call(h.rt.nativeSymbol(PpcGlide.LIBRARY, name, Pef.CLASS_TVECTOR, false), a, null); }
	/** A GrVertex (15 floats) */
	static int grVertex(float x, float y, int argb, float s, float t) throws Exception {
		float[] f = new float[15];
		f[0] = x; f[1] = y; f[3] = argb >>> 16 & 255; f[4] = argb >>> 8 & 255; f[5] = argb & 255; f[6] = 30000; f[7] = argb >>> 24; f[8] = 1;
		f[9] = s; f[10] = t; f[11] = 1;
		int p = h.alloc(60);
		for (int i = 0; i < 15; i++) m.writeLong(p + 4 * i, Float.floatToIntBits(f[i]));
		return p;
	}
	static void quad(float x0, float y0, float x1, float y1, int argb) throws Exception {
		int a = grVertex(x0, y0, argb, 0, 0), b = grVertex(x1, y0, argb, 256, 0), c = grVertex(x1, y1, argb, 256, 256), d = grVertex(x0, y1, argb, 0, 256);
		call("grDrawTriangle", a, b, c);
		call("grDrawTriangle", a, c, d);
	}
	/** A pixel of a buffer through grLfbReadRegion (RGB 565) */
	static int read565(int buffer, int x, int y) throws Exception {
		int p = h.alloc(4);
		eq("grLfbReadRegion", 1, call("grLfbReadRegion", buffer, x, y, 1, 1, 2, p));
		return m.readWord(p);
	}

	static void library() throws Exception {
		PpcCarbonHarness.run("glide", hh -> {
			h = hh; m = hh.memory;
			call("grGlideInit");
			int hw = h.alloc(148);
			eq("grSstQueryHardware", 1, call("grSstQueryHardware", hw));
			eq("boards", 1, m.readLong(hw));
			eq("a Voodoo2", 3, m.readLong(hw + 4));
			eq("TMUs", 2, m.readLong(hw + 16));
			eq("TMU 1 memory", 4, m.readLong(hw + 36));
			call("grSstSelect", 0);
			eq("grSstWinOpen 640 x 480", 1, call("grSstWinOpen", 0, 7, 0, 0, 0, 2, 1));
			eq("grSstScreenWidth", 640, call("grSstScreenWidth"));
			eq("grSstScreenHeight", 480, call("grSstScreenHeight"));
			// a clear, then a constant-colour quad
			call("grBufferClear", 0x00ff0000, 0, 0);
			call("grColorCombine", GlideRenderer.FUNCTION_LOCAL, GlideRenderer.FACTOR_ZERO, GlideRenderer.LOCAL_CONSTANT, GlideRenderer.OTHER_CONSTANT, 0);
			call("grConstantColorValue", 0xff00ff00);
			quad(100, 100, 200, 200, 0);
			eq("cleared red", 0xf800, read565(1, 10, 10));
			eq("the quad green", 0x07e0, read565(1, 150, 150));
			// a 4 x 4 RGB565 texture (red, green / blue, white quadrants), decal, point sampled
			int tex = h.alloc(32);
			for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) m.writeWord(tex + 2 * (y * 4 + x), y < 2 ? (x < 2 ? 0xf800 : 0x07e0) : (x < 2 ? 0x001f : 0xffff));
			int info = h.alloc(20);
			m.writeLong(info, 6); m.writeLong(info + 4, 6); m.writeLong(info + 8, 3); m.writeLong(info + 12, GlideRenderer.TEXFMT_RGB_565); m.writeLong(info + 16, tex);
			int start = call("grTexMinAddress", 0);
			eq("grTexTextureMemRequired", 32, call("grTexTextureMemRequired", 3, info));
			call("grTexDownloadMipMap", 0, start, 3, info);
			call("grTexSource", 0, start, 3, info);
			call("grTexFilterMode", 0, 0, 0);
			call("grTexClampMode", 0, 1, 1);
			call("grTexCombineFunction", 0, 1); // DECAL
			call("guColorCombineFunction", 4); // DECAL_TEXTURE
			quad(300, 100, 364, 164, -1);
			eq("texel top left", 0xf800, read565(1, 310, 110));
			eq("texel top right", 0x07e0, read565(1, 350, 110));
			eq("texel bottom left", 0x001f, read565(1, 310, 150));
			eq("texel bottom right", 0xffff, read565(1, 350, 150));
			// the linear frame buffer: a pixel written, read back
			int lfb = h.alloc(20);
			m.writeLong(lfb, 20);
			eq("grLfbLock", 1, call("grLfbLock", 1, 1, 0, 0, 0, lfb));
			int ptr = m.readLong(lfb + 4), stride = m.readLong(lfb + 8);
			eq("stride", 2048, stride);
			m.writeWord(ptr + 7 * stride + 2 * 5, 0x001f);
			eq("grLfbUnlock", 1, call("grLfbUnlock", 1, 1));
			eq("the written pixel", 0x001f, read565(1, 5, 7));
			eq("its neighbour kept", 0xf800, read565(1, 6, 7));
			eq("grLfbLock to read", 1, call("grLfbLock", 0, 1, 0xff, 0, 0, lfb));
			eq("read: the quad", 0x07e0, m.readWord(m.readLong(lfb + 4) + 150 * m.readLong(lfb + 8) + 2 * 150));
			call("grLfbUnlock", 0, 1);
			// a saved state put back
			int state = h.alloc(312);
			call("grColorCombine", GlideRenderer.FUNCTION_LOCAL, 0, GlideRenderer.LOCAL_CONSTANT, 0, 0);
			call("grConstantColorValue", 0xff0000ff);
			call("grGlideGetState", state);
			call("grConstantColorValue", 0xffffffff);
			call("grGlideSetState", state);
			quad(400, 300, 420, 320, 0);
			eq("the saved constant colour", 0x001f, read565(1, 410, 310));
			// shown: the back buffer becomes the front one
			call("grBufferSwap", 1);
			eq("front after the swap", 0x001f, read565(0, 410, 310));
			// fog helpers
			h.rt.cpu.call(h.rt.nativeSymbol(PpcGlide.LIBRARY, "guFogTableIndexToW", Pef.CLASS_TVECTOR, false), new int[] {4}, null);
			near("guFogTableIndexToW 4", 2, h.lastDouble(), 1e-6);
			int fog = h.alloc(64);
			h.rt.cpu.call(h.rt.nativeSymbol(PpcGlide.LIBRARY, "guFogGenerateLinear", Pef.CLASS_TVECTOR, false), new int[] {fog}, new double[] {1, 2049});
			eq("linear fog at w 1", 0, m.readByte(fog) & 255);
			eq("linear fog past far", 255, m.readByte(fog + 63) & 255);
			call("grSstWinClose");
			call("grGlideShutdown");
		});
	}
}
