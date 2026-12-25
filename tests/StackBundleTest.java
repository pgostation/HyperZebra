import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * The single-file stack (StackBundle): a .hzb that is a ZIP archive. A new stack's working folder becomes the file at its
 * first write (mimetype first and stored, the stack file next, pictures stored, the rest deflated, no temporary files or
 * movie cache); opening the file gives the working folder back, paths in it are the file's to the user (host), changes
 * reach the file and an unchanged folder is not written again; a working folder left by a HyperZebra that stopped is
 * used when the file did not change meanwhile, and dropped when it did; an archive with an entry outside the stack is
 * refused; an older .hzb folder is packed as it is; the stack's own save (XMLwrite) writes the file back.
 * Headless, in a scratch state folder.
 */
public class StackBundleTest {
	private static int failures;

	public static void main(String[] args) throws Exception {
		File state = Files.createTempDirectory("hz-bundle-state").toFile();
		System.setProperty("hz.state.dir", state.getPath());
		File home = Files.createTempDirectory("hz-bundle").toFile().getCanonicalFile(); //stack files are known by their canonical path

		//a new stack file: nothing until the stack file is written
		File packed = new File(home, "Diary.hzb");
		File folder = StackBundle.create(packed);
		check(folder.isDirectory() && folder.getName().equals("Diary.hzb"), "the working folder is named like the stack: "+folder);
		check(!folder.getAbsolutePath().startsWith(home.getAbsolutePath()), "the working folder is not beside the stack");
		check(StackBundle.sync(new File(folder, "_stack.xml"))==null && !packed.exists(), "no file before the stack file is written");
		Files.write(new File(folder, "_stack.xml").toPath(), "<stackfile>one</stackfile>".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(folder, "BMAP_1.png").toPath(), new byte[]{(byte)0x89, 'P', 'N', 'G', 1, 2, 3});
		Files.write(new File(folder, "PICT_128.pict").toPath(), new byte[200]);
		new File(folder, "BGMs").mkdirs();
		Files.write(new File(folder, "BGMs/a.mp3").toPath(), new byte[]{7, 7, 7});
		Files.write(new File(folder, "_stack.xml.1234.tmp").toPath(), new byte[]{9});
		new File(folder, "_qtmovie_cache/m.mov").mkdirs();
		check(StackBundle.sync(folder)==null && packed.isFile(), "the first write makes the file");
		check(StackBundle.isPacked(packed), "the file is a stack file");
		List<String> names = new ArrayList<String>();
		try(ZipFile zip = new ZipFile(packed)){
			for(Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) names.add(e.nextElement().getName());
			check(names.get(0).equals("mimetype") && zip.getEntry("mimetype").getMethod()==ZipEntry.STORED, "mimetype comes first, stored: "+names);
			check(new String(zip.getInputStream(zip.getEntry("mimetype")).readAllBytes(), StandardCharsets.US_ASCII).equals(StackBundle.MIME_TYPE), "the mimetype says what it is");
			check(names.get(1).equals("_stack.xml"), "the stack file comes next: "+names);
			check(zip.getEntry("BMAP_1.png").getMethod()==ZipEntry.STORED && zip.getEntry("PICT_128.pict").getMethod()==ZipEntry.DEFLATED, "pictures stored, the rest deflated");
			check(zip.getEntry("BGMs/a.mp3")!=null, "subfolders go along");
		}
		check(!names.contains("_stack.xml.1234.tmp") && names.stream().noneMatch(n -> n.startsWith("_qtmovie_cache")), "no temporary files or movie cache: "+names);
		File noExt = new File(home, "renamed stack");
		Files.copy(packed.toPath(), noExt.toPath());
		check(StackBundle.isPacked(noExt), "a stack file without .hzb is known by its mimetype");
		File plainZip = new File(home, "plain.zip");
		try(ZipOutputStream z = new ZipOutputStream(new FileOutputStream(plainZip))){ z.putNextEntry(new ZipEntry("a.txt")); z.write(1); z.closeEntry(); }
		check(!StackBundle.isPacked(plainZip), "another ZIP is not a stack file");

		//where things are, to the user
		File xml = new File(folder, "_stack.xml");
		check(StackBundle.host(xml).equals(new File(packed, "_stack.xml")), "the stack file is under the .hzb file: "+StackBundle.host(xml));
		check(StackBundle.host(folder).equals(packed), "the working folder is the .hzb file");
		check(StackBundle.folderAround(xml).equals(home), "the stack is kept in its file's folder");
		check(StackBundle.host(home).equals(home), "other paths are themselves");
		check(new File(LauncherStore.identity(xml)).getName().equals("Diary.hzb"), "the launcher knows it by the file: "+LauncherStore.identity(xml));

		//an unchanged folder is not written again; a change is
		long before = packed.lastModified();
		Thread.sleep(20);
		check(StackBundle.sync(xml)==null && packed.lastModified()==before, "an unchanged stack is not written");
		Files.write(xml.toPath(), "<stackfile>two</stackfile>".getBytes(StandardCharsets.UTF_8));
		check(StackBundle.sync(xml)==null, "a change is written");
		check(entry(packed, "_stack.xml").equals("<stackfile>two</stackfile>"), "the file holds the change");
		check(StackBundle.open(packed).equals(folder), "opening an open stack file gives its working folder");

		//a HyperZebra that stopped without quitting: its working folder holds the newest changes
		Files.write(xml.toPath(), "<stackfile>three</stackfile>".getBytes(StandardCharsets.UTF_8));
		StackBundle.forgetAll();
		File again = StackBundle.open(packed);
		check(text(new File(again, "_stack.xml")).equals("<stackfile>three</stackfile>"), "the unsaved change is recovered");
		check(StackBundle.sync(again)==null && entry(packed, "_stack.xml").equals("<stackfile>three</stackfile>"), "and written back");
		//…unless the file was changed elsewhere meanwhile
		Files.write(new File(again, "_stack.xml").toPath(), "<stackfile>stale</stackfile>".getBytes(StandardCharsets.UTF_8));
		StackBundle.forgetAll();
		File other = new File(home, "other.hzb");
		File otherFolder = StackBundle.create(other);
		Files.write(new File(otherFolder, "_stack.xml").toPath(), "<stackfile>elsewhere</stackfile>".getBytes(StandardCharsets.UTF_8));
		check(StackBundle.sync(otherFolder)==null, "another stack file is written");
		Files.copy(other.toPath(), packed.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		StackBundle.forgetAll();
		again = StackBundle.open(packed);
		check(text(new File(again, "_stack.xml")).equals("<stackfile>elsewhere</stackfile>"), "a file changed elsewhere is read again");

		//purge: working folders with nothing left to write go
		StackBundle.forgetAll();
		StackBundle.purgeStale();
		File[] left = StackBundle.workBase().listFiles();
		check(left!=null && left.length==0, "working folders that reached their files are removed: "+java.util.Arrays.toString(left));
		//…but not one another HyperZebra running now works on (a second copy of the program started: it removed the first
		//one's working folder after a write-back, and the first one's next save found "The folder is missing")
		File shared = new File(home, "Shared.hzb");
		File sharedFolder = StackBundle.create(shared);
		Files.write(new File(sharedFolder, "_stack.xml").toPath(), "<stackfile>shared</stackfile>".getBytes(StandardCharsets.UTF_8));
		check(StackBundle.sync(sharedFolder)==null, "the shared stack file is written");
		StackBundle.forgetAll();
		File sharedMarker = new File(sharedFolder.getParentFile(), "bundle.properties");
		String markerText = text(sharedMarker);
		check(markerText.contains("pid="+ProcessHandle.current().pid()), "the marker names the process working on it");
		long otherPid = ProcessHandle.current().parent().map(ProcessHandle::pid).orElse(1L);
		Files.write(sharedMarker.toPath(), markerText.replace("pid="+ProcessHandle.current().pid(), "pid="+otherPid).getBytes(StandardCharsets.ISO_8859_1));
		StackBundle.purgeStale();
		check(sharedFolder.isDirectory(), "a working folder of another running HyperZebra stays");
		String java = ProcessHandle.current().info().command().orElse("java");
		Process ended = new ProcessBuilder(java, "-version").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
		ended.waitFor();
		Files.write(sharedMarker.toPath(), markerText.replace("pid="+ProcessHandle.current().pid(), "pid="+ended.pid()).getBytes(StandardCharsets.ISO_8859_1));
		StackBundle.purgeStale();
		check(!sharedFolder.exists(), "one whose HyperZebra is gone is removed");

		//an entry outside the stack is refused
		File evil = new File(home, "evil.hzb");
		try(ZipOutputStream z = new ZipOutputStream(new FileOutputStream(evil))){
			z.putNextEntry(new ZipEntry("../escaped.txt")); z.write(1); z.closeEntry();
		}
		boolean refused = false;
		try{ StackBundle.open(evil); }catch(java.io.IOException e){ refused = true; }
		check(refused && !new File(StackBundle.workBase(), "escaped.txt").exists(), "an entry outside the stack is refused");

		//an older .hzb folder packed into a new stack file
		File old = new File(home, "Old.hzb");
		old.mkdirs();
		Files.write(new File(old, "_stack.xml").toPath(), "<stackfile>old</stackfile>".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(old, "ICON_1.data").toPath(), new byte[128]);
		File copy = new File(home, "Old copy.hzb");
		StackBundle.packFolder(old, copy);
		check(StackBundle.isPacked(copy) && entry(copy, "_stack.xml").equals("<stackfile>old</stackfile>") && entryBytes(copy, "ICON_1.data").length==128, "a folder stack packed as it is");

		//the stack's own save writes the file back
		StackBundle.forgetAll();
		File saved = new File(home, "Saved.hzb");
		File savedFolder = StackBundle.create(saved);
		OStack stack = StackSavingTest.stack(savedFolder);
		XMLwrite writer = XMLwrite.withoutAutosave(stack);
		stack.saveXML = writer;
		check(writer.saveStackNow(), "the stack is saved: "+writer.lastError);
		check(StackBundle.isPacked(saved) && entry(saved, "_stack.xml").contains("stackfile"), "the save made the stack file");
		Files.write(new File(savedFolder, "BMAP_9.png").toPath(), new byte[]{1});
		check(writer.saveIfNeeded() && entryBytes(saved, "BMAP_9.png").length==1, "a picture written outside the stack file reaches the file at the next save");
		File blocked = new File(home, "blocked");
		blocked.mkdirs();
		File gone = new File(blocked, "Gone.hzb");
		File goneFolder = StackBundle.create(gone);
		OStack goneStack = StackSavingTest.stack(goneFolder);
		XMLwrite goneWriter = XMLwrite.withoutAutosave(goneStack);
		goneStack.saveXML = goneWriter;
		blocked.setWritable(false);
		check(!goneWriter.saveStackNow() && goneWriter.lastError!=null, "a stack file that cannot be written is not saved: "+goneWriter.lastError);
		check(goneWriter.needsSave(), "its changes stay unsaved");
		blocked.setWritable(true);
		check(goneWriter.saveStackNow() && StackBundle.isPacked(gone), "written once it can be");

		//a classic path (the long name's stack, "Home:Documents:Lab") asked as a host path while stack files are open: on Windows
		//':' is in no file's name (Path threw InvalidPathException); it names no stack file there, as on the Mac. A 3D node's
		//`the rotation of the long id of me` ended in a script error (3D Feature Lab's coins and gems)
		File classic = new File("Home:Documents:Lab");
		Object host;
		try{ host = StackBundle.host(classic); }catch(RuntimeException e){ host = e; }
		check(classic.equals(host), "a classic path is no stack file's: "+host);
		Object normal;
		try{ normal = Platform.get().normalPath(classic); }catch(RuntimeException e){ normal = e; }
		check(normal instanceof String n && n.endsWith("Lab") && (File.separatorChar!='\\' || n.equals(classic.getAbsolutePath())),"its normal path is made from the name: "+normal);
		Object ident;
		try{ ident = TTalk.stackIdentityPath(classic.getPath()); }catch(RuntimeException e){ ident = e; }
		check(ident instanceof String, "and it has an identity of its own: "+ident);

		renames(home);

		if(failures>0){ System.err.println("StackBundleTest: "+failures+" failure(s)"); System.exit(1); }
		System.out.println("StackBundleTest: OK");
		System.exit(0);
	}

	/** An open stack file gets another name (Stack Info): what is in its working folder goes along, and nobody else's is touched. */
	private static void renames(File home) throws Exception {
		String two = "か\u3099っこう", one = "がっこう"; //が as two characters (names from an older Mac disk) and as one
		File packed = new File(home, two+".hzb");
		File folder = StackBundle.create(packed);
		File xml = new File(folder, "_stack.xml");
		Files.write(xml.toPath(), "<stackfile>first</stackfile>".getBytes(StandardCharsets.UTF_8));
		check(StackBundle.sync(xml)==null && packed.isFile(), "a stack file to rename");
		Files.write(xml.toPath(), "<stackfile>newer</stackfile>".getBytes(StandardCharsets.UTF_8)); //(not in the file yet)
		String[][] names = {{two, one, "the same characters in another form"}, {one, "Lesson", "another name"}, {"Lesson", "lesson", "other letters' case"}};
		for(String[] n : names){
			File now = StackBundle.rename(new File(home, n[0]+".hzb"), new File(home, n[1]+".hzb"));
			check(now!=null && text(new File(now, "_stack.xml")).contains("newer"), "renamed with its unsaved changes, "+n[2]+": "+now);
			if(now==null) return;
			check(java.util.Arrays.asList(home.list()).contains(n[1]+".hzb") && StackBundle.host(now).equals(new File(home, n[1]+".hzb")), "the file has the name, "+n[2]+": "+StackBundle.host(now));
			folder = now;
		}
		check(StackBundle.sync(new File(folder, "_stack.xml"))==null && entry(new File(home, "lesson.hzb"), "_stack.xml").contains("newer"), "and is written there");

		//another open stack that has no file yet: its working folder is all there is of it
		File unwritten = StackBundle.create(new File(home, "Unwritten.hzb"));
		Files.write(new File(unwritten, "note.txt").toPath(), "only here".getBytes(StandardCharsets.UTF_8));
		check(StackBundle.rename(new File(home, "lesson.hzb"), new File(home, "Unwritten.hzb"))==null, "the name of an open stack without a file is refused");
		check(text(new File(unwritten, "note.txt")).equals("only here") && text(new File(folder, "_stack.xml")).contains("newer") && new File(home, "lesson.hzb").isFile(), "and both are as they were");

		//the same in another HyperZebra that is running (here: the process that started this one)
		long other = ProcessHandle.current().parent().map(ProcessHandle::pid).orElse(-1L);
		if(other>0){
			File marker = new File(unwritten.getParentFile(), "bundle.properties");
			Files.write(marker.toPath(), text(marker).replaceAll("(?m)^pid=.*$", "pid="+other).getBytes(StandardCharsets.UTF_8));
			StackBundle.forgetAll();
			StackBundle.open(new File(home, "lesson.hzb"));
			check(StackBundle.rename(new File(home, "lesson.hzb"), new File(home, "Unwritten.hzb"))==null && new File(unwritten, "note.txt").isFile(), "nor the name of one open in another HyperZebra");
		}
	}

	private static String entry(File packed, String name) throws Exception { return new String(entryBytes(packed, name), StandardCharsets.UTF_8); }
	private static byte[] entryBytes(File packed, String name) throws Exception {
		try(ZipFile zip = new ZipFile(packed)){ ZipEntry e = zip.getEntry(name); return e==null ? new byte[0] : zip.getInputStream(e).readAllBytes(); }
	}
	private static String text(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
	private static void check(boolean ok, String what){
		if(ok) System.out.println("ok: "+what);
		else { failures++; System.err.println("FAIL: "+what); }
	}
}
