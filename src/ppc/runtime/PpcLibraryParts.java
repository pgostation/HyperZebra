/**
 * The PowerPC libraries beyond InterfaceLib, MathLib and StdCLib (PpcLibraries). Here (the browser's classic player, whose
 * build has no XML DOM, HTML, Swing or network classes): CarbonLib and the managers that come with it, without HTML
 * rendering, URL Access and nibs, and the Game Sprockets. The browser's 3D build adds QuickDraw 3D, RAVE and OpenGL
 * (PpcLibraryParts3d: drawn by WebGL, Gpu3d); on the desktop PpcLibraryPartsDesktop (found by name) adds those and the
 * three. A library a program does not find is a missing import as on the desktop.
 */
class PpcLibraryParts {
	/** The parts in use: the desktop's, the browser's, or the browser's with QuickDraw 3D, RAVE and OpenGL (the classic
	 *  player's 3D build sets those before a program starts: {@link #use}) */
	static PpcLibraryParts IMPL = find();
	static void use(PpcLibraryParts parts) { IMPL = parts; }
	private static PpcLibraryParts find() {
		// -Dhz.portable68k=true: the browser player's parts on a JVM too (tests of the player's path; those of its 3D build:
		// use(new PpcLibraryParts3d()). Never named here: player-classic.wasm would take in all of QuickDraw 3D and OpenGL)
		if (Boolean.getBoolean("hz.portable68k")) return new PpcLibraryParts();
		try { return (PpcLibraryParts) Class.forName("PpcLibraryPartsDesktop").getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | RuntimeException | LinkageError e) { return new PpcLibraryParts(); }
	}
	/** Defines the libraries beyond the classic ones into l (and sets its carbon, textServices… fields) */
	void defineExtras(PpcLibraries l, PpcRuntime rt) { defineCarbon(l, rt); new PpcGameSprockets(rt).define(l); }
	/** CarbonLib and its managers, in the order PpcLibraries always defined them (a later registration of the same name wins) */
	final void defineCarbon(PpcLibraries l, PpcRuntime rt) {
		l.carbon=new PpcCarbon(rt);l.carbon.define(l);l.textServices=new PpcTextServices(rt);l.textServices.define(l);l.textension=new PpcTextension(rt);l.textension.define(l);nibs(l,rt);
		// CarbonLib's other managers (after the above)
		l.coreFoundation=new PpcCoreFoundation(rt);l.coreFoundation.define(l);
		new PpcNavServices(rt).define(l);new PpcPrinting(rt).define(l);new PpcDataBrowser(rt).define(l);
		new PpcCarbonUtilities(rt).define(l);l.carbonToolbox=new PpcCarbonToolbox(rt);l.carbonToolbox.define(l);new PpcMultiprocessing(rt).define(l);
		new PpcAtsui(rt).define(l);new PpcAppearance(rt).define(l);urlAccess(l,rt);new PpcKeychainIc(rt).define(l);new PpcNameRegistry(rt).define(l);
		new PpcAppleEventHelpers(rt).define(l);html(l,rt);new PpcQuickDrawExtras(rt).define(l); // CarbonLib 1.6 additions
	}
	/** Interface Builder nibs (an XML DOM): the desktop's; here no nib is ever found (kIBCarbonRuntimeCantFindNibFile) */
	void nibs(PpcLibraries l, PpcRuntime rt) {
		unavailable(l, rt, -10960, "CreateNibReference", "CreateNibReferenceWithCFBundle", "CreateWindowFromNib", "CreateMenuFromNib", "CreateMenuBarFromNib", "SetMenuBarFromNib");
		unavailable(l, rt, 0, "DisposeNibReference");
	}
	/** URL Access (the network): the desktop's; here a reference cannot be made (kURLUnsupportedSchemeError) and a transfer
	 *  fails as without a network (kEHOSTUNREACHErr); the version is there (programs that check it go on to their error paths) */
	void urlAccess(PpcLibraries l, PpcRuntime rt) {
		l.register(null, "URLGetURLAccessVersion", (r, c) -> { if (r.arg(0) != 0) r.memory.writeLong(r.arg(0), 0x02318000); r.ret(0); });
		unavailable(l, rt, -30774, "URLNewReference", "URLGetFileInfo");
		unavailable(l, rt, -3264, "URLSimpleDownload", "URLDownload", "URLSimpleUpload", "URLUpload", "URLOpen");
		unavailable(l, rt, -30770, "URLAbort", "URLGetBuffer", "URLGetCurrentState", "URLGetDataAvailable", "URLGetError", "URLGetProperty", "URLGetPropertySize", "URLReleaseBuffer", "URLSetProperty");
		unavailable(l, rt, 0, "URLDisposeReference", "URLIdle");
	}
	/** HTML Rendering (Swing's HTML views) and Apple Help: the desktop's; here unimpErr (a Boolean, a UPP or nothing: 0) */
	void html(PpcLibraries l, PpcRuntime rt) {
		for (String n : new String[]{"HRGetHTMLRenderingLibVersion", "HRNewReference", "HRNewReferenceInWindow", "HRDisposeReference", "HRFreeMemory",
				"HRScreenConfigurationChanged", "HRSetGrafPtr", "HRSetWindowRef", "HRSetEmbeddingControl", "HRActivate", "HRDeactivate", "HRDraw", "HRDrawInPort",
				"HRSetRenderingRect", "HRGetRenderedImageSize", "HRGetRenderedImageSize32", "HRScrollToLocation", "HRScrollToImageLocation32", "HRForceQuickdraw",
				"HRSetScrollbarState", "HRSetDrawBorder", "HRSetGrowboxCutout", "HRGoToFile", "HRGoToURL", "HRGoToAnchor", "HRGoToPtr", "HRGoToFSRef", "HRGoToCFURL",
				"HRGoToAnchorCFString", "HRGoToData", "HRGetRootURL", "HRGetBaseURL", "HRGetHTMLURL", "HRGetTitle", "HRGetHTMLFile", "HRGetRootURLAsCFString",
				"HRGetBaseURLAsCFString", "HRGetHTMLURLAsCFURL", "HRGetTitleAsCFString", "HRGetHTMLFileAsFSRef", "HRUtilCreateFullURL", "HRUtilGetFSSpecFromURL",
				"HRUtilGetURLFromFSSpec", "HRUtilCreateFullCFURL", "HRUtilGetFSRefFromURL", "HRUtilGetURLFromFSRef",
				"AHGotoApplicationHelp", "AHGotoMainTOC", "AHGotoPage", "AHLookupAnchor", "AHSearch"})
			unavailable(l, rt, -4, n);
		for (String n : new String[]{"HRIsHREvent", "HRRegisterWasURLVisitedUPP", "HRRegisterWasCFURLVisitedUPP", "HRRegisterNewURLUPP", "HRRegisterNewCFURLUPP",
				"HRRegisterURLToFSSpecUPP", "HRRegisterURLToFSRefUPP", "HRUnregisterWasURLVisitedUPP", "HRUnregisterWasCFURLVisitedUPP", "HRUnregisterNewURLUPP",
				"HRUnregisterNewCFURLUPP", "HRUnregisterURLToFSSpecUPP", "HRUnregisterURLToFSRefUPP", "NewHRWasCFURLVisitedUPP", "NewHRNewCFURLUPP",
				"NewHRURLToFSRefUPP", "DisposeHRWasCFURLVisitedUPP", "DisposeHRNewCFURLUPP", "DisposeHRURLToFSRefUPP", "InvokeHRWasCFURLVisitedUPP",
				"InvokeHRNewCFURLUPP", "InvokeHRURLToFSRefUPP"})
			unavailable(l, rt, 0, n);
	}
	/** Functions this player has not: each returns result (and says so once in the log) */
	static void unavailable(PpcLibraries l, PpcRuntime rt, int result, String... names) {
		for (String n : names) l.register(null, n, (r, c) -> { if (told.add(n)) System.err.println("[ppc] " + n + " is not in the browser's CarbonLib: returns " + result); r.ret(result); });
	}
	private static final java.util.Set<String> told = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
	/** The program ended: what the libraries keep is written (Core Foundation's preferences) */
	void shutDown(PpcLibraries l) { if (l.coreFoundation != null) l.coreFoundation.flushPreferences(); }
}
