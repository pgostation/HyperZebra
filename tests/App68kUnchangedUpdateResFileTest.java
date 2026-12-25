import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * UpdateResFile writes only what changed. The System 7.5 Finder's Get Info opens the selected file's resources - for the
 * Finder itself its own open file - reads its 'vers' and calls UpdateResFile with nothing changed. The fork was written all
 * the same: its compressed CODE pages went back expanded and moved, and the pages the Finder reads straight from the fork
 * afterwards were other code (Get Info of the Finder in a list view ended the Finder). Here a resource its file keeps behind
 * the program's own 'dcmp' is loaded (expanded in memory, as the Finder's pages are); UpdateResFile then leaves the fork as
 * it was. ChangedResource is still written, and so is mapChanged set with SetResFileAttrs (then cleared).
 */
public class App68kUnchangedUpdateResFileTest {
	static final int MAP_CHANGED=0x20;

	static byte[] fork(File file) throws Exception {return ResourceFile68k.readForkBytes(file,null);}
	static short setResFileAttrs(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int ref,int attrs) throws Exception {
		cpu.a[7]-=4;m.writeWord(cpu.a[7],attrs);m.writeWord(cpu.a[7]+2,ref);
		if(!tb.handle(cpu,0xa9f7,0))throw new AssertionError("SetResFileAttrs handled");
		return App68kSystemSessionChangesTest.resError(tb,cpu,m);
	}
	static int getResFileAttrs(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int ref) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=4;m.writeWord(cpu.a[7],ref);
		if(!tb.handle(cpu,0xa9f6,0))throw new AssertionError("GetResFileAttrs handled");
		int attrs=m.readWord(cpu.a[7]);cpu.a[7]=sp;return attrs;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-unchanged-update-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final File packed=App68kCompressedResourceTest.packedFile(new File(dir,"Packed"));
		final File plain=App68kMapChainTest.resourceFile(new File(dir,"Plain"),1);
		final byte[] packedBefore=fork(packed),plainBefore=fork(plain);
		final long old=1000000000000L; // 2001: a write shows as a newer date
		if(!packed.setLastModified(old)||!plain.setLastModified(old))throw new AssertionError("setLastModified");
		final MacApp68k p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;Toolbox68k tb=p.toolbox;M68kCpu cpu=p.cpu;
			// the compressed resource loaded (its 'dcmp' runs) and nothing changed
			int ref=tb.resources.openFile(packed);tb.resources.useResFile(ref);
			int h=App68kMapChainTest.getResource(tb,cpu,m,1);
			if(h==0)throw new AssertionError("GetResource of the compressed resource");
			if(!java.util.Arrays.equals(tb.api.handleContents(h),App68kCompressedResourceTest.EXPECTED))throw new AssertionError("expanded by its 'dcmp'");
			short e=App68kSystemSessionChangesTest.updateResFile(tb,cpu,m,ref);
			if(e!=0)throw new AssertionError("UpdateResFile with nothing changed: "+e);
			if(!java.util.Arrays.equals(fork(packed),packedBefore))throw new AssertionError("UpdateResFile with nothing changed rewrote the fork");
			if(packed.lastModified()!=old)throw new AssertionError("UpdateResFile with nothing changed wrote the file");
			// a change is written
			m.writeByte(m.readLong(h),'*');
			e=App68kSystemSessionChangesTest.changedResource(tb,cpu,m,h);if(e!=0)throw new AssertionError("ChangedResource: "+e);
			e=App68kSystemSessionChangesTest.updateResFile(tb,cpu,m,ref);if(e!=0)throw new AssertionError("UpdateResFile after ChangedResource: "+e);
			ResourceFile68k.Resource written=ResourceFile68k.open(packed).get(App68kCompressedResourceTest.TEST,1);
			if(written==null||written.data().length==0||written.data()[0]!='*')throw new AssertionError("the changed resource is not in the fork");
			tb.resources.closeResFile(ref);
			// mapChanged alone has the map written, and is cleared by the write
			ref=tb.resources.openFile(plain);
			e=App68kSystemSessionChangesTest.updateResFile(tb,cpu,m,ref);if(e!=0)throw new AssertionError("UpdateResFile of the plain file: "+e);
			if(plain.lastModified()!=old||!java.util.Arrays.equals(fork(plain),plainBefore))throw new AssertionError("the plain file was written with nothing changed");
			e=setResFileAttrs(tb,cpu,m,ref,MAP_CHANGED);if(e!=0)throw new AssertionError("SetResFileAttrs: "+e);
			e=App68kSystemSessionChangesTest.updateResFile(tb,cpu,m,ref);if(e!=0)throw new AssertionError("UpdateResFile with mapChanged: "+e);
			if(plain.lastModified()==old)throw new AssertionError("UpdateResFile with mapChanged did not write the file");
			if((getResFileAttrs(tb,cpu,m,ref)&MAP_CHANGED)!=0)throw new AssertionError("mapChanged still set after the write");
			tb.resources.closeResFile(ref);
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K unchanged UpdateResFile test passed");
		System.exit(0);
	}
}
