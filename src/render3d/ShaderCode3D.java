import java.util.Map;

/**
 * The shaders' graphs (ShaderGraph3D) as WGSL (wgpu, the browser's WebGPU) and GLSL ES 3.00 (the browser's WebGL: VR), as
 * ShaderEval3D works them out in Java (SHADER-SPEC-ja.md §8): one line a node, in the graph's order. What it makes goes into
 * Shading3DWgsl's and Shading3DGlsl's shaders:
 * <ul>
 * <li>{@code HzIn}: what a graph reads (ShaderGraph3D.INPUTS, by their names); the shaders fill it.</li>
 * <li>{@code HzSurf}: what the surface's graph gives (ShaderGraph3D.OUTPUTS but offset; keep 1, pigment 0 when not set).</li>
 * <li>{@code hzSurface(id, i)}: the surface of shader id (Shaders3D), starting from the material's values in i;
 *     {@code hzOffset(id, i)}: how far shader id moves the vertex (0 when it does not); {@code hzReadsLight(id)}: whether
 *     shader id's surface reads the key light (ShaderGraph3D.readsLight: the fs works it out only then).</li>
 * <li>The helpers the nodes use: value noise in 2D and 3D, cell noise, fractal noise (Shaders3D.noise, ShaderEval3D.noise3
 *     and fractal3: the same integer hash, so every renderer draws the same pattern), hsvadjust, triplanar.</li>
 * </ul>
 * The parameters are read where the draw's uniform has them (Shading3DWgsl: numbers D.v[16..18], the colour D.v[19]).
 */
final class ShaderCode3D {
	private ShaderCode3D(){}

	/** WGSL for every built-in shader: the structs, the helpers, hzSurface and hzOffset */
	static String wgsl(){ return wgsl(Shaders3D.GRAPHS); }
	/** WGSL for these shaders (by id; null: none there) */
	static String wgsl(ShaderGraph3D[] graphs){ return code(graphs,true,true,true); }
	/** GLSL for the vertex shader (hzOffset; no textures) and for the fragment shader (hzSurface) */
	static String glslVertex(ShaderGraph3D[] graphs){ return code(graphs,false,true,false); }
	static String glslFragment(ShaderGraph3D[] graphs){ return code(graphs,false,false,true); }

	static String code(ShaderGraph3D[] graphs,boolean wgsl,boolean vertex,boolean surface){
		StringBuilder b=new StringBuilder();
		Lang l=new Lang(wgsl);
		b.append(structs(l,surface));
		b.append(wgsl?WGSL_HELPERS:GLSL_HELPERS);
		if(surface)b.append(wgsl?WGSL_TRIPLANAR:GLSL_TRIPLANAR);
		if(vertex)b.append(offset(graphs,l));
		if(surface)b.append(surface(graphs,l));
		return b.toString();
	}

	// ================================================================== the two languages

	private static final class Lang {
		final boolean wgsl;
		Lang(boolean wgsl){ this.wgsl=wgsl; }
		String type(int size){ return wgsl?(size==1?"f32":size==2?"vec2f":"vec3f"):(size==1?"float":size==2?"vec2":"vec3"); }
		String vec(int size){ return wgsl?(size==2?"vec2f":"vec3f"):(size==2?"vec2":"vec3"); }
		String let(String name,int size,String expr){ return wgsl?"let "+name+" = "+expr+";":type(size)+" "+name+" = "+expr+";"; }
		String uniform(int vec4){ return wgsl?"D.v["+vec4+"]":"D["+vec4+"]"; }
	}

	private static String structs(Lang l,boolean surface){
		StringBuilder b=new StringBuilder();
		b.append("struct HzIn {");
		java.util.Set<String> done=new java.util.HashSet<>();
		for(ShaderGraph3D.Input in:ShaderGraph3D.INPUTS){
			if(!done.add(in.name))continue;
			b.append(l.wgsl?" "+in.name+": "+l.type(in.size)+",":" "+l.type(in.size)+" "+in.name+";");
		}
		b.append(" };\n");
		if(surface){
			b.append("struct HzSurf {");
			for(ShaderGraph3D.Output o:ShaderGraph3D.OUTPUTS){
				if(o.vertex)continue;
				b.append(l.wgsl?" "+o.name+": "+l.type(o.size)+",":" "+l.type(o.size)+" "+o.name+";");
			}
			b.append(" };\n");
		}
		return b.toString();
	}

	private static String offset(ShaderGraph3D[] graphs,Lang l){
		StringBuilder b=new StringBuilder();
		b.append(l.wgsl?"fn hzOffset(id: i32, i: HzIn) -> vec3f {\n":"vec3 hzOffset(int id, HzIn i) {\n");
		b.append("\tswitch (id) {\n");
		for(int id=0;id<graphs.length;id++){
			ShaderGraph3D g=graphs[id];
			if(g==null||!g.outputs.containsKey("offset"))continue;
			b.append("\t\tcase ").append(id).append(": { // ").append(g.id).append('\n');
			nodes(g,g.order(true),l,b);
			b.append("\t\t\treturn n").append(g.outputs.get("offset")).append(";\n\t\t}\n");
		}
		b.append(l.wgsl?"\t\tdefault: {}\n":"\t\tdefault: break;\n");
		b.append("\t}\n\treturn ").append(l.vec(3)).append("(0.0);\n}\n");
		if(!l.wgsl)b.append(having(graphs,"offset","hzMoves"));
		return b.toString();
	}

	private static String surface(ShaderGraph3D[] graphs,Lang l){
		StringBuilder b=new StringBuilder();
		b.append(l.wgsl?"fn hzSurface(id: i32, i: HzIn) -> HzSurf {\n\tvar s: HzSurf;\n":"HzSurf hzSurface(int id, HzIn i) {\n\tHzSurf s;\n");
		b.append("\ts.baseColor = i.baseColor; s.alpha = i.alpha; s.metallic = i.metallic; s.roughness = i.roughness; s.emissive = i.emissive;\n");
		b.append("\ts.normal = i.normal; s.occlusion = i.occlusion; s.keep = 1.0; s.toonBands = 1.0; s.toonSoftness = 0.0; s.toonHighlight = 0.0;\n");
		b.append("\ts.toonRim = 0.0; s.shadowColor = ").append(l.vec(3)).append("(0.0); s.pigment = 0.0;\n");
		b.append("\tswitch (id) {\n");
		for(int id=0;id<graphs.length;id++){
			ShaderGraph3D g=graphs[id];
			if(g==null)continue;
			boolean any=false;
			for(String o:g.outputs.keySet())if(!o.equals("offset"))any=true;
			if(!any)continue;
			b.append("\t\tcase ").append(id).append(": { // ").append(g.id).append('\n');
			nodes(g,g.order(false),l,b);
			for(Map.Entry<String,Integer> e:g.outputs.entrySet()){
				if(e.getKey().equals("offset"))continue;
				b.append("\t\t\ts.").append(e.getKey()).append(" = n").append(e.getValue()).append(";\n");
			}
			b.append(l.wgsl?"\t\t}\n":"\t\t\tbreak;\n\t\t}\n");
		}
		b.append(l.wgsl?"\t\tdefault: {}\n":"\t\tdefault: break;\n");
		b.append("\t}\n\treturn s;\n}\n");
		StringBuilder ids=new StringBuilder();
		for(int id=0;id<graphs.length;id++)
			if(graphs[id]!=null&&graphs[id].readsLight())ids.append(ids.length()==0?"":" || ").append("id == ").append(id);
		b.append(l.wgsl?"fn hzReadsLight(id: i32) -> bool { return ":"bool hzReadsLight(int id) { return ").append(ids.length()==0?"false":ids).append("; }\n");
		if(!l.wgsl)b.append(having(graphs,"keep","hzCuts"));
		return b.toString();
	}

	/** The shaders with that output as a line for scene3d-gl.js: {@code // hzCuts: 3 17} (those that leave pixels out: the others
	 *  are drawn with the program that has no discard), {@code // hzMoves: 4} (those that move vertices: not where the mesh is) */
	private static String having(ShaderGraph3D[] graphs,String output,String word){
		StringBuilder b=new StringBuilder("// ").append(word).append(':');
		for(int id=0;id<graphs.length;id++)if(graphs[id]!=null&&graphs[id].outputs.containsKey(output))b.append(' ').append(id);
		return b.append('\n').toString();
	}

	private static void nodes(ShaderGraph3D g,int[] order,Lang l,StringBuilder b){
		for(int i:order){
			ShaderGraph3D.Node n=g.nodes.get(i);
			b.append("\t\t\t").append(l.let("n"+i,n.size,expr(g,n,l))).append('\n');
		}
	}

	private static final String[] TEX_WGSL={"tBase, sBase","tMR, sMR","tNormal, sNormal","tOcc, sOcc","tEm, sEm"};
	private static final String[] TEX_GLSL={"tBase","tMR","tNormal","tOcc","tEm"};
	private static final String XYZW="xyzw";

	private static String expr(ShaderGraph3D g,ShaderGraph3D.Node n,Lang l){
		String a=n.in.length>0?"n"+n.in[0]:null,b=n.in.length>1?"n"+n.in[1]:null,c=n.in.length>2?"n"+n.in[2]:null;
		switch(n.op){
			case CONST:{
				if(n.size==1)return num(n.value[0]);
				StringBuilder s=new StringBuilder(l.vec(n.size)).append('(');
				for(int k=0;k<n.size;k++){ if(k>0)s.append(", "); s.append(num(n.value[k])); }
				return s.append(')').toString();
			}
			case INPUT: return "i."+ShaderGraph3D.INPUTS[n.slot].name;
			case PARAM:{
				ShaderGraph3D.Param p=g.params.get(n.slot);
				if(p.colour)return l.uniform(19)+".xyz";
				return l.uniform(16+p.index/4)+"."+XYZW.charAt(p.index%4);
			}
			case ADD: return "("+a+" + "+b+")";
			case SUB: return "("+a+" - "+b+")";
			case MUL: return "("+a+" * "+b+")";
			case DIV: return "("+a+" / "+b+")";
			case NEG: return "(-"+a+")";
			case MIN: return "min("+a+", "+b+")";
			case MAX: return "max("+a+", "+b+")";
			case ABS: return "abs("+a+")";
			case FLOOR: return "floor("+a+")";
			case FRACT: return "("+a+" - floor("+a+"))";
			case MOD: return "("+a+" - "+b+" * floor("+a+" / "+b+"))";
			case POW: return "pow("+a+", "+b+")";
			case SQRT: return "sqrt("+a+")";
			case SIN: return "sin("+a+")";
			case COS: return "cos("+a+")";
			case TAN: return "tan("+a+")";
			case ATAN2: return (l.wgsl?"atan2(":"atan(")+a+", "+b+")";
			case EXP: return "exp("+a+")";
			case SIGN: return "sign("+a+")";
			case CLAMP: return "min(max("+a+", "+b+"), "+c+")";
			case MIX: return "mix("+a+", "+b+", "+c+")";
			case SMOOTHSTEP: return "hzSmooth"+n.size+"("+a+", "+b+", "+c+")";
			case STEP: return "step("+a+", "+b+")";
			case IFGREATER:{
				String d="n"+n.in[3];
				return l.wgsl?"select("+d+", "+c+", "+a+" > "+b+")":"(("+a+" > "+b+") ? "+c+" : "+d+")";
			}
			case DOT: return "dot("+a+", "+b+")";
			case LENGTH: return "length("+a+")";
			case NORMALIZE: return n.size==1?"("+a+" / abs("+a+"))":"normalize("+a+")";
			case CROSS: return "cross("+a+", "+b+")";
			case COMPONENT: return a+"."+XYZW.charAt(n.slot);
			case VEC2: return l.vec(2)+"("+a+", "+b+")";
			case VEC3: return l.vec(3)+"("+a+", "+b+", "+c+")";
			case HSVADJUST: return "hzHsv("+a+", "+b+")";
			case TEXTURE: case TEXTURE_ALPHA:{
				String t=l.wgsl?"textureSample("+TEX_WGSL[n.slot]+", "+a+")":"texture("+TEX_GLSL[n.slot]+", "+a+")";
				if(n.op==ShaderGraph3D.Op.TEXTURE_ALPHA)return t+".a";
				return ShaderGraph3D.colourTexture(n.slot)?"toLinear("+t+".rgb)":t+".rgb";
			}
			case TRIPLANAR:{
				String t="hzTri("+(l.wgsl?TEX_WGSL[n.slot]:TEX_GLSL[n.slot])+", i.worldPosition, i.worldNormal, "+a+").rgb";
				return ShaderGraph3D.colourTexture(n.slot)?"toLinear("+t+")":t;
			}
			case NOISE2: return "hzNoise("+a+")";
			case NOISE3: return "hzNoise3("+a+")";
			case CELL2: return "hzHash("+(l.wgsl?"vec2i":"ivec2")+"(floor("+a+")))";
			case CELL3: return "hzHash3("+(l.wgsl?"vec3i":"ivec3")+"(floor("+a+")))";
			case FRACTAL3: return "hzFractal3("+a+", "+n.slot+")";
		}
		throw new IllegalStateException(n.op.name());
	}

	/** A float as both languages write it: always with a point, a negative one in brackets */
	static String num(float f){
		if(!Float.isFinite(f))f=Float.isNaN(f)?0:f>0?3.0e38f:-3.0e38f;
		String s=Float.toString(Math.abs(f));
		if(s.indexOf('.')<0)s=s.contains("E")?s.replace("E",".0E"):s+".0";
		return f<0||(f==0&&1/f<0)?"(-"+s+")":s;
	}

	// ================================================================== helpers (ShaderEval3D's and Shaders3D's formulas)

	private static final String WGSL_HELPERS="""
		// value noise (Shaders3D.hash / noise, ShaderEval3D.hash3 / noise3 / fractal3): an integer hash every language computes to the same bits
		fn hzHash(i: vec2i) -> f32 {
			var h = (bitcast<u32>(i.x) * 73856093u) ^ (bitcast<u32>(i.y) * 19349663u);
			h = h ^ (h >> 16u); h = h * 0x7feb352du; h = h ^ (h >> 15u); h = h * 0x846ca68bu; h = h ^ (h >> 16u);
			return f32(h & 0xffffffu) / 16777215.0;
		}
		fn hzOctave(p: vec2f) -> f32 {
			let fl = floor(p);
			let i = vec2i(fl);
			var t = p - fl;
			t = t * t * (3.0 - 2.0 * t);
			let a = hzHash(i); let b = hzHash(i + vec2i(1, 0)); let c = hzHash(i + vec2i(0, 1)); let d = hzHash(i + vec2i(1, 1));
			let top = a + (b - a) * t.x;
			let bottom = c + (d - c) * t.x;
			return top + (bottom - top) * t.y;
		}
		fn hzNoise(p: vec2f) -> f32 { return (hzOctave(p) + 0.5 * hzOctave(p * 2.0 + vec2f(17.0, 31.0))) / 1.5; }
		fn hzHash3(i: vec3i) -> f32 {
			var h = (bitcast<u32>(i.x) * 73856093u) ^ (bitcast<u32>(i.y) * 19349663u) ^ (bitcast<u32>(i.z) * 83492791u);
			h = h ^ (h >> 16u); h = h * 0x7feb352du; h = h ^ (h >> 15u); h = h * 0x846ca68bu; h = h ^ (h >> 16u);
			return f32(h & 0xffffffu) / 16777215.0;
		}
		fn hzOctave3(p: vec3f) -> f32 {
			let fl = floor(p);
			let i = vec3i(fl);
			var t = p - fl;
			t = t * t * (3.0 - 2.0 * t);
			let a = hzHash3(i); let b = hzHash3(i + vec3i(1, 0, 0)); let c = hzHash3(i + vec3i(0, 1, 0)); let d = hzHash3(i + vec3i(1, 1, 0));
			let e = hzHash3(i + vec3i(0, 0, 1)); let f = hzHash3(i + vec3i(1, 0, 1)); let g = hzHash3(i + vec3i(0, 1, 1)); let h = hzHash3(i + vec3i(1, 1, 1));
			let top0 = a + (b - a) * t.x; let bot0 = c + (d - c) * t.x; let top1 = e + (f - e) * t.x; let bot1 = g + (h - g) * t.x;
			let z0 = top0 + (bot0 - top0) * t.y; let z1 = top1 + (bot1 - top1) * t.y;
			return z0 + (z1 - z0) * t.z;
		}
		fn hzNoise3(p: vec3f) -> f32 { return (hzOctave3(p) + 0.5 * hzOctave3(p * 2.0 + vec3f(17.0, 31.0, 47.0))) / 1.5; }
		fn hzFractal3(p: vec3f, octaves: i32) -> f32 {
			var v = 0.0; var amp = 1.0; var sum = 0.0; var f = 1.0;
			for (var k = 0; k < octaves; k = k + 1) { v = v + amp * hzOctave3(p * f); sum = sum + amp; amp = amp * 0.5; f = f * 2.0; }
			return v / sum;
		}
		fn hzSmooth1(e0: f32, e1: f32, x: f32) -> f32 { let t = clamp((x - e0) / (e1 - e0), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
		fn hzSmooth2(e0: vec2f, e1: vec2f, x: vec2f) -> vec2f { let t = clamp((x - e0) / (e1 - e0), vec2f(0.0), vec2f(1.0)); return t * t * (3.0 - 2.0 * t); }
		fn hzSmooth3(e0: vec3f, e1: vec3f, x: vec3f) -> vec3f { let t = clamp((x - e0) / (e1 - e0), vec3f(0.0), vec3f(1.0)); return t * t * (3.0 - 2.0 * t); }
		// hsvadjust (ShaderEval3D.hsvadjust): the hue turned, the saturation and value multiplied
		fn hzHsv(c: vec3f, amt: vec3f) -> vec3f {
			let mx = max(c.x, max(c.y, c.z));
			let mn = min(c.x, min(c.y, c.z));
			let d = mx - mn;
			var h = 0.0;
			var s = 0.0;
			if (mx > 0.0) { s = d / mx; }
			var v = mx;
			if (d > 0.0) {
				if (c.x == mx) { h = (c.y - c.z) / d; } else if (c.y == mx) { h = 2.0 + (c.z - c.x) / d; } else { h = 4.0 + (c.x - c.y) / d; }
				h = h / 6.0;
				if (h < 0.0) { h = h + 1.0; }
			}
			h = h + amt.x; s = s * amt.y; v = v * amt.z;
			if (s <= 0.0) { return vec3f(v); }
			let h6 = (h - floor(h)) * 6.0;
			let fi = floor(h6);
			let f = h6 - fi;
			let p = v * (1.0 - s); let q = v * (1.0 - s * f); let t = v * (1.0 - s * (1.0 - f));
			let k = i32(fi);
			if (k == 0) { return vec3f(v, t, p); }
			if (k == 1) { return vec3f(q, v, p); }
			if (k == 2) { return vec3f(p, v, t); }
			if (k == 3) { return vec3f(p, q, v); }
			if (k == 4) { return vec3f(t, p, v); }
			return vec3f(v, p, q);
		}
		""";
	private static final String WGSL_TRIPLANAR="""
		// a texture seen from the three axes at a world point, by how much the normal faces each (ShaderEval3D.triplanar)
		fn hzTri(t: texture_2d<f32>, sm: sampler, wp: vec3f, n: vec3f, size: f32) -> vec4f {
			let k = 1.0 / max(0.001, size);
			var b = n * n; b = b * b; b = b / max(1e-4, b.x + b.y + b.z);
			return textureSample(t, sm, wp.zy * k) * b.x + textureSample(t, sm, wp.xz * k) * b.y + textureSample(t, sm, wp.xy * k) * b.z;
		}
		""";

	private static final String GLSL_HELPERS="""
		float hzHash(ivec2 i) {
			uint h = (uint(i.x) * 73856093u) ^ (uint(i.y) * 19349663u);
			h = h ^ (h >> 16u); h = h * 0x7feb352du; h = h ^ (h >> 15u); h = h * 0x846ca68bu; h = h ^ (h >> 16u);
			return float(h & 0xffffffu) / 16777215.0;
		}
		float hzOctave(vec2 p) {
			vec2 fl = floor(p);
			ivec2 i = ivec2(fl);
			vec2 t = p - fl;
			t = t * t * (3.0 - 2.0 * t);
			float a = hzHash(i), b = hzHash(i + ivec2(1, 0)), c = hzHash(i + ivec2(0, 1)), d = hzHash(i + ivec2(1, 1));
			float top = a + (b - a) * t.x;
			float bottom = c + (d - c) * t.x;
			return top + (bottom - top) * t.y;
		}
		float hzNoise(vec2 p) { return (hzOctave(p) + 0.5 * hzOctave(p * 2.0 + vec2(17.0, 31.0))) / 1.5; }
		float hzHash3(ivec3 i) {
			uint h = (uint(i.x) * 73856093u) ^ (uint(i.y) * 19349663u) ^ (uint(i.z) * 83492791u);
			h = h ^ (h >> 16u); h = h * 0x7feb352du; h = h ^ (h >> 15u); h = h * 0x846ca68bu; h = h ^ (h >> 16u);
			return float(h & 0xffffffu) / 16777215.0;
		}
		float hzOctave3(vec3 p) {
			vec3 fl = floor(p);
			ivec3 i = ivec3(fl);
			vec3 t = p - fl;
			t = t * t * (3.0 - 2.0 * t);
			float a = hzHash3(i), b = hzHash3(i + ivec3(1, 0, 0)), c = hzHash3(i + ivec3(0, 1, 0)), d = hzHash3(i + ivec3(1, 1, 0));
			float e = hzHash3(i + ivec3(0, 0, 1)), f = hzHash3(i + ivec3(1, 0, 1)), g = hzHash3(i + ivec3(0, 1, 1)), h = hzHash3(i + ivec3(1, 1, 1));
			float top0 = a + (b - a) * t.x, bot0 = c + (d - c) * t.x, top1 = e + (f - e) * t.x, bot1 = g + (h - g) * t.x;
			float z0 = top0 + (bot0 - top0) * t.y, z1 = top1 + (bot1 - top1) * t.y;
			return z0 + (z1 - z0) * t.z;
		}
		float hzNoise3(vec3 p) { return (hzOctave3(p) + 0.5 * hzOctave3(p * 2.0 + vec3(17.0, 31.0, 47.0))) / 1.5; }
		float hzFractal3(vec3 p, int octaves) {
			float v = 0.0, amp = 1.0, sum = 0.0, f = 1.0;
			for (int k = 0; k < 8; k++) { if (k >= octaves) break; v += amp * hzOctave3(p * f); sum += amp; amp *= 0.5; f *= 2.0; }
			return v / sum;
		}
		float hzSmooth1(float e0, float e1, float x) { float t = clamp((x - e0) / (e1 - e0), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
		vec2 hzSmooth2(vec2 e0, vec2 e1, vec2 x) { vec2 t = clamp((x - e0) / (e1 - e0), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
		vec3 hzSmooth3(vec3 e0, vec3 e1, vec3 x) { vec3 t = clamp((x - e0) / (e1 - e0), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }
		vec3 hzHsv(vec3 c, vec3 amt) {
			float mx = max(c.x, max(c.y, c.z));
			float mn = min(c.x, min(c.y, c.z));
			float d = mx - mn;
			float h = 0.0;
			float s = mx > 0.0 ? d / mx : 0.0;
			float v = mx;
			if (d > 0.0) {
				if (c.x == mx) h = (c.y - c.z) / d; else if (c.y == mx) h = 2.0 + (c.z - c.x) / d; else h = 4.0 + (c.x - c.y) / d;
				h = h / 6.0;
				if (h < 0.0) h = h + 1.0;
			}
			h = h + amt.x; s = s * amt.y; v = v * amt.z;
			if (s <= 0.0) return vec3(v);
			float h6 = (h - floor(h)) * 6.0;
			float fi = floor(h6);
			float f = h6 - fi;
			float p = v * (1.0 - s), q = v * (1.0 - s * f), t = v * (1.0 - s * (1.0 - f));
			int k = int(fi);
			if (k == 0) return vec3(v, t, p);
			if (k == 1) return vec3(q, v, p);
			if (k == 2) return vec3(p, v, t);
			if (k == 3) return vec3(p, q, v);
			if (k == 4) return vec3(t, p, v);
			return vec3(v, p, q);
		}
		""";
	private static final String GLSL_TRIPLANAR="""
		vec4 hzTri(sampler2D t, vec3 wp, vec3 n, float size) {
			float k = 1.0 / max(0.001, size);
			vec3 b = n * n; b = b * b; b = b / max(1e-4, b.x + b.y + b.z);
			return texture(t, wp.zy * k) * b.x + texture(t, wp.xz * k) * b.y + texture(t, wp.xy * k) * b.z;
		}
		""";
}
