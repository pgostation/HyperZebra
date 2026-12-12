import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A shader as a small graph of nodes (SHADER-SPEC-ja.md §2, H1): what it reads (§2.1 inputs, its parameters, constants), the
 * arithmetic between them (§2.2, the MaterialX standard nodes' subset: each node has a MaterialX one in ShaderMaterialX3D),
 * and which values of the surface it sets (§2.3 outputs). The light is not in the graph: the shader chooses one of the fixed
 * ways ({@link #lighting}, §3). Written as text (ShaderText3D); evaluated in Java (ShaderEval3D) and turned into WGSL and GLSL
 * (ShaderCode3D) from the same nodes, so the software renderer, wgpu, the browser and VR draw the same.
 * <p>
 * Values are a float, a vec2 or a vec3 ({@link Node#size} 1-3); a colour is a vec3, linear. The nodes are in the order they
 * were made, every one's inputs before it.
 */
final class ShaderGraph3D {
	static final int PBR=0,UNLIT=1,TOON=2,ADD=3;
	static final String[] LIGHTINGS={"pbr","unlit","toon","add"};
	/** Parameters a shader may declare: numbers (the uniform's D.v[16..18], four a vec4) and one colour (D.v[19]) */
	static final int MAX_NUMBERS=12,MAX_COLOURS=1;

	enum Op {
		CONST,INPUT,PARAM,
		ADD,SUB,MUL,DIV,NEG,MIN,MAX,ABS,FLOOR,FRACT,MOD,POW,SQRT,SIN,COS,TAN,ATAN2,EXP,SIGN,
		CLAMP,MIX,SMOOTHSTEP,STEP,IFGREATER,DOT,LENGTH,NORMALIZE,CROSS,COMPONENT,VEC2,VEC3,
		HSVADJUST,TEXTURE,TEXTURE_ALPHA,TRIPLANAR,NOISE2,NOISE3,CELL2,CELL3,FRACTAL3
	}

	/** A node: its operation, the nodes it reads (indices), the size of its value */
	static final class Node {
		final Op op;
		final int[] in;
		final int size;
		/** CONST: the value (size floats) */
		final float[] value;
		/** INPUT: the input (an index of INPUTS); PARAM: the parameter; COMPONENT: which (0-2); TEXTURE, TEXTURE_ALPHA,
		 *  TRIPLANAR: the material's texture (TEXTURES); FRACTAL3: octaves */
		final int slot;
		Node(Op op,int[] in,int size,float[] value,int slot){ this.op=op; this.in=in; this.size=size; this.value=value; this.slot=slot; }
	}

	/** An input (§2.1): its name, size, where it is in ShaderEval3D's input floats, and whether the vertex stage (offset) has it */
	static final class Input {
		final String name; final int size,at; final boolean vertex;
		Input(String name,int size,int at,boolean vertex){ this.name=name; this.size=size; this.at=at; this.vertex=vertex; }
	}
	/**
	 * The inputs. baseColor … normal are the material's values as drawn so far (its factors times its textures; normal in the
	 * tangent space: the normal map's, else 0,0,1): reading one an assignment has set gives the set value instead. uv has the
	 * material's texture offset in; uv2 is uv (a mesh has one set); worldNormal is the shading normal (facing the eye, the normal
	 * map in), viewNormal it seen from the camera (x right, y up, z toward the eye); vertexColor is white (meshes keep none).
	 * lightDirection … ambientLight are the key light's (SHADER-SPEC-ja.md §13, Shading3D.keyLight): toward it, what of it
	 * reaches the point (linear), how lit the point is by it (its shadow: 0 in it … 1), and the ambient light there.
	 */
	static final Input[] INPUTS={
		new Input("uv",2,0,true),new Input("uv2",2,0,true),new Input("position",3,2,true),new Input("worldPosition",3,5,true),
		new Input("objectNormal",3,8,true),new Input("worldNormal",3,11,true),new Input("viewDirection",3,14,false),
		new Input("viewNormal",3,17,false),new Input("vertexColor",3,20,true),new Input("time",1,23,true),
		new Input("baseColor",3,24,false),new Input("alpha",1,27,false),new Input("metallic",1,28,false),new Input("roughness",1,29,false),
		new Input("emissive",3,30,false),new Input("occlusion",1,33,false),new Input("normal",3,34,false),new Input("materialColor",3,37,true),
		new Input("lightDirection",3,40,false),new Input("lightColor",3,43,false),new Input("lightShadow",1,46,false),new Input("ambientLight",3,47,false)};
	static final int INPUT_FLOATS=50;
	static final int IN_UV=0,IN_POSITION=2,IN_WORLD_POSITION=3,IN_OBJECT_NORMAL=4,IN_WORLD_NORMAL=5,IN_VIEW=6,IN_VIEW_NORMAL=7,
		IN_VERTEX_COLOR=8,IN_TIME=9,IN_BASE=10,IN_ALPHA=11,IN_METALLIC=12,IN_ROUGHNESS=13,IN_EMISSIVE=14,IN_OCCLUSION=15,IN_NORMAL=16,IN_MATERIAL_COLOR=17,
		IN_LIGHT_DIRECTION=18,IN_LIGHT_COLOR=19,IN_LIGHT_SHADOW=20,IN_AMBIENT_LIGHT=21;

	/** An output (§2.3): what it sets, its size, whether it is worked out per vertex */
	static final class Output {
		final String name; final int size; final boolean vertex;
		Output(String name,int size,boolean vertex){ this.name=name; this.size=size; this.vertex=vertex; }
	}
	/**
	 * The outputs. offset moves the vertex in the world (metres; the hit tests keep the shape as it was). keep below 0.5 leaves
	 * the point out (a hole). The toon* outputs and shadowColor are the toon light's (§3): its steps, the softness of a step's
	 * edge, the highlight's size, the rim light round the outline, the colour of the side away from the light. pigment darkens
	 * the lit colour where the paint lies thicker (the watercolour's): c - (c' - c'²)·pigment, c' = c held to 0..1.
	 */
	static final Output[] OUTPUTS={
		new Output("baseColor",3,false),new Output("alpha",1,false),new Output("metallic",1,false),new Output("roughness",1,false),
		new Output("emissive",3,false),new Output("normal",3,false),new Output("occlusion",1,false),new Output("offset",3,true),
		new Output("keep",1,false),new Output("toonBands",1,false),new Output("toonSoftness",1,false),new Output("toonHighlight",1,false),
		new Output("toonRim",1,false),new Output("shadowColor",3,false),new Output("pigment",1,false)};

	/** The material's textures a graph may read, as the renderers bind them (Shading3DWgsl group 2) */
	static final String[] TEXTURES={"baseTexture","metallicRoughnessTexture","normalTexture","occlusionTexture","emissiveTexture"};
	/** Those that hold colours (sRGB: read as linear); the others hold numbers as they are */
	static boolean colourTexture(int slot){ return slot==0||slot==4; }

	/** A parameter the shader declares (§5): a number with its range and step, or a colour (sRGB) */
	static final class Param {
		final String name;
		final boolean colour;
		final float def,min,max,step;
		final int rgb;
		/** its place among the numbers, or among the colours */
		final int index;
		Param(String name,boolean colour,float def,float min,float max,float step,int rgb,int index){
			this.name=name; this.colour=colour; this.def=def; this.min=min; this.max=max; this.step=step; this.rgb=rgb; this.index=index;
		}
	}

	final String id;
	final int version;
	final int lighting;
	/** drawn see-through (after the opaque, farthest first, depth not written): over what is there, or added (lighting add) */
	final boolean seeThrough;
	final List<Node> nodes;
	/** output name → its node */
	final Map<String,Integer> outputs;
	final List<Param> params;
	/** the text it was made from (ShaderText3D) */
	final String text;

	ShaderGraph3D(String id,int version,int lighting,boolean seeThrough,List<Node> nodes,Map<String,Integer> outputs,List<Param> params,String text){
		this.id=id; this.version=version; this.lighting=lighting; this.seeThrough=seeThrough||lighting==ADD;
		this.nodes=Collections.unmodifiableList(new ArrayList<>(nodes));
		this.outputs=Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
		this.params=Collections.unmodifiableList(new ArrayList<>(params));
		this.text=text;
	}

	static int input(String name){
		for(int i=0;i<INPUTS.length;i++)if(INPUTS[i].name.equalsIgnoreCase(name))return i;
		return -1;
	}
	static int output(String name){
		for(int i=0;i<OUTPUTS.length;i++)if(OUTPUTS[i].name.equalsIgnoreCase(name))return i;
		return -1;
	}
	static int texture(String name){
		for(int i=0;i<TEXTURES.length;i++)if(TEXTURES[i].equalsIgnoreCase(name))return i;
		return -1;
	}
	static int lighting(String name){
		for(int i=0;i<LIGHTINGS.length;i++)if(LIGHTINGS[i].equalsIgnoreCase(name))return i;
		return -1;
	}

	boolean writes(String output){ return outputs.containsKey(OUTPUTS[output(output)].name); }
	Integer outputNode(String name){ return outputs.get(name); }

	/** The numbers' parameters in order, and the colour's (null: none) */
	List<Param> numbers(){
		List<Param> l=new ArrayList<>();
		for(Param p:params)if(!p.colour)l.add(p);
		return l;
	}
	Param colour(){
		for(Param p:params)if(p.colour)return p;
		return null;
	}
	Param param(String name){
		for(Param p:params)if(p.name.equalsIgnoreCase(name))return p;
		return null;
	}

	/** The nodes the vertex stage (offset) or the surface (every other output) works out, in order */
	int[] order(boolean vertex){
		boolean[] need=new boolean[nodes.size()];
		for(Map.Entry<String,Integer> e:outputs.entrySet())
			if(OUTPUTS[output(e.getKey())].vertex==vertex)mark(e.getValue(),need);
		int n=0;
		for(boolean b:need)if(b)n++;
		int[] o=new int[n];
		for(int i=0,k=0;i<need.length;i++)if(need[i])o[k++]=i;
		return o;
	}
	private void mark(int i,boolean[] need){
		if(need[i])return;
		need[i]=true;
		for(int j:nodes.get(i).in)mark(j,need);
	}

	/** It moves by itself: an output reads the time (a frame is due every tick) */
	boolean moving(){
		for(boolean vertex:new boolean[]{false,true})
			for(int i:order(vertex)){ Node n=nodes.get(i); if(n.op==Op.INPUT&&n.slot==IN_TIME)return true; }
		return false;
	}
	/** Its surface reads the key light (lightDirection … ambientLight, §13): the renderers work them out only for such a one */
	boolean readsLight(){
		for(int i:order(false)){ Node n=nodes.get(i); if(n.op==Op.INPUT&&n.slot>=IN_LIGHT_DIRECTION&&n.slot<=IN_AMBIENT_LIGHT)return true; }
		return false;
	}
	/** It draws every surface as the standard material is drawn now: nothing see-through, no holes, no moving vertices (a
	 *  stack's default shader may only be one of these) */
	boolean plain(){
		return !seeThrough&&!outputs.containsKey("keep")&&!outputs.containsKey("offset")&&!outputs.containsKey("alpha");
	}
	/** It sets the normal (tangent space): the mesh's tangents are needed */
	boolean needsTangents(){ return outputs.containsKey("normal"); }

	@Override public String toString(){ return id+"@"+version; }

	// ================================================================== the graph as JSON (saved beside the text, §6 S7)

	/**
	 * The graph as JSON: what a stack keeps beside the shader's text, so a HyperZebra whose text reader would take the text
	 * otherwise (or not at all) still draws the same. The nodes by their operation's name (Op, the MaterialX nodes'
	 * subset), what each reads, its size and its own value: a constant's numbers, an input's, parameter's or texture's name,
	 * a component's index, the octaves.
	 */
	String json(){
		Map<String,Object> m=new LinkedHashMap<>();
		m.put("graph",1.0);
		m.put("name",id);
		m.put("version",(double)version);
		m.put("lighting",LIGHTINGS[lighting]);
		m.put("seeThrough",seeThrough);
		List<Object> ps=new ArrayList<>();
		for(Param p:params){
			Map<String,Object> o=new LinkedHashMap<>();
			o.put("name",p.name);
			if(p.colour)o.put("color",String.format("#%06X",p.rgb&0xffffff));
			else{ o.put("default",num(p.def)); o.put("min",num(p.min)); o.put("max",num(p.max)); o.put("step",num(p.step)); }
			ps.add(o);
		}
		m.put("params",ps);
		List<Object> ns=new ArrayList<>();
		for(Node n:nodes){
			List<Object> o=new ArrayList<>();
			o.add(n.op.name().toLowerCase(Locale.ROOT));
			List<Object> in=new ArrayList<>();
			for(int i:n.in)in.add((double)i);
			o.add(in);
			o.add((double)n.size);
			switch(n.op){
				case CONST:{ List<Object> v=new ArrayList<>(); for(float f:n.value)v.add(num(f)); o.add(v); break; }
				case INPUT: o.add(INPUTS[n.slot].name); break;
				case PARAM: o.add(params.get(n.slot).name); break;
				case TEXTURE: case TEXTURE_ALPHA: case TRIPLANAR: o.add(TEXTURES[n.slot]); break;
				case COMPONENT: case FRACTAL3: o.add((double)n.slot); break;
				default: break;
			}
			ns.add(o);
		}
		m.put("nodes",ns);
		Map<String,Object> outs=new LinkedHashMap<>();
		for(Map.Entry<String,Integer> e:outputs.entrySet())outs.put(e.getKey(),(double)e.getValue());
		m.put("outputs",outs);
		return HzJson.write(m,false);
	}
	private static Double num(float f){ return Double.valueOf(Float.toString(f)); }

	/** A graph back from {@link #json} (its text: the one saved with it, kept to be edited); an error for anything it is not */
	static ShaderGraph3D fromJson(String json,String text){
		Object root;
		try{ root=HzJson.parse(json); }catch(RuntimeException e){ throw new IllegalArgumentException("the shader's graph is not JSON: "+e.getMessage()); }
		if(!(root instanceof Map<?,?> m))throw new IllegalArgumentException("the shader's graph is not an object");
		String name=str(m.get("name"),"name");
		int version=(int)number(m.get("version"),"version");
		int lighting=lighting(str(m.get("lighting"),"lighting"));
		if(lighting<0)throw new IllegalArgumentException("the shader's graph has no such lighting: "+m.get("lighting"));
		boolean seeThrough=Boolean.TRUE.equals(m.get("seeThrough"));
		List<Param> params=new ArrayList<>();
		int numbers=0,colours=0;
		for(Object o:list(m.get("params"),"params")){
			if(!(o instanceof Map<?,?> p))throw new IllegalArgumentException("a parameter of the shader's graph is not an object");
			String pn=str(p.get("name"),"a parameter's name");
			if(p.get("color") instanceof String c){
				if(colours>=MAX_COLOURS)throw new IllegalArgumentException("the shader's graph has more than "+MAX_COLOURS+" colour");
				int rgb;
				try{ rgb=Integer.parseInt(c.startsWith("#")?c.substring(1):c,16)&0xffffff; }catch(NumberFormatException e){ throw new IllegalArgumentException("a parameter's colour: "+c); }
				params.add(new Param(pn,true,0,0,0,0,rgb,colours++));
			}else{
				if(numbers>=MAX_NUMBERS)throw new IllegalArgumentException("the shader's graph has more than "+MAX_NUMBERS+" numbers");
				params.add(new Param(pn,false,(float)number(p.get("default"),"default"),(float)number(p.get("min"),"min"),(float)number(p.get("max"),"max"),
					(float)number(p.get("step"),"step"),0,numbers++));
			}
		}
		List<Node> nodes=new ArrayList<>();
		for(Object o:list(m.get("nodes"),"nodes")){
			if(!(o instanceof List<?> n)||n.size()<3)throw new IllegalArgumentException("a node of the shader's graph is not [op, in, size …]");
			Op op;
			try{ op=Op.valueOf(str(n.get(0),"a node's op").toUpperCase(Locale.ROOT)); }catch(IllegalArgumentException e){ throw new IllegalArgumentException("the shader's graph has a node this version does not know: "+n.get(0)); }
			List<?> inl=list(n.get(1),"a node's inputs");
			int[] in=new int[inl.size()];
			for(int i=0;i<in.length;i++){
				in[i]=(int)number(inl.get(i),"a node's input");
				if(in[i]<0||in[i]>=nodes.size())throw new IllegalArgumentException("a node of the shader's graph reads one not before it");
			}
			int size=(int)number(n.get(2),"a node's size");
			if(size<1||size>3)throw new IllegalArgumentException("a node's size is 1 to 3");
			Object extra=n.size()>3?n.get(3):null;
			float[] value=null;
			int slot=0;
			switch(op){
				case CONST:{
					List<?> v=list(extra,"a constant's value");
					if(v.size()!=size)throw new IllegalArgumentException("a constant's value has "+size+" numbers");
					value=new float[size];
					for(int i=0;i<size;i++)value[i]=(float)number(v.get(i),"a constant's value");
					break;
				}
				case INPUT: slot=input(str(extra,"an input's name")); if(slot<0||INPUTS[slot].size!=size)throw new IllegalArgumentException("no such input: "+extra); break;
				case PARAM:{
					String pn=str(extra,"a parameter's name");
					slot=-1;
					for(int i=0;i<params.size();i++)if(params.get(i).name.equals(pn))slot=i;
					if(slot<0)throw new IllegalArgumentException("the shader's graph reads a parameter it does not declare: "+pn);
					break;
				}
				case TEXTURE: case TEXTURE_ALPHA: case TRIPLANAR: slot=texture(str(extra,"a texture's name")); if(slot<0)throw new IllegalArgumentException("no such texture: "+extra); break;
				case COMPONENT: case FRACTAL3: slot=(int)number(extra,"a node's index"); if(slot<0||slot>8)throw new IllegalArgumentException("a node's index: "+extra); break;
				default: break;
			}
			nodes.add(new Node(op,in,size,value,slot));
		}
		Map<String,Integer> outputs=new LinkedHashMap<>();
		Object om=m.get("outputs");
		if(!(om instanceof Map<?,?> outs))throw new IllegalArgumentException("the shader's graph has no outputs");
		for(Map.Entry<?,?> e:outs.entrySet()){
			int o=output(String.valueOf(e.getKey()));
			if(o<0)throw new IllegalArgumentException("the shader's graph sets an output this version does not know: "+e.getKey());
			int at=(int)number(e.getValue(),"an output's node");
			if(at<0||at>=nodes.size()||nodes.get(at).size!=OUTPUTS[o].size)throw new IllegalArgumentException("the output "+e.getKey()+" of the shader's graph");
			outputs.put(OUTPUTS[o].name,at);
		}
		ShaderGraph3D g=new ShaderGraph3D(name,Math.max(1,version),lighting,seeThrough,nodes,outputs,params,text);
		g.check();
		return g;
	}

	/**
	 * Whether every node reads values of the sizes it takes (as ShaderText3D makes them: a float spread to a vector by a node of
	 * its own), and the vertex stage (offset) only what a vertex has - else the GPU code made from it would not compile, and
	 * no shader would draw. An error saying what is wrong.
	 */
	void check(){
		for(int i=0;i<nodes.size();i++){
			Node n=nodes.get(i);
			int[] s=new int[n.in.length];
			for(int k=0;k<s.length;k++)s[k]=nodes.get(n.in[k]).size;
			boolean ok=switch(n.op){
				case CONST -> s.length==0&&n.value!=null&&n.value.length==n.size;
				case INPUT, PARAM -> s.length==0;
				case ADD, SUB, MUL, DIV, MIN, MAX, MOD, POW, ATAN2 -> s.length==2&&s[0]==n.size&&s[1]==n.size;
				case NEG, ABS, FLOOR, FRACT, SQRT, SIN, COS, TAN, EXP, SIGN, NORMALIZE -> s.length==1&&s[0]==n.size;
				case CLAMP, SMOOTHSTEP -> s.length==3&&s[0]==n.size&&s[1]==n.size&&s[2]==n.size;
				case MIX -> s.length==3&&s[0]==n.size&&s[1]==n.size&&(s[2]==1||s[2]==n.size);
				case STEP -> s.length==2&&s[0]==n.size&&s[1]==n.size;
				case IFGREATER -> s.length==4&&s[0]==1&&s[1]==1&&s[2]==n.size&&s[3]==n.size;
				case DOT -> s.length==2&&s[0]==s[1]&&n.size==1;
				case LENGTH -> s.length==1&&n.size==1;
				case CROSS, HSVADJUST -> s.length==2&&s[0]==3&&s[1]==3&&n.size==3;
				case COMPONENT -> s.length==1&&n.size==1&&n.slot<s[0];
				case VEC2 -> s.length==2&&s[0]==1&&s[1]==1&&n.size==2;
				case VEC3 -> s.length==3&&s[0]==1&&s[1]==1&&s[2]==1&&n.size==3;
				case TEXTURE -> s.length==1&&s[0]==2&&n.size==3;
				case TEXTURE_ALPHA -> s.length==1&&s[0]==2&&n.size==1;
				case TRIPLANAR -> s.length==1&&s[0]==1&&n.size==3;
				case NOISE2, CELL2 -> s.length==1&&s[0]==2&&n.size==1;
				case NOISE3, CELL3 -> s.length==1&&s[0]==3&&n.size==1;
				case FRACTAL3 -> s.length==1&&s[0]==3&&n.size==1&&n.slot>=1&&n.slot<=8;
			};
			if(!ok)throw new IllegalArgumentException("node "+i+" of the shader's graph ("+n.op.name().toLowerCase(Locale.ROOT)+") reads values of the wrong sizes");
		}
		for(int i:order(true)){
			Node n=nodes.get(i);
			if(n.op==Op.TEXTURE||n.op==Op.TEXTURE_ALPHA||n.op==Op.TRIPLANAR)throw new IllegalArgumentException("offset cannot read a texture");
			if(n.op==Op.INPUT&&!INPUTS[n.slot].vertex)
				throw new IllegalArgumentException("offset cannot read "+INPUTS[n.slot].name+" (a vertex has only uv, position, worldPosition, objectNormal, worldNormal, vertexColor, time, materialColor)");
		}
	}
	private static String str(Object o,String what){
		if(o instanceof String t)return t;
		throw new IllegalArgumentException("the shader's graph: "+what+" is not text");
	}
	private static double number(Object o,String what){
		if(o instanceof Number n&&Double.isFinite(n.doubleValue()))return n.doubleValue();
		throw new IllegalArgumentException("the shader's graph: "+what+" is not a number");
	}
	private static List<?> list(Object o,String what){
		if(o instanceof List<?> l)return l;
		throw new IllegalArgumentException("the shader's graph: "+what+" is not a list");
	}

	/** A name as the outputs and inputs spell it (case as declared) */
	static String canonical(String name){
		int o=output(name);
		if(o>=0)return OUTPUTS[o].name;
		int i=input(name);
		if(i>=0)return INPUTS[i].name;
		return name.toLowerCase(Locale.ROOT);
	}
}
