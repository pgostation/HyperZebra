import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * UltraHyperDisc game sweep (Nov 4 2026), text in a hosted application:
 * <ul>
 * <li>A picture drawn at another aspect stretches its text with it, as StdText scales by numer/denom in h and v apart: Barney
 * Carnage draws its 359x149 title picture over its 640x480 window, and its lines ran off the right side (the size followed the
 * height, the glyphs kept their own width).</li>
 * <li>HideControl of a control that is already invisible erases nothing: Chips &amp; Dips Info hides its invisible scroll bar
 * at 0,0,150,16 before it moves it out, and the first letters of its text were gone.</li>
 * </ul>
 * Run with a display.
 */
public class App68kUltraHyperTextTest {
	/** A version 1 picture, frame 100x20: Helvetica 12, "HHHHHHHH" at 2,15. */
	static byte[] picture(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		byte[] body={0x11,0x01, 0x03,0x00,0x15, 0x0d,0x00,0x0c, 0x28,0x00,0x0f,0x00,0x02,0x08,'H','H','H','H','H','H','H','H', (byte)0xff};
		int size=10+body.length;o.write(size>>8);o.write(size);o.writeBytes(new byte[]{0,0,0,0,0,20,0,100});o.writeBytes(body);
		return o.toByteArray();
	}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		a.w(0x42a7,0x3f3c,128,0xa9bc,0x2b5f,0xff54); // GetPicture(128) -> -172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("wide");a.w(0xa8f6);   // DrawPicture(pic, wide): twice as wide, as tall
		a.w(0x2f2d,0xff54);a.peaPc("narrow");a.w(0xa8f6); // DrawPicture(pic, narrow): its own size
		a.peaPc("black");a.w(0xa8a2);         // PaintRect(black)
		a.w(0x42a7,0x2f2d,0xff5c);a.peaPc("black");a.peaPc("empty"); // NewControl(window, black, "", FALSE, 0, 0, 1, scrollBarProc, 0)
		a.w(0x4267,0x4267,0x4267,0x3f3c,1,0x3f3c,16,0x42a7,0xa954,0x2b5f,0xff58); // -> -168(A5)
		a.w(0x2f2d,0xff58,0xa958);            // HideControl: it is invisible already
		a.w(0x3b7c,0x0001,0xff42);            // MOVE.W #1,-190(A5): done
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60,0x0c40,0x0003);a.branch(0x67,"quit"); // keyDown quits
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);                          // ExitToShell
		a.label("bounds");a.w(60,60,300,360);
		a.label("wide");a.w(10,10,30,210);
		a.label("narrow");a.w(40,10,60,110);
		a.label("black");a.w(100,10,250,26);
		a.label("title");a.pstr("Text");
		a.label("empty");a.pstr("");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PICT"),128,null,0,picture()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	/** Columns from the first to the last dark pixel in rows top..bottom-1, x 0..259. */
	static int inkWidth(MacApp68k p,int record,int top,int bottom) throws Exception {
		int first=-1,last=-1;
		for(int x=0;x<260;x++)for(int y=top;y<bottom;y++)if(TestPixels.dark(TestPixels.rgb(p,record,x,y))){if(first<0)first=x;last=x;break;}
		return first<0?0:last-first+1;
	}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=buildApplication(new File(dir,"UltraHyperTextApp"));
		MacApp68k process=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.cpu.a[5]-190)==0))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.cpu.a[5]-190)==0)throw new AssertionError("the application did not finish drawing: "+process.exitMessage);
		Thread.sleep(300);
		int record=process.toolbox.windows.order.get(0).record;
		int wide=inkWidth(process,record,10,30),narrow=inkWidth(process,record,40,60);
		System.out.println("picture text ink: stretched "+wide+" px, own size "+narrow+" px");
		StringBuilder failed=new StringBuilder();
		if(narrow<20)failed.append("the picture's text was not drawn at its own size: "+narrow+"; ");
		else if(wide<narrow*17/10)failed.append("a picture drawn twice as wide draws its text twice as wide: "+wide+" vs "+narrow+"; ");
		else System.out.println("  ok  the stretched picture's text is stretched too");
		if(!TestPixels.dark(TestPixels.rgb(process,record,18,175)))failed.append("HideControl of an invisible control erased its rectangle; ");
		else System.out.println("  ok  HideControl of an invisible control left the black rectangle");
		if(failed.length()>0)throw new AssertionError(failed.toString());
		process.toolbox.events.postKey(EventManager68k.KEY_DOWN,12,'q',0);
		process.thread.join(5000);
		System.out.println("App68kUltraHyperTextTest passed");
		System.exit(0);
	}
}
