import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PowerPC code compiled ahead of time, for the browser's player (which cannot make classes at run time): "Export as
 * Application…" for the web compiles the program's code sections with the JIT's code generator ({@link
 * PpcJit#compileAhead}) and builds the classes into the page's player-classic.wasm, with a {@link PpcAotCode} of its own
 * that lists them ({@link #section}, {@link #region}). When a fragment is loaded ({@link #placed}) and one of its code
 * sections holds exactly the bytes that were compiled (its length and a 64-bit hash), the regions of that section become
 * entries at the place it was loaded at: the classes are relocatable ({@link PpcCode#base}).
 * <p>
 * Everything else - code of other fragments, code the program makes, an entry no region has - runs on the decoded-block
 * interpreter ({@link PpcBlocks}), as without compiled code; the two can take turns at any instruction, as the desktop's JIT
 * and interpreter do. Code that changes under a region drops the region (the memory marks the lines of its code, as for the
 * blocks); a store by which a region drops itself stops it ({@link PpcCode.Changed}) and the interpreter does the store
 * again. No locks: the browser's player runs one thread.
 */
final class PpcAot implements M68kMemory.CodeListener, PpcCpu.Jit {
	// ------------------------------------------------------------------ what the export compiled

	/** A code section compiled ahead of time */
	static final class Section {
		final long hash;final int length;final List<Region> regions=new ArrayList<Region>();
		Section(long hash,int length){this.hash=hash;this.length=length;}
	}
	/** One compiled region: its code, entries and code ranges as offsets in its section */
	static final class Region {
		final PpcCode code;final int[] entries,ranges;
		/** Where it is placed now (an instance runs at one place at a time), or null */
		PpcAot placedIn;int id;
		Region(PpcCode code,int[] entries,int[] ranges){this.code=code;this.entries=entries;this.ranges=ranges;}
		boolean overlaps(long from,long to){int b=code.base+PpcJit.AOT_ORIGIN;for(int i=0;i<ranges.length;i+=2)if(from<((b+ranges[i+1])&0xffffffffL)&&to>((b+ranges[i])&0xffffffffL))return true;return false;}
	}
	/** The sections by length (several may share one) */
	private static final Map<Integer,List<Section>> SECTIONS=new HashMap<Integer,List<Section>>();
	private static Section adding;
	/** -Dhzppc.aot=false: the compiled code is not used (the interpreter alone, to compare) */
	private static final boolean OFF="false".equals(System.getProperty("hzppc.aot"));
	/** -Dhzppc.jittrace=true: sections placed, regions dropped (not PpcJit.TRACE: PpcJit is not in the browser's player) */
	private static final boolean TRACE=Boolean.getBoolean("hzppc.jittrace");

	/** PpcAotCode.install: the next regions are those of the code section of these bytes */
	static void section(long hash,int length){
		List<Section> l=SECTIONS.computeIfAbsent(length,k->new ArrayList<Section>(1));
		for(Section s:l)if(s.hash==hash){adding=s;return;} // (the regions of a large section come from several install classes)
		adding=new Section(hash,length);l.add(adding);
	}
	private static boolean installed;
	/** ClassicPlayer.setUp: the export's compiled code (PpcAotCode), once for the player's life */
	static void install(){if(!installed){installed=true;PpcAotCode.install();}}
	/**
	 * PpcAotCode.install: a region of the last section. {@code layout} holds the number of entries, the number of range
	 * bounds, then each entry and bound as an offset from the section's start in words, in two chars (high, low).
	 */
	static void region(PpcCode code,String layout){
		int ne=layout.charAt(0),nr=layout.charAt(1);int[] e=new int[ne],r=new int[nr];
		for(int i=0;i<ne;i++)e[i]=word(layout,2+2*i);
		for(int i=0;i<nr;i++)r[i]=word(layout,2+2*ne+2*i);
		region(code,e,r);
	}
	/** A region of the last section: its entries and range bounds as offsets from the section's start (the linked player's
	 *  table, tools/wasm-core/web-src/WebPpcLink) */
	static void region(PpcCode code,int[] entries,int[] ranges){adding.regions.add(new Region(code,entries,ranges));}
	private static int word(String s,int at){return (s.charAt(at)<<16|s.charAt(at+1))<<2;}
	/** The layout string of {@link #region} */
	static String layout(int[] entries,int[] ranges){
		StringBuilder b=new StringBuilder();b.append((char)entries.length).append((char)ranges.length);
		for(int v:entries)b.append((char)(v>>>18)).append((char)((v>>>2)&0xffff));
		for(int v:ranges)b.append((char)(v>>>18)).append((char)((v>>>2)&0xffff));
		return b.toString();
	}
	/** Whether the player has any compiled code */
	static boolean any(){return !OFF&&!SECTIONS.isEmpty();}

	/** The hash a compiled section is known by: 64-bit FNV-1a over its bytes */
	static long hash(byte[] b,int from,int length){
		long h=0xcbf29ce484222325L;
		for(int i=from,end=from+length;i<end;i++){h^=b[i]&0xff;h*=0x100000001b3L;}
		return h;
	}

	// ------------------------------------------------------------------ one address space

	final M68kMemory memory;final PpcBlocks blocks;
	private static final int CACHE_BITS=16,CACHE_MASK=(1<<CACHE_BITS)-1;
	/** Direct-mapped cache of entries (key 1: empty); MISS: no region enters there */
	private final int[] cacheKey=new int[1<<CACHE_BITS];private final PpcCode[] cacheCode=new PpcCode[1<<CACHE_BITS];
	private static final PpcCode MISS=new PpcCode(){@Override int run(PpcCpu cpu){return -1;}};
	private final Map<Integer,Region> entries=new HashMap<Integer,Region>();
	/** Live regions by id, and by the 64-byte lines of their code ({id, 0} pairs) */
	private final List<Region> live=new ArrayList<Region>();
	private final PpcBlocks.Lines byLine=new PpcBlocks.Lines();
	private long dropped,placedSections,runs;private int nextId=1;
	private final Map<Integer,Region> byId=new HashMap<Integer,Region>();

	private PpcAot(M68kMemory memory){
		this.memory=memory;
		blocks=PpcBlocks.attach(memory,null);blocks.owner=this;
		java.util.Arrays.fill(cacheKey,1);
		memory.setCodeListener(this);
	}
	/** The compiled code of {@code memory}'s address space (one per space) */
	static PpcAot of(M68kMemory memory){return memory.codeListener() instanceof PpcAot?(PpcAot)memory.codeListener():new PpcAot(memory);}
	/** PpcHost.attachJit in the browser when the player has compiled code */
	static PpcAot attach(M68kMemory memory,PpcCpu cpu){return of(memory);}

	/**
	 * A code section of {@code length} bytes was loaded at {@code address} (PpcRuntime, after the relocations): when it holds the
	 * bytes of a compiled section, that section's regions enter there.
	 */
	static void placed(M68kMemory memory,int address,int length){
		if(!any()||length<=0)return;
		List<Section> l=SECTIONS.get(length);
		if(l==null){if(TRACE)System.err.println("[ppc aot] no compiled section of "+length+" bytes (at $"+Integer.toHexString(address)+")");return;}
		int p=memory.physical(address);byte[] m=memory.raw();
		if(p!=address||p<0||p>m.length-length)return;
		long h=hash(m,p,length);
		for(Section s:l)if(s.hash==h){of(memory).install(s,address);return;}
		if(TRACE)System.err.println("[ppc aot] code section at $"+Integer.toHexString(address)+" ("+length+" bytes) is not the one compiled");
	}
	private void install(Section s,int address){
		int base=address-PpcJit.AOT_ORIGIN;byte[] marks=memory.codeMarks();int n=0;
		for(Region r:s.regions){
			if(r.placedIn!=null)continue; // (the same section placed twice: the second runs interpreted)
			r.code.base=base;r.placedIn=this;r.id=nextId++;byId.put(r.id,r);live.add(r);n++;
			for(int e:r.entries)entries.put(address+e,r);
			int lastLine=-1;
			for(int i=0;i<r.ranges.length;i+=2){
				int first=Math.max(0,address+r.ranges[i]-3)>>>M68kMemory.CODE_SHIFT,last=(address+r.ranges[i+1]-1)>>>M68kMemory.CODE_SHIFT;
				for(int line=Math.max(first,lastLine+1);line<=last;line++){byLine.add(line,r.id,0);if(marks!=null&&line<marks.length)marks[line]=1;}
				lastLine=Math.max(lastLine,last);
			}
		}
		java.util.Arrays.fill(cacheKey,1);java.util.Arrays.fill(cacheCode,null);
		placedSections++;
		if(TRACE)System.err.println("[ppc aot] "+n+" regions at $"+Integer.toHexString(address)+" ("+s.length+" bytes)"); // (no printf: TeaVM's %n fails)
	}

	/** Whether compiled code lies in the 64-byte line (PpcBlocks keeps its mark) */
	boolean holds(int line){return byLine.get(line)!=null;}

	private PpcCode lookup(int pc){
		Region r=entries.get(pc);PpcCode c=r!=null?r.code:MISS;
		int slot=(pc>>>2)&CACHE_MASK;cacheKey[slot]=pc;cacheCode[slot]=c;
		return c;
	}

	// ------------------------------------------------------------------ running

	/** PpcCpu.execute: the compiled regions where they enter, the decoded blocks elsewhere (see PpcJit.execute) */
	@Override public boolean execute(PpcCpu cpu) throws M68kException {
		int[] keys=cacheKey;PpcCode[] codes=cacheCode;
		cpu.jitThread=Thread.currentThread();activeCpu=cpu;
		for(;;){
			int at=cpu.pc;
			if(at==PpcCpu.RETURN_SENTINEL)return true;
			int slot=(at>>>2)&CACHE_MASK;
			PpcCode code=keys[slot]==at?codes[slot]:lookup(at);
			if(code!=MISS){
				long before=cpu.instructions;
				cpu.jitStop=PpcCpu.POLL_INTERVAL-(int)(before&(PpcCpu.POLL_INTERVAL-1));
				cpu.pcHistory[cpu.pcHistoryPos++&(PpcCpu.PC_HISTORY-1)]=at;
				cpu.jitRunning=code;
				int n;
				try{n=code.run(cpu);}finally{cpu.jitRunning=null;}
				runs++;
				if(cpu.pc==0||(cpu.pc&3)!=0)cpu.pcHistory[cpu.pcHistoryPos++&(PpcCpu.PC_HISTORY-1)]=cpu.jitBranch;
				if(n>=0){
					cpu.instructions+=n;
					if(((before^cpu.instructions)&-PpcCpu.POLL_INTERVAL)!=0){if(cpu.scheduler!=null)cpu.scheduler.poll(cpu);return false;}
					continue;
				}
				if(n<-1){ // stopped before an instruction the interpreter runs (a failed access fails again, for real)
					cpu.instructions+=-2-n;
					boolean due=((before^cpu.instructions)&-PpcCpu.POLL_INTERVAL)!=0;
					if(cpu.blockStep(blocks))return false;
					if(due){if(cpu.scheduler!=null)cpu.scheduler.poll(cpu);return false;}
					continue;
				}
			}
			if(TRACE)missed(at);
			if(cpu.blockStep(blocks))return false;
		}
	}
	/** -Dhzppc.jittrace: where the interpreter runs most (code no region enters), every 200,000 blocks */
	private final Map<Integer,int[]> misses=new HashMap<Integer,int[]>();private int missCount;
	private void missed(int at){
		misses.computeIfAbsent(at,k->new int[1])[0]++;
		if(++missCount<200000)return;
		List<Map.Entry<Integer,int[]>> l=new ArrayList<Map.Entry<Integer,int[]>>(misses.entrySet());
		l.sort((a,b)->b.getValue()[0]-a.getValue()[0]);
		StringBuilder b=new StringBuilder("[ppc aot] interpreted most:");
		for(int i=0;i<Math.min(12,l.size());i++){int pc=l.get(i).getKey();b.append(" $").append(Integer.toHexString(pc)).append("x").append(l.get(i).getValue()[0]);
			try{b.append("(").append(Integer.toHexString(memory.readLong(pc))).append(")");}catch(M68kCpuException e){}}
		System.err.println(b);misses.clear();missCount=0;
	}

	// ------------------------------------------------------------------ code that changes

	private boolean runningDropped;
	@Override public void codeWritten(int address,int length){
		blocks.codeWritten(address,length);
		long from=address&0xffffffffL,to=from+Math.max(1,length);
		int first=(int)(from>>>M68kMemory.CODE_SHIFT),last=(int)((to-1)>>>M68kMemory.CODE_SHIFT);
		for(int line=first;line<=last;line++){
			int[] ids=byLine.get(line);if(ids==null)continue;
			int hits=0;int[] hit=null;
			for(int k=0,n=ids[0];k<n;k++){Region r=byId.get(ids[2*k+1]);if(r!=null&&r.overlaps(from,to)){if(hit==null)hit=new int[n];hit[hits++]=r.id;}}
			for(int k=0;k<hits;k++){Region r=byId.get(hit[k]);if(r!=null)drop(r);}
		}
		if(runningDropped){runningDropped=false;throw PpcCode.Changed.INSTANCE;}
	}
	private void drop(Region r){
		byId.remove(r.id);live.remove(r);r.placedIn=null;dropped++;
		int address=r.code.base+PpcJit.AOT_ORIGIN;
		for(int e:r.entries){int at=address+e;entries.remove(at,r);int slot=(at>>>2)&CACHE_MASK;if(cacheKey[slot]==at){cacheKey[slot]=1;cacheCode[slot]=null;}}
		byte[] marks=memory.codeMarks();int lastLine=-1;
		for(int i=0;i<r.ranges.length;i+=2){
			int first=Math.max(0,address+r.ranges[i]-3)>>>M68kMemory.CODE_SHIFT,last=(address+r.ranges[i+1]-1)>>>M68kMemory.CODE_SHIFT;
			for(int line=Math.max(first,lastLine+1);line<=last;line++){
				byLine.remove(line,r.id);
				if(byLine.get(line)==null&&!blocks.holds(line)&&marks!=null&&line<marks.length)marks[line]=0;
			}
			lastLine=Math.max(lastLine,last);
		}
		if(TRACE)System.err.println("[ppc aot] dropped region $"+Integer.toHexString(address+(r.entries.length>0?r.entries[0]:0)));
		if(activeCpu!=null&&activeCpu.jitRunning==r.code)runningDropped=true; // its own store: it stops there
	}
	/** The CPU running code of this space (the browser's player runs one) */
	private PpcCpu activeCpu;

	@Override public void invalidate(int address,int length){if(length>0)codeWritten(memory.physical(address),length);}
	@Override public void clear(){
		for(Region r:new ArrayList<Region>(live))drop(r);
		runningDropped=false;
		blocks.clear();
		if(memory.codeListener()==this)memory.setCodeListener(null);
	}
	@Override public String statistics(){return "compiled ahead of time: "+live.size()+" regions in "+placedSections+" sections ("+dropped+" dropped, "+runs+" runs); "+blocks.statistics();}
	@Override public long droppedCount(){return dropped;}
}
