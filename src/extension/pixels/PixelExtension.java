/** Installs the Pixel Editing extension's code (Pixels.runtime): the desktop (BuiltInExtensions) and a web player built with it */
final class PixelExtension {
	private PixelExtension() {}
	static void install() {
		Pixels.runtime = new Pixels.Runtime() {
			public Pixels.Program compileEffect(String source, boolean transition) throws xTalkException { return TalkPixelScript.compileEffect(source, transition); }
			public Pixels.Program compileImage(String source) throws xTalkException { return TalkPixelScript.compile(source); }
		};
		Extensions.installed(Extensions.PIXELS);
	}
}
