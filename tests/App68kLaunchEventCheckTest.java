import java.io.File;

/**
 * ClarisWorks 2.1 installs its Apple event handlers and then calls GetNextEvent(highLevelEventMask) once to see whether it
 * was launched with an Apple event; with nothing there it put up its New Document dialog itself, and the 'oapp' that came
 * later put it up a second time. A program with its 'oapp' handler installed gets the launch event in its first event
 * call (The Writing Center, which makes that call before installing handlers, does not: App68kWritingCenterToolboxTest).
 */
public class App68kLaunchEventCheckTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// AEInstallEventHandler('aevt', 'oapp', handler, 0, false)
		a.w(0x4267,0x2f3c,0x6165,0x7674,0x2f3c,0x6f61,0x7070);a.peaPc("handler");a.w(0x42a7,0x4267,0x303c,0x091f,0xa816,0x544f);
		a.w(0x4267,0x3f3c,0x0400,0x486d,0xff38,0xa970,0x4a1f); // GetNextEvent(highLevelEventMask, -200(A5)), result ignored
		a.w(0x3b6d,0xff38,0xff2e);              // its what -> -210(A5)
		a.w(0x2b6d,0xff42,0xff2a);              // where (event ID) -> -214(A5)
		a.w(0x3b7c,0x0001,0xff28);              // done -> -216(A5)
		a.label("loop");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff38,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x4a1f); // WaitNextEvent(everyEvent, -200(A5), 1, nil)
		a.branch(0x60,"loop");
		a.label("handler");
		a.w(0x205f,0x4fef,0x000c,0x4257,0x4ed0); // pop return, drop the three arguments, noErr
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(new File(System.getProperty("java.io.tmpdir"),"hz68k-test"),"LaunchEventCheck");dir.mkdirs();
		File app=App68kAppDiedEventTest.app(dir,"LaunchEventCheckApp",code1(),0x58c0); // isHighLevelEventAware
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+15000;int a5=0;
		while(System.currentTimeMillis()<deadline&&!p.finished){
			if(p.toolbox!=null){a5=p.toolbox.memory.readLong(0x904);if(a5!=0&&p.toolbox.memory.readWord(a5-216)==1)break;}
			Thread.sleep(50);
		}
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		if(a5==0||p.toolbox.memory.readWord(a5-216)!=1)throw new AssertionError("never got past its first GetNextEvent");
		int first=p.toolbox.memory.readWord(a5-210),id=p.toolbox.memory.readLong(a5-214);
		p.kill();p.thread.join(5000);
		if(first!=23)throw new AssertionError("the first GetNextEvent after AEInstallEventHandler got what="+first+", not the launch's high-level event");
		if(id!=0x6f617070)throw new AssertionError(String.format("high-level event ID %08X, not 'oapp'",id));
		System.out.println("68K launch event check test passed.");
		System.exit(0);
	}
}
