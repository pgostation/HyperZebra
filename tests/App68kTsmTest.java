import java.io.File;

/**
 * Text Services Manager: a TSM-aware program with an active 'tsvc' document gets what the host input method composes as
 * kTextServiceClass/kUpdateActiveInputArea Apple events (text + fix length), and a TSMTE ('tmTE') document gets it
 * inserted into its TERec, underlined while composing. Input-method events are injected as the host IME would send
 * them. Run with a display.
 */
public class App68kTsmTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfda0,0x42ad,0xfd9c,0x42ad,0xfd98,0x42ad,0xfd88);
		a.w(0x4267,0x3f3c,0x0001);a.peaPc("types");a.w(0x486d,0xfd78,0x42a7,0x7000,0xaa54,0x3b5f,0xfd7a); // NewTSMDocument before registering -> -646 (tsmNeverRegisteredErr: WASTE's WENew passes it over)
		a.w(0x4267,0x7014,0xaa54,0x3b5f,0xfd90);                              // InitTSMAwareApplication -> -624
		// AEInstallEventHandler('tsvc', 'updt', handler, 0, false)
		a.w(0x4267,0x2f3c,0x7473,0x7663,0x2f3c,0x7570,0x6474);a.peaPc("handler");a.w(0x42a7,0x4267,0x303c,0x091f,0xa816,0x3b5f,0xfd8e); // -626
		// NewTSMDocument(1, types, VAR doc(-612), refcon $77)
		a.w(0x4267,0x3f3c,0x0001);a.peaPc("types");a.w(0x486d,0xfd9c,0x2f3c,0x0000,0x0077,0x7000,0xaa54,0x3b5f,0xfd8c); // -628
		a.w(0x4267,0x2f2d,0xfd9c,0x7002,0xaa54,0x4a5f);                        // ActivateTSMDocument(doc)
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(visible, documentProc)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		a.w(0x598f);a.peaPc("terect");a.peaPc("terect");a.w(0xa9d2,0x2b5f,0xfd94); // TENew -> -620
		a.w(0x2f2d,0xfd94,0xa9d8);                                            // TEActivate
		a.w(0x7014,0xa322,0x2b48,0xfd80,0x2250,0x22ad,0xfd94);                // TSMTERec handle (NewHandle,CLEAR 20) -> -640; textH = te
		a.w(0x4267,0x3f3c,0x0001);a.peaPc("types2");a.w(0x486d,0xfd7c,0x2f2d,0xfd80,0x7000,0xaa54,0x3b5f,0xfd8a); // NewTSMDocument('tmTE', VAR -644, refcon = rec handle) -> -630
		a.w(0x7040,0xa31e,0x2b48,0xff74);                                     // NewPtrClear(64) -> -140: the handler's ranges and counters
		a.w(0x3b7c,0x0001,0xfe5e);                                            // ready flag
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a1f);
		a.branch(0x67,"loop");
		a.w(0x4267,0x486d,0xff60,0x7004,0xaa54,0x4a1f);                        // TSMEvent(&event)
		a.w(0x0c6d,0x0003,0xff60);a.branch(0x66,"loop");                      // keyDown: switch to the TSMTE document
		a.w(0x206d,0xff74,0x52a8,0x0030);                                     // keys++ (buffer+48)
		a.w(0x0c6d,0x0002,0xfe5e);a.branch(0x67,"allwindow");
		a.w(0x0c6d,0x0003,0xfe5e);a.branch(0x67,"docinline");
		a.w(0x0c6d,0x0004,0xfe5e);a.branch(0x67,"loop");
		a.w(0x4267,0x2f2d,0xfd9c,0x7003,0xaa54,0x4a5f);                        // DeactivateTSMDocument(doc)
		a.w(0x4267,0x2f2d,0xfd7c,0x7002,0xaa54,0x4a5f);                        // ActivateTSMDocument(doc2)
		a.w(0x3b7c,0x0002,0xfe5e);
		a.branch(0x60,"loop");
		a.label("allwindow");
		a.w(0x4267,0x42a7,0x3f3c,0x0100,0x7010,0xaa54,0x4a5f);                 // UseInputWindow(NIL, true)
		a.w(0x3b7c,0x0003,0xfe5e);a.branch(0x60,"loop");
		a.label("docinline");
		a.w(0x4267,0x2f2d,0xfd7c,0x4267,0x7010,0xaa54,0x4a5f);                 // UseInputWindow(doc2, false): the document inline again
		a.w(0x3b7c,0x0004,0xfe5e);a.branch(0x60,"loop");
		a.label("handler");                                                    // pascal OSErr handler(event, reply, refcon)
		a.w(0x4e56,0xfff8,0x52ad,0xfda0);                                     // LINK A6,#-8; calls++ (-608)
		a.w(0x4267,0x2f2e,0x0010,0x2f3c,0x6b64,0x6174,0x2f3c,0x2a2a,0x2a2a,0x486e,0xfff8,0x486d,0xfda8,0x2f3c,0x0000,0x0040,0x486e,0xfffc,0x303c,0x0e11,0xa816,0x4a5f); // AEGetParamPtr(event,'kdat',****,&type,-600(A5),64,&size)
		a.w(0x2b6e,0xfffc,0xfd98);                                            // size -> -616
		a.w(0x4267,0x2f2e,0x0010,0x2f3c,0x6669,0x786c,0x2f3c,0x6c6f,0x6e67,0x486e,0xfff8,0x486d,0xfda4,0x2f3c,0x0000,0x0004,0x486e,0xfffc,0x303c,0x0e11,0xa816,0x4a5f); // fixl -> -604
		a.w(0x4267,0x2f2e,0x0010,0x2f3c,0x6872,0x6e67,0x2f3c,0x7472,0x6179,0x486e,0xfff8,0x2f2d,0xff74,0x2f3c,0x0000,0x0018,0x486e,0xfffc,0x303c,0x0e11,0xa816,0x206d,0xff74,0x315f,0x0034); // hrng -> buffer, result buffer+52
		a.w(0x4267,0x2f2e,0x0010,0x2f3c,0x7564,0x6e67,0x2f3c,0x7472,0x6179,0x486e,0xfff8,0x206d,0xff74,0x4868,0x0018,0x2f3c,0x0000,0x0018,0x486e,0xfffc,0x303c,0x0e11,0xa816,0x206d,0xff74,0x315f,0x0036); // udng -> buffer+24, result buffer+54
		a.w(0x426e,0x0014,0x4e5e,0x205f,0x4fef,0x000c,0x4ed0);
		a.label("types");a.w(0x7473,0x7663);                                   // 'tsvc'
		a.label("types2");a.w(0x746d,0x5445);                                  // 'tmTE'
		a.label("bounds");a.w(100,100,300,400);
		a.label("terect");a.w(10,10,150,250);
		a.label("title");a.pstr("TSM");
		return a.assemble();
	}

	static void waitFor(MacApp68k process,java.util.function.BooleanSupplier done,String what) throws Exception {
		long deadline=System.currentTimeMillis()+8000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&!done.getAsBoolean())Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(!done.getAsBoolean())throw new AssertionError("timed out waiting for "+what);
	}
	static String bytesAt(MacApp68k process,int address,int n) throws Exception {StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++)sb.append((char)process.memory.readByte(address+i));return sb.toString();}
	static int word(MacApp68k process,int address){try{return process.memory.readWord(address);}catch(Exception e){return -1;}}
	static int lng(MacApp68k process,int address){try{return process.memory.readLong(address);}catch(Exception e){return -1;}}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"TsmApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final MacApp68k process=MacApp68k.launch(file,null);
		waitFor(process,()->process.toolbox!=null&&!process.toolbox.windows.order.isEmpty()&&word(process,process.a5-418)==1,"the window");
		int a5=process.a5;
		System.out.println("InitTSMAwareApplication="+(short)process.memory.readWord(a5-624)+" AEInstallEventHandler="+(short)process.memory.readWord(a5-626)+" NewTSMDocument="+(short)process.memory.readWord(a5-628)+"/"+(short)process.memory.readWord(a5-630)+" doc=$"+Integer.toHexString(process.memory.readLong(a5-612))+" doc2=$"+Integer.toHexString(process.memory.readLong(a5-644)));
		if((short)process.memory.readWord(a5-646)!=-2504)throw new AssertionError("NewTSMDocument before InitTSMAwareApplication: tsmNeverRegisteredErr, was "+(short)process.memory.readWord(a5-646));
		if(process.memory.readWord(a5-624)!=0||process.memory.readWord(a5-628)!=0||process.memory.readWord(a5-630)!=0||process.memory.readLong(a5-612)==0)throw new AssertionError("TSM setup failed");
		int record=process.toolbox.windows.order.get(0).record;Thread.sleep(600);
		// phase 1: the 'tsvc' document gets kUpdateActiveInputArea events
		MacAppHost.of(process).injectInputMethod(record,"ab","");
		waitFor(process,()->lng(process,a5-608)==1,"the first update event");
		String text=bytesAt(process,a5-600,process.memory.readLong(a5-616));int fix=process.memory.readLong(a5-604);
		System.out.println("update 1: '"+text+"' fixLength="+fix);
		if(!text.equals("ab")||fix!=0)throw new AssertionError("the composing text did not arrive as an unfixed active area");
		MacAppHost.of(process).injectInputMethod(record,"","abc");
		waitFor(process,()->lng(process,a5-608)==2,"the second update event");
		text=bytesAt(process,a5-600,process.memory.readLong(a5-616));fix=process.memory.readLong(a5-604);
		System.out.println("update 2: '"+text+"' fixLength="+fix);
		if(!text.equals("abc")||fix!=3)throw new AssertionError("the committed text did not arrive fixed");
		// the last update, nothing left to compose, still carries both ranges (ｼｽﾃﾑｿﾌﾄｴﾃﾞｨﾀ's handler returns errAEDescNotFound without them)
		final int buffer=process.memory.readLong(a5-140);
		if(word(process,buffer+52)!=0||word(process,buffer+54)!=0)throw new AssertionError("no hilite/update range: "+(short)word(process,buffer+52)+"/"+(short)word(process,buffer+54));
		if(word(process,buffer)!=1||lng(process,buffer+2)!=3||lng(process,buffer+6)!=3||word(process,buffer+10)!=1)throw new AssertionError("the hilite range should be the caret after the fixed text");
		if(word(process,buffer+24)!=2||lng(process,buffer+26)!=0||lng(process,buffer+30)!=2||lng(process,buffer+36)!=0||lng(process,buffer+40)!=3)throw new AssertionError("the update range should replace the 2 bytes of the area with the 3 new ones");
		// phase 2: the TSMTE document edits its TERec itself
		process.toolbox.hostListener().postKey(3,0,0x74,0x80);
		waitFor(process,()->word(process,a5-418)==2,"the document switch");
		final int te=process.memory.readLong(a5-620);Thread.sleep(200);
		MacAppHost.of(process).injectInputMethod(record,"xy","");
		waitFor(process,()->{try{return process.toolbox.textEdit.textOf(te).length==2;}catch(Exception e){return false;}},"the TSMTE insertion");
		String teText=new String(process.toolbox.textEdit.textOf(te),"US-ASCII");
		System.out.println("TSMTE composing: '"+teText+"' caret="+java.util.Arrays.toString(process.toolbox.hostListener().textCaret()));
		if(!teText.equals("xy"))throw new AssertionError("the TERec does not hold the composing text: '"+teText+"'");
		if(process.toolbox.hostListener().textCaret()==null)throw new AssertionError("no caret position for the input method's candidate window");
		MacAppHost.of(process).injectInputMethod(record,"","xyz");
		waitFor(process,()->{try{return process.toolbox.textEdit.textOf(te).length==3;}catch(Exception e){return false;}},"the TSMTE commit");
		teText=new String(process.toolbox.textEdit.textOf(te),"US-ASCII");int[] sel=process.toolbox.textEdit.selection(te);
		System.out.println("TSMTE committed: '"+teText+"' selection "+sel[0]+".."+sel[1]);
		if(!teText.equals("xyz")||sel[0]!=3||sel[1]!=3)throw new AssertionError("the TERec does not hold the committed text with the caret after it");
		if(process.memory.readLong(a5-608)!=2)throw new AssertionError("the TSMTE document must not send update events to the program");
		// UseInputWindow(NIL, true) takes every document of the program to the input window; the call naming a document ends that
		process.toolbox.hostListener().postKey(3,1,0x74,0x80);
		waitFor(process,()->word(process,a5-418)==3,"UseInputWindow(NIL)");Thread.sleep(200);
		int keys=lng(process,buffer+48);
		MacAppHost.of(process).injectInputMethod(record,"","q");
		waitFor(process,()->lng(process,buffer+48)>keys,"the committed text as a key");
		if(process.toolbox.textEdit.textOf(te).length!=3)throw new AssertionError("with UseInputWindow(NIL, true) the document must not take the text");
		process.toolbox.hostListener().postKey(3,2,0x74,0x80);
		waitFor(process,()->word(process,a5-418)==4,"UseInputWindow(doc, false)");Thread.sleep(200);
		MacAppHost.of(process).injectInputMethod(record,"","w");
		waitFor(process,()->{try{return process.toolbox.textEdit.textOf(te).length==4;}catch(Exception e){return false;}},"inline input in the document again");
		System.out.println("68K TSM test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
