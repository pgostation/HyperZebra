import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;

/**
 * What keeps a stack's virus out, without a stack running (StackGuardLiveTest has the running scripts): the Home stack and
 * HyperZebra's settings in the {@link Sandbox}, the known virus in {@link StackVirusScan}, {@link HomeGuard}'s record of Home's
 * code, and {@link XmlSafe}. The virus's lines here are its headers only, around harmless bodies. Headless; Home is a scratch folder.
 */
public final class StackGuardTest {
	private static int prompts;
	private static Sandbox.Answer next = Sandbox.Answer.DENY;
	private static Sandbox.Request last;

	public static void main(String[] args) throws Exception {
		System.clearProperty("hz.sandbox");
		Sandbox.enabled = true;
		Sandbox.decider = r -> { prompts++; last = r; return next; };
		File home = new File(Files.createTempDirectory("hz-guard").toFile(), "home");
		home.mkdirs();
		Field folder = HomeStack.class.getDeclaredField("folder");
		folder.setAccessible(true);
		folder.set(null, home);
		Sandbox.forgetBuiltInFolders();
		sandbox(home);
		virusScan();
		handlers();
		homeGuard(home);
		xml(home.getParentFile());
		System.out.println("StackGuardTest OK");
	}

	private static void sandbox(File home) throws Exception {
		File script = new File(home, "_stack.xml");
		Files.write(script.toPath(), new byte[]{1});
		assertTrue(Sandbox.allowFile(script, Sandbox.Access.READ, "Stranger"), "everyone reads Home");
		assertEquals(0, prompts, "reading Home is not asked about");
		next = Sandbox.Answer.DENY;
		assertTrue(!Sandbox.allowFile(script, Sandbox.Access.WRITE, "Stranger"), "changing Home is refused when the user says no");
		assertEquals(1, prompts, "changing Home is asked about");
		assertTrue(last.note.contains("every stack"), "the question says why: "+last.note);
		assertTrue(!Sandbox.isBuiltIn(script), "Home is not open to all, so a deleted Home goes to Deleted Files");
		assertTrue(!Sandbox.allowedWithoutAsking(script, Sandbox.Level.WRITE, "Stranger"), "a program opening Home to write asks at the write");
		prompts = 0;
		File inHome = new File(home, "new-resource");
		Sandbox.grant("Neighbour", home, true, Sandbox.Level.READ);
		assertTrue(!Sandbox.allowFile(inHome, Sandbox.Access.WRITE, "Neighbour"), "no new file in Home beside a read grant");
		assertEquals(1, prompts, "and that is asked about");

		// the access policies: nothing hosted gets at them, whatever its policy or the user's preference
		prompts = 0;
		File settings = new File(AppPaths.stateDirectory(), "launcher.properties");
		Sandbox.enabled = false;
		assertTrue(!Sandbox.allowFile(settings, Sandbox.Access.WRITE, "Stranger"), "launcher.properties is never written by hosted code");
		assertTrue(!Sandbox.allowFile(settings, Sandbox.Access.READ, "Stranger"), "nor read");
		assertTrue(!Sandbox.allowFile(new File(HomeGuard.place(), "scripts.sha256"), Sandbox.Access.WRITE, "Stranger"), "nor the guard's record");
		Sandbox.enabled = true;
		assertEquals(0, prompts, "refused without a dialog");

		assertEquals("Home", Sandbox.stackRequester(script), "Home's requester");
		assertEquals("Home", Sandbox.stackRequester(home), "Home's requester, by its folder");
		File impostor = new File(home.getParentFile(), "home.hzb");
		assertTrue(!"Home".equalsIgnoreCase(Sandbox.stackRequester(impostor)), "a stack called home.hzb has no share in Home's grants");
	}

	private static void virusScan(){
		List<String> script = Arrays.asList("on idle", "  mine", "end idle", "",
			"on openbackground --merryxmas", "merryxmas 1", "end openbackground", "",
			"on closeBackground  -- MerryXmas", "merryxmas 2", "end closeBackground", "",
			"on idle --merryxmas", "merryxmas 3", "end idle", "",
			"on merryxmas key", "beep", "end merryxmas", "",
			"function lastlines afterline,stuff", "return 1", "end lastlines", "",
			"on mouseUp", "beep", "end mouseUp");
		assertTrue(StackVirusScan.infected(script), "the marked handlers are found");
		ArrayList<String> clean = StackVirusScan.cleaned(script);
		assertEquals(Arrays.asList("on idle", "  mine", "end idle", "", "on mouseUp", "beep", "end mouseUp"), clean, "only the virus goes");
		assertTrue(!StackVirusScan.infected(clean), "and it is gone");
		assertTrue(!StackVirusScan.infected(Arrays.asList("-- blocker", "--on idle --merryxmas", "--on closebackground --merryxmas", "put \"on idle --merryxmas\" into key")),
			"a vaccine's commented lines and strings are no infection");
		assertTrue(!StackVirusScan.infected(null), "a stack without a script");
		List<String> damaged = Arrays.asList("on idle --merryxmas", "beep");
		assertEquals(damaged, StackVirusScan.cleaned(damaged), "a handler without its end stays: nothing is cut blindly");
	}

	private static void handlers(){
		String before = "on mouseUp\nbeep\nend mouseUp\n\nfunction f\nreturn 1\nend f";
		assertEquals("", StackGuard.changedHandlers(before, "on mouseUp\nbeep\nend mouseUp"), "taking a handler away adds nothing");
		assertEquals("", StackGuard.changedHandlers(before, "-- a comment\n"+before), "nor does a comment");
		String changed = StackGuard.changedHandlers(before, "on mouseUp\nbeep 2\nend mouseUp\n\non idle\nend idle\n\nfunction f\nreturn 1\nend f");
		assertTrue(changed.contains("mouseup") && changed.contains("idle") && !changed.contains("f,") && !changed.endsWith(" f"), "a changed and a new handler are named: "+changed);
		StringBuilder many = new StringBuilder();
		for(int i=0; i<12; i++) many.append("on h").append(i).append("\nend h").append(i).append('\n');
		assertTrue(StackGuard.changedHandlers("", many.toString()).endsWith("…"), "a long list is cut");
	}

	private static String stack(String stackScript, String fieldText){
		return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<stackfile><stack><script>"+stackScript+"</script></stack>"+
			"<card><field><text>"+fieldText+"</text><script>on x\nend x</script></field></card></stackfile>";
	}

	private static void homeGuard(File home) throws Exception {
		File xml = new File(home, "_stack.xml");
		List<String> asked = new ArrayList<String>();
		boolean[] restore = {false};
		HomeGuard.decider = changes -> { asked.add(changes); return restore[0]; };
		Files.write(xml.toPath(), stack("on one\nend one", "Name").getBytes(StandardCharsets.UTF_8));
		HomeGuard.startUp();
		assertEquals(0, asked.size(), "the first run records Home");
		File copies = new File(HomeGuard.place(), "Backups");
		assertEquals(1, copies.list().length, "and keeps a copy");

		Files.write(xml.toPath(), stack("on one\nend one", "Another name").getBytes(StandardCharsets.UTF_8));
		HomeGuard.startUp();
		assertEquals(0, asked.size(), "a field's text is no code");

		String clean = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
		Files.write(xml.toPath(), stack("on one\nend one\n\non idle\nend idle", "Another name").getBytes(StandardCharsets.UTF_8));
		restore[0] = true;
		HomeGuard.startUp();
		assertEquals(1, asked.size(), "a new handler found at start-up is told");
		assertTrue(asked.get(0).contains("idle"), "by name: "+asked.get(0));
		assertTrue(new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8).contains("<text>Name</text>"), "going back restores the copy");
		HomeGuard.startUp();
		assertEquals(1, asked.size(), "and that is clean");

		Files.write(xml.toPath(), stack("on two\nend two", "Name").getBytes(StandardCharsets.UTF_8));
		restore[0] = false;
		HomeGuard.startUp();
		assertEquals(2, asked.size(), "told again");
		HomeGuard.startUp();
		assertEquals(2, asked.size(), "keeping it makes it the known code");
		assertEquals(2, copies.list().length, "with a copy of its own");

		Files.write(xml.toPath(), stack("on three\nend three", "Name").getBytes(StandardCharsets.UTF_8));
		HomeGuard.saved(xml);
		HomeGuard.startUp();
		assertEquals(2, asked.size(), "HyperZebra's own save needs no warning");

		Files.write(xml.toPath(), stack("on four\nend four", "Name").getBytes(StandardCharsets.UTF_8));
		HomeGuard.beforeSave(xml);
		assertEquals(3, asked.size(), "a change on disk behind an open Home is told at the save");
		HomeGuard.saved(xml);

		for(int i=0; i<8; i++){
			Files.write(xml.toPath(), stack("on v"+i+"\nend v"+i, "Name").getBytes(StandardCharsets.UTF_8));
			HomeGuard.saved(xml);
			Thread.sleep(2); //the copies are named by the millisecond
		}
		assertEquals(5, copies.list().length, "five copies are kept");

		// a new Home of HyperZebra's making: the record of the one before says nothing about it
		Files.write(xml.toPath(), stack("on installed\nend installed", "Name").getBytes(StandardCharsets.UTF_8));
		HomeGuard.installed();
		int told = asked.size();
		HomeGuard.startUp();
		assertEquals(told, asked.size(), "a Home HyperZebra installed is no change");

		// the project tree's Home and a packaged app's have different code and share the state folder
		File other = new File(home.getParentFile(), "other-home");
		other.mkdirs();
		Files.write(new File(other, "_stack.xml").toPath(), stack("on another\nend another", "Name").getBytes(StandardCharsets.UTF_8));
		Field folder = HomeStack.class.getDeclaredField("folder");
		folder.setAccessible(true);
		folder.set(null, other);
		HomeGuard.startUp();
		assertEquals(told, asked.size(), "another Home in the same state folder is no change");
		Files.write(new File(other, "_stack.xml").toPath(), stack("on changed\nend changed", "Name").getBytes(StandardCharsets.UTF_8));
		restore[0] = true;
		HomeGuard.startUp();
		assertEquals(told+1, asked.size(), "but that Home is guarded too");
		assertTrue(new String(Files.readAllBytes(new File(other, "_stack.xml").toPath()), StandardCharsets.UTF_8).contains("on another"), "from a copy of its own");
		folder.set(null, home);
		HomeGuard.startUp();
		assertEquals(told+1, asked.size(), "and the first Home's record stands");
		HomeGuard.decider = null;
		assertTrue(clean.contains("Another name"), "test premise");
	}

	private static void xml(File dir) throws Exception {
		File secret = new File(dir, "secret.txt");
		Files.write(secret.toPath(), "SECRET-ABC".getBytes(StandardCharsets.UTF_8));
		String doctype = "<!DOCTYPE s [<!ENTITY x SYSTEM \""+secret.toURI()+"\">]>";
		String read = "";
		try{
			XMLStreamReader r = XmlSafe.input().createXMLStreamReader(new StringReader("<?xml version=\"1.0\"?>"+doctype+"<s>&x;</s>"));
			while(r.hasNext()) if(r.next()==XMLStreamConstants.CHARACTERS) read += r.getText();
		}catch(Exception refused){}
		assertTrue(!read.contains("SECRET"), "the pull parser reads no external entity: "+read);
		read = "";
		try{
			read = XmlSafe.dom().newDocumentBuilder().parse(new ByteArrayInputStream(("<?xml version=\"1.0\"?>"+doctype+"<s>&x;</s>").getBytes(StandardCharsets.UTF_8))).getDocumentElement().getTextContent();
		}catch(Exception refused){}
		assertTrue(!read.contains("SECRET"), "nor the DOM parser: "+read);
		String plist = "<?xml version=\"1.0\"?><!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://127.0.0.1:9/nothing.dtd\"><plist><string>Kept</string></plist>";
		assertEquals("Kept", XmlSafe.dom().newDocumentBuilder().parse(new ByteArrayInputStream(plist.getBytes(StandardCharsets.UTF_8))).getDocumentElement().getTextContent(),
			"a property list keeps its DOCTYPE, which is not fetched");
	}

	private static void assertTrue(boolean condition, String message){ if(!condition) throw new AssertionError(message); }
	private static void assertEquals(Object expected, Object actual, String message){ if(expected==null ? actual!=null : !expected.equals(actual)) throw new AssertionError(message+": expected "+expected+", got "+actual); }
}
