import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/**
 * The XCMD bridge as the XCMDs_Pan externals need it (Oct 25 2026), each point measured in HyperCard J-2.3 with an assembled
 * XFCN: EvalExpr runs in the handler that called the external (`me`, its locals, `it`, functions of its script: AutoCheck's
 * "me", SndFilePlaySync's "ClickAbort()"); a name SendCardMessage/SendHCMessage puts into is a local of that handler unless it
 * declared it global (QuickDraw Utilities' DefineDrawingModes); a return in an EvalExpr text is not compiled (the text comes
 * back, a function call fails); a Java exception in a sent statement is xresFail, not the end of the handler (MacZine's
 * parse); SetVarValue(1, -1) is the calling handler's `it` (Apple Event XCMDs' AESend); StrToExt takes the leading number
 * (Rinaldi's FullSort); GetFieldTE carries the field's alignment (DrawField) and group as face bit 7 (HyperCard RTF's
 * FieldToRTF writes it as \hcgroup), SetFieldTE takes it back; HyperCard's BNDL 128 has owner 'WILD' (Rinaldi's
 * Align / FullSort and the itemDelimiter); an external window's events run with the card window as the port (MegaWindow's
 * `set the rect of window`), and SendHCEvent copies the EventRecord by value and hands an external window's update on to its
 * external (MegaWindow's MegaModalize). Headless; the code is assembled here.
 */
public class App68kPanBridgeTest {
	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-pan").toFile().getCanonicalFile();
		PCARD saved=PCARD.pc;
		try{
			initializeScriptEngine();
			strToExtTakesTheLeadingNumber();
			bundleOwnerIsWild();
			callbacksInTheCallingHandler(dir);
			fieldTEHasTheAlignment(dir);
			fieldTEKeepsGroup(dir);
			externalWindowEventsAndSendHCEvent(dir);
		}finally{PCARD.pc=saved;Xcmd68k.stackClosing(null);deleteTree(dir);}
		System.out.println("App68kPanBridgeTest passed");
		System.exit(0);
	}

	// ------------------------------------------------------------------ StrToExt, BNDL

	/** HC J-2.3 measured: blanks skipped, the run of number characters must be one number, else 0. */
	static void strToExtTakesTheLeadingNumber() throws Exception {
		Object[][] cases={{"12",12.0},{"10\r9\r100",10.0},{"  12.5",12.5},{"12.5abc",12.5},{"",0.0},{"abc",0.0},{"-3.5",-3.5},{"+4",4.0},
			{".5",0.5},{"1.",1.0},{"1e3x",1000.0},{"1e",0.0},{"1.5e-2",0.015},{"12 34",12.0},{"\t7",7.0},{"\r5",5.0},{"1,000",1.0},
			{"1-",0.0},{"1.2.",0.0},{"1e3e4",0.0},{"1e+3",1000.0},{"1.e2",100.0},{".e2",0.0},{"$10",0.0},{"0x10",0.0},{"--5",0.0},
			{"- 5",0.0},{"7.x",7.0},{"1d3",1.0},{"INF",0.0}};
		for(Object[] c:cases){double got=HyperCard68kCallbacks.strToExt((String)c[0]);check(got==(Double)c[1],"StrToExt \""+c[0]+"\" = "+got+", expected "+c[1]);}
		// through the callback: FullSort's 20-byte window "10<CR>9<CR>100" and whatever follows
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,null);
		int block=memory.allocate(128,2);memory.fill(block,128,0);
		HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
		int str=memory.allocate(32,2),ext=memory.allocate(12,2);
		byte[] window="10\r9\r100\0\0\0junk!!!!!".getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(str,20);memory.load(str+1,java.util.Arrays.copyOf(window,20));
		memory.writeLong(block+80,str);memory.writeLong(block+84,ext);
		callbacks.handle(12);
		check(Sane68k.readExtended(memory,ext)==10.0,"StrToExt of FullSort's key window is 10: "+Sane68k.readExtended(memory,ext));
	}

	/** GetResource('BNDL',128) of HyperCard starts with its owner 'WILD' (Rinaldi 2.8+ test it before using the itemDelimiter). */
	static void bundleOwnerIsWild(){
		ResourceFile68k hc=HyperCardResources68k.build(StackTextEncoding.ROMAN);
		ResourceFile68k.Resource bndl=hc.get(ResourceFile68k.fourcc("BNDL"),128);
		check(bndl!=null,"HyperCard has BNDL 128");
		byte[] d=bndl.data();
		check(new String(d,0,4,StandardCharsets.US_ASCII).equals("WILD")&&d[4]==0&&d[5]==0,"owner 'WILD' 0");
		check(hc.get(ResourceFile68k.fourcc("FREF"),129)!=null&&new String(hc.get(ResourceFile68k.fourcc("FREF"),129).data(),0,4,StandardCharsets.US_ASCII).equals("STAK"),"FREF 129 names STAK");
	}

	// ------------------------------------------------------------------ callbacks from a running handler

	/**
	 * A button's handler calls ZEval (EvalExpr of its parameter), ZSend (SendCardMessage of its parameter, the result code as
	 * its result), ZSetIt (SetVarValue(1,-1) and SetVarValue(1,1) to its parameter) and ZBad (SendHCMessage of a statement
	 * HyperZebra breaks on, or fails). HC J-2.3 measured each answer.
	 */
	static void callbacksInTheCallingHandler(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"CH"),"CH");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			external(stack,"2","function","ZEval",evalExpr());
			external(stack,"3","command","ZSend",sendMessage(1,null));
			external(stack,"4","command","ZSetIt",setVarValue());
			external(stack,"5","command","ZBad",sendMessage(5,"set the itemDelimiter to &\""));
			OCard card=stack.curCard;
			if(card.partsList==null)card.partsList=new ArrayList<OObject>();if(card.btnList==null)card.btnList=new ArrayList<OButton>();
			OButton button=new OButton(card,1);button.name="Btn";card.partsList.add(button);card.btnList.add(button);
			button.setScript(String.join("\n",
				"on evalProbe",
				"  global gOut",
				"  put \"loc1\" into zzLoc",
				"  get \"itval\"",
				"  put ZEval(\"the short name of me\") & \"|\" & ZEval(\"zzLoc\") & \"|\" & ZEval(\"it\") & \"|\" & ZEval(\"btnFn(3)\") into gOut",
				"  put \"|\" & (ZEval(quote & \"a\" & return & \"b\" & quote) is (quote & \"a\" & return & \"b\" & quote)) after gOut",
				"  put \"|\" & ZEval(\"btnFn(\" & quote & \"a\" & return & \"b\" & quote & \")\") after gOut",
				"end evalProbe",
				"function btnFn x",
				"  return \"fn\" & x & \":\" & the short name of me",
				"end btnFn",
				"on sendProbe",
				"  global gOut, gDecl",
				"  put \"old\" into zzHave",
				"  ZSend \"put 34 into zzNew\"",
				"  ZSend \"put 35 into zzHave\"",
				"  ZSend \"put 36 into gDecl\"",
				"  put zzNew & \"|\" & zzHave & \"|\" & gDecl into gOut",
				"end sendProbe",
				"on setProbe",
				"  global gOut",
				"  put \"a\" into v1",
				"  get \"before\"",
				"  ZSetIt \"after\"",
				"  put it & \"|\" & v1 into gOut",
				"end setProbe",
				"on badProbe",
				"  global gOut",
				"  ZBad",
				"  put \"went on:\" & the result into gOut",
				"end badProbe"));
			setGlobal("gout","");
			TTalk.runExternalStatement("send \"evalProbe\" to cd btn 1",card);
			check("Btn|loc1|itval|fn3:Btn|true|".equals(global("gout")),"EvalExpr in the calling handler (me, locals, it, its functions; a return: the text, a call fails): "+global("gout"));
			setGlobal("gdecl","g");
			TTalk.runExternalStatement("send \"sendProbe\" to cd btn 1",card);
			check("34|35|36".equals(global("gout")),"SendCardMessage puts into the handler's variables and its declared global: "+global("gout"));
			check(global("zznew")==null,"a new name is no global: "+global("zznew"));
			TTalk.runExternalStatement("send \"setProbe\" to cd btn 1",card);
			check("after|after".equals(global("gout")),"SetVarValue(1,-1) is `it`, (1,1) the first variable: "+global("gout"));
			TTalk.runExternalStatement("send \"badProbe\" to cd btn 1",card);
			check("went on:1".equals(global("gout")),"a statement that breaks is xresFail and the handler goes on: "+global("gout"));
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}
	/** XFCN: EvalExpr(params[0]) as its result. */
	private static byte[] evalExpr(){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		toPascal(a);
		a.w(0x206f,0x0004);a.leaPc("buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0002,0x004c,0x2268,0x0048,0x4e91);                             // EvalExpr
		a.w(0x206f,0x0004,0x2168,0x0070,0x0042,0x4e75);                             // returnValue = outArgs[0]
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
		return a.assemble();
	}
	/** XCMD: SendCardMessage (1) / SendHCMessage (5) of params[0] or of {@code fixed}; the result code is its result. */
	private static byte[] sendMessage(int request,String fixed){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		if(fixed==null){toPascal(a);a.w(0x206f,0x0004);a.leaPc("buf",1);a.w(0x2149,0x0050);}
		else{a.w(0x206f,0x0004);a.leaPc("text",1);a.w(0x2149,0x0050);}
		a.w(0x317c,request,0x004c,0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004,0x3028,0x004e,0x48c0);                                    // D0 = result
		returnD0(a);
		if(fixed!=null){a.label("text");a.pstr(fixed);}
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
		return a.assemble();
	}
	/** XCMD: SetVarValue(1, -1, params[0]) then SetVarValue(1, 1, params[0]). */
	private static byte[] setVarValue(){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		for(int var:new int[]{-1,1}){
			a.w(0x206f,0x0004);
			a.w(0x217c,0x0000,0x0001,0x0050);a.w(0x217c,var>>>16,var&0xffff,0x0054); // handlerNum 1, varNum
			a.w(0x2168,0x0002,0x0058);                                              // varHndl = params[0]
			a.w(0x317c,206,0x004c,0x2268,0x0048,0x4e91);
		}
		a.w(0x4e75);
		return a.assemble();
	}
	/** ZeroToPas(*params[0], buf) */
	private static void toPascal(Mini68kAssembler a){
		a.w(0x206f,0x0004,0x2268,0x0002,0x2151,0x0050);                             // inArgs[0] = *params[0]
		a.leaPc("buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x0008,0x004c,0x2268,0x0048,0x4e91);                             // ZeroToPas
	}

	// ------------------------------------------------------------------ GetFieldTE

	/** GetFieldTE of a centred / right-aligned field: the record's just is 1 / -1 (HC J-2.3 measured; DrawField centred its title). */
	static void fieldTEHasTheAlignment(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"TE"),"TE");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			OCard card=stack.curCard;
			if(card.partsList==null)card.partsList=new ArrayList<OObject>();if(card.fldList==null)card.fldList=new ArrayList<OField>();
			OField field=new OField(card,1);field.name="Title";field.left=0;field.top=0;field.width=200;field.height=40;field.textFont="Geneva";field.textSize=12;field.textHeight=16;
			card.partsList.add(field);card.fldList.add(field);
			Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			a.w(0x206f,0x0004,0x217c,0x0000,0x0001,0x0050,0x42a8,0x0054,0x42a8,0x0058); // card field, id 0, number 0
			a.leaPc("name",1);a.w(0x2149,0x005c);
			a.w(0x317c,47,0x004c,0x2268,0x0048,0x4e91);                                // GetFieldTE
			a.w(0x206f,0x0004,0x2268,0x0070,0x2251,0x3029,0x003a,0x48c0);               // D0 = (**hTE).just
			returnD0(a);
			a.label("name");a.pstr("Title");
			byte[] code=a.assemble();
			field.textAlign=1;
			check("1".equals(run(stack,"TEJust",code)),"a centred field's TE: just 1");
			field.textAlign=2;
			check(Integer.toUnsignedString(-1).equals(run(stack,"TEJust",code)),"right: just -1");
			field.textAlign=0;
			check("0".equals(run(stack,"TEJust",code)),"left: just 0");
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}

	/** GetFieldTE's style table has HyperCard's group as face bit 7 (FieldToRTF of HyperCard RTF tests it for \hcgroup), and
	 *  SetFieldTE of that record into a plain field gives it the group run back (it was masked to 0x7f both ways). */
	static void fieldTEKeepsGroup(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"TEgroup"),"TEgroup");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		try{
			OCard card=stack.curCard;
			if(card.partsList==null)card.partsList=new ArrayList<OObject>();if(card.fldList==null)card.fldList=new ArrayList<OField>();
			OField from=new OField(card,1),to=new OField(card,2);
			for(OField f:new OField[]{from,to}){f.left=0;f.top=0;f.width=200;f.height=40;f.textFont="Geneva";f.textSize=12;f.textHeight=16;card.partsList.add(f);card.fldList.add(f);}
			from.name="From";to.name="To";
			from.setText("one two three");from.applyTextStyle(4,7,"Geneva",12,128|1); // "two": bold,group
			to.setText("x");
			Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
			a.w(0x206f,0x0004,0x217c,0x0000,0x0001,0x0050,0x42a8,0x0054,0x42a8,0x0058); // card field, id 0, number 0
			a.leaPc("from",1);a.w(0x2149,0x005c);
			a.w(0x317c,47,0x004c,0x2268,0x0048,0x4e91);                                // GetFieldTE
			a.w(0x206f,0x0004,0x2168,0x0070,0x0060);                                    // inArgs[4] = the record
			a.leaPc("to",1);a.w(0x2149,0x005c);
			a.w(0x317c,48,0x004c,0x2268,0x0048,0x4e91);                                // SetFieldTE
			a.w(0x4e75);
			a.label("from");a.pstr("From");a.label("to");a.pstr("To");
			run(stack,"TEGroup",a.assemble());
			check("one two three".equals(to.getText()),"SetFieldTE: the text ("+to.getText()+")");
			check(to.textStyleAt(5).style==(128|1),"\"two\" is bold,group again: "+to.textStyleAt(5).style);
			check(to.textStyleAt(1).style==0&&to.textStyleAt(9).style==0,"the rest plain: "+to.textStyleAt(1).style+" "+to.textStyleAt(9).style);
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);}
	}

	// ------------------------------------------------------------------ external windows

	private static int windowAt,updatesAt,portAt;
	/** XFCN "o" opens a window, "u" SendHCEvent(updateEvt of it) by value, "c" closes it; its events count updates and keep the
	 *  port current at xSetPropEvt. */
	private static byte[] portWindow(){
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x206f,0x0004,0x0c50,0xffff);a.branch(0x67,"event");
		a.w(0x2268,0x0002,0x2251,0x0c11,0x0075);a.branch(0x67,"update");               // "u"
		a.w(0x0c11,0x0063);a.branch(0x67,"close");                                    // "c"
		a.leaPc("rect",1);a.w(0x2149,0x0064);a.leaPc("title",1);a.w(0x2149,0x0068);
		a.w(0x217c,0x0000,0x0001,0x0054,0x42a8,0x0050,0x42a8,0x0060,0x42a8,0x006c);
		a.w(0x317c,0x0064,0x004c,0x2268,0x0048,0x4e91);                             // NewXWindow
		a.w(0x206f,0x0004);a.leaPc("window",1);a.w(0x22a8,0x0070,0x4e75);
		a.label("update");                                                           // the EventRecord by value in inArgs[0..3]
		a.w(0x317c,0x0006,0x0050);a.leaPc("window",1);a.w(0x2151,0x0052,0x42a8,0x0056,0x42a8,0x005a,0x4268,0x005e);
		a.w(0x317c,34,0x004c,0x2268,0x0048,0x4e91,0x4e75);                          // SendHCEvent
		a.label("close");
		a.leaPc("window",1);a.w(0x2151,0x0050,0x317c,0x0065,0x004c,0x2268,0x0048,0x4e91,0x4e75); // CloseXWindow
		a.label("event");
		a.w(0x2268,0x0002,0x3011,0x0c40,0x0006);a.branch(0x66,"notUpdate");
		a.leaPc("updates",1);a.w(0x5291,0x4e75);
		a.label("notUpdate");
		a.w(0x0c40,0x04b1);a.branch(0x66,"done");                                     // xSetPropEvt: GetPort, handled
		a.leaPc("port",1);a.w(0x2f09,0xa874);
		a.w(0x206f,0x0004,0x4228,0x0046);
		a.label("done");a.w(0x4e75);
		windowAt=a.here();a.label("window");a.l(0);updatesAt=a.here();a.label("updates");a.l(0);portAt=a.here();a.label("port");a.l(0);
		a.label("rect");a.w(50,60,150,260);a.label("title");a.pstr("PanPort");
		return a.assemble();
	}

	/**
	 * HC J-2.3 measured: thePort is the card window during an external window's events (MegaWindow saves it in xSetPropEvt and
	 * offset the rect by its origin); SendHCEvent's EventRecord is in inArgs by value, and an update of an external window
	 * reaches its external.
	 */
	static void externalWindowEventsAndSendHCEvent(File dir) throws Exception {
		OStack stack=liveStack(new File(dir,"XW"),"XW");
		PCARD.pc=new PCARD();HZ.setStack(stack);
		PCARD.pc.mainPane=new MyPanel(PCARD.pc);PCARD.pc.mainPane.setSize(64,32); // the card window HyperCard's VM sees (CardWindow68k.open)
		try{
			File f=new File(stack.file.getParentFile(),"XFCN_68k_1_PanPort.data");Files.write(f.toPath(),portWindow());
			Xcmd68k.execute(f,new String[]{"o"},StackTextEncoding.ROMAN,stack);
			check(Xcmd68k.sessions().size()==1,"the VM with a window is kept");
			Xcmd68k.Session s=Xcmd68k.sessions().get(0);
			int window=s.memory.readLong(Xcmd68k.CODE_BASE+windowAt);
			check(window!=0,"NewXWindow made the window");
			CardWindow68k cardWindow=s.macApi.application().cardWindow;
			check(cardWindow!=null,"the card window is there");
			OXWindow ox=OXWindow.find("PanPort");
			check(ox!=null,"the window is known to HyperTalk");
			ox.setVisible(false);                                                     // xSetPropEvt "visible"
			int port=s.memory.readLong(Xcmd68k.CODE_BASE+portAt);
			check(port==cardWindow.record,"thePort in xSetPropEvt is the card window: $"+Integer.toHexString(port)+" (window $"+Integer.toHexString(window)+")");
			int before=s.memory.readLong(Xcmd68k.CODE_BASE+updatesAt);
			Xcmd68k.execute(f,new String[]{"u"},StackTextEncoding.ROMAN,stack);
			check(s.memory.readLong(Xcmd68k.CODE_BASE+updatesAt)==before+1,"SendHCEvent(updateEvt) of the window reached its external: "+before+" -> "+s.memory.readLong(Xcmd68k.CODE_BASE+updatesAt));
			Xcmd68k.execute(f,new String[]{"c"},StackTextEncoding.ROMAN,stack);
			check(OXWindow.find("PanPort")==null,"the window is gone");
		}finally{HZ.setStack(null);Xcmd68k.stackClosing(stack);Xcmd68k.stackClosing(null);}
	}

	// ------------------------------------------------------------------ helpers

	private static void initializeScriptEngine() throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);
		TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		TTalk.errorDialogForTest=()->0;TTalk.lockErrorDialogs=true;
	}
	private static void external(OStack stack,String id,String type,String name,byte[] code) throws Exception {
		File file=new File(stack.file.getParentFile(),("function".equals(type)?"XFCN":"XCMD")+"_68k_"+id+"_"+name+".data");Files.write(file.toPath(),code);
		stack.rsrc.addXcmd(new Rsrc.xcmdClass(id,type,name,file.getName(),"mac68k",Integer.toString(code.length)));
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
	private static void setGlobal(String name,String value){MemoryData g=TTalk.globalData;synchronized(g){if(g.nameList==null){g.nameList=new ArrayList<String>();g.valueList=new ArrayList<String>();g.treeset=new java.util.TreeSet<String>();}int i=g.nameList.indexOf(name);if(i<0){g.nameList.add(name);g.valueList.add(value);g.treeset.add(name);}else g.valueList.set(i,value);}}
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);
		a.w(0x2140,0x0050);
		a.leaPc("d0buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x000d,0x004c);         // request 13 LongToStr (unsigned)
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);
		a.leaPc("d0buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0007,0x004c);         // request 7 PasToZero
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042); // returnValue = outArgs[0]
		a.w(0x4e75);
		a.label("d0buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
