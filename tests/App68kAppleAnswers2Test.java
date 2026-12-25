import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Map;

/**
 * More answers measured with tools/vmtest on System 7.5.3 and Mac OS 9.0 (Dec 24 2026), each one a program that failed without it:
 * <ul>
 * <li>an outline that is not closed when CloseRgn comes (Haunted University, Sail Away: the program ended);</li>
 * <li>a synchronous File Manager call leaves ioCompletion NIL (StuffIt's self-extracting archives) and the whole of D0 (MacDraw 0.9);</li>
 * <li>an icon suite without the wanted icon: noErr and a NIL handle (Icon Machine 2); DisposeIconSuite leaves resources loaded (Checkers);</li>
 * <li>Color2Index gives an entry's place in the table, whatever its value field (Seahaven Towers);</li>
 * <li>EndUpdate puts back the visRgn after an update of the whole window as well (Gunshy);</li>
 * <li>the default control colours have fifteen parts (Fin Pac); TextEdit draws in the record's inPort (Excel 2.2);</li>
 * <li>FSAVE writes an idle frame once the FPU was used (pro Fit).</li>
 * </ul>
 * And two of HyperZebra's own: a menu definition that draws in a screen port it remembers (BBEdit 2.1.3, Square Wars PLUS), and the
 * colour matching of palettes that are gone (Europe! ran out of memory). Run headless.
 */
public class App68kAppleAnswers2Test {
	static final int TOP=0x00fff000;
	private static M68kMemory memory;private static M68kCpu cpu;private static Mac68kApi api;private static Toolbox68k tb;private static int pc=0x4600;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-answers2").toFile();
		try{
			outlines();
			OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");
			memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);tb=api.application();
			int port=memory.allocate(4,2);push(0,port);trap(0xa874); // GetPort: the Toolbox gets its CPU
			fileCalls();iconSuites();controlColours();textEditPort();colourIndexes();updates();menuPort();fpuFrames();paletteMatching();
		}catch(Throwable t){t.printStackTrace();System.exit(1);}
		finally{deleteTree(dir);}
		System.out.println("App68kAppleAnswers2Test passed");System.exit(0);
	}

	private static void outlines(){
		outline("one upright edge","",5,5,5,20);
		outline("two sides of a square","",5,5,20,5, 20,5,20,20);
		outline("three sides","5-20: 5 20",5,5,20,5, 20,5,20,20, 20,20,5,20);
		outline("nearly closed","5-20: 5 20",5,5,20,5, 20,5,20,20, 20,20,5,20, 5,20,5,9);
		outline("a flat line","",5,5,20,5);
		outline("two edges apart","",5,5,5,12, 15,8,15,20);
		outline("a slanted edge","5-6: 5 6|6-7: 5 7|7-8: 5 8|8-9: 5 9|9-10: 5 10|10-11: 5 11",5,5,12,12);
		outline("a flat and a slanted side","5-6: 5 20|6-7: 5 19|7-8: 5 18|8-9: 5 17|9-10: 5 16|10-11: 5 15|11-12: 5 14|12-13: 5 13",5,5,20,5, 20,5,12,14);
		outline("a square and an edge","5-15: 5 20|20-21: 10 11|21-22: 10 12|22-23: 10 13|23-24: 10 14",5,5,20,5, 20,5,20,15, 20,15,5,15, 5,15,5,9, 10,20,15,25);
	}
	private static void outline(String what,String want,int... at){
		java.util.List<int[]> lines=new java.util.ArrayList<int[]>();for(int i=0;i<at.length;i+=4)lines.add(new int[]{at[i],at[i+1],at[i+2],at[i+3]});
		StringBuilder got=new StringBuilder();
		for(QdRegion.Band b:QdShapes.outline(lines).region().bands){if(got.length()>0)got.append('|');got.append(b.top).append('-').append(b.bottom).append(':');for(int x:b.xs)got.append(' ').append(x);}
		same(want,got.toString(),what);
	}

	private static void fileCalls() throws Exception {
		int pb=memory.allocate(128,2);memory.fill(pb,128,0);memory.writeLong(pb+12,0x00123456);memory.writeWord(pb+24,2+94*3);
		cpu.a[0]=pb;cpu.d[0]=0x12345678;trap(0xa011); // GetEOF of no open file
		same(-38,cpu.d[0],"the error fills D0");same(0,memory.readLong(pb+12),"ioCompletion after a synchronous call");
		memory.writeLong(pb+12,0x00123456);memory.writeWord(pb+22,0);memory.writeLong(pb+18,0);cpu.a[0]=pb;cpu.d[0]=0x12345678;trap(0xa007); // GetVolInfo
		same(0,cpu.d[0],"no error");same(0,memory.readLong(pb+12),"ioCompletion after GetVolInfo");
	}

	private static final int ICN=ResourceFile68k.fourcc("ICN#"),ICL8=ResourceFile68k.fourcc("icl8");
	private static void iconSuites() throws Exception {
		int suite=memory.allocate(4,2),icon=memory.allocate(4,2);
		push(2,suite);same(0,icons(0x0207),"NewIconSuite");
		int loose=api.createHandle(new byte[256]);
		push(2,loose,memory.readLong(suite),ICN);same(0,icons(0x0608),"AddIconToSuite");
		push(2,icon,memory.readLong(suite),ICN);same(0,icons(0x0609),"GetIconFromSuite");same(loose,memory.readLong(icon),"the icon");
		memory.writeLong(icon,0x1234);push(2,icon,memory.readLong(suite),ICL8);same(0,icons(0x0609),"an icon the suite lacks is no error");same(0,memory.readLong(icon),"but a NIL handle");
		push(2,icon,memory.readLong(suite),ResourceFile68k.fourcc("zzzz"));same(-50,icons(0x0609),"a type that is no icon");
		ResourceFile68k.Resource r=new ResourceFile68k.Resource(ICN,128,null,0,new byte[256]);
		int held=tb.resources.handleFor(r);check(tb.resources.isResourceHandle(held),"a resource's Handle");
		push(2,held,memory.readLong(suite),ICN);icons(0x0608);
		push(2,memory.readLong(suite),Short.valueOf((short)0x0100));same(0,icons(0x0302),"DisposeIconSuite(suite, true)");
		check(tb.resources.isResourceHandle(held)&&memory.readLong(held)!=0,"the resource stays loaded");
	}
	private static int icons(int selector) throws Exception {cpu.d[0]=selector;trap(0xabc9);return (short)memory.readWord(cpu.a[7]);}

	private static void controlColours() throws Exception {
		int out=memory.allocate(4,2);push(2,0,out);trap(0xaa44); // GetAuxiliaryControlRecord
		int table=memory.readLong(memory.readLong(memory.readLong(memory.readLong(out))+8));
		same(14,memory.readWord(table+6),"ctSize");
		int[][] want={{4,0x5555,0x5555,0x5555},{5,0xffff,0xffff,0xffff},{13,0xcccc,0xcccc,0xffff},{14,0x3333,0x3333,0x6666}};
		for(int[] w:want)for(int i=0;i<4;i++)same(w[i],memory.readWord(table+8+8*w[0]+2*i),"part "+w[0]+", word "+i);
	}

	/** A 32 x 32 one-bit port of its own; {port, bits}. */
	private static int[] port() throws Exception {
		int port=memory.allocate(108,4),bits=memory.allocate(128,4),map=memory.allocate(14,2);
		push(0,port);trap(0xa86f);memory.fill(bits,128,0); // OpenPort
		memory.writeLong(map,bits);memory.writeWord(map+4,4);rect(map+6,0,0,32,32);push(0,map);trap(0xa875); // SetPortBits
		rect(port+16,0,0,32,32);push(0,memory.readLong(port+24),port+16);trap(0xa8df); // RectRgn(visRgn, portRect)
		return new int[]{port,bits};
	}
	private static int black(int bits) throws Exception {int n=0;for(byte b:memory.readBytes(bits,128))n+=Integer.bitCount(b&255);return n;}
	private static void textEditPort() throws Exception {
		int[] own=port(),other=port();int r=memory.allocate(8,2),text=memory.allocate(8,2);rect(r,0,0,32,32);memory.load(text,"HHH\rHHH".getBytes("US-ASCII"));
		push(0,own[0]);trap(0xa873);push(4,r,r);trap(0xa9d2);int te=memory.readLong(cpu.a[7]); // SetPort, TENew
		push(0,text,7,te);trap(0xa9cf);push(0,other[0]);trap(0xa873);int sets=api.quickDraw().portSets; // TESetText, SetPort
		push(0,r,te);trap(0xa9d3); // TEUpdate
		check(black(own[1])>20,"TEUpdate draws in the record's port: "+black(own[1]));same(0,black(other[1]),"not in the current one");
		memory.fill(own[1],128,0);push(0,te);trap(0xa9d8);push(0,0,3,te);trap(0xa9d1); // TEActivate, TESetSelect
		check(black(own[1])>20,"TESetSelect too");same(0,black(other[1]),"the current port after it");
		push(0,Short.valueOf((short)'H'),te);trap(0xa9dc);same(0,black(other[1]),"and after TEKey");
		same(other[0],api.currentQuickDrawPort(),"the current port is kept");same(sets,api.quickDraw().portSets,"and that is no SetPort of the program's");
	}

	private static void colourIndexes() throws Exception {
		int world=memory.allocate(4,2),r=memory.allocate(8,2),rgb=memory.allocate(6,2);rect(r,0,0,16,16);
		push(2,world,Short.valueOf((short)8),r,0,0,0);cpu.d[0]=0x00160000;trap(0xab1d);same(0,(short)memory.readWord(cpu.a[7]),"NewGWorld"); // QDExtensions
		push(4,memory.readLong(world));cpu.d[0]=0x00040012;trap(0xab1d);int device=memory.readLong(cpu.a[7]); // GetGWorldDevice
		push(0,memory.readLong(world),device);cpu.d[0]=0x00080006;trap(0xab1d); // SetGWorld
		int table=memory.readLong(memory.readLong(memory.readLong(memory.readLong(memory.readLong(device)+22))+42));
		for(int pass=0;pass<4;pass++){
			memory.writeWord(table+4,(pass&2)!=0?0x8000:0);memory.writeLong(table,0x4321+pass);
			for(int i=0;i<256;i++){int e=table+8+8*i;memory.writeWord(e,(pass&1)!=0?255-i:0);memory.writeWord(e+2,i*257);memory.writeWord(e+4,(255-i)*257);memory.writeWord(e+6,0);}
			memory.writeWord(rgb,0x2020);memory.writeWord(rgb+2,0xdfdf);memory.writeWord(rgb+4,0);
			push(4,rgb);trap(0xaa33);same(32,memory.readLong(cpu.a[7]),"Color2Index, pass "+pass);
			memory.fill(rgb,6,0);push(0,32,rgb);trap(0xaa34);same(0x2020,memory.readWord(rgb),"Index2Color, pass "+pass);
		}
	}

	private static void updates() throws Exception {
		int r=memory.allocate(8,2),title=memory.allocate(2,2);memory.writeWord(title,0);rect(r,60,80,160,280);
		push(4,0,r,title,Short.valueOf((short)0x0100),Short.valueOf((short)0),-1,Short.valueOf((short)0),0);trap(0xa913);int w=memory.readLong(cpu.a[7]); // NewWindow
		push(0,w);trap(0xa873);int vis=memory.readLong(w+24);
		push(0,w);trap(0xa922);push(0,w);trap(0xa923); // BeginUpdate, EndUpdate: nothing left to update
		String before=region(vis);
		push(0,w+16);trap(0xa928);push(0,w);trap(0xa922);same(before,region(vis),"visRgn while the whole window is updated"); // InvalRect(portRect)
		rect(r,1,2,3,4);push(0,vis,r);trap(0xa8df);push(0,w);trap(0xa923); // the program's own visRgn, EndUpdate
		same(before,region(vis),"visRgn after EndUpdate");
		push(0,w);trap(0xa914);
	}
	private static String region(int h) throws Exception {int p=memory.readLong(h);StringBuilder b=new StringBuilder();for(int i=2;i<10;i+=2)b.append((short)memory.readWord(p+i)).append(' ');return b.toString();}

	/** An MDEF that makes the port at $A78 current before it draws: the Window Manager port it asked for once, or its own. */
	private static void menuPort() throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x302f,0x0014,0x4a40);a.branch(0x66,"done");             // MOVE.W message(SP),D0; TST.W D0: mDrawMsg?
		a.w(0x2f38,0x0a78,0xa873,0x2f2f,0x000c,0xa8a2);              // SetPort($A78); PaintRect(menuRect)
		a.label("done");a.w(0x205f,0x4fef,0x0012,0x4ed0);
		int title=memory.allocate(2,2);memory.load(title,new byte[]{1,'P'});
		push(4,Short.valueOf((short)234),title);trap(0xa931);int menu=memory.readLong(cpu.a[7]);
		int record=memory.readLong(menu);memory.writeWord(record+2,40);memory.writeWord(record+4,30);memory.writeLong(record+6,api.createHandle(a.assemble()));
		int mine=memory.allocate(108,4);push(0,mine);trap(0xa86f); // OpenPort: on the screen
		int current=api.currentQuickDrawPort();
		Method render=MenuManager68k.class.getDeclaredMethod("renderCustom",int.class,int.class);render.setAccessible(true);
		for(int port:new int[]{memory.readLong(0x9de),memory.readLong(0xd2c),mine}){
			memory.writeLong(0xa78,port);MenuManager68k.PictureMenu picture=(MenuManager68k.PictureMenu)render.invoke(tb.menus,menu,1);
			BufferedImage image=picture==null?null:picture.image;
			check(image!=null&&image.getWidth()==40&&(image.getRGB(20,15)&0xffffff)==0,"drawn through the port "+(port==mine?"of the menu definition's own":"of the Window Manager"));
			same(current,api.currentQuickDrawPort(),"the port after the menu was drawn");
		}
		push(0,memory.readLong(0x9de));trap(0xa873);same(memory.readLong(0x9de),api.currentQuickDrawPort(),"otherwise SetPort is what it says");
	}

	private static void fpuFrames() throws Exception {
		int code=memory.allocate(32,2),frame=memory.allocate(128,4);
		short[] program={(short)0xf358,(short)0xf311,0x7005,(short)0xf200,0x4000,(short)0xf312,0x204a,(short)0xf358,0x4e75};
		// FRESTORE (A0)+; FSAVE (A1); MOVEQ #5,D0; FMOVE.L D0,FP0; FSAVE (A2); MOVEA.L A2,A0; FRESTORE (A0)+; RTS
		for(int i=0;i<program.length;i++)memory.writeWord(code+2*i,program[i]);
		memory.fill(frame,128,0x77);memory.writeLong(frame,0);
		cpu.a[0]=frame;cpu.a[1]=frame+8;cpu.a[2]=frame+16;cpu.a[7]=TOP;cpu.call(code);
		same(0,memory.readLong(frame+8),"a null frame before the first instruction");same(0x77777777,memory.readLong(frame+12),"of four bytes");
		same(0x1f380000,memory.readLong(frame+16),"the 68882's idle frame after it");same(0x70000000,memory.readLong(frame+16+56),"its last long");
		same(0x77777777,memory.readLong(frame+16+60),"60 bytes in all");same(frame+16+60,cpu.a[0],"FRESTORE takes them all");
	}

	/** The matching made for a palette goes when the palette does; it held the palette itself, so none ever went. */
	private static void paletteMatching() throws Exception {
		Method matchFor=QuickDraw68k.class.getDeclaredMethod("matchFor",int[].class);matchFor.setAccessible(true);
		java.lang.reflect.Field field=QuickDraw68k.class.getDeclaredField("colorMatches");field.setAccessible(true);
		for(int i=0;i<500;i++){int[] palette=new int[256];for(int k=0;k<256;k++)palette[k]=k*0x10101+i;matchFor.invoke(api.quickDraw(),(Object)palette);}
		Map<?,?> kept=(Map<?,?>)field.get(api.quickDraw());long end=System.currentTimeMillis()+20000;
		while(kept.size()>100&&System.currentTimeMillis()<end){System.gc();Thread.sleep(50);}
		check(kept.size()<=100,kept.size()+" of 500 palettes are kept");
	}

	private static void rect(int at,int top,int left,int bottom,int right) throws Exception {memory.writeWord(at,top);memory.writeWord(at+2,left);memory.writeWord(at+4,bottom);memory.writeWord(at+6,right);}
	/** The arguments as Pascal pushes them (the first one deepest), with room for the result below them. */
	private static void push(int resultBytes,Object... arguments) throws Exception {
		int at=TOP-resultBytes;if(resultBytes>0)memory.fill(at,resultBytes,0);
		for(Object o:arguments){if(o instanceof Short){at-=2;memory.writeWord(at,(Short)o);}else{at-=4;memory.writeLong(at,(Integer)o);}}
		cpu.a[7]=at;
	}
	private static void trap(int trap) throws Exception {check(api.handle(cpu,trap,pc+=2),"trap $"+Integer.toHexString(trap));}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
	private static void same(int want,int got,String what){if(want!=got)throw new AssertionError(what+": "+got+" ($"+Integer.toHexString(got)+") instead of "+want+" ($"+Integer.toHexString(want)+")");}
	private static void same(String want,String got,String what){if(!want.equals(got))throw new AssertionError(what+": \""+got+"\" instead of \""+want+"\"");}
	private static void deleteTree(File f){File[] list=f.listFiles();if(list!=null)for(File c:list)deleteTree(c);f.delete();}
}
