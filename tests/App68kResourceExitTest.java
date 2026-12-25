import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * Resource Manager traps leave D0 = ResErr (high word 0) and A0 = 0, as the ROM's StdExit does; ResError leaves them alone.
 * EGWord 5.0's save routine returns DetachResource's D0 as its own result and reported a disk error (-27890, the Handle's
 * low word) when D0 still held the Handle. The System file also lists a 'FOND' for each family the host fonts stand in for:
 * EGWord builds its font menus with CountResources/GetIndResource('FOND') and showed empty ones. DetachResource clears the
 * Handle's resource bit (HGetState), as HClrRBit does.
 */
public class App68kResourceExitTest {
	static final int TEST=ResourceFile68k.fourcc("TEST"),FOND=ResourceFile68k.fourcc("FOND");

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-resexit-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final File file=App68kMapChainTest.resourceFile(new File(dir,"Doc"),1);
		final MacApp68k p=MacApp68k.launch(app,null);
		App68kSmokeTest.waitForProgramCode(p,20000);
		while(p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;
			tb.resources.useResFile(tb.resources.openFile(file));
			int h=App68kMapChainTest.getResource(tb,cpu,m,1);if(h==0)throw new AssertionError("GetResource TEST 1");
			cpu.a[0]=h;tb.handle(cpu,0xa069,0);
			if((cpu.d[0]&0x20)==0)throw new AssertionError("HGetState of a resource: resource bit set (got $"+Integer.toHexString(cpu.d[0])+")");
			int sp=cpu.a[7];cpu.a[7]-=4;m.writeLong(cpu.a[7],h);cpu.d[0]=0x12345678;cpu.a[0]=0x1234;
			if(!tb.handle(cpu,0xa992,0))throw new AssertionError("DetachResource handled");
			// a detached resource is a plain block: FutureBASIC's DEF DISPOSEH refuses a Handle whose resource bit is set
			// (二郎の苦悩 stopped with "You cannot use DEF DISPOSEH on a resource handle"); HSetRBit/HClrRBit set and clear it
			int d0=cpu.d[0],a0=cpu.a[0];
			cpu.a[0]=h;tb.handle(cpu,0xa069,0);
			if((cpu.d[0]&0x20)!=0)throw new AssertionError("HGetState after DetachResource: resource bit cleared (got $"+Integer.toHexString(cpu.d[0])+")");
			cpu.a[0]=h;tb.handle(cpu,0xa067,0);cpu.a[0]=h;tb.handle(cpu,0xa069,0);
			if((cpu.d[0]&0x20)==0)throw new AssertionError("HSetRBit sets the resource bit");
			cpu.a[0]=h;tb.handle(cpu,0xa068,0);cpu.a[0]=h;tb.handle(cpu,0xa069,0);
			if((cpu.d[0]&0x20)!=0)throw new AssertionError("HClrRBit clears the resource bit");
			cpu.d[0]=d0;cpu.a[0]=a0;
			if(cpu.a[7]!=sp)throw new AssertionError("DetachResource pops its Handle");
			if(cpu.d[0]!=0||cpu.a[0]!=0)throw new AssertionError("DetachResource: D0=$"+Integer.toHexString(cpu.d[0])+" A0=$"+Integer.toHexString(cpu.a[0])+" (want 0/0)");
			cpu.a[7]-=4;m.writeLong(cpu.a[7],h);cpu.d[0]=-1;
			if(!tb.handle(cpu,0xa992,0))throw new AssertionError("DetachResource handled");
			if(cpu.d[0]!=0xff40)throw new AssertionError("DetachResource of a detached Handle: D0=$"+Integer.toHexString(cpu.d[0])+" (want resNotFound $FF40)");
			cpu.d[0]=0x5555;cpu.a[7]-=2;
			if(!tb.handle(cpu,0xa9af,0))throw new AssertionError("ResError handled");
			short err=(short)m.readWord(cpu.a[7]);cpu.a[7]=sp;
			if(err!=-192||cpu.d[0]!=0x5555)throw new AssertionError("ResError: result "+err+" D0=$"+Integer.toHexString(cpu.d[0])+" (want -192, D0 untouched)");
			cpu.a[7]-=6;m.writeLong(cpu.a[7],FOND);
			if(!tb.handle(cpu,0xa99c,0))throw new AssertionError("CountResources handled");
			int fonds=m.readWord(cpu.a[7]);cpu.a[7]=sp; // the type popped, the count in the word left
			if(fonds<10)throw new AssertionError("CountResources('FOND') = "+fonds+": the host-rendered families have no FOND");
			// a suitcase in the Fonts folder replaces the stand-in of its family (a System Folder with fonts installed,
			// as Microsoft Office's "Equation Editor Fonts" with a FOND 20 "Times"), so the stand-in checked is that of a family no installed suitcase has
			java.util.Set<Integer> installed=new java.util.HashSet<Integer>();
			for(ResourceFile68k.Resource r:InstalledFonts68k.systemResources())if(r.type==FOND)installed.add(r.id);
			int family=-1;String familyName=null;
			for(Object[] f:new Object[][]{{20,"Times"},{21,"Helvetica"},{22,"Courier"},{3,"Geneva"},{4,"Monaco"},{2,"New York"}})
				if(!installed.contains((Integer)f[0])){family=(Integer)f[0];familyName=(String)f[1];break;}
			if(family>=0){
				ResourceFile68k.Resource standIn=tb.resources.findNamed(FOND,familyName,false);
				if(standIn==null||standIn.id!=family)throw new AssertionError("FOND '"+familyName+"' ("+family+"): "+standIn);
				byte[] d=standIn.data();
				if(d.length<60||((d[2]&0xff)<<8|(d[3]&0xff))!=family||d[52]!=0||d[53]!=0)throw new AssertionError("FOND header: family "+family+", one association entry");
			}
			// a fork the Resource Manager opened for writing is read/write through its refNum (MPW's ILink lays out its output's
			// fork itself with GetEOF/SetFPos/Write after FSpOpenResFile(fsRdWrPerm)); what it wrote is in the file after CloseResFile
			final File written=App68kMapChainTest.resourceFile(new File(file.getParentFile(),"Doc2"),2);
			int before=ResourceFile68k.readForkBytes(written,null).length;
			int ref=tb.resources.openFile(written,3);int pb=m.allocate(80,2),buf=m.allocate(4,2);m.writeLong(buf,0x4d505721); // 'MPW!'
			m.fill(pb,80,0);m.writeWord(pb+24,ref);m.writeLong(pb+32,buf);m.writeLong(pb+36,4);m.writeWord(pb+44,2);m.writeLong(pb+46,0); // at the end
			cpu.a[0]=pb;tb.handle(cpu,0xa003,0);
			if((short)m.readWord(pb+16)!=0||m.readLong(pb+40)!=4)throw new AssertionError("Write through a writable Resource Manager refNum: "+(short)m.readWord(pb+16));
			tb.resources.closeResFile(ref);
			byte[] after=ResourceFile68k.readForkBytes(written,null);
			if(after.length!=before+4||after[after.length-4]!='M'||after[after.length-1]!='!')throw new AssertionError("the written bytes reached the fork ("+before+" -> "+after.length+")");
			ref=tb.resources.openFile(written,1);m.writeWord(pb+24,ref);cpu.a[0]=pb;tb.handle(cpu,0xa003,0);
			if((short)m.readWord(pb+16)!=-61)throw new AssertionError("a read-only (fsRdPerm) open stays read-only: "+(short)m.readWord(pb+16));
			tb.resources.closeResFile(ref);
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K resource exit test passed");
		System.exit(0);
	}
}
