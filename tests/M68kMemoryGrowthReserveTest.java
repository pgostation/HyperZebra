/**
 * A big NewPtr keeps growth room behind it (M68kMemory.allocateReserving, Mac68kApi.ptrGrowthReserve): HyperCard allocates its
 * card buffer for the 512x342 Home card and SetPtrSizes it for a larger card; memFullErr there makes it fall back to a 512x342
 * window with the Scroll palette. The room was left out for aligned blocks, so HyperCard 2.3 running as a PowerPC program
 * (16-byte blocks) opened a 608x424 stack (M.J.DASH) in a 512x342 window.
 */
public class M68kMemoryGrowthReserveTest {
	static void run(int alignment) throws Exception {
		M68kMemory memory=new M68kMemory(64*1024*1024,0x100000);
		memory.setHeapRange(0x100000,0x3000000);
		memory.setBlockAlignment(alignment);
		int small=512*342+48,large=608*424+40;
		int buffer=memory.allocateReserving(small,2,4*small);
		if(buffer%alignment!=0)throw new AssertionError("alignment "+alignment+": buffer at $"+Integer.toHexString(buffer)+" is not aligned");
		if(memory.reservedAfter(buffer)<large-small)throw new AssertionError("alignment "+alignment+": no growth room reserved ("+memory.reservedAfter(buffer)+")");
		// other blocks made afterwards, a big Ptr among them, must not land in the room
		for(int i=0;i<50;i++)memory.allocate(3000,4);
		int other=memory.allocateReserving(78728,2,4*78728);
		if(other>buffer&&other<buffer+large)throw new AssertionError("alignment "+alignment+": a later Ptr took the growth room");
		if(!memory.growInPlace(buffer,large))throw new AssertionError("alignment "+alignment+": the card buffer could not grow in place");
		if(memory.blockSize(buffer)<large)throw new AssertionError("alignment "+alignment+": grown block is "+memory.blockSize(buffer)+" bytes");
	}
	public static void main(String[] args) throws Exception {
		run(4);   // a 68K program
		run(16);  // a PowerPC program
		System.out.println("M68kMemoryGrowthReserveTest passed.");
	}
}
