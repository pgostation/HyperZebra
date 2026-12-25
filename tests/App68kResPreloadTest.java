import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * Resources marked resPreload are read when their file opens, as the Resource Manager does while ResLoad is on: at the
 * launch for the program's own file, at OpenResFile for the files it opens. The System 7.5 Finder looks its 'fmnu' resources
 * up with ResLoad off and builds a menu only for those it finds loaded (non-NIL master pointer): before this its menu bar
 * had Help alone (Dec 17 2026). Unmarked resources stay on disk; a file opened while ResLoad is off and a file a loader opens
 * for an extension or component (openFileNoChain) load nothing. A resource preloaded before the program patches $A0FC with
 * its own decompressor goes through it at its first GetResource after the patch, unless the program has changed its bytes:
 * F/A-18 Hornet Classic read its window styles from preloaded resources still compressed, a text size of 8924 (Dec 18 2026).
 * With ResLoad off as well, since the Handle handed back is loaded: the list icons of installers were noise (Dec 24 2026).
 * Headless; every fixture is made in code.
 */
public class App68kResPreloadTest {
	static final int TEST=ResourceFile68k.fourcc("TEST"),PRELOAD=ResourceFile68k.RES_PRELOAD;

	public static void main(String[] args) throws Exception {
		File dir=java.nio.file.Files.createTempDirectory("hz68k-preload-test").toFile();
		try{
			File app=new File(dir,"PreloadApp");
			ResourceFile68k rf=new ResourceFile68k(app);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kSmokeTest.code1()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
			rf.add(new ResourceFile68k.Resource(TEST,10,"",PRELOAD,new byte[]{10,10}));
			rf.add(new ResourceFile68k.Resource(TEST,11,"",0,new byte[]{11,11}));
			rf.add(new ResourceFile68k.Resource(TEST,12,"",PRELOAD,new byte[]{12,12}));
			rf.add(new ResourceFile68k.Resource(TEST,13,"",PRELOAD,new byte[]{13,13}));
			rf.add(new ResourceFile68k.Resource(TEST,14,"",PRELOAD,new byte[]{14,14}));
			rf.write();
			final File other=file(new File(dir,"Other"),20,21),again=file(new File(dir,"OffWhileOpened"),30,31),loader=file(new File(dir,"ForALoader"),40,41);
			final MacApp68k p=MacApp68k.launch(app,null);
			long deadline=System.currentTimeMillis()+30000;
			while((p.toolbox==null||p.toolbox.windows.order.isEmpty())&&System.currentTimeMillis()<deadline&&!p.finished)Thread.sleep(50);
			if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the program did not start: "+p.exitMessage);
			final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
			p.toolbox.later(new Runnable(){public void run(){try{
				M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;ResourceManager68k rm=tb.resources;
				setResLoad(tb,cpu,m,false); // look the resources up as the Finder does: an unloaded one comes back as an empty Handle
				check(loaded(tb,cpu,m,10),"the program's resPreload resource was read at the launch");
				if(m.readByte(m.readLong(App68kMapChainTest.getResource(tb,cpu,m,10)))!=10)throw new AssertionError("with its data");
				check(!loaded(tb,cpu,m,11),"the program's unmarked resource stays on disk");
				setResLoad(tb,cpu,m,true);
				rm.openFile(other);
				setResLoad(tb,cpu,m,false);
				check(loaded(tb,cpu,m,20),"OpenResFile reads the file's resPreload resource");
				check(!loaded(tb,cpu,m,21),"OpenResFile leaves the unmarked one");
				rm.openFile(again); // ResLoad off: nothing is read
				check(!loaded(tb,cpu,m,30),"a file opened while ResLoad is off has its resPreload resource read only when it is asked for");
				setResLoad(tb,cpu,m,true);
				int ref=rm.openFileNoChain(loader);
				if(ref<0)throw new AssertionError("the loader's file opens");
				rm.useResFile(ref);setResLoad(tb,cpu,m,false);
				check(!loaded(tb,cpu,m,40),"a file a loader opens for an extension or component is not preloaded");
				setResLoad(tb,cpu,m,true);
				useApplication(tb,cpu,m);
				expandsThroughLaterPatch(tb,cpu,m);
				result[0]="ok";
			}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
			if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
			if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		}finally{deleteTree(dir);}
		System.out.println("68K resPreload test passed");
		System.exit(0);
	}

	/**
	 * The program patches $A0FC after the launch preloaded TEST 12 and 13; it has written its own bytes into 13. The patch
	 * (a stub handing back a Handle of five bytes, as a decompressor stores its result at 8(A2)) expands 12 into the same
	 * Handle at its first GetResource, once; 13 keeps the program's bytes.
	 */
	static void expandsThroughLaterPatch(Toolbox68k tb,M68kCpu cpu,M68kMemory m) throws Exception {
		int h12=App68kMapChainTest.getResource(tb,cpu,m,12),h13=App68kMapChainTest.getResource(tb,cpu,m,13);
		check(h12!=0&&h13!=0,"TEST 12 and 13 are found");
		check(bytes(m,h12,2)[0]==12,"TEST 12 holds its file's bytes before the patch");
		m.writeByte(m.readLong(h13),99);
		byte[] expanded={1,2,3,4,5};
		int result=tb.api.createHandle(expanded),stub=m.allocate(16,2);
		m.writeWord(stub,0x257c);m.writeLong(stub+2,result);m.writeWord(stub+6,8);m.writeWord(stub+8,0x4e75); // MOVE.L #result,8(A2); RTS
		cpu.patchTrap(0xa0fc,stub);
		try{
			check(App68kMapChainTest.getResource(tb,cpu,m,12)==h12,"GetResource hands back the preloaded Handle");
			check(tb.api.handleContents(h12).length==5&&java.util.Arrays.equals(bytes(m,h12,5),expanded),"the preloaded resource went through the program's $A0FC");
			check(App68kMapChainTest.getResource(tb,cpu,m,13)==h13&&bytes(m,h13,2)[0]==99,"a preloaded resource the program changed keeps its bytes");
			m.writeByte(m.readLong(h12),77);
			check(App68kMapChainTest.getResource(tb,cpu,m,12)==h12&&bytes(m,h12,1)[0]==77,"the expansion is done once");
			m.writeLong(stub+2,tb.api.createHandle(expanded));setResLoad(tb,cpu,m,false);
			int h14=App68kMapChainTest.getResource(tb,cpu,m,14);setResLoad(tb,cpu,m,true);
			check(tb.api.handleContents(h14).length==5&&java.util.Arrays.equals(bytes(m,h14,5),expanded),"a preloaded resource is expanded with ResLoad off too");
		}finally{cpu.patchTrap(0xa0fc,0);}
	}
	static byte[] bytes(M68kMemory m,int handle,int n) throws Exception {return m.readBytes(m.readLong(handle),n);}
	/** UseResFile of the program's own file, after the test opened others. */
	static void useApplication(Toolbox68k tb,M68kCpu cpu,M68kMemory m) throws Exception {
		tb.resources.useResFile(tb.resources.applicationRefNum());
	}
	/** A resource file with TEST {@code marked} (resPreload) and TEST {@code plain}. */
	static File file(File file,int marked,int plain) throws Exception {
		file.delete();ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(TEST,marked,"",PRELOAD,new byte[]{(byte)marked}));
		rf.add(new ResourceFile68k.Resource(TEST,plain,"",0,new byte[]{(byte)plain}));
		rf.write();return file;
	}
	/** GetResource('TEST', id) through the trap; whether the Handle has its data (a non-NIL master pointer). */
	static boolean loaded(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int id) throws Exception {
		int h=App68kMapChainTest.getResource(tb,cpu,m,id);
		if(h==0)throw new AssertionError("TEST "+id+" is found");
		return m.readLong(h)!=0;
	}
	static void setResLoad(Toolbox68k tb,M68kCpu cpu,M68kMemory m,boolean on) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=2;m.writeWord(cpu.a[7],on?0x0100:0);
		if(!tb.handle(cpu,0xa99b,0))throw new AssertionError("SetResLoad handled");
		cpu.a[7]=sp;
	}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
	static void deleteTree(File f){File[] list=f.listFiles();if(list!=null)for(File c:list)deleteTree(c);f.delete();}
}
