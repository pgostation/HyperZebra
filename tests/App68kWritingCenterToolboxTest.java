import java.io.File;

/**
 * The Toolbox behaviour The Writing Center 1.05 relies on. It calls GetNextEvent(everyEvent) once right after InitDialogs,
 * ignores what it gets, installs its Apple event handlers and then waits for Open Application: the launch event must not go
 * to that first event call (a launched program comes to the front there). Its picture chooser (SFPGetFile with a hook) names
 * its button from the selection the reply mirrors, so a get dialog's list always has an item selected, as System 7's does.
 */
public class App68kWritingCenterToolboxTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff38,0xa970,0x4a1f); // GetNextEvent(everyEvent, -200(A5)), result ignored
		a.w(0x3b6d,0xff38,0xff2e);              // its what -> -210(A5)
		a.label("loop");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff38,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x4a1f); // WaitNextEvent(everyEvent, -200(A5), 1, nil)
		a.w(0x0c6d,0x0017,0xff38);a.branch(0x66,"loop"); // until kHighLevelEvent
		a.w(0x2b6d,0xff42,0xff2a);              // where (event ID) -> -214(A5)
		// SFGetFile(where, prompt, nil, -1, nil, nil, &reply at -256(A5))
		a.w(0x2f3c,0x0064,0x0064);a.peaPc("prompt");a.w(0x42a7,0x3f3c,0xffff,0x42a7,0x42a7,0x486d,0xff00,0x3f3c,0x0002,0xa9ea);
		a.w(0xa9f4);                            // ExitToShell
		a.label("prompt");a.pstr("");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.standardfile","guest"); // the guest dialog, not the host's file panel
		File dir=new File(new File(System.getProperty("java.io.tmpdir"),"hz68k-test"),"WritingCenter");dir.mkdirs();
		File app=App68kAppDiedEventTest.app(dir,"WritingCenterApp",code1(),0x58c0); // isHighLevelEventAware
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!p.finished&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		if(p.toolbox.windows.order.isEmpty())throw new AssertionError("no Open Application after the first GetNextEvent took it (or no Standard File dialog)");
		Thread.sleep(800);
		int a5=p.toolbox.memory.readLong(0x904);
		int first=p.toolbox.memory.readWord(a5-210),id=p.toolbox.memory.readLong(a5-214);
		if(first==23)throw new AssertionError("the first GetNextEvent got the launch's high-level event");
		if(id!=0x6f617070)throw new AssertionError(String.format("high-level event ID %08X, not 'oapp'",id));
		// the dialog lists the app's folder: its first item is selected, so the old-style reply names it (fType or fName)
		int reply=a5-256;
		if(p.toolbox.memory.readLong(reply+2)==0&&p.toolbox.memory.readByte(reply+10)==0)throw new AssertionError("nothing selected in the get dialog's list");
		App68kStandardFileOldLayoutTest.escape(p);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after Cancel: "+p.exitMessage);
		if(p.exitMessage!=null)throw new AssertionError(p.exitMessage);
		System.out.println("68K Writing Center Toolbox test passed.");
		System.exit(0);
	}
}
