import java.io.File;

/**
 * Picture recording and the device's inverse table, as SuperPaint 3.0 relies on them (Oct 16 2026). The program:
 * - records a PaintRect while another port draws (that drawing must stay out) and while a second port carries a copy of
 *   the window's picSave (that drawing must go in), compared with a picture of the PaintRect alone;
 * - calls SetPortPix on an old-style port (OpenPort + SetPortBits): Color QuickDraw leaves such a port alone;
 * - plays a picture with a PicComment and a line into the window with its own commentProc and lineProc: the comment
 *   reaches the commentProc, and a picture the lineProc opens while the outer one plays records the StdLine it calls;
 * - GetCatInfo of its folder (ioFDirIndex -1) into a 104-byte DirInfo followed by a sentinel the call must not touch;
 * - UnloadScrap, which writes the scrap file "Clipboard File" (CLIP/MACS) into the System Folder.
 * Java then checks theGDevice's gdITable (a real inverse table whose seed is the device table's ctSeed). Run with a display.
 */
public class App68kPictureRecordingTest {
	// A5-relative globals (all below the QuickDraw globals)
	static final int W=-0x130,PROCS=-0x200,PICA=-0x220,S1=-0x224,PICB=-0x228,S2=-0x22c,SAVE=-0x230,AFTER=-0x234,PIX=-0x238,X=-0x23c,
		DH=-0x240,CK=-0x242,CS=-0x244,NF=-0x246,NP=-0x24a,NS=-0x24e,DONE=-0x250,CR=-0x254,BM=-0x280,P2=-0x300,BUF=-0x340,PB=-0x3c0,EVENT=-0x3f0;
	static int d(int offset){return offset&0xffff;}

	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(40).l(2048).l(8).l(32);            // above A5, below A5, JT size, JT offset
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);     // unloaded entry: offset 0, MOVE.W #1,-(SP); _LoadSeg
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // _InitDialogs(nil); _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,d(W),0x2f2d,d(W),0xa873);  // MOVE.L (SP)+,W(A5); SetPort(window)
		// control: a picture of PaintRect(r2) alone
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x2b5f,d(PICA)); // OpenPicture -> PICA
		a.peaPc("r2");a.w(0xa8a2,0xa8f4);    // PaintRect(r2); ClosePicture
		a.w(0x206d,d(PICA),0xa025,0x2b40,d(S1)); // GetHandleSize -> S1
		// an old-style port drawing into a 16x16 BitMap of its own
		a.w(0x486d,d(P2),0xa86f);             // OpenPort(P2)
		a.w(0x41ed,d(BUF),0x2b48,d(BM),0x3b7c,0x0002,d(BM+4),0x42ad,d(BM+6),0x3b7c,0x0010,d(BM+10),0x3b7c,0x0010,d(BM+12));
		a.w(0x486d,d(BM),0xa875);             // SetPortBits(BM)
		a.w(0x598f,0xaa03,0x2b5f,d(PIX),0x2f2d,d(PIX),0xaa06); // SetPortPix(NewPixMap) on the old port: nothing happens
		// the test picture: drawing in P2 stays out until P2 carries the window's picSave
		a.w(0x2f2d,d(W),0xa873);              // SetPort(window)
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x2b5f,d(PICB)); // OpenPicture -> PICB
		a.w(0x206d,d(W),0x2b68,0x005c,d(SAVE)); // window picSave -> SAVE
		a.w(0x486d,d(P2),0xa873);a.peaPc("r1");a.w(0xa8a2); // SetPort(P2); PaintRect(r1): not recorded
		a.w(0x2b6d,d(SAVE),d(P2+92));         // P2.picSave := the window's
		a.peaPc("r2");a.w(0xa8a2);            // PaintRect(r2): recorded
		a.w(0x42ad,d(P2+92));                 // P2.picSave := NIL
		a.w(0x2f2d,d(W),0xa873,0xa8f4);       // SetPort(window); ClosePicture
		a.w(0x206d,d(W),0x2b68,0x005c,d(AFTER)); // window picSave after ClosePicture -> AFTER
		a.w(0x206d,d(PICB),0xa025,0x2b40,d(S2)); // GetHandleSize -> S2
		// picture X: a PicComment(100, 4 bytes) and a line
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x2b5f,d(X));
		a.w(0x7004,0xa122,0x2b48,d(DH));      // NewHandle(4) -> DH
		a.w(0x3f3c,0x0064,0x3f3c,0x0004,0x2f2d,d(DH),0xa8f2); // PicComment(100, 4, DH)
		a.w(0x3f3c,0x0001,0x3f3c,0x0001,0xa893,0x3f3c,0x000c,0x3f3c,0x000c,0xa891); // MoveTo(1,1); LineTo(12,12)
		a.w(0xa8f4);                          // ClosePicture
		// the window's own commentProc (index 9) and lineProc (index 1)
		a.w(0x486d,d(PROCS),0xa8ea);          // SetStdProcs(PROCS)
		a.leaPc("myComment",0);a.w(0x2b48,d(PROCS+36));
		a.leaPc("myLine",0);a.w(0x2b48,d(PROCS+4));
		a.w(0x206d,d(W),0x43ed,d(PROCS),0x2149,0x0068); // window.grafProcs := PROCS
		a.w(0x426d,d(NF),0x426d,d(CK),0x426d,d(CS),0x42ad,d(NS));
		a.w(0x2f2d,d(X));a.peaPc("frame");a.w(0xa8f6); // DrawPicture(X, frame)
		a.w(0x206d,d(W),0x42a8,0x0068);       // window.grafProcs := NIL
		// GetCatInfo of the default directory into a DirInfo followed by a sentinel
		a.w(0x2b7c,0x5a5a,0x5a5a,d(PB+104));
		a.w(0x42ad,d(PB+12),0x42ad,d(PB+18),0x426d,d(PB+22),0x3b7c,0xffff,d(PB+28),0x42ad,d(PB+48));
		a.w(0x41ed,d(PB),0x7009,0xa260,0x3b40,d(CR)); // LEA PB(A5),A0; MOVEQ #9,D0; _HFSDispatch (PBGetCatInfo); result -> CR
		a.w(0x42a7,0xa9fa,0x588f);            // UnloadScrap: the scrap goes to the scrap file
		a.w(0x3b7c,0x0001,d(DONE));
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,d(EVENT),0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent
		a.branch(0x60,"loop");
		// pascal commentProc(kind, dataSize: INTEGER; dataHandle: Handle)
		a.label("myComment");
		a.w(0x3b6f,0x000a,d(CK),0x3b6f,0x0008,d(CS)); // kind -> CK, dataSize -> CS
		a.w(0x205f,0x508f,0x4ed0);            // MOVE.L (SP)+,A0; ADDQ.L #8,SP; JMP (A0)
		// pascal lineProc(newPt: Point): the first time, records StdLine into a picture of its own
		a.label("myLine");
		a.w(0x4a6d,d(NF));a.branch(0x66,"plain"); // TST.W NF(A5); BNE plain
		a.w(0x3b7c,0x0001,d(NF));
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x2b5f,d(NP)); // OpenPicture -> NP
		a.w(0x2f2f,0x0004,0xa890,0xa8f4);     // StdLine(newPt); ClosePicture
		a.w(0x206d,d(NP),0xa025,0x2b40,d(NS)); // GetHandleSize -> NS
		a.w(0x2f2d,d(NP),0xa8f5);             // KillPicture
		a.branch(0x60,"out");
		a.label("plain");
		a.w(0x2f2f,0x0004,0xa890);            // StdLine(newPt)
		a.label("out");
		a.w(0x205f,0x588f,0x4ed0);            // MOVE.L (SP)+,A0; ADDQ.L #4,SP; JMP (A0)
		a.label("bounds");a.w(60,60,200,300);
		a.label("title");a.pstr("Recording");
		a.label("frame");a.w(0,0,20,30);
		a.label("r1");a.w(4,4,12,12);
		a.label("r2");a.w(2,2,10,10);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PictureRecordingApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		new File(new File(FileSystem68k.bootVolumeDirectory(),"System Folder"),"Clipboard File").delete(); // made by this run's UnloadScrap only
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.memory.readWord(process.a5+DONE)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(process.memory.readWord(process.a5+DONE)!=1)throw new AssertionError("the application did not finish");
		M68kMemory m=process.memory;int a5=process.a5;
		int s1=m.readLong(a5+S1),s2=m.readLong(a5+S2),save=m.readLong(a5+SAVE),after=m.readLong(a5+AFTER),picB=m.readLong(a5+PICB);
		System.out.println("PaintRect picture="+s1+" bytes, with other-port drawing="+s2+" bytes; picSave during="+Integer.toHexString(save)+" after="+Integer.toHexString(after));
		if(s1<=13)throw new AssertionError("the control picture recorded nothing: "+s1);
		if(s2!=s1)throw new AssertionError("drawing in another port went into the picture, or the copied picSave did not record: "+s2+" vs "+s1);
		if(save!=picB||after!=0)throw new AssertionError("OpenPicture/ClosePicture did not set and clear the port's picSave: "+Integer.toHexString(save)+"/"+Integer.toHexString(after));
		int version=m.readWord(a5+P2+6);
		System.out.println("old port after SetPortPix: portBits.rowBytes=$"+Integer.toHexString(version));
		if((version&0xc000)==0xc000)throw new AssertionError("SetPortPix turned an old-style port into a colour port");
		int kind=(short)m.readWord(a5+CK),size=(short)m.readWord(a5+CS),nested=m.readLong(a5+NS);
		System.out.println("commentProc kind="+kind+" size="+size+"; picture opened in the lineProc during DrawPicture="+nested+" bytes");
		if(kind!=100||size!=4)throw new AssertionError("the played PicComment did not reach the commentProc");
		if(nested<=13)throw new AssertionError("a picture opened while another plays did not record: "+nested);
		int result=(short)m.readWord(a5+CR),sentinel=m.readLong(a5+PB+104),dirId=m.readLong(a5+PB+48),attributes=m.readByte(a5+PB+30);
		System.out.println("GetCatInfo result="+result+" dirID="+dirId+" attributes=$"+Integer.toHexString(attributes)+" sentinel=$"+Integer.toHexString(sentinel));
		if(result!=0||(attributes&0x10)==0)throw new AssertionError("GetCatInfo did not describe the folder");
		if(sentinel!=0x5a5a5a5a)throw new AssertionError("GetCatInfo wrote past the 104-byte DirInfo");
		int device=m.readLong(0xcc8),data=m.readLong(device),iTab=m.readLong(data+6),iData=m.readLong(iTab);
		int pixMap=m.readLong(m.readLong(data+22)),table=m.readLong(pixMap+42),ctSeed=m.readLong(m.readLong(table));
		int iSeed=m.readLong(iData),res=m.readWord(iData+4),iSize=process.toolbox.api.handleSize(iTab);
		System.out.println("gdITable: seed $"+Integer.toHexString(iSeed)+" (ctSeed $"+Integer.toHexString(ctSeed)+") res "+res+" size "+iSize);
		if(res<3||res>5||iSize<6+(1<<(3*res)))throw new AssertionError("theGDevice's gdITable is not an inverse table");
		if(iSeed!=ctSeed)throw new AssertionError("the inverse table's seed is not the device table's ctSeed");
		File scrapFile=new File(process.toolbox.files.systemFolder,"Clipboard File");byte[] scrapInfo=FinderInfo68k.read(scrapFile);
		System.out.println("scrap file "+scrapFile+" exists="+scrapFile.isFile()+" type="+(scrapInfo==null?"-":new String(scrapInfo,0,8,"ISO-8859-1")));
		if(!scrapFile.isFile()||scrapInfo==null||!new String(scrapInfo,0,8,"ISO-8859-1").equals("CLIPMACS"))throw new AssertionError("UnloadScrap did not write the scrap file 'Clipboard File' (CLIP/MACS) in the System Folder");
		System.out.println("68K picture recording test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
