import java.util.Arrays;

/**
 * The Java-only 3D renderer (3D-BASIC-SPEC-ja.md §9): headless drawing for tests, `hz test`, MCP screenshots and CI, and the
 * reference the GPU backends are compared with. It runs on Java 17 and in the web core.
 * <p>
 * Triangles are clipped against the near plane in clip space (WebGPU's: depth 0..1), culled by their screen winding unless
 * the material is double-sided, and filled with the top-left rule at pixel centres. Depth is tested before shading, and the
 * opaque triangles' depth is drawn first, so a pixel is shaded once however many opaque triangles lie over it; every
 * attribute (world position, normal, tangent, UV) is interpolated perspective-correct and shaded per pixel by
 * {@link Shading3D}. Textures are sampled bilinear or nearest, without mipmaps. Antialiasing (any `antialias` above 1)
 * takes 4 samples a pixel as the GPU backends' 4x multisampling does: each sample has its own coverage and depth, a triangle is
 * shaded once per pixel (at the middle of the samples it covers), and each 2x2 block is averaged.
 */
final class SoftwareRenderer3D implements Renderer3D {
	/** Floats per clip-space vertex: clip x y z w, world x y z, normal x y z, uv u v, tangent x y z w, and for the shaders'
	 *  graphs (ShaderGraph3D's position, objectNormal) the object's position x y z, normal x y z */
	private static final int V=22;

	private float[] depth=new float[0];
	private int[] color=new int[0];
	/** per sample, the number of the nearest plain triangle (the depth pass's); the triangles drawn so far in a pass; the depths
	 *  of the samples of the pixel being filled */
	private int[] nearest=new int[0];
	private int drawn;
	private final float[] sampleDepths=new float[4],tex=new float[4],tex2=new float[4];
	/** the material whose triangles are being drawn, in which frame, and what raster looked up of it (its params are in env) */
	private Render3DScene.Material matNow;
	private Frame matFrame;
	private boolean matBlended,matAdded;
	private int matToon,matLighting;
	private ShaderEval3D matEval;
	/** where raster writes a shader's inputs in Env.in (ShaderGraph3D.INPUTS), per point without a lookup */
	private static final int AT_ALPHA=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_ALPHA].at,
		AT_AMBIENT_LIGHT=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_AMBIENT_LIGHT].at,
		AT_BASE=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_BASE].at,
		AT_EMISSIVE=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_EMISSIVE].at,
		AT_LIGHT_COLOR=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_LIGHT_COLOR].at,
		AT_LIGHT_DIRECTION=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_LIGHT_DIRECTION].at,
		AT_LIGHT_SHADOW=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_LIGHT_SHADOW].at,
		AT_METALLIC=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_METALLIC].at,
		AT_NORMAL=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_NORMAL].at,
		AT_OBJECT_NORMAL=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_OBJECT_NORMAL].at,
		AT_OCCLUSION=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_OCCLUSION].at,
		AT_POSITION=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_POSITION].at,
		AT_ROUGHNESS=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_ROUGHNESS].at,
		AT_UV=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_UV].at,AT_VIEW=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_VIEW].at,
		AT_VIEW_NORMAL=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_VIEW_NORMAL].at,
		AT_WORLD_NORMAL=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_WORLD_NORMAL].at,
		AT_WORLD_POSITION=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_WORLD_POSITION].at;
	/** The opaque triangles' depth pass first (raster): off only to compare (Render3DTest: the same pixels either way) */
	static boolean depthPass=true;
	private final float[] shaded=new float[3];
	/** The node being drawn has a mirroring world matrix */
	private boolean mirrored;
	/** the node drawn now: its key light (Shading3D.keyLight at its origin, -1 none), and what a shader reads of it at a point */
	private int keyLight=-1;
	private final float[] key=new float[10];
	/** The shaders' graphs worked out here (Shaders3D id → ShaderEval3D), and what one evaluation reads */
	private final ShaderEval3D[] evals=new ShaderEval3D[Shaders3D.BUILTIN];
	/** a stack's own shaders (Shaders3D ids from BUILTIN), each for the graph it was made from (an edited one is made again) */
	private final java.util.HashMap<Integer,ShaderEval3D> customEvals=new java.util.HashMap<>();
	private final ShaderEval3D.Env env=new ShaderEval3D.Env();
	private final float[] toonStyle=new float[7];

	private ShaderEval3D eval(int id){
		ShaderGraph3D g=Shaders3D.graph(id);
		if(g==null)return null;
		if(id>=Shaders3D.BUILTIN){
			ShaderEval3D e=customEvals.get(id);
			if(e==null||e.g!=g){ e=new ShaderEval3D(g); customEvals.put(id,e); }
			return e;
		}
		ShaderEval3D e=evals[id];
		if(e==null)evals[id]=e=new ShaderEval3D(g);
		return e;
	}

	@Override public String name(){ return "software"; }
	@Override public boolean gpu(){ return false; }
	@Override public void close(){ depth=new float[0]; color=new int[0]; nearest=new int[0]; }

	@Override
	public void render(Render3DScene scene,int width,int height,int[] out){
		long pt=Prof3D.t();
		try{ renderNow(scene,width,height,out); }finally{ Prof3D.add(Prof3D.SOFT_RENDER,pt); }
	}
	private void renderNow(Render3DScene scene,int width,int height,int[] out){
		if(width<=0||height<=0)return;
		if(out.length<width*height)throw new IllegalArgumentException("out is smaller than width x height");
		int aa=scene.antialias>1?2:1;
		int w=width*aa,h=height*aa;
		if(depth.length<w*h){ depth=new float[w*h]; color=new int[w*h]; nearest=new int[w*h]; }
		Arrays.fill(depth,0,w*h,1f);
		Arrays.fill(color,0,w*h,Shading3D.background(scene));

		float aspect=(float)width/height;
		float[] view=scene.camera.view(),proj=scene.camera.projection(aspect),viewProj=Math3D.mul(proj,view);
		float[] eye=scene.camera.position;
		boolean ortho=scene.camera.projection==Render3DScene.Camera.ORTHOGRAPHIC;
		float[] camForward=Math3D.rotate(scene.camera.rotation,new float[]{0,0,-1});
		Shading3D.Lights lights=new Shading3D.Lights(scene);
		Frame f=new Frame(w,h,eye,ortho,camForward,lights);
		f.aa=aa; f.pw=width; f.ph=height;
		f.camRight=Math3D.rotate(scene.camera.rotation,new float[]{1,0,0});
		f.camUp=Math3D.rotate(scene.camera.rotation,new float[]{0,1,0});
		f.scene=scene;
		f.shadowMaps=new float[lights.shadowCount][];
		for(int s=0;s<lights.shadowCount;s++)f.shadowMaps[s]=shadowMap(scene,lights,s);
		f.lit=lights.shadowCount>0?new float[lights.count]:null;

		// the opaque first (their depth, then drawn where each is the nearest); then each see-through node slot, the farthest
		// first (Shading3D.blended)
		if(depthPass){ // (antialiased too: on the JVM its 4 samples a pixel cost a little more than it saves, in the browser's Wasm
			// shading costs relatively more and it saves a third of the frame - Hozuki Night's alley 0.42 s → 0.27 s)
			f.depthPass=true; drawn=0;
			Arrays.fill(nearest,0,w*h,0);
			for(Render3DScene.Node node:scene.nodes)if(node.visible&&node.mesh!=null)drawNode(f,node,viewProj,-1);
			f.depthPass=false; f.byId=true;
			Arrays.fill(depth,0,w*h,1f);
		}
		drawn=0;
		java.util.List<Object[]> seeThrough=new java.util.ArrayList<>();
		for(Render3DScene.Node node:scene.nodes){
			if(!node.visible||node.mesh==null)continue;
			drawNode(f,node,viewProj,-1);
			int most=-1;
			for(int slot:node.mesh.triangleSlots)most=Math.max(most,slot);
			boolean[] used=new boolean[most+1];
			for(int slot:node.mesh.triangleSlots)if(slot>=0)used[slot]=true;
			for(int slot=0;slot<used.length;slot++) // (by slot number, as the GPU draws a mesh's slots)
				if(used[slot]&&Shading3D.blended(node.material(slot)))seeThrough.add(new Object[]{node,slot,Shading3D.viewDepth(node,scene.camera)});
		}
		// the particles (Particles3D): normal ones among the see-through nodes by their emitter's depth, added ones last
		int every=Particles3D.thinning(scene,Particles3D.SOFTWARE_MOST);
		for(Render3DScene.Particles ps:scene.particles)
			if(ps.count>0&&ps.blend==Render3DScene.Particles.NORMAL)seeThrough.add(new Object[]{ps,-1,viewDepth(ps.centre,scene.camera)});
		seeThrough.sort((x,y)->Float.compare((Float)y[2],(Float)x[2]));
		f.byId=false;
		for(Object[] d:seeThrough){
			if(d[0] instanceof Render3DScene.Particles ps)Particles3D.draw(scene,ps,viewProj,w,h,depth,color,every);
			else drawNode(f,(Render3DScene.Node)d[0],viewProj,(Integer)d[1]);
		}
		for(Render3DScene.Particles ps:scene.particles)
			if(ps.count>0&&ps.blend==Render3DScene.Particles.ADD)Particles3D.draw(scene,ps,viewProj,w,h,depth,color,every);
		resolve(w,h,aa,width,height,out);
	}

	/** Per-frame state */
	private final class Frame {
		final int w,h;
		final float[] eye,camForward;
		/** the camera's right and up (a shader's viewNormal) */
		float[] camRight,camUp;
		final boolean ortho;
		final Shading3D.Lights lights;
		/** the shadow maps (Lights.shadowViewProj's), and per light how lit the pixel being shaded is */
		float[][] shadowMaps;
		float[] lit;
		/** what is drawn: its look and clock (Shaders3D) */
		Render3DScene scene;
		/** samples a side per pixel (antialiasing 2), the pixels across and down */
		int aa=1,pw,ph;
		/** the opaque triangles' depth pass (raster), and the drawing pass after it (plain triangles coloured only where nearest) */
		boolean depthPass,byId;
		Frame(int w,int h,float[] eye,boolean ortho,float[] camForward,Shading3D.Lights lights){
			this.w=w; this.h=h; this.eye=eye; this.ortho=ortho; this.camForward=camForward; this.lights=lights;
		}
	}

	/** Draws a node's opaque triangles (onlySlot -1), or the triangles of one see-through slot */
	private void drawNode(Frame f,Render3DScene.Node node,float[] viewProj,int onlySlot){
		Render3DScene.Mesh mesh=node.mesh;
		float[] world=node.world,nm=Math3D.normalMatrix(world),mvp=Math3D.mul(viewProj,world);
		boolean mirrored=determinant3(world)<0;
		this.mirrored=mirrored;
		keyLight=Shading3D.keyLight(f.lights,world[12],world[13],world[14]);
		int n=mesh.vertexCount();
		boolean needTangents=false;
		boolean[] asked=new boolean[Math.max(mesh.slots.size(),node.overrides!=null?node.overrides.length:0)+1]; // (each slot's
		// material once, not each triangle's; the last for any other slot: the default material)
		for(int t=0;t<mesh.triangleCount()&&!needTangents;t++){
			int slot=mesh.triangleSlots[t],k=slot>=0&&slot<asked.length-1?slot:asked.length-1;
			if(asked[k])continue;
			asked[k]=true;
			Render3DScene.Material m=node.material(slot);
			if(m.normalTexture!=null||Shaders3D.needsTangents(Shaders3D.of(f.scene,m)))needTangents=true;
		}
		float[] tan=needTangents?mesh.tangents():null;
		float[] vs=new float[n*V];
		float[] p=mesh.positions,nr=mesh.normals,uv=mesh.uvs;
		for(int i=0;i<n;i++){
			float x=p[i*3],y=p[i*3+1],z=p[i*3+2];
			int o=i*V;
			vs[o]=mvp[0]*x+mvp[4]*y+mvp[8]*z+mvp[12];
			vs[o+1]=mvp[1]*x+mvp[5]*y+mvp[9]*z+mvp[13];
			vs[o+2]=mvp[2]*x+mvp[6]*y+mvp[10]*z+mvp[14];
			vs[o+3]=mvp[3]*x+mvp[7]*y+mvp[11]*z+mvp[15];
			vs[o+4]=world[0]*x+world[4]*y+world[8]*z+world[12];
			vs[o+5]=world[1]*x+world[5]*y+world[9]*z+world[13];
			vs[o+6]=world[2]*x+world[6]*y+world[10]*z+world[14];
			float a=nr[i*3],b=nr[i*3+1],c=nr[i*3+2];
			vs[o+7]=nm[0]*a+nm[4]*b+nm[8]*c; vs[o+8]=nm[1]*a+nm[5]*b+nm[9]*c; vs[o+9]=nm[2]*a+nm[6]*b+nm[10]*c;
			vs[o+10]=uv[i*2]; vs[o+11]=uv[i*2+1];
			vs[o+16]=x; vs[o+17]=y; vs[o+18]=z; vs[o+19]=a; vs[o+20]=b; vs[o+21]=c;
			if(tan!=null){
				float tx=tan[i*4],ty=tan[i*4+1],tz=tan[i*4+2];
				vs[o+12]=world[0]*tx+world[4]*ty+world[8]*tz; vs[o+13]=world[1]*tx+world[5]*ty+world[9]*tz; vs[o+14]=world[2]*tx+world[6]*ty+world[10]*tz;
				vs[o+15]=tan[i*4+3]*(mirrored?-1:1);
			}
		}
		int[] idx=mesh.indices;
		float[] tri=new float[3*V];
		for(int t=0;t<idx.length;t+=3){
			int slot=mesh.triangleSlots[t/3];
			Render3DScene.Material mat=node.material(slot);
			if(onlySlot<0?Shading3D.blended(mat):slot!=onlySlot)continue;
			System.arraycopy(vs,idx[t]*V,tri,0,V);
			System.arraycopy(vs,idx[t+1]*V,tri,V,V);
			System.arraycopy(vs,idx[t+2]*V,tri,2*V,V);
			if(mat.flat)flatten(tri);
			int shader=Shaders3D.of(f.scene,mat);
			ShaderEval3D ev=eval(shader);
			if(ev!=null&&ev.offset>=0)offset(f,ev,shader,mat,tri,viewProj);
			clipAndDraw(f,tri,mat);
		}
	}

	/**
	 * A shader's offset (ShaderGraph3D): each vertex moved in the world as its graph says, and its clip position made again
	 * (Shading3DWgsl's vs the same). The normal is left as it was.
	 */
	private void offset(Frame f,ShaderEval3D ev,int shader,Render3DScene.Material mat,float[] tri,float[] vp){
		ShaderEval3D.Env e=env;
		params(f,mat,e);
		e.mat=mat;
		matNow=null; // (env holds this material's parameters now: raster looks its own up again)
		for(int k=0;k<3;k++){
			int o=k*V;
			float nx=tri[o+7],ny=tri[o+8],nz=tri[o+9],nl=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
			if(nl>0){ nx/=nl; ny/=nl; nz/=nl; }
			e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_UV].at]=tri[o+10]+mat.uvOffsetU; e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_UV].at+1]=tri[o+11]+mat.uvOffsetV;
			e.set(ShaderGraph3D.IN_POSITION,tri[o+16],tri[o+17],tri[o+18]);
			e.set(ShaderGraph3D.IN_WORLD_POSITION,tri[o+4],tri[o+5],tri[o+6]);
			float ox=tri[o+19],oy=tri[o+20],oz=tri[o+21],ol=(float)Math.sqrt(ox*ox+oy*oy+oz*oz);
			if(ol>0){ ox/=ol; oy/=ol; oz/=ol; }
			e.set(ShaderGraph3D.IN_OBJECT_NORMAL,ox,oy,oz);
			e.set(ShaderGraph3D.IN_WORLD_NORMAL,nx,ny,nz);
			ev.run(e,true);
			float x=tri[o+4]+ev.out(e,"offset",0),y=tri[o+5]+ev.out(e,"offset",1),z=tri[o+6]+ev.out(e,"offset",2);
			tri[o+4]=x; tri[o+5]=y; tri[o+6]=z;
			tri[o]=vp[0]*x+vp[4]*y+vp[8]*z+vp[12]; tri[o+1]=vp[1]*x+vp[5]*y+vp[9]*z+vp[13];
			tri[o+2]=vp[2]*x+vp[6]*y+vp[10]*z+vp[14]; tri[o+3]=vp[3]*x+vp[7]*y+vp[11]*z+vp[15];
		}
	}
	/** What a material's shader reads besides the point: its parameters, its colour, the clock, the material's colour */
	private static void params(Frame f,Render3DScene.Material mat,ShaderEval3D.Env e){
		float[] sp=Shaders3D.paramsOf(f.scene,mat),sc=Shaders3D.colourOf(f.scene,mat);
		java.util.Arrays.fill(e.numbers,0);
		System.arraycopy(sp,0,e.numbers,0,Math.min(sp.length,e.numbers.length));
		System.arraycopy(sc,0,e.colour,0,3);
		e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_TIME].at]=f.scene.time;
		e.set(ShaderGraph3D.IN_MATERIAL_COLOR,mat.baseColor[0],mat.baseColor[1],mat.baseColor[2]);
	}

	/** How far a point is in front of the camera */
	static float viewDepth(float[] p,Render3DScene.Camera c){
		float[] f=Math3D.rotate(c.rotation,new float[]{0,0,-1});
		return (p[0]-c.position[0])*f[0]+(p[1]-c.position[1])*f[1]+(p[2]-c.position[2])*f[2];
	}
	private static float determinant3(float[] m){
		return m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]);
	}

	/** Gives all three vertices the face's own normal (world space) */
	private static void flatten(float[] tri){
		float ux=tri[V+4]-tri[4],uy=tri[V+5]-tri[5],uz=tri[V+6]-tri[6];
		float vx=tri[2*V+4]-tri[4],vy=tri[2*V+5]-tri[5],vz=tri[2*V+6]-tri[6];
		float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
		// keep the side the vertex normals were on (a mirrored node turns the winding)
		float sx=tri[7]+tri[V+7]+tri[2*V+7],sy=tri[8]+tri[V+8]+tri[2*V+8],sz=tri[9]+tri[V+9]+tri[2*V+9];
		if(nx*sx+ny*sy+nz*sz<0){ nx=-nx; ny=-ny; nz=-nz; }
		for(int k=0;k<3;k++){ tri[k*V+7]=nx; tri[k*V+8]=ny; tri[k*V+9]=nz; }
	}

	/** Clips the triangle against the near plane (z >= 0) and draws what is left (a triangle or a quad) */
	private void clipAndDraw(Frame f,float[] tri,Render3DScene.Material mat){
		boolean in0=tri[2]>=0,in1=tri[V+2]>=0,in2=tri[2*V+2]>=0;
		// also drop a triangle wholly behind (w <= 0) or past any side plane
		if(in0&&in1&&in2){ raster(f,tri,0,V,2*V,mat); return; }
		if(!in0&&!in1&&!in2)return;
		float[] poly=new float[4*V];
		int count=0;
		for(int i=0;i<3;i++){
			int a=i*V,b=((i+1)%3)*V;
			float za=tri[a+2],zb=tri[b+2];
			if(za>=0){ System.arraycopy(tri,a,poly,count*V,V); count++; }
			if((za>=0)!=(zb>=0)){
				float s=za/(za-zb);
				for(int k=0;k<V;k++)poly[count*V+k]=tri[a+k]+(tri[b+k]-tri[a+k])*s;
				count++;
			}
		}
		if(count>=3)raster(f,poly,0,V,2*V,mat);
		if(count==4)raster(f,poly,0,2*V,3*V,mat);
	}

	/**
	 * Fills one triangle whose vertices start at offsets a, b, c of vs (clip space, near plane done).
	 * <p>
	 * In the depth pass ({@link Frame#depthPass}) it only writes the depth of a plain triangle (opaque, no cutout, no shader's
	 * keep: whatever covers a sample is drawn) and its number where it is the nearest: the drawing pass then shades a plain
	 * triangle only where it is that one, and the rest only keep the depth as before - the same pixels with each sample shaded
	 * once. With antialiasing each sample has its own coverage and depth, and a triangle is shaded once per pixel at the middle
	 * of the samples it covers (a GPU's multisampling), its colour going to those of them it is in front at.
	 */
	private void raster(Frame f,float[] vs,int a,int b,int c,Render3DScene.Material mat){
		int id=++drawn; // (its number in the pass: the same in the depth pass and the drawing pass)
		int w=f.w,h=f.h;
		float wa=vs[a+3],wb=vs[b+3],wc=vs[c+3];
		if(wa<=0||wb<=0||wc<=0)return; // only behind the eye after near clipping in a degenerate projection
		float iwa=1/wa,iwb=1/wb,iwc=1/wc;
		// screen positions: pixel centres at +0.5, y down
		float xa=(vs[a]*iwa+1)*0.5f*w,ya=(1-vs[a+1]*iwa)*0.5f*h,za=vs[a+2]*iwa;
		float xb=(vs[b]*iwb+1)*0.5f*w,yb=(1-vs[b+1]*iwb)*0.5f*h,zb=vs[b+2]*iwb;
		float xc=(vs[c]*iwc+1)*0.5f*w,yc=(1-vs[c+1]*iwc)*0.5f*h,zc=vs[c+2]*iwc;
		float area=(xb-xa)*(yc-ya)-(xc-xa)*(yb-ya);
		if(area==0||!Float.isFinite(area))return;
		// counter-clockwise in the scene is clockwise on the y-down screen: area < 0 faces the viewer
		boolean front=(area<0)!=mirrored; // a mirrored node turns the winding (glTF: negative determinant)
		if(!front&&!mat.doubleSided)return;
		int minX=Math.max(0,(int)Math.floor(Math.min(xa,Math.min(xb,xc)))),maxX=Math.min(w-1,(int)Math.ceil(Math.max(xa,Math.max(xb,xc))));
		int minY=Math.max(0,(int)Math.floor(Math.min(ya,Math.min(yb,yc)))),maxY=Math.min(h-1,(int)Math.ceil(Math.max(ya,Math.max(yb,yc))));
		if(minX>maxX||minY>maxY)return;
		// make the winding positive for the edge tests
		if(area<0){ int t=b; b=c; c=t; float tf;
			tf=xb; xb=xc; xc=tf; tf=yb; yb=yc; yc=tf; tf=zb; zb=zc; zc=tf; tf=iwb; iwb=iwc; iwc=tf; area=-area; }
		float invArea=1/area;
		// top-left rule: pixels exactly on a top or left edge are this triangle's, on the other edges the neighbour's
		float biasA=topLeft(xb,yb,xc,yc)?0:-1e-7f,biasB=topLeft(xc,yc,xa,ya)?0:-1e-7f,biasC=topLeft(xa,ya,xb,yb)?0:-1e-7f;
		// its material and shader (ShaderGraph3D, worked out per point after the material's own values; Shading3DWgsl's fs the
		// same), looked up once for the triangles of a material one after another
		ShaderEval3D.Env en=env;
		if(mat!=matNow||f!=matFrame){
			matNow=mat; matFrame=f;
			matBlended=Shading3D.blended(mat); matAdded=Shading3D.added(mat);
			int shader=Shaders3D.of(f.scene,mat);
			matToon=Shaders3D.toonOf(f.scene,mat); matLighting=Shaders3D.lighting(shader);
			matEval=eval(shader);
			if(matEval!=null){ params(f,mat,en); en.mat=mat; }
		}
		boolean blended=matBlended,added=matAdded;
		int toon=matToon,lighting=matLighting;
		ShaderEval3D ev=matEval,out=ev;
		boolean keeps=ev!=null&&ev.keep>=0,setsNormal=ev!=null&&ev.normal>=0;
		boolean plain=!blended&&!mat.cutout&&!keeps;
		if(f.depthPass){
			if(!plain)return;
			for(int y=minY;y<=maxY;y++){
				float py=y+0.5f;
				for(int x=minX;x<=maxX;x++){
					float px=x+0.5f;
					float e0=((xc-xb)*(py-yb)-(yc-yb)*(px-xb)),e1=((xa-xc)*(py-yc)-(ya-yc)*(px-xc)),e2=((xb-xa)*(py-ya)-(yb-ya)*(px-xa));
					if(e0<biasA||e1<biasB||e2<biasC)continue;
					if(e0==0&&biasA<0||e1==0&&biasB<0||e2==0&&biasC<0)continue;
					float l0=e0*invArea,l1=e1*invArea,l2=e2*invArea;
					float z=l0*za+l1*zb+l2*zc;
					int pi=y*w+x;
					if(!(z<depth[pi])||z<0||z>1)continue;
					depth[pi]=z; nearest[pi]=id;
				}
			}
			return;
		}
		boolean byId=f.byId&&plain;
		Render3DScene.Texture baseTex=mat.baseTexture,mrTex=mat.metallicRoughnessTexture,nTex=mat.triplanar?null:mat.normalTexture,occTex=mat.occlusionTexture,emTex=mat.emissiveTexture;
		float bR=mat.baseColor[0],bG=mat.baseColor[1],bB=mat.baseColor[2],bA=mat.baseColor.length>3?mat.baseColor[3]:1;
		float[] tex2=this.tex2,tex=this.tex;
		float[] style=lighting==ShaderGraph3D.TOON?toonStyle:null;
		boolean unlitAll=mat.unlit||mat.sky||lighting==ShaderGraph3D.UNLIT||lighting==ShaderGraph3D.ADD;
		Look3D look=f.scene.look;
		int ss=f.aa,sh=ss-1,pw=f.pw,ph=f.ph; // (1 or 2 samples a side: k&sh and k>>sh a sample's column and row)
		float[] zs=sampleDepths;
		for(int Y=minY/ss;Y<=maxY/ss;Y++){
			pixels:
			for(int X=minX/ss;X<=maxX/ss;X++){
				// its samples here: covered, in front (mask), to be coloured (need: a plain triangle's where it is the nearest)
				int mask=0,need=0,covered=0;
				float sumX=0,sumY=0,l0=0,l1=0,l2=0;
				for(int k=0;k<ss*ss;k++){
					int x=X*ss+(k&sh),y=Y*ss+(k>>sh);
					if(x<minX||x>maxX||y<minY||y>maxY)continue;
					float px=x+0.5f,py=y+0.5f;
					float e0=((xc-xb)*(py-yb)-(yc-yb)*(px-xb)),e1=((xa-xc)*(py-yc)-(ya-yc)*(px-xc)),e2=((xb-xa)*(py-ya)-(yb-ya)*(px-xa));
					if(e0<biasA||e1<biasB||e2<biasC)continue;
					if(e0==0&&biasA<0||e1==0&&biasB<0||e2==0&&biasC<0)continue;
					covered++; sumX+=px; sumY+=py;
					l0=e0*invArea; l1=e1*invArea; l2=e2*invArea; // (one sample: shaded where it is)
					float z=l0*za+l1*zb+l2*zc;
					int pi=y*w+x;
					if(!(z<depth[pi])||z<0||z>1)continue;
					mask|=1<<k; zs[k]=z;
					if(byId){ depth[pi]=z; if(nearest[pi]==id)need|=1<<k; }
				}
				if(mask==0||byId&&need==0)continue;
				if(covered>1){ // (shaded once, at the middle of the samples it covers)
					float px=sumX/covered,py=sumY/covered;
					l0=((xc-xb)*(py-yb)-(yc-yb)*(px-xb))*invArea; l1=((xa-xc)*(py-yc)-(ya-yc)*(px-xc))*invArea; l2=((xb-xa)*(py-ya)-(yb-ya)*(px-xa))*invArea;
				}
				float q0=l0*iwa,q1=l1*iwb,q2=l2*iwc,qs=1/(q0+q1+q2);
				q0*=qs; q1*=qs; q2*=qs;
				float u=q0*vs[a+10]+q1*vs[b+10]+q2*vs[c+10]+mat.uvOffsetU,v=q0*vs[a+11]+q1*vs[b+11]+q2*vs[c+11]+mat.uvOffsetV;
				float r=bR,g=bG,bl=bB,al=bA;
				if(baseTex!=null){
					if(mat.triplanar)triplanar(baseTex,q0*vs[a+4]+q1*vs[b+4]+q2*vs[c+4],q0*vs[a+5]+q1*vs[b+5]+q2*vs[c+5],q0*vs[a+6]+q1*vs[b+6]+q2*vs[c+6],
						q0*vs[a+7]+q1*vs[b+7]+q2*vs[c+7],q0*vs[a+8]+q1*vs[b+8]+q2*vs[c+8],q0*vs[a+9]+q1*vs[b+9]+q2*vs[c+9],mat.triplanarSize,tex,tex2);
					else sample(baseTex,u,v,tex);
					r*=Shading3D.SRGB_TO_LINEAR[(int)(tex[0]*255+0.5f)]; g*=Shading3D.SRGB_TO_LINEAR[(int)(tex[1]*255+0.5f)];
					bl*=Shading3D.SRGB_TO_LINEAR[(int)(tex[2]*255+0.5f)]; al*=tex[3];
				}
				if(mat.cutout&&al<mat.cutoff)continue pixels;
				float wx=q0*vs[a+4]+q1*vs[b+4]+q2*vs[c+4],wy=q0*vs[a+5]+q1*vs[b+5]+q2*vs[c+5],wz=q0*vs[a+6]+q1*vs[b+6]+q2*vs[c+6];
				float vx,vy,vz,dist;
				if(f.ortho){ vx=-f.camForward[0]; vy=-f.camForward[1]; vz=-f.camForward[2];
					dist=(wx-f.eye[0])*f.camForward[0]+(wy-f.eye[1])*f.camForward[1]+(wz-f.eye[2])*f.camForward[2]; }
				else{ vx=f.eye[0]-wx; vy=f.eye[1]-wy; vz=f.eye[2]-wz; dist=(float)Math.sqrt(vx*vx+vy*vy+vz*vz); if(dist>0){ vx/=dist; vy/=dist; vz/=dist; } }
				float nx=q0*vs[a+7]+q1*vs[b+7]+q2*vs[c+7],ny=q0*vs[a+8]+q1*vs[b+8]+q2*vs[c+8],nz=q0*vs[a+9]+q1*vs[b+9]+q2*vs[c+9];
				float nl=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
				if(nl>0){ nx/=nl; ny/=nl; nz/=nl; }
				if(!front){ nx=-nx; ny=-ny; nz=-nz; }
				// the tangent frame (normal maps and a shader's normal) and the tangent-space normal
				float tx=0,ty=0,tz=0,bx=0,by=0,bz=0,mx=0,my=0,mz=1;
				boolean frame=false;
				if(nTex!=null||setsNormal){
					tx=q0*vs[a+12]+q1*vs[b+12]+q2*vs[c+12]; ty=q0*vs[a+13]+q1*vs[b+13]+q2*vs[c+13]; tz=q0*vs[a+14]+q1*vs[b+14]+q2*vs[c+14];
					float hand=vs[a+15]<0?-1:1;
					float d=tx*nx+ty*ny+tz*nz; tx-=nx*d; ty-=ny*d; tz-=nz*d;
					float tl=(float)Math.sqrt(tx*tx+ty*ty+tz*tz);
					if(tl>0){
						frame=true;
						tx/=tl; ty/=tl; tz/=tl;
						bx=(ny*tz-nz*ty)*hand; by=(nz*tx-nx*tz)*hand; bz=(nx*ty-ny*tx)*hand;
					}
				}
				float gnx=nx,gny=ny,gnz=nz; // (the surface's own normal)
				if(nTex!=null&&frame){
					sample(nTex,u,v,tex);
					mx=(tex[0]*2-1)*mat.normalScale; my=(tex[1]*2-1)*mat.normalScale; mz=tex[2]*2-1;
					float sx=tx*mx+bx*my+gnx*mz,sy=ty*mx+by*my+gny*mz,sz=tz*mx+bz*my+gnz*mz;
					float sl=(float)Math.sqrt(sx*sx+sy*sy+sz*sz);
					if(sl>0){ nx=sx/sl; ny=sy/sl; nz=sz/sl; }
				}
				float metallic=mat.metallic,rough=mat.roughness,occ=1;
				if(mrTex!=null){ sample(mrTex,u,v,tex); rough*=tex[1]; metallic*=tex[2]; }
				if(occTex!=null){ sample(occTex,u,v,tex); occ=1+mat.occlusionStrength*(tex[0]-1); }
				float eR=mat.emissive[0],eG=mat.emissive[1],eB=mat.emissive[2];
				if(emTex!=null){ sample(emTex,u,v,tex);
					eR*=Shading3D.SRGB_TO_LINEAR[(int)(tex[0]*255+0.5f)]; eG*=Shading3D.SRGB_TO_LINEAR[(int)(tex[1]*255+0.5f)]; eB*=Shading3D.SRGB_TO_LINEAR[(int)(tex[2]*255+0.5f)]; }
				float pigment=Float.NaN;
				if(ev!=null){
					float[] in=en.in;
					in[AT_UV]=u; in[AT_UV+1]=v;
					in[AT_POSITION]=q0*vs[a+16]+q1*vs[b+16]+q2*vs[c+16]; in[AT_POSITION+1]=q0*vs[a+17]+q1*vs[b+17]+q2*vs[c+17]; in[AT_POSITION+2]=q0*vs[a+18]+q1*vs[b+18]+q2*vs[c+18];
					in[AT_WORLD_POSITION]=wx; in[AT_WORLD_POSITION+1]=wy; in[AT_WORLD_POSITION+2]=wz;
					float ox=q0*vs[a+19]+q1*vs[b+19]+q2*vs[c+19],oy=q0*vs[a+20]+q1*vs[b+20]+q2*vs[c+20],oz=q0*vs[a+21]+q1*vs[b+21]+q2*vs[c+21];
					float ol=(float)Math.sqrt(ox*ox+oy*oy+oz*oz);
					if(ol>0){ ox/=ol; oy/=ol; oz/=ol; }
					in[AT_OBJECT_NORMAL]=ox; in[AT_OBJECT_NORMAL+1]=oy; in[AT_OBJECT_NORMAL+2]=oz;
					in[AT_WORLD_NORMAL]=nx; in[AT_WORLD_NORMAL+1]=ny; in[AT_WORLD_NORMAL+2]=nz;
					in[AT_VIEW]=vx; in[AT_VIEW+1]=vy; in[AT_VIEW+2]=vz;
					in[AT_VIEW_NORMAL]=nx*f.camRight[0]+ny*f.camRight[1]+nz*f.camRight[2]; in[AT_VIEW_NORMAL+1]=nx*f.camUp[0]+ny*f.camUp[1]+nz*f.camUp[2]; in[AT_VIEW_NORMAL+2]=-(nx*f.camForward[0]+ny*f.camForward[1]+nz*f.camForward[2]);
					in[AT_BASE]=r; in[AT_BASE+1]=g; in[AT_BASE+2]=bl;
					in[AT_ALPHA]=al;
					in[AT_METALLIC]=metallic;
					in[AT_ROUGHNESS]=rough;
					in[AT_EMISSIVE]=eR; in[AT_EMISSIVE+1]=eG; in[AT_EMISSIVE+2]=eB;
					in[AT_OCCLUSION]=occ;
					in[AT_NORMAL]=mx; in[AT_NORMAL+1]=my; in[AT_NORMAL+2]=mz;
					if(ev.readsLight){ // (the key light, by the normal before the graph's: §13.4)
						float[] k=key;
						Shading3D.keyLightAt(f.lights,f.shadowMaps,keyLight,wx,wy,wz,nx,ny,nz,k);
						in[AT_LIGHT_DIRECTION]=k[0]; in[AT_LIGHT_DIRECTION+1]=k[1]; in[AT_LIGHT_DIRECTION+2]=k[2];
						in[AT_LIGHT_COLOR]=k[3]; in[AT_LIGHT_COLOR+1]=k[4]; in[AT_LIGHT_COLOR+2]=k[5];
						in[AT_LIGHT_SHADOW]=k[6];
						in[AT_AMBIENT_LIGHT]=k[7]; in[AT_AMBIENT_LIGHT+1]=k[8]; in[AT_AMBIENT_LIGHT+2]=k[9];
					}
					ev.run(en,false);
					float[] rg=en.regs;
					if(keeps&&!(rg[out.keep]>=0.5f))continue pixels;
					if(out.baseColor>=0){ r=rg[out.baseColor]; g=rg[out.baseColor+1]; bl=rg[out.baseColor+2]; }
					if(out.alpha>=0)al=Math.max(0,Math.min(1,rg[out.alpha]));
					if(out.metallic>=0)metallic=rg[out.metallic];
					if(out.roughness>=0)rough=rg[out.roughness];
					if(out.emissive>=0){ eR=rg[out.emissive]; eG=rg[out.emissive+1]; eB=rg[out.emissive+2]; }
					if(out.occlusion>=0)occ=rg[out.occlusion];
					if(setsNormal&&frame){
						float sx0=rg[out.normal],sy0=rg[out.normal+1],sz0=rg[out.normal+2];
						float sx=tx*sx0+bx*sy0+gnx*sz0,sy=ty*sx0+by*sy0+gny*sz0,sz=tz*sx0+bz*sy0+gnz*sz0;
						float sl=(float)Math.sqrt(sx*sx+sy*sy+sz*sz);
						if(sl>0){ nx=sx/sl; ny=sy/sl; nz=sz/sl; }
					}
					if(style!=null){
						style[0]=Math.max(1,Math.min(8,(float)Math.floor(rg[out.toonBands]+0.5f)));
						style[1]=rg[out.toonSoftness]; style[2]=rg[out.toonHighlight]; style[3]=rg[out.toonRim];
						style[4]=rg[out.shadowColor]; style[5]=rg[out.shadowColor+1]; style[6]=rg[out.shadowColor+2];
					}
					if(out.pigment>=0)pigment=rg[out.pigment];
				}
				float[] lit=null;
				if(f.lit!=null&&!mat.unlit){
					lit=f.lit;
					for(int li=0;li<f.lights.count;li++){
						lit[li]=1;
						if(f.lights.shadowSlot[li]<0)continue;
						float lx=f.lights.vec[li*3],ly=f.lights.vec[li*3+1],lz=f.lights.vec[li*3+2];
						if(f.lights.point[li]){ // (toward the light from the point)
							lx-=wx; ly-=wy; lz-=wz;
							float ll=(float)Math.sqrt(lx*lx+ly*ly+lz*lz);
							if(ll>0){ lx/=ll; ly/=ll; lz/=ll; }
						}
						float ndl=nx*lx+ny*ly+nz*lz;
						if(ndl>0)lit[li]=Shading3D.shadow(f.lights,f.shadowMaps,li,wx,wy,wz,ndl);
					}
				}
				Shading3D.shade(f.lights,unlitAll,r,g,bl,metallic,rough,mat.specular,mat.shininess,occ,eR,eG,eB,wx,wy,wz,nx,ny,nz,vx,vy,vz,mat.sky?-1e30f:dist,lit,toon,style,pigment,added,shaded); // (the sky: no fog)
				Shading3D.grade(look,shaded,(X+0.5f)/pw,(Y+0.5f)/ph);
				int argb=added||blended?0:Shading3D.toArgb(shaded[0],shaded[1],shaded[2]);
				for(int k=0;k<ss*ss;k++){
					if((mask>>k&1)==0)continue;
					int pi=(Y*ss+(k>>sh))*w+X*ss+(k&sh);
					if(added){ color[pi]=Shading3D.blendAdd(shaded[0],shaded[1],shaded[2],al,color[pi]); continue; } // (depth kept)
					if(blended){ color[pi]=Shading3D.blendOver(shaded[0],shaded[1],shaded[2],al,color[pi]); continue; }
					if(byId){ if((need>>k&1)!=0)color[pi]=argb; continue; } // (its depth written above)
					depth[pi]=zs[k];
					color[pi]=argb;
				}
			}
		}
	}

	// ================================================================== the shadow map

	private final float[][] shadowBuffers=new float[Shading3D.MAX_SHADOW_VIEWS][];

	/** The depths seen in a shadow view (tileSize², 1 where nothing is), the casters drawn both sides; a perspective view's
	 *  triangles with a corner behind its near plane are left out (the GPU clips them) */
	private float[] shadowMap(Render3DScene scene,Shading3D.Lights lights,int slot){
		float[] vp=lights.shadowViewProj[slot];
		boolean persp=lights.viewPerspective[slot];
		int n=lights.tileSize;
		float[] shadow=shadowBuffers[slot];
		if(shadow==null||shadow.length!=n*n)shadowBuffers[slot]=shadow=new float[n*n];
		Arrays.fill(shadow,1f);
		for(Render3DScene.Node node:scene.nodes){
			if(!node.visible||!node.castsShadow||node.mesh==null)continue;
			float[] m=Math3D.mul(vp,node.world);
			int[] slots=node.mesh.triangleSlots;
			float[] p=node.mesh.positions;
			int[] ix=node.mesh.indices;
			int vc=p.length/3;
			float[] sx=new float[vc],sy=new float[vc],sz=new float[vc];
			for(int i=0;i<vc;i++){
				float x=p[i*3],y=p[i*3+1],z=p[i*3+2];
				float w=persp?m[3]*x+m[7]*y+m[11]*z+m[15]:1;
				if(persp&&w<=1e-6f){ sz[i]=Float.NaN; continue; }
				sx[i]=((m[0]*x+m[4]*y+m[8]*z+m[12])/w+1)*0.5f*n;
				sy[i]=(1-(m[1]*x+m[5]*y+m[9]*z+m[13])/w)*0.5f*n;
				sz[i]=(m[2]*x+m[6]*y+m[10]*z+m[14])/w;
			}
			for(int t=0;t<ix.length;t+=3){
				if(Shading3D.blended(node.material(slots[t/3])))continue;
				float z0=sz[ix[t]],z1=sz[ix[t+1]],z2=sz[ix[t+2]];
				if(persp&&(!(z0>=0)||!(z1>=0)||!(z2>=0)))continue; // (behind or across the near plane)
				depthTriangle(shadow,n,sx[ix[t]],sy[ix[t]],z0,sx[ix[t+1]],sy[ix[t+1]],z1,sx[ix[t+2]],sy[ix[t+2]],z2);
			}
		}
		return shadow;
	}

	/** One triangle's depths into the map (nearest kept), pixel centres, the top-left rule, either winding */
	private static void depthTriangle(float[] map,int n,float xa,float ya,float za,float xb,float yb,float zb,float xc,float yc,float zc){
		float area=(xb-xa)*(yc-ya)-(xc-xa)*(yb-ya);
		if(area==0||!Float.isFinite(area))return;
		if(area<0){ float t; t=xb; xb=xc; xc=t; t=yb; yb=yc; yc=t; t=zb; zb=zc; zc=t; area=-area; }
		int minX=Math.max(0,(int)Math.floor(Math.min(xa,Math.min(xb,xc)))),maxX=Math.min(n-1,(int)Math.ceil(Math.max(xa,Math.max(xb,xc))));
		int minY=Math.max(0,(int)Math.floor(Math.min(ya,Math.min(yb,yc)))),maxY=Math.min(n-1,(int)Math.ceil(Math.max(ya,Math.max(yb,yc))));
		if(minX>maxX||minY>maxY)return;
		boolean tlA=topLeft(xb,yb,xc,yc),tlB=topLeft(xc,yc,xa,ya),tlC=topLeft(xa,ya,xb,yb);
		float inv=1/area;
		for(int y=minY;y<=maxY;y++){
			float py=y+0.5f;
			for(int x=minX;x<=maxX;x++){
				float px=x+0.5f;
				float e0=(xc-xb)*(py-yb)-(yc-yb)*(px-xb),e1=(xa-xc)*(py-yc)-(ya-yc)*(px-xc),e2=(xb-xa)*(py-ya)-(yb-ya)*(px-xa);
				if(e0<0||e1<0||e2<0)continue;
				if(e0==0&&!tlA||e1==0&&!tlB||e2==0&&!tlC)continue;
				float z=(e0*za+e1*zb+e2*zc)*inv;
				if(z<0||z>1)continue;
				int i=y*n+x;
				if(z<map[i])map[i]=z;
			}
		}
	}

	/** Is the edge p→q (positive winding, y down: inside where the edge function is positive) a top or left edge */
	private static boolean topLeft(float px,float py,float qx,float qy){
		float dx=qx-px,dy=qy-py;
		return (dy==0&&dx>0)||dy<0;
	}

	/** Samples t at u,v into out (r,g,b,a 0..1, sRGB values as stored) */
	/** The base texture seen from the three axes at a world point, blended by how much the normal faces each (Shading3DWgsl the same) */
	private static void triplanar(Render3DScene.Texture t,float wx,float wy,float wz,float nx,float ny,float nz,float size,float[] out,float[] one){
		float s=1/Math.max(0.001f,size);
		float bx=nx*nx,by=ny*ny,bz=nz*nz; bx*=bx; by*=by; bz*=bz;
		float sum=Math.max(1e-4f,bx+by+bz); bx/=sum; by/=sum; bz/=sum;
		float r=0,g=0,b=0,a=0;
		sample(t,wz*s,wy*s,one); r+=one[0]*bx; g+=one[1]*bx; b+=one[2]*bx; a+=one[3]*bx;
		sample(t,wx*s,wz*s,one); r+=one[0]*by; g+=one[1]*by; b+=one[2]*by; a+=one[3]*by;
		sample(t,wx*s,wy*s,one); r+=one[0]*bz; g+=one[1]*bz; b+=one[2]*bz; a+=one[3]*bz;
		out[0]=r; out[1]=g; out[2]=b; out[3]=a;
	}
	static void sample(Render3DScene.Texture t,float u,float v,float[] out){
		int tw=t.width,th=t.height;
		float fx=u*tw-0.5f,fy=v*th-0.5f;
		if(!t.smooth){
			int x=wrap((int)Math.floor(u*tw),tw,t.repeat),y=wrap((int)Math.floor(v*th),th,t.repeat);
			unpack(t.argb[y*tw+x],out,1,0);
			return;
		}
		int x0=(int)Math.floor(fx),y0=(int)Math.floor(fy);
		float ax=fx-x0,ay=fy-y0;
		int x1,y1;
		if(t.repeat){ // (the next texel from the one wrapped: one division a side at most)
			x0=wrap(x0,tw,true); y0=wrap(y0,th,true);
			x1=x0+1==tw?0:x0+1; y1=y0+1==th?0:y0+1;
		}else{
			x1=wrap(x0+1,tw,false); y1=wrap(y0+1,th,false);
			x0=wrap(x0,tw,false); y0=wrap(y0,th,false);
		}
		out[0]=out[1]=out[2]=out[3]=0;
		unpack(t.argb[y0*tw+x0],out,(1-ax)*(1-ay),1);
		unpack(t.argb[y0*tw+x1],out,ax*(1-ay),1);
		unpack(t.argb[y1*tw+x0],out,(1-ax)*ay,1);
		unpack(t.argb[y1*tw+x1],out,ax*ay,1);
	}

	private static int wrap(int i,int n,boolean repeat){
		if(repeat){
			if(i>=0&&i<n)return i;
			if((n&n-1)==0)return i&n-1; // (a power of two, below 0 too)
			i%=n; return i<0?i+n:i;
		}
		return i<0?0:i>=n?n-1:i;
	}

	/** out = out·keep + pixel·weight (keep 0 replaces, 1 adds) */
	private static void unpack(int argb,float[] out,float weight,float keep){
		float k=weight/255f;
		out[0]=out[0]*keep+(argb>>16&255)*k; out[1]=out[1]*keep+(argb>>8&255)*k;
		out[2]=out[2]*keep+(argb&255)*k; out[3]=out[3]*keep+(argb>>>24)*k;
	}

	/** Averages each aa×aa block into out */
	private void resolve(int w,int h,int aa,int width,int height,int[] out){
		if(aa==1){ System.arraycopy(color,0,out,0,width*height); return; }
		int n=aa*aa;
		for(int y=0;y<height;y++)for(int x=0;x<width;x++){
			int sa=0,sr=0,sg=0,sb=0;
			for(int j=0;j<aa;j++){
				int row=(y*aa+j)*w+x*aa;
				for(int i=0;i<aa;i++){ int c=color[row+i]; sa+=c>>>24; sr+=c>>16&255; sg+=c>>8&255; sb+=c&255; }
			}
			out[y*width+x]=(sa+n/2)/n<<24|(sr+n/2)/n<<16|(sg+n/2)/n<<8|(sb+n/2)/n;
		}
	}
}
