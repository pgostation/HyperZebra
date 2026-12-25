import java.io.File;

/**
 * A desk accessory ('DRVR' 12 in a file of its own, as System 7's 'dfil' files) opened by
 * {@link MacApp68k#launchDeskAccessory}, the way the Finder's LaunchDeskAccessory does: the driver is installed at unit 12
 * (refNum -13) and opened; the invisible window its open routine makes is shown by the Desk Manager; a key typed in it
 * arrives as accEvent through SystemEvent - once, though the host loop's GetNextEvent has already offered it - accRun comes every dCtlDelay ticks through SystemTask; the close box closes the
 * accessory (close routine) and ends the process. Run with a display.
 */
public class App68kDeskAccessoryTest {
	static final int UNIT=12;

	/** DRVR: flags dNeedTime|dCtlEnable, delay 1, event mask keyDown|mouseDown|update|activate, routine offsets, name. */
	static byte[] driver(){
		String name="\0Test DA";
		int header=18+1+name.length();header+=header&1;
		Mini68kAssembler a=new Mini68kAssembler(0);
		int open=a.here();
		a.w(0x48e7,0x0060);                   // MOVEM.L A1-A2,-(SP)
		a.w(0x2449);                          // MOVEA.L A1,A2        DCE
		a.w(0x2f3c,0x00a0,0x0104);            // MOVE.L #(160,260),-(SP)   bottom, right
		a.w(0x2f3c,0x0064,0x0064);            // MOVE.L #(100,100),-(SP)   top, left
		a.w(0x204f);                          // MOVEA.L SP,A0        &bounds
		a.w(0x42a7,0x42a7);                   // CLR.L -(SP) (result); CLR.L -(SP) (wStorage)
		a.w(0x2f08);                          // MOVE.L A0,-(SP)      bounds
		a.peaPc("title");                     // PEA title(PC)
		a.w(0x4267);                          // CLR.W -(SP)          visible = FALSE (the Desk Manager shows it)
		a.w(0x3f3c,0x0004);                   // MOVE.W #noGrowDocProc,-(SP)
		a.w(0x2f3c,0xffff,0xffff);            // MOVE.L #-1,-(SP)     behind
		a.w(0x3f3c,0x0100);                   // MOVE.W #TRUE,-(SP)   goAway
		a.w(0x42a7);                          // CLR.L -(SP)          refCon
		a.w(0xa913);                          // _NewWindow
		a.w(0x205f,0x508f);                   // MOVEA.L (SP)+,A0; ADDQ.L #8,SP
		a.w(0x316a,0x0018,0x006c);            // MOVE.W dCtlRefNum(A2),windowKind(A0)
		a.w(0x2548,0x001e);                   // MOVE.L A0,dCtlWindow(A2)
		a.w(0x4cdf,0x0600);                   // MOVEM.L (SP)+,A1-A2
		a.w(0x7000,0x4e75);                   // MOVEQ #0,D0; RTS
		int prime=a.here();
		a.w(0x7000,0x4e75);
		int control=a.here();
		a.w(0x3028,0x001a);                   // MOVE.W csCode(A0),D0
		a.w(0x0c40,DeskAccessories68k.ACC_EVENT);a.branch(0x66,"notEvent");
		a.w(0x2268,0x001c);                   // MOVEA.L csParam(A0),A1   the EventRecord
		a.w(0x0c51,0x0003);a.branch(0x66,"done"); // keyDown?
		a.w(0x1029,0x0005);                   // MOVE.B message+3(A1),D0  the character
		a.w(0x1b40,0xff00);                   // MOVE.B D0,-$100(A5)
		a.w(0x526d,0xfefa);                   // ADDQ.W #1,-$106(A5)   keys seen
		a.branch(0x60,"done");
		a.label("notEvent");
		a.w(0x0c40,DeskAccessories68k.ACC_RUN);a.branch(0x66,"done");
		a.w(0x526d,0xfefe);                   // ADDQ.W #1,-$102(A5)
		a.label("done");
		a.w(0x7000,0x4e75);
		int close=a.here();
		a.w(0x2f09);                          // MOVE.L A1,-(SP)
		a.w(0x2f29,0x001e);                   // MOVE.L dCtlWindow(A1),-(SP)
		a.w(0xa914);                          // _DisposeWindow
		a.w(0x225f);                          // MOVEA.L (SP)+,A1
		a.w(0x42a9,0x001e);                   // CLR.L dCtlWindow(A1)
		a.w(0x3b7c,0x0002,0xfefc);            // MOVE.W #2,-$104(A5)
		a.w(0x7000,0x4e75);
		a.label("title");
		a.pstr("DA");
		byte[] body=a.assemble();
		byte[] d=new byte[header+body.length];
		int[] words={0x2400,1,(1<<1)|(1<<3)|(1<<6)|(1<<8),0,header+open,header+prime,header+control,header+prime,header+close};
		for(int i=0;i<words.length;i++){d[i*2]=(byte)(words[i]>>8);d[i*2+1]=(byte)words[i];}
		d[18]=(byte)name.length();for(int i=0;i<name.length();i++)d[19+i]=(byte)name.charAt(i);
		System.arraycopy(body,0,d,header,body.length);
		return d;
	}

	static File buildAccessory(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DRVR"),UNIT,"\0Test DA",0,driver()));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=buildAccessory(new File(dir,"TestDA"));
		if(!MacApp68k.isDeskAccessory(file))throw new AssertionError("the 'DRVR' file is not recognized as a desk accessory");
		if(MacApp68k.isApplication(file)||MacApp68k.isControlPanel(file))throw new AssertionError("the 'DRVR' file passes for an application or a control panel");
		MacApp68k process=MacApp68k.launchDeskAccessory(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||!process.toolbox.windows.order.get(0).visible))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the accessory did not open a window: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		if(!w.visible)throw new AssertionError("the accessory's window was not shown by OpenDeskAcc");
		int kind=(short)process.memory.readWord(w.record+108);
		if(kind!=~UNIT)throw new AssertionError("windowKind "+kind+", expected the refNum "+~UNIT);
		if(!process.toolbox.desk.isOpen(~UNIT))throw new AssertionError("the accessory is not open at refNum "+~UNIT);
		if(!"DA".equals(w.title)||w.width!=160||w.height!=60)throw new AssertionError("window '"+w.title+"' "+w.width+"x"+w.height+", expected 'DA' 160x60");
		System.out.println("accessory open at refNum "+kind+": window '"+w.title+"' "+w.width+"x"+w.height+" shown");

		Thread.sleep(500);
		int runs=process.memory.readWord(process.a5-0x102);
		if(runs<=0)throw new AssertionError("no accRun from SystemTask");
		System.out.println("accRun calls so far: "+runs);

		MacAppHost.of(process).injectKey(w.record,'k');
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&process.memory.readByte(process.a5-0x100)!='k')Thread.sleep(50);
		if(process.memory.readByte(process.a5-0x100)!='k')throw new AssertionError("the key did not reach the accessory (accEvent)");
		Thread.sleep(500);
		int keys=process.memory.readWord(process.a5-0x106);
		if(keys!=1)throw new AssertionError("the key reached the accessory "+keys+" times (GetNextEvent's SystemEvent and the host's own call both passed it on)");
		System.out.println("key 'k' arrived as accEvent, once");

		process.toolbox.events.postGoAway(w.record);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the accessory's process kept running after its close box: "+process.exitMessage);
		if(process.memory.readWord(process.a5-0x104)!=2)throw new AssertionError("the close routine was not called");
		if(process.exitMessage!=null)throw new AssertionError("the process ended with: "+process.exitMessage);
		System.out.println("close box: close routine called, process ended.");
		System.out.println("68K desk accessory test passed.");
		System.exit(0);
	}
}
