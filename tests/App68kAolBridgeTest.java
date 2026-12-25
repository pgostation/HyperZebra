import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * The XCMD bridge as the XCMDs_AOL externals need it (Oct 24 2026): Balloon Help is HyperCard's one setting for every external
 * (Inflate's/BHelp's "ON" was lost with its one-shot VM) and off is hmHelpDisabled; a file an external opened keeps its VM for the
 * next call (File Utilities' FSOpen / GetEOF); an external called from HyperTalk while another external's call runs joins that VM
 * (Dialoger's callback handler calling dChanger); A4 points at a harmless block at entry (Core Collection's BootVolume wrote
 * over the trap table at $548); an unknown callback request is xresNotImp (Double-XX's answer•); ZeroTermHandle answers its
 * Handle (TinyEdit); EvalExpr of a property of a missing card fails (Xrules' chain); SendHCMessage "tabkey" is HyperCard's own
 * tab (FastTab); CloseXWindow sends the window its xCloseEvt (XMover's Close, HyperCard J-2.3 measured) and HyperCard offers its
 * window properties to the external first (ListTable); low memory MBState, MaxMem/zcbFree, GetHandleSize(NIL), Gestalt
 * 'hdwr'/'crm '/'conn', SndManagerStatus, the folder SetDefaultDir left, keys typed between two calls, $11 in dialog text.
 * A window an external makes in a nested call gets its xOpenEvt when that call returns (PowerPalettes' SuperPalette, HyperCard
 * J-2.3 measured); a modeless dialog shown with an update waiting is drawn once the call returns (Palette XFCN's palette); the
 * scripts' screen for a stack with 68K externals is there before its first external runs (Semi-Modal Window Demo). A script set
 * on another thread while the script thread looks for a handler leaves no NullPointerException (SendAEData's slow probe run).
 * Headless; the code is assembled here.
 */
public class App68kAolBridgeTest {
	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-aol").toFile().getCanonicalFile();
		PCARD saved=PCARD.pc;
		try{
			initializeScriptEngine();
			balloonsAreHyperCards(dir);
			openFileKeepsTheVm(dir);
			nestedExternalJoinsTheRunningVm(dir);
			strayA4(dir);
			unknownCallbackIsNotImplemented(dir);
			zeroTermHandleAnswersTheHandle(dir);
			evalExprPropertyOfMissingCardFails();
			sendHCMessageTabKeyIsHyperCards(dir);
			closeXWindowSendsCloseEvent(dir);
			lowMemoryAndManagers(dir);
			defaultDirectoryCarriesOver(dir);
			keysTypedBetweenCalls(dir);
			commandKeyGlyphInText(dir);
			nestedCallOpensItsWindow(dir);
			dialogUpdateAfterTheCall(dir);
			scriptsSeeTheExternalsScreen(dir);
			doMenuBackgroundInTheBrowseTool(dir);
			handlerListAfterAScriptSetElsewhere(dir);
		}finally{PCARD.pc=saved;HelpManager68k.setHyperCardBalloons(false);TTalk.externalFileDialogFolder=null;Xcmd68k.stackClosing(null);deleteTree(dir);}
		System.out.println("App68kAolBridgeTest passed");
		System.exit(0);
	}

	// ------------------------------------------------------------------ Balloon Help

	/** HMSetBalloons in one one-shot VM is seen by HMGetBalloons in the next; HMShowBalloon with balloons off is -850. */
	static void balloonsAreHyperCards(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"BH"),"BH");
		HelpManager68k.setHyperCardBalloons(false);
		check(Integer.toUnsignedString(-850).equals(run(stack,"showBalloon",showBalloon())),"HMShowBalloon with Balloon Help off is hmHelpDisabled");
		check("0".equals(run(stack,"setOn",setBalloons(true))),"HMSetBalloons answers noErr");
		check(Xcmd68k.sessions().isEmpty(),"the call left nothing: its VM went");
		check("1".equals(run(stack,"getBalloons",getBalloons())),"another external's fresh VM sees Balloon Help on");
		check(HelpManager68k.hyperCardBalloons(),"Balloon Help is on for HyperCard");
		check(!Integer.toUnsignedString(-850).equals(run(stack,"showBalloon2",showBalloon())),"no hmHelpDisabled once it is on");
		run(stack,"setOff",setBalloons(false));
		check("0".equals(run(stack,"getBalloons2",getBalloons())),"and off again");
		Xcmd68k.stackClosing(stack);
	}
	private static byte[] setBalloons(boolean on){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x4267,0x3f3c,on?0x0100:0);a.w(0x303c,0x0104,0xa830);a.w(0x301f,0x48c0); // CLR.W -(SP); MOVE.W #on,-(SP); MOVE.W #$0104,D0; _Pack14; MOVE.W (SP)+,D0; EXT.L D0
		returnD0(a);return a.assemble();
	}
	private static byte[] getBalloons(){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x4267,0x7003,0xa830,0x301f,0xe048,0x0280,0x0000,0x00ff); // CLR.W -(SP); MOVEQ #3,D0; _Pack14; MOVE.W (SP)+,D0; LSR.W #8,D0; ANDI.L #$FF,D0
		returnD0(a);return a.assemble();
	}
	private static byte[] showBalloon(){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x4267);for(int i=0;i<4;i++)a.w(0x42a7);for(int i=0;i<3;i++)a.w(0x4267); // result; aHelpMsg NIL, tip, altRect, tipProc; theProc, variant, method
		a.w(0x303c,0x0b01,0xa830,0x301f,0x48c0); // MOVE.W #$0B01,D0; _Pack14 (HMShowBalloon); MOVE.W (SP)+,D0; EXT.L D0
		returnD0(a);return a.assemble();
	}

	// ------------------------------------------------------------------ open files

	/** _Open in one call, _GetEOF on that refNum in the next (rfNumErr -51 when the VM went with the open file), _Close. */
	static void openFileKeepsTheVm(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"FU"),"FU");
		Files.write(new File(stack.file.getParentFile(),"data.txt").toPath(),"twelve bytes".getBytes(StandardCharsets.US_ASCII));
		Mini68kAssembler open=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		open.leaPc("pb",0);open.leaPc("name",1);open.w(0x2149,0x0012,0x4268,0x0016,0x117c,0x0003,0x001b); // ioNamePtr, ioVRefNum 0, ioPermssn fsRdWrPerm
		open.w(0xa000,0x48c0,0x4a40);open.branch(0x66,"done");                    // _Open; EXT.L D0; TST.W D0; BNE done
		open.leaPc("pb",0);open.w(0x3028,0x0018,0x48c0);                           // D0 = ioRefNum
		open.label("done");returnD0(open);
		open.label("pb");for(int i=0;i<40;i++)open.w(0);open.label("name");open.pstr("data.txt");
		String ref=run(stack,"FSOpen",open.assemble());
		int refNum=Integer.parseInt(ref);
		check(refNum>0,"_Open answers a refNum: "+ref);
		check(!Xcmd68k.sessions().isEmpty(),"an open file keeps the external's VM");
		check("12".equals(run(stack,"GetEOF",refCall(refNum,0xa011,true))),"the next external's GetEOF reads the open file's length");
		check("0".equals(run(stack,"FSClose",refCall(refNum,0xa001,false))),"and _Close closes it");
		Xcmd68k.stackClosing(stack);
	}
	private static byte[] refCall(int refNum,int trap,boolean eof){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.leaPc("pb",0);a.w(0x317c,refNum,0x0018,trap,0x48c0,0x4a40);a.branch(0x66,"done"); // ioRefNum; trap; EXT.L D0; TST.W D0; BNE done
		if(eof){a.leaPc("pb",0);a.w(0x2028,0x001c);}                              // D0 = ioMisc (the EOF)
		a.label("done");returnD0(a);
		a.label("pb");for(int i=0;i<40;i++)a.w(0);
		return a.assemble();
	}

	// ------------------------------------------------------------------ nested externals

	/** Outer marks ApplScratch ($A78) and runs `put Inner() into gNested` with SendCardMessage; Inner reads the mark. */
	static void nestedExternalJoinsTheRunningVm(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"DL"),"DL");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			Mini68kAssembler inner=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			inner.w(0x2038,0x0a78);returnD0(inner);                                   // MOVE.L $0A78.W,D0
			File innerFile=new File(stack.file.getParentFile(),"XFCN_68k_2_Inner.data");Files.write(innerFile.toPath(),inner.assemble());
			stack.rsrc.addXcmd(new Rsrc.xcmdClass("2","function","Inner",innerFile.getName(),"mac68k","4"));
			Mini68kAssembler outer=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			outer.w(0x21fc).l(0x12345678).w(0x0a78);                                  // MOVE.L #$12345678,$0A78.W
			outer.w(0x206f,0x0004);outer.leaPc("msg",1);outer.w(0x2149,0x0050,0x317c,0x0001,0x004c,0x2268,0x0048,0x4e91); // SendCardMessage
			outer.w(0x7000);returnD0(outer);
			outer.label("msg");outer.pstr("put Inner() into gNested");
			run(stack,"Outer",outer.assemble());
			check("305419896".equals(global("gnested")),"the external called from the running external's handler ran in its VM: "+global("gnested"));
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}

	// ------------------------------------------------------------------ A4

	/** An external without SetUpA4 that writes A4-relative globals ($548(A4)) leaves the trap table at $548 alone. */
	static void strayA4(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"A4"),"A4");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x297c).l(0x443a0054).w(0x0548);                                          // MOVE.L #"D:"..,$548(A4) (BootVolume's global)
		a.w(0x2038,0x0548);                                                           // MOVE.L $0548.W,D0: StripAddress's trap table entry
		returnD0(a);
		String entry=run(stack,"BootVolume",a.assemble());
		check(!Integer.toUnsignedString(0x443a0054).equals(entry),"A4-relative globals do not land in low memory: "+entry);
		Mini68kAssembler b=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		b.w(0x200c);returnD0(b);                                                      // MOVE.L A4,D0
		check(Long.parseLong(run(stack,"A4",b.assemble()))>=0x10000,"A4 is not 0 at entry");
		Xcmd68k.stackClosing(stack);
	}

	// ------------------------------------------------------------------ callbacks

	/** Request 16384 (Double-XX's shell) is xresNotImp and the external goes on; one of HyperCard's own numbers still stops. */
	static void unknownCallbackIsNotImplemented(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"DX"),"DX");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x206f,0x0004,0x317c,0x4000,0x004c,0x2268,0x0048,0x4e91);                // request 16384; JSR entryPoint
		a.w(0x206f,0x0004,0x3028,0x004e,0x48c0);                                      // D0 = result
		returnD0(a);
		check("2".equals(run(stack,"answer",a.assemble())),"an unknown request is xresNotImp");
		check(HyperCard68kCallbacks.hyperCardRequest(250)&&HyperCard68kCallbacks.hyperCardRequest(33)&&!HyperCard68kCallbacks.hyperCardRequest(16384),"HyperCard's own blocks");
		Xcmd68k.stackClosing(stack);
	}

	/** ZeroTermHandle (32) leaves its Handle in outArgs[0] (CompileIt!'s glue answers it: TinyEdit's `the text of window`). */
	static void zeroTermHandleAnswersTheHandle(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"ZT"),"ZT");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
		int block=memory.allocate(128,2);memory.fill(block,128,0);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		int handle=api.createHandle("abc".getBytes(StandardCharsets.US_ASCII));
		memory.writeLong(block+80,handle);
		callbacks.handle(32);
		check(memory.readWord(block+78)==0&&memory.readLong(block+112)==handle,"ZeroTermHandle: xresSucc, outArgs[0] = the Handle");
		check(api.handleSize(handle)==4,"the Handle got its terminator");
	}

	/** EvalExpr of a property of something that is not there fails (Xrules' "the short name of card "PASSENGERS"");
	 *  card references and words alone stay their own text (HC J-2.3 measured). */
	static void evalExprPropertyOfMissingCardFails(){
		for(String failure:new String[]{"the short name of card \"PASSENGERS\"","item 1 of the origin of cd window","the commondata of window id 1048736"})
			check(HyperCard68kCallbacks.literalOnFailure(failure)==null,"EvalExpr \""+failure+"\" fails");
		for(String literal:new String[]{"cd alpha","cd 99","foo bar","1+"})
			check(literal.equals(HyperCard68kCallbacks.literalOnFailure(literal)),"EvalExpr \""+literal+"\" is its text");
	}

	/** SendHCMessage "tabkey" from the stack's own tabKey handler: HyperCard's tab, not the handler again (FastTab recursed). */
	static void sendHCMessageTabKeyIsHyperCards(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"FT"),"FT");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			stack.curCard.setScript("on tabKey\n  global gTabbed\n  add 1 to gTabbed\nend tabKey");
			M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
			int block=memory.allocate(128,2);memory.fill(block,128,0);
			HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
			int text=memory.allocate(64,2);pascal(memory,text,"tabkey");memory.writeLong(block+80,text);
			callbacks.handle(5);
			check(memory.readWord(block+78)==0,"SendHCMessage \"tabkey\" succeeds");
			check(global("gtabbed")==null||global("gtabbed").isEmpty(),"and does not go through the stack's tabKey handler: "+global("gtabbed"));
			pascal(memory,text,"put 7 into gTabbed");memory.writeLong(block+80,text);
			callbacks.handle(5);
			check("7".equals(global("gtabbed")),"other statements still run");
		}finally{HZ.setStack(null);}
	}

	// ------------------------------------------------------------------ external windows

	/** "o" opens a window, "c" calls CloseXWindow; xCloseEvt (counted) is answered with CloseXWindow; xSetPropEvt is counted and passed. */
	static byte[] closingXfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);
		a.w(0x0c50,0xffff);a.branch(0x67,"event");
		a.w(0x2268,0x0002,0x2251,0x0c11,0x0063);a.branch(0x67,"close");
		a.leaPc("rect",1);a.w(0x2149,0x0064);a.leaPc("title",1);a.w(0x2149,0x0068);
		a.w(0x217c,0x0000,0x0001,0x0054);
		a.w(0x42a8,0x0050,0x42a8,0x0060,0x42a8,0x006c);
		a.w(0x317c,0x0064,0x004c,0x2268,0x0048,0x4e91);                             // NewXWindow
		a.w(0x206f,0x0004);a.leaPc("window",1);a.w(0x22a8,0x0070);a.w(0x4e75);
		a.label("close");
		a.w(0x206f,0x0004);a.leaPc("window",1);a.w(0x2151,0x0050,0x317c,0x0065,0x004c,0x2268,0x0048,0x4e91);a.w(0x4e75); // CloseXWindow
		a.label("event");
		a.w(0x2268,0x0002,0x3011);
		a.w(0x0c40,0x04b1);a.branch(0x66,"notset");                                  // xSetPropEvt: set++, pass
		a.leaPc("set",1);a.w(0x5291);a.w(0x117c,0x0001,0x0046,0x4e75);
		a.label("notset");
		a.w(0x0c40,0x03e9);a.branch(0x66,"notclose");
		a.leaPc("closed",1);a.w(0x5291);
		a.w(0x206f,0x0004);a.leaPc("window",1);a.w(0x2151,0x0050,0x317c,0x0065,0x004c,0x2268,0x0048,0x4e91);a.w(0x4e75); // CloseXWindow from its xCloseEvt
		a.label("notclose");a.w(0x4e75);
		a.label("window");a.l(0);a.label("closed");a.l(0);a.label("set");a.l(0);
		a.label("rect");a.w(50,60,150,260);a.label("title");a.pstr("AolClosing");
		return a.assemble();
	}
	static int counter(Xcmd68k.Session s,int index) throws Exception {byte[] code=closingXfcn();return s.memory.readLong(Xcmd68k.CODE_BASE+code.length-12-8-12+index*4);} // window, closed, set; then rect, title

	/**
	 * HyperCard J-2.3 measured (an assembled XCMD counting its events in a global): CloseXWindow sends the window one xCloseEvt;
	 * one from inside that xCloseEvt closes it without another. `hide window` asks the external first (xSetPropEvt "visible").
	 */
	static void closeXWindowSendsCloseEvent(File dir) throws Exception {
		File f=new File(dir,"XFCN_68k_1_AolClosing.data");Files.write(f.toPath(),closingXfcn());
		Xcmd68k.execute(f,new String[]{"o"},StackTextEncoding.ROMAN,null);
		check(Xcmd68k.sessions().size()==1,"the VM with a window is kept");
		Xcmd68k.Session s=Xcmd68k.sessions().get(0);
		OXWindow window=OXWindow.find("AolClosing");
		check(window!=null,"the window is there");
		window.setVisible(false);
		check(counter(s,2)==1&&!window.getVisible(),"hide window: xSetPropEvt first, passed, then HyperCard hides it");
		Xcmd68k.execute(f,new String[]{"c"},StackTextEncoding.ROMAN,null);
		check(counter(s,1)==1,"CloseXWindow sends one xCloseEvt: "+counter(s,1));
		check(OXWindow.find("AolClosing")==null,"the window is gone");
		Xcmd68k.stackClosing(null);
	}

	/** SendCardMessage (request 1) / SendHCMessage (5) of the Pascal string at {@code label}. */
	private static void send(Mini68kAssembler a,int request,String label){a.w(0x206f,0x0004);a.leaPc(label,1);a.w(0x2149,0x0050,0x317c,request,0x004c,0x2268,0x0048,0x4e91);}

	/**
	 * HyperCard J-2.3 measured (Oct 24 2026, an assembled XCMD logging its events into a global): a window made by an external
	 * called with SendCardMessage from another external's call gets its xOpenEvt as soon as that nested call returns - before the
	 * outer external's next callback and before the xSetPropEvt of its `set the foo of window` ("ORS"). HyperZebra delivered it
	 * only when the outer call returned ("RSO"), and PowerPalettes' SuperPalette refused the properties doPowerPalettes set.
	 */
	static void nestedCallOpensItsWindow(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"PP"),"PP");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			Mini68kAssembler maker=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			maker.w(0x206f,0x0004,0x0c50,0xffff);maker.branch(0x67,"event");
			maker.leaPc("rect",1);maker.w(0x2149,0x0064);maker.leaPc("title",1);maker.w(0x2149,0x0068);
			maker.w(0x217c,0x0000,0x0001,0x0054,0x42a8,0x0050,0x42a8,0x0060,0x42a8,0x006c);
			maker.w(0x317c,0x0064,0x004c,0x2268,0x0048,0x4e91,0x4e75);                  // NewXWindow
			maker.label("event");maker.w(0x2268,0x0002,0x3011);
			maker.w(0x0c40,1000);maker.branch(0x67,"open");maker.w(0x0c40,1201);maker.branch(0x67,"set");maker.w(0x4e75);
			maker.label("open");send(maker,1,"mO");maker.w(0x4e75);
			maker.label("set");send(maker,1,"mS");maker.w(0x4e75);                     // handled, not passed
			maker.label("rect");maker.w(50,60,150,260);maker.label("title");maker.pstr("AolNested");
			maker.label("mO");maker.pstr("put gXLog & \"O\" into gXLog");maker.label("mS");maker.pstr("put gXLog & \"S\" into gXLog");
			File makerFile=new File(stack.file.getParentFile(),"XFCN_68k_3_Maker.data");Files.write(makerFile.toPath(),maker.assemble());
			stack.rsrc.addXcmd(new Rsrc.xcmdClass("3","function","Maker",makerFile.getName(),"mac68k","4"));
			Mini68kAssembler outer=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			send(outer,1,"mClear");send(outer,1,"mCall");send(outer,1,"mR");send(outer,5,"mFoo");outer.w(0x7000);returnD0(outer);
			outer.label("mClear");outer.pstr("put empty into gXLog");outer.label("mCall");outer.pstr("get Maker()");outer.label("mR");outer.pstr("put gXLog & \"R\" into gXLog");
			outer.label("mFoo");outer.pstr("set the foo of window \"AolNested\" to 1");
			run(stack,"Outer",outer.assemble());
			check("ORS".equals(global("gxlog")),"xOpenEvt as the nested call returns, before the outer call goes on: "+global("gxlog"));
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}

	/**
	 * A modeless dialog made hidden, its user item set, then shown: the update its ShowWindow posts is answered once the call
	 * returns (DrawDialog runs the user item's procedure) - Palette XFCN's tear-off palette was blank.
	 */
	static void dialogUpdateAfterTheCall(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"PX"),"PX");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x2f0a);                                                                  // MOVE.L A2,-(SP)
		a.leaPc("ditl",0);a.w(0x7010,0xa9e3);                                         // PtrToHand(ditl, 16)
		a.w(0x42a7,0x42a7);a.peaPc("rect");a.peaPc("title");a.w(0x4267,0x4267);       // result, dStorage NIL, bounds, title, invisible, procID 0
		a.w(0x2f3c,0xffff,0xffff,0x4267,0x42a7,0x2f08,0xa97d,0x245f);                // behind -1, no goAway, refCon 0, items; _NewDialog; A2 = it
		a.w(0x2f0a,0x3f3c,0x0001,0x4267);a.peaPc("proc");a.peaPc("irect");a.w(0xa98e); // SetDialogItem(d, 1, userItem, proc, box)
		a.w(0x2f0a,0xa915);                                                           // ShowWindow(d)
		a.w(0x245f,0x7000);returnD0(a);
		a.label("proc");a.leaPc("count",0);a.w(0x5290,0x205f,0x5c8f,0x4ed0);           // count++; Pascal return (6 bytes of arguments)
		int countAt=a.here();a.label("count");a.l(0);
		a.label("ditl");a.w(0);a.l(0);a.w(10,10,30,60);a.w(0x0000);                  // one user item
		a.label("rect");a.w(60,60,160,260);a.label("irect");a.w(10,10,30,60);a.label("title");a.pstr("AolPalette");
		try{
			String result=run(stack,"Palette",a.assemble());
			check(Xcmd68k.sessions().size()==1,"the dialog keeps the external's VM ("+result+")");
			int count=Xcmd68k.sessions().get(0).memory.readLong(Xcmd68k.CODE_BASE+countAt);
			check(count>=1,"the shown dialog's update ran its user item once the call returned: "+count);
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}

	/**
	 * The scripts see the externals' classic screen also when no external's VM is up, for a stack with 68K externals (Semi-Modal
	 * Window Demo's first `the rect of card window`): the VM side's frame is there before the first external runs, and a stack
	 * without externals keeps the display's coordinates. PowerPC-only ones (HyperCard 2.3's xcmd/xfcn) run in the VM too.
	 */
	static void scriptsSeeTheExternalsScreen(File dir) throws Exception {
		TUtil.currentFrame();
		check(TUtil.scriptsFrame!=null,"asking for the scripts' frame loads the VM side's before any external ran");
		OStack with=liveStack(new File(dir,"SMW"),"SMW");with.rsrc.addXcmd(new Rsrc.xcmdClass("4","command","Window","XCMD_68k_4_Window.data","mac68k","4"));
		OStack ppc=liveStack(new File(dir,"PPC"),"PPC");ppc.rsrc.addXcmd(new Rsrc.xcmdClass("5","command","Native","xcmd_ppc_5_Native.data","ppc","4"));
		OStack none=liveStack(new File(dir,"NONE"),"NONE");
		check(ExternalScreenArea.hasExternals(with),"a stack with a 68K XCMD keeps the externals' screen");
		check(ExternalScreenArea.hasExternals(ppc),"so does one with a PowerPC-only xcmd (it runs in the VM)");
		check(!ExternalScreenArea.hasExternals(none),"one with none does not");
		none.usingStacks.add(with);
		check(ExternalScreenArea.hasExternals(none),"a stack in use with 68K externals counts");
	}

	/**
	 * doMenu "Background" in the Browse tool turns background editing on (HyperCard J-2.3 measured, Oct 24 2026: the editBkgnd true,
	 * the tool still Browse), though HyperZebra's menu item is disabled there: Palette XFCN's Install sends Background, New Button,
	 * Background and names `bkgnd btn (the number of bkgnd buttons)` - its button went on the card and the stack's "Boing" was renamed.
	 */
	static void doMenuBackgroundInTheBrowseTool(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"BG"),"BG");
		PCARD.pc=new PCARD();HZ.setStack(stack);stack.pcard=PCARD.pc;HZ.setIntl(new International("English"));PCARD.pc.mainPane=new MyPanel(PCARD.pc);
		PCARD.pc.menu=new GMenu(PCARD.pc,0);PCARD.pc.setJMenuBar(new javax.swing.JMenuBar());GMenu.menuUpdate(PCARD.pc.menu.mb);
		boolean was=HZ.editBackground;
		try{
			HZ.editBackground=false;
			check(PCARD.pc.tool==null,"the Browse tool");
			GMenuBrowse.doMenu("Background",null);
			check(HZ.editBackground,"doMenu \"Background\" in the Browse tool edits the background");
			GMenuBrowse.doMenu("Background","Edit");
			check(!HZ.editBackground,"and again goes back to the card");
		}finally{HZ.editBackground=was;HZ.setStack(null);}
	}

	// ------------------------------------------------------------------ low memory, Memory Manager, Gestalt, Sound Manager

	static void lowMemoryAndManagers(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"LM"),"LM");
		Mini68kAssembler mem=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		mem.w(0xa11d);returnD0(mem);                                                  // _MaxMem
		check(Long.parseLong(run(stack,"MaxMem",mem.assemble()))<=32*1024*1024,"MaxMem is a HyperCard-sized partition");
		Mini68kAssembler zone=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		zone.w(0xa063,0xa11a,0x2028,0x000c);returnD0(zone);                           // _MaxApplZone; _GetZone; D0 = zcbFree
		check(Long.parseLong(run(stack,"zcbFree",zone.assemble()))<32768L*1024,"zcbFree in K fits an INTEGER (DevStack's MaxApplZone)");
		Mini68kAssembler nil=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		nil.w(0x91c8,0xa025);returnD0(nil);                                           // SUBA.L A0,A0; _GetHandleSize
		check(Integer.toUnsignedString(-109).equals(run(stack,"GetHandleSize",nil.assemble())),"GetHandleSize(NIL) is nilHandleErr");
		for(String[] g:new String[][]{{"hdwr","0"},{"crm ","1"},{"conn","15"},{"term","3"},{"fxfr","1"},{"rsrc","1"}}){
			Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			a.w(0x203c).l(ResourceFile68k.fourcc(g[0]));a.w(0xa1ad,0x4a80);a.branch(0x66,"done");a.w(0x2008); // Gestalt; D0 = response
			a.label("done");returnD0(a);
			long v=Long.parseLong(run(stack,"Gestalt"+g[0].trim(),a.assemble()));
			if(g[0].equals("hdwr"))check((v&0x13)==0x13,"Gestalt 'hdwr': VIA1, VIA2, SCC: "+Long.toHexString(v));
			else check(v==Long.parseLong(g[1]),"Gestalt '"+g[0]+"': "+v);
		}
		Mini68kAssembler snd=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		snd.w(0x4267,0x3f3c,0x0006);snd.peaPc("status");snd.w(0x203c).l(0x00140008);snd.w(0xa800,0x301f); // SndManagerStatus(6, &status)
		snd.leaPc("status",0);snd.w(0x3028,0x0002,0x48c0);returnD0(snd);snd.label("status");snd.w(0,0,0,0); // D0 = smNumChannels
		check("0".equals(run(stack,"SndManagerStatus",snd.assemble())),"smNumChannels counts the channels open (none)");
		Mini68kAssembler mb=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		mb.w(0x7000,0x1038,0x0172);returnD0(mb);                                      // MOVEQ #0,D0; MOVE.B MBState,D0
		check("128".equals(run(stack,"MBState",mb.assemble())),"MBState says the button is up");
		Xcmd68k.stackClosing(stack);
	}

	// ------------------------------------------------------------------ Standard File folder

	/** SFSaveDisk/CurDirStore are HyperCard's: the folder the last external left there is where the next one's VM starts. */
	static void defaultDirectoryCarriesOver(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"SD"),"SD");
		File sub=new File(stack.file.getParentFile(),"Folder A");sub.mkdirs();
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x2038,0x0398);returnD0(a);                                               // MOVE.L CurDirStore,D0
		TTalk.externalFileDialogFolder=null;
		String stackFolder=run(stack,"GetDefaultDir1",a.assemble());
		TTalk.externalFileDialogFolder=sub;
		String folder=run(stack,"GetDefaultDir2",a.assemble());
		check(!folder.equals(stackFolder)&&!folder.equals("0"),"CurDirStore follows the folder an external set: "+stackFolder+" -> "+folder);
		TTalk.externalFileDialogFolder=null;
		Xcmd68k.stackClosing(stack);
	}

	// ------------------------------------------------------------------ keys

	/**
	 * A key typed on the card while a handler ran (its keyDown message still queued) waits for the next external, as in the one
	 * event queue of a Mac (MyDialogs' getKeyEvent() loop); a key HyperCard already handled is not offered again.
	 */
	static void keysTypedBetweenCalls(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"KE"),"KE");
		synchronized(TTalk.messageList){TTalk.messageList.clear();}
		EventManager68k.noteCardKey(new java.awt.event.KeyEvent(new java.awt.Canvas(),java.awt.event.KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,java.awt.event.KeyEvent.VK_Q,'q'));
		// HyperCard handled that one (no message waits for it); this one is typed while a handler runs
		EventManager68k.noteCardKey(new java.awt.event.KeyEvent(new java.awt.Canvas(),java.awt.event.KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,java.awt.event.KeyEvent.VK_B,'b'));
		Message m=new Message();m.message="keyDown";m.param="b";
		synchronized(TTalk.messageList){TTalk.messageList.add(m);}
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x4267,0x3f3c,0x0008);a.peaPc("evt");a.w(0xa970);                          // GetNextEvent(keyDownMask, evt)
		a.w(0x101f,0x4a00);a.branch(0x66,"got");a.w(0x7000);a.branch(0x60,"done");
		a.label("got");a.leaPc("evt",0);a.w(0x2028,0x0002,0x0280,0x0000,0x00ff);      // D0 = the character
		a.label("done");returnD0(a);
		a.label("evt");for(int i=0;i<8;i++)a.w(0);
		String got=run(stack,"getKeyEvent",a.assemble());
		check(String.valueOf((int)'b').equals(got),"the key typed between two calls is the next external's: "+got);
		synchronized(TTalk.messageList){check(TTalk.messageList.isEmpty(),"its keyDown message went with it");TTalk.messageList.clear();}
		Xcmd68k.stackClosing(stack);
	}

	/** $11-$14 in text drawn in a VM dialog (TextEdit, static text) are the command key, check mark, diamond and Apple. */
	static void commandKeyGlyphInText(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"GL"),"GL");
		Mac68kApi api=new Mac68kApi(new M68kMemory(),stack);
		String text=api.application().decodeFor(new java.awt.Font("Dialog",java.awt.Font.PLAIN,12),new byte[]{'(',0x11,'-','.',')'});
		check("(⌘-.)".equals(text),"Press ⌘-period: "+text);
	}

	// ------------------------------------------------------------------ helpers

	private static void initializeScriptEngine() throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);
		TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		TTalk.errorDialogForTest=()->0;TTalk.lockErrorDialogs=true;
	}
	/**
	 * setScript on another thread (the script editor's Save on the event thread; the probe harness adding its handler) clears
	 * handlerList before handlerLineList: the script thread found the line list, kept the null handler set and stopped the message
	 * with a NullPointerException (SendAEData's slow probe run). The lists are rebuilt when either is missing.
	 */
	static void handlerListAfterAScriptSetElsewhere(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"HL"),"HL");
		stack.setScript("on hello\nend hello\nfunction twice x\nreturn x*2\nend twice");
		TTalk.ensureHandlerList(stack);
		check(stack.handlerList!=null&&stack.handlerList.contains("hello")&&stack.handlerList.contains("twice")&&stack.handlerLineList.size()==4,"the handlers: "+stack.handlerList+" "+stack.handlerLineList);
		stack.handlerList=null; // half-way through another thread's setScript
		TTalk.ensureHandlerList(stack);
		check(stack.handlerList!=null&&stack.handlerList.contains("hello")&&stack.handlerLineList.size()==4,"rebuilt with the line list still there: "+stack.handlerList);
		stack.setScript("on other\nend other");
		TTalk.ensureHandlerList(stack);
		check(stack.handlerList.contains("other")&&!stack.handlerList.contains("hello")&&stack.handlerLineList.size()==2,"the new script's handlers: "+stack.handlerList);
	}

	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	/** A stack with a background and one card, current, and resources for its externals. */
	private static OStack liveStack(File dir,String name){
		OStack stack=stackIn(dir,name);stack.scriptList=new ArrayList<String>();stack.rsrc=new Rsrc(stack);
		OBackground bg=new OBackground(stack);bg.id=2001;stack.AddNewBg(bg);stack.firstBg=bg.id;bg.scriptList=new ArrayList<String>();
		OCard card=new OCard(stack);card.id=3001;card.name="One";card.bgid=bg.id;card.bg=bg;card.parent=bg;bg.viewCard=card;
		stack.AddNewCard(card.id);stack.cardIdList.add(card.id);stack.firstCard=card.id;stack.curCard=card;stack.cdCacheList.add(card);card.setScript("");
		return stack;
	}
	private static String global(String name){MemoryData g=TTalk.globalData;synchronized(g){int i=g.nameList==null?-1:g.nameList.indexOf(name);return i<0?null:g.valueList.get(i);}}
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);
		a.w(0x2140,0x0050);
		a.leaPc("buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x000d,0x004c);         // request 13 LongToStr (unsigned)
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0007,0x004c);         // request 7 PasToZero
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static void pascal(M68kMemory memory,int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(at,b.length);memory.load(at+1,b);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
