import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The graphics card the 3D renderers ({@link RaveRenderer}, {@link GlRenderer}, {@link GlideRenderer}) draw with when there is one: the browser's
 * WebGL 2 (WebGpu3d and gpu3d.js, set by the classic player's 3D build, WebClassic3dMain), or on the desktop Metal or Vulkan
 * through wgpu (WgpuGpu3d, opened by {@link #card} the first time a program makes a 3D context: one for each program, as
 * programs run side by side on threads of their own, on one device). Null (no card, -Dhz.gpu=off, a browser without
 * WebGL 2): they rasterize in Java as before. The renderers keep every state and do their vertex work (transforms,
 * lighting, clipping, RAVE's screen vertices) in Java; only the pixels are the card's: the triangles, lines and points with
 * their fragment state, clears and copies go into one stream of ints (floats as their bits) that the card's side runs at
 * {@link #flush}, and the colour buffer comes back when the program reads it (present, glReadPixels...).
 * <p>
 * The stream: an op and its words, vertex data inside it (a DRAW's vertices start at a multiple of {@link #VERTEX} ints, so
 * the card's side uploads the whole stream once as its vertex buffer and draws each run from it):
 * <pre>
 *   TARGET id w h flags        draw into target id (made, or made again at another size: cleared, depth 1, stencil 0); flags 1 depth+stencil
 *   DROP id                    the target is gone
 *   FIXED [24]                 the fixed-function state (FX_*, depth function, blending, stencil, scissor)
 *   UNIFORMS [32]              the shaders' state (floats)
 *   TEX unit id min mag wrapS wrapT maxLevel     a texture (0: none) and how it is sampled (GL's numbers)
 *   DRAW prim count first      count vertices from vertex index first (prim 0 points, 1 lines, 4 triangles)
 *   CLEAR mask r g b a depth stencil             mask 1 colour, 2 depth, 4 stencil (through the scissor and masks of FIXED)
 *   BLIT from x y w h mask     a rectangle of another target (mask 1 colour, 2 depth and stencil)
 * </pre>
 * A vertex is {@link #VERTEX} floats: x y z iw, r g b a, s0 t0 q0, s1 t1 q1, e0 e1 e2 e3 (what each holds: the renderers).
 * Colours on the card are kept as B, G, R, A (so that the bytes read back are the ARGB ints Java keeps and textures go up as
 * the ARGB ints they are): the masks and the blend colour of FIXED are given in that order, the shaders swap the rest.
 * Textures are uploaded straight away under a new id each time their pixels change; an id no longer used is deleted after
 * the stream that may still name it has run.
 */
abstract class Gpu3d {
	/** The card the renderers made from now on draw with (null: none) */
	static Gpu3d current;
	/** Opens a card of the desktop's (PpcLibraryPartsDesktop sets it), or gives null: then none is asked for again */
	static java.util.function.Supplier<Gpu3d> opener;
	/** The desktop's cards by the thread whose renderers draw with it (a program's: the stream, its textures and targets) */
	private static final Map<Thread,Gpu3d> cards=new HashMap<Thread,Gpu3d>();
	private static boolean noCard;
	/**
	 * The card for a renderer being made: {@link #current} (the browser's, the tests'), else on the desktop the calling
	 * thread's, opened the first time (and what the cards of programs that are gone held let go)
	 */
	static synchronized Gpu3d card(){
		if(current!=null||opener==null||noCard)return current;
		Thread thread=Thread.currentThread();
		Gpu3d g=cards.get(thread);
		if(g!=null)return g;
		for(Iterator<Map.Entry<Thread,Gpu3d>> i=cards.entrySet().iterator();i.hasNext();){
			Map.Entry<Thread,Gpu3d> e=i.next();
			if(!e.getKey().isAlive()){e.getValue().dispose();i.remove();}
		}
		g=opener.get();
		if(g==null){noCard=true;return null;}
		cards.put(thread,g);
		return g;
	}
	/** The card the calling thread's renderers draw with, if they have one (none is opened here) */
	static synchronized Gpu3d cardOfThread(){return current!=null?current:cards.get(Thread.currentThread());}

	static final int OP_TARGET=1,OP_DROP=2,OP_FIXED=3,OP_UNIFORMS=4,OP_TEX=5,OP_DRAW=6,OP_CLEAR=7,OP_BLIT=8;
	/** Ints per vertex, of a FIXED and of a UNIFORMS block */
	static final int VERTEX=18,FIXED=24,UNIFORMS=32;
	static final int POINTS=0,LINES=1,TRIANGLES=4;
	/** FIXED: word 0 the flags; 1 depth function; 2-7 blend src RGB, dst RGB, src A, dst A, equation RGB, A; 8-11 blend colour
	 *  (B G R A floats); 12-18 stencil function, reference, value mask, write mask, fail, depth fail, pass; 19-22 scissor x y w h */
	static final int FX_DEPTH_TEST=1,FX_DEPTH_WRITE=2,FX_STENCIL=4,FX_BLEND=8,FX_SCISSOR=16,FX_MASK0=32,FX_MASK1=64,FX_MASK2=128,FX_MASK3=256;
	/** UNIFORMS flags (word 1) */
	static final int U_COLOR_DIVIDE=1,U_FOG=2,U_TEX0=4,U_TEX1=8,U_IMAGE=16,U_IMAGE_MASK=32,U_FOG_RANGE=64,U_RAVE_TEXTURE=128,U_CHROMA=512;
	/** Comparison codes of the shaders' alpha test (UNIFORMS word 2): 0 no test */
	static final int CMP_NONE=0,CMP_NEVER=1,CMP_LESS=2,CMP_EQUAL=3,CMP_LEQUAL=4,CMP_GREATER=5,CMP_NOTEQUAL=6,CMP_GEQUAL=7,CMP_ALWAYS=8;
	/** GL's numbers the card's side takes */
	static final int GL_NEAREST=0x2600,GL_LINEAR=0x2601,GL_NEAREST_MIPMAP_NEAREST=0x2700,GL_LINEAR_MIPMAP_NEAREST=0x2701,GL_REPEAT=0x2901,GL_CLAMP_TO_EDGE=0x812F;
	static final int GL_NEVER=0x200,GL_LESS=0x201,GL_EQUAL=0x202,GL_LEQUAL=0x203,GL_GREATER=0x204,GL_NOTEQUAL=0x205,GL_GEQUAL=0x206,GL_ALWAYS=0x207;
	static final int GL_ONE=1,GL_SRC_ALPHA=0x302,GL_ONE_MINUS_SRC_ALPHA=0x303,GL_FUNC_ADD=0x8006,GL_KEEP=0x1E00;
	static final int UNITS=2;

	// ================================================================== the card's side (WebGpu3d)

	/** Runs ops[0..n) */
	protected abstract void run(int[] ops,int n);
	/** A level of texture id (made when new), ARGB rows first row first (t = 0) */
	protected abstract void upload(int id,int level,int w,int h,int[] argb);
	protected abstract void deleteTexture(int id);
	/** ARGB pixels of a rectangle of target's colour buffer (rows as the target holds them, bottom first; flip: top first);
	 *  pixels outside the target 0 */
	protected abstract int[] read(int target,int x,int y,int w,int h,boolean flip);
	/** The depth values of a rectangle of target (as read, bottom row first) */
	protected abstract float[] readDepth(int target,int x,int y,int w,int h);
	/** The whole w x h colour buffer of target as a 32-bit GWorld holds it: rowBytes a row, rows top first (flip: the target
	 *  keeps them bottom first), each pixel the bytes pad (0xFF when opaque, else the alpha), R, G, B; padding bytes 0 */
	protected abstract byte[] readBytes(int target,int w,int h,int rowBytes,boolean flip,boolean opaque);
	/** ARGB pixels into a rectangle of target's colour buffer (rows bottom first; flip: given top first) */
	protected abstract void write(int target,int x,int y,int w,int h,int[] argb,boolean flip);
	/** Changes when the card lost what it held (its context made again): textures and targets must be given again */
	protected abstract int generation();
	/** Everything this card holds on the graphics card let go: the program whose renderers drew with it is gone */
	protected void dispose(){}
	/** Whether the card's shaders have Glide's pixel pipeline (UNIFORMS pipe 2, {@link GlideRenderer}): the desktop's;
	 *  without it the Glide renderer draws in Java */
	protected boolean glide(){return false;}

	// ================================================================== the stream

	/** The stream (the renderers write vertices straight into it: re-read after {@link #vertices}) */
	int[] ops=new int[1<<16];
	int n;
	/** Above this many ints the stream is run before it grows */
	private static final int MAX=1<<22;
	private int drawAt=-1,drawPrim;
	private int target,targetW,targetH,targetFlags,targets;
	private final int[] lastFixed=new int[FIXED],lastUniforms=new int[UNIFORMS];
	private boolean fixedSent,uniformsSent;
	private final int[][] lastTex=new int[UNITS][7];
	private final boolean[] texSent=new boolean[UNITS];
	private int gen=Integer.MIN_VALUE;
	/** Frames' worth of statistics (-Dhz.gpu.stats) */
	int flushes,draws,vertexCount;

	/** A new target id */
	final int newTarget(){return ++targets;}
	/** Draws into target id of w x h from here on */
	final void use(int id,int w,int h,int flags){
		if(id==target&&w==targetW&&h==targetH&&flags==targetFlags)return;
		close();room(5);
		ops[n++]=OP_TARGET;ops[n++]=id;ops[n++]=w;ops[n++]=h;ops[n++]=flags;
		target=id;targetW=w;targetH=h;targetFlags=flags;
	}
	/** Target id is gone (its context deleted) */
	final void drop(int id){
		if(id==0)return;
		close();room(2);ops[n++]=OP_DROP;ops[n++]=id;
		if(id==target)target=0;
	}
	final void fixed(int[] f){
		if(fixedSent&&Arrays.equals(f,lastFixed))return;
		close();room(1+FIXED);ops[n++]=OP_FIXED;System.arraycopy(f,0,ops,n,FIXED);n+=FIXED;
		System.arraycopy(f,0,lastFixed,0,FIXED);fixedSent=true;
	}
	final void uniforms(int[] u){
		if(uniformsSent&&Arrays.equals(u,lastUniforms))return;
		close();room(1+UNIFORMS);ops[n++]=OP_UNIFORMS;System.arraycopy(u,0,ops,n,UNIFORMS);n+=UNIFORMS;
		System.arraycopy(u,0,lastUniforms,0,UNIFORMS);uniformsSent=true;
	}
	/** Texture id (0: none) on a unit, sampled so */
	final void bind(int unit,int id,int min,int mag,int wrapS,int wrapT,int maxLevel){
		int[] l=lastTex[unit];
		if(texSent[unit]&&l[0]==id&&(id==0||l[1]==min&&l[2]==mag&&l[3]==wrapS&&l[4]==wrapT&&l[5]==maxLevel))return;
		close();room(8);
		ops[n++]=OP_TEX;ops[n++]=unit;ops[n++]=id;ops[n++]=min;ops[n++]=mag;ops[n++]=wrapS;ops[n++]=wrapT;ops[n++]=maxLevel;
		l[0]=id;l[1]=min;l[2]=mag;l[3]=wrapS;l[4]=wrapT;l[5]=maxLevel;texSent[unit]=true;
	}
	/**
	 * Room for count more vertices of prim, after those of the draw before when it is the same kind and nothing came between:
	 * the index in {@link #ops} where the first one's floats go.
	 */
	final int vertices(int prim,int count){
		int need=count*VERTEX;
		if(drawAt<0||drawPrim!=prim||n+need>MAX){
			close();
			if(n+4+VERTEX+need>MAX&&n>0)flush();
			room(4+VERTEX+need);
			drawAt=n;ops[n++]=OP_DRAW;ops[n++]=prim;ops[n++]=0;ops[n++]=0;
			while(n%VERTEX!=0)ops[n++]=0;
			ops[drawAt+3]=n/VERTEX;drawPrim=prim;draws++;
		}else room(need);
		int at=n;n+=need;ops[drawAt+2]+=count;vertexCount+=count;
		return at;
	}
	final void clear(int mask,float r,float g,float b,float a,float depth,int stencil){
		close();room(8);
		ops[n++]=OP_CLEAR;ops[n++]=mask;ops[n++]=Float.floatToRawIntBits(r);ops[n++]=Float.floatToRawIntBits(g);ops[n++]=Float.floatToRawIntBits(b);
		ops[n++]=Float.floatToRawIntBits(a);ops[n++]=Float.floatToRawIntBits(depth);ops[n++]=stencil;
	}
	final void blit(int from,int x,int y,int w,int h,int mask){
		close();room(7);
		ops[n++]=OP_BLIT;ops[n++]=from;ops[n++]=x;ops[n++]=y;ops[n++]=w;ops[n++]=h;ops[n++]=mask;
	}
	/** Ends the open draw: whatever comes next starts its own */
	private void close(){drawAt=-1;}
	private void room(int k){
		if(n+k<=ops.length)return;
		int size=ops.length;while(size<n+k)size*=2;
		ops=Arrays.copyOf(ops,size);
	}
	/** Runs what the stream holds on the card, then deletes the textures no longer named */
	final void flush(){
		if(n>0){
			run(ops,n);flushes++;
			n=0;drawAt=-1;
		}
		if(!retired.isEmpty()){for(int id:retired)deleteTexture(id);retired.clear();}
		int g=generation();
		if(g!=gen){ // (first flush, or the card lost what it held: everything is given again)
			boolean lost=gen!=Integer.MIN_VALUE;gen=g;
			if(lost){
				System.err.println("[gpu] the graphics card's context was lost: textures and buffers given again");
				textures.clear();bytes=0;target=0;fixedSent=uniformsSent=false;Arrays.fill(texSent,false);
			}
		}
	}

	// ---- reading and writing the colour buffer (the stream runs first)

	final int[] readColor(int id,int x,int y,int w,int h,boolean flip){flush();return read(id,x,y,w,h,flip);}
	final float[] readDepthOf(int id,int x,int y,int w,int h){flush();return readDepth(id,x,y,w,h);}
	final byte[] readGWorld(int id,int w,int h,int rowBytes,boolean flip,boolean opaque){flush();return readBytes(id,w,h,rowBytes,flip,opaque);}
	final void writeColor(int id,int x,int y,int w,int h,int[] argb,boolean flip){flush();write(id,x,y,w,h,argb,flip);}

	// ================================================================== textures

	private static final class Tex {int id,version,gen,used;long bytes;}
	/** The textures on the card by the renderer's texture object, least recently used first */
	private final LinkedHashMap<Object,Tex> textures=new LinkedHashMap<Object,Tex>(64,0.75f,true);
	private final List<Integer> retired=new ArrayList<Integer>();
	private int textureIds;
	private long bytes;
	/** The card's memory the textures may take before the least recently used are let go (uploaded again when used again) */
	private static final long BUDGET=Long.getLong("hz.gpu.texturemb",384L)<<20;

	/** The card's id of {@code key}'s texture at {@code version}, or 0 when it must be given ({@link #texture}) */
	final int cached(Object key,int version){
		if(gen==Integer.MIN_VALUE)gen=generation();
		Tex t=textures.get(key);
		if(t==null||t.version!=version||t.gen!=gen)return 0;
		t.used=flushes;return t.id;
	}
	/** Textures not used for this many runs of the stream are let go (a renderer's one-off images: QuickDraw 3D's markers) */
	private static final int UNUSED=240;
	/** Gives the card {@code count} levels of {@code key}'s texture (ARGB, first row first) at {@code version}: its id */
	final int texture(Object key,int version,int[][] levels,int[] widths,int[] heights,int count){
		if(gen==Integer.MIN_VALUE)gen=generation();
		Tex t=textures.remove(key);
		if(t!=null){retired.add(t.id);bytes-=t.bytes;}
		t=new Tex();t.id=++textureIds;t.version=version;t.gen=gen;t.used=flushes;
		for(int l=0;l<count;l++){
			int w=widths[l],h=heights[l];int[] p=levels[l];
			if(p==null||w<=0||h<=0||p.length<w*h)break;
			upload(t.id,l,w,h,p);t.bytes+=4L*w*h;
		}
		textures.put(key,t);bytes+=t.bytes;
		// the least recently used let go when the card's memory is spent, and those long unused (deleted after the stream
		// that may name them has run)
		for(Iterator<Map.Entry<Object,Tex>> i=textures.entrySet().iterator();i.hasNext();){
			Map.Entry<Object,Tex> e=i.next();if(e.getKey()==key)continue;
			if(bytes<=BUDGET&&e.getValue().used>=flushes-UNUSED)break;
			retired.add(e.getValue().id);bytes-=e.getValue().bytes;i.remove();
		}
		return t.id;
	}
	/** A texture for this stream only (a glDrawPixels image): its id, deleted after the stream ran */
	final int scratch(int w,int h,int[] argb){
		int id=++textureIds;upload(id,0,w,h,argb);retired.add(id);return id;
	}
	/** {@code key}'s texture is gone (deleted by the program) */
	final void forget(Object key){
		Tex t=textures.remove(key);
		if(t!=null){retired.add(t.id);bytes-=t.bytes;}
	}
	/** The levels of a chain (each half the one before, down to 1x1) that are there and of their size: the last one's index */
	static int lastLevel(int[][] levels,int[] widths,int[] heights,int count){
		int w=widths[0],h=heights[0],last=0;
		for(int l=1;l<count;l++){
			w=Math.max(1,w>>1);h=Math.max(1,h>>1);
			if(levels[l]==null||widths[l]!=w||heights[l]!=h||levels[l].length<w*h)break;
			last=l;
			if(w==1&&h==1)break;
		}
		return last;
	}

	static int bits(float f){return Float.floatToRawIntBits(f);}
	static int bits(int i){return Float.floatToRawIntBits(i);}
}
