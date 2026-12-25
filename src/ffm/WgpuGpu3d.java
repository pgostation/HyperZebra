import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SegmentAllocator;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

/**
 * Gpu3d on the desktop's graphics card: the classic programs' QuickDraw 3D, RAVE and OpenGL (RaveRenderer, GlRenderer) draw
 * with wgpu-native through the Foreign Function API - Metal on the Mac, Vulkan on Windows and Linux - as the stacks' 3D does
 * (Wgpu3dRenderer, whose library and struct layouts this uses). It is gpu3d.js, the browser player's WebGL 2 side of the same
 * stream, written for WebGPU: the same shaders in WGSL, the same pixels (the renderers keep the state and do the vertex work;
 * the card rasterizes, textures, fogs, tests and blends). Compiled by build.sh with --release 22; PpcLibraryPartsDesktop opens
 * it by name the first time a program makes a 3D context (Gpu3d.card), unless -Dhz.gpu=off. Each program gets a card of
 * its own (programs run side by side on threads of their own): its stream, targets and textures; the device, the shaders,
 * pipelines and samplers are the process's, and every use of the device holds one lock.
 * <p>
 * How WebGPU differs from the GL the stream was made for, and what is done about it:
 * <ul>
 * <li>Every target is a colour texture (RGBA8, holding B G R A as the stream keeps colours) and, with depth, one
 *   Depth32FloatStencil8 texture (the renderers' depths are floats that come back as they were written: the device is asked
 *   for that feature, and without it there is no card). Rows are kept as GL keeps them, row 0 first in memory: the vertex
 *   shader turns y over (WebGPU's runs down), so scissors, copies and reads take the stream's rectangles as they are.</li>
 * <li>Depth test, depth writes, stencil, blending and the colour mask are part of a pipeline in WebGPU: one is made for each
 *   such state the stream uses and kept; the scissor, the stencil reference and the blend colour are set per draw.</li>
 * <li>A clear of a whole target before anything is drawn into it becomes the load operation of the pass; any other clear is
 *   a triangle over the scissor through a pipeline that writes only what glClear would (masks, depth mask, stencil mask).</li>
 * <li>Points are one pixel (WebGPU has no point size: the renderers send only points of size 1). A copy between targets
 *   (BLIT) copies the colour, and draws the depth through a shader that reads the source's (stencil is not copied: RAVE,
 *   the only user, has none).</li>
 * <li>The shaders' uniforms of each draw go into one buffer per stream, a 256-byte slot each, bound at its offset.</li>
 * </ul>
 */
final class WgpuGpu3d extends Gpu3d {
	// ================================================================== webgpu.h values (v29)
	private static final int STYPE_WGSL=0x2,STYPE_INSTANCE_EXTRAS=0x30004;
	private static final int CALLBACK_ALLOW_PROCESS_EVENTS=2,CALLBACK_ALLOW_SPONTANEOUS=3,STATUS_SUCCESS=1;
	private static final int POWER_HIGH=2,FEATURE_LEVEL_CORE=2,BACKEND_VULKAN=6,BACKEND_METAL=5;
	private static final long INSTANCE_BACKEND_VULKAN=1,INSTANCE_BACKEND_METAL=1<<2,INSTANCE_FLAG_DEFAULT=1<<24;
	private static final int FEATURE_DEPTH32_STENCIL8=3;
	private static final int FORMAT_RGBA8=0x16,FORMAT_DEPTH_STENCIL=0x31;
	private static final int DIM_2D=2,VIEWDIM_2D=2,ASPECT_ALL=1,ASPECT_DEPTH=3;
	private static final int LOAD_LOAD=1,LOAD_CLEAR=2,STORE_STORE=1;
	private static final int TOPOLOGY_POINTS=1,TOPOLOGY_LINES=2,TOPOLOGY_TRIANGLES=4,FRONT_CCW=1,CULL_NONE=1;
	private static final int COMPARE_ALWAYS=8,STENCIL_KEEP=1,STENCIL_REPLACE=3;
	private static final int BLEND_ADD=1,BLEND_MIN=4,FACTOR_ONE=2;
	private static final int VF_F32x3=0x1E,VF_F32x4=0x1F,STEP_VERTEX=1;
	private static final int BUF_UNIFORM=2,SAMPLER_FILTERING=2,SAMPLE_FLOAT=2,SAMPLE_DEPTH=4;
	private static final int ADDR_CLAMP=1,ADDR_REPEAT=2,ADDR_MIRROR=3,FILTER_NEAREST=1,FILTER_LINEAR=2;
	private static final long BU_MAP_READ=0x1,BU_COPY_DST=0x8,BU_VERTEX=0x20,BU_UNIFORM=0x40;
	private static final long TU_COPY_SRC=0x1,TU_COPY_DST=0x2,TU_BINDING=0x4,TU_ATTACHMENT=0x10;
	private static final long STAGE_VERTEX=1,STAGE_FRAGMENT=2,MAP_READ=1,WHOLE_SIZE=-1L;
	private static final int UNDEFINED_U32=-1;
	/** Bytes of a uniform slot (WebGPU's minUniformBufferOffsetAlignment) and of what a slot holds (8 vec4 and the view) */
	private static final int SLOT=256,SLOT_FLOATS=SLOT/4,UNIFORM_BYTES=36*4;

	// ================================================================== Wgpu3dRenderer's struct layouts
	private static final MemoryLayout P=ValueLayout.ADDRESS,U32=ValueLayout.JAVA_INT,U64=ValueLayout.JAVA_LONG,SZ=ValueLayout.JAVA_LONG,F32=ValueLayout.JAVA_FLOAT;
	private static final ValueLayout.OfInt INT=ValueLayout.JAVA_INT;
	private static final ValueLayout.OfLong LONG=ValueLayout.JAVA_LONG;
	private static final ValueLayout.OfFloat FLOAT=ValueLayout.JAVA_FLOAT;
	private static final ValueLayout.OfDouble DOUBLE=ValueLayout.JAVA_DOUBLE;
	private static final java.lang.foreign.AddressLayout ADDR=ValueLayout.ADDRESS;
	private static final Wgpu3dRenderer.S STR=Wgpu3dRenderer.STR,CHAINED=Wgpu3dRenderer.CHAINED,INSTANCE_DESC=Wgpu3dRenderer.INSTANCE_DESC,
		INSTANCE_EXTRAS=Wgpu3dRenderer.INSTANCE_EXTRAS,ADAPTER_OPTS=Wgpu3dRenderer.ADAPTER_OPTS,CALLBACK_INFO=Wgpu3dRenderer.CALLBACK_INFO,
		DEVICE_DESC=Wgpu3dRenderer.DEVICE_DESC,ERROR_INFO=Wgpu3dRenderer.ERROR_INFO,BUFFER_DESC=Wgpu3dRenderer.BUFFER_DESC,
		EXTENT=Wgpu3dRenderer.EXTENT,TEX_DESC=Wgpu3dRenderer.TEX_DESC,VIEW_DESC=Wgpu3dRenderer.VIEW_DESC,SAMPLER_DESC=Wgpu3dRenderer.SAMPLER_DESC,
		SHADER_DESC=Wgpu3dRenderer.SHADER_DESC,WGSL=Wgpu3dRenderer.WGSL,BUF_BIND=Wgpu3dRenderer.BUF_BIND,SAMP_BIND=Wgpu3dRenderer.SAMP_BIND,
		TEX_BIND=Wgpu3dRenderer.TEX_BIND,BGL_ENTRY=Wgpu3dRenderer.BGL_ENTRY,BGL_DESC=Wgpu3dRenderer.BGL_DESC,PL_DESC=Wgpu3dRenderer.PL_DESC,
		VATTR=Wgpu3dRenderer.VATTR,VBL=Wgpu3dRenderer.VBL,VSTATE=Wgpu3dRenderer.VSTATE,PRIM=Wgpu3dRenderer.PRIM,
		STENCIL_FACE=Wgpu3dRenderer.STENCIL_FACE,DEPTH_STENCIL=Wgpu3dRenderer.DEPTH_STENCIL,MULTISAMPLE=Wgpu3dRenderer.MULTISAMPLE,
		COLOR_TARGET=Wgpu3dRenderer.COLOR_TARGET,FRAG=Wgpu3dRenderer.FRAG,PIPELINE_DESC=Wgpu3dRenderer.PIPELINE_DESC,
		BG_ENTRY=Wgpu3dRenderer.BG_ENTRY,BG_DESC=Wgpu3dRenderer.BG_DESC,COLOR=Wgpu3dRenderer.COLOR,COLOR_ATT=Wgpu3dRenderer.COLOR_ATT,
		DEPTH_ATT=Wgpu3dRenderer.DEPTH_ATT,PASS_DESC=Wgpu3dRenderer.PASS_DESC,ORIGIN=Wgpu3dRenderer.ORIGIN,TEX_COPY=Wgpu3dRenderer.TEX_COPY,
		BUF_LAYOUT=Wgpu3dRenderer.BUF_LAYOUT,BUF_COPY=Wgpu3dRenderer.BUF_COPY,FUTURE=Wgpu3dRenderer.FUTURE;
	private static final MemorySegment NULL=MemorySegment.NULL;

	private static MethodHandle fn(String name,FunctionDescriptor d){ return Wgpu3dRenderer.fn(name,d); }
	private static FunctionDescriptor v(MemoryLayout... a){ return Wgpu3dRenderer.v(a); }
	private static FunctionDescriptor r(MemoryLayout ret,MemoryLayout... a){ return Wgpu3dRenderer.r(ret,a); }

	// ================================================================== the shaders (gpu3d.js's, in WGSL)

	/**
	 * vs/fs: the stream's primitives (fs writes the depth as the renderers keep it; fsNoDepth for a target without depth);
	 * vsFull with fsClear / fsClearNoDepth: a clear over the scissor; fsCopyDepth: the depth of another target (a BLIT).
	 * The uniform block is the stream's 8 vec4 (UNIFORMS) and the view (2/width, 2/height of the target).
	 */
	static final String SHADER="""
		struct U { s: array<vec4u, 8>, view: vec4f }
		@group(0) @binding(0) var<uniform> u: U;
		@group(1) @binding(0) var tex0: texture_2d<f32>;
		@group(1) @binding(1) var samp0: sampler;
		@group(1) @binding(2) var tex1: texture_2d<f32>;
		@group(1) @binding(3) var samp1: sampler;
		@group(1) @binding(4) var depthSrc: texture_depth_2d;
		// the stream's uniform words as they came: floats as their bits (S), and Glide's packed words
		fn S(k: i32) -> vec4f { return bitcast<vec4f>(u.s[k]); }

		struct VIn { @location(0) pos: vec4f, @location(1) color: vec4f, @location(2) tc0: vec3f, @location(3) tc1: vec3f, @location(4) extra: vec4f }
		struct VOut { @builtin(position) pos: vec4f, @location(0) color: vec4f, @location(1) tc0: vec3f, @location(2) tc1: vec3f,
		  @location(3) extra: vec4f, @location(4) zw: vec2f }
		struct FOut { @location(0) color: vec4f, @builtin(frag_depth) depth: f32 }

		// window / RAVE pixel coordinates straight to the target's (no perspective here: the attributes are interpolated in
		// screen space, as the rasterizers do; the fragment shader divides what is perspective-correct). y is turned over:
		// row 0 of a target is its first row in memory, as GL keeps it.
		@vertex fn vs(i: VIn) -> VOut {
		  var o: VOut;
		  o.pos = vec4f(i.pos.x * u.view.x - 1.0, 1.0 - (i.pos.y + S(6).w) * u.view.y, 0.0, 1.0);
		  o.color = i.color; o.tc0 = i.tc0; o.tc1 = i.tc1; o.extra = i.extra; o.zw = i.pos.zw;
		  return o;
		}

		fn cmp(f: i32, a: f32, r: f32) -> bool {
		  if (f == 1) { return false; } if (f == 2) { return a < r; } if (f == 3) { return a == r; } if (f == 4) { return a <= r; }
		  if (f == 5) { return a > r; } if (f == 6) { return a != r; } if (f == 7) { return a >= r; } return true;
		}
		// OpenGL 1.2's texture environments by the texture's base format (GlRenderer.fragment)
		fn env(mode: i32, fmt: i32, c0: vec4f, t: vec4f, cc: vec4f) -> vec4f {
		  var c = c0;
		  if (mode == 7681) { // REPLACE
		    if (fmt == 6406) { c.a = t.a; } else if (fmt == 6409 || fmt == 6407) { c = vec4f(t.rgb, c.a); } else { c = t; }
		  } else if (mode == 8449) { // DECAL
		    if (fmt == 6407) { c = vec4f(t.rgb, c.a); } else if (fmt == 6408) { c = vec4f(mix(c.rgb, t.rgb, t.a), c.a); }
		  } else if (mode == 3042) { // BLEND
		    if (fmt != 6406) { c = vec4f(c.rgb * (1.0 - t.rgb) + cc.rgb * t.rgb, c.a); }
		    if (fmt == 32841) { c.a = c.a * (1.0 - t.a) + cc.a * t.a; } else if (fmt == 6406 || fmt == 6410 || fmt == 6408) { c.a = c.a * t.a; }
		  } else if (mode == 260) { // ADD
		    if (fmt != 6406) { c = vec4f(min(vec3f(1.0), c.rgb + t.rgb), c.a); }
		    if (fmt == 32841) { c.a = min(1.0, c.a + t.a); } else if (fmt == 6406 || fmt == 6410 || fmt == 6408) { c.a = c.a * t.a; }
		  } else { // MODULATE
		    if (fmt != 6406) { c = vec4f(c.rgb * t.rgb, c.a); }
		    if (fmt != 6407 && fmt != 6409) { c.a = c.a * t.a; }
		  }
		  return c;
		}

		// Glide: a combine unit (glide.h's function and factor numbers; factor bit 3 "one minus") over local and other
		fn gCombine(fnc: u32, fac: u32, inv: bool, cl: vec3f, co: vec3f, al: f32, ao: f32, ta: f32, tc: vec3f) -> vec3f {
		  var f = vec3f(0.0);
		  let base = fac & 7u;
		  if (base == 1u) { f = cl; } else if (base == 2u) { f = vec3f(ao); } else if (base == 3u) { f = vec3f(al); }
		  else if (base == 4u) { f = vec3f(ta); } else if (base == 5u) { f = tc; }
		  if ((fac & 8u) != 0u) { f = 1.0 - f; }
		  var r = vec3f(0.0);
		  switch (fnc) {
		    case 1u: { r = cl; }
		    case 2u: { r = vec3f(al); }
		    case 3u: { r = f * co; }
		    case 4u: { r = f * co + cl; }
		    case 5u: { r = f * co + al; }
		    case 6u: { r = f * (co - cl); }
		    case 7u: { r = f * (co - cl) + cl; }
		    case 8u: { r = f * (co - cl) + al; }
		    case 9u: { r = cl - f * cl; }
		    case 16u: { r = al - f * cl; }
		    default: { }
		  }
		  r = clamp(r, vec3f(0.0), vec3f(1.0));
		  if (inv) { r = 1.0 - r; }
		  return r;
		}
		// a TMU's texture combine unit: its texel and the unit upstream's output (the detail factor and LOD fraction 0)
		fn gTmu(w: u32, l: vec4f, o: vec4f) -> vec4f {
		  let rgb = gCombine(w & 31u, (w >> 5u) & 15u, ((w >> 18u) & 1u) != 0u, l.rgb, o.rgb, l.a, o.a, 0.0, vec3f(0.0));
		  let a = gCombine((w >> 9u) & 31u, (w >> 14u) & 15u, ((w >> 19u) & 1u) != 0u, vec3f(l.a), vec3f(o.a), l.a, o.a, 0.0, vec3f(0.0)).x;
		  return vec4f(rgb, a);
		}
		// log2 of the texels a pixel step crosses at most (s t q interpolated in screen space: their steps are the triangle's planes'),
		// plus the bias
		fn gLod(tc: vec3f, size: vec2f, bias: f32) -> f32 {
		  let dx = dpdx(tc); let dy = dpdy(tc);
		  let uv = tc.xy / tc.z;
		  let a = (dx.xy - uv * dx.z) / tc.z * size;
		  let b = (dy.xy - uv * dy.z) / tc.z * size;
		  return log2(max(max(length(a), length(b)), 1e-30)) + bias;
		}
		fn gRgb(w: u32) -> vec3f { return vec3f(f32((w >> 16u) & 255u), f32((w >> 8u) & 255u), f32(w & 255u)) / 255.0; }
		// fog table entry k (words 15-26 and 28-31, four a word)
		fn gFogEntry(k: u32) -> f32 {
		  let word = k / 4u;
		  let at = select(16u + word, 15u + word, word < 12u);
		  return f32((u.s[at / 4u][at % 4u] >> ((k % 4u) * 8u)) & 255u) / 255.0;
		}
		// the table's fog for 1/w = q, between the entries at w = 2^(3 + k/4) / (8 - k%4) holding it
		fn gFogTable(q: f32) -> f32 {
		  if (!(q > 0.0)) { return gFogEntry(63u); }
		  let w = 1.0 / q;
		  if (!(w >= 1.0)) { return gFogEntry(0u); }
		  let fe = frexp(w);
		  let e = fe.exp - 1;
		  if (e >= 16) { return gFogEntry(63u); }
		  let j = clamp(floor(8.0 - 8.0 / (fe.fract * 2.0)), 0.0, 3.0);
		  let k = u32(e) * 4u + u32(j);
		  if (k >= 63u) { return gFogEntry(63u); }
		  let p = exp2(f32(e) + 3.0);
		  let w0 = p / (8.0 - j);
		  let w1 = select(exp2(f32(e) + 1.0), p / (7.0 - j), j < 3.0);
		  let f = clamp((w - w0) / (w1 - w0), 0.0, 1.0);
		  let a = gFogEntry(k);
		  return a + (gFogEntry(k + 1u) - a) * f;
		}
		// the W buffer's floating-point form of w = 1/q over 65535 (larger farther)
		fn gWDepth(q: f32) -> f32 {
		  if (!(q > 0.0)) { return 1.0; }
		  if (q >= 1.0) { return 0.0; }
		  let fe = frexp(q);
		  return min(65535.0, (2.0 - f32(fe.exp) - 2.0 * fe.fract) * 4096.0) / 65535.0;
		}

		fn shade(i: VOut, depth: ptr<function, f32>) -> vec4f {
		  let pipe = i32(S(0).x); let flags = i32(S(0).y); let afunc = i32(S(0).z);
		  let image = (flags & 16) != 0;
		  // every texture read first, where the control flow is uniform (WGSL wants it for the derivatives)
		  var t0 = textureSample(tex0, samp0, select(i.tc0.xy / i.tc0.z, i.tc0.xy, image)).bgra;
		  var t1 = textureSample(tex1, samp1, i.tc1.xy / i.tc1.z).bgra;
		  // Glide's TMUs: the level of detail as GlideRenderer.sample works it out (with the TMU's bias), not the card's own
		  let glide = pipe == 2;
		  let lod0 = gLod(i.tc0, vec2f(textureDimensions(tex0, 0)), S(3).y);
		  let lod1 = gLod(i.tc1, vec2f(textureDimensions(tex1, 0)), S(3).z);
		  if (glide) {
		    t0 = textureSampleLevel(tex0, samp0, i.tc0.xy / i.tc0.z, lod0).bgra;
		    t1 = textureSampleLevel(tex1, samp1, i.tc1.xy / i.tc1.z, lod1).bgra;
		  }
		  // RAVE: u/w v/w 1/w, v running up from the image's bottom row; the mipmap level as the software engine chose it: by the
		  // texels a pixel covers (the area, not the longer side as the card would), the level whose texels are no smaller than
		  // a pixel: (floor(log2 area) + 2) / 2, plus the bias
		  let ruv = vec2f(i.tc0.x / i.tc0.z, 1.0 - i.tc0.y / i.tc0.z);
		  let st = ruv * vec2f(textureDimensions(tex0, 0));
		  let sx = dpdx(st); let sy = dpdy(st);
		  let area = abs(sx.x * sy.y - sx.y * sy.x);
		  var level = 0.0;
		  if (area > 0.0) { level = max(0.0, floor((floor(log2(area)) + 2.0) * 0.5) + S(6).y); }
		  let rt = textureSampleLevel(tex0, samp0, ruv, level).bgra;
		  var c: vec4f;
		  if (pipe == 0) { // OpenGL: colours, texture coordinates and fog came times 1/w
		    let w = 1.0 / i.zw.y;
		    c = i.color * w;
		    if (image) { // an image: glDrawPixels' texels, glBitmap's mask in the raster colour
		      if ((flags & 32) != 0) { if (t0.a < 0.5) { discard; } } else { c = t0; }
		    } else {
		      if ((flags & 4) != 0) { c = env(i32(S(1).x), i32(S(1).y), c, t0, S(2)); }
		      if ((flags & 8) != 0) { c = env(i32(S(1).z), i32(S(1).w), c, t1, S(3)); }
		    }
		    if ((flags & 2) != 0) { let f = i.extra.x * w; c = vec4f(f * c.rgb + (1.0 - f) * S(4).rgb, c.a); }
		    if (afunc != 0 && !cmp(afunc, c.a, S(6).x)) { discard; }
		    *depth = clamp(i.zw.x, 0.0, 1.0);
		  } else if (glide) { // Glide (GlideRenderer.fragment): its words in GlideRenderer.gpuState
		    let it = clamp(i.color, vec4f(0.0), vec4f(1.0));
		    let ooz = i.zw.x; let q = i.zw.y;
		    let tex = gTmu(u.s[1].z, t0, gTmu(u.s[1].w, t1, vec4f(0.0)));
		    let ccw = u.s[2].x;
		    let cst = vec4f(gRgb(ccw), f32(ccw >> 24u) / 255.0);
		    let zA = clamp(ooz / 65535.0, 0.0, 1.0);
		    let cw = u.s[1].x; let aw = u.s[1].y;
		    let cl = select(it.rgb, cst.rgb, ((cw >> 9u) & 3u) == 1u);
		    let cos = (cw >> 11u) & 3u;
		    var co = it.rgb; if (cos == 1u) { co = tex.rgb; } else if (cos == 2u) { co = cst.rgb; }
		    let als = (aw >> 9u) & 3u; let aos = (aw >> 11u) & 3u;
		    var al = it.a; if (als == 1u) { al = cst.a; } else if (als == 2u) { al = zA; }
		    var ao = it.a; if (aos == 1u) { ao = tex.a; } else if (aos == 2u) { ao = cst.a; }
		    let key = u.s[2].z;
		    if ((flags & 512) != 0 && all(vec3u(floor(co * 255.0 + 0.5)) == vec3u((key >> 16u) & 255u, (key >> 8u) & 255u, key & 255u))) { discard; }
		    var rgb = gCombine(cw & 31u, (cw >> 5u) & 15u, ((cw >> 13u) & 1u) != 0u, cl, co, al, ao, tex.a, tex.rgb);
		    let a = gCombine(aw & 31u, (aw >> 5u) & 15u, ((aw >> 13u) & 1u) != 0u, vec3f(al), vec3f(ao), al, ao, tex.a, vec3f(tex.a)).x;
		    if (afunc != 0 && !cmp(afunc, floor(a * 255.0 + 0.5), S(0).w)) { discard; }
		    let misc = u.s[2].w;
		    let fm = misc & 255u;
		    if (fm != 0u) {
		      var f = zA;
		      if (fm == 1u) { f = it.a; } else if (fm == 2u) { f = gFogTable(q); }
		      var fc = gRgb(u.s[2].y);
		      if ((misc & 512u) != 0u) { fc = vec3f(0.0); }
		      if ((misc & 256u) != 0u) { rgb = f * fc; } else { rgb = rgb + f * (fc - rgb); }
		    }
		    c = vec4f(clamp(rgb, vec3f(0.0), vec3f(1.0)), clamp(a, 0.0, 1.0));
		    let dm = (misc >> 12u) & 7u;
		    var d = ooz / 65535.0;
		    if (dm == 2u || dm == 4u) { d = gWDepth(q); }
		    *depth = clamp(d + S(3).x, 0.0, 1.0);
		  } else { // RAVE (RaveRenderer.shade): colours as they are
		    var col = i.color;
		    let q = i.zw.y;
		    if (image) { // a bitmap: its texels, or its mask in the vertex colour
		      if ((flags & 32) != 0) { col = vec4f(col.rgb, t0.a * col.a); } else { col = vec4f(t0.rgb, t0.a * col.a); }
		    } else if ((flags & 128) != 0) {
		      if ((flags & 512) != 0 && all(floor(rt.rgb * 255.0 + 0.5) == floor(S(7).yzw * 255.0 + 0.5))) { discard; }
		      let op = i32(S(1).x);
		      var trgb = rt.rgb;
		      var ta = rt.a;
		      if ((op & 4) != 0) { trgb = ta * trgb + (1.0 - ta) * col.rgb; ta = col.a; }
		      else if ((op & 16) != 0) { trgb = (1.0 - trgb) * col.rgb + trgb * S(2).rgb; ta = ta * col.a; }
		      else { ta = ta * col.a; }
		      if ((op & 1) != 0) { trgb = min(trgb * i.tc1, vec3f(1.0)); }
		      if ((op & 2) != 0) { trgb = trgb + i.extra.xyz; }
		      col = vec4f(trgb, ta);
		    }
		    var a = col.a;
		    if (afunc == 0 && a <= 0.0) { discard; } // (fully transparent: nothing written, not even the depth)
		    let fogMode = i32(S(0).w);
		    if (fogMode != 0) {
		      var f: f32;
		      if (fogMode == 1) { f = a; a = 1.0; }
		      else {
		        let fp = S(5);
		        var d = 0.0;
		        if (q != 0.0) { d = 1.0 / q; }
		        if (fp.w > 0.0) { d = d / fp.w; }
		        if ((flags & 64) != 0 && fogMode != 2 && fp.y > fp.x) {
		          let e = fp.z * clamp((d - fp.x) / (fp.y - fp.x), 0.0, 1.0);
		          if (fogMode == 3) { f = exp(-3.0 * e); } else { f = exp(-4.0 * e * e); }
		        } else if (fogMode == 2) {
		          f = 1.0;
		          if (fp.y != fp.x) { f = (fp.y - d) / (fp.y - fp.x); }
		        } else if (fogMode == 3) { f = exp(-fp.z * d); } else { f = exp(-(fp.z * d) * (fp.z * d)); }
		      }
		      f = clamp(f, 0.0, 1.0);
		      col = vec4f(f * col.rgb + (1.0 - f) * S(4).rgb, col.a);
		    }
		    if (afunc != 0 && !cmp(afunc, a, S(6).x)) { discard; }
		    c = vec4f(clamp(col.rgb, vec3f(0.0), vec3f(1.0)), clamp(a, 0.0, 1.0));
		    // Z as it is (below the cleared 1), or 1/w scaled by 2^-20 (kQAPerspectiveZ_On: larger nearer, cleared to 0)
		    if (S(6).z != 0.0) { *depth = clamp(q * 9.5367431640625e-7, 0.0, 1.0); } else { *depth = clamp(i.zw.x, 0.0, 0.99999994); }
		  }
		  return c;
		}
		@fragment fn fs(i: VOut) -> FOut { var d = 0.0; let c = shade(i, &d); return FOut(c.bgra, d); }
		@fragment fn fsNoDepth(i: VOut) -> @location(0) vec4f { var d = 0.0; let c = shade(i, &d); return c.bgra; }

		@vertex fn vsFull(@builtin(vertex_index) k: u32) -> @builtin(position) vec4f {
		  return vec4f(f32((k & 1u) * 4u) - 1.0, f32((k >> 1u) * 4u) - 1.0, 0.0, 1.0);
		}
		// a clear: the colour as the stream gives it (B G R A), the depth in s[1].x
		@fragment fn fsClear() -> FOut { return FOut(S(0), S(1).x); }
		@fragment fn fsClearNoDepth() -> @location(0) vec4f { return S(0); }
		// a BLIT's depth: the other target's at the same place (the colour is not written)
		@fragment fn fsCopyDepth(@builtin(position) p: vec4f) -> FOut { return FOut(vec4f(0.0), textureLoad(depthSrc, vec2i(p.xy), 0)); }
		""";

	// ================================================================== opening

	private static volatile String lastError;
	/** Why the last {@link #open} gave null */
	public static String lastError(){ return lastError; }

	/** Held by every use of the device: the cards of programs that run side by side share it (and the callbacks' results) */
	private static final Object LOCK=new Object();
	/** The first card made: its device, shaders, pipelines and samplers are every card's */
	private static WgpuGpu3d first;

	/**
	 * A card (for one program's renderers: a stream, targets and textures of its own; the device is the process's), or null
	 * (see {@link #lastError}): no wgpu library, no adapter, or one without Depth32FloatStencil8
	 */
	public static Gpu3d open(){
		synchronized(LOCK){
			try{
				if(first!=null)return new WgpuGpu3d(first);
				Wgpu3dRenderer.loadLibrary();
				first=new WgpuGpu3d(null);
				lastError=null;
				return first;
			}catch(Throwable t){ lastError=t.getMessage()!=null?t.getMessage():t.toString(); return null; }
		}
	}

	// callback results (they run on the calling thread, inside the call or while it processes events)
	private static volatile MemorySegment gotAdapter=NULL,gotDevice=NULL;
	private static volatile int gotStatus;
	private static volatile String gotMessage;
	private static volatile boolean gotCallback;
	/** The device's validation and other errors, printed after each stream (a few only) */
	private static final StringBuilder errors=new StringBuilder();
	private static int errorsPrinted;

	@SuppressWarnings("unused") private static void onAdapter(int status,MemorySegment adapter,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotAdapter=adapter; gotMessage=Wgpu3dRenderer.string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onDevice(int status,MemorySegment device,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotDevice=device; gotMessage=Wgpu3dRenderer.string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onMap(int status,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotMessage=Wgpu3dRenderer.string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onError(MemorySegment device,int type,MemorySegment message,MemorySegment u1,MemorySegment u2){
		synchronized(errors){ if(errors.length()<4000)errors.append(Wgpu3dRenderer.string(message)).append('\n'); }
	}
	private static MemorySegment upcall(String name,FunctionDescriptor d){
		try{
			MethodHandle h=MethodHandles.lookup().findStatic(WgpuGpu3d.class,name,d.toMethodType());
			return Linker.nativeLinker().upcallStub(h,d,Arena.global());
		}catch(ReflectiveOperationException e){ throw new IllegalStateException(e); }
	}

	private final Arena arena=Arena.global();
	// the device and what is made once with it (the first card's, every card's)
	private MemorySegment instance,adapter,device,queue,module,mapStub;
	private MemorySegment bglUniform,bglTextures,bglDepth,layoutMain,layoutDepth;
	/** "wgpu-metal" or "wgpu-vulkan" */
	private String backendName;
	/** What draws: Metal or Vulkan through wgpu */
	/** The shaders have Glide's pixel pipeline (pipe 2) */
	@Override protected boolean glide(){return true;}
	public String backend(){ return backendName; }

	// the calls made often
	private final MethodHandle processEvents=fn("wgpuInstanceProcessEvents",v(P)),poll=fn("wgpuDevicePoll",r(U32,P,U32,P));
	private final MethodHandle createEncoder=fn("wgpuDeviceCreateCommandEncoder",r(P,P,P)),beginPass=fn("wgpuCommandEncoderBeginRenderPass",r(P,P,P));
	private final MethodHandle passEnd=fn("wgpuRenderPassEncoderEnd",v(P)),passRelease=fn("wgpuRenderPassEncoderRelease",v(P));
	private final MethodHandle setPipeline=fn("wgpuRenderPassEncoderSetPipeline",v(P,P)),setBindGroup=fn("wgpuRenderPassEncoderSetBindGroup",v(P,U32,P,SZ,P));
	private final MethodHandle setVertexBuffer=fn("wgpuRenderPassEncoderSetVertexBuffer",v(P,U32,P,U64,U64)),draw=fn("wgpuRenderPassEncoderDraw",v(P,U32,U32,U32,U32));
	private final MethodHandle setScissor=fn("wgpuRenderPassEncoderSetScissorRect",v(P,U32,U32,U32,U32)),setStencilReference=fn("wgpuRenderPassEncoderSetStencilReference",v(P,U32));
	private final MethodHandle setBlendConstant=fn("wgpuRenderPassEncoderSetBlendConstant",v(P,P));
	private final MethodHandle copyTextureToTexture=fn("wgpuCommandEncoderCopyTextureToTexture",v(P,P,P,P)),copyTextureToBuffer=fn("wgpuCommandEncoderCopyTextureToBuffer",v(P,P,P,P));
	private final MethodHandle finish=fn("wgpuCommandEncoderFinish",r(P,P,P)),encoderRelease=fn("wgpuCommandEncoderRelease",v(P));
	private final MethodHandle submit=fn("wgpuQueueSubmit",v(P,SZ,P)),commandsRelease=fn("wgpuCommandBufferRelease",v(P));
	private final MethodHandle writeBuffer=fn("wgpuQueueWriteBuffer",v(P,P,U64,P,SZ)),writeTexture=fn("wgpuQueueWriteTexture",v(P,P,P,SZ,P,P));
	private final MethodHandle mapAsync=fn("wgpuBufferMapAsync",r(FUTURE.layout,P,U64,SZ,SZ,CALLBACK_INFO.layout));
	private final MethodHandle mappedRange=fn("wgpuBufferGetConstMappedRange",r(P,P,SZ,SZ)),unmap=fn("wgpuBufferUnmap",v(P));

	/** A card on first's device, or (first null) the first card: the device made */
	private WgpuGpu3d(WgpuGpu3d first) throws Throwable {
		if(first!=null){
			instance=first.instance;adapter=first.adapter;device=first.device;queue=first.queue;module=first.module;mapStub=first.mapStub;
			bglUniform=first.bglUniform;bglTextures=first.bglTextures;bglDepth=first.bglDepth;layoutMain=first.layoutMain;layoutDepth=first.layoutDepth;
			backendName=first.backendName;white=first.white;pipelines=first.pipelines;samplers=first.samplers;
			return;
		}
		pipelines=new HashMap<>();samplers=new HashMap<>();
		Arena a=arena;
		boolean mac=System.getProperty("os.name","").toLowerCase().contains("mac");
		// instance: Vulkan on Windows and Linux, Metal on the Mac
		MemorySegment extras=a.allocate(INSTANCE_EXTRAS.layout);
		extras.set(INT,INSTANCE_EXTRAS.o("chain")+CHAINED.o("sType"),STYPE_INSTANCE_EXTRAS);
		extras.set(LONG,INSTANCE_EXTRAS.o("backends"),mac?INSTANCE_BACKEND_METAL:INSTANCE_BACKEND_VULKAN);
		extras.set(LONG,INSTANCE_EXTRAS.o("flags"),INSTANCE_FLAG_DEFAULT);
		MemorySegment idesc=a.allocate(INSTANCE_DESC.layout);
		idesc.set(ADDR,INSTANCE_DESC.o("next"),extras);
		instance=(MemorySegment)fn("wgpuCreateInstance",r(P,P)).invokeExact(idesc);
		if(instance.equals(NULL))throw new IllegalStateException("wgpuCreateInstance failed");
		// adapter
		MemorySegment opts=a.allocate(ADAPTER_OPTS.layout);
		opts.set(INT,ADAPTER_OPTS.o("featureLevel"),FEATURE_LEVEL_CORE);
		opts.set(INT,ADAPTER_OPTS.o("power"),POWER_HIGH);
		opts.set(INT,ADAPTER_OPTS.o("backend"),mac?BACKEND_METAL:BACKEND_VULKAN);
		MemorySegment cb=a.allocate(CALLBACK_INFO.layout);
		cb.set(INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		cb.set(ADDR,CALLBACK_INFO.o("callback"),upcall("onAdapter",v(U32,P,STR.layout,P,P)));
		gotCallback=false; gotAdapter=NULL;
		MemorySegment f=(MemorySegment)fn("wgpuInstanceRequestAdapter",r(FUTURE.layout,P,P,CALLBACK_INFO.layout)).invokeExact((SegmentAllocator)a,instance,opts,cb);
		for(int i=0;i<1000&&!gotCallback;i++){ processEvents.invokeExact(instance); if(!gotCallback)Thread.sleep(1); }
		if(gotStatus!=STATUS_SUCCESS||gotAdapter.equals(NULL))
			throw new IllegalStateException((mac?"Metal":"Vulkan")+": "+(gotMessage!=null&&!gotMessage.isEmpty()?gotMessage:"no graphics adapter"));
		adapter=gotAdapter;
		int has=(int)fn("wgpuAdapterHasFeature",r(U32,P,U32)).invokeExact(adapter,FEATURE_DEPTH32_STENCIL8);
		if(has==0)throw new IllegalStateException("the graphics card has no 32-bit float depth with stencil (Depth32FloatStencil8)");
		backendName=mac?"wgpu-metal":"wgpu-vulkan";
		// device, with Depth32FloatStencil8
		MemorySegment features=a.allocate(INT,1);
		features.set(INT,0,FEATURE_DEPTH32_STENCIL8);
		MemorySegment ddesc=a.allocate(DEVICE_DESC.layout);
		Wgpu3dRenderer.setString(a,ddesc,DEVICE_DESC.o("label"),"HyperZebra classic 3D");
		ddesc.set(LONG,DEVICE_DESC.o("featureCount"),1);
		ddesc.set(ADDR,DEVICE_DESC.o("features"),features);
		ddesc.set(INT,DEVICE_DESC.o("lost")+CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_SPONTANEOUS);
		ddesc.set(ADDR,DEVICE_DESC.o("error")+ERROR_INFO.o("callback"),upcall("onError",v(P,U32,STR.layout,P,P)));
		MemorySegment dcb=a.allocate(CALLBACK_INFO.layout);
		dcb.set(INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		dcb.set(ADDR,CALLBACK_INFO.o("callback"),upcall("onDevice",v(U32,P,STR.layout,P,P)));
		gotCallback=false; gotDevice=NULL;
		f=(MemorySegment)fn("wgpuAdapterRequestDevice",r(FUTURE.layout,P,P,CALLBACK_INFO.layout)).invokeExact((SegmentAllocator)a,adapter,ddesc,dcb);
		for(int i=0;i<1000&&!gotCallback;i++){ processEvents.invokeExact(instance); if(!gotCallback)Thread.sleep(1); }
		if(gotStatus!=STATUS_SUCCESS||gotDevice.equals(NULL))throw new IllegalStateException("device: "+gotMessage);
		device=gotDevice;
		queue=(MemorySegment)fn("wgpuDeviceGetQueue",r(P,P)).invokeExact(device);
		mapStub=upcall("onMap",v(U32,STR.layout,P,P));
		synchronized(errors){ errors.setLength(0); }
		// the shaders and their layouts
		MemorySegment src=a.allocate(WGSL.layout);
		src.set(INT,WGSL.o("chain")+CHAINED.o("sType"),STYPE_WGSL);
		Wgpu3dRenderer.setString(a,src,WGSL.o("code"),SHADER);
		MemorySegment sdesc=a.allocate(SHADER_DESC.layout);
		sdesc.set(ADDR,SHADER_DESC.o("next"),src);
		Wgpu3dRenderer.setString(a,sdesc,SHADER_DESC.o("label"),"HyperZebra classic 3D");
		module=(MemorySegment)fn("wgpuDeviceCreateShaderModule",r(P,P,P)).invokeExact(device,sdesc);
		checkErrors("shaders");
		bglUniform=bindGroupLayout(new int[][]{{0,0}});
		bglTextures=bindGroupLayout(new int[][]{{0,1},{1,2},{2,1},{3,2}});
		bglDepth=bindGroupLayout(new int[][]{{4,3}});
		layoutMain=pipelineLayout(bglUniform,bglTextures);
		layoutDepth=pipelineLayout(bglUniform,bglDepth);
		white=new Tex(1,1,1);
		white.texture=texture(1,1,1,FORMAT_RGBA8,TU_BINDING|TU_COPY_DST);
		writeLevel(white.texture,0,0,0,new int[]{0xffffffff},1,0,0,1,1);
		white.levels=1;
		checkErrors("setting up");
	}

	/** entries {binding, kind}: 0 the uniform buffer (a dynamic offset), 1 a float texture, 2 a filtering sampler, 3 a depth texture */
	private MemorySegment bindGroupLayout(int[][] entries) throws Throwable {
		Arena a=arena;
		MemorySegment es=a.allocate(BGL_ENTRY.layout,entries.length);
		for(int i=0;i<entries.length;i++){
			MemorySegment e=es.asSlice(i*BGL_ENTRY.size(),BGL_ENTRY.size());
			e.set(INT,BGL_ENTRY.o("binding"),entries[i][0]);
			e.set(LONG,BGL_ENTRY.o("visibility"),STAGE_VERTEX|STAGE_FRAGMENT);
			switch(entries[i][1]){
				case 0->{
					long b=BGL_ENTRY.o("buffer");
					e.set(INT,b+BUF_BIND.o("type"),BUF_UNIFORM);
					e.set(INT,b+BUF_BIND.o("dynamic"),1);
					e.set(LONG,b+BUF_BIND.o("minSize"),UNIFORM_BYTES);
				}
				case 1,3->{
					long t=BGL_ENTRY.o("texture");
					e.set(INT,t+TEX_BIND.o("sampleType"),entries[i][1]==3?SAMPLE_DEPTH:SAMPLE_FLOAT);
					e.set(INT,t+TEX_BIND.o("viewDim"),VIEWDIM_2D);
				}
				default->e.set(INT,BGL_ENTRY.o("sampler")+SAMP_BIND.o("type"),SAMPLER_FILTERING);
			}
		}
		MemorySegment desc=a.allocate(BGL_DESC.layout);
		desc.set(LONG,BGL_DESC.o("count"),entries.length);
		desc.set(ADDR,BGL_DESC.o("entries"),es);
		return (MemorySegment)fn("wgpuDeviceCreateBindGroupLayout",r(P,P,P)).invokeExact(device,desc);
	}
	private MemorySegment pipelineLayout(MemorySegment g0,MemorySegment g1) throws Throwable {
		MemorySegment layouts=arena.allocate(P,2);
		layouts.setAtIndex(ADDR,0,g0);
		layouts.setAtIndex(ADDR,1,g1);
		MemorySegment pl=arena.allocate(PL_DESC.layout);
		pl.set(LONG,PL_DESC.o("count"),2);
		pl.set(ADDR,PL_DESC.o("layouts"),layouts);
		return (MemorySegment)fn("wgpuDeviceCreatePipelineLayout",r(P,P,P)).invokeExact(device,pl);
	}

	/** The device's errors since the last check, thrown (setting up) */
	private static void checkErrors(String what){
		synchronized(errors){
			if(errors.length()==0)return;
			String e=errors.toString().trim();errors.setLength(0);
			throw new IllegalStateException("wgpu ("+what+"): "+e);
		}
	}
	/** The device's errors since the last check, printed (a few: drawing goes on) */
	private static void reportErrors(String what){
		synchronized(errors){
			if(errors.length()==0)return;
			if(errorsPrinted++<8)System.err.println("[gpu] wgpu ("+what+"): "+errors.toString().trim());
			errors.setLength(0);
		}
	}

	// ================================================================== resources

	private MemorySegment buffer(long size,long usage) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment desc=a.allocate(BUFFER_DESC.layout);
			desc.set(LONG,BUFFER_DESC.o("usage"),usage);
			desc.set(LONG,BUFFER_DESC.o("size"),Math.max(16,(size+3)&~3L));
			return (MemorySegment)fn("wgpuDeviceCreateBuffer",r(P,P,P)).invokeExact(device,desc);
		}
	}
	private MemorySegment texture(int w,int h,int mips,int format,long usage) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment desc=a.allocate(TEX_DESC.layout);
			desc.set(LONG,TEX_DESC.o("usage"),usage);
			desc.set(INT,TEX_DESC.o("dimension"),DIM_2D);
			long s=TEX_DESC.o("size");
			desc.set(INT,s+EXTENT.o("w"),w);desc.set(INT,s+EXTENT.o("h"),h);desc.set(INT,s+EXTENT.o("d"),1);
			desc.set(INT,TEX_DESC.o("format"),format);
			desc.set(INT,TEX_DESC.o("mips"),mips);
			desc.set(INT,TEX_DESC.o("samples"),1);
			return (MemorySegment)fn("wgpuDeviceCreateTexture",r(P,P,P)).invokeExact(device,desc);
		}
	}
	/** A view of the first mips levels (aspect: ASPECT_ALL, or ASPECT_DEPTH for a depth-stencil texture's depth) */
	private MemorySegment view(MemorySegment texture,int mips,int aspect) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment d=a.allocate(VIEW_DESC.layout);
			d.set(INT,VIEW_DESC.o("dimension"),VIEWDIM_2D);
			d.set(INT,VIEW_DESC.o("mips"),mips);
			d.set(INT,VIEW_DESC.o("layers"),1);
			d.set(INT,VIEW_DESC.o("aspect"),aspect);
			return (MemorySegment)fn("wgpuTextureCreateView",r(P,P,P)).invokeExact(texture,d);
		}
	}
	private static void release(String fn,MemorySegment s) throws Throwable {
		if(s!=null&&!s.equals(NULL))fn(fn,v(P)).invokeExact(s);
	}
	/** argb rows (row stride w ints, from (sx, sy) of it) into a rectangle of a texture's level */
	private void writeLevel(MemorySegment texture,int level,int x,int y,int[] argb,int stride,int sx,int sy,int w,int h) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment px=a.allocate((long)w*h*4);
			for(int j=0;j<h;j++)MemorySegment.copy(argb,(sy+j)*stride+sx,px,INT,(long)j*w*4,w);
			MemorySegment dst=a.allocate(TEX_COPY.layout);
			dst.set(ADDR,TEX_COPY.o("texture"),texture);
			dst.set(INT,TEX_COPY.o("mip"),level);
			dst.set(INT,TEX_COPY.o("origin")+ORIGIN.o("x"),x);dst.set(INT,TEX_COPY.o("origin")+ORIGIN.o("y"),y);
			dst.set(INT,TEX_COPY.o("aspect"),ASPECT_ALL);
			MemorySegment layout=a.allocate(BUF_LAYOUT.layout);
			layout.set(INT,BUF_LAYOUT.o("bytesPerRow"),w*4);
			layout.set(INT,BUF_LAYOUT.o("rowsPerImage"),h);
			MemorySegment size=extent(a,w,h);
			writeTexture.invokeExact(queue,dst,px,px.byteSize(),layout,size);
		}
	}
	private static MemorySegment extent(Arena a,int w,int h){
		MemorySegment size=a.allocate(EXTENT.layout);
		size.set(INT,EXTENT.o("w"),w);size.set(INT,EXTENT.o("h"),h);size.set(INT,EXTENT.o("d"),1);
		return size;
	}

	/** A texture of the stream: its levels as given so far, views of the first n levels by n */
	private static final class Tex {
		final int w,h,mips;
		MemorySegment texture;
		int levels;
		final MemorySegment[] views;
		Tex(int w,int h,int mips){ this.w=w; this.h=h; this.mips=mips; views=new MemorySegment[mips+1]; }
	}
	private final Map<Integer,Tex> textures=new HashMap<>();
	/** The 1 x 1 white texture of a unit with none */
	private Tex white;
	private MemorySegment viewOf(Tex t,int count) throws Throwable {
		if(t.views[count]==null)t.views[count]=view(t.texture,count,ASPECT_ALL);
		return t.views[count];
	}
	/** Samplers by GL's min filter, mag filter and wraps */
	private Map<Long,MemorySegment> samplers;
	private MemorySegment sampler(int min,int mag,int wrapS,int wrapT) throws Throwable {
		long key=(long)(min&0xffff)<<48|(long)(mag&0xffff)<<32|(long)(wrapS&0xffff)<<16|(wrapT&0xffff);
		MemorySegment s=samplers.get(key);
		if(s!=null)return s;
		try(Arena a=Arena.ofConfined()){
			MemorySegment sd=a.allocate(SAMPLER_DESC.layout);
			sd.set(INT,SAMPLER_DESC.o("u"),wrap(wrapS));sd.set(INT,SAMPLER_DESC.o("v"),wrap(wrapT));sd.set(INT,SAMPLER_DESC.o("w"),ADDR_CLAMP);
			sd.set(INT,SAMPLER_DESC.o("mag"),mag==GL_LINEAR?FILTER_LINEAR:FILTER_NEAREST);
			// GL_LINEAR, GL_LINEAR_MIPMAP_NEAREST (0x2701), GL_LINEAR_MIPMAP_LINEAR (0x2703): linear within a level;
			// GL_*_MIPMAP_LINEAR (0x2702, 0x2703): between levels
			sd.set(INT,SAMPLER_DESC.o("min"),min==GL_LINEAR||min==0x2701||min==0x2703?FILTER_LINEAR:FILTER_NEAREST);
			sd.set(INT,SAMPLER_DESC.o("mip"),min==0x2702||min==0x2703?FILTER_LINEAR:FILTER_NEAREST);
			sd.set(FLOAT,SAMPLER_DESC.o("lodMax"),32f);
			sd.set(ValueLayout.JAVA_SHORT,SAMPLER_DESC.o("aniso"),(short)1);
			s=(MemorySegment)fn("wgpuDeviceCreateSampler",r(P,P,P)).invokeExact(device,sd);
		}
		samplers.put(key,s);
		return s;
	}
	private static int wrap(int m){ return m==GL_REPEAT?ADDR_REPEAT:m==0x8370?ADDR_MIRROR:ADDR_CLAMP; }

	/** The texture bind groups made, by what they hold (a texture id 0: white) */
	private record TexKey(int id0,int levels0,long sampler0,int id1,int levels1,long sampler1){}
	private final Map<TexKey,MemorySegment> textureGroups=new HashMap<>();

	/** A target: its colour, its depth and stencil (null without), what its first pass starts it with */
	private static final class Target {
		int w,h,flags;
		MemorySegment color,colorView,ds,dsView,depthView,depthGroup;
		/** Made and not yet drawn into: colour 0, depth 1, stencil 0 */
		boolean fresh=true;
		/** A clear of the whole target before anything was drawn: the load operations of its next pass */
		float[] clearColor;
		float clearDepth=Float.NaN;
		int clearStencil=-1;
		boolean pending(){ return fresh||clearColor!=null||!Float.isNaN(clearDepth)||clearStencil>=0; }
	}
	private final Map<Integer,Target> targets=new HashMap<>();

	private Target makeTarget(int w,int h,int flags) throws Throwable {
		Target t=new Target();
		t.w=w;t.h=h;t.flags=flags;
		t.color=texture(w,h,1,FORMAT_RGBA8,TU_ATTACHMENT|TU_COPY_SRC|TU_COPY_DST);
		t.colorView=view(t.color,1,ASPECT_ALL);
		if((flags&1)!=0){
			t.ds=texture(w,h,1,FORMAT_DEPTH_STENCIL,TU_ATTACHMENT|TU_COPY_SRC|TU_BINDING);
			t.dsView=view(t.ds,1,ASPECT_ALL);
			t.depthView=view(t.ds,1,ASPECT_DEPTH);
		}
		return t;
	}
	private void releaseTarget(Target t) throws Throwable {
		release("wgpuBindGroupRelease",t.depthGroup);
		release("wgpuTextureViewRelease",t.colorView);release("wgpuTextureViewRelease",t.dsView);release("wgpuTextureViewRelease",t.depthView);
		release("wgpuTextureRelease",t.color);release("wgpuTextureRelease",t.ds);
	}

	// ================================================================== the stream

	/** The uniform slots of a stream, its buffer (capacity in slots) and bind group */
	private int[] slotData=new int[0];
	private int slotCount,slotCapacity;
	private MemorySegment uniformBuffer,uniformGroup;
	/** The stream as the vertex buffer (capacity in bytes) */
	private MemorySegment vertexBuffer;
	private long vertexCapacity;

	// while a stream runs
	private MemorySegment encoder,pass,dyn;
	private Target cur;
	private final int[] fixed=new int[FIXED];
	private final int[] uniforms=new int[UNIFORMS];
	/** The texture state of each unit: id, min, mag, wrapS, wrapT, maxLevel */
	private final int[][] units=new int[UNITS][6];
	private boolean slotDirty=true;
	private int slot=-1;
	// what the open pass has set
	private MemorySegment passPipeline,passTextures;
	private int passSlot,passStencil;
	private final int[] passScissor=new int[4];
	private final double[] passBlend=new double[4];
	private boolean passBlendSet;

	@Override protected void run(int[] ops,int n){ synchronized(LOCK){ runLocked(ops,n); } }
	private void runLocked(int[] ops,int n){
		try(Arena a=Arena.ofConfined()){
			runStream(a,ops,n);
		}catch(Throwable t){
			pass=null;encoder=null;
			if(errorsPrinted++<8)System.err.println("[gpu] drawing on the graphics card failed: "+t);
		}
		reportErrors("drawing");
	}

	private void runStream(Arena a,int[] o,int n) throws Throwable {
		// the slots it may take: one for each draw, clear and copy at most
		int need=1;
		for(int i=0;i<n;){
			switch(o[i]){
				case OP_TARGET->i+=5; case OP_DROP->i+=2; case OP_FIXED->i+=1+FIXED; case OP_UNIFORMS->i+=1+UNIFORMS; case OP_TEX->i+=8;
				case OP_DRAW->{need++;i=(o[i+3]+o[i+2])*VERTEX;}
				case OP_CLEAR->{need++;i+=8;} case OP_BLIT->{need++;i+=7;}
				default->throw new IllegalStateException("gpu3d: op "+o[i]+" at "+i);
			}
		}
		ensureUniforms(need);
		long bytes=(long)n*4;
		if(vertexBuffer==null||vertexCapacity<bytes){
			release("wgpuBufferRelease",vertexBuffer);
			vertexCapacity=Math.max(1<<20,Long.highestOneBit(bytes)*2);
			vertexBuffer=buffer(vertexCapacity,BU_VERTEX|BU_COPY_DST);
		}
		slotCount=0;slot=-1;slotDirty=true;
		dyn=a.allocate(INT);
		encoder=(MemorySegment)createEncoder.invokeExact(device,NULL);
		for(int i=0;i<n;){
			switch(o[i]){
				case OP_TARGET->{
					int id=o[i+1],w=o[i+2],h=o[i+3],fl=o[i+4];
					endPass();
					Target t=targets.get(id);
					if(t!=null&&(t.w!=w||t.h!=h||t.flags!=fl)){releaseTarget(t);targets.remove(id);t=null;}
					if(t==null&&w>0&&h>0){t=makeTarget(w,h,fl);targets.put(id,t);}
					cur=t;slotDirty=true;
					i+=5;
				}
				case OP_DROP->{
					Target t=targets.remove(o[i+1]);
					if(t!=null){if(t==cur){endPass();cur=null;}releaseTarget(t);}
					i+=2;
				}
				case OP_FIXED->{System.arraycopy(o,i+1,fixed,0,FIXED);i+=1+FIXED;}
				case OP_UNIFORMS->{System.arraycopy(o,i+1,uniforms,0,UNIFORMS);slotDirty=true;i+=1+UNIFORMS;}
				case OP_TEX->{System.arraycopy(o,i+2,units[o[i+1]],0,6);i+=8;}
				case OP_DRAW->{
					int prim=o[i+1],count=o[i+2],first=o[i+3];
					if(cur!=null&&count>0){
						beginCurrent(a);
						if(primitiveState(a,prim==POINTS?TOPOLOGY_POINTS:prim==LINES?TOPOLOGY_LINES:TOPOLOGY_TRIANGLES))
							draw.invokeExact(pass,count,1,first,0);
					}
					i=(first+count)*VERTEX;
				}
				case OP_CLEAR->{if(cur!=null)clear(a,o,i);i+=8;}
				case OP_BLIT->{
					Target from=targets.get(o[i+1]);
					if(from!=null&&cur!=null&&from!=cur)blit(a,from,o[i+2],o[i+3],o[i+4],o[i+5],o[i+6]);
					i+=7;
				}
				default->throw new IllegalStateException("gpu3d: op "+o[i]+" at "+i);
			}
		}
		endPass();
		// the uniforms and the vertices go up before the commands that use them run
		if(slotCount>0){
			MemorySegment u=a.allocate((long)slotCount*SLOT);
			MemorySegment.copy(slotData,0,u,INT,0,slotCount*SLOT_FLOATS);
			writeBuffer.invokeExact(queue,uniformBuffer,0L,u,u.byteSize());
		}
		if(n>0){
			MemorySegment vs=a.allocate(bytes);
			MemorySegment.copy(o,0,vs,INT,0,n);
			writeBuffer.invokeExact(queue,vertexBuffer,0L,vs,bytes);
		}
		submit(a);
	}

	private void ensureUniforms(int slots) throws Throwable {
		if(uniformBuffer!=null&&slotCapacity>=slots)return;
		release("wgpuBindGroupRelease",uniformGroup);release("wgpuBufferRelease",uniformBuffer);
		slotCapacity=Math.max(256,Integer.highestOneBit(slots)*2);
		slotData=new int[slotCapacity*SLOT_FLOATS];
		uniformBuffer=buffer((long)slotCapacity*SLOT,BU_UNIFORM|BU_COPY_DST);
		try(Arena a=Arena.ofConfined()){
			MemorySegment e=a.allocate(BG_ENTRY.layout);
			e.set(ADDR,BG_ENTRY.o("buffer"),uniformBuffer);
			e.set(LONG,BG_ENTRY.o("size"),UNIFORM_BYTES);
			uniformGroup=bindGroup(a,bglUniform,e,1);
		}
	}
	private MemorySegment bindGroup(Arena a,MemorySegment layout,MemorySegment entries,int count) throws Throwable {
		MemorySegment desc=a.allocate(BG_DESC.layout);
		desc.set(ADDR,BG_DESC.o("layout"),layout);
		desc.set(LONG,BG_DESC.o("count"),count);
		desc.set(ADDR,BG_DESC.o("entries"),entries);
		return (MemorySegment)fn("wgpuDeviceCreateBindGroup",r(P,P,P)).invokeExact(device,desc);
	}
	/** A new slot: the stream's uniforms and the current target's view */
	private int newSlot(int[] values,int count){
		int at=slotCount*SLOT_FLOATS;
		System.arraycopy(values,0,slotData,at,count);
		java.util.Arrays.fill(slotData,at+count,at+SLOT_FLOATS,0);
		if(cur!=null&&count==UNIFORMS){slotData[at+32]=Float.floatToRawIntBits(2f/cur.w);slotData[at+33]=Float.floatToRawIntBits(2f/cur.h);}
		return slotCount++;
	}

	private void submit(Arena a) throws Throwable {
		MemorySegment cmd=(MemorySegment)finish.invokeExact(encoder,NULL);
		MemorySegment cmds=a.allocate(P);
		cmds.set(ADDR,0,cmd);
		submit.invokeExact(queue,1L,cmds);
		commandsRelease.invokeExact(cmd);
		encoderRelease.invokeExact(encoder);
		encoder=null;
	}

	// ---- passes

	/** A pass into t, started as t's pending clears say (or loading what it holds) */
	private MemorySegment openPass(Arena a,Target t) throws Throwable {
		MemorySegment ca=a.allocate(COLOR_ATT.layout);
		ca.set(ADDR,COLOR_ATT.o("view"),t.colorView);
		ca.set(INT,COLOR_ATT.o("depthSlice"),UNDEFINED_U32);
		float[] cc=t.clearColor!=null?t.clearColor:t.fresh?new float[4]:null;
		ca.set(INT,COLOR_ATT.o("load"),cc!=null?LOAD_CLEAR:LOAD_LOAD);
		ca.set(INT,COLOR_ATT.o("store"),STORE_STORE);
		if(cc!=null){
			long c=COLOR_ATT.o("clear");
			ca.set(DOUBLE,c+COLOR.o("r"),cc[0]);ca.set(DOUBLE,c+COLOR.o("g"),cc[1]);ca.set(DOUBLE,c+COLOR.o("b"),cc[2]);ca.set(DOUBLE,c+COLOR.o("a"),cc[3]);
		}
		MemorySegment pd=a.allocate(PASS_DESC.layout);
		pd.set(LONG,PASS_DESC.o("colorCount"),1);
		pd.set(ADDR,PASS_DESC.o("colors"),ca);
		if(t.ds!=null){
			MemorySegment da=a.allocate(DEPTH_ATT.layout);
			da.set(ADDR,DEPTH_ATT.o("view"),t.dsView);
			boolean cd=t.fresh||!Float.isNaN(t.clearDepth),cs=t.fresh||t.clearStencil>=0;
			da.set(INT,DEPTH_ATT.o("depthLoad"),cd?LOAD_CLEAR:LOAD_LOAD);
			da.set(INT,DEPTH_ATT.o("depthStore"),STORE_STORE);
			da.set(FLOAT,DEPTH_ATT.o("depthClear"),Float.isNaN(t.clearDepth)?1f:t.clearDepth);
			da.set(INT,DEPTH_ATT.o("stencilLoad"),cs?LOAD_CLEAR:LOAD_LOAD);
			da.set(INT,DEPTH_ATT.o("stencilStore"),STORE_STORE);
			da.set(INT,DEPTH_ATT.o("stencilClear"),Math.max(0,t.clearStencil));
			pd.set(ADDR,PASS_DESC.o("depth"),da);
		}
		t.fresh=false;t.clearColor=null;t.clearDepth=Float.NaN;t.clearStencil=-1;
		return (MemorySegment)beginPass.invokeExact(encoder,pd);
	}
	/** The pass into the current target, opened when there is none */
	private void beginCurrent(Arena a) throws Throwable {
		if(pass!=null)return;
		pass=openPass(a,cur);
		setVertexBuffer.invokeExact(pass,0,vertexBuffer,0L,WHOLE_SIZE);
		passPipeline=null;passTextures=null;passSlot=-1;passStencil=-1;passBlendSet=false;
		passScissor[0]=0;passScissor[1]=0;passScissor[2]=cur.w;passScissor[3]=cur.h; // (a pass starts with the whole target)
	}
	private void endPass() throws Throwable {
		if(pass==null)return;
		passEnd.invokeExact(pass);passRelease.invokeExact(pass);
		pass=null;
	}
	/** t's pending clears done now (in a pass of their own), before something other than drawing touches it */
	private void settle(Arena a,Target t) throws Throwable {
		if(!t.pending())return;
		MemorySegment p=openPass(a,t);
		passEnd.invokeExact(p);passRelease.invokeExact(p);
	}

	// ---- the state of a draw

	/** The scissor of the fixed state within the target: x y w h */
	private int[] scissor(){
		int x0=0,y0=0,x1=cur.w,y1=cur.h;
		if((fixed[0]&FX_SCISSOR)!=0){
			x0=Math.max(0,fixed[19]);y0=Math.max(0,fixed[20]);
			x1=Math.min(cur.w,fixed[19]+Math.max(0,fixed[21]));y1=Math.min(cur.h,fixed[20]+Math.max(0,fixed[22]));
		}
		return new int[]{x0,y0,Math.max(0,x1-x0),Math.max(0,y1-y0)};
	}
	private void scissorTo(int[] s) throws Throwable {
		if(s[0]==passScissor[0]&&s[1]==passScissor[1]&&s[2]==passScissor[2]&&s[3]==passScissor[3])return;
		setScissor.invokeExact(pass,s[0],s[1],s[2],s[3]);
		System.arraycopy(s,0,passScissor,0,4);
	}
	private void bindSlot(int s) throws Throwable {
		if(s==passSlot)return;
		dyn.set(INT,0,s*SLOT);
		setBindGroup.invokeExact(pass,0,uniformGroup,1L,dyn);
		passSlot=s;
	}
	private void stencilReference(int ref) throws Throwable {
		if(cur.ds==null||ref==passStencil)return;
		setStencilReference.invokeExact(pass,ref);
		passStencil=ref;
	}
	/** Everything a primitive draws with set on the pass; false when the scissor leaves nothing */
	private boolean primitiveState(Arena a,int topology) throws Throwable {
		int[] s=scissor();
		if(s[2]==0||s[3]==0)return false;
		MemorySegment p=pipeline(primitiveKey(topology));
		if(p!=passPipeline){setPipeline.invokeExact(pass,p);passPipeline=p;}
		if(slotDirty||slot<0){slot=newSlot(uniforms,UNIFORMS);slotDirty=false;}
		bindSlot(slot);
		MemorySegment tg=textureGroup(a);
		if(tg!=passTextures){setBindGroup.invokeExact(pass,1,tg,0L,NULL);passTextures=tg;}
		scissorTo(s);
		stencilReference(Math.max(0,Math.min(255,fixed[13]))); // (GL clamps the reference)
		if((fixed[0]&FX_BLEND)!=0){
			// GL's CONSTANT_ALPHA (WebGPU has none): the constant's alpha in every channel
			boolean alpha=false;for(int k=2;k<6;k++)if(fixed[k]==0x8003||fixed[k]==0x8004)alpha=true;
			double b0=Float.intBitsToFloat(fixed[8]),b1=Float.intBitsToFloat(fixed[9]),b2=Float.intBitsToFloat(fixed[10]),b3=Float.intBitsToFloat(fixed[11]);
			if(alpha){b0=b1=b2=b3;}
			if(!passBlendSet||b0!=passBlend[0]||b1!=passBlend[1]||b2!=passBlend[2]||b3!=passBlend[3]){
				MemorySegment c=a.allocate(COLOR.layout);
				c.set(DOUBLE,COLOR.o("r"),b0);c.set(DOUBLE,COLOR.o("g"),b1);c.set(DOUBLE,COLOR.o("b"),b2);c.set(DOUBLE,COLOR.o("a"),b3);
				setBlendConstant.invokeExact(pass,c);
				passBlend[0]=b0;passBlend[1]=b1;passBlend[2]=b2;passBlend[3]=b3;passBlendSet=true;
			}
		}
		return true;
	}
	/** The bind group of the units' textures as the stream set them */
	private MemorySegment textureGroup(Arena a) throws Throwable {
		Tex[] ts=new Tex[UNITS];int[] counts=new int[UNITS];long[] keys=new long[UNITS];int[] ids=new int[UNITS];
		for(int k=0;k<UNITS;k++){
			int[] u=units[k];
			Tex t=u[0]!=0?textures.get(u[0]):null;
			if(t==null||t.levels==0){ts[k]=white;ids[k]=0;counts[k]=1;keys[k]=0;continue;}
			ts[k]=t;ids[k]=u[0];
			// (a min filter that is no mipmap one samples the base level only, as GL does)
			counts[k]=u[1]==GL_NEAREST||u[1]==GL_LINEAR?1:Math.max(0,Math.min(u[5],t.levels-1))+1;
			keys[k]=(long)(u[1]&0xffff)<<48|(long)(u[2]&0xffff)<<32|(long)(u[3]&0xffff)<<16|(u[4]&0xffff);
		}
		TexKey key=new TexKey(ids[0],counts[0],keys[0],ids[1],counts[1],keys[1]);
		MemorySegment g=textureGroups.get(key);
		if(g!=null)return g;
		MemorySegment es=a.allocate(BG_ENTRY.layout,4);
		for(int k=0;k<UNITS;k++){
			int[] u=units[k];
			MemorySegment tv=es.asSlice((2*k)*BG_ENTRY.size(),BG_ENTRY.size());
			tv.set(INT,BG_ENTRY.o("binding"),2*k);
			tv.set(ADDR,BG_ENTRY.o("view"),viewOf(ts[k],counts[k]));
			MemorySegment sv=es.asSlice((2*k+1)*BG_ENTRY.size(),BG_ENTRY.size());
			sv.set(INT,BG_ENTRY.o("binding"),2*k+1);
			sv.set(ADDR,BG_ENTRY.o("sampler"),ids[k]==0?sampler(GL_NEAREST,GL_NEAREST,GL_CLAMP_TO_EDGE,GL_CLAMP_TO_EDGE):sampler(u[1],u[2],u[3],u[4]));
		}
		g=bindGroup(a,bglTextures,es,4);
		textureGroups.put(key,g);
		return g;
	}

	// ---- clears and copies

	private void clear(Arena a,int[] o,int i) throws Throwable {
		int m=o[i+1],fl=fixed[0];
		boolean d=cur.ds!=null;
		int mask=writeMask(fl);
		boolean colour=(m&1)!=0&&mask!=0,depth=d&&(m&2)!=0&&(fl&FX_DEPTH_WRITE)!=0,stencil=d&&(m&4)!=0&&(fixed[15]&255)!=0;
		if(!colour&&!depth&&!stencil)return;
		float cr=Float.intBitsToFloat(o[i+2]),cg=Float.intBitsToFloat(o[i+3]),cb=Float.intBitsToFloat(o[i+4]),ca=Float.intBitsToFloat(o[i+5]);
		float cz=Float.intBitsToFloat(o[i+6]);int cs=o[i+7]&255;
		int[] s=scissor();
		boolean whole=s[0]==0&&s[1]==0&&s[2]==cur.w&&s[3]==cur.h;
		if(pass==null&&whole&&(!colour||mask==15)&&(!stencil||(fixed[15]&255)==255)){
			// nothing drawn into it yet in this pass: the next pass starts with it
			if(colour)cur.clearColor=new float[]{cr,cg,cb,ca};
			if(depth)cur.clearDepth=cz;
			if(stencil)cur.clearStencil=cs;
			return;
		}
		if(s[2]==0||s[3]==0)return;
		beginCurrent(a);
		MemorySegment p=pipeline(new Key(1,TOPOLOGY_TRIANGLES,d,COMPARE_ALWAYS,depth,COMPARE_ALWAYS,STENCIL_KEEP,STENCIL_KEEP,
			stencil?STENCIL_REPLACE:STENCIL_KEEP,0xff,stencil?fixed[15]&255:0,false,BLEND_ADD,FACTOR_ONE,1,BLEND_ADD,FACTOR_ONE,1,colour?mask:0));
		if(p!=passPipeline){setPipeline.invokeExact(pass,p);passPipeline=p;}
		int[] values=new int[8];values[0]=Float.floatToRawIntBits(cr);values[1]=Float.floatToRawIntBits(cg);values[2]=Float.floatToRawIntBits(cb);
		values[3]=Float.floatToRawIntBits(ca);values[4]=Float.floatToRawIntBits(cz);
		bindSlot(newSlot(values,8));
		if(passTextures==null||isDepthGroup(passTextures)){MemorySegment tg=textureGroup(a);setBindGroup.invokeExact(pass,1,tg,0L,NULL);passTextures=tg;}
		scissorTo(s);
		stencilReference(cs);
		draw.invokeExact(pass,3,1,0,0);
	}
	private boolean isDepthGroup(MemorySegment g){
		for(Target t:targets.values())if(g.equals(t.depthGroup))return true;
		return false;
	}

	/** A rectangle of another target into the current one at the same place (mask 1 colour, 2 depth) */
	private void blit(Arena a,Target from,int x,int y,int w,int h,int mask) throws Throwable {
		int[] s=scissor(); // (a blit goes through the scissor, and no other test)
		int x0=Math.max(s[0],x),y0=Math.max(s[1],y),x1=Math.min(Math.min(x+w,s[0]+s[2]),Math.min(from.w,cur.w)),y1=Math.min(Math.min(y+h,s[1]+s[3]),Math.min(from.h,cur.h));
		if(x1<=x0||y1<=y0)return;
		endPass();
		settle(a,from);
		if((mask&1)!=0){
			settle(a,cur);
			MemorySegment src=a.allocate(TEX_COPY.layout),dst=a.allocate(TEX_COPY.layout);
			src.set(ADDR,TEX_COPY.o("texture"),from.color);src.set(INT,TEX_COPY.o("aspect"),ASPECT_ALL);
			src.set(INT,TEX_COPY.o("origin")+ORIGIN.o("x"),x0);src.set(INT,TEX_COPY.o("origin")+ORIGIN.o("y"),y0);
			dst.set(ADDR,TEX_COPY.o("texture"),cur.color);dst.set(INT,TEX_COPY.o("aspect"),ASPECT_ALL);
			dst.set(INT,TEX_COPY.o("origin")+ORIGIN.o("x"),x0);dst.set(INT,TEX_COPY.o("origin")+ORIGIN.o("y"),y0);
			copyTextureToTexture.invokeExact(encoder,src,dst,extent(a,x1-x0,y1-y0));
		}
		if((mask&2)!=0&&from.ds!=null&&cur.ds!=null){
			beginCurrent(a);
			MemorySegment p=pipeline(new Key(2,TOPOLOGY_TRIANGLES,true,COMPARE_ALWAYS,true,COMPARE_ALWAYS,STENCIL_KEEP,STENCIL_KEEP,STENCIL_KEEP,0xff,0,
				false,BLEND_ADD,FACTOR_ONE,1,BLEND_ADD,FACTOR_ONE,1,0));
			setPipeline.invokeExact(pass,p);passPipeline=p;
			if(slot<0||slotDirty){slot=newSlot(uniforms,UNIFORMS);slotDirty=false;}
			bindSlot(slot);
			if(from.depthGroup==null){
				MemorySegment e=a.allocate(BG_ENTRY.layout);
				e.set(INT,BG_ENTRY.o("binding"),4);
				e.set(ADDR,BG_ENTRY.o("view"),from.depthView);
				from.depthGroup=bindGroup(a,bglDepth,e,1);
			}
			setBindGroup.invokeExact(pass,1,from.depthGroup,0L,NULL);passTextures=from.depthGroup;
			scissorTo(new int[]{x0,y0,x1-x0,y1-y0});
			draw.invokeExact(pass,3,1,0,0);
		}
	}

	// ---- pipelines

	/**
	 * What a pipeline is made of: kind (0 the stream's primitives, 1 a clear, 2 a depth copy), topology, whether the target has
	 * depth and stencil, then WebGPU's numbers for the depth compare and write, the stencil compare, its operations and masks,
	 * blending (operation, source and destination factors of colour, then of alpha) and the colour write mask
	 */
	private record Key(int kind,int topology,boolean depth,int depthCompare,boolean depthWrite,int stencilCompare,int stencilFail,
		int stencilDepthFail,int stencilPass,int stencilRead,int stencilWrite,boolean blend,int colorOp,int colorSrc,int colorDst,
		int alphaOp,int alphaSrc,int alphaDst,int writeMask){}
	private Map<Key,MemorySegment> pipelines;

	private static int writeMask(int fl){
		return ((fl&FX_MASK0)!=0?1:0)|((fl&FX_MASK1)!=0?2:0)|((fl&FX_MASK2)!=0?4:0)|((fl&FX_MASK3)!=0?8:0);
	}
	private static int compare(int gl){ return gl>=GL_NEVER&&gl<=GL_ALWAYS?gl-GL_NEVER+1:COMPARE_ALWAYS; }
	private static int stencilOperation(int gl){
		switch(gl){
			case 0:return 2;              // ZERO
			case 0x1E01:return 3;         // REPLACE
			case 0x150A:return 4;         // INVERT
			case 0x1E02:return 5;         // INCR
			case 0x1E03:return 6;         // DECR
			case 0x8507:return 7;         // INCR_WRAP
			case 0x8508:return 8;         // DECR_WRAP
			default:return STENCIL_KEEP;
		}
	}
	private static int factor(int gl){
		switch(gl){
			case 0:return 1;                         // ZERO
			case 1:return 2;                         // ONE
			case 0x300:return 3;case 0x301:return 4; // SRC_COLOR, ONE_MINUS_SRC_COLOR
			case 0x302:return 5;case 0x303:return 6; // SRC_ALPHA, ONE_MINUS_SRC_ALPHA
			case 0x304:return 9;case 0x305:return 10;// DST_ALPHA, ONE_MINUS_DST_ALPHA
			case 0x306:return 7;case 0x307:return 8; // DST_COLOR, ONE_MINUS_DST_COLOR
			case 0x308:return 11;                    // SRC_ALPHA_SATURATE
			case 0x8001:case 0x8003:return 12;       // CONSTANT_COLOR, CONSTANT_ALPHA (the constant made all alpha)
			case 0x8002:case 0x8004:return 13;       // ONE_MINUS_CONSTANT_COLOR / _ALPHA
			default:return FACTOR_ONE;
		}
	}
	private static int operation(int gl){
		switch(gl){
			case 0x800A:return 2;case 0x800B:return 3; // SUBTRACT, REVERSE_SUBTRACT
			case 0x8007:return 4;case 0x8008:return 5; // MIN, MAX (their factors one: WebGPU wants them so, GL ignores them)
			default:return BLEND_ADD;
		}
	}
	/** The key of the stream's fixed state for a primitive into the current target */
	private Key primitiveKey(int topology){
		int[] f=fixed;int fl=f[0];
		boolean d=cur.ds!=null,dt=d&&(fl&FX_DEPTH_TEST)!=0,st=d&&(fl&FX_STENCIL)!=0,bl=(fl&FX_BLEND)!=0;
		int cop=bl?operation(f[6]):BLEND_ADD,aop=bl?operation(f[7]):BLEND_ADD;
		boolean cf=bl&&cop<BLEND_MIN,af=bl&&aop<BLEND_MIN;
		return new Key(0,topology,d,dt?compare(f[1]):COMPARE_ALWAYS,dt&&(fl&FX_DEPTH_WRITE)!=0,
			st?compare(f[12]):COMPARE_ALWAYS,st?stencilOperation(f[16]):STENCIL_KEEP,st?stencilOperation(f[17]):STENCIL_KEEP,st?stencilOperation(f[18]):STENCIL_KEEP,
			st?f[14]&255:0xff,st?f[15]&255:0,
			bl,cop,cf?factor(f[2]):FACTOR_ONE,cf?factor(f[3]):FACTOR_ONE,aop,af?factor(f[4]):FACTOR_ONE,af?factor(f[5]):FACTOR_ONE,writeMask(fl));
	}

	private MemorySegment pipeline(Key k) throws Throwable {
		MemorySegment p=pipelines.get(k);
		if(p!=null)return p;
		try(Arena a=Arena.ofConfined()){
			MemorySegment desc=a.allocate(PIPELINE_DESC.layout);
			desc.set(ADDR,PIPELINE_DESC.o("layout"),k.kind()==2?layoutDepth:layoutMain);
			long vs=PIPELINE_DESC.o("vertex");
			desc.set(ADDR,vs+VSTATE.o("module"),module);
			if(k.kind()==0){
				Wgpu3dRenderer.setString(a,desc,vs+VSTATE.o("entry"),"vs");
				int[][] at={{VF_F32x4,0,0},{VF_F32x4,16,1},{VF_F32x3,32,2},{VF_F32x3,44,3},{VF_F32x4,56,4}};
				MemorySegment attrs=a.allocate(VATTR.layout,at.length);
				for(int i=0;i<at.length;i++){
					MemorySegment e=attrs.asSlice(i*VATTR.size(),VATTR.size());
					e.set(INT,VATTR.o("format"),at[i][0]);e.set(LONG,VATTR.o("offset"),at[i][1]);e.set(INT,VATTR.o("location"),at[i][2]);
				}
				MemorySegment vbl=a.allocate(VBL.layout);
				vbl.set(INT,VBL.o("step"),STEP_VERTEX);
				vbl.set(LONG,VBL.o("stride"),VERTEX*4L);
				vbl.set(LONG,VBL.o("count"),at.length);
				vbl.set(ADDR,VBL.o("attrs"),attrs);
				desc.set(LONG,vs+VSTATE.o("bufCount"),1);
				desc.set(ADDR,vs+VSTATE.o("bufs"),vbl);
			}else Wgpu3dRenderer.setString(a,desc,vs+VSTATE.o("entry"),"vsFull");
			long pr=PIPELINE_DESC.o("primitive");
			desc.set(INT,pr+PRIM.o("topology"),k.topology());
			desc.set(INT,pr+PRIM.o("front"),FRONT_CCW);
			desc.set(INT,pr+PRIM.o("cull"),CULL_NONE);
			if(k.depth()){
				MemorySegment ds=a.allocate(DEPTH_STENCIL.layout);
				ds.set(INT,DEPTH_STENCIL.o("format"),FORMAT_DEPTH_STENCIL);
				ds.set(INT,DEPTH_STENCIL.o("write"),k.depthWrite()?1:0);
				ds.set(INT,DEPTH_STENCIL.o("compare"),k.depthCompare());
				for(String face:new String[]{"front","back"}){
					long o=DEPTH_STENCIL.o(face);
					ds.set(INT,o+STENCIL_FACE.o("compare"),k.stencilCompare());
					ds.set(INT,o+STENCIL_FACE.o("fail"),k.stencilFail());
					ds.set(INT,o+STENCIL_FACE.o("depthFail"),k.stencilDepthFail());
					ds.set(INT,o+STENCIL_FACE.o("pass"),k.stencilPass());
				}
				ds.set(INT,DEPTH_STENCIL.o("readMask"),k.stencilRead());
				ds.set(INT,DEPTH_STENCIL.o("writeMask"),k.stencilWrite());
				desc.set(ADDR,PIPELINE_DESC.o("depthStencil"),ds);
			}
			long ms=PIPELINE_DESC.o("multisample");
			desc.set(INT,ms+MULTISAMPLE.o("count"),1);
			desc.set(INT,ms+MULTISAMPLE.o("mask"),-1);
			MemorySegment target=a.allocate(COLOR_TARGET.layout);
			target.set(INT,COLOR_TARGET.o("format"),FORMAT_RGBA8);
			target.set(LONG,COLOR_TARGET.o("writeMask"),k.writeMask());
			if(k.blend()){
				MemorySegment bs=a.allocate(INT,6); // WGPUBlendState: colour then alpha, each operation, source, destination
				int[] b={k.colorOp(),k.colorSrc(),k.colorDst(),k.alphaOp(),k.alphaSrc(),k.alphaDst()};
				for(int i=0;i<6;i++)bs.setAtIndex(INT,i,b[i]);
				target.set(ADDR,COLOR_TARGET.o("blend"),bs);
			}
			MemorySegment frag=a.allocate(FRAG.layout);
			frag.set(ADDR,FRAG.o("module"),module);
			String entry=switch(k.kind()){case 0->k.depth()?"fs":"fsNoDepth";case 1->k.depth()?"fsClear":"fsClearNoDepth";default->"fsCopyDepth";};
			Wgpu3dRenderer.setString(a,frag,FRAG.o("entry"),entry);
			frag.set(LONG,FRAG.o("targetCount"),1);
			frag.set(ADDR,FRAG.o("targets"),target);
			desc.set(ADDR,PIPELINE_DESC.o("fragment"),frag);
			p=(MemorySegment)fn("wgpuDeviceCreateRenderPipeline",r(P,P,P)).invokeExact(device,desc);
		}
		reportErrors("pipeline");
		pipelines.put(k,p);
		return p;
	}

	// ================================================================== textures

	@Override protected void upload(int id,int level,int w,int h,int[] argb){ synchronized(LOCK){ uploadLocked(id,level,w,h,argb); } }
	private void uploadLocked(int id,int level,int w,int h,int[] argb){
		try{
			Tex t=textures.get(id);
			if(t==null){
				if(level!=0||w<=0||h<=0)return;
				int mips=32-Integer.numberOfLeadingZeros(Math.max(w,h));
				t=new Tex(w,h,mips);
				t.texture=texture(w,h,mips,FORMAT_RGBA8,TU_BINDING|TU_COPY_DST);
				textures.put(id,t);
			}
			// (the levels of a chain one after the other, each half the one before: another is not sampled, as in GL)
			if(level!=t.levels||level>=t.mips||w!=Math.max(1,t.w>>level)||h!=Math.max(1,t.h>>level)||argb.length<w*h)return;
			writeLevel(t.texture,level,0,0,argb,w,0,0,w,h);
			t.levels=level+1;
		}catch(Throwable e){
			if(errorsPrinted++<8)System.err.println("[gpu] a texture did not go to the graphics card: "+e);
		}
	}
	@Override protected void deleteTexture(int id){ synchronized(LOCK){ deleteTextureLocked(id); } }
	private void deleteTextureLocked(int id){
		Tex t=textures.remove(id);
		if(t==null)return;
		try{
			for(Iterator<Map.Entry<TexKey,MemorySegment>> i=textureGroups.entrySet().iterator();i.hasNext();){
				Map.Entry<TexKey,MemorySegment> e=i.next();
				if(e.getKey().id0()==id||e.getKey().id1()==id){release("wgpuBindGroupRelease",e.getValue());i.remove();}
			}
			for(MemorySegment v:t.views)release("wgpuTextureViewRelease",v);
			release("wgpuTextureRelease",t.texture);
		}catch(Throwable e){}
	}

	// ================================================================== reading and writing targets

	private MemorySegment readback;
	private long readbackSize;

	/**
	 * A rectangle (within the target) of its colour or depth into the read-back buffer, mapped: rows bytesPerRow apart (a
	 * multiple of 256), first row first. The caller unmaps it.
	 */
	private MemorySegment copyOut(Arena a,Target t,boolean depth,int x,int y,int w,int h,int bytesPerRow) throws Throwable {
		long size=(long)bytesPerRow*h;
		if(readback==null||readbackSize<size){
			release("wgpuBufferRelease",readback);
			readbackSize=Math.max(1<<16,Long.highestOneBit(size)*2);
			readback=buffer(readbackSize,BU_MAP_READ|BU_COPY_DST);
		}
		encoder=(MemorySegment)createEncoder.invokeExact(device,NULL);
		settle(a,t);
		MemorySegment src=a.allocate(TEX_COPY.layout);
		src.set(ADDR,TEX_COPY.o("texture"),depth?t.ds:t.color);
		src.set(INT,TEX_COPY.o("origin")+ORIGIN.o("x"),x);src.set(INT,TEX_COPY.o("origin")+ORIGIN.o("y"),y);
		src.set(INT,TEX_COPY.o("aspect"),depth?ASPECT_DEPTH:ASPECT_ALL);
		MemorySegment dst=a.allocate(BUF_COPY.layout);
		dst.set(INT,BUF_COPY.o("layout")+BUF_LAYOUT.o("bytesPerRow"),bytesPerRow);
		dst.set(INT,BUF_COPY.o("layout")+BUF_LAYOUT.o("rowsPerImage"),h);
		dst.set(ADDR,BUF_COPY.o("buffer"),readback);
		copyTextureToBuffer.invokeExact(encoder,src,dst,extent(a,w,h));
		submit(a);
		// waiting: asking whether it is done every 50 µs for up to 20 ms, then blocking (as Wgpu3dRenderer waits)
		MemorySegment cb=a.allocate(CALLBACK_INFO.layout);
		cb.set(INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		cb.set(ADDR,CALLBACK_INFO.o("callback"),mapStub);
		gotCallback=false;
		MemorySegment f=(MemorySegment)mapAsync.invokeExact((SegmentAllocator)a,readback,MAP_READ,0L,size,cb);
		long until=System.nanoTime()+20_000_000L;
		while(!gotCallback&&System.nanoTime()<until){
			int ignored=(int)poll.invokeExact(device,0,NULL);
			processEvents.invokeExact(instance);
			if(!gotCallback)LockSupport.parkNanos(50_000L);
		}
		for(int k=0;k<10000&&!gotCallback;k++){
			int ignored=(int)poll.invokeExact(device,1,NULL);
			processEvents.invokeExact(instance);
		}
		if(!gotCallback||gotStatus!=STATUS_SUCCESS)throw new IllegalStateException("reading back failed: "+gotMessage);
		return ((MemorySegment)mappedRange.invokeExact(readback,0L,size)).reinterpret(size);
	}

	@Override protected int[] read(int target,int x,int y,int w,int h,boolean flip){ synchronized(LOCK){ return readLocked(target,x,y,w,h,flip); } }
	private int[] readLocked(int target,int x,int y,int w,int h,boolean flip){
		int[] out=new int[Math.max(0,w*h)];
		Target t=targets.get(target);
		if(t==null||w<=0||h<=0)return out;
		int x0=Math.max(0,x),y0=Math.max(0,y),x1=Math.min(t.w,x+w),y1=Math.min(t.h,y+h);
		if(x1<=x0||y1<=y0)return out;
		int cw=x1-x0,ch=y1-y0,row=(cw*4+255)&~255;
		try(Arena a=Arena.ofConfined()){
			MemorySegment m=copyOut(a,t,false,x0,y0,cw,ch,row);
			// B G R A bytes are the ARGB ints (little-endian)
			for(int j=0;j<ch;j++){
				int r=y0-y+j;
				MemorySegment.copy(m,INT,(long)j*row,out,(flip?h-1-r:r)*w+(x0-x),cw);
			}
			unmap.invokeExact(readback);
		}catch(Throwable e){
			if(errorsPrinted++<8)System.err.println("[gpu] reading the picture back failed: "+e);
		}
		reportErrors("reading back");
		return out;
	}
	@Override protected float[] readDepth(int target,int x,int y,int w,int h){ synchronized(LOCK){ return readDepthLocked(target,x,y,w,h); } }
	private float[] readDepthLocked(int target,int x,int y,int w,int h){
		float[] out=new float[Math.max(0,w*h)];
		Target t=targets.get(target);
		if(t==null||t.ds==null||w<=0||h<=0)return out;
		int x0=Math.max(0,x),y0=Math.max(0,y),x1=Math.min(t.w,x+w),y1=Math.min(t.h,y+h);
		if(x1<=x0||y1<=y0)return out;
		int cw=x1-x0,ch=y1-y0,row=(cw*4+255)&~255;
		try(Arena a=Arena.ofConfined()){
			MemorySegment m=copyOut(a,t,true,x0,y0,cw,ch,row);
			for(int j=0;j<ch;j++)MemorySegment.copy(m,FLOAT,(long)j*row,out,(y0-y+j)*w+(x0-x),cw);
			unmap.invokeExact(readback);
		}catch(Throwable e){
			if(errorsPrinted++<8)System.err.println("[gpu] reading the depth back failed: "+e);
		}
		reportErrors("reading back");
		return out;
	}
	@Override protected byte[] readBytes(int target,int w,int h,int rowBytes,boolean flip,boolean opaque){ synchronized(LOCK){ return readBytesLocked(target,w,h,rowBytes,flip,opaque); } }
	private byte[] readBytesLocked(int target,int w,int h,int rowBytes,boolean flip,boolean opaque){
		byte[] out=new byte[Math.max(0,rowBytes*h)];
		Target t=targets.get(target);
		if(t==null||w<=0||h<=0||rowBytes<w*4||rowBytes%4!=0)return out;
		int[] px=readLocked(target,0,0,w,h,flip);
		for(int j=0;j<h;j++){
			int o=j*rowBytes,p=j*w;
			for(int i=0;i<w;i++,o+=4){
				int c=px[p+i];
				out[o]=(byte)(opaque?0xff:c>>>24);out[o+1]=(byte)(c>>16);out[o+2]=(byte)(c>>8);out[o+3]=(byte)c;
			}
		}
		return out;
	}
	@Override protected void write(int target,int x,int y,int w,int h,int[] argb,boolean flip){ synchronized(LOCK){ writeLocked(target,x,y,w,h,argb,flip); } }
	private void writeLocked(int target,int x,int y,int w,int h,int[] argb,boolean flip){
		Target t=targets.get(target);
		if(t==null||w<=0||h<=0||argb.length<w*h)return;
		int x0=Math.max(0,x),y0=Math.max(0,y),x1=Math.min(t.w,x+w),y1=Math.min(t.h,y+h);
		if(x1<=x0||y1<=y0)return;
		try(Arena a=Arena.ofConfined()){
			if(t.pending()){encoder=(MemorySegment)createEncoder.invokeExact(device,NULL);settle(a,t);submit(a);}
			int cw=x1-x0,ch=y1-y0;
			int[] rows=new int[cw*ch];
			for(int j=0;j<ch;j++){int r=y0-y+j;System.arraycopy(argb,(flip?h-1-r:r)*w+(x0-x),rows,j*cw,cw);}
			writeLevel(t.color,0,x0,y0,rows,cw,0,0,cw,ch);
		}catch(Throwable e){
			if(errorsPrinted++<8)System.err.println("[gpu] writing the picture failed: "+e);
		}
		reportErrors("writing");
	}
	@Override protected int generation(){ return 1; }
	@Override protected void dispose(){
		synchronized(LOCK){
			try{
				for(Target t:targets.values())releaseTarget(t);
				targets.clear();cur=null;
				for(MemorySegment g:textureGroups.values())release("wgpuBindGroupRelease",g);
				textureGroups.clear();
				for(Tex t:textures.values()){for(MemorySegment v:t.views)release("wgpuTextureViewRelease",v);release("wgpuTextureRelease",t.texture);}
				textures.clear();
				release("wgpuBindGroupRelease",uniformGroup);release("wgpuBufferRelease",uniformBuffer);
				release("wgpuBufferRelease",vertexBuffer);release("wgpuBufferRelease",readback);
				uniformGroup=uniformBuffer=vertexBuffer=readback=null;
			}catch(Throwable e){}
		}
	}
}
