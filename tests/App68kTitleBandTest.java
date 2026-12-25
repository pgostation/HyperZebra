import java.io.File;

/**
 * A frame drawn in the window (a Kaleidoscope scheme's document window) on Windows and Linux, where the menu bar sits inside the
 * window: the title rows (MacAppHost.setTitleBand) are shown above the bar, the rest of the frame below it, as a native title bar
 * and menu bar are. The program of App68kWdefShapeTest (a 32x16 cross, top band 4 rows) stands in for the themed window. The
 * pointer over the title strip is the program's at the canvas rows the strip shows; the outline keeps the bar between the two
 * parts in the background too. The bar sits between the frame's sides (2 columns each here), which go on beside it: the strip
 * reaches down there showing the first row under the title. Runs as Windows (os.name); needs a display.
 */
public class App68kTitleBandTest {
	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}
	static void run() throws Exception {
		System.setProperty("os.name","Windows 10");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"TitleBandApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kWdefShapeTest.code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),128,null,0,App68kWdefShapeTest.wdef()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		final MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&!process.finished&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()||process.memory.readWord(process.a5-418)!=1))Thread.sleep(50);
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);Thread.sleep(800);
		final MacAppHost host=MacAppHost.of(process);final MacAppHost.HostWindow hw=host.window(w.record);
		if(hw==null||hw.frame==null||hw.frame.getJMenuBar()==null)throw new AssertionError("the window carries no in-window menu bar");
		final int sc=host.scPct/100;
		host.setTitleBand(w.record,4,2,2);
		final Object[] r=new Object[8];
		javax.swing.SwingUtilities.invokeAndWait(()->{});
		javax.swing.SwingUtilities.invokeAndWait(()->{
			hw.window.validate();javax.swing.JMenuBar bar=hw.frame.getJMenuBar();
			r[0]=hw.titleStrip==null?null:hw.titleStrip.getBounds();r[1]=bar.getBounds();r[2]=hw.canvas.getBounds();r[3]=hw.window.getShape();
			r[4]=hw.titleStrip==null?null:hw.titleStrip.getLocationOnScreen();r[5]=hw.canvas.getLocationOnScreen();
			host.setProgramActive(false);r[6]=hw.window.getShape();host.setProgramActive(true);});
		java.awt.Rectangle strip=(java.awt.Rectangle)r[0],bar=(java.awt.Rectangle)r[1],canvas=(java.awt.Rectangle)r[2];
		System.out.println("strip "+strip+" bar "+bar+" canvas "+canvas);
		if(strip==null||!hw.titleStrip.isVisible())throw new AssertionError("no title strip above the menu bar");
		if(strip.y!=0||strip.height!=4*sc+bar.height||hw.titleStrip.band!=4*sc)throw new AssertionError("the title strip is not the window's first 4 rows and the sides beside the bar: "+strip);
		if(bar.y!=4*sc)throw new AssertionError("the menu bar is not under the title rows: "+bar);
		if(bar.x!=2*sc||bar.x+bar.width!=canvas.width-2*sc)throw new AssertionError("the menu bar is not between the frame's sides: "+bar+" (canvas "+canvas+")");
		if(canvas.y!=bar.height)throw new AssertionError("the canvas moved: "+canvas+" (bar "+bar+")");
		java.awt.Shape shape=(java.awt.Shape)r[3],back=(java.awt.Shape)r[6];
		for(java.awt.Shape s:new java.awt.Shape[]{shape,back}){
			if(s==null)throw new AssertionError("no outline");
			if(!s.contains(16*sc,2*sc)||s.contains(2*sc,2*sc))throw new AssertionError("the cross's top band is not above the bar");
			if(!s.contains(2*sc+1,4*sc+bar.height/2))throw new AssertionError("the outline leaves out the menu bar between title and content");
			if(!s.contains(0,4*sc+bar.height/2)||!s.contains(32*sc-1,4*sc+bar.height/2))throw new AssertionError("the outline leaves out the frame's sides beside the menu bar");
			if(!s.contains(2*sc,bar.height+8*sc)||s.contains(2*sc,bar.height+14*sc))throw new AssertionError("the cross's lower part is not under the bar");
		}
		// the pointer over the strip is where the program sees the rows it shows
		java.awt.Point onStrip=(java.awt.Point)r[4],onCanvas=(java.awt.Point)r[5];
		java.awt.Point viaStrip=host.toGuest(new java.awt.Point(onStrip.x+16*sc,onStrip.y+2*sc)),direct=host.toGuest(new java.awt.Point(onCanvas.x+16*sc,onCanvas.y+2*sc));
		if(!viaStrip.equals(direct))throw new AssertionError("a point over the title strip is "+viaStrip+" for the program, the row it shows is at "+direct);
		javax.swing.SwingUtilities.invokeAndWait(()->{
			hw.titleStrip.dispatchEvent(new java.awt.event.MouseEvent(hw.titleStrip,java.awt.event.MouseEvent.MOUSE_MOVED,System.currentTimeMillis(),0,16*sc,2*sc,onStrip.x+16*sc,onStrip.y+2*sc,0,false,0));});
		if(host.mouseGlobalH!=direct.x||host.mouseGlobalV!=direct.y)throw new AssertionError("a move over the strip reached the program at "+host.mouseGlobalH+","+host.mouseGlobalV+", not "+direct);
		// a point on the side beside the bar is the program's at the first row under the title
		java.awt.Point side=host.toGuest(new java.awt.Point(onStrip.x,onStrip.y+4*sc+bar.height/2)),sideRow=host.toGuest(new java.awt.Point(onCanvas.x,onCanvas.y+4*sc));
		if(!side.equals(sideRow))throw new AssertionError("a point on the side beside the bar is "+side+" for the program, the row it shows is at "+sideRow);
		// no title band: the bar back at the top
		host.setTitleBand(w.record,0);
		javax.swing.SwingUtilities.invokeAndWait(()->{});
		javax.swing.SwingUtilities.invokeAndWait(()->{hw.window.validate();r[7]=hw.frame.getJMenuBar().getBounds();});
		if(((java.awt.Rectangle)r[7]).y!=0||hw.titleStrip.isVisible())throw new AssertionError("the bar did not go back to the top: "+r[7]);
		System.out.println("68K title band test passed.");
	}
}
