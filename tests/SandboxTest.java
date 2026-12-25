import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The permission gate ({@link Sandbox}): files inside HyperZebra HD are free; beside a program's (or stack's) own files
 * it may read and make new files, its own file and what the user picked are its to change, anything else asks once -
 * at the level asked for (read, change, delete), per requester - and remembers the answer; a read-only program changes
 * nothing; files a program deletes that the user had before are kept (DeletedFiles); the 68K File Manager reports a
 * refusal as permErr. Runs headless with a scripted answer in place of the dialog.
 */
public final class SandboxTest {
	private static int prompts;
	private static Sandbox.Answer next=Sandbox.Answer.DENY;
	private static Sandbox.Request last;

	public static void main(String[] args) throws Exception {
		System.clearProperty("hz.sandbox");
		Sandbox.enabled=true;
		Sandbox.decider=r->{prompts++;last=r;return next;};

		// HyperZebra HD is always open
		File hd=new File(AppPaths.stateDirectory(),"System Folder"+File.separator+"Preferences"+File.separator+"probe");
		assertTrue(Sandbox.allowFile(hd,Sandbox.Access.WRITE,"t"),"files in HyperZebra HD need no permission");
		assertEquals(0,prompts,"no dialog inside HyperZebra HD");

		// a denial is remembered for the path
		File outside=Files.createTempDirectory("hz-sandbox").toFile();
		File secret=new File(outside,"secret.txt");
		next=Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowFile(secret,Sandbox.Access.READ,"Stack"),"the user's refusal denies the file");
		assertEquals(1,prompts,"one dialog for the first request");
		assertEquals("Stack",last.requester,"the dialog names the requester");
		assertEquals(Sandbox.Access.READ,last.access,"the dialog says what is wanted");
		assertTrue(!Sandbox.allowFile(secret,Sandbox.Access.READ,"Stack"),"a refused file stays refused");
		assertEquals(1,prompts,"a remembered refusal asks no second time");


		// "this file only" allows that path, nothing beside it
		File one=new File(outside,"one.txt"),two=new File(outside,"two.txt"),three=new File(outside,"three.txt");
		next=Sandbox.Answer.ALLOW_ONCE;
		assertTrue(Sandbox.allowFile(one,Sandbox.Access.READ_WRITE,"Stack"),"allowed file");
		assertTrue(Sandbox.allowFile(one,Sandbox.Access.READ,"Stack"),"the allowed file needs no second dialog");
		assertEquals(2,prompts,"one dialog for the allowed file");
		Files.write(three.toPath(),new byte[]{1});
		next=Sandbox.Answer.ALLOW_FOLDER;
		assertTrue(Sandbox.allowFile(two,Sandbox.Access.READ,"Stack"),"a sibling asks again and is allowed with its folder");
		assertEquals(3,prompts,"the sibling had its own dialog");
		assertTrue(Sandbox.allowFile(three,Sandbox.Access.READ,"Stack"),"the folder answer covers reading other files in it");
		File deeper=new File(new File(outside,"deeper"),"x");
		assertTrue(Sandbox.allowFile(deeper,Sandbox.Access.WRITE,"Stack"),"...and making new files below it");
		assertEquals(3,prompts,"no dialog for reading or making new files once the folder may be read");
		assertTrue(Sandbox.allowFile(deeper,Sandbox.Access.DELETE,"Stack"),"a file the requester made is its own to delete");
		assertEquals(3,prompts,"...without a dialog");
		next=Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowFile(three,Sandbox.Access.DELETE,"Stack"),"deleting a file that was there asks (a read answer does not cover it)");
		assertEquals(4,prompts,"the delete asked");
		assertEquals(Sandbox.Access.DELETE,last.access,"...for deleting");
		assertTrue(!Sandbox.allowFile(three,Sandbox.Access.READ,"Other Stack"),"another requester does not share the answer");
		assertEquals(5,prompts,"the other requester asked");
		assertTrue(!Sandbox.allowFile(new File(outside.getParentFile(),"hz-sandbox-above.txt"),Sandbox.Access.READ,"Stack"),"the folder's parent is not covered");
		assertEquals(6,prompts,"the parent asked");

		// a chosen file opens its folder and everything below, not above
		File chosenDir=Files.createTempDirectory("hz-chosen").toFile();
		File sub=new File(chosenDir,"sub");sub.mkdir();
		Sandbox.trust(new File(chosenDir,"Chosen.hzb"));
		assertTrue(Sandbox.isAllowed(new File(sub,"data.txt")),"below the chosen file's folder");
		assertTrue(!Sandbox.isAllowed(new File(chosenDir.getParentFile(),"hz-chosen-outside.txt")),"not beside the folder");
		// a chosen folder is itself the root
		File chosenFolder=Files.createTempDirectory("hz-folder").toFile();
		Sandbox.trust(chosenFolder);
		assertTrue(Sandbox.isAllowed(new File(chosenFolder,"a")),"a chosen folder is open");
		assertTrue(!Sandbox.isAllowed(chosenFolder.getParentFile()),"its parent is not");

		// a stack bundle allowed "this file only" covers its contents
		File bundleHome=Files.createTempDirectory("hz-bundle").toFile();
		File bundle=new File(bundleHome,"Other.hzb");bundle.mkdir();
		next=Sandbox.Answer.ALLOW_ONCE;
		assertTrue(Sandbox.allowFile(bundle,Sandbox.Access.READ,"Stack"),"go stack to an outside stack, allowed once");
		assertTrue(Sandbox.isAllowed(new File(bundle,"_stack.xml"),Sandbox.Level.READ,"Stack"),"the allowed stack's own files are covered");
		assertTrue(!Sandbox.isAllowed(new File(bundleHome,"beside.txt"),Sandbox.Level.READ,"Stack"),"files beside the stack are not");
		assertTrue(!Sandbox.isAllowed(new File(bundle,"_stack.xml"),Sandbox.Level.READ,"Other Stack"),"...and only for the stack that asked");

		programs();

		// network: a host allowed once is allowed on every port; a name allowed covers its addresses
		int before=prompts;
		next=Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowNetwork("Prog",Sandbox.NET_CONNECT,"refused.invalid",80),"refused host");
		assertTrue(!Sandbox.allowNetwork("Prog",Sandbox.NET_LOOKUP,"refused.invalid",0),"still refused, no dialog");
		assertEquals(before+1,prompts,"one dialog for the refused host");
		next=Sandbox.Answer.ALLOW_ONCE;
		assertTrue(Sandbox.allowNetwork("Prog",Sandbox.NET_CONNECT,"127.0.0.1",8080),"allowed host");
		assertTrue(Sandbox.allowNetwork("Prog",Sandbox.NET_CONNECT,"127.0.0.1",8081),"same host, other port: no dialog");
		assertEquals(before+2,prompts,"one dialog for the allowed host");
		assertTrue(Sandbox.allowNetwork("Prog",Sandbox.NET_LOOKUP,"allowed.example",0),"name lookup allowed");
		Sandbox.hostResolved("allowed.example",new String[]{"10.9.8.7"});
		assertTrue(Sandbox.allowNetwork("Prog",Sandbox.NET_CONNECT,"10.9.8.7",25),"the allowed name's address is allowed too");
		assertEquals(before+3,prompts,"no dialog for the resolved address");

		// other requests (AppleScript, host programs, microphone) remember the exact request
		before=prompts;
		next=Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowOther("Stack",Sandbox.RUN_APPLESCRIPT,"tell application \"Finder\" to quit"),"refused script");
		assertTrue(!Sandbox.allowOther("Stack",Sandbox.RUN_APPLESCRIPT,"tell application \"Finder\" to quit"),"same script: remembered");
		assertEquals(before+1,prompts,"one dialog for the script");
		next=Sandbox.Answer.ALLOW_ONCE;
		assertTrue(Sandbox.allowOther("Stack",Sandbox.RUN_APPLESCRIPT,"beep"),"another script asks on its own");
		assertEquals(before+2,prompts,"...with its own dialog");

		// the preference off: no dialogs at all
		Sandbox.enabled=false;
		before=prompts;
		assertTrue(Sandbox.allowFile(new File(outside.getParentFile(),"hz-sandbox-free.txt"),Sandbox.Access.WRITE,"Stack"),"off: allowed");
		assertEquals(before,prompts,"off: no dialog");
		Sandbox.enabled=true;

		// the 68K File Manager (application mode): a volume outside the sandbox asks, and a refusal is permErr (-54)
		File volume=Files.createTempDirectory("hz-volume").toFile();
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		List<File> volumes=new ArrayList<File>(Arrays.asList(volume));List<String> names=new ArrayList<String>(Arrays.asList("Outside"));
		FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,volumes,names);fm.setRequester("Prog");
		int pb=memory.allocate(128,2),name=memory.allocate(256,2);
		memory.writeByte(name,8);memory.load(name+1,"data.bin".getBytes(StandardCharsets.US_ASCII));memory.writeLong(pb+18,name);memory.writeWord(pb+22,-1);
		before=prompts;next=Sandbox.Answer.DENY;cpu.a[0]=pb;
		fm.handle(cpu,0xa008); // PBCreate
		assertEquals(-54,(int)(short)cpu.d[0],"a refused Create is permErr");
		assertEquals(before+1,prompts,"Create asked");
		assertEquals("Prog",last.requester,"the program is named");
		assertEquals(Sandbox.Access.CREATE,last.access,"Create wants to create a file");
		assertTrue(!new File(volume,"data.bin").exists(),"nothing was created");
		// enumerating the volume asks too (GetFileInfo by index)
		int indexedName=memory.allocate(256,2);memory.writeLong(pb+18,indexedName);memory.writeWord(pb+28,1);cpu.a[0]=pb;
		fm.handle(cpu,0xa00c);
		assertEquals(-54,(int)(short)cpu.d[0],"a refused listing is permErr");
		assertEquals(Sandbox.Access.LIST,last.access,"the listing asks for the folder");
		// allowed with the folder: the volume behaves as before
		File other=Files.createTempDirectory("hz-volume2").toFile();
		fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(other)),new ArrayList<String>(Arrays.asList("Other")));fm.setRequester("Prog");
		next=Sandbox.Answer.ALLOW_FOLDER;before=prompts;
		memory.writeLong(pb+18,name);memory.writeWord(pb+28,0);cpu.a[0]=pb;fm.handle(cpu,0xa008);
		assertEquals(0,(int)(short)cpu.d[0],"Create succeeds once allowed");
		assertTrue(new File(other,"data.bin").isFile(),"the file was created");
		memory.writeByte(pb+27,1);cpu.a[0]=pb;fm.handle(cpu,0xa000);
		assertEquals(0,(int)(short)cpu.d[0],"Open (read) in the allowed folder");
		assertEquals(before+1,prompts,"the folder answer covered Open");
		memory.writeLong(pb+18,indexedName);memory.writeWord(pb+28,1);cpu.a[0]=pb;fm.handle(cpu,0xa00c);
		assertEquals(0,(int)(short)cpu.d[0],"listing the allowed folder");
		assertEquals(before+1,prompts,"...without a dialog");

		// a program running in the VM: any other program may read its application file (AppleScript reads the target's 'aete'
		// to compile a tell block), but not change it
		File program=new File(Files.createTempDirectory("hz-sandbox-program").toFile(),"Scriptable Text Editor");Files.write(program.toPath(),new byte[0]);
		Sandbox.runningPrograms=()->List.of(program);
		try{
			int programAsked=prompts;
			assertTrue(Sandbox.allowFile(program,Sandbox.Access.READ,"Script Editor"),"a running program's file is readable");
			assertEquals(programAsked,prompts,"no dialog to read a running program's file");
			next=Sandbox.Answer.DENY;
			assertTrue(!Sandbox.allowFile(program,Sandbox.Access.WRITE,"Script Editor"),"writing it still asks");
			assertEquals(programAsked+1,prompts,"the write asked");
		}finally{Sandbox.runningPrograms=()->List.of();}
		scriptWriteErrors(outside);
		System.out.println("SandboxTest passed");
	}

	private static void scriptWriteErrors(File outside) throws Exception {
		UiHost ui = new SwingUiHost();
		File ranking = new File(outside,"Ranking.txt");
		Files.writeString(ranking.toPath(), "scores");
		next = Sandbox.Answer.DENY;
		int before = prompts;
		assertScriptWriteError(ui, ranking, "Write access was not granted.", "Files and Access in Individual Stack Settings");
		assertEquals(before+1,prompts,"writing asks for permission");
		assertEquals(Sandbox.Access.WRITE,last.access,"the request is for writing");
		assertEquals("scores",Files.readString(ranking.toPath()),"refusing the request preserves the file");

		File image = new File(outside,"Read Only.dsk");
		Files.write(image.toPath(), DiskImageTest.hfsVolume());
		DiskImages.Mounted disk = DiskImages.mount(image,null,DiskImages.Mode.READ_ONLY);
		try{
			File mountedFile = new File(disk.folder,"Folder/Hello");
			assertScriptWriteError(ui, mountedFile, "The disk image is mounted read-only.", "Extract Disk Image to Folder");
			assertTrue(!ui.allowScriptFile(new File(disk.folder,"new.txt"),"WRITE"),"a script cannot create files on a locked mount");
			assertEquals(before+1,prompts,"writing to a mounted disk does not ask");
		}finally{DiskImages.unmount(disk);}
	}

	private static void assertScriptWriteError(UiHost ui, File file, String reason, String action) throws Exception {
		try{ui.prepareScriptFileWrite(file);}
		catch(xTalkException e){
			String message = e.sourceMessage();
			assertTrue(message.contains(file.getName()) && message.contains(reason) && message.contains(action),message);
			return;
		}
		throw new AssertionError("Unexpected write access to "+file);
	}

	/**
	 * Programs: the folder of the program is its own to read and to make new files in, its own file and its documents are
	 * its to change; changing or deleting the user's other files there asks; another program gets nothing of that; a
	 * read-only program changes nothing; a file it deletes that the user had is kept in Deleted Files.
	 */
	private static void programs() throws Exception {
		File folder=Files.createTempDirectory("hz-business").toFile();
		File app=new File(folder,"Old App"),doc=new File(folder,"Report"),other=new File(folder,"Budget");
		Files.write(app.toPath(),new byte[]{1});Files.write(doc.toPath(),new byte[]{2});Files.write(other.toPath(),"figures".getBytes(StandardCharsets.US_ASCII));
		Sandbox.programLaunched("Old App",app,Arrays.asList(doc));
		int before=prompts;
		assertTrue(Sandbox.allowFile(other,Sandbox.Access.READ,"Old App"),"the program reads its folder");
		assertTrue(Sandbox.allowFile(app,Sandbox.Access.READ_WRITE,"Old App"),"...changes its own file (its settings)");
		assertTrue(Sandbox.allowFile(doc,Sandbox.Access.READ_WRITE,"Old App"),"...and the document it was opened with");
		File temp=new File(folder,"Temp 1");
		assertTrue(Sandbox.allowFile(temp,Sandbox.Access.CREATE,"Old App"),"...makes new files beside them");
		assertEquals(before,prompts,"all without a dialog");
		next=Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowFile(other,Sandbox.Access.READ_WRITE,"Old App"),"changing the user's other file asks");
		assertEquals(before+1,prompts,"the change asked");
		assertTrue(!Sandbox.allowFile(other,Sandbox.Access.DELETE,"Old App"),"deleting it asks");
		assertEquals(before+2,prompts,"the delete asked");
		assertTrue(!Sandbox.allowFile(other,Sandbox.Access.READ,"Another App"),"another program may not even read the folder");
		assertEquals(before+3,prompts,"the other program asked");

		// a file the program deletes: one it made goes for good, one the user had is kept in Deleted Files
		Files.write(temp.toPath(),new byte[]{3});
		assertTrue(DeletedFiles.delete(temp,"Old App"),"the program's own file is deleted");
		assertTrue(!temp.exists(),"...gone");
		assertTrue(DeletedFiles.keeps(doc,"Old App"),"the user's document would be kept");
		assertTrue(DeletedFiles.delete(doc,"Old App"),"the document is deleted from its folder");
		assertTrue(!doc.exists(),"...gone from there");
		File day=new File(DeletedFiles.folder(),new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date()));
		assertTrue(new File(day,"Report").isFile(),"...and kept in Deleted Files");
		String index=new String(Files.readAllBytes(new File(day,"index.txt").toPath()),StandardCharsets.UTF_8);
		assertTrue(index.contains(doc.getAbsolutePath())&&index.contains("Old App"),"the index says where it came from and who deleted it: "+index);
		File inHd=new File(AppPaths.stateDirectory(),"hz-sandbox-scratch");Files.write(inHd.toPath(),new byte[]{4});
		assertTrue(DeletedFiles.delete(inHd,"Old App")&&!new File(day,"hz-sandbox-scratch").exists(),"inside HyperZebra HD a delete is a delete");

		// read-only: nothing outside HyperZebra HD changes, without asking; what the user picks in its Save dialog is saved
		File roApp=new File(folder,"Viewer"),roDoc=new File(folder,"Notes");
		Files.write(roApp.toPath(),new byte[]{1});Files.write(roDoc.toPath(),new byte[]{2});
		Sandbox.readOnlyNextLaunch(roApp);
		Sandbox.programLaunched("Viewer",roApp,Arrays.asList(roDoc));
		before=prompts;
		assertTrue(Sandbox.isReadOnly("Viewer"),"launched read-only");
		assertTrue(Sandbox.allowFile(roDoc,Sandbox.Access.READ,"Viewer"),"it reads its document");
		assertTrue(!Sandbox.allowFile(roDoc,Sandbox.Access.READ_WRITE,"Viewer"),"...but does not change it");
		assertTrue(!Sandbox.allowFile(roApp,Sandbox.Access.WRITE,"Viewer"),"...nor its own file");
		assertTrue(!Sandbox.allowFile(new File(folder,"New"),Sandbox.Access.CREATE,"Viewer"),"...nor makes files beside them");
		assertTrue(Sandbox.readOnlyFor(roDoc,"Viewer"),"its document is shown as locked");
		assertTrue(Sandbox.allowFile(new File(AppPaths.stateDirectory(),"Viewer Prefs"),Sandbox.Access.WRITE,"Viewer"),"HyperZebra HD is still its to use");
		assertEquals(before,prompts,"refused without a dialog");
		File saved=new File(folder,"Notes copy");
		Sandbox.chosenByUser("Viewer",saved,true);
		assertTrue(Sandbox.allowFile(saved,Sandbox.Access.WRITE,"Viewer"),"a file picked in its Save dialog is saved");
		Sandbox.programLaunched("Viewer",roApp,null);
		assertTrue(!Sandbox.isReadOnly("Viewer"),"the next launch is not read-only again");

		// a document opened read-only in a program that is not
		File letter=new File(folder,"Letter");Files.write(letter.toPath(),new byte[]{5});
		Sandbox.readOnlyDocumentNext(letter);
		Sandbox.chosenByUser("Old App",letter,false);
		assertTrue(Sandbox.readOnlyFor(letter,"Old App")&&!Sandbox.allowFile(letter,Sandbox.Access.READ_WRITE,"Old App"),"a read-only document is not changed");
		assertTrue(Sandbox.allowFile(letter,Sandbox.Access.READ,"Old App"),"...but read");
	}

	private static void assertTrue(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	private static void assertEquals(Object expected,Object actual,String message){if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(message+": expected "+expected+" but was "+actual);}
}
