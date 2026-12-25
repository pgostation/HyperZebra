/**
 * The desktop-only work the core used to do itself: menus, windows, Swing views (moved unchanged into src/ui by
 * tools/wasm-core/rewrites/move_to_host.py, listed in tools/wasm-core/moves.txt). Each method's body here is what the
 * headless core and the browser do; the desktop's {@code SwingUiHost} (src/ui) does what the code did before.
 * Found by name, as {@link Host} is, so a build of the core alone never pulls in the desktop.
 */
class UiHost {
	ButtonVideo openButtonVideo(OStack stack,ButtonMedia media) throws java.io.IOException { throw new java.io.IOException("MP4 playback is unavailable in this host"); }
	/** A 3D board's video (VR-SPEC-ja.md §9.6): as a button's, but the browser's 3D may draw it from the page itself (pageClip) */
	ButtonVideo openVideoTexture(OStack stack,ButtonMedia media) throws java.io.IOException { return openButtonVideo(stack,media); }
	/** A stack's MP4 (its VIDE resource): {width, height, length in ms, 1 with sound}, or null where it cannot be read (here
	 *  from the MP4's own boxes: Scene3DVideo.mp4Info; the desktop asks FFprobe, which knows rotated ones too) */
	long[] videoInfo(OStack stack,int resource) {
		if (stack == null || stack.rsrc == null) return null;
		return Scene3DVideo.mp4Info(HzImages.bytes(stack, stack.rsrc.getFileName1(resource, "VIDE")));
	}
	TimelineAudio openTimelineAudio(OStack stack,Timeline.Audio audio) throws java.io.IOException { throw new java.io.IOException("Timeline audio output is unavailable."); }
	/** A timeline's mixed sound (ShowMix: a whole 16-bit PCM WAV in memory) on the output's own clock. */
	TimelineAudio openTimelineWave(OStack stack,TimelineAudio.Wave wave) throws java.io.IOException { throw new java.io.IOException("Timeline audio output is unavailable."); }
	byte[] linkedAnimation(OStack stack,String uri) throws java.io.IOException { throw new java.io.IOException("Linked GIF must be embedded for this player"); }
	void animationChanged(OStack stack) { repaintCardPane(); }
	/** A card's 3D space got its first nodes or changed (the desktop puts its view in the card window) */
	void world3DChanged(OCard cd) {}
	/** A part went into the card's 3D space or came back to the screen (the desktop hides or shows its view) */
	void part3DSpaceChanged(OObject part) {}
	/** Before a card's 3D space is drawn by its view: the pictures of the parts put in it (the desktop paints their views) */
	void boards3DPictures(Scene3DPart world) {}
	private static volatile UiHost current;

	static UiHost get() {
		UiHost h = current;
		if (h == null) current = h = byName(System.getProperty("hz.uihost", "SwingUiHost"));
		return h;
	}
	static void set(UiHost h) { current = h; }

	private static UiHost byName(String name) {
		try { return (UiHost) Class.forName(name).getDeclaredConstructor().newInstance(); }
		catch (ReflectiveOperationException | LinkageError | RuntimeException e) { return new UiHost(); }
	}

	// ---- dialogs ----
	/** answer: the button clicked (b3 is the default). */
	String answer(OStack stack, String text, String b1, String b2, String b3) { return HeadlessDialogs.answer(text, b1, b2, b3); }
	/** ask [password]: {the button, the text typed}. */
	String[] ask(OStack stack, String text, String input, String cancel, String ok, boolean hidden) { return HeadlessDialogs.ask(text, input, cancel, ok, hidden); }

	// ---- type (TTalk.type, by hand: KeysUI) ----
	/** The letters into the paint text, a field's caret or the message box; false: nothing took them. */
	boolean typeIntoViews(String text, int[] modKeys, OField fieldWithCaret) throws xTalkException { return false; }
	/** Letters with modifier keys, through the OS keyboard. */
	void typeWithKeyboard(String text, int[] modKeys) {}

	// ---- menus (S6): what choosing an item does, the user level, the shown menu bar ----
	/** doMenu after no script took it: the item's built-in action or menu message. */
	void doMenu(String item, String menuName) throws xTalkException { HeadlessMenus.doMenu(item, menuName); }
	/** One of HyperCard's own menu commands by name (F1-F4: Undo, Cut, Copy, Paste). */
	void doMenuCommand(String name) throws xTalkException { HeadlessMenus.command(name); }
	/** The doMenu command of a script: with its modifier keys held and the "without dialog" choice. */
	void doMenuFromScript(String item, String menuName, boolean withoutDialog, int[] modKeys) throws xTalkException { HeadlessMenus.doMenu(item, menuName); }
	/** The menus follow the user level (items hidden or disabled below it). */
	void enforceUserLevel() {}
	/** reset menuBar: the standard menus again. */
	void resetMenuBar() { if (MenuNodes.get() instanceof PlainMenus) ((PlainMenus) MenuNodes.get()).reset(); }
	/** The checks of the paint Options menu: Grid, Draw Filled, Draw Centered, Draw Multiple. */
	boolean[] paintOptionChecks() {
		return new boolean[]{"true".equals(HeadlessProps.get("grid")), "true".equals(HeadlessProps.get("filled")),
			"true".equals(HeadlessProps.get("centered")), "true".equals(HeadlessProps.get("multiple"))};
	}
	/** The keyboard script the Keyboards menu has checked (0 Roman, 1 Japanese). */
	int keyScript() { return keyScript; }
	void setKeyScript(int script) { keyScript = script; }
	private int keyScript;
	/** The font families of the computer (the Font menu's items besides HyperCard's classic ones). */
	String[] fontFamilyNames() { return new String[0]; }
	/** Whether the card window shows its menu bar; null when it has none. */
	Boolean menuBarShown() { return null; }

	// ---- the message box (S5): GMsg.msg (the window) and GMsg.area (its text) on the desktop ----
	private String msgText = "";
	private int msgSelStart, msgSelEnd;
	private boolean msgShown, msgTyped;
	/** There is a message box (GMsg.msg exists). */
	boolean msgExists() { return true; }
	/** Its text field (GMsg.area exists). */
	boolean msgHasArea() { return true; }
	/** The card window and its message box's text field are there (PCARD.pc, its msg, GMsg.area). */
	boolean msgInCardWindow() { return true; }
	boolean msgVisible() { return msgShown; }
	void setMsgVisible(boolean shown) { msgShown = shown; }
	/** The window's text (GMsg.msg.getText) and the field's (GMsg.area.getText): the same here. */
	String msgText() { return msgText; }
	String msgAreaText() { return msgText; }
	void setMsgText(String text) { msgText = text == null ? "" : text; msgSelStart = msgSelEnd = msgText.length(); msgTyped = false; }
	int msgSelectionStart() { return Math.min(msgSelStart, msgText.length()); }
	int msgSelectionEnd() { return Math.min(msgSelEnd, msgText.length()); }
	String msgSelectedText() { int s = msgSelectionStart(), e = msgSelectionEnd(); return e > s ? msgText.substring(s, e) : null; }
	void msgSelect(int start, int end) { msgSelStart = Math.max(0, Math.min(start, msgText.length())); msgSelEnd = Math.max(msgSelStart, Math.min(end, msgText.length())); }
	void msgSetCaret(int at) { msgSelStart = msgSelEnd = Math.max(0, Math.min(at, msgText.length())); }
	void msgFocus() {}
	/** Text was typed into it since its text was set (GMsg.msg.typedInto). */
	boolean msgTypedInto() { return msgTyped; }

	/** What a button's view shows as its hilite, null when it has no view (the headless core: the model's hilite). */
	Boolean buttonViewHilite(OButton b) { return null; }

	// ---- reading a stack (S9) ----
	/** The wait cursor while a stack is read; run the result to end it. */
	Runnable beginBusy() { return () -> {}; }
	/** A sealed _stack.xml (Protect Stack's password) unsealed, or null when it could not be (XMLRead.lockedOut then). The
	 *  headless core has no StackProtection: the bytes as they are (a sealed file does not parse: the stack opens read-only). */
	byte[] unsealStack(byte[] data, String xmlfile, OStack stack) { return data; }
	/** After reading: the sealed pictures' key for the readers that only have the files. */
	void registerStackContentKey(OStack stack, String xmlfile) {}
	/** The stack could be read only partly: it opens read-only, with a notice. */
	void readOnlyNotice(OStack stack, String message) { System.err.println(message + " The stack is opened read-only."); }

	// ---- fields (S5) ----
	private final java.util.WeakHashMap<OField, PlainFieldView> fieldViews = new java.util.WeakHashMap<>();
	/** The field's view for its text selection (the headless core: one kept for each field). */
	FieldView fieldView(OField f) {
		synchronized (fieldViews) { return fieldViews.computeIfAbsent(f, PlainFieldView::new); }
	}

	// ---- stacks (S10) ----
	/** A stack object to read a stack into (the desktop's has the card window). */
	OStack newStack() { return new OStack(null); }
	/** Where the card window is on the screen, null when it is not showing. */
	java.awt.Point cardWindowLocation() { return null; }
	/** The card window has no title bar. */
	boolean cardWindowUndecorated() { return false; }
	/** The script editor keeps unsaved scripts of the stack being left (Cancel): the stack stays. */
	boolean scriptsKeptOnLeave(OStack s) { return false; }
	/** The stack is left for a window of its own and edits that would not stay with it (a timeline not applied) keep it (Cancel) */
	boolean editsKeptOnPark(OStack s) { return false; }
	/** The stack is left for a window of its own: what is being edited in it is set aside, not asked about (StackParking). */
	void parkStackEditing(OStack s) {}
	/** The stack left stayed on show after all: what was set aside is its again. */
	void cancelParkStackEditing(OStack s) {}
	/** A stack left for a window of its own is back on show (read again): what was set aside is its again. */
	void unparkStackEditing(OStack s) {}
	/** A stack in a window of its own is gone (closed, or every window closed: key null). */
	void forgetParkedStack(String windowKey) {}
	/** The stack being left is saved (or the user let it go unsaved); false: the stack stays. The headless core does
	 *  not write stacks. */
	boolean savedBeforeLeave(OStack s) { return true; }

	// ---- pictures and fonts (S10): the core has no images (P2) and no fonts ----
	/** A field's line height without a fixed one (OField.lineHeight): the classic strike's where known (as the desktop), else
	 *  size + size/4, about a host font's. */
	int fieldLineHeight(String font, int style, int size) {
		int[] m = OField.classicMetrics(font, size);
		return Math.max(1, m != null ? m[0] + m[1] : size + (size + 3) / 4);
	}
	/** The System's ICON 1 (note) and 2 (caution) are there (OButton.systemIcon). */
	boolean hasSystemIcon(int id) { return id == 1 || id == 2; }
	/** imageFilter, imageCombine, imageCreate, imageSize (TalkImage). */
	String talkImage(String function, String[] params) throws xTalkException { throw new xTalkException("Images are not available here: {0}", function); }

	// ---- shapes (S10): their geometry is the desktop's (java.awt.geom); the core has the rectangle ----
	float svgFilterPadding(SvgFilter f) { return f == null ? 0 : f.padding(); }
	/** Whether a shape has filter primitives to draw. */
	boolean svgFilterActive(SvgFilter f) { return f != null && !f.primitives.isEmpty(); }
	/** The picture through the filter (SvgFilter.apply) */
	java.awt.image.BufferedImage applySvgFilter(SvgFilter f, java.awt.image.BufferedImage source) { return f == null ? source : f.apply(source); }
	/** SvgFilter.writeXML */
	void writeSvgFilter(SvgFilter f, XmlOut w) throws XmlException { f.writeXML(w); }
	String svgFilterText(SvgFilter f) { return f == null ? "" : f.toSvg(); }
	SvgFilter svgFilterFromText(String text) throws xTalkException { return SvgFilter.fromSvgText(text); }
	SvgFilter readSvgFilter(XmlIn r) throws XmlException { return SvgFilter.readXML(r); }
	/** Whether the bytes are a picture (ImageIO reads them): the headless core knows PNG and JPEG by their first bytes. */
	boolean readableImage(byte[] data) throws java.io.IOException {
		if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') return true;
		return data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;
	}
	/** A text shape's lettering at its natural size (set the text, textFont, textSize, textStyle): its glyphs' bounds
	 *  (OShape.naturalTextBounds), as the desktop measures them. They come from the fonts of the JVM (the player and movie
	 *  export on the JVM, hz run, hz mcp) or, in the browser, of the page's canvas (the web class library's glyphs, traced
	 *  as the shape is drawn). Only where there are no fonts (a JVM without any) about 0.6 em a letter and 0.75 em high. */
	java.awt.Dimension shapeTextSize(OShape s) { return shapeTextSize(s, shapeTextBounds(s)); }
	private static java.awt.Dimension shapeTextSize(OShape s, java.awt.geom.Rectangle2D b) {
		if (b != null) return new java.awt.Dimension(Math.max(1, (int) Math.ceil(b.getWidth())), Math.max(1, (int) Math.ceil(b.getHeight())));
		int size = Math.max(1, s.fontSize);
		return new java.awt.Dimension(Math.max(1, (int) Math.ceil(s.text.length() * size * 0.6)), Math.max(1, (int) Math.ceil(size * 0.75)));
	}
	/** The fonts could not be had here (once is enough to know). */
	private static volatile boolean noShapeFonts;
	/** A text shape's glyphs' bounds (OShape.naturalTextBounds), null where there are no fonts. */
	static java.awt.geom.Rectangle2D shapeTextBounds(OShape s) {
		if (noShapeFonts) return null;
		try { return s.naturalTextBounds(); }
		catch (OutOfMemoryError | StackOverflowError e) { throw e; }
		catch (Throwable e) { // (a JVM without fonts: fontconfig finds none, the font library does not load)
			noShapeFonts = true;
			System.out.println("Text shapes are sized roughly here (no fonts): " + e);
			return null;
		}
	}
	/** The bounds of a shape's rotated rectangle on the card (OShape.frame().getBounds()). */
	java.awt.Rectangle shapeFrameBounds(OShape s) {
		double r = Math.toRadians(s.rotation), c = Math.cos(r), n = Math.sin(r), cx = s.width / 2.0, cy = s.height / 2.0;
		double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
		for (double[] p : new double[][]{{0, 0}, {s.width, 0}, {0, s.height}, {s.width, s.height}}) {
			double x = s.left + cx + (p[0] - cx) * c - (p[1] - cy) * n, y = s.top + cy + (p[0] - cx) * n + (p[1] - cy) * c;
			minX = Math.min(minX, x); minY = Math.min(minY, y); maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
		}
		int x0 = (int) Math.floor(minX), y0 = (int) Math.floor(minY);
		return new java.awt.Rectangle(x0, y0, (int) Math.ceil(maxX) - x0, (int) Math.ceil(maxY) - y0);
	}

	// ---- beeps, the JIT, sound, the 68K externals' animation (S10) ----
	void beep() {}
	/** TalkJit: a hot loop, counted loop or handler as compiled code; null: interpret it. The core compiles nothing at run time:
	 *  it runs the code compiled when the stack was exported for the web (TalkJitAot), if any. */
	Result jitLoop(TTalk t, OObject object, OObject target, String message, java.util.ArrayList<String> scriptList, int line, int endRepeat,
			MemoryData memData, String[] parentparams, int mode) throws xTalkException {
		if(!TalkJit.enabled || TalkJit.AOT.isEmpty()) return null;
		return TalkJit.enterLoop(t, object, target, message, scriptList, line, endRepeat, memData, parentparams, mode);
	}
	Result jitCount(TTalk t, OObject object, OObject target, String message, java.util.ArrayList<String> scriptList, int line, int endRepeat, int from, int to,
			MemoryData memData, String[] parentparams, int mode) throws xTalkException {
		if(!TalkJit.enabled || TalkJit.AOT.isEmpty()) return null;
		return TalkJit.enterCount(t, object, target, message, scriptList, line, endRepeat, from, to, memData, parentparams, mode);
	}
	Result jitEnter(TTalk t, OObject object, OObject target, String message, java.util.ArrayList<String> scriptList, int start, int end,
			MemoryData memData, String[] parentparams, int mode) throws xTalkException {
		if(!TalkJit.enabled || TalkJit.AOT.isEmpty()) return null;
		return TalkJit.enter(t, object, target, message, scriptList, start, end, memData, parentparams, mode);
	}
	/** TalkJit's run-time compiler (the desktop's hidden classes); none in the core */
	TalkJit.Compiler talkJitCompiler() { return null; }
	/** debug sound on / off (TSound.use). */
	void setSoundOn(boolean on) {}

	// ---- files (S10) ----
	/** A script may read or write the file (access: READ, WRITE, READ_WRITE): on the desktop the Sandbox asks. */
	boolean allowScriptFile(java.io.File f, String access) { return true; }
	/**
	 * delete file / delete folder (OpenXTalk): a file, or a folder with nothing in it; true when it is gone. On the desktop the
	 * Sandbox asks (DELETE) and a file the stack did not make itself goes to HyperZebra HD's Deleted Files (SwingUiHost).
	 */
	boolean deleteScriptFile(java.io.File f) {
		if(!f.exists() || !allowScriptFile(f, "DELETE")) return false;
		return f.delete();
	}
	/**
	 * importAssets3D (ENGINE-ASSETS-SPEC-ja.md §9): a package's assets into the current card's (or background's) 3D space and
	 * resources, the report as text. The importer is found by name (it unpacks archives and decodes pictures: the browser's
	 * player has none of it), so the core alone never pulls it in.
	 */
	String importAssets3D(OStack st, java.io.File f, boolean background, String license) throws java.io.IOException { return importAssets3D(st, f, background, license, false); }
	/** baked: tile maps drawn into card pictures, not tile layers (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.6) */
	String importAssets3D(OStack st, java.io.File f, boolean background, String license, boolean baked) throws java.io.IOException {
		try{
			java.lang.reflect.Method m = Class.forName("EngineAssetImport").getDeclaredMethod("command", OStack.class, java.io.File.class, boolean.class, String.class, boolean.class);
			m.setAccessible(true);
			return (String)m.invoke(null, st, f, background, license, baked);
		}catch(java.lang.reflect.InvocationTargetException e){
			Throwable c = e.getCause();
			if(c instanceof java.io.IOException io) throw io;
			if(c instanceof RuntimeException r) throw r;
			throw new java.io.IOException(String.valueOf(c));
		}catch(ReflectiveOperationException | LinkageError e){
			throw new java.io.IOException("Importing assets is not available in this player");
		}
	}
	boolean scriptFileWriteAllowedWithoutAsking(java.io.File f) { return true; }
	/** Authorizes reopening an existing script file for writing or reports why it cannot be written. */
	void prepareScriptFileWrite(java.io.File f) throws xTalkException {
		throw new xTalkException("Could not save \"{0}\".\nCheck the file's lock and write permissions.", f.getName());
	}

	// ---- the rest of the desktop's pieces (S10 part 3) ----
	/** What plays the sounds of the sound channels with a name and of 3D nodes, and how loud each channel is (SoundChannels) */
	SoundChannels.Output soundOutput() { return silent; }
	private final SoundChannels.Output silent = new SoundChannels.Silent();
	/** play stop on a numbered channel: its queue and its looping sound, over fade seconds (SoundChannels.NO_FADE: at once) */
	void playStop(int channel, double fade) {}
	/** set the spaceStyle3D (SpaceStyle3D): the host asked to show the stack that way (it says when it does) */
	void spaceStyleRequest(String style) {}
	/** the stack's space styles changed (SpaceStyle3D.poll): "allowed\nfirst\nvolume size" */
	void spaceStylesOf(String text) {}
	/** A note in the queue of a numbered channel, coming in over fade seconds; false when there is no such sound (soundLastError) */
	boolean playNotes(OStack s, String sound, String[] notes, int tempo, int volume, int channel, double fade) throws xTalkException { return true; }
	/** play <sound> looping on a numbered channel: the sound (a name or sound data) over and over beside its queue, in place of
	 *  the one looping before; false when there is no such sound (soundLastError) */
	boolean playLooping(OStack s, String sound, int channel, double fade) { return true; }
	/** play stop looping: only the looping sound of the channel stops */
	void playStopLooping(int channel, double fade) {}
	String soundLastError() { return ""; }
	void focusCardPane() {}
	void repaintCardPane() {}
	/** Publish one frozen integer pixel frame; the renderer scales and places it. */
	void presentPixels(PixelOverlay frame) { CardScreen.overlayReplaced(); PixelOverlay.current = frame; repaintCardPane(); }
	boolean hasCardPane() { return false; }
	void setClipboardText(String text) { HeadlessProps.set("clipboard", text); }
	/** ask file's save dialog: the path chosen (as scripts see it), null for Cancel. */
	String askFile(OStack stack, String prompt, String filename) { return null; }
	/** A file a script wrote has been closed (close file): the browser player keeps it (PlayerUiHost) */
	void scriptFileWritten(java.io.File f) {}
	/** Whether a 68K external's plain Standard File dialogs are the page's (the web player: PlayerFiles), not the host's */
	boolean pageFileDialogs() { return false; }
	/** The page's dialog to open a file the predicate takes, from the folder or the user's computer; null for Cancel */
	java.io.File pageOpenFile(String prompt, java.io.File folder, java.util.function.Predicate<java.io.File> accept) { return null; }
	/** The page's dialog for a name to save as in the folder; null for Cancel */
	java.io.File pageSaveFile(String prompt, java.io.File folder, String name) { return null; }
	/** select <part>: the button, field or shape tool takes it. Headless (player, hz run, hz mcp): the part Copy / Cut / Delete
	 *  Button and Field (doMenu) act on, with its tool chosen; the desktop's SwingUiHost selects it in the card window. */
	void selectPart(OObject obj) {
		HeadlessMenus.selected = obj;
		try { TTalk.doScriptforMenu(obj instanceof OButton ? "choose button tool" : obj instanceof OField ? "choose field tool" : "choose browse tool"); }
		catch (xTalkException e) { /* the tool stays */ }
	}
	/** A field has a view to select in (the headless core: its FieldView, always). */
	boolean fieldHasView(OField f) { return true; }
	/** click at x,y (card coordinates) into the unlocked field f: its insertion point there (the desktop: PointerUI, the Swing
	 *  view's caret; the player: CardRenderer's layout). Here, without a layout, at the end of its text. */
	void fieldInsertionPointAt(OField f, int x, int y) { int n = f.getText() == null ? 0 : f.getText().length(); f.view().setSelectionStart(n); f.view().setSelectionEnd(n); }
	void keepFieldScroll(OField f, Runnable r) { r.run(); }
	String browseUrl(java.net.URI uri) { return "Could not open the specified URL: no web browser."; }
	boolean isMessageWatcher(Object dialog) { return false; }
	boolean isVariableWatcher(Object dialog) { return false; }
	java.awt.Rectangle dialogBounds(Object dialog) { return new java.awt.Rectangle(); }
	String paintTextFontSetting() { return HeadlessProps.get("textfont"); }
	boolean focusOwner(javax.swing.JComponent c) { return false; }
	java.awt.Point cardScroll() { OStack st = HZ.stack(); return st != null && st.scroll != null ? new java.awt.Point(st.scroll.x, st.scroll.y) : new java.awt.Point(0, 0); }
	String pictureScroll(Object w) { return "0,0"; }
	java.awt.Rectangle toolPaletteBounds() { return null; }
	boolean isCardWindow(OWindow w) { return w == OWindow.cdwindow; }
	java.awt.Point cardWindowPlace() { return null; }
	void writeStackFile(OStack s, boolean lockChange) {}
	boolean pictureUndecorated(Object w) { return false; }
	void pictureSetScroll(Object w, int x, int y) {}
	void pictureDithering(Object w, boolean on) {}
	void pictureScale(Object w, float scale) {}
	boolean pictureIsPalette(Object w) { return false; }
	String osaLanguage(OsaScript s) { return "AppleScript"; }
	String osaSubtype(OsaScript s) { return "ascr"; }
	java.io.File mountedDiskFolder(String name) { return null; }
	/** Volumes the host has besides its own disks, by name: the web player's page volumes (the CD a stack was exported from:
	 *  "Cosmic Osmo CD", PlayerUiHost). HyperTalk paths (mountedDiskFolder) and the 68K File Manager (FileSystem68k) name them. */
	java.util.Map<String, java.io.File> pageVolumes() { return java.util.Collections.emptyMap(); }
	/** The language HyperZebra starts in (PCARD.language), and the card window's (its lang, else that one). */
	String startLanguage() { return HZ.intl() != null ? HZ.intl().tag() : "en"; }
	String cardWindowLanguage() { return startLanguage(); }
	boolean japaneseCardWindow() { return HZ.intl() != null && International.sameLanguage(HZ.intl().tag(), "ja"); }
	AuthoringUndo newAuthoringUndo() { return null; }
	/** AppSettings.of / put / kept: the settings of programs and stacks in the launcher's store (LauncherStore, while it is in use) */
	AppSettings appSettingsOf(java.io.File file) { return null; }
	void appSettingsPut(java.io.File file, AppSettings settings) {}
	boolean appSettingsKept() { return false; }
	/** StackProtection.askPassword: the password of a protected stack typed in a dialog; null when cancelled (headless: always) */
	String askStackPassword(String message) { return null; }
	/** Sandbox.RUN_PROGRAM / OPEN_URL: what a script asks the Sandbox for (the request's words, translated when shown) */
	static final String SANDBOX_RUN_PROGRAM = "wants to run a program of this computer:", SANDBOX_OPEN_URL = "wants to open in the web browser:";
	/** GStackWindow: the windows of stacks open behind the card window all close / one's stack is gone / its stack did not come back */
	void stackWindowsDisposeAll() {}
	/** Sandbox.stackOpened: a stack opened, its own folder is free to it and the folders round it are read only */
	void sandboxStackOpened(java.io.File file) {}
	/** TXcmd.applicationOpened: a stack that is an application (standalone) opened: its externals answer from any stack */
	void externalsApplicationOpened(OStack stack) {}
	/** PCARD.successOpenFile: the stack read into the card window is shown (its UI and its saving thread start) */
	void stackOpenSucceeded() {}
	/** PCARD.pc: the card window (OStack.inCardWindow compares a stack's own window with it); null without one */
	Object cardWindowFrame() { return null; }
	/** PCARD.exit: HyperZebra quits as its Quit menu does (a program asked: hostquit) */
	void quitApplication() {}
	/** PCARD.openFiles: files opened as the launcher opens them (askStacks: a stack among them may ask first) */
	void openFiles(java.util.List<java.io.File> files, boolean askStacks) {}
	/** StackSettings.changed: the open stack's settings were stored: held modifier keys let go (GUI.clearModifierKeys), the zoom applied */
	void stackSettingsApplied(boolean zoomChanged) {}
	/** OStack.openStackFile (the card window's): a dropped ZIP expanded, the stack in it (StacksUI.expandZipArchive); null: nothing to open */
	java.io.File expandZipArchive(java.io.File zip) { return null; }
	/** OStack.openStackFile: a file's resource fork opened in the resource editor (GLauncher.openResourceForkInEditor); false: none */
	boolean openResourceForkInEditor(String path) { return false; }
	void stackWindowDiscard(String key) {}
	void stackWindowNotBroughtBack(String key) {}
	/** StackTranslation: the language and engine of the launcher's translation settings (TranslationSettings) */
	String translationTarget() { return Translation.defaultTarget(); }
	String translationEngine() { return Translation.ENGINE_TRANSLATION; }
	/** StackTranslation: a stack's translations came, its card window is drawn again later on the event thread (not when skip says so then) */
	void repaintStackLater(OStack stack, java.util.function.BooleanSupplier skip) {}
	/** PictureTranslation.aheadTexts: the text read in a stack's pictures to translate ahead (none without Tesseract here) */
	java.util.List<Translation.ProgramText> pictureTranslationAheadTexts(OStack stack, java.io.File file, String from, Translation.PictureProgress progress) { return new java.util.ArrayList<Translation.ProgramText>(); }
	/** PictureCache.read: a copy of a picture through the shared cache */
	java.awt.image.BufferedImage pictureCacheRead(java.io.File file, String kind, ImageLoader loader) throws java.io.IOException { return loader.load(file); }
	/** PictureCache.invalidate: a picture file changed on disk (the windows that share it read it again) */
	void pictureCacheInvalidate(java.io.File file) {}
	/** An error or notice with an OK button (HCConvert: a stack that could not be read); the headless core logs it */
	void alert(String text) { HeadlessDialogs.answer(text, "OK", null, null); }
	/** StackProgress.open / close: the progress window of a stack being imported (small ones show none) */
	void stackProgressOpen(OStack stack, String fileName, String step, long totalBytes) {}
	void stackProgressClose(OStack stack) {}
	/** HomeGuard.installed: a new Home stack was made (the guard takes it as the known one) */
	void homeGuardInstalled() {}
	/** Sandbox.forgetBuiltInFolders: the built-in folders (Home, HyperZebra HD) moved; found again when asked */
	void sandboxForgetBuiltInFolders() {}
	/** The debugger left a paused script: the script editor's debug line and the variable watcher follow (ScriptEditor, VariableWatcher) */
	void scriptDebuggerEnded() {}
	/** EdtTrace.fileCheck: the time a file check took (negative: skipped), for -Dhz.edttrace's statistics */
	void edtTraceFileCheck(long nanos) {}
	/** LauncherStore.recordDocument: a document a 68K program opened, in the launcher's history (its Recent Documents) */
	void launcherRecordDocument(java.io.File program, java.io.File document) {}
	/** AuthoringUndoView.selection: the part selected in the editor (a snapshot of the history keeps it to select it again) */
	OObject authoringUndoSelection() { return null; }
	/** AuthoringUndoView.updateMenus: the Undo and Redo menu items enabled as the history allows */
	void authoringUndoUpdateMenus() {}
	boolean stackHasPane(OStack s) { return false; }
	void repaintStackFrame(OStack s) {}
	boolean powerKeys() { return "true".equals(HeadlessProps.get("powerkeys")); }
	boolean onEventThread() { return false; }
	/** A paint layer or an OSA script in the XML: the headless core reads on past its element. */
	/** OsaScript.writeXML (the core reads none) */
	void writeOsaScript(OsaScript s, XmlOut w, String indentAfter) throws XmlException {}
	/** Whether the stack's _stack.xml carries the key its pictures are sealed with (the desktop: only when the XML itself is
	 *  sealed, StackSeal.sealsXml). The browser player keeps it as the export gave it (the XML unsealed, the key in it). */
	boolean writesContentKey(OStack s) { return true; }
	/** encrypt / decrypt (TalkBinary.crypt): the desktop's javax.crypto (TalkCrypt); none here */
	String crypt(boolean encrypt, String data, String cipherName, String secret, boolean password) throws java.security.GeneralSecurityException {
		throw new java.security.GeneralSecurityException("encrypt and decrypt are not available here");
	}
	/** The picture in image file data (TalkBinary.image): PNG, JPEG, BMP or PICT here; the desktop reads what ImageIO reads too */
	java.awt.image.BufferedImage decodeImage(byte[] b) {
		HzImage p = PlayerUiHost.decodeImageData(b);
		if (p == null || p.width <= 0 || p.height <= 0) return null;
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(p.width, p.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, p.width, p.height, p.argb, 0, p.width);
		return img;
	}
	/** OShape.setImagePixels: the picture as PNG bytes */
	byte[] encodePng(java.awt.image.BufferedImage img) {
		HzImage p = new HzImage(img.getWidth(), img.getHeight());
		img.getRGB(0, 0, p.width, p.height, p.argb, 0, p.width);
		return HzPng.encode(p);
	}
	/** An OpenXTalk scrollbar's bar starts (on) or stops telling its button that the user moved it (OButton.scrolled) */
	void listenScrollbar(OButton self, javax.swing.JScrollBar bar, boolean on) {}
	/** An OpenXTalk scrollbar's numbers onto its bar (OButton.syncScrollbar; the desktop's JScrollBar, on the event thread) */
	void scrollbarValues(OButton self, javax.swing.JScrollBar bar, int value, int thumb, int start, int end, int line, int page) {}
	/** the screenRects / the workingScreenRects: one "left,top,right,bottom" a line (the working ones without menu bar and dock) */
	String screenRects(boolean working) { String v = HeadlessProps.get("screenrect"); return v != null ? v : "0,0,640,480"; }
	/** The characters of a text as the user sees them (grapheme clusters: the desktop's BreakIterator): here a character with
	 *  the combining marks, variation selectors and zero-width joins that follow it */
	java.util.List<String> characters(String text) {
		java.util.List<String> out = new java.util.ArrayList<String>();
		int n = text.length();
		for (int i = 0; i < n; ) {
			int from = i;
			i += Character.charCount(text.codePointAt(i));
			while (i < n) {
				int c = text.codePointAt(i), t = Character.getType(c);
				boolean joined = t == Character.NON_SPACING_MARK || t == Character.ENCLOSING_MARK || t == Character.COMBINING_SPACING_MARK
					|| (c >= 0xFE00 && c <= 0xFE0F) || (c >= 0xE0100 && c <= 0xE01EF) || (c >= 0x1F3FB && c <= 0x1F3FF) || c == 0x200D
					|| text.codePointBefore(i) == 0x200D;
				if (!joined) break;
				i += Character.charCount(c);
			}
			out.add(text.substring(from, i));
		}
		return out;
	}
	/** A shape's texture (OShape.texturePng: PNG bytes) as a picture; null when it is not one */
	java.awt.image.BufferedImage shapeTexture(byte[] png) {
		HzImage p = PngDecoder.decode(png);
		if (p == null) return null;
		java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(p.width, p.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		b.setRGB(0, 0, p.width, p.height, p.argb, 0, p.width);
		return b;
	}
	/** A <paintLayer/> of a card or background (its picture is read later, by its file name) */
	PaintLayer readPaintLayer(XmlIn r) { return PaintLayer.readXML(r); }
	OsaScript readOsaScript(XmlIn r) throws XmlException { r.skipElement(); return null; }

	// ---- windows (S10 part 4) ----
	boolean windowShowing(OWindow w) { return false; }
	boolean toolPaletteVisible() { return false; }
	String pictureWindowName(Object w) { return ""; }

	// ---- S10 part 5 ----
	int popupSelectedIndex(Object p) { return -1; }
	void selectPopupLine(Object p, int line) {}
	void showFieldFont(OField f, String name, int style, double size) {}
	/** The card window has its menu bar (PCARD.pc.menu) and the paint menus (PCARD.pc.paintMenu): the headless core's
	 *  menus are PlainMenus'. */
	boolean hasCardMenus() { return true; }
	boolean hasPaintMenus() { return true; }
	/** A paint tool is chosen, so the menus are the paint bar's (Edit's Cut/Copy/Clear Picture, Paint, Options): the desktop's
	 *  card window with its paint tool; the player's HzPaint tool (PlayerUiHost) */
	boolean paintMenusShown() { return Host.get().hasCardWindow() && Host.get().paintToolActive(); }
	/** A paint selection is up (HyperCard's Edit menu then says Cut/Copy/Clear Picture) */
	boolean paintSelectionUp() { return false; }

	// ---- S10: the views plain TeaVM still met ----
	void showFieldSelection(OField f) {}
	void showOutlineSelection(OField f) {}
	void expandOutline(OField f) {}
	void shapeViewVisible(OShape s) {}
	void shapeViewFaded(OShape s, boolean visibleBefore) {}
	void shapeViewUpdated(OShape s) {}
	void clearButtonGroups() {}

	// ---- desktop classes' static methods (rewrites/facade.py, facades.txt) ----
	/** TXcmd.has68kExternal */
	boolean tXcmdHas68kExternal(OStack a0, java.lang.String a1, java.lang.String a2) { return false; }
	/** TXcmd.CallExternalCommandOf */
	Result tXcmdCallExternalCommandOf(OStack a0, java.lang.String a1, java.lang.String[] a2, OObject a3, MemoryData a4, boolean a5, Result a6) throws xTalkException { return null; }
	/** TXcmd.runnable68kExternal */
	boolean tXcmdRunnable68kExternal(java.lang.String a0, java.lang.String a1) { return false; }
	/** TXcmd.externalOwner */
	OStack tXcmdExternalOwner(java.lang.String a0, java.lang.String a1) { return null; }
	/** TXcmd.CallExternalCommand */
	Result tXcmdCallExternalCommand(java.lang.String a0, java.lang.String[] a1, OObject a2, MemoryData a3, boolean a4, Result a5) throws xTalkException { throw new xTalkException("Can't understand {0}", a0); }
	/** TXcmd.resourcesOf */
	Rsrc tXcmdResourcesOf(OStack a0) { return null; }
	/** TSound.use: HyperZebra's sound is on (the 68K VM's sound reads it) */
	boolean soundOn() { return true; }
	/** Xcmd68k.hasSessions */
	boolean xcmd68kHasSessions() { return false; }
	/** The message watcher is on the screen: every message must go through ReceiveMessage to be listed (TalkWasmLoops' inlined calls) */
	boolean messageWatcherShown() { return false; }
	/** xcmd68kHasSessions without a lock (Xcmd68k.hasSessionsHint), for compiled HyperTalk */
	boolean xcmd68kHasSessionsHint() { return xcmd68kHasSessions(); }
	/** Xcmd68k.hasWindowSessions */
	boolean xcmd68kHasWindowSessions() { return false; }
	/** Xcmd68k.pump: at the script thread's idle, the kept VMs' windows get their events */
	void xcmd68kPump() {}
	/** Xcmd68k.pumpIfDue */
	void xcmd68kPumpIfDue() {}
	/** Xcmd68k.pumpWhileWaiting */
	void xcmd68kPumpWhileWaiting() {}
	/** Xcmd68k.redrawHookedCards */
	boolean xcmd68kRedrawHookedCards(OStack a0) { return false; }
	/** Xcmd68k.redrawHookedCards */
	boolean xcmd68kRedrawHookedCards(OStack a0, int a1, int a2, int a3, int a4) { return false; }
	/** Xcmd68k.cardDrawingHooked */
	boolean xcmd68kCardDrawingHooked(OStack a0) { return false; }
	/** Xcmd68k.findWindow */
	OXWindow.External xcmd68kFindWindow(java.lang.String a0) { return null; }
	/** Xcmd68k.findWindowById */
	OXWindow.External xcmd68kFindWindowById(int a0) { return null; }
	/** MacApp68k.isApplication */
	boolean macApp68kIsApplication(java.io.File a0) { return false; }
	/** FileManager68k.programName */
	java.lang.String fileManager68kProgramName(StackTextEncoding a0, java.lang.String a1) { return a1; }
	/** FileManager68k.otherReadings */
	java.util.List<java.lang.String> fileManager68kOtherReadings(java.lang.String a0) { return new java.util.ArrayList<String>(); }
	/** FileManager68k.catalogEntries: a folder's entries as its volume's catalog has them (null when it cannot be read) */
	java.io.File[] fileManager68kCatalogEntries(java.io.File a0) { return a0.listFiles(); }
	/** FileManager68k.displayName: the Mac name of a host file as the user reads it */
	java.lang.String fileManager68kDisplayName(java.lang.String a0) { return a0; }
	/** DiskImagesUI.openFromUser: a disk image opened as a stack is mounted for the Mac programs instead (true); the headless
	 *  core and the browser have no disks to mount (false: it is opened as a stack) */
	boolean diskImagesOpenFromUser(java.io.File file) { return false; }
	/** HomeGuard.beforeSave / saved: the Home stack's guard around a save (its copy kept, checked after) */
	void homeGuardBeforeSave(java.io.File file) {}
	void homeGuardSaved(java.io.File file) {}
	/** StackSaving.autosaveFailed / recovered: the card window's "not saved" notice */
	void stackSavingAutosaveFailed(OStack stack) {}
	void stackSavingRecovered(OStack stack) {}
	/** PictureSaver.flush: card pictures still being written in the background, written now */
	void pictureSaverFlush() {}
	/** StackFileIcon.apply / applyIfMissing: a .hzb file's Finder icon from its stack's icon */
	void stackFileIconApply(java.io.File folder, java.io.File file) {}
	boolean stackFileIconApplyIfMissing(java.io.File folder, java.io.File file) { return false; }
	/** A picture read once for every window that shows it (PictureCache.readShared); here read each time */
	interface ImageLoader { java.awt.image.BufferedImage load(java.io.File file) throws java.io.IOException; }
	java.awt.image.BufferedImage pictureCacheReadShared(java.io.File file, String kind, ImageLoader loader) throws java.io.IOException { return loader.load(file); }
	/** Fonts68k.drawPictureText: a PICT's text in the host font of its classic font number (style as java.awt.Font's) with
	 *  the baseline's left end at x,y; its width. textAntialiasHint: its smoothing (null: as it is) */
	int fonts68kDrawPictureText(java.awt.Graphics2D g, int id, int size, int style, String text, int x, int y) {
		g.setFont(new java.awt.Font(id == 4 || id == 22 ? "Monospaced" : "SansSerif", style, size));
		g.drawString(text, x, y);
		return g.getFontMetrics().stringWidth(text);
	}
	Object fonts68kTextAntialiasHint() { return null; }
	/** FileManager68k.existingOrUnarchived */
	java.io.File fileManager68kExistingOrUnarchived(java.io.File a0, java.lang.String a1) { return null; }
	/** FileSystem68k.hostVolumeNamed */
	java.io.File fileSystem68kHostVolumeNamed(java.lang.String a0) { return null; }
	/** FileSystem68k.externalsVolume */
	java.io.File fileSystem68kExternalsVolume(OStack a0) { if (a0 == null || a0.path == null) return null; java.io.File f = new java.io.File(a0.path).getAbsoluteFile(); if (f.getName().equals("_stack.xml")) f = f.getParentFile(); return f == null ? null : f.getParentFile(); }
	/** FileSystem68k.macPathOf */
	java.lang.String fileSystem68kMacPathOf(java.io.File a0) { return null; }
	/** FileSystem68k.hyperZebraProgram */
	java.io.File fileSystem68kHyperZebraProgram() { return new java.io.File("/HyperZebra"); }
	/** StackBundle.host */
	java.io.File stackBundleHost(java.io.File a0) { return a0; }
	/** StackBundle.host */
	java.lang.String stackBundleHost(java.lang.String a0) { return a0; }
	/** The stack a path stands for when stacks are compared (TTalk.stackIdentityPath: the current stack, the stacks in other
	 *  windows, go back): StackBundle.host; hz run, hz test and hz mcp (CliUiHost) give the user's stack for their copy of it */
	java.io.File stackIdentity(java.io.File a0) { return stackBundleHost(a0); }
	/** StackBundle.packedOf */
	java.io.File stackBundlePackedOf(java.io.File a0) { return null; }
	/** StackBundle.isPacked */
	boolean stackBundleIsPacked(java.io.File a0) { return a0 != null && a0.isFile() && a0.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb"); }
	/** StackBundle.folderAround */
	java.io.File stackBundleFolderAround(java.io.File a0) { java.io.File f = a0 == null ? null : a0.getAbsoluteFile(); if (f == null) return null; String n = f.getName(); if (n.equals("_stack.xml") || n.equals("toc.xml")) f = f.getParentFile(); return f == null ? null : f.getParentFile(); }
	/** ScriptWeb.fetch */
	java.lang.String scriptWebFetch(java.lang.String a0) throws xTalkException { throw new xTalkException("Cannot open URL: {0}", a0); }
	/** ScriptWeb.request: a web request the script waits for (post, get URL … with headers). The browser's player waits for its page (PlayerUiHost) */
	WebRequest.Answer scriptWebRequest(WebRequest request) throws xTalkException {
		throw new xTalkException("This player cannot wait for a web request: use start task \"fetchURL\" with <url> sending <data>");
	}
	/** What runs start task's work (ScriptTasks): none in the headless core */
	ScriptTasks.Backend scriptTaskBackend() { return null; }
	/** What carries a new room's connections (the WebRTC extension, RtcWords): none in the headless core */
	RtcBackend rtcBackend() { return null; }
	/** ScriptWeb.store */
	void scriptWebStore(java.lang.String a0, java.lang.String a1, boolean a2) throws xTalkException { throw new xTalkException("Cannot open URL: {0}", a0); }
	/** Speech.programName */
	java.lang.String speechProgramName() { return null; }
	/** Speech.speak */
	void speechSpeak(java.lang.String a0, java.lang.String a1) {}
	/** Speech.stop */
	void speechStop() {}
	/** Speech.isGenderWord */
	boolean speechIsGenderWord(java.lang.String a0) { return a0.equalsIgnoreCase("male") || a0.equalsIgnoreCase("female") || a0.equalsIgnoreCase("neuter") || a0.equalsIgnoreCase("robotic"); }
	/** Speech.voiceForGender */
	java.lang.String speechVoiceForGender(java.lang.String a0) { return ""; }
	/** ScriptEditor.showRuntimeError */
	void scriptEditorShowRuntimeError(OObject a0) {}
	/** ScriptEditor.showRuntimeWarnings: a script line gave a warning (TalkWarnings) */
	void scriptEditorShowWarnings(OObject a0) {}
	/** StackGuard.enter */
	OStack stackGuardEnter(OObject a0) { return null; }
	/** StackGuard.leave */
	void stackGuardLeave(OStack a0) {}
	/** StackGuard.runningStack */
	OStack stackGuardRunningStack() { return null; }
	/** StackGuard.allowsSet */
	boolean stackGuardAllowsSet(OObject a0, java.lang.String a1, java.lang.String a2) { return true; }
	/** GUI.dropSelectedRange */
	void gUIDropSelectedRange() {}
	/** GUI.cancelMouseUp */
	void gUICancelMouseUp() {}
	/** GUI.mouseUpCancelled */
	boolean gUIMouseUpCancelled() { return false; }
	/** GUI.forgetClicks */
	void gUIForgetClicks() {}
	/** Copies the colours AddColor has drawn in the card window. */
	HzImage snapshotAddColor(OStack stack) {
		HzImage layer=HzAddColor.layer(stack);
		return layer==null?null:new HzImage(layer.width,layer.height,layer.argb.clone());
	}
	boolean supportsLiveCardTransition(OStack stack) { return false; }
	/** VEffect.setOldOff */
	void vEffectSetOldOff() {}
	/** VEffect.lockLazily */
	void vEffectLockLazily() {}
	/** VEffect.visualEffect */
	void vEffectVisualEffect(int a0, int a1, int a2) {}
	/** VEffect.visualEffect */
	void vEffectVisualEffect(int a0, int a1, int a2, boolean a3) {}
    void pixelTransition(CardVisualEffect stage,boolean finish) {}
	/** VEffect.holdPlain */
	void vEffectHoldPlain(int a0) {}
	/** Sandbox.allowOther */
	boolean sandboxAllowOther(java.lang.String a0, java.lang.String a1, java.lang.String a2) { return true; }
	/** Sandbox.scriptRequester */
	java.lang.String sandboxScriptRequester() { return ""; }
	/** PictureTranslation.shown */
	java.awt.image.BufferedImage pictureTranslationShown(OStack a0, java.awt.image.BufferedImage a1) { return a1; }
	/** PictureTranslation.shown */
	java.awt.image.BufferedImage pictureTranslationShown(OCardBase a0, java.awt.image.BufferedImage a1) { return a1; }
	/** PictureTranslation.enabledFor */
	boolean pictureTranslationEnabledFor(java.io.File a0) { return false; }
	/** AppPaths.stateDirectory */
	java.io.File appPathsStateDirectory() { return playerFolder("state"); }
	/** AppPaths.distributionDirectory */
	java.io.File appPathsDistributionDirectory() { return new java.io.File("/HyperZebra"); }
	/** QuickTimeService.systemFolder */
	java.io.File quickTimeServiceSystemFolder() { return null; }
	/** OsaScript.cantUnderstand */
	java.lang.String osaScriptCantUnderstand(java.lang.String a0, OObject a1) { return International.t("Cannot interpret {0}", a0); } // (null: the browser's script error had no text)
	/** TQTMovie.available */
	boolean tQTMovieAvailable() { return false; }
	/** TQTMovie.setCurrentTime */
	void tQTMovieSetCurrentTime(java.lang.String a0, long a1) {}
	/** TQTMovie.rate */
	int tQTMovieRate(java.lang.String a0) { return 0; }
	/** TQTMovie.property */
	java.lang.String tQTMovieProperty(java.lang.String a0, java.lang.String a1) { return null; }
	/** TQTMovie.scriptWindows */
	java.util.ArrayList<OWindow> tQTMovieScriptWindows() { return new java.util.ArrayList<OWindow>(); }
	/** TQTMovie.findScriptWindow */
	OWindow tQTMovieFindScriptWindow(java.lang.String a0) { return null; }
	/** TQTMovie.setVolume */
	void tQTMovieSetVolume(java.lang.String a0, int a1) {}
	/** TQTMovie.dispose */
	void tQTMovieDispose(java.lang.String a0) {}
	/** GMenuBrowse.stackChooserDirectory */
	java.io.File gMenuBrowseStackChooserDirectory(java.io.File a0) { if (a0 == null) return null; java.io.File f = a0.getAbsoluteFile(), d = f.getParentFile(); if (d == null) return null; if (d.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") || f.getName().equalsIgnoreCase("_stack.xml") || f.getName().equalsIgnoreCase("toc.xml")) d = d.getParentFile(); return d; }
	/** GMenuBrowse.createNewStack */
	boolean gMenuBrowseCreateNewStack(java.io.File a0, int a1, int a2, OBackground a3) { return false; }
	/** GMenuBrowse.removeCardDataForBgPart */
	void gMenuBrowseRemoveCardDataForBgPart(OObject a0) { OBackground.removeCardData(a0); }
	/** GMenuBrowse.selectedPart */
	OObject gMenuBrowseSelectedPart() { return null; }
	/** An edit of the card or background made by a script command as one step of the authoring Undo (the desktop's AuthoringUndo;
	 *  the player has no Undo of edits) */
	interface AuthoringEdit<T> { T run() throws xTalkException; }
	<T> T authoringEdit(AuthoringEdit<T> edit) throws xTalkException { return edit.run(); }
	/** FinderInfo68k.markNewTextFile */
	void finderInfo68kMarkNewTextFile(java.io.File a0) {}
	/** CardWindow68k.partCopied */
	void cardWindow68kPartCopied(int a0, int a1, int a2, int a3) {}
	/** CardWindow68k.partMoved */
	void cardWindow68kPartMoved(OObject a0, int a1, int a2, int a3, int a4) {}
	/** CardWindow68k.holdScreen */
	void cardWindow68kHoldScreen() {}
	/** CardWindow68k.releaseScreen */
	void cardWindow68kReleaseScreen() {}
	/** PaintTool.setPowerKeys */
	void paintToolSetPowerKeys(boolean a0) {}
	/** LauncherStore.identity */
	java.lang.String launcherStoreIdentity(java.io.File a0) { if (a0 == null) return null; java.io.File f = a0; if (f.getName().equals("_stack.xml") || f.getName().equals("toc.xml")) { java.io.File p = f.getParentFile(); if (p != null) f = p; } return f.getAbsolutePath(); }
	/** Toolbox68k.programClockSeconds */
	long toolbox68kProgramClockSeconds() { return 0; }
	/** StackProtection.passwordBytes */
	byte[] stackProtectionPasswordBytes(java.lang.String a0, StackTextEncoding a1) { String s = a0 == null ? "" : Platform.get().normalize(a0, UnicodeNorm.Form.NFD); StringBuilder b = new StringBuilder(); for (int i = 0; i < s.length(); i++) if (UnicodeNorm.combiningClass(s.charAt(i)) == 0) b.append(s.charAt(i)); s = Platform.get().normalize(b.toString().toLowerCase(java.util.Locale.ROOT), UnicodeNorm.Form.NFC); return (a1 == null ? StackTextEncoding.ROMAN : a1).encodeReplacing(s); }
	/** StackProtection.hash */
	int stackProtectionHash(byte[] a0) { long x = 0; int c0 = a0.length > 0 ? a0[0] & 0xFF : 0; long s = c0 + a0.length; if (s > 0xFF) s &= 0xFF; else if (c0 > 0x80) s |= 0xFFFFFF00L; for (byte b : a0) for (int bit = 7; bit >= 0; bit--) { long h = (s & 0xFFFFFFFFL) * 0x41A7L; h += h >>> 31; s = h & 0x7FFFFFFFL; if (((b >> bit) & 1) != 0) x += s; } if ((int) x == 0) return 0x42696C6C; return (int) x; }
	/** StackProtection.effectiveUserLevel */
	int stackProtectionEffectiveUserLevel() { int level = HZ.userLevel; OStack st = HZ.stack(); if (st != null && st.userLevel >= 1 && st.userLevel <= 5) level = Math.min(level, st.userLevel); return Math.max(1, Math.min(5, level)); }
	/** GStackWindow.isShown */
	boolean gStackWindowIsShown(java.lang.String a0) { return false; }
	/** GStackWindow.setShown */
	void gStackWindowSetShown(java.lang.String a0, boolean a1) {}
	/** GButton.onCurrentCard */
	boolean gButtonOnCurrentCard(OObject a0) {
		if (a0 instanceof ONode3D n) a0 = n.scene(); // a 3D node: where its scene part or 3D space is (mouseWithin reaches nodes too)
		if (a0 instanceof OSprite sp && !SpriteLayer.alive(sp)) return false; // (a sprite deleted meanwhile gets no mouseLeave)
		OStack s = HZ.stack(); if (a0 == null || a0.parent == null || s == null || s.curCard == null) return false; return a0.parent == s.curCard || a0.parent instanceof OBackground && ((OBackground) a0.parent).viewCard == s.curCard; }
	/** GUI.noteKeyPoll */
	void gUINoteKeyPoll() {}
	/** StackStrikeFont.font: the stack's own bitmap font when the host has no family of that name (none here: shapes' text in the player is the host's) */
	java.awt.Font stackStrikeFont(String name, int style, double size) { return null; }
	/** StackStrikeFont.forget */
	void stackStrikeFontForget(Rsrc a0) {}
	/** TabletInput.latest */
	float tabletInputLatest() { return 0; }
	/** TabletInput.latestTilt */
	float[] tabletInputLatestTilt() { return null; }
	/** TabletInput.start */
	void tabletInputStart() {}
	/** MacAppHost.screenBounds */
	java.awt.Rectangle macAppHostScreenBounds() { return new java.awt.Rectangle(0, 0, 640, 480); }
	/** MacAppHost.screenBounds */
	java.awt.Rectangle macAppHostScreenBounds(boolean a0) { return new java.awt.Rectangle(0, 0, 640, 480); }
	/** MacAppHost.cursorFromData */
	java.awt.Cursor macAppHostCursorFromData(byte[] a0) { return java.awt.Cursor.getDefaultCursor(); }
	/** MacAppHost.colorCursor */
	java.awt.Cursor macAppHostColorCursor(int[] a0, byte[] a1) { return java.awt.Cursor.getDefaultCursor(); }
	/** GLauncher.showLauncher */
	void gLauncherShowLauncher(boolean a0) {}
	/** XMLwrite.writeOnce */
	void xMLwriteWriteOnce(OStack a0) {}
	/** StackFileIcon.familyOfClassic */
	byte[] stackFileIconFamilyOfClassic(java.util.Map<java.lang.Integer, byte[]> a0) { return null; }
	/** WorkingCopies.copyFile */
	void workingCopiesCopyFile(java.io.File a0, java.io.File a1) throws java.io.IOException { try (java.io.InputStream in = new java.io.FileInputStream(a0); java.io.OutputStream out = new java.io.FileOutputStream(a1)) { in.transferTo(out); } }
	/** TempFiles.createFile */
	java.io.File tempFilesCreateFile(java.lang.String a0, java.lang.String a1) throws java.io.IOException { java.io.File d = playerFolder("tmp"); d.mkdirs(); java.io.File f; int i = 0; do f = new java.io.File(d, a0 + (++i) + (a1 == null ? ".tmp" : a1)); while (f.exists()); f.createNewFile(); return f; }
	/** StackBundle.hasHzbExtension */
	boolean stackBundleHasHzbExtension(java.io.File a0) { return a0 != null && a0.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") && a0.getName().length() > 4; }
	/** AppPaths.bootVolumeDirectory */
	java.io.File appPathsBootVolumeDirectory() { return playerFolder("Boot Volume"); }
	/** A folder of the browser player's own in the page's files, "/HyperZebra/…" (-Dhz.player.folder: elsewhere for the player
	 *  on the JVM, where nothing can be made at the host's root) */
	static java.io.File playerFolder(String name) {
		String own = System.getProperty("hz.player.folder");
		return new java.io.File(own == null || own.isEmpty() ? "/HyperZebra" : own, name);
	}
	/** AppPaths.moveResourceToTrash */
	java.io.File appPathsMoveResourceToTrash(java.io.File a0) throws java.io.IOException { a0.delete(); return null; }
	/** ExternalMenusUI.hyperCardMenusForExternals */
	java.util.List<ExternalMenu68k> externalMenusUIHyperCardMenusForExternals() { return new java.util.ArrayList<ExternalMenu68k>(); }
	/** ExternalMenusUI.externalChangedHyperCardMenu */
	void externalMenusUIExternalChangedHyperCardMenu(java.lang.Object a0, int a1, java.lang.Boolean a2, java.lang.Boolean a3, java.lang.String a4) {}
	/** ExternalMenusUI.externalChangedHyperCardItem */
	java.lang.Object externalMenusUIExternalChangedHyperCardItem(java.lang.Object a0, java.lang.Object a1, java.lang.Boolean a2, java.lang.String a3, java.lang.String a4, java.lang.Character a5, java.lang.Integer a6) { return null; }
	/** ExternalMenusUI.externalHierarchicalHyperCardItem */
	void externalMenusUIExternalHierarchicalHyperCardItem(java.lang.Object a0, java.lang.Object a1, MenuModel68k a2) {}
	/** ExternalMenusUI.externalRemovedHyperCardMenu */
	void externalMenusUIExternalRemovedHyperCardMenu(java.lang.Object a0) {}
	/** ExternalMenusUI.externalRestoredHyperCardMenu */
	void externalMenusUIExternalRestoredHyperCardMenu(java.lang.Object a0, java.lang.Object a1) {}
	/** ExternalMenusUI.externalArrangedHyperCardMenu */
	java.util.List<java.lang.Object> externalMenusUIExternalArrangedHyperCardMenu(java.lang.Object a0, java.util.List<java.lang.Object> a1, boolean[] a2, boolean[] a3) { return new java.util.ArrayList<Object>(a1); }
	/** ExternalMenusUI.externalArrangedHyperCardMenu */
	java.util.List<java.lang.Object> externalMenusUIExternalArrangedHyperCardMenu(java.lang.Object a0, java.util.List<java.lang.Object> a1, boolean[] a2, boolean[] a3, java.util.Collection<java.lang.Object> a4) { return new java.util.ArrayList<Object>(a1); }
	/** ExternalMenusUI.syncExternalMenus */
	void externalMenusUISyncExternalMenus(java.lang.Object a0, java.util.List<MenuModel68k> a1) {}
	// ---- end of facades ----
	// ---- moved methods (generated) ----
	/** OButton.buildOButton */
	void buildOButton(OButton obtn) {}
	/** OField.buildOField */
	void buildOField(OField ofld) {}
	/** OCard.buildOCard */
	OCard buildOCard(OCard cd) { cd.picture = new OPicture(cd); return cd; }
	/** OBackground.buildOBackground */
	OBackground buildOBackground(OBackground bg) { bg.picture = new OPicture(bg); return bg; }
	/** TTalk.setMenuBarVisible */
	void setMenuBarVisible(boolean visible) {}
	/** TTalk.setTitleBarVisible */
	void setTitleBarVisible(boolean visible) {}
	/** TUtil.getCardOriginOnScreen */
	java.awt.Point getCardOriginOnScreen() { return new java.awt.Point(0, 0); }
	/** TUtil.cardWindowRect */
	java.awt.Rectangle cardWindowRect() { OStack s = HZ.stack(); return new java.awt.Rectangle(0, 0, s == null ? 512 : s.width, s == null ? 342 : s.height); }
	/** TUtil.setCardWindowRect */
	void setCardWindowRect(java.awt.Rectangle r) {}
	/** TUtil.windowEntries */
	java.util.List<Object[]> windowEntries() { return new java.util.ArrayList<Object[]>(); }
	/** TTalk.scrollSelectionIntoView */
	void scrollSelectionIntoView(OField fld, int offset) {}
	/** TTalk.choosePopupItem */
	boolean choosePopupItem(OButton b) { return false; }
	/** TTalk.authToolDrag */
	boolean authToolDrag(TTalk self, int sx, int sy, int ex, int ey, int[] modKeys, MemoryData memData) throws xTalkException { return false; }
	/** TTalk.askWhereIsStack */
	String askWhereIsStack(TTalk self, String ref) { return null; }
	/** OStack.launch68kApplication */
	boolean launch68kApplication(String path) { return false; }
	/** TTalk.openApplication */
	String openApplication(TTalk self, String app, String document) { return "Couldn't open application."; }
	/** TTalk.commandKeyShortcut */
	void commandKeyShortcut(String ch) {}
	/** TTalk.commandKeyLeftThePath: a Command key of HyperCard's that no menu item holds, from the keyboard */
	void commandKeyLeftThePath(String ch) {}
	/** TUtil.CallSystemFunction3: branches */
	boolean toolFunction(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (0 == message.compareTo("tool")) { String t = HeadlessProps.get("tool"); result.theResult = t == null ? "browse tool" : t; return true; } return false; }
	/** TUtil.CallSystemFunction3: branches */
	boolean selectionFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException {
		if (message.equals("selectedloc")) { result.theResult = ""; return true; }
		if (!message.equals("selectedline") && !message.equals("selectedfield")) return false;
		// the selectedLine and selectedField of a field's selection (FieldsUI.selectionFunctions on the desktop): the line it starts
		// on, the field, also for an insertion point that select put there. Needs no drawing, so hz run / hz mcp give it too.
		result.theResult = "";
		OField field = TUtil.selectionField();
		if (field == null) return true;
		int start = field.view().getSelectionStart(), end = field.view().getSelectionEnd();
		if (end <= start && field != HZ.clickField) return true;
		if (message.equals("selectedfield")) { result.theResult = TUtil.fieldNumberRef(field); return true; }
		String text = field.getText() == null ? "" : field.getText();
		int line = 1;
		for (int i = 0; i < text.length() && i < start; i++) if (text.charAt(i) == '\n') line++;
		result.theResult = "line " + line + " of " + TUtil.fieldNumberRef(field);
		return true;
	}
	/** TUtil.CallSystemFunction3: branches */
	boolean programsFunction(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (0 == message.compareTo("programs")) { result.theResult = HZ.AppName; return true; } return false; }
	/** TUtil.CallSystemFunction3: branches */
	boolean settingsFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; result.ret = 0; return true; }
	/** TUtil.CallSystemFunction3: branches */
	boolean paintFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; result.ret = 0; return true; }
	/** TUtil.setHyperCardProperty: branches */
	boolean textSettingsSetters(String inProperty, String value, String prpty) throws xTalkException { if (!java.util.Arrays.asList("scripttextfont", "scripttextsize", "textfont", "textstyle", "textsize").contains(prpty)) return false; HeadlessProps.set(prpty, value); return true; }
	/** TUtil.setHyperCardProperty: branches */
	boolean cursorSetters(String inProperty, String value, String prpty) throws xTalkException { if (!java.util.Arrays.asList("powerkeys", "cursor").contains(prpty)) return false; HeadlessProps.set(prpty, value); return true; }
	/** TUtil.setHyperCardProperty: branches */
	boolean paintSetters(String inProperty, String value, String prpty) throws xTalkException { if (prpty.equals("screenfilter") || prpty.equals("screenoverlay")) { CardScreen.set(prpty, value); return true; } if (!java.util.Arrays.asList("editbkgnd", "filled", "centered", "multiple", "multispace", "polysides", "gradient", "gradientangle", "filltexture", "filltolerance", "brushsize", "brushhardness", "smudgestrength", "stampsource", "brushopacity", "brushspacing", "brushpressure", "penpressure", "brushstabilization", "brushstabilizer", "zoom", "zoomorigin", "grid", "gridsize", "paintlayer", "layername", "layeropacity", "layerblend", "layervisible", "layeralphalock", "layerclip", "symmetry", "symmetryaxes", "symmetrycenter", "linesize", "pattern", "brushpattern", "penpattern", "fillpattern", "brushcolor", "pencolor", "brushbackcolor", "penbackcolor", "messagewatcher", "variablewatcher", "brush").contains(prpty)) return false; HeadlessProps.set(prpty, value); return true; }
	/** TUtil.SetProperty2: branches */
	boolean windowSetLeft(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd, int v) throws xTalkException { return java.util.Arrays.asList("window", "tool window", "msg", "pattern window").contains(obj.objectType); }
	/** TUtil.SetProperty2: branches */
	boolean windowSetTop(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd, int v) throws xTalkException { return java.util.Arrays.asList("window", "tool window", "msg", "pattern window").contains(obj.objectType); }
	/** TUtil.SetProperty2: branches */
	boolean windowSetTopLeft(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd, int v1, int v2) throws xTalkException { return java.util.Arrays.asList("window", "tool window", "pattern window", "msg").contains(obj.objectType); }
	/** TUtil.SetProperty2: branches */
	boolean windowSetLoc(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd, int v1, int v2) throws xTalkException { return java.util.Arrays.asList("window", "msg", "tool window", "pattern window").contains(obj.objectType); }
	/** TUtil.SetProperty2: branches */
	boolean windowSetRect(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd, int v1, int v2, int v3, int v4) throws xTalkException { return java.util.Arrays.asList("window").contains(obj.objectType); }
	/** TUtil.SetProperty2: branches */
	boolean windowSetZoomed(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd) throws xTalkException { return java.util.Arrays.asList("window").contains(obj.objectType); }
	/** TTalk.CommandExec8: branches */
	boolean clickAndDrag(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException { return HeadlessPointer.clickAndDrag(self, stringList, typeAry, object, target, memData, result, str); }
	/** TTalk.CommandExec4: block */
	Result answerProgram(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, int next) throws xTalkException { TTalk.setVariable(memData, "it", ""); result.theResult = "Cancel"; return result; }
	/** TTalk.CommandExec4: block */
	Result answerFolder(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, int next) throws xTalkException { TTalk.setVariable(memData, "it", ""); result.theResult = "Cancel"; return result; }
	/** TTalk.CommandExec4: branches */
	boolean answerFile(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, int next) throws xTalkException { if (!stringList.get(next).equals("file")) return false; TTalk.setVariable(memData, "it", ""); result.theResult = "Cancel"; return true; }
	/** TTalk.CommandExec3: lines */
	void endPaintBeforeHome(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	/** go home with no Home stack at all closes the current stack (the desktop: its launcher shows); the web player stays. */
	boolean closesStackWithoutHome() { return false; }
	void emptyCardWindow(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void endPaintBeforeGo(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void freezeForCardChange(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void dropLeftCardPicture(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OCard cd) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void dropSelectedRange(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void cardRedrawn(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void playVisualEffects(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec3: lines */
	void restartToolAfterGo(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec6: branches */
	boolean editorsAndPictures(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {
		if (str.equals("export")) return exportToVariable(stringList, typeAry, memData, result);
		return java.util.Arrays.asList("edit", "feather", "grow", "shrink", "import").contains(str);
	}
	/** A canvas of that size to draw a card on (export card to a variable), or null where there is none */
	Gfx exportCanvas(int width, int height) { return null; }
	/**
	 * export paint|card|screen to <variable> without the desktop's windows (the browser player, hz): the card drawn by
	 * CardRenderer (screen: with the Picture windows and the screen's effects; paint: the card's or, editing the background,
	 * the background's picture), PNG data into the variable. export … to file sets the result (there are no files to write).
	 */
	private boolean exportToVariable(java.util.ArrayList<String> words, TTalk.wordType[] types, MemoryData memData, Result result) throws xTalkException {
		int n = words.size();
		String what = n > 1 && types[1] != TTalk.wordType.STRING ? words.get(1).toLowerCase(java.util.Locale.ROOT) : "";
		if (!what.equals("paint") && !what.equals("card") && !what.equals("screen")) throw new xTalkException("Cannot understand export");
		if (n < 4 || types[2] == TTalk.wordType.STRING || !words.get(2).equalsIgnoreCase("to")) throw new xTalkException("export paint requires to file");
		if (types[3] != TTalk.wordType.STRING && words.get(3).equalsIgnoreCase("file")) {
			result.theResult = "Files cannot be written here";
			return true;
		}
		if (n != 4 || types[3] == TTalk.wordType.STRING) throw new xTalkException("export paint requires to file");
		OStack st = HZ.stack();
		if (st == null || st.curCard == null) throw new xTalkException("No image to export");
		int w = Math.max(1, st.width), h = Math.max(1, st.height);
		HzImage img;
		if (what.equals("paint")) {
			HzImage pict = HzImages.picture(HZ.editBackground ? st.curCard.bg : st.curCard);
			img = pict != null ? new HzImage(pict.width, pict.height, pict.argb.clone()) : new HzImage(w, h);
		} else {
			Gfx g = exportCanvas(w, h);
			if (g == null) throw new xTalkException("Images are not available here: {0}", "export " + what);
			if (what.equals("screen")) CardRenderer.screen(g, st); else CardRenderer.draw(g, st, false);
			img = new HzImage(w, h, g.getPixels(0, 0, w, h));
		}
		TTalk.setVariable(memData, words.get(3), TalkBinary.string(HzPng.encode(img)));
		return true;
	}
	/** TTalk.CommandExec13: lines */
	void virusScanOpened(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OStack ostack) throws xTalkException {}
	/** TTalk.CommandExec13: lines */
	void writeStackOnce(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OStack ostack) throws xTalkException {}
	/** TTalk.CommandExec13: lines */
	void stopSpeech(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec13: lines */
	void traceMode(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec13: lines */
	void aboutDialog(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** TTalk.CommandExec13: lines */
	void beepOnce(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {}
	/** dial's touch-tones (DialTones): mono samples played once at a gain of 0 to 1; false where nothing is heard */
	boolean playTones(short[] samples, double rate, double gain) { return false; }
	/** TTalk.CommandExec13: lines */
	void flashScreen(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, int cnt) throws xTalkException {}
	/** TUtil.CallSystemFunction2: branches */
	/** the voices, the speech (only these: the input and screen functions come later in TUtil, where a host answers them) */
	boolean speechFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (!message.equals("voices") && !message.equals("speech")) return false; String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; return true; }
	/** TUtil.CallSystemFunction2: branches */
	/** the mouse, the clicks and the modifier keys (only these, as PointerUI.inputFunctions: the sound comes later in TUtil) */
	static final java.util.Set<String> INPUT_FUNCTIONS = java.util.Set.of("mouse", "mouseclick", "mouseh", "mousev", "mouseloc", "clickh", "clickv",
		"clickloc", "clickline", "clickchunk", "clicktext", "commandkey", "cmdkey", "optionkey", "shiftkey", "controlkey");
	boolean inputFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (!INPUT_FUNCTIONS.contains(message)) return false; String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; return true; }
	/** TUtil.CallSystemFunction2: branches */
	/** the clipboard, fontExists, the screenRect (only these, as WindowUI.screenFunctions) */
	boolean screenFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (!message.equals("clipboard") && !message.equals("fontexists") && !message.equals("screenrect")) return false; String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; return true; }
	/** TUtil.CallSystemFunction2: branches */
	boolean soundFunction(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; return true; }
	/** TUtil.CallSystemFunction2: branches */
	/** the stacks: the card window's, then the ones left open in windows of their own (go … in a new window; the core keeps
	 *  them, TTalk.windowStacks) front to back, each line with its return (WindowUI.stacksFunctions on the desktop). The player
	 *  listed only the card window's: Window Tools' "Open stacks" stayed empty */
	static String openStackPaths() {
		StringBuilder b = new StringBuilder();
		if (HZ.stack() != null && HZ.stack().path != null) b.append(HZ.stack().stackPathName()).append('\n');
		for (String other : TTalk.windowStackPaths()) b.append(Platform.get().normalize(TTalk.macStackPath(other), UnicodeNorm.Form.NFC)).append('\n');
		return b.toString();
	}
	boolean stacksFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if (0 == message.compareTo("stacks")) { result.theResult = openStackPaths(); return true; } if (0 == message.compareTo("suspended")) { result.theResult = "false"; return true; } return false; }
	/** TUtil.setPropertyNow: guard */
	boolean cardWindowProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return false; }
	/** TUtil.setPropertyNow: guard */
	boolean msgFontProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return obj instanceof OMsg && (prpty.equals("textsize") || prpty.equals("textfont") || prpty.equals("textstyle")); }
	/** TUtil.setPropertyNow: guard */
	boolean msgPlaceProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return false; }
	/** TUtil.setPropertyNow: guard */
	boolean pictureWindowGlobalProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return false; }
	/** TUtil.setPropertyNow: guard */
	boolean paletteWindowProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return false; }
	/** TUtil.setPropertyNow: guard */
	boolean movieWindowProperty(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return false; }
	/** TUtil.setPropertyNow: branches */
	boolean windowsSetVisible(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return java.util.Arrays.asList("msg", "tool window", "pattern window").contains(obj.objectType); }
	/** TUtil.setPropertyNow: branches */
	boolean windowSetVisible(OObject obj, String inProperty, String value, String prpty) throws xTalkException { return 0 == obj.objectType.compareTo("window"); }
	/** OCard.reloadCurrentCard: lines */
	void reattachCardViews() {}
	/** TTalk.CommandExec10: branches */
	boolean appleEventCommands(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException { if (str != "request" && str != "reply") return false; result.theResult = ""; return true; }
	/** TTalk.CommandExec10: branches */
	boolean saveCommand(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException { return str == "save"; }
	/** TTalk.CommandExec10: branches */
	boolean chooseCommand(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException { if (str != "choose") return false; StringBuilder b = new StringBuilder(); for (int i = 1; i < stringList.size(); i++) { if (b.length() > 0) b.append(' '); b.append(stringList.get(i)); } HeadlessProps.set("tool", b.toString().toLowerCase(java.util.Locale.ROOT)); return true; }
	// ---- printing (PrintCommands, the 68K Print Manager): a job's pages, given one at a time, then the job
	/** A page with the card as it is shown now (rect: that part of it, card coordinates; null: all of it); false: there was
	 *  nothing to draw */
	boolean printCardPage(java.awt.Rectangle rect) { return true; }
	/** A text (as many pages as it takes): style as java.awt.Font's, align 0 left, 1 center, 2 right, margins left, top, right,
	 *  bottom; sizes in points */
	void printTextPage(String text, String font, int style, int size, int lineHeight, int align, int[] margins) {}
	/** A page drawn elsewhere, so many points wide and high on the paper */
	void printPicturePage(HzImage page, double width, double height) {}
	/** The pages given since the last job go to the printer as one job ("", "Cancel", or why they did not) */
	String printPages(boolean withDialog) { return ""; }
	/** The pages given are forgotten (open printing: a new job) */
	void printNothing() {}
	/** TUtil.getPictureWindowProperty */
	String getPictureWindowProperty(Object gpw, String prpty) { return null; }
	/** TTalk.resetIdleCursor: lines */
	void browseCursorNow() {}
	/** TUtil.CallSystemFunction4: branches */
	boolean paintLayerFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; result.ret = 0; return true; }
	/** TUtil.CallSystemFunction4: branches */
	boolean watcherFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; result.ret = 0; return true; }
	/** TUtil.CallSystemFunction4: branches */
	boolean paintTextFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { String v = HeadlessProps.get(message); if (v == null) return false; result.theResult = v; result.ret = 0; return true; }
	/** TTalk.runAppleScript */
	String runAppleScript(String code) { return "AppleScript is not available"; }
	/** OStack.revealInFileManager */
	boolean revealInFileManager(java.io.File item) { return false; }
	/** TUtil.partChangedOnScreen */
	void partChangedOnScreen(OObject part, java.awt.Rectangle before) {}
	/** TUtil.showOrHidePart: a part of the card is shown or hidden (the player charges its redraw to a speed limit, StackSpeed) */
	void partShownOrHidden(OObject part) {}
	/** TTalk.editSelectedText */
	boolean editSelectedText(String cmd) { return false; }
	/** the open field has text selected (the Edit menu's Cut / Copy / Delete are on) */
	boolean hasSelectedText() { return false; }
	/** Paste has text to put in the open field */
	boolean canPasteText() { return false; }
	/** Go > Find…: the message box with find "" (GMsg.showFind) */
	void showFind() {}
	/** OField.showFoundBox */
	void showFoundBox(OField self, int start, int end) {}
	/** OField.clearFoundBox */
	void clearFoundBox() {}
	/** OButton.setBgColor: lines */
	void setBgColorView849(OButton self, java.awt.Color col) {}
	/** OButton.setColor: lines */
	void setColorView842(OButton self, java.awt.Color col) {}
	/** OButton.setName: lines */
	void setNameView176(OButton self, String in) {}
	/** OButton.setName: lines */
	void setNameView173(OButton self, String in) {}
	/** OButton.setName: lines */
	void setNameView170(OButton self, String in) {}
	/** OButton.setName: lines */
	void setNameView167(OButton self, String in) {}
	/** OField.setBgColor: lines */
	void setBgColorView896(OField self, java.awt.Color col) {}
	/** OField.setColor: lines */
	void setColorView887(OField self, java.awt.Color col) {}
	/** OField.setScroll: lines */
	void setScrollView455(OField self, int in) {}
	/** OCardBase.removeData: lines */
	void removeDataView605(OCardBase self) {}
	/** OButton.setAutoHilite: lines */
	void setAutoHiliteView760(OButton self, boolean in) {}
	/** OButton.setHilite: lines */
	void setHiliteView592(OButton self, boolean in) {}
	/** OButton.setEnabled: lines */
	void setEnabledView562(OButton self, boolean in) {}
	/** TTalk.returnToIdle: lines */
	void gcAtIdle() {}
	/** TTalk.returnToIdle: lines */
	void unlockScreenAtIdle() { HZ.lockedScreen = false; }
	/** TTalk.returnToIdle: lines */
	void pointerAtIdle() {}
	/** OStack.openStackFileInThread */
	boolean openStackFileInThread(OStack self, String inpath, boolean isUsingOnly) { return HeadlessStacks.openForScripts(self, inpath, isUsingOnly); }
	/** OStack.buildStackFile: lines */
	void openStackWindow(OStack self, boolean isUsingOnly) { HeadlessStacks.opened(self); }
	/** OStack.makeRecentThumbnail */
	java.awt.image.BufferedImage makeRecentThumbnail(OCard card) { return null; }
	/** OStack.setNewBounds */
	void setNewBounds(OStack self) {}
	/** new OStack(pc): the desktop takes pc as the stack's card window (OStack.pcard, a PCARDFrame) and makes its listeners */
	void stackViews(OStack self, Object pc) {}
	/** OStack.clean: lines */
	void externalsAtStackClose(OStack self) { CardScreen.stackClosing(self); }
	/** OStack.clean: lines */
	void editorsAtStackClose(OStack self) {}
	/** OStack.setRect: lines */
	void cardWindowToCardSize(OStack self, int v1, int v2, int v3, int v4) {}
	/** OStack.setTopLeft: lines */
	void cardWindowToTopLeft(OStack self, int h, int v) {}
	/** OStack.setScroll: lines */
	void cardWindowScrolled(OStack self, int x, int y) {}
	/** OStack.setName: lines */
	void cardWindowTitled(OStack self, String in) {}
	/** OStack.setResizeable: lines */
	void cardWindowResizable(OStack self, Boolean in) {}
	/** TTalk.goToStack2: the stack gone to closes where it runs beside this one (the desktop's StackSpaces); an error when it does not */
	void claimStack(String path) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void endPaintBeforeStack(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void leaveStackWindow(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target, String leftKey, OStack saveStack) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void virusScanStack(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target, boolean res) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void discardStackWindows(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target, String leftKey, TTalk.WindowStack resumed, String targetKey) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void restoreStackWindow(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target, String targetKey, TTalk.WindowStack resumed) throws xTalkException {}
	/** TTalk.goToStack2: lines */
	void placeStackWindow(TTalk self, String stackPath, String cardSpec, MemoryData memData, OObject object, OObject target, String targetKey, TTalk.WindowStack resumed, String leftKey) throws xTalkException {}
	/** OButton.setIcon: lines */
	void iconOnView(OButton self, int in, boolean noupdate) {}
	/** OButton.setIconURI: lines */
	void iconURIOnView(OButton self, java.net.URI in, boolean noupdate) {}
	/** OButton.systemIcon */
	java.awt.image.BufferedImage systemIcon(int id) { return null; }
	/** TUtil.getPatternProperty */
	String getPatternProperty(OPattern op, String prpty) throws xTalkException { throw new xTalkException("No such pattern"); }
	/** TUtil.setPatternProperty */
	void setPatternProperty(OPattern op, String prpty, String value) throws xTalkException { throw new xTalkException("No such pattern"); }
	/** TalkBinary.imageToArray */
	String imageToArray(String data) throws xTalkException { throw new xTalkException("Images are not available here: {0}", "imageToArray"); }
	/** TalkBinary.arrayToImage */
	String arrayToImage(String array, String format) throws xTalkException { throw new xTalkException("Images are not available here: {0}", "arrayToImage"); }
	/** TUtil.loadPictureFile */
	java.awt.image.BufferedImage loadPictureFile(String path) { return null; }
	/** Rsrc.loadImage */
	java.awt.image.BufferedImage loadImage(String path, String type) { return null; }
	/** OShape.hits */
	boolean hits(OShape self, double x,double y) {
		if(self.rotation%360!=0){
			java.awt.geom.Point2D p=new java.awt.geom.Point2D.Double(x,y);
			try{self.rotationTransform().inverseTransform(p,p);}catch(java.awt.geom.NoninvertibleTransformException e){return false;}
			x=p.getX();y=p.getY();
		}
		// a card's 3D space takes a point only where a node is (the card gets the rest: Scene3DWorld)
		// (and over the rects of the parts put in it: their views lie there, behind the background's picture, and must not take clicks)
		if(Scene3DWorld.is(self))return self.parent instanceof OCardBase cb3&&cb3.stack!=null&&(Scene3DWorld.targetAt(cb3.stack.curCard,(int)Math.floor(x),(int)Math.floor(y))!=null
			||Scene3DWorld.boardRectAt(cb3.stack.curCard,(int)Math.floor(x),(int)Math.floor(y)));
		if(self.kind.equals("text")||self.scene3d!=null)return x>=0&&y>=0&&x<self.width&&y<self.height;
		java.awt.Shape shape=self.geometry();
		boolean filled=self.fillColor!=null||self.texturePng!=null||self.gradientStart!=null&&self.gradientEnd!=null;
		float line=self.strokeColor!=null&&self.strokeWidth>0?self.strokeWidth:0;
		for(OShape.Outline o:self.outlines)if(o.color!=null&&o.width>0)line=Math.max(line,o.width*2);
		float width=Math.max(6,line);
		//nowhere near it (the pointer over a card of many shapes: Swing asks each one as the cursor is updated)
		java.awt.geom.Rectangle2D b=shape.getBounds2D();double reach=line>0?width/2+1:0;
		if(x<b.getMinX()-reach||y<b.getMinY()-reach||x>b.getMaxX()+reach||y>b.getMaxY()+reach)return false;
		if(filled&&shape.contains(x,y))return true;
		if(line<=0)return false;
		//the stroked outline is kept while the geometry is the same object (a path's parse) or the same rectangle-like size
		Object key=shape instanceof java.awt.geom.RectangularShape r?self.kind+"/"+r.getWidth()+"/"+r.getHeight()+"/"+self.roundRadius:shape;
		if(self.hitStroke==null||self.hitKey!=key&&!key.equals(self.hitKey)||self.hitWidth!=width){
			self.hitStroke=new java.awt.BasicStroke(width,java.awt.BasicStroke.CAP_ROUND,java.awt.BasicStroke.JOIN_ROUND).createStrokedShape(shape);
			self.hitKey=key;self.hitWidth=width;
		}
		return self.hitStroke.contains(x,y);
	}
	/** OShape.convertTextToBezier */
	void convertTextToBezier(OShape self) {}
	/** OShape.fitText */
	void fitText(OShape self) {
		if(!self.kind.equals("text"))return;
		java.awt.geom.Rectangle2D b=shapeTextBounds(self);
		if(b!=null&&b.isEmpty())return; // (no ink: the size stays, as ShapesUI.fitText)
		java.awt.Dimension d=shapeTextSize(self,b); self.setSize(d.width,d.height);
	}
	/** OShape.build */
	void build(OShape self) {}
	/** A temporary shape (OShape.temporary: the Box2D extension's spawned parts) joined or left the card: its view (the model's
	 *  lists are already changed). The desktop does it on the event thread later; the player draws from the model. */
	void temporaryShapeView(OShape shape, boolean added) {}
	/** An animated picture's bytes (GIF) as FrameAnimation's (HZA1): the desktop converts a GIF; here only HZA1 is read */
	byte[] animatedPicture(byte[] bytes) throws java.io.IOException {
		if (bytes != null && bytes.length >= 4 && (bytes[0] & 255) == 0x48 && bytes[1] == 0x5A && bytes[2] == 0x41 && bytes[3] == 0x31) return bytes;
		throw new java.io.IOException("Animated GIF pictures are read on the desktop only");
	}
	/** Whether each key of a KStealKeyX-style list is held now ("^al^ar a": "100"…): the Box2D extension's keyboard. The page's
	 *  keys in the player (HzKStealKeyX), the desktop's in TXcmd; none held here. */
	String heldKeys(String keys) { return HzKStealKeyX.answer(keys); }
	/** Whether the mouse button is down now, read without running anything (GameInput takes it at each game tick; the mouse
	 *  function runs the player's loop first) */
	boolean mouseHeldNow() { return PlayerInput.mouseDown(); }
	/** The game controllers now (GamepadHost on the desktop; none here): the buttons held (bit i: button i+1) with the hat's
	 *  directions as bits 32-35 (up, right, down, left), and the axes x, y, z, rx, ry, rz, lt, rt (-1 to 1) */
	long padButtonsNow() { return 0; }
	/** The fingers on the card now: id, h, v each (TouchInput) */
	int[] touchesNow() { return new int[0]; }
	/** The touch controls' state: {version, buttons, stick x, stick y x 10000} (TouchInput) */
	int[] touchControlsNow() { return new int[4]; }
	/** A stack started to use its save data (the page shows its Save panel's button) */
	void saveDataUsed(String saveId) {}
	/** Save data apart from the stack (SaveData, SAVE-INSPECT-SPEC-ja.md §3.2): a slot's JSON, or null when there is none */
	String readSaveSlot(String saveId, String slot) { return SaveData.Files.read(saveId, slot); }
	boolean writeSaveSlot(String saveId, String slot, String json) { return SaveData.Files.write(saveId, slot, json); }
	boolean deleteSaveSlot(String saveId, String slot) { return SaveData.Files.delete(saveId, slot); }
	String[] saveSlotNames(String saveId) { return SaveData.Files.names(saveId); }
	/** The player's own bindings for a stack's actions (INPUT-TOUCH-PWA-SPEC-ja.md §3.5), kept outside the stack: lines, or "" */
	String playerActions(OStack st) { return ""; }
	/** Keeps the player's own bindings for the stack (the desktop: its Individual Stack Settings; the browser: the page's storage) */
	void savePlayerActions(OStack st, String text) {}
	/** The touch controls to show (TouchInput.syncControls) */
	void showTouchControls(int version, String text) {}
	float[] padAxesNow() { return new float[8]; }
	/** Sprites of the card shown changed in this rectangle (card pixels): it is drawn again (SpriteLayer.changed) */
	void spritesChanged(OCard cd, int left, int top, int width, int height) { Host.get().repaintLogicalRect(left, top, width, height); }
	/** The card's parts were built (its part views made): its sprite layer goes among them (the desktop's SpriteView) */
	void spriteLayerBuilt(OCard cd) {}
	/** shake card (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2): the whole card is drawn again at its offset now (CameraShake.offset);
	 *  the player's CardRenderer draws it moved, the desktop moves the card's pane */
	/** A shake started (the player's page shows its "don't shake the screen") */
	void shakeStarted() {}
	/** A field began to reveal its text (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4): the browser's Controls offer "show text at once" */
	void revealStarted() {}
	/** More (or fewer) of a field's characters show (Reveals): the desktop draws it again; the player's frames see it themselves */
	void fieldTextShown(OField f) {}
	void cardShaken(OCard cd) { if (cd.stack != null) Host.get().repaintLogicalRect(0, 0, cd.stack.width, cd.stack.height); }
	/** A part was made on the card shown (create button, create field, create shape, spawn): its view goes in, or the card is
	 *  built again where that cannot be done in place (the desktop; SPRITE-GAMELOOP-SPEC-ja.md §4.4). The player draws the model. */
	void partAdded(OObject part) {}
	/** OShape.num */
	String num(double v) { if (Math.abs(v - HzMath.rint(v)) < 1e-9) return Long.toString(Math.round(v)); return String.format(java.util.Locale.ROOT, "%.4f", v).replaceAll("0+$", ""); }
	/** OShape.setKind: lines */
	void outlineAsPath(OShape self, String value, String k) throws xTalkException {
		if (self.pathData.isEmpty() || self.kind.equals("text")) self.pathData = ShapePath.serialize(k.equals("bezier") ? ShapePath.cubic(self.geometry()) : self.geometry());
	}
	/** OButton.setShowName: lines */
	void setShowNameView529(OButton self, boolean in) {}
	/** OButton.setVisible: lines */
	void setVisibleView371(OButton self, boolean in) {}
	/** OButton.setText: lines */
	void setTextView356(OButton self, String in) {}
	/** OField.setText: lines */
	void setTextView284(OField self, String in) {}
	/** OButton.setTextFont: lines */
	void setTextFontView569(OButton self, String in, javax.swing.JComponent component) {}
	/** OButton.setHilite: lines */
	void setHiliteView402(OButton self, boolean in, OButton sibling) {}
	/** OButton.applyVisible: lines */
	void applyVisibleView375(OButton self, javax.swing.JComponent component) {}
	/** OButton.setRect: lines */
	void setRectView328(OButton self, int v1, int v2, int v3, int v4, int oldLeft, int oldTop, int oldWidth, int oldHeight) {}
	/** OButton.setTopLeft: lines */
	void setTopLeftView286(OButton self, int h, int v, int oldLeft, int oldTop) {}
	/** OField.applyVisible: lines */
	void applyVisibleView376(OField self) {}
	/** OField.applyVisible: lines */
	void applyVisibleView375(OField self) {}
	/** OField.setRect: lines */
	void setRectView213(OField self, int v1, int v2, int v3, int v4, int oldLeft, int oldTop, int oldWidth, int oldHeight) {}
	/** OField.setTopLeft: lines */
	void setTopLeftView181(OField self, int h, int v, int oldLeft, int oldTop) {}
	/** TTalk.stopAllSounds */
	void stopAllSounds() {}
	/** TTalk.showScriptErrorDialog */
	int showScriptErrorDialog(String errorMessage, ErrorHelp.Help help, String statement, int line, OObject object, boolean hasScript, boolean canDebug) { return TTalk.ERROR_CANCEL; }
	/** TTalk.runOnEventThread */
	void runOnEventThread(Runnable r) { r.run(); }
	/** TTalk.expandShortHfsNames */
	java.io.File expandShortHfsNames(java.io.File path) { return null; }
	/** TUtil.windowOrigin */
	java.awt.Point windowOrigin() { return new java.awt.Point(0, 0); }
	/** TUtil.setWatcherWindowProperty */
	boolean setWatcherWindowProperty(OWindow w, String prpty, String value) throws xTalkException { return false; }
	/** TUtil.messageBoxRect */
	java.awt.Rectangle messageBoxRect() { return new java.awt.Rectangle(0, 0, 472, 35); }
	/** TUtil.openPaletteWindow */
	void openPaletteWindow(Rsrc.PlteClass plte, java.awt.image.BufferedImage image, String[] params) {}
	/** TUtil.normalizePaletteImage */
	java.awt.image.BufferedImage normalizePaletteImage(java.awt.image.BufferedImage source, java.awt.Point pictOrigin) { return source; }
	/** OCardBase.restackComponents */
	boolean restackComponents(OCardBase self) { return true; }
	/** OObject.findPaletteWindow */
	OWindow findPaletteWindow(String name) { return null; }
	/** OObject.isPicture */
	boolean isPicture(OWindow self) { return false; }
	/** OObject.Command */
	void Command(OWindow self, String cmdStr) throws xTalkException {}
	/** OObject.setZoomed */
	void setZoomed(OWindow self, boolean in) throws xTalkException { throw new xTalkException("Cannot set zoomed on this window"); }
	/** OObject.Close */
	void Close(OWindow self) {}
	/** OObject.image */
	java.awt.image.BufferedImage image(OPattern self) { return null; }
	/** OObject.setImage */
	void setImage(OPattern self, java.awt.image.BufferedImage image) {}
	/** ScriptDebugger.pause */
	void pause(OObject object, int line, MemoryData memData, boolean error, String errorMessage) throws xTalkException {}
	/** ScriptDebugger.scriptEditorVisible */
	boolean scriptEditorVisible() { return true; }
	/** ScriptDebugger.traceSleep */
	void traceSleep() {}
	/** TTalk.handleScriptError: lines */
	void openEditorAtError(TTalk self, xTalkException e, OObject object, java.util.ArrayList<String> scriptList, int line, MemoryData memData, int mode) throws xTalkException {}
	/** TTalk.keyboardCommand: lines */
	void moveCaretInView(TTalk self, String message, String param, MemoryData memData, OField caretField) throws xTalkException { FieldView v = caretField.view(); int len = v.getText().length(), pos = v.getSelectionEnd(); if (param.equals("left")) pos = Math.max(0, pos - 1); else if (param.equals("right")) pos = Math.min(len, pos + 1); v.setSelectionStart(pos); v.setSelectionEnd(pos); }
	/** TTalk.CommandExec11: lines */
	void openPanelInfo(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OPanel panel) throws xTalkException {}
	/** TTalk.CommandExec11: lines */
	void newButtonView(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OButton obtn) throws xTalkException {}
	/** TTalk.CommandExec11: lines */
	void selectNewButton(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OButton obtn) throws xTalkException {}
	/** TTalk.CommandExec11: lines */
	void newFieldView(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OField ofld) throws xTalkException {}
	/** TTalk.CommandExec11: lines */
	void selectNewField(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str, OField ofld) throws xTalkException {}
	/** TUtil.setPropertyNow: lines */
	void popupBoundsView(OObject obj, String inProperty, String value, OButton btn) throws xTalkException {}
	/** TUtil.setPropertyNow: lines */
	void buttonFontSizeView(OObject obj, String inProperty, String value, OButton btn, int size) throws xTalkException {}
	/** TUtil.setPropertyNow: lines */
	void buttonFontStyleView(OObject obj, String inProperty, String value, OButton btn, int style) throws xTalkException {}
	/** TUtil.SetProperty2: lines */
	void centrePictureWindow(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd) throws xTalkException {}
	/** TUtil.SetProperty2: lines */
	void saveLockNow(OObject obj, String inProperty, String value, String prpty, OButton btn, OField fld, OCard cd) throws xTalkException {}
	/** OCardBase.removeData: lines */
	void clearCardPane(OCardBase self) {}
	/** OCardBase.removeData: lines */
	void dropButtonViews(OCardBase self) {}
	/** OCardBase.removeData: lines */
	void dropFieldViews(OCardBase self) {}
	/** TUtil.CallSystemMessage: block */
	Result pictureCommand(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { result.ret = 0; return result; }
	/** TUtil.CallSystemMessage: block */
	Result paletteCommand(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException { if(params.length<1 || params[0].length()==0) throw new xTalkException("palette requires a palette name"); result.ret = 0; return result; }
	/** TUtil.getProperty: block */
	String watcherBarLoc(String inProperty, OObject obj, OObject target, MemoryData memData, String prpty) throws xTalkException { return null; }
	/** TTalk.ReceiveMessage: lines */
	void showInMessageWatcher(TTalk self, String message, String[] params, OObject object, OObject target, MemoryData memData, Result result, boolean isFunc, boolean isDynamic, boolean isBgroot, int usingCnt) throws xTalkException {}
	/** TTalk.ReceiveMessage: a handler of a message sent from outside any handler ran (ret 1: it passed the message on) */
	void handlerRan(int serial, String message, OObject object, OObject target, boolean isFunc, int ret) {}
	/** A behavior's handler ran for {@code self} (me): the definition is the code, self the stop of the path */
	void handlerRanInBehavior(int serial, String message, OBehavior def, OObject self, OObject target, boolean isFunc, int ret) {}
	/** TTalk.receiveFrom, while a stack recording keeps a debug trace (TTalk.traceMessages): a message or function call starts
	 *  its path at object */
	void traceSend(String message, String[] params, boolean isFunc, OObject object, OObject target) {}
	/** TTalk.receiveFrom: that message has gone along its whole path */
	void traceSendEnd() {}
	/** TTalk.ReceiveMessage: the message reached object (handler: its script has a handler for it, which runs now) */
	void traceVisit(OObject object, boolean handler) {}
	/** TTalk.ReceiveMessage: the handler that traceVisit announced ended (ret 1 passed the message on, below 0 an error) */
	void traceHandlerEnd(int ret) {}
	/** TTalk.handleScriptError: a script error, as its dialog shows it */
	void traceError(String text, String statement, OObject object, int line) {}
	/** TUtil.partRedrawnByExternal */
	boolean partRedrawnByExternal(OObject part) { return false; }
	/** OField.rebuildComponent */
	void rebuildComponent(OField self) {}
	/** OField.showFont */
	void showFont(OField self, java.awt.Font font) {}
	/** OField.showLineWrap */
	void showLineWrap(OField self, boolean wrap) {}
	/** OField.applyMargin */
	void applyMargin(OField self) {}
	/** OField.updateTextEditable */
	void updateTextEditable(OField self) {}
	/** OObject.availableFamily */
	String availableFamily(String... candidates) { return null; }
	/** OObject.containedFamily */
	String containedFamily(String name) { return null; }
	/** TTalk.deletePartCommand: lines */
	void removeFromCardPane(TTalk self, java.util.ArrayList<String> stringList, TTalk.wordType[] typeAry, MemoryData memData, OObject object, OObject target, javax.swing.JComponent comp) throws xTalkException {}
	/** OField.refreshTable */
	void refreshTable(OField self) {}
	/** OShape.applyShown */
	void applyShown(OShape self) {}
	/** OShape.moveView */
	void moveView(OShape self) {}
	// ---- what a stack's 68K external asks of the user interface (P4: HyperCard68kCallbacks) ----
	/** ShowHCAlert: the alert with these buttons; the button chosen (0-based), -1 when it was closed */
	int showHCAlert(String prompt, String[] buttons) {
		String r = answer(HZ.stack(), prompt, buttons[0], buttons.length > 1 ? buttons[1] : null, buttons.length > 2 ? buttons[2] : null);
		for (int i = 0; i < buttons.length; i++) if (buttons[i].equals(r)) return i;
		return -1;
	}
	/** GetFilePath with askUser: the user picks the file (named name, starting in folder), null when cancelled or impossible */
	java.io.File chooseExternalFile(String name, java.io.File folder) { return null; }
	/** Notify: the user's attention while HyperCard is in the background */
	void notifyUser() {}
	/** The folder a stack file is in (beside a packed .hzb, around a folder stack's _stack.xml) */
	java.io.File stackFolderOf(java.io.File stackFile) {
		if (stackFile == null) return null;
		java.io.File f = stackFile.getAbsoluteFile(), dir = f.getParentFile();
		if (dir == null) return null;
		if (dir.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".hzb") || f.getName().equalsIgnoreCase("_stack.xml") || f.getName().equalsIgnoreCase("toc.xml")) dir = dir.getParentFile();
		return dir;
	}
	/** ChangedMaskAndData: the card's (or background's) picture an external changed, written with the stack and shown */
	void externalChangedPicture(OStack stack, OCardBase owner, java.awt.image.BufferedImage picture) {}
	/** The card window's presses so far and whether the button is down now (GUI.mousePresses, GUI.mouseDown): an external's clicks */
	int cardMousePresses() { return 0; }
	/** An external polled the input (Button, GetMouse, an event call): the host takes what came and shows the screen when due. */
	void externalPoll() {}
	/** PCARD.openFromFinder: documents a 68K program's Apple event hands HyperZebra to open (the desktop's; nothing in a player) */
	void openFromFinder68k(String requester, java.util.List<java.io.File> files) {}
	/** A picture file shown in Standard File's preview pane (pict: a PICT file, else JPEG/GIF/PNG/BMP); null: none (the desktop
	 *  decodes them; the player shows the text previews only) */
	java.awt.image.BufferedImage previewPicture68k(java.io.File f, boolean pict) throws java.io.IOException { return null; }
	/** Whether a host file is a program of the host's own (GLauncher.isHostProgram: its icon is the host's); never in a player */
	boolean isHostProgram68k(java.io.File f) { return false; }
	/** The icon members of a host program (IconServices68k.hostIconMembers) */
	java.util.Map<Integer, byte[]> hostProgramIcon68k(java.io.File f) { return new java.util.HashMap<Integer, byte[]>(); }
	/** A colour chosen in the host's own dialog for a 68K external's Color Picker (VmHost.pickColor): 0xRRGGBB, -1 when cancelled */
	int pickColor(String prompt, int rgb) { return -1; }
	/** A 68K external's pop-up menu (PopUpMenuSelect) in the host's own list: the item chosen (1-based), 0 for none. The text
	 *  is "left,top,right,bottom" (card pixels: the list goes under it), the item to show at top, "font\tsize\tstyle", then a
	 *  line an item: "-" a separator, else E (enabled) or D, "c" when checked, a tab, the item's text */
	int popUpMenu68k(String text) { return 0; }
	boolean cardMouseDown() { return false; }
	/** AbortScript: the script stops when the external returns (TXcmd.abortScriptAfterExternal) */
	void abortScriptAfterExternal() {}
	/** The target of the message whose handler called the external (TXcmd.callTarget), or null */
	OObject externalCallTarget() { return null; }
	/** Whether the card window is open (PCARD.pc): the stacks open in it count for a 68K VM's resource files */
	boolean cardWindowOpen() { return true; }
	/** The pen tablet (TabletInput): there, the pen near it, the eraser end */
	boolean tabletAvailable() { return false; }
	boolean tabletPenNear() { return false; }
	boolean tabletPenNearEraser() { return false; }
	/** A format 1 'snd ' of an audio file (its AIFF base note and loop, else HyperCard's for its sounds by name): empty when it cannot */
	byte[] soundResourceBits(java.io.File audio, String name) { return new byte[0]; }
	/** A card's picture with its paint layers over it, at least w x h (PaintLayers.flatten): the picture when it has none */
	java.awt.image.BufferedImage withPaintLayers(java.awt.image.BufferedImage pict, java.util.List<?> layers, int w, int h) { return pict; }
}
