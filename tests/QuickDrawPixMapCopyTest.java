/** QuickTime caches a locked PixMapPtr across CopyPixMap and lazy codec loading. */
public class QuickDrawPixMapCopyTest {
	public static void main(String[] args) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);int top=0x00eff000;
		cpu.a[7]=top;api.handle(cpu,0xaa03,0x1000);int source=memory.readLong(top);
		cpu.a[7]=top;api.handle(cpu,0xaa03,0x1000);int destination=memory.readLong(top);
		int sourceData=memory.readLong(source),cachedDestination=memory.readLong(destination);
		memory.writeLong(sourceData,0x123456);memory.writeWord(sourceData+4,0x8100);
		memory.writeWord(sourceData+10,80);memory.writeWord(sourceData+12,64);
		cpu.a[0]=destination;api.handle(cpu,0xa029,0x1000); // HLock
		for(int i=0;i<3;i++){
			cpu.a[7]=top-8;memory.writeLong(top-8,destination);memory.writeLong(top-4,source);
			api.handle(cpu,0xaa05,0x1000);
			if(cpu.a[7]!=top)throw new AssertionError("CopyPixMap stack cleanup");
			if(memory.readLong(destination)!=cachedDestination)throw new AssertionError("CopyPixMap moved a locked PixMap");
			api.createHandle(new byte[27228]); // a codec segment must not reuse the cached record
			if(memory.readLong(cachedDestination)!=0x123456||memory.readWord(cachedDestination+10)!=80||memory.readWord(cachedDestination+12)!=64)
				throw new AssertionError("cached PixMapPtr no longer describes the destination");
			int sourceTable=memory.readLong(sourceData+42),destinationTable=memory.readLong(cachedDestination+42);
			if(sourceTable==destinationTable||!java.util.Arrays.equals(api.handleContents(sourceTable),api.handleContents(destinationTable)))
				throw new AssertionError("CopyPixMap must copy the color table independently");
		}
		System.out.println("QuickDrawPixMapCopyTest passed");
		// ICM probes an unopened Component before deciding to call OpenComponent.
		cpu.a[7]=top-4;memory.writeLong(top-4,0x00f10010);cpu.d[0]=0x0a;
		api.handle(cpu,0xa82a,0x1000);
		if((short)memory.readWord(top)!=-3000)throw new AssertionError("unopened Component must return invalidComponentID");
		cpu.a[7]=top-8;memory.writeLong(top-8,0x6d6f6f76);memory.writeLong(top-4,0x706c6179);cpu.d[0]=0x21;
		api.handle(cpu,0xa82a,0x1000);int instance=memory.readLong(top);
		if(instance==0)throw new AssertionError("OpenDefaultComponent failed");
		cpu.a[7]=top-6;memory.writeWord(top-6,-50);memory.writeLong(top-4,instance);cpu.d[0]=0x0b;api.handle(cpu,0xa82a,0x1000);
		for(int expected:new int[]{-50,0}){
			cpu.a[7]=top-4;memory.writeLong(top-4,instance);cpu.d[0]=0x0a;api.handle(cpu,0xa82a,0x1000);
			if((short)memory.readWord(top)!=expected)throw new AssertionError("instance error must be returned and cleared");
		}
		System.out.println("Component instance error checks passed");
	}
}
