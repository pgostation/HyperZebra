import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.StructLayout;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The 3D renderer on the graphics card (3D-BASIC-SPEC-ja.md §9): wgpu-native (native/wgpu, MIT/Apache-2.0) through the
 * Foreign Function API - Vulkan on Windows and Linux, Metal on the Mac. Compiled by build.sh with --release 22 and found by
 * {@link Renderer3D#openGpu} by reflection; Java 17 runs without it.
 * <p>
 * It draws offscreen into an RGBA8 texture (4x multisampled when the scene asks for antialiasing) and reads the pixels back:
 * the card composites them with its 2D parts. The shading is {@link Shading3DWgsl}, the same as the software renderer's.
 * <p>
 * One device for the process (made at the first {@link #open}); each renderer keeps its meshes' buffers, its textures and
 * their bind groups by identity and version, and releases them in {@link #close}.
 */
public final class Wgpu3dRenderer implements Renderer3D {
	// ================================================================== webgpu.h values (v29)
	private static final int STYPE_WGSL=0x2,STYPE_INSTANCE_EXTRAS=0x30004;
	private static final int CALLBACK_ALLOW_PROCESS_EVENTS=2,CALLBACK_ALLOW_SPONTANEOUS=3;
	private static final int STATUS_SUCCESS=1;
	private static final int POWER_HIGH=2,FEATURE_LEVEL_CORE=2;
	private static final int BACKEND_VULKAN=6,BACKEND_METAL=5;
	private static final long INSTANCE_BACKEND_VULKAN=1,INSTANCE_BACKEND_METAL=1<<2,INSTANCE_FLAG_DEFAULT=1<<24;
	private static final int FORMAT_RGBA8=0x16,FORMAT_BGRA8=0x1B,FORMAT_DEPTH32=0x30;
	/** The colour target: BGRA bytes are Java's ARGB ints as they are (little-endian), read back with no swizzle */
	private static final int FORMAT_TARGET=FORMAT_BGRA8;
	private static final int DIM_2D=2,VIEWDIM_2D=2,ASPECT_ALL=1;
	private static final int LOAD_CLEAR=2,STORE_STORE=1,STORE_DISCARD=2;
	private static final int TOPOLOGY_TRIANGLES=4,FRONT_CCW=1,FRONT_CW=2,CULL_NONE=1,CULL_BACK=3;
	private static final int OPT_TRUE=1,COMPARE_LESS=2,STENCIL_KEEP=1;
	private static final int STEP_VERTEX=1,STEP_INSTANCE=2,VF_F32x2=0x1D,VF_F32x3=0x1E,VF_F32x4=0x1F,VF_U32=0x20;
	private static final int BUF_UNIFORM=2,SAMPLER_FILTERING=2,SAMPLE_FLOAT=2,SAMPLER_COMPARISON=4,SAMPLE_DEPTH=4,COMPARE_LESS_EQUAL=4;
	private static final int ADDR_CLAMP=1,ADDR_REPEAT=2,FILTER_NEAREST=1,FILTER_LINEAR=2,MIP_NEAREST=1;
	private static final int INDEX_U32=2;
	private static final long BU_MAP_READ=0x1,BU_COPY_SRC=0x4,BU_COPY_DST=0x8,BU_INDEX=0x10,BU_VERTEX=0x20,BU_UNIFORM=0x40;
	private static final long TU_COPY_SRC=0x1,TU_COPY_DST=0x2,TU_BINDING=0x4,TU_ATTACHMENT=0x10;
	private static final long STAGE_VERTEX=1,STAGE_FRAGMENT=2,WRITE_ALL=0xF,MAP_READ=1;
	private static final long STRLEN=-1L,WHOLE_SIZE=-1L;
	private static final int UNDEFINED_U32=-1;
	/** Dynamic uniform offsets step by this (WebGPU's minUniformBufferOffsetAlignment default) */
	private static final int DRAW_STRIDE=Shading3DWgsl.DRAW_STRIDE;

	// ================================================================== struct layouts

	private static final MemoryLayout P=ValueLayout.ADDRESS,U32=ValueLayout.JAVA_INT,U64=ValueLayout.JAVA_LONG,SZ=ValueLayout.JAVA_LONG,
		F32=ValueLayout.JAVA_FLOAT,F64=ValueLayout.JAVA_DOUBLE,U16=ValueLayout.JAVA_SHORT;

	/** A C struct: fields with names, padded as C pads them; offsets by name */
	private static final class S {
		final StructLayout layout;
		final Map<String,Long> off=new HashMap<>();
		S(Object... fields){
			List<MemoryLayout> parts=new ArrayList<>();
			long at=0,maxAlign=1;
			for(int i=0;i<fields.length;i+=2){
				String name=(String)fields[i];
				MemoryLayout l=fields[i+1] instanceof S s?s.layout:(MemoryLayout)fields[i+1];
				long a=l.byteAlignment();
				maxAlign=Math.max(maxAlign,a);
				if(at%a!=0){ long pad=a-at%a; parts.add(MemoryLayout.paddingLayout(pad)); at+=pad; }
				off.put(name,at);
				parts.add(l.withName(name));
				at+=l.byteSize();
			}
			if(at%maxAlign!=0)parts.add(MemoryLayout.paddingLayout(maxAlign-at%maxAlign));
			layout=MemoryLayout.structLayout(parts.toArray(MemoryLayout[]::new));
		}
		long o(String name){ Long v=off.get(name); if(v==null)throw new IllegalArgumentException(name); return v; }
		long size(){ return layout.byteSize(); }
	}

	private static final S STR=new S("data",P,"length",SZ);
	private static final S CHAINED=new S("next",P,"sType",U32);
	private static final S INSTANCE_DESC=new S("next",P,"featureCount",SZ,"features",P,"limits",P);
	private static final S INSTANCE_EXTRAS=new S("chain",CHAINED,"backends",U64,"flags",U64,"dx12",U32,"gles",U32,"glFence",U32,
		"dxcPath",STR,"dxcMax",U32,"dx12Present",U32,"budget1",P,"budget2",P,"displayType",U32,"display0",P,"display1",U64);
	private static final S ADAPTER_OPTS=new S("next",P,"featureLevel",U32,"power",U32,"fallback",U32,"backend",U32,"surface",P);
	private static final S CALLBACK_INFO=new S("next",P,"mode",U32,"callback",P,"user1",P,"user2",P);
	private static final S ERROR_INFO=new S("next",P,"callback",P,"user1",P,"user2",P);
	private static final S QUEUE_DESC=new S("next",P,"label",STR);
	private static final S DEVICE_DESC=new S("next",P,"label",STR,"featureCount",SZ,"features",P,"limits",P,"queue",QUEUE_DESC,
		"lost",CALLBACK_INFO,"error",ERROR_INFO);
	private static final S BUFFER_DESC=new S("next",P,"label",STR,"usage",U64,"size",U64,"mapped",U32);
	private static final S EXTENT=new S("w",U32,"h",U32,"d",U32);
	private static final S TEX_DESC=new S("next",P,"label",STR,"usage",U64,"dimension",U32,"size",EXTENT,"format",U32,"mips",U32,
		"samples",U32,"viewFormatCount",SZ,"viewFormats",P);
	private static final S VIEW_DESC=new S("next",P,"label",STR,"format",U32,"dimension",U32,"baseMip",U32,"mips",U32,"baseLayer",U32,
		"layers",U32,"aspect",U32,"usage",U64);
	private static final S SAMPLER_DESC=new S("next",P,"label",STR,"u",U32,"v",U32,"w",U32,"mag",U32,"min",U32,"mip",U32,
		"lodMin",F32,"lodMax",F32,"compare",U32,"aniso",U16);
	private static final S SHADER_DESC=new S("next",P,"label",STR);
	private static final S WGSL=new S("chain",CHAINED,"code",STR);
	private static final S BUF_BIND=new S("next",P,"type",U32,"dynamic",U32,"minSize",U64);
	private static final S SAMP_BIND=new S("next",P,"type",U32);
	private static final S TEX_BIND=new S("next",P,"sampleType",U32,"viewDim",U32,"multisampled",U32);
	private static final S STORE_BIND=new S("next",P,"access",U32,"format",U32,"viewDim",U32);
	private static final S BGL_ENTRY=new S("next",P,"binding",U32,"visibility",U64,"arraySize",U32,"buffer",BUF_BIND,"sampler",SAMP_BIND,
		"texture",TEX_BIND,"storage",STORE_BIND);
	private static final S BGL_DESC=new S("next",P,"label",STR,"count",SZ,"entries",P);
	private static final S PL_DESC=new S("next",P,"label",STR,"count",SZ,"layouts",P,"immediate",U32);
	private static final S VATTR=new S("next",P,"format",U32,"offset",U64,"location",U32);
	private static final S VBL=new S("next",P,"step",U32,"stride",U64,"count",SZ,"attrs",P);
	private static final S VSTATE=new S("next",P,"module",P,"entry",STR,"constCount",SZ,"consts",P,"bufCount",SZ,"bufs",P);
	private static final S PRIM=new S("next",P,"topology",U32,"stripIndex",U32,"front",U32,"cull",U32,"unclipped",U32);
	private static final S STENCIL_FACE=new S("compare",U32,"fail",U32,"depthFail",U32,"pass",U32);
	private static final S DEPTH_STENCIL=new S("next",P,"format",U32,"write",U32,"compare",U32,"front",STENCIL_FACE,"back",STENCIL_FACE,
		"readMask",U32,"writeMask",U32,"bias",U32,"slope",F32,"clamp",F32);
	private static final S MULTISAMPLE=new S("next",P,"count",U32,"mask",U32,"alphaToCoverage",U32);
	private static final S COLOR_TARGET=new S("next",P,"format",U32,"blend",P,"writeMask",U64);
	private static final S FRAG=new S("next",P,"module",P,"entry",STR,"constCount",SZ,"consts",P,"targetCount",SZ,"targets",P);
	private static final S PIPELINE_DESC=new S("next",P,"label",STR,"layout",P,"vertex",VSTATE,"primitive",PRIM,"depthStencil",P,
		"multisample",MULTISAMPLE,"fragment",P);
	private static final S BG_ENTRY=new S("next",P,"binding",U32,"buffer",P,"offset",U64,"size",U64,"sampler",P,"view",P);
	private static final S BG_DESC=new S("next",P,"label",STR,"layout",P,"count",SZ,"entries",P);
	private static final S LABEL_DESC=new S("next",P,"label",STR);
	private static final S COLOR=new S("r",F64,"g",F64,"b",F64,"a",F64);
	private static final S COLOR_ATT=new S("next",P,"view",P,"depthSlice",U32,"resolve",P,"load",U32,"store",U32,"clear",COLOR);
	private static final S DEPTH_ATT=new S("next",P,"view",P,"depthLoad",U32,"depthStore",U32,"depthClear",F32,"depthReadOnly",U32,
		"stencilLoad",U32,"stencilStore",U32,"stencilClear",U32,"stencilReadOnly",U32);
	private static final S PASS_DESC=new S("next",P,"label",STR,"colorCount",SZ,"colors",P,"depth",P,"occlusion",P,"timestamps",P);
	private static final S ORIGIN=new S("x",U32,"y",U32,"z",U32);
	private static final S TEX_COPY=new S("texture",P,"mip",U32,"origin",ORIGIN,"aspect",U32);
	private static final S BUF_LAYOUT=new S("offset",U64,"bytesPerRow",U32,"rowsPerImage",U32);
	private static final S BUF_COPY=new S("layout",BUF_LAYOUT,"buffer",P);
	private static final S FUTURE=new S("id",U64);

	// ================================================================== the library

	private static final Linker LINKER=Linker.nativeLinker();
	private static SymbolLookup lib;
	private static final Map<String,MethodHandle> FUNCTIONS=new HashMap<>();
	private static volatile String lastError;

	/** Why the last {@link #open} gave null */
	public static String lastError(){ return lastError; }

	private static MethodHandle fn(String name,FunctionDescriptor d){
		return FUNCTIONS.computeIfAbsent(name,n->LINKER.downcallHandle(lib.find(n).orElseThrow(()->new IllegalStateException("wgpu has no "+n)),d));
	}
	private static FunctionDescriptor v(MemoryLayout... args){ return FunctionDescriptor.ofVoid(args); }
	private static FunctionDescriptor r(MemoryLayout ret,MemoryLayout... args){ return FunctionDescriptor.of(ret,args); }

	/**
	 * The library file for this machine: -Dhz.wgpu.path, beside the jar (wgpu/&lt;platform&gt;/: the release packages, the jar
	 * ZIP with all four; or wgpu/ itself), or native/wgpu/&lt;platform&gt;/lib of the source tree
	 */
	static Path findLibrary(){
		String os=System.getProperty("os.name","").toLowerCase(),arch=System.getProperty("os.arch","").toLowerCase();
		boolean arm=arch.contains("aarch64")||arch.contains("arm64");
		String file,platform;
		if(os.contains("mac")){ file="libwgpu_native.dylib"; platform=arm?"wgpu-macos-aarch64":"wgpu-macos-x86_64"; }
		else if(os.contains("win")){ file="wgpu_native.dll"; platform="wgpu-windows-x86_64-msvc"; }
		else{ file="libwgpu_native.so"; platform=arm?"wgpu-linux-aarch64":"wgpu-linux-x86_64"; }
		List<Path> places=new ArrayList<>();
		String given=System.getProperty("hz.wgpu.path");
		if(given!=null&&!given.isEmpty()){ Path g=Path.of(given); places.add(Files.isDirectory(g)?g.resolve(file):g); }
		try{
			Path jar=Path.of(Wgpu3dRenderer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			Path dir=Files.isDirectory(jar)?jar:jar.getParent();
			if(dir!=null){
				places.add(dir.resolve("wgpu").resolve(platform).resolve(file));
				places.add(dir.resolve("wgpu").resolve(file));
				places.add(dir.resolve(file));
				// build/HyperZebra.jar or build/classes → native/wgpu/<platform>/lib
				for(Path up=dir;up!=null;up=up.getParent()){
					Path n=up.resolve("native").resolve("wgpu").resolve(platform).resolve("lib").resolve(file);
					if(Files.exists(n)){ places.add(n); break; }
				}
			}
		}catch(Exception e){}
		places.add(Path.of(System.getProperty("user.dir"),"native","wgpu",platform,"lib",file));
		for(Path p:places)if(Files.isRegularFile(p))return p;
		return null;
	}

	// ================================================================== the device (one per process)

	private static final class Device {
		final Arena arena=Arena.global();
		MemorySegment instance,adapter,device,queue;
		MemorySegment shader,bglFrame,bglDraw,bglTex,pipelineLayout;
		/** The shadow pass: the frame uniform alone (the map is its target), the draws; its pipeline */
		MemorySegment bglShadowFrame,shadowLayout,shadowPipeline;
		final Map<Integer,MemorySegment> pipelines=new HashMap<>();
		/** The stack shaders the shader module holds (SHADER-SPEC-ja.md H2): it is made again when a scene needs others */
		final ShaderSet3D shaderSet=new ShaderSet3D();
		String backendName;
		/** Validation and other errors the device reported (cleared by each render) */
		final StringBuilder errors=new StringBuilder();
	}
	private static Device dev;

	/** A new renderer, or null (see {@link #lastError}) */
	public static synchronized Renderer3D open(){
		try{
			if(dev==null)dev=makeDevice();
			lastError=null;
			return new Wgpu3dRenderer(dev);
		}catch(Throwable t){
			dev=null; // a device half made is not used again (the next open tries afresh)
			lastError=t.getMessage()!=null?t.getMessage():t.toString();
			return null;
		}
	}

	// callback results (the callbacks run on this thread, inside the call or while processing events)
	private static MemorySegment gotAdapter,gotDevice;
	private static int gotStatus;
	private static String gotMessage;
	private static boolean gotCallback;

	private static String string(MemorySegment view){
		MemorySegment data=view.get(ValueLayout.ADDRESS,STR.o("data"));
		long len=view.get(ValueLayout.JAVA_LONG,STR.o("length"));
		if(data.equals(MemorySegment.NULL))return "";
		if(len==STRLEN)return data.reinterpret(Integer.MAX_VALUE).getString(0);
		return new String(data.reinterpret(len).toArray(ValueLayout.JAVA_BYTE),java.nio.charset.StandardCharsets.UTF_8);
	}
	@SuppressWarnings("unused") private static void onAdapter(int status,MemorySegment adapter,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotAdapter=adapter; gotMessage=string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onDevice(int status,MemorySegment device,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotDevice=device; gotMessage=string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onMap(int status,MemorySegment message,MemorySegment u1,MemorySegment u2){
		gotStatus=status; gotMessage=string(message); gotCallback=true;
	}
	@SuppressWarnings("unused") private static void onError(MemorySegment device,int type,MemorySegment message,MemorySegment u1,MemorySegment u2){
		Device d=dev;
		String m=string(message);
		if(d!=null){ synchronized(d.errors){ if(d.errors.length()<4000)d.errors.append(m).append('\n'); } }
		else System.err.println("wgpu: "+m);
	}

	private static MemorySegment upcall(String name,FunctionDescriptor d){
		try{
			MethodType t=d.toMethodType();
			MethodHandle h=MethodHandles.lookup().findStatic(Wgpu3dRenderer.class,name,t);
			return LINKER.upcallStub(h,d,Arena.global());
		}catch(ReflectiveOperationException e){ throw new IllegalStateException(e); }
	}

	private static void processEvents(MemorySegment instance) throws Throwable {
		fn("wgpuInstanceProcessEvents",v(P)).invokeExact(instance);
	}

	private static Device makeDevice() throws Throwable {
		Path file=findLibrary();
		if(file==null)throw new IllegalStateException(International.t("the wgpu library is missing"));
		lib=SymbolLookup.libraryLookup(file,Arena.global());
		Device d=new Device();
		Arena a=d.arena;
		boolean mac=System.getProperty("os.name","").toLowerCase().contains("mac");
		// instance: Vulkan on Windows and Linux, Metal on the Mac (3D-BASIC-SPEC-ja.md D1)
		MemorySegment extras=a.allocate(INSTANCE_EXTRAS.layout);
		extras.set(ValueLayout.JAVA_INT,INSTANCE_EXTRAS.o("chain")+CHAINED.o("sType"),STYPE_INSTANCE_EXTRAS);
		extras.set(ValueLayout.JAVA_LONG,INSTANCE_EXTRAS.o("backends"),mac?INSTANCE_BACKEND_METAL:INSTANCE_BACKEND_VULKAN);
		extras.set(ValueLayout.JAVA_LONG,INSTANCE_EXTRAS.o("flags"),INSTANCE_FLAG_DEFAULT);
		MemorySegment idesc=a.allocate(INSTANCE_DESC.layout);
		idesc.set(ValueLayout.ADDRESS,INSTANCE_DESC.o("next"),extras);
		d.instance=(MemorySegment)fn("wgpuCreateInstance",r(P,P)).invokeExact(idesc);
		if(d.instance.equals(MemorySegment.NULL))throw new IllegalStateException("wgpuCreateInstance failed");

		// adapter
		MemorySegment opts=a.allocate(ADAPTER_OPTS.layout);
		opts.set(ValueLayout.JAVA_INT,ADAPTER_OPTS.o("featureLevel"),FEATURE_LEVEL_CORE);
		opts.set(ValueLayout.JAVA_INT,ADAPTER_OPTS.o("power"),POWER_HIGH);
		opts.set(ValueLayout.JAVA_INT,ADAPTER_OPTS.o("backend"),mac?BACKEND_METAL:BACKEND_VULKAN);
		MemorySegment cb=a.allocate(CALLBACK_INFO.layout);
		cb.set(ValueLayout.JAVA_INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		cb.set(ValueLayout.ADDRESS,CALLBACK_INFO.o("callback"),upcall("onAdapter",v(U32,P,STR.layout,P,P)));
		gotCallback=false; gotAdapter=MemorySegment.NULL;
		MemorySegment f=(MemorySegment)fn("wgpuInstanceRequestAdapter",r(FUTURE.layout,P,P,CALLBACK_INFO.layout))
			.invokeExact((java.lang.foreign.SegmentAllocator)a,d.instance,opts,cb);
		for(int i=0;i<1000&&!gotCallback;i++){ processEvents(d.instance); if(!gotCallback)Thread.sleep(1); }
		if(gotStatus!=STATUS_SUCCESS||gotAdapter.equals(MemorySegment.NULL))
			throw new IllegalStateException((mac?"Metal":"Vulkan")+": "+(gotMessage!=null&&!gotMessage.isEmpty()?gotMessage:"no graphics adapter"));
		d.adapter=gotAdapter;
		d.backendName=mac?"wgpu-metal":"wgpu-vulkan";

		// device
		MemorySegment ddesc=a.allocate(DEVICE_DESC.layout);
		setString(a,ddesc,DEVICE_DESC.o("label"),"HyperZebra 3D");
		long lost=DEVICE_DESC.o("lost");
		ddesc.set(ValueLayout.JAVA_INT,lost+CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_SPONTANEOUS);
		long err=DEVICE_DESC.o("error");
		ddesc.set(ValueLayout.ADDRESS,err+ERROR_INFO.o("callback"),upcall("onError",v(P,U32,STR.layout,P,P)));
		MemorySegment dcb=a.allocate(CALLBACK_INFO.layout);
		dcb.set(ValueLayout.JAVA_INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		dcb.set(ValueLayout.ADDRESS,CALLBACK_INFO.o("callback"),upcall("onDevice",v(U32,P,STR.layout,P,P)));
		gotCallback=false; gotDevice=MemorySegment.NULL;
		f=(MemorySegment)fn("wgpuAdapterRequestDevice",r(FUTURE.layout,P,P,CALLBACK_INFO.layout))
			.invokeExact((java.lang.foreign.SegmentAllocator)a,d.adapter,ddesc,dcb);
		for(int i=0;i<1000&&!gotCallback;i++){ processEvents(d.instance); if(!gotCallback)Thread.sleep(1); }
		if(gotStatus!=STATUS_SUCCESS||gotDevice.equals(MemorySegment.NULL))
			throw new IllegalStateException("device: "+gotMessage);
		d.device=gotDevice;
		d.queue=(MemorySegment)fn("wgpuDeviceGetQueue",r(P,P)).invokeExact(d.device);
		dev=d; // the error callback reports into it from now on
		makeShaderAndLayouts(d);
		checkErrors(d,"setting up");
		return d;
	}

	private static void setString(Arena a,MemorySegment s,long offset,String text){
		MemorySegment t=a.allocateFrom(text);
		s.set(ValueLayout.ADDRESS,offset+STR.o("data"),t);
		s.set(ValueLayout.JAVA_LONG,offset+STR.o("length"),t.byteSize()-1);
	}

	private static void checkErrors(Device d,String what){
		synchronized(d.errors){
			if(d.errors.length()>0){
				String e=d.errors.toString().trim();
				d.errors.setLength(0);
				throw new IllegalStateException("wgpu ("+what+"): "+e);
			}
		}
	}

	private static void makeShaderAndLayouts(Device d) throws Throwable {
		Arena a=d.arena;
		MemorySegment src=a.allocate(WGSL.layout);
		src.set(ValueLayout.JAVA_INT,WGSL.o("chain")+CHAINED.o("sType"),STYPE_WGSL);
		setString(a,src,WGSL.o("code"),Shading3DWgsl.SOURCE);
		MemorySegment sdesc=a.allocate(SHADER_DESC.layout);
		sdesc.set(ValueLayout.ADDRESS,SHADER_DESC.o("next"),src);
		setString(a,sdesc,SHADER_DESC.o("label"),"HyperZebra shading 1");
		d.shader=(MemorySegment)fn("wgpuDeviceCreateShaderModule",r(P,P,P)).invokeExact(d.device,sdesc);
		checkErrors(d,"shader");
		d.shaderSet.reset();

		d.bglFrame=bindGroupLayout(d,new int[][]{{0,0},{1,3},{2,4}},Shading3DWgsl.FRAME_VEC4S*16,false);
		d.bglShadowFrame=bindGroupLayout(d,new int[][]{{0,0}},Shading3DWgsl.FRAME_VEC4S*16,false);
		d.bglDraw=bindGroupLayout(d,new int[][]{{0,0}},Shading3DWgsl.DRAW_VEC4S*16,true);
		int[][] tex=new int[10][];
		for(int i=0;i<5;i++)tex[i]=new int[]{i,1};
		for(int i=5;i<10;i++)tex[i]=new int[]{i,2};
		d.bglTex=bindGroupLayout(d,tex,0,false);
		MemorySegment layouts=a.allocate(P,3);
		layouts.setAtIndex(ValueLayout.ADDRESS,0,d.bglFrame);
		layouts.setAtIndex(ValueLayout.ADDRESS,1,d.bglDraw);
		layouts.setAtIndex(ValueLayout.ADDRESS,2,d.bglTex);
		MemorySegment pl=a.allocate(PL_DESC.layout);
		pl.set(ValueLayout.JAVA_LONG,PL_DESC.o("count"),3);
		pl.set(ValueLayout.ADDRESS,PL_DESC.o("layouts"),layouts);
		d.pipelineLayout=(MemorySegment)fn("wgpuDeviceCreatePipelineLayout",r(P,P,P)).invokeExact(d.device,pl);
		MemorySegment sl=a.allocate(P,2);
		sl.setAtIndex(ValueLayout.ADDRESS,0,d.bglShadowFrame);
		sl.setAtIndex(ValueLayout.ADDRESS,1,d.bglDraw);
		MemorySegment spl=a.allocate(PL_DESC.layout);
		spl.set(ValueLayout.JAVA_LONG,PL_DESC.o("count"),2);
		spl.set(ValueLayout.ADDRESS,PL_DESC.o("layouts"),sl);
		d.shadowLayout=(MemorySegment)fn("wgpuDeviceCreatePipelineLayout",r(P,P,P)).invokeExact(d.device,spl);
	}

	/**
	 * The shader module made again with the stack shaders the scene draws (ShaderSet3D), the pipelines made from the old one
	 * let go (made again as they are needed). Code that does not compile (a graph read from a file wrongly) leaves only the
	 * built-in shaders in: those of the stack draw as the standard one meanwhile.
	 */
	private static void shadersFor(Device d,Render3DScene scene) throws Throwable {
		if(!d.shaderSet.update(scene))return;
		MemorySegment module=shaderModule(d,Shading3DWgsl.source(d.shaderSet.graphs()));
		if(module==null){
			System.err.println("wgpu: the stack's shaders do not compile; drawn as standard meanwhile");
			module=shaderModule(d,Shading3DWgsl.SOURCE);
			if(module==null)return;
		}
		for(MemorySegment p:d.pipelines.values())release("wgpuRenderPipelineRelease",p);
		d.pipelines.clear();
		release("wgpuRenderPipelineRelease",d.shadowPipeline);
		d.shadowPipeline=null;
		release("wgpuShaderModuleRelease",d.shader);
		d.shader=module;
	}
	/** A shader module of that WGSL (null, the error printed, when it does not compile) */
	private static MemorySegment shaderModule(Device d,String wgsl) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment src=a.allocate(WGSL.layout);
			src.set(ValueLayout.JAVA_INT,WGSL.o("chain")+CHAINED.o("sType"),STYPE_WGSL);
			setString(a,src,WGSL.o("code"),wgsl);
			MemorySegment sdesc=a.allocate(SHADER_DESC.layout);
			sdesc.set(ValueLayout.ADDRESS,SHADER_DESC.o("next"),src);
			setString(a,sdesc,SHADER_DESC.o("label"),"HyperZebra shading 1");
			MemorySegment m=(MemorySegment)fn("wgpuDeviceCreateShaderModule",r(P,P,P)).invokeExact(d.device,sdesc);
			try{ checkErrors(d,"shader"); }
			catch(IllegalStateException e){ System.err.println(e.getMessage()); release("wgpuShaderModuleRelease",m); return null; }
			return m;
		}
	}

	/** entries: {binding, kind} kind 0 uniform buffer, 1 float texture, 2 filtering sampler, 3 depth texture, 4 comparison sampler */
	private static MemorySegment bindGroupLayout(Device d,int[][] entries,long uniformSize,boolean dynamic) throws Throwable {
		Arena a=d.arena;
		MemorySegment es=a.allocate(BGL_ENTRY.layout,entries.length);
		for(int i=0;i<entries.length;i++){
			MemorySegment e=es.asSlice(i*BGL_ENTRY.size(),BGL_ENTRY.size());
			e.set(ValueLayout.JAVA_INT,BGL_ENTRY.o("binding"),entries[i][0]);
			e.set(ValueLayout.JAVA_LONG,BGL_ENTRY.o("visibility"),STAGE_VERTEX|STAGE_FRAGMENT);
			switch(entries[i][1]){
				case 0->{
					long b=BGL_ENTRY.o("buffer");
					e.set(ValueLayout.JAVA_INT,b+BUF_BIND.o("type"),BUF_UNIFORM);
					e.set(ValueLayout.JAVA_INT,b+BUF_BIND.o("dynamic"),dynamic?1:0);
					e.set(ValueLayout.JAVA_LONG,b+BUF_BIND.o("minSize"),uniformSize);
				}
				case 1->{
					long t=BGL_ENTRY.o("texture");
					e.set(ValueLayout.JAVA_INT,t+TEX_BIND.o("sampleType"),SAMPLE_FLOAT);
					e.set(ValueLayout.JAVA_INT,t+TEX_BIND.o("viewDim"),VIEWDIM_2D);
				}
				case 3->{
					long t=BGL_ENTRY.o("texture");
					e.set(ValueLayout.JAVA_INT,t+TEX_BIND.o("sampleType"),SAMPLE_DEPTH);
					e.set(ValueLayout.JAVA_INT,t+TEX_BIND.o("viewDim"),VIEWDIM_2D);
				}
				case 4->e.set(ValueLayout.JAVA_INT,BGL_ENTRY.o("sampler")+SAMP_BIND.o("type"),SAMPLER_COMPARISON);
				default->e.set(ValueLayout.JAVA_INT,BGL_ENTRY.o("sampler")+SAMP_BIND.o("type"),SAMPLER_FILTERING);
			}
		}
		MemorySegment desc=a.allocate(BGL_DESC.layout);
		desc.set(ValueLayout.JAVA_LONG,BGL_DESC.o("count"),entries.length);
		desc.set(ValueLayout.ADDRESS,BGL_DESC.o("entries"),es);
		return (MemorySegment)fn("wgpuDeviceCreateBindGroupLayout",r(P,P,P)).invokeExact(d.device,desc);
	}

	/** The shadow map's pipeline: vsShadow, depth only, both sides */
	private static MemorySegment shadowPipeline(Device d) throws Throwable {
		if(d.shadowPipeline!=null)return d.shadowPipeline;
		Arena a=d.arena;
		MemorySegment attrs=a.allocate(VATTR.layout,1);
		attrs.set(ValueLayout.JAVA_INT,VATTR.o("format"),VF_F32x3);
		attrs.set(ValueLayout.JAVA_INT,VATTR.o("location"),0);
		MemorySegment vbl=a.allocate(VBL.layout);
		vbl.set(ValueLayout.JAVA_INT,VBL.o("step"),STEP_VERTEX);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("stride"),Shading3DWgsl.VERTEX_FLOATS*4L);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("count"),1);
		vbl.set(ValueLayout.ADDRESS,VBL.o("attrs"),attrs);
		MemorySegment ds=a.allocate(DEPTH_STENCIL.layout);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("format"),FORMAT_DEPTH32);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("write"),OPT_TRUE);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("compare"),COMPARE_LESS);
		for(String face:new String[]{"front","back"}){
			long o=DEPTH_STENCIL.o(face);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("compare"),8);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("fail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("depthFail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("pass"),STENCIL_KEEP);
		}
		MemorySegment desc=a.allocate(PIPELINE_DESC.layout);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("layout"),d.shadowLayout);
		long vs=PIPELINE_DESC.o("vertex");
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("module"),d.shader);
		setString(a,desc,vs+VSTATE.o("entry"),"vsShadow");
		desc.set(ValueLayout.JAVA_LONG,vs+VSTATE.o("bufCount"),1);
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("bufs"),vbl);
		long pr=PIPELINE_DESC.o("primitive");
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("topology"),TOPOLOGY_TRIANGLES);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("front"),FRONT_CCW);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("cull"),CULL_NONE);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("depthStencil"),ds);
		long ms=PIPELINE_DESC.o("multisample");
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("count"),1);
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("mask"),-1);
		d.shadowPipeline=(MemorySegment)fn("wgpuDeviceCreateRenderPipeline",r(P,P,P)).invokeExact(d.device,desc);
		checkErrors(d,"shadow pipeline");
		return d.shadowPipeline;
	}

	/** A pipeline for culling (none / back), winding (counter-clockwise front, or clockwise for mirrored nodes) and samples */
	/** blend: see-through (Shading3D.blended): src-alpha blending, depth tested but not written; add (Shading3D.added, a
	 *  shader's lighting add): the colour times its alpha added to what is there */
	private static MemorySegment pipeline(Device d,boolean cull,boolean clockwise,boolean blend,boolean add,int samples) throws Throwable {
		int key=(cull?1:0)|(clockwise?2:0)|(blend?4:0)|(add?8:0)|samples<<4;
		MemorySegment p=d.pipelines.get(key);
		if(p!=null)return p;
		Arena a=d.arena;
		MemorySegment attrs=a.allocate(VATTR.layout,4);
		int[][] at={{VF_F32x3,0,0},{VF_F32x3,12,1},{VF_F32x2,24,2},{VF_F32x4,32,3}};
		for(int i=0;i<4;i++){
			MemorySegment e=attrs.asSlice(i*VATTR.size(),VATTR.size());
			e.set(ValueLayout.JAVA_INT,VATTR.o("format"),at[i][0]);
			e.set(ValueLayout.JAVA_LONG,VATTR.o("offset"),at[i][1]);
			e.set(ValueLayout.JAVA_INT,VATTR.o("location"),at[i][2]);
		}
		MemorySegment vbl=a.allocate(VBL.layout);
		vbl.set(ValueLayout.JAVA_INT,VBL.o("step"),STEP_VERTEX);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("stride"),Shading3DWgsl.VERTEX_FLOATS*4L);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("count"),4);
		vbl.set(ValueLayout.ADDRESS,VBL.o("attrs"),attrs);
		MemorySegment ds=a.allocate(DEPTH_STENCIL.layout);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("format"),FORMAT_DEPTH32);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("write"),blend?0:OPT_TRUE);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("compare"),COMPARE_LESS);
		for(String face:new String[]{"front","back"}){
			long o=DEPTH_STENCIL.o(face);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("compare"),8); // always
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("fail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("depthFail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("pass"),STENCIL_KEEP);
		}
		MemorySegment target=a.allocate(COLOR_TARGET.layout);
		target.set(ValueLayout.JAVA_INT,COLOR_TARGET.o("format"),FORMAT_TARGET);
		target.set(ValueLayout.JAVA_LONG,COLOR_TARGET.o("writeMask"),WRITE_ALL);
		if(blend){
			// WGPUBlendState: colour (add, src alpha, 1 - src alpha), alpha (add, 1, 1 - src alpha); added: (add, src alpha, 1),
			// (add, 1, 1) as the particles' add
			MemorySegment bs=a.allocate(ValueLayout.JAVA_INT,6);
			int[] v=add?new int[]{1,5,2, 1,2,2}:new int[]{1,5,6, 1,2,6};
			for(int i=0;i<6;i++)bs.setAtIndex(ValueLayout.JAVA_INT,i,v[i]);
			target.set(ValueLayout.ADDRESS,COLOR_TARGET.o("blend"),bs);
		}
		MemorySegment frag=a.allocate(FRAG.layout);
		frag.set(ValueLayout.ADDRESS,FRAG.o("module"),d.shader);
		setString(a,frag,FRAG.o("entry"),"fs");
		frag.set(ValueLayout.JAVA_LONG,FRAG.o("targetCount"),1);
		frag.set(ValueLayout.ADDRESS,FRAG.o("targets"),target);
		MemorySegment desc=a.allocate(PIPELINE_DESC.layout);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("layout"),d.pipelineLayout);
		long vs=PIPELINE_DESC.o("vertex");
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("module"),d.shader);
		setString(a,desc,vs+VSTATE.o("entry"),"vs");
		desc.set(ValueLayout.JAVA_LONG,vs+VSTATE.o("bufCount"),1);
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("bufs"),vbl);
		long pr=PIPELINE_DESC.o("primitive");
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("topology"),TOPOLOGY_TRIANGLES);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("front"),clockwise?FRONT_CW:FRONT_CCW);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("cull"),cull?CULL_BACK:CULL_NONE);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("depthStencil"),ds);
		long ms=PIPELINE_DESC.o("multisample");
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("count"),samples);
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("mask"),-1);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("fragment"),frag);
		p=(MemorySegment)fn("wgpuDeviceCreateRenderPipeline",r(P,P,P)).invokeExact(d.device,desc);
		checkErrors(d,"pipeline");
		d.pipelines.put(key,p);
		return p;
	}

	/**
	 * The 3D particles' pipeline (PARTICLE-3D-SPEC-ja.md §6.2): vsParticle / fsParticle, 6 vertices an instance, each instance
	 * Particles3D.FLOATS floats; depth tested, not written, both sides; blended over (normal) or added (add: colour src alpha,
	 * one; alpha one, one)
	 */
	private static MemorySegment particlePipeline(Device d,boolean add,int samples) throws Throwable {
		int key=1<<16|(add?1:0)|samples<<1;
		MemorySegment p=d.pipelines.get(key);
		if(p!=null)return p;
		Arena a=d.arena;
		int[][] at={{VF_F32x3,0,0},{VF_F32x3,12,1},{VF_F32x2,24,2},{VF_U32,32,3},{VF_F32x3,36,4}};
		MemorySegment attrs=a.allocate(VATTR.layout,at.length);
		for(int i=0;i<at.length;i++){
			MemorySegment e=attrs.asSlice(i*VATTR.size(),VATTR.size());
			e.set(ValueLayout.JAVA_INT,VATTR.o("format"),at[i][0]);
			e.set(ValueLayout.JAVA_LONG,VATTR.o("offset"),at[i][1]);
			e.set(ValueLayout.JAVA_INT,VATTR.o("location"),at[i][2]);
		}
		MemorySegment vbl=a.allocate(VBL.layout);
		vbl.set(ValueLayout.JAVA_INT,VBL.o("step"),STEP_INSTANCE);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("stride"),Particles3D.FLOATS*4L);
		vbl.set(ValueLayout.JAVA_LONG,VBL.o("count"),at.length);
		vbl.set(ValueLayout.ADDRESS,VBL.o("attrs"),attrs);
		MemorySegment ds=a.allocate(DEPTH_STENCIL.layout);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("format"),FORMAT_DEPTH32);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("write"),0);
		ds.set(ValueLayout.JAVA_INT,DEPTH_STENCIL.o("compare"),COMPARE_LESS);
		for(String face:new String[]{"front","back"}){
			long o=DEPTH_STENCIL.o(face);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("compare"),8);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("fail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("depthFail"),STENCIL_KEEP);
			ds.set(ValueLayout.JAVA_INT,o+STENCIL_FACE.o("pass"),STENCIL_KEEP);
		}
		MemorySegment target=a.allocate(COLOR_TARGET.layout);
		target.set(ValueLayout.JAVA_INT,COLOR_TARGET.o("format"),FORMAT_TARGET);
		target.set(ValueLayout.JAVA_LONG,COLOR_TARGET.o("writeMask"),WRITE_ALL);
		MemorySegment bs=a.allocate(ValueLayout.JAVA_INT,6);
		int[] v=add?new int[]{1,5,2, 1,2,2}:new int[]{1,5,6, 1,2,6};
		for(int i=0;i<6;i++)bs.setAtIndex(ValueLayout.JAVA_INT,i,v[i]);
		target.set(ValueLayout.ADDRESS,COLOR_TARGET.o("blend"),bs);
		MemorySegment frag=a.allocate(FRAG.layout);
		frag.set(ValueLayout.ADDRESS,FRAG.o("module"),d.shader);
		setString(a,frag,FRAG.o("entry"),"fsParticle");
		frag.set(ValueLayout.JAVA_LONG,FRAG.o("targetCount"),1);
		frag.set(ValueLayout.ADDRESS,FRAG.o("targets"),target);
		MemorySegment desc=a.allocate(PIPELINE_DESC.layout);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("layout"),d.pipelineLayout);
		long vs=PIPELINE_DESC.o("vertex");
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("module"),d.shader);
		setString(a,desc,vs+VSTATE.o("entry"),"vsParticle");
		desc.set(ValueLayout.JAVA_LONG,vs+VSTATE.o("bufCount"),1);
		desc.set(ValueLayout.ADDRESS,vs+VSTATE.o("bufs"),vbl);
		long pr=PIPELINE_DESC.o("primitive");
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("topology"),TOPOLOGY_TRIANGLES);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("front"),FRONT_CCW);
		desc.set(ValueLayout.JAVA_INT,pr+PRIM.o("cull"),CULL_NONE);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("depthStencil"),ds);
		long ms=PIPELINE_DESC.o("multisample");
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("count"),samples);
		desc.set(ValueLayout.JAVA_INT,ms+MULTISAMPLE.o("mask"),-1);
		desc.set(ValueLayout.ADDRESS,PIPELINE_DESC.o("fragment"),frag);
		p=(MemorySegment)fn("wgpuDeviceCreateRenderPipeline",r(P,P,P)).invokeExact(d.device,desc);
		checkErrors(d,"particle pipeline");
		d.pipelines.put(key,p);
		return p;
	}

	// ================================================================== a renderer

	private final Device d;
	private boolean closed;

	/** GPU copies of a mesh */
	private static final class GpuMesh {
		int version; boolean tangents;
		MemorySegment vertices,indices;
		int[] ranges;
		/** the frame it was last drawn in (unused ones go: sweep) */
		long used;
	}
	/** A texture with its view and sampler */
	private static final class GpuTexture {
		int version; boolean smooth,repeat;
		MemorySegment texture,view,sampler;
		long used;
	}
	/** The texture bind group of a set of textures */
	private static final class GpuMaterial {
		int[] textureVersions;
		MemorySegment bindGroup;
		long used;
	}
	/** A mesh's geometry, by the identity of its arrays: nodes with the same primitive share them (ONode3D.primitiveMesh), and
	 *  so one vertex and index buffer, drawn one after the other without binding them again */
	private record Geometry(float[] positions,float[] normals,float[] uvs,int[] indices,int[] triangleSlots){
		static Geometry of(Render3DScene.Mesh m){ return new Geometry(m.positions,m.normals,m.uvs,m.indices,m.triangleSlots); }
	}
	/** The five textures of a material's bind group, by identity (white / flat normal where null) */
	private record TextureSet(Render3DScene.Texture base,Render3DScene.Texture mr,Render3DScene.Texture normal,Render3DScene.Texture occ,Render3DScene.Texture em){}
	private final Map<Geometry,GpuMesh> meshes=new HashMap<>();
	private final Map<Render3DScene.Texture,GpuTexture> textures=new IdentityHashMap<>();
	private final Map<TextureSet,GpuMaterial> materials=new HashMap<>();
	/** Frames drawn (for the sweep of what was not used for a while) */
	private long frameNumber;
	static final int SWEEP_FRAMES=600;
	/** Waiting for the frame by asking whether it is done every PARK nanos (at most SPIN_NANOS, then a blocking wait): a
	 *  blocking wait came back only at ~1.3 ms steps (Metal: a light 1080p frame waited 1.3 ms for 0.3 ms of work); asking
	 *  without a pause at all made heavy frames slower (10 ms for 6: the busy core and the GPU share power).
	 *  -Dhz.wgpu.spin=false: a blocking wait only; -Dhz.wgpu.park=nanos (0: no pause) */
	static final boolean SPIN=!"false".equals(System.getProperty("hz.wgpu.spin"));
	static final long SPIN_NANOS=20_000_000L;
	static final long PARK=Long.getLong("hz.wgpu.park",50_000L);
	private GpuTexture white,flatNormal;
	// per-size targets
	private int tw,th,tsamples;
	private MemorySegment color,colorView,msColor,msColorView,depth,depthView,readback;
	private long readbackRow;
	// uniforms
	private MemorySegment frameBuffer,frameBindGroup,drawBuffer,drawBindGroup;
	/** The shadow map (1x1 until a scene casts shadows), its view and comparison sampler, the shadow pass's frame bind group */
	private MemorySegment shadowTex,shadowView,shadowSampler,shadowFrameBindGroup;
	private int shadowSize;
	private int drawCapacity;
	private final List<MemorySegment> frameGarbage=new ArrayList<>();
	/** The particles' instances of a frame (PARTICLE-3D-SPEC-ja.md §6.2), its size in instances, and the atlas as a material */
	private MemorySegment particleBuffer;
	private int particleCapacity;
	/** the particles' pictures as materials (the atlas, an emitter's own texture), each with its base texture only */
	private final java.util.Map<Render3DScene.Texture,Render3DScene.Material> particleMaterials=new java.util.IdentityHashMap<>();
	/** An emitter's particles drawn (the particle pipeline and buffer set): its uniform at that slot, its picture, its instances */
	private void drawParticles(MemorySegment pass,ParticleDraw q,int slot,MemorySegment dyn,MethodHandle setBindGroup,MethodHandle drawPlain) throws Throwable {
		dyn.set(ValueLayout.JAVA_INT,0,slot*DRAW_STRIDE);
		setBindGroup.invokeExact(pass,1,drawBindGroup,1L,dyn);
		setBindGroup.invokeExact(pass,2,q.textures(),0L,MemorySegment.NULL);
		drawPlain.invokeExact(pass,6,q.count(),0,q.first());
	}
	/** One emitter's particles drawn: from that instance, so many, at that depth (normal ones among the see-through), its
	 *  picture's bind group and its uniform (Shading3DWgsl.particleUniform) */
	private record ParticleDraw(int first,int count,boolean add,float depth,MemorySegment textures,float[] uniform){}

	private Wgpu3dRenderer(Device d){ this.d=d; }

	@Override public String name(){ return d.backendName; }
	@Override public boolean gpu(){ return true; }

	@Override
	public void close(){
		if(closed)return;
		closed=true;
		synchronized(Wgpu3dRenderer.class){
			try{
				for(GpuMesh m:meshes.values()){ releaseBuffer(m.vertices); releaseBuffer(m.indices); }
				for(GpuTexture t:textures.values())releaseTexture(t);
				for(GpuMaterial m:materials.values())release("wgpuBindGroupRelease",m.bindGroup);
				for(MemorySegment b:bufferGarbage)releaseBuffer(b);
				for(GpuTexture t:textureGarbage)releaseTexture(t);
				for(MemorySegment g:frameGarbage)release("wgpuBindGroupRelease",g);
				if(white!=null)releaseTexture(white);
				if(flatNormal!=null)releaseTexture(flatNormal);
				releaseTargets();
				release("wgpuBindGroupRelease",frameBindGroup); releaseBuffer(frameBuffer);
				release("wgpuBindGroupRelease",shadowFrameBindGroup);
				release("wgpuSamplerRelease",shadowSampler); release("wgpuTextureViewRelease",shadowView);
				if(shadowTex!=null){ fn("wgpuTextureDestroy",v(P)).invokeExact(shadowTex); fn("wgpuTextureRelease",v(P)).invokeExact(shadowTex); }
				release("wgpuBindGroupRelease",drawBindGroup); releaseBuffer(drawBuffer);
				releaseBuffer(particleBuffer);
			}catch(Throwable t){}
			meshes.clear(); textures.clear(); materials.clear(); bufferGarbage.clear(); textureGarbage.clear(); frameGarbage.clear();
		}
	}

	private static void release(String fn,MemorySegment s) throws Throwable {
		if(s!=null&&!s.equals(MemorySegment.NULL))fn(fn,v(P)).invokeExact(s);
	}
	private static void releaseBuffer(MemorySegment b) throws Throwable {
		if(b==null)return;
		fn("wgpuBufferDestroy",v(P)).invokeExact(b);
		fn("wgpuBufferRelease",v(P)).invokeExact(b);
	}
	private static void releaseTexture(GpuTexture t) throws Throwable {
		release("wgpuSamplerRelease",t.sampler);
		release("wgpuTextureViewRelease",t.view);
		if(t.texture!=null){ fn("wgpuTextureDestroy",v(P)).invokeExact(t.texture); fn("wgpuTextureRelease",v(P)).invokeExact(t.texture); }
	}
	private void releaseTargets() throws Throwable {
		release("wgpuTextureViewRelease",colorView); release("wgpuTextureViewRelease",msColorView); release("wgpuTextureViewRelease",depthView);
		for(MemorySegment t:new MemorySegment[]{color,msColor,depth})if(t!=null){ fn("wgpuTextureDestroy",v(P)).invokeExact(t); fn("wgpuTextureRelease",v(P)).invokeExact(t); }
		releaseBuffer(readback);
		color=colorView=msColor=msColorView=depth=depthView=readback=null;
	}

	@Override
	public void render(Render3DScene scene,int width,int height,int[] out){
		if(width<=0||height<=0)return;
		if(out.length<width*height)throw new IllegalArgumentException("out is smaller than width x height");
		if(closed)throw new IllegalStateException("renderer closed");
		synchronized(Wgpu3dRenderer.class){
			try(Arena a=Arena.ofConfined()){
				shadersFor(d,scene);
				draw(a,scene,width,height,out);
			}catch(RuntimeException e){ throw e; }
			catch(Throwable t){ throw new IllegalStateException(t); }
		}
	}

	private MemorySegment buffer(long size,long usage) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment desc=a.allocate(BUFFER_DESC.layout);
			desc.set(ValueLayout.JAVA_LONG,BUFFER_DESC.o("usage"),usage);
			desc.set(ValueLayout.JAVA_LONG,BUFFER_DESC.o("size"),Math.max(16,(size+3)&~3L));
			return (MemorySegment)fn("wgpuDeviceCreateBuffer",r(P,P,P)).invokeExact(d.device,desc);
		}
	}
	private void write(MemorySegment buffer,long offset,MemorySegment data) throws Throwable {
		fn("wgpuQueueWriteBuffer",v(P,P,U64,P,SZ)).invokeExact(d.queue,buffer,offset,data,data.byteSize());
	}
	private MemorySegment texture(int w,int h,int format,int samples,long usage) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment desc=a.allocate(TEX_DESC.layout);
			desc.set(ValueLayout.JAVA_LONG,TEX_DESC.o("usage"),usage);
			desc.set(ValueLayout.JAVA_INT,TEX_DESC.o("dimension"),DIM_2D);
			long s=TEX_DESC.o("size");
			desc.set(ValueLayout.JAVA_INT,s+EXTENT.o("w"),w);
			desc.set(ValueLayout.JAVA_INT,s+EXTENT.o("h"),h);
			desc.set(ValueLayout.JAVA_INT,s+EXTENT.o("d"),1);
			desc.set(ValueLayout.JAVA_INT,TEX_DESC.o("format"),format);
			desc.set(ValueLayout.JAVA_INT,TEX_DESC.o("mips"),1);
			desc.set(ValueLayout.JAVA_INT,TEX_DESC.o("samples"),samples);
			return (MemorySegment)fn("wgpuDeviceCreateTexture",r(P,P,P)).invokeExact(d.device,desc);
		}
	}
	private MemorySegment view(MemorySegment texture) throws Throwable {
		return (MemorySegment)fn("wgpuTextureCreateView",r(P,P,P)).invokeExact(texture,MemorySegment.NULL);
	}

	private void ensureTargets(int w,int h,int samples) throws Throwable {
		if(color!=null&&tw==w&&th==h&&tsamples==samples)return;
		releaseTargets();
		tw=w; th=h; tsamples=samples;
		color=texture(w,h,FORMAT_TARGET,1,TU_ATTACHMENT|TU_COPY_SRC);
		colorView=view(color);
		if(samples>1){ msColor=texture(w,h,FORMAT_TARGET,samples,TU_ATTACHMENT); msColorView=view(msColor); }
		depth=texture(w,h,FORMAT_DEPTH32,samples,TU_ATTACHMENT);
		depthView=view(depth);
		readbackRow=((long)w*4+255)&~255L;
		readback=buffer(readbackRow*h,BU_COPY_DST|BU_MAP_READ);
	}

	private GpuTexture upload(Render3DScene.Texture t) throws Throwable {
		GpuTexture g=textures.get(t);
		if(g!=null&&g.version==t.version&&g.smooth==t.smooth&&g.repeat==t.repeat){ g.used=frameNumber; return g; }
		if(g!=null)textureGarbage.add(g); // (a bind group made this frame may still have it: released when the frame is done)
		g=makeTexture(t.width,t.height,t.argb,t.smooth,t.repeat);
		g.version=t.version; g.used=frameNumber;
		textures.put(t,g);
		return g;
	}

	private GpuTexture makeTexture(int w,int h,int[] argb,boolean smooth,boolean repeat) throws Throwable {
		GpuTexture g=new GpuTexture();
		g.smooth=smooth; g.repeat=repeat;
		g.texture=texture(w,h,FORMAT_RGBA8,1,TU_BINDING|TU_COPY_DST);
		g.view=view(g.texture);
		try(Arena a=Arena.ofConfined()){
			MemorySegment px=a.allocate((long)w*h*4);
			for(int i=0;i<w*h;i++){
				int c=argb[i];
				px.set(ValueLayout.JAVA_INT_UNALIGNED,i*4L,(c>>16&255)|(c&0xff00)|(c&255)<<16|(c>>>24)<<24); // RGBA bytes, little-endian
			}
			MemorySegment dst=a.allocate(TEX_COPY.layout);
			dst.set(ValueLayout.ADDRESS,TEX_COPY.o("texture"),g.texture);
			dst.set(ValueLayout.JAVA_INT,TEX_COPY.o("aspect"),ASPECT_ALL);
			MemorySegment layout=a.allocate(BUF_LAYOUT.layout);
			layout.set(ValueLayout.JAVA_INT,BUF_LAYOUT.o("bytesPerRow"),w*4);
			layout.set(ValueLayout.JAVA_INT,BUF_LAYOUT.o("rowsPerImage"),h);
			MemorySegment size=a.allocate(EXTENT.layout);
			size.set(ValueLayout.JAVA_INT,EXTENT.o("w"),w); size.set(ValueLayout.JAVA_INT,EXTENT.o("h"),h); size.set(ValueLayout.JAVA_INT,EXTENT.o("d"),1);
			fn("wgpuQueueWriteTexture",v(P,P,P,SZ,P,P)).invokeExact(d.queue,dst,px,px.byteSize(),layout,size);
			MemorySegment sd=a.allocate(SAMPLER_DESC.layout);
			int mode=repeat?ADDR_REPEAT:ADDR_CLAMP,filter=smooth?FILTER_LINEAR:FILTER_NEAREST;
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("u"),mode); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("v"),mode); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("w"),mode);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("mag"),filter); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("min"),filter);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("mip"),MIP_NEAREST);
			sd.set(ValueLayout.JAVA_FLOAT,SAMPLER_DESC.o("lodMax"),32f);
			sd.set(ValueLayout.JAVA_SHORT,SAMPLER_DESC.o("aniso"),(short)1);
			g.sampler=(MemorySegment)fn("wgpuDeviceCreateSampler",r(P,P,P)).invokeExact(d.device,sd);
		}
		return g;
	}

	private GpuMesh upload(Render3DScene.Mesh m,boolean tangents) throws Throwable {
		Geometry key=Geometry.of(m);
		GpuMesh g=meshes.get(key);
		if(g!=null)g.used=frameNumber;
		if(g!=null&&g.version==m.version&&(g.tangents||!tangents))return g;
		if(g!=null&&g.tangents==tangents&&g.vertices!=null){
			// the same mesh moved (an animation's pose): its indices are the same, the vertices written over the old ones
			float[] vs=Shading3DWgsl.vertices(m,tangents);
			try(Arena a=Arena.ofConfined()){ write(g.vertices,0,a.allocateFrom(ValueLayout.JAVA_FLOAT,vs)); }
			g.version=m.version;
			return g;
		}
		if(g!=null){ bufferGarbage.add(g.vertices); bufferGarbage.add(g.indices); }
		g=new GpuMesh();
		g.version=m.version; g.tangents=tangents; g.used=frameNumber;
		float[] vs=Shading3DWgsl.vertices(m,tangents);
		int[][] ix=Shading3DWgsl.indicesBySlot(m);
		g.ranges=ix[1];
		try(Arena a=Arena.ofConfined()){
			MemorySegment vseg=a.allocateFrom(ValueLayout.JAVA_FLOAT,vs);
			g.vertices=buffer(vseg.byteSize(),BU_VERTEX|BU_COPY_DST);
			write(g.vertices,0,vseg);
			if(ix[0].length>0){
				MemorySegment iseg=a.allocateFrom(ValueLayout.JAVA_INT,ix[0]);
				g.indices=buffer(iseg.byteSize(),BU_INDEX|BU_COPY_DST);
				write(g.indices,0,iseg);
			}
		}
		meshes.put(key,g);
		return g;
	}
	/** The material slots' index ranges of a mesh ({first, count} per slot), from its GPU copy when there is one: not the
	 *  indices regrouped again for every node at every frame */
	private int[] slotRanges(Render3DScene.Mesh m){
		GpuMesh g=meshes.get(Geometry.of(m));
		if(g!=null&&g.ranges!=null)return g.ranges;
		return Shading3DWgsl.indicesBySlot(m)[1];
	}

	private MemorySegment materialBindGroup(Render3DScene.Material m) throws Throwable {
		Render3DScene.Texture[] ts={m.baseTexture,m.metallicRoughnessTexture,m.normalTexture,m.occlusionTexture,m.emissiveTexture};
		TextureSet key=new TextureSet(ts[0],ts[1],ts[2],ts[3],ts[4]);
		int[] versions=new int[5];
		for(int i=0;i<5;i++)if(ts[i]!=null)versions[i]=ts[i].version*4+(ts[i].smooth?2:0)+(ts[i].repeat?1:0);
		GpuMaterial g=materials.get(key);
		if(g!=null&&java.util.Arrays.equals(g.textureVersions,versions)){
			g.used=frameNumber;
			for(Render3DScene.Texture t:ts)if(t!=null){ GpuTexture gt=textures.get(t); if(gt!=null)gt.used=frameNumber; }
			return g.bindGroup;
		}
		if(g!=null)frameGarbage.add(g.bindGroup);
		if(white==null){
			white=makeTexture(1,1,new int[]{0xffffffff},true,true);
			flatNormal=makeTexture(1,1,new int[]{0xff8080ff},true,true);
		}
		g=new GpuMaterial();
		g.textureVersions=versions; g.used=frameNumber;
		try(Arena a=Arena.ofConfined()){
			MemorySegment es=a.allocate(BG_ENTRY.layout,10);
			for(int i=0;i<5;i++){
				GpuTexture t=ts[i]!=null?upload(ts[i]):i==2?flatNormal:white;
				MemorySegment e=es.asSlice(i*BG_ENTRY.size(),BG_ENTRY.size());
				e.set(ValueLayout.JAVA_INT,BG_ENTRY.o("binding"),i);
				e.set(ValueLayout.ADDRESS,BG_ENTRY.o("view"),t.view);
				MemorySegment s=es.asSlice((i+5)*BG_ENTRY.size(),BG_ENTRY.size());
				s.set(ValueLayout.JAVA_INT,BG_ENTRY.o("binding"),i+5);
				s.set(ValueLayout.ADDRESS,BG_ENTRY.o("sampler"),t.sampler);
			}
			MemorySegment desc=a.allocate(BG_DESC.layout);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("layout"),d.bglTex);
			desc.set(ValueLayout.JAVA_LONG,BG_DESC.o("count"),10);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("entries"),es);
			g.bindGroup=(MemorySegment)fn("wgpuDeviceCreateBindGroup",r(P,P,P)).invokeExact(d.device,desc);
		}
		materials.put(key,g);
		return g.bindGroup;
	}

	/** What was replaced this frame (released when the frame is done: the commands may still use it) */
	private final List<MemorySegment> bufferGarbage=new ArrayList<>();
	private final List<GpuTexture> textureGarbage=new ArrayList<>();

	/** Every SWEEP_FRAMES frames: the meshes, bind groups and textures no frame used for that long go (deleted nodes, old
	 *  pictures of a texture); called when a frame is done */
	private void sweep() throws Throwable {
		for(MemorySegment b:bufferGarbage)releaseBuffer(b);
		bufferGarbage.clear();
		for(GpuTexture t:textureGarbage)releaseTexture(t);
		textureGarbage.clear();
		if(frameNumber%SWEEP_FRAMES!=0)return;
		long old=frameNumber-SWEEP_FRAMES;
		for(var it=materials.values().iterator();it.hasNext();){ GpuMaterial g=it.next(); if(g.used<old){ release("wgpuBindGroupRelease",g.bindGroup); it.remove(); } }
		for(var it=meshes.values().iterator();it.hasNext();){ GpuMesh g=it.next(); if(g.used<old){ releaseBuffer(g.vertices); releaseBuffer(g.indices); it.remove(); } }
		for(var it=textures.values().iterator();it.hasNext();){ GpuTexture g=it.next(); if(g.used<old){ releaseTexture(g); it.remove(); } }
	}

	private MemorySegment uniformBindGroup(MemorySegment layout,MemorySegment buffer,long size) throws Throwable {
		try(Arena a=Arena.ofConfined()){
			MemorySegment e=a.allocate(BG_ENTRY.layout);
			e.set(ValueLayout.ADDRESS,BG_ENTRY.o("buffer"),buffer);
			e.set(ValueLayout.JAVA_LONG,BG_ENTRY.o("size"),size);
			MemorySegment desc=a.allocate(BG_DESC.layout);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("layout"),layout);
			desc.set(ValueLayout.JAVA_LONG,BG_DESC.o("count"),1);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("entries"),e);
			return (MemorySegment)fn("wgpuDeviceCreateBindGroup",r(P,P,P)).invokeExact(d.device,desc);
		}
	}

	/** One draw call: a node's slot */
	private record Draw(GpuMesh mesh,int first,int count,MemorySegment textures,boolean cull,boolean clockwise,boolean caster,boolean blend,boolean add,float depth,float[] uniform){}

	/** The shadow map at that size (1: none needed) and the frame bind group that samples it */
	private void ensureShadow(int size,long frameSize) throws Throwable {
		if(shadowTex!=null&&shadowSize==size)return;
		if(frameBindGroup!=null)frameGarbage.add(frameBindGroup);
		if(shadowTex!=null){
			MemorySegment old=shadowTex,oldView=shadowView;
			release("wgpuTextureViewRelease",oldView);
			fn("wgpuTextureDestroy",v(P)).invokeExact(old); fn("wgpuTextureRelease",v(P)).invokeExact(old);
		}
		shadowSize=size;
		shadowTex=texture(size,size,FORMAT_DEPTH32,1,TU_ATTACHMENT|TU_BINDING);
		shadowView=view(shadowTex);
		if(shadowSampler==null)try(Arena a=Arena.ofConfined()){
			MemorySegment sd=a.allocate(SAMPLER_DESC.layout);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("u"),ADDR_CLAMP); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("v"),ADDR_CLAMP); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("w"),ADDR_CLAMP);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("mag"),FILTER_NEAREST); sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("min"),FILTER_NEAREST);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("mip"),MIP_NEAREST);
			sd.set(ValueLayout.JAVA_FLOAT,SAMPLER_DESC.o("lodMax"),32f);
			sd.set(ValueLayout.JAVA_INT,SAMPLER_DESC.o("compare"),COMPARE_LESS_EQUAL);
			sd.set(ValueLayout.JAVA_SHORT,SAMPLER_DESC.o("aniso"),(short)1);
			shadowSampler=(MemorySegment)fn("wgpuDeviceCreateSampler",r(P,P,P)).invokeExact(d.device,sd);
		}
		try(Arena a=Arena.ofConfined()){
			MemorySegment es=a.allocate(BG_ENTRY.layout,3);
			MemorySegment e0=es.asSlice(0,BG_ENTRY.size());
			e0.set(ValueLayout.ADDRESS,BG_ENTRY.o("buffer"),frameBuffer); e0.set(ValueLayout.JAVA_LONG,BG_ENTRY.o("size"),frameSize);
			MemorySegment e1=es.asSlice(BG_ENTRY.size(),BG_ENTRY.size());
			e1.set(ValueLayout.JAVA_INT,BG_ENTRY.o("binding"),1); e1.set(ValueLayout.ADDRESS,BG_ENTRY.o("view"),shadowView);
			MemorySegment e2=es.asSlice(2*BG_ENTRY.size(),BG_ENTRY.size());
			e2.set(ValueLayout.JAVA_INT,BG_ENTRY.o("binding"),2); e2.set(ValueLayout.ADDRESS,BG_ENTRY.o("sampler"),shadowSampler);
			MemorySegment desc=a.allocate(BG_DESC.layout);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("layout"),d.bglFrame);
			desc.set(ValueLayout.JAVA_LONG,BG_DESC.o("count"),3);
			desc.set(ValueLayout.ADDRESS,BG_DESC.o("entries"),es);
			frameBindGroup=(MemorySegment)fn("wgpuDeviceCreateBindGroup",r(P,P,P)).invokeExact(d.device,desc);
		}
	}

	private void draw(Arena a,Render3DScene scene,int width,int height,int[] out) throws Throwable {
		synchronized(d.errors){ d.errors.setLength(0); }
		frameNumber++;
		long pt=Prof3D.t();
		int samples=scene.antialias>1?4:1;
		ensureTargets(width,height,samples);
		float aspect=(float)width/height;

		// frame uniform
		long frameSize=Shading3DWgsl.FRAME_VEC4S*16L;
		if(frameBuffer==null){
			frameBuffer=buffer(frameSize,BU_UNIFORM|BU_COPY_DST);
			shadowFrameBindGroup=uniformBindGroup(d.bglShadowFrame,frameBuffer,frameSize);
		}
		float[] frameU=Shading3DWgsl.frameUniform(scene,width,height);
		int shadowCount=(int)frameU[Shading3DWgsl.SHADOW_PARAMS*4];
		boolean shadows=shadowCount>0;
		int tiles=Shading3DWgsl.atlasTiles(shadowCount);
		int tileSize=Shading3D.tileSize(shadowCount);
		ensureShadow(shadows?tileSize*tiles:1,frameSize); // (the shadow maps as tiles of one atlas)
		write(frameBuffer,0,a.allocateFrom(ValueLayout.JAVA_FLOAT,frameU));

		// draws and their uniforms
		List<Draw> draws=new ArrayList<>();
		List<float[]> uniforms=new ArrayList<>();
		for(Render3DScene.Node node:scene.nodes){
			if(!node.visible||node.mesh==null||node.mesh.triangleCount()==0)continue;
			Render3DScene.Mesh mesh=node.mesh;
			boolean tangents=false;
			int[] slotsUsed=slotRanges(mesh);
			for(int s=0;s<slotsUsed.length/2;s++){
				Render3DScene.Material m=node.material(s);
				if(m.normalTexture!=null||Shaders3D.needsTangents(Shaders3D.of(scene,m)))tangents=true;
			}
			long ut=Prof3D.t();
			GpuMesh gm=upload(mesh,tangents);
			Prof3D.add(Prof3D.GPU_UPLOAD,ut);
			boolean mirrored=determinant3(node.world)<0;
			for(int s=0;s<gm.ranges.length/2;s++){
				if(gm.ranges[s*2+1]==0)continue;
				Render3DScene.Material mat=node.material(s);
				boolean blend=Shading3D.blended(mat);
				long mt=Prof3D.t();
				MemorySegment texBg=materialBindGroup(mat);
				Prof3D.add(Prof3D.GPU_UPLOAD,mt);
				draws.add(new Draw(gm,gm.ranges[s*2],gm.ranges[s*2+1],texBg,!mat.doubleSided,mirrored,node.castsShadow&&!blend,
					blend,Shading3D.added(mat),blend?Shading3D.viewDepth(node,scene.camera):0,Shading3DWgsl.drawUniform(scene,node.world,mirrored,mat)));
			}
		}
		// the opaque first, then the see-through farthest first (a stable sort: the scene's order when as far)
		draws.sort((x,y)->x.blend()!=y.blend()?(x.blend()?1:-1):x.blend()?Float.compare(y.depth(),x.depth()):0);
		for(Draw dr:draws)uniforms.add(dr.uniform());

		// the particles: every emitter's instances in one buffer, normal ones farthest first within an emitter; each emitter's
		// uniform after the draws' (its picture's cells, facing, light)
		List<ParticleDraw> pdraws=new ArrayList<>();
		if(!scene.particles.isEmpty()){
			List<float[]> parts=new ArrayList<>();
			int total=0;
			int[] n=new int[1];
			for(Render3DScene.Particles ps:scene.particles){
				if(ps.count==0)continue;
				float[] inst=Particles3D.instances(scene,ps,1,n);
				if(n[0]==0)continue;
				Render3DScene.Texture pic=Particles3D.picture(ps);
				Render3DScene.Material pm=particleMaterials.computeIfAbsent(pic,t->{ Render3DScene.Material m=new Render3DScene.Material(); m.baseTexture=t; return m; });
				pdraws.add(new ParticleDraw(total,n[0],ps.blend==Render3DScene.Particles.ADD,SoftwareRenderer3D.viewDepth(ps.centre,scene.camera),
					materialBindGroup(pm),Shading3DWgsl.particleUniform(scene,ps)));
				parts.add(java.util.Arrays.copyOf(inst,n[0]*Particles3D.FLOATS));
				total+=n[0];
			}
			if(total>0){
				if(particleBuffer==null||particleCapacity<total){
					if(particleBuffer!=null)bufferGarbage.add(particleBuffer);
					particleCapacity=Math.max(1024,Integer.highestOneBit(total)*2);
					particleBuffer=buffer((long)particleCapacity*Particles3D.FLOATS*4,BU_VERTEX|BU_COPY_DST);
				}
				MemorySegment all=a.allocate((long)total*Particles3D.FLOATS*4);
				long at=0;
				for(float[] p:parts){ MemorySegment.copy(p,0,all,ValueLayout.JAVA_FLOAT,at,p.length); at+=p.length*4L; }
				write(particleBuffer,0,all);
			}
		}
		// (normal ones among the see-through draws by their emitter's depth, farthest first; added ones last, as they are)
		List<ParticleDraw> normalP=new ArrayList<>(),addP=new ArrayList<>();
		for(ParticleDraw q:pdraws)(q.add()?addP:normalP).add(q);
		normalP.sort((x,y)->Float.compare(y.depth(),x.depth()));
		java.util.Map<ParticleDraw,Integer> particleSlot=new java.util.IdentityHashMap<>();
		for(ParticleDraw q:normalP){ particleSlot.put(q,uniforms.size()); uniforms.add(q.uniform()); }
		for(ParticleDraw q:addP){ particleSlot.put(q,uniforms.size()); uniforms.add(q.uniform()); }

		if(drawBuffer==null||drawCapacity<Math.max(1,uniforms.size())){
			if(drawBuffer!=null){ frameGarbage.add(drawBindGroup); releaseBuffer(drawBuffer); }
			drawCapacity=Math.max(64,Integer.highestOneBit(Math.max(1,uniforms.size()))*2);
			drawBuffer=buffer((long)drawCapacity*DRAW_STRIDE,BU_UNIFORM|BU_COPY_DST);
			drawBindGroup=uniformBindGroup(d.bglDraw,drawBuffer,Shading3DWgsl.DRAW_VEC4S*16L);
		}
		if(!uniforms.isEmpty()){
			MemorySegment all=a.allocate((long)uniforms.size()*DRAW_STRIDE);
			for(int i=0;i<uniforms.size();i++)MemorySegment.copy(uniforms.get(i),0,all,ValueLayout.JAVA_FLOAT,(long)i*DRAW_STRIDE,uniforms.get(i).length);
			write(drawBuffer,0,all);
		}


		Prof3D.add(Prof3D.GPU_PREP,pt);
		long et=Prof3D.t();
		// the pass
		MemorySegment enc=(MemorySegment)fn("wgpuDeviceCreateCommandEncoder",r(P,P,P)).invokeExact(d.device,MemorySegment.NULL);
		if(shadows){
			// the shadow map first: the casters' depths from the light
			MemorySegment sda=a.allocate(DEPTH_ATT.layout);
			sda.set(ValueLayout.ADDRESS,DEPTH_ATT.o("view"),shadowView);
			sda.set(ValueLayout.JAVA_INT,DEPTH_ATT.o("depthLoad"),LOAD_CLEAR);
			sda.set(ValueLayout.JAVA_INT,DEPTH_ATT.o("depthStore"),STORE_STORE);
			sda.set(ValueLayout.JAVA_FLOAT,DEPTH_ATT.o("depthClear"),1f);
			MemorySegment spd=a.allocate(PASS_DESC.layout);
			spd.set(ValueLayout.ADDRESS,PASS_DESC.o("depth"),sda);
			MemorySegment sp=(MemorySegment)fn("wgpuCommandEncoderBeginRenderPass",r(P,P,P)).invokeExact(enc,spd);
			fn("wgpuRenderPassEncoderSetPipeline",v(P,P)).invokeExact(sp,shadowPipeline(d));
			MethodHandle sbg=fn("wgpuRenderPassEncoderSetBindGroup",v(P,U32,P,SZ,P));
			sbg.invokeExact(sp,0,shadowFrameBindGroup,0L,MemorySegment.NULL);
			MemorySegment sdyn=a.allocate(ValueLayout.JAVA_INT);
			for(int t=0;t<shadowCount;t++){
				// shadow t into its tile of the atlas, drawn as the instance t (vsShadow takes its matrix by that)
				float size=tileSize;
				fn("wgpuRenderPassEncoderSetViewport",v(P,F32,F32,F32,F32,F32,F32)).invokeExact(sp,(t%tiles)*size,(t/tiles)*size,size,size,0f,1f);
				GpuMesh lastShadowMesh=null;
				for(int i=0;i<draws.size();i++){
					Draw dr=draws.get(i);
					if(!dr.caster())continue;
					sdyn.set(ValueLayout.JAVA_INT,0,i*DRAW_STRIDE);
					sbg.invokeExact(sp,1,drawBindGroup,1L,sdyn);
					if(dr.mesh()!=lastShadowMesh){
						fn("wgpuRenderPassEncoderSetVertexBuffer",v(P,U32,P,U64,U64)).invokeExact(sp,0,dr.mesh().vertices,0L,WHOLE_SIZE);
						fn("wgpuRenderPassEncoderSetIndexBuffer",v(P,P,U32,U64,U64)).invokeExact(sp,dr.mesh().indices,INDEX_U32,0L,WHOLE_SIZE);
						lastShadowMesh=dr.mesh();
					}
					fn("wgpuRenderPassEncoderDrawIndexed",v(P,U32,U32,U32,U32,U32)).invokeExact(sp,dr.count(),1,dr.first(),0,t);
				}
			}
			fn("wgpuRenderPassEncoderEnd",v(P)).invokeExact(sp);
			fn("wgpuRenderPassEncoderRelease",v(P)).invokeExact(sp);
		}
		MemorySegment ca=a.allocate(COLOR_ATT.layout);
		ca.set(ValueLayout.ADDRESS,COLOR_ATT.o("view"),samples>1?msColorView:colorView);
		if(samples>1)ca.set(ValueLayout.ADDRESS,COLOR_ATT.o("resolve"),colorView);
		ca.set(ValueLayout.JAVA_INT,COLOR_ATT.o("depthSlice"),UNDEFINED_U32);
		ca.set(ValueLayout.JAVA_INT,COLOR_ATT.o("load"),LOAD_CLEAR);
		ca.set(ValueLayout.JAVA_INT,COLOR_ATT.o("store"),samples>1?STORE_DISCARD:STORE_STORE);
		int bg=Shading3D.background(scene);
		long cl=COLOR_ATT.o("clear");
		ca.set(ValueLayout.JAVA_DOUBLE,cl+COLOR.o("r"),(bg>>16&255)/255.0);
		ca.set(ValueLayout.JAVA_DOUBLE,cl+COLOR.o("g"),(bg>>8&255)/255.0);
		ca.set(ValueLayout.JAVA_DOUBLE,cl+COLOR.o("b"),(bg&255)/255.0);
		ca.set(ValueLayout.JAVA_DOUBLE,cl+COLOR.o("a"),(bg>>>24)/255.0);
		MemorySegment da=a.allocate(DEPTH_ATT.layout);
		da.set(ValueLayout.ADDRESS,DEPTH_ATT.o("view"),depthView);
		da.set(ValueLayout.JAVA_INT,DEPTH_ATT.o("depthLoad"),LOAD_CLEAR);
		da.set(ValueLayout.JAVA_INT,DEPTH_ATT.o("depthStore"),STORE_DISCARD);
		da.set(ValueLayout.JAVA_FLOAT,DEPTH_ATT.o("depthClear"),1f);
		MemorySegment pd=a.allocate(PASS_DESC.layout);
		pd.set(ValueLayout.JAVA_LONG,PASS_DESC.o("colorCount"),1);
		pd.set(ValueLayout.ADDRESS,PASS_DESC.o("colors"),ca);
		pd.set(ValueLayout.ADDRESS,PASS_DESC.o("depth"),da);
		MemorySegment pass=(MemorySegment)fn("wgpuCommandEncoderBeginRenderPass",r(P,P,P)).invokeExact(enc,pd);
		MethodHandle setPipeline=fn("wgpuRenderPassEncoderSetPipeline",v(P,P));
		MethodHandle setBindGroup=fn("wgpuRenderPassEncoderSetBindGroup",v(P,U32,P,SZ,P));
		MethodHandle setVertex=fn("wgpuRenderPassEncoderSetVertexBuffer",v(P,U32,P,U64,U64));
		MethodHandle setIndex=fn("wgpuRenderPassEncoderSetIndexBuffer",v(P,P,U32,U64,U64));
		MethodHandle drawIndexed=fn("wgpuRenderPassEncoderDrawIndexed",v(P,U32,U32,U32,U32,U32));
		setBindGroup.invokeExact(pass,0,frameBindGroup,0L,MemorySegment.NULL);
		MemorySegment dyn=a.allocate(ValueLayout.JAVA_INT);
		MemorySegment lastPipeline=null,lastTex=null;
		GpuMesh lastMesh=null;
		int nextP=0;
		MethodHandle drawPlain=fn("wgpuRenderPassEncoderDraw",v(P,U32,U32,U32,U32));
		for(int i=0;i<draws.size();i++){
			Draw dr=draws.get(i);
			if(dr.blend()&&nextP<normalP.size()&&normalP.get(nextP).depth()>dr.depth()){
				// the normal particles farther than this see-through draw first
				setVertex.invokeExact(pass,0,particleBuffer,0L,WHOLE_SIZE);
				setPipeline.invokeExact(pass,particlePipeline(d,false,samples));
				while(nextP<normalP.size()&&normalP.get(nextP).depth()>dr.depth()){
					ParticleDraw q=normalP.get(nextP++);
					drawParticles(pass,q,particleSlot.get(q),dyn,setBindGroup,drawPlain);
				}
				lastPipeline=null; lastTex=null; lastMesh=null;
			}
			MemorySegment p=pipeline(d,dr.cull(),dr.clockwise(),dr.blend(),dr.add(),samples);
			if(p!=lastPipeline){ setPipeline.invokeExact(pass,p); lastPipeline=p; }
			dyn.set(ValueLayout.JAVA_INT,0,i*DRAW_STRIDE);
			setBindGroup.invokeExact(pass,1,drawBindGroup,1L,dyn);
			if(dr.textures()!=lastTex){ setBindGroup.invokeExact(pass,2,dr.textures(),0L,MemorySegment.NULL); lastTex=dr.textures(); }
			if(dr.mesh()!=lastMesh){
				setVertex.invokeExact(pass,0,dr.mesh().vertices,0L,WHOLE_SIZE);
				setIndex.invokeExact(pass,dr.mesh().indices,INDEX_U32,0L,WHOLE_SIZE);
				lastMesh=dr.mesh();
			}
			drawIndexed.invokeExact(pass,dr.count(),1,dr.first(),0,0);
		}
		if(nextP<normalP.size()||!addP.isEmpty()){
			// the normal particles nearer than every see-through draw, then the added ones
			setVertex.invokeExact(pass,0,particleBuffer,0L,WHOLE_SIZE);
			if(nextP<normalP.size()){
				setPipeline.invokeExact(pass,particlePipeline(d,false,samples));
				while(nextP<normalP.size()){ ParticleDraw q=normalP.get(nextP++); drawParticles(pass,q,particleSlot.get(q),dyn,setBindGroup,drawPlain); }
			}
			if(!addP.isEmpty()){
				setPipeline.invokeExact(pass,particlePipeline(d,true,samples));
				for(ParticleDraw q:addP)drawParticles(pass,q,particleSlot.get(q),dyn,setBindGroup,drawPlain);
			}
		}
		fn("wgpuRenderPassEncoderEnd",v(P)).invokeExact(pass);
		fn("wgpuRenderPassEncoderRelease",v(P)).invokeExact(pass);

		// copy to the readback buffer
		MemorySegment src=a.allocate(TEX_COPY.layout);
		src.set(ValueLayout.ADDRESS,TEX_COPY.o("texture"),color);
		src.set(ValueLayout.JAVA_INT,TEX_COPY.o("aspect"),ASPECT_ALL);
		MemorySegment dst=a.allocate(BUF_COPY.layout);
		dst.set(ValueLayout.JAVA_INT,BUF_COPY.o("layout")+BUF_LAYOUT.o("bytesPerRow"),(int)readbackRow);
		dst.set(ValueLayout.JAVA_INT,BUF_COPY.o("layout")+BUF_LAYOUT.o("rowsPerImage"),height);
		dst.set(ValueLayout.ADDRESS,BUF_COPY.o("buffer"),readback);
		MemorySegment size=a.allocate(EXTENT.layout);
		size.set(ValueLayout.JAVA_INT,EXTENT.o("w"),width); size.set(ValueLayout.JAVA_INT,EXTENT.o("h"),height); size.set(ValueLayout.JAVA_INT,EXTENT.o("d"),1);
		fn("wgpuCommandEncoderCopyTextureToBuffer",v(P,P,P,P)).invokeExact(enc,src,dst,size);
		MemorySegment cmd=(MemorySegment)fn("wgpuCommandEncoderFinish",r(P,P,P)).invokeExact(enc,MemorySegment.NULL);
		MemorySegment cmds=a.allocate(P);
		cmds.set(ValueLayout.ADDRESS,0,cmd);
		fn("wgpuQueueSubmit",v(P,SZ,P)).invokeExact(d.queue,1L,cmds);
		fn("wgpuCommandBufferRelease",v(P)).invokeExact(cmd);
		fn("wgpuCommandEncoderRelease",v(P)).invokeExact(enc);
		checkErrors(d,"drawing");
		Prof3D.add(Prof3D.GPU_ENCODE,et);
		long wt=Prof3D.t();

		// read back
		MemorySegment mcb=a.allocate(CALLBACK_INFO.layout);
		mcb.set(ValueLayout.JAVA_INT,CALLBACK_INFO.o("mode"),CALLBACK_ALLOW_PROCESS_EVENTS);
		mcb.set(ValueLayout.ADDRESS,CALLBACK_INFO.o("callback"),mapCallback());
		gotCallback=false;
		MemorySegment fut=(MemorySegment)fn("wgpuBufferMapAsync",r(FUTURE.layout,P,U64,SZ,SZ,CALLBACK_INFO.layout))
			.invokeExact((java.lang.foreign.SegmentAllocator)a,readback,MAP_READ,0L,readbackRow*height,mcb);
		MethodHandle poll=fn("wgpuDevicePoll",r(U32,P,U32,P));
		if(SPIN){
			long until=System.nanoTime()+SPIN_NANOS;
			while(!gotCallback&&System.nanoTime()<until){
				int ignored=(int)poll.invokeExact(d.device,0,MemorySegment.NULL);
				processEvents(d.instance);
				if(!gotCallback){ if(PARK>0)java.util.concurrent.locks.LockSupport.parkNanos(PARK); else Thread.onSpinWait(); }
			}
		}
		for(int i=0;i<10000&&!gotCallback;i++){
			int ignored=(int)poll.invokeExact(d.device,1,MemorySegment.NULL);
			processEvents(d.instance);
		}
		Prof3D.add(Prof3D.GPU_WAIT,wt);
		long rt=Prof3D.t();
		if(!gotCallback||gotStatus!=STATUS_SUCCESS)throw new IllegalStateException("wgpu: reading the picture back failed: "+gotMessage);
		MemorySegment mapped=((MemorySegment)fn("wgpuBufferGetConstMappedRange",r(P,P,SZ,SZ)).invokeExact(readback,0L,readbackRow*height))
			.reinterpret(readbackRow*height);
		// B G R A bytes are the ARGB ints (little-endian): the rows copied as they are, at once when they are not padded
		if(readbackRow==(long)width*4)MemorySegment.copy(mapped,ValueLayout.JAVA_INT_UNALIGNED,0,out,0,width*height);
		else for(int y=0;y<height;y++)MemorySegment.copy(mapped,ValueLayout.JAVA_INT_UNALIGNED,y*readbackRow,out,y*width,width);
		fn("wgpuBufferUnmap",v(P)).invokeExact(readback);
		Prof3D.add(Prof3D.READBACK,rt);
		for(MemorySegment g:frameGarbage)release("wgpuBindGroupRelease",g);
		frameGarbage.clear();
		sweep();
		checkErrors(d,"reading back");
	}

	private static MemorySegment mapStub;
	private static MemorySegment mapCallback(){
		if(mapStub==null)mapStub=upcall("onMap",v(U32,STR.layout,P,P));
		return mapStub;
	}

	private static float determinant3(float[] m){
		return m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]);
	}
}
