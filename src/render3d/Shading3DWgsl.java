/**
 * The WGSL of the GPU backends (wgpu on the desktop, WebGPU in the browser): the same drawing as {@link SoftwareRenderer3D}
 * and the same formula as {@link Shading3D#shade}, which this follows line for line - change them together.
 * <p>
 * Uniforms are arrays of vec4 so their layout is the same in every language that fills them:
 * <pre>
 * group 0 binding 0, the frame (FRAME_VEC4S):
 *   0-3 view·projection columns          4 eye xyz, orthographic 0/1        5 camera forward xyz, light count
 *   6   ambient rgb, fog on 0/1          7 fog colour rgb (linear), camera right x
 *   8   fog near, fog far, camera right y, z (the particles' fallback: Particles3D.corners)
 *   9+4i light i: [vector xyz (toward the light, or the position), 0 directional / 1 point / 2 spot], [radiance rgb, range],
 *        [a spot's direction xyz (it shines along), cos of its outer cone],
 *        [cos of its inner cone, its first shadow view (-1 none), its views (1; a point light 6, a cube), -]
 *   SHADOW_AT+4v..+3 shadow view v's view·projection columns (Shading3D.MAX_SHADOW_VIEWS of them)
 *   VIEW_PARAMS+v view v: perspective 0/1, near, far, -
 *   SHADOW_PARAMS views (0 none), 1/tile size, bias, slope bias   SHADOW_PARAMS+1 tiles a row, perspective bias, its slope part
 *   LOOK_AT the stack's look (Look3D, Shading3D.grade): [exposure·tint·warmth rgb, filmic 0/1], [contrast, saturation,
 *        vignette, the 3D clock's seconds], [the sky's ambient share rgb, picture width], [the ground's rgb, picture height]
 * The shadow maps are tiles of one depth texture (the atlas: Shading3D.atlasTiles × tileSize); vsShadow draws view v as the
 * instance v (firstInstance), in that tile's viewport.
 * group 0 binding 1 the shadow map (depth), binding 2 its comparison sampler (less-equal, nearest); vsShadow draws the map
 * group 1 binding 0, one draw (DRAW_VEC4S, at a dynamic offset):
 *   0-3 world columns   4-7 normal matrix columns   8 base colour rgba   9 emissive rgb, metallic
 *   10 roughness, normal scale, occlusion strength, cutoff   11 unlit (2: the sky, no fog), cutout, flat, mirrored
 *   12 has base, metallic-roughness, normal, occlusion textures   13 has emissive texture, blended, specular, shininess
 *   14 triplanar 0/1, its metres a repeat, texture offset u, v (moving water)
 *   15 toon steps (the material's own; 0 none), shader (Shaders3D), its lighting (ShaderGraph3D.PBR …), it sets the normal 0/1
 *   16-18 the shader's numbers (ShaderGraph3D.MAX_NUMBERS, four a vec4)   19 its colour rgb (linear), -
 * The shader's graph is ShaderCode3D's hzSurface and hzOffset (in this source at %HZ%).
 * group 2: textures base, metallic-roughness, normal, occlusion, emissive at bindings 0-4, their samplers at 5-9
 *   (a 1x1 white texture where the material has none)
 * </pre>
 * Vertex buffer: position xyz, normal xyz, uv, tangent xyzw (VERTEX_FLOATS floats). The particles (vsParticle, fsParticle;
 * PARTICLE-3D-SPEC-ja.md §6.2) are instances of 6 vertices, each instance Particles3D.FLOATS floats (Particles3D.instances),
 * the atlas as group 2's base texture. The colour target is RGBA8Unorm and gets
 * sRGB values the shader computes, as the software renderer's pixels are.
 */
final class Shading3DWgsl {
	private Shading3DWgsl(){}

	static final int MAX_LIGHTS=16;
	static final int LIGHT_VEC4S=4;
	/** Where the shadow's matrix and settings are in the frame uniform (vec4s) */
	static final int SHADOW_AT=9+LIGHT_VEC4S*MAX_LIGHTS;
	static final int VIEW_PARAMS=SHADOW_AT+4*Shading3D.MAX_SHADOW_VIEWS;
	static final int SHADOW_PARAMS=VIEW_PARAMS+Shading3D.MAX_SHADOW_VIEWS;
	static final int LOOK_AT=SHADOW_PARAMS+2;
	static final int FRAME_VEC4S=LOOK_AT+4;
	/** The shadow atlas: tiles a row for that many views (Shading3D.atlasTiles) */
	static int atlasTiles(int views){ return Shading3D.atlasTiles(views); }
	static final int DRAW_VEC4S=20;
	/** A draw's uniform at a dynamic offset every so many bytes (a multiple of 256, WebGPU's minUniformBufferOffsetAlignment) */
	static final int DRAW_STRIDE=512;
	static final int VERTEX_FLOATS=12;

	/** The shader with the built-in shaders in (source(graphs): with a scene's own too) */
	static final String SOURCE;
	private static final String TEMPLATE="""
		struct Frame { v: array<vec4f, %FRAME%> };
		struct Draw { v: array<vec4f, %DRAW%> };
		@group(0) @binding(0) var<uniform> F: Frame;
		@group(0) @binding(1) var tShadow: texture_depth_2d;
		@group(0) @binding(2) var sShadow: sampler_comparison;
		@group(1) @binding(0) var<uniform> D: Draw;
		@group(2) @binding(0) var tBase: texture_2d<f32>;
		@group(2) @binding(1) var tMR: texture_2d<f32>;
		@group(2) @binding(2) var tNormal: texture_2d<f32>;
		@group(2) @binding(3) var tOcc: texture_2d<f32>;
		@group(2) @binding(4) var tEm: texture_2d<f32>;
		@group(2) @binding(5) var sBase: sampler;
		@group(2) @binding(6) var sMR: sampler;
		@group(2) @binding(7) var sNormal: sampler;
		@group(2) @binding(8) var sOcc: sampler;
		@group(2) @binding(9) var sEm: sampler;

		struct VIn {
			@location(0) pos: vec3f,
			@location(1) nrm: vec3f,
			@location(2) uv: vec2f,
			@location(3) tan: vec4f,
		};
		struct VOut {
			@builtin(position) clip: vec4f,
			@location(0) wpos: vec3f,
			@location(1) nrm: vec3f,
			@location(2) uv: vec2f,
			@location(3) tan: vec4f,
			@location(4) opos: vec3f,
			@location(5) onrm: vec3f,
		};

		fn hzUnit(v: vec3f) -> vec3f { let l = length(v); return select(v, v / l, l > 0.0); }

		@vertex fn vs(i: VIn) -> VOut {
			let w = mat4x4f(D.v[0], D.v[1], D.v[2], D.v[3]);
			let nm = mat4x4f(D.v[4], D.v[5], D.v[6], D.v[7]);
			let vp = mat4x4f(F.v[0], F.v[1], F.v[2], F.v[3]);
			var wp = w * vec4f(i.pos, 1.0);
			let wn = (nm * vec4f(i.nrm, 0.0)).xyz;
			if (D.v[15].y > 0.5) { // a shader's offset (SoftwareRenderer3D.offset): the vertex moved in the world
				var hin: HzIn;
				hin.uv = i.uv + D.v[14].zw; hin.uv2 = hin.uv;
				hin.position = i.pos; hin.worldPosition = wp.xyz;
				hin.objectNormal = hzUnit(i.nrm); hin.worldNormal = hzUnit(wn);
				hin.vertexColor = vec3f(1.0); hin.time = F.v[%LK% + 1].w; hin.materialColor = D.v[8].xyz;
				wp = vec4f(wp.xyz + hzOffset(i32(D.v[15].y), hin), 1.0);
			}
			var o: VOut;
			o.clip = vp * wp;
			o.wpos = wp.xyz;
			o.nrm = wn;
			o.uv = i.uv;
			o.tan = vec4f((w * vec4f(i.tan.xyz, 0.0)).xyz, i.tan.w * select(1.0, -1.0, D.v[11].w > 0.5));
			o.opos = i.pos;
			o.onrm = i.nrm;
			return o;
		}

		// the shadow map: the casters' depths seen from the light (no colour)
		@vertex fn vsShadow(@location(0) pos: vec3f, @builtin(instance_index) s: u32) -> @builtin(position) vec4f {
			let w = mat4x4f(D.v[0], D.v[1], D.v[2], D.v[3]);
			let k = %SA% + 4 * i32(s);
			let lvp = mat4x4f(F.v[k], F.v[k + 1], F.v[k + 2], F.v[k + 3]);
			return lvp * (w * vec4f(pos, 1.0));
		}

		// the cube face a direction from a point light goes through (Shading3D.cubeFace): +X -X +Y -Y +Z -Z
		fn cubeFace(d: vec3f) -> i32 {
			let a = abs(d);
			if (a.x >= a.y && a.x >= a.z) { return select(1, 0, d.x >= 0.0); }
			if (a.y >= a.z) { return select(3, 2, d.y >= 0.0); }
			return select(5, 4, d.z >= 0.0);
		}

		// how lit a point is in shadow view s (Shading3D.shadow): 3x3 texels of its tile round the point, nearest; a perspective
		// view's bias a part of the distance, as a depth there
		fn shadowLit(s: i32, wpos: vec3f, ndl: f32) -> f32 {
			let k = %SA% + 4 * s;
			let vp = F.v[%VP% + s];
			var lp = mat4x4f(F.v[k], F.v[k + 1], F.v[k + 2], F.v[k + 3]) * vec4f(wpos, 1.0);
			let slope = 1.0 - clamp(ndl, 0.0, 1.0);
			var refd: f32;
			if (vp.x > 0.5) {
				let lw = lp.w;
				if (lw <= 1e-6) { return 1.0; }
				lp = vec4f(lp.xyz / lw, 1.0);
				let biasLinear = lw * (F.v[%SP% + 1].y + F.v[%SP% + 1].z * slope);
				refd = lp.z - biasLinear * vp.z * vp.y / ((vp.z - vp.y) * lw * lw);
			} else {
				refd = lp.z - (F.v[%SP%].z + F.v[%SP%].w * slope);
			}
			let uv = vec2f(lp.x * 0.5 + 0.5, 0.5 - lp.y * 0.5);
			if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0 || lp.z > 1.0) { return 1.0; }
			let size = 1.0 / F.v[%SP%].y;
			let tiles = F.v[%SP% + 1].x;
			let tile = vec2f(f32(s % i32(tiles)), f32(s / i32(tiles))) * size;
			let cell = floor(uv * size);
			var lit = 0.0;
			for (var oy = -1; oy <= 1; oy = oy + 1) {
				for (var ox = -1; ox <= 1; ox = ox + 1) {
					let t = clamp(cell + vec2f(f32(ox), f32(oy)), vec2f(0.0), vec2f(size - 1.0));
					lit = lit + textureSampleCompareLevel(tShadow, sShadow, (tile + t + 0.5) / (size * tiles), refd);
				}
			}
			return lit / 9.0;
		}

		fn toLinear(c: vec3f) -> vec3f {
			return select(pow((c + 0.055) / 1.055, vec3f(2.4)), c / 12.92, c <= vec3f(0.04045));
		}
		fn toSrgb(l: vec3f) -> vec3f {
			let c = clamp(l, vec3f(0.0), vec3f(1.0));
			return select(1.055 * pow(c, vec3f(1.0 / 2.4)) - 0.055, c * 12.92, c <= vec3f(0.0031308));
		}

		%HZ%
		fn filmic(x: f32) -> f32 {
			if (!(x > 0.0)) { return 0.0; }
			return min(1.0, x * (2.51 * x + 0.03) / (x * (2.43 * x + 0.59) + 0.14));
		}
		// the stack's look (Shading3D.grade): at a place in the picture (pixels)
		fn grade(c0: vec3f, at: vec2f) -> vec3f {
			let m = F.v[%LK%];
			let k = F.v[%LK% + 1];
			var c = c0 * m.xyz;
			if (m.w > 0.5) { c = vec3f(filmic(c.x), filmic(c.y), filmic(c.z)); }
			if (k.y != 1.0) {
				let l = 0.2126 * c.x + 0.7152 * c.y + 0.0722 * c.z;
				c = max(vec3f(0.0), vec3f(l) + (c - vec3f(l)) * k.y);
			}
			if (k.x != 1.0) {
				c = select(vec3f(0.0), 0.18 * pow(max(c, vec3f(1e-30)) / 0.18, vec3f(k.x)), c > vec3f(0.0));
			}
			if (k.z > 0.0) {
				let size = vec2f(F.v[%LK% + 2].w, F.v[%LK% + 3].w);
				if (size.x > 0.0 && size.y > 0.0) {
					let d = (at / size - 0.5) * 2.0;
					c = c * max(0.0, 1.0 - k.z * dot(d, d) * 0.5);
				}
			}
			return c;
		}

		@fragment fn fs(i: VOut, @builtin(front_facing) front: bool) -> @location(0) vec4f {
			// everything sampled up front, and nothing left out (discard) before the shader's graph: uniform control flow for
			// the samplers and derivatives, the graph's included
			let uvm = i.uv + D.v[14].zw;
			// triplanar (SoftwareRenderer3D.triplanar): the base texture from the three sides, blended by the normal
			let ts = 1.0 / max(D.v[14].y, 0.001);
			let tpx = textureSample(tBase, sBase, i.wpos.zy * ts);
			let tpy = textureSample(tBase, sBase, i.wpos.xz * ts);
			let tpz = textureSample(tBase, sBase, i.wpos.xy * ts);
			var bw = i.nrm * i.nrm; bw = bw * bw; bw = bw / max(bw.x + bw.y + bw.z, 1e-4);
			let texBase = select(textureSample(tBase, sBase, uvm), tpx * bw.x + tpy * bw.y + tpz * bw.z, D.v[14].x > 0.5);
			let texMR = textureSample(tMR, sMR, uvm);
			let texN = textureSample(tNormal, sNormal, uvm);
			let texOcc = textureSample(tOcc, sOcc, uvm);
			let texEm = textureSample(tEm, sEm, uvm);
			let faceN = cross(dpdx(i.wpos), dpdy(i.wpos));

			var base = D.v[8];
			if (D.v[12].x > 0.5) { base = vec4f(base.rgb * toLinear(texBase.rgb), base.a * texBase.a); }
			let cut = D.v[11].y > 0.5 && base.a < D.v[10].w;

			let eye = F.v[4].xyz;
			let fwd = F.v[5].xyz;
			var v: vec3f;
			var dist: f32;
			if (F.v[4].w > 0.5) { v = -fwd; dist = dot(i.wpos - eye, fwd); }
			else { v = eye - i.wpos; dist = length(v); if (dist > 0.0) { v = v / dist; } }

			var n = i.nrm;
			if (D.v[11].z > 0.5) {
				// one normal per face, on the side the vertex normals are
				n = select(faceN, -faceN, dot(faceN, i.nrm) < 0.0);
			}
			let nl = length(n);
			if (nl > 0.0) { n = n / nl; }
			if (!front) { n = -n; }
			// the tangent frame (a normal map, a shader's normal) and the normal in it (the map's, else straight out)
			let gn = n;
			var tt = vec3f(0.0);
			var tb = vec3f(0.0);
			var frame = false;
			if (D.v[12].z > 0.5 || D.v[15].w > 0.5) {
				var t = i.tan.xyz;
				let hand = select(1.0, -1.0, i.tan.w < 0.0);
				t = t - gn * dot(t, gn);
				let tl = length(t);
				if (tl > 0.0) { tt = t / tl; tb = cross(gn, tt) * hand; frame = true; }
			}
			var m = vec3f(0.0, 0.0, 1.0);
			if (D.v[12].z > 0.5 && frame) {
				m = vec3f((texN.x * 2.0 - 1.0) * D.v[10].y, (texN.y * 2.0 - 1.0) * D.v[10].y, texN.z * 2.0 - 1.0);
				let s = tt * m.x + tb * m.y + gn * m.z;
				let sl = length(s);
				if (sl > 0.0) { n = s / sl; }
			}

			var metallic = D.v[9].w;
			var rough = D.v[10].x;
			var occ = 1.0;
			if (D.v[12].y > 0.5) { rough = rough * texMR.y; metallic = metallic * texMR.z; }
			if (D.v[12].w > 0.5) { occ = 1.0 + D.v[10].z * (texOcc.x - 1.0); }
			var em = D.v[9].xyz;
			if (D.v[13].x > 0.5) { em = em * toLinear(texEm.rgb); }

			// the shader (ShaderGraph3D, SoftwareRenderer3D the same): the material's values in, the surface out
			var hin: HzIn;
			hin.uv = uvm; hin.uv2 = uvm; hin.position = i.opos; hin.worldPosition = i.wpos; hin.objectNormal = hzUnit(i.onrm);
			hin.worldNormal = n; hin.viewDirection = v;
			let right = vec3f(F.v[7].w, F.v[8].z, F.v[8].w);
			hin.viewNormal = vec3f(dot(n, right), dot(n, cross(right, fwd)), -dot(n, fwd));
			hin.vertexColor = vec3f(1.0); hin.time = F.v[%LK% + 1].w;
			hin.baseColor = base.rgb; hin.alpha = base.a; hin.metallic = metallic; hin.roughness = rough; hin.emissive = em;
			hin.occlusion = occ; hin.normal = m; hin.materialColor = D.v[8].xyz;
			hin.lightDirection = vec3f(0.0, 1.0, 0.0); hin.lightShadow = 1.0;
			if (hzReadsLight(i32(D.v[15].y))) {
				// the key light (Shading3D.keyLight at the draw's origin, keyLightAt at the point, by the normal before the graph's)
				let ko = D.v[3].xyz;
				let kn = i32(F.v[5].w);
				var kb = -1;
				var most = -1.0;
				for (var k = 0; k < kn; k = k + 1) {
					let ka = F.v[9 + 4 * k];
					var kr = F.v[10 + 4 * k].xyz;
					if (ka.w > 0.5) { let kd = ka.xyz - ko; kr = kr / max(dot(kd, kd), 1e-4); }
					let ks = kr.x + kr.y + kr.z;
					if (ks > most) { most = ks; kb = k; }
				}
				if (kb >= 0) {
					let ka = F.v[9 + 4 * kb];
					let kc = F.v[10 + 4 * kb];
					var kl = ka.xyz;
					var katt = 1.0;
					if (ka.w > 0.5) {
						kl = ka.xyz - i.wpos;
						let kd2 = dot(kl, kl);
						let kd = sqrt(kd2);
						if (kd > 0.0) { kl = kl / kd; }
						katt = 1.0 / max(kd2, 1e-4);
						if (kc.w > 0.0) { var q = kd / kc.w; q = q * q; q = 1.0 - q * q; katt = katt * select(0.0, q * q, q > 0.0); }
						if (ka.w > 1.5) {
							let sc = F.v[11 + 4 * kb];
							var t = (-dot(kl, sc.xyz) - sc.w) / max(1e-4, F.v[12 + 4 * kb].x - sc.w);
							t = clamp(t, 0.0, 1.0);
							katt = katt * t * t;
						}
					}
					hin.lightDirection = kl; hin.lightColor = kc.xyz * katt;
					let kndl = dot(n, kl);
					let ksv = F.v[12 + 4 * kb];
					var ksh = i32(ksv.y);
					if (ksh >= 0 && kndl > 0.0) {
						if (ksv.z > 5.5) { ksh = ksh + cubeFace(i.wpos - ka.xyz); }
						hin.lightShadow = shadowLit(ksh, i.wpos, kndl);
					}
				}
				hin.ambientLight = F.v[6].xyz * (F.v[%LK% + 3].xyz + (F.v[%LK% + 2].xyz - F.v[%LK% + 3].xyz) * (0.5 + 0.5 * n.y));
			}
			let sf = hzSurface(i32(D.v[15].y), hin);
			if (cut || !(sf.keep >= 0.5)) { discard; }
			base = vec4f(sf.baseColor, sf.alpha);
			metallic = sf.metallic; rough = sf.roughness; em = sf.emissive; occ = sf.occlusion;
			if (D.v[15].w > 0.5 && frame) {
				let s = tt * sf.normal.x + tb * sf.normal.y + gn * sf.normal.z;
				let sl = length(s);
				if (sl > 0.0) { n = s / sl; }
			}
			let lighting = D.v[15].z;
			let toonLit = lighting == 2.0;
			let bands = clamp(floor(sf.toonBands + 0.5), 1.0, 8.0);
			let unlit = D.v[11].x > 0.5 || lighting == 1.0 || lighting == 3.0;

			var c: vec3f;
			if (unlit) { c = base.rgb; }
			else {
				let mt = clamp(metallic, 0.0, 1.0);
				let diffuse = base.rgb * (1.0 - mt);
				var f0 = vec3f(0.04) + (base.rgb - vec3f(0.04)) * mt;
				let r = clamp(rough, 0.04, 1.0);
				let r2 = r * r;
				var s = max(1.0, 2.0 / (r2 * r2) - 2.0);
				var norm = (s + 8.0) / 8.0;
				// (Look3D: the ambient's share from the sky above and the ground below)
				let amb = F.v[6].xyz * (F.v[%LK% + 3].xyz + (F.v[%LK% + 2].xyz - F.v[%LK% + 3].xyz) * (0.5 + 0.5 * n.y));
				c = amb * (diffuse + f0) * occ;
				if (D.v[13].z >= 0.0) {
					// Phong (Shading3D: a material set by specular)
					f0 = vec3f(min(1.0, D.v[13].z)); s = clamp(D.v[13].w, 1.0, 1000.0); norm = 1.0;
					c = amb * diffuse * occ;
				}
				let count = i32(F.v[5].w);
				for (var k = 0; k < count; k = k + 1) {
					let a = F.v[9 + 4 * k];
					let b = F.v[10 + 4 * k];
					var l: vec3f;
					var att = 1.0;
					if (a.w > 0.5) {
						l = a.xyz - i.wpos;
						let d2 = dot(l, l);
						let d = sqrt(d2);
						if (d > 0.0) { l = l / d; }
						att = 1.0 / max(d2, 1e-4);
						if (b.w > 0.0) { var q = d / b.w; q = q * q; q = 1.0 - q * q; att = att * select(0.0, q * q, q > 0.0); }
						if (a.w > 1.5) { // a spot's cone (Shading3D.spotFactor)
							let sc = F.v[11 + 4 * k];
							let cosInner = F.v[12 + 4 * k].x;
							var t = (-dot(l, sc.xyz) - sc.w) / max(1e-4, cosInner - sc.w);
							t = clamp(t, 0.0, 1.0);
							att = att * t * t;
						}
					} else { l = a.xyz; }
					let ndl = dot(n, l);
					if (toonLit && att > 0.0) { // the toon light (Shading3D.shade with a style)
						var lt = 1.0;
						let sv0 = F.v[12 + 4 * k];
						var sh0 = i32(sv0.y);
						if (sh0 >= 0 && ndl > 0.0) {
							if (sv0.z > 5.5) { sh0 = sh0 + cubeFace(i.wpos - a.xyz); }
							lt = shadowLit(sh0, i.wpos, ndl);
						}
						let q = clamp(ndl, 0.0, 1.0) * lt;
						let fq = q * bands;
						let fi = floor(fq);
						let band = min(1.0, (fi + smoothstep(0.0, max(sf.toonSoftness, 1e-4), fq - fi)) / bands);
						c = c + diffuse * b.xyz * ((sf.shadowColor + (vec3f(1.0) - sf.shadowColor) * band) * att);
						if (sf.toonHighlight > 0.0 && q > 0.0) {
							let th = l + v;
							let thl = length(th);
							var tndh = 0.0;
							if (thl > 0.0) { tndh = max(0.0, dot(n, th) / thl); }
							let gloss = 1.0 - clamp(rough, 0.0, 1.0);
							let hh = smoothstep(1.0 - sf.toonHighlight - 0.01, 1.0 - sf.toonHighlight + 0.01, tndh) * 0.7 * att * gloss * gloss;
							c = c + (vec3f(1.0) + (base.rgb - vec3f(1.0)) * mt) * b.xyz * hh;
						}
						continue;
					}
					if (ndl <= 0.0 || att <= 0.0) { continue; }
					let h = l + v;
					let hl = length(h);
					var ndh = 0.0;
					if (hl > 0.0) { ndh = max(0.0, dot(n, h) / hl); }
					var spec = norm * pow(ndh, s);
					var lit = 1.0;
					let sv = F.v[12 + 4 * k];
					var sh = i32(sv.y);
					if (sh >= 0) {
						if (sv.z > 5.5) { sh = sh + cubeFace(i.wpos - a.xyz); }
						lit = shadowLit(sh, i.wpos, ndl);
					}
					var k2 = ndl * att * lit;
					if (D.v[15].x > 0.5) { // toon (Shading3D.shade)
						let steps = D.v[15].x;
						k2 = min(1.0, ceil(ndl * lit * steps - 0.001) / steps) * att;
						spec = select(0.0, 1.0, spec > 0.5);
					}
					c = c + (diffuse + f0 * spec) * b.xyz * k2;
				}
			}
			if (toonLit && !unlit && sf.toonRim > 0.0) { // the toon light's rim
				c = c + base.rgb * (sf.toonRim * smoothstep(0.62, 0.68, 1.0 - max(dot(n, v), 0.0)));
			}
			if (!unlit && sf.pigment != 0.0) { // a shader's pigment (Shading3D.pigmented)
				let pk = clamp(c, vec3f(0.0), vec3f(1.0));
				c = max(c - (pk - pk * pk) * sf.pigment, vec3f(0.0));
			}
			c = c + em;
			if (F.v[6].w > 0.5 && D.v[11].x < 1.5) { // (not over the sky: unlit 2)
				let f = clamp((dist - F.v[8].x) / (F.v[8].y - F.v[8].x), 0.0, 1.0);
				// (what is added - blended, lighting add - fades to black: Shading3D.shade)
				let fogTo = select(F.v[7].xyz, vec3f(0.0), D.v[13].y > 0.5 && D.v[15].z == 3.0);
				c = c + (fogTo - c) * f;
			}
			c = grade(c, i.clip.xy);
			// see-through (Shading3D.blended): its alpha, blended by the pipeline over what is there (or added: lighting add)
			return vec4f(toSrgb(c), select(1.0, clamp(base.a, 0.0, 1.0), D.v[13].y > 0.5));
		}

		// 3D particles (Particles3D.corners and draw: change them together): a square toward the eye, up the world's up, long
		// along its velocity, flat on the ground or upright; coloured by its RGBA times its picture's cell (the atlas, or its own
		// texture cut into cells: a flipbook) and its light (lit), faded near the eye, fogged by its distance. The emitter's
		// uniform (particleUniform, in the draw's place): D.v[0] columns, rows, facing, the cell's inset; D.v[1] its light, added 0/1; D.v[2]
		// the place they face when not the camera's (w 1: Render3DScene.particleEye)
		struct PIn {
			@builtin(vertex_index) vi: u32,
			@location(0) pos: vec3f,
			@location(1) vel: vec3f,
			@location(2) st: vec2f,   // size, turn (facing its velocity: the stretch)
			@location(3) rgba: u32,   // R in the lowest byte (sRGB)
			@location(4) sfd: vec3f,  // its picture's cell, the near fade's share, the distance
		};
		struct POut {
			@builtin(position) clip: vec4f,
			@location(0) uv: vec2f,
			@location(1) @interpolate(flat) col: vec4f,
		};
		@vertex fn vsParticle(i: PIn) -> POut {
			var corner = array<vec2f, 6>(vec2f(0.0, 0.0), vec2f(1.0, 0.0), vec2f(0.0, 1.0), vec2f(1.0, 0.0), vec2f(1.0, 1.0), vec2f(0.0, 1.0));
			let uv = corner[i.vi];
			let sx = uv.x * 2.0 - 1.0;
			let sy = 1.0 - uv.y * 2.0;
			let half = i.st.x * 0.5;
			let own = D.v[2].w > 0.5; // (the scene's particleEye: a capture's centre)
			let eye = select(F.v[4].xyz, D.v[2].xyz, own);
			let fwd = F.v[5].xyz;
			let facing = i32(D.v[0].z + 0.5);
			var t: vec3f;
			if (F.v[4].w > 0.5 && !own) { t = -fwd; }
			else { t = eye - i.pos; let l = length(t); if (l > 1e-6) { t = t / l; } else { t = -fwd; } }
			var wp = i.pos;
			var done = false;
			if (facing == 2) { // flat on the ground, turned round y
				let c = cos(i.st.y);
				let s = sin(i.st.y);
				wp = i.pos + vec3f(c, 0.0, -s) * (sx * half) - vec3f(s, 0.0, c) * (sy * half);
				done = true;
			}
			if (facing == 1) {
				let sp = length(i.vel);
				if (sp > 1e-4) {
					let a = i.vel / sp;
					var s = cross(a, t);
					let sl = length(s);
					if (sl > 1e-4) {
						s = s / sl;
						let along = half * (1.0 + i.st.y * sp);
						wp = i.pos + s * (sx * half) + a * (sy * along);
						done = true;
					}
				}
			}
			if (!done) {
				var r = vec3f(t.z, 0.0, -t.x);
				var rl = length(r);
				if (rl < 1e-3) { r = vec3f(F.v[7].w, F.v[8].z, F.v[8].w); rl = length(r); }
				r = r / max(rl, 1e-6);
				var u = cross(t, r);
				if (facing == 3) { u = vec3f(0.0, 1.0, 0.0); }
				let turn = select(0.0, i.st.y, facing == 0);
				let c = cos(turn);
				let s = sin(turn);
				let ax = (r * c + u * s) * half;
				let bx = (u * c - r * s) * half;
				wp = i.pos + ax * sx + bx * sy;
			}
			var o: POut;
			o.clip = mat4x4f(F.v[0], F.v[1], F.v[2], F.v[3]) * vec4f(wp, 1.0);
			let cols = max(D.v[0].x, 1.0);
			let rows = max(D.v[0].y, 1.0);
			let h = D.v[0].w;
			let cell = f32(i32(i.sfd.x + 0.5));
			let cy = min(floor(cell / cols), rows - 1.0);
			let cx = cell - floor(cell / cols) * cols;
			o.uv = (vec2f(cx, cy) + vec2f(h) + uv * (1.0 - 2.0 * h)) / vec2f(cols, rows);
			let b = i.rgba;
			var rgb = toLinear(vec3f(f32(b & 255u), f32((b >> 8u) & 255u), f32((b >> 16u) & 255u)) / 255.0) * D.v[1].xyz;
			if (F.v[6].w > 0.5) {
				let f = clamp((i.sfd.z - F.v[8].x) / (F.v[8].y - F.v[8].x), 0.0, 1.0);
				rgb = rgb + (select(F.v[7].xyz, vec3f(0.0), D.v[1].w > 0.5) - rgb) * f; // (added ones fade to black)
			}
			o.col = vec4f(rgb, f32(b >> 24u) / 255.0 * i.sfd.y);
			return o;
		}
		@fragment fn fsParticle(i: POut) -> @location(0) vec4f {
			let tex = textureSample(tBase, sBase, i.uv);
			let a = i.col.a * tex.a;
			if (a <= 0.002) { discard; }
			return vec4f(toSrgb(grade(i.col.rgb * toLinear(tex.rgb), i.clip.xy)), a);
		}
		""".replace("%FRAME%",String.valueOf(FRAME_VEC4S)).replace("%DRAW%",String.valueOf(DRAW_VEC4S))
		.replace("%SA%",String.valueOf(SHADOW_AT)).replace("%SA1%",String.valueOf(SHADOW_AT+1)).replace("%SA2%",String.valueOf(SHADOW_AT+2))
		.replace("%SA3%",String.valueOf(SHADOW_AT+3)).replace("%SP%",String.valueOf(SHADOW_PARAMS)).replace("%VP%",String.valueOf(VIEW_PARAMS))
		.replace("%LK%",String.valueOf(LOOK_AT));
	static{ SOURCE=source(Shaders3D.GRAPHS); }
	/** The shader holding these shaders (by id: the built-in ones and a scene's stack shaders, Shaders3D.graphsFor) */
	static String source(ShaderGraph3D[] graphs){
		return TEMPLATE.replace("%HZ%",ShaderCode3D.wgsl(graphs).replace("\n","\n\t\t").strip());
	}

	/** The frame uniform for a scene (FRAME_VEC4S·4 floats) drawn width × height pixels (the vignette's frame) */
	static float[] frameUniform(Render3DScene scene,int width,int height){
		float[] u=frameUniform(scene,(float)width/height);
		int lk=LOOK_AT*4;
		u[lk+11]=width; u[lk+15]=height;
		return u;
	}
	/** The frame uniform for a scene (FRAME_VEC4S·4 floats), no vignette */
	static float[] frameUniform(Render3DScene scene,float aspect){
		float[] u=new float[FRAME_VEC4S*4];
		float[] vp=Math3D.mul(scene.camera.projection(aspect),scene.camera.view());
		System.arraycopy(vp,0,u,0,16);
		float[] eye=scene.camera.position,fwd=Math3D.rotate(scene.camera.rotation,new float[]{0,0,-1});
		u[16]=eye[0]; u[17]=eye[1]; u[18]=eye[2]; u[19]=scene.camera.projection==Render3DScene.Camera.ORTHOGRAPHIC?1:0;
		u[20]=fwd[0]; u[21]=fwd[1]; u[22]=fwd[2];
		Shading3D.Lights l=new Shading3D.Lights(scene);
		int count=Math.min(MAX_LIGHTS,l.count);
		u[23]=count;
		u[24]=l.ambientR; u[25]=l.ambientG; u[26]=l.ambientB; u[27]=l.fog?1:0;
		u[28]=l.fogR; u[29]=l.fogG; u[30]=l.fogB;
		u[32]=l.fogNear; u[33]=l.fogFar;
		float[] right=Math3D.rotate(scene.camera.rotation,new float[]{1,0,0});
		u[31]=right[0]; u[34]=right[1]; u[35]=right[2];
		for(int i=0;i<count;i++){
			int o=(9+i*LIGHT_VEC4S)*4;
			u[o]=l.vec[i*3]; u[o+1]=l.vec[i*3+1]; u[o+2]=l.vec[i*3+2]; u[o+3]=l.spot[i]?2:l.point[i]?1:0;
			u[o+4]=l.radiance[i*3]; u[o+5]=l.radiance[i*3+1]; u[o+6]=l.radiance[i*3+2]; u[o+7]=l.range[i];
			u[o+8]=l.spotDir[i*3]; u[o+9]=l.spotDir[i*3+1]; u[o+10]=l.spotDir[i*3+2]; u[o+11]=l.cosOuter[i];
			u[o+12]=l.cosInner[i]; u[o+13]=l.shadowSlot[i]; u[o+14]=l.shadowViews[i];
		}
		for(int s=0;s<l.shadowCount;s++){
			System.arraycopy(l.shadowViewProj[s],0,u,(SHADOW_AT+4*s)*4,16);
			int vo=(VIEW_PARAMS+s)*4;
			u[vo]=l.viewPerspective[s]?1:0; u[vo+1]=l.viewNear[s]; u[vo+2]=l.viewFar[s];
		}
		int sp=SHADOW_PARAMS*4;
		u[sp]=l.shadowCount; u[sp+1]=1f/l.tileSize; u[sp+2]=Shading3D.SHADOW_BIAS; u[sp+3]=Shading3D.SHADOW_SLOPE;
		u[sp+4]=atlasTiles(l.shadowCount); u[sp+5]=Shading3D.PERSPECTIVE_BIAS; u[sp+6]=Shading3D.PERSPECTIVE_SLOPE;
		Look3D look=scene.look;
		int lk=LOOK_AT*4;
		u[lk]=look.mulR; u[lk+1]=look.mulG; u[lk+2]=look.mulB; u[lk+3]=look.toneMap==Look3D.TONE_FILMIC?1:0;
		u[lk+4]=look.contrast; u[lk+5]=look.saturation; u[lk+6]=look.vignette; u[lk+7]=scene.time;
		u[lk+8]=look.skyR; u[lk+9]=look.skyG; u[lk+10]=look.skyB;
		u[lk+12]=look.groundR; u[lk+13]=look.groundG; u[lk+14]=look.groundB;
		return u;
	}

	/** One draw's uniform (DRAW_VEC4S·4 floats) */
	/** An emitter's particles' uniform, in a draw's place (vsParticle's D.v[0..2]): its picture's columns, rows, facing,
	 *  the cells' inset; its light (Particles3D.light), added 0/1 (the fog then fades it to black); the place they face when it is not the camera's (scene.particleEye: a
	 *  360°/VR180 capture's centre, so every face and both eyes see the same squares), w 1 then */
	static float[] particleUniform(Render3DScene scene,Render3DScene.Particles ps){
		float[] g=Particles3D.grid(ps),l=Particles3D.light(scene,ps),e=scene.particleEye;
		return new float[]{g[0],g[1],ps.facing,g[2],l[0],l[1],l[2],ps.blend==Render3DScene.Particles.ADD?1:0,e!=null?e[0]:0,e!=null?e[1]:0,e!=null?e[2]:0,e!=null?1:0};
	}

	static float[] drawUniform(Render3DScene scene,float[] world,boolean mirrored,Render3DScene.Material m){
		float[] u=new float[DRAW_VEC4S*4];
		System.arraycopy(world,0,u,0,16);
		System.arraycopy(Math3D.normalMatrix(world),0,u,16,16);
		u[32]=m.baseColor[0]; u[33]=m.baseColor[1]; u[34]=m.baseColor[2]; u[35]=m.baseColor.length>3?m.baseColor[3]:1;
		u[36]=m.emissive[0]; u[37]=m.emissive[1]; u[38]=m.emissive[2]; u[39]=m.metallic;
		u[40]=m.roughness; u[41]=m.normalScale; u[42]=m.occlusionStrength; u[43]=m.cutoff;
		u[44]=m.sky?2:m.unlit?1:0; u[45]=m.cutout?1:0; u[46]=m.flat?1:0; u[47]=mirrored?1:0;
		u[48]=m.baseTexture!=null?1:0; u[49]=m.metallicRoughnessTexture!=null?1:0; u[50]=m.normalTexture!=null?1:0; u[51]=m.occlusionTexture!=null?1:0;
		u[52]=m.emissiveTexture!=null?1:0; u[53]=Shading3D.blended(m)?1:0;
		u[54]=m.specular; u[55]=m.shininess;
		u[56]=m.triplanar?1:0; u[57]=m.triplanarSize; u[58]=m.uvOffsetU; u[59]=m.uvOffsetV;
		if(m.triplanar)u[50]=0; // (no normal map laid from three sides)
		int shader=Shaders3D.of(scene,m);
		u[60]=Shaders3D.toonOf(scene,m); u[61]=shader; u[62]=Shaders3D.lighting(shader); u[63]=Shaders3D.needsTangents(shader)?1:0;
		float[] sp=Shaders3D.paramsOf(scene,m),sc=Shaders3D.colourOf(scene,m);
		System.arraycopy(sp,0,u,64,Math.min(sp.length,ShaderGraph3D.MAX_NUMBERS));
		u[76]=sc[0]; u[77]=sc[1]; u[78]=sc[2];
		return u;
	}

	/** Interleaved vertices of a mesh (VERTEX_FLOATS per vertex); tangents only when asked for (else zero) */
	static float[] vertices(Render3DScene.Mesh mesh,boolean tangents){
		int n=mesh.vertexCount();
		float[] t=tangents?mesh.tangents():null;
		float[] v=new float[n*VERTEX_FLOATS];
		for(int i=0;i<n;i++){
			int o=i*VERTEX_FLOATS;
			v[o]=mesh.positions[i*3]; v[o+1]=mesh.positions[i*3+1]; v[o+2]=mesh.positions[i*3+2];
			v[o+3]=mesh.normals[i*3]; v[o+4]=mesh.normals[i*3+1]; v[o+5]=mesh.normals[i*3+2];
			v[o+6]=mesh.uvs[i*2]; v[o+7]=mesh.uvs[i*2+1];
			if(t!=null){ v[o+8]=t[i*4]; v[o+9]=t[i*4+1]; v[o+10]=t[i*4+2]; v[o+11]=t[i*4+3]; }
			else v[o+11]=1;
		}
		return v;
	}

	/**
	 * The mesh's indices regrouped by material slot: result[0] the indices, result[1] per slot its first index and count
	 * (slot s at [2s], [2s+1])
	 */
	static int[][] indicesBySlot(Render3DScene.Mesh mesh){
		int slots=0;
		for(int s:mesh.triangleSlots)slots=Math.max(slots,s+1);
		int[] counts=new int[Math.max(1,slots)];
		for(int s:mesh.triangleSlots)counts[Math.max(0,s)]+=3;
		int[] ranges=new int[counts.length*2],at=new int[counts.length];
		int sum=0;
		for(int s=0;s<counts.length;s++){ ranges[s*2]=sum; ranges[s*2+1]=counts[s]; at[s]=sum; sum+=counts[s]; }
		int[] out=new int[mesh.indices.length];
		for(int t=0;t<mesh.triangleCount();t++){
			int s=Math.max(0,mesh.triangleSlots[t]);
			System.arraycopy(mesh.indices,t*3,out,at[s],3);
			at[s]+=3;
		}
		return new int[][]{out,ranges};
	}
}
