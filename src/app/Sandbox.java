import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * The permission gate between hosted code (HyperTalk scripts, XCMDs, 68K programs) and this computer.
 *
 * System 7.5 had no such gate: a stack or a program could read, write and delete any file, open any network
 * connection and launch anything. Here every file request names who asks (the program or the stack) and what it wants,
 * at one of three levels - reading (and listing, running), changing (writing, renaming, creating) or deleting:
 * <ul>
 * <li>HyperZebra HD (the folder that holds the virtual System Folder, {@link AppPaths#stateDirectory}) is open to all, but
 *     for HyperZebra's own settings, which hosted code never touches, and the Home stack: everyone reads it (its scripts and
 *     resources are every stack's), changing it is asked for, because a script put there runs in every stack.</li>
 * <li>Opening a program gives that program alone its own folder to read, its own file to change (where classic programs
 *     keep their settings) and the documents it was opened with; new files may be created beside them, and those it
 *     made itself it may change and delete. Changing or deleting anything else that was there - the user's other
 *     documents in the same folder - is asked for.</li>
 * <li>A file the user picks in the program's Open or Save dialog (or drops on it) is that program's to change.</li>
 * <li>A program can be opened read-only ({@link #readOnlyNextLaunch}, or its Application Settings): then nothing outside
 *     HyperZebra HD may be changed by it except files the user picks in its Save dialog, and it is refused without a
 *     dialog; a read-only document is shown to the program as locked.</li>
 * <li>A program's code is guarded apart from all this, inside HyperZebra HD as well: {@link #allowProgramChange}.</li>
 * <li>Stacks are treated the same way, by stack: a stack's own bundle is its own, the folder around it is to read
 *     (their answers last for the session).</li>
 * </ul>
 * Answers are kept per requester: "this file only" for the session, "its folder and below" (at the level asked for)
 * also in the program's Application Settings, where the user can see and remove them ({@link LauncherStore}). Other
 * requests - the network, programs of this computer and AppleScript, the microphone - are asked for with a dialog and
 * remembered for the session. Deleted files are not lost: see {@link DeletedFiles}.
 *
 * {@code -Dhz.sandbox=allow} answers every request yes (unattended harnesses, the test suite) and {@code deny} answers
 * no; a headless run that would need a dialog is a denial. Tests plug in {@link #decider} instead of the dialog.
 */
final class Sandbox {
	/** What hosted code wants to do with a file or folder. */
	enum Access {
		READ("wants to read the file:"),WRITE("wants to write the file:"),READ_WRITE("wants to read and write the file:"),
		DELETE("wants to delete the file:"),LIST("wants to list the folder:"),EXECUTE("wants to run the program:"),
		CREATE("wants to create the file:");
		final String verb;
		Access(String verb){this.verb=verb;}
		boolean folder(){return this==LIST;}
		/** The level this needs. */
		Level level(){switch(this){case WRITE:case READ_WRITE:case CREATE:return Level.WRITE;case DELETE:return Level.DELETE;default:return Level.READ;}}
	}
	/** How far a grant goes: each level includes the ones before it. */
	enum Level{READ,WRITE,DELETE;
		boolean covers(Level need){return ordinal()>=need.ordinal();}
		/** As written in launcher.properties. */
		String key(){return name().toLowerCase(java.util.Locale.ROOT);}
		static Level parse(String s){for(Level l:values())if(l.key().equals(s))return l;return null;}
	}
	/** A request shown to the user (or to {@link #decider}). */
	static final class Request {
		final String requester,verb,subject,note;
		/** The file for a file request, null otherwise. */
		final File file;
		final Access access;
		Request(String requester,String verb,String subject,String note,File file,Access access){this.requester=requester;this.verb=verb;this.subject=subject;this.note=note;this.file=file;this.access=access;}
		@Override public String toString(){return requester+" "+verb+" "+subject;}
	}
	enum Answer{DENY,ALLOW_ONCE,ALLOW_FOLDER}
	static final String NET_CONNECT="wants to open a TCP connection to:",NET_LISTEN="wants to accept TCP connections on:",NET_UDP="wants to send and receive UDP packets on:",NET_LOOKUP="wants to look up the host name:",NET_APPLETALK="wants to join the AppleTalk network (LocalTalk over UDP) at:";
	static final String CHANGE_SCRIPTS="wants to change the scripts of the stack:",CHANGE_PROTECTION="wants to change the protection of the stack:",PASTE_INTO="wants to paste into the stack:";
	static final String RUN_PROGRAM=UiHost.SANDBOX_RUN_PROGRAM,RUN_APPLESCRIPT="wants to run an AppleScript:",USE_MICROPHONE="wants to record from the microphone.",OPEN_URL=UiHost.SANDBOX_OPEN_URL;
	/** An AI assistant's hz mcp connects to this app (LiveLink, LIVE-LINK-SPEC-ja.md) */
	static final String AI_CONNECT="wants to work as an AI assistant on:";
	/** It runs handlers and expressions in a stack open here (LiveRun: run_handler, evaluate) */
	static final String AI_RUN="wants to run handlers and expressions in the stack:";
	private static final String AI_RUN_NOTE="They run as when you click: what they change in cards, fields and globals is saved as your own play is, and the Script Editor's history does not take it back.";
	private static final String AI_RUN_HOME_NOTE="The Home stack's handlers keep your preferences and run in every stack. They run as when you click: what they change is saved as your own play is, and the Script Editor's history does not take it back.";
	/** It changes the cards and parts of a stack open here (LiveLinkTools: new_card, new_part, set_properties … LIVE-LINK-SPEC-ja.md §5.2) */
	static final String AI_EDIT="wants to change the cards and parts of the stack:";
	private static final String AI_EDIT_NOTE="Each change shows on the card at once and is saved as your own edits are. Edit ▸ Undo takes back a change to the card shown; a copy of the stack as it was is kept in Stack Backups first.";
	private static final String AI_EDIT_HOME_NOTE="The Home stack keeps your preferences and its handlers run in every stack. Each change shows at once and is saved as your own edits are. Edit ▸ Undo takes back a change to the card shown; a copy of the stack as it was is kept in Stack Backups first.";
	/** An AI assistant opens a stack, or makes one and opens it (LiveLinkTools; asked once a session per assistant and stack) */
	static final String AI_OPEN="wants to open a stack in HyperZebra:",AI_NEW_STACK="wants to make a new stack and open it in HyperZebra:";
	private static final String AI_OPEN_NOTE="It takes the place of the stack in front, as when you open a stack yourself (its changes are saved first).";
	/** An AI assistant changes a stack wholesale (LiveLinkTools; asked each time) */
	static final String AI_GODOT_IMPORT="wants to bring what was changed in a Godot project back into the stack:",AI_REVERT="wants to put the stack back as it was before an AI assistant first changed it:";
	private static final String AI_REOPEN_NOTE="The stack closes, takes the changes and opens again. A copy of it as it is now is kept in Stack Backups first.";
	private static final String AI_REVERT_NOTE="Everything changed since then goes, your own edits too. The stack closes and opens again; a copy of it as it is now is kept in Stack Backups first.";
	/** An AI assistant changes a stack's Individual Stack Settings (LiveLinkTools: set_stack_settings; asked once a session per assistant and stack) */
	static final String AI_SETTINGS="wants to change the Individual Stack Settings of the stack:";
	private static final String AI_SETTINGS_NOTE="They are kept on this computer for this stack, not in it, and apply at once (File ▸ Individual Stack Settings… shows them). The stack's access to files outside its folders is never changed this way.";
	/** An AI assistant installs a third-party extension on this computer (LiveLinkTools: install_extension; asked each time) */
	static final String AI_INSTALL="wants to install on this computer:";
	static final String AI_INSTALL_NOTE="An extension's scripts run in the stacks that use it. Anything outside the stack stays refused to it until you allow the permissions it asks for, the first time a stack uses it.";
	/** The dialogs asking the user open now (a live run's time limit waits while one is up: LiveRun) */
	private static final java.util.concurrent.atomic.AtomicInteger asking=new java.util.concurrent.atomic.AtomicInteger();
	static boolean asking(){return asking.get()>0;}

	/** Replaces the dialog when set (tests); a null result means "show the dialog". */
	static volatile java.util.function.Function<Request,Answer> decider;
	private static final java.util.prefs.Preferences prefs=preferences();
	private static java.util.prefs.Preferences preferences(){try{return java.util.prefs.Preferences.userNodeForPackage(Sandbox.class);}catch(Exception e){return null;}}
	/** {@code -Dhz.sandbox=allow}: no gate at all (test suites, unattended harnesses). */
	private static final boolean ALLOW_ALL="allow".equalsIgnoreCase(System.getProperty("hz.sandbox",""));
	/** -Dhz.nobrowser=true (unattended program checks): URLs a program asks to open never reach the host's browser, whatever -Dhz.sandbox says. */
	private static final boolean NO_BROWSER=Boolean.getBoolean("hz.nobrowser");
	/** The preference: off means every request is allowed silently (as System 7.5 did). */
	static volatile boolean enabled=prefs==null||prefs.getBoolean("confirmAccess",true);
	static void setEnabled(boolean on){enabled=on;try{if(prefs!=null)prefs.putBoolean("confirmAccess",on);}catch(Exception ignored){}}

	/** One permission: a file or a folder (with everything below it) at a level, for one requester or (null) for everyone. */
	static final class Grant {
		final String scope,path;final boolean subtree;final Level level;
		Grant(String scope,String path,boolean subtree,Level level){this.scope=scope;this.path=path;this.subtree=subtree;this.level=level;}
		boolean covers(String p,String requester){return (scope==null||scope.equals(requester))&&(subtree?under(p,path):p.equals(path));}
		@Override public String toString(){return (scope==null?"*":scope)+" "+level.key()+" "+path+(subtree?"/**":"");}
	}
	private static final List<Grant> grants=new java.util.concurrent.CopyOnWriteArrayList<Grant>();
	/** Requesters running read-only: they change nothing outside HyperZebra HD but what the user picks in their Save dialog. */
	private static final Set<String> readOnly=Collections.synchronizedSet(new HashSet<String>());
	/** Documents opened read-only, by requester (canonical paths): shown as locked, never written. */
	private static final java.util.Map<String,Set<String>> readOnlyDocuments=new java.util.concurrent.ConcurrentHashMap<String,Set<String>>();
	/** Files and folders each requester created itself this session (canonical paths): its own to change and delete. */
	private static final java.util.Map<String,Set<String>> created=new java.util.concurrent.ConcurrentHashMap<String,Set<String>>();
	private static final Set<String> deniedPaths=Collections.synchronizedSet(new HashSet<String>());
	private static final Set<String> allowedHosts=Collections.synchronizedSet(new HashSet<String>()),deniedHosts=Collections.synchronizedSet(new HashSet<String>());
	private static final Set<String> allowedOther=Collections.synchronizedSet(new HashSet<String>()),deniedOther=Collections.synchronizedSet(new HashSet<String>());
	/** Programs whose next launch is read-only (identity paths; the launcher's "Open Read-Only"). */
	private static final Set<String> readOnlyLaunches=Collections.synchronizedSet(new HashSet<String>());
	/** HyperZebra HD; found on first use so that {@code hz.state.dir} set later is honoured. */
	private static volatile List<String> builtInFolders;
	/** The Home stack's folder, wherever it is (canonical), or null: to read for all, asked for to change. */
	private static volatile String homeFolder;
	/** What holds the access policies and what guards Home (canonical): never hosted code's, whatever its policy says. */
	private static volatile List<String> hostOnly;
	private static List<String> builtInFolders(){
		List<String> roots=builtInFolders;
		if(roots==null){
			roots=new java.util.ArrayList<String>();
			List<String> own=new java.util.ArrayList<String>();
			own.add(canonical(new File(AppPaths.stateDirectory(),"launcher.properties")));
			own.add(canonical(new File(AppPaths.stateDirectory(),"launcher-appearance.properties")));
			own.add(canonical(new File(AppPaths.stateDirectory(),"launcher.properties.bak")));
			own.add(canonical(new File(AppPaths.stateDirectory(),"launcher.properties.damaged")));
			own.add(canonical(new File(AppPaths.stateDirectory(),LiveLink.FILE_NAME))); // the live link's port and token: for hz mcp alone
			own.add(canonical(new File(AppPaths.stateDirectory(),"."+LiveLink.FILE_NAME+".tmp"))); // (the same, while it is written)
			own.add(canonical(HomeGuard.folder()));
			own.add(canonical(ExtensionGuard.folder()));
			own.add(canonical(ExtensionStore.folder())); // the third-party stack extensions installed, their approvals and keys
			hostOnly=own;
			roots.add(canonical(AppPaths.stateDirectory()));
			roots.add(canonical(AppPaths.bootVolumeDirectory())); // the VM's startup disk: the same folder unless hz.state.dir moved the state
			File home=HomeStack.folder();homeFolder=home.isDirectory()?canonical(home):null;
			builtInFolders=roots;
		}
		return roots;
	}
	/** The Home stack folder was just created (HomeStack): find the built-in folders again on the next use. */
	static void forgetBuiltInFolders(){builtInFolders=null;}
	/** Whether {@code path} lies in HyperZebra HD and is not one of the places below, open to everyone. */
	static boolean isBuiltIn(File path){return openToAll(canonical(path));}
	private static boolean openToAll(String p){if(isHostOnly(p)||isHome(p))return false;for(String root:builtInFolders())if(under(p,root))return true;return false;}
	private static boolean isHome(String p){builtInFolders();String home=homeFolder;return home!=null&&under(p,home);}
	private static boolean isHostOnly(String p){builtInFolders();for(String own:hostOnly)if(under(p,own))return true;return false;}
	private Sandbox(){}

	// ------------------------------------------------------------------ per-program policy

	/** Requester names of stacks (their settings are Individual Stack Settings; the dialog says "this stack"). */
	private static final Set<String> stacks=Collections.synchronizedSet(new HashSet<String>());
	/** Requester name → the program's (or stack's) file, whose Application Settings hold its access policy and its saved grants. */
	private static final java.util.Map<String,File> apps=new java.util.concurrent.ConcurrentHashMap<String,File>();
	/** A Mac program starts (or a stack opens): its own access policy and saved grants apply to requests made under this name. */
	static void registerApp(String name,File file){
		if(name==null||file==null)return;
		apps.put(name,file);
		if(!LauncherStore.enabled)return;
		try{
			AppSettings s=LauncherStore.get().settingsFor(file);
			if(s!=null)for(String g:s.grants){Grant grant=parseSaved(name,g);if(grant!=null)addGrant(grant);}
		}catch(RuntimeException e){e.printStackTrace();}
	}
	/** "ask", "allow" or "deny" when the requester's program has its own policy, else null (follow the preference). */
	static String policyFor(String requester){
		File app=requester==null?null:apps.get(requester);
		if(app==null||!LauncherStore.enabled)return null;
		try{return LauncherStore.get().accessPolicyOf(LauncherStore.identity(app));}catch(RuntimeException e){return null;}
	}
	/** Requester names of programs run without the user (the expanders' installers): nobody is there to answer a dialog. */
	private static final Set<String> unattended=Collections.synchronizedSet(new HashSet<String>());
	/**
	 * The program under this name runs without the user (or no longer does): what it asks for outside HyperZebra HD and the
	 * folders it was given is refused without a dialog - an installer's alias on the desktop stays out of the user's own.
	 */
	static void runsUnattended(String requester,boolean on){if(requester==null)return;if(on)unattended.add(requester);else unattended.remove(requester);}
	/** The answer settled without asking: TRUE allow, FALSE deny, null = ask. */
	private static Boolean settled(String requester){
		if(requester!=null&&unattended.contains(requester)){System.err.println("[sandbox] refused (unattended): "+requester);return Boolean.FALSE;}
		String policy=policyFor(requester);
		if("allow".equals(policy))return Boolean.TRUE;
		if("deny".equals(policy))return Boolean.FALSE;
		if(policy==null&&!enabled)return Boolean.TRUE;
		return null;
	}

	// ------------------------------------------------------------------ granting

	private static void addGrant(Grant g){for(Grant old:grants)if(old.covers(g.path,g.scope)&&java.util.Objects.equals(old.scope,g.scope)&&old.level.covers(g.level)&&(old.subtree||!g.subtree))return;grants.add(g);}
	/** Gives {@code requester} (null: everyone) {@code level} on a file, or on a folder and everything below it. */
	static void grant(String requester,File path,boolean subtree,Level level){if(path!=null)addGrant(new Grant(requester,canonical(path),subtree,level));}
	private static File folderOf(File chosen){return chosen.isDirectory()&&!isStackBundle(chosen)?chosen:chosen.getAbsoluteFile().getParentFile();}

	/**
	 * A program starts from {@code program} with {@code documents}: its folder is its own to read (new files may be made
	 * there), the program file its own to change, the documents its own to change. Read-only - this launch
	 * ({@link #readOnlyNextLaunch}) or its Application Settings - changes nothing outside HyperZebra HD.
	 */
	static void programLaunched(String requester,File program,List<File> documents){
		if(requester==null||program==null)return;
		stacks.remove(requester);
		registerApp(requester,program);
		boolean ro=readOnlyLaunches.remove(LauncherStore.identity(program))||readOnlySetting(program);
		if(ro)readOnly.add(requester);else readOnly.remove(requester);
		File folder=program.getAbsoluteFile().getParentFile();
		if(folder!=null)grant(requester,folder,true,Level.READ);
		if(!ro)grant(requester,program,false,Level.WRITE);
		if(documents!=null)for(File d:documents)chosenByUser(requester,d,false);
	}
	/** Documents to be opened read-only by the program they are handed to next (the launcher's "Open Read-Only"). */
	private static final Set<String> readOnlyDocumentsNext=Collections.synchronizedSet(new HashSet<String>());
	/** The document is opened read-only by whichever program it is handed to next. */
	static void readOnlyDocumentNext(File document){if(document!=null)readOnlyDocumentsNext.add(canonical(document));}
	/** The program's next launch is read-only (the launcher's "Open Read-Only"). */
	static void readOnlyNextLaunch(File program){if(program!=null)readOnlyLaunches.add(LauncherStore.identity(program));}
	private static boolean readOnlySetting(File program){
		if(!LauncherStore.enabled)return false;
		try{AppSettings s=LauncherStore.get().settingsFor(program);return s!=null&&Boolean.TRUE.equals(s.readOnly);}catch(RuntimeException e){return false;}
	}
	/** Whether the requester runs read-only. */
	static boolean isReadOnly(String requester){return requester!=null&&readOnly.contains(requester);}

	/**
	 * The user picked {@code chosen} for {@code requester} (its Open or Save dialog, a drop, a launch with documents): the
	 * file is the requester's to change - a read-only requester only reads what it opens - and its folder to read.
	 * A picked folder (Standard File's folder choice, "answer folder") may be written into.
	 */
	static void chosenByUser(String requester,File chosen,boolean saving){
		if(chosen==null)return;
		if(chosen.isDirectory()&&!isStackBundle(chosen)){grant(requester,chosen,true,isReadOnly(requester)?Level.READ:Level.WRITE);return;}
		File folder=chosen.getAbsoluteFile().getParentFile();
		if(folder!=null)grant(requester,folder,true,Level.READ);
		if(!saving&&(isReadOnly(requester)||readOnlyDocumentsNext.remove(canonical(chosen)))){openReadOnly(requester,chosen);return;}
		grant(requester,chosen,isStackBundle(chosen),Level.DELETE);
	}
	/** A document opened read-only in the requester (the launcher's "Open Read-Only"): readable, shown as locked, never changed. */
	static void openReadOnly(String requester,File document){
		if(requester==null||document==null)return;
		grant(requester,document,false,Level.READ);
		File folder=document.getAbsoluteFile().getParentFile();if(folder!=null)grant(requester,folder,true,Level.READ);
		readOnlyDocuments.computeIfAbsent(requester,k->Collections.synchronizedSet(new HashSet<String>())).add(canonical(document));
	}
	/** Whether the requester must not change {@code path}: it runs read-only, or the document was opened read-only. */
	static boolean readOnlyFor(File path,String requester){
		if(path==null||requester==null||isBuiltIn(path))return false;
		String p=canonical(path);
		Set<String> docs=readOnlyDocuments.get(requester);
		if(docs!=null&&docs.contains(p))return true;
		if(!readOnly.contains(requester))return false;
		Level have=levelAt(p,requester);return have==null||!have.covers(Level.WRITE);
	}

	/** The user chose this file in one of HyperZebra's own dialogs: everyone may read its folder, and the file itself be used. */
	static void trust(File chosen){
		if(chosen==null)return;
		File folder=folderOf(chosen);
		if(folder!=null)grant(null,folder,true,Level.READ);
		if(!chosen.isDirectory()||isStackBundle(chosen))grant(null,chosen,isStackBundle(chosen),Level.DELETE);
	}
	static void trustAll(List<File> chosen){if(chosen!=null)for(File f:chosen)trust(f);}
	/**
	 * The folder of a stack that is open (it was chosen or allowed): a stack bundle (.hzb, or a folder holding _stack.xml)
	 * is the stack's own; any other folder is only to read.
	 */
	static void trustStackFolder(File folder){if(folder!=null)grant(null,folder,true,isStackFolder(folder)?Level.DELETE:Level.READ);}
	/**
	 * A stack opens from {@code path} (the user opened it, or a script went to it): the stack's bundle is its own, the
	 * folder around it is to read (and to make new files in), its other files are asked for - by stack, as for programs.
	 */
	static void stackOpened(File path){
		if(path==null)return;
		File f=path;if(f.getName().equals("_stack.xml")||f.getName().equals("toc.xml")){File p=f.getParentFile();if(p!=null)f=p;}
		// a stack file (.hzb ZIP): the file and its working folder are the stack's own, the folder around the file is to read
		File packed=StackBundle.isPacked(f)?f:StackBundle.packedOf(f);
		if(packed!=null){
			String requester=stackRequester(packed);
			stacks.add(requester);registerApp(requester,packed);
			File folder=StackBundle.folderOf(packed);if(folder!=null)grant(requester,folder,true,Level.DELETE);
			grant(requester,packed,false,Level.DELETE);
			File around=packed.getAbsoluteFile().getParentFile();if(around!=null)grant(requester,around,true,Level.READ);
			return;
		}
		String requester=stackRequester(f);
		// its Individual Stack Settings: the access policy, and the places allowed "and below" kept for its next opens
		if(isStackFolder(f)||f.isFile()){stacks.add(requester);registerApp(requester,f);}
		if(f.isDirectory()&&isStackFolder(f)){grant(requester,f,true,Level.DELETE);File around=f.getAbsoluteFile().getParentFile();if(around!=null)grant(requester,around,true,Level.READ);}
		else{grant(requester,f,false,Level.DELETE);File around=f.getAbsoluteFile().getParentFile();if(around!=null)grant(requester,around,true,Level.READ);}
	}
	private static boolean isStackBundle(File f){return f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb");}
	private static boolean isStackFolder(File f){return isStackBundle(f)||new File(f,"_stack.xml").isFile()||new File(f,"toc.xml").isFile()||StackBundle.isTextForm(f);}

	/** The requester made this file or folder: its own to change and delete for the rest of the session. */
	static void created(String requester,File path){
		if(requester==null||path==null)return;
		created.computeIfAbsent(requester,k->Collections.synchronizedSet(new HashSet<String>())).add(canonical(path));
	}
	/** Whether the requester made this file itself this session (DeletedFiles deletes those at once). */
	static boolean isCreatedBy(String requester,File path){
		Set<String> mine=requester==null?null:created.get(requester);
		return mine!=null&&mine.contains(canonical(path));
	}

	/** The highest level any grant gives {@code requester} on the canonical path, or null. */
	private static Level levelAt(String p,String requester){
		Level best=null;
		for(Grant g:grants)if(g.covers(p,requester)&&(best==null||g.level.ordinal()>best.ordinal()))best=g.level;
		Set<String> mine=requester==null?null:created.get(requester);
		if(mine!=null){synchronized(mine){for(String c:mine)if(under(p,c))return Level.DELETE;}}
		return best;
	}

	// ------------------------------------------------------------------ what is allowed

	/** True when {@code path} lies in HyperZebra HD or anyone may read it (a file the user chose in HyperZebra's own dialogs). */
	static boolean isAllowed(File path){
		if(path==null)return false;
		String p=canonical(path);
		if(openToAll(p)||isHome(p))return true;
		return !isHostOnly(p)&&levelAt(p,null)!=null;
	}
	/** True when {@code requester} may use {@code path} at {@code level} without asking. */
	static boolean isAllowed(File path,Level level,String requester){
		if(path==null)return false;
		String p=canonical(path);
		if(openToAll(p)||level==Level.READ&&isHome(p))return true;
		if(isHostOnly(p))return false;
		Level have=levelAt(p,requester);
		return have!=null&&have.covers(level);
	}
	private static boolean under(String path,String root){return path.equals(root)||path.startsWith(root.endsWith(File.separator)?root:root+File.separator);}
	static String canonical(File f){try{return f.getCanonicalPath();}catch(IOException e){return f.getAbsolutePath();}}

	// ------------------------------------------------------------------ requests

	/** Whether {@code path} may be used without asking: for lookups the program did not ask for by name (a desktop database
	 *  search walks the volumes), which must not raise a permission dialog. */
	static boolean allowedWithoutAsking(File path){return path!=null&&(!enabled||ALLOW_ALL||isAllowed(path));}
	static boolean allowedWithoutAsking(File path,String requester){return allowedWithoutAsking(path,Level.READ,requester);}
	/** Whether {@code requester} may use {@code path} at {@code level} with no dialog (its policy or the preference may also allow it). */
	static boolean allowedWithoutAsking(File path,Level level,String requester){
		if(path==null)return false;
		if(!enabled&&!isReadOnly(requester)||ALLOW_ALL||isAllowed(path,level,requester))return true;
		return "allow".equals(policyFor(requester))&&!readOnlyFor(path,requester);
	}
	/** The folders programs may use without asking (HyperZebra HD and the other built-in folders, the folders the user chose). */
	static List<File> allowedRoots(){return allowedRoots(null);}
	/** The folders {@code requester} may read without asking. */
	static List<File> allowedRoots(String requester){
		List<File> roots=new java.util.ArrayList<File>();for(String r:builtInFolders())roots.add(new File(r));
		for(Grant g:grants)if(g.subtree&&(g.scope==null||g.scope.equals(requester))){File f=new File(g.path);if(!roots.contains(f))roots.add(f);}
		return roots;
	}
	/**
	 * Whether {@code canonicalPath} is the application file of a program running in the VM: the user started it, and on a Mac
	 * every program may read another one's resources - AppleScript opens the target's file for its dictionary ('aete') when it
	 * compiles a tell block, and the Script Editor waited on a permission dialog for every application it scripted.
	 */
	private static boolean runningProgramFile(String canonicalPath){
		for(File f:runningPrograms.get())if(canonical(f).equals(canonicalPath))return true;
		return false;
	}
	/** The application files of the programs running in the VM (replaceable by tests). */
	static volatile java.util.function.Supplier<List<File>> runningPrograms=()->{
		List<File> files=new java.util.ArrayList<File>();
		for(MacApp68k app:MacApp68k.runningApplications())if(app.file!=null&&!app.finished)files.add(app.file);
		return files;};
	/** Asks for {@code access} to {@code path} unless it is already allowed; false when the user (or the policy) says no. */
	static boolean allowFile(File path,Access access,String requester){
		if(path==null)return false;
		Boolean capped=extensionCap(access==Access.EXECUTE?"programs":access.level()==Level.READ?"files.read":"files.write",null);
		if(capped!=null){if(!capped)return false;requester=StackExtensions.runningRequester();}
		if(ALLOW_ALL)return true;
		String p=canonical(path);
		File subject=new File(p);
		if(isHostOnly(p)){System.err.println("[sandbox] refused (HyperZebra's own): "+requester+" "+access+" "+p);return false;}
		boolean home=isHome(p);
		if(openToAll(p)||home&&access.level()==Level.READ)return true;
		if(access==Access.READ&&runningProgramFile(p))return true;
		// writing a file that is not there yet makes a new one
		if((access==Access.WRITE||access==Access.READ_WRITE)&&!subject.exists())access=Access.CREATE;
		Level need=access.level(),have=levelAt(p,requester);
		if(have!=null&&have.covers(need))return true;
		boolean ro=readOnlyFor(subject,requester);
		// a new file beside the ones it may read: the program's (or stack's) own from now on - nothing that was there changes
		if(access==Access.CREATE&&have!=null&&!ro&&!home){created(requester,subject);return true;}
		if(ro&&need!=Level.READ){System.err.println("[sandbox] refused (read-only): "+requester+" "+access+" "+p);return false;}
		Boolean settled=settled(requester);
		if(settled!=null){if(settled&&access==Access.CREATE)created(requester,subject);return settled;}
		String deniedKey=requester+"\0"+need+"\0"+p;
		if(deniedPaths.contains(deniedKey))return false;
		String note=home?HOME_NOTE:have!=null?"It may read this place but not change it.":"It is outside HyperZebra HD and the folders of the files you opened.";
		Answer a=decide(new Request(requester,access.verb,path.getAbsolutePath(),note,subject,access)); // shown as asked for, decided on the canonical path
		switch(a){
			case ALLOW_FOLDER:{
				File folder=access.folder()||subject.isDirectory()&&!isStackBundle(subject)?subject:subject.getAbsoluteFile().getParentFile();
				if(folder!=null){grant(requester,folder,true,need);remember(requester,folder,need);}
				if(access==Access.CREATE)created(requester,subject);
				return true;
			}
			case ALLOW_ONCE:grant(requester,subject,isStackBundle(subject),need);if(access==Access.CREATE)created(requester,subject);return true;
			default:deniedPaths.add(deniedKey);return false;
		}
	}
	private static final String HOME_NOTE="The Home stack's scripts run in every stack. Old stacks spread viruses this way: allow this only for an installation you started yourself.";
	/**
	 * A stack's handler changes what runs in another stack ({@code verb} says how, one of the CHANGE_ and PASTE_ texts,
	 * {@code target} names that stack, {@code detail} what changes): the {@link StackGuard}'s question, asked once a session.
	 */
	static boolean allowStackChange(String requester,String verb,String target,String detail){
		Boolean capped=extensionCap("stacks",null);
		if(capped!=null){if(!capped)return false;requester=StackExtensions.runningRequester();}
		if(ALLOW_ALL)return true;
		if(isReadOnly(requester))return false;
		Boolean settled=settled(requester);
		if(settled!=null)return settled;
		String key=requester+"\0"+verb+"\0"+target;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,verb,detail==null||detail.isEmpty()?target:target+"\n\n"+detail,target.equals(HOME_REQUESTER)?HOME_NOTE:STACK_NOTE,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}
	/**
	 * A program's code is about to change: resources of a code type going into {@code target}, or a program being replaced, moved
	 * or deleted. That is how the viruses of the classic Mac spread, and HyperZebra HD being open to all does not cover it. Free
	 * for a file the requester made (a linker's output, what an expander unpacks) or was given (ResEdit's Open dialog,
	 * a drop, "Allow Its Folder and Below"); a program's own code is asked for too, since an INIT runs inside each program and that
	 * is how it would reach them. Asked once a session per requester and file.
	 */
	static boolean allowProgramChange(File target,String requester){
		if(StackExtensions.running()!=null){System.err.println("[sandbox] refused (an extension changes program code): "+StackExtensions.runningRequester()+" "+target);return false;}
		if(ALLOW_ALL)return true;
		if(target==null)return false;
		String p=canonical(target);
		boolean own=isProgramOf(requester,target);
		if(!own){Level have=levelAt(p,requester);if(have!=null&&have.covers(Level.WRITE))return true;}
		if(isReadOnly(requester))return false;
		String key=requester+"\0"+CHANGE_PROGRAM+"\0"+p;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Boolean settled=settled(requester);
		if(settled!=null)return settled;
		File subject=new File(p);
		Answer a=decide(new Request(requester,CHANGE_PROGRAM,target.getAbsolutePath(),PROGRAM_NOTE,subject,Access.WRITE));
		if(a==Answer.DENY){deniedOther.add(key);System.err.println("[sandbox] refused (program code): "+requester+" "+p);return false;}
		allowedOther.add(key);
		if(!own)grant(requester,subject,false,Level.WRITE); // the ordinary file question is answered with it
		if(a==Answer.ALLOW_FOLDER){
			File folder=subject.getParentFile();
			if(folder!=null){grant(requester,folder,true,Level.WRITE);remember(requester,folder,Level.WRITE);}
		}
		return true;
	}
	/** {@link #allowProgramChange} for code that reports failures as exceptions: the File Manager turns it into permErr. */
	static void checkProgramChange(File target,String requester){
		if(!allowProgramChange(target,requester))throw new SecurityException("change of program "+target+" not allowed");
	}
	/** Whether {@code file} is the program {@code requester} runs from. */
	static boolean isProgramOf(String requester,File file){
		File program=requester==null?null:apps.get(requester);
		return program!=null&&canonical(program).equals(canonical(file));
	}
	/** Extensions new to the user would start inside {@code requester}: {@code names} lists them. Refused for a program that runs without the user. */
	static boolean allowNewExtensions(String requester,String names){
		if(ALLOW_ALL||!enabled)return true;
		if(requester!=null&&unattended.contains(requester))return false;
		return decide(new Request(requester,LOAD_EXTENSIONS,names,EXTENSIONS_NOTE,null,null))!=Answer.DENY;
	}
	/** An extension holds a known virus: it loads only if the user says so. */
	static boolean allowInfectedExtension(String extension,String virus){
		if(ALLOW_ALL)return true;
		return decide(new Request(extension,INFECTED_WITH,virus,INFECTED_NOTE,null,null))!=Answer.DENY;
	}
	static final String CHANGE_PROGRAM="wants to change the program code of:",LOAD_EXTENSIONS="would load extensions that are new or have changed:",INFECTED_WITH="is an extension infected with the virus:";
	private static final String PROGRAM_NOTE="Viruses of the classic Mac spread by adding their code to programs. Allow this only for an installation or update you started yourself.";
	private static final String EXTENSIONS_NOTE="An extension runs inside every program, and viruses of the classic Mac stayed resident this way. Allow this if you installed them yourself; otherwise they stay out for now.";
	private static final String INFECTED_NOTE="It stays out unless you allow it.";
	private static final String STACK_NOTE="Old stacks spread viruses by writing into other stacks: allow this only for an installation you started yourself.";
	/** {@code -Dhz.sandbox=allow}: an unattended run, nobody is there to answer warnings either. */
	static boolean allowsEverything(){return ALLOW_ALL;}
	/** "Its folder and below" for a program (or stack) with Application Settings: kept there for its next runs. */
	private static void remember(String requester,File folder,Level level){
		File app=requester==null?null:apps.get(requester);
		if(app==null||!LauncherStore.enabled)return;
		try{LauncherStore.get().addGrant(app,level.key()+"\t"+canonical(folder));}catch(RuntimeException e){e.printStackTrace();}
	}
	/** A saved grant ("level\tpath") as a grant for {@code requester}, or null. */
	static Grant parseSaved(String requester,String saved){
		int tab=saved==null?-1:saved.indexOf('\t');if(tab<0)return null;
		Level level=Level.parse(saved.substring(0,tab));String path=saved.substring(tab+1);
		return level==null||path.isEmpty()?null:new Grant(requester,path,true,level);
	}
	/** Drops the grants a program's settings no longer list (Application Settings removed one). */
	static void forgetGrant(File app,String saved){
		Grant gone=null;
		for(java.util.Map.Entry<String,File> e:apps.entrySet())if(LauncherStore.identity(e.getValue()).equals(LauncherStore.identity(app))){gone=parseSaved(e.getKey(),saved);if(gone==null)continue;
			for(Grant g:grants)if(java.util.Objects.equals(g.scope,gone.scope)&&g.path.equals(gone.path)&&g.subtree&&g.level==gone.level)grants.remove(g);}
	}
	/** {@link #allowFile} for code that reports failures as exceptions: the File Manager turns it into permErr. */
	static void checkFile(File path,Access access,String requester){
		if(!allowFile(path,access,requester))throw new SecurityException("access to "+path+" not allowed");
	}
	/** A network use, {@code verb} saying which (one of the NET_ texts); a host once allowed stays allowed, port or not. */
	static boolean allowNetwork(String requester,String verb,String host,int port){
		Boolean capped=extensionCap("network",host);
		if(capped!=null){if(!capped)return false;requester=StackExtensions.runningRequester();}
		Boolean settled=settled(requester);
		if(settled!=null)return settled;
		String key=host==null?"":host.toLowerCase(java.util.Locale.ROOT);
		if(allowedHosts.contains(key))return true;
		if(deniedHosts.contains(key))return false;
		String subject=port>0?(host==null||host.isEmpty()?"port "+port:host+":"+port):host;
		Answer a=decide(new Request(requester,verb,subject,null,null,null));
		if(a==Answer.DENY){deniedHosts.add(key);return false;}
		allowedHosts.add(key);return true;
	}
	/** Records that {@code name} resolved to these addresses: a host allowed by name is allowed by address too. */
	static void hostResolved(String name,String[] addresses){
		if(name==null)return;String key=name.toLowerCase(java.util.Locale.ROOT);
		if(allowedHosts.contains(key))for(String a:addresses)allowedHosts.add(a.toLowerCase(java.util.Locale.ROOT));
	}
	/**
	 * An AI assistant connected over the live link (requester) is to run handlers and expressions in the stack named target
	 * (Home: HOME_REQUESTER): asked once a session per assistant and stack.
	 */
	static boolean allowAiRun(String requester,String target){
		if(ALLOW_ALL)return true;
		String key=requester+"\0"+AI_RUN+"\0"+target;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,AI_RUN,target,target.equals(HOME_REQUESTER)?AI_RUN_HOME_NOTE:AI_RUN_NOTE,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}
	/** An AI assistant changes the cards and parts of a stack open here (LiveLinkTools): asked once a session per assistant and stack */
	static boolean allowAiEdit(String requester,String target){
		if(ALLOW_ALL)return true;
		String key=requester+"\0"+AI_EDIT+"\0"+target;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,AI_EDIT,target,target.equals(HOME_REQUESTER)?AI_EDIT_HOME_NOTE:AI_EDIT_NOTE,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}
	/** An AI assistant opens (AI_OPEN) or makes (AI_NEW_STACK) the stack at path in the app: asked once a session per assistant, verb and stack */
	static boolean allowAiStack(String requester,String verb,String path){
		if(ALLOW_ALL)return true;
		String key=requester+"\0"+verb+"\0"+path;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,verb,path,AI_OPEN_NOTE,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}
	/** An AI assistant changes a stack's Individual Stack Settings (AI_SETTINGS): asked once a session per assistant and stack */
	static boolean allowAiSettings(String requester,String target){
		if(ALLOW_ALL)return true;
		String key=requester+"\0"+AI_SETTINGS+"\0"+target;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,AI_SETTINGS,target,AI_SETTINGS_NOTE,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}
	/** An AI assistant installs extensions on this computer (AI_INSTALL): what they are (name, version, where from) and
	 *  details (publisher, signature, permissions, already in the user's language); asked each time, nothing remembered */
	static boolean confirmAiInstall(String requester,String what,String details){
		if(ALLOW_ALL)return true;
		return decide(new Request(requester,AI_INSTALL,what,details+"\n\n"+text(AI_INSTALL_NOTE),null,null))!=Answer.DENY;
	}
	/** An AI assistant changes a stack wholesale (AI_GODOT_IMPORT, AI_REVERT): asked each time, nothing remembered */
	static boolean confirmAi(String requester,String verb,String subject){
		if(ALLOW_ALL)return true;
		return decide(new Request(requester,verb,subject,verb.equals(AI_REVERT)?AI_REVERT_NOTE:AI_REOPEN_NOTE,null,null))!=Answer.DENY;
	}
	/** Something other than a file or the network: a program of this computer, an AppleScript, the microphone. */
	static boolean allowOther(String requester,String verb,String detail){
		if(NO_BROWSER&&verb.equals(OPEN_URL)){System.err.println("[sandbox] not opened (-Dhz.nobrowser): "+detail);return false;}
		Boolean capped=extensionCap(verb.equals(OPEN_URL)?"browser":verb.equals(USE_MICROPHONE)||verb.equals(RtcDesktop.MICROPHONE)?"microphone":verb.equals(RUN_PROGRAM)||verb.equals(RUN_APPLESCRIPT)?"programs":verb.equals(RtcDesktop.JOIN)||verb.equals(RtcDesktop.HOST)||verb.equals(RtcDesktop.INVITE)?"network":"other",null);
		if(capped!=null){if(!capped)return false;requester=StackExtensions.runningRequester();}
		Boolean settled=settled(requester);
		if(settled!=null)return settled;
		String key=requester+"\0"+verb+"\0"+detail;
		if(allowedOther.contains(key))return true;
		if(deniedOther.contains(key))return false;
		Answer a=decide(new Request(requester,verb,detail,null,null,null));
		if(a==Answer.DENY){deniedOther.add(key);return false;}
		allowedOther.add(key);return true;
	}

	/**
	 * A third-party extension's handler is running (StackExtensions): whether its manifest declares this permission and the user
	 * approved it - a hard limit, whatever -Dhz.sandbox or the preference say; what it may ask for is then asked in its name.
	 * null when no extension runs.
	 */
	private static Boolean extensionCap(String permission,String host){
		try{return StackExtensions.permits(permission,host);}catch(RuntimeException|LinkageError e){return null;}
	}
	/** The stack whose handler is running - a handler that went to Home is not Home - else the current stack, for requests made by HyperTalk; a third-party extension's handler: the extension. */
	static String scriptRequester(){
		try{
			String extension=StackExtensions.runningRequester();
			if(extension!=null)return extension;
			OStack running=StackGuard.runningStack();
			if(running!=null&&running.file!=null)return stackRequester(running.file);
			OStack stack=PCARD.pc==null?null:PCARD.pc.stack;
			if(stack!=null&&stack.file!=null)return stackRequester(stack.file);
		}catch(RuntimeException ignored){}
		return "HyperTalk";
	}
	/** The requester name of the Home stack; no other stack has it. */
	static final String HOME_REQUESTER="Home";
	/** The requester name of the stack at {@code f} (its bundle, _stack.xml or HyperCard file): the name without .hzb. */
	static String stackRequester(File f){
		f=StackBundle.host(f);
		if(f.getName().equals("_stack.xml")||f.getName().equals("toc.xml")){File p=f.getParentFile();if(p!=null)f=p;}
		if(canonical(f).equals(homeFolderPath()))return HOME_REQUESTER;
		String name=f.getName().replaceFirst("(?i)\\.hzb$","");
		return name.equalsIgnoreCase(HOME_REQUESTER)?name+" (stack)":name; // "home.hzb" from the net is not Home: grants go by this name
	}
	private static String homeFolderPath(){builtInFolders();return homeFolder;}

	// ------------------------------------------------------------------ the dialog

	private static Answer decide(Request r){
		String policy=System.getProperty("hz.sandbox","ask");
		if(policy.equalsIgnoreCase("allow"))return Answer.ALLOW_FOLDER;
		if(policy.equalsIgnoreCase("deny"))return Answer.DENY;
		asking.incrementAndGet();
		try{
			java.util.function.Function<Request,Answer> d=decider;
			if(d!=null){Answer a=d.apply(r);if(a!=null)return a;}
			if(java.awt.GraphicsEnvironment.isHeadless()){System.err.println("[sandbox] denied (headless): "+r);return Answer.DENY;}
			final Answer[] answer={Answer.DENY};
			//with HyperZebra in the background (an AI assistant asks while the user works in another program) the dialog is not
			//seen in front: the Dock icon bounces until the user comes (SwingUiHost.notifyUser: nothing when HyperZebra is active)
			try{UiHost.get().notifyUser();}catch(RuntimeException ignored){}
			Runnable show=new Runnable(){@Override public void run(){answer[0]=showDialog(r);}};
			if(SwingUtilities.isEventDispatchThread())show.run();
			else try{SwingUtilities.invokeAndWait(show);}catch(Exception e){e.printStackTrace();}
			return answer[0];
		}finally{asking.decrementAndGet();}
	}

	private static Answer showDialog(Request r){
		StringBuilder text=new StringBuilder();
		text.append(International.t("\"{0}\" {1}", r.requester, text(r.verb))).append("\n\n").append(wrap(r.subject));
		if(r.note!=null)text.append("\n\n").append(text(r.note));
		String deny=text("Don't Allow"),once=text(r.access==null?"Allow":r.access.folder()?"Allow This Folder Only":"Allow This File Only"),folder=text(r.access==null?null:r.access.folder()?"Allow the Folder and Below":"Allow Its Folder and Below");
		String[] options=r.access==null?new String[]{deny,once}:new String[]{deny,once,folder};
		File app=apps.get(r.requester);
		javax.swing.JCheckBox always=app==null||!LauncherStore.enabled?null:new javax.swing.JCheckBox(text(stacks.contains(r.requester)?"Always use this answer for this stack":"Always use this answer for this program"));
		Object message=always==null?text.toString():new Object[]{text.toString(),always};
		int choice=JOptionPane.showOptionDialog(PCARD.pc,message,text("Access Request"),JOptionPane.DEFAULT_OPTION,JOptionPane.WARNING_MESSAGE,null,options,deny);
		if(always!=null&&always.isSelected()&&choice>=0){try{LauncherStore.get().putAccessPolicy(app,choice==0?"deny":"allow");}catch(RuntimeException e){e.printStackTrace();}}
		if(choice==1)return Answer.ALLOW_ONCE;
		if(choice==2)return Answer.ALLOW_FOLDER;
		return Answer.DENY;
	}
	private static String text(String english){
		if(english==null)return null;
		try{if(PCARD.pc!=null&&PCARD.pc.intl!=null)return PCARD.pc.intl.getDialogText(english);}catch(RuntimeException ignored){}
		return english;
	}
	/** Long paths and scripts get line breaks so the dialog stays narrow. */
	private static String wrap(String s){
		if(s==null)return "";
		StringBuilder out=new StringBuilder();int column=0;
		for(int i=0;i<s.length();i++){char c=s.charAt(i);out.append(c);column=c=='\n'?0:column+1;if(column>=72&&i+1<s.length()){out.append('\n');column=0;}}
		return out.length()>1200?out.substring(0,1200)+"…":out.toString();
	}
}
