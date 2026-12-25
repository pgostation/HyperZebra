import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Export as Application…" for the web (step 4 of the classic application's Web export): a portable program
 * (PortableMaker.make, resource forks as AppleDouble "._name" files; PortableMaker.exportWeb describes it as a {@link Program})
 * made into a folder for a static web site:
 *   index.html            the player's page (tools/wasm-core/web/classic.html): Start, Stop, Restart, the "…" menu
 *   player.js, worker.js, sw.js, player-classic.wasm, wasm-gc-runtime.min.js, TeaVM-LICENSE.txt   the player
 *                         (for a program that imports QuickDraw 3D, RAVE or OpenGL: player-classic-3d.wasm and gpu3d.js in
 *                         place of player-classic.wasm - the same player with those libraries, drawn with WebGL 2)
 *   app.zip               the program's HyperZebra HD (the application, the files chosen with it, its System Folder items)
 *   manifest.json         what to run: the format, the distribution's id, the application's path, CPU, screen, app.zip's size
 *   icon.png              the program's icon (the page's)
 *   README.txt            how to put it on a web server
 * It is written into a hidden ".part" folder beside where it goes, checked (app.zip read back, the application and its fork in
 * it, the manifest's figures), and only then given its name: nothing is left behind when it fails.
 *
 * A PowerPC program's code is compiled into the page's player when it is exported ({@link #compilePowerPc}: PpcJit's
 * code generator ahead of time, {@link PpcWasmLink} to put it into the player, PpcAot in the player).
 *
 * The browser runs 68K code, classic PowerPC code and Carbon programs (ClassicPlayer, the PowerPC interpreter, CarbonLib without
 * HTML rendering, URL Access and nibs, and the Game Sprockets); a program that imports QuickDraw 3D, RAVE, OpenGL or Glide gets the
 * player's 3D build ({@link #uses3d}: player-classic.wasm stays without them, 2.7 MB smaller), and is refused only when the
 * player folder has none ({@link #refusal}). A fat one runs the code it runs on the desktop: its PowerPC code unless its
 * Processor setting says 68K ({@link #runsPowerPc}).
 */
final class ClassicAppWebExport {
	private ClassicAppWebExport(){}

	/** The player's page in the player folder (it becomes index.html) and the files copied beside it */
	static final String PAGE = "classic.html";
	static final String[] PLAYER_FILES = {"player.js", "worker.js", "sw.js", "player-classic.wasm", "wasm-gc-runtime.min.js", "TeaVM-LICENSE.txt"};
	/** The page's headset side (VR: the screen big, a 3D program's 3D with depth): copied when the player folder has it */
	static final String XR_JS = "xr-classic.js";
	static final String ZIP = "app.zip", MANIFEST = "manifest.json", README = "README.txt", CLASSIC_WASM = "player-classic.wasm";
	/** The player's 3D build (WebClassic3dMain) and its WebGL side: in place of player-classic.wasm for a program that imports
	 *  QuickDraw 3D, RAVE or OpenGL (manifest "wasm") */
	static final String CLASSIC_3D_WASM = "player-classic-3d.wasm", GPU_JS = "gpu3d.js";
	static final String[] PLAYER_3D_FILES = {CLASSIC_3D_WASM, GPU_JS};
	/** The program's PowerPC code compiled for the player (manifest "compiled"): what {@link PpcWasmLink} adds to the player's
	 *  module, gzip-compressed. The page's worker puts the two together; the player's file stays the prebuilt one */
	static final String COMPILED = "compiled.bin";
	/** The disk the program sees, as in the portable program and on the desktop */
	static final String HD = ClassicMac.BOOT_VOLUME_NAME;
	static final int FORMAT = 1;
	/** The screen sizes a page may have (WebClassicMain clamps to the same) */
	static final int MIN_W = 512, MIN_H = 342, MAX_W = 1920, MAX_H = 1200;

	/** The program to export: what the portable program says of it (PortableMaker.exportWeb) */
	static final class Program {
		/** its name (the page's), its HyperZebra HD (app.zip), the application on it, the page's icon (may be missing) */
		final String name;
		final File hd, program, icon;
		/** the page's screen (screen), the speed (speed: null for the default pace) */
		final int[] screen;
		final Double mips;
		/** a 3D program's depth in a headset (manifest "stereo"; the default when not set) */
		Stereo stereo = Stereo.DEFAULT;
		/** the launcher's settings for this program (settings): its colours (bits, null: as the program asks), the System version
		 *  it is told (0x0755, null: the standard), the System's language ("English", "Japanese", null: the visitor's) and its
		 *  font substitutions ("original\treplacement") */
		Integer depth, systemVersion;
		/** a fat program's Processor setting (null: the standard, MacApp68k.fatRunsPowerPc) */
		Boolean powerPC;
		String language;
		List<String> fonts = new ArrayList<String>();
		/** Takes over what a page can follow of the program's Application Settings (null: none). The full depth is what a
		 *  portable program says when the user chose nothing: the player then picks it from the program, as the desktop does */
		Program settings(AppSettings s){
			if(s==null) return this;
			depth = s.depth!=null && s.depth<32 ? s.depth : null;
			systemVersion = s.systemVersion; language = s.language; powerPC = s.powerPC;
			fonts = new ArrayList<String>(s.fontSubstitutions);
			return this;
		}
		Program(String name, File hd, File program, File icon, int[] screen, Double mips){
			this.name = name; this.hd = hd; this.program = program; this.icon = icon; this.screen = screen; this.mips = mips;
		}
	}

	/**
	 * A 3D program's depth in a headset (VR-SPEC-ja.md §10, xr-classic.js): off (the screen big, the 3D flat), or how far
	 * apart the eyes see the far distance (strength: a share of the 3D's width), where the screen sits in the scene
	 * (convergence: the share of it behind the screen) and how far a near thing may come out of it (pop: a share of the width)
	 */
	static final class Stereo {
		static final Stereo DEFAULT = new Stereo(true, 0.02, 0.75, 0.02), OFF = new Stereo(false, 0.02, 0.75, 0.02);
		static final double MAX_STRENGTH = 0.05;
		final boolean on;
		final double strength, convergence, pop;
		Stereo(boolean on, double strength, double convergence, double pop){
			this.on = on;
			this.strength = Math.max(0, Math.min(MAX_STRENGTH, strength));
			this.convergence = Math.max(0, Math.min(1, convergence));
			this.pop = Math.max(0, Math.min(MAX_STRENGTH, pop));
		}
		String json(){
			if(!on) return "false";
			return String.format(Locale.ROOT, "{\"strength\": %.4f, \"convergence\": %.3f, \"pop\": %.4f}", strength, convergence, pop);
		}
	}

	/** Told what is being done: a file being copied, or a stage's own words (update(stage(words))) */
	interface Progress {
		void update(String what);
		static String stage(String words){ return STAGE+words; }
		String STAGE = "\u0001";
	}

	/** The web player's folder with the classic player in it (WebExport.playerFolder), or null */
	static File playerFolder(){
		File f = WebExport.playerFolder();
		return hasPlayer(f) ? f : null;
	}
	static boolean hasPlayer(File dir){
		if(dir==null || !new File(dir, PAGE).isFile()) return false;
		for(String n: PLAYER_FILES) if(!new File(dir, n).isFile()) return false;
		return true;
	}
	/** Whether the player folder has the 3D build (build.sh classic makes it) */
	static boolean has3d(File dir){
		if(dir==null) return false;
		for(String n: PLAYER_3D_FILES) if(!new File(dir, n).isFile()) return false;
		return true;
	}

	/** Why {@code program} cannot run in the browser (it needs QuickDraw 3D, OpenGL or Glide and the player has no 3D build, it has
	 *  neither 68K code nor a PowerPC fragment), or null when it can */
	static String refusal(File program){ return refusal(program, WebExport.playerFolder()); }
	static String refusal(File program, File player){
		try{
			ResourceFile68k rf = ResourceFile68k.open(program);
			if(isPowerPcOnly(rf)){ // (a fat one has its 68K code where the 3D is missing: runsPowerPc)
				String lib = imports3d(program, rf, true);
				if(lib!=null && !has3d(player)) return text("It needs {0}, which the browser does not have.", lib);
				return null;
			}
			if(rf.get(ResourceFile68k.fourcc("CODE"), 0)==null) return text("It has neither 68K code (CODE 0) nor PowerPC code: the browser cannot run it.");
			return null;
		}catch(IOException e){ return text("The application could not be read:")+" "+e.getMessage(); }
	}
	/**
	 * Whether the browser runs the program's PowerPC code: a PowerPC-only program's, and a fat one's as the desktop does (its
	 * Processor setting, else the standard) - but a fat one that cannot do without a 3D library runs its 68K code in a player
	 * without the 3D build.
	 */
	static boolean runsPowerPc(File program, Boolean setting, File player){
		try{
			ResourceFile68k rf = ResourceFile68k.open(program);
			if(PpcRuntime.applicationFragment(rf)==null) return false;
			if(MacApp68k.isPowerPcOnly(rf)) return true;
			return (setting!=null ? setting : MacApp68k.fatRunsPowerPc()) && (has3d(player) || imports3d(program, rf, true)==null);
		}catch(IOException e){ return false; }
	}
	/** A PowerPC-only application (its PowerPC fragment, no full set of 68K code) */
	static boolean isPowerPcOnly(ResourceFile68k rf){ return PpcRuntime.applicationFragment(rf)!=null && MacApp68k.isPowerPcOnly(rf); }
	static boolean isPowerPcOnly(File program){ try{ return isPowerPcOnly(ResourceFile68k.open(program)); }catch(IOException e){ return false; } }
	/** The libraries only the player's 3D build has (PpcLibraryParts3d), as the user knows them */
	static final java.util.Map<String,String> LIBRARIES_3D = new java.util.LinkedHashMap<>();
	static {
		for(String n: new String[]{"QuickDraw™ 3D","QuickDraw™ 3D RAVE","QuickDraw™ 3D Accelerator","QD3DViewerLib"}) LIBRARIES_3D.put(n, "QuickDraw 3D");
		for(String n: new String[]{"OpenGLLibrary","OpenGLUtility","OpenGLMemory"}) LIBRARIES_3D.put(n, "OpenGL");
		LIBRARIES_3D.put("3DfxGlideLib2.x", "3Dfx Glide"); // (drawn in Java there: the WebGL side has no Glide pipeline)
	}
	/**
	 * A 3D library the application's PowerPC code imports, or null. strongOnly: only one it cannot start without, imported by its
	 * own fragment or by a library in the same file that this one needs. Else one that any of its code can use: a program can
	 * keep the part that draws in a fragment of its own (Total Immersion Racing, Killing Time 1.3) or in a resource (AstroSquid's
	 * FutureBASIC code, REALbasic's plug-ins), which the main fragment only starts.
	 */
	static String imports3d(File program, ResourceFile68k rf, boolean strongOnly) throws IOException {
		PpcRuntime.FragmentEntry main = PpcRuntime.applicationFragment(rf);
		if(main==null) return null;
		byte[] data = Files.readAllBytes(program.toPath());
		List<PpcRuntime.FragmentEntry> own = new ArrayList<>();
		for(PpcRuntime.FragmentEntry e: PpcRuntime.fragmentEntries(rf)) if(e.architecture==main.architecture && e.where==1) own.add(e);
		if(strongOnly){
			if(main.where!=1) return null;
			List<PpcRuntime.FragmentEntry> needed = new ArrayList<>(List.of(main));
			for(int i=0; i<needed.size(); i++) for(Pef.Library lib: container(data, needed.get(i)).libraries){
				if(lib.weak()) continue;
				if(LIBRARIES_3D.containsKey(lib.name)) return LIBRARIES_3D.get(lib.name);
				for(PpcRuntime.FragmentEntry e: own) if(e.name.equals(lib.name) && !needed.contains(e)) needed.add(e);
			}
			return null;
		}
		for(PpcRuntime.FragmentEntry e: own){ String lib = library3d(data, e.offset, e.length); if(lib!=null) return lib; }
		for(ResourceFile68k.Resource r: rf.all()){
			if(r.length()<PEF_HEADER) continue;
			byte[] code = r.data();
			// (at the start, or after a header of the program's own: 64 bytes in FutureBASIC's, 32 in REALbasic's)
			for(int at=0; at<=PEF_SEARCH && at+PEF_HEADER<=code.length; at+=4) if(isPef(code, at)){
				String lib = library3d(code, at, 0);
				if(lib!=null) return lib;
				break;
			}
		}
		return null;
	}
	private static final int PEF_HEADER = 40, PEF_SEARCH = 256;
	private static boolean isPef(byte[] d, int at){ for(int i=0; i<8; i++) if(d[at+i]!="Joy!peff".charAt(i)) return false; return true; }
	private static Pef container(byte[] data, PpcRuntime.FragmentEntry e) throws IOException {
		return new Pef(data, e.offset, e.length==0 ? data.length-e.offset : e.length);
	}
	private static String library3d(byte[] data, int offset, int length){
		try{ for(Pef.Library lib: new Pef(data, offset, length).libraries) if(LIBRARIES_3D.containsKey(lib.name)) return LIBRARIES_3D.get(lib.name); }
		catch(IOException | RuntimeException e){ } // a damaged container, or 68K code: nothing the PowerPC side runs
		return null;
	}
	/** Whether the exported page gets the player's 3D build: a PowerPC program that imports one of its libraries (weakly
	 *  too: 3D Sokoban plays only when OpenGL is there) */
	static boolean uses3d(File program){ return uses3d(program, null); }
	/** setting: a fat program's Processor setting (null: the standard) */
	static boolean uses3d(File program, Boolean setting){
		try{ return runsPowerPc(program, setting, playerFolder()) && imports3d(program, ResourceFile68k.open(program), false)!=null; }
		catch(IOException e){ return false; }
	}
	/** A fat program: PowerPC and 68K code */
	static boolean isFat(File program){ return MacApp68k.isFatApplication(program); }

	/**
	 * The site for the program {@code p} in the new folder {@code out} (which must not be there), from the player files in
	 * {@code player}. Returns the folder.
	 */
	static File export(Program p, File player, File out, Progress progress) throws IOException {
		if(!hasPlayer(player)) throw new IOException(text("The web player is missing (Support Files/WebPlayer)."));
		File program = p.program;
		String why = refusal(program, player);
		if(why!=null) throw new IOException(why);
		boolean ppc = runsPowerPc(program, p.powerPC, player), with3d = ppc && has3d(player) && imports3d(program, ResourceFile68k.open(program), false)!=null;
		String wasm = with3d ? CLASSIC_3D_WASM : CLASSIC_WASM;
		File part = new File(out.getParentFile(), "."+out.getName()+".part");
		WebExport.deleteTree(part.toPath());
		try{
			part.mkdirs();
			if(progress!=null) progress.update(text("the web player"));
			Files.copy(new File(player, PAGE).toPath(), new File(part, "index.html").toPath());
			for(String n: PLAYER_FILES) if(!(with3d && n.equals(CLASSIC_WASM))) Files.copy(new File(player, n).toPath(), new File(part, n).toPath());
			if(with3d) for(String n: PLAYER_3D_FILES) Files.copy(new File(player, n).toPath(), new File(part, n).toPath());
			if(new File(player, XR_JS).isFile()) Files.copy(new File(player, XR_JS).toPath(), new File(part, XR_JS).toPath());
			// (the players come Brotli-compressed: worker.js unpacks them with this where the browser cannot, WebExport.UNBROTLI)
			if(new File(player, WebExport.UNBROTLI).isFile()) Files.copy(new File(player, WebExport.UNBROTLI).toPath(), new File(part, WebExport.UNBROTLI).toPath());
			if(p.icon!=null && p.icon.isFile()) Files.copy(p.icon.toPath(), new File(part, "icon.png").toPath());
			long[] zipped = zip(p.hd, new File(part, ZIP), progress);
			// a PowerPC program's code compiled ahead of time into the page's player (the prebuilt one interprets it)
			Compiled compiled = ppc ? compilePowerPc(p.hd, program, player, new File(part, wasm), with3d, progress) : null;
			boolean added = new File(part, COMPILED).isFile();
			String app = "/"+HD+"/"+nfc(p.hd.getAbsoluteFile().toPath().relativize(program.getAbsoluteFile().toPath()).toString().replace(File.separatorChar, '/'));
			String json = manifest(p, app, isFat(program), ppc, p.screen, p.mips, (int)zipped[0], zipped[1], with3d, added);
			Files.write(new File(part, MANIFEST).toPath(), json.getBytes(StandardCharsets.UTF_8));
			Files.write(new File(part, README).toPath(), readme(p.name, isFat(program), ppc, compiled, with3d, added).getBytes(StandardCharsets.UTF_8));
			List<String> problems = check(part);
			if(!problems.isEmpty()) throw new IOException(text("The exported folder is not complete:")+" "+String.join("; ", problems));
			Files.move(part.toPath(), out.toPath());
		}catch(IOException | RuntimeException e){
			WebExport.deleteTree(part.toPath());
			throw e;
		}
		return out;
	}

	// ------------------------------------------------------------------ PowerPC code compiled ahead of time

	/** What compilePowerPc did */
	static final class Compiled {
		int sections, regions, instructions;
		/** null: the page's player has the code compiled; else why it has not (the prebuilt player interprets it) */
		String failure;
		long millis;
		boolean cached;
		@Override public String toString(){ return failure!=null ? "not compiled: "+failure : instructions+" instructions, "+regions+" regions, "+sections+" sections"+(cached?" (cached player)":"")+", "+millis+" ms"; }
	}
	/**
	 * -Dhz.classic.aot=false: the prebuilt player (interpreted PowerPC code); =teavm: the player built again with the code by
	 * the web compiler ({@link #buildWithTeaVM}: how it was done before {@link PpcWasmLink}, and what is tried when linking
	 * fails). -Dhz.classic.aotmax=N: instructions compiled at most, those in loops first. Linked, an instruction adds some 37
	 * bytes to the player and 9 to the download (MandelBrowser's whole 129,000: 4.8 MB and 1.2 MB, the player alone 21 MB and
	 * 3.4 MB), so that nearly every application is compiled whole.
	 */
	static final String AOT = System.getProperty("hz.classic.aot", "link");
	static final int LINK_MAX = Integer.getInteger("hz.classic.aotmax", 500_000);

	/**
	 * Compiles the PowerPC code sections of the program and of the other fragments on its disk (libraries beside it, their
	 * 'cfrg' members in data forks and resources) ahead of time ({@link PpcJit#compileAhead}), the program's own first, up to
	 * {@link #LINK_MAX} instructions, and puts them as WebAssembly functions into the file {@link #COMPILED} beside the page's
	 * player {@code wasm} ({@link PpcWasmLink}: about a second), which stays the prebuilt one (built by TeaVM it has the code
	 * in it). On any failure the prebuilt player interprets the code; null when compiling is turned off.
	 */
	static Compiled compilePowerPc(File hd, File program, File player, File wasm, Progress progress){ return compilePowerPc(hd, program, player, wasm, false, progress); }
	/** with3d: the code goes into the player's 3D build */
	static Compiled compilePowerPc(File hd, File program, File player, File wasm, boolean with3d, Progress progress){
		if(AOT.equals("false")) return null;
		Compiled out = new Compiled();
		long t0 = System.currentTimeMillis();
		try{
			if(progress!=null) progress.update(Progress.stage(text("Compiling the PowerPC code…")));
			List<byte[]> codes = codeSections(hd, program);
			if(AOT.equals("teavm")) buildWithTeaVM(codes, player, wasm, with3d, progress, out);
			else try{
				link(compileSections(codes, LINK_MAX), player, wasm, with3d, out);
			}catch(IOException | RuntimeException e){
				System.err.println("[web export] linking the PowerPC code failed: "+e);
				Files.deleteIfExists(new File(wasm.getParentFile(), COMPILED).toPath());
				out = new Compiled();
				if(WebAotBuild.available(player, true)) buildWithTeaVM(codes, player, wasm, with3d, progress, out); else out.failure = e.toString();
			}
		}catch(IOException | RuntimeException e){
			out.failure = e.toString();
		}finally{ out.millis = System.currentTimeMillis()-t0; }
		System.err.println("[web export] PowerPC code: "+out);
		return out;
	}

	/** The sections' regions for the prebuilt player, the page's {@code wasm}: {@link #COMPILED} beside it */
	private static void link(List<PpcWasmLink.Section> sections, File player, File wasm, boolean with3d, Compiled out) throws IOException {
		if(sections.isEmpty()){ out.failure = "no code to compile"; return; }
		byte[] module = Unbrotli.module(new File(player, with3d ? CLASSIC_3D_WASM : CLASSIC_WASM), new File(player, WebExport.UNBROTLI));
		PpcWasmLink.Result r = PpcWasmLink.link(module, sections);
		if(r.left>0) System.err.println("[web export] "+r.left+" regions are left to the interpreter: "+r.leftWhy);
		WebAotBuild.writeForPage(r.patch, new File(wasm.getParentFile(), COMPILED));
		out.sections = sections.size(); out.regions = r.regions; out.instructions = r.instructions;
	}

	/**
	 * The regions of the code sections compiled ahead of time, at most {@code max} instructions: those with loops first (what
	 * runs most is mostly in loops), the earlier sections' before the later ones', then the rest in order. Taking in what the
	 * loops call as well was slower for MandelBrowser: its loops call much code that seldom runs, which then filled the budget.
	 */
	static List<PpcWasmLink.Section> compileSections(List<byte[]> codes, int max){
		java.util.Map<Long, byte[]> different = new java.util.LinkedHashMap<>();
		for(byte[] code: codes) different.putIfAbsent(PpcAot.hash(code, 0, code.length), code);
		List<Long> hashes = new ArrayList<>(different.keySet());
		List<PpcWasmLink.Section> all = java.util.stream.IntStream.range(0, hashes.size()).parallel().mapToObj(i -> {
			byte[] code = different.get(hashes.get(i));
			return new PpcWasmLink.Section(hashes.get(i), code.length, PpcJit.compileAhead(code, "PpcAotR"+i+"_", Integer.MAX_VALUE));
		}).toList();
		int budget = max;
		java.util.Set<PpcJit.AotRegion> chosen = new java.util.HashSet<>();
		for(boolean loops: new boolean[]{true, false})
			for(PpcWasmLink.Section s: all)
				for(PpcJit.AotRegion r: s.regions)
					if((r.loops || !loops) && budget>=r.instructions && chosen.add(r)) budget -= r.instructions;
		List<PpcWasmLink.Section> out = new ArrayList<>();
		for(PpcWasmLink.Section s: all){
			List<PpcJit.AotRegion> regions = new ArrayList<>();
			for(PpcJit.AotRegion r: s.regions) if(chosen.contains(r)) regions.add(r);
			if(!regions.isEmpty()) out.add(new PpcWasmLink.Section(s.hash, s.length, regions));
		}
		return out;
	}

	// ---- the player built again with the code (TeaVM, the web compiler): when linking fails, or -Dhz.classic.aot=teavm

	/**
	 * Instructions compiled at most, fewer when the heap is small (aotBudget): TeaVM's memory and time grow with the code.
	 * MandelBrowser's whole 129,000 instructions took 3 minutes, did not fit in 2 GB of heap and made the player 15 MB larger;
	 * 30,000 (the regions with loops first) took 47 s and drew as fast as 60,000.
	 */
	static final int AOT_MAX = Integer.getInteger("hz.classic.aotmax", 30_000);
	/** The instructions this JVM's heap can build: TeaVM needed about 1.5 GB for the player alone and some 16 KB more per
	 *  compiled instruction (MandelBrowser: 30,000 built in 2 GB, 60,000 not in 1.5 GB); 0 when even the player would not fit */
	static int aotBudget(){
		long spare = Runtime.getRuntime().maxMemory() - (1536L<<20);
		return (int)Math.max(0, Math.min(AOT_MAX, spare/(16<<10)));
	}
	/** The class the classic player installs its compiled code with (src/ppc/runtime/PpcAotCode.java: none in the prebuilt player) */
	static final String AOT_CODE = "PpcAotCode";
	/** Regions per install method (a method's code stays far below 64 KB) */
	static final int REGIONS_PER_METHOD = 1500;

	/** Builds the classic player with the code into {@code wasm} (WebAotBuild.buildClassic; the player of the same code built
	 *  before comes from its cache) */
	private static void buildWithTeaVM(List<byte[]> codes, File player, File wasm, boolean with3d, Progress progress, Compiled out){
		if(!WebAotBuild.available(player, true)){ out.failure = "no web compiler"; return; }
		int budget = aotBudget();
		if(budget<=0){ out.failure = "not enough memory for the web compiler (Java heap "+(Runtime.getRuntime().maxMemory()>>20)+" MB)"; return; }
		java.util.Map<String, byte[]> classes = aotClasses(codes, budget, REGIONS_PER_METHOD, out);
		if(out.regions==0){ out.failure = "no code to compile"; return; }
		String building = text("Building the web player with the compiled code…");
		WebAotBuild.Outcome o = WebAotBuild.buildClassic(player, classes, wasm, with3d, (stage, done) -> {
			if(progress!=null) progress.update(Progress.stage(building+" "+Math.round(done*100)+"%"));
		});
		out.failure = o.failure; out.cached = o.cached;
	}

	/**
	 * The classes of the code sections compiled ahead of time (at most {@code max} instructions: compileSections): each
	 * region's, and the PpcAotCode whose install() calls PpcAotCode0.install(), PpcAotCode1.install()… - each lists {@code
	 * perClass} regions at most (PpcAot.section, then PpcAot.region for each; a class's constant pool holds 65535 entries).
	 * Counts go into out.
	 */
	static java.util.Map<String, byte[]> aotClasses(List<byte[]> codes, int max, int perClass, Compiled out){
		java.util.Map<String, byte[]> classes = new java.util.LinkedHashMap<>();
		List<JitClassFile> parts = new ArrayList<>();
		JitClassFile cf = null;
		JitClassFile.Code part = null;
		int inPart = 0;
		for(PpcWasmLink.Section s: compileSections(codes, max)){
			boolean announced = false;
			for(PpcJit.AotRegion r: s.regions){
				if(part==null || inPart>=perClass){
					if(part!=null){ part.op(JitClassFile.RETURN); part.finish(); }
					cf = new JitClassFile(AOT_CODE+parts.size(), "java/lang/Object"); parts.add(cf); part = cf.method(0x0008, "install", "()V"); inPart = 0; announced = false;
				}
				if(!announced){ part.lconst(s.hash); part.iconst(s.length); part.invokestatic("PpcAot", "section", "(JI)V"); announced = true; } // (again in the next class: PpcAot adds on)
				classes.put(r.name, r.bytes);
				part.op2(JitClassFile.NEW, cf.classRef(r.name)); part.op(JitClassFile.DUP); part.invokespecial(r.name, "<init>", "()V");
				part.ldc(cf.string(PpcAot.layout(r.entries, r.ranges)));
				part.invokestatic("PpcAot", "region", "(LPpcCode;Ljava/lang/String;)V");
				inPart++; out.regions++; out.instructions += r.instructions;
			}
			out.sections++;
		}
		if(part==null) return classes;
		part.op(JitClassFile.RETURN); part.finish();
		JitClassFile main = new JitClassFile(AOT_CODE, "java/lang/Object");
		JitClassFile.Code install = main.method(0x0008, "install", "()V");
		for(int i=0; i<parts.size(); i++){ install.invokestatic(AOT_CODE+i, "install", "()V"); classes.put(AOT_CODE+i, parts.get(i).toBytes()); }
		install.op(JitClassFile.RETURN); install.finish();
		classes.put(AOT_CODE, main.toBytes());
		return classes;
	}

	/** The plain code sections of the PowerPC fragments on the disk: the program's first, then the others' (files in name order) */
	static List<byte[]> codeSections(File hd, File program) throws IOException {
		List<byte[]> out = new ArrayList<>();
		addCodeSections(program, out);
		List<File> files = new ArrayList<>();
		listFiles(hd, files);
		for(File f: files) if(!f.equals(program)) addCodeSections(f, out);
		return out;
	}
	private static void listFiles(File dir, List<File> into){
		File[] list = dir.listFiles();
		if(list==null) return;
		java.util.Arrays.sort(list);
		for(File f: list){
			if(f.getName().startsWith(".")) continue;
			if(f.isDirectory()) listFiles(f, into); else if(f.isFile()) into.add(f);
		}
	}
	private static void addCodeSections(File f, List<byte[]> out){
		try{
			ResourceFile68k rf = ResourceFile68k.open(f);
			byte[] data = null;
			for(PpcRuntime.FragmentEntry e: PpcRuntime.fragmentEntries(rf)){
				if(e.architecture!=PpcRuntime.ARCH_PPC) continue;
				Pef pef;
				if(e.where==1){
					if(data==null) data = PpcRuntime.dataFork(f);
					pef = new Pef(data, e.offset, e.length==0 ? data.length-e.offset : e.length);
				}else if(e.where==2){
					ResourceFile68k.Resource r = rf.get(e.offset, (short)e.length);
					if(r==null) continue;
					byte[] d = r.data();
					pef = new Pef(d, 0, d.length);
				}else continue;
				for(int i=0; i<pef.sections.length; i++){ byte[] c = pef.codeBytes(i); if(c!=null) out.add(c); }
			}
		}catch(IOException | RuntimeException e){
			// (not a program or library the player loads PowerPC code from)
		}
	}

	/** The distribution's id (what the page keeps its saved files under, IndexedDB): the same for the same program exported
	 *  again (its name, where it is on the disk and its creator), so a new export keeps what visitors saved */
	static String stableId(String name, String appPath, int creator){
		try{
			java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
			byte[] d = md.digest((name+"\n"+appPath+"\n"+Integer.toHexString(creator)).getBytes(StandardCharsets.UTF_8));
			StringBuilder s = new StringBuilder("hz-");
			for(int i=0; i<12; i++) s.append(String.format(Locale.ROOT, "%02x", d[i]&255));
			return s.toString();
		}catch(java.security.NoSuchAlgorithmException e){ throw new IllegalStateException(e); }
	}

	/** The program's screen setting (Application Settings: "640x480"), else 640 x 480; within what a page may have */
	static int[] screen(String v){
		int w = 640, h = 480;
		if(v!=null){
			java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d+)\\s*[x×]\\s*(\\d+)\\s*$").matcher(v);
			if(m.matches()){ w = Integer.parseInt(m.group(1)); h = Integer.parseInt(m.group(2)); }
		}
		return new int[]{Math.max(MIN_W, Math.min(MAX_W, w)), Math.max(MIN_H, Math.min(MAX_H, h))};
	}

	/** The program's speed setting (Application Settings) as the page's "mips": a fixed rate, 0 for "as fast as it goes" (real
	 *  speed off), null for the default pace (the real machine: a 68040, a G3 iMac for PowerPC programs) */
	static Double speed(Double mips, Boolean realSpeed){
		if(mips!=null && mips>0) return mips;
		if(Boolean.FALSE.equals(realSpeed)) return 0.0;
		return null;
	}

	static String manifest(Program p, String app, boolean fat, boolean ppc, int[] screen, Double mips, int files, long bytes){ return manifest(p, app, fat, ppc, screen, mips, files, bytes, false, false); }
	static String manifest(Program p, String app, boolean fat, boolean ppc, int[] screen, Double mips, int files, long bytes, boolean with3d, boolean added){
		File program = p.program;
		StringBuilder j = new StringBuilder("{\n");
		j.append("  \"format\": ").append(FORMAT).append(",\n");
		j.append("  \"id\": ").append(json(stableId(p.name, app, FinderInfo68k.creator(program)))).append(",\n");
		j.append("  \"name\": ").append(json(p.name)).append(",\n");
		j.append("  \"app\": ").append(json(app)).append(",\n");
		j.append("  \"boot\": ").append(json("/"+HD)).append(",\n");
		j.append("  \"cpu\": ").append(json(ppc ? "ppc" : "68k")).append(",\n"); // (the code it runs: a fat program has both)
		if(fat) j.append("  \"fat\": true,\n");
		if(with3d) j.append("  \"wasm\": ").append(json(CLASSIC_3D_WASM)).append(",\n"); // (the player's 3D build: QuickDraw 3D, RAVE, OpenGL, Glide)
		if(added) j.append("  \"compiled\": ").append(json(COMPILED)).append(",\n"); // (the program's PowerPC code for that player)
		if(with3d) j.append("  \"stereo\": ").append((p.stereo!=null ? p.stereo : Stereo.DEFAULT).json()).append(",\n"); // (a headset's depth: xr-classic.js)
		j.append("  \"screen\": {\"width\": ").append(screen[0]).append(", \"height\": ").append(screen[1]).append("},\n");
		if(mips!=null) j.append("  \"mips\": ").append(mips==Math.rint(mips) ? String.valueOf(mips.longValue()) : String.valueOf(mips)).append(",\n"); // (the program's speed; 0: unpaced)
		if(p.depth!=null) j.append("  \"depth\": ").append(p.depth).append(",\n"); // (the program's colours: bits)
		if(p.systemVersion!=null) j.append("  \"system\": ").append(json(String.format(Locale.ROOT, "%04x", p.systemVersion))).append(",\n"); // (the System version it is told: "0755")
		if(p.language!=null) j.append("  \"language\": ").append(json(p.language)).append(",\n");
		if(!p.fonts.isEmpty()){ // (fonts drawn in another one: "original\treplacement")
			StringBuilder f = new StringBuilder();
			for(String pair: p.fonts) f.append(f.length()==0 ? "" : ", ").append(json(pair));
			j.append("  \"fonts\": [").append(f).append("],\n");
		}
		j.append("  \"zip\": ").append(json(ZIP)).append(",\n");
		j.append("  \"zipFiles\": ").append(files).append(",\n");
		j.append("  \"zipBytes\": ").append(bytes).append(",\n");
		j.append("  \"created\": ").append(json(java.time.OffsetDateTime.now().withNano(0).toString())).append(",\n");
		j.append("  \"createdBy\": ").append(json(HZ.AppName+" "+HZ.longVersion)).append("\n");
		return j.append("}\n").toString();
	}
	static String json(String s){
		StringBuilder b = new StringBuilder("\"");
		for(char c: s.toCharArray()){
			if(c=='"' || c=='\\') b.append('\\').append(c);
			else if(c<0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int)c));
			else b.append(c);
		}
		return b.append('"').toString();
	}
	/** Names as the Mac had them: composed (macOS gives some names decomposed; the player's files match names exactly) */
	static String nfc(String s){ return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC); }

	/** app.zip: every file and folder of hd as "HyperZebra HD/…" (the "._name" forks with them); {entries, bytes} */
	static long[] zip(File hd, File zip, Progress progress) throws IOException {
		long[] n = new long[2];
		try(java.util.zip.ZipOutputStream z = ParallelDeflater.zip(new java.io.BufferedOutputStream(Files.newOutputStream(zip.toPath())))){
			zipTree(hd, HD+"/", z, n, progress);
		}
		return n;
	}
	private static void zipTree(File dir, String prefix, java.util.zip.ZipOutputStream z, long[] n, Progress progress) throws IOException {
		File[] list = dir.listFiles();
		if(list==null) return;
		java.util.Arrays.sort(list);
		for(File f: list){
			String name = nfc(f.getName());
			if(name.equals(".DS_Store")) continue;
			if(f.isDirectory()){
				z.putNextEntry(new java.util.zip.ZipEntry(prefix+name+"/")); z.closeEntry(); n[0]++;
				zipTree(f, prefix+name+"/", z, n, progress);
			}else if(f.isFile()){
				if(progress!=null && !name.startsWith("._")) progress.update(name);
				java.util.zip.ZipEntry e = new java.util.zip.ZipEntry(prefix+name);
				e.setTime(f.lastModified());
				z.putNextEntry(e);
				n[1] += Files.copy(f.toPath(), z);
				z.closeEntry(); n[0]++;
			}
		}
	}

	/** What is wrong with an exported folder (empty: nothing): its files, its manifest, app.zip read back */
	static List<String> check(File site){
		List<String> r = new ArrayList<String>();
		for(String n: new String[]{"index.html", MANIFEST, ZIP, README}) if(!new File(site, n).isFile()) r.add(n+" missing");
		if(!r.isEmpty()) return r;
		try{
			String m = new String(Files.readAllBytes(new File(site, MANIFEST).toPath()), StandardCharsets.UTF_8);
			boolean with3d = m.matches("(?s).*\"wasm\"\\s*:\\s*\""+java.util.regex.Pattern.quote(CLASSIC_3D_WASM)+"\".*");
			for(String n: PLAYER_FILES) if(!(with3d && n.equals(CLASSIC_WASM)) && !new File(site, n).isFile()) r.add(n+" missing");
			if(with3d) for(String n: PLAYER_3D_FILES) if(!new File(site, n).isFile()) r.add(n+" missing");
			if(m.contains("\"compiled\"") && !new File(site, COMPILED).isFile()) r.add(COMPILED+" missing");
			if(!r.isEmpty()) return r;
			String app = field(m, "app");
			long files = Long.parseLong(number(m, "zipFiles")), bytes = Long.parseLong(number(m, "zipBytes"));
			long seenFiles = 0, seenBytes = 0;
			boolean appThere = false, forkThere = false;
			java.util.Set<String> names = new java.util.HashSet<String>();
			try(java.util.zip.ZipFile z = new java.util.zip.ZipFile(new File(site, ZIP), StandardCharsets.UTF_8)){
				for(java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); en.hasMoreElements();){
					java.util.zip.ZipEntry e = en.nextElement();
					String name = e.getName();
					seenFiles++;
					if(!name.startsWith(HD+"/") || name.contains("..") || name.contains("\\")) r.add("a name not allowed in app.zip: "+name);
					if(!names.add(name.toLowerCase(Locale.ROOT))) r.add("a name twice in app.zip: "+name);
					if(!e.isDirectory()) seenBytes += e.getSize();
					if(("/"+name).equals(app)) appThere = true;
					int slash = app.lastIndexOf('/');
					if(("/"+name).equals(app.substring(0, slash+1)+"._"+app.substring(slash+1))) forkThere = true;
				}
			}
			if(!appThere) r.add("the application is not in app.zip: "+app);
			if(!forkThere) r.add("the application's resource fork (._name) is not in app.zip");
			if(seenFiles!=files || seenBytes!=bytes) r.add("app.zip holds "+seenFiles+" entries, "+seenBytes+" bytes; the manifest says "+files+", "+bytes);
		}catch(IOException | RuntimeException e){ r.add("cannot read back: "+e); }
		return r;
	}
	private static String field(String json, String key){
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\""+key+"\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
		if(!m.find()) throw new IllegalArgumentException("no "+key+" in the manifest");
		return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
	}
	private static String number(String json, String key){
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("\""+key+"\"\\s*:\\s*(\\d+)").matcher(json);
		if(!m.find()) throw new IllegalArgumentException("no "+key+" in the manifest");
		return m.group(1);
	}

	static String readme(String name, boolean fat, boolean ppc, Compiled compiled, boolean with3d, boolean added){
		String wasm = with3d ? CLASSIC_3D_WASM : CLASSIC_WASM;
		List<String> l = new ArrayList<String>(List.of(
			"This folder runs "+name+" (a classic Macintosh application) in a web browser: HyperZebra's classic player.",
			"",
			"Putting it on the web",
			"- Upload the whole folder to a web server (HTTPS) and open index.html there. Any static host works, in a",
			"  subfolder too (GitHub Pages, Netlify, Cloudflare Pages, a plain web server).",
			"- Opened from the disk (file://) it does not run: browsers do not run its worker and WebAssembly from files.",
			"  To try it on your own computer: open a terminal in this folder, run  python3 -m http.server 8000",
			"  and open http://localhost:8000/ in the browser (or use \"Try in Browser\" in HyperZebra).",
			"- The player needs cross-origin isolation (SharedArrayBuffer). Where you can set headers, send",
			"    Cross-Origin-Opener-Policy: same-origin",
			"    Cross-Origin-Embedder-Policy: require-corp",
			"  for the folder's files. Without them sw.js gives the page that isolation: the page reloads once the first time.",
			"  The page must be opened directly (not inside another site's frame).",
			"- Needs a recent desktop browser with WebAssembly GC: Chrome or Edge 119, Firefox 120, Safari 18.2 or later.",
			"- Everything in app.zip can be downloaded by anyone who opens the page: the application and every file chosen",
			"  with it. Put only what you may give away there.",
			"",
			"What visitors can do",
			"- Start, Stop (ends the application even when it hangs) and Restart. The application's windows, menus and dialogs",
			"  are drawn on the page; mouse, keyboard and sound work.",
			"- Text copied in the application can be pasted elsewhere, and Command-V (Control-V) brings in text copied elsewhere.",
			"  Printing opens the browser's print dialog. A game played by moving the mouse (a view that turns with it) holds the",
			"  pointer on its screen; Escape lets it go.",
			"- The documents, preferences and folders the application saves are kept in that browser for this site",
			"  (IndexedDB), and are there again on the next visit. A second tab with the same application runs without saving.",
			"- The \"…\" menu: \"Download changed files\" gives those files as a ZIP (resource forks as __MACOSX/…/._name,",
			"  which the Mac's Archive Utility puts back); \"Bring in a file…\" puts a file from the computer into the",
			"  application's folder (its data only) for the next start; \"Erase what this browser saved\" starts afresh.",
			"- Exporting the same application again keeps what visitors saved (manifest.json \"id\"; change it to start afresh).",
			"- index.html?figures shows start-up times and frames a second; ?keep=0 saves nothing; ?reset forgets what was saved.",
			""));
		if(fat) l.addAll(List.of("- The application has PowerPC and 68K code: the browser runs its "+(ppc ? "PowerPC" : "68K")+" code.", ""));
		if(with3d) l.addAll(List.of("- The application uses QuickDraw 3D, RAVE or OpenGL: the page's player has them, drawn by the computer's graphics",
			"  card through WebGL 2 (in the player alone, much slower, where the browser has no WebGL 2).",
			"- In a headset's browser (Meta Quest, Apple Vision Pro) the page has a VR button: the screen big in front of you,",
			"  the 3D with depth (each eye's own picture). The controller or the hand points and clicks, the stick gives the",
			"  arrow keys, A Space and B Return; the stick with the grip held changes the depth (kept in that browser).",
			"  manifest.json \"stereo\": strength (how deep, a share of the 3D's width, 0-0.05), convergence (0-1: how much",
			"  of the scene is behind the screen), pop (how far near things come out); false: no depth.",
			"  index.html?stereo=preview shows the right eye's picture beside the screen, without a headset.", ""));
		if(compiled!=null && compiled.failure==null) l.addAll(List.of("- The application's PowerPC code ("+compiled.instructions+" instructions in "+compiled.sections+" code sections) was compiled",
			"  into "+(added ? COMPILED : wasm)+" when it was exported: it runs at about the speed of HyperZebra's own compiler. Code",
			"  the application loads or makes later runs on the player's interpreter.", ""));
		else if(compiled!=null) l.addAll(List.of("- The application's PowerPC code runs on the player's interpreter (compiling it failed: "+compiled.failure+").", ""));
		l.addAll(List.of(
			"Not yet",
			"- CarbonLib's HTML rendering and URL Access, disk images, several applications side by side, networking from the",
			"  application.",
			"",
			"Files",
			"- index.html, player.js, worker.js, sw.js: the page and its scripts; xr-classic.js: the page in a headset",
			"- "+wasm+": the player (HyperZebra's 68K Macintosh, built with TeaVM); wasm-gc-runtime.min.js: TeaVM's",
			"  runtime (Apache License 2.0, TeaVM-LICENSE.txt)"+(with3d ? "; gpu3d.js: its WebGL 2 side" : ""),
			"  ("+wasm+" is compressed - "+(compiled!=null && compiled.failure==null && !added ? "gzip" : "Brotli")+" - and unpacked by the page: unbrotli.js where the browser cannot)"));
		if(added) l.add("- "+COMPILED+": the application's PowerPC code compiled for that player; keep the two files of one export together");
		l.addAll(List.of(
			"- app.zip: the disk \""+HD+"\" with the application; manifest.json: what to run and the screen size",
			""));
		return String.join("\n", l);
	}

	private static String text(String s){ return International.t(s); }
	private static String text(String s, Object... a){ return International.t(s, a); }
}
