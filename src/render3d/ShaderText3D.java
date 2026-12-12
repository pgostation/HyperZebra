import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A shader written as text (SHADER-SPEC-ja.md §5.3) made into a graph (ShaderGraph3D). One statement a line, "--" starts a
 * comment, names are not case sensitive:
 * <pre>
 * shader3D "pulse"
 *   lighting pbr                               -- pbr (the default), unlit, toon or add
 *   seeThrough                                 -- drawn see-through (add is always)
 *   param glow color 255,80,40                 -- a colour (sRGB 0-255)
 *   param speed number 0..10 step 0.1 default 2
 *   k = 0.5 + 0.5 * sin(time * speed)          -- a name of its own: a value used below
 *   emissive = glow * k                        -- an output (§2.3)
 * end shader3D
 * </pre>
 * Expressions: numbers, names (inputs §2.1, parameters, names set above, pi), + - * / and brackets, .x .y .z (.r .g .b, and
 * two or three of them: .xz) and the functions of §2.2. A float meets a vector component by component. Reading an output
 * before it is set gives the material's value (baseColor, alpha, metallic, roughness, emissive, occlusion, normal).
 */
final class ShaderText3D {
	private ShaderText3D(){}

	/** The functions an expression may call (the MCP's list_shaders3d tells them) */
	static String[] functions(){ return Parser.FUNCTIONS.clone(); }

	/** What is wrong with a shader's text, and on which line (1 is the first) */
	static final class Error extends IllegalArgumentException {
		final int line;
		/** what is wrong, without the line */
		final String detail;
		Error(int line,String message){ super("line "+line+": "+message); this.line=line; this.detail=message; }
	}

	static ShaderGraph3D parse(String text){ return new Parser(text).run(); }

	/** One thing lint found: on which line (1 is the first), what, and whether the shader still works (a warning) */
	static final class Problem {
		final int line; final String message; final boolean warning;
		Problem(int line,String message,boolean warning){ this.line=line; this.message=message; this.warning=warning; }
		@Override public String toString(){ return (warning?"warning":"error")+" line "+line+": "+message; }
	}
	/**
	 * What is wrong with a shader's text without drawing it (SHADER-SPEC-ja.md §5.3, the shader editor's and MCP's lint): the
	 * error that stops it (the first; there is no graph then), else the warnings - a parameter or a name set but never read
	 * (the author meant to use it), a shader that sets no output (it draws as the standard one).
	 */
	static List<Problem> lint(String text){
		List<Problem> out=new ArrayList<>();
		Parser p=new Parser(text);
		try{ p.run(); }
		catch(Error e){ out.add(new Problem(e.line,e.detail,false)); return out; }
		for(Map.Entry<String,Integer> e:p.paramLines.entrySet())
			// (a number called outline is read by its name: the model's outline, ONode3D.toonOutline - SHADER-SPEC-ja.md §13.2)
			if(!p.paramNodes.containsKey(e.getKey())&&!e.getKey().equals("outline"))out.add(new Problem(e.getValue(),"the parameter "+p.spelt.get(e.getKey())+" is never used",true));
		for(Map.Entry<String,Integer> e:p.localLines.entrySet())
			if(!p.read.contains(e.getKey()))out.add(new Problem(e.getValue(),p.spelt.get(e.getKey())+" is set but never used",true));
		if(p.outputs.isEmpty())out.add(new Problem(1,"the shader sets no output (baseColor, emissive, …): it draws as the standard one",true));
		out.sort((a,b)->Integer.compare(a.line,b.line));
		return out;
	}

	private static final class Parser {
		final String text;
		final List<ShaderGraph3D.Node> nodes=new ArrayList<>();
		final Map<String,Integer> names=new HashMap<>();      // lower-case name → node (locals and set outputs)
		final Map<String,Integer> outputs=new LinkedHashMap<>();
		final List<ShaderGraph3D.Param> params=new ArrayList<>();
		final Map<String,Integer> consts=new HashMap<>(),inputs=new HashMap<>(),paramNodes=new HashMap<>();
		int lighting=ShaderGraph3D.PBR,version=1,line;
		/** the line that set offset last (where a vertex stage's error is told) */
		int offsetLine;
		/** for lint: where each parameter and each name of its own was set, which names were read, as they were spelt */
		final Map<String,Integer> paramLines=new LinkedHashMap<>(),localLines=new LinkedHashMap<>();
		final java.util.Set<String> read=new java.util.HashSet<>();
		final Map<String,String> spelt=new HashMap<>();
		boolean seeThrough;
		String id;
		// the line being read
		List<String> toks;
		int at;

		Parser(String text){ this.text=text; }

		ShaderGraph3D run(){
			String[] lines=text.split("\r\n|\r|\n",-1);
			boolean ended=false;
			for(int i=0;i<lines.length;i++){
				line=i+1;
				String s=strip(lines[i]);
				if(s.isEmpty())continue;
				if(ended)throw err("nothing may come after end shader3D");
				toks=tokens(s);
				at=0;
				String first=toks.get(0).toLowerCase(Locale.ROOT);
				if(id==null){
					if(!first.equals("shader3d")||toks.size()!=2||!toks.get(1).startsWith("\""))throw err("a shader starts with shader3D \"its name\"");
					id=toks.get(1).substring(1,toks.get(1).length()-1).trim();
					if(id.isEmpty())throw err("the shader needs a name");
					continue;
				}
				switch(first){
					case "end":
						if(toks.size()!=2||!toks.get(1).equalsIgnoreCase("shader3d"))throw err("end shader3D");
						ended=true;
						continue;
					case "version":
						if(toks.size()!=2)throw err("version <a whole number>");
						try{ version=Integer.parseInt(toks.get(1)); }catch(NumberFormatException e){ throw err("version <a whole number>"); }
						if(version<1)throw err("version starts at 1");
						continue;
					case "lighting":
						if(toks.size()!=2||ShaderGraph3D.lighting(toks.get(1))<0)throw err("lighting is one of: pbr, unlit, toon, add");
						lighting=ShaderGraph3D.lighting(toks.get(1));
						continue;
					case "seethrough":
						if(toks.size()!=1)throw err("seeThrough stands alone");
						seeThrough=true;
						continue;
					case "param":
						param();
						continue;
				}
				assignment();
			}
			if(id==null){ line=1; throw err("a shader starts with shader3D \"its name\""); }
			if(!ended){ line=lines.length; throw err("the shader ends with end shader3D"); }
			if(lighting==ShaderGraph3D.TOON){ // (the toon light's values the shader leaves: as the toon shader's own defaults, no highlight or rim)
				float sh0=Shading3D.SRGB_TO_LINEAR[0x7C],sh1=Shading3D.SRGB_TO_LINEAR[0x86],sh2=Shading3D.SRGB_TO_LINEAR[0xA8];
				outputs.putIfAbsent("toonBands",constant(new float[]{3}));
				outputs.putIfAbsent("toonSoftness",constant(new float[]{0.08f}));
				outputs.putIfAbsent("toonHighlight",constant(new float[]{0}));
				outputs.putIfAbsent("toonRim",constant(new float[]{0}));
				outputs.putIfAbsent("shadowColor",constant(new float[]{sh0,sh1,sh2}));
			}
			ShaderGraph3D g=new ShaderGraph3D(id,version,lighting,seeThrough,nodes,outputs,params,text);
			checkStages(g);
			return g;
		}

		/** The vertex stage (offset) may read only what a vertex has: no textures, nothing of the surface as drawn (and every
		 *  node the sizes it takes: ShaderGraph3D.check) - said on the line that sets offset */
		void checkStages(ShaderGraph3D g){
			try{ g.check(); }
			catch(IllegalArgumentException e){ throw new Error(offsetLine>0?offsetLine:1,e.getMessage()); }
		}

		Error err(String message){ return new Error(line,message); }

		static String strip(String s){
			boolean inString=false;
			for(int i=0;i<s.length();i++){
				char c=s.charAt(i);
				if(c=='"')inString=!inString;
				else if(!inString&&c=='-'&&i+1<s.length()&&s.charAt(i+1)=='-')return s.substring(0,i).trim();
			}
			return s.trim();
		}

		List<String> tokens(String s){
			List<String> t=new ArrayList<>();
			int i=0,n=s.length();
			while(i<n){
				char c=s.charAt(i);
				if(Character.isWhitespace(c)){ i++; continue; }
				if(c=='"'){
					int e=s.indexOf('"',i+1);
					if(e<0)throw err("a quote is not closed");
					t.add(s.substring(i,e+1)); i=e+1; continue;
				}
				if(Character.isDigit(c)||c=='.'&&i+1<n&&Character.isDigit(s.charAt(i+1))&&(t.isEmpty()||!isValue(t.get(t.size()-1)))){
					int j=i;
					while(j<n&&(Character.isDigit(s.charAt(j))||s.charAt(j)=='.'&&!(j+1<n&&s.charAt(j+1)=='.')&&!(j>i&&s.charAt(j-1)=='.')))j++;
					if(j<n&&(s.charAt(j)=='e'||s.charAt(j)=='E')){
						int k=j+1;
						if(k<n&&(s.charAt(k)=='-'||s.charAt(k)=='+'))k++;
						if(k<n&&Character.isDigit(s.charAt(k))){ j=k; while(j<n&&Character.isDigit(s.charAt(j)))j++; }
					}
					t.add(s.substring(i,j)); i=j; continue;
				}
				if(Character.isLetter(c)||c=='_'){
					int j=i;
					while(j<n&&(Character.isLetterOrDigit(s.charAt(j))||s.charAt(j)=='_'))j++;
					t.add(s.substring(i,j)); i=j; continue;
				}
				if(c=='.'&&i+1<n&&s.charAt(i+1)=='.'){ t.add(".."); i+=2; continue; }
				if("+-*/(),.=".indexOf(c)>=0){ t.add(String.valueOf(c)); i++; continue; }
				throw err("what is "+c+"?");
			}
			return t;
		}
		static boolean isValue(String t){ return Character.isLetterOrDigit(t.charAt(0))||t.equals(")"); }

		// ================================================================== statements

		/** param NAME number MIN..MAX [step S] [default D]   or   param NAME color R,G,B */
		void param(){
			if(toks.size()<3)throw err("param <name> number <min>..<max> [step <s>] [default <v>], or param <name> color <r>,<g>,<b>");
			String name=toks.get(1);
			if(!Character.isLetter(name.charAt(0)))throw err(name+" is not a name");
			String key=name.toLowerCase(Locale.ROOT);
			if(ShaderGraph3D.input(name)>=0||ShaderGraph3D.output(name)>=0||ShaderGraph3D.texture(name)>=0||key.equals("pi")||function(key))
				throw err(name+" is a word of the shader language; call the parameter something else");
			for(ShaderGraph3D.Param p:params)if(p.name.equalsIgnoreCase(name))throw err("there is already a parameter "+name);
			paramLines.put(key,line); spelt.put(key,name);
			String kind=toks.get(2).toLowerCase(Locale.ROOT);
			if(kind.equals("color")||kind.equals("colour")){
				int colours=0;
				for(ShaderGraph3D.Param p:params)if(p.colour)colours++;
				if(colours>=ShaderGraph3D.MAX_COLOURS)throw err("a shader has one colour parameter for now");
				at=3;
				int[] rgb=new int[3];
				for(int k=0;k<3;k++){
					if(k>0)expect(",");
					float v=signedNumber();
					if(v<0||v>255||v!=Math.floor(v))throw err("a colour is three whole numbers 0-255: r,g,b");
					rgb[k]=(int)v;
				}
				if(at!=toks.size())throw err("param "+name+" color <r>,<g>,<b>");
				params.add(new ShaderGraph3D.Param(name,true,0,0,0,0,rgb[0]<<16|rgb[1]<<8|rgb[2],colours));
				return;
			}
			if(!kind.equals("number"))throw err("a parameter is a number or a color");
			int numbers=0;
			for(ShaderGraph3D.Param p:params)if(!p.colour)numbers++;
			if(numbers>=ShaderGraph3D.MAX_NUMBERS)throw err("a shader has at most "+ShaderGraph3D.MAX_NUMBERS+" number parameters");
			at=3;
			float min=signedNumber();
			expect("..");
			float max=signedNumber();
			if(!(max>min))throw err("the range goes from the smaller to the larger: "+min+".."+max);
			float step=0,def=min;
			boolean hasDefault=false;
			while(at<toks.size()){
				String w=toks.get(at++).toLowerCase(Locale.ROOT);
				if(w.equals("step")){ step=signedNumber(); if(!(step>0))throw err("step is above 0"); }
				else if(w.equals("default")){ def=signedNumber(); hasDefault=true; }
				else throw err("after the range: step <s> or default <v>");
			}
			if(hasDefault&&(def<min||def>max))throw err("the default "+def+" is outside "+min+".."+max);
			if(step==0)step=niceStep(max-min);
			params.add(new ShaderGraph3D.Param(name,false,def,min,max,step,0,numbers));
		}
		static float niceStep(float span){
			float s=(float)Math.pow(10,Math.floor(Math.log10(span/50)));
			return s>0&&Float.isFinite(s)?s:0.01f;
		}
		float signedNumber(){
			boolean neg=false;
			if(at<toks.size()&&toks.get(at).equals("-")){ neg=true; at++; }
			if(at>=toks.size())throw err("a number is missing");
			String t=toks.get(at++);
			try{ float v=Float.parseFloat(t); if(!Float.isFinite(v))throw new NumberFormatException(); return neg?-v:v; }
			catch(NumberFormatException e){ throw err(t+" is not a number"); }
		}
		void expect(String t){
			if(at>=toks.size()||!toks.get(at).equals(t))throw err("expected "+t+(at<toks.size()?" before "+toks.get(at):" at the end"));
			at++;
		}

		/** NAME = EXPRESSION: an output, or a name of the shader's own */
		void assignment(){
			if(toks.size()<3||!toks.get(1).equals("="))throw err("a line is name = expression (or lighting, seeThrough, param, end shader3D)");
			String name=toks.get(0);
			if(!Character.isLetter(name.charAt(0)))throw err(name+" is not a name");
			String key=name.toLowerCase(Locale.ROOT);
			at=2;
			int v=expr();
			if(at!=toks.size())throw err("what is "+toks.get(at)+" doing here?");
			int o=ShaderGraph3D.output(name);
			if(o>=0){
				ShaderGraph3D.Output out=ShaderGraph3D.OUTPUTS[o];
				v=fit(v,out.size,out.name);
				if(out.vertex)offsetLine=line;
				outputs.put(out.name,v);
				names.put(key,v);
				return;
			}
			if(ShaderGraph3D.input(name)>=0)throw err(name+" is an input: it cannot be changed (give the value another name)");
			for(ShaderGraph3D.Param p:params)if(p.name.equalsIgnoreCase(name))throw err(name+" is a parameter: it cannot be changed (give the value another name)");
			if(ShaderGraph3D.texture(name)>=0||key.equals("pi")||function(key))throw err(name+" is a word of the shader language");
			names.put(key,v);
			if(!localLines.containsKey(key)||read.contains(key)){ localLines.put(key,line); read.remove(key); } // (set again after a read: the new value must be read too)
			spelt.put(key,name);
		}

		/** A value as an output takes it: a float spread over a vector */
		int fit(int v,int size,String what){
			int s=nodes.get(v).size;
			if(s==size)return v;
			if(s==1&&size>1)return size==2?node(ShaderGraph3D.Op.VEC2,2,v,v):node(ShaderGraph3D.Op.VEC3,3,v,v,v);
			throw err(what+" takes "+sizeName(size)+", not "+sizeName(s));
		}
		static String sizeName(int s){ return s==1?"a number":s==2?"a vec2":"a vec3 (a colour or a direction)"; }

		// ================================================================== expressions

		int expr(){
			int a=term();
			while(at<toks.size()&&(toks.get(at).equals("+")||toks.get(at).equals("-"))){
				String op=toks.get(at++);
				int b=term();
				a=arith(op.equals("+")?ShaderGraph3D.Op.ADD:ShaderGraph3D.Op.SUB,a,b,op);
			}
			return a;
		}
		int term(){
			int a=unary();
			while(at<toks.size()&&(toks.get(at).equals("*")||toks.get(at).equals("/"))){
				String op=toks.get(at++);
				int b=unary();
				a=arith(op.equals("*")?ShaderGraph3D.Op.MUL:ShaderGraph3D.Op.DIV,a,b,op);
			}
			return a;
		}
		int unary(){
			if(at<toks.size()&&toks.get(at).equals("-")){
				at++;
				int a=unary();
				ShaderGraph3D.Node n=nodes.get(a);
				if(n.op==ShaderGraph3D.Op.CONST){ float[] v=n.value.clone(); for(int i=0;i<v.length;i++)v[i]=-v[i]; return constant(v); }
				return node(ShaderGraph3D.Op.NEG,n.size,a);
			}
			if(at<toks.size()&&toks.get(at).equals("+")){ at++; return unary(); }
			return postfix();
		}
		int postfix(){
			int a=primary();
			while(at<toks.size()&&toks.get(at).equals(".")){
				at++;
				if(at>=toks.size())throw err("a component (x, y, z) is missing after the dot");
				String c=toks.get(at++).toLowerCase(Locale.ROOT);
				int size=nodes.get(a).size;
				if(c.length()<1||c.length()>3)throw err("."+c+": one to three of x, y, z (or r, g, b)");
				int[] comps=new int[c.length()];
				for(int i=0;i<c.length();i++){
					int k="xyz".indexOf(c.charAt(i));
					if(k<0)k="rgb".indexOf(c.charAt(i));
					if(k<0)throw err("."+c+": x, y, z (or r, g, b)");
					if(k>=size)throw err("."+c+": "+sizeName(size)+" has no "+c.charAt(i));
					comps[i]=k;
				}
				if(comps.length==1){ a=component(a,comps[0]); continue; }
				int[] parts=new int[comps.length];
				for(int i=0;i<comps.length;i++)parts[i]=component(a,comps[i]);
				a=parts.length==2?node(ShaderGraph3D.Op.VEC2,2,parts):node(ShaderGraph3D.Op.VEC3,3,parts);
			}
			return a;
		}
		int component(int a,int k){
			ShaderGraph3D.Node n=nodes.get(a);
			if(n.size==1)return a;
			if(n.op==ShaderGraph3D.Op.CONST)return constant(new float[]{n.value[k]});
			return add(new ShaderGraph3D.Node(ShaderGraph3D.Op.COMPONENT,new int[]{a},1,null,k));
		}
		int primary(){
			if(at>=toks.size())throw err("a value is missing at the end");
			String t=toks.get(at++);
			if(t.equals("(")){
				int a=expr();
				expect(")");
				return a;
			}
			char c=t.charAt(0);
			if(Character.isDigit(c)||c=='.'){
				try{ return constant(new float[]{Float.parseFloat(t)}); }catch(NumberFormatException e){ throw err(t+" is not a number"); }
			}
			if(!Character.isLetter(c)&&c!='_')throw err("what is "+t+" doing here?");
			String key=t.toLowerCase(Locale.ROOT);
			if(at<toks.size()&&toks.get(at).equals("(")){
				at++;
				return call(key,t);
			}
			Integer v=names.get(key);
			if(v!=null){ read.add(key); return v; }
			for(ShaderGraph3D.Param p:params)if(p.name.equalsIgnoreCase(t)){
				return paramNodes.computeIfAbsent(key,k->add(new ShaderGraph3D.Node(ShaderGraph3D.Op.PARAM,new int[0],p.colour?3:1,null,params.indexOf(p))));
			}
			int i=ShaderGraph3D.input(t);
			if(i>=0)return inputs.computeIfAbsent(ShaderGraph3D.INPUTS[i].name,k->add(new ShaderGraph3D.Node(ShaderGraph3D.Op.INPUT,new int[0],ShaderGraph3D.INPUTS[i].size,null,i)));
			if(key.equals("pi"))return constant(new float[]{(float)Math.PI});
			if(ShaderGraph3D.output(t)>=0)throw err(t+" has no value until it is set above");
			if(ShaderGraph3D.texture(t)>=0)throw err(t+" is read with texture("+t+", uv)");
			throw err("unknown name "+t);
		}

		static final String[] FUNCTIONS={"min","max","abs","floor","fract","mod","pow","sqrt","sin","cos","tan","atan2","exp","sign","radians",
			"clamp","mix","smoothstep","step","ifgreater","dot","length","normalize","cross","vec2","vec3","hsvadjust","luminance","contrast",
			"texture","texturealpha","tiled","triplanar","noise2d","noise3d","cellnoise","fractal3d","fresnel","scroll","rotateuv","pulse"};
		static boolean function(String key){ for(String f:FUNCTIONS)if(f.equals(key))return true; return false; }

		/** The function called key, its arguments next (the opening bracket read) */
		int call(String key,String spelt){
			if(key.equals("texture")||key.equals("texturealpha")||key.equals("tiled")||key.equals("triplanar")){
				if(at>=toks.size())throw err(spelt+"(<texture>, …)");
				String tex=toks.get(at++);
				int slot=ShaderGraph3D.texture(tex);
				if(slot<0)throw err(spelt+" reads one of the material's textures: "+String.join(", ",ShaderGraph3D.TEXTURES));
				expect(",");
				List<Integer> args=args();
				switch(key){
					case "texture": case "texturealpha":{
						need(spelt,args,1);
						int uv=vec(args.get(0),2,spelt+"'s uv");
						return add(new ShaderGraph3D.Node(key.equals("texture")?ShaderGraph3D.Op.TEXTURE:ShaderGraph3D.Op.TEXTURE_ALPHA,new int[]{uv},key.equals("texture")?3:1,null,slot));
					}
					case "tiled":{
						need(spelt,args,2);
						int uv=arith(ShaderGraph3D.Op.MUL,vec(args.get(0),2,"tiled's uv"),args.get(1),"*");
						return add(new ShaderGraph3D.Node(ShaderGraph3D.Op.TEXTURE,new int[]{vec(uv,2,"tiled's uv")},3,null,slot));
					}
					default:{
						need(spelt,args,1);
						return add(new ShaderGraph3D.Node(ShaderGraph3D.Op.TRIPLANAR,new int[]{scalar(args.get(0),"triplanar's size")},3,null,slot));
					}
				}
			}
			List<Integer> a=args();
			switch(key){
				case "min": need(spelt,a,2); return arith(ShaderGraph3D.Op.MIN,a.get(0),a.get(1),spelt);
				case "max": need(spelt,a,2); return arith(ShaderGraph3D.Op.MAX,a.get(0),a.get(1),spelt);
				case "mod": need(spelt,a,2); return arith(ShaderGraph3D.Op.MOD,a.get(0),a.get(1),spelt);
				case "pow": need(spelt,a,2); return arith(ShaderGraph3D.Op.POW,a.get(0),a.get(1),spelt);
				case "atan2": need(spelt,a,2); return arith(ShaderGraph3D.Op.ATAN2,a.get(0),a.get(1),spelt);
				case "abs": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.ABS,a.get(0));
				case "floor": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.FLOOR,a.get(0));
				case "fract": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.FRACT,a.get(0));
				case "sqrt": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.SQRT,a.get(0));
				case "sin": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.SIN,a.get(0));
				case "cos": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.COS,a.get(0));
				case "tan": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.TAN,a.get(0));
				case "exp": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.EXP,a.get(0));
				case "sign": need(spelt,a,1); return unaryOp(ShaderGraph3D.Op.SIGN,a.get(0));
				case "radians": need(spelt,a,1); return arith(ShaderGraph3D.Op.MUL,a.get(0),constant(new float[]{(float)(Math.PI/180)}),spelt);
				case "clamp":{
					need(spelt,a,3);
					int x=a.get(0),s=nodes.get(x).size;
					return node(ShaderGraph3D.Op.CLAMP,s,x,spread(a.get(1),s,"clamp's low"),spread(a.get(2),s,"clamp's high"));
				}
				case "mix":{
					need(spelt,a,3);
					int s=Math.max(nodes.get(a.get(0)).size,nodes.get(a.get(1)).size);
					int t=a.get(2),ts=nodes.get(t).size;
					if(ts!=1&&ts!=s)throw err("mix's amount is a number or "+sizeName(s));
					return node(ShaderGraph3D.Op.MIX,s,spread(a.get(0),s,"mix's first"),spread(a.get(1),s,"mix's second"),t);
				}
				case "smoothstep":{
					need(spelt,a,3);
					int x=a.get(2),s=nodes.get(x).size;
					return node(ShaderGraph3D.Op.SMOOTHSTEP,s,spread(a.get(0),s,"smoothstep's low edge"),spread(a.get(1),s,"smoothstep's high edge"),x);
				}
				case "step":{
					need(spelt,a,2);
					int x=a.get(1),s=nodes.get(x).size;
					return node(ShaderGraph3D.Op.STEP,s,spread(a.get(0),s,"step's edge"),x);
				}
				case "ifgreater":{
					need(spelt,a,4);
					int s=Math.max(nodes.get(a.get(2)).size,nodes.get(a.get(3)).size);
					return node(ShaderGraph3D.Op.IFGREATER,s,scalar(a.get(0),"ifgreater's first"),scalar(a.get(1),"ifgreater's second"),
						spread(a.get(2),s,"ifgreater's then"),spread(a.get(3),s,"ifgreater's else"));
				}
				case "dot":{
					need(spelt,a,2);
					int s=nodes.get(a.get(0)).size;
					if(s<2||nodes.get(a.get(1)).size!=s)throw err("dot takes two vectors of one size");
					return node(ShaderGraph3D.Op.DOT,1,a.get(0),a.get(1));
				}
				case "length": need(spelt,a,1); return node(ShaderGraph3D.Op.LENGTH,1,a.get(0));
				case "normalize": need(spelt,a,1); return node(ShaderGraph3D.Op.NORMALIZE,nodes.get(a.get(0)).size,a.get(0));
				case "cross":{
					need(spelt,a,2);
					return node(ShaderGraph3D.Op.CROSS,3,vec(a.get(0),3,"cross's first"),vec(a.get(1),3,"cross's second"));
				}
				case "vec2":{
					if(a.size()==1)return spread(scalar(a.get(0),"vec2's value"),2,"vec2");
					need(spelt,a,2);
					return node(ShaderGraph3D.Op.VEC2,2,scalar(a.get(0),"vec2's x"),scalar(a.get(1),"vec2's y"));
				}
				case "vec3":{
					if(a.size()==1)return spread(scalar(a.get(0),"vec3's value"),3,"vec3");
					need(spelt,a,3);
					return node(ShaderGraph3D.Op.VEC3,3,scalar(a.get(0),"vec3's x"),scalar(a.get(1),"vec3's y"),scalar(a.get(2),"vec3's z"));
				}
				case "hsvadjust":{
					need(spelt,a,2);
					return node(ShaderGraph3D.Op.HSVADJUST,3,vec(a.get(0),3,"hsvadjust's colour"),vec(a.get(1),3,"hsvadjust's hue, saturation, value"));
				}
				case "luminance":{
					need(spelt,a,1);
					return node(ShaderGraph3D.Op.DOT,1,vec(a.get(0),3,"luminance's colour"),constant(new float[]{0.2126f,0.7152f,0.0722f}));
				}
				case "contrast":{
					need(spelt,a,3);
					int c=a.get(0);
					return arith(ShaderGraph3D.Op.ADD,arith(ShaderGraph3D.Op.MUL,arith(ShaderGraph3D.Op.SUB,c,a.get(2),"-"),a.get(1),"*"),a.get(2),"+");
				}
				case "noise2d": need(spelt,a,1); return node(ShaderGraph3D.Op.NOISE2,1,vec(a.get(0),2,"noise2d's place"));
				case "noise3d": need(spelt,a,1); return node(ShaderGraph3D.Op.NOISE3,1,vec(a.get(0),3,"noise3d's place"));
				case "cellnoise":{
					need(spelt,a,1);
					int s=nodes.get(a.get(0)).size;
					if(s==2)return node(ShaderGraph3D.Op.CELL2,1,a.get(0));
					return node(ShaderGraph3D.Op.CELL3,1,vec(a.get(0),3,"cellnoise's place"));
				}
				case "fractal3d":{
					if(a.size()<1||a.size()>2)throw err("fractal3d(<place>, [octaves 1-8])");
					int oct=3;
					if(a.size()==2){
						ShaderGraph3D.Node o=nodes.get(a.get(1));
						if(o.op!=ShaderGraph3D.Op.CONST||o.size!=1||o.value[0]!=Math.floor(o.value[0])||o.value[0]<1||o.value[0]>8)
							throw err("fractal3d's octaves is a whole number 1-8 written in the line");
						oct=(int)o.value[0];
					}
					return add(new ShaderGraph3D.Node(ShaderGraph3D.Op.FRACTAL3,new int[]{vec(a.get(0),3,"fractal3d's place")},1,null,oct));
				}
				case "fresnel":{
					// pow(max(1 - max(dot(worldNormal, viewDirection), 0), 0), power)
					need(spelt,a,1);
					int nv=node(ShaderGraph3D.Op.DOT,1,inputNode(ShaderGraph3D.IN_WORLD_NORMAL),inputNode(ShaderGraph3D.IN_VIEW));
					int f=arith(ShaderGraph3D.Op.SUB,constant(new float[]{1}),arith(ShaderGraph3D.Op.MAX,nv,constant(new float[]{0}),"max"),"-");
					return arith(ShaderGraph3D.Op.POW,arith(ShaderGraph3D.Op.MAX,f,constant(new float[]{0}),"max"),scalar(a.get(0),"fresnel's power"),"pow");
				}
				case "scroll":{
					need(spelt,a,2);
					return arith(ShaderGraph3D.Op.ADD,vec(a.get(0),2,"scroll's uv"),arith(ShaderGraph3D.Op.MUL,inputNode(ShaderGraph3D.IN_TIME),a.get(1),"*"),"+");
				}
				case "rotateuv":{
					need(spelt,a,2);
					int uv=vec(a.get(0),2,"rotateUV's uv");
					int r=arith(ShaderGraph3D.Op.MUL,scalar(a.get(1),"rotateUV's degrees"),constant(new float[]{(float)(Math.PI/180)}),"*");
					int c=unaryOp(ShaderGraph3D.Op.COS,r),s=unaryOp(ShaderGraph3D.Op.SIN,r);
					int d=arith(ShaderGraph3D.Op.SUB,uv,constant(new float[]{0.5f}),"-");
					int dx=component(d,0),dy=component(d,1);
					int x=arith(ShaderGraph3D.Op.SUB,arith(ShaderGraph3D.Op.MUL,dx,c,"*"),arith(ShaderGraph3D.Op.MUL,dy,s,"*"),"-");
					int y=arith(ShaderGraph3D.Op.ADD,arith(ShaderGraph3D.Op.MUL,dx,s,"*"),arith(ShaderGraph3D.Op.MUL,dy,c,"*"),"+");
					return arith(ShaderGraph3D.Op.ADD,node(ShaderGraph3D.Op.VEC2,2,x,y),constant(new float[]{0.5f}),"+");
				}
				case "pulse":{
					// 0.5 + 0.5·sin(2π·time·speed)
					need(spelt,a,1);
					int ph=arith(ShaderGraph3D.Op.MUL,arith(ShaderGraph3D.Op.MUL,constant(new float[]{6.2831853f}),inputNode(ShaderGraph3D.IN_TIME),"*"),scalar(a.get(0),"pulse's speed"),"*");
					return arith(ShaderGraph3D.Op.ADD,constant(new float[]{0.5f}),arith(ShaderGraph3D.Op.MUL,constant(new float[]{0.5f}),unaryOp(ShaderGraph3D.Op.SIN,ph),"*"),"+");
				}
			}
			throw err("unknown function "+spelt+"()");
		}

		List<Integer> args(){
			List<Integer> a=new ArrayList<>();
			if(at<toks.size()&&toks.get(at).equals(")")){ at++; return a; }
			for(;;){
				a.add(expr());
				if(at<toks.size()&&toks.get(at).equals(",")){ at++; continue; }
				expect(")");
				return a;
			}
		}
		void need(String f,List<Integer> a,int n){ if(a.size()!=n)throw err(f+" takes "+n+" value"+(n==1?"":"s")+", not "+a.size()); }

		// ================================================================== nodes

		int add(ShaderGraph3D.Node n){ nodes.add(n); return nodes.size()-1; }
		int node(ShaderGraph3D.Op op,int size,int... in){
			return add(new ShaderGraph3D.Node(op,in,size,null,0));
		}
		int constant(float[] v){
			StringBuilder k=new StringBuilder();
			for(float f:v)k.append(Float.floatToIntBits(f)).append(',');
			return consts.computeIfAbsent(k.toString(),x->add(new ShaderGraph3D.Node(ShaderGraph3D.Op.CONST,new int[0],v.length,v,0)));
		}
		int inputNode(int i){
			return inputs.computeIfAbsent(ShaderGraph3D.INPUTS[i].name,k->add(new ShaderGraph3D.Node(ShaderGraph3D.Op.INPUT,new int[0],ShaderGraph3D.INPUTS[i].size,null,i)));
		}
		int unaryOp(ShaderGraph3D.Op op,int a){ return node(op,nodes.get(a).size,a); }
		/** Two values component by component: of one size, or a float spread over the other */
		int arith(ShaderGraph3D.Op op,int a,int b,String what){
			int sa=nodes.get(a).size,sb=nodes.get(b).size;
			if(sa!=sb&&sa!=1&&sb!=1)throw err(what+": "+sizeName(sa)+" and "+sizeName(sb)+" do not go together");
			int s=Math.max(sa,sb);
			return node(op,s,spread(a,s,what),spread(b,s,what));
		}
		/** A float made a vector of that size (a vector stays as it is when its size is that) */
		int spread(int a,int size,String what){
			int s=nodes.get(a).size;
			if(s==size)return a;
			if(s!=1)throw err(what+" is "+sizeName(s)+" where "+sizeName(size)+" is wanted");
			ShaderGraph3D.Node n=nodes.get(a);
			if(n.op==ShaderGraph3D.Op.CONST){ float[] v=new float[size]; java.util.Arrays.fill(v,n.value[0]); return constant(v); }
			return size==2?node(ShaderGraph3D.Op.VEC2,2,a,a):node(ShaderGraph3D.Op.VEC3,3,a,a,a);
		}
		int vec(int a,int size,String what){ return spread(a,size,what); }
		int scalar(int a,String what){
			if(nodes.get(a).size!=1)throw err(what+" is a number, not "+sizeName(nodes.get(a).size));
			return a;
		}
	}
}
