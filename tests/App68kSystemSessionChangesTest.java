import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * The built-in System file takes a program's changes for as long as the program runs and never writes them: Font/DA Mover
 * 4.1 copies fonts into the System with AddResource/ChangedResource/UpdateResFile and stopped with "a serious problem
 * (-54)" while ChangedResource and UpdateResFile answered permErr there. A write-protected file still refuses them, the
 * System file on disk is left as it was, and another program starts with the System as built.
 */
public class App68kSystemSessionChangesTest {
	static final int TEST=ResourceFile68k.fourcc("TEST"),CURS=ResourceFile68k.fourcc("CURS");

	static short resError(Toolbox68k tb,M68kCpu cpu,M68kMemory m) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=2;
		if(!tb.handle(cpu,0xa9af,0))throw new AssertionError("ResError handled");
		short e=(short)m.readWord(cpu.a[7]);cpu.a[7]=sp;return e;
	}
	static int getResource(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int type,int id) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=10;m.writeWord(cpu.a[7],id);m.writeLong(cpu.a[7]+2,type);m.writeLong(cpu.a[7]+6,0);
		if(!tb.handle(cpu,0xa9a0,0))throw new AssertionError("GetResource handled");
		int h=m.readLong(cpu.a[7]);cpu.a[7]=sp;return h;
	}
	static short changedResource(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int h) throws Exception {
		cpu.a[7]-=4;m.writeLong(cpu.a[7],h);
		if(!tb.handle(cpu,0xa9aa,0))throw new AssertionError("ChangedResource handled");
		return resError(tb,cpu,m);
	}
	static short updateResFile(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int ref) throws Exception {
		cpu.a[7]-=2;m.writeWord(cpu.a[7],ref);
		if(!tb.handle(cpu,0xa999,0))throw new AssertionError("UpdateResFile handled");
		return resError(tb,cpu,m);
	}

	static MacApp68k launch(File app) throws Exception {
		MacApp68k p=MacApp68k.launch(app,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		while(p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		return p;
	}
	/** Runs {@code body} on the program's toolbox thread; answers "ok" or what failed. */
	interface Body{void run(Toolbox68k tb,M68kCpu cpu,M68kMemory m) throws Exception;}
	static void onToolbox(final MacApp68k p,final Body body) throws Exception {
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{body.run(p.toolbox,p.cpu,p.memory);result[0]="ok";}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-syschanges-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		File docFile=new File(dir,"Doc");if(docFile.exists())HostFileAttributes68k.setLocked(docFile,false);
		// locked (the Finder's Locked on macOS): a file only its permissions keep read-only is a CD copy, written as on a Mac's disk
		final File readOnly=App68kMapChainTest.resourceFile(docFile,1);HostFileAttributes68k.setLocked(readOnly,true);
		MacApp68k p=launch(app);
		onToolbox(p,(tb,cpu,m)->{
			File stub=tb.files.systemFile();
			byte[] before=stub.isFile()?ResourceFile68k.readForkBytes(stub,null):null;
			int sys=tb.resources.systemRefNum();tb.resources.useResFile(sys);
			// a new resource: AddResource(h, 'TEST', 128, nil), then changed and written as Font/DA Mover does
			int h=tb.api.createHandle(new byte[]{1,2,3});
			cpu.a[7]-=14;m.writeLong(cpu.a[7],0);m.writeWord(cpu.a[7]+4,128);m.writeLong(cpu.a[7]+6,TEST);m.writeLong(cpu.a[7]+10,h);
			if(!tb.handle(cpu,0xa9ab,0))throw new AssertionError("AddResource handled");
			if(resError(tb,cpu,m)!=0)throw new AssertionError("AddResource to the System: "+resError(tb,cpu,m));
			m.writeByte(m.readLong(h),9);
			short e=changedResource(tb,cpu,m,h);if(e!=0)throw new AssertionError("ChangedResource in the System: "+e);
			// one of the System's own: Font/DA Mover replaces the strike of a family the System already has
			int curs=getResource(tb,cpu,m,CURS,1);if(curs==0)throw new AssertionError("GetResource CURS 1");
			e=changedResource(tb,cpu,m,curs);if(e!=0)throw new AssertionError("ChangedResource of a System resource: "+e);
			e=updateResFile(tb,cpu,m,sys);if(e!=0)throw new AssertionError("UpdateResFile of the System: "+e);
			ResourceFile68k.Resource added=tb.resources.system.get(TEST,128);
			if(added==null||added.data()[0]!=9)throw new AssertionError("the System does not have the changed TEST 128: "+added);
			if(getResource(tb,cpu,m,TEST,128)!=h)throw new AssertionError("GetResource does not find the added resource");
			byte[] after=stub.isFile()?ResourceFile68k.readForkBytes(stub,null):null;
			if(!java.util.Arrays.equals(before,after))throw new AssertionError("the System file on disk was written");
			// a file that cannot be written still refuses changes
			int ref=tb.resources.openFile(readOnly);tb.resources.useResFile(ref);
			int doc=App68kMapChainTest.getResource(tb,cpu,m,1);if(doc==0)throw new AssertionError("GetResource TEST 1");
			e=changedResource(tb,cpu,m,doc);if(e!=-54)throw new AssertionError("ChangedResource in a write-protected file: "+e+" (want permErr -54)");
			e=updateResFile(tb,cpu,m,ref);if(e!=-54)throw new AssertionError("UpdateResFile of a write-protected file: "+e+" (want permErr -54)");
			tb.resources.closeResFile(ref);tb.resources.useResFile(sys);
		});
		// another program has the System as built
		MacApp68k other=launch(App68kSmokeTest.buildApplication(new File(dir,"HelloApp2")));
		onToolbox(other,(tb,cpu,m)->{if(tb.resources.system.get(TEST,128)!=null)throw new AssertionError("another program sees the first one's System change");});
		HostFileAttributes68k.setLocked(readOnly,false);
		System.out.println("68K System session changes test passed");
		System.exit(0);
	}
}
