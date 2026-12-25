import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "HyperZebra shading 1" in Godot's shading language (GODOT-INTEROP-SPEC-ja.md §6.2-6.3, G4): the browser's GLSL
 * ({@link Shading3DGlsl#FRAGMENT}, itself Shading3D.shade line for line) turned into a {@code .gdshaderinc} that every 3D
 * material of the exported project includes, with the shaders' graphs (the built-in ones and the stack's, ShaderCode3D) in
 * it. So a model looks in Godot as in HyperZebra: the same lights, ambient, fog, toon and look, drawn {@code unshaded} (the
 * shader lights it itself; Godot's lights are not used) and written as sRGB as HyperZebra's pictures are (Godot's
 * Compatibility renderer writes what the shader gives).
 * <p>
 * What the GLSL reads from its uniforms comes here from:
 * <ul>
 * <li>the frame ({@code F[i]}, Shading3DWgsl's layout): the global texture {@code hz_frame3d} (FRAME_VEC4S texels in a row,
 *     filled by the runtime's HZView3D; the card's row 0, each scene3D window's a row of its own, which its models'
 *     materials name in {@code hz_frame_row}), except the camera's place, forward and right and whether it is orthographic,
 *     which are Godot's own (each camera of a scene draws in its own viewport the same frame);</li>
 * <li>a draw ({@code D[i]}): the material's {@code uniform vec4 D[20]} (the runtime fills 8-19 as drawUniform does; the
 *     world and normal matrices are Godot's MODEL_MATRIX and MODEL_NORMAL_MATRIX);</li>
 * <li>the textures: the material's uniforms, declared by the runtime with their filtering and repeat (a variant of the
 *     shader for each, HZShading3D).</li>
 * </ul>
 * Shadows: a light's shadow views (Shading3D.Lights: a directional or spot light one each, MAX_GODOT_SHADOW_VIEWS of them;
 * a point light's cube is not drawn yet) are drawn by the runtime's HZView3D into a SubViewport each, whose camera sees the
 * casters and one of the layers 17-20: there this shader draws the point's depth in the view (Shading3D's, 0 nearest the
 * light) as 24 bits of its colour, and the shading reads them back (global samplers hz_shadow0…). Not drawn yet: dither3D.
 */
final class GodotShading3D {
	private GodotShading3D() {}

	/** Where the include is in the project, and the runtime's table of the shaders */
	static final String INCLUDE = GodotExport.STACK + "3d/shading3d.gdshaderinc", TABLE = GodotExport.STACK + "3d/shaders3d.json";

	/** The graphs drawn: the built-in ones (by their Shaders3D ids), then the stack's in the order given (ids from BUILTIN) */
	static ShaderGraph3D[] graphs(List<ShaderGraph3D> stack) {
		ShaderGraph3D[] g = java.util.Arrays.copyOf(Shaders3D.GRAPHS, Shaders3D.BUILTIN + stack.size());
		for (int i = 0; i < stack.size(); i++) g[Shaders3D.BUILTIN + i] = stack.get(i);
		return g;
	}

	/**
	 * A stack shader's graph from its saved text (when the text names the shader itself), else its saved graph; null when
	 * neither makes one (StackShaders3D.add)
	 */
	static ShaderGraph3D stackGraph(String name, String text, String graphJson) {
		if (text != null && !text.isBlank()) {
			try {
				ShaderGraph3D g = ShaderText3D.parse(text);
				if (g.id.trim().equalsIgnoreCase(name.trim())) return g;
			} catch (RuntimeException e) { /* the saved graph */ }
		}
		if (graphJson != null && !graphJson.isBlank()) {
			try { return ShaderGraph3D.fromJson(graphJson, text); } catch (RuntimeException e) { return null; }
		}
		return null;
	}

	/** The include: the varyings, the GLSL's functions, vertex() and fragment() */
	static String include(ShaderGraph3D[] graphs) {
		String f = Shading3DGlsl.FRAGMENT;
		f = cut(f, "#version 300 es\n");
		f = cut(f, "precision highp float;\n");
		f = cut(f, "precision highp int;\n");
		f = cut(f, "precision highp sampler2D;\n");
		f = cut(f, "precision highp sampler2DShadow;\n");
		f = cut(f, "layout(std140) uniform Frame { vec4 F[%FRAME%]; };\n");
		f = cut(f, "uniform vec4 D[%DRAW%];\n");
		for (String t : new String[] {"tBase", "tMR", "tNormal", "tOcc", "tEm"}) f = cut(f, "uniform sampler2D " + t + ";\n");
		f = cut(f, "uniform sampler2DShadow tShadow;\n");
		for (String v : new String[] {"in vec3 vWpos;\n", "in vec3 vNrm;\n", "in vec2 vUv;\n", "in vec4 vTan;\n", "in vec3 vOpos;\n", "in vec3 vOnrm;\n"}) f = cut(f, v);
		f = cut(f, "out vec4 outColor;\n");
		// the shadow maps: a texture each (the runtime's shadow viewports), the depths as colours
		f = function(f, "float shadowLit(int s, vec3 wpos, float ndl) {", SHADOW_LIT.strip());
		f = swap(f, "shadowLit(sh0, vWpos, ndl)", "shadowLit(sh0, vWpos, ndl, vShadow.x)");
		f = swap(f, "shadowLit(sh, vWpos, ndl)", "shadowLit(sh, vWpos, ndl, vShadow.x)");
		f = swap(f, "shadowLit(ksh, vWpos, kndl)", "shadowLit(ksh, vWpos, kndl, vShadow.x)");
		// the key light's draw origin (SHADER-SPEC-ja.md §13.3): the model's (D[0..7] are Godot's matrices)
		f = swap(f, "vec3 ko = D[3].xyz;", "vec3 ko = MODEL_MATRIX[3].xyz;");
		// the camera: Godot's (each viewport its own)
		f = swap(f, "vec3 eye = F[4].xyz;", "vec3 eye = CAMERA_POSITION_WORLD;");
		// (the way the camera looks: its -Z; Godot 4.7's CAMERA_DIRECTION_WORLD in the Compatibility renderer is the +Z)
		f = swap(f, "vec3 fwd = F[5].xyz;", "vec3 fwd = -INV_VIEW_MATRIX[2].xyz;");
		f = swap(f, "if (F[4].w > 0.5) { v = -fwd;", "if (PROJECTION_MATRIX[3][3] > 0.5) { v = -fwd;");
		f = swap(f, "vec3 right = vec3(F[7].w, F[8].z, F[8].w);", "vec3 right = INV_VIEW_MATRIX[0].xyz;");
		f = swap(f, "if (!gl_FrontFacing) n = -n;", "if (!FRONT_FACING) n = -n;");
		f = swap(f, "c = grade(c, gl_FragCoord.xy);", "c = grade(c, FRAGCOORD.xy, VIEWPORT_SIZE);");
		f = swap(f, "outColor = dithered(vec4(toSrgb(c), D[13].y > 0.5 ? clamp(base.a, 0.0, 1.0) : 1.0));",
			"vec4 hzOut = dithered(vec4(toSrgb(c), D[13].y > 0.5 ? clamp(base.a, 0.0, 1.0) : 1.0));\n\t\t\tALBEDO = hzOut.rgb;\n"
			+ "\t\t\t#ifdef HZ_BLEND\n\t\t\tALPHA = hzOut.a;\n\t\t\t#endif");
		f = closeElse(f, "void main() {");
		f = swap(f, "void main() {", "void fragment() {\n" + SHADOW_PASS);
		f = f.replace("%COLOUR%", colour().strip()).replace("%DITHER%", "vec4 dithered(vec4 o) { return o; }");
		f = f.replace("%HZF%", ShaderCode3D.code(graphs, false, true, true).strip());
		f = numbers(f);
		f = frame(f);
		StringBuilder b = new StringBuilder();
		b.append("// HyperZebra shading 1 (GODOT-INTEROP-SPEC-ja.md §6.2): made by HyperZebra's export from its own shaders. The\n")
			.append("// stack's 3D materials include this (HZShading3D gives them their render modes and textures first).\n")
			.append("// Not to be changed here: the export writes it again.\n")
			.append("global uniform sampler2D hz_frame3d : filter_nearest;\n")
			.append("global uniform sampler2D hz_shadow0 : filter_nearest;\nglobal uniform sampler2D hz_shadow1 : filter_nearest;\n")
			.append("global uniform sampler2D hz_shadow2 : filter_nearest;\nglobal uniform sampler2D hz_shadow3 : filter_nearest;\n")
			.append("uniform vec4 D[").append(Shading3DWgsl.DRAW_VEC4S).append("];\n")
			.append("varying vec3 vWpos;\nvarying vec3 vNrm;\nvarying vec2 vUv;\nvarying vec4 vTan;\nvarying vec3 vOpos;\nvarying vec3 vOnrm;\nvarying vec2 vShadow;\n")
			.append("// the frame's row: the card's 0, a scene3D window's its own (the runtime's HZView3D)\n")
			.append("uniform int hz_frame_row = 0;\n")
			.append("vec4 hzFrame(int i) { return texelFetch(hz_frame3d, ivec2(i, hz_frame_row), 0); }\n")
			.append("// the shadow view a camera draws (its layers 17-20), -1: a camera of the card's\n")
			.append("int hzShadowView(uint cl) { return (cl & 65536u) != 0u ? 0 : (cl & 131072u) != 0u ? 1 : (cl & 262144u) != 0u ? 2 : (cl & 524288u) != 0u ? 3 : -1; }\n");
		b.append(f.strip()).append('\n');
		b.append(VERTEX);
		return b.toString();
	}

	/** vertex(): Shading3DGlsl.VERTEX with Godot's matrices and vertex values */
	static final String VERTEX = """
		void vertex() {
			vec4 wp = MODEL_MATRIX * vec4(VERTEX, 1.0);
			vec3 wn = MODEL_NORMAL_MATRIX * NORMAL;
			if (D[15].y > 0.5) { // a shader's offset (SoftwareRenderer3D.offset)
				HzIn hin;
				hin.uv = UV + D[14].zw; hin.uv2 = hin.uv;
				hin.position = VERTEX; hin.worldPosition = wp.xyz;
				hin.objectNormal = hzUnit(NORMAL); hin.worldNormal = hzUnit(wn);
				hin.viewDirection = vec3(0.0); hin.viewNormal = vec3(0.0);
				hin.vertexColor = vec3(1.0); hin.time = hzFrame(%LK% + 1).w;
				hin.baseColor = vec3(0.0); hin.alpha = 0.0; hin.metallic = 0.0; hin.roughness = 0.0; hin.emissive = vec3(0.0);
				hin.occlusion = 0.0; hin.normal = vec3(0.0); hin.materialColor = D[8].xyz;
				hin.lightDirection = vec3(0.0, 1.0, 0.0); hin.lightColor = vec3(0.0); hin.lightShadow = 1.0; hin.ambientLight = vec3(0.0);
				wp = vec4(wp.xyz + hzOffset(int(D[15].y), hin), 1.0);
			}
			int hzSv = hzShadowView(CAMERA_VISIBLE_LAYERS);
			if (hzSv >= 0) {
				// a shadow view: where the light's view·projection puts it, its depth there; the order of depths Godot's camera's
				int k = %SA% + 4 * hzSv;
				vec4 lp = mat4(hzFrame(k), hzFrame(k + 1), hzFrame(k + 2), hzFrame(k + 3)) * wp;
				vec4 gp = PROJECTION_MATRIX * VIEW_MATRIX * wp;
				vShadow = vec2(lp.z, lp.w);
				// up as Godot's projection has it (a render target's turned over), so that its culling sees the faces' turn
				POSITION = vec4(lp.x, PROJECTION_MATRIX[1][1] < 0.0 ? -lp.y : lp.y, gp.z / gp.w * lp.w, lp.w);
			} else {
				// the card's views: x, which way up the shadow views' rows go (as above)
				vShadow = vec2(PROJECTION_MATRIX[1][1] < 0.0 ? -1.0 : 1.0, 1.0);
				POSITION = PROJECTION_MATRIX * VIEW_MATRIX * wp;
			}
			vWpos = wp.xyz;
			vNrm = wn;
			vUv = UV;
			float hand = dot(cross(NORMAL, TANGENT), BINORMAL) < 0.0 ? -1.0 : 1.0;
			if (determinant(mat3(MODEL_MATRIX)) < 0.0) hand = -hand;
			vTan = vec4((MODEL_MATRIX * vec4(TANGENT, 0.0)).xyz, hand);
			vOpos = VERTEX;
			vOnrm = NORMAL;
		}
		""".replace("%LK%", Integer.toString(Shading3DWgsl.LOOK_AT)).replace("%SA%", Integer.toString(Shading3DWgsl.SHADOW_AT));

	/** The shadow views Godot draws (a sampler each) */
	static final int MAX_GODOT_SHADOW_VIEWS = 4;

	/** fragment() in a shadow view: the depth (0..1) as 24 bits of the colour; see-through ones cast none (SoftwareRenderer3D) */
	static final String SHADOW_PASS = """
			if (hzShadowView(CAMERA_VISIBLE_LAYERS) >= 0) {
				#ifdef HZ_BLEND
				discard;
				#endif
				float hzN = floor(clamp(vShadow.x / vShadow.y, 0.0, 1.0) * 16777215.0 + 0.5);
				float hzR = floor(hzN / 65536.0);
				float hzG = floor((hzN - hzR * 65536.0) / 256.0);
				ALBEDO = vec3(hzR, hzG, hzN - hzR * 65536.0 - hzG * 256.0) / 255.0;
			} else {
		""";

	/** The else of SHADOW_PASS closed at the end of the function (fragment() may not return) */
	static String closeElse(String s, String head) {
		int i = s.indexOf(head);
		int depth = 0;
		for (int k = s.indexOf('{', i); k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			else if (c == '}' && --depth == 0) return s.substring(0, k) + "}\n" + s.substring(k);
		}
		throw new IllegalStateException("Shading3DGlsl: " + head + " has no end");
	}

	/** shadowLit (Shading3DGlsl's) reading the shadow views' textures: 3x3 texels round the point, nearest, compared */
	static final String SHADOW_LIT = """
		float hzShadowDepth(int s, ivec2 t) {
			vec3 c = s == 0 ? texelFetch(hz_shadow0, t, 0).rgb : s == 1 ? texelFetch(hz_shadow1, t, 0).rgb
				: s == 2 ? texelFetch(hz_shadow2, t, 0).rgb : texelFetch(hz_shadow3, t, 0).rgb;
			vec3 b = floor(c * 255.0 + 0.5);
			return (b.r * 65536.0 + b.g * 256.0 + b.b) / 16777215.0;
		}
		float shadowLit(int s, vec3 wpos, float ndl, float up) {
			if (s < 0 || s >= %MGS%) return 1.0;
			int k = %SA% + 4 * s;
			vec4 vp = F[%VP% + s];
			vec4 lp = mat4(F[k], F[k + 1], F[k + 2], F[k + 3]) * vec4(wpos, 1.0);
			float slope = 1.0 - clamp(ndl, 0.0, 1.0);
			float refd;
			if (vp.x > 0.5) {
				float lw = lp.w;
				if (lw <= 1e-6) return 1.0;
				lp = vec4(lp.xyz / lw, 1.0);
				float biasLinear = lw * (F[%SP% + 1].y + F[%SP% + 1].z * slope);
				refd = lp.z - biasLinear * vp.z * vp.y / ((vp.z - vp.y) * lw * lw);
			} else {
				refd = lp.z - (F[%SP%].z + F[%SP%].w * slope);
			}
			vec2 uv = vec2(lp.x * 0.5 + 0.5, lp.y * up * 0.5 + 0.5);
			if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0 || lp.z > 1.0) return 1.0;
			float size = 1.0 / F[%SP%].y;
			vec2 cell = floor(uv * size);
			float lit = 0.0;
			for (int oy = -1; oy <= 1; oy++) {
				for (int ox = -1; ox <= 1; ox++) {
					vec2 t = clamp(cell + vec2(float(ox), float(oy)), vec2(0.0), vec2(size - 1.0));
					lit += refd <= hzShadowDepth(s, ivec2(t)) ? 1.0 : 0.0;
				}
			}
			return lit / 9.0;
		}
		""".replace("%MGS%", Integer.toString(MAX_GODOT_SHADOW_VIEWS));

	/** Shading3DGlsl.COLOUR with step() for its comparisons (a bool vector made a number vector) and the picture's size given */
	static String colour() {
		String c = Shading3DGlsl.COLOUR;
		c = swap(c, "vec3(lessThanEqual(c, vec3(0.04045)))", "step(c, vec3(0.04045))");
		c = swap(c, "vec3(lessThanEqual(c, vec3(0.0031308)))", "step(c, vec3(0.0031308))");
		c = swap(c, "vec3(greaterThan(c, vec3(0.0)))", "(vec3(1.0) - step(c, vec3(0.0)))");
		c = swap(c, "vec3 grade(vec3 c0, vec2 at) {", "vec3 grade(vec3 c0, vec2 at, vec2 size) {");
		c = swap(c, "vec2 size = vec2(F[%LK% + 2].w, F[%LK% + 3].w);\n", "");
		return c;
	}

	/** The layout's numbers (Shading3DGlsl.sources) */
	static String numbers(String s) {
		return s.replace("%FRAME%", String.valueOf(Shading3DWgsl.FRAME_VEC4S)).replace("%DRAW%", String.valueOf(Shading3DWgsl.DRAW_VEC4S))
			.replace("%ML%", String.valueOf(Shading3DWgsl.MAX_LIGHTS)).replace("%SA%", String.valueOf(Shading3DWgsl.SHADOW_AT)).replace("%SP%", String.valueOf(Shading3DWgsl.SHADOW_PARAMS))
			.replace("%VP%", String.valueOf(Shading3DWgsl.VIEW_PARAMS)).replace("%LK%", String.valueOf(Shading3DWgsl.LOOK_AT));
	}

	/** F[expression] → hzFrame(expression) (no brackets inside one) */
	static String frame(String s) {
		StringBuilder b = new StringBuilder();
		int at = 0;
		while (true) {
			int i = s.indexOf("F[", at);
			if (i < 0) break;
			if (i > 0 && (Character.isLetterOrDigit(s.charAt(i - 1)) || s.charAt(i - 1) == '_')) { b.append(s, at, i + 2); at = i + 2; continue; }
			int j = s.indexOf(']', i);
			if (j < 0 || s.substring(i + 2, j).contains("[")) throw new IllegalStateException("a frame value the export cannot read: " + s.substring(i, Math.min(s.length(), i + 40)));
			b.append(s, at, i).append("hzFrame(").append(s, i + 2, j).append(')');
			at = j + 1;
		}
		return b.append(s.substring(at)).toString();
	}

	private static String cut(String s, String what) { return swap(s, what, ""); }

	/** One text put for another that must be there (the GLSL changed: this must be looked at again) */
	static String swap(String s, String what, String with) {
		int i = s.indexOf(what);
		if (i < 0) {
			String trimmed = what.strip();
			int k = s.indexOf(trimmed);
			if (k < 0) throw new IllegalStateException("Shading3DGlsl changed: no \"" + trimmed + "\" (GodotShading3D must follow it)");
			return s.substring(0, k) + with.strip() + s.substring(k + trimmed.length());
		}
		return s.substring(0, i) + with + s.substring(i + what.length());
	}

	/** A whole function (from its first line to its closing brace) put for another */
	static String function(String s, String head, String with) {
		int i = s.indexOf(head);
		if (i < 0) throw new IllegalStateException("Shading3DGlsl changed: no \"" + head + "\" (GodotShading3D must follow it)");
		int depth = 0;
		for (int k = s.indexOf('{', i); k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			else if (c == '}' && --depth == 0) return s.substring(0, i) + with + s.substring(k + 1);
		}
		throw new IllegalStateException("Shading3DGlsl: " + head + " has no end");
	}

	/**
	 * The runtime's table of the shaders, by id (JSON): name, lighting (pbr, unlit, toon, add), see-through, moving by
	 * itself, needs tangents, the number parameters (name, default, min, max) and the colour (its name and default sRGB, or
	 * none) - what Shaders3D answers about a shader, for HZShading3D to fill a material's D[15..19] as drawUniform does.
	 */
	static String table(ShaderGraph3D[] graphs) {
		StringBuilder b = new StringBuilder("{\n  \"builtin\": ").append(Shaders3D.BUILTIN).append(",\n  \"shaders\": [");
		for (int id = 0; id < graphs.length; id++) {
			ShaderGraph3D g = id == 0 ? null : graphs[id];
			b.append(id == 0 ? "\n    " : ",\n    ").append('{');
			b.append("\"id\": ").append(id).append(", \"name\": ").append(GodotExport.Json.quote(id == 0 ? "standard" : g == null ? "" : g.id));
			if (g != null) {
				b.append(", \"lighting\": ").append(GodotExport.Json.quote(ShaderGraph3D.LIGHTINGS[g.lighting]));
				if (g.seeThrough) b.append(", \"seeThrough\": true");
				if (g.moving()) b.append(", \"moving\": true");
				if (g.needsTangents()) b.append(", \"tangents\": true");
				List<String> ps = new ArrayList<>();
				for (ShaderGraph3D.Param p : g.numbers())
					ps.add("[" + GodotExport.Json.quote(p.name) + ", " + num(p.def) + ", " + num(p.min) + ", " + num(p.max) + "]");
				b.append(", \"params\": [").append(String.join(", ", ps)).append(']');
				ShaderGraph3D.Param c = g.colour();
				if (c != null) b.append(", \"colour\": [").append(GodotExport.Json.quote(c.name)).append(", ").append(c.rgb & 0xffffff).append(']');
				if (g.plain() && g.lighting != ShaderGraph3D.ADD) b.append(", \"canBeDefault\": true");
			}
			b.append('}');
		}
		return b.append("\n  ]\n}\n").toString();
	}

	static String num(float f) {
		if (!Float.isFinite(f)) return f > 0 ? "1e30" : f < 0 ? "-1e30" : "0";
		if (f == Math.rint(f) && Math.abs(f) < 1e9) return Long.toString((long) f);
		return Float.toString(f).toLowerCase(Locale.ROOT);
	}
}
