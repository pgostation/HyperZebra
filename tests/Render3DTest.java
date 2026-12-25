import java.util.Arrays;

/**
 * The 3D drawing base (3D-BASIC-SPEC-ja.md §3, §9): the arithmetic (Y up, -Z forward, rotation Y→X→Z, WebGPU clip depth),
 * the primitives' winding, and the software renderer - colours, depth, culling, double-sided faces, texture orientation,
 * cutout, fog, lights, transparency, antialiasing, the near plane and the same pixels every time. Also: the graphics-card
 * renderer is asked for without failing, with a reason when there is none. When there is one (wgpu: Metal / Vulkan), every
 * check runs again on it and each picture is compared with the software renderer's: both follow "HyperZebra shading 1".
 * -Dhz.render3d.out=folder writes the pictures.
 */
public class Render3DTest {
	private static void check(boolean ok,String message){ if(!ok)throw new AssertionError(message); }
	private static boolean near(float a,float b,float eps){ return Math.abs(a-b)<=eps; }

	/** The renderer the checks draw with */
	private static Renderer3D current;
	private static String prefix="";
	/** The software renderer, while the checks run on the GPU: each picture is compared with its */
	private static Renderer3D reference;
	private static int compared,worstPercent;

	public static void main(String[] args) throws Exception {
		math();
		primitives();
		substitutes();
		materialX();
		try(Renderer3D sw=Renderer3D.software()){
			current=sw;
			picking();
			pictures();
			depthPass();
		}
		gpuChoice();
		Renderer3D gpu=Renderer3D.openGpu();
		if(gpu!=null){
			try(gpu;Renderer3D sw=Renderer3D.software()){
				current=gpu; reference=sw; prefix="gpu-";
				pictures();
				check(gpu.gpu(),"the GPU renderer says so");
				System.out.println("GPU renderer "+gpu.name()+": the same checks pass; "+compared+" pictures compared with the software renderer, worst "+worstPercent+"% of pixels off");
			}
		}
		System.out.println("Render3DTest ok");
	}

	private static void pictures(){
		unlitBox();
		depthAndCulling();
		textureOrientationAndCutout();
		lighting();
		fogAndTransparency();
		fogOverAdded();
		antialiasAndNearPlane();
		shadows();
		seeThrough();
		checkerAndSpecular();
		spot();
		twoShadows();
		pointAndSpotShadows();
		look();
		shaders();
		particles();
	}

	/**
	 * 3D particles (PARTICLE-3D-SPEC-ja.md §6): squares facing the camera, normal (over) and add blends, depth tested against
	 * the opaque but not written (one behind the wall is hidden, one in front of another both show), the shape's alpha (a
	 * circle's corner is empty), the near fade (one nearly at the eye is left out), drawn the same on the GPU
	 */
	private static void particles(){
		Render3DScene s=scene();
		node(s,Primitives3D.box(6,4,0.01f),unlit(1,0,0),0,0,-1);
		Render3DScene.Particles normal=particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,
			-1.2f,0,0,1,0x00ff00,1, // green over the red wall
			0,1.2f,-2,1,0xffffff,1, // behind the wall: hidden
			0,0,4.95f,1,0xffffff,1); // nearly at the eye: faded out
		Render3DScene.Particles add=particles(Render3DScene.Particles.ADD,Particles3D.SQUARE,
			1.2f,0,0,1,0x000078,1,
			1.2f,0,0.1f,1,0x000078,1); // two blues added over red: red stays, blue adds up
		Render3DScene.Particles circle=particles(Render3DScene.Particles.NORMAL,Particles3D.CIRCLE,0,-1.0f,0,1,0x00ff00,1);
		s.particles.add(normal); s.particles.add(add); s.particles.add(circle);
		int w=128,h=96;
		float[] g=Pick3D.project(s.camera,-1.2f,0,0,w,h),b=Pick3D.project(s.camera,1.2f,0,0,w,h),hid=Pick3D.project(s.camera,0,1.2f,-2,w,h);
		float[] cc=Pick3D.project(s.camera,0,-1.0f,0,w,h),corner=Pick3D.project(s.camera,0.44f,-1.44f,0,w,h);
		int[] px=draw(s,w,h,"particles");
		int cg=at(px,w,Math.round(g[0]),Math.round(g[1])),cb=at(px,w,Math.round(b[0]),Math.round(b[1]));
		check(green(cg)>240&&red(cg)<10,"a green particle over the wall: "+Integer.toHexString(cg));
		check(red(cb)>240&&blue(cb)>220&&green(cb)<10,"two added blues over red: "+Integer.toHexString(cb));
		int ch=at(px,w,Math.round(hid[0]),Math.round(hid[1]));
		check(ch==0xffff0000,"behind the wall: hidden: "+Integer.toHexString(ch));
		check(green(at(px,w,Math.round(cc[0]),Math.round(cc[1])))>240,"a circle's middle");
		int cn=at(px,w,Math.round(corner[0]),Math.round(corner[1]));
		check(cn==0xffff0000,"a circle's corner is empty: "+Integer.toHexString(cn));
		int white=0;
		for(int c:px)if(red(c)>200&&green(c)>200&&blue(c)>200)white++;
		check(white==0,"the hidden and the faded white ones not drawn: "+white);
		// facing the velocity: long along it
		Render3DScene v=scene();
		Render3DScene.Particles fast=particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,0,0,0,0.5f,0xffffff,1);
		fast.facing=Render3DScene.Particles.FACE_VELOCITY; fast.stretch=1;
		fast.data[3]=4; // (4 m/s along x: 5 times as long as wide)
		v.particles.add(fast);
		px=draw(v,w,h,"particles-velocity");
		int wide=0,high=0;
		for(int x=0;x<w;x++)if(red(at(px,w,x,h/2))>200)wide++;
		for(int y=0;y<h;y++)if(red(at(px,w,w/2,y))>200)high++;
		check(wide>high*3&&high>0,"long along its velocity: "+wide+" by "+high);
		// flat on the ground, seen from a little above: wide and low
		Render3DScene f=scene();
		Render3DScene.Particles flat=particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,0,-1,0,1,0xffffff,1);
		flat.facing=Render3DScene.Particles.FACE_FLAT;
		f.particles.add(flat);
		px=draw(f,w,h,"particles-flat");
		wide=0; high=0;
		float[] fc=Pick3D.project(f.camera,0,-1,0,w,h);
		for(int x=0;x<w;x++)if(red(at(px,w,x,Math.round(fc[1])))>200)wide++;
		for(int y=0;y<h;y++)if(red(at(px,w,Math.round(fc[0]),y))>200)high++;
		check(wide>high*2&&high>0,"flat on the ground: "+wide+" by "+high);
		// upright: its turn left out (a square stays a square, where facing the camera it turns into a diamond)
		Render3DScene u=scene();
		Render3DScene.Particles up=particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,0,0,0,1,0xffffff,1);
		up.facing=Render3DScene.Particles.FACE_UP; up.data[7]=(float)(Math.PI/4);
		u.particles.add(up);
		float[] uc=Pick3D.project(u.camera,0.36f,0.36f,0,w,h);
		px=draw(u,w,h,"particles-up");
		check(red(at(px,w,Math.round(uc[0]),Math.round(uc[1])))>200,"upright: not turned");
		up.facing=Render3DScene.Particles.FACE_CAMERA;
		px=draw(u,w,h,"particles-turned");
		check(red(at(px,w,Math.round(uc[0]),Math.round(uc[1])))<150,"facing the camera: turned (a diamond)");
		// lit: only the ambient light here (0.2): darker
		Render3DScene l=scene();
		Render3DScene.Particles lit=particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,0,0,0,1,0x00ff00,1);
		lit.lit=true;
		l.ambient=new float[]{0.2f,0.2f,0.2f};
		l.particles.add(lit);
		int lg=green(at(draw(l,w,h,"particles-lit"),w,w/2,h/2));
		check(lg>90&&lg<160,"lit by the ambient light: "+lg);
		// a texture of two cells (a flipbook): the second, blue
		Render3DScene t=scene();
		Render3DScene.Particles book=particles(Render3DScene.Particles.NORMAL,0,0,0,0,1,0xffffff,1);
		book.texture=new Render3DScene.Texture(16,8,flipbook());
		book.cols=2; book.rows=1; book.data[9]=1;
		t.particles.add(book);
		int bc=at(draw(t,w,h,"particles-flipbook"),w,w/2,h/2);
		check(blue(bc)>240&&red(bc)<10,"the flipbook's second cell: "+Integer.toHexString(bc));
	}
	/** Two 8 × 8 cells: red, blue */
	private static int[] flipbook(){
		int[] px=new int[16*8];
		for(int y=0;y<8;y++)for(int x=0;x<16;x++)px[y*16+x]=x<8?0xffff0000:0xff0000ff;
		return px;
	}
	/** An emitter's particles: x,y,z,size,rgb,alpha for each */
	private static Render3DScene.Particles particles(int blend,int shape,float... p){
		Render3DScene.Particles ps=new Render3DScene.Particles();
		ps.blend=blend; ps.shape=shape; ps.nearFade=new float[]{0.15f,0.4f};
		ps.count=p.length/6;
		ps.data=new float[ps.count*Particles3D.FLOATS];
		ps.centre=new float[]{p[0],p[1],p[2]};
		for(int i=0;i<ps.count;i++){
			int o=i*Particles3D.FLOATS,k=i*6;
			ps.data[o]=p[k]; ps.data[o+1]=p[k+1]; ps.data[o+2]=p[k+2];
			ps.data[o+6]=p[k+3]; ps.data[o+8]=Particles3D.rgba((int)p[k+4],p[k+5]); ps.data[o+9]=shape;
		}
		return ps;
	}

	/** A look over a lit sphere (SHADER-SPEC-ja.md §11): its defaults change nothing; each setting does what it says */
	private static Render3DScene litSphere(float r,float g,float b){
		Render3DScene s=scene();
		Render3DScene.Material m=new Render3DScene.Material();
		m.baseColor=new float[]{r,g,b,1}; m.roughness=1;
		node(s,Primitives3D.sphere(1,48,24),m,0,0,0);
		Render3DScene.Light l=new Render3DScene.Light();
		l.direction=new float[]{0,0,-1};
		s.lights.add(l);
		s.ambient=new float[]{0.1f,0.1f,0.1f};
		return s;
	}
	private static void look(){
		Render3DScene s=litSphere(0.5f,0.5f,0.5f);
		int[] plain=draw(s,64,64,"look-plain");
		s.look=Look3D.parse("");
		check(Arrays.equals(plain,draw(s,64,64,"look-default")),"the default look changes no pixel");
		s.look=Look3D.parse("exposure=1");
		int bright=red(at(draw(s,64,64,"look-exposure"),64,32,32));
		check(bright>red(at(plain,64,32,32))+30,"exposure brightens: "+bright+" against "+red(at(plain,64,32,32)));
		// filmic: a light far too strong is not blown out
		s.lights.get(0).intensity=6;
		s.look=Look3D.DEFAULT;
		check(red(at(draw(s,64,64,"look-blown"),64,32,32))==255,"blown out without the curve");
		s.look=Look3D.parse("toneMap=filmic");
		int f=red(at(draw(s,64,64,"look-filmic"),64,32,32));
		check(f<255&&f>200,"filmic keeps it below white: "+f);
		// saturation 0: grey
		s=litSphere(0.8f,0.1f,0.1f);
		s.look=Look3D.parse("saturation=0");
		int grey=at(draw(s,64,64,"look-mono"),64,32,32);
		check(Math.abs(red(grey)-green(grey))<=2&&Math.abs(green(grey)-blue(grey))<=2,"saturation 0 is grey: "+Integer.toHexString(grey));
		// warmth: more red than blue on white
		s=litSphere(0.6f,0.6f,0.6f);
		s.look=Look3D.parse("warmth=1");
		int warm=at(draw(s,64,64,"look-warm"),64,32,32);
		check(red(warm)>blue(warm)+20,"warm: "+Integer.toHexString(warm));
		// the hemisphere: the top lit by the sky, the bottom by the ground
		s=litSphere(0.8f,0.8f,0.8f);
		s.lights.clear(); s.ambient=new float[]{0.6f,0.6f,0.6f};
		s.look=Look3D.parse("skyLight=255,255,255\ngroundLight=0,0,0");
		int[] h=draw(s,64,64,"look-hemisphere");
		check(red(at(h,64,32,22))>red(at(h,64,32,42))+40,"lit from above more than below: "+red(at(h,64,32,22))+" "+red(at(h,64,32,42)));
		// the vignette: the corners darker, the middle as it was; the background graded too
		s=scene();
		node(s,Primitives3D.box(20,20,0.1f),unlit(0.5f,0.5f,0.5f),0,0,-2);
		int[] flat=draw(s,64,64,"look-wall");
		s.look=Look3D.parse("vignette=1");
		int[] vig=draw(s,64,64,"look-vignette");
		check(red(at(vig,64,1,1))<red(at(flat,64,1,1))-30&&Math.abs(red(at(vig,64,32,32))-red(at(flat,64,32,32)))<=2,"vignette: corner "+red(at(vig,64,1,1))+" middle "+red(at(vig,64,32,32)));
		s=scene(); s.background=0xff404040;
		s.look=Look3D.parse("exposure=1");
		check(red(at(draw(s,16,16,"look-background"),16,8,8))>0x50,"the background brightened too");
		// presets: each one read back by name, and only what differs kept
		for(String p:Look3D.PRESETS){ Look3D l=Look3D.preset(p); check(Look3D.parse(l.text()).preset.equals(p),"preset "+p+" back: "+Look3D.parse(l.text()).preset); }
		check(Look3D.DEFAULT.text().isEmpty()&&Look3D.parse("exposure=0.5").preset.equals("custom"),"custom");
	}

	/** The built-in shaders (SHADER-SPEC-ja.md §12) */
	private static void shaders(){
		// rim: the edge glows in its colour, the middle as before
		Render3DScene s=litSphere(0.2f,0.2f,0.2f);
		Render3DScene.Material m=s.nodes.get(0).mesh.slots.get(0);
		int[] std=draw(s,64,64,"shader-standard");
		m.shader=Shaders3D.RIM; m.shaderColor=0xff0000; m.shaderParams=new float[]{2,3};
		int[] rim=draw(s,64,64,"shader-rim");
		check(red(at(rim,64,32,20))>red(at(std,64,32,20))+40&&Math.abs(red(at(rim,64,32,32))-red(at(std,64,32,32)))<=3,"rim at the edge: "+red(at(rim,64,32,20))+" against "+red(at(std,64,32,20)));
		// the stack's default shader, for a material that chose none
		m.shader=Shaders3D.INHERIT; m.shaderParams=null; m.shaderColor=null;
		s.look=Look3D.parse("defaultShader=rim\ndefaultShaderColor=255,0,0\ndefaultShaderParams=2,3");
		check(Arrays.equals(rim,draw(s,64,64,"shader-default-rim")),"the stack's default shader draws as the material's own");
		s.look=Look3D.DEFAULT;
		// dissolve: all there at 0, gone at 1, holes between
		m.shader=Shaders3D.DISSOLVE; m.shaderParams=new float[]{0,6,0.06f};
		int[] d0=draw(s,64,64,"shader-dissolve-0");
		check(Arrays.equals(d0,std),"dissolve at 0: all there");
		m.shaderParams=new float[]{1.01f,6,0.06f};
		check(at(draw(s,64,64,"shader-dissolve-1"),64,32,32)==0xff000000,"dissolve at 1: gone");
		m.shaderParams=new float[]{0.5f,6,0.06f};
		int[] half=draw(s,64,64,"shader-dissolve-half");
		int holes=0,inside=0;
		for(int y=25;y<39;y++)for(int x=25;x<39;x++){ inside++; if(at(half,64,x,y)==0xff000000)holes++; }
		check(holes>inside/8&&holes<inside*7/8,"dissolve halfway: holes in "+holes+" of "+inside);
		// gradient: the bottom in its colour, the top the material's
		m.shader=Shaders3D.GRADIENT; m.shaderColor=0xff0000; m.shaderParams=new float[]{-1,1};
		m.baseColor=new float[]{0,0,1,1};
		int[] g=draw(s,64,64,"shader-gradient");
		check(red(at(g,64,32,42))>blue(at(g,64,32,42))&&blue(at(g,64,32,22))>red(at(g,64,32,22)),"gradient: red below, blue above");
		// hologram: see-through, in its colour, moving with the clock
		m.shader=Shaders3D.HOLOGRAM; m.shaderColor=null; m.shaderParams=null;
		check(Shading3D.blended(m),"a hologram is drawn see-through");
		int[] h0=draw(s,64,64,"shader-hologram");
		int c=at(h0,64,32,32);
		check(blue(c)>red(c)+40,"hologram in its blue: "+Integer.toHexString(c));
		s.time=0.37f;
		check(!Arrays.equals(h0,draw(s,64,64,"shader-hologram-later")),"its lines move with time");
		// wave: the surface moves with the clock
		s.time=0;
		m.shader=Shaders3D.WAVE; m.shaderParams=new float[]{0.2f,1,1,0}; m.baseColor=new float[]{0.8f,0.8f,0.8f,1};
		int[] w0=draw(s,64,64,"shader-wave");
		s.time=0.25f;
		check(!Arrays.equals(w0,draw(s,64,64,"shader-wave-later")),"the wave moves with time");
		s.time=0;
		// toon: lit from the right, the left side in the shadow's colour (not black), few tones, a highlight, a rim
		m.shader=Shaders3D.STANDARD; m.baseColor=new float[]{0.8f,0.3f,0.2f,1}; m.roughness=0.2f;
		s.lights.get(0).direction=new float[]{-1,0,-0.6f};
		s.ambient=new float[]{0.05f,0.05f,0.05f};
		int[] plainSide=draw(s,64,64,"shader-toon-standard");
		m.shader=Shaders3D.TOON; m.shaderParams=new float[]{3,0,0.05f,0.35f}; m.shaderColor=0x7C86A8;
		int[] toon=draw(s,64,64,"shader-toon");
		check(red(at(toon,64,23,32))>red(at(plainSide,64,23,32))+25&&blue(at(toon,64,23,32))>blue(at(plainSide,64,23,32)),"the toon shadow side in its colour: "+Integer.toHexString(at(toon,64,23,32))+" against "+Integer.toHexString(at(plainSide,64,23,32)));
		java.util.Set<Integer> tones=new java.util.HashSet<>(),smooth=new java.util.HashSet<>();
		for(int x=22;x<43;x++){ tones.add(at(toon,64,x,36)); smooth.add(at(plainSide,64,x,36)); }
		check(tones.size()*2<smooth.size(),"toon: a few flat tones across, "+tones.size()+" against "+smooth.size());
		int brightest=0;
		for(int i=0;i<toon.length;i++)brightest=Math.max(brightest,green(toon[i]));
		check(brightest>200,"toon: a highlight "+brightest);
		m.shaderParams=new float[]{3,0,0,0};
		int[] noRim=draw(s,64,64,"shader-toon-norim");
		int brighter=0,darker=0;
		for(int i=0;i<toon.length;i++){ if(red(toon[i])>red(noRim[i])+10)brighter++; else if(red(toon[i])<red(noRim[i]))darker++; }
		check(brighter>20&&darker==0,"toon: the rim round the outline: "+brighter+" pixels brighter, "+darker+" darker");
		m.shaderParams=new float[]{3,0.5f,0.05f,0.35f};
		check(!Arrays.equals(toon,draw(s,64,64,"shader-toon-soft")),"toon: soft step edges");
		check(Shaders3D.toonOf(s,m)==0&&Shaders3D.toonStyle(s,m)[0]==3,"the toon shader, not the plain steps");
		// watercolour: with no pigment, the toon's steps (no highlight, no rim); then darker at the outline, blotched, grained
		m.shaderParams=new float[]{3,0,0,0};
		int[] toonFlat=draw(s,64,64,"shader-toon-flat");
		m.shader=Shaders3D.WATERCOLOR; m.shaderParams=new float[]{3,0,0,0,0};
		check(Arrays.equals(toonFlat,draw(s,64,64,"shader-watercolor-none")),"watercolour with no pigment: the toon's steps");
		m.shaderParams=new float[]{3,0.3f,1.5f,0,0};
		int[] edges=draw(s,64,64,"shader-watercolor-edges");
		int wdarker=0,wlighter=0;
		for(int i=0;i<edges.length;i++){ if(red(edges[i])<red(toonFlat[i])-5)wdarker++; else if(red(edges[i])>red(toonFlat[i])+1)wlighter++; }
		check(wdarker>30&&wlighter==0&&Math.abs(red(at(edges,64,32,32))-red(at(toonFlat,64,32,32)))<=6,
			"watercolour: the outline darker, the middle not: "+wdarker+" darker, "+wlighter+" lighter, middle "+red(at(edges,64,32,32))+" against "+red(at(toonFlat,64,32,32)));
		m.shaderParams=new float[]{3,0.3f,0.5f,1,1};
		int[] blotched=draw(s,64,64,"shader-watercolor");
		java.util.Set<Integer> wtones=new java.util.HashSet<>();
		for(int x=36;x<44;x++)for(int y=28;y<36;y++)wtones.add(at(blotched,64,x,y));
		check(wtones.size()>6,"watercolour: mottle and grain vary a step's colour: "+wtones.size());
		check(Shaders3D.toonOf(s,m)==0&&Shaders3D.toonStyle(s,m).length==10&&Shaders3D.toonStyle(s,m)[2]==0,"watercolour: no highlight");
		check(Shaders3D.canBeDefault(Shaders3D.WATERCOLOR),"watercolour may be the stack's default");
		m.shader=Shaders3D.INHERIT; m.shaderColor=null; m.shaderParams=null;
		s.lights.get(0).direction=new float[]{0,0,-1}; s.ambient=new float[]{0.1f,0.1f,0.1f};
		m.baseColor=new float[]{0.8f,0.8f,0.8f,1};
		// the noise: the same bits as written down (WGSL and GLSL compute the same hash)
		check(Shaders3D.hash(0,0)==Shaders3D.hash(0,0)&&Shaders3D.hash(-3,7)!=Shaders3D.hash(7,-3),"the hash");
		float lo=1,hi=0;
		for(int i=0;i<2000;i++){ float n=Shaders3D.noise(i*0.37f-200,i*0.11f+5); lo=Math.min(lo,n); hi=Math.max(hi,n); }
		check(lo>=0&&hi<=1&&hi-lo>0.6f,"the noise spans 0..1: "+lo+" "+hi);
		check(Shading3DWgsl.DRAW_VEC4S*16<=Shading3DWgsl.DRAW_STRIDE&&Shading3DWgsl.DRAW_STRIDE%256==0,"a draw's uniform fits its stride");
		check((Shading3DWgsl.DRAW_VEC4S*4+Shaders3D.SUBSTITUTE_FLOATS)*4<=Shading3DWgsl.DRAW_STRIDE,"the substitute values fit after it (WebScene3d)");
		newShaders();
		dither();
		post();
	}
	/** The shaders that came with H1 (SHADER-SPEC-ja.md §4): water, glow, matcap, triplanar, pixelate */
	private static void newShaders(){
		Render3DScene s=litSphere(0.8f,0.8f,0.8f);
		Render3DScene.Material m=s.nodes.get(0).mesh.slots.get(0);
		int[] std=draw(s,64,64,"shader-h1-standard");
		// water: see-through, in its blue, its ripples moving with the clock
		m.shader=Shaders3D.WATER;
		check(Shading3D.blended(m)&&!Shading3D.added(m),"water is drawn see-through");
		int[] w0=draw(s,64,64,"shader-water");
		check(blue(at(w0,64,32,32))>red(at(w0,64,32,32))+30,"water in its blue: "+Integer.toHexString(at(w0,64,32,32)));
		s.time=0.5f;
		check(!Arrays.equals(w0,draw(s,64,64,"shader-water-later")),"the water's ripples move with time");
		s.time=0;
		// glow: added over what is there, brighter toward the outline
		m.shader=Shaders3D.GLOW;
		check(Shading3D.blended(m)&&Shading3D.added(m),"glow is added");
		int[] gl=draw(s,64,64,"shader-glow");
		check(red(at(gl,64,32,20))>red(at(gl,64,32,32))+20&&red(at(gl,64,32,32))>20,"glow brighter at the outline: "+red(at(gl,64,32,20))+" against "+red(at(gl,64,32,32)));
		m.shaderParams=new float[]{1,2,2};
		s.time=0.375f; // (at its dimmest: 0.5)
		check(!Arrays.equals(gl,draw(s,64,64,"shader-glow-pulse")),"glow pulses with its speed");
		s.time=0; m.shaderParams=null;
		// matcap: the picture's left half on the sphere's left, its right on the right, unlit
		m.shader=Shaders3D.MATCAP;
		Render3DScene.Texture mc=new Render3DScene.Texture(4,1,new int[]{0xffff0000,0xffff0000,0xff0000ff,0xff0000ff});
		mc.smooth=false;
		m.baseTexture=mc; m.baseColor=new float[]{1,1,1,1};
		int[] mp=draw(s,64,64,"shader-matcap");
		check(red(at(mp,64,24,32))>200&&blue(at(mp,64,24,32))<30&&blue(at(mp,64,40,32))>200&&red(at(mp,64,40,32))<30,
			"matcap: red left, blue right: "+Integer.toHexString(at(mp,64,24,32))+" "+Integer.toHexString(at(mp,64,40,32)));
		// triplanar: a checker laid from the sides, no uv needed
		Render3DScene.Texture checker=new Render3DScene.Texture(2,2,new int[]{0xffffffff,0xff000000,0xff000000,0xffffffff});
		checker.smooth=false;
		m.shader=Shaders3D.TRIPLANAR; m.shaderParams=new float[]{0.5f}; m.baseTexture=checker; m.baseColor=new float[]{0.8f,0.8f,0.8f,1};
		int[] tp=draw(s,64,64,"shader-triplanar");
		int dark=0,bright=0;
		for(int y=24;y<41;y++)for(int x=24;x<41;x++){ int r=red(at(tp,64,x,y)); if(r<100)dark++; if(r>160)bright++; } // (black still takes the specular)
		check(dark>20&&bright>20,"triplanar: the checker's both colours on the sphere: "+dark+" dark, "+bright+" bright");
		// pixelate: a smooth gradient in a few flat steps (unlit: the colours as they are)
		int[] ramp=new int[32];
		for(int i=0;i<32;i++){ int v=i*255/31; ramp[i]=0xff000000|v<<16|v<<8|v; }
		m.baseTexture=new Render3DScene.Texture(32,1,ramp); m.unlit=true;
		m.shader=Shaders3D.STANDARD; m.shaderParams=null;
		int[] smooth=draw(s,64,64,"shader-pixelate-none");
		m.shader=Shaders3D.PIXELATE; m.shaderParams=new float[]{8,2};
		int[] px=draw(s,64,64,"shader-pixelate");
		java.util.Set<Integer> before=new java.util.HashSet<>(),after=new java.util.HashSet<>();
		for(int y=26;y<39;y++)for(int x=22;x<43;x++){ before.add(at(smooth,64,x,y)); after.add(at(px,64,x,y)); }
		check(after.size()<=3&&before.size()>6,"pixelate: "+after.size()+" colours against "+before.size());
		check(!Arrays.equals(std,px),"pixelate drew");
	}

	/**
	 * A shader's substitute PBR values (SHADER-SPEC-ja.md §6): none for standard; a material that sets nothing keeps its own;
	 * a hologram see-through in its colour; dissolve's kept points only; gradient between its two colours
	 */
	private static void substitutes(){
		Render3DScene s=scene();
		Render3DScene.Material m=new Render3DScene.Material();
		m.baseColor=new float[]{0,0,1,1}; m.metallic=0.3f; m.roughness=0.6f;
		check(Shaders3D.substitute(s,m)==null,"no substitute for standard");
		m.shader=Shaders3D.TOON;
		float[] t=Shaders3D.substitute(s,m);
		check(t.length==Shaders3D.SUBSTITUTE_FLOATS&&t[2]==1&&t[3]==1&&near(t[7],0.3f,1e-6f)&&near(t[8],0.6f,1e-6f),"toon keeps the material's values: "+Arrays.toString(t));
		m.shader=Shaders3D.HOLOGRAM;
		float[] h=Shaders3D.substitute(s,m);
		check(h[3]<1&&h[3]>0.2f&&h[2]>h[0],"hologram: see-through, bluish: "+Arrays.toString(h));
		m.shader=Shaders3D.DISSOLVE; m.shaderParams=new float[]{1.01f,6,0.06f};
		check(Shaders3D.substitute(s,m)[3]==0,"dissolved away: alpha 0");
		m.shaderParams=new float[]{0.3f,6,0.06f};
		float[] d=Shaders3D.substitute(s,m);
		check(d[3]==1&&d[2]==1,"dissolve: the kept points as they are: "+Arrays.toString(d));
		m.shader=Shaders3D.GRADIENT; m.shaderColor=0xff0000; m.shaderParams=new float[]{0,2};
		float[] g=Shaders3D.substitute(s,m);
		check(g[0]>0.2f&&g[2]>0.2f,"gradient: between red and blue: "+Arrays.toString(g));
		for(int id=1;id<Shaders3D.GRAPHS.length;id++){
			m.shader=id; m.shaderParams=null; m.shaderColor=null;
			for(float f:Shaders3D.substitute(s,m))check(Float.isFinite(f)&&f>=0,Shaders3D.name(id)+": a substitute value "+f);
		}
	}

	/**
	 * The shaders as RealityKit materials (ShaderMaterialX3D): HZShaders.usda in the repository is the one the graphs make
	 * (tools/realitykit/gen-shaders.sh writes it again; tools/realitykit/check-shaders.sh loads it with RealityKit), and
	 * every node and input a shader may use has a MaterialX form
	 */
	private static void materialX() throws Exception {
		String made=ShaderMaterialX3D.usda();
		java.nio.file.Path file=java.nio.file.Path.of(ShaderMaterialX3D.FILE);
		if(java.nio.file.Files.exists(file))
			check(made.equals(java.nio.file.Files.readString(file)),ShaderMaterialX3D.FILE+" is not the one the graphs make: run tools/realitykit/gen-shaders.sh (then check-shaders.sh)");
		for(int id=1;id<Shaders3D.GRAPHS.length;id++){
			String n=ShaderMaterialX3D.materialName(Shaders3D.name(id));
			check(made.contains("def Material \""+n+"\"")&&made.contains("# hz-shader {\"id\": "+id+", \"name\": \""+Shaders3D.name(id)+"\""),"the material "+n);
		}
		check(made.contains("def Material \"Particle\""),"the particles' material");
		ShaderGraph3D all=ShaderText3D.parse("""
			shader3D "every"
			  param k number 0..10 step 0.1 default 1
			  param tint color 200,100,50
			  p = worldPosition * k
			  u = uv * 3
			  x = mod(u.x, 0.7) + atan2(u.y, u.x) + exp(-u.x) + sign(u.y - 1) + tan(u.x * 0.1) + sqrt(abs(u.y)) + cos(u.x) + fract(u.y)
			  y = length(p) + length(u) + dot(u, u) + noise3d(p) + cellnoise(u) + cellnoise(p) + fractal3d(p, 4) + noise2d(u) + pulse(2)
			  c = cross(normalize(p), vec3(0, 1, 0)) + vec3(dot(viewNormal, viewDirection), vertexColor.x, objectNormal.y)
			  h = hsvadjust(tint, vec3(0.1, 1, 1))
			  m = mix(tint, h, vec3(0.5, 0.2, 0.9))
			  s = step(vec2(0.5, 0.5), u) + smoothstep(vec2(0, 0), vec2(1, 2), scroll(uv2, 1))
			  q = ifgreater(x, y, u, vec2(0, 0))
			  w = smoothstep(y, x, 0.5) + step(x, 0.5)
			  baseColor = m * (x + w) + c + vec3(s.x, s.y, q.x) + luminance(m) + contrast(m, 1.2, 0.5) + vec3(pow(x, 2), -y, min(x, y)) + max(c, vec3(0.1))
			  normal = normalize(vec3(sin(x), cos(y), 1))
			  occlusion = clamp(x, 0, 1)
			  metallic = texturealpha(metallicRoughnessTexture, uv)
			  roughness = texture(occlusionTexture, uv).x
			  emissive = triplanar(emissiveTexture, 2) + texture(normalTexture, rotateuv(uv, 30)) + materialColor * time
			  keep = step(0.1, x)
			  offset = worldNormal * sin(time + position.y)
			end shader3D
			""");
		String every=ShaderMaterialX3D.usda(new ShaderGraph3D[]{null,all});
		check(every.contains("def Material \"Every\"")&&every.contains("def Material \"EveryBlend\"")&&every.contains("ND_realitykit_geometrymodifier_vertexshader"),"every node made");
		check(!every.contains("ND_mix_vector3_vector3"),"no ND_mix_vector3_vector3 (RealityKit has none)");
	}

	/** bloom3D and paper3D (Post3D): on a finished picture, the same for every renderer */
	private static void post(){
		int w=64,h=64;
		int[] px=new int[w*h];
		java.util.Arrays.fill(px,0xff202020);
		for(int y=30;y<34;y++)for(int x=30;x<34;x++)px[y*w+x]=0xffffffff; // a bright lamp
		px[0]=0x00000000; // (see-through far from it)
		int[] glow=px.clone();
		Look3D l=Look3D.parse("bloom=1,0.7,8");
		check(l.bloom==1&&l.bloomThreshold==0.7f&&l.bloomRadius==8&&l.get("bloom").equals("1,0.7,8"),"bloom3D read back: "+l.get("bloom"));
		Post3D.apply(l,glow,w,h,1);
		check(red(at(glow,w,36,32))>red(at(px,w,36,32))+10&&red(at(glow,w,60,60))<=red(at(px,w,60,60))+2,"bloom: round the lamp, not far off: "+red(at(glow,w,36,32))+" "+red(at(glow,w,60,60)));
		check(at(glow,w,31,31)==0xffffffff&&glow[0]==0,"bloom: white stays white, far see-through stays see-through");
		int[] twice=new int[(w*2)*(h*2)];
		for(int y=0;y<h*2;y++)for(int x=0;x<w*2;x++)twice[y*w*2+x]=px[(y/2)*w+x/2];
		Post3D.apply(l,twice,w*2,h*2,2);
		check(Math.abs(red(twice[65*w*2+73])-red(at(glow,w,36,32)))<=12,"bloom in card pixels: as wide drawn twice as large: "+red(twice[65*w*2+73])+" "+red(at(glow,w,36,32)));
		// dim things do not glow
		int[] dim=new int[w*h]; java.util.Arrays.fill(dim,0xff606060);
		int[] dim2=dim.clone(); Post3D.apply(l,dim2,w,h,1);
		check(Arrays.equals(dim,dim2),"bloom: nothing below the threshold glows");
		// paper: grain on what is drawn, nothing on see-through, the same sheet each time, three kinds differ
		int[] flat=new int[w*h]; java.util.Arrays.fill(flat,0xffb0a090); flat[5]=0;
		java.util.Set<Integer> kinds=new java.util.HashSet<>();
		for(String k:new String[]{"washi","watercolor","canvas"}){
			Look3D p=Look3D.parse("paper=1,"+k);
			check(p.get("paper").equals("1,"+k),"paper3D read back: "+p.get("paper"));
			int[] a=flat.clone(),b=flat.clone();
			Post3D.apply(p,a,w,h,1); Post3D.apply(p,b,w,h,1);
			check(Arrays.equals(a,b)&&a[5]==0,"paper "+k+": the same each time, see-through untouched");
			java.util.Set<Integer> tones=new java.util.HashSet<>();
			for(int v:a)tones.add(v);
			check(tones.size()>8,"paper "+k+": a texture, "+tones.size()+" tones");
			kinds.add(java.util.Arrays.hashCode(a));
		}
		check(kinds.size()==3,"three papers");
		check(!Post3D.any(Look3D.DEFAULT)&&Look3D.DEFAULT.get("bloom").isEmpty()&&Look3D.DEFAULT.get("paper").isEmpty(),"none by default");
		Look3D wc=Look3D.preset("watercolor");
		check(wc.shader==Shaders3D.WATERCOLOR&&wc.paper>0&&wc.bloom>0&&Look3D.parse(wc.text()).preset.equals("watercolor"),"the watercolour look");
		boolean threw=false;
		try{ Look3D.DEFAULT.with("paper","1,silk"); }catch(IllegalArgumentException e){ threw=true; }
		check(threw,"an unknown paper is refused");
	}

	/** Two-colour dithering of a finished picture (Dither3D) */
	private static void dither(){
		int w=64,h=48;
		Look3D atk=Look3D.parse("dither=atkinson"),ord=Look3D.parse("dither=ordered");
		for(Look3D l:new Look3D[]{atk,ord}){
			int[] grey=new int[w*h];
			Arrays.fill(grey,0xff808080);
			for(int i=0;i<w;i++)grey[i]=0; // (the top row see-through)
			Dither3D.apply(l,grey,w,h,1);
			int white=0,black=0,clear=0;
			for(int p:grey){ if(p==0xffffffff)white++; else if(p==0xff000000)black++; else if(p==0)clear++; }
			check(white+black+clear==w*h&&clear==w,"only ink, paper and see-through: "+white+" "+black+" "+clear);
			check(white>w*(h-1)*35/100&&white<w*(h-1)*65/100,Dither3D.name(l.dither)+": a middle grey is about half dots: "+white);
			int[] again=new int[w*h]; Arrays.fill(again,0xff808080); for(int i=0;i<w;i++)again[i]=0;
			Dither3D.apply(l,again,w,h,1);
			check(Arrays.equals(grey,again),"the same dots every time");
		}
		// a dot of 2 picture pixels: whole 2x2 blocks; white stays white, black black; other inks
		int[] g=new int[w*h]; Arrays.fill(g,0xff606060);
		Dither3D.apply(atk,g,w,h,2);
		for(int y=0;y<h;y+=2)for(int x=0;x<w;x+=2)check(g[y*w+x]==g[y*w+x+1]&&g[y*w+x]==g[(y+1)*w+x],"2x2 dots");
		int[] white=new int[w*h]; Arrays.fill(white,0xffffffff); Dither3D.apply(atk,white,w,h,1);
		int[] black=new int[w*h]; Arrays.fill(black,0xff000000); Dither3D.apply(atk,black,w,h,1);
		check(Arrays.stream(white).allMatch(p->p==0xffffffff)&&Arrays.stream(black).allMatch(p->p==0xff000000),"white and black stay");
		Look3D gb=Look3D.parse("dither=ordered\nditherInk=15,56,15\nditherPaper=155,188,15");
		int[] c=new int[w*h]; Arrays.fill(c,0xff808080); Dither3D.apply(gb,c,w,h,1);
		check(Arrays.stream(c).allMatch(p->p==0xff0f380f||p==0xff9bbc0f),"the ink and paper colours");
		check(Look3D.preset("hypercard").dither==Dither3D.ATKINSON&&Look3D.DEFAULT.dither==Dither3D.NONE,"the HyperCard look dithers");
	}

	/** A box over a floor, the sun casting shadows: the floor under it darker than beside it; off, or the box not casting: the same */
	private static void shadows(){
		Render3DScene s=scene();
		s.camera.position=new float[]{0,4,6};
		s.camera.rotation=Math3D.quatLookAt(s.camera.position,new float[]{0,0,0});
		Render3DScene.Material floor=new Render3DScene.Material();
		floor.roughness=1;
		node(s,Primitives3D.plane(3,3,1,1),floor,0,0,0);
		Render3DScene.Material grey=new Render3DScene.Material();
		grey.baseColor=new float[]{0.8f,0.3f,0.2f,1};
		Render3DScene.Node box=node(s,Primitives3D.box(0.5f,0.5f,0.5f),grey,0,1.2f,0);
		Render3DScene.Light sun=new Render3DScene.Light();
		sun.direction=new float[]{0,-1,0};
		sun.shadows=true;
		s.lights.add(sun);
		s.ambient=new float[]{0.1f,0.1f,0.1f};
		// the floor under the box, and beside it
		float[] under=Pick3D.project(s.camera,0,0,0.3f,96,72),beside=Pick3D.project(s.camera,1.8f,0,0.3f,96,72);
		int[] px=draw(s,96,72,"shadow");
		int u=red(at(px,96,Math.round(under[0]),Math.round(under[1]))),b=red(at(px,96,Math.round(beside[0]),Math.round(beside[1])));
		check(u<b-60,"the floor under the box is in its shadow: "+u+" against "+b);
		check(Shading3D.fitShadow(s,sun)!=null,"the light's view fits the casters");
		box.castsShadow=false;
		px=draw(s,96,72,"shadow-notcast");
		check(Math.abs(red(at(px,96,Math.round(under[0]),Math.round(under[1])))-b)<4,"a model that casts none leaves the floor lit");
		box.castsShadow=true;
		sun.shadows=false;
		px=draw(s,96,72,"shadow-off");
		check(Math.abs(red(at(px,96,Math.round(under[0]),Math.round(under[1])))-b)<4,"a light without shadows casts none");
		// a slanting sun: the shadow moves away from under the box
		sun.shadows=true;
		sun.direction=new float[]{-1,-1,0};
		float[] off=Pick3D.project(s.camera,-1.2f,0,0.3f,96,72);
		px=draw(s,96,72,"shadow-slant");
		int o=red(at(px,96,Math.round(off[0]),Math.round(off[1])));
		check(o<b-60,"a slanting sun's shadow falls beside: "+o);
		// no acne: the lit floor beside is evenly lit
		int far=red(at(px,96,Math.round(beside[0]),Math.round(beside[1])));
		check(far>150,"the lit floor has no self-shadowing: "+far);
	}

	/**
	 * See-through materials (0.2): over what is behind them by their alpha, the farthest first whatever the scene's order,
	 * not hiding what is behind (no depth written), over a transparent background, casting no shadow; a cutout stays a cutout
	 */
	private static void seeThrough(){
		Render3DScene s=scene();
		node(s,Primitives3D.box(1,1,0.01f),unlit(1,0,0),0,0,-1);
		Render3DScene.Material green=unlit(0,1,0); green.baseColor[3]=0.5f;
		Render3DScene.Material blue=unlit(0,0,1); blue.baseColor[3]=0.5f;
		Render3DScene.Node front=node(s,Primitives3D.box(0.4f,0.4f,0.01f),blue,-0.3f,0,0.5f); // (put in first: drawn last)
		node(s,Primitives3D.box(0.4f,0.4f,0.01f),green,0.3f,0,0);
		check(Shading3D.blended(green)&&!Shading3D.blended(unlit(1,0,0)),"alpha below 1: see-through");
		float[] g=Pick3D.project(s.camera,0.6f,0,0,64,48),b=Pick3D.project(s.camera,-0.6f,0,0.5f,64,48),both=Pick3D.project(s.camera,0,0,0.5f,64,48);
		int[] px=draw(s,64,48,"seethrough");
		int cg=at(px,64,Math.round(g[0]),Math.round(g[1])),cb=at(px,64,Math.round(b[0]),Math.round(b[1])),c2=at(px,64,Math.round(both[0]),Math.round(both[1]));
		check(near(red(cg),128)&&near(green(cg),128)&&blue(cg)==0,"half green over red: "+Integer.toHexString(cg));
		check(near(red(cb),128)&&near(blue(cb),128),"half blue over red: "+Integer.toHexString(cb));
		check(near(red(c2),64)&&near(green(c2),64)&&near(blue(c2),128),"blue in front of green in front of red, whatever the order: "+Integer.toHexString(c2));
		// a cutout with alpha below 1 is still a cutout
		Render3DScene.Material cut=unlit(0,1,0); cut.baseColor[3]=0.6f; cut.cutout=true;
		check(!Shading3D.blended(cut),"a cutout is not blended");
		// over a transparent background: the alpha too
		s.nodes.remove(0);
		s.background=0x00000000;
		px=draw(s,64,48,"seethrough-alpha");
		int a=at(px,64,Math.round(g[0]),Math.round(g[1]));
		check(near(a>>>24,128)&&near(green(a),128),"half over nothing: half alpha: "+Integer.toHexString(a));
		// a glTF BLEND material at alpha 1 is see-through by its texture's alpha (here: none, so solid)
		Render3DScene.Material solid=unlit(0,0,1); solid.blend=true;
		front.mesh.slots.set(0,solid);
		check(Shading3D.blended(solid),"alphaMode BLEND is see-through");
		px=draw(s,64,48,"seethrough-blend1");
		check(at(px,64,Math.round(b[0]),Math.round(b[1]))==0xff0000ff,"at alpha 1 it covers: "+Integer.toHexString(at(px,64,Math.round(b[0]),Math.round(b[1]))));
		// casts no shadow
		Render3DScene sh=scene();
		sh.camera.position=new float[]{0,4,6};
		sh.camera.rotation=Math3D.quatLookAt(sh.camera.position,new float[]{0,0,0});
		Render3DScene.Material floor=new Render3DScene.Material();
		node(sh,Primitives3D.plane(3,3,1,1),floor,0,0,0);
		Render3DScene.Material glass=new Render3DScene.Material();
		glass.baseColor=new float[]{0.8f,0.8f,0.9f,0.3f};
		node(sh,Primitives3D.box(0.5f,0.5f,0.5f),glass,0,1.2f,0);
		Render3DScene.Light sun=new Render3DScene.Light();
		sun.direction=new float[]{0,-1,0}; sun.shadows=true;
		sh.lights.add(sun);
		float[] under=Pick3D.project(sh.camera,0,0,0.6f,96,72),beside=Pick3D.project(sh.camera,1.8f,0,0.3f,96,72);
		px=draw(sh,96,72,"seethrough-shadow");
		int u=red(at(px,96,Math.round(under[0]),Math.round(under[1]))),bs=red(at(px,96,Math.round(beside[0]),Math.round(beside[1])));
		check(Math.abs(u-bs)<6,"a see-through model casts no shadow: "+u+" against "+bs);
	}
	private static boolean near(int a,int b){ return Math.abs(a-b)<=3; }

	/**
	 * A made checker texture (0.3), blocky and smooth, and the Phong highlight (specular): none at strength 0, a tight bright
	 * spot at a high shininess, a broad one at a low shininess
	 */
	private static void checkerAndSpecular(){
		Render3DScene s=scene();
		Render3DScene.Material m=unlit(1,1,1);
		try{ m.baseTexture=Scene3DTextures.checker("4,2,255,0,0,0,0,255"); }catch(xTalkException e){ throw new AssertionError(e); }
		m.baseTexture.smooth=false;
		node(s,Primitives3D.box(1,1,0.01f),m,0,0,0);
		float[] tl=Pick3D.project(s.camera,-0.5f,0.5f,0.01f,64,48),tr=Pick3D.project(s.camera,0.5f,0.5f,0.01f,64,48);
		int[] px=draw(s,64,48,"checker");
		int a=at(px,64,Math.round(tl[0]),Math.round(tl[1])),b=at(px,64,Math.round(tr[0]),Math.round(tr[1]));
		check(red(a)>200&&blue(a)<40&&blue(b)>200&&red(b)<40,"checker: red at the top left, blue beside it: "+Integer.toHexString(a)+" "+Integer.toHexString(b));
		// the Phong highlight: a plane facing the camera, the light from the camera
		Render3DScene h=scene();
		Render3DScene.Material grey=new Render3DScene.Material();
		grey.baseColor=new float[]{0.2f,0.2f,0.2f,1}; grey.roughness=1;
		node(h,Primitives3D.box(2,2,0.01f),grey,0,0,0);
		Render3DScene.Light l=new Render3DScene.Light(); l.direction=new float[]{0,0,-1}; h.lights.add(l);
		int plain=red(at(draw(h,64,48,"specular-none"),64,32,24));
		grey.specular=0; grey.shininess=32;
		int zero=red(at(draw(h,64,48,"specular-zero"),64,32,24));
		grey.specular=1; grey.shininess=200;
		int[] tight=draw(h,64,48,"specular-tight");
		grey.shininess=4;
		int[] broad=draw(h,64,48,"specular-broad");
		check(zero<=plain,"strength 0: no highlight (below the metallic-roughness one): "+zero+" "+plain);
		check(red(at(tight,64,32,24))>zero+60,"strength 1: a bright highlight: "+red(at(tight,64,32,24))+" over "+zero);
		check(red(at(broad,64,16,24))>red(at(tight,64,16,24))+20,"a low shininess spreads it: "+red(at(broad,64,16,24))+" against "+red(at(tight,64,16,24)));
	}

	/** Two lights that cast shadows: each its own shadow (a map each; on the GPU tiles of one atlas) */
	private static void twoShadows(){
		Render3DScene s=scene();
		s.camera.position=new float[]{0,6,5};
		s.camera.rotation=Math3D.quatLookAt(s.camera.position,new float[]{0,0,0});
		Render3DScene.Material floor=new Render3DScene.Material();
		floor.roughness=1;
		node(s,Primitives3D.plane(3,3,1,1),floor,0,0,0);
		Render3DScene.Material red=new Render3DScene.Material();
		red.baseColor=new float[]{0.8f,0.3f,0.2f,1};
		node(s,Primitives3D.box(0.3f,0.3f,0.3f),red,0,1,0);
		Render3DScene.Light left=new Render3DScene.Light(),right=new Render3DScene.Light();
		left.direction=new float[]{1,-1,0}; left.shadows=true; left.intensity=0.5f;
		right.direction=new float[]{-1,-1,0}; right.shadows=true; right.intensity=0.5f;
		s.lights.add(left); s.lights.add(right);
		s.ambient=new float[]{0.1f,0.1f,0.1f};
		float[] l=Pick3D.project(s.camera,-1,0,0,96,72),r=Pick3D.project(s.camera,1,0,0,96,72),far=Pick3D.project(s.camera,0,0,-2.5f,96,72);
		int[] px=draw(s,96,72,"two-shadows");
		int a=red(at(px,96,Math.round(l[0]),Math.round(l[1]))),b=red(at(px,96,Math.round(r[0]),Math.round(r[1]))),c=red(at(px,96,Math.round(far[0]),Math.round(far[1])));
		check(a<c-30&&b<c-30,"a shadow on each side (each light's): "+a+" "+b+" against "+c);
		check(new Shading3D.Lights(s).shadowCount==2,"two shadow maps");
	}

	/** A spot light and a point light cast shadows too (perspective views; a point light's six round it) */
	private static void pointAndSpotShadows(){
		Render3DScene s=scene();
		s.camera.position=new float[]{0,6,5};
		s.camera.rotation=Math3D.quatLookAt(s.camera.position,new float[]{0,0,0});
		Render3DScene.Material floor=new Render3DScene.Material();
		floor.roughness=1;
		node(s,Primitives3D.plane(4,4,1,1),floor,0,0,0);
		Render3DScene.Material red=new Render3DScene.Material();
		red.baseColor=new float[]{0.8f,0.3f,0.2f,1};
		node(s,Primitives3D.box(0.3f,0.3f,0.3f),red,0,0.6f,0);
		s.ambient=new float[]{0.05f,0.05f,0.05f};
		Render3DScene.Light p=new Render3DScene.Light();
		p.type=Render3DScene.Light.POINT; p.position=new float[]{0,2.5f,0}; p.intensity=25; p.shadows=true;
		s.lights.add(p);
		float[] under=Pick3D.project(s.camera,0,0,0.05f,96,72),beside=Pick3D.project(s.camera,1.2f,0,0.05f,96,72);
		int[] px=draw(s,96,72,"point-shadow");
		int u=red(at(px,96,Math.round(under[0]),Math.round(under[1]))),b=red(at(px,96,Math.round(beside[0]),Math.round(beside[1])));
		check(u<b-30,"a point light's shadow under the box: "+u+" against "+b);
		check(new Shading3D.Lights(s).shadowCount==6,"a point light: six shadow views");
		p.type=Render3DScene.Light.SPOT; p.direction=new float[]{0,-1,0}; p.outerCone=(float)Math.toRadians(50); p.innerCone=(float)Math.toRadians(40);
		px=draw(s,96,72,"spot-shadow");
		u=red(at(px,96,Math.round(under[0]),Math.round(under[1]))); b=red(at(px,96,Math.round(beside[0]),Math.round(beside[1])));
		check(u<b-30,"a spot light's shadow under the box: "+u+" against "+b);
		p.shadows=false;
		px=draw(s,96,72,"spot-noshadow");
		check(red(at(px,96,Math.round(under[0]),Math.round(under[1])))>u+30,"without shadows the floor under it is lit");
	}

	/** A spot light: lit inside its cone, dark outside it, soft between (the same on the GPU) */
	private static void spot(){
		Render3DScene s=scene();
		Render3DScene.Material grey=new Render3DScene.Material();
		grey.baseColor=new float[]{0.8f,0.8f,0.8f,1}; grey.roughness=1;
		node(s,Primitives3D.box(3,3,0.01f),grey,0,0,0);
		Render3DScene.Light l=new Render3DScene.Light();
		l.type=Render3DScene.Light.SPOT; l.position=new float[]{0,0,3}; l.direction=new float[]{0,0,-1};
		l.intensity=40; l.innerCone=(float)Math.toRadians(8); l.outerCone=(float)Math.toRadians(14);
		s.lights.add(l);
		int[] px=draw(s,64,48,"spot");
		float[] mid=Pick3D.project(s.camera,0,0,0.01f,64,48),edge=Pick3D.project(s.camera,1.2f,0,0.01f,64,48);
		int in=red(at(px,64,Math.round(mid[0]),Math.round(mid[1]))),out=red(at(px,64,Math.round(edge[0]),Math.round(edge[1])));
		check(in>100&&out<10,"lit inside the cone, dark outside: "+in+" "+out);
		l.type=Render3DScene.Light.POINT;
		int[] all=draw(s,64,48,"spot-as-point");
		check(red(at(all,64,Math.round(edge[0]),Math.round(edge[1])))>out+20,"the same light as a point lights it all");
	}

	/**
	 * The software renderer's depth pass (SoftwareRenderer3D.raster): the opaque triangles' depth first, then each pixel shaded
	 * once by the nearest - the same pixels as drawing them all in turn, antialiased too: overlapping lit boxes, two
	 * boxes on the same plane (their depths' rounding mixes them: the same mix), a cutout texture and a dissolving shader (they
	 * may leave a hole: drawn in turn) in between, and a see-through plane over them
	 */
	private static void depthPass(){
		Render3DScene s=scene();
		s.ambient=new float[]{0.1f,0.1f,0.1f};
		Render3DScene.Light l=new Render3DScene.Light();
		l.direction=new float[]{-0.3f,-0.5f,-1};
		s.lights.add(l);
		Render3DScene.Material lit=new Render3DScene.Material();
		lit.baseColor=new float[]{0.9f,0.6f,0.3f,1}; lit.roughness=0.4f;
		Render3DScene.Node a=node(s,Primitives3D.box(1.6f,1.2f,1.2f),lit,0.3f,0,-1);
		a.world=Math3D.trs(new float[]{0.3f,0,-1},Math3D.quatFromEuler(20,30,0),new float[]{1,1,1});
		node(s,Primitives3D.sphere(0.7f,32,16),unlit(0.2f,0.4f,1),-0.4f,0.2f,-0.5f); // (partly in the box)
		node(s,Primitives3D.box(2.4f,0.6f,0.01f),unlit(1,0,0),0,-0.6f,-0.2f);
		node(s,Primitives3D.box(2.4f,0.6f,0.01f),unlit(0,1,0),0.5f,-0.6f,-0.2f); // (the same plane)
		Render3DScene.Material cut=unlit(1,1,1);
		cut.baseTexture=new Render3DScene.Texture(2,2,new int[]{0xffffffff,0x00000000,0x00000000,0xffffff00});
		cut.baseTexture.smooth=false; cut.cutout=true;
		node(s,Primitives3D.box(1,1,0.01f),cut,-0.6f,-0.3f,0.3f);
		Render3DScene.Material dis=new Render3DScene.Material();
		dis.baseColor=new float[]{0.5f,0.9f,0.5f,1};
		dis.shader=Shaders3D.DISSOLVE; dis.shaderParams=new float[]{0.5f,6,0.06f};
		node(s,Primitives3D.box(1,1,0.01f),dis,0.6f,0.4f,0.2f);
		Render3DScene.Material glass=unlit(1,1,1); glass.baseColor[3]=0.4f;
		node(s,Primitives3D.box(1.2f,0.5f,0.01f),glass,0,0,0.6f);
		int[] px=null;
		for(int aa:new int[]{2,1}){
			s.antialias=aa;
			px=draw(s,96,72,"depth-pass-aa"+aa);
			SoftwareRenderer3D.depthPass=false;
			int[] without;
			try{ without=draw(s,96,72,"depth-pass-off-aa"+aa); }finally{ SoftwareRenderer3D.depthPass=true; }
			int off=0;
			for(int i=0;i<px.length;i++)if(px[i]!=without[i])off++;
			check(off==0,"the depth pass draws the same pixels (antialias "+aa+"): "+off+" differ");
		}
		int red=0,green=0,both=0;
		for(int c:px){ if(c==0xffff0000)red++; if(c==0xff00ff00)green++; }
		for(int y=0;y<72;y++){ boolean r=false,g=false; for(int x=0;x<96;x++){ int c=px[y*96+x]; r|=c==0xffff0000; g|=c==0xff00ff00; } if(r&&g)both++; }
		check(red>50&&green>50&&both>3,"both boxes on the same plane show: "+red+" "+green+" "+both);
	}

	// ------------------------------------------------------------------ helpers

	private static Render3DScene scene(){
		Render3DScene s=new Render3DScene();
		s.background=0xff000000;
		s.ambient=new float[]{0,0,0};
		s.camera.position=new float[]{0,0,5};
		s.camera.fieldOfView=50;
		return s;
	}
	private static Render3DScene.Material unlit(float r,float g,float b){
		Render3DScene.Material m=new Render3DScene.Material();
		m.baseColor=new float[]{r,g,b,1}; m.unlit=true;
		return m;
	}
	private static Render3DScene.Node node(Render3DScene s,Render3DScene.Mesh mesh,Render3DScene.Material m,float x,float y,float z){
		mesh.slots.clear(); mesh.slots.add(m);
		Render3DScene.Node n=new Render3DScene.Node();
		n.mesh=mesh; n.world=Math3D.trs(new float[]{x,y,z},Math3D.quatIdentity(),new float[]{1,1,1});
		s.nodes.add(n);
		return n;
	}
	private static int[] draw(Render3DScene s,int w,int h,String name){
		int[] px=new int[w*h];
		current.render(s,w,h,px);
		if(reference!=null)compare(s,w,h,px,name);
		name=prefix+name;
		String dir=System.getProperty("hz.render3d.out");
		if(dir!=null)try{
			java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0,0,w,h,px,0,w);
			javax.imageio.ImageIO.write(img,"png",new java.io.File(dir,name+".png"));
		}catch(java.io.IOException e){ throw new RuntimeException(e); }
		return px;
	}
	/**
	 * The GPU's picture against the software renderer's: rasterisation differs only along edges and the colours by rounding,
	 * so at most 3% of the pixels may differ by more than 8 levels in any channel (alpha included)
	 */
	private static void compare(Render3DScene s,int w,int h,int[] gpu,String name){
		int[] sw=new int[w*h];
		reference.render(s,w,h,sw);
		int off=0;
		for(int i=0;i<w*h;i++){
			int a=gpu[i],b=sw[i];
			for(int k=0;k<32;k+=8)if(Math.abs((a>>>k&255)-(b>>>k&255))>8){ off++; break; }
		}
		int percent=(off*100+w*h-1)/(w*h);
		compared++;
		worstPercent=Math.max(worstPercent,percent);
		if(percent>1)System.out.println("  "+name+": "+off+" of "+w*h+" pixels differ from the software picture");
		check(off*100<=w*h*3,"GPU and software pictures of "+name+" differ in "+off+" of "+w*h+" pixels");
	}
	private static int at(int[] px,int w,int x,int y){ return px[y*w+x]; }
	private static int red(int c){ return c>>16&255; }
	private static int green(int c){ return c>>8&255; }
	private static int blue(int c){ return c&255; }

	// ------------------------------------------------------------------ tests

	private static void math(){
		// yaw +90: forward (-Z) turns to -X (counter-clockwise seen from above)
		float[] q=Math3D.quatFromEuler(0,90,0);
		float[] f=Math3D.rotate(q,new float[]{0,0,-1});
		check(near(f[0],-1,1e-5f)&&near(f[2],0,1e-5f),"yaw 90 turns -Z to -X: "+Arrays.toString(f));
		// pitch +90: forward turns up
		f=Math3D.rotate(Math3D.quatFromEuler(90,0,0),new float[]{0,0,-1});
		check(near(f[1],1,1e-5f),"pitch 90 turns -Z up: "+Arrays.toString(f));
		// Euler round trip, order Y→X→Z
		float[][] angles={{10,20,30},{-45,170,5},{80,-120,-60},{0,0,0}};
		for(float[] a:angles){
			float[] e=Math3D.eulerFromQuat(Math3D.quatFromEuler(a[0],a[1],a[2]));
			float[] q1=Math3D.quatFromEuler(a[0],a[1],a[2]),q2=Math3D.quatFromEuler(e[0],e[1],e[2]);
			float dot=Math.abs(q1[0]*q2[0]+q1[1]*q2[1]+q1[2]*q2[2]+q1[3]*q2[3]);
			check(dot>0.99999f,"Euler round trip "+Arrays.toString(a)+" -> "+Arrays.toString(e));
		}
		// yaw then pitch: q = qY·qX, so a pitched-up camera turned 90 looks up along -X
		f=Math3D.rotate(Math3D.quatFromEuler(45,90,0),new float[]{0,0,-1});
		check(f[0]<-0.6f&&f[1]>0.6f,"Y then X: "+Arrays.toString(f));
		// inverse
		float[] m=Math3D.trs(new float[]{1,2,3},Math3D.quatFromEuler(10,20,30),new float[]{2,3,4});
		float[] id=Math3D.mul(m,Math3D.invert(m));
		for(int i=0;i<16;i++)check(near(id[i],i%5==0?1:0,1e-4f),"m·m⁻¹ = I");
		// WebGPU depth: near → 0, far → 1
		float[] p=Math3D.perspective(60,1,0.1f,100);
		check(near(Math3D.transformPoint(p,0,0,-0.1f)[2],0,1e-5f)&&near(Math3D.transformPoint(p,0,0,-100)[2],1,1e-4f),"clip depth 0..1");
		// look at
		float[] la=Math3D.quatLookAt(new float[]{0,0,0},new float[]{3,0,0});
		f=Math3D.rotate(la,new float[]{0,0,-1});
		check(near(f[0],1,1e-5f),"lookAt +X: "+Arrays.toString(f));
		float[] up=Math3D.rotate(la,new float[]{0,1,0});
		check(near(up[1],1,1e-5f),"lookAt keeps up");
	}

	/** Rays: through the view, the nearest hit, scaled and turned nodes, hidden and unpickable ones, cutout holes, projection */
	private static void picking(){
		Render3DScene s=scene();
		Render3DScene.Node far=node(s,Primitives3D.box(1,1,1),unlit(0,0,1),0,0,-3);
		far.id=1;
		Render3DScene.Node near=node(s,Primitives3D.box(0.25f,0.25f,0.25f),unlit(1,0,0),0,0,0);
		near.id=2;
		Pick3D.Ray centre=Pick3D.rayThrough(s.camera,32,24,64,48);
		check(near(centre.dz,-1,1e-5f),"the centre ray looks along -Z");
		Pick3D.Hit h=Pick3D.cast(s,centre,null);
		check(h!=null&&h.node.id==2,"the nearest node is hit");
		check(near(h.distance,4.75f,1e-4f)&&near(h.z,0.25f,1e-4f)&&near(h.nz,1,1e-5f),"hit point and normal: "+h.distance+" "+h.z+" "+h.nz);
		// beside the small box: the big one behind
		int[] px=draw(s,64,48,"pick");
		int x=36,y=24;
		check(at(px,64,x,y)==0xff0000ff,"the picture shows the far box there");
		h=Pick3D.cast(s,Pick3D.rayThrough(s.camera,x+0.5f,y+0.5f,64,48),null);
		check(h!=null&&h.node.id==1,"the ray agrees with the picture");
		// the pickable filter and hidden nodes
		h=Pick3D.cast(s,centre,n->n.id!=2);
		check(h!=null&&h.node.id==1,"an unpickable node lets the ray through");
		near.visible=false;
		check(Pick3D.cast(s,centre,null).node.id==1,"a hidden node is not hit");
		near.visible=true;
		// a scaled, turned node: the distance stays in world units
		near.world=Math3D.trs(new float[]{0,0,0},Math3D.quatFromEuler(0,45,0),new float[]{2,2,2});
		h=Pick3D.cast(s,centre,null);
		check(h.node.id==2&&near(h.distance,5-(float)Math.sqrt(0.5),1e-3f),"scaled and turned: "+h.distance);
		// nothing
		check(Pick3D.cast(s,new Pick3D.Ray(0,0,5,0,1,0),null)==null,"a ray into the sky hits nothing");
		// cutout: the transparent quarter lets the ray through
		Render3DScene c=scene();
		c.camera.position=new float[]{0,5,0};
		c.camera.rotation=Math3D.quatFromEuler(-90,0,0);
		Render3DScene.Material m=unlit(1,1,1);
		m.baseTexture=new Render3DScene.Texture(2,2,new int[]{0xffff0000,0xff00ff00,0xff0000ff,0x00ffffff});
		m.baseTexture.smooth=false; m.cutout=true;
		node(c,Primitives3D.plane(1,1,1,1),m,0,0,0).id=7;
		check(Pick3D.cast(c,new Pick3D.Ray(-0.5f,5,-0.5f,0,-1,0),null)!=null,"opaque texel is hit");
		check(Pick3D.cast(c,new Pick3D.Ray(0.5f,5,0.5f,0,-1,0),null)==null,"cutout hole is not");
		// projection is the inverse of rayThrough
		float[] sp=Pick3D.project(s.camera,0.25f,0.25f,0.25f,64,48);
		Pick3D.Ray back=Pick3D.rayThrough(s.camera,sp[0],sp[1],64,48);
		float t=(0.25f-back.oz)/back.dz;
		check(near(back.ox+back.dx*t,0.25f,1e-4f)&&near(back.oy+back.dy*t,0.25f,1e-4f),"project ↔ rayThrough");
		check(Pick3D.project(s.camera,0,0,10,64,48)==null,"behind the camera: no point");
		// orthographic
		s.camera.projection=Render3DScene.Camera.ORTHOGRAPHIC; s.camera.height=4;
		Pick3D.Ray o=Pick3D.rayThrough(s.camera,64,24,64,48);
		check(near(o.dz,-1,1e-5f)&&near(o.ox,2*64f/48,1e-4f),"orthographic rays are parallel, offset to the edge");
	}

	/** Every primitive's faces point outward (each triangle's normal agrees with its vertex normals) */
	private static void primitives(){
		Render3DScene.Mesh[] meshes={Primitives3D.box(1,2,3),Primitives3D.plane(1,1,2,2),Primitives3D.sphere(1,16,8),
			Primitives3D.cylinder(1,1,12),Primitives3D.capsule(0.5f,1,12,6)};
		String[] names={"box","plane","sphere","cylinder","capsule"};
		for(int k=0;k<meshes.length;k++){
			Render3DScene.Mesh m=meshes[k];
			check(m.triangleCount()>0,names[k]+" has triangles");
			for(int t=0;t<m.indices.length;t+=3){
				int a=m.indices[t]*3,b=m.indices[t+1]*3,c=m.indices[t+2]*3;
				float[] p=m.positions,n=m.normals;
				float ux=p[b]-p[a],uy=p[b+1]-p[a+1],uz=p[b+2]-p[a+2],vx=p[c]-p[a],vy=p[c+1]-p[a+1],vz=p[c+2]-p[a+2];
				float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
				if(nx*nx+ny*ny+nz*nz<1e-12f)continue;
				float sx=n[a]+n[b]+n[c],sy=n[a+1]+n[b+1]+n[c+1],sz=n[a+2]+n[b+2]+n[c+2];
				check(nx*sx+ny*sy+nz*sz>0,names[k]+" triangle "+t/3+" faces outward");
			}
		}
		float[] b=Primitives3D.box(1,2,3).bounds();
		check(Arrays.equals(b,new float[]{-1,-2,-3,1,2,3}),"box bounds "+Arrays.toString(b));
	}

	private static void unlitBox(){
		Render3DScene s=scene();
		node(s,Primitives3D.box(0.5f,0.5f,0.5f),unlit(1,0,0),0,0,0);
		int[] px=draw(s,64,48,"unlit-box");
		check(at(px,64,32,24)==0xffff0000,"centre is the box's red: "+Integer.toHexString(at(px,64,32,24)));
		check(at(px,64,1,1)==0xff000000,"corner is the background");
		// the same pixels every time
		check(Arrays.equals(px,draw(s,64,48,"unlit-box")),"deterministic");
		// moved right: the centre is background, the right side red
		s.nodes.get(0).world=Math3D.trs(new float[]{1.2f,0,0},Math3D.quatIdentity(),new float[]{1,1,1});
		px=draw(s,64,48,"unlit-box-right");
		check(at(px,64,32,24)==0xff000000&&at(px,64,48,24)==0xffff0000,"+X is to the right");
		s.nodes.get(0).world=Math3D.trs(new float[]{0,1.2f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		px=draw(s,64,48,"unlit-box-up");
		check(at(px,64,32,10)==0xffff0000,"+Y is up");
	}

	private static void depthAndCulling(){
		Render3DScene s=scene();
		node(s,Primitives3D.box(0.5f,0.5f,0.5f),unlit(0,0,1),0,0,-1);     // far, blue
		node(s,Primitives3D.box(0.3f,0.3f,0.3f),unlit(0,1,0),0,0,0.5f);   // near, green (drawn second)
		int[] px=draw(s,64,48,"depth");
		check(at(px,64,32,24)==0xff00ff00,"nearer box wins");
		// drawn in the other order: still the nearer one
		java.util.Collections.reverse(s.nodes);
		check(at(draw(s,64,48,"depth2"),64,32,24)==0xff00ff00,"depth, not order");
		// a floor seen from below is culled, unless double-sided
		Render3DScene f=scene();
		f.camera.position=new float[]{0,-3,0};
		f.camera.rotation=Math3D.quatLookAt(f.camera.position,new float[]{0,0,0});
		Render3DScene.Material m=unlit(1,1,0);
		node(f,Primitives3D.plane(2,2,1,1),m,0,0,0);
		check(at(draw(f,32,32,"cull"),32,16,16)==0xff000000,"back of the floor is culled");
		m.doubleSided=true;
		check(at(draw(f,32,32,"cull-double"),32,16,16)==0xffffff00,"double-sided floor shows from below");
		// a mirrored node keeps its outside faces
		Render3DScene mi=scene();
		Render3DScene.Node n=node(mi,Primitives3D.box(0.5f,0.5f,0.5f),unlit(1,0,1),0,0,0);
		n.world=Math3D.trs(new float[]{0,0,0},Math3D.quatIdentity(),new float[]{-1,1,1});
		check(at(draw(mi,32,32,"mirrored"),32,16,16)==0xffff00ff,"mirrored box is drawn");
	}

	private static void textureOrientationAndCutout(){
		// 2x2 texture: top left red, top right green, bottom left blue, bottom right transparent
		Render3DScene.Texture t=new Render3DScene.Texture(2,2,new int[]{0xffff0000,0xff00ff00,0xff0000ff,0x00ffffff});
		t.smooth=false; t.repeat=false;
		Render3DScene s=scene();
		s.camera.position=new float[]{0,5,0};
		s.camera.rotation=Math3D.quatFromEuler(-90,0,0); // looking down, -Z up on the screen
		Render3DScene.Material m=unlit(1,1,1);
		m.baseTexture=t; m.cutout=true;
		node(s,Primitives3D.plane(1,1,1,1),m,0,0,0);
		int[] px=draw(s,64,64,"texture");
		check(at(px,64,26,26)==0xffff0000,"UV 0,0 at the top left (far left of the floor): "+Integer.toHexString(at(px,64,26,26)));
		check(at(px,64,38,26)==0xff00ff00,"top right");
		check(at(px,64,26,38)==0xff0000ff,"bottom left");
		check(at(px,64,38,38)==0xff000000,"cutout leaves the background");
		m.cutout=false;
		check(at(draw(s,64,64,"texture-opaque"),64,38,38)==0xffffffff,"without cutout the texel is drawn");
		// sRGB texture through an unlit material keeps its value
		Render3DScene.Texture grey=new Render3DScene.Texture(1,1,new int[]{0xff808080});
		m.baseTexture=grey;
		int c=at(draw(s,64,64,"grey"),64,32,32);
		check(red(c)==0x80,"sRGB in, sRGB out: "+Integer.toHexString(c));
		// a checker repeated: alternating cells
		Render3DScene.Texture ch=Primitives3D.checker(8,2,0xffffffff,0xff000000);
		ch.smooth=false;
		m.baseTexture=ch;
		node(s,Primitives3D.plane(1,1,2,2),m,0,0,0);
		s.nodes.remove(0);
		px=draw(s,64,64,"checker");
		check(at(px,64,22,22)!=at(px,64,29,22),"checker cells alternate");
	}

	private static void lighting(){
		Render3DScene s=scene();
		Render3DScene.Material m=new Render3DScene.Material();
		m.baseColor=new float[]{1,1,1,1}; m.roughness=1;
		node(s,Primitives3D.sphere(1,48,24),m,0,0,0);
		Render3DScene.Light l=new Render3DScene.Light();
		l.direction=new float[]{0,0,-1}; // from the camera toward the sphere
		s.lights.add(l);
		int[] px=draw(s,64,64,"lit-sphere");
		int centre=at(px,64,32,32),edge=at(px,64,32,32-12);
		check(red(centre)>240,"facing the light is bright: "+Integer.toHexString(centre));
		check(red(edge)<red(centre)-20,"turned away is darker");
		// light from the right: the right half brighter
		l.direction=new float[]{-1,0,0};
		px=draw(s,64,64,"lit-right");
		check(red(at(px,64,40,32))>red(at(px,64,24,32))+50,"lit from +X");
		// no light, ambient only
		s.lights.clear(); s.ambient=new float[]{0.2f,0.2f,0.2f};
		int a=at(draw(s,64,64,"ambient"),64,32,32);
		check(red(a)>100&&red(a)<140,"ambient 0.2 linear ≈ sRGB 124: "+Integer.toHexString(a));
		// a point light falls off with distance
		s.ambient=new float[]{0,0,0};
		Render3DScene.Light p=new Render3DScene.Light();
		p.type=Render3DScene.Light.POINT; p.position=new float[]{0,0,2}; p.intensity=2;
		s.lights.add(p);
		int close=red(at(draw(s,64,64,"point"),64,32,32));
		p.position=new float[]{0,0,4};
		int far=red(at(draw(s,64,64,"point-far"),64,32,32));
		check(close>far+20,"point light falls off: "+close+" "+far);
		p.range=2.5f;
		check(red(at(draw(s,64,64,"point-range"),64,32,32))==0,"nothing past the range");
		// emissive needs no light
		s.lights.clear();
		m.emissive=new float[]{0,1,0};
		check(green(at(draw(s,64,64,"emissive"),64,32,32))==255,"emissive");
		// metal: no diffuse, its colour in the highlight
		m.emissive=new float[]{0,0,0}; m.metallic=1; m.roughness=0.8f; l.intensity=0.5f; m.baseColor=new float[]{1,0.5f,0,1};
		l.direction=new float[]{0,0,-1}; s.lights.add(l);
		int hi=at(draw(s,64,64,"metal"),64,32,32);
		check(red(hi)>green(hi)&&green(hi)>blue(hi),"metal highlight takes the base colour: "+Integer.toHexString(hi));
	}

	private static void fogAndTransparency(){
		Render3DScene s=scene();
		node(s,Primitives3D.box(0.5f,0.5f,0.5f),unlit(1,0,0),0,0,-20);
		s.fogColor=0x0000ff; s.fogNear=1; s.fogFar=10;
		int c=at(draw(s,64,48,"fog"),64,32,24);
		check(c==0xff0000ff,"past the fog's far end: the fog colour "+Integer.toHexString(c));
		s.fogFar=0;
		check(at(draw(s,64,48,"nofog"),64,32,24)==0xffff0000,"no fog");
		s.background=0x00000000;
		int[] px=draw(s,64,48,"transparent");
		check(at(px,64,1,1)>>>24==0&&at(px,64,32,24)>>>24==255,"background alpha 0 where nothing is drawn");
	}

	/**
	 * Fog over what is added (a shader's lighting add, particles' blend add; SHADER-SPEC-ja.md §3): it fades the added colour
	 * toward black, so black adds nothing at any distance and nothing is added past the fog's far end; what is drawn over
	 * (see-through ones, normal particles) still takes the fog's colour
	 */
	private static void fogOverAdded(){
		Render3DScene s=scene();
		s.background=0xff404040;
		s.fogColor=0xffffff; s.fogNear=5; s.fogFar=25;
		Render3DScene.Material m=new Render3DScene.Material();
		m.shader=Shaders3D.GLOW; m.shaderColor=0xffffff;
		Render3DScene.Node n=node(s,Primitives3D.box(8,8,0.01f),m,0,0,-10); // (15 m from the eye: half in the fog)
		m.shaderParams=new float[]{0,2,0};
		int[] px=draw(s,64,48,"fog-add-black");
		for(int c:px)check(c==0xff404040,"black added in the fog is not seen: "+Integer.toHexString(c));
		// 0.1 (linear) added, half of it left at half the fog: sRGB 63 over 64 (seen face on the glow is strength * 0.3)
		m.shaderParams=new float[]{1/3f,2,0};
		int half=at(draw(s,64,48,"fog-add-half"),64,32,24);
		check(Math.abs(red(half)-127)<=3&&red(half)==green(half)&&red(half)==blue(half),"half the added light left at half the fog: "+Integer.toHexString(half));
		n.world=Math3D.trs(new float[]{0,0,-40},Math3D.quatIdentity(),new float[]{1,1,1});
		check(at(draw(s,64,48,"fog-add-far"),64,32,24)==0xff404040,"nothing added past the fog's far end");
		// a material drawn over is the fog's colour there, as before - by its alpha when see-through
		Render3DScene.Material over=unlit(0,0,0); over.baseColor[3]=0.5f;
		n.mesh.slots.set(0,over);
		int c=at(draw(s,64,48,"fog-over-far"),64,32,24);
		check(Math.abs(red(c)-160)<=2,"a see-through one takes the fog's colour: "+Integer.toHexString(c));
		// particles: the same
		s.nodes.clear();
		Render3DScene.Particles black=particles(Render3DScene.Particles.ADD,Particles3D.SQUARE,0,0,-10,4,0x000000,1);
		s.particles.add(black);
		for(int q:draw(s,64,48,"fog-particles-black"))check(q==0xff404040,"a black added particle in the fog is not seen: "+Integer.toHexString(q));
		s.particles.clear();
		s.particles.add(particles(Render3DScene.Particles.ADD,Particles3D.SQUARE,0,0,-10,4,0x595959,1)); // (linear 0.1)
		c=at(draw(s,64,48,"fog-particles-half"),64,32,24);
		check(Math.abs(red(c)-127)<=3,"half an added particle's light left at half the fog: "+Integer.toHexString(c));
		s.particles.clear();
		s.particles.add(particles(Render3DScene.Particles.NORMAL,Particles3D.SQUARE,0,0,-30,8,0x000000,1));
		c=at(draw(s,64,48,"fog-particles-normal"),64,32,24);
		check(c==0xffffffff,"a normal particle takes the fog's colour: "+Integer.toHexString(c));
	}

	private static void antialiasAndNearPlane(){
		Render3DScene s=scene();
		Render3DScene.Node n=node(s,Primitives3D.box(1,1,0.1f),unlit(1,1,1),0,0,0);
		n.world=Math3D.trs(new float[]{0,0,0},Math3D.quatFromEuler(0,0,20),new float[]{1,1,1});
		int[] hard=draw(s,64,64,"aa1");
		s.antialias=4;
		int[] soft=draw(s,64,64,"aa4");
		boolean between=false;
		for(int c:hard)check(c==0xffffffff||c==0xff000000,"without antialias only the two colours");
		for(int c:soft)if(red(c)>10&&red(c)<245)between=true;
		check(between,"antialias makes edge pixels in between");
		// a floor reaching behind the camera is clipped, not dropped
		Render3DScene f=scene();
		f.camera.position=new float[]{0,1,0};
		node(f,Primitives3D.plane(50,50,1,1),unlit(0,1,0),0,0,0);
		int[] px=draw(f,64,64,"near-plane");
		check(at(px,64,32,60)==0xff00ff00,"the floor under the camera is drawn");
		check(at(px,64,32,4)==0xff000000,"the sky above the horizon is not");
	}

	private static void gpuChoice(){
		Renderer3D r=Renderer3D.openGpu();
		if(r==null){
			String why=Renderer3D.gpuUnavailableReason();
			check(why!=null&&!why.isEmpty(),"a reason when there is no graphics-card renderer");
			System.out.println("no GPU renderer: "+why);
		}else r.close();
		System.setProperty("hz.render3d","software");
		check(Renderer3D.openGpu()==null,"-Dhz.render3d=software asks for none");
		System.clearProperty("hz.render3d");
	}
}
