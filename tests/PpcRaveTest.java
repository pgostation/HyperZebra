import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * QuickDraw 3D RAVE (PpcRave / RaveRenderer): scenes drawn into memory draw contexts through the library's exported
 * functions and the draw context's methods, as a PowerPC program calls them, with pixels checked. With -Dhzrave.real=FILE
 * naming the real QuickDraw 3D RAVE extension (opt-in: it is never looked for), each scene is drawn by its software engine
 * too and the pixels are compared (-Dhzrave.out=DIR writes both images). Headless.
 */
public final class PpcRaveTest {
	static final int W=96,H=96;
	/** A RAVE library to call: ours (native transition vectors) or the real one's exports. */
	interface Lib { int tv(String name) throws Exception; String name(); }

	static PpcCarbonHarness h;static M68kMemory m;
	static int call(Lib lib,String name,int... a) throws Exception {return h.rt.cpu.call(lib.tv(name),a);}
	static int method(int ctx,int index) throws Exception {return m.readLong(ctx+8+4*index);}
	static void setInt(int ctx,int tag,int v) throws Exception {h.rt.cpu.call(method(ctx,1),ctx,tag,v);}
	static void setFloat(int ctx,int tag,float v) throws Exception {h.rt.cpu.call(method(ctx,0),new int[]{ctx,tag},new double[]{v});}
	static void setPtr(int ctx,int tag,int p) throws Exception {h.rt.cpu.call(method(ctx,2),ctx,tag,p);}
	static int floats(float... f) throws Exception {int p=h.alloc(4*f.length);for(int i=0;i<f.length;i++)m.writeLong(p+4*i,Float.floatToIntBits(f[i]));return p;}
	/** A TQAVGouraud. */
	static int vg(float x,float y,float z,float invW,float r,float g,float b,float a) throws Exception {return floats(x,y,z,invW,r,g,b,a);}
	/** A TQAVTexture (colour white, kd 1, ks 0). */
	static int vt(float x,float y,float z,float invW,float u,float v,float a) throws Exception {return floats(x,y,z,invW,1,1,1,a,u*invW,v*invW,1,1,1,0,0,0);}
	static int vtk(float x,float y,float z,float invW,float u,float v,float kr,float kg,float kb) throws Exception {return floats(x,y,z,invW,1,1,1,1,u*invW,v*invW,kr,kg,kb,0,0,0);}

	/** A scene: draws into a context of the library (between renderStart and renderEnd). */
	interface Scene { void draw(Lib lib,int engine,int ctx) throws Exception; }
	/** A scene; {@code compare}: whether the software engine has what it uses (it has no blending, PerspectiveZ, line width or
	 *  colour modulation - our engine does, as the accelerators did - so those scenes are only drawn). */
	static final class Named { final String name;final Scene s;final int flags;boolean compare=true;Named(String n,int flags,Scene s){name=n;this.s=s;this.flags=flags;}
		Named own(){compare=false;return this;} }

	/** Draws a scene into a fresh 96x96 ARGB32 memory context of {@code lib}; the pixels, or null when the engine refused. */
	static int[] render(Lib lib,Named sc) throws Exception {
		int buf=h.alloc(W*H*4);
		for(int i=0;i<W*H;i++)m.writeLong(buf+4*i,0x11223344);
		int dev=h.alloc(24);m.writeLong(dev,0);m.writeLong(dev+4,W*4);m.writeLong(dev+8,4);m.writeLong(dev+12,W);m.writeLong(dev+16,H);m.writeLong(dev+20,buf);
		int engine=call(lib,"QADeviceGetFirstEngine",dev);
		if(engine==0)return null;
		int rect=h.alloc(16);m.writeLong(rect,0);m.writeLong(rect+4,W);m.writeLong(rect+8,0);m.writeLong(rect+12,H);
		int out=h.alloc(4);
		int err=call(lib,"QADrawContextNew",dev,rect,0,engine,sc.flags,out);
		if(err!=0)throw new AssertionError(lib.name()+" "+sc.name+": QADrawContextNew "+err);
		int ctx=m.readLong(out);
		setFloat(ctx,1,1);setFloat(ctx,2,0.1f);setFloat(ctx,3,0.2f);setFloat(ctx,4,0.3f); // background
		h.rt.cpu.call(method(ctx,13),ctx,0,0);
		sc.s.draw(lib,engine,ctx);
		h.rt.cpu.call(method(ctx,14),ctx,0);
		call(lib,"QADrawContextDelete",ctx);
		int[] px=new int[W*H];for(int i=0;i<W*H;i++)px[i]=m.readLong(buf+4*i);
		return px;
	}

	static int texture(Lib lib,int engine,int pixelType,int w,int hgt,int[] argb,int flags) throws Exception {
		int bpp=pixelType==1||pixelType==2?2:4;int px=h.alloc(w*hgt*bpp);
		for(int i=0;i<w*hgt;i++){int c=argb[i];
			if(bpp==4)m.writeLong(px+4*i,c);
			else m.writeWord(px+2*i,((c>>>24)>=128?0x8000:0)|((c>>>19)&31)<<10|((c>>>11)&31)<<5|(c>>>3)&31);}
		int img=h.alloc(16);m.writeLong(img,w);m.writeLong(img+4,hgt);m.writeLong(img+8,w*bpp);m.writeLong(img+12,px);
		int out=h.alloc(4);int err=call(lib,"QATextureNew",engine,flags,pixelType,img,out);
		if(err!=0)throw new AssertionError(lib.name()+": QATextureNew "+err);
		return m.readLong(out);
	}
	/** A 4x4 texture: red top-left quadrant, green top-right, blue bottom-left, white bottom-right (rows top down). */
	static final int[] QUADRANTS=new int[16];
	static{for(int y=0;y<4;y++)for(int x=0;x<4;x++)QUADRANTS[y*4+x]=0xff000000|(y<2?(x<2?0xff0000:0x00ff00):(x<2?0x0000ff:0xffffff));}

	static List<Named> scenes(){
		List<Named> l=new ArrayList<Named>();
		l.add(new Named("gouraud",0,(lib,e,ctx)->{
			h.rt.cpu.call(method(ctx,8),ctx,vg(10,5,0.5f,1,1,0,0,1),vg(85,30,0.5f,1,0,1,0,1),vg(30,90,0.5f,1,0,0,1,1),0);}));
		l.add(new Named("pixel-rule",0,(lib,e,ctx)->{ // a square of two triangles on pixel boundaries, one on centres
			h.rt.cpu.call(method(ctx,8),ctx,vg(10,10,0.5f,1,1,1,1,1),vg(20,10,0.5f,1,1,1,1,1),vg(20,20,0.5f,1,1,1,1,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(10,10,0.5f,1,1,1,1,1),vg(20,20,0.5f,1,1,1,1,1),vg(10,20,0.5f,1,1,1,1,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(30.5f,10.5f,0.5f,1,1,1,0,1),vg(40.5f,10.5f,0.5f,1,1,1,0,1),vg(40.5f,20.5f,0.5f,1,1,1,0,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(30.5f,10.5f,0.5f,1,1,1,0,1),vg(40.5f,20.5f,0.5f,1,1,1,0,1),vg(30.5f,20.5f,0.5f,1,1,1,0,1),0);}));
		l.add(new Named("texture-orientation",0,(lib,e,ctx)->{
			int t=texture(lib,e,4,4,4,QUADRANTS,0);setPtr(ctx,13,t);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(88,8,0.5f,1,1,0,1),vt(88,88,0.5f,1,1,1,1),0);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(88,88,0.5f,1,1,1,1),vt(8,88,0.5f,1,0,1,1),0);}));
		l.add(new Named("texture-rgb16-modulate",0,(lib,e,ctx)->{
			int t=texture(lib,e,1,4,4,QUADRANTS,0);setPtr(ctx,13,t);setInt(ctx,12,1);
			h.rt.cpu.call(method(ctx,9),ctx,vtk(8,8,0.5f,1,0,0,1,1,1),vtk(88,8,0.5f,1,2,0,0.5f,0.5f,0.5f),vtk(88,88,0.5f,1,2,2,0.25f,0.25f,0.25f),0);}));
		l.add(new Named("texture-colour-modulate",0,(lib,e,ctx)->{
			int t=texture(lib,e,1,4,4,QUADRANTS,0);setPtr(ctx,13,t);setInt(ctx,12,1);
			h.rt.cpu.call(method(ctx,9),ctx,vtk(8,8,0.5f,1,0,0,1,0.5f,0.25f),vtk(88,8,0.5f,1,2,0,1,0.5f,0.25f),vtk(88,88,0.5f,1,2,2,0.5f,1,1),0);}).own());
		l.add(new Named("texture-perspective",0,(lib,e,ctx)->{
			int t=texture(lib,e,4,4,4,QUADRANTS,0);setPtr(ctx,13,t);setInt(ctx,10,1);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(88,8,0.5f,1,1,0,1),vt(70,70,0.5f,0.25f,1,1,1),0);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(70,70,0.5f,0.25f,1,1,1),vt(26,70,0.5f,0.25f,0,1,1),0);}));
		l.add(new Named("zbuffer",0,(lib,e,ctx)->{
			h.rt.cpu.call(method(ctx,8),ctx,vg(5,5,0.3f,1,1,0,0,1),vg(80,10,0.3f,1,1,0,0,1),vg(20,80,0.7f,1,1,0,0,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(90,90,0.5f,1,0,1,0,1),vg(10,60,0.5f,1,0,1,0,1),vg(60,5,0.5f,1,0,1,0,1),0);}));
		l.add(new Named("perspective-z",0,(lib,e,ctx)->{
			setInt(ctx,10,1);
			h.rt.cpu.call(method(ctx,8),ctx,vg(5,5,0.9f,2,1,0,0,1),vg(80,10,0.9f,2,1,0,0,1),vg(20,80,0.9f,0.2f,1,0,0,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(90,90,0.1f,1,0,1,0,1),vg(10,60,0.1f,1,0,1,0,1),vg(60,5,0.1f,1,0,1,0,1),0);}).own());
		l.add(new Named("transparent",0,(lib,e,ctx)->{
			h.rt.cpu.call(method(ctx,8),ctx,vg(5,5,0.5f,1,1,1,0,1),vg(90,5,0.5f,1,1,1,0,1),vg(5,90,0.5f,1,1,1,0,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(90,90,0.4f,1,0,0,0.5f,0.5f),vg(10,40,0.4f,1,0,0,0.5f,0.5f),vg(40,10,0.4f,1,0,0,0.5f,0.5f),0);}).own());
		l.add(new Named("transparent-interpolate",0,(lib,e,ctx)->{
			setInt(ctx,9,1);
			h.rt.cpu.call(method(ctx,8),ctx,vg(5,5,0.5f,1,1,1,0,1),vg(90,5,0.5f,1,1,1,0,1),vg(5,90,0.5f,1,1,1,0,1),0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(90,90,0.4f,1,0,0,1,0.5f),vg(10,40,0.4f,1,0,0,1,0.5f),vg(40,10,0.4f,1,0,0,1,0.5f),0);}).own());
		l.add(new Named("alpha-texel-depth",0,(lib,e,ctx)->{ // texels with alpha 0 in front: do they hide what comes after?
			int[] a=new int[16];for(int i=0;i<16;i++)a[i]=(i%4<2)?0x00ff0000:0xffff0000;
			int t=texture(lib,e,2,4,4,a,0);setPtr(ctx,13,t);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.2f,1,0,0,1),vt(88,8,0.2f,1,1,0,1),vt(88,88,0.2f,1,1,1,1),0);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.2f,1,0,0,1),vt(88,88,0.2f,1,1,1,1),vt(8,88,0.2f,1,0,1,1),0);
			setPtr(ctx,13,0);
			h.rt.cpu.call(method(ctx,8),ctx,vg(0,0,0.6f,1,0,1,0,1),vg(96,0,0.6f,1,0,1,0,1),vg(48,96,0.6f,1,0,1,0,1),0);}));
		l.add(new Named("lines-points",0,(lib,e,ctx)->{
			h.rt.cpu.call(method(ctx,7),ctx,vg(5,5,0.5f,1,1,1,1,1),vg(90,40,0.5f,1,1,0,0,1));
			h.rt.cpu.call(method(ctx,7),ctx,vg(5,50,0.5f,1,0,1,0,1),vg(40,90,0.5f,1,0,1,0,1));
			setFloat(ctx,5,4);
			h.rt.cpu.call(method(ctx,7),ctx,vg(50,50,0.5f,1,1,1,0,1),vg(90,85,0.5f,1,1,1,0,1));
			h.rt.cpu.call(method(ctx,6),ctx,vg(20,30,0.5f,1,0,1,1,1));
			setFloat(ctx,5,1);
			h.rt.cpu.call(method(ctx,6),ctx,vg(30,30,0.5f,1,0,1,1,1));}).own());
		l.add(new Named("lines-thin",0,(lib,e,ctx)->{
			h.rt.cpu.call(method(ctx,7),ctx,vg(5,5,0.5f,1,1,1,1,1),vg(90,40,0.5f,1,1,0,0,1));
			h.rt.cpu.call(method(ctx,7),ctx,vg(5,50,0.5f,1,0,1,0,1),vg(40,90,0.5f,1,0,1,0,1));
			h.rt.cpu.call(method(ctx,7),ctx,vg(60,90,0.5f,1,0,1,1,1),vg(60,50,0.5f,1,0,1,1,1));
			h.rt.cpu.call(method(ctx,7),ctx,vg(50,70,0.5f,1,1,0,1,1),vg(90,70,0.5f,1,1,0,1,1));
			h.rt.cpu.call(method(ctx,6),ctx,vg(20,30,0.5f,1,0,1,1,1));}));
		l.add(new Named("trimesh",0,(lib,e,ctx)->{
			int v=floats(10,10,0.5f,1,1,0,0,1, 80,10,0.5f,1,0,1,0,1, 80,80,0.5f,1,0,0,1,1, 10,80,0.5f,1,1,1,0,1);
			h.rt.cpu.call(method(ctx,18),ctx,4,v);
			int tris=h.alloc(32);int[] t={0,0,1,2,0,0,2,3};for(int i=0;i<8;i++)m.writeLong(tris+4*i,t[i]);
			h.rt.cpu.call(method(ctx,20),ctx,2,tris);}));
		l.add(new Named("colour-table",0,(lib,e,ctx)->{ // CL8 texture, a table bound afterwards
			int px=h.alloc(16);for(int i=0;i<16;i++)m.writeByte(px+i,(i/4<2)?(i%4<2?1:2):(i%4<2?3:4));
			int img=h.alloc(16);m.writeLong(img,4);m.writeLong(img+4,4);m.writeLong(img+8,4);m.writeLong(img+12,px);
			int out=h.alloc(4);int err=call(lib,"QATextureNew",e,0,6,img,out);if(err!=0)throw new AssertionError(lib.name()+": QATextureNew CL8 "+err);
			int t=m.readLong(out);
			int tab=h.alloc(1024);m.writeLong(tab+4,0xff0000);m.writeLong(tab+8,0x00ff00);m.writeLong(tab+12,0x0000ff);m.writeLong(tab+16,0xffffff);
			int tout=h.alloc(4);err=call(lib,"QAColorTableNew",e,0,tab,0,tout);if(err!=0)throw new AssertionError(lib.name()+": QAColorTableNew "+err);
			err=call(lib,"QATextureBindColorTable",e,t,m.readLong(tout));if(err!=0)throw new AssertionError(lib.name()+": QATextureBindColorTable "+err);
			setPtr(ctx,13,t);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(88,8,0.5f,1,1,0,1),vt(88,88,0.5f,1,1,1,1),0);
			h.rt.cpu.call(method(ctx,9),ctx,vt(8,8,0.5f,1,0,0,1),vt(88,88,0.5f,1,1,1,1),vt(8,88,0.5f,1,0,1,1),0);}));
		l.add(new Named("fan-strip",0,(lib,e,ctx)->{ // QADrawVGouraud: a fan (a pentagon) and a strip
			int fan=floats(30,30,0.5f,1,1,0,0,1, 30,5,0.5f,1,1,0,0,1, 55,20,0.5f,1,0,1,0,1, 50,50,0.5f,1,0,0,1,1, 10,50,0.5f,1,1,1,0,1, 5,20,0.5f,1,0,1,1,1);
			h.rt.cpu.call(method(ctx,10),ctx,6,5,fan,0);
			int strip=floats(60,60,0.5f,1,1,1,1,1, 90,60,0.5f,1,1,1,1,1, 60,90,0.5f,1,1,0,1,1, 90,90,0.5f,1,1,0,1,1);
			h.rt.cpu.call(method(ctx,10),ctx,4,4,strip,0);}));
		l.add(new Named("bitmap",0,(lib,e,ctx)->{ // an ARGB32 bitmap with transparent pixels
			int bw=8;int px=h.alloc(bw*bw*4);for(int i=0;i<bw*bw;i++)m.writeLong(px+4*i,(i%bw+i/bw)%2==0?0xffff8000:0x00000000);
			int img=h.alloc(16);m.writeLong(img,bw);m.writeLong(img+4,bw);m.writeLong(img+8,bw*4);m.writeLong(img+12,px);
			int out=h.alloc(4);int err=call(lib,"QABitmapNew",e,0,4,img,out);if(err!=0)throw new AssertionError(lib.name()+": QABitmapNew "+err);
			h.rt.cpu.call(method(ctx,12),ctx,vg(20,20,0.5f,1,1,1,1,1),m.readLong(out));}));
		l.add(new Named("mipmap",0,(lib,e,ctx)->{ // a mipmapped texture (8x8 red, 4x4 green, 2x2 blue, 1x1 white), large and small
			int[] cols={0xffff0000,0xff00ff00,0xff0000ff,0xffffffff};int img=h.alloc(64);
			for(int lv=0,sz=8;lv<4;lv++,sz/=2){int px=h.alloc(sz*sz*4);for(int i=0;i<sz*sz;i++)m.writeLong(px+4*i,cols[lv]);
				m.writeLong(img+16*lv,sz);m.writeLong(img+16*lv+4,sz);m.writeLong(img+16*lv+8,sz*4);m.writeLong(img+16*lv+12,px);}
			int out=h.alloc(4);int err=call(lib,"QATextureNew",e,2,4,img,out);if(err!=0)throw new AssertionError(lib.name()+": QATextureNew mipmap "+err);
			setPtr(ctx,13,m.readLong(out));
			h.rt.cpu.call(method(ctx,9),ctx,vt(4,4,0.5f,1,0,0,1),vt(60,4,0.5f,1,1,0,1),vt(4,60,0.5f,1,0,1,1),0);          // 8 texels over 56 pixels: level 0
			h.rt.cpu.call(method(ctx,9),ctx,vt(70,70,0.5f,1,0,0,1),vt(94,70,0.5f,1,8,0,1),vt(70,94,0.5f,1,0,8,1),0);        // 64 texels over 24: level 2
		}));
		return l;
	}

	/** Native on the left, Apple's on the right, three times the size. */
	/** Pixels each scene must have in our engine (x, y, RGB), within 12 per channel: engine-independent checks. */
	static final java.util.Map<String,int[][]> EXPECT=new java.util.HashMap<String,int[][]>();
	static{
		EXPECT.put("gouraud",new int[][]{{2,2,0x19334c},{40,40,0x5d5051}});               // background (0.1 is 25); barycentric .37 .32 .32
		EXPECT.put("pixel-rule",new int[][]{{10,10,0xffffff},{19,19,0xffffff},{20,20,0x19334c},{9,15,0x19334c},{30,11,0xffff00},{39,20,0xffff00},{40,15,0x19334c},{35,10,0x19334c}}); // (x+0.5, y) inside
		EXPECT.put("texture-orientation",new int[][]{{12,12,0x0000ff},{84,12,0xffffff},{12,84,0xff0000},{84,84,0x00ff00}}); // v runs up from the image's bottom row
		EXPECT.put("texture-rgb16-modulate",new int[][]{{12,10,0x0000f7},{60,12,0x0000a8}}); // blue texels times kd
		EXPECT.put("texture-colour-modulate",new int[][]{{12,10,0x000044}});
		EXPECT.put("zbuffer",new int[][]{{40,30,0xff0000},{50,60,0x00ff00}});
		EXPECT.put("perspective-z",new int[][]{{40,20,0xff0000},{30,60,0x00ff00}});         // invW decides: the red triangle's top is nearer
		EXPECT.put("transparent",new int[][]{{40,30,0x7f7f7f},{70,70,0x0c19a5}});            // premultiplied: (1-a)*dst + src
		EXPECT.put("transparent-interpolate",new int[][]{{40,30,0x7f7f7f},{70,70,0x0c19a5}}); // a*src + (1-a)*dst
		EXPECT.put("alpha-texel-depth",new int[][]{{20,40,0x00ff00},{70,40,0xff0000}});      // alpha 0 texels leave colour and depth alone
		EXPECT.put("lines-points",new int[][]{{20,30,0x00ffff},{21,31,0x00ffff},{22,32,0x19334c},{30,30,0x00ffff},{31,30,0x19334c}}); // a 4-pixel point, a 1-pixel one
		EXPECT.put("colour-table",new int[][]{{12,12,0x0000ff},{84,12,0xffffff},{12,84,0xff0000},{84,84,0x00ff00}});
		EXPECT.put("fan-strip",new int[][]{{30,25,0xff0000},{75,62,0xffeeff},{75,88,0xff11ff}});
		EXPECT.put("bitmap",new int[][]{{20,20,0xff8000},{21,20,0x19334c},{27,27,0xff8000}});
		EXPECT.put("mipmap",new int[][]{{10,10,0xff0000},{74,74,0x0000ff}});  // 2.7 texels a pixel: level 2, texels at least a pixel
		EXPECT.put("trimesh",new int[][]{{45,15,0x7f6d12},{15,45,0xec6d12}});
	}
	static void savePng(File f,int[] a,int[] b) throws Exception {
		int s=3;java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(W*s*2+12,H*s,java.awt.image.BufferedImage.TYPE_INT_RGB);
		for(int k=0;k<2;k++){int[] px=k==0?a:b;if(px==null)continue;
			for(int y=0;y<H*s;y++)for(int x=0;x<W*s;x++)img.setRGB(k*(W*s+12)+x,y,px[(y/s)*W+x/s]);}
		javax.imageio.ImageIO.write(img,"png",f);
	}

	public static void main(String[] args) throws Exception {
		File out=System.getProperty("hzrave.out")==null?null:new File(System.getProperty("hzrave.out"));
		if(out!=null)out.mkdirs();
		PpcCarbonHarness.run("rave",hh->{
			h=hh;m=hh.memory;
			Lib ours=new Lib(){public int tv(String n) throws Exception {return h.rt.nativeSymbol(PpcRave.LIBRARY,n,Pef.CLASS_TVECTOR,false);}public String name(){return "native";}};
			Lib real=null;
			String realName=System.getProperty("hzrave.real");File file=realName==null||realName.isEmpty()?null:new File(realName);
			if(file!=null&&!file.isFile())throw new AssertionError("-Dhzrave.real: no file "+file);
			if(file!=null){byte[] data=PpcRuntime.dataFork(file);final PpcRuntime.Fragment f=h.rt.loadFragment("RAVE real",file,data,0,data.length);
				real=new Lib(){public int tv(String n){return f.exports.get(n);}public String name(){return "Apple";}};}
			else System.out.println("rave: native checks only (-Dhzrave.real=FILE compares with the real QuickDraw 3D RAVE)");
			int failed=0;
			for(Named sc:scenes()){
				int[] a=render(ours,sc);
				if(a==null)throw new AssertionError(sc.name+": no native engine for an ARGB32 memory device");
				int[][] want=EXPECT.get(sc.name);
				if(want!=null&&Boolean.getBoolean("hzrave.print")){for(int[] w:want)System.out.printf("  %s %d,%d = %06X (want %06X)%n",sc.name,w[0],w[1],a[w[1]*W+w[0]]&0xffffff,w[2]);want=null;}
				if(want!=null)for(int[] w:want){int got=a[w[1]*W+w[0]]&0xffffff;
					for(int sh=0;sh<24;sh+=8)if(Math.abs(((got>>>sh)&255)-((w[2]>>>sh)&255))>12)throw new AssertionError(String.format("%s: pixel %d,%d is %06X, want %06X",sc.name,w[0],w[1],got,w[2]));}
				int[] b=real==null?null:render(real,sc);
				if(out!=null)savePng(new File(out,sc.name+".png"),a,b);
				if(real==null)continue;
				if(sc.name.equals(System.getProperty("hzrave.rows"))){int bg=a[0];
					for(int y=0;y<H;y++){StringBuilder sb=new StringBuilder(String.format("row %2d:",y));
						for(int k=0;k<2;k++){int[] px=k==0?a:b;int f=-1,e=-1;for(int x=0;x<W;x++)if(px[y*W+x]!=px[0]){if(f<0)f=x;e=x;}sb.append(String.format("  %2d..%2d",f,e));}
						System.out.println(sb);}}
				int diff=0,maxd=0;
				for(int i=0;i<W*H;i++){int d=0;for(int s=0;s<24;s+=8)d=Math.max(d,Math.abs(((a[i]>>>s)&255)-((b[i]>>>s)&255)));if(d>8)diff++;maxd=Math.max(maxd,d);}
				System.out.printf("rave %-26s %5d pixels differ from the software engine's (max %d)%s%n",sc.name,diff,maxd,sc.compare?"":"  (not compared: it lacks the feature)");
				if(sc.compare&&diff>W*H/20)failed++;
			}
			// the manager: an engine answering as an ATI Rage 128, then Apple's software engine (only the software engine with
			// -Dhzppc.rave.engine=apple)
			int dev=h.alloc(24);m.writeLong(dev,0);m.writeLong(dev+4,64);m.writeLong(dev+8,4);m.writeLong(dev+12,16);m.writeLong(dev+16,16);m.writeLong(dev+20,h.alloc(1024));
			int engine=call(ours,"QADeviceGetFirstEngine",dev);if(engine==0)throw new AssertionError("no engine");
			int resp=h.alloc(64);
			int soft=call(ours,"QADeviceGetNextEngine",dev,engine);
			if(PpcRave.APPLE_SOFTWARE?soft!=0:soft==0)throw new AssertionError("second engine "+Integer.toHexString(soft));
			if(soft!=0){
				if(call(ours,"QADeviceGetNextEngine",dev,soft)!=0)throw new AssertionError("a third engine");
				int[][] sg={{2,0},{3,0},{4,PpcRave.SOFTWARE_REVISION},{1,0},{7,PpcRave.SOFTWARE_TEXTURE_MEMORY},{8,0}};
				for(int[] g:sg){if(call(ours,"QAEngineGestalt",soft,g[0],resp)!=0||m.readLong(resp)!=g[1])throw new AssertionError("software gestalt "+g[0]+": "+m.readLong(resp));}
				call(ours,"QAEngineGestalt",soft,6,resp);if(!PpcRave.SOFTWARE_NAME.equals(h.readC(resp)))throw new AssertionError("software engine name "+h.readC(resp));
				if(call(ours,"QAEngineGestalt",soft,1000,resp)!=6)throw new AssertionError("software engine answers selector 1000");
			}
			int[][] gestalt={{2,PpcRave.VENDOR},{3,PpcRave.ENGINE_ID},{4,PpcRave.REVISION},{5,PpcRave.ENGINE_NAME.length()},{1,PpcRave.FAST_FEATURES}};
			for(int[] g:gestalt){if(call(ours,"QAEngineGestalt",engine,g[0],resp)!=0||m.readLong(resp)!=g[1])throw new AssertionError("gestalt "+g[0]+": "+m.readLong(resp));}
			call(ours,"QAEngineGestalt",engine,6,resp);if(!PpcRave.ENGINE_NAME.equals(h.readC(resp)))throw new AssertionError("engine name "+h.readC(resp));
			call(ours,"QAEngineGestalt",engine,0,resp);if((m.readLong(resp)&0x1e003)!=0x1e003)throw new AssertionError("optional features");
			if(call(ours,"QAEngineGestalt",engine,999,resp)!=6)throw new AssertionError("unknown gestalt");
			if(call(ours,"QAEngineEnable",PpcRave.VENDOR,-1)!=1||call(ours,"QAEngineEnable",PpcRave.VENDOR,PpcRave.ENGINE_ID)!=0)throw new AssertionError("QAEngineEnable");
			m.writeLong(dev+8,6);if(call(ours,"QADeviceGetFirstEngine",dev)!=0)throw new AssertionError("CL8 memory device accepted");
			// a NIL device enumerates every engine (WaterRace asks QADeviceGetFirstEngine(NULL) to see whether RAVE has any engine)
			if(call(ours,"QADeviceGetFirstEngine",0)!=engine||call(ours,"QADeviceGetNextEngine",0,engine)!=soft)throw new AssertionError("NIL device enumeration");
			if(real!=null)System.out.printf("rave: Apple QADeviceGetFirstEngine(NULL) = %08X%n",call(real,"QADeviceGetFirstEngine",0));
			if(failed>0)throw new AssertionError(failed+" scenes differ from QuickDraw 3D's software engine in more than 5% of their pixels");
		});
		System.exit(0);
	}
}
