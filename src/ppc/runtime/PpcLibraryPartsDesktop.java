/**
 * PpcLibraryParts on the desktop: CarbonLib with HTML rendering, URL Access and nibs, the Game Sprockets, QuickDraw 3D, RAVE
 * and OpenGL (PpcLibraryParts3d) - as PpcLibraries defined them before the browser's classic player. Their renderers draw
 * with the graphics card (Metal on the Mac, Vulkan on Windows and Linux: WgpuGpu3d, opened the first time a program makes a
 * 3D context) when there is one, else in Java; -Dhz.gpu=off: in Java always.
 */
final class PpcLibraryPartsDesktop extends PpcLibraryParts3d {
	PpcLibraryPartsDesktop() { Gpu3d.opener = PpcLibraryPartsDesktop::openCard; }
	/** The graphics card for the programs' QuickDraw 3D, RAVE and OpenGL (WgpuGpu3d, compiled with Java 22's Foreign Function
	 *  API: found by name), or null: they draw in Java (the reason in the log) */
	private static Gpu3d openCard() {
		if ("off".equalsIgnoreCase(System.getProperty("hz.gpu"))) return null;
		int feature = Runtime.version().feature();
		if (feature < 22) { System.err.println("[gpu] classic 3D draws in Java: the graphics card needs Java 22 or later (this is " + feature + ")"); return null; }
		try {
			Class<?> c = Class.forName("WgpuGpu3d");
			if (c.getMethod("open").invoke(null) instanceof Gpu3d g) {
				System.err.println("[gpu] classic 3D draws on the graphics card (" + c.getMethod("backend").invoke(g) + ")");
				return g;
			}
			System.err.println("[gpu] classic 3D draws in Java: " + c.getMethod("lastError").invoke(null));
		} catch (ReflectiveOperationException | LinkageError e) {
			Throwable t = e.getCause() != null ? e.getCause() : e;
			System.err.println("[gpu] classic 3D draws in Java: " + t);
		}
		return null;
	}
	// (defineExtras: CarbonLib with the three below, the Game Sprockets, RAVE, QuickDraw 3D, OpenGL: PpcLibraryParts3d)
	@Override void nibs(PpcLibraries l, PpcRuntime rt) { new PpcNibs(rt).define(l); }
	@Override void urlAccess(PpcLibraries l, PpcRuntime rt) { new PpcUrlAccess(rt).define(l); }
	@Override void html(PpcLibraries l, PpcRuntime rt) { new PpcHtmlRendering(rt).define(l); }
}
