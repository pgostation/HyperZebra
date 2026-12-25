import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden821-825 sweep (Nov 3 2026):
 * <ul>
 * <li>A Kaleidoscope scheme's dialog tile fills 16-bit and indexed window buffers too, not only 32-bit ones: filled with the plain
 * colour there, while EraseRect drew the bkPixPat's stripes, 3D Checkers' and 1863's dialogs had striped text boxes on grey.</li>
 * <li>A program's own content colour (SetWinColor with a dctb) replaces the scheme's tile, bkPixPat included: 3D Hearts Deluxe's
 * installer erased its text boxes in stripes over its plain dialog.</li>
 * <li>A dialog's update empties the update region before the items draw, as BeginUpdate does: what the program invalidates while
 * they draw stays for the next update. 3D Hearts Deluxe's installer hides a missing picture item from its draw procedure, widens
 * the description item over it and InvalRects it - the description was never drawn.</li>
 * <li>A nonrelocatable block the program builds itself (24-bit header, the application zone as parent) is a Ptr to
 * GetPtrSize/SetPtrSize, and grows into the zone space after it - also past bkLim, which moves with HeapEnd: the Mac
 * p-System (A View to a Kill) grows its heap that way and stopped at "Heap expansion error".</li>
 * <li>A window larger than any buffer keeps its place and size; its buffer is the part on the screen: 123 with Hickory and Me
 * opens a (-10000,-10000)-(10000,10000) backdrop and draws with SetOrigin(-10000,-10000) - cut to 2048 x 2048 at -10000 it was
 * all off the screen.</li>
 * </ul>
 * Headless: no display needed.
 */
public class App68kGarden821Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden821-test").toFile();
		System.setProperty("user.home",root.getPath());
		String only=args.length>0?args[0]:"";
		if(only.isEmpty()||only.equals("tile"))schemeTileAt16Bits();
		if(only.isEmpty()||only.equals("color"))ownColourDropsTile();
		if(only.isEmpty()||only.equals("update"))invalidatedWhileDrawing();
		if(only.isEmpty()||only.equals("ptr"))programBuiltPointer();
		if(only.isEmpty()||only.equals("backdrop"))backdropWindow();
		System.out.println("App68kGarden821Test passed");
		System.exit(0);
	}

	static final int TOP=0x00fff000;
	static M68kMemory memory;static Mac68kApi api;static M68kCpu cpu;static Toolbox68k tb;
	static void boot(int depth) throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x7400);
		tb=api.application();tb.initializeLowMemory();api.quickDraw().setPreferredScreenDepth(depth);
	}
	/** A 'ppat' of type 0: one-bit rows, alternating black and white lines. */
	static byte[] stripes(){byte[] p=new byte[28];for(int y=0;y<8;y++)p[20+y]=(byte)((y&1)==0?0xff:0);return p;}
	static int window(int[] bounds) throws Exception {return tb.windows.create(0,WindowManager68k.WINDOW_SIZE,bounds,"",false,1,-1,false,0,true);}
	/** The content pixel at local (x, y): the buffer may start above and left of the content (a frame drawn into it). */
	static int pixel(int w,int x,int y) throws Exception {
		int[] px=api.quickDraw().windowPortPixels(w);int map=memory.readLong(memory.readLong(w+2));
		int dy=(short)memory.readWord(w+16)-(short)memory.readWord(map+6),dx=(short)memory.readWord(w+18)-(short)memory.readWord(map+8);
		return memory.readLong(px[0]+(y+dy)*px[1]+(x+dx)*4)&0xffffff;
	}

	static void schemeTileAt16Bits() throws Exception {
		boot(32);
		// a 16-bit buffer: NewGWorld(&gw, 16, rect, NIL, NIL, 0) (window buffers follow the screen, 32-bit when headless)
		int gwVar=memory.allocate(4,2),rect=memory.allocate(8,2);memory.writeWord(rect+4,100);memory.writeWord(rect+6,200);
		cpu.a[7]=TOP-24;memory.writeWord(cpu.a[7]+22,0);memory.writeLong(cpu.a[7]+18,gwVar);memory.writeWord(cpu.a[7]+16,16);memory.writeLong(cpu.a[7]+12,rect);
		memory.writeLong(cpu.a[7]+8,0);memory.writeLong(cpu.a[7]+4,0);memory.writeLong(cpu.a[7],0);cpu.d[0]=0x00160000;api.handle(cpu,0xab1d,0x7400);
		int gw=memory.readLong(gwVar);int[] px=api.quickDraw().windowPortPixels(gw);check(gw!=0&&px[4]==16,"a 16-bit GWorld: "+(px==null?-1:px[4]));
		int[] tile=new int[64];for(int y=0;y<8;y++)for(int x=0;x<8;x++)tile[y*8+x]=(y&1)==0?0xff000000:0xffffffff;
		check(api.quickDraw().fillWindowPortTile(gw,tile,8,8),"the tile fills a 16-bit buffer (no plain-colour fallback)");
		int row0=memory.readWord(px[0]+5*2),row1=memory.readWord(px[0]+px[1]+5*2);
		check(row0==0&&(row1&0x7fff)==0x7fff,"black and white rows: "+Integer.toHexString(row0)+" "+Integer.toHexString(row1));
	}

	static void ownColourDropsTile() throws Exception {
		boot(32);int w=window(new int[]{60,60,160,260});
		int own=memory.readLong(w+32); // the colour port's bkPixPat
		tb.windows.setContentPattern(w,stripes());
		check(memory.readLong(w+32)!=own,"the scheme's tile is the bkPixPat");
		tb.windows.applyWindowColors(w,new byte[]{0,0,0,0,0,0,0,0,0,0,(byte)0xee,(byte)0xee,(byte)0xee,(byte)0xee,(byte)0xee,(byte)0xee});
		check(memory.readLong(w+32)==own,"SetWinColor's content colour gives the port its own bkPixPat back");
		check(pixel(w,5,0)==0xeeeeee&&pixel(w,5,1)==0xeeeeee,"the content is the program's colour: "+Integer.toHexString(pixel(w,5,0)));
		tb.windows.show(w,true);check(pixel(w,7,3)==0xeeeeee&&pixel(w,7,4)==0xeeeeee,"shown: still plain, no tile");
	}

	static void invalidatedWhileDrawing() throws Exception {
		boot(32);
		ByteArrayOutputStream ditl=new ByteArrayOutputStream();ditl.write(new byte[]{0,0}); // one item
		ditl.write(new byte[]{0,0,0,0, 0,10,0,10,0,30,0,100, 8,4});ditl.write("Text".getBytes("US-ASCII"));
		int d=tb.dialogs.fromItems(new int[]{60,60,200,300},1,ditl.toByteArray());
		tb.windows.show(d,true);
		int[] calls={0};
		tb.dialogs.dialogs.get(d).afterItems=()->{calls[0]++;if(calls[0]==1)try{tb.windows.invalidate(d,40,10,60,200);}catch(M68kCpuException e){throw new RuntimeException(e);}};
		tb.windows.invalidate(d,0,0,140,240);tb.events.postUpdate(d);
		tb.events.drawDialogUpdates(x->false);
		check(calls[0]==1,"the update drew the items");
		check(tb.windows.updatePending(d),"the rectangle a draw procedure invalidated is still to be updated");
	}

	static void programBuiltPointer() throws Exception {
		boot(32);
		int zone=memory.allocate(64,4);memory.writeLong(0x2aa,zone);memory.writeLong(0x118,zone);
		int block=(memory.heapEnd()+0x1000)&~3,p=block+8; // above the heap, as the p-System's lies in the stack area
		check(block+0x20000<TOP,"room for the test block above the heap");
		memory.writeLong(0x908,block+0x10000); // CurStackBase: growth up to 24K below it
		memory.writeLong(block,0x40000000|0x1800);memory.writeLong(block+4,zone); // nonrelocatable, physical $1800, parent zone
		int end=block+0x1800;memory.writeLong(zone,end+0x1000);memory.writeLong(end,0x1000);memory.writeLong(0x114,end+0x1000); // a free block after it to bkLim
		cpu.a[0]=p;api.handle(cpu,0xa021,0x7500);check(cpu.d[0]==0x17f8,"GetPtrSize: the header's room: "+Integer.toHexString(cpu.d[0]));
		cpu.a[0]=p;cpu.d[0]=0x540;api.handle(cpu,0xa020,0x7502);check(cpu.d[0]==0,"SetPtrSize shrinks it: "+cpu.d[0]);
		cpu.a[0]=p;api.handle(cpu,0xa021,0x7504);check(cpu.d[0]==0x540,"GetPtrSize after: "+Integer.toHexString(cpu.d[0]));
		cpu.a[0]=p;cpu.d[0]=0x2000;api.handle(cpu,0xa020,0x7506);check(cpu.d[0]==0,"SetPtrSize grows it into the free block after it: "+cpu.d[0]);
		int newEnd=block+8+0x2000;
		check((memory.readLong(block)&0xffffff)==0x2008,"its header has the new physical size: "+Integer.toHexString(memory.readLong(block)));
		check(memory.readLong(newEnd)==end+0x1000-newEnd,"the rest stays a free block: "+Integer.toHexString(memory.readLong(newEnd)));
		cpu.a[0]=p;cpu.d[0]=0x3000;api.handle(cpu,0xa020,0x7508);check(cpu.d[0]==0,"past bkLim: the zone grows: "+cpu.d[0]);
		int last=block+8+0x3000;
		check(memory.readLong(zone)==last&&memory.readLong(0x114)==last&&memory.readLong(last)==12,"bkLim and HeapEnd move behind it, with the 12-byte trailer");
		cpu.a[0]=p;cpu.d[0]=0x20000;api.handle(cpu,0xa020,0x750a);check(cpu.d[0]==-108,"not into the stack: memFullErr: "+cpu.d[0]);
		cpu.a[0]=p;api.handle(cpu,0xa01f,0x750c);check(cpu.d[0]==0,"DisposePtr forgets it");
	}

	static void backdropWindow() throws Exception {
		boot(32);int w=window(new int[]{-10000,-10000,10000,10000});
		int[] screen=api.quickDraw().screenBounds();
		check(memory.readWord(w+16+4)==20000&&memory.readWord(w+16+6)==20000,"portRect keeps the window's size: "+memory.readWord(w+16+4)+"x"+memory.readWord(w+16+6));
		int[] px=api.quickDraw().windowPortPixels(w);
		check(px[2]==screen[3]-screen[1]&&px[3]==screen[2]-screen[0],"the buffer is the part on the screen: "+px[2]+"x"+px[3]);
		int map=memory.readLong(memory.readLong(w+2));
		check((short)memory.readWord(map+6)==10000+screen[0]&&(short)memory.readWord(map+8)==10000+screen[1],"at local "+(10000+screen[0])+","+(10000+screen[1])+" (the screen's top left): "+(short)memory.readWord(map+6)+","+(short)memory.readWord(map+8));
		WindowManager68k.Window win=tb.windows.window(w);check(win.left==-10000&&win.top==-10000,"the window stays where the program put it");
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("  ok  "+what);}
}
