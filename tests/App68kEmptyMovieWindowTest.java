import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.util.zip.ZipFile;
import javax.swing.SwingUtilities;

/**
 * Earth 〜紅玉の森〜's BGM Movie XCMD hides its controller by SizeWindow(window,160,0).
 * Keep the zero content size, suppress an empty bare native window, and restore its visible region
 * when the controller returns. The optional sample check runs Apple's actual XCMD and music: only when the sample's folder is
 * given (the first argument or -Dhz.test.earth=<folder>), never looked for, so test.sh runs only the synthetic checks.
 */
public class App68kEmptyMovieWindowTest {
	private static final int TOP=0x00fff000;
	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.kaleidoscope","false");
		File dir=Files.createTempDirectory("hz-empty-movie").toFile().getCanonicalFile();
		try {
			emptyWindow(dir);
			String given=args.length>0?args[0]:System.getProperty("hz.test.earth");
			File sample=given==null?null:new File(given);
			if(sample!=null&&new File(sample,"Earth 〜紅玉の森〜.hzb").isFile())actualMovieXcmd(dir,sample.getCanonicalFile());
			else System.out.println("Earth sample not given (-Dhz.test.earth=<folder>); native SizeWindow checks only");
		} catch(Throwable t) {t.printStackTrace();System.exit(1);} finally {Xcmd68k.stackClosing(null);deleteTree(dir);}
		System.out.println("App68kEmptyMovieWindowTest passed");
		System.exit(0);
	}
	private static void emptyWindow(File dir) throws Exception {
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000);
		Toolbox68k tb=api.application();
		int w=tb.windows.create(0,WindowManager68k.WINDOW_SIZE,new int[]{80,80,96,240},"BGM",false,4,-1,false,0,true);
		try {
			tb.host().setCustomFrame(w); // bare host surface, as Movie XCMD's borderless WDEF creates
			size(cpu,memory,api,w,160,0);
			check(memory.readWord(w+20)==memory.readWord(w+16),"SizeWindow preserves zero height in portRect");
			tb.windows.show(w,true);nativeVisible(tb,w,false);
			check(emptyVis(memory,w),"showing zero content leaves visRgn empty");
			size(cpu,memory,api,w,160,16);nativeVisible(tb,w,true);
			check(!emptyVis(memory,w),"growing a visible empty window restores visRgn");
			size(cpu,memory,api,w,0,16);nativeVisible(tb,w,false);
			check(memory.readWord(w+22)==memory.readWord(w+18)&&emptyVis(memory,w),"zero width too");
			size(cpu,memory,api,w,160,16);nativeVisible(tb,w,true);
			size(cpu,memory,api,w,160,0);nativeVisible(tb,w,false);
			tb.windows.hide(w);size(cpu,memory,api,w,160,16);nativeVisible(tb,w,false);
			tb.windows.show(w,true);nativeVisible(tb,w,true);
			check(!emptyVis(memory,w),"hide, grow, show restores drawable content");
		} finally {tb.windows.disposeWindow(w);}
	}
	private static void actualMovieXcmd(File dir,File sample) throws Exception {
		java.lang.reflect.Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		File code=new File(dir,"XCMD_68k_256_Movie.data");
		try(ZipFile z=new ZipFile(new File(sample,"Earth 〜紅玉の森〜.hzb"))){Files.write(code.toPath(),z.getInputStream(z.getEntry(code.getName())).readAllBytes());}
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name="Earth";stack.width=512;stack.height=342;stack.legacyTextEncoding=StackTextEncoding.JAPANESE;
		try {
			String result=Xcmd68k.execute(code,new String[]{new File(sample,"music/music128.mov").getPath().replace('/',':'),"borderless","0,0","invisible","floating"},stack.legacyTextEncoding,stack);
			check(result.isEmpty(),"Movie XCMD opens: "+result);
			OXWindow window=OXWindow.find("music128.mov");check(window!=null,"movie registered");
			window.send("pause");window.setProperty("badge","false");window.setProperty("controllerVisible","false");window.setProperty("closeOnFinish","false");window.setProperty("loop","true");
			Xcmd68k.Session session=Xcmd68k.sessions().get(0);Toolbox68k tb=session.macApi.application();
			WindowManager68k.Window w=tb.windows.order.stream().filter(x->x.title.equals("music128.mov")).findFirst().orElseThrow();
			check(w.height==0,"hiding controller shrinks the actual movie window to zero height");
			window.setVisible(true);window.send("play");nativeVisible(tb,w.record,false);
			check(emptyVis(session.memory,w.record),"BGM plays without a drawable window");
			window.setProperty("controllerVisible","true");nativeVisible(tb,w.record,true);
			check(w.height==16&&!emptyVis(session.memory,w.record),"controller can be restored");
			window.setProperty("controllerVisible","false");nativeVisible(tb,w.record,false);
		} finally {Xcmd68k.stackClosing(stack);}
	}
	private static void size(M68kCpu cpu,M68kMemory m,Mac68kApi api,int w,int width,int height) throws Exception {
		cpu.a[7]=TOP-10;m.writeByte(TOP-10,1);m.writeWord(TOP-8,height);m.writeWord(TOP-6,width);m.writeLong(TOP-4,w);api.handle(cpu,0xa91d,0x1000);
	}
	private static boolean emptyVis(M68kMemory m,int w) throws Exception {int r=m.readLong(m.readLong(w+24));return m.readWord(r+6)<=m.readWord(r+2)||m.readWord(r+8)<=m.readWord(r+4);}
	private static void nativeVisible(Toolbox68k tb,int w,boolean expected) throws Exception {
		if(GraphicsEnvironment.isHeadless())return;
		SwingUtilities.invokeAndWait(()->{});
		MacAppHost.HostWindow hw=MacAppHost.of(tb).window(w);
		check(hw!=null&&hw.window!=null&&hw.window.isVisible()==expected,"native window visible="+expected+" actual="+(hw==null?"missing":hw.window==null?"no frame":hw.window.isVisible())+" size="+(hw==null?"":hw.width+"x"+hw.height+" decorated="+hw.decorated));
	}
	private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
	private static void deleteTree(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);f.delete();}
}
