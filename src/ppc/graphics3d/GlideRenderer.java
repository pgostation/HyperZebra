import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The drawing engine of {@link PpcGlide}: a 3Dfx Voodoo2 as Glide 2.x programs drive it - its frame buffer (front and back
 * colour buffers, one depth buffer), the memory of its two texture units (TMUs) with the texture formats read from it, and
 * the pixel pipeline: the texture combine units (TMU1 feeding TMU0), the colour and alpha combine units, chroma key, alpha
 * test, fog (from the iterated alpha or Z, or the 64-entry table indexed by w), Z or W buffering with bias, the blending
 * factors, colour and depth masks and the clip window. Constants and layouts after glide.h of the Glide 2.x SDK.
 * <p>
 * Vertices come in GrVertex's layout as 15 floats ({@link #VERTEX}): x y z, r g b (0..255), 65535/z, a, 1/w, then s/w t/w
 * 1/w of TMU0 and TMU1, the texture coordinates running 0..256 along a texture's longer side whatever its size. Which of
 * them a TMU takes follows the hints of grHints(GR_HINT_STWHINT). Pixel (x, y) is covered when its centre
 * (x + 0.5, y + 0.5) is inside a triangle (left and top edges in, right and bottom out); its colours are taken linearly in
 * screen space, as the hardware iterated them, its texture coordinates perspective-correct. Depth values are Glide's
 * 16-bit ones over 65535: 65535/z (larger nearer) with a Z buffer, the hardware's floating-point form of w (larger farther)
 * with a W buffer. Colour buffers are ARGB ints, rows top first (with the lower-left origin, y is turned over on the way in).
 * <p>
 * With a graphics card that has Glide's pipeline ({@link Gpu3d#glide}: the desktop's) the primitives and clears go to it
 * (the section at the end) and the buffers here are what was last read back; the Java rasterizer is the same pipeline, for
 * machines without one, and what the card is checked against.
 */
final class GlideRenderer {
	// ---- Glide's numbers
	static final int CMP_NEVER=0,CMP_LESS=1,CMP_EQUAL=2,CMP_LEQUAL=3,CMP_GREATER=4,CMP_NOTEQUAL=5,CMP_GEQUAL=6,CMP_ALWAYS=7;
	static final int FUNCTION_ZERO=0,FUNCTION_LOCAL=1,FUNCTION_LOCAL_ALPHA=2,FUNCTION_SCALE_OTHER=3,FUNCTION_SCALE_OTHER_ADD_LOCAL=4,
		FUNCTION_SCALE_OTHER_ADD_LOCAL_ALPHA=5,FUNCTION_SCALE_OTHER_MINUS_LOCAL=6,FUNCTION_BLEND=7,FUNCTION_SCALE_OTHER_MINUS_LOCAL_ADD_LOCAL_ALPHA=8,
		FUNCTION_BLEND_LOCAL=9,FUNCTION_SCALE_MINUS_LOCAL_ADD_LOCAL_ALPHA=0x10;
	/** Combine factors: bit 3 is "one minus"; in a texture combine unit 4 is the detail factor and 5 the LOD fraction */
	static final int FACTOR_ZERO=0,FACTOR_LOCAL=1,FACTOR_OTHER_ALPHA=2,FACTOR_LOCAL_ALPHA=3,FACTOR_TEXTURE_ALPHA=4,FACTOR_TEXTURE_RGB=5,
		FACTOR_DETAIL=4,FACTOR_LOD_FRACTION=5,FACTOR_ONE=8,FACTOR_ONE_MINUS_LOCAL=9,FACTOR_ONE_MINUS_OTHER_ALPHA=10,FACTOR_ONE_MINUS_LOCAL_ALPHA=11,
		FACTOR_ONE_MINUS_TEXTURE_ALPHA=12,FACTOR_ONE_MINUS_DETAIL=12,FACTOR_ONE_MINUS_LOD_FRACTION=13;
	static final int LOCAL_ITERATED=0,LOCAL_CONSTANT=1,LOCAL_DEPTH=2;
	static final int OTHER_ITERATED=0,OTHER_TEXTURE=1,OTHER_CONSTANT=2;
	/** Blend factors (2 and 6 are the destination's colour as a source factor, the source's as a destination factor) */
	static final int BLEND_ZERO=0,BLEND_SRC_ALPHA=1,BLEND_SRC_COLOR=2,BLEND_DST_COLOR=2,BLEND_DST_ALPHA=3,BLEND_ONE=4,BLEND_ONE_MINUS_SRC_ALPHA=5,
		BLEND_ONE_MINUS_SRC_COLOR=6,BLEND_ONE_MINUS_DST_COLOR=6,BLEND_ONE_MINUS_DST_ALPHA=7,BLEND_ALPHA_SATURATE=15,BLEND_PREFOG_COLOR=15;
	static final int DEPTH_DISABLE=0,DEPTH_ZBUFFER=1,DEPTH_WBUFFER=2,DEPTH_ZBUFFER_COMPARE_TO_BIAS=3,DEPTH_WBUFFER_COMPARE_TO_BIAS=4;
	static final int FOG_DISABLE=0,FOG_WITH_ITERATED_ALPHA=1,FOG_WITH_TABLE=2,FOG_WITH_ITERATED_Z=3,FOG_MULT2=0x100,FOG_ADD2=0x200;
	static final int CULL_DISABLE=0,CULL_NEGATIVE=1,CULL_POSITIVE=2;
	static final int BUFFER_FRONT=0,BUFFER_BACK=1,BUFFER_AUX=2;
	static final int STW_W_DIFF_TMU0=2,STW_ST_DIFF_TMU1=16,STW_W_DIFF_TMU1=8;
	static final int MIPMAP_DISABLE=0,MIPMAP_NEAREST=1,MIPMAP_NEAREST_DITHER=2;
	/** grTexDownloadMipMap's and grTexSource's evenOdd: the levels a TMU holds */
	static final int EVEN=1,ODD=2,BOTH=3;
	static final int TEXFMT_RGB_332=0,TEXFMT_YIQ_422=1,TEXFMT_ALPHA_8=2,TEXFMT_INTENSITY_8=3,TEXFMT_ALPHA_INTENSITY_44=4,TEXFMT_P_8=5,
		TEXFMT_ARGB_8332=8,TEXFMT_AYIQ_8422=9,TEXFMT_RGB_565=10,TEXFMT_ARGB_1555=11,TEXFMT_ARGB_4444=12,TEXFMT_ALPHA_INTENSITY_88=13,TEXFMT_AP_88=14;

	/** Floats of a GrVertex (Glide 2.x with two TMUs) and where its fields are */
	static final int VERTEX=15;
	static final int V_X=0,V_Y=1,V_Z=2,V_R=3,V_G=4,V_B=5,V_OOZ=6,V_A=7,V_OOW=8,V_SOW0=9,V_TOW0=10,V_OOW0=11,V_SOW1=12,V_TOW1=13,V_OOW1=14;

	/** A colour or alpha combine unit's setting as one int (as the card's shader takes it) */
	static int combineWord(int function,int factor,int local,int other,boolean invert){
		return function&31|(factor&15)<<5|(local&3)<<9|(other&3)<<11|(invert?1<<13:0);
	}
	/** A texture combine unit's setting as one int */
	static int texCombineWord(int rgbFunction,int rgbFactor,int alphaFunction,int alphaFactor,boolean rgbInvert,boolean alphaInvert){
		return rgbFunction&31|(rgbFactor&15)<<5|(alphaFunction&31)<<9|(alphaFactor&15)<<14|(rgbInvert?1<<18:0)|(alphaInvert?1<<19:0);
	}

	final int width,height;
	/** The colour buffers (ARGB, rows top first) */
	final int[] front,back;
	/** The depth buffer: Glide's 16-bit values over 65535 */
	final float[] depth;

	// ---- the state
	int colorCombine=combineWord(FUNCTION_SCALE_OTHER,FACTOR_ONE,LOCAL_ITERATED,OTHER_ITERATED,false),alphaCombine=colorCombine;
	/** grConstantColorValue as ARGB, the fog colour and chroma key as RGB */
	int constantColor,fogColor,chromaKey;
	boolean chromakey;
	int alphaFunction=CMP_ALWAYS,alphaReference;
	int fogMode;
	/** The fog table: 64 entries 0..255 for w at {@link #fogTableW} */
	final int[] fogTable=new int[64];
	int depthMode,depthFunction=CMP_LESS,depthBias;boolean depthMask;
	int rgbSrc=BLEND_ONE,rgbDst=BLEND_ZERO,alphaSrc=BLEND_ONE,alphaDst=BLEND_ZERO;
	boolean rgbMask=true,alphaMask;
	int cullMode;
	/** The clip window in rows top first (left, top inclusive; right, bottom exclusive) */
	int clipLeft,clipTop,clipRight,clipBottom;
	/** Whether y runs up from the bottom row (GR_ORIGIN_LOWER_LEFT) */
	boolean lowerLeft;
	int renderBuffer=BUFFER_BACK;
	int stwHints;
	final Tmu[] tmus={new Tmu(),new Tmu()};
	/** Triangles given and drawn (grTriStats) */
	int trianglesIn,trianglesOut;

	GlideRenderer(int width,int height,boolean lowerLeft,Gpu3d card){
		this.width=Math.max(1,width);this.height=Math.max(1,height);this.lowerLeft=lowerLeft;
		front=new int[this.width*this.height];back=new int[this.width*this.height];depth=new float[this.width*this.height];
		Arrays.fill(depth,1);
		clipRight=this.width;clipBottom=this.height;
		gpu=card!=null&&card.glide()?card:null;
	}

	/** The state grGlideGetState keeps (grGlideSetState puts it back): every setting, not the buffers or texture memory */
	private static final class State {
		int[] ints;int[] fog;Texture[] sources=new Texture[2];int[][] tmuInts=new int[2][];float[] lodBias=new float[2];
	}
	Object state(){
		State s=new State();
		s.ints=new int[]{colorCombine,alphaCombine,constantColor,fogColor,chromaKey,chromakey?1:0,alphaFunction,alphaReference,fogMode,
			depthMode,depthFunction,depthBias,depthMask?1:0,rgbSrc,rgbDst,alphaSrc,alphaDst,rgbMask?1:0,alphaMask?1:0,cullMode,
			clipLeft,clipTop,clipRight,clipBottom,stwHints,lowerLeft?1:0};
		s.fog=fogTable.clone();
		for(int k=0;k<2;k++){Tmu t=tmus[k];
			s.tmuInts[k]=new int[]{t.combine,t.minLinear?1:0,t.magLinear?1:0,t.clampS?1:0,t.clampT?1:0,t.lodBlend?1:0,t.mipmapMode,t.nccTable};
			s.lodBias[k]=t.lodBias;s.sources[k]=t.source;}
		return s;
	}
	void state(Object o){
		State s=(State)o;int[] v=s.ints;int i=0;
		colorCombine=v[i++];alphaCombine=v[i++];constantColor=v[i++];fogColor=v[i++];chromaKey=v[i++];chromakey=v[i++]!=0;alphaFunction=v[i++];
		alphaReference=v[i++];fogMode=v[i++];depthMode=v[i++];depthFunction=v[i++];depthBias=v[i++];depthMask=v[i++]!=0;rgbSrc=v[i++];rgbDst=v[i++];
		alphaSrc=v[i++];alphaDst=v[i++];rgbMask=v[i++]!=0;alphaMask=v[i++]!=0;cullMode=v[i++];clipLeft=v[i++];clipTop=v[i++];clipRight=v[i++];
		clipBottom=v[i++];stwHints=v[i++];lowerLeft=v[i++]!=0;
		System.arraycopy(s.fog,0,fogTable,0,64);
		for(int k=0;k<2;k++){Tmu t=tmus[k];int[] u=s.tmuInts[k];
			t.combine=u[0];t.minLinear=u[1]!=0;t.magLinear=u[2]!=0;t.clampS=u[3]!=0;t.clampT=u[4]!=0;t.lodBlend=u[5]!=0;t.mipmapMode=u[6];t.nccTable=u[7];
			t.lodBias=s.lodBias[k];t.source=s.sources[k];}
	}

	/** grClipWindow: x minx..maxx-1, y miny..maxy-1 in the program's coordinates */
	void clipWindow(int minx,int miny,int maxx,int maxy){
		clipLeft=clamp(minx,0,width);clipRight=clamp(maxx,clipLeft,width);
		int t=lowerLeft?height-maxy:miny,b=lowerLeft?height-miny:maxy;
		clipTop=clamp(t,0,height);clipBottom=clamp(b,clipTop,height);
	}
	private static int clamp(int v,int lo,int hi){return v<lo?lo:v>hi?hi:v;}
	private static float clamp01(float v){return v<=0?0:v>=1?1:v;}

	// ================================================================== texture memory

	/** One texture unit: its memory, palette and NCC tables, how it samples and combines, the texture it reads */
	static final class Tmu {
		/** Bytes of a Voodoo2 TMU's memory */
		static final int MEMORY=4<<20,PAGE=12;
		final byte[] memory=new byte[MEMORY];
		/** The download count when each 4 KB page was last written, and the count */
		final int[] pages=new int[MEMORY>>>PAGE];
		int downloads;
		/** The palette (RGB) and the NCC tables (16 Y, 4 x 3 I, 4 x 3 Q) of the P and YIQ formats; which NCC table is used */
		final int[] palette=new int[256];
		final int[][] ncc={new int[40],new int[40]};
		int paletteVersion,nccVersion,nccTable;
		int combine=texCombineWord(FUNCTION_LOCAL,FACTOR_ZERO,FUNCTION_LOCAL,FACTOR_ZERO,false,false);
		boolean minLinear,magLinear,clampS,clampT,lodBlend;
		int mipmapMode;
		float lodBias;
		/** The texture grTexSource named (null: none yet) */
		Texture source;
		final LinkedHashMap<Long,Texture> cache=new LinkedHashMap<Long,Texture>(64,0.75f,true);
		long cachedBytes;
	}
	/** A texture of a TMU's memory as it was last read: its levels as ARGB, rows first row (t = 0) first */
	static final class Texture {
		final int start,evenOdd,small,large,aspect,format,bytes;
		int[][] levels;int[] widths,heights;int count;
		/** 1 / the span of s and of t over the texture (256 along its longer side) */
		final float sScale,tScale;
		/** The TMU's download count when it was read, and when it was last checked; the table version it was read with */
		int downloads=-1,checked=-1,tableVersion=-1;
		/** Counts the readings (the graphics card's copy is made again) */
		int version;
		Texture(int start,int evenOdd,int small,int large,int aspect,int format){
			this.start=start;this.evenOdd=evenOdd;this.small=small;this.large=large;this.aspect=aspect;this.format=format;
			bytes=memRequired(small,large,aspect,format,evenOdd);
			sScale=1f/(aspect<=3?256:256>>(aspect-3));tScale=1f/(aspect>=3?256:256>>(3-aspect));
		}
	}

	static int levelWidth(int lod,int aspect){int d=256>>lod;return aspect<=3?d:Math.max(1,d>>(aspect-3));}
	static int levelHeight(int lod,int aspect){int d=256>>lod;return aspect>=3?d:Math.max(1,d>>(3-aspect));}
	static int texelBytes(int format){return format>=TEXFMT_ARGB_8332?2:1;}
	static boolean kept(int lod,int evenOdd){return (evenOdd&((lod&1)==0?EVEN:ODD))!=0;}
	private static int levelBytes(int lod,int aspect,int format){return levelWidth(lod,aspect)*levelHeight(lod,aspect)*texelBytes(format);}
	/** grTexTextureMemRequired: the bytes levels large..small take (those evenOdd keeps), in 8-byte units */
	static int memRequired(int small,int large,int aspect,int format,int evenOdd){
		small=lod(small);large=lod(large);aspect=aspect(aspect);format&=15;
		int n=0;for(int l=large;l<=small;l++)if(kept(l,evenOdd))n+=levelBytes(l,aspect,format);
		return n+7&~7;
	}
	/** Where level lod of a texture whose largest level is large lies from the texture's start */
	static int levelOffset(int lod,int large,int aspect,int format,int evenOdd){
		int n=0;for(int l=large;l<lod;l++)if(kept(l,evenOdd))n+=levelBytes(l,aspect,format);
		return n;
	}
	/** Puts the values given into Glide's ranges: LODs 0..8 (small no larger than large), aspects 0..6 */
	private static int lod(int v){return v<0?0:v>8?8:v;}
	private static int aspect(int v){return v<0?0:v>6?6:v;}

	/**
	 * grTexDownloadMipMapLevel(Partial): rows first..last of level lod (of a texture at start whose largest level is large)
	 * from data at offset (the level's texels from row first on)
	 */
	void download(int tmu,int start,int lod,int large,int aspect,int format,int evenOdd,byte[] data,int offset,int first,int last){
		Tmu t=tmus[tmu&1];
		lod=lod(lod);large=lod(large);aspect=aspect(aspect);format&=15;
		if(!kept(lod,evenOdd))return;
		int row=levelWidth(lod,aspect)*texelBytes(format),h=levelHeight(lod,aspect);
		first=Math.max(0,first);last=Math.min(h-1,last);
		if(last<first)return;
		int at=start+levelOffset(lod,large,aspect,format,evenOdd)+first*row,n=Math.min((last-first+1)*row,data.length-offset);
		if(at<0||at>=Tmu.MEMORY||n<=0)return;
		n=Math.min(n,Tmu.MEMORY-at);
		System.arraycopy(data,offset,t.memory,at,n);
		t.downloads++;
		for(int p=at>>>Tmu.PAGE,e=(at+n-1)>>>Tmu.PAGE;p<=e;p++)t.pages[p]=t.downloads;
	}
	/** grTexDownloadTable(GR_TEXTABLE_PALETTE): entries first..last (0x00RRGGBB) */
	void palette(int tmu,int[] entries,int first,int last){
		Tmu t=tmus[tmu&1];
		for(int i=Math.max(0,first);i<=Math.min(255,last);i++)t.palette[i]=entries[i]&0xffffff;
		t.paletteVersion++;
	}
	/** grTexDownloadTable(GR_TEXTABLE_NCC0 / NCC1): a GuNccTable's 16 Y, 4 x 3 I and 4 x 3 Q values */
	void nccTable(int tmu,int which,int[] values){
		Tmu t=tmus[tmu&1];System.arraycopy(values,0,t.ncc[which&1],0,40);t.nccVersion++;
	}
	/** grTexSource: the texture TMU tmu reads from now on */
	void source(int tmu,int start,int evenOdd,int small,int large,int aspect,int format){
		Tmu t=tmus[tmu&1];
		large=lod(large);small=Math.max(large,lod(small));aspect=aspect(aspect);format&=15;evenOdd&=3;if(evenOdd==0)evenOdd=BOTH;
		long key=(start&0xffffffffL)|(long)format<<32|(long)large<<36|(long)small<<40|(long)aspect<<44|(long)evenOdd<<48;
		Texture x=t.cache.get(key);
		if(x==null){x=new Texture(start,evenOdd,small,large,aspect,format);t.cache.put(key,x);}
		t.source=x;
	}
	/** Decoded textures kept a TMU (made again from its memory when used again) */
	private static final long CACHE_BYTES=48L<<20;
	private static boolean usesPalette(int format){return format==TEXFMT_P_8||format==TEXFMT_AP_88;}
	private static boolean usesNcc(int format){return format==TEXFMT_YIQ_422||format==TEXFMT_AYIQ_8422;}
	/** A TMU's texture as its memory holds it now (read again when downloads into its range or a new table changed it) */
	Texture current(int tmu){
		Tmu t=tmus[tmu&1];Texture x=t.source;
		if(x==null)return null;
		int table=usesPalette(x.format)?t.paletteVersion:usesNcc(x.format)?t.nccVersion<<1|t.nccTable:0;
		if(x.checked==t.downloads&&x.tableVersion==table&&x.levels!=null)return x;
		boolean stale=x.levels==null||x.tableVersion!=table;
		if(!stale){
			int s=Math.max(0,x.start),e=Math.min(Tmu.MEMORY,x.start+x.bytes);
			for(int p=s>>>Tmu.PAGE;p<=(e-1)>>>Tmu.PAGE&&p<t.pages.length;p++)if(t.pages[p]>x.downloads){stale=true;break;}
		}
		x.checked=t.downloads;
		if(stale){
			boolean had=x.levels!=null;
			read(t,x);x.downloads=t.downloads;x.tableVersion=table;x.version++;
			if(!had){
				t.cachedBytes+=decodedBytes(x);
				for(Iterator<Map.Entry<Long,Texture>> i=t.cache.entrySet().iterator();i.hasNext()&&t.cachedBytes>CACHE_BYTES;){
					Texture o=i.next().getValue();if(o==x||o==t.source)continue;
					if(o.levels!=null)t.cachedBytes-=decodedBytes(o);
					i.remove();
				}
			}
		}
		return x;
	}
	private static long decodedBytes(Texture x){return 4L*x.bytes/texelBytes(x.format);}
	/** Reads a texture's levels out of the TMU's memory (one level when the TMU holds only the even or the odd ones) */
	private static void read(Tmu t,Texture x){
		int count=x.evenOdd==BOTH?x.small-x.large+1:1;
		int first=x.large;
		if(x.evenOdd!=BOTH)while(first<x.small&&!kept(first,x.evenOdd))first++;
		x.levels=new int[count][];x.widths=new int[count];x.heights=new int[count];x.count=count;
		int[] ncc=t.ncc[t.nccTable&1];int bpp=texelBytes(x.format);byte[] m=t.memory;
		for(int k=0;k<count;k++){
			int lod=first+k,w=levelWidth(lod,x.aspect),h=levelHeight(lod,x.aspect);
			int at=x.start+levelOffset(lod,x.large,x.aspect,x.format,x.evenOdd);
			int[] p=new int[w*h];
			for(int i=0;i<w*h;i++,at+=bpp){
				int v;
				if(at<0||at+bpp>m.length)v=0;
				else v=bpp==2?(m[at]&0xff)<<8|m[at+1]&0xff:m[at]&0xff; // (16-bit texels as the PowerPC wrote them)
				p[i]=texel(x.format,v,t.palette,ncc);
			}
			x.levels[k]=p;x.widths[k]=w;x.heights[k]=h;
		}
	}
	private static int ex5(int v){return v<<3|v>>>2;}
	private static int ex6(int v){return v<<2|v>>>4;}
	private static int ex3(int v){return v<<5|v<<2|v>>>1;}
	private static int ex4(int v){return v*17;}
	private static int rgb332(int v){return ex3(v>>>5&7)<<16|ex3(v>>>2&7)<<8|(v&3)*0x55;}
	private static int yiq(int v,int[] n){
		int y=n[v>>>4&15],i=16+(v>>>2&3)*3,q=28+(v&3)*3;
		return clamp(y+n[i]+n[q],0,255)<<16|clamp(y+n[i+1]+n[q+1],0,255)<<8|clamp(y+n[i+2]+n[q+2],0,255);
	}
	/** A texel's value (8 or 16 bits) in a format as ARGB */
	static int texel(int format,int v,int[] palette,int[] ncc){
		switch(format){
			case TEXFMT_RGB_332:return 0xff000000|rgb332(v);
			case TEXFMT_YIQ_422:return 0xff000000|yiq(v,ncc);
			case TEXFMT_ALPHA_8:return v*0x01010101;
			case TEXFMT_INTENSITY_8:return 0xff000000|v*0x010101;
			case TEXFMT_ALPHA_INTENSITY_44:return ex4(v>>>4)<<24|ex4(v&15)*0x010101;
			case TEXFMT_P_8:return 0xff000000|palette[v&255];
			case TEXFMT_ARGB_8332:return (v>>>8)<<24|rgb332(v&255);
			case TEXFMT_AYIQ_8422:return (v>>>8)<<24|yiq(v&255,ncc);
			case TEXFMT_RGB_565:return 0xff000000|ex5(v>>>11)<<16|ex6(v>>>5&63)<<8|ex5(v&31);
			case TEXFMT_ARGB_1555:return ((v&0x8000)!=0?0xff000000:0)|ex5(v>>>10&31)<<16|ex5(v>>>5&31)<<8|ex5(v&31);
			case TEXFMT_ARGB_4444:return ex4(v>>>12)<<24|ex4(v>>>8&15)<<16|ex4(v>>>4&15)<<8|ex4(v&15);
			case TEXFMT_ALPHA_INTENSITY_88:return (v>>>8)<<24|(v&255)*0x010101;
			case TEXFMT_AP_88:return (v>>>8)<<24|palette[v&255];
			default:return 0;
		}
	}

	// ================================================================== drawing

	/**
	 * A vertex's x or y as the card takes it: 12.4 fixed point, whatever lies above dropped. Programs add a large constant
	 * (3 * 2^18, the "snapping" glide.h's users were told of) so that the float holds the position in 1/16 pixels; the card
	 * sees the position. Kept as given when it fits (here the range wraps at +-2048, as screens are narrower).
	 */
	static float snap(float v){
		if(v>-2048&&v<2048)return v;
		if(v!=v||Float.isInfinite(v))return v;
		long f=(long)Math.floor(v*16.0)&0xffff;
		return (f>=0x8000?f-0x10000:f)/16f;
	}

	/** Floats of a vertex made ready for drawing: x y (rows top first) 65535/z 1/w, r g b a (0..1), s t q of TMU0 and TMU1 (s and t over the texture's span) */
	private static final int P=14;
	private final float[] pv=new float[4*P];
	/** The current draw's textures and whether it reads them (the colour or alpha combine takes the texture; TMU0 takes TMU1's) */
	private Texture t0,t1;
	private boolean useTex,useTmu1;

	/** Works out what the next primitive reads */
	private void begin(){
		if(renderBuffer==BUFFER_FRONT)frontDrawn=true;
		int cc=colorCombine,ac=alphaCombine;
		useTex=(cc>>>11&3)==OTHER_TEXTURE||(ac>>>11&3)==OTHER_TEXTURE||texFactor(cc>>>5&7)||texFactor(ac>>>5&7);
		t0=useTex?current(0):null;
		useTmu1=useTex&&takesOther(tmus[0].combine);
		t1=useTmu1?current(1):null;
	}
	private static boolean texFactor(int base){return base==4||base==5;}
	/** Whether a texture combine unit's setting takes the unit upstream's output */
	private static boolean takesOther(int w){
		int rf=w&31,af=w>>>9&31,rb=w>>>5&7,ab=w>>>14&7;
		return rf>=3&&rf<=8||af>=3&&af<=8||rb==2||ab==2;
	}
	/** Vertex o of v (GrVertex layout) made ready at p[at] */
	private void prepare(float[] v,int o,float[] p,int at){
		p[at]=v[o];p[at+1]=lowerLeft?height-v[o+V_Y]:v[o+V_Y];p[at+2]=v[o+V_OOZ];p[at+3]=v[o+V_OOW];
		p[at+4]=v[o+V_R]*(1/255f);p[at+5]=v[o+V_G]*(1/255f);p[at+6]=v[o+V_B]*(1/255f);p[at+7]=v[o+V_A]*(1/255f);
		int h=stwHints;
		float q0=(h&STW_W_DIFF_TMU0)!=0?v[o+V_OOW0]:v[o+V_OOW];
		float s1=(h&STW_ST_DIFF_TMU1)!=0?v[o+V_SOW1]:v[o+V_SOW0],u1=(h&STW_ST_DIFF_TMU1)!=0?v[o+V_TOW1]:v[o+V_TOW0];
		float q1=(h&STW_W_DIFF_TMU1)!=0?v[o+V_OOW1]:q0;
		float ss0=t0!=null?t0.sScale:1/256f,ts0=t0!=null?t0.tScale:1/256f,ss1=t1!=null?t1.sScale:1/256f,ts1=t1!=null?t1.tScale:1/256f;
		p[at+8]=v[o+V_SOW0]*ss0;p[at+9]=v[o+V_TOW0]*ts0;p[at+10]=q0;
		p[at+11]=s1*ss1;p[at+12]=u1*ts1;p[at+13]=q1;
	}

	/** grDrawTriangle: vertices at offsets a, b, c of v (GrVertex layout); culled by its winding as given */
	void triangle(float[] v,int a,int b,int c){
		trianglesIn++;
		float area=(v[b]-v[a])*(v[c+1]-v[a+1])-(v[c]-v[a])*(v[b+1]-v[a+1]);
		if(area==0||area!=area)return;
		if(cullMode==CULL_NEGATIVE&&area<0||cullMode==CULL_POSITIVE&&area>0)return;
		trianglesOut++;
		begin();
		prepare(v,a,pv,0);prepare(v,b,pv,P);prepare(v,c,pv,2*P);
		if(gpu!=null){gpuTriangle();return;}
		raster(0,P,2*P);
	}
	/** grDrawPoint: the pixel the vertex is in */
	void point(float[] v,int o){
		begin();prepare(v,o,pv,0);
		int x=floor(pv[0]),y=floor(pv[1]);
		if(gpu!=null){gpuState();gpuPixel(x,y,pv,0,0);gpuDrawn();return;}
		pixel(x,y,pv,0,0);
	}
	/** grDrawLine: the pixels a line one pixel wide steps through */
	void line(float[] v,int a,int b){
		begin();prepare(v,a,pv,0);prepare(v,b,pv,P);
		float dx=pv[P]-pv[0],dy=pv[P+1]-pv[1];
		int steps=(int)Math.ceil(Math.max(Math.abs(dx),Math.abs(dy)));
		if(gpu!=null)gpuState();
		for(int s=0;s<=steps;s++){
			float f=steps==0?0:(float)s/steps;
			for(int k=0;k<P;k++)pv[3*P+k]=pv[k]+(pv[P+k]-pv[k])*f;
			int x=floor(pv[3*P]),y=floor(pv[3*P+1]);
			if(gpu!=null)gpuPixel(x,y,pv,3*P,0);else pixel(x,y,pv,3*P,0);
		}
		if(gpu!=null)gpuDrawn();
	}
	private static int floor(float v){int i=(int)v;return v<i?i-1:i;}

	/** grBufferClear: the clip window of the render buffer to colour (ARGB) and the depth buffer to depth (16 bits), as the masks let through */
	void clear(int argb,int depth16){
		boolean depthToo=depthMask&&depthMode!=DEPTH_DISABLE;
		if(!rgbMask&&!alphaMask&&!depthToo)return;
		if(clipRight<=clipLeft||clipBottom<=clipTop)return;
		float d=(depth16&0xffff)/65535f;
		if(renderBuffer==BUFFER_FRONT)frontDrawn=true;
		if(gpu!=null){gpuClear(argb,d,depthToo);return;}
		int[] c=drawBuffer();
		int keep=(rgbMask?0:0xffffff)|(alphaMask?0:0xff000000);
		for(int y=clipTop;y<clipBottom;y++){
			int i=y*width+clipLeft,e=y*width+clipRight;
			if(keep==0)Arrays.fill(c,i,e,argb);else for(;i<e;i++)c[i]=c[i]&keep|argb&~keep;
			if(depthToo)Arrays.fill(depth,y*width+clipLeft,e,d);
		}
	}
	private int[] drawBuffer(){return renderBuffer==BUFFER_FRONT?front:back;}

	/** grRenderBuffer: drawing goes to the front or back buffer from now on */
	void renderBuffer(int buffer){
		buffer=buffer==BUFFER_FRONT?BUFFER_FRONT:BUFFER_BACK;
		if(buffer==renderBuffer)return;
		if(gpu!=null)gpuRenderBuffer(buffer);
		renderBuffer=buffer;
	}
	/** Whether the front buffer was drawn into since it was last shown (the program shows it at its next pause) */
	boolean frontDrawn;
	/** grBufferSwap: the back buffer becomes what is shown (front keeps a copy of it) */
	void swap(){
		if(gpu!=null&&backTarget!=0){int[] p=gpu.readColor(backTarget(),0,0,width,height,false);System.arraycopy(p,0,front,0,Math.min(p.length,front.length));return;}
		System.arraycopy(back,0,front,0,back.length);
	}
	/** A colour buffer as it is now, for reading and writing (the linear frame buffer); {@link #colorChanged} after writing */
	int[] color(int buffer){
		if(buffer==BUFFER_FRONT){if(gpu!=null&&renderBuffer==BUFFER_FRONT)gpuReadFront();return front;}
		if(gpu!=null&&backDrawn){int[] p=gpu.readColor(backTarget(),0,0,width,height,false);System.arraycopy(p,0,back,0,Math.min(p.length,back.length));backDrawn=false;}
		return back;
	}
	/** The program wrote into a colour buffer it had from {@link #color} */
	void colorChanged(int buffer){
		if(buffer==BUFFER_FRONT){frontDrawn=true;if(gpu!=null&&frontTarget!=0)gpu.writeColor(frontTarget,0,0,width,height,front,false);return;}
		if(gpu!=null){gpu.writeColor(backTarget(),0,0,width,height,back,false);backDrawn=false;}
	}
	/** The depth buffer as it is now */
	float[] depthBuffer(){
		if(gpu!=null&&backTarget!=0){float[] d=gpu.readDepthOf(backTarget,0,0,width,height);System.arraycopy(d,0,depth,0,Math.min(d.length,depth.length));}
		return depth;
	}
	/** The program wrote into the depth buffer it had from {@link #depthBuffer} (the graphics card's is not written) */
	void depthChanged(){}

	// ---- the rasterizer

	private float px0,py0;
	/** The attributes' values at (px0, py0) and their steps along x and y: 65535/z 1/w r g b a s0 t0 q0 s1 t1 q1 */
	private final float[] pa=new float[12],pdx=new float[12],pdy=new float[12];
	private void raster(int a,int b,int c){
		float[] v=pv;
		float x0=v[a],y0=v[a+1],x1=v[b],y1=v[b+1],x2=v[c],y2=v[c+1];
		float area=(x1-x0)*(y2-y0)-(x2-x0)*(y1-y0);
		float inv=1/area;px0=x0;py0=y0;
		for(int k=0;k<12;k++){
			float a0=v[a+2+k],d1=v[b+2+k]-a0,d2=v[c+2+k]-a0;
			pa[k]=a0;pdx[k]=(d1*(y2-y0)-d2*(y1-y0))*inv;pdy[k]=(d2*(x1-x0)-d1*(x2-x0))*inv;
		}
		// rows whose centres lie in [top, bottom), spans whose centres lie in [left, right)
		if(v[b+1]<v[a+1]){int t=a;a=b;b=t;}
		if(v[c+1]<v[b+1]){int t=b;b=c;c=t;}
		if(v[b+1]<v[a+1]){int t=a;a=b;b=t;}
		float xa=v[a],ya=v[a+1],xb=v[b],yb=v[b+1],xc=v[c],yc=v[c+1];
		if(!(yc>ya))return;
		int yStart=Math.max(clipTop,(int)Math.ceil(ya-0.5f)),yEnd=Math.min(clipBottom,(int)Math.ceil(yc-0.5f));
		float longSlope=(xc-xa)/(yc-ya),upperSlope=yb>ya?(xb-xa)/(yb-ya):0,lowerSlope=yc>yb?(xc-xb)/(yc-yb):0;
		for(int y=yStart;y<yEnd;y++){
			float cy=y+0.5f;
			float xl=xa+(cy-ya)*longSlope,xs=cy<yb?xa+(cy-ya)*upperSlope:xb+(cy-yb)*lowerSlope;
			if(xs<xl){float t=xs;xs=xl;xl=t;}
			int sx0=Math.max(clipLeft,(int)Math.ceil(xl-0.5f)),sx1=Math.min(clipRight,(int)Math.ceil(xs-0.5f));
			for(int x=sx0;x<sx1;x++){
				float fx=x+0.5f-px0,fy=cy-py0;
				for(int k=0;k<12;k++)at[k]=pa[k]+pdx[k]*fx+pdy[k]*fy;
				fragment(y*width+x,true);
			}
		}
	}
	private final float[] at=new float[12];
	/** One pixel of a point or line: the attributes of the made-ready vertex at p[o] */
	private void pixel(int x,int y,float[] p,int o,int unused){
		if(x<clipLeft||x>=clipRight||y<clipTop||y>=clipBottom)return;
		for(int k=0;k<12;k++)at[k]=p[o+2+k];
		fragment(y*width+x,false);
	}

	// ---- one pixel through the pipeline (the card's shader does the same: WgpuGpu3d, pipe 2)

	private final float[] it=new float[4],tl0=new float[4],tl1=new float[4],out1=new float[4],tex=new float[4],cst=new float[4],WHITE={1,1,1,1},ZERO={0,0,0,0};
	/** The pixel at index i with the attributes in {@link #at}; slopes: whether its texture level comes from the triangle's planes */
	private void fragment(int i,boolean slopes){
		float ooz=at[0],q=at[1];
		it[0]=clamp01(at[2]);it[1]=clamp01(at[3]);it[2]=clamp01(at[4]);it[3]=clamp01(at[5]);
		if(useTex){
			if(useTmu1){
				if(t1!=null)sample(tmus[1],t1,at[9],at[10],at[11],slopes?9:-1,tl1);else System.arraycopy(WHITE,0,tl1,0,4);
				tmuCombine(tmus[1].combine,tl1,ZERO,out1);
			}
			if(t0!=null)sample(tmus[0],t0,at[6],at[7],at[8],slopes?6:-1,tl0);else System.arraycopy(WHITE,0,tl0,0,4);
			tmuCombine(tmus[0].combine,tl0,useTmu1?out1:ZERO,tex);
		}
		int cc=constantColor;
		cst[0]=(cc>>>16&255)/255f;cst[1]=(cc>>>8&255)/255f;cst[2]=(cc&255)/255f;cst[3]=(cc>>>24)/255f;
		float zAlpha=clamp01(ooz/65535f);
		int c=colorCombine,a=alphaCombine;
		float[] cl=(c>>>9&3)==LOCAL_CONSTANT?cst:it;
		int co=c>>>11&3;float[] cOther=co==OTHER_TEXTURE?tex:co==OTHER_CONSTANT?cst:it;
		int al=a>>>9&3,ao=a>>>11&3;
		float aLocal=al==LOCAL_CONSTANT?cst[3]:al==LOCAL_DEPTH?zAlpha:it[3];
		float aOther=ao==OTHER_TEXTURE?tex[3]:ao==OTHER_CONSTANT?cst[3]:it[3];
		if(chromakey&&(int)(cOther[0]*255+0.5f)==(chromaKey>>>16&255)&&(int)(cOther[1]*255+0.5f)==(chromaKey>>>8&255)&&(int)(cOther[2]*255+0.5f)==(chromaKey&255))return;
		int cf=c&31,cfac=c>>>5&15;boolean ci=(c>>>13&1)!=0;
		float r=combine(cf,cfac,ci,cl[0],cOther[0],aLocal,aOther,tex[3],tex[0]);
		float g=combine(cf,cfac,ci,cl[1],cOther[1],aLocal,aOther,tex[3],tex[1]);
		float b=combine(cf,cfac,ci,cl[2],cOther[2],aLocal,aOther,tex[3],tex[2]);
		float alpha=combine(a&31,a>>>5&15,(a>>>13&1)!=0,aLocal,aOther,aLocal,aOther,tex[3],tex[3]);
		if(alphaFunction!=CMP_ALWAYS&&!compare(alphaFunction,(int)(alpha*255+0.5f),alphaReference))return;
		int fm=fogMode&0xff;
		if(fm!=FOG_DISABLE){
			float f=fm==FOG_WITH_ITERATED_ALPHA?it[3]:fm==FOG_WITH_TABLE?fogTable(q):zAlpha;
			boolean mult=(fogMode&FOG_MULT2)!=0,add=(fogMode&FOG_ADD2)!=0;
			float fr=add?0:(fogColor>>>16&255)/255f,fg=add?0:(fogColor>>>8&255)/255f,fb=add?0:(fogColor&255)/255f;
			if(mult){r=f*fr;g=f*fg;b=f*fb;}
			else{r+=f*(fr-r);g+=f*(fg-g);b+=f*(fb-b);}
		}
		float d=0;
		if(depthMode!=DEPTH_DISABLE){
			d=clamp01(depthValue(depthMode,ooz,q)+depthBias/65535f);
			if(!compareDepth(depthFunction,d,depth[i]))return;
		}
		int[] buf=drawBuffer();int dst=buf[i];
		float dr=(dst>>>16&255)/255f,dg=(dst>>>8&255)/255f,db=(dst&255)/255f,da=(dst>>>24)/255f;
		float sa=clamp01(alpha);r=clamp01(r);g=clamp01(g);b=clamp01(b);
		float or=r*blendFactor(rgbSrc,true,r,sa,dr,da)+dr*blendFactor(rgbDst,false,r,sa,dr,da);
		float og=g*blendFactor(rgbSrc,true,g,sa,dg,da)+dg*blendFactor(rgbDst,false,g,sa,dg,da);
		float ob=b*blendFactor(rgbSrc,true,b,sa,db,da)+db*blendFactor(rgbDst,false,b,sa,db,da);
		float oa=sa*alphaBlendFactor(alphaSrc,true,sa,da)+da*alphaBlendFactor(alphaDst,false,sa,da);
		int outRgb=unorm(or)<<16|unorm(og)<<8|unorm(ob),outA=unorm(oa)<<24;
		buf[i]=(rgbMask?outRgb:dst&0xffffff)|(alphaMask?outA:dst&0xff000000);
		if(depthMode!=DEPTH_DISABLE&&depthMask)depth[i]=d;
	}
	private static int unorm(float v){return v<=0?0:v>=1?255:(int)(v*255+0.5f);}
	/** A combine unit on one channel: function and factor (glide.h's numbers) over local and other; al and ao the alphas
	 *  the _ALPHA factors and functions take, ta and tc the texture's alpha and channel (TEXTURE_ALPHA, TEXTURE_RGB) */
	static float combine(int function,int factor,boolean invert,float cl,float co,float al,float ao,float ta,float tc){
		float f;
		switch(factor&7){case 1:f=cl;break;case 2:f=ao;break;case 3:f=al;break;case 4:f=ta;break;case 5:f=tc;break;default:f=0;}
		if((factor&8)!=0)f=1-f;
		float r;
		switch(function){
			case 1:r=cl;break;case 2:r=al;break;case 3:r=f*co;break;case 4:r=f*co+cl;break;case 5:r=f*co+al;break;
			case 6:r=f*(co-cl);break;case 7:r=f*(co-cl)+cl;break;case 8:r=f*(co-cl)+al;break;case 9:r=cl-f*cl;break;case 16:r=al-f*cl;break;
			default:r=0;
		}
		r=clamp01(r);
		return invert?1-r:r;
	}
	/** A texture combine unit: its texel (local) and the upstream unit's output (other); the detail factor and LOD fraction taken as 0 */
	static void tmuCombine(int w,float[] local,float[] other,float[] o){
		int rf=w&31,rfac=w>>>5&15,af=w>>>9&31,afac=w>>>14&15;boolean ri=(w>>>18&1)!=0,ai=(w>>>19&1)!=0;
		float la=local[3],oa=other[3];
		for(int k=0;k<3;k++)o[k]=combine(rf,rfac,ri,local[k],other[k],la,oa,0,0);
		o[3]=combine(af,afac,ai,la,oa,la,oa,0,0);
	}
	static boolean compare(int function,int a,int ref){
		switch(function){
			case CMP_NEVER:return false;case CMP_LESS:return a<ref;case CMP_EQUAL:return a==ref;case CMP_LEQUAL:return a<=ref;
			case CMP_GREATER:return a>ref;case CMP_NOTEQUAL:return a!=ref;case CMP_GEQUAL:return a>=ref;default:return true;
		}
	}
	static boolean compareDepth(int function,float d,float stored){
		switch(function){
			case CMP_NEVER:return false;case CMP_LESS:return d<stored;case CMP_EQUAL:return d==stored;case CMP_LEQUAL:return d<=stored;
			case CMP_GREATER:return d>stored;case CMP_NOTEQUAL:return d!=stored;case CMP_GEQUAL:return d>=stored;default:return true;
		}
	}
	private static float blendFactor(int code,boolean source,float sc,float sa,float dc,float da){
		switch(code){
			case BLEND_ZERO:return 0;case BLEND_SRC_ALPHA:return sa;case BLEND_SRC_COLOR:return source?dc:sc;case BLEND_DST_ALPHA:return da;
			case BLEND_ONE:return 1;case BLEND_ONE_MINUS_SRC_ALPHA:return 1-sa;case BLEND_ONE_MINUS_SRC_COLOR:return source?1-dc:1-sc;
			case BLEND_ONE_MINUS_DST_ALPHA:return 1-da;case BLEND_ALPHA_SATURATE:return source?Math.min(sa,1-da):sc;
			default:return 0;
		}
	}
	private static float alphaBlendFactor(int code,boolean source,float sa,float da){
		switch(code){
			case BLEND_ZERO:return 0;case BLEND_SRC_ALPHA:return sa;case BLEND_SRC_COLOR:return source?da:sa;case BLEND_DST_ALPHA:return da;
			case BLEND_ONE:return 1;case BLEND_ONE_MINUS_SRC_ALPHA:return 1-sa;case BLEND_ONE_MINUS_SRC_COLOR:return source?1-da:1-sa;
			case BLEND_ONE_MINUS_DST_ALPHA:return 1-da;case BLEND_ALPHA_SATURATE:return source?1:sa;
			default:return 0;
		}
	}
	/** A pixel's depth value over 65535: 65535/z as it is, or the W buffer's floating-point form of w = 1/q (4 bits of
	 *  exponent, 12 of mantissa: larger farther) */
	static float depthValue(int mode,float ooz,float q){
		if(mode==DEPTH_WBUFFER||mode==DEPTH_WBUFFER_COMPARE_TO_BIAS)return wDepth(q);
		return ooz/65535f;
	}
	static float wDepth(float q){
		if(!(q>0))return 1;
		if(q>=1)return 0;
		int k=Math.getExponent(q); // q = (1 + m) 2^k, k < 0: the hardware's exponent is -k - 1 leading zeros
		float m=Math.scalb(q,-k)-1;
		return Math.min(65535f,(-k-m)*4096f)/65535f;
	}
	/** w at entry i of the fog table (guFogTableIndexToW) */
	static float fogTableW(int i){return (float)(Math.pow(2,3+(i>>2))/(8-(i&3)));}
	/** The table's fog for 1/w = q: between the entries whose w hold it */
	float fogTable(float q){
		float w=q>0?1/q:Float.MAX_VALUE;
		if(!(w>=1))return fogTable[0]/255f;
		int e=Math.getExponent(w);
		if(e>=16)return fogTable[63]/255f;
		float r=Math.scalb(w,-e); // 1..2
		int j=clamp((int)Math.floor(8-8/r),0,3);
		int i=e*4+j;
		if(i>=63)return fogTable[63]/255f;
		float w0=Math.scalb(1f,e+3)/(8-j),w1=j<3?Math.scalb(1f,e+3)/(7-j):Math.scalb(1f,e+1);
		float f=clamp01((w-w0)/(w1-w0));
		return (fogTable[i]+(fogTable[i+1]-fogTable[i])*f)/255f;
	}

	// ---- texture sampling (as the card samples: GL's rules)

	/** A TMU's texel at s/w t/w 1/w (over the texture's span) into o (0..1); planes: where the triangle's planes of s t q are in pdx/pdy (-1: level 0) */
	private void sample(Tmu t,Texture x,float s,float tt,float q,int planes,float[] o){
		float u=s/q,v=tt/q;
		int level=0;float lod=0;
		if(planes>=0){
			float w0=x.widths[0],h0=x.heights[0];
			float dudx=(pdx[planes]-u*pdx[planes+2])/q*w0,dvdx=(pdx[planes+1]-v*pdx[planes+2])/q*h0;
			float dudy=(pdy[planes]-u*pdy[planes+2])/q*w0,dvdy=(pdy[planes+1]-v*pdy[planes+2])/q*h0;
			float rho=(float)Math.max(Math.sqrt(dudx*dudx+dvdx*dvdx),Math.sqrt(dudy*dudy+dvdy*dvdy));
			lod=(float)(Math.log(rho)/Math.log(2))+t.lodBias;
			if(t.mipmapMode!=MIPMAP_DISABLE&&x.count>1&&lod>0.5f)level=Math.min(x.count-1,(int)Math.ceil(lod-0.5f));
		}
		boolean linear=lod>0?t.minLinear:t.magLinear;
		int w=x.widths[level],h=x.heights[level];int[] p=x.levels[level];
		if(!linear){put(p[wrap(floor(v*h),h,t.clampT)*w+wrap(floor(u*w),w,t.clampS)],o);return;}
		float fu=u*w-0.5f,fv=v*h-0.5f;int xa=floor(fu),ya=floor(fv);float ax=fu-xa,ay=fv-ya;
		int xb=wrap(xa+1,w,t.clampS),yb=wrap(ya+1,h,t.clampT);xa=wrap(xa,w,t.clampS);ya=wrap(ya,h,t.clampT);
		int c00=p[ya*w+xa],c10=p[ya*w+xb],c01=p[yb*w+xa],c11=p[yb*w+xb];
		for(int k=0,sh=16;k<4;k++,sh=k==3?24:16-8*k){
			float a=(c00>>>sh&255)+((c10>>>sh&255)-(c00>>>sh&255))*ax,b=(c01>>>sh&255)+((c11>>>sh&255)-(c01>>>sh&255))*ax;
			o[k]=(a+(b-a)*ay)/255f;
		}
	}
	private static void put(int c,float[] o){o[0]=(c>>>16&255)/255f;o[1]=(c>>>8&255)/255f;o[2]=(c&255)/255f;o[3]=(c>>>24)/255f;}
	private static int wrap(int i,int size,boolean clamp){
		if(clamp)return i<0?0:i>=size?size-1:i;
		return i&(size-1); // (sizes are powers of two)
	}

	// ================================================================== the graphics card

	final Gpu3d gpu;
	private int backTarget,frontTarget;
	/** The card holds back buffer pixels not read back */
	private boolean backDrawn;
	private final int[] gpuFixed=new int[Gpu3d.FIXED],gpuUniforms=new int[Gpu3d.UNIFORMS];

	private int backTarget(){if(backTarget==0)backTarget=gpu.newTarget();return backTarget;}
	/** The target drawing goes into now */
	private void gpuUse(){
		if(renderBuffer==BUFFER_FRONT){
			if(frontTarget==0){frontTarget=gpu.newTarget();gpu.use(frontTarget,width,height,1);gpu.writeColor(frontTarget,0,0,width,height,front,false);}
			gpu.use(frontTarget,width,height,1);
		}else gpu.use(backTarget(),width,height,1);
	}
	private void gpuDrawn(){if(renderBuffer==BUFFER_FRONT)frontDrawn=true;else backDrawn=true;}
	private void gpuReadFront(){
		if(frontTarget==0)return;
		int[] p=gpu.readColor(frontTarget,0,0,width,height,false);System.arraycopy(p,0,front,0,Math.min(p.length,front.length));
	}
	/** Leaving or entering the front buffer: what was drawn into it comes back, or it is given to the card */
	private void gpuRenderBuffer(int buffer){
		if(renderBuffer==BUFFER_FRONT&&frontTarget!=0){gpuReadFront();gpu.drop(frontTarget);frontTarget=0;}
		// (the depth buffer is the back target's: drawing into the front one starts from a cleared depth)
	}
	/** The card's buffers let go (grSstWinClose) */
	void dispose(){
		if(gpu==null)return;
		if(backTarget!=0)gpu.drop(backTarget);if(frontTarget!=0)gpu.drop(frontTarget);
		backTarget=frontTarget=0;gpu.flush();
	}
	private static int glCompare(int f){return 0x200+(f&7);}
	private static int glBlend(int code,boolean source){
		switch(code){
			case BLEND_ZERO:return 0;case BLEND_SRC_ALPHA:return Gpu3d.GL_SRC_ALPHA;case BLEND_SRC_COLOR:return source?0x306:0x300;
			case BLEND_DST_ALPHA:return 0x304;case BLEND_ONE:return Gpu3d.GL_ONE;case BLEND_ONE_MINUS_SRC_ALPHA:return Gpu3d.GL_ONE_MINUS_SRC_ALPHA;
			case BLEND_ONE_MINUS_SRC_COLOR:return source?0x307:0x301;case BLEND_ONE_MINUS_DST_ALPHA:return 0x305;
			case BLEND_ALPHA_SATURATE:return source?0x308:0x300;
			default:return 0;
		}
	}
	/** The fixed state: masks, depth, blending, the clip window as the scissor */
	private void gpuFixed(boolean depthTest,boolean depthWrite,boolean blend){
		int[] f=gpuFixed;
		int fl=Gpu3d.FX_SCISSOR;
		if(blend)fl|=Gpu3d.FX_BLEND;
		if(rgbMask)fl|=Gpu3d.FX_MASK0|Gpu3d.FX_MASK1|Gpu3d.FX_MASK2;
		if(alphaMask)fl|=Gpu3d.FX_MASK3;
		if(depthTest)fl|=Gpu3d.FX_DEPTH_TEST;if(depthWrite)fl|=Gpu3d.FX_DEPTH_WRITE;
		f[0]=fl;f[1]=depthTest?glCompare(depthFunction):Gpu3d.GL_ALWAYS;
		f[2]=glBlend(rgbSrc,true);f[3]=glBlend(rgbDst,false);f[4]=glBlend(alphaSrc,true);f[5]=glBlend(alphaDst,false);
		f[6]=f[7]=Gpu3d.GL_FUNC_ADD;f[8]=f[9]=f[10]=f[11]=0;
		f[12]=Gpu3d.GL_ALWAYS;f[13]=0;f[14]=f[15]=0xff;f[16]=f[17]=f[18]=Gpu3d.GL_KEEP;
		f[19]=clipLeft;f[20]=clipTop;f[21]=Math.max(0,clipRight-clipLeft);f[22]=Math.max(0,clipBottom-clipTop);f[23]=0;
		gpu.fixed(f);
	}
	/**
	 * The state of what comes next. The uniforms of pipe 2: 0 pipe, 1 flags (512 chroma key), 2 the alpha test (0 none, else
	 * the comparison + 1), 3 its reference (0..255); 4-7 the colour, alpha, TMU0 and TMU1 combine words; 8 the constant colour
	 * (ARGB), 9 the fog colour, 10 the chroma key (RGB); 11 the fog mode (bits 0-9) and depth mode (12-14); 12 the depth bias
	 * (over 65535); 13, 14 the TMUs' LOD biases; the fog table's 64 bytes in words 15-26 and 28-31 (entry 4k in bits 0-7 of
	 * the k-th); 27 the vertex shader's y offset (0)
	 */
	private void gpuState(){
		gpuUse();
		boolean dt=depthMode!=DEPTH_DISABLE;
		gpuFixed(dt,dt&&depthMask,true);
		int[] u=gpuUniforms;
		u[0]=Gpu3d.bits(2f);u[1]=Gpu3d.bits((float)(chromakey?Gpu3d.U_CHROMA:0));
		u[2]=Gpu3d.bits((float)(alphaFunction==CMP_ALWAYS?0:alphaFunction+1));u[3]=Gpu3d.bits((float)alphaReference);
		u[4]=colorCombine;u[5]=alphaCombine;u[6]=tmus[0].combine;u[7]=tmus[1].combine;
		u[8]=constantColor;u[9]=fogColor&0xffffff;u[10]=chromaKey&0xffffff;u[11]=fogMode&0x3ff|(depthMode&7)<<12;
		u[12]=Gpu3d.bits(depthBias/65535f);u[13]=Gpu3d.bits(tmus[0].lodBias);u[14]=Gpu3d.bits(tmus[1].lodBias);
		for(int k=0;k<16;k++){
			int word=fogTable[4*k]&255|(fogTable[4*k+1]&255)<<8|(fogTable[4*k+2]&255)<<16|(fogTable[4*k+3]&255)<<24;
			u[k<12?15+k:28+k-12]=word;
		}
		u[27]=Gpu3d.bits(0f);
		gpu.uniforms(u);
		gpuBind(0,useTex?t0:null,tmus[0]);
		gpuBind(1,useTmu1?t1:null,tmus[1]);
	}
	private void gpuBind(int unit,Texture x,Tmu t){
		if(x==null){gpu.bind(unit,0,0,0,0,0,0);return;}
		int id=gpu.cached(x,x.version);
		if(id==0)id=gpu.texture(x,x.version,x.levels,x.widths,x.heights,x.count);
		boolean mip=t.mipmapMode!=MIPMAP_DISABLE&&x.count>1;
		int last=mip?Gpu3d.lastLevel(x.levels,x.widths,x.heights,x.count):0;
		int min=last>0?(t.minLinear?Gpu3d.GL_LINEAR_MIPMAP_NEAREST:Gpu3d.GL_NEAREST_MIPMAP_NEAREST):(t.minLinear?Gpu3d.GL_LINEAR:Gpu3d.GL_NEAREST);
		gpu.bind(unit,id,min,t.magLinear?Gpu3d.GL_LINEAR:Gpu3d.GL_NEAREST,t.clampS?Gpu3d.GL_CLAMP_TO_EDGE:Gpu3d.GL_REPEAT,t.clampT?Gpu3d.GL_CLAMP_TO_EDGE:Gpu3d.GL_REPEAT,last);
	}
	/** A made-ready vertex (p[k]) into the stream at o[at], moved by dx, dy */
	private static void gpuVertex(int[] o,int at,float[] p,int k,float dx,float dy){
		o[at]=Gpu3d.bits(p[k]+dx);o[at+1]=Gpu3d.bits(p[k+1]+dy);
		for(int j=2;j<P;j++)o[at+j]=Gpu3d.bits(p[k+j]);
		o[at+14]=o[at+15]=o[at+16]=o[at+17]=0;
	}
	private void gpuTriangle(){
		gpuState();
		int at=gpu.vertices(Gpu3d.TRIANGLES,3);int[] o=gpu.ops;
		gpuVertex(o,at,pv,0,0,0);gpuVertex(o,at+Gpu3d.VERTEX,pv,P,0,0);gpuVertex(o,at+2*Gpu3d.VERTEX,pv,2*P,0,0);
		gpuDrawn();
	}
	/** Pixel (x, y) through the card with the made-ready vertex p[k]'s attributes (a point at the pixel's centre) */
	private void gpuPixel(int x,int y,float[] p,int k,int unused){
		if(x<clipLeft||x>=clipRight||y<clipTop||y>=clipBottom)return;
		int at=gpu.vertices(Gpu3d.POINTS,1);
		gpuVertex(gpu.ops,at,p,k,0,0);
		gpu.ops[at]=Gpu3d.bits(x+0.5f);gpu.ops[at+1]=Gpu3d.bits(y+0.5f);
	}
	private void gpuClear(int argb,float d,boolean depthToo){
		gpuUse();
		gpuFixed(false,depthToo,false);
		int mask=(rgbMask||alphaMask?1:0)|(depthToo?2:0);
		gpu.clear(mask,(argb&255)/255f,(argb>>>8&255)/255f,(argb>>>16&255)/255f,(argb>>>24)/255f,d,0);
		gpuDrawn();
	}
}
