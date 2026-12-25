/**
 * A shader graph (ShaderGraph3D) worked out in Java, for the software renderer (SHADER-SPEC-ja.md §8): the nodes one after
 * another into a row of floats (each node's value at its own place), as ShaderCode3D's WGSL and GLSL do it line by line -
 * change the formulas of all three together (and Shaders3D's noise, which the GPUs' hzNoise follows).
 * <p>
 * One evaluation reads an {@link Env}: the inputs (ShaderGraph3D.INPUTS, at their places), the parameters and the material
 * (its textures). Not for two threads at once: each renderer makes its own Env.
 */
final class ShaderEval3D {
	final ShaderGraph3D g;
	/** the nodes of each stage as run, in order */
	private final Step[] surface,vertex;
	/** each node's place in Env.regs */
	private final int[] at;
	final int regs;
	/** its surface reads the key light (ShaderGraph3D.readsLight): the renderer works it out per point only then */
	final boolean readsLight;
	/** where the outputs are in Env.regs after run ({@link #place}: -1 for one the graph does not set), read per point */
	final int keep,baseColor,alpha,metallic,roughness,emissive,occlusion,normal,pigment,toonBands,toonSoftness,toonHighlight,toonRim,shadowColor,
		offset;

	/** A node as run: its operation, where its value goes and its size, where its inputs are (worked out once, not per point) */
	private static final class Step {
		final ShaderGraph3D.Op op;
		final ShaderGraph3D.Node n;
		/** its place and size; its inputs' places; the first input's size (dot, length); mix's amount is one float */
		final int o,s,a,b,c,d,m;
		final boolean one;
		Step(ShaderEval3D e,int i){
			ShaderGraph3D.Node n=e.g.nodes.get(i);
			this.n=n; op=n.op;
			int[] at=e.at,in=n.in;
			java.util.List<ShaderGraph3D.Node> nodes=e.g.nodes;
			o=at[i]; s=n.size;
			a=in.length>0?at[in[0]]:0; b=in.length>1?at[in[1]]:0; c=in.length>2?at[in[2]]:0; d=in.length>3?at[in[3]]:0;
			m=in.length>0?nodes.get(in[0]).size:0;
			one=in.length>2&&nodes.get(in[2]).size==1;
		}
	}

	ShaderEval3D(ShaderGraph3D g){
		this.g=g;
		at=new int[g.nodes.size()];
		int n=0;
		for(int i=0;i<at.length;i++){ at[i]=n; n+=g.nodes.get(i).size; }
		regs=n;
		surface=steps(g.order(false));
		vertex=steps(g.order(true));
		readsLight=g.readsLight();
		keep=place("keep"); baseColor=place("baseColor"); alpha=place("alpha"); metallic=place("metallic");
		roughness=place("roughness"); emissive=place("emissive"); occlusion=place("occlusion"); normal=place("normal");
		pigment=place("pigment"); toonBands=place("toonBands"); toonSoftness=place("toonSoftness");
		toonHighlight=place("toonHighlight"); toonRim=place("toonRim"); shadowColor=place("shadowColor"); offset=place("offset");
	}
	private Step[] steps(int[] order){
		Step[] out=new Step[order.length];
		for(int i=0;i<order.length;i++)out[i]=new Step(this,order[i]);
		return out;
	}

	/** What one evaluation reads, and where its values go */
	static final class Env {
		final float[] in=new float[ShaderGraph3D.INPUT_FLOATS];
		/** the number parameters (by index), the colour (linear) */
		final float[] numbers=new float[ShaderGraph3D.MAX_NUMBERS],colour=new float[3];
		Render3DScene.Material mat;
		float[] regs=new float[64];
		final float[] t=new float[4],t2=new float[4];
		Env(){
			set(ShaderGraph3D.IN_VERTEX_COLOR,1,1,1);
			set(ShaderGraph3D.IN_LIGHT_DIRECTION,0,1,0); // (no key light: Shading3D.keyLightAt)
			in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_LIGHT_SHADOW].at]=1;
		}
		void set(int input,float a,float b,float c){
			int o=ShaderGraph3D.INPUTS[input].at;
			in[o]=a; in[o+1]=b; in[o+2]=c;
		}
	}

	/** Works out the surface's outputs (vertex false) or the offset (vertex true) */
	void run(Env e,boolean vertex){
		if(e.regs.length<regs)e.regs=new float[regs];
		for(Step st:vertex?this.vertex:surface)node(e,st);
	}

	/** An output's component as worked out by run (call only for an output the graph sets) */
	float out(Env e,String name,int k){ return e.regs[at[g.outputs.get(name)]+k]; }
	/** Where an output's value is in Env.regs after run (-1: the graph does not set it), to read it per point without its name */
	int place(String name){
		Integer i=g.outputs.get(name);
		return i==null?-1:at[i];
	}

	private void node(Env e,Step st){
		ShaderGraph3D.Node n=st.n;
		float[] r=e.regs;
		int o=st.o,s=st.s,a=st.a,b=st.b,c=st.c;
		switch(st.op){
			case CONST: System.arraycopy(n.value,0,r,o,s); return;
			case INPUT: System.arraycopy(e.in,ShaderGraph3D.INPUTS[n.slot].at,r,o,s); return;
			case PARAM:{
				ShaderGraph3D.Param p=g.params.get(n.slot);
				if(p.colour)System.arraycopy(e.colour,0,r,o,3);
				else r[o]=e.numbers[p.index];
				return;
			}
			case ADD: for(int k=0;k<s;k++)r[o+k]=r[a+k]+r[b+k]; return;
			case SUB: for(int k=0;k<s;k++)r[o+k]=r[a+k]-r[b+k]; return;
			case MUL: for(int k=0;k<s;k++)r[o+k]=r[a+k]*r[b+k]; return;
			case DIV: for(int k=0;k<s;k++)r[o+k]=r[a+k]/r[b+k]; return;
			case NEG: for(int k=0;k<s;k++)r[o+k]=-r[a+k]; return;
			case MIN: for(int k=0;k<s;k++)r[o+k]=Math.min(r[a+k],r[b+k]); return;
			case MAX: for(int k=0;k<s;k++)r[o+k]=Math.max(r[a+k],r[b+k]); return;
			case ABS: for(int k=0;k<s;k++)r[o+k]=Math.abs(r[a+k]); return;
			case FLOOR: for(int k=0;k<s;k++)r[o+k]=(float)Math.floor(r[a+k]); return;
			case FRACT: for(int k=0;k<s;k++)r[o+k]=r[a+k]-(float)Math.floor(r[a+k]); return;
			case MOD: for(int k=0;k<s;k++)r[o+k]=r[a+k]-r[b+k]*(float)Math.floor(r[a+k]/r[b+k]); return;
			case POW: for(int k=0;k<s;k++)r[o+k]=(float)Math.pow(r[a+k],r[b+k]); return;
			case SQRT: for(int k=0;k<s;k++)r[o+k]=(float)Math.sqrt(r[a+k]); return;
			case SIN: for(int k=0;k<s;k++)r[o+k]=(float)Math.sin(r[a+k]); return;
			case COS: for(int k=0;k<s;k++)r[o+k]=(float)Math.cos(r[a+k]); return;
			case TAN: for(int k=0;k<s;k++)r[o+k]=(float)Math.tan(r[a+k]); return;
			case ATAN2: for(int k=0;k<s;k++)r[o+k]=(float)Math.atan2(r[a+k],r[b+k]); return;
			case EXP: for(int k=0;k<s;k++)r[o+k]=(float)Math.exp(r[a+k]); return;
			case SIGN: for(int k=0;k<s;k++)r[o+k]=Math.signum(r[a+k]); return;
			case CLAMP: for(int k=0;k<s;k++)r[o+k]=Math.min(Math.max(r[a+k],r[b+k]),r[c+k]); return;
			case MIX:{
				boolean one=st.one;
				for(int k=0;k<s;k++){ float t=r[c+(one?0:k)]; r[o+k]=r[a+k]*(1-t)+r[b+k]*t; }
				return;
			}
			case SMOOTHSTEP:
				for(int k=0;k<s;k++)r[o+k]=smoothstep(r[a+k],r[b+k],r[c+k]);
				return;
			case STEP: for(int k=0;k<s;k++)r[o+k]=r[b+k]>=r[a+k]?1:0; return;
			case IFGREATER:{
				int d=st.d;
				boolean gt=r[a]>r[b];
				for(int k=0;k<s;k++)r[o+k]=gt?r[c+k]:r[d+k];
				return;
			}
			case DOT:{
				int m=st.m;
				float sum=0;
				for(int k=0;k<m;k++)sum+=r[a+k]*r[b+k];
				r[o]=sum;
				return;
			}
			case LENGTH:{
				int m=st.m;
				float sum=0;
				for(int k=0;k<m;k++)sum+=r[a+k]*r[a+k];
				r[o]=(float)Math.sqrt(sum);
				return;
			}
			case NORMALIZE:{
				float sum=0;
				for(int k=0;k<s;k++)sum+=r[a+k]*r[a+k];
				float l=(float)Math.sqrt(sum);
				for(int k=0;k<s;k++)r[o+k]=r[a+k]/l;
				return;
			}
			case CROSS:{
				float ax=r[a],ay=r[a+1],az=r[a+2],bx=r[b],by=r[b+1],bz=r[b+2];
				r[o]=ay*bz-az*by; r[o+1]=az*bx-ax*bz; r[o+2]=ax*by-ay*bx;
				return;
			}
			case COMPONENT: r[o]=r[a+n.slot]; return;
			case VEC2: r[o]=r[a]; r[o+1]=r[b]; return;
			case VEC3: r[o]=r[a]; r[o+1]=r[b]; r[o+2]=r[c]; return;
			case HSVADJUST: hsvadjust(r,a,b,o); return;
			case TEXTURE: case TEXTURE_ALPHA:{
				Render3DScene.Texture t=texture(e.mat,n.slot);
				float[] px=e.t;
				if(t==null){ px[0]=px[1]=px[2]=px[3]=1; }
				else SoftwareRenderer3D.sample(t,r[a],r[a+1],px);
				if(n.op==ShaderGraph3D.Op.TEXTURE_ALPHA){ r[o]=px[3]; return; }
				colour(px,n.slot,r,o);
				return;
			}
			case TRIPLANAR:{
				Render3DScene.Texture t=texture(e.mat,n.slot);
				float[] px=e.t;
				if(t==null){ px[0]=px[1]=px[2]=1; }
				else{
					float[] p=e.in;
					int wp=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_WORLD_POSITION].at,wn=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_WORLD_NORMAL].at;
					triplanar(t,p[wp],p[wp+1],p[wp+2],p[wn],p[wn+1],p[wn+2],r[a],px,e.t2);
				}
				colour(px,n.slot,r,o);
				return;
			}
			case NOISE2: r[o]=Shaders3D.noise(r[a],r[a+1]); return;
			case NOISE3: r[o]=noise3(r[a],r[a+1],r[a+2]); return;
			case CELL2: r[o]=Shaders3D.hash((int)Math.floor(r[a]),(int)Math.floor(r[a+1])); return;
			case CELL3: r[o]=hash3((int)Math.floor(r[a]),(int)Math.floor(r[a+1]),(int)Math.floor(r[a+2])); return;
			case FRACTAL3: r[o]=fractal3(r[a],r[a+1],r[a+2],n.slot); return;
		}
		throw new IllegalStateException(n.op.name());
	}

	static Render3DScene.Texture texture(Render3DScene.Material m,int slot){
		if(m==null)return null;
		switch(slot){
			case 0: return m.baseTexture;
			case 1: return m.metallicRoughnessTexture;
			case 2: return m.normalTexture;
			case 3: return m.occlusionTexture;
			default: return m.emissiveTexture;
		}
	}
	/** A sampled texel (0..1 as stored) as the graph reads it: a colour texture's sRGB to linear, the renderer's way */
	private static void colour(float[] px,int slot,float[] r,int o){
		if(ShaderGraph3D.colourTexture(slot)){
			r[o]=Shading3D.SRGB_TO_LINEAR[(int)(px[0]*255+0.5f)]; r[o+1]=Shading3D.SRGB_TO_LINEAR[(int)(px[1]*255+0.5f)]; r[o+2]=Shading3D.SRGB_TO_LINEAR[(int)(px[2]*255+0.5f)];
		}else{ r[o]=px[0]; r[o+1]=px[1]; r[o+2]=px[2]; }
	}
	/** The texture seen from the three axes at a world point, by how much the normal faces each (as the material's triplanar) */
	static void triplanar(Render3DScene.Texture t,float wx,float wy,float wz,float nx,float ny,float nz,float size,float[] out,float[] one){
		float s=1/Math.max(0.001f,size);
		float bx=nx*nx,by=ny*ny,bz=nz*nz; bx*=bx; by*=by; bz*=bz;
		float sum=Math.max(1e-4f,bx+by+bz); bx/=sum; by/=sum; bz/=sum;
		float r=0,g=0,b=0,a=0;
		SoftwareRenderer3D.sample(t,wz*s,wy*s,one); r+=one[0]*bx; g+=one[1]*bx; b+=one[2]*bx; a+=one[3]*bx;
		SoftwareRenderer3D.sample(t,wx*s,wz*s,one); r+=one[0]*by; g+=one[1]*by; b+=one[2]*by; a+=one[3]*by;
		SoftwareRenderer3D.sample(t,wx*s,wy*s,one); r+=one[0]*bz; g+=one[1]*bz; b+=one[2]*bz; a+=one[3]*bz;
		out[0]=r; out[1]=g; out[2]=b; out[3]=a;
	}

	static float smoothstep(float e0,float e1,float x){
		float t=Math.max(0,Math.min(1,(x-e0)/(e1-e0)));
		return t*t*(3-2*t);
	}

	// ================================================================== noise (WGSL and GLSL the same: hzNoise3, hzCell3, hzFractal3)

	/** 0..1 from an integer lattice point in 3D (Shaders3D.hash's mixing) */
	static float hash3(int ix,int iy,int iz){
		int h=(ix*73856093)^(iy*19349663)^(iz*83492791);
		h^=h>>>16; h*=0x7feb352d; h^=h>>>15; h*=0x846ca68b; h^=h>>>16;
		return (h&0xffffff)/16777215f;
	}
	/** One octave of value noise in 3D */
	static float octave3(float x,float y,float z){
		float fx=(float)Math.floor(x),fy=(float)Math.floor(y),fz=(float)Math.floor(z);
		int ix=(int)fx,iy=(int)fy,iz=(int)fz;
		float tx=x-fx,ty=y-fy,tz=z-fz;
		tx=tx*tx*(3-2*tx); ty=ty*ty*(3-2*ty); tz=tz*tz*(3-2*tz);
		float a=hash3(ix,iy,iz),b=hash3(ix+1,iy,iz),c=hash3(ix,iy+1,iz),d=hash3(ix+1,iy+1,iz);
		float e=hash3(ix,iy,iz+1),f=hash3(ix+1,iy,iz+1),g=hash3(ix,iy+1,iz+1),h=hash3(ix+1,iy+1,iz+1);
		float top0=a+(b-a)*tx,bot0=c+(d-c)*tx,top1=e+(f-e)*tx,bot1=g+(h-g)*tx;
		float z0=top0+(bot0-top0)*ty,z1=top1+(bot1-top1)*ty;
		return z0+(z1-z0)*tz;
	}
	/** Value noise in 3D, 0..1: two octaves, as Shaders3D.noise in 2D */
	static float noise3(float x,float y,float z){
		return (octave3(x,y,z)+0.5f*octave3(x*2+17,y*2+31,z*2+47))/1.5f;
	}
	/** Octaves of 3D value noise, each twice as fine and half as strong, 0..1 */
	static float fractal3(float x,float y,float z,int octaves){
		float v=0,amp=1,sum=0,f=1;
		for(int i=0;i<octaves;i++){ v+=amp*octave3(x*f,y*f,z*f); sum+=amp; amp*=0.5f; f*=2; }
		return v/sum;
	}

	// ================================================================== colour

	/** hsvadjust: the hue turned by h (whole turns), the saturation and value multiplied (MaterialX's ND_hsvadjust) */
	private static void hsvadjust(float[] r,int c,int amount,int o){
		float rr=r[c],gg=r[c+1],bb=r[c+2];
		float mx=Math.max(rr,Math.max(gg,bb)),mn=Math.min(rr,Math.min(gg,bb)),d=mx-mn;
		float h=0,s=mx>0?d/mx:0,v=mx;
		if(d>0){
			if(rr==mx)h=(gg-bb)/d;
			else if(gg==mx)h=2+(bb-rr)/d;
			else h=4+(rr-gg)/d;
			h/=6;
			if(h<0)h+=1;
		}
		h+=r[amount]; s*=r[amount+1]; v*=r[amount+2];
		hsvToRgb(h,s,v,r,o);
	}
	static void hsvToRgb(float h,float s,float v,float[] r,int o){
		if(s<=0){ r[o]=r[o+1]=r[o+2]=v; return; }
		float h6=(h-(float)Math.floor(h))*6;
		float i=(float)Math.floor(h6),f=h6-i;
		float p=v*(1-s),q=v*(1-s*f),t=v*(1-s*(1-f));
		int k=(int)i;
		switch(k){
			case 0: r[o]=v; r[o+1]=t; r[o+2]=p; return;
			case 1: r[o]=q; r[o+1]=v; r[o+2]=p; return;
			case 2: r[o]=p; r[o+1]=v; r[o+2]=t; return;
			case 3: r[o]=p; r[o+1]=q; r[o+2]=v; return;
			case 4: r[o]=t; r[o+1]=p; r[o+2]=v; return;
			default: r[o]=v; r[o+1]=p; r[o+2]=q;
		}
	}
}
