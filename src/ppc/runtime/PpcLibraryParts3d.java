/**
 * The PowerPC libraries of the browser's classic player with 3D (player-classic-3d.wasm, WebClassic3dMain): the browser's
 * (PpcLibraryParts) and QuickDraw 3D with its Viewer, QuickDraw 3D RAVE, OpenGL and 3Dfx Glide, in the order the desktop defines them
 * (PpcLibraryPartsDesktop adds its own to these). Their renderers draw with the graphics card when the page has one
 * (Gpu3d.current: WebGL 2; on the desktop Metal or Vulkan, PpcLibraryPartsDesktop), else in Java.
 */
class PpcLibraryParts3d extends PpcLibraryParts {
	PpcLibraryParts3d() {}
	@Override void defineExtras(PpcLibraries l, PpcRuntime rt) {
		super.defineExtras(l, rt); // CarbonLib, the Game Sprockets
		l.rave=new PpcRave(rt);l.rave.define(l); // QuickDraw 3D RAVE (the "QuickDraw™ 3D Accelerator" library)
		l.qd3d=new PpcQuickDraw3D(rt);l.qd3d.define(l); // QuickDraw 3D 1.6 itself (the "QuickDraw™ 3D" library)
		l.openGL=new PpcOpenGL(rt);l.openGL.define(l); // Apple OpenGL 1.2.1 (OpenGLLibrary, OpenGLUtility, OpenGLMemory)
		l.glide=new PpcGlide(rt);l.glide.define(l); // 3Dfx Glide 2.x (3DfxGlideLib2.x)
	}
}
