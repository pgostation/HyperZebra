import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * CountResources/GetIndResource/CountTypes/GetIndType/UniqueID look through the files of the search chain only: an extension
 * file the loader closed after its INITs ran (INIT 31) and a detached (orphan) file are out of reach unless current, as they
 * are for GetResource. Nisus Writer 4.03 builds its segment table with GetIndResource('CODE', i) + GetResInfo + SizeResource
 * and took the Apple Guide extension's CODE 6 ($1379 bytes) for its own: it appended a JMP stub at that odd length and
 * crashed at an odd address right after registration.
 */
public class App68kIndexedResourceChainTest {
	static final int CODE=ResourceFile68k.fourcc("CODE"),XTST=ResourceFile68k.fourcc("XTST");

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-indexed-chain-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		// an extension carrying CODE resources of its own, one with an ID the program has too, and a type only it has
		final File ext=new File(dir,"ExtensionWithCode");ext.delete();
		ResourceFile68k rf=new ResourceFile68k(ext);
		rf.add(new ResourceFile68k.Resource(CODE,1,"",0,new byte[]{1,2,3,4,5}));
		rf.add(new ResourceFile68k.Resource(CODE,6,"",0,new byte[0x1379]));
		rf.add(new ResourceFile68k.Resource(XTST,128,"",0,new byte[]{'X'}));
		rf.write();
		final File orphan=new File(dir,"OrphanFile");orphan.delete();
		ResourceFile68k ro=new ResourceFile68k(orphan);ro.add(new ResourceFile68k.Resource(XTST,129,"",0,new byte[]{'O'}));ro.write();
		final MacApp68k p=MacApp68k.launch(app,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		while(p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;ResourceManager68k res=tb.resources;
			int appRef=res.currentRefNum();
			int codes=count(tb,cpu,m,CODE,false),types=countTypes(tb,cpu,m),appCode1=sizeOf(tb,cpu,m,CODE,1);
			if(codes<2)throw new AssertionError("CountResources('CODE') of the program = "+codes);
			// the extension loader: opened below the program, its INITs run, then INIT 31 closes it (it stays open for components)
			int ref=res.openFileNoChain(ext);if(ref<0)throw new AssertionError("extension opened");
			res.pin(ref);res.initsStarting(ref);res.initsDone(ref);
			eq("CountResources('CODE') with a loader-closed extension",codes,count(tb,cpu,m,CODE,false));
			// what Nisus does: GetIndResource + GetResInfo + SizeResource for every index, a table by ID
			java.util.Map<Integer,Integer> sizes=new java.util.HashMap<Integer,Integer>();
			for(int i=1;i<=codes;i++){
				int h=indResource(tb,cpu,m,CODE,i,false);if(h==0)throw new AssertionError("GetIndResource('CODE', "+i+")");
				int id=resId(tb,cpu,m,h);
				if(sizes.put(id,sizeResource(tb,cpu,m,h))!=null)throw new AssertionError("GetIndResource('CODE') gave ID "+id+" twice");
			}
			if(sizes.containsKey(6))throw new AssertionError("GetIndResource('CODE') reached the extension's CODE 6");
			eq("size of the program's CODE 1",appCode1,sizes.get(1));
			eq("CountResources of a type only the extension has",0,count(tb,cpu,m,XTST,false));
			eq("GetIndResource of that type",0,indResource(tb,cpu,m,XTST,1,false));
			eq("CountTypes",types,countTypes(tb,cpu,m));
			eq("UniqueID of that type",128,uniqueId(tb,cpu,m,XTST));
			// while current it is searched, as GetResource searches it
			res.useResFile(ref);
			eq("Count1Resources while current",1,count(tb,cpu,m,XTST,true));
			eq("CountResources while current",1,count(tb,cpu,m,XTST,false));
			if(indResource(tb,cpu,m,XTST,1,true)==0)throw new AssertionError("Get1IndResource while current");
			res.useResFile(appRef);
			eq("back in the program's file",0,count(tb,cpu,m,XTST,false));
			// a file opened outside the chain (FSpOpenOrphanResFile) becomes current; once the program moves on it is out of reach
			int orphanRef=res.openOrphan(orphan);if(orphanRef<0)throw new AssertionError("orphan opened");
			eq("orphan while current",1,count(tb,cpu,m,XTST,false));
			res.useResFile(appRef);
			eq("orphan not current",0,count(tb,cpu,m,XTST,false));
			eq("CountResources('CODE') at the end",codes,count(tb,cpu,m,CODE,false));
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K indexed resource chain test passed");
		System.exit(0);
	}

	static void eq(String what,int want,Integer got){if(got==null||got!=want)throw new AssertionError(what+": "+got+" (want "+want+")");}
	/** CountResources ($A99C) / Count1Resources ($A80D). */
	static int count(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int type,boolean oneDeep) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=6;m.writeLong(cpu.a[7],type);
		if(!tb.handle(cpu,oneDeep?0xa80d:0xa99c,0))throw new AssertionError("CountResources handled");
		int n=m.readWord(cpu.a[7]);cpu.a[7]=sp;return n;
	}
	/** GetIndResource ($A99D) / Get1IndResource ($A80E). */
	static int indResource(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int type,int index,boolean oneDeep) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=10;m.writeWord(cpu.a[7],index);m.writeLong(cpu.a[7]+2,type);m.writeLong(cpu.a[7]+6,0);
		if(!tb.handle(cpu,oneDeep?0xa80e:0xa99d,0))throw new AssertionError("GetIndResource handled");
		int h=m.readLong(cpu.a[7]);cpu.a[7]=sp;return h;
	}
	/** GetResInfo ($A9A8): the ID. */
	static int resId(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int h) throws Exception {
		int idPtr=m.allocate(2,2);int sp=cpu.a[7];cpu.a[7]-=16;
		m.writeLong(cpu.a[7],0);m.writeLong(cpu.a[7]+4,0);m.writeLong(cpu.a[7]+8,idPtr);m.writeLong(cpu.a[7]+12,h);
		if(!tb.handle(cpu,0xa9a8,0))throw new AssertionError("GetResInfo handled");
		cpu.a[7]=sp;int id=(short)m.readWord(idPtr);m.free(idPtr);return id;
	}
	/** SizeResource ($A9A5). */
	static int sizeResource(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int h) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=8;m.writeLong(cpu.a[7],h);
		if(!tb.handle(cpu,0xa9a5,0))throw new AssertionError("SizeResource handled");
		int n=m.readLong(cpu.a[7]);cpu.a[7]=sp;return n;
	}
	/** SizeResource of GetResource(type, id). */
	static int sizeOf(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int type,int id) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=10;m.writeWord(cpu.a[7],id);m.writeLong(cpu.a[7]+2,type);m.writeLong(cpu.a[7]+6,0);
		if(!tb.handle(cpu,0xa9a0,0))throw new AssertionError("GetResource handled");
		int h=m.readLong(cpu.a[7]);cpu.a[7]=sp;if(h==0)throw new AssertionError("GetResource "+ResourceFile68k.typeName(type)+" "+id);
		return sizeResource(tb,cpu,m,h);
	}
	/** CountTypes ($A99E). */
	static int countTypes(Toolbox68k tb,M68kCpu cpu,M68kMemory m) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=2;
		if(!tb.handle(cpu,0xa99e,0))throw new AssertionError("CountTypes handled");
		int n=m.readWord(cpu.a[7]);cpu.a[7]=sp;return n;
	}
	/** UniqueID ($A9C1). */
	static int uniqueId(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int type) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=6;m.writeLong(cpu.a[7],type);
		if(!tb.handle(cpu,0xa9c1,0))throw new AssertionError("UniqueID handled");
		int n=(short)m.readWord(cpu.a[7]);cpu.a[7]=sp;return n;
	}
}
