/**
 * The 3D renderers on a graphics card (Gpu3d) against themselves in Java: PpcOpenGLTest's pipeline checks (exact pixels) run
 * with the card, then scenes of random primitives drawn both ways - OpenGL (GlRenderer: depth, culling, lighting, textures in
 * every environment and format, fog, alpha test, blending, stencil, lines, points, glDrawPixels, glBitmap) and RAVE
 * (RaveRenderer: Gouraud and perspective textures, every texture operation, Z functions with Z and 1/w, fog modes, both
 * blends, alpha test, channel masks, bitmaps) and Glide (GlideRenderer: both TMUs in every texture format, the combine
 * units, fog with the table, Z and W buffers, chroma key, alpha test, blending, clip windows) - and compared pixel by pixel: the share of pixels that differ by more than a
 * few levels (the edges of primitives may: the card's coverage rule is its own) and the largest difference inside. The
 * browser's card (WebGL 2: tools/wasm-core/Gpu3dCheck) and the desktop's (Metal or Vulkan through wgpu: WgpuGpu3dTest).
 */
public final class Gpu3dScenes {
	static final int W = 64, H = 64;
	static int failures;

	/**
	 * Everything below on {@code gpu} (and the same in Java: {@link Gpu3d#current} null): the pipeline's exact checks, the
	 * random scenes, then {@link #extras}. Prints a line a check; the number that failed.
	 */
	static int check(Gpu3d gpu) {
		failures = 0;
		Gpu3d.current = gpu;
		try { PpcOpenGLTest.pipeline(); System.out.println("pipeline on the card: passed"); }
		catch (Throwable t) { failures++; System.out.println("pipeline on the card FAILED: " + t.getMessage()); }
		java.util.Random rnd = new java.util.Random(1);
		for (int scene = 0; scene < 24; scene++) {
			long seed = rnd.nextLong();
			Gpu3d.current = null; GlRenderer sw = new GlRenderer();
			Gpu3d.current = gpu; GlRenderer hw = new GlRenderer();
			glScene(sw, new java.util.Random(seed), scene); glScene(hw, new java.util.Random(seed), scene);
			compare("gl " + scene, sw.colorBuffer(), hw.colorBuffer(), W, H);
			if (scene == 0) bytes("gl frame as GWorld bytes", hw.gpuFrameBytes(W * 4 + 16), hw.colorBuffer(), true);
		}
		for (int scene = 0; scene < 24; scene++) {
			long seed = rnd.nextLong();
			Gpu3d.current = null; RaveRenderer sw = new RaveRenderer(W, H, true);
			Gpu3d.current = gpu; RaveRenderer hw = new RaveRenderer(W, H, true);
			raveScene(sw, new java.util.Random(seed), scene); raveScene(hw, new java.util.Random(seed), scene);
			compare("rave " + scene, sw.pixels(), hw.pixels(), W, H);
			if (scene == 6) bytes("rave frame as GWorld bytes", hw.gpuFrameBytes(W * 4 + 16), hw.pixels(), false);
		}
		for (int scene = 0; scene < 24; scene++) {
			long seed = rnd.nextLong();
			boolean lowerLeft = scene % 7 == 6;
			GlideRenderer sw = new GlideRenderer(W, H, lowerLeft, null), hw = new GlideRenderer(W, H, lowerLeft, gpu);
			glideScene(sw, new java.util.Random(seed), scene); glideScene(hw, new java.util.Random(seed), scene);
			compare("glide " + scene + (hw.gpu == null ? " (in Java)" : ""), sw.color(GlideRenderer.BUFFER_BACK), hw.color(GlideRenderer.BUFFER_BACK), W, H);
			if (sw.depthMode != GlideRenderer.DEPTH_DISABLE && scene % 4 == 1) compareDepth("glide depth " + scene, sw.depthBuffer(), hw.depthBuffer());
			hw.dispose();
		}
		extras(gpu);
		glideExtras(gpu);
		Gpu3d.current = null;
		return failures;
	}

	// ---- Glide (GlideRenderer): GrVertex arrays, both TMUs in every texture format, the combine units, fog, depth, blending

	static final int[] GLIDE_FORMATS = {0, 1, 2, 3, 4, 5, 8, 9, 10, 11, 12, 13, 14};
	/** A texture of random texels (levels large..small) into a TMU's memory at 0, with random palette and NCC tables, as its source */
	static void glideTexture(GlideRenderer g, java.util.Random r, int tmu, int format, boolean mip) {
		int aspect = r.nextInt(7), large = 3 + r.nextInt(3), small = mip ? Math.min(8, large + 1 + r.nextInt(4)) : large;
		int[] palette = new int[256];
		for (int i = 0; i < 256; i++) palette[i] = r.nextInt(1 << 24);
		g.palette(tmu, palette, 0, 255);
		int[] ncc = new int[40];
		for (int i = 0; i < 16; i++) ncc[i] = r.nextInt(256);
		for (int i = 16; i < 40; i++) ncc[i] = r.nextInt(512) - 256;
		g.nccTable(tmu, 0, ncc);
		g.tmus[tmu].nccTable = 0;
		int bpp = GlideRenderer.texelBytes(format);
		for (int lod = large; lod <= small; lod++) {
			int w = GlideRenderer.levelWidth(lod, aspect), h = GlideRenderer.levelHeight(lod, aspect);
			byte[] b = new byte[w * h * bpp];
			r.nextBytes(b);
			if (format == 11) for (int i = 0; i < b.length; i += 2) b[i] |= (byte) (r.nextInt(4) == 0 ? 0 : 0x80); // (ARGB1555: mostly opaque)
			g.download(tmu, 0, lod, large, aspect, format, GlideRenderer.BOTH, b, 0, 0, h - 1);
		}
		g.source(tmu, 0, GlideRenderer.BOTH, small, large, aspect, format);
	}
	static final int[][] GLIDE_BLENDS = {{4, 0}, {1, 5}, {4, 4}, {2, 0}, {1, 4}, {6, 1}, {0, 3}};

	static void glideScene(GlideRenderer g, java.util.Random r, int scene) {
		int dm = scene % 3 == 0 ? GlideRenderer.DEPTH_DISABLE : scene % 3 == 1 ? GlideRenderer.DEPTH_ZBUFFER : GlideRenderer.DEPTH_WBUFFER;
		g.depthMode = dm;
		g.depthFunction = dm == GlideRenderer.DEPTH_ZBUFFER ? GlideRenderer.CMP_GREATER : GlideRenderer.CMP_LESS;
		g.depthMask = true; g.alphaMask = scene % 2 == 0;
		if (scene % 5 == 4) g.clipWindow(6, 9, 57, 50);
		g.clear(0xff000000 | r.nextInt(1 << 24), dm == GlideRenderer.DEPTH_ZBUFFER ? 0 : 0xffff);
		boolean mip = scene % 2 == 1;
		glideTexture(g, r, 0, GLIDE_FORMATS[scene % GLIDE_FORMATS.length], mip);
		glideTexture(g, r, 1, GLIDE_FORMATS[(scene * 5 + 3) % GLIDE_FORMATS.length], mip);
		for (int t = 0; t < 2; t++) {
			GlideRenderer.Tmu u = g.tmus[t];
			u.minLinear = r.nextBoolean(); u.magLinear = r.nextBoolean(); u.clampS = r.nextInt(3) == 0; u.clampT = r.nextInt(3) == 0;
			u.mipmapMode = mip ? GlideRenderer.MIPMAP_NEAREST : GlideRenderer.MIPMAP_DISABLE;
			u.lodBias = mip ? r.nextInt(3) - 1 : 0;
		}
		g.fogTable[0] = 0;
		for (int i = 1; i < 64; i++) g.fogTable[i] = Math.min(255, g.fogTable[i - 1] + r.nextInt(9));
		int stride = GlideRenderer.VERTEX;
		float[] v = new float[3 * stride];
		for (int k = 0; k < 8; k++) {
			// the colour and alpha combine units: a common setting or a random one
			if (r.nextInt(3) == 0) {
				g.colorCombine = GlideRenderer.combineWord(GlideRenderer.FUNCTION_SCALE_OTHER, GlideRenderer.FACTOR_LOCAL, GlideRenderer.LOCAL_ITERATED, GlideRenderer.OTHER_TEXTURE, false);
				g.alphaCombine = GlideRenderer.combineWord(GlideRenderer.FUNCTION_SCALE_OTHER, GlideRenderer.FACTOR_LOCAL, GlideRenderer.LOCAL_ITERATED, GlideRenderer.OTHER_TEXTURE, false);
			} else {
				int[] fns = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 16};
				g.colorCombine = GlideRenderer.combineWord(fns[r.nextInt(fns.length)], r.nextInt(6) | (r.nextBoolean() ? 8 : 0), r.nextInt(2), r.nextInt(3), r.nextInt(6) == 0);
				g.alphaCombine = GlideRenderer.combineWord(fns[r.nextInt(fns.length)], r.nextInt(5) | (r.nextBoolean() ? 8 : 0), r.nextInt(3), r.nextInt(3), r.nextInt(6) == 0);
			}
			int[] tfns = {1, 1, 3, 4, 6, 7, 2};
			g.tmus[0].combine = GlideRenderer.texCombineWord(tfns[r.nextInt(tfns.length)], r.nextInt(4) | (r.nextBoolean() ? 8 : 0), tfns[r.nextInt(tfns.length)], r.nextInt(4) | (r.nextBoolean() ? 8 : 0), r.nextInt(8) == 0, r.nextInt(8) == 0);
			g.tmus[1].combine = GlideRenderer.texCombineWord(1, 0, 1, 0, r.nextInt(8) == 0, false);
			g.constantColor = r.nextInt();
			int[] blend = GLIDE_BLENDS[r.nextInt(GLIDE_BLENDS.length)];
			g.rgbSrc = blend[0]; g.rgbDst = blend[1]; g.alphaSrc = r.nextBoolean() ? 4 : blend[0]; g.alphaDst = r.nextBoolean() ? 0 : blend[1];
			g.alphaFunction = r.nextInt(3) == 0 ? 1 + r.nextInt(6) : GlideRenderer.CMP_ALWAYS;
			g.alphaReference = r.nextInt(256);
			g.fogMode = r.nextInt(3) == 0 ? 0 : (1 + r.nextInt(3)) | (r.nextInt(5) == 0 ? GlideRenderer.FOG_MULT2 : r.nextInt(5) == 0 ? GlideRenderer.FOG_ADD2 : 0);
			g.fogColor = r.nextInt(1 << 24);
			g.cullMode = r.nextInt(4) == 0 ? 1 + r.nextInt(2) : 0;
			g.stwHints = r.nextBoolean() ? GlideRenderer.STW_ST_DIFF_TMU1 | GlideRenderer.STW_W_DIFF_TMU1 : 0;
			g.depthBias = r.nextInt(4) == 0 ? r.nextInt(200) - 100 : 0;
			// chroma key: TMU0's colour of its first texel, which the nearest sampling of a decal hits
			g.chromakey = r.nextInt(6) == 0;
			if (g.chromakey) {
				int[] l = g.current(0).levels[0];
				g.chromaKey = l[r.nextInt(l.length)] & 0xffffff;
			}
			float span = mip ? 1024 : 300;
			for (int p = 0; p < 3; p++) {
				int o = p * stride;
				float q = 1 / f(r, 1, 8);
				v[o] = f(r, -8, W + 8); v[o + 1] = f(r, -8, H + 8); v[o + 2] = 0;
				v[o + GlideRenderer.V_R] = f(r, 0, 255); v[o + GlideRenderer.V_G] = f(r, 0, 255); v[o + GlideRenderer.V_B] = f(r, 0, 255); v[o + GlideRenderer.V_A] = f(r, 0, 255);
				v[o + GlideRenderer.V_OOZ] = f(r, 0, 65535); v[o + GlideRenderer.V_OOW] = q;
				v[o + GlideRenderer.V_SOW0] = f(r, -span / 4, span) * q; v[o + GlideRenderer.V_TOW0] = f(r, -span / 4, span) * q;
				float q1 = 1 / f(r, 1, 8);
				v[o + GlideRenderer.V_OOW0] = q;
				v[o + GlideRenderer.V_SOW1] = f(r, -span / 4, span) * q1; v[o + GlideRenderer.V_TOW1] = f(r, -span / 4, span) * q1; v[o + GlideRenderer.V_OOW1] = q1;
			}
			g.triangle(v, 0, stride, 2 * stride);
			if (k == 3) g.line(v, 0, stride);
			if (k == 5) g.point(v, 2 * stride);
		}
	}

	/** Glide on the card beyond the scenes: drawing into the front buffer after a swap; a cleared clip window; saved states */
	static void glideExtras(Gpu3d gpu) {
		for (int k = 0; k < 2; k++) {
			GlideRenderer sw = new GlideRenderer(W, H, false, null), hw = new GlideRenderer(W, H, false, gpu);
			for (GlideRenderer g : new GlideRenderer[] {sw, hw}) {
				java.util.Random r = new java.util.Random(800 + k);
				glideScene(g, r, 2 + k);
				g.swap();
				g.renderBuffer(GlideRenderer.BUFFER_FRONT);
				g.depthMode = GlideRenderer.DEPTH_DISABLE;
				g.clipWindow(10, 12, 40, 30);
				g.clear(0xff336699, 0);
				g.clipWindow(0, 0, W, H);
				Object state = g.state();
				g.colorCombine = GlideRenderer.combineWord(0, 0, 0, 0, true); // white
				g.state(state);
				float[] v = new float[3 * GlideRenderer.VERTEX];
				for (int p = 0; p < 3; p++) {
					int o = p * GlideRenderer.VERTEX;
					v[o] = f(r, 0, W); v[o + 1] = f(r, 0, H); v[o + GlideRenderer.V_OOW] = 1;
					v[o + GlideRenderer.V_R] = 255; v[o + GlideRenderer.V_G] = 80 * p; v[o + GlideRenderer.V_B] = 40; v[o + GlideRenderer.V_A] = 255;
				}
				g.colorCombine = GlideRenderer.combineWord(GlideRenderer.FUNCTION_LOCAL, 0, GlideRenderer.LOCAL_ITERATED, 0, false);
				g.rgbSrc = 4; g.rgbDst = 0; g.alphaFunction = GlideRenderer.CMP_ALWAYS; g.chromakey = false; g.fogMode = 0;
				g.triangle(v, 0, GlideRenderer.VERTEX, 2 * GlideRenderer.VERTEX);
				g.renderBuffer(GlideRenderer.BUFFER_BACK);
			}
			compare("glide front buffer " + k, sw.color(GlideRenderer.BUFFER_FRONT), hw.color(GlideRenderer.BUFFER_FRONT), W, H);
			hw.dispose();
		}
	}

	/**
	 * What the scenes do not reach: OpenGL's depth and a rectangle partly outside the window read back (glReadPixels); RAVE's
	 * copy from another context (colour and Z, QARenderStart's cache), the program's own pixels given back to the card, and
	 * contexts without Z.
	 */
	static void extras(Gpu3d gpu) {
		for (int k = 0; k < 3; k++) {
			Gpu3d.current = null; GlRenderer sw = new GlRenderer();
			Gpu3d.current = gpu; GlRenderer hw = new GlRenderer();
			int scene = 1 + 8 * k; // (lit, depth tested)
			glScene(sw, new java.util.Random(100 + k), scene); glScene(hw, new java.util.Random(100 + k), scene);
			compareDepth("gl depth " + k, sw.readDepth(0, 0, W, H), hw.readDepth(0, 0, W, H));
			compare("gl part read back " + k, sw.readColor(-5, H - 12, 20, 20), hw.readColor(-5, H - 12, 20, 20), 20, 20);
		}
		for (int k = 0; k < 3; k++) {
			Gpu3d.current = null; RaveRenderer swFrom = new RaveRenderer(W, H, true), sw = new RaveRenderer(W, H, true);
			Gpu3d.current = gpu; RaveRenderer hwFrom = new RaveRenderer(W, H, true), hw = new RaveRenderer(W, H, true);
			int from = new int[] {1, 2, 6}[k], to = new int[] {4, 6, 0}[k];
			raveScene(swFrom, new java.util.Random(200 + k), from); raveScene(hwFrom, new java.util.Random(200 + k), from);
			raveScene(sw, new java.util.Random(300 + k), to); raveScene(hw, new java.util.Random(300 + k), to);
			sw.copyFrom(swFrom, 8, 10, 50, 40, true, k != 1); hw.copyFrom(hwFrom, 8, 10, 50, 40, true, k != 1);
			raveMore(sw, new java.util.Random(400 + k)); raveMore(hw, new java.util.Random(400 + k));
			compare("rave copy " + k, sw.pixels(), hw.pixels(), W, H);
		}
		{
			Gpu3d.current = null; RaveRenderer sw = new RaveRenderer(W, H, true);
			Gpu3d.current = gpu; RaveRenderer hw = new RaveRenderer(W, H, true);
			raveScene(sw, new java.util.Random(500), 4); raveScene(hw, new java.util.Random(500), 4);
			int[] a = sw.pixels(), b = hw.pixels();
			for (int y = 20; y < 31; y++) for (int x = 5; x < 60; x++) a[y * W + x] = b[y * W + x] = 0xff000000 | (x * 4) << 16 | (y * 8) << 8 | 0x40;
			sw.pixelsChanged(); hw.pixelsChanged();
			raveMore(sw, new java.util.Random(501)); raveMore(hw, new java.util.Random(501));
			compare("rave pixels given back", sw.pixels(), hw.pixels(), W, H);
		}
		for (int k = 0; k < 3; k++) {
			int scene = new int[] {1, 4, 6}[k];
			Gpu3d.current = null; RaveRenderer sw = new RaveRenderer(W, H, false);
			Gpu3d.current = gpu; RaveRenderer hw = new RaveRenderer(W, H, false);
			raveScene(sw, new java.util.Random(600 + k), scene); raveScene(hw, new java.util.Random(600 + k), scene);
			compare("rave without Z " + k, sw.pixels(), hw.pixels(), W, H);
		}
	}
	/** A few more Gouraud triangles in the renderer's present state */
	static void raveMore(RaveRenderer r, java.util.Random rnd) {
		int stride = RaveRenderer.GOURAUD;
		for (int i = 0; i < 4; i++) {
			float[] v = new float[3 * stride];
			for (int k = 0; k < 3; k++) {
				int o = k * stride;
				v[o] = f(rnd, -8, W + 8); v[o + 1] = f(rnd, -8, H + 8); v[o + 2] = f(rnd, 0, 1); v[o + 3] = 1 / f(rnd, 1, 12);
				v[o + 4] = f(rnd, 0, 1); v[o + 5] = f(rnd, 0, 1); v[o + 6] = f(rnd, 0, 1); v[o + 7] = 1;
			}
			r.triGouraud(v, 0, stride, 2 * stride);
		}
	}
	/** Depths that differ by more than 1/1000 (the edges of primitives may) */
	static void compareDepth(String what, float[] a, float[] b) {
		int diff = 0;
		float max = 0;
		for (int i = 0; i < a.length; i++) {
			float d = Math.abs(a[i] - b[i]);
			if (d > 1e-3f) diff++;
			max = Math.max(max, d);
		}
		double share = 100.0 * diff / Math.max(1, a.length);
		boolean bad = share > 1.5 || a.length != b.length;
		if (bad) failures++;
		System.out.println(what + ": " + (bad ? "FAILED " : "ok ") + diff + " depths differ (" + Math.round(share * 10) / 10.0 + "%), largest " + max);
	}


	/** The card's GWorld bytes (rowBytes W*4+16, top row first) against the read-back ARGB pixels converted here */
	static void bytes(String what, byte[] b, int[] argb, boolean opaque) {
		int rb = W * 4 + 16, bad = 0;
		for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
			int v = argb[y * W + x], o = y * rb + x * 4;
			if ((b[o] & 255) != (opaque ? 255 : v >>> 24) || (b[o + 1] & 255) != (v >>> 16 & 255) || (b[o + 2] & 255) != (v >>> 8 & 255) || (b[o + 3] & 255) != (v & 255)) bad++;
		}
		for (int y = 0; y < H; y++) for (int k = W * 4; k < rb; k++) if (b[y * rb + k] != 0) bad++;
		if (bad > 0) failures++;
		System.out.println(what + ": " + (bad == 0 ? "ok" : "FAILED " + bad + " bytes differ"));
	}
	/** Differing pixels (any channel off by more than 3; colour only, alpha too when both have it) */
	static void compare(String what, int[] a, int[] b, int w, int h) {
		int diff = 0, max = 0, alphaDiff = 0;
		StringBuilder map = new StringBuilder();
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int p = a[y * w + x], q = b[y * w + x], d = 0;
				for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs(((p >>> s) & 255) - ((q >>> s) & 255)));
				if (Math.abs((p >>> 24) - (q >>> 24)) > 3) alphaDiff++;
				if (d > 3) diff++;
				max = Math.max(max, d);
				if (y % 2 == 0 && x % 2 == 0) map.append(d > 3 ? '#' : d > 0 ? '.' : ' ');
			}
			if (y % 2 == 0) map.append('\n');
		}
		double share = 100.0 * diff / (w * h);
		boolean bad = share > 1.5;
		if (bad) failures++;
		System.out.println(what + ": " + (bad ? "FAILED " : "ok ") + diff + " pixels differ (" + Math.round(share * 10) / 10.0 + "%), largest " + max + ", alpha " + alphaDiff);
		if (bad) System.out.print(map);
	}

	static float f(java.util.Random r, float lo, float hi) { return lo + r.nextFloat() * (hi - lo); }
	static int[] texture(java.util.Random r, int w, int h, boolean alpha) {
		int[] t = new int[w * h];
		for (int i = 0; i < t.length; i++) t[i] = (alpha ? r.nextInt(256) << 24 : 0xff000000) | r.nextInt(1 << 24);
		return t;
	}

	static void glScene(GlRenderer g, java.util.Random r, int scene) {
		g.resize(W, H); g.initialViewport(W, H);
		g.s.clearColor = new float[] {0.1f, 0.2f, 0.3f, 1}; g.clear(GlRenderer.COLOR_BUFFER_BIT | GlRenderer.DEPTH_BUFFER_BIT | GlRenderer.STENCIL_BUFFER_BIT);
		g.matrixMode(GlRenderer.PROJECTION); g.loadIdentity(); g.frustum(-1, 1, -1, 1, 1, 20);
		g.matrixMode(GlRenderer.MODELVIEW); g.loadIdentity();
		int kind = scene % 8;
		g.setCapability(GlRenderer.CAP_DEPTH_TEST, true);
		if (kind == 1) { // lighting
			g.setCapability(GlRenderer.CAP_LIGHTING, true); g.setCapability(GlRenderer.CAP_LIGHT0, true);
			g.light(GlRenderer.CAP_LIGHT0, GlRenderer.POSITION, new float[] {0.3f, 0.5f, 1, 0});
			g.material(GlRenderer.FRONT_AND_BACK, GlRenderer.DIFFUSE, new float[] {0.8f, 0.6f, 0.3f, 1});
			g.material(GlRenderer.FRONT_AND_BACK, GlRenderer.SPECULAR, new float[] {1, 1, 1, 1});
			g.material(GlRenderer.FRONT_AND_BACK, GlRenderer.SHININESS, new float[] {20});
		}
		if (kind == 2 || kind == 3) { // textures: environments and formats, nearest / linear / mipmapped
			int[] names = g.genTextures(1); g.bindTexture(0xDE1, names[0]);
			int[] envs = {GlRenderer.MODULATE, GlRenderer.REPLACE, GlRenderer.DECAL, GlRenderer.BLEND_ENV, GlRenderer.ADD};
			int[] formats = {GlRenderer.F_RGBA, GlRenderer.F_RGB, GlRenderer.F_LUMINANCE, GlRenderer.F_ALPHA, GlRenderer.F_LUMINANCE_ALPHA, GlRenderer.F_INTENSITY};
			g.texEnv(0x2200, new float[] {envs[r.nextInt(envs.length)]});
			g.texEnv(0x2201, new float[] {0.2f, 0.9f, 0.4f, 0.6f});
			int filter = kind == 2 ? GlRenderer.NEAREST : GlRenderer.LINEAR;
			g.texParameter(0x2801, new float[] {r.nextBoolean() ? filter : GlRenderer.NEAREST_MIPMAP_NEAREST}); g.texParameter(0x2800, new float[] {filter});
			g.texParameter(0x2802, new float[] {r.nextBoolean() ? GlRenderer.REPEAT : GlRenderer.CLAMP}); g.texParameter(0x2803, new float[] {GlRenderer.REPEAT});
			g.texImage(0, formats[r.nextInt(formats.length)], 8, 8, texture(r, 8, 8, true));
			g.boundTexture().buildMipmaps();
			g.setCapability(GlRenderer.CAP_TEXTURE_2D, true);
		}
		if (kind == 4) { // fog and alpha test
			g.setCapability(GlRenderer.CAP_FOG, true); g.fog(0xB65, new float[] {r.nextBoolean() ? GlRenderer.LINEAR : GlRenderer.EXP});
			g.fog(0xB62, new float[] {0.15f}); g.fog(0xB63, new float[] {2}); g.fog(0xB64, new float[] {15}); g.fog(0xB66, new float[] {0.7f, 0.7f, 0.9f, 1});
			g.setCapability(GlRenderer.CAP_ALPHA_TEST, true); g.s.alphaFunc = GlRenderer.GREATER; g.s.alphaRef = 0.3f;
		}
		if (kind == 5) { // blending
			g.setCapability(GlRenderer.CAP_BLEND, true);
			int[][] modes = {{GlRenderer.SRC_ALPHA, GlRenderer.ONE_MINUS_SRC_ALPHA}, {GlRenderer.ONE, GlRenderer.ONE}, {GlRenderer.DST_COLOR, GlRenderer.ZERO}, {GlRenderer.ONE_MINUS_DST_COLOR, GlRenderer.SRC_COLOR}};
			int[] m = modes[r.nextInt(modes.length)]; g.s.blendSrc = m[0]; g.s.blendDst = m[1];
			g.s.depthMask = r.nextBoolean();
		}
		if (kind == 6) { // stencil: the first half marks, the rest draws where marked; colour mask
			g.setCapability(GlRenderer.CAP_STENCIL_TEST, true); g.s.stencilFunc = GlRenderer.ALWAYS; g.s.stencilRef = 1; g.s.stencilZPass = GlRenderer.REPLACE;
			g.s.colorMask = new boolean[] {true, false, true, true};
		}
		int n = 6 + r.nextInt(6);
		for (int i = 0; i < n; i++) {
			if (kind == 6 && i == n / 2) { g.s.stencilFunc = GlRenderer.EQUAL; g.s.stencilZPass = GlRenderer.KEEP; g.s.colorMask = new boolean[] {true, true, true, true}; }
			int prim = kind == 7 ? (r.nextBoolean() ? GlRenderer.LINES : GlRenderer.POINTS) : r.nextInt(3) == 0 ? GlRenderer.QUADS : GlRenderer.TRIANGLES;
			if (kind == 7) { g.s.lineWidth = 1 + r.nextInt(3); g.s.pointSize = 1 + r.nextInt(4); }
			g.begin(prim);
			int count = prim == GlRenderer.QUADS ? 4 : prim == GlRenderer.TRIANGLES ? 3 : prim == GlRenderer.LINES ? 2 : 1;
			float cz = f(r, -12, -2);
			for (int k = 0; k < count; k++) {
				g.color(f(r, 0, 1), f(r, 0, 1), f(r, 0, 1), f(r, 0.2f, 1));
				g.normal(f(r, -0.5f, 0.5f), f(r, -0.5f, 0.5f), 1);
				g.texCoord(0, f(r, -0.5f, 1.5f), f(r, -0.5f, 1.5f), 0, 1);
				g.vertex(f(r, -6, 6), f(r, -6, 6), cz + f(r, -3, 3), 1);
			}
			g.end();
		}
		if (kind == 0) { // glDrawPixels and glBitmap at a raster position
			g.matrixMode(GlRenderer.PROJECTION); g.loadIdentity(); g.ortho(0, W, 0, H, -1, 1); g.matrixMode(GlRenderer.MODELVIEW); g.loadIdentity();
			g.setCapability(GlRenderer.CAP_DEPTH_TEST, false);
			g.rasterPos(10, 12, 0, 1); g.drawPixels(9, 7, texture(r, 9, 7, false));
			g.color(1, 1, 0, 1); g.rasterPos(30, 40, 0, 1);
			byte[] bits = new byte[2 * 10]; r.nextBytes(bits);
			g.bitmap(12, 10, 0, 0, 13, 0, bits, 2); g.bitmap(12, 10, 0, 0, 13, 0, bits, 2);
		}
	}

	static void raveScene(RaveRenderer r, java.util.Random rnd, int scene) {
		int kind = scene % 8;
		r.bgR = 0.2f; r.bgG = 0.3f; r.bgB = 0.4f; r.bgA = 1;
		r.perspectiveZ = kind == 3 || kind == 5;
		r.zFunction = new int[] {RaveRenderer.Z_LT, RaveRenderer.Z_LE, RaveRenderer.Z_GT, RaveRenderer.Z_LT}[rnd.nextInt(4)];
		if (r.zFunction == RaveRenderer.Z_GT && !r.perspectiveZ) r.zFunction = RaveRenderer.Z_LT; // (nothing would pass a far clear)
		r.clearColor(0, 0, W, H); r.clearDepth(0, 0, W, H);
		RaveRenderer.Texture t = null;
		if (kind == 1 || kind == 2 || kind == 3 || kind == 5) {
			boolean mip = kind == 2;
			int levels = mip ? 4 : 1;
			t = new RaveRenderer.Texture(levels);
			for (int l = 0, s = 8; l < levels; l++, s >>= 1) { t.widths[l] = s; t.heights[l] = s; t.pixels[l] = texture(rnd, s, s, kind == 5); }
			t.updateAlpha();
			r.texture = t;
			int[] ops = {RaveRenderer.OP_MODULATE, 0, RaveRenderer.OP_DECAL, RaveRenderer.OP_BLEND, RaveRenderer.OP_MODULATE | RaveRenderer.OP_HIGHLIGHT};
			r.textureOp = ops[rnd.nextInt(ops.length)];
			r.textureFilter = kind == 3 ? 1 : 0;
			r.wrapU = rnd.nextBoolean(); r.envR = 0.9f; r.envG = 0.2f; r.envB = 0.5f;
		}
		if (kind == 4) { r.fogMode = 1 + rnd.nextInt(4); r.fogR = 0.8f; r.fogG = 0.8f; r.fogB = 0.9f; r.fogStart = 2; r.fogEnd = 12; r.fogDensity = 0.2f; r.fogRange = rnd.nextBoolean(); }
		if (kind == 6) { r.blend = rnd.nextBoolean() ? RaveRenderer.BLEND_INTERPOLATE : RaveRenderer.BLEND_PREMULTIPLY; r.alphaTest = 4; r.alphaTestRef = 0.25f; }
		if (kind == 7) { r.channelMask = 5; r.lineWidth = 1 + rnd.nextInt(3); }
		int n = 6 + rnd.nextInt(6);
		for (int i = 0; i < n; i++) {
			boolean textured = t != null;
			int stride = textured ? RaveRenderer.TEXTURE : RaveRenderer.GOURAUD;
			float[] v = new float[3 * stride];
			for (int k = 0; k < 3; k++) {
				int o = k * stride;
				float w = f(rnd, 1, 12), iw = 1 / w;
				v[o] = f(rnd, -8, W + 8); v[o + 1] = f(rnd, -8, H + 8); v[o + 2] = f(rnd, 0, 1); v[o + 3] = iw;
				v[o + 4] = f(rnd, 0, 1); v[o + 5] = f(rnd, 0, 1); v[o + 6] = f(rnd, 0, 1); v[o + 7] = kind == 6 ? f(rnd, 0, 1) : 1;
				if (textured) { v[o + 8] = f(rnd, -0.5f, 1.5f) * iw; v[o + 9] = f(rnd, -0.5f, 1.5f) * iw; for (int c = 10; c < 16; c++) v[o + c] = f(rnd, 0, c < 13 ? 1 : 0.4f); }
			}
			if (kind == 7 && i % 2 == 1) { r.line(v, 0, stride); r.point(v, 2 * stride); continue; }
			if (textured) r.triTexture(v, 0, stride, 2 * stride); else r.triGouraud(v, 0, stride, 2 * stride);
		}
		if (kind == 0) { // a bitmap and a 1-bit mask
			RaveRenderer.Texture bm = new RaveRenderer.Texture(1); bm.widths[0] = 10; bm.heights[0] = 6; bm.pixels[0] = texture(rnd, 10, 6, true); bm.updateAlpha();
			float[] v = {12, 20, 0.1f, 1, 1, 0, 0, 1};
			r.bitmap(v, 0, bm);
			bm.mask = true; v[0] = 30; v[1] = 40; r.bitmapScaleX = 2; r.bitmap(v, 0, bm);
		}
	}
}
