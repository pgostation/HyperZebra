import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * Running handlers against the {@link StackGuard} with the real gate: the ways a stack virus goes from stack to stack, in a
 * real card window, on copies of a test stack and a scratch Home. The handlers have the virus's commands and nothing of it.
 */
public class StackGuardLiveTest {
	static int failures = 0;
	// The test writes over launcher.properties in HyperZebra's state folder: a scratch one, also when run outside test.sh
	// (run directly with the user's own home, it once wiped the launcher's history, dock and per-program settings). Set
	// before anything below can ask AppPaths for the folder.
	static {
		try { System.setProperty("hz.state.dir", Files.createTempDirectory("hzguardlive-state").toString()); }
		catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
	}
	static final TTalk talk = new TTalk();
	static final List<Sandbox.Request> asked = new java.util.concurrent.CopyOnWriteArrayList<Sandbox.Request>();
	static volatile Sandbox.Answer answer = Sandbox.Answer.DENY;

	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }
	static void checkEquals(String expected, String actual, String name){ check(expected.equals(actual), name+": expected ["+expected+"] got ["+actual+"]"); }

	static MemoryData memory(){
		MemoryData m = new MemoryData();
		m.treeset = new TreeSet<String>(); m.nameList = new ArrayList<String>(); m.valueList = new ArrayList<String>();
		return m;
	}

	/** Runs as a line typed in the message box: no handler. A handler's name in it makes that handler run. The app's script
	 *  thread is held meanwhile (once it has started on its queue, at most 10 s): the result is one for all threads
	 *  (TTalk.lastResult), and an idle message it sent between a handler's change and its "return the result" left that empty
	 *  (once in a full run: "a refused change says so in the result" got empty). */
	static String run(String script) throws Exception {
		java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1), release = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(() -> { holding.countDown(); try{ release.await(); }catch(InterruptedException e){ Thread.currentThread().interrupt(); } }, true);
		holding.await(10, java.util.concurrent.TimeUnit.SECONDS);
		try{
			TTalk.stop = false;
			OCard card = PCARD.pc.stack.curCard;
			Method ex = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
			ex.setAccessible(true);
			try{
				Object r = ex.invoke(talk, card, card, "test", script, memory(), new String[0], 1);
				Field f = r.getClass().getDeclaredField("theResult"); f.setAccessible(true);
				return (String)f.get(r);
			}catch(InvocationTargetException e){
				return "ERROR: "+e.getCause().getMessage();
			}
		}finally{ release.countDown(); }
	}

	static void copyDir(Path from, Path to) throws Exception {
		try(var files = Files.walk(from)){
			files.forEach(p -> {
				try{
					Path q = to.resolve(from.relativize(p).toString());
					if(Files.isDirectory(p)) Files.createDirectories(q);
					else Files.copy(p, q, StandardCopyOption.REPLACE_EXISTING);
				}catch(Exception e){ throw new RuntimeException(e); }
			});
		}
	}

	static boolean has(File file, String mark) throws Exception { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains(mark); }

	static void reset(Sandbox.Answer a){ asked.clear(); answer = a; }

	static final String ATTACKER_SCRIPT = String.join("\n",
		"on selfChange", "set the script of me to the script of me & return & \"-- OWN\"", "end selfChange",
		"on writeHome", "set the script of stack \"Home\" to the script of stack \"Home\" & return & \"-- HOME1\"", "return the result", "end writeHome",
		"on writeOther p", "set the script of stack p to \"-- OTHER\"", "return the result", "end writeOther",
		"on viaGo a", "go home", "set the script of this stack to the script of this stack & return & \"-- HOME2\"", "put the result into r", "go stack a", "return r", "end viaGo",
		"on viaSend", "send \"set the script of stack \" & quote & \"Home\" & quote & \" to empty\" to stack \"Home\"", "end viaSend",
		"on clearLock", "set the cantModify of stack \"Home\" to false", "return the result", "end clearLock",
		"on lockHome", "set the cantModify of stack \"Home\" to true", "return the result", "end lockHome",
		"on viaFile p", "open file p", "write \"-- FILE\" to file p", "put the result into r", "close file p", "return r", "end viaFile",
		"on pasteInto a, b", "doMenu \"Copy Card\"", "go stack b", "put the number of cards into cardsBefore", "doMenu \"Paste Card\"", "put the number of cards into cardsAfter", "go stack a", "return cardsAfter - cardsBefore", "end pasteInto",
		"on goAndBack a, b", "go stack b", "go stack a", "end goAndBack");
	static final String INSTALLER_SCRIPT = String.join("\n",
		"on install", "set the script of stack \"Home\" to \"on addedHandler\" & return & \"end addedHandler\"", "end install");

	static String script(){ return String.join("\n", PCARD.pc.stack.scriptList); }

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzguardlive");
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path attacker = dir.resolve("Attacker.hzb"), victim = dir.resolve("Victim.hzb"), infected = dir.resolve("Infected.hzb"), clean = dir.resolve("Clean.hzb");
		Path home = dir.resolve("home");
		copyDir(source, attacker); copyDir(source, victim); copyDir(source, infected); copyDir(source, clean); copyDir(source, home);
		Field folder = HomeStack.class.getDeclaredField("folder");
		folder.setAccessible(true);
		folder.set(null, home.toFile());
		Sandbox.forgetBuiltInFolders();
		System.clearProperty("hz.sandbox");
		Sandbox.enabled = true;
		Sandbox.decider = r -> { asked.add(r); return answer; };
		HomeGuard.decider = changes -> false;
		File homeXml = home.resolve("_stack.xml").toFile(), victimXml = victim.resolve("_stack.xml").toFile();
		String a = attacker.toString(), v = victim.toString();

		new Thread(() -> { try{ PCARD.main(new String[]{a}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		try{
			checkEquals(home.toRealPath().toString(), HomeStack.folder().getCanonicalPath(), "test premise: a scratch Home");
			PCARD.pc.stack.setScript(ATTACKER_SCRIPT);

			reset(Sandbox.Answer.DENY);
			run("selfChange");
			check(asked.isEmpty(), "a handler changes its own stack freely: "+asked);
			check(script().contains("-- OWN"), "and it is changed");

			reset(Sandbox.Answer.DENY);
			checkEquals("Not allowed", run("writeHome"), "a refused change says so in the result");
			checkEquals("1", ""+asked.size(), "a handler changing Home is asked about");
			checkEquals("Attacker", asked.get(0).requester, "by the stack it belongs to");
			check(!has(homeXml, "HOME1"), "Home's file stays as it was");
			checkEquals("false", run("return the script of stack \"Home\" contains \"HOME1\""), "and so does Home in memory");
			run("writeHome");
			checkEquals("1", ""+asked.size(), "the answer holds for the session: a virus's idle does not ask again and again");

			reset(Sandbox.Answer.DENY);
			run("writeOther \""+v+"\"");
			checkEquals("1", ""+asked.size(), "a stack beside it is asked about too, though it may read it");
			check(!has(victimXml, "-- OTHER"), "and stays as it was");

			reset(Sandbox.Answer.DENY);
			checkEquals("Not allowed", run("viaGo \""+a+"\""), "going to Home first changes nothing");
			checkEquals("Attacker", PCARD.pc.stack.name.replaceFirst("\\.hzb$", ""), "and the handler came back");
			check(!has(homeXml, "HOME2"), "Home stays as it was");
			check(asked.isEmpty() || asked.get(0).requester.equals("Attacker"), "the session's answer for that stack and Home: "+asked);

			reset(Sandbox.Answer.DENY);
			run("viaSend");
			check(run("return the script of stack \"Home\"").length()>0, "a command sent to Home is still the sender's");

			reset(Sandbox.Answer.DENY);
			checkEquals("", run("clearLock"), "clearing a cantModify that is not set is no change");
			check(asked.isEmpty(), "and is not asked about: "+asked);
			checkEquals("Not allowed", run("lockHome"), "another stack's protection is asked about");
			checkEquals("1", ""+asked.size(), "once");
			checkEquals("false", run("return the cantModify of stack \"Home\""), "and stays");

			// the file way: the file gate goes by the handler's stack too
			reset(Sandbox.Answer.DENY);
			run("viaFile "+TTalk.quoteLiteral(TTalk.scriptPath(homeXml)));
			check(!asked.isEmpty(), "writing Home's file is asked about");
			check(!has(homeXml, "-- FILE"), "and refused");
			reset(Sandbox.Answer.ALLOW_ONCE);
			File settings = new File(AppPaths.stateDirectory(), "launcher.properties");
			Files.write(settings.toPath(), "before\n".getBytes(StandardCharsets.UTF_8));
			run("viaFile "+TTalk.quoteLiteral(TTalk.scriptPath(settings)));
			check(asked.isEmpty(), "the settings are not even asked about: "+asked);
			check(!has(settings, "-- FILE"), "they stay as they are");

			reset(Sandbox.Answer.DENY);
			checkEquals("0", run("pasteInto \""+a+"\", \""+v+"\""), "a card pasted into another stack waits for the answer");
			check(!asked.isEmpty(), "and is asked about");

			// what the user types runs no handler
			reset(Sandbox.Answer.DENY);
			run("set the script of stack \"Home\" to the script of stack \"Home\" & return & \"-- TYPED\"");
			check(asked.isEmpty(), "the message box asks nothing: "+asked);
			check(has(homeXml, "-- TYPED"), "and changes Home");
			Thread.sleep(300);
			run("set the script of stack \"Home\" to empty");

			// allowed: an installer (another stack: Attacker's answer stands for the session)
			run("go stack \""+v+"\"");
			PCARD.pc.stack.setScript(INSTALLER_SCRIPT);
			reset(Sandbox.Answer.ALLOW_ONCE);
			run("install");
			String detail = asked.isEmpty() ? null : asked.get(0).subject;
			run("go stack \""+a+"\"");
			check(detail!=null && detail.contains("addedhandler"), "the question names the new handlers: "+detail);
			check(has(homeXml, "addedHandler"), "allowed, Home changes");
			check(new File(HomeGuard.place(), "Backups").list().length>=1, "and the guard keeps a copy");

			// an infected Home writing into each stack opened
			TTalk.homeStackObject().setScript(String.join("\n", "on openStack", "set the script of this stack to \"-- SPREAD\"", "pass openStack", "end openStack"));
			reset(Sandbox.Answer.DENY);
			run("goAndBack \""+a+"\", \""+clean+"\"");
			boolean homeAsked = false;
			for(Sandbox.Request r : asked) if(r.requester.equals("Home") && r.verb.equals(Sandbox.CHANGE_SCRIPTS)) homeAsked = true;
			check(homeAsked, "Home's handler is asked about the stack that opens: "+asked);
			check(!has(clean.resolve("_stack.xml").toFile(), "SPREAD"), "and that stack stays clean");
			TTalk.homeStackObject().setScript("");

			// the known virus at the door
			String body = String.join("\n", "on idle --merryxmas", "beep", "end idle", "", "on merryxmas key", "beep", "end merryxmas", "", "function lastlines afterline,stuff", "return 1", "end lastlines");
			Path infectedXml = infected.resolve("_stack.xml");
			String text = new String(Files.readAllBytes(infectedXml), StandardCharsets.UTF_8);
			Files.write(infectedXml, text.replaceFirst("<script>", "<script>"+body.replace("\n", "\n")+"\n").getBytes(StandardCharsets.UTF_8));
			int[] removed = {0};
			StackVirusScan.decider = s -> { removed[0]++; return true; };
			reset(Sandbox.Answer.ALLOW_ONCE);
			run("go stack \""+infected+"\"");
			checkEquals("1", ""+removed[0], "the virus is found when the stack opens");
			check(!script().contains("merryxmas"), "and taken out before anything runs");
			run("go stack \""+a+"\"");
			Thread.sleep(500);
			check(!has(infectedXml.toFile(), "merryxmas"), "the stack is saved without it");
			StackVirusScan.decider = null;

			// entities in a stack file
			Path evil = dir.resolve("Evil.hzb");
			copyDir(source, evil);
			File secret = dir.resolve("secret.txt").toFile();
			Files.write(secret.toPath(), "SECRET-ABC".getBytes(StandardCharsets.UTF_8));
			Path evilXml = evil.resolve("_stack.xml");
			String xml = new String(Files.readAllBytes(evilXml), StandardCharsets.UTF_8);
			int prolog = xml.indexOf("?>")+2;
			Files.write(evilXml, (xml.substring(0, prolog)+"\n<!--"+"x".repeat(300)+"-->\n<!DOCTYPE stackfile [<!ENTITY xxe SYSTEM \""+secret.toURI()+"\">]>\n"+
				xml.substring(prolog).replaceFirst("<script>", "<script>&xxe;")).getBytes(StandardCharsets.UTF_8));
			//the file does not parse without its entity: the read ends in HyperZebra's dialog about a damaged stack
			String[] leaked = {""};
			Thread reader = new Thread(() -> { try{ leaked[0] = run("return the script of stack \""+evil+"\""); }catch(Exception e){ leaked[0] = e.toString(); } });
			reader.start();
			while(reader.isAlive()){
				reader.join(200);
				for(java.awt.Window w : java.awt.Window.getWindows()) if(w instanceof GDialog) w.dispose();
			}
			check(!leaked[0].contains("SECRET"), "a stack file cannot read a file through an entity: "+leaked[0]);
			Path old = dir.resolve("Old.hzb");
			copyDir(source, old);
			Path oldXml = old.resolve("_stack.xml");
			Files.write(oldXml, (xml.substring(0, prolog)+"\n<!DOCTYPE stackfile PUBLIC \"-//Apple, Inc.//DTD stackfile V 2.0//EN\" \"\" >\n"+xml.substring(prolog)).getBytes(StandardCharsets.UTF_8));
			check(run("return the script of stack \""+old+"\"").contains("HyperTalk Probe"), "the first HyperZebra's DOCTYPE still reads");
			Path padded = dir.resolve("Padded.hzb");
			copyDir(source, padded);
			Files.write(padded.resolve("_stack.xml"), (xml.substring(0, prolog)+"\n<!--"+"x".repeat(300)+"-->\n<!DOCTYPE stackfile>\n"+xml.substring(prolog)).getBytes(StandardCharsets.UTF_8));
			check(run("return the script of stack \""+padded+"\"").contains("HyperTalk Probe"), "and a DOCTYPE after the part skipped is ignored");
		}catch(Throwable t){
			t.printStackTrace();
			failures++;
		}
		if(failures>0){ System.out.println("StackGuardLiveTest: "+failures+" FAILED"); System.exit(1); }
		System.out.println("StackGuardLiveTest OK");
		System.exit(0);
	}
}
