/**
 * Where the 3D renderers' frames go on the screen, for a headset's right eye (VR-SPEC-ja.md §10): a classic program's
 * QuickDraw 3D, RAVE or OpenGL frame, drawn by the page's graphics card (gpu3d.js), is drawn there a second time for the right
 * eye; the page then needs to know where on the screen each frame ended up, to put the right eye's pixels there.
 * <p>
 * A renderer that hands a frame over says which buffer in the Mac's memory it put it in ({@link #frame}: OpenGL's and RAVE's
 * GWorld, a RAVE memory device, a QuickDraw 3D pixmap draw context's image). CopyBits from such a buffer ({@link #copied},
 * QuickDraw68k) carries the mapping on to the buffer it copies into - a window's, the screen's, or another offscreen world the
 * program copies on later (a game drawing its score over the 3D first). At each frame of the screen the classic player's host
 * names the buffers that are on it and where ({@link #show}, ClassicVmHost), and the places go to the page's side
 * ({@link #sink}). The page compares each place with the frame: what the program drew over it stays as it is.
 * <p>
 * Nothing is kept unless there is a {@link #sink} (the classic player's 3D build in a browser, WebClassic3dMain).
 */
final class Stereo68k {
	private Stereo68k(){}

	/** The page's side: the places at each frame (WebGpu3d) */
	interface Sink { void placed(float[] list); }
	/** Null: nothing is kept (the desktop, the players without 3D) */
	static volatile Sink sink;

	/** A rectangle of a buffer (pixels from its top left, x0 y0 x1 y1) that holds a part of a renderer's frame (frame pixels from
	 *  the frame's top left, fx0 fy0 fx1 fy1: scaled when the copy scaled it) */
	static final class Place {
		final int base, target;
		final float x0, y0, x1, y1, fx0, fy0, fx1, fy1;
		Place(int base, float x0, float y0, float x1, float y1, int target, float fx0, float fy0, float fx1, float fy1){
			this.base = base; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1;
			this.target = target; this.fx0 = fx0; this.fy0 = fy0; this.fx1 = fx1; this.fy1 = fy1;
		}
		@Override public String toString(){ return "$"+Integer.toHexString(base)+" ["+x0+","+y0+" "+x1+","+y1+"] <- "+target+" ["+fx0+","+fy0+" "+fx1+","+fy1+"]"; }
	}
	/** The places known, oldest first (a few: each buffer's newest copies) */
	private static final java.util.ArrayList<Place> places = new java.util.ArrayList<Place>();
	private static final int MOST = 24;

	static boolean on(){ return sink!=null; }
	/** The page's side from now on (null: none) */
	static void use(Sink s){ sink = s; }

	/**
	 * Renderer {@code target}'s frame (width x height) is now at pixel (left, top) of the buffer at {@code base} (the buffer's
	 * first byte: a PixMap's baseAddr).
	 */
	static synchronized void frame(int target, int base, int left, int top, int width, int height){
		if(sink==null || target==0 || base==0 || width<=0 || height<=0) return;
		put(new Place(base, left, top, left+width, top+height, target, 0, 0, width, height));
	}

	/**
	 * CopyBits from the buffer at {@code from} (the source rectangle in its pixels: from its top left) into the one at {@code to}
	 * (the destination rectangle, and the part of it drawn: clip, both in its pixels). The parts of frames the source rectangle
	 * holds are then in the destination too; a copy from elsewhere that covers a place of the destination's wholly ends it.
	 */
	static synchronized void copied(int from, int sx0, int sy0, int sx1, int sy1, int to, int dx0, int dy0, int dx1, int dy1, int cx0, int cy0, int cx1, int cy1){
		if(sink==null || from==0 || to==0 || sx1<=sx0 || sy1<=sy0 || dx1<=dx0 || dy1<=dy0) return;
		float kx = (float)(dx1-dx0)/(sx1-sx0), ky = (float)(dy1-dy0)/(sy1-sy0);
		java.util.ArrayList<Place> made = null;
		for(Place p: places){
			if(p.base!=from) continue;
			// the part of the place the copy takes, where it lands, cut to what was drawn
			float ax0 = Math.max(p.x0, sx0), ay0 = Math.max(p.y0, sy0), ax1 = Math.min(p.x1, sx1), ay1 = Math.min(p.y1, sy1);
			if(ax1<=ax0 || ay1<=ay0) continue;
			float bx0 = dx0+(ax0-sx0)*kx, by0 = dy0+(ay0-sy0)*ky, bx1 = dx0+(ax1-sx0)*kx, by1 = dy0+(ay1-sy0)*ky;
			float qx0 = Math.max(bx0, cx0), qy0 = Math.max(by0, cy0), qx1 = Math.min(bx1, cx1), qy1 = Math.min(by1, cy1);
			if(qx1<=qx0 || qy1<=qy0) continue;
			// (back to the source's pixels, then to the frame's)
			float rx0 = ax0+(qx0-bx0)/kx, ry0 = ay0+(qy0-by0)/ky, rx1 = ax0+(qx1-bx0)/kx, ry1 = ay0+(qy1-by0)/ky;
			float fkx = (p.fx1-p.fx0)/(p.x1-p.x0), fky = (p.fy1-p.fy0)/(p.y1-p.y0);
			if(made==null) made = new java.util.ArrayList<Place>();
			made.add(new Place(to, qx0, qy0, qx1, qy1, p.target, p.fx0+(rx0-p.x0)*fkx, p.fy0+(ry0-p.y0)*fky, p.fx0+(rx1-p.x0)*fkx, p.fy0+(ry1-p.y0)*fky));
		}
		if(made!=null){ for(Place q: made) put(q); return; }
		// something else copied over: the destination's places it covers wholly are gone (a score drawn over a part is not)
		float qx0 = Math.max(dx0, cx0), qy0 = Math.max(dy0, cy0), qx1 = Math.min(dx1, cx1), qy1 = Math.min(dy1, cy1);
		for(java.util.Iterator<Place> i = places.iterator(); i.hasNext();){
			Place p = i.next();
			if(p.base==to && p.x0>=qx0 && p.y0>=qy0 && p.x1<=qx1 && p.y1<=qy1) i.remove();
		}
	}
	/** A place, in place of those of its buffer it covers wholly (the frame before at the same place) */
	private static void put(Place q){
		for(java.util.Iterator<Place> i = places.iterator(); i.hasNext();){
			Place p = i.next();
			if(p.base==q.base && p.x0>=q.x0 && p.y0>=q.y0 && p.x1<=q.x1 && p.y1<=q.y1) i.remove();
		}
		places.add(q);
		while(places.size()>MOST) places.remove(0);
	}
	/** Renderer {@code target} is gone: its places with it */
	static synchronized void gone(int target){
		for(java.util.Iterator<Place> i = places.iterator(); i.hasNext();) if(i.next().target==target) i.remove();
	}

	/** Where a buffer is on the screen: (x, y) of its first pixel, the part of the screen it shows (x0 y0 x1 y1) and its pixel
	 *  depth; null: it is not on the screen */
	interface Screen { int[] of(int base); }
	/**
	 * The frames on the screen now (width x height), to the page's side: the screen's size and depth (the least of the
	 * buffers shown: it says how far a screen pixel may be from the frame's and still be its - 16-bit and indexed buffers round
	 * the colours), and each place of a buffer {@code screen} puts on it.
	 */
	static synchronized void show(Screen screen, int width, int height){
		Sink s = sink;
		if(s==null) return;
		java.util.ArrayList<float[]> shown = new java.util.ArrayList<float[]>();
		int depth = 32;
		for(Place p: places){
			int[] at = screen.of(p.base);
			if(at==null) continue;
			depth = Math.min(depth, at[6]);
			float x0 = at[0]+p.x0, y0 = at[1]+p.y0, x1 = at[0]+p.x1, y1 = at[1]+p.y1;
			float cx0 = Math.max(x0, Math.max(at[2], 0)), cy0 = Math.max(y0, Math.max(at[3], 0)), cx1 = Math.min(x1, Math.min(at[4], width)), cy1 = Math.min(y1, Math.min(at[5], height));
			if(cx1<=cx0 || cy1<=cy0) continue;
			shown.add(new float[]{p.target, p.fx0, p.fy0, p.fx1, p.fy1, x0, y0, x1, y1, cx0, cy0, cx1, cy1});
		}
		float[] list = new float[4+13*shown.size()];
		list[0] = width; list[1] = height; list[2] = depth; list[3] = tolerance(depth);
		for(int i = 0; i<shown.size(); i++) System.arraycopy(shown.get(i), 0, list, 4+13*i, 13);
		s.placed(list);
	}
	/** How far (0-1 a channel) a screen pixel of this depth may be from the frame's and still be its */
	static float tolerance(int depth){ return depth>=24 ? 2.5f/255 : depth>=16 ? 9f/255 : 48f/255; }

	/** Tests: forget everything */
	static synchronized void reset(){ places.clear(); }
	/** Tests: the places known */
	static synchronized java.util.List<Place> places(){ return new java.util.ArrayList<Place>(places); }
}
