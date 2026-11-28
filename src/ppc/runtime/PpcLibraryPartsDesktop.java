/**
 * PpcLibraryParts on the desktop: CarbonLib with HTML rendering, URL Access and nibs, the Game Sprockets, QuickDraw 3D, RAVE
 * and OpenGL (PpcLibraryParts3d) - as PpcLibraries defined them before the browser's classic player.
 */
final class PpcLibraryPartsDesktop extends PpcLibraryParts3d {
	PpcLibraryPartsDesktop() {}
	// (defineExtras: CarbonLib with the three below, the Game Sprockets, RAVE, QuickDraw 3D, OpenGL: PpcLibraryParts3d)
	@Override void nibs(PpcLibraries l, PpcRuntime rt) { new PpcNibs(rt).define(l); }
	@Override void urlAccess(PpcLibraries l, PpcRuntime rt) { new PpcUrlAccess(rt).define(l); }
	@Override void html(PpcLibraries l, PpcRuntime rt) { new PpcHtmlRendering(rt).define(l); }
}
