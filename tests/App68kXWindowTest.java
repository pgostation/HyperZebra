import java.io.File;
import java.nio.file.Files;

/**
 * HyperCard external windows (XWindoids) for 68K externals: an XFCN that opens a window with NewXWindow keeps its VM
 * between calls (its data intact), gets xOpenEvt once the creating call has returned, null events from the script
 * thread's pump, and xCloseEvt when the stack closes; its CloseXWindow ends the VM. Runs headless (no stack, no host
 * windows).
 */
public class App68kXWindowTest {
	/** The XFCN: a call counts itself and opens the window on the first call; events are tallied by kind. */
	static byte[] xfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);                       // MOVEA.L 4(SP),A0: paramPtr
		a.w(0x0c50,0xffff);a.branch(0x67,"event"); // CMPI.W #-1,(A0); BEQ event
		a.leaPc("calls",1);a.w(0x5291);            // LEA calls(PC),A1; ADDQ.L #1,(A1)
		a.leaPc("window",1);a.w(0x4a91);a.branch(0x66,"done"); // a window already: nothing more
		a.leaPc("rect",1);a.w(0x2149,0x0064);      // in5 = rect
		a.leaPc("title",1);a.w(0x2149,0x0068);     // in6 = title
		a.w(0x217c,0x0000,0x0001,0x0054);          // in1 = visible
		a.w(0x42a8,0x0050,0x42a8,0x0060,0x42a8,0x006c); // in0 color, in4 procID, in7 floating = 0
		a.w(0x317c,0x0064,0x004c);                 // request 100 NewXWindow
		a.w(0x2268,0x0048,0x4e91);                 // MOVEA.L entryPoint(A0),A1; JSR (A1)
		a.leaPc("window",1);a.w(0x22a8,0x0070);    // window = outArgs[0]
		a.label("done");a.w(0x4e75);               // RTS
		a.label("event");
		a.w(0x2268,0x0002);                        // MOVEA.L params[0](A0),A1: XWEventInfo
		a.w(0x3011);                               // MOVE.W what(A1),D0
		a.w(0x0c40,0x03e8);a.branch(0x66,"notopen");a.leaPc("opened",1);a.w(0x5291);a.w(0x4e75); // xOpenEvt: opened++
		a.label("notopen");
		a.w(0x0c40,0x03e9);a.branch(0x66,"notclose");                                          // xCloseEvt: closed++, CloseXWindow
		a.leaPc("closed",1);a.w(0x5291);
		a.leaPc("window",1);a.w(0x2151,0x0050);a.w(0x317c,0x0065,0x004c);a.w(0x2268,0x0048,0x4e91);a.w(0x4e75);
		a.label("notclose");
		a.w(0x4a40);a.branch(0x66,"notidle");a.leaPc("idle",1);a.w(0x5291);a.w(0x4e75);          // null event: idle++
		a.label("notidle");
		// xSetPropEvt: params[0] -> Pascal property name, params[1] = Handle to the zero-terminated value.
		// The name's length and the value's first byte are recorded; a name that is not 4 letters ("menu") is passed.
		a.w(0x0c40,0x04b1);a.branch(0x66,"notset");
		a.w(0x2469,0x0018,0x2452,0x4281,0x1212);a.leaPc("valuech",2);a.w(0x2481);                // valuech = **params[1]
		a.w(0x2469,0x0014,0x4281,0x1212);a.leaPc("namelen",2);a.w(0x2481);                       // namelen = *params[0]
		a.w(0x0c01,0x0004);a.branch(0x67,"done");a.w(0x117c,0x0001,0x0046);a.w(0x4e75);          // passFlag = 1 unless the name has 4 letters
		a.label("notset");
		// xGetPropEvt: the answer is eventResult, a Handle to a zero-terminated string ("42"); unknown names are passed
		a.w(0x0c40,0x04b2);a.branch(0x66,"notget");
		a.w(0x2469,0x0014,0x1212,0x0c01,0x0004);a.branch(0x67,"known");a.w(0x117c,0x0001,0x0046);a.w(0x4e75);
		a.label("known");a.w(0x2f08,0x7003,0xa122,0x2450,0x34fc,0x3432,0x4212,0x2348,0x0038,0x205f);a.w(0x4e75); // NewHandle(3) = "42\0" -> eventResult
		a.label("notget");
		// xSendEvt: params[0] -> the message as a Str255 (HyperCard J-2.3); its length byte is recorded
		a.w(0x0c40,0x04b0);a.branch(0x66,"other");
		a.w(0x2469,0x0014,0x4281,0x1212);a.leaPc("sendch",2);a.w(0x2481);a.w(0x4e75);
		a.label("other");a.leaPc("others",1);a.w(0x5291);a.w(0x4e75);
		a.label("calls");a.l(0);a.label("window");a.l(0);a.label("opened");a.l(0);a.label("closed");a.l(0);a.label("idle");a.l(0);a.label("others");a.l(0);
		a.label("namelen");a.l(0);a.label("valuech");a.l(0);a.label("sendch");a.l(0);
		a.label("rect");a.w(50,60,150,260);a.label("title");a.pstr("XWindoid");
		return a.assemble();
	}

	/** The nine counters sit right before the rect (8 bytes) and the padded title (10 bytes) at the end of the code. */
	static int global(Xcmd68k.Session s,int index) throws Exception {
		int globals=xfcn().length-18-36;
		return s.memory.readLong(Xcmd68k.CODE_BASE+globals+index*4);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"XFCN_68k_1_XWindoid.data");Files.write(file.toPath(),xfcn());
		String r=Xcmd68k.execute(file,new String[]{"open"},StackTextEncoding.ROMAN,null);
		if(Xcmd68k.sessions().size()!=1)throw new AssertionError("the VM of an external with a window open is kept: "+Xcmd68k.sessions().size());
		Xcmd68k.Session s=Xcmd68k.sessions().get(0);
		if(global(s,1)==0)throw new AssertionError("NewXWindow returned no window");
		if(global(s,2)!=1)throw new AssertionError("xOpenEvt is delivered once the creating call returned: "+global(s,2));
		// SendBehind(window, nil) puts a backdrop behind the card window and marks the window as lying
		// under HyperCard's windows for the host; SelectWindow brings it back over them
		int w=global(s,1);Toolbox68k tb=s.macApi.application();MacAppHost.HostWindow hw=MacAppHost.of(tb).window(w);
		if(hw==null)throw new AssertionError("the XWindow has a host window");
		if(hw.behindHyperCard)throw new AssertionError("a new window is not behind HyperCard's");
		int sp=s.cpu.a[7]-8;s.memory.writeLong(sp,0);s.memory.writeLong(sp+4,w);s.cpu.a[7]=sp;s.macApi.handle(s.cpu,0xa921,Xcmd68k.CODE_BASE); // SendBehind(w, nil)
		if(!hw.behindHyperCard)throw new AssertionError("SendBehind to the back puts an external's window under HyperCard's");
		sp=s.cpu.a[7]-4;s.memory.writeLong(sp,w);s.cpu.a[7]=sp;s.macApi.handle(s.cpu,0xa91f,Xcmd68k.CODE_BASE); // SelectWindow(w)
		if(hw.behindHyperCard)throw new AssertionError("SelectWindow brings it back over HyperCard's windows");
		Xcmd68k.execute(file,new String[]{"again"},StackTextEncoding.ROMAN,null);
		if(global(s,0)!=2)throw new AssertionError("the second call ran in the same VM (calls="+global(s,0)+")");
		if(Xcmd68k.sessions().size()!=1)throw new AssertionError("still one VM");
		for(int i=0;i<6;i++){Xcmd68k.pump();Thread.sleep(60);} // null events come at most every few ticks
		if(global(s,4)<2)throw new AssertionError("null events reach the window from the pump: "+global(s,4));
		if(global(s,2)!=1)throw new AssertionError("xOpenEvt only once: "+global(s,2));
		// a click on the card is HyperCard's, not an event of the external's window (UxBack's backdrop sent Let's Movie! a
		// mouseDownInPicture for every button click on the card)
		if(tb.events.hostClicksEnabled)throw new AssertionError("card clicks are not copied into the queue of an external with a window");
		int othersBefore=global(s,5);GUI.mousePresses++;
		for(int i=0;i<3;i++){Xcmd68k.pump();Thread.sleep(30);}
		if(global(s,5)!=othersBefore)throw new AssertionError("a card click reached the external's window: others "+othersBefore+" -> "+global(s,5));
		// A click in the window while a handler runs stays queued (HyperCard serves no clicks between statements) and the
		// script's the mouseClick takes it: Myst Preview's PlayLogo loops on send movieIdle + if the mouseClick, and the
		// Movie XCMD's mouseDownInMovie closed the window mid-loop ("can't understand window theMovieName")
		tb.events.postMouse(true,100,100,0,0);tb.events.postMouse(false,100,100,0x80,0);
		for(int i=0;i<3;i++){Thread.sleep(25);Xcmd68k.pumpIfDue();}
		if(global(s,5)!=othersBefore)throw new AssertionError("a click reached the window between a handler's statements: others "+othersBefore+" -> "+global(s,5));
		if(!Xcmd68k.takeWindowClick())throw new AssertionError("the mouseClick takes a click queued for an external window");
		if(Xcmd68k.takeWindowClick())throw new AssertionError("the click was taken once");
		Xcmd68k.pump();
		if(global(s,5)!=othersBefore)throw new AssertionError("a click the mouseClick took reaches no window: others "+othersBefore+" -> "+global(s,5));
		tb.events.postMouse(true,100,100,0,0);tb.events.postMouse(false,100,100,0x80,0);
		Xcmd68k.pump();
		if(global(s,5)!=othersBefore+2)throw new AssertionError("an idle click reaches the window (mouse-down and mouse-up): others "+othersBefore+" -> "+global(s,5));
		// Script access by title: set the X of window "XWindoid" / the X of window / send ... to window.
		OXWindow ow=OXWindow.find("xwindoid");
		if(ow==null)throw new AssertionError("window \"XWindoid\" is found by its title (case-insensitively)");
		if(!ow.getVisible())throw new AssertionError("the window is visible");
		if(!ow.getProperty("rect").equals("60,50,260,150"))throw new AssertionError("HyperCard answers rect itself: "+ow.getProperty("rect"));
		if(!ow.getProperty("name").equals("window \"XWindoid\""))throw new AssertionError("the name: "+ow.getProperty("name"));
		if(!ow.getProperty("owner").equals("XWindoid"))throw new AssertionError("the owner is the external: "+ow.getProperty("owner"));
		int blocks=s.macApi.liveBlockCount(),others=global(s,5);
		ow.setProperty("menu","true");
		if(global(s,6)!=4||global(s,7)!='t')throw new AssertionError("xSetPropEvt: Pascal name + Handle to the C-string value (namelen="+global(s,6)+" valuech="+global(s,7)+")");
		try{ow.setProperty("foo","1");throw new AssertionError("a property the external passes is an error");}catch(xTalkException expected){}
		if(!ow.getProperty("menu").equals("42"))throw new AssertionError("xGetPropEvt answers through eventResult: "+ow.getProperty("menu"));
		try{ow.getProperty("foo");throw new AssertionError("an unknown property is an error");}catch(xTalkException expected){}
		ow.send("hello");
		if(global(s,8)!=5)throw new AssertionError("xSendEvt carries the message as a Str255: "+global(s,8));
		if(s.macApi.liveBlockCount()!=blocks)throw new AssertionError("the name, value and eventResult blocks are given back: "+blocks+" -> "+s.macApi.liveBlockCount());
		if(global(s,5)!=others)throw new AssertionError("no event went astray: others="+global(s,5));
		ow.setVisible(false);
		if(ow.getVisible()||!ow.getProperty("visible").equals("false"))throw new AssertionError("hide window");
		ow.setVisible(true);
		Xcmd68k.stackClosing(null);
		if(global(s,3)!=1)throw new AssertionError("xCloseEvt at stack close: "+global(s,3));
		if(!Xcmd68k.sessions().isEmpty())throw new AssertionError("the VM ends with its window");
		if(!s.isShutDown())throw new AssertionError("session shut down");
		System.out.println("68K XWindow test passed (calls="+global(s,0)+" idle="+global(s,4)+" others="+global(s,5)+").");
		System.exit(0);
	}
}
