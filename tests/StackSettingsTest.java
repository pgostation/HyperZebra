import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Files;

/**
 * A HyperZebra stack's own settings (StackSettings, "Individual Stack Settings…"): stored in LauncherStore by the stack's
 * folder like a program's, they apply when the stack opens - its zoom, its keys for Command/Option/Control (GUI's key[]),
 * Control-key shortcuts - and its access policy and saved places reach Sandbox under the stack's requester name, also for
 * a stack opened by its _stack.xml. Headless; the access dialog is a scripted decider that counts the questions.
 */
public final class StackSettingsTest {
	private static int prompts;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-stacksettings").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		System.clearProperty("hz.sandbox");
		LauncherStore.enabled=true;
		Sandbox.enabled=true;
		Sandbox.decider=r->{prompts++;return Sandbox.Answer.DENY;};

		File stack=new File(dir,"Game.hzb");
		if(!stack.mkdirs())throw new AssertionError("stack folder");
		Files.write(new File(stack,"_stack.xml").toPath(),"<stack/>".getBytes("UTF-8"));
		File other=new File(dir,"Other.hzb");other.mkdirs();
		Files.write(new File(other,"_stack.xml").toPath(),"<stack/>".getBytes("UTF-8"));
		assertTrue(GAppSettingsDialog.isStack(stack),"a stack folder gets the stack's dialog");
		assertTrue(GAppSettingsDialog.isStack(new File(stack,"_stack.xml")),"...also by its _stack.xml");
		assertTrue(!GAppSettingsDialog.isStack(new File(dir,"nothing")),"not a stack");

		// stored by the folder; applied when the stack opens (by its _stack.xml, as OStack keeps its path)
		AppSettings s=new AppSettings();
		s.screenScale=DisplayZoom.CHOICES[DisplayZoom.CHOICES.length-1];
		s.modifierKeys="command=X;option=CONTROL@right";
		s.controlKeys=Boolean.TRUE;
		s.gamepadMapping="button 1=SPACE";
		s.accessPolicy="deny";
		LauncherStore.get().putSettings(stack,s);
		OStack opened=new OStack(null);opened.path=new File(stack,"_stack.xml").getPath();
		StackSettings.apply(opened);
		assertTrue(StackSettings.isOpen(stack),"the open stack is known by its folder");
		assertEquals(s.screenScale,StackSettings.zoom,"the stack's zoom");
		assertEquals(Boolean.TRUE,StackSettings.controlKeys,"Control-key shortcuts");
		assertEquals(14,ModifierKeys.ownModifierIndex(KeyEvent.VK_X,KeyEvent.KEY_LOCATION_STANDARD),"X is Command");
		assertEquals(12,ModifierKeys.ownModifierIndex(KeyEvent.VK_CONTROL,KeyEvent.KEY_LOCATION_RIGHT),"right Control is Option");
		assertEquals(-1,ModifierKeys.ownModifierIndex(KeyEvent.VK_CONTROL,KeyEvent.KEY_LOCATION_LEFT),"left Control stays Control");
		assertTrue(ModifierKeys.hasOwnKey(14)&&ModifierKeys.hasOwnKey(12)&&!ModifierKeys.hasOwnKey(13),"own keys for Command and Option only");

		// GUI's key[]: the own key sets the modifier, the given-away default no longer does
		javax.swing.JPanel source=new javax.swing.JPanel();
		GUI.clearModifierKeys();
		KeyEvent x=new KeyEvent(source,KeyEvent.KEY_PRESSED,0,0,KeyEvent.VK_X,'x',KeyEvent.KEY_LOCATION_STANDARD);
		assertTrue(GUI.ownModifierKey(x),"X is the stack's own Command key");
		assertTrue(GUI.key[14]>=2,"Command is down while X is held");
		assertTrue(GUI.key['X']==0,"X itself is not down");
		KeyEvent s2=new KeyEvent(source,KeyEvent.KEY_PRESSED,0,0,KeyEvent.VK_S,'s',KeyEvent.KEY_LOCATION_STANDARD);
		assertTrue(GUI.commandDown(s2),"S with X held is Command-S");
		assertTrue(GUI.ownModifierHeld(),"characters typed now are not text");
		assertTrue(!GUI.ownModifierKey(s2),"S is an ordinary key");
		GUI.ownModifierKey(new KeyEvent(source,KeyEvent.KEY_RELEASED,0,0,KeyEvent.VK_X,'x',KeyEvent.KEY_LOCATION_STANDARD));
		assertTrue(GUI.key[14]<2,"Command is up when X is released");
		assertTrue(!GUI.commandDown(new KeyEvent(source,KeyEvent.KEY_PRESSED,0,KeyEvent.META_DOWN_MASK,KeyEvent.VK_S,'s',KeyEvent.KEY_LOCATION_STANDARD)),
			"Meta is not Command any more in this stack");
		GUI.syncModifiers(new KeyEvent(source,KeyEvent.KEY_PRESSED,0,KeyEvent.META_DOWN_MASK,KeyEvent.VK_A,'a',KeyEvent.KEY_LOCATION_STANDARD));
		assertTrue(GUI.key[14]<2,"an event carrying Meta does not set Command either");

		// the stack's access policy: "deny" refuses outside its folders without a dialog, by its requester name
		Sandbox.stackOpened(new File(stack,"_stack.xml"));
		File outside=Files.createTempDirectory("hz-stacksettings-out").toFile();
		File secret=new File(outside,"secret.txt");Files.write(secret.toPath(),new byte[]{1});
		assertTrue(!Sandbox.allowFile(secret,Sandbox.Access.READ,"Game"),"the stack's own policy refuses");
		assertEquals(0,prompts,"...without asking");
		assertTrue(Sandbox.allowFile(new File(stack,"data.txt"),Sandbox.Access.WRITE,"Game"),"its own bundle stays its own");
		LauncherStore.get().putAccessPolicy(stack,"allow");
		assertTrue(Sandbox.allowFile(secret,Sandbox.Access.READ,"Game"),"\"always allow\" allows without asking");
		assertEquals(0,prompts,"...without a dialog");
		LauncherStore.get().putAccessPolicy(stack,null);
		assertTrue(!Sandbox.allowFile(new File(outside,"other.txt"),Sandbox.Access.READ,"Game"),"following the settings asks again");
		assertEquals(1,prompts,"...with a dialog");

		// a place allowed "and below" before is the stack's again when it opens next (Individual Stack Settings lists it)
		File kept=Files.createTempDirectory("hz-stacksettings-kept").toFile();
		LauncherStore.get().addGrant(other,Sandbox.Level.READ.key()+"\t"+Sandbox.canonical(kept));
		assertTrue(!Sandbox.allowedWithoutAsking(new File(kept,"a.txt"),Sandbox.Level.READ,"Other"),"not allowed before the stack opens");
		Sandbox.stackOpened(other);
		assertTrue(Sandbox.allowedWithoutAsking(new File(kept,"a.txt"),Sandbox.Level.READ,"Other"),"the saved place is allowed once it opens");
		assertTrue(!Sandbox.allowedWithoutAsking(new File(kept,"a.txt"),Sandbox.Level.READ,"Game"),"...for that stack only");
		Sandbox.forgetGrant(other,Sandbox.Level.READ.key()+"\t"+Sandbox.canonical(kept));
		assertTrue(!Sandbox.allowedWithoutAsking(new File(kept,"a.txt"),Sandbox.Level.READ,"Other"),"a place removed in its settings is not allowed any more");

		// another stack with no settings follows the shared ones
		OStack plain=new OStack(null);plain.path=new File(other,"_stack.xml").getPath();
		StackSettings.apply(plain);
		assertEquals(null,StackSettings.zoom,"no own zoom");
		assertEquals(null,StackSettings.modifierKeys,"default keys");
		assertTrue(!GUI.commandDown(new KeyEvent(source,KeyEvent.KEY_PRESSED,0,0,KeyEvent.VK_S,'s',KeyEvent.KEY_LOCATION_STANDARD)),"no Command without a key");
		StackSettings.clear();
		assertTrue(!StackSettings.isOpen(stack)&&StackSettings.zoom==null,"closed: nothing applies");
		System.out.println("StackSettingsTest: ok");
		System.exit(0);
	}

	private static void assertTrue(boolean b,String what){if(!b)throw new AssertionError(what);}
	private static void assertEquals(Object expected,Object actual,String what){
		if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(what+": expected "+expected+", got "+actual);
	}
}
