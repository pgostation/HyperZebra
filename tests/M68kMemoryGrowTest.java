/**
 * An external's VM starts at 16 MB and grows on demand (M68kMemory.setGrowable) when it opens a display-sized
 * backdrop whose 32-bit buffer alone is more than the whole 16 MB on a large display. The ROM stays where it was, the
 * new space lies above it, and a fixed-size memory still refuses.
 */
public class M68kMemoryGrowTest {
	public static void main(String[] args) throws Exception {
		M68kMemory fixed=new M68kMemory();
		try{fixed.allocate(20*1024*1024,4);throw new AssertionError("a fixed-size memory must not grow");}
		catch(M68kCpuException expected){if(!expected.getMessage().contains("out of 68K heap memory"))throw expected;}

		M68kMemory memory=new M68kMemory();int size=memory.size(),romBase=memory.romBase();
		memory.setGrowable(256*1024*1024);
		int small=memory.allocate(1000,4);memory.writeLong(small,0x12345678);
		memory.writeLong(romBase+16,0x0a9f0000); // something in the ROM area must survive the growth
		int big=memory.allocate(20*1024*1024,4);
		if(memory.size()<=size)throw new AssertionError("the memory did not grow: "+memory.size());
		if(memory.romBase()!=romBase)throw new AssertionError("the ROM moved: "+Integer.toHexString(memory.romBase()));
		if(big<size)throw new AssertionError("the big block must lie in the new space above the old end: "+Integer.toHexString(big));
		if(memory.readLong(small)!=0x12345678||memory.readLong(romBase+16)!=0x0a9f0000)throw new AssertionError("contents lost in the growth");
		memory.writeLong(big+20*1024*1024-4,0x55aa55aa);
		if(memory.readLong(big+20*1024*1024-4)!=0x55aa55aa)throw new AssertionError("the new space is not addressable");
		memory.trackBuffer(big,20*1024*1024); // the write-tracking records cover the new space too
		memory.writeByte(big+10*1024*1024,1);
		int again=memory.allocate(30*1024*1024,4);memory.free(again);memory.free(big);
		if(memory.size()>256*1024*1024)throw new AssertionError("grew past the limit: "+memory.size());
		try{memory.allocate(300*1024*1024,4);throw new AssertionError("must not grow past the limit");}
		catch(M68kCpuException expected){}
		System.out.println("M68kMemoryGrowTest passed (memory now "+memory.size()/1024/1024+" MB).");
	}
}
