import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

/**
 * The launcher window through a session (needs a display; run with -Dhz.state.dir pointing at a scratch folder so the
 * user's history stays untouched): HyperZebra started with a stack shows the stack over the launcher and records it;
 * Close Stack hides the stack window and brings the launcher back (nothing quits); the launcher opens the stack
 * again; the open stack is shown in the dock (marked, unregistered) and leaves it when closed; a 68K program opened from
 * the launcher appears in the dock as running, is recorded, is not launched twice, follows its own settings (speed), and
 * when it quits the launcher stays; closing the last stack shows the launcher; a drop on the dock opens, never registers.
 */
public class LauncherFlowTest {
	static void waitFor(java.util.function.BooleanSupplier c,String what) throws Exception {
		long t0=System.currentTimeMillis();
		while(!c.getAsBoolean()){Thread.sleep(100);if(System.currentTimeMillis()-t0>30000)throw new AssertionError("timeout: "+what);}
	}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}
	static File canonical(File f){try{return f.getCanonicalFile();}catch(java.io.IOException e){return f.getAbsoluteFile();}}
	static boolean onEdt(java.util.function.BooleanSupplier c){
		final boolean[] r=new boolean[1];
		try{javax.swing.SwingUtilities.invokeAndWait(new Runnable(){public void run(){r[0]=c.getAsBoolean();}});}catch(Exception e){throw new RuntimeException(e);}
		return r[0];
	}

	/** HyperZebra's windows and the 68K programs' threads keep the JVM alive: a failure exits, or test.sh would hang on it. */
	public static void main(String[] args){
		try{run();}
		catch(Throwable t){t.printStackTrace();System.exit(1);}
	}

	static void run() throws Exception {
		Path source=TestData.file("HyperTalk Probe.hzb").toPath();
		if(System.getProperty("hz.state.dir")==null)throw new AssertionError("run with -Dhz.state.dir=<scratch folder>");
		Path dir=Files.createTempDirectory("hzlauncher");
		Path main=dir.resolve("Main.hzb");
		NavigationTest.copyDir(source,main);
		final String mainPath=main.toString();
		new Thread(()->{try{PCARD.main(new String[]{mainPath});}catch(Exception e){e.printStackTrace();}}).start();
		waitFor(()->PCARD.pc!=null&&PCARD.pc.stack!=null&&PCARD.pc.stack.curCard!=null&&TTalk.idle,"boot");
		Thread.sleep(800);
		TTalk.errorDialogForTest=()->0;
		TTalk.lockErrorDialogs=true;

		check(GLauncher.instance!=null&&onEdt(()->GLauncher.instance.isVisible()),"the launcher is shown behind the stack named at start-up");
		check(onEdt(()->PCARD.pc.isVisible()),"the stack window is shown");
		check(LauncherStore.enabled,"the store is in use");
		java.util.List<LauncherStore.Item> recent=LauncherStore.get().recentItems();
		check(!recent.isEmpty()&&!recent.get(0).isApp()&&recent.get(0).file().equals(main.toFile().getCanonicalFile()),"the stack opened at start-up heads the history");
		final File mainId=main.toFile().getCanonicalFile();
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		check(onEdt(()->GLauncher.instance.dockFiles().contains(mainId)&&GLauncher.instance.dockShowsRunning(main.toFile())),"the open stack is shown in the dock, marked as open");
		check(!LauncherStore.get().isInDock(main.toFile()),"showing the open stack does not register it");

		// a stack that hides the menu bar and the title bar (GG REMIX hideFinder)
		TTalk.CallMessage("hide menuBar","",PCARD.pc.stack.curCard,false,true);
		TTalk.CallMessage("hide titleBar","",PCARD.pc.stack.curCard,false,true);
		waitFor(()->TTalk.idle&&TTalk.messageList.isEmpty(),"hide menuBar / titleBar ran");
		check(onEdt(()->PCARD.pc.isUndecorated()&&!PCARD.pc.getJMenuBar().isVisible()),"the stack hid the menu bar and the title bar");

		// authoring state left at the close: button tool, message box, tool palette, an info window, the colour palette
		TTalk.CallMessage("choose button tool","",PCARD.pc.stack.curCard,false,true);
		TTalk.CallMessage("show msg","",PCARD.pc.stack.curCard,false,true);
		TTalk.CallMessage("show tool window","",PCARD.pc.stack.curCard,false,true);
		waitFor(()->TTalk.idle&&TTalk.messageList.isEmpty(),"choose button tool / show msg / show tool window ran");
		javax.swing.SwingUtilities.invokeAndWait(()->{
			AuthDialog.openAuthDialog(PCARD.pc,"card",PCARD.pc.stack.curCard);
			GColorDialog.open(PCARD.pc,"colour",PCARD.pc.fore,java.awt.Color.BLACK,false,c->{},c->{});
		});
		check(AuthTool.tool!=null&&onEdt(()->PCARD.pc.msg.isVisible()&&PCARD.pc.toolbar.tb.isVisible()
				&&AuthDialog.authDialog!=null&&AuthDialog.authDialog.isVisible()&&GColorDialog.modeless!=null),"the stack is left with the button tool and its windows open");

		// Close Stack: the stack window goes, the launcher comes back, HyperZebra lives on
		PCARD.closeCurrentStack();
		waitFor(()->onEdt(()->!PCARD.pc.isVisible()),"the stack window hides");
		waitFor(()->TTalk.idle,"idle after close");
		check(PCARD.pc.stack!=null&&PCARD.pc.stack.curCard==null,"no card is open after Close Stack");
		check(onEdt(()->!PCARD.pc.isUndecorated()&&PCARD.pc.getJMenuBar().isVisible()),"closing the stack gives the window its menu bar and title bar back");
		waitFor(()->onEdt(()->GLauncher.instance.isVisible()),"the launcher is back");
		check(onEdt(()->!GLauncher.instance.dockFiles().contains(mainId)),"the closed stack leaves the dock");
		if(HomeStack.exists()){
			int recentCount=LauncherStore.get().recentItems().size();
			final javax.swing.JMenuItem[] openHome={null};
			javax.swing.SwingUtilities.invokeAndWait(()->{
				javax.swing.JMenuBar bar=GLauncher.instance.getJMenuBar();
				for(int i=0;i<bar.getMenuCount();i++)if(bar.getMenu(i).getText().equals(PCARD.pc.intl.getDialogText("Tools"))){
					javax.swing.JMenuItem first=bar.getMenu(i).getItem(0);
					if(first.getText().equals(PCARD.pc.intl.getDialogText("Open Home Stack")))openHome[0]=first;
				}
			});
			check(openHome[0]!=null,"the launcher menu offers Tools > Open Home Stack");
			javax.swing.SwingUtilities.invokeAndWait(()->openHome[0].doClick());
			waitFor(()->PCARD.pc.stack!=null && PCARD.pc.stack.curCard!=null && TTalk.idle
					&& onEdt(()->PCARD.pc.isVisible()),"Home opens from the launcher menu");
			check(LauncherStore.identity(new File(PCARD.pc.stack.path)).equals(LauncherStore.identity(HomeStack.folder())),
					"the launcher opened the HyperCard-compatible Home stack");
			check(LauncherStore.get().recentItems().size()==recentCount,"Home stays out of the launcher history");
			check(onEdt(()->GLauncher.openStack()==null),"Home stays out of the launcher dock");
			PCARD.closeCurrentStack();
			waitFor(()->onEdt(()->!PCARD.pc.isVisible()&&GLauncher.instance.isVisible()),"closing Home returns to the launcher");
		}

		// the launcher opens the stack again
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.open(main.toFile()));
		waitFor(()->PCARD.pc.stack!=null&&PCARD.pc.stack.curCard!=null&&TTalk.idle&&onEdt(()->PCARD.pc.isVisible()),"the stack opens from the launcher");
		check(onEdt(()->!PCARD.pc.isUndecorated()&&PCARD.pc.getJMenuBar().isVisible()),"the stack opened after the closed one hid them has the menu bar and the title bar");
		Thread.sleep(500); //the card window's activation (the tool palette comes back there when it was shown)
		check(AuthTool.tool==null&&PCARD.pc.tool==null,"the stack opened after the closed one starts with the Browse tool");
		check(onEdt(()->!PCARD.pc.msg.isVisible()&&!PCARD.pc.toolbar.tb.isVisible()),"the closed stack's message box and tool palette do not come back");
		check(onEdt(()->{
			for(java.awt.Window w:java.awt.Window.getWindows())if(w.isVisible()&&(w instanceof AuthDialog||w instanceof GColorDialog))return false;
			return AuthDialog.authDialog==null&&GColorDialog.modeless==null;
		}),"the closed stack's info window and colour palette do not come back");

		// a 68K program from the launcher
		File appDir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");appDir.mkdirs();
		final File app=App68kCommandQTest.buildApplication(new File(appDir,"LauncherApp"));
		final File appId=app.getCanonicalFile();
		AppSettings s=new AppSettings();s.realSpeed=Boolean.FALSE;
		LauncherStore.get().putSettings(app,s);
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.open(app));
		waitFor(()->MacApp68k.runningFrom(app)!=null&&MacApp68k.runningFrom(app).toolbox!=null&&!MacApp68k.runningFrom(app).toolbox.windows.order.isEmpty(),"the program runs");
		Thread.sleep(800);
		MacApp68k process=MacApp68k.runningFrom(app);
		check(process.mips()==0,"the program follows its own speed setting (unlimited)");
		check(process.realSpeedOverride==Boolean.FALSE&&process.depthOverride==null,"unset settings follow the VM");
		check(LauncherStore.get().recentItems().get(0).isApp(),"the launched program heads the history");
		waitFor(()->onEdt(()->GLauncher.instance.dockFiles().contains(appId)),"an unregistered running program is shown in the dock");
		check(onEdt(()->GLauncher.instance.dockShowsRunning(app)),"the dock marks it as running");
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.open(app));
		Thread.sleep(500);
		int copies=0;for(MacApp68k a:MacApp68k.runningApplications())if(!a.finished&&LauncherStore.identity(a.file).equals(LauncherStore.identity(app)))copies++;
		check(copies==1,"opening a running program again does not start a second copy ("+copies+")");
		LauncherStore.get().addToDock(app);
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		check(onEdt(()->GLauncher.instance.dockFiles().indexOf(appId)==0&&GLauncher.instance.dockFiles().indexOf(mainId)==1),"a registered running program stays at the front, before the open stack");
		process.requestQuit();
		waitFor(()->process.finished,"the program quits on request");
		Thread.sleep(500);
		check(onEdt(()->GLauncher.instance.dockFiles().contains(appId)&&!GLauncher.instance.dockShowsRunning(app)),"the registered program stays in the dock, no longer running");
		check(onEdt(()->GLauncher.instance.dockFiles().indexOf(mainId)<GLauncher.instance.dockFiles().indexOf(appId)),"once it quits it goes back to its saved place, after the open stack");
		// a click on its dock button launches it again, but the dock keeps its order for a second (a mistaken double
		// click must not land on the neighbour that slid into its place), then it moves to the front
		long clicked=System.currentTimeMillis();
		javax.swing.SwingUtilities.invokeAndWait(()->((javax.swing.AbstractButton)GLauncher.instance.dockButtonFor(app)).doClick(0));
		boolean keptOrder=true,sawRunning=false;
		while(System.currentTimeMillis()-clicked<850){
			if(onEdt(()->GLauncher.instance.dockShowsRunning(app))){
				sawRunning=true;
				if(!onEdt(()->GLauncher.instance.dockFiles().indexOf(mainId)<GLauncher.instance.dockFiles().indexOf(appId)))keptOrder=false;
			}
			Thread.sleep(20);
		}
		check(keptOrder,"the dock keeps its order just after a click on a dock button"+(sawRunning?"":" (launched after the hold)"));
		waitFor(()->onEdt(()->GLauncher.instance.dockShowsRunning(app)&&GLauncher.instance.dockFiles().indexOf(appId)==0),"after the hold the launched program moves to the front");
		final MacApp68k relaunched=MacApp68k.runningFrom(app);
		relaunched.requestQuit();
		waitFor(()->relaunched.finished,"the program quits on request again");
		Thread.sleep(500);
		check(onEdt(()->PCARD.pc.isVisible()),"the stack is still open");

		// a stack whose doMenu handler swallows every menu item (Adventures of Sean 2): File > Close Stack is caught,
		// but the close box closes it like HyperCard's "close card window", with closeStack sent and no doMenu
		TTalk.CallMessage("set the script of this stack to \"on doMenu\" & return & \"end doMenu\" & return & "+
			"\"on closeStack\" & return & \"global gClosed\" & return & \"put 1 into gClosed\" & return & \"end closeStack\"","",PCARD.pc.stack.curCard,false,true);
		waitFor(()->TTalk.idle&&TTalk.messageList.isEmpty(),"the stack script is set");
		PCARD.closeCurrentStack();
		Thread.sleep(1500);
		waitFor(()->TTalk.idle,"idle after the swallowed Close Stack");
		check(onEdt(()->PCARD.pc.isVisible())&&PCARD.pc.stack.curCard!=null,"a doMenu handler that passes nothing keeps File > Close Stack from closing");
		javax.swing.SwingUtilities.invokeAndWait(()->{
			java.awt.event.WindowEvent e=new java.awt.event.WindowEvent(PCARD.pc,java.awt.event.WindowEvent.WINDOW_CLOSING);
			for(java.awt.event.WindowListener l:PCARD.pc.getWindowListeners())l.windowClosing(e);
		});
		// closing the last stack: the launcher again
		waitFor(()->onEdt(()->!PCARD.pc.isVisible()&&GLauncher.instance.isVisible()),"the close box closes the stack in spite of its doMenu handler; the launcher comes back");
		// the hidden window kept the closed stack's picture (Swing's back buffer for it): the next stack opened showed it for a moment
		check(onEdt(()->!PCARD.pc.isDisplayable()&&PCARD.pc.getBufferStrategy()==null),"the closed stack's window is disposed: its last picture does not come back with the next stack");
		int gi=TTalk.globalData.nameList.indexOf("gclosed");
		check(gi>=0&&"1".equals(TTalk.globalData.valueList.get(gi)),"the close box sent closeStack");
		Thread.sleep(300);

		// the dock's order: a button dragged before another takes its place, and the order is saved
		File app2=DocumentOpenersTest.program(appDir,"LauncherApp2","LAP2","APPL","TEXT"),app3=App68kCommandQTest.buildApplication(new File(appDir,"LauncherApp3"));
		LauncherStore.get().addToDock(app2);LauncherStore.get().addToDock(app3);
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.refresh();GLauncher.instance.toFront();});
		Thread.sleep(800);
		// the drag is fed to the button as mouse events (a Robot would hit whatever window happens to be in front)
		java.awt.Point[] from=new java.awt.Point[1],to=new java.awt.Point[1];
		javax.swing.SwingUtilities.invokeAndWait(()->{from[0]=GLauncher.instance.dockButtonCenterOnScreen(app3);to[0]=GLauncher.instance.dockButtonCenterOnScreen(app);});
		check(from[0]!=null&&to[0]!=null,"the dock shows both programs");
		javax.swing.SwingUtilities.invokeAndWait(()->{
			java.awt.Component b=GLauncher.instance.dockButtonFor(app3);
			java.awt.Point origin=b.getLocationOnScreen();
			int x0=from[0].x-origin.x,y0=from[0].y-origin.y,x1=to[0].x-30-origin.x;
			long t=System.currentTimeMillis();
			b.dispatchEvent(new java.awt.event.MouseEvent(b,java.awt.event.MouseEvent.MOUSE_PRESSED,t,java.awt.event.InputEvent.BUTTON1_DOWN_MASK,x0,y0,1,false,java.awt.event.MouseEvent.BUTTON1));
			for(int i=1;i<=20;i++)b.dispatchEvent(new java.awt.event.MouseEvent(b,java.awt.event.MouseEvent.MOUSE_DRAGGED,t+i,java.awt.event.InputEvent.BUTTON1_DOWN_MASK,x0+(x1-x0)*i/20,y0,0,false,java.awt.event.MouseEvent.BUTTON1));
			b.dispatchEvent(new java.awt.event.MouseEvent(b,java.awt.event.MouseEvent.MOUSE_RELEASED,t+21,0,x1,y0,1,false,java.awt.event.MouseEvent.BUTTON1));
		});
		Thread.sleep(600);
		java.util.List<File> order=LauncherStore.get().dockItems();
		check(order.get(0).equals(app3.getCanonicalFile())&&order.get(1).equals(appId)&&order.get(2).equals(app2.getCanonicalFile()),"dragging a dock button before the first one puts it first: "+order);
		check(onEdt(()->GLauncher.instance.dockFiles().get(0).equals(order.get(0))),"the dock shows the new order");

		// a document dropped on a program's dock button opens in that program (launched with it); a program dropped there is opened, not registered
		File doc=new File(appDir,"Dropped.txt");Files.write(doc.toPath(),"dropped".getBytes("UTF-8"));
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnProgram(app2,Collections.singletonList(doc),false);}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(app2)!=null&&MacApp68k.runningFrom(app2).toolbox!=null,"the program launches from the drop");
		MacApp68k opened=MacApp68k.runningFrom(app2);
		check(opened.documents.contains(doc),"the dropped document is the launched program's document: "+opened.documents);
		check(LauncherStore.get().documentsOf(app2).contains(doc.getCanonicalFile()),"the document is recorded under the program");
		check(MacApp68k.runningFrom(app)==null,"the other program was not launched");
		opened.requestQuit();
		waitFor(()->opened.finished,"the program quits");
		Thread.sleep(500);
		LauncherStore.get().removeFromDock(app3);
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.refresh();GLauncher.instance.dropOnProgram(app2,Collections.singletonList(app3),false);}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(app3)!=null&&MacApp68k.runningFrom(app3).toolbox!=null,"a program dropped on the dock is opened, like anywhere on the window");
		check(MacApp68k.runningFrom(app2)==null,"the program it was dropped on is not launched");
		check(!LauncherStore.get().dockItems().contains(app3.getCanonicalFile()),"a drop on the dock does not register");
		MacApp68k third=MacApp68k.runningFrom(app3);
		third.requestQuit();
		waitFor(()->third.finished,"the dropped program quits");
		Thread.sleep(300);
		// a history row dragged onto the dock is registered where it is dropped (before the first registered button here)
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		Thread.sleep(300); // the dock is laid out before the drop aims at a button
		javax.swing.SwingUtilities.invokeAndWait(()->{try{java.awt.Component first=GLauncher.instance.dockButtonFor(appId);GLauncher.instance.dropHistoryItemOnDock(app3,new java.awt.Point(first.getX()+2,first.getY()+first.getHeight()/2));}catch(Exception e){throw new RuntimeException(e);}});
		Thread.sleep(300);
		check(LauncherStore.get().dockItems().indexOf(app3.getCanonicalFile())==0,"a history row dropped on the dock registers at the drop place: "+LauncherStore.get().dockItems());
		check(MacApp68k.runningFrom(app3)==null,"a history row dropped on the dock is not opened");
		LauncherStore.get().removeFromDock(app3);
		LauncherStore.get().addToDock(app3);
		// a program dropped on a program whose 'APPL' FREF is its own icon is launched, not opened in it - also when it
		// claims any file ('****', iTunes / Script Editor) without being a resource editor
		File textEditor=DocumentOpenersTest.program(appDir,"LauncherTextEditor","TXED","APPL","TEXT","****");
		// a drag is marked only over programs that would open something of it
		File unknown=new File(appDir,"Dropped.unknownkind");Files.write(unknown.toPath(),new byte[]{1,2,3});
		check(GLauncher.instance.marksDropOn(app2,Collections.singletonList(doc)),"a text file is marked over a program claiming TEXT");
		check(!GLauncher.instance.marksDropOn(app3,Collections.singletonList(doc)),"a text file is not marked over a program that claims nothing");
		check(!GLauncher.instance.marksDropOn(app2,Collections.singletonList(unknown)),"a file of no known type is not marked over a program claiming TEXT");
		check(GLauncher.instance.marksDropOn(app2,java.util.Arrays.asList(unknown,doc)),"a drag holding one file the program opens is marked");
		check(!GLauncher.instance.marksDropOn(textEditor,Collections.singletonList(app3)),"a program is not marked over a program claiming '****' that is no resource editor");
		// files not known during the drag (Windows, Linux): marked over programs that open documents at all
		check(GLauncher.instance.marksDropOn(app2,null),"an unknown drag is marked over a program claiming document types");
		check(!GLauncher.instance.marksDropOn(app3,null),"an unknown drag is not marked over a program that opens no documents");
		LauncherStore.get().addToDock(textEditor);
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		Thread.sleep(600);
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnProgram(textEditor,Collections.singletonList(app3),false);}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(app3)!=null&&MacApp68k.runningFrom(app3).toolbox!=null,"a program dropped on a program that does not open programs is launched");
		check(MacApp68k.runningFrom(textEditor)==null,"the program that does not open programs is not launched");
		MacApp68k launched=MacApp68k.runningFrom(app3);
		launched.requestQuit();
		waitFor(()->launched.finished,"the dropped program quits");
		LauncherStore.get().removeFromDock(textEditor);
		Thread.sleep(300);
		// a program dropped on a resource editor (a program claiming any file, '****', and resource files) is opened in it, not launched
		File resed=DocumentOpenersTest.program(appDir,"LauncherResEdit","RSED","APPL","rsrc","RSRC","****");
		check(GLauncher.instance.marksDropOn(resed,Collections.singletonList(app3)),"a program is marked over a resource editor");
		LauncherStore.get().addToDock(resed);
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		Thread.sleep(600); // the new dock button needs its layout before a drop can be aimed at it
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnProgram(resed,Collections.singletonList(app3),false);}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(resed)!=null&&MacApp68k.runningFrom(resed).toolbox!=null,"the resource editor launches from a program dropped on it");
		MacApp68k editing=MacApp68k.runningFrom(resed);
		check(editing.documents.contains(app3),"the dropped program is the resource editor's document: "+editing.documents);
		check(MacApp68k.runningFrom(app3)==null,"the program dropped on the resource editor is not launched");
		editing.requestQuit();
		waitFor(()->editing.finished,"the resource editor quits");
		Thread.sleep(300);
		// a history row (a document, here a HyperCard stack file) dropped on a program's dock button that opens it opens there, not registered
		File stackFile=new File(appDir,"HistoryStack");Files.write(stackFile.toPath(),new byte[]{0,0,0,0});
		FinderInfo68k.write(stackFile,java.util.Arrays.copyOf("STAKWILD".getBytes("US-ASCII"),16));
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.refresh());
		Thread.sleep(300);
		javax.swing.SwingUtilities.invokeAndWait(()->{try{java.awt.Component b=GLauncher.instance.dockButtonFor(resed.getCanonicalFile());GLauncher.instance.dropHistoryItemOnDock(stackFile,new java.awt.Point(b.getX()+b.getWidth()/2,b.getY()+b.getHeight()/2));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(resed)!=null&&MacApp68k.runningFrom(resed).toolbox!=null,"the resource editor launches from a history row dropped on its dock button");
		MacApp68k fromHistory=MacApp68k.runningFrom(resed);
		check(fromHistory.documents.contains(stackFile),"the history's stack file is the resource editor's document: "+fromHistory.documents);
		check(!LauncherStore.get().dockItems().contains(stackFile.getCanonicalFile()),"a history row dropped on a program that opens it is not registered");
		fromHistory.requestQuit();
		waitFor(()->fromHistory.finished,"the resource editor quits again");
		LauncherStore.get().removeFromDock(resed);
		Thread.sleep(300);
		// the same from the program's row in the history
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.refresh();try{GLauncher.instance.dropOnProgram(app2,Collections.singletonList(doc),true);}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(app2)!=null&&MacApp68k.runningFrom(app2).toolbox!=null,"the program launches from a drop on its history row");
		MacApp68k again=MacApp68k.runningFrom(app2);
		check(again.documents.contains(doc),"the document dropped on the row is the program's document");
		again.requestQuit();
		waitFor(()->again.finished,"the program quits again");

		// a document dropped away from any program: the user picks among the programs whose bundles claim its type; "always" makes the choice stick
		File editor=DocumentOpenersTest.program(appDir,"LauncherEditor","EDTR","APPL","TEXT"),viewer=DocumentOpenersTest.program(appDir,"LauncherViewer","VIEW","APPL","TEXT");
		LauncherStore.get().addToDock(editor);LauncherStore.get().recordOpened(viewer,LauncherStore.KIND_APP);
		final java.util.List<Object> offered=new java.util.ArrayList<Object>();
		GLauncher.openerChoiceForTest=choices->{offered.clear();offered.addAll(choices);for(Object c:choices)if(viewer.equals(c))return c;return null;};
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.refresh();try{GLauncher.instance.dropOnWindow(Collections.singletonList(doc));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(viewer)!=null&&MacApp68k.runningFrom(viewer).toolbox!=null,"the chosen program launches with the document");
		check(offered.size()==4&&offered.get(0).equals(app2.getCanonicalFile())&&offered.contains(editor)&&offered.contains(viewer)&&offered.contains(GLauncher.OPEN_TEXT),"offered: the program that opened the document before (first), then the programs claiming TEXT, and the text viewer: "+offered);
		check(!offered.contains(app3.getCanonicalFile())&&!offered.contains(appId),"programs without a bundle that never opened it are not offered");
		MacApp68k chosen=MacApp68k.runningFrom(viewer);
		check(chosen.documents.contains(doc),"the document is the chosen program's document");
		chosen.requestQuit();waitFor(()->chosen.finished,"the chosen program quits");Thread.sleep(300);
		// cancelled: nothing opens
		GLauncher.openerChoiceForTest=choices->null;
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnWindow(Collections.singletonList(doc));}catch(Exception e){throw new RuntimeException(e);}});
		Thread.sleep(800);
		check(MacApp68k.runningFrom(viewer)==null&&MacApp68k.runningFrom(editor)==null&&onEdt(()->!PCARD.pc.isVisible()),"cancelling the chooser opens nothing");
		// the program chosen for the kind of file: opened without asking
		LauncherStore.get().setOpenerFor(ResourceFile68k.fourcc("TEXT"),editor);
		GLauncher.openerChoiceForTest=choices->{throw new AssertionError("the chooser must not be shown for a kind of file with a chosen program");};
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnWindow(Collections.singletonList(doc));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(editor)!=null&&MacApp68k.runningFrom(editor).toolbox!=null,"the program chosen for TEXT files opens the document without asking");
		MacApp68k chosenEditor=MacApp68k.runningFrom(editor);
		chosenEditor.requestQuit();waitFor(()->chosenEditor.finished,"it quits");Thread.sleep(300);
		LauncherStore.get().setOpenerFor(ResourceFile68k.fourcc("TEXT"),null);
		// an archive HyperZebra's own expanders cannot read (MacArchives: not really a StuffIt archive), with one known expander
		// program: it goes there without asking
		File sit=new File(appDir,"Bundle.sit");Files.write(sit.toPath(),"sit".getBytes("UTF-8"));
		File expander=DocumentOpenersTest.program(appDir,"LauncherExpander","SIT!","APPL","SIT!");
		LauncherStore.get().addToDock(expander);
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.refresh();try{GLauncher.instance.dropOnWindow(Collections.singletonList(sit));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(expander)!=null&&MacApp68k.runningFrom(expander).toolbox!=null,"an archive opens in its only known expander without asking");
		MacApp68k exp=MacApp68k.runningFrom(expander);
		check(exp.documents.contains(sit),"the archive is the expander's document");
		exp.requestQuit();waitFor(()->exp.finished,"the expander quits");Thread.sleep(300);

		// a stand-alone application stack (data fork = stack, resource fork = player CODE: Myst Preview): import or run it in the VM
		final File standalone=App68kCommandQTest.buildApplication(new File(appDir,"LauncherStandalone"));
		byte[] stak=new byte[128];stak[3]=(byte)128;stak[4]='S';stak[5]='T';stak[6]='A';stak[7]='K';
		Files.write(standalone.toPath(),stak); // the resource fork stays
		check(MacApp68k.isStandaloneStack(standalone)&&!MacApp68k.isApplication(standalone),"a stack with player CODE is a stand-alone stack, not a program");
		GLauncher.openerChoiceForTest=choices->{offered.clear();offered.addAll(choices);return GLauncher.RUN_STANDALONE;};
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnWindow(Collections.singletonList(standalone));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(standalone)!=null&&MacApp68k.runningFrom(standalone).toolbox!=null,"the stand-alone stack runs in the VM when the user picks that");
		check(offered.size()==2&&GLauncher.IMPORT_STACK.equals(offered.get(0))&&GLauncher.RUN_STANDALONE.equals(offered.get(1)),"offered: import, run as an application: "+offered);
		check(LauncherStore.get().recentItems().get(0).isApp()&&LauncherStore.identity(LauncherStore.get().recentItems().get(0).file()).equals(LauncherStore.identity(standalone)),"the stand-alone stack heads the history as a program");
		MacApp68k self=MacApp68k.runningFrom(standalone);
		self.requestQuit();waitFor(()->self.finished,"the stand-alone stack quits");Thread.sleep(300);
		GLauncher.openerChoiceForTest=choices->{throw new AssertionError("a stand-alone stack listed as a program opens without asking");};
		javax.swing.SwingUtilities.invokeAndWait(()->GLauncher.instance.open(standalone));
		waitFor(()->MacApp68k.runningFrom(standalone)!=null&&MacApp68k.runningFrom(standalone).toolbox!=null,"from the history it runs again without asking");
		MacApp68k self2=MacApp68k.runningFrom(standalone);
		self2.requestQuit();waitFor(()->self2.finished,"it quits again");Thread.sleep(300);
		// a plain stack when a HyperCard is known: import or open it in HyperCard in the VM
		File hyperCard=DocumentOpenersTest.program(appDir,"LauncherHyperCard","WILD","APPL","STAK");
		LauncherStore.get().addToDock(hyperCard);
		File plain=new File(appDir,"Plain Stack");Files.write(plain.toPath(),stak);
		GLauncher.openerChoiceForTest=choices->{offered.clear();offered.addAll(choices);return hyperCard;};
		javax.swing.SwingUtilities.invokeAndWait(()->{GLauncher.instance.refresh();try{GLauncher.instance.dropOnWindow(Collections.singletonList(plain));}catch(Exception e){throw new RuntimeException(e);}});
		waitFor(()->MacApp68k.runningFrom(hyperCard)!=null&&MacApp68k.runningFrom(hyperCard).toolbox!=null,"the stack opens in HyperCard in the VM");
		check(offered.size()==2&&GLauncher.IMPORT_STACK.equals(offered.get(0))&&hyperCard.equals(offered.get(1)),"offered: import, HyperCard: "+offered);
		MacApp68k hc=MacApp68k.runningFrom(hyperCard);
		check(hc.documents.contains(plain),"the stack is HyperCard's document");
		hc.requestQuit();waitFor(()->hc.finished,"HyperCard quits");Thread.sleep(300);
		GLauncher.openerChoiceForTest=choices->null;
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnWindow(Collections.singletonList(plain));}catch(Exception e){throw new RuntimeException(e);}});
		Thread.sleep(800);
		check(MacApp68k.runningFrom(hyperCard)==null&&onEdt(()->!PCARD.pc.isVisible()),"cancelling the stack chooser opens nothing");
		LauncherStore.get().removeFromDock(hyperCard);
		GLauncher.openerChoiceForTest=null;
		Thread.sleep(300);

		check(!PCARD.exiting,"nothing quit");
		// a real archive (LHA, made with jLHA's own encoder) holding a stack: expanded beside itself on the host by HyperZebra's
		// expanders (MacArchives), and the one stack in it opens
		java.util.Map<String,byte[]> probeFiles=new java.util.LinkedHashMap<String,byte[]>();
		try(java.util.stream.Stream<Path> walk=Files.walk(main)){
			for(Path p:(Iterable<Path>)walk.filter(Files::isRegularFile)::iterator)
				probeFiles.put("Probe.hzb"+File.separator+main.relativize(p).toString(),Files.readAllBytes(p));
		}
		File lzh=new File(appDir,"Probe Stack.lzh");Files.write(lzh.toPath(),MacArchivesTest.lha(probeFiles,(byte)'U'));
		final File expandedStack=new File(appDir,"Probe.hzb").getCanonicalFile();
		javax.swing.SwingUtilities.invokeAndWait(()->{try{GLauncher.instance.dropOnWindow(Collections.singletonList(lzh));}catch(Exception e){throw new RuntimeException(e);}});
		// (a .hzb folder's stack file is the _stack.xml in it)
		try{waitFor(()->PCARD.pc.stack!=null&&PCARD.pc.stack.file!=null&&canonical(PCARD.pc.stack.file).toPath().startsWith(expandedStack.toPath())&&TTalk.idle,"a dropped archive holding a stack is expanded and the stack opens");}
		catch(AssertionError e){throw new AssertionError(e.getMessage()+" (stack "+(PCARD.pc.stack==null?null:PCARD.pc.stack.file)+", "+java.util.Arrays.toString(appDir.list())+")");}
		check(expandedStack.isDirectory()&&new File(lzh.getPath()).isFile(),"the stack came out beside the archive, which stays");
		System.out.println("LauncherFlowTest passed");
		System.exit(0);
	}
}
