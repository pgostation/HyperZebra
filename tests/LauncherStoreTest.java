import java.io.File;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;

/**
 * The launcher's memory (LauncherStore): the history keeps one entry per file, newest first, at most 500; a missing
 * file stays listed; documents opened in a program are listed once each with that program (the dock's per-program list
 * shows at most 10 of them); the dock order and the per-program settings survive a round trip through the file;
 * removing history entries leaves the dock and the settings alone; self-extracting archives are never listed. Headless.
 */
public class LauncherStoreTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	/** A program file: CODE 0 and 1 in its resource fork (their contents do not matter here). */
	static File program(File f) throws Exception {
		Files.write(f.toPath(),new byte[0]);
		ResourceFile68k rf=new ResourceFile68k(f);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,new byte[16]));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,new byte[]{0,0,0,1,0x4e,0x75}));
		rf.write();return f.getCanonicalFile();
	}

	static File canonical(File f) throws Exception {return f==null?null:f.getCanonicalFile();}

	/**
	 * A games folder moved to an external disk: pointing one program at its new place (Locate…) brings along its dock
	 * button, its settings (speed, keys, colours, the folders it was allowed to use), the documents it opened, the file
	 * types it opens - and, the folder having moved as a whole, the other entries of that folder found at the same place.
	 */
	static void relocation() throws Exception {
		File root=Files.createTempDirectory("hz-relocate").toFile();
		File oldGames=new File(root,"Old Disk/Games"),newGames=new File(root,"External/Archive/Games");
		File oldRunner=new File(oldGames,"Lode Runner/Lode Runner"),oldLevels=new File(oldGames,"Lode Runner/My Levels"),oldTetris=new File(oldGames,"Tetris/Tetris");
		oldRunner.getParentFile().mkdirs();oldTetris.getParentFile().mkdirs();program(oldRunner);program(oldTetris);Files.write(oldLevels.toPath(),new byte[]{1});
		LauncherStore store=new LauncherStore(new File(root,"launcher.properties"));
		store.recordOpened(oldRunner,LauncherStore.KIND_APP);store.recordOpened(oldTetris,LauncherStore.KIND_APP);
		store.addToDock(oldRunner);store.addToDock(oldTetris);
		store.recordDocument(oldRunner,oldLevels);
		AppSettings s=new AppSettings();s.mips=8.0;s.modifierKeys="157:2,18:2,17:2";s.depth=8;
		s.grants.add("write\t"+canonical(new File(oldGames,"Lode Runner")).getPath());
		store.putSettings(oldRunner,s);
		AppSettings ts=new AppSettings();ts.depth=4;store.putSettings(oldTetris,ts);
		store.setOpenerFor(ResourceFile68k.fourcc("LVLS"),oldRunner);
		// the folder moves to another disk
		newGames.getParentFile().mkdirs();
		check(oldGames.renameTo(newGames),"the folder moved");
		File newRunner=new File(newGames,"Lode Runner/Lode Runner"),newLevels=new File(newGames,"Lode Runner/My Levels"),newTetris=new File(newGames,"Tetris/Tetris");
		LauncherStore.Item missing=null;for(LauncherStore.Item it:store.recentItems())if(it.path.equals(canonical(oldRunner).getPath())||it.file().getName().equals("Lode Runner"))missing=it;
		check(missing!=null&&!missing.exists(),"the moved program is missing from its old place");
		int changed=store.relocate(missing,newRunner);
		check(changed>=5,"several references followed ("+changed+")");
		AppSettings moved=store.settingsFor(newRunner);
		check(moved!=null&&moved.mips==8.0&&"157:2,18:2,17:2".equals(moved.modifierKeys)&&moved.depth==8,"the speed, the keys and the colours follow the program");
		check(moved!=null&&moved.grants.size()==1&&moved.grants.get(0).endsWith(canonical(new File(newGames,"Lode Runner")).getPath()),"the folder it was allowed to use follows: "+(moved==null?null:moved.grants));
		check(store.isInDock(newRunner)&&!store.isInDock(oldRunner),"the dock button follows");
		check(store.documentsOf(newRunner).size()==1&&store.documentsOf(newRunner).get(0).equals(canonical(newLevels)),"its documents follow, with the program they open in");
		check(canonical(newRunner).equals(store.openerFor(ResourceFile68k.fourcc("LVLS"))),"the file type it opens follows");
		check(store.isInDock(newTetris)&&store.settingsFor(newTetris)!=null&&store.settingsFor(newTetris).depth==4,"the other program of the moved folder follows too");
		boolean tetrisFound=false;for(LauncherStore.Item it:store.recentItems())if(it.file().equals(canonical(newTetris)))tetrisFound=it.exists();
		check(tetrisFound,"...in the history as well");
		// a program set up afresh at the new place before the user pointed at it keeps its own choices and gains the rest
		File other=new File(root,"Other/Game");other.getParentFile().mkdirs();program(other);
		store.recordOpened(other,LauncherStore.KIND_APP);AppSettings os=new AppSettings();os.mips=2.0;os.depth=1;store.putSettings(other,os);
		File otherMoved=new File(root,"Moved/Game");otherMoved.getParentFile().mkdirs();check(other.renameTo(otherMoved),"moved");
		AppSettings fresh=new AppSettings();fresh.depth=16;store.putSettings(otherMoved,fresh);
		check(store.relocate(other,otherMoved)>0,"a dock-style relocate by the old path");
		AppSettings merged=store.settingsFor(otherMoved);
		check(merged.depth==16&&merged.mips==2.0,"the new place's own setting stays, the old ones fill the rest");
		// the saved grants and the read-only choice are read back
		AppSettings ro=store.settingsFor(newRunner);ro.readOnly=Boolean.TRUE;store.putSettings(newRunner,ro);store.write();
		LauncherStore back=new LauncherStore(new File(root,"launcher.properties"));back.load();
		AppSettings rb=back.settingsFor(newRunner);
		check(rb!=null&&Boolean.TRUE.equals(rb.readOnly)&&rb.grants.equals(moved.grants),"read-only and the allowed folders are read back");
		back.removeGrant(newRunner,rb.grants.get(0));
		check(back.settingsFor(newRunner).grants.isEmpty(),"an allowed folder can be removed");
	}

	/**
	 * A launcher.properties written over by something else (a test once put "before" in the user's own) comes back from
	 * the backup the last good load made, instead of an empty store saved over everything; the bad file is kept aside.
	 */
	static void damagedStoreFallsBackOnBackup() throws Exception {
		File root=Files.createTempDirectory("hz-launcher-backup").toFile();
		File storeFile=new File(root,"launcher.properties"),app=new File(root,"Game");program(app);
		LauncherStore store=new LauncherStore(storeFile);
		store.recordOpened(app,LauncherStore.KIND_APP);store.addToDock(app);store.write();
		LauncherStore first=new LauncherStore(storeFile);first.load();
		check(first.backupFile().isFile(),"a store with something in it is backed up when loaded");
		Files.write(storeFile.toPath(),"before\n".getBytes(StandardCharsets.UTF_8));
		LauncherStore second=new LauncherStore(storeFile);second.load();
		check(second.isInDock(app)&&!second.recentItems().isEmpty(),"a file that is not the launcher's: dock and history come back from the backup");
		check(new String(Files.readAllBytes(second.damagedFile().toPath()),StandardCharsets.UTF_8).equals("before\n"),"the bad file is kept aside");
		LauncherStore third=new LauncherStore(storeFile);third.load();
		check(third.isInDock(app),"the restored store is written back");
		check(storeFile.delete(),"delete the store");
		LauncherStore fourth=new LauncherStore(storeFile);fourth.load();
		check(fourth.isInDock(app),"a missing file also comes back from the backup");
		LauncherStore empty=new LauncherStore(new File(root,"none.properties"));empty.write();empty.load();
		check(!empty.backupFile().exists(),"an empty store makes no backup");
	}

	public static void main(String[] args) throws Exception {
		damagedStoreFallsBackOnBackup();
		File dir=Files.createTempDirectory("hz-launcher").toFile();
		File storeFile=new File(dir,"launcher.properties");
		File appA=new File(dir,"App A"),appB=new File(dir,"App B"),stackFolder=new File(dir,"Story.hzb"),doc=new File(dir,"letter.txt");
		Files.write(appA.toPath(),new byte[]{1});Files.write(appB.toPath(),new byte[]{1});stackFolder.mkdir();Files.write(doc.toPath(),"hi".getBytes());
		File stackXml=new File(stackFolder,"_stack.xml");Files.write(stackXml.toPath(),"<stack/>".getBytes());

		LauncherStore store=new LauncherStore(storeFile);
		store.recordOpened(appA,LauncherStore.KIND_APP);
		Thread.sleep(2);
		store.recordOpened(stackXml,LauncherStore.KIND_STACK); // the _stack.xml stands for its folder
		Thread.sleep(2);
		store.recordOpened(appA,LauncherStore.KIND_APP); // opened again: to the front, still one entry
		List<LauncherStore.Item> items=store.recentItems();
		check(items.size()==2,"one entry per file ("+items.size()+")");
		check(items.get(0).isApp()&&items.get(0).file().equals(appA.getCanonicalFile()),"the file opened last comes first");
		check(items.get(1).path.equals(stackFolder.getCanonicalPath()),"a folder stack is listed by its folder: "+items.get(1).path);
		check(items.get(1).name().equals("Story"),"the .hzb extension is not part of the name: "+items.get(1).name());
		// a name off a Mac disk, where the handakuten is a combining mark of its own: the label composes it
		File decomposed=new File(dir,"\u30b9\u30d8\u309a\u30eb.hzb");decomposed.mkdir();
		check(StackFiles.displayName(decomposed).equals("\u30b9\u30da\u30eb"),"a decomposed name is drawn composed: "+StackFiles.displayName(decomposed));

		check(store.recentStacks(10).size()==1&&store.recentStacks(10).get(0).path.equals(stackFolder.getCanonicalPath()),"recentStacks lists only stacks");

		int opens=LauncherStore.MAX_RECENT+10;
		for(int i=0;i<opens;i++){File f=new File(dir,"S"+i);Files.write(f.toPath(),new byte[]{1});store.recordOpened(f,LauncherStore.KIND_STACK);}
		check(store.recentItems().size()==LauncherStore.MAX_RECENT,"the history stops at "+LauncherStore.MAX_RECENT+" ("+store.recentItems().size()+")");
		check(store.recentItems().get(0).name().equals("S"+(opens-1)),"the newest survives the cut");
		check(store.recentItems().get(LauncherStore.MAX_RECENT-1).name().equals("S10"),"the oldest entries beyond the limit are dropped");
		store.write();
		LauncherStore fullHistory=new LauncherStore(storeFile);fullHistory.load();
		check(fullHistory.recentItems().size()==LauncherStore.MAX_RECENT&&fullHistory.recentItems().get(0).name().equals("S"+(opens-1)),"the expanded history survives a round trip");
		LauncherStore documentHistory=new LauncherStore(new File(dir,"documents.properties"));
		for(int i=0;i<opens;i++){File d=new File(dir,"history-doc"+i);Files.write(d.toPath(),new byte[]{1});documentHistory.recordDocument(appA,d);}
		check(documentHistory.recentItems().size()==LauncherStore.MAX_RECENT&&documentHistory.recentItems().get(0).name().equals("history-doc"+(opens-1))&&documentHistory.recentItems().get(LauncherStore.MAX_RECENT-1).name().equals("history-doc10"),"the expanded document history keeps the newest entries up to the limit");
		documentHistory.write();
		LauncherStore fullDocuments=new LauncherStore(new File(dir,"documents.properties"));fullDocuments.load();
		check(fullDocuments.recentItems().size()==LauncherStore.MAX_RECENT&&fullDocuments.recentItems().get(LauncherStore.MAX_RECENT-1).name().equals("history-doc10"),"the expanded document history survives a round trip");
		store.clearRecentStacks();
		check(store.recentItems().isEmpty(),"clearing the stacks (the File menu) leaves no stack behind");

		store.addToDock(appB);store.addToDock(appA);store.addToDock(stackFolder);store.addToDock(appA); // registered once
		check(store.dockItems().size()==3,"a file is registered once ("+store.dockItems().size()+")");
		check(store.dockItems().get(0).equals(appB.getCanonicalFile())&&store.dockItems().get(2).equals(stackFolder.getCanonicalFile()),"the dock keeps its order");
		check(store.isInDock(appA)&&!store.isInDock(doc),"isInDock");
		store.moveInDock(stackFolder,0);
		check(store.dockItems().get(0).equals(stackFolder.getCanonicalFile()),"moveInDock");

		AppSettings s=new AppSettings();s.depth=8;s.screenSize="640x480";s.screenScale=2;s.screenTopLeft=Boolean.TRUE;s.realSpeed=Boolean.FALSE;s.controlKeys=Boolean.FALSE;
		store.putSettings(appA,s);
		store.recordDocument(appA,doc);
		for(int i=0;i<12;i++){File d=new File(dir,"doc"+i+".txt");Files.write(d.toPath(),new byte[]{1});store.recordDocument(appA,d);}
		store.recordDocument(appA,doc); // opened again: first, once
		check(store.documentsOf(appA).size()==LauncherStore.MAX_DOCUMENTS,"a program's documents stop at "+LauncherStore.MAX_DOCUMENTS+" ("+store.documentsOf(appA).size()+")");
		check(store.documentsOf(appA).get(0).equals(doc.getCanonicalFile()),"the document opened last comes first");
		check(store.settingsFor(appB)==null,"a program without settings has none");
		// the document history: every document once, with the program that opened it last, among the programs and stacks
		int docsInHistory=0;for(LauncherStore.Item it:store.recentItems())if(it.isDocument())docsInHistory++;
		check(docsInHistory==13,"the history lists every document ("+docsInHistory+")");
		check(store.recentItems().get(0).isDocument()&&store.recentItems().get(0).file().equals(doc.getCanonicalFile())&&store.recentItems().get(0).appFile().equals(appA.getCanonicalFile()),"the newest entry is the document with its program");
		store.recordDocument(appB,doc); // opened in another program: still one entry, now with that program
		docsInHistory=0;for(LauncherStore.Item it:store.recentItems())if(it.isDocument())docsInHistory++;
		check(docsInHistory==13&&store.recentItems().get(0).appFile().equals(appB.getCanonicalFile()),"a document opened elsewhere keeps one entry, with the last program");
		check(store.documentsOf(appB).size()==1&&store.documentsOf(appA).size()==LauncherStore.MAX_DOCUMENTS&&!store.documentsOf(appA).contains(doc.getCanonicalFile()),"the per-program lists follow");
		store.recordOpened(appA,LauncherStore.KIND_APP);
		store.recordOpened(appB,LauncherStore.KIND_APP);
		check(store.recentItems().get(0).isApp()&&store.recentItems().get(1).isApp()&&store.recentItems().get(2).isDocument(),"programs, stacks and documents are listed together, newest first");
		store.remove(store.recentItems().get(1)); // appA out of the history
		check(store.recentItems().size()==14&&store.isInDock(appA)&&store.settingsFor(appA)!=null,"removing a history entry keeps the dock and the settings ("+store.recentItems().size()+")");
		store.remove(store.recentItems().get(1)); // the document out of the history
		docsInHistory=0;for(LauncherStore.Item it:store.recentItems())if(it.isDocument())docsInHistory++;
		check(docsInHistory==12&&store.documentsOf(appB).isEmpty(),"removing a document drops it from its program's list too");
		List<LauncherStore.Item> several=new java.util.ArrayList<LauncherStore.Item>(store.recentItems().subList(0,3)); // a program and two documents, selected together
		store.removeAll(several);
		check(store.recentItems().size()==10&&java.util.Collections.disjoint(store.recentItems(),several)&&store.isInDock(appB),"removing several history entries at once ("+store.recentItems().size()+")");
		store.clearRecent();
		check(store.recentItems().isEmpty()&&store.dockItems().size()==3&&store.settingsFor(appA).depth==8,"clearing the history keeps the dock and the settings");
		check(store.documentsOf(appA).isEmpty(),"clearing the history clears the documents too");
		for(int i=0;i<3;i++)store.recordDocument(appA,new File(dir,"doc"+i+".txt"));

		// a moved file: the entry stays and can be pointed at the new place
		File moved=new File(dir,"App B moved");Files.write(moved.toPath(),new byte[]{1});
		store.recordOpened(appB,LauncherStore.KIND_APP);
		appB.delete();
		LauncherStore.Item gone=store.recentItems().get(0);
		check(!gone.exists(),"a deleted file stays in the history as missing");
		store.relocate(gone,moved);
		check(store.recentItems().get(0).exists()&&store.recentItems().get(0).file().equals(moved.getCanonicalFile()),"relocate points the entry at the moved file");

		// round trip through the file (the store writes only when enabled; write() directly here)
		store.write();
		check(storeFile.isFile(),"the file is written");
		LauncherStore again=new LauncherStore(storeFile);again.load();
		check(again.recentItems().size()==4&&again.recentItems().get(0).isApp()&&again.recentItems().get(0).file().equals(moved.getCanonicalFile()),"the history is read back");
		check(again.dockItems().size()==3&&again.dockItems().get(0).equals(stackFolder.getCanonicalFile()),"the dock is read back in order");
		// the dock's tabs: the first is the dock of earlier versions (dock.N), and the only one on show while the tabs are off
		File tabsFile=new File(dir,"tabs.properties");Files.copy(storeFile.toPath(),tabsFile.toPath());
		LauncherStore tabs=new LauncherStore(tabsFile);tabs.load();
		int games=tabs.addDockTab("Games");
		check(tabs.dockTabs().size()==2&&tabs.dockItems().size()==3,"a new tab leaves the dock as it is while the tabs are off");
		tabs.setDockTabsShown(true);tabs.selectDockTab(games);
		check(tabs.dockItems().isEmpty()&&!tabs.isInDock(appA),"the selected tab shows its own items");
		tabs.addToDock(appA);tabs.moveToDockTab(stackFolder,0,games,0);
		check(tabs.dockItems().size()==2&&tabs.dockItems().get(0).equals(stackFolder.getCanonicalFile())&&tabs.dockItems(0).size()==2&&!tabs.isInDockTab(stackFolder,0),"an item moves from one tab into another at a place");
		check(tabs.isInDockTab(appA,0)&&tabs.isInDockTab(appA,games)&&tabs.allDockItems().size()==3,"an item can be in several tabs; allDockItems has it once");
		tabs.renameDockTab(games,"  Games 2 ");tabs.renameDockTab(games," ");tabs.setDockTabColor(games,0x3A78D2);tabs.addDockTab("Empty");
		tabs.moveDockTab(games,0);
		check(tabs.selectedDockTab()==0&&"Games 2".equals(tabs.dockTabs().get(0).name)&&tabs.dockTabs().get(1).name==null,"moving a tab keeps it selected; an empty name is not taken");
		tabs.write();
		LauncherStore tabsBack=new LauncherStore(tabsFile);tabsBack.load();
		List<LauncherStore.DockTab> back3=tabsBack.dockTabs();
		check(back3.size()==3&&"Games 2".equals(back3.get(0).name)&&back3.get(0).color==0x3A78D2&&back3.get(1).color==null&&"Empty".equals(back3.get(2).name)&&tabsBack.selectedDockTab()==0,"the tabs are read back with their names, colours and selection");
		check(tabsBack.dockItems(0).size()==2&&tabsBack.dockItems(1).size()==2&&tabsBack.dockItems(2).isEmpty()&&tabsBack.dockItems().equals(tabsBack.dockItems(0)),"each tab's items are read back; with the tabs off the dock is the first tab");
		tabsBack.setDockTabsShown(true);tabsBack.selectDockTab(2);tabsBack.removeDockTab(1);
		check(tabsBack.dockTabs().size()==2&&tabsBack.selectedDockTab()==1&&"Empty".equals(tabsBack.dockTabs().get(1).name),"deleting a tab before the selected one keeps the selection on its tab");
		tabsBack.removeDockTab(1);tabsBack.removeDockTab(0);
		check(tabsBack.dockTabs().size()==1&&tabsBack.selectedDockTab()==0,"the last tab is never deleted");
		AppSettings back=again.settingsFor(appA);
		check(back!=null&&back.depth==8&&"640x480".equals(back.screenSize)&&back.screenScale==2&&Boolean.TRUE.equals(back.screenTopLeft)&&Boolean.FALSE.equals(back.realSpeed)&&Boolean.FALSE.equals(back.controlKeys)&&back.wideDialogs==null,"the settings are read back, unset ones stay unset");
		check(again.recentItems().size()==4&&again.documentsOf(appA).size()==3&&again.documentsOf(appA).get(0).equals(new File(dir,"doc2.txt").getCanonicalFile()),"the documents are read back in order with their program");
		// the speed: a preset or a typed rate in tenths of a MIPS, read back as written; old whole-number rates still read
		AppSettings sp=new AppSettings();
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET+GAppSettingsDialog.SPEED_MIPS.length,12.34,sp);
		check(sp.mips==12.3&&sp.realSpeed==null&&GAppSettingsDialog.speedChoice(sp)==GAppSettingsDialog.SPEED_PRESET+GAppSettingsDialog.SPEED_MIPS.length,"a typed rate is a custom speed in tenths");
		again.putSettings(appA,sp);again.write();
		LauncherStore third=new LauncherStore(storeFile);third.load();
		check(third.settingsFor(appA).mips==12.3,"a custom rate is read back");
		AppSettings classic=new AppSettings();
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET,0,classic);
		check(classic.mips==2.0&&"2".equals(LauncherStore.mipsText(classic.mips))&&GAppSettingsDialog.speedChoice(classic)==GAppSettingsDialog.SPEED_PRESET,"the Classic preset is still stored as 2");
		AppSettings real=new AppSettings();
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET+5,0,real);
		check(Boolean.TRUE.equals(real.realSpeed)&&real.mips==null&&GAppSettingsDialog.speedChoice(real)==GAppSettingsDialog.SPEED_PRESET+5,"the real-Macintosh preset stays realSpeed=true");
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_UNLIMITED,0,real);
		check(Boolean.FALSE.equals(real.realSpeed)&&GAppSettingsDialog.speedChoice(real)==GAppSettingsDialog.SPEED_UNLIMITED,"unlimited");
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_FOLLOW,0,real);
		check(real.isEmpty()&&GAppSettingsDialog.speedChoice(real)==GAppSettingsDialog.SPEED_FOLLOW,"following the VM clears the speed");
		// dropping every override keeps the documents
		again.putSettings(appA,new AppSettings());
		check(again.settingsFor(appA)==null&&again.documentsOf(appA).size()==3,"clearing the overrides keeps the documents");

		// a file written before the document history (per-program "app.N.doc.M" lists) seeds it, undated
		Properties old=new Properties();
		old.setProperty("recent.count","0");old.setProperty("dock.count","0");old.setProperty("app.count","1");
		old.setProperty("app.0.path",appA.getCanonicalPath());old.setProperty("app.0.doc.count","2");
		old.setProperty("app.0.doc.0",doc.getCanonicalPath());old.setProperty("app.0.doc.1",new File(dir,"doc1.txt").getCanonicalPath());
		File oldFile=new File(dir,"old.properties");
		try(Writer w=new OutputStreamWriter(Files.newOutputStream(oldFile.toPath()),StandardCharsets.UTF_8)){old.store(w,"");}
		LauncherStore migrated=new LauncherStore(oldFile);migrated.load();
		check(migrated.recentItems().size()==2&&migrated.recentItems().get(0).isDocument()&&migrated.recentItems().get(0).lastUsed==0&&migrated.documentsOf(appA).size()==2&&migrated.documentsOf(appA).get(0).equals(doc.getCanonicalFile()),"the old per-program lists become the document history");

		// self-extracting archives are run once to unpack: neither they nor documents "opened" in them are listed
		File seaDir=new File(dir,"sea");seaDir.mkdir();
		File seaByName=new File(seaDir,"Game 1.0.sea.bin"),seaByCreator=new File(seaDir,"Game Installer");
		Files.write(seaByName.toPath(),new byte[]{1});Files.write(seaByCreator.toPath(),new byte[]{1});
		byte[] fi=new byte[32];System.arraycopy("APPLaust".getBytes(StandardCharsets.US_ASCII),0,fi,0,8);
		Files.write(new File(seaDir,"._Game Installer").toPath(),ResourceFile68k.AppleDouble.build(new byte[0],fi));
		check(LauncherStore.isSelfExtracting(seaByName)&&LauncherStore.isSelfExtracting(seaByCreator)&&!LauncherStore.isSelfExtracting(appA),"self-extracting archives are known by name or creator");
		LauncherStore seaStore=new LauncherStore(new File(seaDir,"launcher.properties"));
		seaStore.recordOpened(appA,LauncherStore.KIND_APP);
		check(seaStore.recordOpened(seaByName,LauncherStore.KIND_APP)==null&&seaStore.recordOpened(seaByCreator,LauncherStore.KIND_APP)==null,"a self-extracting archive is not recorded");
		check(seaStore.recordDocument(seaByCreator,doc)==null,"nor a document opened in one");
		check(seaStore.recentItems().size()==1&&seaStore.recentItems().get(0).file().equals(appA.getCanonicalFile()),"the history lists the program alone");
		Properties withSea=new Properties();
		withSea.setProperty("recent.count","2");
		withSea.setProperty("recent.0.path",seaByCreator.getCanonicalPath());withSea.setProperty("recent.0.kind",LauncherStore.KIND_APP);
		withSea.setProperty("recent.1.path",appA.getCanonicalPath());withSea.setProperty("recent.1.kind",LauncherStore.KIND_APP);
		withSea.setProperty("doc.count","1");withSea.setProperty("doc.0.path",doc.getCanonicalPath());withSea.setProperty("doc.0.app",seaByName.getCanonicalPath());
		File seaFile=new File(seaDir,"old-sea.properties");
		try(Writer w=new OutputStreamWriter(Files.newOutputStream(seaFile.toPath()),StandardCharsets.UTF_8)){withSea.store(w,"");}
		LauncherStore cleaned=new LauncherStore(seaFile);cleaned.load();
		check(cleaned.recentItems().size()==1&&cleaned.recentItems().get(0).file().equals(appA.getCanonicalFile()),"self-extracting archives recorded earlier leave the history");

		// a Mac OS 9 package (DragThing 4.5's "DragThing.app"): the folder stands for the program in Contents/MacOS, named by
		// CFBundleExecutable in Info-macos.plist, else like the package; the launcher registers and lists the program itself
		File pkg=new File(dir,"Dock Tool.app"),macOS=new File(pkg,"Contents/MacOS");macOS.mkdirs();
		Files.write(new File(pkg,"Contents/Info-macos.plist").toPath(),("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"0.9\">\n<dict>\n"
			+"\t<key>CFBundleExecutable</key>\n\t<string>Tool</string>\n</dict>\n</plist>\n").getBytes(StandardCharsets.UTF_8));
		File tool=program(new File(macOS,"Tool"));Files.write(new File(macOS,"ReadMe").toPath(),"hi".getBytes());
		Files.write(new File(pkg,"Dock Tool").toPath(),new byte[0]); // the package's own alias to the program
		check(tool.equals(canonical(MacApp68k.packageProgram(pkg))),"a package runs the program its Info-macos.plist names: "+MacApp68k.packageProgram(pkg));
		check(LauncherStore.kindOf(pkg).equals(LauncherStore.KIND_APP),"a package is a program to the launcher");
		// a control panel ('cdev' -4064, no CODE 0) opens in a process of its own: a program to the launcher's history too
		File panel=new File(dir,"Panel");ResourceFile68k panelRes=new ResourceFile68k(panel);
		panelRes.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),ControlPanelHost68k.CPANEL_ID,"",0,new byte[]{0x4e,0x75}));panelRes.write();
		check(MacApp68k.isControlPanel(panel)&&LauncherStore.kindOf(panel).equals(LauncherStore.KIND_APP),"a control panel is a program to the launcher");
		store.addToDock(pkg);check(store.isInDock(tool),"a package put in the dock registers its program");
		File bare=new File(dir,"Plain.app"),bareMacOS=new File(bare,"Contents/MacOS");bareMacOS.mkdirs();
		program(new File(bareMacOS,"Other"));File plain=program(new File(bareMacOS,"Plain"));
		check(plain.equals(canonical(MacApp68k.packageProgram(bare))),"without a plist, the program named like the package");
		check(MacApp68k.packageProgram(stackFolder)==null&&MacApp68k.programOf(stackFolder).equals(stackFolder),"a stack folder is no package");
		File empty=new File(dir,"Empty.app");new File(empty,"Contents/MacOS").mkdirs();Files.write(new File(empty,"Contents/MacOS/Empty").toPath(),new byte[]{1});
		check(MacApp68k.packageProgram(empty)==null,"a package without a program the VM runs (Mach-O) is left alone");

		relocation();

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("LauncherStoreTest passed");
	}
}
