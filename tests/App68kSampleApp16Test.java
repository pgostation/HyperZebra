import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Behaviours the SampleMac68KApp16 programs needed (Oct 26 2026), in one program:
 * - a picture played into a port whose textProc, rectProc and ovalProc are the program's own hands them its text and shapes
 *   instead of drawing them (Avara reads its levels so: QuickDraw68k.pictureText/pictureShapeProc);
 * - the printer driver's default print record 'PREC' 0 is there to read (Swivel 3D: "Memory is Full." without it);
 * - the Display Manager's mode entries carry a name (Ferazel's Wand asserted on a NIL displayModeName and quit);
 * - NewMovieFromFile without newMovieActive leaves the movie inactive (L-ZONE's Director casts played at 0,0 of the stage),
 *   and SetMovieTime moves it to the record's time in the record's own scale;
 * - LUpdate draws only the cells in its region: none in a window not shown yet (Cythera's To-Do list quit the game);
 * - under a Japanese system the system font has Osaka's 16-pixel lines at 12 points (dialog texts lost their last line).
 * Run with a display.
 */
public class App68kSampleApp16Test {
	// A5-relative globals
	static final int PORT=-200,PROCS=-260,TEXTS=-264,TEXT_LENGTH=-266,RECTS=-268,RECT_VERB=-270,OVALS=-272,OVAL_VERB=-274,OVAL_TOP=-276,
		PREC=-280,COUNT=-284,LIST=-288,DM_NAME=-292,SPEC=-370,REFNUM=-372,MOVIE=-376,ACTIVE=-378,TIME_RECORD=-394,MOVIE_TIME=-398,MOVIE_SCALE=-402,DONE=-404,WIN=-410,LIST_HANDLE=-414,DRAWS=-416,HIDDEN_DRAWS=-418,SHOWN_DRAWS=-420;

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x486d,PORT&0xffff,0xa86f);       // PEA PORT(A5); _OpenPort
		a.w(0x486d,PROCS&0xffff,0xa8ea);      // PEA PROCS(A5); _SetStdProcs
		a.leaPc("textProc",0);a.w(0x2b48,PROCS&0xffff);          // the program's own textProc, rectProc and ovalProc
		a.leaPc("rectProc",0);a.w(0x2b48,(PROCS+8)&0xffff);
		a.leaPc("ovalProc",0);a.w(0x2b48,(PROCS+16)&0xffff);
		a.w(0x41ed,PROCS&0xffff,0x2b48,(PORT+104)&0xffff);         // LEA PROCS(A5),A0; MOVE.L A0,PORT.grafProcs(A5)
		a.w(0x42a7,0x3f3c,0x0080,0xa9bc);     // CLR.L -(SP); MOVE.W #128,-(SP); _GetPicture
		a.peaPc("frame");a.w(0xa8f6);        // PEA frame(PC); _DrawPicture
		a.w(0x42a7,0x2f3c,0x5052,0x4543,0x4267,0xa9a0,0x2b5f,PREC&0xffff); // GetResource('PREC', 0)
		// DMNewDisplayModeList(1, 0, 0, &count, &list); DMGetIndexedDisplayModeFromList(list, 0, 0, callback, 0)
		a.w(0x4267,0x2f3c,0x0000,0x0001,0x42a7,0x42a7,0x486d,COUNT&0xffff,0x486d,LIST&0xffff,0x303c,0x0a36,0xabeb,0x544f);
		a.w(0x4267,0x2f2d,LIST&0xffff,0x42a7,0x42a7);a.peaPc("modeEntry");a.w(0x42a7,0x303c,0x0a37,0xabeb,0x544f);
		// EnterMovies; FSMakeFSSpec(0, 0, "M.mov", &spec); OpenMovieFile(&spec, &refNum, fsRdPerm)
		a.w(0x4267,0x303c,0x0001,0xaaaa,0x544f);
		a.w(0x4267,0x4267,0x42a7);a.peaPc("movieName");a.w(0x486d,SPEC&0xffff,0x303c,0x0001,0xaa52,0x544f);
		a.w(0x4267,0x486d,SPEC&0xffff,0x486d,REFNUM&0xffff,0x3f3c,0x0100,0x303c,0x0192,0xaaaa,0x544f);
		// NewMovieFromFile(&movie, refNum, NIL, NIL, 0, NIL): no newMovieActive
		a.w(0x4267,0x486d,MOVIE&0xffff,0x3f2d,REFNUM&0xffff,0x42a7,0x42a7,0x4267,0x42a7,0x303c,0x00f0,0xaaaa,0x544f);
		a.w(0x4267,0x2f2d,MOVIE&0xffff,0x303c,0x000a,0xaaaa,0x3b5f,ACTIVE&0xffff); // GetMovieActive
		// SetMovieTime(movie, {300, scale 600}); GetMovieTime(movie, NIL); GetMovieTimeScale(movie)
		a.w(0x42ad,TIME_RECORD&0xffff,0x2b7c,0x0000,0x012c,(TIME_RECORD+4)&0xffff,0x2b7c,0x0000,0x0258,(TIME_RECORD+8)&0xffff,0x42ad,(TIME_RECORD+12)&0xffff);
		a.w(0x2f2d,MOVIE&0xffff,0x486d,TIME_RECORD&0xffff,0x303c,0x003c,0xaaaa);
		a.w(0x42a7,0x2f2d,MOVIE&0xffff,0x42a7,0x303c,0x0039,0xaaaa,0x2b5f,MOVIE_TIME&0xffff);
		a.w(0x42a7,0x2f2d,MOVIE&0xffff,0x303c,0x0029,0xaaaa,0x2b5f,MOVIE_SCALE&0xffff);
		// a list with an LDEF of its own in a window not shown yet: LUpdate(visRgn) draws no cell there, and some once it is shown
		a.w(0x42a7,0x42a7);a.peaPc("windowBounds");a.peaPc("windowTitle");a.w(0x4267,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913,0x2b5f,WIN&0xffff); // NewWindow(NIL, bounds, title, FALSE, 0, -1, FALSE, 0)
		a.w(0x2f2d,WIN&0xffff,0xa873);       // SetPort(window)
		a.w(0x42a7);a.peaPc("listView");a.peaPc("listCells");a.w(0x42a7,0x3f3c,0x0080,0x2f2d,WIN&0xffff,0x3f3c,0x0100,0x4267,0x4267,0x4267,0x3f3c,0x0044,0xa9e7,0x2b5f,LIST_HANDLE&0xffff); // LNew(..., LDEF 128, window, drawIt)
		a.w(0x426d,DRAWS&0xffff,0x206d,WIN&0xffff,0x2f28,0x0018,0x2f2d,LIST_HANDLE&0xffff,0x3f3c,0x0064,0xa9e7,0x3b6d,DRAWS&0xffff,HIDDEN_DRAWS&0xffff); // LUpdate(visRgn, list)
		a.w(0x2f2d,WIN&0xffff,0xa915);       // ShowWindow(window)
		a.w(0x426d,DRAWS&0xffff,0x206d,WIN&0xffff,0x2f28,0x0018,0x2f2d,LIST_HANDLE&0xffff,0x3f3c,0x0064,0xa9e7,0x3b6d,DRAWS&0xffff,SHOWN_DRAWS&0xffff);
		a.w(0x3b7c,0x0001,DONE&0xffff);       // MOVE.W #1,DONE(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		a.branch(0x60,"loop");
		// textProc(byteCount, textBuf, numer, denom)
		a.label("textProc");
		a.w(0x526d,TEXTS&0xffff,0x3b6f,0x0010,TEXT_LENGTH&0xffff,0x205f,0x4fef,0x000e,0x4ed0);
		// rectProc(verb, r)
		a.label("rectProc");
		a.w(0x526d,RECTS&0xffff,0x1b6f,0x0008,RECT_VERB&0xffff,0x205f,0x5c8f,0x4ed0);
		// ovalProc(verb, r)
		a.label("ovalProc");
		a.w(0x526d,OVALS&0xffff,0x1b6f,0x0008,OVAL_VERB&0xffff,0x226f,0x0004,0x3b51,OVAL_TOP&0xffff,0x205f,0x5c8f,0x4ed0);
		// the mode list iterator (userData, index, displaymodeInfo): the entry's displayModeName
		a.label("modeEntry");
		a.w(0x206f,0x0004,0x2b68,0x0018,DM_NAME&0xffff,0x205f,0x4fef,0x000c,0x4ed0);
		a.label("frame");a.w(0,0,100,100);
		a.label("windowBounds");a.w(60,60,160,260);
		a.label("windowTitle");a.pstr("List");
		a.label("listView");a.w(0,0,48,100);
		a.label("listCells");a.w(0,0,3,1);
		a.label("movieName");a.pstr("M.mov");
		return a.assemble();
	}

	/** 'LDEF' 128: counts lDrawMsg calls in DRAWS(A5). */
	static byte[] ldef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0c6f,0x0001,0x0016,0x6604,0x526d,DRAWS&0xffff); // CMPI.W #lDrawMsg,22(SP); BNE.S +4; ADDQ.W #1,DRAWS(A5)
		a.w(0x205f,0x4fef,0x0014,0x4ed0);                    // MOVEA.L (SP)+,A0; LEA 20(SP),SP; JMP (A0)
		return a.assemble();
	}

	/** A version 2 PICT 0,0-100,100: LongText "Hello" at 20,10, frameRect 30,10-40,60, paintOval 50,20-70,80. */
	static byte[] picture(){
		java.io.ByteArrayOutputStream p=new java.io.ByteArrayOutputStream();
		int[] words={0,0,0,100,100, 0x0011,0x02ff, 0x0c00,0xffff,0xffff,0,0,0,0,0,100,0,100,0,0,
			0x0028,20,10};
		for(int w:words){p.write(w>>8);p.write(w);}
		p.write(5);for(char c:"Hello".toCharArray())p.write(c);
		for(int w:new int[]{0x0030,30,10,40,60, 0x0051,50,20,70,80, 0x00ff}){p.write(w>>8);p.write(w);}
		byte[] b=p.toByteArray();b[0]=(byte)(b.length>>8);b[1]=(byte)b.length;return b;
	}

	public static void main(String[] args) throws Exception {
		// the system font of a Japanese system measures as Osaka: 12, 3, 12, 1 at 12 points
		boolean was=Fonts68k.japaneseSystem;Fonts68k.japaneseSystem=true;
		int[] info;try{info=Fonts68k.fontInfo(Fonts68k.font(0,12,0));}finally{Fonts68k.japaneseSystem=was;}
		if(info[0]!=12||info[1]!=3||info[3]!=1)throw new AssertionError("system font 12 under a Japanese system: "+java.util.Arrays.toString(info)+", expected Osaka's 12, 3, _, 1");
		System.out.println("Japanese system font FontInfo "+java.util.Arrays.toString(info));

		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test-app16");dir.mkdirs();
		File movie=new File(new File(new File(new File("tests"),"data"),"quicktime"),"container"+File.separator+"flat.mov");
		if(!movie.isFile())throw new AssertionError("tests/data/quicktime/container/flat.mov is missing (run from the project folder)");
		Files.copy(movie.toPath(),new File(dir,"M.mov").toPath(),StandardCopyOption.REPLACE_EXISTING);
		File file=new File(dir,"SampleApp16App");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PICT"),128,null,0,picture()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("LDEF"),128,null,0,ldef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)0x80,0,0x20,0,0,0,0x10,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.memory.readWord(process.a5+DONE)!=1))Thread.sleep(50);
		if(process.finished||process.memory.readWord(process.a5+DONE)!=1)throw new AssertionError("the program did not get through: "+process.exitMessage);
		int a5=process.a5;
		int texts=process.memory.readWord(a5+TEXTS),length=process.memory.readWord(a5+TEXT_LENGTH),rects=process.memory.readWord(a5+RECTS),ovals=process.memory.readWord(a5+OVALS);
		int rectVerb=process.memory.readByte(a5+RECT_VERB),ovalVerb=process.memory.readByte(a5+OVAL_VERB),ovalTop=(short)process.memory.readWord(a5+OVAL_TOP);
		System.out.println("picture through the port's procedures: text "+texts+" ("+length+" bytes), rects "+rects+" (verb "+rectVerb+"), ovals "+ovals+" (verb "+ovalVerb+", top "+ovalTop+")");
		if(texts!=1||length!=5)throw new AssertionError("the picture's text did not go to the textProc");
		if(rects!=1||rectVerb!=0)throw new AssertionError("the picture's frameRect did not go to the rectProc");
		if(ovals!=1||ovalVerb!=1||ovalTop!=50)throw new AssertionError("the picture's paintOval did not go to the ovalProc");
		int prec=process.memory.readLong(a5+PREC);
		if(prec==0||process.api.handleSize(prec)<120)throw new AssertionError("no 'PREC' 0 default print record");
		int name=process.memory.readLong(a5+DM_NAME);
		String modeName=name==0?null:new String(process.memory.readBytes(name+1,process.memory.readByte(name)),java.nio.charset.StandardCharsets.US_ASCII);
		System.out.println("display mode 0: '"+modeName+"', PREC 0 of "+process.api.handleSize(prec)+" bytes");
		if(modeName==null||!modeName.matches("\\d+ x \\d+"))throw new AssertionError("the display mode entry has no name: "+modeName);
		int active=process.memory.readWord(a5+ACTIVE),time=process.memory.readLong(a5+MOVIE_TIME),scale=process.memory.readLong(a5+MOVIE_SCALE);
		System.out.println("movie: active "+Integer.toHexString(active)+", time "+time+" of scale "+scale);
		if(process.memory.readLong(a5+MOVIE)==0)throw new AssertionError("NewMovieFromFile made no movie");
		if((active&0xff00)!=0)throw new AssertionError("a movie opened without newMovieActive is active");
		if(scale<=0||time!=scale/2)throw new AssertionError("SetMovieTime to 300/600 put the movie at "+time+" of "+scale);
		int hiddenDraws=process.memory.readWord(a5+HIDDEN_DRAWS),shownDraws=process.memory.readWord(a5+SHOWN_DRAWS);
		System.out.println("LUpdate(visRgn): "+hiddenDraws+" cells drawn while the window was hidden, "+shownDraws+" once shown");
		if(hiddenDraws!=0)throw new AssertionError("LUpdate drew cells outside its region (a hidden window's empty visRgn)");
		if(shownDraws<3)throw new AssertionError("LUpdate did not draw the cells of a shown window: "+shownDraws);
		System.out.println("68K SampleMac68KApp16 test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
