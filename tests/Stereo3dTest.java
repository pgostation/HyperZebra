/**
 * A headset's right eye for a classic program's 3D (VR-SPEC-ja.md §10, Stereo68k): where a renderer's frame goes is followed
 * from the buffer the renderer put it in, through the program's CopyBits (scaled, clipped, into one buffer and then another),
 * to the screen; a copy from elsewhere over the whole of a place ends it; a renderer let go takes its places with it. Then
 * through the libraries: an OpenGL context drawn on a (stand-in) graphics card and shown with aglSwapBuffers puts its frame in
 * its drawable, and RAVE's swap does too.
 */
public final class Stereo3dTest {
	static int failures;
	static void check(String what, boolean ok){ if(!ok){ failures++; System.out.println("FAILED: "+what); } }
	static boolean near(float a, float b){ return Math.abs(a-b)<1e-3f; }

	public static void main(String[] args) throws Exception {
		Stereo68k.Sink was = Stereo68k.sink;
		try{
			places();
			opengl();
		}finally{ Stereo68k.use(was); Stereo68k.reset(); Gpu3d.current = null; }
		if(failures>0) throw new AssertionError("Stereo3dTest: "+failures+" FAILED");
		System.out.println("Stereo3dTest: all passed");
	}

	/** The places by themselves */
	static void places(){
		float[][] got = new float[1][];
		Stereo68k.use(list -> got[0] = list);
		Stereo68k.reset();
		Stereo68k.frame(7, 0x1000, 0, 0, 100, 50);
		// the frame copied twice as large into an offscreen world, only its left half drawn there
		Stereo68k.copied(0x1000, 0, 0, 100, 50, 0x2000, 10, 20, 210, 120, 10, 20, 110, 120);
		// then that world onto a window's buffer as it is
		Stereo68k.copied(0x2000, 0, 0, 300, 300, 0x3000, 5, 5, 305, 305, 0, 0, 1000, 1000);
		java.util.List<Stereo68k.Place> ps = Stereo68k.places();
		Stereo68k.Place w = null;
		for(Stereo68k.Place p: ps) if(p.base==0x3000) w = p;
		check("a place in the window's buffer", w!=null);
		if(w!=null){
			check("its rectangle "+w, near(w.x0, 15) && near(w.y0, 25) && near(w.x1, 115) && near(w.y1, 125));
			check("the frame's left half "+w, w.target==7 && near(w.fx0, 0) && near(w.fy0, 0) && near(w.fx1, 50) && near(w.fy1, 50));
		}
		// the screen: the window's buffer at (100, 200), its content 300 x 300, 16 bits; the others are not on it
		Stereo68k.show(base -> base==0x3000 ? new int[]{100, 200, 100, 200, 400, 500, 16} : null, 640, 480);
		float[] l = got[0];
		check("sent", l!=null && l.length==4+13);
		if(l!=null && l.length==4+13){
			check("screen", l[0]==640 && l[1]==480 && l[2]==16 && near(l[3], 9f/255));
			check("target", l[4]==7);
			check("frame part", near(l[5], 0) && near(l[6], 0) && near(l[7], 50) && near(l[8], 50));
			check("on the screen", near(l[9], 115) && near(l[10], 225) && near(l[11], 215) && near(l[12], 325));
			check("clip", near(l[13], 115) && near(l[14], 225) && near(l[15], 215) && near(l[16], 325));
		}
		// partly off the screen: cut to it
		Stereo68k.show(base -> base==0x3000 ? new int[]{600, 400, 600, 400, 900, 700, 32} : null, 640, 480);
		check("cut to the screen", got[0].length==17 && near(got[0][15], 640) && near(got[0][16], 480) && got[0][2]==32);
		// a score copied over a part of it: the place stays; a picture over all of it: gone
		Stereo68k.copied(0x9000, 0, 0, 20, 10, 0x3000, 20, 30, 40, 40, 0, 0, 1000, 1000);
		check("a copy over a part keeps it", has(0x3000));
		Stereo68k.copied(0x9000, 0, 0, 640, 480, 0x3000, 0, 0, 640, 480, 0, 0, 1000, 1000);
		check("a copy over all of it ends it", !has(0x3000));
		// the next frame at the same place replaces the one before; the renderer gone, its places too
		Stereo68k.frame(7, 0x1000, 0, 0, 100, 50);
		check("one place per buffer rectangle", count(0x1000)==1);
		Stereo68k.gone(7);
		check("gone with its renderer", Stereo68k.places().isEmpty());
		// without the page's side nothing is kept
		Stereo68k.use(null);
		Stereo68k.frame(8, 0x1000, 0, 0, 10, 10);
		check("nothing kept without a sink", Stereo68k.places().isEmpty());
		System.out.println("places: "+(failures==0 ? "passed" : "FAILED"));
	}
	static boolean has(int base){ return count(base)>0; }
	static int count(int base){ int n = 0; for(Stereo68k.Place p: Stereo68k.places()) if(p.base==base) n++; return n; }

	/** A graphics card that draws nothing: the renderers get targets, the frames read back are empty */
	static final class Card extends Gpu3d {
		@Override protected void run(int[] ops, int n){}
		@Override protected void upload(int id, int level, int w, int h, int[] argb){}
		@Override protected void deleteTexture(int id){}
		@Override protected int[] read(int target, int x, int y, int w, int h, boolean flip){ return new int[Math.max(0, w*h)]; }
		@Override protected float[] readDepth(int target, int x, int y, int w, int h){ return new float[Math.max(0, w*h)]; }
		@Override protected byte[] readBytes(int target, int w, int h, int rowBytes, boolean flip, boolean opaque){ return new byte[Math.max(0, rowBytes*h)]; }
		@Override protected void write(int target, int x, int y, int w, int h, int[] argb, boolean flip){}
		@Override protected int generation(){ return 1; }
	}

	static PpcCarbonHarness h;
	static int gl(String n, int... a) throws Exception { return h.rt.cpu.call(h.rt.nativeSymbol(PpcOpenGL.LIBRARY, n, Pef.CLASS_TVECTOR, false), a, null); }
	static int glf(String n, int[] a, double... f) throws Exception { return h.rt.cpu.call(h.rt.nativeSymbol(PpcOpenGL.LIBRARY, n, Pef.CLASS_TVECTOR, false), a, f); }
	static int ints(int... v) throws Exception { int p = h.alloc(4*Math.max(1, v.length)); for(int i = 0; i<v.length; i++) h.memory.writeLong(p+4*i, v[i]); return p; }

	/** aglSwapBuffers into a GWorld drawable: the frame's place is in the drawable's pixels, from the context's target */
	static void opengl() throws Exception {
		Stereo68k.use(list -> {});
		Stereo68k.reset();
		Gpu3d.current = new Card();
		PpcCarbonHarness.run("stereo", hh -> {
			h = hh; M68kMemory m = hh.memory;
			int out = h.alloc(4), rect = h.alloc(8); m.writeWord(rect+4, 48); m.writeWord(rect+6, 64);
			h.eq("NewGWorld", 0, h.call("NewGWorld", out, 32, rect, 0, 0, 0)); int gw = m.readLong(out);
			int pm = h.call("GetGWorldPixMap", gw); h.call("LockPixels", pm); int base = h.call("GetPixBaseAddr", pm);
			int pf = gl("aglChoosePixelFormat", 0, 0, ints(PpcOpenGL.AGL_RGBA, PpcOpenGL.AGL_DOUBLEBUFFER, PpcOpenGL.AGL_DEPTH_SIZE, 16, 0));
			int ctx = gl("aglCreateContext", pf, 0);
			gl("aglSetDrawable", ctx, gw); gl("aglSetCurrentContext", ctx);
			glf("glClearColor", new int[0], 0, 1, 0, 1); gl("glClear", 0x4000|0x100);
			gl("aglSwapBuffers", ctx);
			Stereo68k.Place in = null;
			for(Stereo68k.Place p: Stereo68k.places()) if(p.base==base) in = p;
			h.check("the frame's place in the drawable", in!=null);
			if(in!=null){
				h.check("the whole frame "+in, in.target>0 && near(in.x0, 0) && near(in.y0, 0) && near(in.x1, 64) && near(in.y1, 48)
					&& near(in.fx0, 0) && near(in.fy0, 0) && near(in.fx1, 64) && near(in.fy1, 48));
				int target = in.target;
				gl("aglDestroyContext", ctx);
				boolean left = false; for(Stereo68k.Place p: Stereo68k.places()) if(p.target==target) left = true;
				h.check("the context destroyed, its places gone", !left);
			}
		});
		System.out.println("opengl: "+(failures==0 ? "passed" : "FAILED"));
	}
}
