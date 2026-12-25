import java.io.File;

/**
 * What a 68K program's process asks of the application around it (MacApp68k): the launcher's settings and translated
 * resources, its dock told of programs starting and ending, the "quit unexpectedly" alert, starting a program again at 8 bits
 * after an early crash, the PowerPC side. The desktop's MacApp68kDesktopShell (found by name) does all of it; without it
 * (the browser player's classic program, ClassicPlayer) there are no launcher settings and no dock, and the screen keeps its
 * size; a PowerPC program runs on the interpreter, and one started again at 8 bits runs when this run has ended (ClassicParts).
 */
class MacApp68kShell {
	static final MacApp68kShell IMPL = find();
	private static MacApp68kShell find() {
		// -Dhz.portable68k=true: the browser player's parts on a JVM too (tests of the player's 68K path)
		if (Boolean.getBoolean("hz.portable68k")) return new MacApp68kShell();
		try { return (MacApp68kShell) Class.forName("MacApp68kDesktopShell").getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return new MacApp68kShell(); }
	}
	/** The program's resources as the launcher's translation replaced them (in memory), or null */
	ResourceTranslation.Overlay translatedResources(File file, ResourceFile68k resources) { return null; }
	/** The System language the program sees (the launcher's choice, else the translated resources'), or null for the program's own */
	String languageOverride(File file, ResourceTranslation.Overlay translated) {
		String exported = System.getProperty("hz.classic.language"); // (the launcher's choice, which the Web export carries: "English", "Japanese")
		return exported != null && !exported.isEmpty() ? exported : translated != null ? translated.systemLanguage() : null;
	}
	/** A program started or ended (the launcher's dock) */
	void tell(boolean launched, MacApp68k app) {}
	/** The program ended with a failure (already logged): details is the message with the CPU's place */
	void quitUnexpectedly(MacApp68k app, String details) {}
	/** The program's CPU failed (after the crash dump): the desktop may start it again at 8 bits */
	void crashed(MacApp68k app) { app.retryIndexedAfterCrash(); }
	/** Whether a program can be started again (a screen to show it on; the player that runs programs) */
	boolean relaunches() { return Toolbox68k.PARTS.runsPrograms(); }
	/** Whether the program's screen keeps its size whatever it asks (Display Manager mode changes) */
	boolean screenSizeFixed() { return true; }
	/** The width of the real screen the program draws on (for the hint after a crash on a wide screen), 0 for none or a virtual one */
	int realScreenWidth(VmHost host) { return 0; }
	/** The debug command paintdump: the screen's paints written as pictures into the folder from now on */
	void paintDump(File folder) {}
	/** The stack size of a PowerPC program's application fragment */
	int powerPcStackSize(ResourceFile68k resources) { return MacApp68k.powerPcStackSizeOf(resources); }
	/** The PowerPC side of a PowerPC program, made after its Toolbox (the browser's classic player too: its interpreter) */
	void startPowerPc(MacApp68k app) throws M68kCpuException { app.setUpPowerPc(); }
	void shutDownPowerPc(MacApp68k app) { if (app.ppc != null) app.ppc.shutDown(); }
	/** The program asks for 256 colours on a deeper screen (or crashed early on one): started again at 8 bits (why: its own words, or reason) */
	void relaunchIndexed(MacApp68k app, String why, String reason, boolean keep) { if (relaunches()) app.relaunchIndexedNow(why, reason, keep); }
	/** Ends the program and starts it again (the player runs it after this run instead: Toolbox68kParts.launchNext) */
	void startAgain(MacApp68k app, File program, java.util.List<File> documents) {}
	/** A document the user opened inside the program (its Open dialog): the launcher lists it under the program */
	void recordDocument(File program, File document) {}
}
