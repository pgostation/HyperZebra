import java.io.File;

/**
 * A program that runs a loop of its own reading the keyboard with GetKeys, without event calls (Factory while a day runs: the
 * menu bar hidden, Speed Up/Slow Down enabled only then and taken as Cmd-S/W from the key map). Menu items it enables there
 * reach the host menu bar (before, only an event call or DrawMenuBar sent them), and a host menu choice is pressed as the
 * item's Command key - first Command and the key, then Command alone - instead of waiting in the queue for an event call.
 * The program enables Game's "Speed Up" (Cmd-S) without DrawMenuBar, then counts the presses of S with Command down.
 * Run with a display.
 */
public class App68kKeyPollingMenuTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                   // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("gameTitle");a.w(0xa931); // NewMenu(1,"Game")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("items");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0x2f2d,0xff54,0x3f3c,0x0002,0xa93a); // DisableItem(game,2)
		a.w(0xa937);                          // DrawMenuBar
		a.w(0x426d,0xff34);                   // CLR.W -204(A5): presses seen
		a.w(0x2f2d,0xff54,0x3f3c,0x0002,0xa939); // EnableItem(game,2), no DrawMenuBar
		a.label("up");                        // wait for S to go up
		a.w(0x486d,0xff24,0xa976);            // PEA -220(A5); _GetKeys
		a.w(0x082d,0x0001,0xff24);a.branch(0x66,"up"); // BTST #1,-220(A5) (key 1 = S); BNE up
		a.label("down");                      // wait for Command-S
		a.w(0x486d,0xff24,0xa976);            // PEA -220(A5); _GetKeys
		a.w(0x082d,0x0007,0xff2a);a.branch(0x67,"down"); // BTST #7,-214(A5) (key 55 = Command); BEQ down
		a.w(0x082d,0x0001,0xff24);a.branch(0x67,"down"); // BTST #1,-220(A5); BEQ down
		a.w(0x526d,0xff34);                   // ADDQ.W #1,-204(A5)
		a.branch(0x60,"up");
		a.label("gameTitle");a.pstr("Game");
		a.label("items");a.pstr("Begin;Speed Up/S;Quit/Q");
		return a.assemble();
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	static MacApp68k process;
	static int a5(){return process.cpu.a[5];}
	static int presses() throws Exception {return (short)process.memory.readWord(a5()-204);}
	static void waitFor(java.util.concurrent.Callable<Boolean> condition,String what) throws Exception {
		long deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline){if(condition.call())return;Thread.sleep(20);}
		throw new AssertionError("timed out waiting for "+what+": "+process.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		process=MacApp68k.launch(buildApplication(new File(dir,"KeyPollingMenuApp")),null);
		waitFor(()->process.toolbox!=null&&process.cpu!=null&&a5()!=0&&process.toolbox.menus.hasMenuBar(),"the program's menu bar");

		// EnableItem in the GetKeys loop reaches the host bar: Cmd-S is a command of an enabled item there
		waitFor(()->{int[] item=MacAppHost.of(process.toolbox).menuKeyFor('s');return item!=null&&item[0]==1&&item[1]==2;},"Speed Up enabled in the host menu bar");
		Thread.sleep(400); // the program has made no event call for a while: it polls the keys

		// the host menu choice is pressed as Cmd-S: one press, then the keys go up again
		process.toolbox.events.postMenuSelection(1,2);
		waitFor(()->presses()==1,"Cmd-S in the key map");
		Thread.sleep(500);
		if(presses()!=1)throw new AssertionError("one choice is one press: "+presses());
		// a second choice right away is a second press (Command alone in between, as a typed Command-key stroke)
		process.toolbox.events.postMenuSelection(1,2);
		process.toolbox.events.postMenuSelection(1,2);
		waitFor(()->presses()==3,"two more presses");
		System.out.println("68K key-polling menu test passed ("+presses()+" presses).");
		System.exit(0);
	}
}
