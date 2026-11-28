/**
 * The PowerPC code compiled ahead of time that this player has ({@link PpcAot}): none here. "Export as Application…" for the
 * web builds the player again for the program (ClassicAppWebExport, WebAotBuild) with a PpcAotCode of its own whose install()
 * lists the code sections it compiled and their regions (PpcAot.section, PpcAot.region).
 */
final class PpcAotCode {
	private PpcAotCode() {}
	static void install() {}
}
