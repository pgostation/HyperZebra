import java.io.File;

/** The desktop's side of a 68K program's process (MacApp68kShell): the launcher, the dock, Swing alerts, PowerPC. */
final class MacApp68kDesktopShell extends MacApp68kShell {
	MacApp68kDesktopShell() {}
	@Override ResourceTranslation.Overlay translatedResources(File file, ResourceFile68k resources) { return MacApp68k.launcherTranslatedResources(file, resources); }
	@Override String languageOverride(File file, ResourceTranslation.Overlay translated) { return MacApp68k.launcherLanguageOverride(file, translated); }
	@Override void tell(boolean launched, MacApp68k app) { MacApp68k.tell(launched, app); }
	@Override void quitUnexpectedly(MacApp68k app, String details) { app.showQuitAlertLater(details); }
	@Override void startAgain(MacApp68k app, File program, java.util.List<File> documents) {
		Thread t = new Thread(() -> {
			app.kill();
			for (int i = 0; i < 100 && !app.finished; i++) { try { Thread.sleep(50); } catch (InterruptedException e) { return; } }
			try { MacApp68k.launch(program, documents); } catch (java.io.IOException e) { System.err.println("[68K] relaunch of " + program.getName() + " failed: " + e.getMessage()); }
		}, "68K relaunch");
		t.setDaemon(true); t.start();
	}
	@Override boolean relaunches() { return !java.awt.GraphicsEnvironment.isHeadless(); }
	@Override boolean screenSizeFixed() { return MacAppHost.screenSizeFixed(); }
	@Override int realScreenWidth(VmHost host) {
		if (!(host instanceof MacAppHost)) return 0;
		MacAppHost h = (MacAppHost) host;
		return h.screenRect == null || MacAppHost.virtualScreen != null ? 0 : h.screenWidth;
	}
	@Override void paintDump(File folder) { MacAppHost.paintDumpDir = folder; }
	@Override int powerPcStackSize(ResourceFile68k resources) { return MacApp68k.powerPcStackSizeOf(resources); }
	@Override void startPowerPc(MacApp68k app) throws M68kCpuException { app.setUpPowerPc(); }
	@Override void shutDownPowerPc(MacApp68k app) { app.ppc.shutDown(); }
	@Override void recordDocument(File program, File document) { MacApp68k.launcherRecordDocument(program, document); }
	@Override void relaunchIndexed(MacApp68k app, String why, String reason, boolean keep) { app.relaunchIndexedNow(why, reason, keep); }
}
