import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * The undocumented Layer Manager ($A829): EachWindow (selector -8) calls a Pascal procedure for each window with 20 bytes of
 * arguments (layer, stop window, parent, proc, refCon) and leaves only its OSErr on the stack. Kaleidoscope's control panel
 * redraws its windows this way when the scheme changes; ignored, the arguments stayed on the stack and the panel crashed.
 */
public class App68kLayerManagerTest {
	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-layer-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final MacApp68k p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;
			// pascal short proc(WindowPtr window, LayerPtr layer, void *refCon): counts the windows into *refCon, 0 = go on
			int proc=m.allocate(16,2),counter=m.allocate(4,2);m.writeWord(counter,0);
			int[] code={0x206f,0x0004,0x5250,0x426f,0x0010,0x4e74,0x000c}; // movea.l 4(a7),a0; addq.w #1,(a0); clr.w 16(a7); rtd #12
			for(int i=0;i<code.length;i++)m.writeWord(proc+2*i,code[i]);
			int windows=0;for(int w=m.readLong(0x9d6);w!=0;w=m.readLong(w+144))windows++;
			int sp=cpu.a[7];
			cpu.a[7]-=2;m.writeWord(cpu.a[7],0xffff);cpu.pushLong(0);cpu.pushLong(-1);cpu.pushLong(0);cpu.pushLong(proc);cpu.pushLong(counter);
			cpu.d[0]=0xfff8;
			if(!tb.handle(cpu,0xa829,0))throw new AssertionError("$A829 handled");
			if(cpu.a[7]!=sp-2)throw new AssertionError("EachWindow pops its 20 bytes of arguments, leaving its result: SP "+Integer.toHexString(cpu.a[7])+" expected "+Integer.toHexString(sp-2));
			if(m.readWord(cpu.a[7])!=0)throw new AssertionError("noErr");
			if(windows<1||m.readWord(counter)!=windows)throw new AssertionError("the procedure ran for each of the "+windows+" windows: "+m.readWord(counter));
			cpu.a[7]=sp;
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K Layer Manager test passed");
		System.exit(0);
	}
}
