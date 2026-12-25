/**
 * The GLSL ES 3.00 of the browser's VR drawing (web/scene3d-gl.js): WebXR draws only into a WebGL layer, so a headset sees the
 * scene through this (the card's pictures stay WebGPU's or Java's: no WebGL 2 backend). It is {@link Shading3DWgsl}'s shader line for line - the same uniforms (Frame as a uniform block
 * of FRAME_VEC4S vec4s, a draw as DRAW_VEC4S vec4s), the same vertex buffer, the same formula as {@link Shading3D#shade} -
 * change them together. What differs is only GL's:
 * <ul>
 * <li>Clip depth runs -1..1 in GL, 0..1 in WebGPU, where the view·projection and the shadow views are made: {@code uZFix} 1
 *     moves a WebGPU depth into GL's (the card's pictures, every shadow view); 0 for a projection made for GL (WebXR's).
 *     A shadow map so stores the WebGPU depth, as the comparison in shadowLit expects.</li>
 * <li>GL's textures and viewports count rows from the bottom: the shadow tile and the point in it are read upward
 *     ({@code lp.y * 0.5 + 0.5}), and a picture read back is turned the right way up by the page.</li>
 * </ul>
 * What a headset's frame rate hangs on (measured with Hozuki Night's shrine, 2026-12-15: 14.6 → 5.0 ms a frame of two eyes):
 * <ul>
 * <li>Every loop's count is a constant, left with a break at the real one. The browsers' WebGL on Apple's graphics (ANGLE) puts
 *     a volatile variable into each loop it cannot prove to end, and the whole shader then runs about three times slower -
 *     one {@code k < count} anywhere is enough.</li>
 * <li>{@code HZ_WHOLE} (a #define scene3d-gl.js puts in) leaves out every {@code discard}: for the draws nothing is cut from
 *     ({@link ShaderCode3D}: hzCuts). With one in the shader the graphics card cannot skip the pixels another draw hides.</li>
 * </ul>
 */
final class Shading3DGlsl {
	private Shading3DGlsl(){}

	private static final String HEAD="""
		#version 300 es
		precision highp float;
		precision highp int;
		precision highp sampler2D;
		precision highp sampler2DShadow;
		layout(std140) uniform Frame { vec4 F[%FRAME%]; };
		uniform vec4 D[%DRAW%];
		""";

	static final String VERTEX=HEAD+"""
		uniform int uZFix;
		layout(location = 0) in vec3 aPos;
		layout(location = 1) in vec3 aNrm;
		layout(location = 2) in vec2 aUv;
		layout(location = 3) in vec4 aTan;
		out vec3 vWpos;
		out vec3 vNrm;
		out vec2 vUv;
		out vec4 vTan;
		out vec3 vOpos;
		out vec3 vOnrm;
		vec3 hzUnit(vec3 v) { float l = length(v); return l > 0.0 ? v / l : v; }
		%HZV%
		void main() {
			mat4 w = mat4(D[0], D[1], D[2], D[3]);
			mat4 nm = mat4(D[4], D[5], D[6], D[7]);
			mat4 vp = mat4(F[0], F[1], F[2], F[3]);
			vec4 wp = w * vec4(aPos, 1.0);
			vec3 wn = (nm * vec4(aNrm, 0.0)).xyz;
			if (D[15].y > 0.5) { // a shader's offset (SoftwareRenderer3D.offset)
				HzIn hin;
				hin.uv = aUv + D[14].zw; hin.uv2 = hin.uv;
				hin.position = aPos; hin.worldPosition = wp.xyz;
				hin.objectNormal = hzUnit(aNrm); hin.worldNormal = hzUnit(wn);
				hin.viewDirection = vec3(0.0); hin.viewNormal = vec3(0.0);
				hin.vertexColor = vec3(1.0); hin.time = F[%LK% + 1].w;
				hin.baseColor = vec3(0.0); hin.alpha = 0.0; hin.metallic = 0.0; hin.roughness = 0.0; hin.emissive = vec3(0.0);
				hin.occlusion = 0.0; hin.normal = vec3(0.0); hin.materialColor = D[8].xyz;
				hin.lightDirection = vec3(0.0, 1.0, 0.0); hin.lightColor = vec3(0.0); hin.lightShadow = 1.0; hin.ambientLight = vec3(0.0);
				wp = vec4(wp.xyz + hzOffset(int(D[15].y), hin), 1.0);
			}
			vec4 clip = vp * wp;
			if (uZFix == 1) clip.z = clip.z * 2.0 - clip.w;
			gl_Position = clip;
			vWpos = wp.xyz;
			vNrm = wn;
			vUv = aUv;
			vTan = vec4((w * vec4(aTan.xyz, 0.0)).xyz, aTan.w * (D[11].w > 0.5 ? -1.0 : 1.0));
			vOpos = aPos;
			vOnrm = aNrm;
		}
		""";

	/** the shadow map: the casters' depths seen from shadow view uView (a WebGPU depth, as shadowLit compares) */
	static final String SHADOW_VERTEX=HEAD+"""
		uniform int uView;
		layout(location = 0) in vec3 aPos;
		void main() {
			mat4 w = mat4(D[0], D[1], D[2], D[3]);
			int k = %SA% + 4 * uView;
			mat4 lvp = mat4(F[k], F[k + 1], F[k + 2], F[k + 3]);
			vec4 c = lvp * (w * vec4(aPos, 1.0));
			c.z = c.z * 2.0 - c.w;
			gl_Position = c;
		}
		""";
	static final String SHADOW_FRAGMENT="""
		#version 300 es
		precision mediump float;
		out vec4 o;
		void main() { o = vec4(0.0); }
		""";

	static final String FRAGMENT=HEAD+"""
		uniform sampler2D tBase;
		uniform sampler2D tMR;
		uniform sampler2D tNormal;
		uniform sampler2D tOcc;
		uniform sampler2D tEm;
		uniform sampler2DShadow tShadow;
		in vec3 vWpos;
		in vec3 vNrm;
		in vec2 vUv;
		in vec4 vTan;
		in vec3 vOpos;
		in vec3 vOnrm;
		out vec4 outColor;
		%DITHER%
		int cubeFace(vec3 d) {
			vec3 a = abs(d);
			if (a.x >= a.y && a.x >= a.z) return d.x >= 0.0 ? 0 : 1;
			if (a.y >= a.z) return d.y >= 0.0 ? 2 : 3;
			return d.z >= 0.0 ? 4 : 5;
		}

		float shadowLit(int s, vec3 wpos, float ndl) {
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
			vec2 uv = vec2(lp.x * 0.5 + 0.5, lp.y * 0.5 + 0.5);
			if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0 || lp.z > 1.0) return 1.0;
			float size = 1.0 / F[%SP%].y;
			int tiles = int(F[%SP% + 1].x);
			vec2 tile = vec2(float(s % tiles), float(s / tiles)) * size;
			vec2 cell = floor(uv * size);
			float lit = 0.0;
			for (int oy = -1; oy <= 1; oy++) {
				for (int ox = -1; ox <= 1; ox++) {
					vec2 t = clamp(cell + vec2(float(ox), float(oy)), vec2(0.0), vec2(size - 1.0));
					lit += textureLod(tShadow, vec3((tile + t + 0.5) / (size * float(tiles)), refd), 0.0);
				}
			}
			return lit / 9.0;
		}

		%COLOUR%

		vec3 hzUnit(vec3 v) { float l = length(v); return l > 0.0 ? v / l : v; }
		%HZF%

		void main() {
			vec2 uvm = vUv + D[14].zw;
			float ts = 1.0 / max(D[14].y, 0.001);
			vec3 bw = vNrm * vNrm; bw = bw * bw; bw = bw / max(bw.x + bw.y + bw.z, 1e-4);
			vec4 texBase = vec4(1.0), texMR = vec4(1.0), texN = vec4(1.0), texOcc = vec4(1.0), texEm = vec4(1.0);
			if (D[12].x > 0.5) { // (only the textures the material has are read: the draw's own numbers say, the same for each pixel)
				if (D[14].x > 0.5) texBase = texture(tBase, vWpos.zy * ts) * bw.x + texture(tBase, vWpos.xz * ts) * bw.y + texture(tBase, vWpos.xy * ts) * bw.z;
				else texBase = texture(tBase, uvm);
			}
			if (D[12].y > 0.5) texMR = texture(tMR, uvm);
			if (D[12].z > 0.5) texN = texture(tNormal, uvm);
			if (D[12].w > 0.5) texOcc = texture(tOcc, uvm);
			if (D[13].x > 0.5) texEm = texture(tEm, uvm);
			vec3 faceN = cross(dFdx(vWpos), dFdy(vWpos));

			vec4 base = D[8];
			if (D[12].x > 0.5) base = vec4(base.rgb * toLinear(texBase.rgb), base.a * texBase.a);
			bool cut = D[11].y > 0.5 && base.a < D[10].w;

			vec3 eye = F[4].xyz;
			vec3 fwd = F[5].xyz;
			vec3 v;
			float dist;
			if (F[4].w > 0.5) { v = -fwd; dist = dot(vWpos - eye, fwd); }
			else { v = eye - vWpos; dist = length(v); if (dist > 0.0) v = v / dist; }

			vec3 n = vNrm;
			if (D[11].z > 0.5) n = dot(faceN, vNrm) < 0.0 ? -faceN : faceN;
			float nl = length(n);
			if (nl > 0.0) n = n / nl;
			if (!gl_FrontFacing) n = -n;
			vec3 gn = n;
			vec3 tt = vec3(0.0);
			vec3 tb = vec3(0.0);
			bool frame = false;
			if (D[12].z > 0.5 || D[15].w > 0.5) {
				vec3 t = vTan.xyz;
				float hand = vTan.w < 0.0 ? -1.0 : 1.0;
				t = t - gn * dot(t, gn);
				float tl = length(t);
				if (tl > 0.0) { tt = t / tl; tb = cross(gn, tt) * hand; frame = true; }
			}
			vec3 m = vec3(0.0, 0.0, 1.0);
			if (D[12].z > 0.5 && frame) {
				m = vec3((texN.x * 2.0 - 1.0) * D[10].y, (texN.y * 2.0 - 1.0) * D[10].y, texN.z * 2.0 - 1.0);
				vec3 s = tt * m.x + tb * m.y + gn * m.z;
				float sl = length(s);
				if (sl > 0.0) n = s / sl;
			}

			float metallic = D[9].w;
			float rough = D[10].x;
			float occ = 1.0;
			if (D[12].y > 0.5) { rough = rough * texMR.y; metallic = metallic * texMR.z; }
			if (D[12].w > 0.5) occ = 1.0 + D[10].z * (texOcc.x - 1.0);
			vec3 em = D[9].xyz;
			if (D[13].x > 0.5) em = em * toLinear(texEm.rgb);

			// the shader (ShaderGraph3D, SoftwareRenderer3D the same): the material's values in, the surface out
			HzIn hin;
			hin.uv = uvm; hin.uv2 = uvm; hin.position = vOpos; hin.worldPosition = vWpos; hin.objectNormal = hzUnit(vOnrm);
			hin.worldNormal = n; hin.viewDirection = v;
			vec3 right = vec3(F[7].w, F[8].z, F[8].w);
			hin.viewNormal = vec3(dot(n, right), dot(n, cross(right, fwd)), -dot(n, fwd));
			hin.vertexColor = vec3(1.0); hin.time = F[%LK% + 1].w;
			hin.baseColor = base.rgb; hin.alpha = base.a; hin.metallic = metallic; hin.roughness = rough; hin.emissive = em;
			hin.occlusion = occ; hin.normal = m; hin.materialColor = D[8].xyz;
			hin.lightDirection = vec3(0.0, 1.0, 0.0); hin.lightColor = vec3(0.0); hin.lightShadow = 1.0; hin.ambientLight = vec3(0.0);
			if (hzReadsLight(int(D[15].y))) {
				// the key light (Shading3D.keyLight at the draw's origin, keyLightAt at the point, by the normal before the graph's)
				vec3 ko = D[3].xyz;
				int kn = int(F[5].w);
				int kb = -1;
				float most = -1.0;
				for (int k = 0; k < %ML%; k++) {
					if (k >= kn) break;
					vec4 ka = F[9 + 4 * k];
					vec3 kr = F[10 + 4 * k].xyz;
					if (ka.w > 0.5) { vec3 kd = ka.xyz - ko; kr = kr / max(dot(kd, kd), 1e-4); }
					float ks = kr.x + kr.y + kr.z;
					if (ks > most) { most = ks; kb = k; }
				}
				if (kb >= 0) {
					vec4 ka = F[9 + 4 * kb];
					vec4 kc = F[10 + 4 * kb];
					vec3 kl = ka.xyz;
					float katt = 1.0;
					if (ka.w > 0.5) {
						kl = ka.xyz - vWpos;
						float kd2 = dot(kl, kl);
						float kd = sqrt(kd2);
						if (kd > 0.0) kl = kl / kd;
						katt = 1.0 / max(kd2, 1e-4);
						if (kc.w > 0.0) { float q = kd / kc.w; q = q * q; q = 1.0 - q * q; katt = katt * (q > 0.0 ? q * q : 0.0); }
						if (ka.w > 1.5) {
							vec4 sc = F[11 + 4 * kb];
							float t = (-dot(kl, sc.xyz) - sc.w) / max(1e-4, F[12 + 4 * kb].x - sc.w);
							t = clamp(t, 0.0, 1.0);
							katt = katt * t * t;
						}
					}
					hin.lightDirection = kl; hin.lightColor = kc.xyz * katt;
					float kndl = dot(n, kl);
					vec4 ksv = F[12 + 4 * kb];
					int ksh = int(ksv.y);
					if (ksh >= 0 && kndl > 0.0) {
						if (ksv.z > 5.5) ksh = ksh + cubeFace(vWpos - ka.xyz);
						hin.lightShadow = shadowLit(ksh, vWpos, kndl);
					}
				}
				hin.ambientLight = F[6].xyz * (F[%LK% + 3].xyz + (F[%LK% + 2].xyz - F[%LK% + 3].xyz) * (0.5 + 0.5 * n.y));
			}
			HzSurf sf = hzSurface(int(D[15].y), hin);
			if (cut || !(sf.keep >= 0.5)) discard;
			base = vec4(sf.baseColor, sf.alpha);
			metallic = sf.metallic; rough = sf.roughness; em = sf.emissive; occ = sf.occlusion;
			if (D[15].w > 0.5 && frame) {
				vec3 s = tt * sf.normal.x + tb * sf.normal.y + gn * sf.normal.z;
				float sl = length(s);
				if (sl > 0.0) n = s / sl;
			}
			float lighting = D[15].z;
			bool toonLit = lighting == 2.0;
			float bands = clamp(floor(sf.toonBands + 0.5), 1.0, 8.0);
			bool unlit = D[11].x > 0.5 || lighting == 1.0 || lighting == 3.0;

			vec3 c;
			if (unlit) c = base.rgb;
			else {
				float mm = clamp(metallic, 0.0, 1.0);
				vec3 diffuse = base.rgb * (1.0 - mm);
				vec3 f0 = vec3(0.04) + (base.rgb - vec3(0.04)) * mm;
				float r = clamp(rough, 0.04, 1.0);
				float r2 = r * r;
				float s = max(1.0, 2.0 / (r2 * r2) - 2.0);
				float norm = (s + 8.0) / 8.0;
				vec3 amb = F[6].xyz * (F[%LK% + 3].xyz + (F[%LK% + 2].xyz - F[%LK% + 3].xyz) * (0.5 + 0.5 * n.y));
				c = amb * (diffuse + f0) * occ;
				if (D[13].z >= 0.0) {
					f0 = vec3(min(1.0, D[13].z)); s = clamp(D[13].w, 1.0, 1000.0); norm = 1.0;
					c = amb * diffuse * occ;
				}
				int count = int(F[5].w);
				for (int k = 0; k < %ML%; k++) {
					if (k >= count) break;
					vec4 a = F[9 + 4 * k];
					vec4 b = F[10 + 4 * k];
					vec3 l;
					float att = 1.0;
					if (a.w > 0.5) {
						l = a.xyz - vWpos;
						float d2 = dot(l, l);
						float d = sqrt(d2);
						if (d > 0.0) l = l / d;
						att = 1.0 / max(d2, 1e-4);
						if (b.w > 0.0) { float q = d / b.w; q = q * q; q = 1.0 - q * q; att = att * (q > 0.0 ? q * q : 0.0); }
						if (a.w > 1.5) {
							vec4 sc = F[11 + 4 * k];
							float cosInner = F[12 + 4 * k].x;
							float t = (-dot(l, sc.xyz) - sc.w) / max(1e-4, cosInner - sc.w);
							t = clamp(t, 0.0, 1.0);
							att = att * t * t;
						}
					} else l = a.xyz;
					float ndl = dot(n, l);
					if (toonLit && att > 0.0) {
						float lt = 1.0;
						vec4 sv0 = F[12 + 4 * k];
						int sh0 = int(sv0.y);
						if (sh0 >= 0 && ndl > 0.0) {
							if (sv0.z > 5.5) sh0 = sh0 + cubeFace(vWpos - a.xyz);
							lt = shadowLit(sh0, vWpos, ndl);
						}
						float q = clamp(ndl, 0.0, 1.0) * lt;
						float fq = q * bands;
						float fi = floor(fq);
						float band = min(1.0, (fi + smoothstep(0.0, max(sf.toonSoftness, 1e-4), fq - fi)) / bands);
						c = c + diffuse * b.xyz * ((sf.shadowColor + (vec3(1.0) - sf.shadowColor) * band) * att);
						if (sf.toonHighlight > 0.0 && q > 0.0) {
							vec3 th = l + v;
							float thl = length(th);
							float tndh = 0.0;
							if (thl > 0.0) tndh = max(0.0, dot(n, th) / thl);
							float gloss = 1.0 - clamp(rough, 0.0, 1.0);
							float hh = smoothstep(1.0 - sf.toonHighlight - 0.01, 1.0 - sf.toonHighlight + 0.01, tndh) * 0.7 * att * gloss * gloss;
							c = c + (vec3(1.0) + (base.rgb - vec3(1.0)) * mm) * b.xyz * hh;
						}
						continue;
					}
					if (ndl <= 0.0 || att <= 0.0) continue;
					vec3 h = l + v;
					float hl = length(h);
					float ndh = 0.0;
					if (hl > 0.0) ndh = max(0.0, dot(n, h) / hl);
					float spec = norm * pow(ndh, s);
					float lit = 1.0;
					vec4 sv = F[12 + 4 * k];
					int sh = int(sv.y);
					if (sh >= 0) {
						if (sv.z > 5.5) sh = sh + cubeFace(vWpos - a.xyz);
						lit = shadowLit(sh, vWpos, ndl);
					}
					float k2 = ndl * att * lit;
					if (D[15].x > 0.5) { // toon (Shading3D.shade)
						float steps = D[15].x;
						k2 = min(1.0, ceil(ndl * lit * steps - 0.001) / steps) * att;
						spec = spec > 0.5 ? 1.0 : 0.0;
					}
					c = c + (diffuse + f0 * spec) * b.xyz * k2;
				}
			}
			if (toonLit && !unlit && sf.toonRim > 0.0) c = c + base.rgb * (sf.toonRim * smoothstep(0.62, 0.68, 1.0 - max(dot(n, v), 0.0)));
			if (!unlit && sf.pigment != 0.0) { // a shader's pigment (Shading3D.pigmented)
				vec3 pk = clamp(c, vec3(0.0), vec3(1.0));
				c = max(c - (pk - pk * pk) * sf.pigment, vec3(0.0));
			}
			c = c + em;
			if (F[6].w > 0.5 && D[11].x < 1.5) {
				float f = clamp((dist - F[8].x) / (F[8].y - F[8].x), 0.0, 1.0);
				// (what is added - blended, lighting add - fades to black: Shading3D.shade)
				vec3 fogTo = D[13].y > 0.5 && lighting == 3.0 ? vec3(0.0) : F[7].xyz;
				c = c + (fogTo - c) * f;
			}
			c = grade(c, gl_FragCoord.xy);
			outColor = dithered(vec4(toSrgb(c), D[13].y > 0.5 ? clamp(base.a, 0.0, 1.0) : 1.0));
		}
		""";

	/**
	 * The particles (Shading3DWgsl's vsParticle and fsParticle line for line; PARTICLE-3D-SPEC-ja.md §7): the same instances
	 * (Particles3D.FLOATS floats, the colour an unsigned int), the emitter's uniform in D[0..2]. What only GL has:
	 * {@code uEye} (w 1) the place they face instead of the camera's - a headset's two eyes' middle, so both eyes see the same
	 * square (§7.1); {@code uAhead} seconds each is moved on along its velocity - a headset draws more often than the steps come
	 * (§7.2; 0 elsewhere). The corner is the vertex's number: 6 vertices an instance, drawArraysInstanced.
	 */
	static final String PARTICLE_VERTEX=HEAD+"""
		uniform int uZFix;
		uniform vec4 uEye;
		uniform float uAhead;
		layout(location = 0) in vec3 aPos;
		layout(location = 1) in vec3 aVel;
		layout(location = 2) in vec2 aSt;
		layout(location = 3) in uint aRgba;
		layout(location = 4) in vec3 aSfd;
		out vec2 vUv;
		flat out vec4 vCol;
		%COLOUR%
		void main() {
			const vec2 corner[6] = vec2[6](vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(0.0, 1.0), vec2(1.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 1.0));
			vec2 uv = corner[gl_VertexID % 6];
			float sx = uv.x * 2.0 - 1.0;
			float sy = 1.0 - uv.y * 2.0;
			float half_ = aSt.x * 0.5;
			vec3 pos = aPos + aVel * uAhead;
			vec3 fwd = F[5].xyz;
			bool own = uEye.w > 0.5 || D[2].w > 0.5;
			vec3 eye = uEye.w > 0.5 ? uEye.xyz : D[2].w > 0.5 ? D[2].xyz : F[4].xyz;
			int facing = int(D[0].z + 0.5);
			vec3 t;
			if (F[4].w > 0.5 && !own) t = -fwd;
			else { t = eye - pos; float l = length(t); t = l > 1e-6 ? t / l : -fwd; }
			vec3 wp = pos;
			bool done = false;
			if (facing == 2) {
				float c = cos(aSt.y);
				float s = sin(aSt.y);
				wp = pos + vec3(c, 0.0, -s) * (sx * half_) - vec3(s, 0.0, c) * (sy * half_);
				done = true;
			}
			if (facing == 1) {
				float sp = length(aVel);
				if (sp > 1e-4) {
					vec3 a = aVel / sp;
					vec3 s = cross(a, t);
					float sl = length(s);
					if (sl > 1e-4) {
						s = s / sl;
						float along = half_ * (1.0 + aSt.y * sp);
						wp = pos + s * (sx * half_) + a * (sy * along);
						done = true;
					}
				}
			}
			if (!done) {
				vec3 r = vec3(t.z, 0.0, -t.x);
				float rl = length(r);
				if (rl < 1e-3) { r = vec3(F[7].w, F[8].z, F[8].w); rl = length(r); }
				r = r / max(rl, 1e-6);
				vec3 u = cross(t, r);
				if (facing == 3) u = vec3(0.0, 1.0, 0.0);
				float turn = facing == 0 ? aSt.y : 0.0;
				float c = cos(turn);
				float s = sin(turn);
				vec3 ax = (r * c + u * s) * half_;
				vec3 bx = (u * c - r * s) * half_;
				wp = pos + ax * sx + bx * sy;
			}
			vec4 clip = mat4(F[0], F[1], F[2], F[3]) * vec4(wp, 1.0);
			if (uZFix == 1) clip.z = clip.z * 2.0 - clip.w;
			gl_Position = clip;
			float cols = max(D[0].x, 1.0);
			float rows = max(D[0].y, 1.0);
			float h = D[0].w;
			float cell = float(int(aSfd.x + 0.5));
			float cy = min(floor(cell / cols), rows - 1.0);
			float cx = cell - floor(cell / cols) * cols;
			vUv = (vec2(cx, cy) + vec2(h) + uv * (1.0 - 2.0 * h)) / vec2(cols, rows);
			uint b = aRgba;
			vec3 rgb = toLinear(vec3(float(b & 255u), float((b >> 8u) & 255u), float((b >> 16u) & 255u)) / 255.0) * D[1].xyz;
			if (F[6].w > 0.5) {
				float f = clamp((aSfd.z - F[8].x) / (F[8].y - F[8].x), 0.0, 1.0);
				rgb = rgb + ((D[1].w > 0.5 ? vec3(0.0) : F[7].xyz) - rgb) * f; // (added ones fade to black)
			}
			vCol = vec4(rgb, float(b >> 24u) / 255.0 * aSfd.y);
		}
		""";
	static final String PARTICLE_FRAGMENT=HEAD+"""
		uniform sampler2D tBase;
		in vec2 vUv;
		flat in vec4 vCol;
		out vec4 outColor;
		%DITHER%
		%COLOUR%
		void main() {
			vec4 tex = texture(tBase, vUv);
			float a = vCol.a * tex.a;
			if (a <= 0.002) discard;
			outColor = dithered(vec4(toSrgb(grade(vCol.rgb * toLinear(tex.rgb), gl_FragCoord.xy)), a));
		}
		""";

	/** sRGB both ways, the grade (Shading3D.grade): the scene's fragments and the particles' share them */
	static final String COLOUR="""
		vec3 toLinear(vec3 c) {
			return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, vec3(lessThanEqual(c, vec3(0.04045))));
		}
		vec3 toSrgb(vec3 l) {
			vec3 c = clamp(l, vec3(0.0), vec3(1.0));
			return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, c * 12.92, vec3(lessThanEqual(c, vec3(0.0031308))));
		}
		float filmic(float x) {
			if (!(x > 0.0)) return 0.0;
			return min(1.0, x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14));
		}
		vec3 grade(vec3 c0, vec2 at) {
			vec4 m = F[%LK%];
			vec4 k = F[%LK% + 1];
			vec3 c = c0 * m.xyz;
			if (m.w > 0.5) c = vec3(filmic(c.x), filmic(c.y), filmic(c.z));
			if (k.y != 1.0) {
				float l = 0.2126 * c.x + 0.7152 * c.y + 0.0722 * c.z;
				c = max(vec3(0.0), vec3(l) + (c - vec3(l)) * k.y);
			}
			if (k.x != 1.0) c = mix(vec3(0.0), 0.18 * pow(max(c, vec3(1e-30)) / 0.18, vec3(k.x)), vec3(greaterThan(c, vec3(0.0))));
			if (k.z > 0.0) {
				vec2 size = vec2(F[%LK% + 2].w, F[%LK% + 3].w);
				if (size.x > 0.0 && size.y > 0.0) {
					vec2 d = (at / size - 0.5) * 2.0;
					c = c * max(0.0, 1.0 - k.z * dot(d, d) * 0.5);
				}
			}
			return c;
		}
		""";

	/**
	 * The stack's dither3D in WebGL (GL only: WebGPU's and Java's pictures are dithered in Java, Dither3D): a VR eye cannot be
	 * read back, so each fragment takes its dot as it is drawn - Dither3D's ORDERED (its 8x8 Bayer threshold, its luminance),
	 * in dots of uDither.y eye pixels from the view's corner (uDither.zw). Atkinson's error diffusion needs the picture
	 * finished, so a headset shows it ordered too. A dot mostly see-through stays see-through. uDither.x 0: none.
	 */
	static final String DITHER="""
		uniform vec4 uDither;
		uniform vec3 uInk;
		uniform vec3 uPaper;
		const int BAYER[64] = int[64](0,32,8,40,2,34,10,42, 48,16,56,24,50,18,58,26, 12,44,4,36,14,46,6,38, 60,28,52,20,62,30,54,22,
			3,35,11,43,1,33,9,41, 51,19,59,27,49,17,57,25, 15,47,7,39,13,45,5,37, 63,31,55,23,61,29,53,21);
		vec4 dithered(vec4 o) {
			if (uDither.x < 0.5) return o;
			#ifndef HZ_WHOLE
			if (o.a < 0.5) discard;
			#endif
			ivec2 c = ivec2(floor((gl_FragCoord.xy - uDither.zw) / max(uDither.y, 1.0)));
			vec3 b = floor(clamp(o.rgb, 0.0, 1.0) * 255.0 + 0.5);
			int l = int(b.r * 77.0 + b.g * 150.0 + b.b * 29.0) >> 8;
			return vec4(l > BAYER[(c.y & 7) * 8 + (c.x & 7)] * 4 + 1 ? uPaper : uInk, 1.0);
		}
		""";

	/** The background of a dithered eye (scene3d-gl.js): its colour as one dithered fill over the view, behind everything */
	static final String BACKGROUND_VERTEX="""
		#version 300 es
		void main() { vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)); gl_Position = vec4(p * 2.0 - 1.0, 1.0, 1.0); }
		""";
	static final String BACKGROUND_FRAGMENT="""
		#version 300 es
		precision highp float;
		precision highp int;
		uniform vec4 uColor;
		out vec4 outColor;
		%DITHER%
		void main() { outColor = dithered(uColor); }
		""";

	/** FRAGMENT's line that leaves a pixel out (not in a program made with HZ_WHOLE) */
	private static final String CUT="if (cut || !(sf.keep >= 0.5)) discard;";

	/** The shaders with the layout's numbers in: vertex, fragment, shadow vertex, shadow fragment, a dithered eye's background
	 *  vertex and fragment, the particles' vertex and fragment */
	static String[] sources(){ return sources(Shaders3D.GRAPHS); }
	/** The same holding these shaders (by id: the built-in ones and a scene's stack shaders, Shaders3D.graphsFor) */
	static String[] sources(ShaderGraph3D[] graphs){
		String[] out={VERTEX,FRAGMENT,SHADOW_VERTEX,SHADOW_FRAGMENT,BACKGROUND_VERTEX,BACKGROUND_FRAGMENT,PARTICLE_VERTEX,PARTICLE_FRAGMENT};
		out[0]=out[0].replace("%HZV%",ShaderCode3D.glslVertex(graphs).strip());
		out[1]=out[1].replace("%HZF%",ShaderCode3D.glslFragment(graphs).strip()).replace(CUT,"#ifndef HZ_WHOLE\n"+CUT+"\n#endif");
		for(int i=0;i<out.length;i++)out[i]=out[i].replace("%COLOUR%",COLOUR.strip()).replace("%DITHER%",DITHER.strip()).replace("%FRAME%",String.valueOf(Shading3DWgsl.FRAME_VEC4S))
			.replace("%DRAW%",String.valueOf(Shading3DWgsl.DRAW_VEC4S)).replace("%ML%",String.valueOf(Shading3DWgsl.MAX_LIGHTS)).replace("%SA%",String.valueOf(Shading3DWgsl.SHADOW_AT))
			.replace("%SP%",String.valueOf(Shading3DWgsl.SHADOW_PARAMS)).replace("%VP%",String.valueOf(Shading3DWgsl.VIEW_PARAMS))
			.replace("%LK%",String.valueOf(Shading3DWgsl.LOOK_AT));
		return out;
	}
}
