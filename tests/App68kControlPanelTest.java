import java.io.File;

/**
 * A control panel ('cdev' file, no CODE 0) opened by {@link MacApp68k#launchControlPanel}: its window is the union of the
 * 'nrct' rectangles, its port's origin their top left (the 'DITL' items keep the Control Panel's coordinates), the cdev gets initDev when it opens, hitDev with the
 * item number for a click on one of its items and closeDev from the close box, after which the process ends.
 * Run with a display.
 */
public class App68kControlPanelTest {
	/** pascal long cdev(message, item, numItems, CPanelID, event, cdevValue, dialog): 8(A6) dialog, 12 cdevValue, 24 item, 26 message, 28 result. */
	static byte[] cdev(){return cdev(false);}
	/** keepsUnset: initDev hands back the cdevValue it got (cdevUnset, 3), as a panel without storage does (SoftwareFPU 3.07). */
	static byte[] cdev(boolean keepsUnset){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0x0000);                   // LINK A6,#0
		a.w(0x302e,0x001a);                   // MOVE.W 26(A6),D0  message
		a.w(0x4a40);a.branch(0x67,"init");    // initDev
		a.w(0x0c40,0x0001);a.branch(0x67,"hit");
		a.w(0x0c40,0x0002);a.branch(0x67,"close");
		a.w(0x2d6e,0x000c,0x001c);            // MOVE.L cdevValue,result
		a.branch(0x60,"done");
		a.label("init");
		if(keepsUnset)a.w(0x2d6e,0x000c,0x001c); // MOVE.L cdevValue,result
		else a.w(0x2d7c,0x1234,0x5678,0x001c); // MOVE.L #$12345678,result  (the storage "handle")
		a.w(0x3b7c,0x0001,0xff00);            // MOVE.W #1,-$100(A5)
		a.branch(0x60,"done");
		a.label("hit");
		a.w(0x3b6e,0x0018,0xfefe);            // MOVE.W item,-$102(A5)
		a.w(0x2d6e,0x000c,0x001c);
		a.branch(0x60,"done");
		a.label("close");
		a.w(0x3b7c,0x0002,0xfefc);            // MOVE.W #2,-$104(A5)
		a.w(0x2d6e,0x000c,0x001c);
		a.label("done");
		a.w(0x4e5e,0x205f,0x4fef,0x0014,0x4ed0); // UNLK A6; MOVEA.L (SP)+,A0; LEA 20(SP),SP; JMP (A0)
		return a.assemble();
	}

	static File buildControlPanel(File file) throws Exception {return buildControlPanel(file,false);}
	static File buildControlPanel(File file,boolean keepsUnset) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		int id=ControlPanelHost68k.CPANEL_ID;
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),id,"Test cdev",0,cdev(keepsUnset)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("mach"),id,null,0,new byte[]{(byte)0xff,(byte)0xff,0,0}));
		// one rectangle in the classic Control Panel coordinates (the cdev area starts at 87,-1): 100x100
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("nrct"),id,null,0,new byte[]{0,1, (byte)0xff,(byte)0xff, 0,87, 0,99, 0,(byte)187}));
		// one push button "Hi" at 9,97-29,157 in those coordinates: 10,10-30,70 in the window
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),id,null,0,new byte[]{0,0, 0,0,0,0, 0,9, 0,97, 0,29, 0,(byte)157, 4, 2,'H','i'}));
		rf.write();
		return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=buildControlPanel(new File(dir,"TestPanel"));
		if(!MacApp68k.isControlPanel(file))throw new AssertionError("the cdev file is not recognized as a control panel");
		if(MacApp68k.isApplication(file))throw new AssertionError("the cdev file passes for an application");
		MacApp68k process=MacApp68k.launchControlPanel(file);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the control panel did not open a window: "+process.exitMessage);
		Thread.sleep(800);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);
		if(!w.visible||!w.goAway)throw new AssertionError("expected a visible window with a close box");
		if(w.width!=100||w.height!=100)throw new AssertionError("window is "+w.width+"x"+w.height+", expected the nrct union 100x100");
		if(!"TestPanel".equals(w.title))throw new AssertionError("window title '"+w.title+"', expected the file name");
		int portTop=(short)process.memory.readWord(w.record+16),portLeft=(short)process.memory.readWord(w.record+18);
		if(portTop!=-1||portLeft!=87)throw new AssertionError("port origin "+portLeft+","+portTop+", expected the classic cdev area's 87,-1");
		if(process.memory.readWord(process.a5-0x100)!=1)throw new AssertionError("initDev was not sent");
		System.out.println("control panel window "+w.width+"x"+w.height+" '"+w.title+"' opened, initDev sent");

		MacAppHost.of(process).injectClick(w.record,40,20,1); // the button at 10,10-30,70
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&process.memory.readWord(process.a5-0x102)!=1)Thread.sleep(50);
		int item=process.memory.readWord(process.a5-0x102);
		if(item!=1)throw new AssertionError("hitDev item "+item+", expected 1 for the button");
		System.out.println("click on the button: hitDev item "+item);

		process.toolbox.events.postGoAway(w.record);
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the control panel process kept running after its close box: "+process.exitMessage);
		if(process.memory.readWord(process.a5-0x104)!=2)throw new AssertionError("closeDev was not sent");
		if(process.exitMessage!=null)throw new AssertionError("the process ended with: "+process.exitMessage);
		System.out.println("close box: closeDev sent, process ended.");
		// initDev answering cdevUnset is no error (only cdevGenErr, cdevMemErr and cdevResErr are)
		MacApp68k unset=MacApp68k.launchControlPanel(buildControlPanel(new File(dir,"UnsetPanel"),true));
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!unset.finished&&(unset.toolbox==null||unset.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(unset.finished||unset.toolbox==null||unset.toolbox.windows.order.isEmpty())throw new AssertionError("a panel whose initDev returns cdevUnset did not open: "+unset.exitMessage);
		System.out.println("initDev returning cdevUnset: the panel opens.");
		System.out.println("68K control panel test passed.");
		System.exit(0);
	}
}
