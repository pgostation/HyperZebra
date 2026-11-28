/**
 * The Toolbox areas of a classic program run alone in the player (ClassicPlayer: the Web export of an application): the
 * browser player's parts (Toolbox68kParts) with the screen as the page's canvas (ClassicVmHost) and the areas a program
 * needs that work without the desktop - Apple events (its Open Application), Standard File, Drag, Text Services, Appearance,
 * ADB, cursor devices. Printing, the Appearance controls' drawing, editions, networking and other programs are not here yet.
 * Installed by ClassicPlayer.setUp before the Toolbox is first used (Toolbox68kParts.override), so the stack player's 68K VM
 * (externals) never reaches these.
 */
final class ClassicParts extends Toolbox68kParts {
	ClassicParts() {}
	/** the program's own process: these areas; an external's VM (none here) keeps the player's */
	private static boolean program(Toolbox68k tb) { return tb.app != null; }
	@Override AppleEvents68k appleEvents(Toolbox68k tb) { return program(tb) ? new AppleEvents68k(tb) : null; }
	@Override StandardFile68k standardFile(Toolbox68k tb) { return program(tb) ? new StandardFile68k(tb) : null; }
	@Override DragManager68k drag(Toolbox68k tb) { return program(tb) ? new DragManager68k(tb) : null; }
	@Override AdbManager68k adb(Toolbox68k tb) { return program(tb) ? new AdbManager68k(tb) : null; }
	@Override TextServices68k textServices(Toolbox68k tb) { return program(tb) ? new TextServices68k(tb) : null; }
	@Override AppearanceManager68k appearance(Toolbox68k tb) { return program(tb) ? new AppearanceManager68k(tb) : null; }
	@Override CursorDevices68k cursorDevices(Toolbox68k tb) { return program(tb) ? new CursorDevices68k(tb) : null; }
	@Override VmHost host(VmHostListener listener, M68kMemory memory, String name, boolean headless, boolean external) {
		return external ? super.host(listener, memory, name, headless, external) : new ClassicVmHost(listener, memory, name, headless, external, ClassicPlayer.current); // (the player running now: the parts are made once)
	}
}
