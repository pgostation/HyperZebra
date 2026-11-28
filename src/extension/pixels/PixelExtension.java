/** Installs the Pixel Editing extension's code (Pixels.runtime): the desktop (BuiltInExtensions) and a web player built with it */
final class PixelExtension {
	private PixelExtension() {}
	static void install() {
		Pixels.runtime = TalkPixelScript::compileEffect;
		Extensions.installed(Extensions.PIXELS);
	}
}
