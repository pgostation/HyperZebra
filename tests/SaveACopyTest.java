import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * File > Save a Copy… (StackSaving.saveACopy / saveACopyFromMenu): the stack's pending changes are written first, then its
 * whole .hzb folder is packed into a stack file (.hzb ZIP) of the chosen name (pictures too, sealed files still sealed, no
 * temporary files); the open
 * stack keeps its own file. An existing name, a place inside the stack itself and a write the permission gate refuses
 * leave nothing behind. Headless, with the file dialog and the permission dialog replaced by scripted answers.
 * (doMenu "Save a Copy..." from a script is in NavigationTest, which has the menus.)
 */
public class SaveACopyTest {
	private static int failures;

	public static void main(String[] args) throws Exception {
		Sandbox.enabled = true; //the preference lives outside the scratch home on macOS
		final int[] asked = {0};
		final Sandbox.Answer[] answer = {Sandbox.Answer.ALLOW_ONCE};
		Sandbox.decider = r -> { asked[0]++; return answer[0]; };

		File home = Files.createTempDirectory("hz-saveacopy").toFile();
		File bundle = new File(home, "Diary.hzb");
		bundle.mkdirs();
		Files.write(new File(bundle, "BG_1.png").toPath(), new byte[]{1, 2, 3});
		new File(bundle, "resource").mkdirs();
		Files.write(new File(bundle, "resource/ICON_128.png").toPath(), new byte[]{4, 5});
		OStack stack = StackSavingTest.stack(bundle);
		XMLwrite writer = XMLwrite.withoutAutosave(stack);
		stack.saveXML = writer;
		OCard card = stack.cdCacheList.get(0);
		check(writer.saveStackNow(), "the stack is written");
		Files.write(new File(bundle, "_stack.xml.12345.tmp").toPath(), new byte[]{9}); //an unfinished write of the autosave
		File original = stack.file;

		//pending edits are written, then everything is copied
		card.name = "Tuesday";
		card.changed = true;
		File out = Files.createTempDirectory("hz-saveacopy-out").toFile();
		String failure = StackSaving.saveACopy(stack, new File(out, "Diary copy"), "Diary");
		check(failure==null, "the copy is saved: "+failure);
		File copy = new File(out, "Diary copy.hzb");
		check(StackBundle.isPacked(copy) && has(copy, "_stack.xml"), "the copy is a stack file with its stack in it");
		check(entryText(copy, "_stack.xml").contains("Tuesday"), "the copy holds the unsaved change");
		check(text(original).contains("Tuesday"), "the change was saved to the stack itself first");
		check(!writer.needsSave(), "nothing is left unsaved");
		check(has(copy, "BG_1.png") && has(copy, "resource/ICON_128.png"), "pictures and resources go along");
		check(!has(copy, "_stack.xml.12345.tmp"), "temporary files are not copied");
		check(stack.file.equals(original), "the open stack keeps its file: "+stack.file);
		check(asked[0]==1, "the permission gate was asked for the new place ("+asked[0]+")");

		//later changes go to the stack, not to the copy
		card.name = "Wednesday";
		card.changed = true;
		check(writer.saveStackNow(), "saved again");
		check(text(original).contains("Wednesday") && !entryText(copy, "_stack.xml").contains("Wednesday"), "the copy is not the stack");

		//an existing name is not replaced
		failure = StackSaving.saveACopy(stack, new File(out, "Diary copy.hzb"), "Diary");
		check(failure!=null && failure.startsWith("A file with that name already exists"), "an existing name is refused: "+failure);

		//not inside the stack's own folder (the copy would copy itself)
		failure = StackSaving.saveACopy(stack, new File(bundle, "Inner"), "Diary");
		check(failure!=null && !new File(bundle, "Inner.hzb").exists(), "a copy inside the stack is refused: "+failure);

		//the permission gate says no: nothing is written there
		answer[0] = Sandbox.Answer.DENY;
		failure = StackSaving.saveACopy(stack, new File(out, "Denied"), "Diary");
		check(failure!=null && failure.startsWith("Writing is not allowed"), "a refused place is reported: "+failure);
		check(!new File(out, "Denied.hzb").exists(), "nothing is left at a refused place");
		answer[0] = Sandbox.Answer.ALLOW_ONCE;

		//a stack with a password: the copy stays sealed (the same protection, the same pictures key)
		stack.setPassword("waldo");
		stack.changed = true;
		failure = StackSaving.saveACopy(stack, new File(out, "Sealed"), "Diary");
		check(failure==null, "a protected stack is copied: "+failure);
		byte[] sealedCopy = StackSavingTest.entry(new File(out, "Sealed.hzb"), "_stack.xml");
		check(StackSeal.isSealed(sealedCopy), "the copy's stack file is sealed");
		check(java.util.Arrays.equals(sealedCopy, Files.readAllBytes(original.toPath())), "...byte for byte the stack's");
		check(new String(StackSeal.unseal(sealedCopy, null), StandardCharsets.UTF_8).contains("Wednesday"), "...and opens to the same stack");
		stack.setPassword("");

		//the menu item: the file dialog (here a hook) names the copy; Cancel makes nothing
		StackSaving.copyChooser = s -> new File(out, "From Menu");
		check(StackSaving.saveACopyFromMenu(stack)==null && has(new File(out, "From Menu.hzb"), "_stack.xml"), "Save a Copy… from the menu");
		int before = out.list().length;
		StackSaving.copyChooser = s -> null;
		check(StackSaving.saveACopyFromMenu(stack)==null && out.list().length==before, "Cancel makes no copy");
		StackSaving.copyChooser = s -> new File(out, "From Menu");
		check(StackSaving.saveACopyFromMenu(stack)!=null, "the menu reports an existing name");
		StackSaving.copyChooser = null;

		//a place that cannot be written: the half-made copy is removed
		File locked = Files.createTempDirectory("hz-saveacopy-locked").toFile();
		locked.setWritable(false);
		if(!locked.canWrite()){
			failure = StackSaving.saveACopy(stack, new File(locked, "Nowhere"), "Diary");
			check(failure!=null && failure.startsWith("Writing is not allowed"), "an unwritable folder is reported: "+failure);
			check(locked.list().length==0, "nothing is left there");
		}else TestSkip.part("running as a user permissions do not stop: the unwritable folder is not checked");
		locked.setWritable(true);

		//a "can't modify" stack is copied as it is on disk (its changes are not written, by design)
		stack.cantModify = true;
		card.name = "Thursday";
		card.changed = true;
		failure = StackSaving.saveACopy(stack, new File(out, "Locked"), "Diary");
		check(failure==null && !entryText(new File(out, "Locked.hzb"), "_stack.xml").contains("Thursday"), "can't modify: the copy is the stack on disk");

		//a stack that is not a folder stack cannot be copied this way
		OStack single = StackSavingTest.stack(bundle);
		single.file = new File(home, "Plain.stack");
		check(!StackSaving.canSaveElsewhere(single) && StackSaving.saveACopy(single, new File(out, "Plain"), "Diary")!=null, "only folder stacks");

		Sandbox.decider = null;
		if(failures>0){ System.err.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("SaveACopyTest passed");
		System.exit(0);
	}

	private static boolean has(File packed, String name) throws java.io.IOException {
		try(java.util.zip.ZipFile zip = new java.util.zip.ZipFile(packed)){ return zip.getEntry(name)!=null; }
	}

	private static String entryText(File packed, String name) throws java.io.IOException {
		return new String(StackSavingTest.entry(packed, name), StandardCharsets.UTF_8);
	}

	private static String text(File f) throws java.io.IOException {
		return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
	}

	private static void check(boolean ok, String message){
		if(!ok){ failures++; System.err.println("FAIL: "+message); }
	}
}
