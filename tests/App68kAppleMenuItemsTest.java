import java.io.File;
import java.nio.file.Files;

/**
 * HyperZebra's own items under a launched program's Apple menu (MacAppHost.addHostAppleItems), as the launcher's dock menu
 * has them: Recent Documents (the documents the program opened), Application Settings…, Translation Settings… (the one
 * translation item, as the launcher's menu and a stack's File menu have it) and Export as Application…. The program here has
 * an Apple menu ("About…" and a separator, no desk accessories after it) and a File menu. Run with a display.
 * <ul>
 * <li>One separator stands between the program's items and HyperZebra's, also when the program's list ends in one.</li>
 * <li>A document of the program's history can be chosen while the program takes Open Documents events (SIZE flag 0x0040),
 *     and is grey for a program that does not; a history with no document shows "None".</li>
 * <li>Choosing a document hands it to the running program (an Open Documents event) and moves it to the top of the history.</li>
 * <li>With the launcher up, the dock comes first, a submenu per tab while it shows tabs (LauncherDockMenuTest: long docks).</li>
 * </ul>
 */
public class App68kAppleMenuItemsTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);                   // segment header
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("appleTitle");a.w(0xa931); // NewMenu(1,"\024")
		a.w(0x2b5f,0xff54);                   // MOVE.L (SP)+,-172(A5)
		a.w(0x2f2d,0xff54);a.peaPc("appleItems");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff54,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0x598f,0x3f3c,0x0002);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(2,"File")
		a.w(0x2b5f,0xff50);                   // MOVE.L (SP)+,-176(A5)
		a.w(0x2f2d,0xff50);a.peaPc("fileItems");a.w(0xa933); // AppendMenu
		a.w(0x2f2d,0xff50,0x4267,0xa935);     // InsertMenu(menu,0)
		a.w(0xa937);                          // DrawMenuBar
		// a document window: the host bar belongs to the program's windows
		a.w(0x41ed,0xff1a,0x30bc,0x003c,0x317c,0x0014,0x0002,0x317c,0x00c8,0x0004,0x317c,0x0190,0x0006); // bounds (60,20,200,400) at -230(A5)
		a.w(0x426d,0xff18);                   // CLR.W -232(A5): an empty title
		a.w(0x42a7,0x42a7,0x486d,0xff1a,0x486d,0xff18); // result, wStorage NIL, bounds, title
		a.w(0x3f3c,0x0100,0x4267,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913,0x2b5f,0xff14); // visible, documentProc, front, no goAway; _NewWindow
		a.w(0x3b7c,0x1234,0xff2e);            // MOVE.W #$1234,-210(A5): ready
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);a.branch(0x67,"loop");    // TST.W (SP)+; BEQ loop
		a.w(0x302d,0xff60);                   // MOVE.W event.what,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"mouse");
		a.branch(0x60,"loop");
		a.label("mouse");
		a.w(0x558f,0x2f2d,0xff6a,0x486d,0xff58,0xa92c); // FindWindow(where,&which)
		a.w(0x301f);                          // MOVE.W (SP)+,D0
		a.w(0x0c40,0x0001);a.branch(0x67,"menu");
		a.branch(0x60,"loop");
		a.label("menu");
		a.w(0x598f,0x2f2d,0xff6a,0xa93d);     // MenuSelect(where)
		a.w(0x261f);                          // MOVE.L (SP)+,D3
		a.w(0x4267,0xa938);                   // HiliteMenu(0)
		a.w(0x0c83,0x0002,0x0001);a.branch(0x67,"quit"); // CMPI.L #$00020001,D3: File > Quit
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0xa9f4);
		a.label("appleTitle");a.pstr("\024");
		a.label("appleItems");a.pstr("About Test;(-");
		a.label("fileTitle");a.pstr("File");
		a.label("fileItems");a.pstr("Quit");
		return a.assemble();
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

	static MacApp68k launch(File dir,String name,boolean takesDocuments) throws Exception {
		File file=new File(dir,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,(byte)(takesDocuments?0x42:0x02),0,4,0,0,0,4,0,0}));
		rf.write();
		final MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+5000;
		while(!(process.toolbox!=null&&process.cpu!=null&&process.cpu.a[5]!=0&&process.memory.readWord(process.cpu.a[5]-210)==0x1234)){
			if(System.currentTimeMillis()>deadline)throw new AssertionError("timed out waiting for "+name+" to set up its menus: "+process.exitMessage);
			Thread.sleep(20);}
		Thread.sleep(500); // its event loop hands the bar to the host
		return process;
	}
	static void quit(MacApp68k process) throws Exception {
		process.toolbox.events.postMenuSelection(2,1);
		process.thread.join(5000);
		check(process.finished,"the application did not quit: "+process.exitMessage);
	}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz68k-apple-menu").toFile().getCanonicalFile();
		if(System.getProperty("hz.state.dir")==null)System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		LauncherStore.enabled=true;
		String recent=International.t("Recent Documents"),settings=International.t("Application Settings…"),translation=International.t("Translation Settings…"),none=International.t("None");

		// a program that takes documents while it runs, with one document in its history and one moved away since
		MacApp68k taker=launch(dir,"AppleMenuTaker",true);
		String shown=MacAppHost.of(taker.toolbox).debugOpenMenu(1);
		System.out.println("Apple menu, empty history: "+shown);
		check(shown.contains("About Test |"),"the program's own items come first: "+shown);
		check(shown.contains("| - | "+recent+" ["+none+"(off)] | "+settings+" | "),"one separator, then Recent Documents (\"None\") and Application Settings…: "+shown);
		check(!shown.contains("| - | - |"),"the program's separator is not doubled: "+shown);
		// one translation item, Translation Settings… (Resource Translation… and AI Chat… are at the foot of its dialog)
		check(shown.indexOf(translation)>=0 && shown.indexOf(translation)==shown.lastIndexOf(translation),"Translation Settings… once: "+shown);
		check(!shown.contains(International.t("Resource Translation…")) && !shown.contains(International.t("Resource Translation with AI Chat…")),"no Resource Translation items of their own: "+shown);
		// last, as the launcher's menu of the program has it (a stack window's File > Export has the stack's)
		String export=International.t("Export as Application…");
		boolean exportable=MacApp68k.isApplication(MacApp68k.programOf(taker.file));
		check(shown.contains(translation+" | "+export+(exportable?"":"(off)")),"Export as Application… after Translation Settings…"+(exportable?"":", grey for no application")+": "+shown);

		File letter=new File(dir,"letter.txt"),gone=new File(dir,"gone.txt"),other=new File(dir,"other.txt");
		Files.write(letter.toPath(),"letter".getBytes("UTF-8"));Files.write(other.toPath(),"other".getBytes("UTF-8"));
		Files.write(gone.toPath(),"gone".getBytes("UTF-8"));
		LauncherStore.get().recordDocument(taker.file,gone);LauncherStore.get().recordDocument(taker.file,letter);LauncherStore.get().recordDocument(taker.file,other);
		Files.delete(gone.toPath());
		shown=MacAppHost.of(taker.toolbox).debugOpenMenu(1);
		System.out.println("Apple menu with documents: "+shown);
		check(shown.contains(recent+" [other.txt, letter.txt, gone.txt(off)]"),"the history, newest first, read when the menu opens; a missing document is grey: "+shown);

		// choosing letter.txt: handed to the running program, and the newest in its history from then on
		final javax.swing.JMenuItem[] item=new javax.swing.JMenuItem[1];
		javax.swing.SwingUtilities.invokeAndWait(()->{
			for(java.awt.Frame f:java.awt.Frame.getFrames()){if(!(f instanceof javax.swing.JFrame)||!f.isVisible())continue;javax.swing.JMenuBar bar=((javax.swing.JFrame)f).getJMenuBar();if(bar==null)continue;
				for(int i=0;i<bar.getMenuCount();i++){javax.swing.JMenu m=bar.getMenu(i);if(m==null||!Integer.valueOf(1).equals(m.getClientProperty("hz.menuId")))continue;
					for(int k=0;k<m.getItemCount();k++)if(m.getItem(k) instanceof javax.swing.JMenu&&recent.equals(m.getItem(k).getText())){javax.swing.JMenu docs=(javax.swing.JMenu)m.getItem(k);
						for(int j=0;j<docs.getItemCount();j++)if("letter.txt".equals(docs.getItem(j).getText()))item[0]=docs.getItem(j);}}}});
		check(item[0]!=null,"the host Apple menu has letter.txt under Recent Documents");
		javax.swing.SwingUtilities.invokeAndWait(()->item[0].doClick());
		check(LauncherStore.get().documentsOf(taker.file).get(0).equals(letter),"the chosen document is the newest in the history: "+LauncherStore.get().documentsOf(taker.file));
		quit(taker);

		// a program that takes no documents while it runs: its history is shown, but nothing can be chosen
		MacApp68k refuser=launch(dir,"AppleMenuRefuser",false);
		LauncherStore.get().recordDocument(refuser.file,letter);
		shown=MacAppHost.of(refuser.toolbox).debugOpenMenu(1);
		System.out.println("Apple menu, no documents while running: "+shown);
		check(shown.contains(recent+" [letter.txt(off)]"),"a program without Open Documents events gets no document from the menu: "+shown);
		quit(refuser);

		// with the launcher, the dock comes first: its items here, a submenu per tab while it shows tabs, read when they open
		javax.swing.SwingUtilities.invokeAndWait(()->{try{PCARD.pc=new PCARD();HZ.setIntl(new International("English"));GLauncher.install();}catch(Exception e){throw new RuntimeException(e);}});
		String dock=International.t("Dock"),recentDocs=International.t("Recent Documents"),noItem=International.t("None"); // in the launcher's language from here on
		File stack=new File(dir,"Stack.hzb");check(stack.mkdir(),"a stack folder");
		LauncherStore.get().addToDock(stack);LauncherStore.get().addToDock(other);LauncherStore.get().addToDock(gone);
		MacApp68k docked=launch(dir,"AppleMenuDocked",true);
		shown=MacAppHost.of(docked.toolbox).debugOpenMenu(1);
		System.out.println("Apple menu with the dock: "+shown);
		check(shown.contains("| - | "+dock+" [Stack, other.txt, gone.txt(off)] | "+recentDocs+" ["),"the dock's items after the separator, a moved one grey: "+shown);
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.setDockTabs(true));
		int games=LauncherStore.get().addDockTab("Games");
		LauncherStore.get().addToDockTab(docked.file,games);
		LauncherStore.get().addDockTab("Empty");
		shown=MacAppHost.of(docked.toolbox).debugOpenMenu(1);
		System.out.println("Apple menu with dock tabs: "+shown);
		check(shown.contains(dock+" ["+dock+" [Stack, other.txt, gone.txt(off)], Games [AppleMenuDocked], Empty ["+noItem+"(off)]] | "+recentDocs),"a submenu per tab: "+shown);
		quit(docked);
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.dispose();PCARD.pc.dispose();});

		System.out.println("68K Apple menu host items test passed.");
		System.exit(0);
	}
}
