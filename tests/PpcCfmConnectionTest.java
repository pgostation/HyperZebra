import java.io.File;

/**
 * Code Fragment Manager behaviour SOMobjects and OpenDoc rely on (Cyberdog 2.0):
 * - several 'cfrg' names for one container are aliases of ONE fragment (OpenDocLib answers for "OpenDoc Bento",
 *   "OpenDoc Shell"...; Cyberdog Editors for all its parts) - a second instance has globals of its own;
 * - the private FragGetConnectionInfo(context, connID, next, info) walks the loaded connections (SOM asks whether a class's
 *   data still lies in a loaded fragment, and looped forever when the call answered noErr without filling the record).
 */
public class PpcCfmConnectionTest {
	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File lib=new File(dir,"AliasLib");lib.delete();
		java.nio.file.Files.write(lib.toPath(),PpcCarbonHarness.pef());
		ResourceFile68k rf=new ResourceFile68k(lib);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"),0,null,0,cfrg("AliasA","AliasB")));
		rf.write();
		PpcCarbonHarness.run("CFM connections",h->{
			int[] connA={0},connB={0},main={0};
			h.eq("GetSharedLibrary AliasA",0,h.rt.getSharedLibrary("AliasA",connA,main));
			h.eq("GetSharedLibrary AliasB",0,h.rt.getSharedLibrary("AliasB",connB,main));
			h.eq("aliases share one connection",connA[0],connB[0]);
			PpcRuntime.Fragment f=h.rt.fragmentByConnection(connA[0]);
			h.check("the fragment is loaded",f!=null);
			int count=0;for(PpcRuntime.Fragment x:h.rt.loadedFragments())if(x.file!=null&&x.file.getName().equals("AliasLib"))count++;
			h.eq("one instance of the container",1,count);
			int tv=h.rt.nativeSymbol("PrivateInterfaceLib","FragGetConnectionInfo",Pef.CLASS_TVECTOR,false);
			int info=h.alloc(0x100),spec=h.alloc(70);
			boolean seen=false;int id=0,steps=0;
			while(true){
				h.memory.writeLong(info+0x18,spec);
				int err=h.rt.cpu.call(tv,new int[]{1,id,1,info},null);
				if(err!=0){h.eq("end of the walk",PpcRuntime.CFRAG_CONNECTION_ID,(short)err);break;}
				int next=h.readLong(info);h.check("the walk advances",next!=id);id=next;
				if(id==connA[0]){seen=true;
					int data=f.instance.sectionAddress[1];
					h.eq("data section address",data,h.readLong(info+0x24));
					h.eq("data section length",f.pef.sections[1].totalSize,h.readLong(info+0x28));
					h.eq("location kind: data fork",1,h.readLong(info+0x14));
					h.eq("name",f.name,h.readP(info+0x4c));
					h.eq("FSSpec name","AliasLib",h.readP(spec+6));}
				h.check("the walk ends",++steps<1000);
			}
			h.check("the walk reaches the library",seen);
			h.memory.writeLong(info+0x18,0);
			h.eq("connection by ID",0,h.rt.cpu.call(tv,new int[]{1,connA[0],0,info},null));
			h.eq("its own ID",connA[0],h.readLong(info));
			fatCodeResourceMoved(h);
		});
		System.exit(0);
	}

	/**
	 * A 'fat' code resource (routine descriptor, kFragmentNeedsPreparing, the PEF container behind it) that moves between
	 * calls, as HyperCard 2.4 MoveHHis its 'xcmd' before each call: the descriptor stays as it is and the call reaches the
	 * code at the new address (Roundup's AddColor ran the old copy, which a PICT had overwritten).
	 */
	static void fatCodeResourceMoved(PpcCarbonHarness h) throws Exception {
		byte[] pef=PpcCarbonHarness.pef();int length=PpcRuntime.RD_HEADER+PpcRuntime.RD_RECORD+pef.length;
		int block=h.alloc(length);
		h.memory.writeWord(block,PpcRuntime.MIXED_MODE_MAGIC);h.memory.writeByte(block+2,7);
		int record=block+PpcRuntime.RD_HEADER;
		h.memory.writeByte(record+5,PpcRuntime.ISA_PPC);
		h.memory.writeWord(record+6,PpcRuntime.PROC_IS_RELATIVE|PpcRuntime.FRAGMENT_NEEDS_PREPARING);
		h.memory.writeLong(record+8,PpcRuntime.RD_HEADER+PpcRuntime.RD_RECORD);
		h.memory.load(record+PpcRuntime.RD_RECORD,pef);
		int tv=h.rt.recordTarget(block,record),code=h.readLong(tv);
		h.check("code in the resource block",code>block&&code<block+length);
		h.eq("descriptor flags kept",PpcRuntime.PROC_IS_RELATIVE|PpcRuntime.FRAGMENT_NEEDS_PREPARING,h.readWord(record+6));
		h.eq("descriptor offset kept",PpcRuntime.RD_HEADER+PpcRuntime.RD_RECORD,h.readLong(record+8));
		h.eq("prepared once per container",tv,h.rt.recordTarget(block,record));
		int moved=h.alloc(length);
		h.memory.load(moved,h.memory.readBytes(block,length));h.memory.load(block,new byte[length]);
		int tv2=h.rt.recordTarget(moved,moved+PpcRuntime.RD_HEADER),code2=h.readLong(tv2);
		h.check("code at the new address",code2>moved&&code2<moved+length);
		h.eq("same place in the container",code-block,code2-moved);
	}

	/** 'cfrg' 0 whose members are import libraries in the whole data fork. */
	static byte[] cfrg(String... names){
		int total=32;for(String n:names)total+=(43+n.length()+3)&~3;
		byte[] b=new byte[total];PpcCarbonHarness.put(b,8,1);b[31]=(byte)names.length;
		int p=32;
		for(String name:names){int entrySize=(43+name.length()+3)&~3;
			PpcCarbonHarness.put(b,p,0x70777063);PpcCarbonHarness.put(b,p+8,1);PpcCarbonHarness.put(b,p+12,1);b[p+22]=0;b[p+23]=1; // usage library, in the data fork
			b[p+40]=(byte)(entrySize>>>8);b[p+41]=(byte)entrySize;b[p+42]=(byte)name.length();
			for(int i=0;i<name.length();i++)b[p+43+i]=(byte)name.charAt(i);
			p+=entrySize;}
		return b;
	}
}
