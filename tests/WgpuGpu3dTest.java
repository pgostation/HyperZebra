/**
 * The classic programs' 3D on the desktop's graphics card (WgpuGpu3d: Metal or Vulkan through wgpu) against the same drawn in
 * Java: the checks and scenes of Gpu3dScenes (as the browser's WebGL runs them, tools/wasm-core/Gpu3dCheck), then how long a
 * frame takes both ways (printed, not checked). Skipped, with the reason, where there is no card, no wgpu library or no FFM
 * build. Run with --enable-native-access=ALL-UNNAMED.
 */
public final class WgpuGpu3dTest {
	public static void main(String[] args) throws Exception {
		Gpu3d gpu;
		try {
			Class<?> c = Class.forName("WgpuGpu3d");
			gpu = (Gpu3d) c.getMethod("open").invoke(null);
			if (gpu == null) { TestSkip.whole("no GPU (" + c.getMethod("lastError").invoke(null) + ")"); return; }
			System.out.println("card: " + c.getMethod("backend").invoke(gpu));
		} catch (ClassNotFoundException e) {
			TestSkip.whole("no FFM build: src/ffm needs javac 22");
			return;
		}
		int failures = Gpu3dScenes.check(gpu);
		failures += sideBySide();
		if (failures > 0) throw new AssertionError("WgpuGpu3dTest: " + failures + " FAILED");
		if (args.length == 0 || !args[0].equals("--no-speed")) speed(gpu);
		System.out.println("WgpuGpu3dTest: all passed");
	}

	/**
	 * Two programs drawing at the same time, each on a card of its own (Gpu3d.card by thread, as PpcLibraryPartsDesktop opens
	 * them): every frame of each against the same drawn in Java; then their cards let go once their threads are gone
	 */
	static int sideBySide() throws Exception {
		int frames = 20;
		int[][][] want = new int[2][frames][];
		Gpu3d.current = null;
		for (int p = 0; p < 2; p++) for (int f = 0; f < frames; f++) {
			RaveRenderer r = new RaveRenderer(Gpu3dScenes.W, Gpu3dScenes.H, true);
			Gpu3dScenes.raveScene(r, new java.util.Random(700 + p * 100 + f), p * 3 + f);
			want[p][f] = r.pixels().clone();
		}
		Gpu3d.opener = () -> {
			try { return (Gpu3d) Class.forName("WgpuGpu3d").getMethod("open").invoke(null); }
			catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
		};
		int[] bad = new int[2];
		Gpu3d[] cards = new Gpu3d[2];
		Thread[] threads = new Thread[2];
		for (int p = 0; p < 2; p++) {
			int program = p;
			threads[p] = new Thread(() -> {
				cards[program] = Gpu3d.card();
				for (int f = 0; f < frames; f++) {
					RaveRenderer r = new RaveRenderer(Gpu3dScenes.W, Gpu3dScenes.H, true);
					Gpu3dScenes.raveScene(r, new java.util.Random(700 + program * 100 + f), program * 3 + f);
					int[] got = r.pixels(), w = want[program][f];
					int diff = 0;
					for (int i = 0; i < w.length; i++) {
						int d = 0;
						for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs(((w[i] >>> s) & 255) - ((got[i] >>> s) & 255)));
						if (d > 3) diff++;
					}
					if (diff * 100.0 / w.length > 1.5) bad[program]++;
					r.dispose();
				}
			}, "program " + p);
		}
		for (Thread t : threads) t.start();
		for (Thread t : threads) t.join();
		int failures = 0;
		if (cards[0] == null || cards[1] == null || cards[0] == cards[1]) { failures++; System.out.println("side by side FAILED: not a card each"); }
		for (int p = 0; p < 2; p++) {
			if (bad[p] > 0) failures++;
			System.out.println("side by side, program " + p + ": " + (bad[p] == 0 ? "ok" : "FAILED " + bad[p] + " of " + frames + " frames"));
		}
		Gpu3d mine = Gpu3d.card(); // (the two gone: their cards let go here)
		if (mine == null || mine == cards[0] || mine == cards[1]) { failures++; System.out.println("side by side FAILED: no card of its own after"); }
		Gpu3d.opener = null;
		return failures;
	}

	/** Milliseconds a 640 x 480 frame takes (drawn and read back, as a program presents it) in Java and on the card */
	static void speed(Gpu3d gpu) {
		for (int pass = 0; pass < 2; pass++) {
			Gpu3d.current = pass == 0 ? null : gpu;
			String who = pass == 0 ? "Java" : "card";
			GlRenderer g = new GlRenderer();
			System.out.println("speed, OpenGL lit and textured, 3000 triangles: " + who + " " + frames(() -> glFrame(g)) + " ms a frame");
			RaveRenderer r = new RaveRenderer(640, 480, true);
			System.out.println("speed, RAVE textured, 3000 triangles: " + who + " " + frames(() -> raveFrame(r)) + " ms a frame");
		}
		Gpu3d.current = null;
	}
	/** The middle of 9 timed frames after 3 not timed, in milliseconds */
	static double frames(Runnable frame) {
		long[] t = new long[9];
		for (int i = 0; i < 12; i++) {
			long t0 = System.nanoTime();
			frame.run();
			if (i >= 3) t[i - 3] = System.nanoTime() - t0;
		}
		java.util.Arrays.sort(t);
		return Math.round(t[4] / 1e5) / 10.0;
	}
	static void glFrame(GlRenderer g) {
		int w = 640, h = 480;
		if (g.width != w) {
			g.resize(w, h); g.initialViewport(w, h);
			int[] names = g.genTextures(1); g.bindTexture(0xDE1, names[0]);
			g.texParameter(0x2801, new float[] {GlRenderer.LINEAR}); g.texParameter(0x2800, new float[] {GlRenderer.LINEAR});
			g.texImage(0, GlRenderer.F_RGBA, 64, 64, Gpu3dScenes.texture(new java.util.Random(3), 64, 64, false));
		}
		java.util.Random r = new java.util.Random(7);
		g.s.clearColor = new float[] {0.1f, 0.2f, 0.3f, 1}; g.clear(GlRenderer.COLOR_BUFFER_BIT | GlRenderer.DEPTH_BUFFER_BIT);
		g.matrixMode(GlRenderer.PROJECTION); g.loadIdentity(); g.frustum(-1, 1, -0.75f, 0.75f, 1, 40);
		g.matrixMode(GlRenderer.MODELVIEW); g.loadIdentity();
		g.setCapability(GlRenderer.CAP_DEPTH_TEST, true);
		g.setCapability(GlRenderer.CAP_LIGHTING, true); g.setCapability(GlRenderer.CAP_LIGHT0, true);
		g.light(GlRenderer.CAP_LIGHT0, GlRenderer.POSITION, new float[] {0.3f, 0.5f, 1, 0});
		g.setCapability(GlRenderer.CAP_TEXTURE_2D, true);
		g.begin(GlRenderer.TRIANGLES);
		for (int i = 0; i < 3000; i++) {
			float cx = Gpu3dScenes.f(r, -14, 14), cy = Gpu3dScenes.f(r, -10, 10), cz = Gpu3dScenes.f(r, -38, -4);
			for (int k = 0; k < 3; k++) {
				g.normal(Gpu3dScenes.f(r, -0.5f, 0.5f), Gpu3dScenes.f(r, -0.5f, 0.5f), 1);
				g.texCoord(0, Gpu3dScenes.f(r, 0, 1), Gpu3dScenes.f(r, 0, 1), 0, 1);
				g.vertex(cx + Gpu3dScenes.f(r, -2, 2), cy + Gpu3dScenes.f(r, -2, 2), cz + Gpu3dScenes.f(r, -1, 1), 1);
			}
		}
		g.end();
		g.colorBuffer();
	}
	static RaveRenderer.Texture raveTexture;
	static void raveFrame(RaveRenderer r) {
		int w = 640, h = 480;
		java.util.Random rnd = new java.util.Random(7);
		if (raveTexture == null) {
			raveTexture = new RaveRenderer.Texture(1);
			raveTexture.widths[0] = 64; raveTexture.heights[0] = 64; raveTexture.pixels[0] = Gpu3dScenes.texture(new java.util.Random(3), 64, 64, false);
			raveTexture.updateAlpha();
		}
		r.texture = raveTexture; r.textureOp = RaveRenderer.OP_MODULATE; r.textureFilter = 1; r.zFunction = RaveRenderer.Z_LT;
		r.bgR = 0.2f; r.bgG = 0.3f; r.bgB = 0.4f; r.bgA = 1;
		r.clearColor(0, 0, w, h); r.clearDepth(0, 0, w, h);
		int stride = RaveRenderer.TEXTURE;
		float[] v = new float[3 * stride];
		for (int i = 0; i < 3000; i++) {
			float cx = Gpu3dScenes.f(rnd, 0, w), cy = Gpu3dScenes.f(rnd, 0, h), cz = Gpu3dScenes.f(rnd, 0, 1);
			for (int k = 0; k < 3; k++) {
				int o = k * stride;
				float iw = 1 / Gpu3dScenes.f(rnd, 1, 12);
				v[o] = cx + Gpu3dScenes.f(rnd, -30, 30); v[o + 1] = cy + Gpu3dScenes.f(rnd, -30, 30); v[o + 2] = cz; v[o + 3] = iw;
				v[o + 4] = Gpu3dScenes.f(rnd, 0, 1); v[o + 5] = Gpu3dScenes.f(rnd, 0, 1); v[o + 6] = Gpu3dScenes.f(rnd, 0, 1); v[o + 7] = 1;
				v[o + 8] = Gpu3dScenes.f(rnd, 0, 1) * iw; v[o + 9] = Gpu3dScenes.f(rnd, 0, 1) * iw;
				for (int c = 10; c < 16; c++) v[o + c] = Gpu3dScenes.f(rnd, 0, c < 13 ? 1 : 0.2f);
			}
			r.triTexture(v, 0, stride, 2 * stride);
		}
		r.pixels();
	}
}
