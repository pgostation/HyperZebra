import java.awt.event.KeyEvent;
import java.util.Arrays;

/**
 * A program's own keys for Command, Option and Control (ModifierKeys): the default keys (Ctrl is both Command and Control
 * off macOS), an ordinary key made Command (Ctrl is then Control alone, the key is a modifier source), one side of Ctrl made
 * Command, the stored form's round trip (also as LauncherStore per-program settings). Headless.
 */
public class ModifierKeysTest {
	static final int L=KeyEvent.KEY_LOCATION_LEFT,R=KeyEvent.KEY_LOCATION_RIGHT,S=KeyEvent.KEY_LOCATION_STANDARD;
	static int mods(ModifierKeys m,boolean mac,int... vkAndLocation){
		Integer[] held=new Integer[vkAndLocation.length/2];
		for(int i=0;i<held.length;i++)held[i]=ModifierKeys.held(vkAndLocation[2*i],vkAndLocation[2*i+1]);
		return m.modifiers(Arrays.asList(held),mac);
	}
	static void check(int got,int expected,String what){if(got!=expected)throw new AssertionError(what+": expected $"+Integer.toHexString(expected)+" but got $"+Integer.toHexString(got));}

	static void testDefaults(){
		ModifierKeys m=new ModifierKeys();
		if(!m.isEmpty())throw new AssertionError("empty");
		check(mods(m,false,KeyEvent.VK_CONTROL,L),0x1100,"Ctrl off macOS is Command and Control");
		check(mods(m,true,KeyEvent.VK_CONTROL,L),0x1000,"Control on macOS");
		check(mods(m,true,KeyEvent.VK_META,L),0x100,"Command on macOS");
		check(mods(m,false,KeyEvent.VK_SHIFT,L,KeyEvent.VK_ALT,L),0xA00,"Shift and Option");
	}
	static void testOrdinaryKeyAsCommand(){ // F1GP: Shift accelerates, Control brakes, Command steers right
		ModifierKeys m=ModifierKeys.parse("command=X");
		check(mods(m,false,KeyEvent.VK_SHIFT,L,KeyEvent.VK_CONTROL,L),0x1200,"Shift and Ctrl without Command");
		check(mods(m,false,KeyEvent.VK_X,S),0x100,"X is Command");
		check(mods(m,false,KeyEvent.VK_SHIFT,L,KeyEvent.VK_X,S),0x300,"Shift and X");
		if(!m.isSource(KeyEvent.VK_X,S)||m.isSource(KeyEvent.VK_CONTROL,L)||m.isSource(KeyEvent.VK_Z,S))throw new AssertionError("sources");
	}
	static void testSides(){
		ModifierKeys m=ModifierKeys.parse("command=CONTROL@right;option=Z");
		check(mods(m,false,KeyEvent.VK_CONTROL,R),0x100,"right Ctrl is Command alone");
		check(mods(m,false,KeyEvent.VK_CONTROL,L),0x1000,"left Ctrl is Control alone");
		check(mods(m,false,KeyEvent.VK_ALT,L),0,"Alt no longer Option");
		check(mods(m,false,KeyEvent.VK_Z,S),0x800,"Z is Option");
		if(!m.isSource(KeyEvent.VK_CONTROL,R)||m.isSource(KeyEvent.VK_CONTROL,L))throw new AssertionError("sided source");
		ModifierKeys swap=ModifierKeys.parse("command=ALT;option=CONTROL"); // a modifier given away loses its default meaning
		check(mods(swap,false,KeyEvent.VK_CONTROL,L),0x800,"Ctrl is Option alone");
		check(mods(swap,false,KeyEvent.VK_ALT,R),0x100,"Alt (either side) is Command");
	}
	static void testFormat(){
		ModifierKeys m=ModifierKeys.parse(" Command = x ; control=CONTROL@left;option=nosuchkey;bogus=A");
		if(!"command=X;control=CONTROL@left".equals(m.format()))throw new AssertionError(m.format());
		if(!ModifierKeys.parse(m.format()).format().equals(m.format()))throw new AssertionError("round trip");
		if(!ModifierKeys.parse("").isEmpty()||!ModifierKeys.parse(null).isEmpty())throw new AssertionError("empty text");
		// per-program settings round trip through launcher.properties
		java.io.File dir=new java.io.File(System.getProperty("java.io.tmpdir"),"hz-modkeys-test");dir.mkdirs();
		java.io.File file=new java.io.File(dir,"launcher.properties");file.delete();
		LauncherStore.enabled=true;
		LauncherStore store=new LauncherStore(file);
		java.io.File app=new java.io.File(dir,"F1GP");
		AppSettings s=new AppSettings();s.modifierKeys="command=X";
		if(s.isEmpty())throw new AssertionError("modifier keys alone are a setting");
		store.putSettings(app,s);
		LauncherStore again=new LauncherStore(file);again.load();
		AppSettings got=again.settingsFor(app);
		if(got==null||!"command=X".equals(got.modifierKeys))throw new AssertionError(got==null?"no settings":got.modifierKeys);
		ModifierKeys back=ModifierKeys.of(got.modifierKeys);
		if(back==null||back.vk[ModifierKeys.COMMAND]!=KeyEvent.VK_X)throw new AssertionError("ModifierKeys.of");
		if(ModifierKeys.of(new AppSettings().modifierKeys)!=null)throw new AssertionError("no setting, default keys");
		file.delete();
	}

	public static void main(String[] args){
		testDefaults();
		testOrdinaryKeyAsCommand();
		testSides();
		testFormat();
		System.out.println("ModifierKeysTest passed");
	}
}
