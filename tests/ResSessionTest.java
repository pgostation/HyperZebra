import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * The resource editor's working copy (Rsrc.workingCopy / commit): edits, additions, deletions and renumberings
 * stay in the staging folder and the copy's maps until commit writes them into the stack's folder; a dropped copy
 * leaves the stack as it was.
 */
public class ResSessionTest {
	static int failures;
	static void check(boolean ok, String what){ if(!ok){ failures++; System.out.println("FAIL: "+what); } }

	public static void main(String[] args) throws Exception {
		File dir = Files.createTempDirectory("hz-ressession").toFile();
		OStack stack = new OStack(null);
		stack.file = new File(dir, "_stack.xml");
		stack.rsrc = new Rsrc(stack);
		Files.write(new File(dir, "ICON_1000.data").toPath(), bytes(1));
		Files.write(new File(dir, "ICON_1001.data").toPath(), bytes(2));
		Files.write(new File(dir, "STR _128.data").toPath(), bytes(3));
		stack.rsrc.addResource(1000, "ICON", "one", "ICON_1000.data");
		stack.rsrc.addResource(1001, "ICON", "two", "ICON_1001.data");
		stack.rsrc.addResource(128, "STR ", "hello", "STR _128.data");
		stack.changed = false;

		File staging = Files.createTempDirectory("hz-staging").toFile();
		Rsrc work = stack.rsrc.workingCopy(staging);
		check(!work.dirty, "fresh working copy is clean");
		check(work.getRsrcCount("ICON")==2 && work.getRsrcId1("hello","STR ")==128, "working copy lists the resources");
		check(work.getFilePathAll(1000,"ICON").equals(new File(dir,"ICON_1000.data").getPath()), "unedited file read from the stack folder");

		// edit 1000 in the staging folder
		Files.write(work.fileToWrite("ICON_1000.data").toPath(), bytes(9));
		work.markChanged();
		check(work.getFilePathAll(1000,"ICON").equals(new File(staging,"ICON_1000.data").getPath()), "edited file read from the staging folder");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1000.data").toPath()), bytes(1)), "stack file untouched by the edit");
		// delete 1001, add 1002, renumber the string to 129 and rename it
		work.deleteResource("ICON", 1001);
		check(new File(dir,"ICON_1001.data").exists(), "deleting in the working copy keeps the stack file");
		Files.write(work.fileToWrite("ICON_1002.data").toPath(), bytes(4));
		work.addResource(1002, "ICON", "three", "ICON_1002.data");
		work.setIdAndName(work.getResource1(128,"STR "), 129, "bye");
		check(work.getResource1(129,"STR ")!=null && work.getRsrcId1("bye","STR ")==129 && work.getRsrcId1("hello","STR ")==0, "renumber and rename update both maps");
		check(work.dirty, "working copy is dirty after edits");
		check(!stack.changed, "stack not marked changed by working-copy edits");
		check(stack.rsrc.getResource1(1001,"ICON")!=null && stack.rsrc.getResource1(1002,"ICON")==null && stack.rsrc.getResource1(128,"STR ")!=null, "stack maps untouched before commit");

		// commit
		stack.rsrc.commit(work);
		check(!work.dirty, "commit clears the dirty flag");
		check(stack.changed, "commit marks the stack changed");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1000.data").toPath()), bytes(9)), "commit moved the edited file into the stack folder");
		check(!new File(staging,"ICON_1000.data").exists(), "staged file moved out of the staging folder");
		check(!new File(dir,"ICON_1001.data").exists(), "commit trashed the deleted resource's file");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1002.data").toPath()), bytes(4)), "commit added the new file");
		check(stack.rsrc.getResource1(1001,"ICON")==null && stack.rsrc.getResource1(1002,"ICON")!=null, "stack maps follow the working copy");
		check(stack.rsrc.getResource1(129,"STR ")!=null && stack.rsrc.getResource1(128,"STR ")==null && stack.rsrc.getRsrcId1("bye","STR ")==129, "renumbered string committed");
		check(new File(dir,"STR _128.data").exists(), "renumbering keeps the file it still uses");
		check(work.getFilePathAll(1000,"ICON").equals(new File(dir,"ICON_1000.data").getPath()), "after commit the working copy reads the stack file again");

		// a new STR 128 must not write over the file the renumbered 129 still uses
		Rsrc.rsrcClass str129 = work.getResource1(129,"STR ");
		check(work.freeFileName("STR _128.data", null).equals("STR _128-2.data"), "new resource's file name avoids another resource's file");
		check(work.freeFileName("STR _128.data", str129).equals("STR _128.data"), "a resource may keep its own file name");
		check(work.freeFileName("STR _130.data", null).equals("STR _130.data"), "unused file name kept");

		// a second round that is dropped
		Files.write(work.fileToWrite("ICON_1002.data").toPath(), bytes(5));
		work.deleteResource("ICON", 1000);
		work.dirty = false; // discard
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1002.data").toPath()), bytes(4)), "dropped edit leaves the stack file");
		check(stack.rsrc.getResource1(1000,"ICON")!=null && new File(dir,"ICON_1000.data").exists(), "dropped deletion leaves the stack resource");

		externals();
		parked();
		copyBetweenStacks();
		failedWrite();

		if(failures==0) System.out.println("ResSessionTest passed.");
		else { System.out.println("FAIL: "+failures+" problem(s)"); System.exit(1); }
	}

	/** A stack left for a window of its own (StackParking): its session and unsaved working copy are set aside, and when the
	 *  stack comes back (read again: another OStack of the same files) they are its, and Save writes into it. */
	static void parked() throws Exception {
		File dir = Files.createTempDirectory("hz-park").toFile();
		OStack stack = new OStack(null);
		stack.file = new File(dir, "_stack.xml");
		stack.rsrc = new Rsrc(stack);
		Files.write(new File(dir, "ICON_1000.data").toPath(), bytes(1));
		stack.rsrc.addResource(1000, "ICON", "one", "ICON_1000.data");
		ResSession s = ResSession.of(stack);
		Files.write(s.work.fileToWrite("ICON_1000.data").toPath(), bytes(9));
		s.work.markChanged();
		check(ResSession.park(stack)==s && ResSession.find(stack)==null, "the session is set aside from the stack left");
		OStack again = new OStack(null);
		again.file = new File(dir, "_stack.xml");
		again.rsrc = new Rsrc(again);
		again.rsrc.addResource(1000, "ICON", "one", "ICON_1000.data");
		s.unpark(again);
		check(ResSession.find(again)==s && s.stack==again && s.work.ownerstack==again && s.isDirty(), "the stack back has its session and unsaved changes");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1000.data").toPath()), bytes(1)), "nothing written meanwhile");
		check(s.save() && Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1000.data").toPath()), bytes(9)), "Save writes into the stack back");
	}

	/** A save that fails half-way (the second file cannot be written): the stack's files and registrations stay as they
	 *  were, the working copy keeps every edit, and the save succeeds when tried again. */
	static void failedWrite() throws Exception {
		File dir = Files.createTempDirectory("hz-ressession-fail").toFile();
		OStack stack = new OStack(null);
		stack.file = new File(dir, "_stack.xml");
		stack.rsrc = new Rsrc(stack);
		Files.write(new File(dir, "ICON_1.data").toPath(), bytes(1));
		Files.write(new File(dir, "ICON_2.data").toPath(), bytes(2));
		Files.write(new File(dir, "ICON_3.data").toPath(), bytes(3));
		stack.rsrc.addResource(1, "ICON", "a", "ICON_1.data");
		stack.rsrc.addResource(2, "ICON", "b", "ICON_2.data");
		stack.rsrc.addResource(3, "ICON", "c", "ICON_3.data");
		stack.changed = false;
		File staging = Files.createTempDirectory("hz-staging-fail").toFile();
		Rsrc work = stack.rsrc.workingCopy(staging);
		Files.write(work.fileToWrite("ICON_1.data").toPath(), bytes(11));
		Files.write(work.fileToWrite("ICON_2.data").toPath(), bytes(12));
		Files.write(work.fileToWrite("ICON_4.data").toPath(), bytes(14));
		work.addResource(4, "ICON", "d", "ICON_4.data");
		work.deleteResource("ICON", 3);
		work.markChanged();
		Rsrc.commitWriteHook = target -> { if(target.getName().equals("ICON_2.data")) throw new RuntimeException("The disk is full: test"); };
		boolean failed = false;
		try{ stack.rsrc.commit(work); }catch(java.io.IOException e){ failed = true; }
		finally{ Rsrc.commitWriteHook = null; }
		check(failed, "the failing write fails the save");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1.data").toPath()), bytes(1)), "the file written before the failure is the old one again");
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_2.data").toPath()), bytes(2)), "the failing file is untouched");
		check(!new File(dir,"ICON_4.data").exists(), "no new file is left in the stack");
		check(new File(dir,"ICON_3.data").exists() && stack.rsrc.getResource1(3,"ICON")!=null, "the deleted resource is still the stack's");
		check(stack.rsrc.getResource1(4,"ICON")==null && !stack.changed, "the registrations did not change");
		check(work.dirty && work.getFilePathAll(1,"ICON").equals(new File(staging,"ICON_1.data").getPath()), "the working copy keeps the edits");
		check(!new File(staging, ".commit-backup").exists(), "no backup folder is left");
		stack.rsrc.commit(work);
		check(Arrays.equals(Files.readAllBytes(new File(dir,"ICON_1.data").toPath()), bytes(11))
			&& Arrays.equals(Files.readAllBytes(new File(dir,"ICON_2.data").toPath()), bytes(12))
			&& Arrays.equals(Files.readAllBytes(new File(dir,"ICON_4.data").toPath()), bytes(14)), "trying again writes every file");
		check(stack.rsrc.getResource1(4,"ICON")!=null && stack.rsrc.getResource1(3,"ICON")==null && !new File(dir,"ICON_3.data").exists(), "and the registrations");
	}

	/** XCMD/XFCN in the working copy: listed by Mac type, removed/renamed only in the copy, written back by commit. */
	static void externals() throws Exception {
		File dir = Files.createTempDirectory("hz-ressession-x").toFile();
		OStack stack = new OStack(null);
		stack.file = new File(dir, "_stack.xml");
		stack.rsrc = new Rsrc(stack);
		Files.write(new File(dir, "XCMD_68k_100_Foo.data").toPath(), bytes(1));
		Files.write(new File(dir, "XFCN_68k_200_Bar.data").toPath(), bytes(2));
		Files.write(new File(dir, "xcmd_ppc_100_Foo.data").toPath(), bytes(3));
		stack.rsrc.addXcmd(new Rsrc.xcmdClass("100", "command", "Foo", "XCMD_68k_100_Foo.data", "mac68k", "4"));
		stack.rsrc.addXcmd(new Rsrc.xcmdClass("200", "function", "Bar", "XFCN_68k_200_Bar.data", "mac68k", "4"));
		stack.rsrc.addXcmd(new Rsrc.xcmdClass("100", "command", "Foo", "xcmd_ppc_100_Foo.data", "macppc", "4"));
		stack.changed = false;

		Rsrc work = stack.rsrc.workingCopy(Files.createTempDirectory("hz-staging-x").toFile());
		check(work.externalsOfType("XCMD").size()==1 && work.externalsOfType("XFCN").size()==1 && work.externalsOfType("xcmd").size()==1, "externals listed by Mac type");
		check(work.getExternal("XFCN", 200)!=null && work.getExternal("XCMD", 200)==null, "external found by type and ID");
		check(work.externalPath(work.getExternal("XCMD", 100)).equals(new File(dir, "XCMD_68k_100_Foo.data").getPath()), "external read from the stack folder");

		work.deleteExternal(work.getExternal("XFCN", 200));
		work.setExternalIdAndName(work.getExternal("XCMD", 100), 101, "Foo2");
		check(work.dirty && !stack.changed, "external edits only dirty the working copy");
		check(stack.rsrc.hasXcmd("Bar", "function") && stack.rsrc.hasXcmd("Foo", "command") && !stack.rsrc.hasXcmd("Foo2", "command"), "stack externals untouched before commit");
		check(work.hasXcmd("Foo2", "command") && work.getExternalNamed("XCMD", "Foo")==null, "rename re-keys the external");

		stack.rsrc.commit(work);
		check(!stack.rsrc.hasXcmd("Bar", "function") && !new File(dir, "XFCN_68k_200_Bar.data").exists(), "deleted external and its file gone after commit");
		check(stack.rsrc.getxcmdId("Foo2", "command")==101 && new File(dir, "XCMD_68k_100_Foo.data").exists(), "renamed external committed, keeping its file");
		check(stack.rsrc.getExternal("xcmd", 100)!=null, "PowerPC external kept");
	}

	/** Copy in one stack's resource editor, Paste in another's: files and registrations go into the target's working copy. */
	static void copyBetweenStacks() throws Exception {
		File a = Files.createTempDirectory("hz-copy-a").toFile();
		OStack from = new OStack(null);
		from.file = new File(a, "_stack.xml");
		from.rsrc = new Rsrc(from);
		Files.write(new File(a, "XCMD_68k_5_Fade.data").toPath(), bytes(7));
		Files.write(new File(a, "ICON_128.png").toPath(), bytes(8));
		from.rsrc.addXcmd(new Rsrc.xcmdClass("5", "command", "Fade", "XCMD_68k_5_Fade.data", "mac68k", "4"));
		from.rsrc.addResource(128, "ICON", "star", "ICON_128.png");
		Rsrc fromWork = from.rsrc.workingCopy(Files.createTempDirectory("hz-staging-a").toFile());
		String text = ResClipboard.write(fromWork, java.util.List.of(fromWork.getResource1(128, "ICON")), fromWork.externalsOfType("XCMD"));
		check(text!=null && text.startsWith("<resourceclips>") && text.contains("<external>"), "copy writes the clip list with the external");

		File b = Files.createTempDirectory("hz-copy-b").toFile();
		OStack to = new OStack(null);
		to.file = new File(b, "_stack.xml");
		to.rsrc = new Rsrc(to);
		Files.write(new File(b, "ICON_128.png").toPath(), bytes(1));
		Files.write(new File(b, "XCMD_68k_5_Other.data").toPath(), bytes(2));
		to.rsrc.addResource(128, "ICON", "mine", "ICON_128.png");
		to.rsrc.addXcmd(new Rsrc.xcmdClass("5", "command", "Other", "XCMD_68k_5_Other.data", "mac68k", "4"));
		to.changed = false;
		Rsrc toWork = to.rsrc.workingCopy(Files.createTempDirectory("hz-staging-b").toFile());
		check(ResClipboard.conflicts(toWork, text)==2, "both pasted resources clash by ID");

		java.util.List<ResClipboard.Pasted> pasted = ResClipboard.paste(toWork, text, false);
		check(pasted.size()==2, "unique-ID paste adds both");
		Rsrc.xcmdClass fade = toWork.getExternalNamed("XCMD", "Fade");
		check(fade!=null && fade.id!=5 && toWork.getExternal("XCMD", 5).name.equals("Other"), "pasted external got an unused ID");
		check(toWork.getRsrcCount("ICON")==2 && toWork.getResource1(128, "ICON").name.equals("mine"), "pasted icon got an unused ID");
		check(!to.rsrc.hasXcmd("Fade", "command"), "target stack untouched before Save");

		to.rsrc.commit(toWork);
		Rsrc.xcmdClass saved = to.rsrc.getXcmd("Fade", "command");
		check(saved!=null && Arrays.equals(Files.readAllBytes(new File(b, saved.filename).toPath()), bytes(7)), "pasted XCMD's code saved into the target stack");
		check(to.rsrc.hasXcmd("Other", "command") && Arrays.equals(Files.readAllBytes(new File(b, "XCMD_68k_5_Other.data").toPath()), bytes(2)), "the target's own XCMD stays");

		// pasting again with Replace: the same-named external is replaced, keeping the copied ID
		Rsrc again = to.rsrc.workingCopy(Files.createTempDirectory("hz-staging-c").toFile());
		ResClipboard.paste(again, text, true);
		to.rsrc.commit(again);
		check(to.rsrc.getxcmdId("Fade", "command")==5 && !to.rsrc.hasXcmd("Other", "command"), "replace paste takes the copied ID and name");
		check(to.rsrc.getResource1(128, "ICON").name.equals("star"), "replace paste replaced the icon");
		int fades = 0;
		for(Rsrc.xcmdClass x : to.rsrc.getXcmdResources()) if(x.name.equals("Fade")) fades++;
		check(fades==1, "one external per name after replacing");
	}

	static byte[] bytes(int v){ return new byte[]{(byte)v,(byte)v,(byte)v,(byte)v}; }
}
