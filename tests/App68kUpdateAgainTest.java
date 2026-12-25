import java.io.File;

/**
 * Update events are made from the update region (CheckUpdate): one the program does not answer comes again until BeginUpdate/EndUpdate
 * or ValidRect empties the region. ｼｽﾃﾑｿﾌﾄｴﾃﾞｨﾀ 2.0's 表現チェック plug-in InvalRects its 原文 pane in a state that ignores events and
 * draws it from the next update: given once, the pane stayed blank. Here the program ignores two updates and answers the third, then
 * never answers one: that must not take the null events away for good. Run with a display.
 */
public class App68kUpdateAgainTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0004,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, noGrowDocProc, behind -1)
		a.w(0x2b5f,0xff58,0x2f2d,0xff58,0xa873);                              // -> -168(A5); SetPort
		a.label("first");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x42a7,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent,&event,0,nil)
		a.w(0x0c6d,0x0006,0xff60);a.branch(0x66,"firstOther");                // updateEvt?
		a.w(0x526d,0xff56,0x0c6d,0x0003,0xff56);a.branch(0x6d,"first");       // count -170(A5): the first two are not answered
		a.w(0x2f2d,0xff62,0xa922,0x2f2d,0xff62,0xa923);a.branch(0x60,"first"); // BeginUpdate(message); EndUpdate(message)
		a.label("firstOther");
		a.w(0x4a6d,0xff60);a.branch(0x66,"first");
		a.w(0x4a6d,0xff56);a.branch(0x67,"first");                            // a null event once the update was seen
		a.peaPc("rect");a.w(0xa928);                                          // InvalRect
		a.label("second");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x42a7,0x42a7,0xa860,0x4a5f);
		a.w(0x0c6d,0x0006,0xff60);a.branch(0x66,"secondOther");
		a.w(0x526d,0xff54);a.branch(0x60,"second");                           // count -172(A5), never answered
		a.label("secondOther");
		a.w(0x4a6d,0xff60);a.branch(0x66,"second");
		a.w(0x4a6d,0xff54);a.branch(0x67,"second");
		a.w(0x7001,0x2b40,0xff5c);                                            // done -> -164(A5)
		a.label("loop");a.w(0xa9b4);a.branch(0x60,"loop");
		a.label("bounds");a.w(100,100,200,300);
		a.label("rect");a.w(10,10,20,20);
		a.label("title");a.pstr("Update");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=new File(dir,"UpdateAgainApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();
		MacApp68k p=MacApp68k.launch(app,null);
		boolean done=App68kSmokeTest.waitForLong(p,-164,20000);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		int a5=p.cpu.a[5],answered=(short)p.memory.readWord(a5-170),ignored=(short)p.memory.readWord(a5-172);
		System.out.println("updates until answered "+answered+", never answered "+ignored+", done "+done);
		if(answered!=3)throw new AssertionError("the update should come until it is answered, the third time here: "+answered);
		if(ignored<2)throw new AssertionError("an update nobody answers should come again: "+ignored);
		if(!done)throw new AssertionError("an update nobody answers took the null events away");
		System.out.println("App68kUpdateAgainTest passed");
		System.exit(0);
	}
}
