/**
 * OpenGL for PowerPC programs (PpcOpenGL, GlRenderer). First the pipeline on its own: the pixel coverage rule, depth test,
 * culling, texture orientation and environments, lighting, display lists, clipping, fog and blending. Then the libraries as
 * a PowerPC program calls them (tests/PpcCarbonHarness): AGL pixel format, context and a GWorld as the drawable, drawing,
 * aglSwapBuffers into the GWorld, glGet, pixel transfer, GLU; and Carbon's floating window class, which must not take the
 * activation from the document window (3D Sokoban's toolbar did, and its game window ignored the keyboard). Headless.
 */
public final class PpcOpenGLTest {
	static final int W=32,H=32;

	static void check(String what,boolean ok){if(!ok)throw new AssertionError(what);}
	static void near(String what,int want,int got,int tol){
		for(int s=0;s<24;s+=8)if(Math.abs(((want>>>s)&255)-((got>>>s)&255))>tol)throw new AssertionError(String.format("%s: want %06X got %06X",what,want&0xffffff,got&0xffffff));
	}
	/** Window pixel (x, y), y up. */
	static int px(GlRenderer g,int x,int y){return g.colorBuffer()[(g.height-1-y)*g.width+x]&0xffffff;} // (read back from the graphics card when there is one: tools/wasm-core/gpu3dcheck.sh)
	static GlRenderer fresh(){GlRenderer g=new GlRenderer();g.resize(W,H);g.initialViewport(W,H);g.s.clearColor=new float[]{0,0,0,1};g.clear(GlRenderer.COLOR_BUFFER_BIT|GlRenderer.DEPTH_BUFFER_BIT);return g;}
	/** An orthographic projection with window units (0..W, 0..H). */
	static void pixelOrtho(GlRenderer g){g.matrixMode(GlRenderer.PROJECTION);g.loadIdentity();g.ortho(0,W,0,H,-1,1);g.matrixMode(GlRenderer.MODELVIEW);g.loadIdentity();}
	static void quad(GlRenderer g,float x0,float y0,float x1,float y1,float z){g.begin(GlRenderer.QUADS);g.vertex(x0,y0,z,1);g.vertex(x1,y0,z,1);g.vertex(x1,y1,z,1);g.vertex(x0,y1,z,1);g.end();}

	static void pipeline(){
		// coverage: two triangles sharing a diagonal, drawn with additive blending, cover each pixel exactly once
		GlRenderer g=fresh();pixelOrtho(g);
		g.setCapability(GlRenderer.CAP_BLEND,true);g.s.blendSrc=GlRenderer.ONE;g.s.blendDst=GlRenderer.ONE;
		g.color(0.25f,0.25f,0.25f,1);
		g.begin(GlRenderer.TRIANGLES);g.vertex(4,4,0,1);g.vertex(20,4,0,1);g.vertex(20,20,0,1);g.vertex(4,4,0,1);g.vertex(20,20,0,1);g.vertex(4,20,0,1);g.end();
		for(int y=0;y<H;y++)for(int x=0;x<W;x++){int c=px(g,x,y)&255;boolean inside=x>=4&&x<20&&y>=4&&y<20;
			check("coverage at "+x+","+y+": "+c,inside?c==64:c==0);}

		// depth: the nearer quad wins whatever the order
		g=fresh();pixelOrtho(g);g.setCapability(GlRenderer.CAP_DEPTH_TEST,true);
		g.color(1,0,0,1);quad(g,0,0,16,16,0.5f);  // ortho(.., -1, 1) puts eye z 0.5 at window depth 0.25: nearer
		g.color(0,1,0,1);quad(g,8,8,24,24,-0.5f); // window depth 0.75: farther
		near("depth: red in front",0xff0000,px(g,10,10),0);near("depth: green alone",0x00ff00,px(g,20,20),0);
		g.color(0,0,1,1);quad(g,0,0,32,32,-0.9f); // farthest: hidden where something is
		near("depth: blue behind",0xff0000,px(g,2,2),0);near("depth: blue in the gap",0x0000ff,px(g,28,2),0);

		// culling: a clockwise quad is a back face
		g=fresh();pixelOrtho(g);g.setCapability(GlRenderer.CAP_CULL_FACE,true);g.color(1,1,1,1);
		g.begin(GlRenderer.QUADS);g.vertex(4,4,0,1);g.vertex(4,20,0,1);g.vertex(20,20,0,1);g.vertex(20,4,0,1);g.end();
		near("culled",0,px(g,10,10),0);
		g.s.cullMode=GlRenderer.FRONT;g.begin(GlRenderer.QUADS);g.vertex(4,4,0,1);g.vertex(4,20,0,1);g.vertex(20,20,0,1);g.vertex(20,4,0,1);g.end();
		near("front culling keeps back faces",0xffffff,px(g,10,10),0);

		// textures: a 2x2 image, first row (t = 0) at the bottom of a quad mapped 0..1; modulated by the colour; REPLACE
		g=fresh();pixelOrtho(g);
		int[] names=g.genTextures(1);g.bindTexture(0xDE1,names[0]);
		g.texParameter(0x2801,new float[]{GlRenderer.NEAREST});g.texParameter(0x2800,new float[]{GlRenderer.NEAREST});
		g.texImage(0,GlRenderer.F_RGBA,2,2,new int[]{0xffff0000,0xff00ff00,0xff0000ff,0xffffffff});
		g.setCapability(GlRenderer.CAP_TEXTURE_2D,true);g.color(1,1,1,1);
		g.begin(GlRenderer.QUADS);g.texCoord(0,0,0,0,1);g.vertex(0,0,0,1);g.texCoord(0,1,0,0,1);g.vertex(32,0,0,1);g.texCoord(0,1,1,0,1);g.vertex(32,32,0,1);g.texCoord(0,0,1,0,1);g.vertex(0,32,0,1);g.end();
		near("texel (0,0) bottom left",0xff0000,px(g,4,4),0);near("texel (1,0) bottom right",0x00ff00,px(g,28,4),0);
		near("texel (0,1) top left",0x0000ff,px(g,4,28),0);near("texel (1,1) top right",0xffffff,px(g,28,28),0);
		g.color(0.5f,0.5f,0.5f,1);quad(g,0,0,0,0,0); // (nothing: degenerate)
		g.begin(GlRenderer.QUADS);g.texCoord(0,0.75f,0.75f,0,1);for(int[] v:new int[][]{{0,0},{32,0},{32,32},{0,32}})g.vertex(v[0],v[1],0,1);g.end();
		near("modulate",0x808080,px(g,16,16),1);
		g.texEnv(0x2200,new float[]{GlRenderer.REPLACE});
		g.begin(GlRenderer.QUADS);g.texCoord(0,0.25f,0.25f,0,1);for(int[] v:new int[][]{{0,0},{32,0},{32,32},{0,32}})g.vertex(v[0],v[1],0,1);g.end();
		near("replace",0xff0000,px(g,16,16),0);
		// an incomplete texture (mipmap filter, one level) samples level 0, as the Mac OS 9 drivers did (the spec disables texturing)
		g.texParameter(0x2801,new float[]{GlRenderer.LINEAR_MIPMAP_LINEAR});g.color(1,1,1,1);
		g.begin(GlRenderer.QUADS);g.texCoord(0,0.25f,0.25f,0,1);for(int[] v:new int[][]{{0,0},{32,0},{32,32},{0,32}})g.vertex(v[0],v[1],0,1);g.end();
		near("incomplete texture uses level 0",0xff0000,px(g,16,16),0);
		g.begin(GlRenderer.QUADS);g.texCoord(0,0,0,0,1);g.vertex(0,0,0,1);g.texCoord(0,8,0,0,1);g.vertex(4,0,0,1);g.texCoord(0,8,8,0,1);g.vertex(4,4,0,1);g.texCoord(0,0,8,0,1);g.vertex(0,4,0,1);g.end();
		int min=px(g,2,2);if(min==0||min==0x00ffff)throw new AssertionError("minified incomplete texture not sampled: "+Integer.toHexString(min));
		g.boundTexture().buildMipmaps();
		g.begin(GlRenderer.QUADS);g.texCoord(0,0.25f,0.25f,0,1);for(int[] v:new int[][]{{0,0},{32,0},{32,32},{0,32}})g.vertex(v[0],v[1],0,1);g.end();
		near("mipmapped texture complete again (magnified level 0)",0xff0000,px(g,16,16),0);

		// lighting: a directional light along +z, diffuse white; a face towards it is the material's diffuse colour
		g=fresh();pixelOrtho(g);g.setCapability(GlRenderer.CAP_LIGHTING,true);g.setCapability(GlRenderer.CAP_LIGHT0,true);
		g.lightModel(0xB53,new float[]{0,0,0,1});g.light(GlRenderer.CAP_LIGHT0,GlRenderer.POSITION,new float[]{0,0,1,0});
		g.material(GlRenderer.FRONT_AND_BACK,GlRenderer.AMBIENT,new float[]{0,0,0,1});g.material(GlRenderer.FRONT_AND_BACK,GlRenderer.DIFFUSE,new float[]{0.5f,0.25f,1,1});
		g.normal(0,0,1);quad(g,0,0,16,32,0);
		g.normal(0.6f,0,0.8f);quad(g,16,0,32,32,0); // 0.8 of the light
		near("lit face",0x8040ff,px(g,8,16),1);near("lit at an angle",0x6633cc,px(g,24,16),2);

		// display lists: compile only, then call
		g=fresh();pixelOrtho(g);
		int list=g.genLists(1);g.newList(list,GlRenderer.COMPILE);
		g.submit(gg->gg.color(1,1,0,1));g.submit(gg->quad(gg,0,0,32,32,0));g.endList();
		near("compiled, not drawn",0,px(g,16,16),0);
		g.callList(list);near("list called",0xffff00,px(g,16,16),0);

		// clipping: a perspective triangle crossing the near plane is cut, not lost or wrapped
		g=fresh();g.matrixMode(GlRenderer.PROJECTION);g.loadIdentity();g.frustum(-1,1,-1,1,1,10);g.matrixMode(GlRenderer.MODELVIEW);g.loadIdentity();
		g.color(1,1,1,1);g.begin(GlRenderer.TRIANGLES);g.vertex(-4,-1,-4,1);g.vertex(4,-1,-4,1);g.vertex(0,-1,2,1);g.end(); // a floor reaching behind the eye
		check("near-clipped floor drawn at the bottom",px(g,16,1)==0xffffff);
		check("nothing above the horizon",px(g,16,30)==0);

		// fog: linear from 0 to 10 at distance 5 is half the fog colour
		g=fresh();g.matrixMode(GlRenderer.PROJECTION);g.loadIdentity();g.ortho(-1,1,-1,1,0,20);g.matrixMode(GlRenderer.MODELVIEW);g.loadIdentity();
		g.setCapability(GlRenderer.CAP_FOG,true);g.fog(0xB65,new float[]{GlRenderer.LINEAR});g.fog(0xB63,new float[]{0});g.fog(0xB64,new float[]{10});g.fog(0xB66,new float[]{0,0,1,1});
		g.color(1,0,0,1);g.begin(GlRenderer.QUADS);g.vertex(-1,-1,-5,1);g.vertex(1,-1,-5,1);g.vertex(1,1,-5,1);g.vertex(-1,1,-5,1);g.end();
		near("fog",0x800080,px(g,16,16),2);

		// blending: half-transparent white over black
		g=fresh();pixelOrtho(g);g.setCapability(GlRenderer.CAP_BLEND,true);g.s.blendSrc=GlRenderer.SRC_ALPHA;g.s.blendDst=GlRenderer.ONE_MINUS_SRC_ALPHA;
		g.color(1,1,1,0.5f);quad(g,0,0,32,32,0);near("blend",0x808080,px(g,16,16),1);

		// matrices: push/pop and a rotation of 90 degrees about z
		g=fresh();pixelOrtho(g);g.pushMatrix();g.translate(16,16,0);g.rotate(90,0,0,1);g.color(1,1,1,1);
		g.begin(GlRenderer.TRIANGLES);g.vertex(0,-2,0,1);g.vertex(12,-2,0,1);g.vertex(12,2,0,1);g.end(); // along +x, turned to +y
		g.popMatrix();
		check("rotated up",px(g,16,26)==0xffffff&&px(g,26,16)==0);
		check("matrix popped",g.matrix(GlRenderer.MODELVIEW)[12]==0);
		System.out.println("opengl pipeline: passed");
	}

	// ================================================================== through the libraries

	static PpcCarbonHarness h;
	static int tv(String lib,String n) throws Exception {return h.rt.nativeSymbol(lib,n,Pef.CLASS_TVECTOR,false);}
	static int gl(String n,int... a) throws Exception {return h.rt.cpu.call(tv(PpcOpenGL.LIBRARY,n),a,null);}
	static int glf(String n,int[] a,double... f) throws Exception {return h.rt.cpu.call(tv(PpcOpenGL.LIBRARY,n),a,f);}
	static int glu(String n,int[] a,double... f) throws Exception {return h.rt.cpu.call(tv(PpcOpenGL.UTILITY,n),a,f);}
	/** A call through the context record's dispatch table, as aglMacro.h compiles it. */
	static int disp(int ctx,String name,int[] a,double... f) throws Exception {
		int i=java.util.Arrays.asList(PpcOpenGL.DISPATCH).indexOf(name);h.check("dispatch entry "+name,i>=0);
		return h.rt.cpu.call(h.memory.readLong(ctx+4+4*i),a,f);
	}
	static int ints(int... v) throws Exception {int p=h.alloc(4*Math.max(1,v.length));for(int i=0;i<v.length;i++)h.memory.writeLong(p+4*i,v[i]);return p;}

	static void libraries() throws Exception {
		PpcCarbonHarness.run("opengl",hh->{
			h=hh;M68kMemory m=hh.memory;
			// a 64x48 32-bit GWorld is the drawable (a CGrafPort, as a window's port)
			int out=h.alloc(4),rect=h.alloc(8);m.writeWord(rect+4,48);m.writeWord(rect+6,64);
			h.eq("NewGWorld",0,h.call("NewGWorld",out,32,rect,0,0,0));int gw=m.readLong(out);
			int pm=h.call("GetGWorldPixMap",gw);h.call("LockPixels",pm);int base=h.call("GetPixBaseAddr",pm);int rb=m.readWord(m.readLong(pm)+4)&0x3fff;

			int pf=gl("aglChoosePixelFormat",0,0,ints(PpcOpenGL.AGL_RGBA,PpcOpenGL.AGL_DOUBLEBUFFER,PpcOpenGL.AGL_DEPTH_SIZE,16,PpcOpenGL.AGL_ACCELERATED,0));
			h.check("pixel format",pf!=0);
			int v=h.alloc(4);gl("aglDescribePixelFormat",pf,PpcOpenGL.AGL_RENDERER_ID,v);h.eq("renderer",PpcOpenGL.RENDERER_ID,m.readLong(v));
			h.eq("stereo is refused",0,gl("aglChoosePixelFormat",0,0,ints(PpcOpenGL.AGL_RGBA,PpcOpenGL.AGL_STEREO,0)));
			int ctx=gl("aglCreateContext",pf,0);h.check("context",ctx!=0);
			gl("aglDestroyPixelFormat",pf);
			h.eq("aglSetDrawable",1,gl("aglSetDrawable",ctx,gw)&0xff);
			h.eq("aglSetCurrentContext",1,gl("aglSetCurrentContext",ctx)&0xff);
			h.eq("aglGetCurrentContext",ctx,gl("aglGetCurrentContext"));
			int vp=h.alloc(16);gl("glGetIntegerv",0x0BA2,vp);
			h.eq("viewport width",64,m.readLong(vp+8));h.eq("viewport height",48,m.readLong(vp+12));
			h.eq("vendor","ATI Technologies Inc.",h.readC(gl("glGetString",0x1F00)));
			h.check("extensions",h.readC(gl("glGetString",0x1F03)).contains("GL_ARB_multitexture"));

			// a green clear, a red triangle in the left half (perspective, depth test), shown with aglSwapBuffers
			glf("glClearColor",new int[0],0,1,0,1);gl("glEnable",0x0B71);
			gl("glClear",0x4000|0x100);
			gl("glMatrixMode",0x1701);gl("glLoadIdentity");glu("gluPerspective",new int[0],90,64.0/48,0.5,10);
			gl("glMatrixMode",0x1700);gl("glLoadIdentity");glu("gluLookAt",new int[0],0,0,1, 0,0,0, 0,1,0);
			gl("glBegin",4);glf("glColor3f",new int[0],1,0,0);
			glf("glVertex3f",new int[0],-1,-0.5,0);glf("glVertex3f",new int[0],0,-0.5,0);glf("glVertex3f",new int[0],-0.5,0.5,0);gl("glEnd");
			h.eq("no error",0,gl("glGetError"));
			gl("aglSwapBuffers",ctx);
			int bg=m.readLong(base+10*rb+60*4)&0xffffff,tri=m.readLong(base+30*rb+16*4)&0xffffff; // GWorld rows top first
			h.eq("cleared to green",0x00ff00,bg);h.eq("triangle in the GWorld",0xff0000,tri);

			// glReadPixels (bottom row first) and a BGRA / 8_8_8_8_REV texture (Mac ARGB in memory)
			int rp=h.alloc(4);gl("glReadPixels",16,48-1-30,1,1,0x80E1,0x8367,rp);h.eq("read pixel ARGB",0xffff0000,m.readLong(rp));
			int names=h.alloc(4);gl("glGenTextures",1,names);int tex=m.readLong(names);h.check("texture name",tex!=0);
			gl("glBindTexture",0x0DE1,tex);
			gl("glTexImage2D",0x0DE1,0,4,2,1,0,0x80E1,0x8367,ints(0xff0000ff,0xffffff00));
			gl("glTexParameteri",0x0DE1,0x2801,0x2600);gl("glTexParameteri",0x0DE1,0x2800,0x2600);
			h.eq("texture image accepted",0,gl("glGetError"));
			gl("glEnable",0x0DE1);gl("glDisable",0x0B71);
			gl("glMatrixMode",0x1701);gl("glLoadIdentity");glf("glOrtho",new int[0],0,64,0,48,-1,1);gl("glMatrixMode",0x1700);gl("glLoadIdentity");
			gl("glBegin",7);glf("glColor3f",new int[0],1,1,1);
			glf("glTexCoord2f",new int[0],0,0);glf("glVertex2f",new int[0],32,0);glf("glTexCoord2f",new int[0],1,0);glf("glVertex2f",new int[0],64,0);
			glf("glTexCoord2f",new int[0],1,1);glf("glVertex2f",new int[0],64,48);glf("glTexCoord2f",new int[0],0,1);glf("glVertex2f",new int[0],32,48);gl("glEnd");
			gl("glReadPixels",36,10,1,1,0x1908,0x1401,rp);h.eq("texel 0 (RGBA bytes)",0x0000ffff,m.readLong(rp));
			gl("glReadPixels",60,10,1,1,0x1908,0x1401,rp);h.eq("texel 1 (RGBA bytes)",0xffff00ff,m.readLong(rp));
			int mip=h.alloc(16);
			h.eq("gluBuild2DMipmaps",0,glu("gluBuild2DMipmaps",new int[]{0x0DE1,3,3,3,0x1907,0x1401,mip}));
			// display lists through the library, glCallLists with a base
			int list=gl("glGenLists",2);h.check("lists",list!=0);
			gl("glNewList",list+1,0x1300);gl("glDisable",0x0DE1);glf("glColor3f",new int[0],0,0,1);gl("glRecti",0,0,8,8);gl("glEndList");
			gl("glListBase",list);gl("glCallLists",1,0x1401,ints(0x01000000));
			gl("glReadPixels",4,4,1,1,0x1908,0x1401,rp);h.eq("list drawn through glCallLists",0x0000ffff,m.readLong(rp));
			h.eq("no error at the end",0,gl("glGetError"));

			// aglMacro.h: the context is a record {rend; GLIFunctionDispatch disp}, glX(...) is (*ctx->disp.x)(ctx->rend, ...);
			// the context does not have to be current (Otto Matic)
			gl("aglSetCurrentContext",0);
			int rend=m.readLong(ctx);
			disp(ctx,"clear_color",new int[]{rend},0,0,1,1);disp(ctx,"clear",new int[]{rend,0x4000});
			disp(ctx,"read_pixels",new int[]{rend,4,4,1,1,0x1908,0x1401,rp});h.eq("disp.clear_color + disp.clear",0x0000ffff,m.readLong(rp));
			// ten integer words: the pixels pointer of tex_image2D comes from the caller's parameter area
			gl("glGenTextures",1,names);disp(ctx,"bind_texture",new int[]{rend,0x0DE1,m.readLong(names)});
			disp(ctx,"tex_image2D",new int[]{rend,0x0DE1,0,4,1,1,0,0x80E1,0x8367,ints(0xffff0000)});
			disp(ctx,"tex_parameteri",new int[]{rend,0x0DE1,0x2801,0x2600});disp(ctx,"enable",new int[]{rend,0x0DE1});
			disp(ctx,"begin",new int[]{rend,7});disp(ctx,"color3f",new int[]{rend},1,1,1);
			disp(ctx,"tex_coord2f",new int[]{rend},0.5,0.5);disp(ctx,"vertex2f",new int[]{rend},0,0);disp(ctx,"vertex2f",new int[]{rend},16,0);
			disp(ctx,"vertex2f",new int[]{rend},16,16);disp(ctx,"vertex2f",new int[]{rend},0,16);disp(ctx,"end",new int[]{rend});
			disp(ctx,"read_pixels",new int[]{rend,4,4,1,1,0x1908,0x1401,rp});h.eq("disp.tex_image2D (pixels from the stack)",0xff0000ff,m.readLong(rp));
			h.eq("disp.get_error",0,disp(ctx,"get_error",new int[]{rend}));
			h.eq("still no current context",0,gl("aglGetCurrentContext"));
h.eq("destroyed",1,gl("aglDestroyContext",ctx)&0xff);

			// gluProject of the origin with identity matrices lands in the middle of the viewport
			int id=h.alloc(128);for(int i=0;i<16;i++){long b=Double.doubleToRawLongBits(i%5==0?1:0);m.writeLong(id+8*i,(int)(b>>>32));m.writeLong(id+8*i+4,(int)b);}
			int view=ints(0,0,100,50),wx=h.alloc(8),wy=h.alloc(8),wz=h.alloc(8);
			glu("gluProject",new int[]{0,0,0,0,0,0,id,id,view,wx,wy,wz},0,0,0);
			h.eq("gluProject x",50,Math.round(Double.longBitsToDouble(((long)m.readLong(wx))<<32|(m.readLong(wx+4)&0xffffffffL))));
			h.eq("gluProject y",25,Math.round(Double.longBitsToDouble(((long)m.readLong(wy))<<32|(m.readLong(wy+4)&0xffffffffL))));

			// Carbon's floating window class keeps the document active (FrontNonFloatingWindow, highlighting)
			int b2=h.alloc(8);m.writeWord(b2,50);m.writeWord(b2+2,50);m.writeWord(b2+4,250);m.writeWord(b2+6,300);
			h.eq("document",0,h.call("CreateNewWindow",6,0,b2,out));int doc=m.readLong(out);
			m.writeWord(b2,60);m.writeWord(b2+2,320);m.writeWord(b2+4,100);m.writeWord(b2+6,420);
			h.eq("floater",0,h.call("CreateNewWindow",5,0,b2,out));int fl=m.readLong(out);
			h.call("ShowWindow",doc);h.call("SelectWindow",doc);h.call("ShowWindow",fl);
			h.eq("FrontNonFloatingWindow",doc,h.call("FrontNonFloatingWindow"));
			h.check("document still highlighted",m.readByte(doc+111)!=0);
			h.check("floater highlighted",m.readByte(fl+111)!=0);
			h.call("SelectWindow",doc);h.check("floater stays highlighted when the document is selected",m.readByte(fl+111)!=0);
			h.eq("FrontWindow is the floater over the document",fl,h.call("FrontWindow"));
			h.call("DisposeWindow",fl);h.call("DisposeWindow",doc);
		});
	}

	public static void main(String[] args) throws Exception {
		pipeline();
		libraries();
	}
}
