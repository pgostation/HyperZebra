/**
 * "HyperZebra shading 1": the one lighting formula every 3D backend uses, so a scene looks the same in the software renderer,
 * on wgpu (Vulkan / Metal) and in the browser. The GPU backends' WGSL ({@link Shading3DWgsl}) is a line-for-line copy of
 * {@link #shade}; change both together.
 * <p>
 * All in linear colour, the result turned to sRGB at the end:
 * <pre>
 *   unlit:   c = base
 *   lit:     diffuse = base·(1-metallic)            F0 = mix(0.04, base, metallic)
 *            s = max(1, 2/r⁴ - 2), r = clamp(roughness, 0.04, 1)
 *            for each light (L toward the light, radiance = colour·intensity·attenuation):
 *                c += (diffuse + F0·(s+8)/8·max(N·H,0)^s) · radiance · max(N·L,0)
 *            c += ambient·(diffuse + F0)·occlusion
 *   both:    c += emissive
 *            fog: c = mix(c, fogColour, clamp((distance-near)/(far-near), 0, 1)); what is added (lighting add, particles'
 *                 blend add) fades out instead: mix(c, black, …) - the fog's colour is already there behind it
 * </pre>
 * Point lights fall off as 1/d² (glTF KHR_lights_punctual), cut smoothly at their range: (1-(d/range)⁴)² clamped.
 * <p>
 * Shadows (0.2): the first enabled directional light with shadows on casts them. Its shadow map is SHADOW_SIZE² depths
 * drawn through {@link Lights#lightViewProj} (an orthographic view along the light fitted round the shadow casters), and a
 * point is lit by it by the share of the 3x3 texels round its place (nearest, no filtering) whose depth is not nearer than
 * its own less the bias SHADOW_BIAS + SHADOW_SLOPE·(1 - N·L); outside the map it is lit. Only that light's term is
 * multiplied by the share.
 */
final class Shading3D {
	private Shading3D(){}

	static final int SHADOW_SIZE=2048;
	/** Shadow views at most (Shading3DWgsl: tiles of one atlas): a directional or spot light takes one, a point light six (a cube) */
	static final int MAX_SHADOW_VIEWS=16;
	/** A perspective view's bias: its part of the distance, and that more where the light grazes the surface */
	static final float PERSPECTIVE_BIAS=0.004f,PERSPECTIVE_SLOPE=0.02f;
	/** The atlas's tiles a row for so many views, and a tile's size (smaller when there are many: the atlas stays 4096) */
	static int atlasTiles(int views){ return views<=1?1:views<=4?2:4; }
	static int tileSize(int views){ return views<=4?SHADOW_SIZE:SHADOW_SIZE/2; }
	static final float SHADOW_BIAS=0.002f,SHADOW_SLOPE=0.006f;

	/** sRGB byte → linear */
	static final float[] SRGB_TO_LINEAR=new float[256];
	/** linear 0..1 in 4096 steps → sRGB byte */
	private static final byte[] LINEAR_TO_SRGB=new byte[4097];
	static{
		for(int i=0;i<256;i++){
			double c=i/255.0;
			SRGB_TO_LINEAR[i]=(float)(c<=0.04045?c/12.92:Math.pow((c+0.055)/1.055,2.4));
		}
		for(int i=0;i<=4096;i++){
			double l=i/4096.0;
			double c=l<=0.0031308?l*12.92:1.055*Math.pow(l,1/2.4)-0.055;
			LINEAR_TO_SRGB[i]=(byte)Math.round(Math.max(0,Math.min(1,c))*255);
		}
	}

	static int toSrgbByte(float linear){
		if(!(linear>0))return 0;
		if(linear>=1)return 255;
		return LINEAR_TO_SRGB[(int)(linear*4096+0.5f)]&255;
	}

	/** linear rgb (0..1+) → opaque sRGB ARGB */
	static int toArgb(float r,float g,float b){
		return 0xff000000|toSrgbByte(r)<<16|toSrgbByte(g)<<8|toSrgbByte(b);
	}

	// ================================================================== see-through materials (0.2)

	/**
	 * A material drawn see-through: alphaMode BLEND, or any alpha below 1 that is not a cutout. Every renderer draws these
	 * after the opaque ones, each node's slot as one draw, the farthest first ({@link #viewDepth}, scene order when equal);
	 * they are depth tested but do not write depth, cast no shadow, and are blended over what is there in the encoded (sRGB)
	 * 8-bit values the picture holds: colour = src·a + dst·(1 − a), alpha = a + dstAlpha·(1 − a).
	 */
	static boolean blended(Render3DScene.Material m){
		return !m.cutout&&(m.blend||Shaders3D.seeThrough(m.shader)||(m.baseColor.length>3&&m.baseColor[3]<1));
	}
	/** A see-through material whose colour is added to what is there (its shader's lighting add) */
	static boolean added(Render3DScene.Material m){ return blended(m)&&Shaders3D.added(m.shader); }
	/** How far a node's middle (its mesh's bounding box centre, in the world) is in front of the camera */
	static float viewDepth(Render3DScene.Node n,Render3DScene.Camera c){
		float[] b=n.mesh.bounds();
		float[] w=Math3D.transformPoint(n.world,(b[0]+b[3])/2,(b[1]+b[4])/2,(b[2]+b[5])/2);
		float[] f=Math3D.rotate(c.rotation,new float[]{0,0,-1});
		return (w[0]-c.position[0])*f[0]+(w[1]-c.position[1])*f[1]+(w[2]-c.position[2])*f[2];
	}
	/** A see-through colour (linear rgb, alpha 0..1) over an ARGB pixel, as the graphics card's blending does it */
	static int blendOver(float r,float g,float b,float a,int dst){
		a=Math.max(0,Math.min(1,a));
		float k=1-a;
		int sr=srgbLevel(r),sg=srgbLevel(g),sb=srgbLevel(b);
		int dr=dst>>16&255,dg=dst>>8&255,db=dst&255,da=dst>>>24;
		int or=Math.round(sr*a+dr*k),og=Math.round(sg*a+dg*k),ob=Math.round(sb*a+db*k),oa=Math.round(255*a+da*k);
		return oa<<24|or<<16|og<<8|ob;
	}
	private static int srgbLevel(float linear){ return toSrgbByte(linear); }
	/** A colour added to an ARGB pixel (particles' blend add), as the graphics card's blending does it: colour = src·a + dst,
	 *  alpha = a + dstAlpha (PARTICLE-3D-SPEC-ja.md §7.4: the added light shows over a see-through background too) */
	static int blendAdd(float r,float g,float b,float a,int dst){
		a=Math.max(0,Math.min(1,a));
		int sr=srgbLevel(r),sg=srgbLevel(g),sb=srgbLevel(b);
		int or=Math.min(255,Math.round(sr*a+(dst>>16&255))),og=Math.min(255,Math.round(sg*a+(dst>>8&255))),ob=Math.min(255,Math.round(sb*a+(dst&255)));
		int oa=Math.min(255,Math.round(255*a+(dst>>>24)));
		return oa<<24|or<<16|og<<8|ob;
	}

	/** What {@link #shade} needs besides the surface: the lights in world space, gathered once a frame */
	static final class Lights {
		final int count;
		/** at a position (point and spot lights), not along a direction */
		final boolean[] point;
		/** spot lights: the direction they shine along (unit), the cosines of their outer and inner cone; spot[i] false: none */
		final boolean[] spot;
		final float[] spotDir,cosOuter,cosInner;
		/** directional: direction toward the light (unit); point: position */
		final float[] vec;
		final float[] radiance;
		final float[] range;
		final float ambientR,ambientG,ambientB;
		final boolean fog;
		final float fogR,fogG,fogB,fogNear,fogFar;
		/** The ambient light from above and below (Look3D): mixed by the normal's y; hemi false: flat */
		final boolean hemi;
		final float skyR,skyG,skyB,groundR,groundG,groundB;
		/** Per light, its first shadow view (-1 none) and how many it has (1; a point light 6: +X -X +Y -Y +Z -Z); per view its
		 *  view·projection, whether it is a perspective one (spot, point) and its near and far; the views (MAX_SHADOW_VIEWS at
		 *  most, in the lights' order) and the size of each one's map */
		final int[] shadowSlot,shadowViews;
		final float[][] shadowViewProj;
		final boolean[] viewPerspective;
		final float[] viewNear,viewFar;
		final int shadowCount,tileSize;

		Lights(Render3DScene scene){
			int n=0;
			for(Render3DScene.Light l:scene.lights)if(l.enabled)n++;
			count=n; point=new boolean[n]; vec=new float[n*3]; radiance=new float[n*3]; range=new float[n];
			spot=new boolean[n]; spotDir=new float[n*3]; cosOuter=new float[n]; cosInner=new float[n];
			int i=0;
			for(Render3DScene.Light l:scene.lights){
				if(!l.enabled)continue;
				point[i]=l.type==Render3DScene.Light.POINT||l.type==Render3DScene.Light.SPOT;
				if(point[i]){ vec[i*3]=l.position[0]; vec[i*3+1]=l.position[1]; vec[i*3+2]=l.position[2]; }
				else{
					float dx=-l.direction[0],dy=-l.direction[1],dz=-l.direction[2];
					float len=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
					if(len==0){ dy=1; len=1; }
					vec[i*3]=dx/len; vec[i*3+1]=dy/len; vec[i*3+2]=dz/len;
				}
				if(l.type==Render3DScene.Light.SPOT){
					spot[i]=true;
					float dx=l.direction[0],dy=l.direction[1],dz=l.direction[2];
					float len=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
					if(len==0){ dy=-1; len=1; }
					spotDir[i*3]=dx/len; spotDir[i*3+1]=dy/len; spotDir[i*3+2]=dz/len;
					float outer=Math.max(0.001f,Math.min((float)(Math.PI/2),l.outerCone)),inner=Math.max(0,Math.min(outer,l.innerCone));
					cosOuter[i]=(float)Math.cos(outer); cosInner[i]=(float)Math.cos(inner);
				}
				for(int k=0;k<3;k++)radiance[i*3+k]=l.color[k]*l.intensity;
				range[i]=l.range;
				i++;
			}
			ambientR=scene.ambient[0]; ambientG=scene.ambient[1]; ambientB=scene.ambient[2];
			fog=scene.fogFar>scene.fogNear;
			fogR=SRGB_TO_LINEAR[scene.fogColor>>16&255]; fogG=SRGB_TO_LINEAR[scene.fogColor>>8&255]; fogB=SRGB_TO_LINEAR[scene.fogColor&255];
			fogNear=scene.fogNear; fogFar=scene.fogFar;
			Look3D look=scene.look;
			hemi=!look.plainAmbient;
			skyR=look.skyR; skyG=look.skyG; skyB=look.skyB; groundR=look.groundR; groundG=look.groundG; groundB=look.groundB;
			shadowSlot=new int[n]; shadowViews=new int[n];
			java.util.Arrays.fill(shadowSlot,-1);
			float[][] maps=new float[MAX_SHADOW_VIEWS][];
			boolean[] persp=new boolean[MAX_SHADOW_VIEWS];
			float[] near=new float[MAX_SHADOW_VIEWS],far=new float[MAX_SHADOW_VIEWS];
			int k=0,views=0;
			for(Render3DScene.Light l:scene.lights){
				if(!l.enabled)continue;
				if(l.shadows){
					if(l.type==Render3DScene.Light.DIRECTIONAL){
						float[] vp=views<MAX_SHADOW_VIEWS?fitShadow(scene,l):null;
						if(vp!=null){ maps[views]=vp; shadowSlot[k]=views++; shadowViews[k]=1; }
					}else{
						float f=casterFar(scene,l.position,l.range);
						int need=l.type==Render3DScene.Light.SPOT?1:6;
						if(f>0&&views+need<=MAX_SHADOW_VIEWS){
							float nr=Math.max(0.02f,f/4000);
							shadowSlot[k]=views; shadowViews[k]=need;
							for(int face=0;face<need;face++){
								float[] dir=need==1?l.direction:CUBE[face];
								float fov=need==1?(float)Math.min(170,Math.toDegrees(2*Math.min(Math.PI/2,l.outerCone))+4):90;
								maps[views]=perspectiveView(l.position,dir,fov,nr,f);
								persp[views]=true; near[views]=nr; far[views]=f;
								views++;
							}
						}
					}
				}
				k++;
			}
			shadowCount=views;
			shadowViewProj=java.util.Arrays.copyOf(maps,views);
			viewPerspective=java.util.Arrays.copyOf(persp,views);
			viewNear=java.util.Arrays.copyOf(near,views); viewFar=java.util.Arrays.copyOf(far,views);
			tileSize=tileSize(views);
		}
	}

	/**
	 * The key light at a draw's origin x,y,z (SHADER-SPEC-ja.md §13.3): the light that brings the most there - r+g+b of its
	 * radiance, a point or spot light's over the square of its distance (its range and cone not looked at) - the first of
	 * equals; -1 when there is none. One per draw, so a surface is lit by one light all over. Shading3DWgsl's and
	 * Shading3DGlsl's fs choose it the same way (the draw's world origin D[3]).
	 */
	static int keyLight(Lights lights,float x,float y,float z){
		int best=-1;
		float most=-1;
		for(int i=0;i<lights.count;i++){
			float r=lights.radiance[i*3],g=lights.radiance[i*3+1],b=lights.radiance[i*3+2];
			if(lights.point[i]){
				float dx=lights.vec[i*3]-x,dy=lights.vec[i*3+1]-y,dz=lights.vec[i*3+2]-z;
				float d2=Math.max(dx*dx+dy*dy+dz*dz,1e-4f);
				r/=d2; g/=d2; b/=d2;
			}
			float s=r+g+b;
			if(s>most){ most=s; best=i; }
		}
		return best;
	}

	/**
	 * What a shader reads of key light k at the point p with the (shading) normal n (ShaderGraph3D's lightDirection,
	 * lightColor, lightShadow, ambientLight; §13.2) into out[0..9]: toward the light, its radiance there (colour·intensity,
	 * a point light's fall-off and range, a spot's cone: shade's), how lit the point is by it (its shadow map, 1 where it
	 * casts none or the point faces away), the ambient light there (shade's). k -1 (no light): straight up, none, lit.
	 * maps: the frame's shadow maps (null: none drawn).
	 */
	static void keyLightAt(Lights lights,float[][] maps,int k,float px,float py,float pz,float nx,float ny,float nz,float[] out){
		float aR=lights.ambientR,aG=lights.ambientG,aB=lights.ambientB;
		if(lights.hemi){
			float t=0.5f+0.5f*ny;
			aR*=lights.groundR+(lights.skyR-lights.groundR)*t; aG*=lights.groundG+(lights.skyG-lights.groundG)*t; aB*=lights.groundB+(lights.skyB-lights.groundB)*t;
		}
		out[7]=aR; out[8]=aG; out[9]=aB;
		if(k<0||k>=lights.count){ out[0]=0; out[1]=1; out[2]=0; out[3]=out[4]=out[5]=0; out[6]=1; return; }
		float lx,ly,lz,att=1;
		if(lights.point[k]){
			lx=lights.vec[k*3]-px; ly=lights.vec[k*3+1]-py; lz=lights.vec[k*3+2]-pz;
			float d2=lx*lx+ly*ly+lz*lz,d=(float)Math.sqrt(d2);
			if(d>0){ lx/=d; ly/=d; lz/=d; }
			att=1/Math.max(d2,1e-4f);
			float range=lights.range[k];
			if(range>0){ float q=d/range; q=q*q; q=1-q*q; att*=q>0?q*q:0; }
			if(lights.spot[k]){
				float cd=-(lx*lights.spotDir[k*3]+ly*lights.spotDir[k*3+1]+lz*lights.spotDir[k*3+2]);
				att*=spotFactor(cd,lights.cosOuter[k],lights.cosInner[k]);
			}
		}else{ lx=lights.vec[k*3]; ly=lights.vec[k*3+1]; lz=lights.vec[k*3+2]; }
		out[0]=lx; out[1]=ly; out[2]=lz;
		out[3]=lights.radiance[k*3]*att; out[4]=lights.radiance[k*3+1]*att; out[5]=lights.radiance[k*3+2]*att;
		float ndl=nx*lx+ny*ly+nz*lz;
		out[6]=maps!=null&&lights.shadowSlot[k]>=0&&ndl>0?shadow(lights,maps,k,px,py,pz,ndl):1;
	}

	/** How much of a spot light reaches a point whose direction from it is at cosine cd of its own (WGSL does the same) */
	static float spotFactor(float cd,float cosOuter,float cosInner){
		float t=(cd-cosOuter)/Math.max(1e-4f,cosInner-cosOuter);
		t=Math.max(0,Math.min(1,t));
		return t*t;
	}

	/**
	 * The shadow map's view·projection: orthographic along the light, round the sphere that holds every visible caster's
	 * box (null when nothing casts). Depth 0 nearest the light.
	 */
	static float[] fitShadow(Render3DScene scene,Render3DScene.Light light){
		float minX=Float.MAX_VALUE,minY=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxY=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
		boolean any=false;
		for(Render3DScene.Node n:scene.nodes){
			if(!n.visible||n.sky||n.mesh==null||n.mesh.triangleCount()==0)continue;
			float[] b=n.mesh.bounds();
			for(int i=0;i<8;i++){
				float[] p=Math3D.transformPoint(n.world,(i&1)==0?b[0]:b[3],(i&2)==0?b[1]:b[4],(i&4)==0?b[2]:b[5]);
				minX=Math.min(minX,p[0]); minY=Math.min(minY,p[1]); minZ=Math.min(minZ,p[2]);
				maxX=Math.max(maxX,p[0]); maxY=Math.max(maxY,p[1]); maxZ=Math.max(maxZ,p[2]);
			}
			if(n.castsShadow)any=true;
		}
		if(!any)return null;
		float cx=(minX+maxX)/2,cy=(minY+maxY)/2,cz=(minZ+maxZ)/2;
		float r=(float)Math.sqrt((maxX-minX)*(maxX-minX)+(maxY-minY)*(maxY-minY)+(maxZ-minZ)*(maxZ-minZ))/2*1.02f+1e-3f;
		float[] d=light.direction;
		float dl=(float)Math.sqrt(d[0]*d[0]+d[1]*d[1]+d[2]*d[2]);
		if(dl==0)return null;
		float dx=d[0]/dl,dy=d[1]/dl,dz=d[2]/dl;
		float[] eye={cx-dx*r*2,cy-dy*r*2,cz-dz*r*2};
		float[] view=Math3D.invert(Math3D.trs(eye,Math3D.quatLookAt(eye,new float[]{cx,cy,cz}),new float[]{1,1,1}));
		if(view==null)return null;
		return Math3D.mul(Math3D.orthographic(2*r,1,r,3*r),view);
	}

	/** The directions a point light's six views look along: +X -X +Y -Y +Z -Z */
	static final float[][] CUBE={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
	/** The cube face (an index of CUBE) a direction from a point light goes through: its largest component (WGSL the same) */
	static int cubeFace(float dx,float dy,float dz){
		float ax=Math.abs(dx),ay=Math.abs(dy),az=Math.abs(dz);
		if(ax>=ay&&ax>=az)return dx>=0?0:1;
		if(ay>=az)return dy>=0?2:3;
		return dz>=0?4:5;
	}
	/** A perspective shadow view from pos along dir (square, fov degrees) */
	static float[] perspectiveView(float[] pos,float[] dir,float fov,float near,float far){
		float[] target={pos[0]+dir[0],pos[1]+dir[1],pos[2]+dir[2]};
		float[] view=Math3D.invert(Math3D.trs(pos,Math3D.quatLookAt(pos,target),new float[]{1,1,1}));
		return Math3D.mul(Math3D.perspective(fov,1,near,far),view);
	}
	/** How far a point or spot light's view must reach: to the farthest caster's box (its range when that is nearer); 0: none */
	static float casterFar(Render3DScene scene,float[] pos,float range){
		float far=0;
		for(Render3DScene.Node n:scene.nodes){
			if(!n.visible||!n.castsShadow||n.mesh==null||n.mesh.triangleCount()==0)continue;
			float[] b=n.mesh.bounds();
			for(int i=0;i<8;i++){
				float[] p=Math3D.transformPoint(n.world,(i&1)==0?b[0]:b[3],(i&2)==0?b[1]:b[4],(i&4)==0?b[2]:b[5]);
				float dx=p[0]-pos[0],dy=p[1]-pos[1],dz=p[2]-pos[2];
				far=Math.max(far,(float)Math.sqrt(dx*dx+dy*dy+dz*dz));
			}
		}
		if(far<=0)return 0;
		far=far*1.05f+0.1f;
		return range>0?Math.min(far,range):far;
	}

	/** How lit a point is by light i (0..1, its shadow): a point light's view by the cube face the point is in */
	static float shadow(Lights L,float[][] maps,int i,float x,float y,float z,float ndl){
		int v=L.shadowSlot[i];
		if(v<0)return 1;
		if(L.shadowViews[i]==6)v+=cubeFace(x-L.vec[i*3],y-L.vec[i*3+1],z-L.vec[i*3+2]);
		return shadow(maps[v],L,v,x,y,z,ndl);
	}

	/**
	 * How lit a point is in shadow view v (0..1): the 3x3 texels round it in the map, compared with its depth less the bias (a
	 * perspective view's: a part of the distance, as a depth there). map: tileSize² depths, row 0 at the top (the map's v 0).
	 */
	static float shadow(float[] map,Lights L,int view,float x,float y,float z,float ndl){
		float[] m=L.shadowViewProj[view];
		float lx=m[0]*x+m[4]*y+m[8]*z+m[12],ly=m[1]*x+m[5]*y+m[9]*z+m[13],lz=m[2]*x+m[6]*y+m[10]*z+m[14];
		float slope=1-Math.max(0,Math.min(1,ndl));
		float ref;
		if(L.viewPerspective[view]){
			float lw=m[3]*x+m[7]*y+m[11]*z+m[15];
			if(lw<=1e-6f)return 1;
			lx/=lw; ly/=lw; lz/=lw;
			float n0=L.viewNear[view],f0=L.viewFar[view];
			float biasLinear=lw*(PERSPECTIVE_BIAS+PERSPECTIVE_SLOPE*slope);
			ref=lz-biasLinear*f0*n0/((f0-n0)*lw*lw);
		}else ref=lz-(SHADOW_BIAS+SHADOW_SLOPE*slope);
		float u=lx*0.5f+0.5f,v=0.5f-ly*0.5f;
		if(u<0||u>1||v<0||v>1||lz>1)return 1;
		int n=L.tileSize;
		int cx=(int)Math.floor(u*n),cy=(int)Math.floor(v*n);
		float lit=0;
		for(int oy=-1;oy<=1;oy++)for(int ox=-1;ox<=1;ox++){
			int tx=Math.max(0,Math.min(n-1,cx+ox)),ty=Math.max(0,Math.min(n-1,cy+oy));
			if(ref<=map[ty*n+tx])lit++;
		}
		return lit/9;
	}

	/**
	 * The colour of one surface point (linear rgb into out[0..2]).
	 * @param base     linear base colour (factor × texture)
	 * @param px,py,pz world position; nx,ny,nz unit normal facing the viewer's side; vx,vy,vz unit vector toward the eye
	 * @param distance from the eye, for the fog
	 * @param lit      per light, how lit the point is by it (its shadow; 1: fully); null: by all fully
	 */
	static void shade(Lights lights,boolean unlit,float baseR,float baseG,float baseB,float metallic,float roughness,
			float specular,float shininess,float occlusion,float emR,float emG,float emB,
			float px,float py,float pz,float nx,float ny,float nz,float vx,float vy,float vz,float distance,float[] lit,float[] out){
		shade(lights,unlit,baseR,baseG,baseB,metallic,roughness,specular,shininess,occlusion,emR,emG,emB,px,py,pz,nx,ny,nz,vx,vy,vz,distance,lit,0,out);
	}
	/** The same with toon shading in so many steps (0: none): a light's ndl·shadow rounded up to a step, the highlight on or off */
	static void shade(Lights lights,boolean unlit,float baseR,float baseG,float baseB,float metallic,float roughness,
			float specular,float shininess,float occlusion,float emR,float emG,float emB,
			float px,float py,float pz,float nx,float ny,float nz,float vx,float vy,float vz,float distance,float[] lit,int toon,float[] out){
		shade(lights,unlit,baseR,baseG,baseB,metallic,roughness,specular,shininess,occlusion,emR,emG,emB,px,py,pz,nx,ny,nz,vx,vy,vz,distance,lit,toon,null,out);
	}
	static void shade(Lights lights,boolean unlit,float baseR,float baseG,float baseB,float metallic,float roughness,
			float specular,float shininess,float occlusion,float emR,float emG,float emB,
			float px,float py,float pz,float nx,float ny,float nz,float vx,float vy,float vz,float distance,float[] lit,int toon,float[] style,float[] out){
		shade(lights,unlit,baseR,baseG,baseB,metallic,roughness,specular,shininess,occlusion,emR,emG,emB,px,py,pz,nx,ny,nz,vx,vy,vz,distance,lit,toon,style,Float.NaN,false,out);
	}
	/**
	 * The same, lit by the toon light when style is given (a shader's lighting toon, ShaderGraph3D: its toonBands as whole
	 * steps 1-8, toonSoftness, toonHighlight, toonRim, shadowColor rgb): each light's N·L·shadow in steps with soft edges, the
	 * side away from it in the shadow's colour (not black), a highlight of a set size, and a rim of light round the outline;
	 * and darkened by its pigment when one is given (not NaN: ShaderGraph3D's pigment output, after the light). WGSL and GLSL
	 * the same. added: its colour is added to what is there ({@link #added}), so the fog fades it toward black.
	 */
	static void shade(Lights lights,boolean unlit,float baseR,float baseG,float baseB,float metallic,float roughness,
			float specular,float shininess,float occlusion,float emR,float emG,float emB,
			float px,float py,float pz,float nx,float ny,float nz,float vx,float vy,float vz,float distance,float[] lit,int toon,float[] style,float pigment,boolean added,float[] out){
		float r,g,b;
		if(unlit){ r=baseR; g=baseG; b=baseB; }
		else{
			float m=Math.max(0,Math.min(1,metallic));
			float dR=baseR*(1-m),dG=baseG*(1-m),dB=baseB*(1-m);
			float f0R=0.04f+(baseR-0.04f)*m,f0G=0.04f+(baseG-0.04f)*m,f0B=0.04f+(baseB-0.04f)*m;
			float rough=Math.max(0.04f,Math.min(1,roughness)),r2=rough*rough;
			float s=Math.max(1,2/(r2*r2)-2),norm=(s+8)/8;
			float aR=lights.ambientR,aG=lights.ambientG,aB=lights.ambientB;
			if(lights.hemi){ // (Look3D: the sky's share above, the ground's below)
				float t=0.5f+0.5f*ny;
				aR*=lights.groundR+(lights.skyR-lights.groundR)*t; aG*=lights.groundG+(lights.skyG-lights.groundG)*t; aB*=lights.groundB+(lights.skyB-lights.groundB)*t;
			}
			r=aR*(dR+f0R)*occlusion; g=aG*(dG+f0G)*occlusion; b=aB*(dB+f0B)*occlusion;
			if(specular>=0){
				// Phong (a material set by specular): its strength is the highlight's height, its shininess the exponent; the
				// ambient light lights only the diffuse part
				float k=Math.min(1,specular);
				f0R=f0G=f0B=k; s=Math.max(1,Math.min(1000,shininess)); norm=1;
				r=aR*dR*occlusion; g=aG*dG*occlusion; b=aB*dB*occlusion;
			}
			for(int i=0;i<lights.count;i++){
				float lx,ly,lz,att=1;
				if(lights.point[i]){
					lx=lights.vec[i*3]-px; ly=lights.vec[i*3+1]-py; lz=lights.vec[i*3+2]-pz;
					float d2=lx*lx+ly*ly+lz*lz,d=(float)Math.sqrt(d2);
					if(d>0){ lx/=d; ly/=d; lz/=d; }
					att=1/Math.max(d2,1e-4f);
					float range=lights.range[i];
					if(range>0){ float q=d/range; q=q*q; q=1-q*q; att*=q>0?q*q:0; }
					if(lights.spot[i]){ // the cone: full inside the inner angle, none past the outer, smooth between
						float cd=-(lx*lights.spotDir[i*3]+ly*lights.spotDir[i*3+1]+lz*lights.spotDir[i*3+2]);
						float t=spotFactor(cd,lights.cosOuter[i],lights.cosInner[i]);
						att*=t;
					}
				}else{ lx=lights.vec[i*3]; ly=lights.vec[i*3+1]; lz=lights.vec[i*3+2]; }
				float ndl=nx*lx+ny*ly+nz*lz;
				if(style!=null&&att>0){ // the toon shader
					float q=Math.max(0,Math.min(1,ndl))*(lit!=null?lit[i]:1);
					float steps=style[0],f=q*steps,fi=(float)Math.floor(f);
					float band=Math.min(1,(fi+Shaders3D.smoothstep(0,Math.max(style[1],1e-4f),f-fi))/steps);
					float kR=(style[4]+(1-style[4])*band)*att,kG=(style[5]+(1-style[5])*band)*att,kB=(style[6]+(1-style[6])*band)*att;
					r+=dR*lights.radiance[i*3]*kR; g+=dG*lights.radiance[i*3+1]*kG; b+=dB*lights.radiance[i*3+2]*kB;
					if(style[2]>0&&q>0){ // a highlight of its own size: white, the metal's colour on metal
						float hx=lx+vx,hy=ly+vy,hz=lz+vz,hl=(float)Math.sqrt(hx*hx+hy*hy+hz*hz);
						float ndh=hl>0?Math.max(0,(nx*hx+ny*hy+nz*hz)/hl):0;
						float gloss=1-Math.max(0,Math.min(1,roughness)); // (none on a rough floor: a smooth thing shines)
						float h=Shaders3D.smoothstep(1-style[2]-0.01f,1-style[2]+0.01f,ndh)*0.7f*att*gloss*gloss;
						float mt=Math.max(0,Math.min(1,metallic));
						r+=(1+(baseR-1)*mt)*lights.radiance[i*3]*h; g+=(1+(baseG-1)*mt)*lights.radiance[i*3+1]*h; b+=(1+(baseB-1)*mt)*lights.radiance[i*3+2]*h;
					}
					continue;
				}
				if(ndl<=0||att<=0)continue;
				float hx=lx+vx,hy=ly+vy,hz=lz+vz,hl=(float)Math.sqrt(hx*hx+hy*hy+hz*hz);
				float ndh=hl>0?Math.max(0,(nx*hx+ny*hy+nz*hz)/hl):0;
				float spec=norm*(float)Math.pow(ndh,s);
				float k=ndl*att*(lit!=null?lit[i]:1);
				if(toon>0){
					float q=ndl*(lit!=null?lit[i]:1);
					k=Math.min(1,(float)Math.ceil(q*toon-0.001f)/toon)*att;
					spec=spec>0.5f?1:0;
				}
				r+=(dR+f0R*spec)*lights.radiance[i*3]*k;
				g+=(dG+f0G*spec)*lights.radiance[i*3+1]*k;
				b+=(dB+f0B*spec)*lights.radiance[i*3+2]*k;
			}
		}
		if(style!=null&&!unlit&&style[3]>0){ // the toon shader's rim: the base colour brighter round the outline
			float k=style[3]*Shaders3D.smoothstep(0.62f,0.68f,1-Math.max(0,nx*vx+ny*vy+nz*vz));
			r+=baseR*k; g+=baseG*k; b+=baseB*k;
		}
		if(pigment==pigment&&!unlit){ // a shader's pigment (the watercolour's)
			r=pigmented(r,pigment); g=pigmented(g,pigment); b=pigmented(b,pigment);
		}
		r+=emR; g+=emG; b+=emB;
		if(lights.fog){
			float f=Math.max(0,Math.min(1,(distance-lights.fogNear)/(lights.fogFar-lights.fogNear)));
			if(added){ r*=1-f; g*=1-f; b*=1-f; }
			else{ r+=(lights.fogR-r)*f; g+=(lights.fogG-g)*f; b+=(lights.fogB-b)*f; }
		}
		out[0]=r; out[1]=g; out[2]=b;
	}

	/** A colour with d more of its pigment (ShaderGraph3D's pigment output) */
	static float pigmented(float c,float d){
		float k=Math.max(0,Math.min(1,c));
		return Math.max(0,c-(k-k*k)*d);
	}

	// ================================================================== the stack's look (SHADER-SPEC-ja.md §11)

	/**
	 * A shaded colour (linear, in c[0..2]) graded by the look: exposure·tint·warmth, the filmic curve, saturation, contrast
	 * round middle grey, the vignette (sx, sy the place in the picture, 0..1; NaN: none). WGSL and GLSL the same.
	 */
	static void grade(Look3D L,float[] c,float sx,float sy){
		if(L.plainGrade)return;
		float r=c[0]*L.mulR,g=c[1]*L.mulG,b=c[2]*L.mulB;
		if(L.toneMap==Look3D.TONE_FILMIC){ r=filmic(r); g=filmic(g); b=filmic(b); }
		if(L.saturation!=1){
			float l=0.2126f*r+0.7152f*g+0.0722f*b,k=L.saturation;
			r=Math.max(0,l+(r-l)*k); g=Math.max(0,l+(g-l)*k); b=Math.max(0,l+(b-l)*k);
		}
		if(L.contrast!=1){
			float k=L.contrast;
			r=r>0?0.18f*(float)Math.pow(r/0.18f,k):0; g=g>0?0.18f*(float)Math.pow(g/0.18f,k):0; b=b>0?0.18f*(float)Math.pow(b/0.18f,k):0;
		}
		if(L.vignette>0&&sx==sx){
			float dx=(sx-0.5f)*2,dy=(sy-0.5f)*2;
			float k=Math.max(0,1-L.vignette*(dx*dx+dy*dy)*0.5f);
			r*=k; g*=k; b*=k;
		}
		c[0]=r; c[1]=g; c[2]=b;
	}
	/** The ACES curve as Narkowicz fitted it: 0.. → 0..1 */
	static float filmic(float x){
		if(!(x>0))return 0;
		return Math.min(1,x*(2.51f*x+0.03f)/(x*(2.43f*x+0.59f)+0.14f));
	}
	/** The scene's background as drawn: graded as the shaded colours are (no vignette), its alpha kept */
	static int background(Render3DScene scene){
		int bg=scene.background;
		if(scene.look.plainGrade||(bg>>>24)==0)return bg;
		float[] c={SRGB_TO_LINEAR[bg>>16&255],SRGB_TO_LINEAR[bg>>8&255],SRGB_TO_LINEAR[bg&255]};
		grade(scene.look,c,Float.NaN,Float.NaN);
		return bg&0xff000000|toSrgbByte(c[0])<<16|toSrgbByte(c[1])<<8|toSrgbByte(c[2]);
	}
}
