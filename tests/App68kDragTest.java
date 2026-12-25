import java.io.File;

/**
 * Drag Manager: the program installs a tracking and a receive handler on its window; a mouse-down in the content makes
 * a drag with a TEXT flavor and TrackDrag follows the emulated pointer. The tracking handler records the messages it
 * gets (enter handler/window, in window, leave window/handler), the receive handler fetches the flavor data and counts.
 * The test presses in the window, moves, releases in the window, and checks what the handlers saw - also that the item
 * bounds set before TrackDrag moved with the drag (GetDragItemBounds in the receive handler: REALbasic places a control
 * dropped from its palette there). Run with a display.
 */
public class App68kDragTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xfe70,0x42ad,0xfe6c,0x426d,0xfe50,0x426d,0xfe56); // receive count -400, tracking bits -404, TrackDrag result -432, GetFlavorData result -426
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow(documentProc)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);
		// InstallTrackingHandler(tracking, window, 0); InstallReceiveHandler(receive, window, 0)
		a.w(0x558f);a.peaPc("tracking");a.w(0x2f2d,0xff5c,0x42a7,0x7001,0xabed,0x548f);
		a.w(0x558f);a.peaPc("receive");a.w(0x2f2d,0xff5c,0x42a7,0x7002,0xabed,0x548f);
		a.w(0x598f,0xa8d8,0x2b5f,0xfe4c);                          // NewRgn -> -436(A5)
		a.w(0x2f2d,0xfe4c);a.peaPc("drect");a.w(0xa8df);            // RectRgn(rgn, drect)
		a.w(0x3b7c,0x0001,0xfe5e);                                 // ready
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f);
		a.w(0x0c6d,0x0001,0xff60);a.branch(0x66,"loop");            // only mouse-down events start a drag
		a.w(0x558f,0x486d,0xfe52,0x7005,0xabed,0x548f);              // NewDrag(&-430(A5))
		a.w(0x558f,0x2f2d,0xfe52,0x2f3c,0x0000,0x0001,0x2f3c,0x5445,0x5854);a.peaPc("text");a.w(0x2f3c,0x0000,0x0005,0x42a7,0x7007,0xabed,0x548f); // AddDragItemFlavor(drag, 1, 'TEXT', text, 5, 0)
		a.w(0x558f,0x2f2d,0xfe52,0x2f3c,0x0000,0x0001);a.peaPc("itembounds");a.w(0x7016,0xabed,0x548f); // SetDragItemBounds(drag, 1, itembounds)
		a.w(0x558f,0x2f2d,0xfe52,0x486d,0xff60,0x2f2d,0xfe4c,0x700d,0xabed,0x3b5f,0xfe50); // TrackDrag(drag, &event, rgn) -> -432(A5)
		a.w(0x558f,0x2f2d,0xfe52,0x7006,0xabed,0x548f);              // DisposeDrag
		a.w(0x3b7c,0x0002,0xfe5e);                                 // done
		a.branch(0x60,"loop");
		// pascal OSErr tracking(message, window, refCon, drag): -404(A5) |= 1 << message
		a.label("tracking");
		a.w(0x302f,0x0010,0x7201,0xe1a9,0x83ad,0xfe6c,0x426f,0x0012);
		a.w(0x205f,0x4fef,0x000e,0x4ed0);
		// pascal OSErr receive(window, refCon, drag): GetFlavorData(drag, 1, 'TEXT', -420(A5), &size, 0); count
		a.label("receive");
		a.w(0x2b7c,0x0000,0x0008,0xfe3c);                          // size (-452) = 8
		a.w(0x558f,0x2f2f,0x0006,0x2f3c,0x0000,0x0001,0x2f3c,0x5445,0x5854,0x486d,0xfe40,0x486d,0xfe3c,0x42a7,0x7014,0xabed,0x3b5f,0xfe56);
		a.w(0x558f,0x2f2f,0x0006,0x2f3c,0x0000,0x0001,0x486d,0xfe34,0x7015,0xabed,0x548f); // GetDragItemBounds(drag, 1, -460(A5))
		a.w(0x52ad,0xfe70,0x426f,0x0010);
		a.w(0x205f,0x4fef,0x000c,0x4ed0);
		a.label("bounds");a.w(80,80,300,400);
		a.label("title");a.pstr("Drag");
		a.label("drect");a.w(10,10,50,50);
		a.label("itembounds");a.w(100,200,120,240);
		a.label("text");a.bytes("hello!".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"DragApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(500);
		int x=w.left+100,y=w.top+100;
		MacAppHost.of(process).simulateMouse(x,y,true);Thread.sleep(400);
		MacAppHost.of(process).simulateMouse(x+40,y+30,true);Thread.sleep(400);
		MacAppHost.of(process).simulateMouse(x+80,y+60,true);Thread.sleep(400);
		MacAppHost.of(process).simulateMouse(x+80,y+60,false);
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&process.memory.readWord(process.a5-418)!=2)Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		int bits=process.memory.readLong(process.a5-404),received=process.memory.readLong(process.a5-400),result=(short)process.memory.readWord(process.a5-432),dataResult=(short)process.memory.readWord(process.a5-426);
		byte[] bytes=new byte[5];for(int i=0;i<5;i++)bytes[i]=(byte)process.memory.readByte(process.a5-448+i);String data=new String(bytes,"US-ASCII");
		int size=process.memory.readLong(process.a5-452);
		System.out.println("tracking messages bits="+Integer.toBinaryString(bits)+" receives="+received+" TrackDrag="+result+" GetFlavorData="+dataResult+" size="+size+" data="+data);
		if((bits&0x3e)!=0x3e)throw new AssertionError("the tracking handler did not see enter/in/leave messages: "+Integer.toBinaryString(bits));
		if(received!=1)throw new AssertionError("the receive handler ran "+received+" times");
		if(result!=0)throw new AssertionError("TrackDrag did not report an accepted drop: "+result);
		if(dataResult!=0||size!=5||!data.equals("hello"))throw new AssertionError("the receiver did not get the flavor data: "+data);
		int[] b=new int[4];for(int i=0;i<4;i++)b[i]=(short)process.memory.readWord(process.a5-460+2*i);
		System.out.println("item bounds at the drop "+java.util.Arrays.toString(b));
		if(b[0]!=160||b[1]!=280||b[2]!=180||b[3]!=320)throw new AssertionError("the item bounds did not move with the drag (80,60): "+java.util.Arrays.toString(b));
		System.out.println("68K drag test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
