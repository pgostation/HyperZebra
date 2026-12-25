import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.TreeSet;

/**
 * A stack's speed limit (StackSpeed, Individual Stack Settings: Speed): the stored rate and the dialog's choices, the pace of
 * statements at a rate (the machine's time, not HyperZebra's), redraws of one change charged once (none for a change that draws
 * nothing), XCMDs/XFCNs following the stack's rate in the 68K VM, and HyperTalk loops slowed by the hooks in TTalk while an
 * unlimited stack runs at full speed.
 * <p>The cost constants were calibrated against real HyperCard 2.2 in the 68K VM with the four tests of the "HC速度計" stack
 * (2 s each: script / card moves / icons / field text). Since Nov 2026 they are fitted to real machines instead (the user's
 * measurements): HyperZebra with the limit, then the machine - 30 MIPS 44/27/37/29 - 68LC040 33 MHz, HyperCard J-2.2:
 * 44/27/37/28; 614 MIPS 899/226/356/249 - Power Macintosh G3 333 MHz, HyperCard J-2.3 PowerPC: 900/228/480/220; 55 MIPS
 * 80/41/59/45 - Performa 6210 (603, 80 MHz): 80/35/39/37 (its slow bus is not modelled). VM HyperCard 2.2 at 30 MIPS (16-bit
 * screen), with the VM's trap costs and weight fitted the same way, gives 43/26/39/29. Re-run that comparison after changing the costs.
 * <p>The handler, send, else if, repeat until/while and idle costs, and the idle pace, came from a second bench (Nov 2026,
 * an action game's idle loop "00777は二度寝る": button moves and icons in idle) run the same way: per statement within about
 * 10% of VM HyperCard at 4 and 12 MIPS, idle 40 a second (VM HyperCard sends no more however fast it runs), a game-like idle
 * handler 77 vs 68 passes in 2 s at 12 MIPS (VM HyperCard also waits for the display's next frame after drawing).
 */
public final class StackSpeedTest {
	private static int checks;

	public static void main(String[] args) throws Exception {
		try{
			storedRate();
			pace();
			redraws();
			hyperTalk();
			System.out.println("Stack speed tests passed ("+checks+" checks).");
		}finally{ for(Window w : Window.getWindows()) w.dispose(); }
		System.exit(0);
	}

	/** Stored like a program's speed; the dialog's stack entries map onto it; the open stack takes it (StackSettings). */
	static void storedRate() throws Exception {
		File dir = Files.createTempDirectory("hz-stackspeed").toFile();
		System.setProperty("hz.state.dir", new File(dir, "state").getPath());
		LauncherStore.enabled = true;
		AppSettings s = new AppSettings();
		check(StackSpeed.rateOf(null)==0 && StackSpeed.rateOf(s)==0, "nothing stored: unlimited");
		s.realSpeed = Boolean.FALSE;
		check(StackSpeed.rateOf(s)==0, "an old \"unlimited\" stays unlimited");
		// the presets as the dialog stores them: the 68040 one as realSpeed=true, the others as a rate
		int i68040 = -1, iIIci = -1;
		for(int k=0; k<GAppSettingsDialog.SPEED_MIPS.length; k++){
			if(GAppSettingsDialog.SPEED_MIPS[k]==Toolbox68k.DEFAULT_MIPS) i68040 = k;
			if(GAppSettingsDialog.SPEED_MIPS[k]==8) iIIci = k;
		}
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET+i68040, 0, s);
		check(Boolean.TRUE.equals(s.realSpeed) && s.mips==null && StackSpeed.rateOf(s)==Toolbox68k.DEFAULT_MIPS, "68040 preset");
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET+iIIci, 0, s);
		check(StackSpeed.rateOf(s)==8, "IIci preset");
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_PRESET+GAppSettingsDialog.SPEED_MIPS.length, 1.5, s);
		check(StackSpeed.rateOf(s)==1.5, "custom rate");
		GAppSettingsDialog.applySpeed(GAppSettingsDialog.SPEED_FOLLOW, 0, s);
		check(s.realSpeed==null && s.mips==null, "a stack's standard stores nothing");

		File stack = new File(dir, "Old.hzb");
		check(stack.mkdirs(), "stack folder");
		Files.write(new File(stack, "_stack.xml").toPath(), "<stack/>".getBytes("UTF-8"));
		s.mips = 2.0;
		LauncherStore.get().putSettings(stack, s);
		OStack opened = new OStack(null); opened.path = new File(stack, "_stack.xml").getPath();
		StackSettings.apply(opened);
		check(StackSpeed.mips==2 && StackSpeed.limited(), "the open stack runs at its rate");
		check(StackSpeed.externalMips(32)==2, "its XCMDs/XFCNs too (the 68K VM's rate)");
		s.mips = 8.0;
		LauncherStore.get().putSettings(stack, s);
		StackSettings.changed(stack);
		check(StackSpeed.mips==8, "a change applies at once");
		StackSettings.clear();
		check(StackSpeed.mips==0 && !StackSpeed.limited() && StackSpeed.externalMips(32)==32, "closed: unlimited, XCMDs at the VM's rate");
	}

	/** Statements cost the machine's time: 100 statements of 10 words at 8 MIPS take about (9100+22000)*100/8 µs. */
	static void pace() throws Exception {
		long cost = StackSpeed.STATEMENT+10L*StackSpeed.WORD;
		double expected = cost*100/8e6;
		double took = shortest(expected*1.5, () -> {
			StackSpeed.mips = 8;
			StackSpeed.statement(10); // the pace starts here
			long t0 = System.nanoTime();
			for(int i=0; i<100; i++) StackSpeed.statement(10);
			StackSpeed.mips = 0;
			return (System.nanoTime()-t0)/1e9;
		});
		check(took>expected*0.85 && took<expected*1.5, "8 MIPS: "+took+" s for "+expected+" s of statements");
		double free = shortest(0.2, () -> {
			long t0 = System.nanoTime();
			for(int i=0; i<100000; i++) StackSpeed.statement(10);
			return (System.nanoTime()-t0)/1e9;
		});
		check(free<0.2, "unlimited: no waiting ("+free+" s)");
	}

	/** One change asked for twice (a button, then its rectangle a pixel larger) is drawn once; under lock screen no pixels. */
	static void redraws(){
		StackSpeed.mips = StackSpeed.REFERENCE_MIPS*Math.pow(8, 1/(1-StackSpeed.DISPLAY_EXPONENT)); // the display's costs weigh 8 times a statement's here
		check(Math.abs(StackSpeed.displayScale()-8)<1e-9 && Math.abs(StackSpeed.displayRate()*StackSpeed.displayScale()-StackSpeed.mips)<1e-6, "display rate");
		StackSpeed.mips = StackSpeed.REFERENCE_MIPS; // the costs as they are
		StackSpeed.statement(0); // a statement just ran: its redraws are charged
		long before = StackSpeed.unpaid();
		StackSpeed.redraw(new Rectangle(10, 10, 32, 32), 1, false);
		long once = StackSpeed.unpaid()-before;
		check(once==StackSpeed.REDRAW+(long)(StackSpeed.PIXEL*32*32), "a 32x32 redraw: "+once);
		StackSpeed.redraw(new Rectangle(9, 9, 34, 34), 1, false);
		long twice = StackSpeed.unpaid()-before;
		check(twice==once+(long)(StackSpeed.PIXEL*(34*34-32*32)), "the same change again: only its new pixels: "+(twice-once));
		StackSpeed.redraw(new Rectangle(100, 10, 64, 64), 2, false);
		check(StackSpeed.unpaid()-before==twice+StackSpeed.REDRAW+(long)(StackSpeed.PIXEL*32*32), "zoomed 2x: card pixels");
		StackSpeed.statement(0);
		before = StackSpeed.unpaid();
		StackSpeed.redraw(new Rectangle(200, 200, 100, 100), 1, true);
		check(StackSpeed.unpaid()-before==StackSpeed.REDRAW, "lock screen: the compositing only");
		StackSpeed.statement(0); // set icon to the icon it has: HyperCard draws nothing, the redraws Swing asks for are free
		StackSpeed.unchanged();
		before = StackSpeed.unpaid();
		StackSpeed.redraw(new Rectangle(10, 10, 32, 32), 1, false);
		check(StackSpeed.unpaid()==before, "a statement that changes nothing: no redraw charged");
		StackSpeed.statement(0);
		StackSpeed.redraw(new Rectangle(10, 10, 32, 32), 1, false);
		check(StackSpeed.unpaid()-before==once, "the next statement's redraws are charged again");
		StackSpeed.mips = 0;
		before = StackSpeed.unpaid();
		StackSpeed.redraw(new Rectangle(0, 0, 512, 342), 1, false);
		check(StackSpeed.unpaid()==before, "unlimited: nothing charged");
	}

	/** The hooks in TTalk: a loop of 200 puts at 1 MIPS takes about (block + statement) * 200; unlimited, a few ms. */
	static void hyperTalk() throws Exception {
		PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
		PCARD.pc.mainPane = new MyPanel(PCARD.pc);
		OStack stack = new OStack(PCARD.pc); HZ.setStack(stack);
		OCard card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
		Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
		String loop = "repeat 200\nput 1 into x\nend repeat\nreturn x";
		script(loop); // warm up the interpreter
		double expected = 200.0*(StackSpeed.BLOCK+StackSpeed.STATEMENT+4*StackSpeed.WORD)/8e6;
		StackSpeed.mips = 0;
		double unlimited = shortest(expected/5, () -> {
			long t0 = System.nanoTime();
			check("1".equals(script(loop)), "the loop runs");
			return (System.nanoTime()-t0)/1e9;
		});
		double limited = shortest(expected*1.6, () -> {
			StackSpeed.mips = 8;
			long t0 = System.nanoTime();
			check("1".equals(script(loop)), "the loop runs limited");
			double t = (System.nanoTime()-t0)/1e9;
			StackSpeed.mips = 0;
			return t;
		});
		check(limited>expected*0.85 && limited<expected*1.6, "8 MIPS: "+limited+" s, the model says "+expected+" s");
		check(unlimited<expected/5, "unlimited: "+unlimited+" s");
		// the else if lines evaluated and the repeat until test before each pass are paid as well (VM HyperCard 2.2 spends
		// about a word's evaluation per word on them): 50 passes of 6 else ifs at 16 MIPS
		StringBuilder chain = new StringBuilder("put 0 into n\nrepeat until n >= 50\nif n = -1 then\nput 1 into z\n");
		for(int k=2; k<=7; k++) chain.append("else if n = -").append(k).append(" then\nput ").append(k).append(" into z\n");
		chain.append("end if\nadd 1 to n\nend repeat\nreturn n");
		script(chain.toString());
		long pass = StackSpeed.BLOCK+StackSpeed.STATEMENT+5*StackSpeed.WORD+6*7*StackSpeed.WORD
			+StackSpeed.STATEMENT+4*StackSpeed.WORD+4*StackSpeed.WORD;
		expected = 50.0*pass/16e6;
		limited = shortest(expected*1.6, () -> {
			StackSpeed.mips = 16;
			long t0 = System.nanoTime();
			check("50".equals(script(chain.toString())), "the else if chain runs limited");
			double t = (System.nanoTime()-t0)/1e9;
			StackSpeed.mips = 0;
			return t;
		});
		check(limited>expected*0.8 && limited<expected*1.6, "else if and repeat until at 16 MIPS: "+limited+" s, the model says "+expected+" s");
	}

	/**
	 * A time in seconds, measured again (three times at most) while it is not under {@code under}: the tests run side by side
	 * and another's load only ever makes a run slower, so the shortest run is the one to judge (it took 0.65 s for 0.39 s
	 * once in a full run). A run that is too fast is not measured again: it is under the limit and fails the caller's check.
	 */
	static double shortest(double under, java.util.concurrent.Callable<Double> run) throws Exception {
		double best = Double.MAX_VALUE;
		for(int i=0; i<3 && best>=under; i++) best = Math.min(best, run.call());
		return best;
	}

	static String script(String source) throws Exception {
		MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
		Method method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true); TTalk.stop = false;
		OCard card = PCARD.pc.stack.curCard;
		return ((Result)method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1)).theResult;
	}

	static void check(boolean ok, String label){ checks++; if(!ok) throw new AssertionError(label); }
}
