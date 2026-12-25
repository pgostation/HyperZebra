import java.awt.Dialog;
import java.awt.Window;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.swing.SwingUtilities;

/**
 * Several stacks running at once (StackSpaces, MULTI-STACK-ja.md): three stacks the user opens loop at the same time in card
 * windows and globals of their own; one opened again comes to the front; an answer in one leaves the others running and not
 * blocked; a script that goes to a stack open beside it closes it there first; the launcher lists, closes and force quits each;
 * a setting reaches them all; quitting closes every stack with its closeStack and its save. First, with no screen, that what the
 * spaces share is public (package-private access fails between class loaders). Runs copies of a test stack; needs a screen.
 */
public class StacksTogetherTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } else System.out.println("ok: "+name); }
	static boolean waitFor(java.util.function.BooleanSupplier condition, long ms) throws InterruptedException {
		long end = System.currentTimeMillis()+ms;
		while(!condition.getAsBoolean()){ if(System.currentTimeMillis()>end) return false; Thread.sleep(30); }
		return true;
	}

	/** Every member of a shared class another space can meet, public. */
	static void sharedClassesArePublic() throws Exception {
		List<String> hidden = new ArrayList<String>();
		for(String name : StackSpaces.SHARED) publicOnly(Class.forName(name), hidden);
		check(hidden.isEmpty(), "the shared classes' members are public or private: "+hidden);
	}
	static void publicOnly(Class<?> c, List<String> hidden){
		if(Modifier.isPrivate(c.getModifiers()) || c.isAnonymousClass()) return;
		if(!Modifier.isPublic(c.getModifiers())) hidden.add(c.getName());
		List<Member> all = new ArrayList<Member>();
		Collections.addAll(all, c.getDeclaredFields()); Collections.addAll(all, c.getDeclaredMethods()); Collections.addAll(all, c.getDeclaredConstructors());
		for(Member m : all) if(!m.isSynthetic() && !Modifier.isPublic(m.getModifiers()) && !Modifier.isPrivate(m.getModifiers())
			&& !(c==StackSpaces.class && m.getName().equals("shared"))) hidden.add(c.getName()+"."+m.getName());
		for(Class<?> in : c.getDeclaredClasses()) publicOnly(in, hidden);
	}

	/** A space's engine from outside: reflection into the classes of its loader. */
	static final class Engine {
		final StackSpaces.Space space; final ClassLoader loader;
		Engine(StackSpaces.Space s){ space = s; loader = s.getClass().getClassLoader(); }
		Object field(String cls, String name) { try{ Field f = Class.forName(cls, false, loader).getDeclaredField(name); f.setAccessible(true); return f.get(null); }catch(Exception e){ throw new RuntimeException(e); } }
		void script(String s) {
			try{ Method m = Class.forName("TTalk", false, loader).getDeclaredMethod("CallMessage", String.class, String.class, Class.forName("OObject", false, loader), boolean.class, boolean.class); m.setAccessible(true); m.invoke(null, s, "", null, false, true); }
			catch(Exception e){ throw new RuntimeException(e); }
		}
		String global(String name) {
			try{
				Object data = field("TTalk", "globalData");
				Method index = data.getClass().getDeclaredMethod("indexOfName", String.class); index.setAccessible(true);
				int i = (Integer)index.invoke(data, name.toLowerCase());
				if(i<0) return null;
				Field v = data.getClass().getDeclaredField("valueList"); v.setAccessible(true);
				Object list = v.get(data); Method get = list.getClass().getMethod("get", int.class); get.setAccessible(true);
				return (String)get.invoke(list, i);
			}catch(Exception e){ throw new RuntimeException(e); }
		}
		double number(String name) { String s = global(name); return s==null || s.isEmpty() ? 0 : Double.parseDouble(s); }
	}
	static Engine showing(File f){ StackSpaces.Space s = GLauncher.spaceShowing(f); return s==null ? null : new Engine(s); }
	static Engine opened(File f) throws Exception {
		waitFor(() -> { StackSpaces.Space s = GLauncher.spaceShowing(f); return s!=null && s.scriptIdle() && s.cardWindowShown(); }, 60000);
		Thread.sleep(300);
		return showing(f);
	}
	static void open(File f) throws Exception { SwingUtilities.invokeAndWait(() -> PCARD.openFiles(Collections.singletonList(f), false)); }

	static final String SCRIPT = "\"on spin\" & return & \"global gN,gStop,gWho\" & return & \"put empty into gStop\" & return & \"repeat until gStop is true\" & return & \"add 1 to gN\" & return & \"wait 1 tick\" & return & \"end repeat\" & return & \"end spin\" & return & \"on closeStack\" & return & \"put 1 into card field 1\" & return & \"open file \" & quote & \"%s\" & quote & return & \"write \" & quote & \"closed\" & quote & \" to file \" & quote & \"%s\" & quote & return & \"close file \" & quote & \"%s\" & quote & return & \"end closeStack\"";

	public static void main(String[] args) throws Exception {
		sharedClassesArePublic();
		Path dir = Files.createTempDirectory("hztogether").toRealPath();
		System.setProperty("hz.state.dir", dir.resolve("state").toString());
		System.setProperty("hz.language", "en");
		File[] stack = new File[3]; File[] note = new File[3];
		for(int i=0; i<3; i++){
			stack[i] = dir.resolve("Stack "+(char)('A'+i)+".hzb").toFile();
			note[i] = dir.resolve("closed "+(char)('A'+i)+".txt").toFile();
			NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), stack[i].toPath());
		}
		new Thread(() -> { try{ PCARD.main(new String[]{stack[0].getPath()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		if(!waitFor(() -> GLauncher.instance!=null && GLauncher.openStack()!=null && TTalk.idle, 60000)){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		Engine[] e = new Engine[3];
		e[0] = opened(stack[0]);
		check(e[0]!=null && e[0].space==StackSpaces.main() && !StackSpaces.several(), "one stack: the main space only");

		long start = System.currentTimeMillis();
		open(stack[1]);
		e[1] = opened(stack[1]);
		System.out.println("   second stack open after "+(System.currentTimeMillis()-start-300)+" ms");
		open(stack[2]);
		e[2] = opened(stack[2]);
		check(e[1]!=null && e[2]!=null && StackSpaces.extras().size()==2 && e[1].loader!=e[2].loader && e[0].loader!=e[1].loader, "three stacks in three spaces");
		check(GLauncher.openStacks().size()==3 && GLauncher.runningStacks().size()==3, "the launcher lists them all as running: "+GLauncher.openStacks());
		if(failures>0){ System.exit(1); }

		// a card copied in A is pasted in B with its background and the text of its fields
		for(String line : new String[]{"set the userLevel to 5", "create background field \"Together\"", "put \"Taro\" into background field \"Together\"", "doMenu \"Copy Card\""}) run(e[0], line);
		String cards = value(e[1], "the number of cards"), bgs = value(e[1], "the number of backgrounds");
		run(e[1], "set the userLevel to 5");
		run(e[1], "doMenu \"Paste Card\"");
		check(Integer.parseInt(value(e[1], "the number of cards"))==Integer.parseInt(cards)+1, "a card copied in A is pasted in B");
		check(Integer.parseInt(value(e[1], "the number of backgrounds"))==Integer.parseInt(bgs)+1 && "Taro".equals(value(e[1], "background field \"Together\"")),
			"with its background and its text: "+value(e[1], "background field \"Together\""));
		run(e[1], "doMenu \"Delete Card\"");
		SharedClipboard.scene = new SharedClipboard.Scene(new java.lang.ref.WeakReference<>(null), "x", java.util.Map.of());
		Class<?> theirs = Class.forName("SharedClipboard", false, e[1].loader);
		check(theirs==SharedClipboard.class, "a thing copied in a 3D space is there for B too");
		SharedClipboard.scene = null;

		// all three loop at the same time, with globals of their own
		for(int i=0; i<3; i++){
			e[i].script("set the script of this stack to "+String.format(SCRIPT, note[i], note[i], note[i]));
			e[i].script("global gWho\rput \""+(char)('A'+i)+"\" into gWho");
			e[i].script("spin");
		}
		check(waitFor(() -> e[0].number("gN")>5 && e[1].number("gN")>5 && e[2].number("gN")>5, 8000), "all three loops run");
		double[] before = new double[3];
		for(int i=0; i<3; i++) before[i] = e[i].number("gN");
		Thread.sleep(1500);
		boolean together = true; String counts = "";
		for(int i=0; i<3; i++){ double d = e[i].number("gN")-before[i]; counts += " "+(int)d; if(d<20 || e[i].space.scriptIdle()) together = false; }
		check(together, "in the same 1.5 s each went on:"+counts);
		check("A".equals(e[0].global("gWho")) && "B".equals(e[1].global("gWho")) && "C".equals(e[2].global("gWho")), "globals of their own");
		check(e[0].space.cardWindowShown() && e[1].space.cardWindowShown() && e[2].space.cardWindowShown(), "three card windows on show");

		// windows and events told apart
		check(OwnWindows.ours(PCARD.pc) && !OwnWindows.ours(e[1].space.cardWindow()) && OwnWindows.spaceOf(e[1].space.cardWindow())==e[1].space, "each window is its space's");

		// opened again: to the front, not twice
		open(stack[1]);
		Thread.sleep(500);
		check(StackSpaces.extras().size()==2 && GLauncher.openStacks().size()==3 && showing(stack[1]).space==e[1].space, "a stack opened again is not open twice");

		// an answer in B: A and C go on, and Java blocks neither of their windows
		e[1].script("global gStop\rput true into gStop"); //(waits behind the loop: stop it from outside)
		stopLoop(e[1]);
		check(waitFor(() -> e[1].space.scriptIdle(), 5000), "B's loop ended");
		e[1].script("answer \"B waits\"");
		check(waitFor(() -> !StackSpaces.ownDialogs.isEmpty() && StackSpaces.ownDialogs.get(0).isShowing(), 5000), "B's answer is on show");
		double a = e[0].number("gN"), c = e[2].number("gN");
		Thread.sleep(700);
		check(e[0].number("gN")>a+5 && e[2].number("gN")>c+5 && !e[1].space.scriptIdle(), "A and C go on while B waits for its answer");
		check(PCARD.pc.getModalExclusionType()==Dialog.ModalExclusionType.APPLICATION_EXCLUDE && e[2].space.cardWindow().getModalExclusionType()==Dialog.ModalExclusionType.APPLICATION_EXCLUDE
			&& e[1].space.cardWindow().getModalExclusionType()==Dialog.ModalExclusionType.NO_EXCLUDE, "only B's window waits for it");
		// A asks too: both dialogs at once, each its own
		stopLoop(e[0]);
		waitFor(() -> e[0].space.scriptIdle(), 5000);
		e[0].script("answer \"A waits\"");
		check(waitFor(() -> StackSpaces.ownDialogs.size()==2 && StackSpaces.ownDialogs.get(1).isShowing(), 5000), "A's answer beside it");
		List<Dialog> dialogs = new ArrayList<Dialog>(StackSpaces.ownDialogs);
		SwingUtilities.invokeAndWait(() -> dialogs.get(0).dispose());
		check(waitFor(() -> e[1].space.scriptIdle(), 5000) && dialogs.get(1).isShowing() && !e[0].space.scriptIdle(), "B's is answered while A's stays");
		SwingUtilities.invokeAndWait(() -> dialogs.get(1).dispose());
		check(waitFor(() -> e[0].space.scriptIdle(), 5000) && StackSpaces.ownDialogs.isEmpty(), "A's is answered");
		check(e[2].space.cardWindow().getModalExclusionType()==Dialog.ModalExclusionType.NO_EXCLUDE && PCARD.pc.getModalExclusionType()==Dialog.ModalExclusionType.NO_EXCLUDE, "the windows are as before");

		// a setting of the launcher reaches the others
		boolean was = PCARD.runWarnings;
		PCARD.setRunWarnings(!was);
		check(waitFor(() -> e[1].field("PCARD", "runWarnings").equals(!was) && e[2].field("PCARD", "runWarnings").equals(!was), 3000), "a setting changed reaches every stack");
		PCARD.setRunWarnings(was);

		// B goes to C by script: C closes in its space first (its closeStack, its save), then opens in B's
		e[1].script("go to stack \""+stack[2].getPath()+"\"");
		check(waitFor(() -> { Engine now = showing(stack[2]); return now!=null && now.space==e[1].space; }, 15000), "a script's go takes over the stack open beside it");
		//(its window hides just after it lets go of the stack: PCARD.emptyWindow)
		check(note[2].isFile() && waitFor(() -> e[2].space.free() && !e[2].space.cardWindowShown(), 3000), "C closed with its messages where it was");
		check(note[1].isFile() && GLauncher.openStacks().size()==2, "B was left as by any go: "+GLauncher.openStacks());

		// the free space is used again; close and force quit from the launcher
		open(stack[1]);
		Engine again = opened(stack[1]);
		check(again!=null && again.space==e[2].space && StackSpaces.extras().size()==2, "the free space takes the next stack");
		again.script("spin"); waitFor(() -> !again.space.scriptIdle(), 3000);
		GLauncher.forceQuitAnswerForTest = 0;
		boolean[] forced = new boolean[1];
		SwingUtilities.invokeAndWait(() -> forced[0] = GLauncher.instance.confirmForceQuitStack(stack[1]));
		check(forced[0] && waitFor(() -> again.space.free(), 6000) && !e[0].space.free(), "force quit closes that one only");
		List<List<String>> rows = new ArrayList<List<String>>();
		SwingUtilities.invokeAndWait(() -> { GAppInfoWindow.showWindow(GLauncher.instance); rows.addAll(GAppInfoWindow.contentsForTest()); });
		check(rows.size()==2 && rows.stream().allMatch(r -> r.contains("Kind=Stack")), "Running Programs lists the two left: "+rows.size());

		// the main space's stack closes: the launcher stays away while another stack is open
		note[0].delete(); note[2].delete();
		SwingUtilities.invokeAndWait(() -> GLauncher.instance.setVisible(false));
		StackSpaces.main().close(stack[0]);
		check(waitFor(() -> StackSpaces.main().free(), 6000), "A closed");
		Thread.sleep(700);
		check(!GLauncher.instance.isVisible() && e[1].space.cardWindowShown(), "C is still open: no launcher in front of it");
		open(stack[0]);
		check(opened(stack[0]).space==StackSpaces.main(), "the main space takes a stack again");

		// quitting closes every stack, each with its messages and its save
		note[0].delete();
		boolean[] exit = new boolean[1];
		QuitSequence.exitAction = () -> exit[0] = true;
		PCARD.exit();
		check(waitFor(() -> exit[0], 20000), "HyperZebra quits");
		check(note[0].isFile() && note[2].isFile(), "every stack got its closeStack");
		check(e[1].space.free(), "the stack beside it is closed");

		System.out.println(failures==0 ? "StacksTogetherTest: all passed" : "StacksTogetherTest: "+failures+" failure(s)");
		System.exit(failures==0 ? 0 : 1);
	}
	static void run(Engine e, String line) throws Exception { e.script(line); Thread.sleep(50); check(waitFor(() -> e.space.scriptIdle(), 8000), line); Thread.sleep(150); }
	static String value(Engine e, String expression) throws Exception { run(e, "global gValue\rput "+expression+" into gValue"); return e.global("gValue"); }
	/** gStop set from outside the script thread, which is in the loop. */
	static void stopLoop(Engine e) throws Exception {
		Method m = Class.forName("TTalk", false, e.loader).getDeclaredMethod("requestUserAbort"); m.setAccessible(true); m.invoke(null);
	}
}
