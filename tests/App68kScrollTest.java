import java.io.File;

/**
 * A window with a vertical scroll bar whose action procedure counts arrow clicks and whose event loop counts thumb
 * results from TrackControl. Checks that the mouse wheel becomes arrow clicks (the action procedure runs once per
 * step) and that a thumb drag scrolls live: the program gets inThumb results while the button is still down.
 */
public class App68kScrollTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// NewWindow(nil, &rect, "Scroll", true, 0, -1, false, 0) -> -160(A5); SetPort
		a.w(0x42a7,0x42a7);a.peaPc("rect");a.peaPc("title");a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913,0x2b5f,0xff60);
		a.w(0x2f2d,0xff60,0xa873);
		// NewControl(window, &ctlRect, "", true, 0, 0, 10, scrollBarProc, 0) -> -164(A5)
		a.w(0x42a7,0x2f2d,0xff60);a.peaPc("ctlrect");a.peaPc("empty");a.w(0x3f3c,0x0100,0x4267,0x4267,0x3f3c,0x000a,0x3f3c,0x0010,0x42a7,0xa954,0x2b5f,0xff5c);
		a.label("loop");
		// WaitNextEvent(everyEvent, &event(-180(A5)), 1, nil)
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff4c,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x301f);a.branch(0x67,"loop");
		a.w(0x302d,0xff4c,0x0c40,0x0001);a.branch(0x66,"loop");            // mouseDown only
		a.w(0x486d,0xff56,0xa871);                                        // GlobalToLocal(&where)
		a.w(0x4267,0x2f2d,0xff56,0x2f2d,0xff60,0x486d,0xff42,0xa96c,0x301f);a.branch(0x67,"loop"); // FindControl(where, window, &found(-190(A5)))
		a.w(0x4267,0x2f2d,0xff5c,0x2f2d,0xff56);a.peaPc("action");a.w(0xa968,0x301f); // TrackControl(ctl, where, action)
		a.w(0x0c40,0x0081);a.branch(0x66,"loop");                         // inThumb?
		a.w(0x526d,0xff38);                                               // thumb count -200(A5)
		a.w(0x4267,0x2f2d,0xff5c,0xa960,0x3b5f,0xff36);                   // value -202(A5) = GetCtlValue(ctl)
		a.branch(0x60,"loop");
		a.label("action");                                                // pascal action(ctl, part)
		a.w(0x4e56,0x0000,0x302e,0x0008,0x0c40,0x0015);a.branch(0x66,"notDown");a.w(0x526d,0xff34); // inDownButton -> -204(A5)
		a.label("notDown");a.w(0x0c40,0x0014);a.branch(0x66,"notUp");a.w(0x526d,0xff32);         // inUpButton -> -206(A5)
		a.label("notUp");a.w(0x4e5e,0x205f,0x5c4f,0x4ed0);
		a.label("rect");a.w(60,60,260,300);
		a.label("ctlrect");a.w(0,224,200,240);
		a.label("title");a.pstr("Scroll");
		a.label("empty");a.pstr("");
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();return file;
	}

	static int global(MacApp68k p,int offset) throws Exception {int a5=p.toolbox.memory.readLong(0x904);return (short)p.toolbox.memory.readWord(a5+offset);}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=build(new File(dir,"ScrollApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window w=p.toolbox.windows.order.get(0);
		// the wheel: two steps down, one up, each an arrow click for the action procedure
		p.toolbox.events.postWheel(w.left+100,w.top+100,2,false);Thread.sleep(800);
		p.toolbox.events.postWheel(w.left+100,w.top+100,-1,false);Thread.sleep(800);
		int down=global(p,-204),up=global(p,-206);
		if(down!=2||up!=1)throw new AssertionError("wheel clicks: down="+down+" up="+up);
		// the thumb (value 0: 16..72 of the 200-pixel bar): press, move twice while the button stays down, then release
		int x=w.left+232,y=w.top+40;
		MacAppHost.of(p).simulateMouse(x,y,true);Thread.sleep(500);
		MacAppHost.of(p).simulateMouse(x,y+40,true);Thread.sleep(800);
		MacAppHost.of(p).simulateMouse(x,y+80,true);Thread.sleep(800);
		int liveResults=global(p,-200),liveValue=global(p,-202);
		MacAppHost.of(p).simulateMouse(x,y+80,false);Thread.sleep(800);
		int results=global(p,-200),value=global(p,-202);
		if(liveResults<2||liveValue<3)throw new AssertionError("no live scrolling: thumb results "+liveResults+" value "+liveValue+" while the button was down");
		if(results<liveResults||value<5||value>10)throw new AssertionError("after release: thumb results "+results+" value "+value);
		System.out.println("68K scroll test passed: wheel down="+down+" up="+up+", thumb results "+liveResults+"/"+results+", value "+liveValue+"/"+value+".");
		System.exit(0);
	}
}
