import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * A stack whose write fails is never taken for a saved one (XMLwrite, StackSaving): the change flags stay set until the
 * file is on disk, the failure says why, closing asks (Try Again / Save Elsewhere… / keep it open) and "Save Elsewhere…"
 * goes on with a copy of the stack as a stack file (.hzb ZIP) in the new place. Headless, with scripted answers in place of the dialogs.
 */
public class StackSavingTest {
	private static int failures;

	public static void main(String[] args) throws Exception {
		File home = Files.createTempDirectory("hz-stacksave").toFile();
		File bundle = new File(home, "Diary.hzb");
		bundle.mkdirs();
		Files.write(new File(bundle, "BG_1.png").toPath(), new byte[]{1, 2, 3}); //the bundle's other files (pictures) go along with a copy
		OStack stack = stack(bundle);
		XMLwrite writer = XMLwrite.withoutAutosave(stack);
		stack.saveXML = writer;
		OCard card = stack.cdCacheList.get(0);

		//a write that reaches the disk clears the flags
		card.changed = true;
		check(writer.saveStackNow(), "the stack is written");
		check(stack.file.isFile(), "_stack.xml exists");
		check(!card.changed && !stack.changed && !writer.needsSave(), "the flags are cleared after a successful write");
		check(writer.lastError==null, "no error after a successful write");
		byte[] saved = Files.readAllBytes(stack.file.toPath());

		//a stack only read has nothing to write: its resources and hidden parts marked it as changed, and the autosave wrote the
		//file again a second after it opened
		OButton hidden = new OButton(card, card.newPartId());
		hidden.setVisible(false);
		card.btnList.add(hidden);
		card.partsList.add(hidden);
		stack.rsrc.addResource(1, "ICON", "one", "ICON_1.png");
		check(writer.needsSave(), "a hidden button and a resource added are changes");
		check(writer.saveStackNow(), "they are written");
		OStack read = new OStack(null);
		read.rsrc = new Rsrc(read);
		read.file = stack.file;
		read.path = stack.file.getPath();
		read.scriptList = new java.util.ArrayList<>();
		check(XMLRead.readToc(read.path, read), "the stack is read");
		check(read.rsrc.getResource1(1, "ICON")!=null && read.cdCacheList.get(0).btnList.size()==1 && !read.cdCacheList.get(0).btnList.get(0).getVisible(), "with its resource and its hidden button");
		check(!StackXml.needsSave(read), "a stack only read has nothing to write");
		card.btnList.remove(hidden);
		card.partsList.remove(hidden);
		stack.rsrc = new Rsrc(stack);
		card.changed = true;
		check(writer.saveStackNow(), "as it was again");
		saved = Files.readAllBytes(stack.file.toPath());

		//a write that fails (no permission) leaves every change marked
		bundle.setWritable(false);
		stack.file.setWritable(false);
		boolean permissionsWork = !bundle.canWrite(); //root ignores them
		if(permissionsWork){
			card.name = "Tuesday";
			card.changed = true;
			check(!writer.saveStackNow(), "the failed write is reported");
			check(writer.lastError!=null && writer.lastError.startsWith("Writing is not allowed"), "...with the reason: "+writer.lastError);
			check(card.changed && stack.changed && writer.needsSave(), "the changes stay marked as unsaved");
			check(java.util.Arrays.equals(saved, Files.readAllBytes(stack.file.toPath())), "the old file is untouched");

			//closing asks; Try Again then "keep it open": nothing thrown away
			final int[] asked = {0};
			StackSaving.decider = (s, why) -> ++asked[0]==1 ? StackSaving.Choice.RETRY : StackSaving.Choice.STOP;
			check(!StackSaving.ensureSaved(stack, StackSaving.Purpose.CLOSE), "the user kept the stack open");
			check(asked[0]==2, "Try Again wrote once more and asked again ("+asked[0]+")");
			check(writer.needsSave(), "still unsaved");

			//Save Elsewhere…: the stack goes on in a copy at the new place, a stack file (.hzb ZIP) with the folder's files
			final File elsewhere = new File(Files.createTempDirectory("hz-stacksave-elsewhere").toFile(), "Diary copy");
			StackSaving.decider = (s, why) -> StackSaving.Choice.SAVE_ELSEWHERE;
			StackSaving.elsewhereChooser = s -> elsewhere;
			check(StackSaving.ensureSaved(stack, StackSaving.Purpose.CLOSE), "saved elsewhere, the stack may close");
			File copy = new File(elsewhere.getPath()+".hzb");
			check(StackBundle.isPacked(copy) && copy.getCanonicalFile().equals(StackBundle.packedOf(stack.file)), "the stack goes on from the copy: "+stack.file);
			check(new String(entry(copy, "_stack.xml"), StandardCharsets.UTF_8).contains("Tuesday"), "the copy holds the change");
			check(entry(copy, "BG_1.png").length==3, "the folder's other files were copied");
			check(!writer.needsSave() && writer.lastError==null, "saved");
			check(java.util.Arrays.equals(saved, Files.readAllBytes(new File(bundle, "_stack.xml").toPath())), "the original stays as it was");

			//a place that cannot be written either: the stack stays where it was and the copy is removed
			bundle.setWritable(true);
			File locked = Files.createTempDirectory("hz-stacksave-locked").toFile();
			locked.setWritable(false);
			card.changed = true;
			File before = stack.file;
			check(!StackSaving.saveTo(stack, new File(locked, "Nowhere")), "a folder that cannot be written is refused");
			check(stack.file.equals(before), "the stack still saves to its place");
			locked.setWritable(true);
			StackSaving.decider = null; StackSaving.elsewhereChooser = null;
		}else TestSkip.part("running as a user permissions do not stop: the failed save is not checked");
		bundle.setWritable(true);
		new File(bundle, "_stack.xml").setWritable(true);

		//the reasons in words the user can act on
		File f = new File(home, "x");
		check(XMLwrite.describe(new IOException("No space left on device"), f).startsWith("The disk is full"), "a full disk");
		check(XMLwrite.describe(new java.nio.file.AccessDeniedException(f.getPath()), f).startsWith("Writing is not allowed"), "no permission");
		check(StackSaving.reason("The disk is full: /x").startsWith("The disk is full."), "the reason is shown on its own line");

		//a "can't modify" stack is not written, by design: nothing to report
		stack.cantModify = true;
		card.changed = true;
		check(writer.saveStackNow(), "can't modify: nothing to write");
		check(StackSaving.ensureSaved(stack, StackSaving.Purpose.CLOSE), "...and closing goes ahead");

		//a stack with no versions and no patterns (one converted from OpenXTalk): the core's writer (hz mcp, the browser
		//player) writes it as the desktop's does, leaving the versions out (null again when read), patterns empty
		OStack bare = stack(new File(home, "Bare.hzb"));
		bare.createdByVersion = null; bare.lastCompactedVersion = null; bare.firstEditedVersion = null;
		java.util.Arrays.fill(bare.Pattern, null);
		Platform desktop = Platform.get();
		byte[] jdk = StackXml.snapshot(bare), core = null;
		try{
			Platform.set(new PortablePlatform());
			core = StackXml.snapshot(bare);
		}catch(RuntimeException e){
			check(false, "the core's writer stops on a stack with no versions: "+e);
		}finally{
			Platform.set(desktop);
		}
		check(core!=null && java.util.Arrays.equals(jdk, core), "both writers write the same XML");
		String bareXml = new String(jdk, StandardCharsets.UTF_8);
		check(!bareXml.contains("<lastCompactedVersion>") && !bareXml.contains("<openVersion>") && !bareXml.contains("<createdByVersion>"), "unknown versions are left out");
		check(bareXml.contains("<pattern></pattern>"), "a missing pattern is empty");

		if(failures>0){ System.err.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("StackSavingTest passed");
		System.exit(0);
	}

	/** A small stack (one background, one card) whose file is _stack.xml in {@code bundle}. */
	static OStack stack(File bundle){
		OStack s = new OStack(null);
		s.name = "Diary"; s.width = 512; s.height = 342;
		s.file = new File(bundle, "_stack.xml");
		s.path = s.file.getPath();
		s.legacyTextEncoding = StackTextEncoding.ROMAN;
		s.scriptList = new java.util.ArrayList<String>();
		OBackground bg = new OBackground(s);
		bg.id = 0x0902;
		if(!s.bgCacheList.contains(bg)) s.bgCacheList.add(bg);
		OCard card = new OCard(s);
		card.id = 0x0801; card.bgid = bg.id; card.name = "Monday";
		if(!s.cdCacheList.contains(card)) s.cdCacheList.add(card);
		s.cardIdList.add(card.id);
		s.firstCard = card.id; s.firstBg = bg.id;
		return s;
	}

	/** An entry of a stack file (.hzb ZIP), empty when it has none. */
	static byte[] entry(File packed, String name) throws IOException {
		try(java.util.zip.ZipFile zip = new java.util.zip.ZipFile(packed)){
			java.util.zip.ZipEntry e = zip.getEntry(name);
			return e==null ? new byte[0] : zip.getInputStream(e).readAllBytes();
		}
	}

	private static void check(boolean ok, String message){
		if(!ok){ failures++; System.err.println("FAIL: "+message); }
	}
}
