/**
 * QuickTime's code Handles must lie in the first 16 MB (M68kMemory.allocateBelow: its segment loader keeps flags in the top byte
 * of the master pointers). The system reserve at the bottom of the heap is kept for them, so they still find room after the
 * program has filled the rest of the first 16 MB - for a PowerPC program (aligned blocks) too: Airburst Carbon allocated
 * thousands of small GWorlds, and the Handle QuickTime then loaded for an MP3 went above 16 MB; the trap patch jumped into the
 * wrong block ("CHK exception").
 */
public class M68kMemoryBelowTest {
	static void run(int alignment) throws Exception {
		M68kMemory memory=new M68kMemory(64*1024*1024,0x100000);
		memory.setHeapRange(0x100000,0x3000000);
		memory.setBlockAlignment(alignment);
		int blocks=0;
		while(true){int a=memory.allocate(30000,4);blocks++;if(a>=M68kMemory.LOW_LIMIT)break;if(blocks>10000)throw new AssertionError("the first 16 MB never filled");}
		int below=memory.allocateBelow(13034,2,M68kMemory.LOW_LIMIT);
		if(below+13034>=M68kMemory.LOW_LIMIT)throw new AssertionError("alignment "+alignment+": a code Handle block went to $"+Integer.toHexString(below));
		if(below>=memory.heapStart()+M68kMemory.SYSTEM_RESERVE)throw new AssertionError("alignment "+alignment+": not taken from the system reserve: $"+Integer.toHexString(below));
		int again=memory.allocateBelow(2000,2,M68kMemory.LOW_LIMIT);
		if(again+2000>=M68kMemory.LOW_LIMIT||again==below)throw new AssertionError("alignment "+alignment+": second block $"+Integer.toHexString(again));
	}
	public static void main(String[] args) throws Exception {
		run(4);   // a 68K program
		run(16);  // a PowerPC program
		System.out.println("M68kMemoryBelowTest passed.");
	}
}
