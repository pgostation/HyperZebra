/**
 * The Toolbox areas of a classic program run alone in the player (ClassicPlayer: the Web export of an application): the
 * browser player's parts (Toolbox68kParts) with the screen as the page's canvas (ClassicVmHost) and the areas a program
 * needs that work without the desktop - Apple events (its Open Application), Text Services, Appearance and its controls, ADB,
 * cursor devices, editions, desk accessories, the Image Compression Manager, QuickTime's components, Internet Config, the
 * Communications Toolbox, the VIAs and the sound buffer
 * (Standard File, Drag and printing are the player's own). A program it launches runs in its place or inside its _Launch
 * (ClassicPlayer.runNext, runInside). Networking has no network here (a page has no sockets): Open Transport without an
 * interface, MacTCP without a connection and AppleTalk within the page.
 * Installed by ClassicPlayer.setUp before the Toolbox is first used (Toolbox68kParts.override), so the stack player's 68K VM
 * (externals) never reaches these.
 */
final class ClassicParts extends Toolbox68kParts {
	ClassicParts() {}
	/** the program's own process: these areas; an external's VM (none here) keeps the player's */
	private static boolean program(Toolbox68k tb) { return tb.app != null; }
	/** With two serial ports nothing is connected to, as on the desktop: HyperCard 2.4 walks the ports with CRMSearch at its start
	 *  (dial's modem) without asking Gestalt, and went on for ever when every call answered -1, never 0 */
	@Override CommToolbox68k ctb(Toolbox68k tb) { return program(tb) ? new CommToolbox68k(tb) : null; }
	@Override AppleEvents68k appleEvents(Toolbox68k tb) { return program(tb) ? new AppleEvents68k(tb) : null; }
	@Override AdbManager68k adb(Toolbox68k tb) { return program(tb) ? new AdbManager68k(tb) : null; }
	@Override TextServices68k textServices(Toolbox68k tb) { return program(tb) ? new TextServices68k(tb) : null; }
	@Override AppearanceManager68k appearance(Toolbox68k tb) { return program(tb) ? new AppearanceManager68k(tb) : null; }
	@Override CursorDevices68k cursorDevices(Toolbox68k tb) { return program(tb) ? new CursorDevices68k(tb) : null; }
	@Override ScrapManager68k scrap(M68kMemory memory, Mac68kApi api) { ClassicPlayer p = ClassicPlayer.current; return p != null ? new ScrapManager68kPage(memory, api, p.clipboard) : super.scrap(memory, api); }
	@Override String hostClipboardText() { ClassicPlayer p = ClassicPlayer.current; return p != null ? p.clipboard.text : null; }
	@Override void setHostClipboardText(String text) { ClassicPlayer p = ClassicPlayer.current; if (p != null) p.clipboard.copied(text); }
	@Override EditionManager68k editions(Toolbox68k tb) { return program(tb) ? new EditionManager68k(tb) : null; }
	@Override DeskAccessories68k desk(Toolbox68k tb) { return program(tb) ? new DeskAccessories68k(tb) : null; }
	@Override ImageCompression68k imageCompression(Toolbox68k tb) { return program(tb) ? new ImageCompression68k(tb) : null; }
	@Override AppearanceControls68k appearanceControls(Toolbox68k tb, ControlManager68k controls) { return program(tb) ? new AppearanceControls68k(tb, controls) : null; }
	@Override void quickTimeComponents(Components68k components, Toolbox68k tb) { if (program(tb)) components.registerQuickTime(); else super.quickTimeComponents(components, tb); }
	@Override void internetConfig(Components68k components, Toolbox68k tb) { if (program(tb)) InternetConfig68k.register(components, tb); }
	/** There, without a network, as on a Mac whose modem is not connected: PowerPC programs import its libraries, and a REALbasic
	 *  application that hears that Open Transport is missing ends at once (NoOpenTransportException: GameBox) */
	@Override boolean openTransportInstalled() { return ClassicPlayer.current != null; }
	/** So that programs written for MacTCP start (Anarchie 2.0, Maven, NetPresenz): connecting is what fails */
	@Override MacTcpCore macTcp(Toolbox68k tb) { return program(tb) ? new MacTcpOffline(tb) : null; }
	/** A LocalTalk with nobody else on it (programs that register a name or ask for zones at start: NetPresenz) */
	@Override AppleTalk68k appleTalk(Toolbox68k tb) { if (!program(tb)) return null; AppleTalk68k.mode = AppleTalk68k.LOCAL; return new AppleTalk68k(tb); }
	@Override OpenTransportCore openTransport(Toolbox68k tb) { return program(tb) ? new OpenTransportOffline(tb) : null; }
	/** The VIAs, the SCC and the compact Mac's sound buffer (games of 1984-87 write there; without it VBase and SoundBase were 0 and
	 *  those writes landed in low memory) */
	@Override MacIo68k io(Toolbox68k tb, M68kMemory memory) throws M68kCpuException { return program(tb) ? new MacIo68k(tb, memory, memory.allocate(MacIo68k.LENGTH, 2)) : null; }
	@Override boolean runsPrograms() { return ClassicPlayer.current != null; }
	@Override boolean launchNext(java.io.File target, java.util.List<java.io.File> documents) {
		ClassicPlayer p = ClassicPlayer.current;
		if (p == null) return false;
		p.runNext(target, documents);
		return true;
	}
	@Override MacApp68k launch(java.io.File target, java.util.List<java.io.File> documents) throws java.io.IOException {
		ClassicPlayer p = ClassicPlayer.current;
		return p == null ? null : p.runInside(target, documents);
	}
	/** NMInstall's message: a notice on the page (the program waits for OK, as it does not on a Mac: the page has one thread for both) */
	@Override void notification(String title, String message) {
		ClassicPlayer p = ClassicPlayer.current;
		if (p != null && message != null && !message.isEmpty()) { if (p.vm() != null) p.vm().showNow(); p.host.dialog("answer", message, new String[] {"OK"}, null, new String[1]); }
	}
	@Override int chooseFromList(String prompt, java.util.List<String> names) {
		ClassicPlayer p = ClassicPlayer.current;
		if (p == null || names.isEmpty()) return -1;
		String[] reply = new String[1];
		int n = p.host.dialog("answerFile", prompt, new String[] {International.t("Cancel"), "OK"}, String.join("\n", names), reply);
		return n == 2 && reply[0] != null ? names.indexOf(reply[0]) : -1;
	}
	@Override VmHost host(VmHostListener listener, M68kMemory memory, String name, boolean headless, boolean external) {
		return external ? super.host(listener, memory, name, headless, external) : new ClassicVmHost(listener, memory, name, headless, external, ClassicPlayer.current); // (the player running now: the parts are made once)
	}
}
