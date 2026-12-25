import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * Toolbox details SoftWindows 68K 1.0.2 and its Apple Installer 3.4 script depend on. Run with a display.
 * <ul>
 * <li>CopyBits of a one-bit source in srcOr on a colour port gives its set bits the foreground colour and leaves the rest
 *     (Inside Macintosh: Imaging With QuickDraw, Boolean transfer modes with colour pixels): SoftWindows draws Windows'
 *     captions and selected icon titles as white glyphs in srcOr, and ORing the inks drew them as nothing.</li>
 * <li>PBGetVInfo with a negative ioVolIndex and a full pathname of a volume that is not mounted answers nsvErr: Apple
 *     Installer 3 asks for its next floppy so ("Win Install 2:") and called the startup disk it got instead "the wrong disk".</li>
 * <li>PBGetVol names the volume even when the default directory is a working directory: SoftWindows puts that name in
 *     front of the partial path its installer saved, and with the folder's name drive C: was not found. PBSetVol with that
 *     volume name and the working directory's refNum makes the working directory the default again (GetVol(name,ref) ...
 *     SetVol(name,ref)): ResEdit then opens its own file by name, and with the volume's root it said it was damaged.</li>
 * <li>ModalDialog tracks a control with the action -1 (its contrlAction): a program's pop-up CDEF that sets contrlAction to
 *     -1 shows its menu from the autoTrack message (SoftWindows' PC Hard Disk Drives pop-ups did nothing).</li>
 * <li>While the program takes a host menu choice's made-up mouse-down, the pointer (GetMouse, low-memory Mouse) is in the
 *     menu bar: SoftWindows gave the click to Windows when the pointer rested on its PC screen.</li>
 * </ul>
 */
public class App68kSoftWindowsToolboxTest {
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}

	/** LEA -$140(A5),A0 and 128 bytes cleared: the parameter block at -$140. */
	static void clearBlock(Mini68kAssembler a,String label){
		a.w(0x41ed,0xfec0,0x701f);a.label(label);a.w(0x4298);a.dbra(0,label);a.w(0x41ed,0xfec0);
	}

	/** CopyBits, PBGetVInfo, PBGetVol. */
	static byte[] fileAndDrawingCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e);                                // InitGraf
		a.w(0x41ed,0xffe0,0x30bc,0x0032,0x317c,0x0032,0x0002,0x317c,0x0096,0x0004,0x317c,0x00fa,0x0006); // bounds (50,50,150,250)
		a.w(0x426d,0xffd8);                                       // empty title
		a.w(0x42a7,0x42a7,0x486d,0xffe0,0x486d,0xffd8,0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7);
		a.w(0xaa45,0x2b5f,0xfff0,0x2f2d,0xfff0,0xa873);           // NewCWindow -> -$10(A5); SetPort
		a.w(0x41ed,0xffa8,0x4250,0x4268,0x0002,0x317c,0xffff,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(blue)
		a.w(0x41ed,0xffc8,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x001e,0x0004,0x317c,0x0028,0x0006,0x486d,0xffc8,0xa8a2); // PaintRect (10,10,30,40)
		// a 16x8 one-bit BitMap at -$90 over the data at -$A0: the left 4 pixels of each row set
		for(int i=0;i<4;i++)a.w(0x2b7c,0xf000,0xf000,0xff60+i*4);
		a.w(0x41ed,0xff70,0x43ed,0xff60,0x2089,0x317c,0x0002,0x0004,0x4268,0x0006,0x4268,0x0008,0x317c,0x0008,0x000a,0x317c,0x0010,0x000c); // baseAddr, rowBytes 2, bounds (0,0,8,16)
		a.w(0x41ed,0xff90,0x4290,0x317c,0x0008,0x0004,0x317c,0x0010,0x0006); // source rect (0,0,8,16) at -$70
		a.w(0x41ed,0xff88,0x30bc,0x000a,0x317c,0x000a,0x0002,0x317c,0x0012,0x0004,0x317c,0x001a,0x0006); // (10,10,18,26) at -$78
		a.w(0x41ed,0xff80,0x30bc,0x0014,0x317c,0x000a,0x0002,0x317c,0x001c,0x0004,0x317c,0x001a,0x0006); // (20,10,28,26) at -$80
		a.w(0x41ed,0xffa8,0x30bc,0xffff,0x317c,0xffff,0x0002,0x317c,0xffff,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(white)
		a.w(0x486d,0xff70,0x206d,0xfff0,0x4868,0x0002,0x486d,0xff90,0x486d,0xff88,0x3f3c,0x0001,0x42a7,0xa8ec); // CopyBits(bitmap, portBits, src, (10,10,18,26), srcOr, NIL)
		a.w(0x41ed,0xffa8,0x30bc,0xffff,0x4268,0x0002,0x4268,0x0004,0x486d,0xffa8,0xaa14); // RGBForeColor(red)
		a.w(0x486d,0xff70,0x206d,0xfff0,0x4868,0x0002,0x486d,0xff90,0x486d,0xff80,0x3f3c,0x0001,0x42a7,0xa8ec); // CopyBits(..., (20,10,28,26), srcOr, NIL)
		a.w(0x3f3c,0x000b,0x3f3c,0x000b,0x486d,0xffc0,0xaa17);    // GetCPixel(11,11) -> -$40: a set bit under white
		a.w(0x3f3c,0x0014,0x3f3c,0x000b,0x486d,0xffb8,0xaa17);    // GetCPixel(20,11) -> -$48: a clear bit
		a.w(0x3f3c,0x000b,0x3f3c,0x0015,0x486d,0xffa0,0xaa17);    // GetCPixel(11,21) -> -$60: a set bit under red
		a.w(0x3f3c,0x0014,0x3f3c,0x0015,0x486d,0xff98,0xaa17);    // GetCPixel(20,21) -> -$68
		// PBGetVInfo(ioVolIndex -1, "NoSuchDisk:") -> -$A2; (ioVolIndex -1, "NoSuch", ioVRefNum 0) -> -$A4
		a.w(0x2b7c,0x0b4e,0x6f53,0xfea0,0x2b7c,0x7563,0x6844,0xfea4,0x2b7c,0x6973,0x6b3a,0xfea8); // "\pNoSuchDisk:" at -$160
		a.w(0x2b7c,0x064e,0x6f53,0xfe80,0x2b7c,0x7563,0x6800,0xfe84); // "\pNoSuch" at -$180
		clearBlock(a,"c1");a.w(0x43ed,0xfea0,0x2149,0x0012,0x317c,0xffff,0x001c,0xa007,0x3b40,0xff5e);
		clearBlock(a,"c2");a.w(0x43ed,0xfe80,0x2149,0x0012,0x317c,0xffff,0x001c,0xa007,0x3b40,0xff5c);
		// a folder "SWTst" in the startup volume's root, a working directory on it as the default, then PBGetVol and PBHGetVInfo
		a.w(0x2b7c,0x0553,0x5754,0xfe20,0x3b7c,0x7374,0xfe24);  // "\pSWTst" at -$1E0
		clearBlock(a,"c3");a.w(0x43ed,0xfe20,0x2149,0x0012,0x317c,0xffff,0x0016,0x217c,0x0000,0x0002,0x0030,0x7006,0xa260,0x3b40,0xff5a); // PBDirCreate -> -$A6
		clearBlock(a,"c4");a.w(0x43ed,0xfe20,0x2149,0x0012,0x317c,0xffff,0x0016,0x217c,0x0000,0x0002,0x0030,0x7009,0xa260,0x2b68,0x0030,0xff4c); // PBGetCatInfo: its dirID -> -$B4
		clearBlock(a,"c5");a.w(0x317c,0xffff,0x0016,0x217c,0x4552,0x494b,0x001c,0x216d,0xff4c,0x0030,0x7001,0xa260,0x3b40,0xff58,0x3b68,0x0016,0xff56); // PBOpenWD -> -$A8, refNum -> -$AA
		clearBlock(a,"c6");a.w(0x316d,0xff56,0x0016,0xa015,0x3b40,0xff54); // PBSetVol(working directory) -> -$AC
		clearBlock(a,"c7");a.w(0x43ed,0xfe60,0x2149,0x0012,0xa014,0x3b40,0xff52,0x3b68,0x0016,0xff4a); // PBGetVol -> -$AE, name at -$1A0, vRefNum -> -$B6
		clearBlock(a,"c8");a.w(0x43ed,0xfe40,0x2149,0x0012,0x317c,0xffff,0x0016,0xa207,0x3b40,0xff50); // PBHGetVInfo(-1) -> -$B0, name at -$1C0
		clearBlock(a,"c8a");a.w(0x317c,0xffff,0x0016,0xa015);  // the startup volume's root as the default
		clearBlock(a,"c8b");a.w(0x43ed,0xfe60,0x2149,0x0012,0x316d,0xff56,0x0016,0xa015,0x3b40,0xff48); // PBSetVol(GetVol's name, the working directory) -> -$B8
		clearBlock(a,"c8c");a.w(0xa014,0x3b68,0x0016,0xff46);  // PBGetVol: vRefNum -> -$BA
		clearBlock(a,"c9");a.w(0x317c,0xffff,0x0016,0xa015);   // the startup volume as the default again
		clearBlock(a,"c10");a.w(0x316d,0xff56,0x0016,0x7002,0xa260); // PBCloseWD
		clearBlock(a,"c11");a.w(0x43ed,0xfe20,0x2149,0x0012,0x317c,0xffff,0x0016,0x217c,0x0000,0x0002,0x0030,0xa209); // PBHDelete the folder
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);                         // MOVE.W #$1234,-$50(A5); ExitToShell
		return a.assemble();
	}

	/** ModalDialog over a dialog whose item 2 is a control of the program's own CDEF 128. */
	static byte[] dialogCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c,0x2b5f,0xfff0); // GetNewDialog(128,nil,-1) -> -$10(A5)
		a.w(0x42a7,0x486d,0xffee,0xa991);                         // ModalDialog(nil, -$12(A5))
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);
		return a.assemble();
	}
	/**
	 * pascal long CDEF(short varCode, ControlHandle, short message, long param): initCntl sets contrlAction to -1 (track through
	 * autoTrack, as Apple's pop-up CDEF does), testCntl answers part 10, autoTrack marks -$60(A5) with $4242.
	 */
	static byte[] cdef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0x0000,0x302e,0x000c);                         // link a6,#0; move.w 12(a6),d0
		a.w(0x0c40,0x0003);a.branch(0x66,"notInit");             // cmpi.w #3,d0 (initCntl); bne
		a.w(0x206e,0x000e,0x2050,0x217c,0xffff,0xffff,0x0020);   // contrlAction = -1
		a.branch(0x60,"zero");
		a.label("notInit");
		a.w(0x0c40,0x0001);a.branch(0x66,"notTest");             // testCntl
		a.w(0x2d7c,0x0000,0x000a,0x0014);a.branch(0x60,"exit"); // result 10
		a.label("notTest");
		a.w(0x0c40,0x0008);a.branch(0x66,"zero");                // autoTrack
		a.w(0x3b7c,0x4242,0xffa0);                               // move.w #$4242,-$60(a5)
		a.label("zero");
		a.w(0x42ae,0x0014);
		a.label("exit");
		a.w(0x4e5e,0x205f,0x4fef,0x000c,0x4ed0);                  // unlk; pop the return address and 12 bytes of parameters; return
		return a.assemble();
	}
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,1);
		for(int[] item:new int[][]{{120,200,140,260,4},{20,20,40,200,7}}){o.write(0);o.write(0);o.write(0);o.write(0);for(int i=0;i<4;i++)word(o,item[i]);o.write(item[4]);
			byte[] data=item[4]==4?"OK".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1):new byte[]{0,(byte)128};o.write(data.length);o.write(data,0,data.length);}
		return o.toByteArray();
	}
	static byte[] dlog(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,100);word(o,100);word(o,260);word(o,400);word(o,1);word(o,0x0100);word(o,0);word(o,0);word(o,0);word(o,128);o.write(0);o.write(0);return o.toByteArray();}
	static byte[] cntl(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,20);word(o,20);word(o,40);word(o,200);word(o,0);word(o,0x0100);word(o,1);word(o,0);word(o,128*16);word(o,0);word(o,0);o.write(0);o.write(0);return o.toByteArray();}

	/** GetNextEvent until a mouse-down; the low-memory Mouse at that moment -> -$40(A5). */
	static byte[] menuPointerCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.label("loop");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xffd0,0xa970,0x101f);   // GetNextEvent(everyEvent, -$30(A5))
		a.w(0x4a00);a.branch(0x67,"loop");
		a.w(0x0c6d,0x0001,0xffd0);a.branch(0x66,"loop");         // until what = mouseDown
		a.w(0x2b78,0x0830,0xffc0);                               // MOVE.L Mouse,-$40(A5)
		a.w(0x3b7c,0x1234,0xffb0,0xa9f4);
		return a.assemble();
	}

	static MacApp68k launch(String name,byte[] code,Object[][] extra) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		for(Object[] r:extra)rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc((String)r[0]),(Integer)r[1],null,0,(byte[])r[2]));
		rf.write();
		return MacApp68k.launch(file,null);
	}
	static int rgb(M68kMemory m,int at) throws Exception {return (m.readWord(at)>>>8)<<16|(m.readWord(at+2)>>>8)<<8|m.readWord(at+4)>>>8;}
	static String pascal(M68kMemory m,int at) throws Exception {int n=m.readByte(at);return new String(m.readBytes(at+1,n),java.nio.charset.StandardCharsets.ISO_8859_1);}

	public static void main(String[] args) throws Exception {
		// CopyBits and the File Manager
		MacApp68k p=launch("SoftWindowsToolboxTest",fileAndDrawingCode(),new Object[0][]);
		p.thread.join(30000);
		M68kMemory m=p.memory;int a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("did not reach the end: "+p.exitMessage);
		System.out.printf("srcOr white: set bit %06X, clear bit %06X; srcOr red: set bit %06X, clear bit %06X%n",rgb(m,a5-0x40),rgb(m,a5-0x48),rgb(m,a5-0x60),rgb(m,a5-0x68));
		if(rgb(m,a5-0x40)!=0xffffff)throw new AssertionError("a one-bit source in srcOr under a white foreground should paint its set bits white");
		if(rgb(m,a5-0x48)!=0x0000ff)throw new AssertionError("a clear bit in srcOr should leave the blue under it");
		if(rgb(m,a5-0x60)!=0xff0000)throw new AssertionError("a one-bit source in srcOr under a red foreground should paint its set bits red over blue, not their inks ORed");
		if(rgb(m,a5-0x68)!=0x0000ff)throw new AssertionError("a clear bit under a red foreground should leave the blue");
		int missing=(short)m.readWord(a5-0xa2),partial=(short)m.readWord(a5-0xa4);
		System.out.println("PBGetVInfo \"NoSuchDisk:\" -> "+missing+", \"NoSuch\" -> "+partial);
		if(missing!=-35)throw new AssertionError("PBGetVInfo of a volume name that is not mounted should answer nsvErr, not "+missing);
		if(partial!=0)throw new AssertionError("PBGetVInfo of a partial name should fall back on ioVRefNum: "+partial);
		int openWD=(short)m.readWord(a5-0xa8),setVol=(short)m.readWord(a5-0xac),getVol=(short)m.readWord(a5-0xae),wd=(short)m.readWord(a5-0xaa),reported=(short)m.readWord(a5-0xb6);
		String defaultName=pascal(m,a5-0x1a0),volumeName=pascal(m,a5-0x1c0);
		System.out.println("PBOpenWD "+openWD+" ("+wd+"), PBSetVol "+setVol+", PBGetVol "+getVol+" -> "+reported+" \""+defaultName+"\"; the volume is \""+volumeName+"\"");
		if(openWD!=0||setVol!=0||getVol!=0)throw new AssertionError("working directory set-up failed");
		if(reported!=wd)throw new AssertionError("PBGetVol should report the working directory's refNum "+wd+", not "+reported);
		if(volumeName.isEmpty()||!defaultName.equals(volumeName))throw new AssertionError("PBGetVol with a working directory as the default should name the volume \""+volumeName+"\", not \""+defaultName+"\"");
		int restore=(short)m.readWord(a5-0xb8),restored=(short)m.readWord(a5-0xba);
		System.out.println("PBSetVol(\""+defaultName+"\", "+wd+") "+restore+" -> PBGetVol "+restored);
		if(restore!=0||restored!=wd)throw new AssertionError("PBSetVol with GetVol's volume name and working directory should make that working directory the default again (ResEdit), not "+restored);

		// ModalDialog and a pop-up CDEF tracking itself
		p=launch("SoftWindowsDialogTest",dialogCode(),new Object[][]{{"DLOG",128,dlog()},{"DITL",128,ditl()},{"CNTL",128,cntl()},{"CDEF",128,cdef()}});
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window w=p.toolbox.windows.order.get(0);
		p.toolbox.events.postMouse(true,w.left+30,w.top+30,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,w.left+30,w.top+30,0x80,System.currentTimeMillis());
		p.thread.join(5000);
		m=p.memory;a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("ModalDialog did not return for the control: "+p.exitMessage);
		int item=(short)m.readWord(a5-0x12),marker=m.readWord(a5-0x60);
		System.out.printf("ModalDialog item %d, autoTrack marker $%04X%n",item,marker);
		if(item!=2)throw new AssertionError("ModalDialog should report the control item 2, not "+item);
		if(marker!=0x4242)throw new AssertionError("a CDEF whose contrlAction is -1 should get the autoTrack message from ModalDialog");

		// a host menu choice while the pointer rests elsewhere
		p=launch("SoftWindowsMenuPointerTest",menuPointerCode(),new Object[0][]);
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.host==null))Thread.sleep(50);
		Thread.sleep(1500);
		MacAppHost.of(p).simulateMouse(200,150,false);Thread.sleep(300);
		p.toolbox.events.postMenuSelection(1,1);
		p.thread.join(5000);
		m=p.memory;a5=p.a5;
		if(m.readWord(a5-0x50)!=0x1234)throw new AssertionError("the menu choice's mouse-down never came: "+p.exitMessage);
		int mouse=m.readLong(a5-0x40);
		System.out.printf("low-memory Mouse while the menu mouse-down is taken: v=%d h=%d%n",(short)(mouse>>>16),(short)mouse);
		if((short)(mouse>>>16)!=MacAppHost.MENU_EVENT_V||(short)mouse!=MacAppHost.MENU_EVENT_H)
			throw new AssertionError("the pointer should be in the menu bar while the program takes a host menu choice");
		System.out.println("68K SoftWindows Toolbox test passed.");
		System.exit(0);
	}
}
