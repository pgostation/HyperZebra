/**
 * Installs every built-in extension (Timelines, Pixel Editing, Calls & Network Play): the desktop (SwingUiHost), and a JVM run that installed none
 * (Extensions.has finds this class by its name). The web player installs its build's own set instead (WebExtensionSet).
 */
final class BuiltInExtensions implements Runnable {
	BuiltInExtensions() {}
	public void run() { installAll(); }
	static void installAll() {
		Extensions.builtInsChosen = true;
		TimelineExtension.install();
		PixelExtension.install();
		RtcExtension.install();
	}
}
