import java.io.File;

/**
 * Files dragged from the host's Finder or Explorer onto a program's window arrive as a Drag Manager drag from the Finder
 * (DragThing's docks take application icons this way): the program installs a tracking and a receive handler on its window;
 * the host drag's moves send the tracking messages (enter handler/window, in window, leave window/handler) and the drop calls
 * the receive handler, which reads the item's 'hfs ' flavor (HFSFlavor: type, creator, fdFlags, FSSpec). A drop where no
 * window takes drags opens the file instead (an Open Documents high-level event, as before). Run with a display.
 */
public class App68kHostDropTest {
	static byte[] code0(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.l(40).l(1024).l(8).l(32);            // above A5, below A5 (room for the 80-byte flavor buffer), JT size, JT offset
		a.w(0x0000,0x3f3c,0x0001,0xa9f0);
		return a.assemble();
	}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70,0x42ad,0xfe6c,0x42ad,0xfd9c,0x426d,0xfe56,0x426d,0xfda0); // receives -400, tracking bits -404, high-level events -612, GetFlavorData result -426, item count -608
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(documentProc)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		// InstallTrackingHandler(tracking, window, 0); InstallReceiveHandler(receive, window, 0)
		a.w(0x558f);a.peaPc("tracking");a.w(0x2f2d,0xff5c,0x42a7,0x7001,0xabed,0x548f);
		a.w(0x558f);a.peaPc("receive");a.w(0x2f2d,0xff5c,0x42a7,0x7002,0xabed,0x548f);
		a.w(0x3b7c,0x0001,0xfe5e);                                 // ready
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent, &event, 10, NIL)
		a.w(0x0c6d,0x0017,0xff60);a.branch(0x66,"loop");            // a high-level event (the Open Documents of a drop nobody took): count it
		a.w(0x52ad,0xfd9c);
		a.branch(0x60,"loop");
		// pascal OSErr tracking(message, window, refCon, drag): -404(A5) |= 1 << message
		a.label("tracking");
		a.w(0x302f,0x0010,0x7201,0xe1a9,0x83ad,0xfe6c,0x426f,0x0012);
		a.w(0x205f,0x4fef,0x000e,0x4ed0);
		// pascal OSErr receive(window, refCon, drag): GetFlavorData(drag, 1, 'hfs ', -600(A5), &size, 0); CountDragItems(drag, -608(A5)); count
		a.label("receive");
		a.w(0x2b7c,0x0000,0x0050,0xfda4);                          // size (-604) = 80
		a.w(0x558f,0x2f2f,0x0006,0x2f3c,0x0000,0x0001,0x2f3c,0x6866,0x7320,0x486d,0xfda8,0x486d,0xfda4,0x42a7,0x7014,0xabed,0x3b5f,0xfe56);
		a.w(0x558f,0x2f2f,0x0006,0x486d,0xfda0,0x700e,0xabed,0x548f);
		a.w(0x52ad,0xfe70,0x426f,0x0010);
		a.w(0x205f,0x4fef,0x000c,0x4ed0);
		a.label("bounds");a.w(80,80,300,400);
		a.label("title");a.pstr("Drop");
		return a.assemble();
	}

	static int u4(MacApp68k p,int at) throws M68kCpuException {return p.memory.readLong(at);}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"HostDropApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0x42,0,4,0,0,0,4,0,0}));
		rf.write();
		File dropped=new File(dir,"Dropped File");
		java.nio.file.Files.write(dropped.toPath(),"hello".getBytes("US-ASCII"));
		FinderInfo68k.write(dropped,new byte[]{'T','E','X','T','t','t','x','t',0,0,0,0,0,0,0,0});

		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(300);
		int x=w.left+100,y=w.top+100,a5=process.a5;
		java.util.List<File> files=java.util.Collections.singletonList(dropped);
		VmHostListener l=MacAppHost.of(process).listener();
		// the drag enters with its files not known yet (macOS without the pasteboard helper, Windows), moves, then drops
		l.postExternalDrag(DragManager68k.EXTERNAL_MOVE,x,y,null,0x80);Thread.sleep(150);
		l.postExternalDrag(DragManager68k.EXTERNAL_MOVE,x+10,y+5,null,0x80);Thread.sleep(150);
		l.postExternalDrag(DragManager68k.EXTERNAL_DROP,x+20,y+10,files,0x80);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&u4(process,a5-400)!=1)Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		int bits=u4(process,a5-404),received=u4(process,a5-400),dataResult=(short)process.memory.readWord(a5-426),size=u4(process,a5-604),count=process.memory.readWord(a5-608);
		int buf=a5-600,type=u4(process,buf),creator=u4(process,buf+4);
		int nameLength=process.memory.readByte(buf+16);byte[] nb=new byte[nameLength];for(int i=0;i<nameLength;i++)nb[i]=(byte)process.memory.readByte(buf+17+i);String name=new String(nb,"MacRoman");
		System.out.println("tracking bits="+Integer.toBinaryString(bits)+" receives="+received+" items="+count+" GetFlavorData="+dataResult+" size="+size+" type="+ResourceFile68k.typeName(type)+" creator="+ResourceFile68k.typeName(creator)+" name="+name);
		if((bits&0x3e)!=0x3e)throw new AssertionError("the tracking handler did not see enter/in/leave messages: "+Integer.toBinaryString(bits));
		if(received!=1)throw new AssertionError("the receive handler ran "+received+" times");
		if(count!=1)throw new AssertionError("the drag has "+count+" items");
		if(dataResult!=0||size!=80)throw new AssertionError("no 'hfs ' flavor: GetFlavorData "+dataResult+", "+size+" bytes");
		if(type!=ResourceFile68k.fourcc("TEXT")||creator!=ResourceFile68k.fourcc("ttxt"))throw new AssertionError("wrong type/creator in the HFSFlavor");
		if(!name.equals("Dropped File"))throw new AssertionError("the FSSpec names "+name);
		File spec=process.toolbox.files.fileForSpec(buf+10);
		if(spec==null||!spec.getCanonicalFile().equals(dropped.getCanonicalFile()))throw new AssertionError("the FSSpec is "+spec);
		// a drop where no window takes drags (the menu bar) opens the file as a document
		l.postExternalDrag(DragManager68k.EXTERNAL_DROP,2,2,files,0x80);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&u4(process,a5-612)<1)Thread.sleep(50);
		if(u4(process,a5-612)<1)throw new AssertionError("a drop nobody took did not become an Open Documents event");
		if(u4(process,a5-400)!=1)throw new AssertionError("the receive handler ran for a drop outside its window");
		System.out.println("68K host drop test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
