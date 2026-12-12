import java.util.Locale;

/**
 * The shaders a model or a material slot can choose (SHADER-SPEC-ja.md §4, §12): each one a shader graph (ShaderGraph3D) -
 * its name, parameters and colour come from the graph, its formulas are the graph's (ShaderEval3D in Java, ShaderCode3D in
 * WGSL and GLSL). A material's {@code shader} is one of these ids, or {@link #INHERIT} for the stack's default
 * ({@link Look3D#shader}, which may only be one of {@link #canBeDefault}).
 * <p>
 * The built-in ones (Shaders3DBuiltin) are the ids below {@link #BUILTIN}. A stack's own shaders (H2, StackShaders3D) get
 * an id each from {@link #newCustom} - one per stack and name, kept while the stack has it; editing the shader puts another
 * graph at the same id ({@link Custom#set}), so the materials that chose it keep their id. The GPUs' code holds the shaders
 * a scene draws ({@link #graphsFor}): a renderer makes it again when the set or a graph in it changed (ShaderSet3D).
 * <p>
 * In the draw uniform (Shading3DWgsl): v[15].y the shader id, v[15].z its lighting (ShaderGraph3D.PBR …), v[16..18] its
 * number parameters (four a vec4), v[19].xyz its colour (linear).
 */
final class Shaders3D {
	private Shaders3D(){}

	static final int INHERIT=-1,STANDARD=0,TOON=1,RIM=2,HOLOGRAM=3,DISSOLVE=4,GRADIENT=5,WAVE=6,WATERCOLOR=7,
		WATER=8,GLOW=9,MATCAP=10,TRIPLANAR=11,PIXELATE=12,CEL=13;
	/** Each one's graph (standard: null) */
	static final ShaderGraph3D[] GRAPHS=Shaders3DBuiltin.graphs();
	static final String[] NAMES=new String[GRAPHS.length];
	/** Each one's number parameters, in order (the names a script may give them by) */
	static final String[][] PARAMS=new String[GRAPHS.length][];
	static final float[][] DEFAULTS=new float[GRAPHS.length][];
	/** Each one's colour by default (sRGB; -1: it has none) */
	static final int[] COLOURS=new int[GRAPHS.length];
	/** Each parameter's range (for the info window's spinners): min, max, step */
	static final float[][][] RANGES=new float[GRAPHS.length][][];
	/** The colour parameter's name (null: none) */
	static final String[] COLOUR_NAMES=new String[GRAPHS.length];
	static{
		NAMES[0]="standard"; PARAMS[0]=new String[0]; DEFAULTS[0]=new float[0]; COLOURS[0]=-1; RANGES[0]=new float[0][];
		for(int i=1;i<GRAPHS.length;i++){
			ShaderGraph3D g=GRAPHS[i];
			NAMES[i]=g.id;
			java.util.List<ShaderGraph3D.Param> ps=g.numbers();
			PARAMS[i]=new String[ps.size()]; DEFAULTS[i]=new float[ps.size()]; RANGES[i]=new float[ps.size()][];
			for(int k=0;k<ps.size();k++){ ShaderGraph3D.Param p=ps.get(k); PARAMS[i][k]=p.name; DEFAULTS[i][k]=p.def; RANGES[i][k]=new float[]{p.min,p.max,p.step}; }
			ShaderGraph3D.Param c=g.colour();
			COLOURS[i]=c==null?-1:c.rgb;
			COLOUR_NAMES[i]=c==null?null:c.name;
		}
	}

	static ShaderGraph3D graph(int id){
		if(id>0&&id<BUILTIN)return GRAPHS[id];
		Custom c=custom(id);
		return c==null?null:c.graph();
	}
	/** The light it is drawn with (ShaderGraph3D.PBR …) */
	static int lighting(int id){ ShaderGraph3D g=graph(id); return g==null?ShaderGraph3D.PBR:g.lighting; }
	/** Drawn see-through (Shading3D.blended), and so added (lighting add) */
	static boolean seeThrough(int id){ ShaderGraph3D g=graph(id); return g!=null&&g.seeThrough; }
	static boolean added(int id){ return lighting(id)==ShaderGraph3D.ADD; }
	/** It moves by itself (a frame is due every tick) */
	static boolean moving(int id){ ShaderGraph3D g=graph(id); return g!=null&&g.moving(); }
	/** It sets the normal: the mesh's tangents are needed */
	static boolean needsTangents(int id){ ShaderGraph3D g=graph(id); return g!=null&&g.needsTangents(); }

	/** The ids below this are the built-in shaders */
	static final int BUILTIN=GRAPHS.length;

	/**
	 * A stack's own shader (SHADER-SPEC-ja.md §5.3, H2): its id, its name, the graph drawn now (null: none - the text did not
	 * make one, or the stack gave the shader up), and a stamp moved on at every new graph (what a renderer's code was made of).
	 */
	static final class Custom {
		final int id;
		final String name;
		private volatile ShaderGraph3D graph;
		private volatile int stamp;
		Custom(int id,String name){ this.id=id; this.name=name; }
		ShaderGraph3D graph(){ return graph; }
		int stamp(){ return stamp; }
		/** Draws with g from now on (null: as standard) */
		void set(ShaderGraph3D g){
			synchronized(Shaders3D.class){ graph=g; stamp=++stamps; }
		}
	}
	private static int stamps;
	/** The stacks' shaders by id − BUILTIN, never taken out (a stack closed keeps its ids: a few objects) */
	private static volatile Custom[] customs=new Custom[0];

	/** A new id for a stack's shader of that name (its graph set by {@link Custom#set}) */
	static synchronized Custom newCustom(String name){
		Custom c=new Custom(BUILTIN+customs.length,name);
		Custom[] a=java.util.Arrays.copyOf(customs,customs.length+1);
		a[a.length-1]=c;
		customs=a;
		return c;
	}
	static Custom custom(int id){
		Custom[] a=customs;
		return id>=BUILTIN&&id-BUILTIN<a.length?a[id-BUILTIN]:null;
	}
	/** A stamp for what the shader of id draws now (0: a built-in, never changing) */
	static int stamp(int id){ Custom c=custom(id); return c==null?0:c.stamp(); }

	/** The graphs a renderer's code holds for these stack shaders' ids: the built-in ones, and those (by id; null where none) */
	static ShaderGraph3D[] graphsFor(int[] customIds){
		int n=BUILTIN;
		for(int id:customIds)n=Math.max(n,id+1);
		ShaderGraph3D[] g=java.util.Arrays.copyOf(GRAPHS,n);
		for(int id:customIds)if(id>=BUILTIN)g[id]=graph(id);
		return g;
	}
	/** The stack shaders a scene's draws choose (their ids, in order) */
	static int[] customsOf(Render3DScene scene){
		java.util.TreeSet<Integer> ids=new java.util.TreeSet<>();
		if(scene.look!=null&&scene.look.shader>=BUILTIN)ids.add(scene.look.shader);
		for(Render3DScene.Node n:scene.nodes){
			if(n.overrides!=null)for(Render3DScene.Material m:n.overrides)if(m!=null&&m.shader>=BUILTIN)ids.add(m.shader);
			if(n.mesh!=null)for(Render3DScene.Material m:n.mesh.slots)if(m!=null&&m.shader>=BUILTIN)ids.add(m.shader);
		}
		int[] o=new int[ids.size()];
		int k=0;
		for(int id:ids)o[k++]=id;
		return o;
	}
	/** A number for a stack shader's text (0 for a built-in): the Apple app finds the material made for it by this (u[89]) */
	static int textHash(int id){
		ShaderGraph3D g=id>=BUILTIN?graph(id):null;
		return g==null?0:textHash(g);
	}
	static int textHash(ShaderGraph3D g){
		int h=0x811c9dc5;
		String t=g.text==null?g.id:g.text;
		for(int i=0;i<t.length();i++){ h^=t.charAt(i); h*=0x01000193; }
		return (h^(h>>>24))&0xffffff; // (24 bits: a float carries it exactly)
	}

	// ------------------------------------------------------------------ what a shader declares, by id

	/** Its number parameters' names, in order */
	static String[] paramNames(int id){
		if(id>=0&&id<BUILTIN)return PARAMS[id];
		ShaderGraph3D g=graph(id);
		if(g==null)return new String[0];
		java.util.List<ShaderGraph3D.Param> ps=g.numbers();
		String[] n=new String[ps.size()];
		for(int i=0;i<n.length;i++)n[i]=ps.get(i).name;
		return n;
	}
	static float[] defaults(int id){
		if(id>=0&&id<BUILTIN)return DEFAULTS[id];
		ShaderGraph3D g=graph(id);
		if(g==null)return new float[0];
		java.util.List<ShaderGraph3D.Param> ps=g.numbers();
		float[] d=new float[ps.size()];
		for(int i=0;i<d.length;i++)d[i]=ps.get(i).def;
		return d;
	}
	/** Each number parameter's min, max and step */
	static float[][] ranges(int id){
		if(id>=0&&id<BUILTIN)return RANGES[id];
		ShaderGraph3D g=graph(id);
		if(g==null)return new float[0][];
		java.util.List<ShaderGraph3D.Param> ps=g.numbers();
		float[][] r=new float[ps.size()][];
		for(int i=0;i<r.length;i++){ ShaderGraph3D.Param p=ps.get(i); r[i]=new float[]{p.min,p.max,p.step}; }
		return r;
	}
	/** Its colour by default (sRGB; -1: it has none) */
	static int defaultColour(int id){
		if(id>=0&&id<BUILTIN)return COLOURS[id];
		ShaderGraph3D g=graph(id);
		ShaderGraph3D.Param c=g==null?null:g.colour();
		return c==null?-1:c.rgb;
	}
	/** Its colour parameter's name (null: none) */
	static String colourName(int id){
		if(id>=0&&id<BUILTIN)return COLOUR_NAMES[id];
		ShaderGraph3D g=graph(id);
		ShaderGraph3D.Param c=g==null?null:g.colour();
		return c==null?null:c.name;
	}

	/** A built-in shader's id by its name (-1: none: a stack's own is found by its name through the stack, StackShaders3D) */
	static int id(String name){
		String n=name.trim().toLowerCase(Locale.ROOT);
		for(int i=0;i<NAMES.length;i++)if(NAMES[i].equals(n))return i;
		return -1;
	}
	static String name(int id){
		if(id>=0&&id<BUILTIN)return NAMES[id];
		Custom c=custom(id);
		return c==null?"":c.name;
	}
	/** The stack's default may be only one that keeps every surface as it is drawn now: no see-through, holes or moving vertices */
	static boolean canBeDefault(int id){
		if(id==STANDARD)return true;
		ShaderGraph3D g=graph(id);
		return g!=null&&g.plain()&&g.lighting!=ShaderGraph3D.ADD;
	}

	/** Its four parameters: those given (by position), the rest its defaults */
	static float[] params(int id,float[] given){
		if(id<0)return new float[4];
		float[] d=defaults(id);
		float[] out=new float[Math.max(4,d.length)];
		for(int i=0;i<d.length;i++)out[i]=given!=null&&i<given.length&&Float.isFinite(given[i])?given[i]:d[i];
		return out;
	}
	/** Its colour, sRGB: that given, else its default (white when it has none) */
	static int colour(int id,Integer given){
		if(given!=null)return given&0xffffff;
		int c=id>=0?defaultColour(id):-1;
		return c>=0?c:0xffffff;
	}

	/** Parameters as a script gives them: numbers by position ("1.5,3"), or name=value ("width=4") - NaN for those not given */
	static float[] parseParams(int id,String text){ return parseParams(id,text,false); }
	/** The same, but leniently (a stack shader's parameters as a model saved them, the shader edited since): a name it has not
	 *  or a place past its last left out */
	static float[] parseParams(int id,String text,boolean lenient){
		String[] names=id>=0?paramNames(id):new String[0];
		float[] out=new float[names.length];
		java.util.Arrays.fill(out,Float.NaN);
		String[] parts=text.split(",");
		int at=0;
		for(String part:parts){
			String p=part.trim();
			if(p.isEmpty()){ at++; continue; }
			int eq=p.indexOf('=');
			int idx=at;
			if(eq>0){
				String k=p.substring(0,eq).trim();
				idx=-1;
				for(int i=0;i<names.length;i++)if(names[i].equalsIgnoreCase(k))idx=i;
				if(idx<0&&lenient){ continue; }
				if(idx<0)throw new IllegalArgumentException("The "+name(id)+" shader has no parameter "+k+" (it has: "+String.join(", ",names)+")");
				p=p.substring(eq+1).trim();
			}
			if(idx>=names.length&&lenient)continue;
			if(idx>=names.length)throw new IllegalArgumentException("The "+name(id)+" shader has "+names.length+" parameters: "+String.join(", ",names));
			try{ float f=Float.parseFloat(p); if(!Float.isFinite(f))throw new NumberFormatException(); out[idx]=clampParam(id,idx,f); }
			catch(NumberFormatException e){ if(lenient){ at=idx+1; continue; } throw new IllegalArgumentException("shaderParams needs numbers: "+String.join(", ",names)); }
			at=idx+1;
		}
		return out;
	}
	static float clampParam(int id,int i,float f){
		float[][] rs=ranges(id);
		if(i>=rs.length)return f;
		float[] r=rs[i];
		return Math.max(r[0],Math.min(r[1],f));
	}
	/** As a script reads them: name=value for each, by position */
	static String paramsText(int id,float[] given){
		if(id<0)return "";
		float[] p=params(id,given);
		String[] names=paramNames(id);
		StringBuilder sb=new StringBuilder();
		for(int i=0;i<names.length;i++){ if(i>0)sb.append(','); sb.append(names[i]).append('=').append(Look3D.num(p[i])); }
		return sb.toString();
	}

	// ================================================================== which one draws a material

	/** The shader a material is drawn with in a scene (the sky: none) */
	static int of(Render3DScene scene,Render3DScene.Material m){
		if(m.sky)return STANDARD;
		if(m.shader>=0)return m.shader;
		return scene.look.shader;
	}
	/** Its four parameters there */
	static float[] paramsOf(Render3DScene scene,Render3DScene.Material m){
		if(m.sky)return new float[4];
		if(m.shader>=0)return params(m.shader,m.shaderParams);
		return params(scene.look.shader,scene.look.shaderParams);
	}
	/** Its colour there, linear */
	static float[] colourOf(Render3DScene scene,Render3DScene.Material m){
		int c=m.shader>=0?colour(m.shader,m.shaderColor):colour(scene.look.shader,scene.look.shaderColor);
		return new float[]{Shading3D.SRGB_TO_LINEAR[c>>16&255],Shading3D.SRGB_TO_LINEAR[c>>8&255],Shading3D.SRGB_TO_LINEAR[c&255]};
	}
	/** The plain toon steps (toonSteps, the first toon) a material is drawn with there: none under the toon shader, which
	 *  draws its own way ({@link #toonStyle}) */
	static int toonOf(Render3DScene scene,Render3DScene.Material m){
		return lighting(of(scene,m))==ShaderGraph3D.TOON?0:m.toonSteps;
	}
	/**
	 * The toon shader's style there (null: it is not drawn with it): steps, softness of a step's edge (part of a step),
	 * highlight size (0: none), rim light, and the shadow's colour (linear rgb) - what Shading3D.shade lights it by.
	 */
	static float[] toonStyle(Render3DScene scene,Render3DScene.Material m){
		int s=of(scene,m);
		if(s!=TOON&&s!=WATERCOLOR)return null;
		float[] p=paramsOf(scene,m),c=colourOf(scene,m);
		float steps=Math.max(1,Math.min(8,Math.round(p[0])));
		if(s==WATERCOLOR)return new float[]{steps,p[1],0,0,c[0],c[1],c[2],p[2],p[3],p[4]};
		return new float[]{steps,p[1],p[2],p[3],c[0],c[1],c[2]};
	}
	// ================================================================== the substitute PBR values (§6)

	/** What {@link #substitute} gives: base colour (linear) and alpha, emissive (linear), metallic, roughness */
	static final int SUBSTITUTE_FLOATS=9;

	/**
	 * A material's shader as plain PBR values (SHADER-SPEC-ja.md §6, the substitute): for whatever cannot draw its graph - the
	 * Apple app before its shader graphs are loaded or for one that did not load (WebScene3d sends them after each draw's
	 * uniform), a glTF writer. null for standard. The graph worked out at time 0 with the material's values and the shader's
	 * parameters there, at 16 points round the middle of the texture and of a 2 m cube over the ground, the surface facing the
	 * eye, its textures white (the material's own are laid on top as they are), and averaged over the points it keeps (a
	 * shader's holes left out; none kept: alpha 0).
	 */
	static float[] substitute(Render3DScene scene,Render3DScene.Material m){
		int id=of(scene,m);
		if(graph(id)==null)return null;
		float[] b=m.baseColor;
		return substitute(id,new float[]{b[0],b[1],b[2],b.length>3?b[3]:1},m.emissive,m.metallic,m.roughness,paramsOf(scene,m),colourOf(scene,m));
	}
	/** The same from the values themselves (base rgba and emissive linear, the numbers by index, the colour linear) */
	static float[] substitute(int id,float[] base,float[] emissive,float metallic,float roughness,float[] numbers,float[] colour){
		ShaderGraph3D g=graph(id);
		if(g==null)return null;
		ShaderEval3D ev=new ShaderEval3D(g);
		ShaderEval3D.Env e=new ShaderEval3D.Env();
		System.arraycopy(numbers,0,e.numbers,0,Math.min(numbers.length,e.numbers.length));
		System.arraycopy(colour,0,e.colour,0,3);
		e.set(ShaderGraph3D.IN_MATERIAL_COLOR,base[0],base[1],base[2]);
		e.set(ShaderGraph3D.IN_WORLD_NORMAL,0,0,1); e.set(ShaderGraph3D.IN_OBJECT_NORMAL,0,0,1); e.set(ShaderGraph3D.IN_VIEW,0,0,1);
		e.set(ShaderGraph3D.IN_VIEW_NORMAL,0,0,1); e.set(ShaderGraph3D.IN_NORMAL,0,0,1);
		// (the key light: white, straight at the surface from the front, no shadow, no ambient - the colour fully lit, §13.4)
		e.set(ShaderGraph3D.IN_LIGHT_DIRECTION,0,0,1); e.set(ShaderGraph3D.IN_LIGHT_COLOR,1,1,1); e.set(ShaderGraph3D.IN_AMBIENT_LIGHT,0,0,0);
		e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_LIGHT_SHADOW].at]=1;
		float[] sum=new float[SUBSTITUTE_FLOATS];
		int kept=0;
		for(int j=0;j<4;j++)for(int i=0;i<4;i++){
			float u=(i+0.5f)/4,v=(j+0.5f)/4;
			int uv=ShaderGraph3D.INPUTS[ShaderGraph3D.IN_UV].at;
			e.in[uv]=u; e.in[uv+1]=v;
			e.set(ShaderGraph3D.IN_POSITION,u*2-1,v*2-1,0);
			e.set(ShaderGraph3D.IN_WORLD_POSITION,u*2-1,v*2,(i+j)%2==0?-0.5f:0.5f);
			e.set(ShaderGraph3D.IN_BASE,base[0],base[1],base[2]);
			e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_ALPHA].at]=base[3];
			e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_METALLIC].at]=metallic;
			e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_ROUGHNESS].at]=roughness;
			e.set(ShaderGraph3D.IN_EMISSIVE,emissive[0],emissive[1],emissive[2]);
			e.in[ShaderGraph3D.INPUTS[ShaderGraph3D.IN_OCCLUSION].at]=1;
			ev.run(e,false);
			if(g.outputs.containsKey("keep")&&!(ev.out(e,"keep",0)>=0.5f))continue;
			kept++;
			for(int k=0;k<3;k++){
				sum[k]+=g.outputs.containsKey("baseColor")?ev.out(e,"baseColor",k):base[k];
				sum[4+k]+=g.outputs.containsKey("emissive")?ev.out(e,"emissive",k):emissive[k];
			}
			sum[3]+=g.outputs.containsKey("alpha")?ev.out(e,"alpha",0):base[3];
			sum[7]+=g.outputs.containsKey("metallic")?ev.out(e,"metallic",0):metallic;
			sum[8]+=g.outputs.containsKey("roughness")?ev.out(e,"roughness",0):roughness;
		}
		if(kept==0)return new float[]{base[0],base[1],base[2],0,0,0,0,metallic,roughness};
		for(int k=0;k<sum.length;k++){
			float f=sum[k]/kept;
			sum[k]=Float.isFinite(f)?Math.max(0,f):0;
		}
		sum[3]=Math.min(1,sum[3]); sum[7]=Math.min(1,sum[7]); sum[8]=Math.min(1,sum[8]);
		return sum;
	}

	/** smoothstep as WGSL and GLSL compute it */
	static float smoothstep(float e0,float e1,float x){
		float t=Math.max(0,Math.min(1,(x-e0)/(e1-e0)));
		return t*t*(3-2*t);
	}

	// ================================================================== the formulas (WGSL and GLSL the same)

	/** 0..1 from an integer lattice point: a hash every language computes to the same bits */
	static float hash(int ix,int iy){
		int h=(ix*73856093)^(iy*19349663);
		h^=h>>>16; h*=0x7feb352d; h^=h>>>15; h*=0x846ca68b; h^=h>>>16;
		return (h&0xffffff)/16777215f;
	}
	/** Value noise at a point, 0..1: two octaves of the lattice's hashes, smoothly between */
	static float noise(float x,float y){
		return (octave(x,y)+0.5f*octave(x*2+17,y*2+31))/1.5f;
	}
	private static float octave(float x,float y){
		float fx=(float)Math.floor(x),fy=(float)Math.floor(y);
		int ix=(int)fx,iy=(int)fy;
		float tx=x-fx,ty=y-fy;
		tx=tx*tx*(3-2*tx); ty=ty*ty*(3-2*ty);
		float a=hash(ix,iy),b=hash(ix+1,iy),c=hash(ix,iy+1),d=hash(ix+1,iy+1);
		float top=a+(b-a)*tx,bottom=c+(d-c)*tx;
		return top+(bottom-top)*ty;
	}

}
