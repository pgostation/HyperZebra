import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 3Dfx Glide 2.x (the "3DfxGlideLib2.x" shared library of 3Dfx's Mac drivers) for PowerPC programs, after glide.h and
 * glideutl.h of the Glide 2.x SDK (the interface only: names, numbers, layouts). grSstQueryHardware answers a Voodoo2 with
 * two TMUs of 4 MB, {@link GlideRenderer} draws (on the graphics card when there is one), and grBufferSwap shows the
 * frame over the main screen as the card's own video output did: centred (made smaller when it is larger than the
 * screen), the rest black, and the screen as it was put back at grSstWinClose. The linear frame buffer (grLfbLock) is a
 * block of the program's memory holding the buffer in the format asked for, read in at the lock and written back at the
 * unlock (the pixels the program changed).
 * <p>
 * -Dhzppc.glide=extension leaves the library to be found as a file instead; -Dhzppc.glidetrace=true logs the calls (names:
 * only those, comma separated); -Dhzppc.glidedump=DIR[,every] writes every n-th frame shown (default 30) as a PNG.
 */
final class PpcGlide {
	static final String LIBRARY="3DfxGlideLib2.x";
	static final boolean NATIVE=!"extension".equals(System.getProperty("hzppc.glide","native"));
	private static final String TRACE_NAMES=System.getProperty("hzppc.glidetrace","");
	static final boolean TRACE=!TRACE_NAMES.isEmpty()&&!TRACE_NAMES.equals("false");
	private static boolean traced(String name){return TRACE_NAMES.equals("true")||(","+TRACE_NAMES+",").contains(","+name+",");}
	static boolean isLibrary(String name){return NATIVE&&LIBRARY.equals(name);}
	/** The board grSstQueryHardware reports (-Dhzppc.glidetype: 0 Voodoo Graphics, 3 Voodoo2) */
	static final int SST_TYPE=Integer.getInteger("hzppc.glidetype",3);

	private final PpcRuntime rt;
	private final M68kMemory memory;
	PpcGlide(PpcRuntime rt){this.rt=rt;this.memory=rt.memory;}

	private int a(int i) throws M68kCpuException {return rt.arg(i);}
	private float f(int i){return (float)rt.farg(i);}
	private void ret(int v){rt.ret(v);}
	private int tb(String name,int... args) throws M68kException {return rt.toolbox(name,args);}
	private void free(int p){try{if(p!=0&&memory.isAllocated(p))memory.free(p);}catch(RuntimeException ignored){}}
	private static int tmu(int v){return v==1?1:0;}

	/** The open window's renderer (grSstWinOpen to grSstWinClose), else null */
	private GlideRenderer g;
	/** grSstWinOpen's GrColorFormat_t: how GrColor_t values are laid out */
	private int colorFormat;
	private float gamma=1;
	private int lfbColorFormat,lfbConstantAlpha=0xff,lfbConstantDepth;
	private int errorCallback;

	static final int[][] RESOLUTIONS={{320,200},{320,240},{400,256},{512,384},{640,200},{640,350},{640,400},{640,480},{800,600},{960,720},
		{856,480},{512,256},{1024,768},{1280,1024},{1600,1200},{400,300}};

	/** A GrColor_t in the window's colour format as ARGB */
	private int argb(int c){
		switch(colorFormat){
			case 1:return c&0xff00ff00|c>>>16&255|(c&255)<<16; // ABGR
			case 2:return c>>>8|c<<24;                          // RGBA
			case 3:return Integer.reverseBytes(c);              // BGRA
			default:return c;                                    // ARGB
		}
	}

	// ================================================================== vertices

	private float[] verts=new float[GlideRenderer.VERTEX*64];
	private static final int VERTEX_BYTES=GlideRenderer.VERTEX*4;
	/** Vertex at address into verts[k * VERTEX] */
	private void vertex(int address,int k) throws M68kCpuException {
		int n=(k+1)*GlideRenderer.VERTEX;
		if(verts.length<n)verts=java.util.Arrays.copyOf(verts,Math.max(n,verts.length*2));
		byte[] m=memory.raw();int p=memory.physical(address),o=k*GlideRenderer.VERTEX;
		if(p>=0&&p+VERTEX_BYTES<=m.length){
			for(int i=0;i<GlideRenderer.VERTEX;i++,p+=4)verts[o+i]=Float.intBitsToFloat((m[p]&0xff)<<24|(m[p+1]&0xff)<<16|(m[p+2]&0xff)<<8|m[p+3]&0xff);
		}else for(int i=0;i<GlideRenderer.VERTEX;i++)verts[o+i]=Float.intBitsToFloat(memory.readLong(address+4*i));
		verts[o]=GlideRenderer.snap(verts[o]);verts[o+1]=GlideRenderer.snap(verts[o+1]);
	}
	/** A polygon of n vertices (a fan from the first), from an array of them or through a list of indices into it */
	private void polygon(int n,int indices,int list) throws M68kCpuException {
		if(g==null||n<3||n>65536)return;
		for(int k=0;k<n;k++)vertex(list+VERTEX_BYTES*(indices==0?k:memory.readLong(indices+4*k)),k);
		int V=GlideRenderer.VERTEX;
		for(int k=1;k+1<n;k++)g.triangle(verts,0,k*V,(k+1)*V);
	}
	private void triangle(int va,int vb,int vc) throws M68kCpuException {
		if(g==null)return;
		vertex(va,0);vertex(vb,1);vertex(vc,2);
		g.triangle(verts,0,GlideRenderer.VERTEX,2*GlideRenderer.VERTEX);
	}

	// ================================================================== the window and the screen

	private int gworld,pixMap,base,rowBytes,bw,bh;
	/** The main screen's pixels as they were when the window opened (put back when it closes) */
	private int savedScreen;
	private byte[] frame=new byte[0];
	private int frames;

	private boolean open(int hWnd,int resolution,int format,int origin) throws M68kException {
		if(g!=null)close();
		int w,h;
		if(resolution>=0&&resolution<RESOLUTIONS.length){w=RESOLUTIONS[resolution][0];h=RESOLUTIONS[resolution][1];}
		else if(hWnd!=0){ // GR_RESOLUTION_NONE: the window's size
			int[] r=rect(hWnd+16);w=Math.max(1,r[3]-r[1]);h=Math.max(1,r[2]-r[0]);
		}else{w=640;h=480;}
		colorFormat=format&3;
		g=new GlideRenderer(w,h,origin==1,Gpu3d.card());
		System.err.println("[glide] "+w+"x"+h+" window"+(g.gpu!=null?" drawn on the graphics card":" drawn in Java"));
		frames=0;
		if(!ensureGWorld(w,h)){g=null;return false;}
		coverScreen();
		return true;
	}
	private void close() throws M68kException {
		if(g==null)return;
		uncoverScreen();
		g.dispose();g=null;
		if(gworld!=0){tb("DisposeGWorld",gworld);gworld=0;}
	}
	private int[] rect(int p) throws M68kCpuException {
		return new int[]{(short)memory.readWord(p),(short)memory.readWord(p+2),(short)memory.readWord(p+4),(short)memory.readWord(p+6)};
	}
	private boolean ensureGWorld(int w,int h) throws M68kException {
		if(gworld!=0&&bw==w&&bh==h)return true;
		if(gworld!=0){tb("DisposeGWorld",gworld);gworld=0;}
		int out=rt.allocate(12,4);
		try{
			int rect=out+4;memory.writeWord(rect,0);memory.writeWord(rect+2,0);memory.writeWord(rect+4,h);memory.writeWord(rect+6,w);
			int err=tb("NewGWorld",out,32,rect,0,0,0);
			if(err!=0)err=tb("NewGWorld",out,32,rect,0,0,4); // useTempMem
			if(err!=0){System.err.println("[glide] no memory for a "+w+"x"+h+" frame (NewGWorld "+err+")");return false;}
			gworld=memory.readLong(out);
		}finally{free(out);}
		pixMap=tb("GetGWorldPixMap",gworld);tb("LockPixels",pixMap);
		base=tb("GetPixBaseAddr",pixMap);rowBytes=memory.readWord(memory.readLong(pixMap)+4)&0x3fff;bw=w;bh=h;
		return true;
	}
	/** The main screen's PixMap handle and rectangle (top, left, bottom, right), or null */
	private int[] screen() throws M68kException {
		int gd=tb("GetMainDevice");if(gd==0||memory.readLong(gd)==0)return null;
		int dev=memory.readLong(gd),pmh=memory.readLong(dev+22);
		if(pmh==0||memory.readLong(pmh)==0)return null;
		int[] r=rect(dev+34);
		return new int[]{pmh,r[0],r[1],r[2],r[3]};
	}
	/** CopyBits from a pixmap to another (rectangles top, left, bottom, right) with the frame's GWorld as the port */
	private void copy(int fromPixMap,int[] from,int toPixMap,int[] to) throws M68kException {
		int tmp=rt.allocate(8+16,4);
		try{
			tb("GetGWorld",tmp,tmp+4);
			tb("SetGWorld",gworld,0);
			int src=tmp+8,dst=tmp+16;
			for(int i=0;i<4;i++){memory.writeWord(src+2*i,from[i]);memory.writeWord(dst+2*i,to[i]);}
			tb("CopyBits",fromPixMap,toPixMap,src,dst,0,0);
			tb("SetGWorld",memory.readLong(tmp),memory.readLong(tmp+4));
		}finally{free(tmp);}
	}
	/** The card's output takes the screen: what it showed is kept, and it goes black */
	private void coverScreen() throws M68kException {
		int[] s=screen();if(s==null)return;
		int sw=s[4]-s[2],sh=s[3]-s[1];
		int out=rt.allocate(12,4);
		try{
			int rect=out+4;memory.writeWord(rect,0);memory.writeWord(rect+2,0);memory.writeWord(rect+4,sh);memory.writeWord(rect+6,sw);
			if(tb("NewGWorld",out,32,rect,0,0,0)==0||tb("NewGWorld",out,32,rect,0,0,4)==0)savedScreen=memory.readLong(out);
		}finally{free(out);}
		int whole[]={s[1],s[2],s[3],s[4]};
		if(savedScreen!=0){
			int pm=tb("GetGWorldPixMap",savedScreen);tb("LockPixels",pm);
			copy(memory.readLong(s[0]),whole,memory.readLong(pm),new int[]{0,0,sh,sw});
		}
		byte[] black=new byte[rowBytes*bh];
		memory.load(base,black,0,black.length);
		copy(memory.readLong(pixMap),new int[]{0,0,bh,bw},memory.readLong(s[0]),whole);
	}
	private void uncoverScreen() throws M68kException {
		if(savedScreen==0)return;
		int[] s=screen();
		if(s!=null){
			int pm=tb("GetGWorldPixMap",savedScreen);
			copy(memory.readLong(pm),new int[]{0,0,s[3]-s[1],s[4]-s[2]},memory.readLong(s[0]),new int[]{s[1],s[2],s[3],s[4]});
		}
		tb("DisposeGWorld",savedScreen);savedScreen=0;
	}
	/** Shows the front buffer on the main screen */
	private void present() throws M68kException {
		if(g==null)return;
		int w=g.width,h=g.height;
		if(DUMP!=null)dump();
		if(!ensureGWorld(w,h))return;
		int rb=rowBytes;
		if(frame.length<rb*h)frame=new byte[rb*h];
		byte[] b=frame;int[] c=g.front;int[] lut=gammaTable();
		for(int y=0;y<h;y++){int o=y*rb,i=y*w;for(int x=0;x<w;x++,o+=4){int v=c[i+x];b[o]=(byte)0xff;
			if(lut==null){b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
			else{b[o+1]=(byte)lut[v>>>16&255];b[o+2]=(byte)lut[v>>>8&255];b[o+3]=(byte)lut[v&255];}}}
		memory.load(base,b,0,rb*h);
		int[] s=screen();if(s==null)return;
		int sw=s[4]-s[2],sh=s[3]-s[1],dw=w,dh=h;
		if(dw>sw||dh>sh){double k=Math.min((double)sw/w,(double)sh/h);dw=(int)(w*k);dh=(int)(h*k);}
		int left=s[2]+(sw-dw)/2,top=s[1]+(sh-dh)/2;
		copy(memory.readLong(pixMap),new int[]{0,0,h,w},memory.readLong(s[0]),new int[]{top,left,top+dh,left+dw});
		frames++;
	}
	private int[] gammaLut;private float gammaLutFor=1;
	/** grGammaCorrectionValue's table (null for 1) */
	private int[] gammaTable(){
		if(Math.abs(gamma-1)<1e-3||!(gamma>0))return null;
		if(gammaLut==null||gammaLutFor!=gamma){gammaLut=new int[256];for(int i=0;i<256;i++)gammaLut[i]=(int)Math.round(255*Math.pow(i/255.0,1/gamma));gammaLutFor=gamma;}
		return gammaLut;
	}
	/** Debug aid, -Dhzppc.glidedump=DIR[,every]: writes every n-th frame shown (default 30) as DIR/glide-NNNNN.png */
	private static final String DUMP=System.getProperty("hzppc.glidedump");
	private void dump(){
		String[] p=DUMP.split(",");int every=p.length>1?Integer.parseInt(p[1]):30;
		if(frames%every!=0)return;
		try{java.io.File d=new java.io.File(p[0]);d.mkdirs();
			try(java.io.FileOutputStream o=new java.io.FileOutputStream(new java.io.File(d,String.format("glide-%05d.png",frames)))){int[] px=g.front.clone();for(int i=0;i<px.length;i++)px[i]|=0xff000000;o.write(HzPng.encode(new HzImage(g.width,g.height,px)));}}
		catch(java.io.IOException e){System.err.println("[glide] "+e);}
	}
	/** What was drawn into the front buffer is shown at the program's next pause */
	private void showFront() throws M68kException {if(g!=null&&g.frontDrawn){g.color(GlideRenderer.BUFFER_FRONT);g.frontDrawn=false;present();}}

	// ================================================================== the linear frame buffer

	private static final int LFB_565=0,LFB_555=1,LFB_1555=2,LFB_888=4,LFB_8888=5,LFB_565_DEPTH=0xc,LFB_555_DEPTH=0xd,LFB_1555_DEPTH=0xe,LFB_ZA16=0xf,LFB_ANY=0xff;
	private static int lfbBytes(int mode){return mode==LFB_888||mode==LFB_8888||mode>=LFB_565_DEPTH&&mode<=LFB_1555_DEPTH?4:2;}
	private static final class Lock {int block,size,buffer,mode,stride;boolean write,lowerLeft;byte[] before;}
	private final Map<Integer,Lock> locks=new HashMap<Integer,Lock>();

	private boolean depthBuffer(int buffer){return buffer==GlideRenderer.BUFFER_AUX||buffer==3;}
	private int lfbLock(int type,int buffer,int writeMode,int origin,int info) throws M68kException {
		if(g==null||info==0)return 0;
		boolean write=(type&1)!=0;
		boolean aux=depthBuffer(buffer);
		int mode=write&&writeMode!=LFB_ANY?writeMode:aux?LFB_ZA16:LFB_565;
		int bpp=lfbBytes(mode),stride=g.width<=1024?1024*bpp:g.width*bpp,size=stride*g.height;
		int key=(write?16:0)|buffer&15;
		Lock l=locks.get(key);
		if(l==null){l=new Lock();locks.put(key,l);}
		if(l.size<size){if(l.block!=0)free(l.block);l.block=rt.allocate(size,32);l.size=size;}
		if(l.block==0)return 0;
		l.buffer=buffer;l.mode=mode;l.stride=stride;l.write=write;l.lowerLeft=origin==LFB_ANY?g.lowerLeft:origin==1;
		byte[] bytes=new byte[size];
		fill(bytes,l);
		memory.load(l.block,bytes,0,size);
		l.before=write?bytes:null;
		memory.writeLong(info+4,l.block);memory.writeLong(info+8,stride);memory.writeLong(info+12,mode);memory.writeLong(info+16,l.lowerLeft?1:0);
		return 1;
	}
	/** The buffer's pixels into a lock's block, in its format */
	private void fill(byte[] b,Lock l){
		int w=g.width,h=g.height,bpp=lfbBytes(l.mode);
		boolean aux=depthBuffer(l.buffer);
		int[] c=aux?null:g.color(l.buffer==GlideRenderer.BUFFER_FRONT?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		float[] d=aux||l.mode>=LFB_565_DEPTH?g.depthBuffer():null;
		for(int y=0;y<h;y++){
			int row=l.lowerLeft?h-1-y:y,o=y*l.stride;
			for(int x=0;x<w;x++,o+=bpp){
				int i=row*w+x;
				int v=aux?depth16(d[i]):fromArgb(c[i],l.mode,d==null?0:depth16(d[i]));
				if(bpp==2){b[o]=(byte)(v>>>8);b[o+1]=(byte)v;}else{b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
			}
		}
	}
	private static int depth16(float d){return Math.round(Math.max(0,Math.min(1,d))*65535);}
	/** A pixel in an LFB format (32-bit ones in the LFB colour format; with depth: the colour in the low half) */
	private int fromArgb(int c,int mode,int depth){
		int r=c>>>16&255,gg=c>>>8&255,b=c&255,a=c>>>24;
		switch(mode){
			case LFB_555:return (r>>>3)<<10|(gg>>>3)<<5|b>>>3;
			case LFB_1555:return (a>=128?0x8000:0)|(r>>>3)<<10|(gg>>>3)<<5|b>>>3;
			case LFB_888:case LFB_8888:return toColorFormat(mode==LFB_888?0xff000000|c:c,lfbColorFormat);
			case LFB_565_DEPTH:return depth<<16|(r>>>3)<<11|(gg>>>2)<<5|b>>>3;
			case LFB_555_DEPTH:return depth<<16|(r>>>3)<<10|(gg>>>3)<<5|b>>>3;
			case LFB_1555_DEPTH:return depth<<16|(a>=128?0x8000:0)|(r>>>3)<<10|(gg>>>3)<<5|b>>>3;
			default:return (r>>>3)<<11|(gg>>>2)<<5|b>>>3;
		}
	}
	private static int toColorFormat(int c,int format){
		switch(format){case 1:return c&0xff00ff00|c>>>16&255|(c&255)<<16;case 2:return c<<8|c>>>24;case 3:return Integer.reverseBytes(c);default:return c;}
	}
	private static int ex5(int v){return v<<3|v>>>2;}
	private static int ex6(int v){return v<<2|v>>>4;}
	/** A pixel of an LFB format as ARGB (alpha the constant one where it has none) */
	private int toArgb(int v,int mode){
		switch(mode){
			case LFB_555:case LFB_555_DEPTH:return lfbConstantAlpha<<24|ex5(v>>>10&31)<<16|ex5(v>>>5&31)<<8|ex5(v&31);
			case LFB_1555:case LFB_1555_DEPTH:return ((v&0x8000)!=0?0xff000000:0)|ex5(v>>>10&31)<<16|ex5(v>>>5&31)<<8|ex5(v&31);
			case LFB_888:return lfbConstantAlpha<<24|fromColorFormat(v,lfbColorFormat)&0xffffff;
			case LFB_8888:return fromColorFormat(v,lfbColorFormat);
			default:return lfbConstantAlpha<<24|ex5(v>>>11&31)<<16|ex6(v>>>5&63)<<8|ex5(v&31);
		}
	}
	private static int fromColorFormat(int c,int format){
		switch(format){case 1:return c&0xff00ff00|c>>>16&255|(c&255)<<16;case 2:return c>>>8|c<<24;case 3:return Integer.reverseBytes(c);default:return c;}
	}
	private int lfbUnlock(int type,int buffer) throws M68kException {
		boolean write=(type&1)!=0;
		Lock l=locks.get((write?16:0)|buffer&15);
		if(l==null||g==null)return 0;
		if(!write||l.before==null)return 1;
		byte[] now=memory.readBytes(l.block,l.size);byte[] was=l.before;l.before=null;
		int w=g.width,h=g.height,bpp=lfbBytes(l.mode);
		boolean aux=depthBuffer(l.buffer),front=l.buffer==GlideRenderer.BUFFER_FRONT;
		int[] c=aux?null:g.color(front?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		float[] d=aux||l.mode>=LFB_565_DEPTH?g.depthBuffer():null;
		boolean changedColour=false,changedDepth=false;
		for(int y=0;y<h;y++){
			int row=l.lowerLeft?h-1-y:y,o=y*l.stride;
			for(int x=0;x<w;x++,o+=bpp){
				boolean same=now[o]==was[o]&&now[o+1]==was[o+1]&&(bpp==2||now[o+2]==was[o+2]&&now[o+3]==was[o+3]);
				if(same)continue;
				int v=bpp==2?(now[o]&0xff)<<8|now[o+1]&0xff:(now[o]&0xff)<<24|(now[o+1]&0xff)<<16|(now[o+2]&0xff)<<8|now[o+3]&0xff;
				int i=row*w+x;
				if(aux){d[i]=(v&0xffff)/65535f;changedDepth=true;continue;}
				int argb=toArgb(l.mode>=LFB_565_DEPTH?v&0xffff:v,l.mode);
				c[i]=g.alphaMask?argb:c[i]&0xff000000|argb&0xffffff;changedColour=true;
				if(l.mode>=LFB_565_DEPTH){d[i]=(v>>>16)/65535f;changedDepth=true;}
			}
		}
		if(changedColour)g.colorChanged(front?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		if(changedDepth)g.depthChanged();
		if(changedColour&&front){g.frontDrawn=false;present();}
		return 1;
	}
	/** grLfbReadRegion: 16-bit pixels (565, or the depth values) of a rectangle into dst_data rows of stride bytes */
	private int lfbReadRegion(int buffer,int x0,int y0,int w,int h,int stride,int dst) throws M68kException {
		if(g==null)return 0;
		boolean aux=depthBuffer(buffer);
		int[] c=aux?null:g.color(buffer==GlideRenderer.BUFFER_FRONT?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		float[] d=aux?g.depthBuffer():null;
		byte[] row=new byte[Math.max(0,w)*2];
		for(int y=0;y<h;y++){
			int sy=y0+y;if(sy<0||sy>=g.height)continue;
			int r=g.lowerLeft?g.height-1-sy:sy;
			for(int x=0;x<w;x++){
				int sx=x0+x,v=0;
				if(sx>=0&&sx<g.width){int i=r*g.width+sx;v=aux?depth16(d[i]):fromArgb(c[i],LFB_565,0);}
				row[2*x]=(byte)(v>>>8);row[2*x+1]=(byte)v;
			}
			memory.load(dst+y*stride,row,0,row.length);
		}
		return 1;
	}
	/** grLfbWriteRegion: a rectangle of pixels in an LFB source format (565, 555, 1555, 888, 8888, ZA16) */
	private int lfbWriteRegion(int buffer,int x0,int y0,int format,int w,int h,int stride,int src) throws M68kException {
		if(g==null)return 0;
		boolean aux=depthBuffer(buffer)||format==LFB_ZA16,front=buffer==GlideRenderer.BUFFER_FRONT;
		if(format!=LFB_565&&format!=LFB_555&&format!=LFB_1555&&format!=LFB_888&&format!=LFB_8888&&format!=LFB_ZA16){
			System.err.println("[glide] grLfbWriteRegion: source format "+format+" not supported");return 0;}
		int bpp=lfbBytes(format);
		int[] c=aux?null:g.color(front?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		float[] d=aux?g.depthBuffer():null;
		for(int y=0;y<h;y++){
			int sy=y0+y;if(sy<0||sy>=g.height)continue;
			int r=g.lowerLeft?g.height-1-sy:sy;
			byte[] row=memory.readBytes(src+y*stride,w*bpp);
			for(int x=0;x<w;x++){
				int sx=x0+x;if(sx<0||sx>=g.width)continue;
				int o=x*bpp,v=bpp==2?(row[o]&0xff)<<8|row[o+1]&0xff:(row[o]&0xff)<<24|(row[o+1]&0xff)<<16|(row[o+2]&0xff)<<8|row[o+3]&0xff;
				int i=r*g.width+sx;
				if(aux)d[i]=(v&0xffff)/65535f;
				else{int argb=toArgb(v,format);c[i]=g.alphaMask?argb:c[i]&0xff000000|argb&0xffffff;}
			}
		}
		if(aux)g.depthChanged();else g.colorChanged(front?GlideRenderer.BUFFER_FRONT:GlideRenderer.BUFFER_BACK);
		if(!aux&&front){g.frontDrawn=false;present();}
		return 1;
	}

	// ================================================================== textures

	/** A GrTexInfo: smallLod, largeLod, aspectRatio, format, data */
	private int[] texInfo(int p) throws M68kCpuException {
		return new int[]{memory.readLong(p),memory.readLong(p+4),memory.readLong(p+8),memory.readLong(p+12),memory.readLong(p+16)};
	}
	private void downloadLevel(int tmu,int start,int lod,int large,int aspect,int format,int evenOdd,int data,int first,int last) throws M68kException {
		if(g==null||data==0)return;
		lod=Math.max(0,Math.min(8,lod));aspect=Math.max(0,Math.min(6,aspect));format&=15;
		int row=GlideRenderer.levelWidth(lod,aspect)*GlideRenderer.texelBytes(format),h=GlideRenderer.levelHeight(lod,aspect);
		first=Math.max(0,first);last=Math.min(h-1,last);if(last<first)return;
		byte[] bytes=memory.readBytes(data,(last-first+1)*row);
		g.download(tmu,start,lod,large,aspect,format,evenOdd,bytes,0,first,last);
	}
	private void downloadMipMap(int tmu,int start,int evenOdd,int info) throws M68kException {
		if(g==null||info==0)return;
		int[] t=texInfo(info);
		int large=Math.max(0,Math.min(8,t[1])),small=Math.max(large,Math.min(8,t[0])),aspect=Math.max(0,Math.min(6,t[2])),format=t[3]&15,data=t[4];
		for(int lod=large;lod<=small;lod++){
			int bytes=GlideRenderer.levelWidth(lod,aspect)*GlideRenderer.levelHeight(lod,aspect)*GlideRenderer.texelBytes(format);
			downloadLevel(tmu,start,lod,large,aspect,format,evenOdd,data,0,255);
			data+=bytes;
		}
	}
	private void downloadTable(int tmu,int type,int data,int first,int last) throws M68kException {
		if(g==null||data==0)return;
		if(type==2){ // GR_TEXTABLE_PALETTE: 256 FxU32 0x00RRGGBB
			int[] p=new int[256];for(int i=Math.max(0,first);i<=Math.min(255,last);i++)p[i]=memory.readLong(data+4*i);
			g.palette(tmu,p,first,last);
		}else if(type==0||type==1){ // GuNccTable: FxU8 yRGB[16], FxI16 iRGB[4][3], FxI16 qRGB[4][3]
			int[] v=new int[40];
			for(int i=0;i<16;i++)v[i]=memory.readByte(data+i)&0xff;
			for(int i=0;i<24;i++)v[16+i]=(short)memory.readWord(data+16+2*i);
			g.nccTable(tmu,type,v);
		}
	}

	// ================================================================== saved states (grGlideGetState / SetState)

	private final LinkedHashMap<Integer,Object> states=new LinkedHashMap<Integer,Object>();
	private int stateCount;
	private static final int STATE_MAGIC=0x485a676c; // 'HZgl'

	// ================================================================== the library

	private PpcLibraries lib;
	private void def(String name,PpcRuntime.Native n){
		if(TRACE&&traced(name)){final PpcRuntime.Native inner=n;n=(r,c)->{
			System.err.printf("[glide] %s(%08X %08X %08X %08X %08X %08X %08X | %g %g)%n",name,c.r[3],c.r[4],c.r[5],c.r[6],c.r[7],c.r[8],c.r[9],r.farg(0),r.farg(1));
			inner.call(r,c);};}
		lib.register(LIBRARY,name,n);
	}
	private final java.util.Set<String> warned=new java.util.HashSet<String>();
	/** A call this library does not carry out: reported once, answers 0 */
	private void unsupported(String... names){
		for(String name:names)def(name,(r,c)->{if(warned.add(name))System.err.println("[glide] "+name+" is not supported (ignored)");ret(0);});
	}
	private void ignored(String... names){for(String name:names)def(name,(r,c)->ret(0));}

	void define(PpcLibraries l){
		lib=l;
		// ---- set-up and the window
		def("grGlideInit",(r,c)->{});
		def("grGlideShutdown",(r,c)->close());
		def("grGlideGetVersion",(r,c)->{if(a(0)!=0){byte[] v="Glide Version 2.53".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);memory.load(a(0),v);memory.writeByte(a(0)+v.length,0);}});
		def("grSstQueryBoards",(r,c)->{if(a(0)!=0)memory.writeLong(a(0),1);ret(1);});
		def("grSstQueryHardware",(r,c)->{
			int p=a(0);if(p==0){ret(0);return;}
			for(int i=0;i<148;i+=4)memory.writeLong(p+i,0);
			memory.writeLong(p,1);                 // num_sst
			memory.writeLong(p+4,SST_TYPE);        // GR_SSTTYPE_VOODOO / GR_SSTTYPE_Voodoo2
			memory.writeLong(p+8,4);               // fbRam (MB)
			memory.writeLong(p+12,2);              // fbiRev
			memory.writeLong(p+16,2);              // nTexelfx
			memory.writeLong(p+20,0);              // sliDetect
			memory.writeLong(p+24,2);memory.writeLong(p+28,4); // tmuConfig[0]: tmuRev, tmuRam (MB)
			memory.writeLong(p+32,2);memory.writeLong(p+36,4); // tmuConfig[1]
			ret(1);});
		def("grSstSelect",(r,c)->{});
		def("grSstWinOpen",(r,c)->ret(open(a(0),a(1),a(3),a(4))?1:0)); // hWnd, resolution, refresh, colour format, origin, colour buffers, aux buffers
		def("grSstWinClose",(r,c)->close());
		def("grSstControl",(r,c)->ret(1));
		def("grSstScreenWidth",(r,c)->ret(g!=null?g.width:640));
		def("grSstScreenHeight",(r,c)->ret(g!=null?g.height:480));
		def("grSstOrigin",(r,c)->{if(g!=null)g.lowerLeft=a(0)==1;});
		def("grSstIdle",(r,c)->showFront());
		def("grFinish",(r,c)->showFront());
		def("grFlush",(r,c)->showFront());
		def("grSstIsBusy",(r,c)->ret(0));
		def("grSstVRetraceOn",(r,c)->ret(1));
		def("grSstVideoLine",(r,c)->ret(0));
		def("grSstStatus",(r,c)->ret(0x0ffff03f)); // idle, the FIFOs empty
		def("grSstPerfStats",(r,c)->{if(a(0)!=0)for(int i=0;i<20;i+=4)memory.writeLong(a(0)+i,0);});
		def("grSstResetPerfStats",(r,c)->{});
		def("grTriStats",(r,c)->{if(a(0)!=0)memory.writeLong(a(0),g!=null?g.trianglesIn:0);if(a(1)!=0)memory.writeLong(a(1),g!=null?g.trianglesOut:0);});
		def("grResetTriStats",(r,c)->{if(g!=null)g.trianglesIn=g.trianglesOut=0;});
		def("grErrorSetCallback",(r,c)->errorCallback=a(0));
		def("grHints",(r,c)->{if(g!=null&&a(0)==0)g.stwHints=a(1);});
		def("grGammaCorrectionValue",(r,c)->gamma=f(0));
		def("guGammaCorrectionRGB",(r,c)->gamma=(f(0)+f(1)+f(2))/3);
		def("grGlideGetState",(r,c)->{
			if(g==null||a(0)==0)return;
			int id=++stateCount;states.put(id,g.state());
			if(states.size()>256){Integer eldest=states.keySet().iterator().next();states.remove(eldest);}
			memory.writeLong(a(0),STATE_MAGIC);memory.writeLong(a(0)+4,id);});
		def("grGlideSetState",(r,c)->{
			if(g==null||a(0)==0||memory.readLong(a(0))!=STATE_MAGIC)return;
			Object s=states.get(memory.readLong(a(0)+4));if(s!=null)g.state(s);});
		// ---- buffers
		def("grBufferClear",(r,c)->{if(g!=null)g.clear(argb(a(0))&0xffffff|(a(1)&255)<<24,a(2)&0xffff);});
		def("grBufferSwap",(r,c)->{if(g!=null){g.swap();g.frontDrawn=false;present();}});
		def("grBufferNumPending",(r,c)->ret(0));
		def("grRenderBuffer",(r,c)->{if(g!=null){g.renderBuffer(a(0));if(a(0)!=GlideRenderer.BUFFER_FRONT)showFront();}});
		def("grClipWindow",(r,c)->{if(g!=null)g.clipWindow(a(0),a(1),a(2),a(3));});
		def("grColorMask",(r,c)->{if(g!=null){g.rgbMask=a(0)!=0;g.alphaMask=a(1)!=0;}});
		def("grDepthMask",(r,c)->{if(g!=null)g.depthMask=a(0)!=0;});
		def("grDepthBufferMode",(r,c)->{if(g!=null)g.depthMode=a(0);});
		def("grDepthBufferFunction",(r,c)->{if(g!=null)g.depthFunction=a(0)&7;});
		def("grDepthBiasLevel",(r,c)->{if(g!=null)g.depthBias=(short)a(0);});
		def("grDitherMode",(r,c)->{});
		def("grCullMode",(r,c)->{if(g!=null)g.cullMode=a(0);});
		// ---- the pixel pipeline
		def("grColorCombine",(r,c)->{if(g!=null)g.colorCombine=GlideRenderer.combineWord(a(0),a(1),a(2),a(3),a(4)!=0);});
		def("grAlphaCombine",(r,c)->{if(g!=null)g.alphaCombine=GlideRenderer.combineWord(a(0),a(1),a(2),a(3),a(4)!=0);});
		def("guColorCombineFunction",(r,c)->{if(g!=null)colorCombineFunction(a(0));});
		def("guAlphaSource",(r,c)->{if(g!=null)alphaSource(a(0));});
		def("grAlphaControlsITRGBLighting",(r,c)->{});
		def("grConstantColorValue",(r,c)->{if(g!=null)g.constantColor=argb(a(0));});
		def("grConstantColorValue4",(r,c)->{if(g!=null)g.constantColor=byteOf(f(0))<<24|byteOf(f(1))<<16|byteOf(f(2))<<8|byteOf(f(3));});
		def("grAlphaBlendFunction",(r,c)->{if(g!=null){g.rgbSrc=a(0);g.rgbDst=a(1);g.alphaSrc=a(2);g.alphaDst=a(3);}});
		def("grAlphaTestFunction",(r,c)->{if(g!=null)g.alphaFunction=a(0)&7;});
		def("grAlphaTestReferenceValue",(r,c)->{if(g!=null)g.alphaReference=a(0)&255;});
		def("grChromakeyMode",(r,c)->{if(g!=null)g.chromakey=a(0)!=0;});
		def("grChromakeyValue",(r,c)->{if(g!=null)g.chromaKey=argb(a(0))&0xffffff;});
		def("grFogMode",(r,c)->{if(g!=null)g.fogMode=a(0);});
		def("grFogColorValue",(r,c)->{if(g!=null)g.fogColor=argb(a(0))&0xffffff;});
		def("grFogTable",(r,c)->{if(g!=null&&a(0)!=0){byte[] t=memory.readBytes(a(0),64);for(int i=0;i<64;i++)g.fogTable[i]=t[i]&0xff;}});
		def("grDisableAllEffects",(r,c)->{if(g!=null){g.rgbSrc=g.alphaSrc=GlideRenderer.BLEND_ONE;g.rgbDst=g.alphaDst=GlideRenderer.BLEND_ZERO;
			g.alphaFunction=GlideRenderer.CMP_ALWAYS;g.chromakey=false;g.depthMode=GlideRenderer.DEPTH_DISABLE;g.fogMode=GlideRenderer.FOG_DISABLE;}});
		def("guFogTableIndexToW",(r,c)->rt.retD(GlideRenderer.fogTableW(a(0))));
		def("guFogGenerateExp",(r,c)->fogTable(a(0),0,f(0),0));
		def("guFogGenerateExp2",(r,c)->fogTable(a(0),1,f(0),0));
		def("guFogGenerateLinear",(r,c)->fogTable(a(0),2,f(0),f(1)));
		// ---- drawing
		def("grDrawTriangle",(r,c)->triangle(a(0),a(1),a(2)));
		def("grAADrawTriangle",(r,c)->triangle(a(0),a(1),a(2)));
		def("guDrawTriangleWithClip",(r,c)->triangle(a(0),a(1),a(2)));
		def("guAADrawTriangleWithClip",(r,c)->triangle(a(0),a(1),a(2)));
		for(String n:new String[]{"grDrawPolygonVertexList","grDrawPlanarPolygonVertexList","grAADrawPolygonVertexList","guDrawPolygonVertexListWithClip"})
			def(n,(r,c)->polygon(a(0),0,a(1)));
		for(String n:new String[]{"grDrawPolygon","grDrawPlanarPolygon","grAADrawPolygon"})def(n,(r,c)->polygon(a(0),a(1),a(2)));
		def("grDrawPoint",(r,c)->{if(g!=null){vertex(a(0),0);g.point(verts,0);}});
		def("grAADrawPoint",(r,c)->{if(g!=null){vertex(a(0),0);g.point(verts,0);}});
		def("grDrawLine",(r,c)->{if(g!=null){vertex(a(0),0);vertex(a(1),1);g.line(verts,0,GlideRenderer.VERTEX);}});
		def("grAADrawLine",(r,c)->{if(g!=null){vertex(a(0),0);vertex(a(1),1);g.line(verts,0,GlideRenderer.VERTEX);}});
		// ---- textures
		def("grTexMinAddress",(r,c)->ret(0));
		def("grTexMaxAddress",(r,c)->ret(GlideRenderer.Tmu.MEMORY-8));
		def("guTexMemQueryAvail",(r,c)->ret(GlideRenderer.Tmu.MEMORY));
		def("grTexCalcMemRequired",(r,c)->{int s=a(0),b=a(1);ret(GlideRenderer.memRequired(Math.max(s,b)&15,Math.min(s,b)&15,a(2),a(3)&15,GlideRenderer.BOTH));});
		def("grTexTextureMemRequired",(r,c)->{int[] t=texInfo(a(1));ret(GlideRenderer.memRequired(Math.max(t[0],t[1])&15,Math.min(t[0],t[1])&15,t[2],t[3]&15,a(0)&3));});
		def("grTexSource",(r,c)->{if(g!=null&&a(3)!=0){int[] t=texInfo(a(3));g.source(tmu(a(0)),a(1),a(2),t[0],t[1],t[2],t[3]);}});
		def("grTexDownloadMipMap",(r,c)->downloadMipMap(tmu(a(0)),a(1),a(2),a(3)));
		def("grTexDownloadMipMapLevel",(r,c)->downloadLevel(tmu(a(0)),a(1),a(2),a(3),a(4),a(5),a(6),a(7),0,255));
		// (data holds the rows from start on)
		def("grTexDownloadMipMapLevelPartial",(r,c)->downloadLevel(tmu(a(0)),a(1),a(2),a(3),a(4),a(5),a(6),a(7),a(8),a(9)));
		def("grTexDownloadTable",(r,c)->downloadTable(tmu(a(0)),a(1),a(2),0,255));
		def("grTexDownloadTablePartial",(r,c)->downloadTable(tmu(a(0)),a(1),a(2),a(3),a(4)));
		def("grTexNCCTable",(r,c)->{if(g!=null)g.tmus[tmu(a(0))].nccTable=a(1)&1;});
		def("grTexClampMode",(r,c)->{if(g!=null){GlideRenderer.Tmu t=g.tmus[tmu(a(0))];t.clampS=a(1)!=0;t.clampT=a(2)!=0;}});
		def("grTexFilterMode",(r,c)->{if(g!=null){GlideRenderer.Tmu t=g.tmus[tmu(a(0))];t.minLinear=a(1)!=0;t.magLinear=a(2)!=0;}});
		def("grTexMipMapMode",(r,c)->{if(g!=null){GlideRenderer.Tmu t=g.tmus[tmu(a(0))];t.mipmapMode=a(1);t.lodBlend=a(2)!=0;}});
		def("grTexLodBiasValue",(r,c)->{if(g!=null)g.tmus[tmu(a(0))].lodBias=Math.max(-8,Math.min(7.75f,f(0)));});
		def("grTexCombine",(r,c)->{if(g!=null)g.tmus[tmu(a(0))].combine=GlideRenderer.texCombineWord(a(1),a(2),a(3),a(4),a(5)!=0,a(6)!=0);});
		def("grTexCombineFunction",(r,c)->{if(g!=null)texCombineFunction(tmu(a(0)),a(1));});
		def("guTexCombineFunction",(r,c)->{if(g!=null)texCombineFunction(tmu(a(0)),a(1));});
		def("grTexDetailControl",(r,c)->{});
		def("grTexMultibase",(r,c)->{if(a(1)!=0&&warned.add("grTexMultibase"))System.err.println("[glide] grTexMultibase is not supported (ignored)");});
		def("grTexMultibaseAddress",(r,c)->{});
		// ---- the linear frame buffer
		def("grLfbLock",(r,c)->ret(lfbLock(a(0),a(1),a(2),a(3),a(5))));
		def("grLfbUnlock",(r,c)->ret(lfbUnlock(a(0),a(1))));
		def("grLfbReadRegion",(r,c)->ret(lfbReadRegion(a(0),a(1),a(2),a(3),a(4),a(5),a(6))));
		def("grLfbWriteRegion",(r,c)->ret(lfbWriteRegion(a(0),a(1),a(2),a(3),a(4),a(5),a(6),a(7))));
		def("grLfbConstantAlpha",(r,c)->lfbConstantAlpha=a(0)&255);
		def("grLfbConstantDepth",(r,c)->lfbConstantDepth=a(0)&0xffff);
		def("grLfbWriteColorFormat",(r,c)->lfbColorFormat=a(0)&3);
		def("grLfbWriteColorSwizzle",(r,c)->{});
		// ---- utilities
		def("guEndianSwapWords",(r,c)->ret(a(0)<<16|a(0)>>>16));
		def("guEndianSwapBytes",(r,c)->ret((a(0)&0xff)<<8|a(0)>>>8&0xff));
		ignored("grCheckForRoom","grGlideShamelessPlug","grSplash","grLoadGammaTable","grLfbBypassMode","grLfbOrigin","grLfbWriteMode");
		def("guTexMemReset",(r,c)->{});
		def("guTexAllocateMemory",(r,c)->{if(warned.add("guTexAllocateMemory"))System.err.println("[glide] guTexAllocateMemory is not supported");ret(-1);});
		def("guTexGetCurrentMipMap",(r,c)->ret(-1));
		unsupported("guTexChangeAttributes","guTexGetMipMapInfo","guTexDownloadMipMap","guTexDownloadMipMapLevel","guTexSource",
			"guEncodeRLE16","guTexCreateColorMipMap","gu3dfGetInfo","gu3dfLoad","ConvertAndDownloadRle");
	}
	private static int byteOf(float v){return v<=0?0:v>=255?255:(int)(v+0.5f);}

	/** guFogGenerateExp (kind 0: 1 - e^(-density w)), Exp2 (1: 1 - e^(-(density w)^2)), Linear (2: w from near to far) */
	private void fogTable(int table,int kind,float a,float b) throws M68kCpuException {
		if(table==0)return;
		for(int i=0;i<64;i++){
			double w=GlideRenderer.fogTableW(i),f;
			if(kind==0)f=1-Math.exp(-a*w);else if(kind==1)f=1-Math.exp(-(a*w)*(a*w));else f=b>a?(w-a)/(b-a):1;
			memory.writeByte(table+i,(int)Math.round(Math.max(0,Math.min(1,f))*255));
		}
	}

	// ---- the gu shorthands, as the combine units they stand for

	private void colorCombineFunction(int fnc){
		final int ZERO=GlideRenderer.FUNCTION_ZERO,LOCAL=GlideRenderer.FUNCTION_LOCAL,SO=GlideRenderer.FUNCTION_SCALE_OTHER,SOAL=GlideRenderer.FUNCTION_SCALE_OTHER_ADD_LOCAL,
			SOALA=GlideRenderer.FUNCTION_SCALE_OTHER_ADD_LOCAL_ALPHA,SOML=GlideRenderer.FUNCTION_SCALE_OTHER_MINUS_LOCAL,BLEND=GlideRenderer.FUNCTION_BLEND;
		final int F0=GlideRenderer.FACTOR_ZERO,FL=GlideRenderer.FACTOR_LOCAL,FLA=GlideRenderer.FACTOR_LOCAL_ALPHA,FTA=GlideRenderer.FACTOR_TEXTURE_ALPHA,F1=GlideRenderer.FACTOR_ONE;
		final int IT=GlideRenderer.LOCAL_ITERATED,CONST=GlideRenderer.LOCAL_CONSTANT,OIT=GlideRenderer.OTHER_ITERATED,OTEX=GlideRenderer.OTHER_TEXTURE,OCONST=GlideRenderer.OTHER_CONSTANT;
		int w;
		switch(fnc){
			case 0:w=GlideRenderer.combineWord(ZERO,F0,IT,OIT,false);break;                 // ZERO
			case 1:w=GlideRenderer.combineWord(LOCAL,F0,CONST,OCONST,false);break;          // CCRGB
			case 2:case 3:w=GlideRenderer.combineWord(LOCAL,F0,IT,OIT,false);break;         // ITRGB (_DELTA0)
			case 4:w=GlideRenderer.combineWord(SO,F1,IT,OTEX,false);break;                  // DECAL_TEXTURE
			case 5:w=GlideRenderer.combineWord(SO,FL,CONST,OTEX,false);break;               // TEXTURE_TIMES_CCRGB
			case 6:case 7:w=GlideRenderer.combineWord(SO,FL,IT,OTEX,false);break;           // TEXTURE_TIMES_ITRGB (_DELTA0)
			case 8:w=GlideRenderer.combineWord(SOALA,FL,IT,OTEX,false);break;               // TEXTURE_TIMES_ITRGB_ADD_ALPHA
			case 9:w=GlideRenderer.combineWord(SO,FLA,IT,OTEX,false);break;                 // TEXTURE_TIMES_ALPHA
			case 10:w=GlideRenderer.combineWord(SOAL,FLA,IT,OTEX,false);break;              // TEXTURE_TIMES_ALPHA_ADD_ITRGB
			case 11:w=GlideRenderer.combineWord(SOAL,F1,IT,OTEX,false);break;               // TEXTURE_ADD_ITRGB
			case 12:w=GlideRenderer.combineWord(SOML,F1,IT,OTEX,false);break;               // TEXTURE_SUB_ITRGB
			case 13:w=GlideRenderer.combineWord(BLEND,FTA,IT,OCONST,false);break;           // CCRGB_BLEND_ITRGB_ON_TEXALPHA
			case 14:w=GlideRenderer.combineWord(SOALA,FL,IT,OTEX,false);break;              // DIFF_SPEC_A
			case 15:w=GlideRenderer.combineWord(SOAL,FLA,IT,OTEX,false);break;              // DIFF_SPEC_B
			case 16:w=GlideRenderer.combineWord(ZERO,F0,IT,OIT,true);break;                 // ONE
			default:return;
		}
		g.colorCombine=w;
	}
	private void alphaSource(int mode){
		final int LOCAL=GlideRenderer.FUNCTION_LOCAL,SO=GlideRenderer.FUNCTION_SCALE_OTHER;
		int w;
		switch(mode){
			case 0:w=GlideRenderer.combineWord(LOCAL,GlideRenderer.FACTOR_ZERO,GlideRenderer.LOCAL_CONSTANT,GlideRenderer.OTHER_CONSTANT,false);break;   // CC_ALPHA
			case 1:w=GlideRenderer.combineWord(LOCAL,GlideRenderer.FACTOR_ZERO,GlideRenderer.LOCAL_ITERATED,GlideRenderer.OTHER_ITERATED,false);break;   // ITERATED_ALPHA
			case 2:w=GlideRenderer.combineWord(SO,GlideRenderer.FACTOR_ONE,GlideRenderer.LOCAL_CONSTANT,GlideRenderer.OTHER_TEXTURE,false);break;       // TEXTURE_ALPHA
			case 3:w=GlideRenderer.combineWord(SO,GlideRenderer.FACTOR_LOCAL,GlideRenderer.LOCAL_ITERATED,GlideRenderer.OTHER_TEXTURE,false);break;     // TEXTURE_ALPHA_TIMES_ITERATED_ALPHA
			default:return;
		}
		g.alphaCombine=w;
	}
	private void texCombineFunction(int tmu,int fnc){
		final int ZERO=GlideRenderer.FUNCTION_ZERO,LOCAL=GlideRenderer.FUNCTION_LOCAL,SO=GlideRenderer.FUNCTION_SCALE_OTHER,SOAL=GlideRenderer.FUNCTION_SCALE_OTHER_ADD_LOCAL,
			SOML=GlideRenderer.FUNCTION_SCALE_OTHER_MINUS_LOCAL,BLEND=GlideRenderer.FUNCTION_BLEND;
		final int F0=GlideRenderer.FACTOR_ZERO,FL=GlideRenderer.FACTOR_LOCAL,FLA=GlideRenderer.FACTOR_LOCAL_ALPHA,F1=GlideRenderer.FACTOR_ONE,
			FD=GlideRenderer.FACTOR_DETAIL,F1D=GlideRenderer.FACTOR_ONE_MINUS_DETAIL,FLOD=GlideRenderer.FACTOR_LOD_FRACTION,F1LOD=GlideRenderer.FACTOR_ONE_MINUS_LOD_FRACTION;
		int w;
		switch(fnc){
			case 0:w=GlideRenderer.texCombineWord(ZERO,F0,ZERO,F0,false,false);break;      // ZERO
			case 1:w=GlideRenderer.texCombineWord(LOCAL,F0,LOCAL,F0,false,false);break;    // DECAL
			case 2:w=GlideRenderer.texCombineWord(SO,F1,SO,F1,false,false);break;          // OTHER
			case 3:w=GlideRenderer.texCombineWord(SOAL,F1,SOAL,F1,false,false);break;      // ADD
			case 4:w=GlideRenderer.texCombineWord(SO,FL,SO,FLA,false,false);break;         // MULTIPLY
			case 5:w=GlideRenderer.texCombineWord(SOML,F1,SOML,F1,false,false);break;      // SUBTRACT
			case 6:w=GlideRenderer.texCombineWord(BLEND,F1D,BLEND,F1D,false,false);break;  // DETAIL
			case 7:w=GlideRenderer.texCombineWord(BLEND,FD,BLEND,FD,false,false);break;    // DETAIL_OTHER
			case 8:w=GlideRenderer.texCombineWord(BLEND,F1LOD,BLEND,F1LOD,false,false);break; // TRILINEAR_ODD
			case 9:w=GlideRenderer.texCombineWord(BLEND,FLOD,BLEND,FLOD,false,false);break;   // TRILINEAR_EVEN
			case 10:w=GlideRenderer.texCombineWord(ZERO,F0,ZERO,F0,true,true);break;       // ONE
			default:return;
		}
		g.tmus[tmu].combine=w;
	}
}
