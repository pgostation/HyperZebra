/**
 * Draws a {@link Render3DScene} into ARGB pixels (3D-BASIC-SPEC-ja.md §9). Backends:
 * <ul>
 * <li>{@link SoftwareRenderer3D}: Java only (Java 17), for tests, `hz test`, MCP screenshots and CI;</li>
 * <li>Wgpu3dRenderer (src/ffm, Java 22+): wgpu-native through the Foreign Function API - Vulkan on Windows and Linux, Metal on
 * the Mac - loaded by reflection;</li>
 * <li>the browser's WebGPU in the web player (Java when it has none).</li>
 * </ul>
 * All of them follow the same shading ({@link Shading3D}) so a scene looks the same wherever it is drawn.
 * <p>
 * A renderer keeps what it made for the scene's meshes, materials and textures between frames (by identity and version) and
 * lets it go in {@link #close}. It is used from one thread at a time.
 */
interface Renderer3D extends AutoCloseable {
	/** "software", "wgpu-vulkan", "wgpu-metal", "webgpu"... */
	String name();

	/** True for a backend that draws on the graphics card */
	boolean gpu();

	/**
	 * Draws the scene into out (width x height ARGB, first row at the top). The background fills what nothing covers; its
	 * alpha 0 leaves those pixels transparent.
	 */
	void render(Render3DScene scene,int width,int height,int[] out);

	@Override void close();

	/**
	 * True for a backend whose pictures come back later (the browser's WebGPU): render gives the last picture it has (or one
	 * drawn in Java meanwhile) and {@link #newFrames} says when newer ones came, so the card is drawn again.
	 */
	default boolean asynchronous(){ return false; }
	/** For an asynchronous backend: pictures came back since this was last asked */
	default boolean newFrames(){ return false; }

	/**
	 * True where the screen is composed by the graphics card (the browser player's page with WebGPU, 3D-BASIC-SPEC-ja.md §9):
	 * {@link #post} can hand a scene over to be drawn there, under what the card draws after it.
	 */
	default boolean composes(){ return false; }
	/**
	 * True when what {@link #post} hands over is dithered where it is drawn (the stack's dither3D, Dither3D): a browser VR
	 * session, whose WebGL dithers each eye's 3D (xr.js, Shading3DGlsl). Otherwise a dithered scene is not composed: the card
	 * draws the picture, dithered in Java.
	 */
	default boolean composesDither(){ return false; }
	/**
	 * Hands the scene over to be drawn where the screen is composed: a picture of pictureWidth x pictureHeight pixels put at
	 * x, y of the card's canvas, width x height pixels there (a rectangle partly off the canvas is cut there); no picture
	 * comes back. False: it cannot now (draw with render).
	 */
	default boolean post(Render3DScene scene,int x,int y,int width,int height,int pictureWidth,int pictureHeight){ return false; }

	// ================================================================== choosing a backend

	/** The software renderer (always there) */
	static Renderer3D software(){ return new SoftwareRenderer3D(); }

	/**
	 * A new graphics-card renderer, or null with the reason in {@link #gpuUnavailableReason()}: Java older than 22, the FFM
	 * classes left out of the build, the wgpu library missing or failing to start, no usable adapter.
	 * -Dhz.render3d=software asks for none (tests, comparisons).
	 */
	static Renderer3D openGpu(){
		synchronized(Renderer3D.class){
			GpuState s=GpuState.STATE;
			if(s.host!=null){ // the browser player's (WebScene3d): it says itself whether it has a graphics card
				Renderer3D r=s.host.get();
				s.reason=r==null?International.t("3D cannot use the graphics card here."):null;
				return r;
			}
			if("software".equalsIgnoreCase(System.getProperty("hz.render3d"))){ s.reason="-Dhz.render3d=software"; return null; }
			int feature=Runtime.version().feature();
			if(feature<22){ s.reason=International.t("3D needs Java 22 or later to draw (this is Java {0}).",feature); return null; }
			try{
				Class<?> c=Class.forName("Wgpu3dRenderer");
				Object r=c.getMethod("open").invoke(null);
				if(r instanceof Renderer3D rr){ s.reason=null; return rr; }
				Object why=c.getMethod("lastError").invoke(null);
				s.reason=International.t("3D cannot use the graphics card: {0}",String.valueOf(why));
			}catch(ClassNotFoundException e){
				s.reason=International.t("This build of HyperZebra has no 3D drawing on the graphics card.");
			}catch(ReflectiveOperationException|LinkageError e){
				Throwable t=e.getCause()!=null?e.getCause():e;
				s.reason=International.t("3D cannot use the graphics card: {0}",String.valueOf(t.getMessage()!=null?t.getMessage():t));
			}
			return null;
		}
	}

	/** Why {@link #openGpu()} last gave null (null: it did not) */
	static String gpuUnavailableReason(){ synchronized(Renderer3D.class){ return GpuState.STATE.reason; } }

	/** Holder of the last reason (interfaces have no mutable static fields of their own) */
	final class GpuState {
		static final GpuState STATE=new GpuState();
		String reason;
		/** The renderer the host gives (the browser player sets it), asked instead of the FFM one */
		java.util.function.Supplier<Renderer3D> host;
		private GpuState(){}
	}
}
