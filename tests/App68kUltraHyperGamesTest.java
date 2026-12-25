import java.io.File;

/**
 * UltraHyperDisc game sweep (Nov 4 2026), two classic NewWindow windows in one program:
 * <ul>
 * <li>"wctb": GetNewWindow with a 'wctb' (black content colour) erases the content black, but the classic GrafPort keeps its white
 * bkColor: Final Impact draws its 1-bit sprites through its black-content window's port (SetPortBits, EraseRect, DrawPicture) and
 * the whole game was black.</li>
 * <li>"openport": OpenPort on a NewWindow record, then ShowWindow and drawing through it, lands in the window: WordSmith 1.1
 * re-initializes its board window that way; as a screen port its ShowWindow wrote the buffer Handle over baseAddr and the window
 * stayed white.</li>
 * </ul>
 * Run with a display.
 */
public class App68kUltraHyperGamesTest {
	static final int WINDOW1=-230,WINDOW2=-234; // A5-relative

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x42a7,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x2b5f,WINDOW1&0xffff); // GetNewWindow(128,nil,-1): wctb 128
		a.w(0x2f2d,WINDOW1&0xffff,0xa873);    // SetPort(window1)
		a.peaPc("cell");a.w(0xa8a3);         // EraseRect((0,0,20,20)): the port's background, white
		a.w(0x42a7,0x3f3c,0x0081,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd,0x2b5f,WINDOW2&0xffff); // GetNewWindow(129,nil,-1): invisible
		a.w(0x2f2d,WINDOW2&0xffff,0xa86f);    // OpenPort(window2)
		a.w(0x2f2d,WINDOW2&0xffff,0xa915);    // ShowWindow(window2)
		a.w(0x2f2d,WINDOW2&0xffff,0xa873);    // SetPort(window2)
		a.peaPc("cell");a.w(0xa8a2);         // PaintRect((0,0,20,20))
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		a.label("cell");a.w(0,0,20,20);
		return a.assemble();
	}

	/** A 'WIND' without positioning: plainDBox, visible or not, empty title. */
	static byte[] wind(int top,int left,int bottom,int right,boolean visible){
		return new byte[]{(byte)(top>>8),(byte)top,(byte)(left>>8),(byte)left,(byte)(bottom>>8),(byte)bottom,(byte)(right>>8),(byte)right,
			0,2,(byte)(visible?1:0),0,0,0,0,0,0,0,0,0};
	}
	/** A 'wctb' of five parts, the content colour (part 0) black. */
	static byte[] blackContent(){
		byte[] t=new byte[8+5*8];t[7]=4;
		for(int i=0;i<5;i++){int e=8+i*8;t[e+1]=(byte)i;if(i==4)for(int k=2;k<8;k++)t[e+k]=(byte)0xff;}
		return t;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"UltraHyperGamesApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,wind(60,40,220,300,true)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("wctb"),128,null,0,blackContent()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),129,null,0,wind(60,340,220,600,false)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)0x80,0,0x20,0,0,0,0x20,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.size()<2))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.size()<2)throw new AssertionError("the application did not open its windows: "+process.exitMessage);
		Thread.sleep(2000);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		int a5=process.memory.readLong(0x904),w1=process.memory.readLong(a5+WINDOW1),w2=process.memory.readLong(a5+WINDOW2);
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("wctb")){
			int erased=TestPixels.rgb(process,w1,5,5),content=TestPixels.rgb(process,w1,100,100);
			System.out.println("wctb window: erased "+Integer.toHexString(erased)+", content "+Integer.toHexString(content));
			if(content!=0)throw new AssertionError("the 'wctb' content colour should fill the window black");
			if(erased!=0xffffff)throw new AssertionError("EraseRect in a classic window with a black 'wctb' content colour should erase to the port's white bkColor");
		}
		if(only.isEmpty()||only.equals("openport")){
			int[] px=process.api.quickDraw().windowPortPixels(w2);
			if(px==null||px[4]<8)throw new AssertionError("an OpenPort'd NewWindow record should keep its window buffer, got "+(px==null?"none":px[4]+"-bit bits"));
			int painted=TestPixels.rgb(process,w2,5,5);
			System.out.println("OpenPort'd window: painted "+Integer.toHexString(painted));
			if(painted!=0)throw new AssertionError("PaintRect through an OpenPort'd NewWindow record should land in the window");
		}
		System.out.println("App68kUltraHyperGamesTest passed");
		System.exit(0);
	}
}
