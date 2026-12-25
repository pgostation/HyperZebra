import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The game controller engine (GamepadHost.Engine) with a fake device and a recording injector: button and hat edges
 * become presses and releases of the bound keys, stick axes press beyond the dead zone with hysteresis, an axis bound
 * to the pointer moves it instead, held keys auto-repeat, a mapping change between press and release still releases
 * the key that was pressed, losing the active window releases everything, and mappings survive a format/parse round
 * trip (also as LauncherStore per-program settings). Headless.
 */
public class GamepadHostTest {
	static final class FakeDevice implements GamepadHost.Device {
		final GamepadHost.State state=new GamepadHost.State();boolean present=true;
		@Override public String name(){return "Fake pad";}
		@Override public boolean poll(GamepadHost.State into){
			if(!present)return false;
			System.arraycopy(state.buttons,0,into.buttons,0,into.buttons.length);System.arraycopy(state.axes,0,into.axes,0,into.axes.length);into.hat=state.hat;return true;
		}
	}
	static final class Recorder implements GamepadHost.Injector {
		final List<String> log=new ArrayList<String>();boolean active=true;GamepadHost.Mapping mapping=GamepadHost.Mapping.defaults();
		@Override public boolean active(){return active;}
		@Override public GamepadHost.Mapping mapping(){return mapping;}
		@Override public void press(GamepadHost.Binding b){log.add("press "+b);}
		@Override public void release(GamepadHost.Binding b){log.add("release "+b);}
		@Override public void repeat(GamepadHost.Binding b){log.add("repeat "+b);}
		@Override public void moveMouse(float dx,float dy){log.add("mouse "+Math.round(dx)+","+Math.round(dy));}
		List<String> take(){List<String> r=new ArrayList<String>(log);log.clear();return r;}
	}
	static long now;
	static GamepadHost.Engine engine(Recorder r){return new GamepadHost.Engine(r,new GamepadHost.Engine.Clock(){public long now(){return now;}});}
	static void check(List<String> got,String... expected){
		if(!got.equals(Arrays.asList(expected)))throw new AssertionError("expected "+Arrays.asList(expected)+" but got "+got);
	}

	static void testButtonsAndHat(){
		Recorder r=new Recorder();GamepadHost.Engine e=engine(r);FakeDevice d=new FakeDevice();List<GamepadHost.Device> ds=Arrays.<GamepadHost.Device>asList(d);
		now=1000;e.tick(ds);check(r.take());
		d.state.buttons[0]=true;e.tick(ds);check(r.take(),"press SPACE");
		e.tick(ds);check(r.take()); // held: no new edge
		d.state.buttons[0]=false;e.tick(ds);check(r.take(),"release SPACE");
		d.state.hat=1;e.tick(ds);check(r.take(),"press UP","press RIGHT"); // up-right
		d.state.hat=2;e.tick(ds);check(r.take(),"release UP");
		d.state.hat=-1;e.tick(ds);check(r.take(),"release RIGHT");
		// two controls bound to the same key: one press, released when the last one goes
		d.state.buttons[1]=true;d.state.buttons[6]=true;e.tick(ds);check(r.take(),"press ESCAPE");
		d.state.buttons[1]=false;e.tick(ds);check(r.take());
		d.state.buttons[6]=false;e.tick(ds);check(r.take(),"release ESCAPE");
		// an unbound button does nothing
		d.state.buttons[20]=true;e.tick(ds);d.state.buttons[20]=false;e.tick(ds);check(r.take());
	}

	static void testAxes(){
		Recorder r=new Recorder();GamepadHost.Engine e=engine(r);FakeDevice d=new FakeDevice();List<GamepadHost.Device> ds=Arrays.<GamepadHost.Device>asList(d);
		now=1000;e.tick(ds);
		d.state.axes[0]=-0.4f;e.tick(ds);check(r.take()); // inside the dead zone
		d.state.axes[0]=-0.6f;e.tick(ds);check(r.take(),"press LEFT");
		d.state.axes[0]=-0.4f;e.tick(ds);check(r.take()); // hysteresis: still held
		d.state.axes[0]=-0.3f;e.tick(ds);check(r.take(),"release LEFT");
		d.state.axes[0]=1f;e.tick(ds);check(r.take(),"press RIGHT");
		d.state.axes[0]=-1f;e.tick(ds);check(r.take(),"release RIGHT","press LEFT");
		d.state.axes[0]=0f;e.tick(ds);check(r.take(),"release LEFT");
		// the right stick (rx/ry) moves the pointer: 1 second at full deflection = MOUSE_SPEED pixels, quadratic below
		now=2000;d.state.axes[3]=1f;e.tick(ds);check(r.take(),"mouse "+Math.round(GamepadHost.MOUSE_SPEED)+",0");
		now=3000;d.state.axes[3]=0.1f;e.tick(ds);check(r.take()); // dead zone
		now=4000;d.state.axes[3]=0f;d.state.axes[4]=-1f;e.tick(ds);check(r.take(),"mouse 0,-"+Math.round(GamepadHost.MOUSE_SPEED));
		d.state.axes[4]=0f;e.tick(ds);check(r.take());
	}

	static void testRepeatAndMappingChange(){
		Recorder r=new Recorder();GamepadHost.Engine e=engine(r);FakeDevice d=new FakeDevice();List<GamepadHost.Device> ds=Arrays.<GamepadHost.Device>asList(d);
		now=1000;e.tick(ds);
		d.state.buttons[0]=true;e.tick(ds);check(r.take(),"press SPACE");
		now=1000+GamepadHost.REPEAT_DELAY_MS-1;e.tick(ds);check(r.take());
		now=1000+GamepadHost.REPEAT_DELAY_MS;e.tick(ds);check(r.take(),"repeat SPACE");
		now+=GamepadHost.REPEAT_INTERVAL_MS-1;e.tick(ds);check(r.take());
		now+=1;e.tick(ds);check(r.take(),"repeat SPACE");
		// another program comes to the front with its own mapping: the key pressed under the old one is still released
		r.mapping=GamepadHost.Mapping.parse("button 1=A");
		now+=1000;e.tick(ds);check(r.take(),"repeat SPACE");
		d.state.buttons[0]=false;e.tick(ds);check(r.take(),"release SPACE");
		d.state.buttons[0]=true;e.tick(ds);check(r.take(),"press A");
		// the window goes inactive: everything up, nothing while inactive, and a held button is pressed again on return
		r.active=false;e.tick(ds);check(r.take(),"release A");
		e.tick(ds);check(r.take());
		r.active=true;e.tick(ds);check(r.take(),"press A");
		// the device goes away
		d.present=false;e.tick(ds);check(r.take(),"release A");
		// capture mode (the bindings editor): listeners hear the control, nothing is pressed
		d.present=true;d.state.buttons[0]=false;e.tick(ds);r.take();
		final List<String> heard=new ArrayList<String>();
		e.addListener(new GamepadHost.ControlListener(){public void controlPressed(GamepadHost.Device dev,String control){heard.add(control);}});
		e.setCaptureOnly(true);
		d.state.buttons[2]=true;e.tick(ds);check(r.take());
		if(!heard.equals(Arrays.asList("button 3")))throw new AssertionError(heard);
		d.state.buttons[2]=false;e.tick(ds);e.setCaptureOnly(false);check(r.take());
	}

	static void testMappingFormat(){
		GamepadHost.Mapping m=GamepadHost.Mapping.defaults();
		String text=m.format();
		GamepadHost.Mapping back=GamepadHost.Mapping.parse(text);
		if(!back.format().equals(text))throw new AssertionError(text+" != "+back.format());
		if(back.get("button 1").vk!=KeyEvent.VK_SPACE||!back.get("rx+").isMouseAxis()||back.get("button 10").kind!=GamepadHost.Binding.CLICK)throw new AssertionError(text);
		GamepadHost.Mapping p=GamepadHost.Mapping.parse("button 2=escape; x-=LEFT ;bogus=A;button 99=B;hat up=click;y+=mouse v;button 3=nosuchkey");
		if(p.bindings.size()!=4)throw new AssertionError(p.format());
		if(p.get("button 2").vk!=KeyEvent.VK_ESCAPE||p.get("x-").vk!=KeyEvent.VK_LEFT||p.get("hat up").kind!=GamepadHost.Binding.CLICK||p.get("y+").kind!=GamepadHost.Binding.MOUSE_V)throw new AssertionError(p.format());
		if(!GamepadHost.isControlName("button 32")||GamepadHost.isControlName("button 33")||!GamepadHost.isControlName("rz-")||GamepadHost.isControlName("q+"))throw new AssertionError("control names");
		if(GamepadHost.allControls().size()!=GamepadHost.MAX_BUTTONS+4+2*GamepadHost.AXES)throw new AssertionError("allControls");
		// per-program settings round trip through launcher.properties
		java.io.File dir=new java.io.File(System.getProperty("java.io.tmpdir"),"hz-gamepad-test");dir.mkdirs();
		java.io.File file=new java.io.File(dir,"launcher.properties");file.delete();
		LauncherStore.enabled=true;
		LauncherStore store=new LauncherStore(file);
		java.io.File app=new java.io.File(dir,"Game");
		AppSettings s=new AppSettings();s.gamepadMapping="button 1=A;x-=LEFT";
		if(s.isEmpty())throw new AssertionError("a mapping alone is a setting");
		store.putSettings(app,s);
		LauncherStore again=new LauncherStore(file);again.load();
		AppSettings got=again.settingsFor(app);
		if(got==null||!"button 1=A;x-=LEFT".equals(got.gamepadMapping))throw new AssertionError(got==null?"no settings":got.gamepadMapping);
		file.delete();
	}

	/** Fake /sys/class/input/jsN (+ /run/udev/data) trees: pads stay, absolute pointers (VirtualBox tablet/mouse) are ignored. */
	static void testLinuxPointerFilter() throws java.io.IOException {
		java.nio.file.Path root=java.nio.file.Files.createTempDirectory("gamepad");
		// VirtualBox USB Tablet: BTN_LEFT/RIGHT/MIDDLE/SIDE/EXTRA, mouse handler, no udev data
		java.io.File tablet=fakeJs(root,"js0","13:0","VirtualBox USB Tablet","1f0000 0 0 0 0","mouse1");
		// VirtualBox mouse integration: BTN_LEFT/RIGHT/MIDDLE only, no mouse handler
		java.io.File vboxMouse=fakeJs(root,"js1","13:1","VirtualBox mouse integration","70000 0 0 0 0",null);
		// Xbox pad: BTN_SOUTH… BTN_THUMBR (0x130-0x13e)
		java.io.File pad=fakeJs(root,"js2","13:2","Microsoft X-Box 360 pad","7cdb000000000000 0 0 0 0",null);
		// pad with BTN_TRIGGER_HAPPY only + a stray BTN_LEFT
		java.io.File happy=fakeJs(root,"js3","13:3","Dance mat","ff 0 0 0 0 0 0 10000 0 0 0 0",null);
		java.io.File udev=root.resolve("udev").toFile();udev.mkdirs();
		if(GamepadLinux.isGameController(tablet,udev))throw new AssertionError("tablet taken as a pad");
		if(GamepadLinux.isGameController(vboxMouse,udev))throw new AssertionError("mouse integration taken as a pad");
		if(!GamepadLinux.isGameController(pad,udev))throw new AssertionError("pad ignored");
		// udev decides when present
		java.nio.file.Files.write(new java.io.File(udev,"c13:2").toPath(),"E:ID_INPUT=1\nE:ID_INPUT_MOUSE=1\n".getBytes());
		if(GamepadLinux.isGameController(pad,udev))throw new AssertionError("udev ID_INPUT_MOUSE not honoured");
		java.nio.file.Files.write(new java.io.File(udev,"c13:0").toPath(),"E:ID_INPUT=1\nE:ID_INPUT_JOYSTICK=1\n".getBytes());
		if(!GamepadLinux.isGameController(tablet,udev))throw new AssertionError("udev ID_INPUT_JOYSTICK not honoured");
		long[] m=GamepadLinux.bitmap("ff 0 0 0 0 0 0 10000 0 0 0 0");
		if(System.getProperty("sun.arch.data.model","64").equals("64")){
			if(GamepadLinux.isGameController(happy,null)!=true)throw new AssertionError("trigger-happy pad ignored");
			if(m.length!=12||(m[11]&0xff)!=0xff||m[4]!=0x10000)throw new AssertionError(Arrays.toString(m));
		}
	}
	static java.io.File fakeJs(java.nio.file.Path root,String js,String dev,String name,String keys,String handler) throws java.io.IOException {
		java.io.File dir=root.resolve(js).toFile(),input=new java.io.File(dir,"device");
		new java.io.File(input,"capabilities").mkdirs();
		java.nio.file.Files.write(new java.io.File(dir,"dev").toPath(),(dev+"\n").getBytes());
		java.nio.file.Files.write(new java.io.File(input,"name").toPath(),(name+"\n").getBytes());
		java.nio.file.Files.write(new java.io.File(input,"capabilities/key").toPath(),(keys+"\n").getBytes());
		if(handler!=null)new java.io.File(input,handler).mkdirs();
		return dir;
	}

	public static void main(String[] args) throws java.io.IOException {
		testButtonsAndHat();
		testAxes();
		testRepeatAndMappingChange();
		testMappingFormat();
		testLinuxPointerFilter();
		System.out.println("GamepadHostTest passed");
	}
}
