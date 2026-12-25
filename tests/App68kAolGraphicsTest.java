import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Window, Dialog, Control and List Manager and QuickDraw fixes from the XCMDs_AOL check (Oct 24 2026): a NewWindow/NewDialog record
 * the Window Manager allocates is a Ptr GetPtrSize knows (Dialoger's dChanger refused its dialog), ShowDialogItem moving an item
 * back only when it is hidden by its rect (CreditsDisplay's blank dialog), DragGrayRgn leaving the region where it was dropped
 * (Bag-o-Tricks' DragGrayRect), the arithmetic pen modes with the pattern bit, 40-47 (Color PolyTools), srcCopy text clearing its
 * character boxes on an indexed port (Dialoger's group-box label), a radio button without a title leaving the label laid in its rect
 * alone (HyperFind), LSetCell reaching the guest copy of a list with its own LDEF at once (ResCopy 2.0) and the card port's colours
 * read for HyperCard's copy of the card (HyperThings' CardColor). Also (Dec 17 2026) srcBic text on a direct port clears the glyphs to
 * the background colour (the System 7.5 Finder's selected icon names: PaintRect, TextMode(srcBic), DrawString). Headless; every
 * fixture is made in code.
 */
public class App68kAolGraphicsTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;
	private static M68kMemory memory;private static Mac68kApi api;private static M68kCpu cpu;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-aol-graphics").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			vm(stack);
			windowRecordsArePtrs();
			showItemByItsRect();
			dragGrayRgnMovesTheRegion();
			arithmeticPatternModes();
			srcCopyTextClearsItsBoxes();
			srcBicTextOnDirectPort();
			untitledRadioKeepsItsLabel();
			listCellsReachTheGuestCopy();
			portColors();
		}finally{deleteTree(dir);}
		System.out.println("App68kAolGraphicsTest passed");
		System.exit(0);
	}

	/** NewWindow/NewDialog with NIL storage: GetPtrSize of the record is its size (a real heap Ptr; dChanger validates the DialogPtr so),
	 *  and DisposeWindow/DisposeDialog/CloseDialog give the block back (an external that opened and closed one leaves no state). */
	static void windowRecordsArePtrs() throws Exception {
		int w=trap(4,0xa913,0,l(0),l(rect(60,60,160,260)),l(pstr("W")),w(0),w(0),l(-1),w(0),l(0));
		check(w!=0,"NewWindow");
		check(ptrSize(w)==156,"GetPtrSize of a NewWindow record: "+ptrSize(w));
		int blocks=api.liveBlockCount();
		trap(0,0xa914,0,l(w)); // DisposeWindow
		check(ptrSize(w)==0,"DisposeWindow disposes the record's Ptr");
		check(api.liveBlockCount()<blocks,"one block fewer at least: "+blocks+" -> "+api.liveBlockCount());
		int d=newDialog();
		check(ptrSize(d)>=170,"GetPtrSize of a NewDialog record: "+ptrSize(d));
		trap(0,0xa982,0,l(d)); // CloseDialog
		check(ptrSize(d)==0,"CloseDialog of a NIL-storage dialog leaves no Ptr behind (no state that would keep the external's VM)");
		int own=memory.allocate(200,2);
		int w2=trap(4,0xa913,0,l(own),l(rect(60,60,160,260)),l(pstr("W")),w(0),w(0),l(-1),w(0),l(0));
		check(w2==own,"NewWindow in the program's storage");
		check(ptrSize(w2)==0,"the program's own storage is no Ptr of the Window Manager");
		trap(0,0xa914,0,l(w2));
	}
	private static int ptrSize(int p) throws Exception {cpu.a[0]=p;cpu.d[0]=0;pc+=2;api.handle(cpu,0xa021,pc);return cpu.d[0];}

	/** HideDialogItem moves an item 16384 to the right only when its left is below 8192, ShowDialogItem back only when it is above:
	 *  CreditsDisplay hides its picture, SetDialogItems the next PICT with the on-screen rect it saved and shows it. */
	static void showItemByItsRect() throws Exception {
		int d=newDialog();
		check(itemLeft(d)==10,"item 1 at 10: "+itemLeft(d));
		trap(0,0xa827,0,l(d),w(1));check(itemLeft(d)==16394,"hidden: 16394, "+itemLeft(d));
		trap(0,0xa827,0,l(d),w(1));check(itemLeft(d)==16394,"hidden twice: still 16394, "+itemLeft(d));
		trap(0,0xa828,0,l(d),w(1));check(itemLeft(d)==10,"shown: 10, "+itemLeft(d));
		trap(0,0xa828,0,l(d),w(1));check(itemLeft(d)==10,"shown twice: still 10, "+itemLeft(d));
		trap(0,0xa827,0,l(d),w(1));
		int type=memory.allocate(2,2),handle=memory.allocate(4,2),box=memory.allocate(8,2);
		trap(0,0xa98d,0,l(d),w(1),l(type),l(handle),l(box));
		trap(0,0xa98e,0,l(d),w(1),w(memory.readWord(type)),l(memory.readLong(handle)),l(rect(10,10,50,50))); // SetDialogItem with the visible rect
		trap(0,0xa828,0,l(d),w(1));
		check(itemLeft(d)==10,"SetDialogItem's on-screen rect, then ShowDialogItem: stays at 10 (was -16374): "+itemLeft(d));
		trap(0,0xa983,0,l(d));
	}

	/** DragGrayRgn: the result is the offset, and the region is left offset by it (the ROM's DragTheRgn moves theRgn with the outline);
	 *  a drop outside slopRect gives $80008000 and leaves it where it was. */
	static void dragGrayRgnMovesTheRegion() throws Exception {
		int world=gworld(320,240,32);
		int rgn=trap(4,0xa8d8,0);trap(0,0xa8df,0,l(rgn),l(rect(20,30,40,90))); // NewRgn; RectRgn
		int moved=drag(rgn,50,35,140,95,rect(0,0,240,320));
		check(moved==((60<<16)|90),"the offset 60,90: "+Integer.toHexString(moved));
		int[] b=bbox(rgn);check(b[0]==80&&b[1]==120&&b[2]==100&&b[3]==180,"the region moved by it: "+java.util.Arrays.toString(b));
		moved=drag(rgn,130,90,200,300,rect(80,120,100,180)); // dropped outside slopRect
		check(moved==0x80008000,"outside slopRect: "+Integer.toHexString(moved));
		b=bbox(rgn);check(b[0]==80&&b[1]==120,"left where it was: "+java.util.Arrays.toString(b));
		setGWorld(world);
	}
	private static int drag(int rgn,int startH,int startV,int endH,int endV,int slop) throws Exception {
		GUI.mouseH=endH;GUI.mouseV=endV;GUI.mouseDown=true;
		Thread up=new Thread(()->{try{Thread.sleep(120);}catch(InterruptedException e){}GUI.mouseDown=false;});up.start();
		try{return trap(4,0xa905,0,l(rgn),l((startV<<16)|(startH&0xffff)),l(rect(-1000,-1000,1000,1000)),l(slop),w(0),l(0));}
		finally{up.join();GUI.mouseDown=false;}
	}

	/** PenMode 40-47: arithmetic modes with the pattern bit (Color QuickDraw: bit 5 arithmetic, bit 3 pattern, bits 0-2 the operation). */
	static void arithmeticPatternModes() throws Exception {
		gworld(32,32,32);int r=rect(0,0,8,8);
		trap(0,0xa862,0,l(33));trap(0,0xa8a2,0,l(r)); // black
		trap(0,0xa862,0,l(69));trap(0,0xa89c,0,w(45));trap(0,0xa8a2,0,l(r)); // yellow in 45 = addMax
		check(rgb(4,4)==0xffff00,"addMax of yellow over black is yellow: "+Integer.toHexString(rgb(4,4)));
		trap(0,0xa89c,0,w(8));trap(0,0xa862,0,l(30));trap(0,0xa8a2,0,l(r)); // white
		trap(0,0xa862,0,l(69));trap(0,0xa89c,0,w(45));trap(0,0xa8a2,0,l(r));
		check(rgb(4,4)==0xffffff,"addMax of yellow over white stays white (not notPatOr's blue): "+Integer.toHexString(rgb(4,4)));
		trap(0,0xa89c,0,w(47));trap(0,0xa8a2,0,l(r)); // 47 = adMin
		check(rgb(4,4)==0xffff00,"adMin of yellow over white is yellow: "+Integer.toHexString(rgb(4,4)));
		trap(0,0xa89c,0,w(8));trap(0,0xa862,0,l(33));
	}

	/** DrawString in srcCopy on an indexed port paints the clear pixels of the character boxes in the background colour, as the direct
	 *  port path does (Dialoger's "Resource Type " label over its group box's line). */
	static void srcCopyTextClearsItsBoxes() throws Exception {
		gworld(80,30,8);
		trap(0,0xa862,0,l(33));trap(0,0xa8a2,0,l(rect(0,0,30,80))); // all black
		trap(0,0xa889,0,w(0)); // TextMode(srcCopy)
		trap(0,0xa893,0,w(10),w(20)); // MoveTo(10,20)
		trap(0,0xa884,0,l(pstr("    "))); // DrawString of spaces: no ink, only boxes
		int pen=memory.readWord(api.quickDraw().currentPortAddress()+48+2);
		check(pen>14,"the pen moved by the advance: "+pen);
		check(rgb(12,16)==0xffffff,"inside the boxes the background: "+Integer.toHexString(rgb(12,16)));
		check(rgb(5,16)==0,"left of them untouched: "+Integer.toHexString(rgb(5,16)));
		trap(0,0xa889,0,w(1)); // TextMode(srcOr): spaces draw nothing
		trap(0,0xa862,0,l(33));trap(0,0xa8a2,0,l(rect(0,0,30,80)));
		trap(0,0xa893,0,w(10),w(20));trap(0,0xa884,0,l(pstr("    ")));
		check(rgb(12,16)==0,"srcOr spaces leave the black: "+Integer.toHexString(rgb(12,16)));
	}

	/** srcBic text takes the background colour where the glyphs are and leaves the rest of the character boxes alone, on a direct port
	 *  (Java2D path) as on an indexed one (mask path): the System 7.5 Finder writes a selected icon's name white on black that way,
	 *  and the direct path drew it in the foreground colour - a black bar with no name. */
	static void srcBicTextOnDirectPort() throws Exception {
		for(int depth:new int[]{32,8}){
			gworld(80,30,depth);
			trap(0,0xa862,0,l(33));trap(0,0xa8a2,0,l(rect(0,0,30,80))); // ForeColor(black), PaintRect: all black
			trap(0,0xa889,0,w(3)); // TextMode(srcBic)
			trap(0,0xa893,0,w(10),w(20)); // MoveTo(10,20)
			trap(0,0xa884,0,l(pstr("WWWW")));
			int light=0,dark=0;
			for(int v=6;v<24;v++)for(int h=10;h<60;h++){int c=rgb(h,v),grey=((c>>>16&255)+(c>>>8&255)+(c&255))/3;if(grey>=0xc0)light++;else if(grey<0x40)dark++;}
			check(light>20,depth+"-bit port: the glyphs are cleared to the background (white): "+light+" light pixels");
			check(dark>light,depth+"-bit port: the rest of the character boxes stays black: "+dark+" dark, "+light+" light");
			check(rgb(5,16)==0,depth+"-bit port: left of the text untouched: "+Integer.toHexString(rgb(5,16)));
			trap(0,0xa889,0,w(1)); // TextMode(srcOr)
		}
	}

	/** A check box or radio button with an empty title erases only its box: HyperFind lays the static text "default" in the rect of its
	 *  first radio button (empty title), and the erase of the whole rect hid it. */
	static void untitledRadioKeepsItsLabel(){
		for(String title:new String[]{"","Label"}){
			BufferedImage image=new BufferedImage(120,20,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();
			try{
				g.setColor(Color.BLACK);g.fillRect(0,0,120,20); // what lies under the control (the label item)
				java.awt.Font f=new java.awt.Font(java.awt.Font.SANS_SERIF,java.awt.Font.PLAIN,12);g.setFont(f);
				ControlManager68k.drawCheckOrRadio(g,0,0,120,20,title,true,true,false,false,g.getFontMetrics(f),false,Color.WHITE);
			}finally{g.dispose();}
			boolean kept=(image.getRGB(80,10)&0xffffff)==0;
			check(title.isEmpty()==kept,(title.isEmpty()?"no title: the rect beyond the box is left alone":"a title: the rect is erased")+" ("+Integer.toHexString(image.getRGB(80,10))+")");
			check((image.getRGB(2,1)&0xffffff)==0xffffff,"the box's part is erased");
		}
	}

	/** A list with its own LDEF and drawing off: every LSetCell is in (**lHandle).cells and cellArray as the call returns (ResCopy 2.0
	 *  sorts its cells there itself after setting them; the last one, never exported, was lost and a garbage row came in). */
	static void listCellsReachTheGuestCopy() throws Exception {
		Toolbox68k tb=api.application();
		int window=trap(4,0xa913,0,l(0),l(rect(60,60,260,260)),l(pstr("L")),w(0),w(0),l(-1),w(0),l(0));
		int setPort=0;trap(setPort,0xa873,0,l(window));
		// an LDEF that returns at once: MOVEA.L (SP)+,A0; ADDA.W #20,SP; JMP (A0)
		int ldef=api.createHandle(new byte[]{0x20,0x5f,(byte)0xde,(byte)0xfc,0x00,0x14,0x4e,(byte)0xd0});
		tb.listManager.registerDefinition(700,ldef);
		int h=trap(4,0xa9e7,0,l(rect(0,0,160,180)),l(rect(0,0,0,1)),l(0),w(700),l(window),w(0),w(0),w(0),w(0),w(0x44)); // LNew, drawIt false
		check(h!=0,"LNew");
		trap(2,0xa9e7,0,w(3),w(0),l(h),w(0x08)); // LAddRow(3, 0)
		String[] cells={"ICON 26425","STR# 603","XCMD 603"};
		for(int i=0;i<cells.length;i++){int data=memory.allocate(16,2);byte[] b=cells[i].getBytes(StandardCharsets.ISO_8859_1);memory.load(data,b);
			trap(0,0xa9e7,0,l(data),w(b.length),l(i<<16),l(h),w(0x58));} // LSetCell(data, len, (row i, col 0), h)
		int r=memory.readLong(h),cellsHandle=memory.readLong(r+80),data=memory.readLong(cellsHandle);
		StringBuilder guest=new StringBuilder();
		for(int i=0;i<cells.length;i++){int from=memory.readWord(r+86+2*i)&0x7fff,to=memory.readWord(r+86+2*i+2)&0x7fff;
			byte[] b=new byte[Math.max(0,to-from)];for(int k=0;k<b.length;k++)b[k]=(byte)memory.readByte(data+from+k);
			guest.append(new String(b,StandardCharsets.ISO_8859_1)).append('|');}
		check(guest.toString().equals("ICON 26425|STR# 603|XCMD 603|"),"the guest copy holds every cell: "+guest);
		trap(0,0xa9e7,0,l(h),w(0x28)); // LDispose
		trap(0,0xa914,0,l(window));
	}

	/** QuickDraw68k.plainColors: black on white until ForeColor/BackColor change it (the card port's colours, which HyperCard's copy of
	 *  its card goes through: CardColor "r","y" made the card red on yellow on a Mac). */
	static void portColors() throws Exception {
		int world=gworld(16,16,32);QuickDraw68k qd=api.quickDraw();int port=qd.currentPortAddress();
		trap(0,0xa862,0,l(33));trap(0,0xa863,0,l(30));
		check(qd.plainColors(port),"black on white");
		trap(0,0xa862,0,l(205));check(!qd.plainColors(port),"ForeColor(redColor)");
		trap(0,0xa862,0,l(33));trap(0,0xa863,0,l(69));check(!qd.plainColors(port),"BackColor(yellowColor)");
		trap(0,0xa863,0,l(30));check(qd.plainColors(port),"back to black on white");
		setGWorld(world);
	}

	// ------------------------------------------------------------------ helpers

	/** NewDialog(NIL, (100,100,200,300), "", invisible, dBoxProc, front, no close box, 0, a DITL of one user item at (10,10,50,50)). */
	private static int newDialog() throws Exception {
		byte[] ditl={0,0, 0,0,0,0, 0,10,0,10,0,50,0,50, 0,0}; // count-1 = 0; handle; rect; type userItem (0); no data
		int items=api.createHandle(ditl);
		int d=trap(4,0xa97d,0,l(0),l(rect(100,100,200,300)),l(pstr("")),w(0),w(1),l(-1),w(0),l(0),l(items));
		check(d!=0,"NewDialog");return d;
	}
	private static int itemLeft(int d) throws Exception {
		int type=memory.allocate(2,2),handle=memory.allocate(4,2),box=memory.allocate(8,2);
		trap(0,0xa98d,0,l(d),w(1),l(type),l(handle),l(box));return (short)memory.readWord(box+2);
	}
	private static int[] bbox(int rgn) throws Exception {int p=memory.readLong(rgn);return new int[]{(short)memory.readWord(p+2),(short)memory.readWord(p+4),(short)memory.readWord(p+6),(short)memory.readWord(p+8)};}
	private static void vm(OStack stack) throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
	}
	private static int gworld(int width,int height,int depth) throws Exception {
		int out=memory.allocate(4,2);
		int err=(short)trap(2,0xab1d,0,l(out),w(depth),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		check(err==0&&memory.readLong(out)!=0,"NewGWorld "+depth+": "+err);int world=memory.readLong(out);setGWorld(world);return world;
	}
	private static void setGWorld(int world) throws Exception {trap(0,0xab1d,6,l(world),l(0));}
	private static int rgb(int h,int v) throws Exception {return api.quickDraw().currentPortRgb(h,v);}
	private static int rect(int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	private static int pstr(String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int p=memory.allocate(b.length+1,2);memory.writeByte(p,b.length);memory.load(p+1,b);return p;}
	private static int[] l(int v){return new int[]{v,4};}
	private static int[] w(int v){return new int[]{v,2};}
	/** A Pascal-convention trap: {@code args} {value,size} in declaration order, {@code resultSize} bytes of result space (0, 2 or 4). */
	private static int trap(int resultSize,int trap,int d0,int[]... args) throws Exception {
		int total=0;for(int[] a:args)total+=a[1];
		int sp=TOP-1024-total-resultSize,at=sp+total;
		for(int[] a:args){at-=a[1];if(a[1]==2)memory.writeWord(at,a[0]);else memory.writeLong(at,a[0]);}
		if(resultSize>0)memory.writeLong(sp+total,0);
		cpu.a[7]=sp;cpu.d[0]=d0;pc+=2;api.handle(cpu,trap,pc);
		return resultSize==4?memory.readLong(cpu.a[7]):resultSize==2?memory.readWord(cpu.a[7]):0;
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
