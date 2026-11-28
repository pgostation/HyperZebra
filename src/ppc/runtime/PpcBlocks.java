import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The PowerPC interpreter's cache of decoded code (the browser's player, which has no JIT): the instruction words of a run of
 * code from an entry address up to its first unconditional transfer (b, bclr/bcctr and the other opcode-19 instructions, sc,
 * a host gate) or {@link #MAX} instructions, kept by entry. {@link PpcCpu#executeBlocks} runs them with {@link PpcCpu#step}
 * as the plain interpreter does, but without fetching each word from memory again (address checks, four byte reads, the
 * debug trace checks) - every instruction computes what the interpreter's does, and the two can be switched at any poll.
 * <p>
 * Code that changes under a block drops it, as for the JIT ({@link PpcJit}): the memory marks the 64-byte lines holding cached
 * code ({@link M68kMemory#setCodeListener}) and a write into a marked line, a load, copy or fill over one, icbi and
 * MakeDataExecutable come to {@link #codeWritten}. No locks: the browser's player runs one thread (and TeaVM makes a method
 * that may wait on a monitor, and its callers, resumable code: the interpreter ran ten times slower). A store that changes the block running stops it after that store, so code
 * that rewrites its next instructions runs the new ones.
 */
final class PpcBlocks implements M68kMemory.CodeListener, PpcCpu.Jit {
	/** The longest block (instructions) */
	static final int MAX=64;
	static final int CACHE_BITS=14,CACHE_MASK=(1<<CACHE_BITS)-1;
	/** Direct-mapped cache of blocks by (entry>>>2)&CACHE_MASK (key 1: empty) */
	final int[] cacheKey=new int[1<<CACHE_BITS];final int[][] cacheOps=new int[1<<CACHE_BITS][];
	/** Every block by entry, and the blocks by the 64-byte lines of their code */
	private final Map<Integer,int[]> entries=new HashMap<Integer,int[]>();
	private final Lines byLine=new Lines();
	/** Counts the drops: the running block stops after a store that changed some code */
	int changes;
	final M68kMemory memory;
	long built,dropped;
	/** The compiled code sharing the space (PpcAot: the memory's code listener, which passes writes on here), or null */
	PpcAot owner;
	/** Whether a decoded block lies in the 64-byte line */
	boolean holds(int line){return byLine.get(line)!=null;}

	private PpcBlocks(M68kMemory memory){this.memory=memory;java.util.Arrays.fill(cacheKey,1);memory.setCodeListener(this);}
	/** The cache of {@code memory}'s address space (one per space) */
	static PpcBlocks attach(M68kMemory memory,PpcCpu cpu){
		return memory.codeListener() instanceof PpcBlocks?(PpcBlocks)memory.codeListener():new PpcBlocks(memory);
	}

	/** The block at {@code pc}, decoded now if needed; null when pc cannot have one (outside memory, mirrored, unaligned) */
	int[] block(int pc){
		int slot=(pc>>>2)&CACHE_MASK;
		if(cacheKey[slot]==pc)return cacheOps[slot];
		int[] ops=entries.get(pc);
		if(ops==null){ops=decode(pc);if(ops==null)return null;install(pc,ops);}
		cacheOps[slot]=ops;cacheKey[slot]=pc;
		return ops;
	}
	private int[] decode(int pc){
		if((pc&3)!=0||pc==0||pc==PpcCpu.RETURN_SENTINEL||memory.physical(pc)!=pc)return null;
		byte[] m=memory.raw();int size=Math.min(m.length,memory.size());
		if(pc<0||pc>size-4)return null;
		int n=0;int[] buf=new int[MAX];
		for(int p=pc;n<MAX&&p>=0&&p<=size-4;p+=4){
			int op=(m[p]&0xff)<<24|(m[p+1]&0xff)<<16|(m[p+2]&0xff)<<8|m[p+3]&0xff;
			buf[n++]=op;
			int primary=op>>>26;
			if(primary==18||primary==19||primary==17||primary==PpcCpu.GATE_OPCODE)break;
		}
		built++;
		return java.util.Arrays.copyOf(buf,n);
	}
	private void install(int pc,int[] ops){
		entries.put(pc,ops);
		byte[] marks=memory.codeMarks();
		int first=Math.max(0,pc-3)>>>M68kMemory.CODE_SHIFT,last=(pc+4*ops.length-1)>>>M68kMemory.CODE_SHIFT; // a line is marked from 3 bytes before its code
		for(int line=first;line<=last;line++){
			byLine.add(line,pc,pc+4*ops.length);
			if(marks!=null&&line<marks.length)marks[line]=1;
		}
	}

	@Override public void codeWritten(int address,int length){
		long from=address&0xffffffffL,to=from+Math.max(1,length);
		int first=(int)(Math.max(0,from)>>>M68kMemory.CODE_SHIFT),last=(int)((to-1)>>>M68kMemory.CODE_SHIFT);
		byte[] marks=memory.codeMarks();
		for(int line=first;line<=last;line++){
			int[] ranges=byLine.get(line);if(ranges==null)continue;
			// (a store next to cached code in the same line: a few compares, nothing dropped)
			int hits=0;int[] hit=null;
			for(int k=0,n=ranges[0];k<n;k++){
				long start=ranges[2*k+1]&0xffffffffL,end=ranges[2*k+2]&0xffffffffL;
				if(end<=from||start>=to)continue;
				if(hit==null)hit=new int[n];hit[hits++]=ranges[2*k+1];
			}
			for(int k=0;k<hits;k++){int e=hit[k];int[] ops=entries.get(e);if(ops!=null)drop(e,ops);else byLine.remove(line,e);}
			if(byLine.get(line)==null&&(owner==null||!owner.holds(line))&&marks!=null&&line<marks.length)marks[line]=0;
		}
	}
	private void drop(int pc,int[] ops){
		entries.remove(pc);dropped++;changes++;
		int slot=(pc>>>2)&CACHE_MASK;if(cacheKey[slot]==pc){cacheKey[slot]=1;cacheOps[slot]=null;}
		int first=Math.max(0,pc-3)>>>M68kMemory.CODE_SHIFT,last=(pc+4*ops.length-1)>>>M68kMemory.CODE_SHIFT;
		byte[] marks=memory.codeMarks();
		for(int line=first;line<=last;line++){
			byLine.remove(line,pc);
			if(byLine.get(line)==null&&(owner==null||!owner.holds(line))&&marks!=null&&line<marks.length)marks[line]=0;
		}
	}

	/**
	 * The blocks over each 64-byte line: an open-addressing map of int line numbers to {count, start, end, start, end…} (no
	 * boxing: a store into a line that holds code costs a probe and a few compares).
	 */
	static final class Lines {
		private int[] keys=new int[1024];private int[][] values=new int[1024][];private int size;
		{java.util.Arrays.fill(keys,-1);}
		private int slot(int line){int mask=keys.length-1,i=(line*0x9E3779B9)>>>8&mask;while(keys[i]!=-1&&keys[i]!=line)i=(i+1)&mask;return i;}
		int[] get(int line){int i=slot(line);return keys[i]==line?values[i]:null;}
		void add(int line,int start,int end){
			int i=slot(line);int[] v=values[i];
			if(keys[i]!=line){keys[i]=line;v=new int[5];values[i]=v;if(++size*2>keys.length)grow();i=slot(line);v=values[i];}
			int n=v[0];if(2*n+3>v.length){v=java.util.Arrays.copyOf(v,v.length*2+1);values[i]=v;}
			v[2*n+1]=start;v[2*n+2]=end;v[0]=n+1;
		}
		void remove(int line,int start){
			int i=slot(line);if(keys[i]!=line)return;int[] v=values[i];int n=v[0];
			for(int k=0;k<n;k++)if(v[2*k+1]==start){v[2*k+1]=v[2*n-1];v[2*k+2]=v[2*n];v[0]=--n;break;}
			if(n==0)delete(i);
		}
		private void delete(int i){ // backward-shift deletion
			int mask=keys.length-1;keys[i]=-1;values[i]=null;size--;
			for(int j=(i+1)&mask;keys[j]!=-1;j=(j+1)&mask){int k=keys[j];int[] v=values[j];keys[j]=-1;values[j]=null;int s=slot(k);keys[s]=k;values[s]=v;}
		}
		private void grow(){
			int[] ok=keys;int[][] ov=values;keys=new int[ok.length*2];values=new int[ok.length*2][];java.util.Arrays.fill(keys,-1);
			for(int i=0;i<ok.length;i++)if(ok[i]!=-1){int s=slot(ok[i]);keys[s]=ok[i];values[s]=ov[i];}
		}
	}

	@Override public boolean execute(PpcCpu cpu) throws M68kException {return cpu.executeBlocks(this);}
	@Override public void clear(){
		for(Map.Entry<Integer,int[]> e:new ArrayList<Map.Entry<Integer,int[]>>(entries.entrySet()))drop(e.getKey(),e.getValue());
		if(memory.codeListener()==this)memory.setCodeListener(null);
	}
	@Override public void invalidate(int address,int length){if(length>0)codeWritten(memory.physical(address),length);}
	@Override public String statistics(){return "decoded blocks: "+entries.size()+" ("+built+" built, "+dropped+" dropped)";}
	@Override public long droppedCount(){return dropped;}
}
