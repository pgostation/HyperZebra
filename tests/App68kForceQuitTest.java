import java.io.File;
import java.util.List;

/**
 * The launcher's "Force Quit" and Tools > "Running Programs Info…": a program that answers events and one that spins
 * in a loop without ever calling the Toolbox both stop at once on MacApp68k.forceQuit (no Quit handler, no error
 * dialog), and the information window lists a running program with its memory, screen, colours and addressing.
 * Run with a display.
 */
public class App68kForceQuitTest {
	/** Opens a window, then spins: BRA.S * - never a trap, never an event. */
	static byte[] spinning(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0100,0x42a7,0xa913); // NewWindow
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.label("spin");
		a.branch(0x60,"spin");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Spinner");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		PCARD.pc=new PCARD();HZ.setIntl(new International("English"));

		// A well-behaved program: listed in the information window, then force-quit.
		MacApp68k process=App68kCloseBoxTest.launch(App68kCommandQTest.buildApplication(new File(dir,"ForceQuitApp")));
		javax.swing.SwingUtilities.invokeAndWait(()->GAppInfoWindow.showWindow(null));
		Thread.sleep(1200); // a second sample: the CPU and speed columns become rates
		final List<List<String>>[] table=new List[1];
		javax.swing.SwingUtilities.invokeAndWait(()->table[0]=GAppInfoWindow.contentsForTest());
		List<String> row=null;
		for(List<String> r:table[0])if(r.get(0).equals(process.name))row=r;
		if(row==null)throw new AssertionError("the running program is not listed: "+table[0]);
		System.out.println("info row: "+row.subList(0,7));
		if(!row.get(1).endsWith("%"))throw new AssertionError("no CPU usage: "+row.get(1));
		if(!row.get(2).endsWith("MIPS"))throw new AssertionError("no speed: "+row.get(2));
		if(!row.get(3).contains("MB")&&!row.get(3).contains("KB"))throw new AssertionError("no memory figure: "+row.get(3));
		if(!row.get(4).matches("\\d+×\\d+"))throw new AssertionError("no screen size: "+row.get(4));
		if(row.get(5).equals("–"))throw new AssertionError("no colours");
		if(!row.get(6).equals("32-bit"))throw new AssertionError("a program with a SIZE resource runs in the 32-bit world: "+row.get(6));
		boolean sizeListed=false;for(String d:row)if(d.startsWith("SIZE resource=preferred"))sizeListed=true;
		if(!sizeListed)throw new AssertionError("the SIZE resource is not described: "+row);
		long started=System.currentTimeMillis();
		process.forceQuit();
		process.thread.join(5000);
		if(!process.finished)throw new AssertionError("the program did not stop on a force quit");
		if(process.exitMessage!=null)throw new AssertionError("a force quit reported a failure: "+process.exitMessage);
		System.out.println("force quit of a waiting program took "+(System.currentTimeMillis()-started)+" ms");
		javax.swing.SwingUtilities.invokeAndWait(()->table[0]=GAppInfoWindow.contentsForTest());
		for(List<String> r:table[0])if(r.get(0).equals(process.name))throw new AssertionError("a finished program is still listed");

		// A program spinning without a trap: stopped at its next instruction.
		File spinner=new File(dir,"SpinnerApp");
		ResourceFile68k rf=new ResourceFile68k(spinner);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,spinning()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k spin=App68kCloseBoxTest.launch(spinner);
		long before=spin.cpu.instructions;Thread.sleep(200);
		if(spin.cpu.instructions==before)throw new AssertionError("the spinner is not running");
		started=System.currentTimeMillis();
		spin.forceQuit();
		spin.thread.join(5000);
		if(!spin.finished)throw new AssertionError("the spinning program did not stop on a force quit");
		System.out.println("force quit of a spinning program took "+(System.currentTimeMillis()-started)+" ms");
		System.out.println("68K force quit test passed.");
		System.exit(0);
	}
}
