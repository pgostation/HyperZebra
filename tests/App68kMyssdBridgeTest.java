import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The XCMD bridge as the XCMDs_myssd externals need it (Oct 21 2026): an external that keeps Handles has its VM kept however
 * many parameters it took (HyperBBS's configureSPort, 5 parameters, 5 blocks), SendCardMessage/EvalExpr go to the card that is
 * current after a "go" (ResCopy's push card / go home / pop card), EvalExpr takes only a single quoted literal as text
 * (NewXWind's `"3,284" is within "1,1,17,300"`), a mouse-down an external posts with PPostEvent becomes a click on the card
 * after it returns (Caliban's PostClick), keys typed on the card reach an external without windows (Caliban's keyEvent()),
 * GetStackCrawl lists the running handlers as HyperCard J-2.3 does and Hide/ShowHCPalettes are answered. Headless; the code
 * is assembled here.
 */
public class App68kMyssdBridgeTest {
	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-myssd").toFile().getCanonicalFile();
		PCARD saved=PCARD.pc;
		try{
			initializeScriptEngine();
			stateKeptWhateverTheParameters(dir);
			messagesGoToTheCurrentCard(dir);
			evalExprQuotedLiteral(dir);
			stackCrawlAndPalettes(dir);
			postedClickReachesTheCard(dir);
			cardKeysReachTheExternal(dir);
			addColorWithoutEffectErases(dir);
		}finally{PCARD.pc=saved;Xcmd68k.stackClosing(null);deleteTree(dir);}
		System.out.println("App68kMyssdBridgeTest passed");
		System.exit(0);
	}

	/**
	 * configureSPort took 5 parameters and made 5 blocks (its globals Handle, 4 Ptrs): compared after the parameter Handles were
	 * gone, nothing seemed left and the VM went - setSPortBufferSize then read garbage through the Handle kept in a global.
	 */
	static void stateKeptWhateverTheParameters(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"BBS"),"BBS");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x7004,0xa122);                 // MOVEQ #4,D0; NewHandle
		a.w(0x2c08);                        // MOVE.L A0,D6
		a.w(0x2250,0x22bc).l(0x12345678);   // MOVEA.L (A0),A1; MOVE.L #$12345678,(A1)
		for(int i=0;i<4;i++)a.w(0x7008,0xa11e); // MOVEQ #8,D0; NewPtr
		a.w(0x2006);                        // MOVE.L D6,D0
		returnD0(a);
		String handle=run(stack,"7035_configure",a.assemble(),"a","b","c","d","e");
		check(!Xcmd68k.sessions().isEmpty(),"the VM of an external that left 5 blocks with 5 parameters is kept");
		Mini68kAssembler r=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		r.w(0x207c).l((int)Long.parseLong(handle)); // MOVEA.L #handle,A0
		r.w(0x2050,0x2010);                 // MOVEA.L (A0),A0; MOVE.L (A0),D0
		returnD0(r);
		String value=run(stack,"7034_bufferSize",r.assemble());
		check("305419896".equals(value),"another external of the stack reads the Handle in the same VM: "+value);
		// a call that stops at something HyperZebra lacks (here HyperCard callback 250) leaves the kept VM alone: the Handle a global
		// names stays good (CTB Toolkit's xyzzyCTBGlobals read a dead VM after CTBConfigure stopped at IntlTokenize: "OS error 7")
		Mini68kAssembler bad=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		bad.w(0x206f,0x0004,0x317c,250,0x004c,0x2268,0x0048,0x4e91,0x4e75); // request 250; JSR entryPoint
		boolean stopped=false;
		try{run(stack,"7036_configure",bad.assemble());}catch(M68kMacApiException e){stopped=true;}
		check(stopped,"the unsupported callback stops the external");
		value=run(stack,"7034_bufferSize",r.assemble());
		check("305419896".equals(value),"after a call that stopped, the stack's externals still find the Handle: "+value);
		Xcmd68k.stackClosing(stack);
	}

	/** SendCardMessage after "go home": the message goes to the card that is current, not to the closed stack (result 1 before). */
	static void messagesGoToTheCurrentCard(File dir) throws Exception {
		OStack closed=stackIn(new File(dir,"RC"),"RC");closed.curCard=null;
		OStack live=liveStack(new File(dir,"Home"),"Home");
		PCARD.pc=new PCARD();HZ.setStack(live);
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,closed);
		int block=memory.allocate(128,2);memory.fill(block,128,0);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		int text=memory.allocate(256,2);
		pascal(memory,text,"put 42 into hzBridgeSent");memory.writeLong(block+80,text);
		callbacks.handle(1);
		check(memory.readWord(block+78)==0,"SendCardMessage after the external's stack closed runs (result "+memory.readWord(block+78)+")");
		check("42".equals(global("hzbridgesent")),"the statement ran: "+global("hzbridgesent"));
		// pop card: the external's stack is open again, as another OStack of the same file
		OStack reopened=liveStack(new File(dir,"RC"),"RC");HZ.setStack(reopened);
		pascal(memory,text,"put 43 into hzBridgeSent");memory.writeLong(block+80,text);
		callbacks.handle(1);
		check(memory.readWord(block+78)==0&&"43".equals(global("hzbridgesent")),"after pop card the reopened stack's card takes it");
		HZ.setStack(null);
	}

	/** Only one quoted literal is its text; an expression that starts and ends with quotes is evaluated (NewXWind). */
	static void evalExprQuotedLiteral(File dir) throws Exception {
		OStack live=liveStack(new File(dir,"NX"),"NX");
		PCARD.pc=new PCARD();HZ.setStack(live);
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,live);
		int block=memory.allocate(128,2);memory.fill(block,128,0);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		check("true".equals(evalExpr(memory,callbacks,block,"\"3,284\" is within \"1,1,17,300\"")),"a comparison of two quoted literals is evaluated");
		check("3,284".equals(evalExpr(memory,callbacks,block,"\"3,284\"")),"a single quoted literal is its text");
		check("false".equals(evalExpr(memory,callbacks,block,"\"30,284\" is within \"1,1,17,300\"")),"outside the rectangle");
		HZ.setStack(null);
	}

	/**
	 * GetStackCrawl (207): the running handlers oldest first, 2 spaces more per level, spelled as their "on" lines (HC J-2.3
	 * measured: Caliban's activeHandlers answered "mouseUp" / "  myHandler"). HideHCPalettes/ShowHCPalettes (111/112) succeed.
	 */
	static void stackCrawlAndPalettes(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"CB"),"CB");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x206f,0x0004);                 // MOVEA.L 4(SP),A0: the XCmdBlock
		a.w(0x317c,207,0x004c);             // request = 207
		a.w(0x2268,0x0048,0x4e91);          // JSR entryPoint
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		MemoryData outer=new MemoryData();outer.message="mouseUp";MemoryData inner=new MemoryData();inner.message="myHandler";
		Object f1=pushFrame("mouseup",outer),f2=pushFrame("myhandler",inner);
		String crawl;
		try{crawl=run(stack,"activeHandlers",a.assemble());}
		finally{popFrame(f2);popFrame(f1);}
		check("mouseUp\n  myHandler".equals(crawl),"GetStackCrawl: ["+crawl+"]");
		for(int request:new int[]{111,112}){
			Mini68kAssembler p=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			p.w(0x206f,0x0004,0x317c,request,0x004c,0x2268,0x0048,0x4e91); // request; JSR entryPoint
			p.w(0x206f,0x0004,0x3028,0x004e,0x48c0);                      // D0 = result
			returnD0(p);
			check("0".equals(run(stack,"pals"+request,p.assemble())),(request==111?"HideHCPalettes":"ShowHCPalettes")+" answers xresSucc");
		}
		Xcmd68k.stackClosing(stack);
	}

	/**
	 * PostClick: LocalToGlobal of a card point, PPostEvent(mouseDown) and the point written into the queue element it answers.
	 * HyperCard's event loop takes that mouse-down after the external: a click at the card point (one off the card is dropped).
	 */
	static void postedClickReachesTheCard(File dir) throws Exception {
		OStack live=liveStack(new File(dir,"PC"),"PC");
		PCARD.pc=new PCARD();HZ.setStack(live);PCARD.pc.mainPane=new MyPanel(PCARD.pc);PCARD.pc.mainPane.setSize(live.width,live.height);
		List<String> clicks=new ArrayList<String>();Xcmd68k.postedClickSink=clicks::add;
		try{
			check("0".equals(run(live,"PostClick",postClick(5,6))),"PPostEvent queues the mouse-down");
			check(clicks.size()==1&&"click at 5,6".equals(clicks.get(0)),"the posted mouse-down is a click on the card: "+clicks);
			clicks.clear();
			run(live,"PostClick2",postClick(500,6));
			check(clicks.isEmpty(),"a point off the card is no click on it: "+clicks);
		}finally{Xcmd68k.postedClickSink=null;HZ.setStack(null);PCARD.pc.mainPane=null;Xcmd68k.stackClosing(live);}
	}
	private static byte[] postClick(int h,int v){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.peaPc("pt");a.w(0xa870);          // PEA pt(PC); LocalToGlobal (in the card window's port)
		a.w(0x207c).l(1);a.w(0x7000,0xa12f); // MOVEA.L #mouseDown,A0; MOVEQ #0,D0; PPostEvent: A0 = the queue element
		a.leaPc("pt",1);a.w(0x2151,0x0010);  // LEA pt(PC),A1; MOVE.L (A1),16(A0): evtQWhere
		a.w(0x4268,0x0014);                  // CLR.W 20(A0): evtQModifiers
		a.w(0x7000);                         // MOVEQ #0,D0
		returnD0(a);
		a.label("pt");a.w(v,h);
		return a.assemble();
	}

	/**
	 * keyEvent(): an external without windows reads keys with GetNextEvent; a key typed on the card while it runs is its event,
	 * and the keyDown message HyperZebra queued for that key goes (HyperCard never sees a key an external took).
	 */
	static void cardKeysReachTheExternal(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"KE"),"KE");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x42a7,0xa975,0x2e1f,0x0687).l(180); // D7 = TickCount + 3 s
		a.label("loop");
		a.w(0x4267,0x3f3c,0x0008);a.peaPc("evt");a.w(0xa970); // GetNextEvent(keyDownMask, evt)
		a.w(0x101f,0x4a00);a.branch(0x66,"got"); // MOVE.B (SP)+,D0; TST.B D0; BNE got
		a.w(0x42a7,0xa975,0x201f,0xb087);a.branch(0x6d,"loop"); // TickCount < D7: BLT loop
		a.w(0x7000);a.branch(0x60,"done");  // MOVEQ #0,D0; BRA done
		a.label("got");a.leaPc("evt",0);a.w(0x2028,0x0002); // D0 = message
		a.label("done");
		returnD0(a);
		a.label("evt");for(int i=0;i<8;i++)a.w(0);
		Message stale=keyMessage("x");
		synchronized(TTalk.messageList){TTalk.messageList.add(stale);}
		Thread typist=new Thread(()->{
			try{Thread.sleep(300);}catch(InterruptedException e){return;}
			EventManager68k.noteCardKey(new java.awt.event.KeyEvent(new java.awt.Canvas(),java.awt.event.KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,java.awt.event.KeyEvent.VK_A,'a'));
			synchronized(TTalk.messageList){TTalk.messageList.add(keyMessage("a"));} // what GUI queues for the key
		});
		typist.start();
		String got=run(stack,"keyEvent",a.assemble());
		typist.join();
		check(String.valueOf(0x61).equals(got),"the key typed on the card is the external's keyDown: "+got);
		synchronized(TTalk.messageList){
			check(TTalk.messageList.size()==1&&TTalk.messageList.get(0)==stale,"its keyDown message is gone, an older one stays: "+TTalk.messageList.size());
			TTalk.messageList.clear();
		}
		Xcmd68k.stackClosing(stack);
	}
	private static Message keyMessage(String key){Message m=new Message();m.message="keyDown";m.param=key;return m;}

	/** AddColor colorCard with no effect copies the coloured card into the window over what externals drew there, as with one
	 *  (Anthony's KillCard demo: colorMe = "AddColor colorCard,stamp,0" left its lines on the card). */
	static void addColorWithoutEffectErases(File dir) throws Exception {
		OStack live=liveStack(new File(dir,"AC"),"AC");
		PCARD.pc=new PCARD();HZ.setStack(live);
		try{
			CardWindow68k.overlay=new java.awt.image.BufferedImage(live.width,live.height,java.awt.image.BufferedImage.TYPE_INT_ARGB);
			TXcmd.AddColor.colorCard("",0);
			check(CardWindow68k.overlay==null,"what an external drew is gone after AddColor colorCard without an effect");
		}finally{CardWindow68k.overlay=null;HZ.setStack(null);}
	}

	// ------------------------------------------------------------------ helpers

	private static void initializeScriptEngine() throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);
		TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		TTalk.errorDialogForTest=()->0;TTalk.lockErrorDialogs=true;
	}
	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	/** A stack with a background and one card, current. */
	private static OStack liveStack(File dir,String name){
		OStack stack=stackIn(dir,name);stack.scriptList=new ArrayList<String>();
		OBackground bg=new OBackground(stack);bg.id=2001;stack.AddNewBg(bg);stack.firstBg=bg.id;
		OCard card=new OCard(stack);card.id=3001;card.name="One";card.bgid=bg.id;card.bg=bg;card.parent=bg;bg.viewCard=card;
		stack.AddNewCard(card.id);stack.cardIdList.add(card.id);stack.firstCard=card.id;stack.curCard=card;
		return stack;
	}
	private static Object pushFrame(String message,MemoryData memData){return ScriptDebugger.pushFrame(null,message,memData,false);}
	private static void popFrame(Object frame){ScriptDebugger.popFrame((ScriptDebugger.Frame)frame);}
	private static String global(String name){MemoryData g=TTalk.globalData;synchronized(g){int i=g.nameList==null?-1:g.nameList.indexOf(name);return i<0?null:g.valueList.get(i);}}
	private static String evalExpr(M68kMemory memory,HyperCard68kCallbacks callbacks,int block,String expression) throws Exception {
		int text=memory.allocate(256,2);pascal(memory,text,expression);memory.writeLong(block+80,text);
		callbacks.handle(2);
		int handle=memory.readLong(block+112);if(handle==0)return null;
		return new String(memory.readCString(memory.readLong(handle),256),StandardCharsets.ISO_8859_1);
	}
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
