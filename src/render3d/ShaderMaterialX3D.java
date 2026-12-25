import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The shaders' graphs (ShaderGraph3D) as RealityKit ShaderGraph materials (SHADER-SPEC-ja.md §2, §3; REALITYKIT-SPEC-ja.md
 * §2): MaterialX nodes in a USD file, native/apple/HZPlayer/HZShaders.usda, which the Apple app loads by name
 * (ShaderLibrary.swift; visionOS takes no Metal shaders of a program's own). Made from the same graphs as ShaderEval3D's Java
 * and ShaderCode3D's WGSL and GLSL, so a shader is written once: tools/realitykit/gen-shaders.sh writes the file again, and
 * Render3DTest checks that the one in the repository is the one the graphs make.
 * <p>
 * Each shader is a material named by its id ("Toon"); one that is not see-through by itself also as "…Blend" (opacity
 * connected), for a draw that is see-through or cut out - an opaque material must not have its opacity connected, or RealityKit
 * sorts it among the see-through ones. After them the 3D particles' material ("Particle") and the stereo pictures' (STEREO:
 * a material with a right eye's texture, VR-SPEC-ja.md §9). Every material takes:
 * <ul>
 * <li>BaseColor (linear), Opacity, BaseTexture (a 1x1 white when the draw has none), Emissive (linear), Metallic, Roughness,
 *     Cutoff (the opacity threshold, 0 none), Fog (the share of FogColour, worked out per draw), UvOffset;</li>
 * <li>Time: the scene's game time, given each frame (RealityKit's own Time node would not stop with the game);</li>
 * <li>the shader's parameters, by their own names (§2.1), and its colour (linear);</li>
 * <li>as far as its graph reads them: WorldRow0-2 and WorldOffset (the draw's world matrix: the scene's world, which the app
 *     puts in the space with a turn and a scale of its own), NormalRow0-2 (its normal matrix), InverseRow0-2 (its 3x3
 *     inverse: an offset in the world back to the object), Eye (the viewer's eyes in the scene), CamRight / CamUp /
 *     CamForward (the scene camera's: viewNormal), LightDir / LightColour / Ambient (the toon light: the scene's strongest
 *     light at the draw and the ambient there; also a graph's lightDirection, lightColor, ambientLight - its lightShadow is
 *     1), the material's other textures.</li>
 * </ul>
 * The colours are float3 (set with .simd3Float: no colour space in between). What a draw must give each shader is written in
 * the file's head as one line of JSON each ({@code # hz-shader {...}}), which ShaderLibrary.swift reads: its id, material
 * names, lighting, parameters, whether it moves (reads the time), and which of the per-draw inputs it reads.
 * <p>
 * Where RealityKit draws it its own way (§7, "近い"): pbr is RealityKit's light; toon is lit by one light by hand (§3); add
 * is premultiplied, covering 0.6 of its own opacity behind (REALITYKIT-SPEC-ja.md §10.9); the noises are MaterialX's
 * (another pattern than the HZ value noise); the material's normal, metallic-roughness, occlusion and emissive maps are not
 * laid under a shader's graph (only its base texture); no grade, dither or outline.
 */
final class ShaderMaterialX3D {
	private ShaderMaterialX3D(){}

	/** Where the file is, from the repository */
	static final String FILE="native/apple/HZPlayer/HZShaders.usda";
	/** The material inputs' names for the textures, by slot (ShaderGraph3D.TEXTURES) */
	static final String[] TEXTURE_INPUTS={"BaseTexture","MetallicRoughnessTexture","NormalTexture","OcclusionTexture","EmissiveTexture"};
	/** The inputs every material may have: a parameter of the same name (case aside) is called p_<name> instead */
	private static final Set<String> COMMON=Set.of("basecolor","opacity","basetexture","emissive","metallic","roughness","cutoff","fog",
		"fogcolour","time","uvoffset","worldrow0","worldrow1","worldrow2","worldoffset","normalrow0","normalrow1","normalrow2",
		"inverserow0","inverserow1","inverserow2","eye","camright","camup","camforward","lightdir","lightcolour","ambient",
		"metallicroughnesstexture","normaltexture","occlusiontexture","emissivetexture","addmode");

	/** java ShaderMaterialX3D [repository]: writes the file again from the built-in graphs */
	public static void main(String[] args)throws Exception{
		Path out=Path.of(args.length>0?args[0]:".").resolve(FILE);
		Files.writeString(out,usda(),StandardCharsets.UTF_8);
		System.out.println("wrote "+out);
	}

	/** The file for the built-in shaders (Shaders3D's ids 1 …) and the particles */
	static String usda(){ return usda(Shaders3D.GRAPHS); }

	static String usda(ShaderGraph3D[] graphs){ return usda(graphs,java.util.List.of()); }

	/**
	 * The same with a stack's own shaders after the built-in ones (Apple export: SHADER-SPEC-ja.md §6, H2): each is its
	 * material Custom_&lt;hash&gt; and its "# hz-shader" line has "hash" (Shaders3D.textHash of its text: the draw's u[89]), as
	 * its id is not the same in another HyperZebra.
	 */
	static String usda(ShaderGraph3D[] graphs,java.util.List<ShaderGraph3D> customs){
		StringBuilder b=new StringBuilder();
		b.append("#usda 1.0\n(\n    defaultPrim = \"Root\"\n    metersPerUnit = 1\n    upAxis = \"Y\"\n)\n\n");
		b.append("# Made by ShaderMaterialX3D from the shaders' graphs (tools/realitykit/gen-shaders.sh): change those, not this.\n");
		b.append("# What a draw gives each shader (ShaderLibrary.swift reads these lines):\n");
		List<Mx> mats=new ArrayList<>();
		for(int id=1;id<graphs.length;id++){
			ShaderGraph3D g=graphs[id];
			if(g==null)continue;
			Mx one=material(g,false);
			mats.add(one);
			Mx blend=null;
			if(!g.seeThrough){ blend=material(g,true); mats.add(blend); }
			b.append("# hz-shader ").append(manifest(id,g,one,blend)).append('\n');
		}
		java.util.Set<Integer> hashes=new java.util.HashSet<>();
		for(ShaderGraph3D g:customs){
			int hash=Shaders3D.textHash(g);
			if(!hashes.add(hash))continue; // (two stacks' same text: one material)
			String name=String.format("Custom_%06X",hash);
			Mx one=material(g,false,name);
			mats.add(one);
			Mx blend=null;
			if(!g.seeThrough){ blend=material(g,true,name); mats.add(blend); }
			String line=manifest(-1,g,one,blend);
			b.append("# hz-shader ").append(line,0,line.length()-1).append(", \"hash\": ").append(hash).append("}\n");
		}
		mats.add(particle());
		for(String st:STEREO)mats.add(stereo(st));
		b.append("\ndef Xform \"Root\"\n{\n");
		for(int i=0;i<mats.size();i++){
			if(i>0)b.append('\n');
			b.append(mats.get(i).text());
		}
		b.append("}\n");
		return b.toString();
	}

	/** A shader's material name: its id, the first letter upper case (letters and digits only) */
	static String materialName(String id){
		StringBuilder s=new StringBuilder();
		for(char c:id.toCharArray())if(c<128&&Character.isLetterOrDigit(c))s.append(s.length()==0?Character.toUpperCase(c):c);
		if(s.length()==0||!Character.isLetter(s.charAt(0)))s.insert(0,'S');
		return s.toString();
	}
	/** A parameter's input name */
	static String paramInput(String name){
		return COMMON.contains(name.toLowerCase(Locale.ROOT))?"p_"+name:name;
	}

	private static String manifest(int id,ShaderGraph3D g,Mx one,Mx blend){
		StringBuilder s=new StringBuilder("{\"id\": ").append(id).append(", \"name\": ").append(json(g.id));
		s.append(", \"material\": ").append(json(one.name)).append(", \"blend\": ").append(blend==null?"null":json(blend.name));
		s.append(", \"lighting\": ").append(json(ShaderGraph3D.LIGHTINGS[g.lighting])).append(", \"seeThrough\": ").append(g.seeThrough);
		s.append(", \"moving\": ").append(g.moving()).append(", \"params\": [");
		List<ShaderGraph3D.Param> ps=g.numbers();
		for(int i=0;i<ps.size();i++){ if(i>0)s.append(", "); s.append(json(paramInput(ps.get(i).name))); }
		s.append("], \"colour\": ").append(g.colour()==null?"null":json(paramInput(g.colour().name)));
		Set<String> reads=new TreeSet<>(one.reads);
		if(blend!=null)reads.addAll(blend.reads);
		s.append(", \"reads\": [");
		int k=0;
		for(String r:reads){ if(k++>0)s.append(", "); s.append(json(r)); }
		return s.append("]}").toString();
	}
	private static String json(String s){
		StringBuilder b=new StringBuilder("\"");
		for(char c:s.toCharArray()){
			if(c=='"'||c=='\\')b.append('\\').append(c);
			else if(c<0x20)b.append(String.format("\\u%04x",(int)c));
			else b.append(c);
		}
		return b.append('"').toString();
	}

	// ================================================================== one material

	/** A value: a connection (a node's output, a material's input) or written out; its USD type */
	private static final class V {
		final String ref,usd,lit;
		private V(String ref,String usd,String lit){ this.ref=ref; this.usd=usd; this.lit=lit; }
		static V ref(String ref,String usd){ return new V(ref,usd,null); }
		static V lit(String usd,String text){ return new V(null,usd,text); }
		int size(){ return usd.equals("float")?1:usd.equals("float2")?2:3; }
		boolean literal(){ return ref==null; }
	}
	private static String usdType(int size){ return size==1?"float":size==2?"float2":"float3"; }
	private static String mxType(int size){ return size==1?"float":size==2?"vector2":"vector3"; }

	/** A material being written: its inputs and nodes, and what a draw must give it */
	private static final class Mx {
		final String name;
		final List<String[]> inputs=new ArrayList<>();
		final Map<String,V> inputRefs=new HashMap<>();
		final List<String> nodes=new ArrayList<>();
		final Set<String> reads=new LinkedHashSet<>();
		int n;
		V surface,vertex;
		/** Where it is (the app's file: /Root) */
		String parent="/Root";
		/** A lone file's material (standalone): the inputs' values by name, what a draw would give; null: the app's */
		Map<String,String> given;
		/** A lone file's: the UsdPreviewSurface for what reads no MaterialX (its nodes, its output) */
		String preview,previewRef;
		Mx(String name){ this.name=name; }
		String path(){ return parent+"/"+name; }
		boolean alone(){ return given!=null; }

		V input(String usd,String name,String def){
			String value=given!=null&&given.containsKey(name)?given.get(name):def;
			return inputRefs.computeIfAbsent(name,k->{
				inputs.add(new String[]{usd,name,value});
				return V.ref("<"+path()+".inputs:"+name+">",usd);
			});
		}
		V node(String id,String outUsd,Object... ins){ return nodeOuts(id,new String[]{"out",outUsd},ins)[0]; }
		/** The mesh's uv as stored (texcoord 0). A lone file's names no index: see unlit */
		V texcoord(){ return alone()?node("ND_texcoord_vector2","float2"):node("ND_texcoord_vector2","float2","index",V.lit("int","0")); }
		/**
		 * The unlit surface, not tone-mapped (and premultiplied when asked). A lone file's leaves out the inputs RealityKit
		 * marks constant - applyPostProcessToneMap, hasPremultipliedAlpha, like texcoord's index: Vision Pro's placed view
		 * (Quick Look's View In Your Space) draws a material that names any of them grey, literal or uniform alike, while its
		 * window and RealityKit on the Mac take them (2026-12-06). There the viewer tone-maps it
		 */
		V unlit(V colour,V opacity,V threshold,boolean premultiplied){
			if(alone())return node("ND_realitykit_unlit_surfaceshader","token","color",colour,"opacity",opacity,"opacityThreshold",threshold);
			V tone=V.lit("bool","0");
			if(premultiplied)return node("ND_realitykit_unlit_surfaceshader","token","color",colour,"opacity",opacity,"opacityThreshold",threshold,
				"applyPostProcessToneMap",tone,"hasPremultipliedAlpha",V.lit("bool","1"));
			return node("ND_realitykit_unlit_surfaceshader","token","color",colour,"opacity",opacity,"opacityThreshold",threshold,"applyPostProcessToneMap",tone);
		}
		V[] nodeOuts(String id,String[] outs,Object... ins){
			String nm="N"+(++n);
			StringBuilder s=new StringBuilder();
			s.append("        def Shader \"").append(nm).append("\"\n        {\n");
			s.append("            uniform token info:id = \"").append(id).append("\"\n");
			for(int i=0;i<ins.length;i+=2){
				String k=(String)ins[i];
				V v=(V)ins[i+1];
				if(v==null)continue;
				s.append("            ").append(v.usd).append(" inputs:").append(k);
				if(v.literal())s.append(" = ").append(v.lit).append('\n');
				else s.append(".connect = ").append(v.ref).append('\n');
			}
			V[] r=new V[outs.length/2];
			for(int i=0;i<outs.length;i+=2){
				s.append("            ").append(outs[i+1]).append(" outputs:").append(outs[i]).append('\n');
				r[i/2]=V.ref("<"+path()+"/"+nm+".outputs:"+outs[i]+">",outs[i+1]);
			}
			s.append("        }");
			nodes.add(s.toString());
			return r;
		}

		String text(){
			StringBuilder b=new StringBuilder();
			b.append("    def Material \"").append(name).append("\"\n    {\n");
			for(String[] in:inputs)b.append("        ").append(in[0]).append(" inputs:").append(in[1]).append(in[2]==null?"":" = "+in[2]).append('\n');
			b.append("        token outputs:mtlx:surface.connect = ").append(surface.ref).append('\n');
			if(vertex!=null)b.append("        token outputs:realitykit:vertex.connect = ").append(vertex.ref).append('\n');
			else b.append("        token outputs:realitykit:vertex\n");
			if(previewRef!=null)b.append("        token outputs:surface.connect = ").append(previewRef).append('\n');
			b.append('\n').append(String.join("\n\n",nodes));
			if(preview!=null)b.append("\n\n").append(preview);
			b.append("\n    }\n");
			return b.toString();
		}

		// ---------------------------------------------------------------- values and arithmetic

		V f(float x){ return V.lit("float",num(x)); }
		V v2(float x,float y){ return V.lit("float2","("+num(x)+", "+num(y)+")"); }
		V v3(float x,float y,float z){ return V.lit("float3","("+num(x)+", "+num(y)+", "+num(z)+")"); }
		V lit(float[] v,int size){
			if(size==1)return f(v[0]);
			if(size==2)return v2(v[0],v[1]);
			return v3(v[0],v[1],v[2]);
		}
		V add(V a,V b){ return arith("add",a,b,true); }
		V sub(V a,V b){ return arith("subtract",a,b,false); }
		V mul(V a,V b){ return arith("multiply",a,b,true); }
		V div(V a,V b){ return arith("divide",a,b,false); }
		V min(V a,V b){ return arith("min",a,b,true); }
		V max(V a,V b){ return arith("max",a,b,true); }
		/** Two values component by component: of one size, or a float with a vector (MaterialX's …FA: the float second) */
		private V arith(String op,V a,V b,boolean commutes){
			int sa=a.size(),sb=b.size();
			if(sa==sb)return node("ND_"+op+"_"+mxType(sa),usdType(sa),"in1",a,"in2",b);
			if(sb==1)return node("ND_"+op+"_"+mxType(sa)+"FA",usdType(sa),"in1",a,"in2",b);
			if(commutes)return node("ND_"+op+"_"+mxType(sb)+"FA",usdType(sb),"in1",b,"in2",a);
			return node("ND_"+op+"_"+mxType(sb),usdType(sb),"in1",spread(a,sb),"in2",b);
		}
		V spread(V a,int size){
			if(a.size()==size)return a;
			if(a.literal()){ String t=a.lit; return V.lit(usdType(size),size==2?"("+t+", "+t+")":"("+t+", "+t+", "+t+")"); }
			return size==2?node("ND_combine2_vector2","float2","in1",a,"in2",a):node("ND_combine3_vector3","float3","in1",a,"in2",a,"in3",a);
		}
		V unary(String op,V a){ return node("ND_"+op+"_"+mxType(a.size()),a.usd,"in",a); }
		V clamp(V x,V lo,V hi){ return node("ND_clamp_"+mxType(x.size()),x.usd,"in",x,"low",spread(lo,x.size()),"high",spread(hi,x.size())); }
		V dot(V a,V b){ return node("ND_dotproduct_"+mxType(a.size()),"float","in1",a,"in2",b); }
		V normalize(V a){ return node("ND_normalize_"+mxType(a.size()),a.usd,"in",a); }
		/** a > b ? x : y (a and b floats) */
		V ifGreater(V a,V b,V x,V y){
			int s=Math.max(x.size(),y.size());
			return node("ND_ifgreater_"+mxType(s),usdType(s),"value1",a,"value2",b,"in1",spread(x,s),"in2",spread(y,s));
		}
		/** a + (b - a)·t (by a vector: written out - RealityKit has no ND_mix_vector3_vector3) */
		V mix(V a,V b,V t){
			int s=a.size();
			if(t.size()>1)return add(a,mul(sub(b,a),t));
			return node("ND_mix_"+mxType(s),usdType(s),"fg",b,"bg",a,"mix",t);
		}
		/** smoothstep as Shaders3D.smoothstep (MaterialX's own when its edges are written out in order) */
		V smoothstep(V e0,V e1,V x){
			if(x.size()==1&&e0.literal()&&e1.literal()&&Float.parseFloat(e0.lit)<Float.parseFloat(e1.lit))
				return node("ND_smoothstep_float","float","in",x,"low",e0,"high",e1);
			int s=x.size();
			V t=clamp(div(sub(x,spread(e0,s)),sub(spread(e1,s),spread(e0,s))),f(0),f(1));
			return mul(mul(t,t),sub(f(3),mul(t,f(2))));
		}
		V[] separate(V a){
			if(a.size()==2)return nodeOuts("ND_separate2_vector2",new String[]{"outx","float","outy","float"},"in",a);
			return nodeOuts("ND_separate3_vector3",new String[]{"outx","float","outy","float","outz","float"},"in",a);
		}
		V vec2(V x,V y){ return node("ND_combine2_vector2","float2","in1",x,"in2",y); }
		V vec3(V x,V y,V z){ return node("ND_combine3_vector3","float3","in1",x,"in2",y,"in3",z); }
		V colour(V a){ return node("ND_convert_vector3_color3","color3f","in",a); }
		V fromColour(V c){ return node("ND_convert_color3_vector3","float3","in",c); }
		/** A texture's colour or alpha at a uv: rgba as stored (a colour texture RealityKit reads as linear). A lone file's
		 *  pictures are as USD lays them, v from the bottom: HyperZebra's uv (v from the top) turned back to that */
		V[] texture(V file,V uv){
			if(alone()){ V[] p=separate(uv); uv=vec2(p[0],sub(f(1),p[1])); }
			V img=node("ND_image_color4","color4f","file",file,"texcoord",uv);
			V[] p=nodeOuts("ND_separate4_color4",new String[]{"outr","float","outg","float","outb","float","outa","float"},"in",img);
			return new V[]{vec3(p[0],p[1],p[2]),p[3]};
		}
		/** the rows times a vector (a 3x3 matrix by its rows) */
		V rows(V v,V r0,V r1,V r2){ return vec3(dot(v,r0),dot(v,r1),dot(v,r2)); }
	}

	/** A float as USD writes it: plain digits, no exponent */
	static String num(float x){
		if(!Float.isFinite(x))x=Float.isNaN(x)?0:x>0?3.0e38f:-3.0e38f;
		if(x==Math.rint(x)&&Math.abs(x)<1e7f)return Integer.toString((int)x);
		String s=new BigDecimal(Float.toString(x)).stripTrailingZeros().toPlainString();
		return s;
	}

	// ================================================================== a graph's stage

	/** The nodes of one stage (the surface, or the vertex's offset) as MaterialX nodes, each input made once */
	private static final class Stage {
		final Mx m;
		final ShaderGraph3D g;
		final boolean vertex;
		final Map<Integer,V> values=new HashMap<>();
		final Map<Integer,V[]> parts=new HashMap<>();
		final Map<String,V> made=new HashMap<>();
		private V[] baseSample;
		Stage(Mx m,ShaderGraph3D g,boolean vertex){ this.m=m; this.g=g; this.vertex=vertex; }
		/** a value made once (not computeIfAbsent: making one makes others) */
		private V memo(String key,Make make){
			V v=made.get(key);
			if(v==null){ v=make.get(); made.put(key,v); }
			return v;
		}

		void run(){ for(int i:g.order(vertex))values.put(i,node(i)); }
		V out(String name){ Integer i=g.outputs.get(name); return i==null?null:values.get(i); }

		// ---------------------------------------------------------------- the inputs (ShaderGraph3D.INPUTS)

		V uv(){
			return memo("uv",()->{
				V t=m.texcoord();
				if(m.alone()){ V[] p=m.separate(t); t=m.vec2(p[0],m.sub(m.f(1),p[1])); } // (USD's st: v from the bottom)
				return m.add(t,m.input("float2","UvOffset","(0, 0)"));
			});
		}
		V objectPosition(){ return memo("position",()->m.node("ND_position_vector3","float3","space",V.lit("string","\"object\""))); }
		V objectNormalRaw(){ return memo("onrm",()->m.node("ND_normal_vector3","float3","space",V.lit("string","\"object\""))); }
		V worldPosition(){
			return memo("wpos",()->{
				m.reads.add("world");
				V r0=m.input("float3","WorldRow0","(1, 0, 0)"),r1=m.input("float3","WorldRow1","(0, 1, 0)"),r2=m.input("float3","WorldRow2","(0, 0, 1)");
				return m.add(m.rows(objectPosition(),r0,r1,r2),m.input("float3","WorldOffset","(0, 0, 0)"));
			});
		}
		/** the world's normal (the surface's: turned to the eye, as a back face is drawn) */
		V worldNormal(){
			return memo("wnrm",()->{
				m.reads.add("normal");
				V r0=m.input("float3","NormalRow0","(1, 0, 0)"),r1=m.input("float3","NormalRow1","(0, 1, 0)"),r2=m.input("float3","NormalRow2","(0, 0, 1)");
				V n=m.normalize(m.rows(objectNormalRaw(),r0,r1,r2));
				if(vertex)return n;
				return m.ifGreater(m.dot(n,view()),m.f(0),n,m.sub(m.v3(0,0,0),n));
			});
		}
		V view(){
			return memo("view",()->{
				m.reads.add("eye");
				return m.normalize(m.sub(eye(),worldPosition()));
			});
		}
		/** The viewer's eyes in the scene: the app's Eye; a lone file's from RealityKit's camera, into the object and out to the
		 *  scene by the draw's world rows (the file's root may be anywhere in the viewer's space) */
		V eye(){
			return memo("eye",()->{
				if(!m.alone())return m.input("float3","Eye","(0, 0, 5)");
				m.reads.add("world");
				V cam=m.node("ND_realitykit_cameraposition_vector3","float3");
				V obj=m.node("ND_transformpoint_vector3","float3","in",cam,"fromspace",V.lit("string","\"world\""),"tospace",V.lit("string","\"object\""));
				V r0=m.input("float3","WorldRow0","(1, 0, 0)"),r1=m.input("float3","WorldRow1","(0, 1, 0)"),r2=m.input("float3","WorldRow2","(0, 0, 1)");
				return m.add(m.rows(obj,r0,r1,r2),m.input("float3","WorldOffset","(0, 0, 0)"));
			});
		}
		V viewNormal(){
			return memo("vnrm",()->{
				m.reads.add("camera");
				V n=worldNormal();
				V r,u,fw;
				if(m.alone()){
					// (a lone file's: toward the point from the eyes, level with the scene's up)
					fw=m.normalize(m.sub(worldPosition(),eye()));
					r=m.normalize(m.node("ND_crossproduct_vector3","float3","in1",fw,"in2",m.v3(0,1,0)));
					u=m.node("ND_crossproduct_vector3","float3","in1",r,"in2",fw);
				}else{ r=m.input("float3","CamRight","(1, 0, 0)"); u=m.input("float3","CamUp","(0, 1, 0)"); fw=m.input("float3","CamForward","(0, 0, -1)"); }
				return m.vec3(m.dot(n,r),m.dot(n,u),m.sub(m.f(0),m.dot(n,fw)));
			});
		}
		/** the base texture at the uv: rgb, alpha */
		V[] baseSample(){
			if(baseSample==null)baseSample=m.texture(textureInput(0),uv());
			return baseSample;
		}
		V textureInput(int slot){
			if(slot>0)m.reads.add(TEXTURE_INPUTS[slot]);
			return m.input("asset",TEXTURE_INPUTS[slot],null);
		}
		V input(int slot){
			switch(slot){
				case 0: case 1: return uv();
				case ShaderGraph3D.IN_POSITION: return objectPosition();
				case ShaderGraph3D.IN_WORLD_POSITION: return worldPosition();
				case ShaderGraph3D.IN_OBJECT_NORMAL: return memo("onrmN",()->m.normalize(objectNormalRaw()));
				case ShaderGraph3D.IN_WORLD_NORMAL: return worldNormal();
				case ShaderGraph3D.IN_VIEW: return view();
				case ShaderGraph3D.IN_VIEW_NORMAL: return viewNormal();
				case ShaderGraph3D.IN_VERTEX_COLOR: return m.v3(1,1,1);
				case ShaderGraph3D.IN_TIME:
					m.reads.add("time");
					// (a lone file's: RealityKit's clock, seconds - no app gives it the game's)
					if(m.alone())return memo("time",()->m.node("ND_time_float","float","fps",m.f(1)));
					return m.input("float","Time","0");
				case ShaderGraph3D.IN_BASE: return memo("base",()->m.mul(baseSample()[0],materialColour()));
				case ShaderGraph3D.IN_ALPHA: return memo("alpha",()->m.mul(baseSample()[1],m.input("float","Opacity","1")));
				case ShaderGraph3D.IN_METALLIC: return m.input("float","Metallic","0");
				case ShaderGraph3D.IN_ROUGHNESS: return m.input("float","Roughness","0.5");
				case ShaderGraph3D.IN_EMISSIVE: return m.input("float3","Emissive","(0, 0, 0)");
				case ShaderGraph3D.IN_OCCLUSION: return m.f(1);
				case ShaderGraph3D.IN_NORMAL: return m.v3(0,0,1);
				case ShaderGraph3D.IN_MATERIAL_COLOR: return materialColour();
				// the key light (SHADER-SPEC-ja.md §13.4): the toon light's inputs, given per draw at the node's middle; no
				// shadow (RealityKit's are not to be read in a graph)
				case ShaderGraph3D.IN_LIGHT_DIRECTION: m.reads.add("light"); return memo("ldir",()->m.normalize(m.input("float3","LightDir","(0, 1, 0)")));
				case ShaderGraph3D.IN_LIGHT_COLOR: m.reads.add("light"); return m.input("float3","LightColour","(1, 1, 1)");
				case ShaderGraph3D.IN_LIGHT_SHADOW: return m.f(1);
				case ShaderGraph3D.IN_AMBIENT_LIGHT: m.reads.add("light"); return m.input("float3","Ambient","(0.2, 0.2, 0.2)");
			}
			throw new IllegalStateException("input "+slot);
		}
		V materialColour(){ return m.input("float3","BaseColor","(1, 1, 1)"); }

		// ---------------------------------------------------------------- the nodes (ShaderEval3D's formulas)

		private V node(int i){
			ShaderGraph3D.Node n=g.nodes.get(i);
			V a=n.in.length>0?values.get(n.in[0]):null,b=n.in.length>1?values.get(n.in[1]):null,c=n.in.length>2?values.get(n.in[2]):null;
			int s=n.size;
			switch(n.op){
				case CONST: return m.lit(n.value,s);
				case INPUT: return input(n.slot);
				case PARAM:{
					ShaderGraph3D.Param p=g.params.get(n.slot);
					if(p.colour){
						float r=Shading3D.SRGB_TO_LINEAR[p.rgb>>16&255],gg=Shading3D.SRGB_TO_LINEAR[p.rgb>>8&255],bb=Shading3D.SRGB_TO_LINEAR[p.rgb&255];
						return m.input("float3",paramInput(p.name),"("+num(r)+", "+num(gg)+", "+num(bb)+")");
					}
					return m.input("float",paramInput(p.name),num(p.def));
				}
				case ADD: return m.add(a,b);
				case SUB: return m.sub(a,b);
				case MUL: return m.mul(a,b);
				case DIV: return m.div(a,b);
				case NEG: return m.sub(m.lit(new float[3],s),a);
				case MIN: return m.min(a,b);
				case MAX: return m.max(a,b);
				case ABS: return m.unary("absval",a);
				case FLOOR: return m.unary("floor",a);
				case FRACT: return m.sub(a,m.unary("floor",a));
				case MOD: return m.node("ND_modulo_"+mxType(s),usdType(s),"in1",a,"in2",b);
				case POW: return m.node("ND_power_"+mxType(s),usdType(s),"in1",a,"in2",b);
				case SQRT: return m.unary("sqrt",a);
				case SIN: return m.unary("sin",a);
				case COS: return m.unary("cos",a);
				case TAN: return m.unary("tan",a);
				case ATAN2: return m.node("ND_atan2_"+mxType(s),usdType(s),"iny",a,"inx",b);
				case EXP: return m.unary("exp",a);
				case SIGN: return m.unary("sign",a);
				case CLAMP: return m.clamp(a,b,c);
				case MIX: return m.mix(a,b,c);
				case SMOOTHSTEP: return m.smoothstep(a,b,c);
				case STEP:{
					// (x >= edge: 1, else 0, component by component)
					if(s==1)return m.ifGreater(a,b,m.f(0),m.f(1));
					V[] e=m.separate(a),x=m.separate(b);
					V[] r=new V[s];
					for(int k=0;k<s;k++)r[k]=m.ifGreater(e[k],x[k],m.f(0),m.f(1));
					return s==2?m.vec2(r[0],r[1]):m.vec3(r[0],r[1],r[2]);
				}
				case IFGREATER: return m.ifGreater(a,b,c,values.get(n.in[3]));
				case DOT: return m.dot(a,b);
				case LENGTH: return a.size()==1?m.unary("absval",a):m.node("ND_magnitude_"+mxType(a.size()),"float","in",a);
				case NORMALIZE: return s==1?m.unary("sign",a):m.normalize(a);
				case CROSS: return m.node("ND_crossproduct_vector3","float3","in1",a,"in2",b);
				case COMPONENT:{
					if(a.literal())return m.f(Float.parseFloat(a.lit.replaceAll("[()]","").split(",")[n.slot].trim()));
					return parts.computeIfAbsent(n.in[0],k->m.separate(values.get(k)))[n.slot];
				}
				case VEC2: return m.vec2(a,b);
				case VEC3: return m.vec3(a,b,c);
				case HSVADJUST: return m.fromColour(m.node("ND_hsvadjust_color3","color3f","in",m.colour(a),"amount",b));
				case TEXTURE: return m.texture(textureInput(n.slot),a)[0];
				case TEXTURE_ALPHA: return m.texture(textureInput(n.slot),a)[1];
				case TRIPLANAR:{
					// the texture seen from the three axes at the world point, by how much the normal faces each (ShaderEval3D.triplanar)
					V k=m.div(m.f(1),m.max(a,m.f(0.001f)));
					V[] p=m.separate(worldPosition());
					V w=m.mul(worldNormal(),worldNormal());
					w=m.mul(w,w);
					V[] bw=m.separate(w);
					V sum=m.max(m.add(m.add(bw[0],bw[1]),bw[2]),m.f(1e-4f));
					V file=textureInput(n.slot);
					V tx=m.texture(file,m.mul(m.vec2(p[2],p[1]),k))[0],ty=m.texture(file,m.mul(m.vec2(p[0],p[2]),k))[0],tz=m.texture(file,m.mul(m.vec2(p[0],p[1]),k))[0];
					V r=m.add(m.add(m.mul(tx,m.div(bw[0],sum)),m.mul(ty,m.div(bw[1],sum))),m.mul(tz,m.div(bw[2],sum)));
					return r;
				}
				case NOISE2: return m.node("ND_noise2d_float","float","amplitude",m.f(0.5f),"pivot",m.f(0.5f),"texcoord",a);
				case NOISE3: return m.node("ND_noise3d_float","float","amplitude",m.f(0.5f),"pivot",m.f(0.5f),"position",a);
				case CELL2: return m.node("ND_cellnoise2d_float","float","texcoord",a);
				case CELL3: return m.node("ND_cellnoise3d_float","float","position",a);
				case FRACTAL3: return m.add(m.node("ND_fractal3d_float","float","amplitude",m.f(0.5f),"octaves",V.lit("int",Integer.toString(n.slot)),
					"lacunarity",m.f(2),"diminish",m.f(0.5f),"position",a),m.f(0.5f));
			}
			throw new IllegalStateException(n.op.name());
		}
	}

	// ================================================================== the surface and the light

	private static Mx material(ShaderGraph3D g,boolean blend){ return material(g,blend,materialName(g.id)); }
	private static Mx material(ShaderGraph3D g,boolean blend,String name){ return material(new Mx(name+(blend?"Blend":"")),g,blend); }

	/**
	 * A shader's material for a lone USD file (SHADER-SPEC-ja.md §9 H3, UsdzScene3D), named name under parent: the graph as
	 * the app's, with what the app gives a draw written in as its inputs' values (given: an input's name, its USD value; the
	 * inputs stay, so Reality Composer Pro can change them), RealityKit's Time node for the time (seconds since it was shown,
	 * not the game's), the eyes from RealityKit's camera and the camera's right, up and forward from them and the scene's up,
	 * the uv and the pictures as USD lays them. preview: the nodes of a UsdPreviewSurface (the substitute PBR values, §6) and
	 * its output, for what reads no MaterialX; null: none.
	 */
	static String standalone(ShaderGraph3D g,boolean blend,String parent,String name,Map<String,String> given,String preview,String previewRef){
		Mx m=new Mx(name);
		m.parent=parent; m.given=given; m.preview=preview; m.previewRef=previewRef;
		return material(m,g,blend).text();
	}

	private static Mx material(Mx m,ShaderGraph3D g,boolean blend){
		Stage st=new Stage(m,g,false);
		st.run();
		V base=or(st.out("baseColor"),()->st.input(ShaderGraph3D.IN_BASE));
		V alpha=or(st.out("alpha"),()->st.input(ShaderGraph3D.IN_ALPHA));
		V metallic=or(st.out("metallic"),()->st.input(ShaderGraph3D.IN_METALLIC));
		V rough=or(st.out("roughness"),()->st.input(ShaderGraph3D.IN_ROUGHNESS));
		V em=or(st.out("emissive"),()->st.input(ShaderGraph3D.IN_EMISSIVE));
		V keep=st.out("keep"),pigment=st.out("pigment");
		V fog=m.input("float","Fog","0"),fogColour=m.input("float3","FogColour","(0, 0, 0)");
		V cutoff=m.input("float","Cutoff","0");
		// see-through: its alpha; a hole where keep is under 0.5 (cut out: under the threshold)
		V kept=keep==null?null:m.ifGreater(m.f(0.5f),keep,m.f(0),m.f(1));
		V opacity=null,threshold=null;
		if(g.seeThrough||blend){
			opacity=kept==null?alpha:m.mul(alpha,kept);
			threshold=kept==null?cutoff:m.ifGreater(cutoff,m.f(0),cutoff,m.f(0.001f));
		}else if(kept!=null){
			opacity=m.mul(alpha,kept);
			threshold=m.ifGreater(cutoff,m.f(0),cutoff,m.f(0.5f));
		}
		switch(g.lighting){
			case ShaderGraph3D.PBR:{
				V keepLit=m.sub(m.f(1),fog);
				V b=pigment==null?base:pigmented(m,base,pigment);
				m.surface=m.node("ND_realitykit_pbr_surfaceshader","token","baseColor",m.colour(m.mul(b,keepLit)),
					"emissiveColor",m.colour(m.add(m.mul(em,keepLit),m.mul(fogColour,fog))),"metallic",metallic,"roughness",rough,
					"normal",st.out("normal"),"ambientOcclusion",st.out("occlusion"),"opacity",opacity,"opacityThreshold",threshold);
				break;
			}
			case ShaderGraph3D.UNLIT:{
				V c=m.mix(m.add(base,em),fogColour,fog);
				m.surface=m.unlit(m.colour(c),opacity,threshold,false);
				break;
			}
			case ShaderGraph3D.ADD:{
				// premultiplied: its colour times its alpha added, covering 0.6 of its opacity behind (REALITYKIT-SPEC-ja.md §10.9)
				// (a lone file's: straight alpha, its colour as it is - see Mx.unlit)
				// (the fog fades it out - Shading3D.shade - and with it what it covers: its alpha less the fog's share)
				V a=kept==null?alpha:m.mul(alpha,kept);
				if(!m.alone())a=m.mul(a,m.sub(m.f(1),fog));
				V c=m.add(base,em);
				if(!m.alone())c=m.mul(c,a);
				m.surface=m.unlit(m.colour(c),m.mul(a,m.f(0.6f)),null,!m.alone());
				break;
			}
			default:{
				V c=toon(m,st,base,metallic,rough,pigment);
				c=m.mix(m.add(c,em),fogColour,fog);
				m.surface=m.unlit(m.colour(c),opacity,threshold,false);
			}
		}
		if(g.outputs.containsKey("offset")){
			Stage vs=new Stage(m,g,true);
			vs.run();
			// (an offset in the world, back to the object: the inverse of the world matrix's 3x3)
			m.reads.add("inverse");
			V r0=m.input("float3","InverseRow0","(1, 0, 0)"),r1=m.input("float3","InverseRow1","(0, 1, 0)"),r2=m.input("float3","InverseRow2","(0, 0, 1)");
			// (a lone file's: the 2.0 node - the old one, deprecated since visionOS 2, overran the simulator's 31 buffers in Quick Look's placed view)
			m.vertex=m.node(m.alone()?"ND_realitykit_geometrymodifier_2_0_vertexshader":"ND_realitykit_geometrymodifier_vertexshader","token","modelPositionOffset",m.rows(vs.out("offset"),r0,r1,r2));
		}
		return m;
	}

	private interface Make { V get(); }
	private static V or(V v,Make other){ return v!=null?v:other.get(); }

	/** c - (c' - c'²)·pigment, c' = c held to 0..1, not under 0 (Shading3D.pigmented) */
	private static V pigmented(Mx m,V c,V pigment){
		V pk=m.clamp(c,m.f(0),m.f(1));
		return m.max(m.sub(c,m.mul(m.sub(pk,m.mul(pk,pk)),pigment)),m.v3(0,0,0));
	}

	/**
	 * The toon light (Shading3DWgsl's fs, toonLit) by one light given by hand: the scene's strongest at the draw (LightDir
	 * toward it, LightColour its radiance there) and the ambient (Ambient): the ambient, the light's bands from the shadow
	 * colour up, the highlight, the rim, the pigment. No shadows.
	 */
	private static V toon(Mx m,Stage st,V base,V metallic,V rough,V pigment){
		m.reads.add("light");
		V n=st.worldNormal(),v=st.view();
		V l=m.normalize(m.input("float3","LightDir","(0, 1, 0)")),lc=m.input("float3","LightColour","(1, 1, 1)"),amb=m.input("float3","Ambient","(0.2, 0.2, 0.2)");
		V mt=m.clamp(metallic,m.f(0),m.f(1));
		V diffuse=m.mul(base,m.sub(m.f(1),mt));
		V f0=m.add(m.v3(0.04f,0.04f,0.04f),m.mul(m.sub(base,m.v3(0.04f,0.04f,0.04f)),mt));
		V occ=st.out("occlusion");
		V c=m.mul(amb,m.add(diffuse,f0));
		if(occ!=null)c=m.mul(c,occ);
		V bandsIn=or(st.out("toonBands"),()->m.f(1)),soft=or(st.out("toonSoftness"),()->m.f(0));
		V shadow=or(st.out("shadowColor"),()->m.v3(0,0,0));
		V bands=m.clamp(m.unary("floor",m.add(bandsIn,m.f(0.5f))),m.f(1),m.f(8));
		V q=m.clamp(m.dot(n,l),m.f(0),m.f(1));
		V fq=m.mul(q,bands);
		V fi=m.unary("floor",fq);
		V band=m.min(m.f(1),m.div(m.add(fi,m.smoothstep(m.f(0),m.max(soft,m.f(1e-4f)),m.sub(fq,fi))),bands));
		V tint=m.add(shadow,m.mul(m.sub(m.v3(1,1,1),shadow),band));
		c=m.add(c,m.mul(m.mul(diffuse,lc),tint));
		V hl=st.out("toonHighlight");
		if(hl!=null){
			V th=m.normalize(m.add(l,v));
			V tndh=m.max(m.f(0),m.dot(n,th));
			V gloss=m.sub(m.f(1),m.clamp(rough,m.f(0),m.f(1)));
			V hh=m.mul(m.mul(m.smoothstep(m.sub(m.sub(m.f(1),hl),m.f(0.01f)),m.add(m.sub(m.f(1),hl),m.f(0.01f)),tndh),m.f(0.7f)),m.mul(gloss,gloss));
			// (only with a highlight, and on the lit side)
			hh=m.ifGreater(hl,m.f(0),m.ifGreater(q,m.f(0),hh,m.f(0)),m.f(0));
			V spec=m.add(m.v3(1,1,1),m.mul(m.sub(base,m.v3(1,1,1)),mt));
			c=m.add(c,m.mul(m.mul(spec,lc),hh));
		}
		V rim=st.out("toonRim");
		if(rim!=null){
			V edge=m.smoothstep(m.f(0.62f),m.f(0.68f),m.sub(m.f(1),m.max(m.dot(n,v),m.f(0))));
			c=m.add(c,m.mul(base,m.mul(rim,edge)));
		}
		if(pigment!=null)c=pigmented(m,c,pigment);
		return c;
	}

	// ================================================================== the particles

	/**
	 * The 3D particles' material (PARTICLE-3D-SPEC-ja.md §6.2, Shading3DWgsl's fsParticle): unlit, premultiplied - the
	 * picture's cell times each particle's colour (uv1 = r, g; uv2 = b, a). Normal ones cover by their alpha; added ones
	 * (AddMode 1) cover only 0.6 of theirs, so that many on one place come to at most 1/0.6 of their colour (added outright -
	 * opacity 0 - hundreds on one spot summed far past white in the app's HDR picture, untone-mapped: 必殺's explosion turned
	 * the card window white for seconds on Vision Pro, 2026-12-06; a browser's canvas stops at white).
	 */
	private static Mx particle(){
		Mx m=new Mx("Particle");
		V tex=m.input("asset","BaseTexture",null);
		V add=m.input("float","AddMode","0");
		V uv=m.node("ND_texcoord_vector2","float2","index",V.lit("int","0"));
		V[] rg=m.separate(m.node("ND_texcoord_vector2","float2","index",V.lit("int","1")));
		V[] ba=m.separate(m.node("ND_texcoord_vector2","float2","index",V.lit("int","2")));
		V[] t=m.texture(tex,uv);
		V a=m.mul(t[1],ba[1]);
		V own=m.vec3(rg[0],rg[1],ba[0]);
		V col=m.mul(m.mul(t[0],own),a);
		V op=m.mul(a,m.sub(m.f(1),m.mul(add,m.f(0.4f))));
		m.surface=m.node("ND_realitykit_unlit_surfaceshader","token","color",m.colour(col),"opacity",op,
			"applyPostProcessToneMap",V.lit("bool","0"),"hasPremultipliedAlpha",V.lit("bool","1"));
		return m;
	}

	// ================================================================== a picture for each eye

	/**
	 * The materials of a draw whose material has a right eye's texture (Material.rightTexture: a spatial photo, VR-SPEC-ja.md
	 * §9) and no shader: unlit or lit by RealityKit's light, opaque or see-through ("…Blend"). Each eye its own picture -
	 * RealityKit's camera index switch (the left eye and a flat view BaseTexture, the right eye RightTexture), else as the
	 * standard material: BaseColor times the picture, Emissive, the fog.
	 */
	static final String[] STEREO={"Stereo","StereoBlend","StereoLit","StereoLitBlend"};

	private static Mx stereo(String name){
		Mx m=new Mx(name);
		boolean lit=name.contains("Lit"),blend=name.endsWith("Blend");
		V uv=m.add(m.texcoord(),m.input("float2","UvOffset","(0, 0)"));
		V left=m.node("ND_image_color4","color4f","file",m.input("asset","BaseTexture",null),"texcoord",uv);
		V right=m.node("ND_image_color4","color4f","file",m.input("asset","RightTexture",null),"texcoord",uv);
		V both=m.node("ND_realitykit_geometry_switch_cameraindex_color4","color4f","mono",left,"left",left,"right",right);
		V[] p=m.nodeOuts("ND_separate4_color4",new String[]{"outr","float","outg","float","outb","float","outa","float"},"in",both);
		V base=m.mul(m.vec3(p[0],p[1],p[2]),m.input("float3","BaseColor","(1, 1, 1)"));
		V em=m.input("float3","Emissive","(0, 0, 0)");
		V fog=m.input("float","Fog","0"),fogColour=m.input("float3","FogColour","(0, 0, 0)");
		V cutoff=m.input("float","Cutoff","0");
		V opacity=null,threshold=null;
		if(blend){
			opacity=m.mul(p[3],m.input("float","Opacity","1"));
			threshold=m.ifGreater(cutoff,m.f(0),cutoff,m.f(0.001f));
		}
		if(lit){
			V keepLit=m.sub(m.f(1),fog);
			m.surface=m.node("ND_realitykit_pbr_surfaceshader","token","baseColor",m.colour(m.mul(base,keepLit)),
				"emissiveColor",m.colour(m.add(m.mul(em,keepLit),m.mul(fogColour,fog))),
				"metallic",m.input("float","Metallic","0"),"roughness",m.input("float","Roughness","0.5"),
				"opacity",opacity,"opacityThreshold",threshold);
		}else{
			m.surface=m.unlit(m.colour(m.mix(m.add(base,em),fogColour,fog)),opacity,threshold,false);
		}
		return m;
	}
}
