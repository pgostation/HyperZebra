/**
 * Drawing 3D particles (PARTICLE-3D-SPEC-ja.md §6, §7.1): what every renderer does the same way. A particle is a square (or,
 * facing its velocity, a long one) of its size round its place, turned toward the eye with the world's up as its up (not the
 * picture's: a head tilted in VR does not turn the particles, and both eyes see one square) - or flat on the ground, or
 * upright - coloured by its RGBA times its picture's cell (the atlas, or its own texture cut into cells: a flipbook), unlit
 * unless lit (light), fogged by its distance, faded out near the eye, and blended over what is there (normal) or added to
 * it (add). They are depth tested and never write depth or cast shadows.
 * <p>
 * The software renderer calls {@link #draw}; the GPU backends draw the same squares in Shading3DWgsl's vsParticle/fsParticle
 * from the same instance data ({@link #instances}). Change them together.
 */
final class Particles3D {
	private Particles3D(){}

	/** floats per particle in Render3DScene.Particles.data (and per GPU instance: 48 bytes) */
	static final int FLOATS=12;
	/** the pictures' cells in the atlas, by the particle property's names */
	static final int CIRCLE=0,SQUARE=1,SPARK=2,STAR=3,PUFF=4,RING=5,FLARE=6;
	static final String[] SHAPES={"circle","square","spark","star","puff","ring","flare"};
	static int shapeOf(String name){ for(int i=0;i<SHAPES.length;i++)if(SHAPES[i].equalsIgnoreCase(name))return i; return -1; }

	/** the atlas: COLS × ROWS cells of CELL pixels, white with the shapes in its alpha */
	static final int CELL=64,COLS=4,ROWS=2;
	private static Render3DScene.Texture atlas;
	static synchronized Render3DScene.Texture atlas(){
		if(atlas!=null)return atlas;
		int w=CELL*COLS,h=CELL*ROWS;
		int[] px=new int[w*h];
		for(int c=0;c<COLS*ROWS;c++){
			int ox=c%COLS*CELL,oy=c/COLS*CELL;
			for(int y=0;y<CELL;y++)for(int x=0;x<CELL;x++){
				float u=(x+0.5f)/CELL*2-1,v=(y+0.5f)/CELL*2-1;
				float a=Math.max(0,Math.min(1,alpha(c,u,v)));
				px[(oy+y)*w+ox+x]=Math.round(a*255)<<24|0xffffff;
			}
		}
		Render3DScene.Texture t=new Render3DScene.Texture(w,h,px);
		t.smooth=true; t.repeat=false;
		atlas=t;
		return t;
	}
	/** a shape's alpha at u,v (-1..1 across its cell; v down; a spark is long along v) */
	private static float alpha(int shape,float u,float v){
		float r2=u*u+v*v,r=(float)Math.sqrt(r2);
		switch(shape){
			case SQUARE: return (1-Math.max(Math.abs(u),Math.abs(v)))/0.12f;
			case SPARK:{ float a=Math.max(0,1-u*u),b=Math.max(0,1-v*v); return a*a*a*b; }
			case STAR:{
				double t=Math.atan2(v,u);
				float edge=0.38f+0.58f*(float)Math.pow(Math.abs(Math.cos(2.5*t)),3);
				return (edge-r)/0.08f;
			}
			case PUFF:{
				if(r2>=1)return 0;
				float k=(float)Math.pow(1-r2,1.5);
				return k*(0.55f+0.45f*Shaders3D.noise(u*2.6f+7,v*2.6f+3));
			}
			case RING:{ float k=Math.max(0,1-Math.abs(r-0.72f)/0.2f); return r>=1?0:k*k; }
			case FLARE:{
				float cross=Math.max((float)Math.exp(-Math.abs(u)*14)*Math.max(0,1-Math.abs(v)),(float)Math.exp(-Math.abs(v)*14)*Math.max(0,1-Math.abs(u)));
				float core=r2<1?(float)Math.pow(1-r2,4):0;
				return cross+core;
			}
			default: if(r2>=1)return 0; return (1-r2)*(1-r2); // CIRCLE (and the spare cell)
		}
	}
	/** a cell's u,v (0..1 across it) in the atlas, half a texel in from its edges (no bleeding from the next cell) */
	static float atlasU(int shape,float u){ float h=0.5f/CELL; return (shape%COLS+h+u*(1-2*h))/COLS; }
	static float atlasV(int shape,float v){ float h=0.5f/CELL; return (shape/COLS+h+v*(1-2*h))/ROWS; }

	/** The particles' picture: their texture, else the atlas */
	static Render3DScene.Texture picture(Render3DScene.Particles ps){ return ps.texture!=null?ps.texture:atlas(); }
	/** Its picture's cells: columns, rows, and how far in from a cell's edges its u,v start (half a texel, as a share of the cell) */
	static float[] grid(Render3DScene.Particles ps){
		if(ps.texture==null)return new float[]{COLS,ROWS,0.5f/CELL};
		int cols=Math.max(1,ps.cols),rows=Math.max(1,ps.rows);
		return new float[]{cols,rows,0.5f/Math.max(1,Math.min(ps.texture.width/cols,ps.texture.height/rows))};
	}
	/** A cell's u (0..1 across it) in its picture by its grid (the atlas: atlasU) */
	static float cellU(float[] g,int cell,float u){ int cols=(int)g[0]; return (Math.floorMod(cell,cols)+g[2]+u*(1-2*g[2]))/cols; }
	static float cellV(float[] g,int cell,float v){ int cols=(int)g[0],rows=(int)g[1]; return (Math.min(rows-1,Math.floorDiv(cell,cols))+g[2]+v*(1-2*g[2]))/rows; }

	/**
	 * What a lit emitter's colours are multiplied by (linear rgb): the ambient light and each directional light's colour times
	 * its intensity, half of it (a puff lit from one side), each at most 1 (lit particles are only darkened); 1,1,1 unlit
	 */
	static float[] light(Render3DScene scene,Render3DScene.Particles ps){
		if(!ps.lit)return new float[]{1,1,1};
		float r=scene.ambient[0],g=scene.ambient[1],b=scene.ambient[2];
		for(Render3DScene.Light l:scene.lights){
			if(!l.enabled||l.type!=Render3DScene.Light.DIRECTIONAL)continue;
			r+=l.color[0]*l.intensity*0.5f; g+=l.color[1]*l.intensity*0.5f; b+=l.color[2]*l.intensity*0.5f;
		}
		return new float[]{Math.max(0,Math.min(1,r)),Math.max(0,Math.min(1,g)),Math.max(0,Math.min(1,b))};
	}

	/** The RGBA bytes of a particle colour (sRGB rgb, alpha 0..1) as the float its data holds */
	static float rgba(int rgb,float alpha){
		int a=Math.max(0,Math.min(255,Math.round(alpha*255)));
		return Float.intBitsToFloat(a<<24|(rgb&255)<<16|(rgb>>8&255)<<8|(rgb>>16&255));
	}

	// ================================================================== the squares

	/**
	 * The four corners of a particle (x,y,z each, in the order: -u-v, +u-v, -u+v, +u+v of its picture; v down the picture) into
	 * out[0..11]: turned toward eye (orthographic: against camForward), up the world's up; facing velocity, long along its speed
	 */
	static void corners(Render3DScene.Particles ps,float[] d,int o,float[] eye,boolean ortho,float[] camForward,float[] camRight,float[] out){
		float px=d[o],py=d[o+1],pz=d[o+2],half=d[o+6]*0.5f;
		float tx,ty,tz;
		if(ortho){ tx=-camForward[0]; ty=-camForward[1]; tz=-camForward[2]; }
		else{
			tx=eye[0]-px; ty=eye[1]-py; tz=eye[2]-pz;
			float l=(float)Math.sqrt(tx*tx+ty*ty+tz*tz);
			if(l>1e-6f){ tx/=l; ty/=l; tz/=l; }else{ tx=-camForward[0]; ty=-camForward[1]; tz=-camForward[2]; }
		}
		if(ps.facing==Render3DScene.Particles.FACE_FLAT){ // flat on the ground: u along x, v along z, turned round y
			float c=(float)Math.cos(d[o+7]),s=(float)Math.sin(d[o+7]);
			float ax=c*half,az=-s*half,bx=s*half,bz=c*half;
			put(out,0,px-ax-bx,py,pz-az-bz);
			put(out,1,px+ax-bx,py,pz+az-bz);
			put(out,2,px-ax+bx,py,pz-az+bz);
			put(out,3,px+ax+bx,py,pz+az+bz);
			return;
		}
		if(ps.facing==Render3DScene.Particles.FACE_VELOCITY){
			float vx=d[o+3],vy=d[o+4],vz=d[o+5],sp=(float)Math.sqrt(vx*vx+vy*vy+vz*vz);
			if(sp>1e-4f){
				float ax=vx/sp,ay=vy/sp,az=vz/sp;
				float sx=ay*tz-az*ty,sy=az*tx-ax*tz,sz=ax*ty-ay*tx,sl=(float)Math.sqrt(sx*sx+sy*sy+sz*sz);
				if(sl>1e-4f){
					sx/=sl; sy/=sl; sz/=sl;
					float along=half*(1+ps.stretch*sp);
					// v runs down the picture: its top (v 0) at the front of the particle
					put(out,0,px-sx*half+ax*along,py-sy*half+ay*along,pz-sz*half+az*along);
					put(out,1,px+sx*half+ax*along,py+sy*half+ay*along,pz+sz*half+az*along);
					put(out,2,px-sx*half-ax*along,py-sy*half-ay*along,pz-sz*half-az*along);
					put(out,3,px+sx*half-ax*along,py+sy*half-ay*along,pz+sz*half-az*along);
					return;
				}
			}
		}
		// right = up × toward the eye (the camera's right when looking straight up or down)
		float rx=tz,ry=0,rz=-tx,rl=(float)Math.sqrt(rx*rx+rz*rz);
		if(rl<1e-3f){ rx=camRight[0]; ry=camRight[1]; rz=camRight[2]; rl=(float)Math.sqrt(rx*rx+ry*ry+rz*rz); }
		rx/=rl; ry/=rl; rz/=rl;
		float ux=ty*rz-tz*ry,uy=tz*rx-tx*rz,uz=tx*ry-ty*rx;
		if(ps.facing==Render3DScene.Particles.FACE_UP){ ux=0; uy=1; uz=0; } // (upright: turning round y only, never tilted)
		float turn=ps.facing==Render3DScene.Particles.FACE_CAMERA?d[o+7]:0;
		float c=(float)Math.cos(turn),s=(float)Math.sin(turn);
		float ax=(rx*c+ux*s)*half,ay=(ry*c+uy*s)*half,az=(rz*c+uz*s)*half;
		float bx=(ux*c-rx*s)*half,by=(uy*c-ry*s)*half,bz=(uz*c-rz*s)*half;
		put(out,0,px-ax+bx,py-ay+by,pz-az+bz);
		put(out,1,px+ax+bx,py+ay+by,pz+az+bz);
		put(out,2,px-ax-bx,py-ay-by,pz-az-bz);
		put(out,3,px+ax-bx,py+ay-by,pz+az-bz);
	}
	private static void put(float[] out,int k,float x,float y,float z){ out[k*3]=x; out[k*3+1]=y; out[k*3+2]=z; }

	/** How much a particle at that distance from the eye shows (near fade): 0 nearer than nf[0], 1 from nf[1] */
	static float nearFade(float[] nf,float dist){
		if(nf[1]<=0)return 1;
		if(dist<=nf[0])return 0;
		return nf[1]<=nf[0]?1:Math.min(1,(dist-nf[0])/(nf[1]-nf[0]));
	}

	/** Where the particles face: the scene's particle eye, else its camera */
	static float[] eye(Render3DScene scene){ return scene.particleEye!=null?scene.particleEye:scene.camera.position; }

	/** How many particles a software picture draws at most (the rest thinned evenly: §6.3) */
	static final int SOFTWARE_MOST=8000;
	/** Every how many particles one is drawn so that the scene's draw at most `most` */
	static int thinning(Render3DScene scene,int most){
		int all=0;
		for(Render3DScene.Particles p:scene.particles)all+=p.count;
		return all<=most?1:(all+most-1)/most;
	}

	// ================================================================== the software drawing

	/**
	 * One emitter's particles into a picture (w × h, its depths; the opaque drawn), each `every`-th one: corners projected,
	 * two triangles filled at pixel centres with the picture's u,v perspective-correct, depth tested, not written
	 */
	static void draw(Render3DScene scene,Render3DScene.Particles ps,float[] viewProj,int w,int h,float[] depth,int[] color,int every){
		Render3DScene.Texture tex=picture(ps);
		float[] grid=grid(ps),lit=light(scene,ps);
		float[] eye=eye(scene),fwd=Math3D.rotate(scene.camera.rotation,new float[]{0,0,-1}),right=Math3D.rotate(scene.camera.rotation,new float[]{1,0,0});
		boolean ortho=scene.camera.projection==Render3DScene.Camera.ORTHOGRAPHIC;
		float[] cam=scene.camera.position;
		float fogR=Shading3D.SRGB_TO_LINEAR[scene.fogColor>>16&255],fogG=Shading3D.SRGB_TO_LINEAR[scene.fogColor>>8&255],fogB=Shading3D.SRGB_TO_LINEAR[scene.fogColor&255];
		boolean fog=scene.fogFar>scene.fogNear;
		if(ps.blend==Render3DScene.Particles.ADD)fogR=fogG=fogB=0; // (added ones fade out in the fog: Shading3D.shade)
		float[] c=new float[12],clip=new float[16],smp=new float[4],shaded=new float[3];
		float[] d=ps.data;
		int[] order=order(scene,ps,eye);
		for(int idx=0;idx<order.length;idx++){
			int i=order[idx];
			if(i%every!=0)continue;
			int o=i*FLOATS;
			float dx=d[o]-cam[0],dy=d[o+1]-cam[1],dz=d[o+2]-cam[2];
			float dist=ortho?dx*fwd[0]+dy*fwd[1]+dz*fwd[2]:(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
			float show=nearFade(ps.nearFade,dist);
			if(show<=0)continue;
			int bits=Float.floatToRawIntBits(d[o+8]);
			float al=(bits>>>24)/255f*show;
			if(al<=0)continue;
			corners(ps,d,o,eye,ortho,fwd,right,c);
			boolean behind=false;
			for(int k=0;k<4;k++){
				float x=c[k*3],y=c[k*3+1],z=c[k*3+2];
				clip[k*4]=viewProj[0]*x+viewProj[4]*y+viewProj[8]*z+viewProj[12];
				clip[k*4+1]=viewProj[1]*x+viewProj[5]*y+viewProj[9]*z+viewProj[13];
				clip[k*4+2]=viewProj[2]*x+viewProj[6]*y+viewProj[10]*z+viewProj[14];
				clip[k*4+3]=viewProj[3]*x+viewProj[7]*y+viewProj[11]*z+viewProj[15];
				if(clip[k*4+2]<0||clip[k*4+3]<=0)behind=true; // (across the near plane: left out, as near-faded ones are)
			}
			if(behind)continue;
			float r=Shading3D.SRGB_TO_LINEAR[bits&255]*lit[0],g=Shading3D.SRGB_TO_LINEAR[bits>>8&255]*lit[1],b=Shading3D.SRGB_TO_LINEAR[bits>>16&255]*lit[2];
			if(fog){ float f=Math.max(0,Math.min(1,(dist-scene.fogNear)/(scene.fogFar-scene.fogNear))); r+=(fogR-r)*f; g+=(fogG-g)*f; b+=(fogB-b)*f; }
			int shape=(int)d[o+9];
			tri(scene,ps,clip,0,1,2,0,0,1,0,0,1,shape,grid,r,g,b,al,w,h,depth,color,tex,smp,shaded);
			tri(scene,ps,clip,1,3,2,1,0,1,1,0,1,shape,grid,r,g,b,al,w,h,depth,color,tex,smp,shaded);
		}
	}
	/** The order the particles are drawn in: normal ones the farthest first (see-through over see-through), added ones as they are */
	private static int[] order(Render3DScene scene,Render3DScene.Particles ps,float[] eye){
		int n=ps.count;
		int[] out=new int[n];
		if(ps.blend==Render3DScene.Particles.ADD){ for(int i=0;i<n;i++)out[i]=i; return out; }
		return farthestFirst(ps,scene.camera);
	}
	/** The particles by their depth in front of the camera, the farthest first (ties: their order) - the GPU's instances too */
	static int[] farthestFirst(Render3DScene.Particles ps,Render3DScene.Camera cam){
		int n=ps.count;
		float[] f=Math3D.rotate(cam.rotation,new float[]{0,0,-1});
		long[] keys=new long[n];
		float[] d=ps.data;
		for(int i=0;i<n;i++){
			int o=i*FLOATS;
			float z=(d[o]-cam.position[0])*f[0]+(d[o+1]-cam.position[1])*f[1]+(d[o+2]-cam.position[2])*f[2];
			int zb=Float.floatToIntBits(z);
			zb=zb<0?~zb:zb|0x80000000; // (sortable as unsigned)
			keys[i]=((long)(~zb&0xffffffffL))<<31|i; // (farthest first; non-negative longs)
		}
		java.util.Arrays.sort(keys);
		int[] out=new int[n];
		for(int i=0;i<n;i++)out[i]=(int)keys[i];
		return out;
	}

	private static void tri(Render3DScene scene,Render3DScene.Particles ps,float[] clip,int a,int b,int c,float ua,float va,float ub,float vb,float uc,float vc,int shape,float[] grid,
			float r,float g,float bl,float alpha,int w,int h,float[] depth,int[] color,Render3DScene.Texture tex,float[] smp,float[] shaded){
		float wa=clip[a*4+3],wb=clip[b*4+3],wc=clip[c*4+3];
		float iwa=1/wa,iwb=1/wb,iwc=1/wc;
		float xa=(clip[a*4]*iwa+1)*0.5f*w,ya=(1-clip[a*4+1]*iwa)*0.5f*h,za=clip[a*4+2]*iwa;
		float xb=(clip[b*4]*iwb+1)*0.5f*w,yb=(1-clip[b*4+1]*iwb)*0.5f*h,zb=clip[b*4+2]*iwb;
		float xc=(clip[c*4]*iwc+1)*0.5f*w,yc=(1-clip[c*4+1]*iwc)*0.5f*h,zc=clip[c*4+2]*iwc;
		float area=(xb-xa)*(yc-ya)-(xc-xa)*(yb-ya);
		if(area==0||!Float.isFinite(area))return;
		if(area<0){ // (both sides: make the winding positive)
			float t; int ti;
			t=xb; xb=xc; xc=t; t=yb; yb=yc; yc=t; t=zb; zb=zc; zc=t; t=iwb; iwb=iwc; iwc=t;
			t=ub; ub=uc; uc=t; t=vb; vb=vc; vc=t; ti=b; b=c; c=ti; area=-area;
		}
		int minX=Math.max(0,(int)Math.floor(Math.min(xa,Math.min(xb,xc)))),maxX=Math.min(w-1,(int)Math.ceil(Math.max(xa,Math.max(xb,xc))));
		int minY=Math.max(0,(int)Math.floor(Math.min(ya,Math.min(yb,yc)))),maxY=Math.min(h-1,(int)Math.ceil(Math.max(ya,Math.max(yb,yc))));
		if(minX>maxX||minY>maxY)return;
		float inv=1/area;
		boolean add=ps.blend==Render3DScene.Particles.ADD;
		Look3D look=scene.look;
		for(int y=minY;y<=maxY;y++){
			float py=y+0.5f;
			for(int x=minX;x<=maxX;x++){
				float px=x+0.5f;
				float e0=(xc-xb)*(py-yb)-(yc-yb)*(px-xb),e1=(xa-xc)*(py-yc)-(ya-yc)*(px-xc),e2=(xb-xa)*(py-ya)-(yb-ya)*(px-xa);
				if(e0<0||e1<0||e2<0)continue;
				if(e0==0&&!topLeft(xb,yb,xc,yc)||e1==0&&!topLeft(xc,yc,xa,ya)||e2==0&&!topLeft(xa,ya,xb,yb))continue;
				float l0=e0*inv,l1=e1*inv,l2=e2*inv;
				float z=l0*za+l1*zb+l2*zc;
				int pi=y*w+x;
				if(!(z<depth[pi])||z<0||z>1)continue;
				float q0=l0*iwa,q1=l1*iwb,q2=l2*iwc,qs=1/(q0+q1+q2);
				q0*=qs; q1*=qs; q2*=qs;
				float u=q0*ua+q1*ub+q2*uc,v=q0*va+q1*vb+q2*vc;
				SoftwareRenderer3D.sample(tex,cellU(grid,shape,u),cellV(grid,shape,v),smp);
				float op=alpha*smp[3];
				if(op<=0.002f)continue;
				// (its colour times its picture's: the atlas is white)
				shaded[0]=r*Shading3D.SRGB_TO_LINEAR[Math.round(smp[0]*255)&255]; shaded[1]=g*Shading3D.SRGB_TO_LINEAR[Math.round(smp[1]*255)&255];
				shaded[2]=bl*Shading3D.SRGB_TO_LINEAR[Math.round(smp[2]*255)&255];
				Shading3D.grade(look,shaded,(x+0.5f)/w,(y+0.5f)/h);
				color[pi]=add?Shading3D.blendAdd(shaded[0],shaded[1],shaded[2],op,color[pi]):Shading3D.blendOver(shaded[0],shaded[1],shaded[2],op,color[pi]);
			}
		}
	}
	private static boolean topLeft(float px,float py,float qx,float qy){
		float dx=qx-px,dy=qy-py;
		return (dy==0&&dx>0)||dy<0;
	}

	/** The GPU's instance data of an emitter's particles, `every`-th one, in drawing order (normal: the farthest first) */
	static float[] instances(Render3DScene scene,Render3DScene.Particles ps,int every,int[] count){
		int[] ord=ps.blend==Render3DScene.Particles.ADD?null:farthestFirst(ps,scene.camera);
		float[] eye=eye(scene),cam=scene.camera.position,fwd=Math3D.rotate(scene.camera.rotation,new float[]{0,0,-1});
		boolean ortho=scene.camera.projection==Render3DScene.Camera.ORTHOGRAPHIC;
		float[] out=new float[ps.count*FLOATS];
		int k=0;
		for(int j=0;j<ps.count;j++){
			int i=ord==null?j:ord[j];
			if(i%every!=0)continue;
			int o=i*FLOATS;
			float dx=ps.data[o]-cam[0],dy=ps.data[o+1]-cam[1],dz=ps.data[o+2]-cam[2];
			float dist=ortho?dx*fwd[0]+dy*fwd[1]+dz*fwd[2]:(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
			float show=nearFade(ps.nearFade,dist);
			if(show<=0)continue;
			System.arraycopy(ps.data,o,out,k*FLOATS,FLOATS);
			if(ps.facing==Render3DScene.Particles.FACE_VELOCITY)out[k*FLOATS+7]=ps.stretch; // (vsParticle: no turn when facing its velocity)
			out[k*FLOATS+10]=show; // (the near fade's share of its alpha)
			out[k*FLOATS+11]=dist;
			k++;
		}
		count[0]=k;
		return out;
	}
}
