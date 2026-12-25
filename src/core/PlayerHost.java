/**
 * What a player's page gives the core (P2): input, real time, a canvas, dialogs. The browser's is WebMain's (the shared
 * memory the page writes, Atomics.wait, the worker's OffscreenCanvas, postMessage); a test's is a script of events.
 * Events are int arrays: {type, x, y, modifiers, keyCode, character, extra} with the types below; modifiers are
 * 1 shift, 2 option, 4 command, 8 control, 16 caps lock.
 */
interface PlayerHost {
	default ButtonVideo openButtonVideo(OStack stack,ButtonMedia media) throws java.io.IOException { throw new java.io.IOException("MP4 playback is unavailable in this host"); }
	/** A 3D board's video (UiHost.openVideoTexture) */
	default ButtonVideo openVideoTexture(OStack stack,ButtonMedia media) throws java.io.IOException { return openButtonVideo(stack,media); }
	default TimelineAudio openTimelineAudio(OStack stack,Timeline.Audio audio) throws java.io.IOException { throw new java.io.IOException("Timeline audio output is unavailable."); }
	/** A timeline's mixed sound (ShowMix: a whole 16-bit PCM WAV in memory) on the output's own clock. */
	default TimelineAudio openTimelineWave(OStack stack,TimelineAudio.Wave wave) throws java.io.IOException { throw new java.io.IOException("Timeline audio output is unavailable."); }
	int DOWN = 1, UP = 2, KEY_DOWN = 3, KEY_UP = 4, MOVE = 5, MESSAGE_BOX = 6, MENU = 7;
	/** The page is hidden or closing: the stacks' changes are kept now (PlayerSaving.flush) */
	int FLUSH = 8;
	/** The mouse wheel over the card: extra = how far down, in card pixels (up: negative) */
	int WHEEL = 9;
	/** A change made in Button Info / Field Info on the page: the text is "part token\nproperty\tvalue" (PartInfo) */
	int PART_INFO = 10;
	/** The line chosen in the menu of a pop-up button the page showed ("popup"): its number as text, "0" when none was */
	int POPUP = 11;
	/** A fetch of start task "fetchURL" (PlayerNet): x the fetch's number, y NET_DONE or NET_PIECE. NET_DONE: keyCode the outcome
	 *  (NET_OK…), character the HTTP status, extra the body's length (NET_HTTP's too: what the server says of the error). NET_PIECE: keyCode where the piece starts in the body,
	 *  character its length, extra the Content-Type's length (the piece and the Content-Type are in the net buffer). */
	int NET = 12;
	/** A VR pointer (the browser's xr.js: a headset's controller, hand or gaze): x the phase (RAY_PRESS…), then six words, the
	 *  ray's origin xyz and direction xyz in the shown scene's world as float bits (the event has 8 words). While it is there
	 *  it is the pointer: no part on the screen is seen, clicks and mouseWithin go where it points (Scene3DPart.pointerRay). */
	int RAY = 13;
	/** The player's own bindings changed on the page (its Controls panel, INPUT-TOUCH-PWA-SPEC-ja.md §3.5): the text is their lines */
	int PLAYER_ACTIONS = 14;
	/** The page says how the stack is shown in space (the Apple app, REALITYKIT-SPEC-ja.md §3): the text is "the styles this
	 *  device can show (a comma list)\nthe style shown now" (SpaceStyle3D.shown) */
	int SPACE_STYLE = 20;
	/** The page's clipboard as the user pastes (just before the Command-V's KEY_DOWN): the text is what it holds. The other way, what
	 *  is copied here is posted as "copy" */
	int CLIPBOARD = 21;
	/** Something happened in the room (the WebRTC extension's RtcPage takes it in, rtcTake) */
	int RTC = 22;
	int RAY_PRESS = 1, RAY_RELEASE = 2, RAY_MOVE = 3, RAY_GONE = 4;
	int NET_DONE = 1, NET_PIECE = 2;
	/** start task function's end (PlayerNet): keyCode the failure (TaskFunction.OK …, 15 the page could not run it) | its line << 4,
	 *  character and extra the high and low words of the f64 (the result, or the failure's value) */
	int NET_COMPUTED = 3;
	int NET_OK = 0, NET_HTTP = 1, NET_NETWORK = 2, NET_TIMEOUT = 3, NET_TOO_LARGE = 4;
	int SHIFT = 1, OPTION = 2, COMMAND = 4, CONTROL = 8, CAPS_LOCK = 16;

	// ---- the WebRTC extension in the browser: the page has the connections, the microphone and the sound (rtc.js, RtcPage) ----
	/** The page can make WebRTC connections */
	default boolean rtcAvailable() { return false; }
	/** Tells the page what to do: {"op":"connect","url":…} and the others of RtcPage */
	default void rtcDo(String json) {}
	/** Sends data to another by a connection's channel (RtcBackend.RELIABLE, FAST) */
	default void rtcSend(int link, int channel, byte[] data) {}
	/** The next thing that happened there (RtcPage: its kind, the connection, what it brought), null: nothing more */
	default byte[] rtcTake() { return null; }
	/** How many bytes given to rtcSend have left the page by this connection (it goes round as an int does) */
	default int rtcGone(int link) { return 0; }
	/** How loud a voice is now, 0 to 100 (link 0: the microphone) */
	default int rtcLevel(int link) { return 0; }
	/** The signaling server at the page's own address (ws://…/rtc), or null */
	default String rtcServer() { return null; }

	// ---- start task "fetchURL" in the browser: the page fetches, the body comes back a piece at a time (PlayerNet) ----
	/** The page can fetch for the player */
	default boolean netAvailable() { return false; }
	/** The page begins fetch number id (headers: lines "Name: value"; body: null for none); its end comes as a NET_DONE event */
	default void netFetch(int id, String url, String method, String headers, byte[] body, int maxBytes, int timeoutMillis) {}
	/** The page stops fetch number id (and forgets its body) */
	default void netCancel(int id) {}
	/** The page puts n bytes of fetch id's body from at into the net buffer; a NET_PIECE event says when */
	default void netPiece(int id, int at, int n) {}
	/** The bytes the last NET_PIECE put in the net buffer */
	default byte[] netBytes(int n) { return new byte[0]; }
	/** The Content-Type the last NET_PIECE put in the net buffer */
	default String netContentType(int n) { return ""; }
	/** The largest piece the net buffer holds */
	default int netPieceSize() { return 0; }
	// ---- start task function in the browser: the module runs in a Worker of the page's (PlayerNet) ----
	/** The page can run a task function's module in a Worker */
	default boolean computeAvailable() { return false; }
	/** The page runs the module (its memory starts as io; key names the module for the Worker's cache); NET_COMPUTED says the end */
	default void computeStart(int id, byte[] module, double[] io, String key) {}
	/** The page stops the computation (its Worker is ended) */
	default void computeCancel(int id) {}

	/** The next input event, or null. */
	int[] nextEvent();
	int mouseX();
	int mouseY();
	boolean mouseIsDown();
	int modifiers();
	/** The game controllers (UiHost.padButtonsNow / padAxesNow): the buttons held as bits (the hat's as 32-35), the axes */
	default long padButtons() { return 0; }
	/** The fingers on the card (INPUT-TOUCH-PWA-SPEC-ja.md §4.1): id, h, v each, card coordinates (none: empty) */
	default int[] touches() { return new int[0]; }
	/** The touch controls (§4.2): {the version of the list they show, the buttons held as bits, the stick x, y x 10000} */
	default int[] touchControls() { return new int[4]; }
	/** Save data apart from the stack (SAVE-INSPECT-SPEC-ja.md §3.2): files here (a headless player, the CLI); the browser's
	 *  IndexedDB in the web player (WebHost) */
	default String readSaveSlot(String saveId, String slot) { return SaveData.Files.read(saveId, slot); }
	default boolean writeSaveSlot(String saveId, String slot, String json) { return SaveData.Files.write(saveId, slot, json); }
	default boolean deleteSaveSlot(String saveId, String slot) { return SaveData.Files.delete(saveId, slot); }
	default String[] saveSlotNames(String saveId) { return SaveData.Files.names(saveId); }
	/** A stack started to use its save data (the page's Save Data panel) */
	default void saveDataUsed(String saveId) {}
	/** The page's Save panel: a slot imported from a file (text "slot\njson") or deleted (text: the slot) */
	int SAVE_IMPORT = 15, SAVE_DELETE = 16;
	/** The player's "don't shake the screen" on the page (its Controls panel, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2): x 1 on, 0 off */
	int NO_SHAKE = 17;
	/** The stack shook the screen (its first shake): the page shows its Controls panel's "don't shake" */
	default void shakes() {}
	/** "Show text at once" from the page (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4): x 1 on, 0 off */
	int INSTANT_TEXT = 18;
	/** A field revealed its text (its first reveal): the page shows its Controls panel's "show text at once" */
	default void reveals() {}
	/** "Tone down flashy effects" from the page (PARTICLE-3D-SPEC-ja.md §7.3, Emitter3D.calm): x 1 on, 0 off */
	int CALM_EFFECTS = 19;
	/** The card showed 3D particles (the first time): the page shows its Controls panel's "tone down flashy effects" */
	default void particles() {}
	/** File > Save Data… (SAVE-INSPECT-SPEC-ja.md §3.3): the page's Save panel for the stack's save id */
	default void showSavePanel(String saveId) {}
	/** File > Game Controls… (a stack's own button: doMenu "Game Controls…"): the page's Controls panel (INPUT-TOUCH-PWA-SPEC-ja.md §3.5) */
	default void showControlsPanel() {}
	/** The player's own bindings for the stack's actions (§3.5): the page keeps them (localStorage) */
	default String playerActions() { return ""; }
	default void savePlayerActions(String text) {}
	/** The stack's actions for the page's Controls panel (§3.5): the author's lines, the player's, the names the scripts read */
	default void showActions(String author, String player, String read) {}
	/** The touch controls to show: the list's version and its text (TouchInput.syncControls; empty: none) */
	default void showTouchControls(int version, String text) {}
	default float[] padAxes() { return new float[8]; }
	/** Whether Command-period was pressed since the last call. */
	boolean takeAbort();
	/** The text that came with an event (its extra is the length): a message box line, a menu item. */
	String eventText(int length);
	/** an event's text at its place in the text buffer (the event's keyCode word: the page puts each event's text in a place
	 *  of its own, so that two sent close together keep theirs) */
	default String eventText(int offset, int length) { return eventText(length); }

	/** The time, in nanoseconds (real time). */
	long nanoTime();
	/** Sleeps until input comes or nanos pass. */
	void sleep(long nanos);
	/** The time between two refreshes of the screen the card is shown on (a 120 Hz screen: 8.3 ms). */
	default long framePeriodNanos() { return 16_666_667L; }

	/** The card's canvas at that size (made again when the size changes). */
	Gfx canvas(int width, int height);
	/** A canvas of its own, not shown (a picture's text and lines drawn while it is decoded: HzPict). */
	Gfx offscreen(int width, int height);
	/** What was drawn on the canvas, to the screen. */
	void present();
	/** The same for a frame drawn whole (every pixel of the canvas: the classic player's screen): the canvas need not keep it
	 *  for the next frame to draw over (the browser's worker copied each frame back into its canvas) */
	default void presentWhole() { present(); }
	/**
	 * The page composes the card's 3D space with the graphics card (3D-BASIC-SPEC-ja.md §9): a frame is then drawn as two
	 * layers, canvas() under the 3D and overCanvas() over it, and presentComposed shows them with the 3D between.
	 */
	default boolean canCompose3D() { return false; }
	/** The layer over the 3D, the size of canvas(); null when there is none */
	default Gfx overCanvas(int width, int height) { return null; }
	/** A composed frame (the views the renderer was handed: Renderer3D.post); layers: the two layers were drawn this time
	 *  (false: only the 3D changed, they stay as they are) */
	default void presentComposed(boolean layers) { present(); }
	/**
	 * The page applies the stack's and backgrounds' effects itself over the layers it composes (VisualEffects.pageFilter: SVG
	 * filters its browser draws as HyperZebra does), so they do not keep the card from being composed: the layers are drawn
	 * without them, and presentComposed hands them over.
	 */
	default boolean canFilterComposed() { return false; }
	/** The layer of the background's parts, between the 3D and overCanvas(), when the page applies the background's effects
	 *  (CardRenderer.BG_PARTS; the size of canvas()); null when there is none */
	default Gfx bgPartsCanvas(int width, int height) { return null; }
	/**
	 * A composed frame with the effects the page applies (canFilterComposed; null: none): bgFilter over the background's
	 * picture (canvas(), its colour left out), the 3D and the background's parts (bgPartsCanvas) together, white under them,
	 * then overCanvas(); stackFilter over all of that, white under it. SVG filter elements, sizes in the canvas's pixels.
	 */
	default void presentComposed(boolean layers, String bgFilter, String stackFilter) { presentComposed(layers); }
	/** The screen wants the card drawn again though nothing changed (the browser's page shows it at another size) */
	default boolean redrawWanted() { return false; }
	/** How the host draws the card again while a dialog waits (redrawWanted then: the page fitted the card to the window
	 *  behind openStack's answer dialogs - DoodlePaint's card showed at a quarter of its pixels, stretched, until they closed) */
	default void redrawer(Runnable draw) {}
	/** What goes on while a dialog waits for its answer: the 68K VMs' sound and events (a MOD playing behind an answer dialog), called
	 *  every few milliseconds; it returns whether something still needs those turns (false: the host just waits) */
	default void dialogIdler(java.util.function.BooleanSupplier idle) {}

	/** A dialog: answer (its buttons) or ask (with a text field, hidden for a password). Blocks until the user answers:
	 *  the button's number (1-based); reply[0] is what was typed in an ask. */
	int dialog(String kind, String prompt, String[] buttons, String text, String[] reply);
	/** A notice to the page: "msg" (the message box's text), "menus", "beep", "status", "title". */
	void post(String kind, String text);

	/** A sound's samples, given once before notes use it (ids from 1); right is null for a mono sound. */
	void soundData(int id, short[] left, short[] right, double rate);
	/** Lets go of a sound's samples (one that plays goes on to its end); no note uses this id again. False: the host keeps
	 *  them all (a movie, whose sound is mixed at its end). */
	default boolean soundDrop(int id) { return false; }
	/** A note after the ones queued: the sound (0: a rest), the playback rate (the pitch), its length in seconds, the loop in
	 *  the sound's frames (0, 0: none), the gain. A note shorter than its sound ends with a short fade. */
	void playNote(int id, double pitch, double seconds, int loopStart, int loopEnd, double gain);
	/** play stop: the playing note fades out, the queued ones are dropped. */
	void stopSound();
	// ---- the sound channels (SOUND-MIXER-SPEC-ja.md): a channel is a number, HyperCard's from 1, those with a name below 0
	/** A note after the ones queued on its channel (1: as the one above), coming in over fade seconds (0: at once) */
	default void playNote(int channel, int id, double pitch, double seconds, int loopStart, int loopEnd, double gain, double fade) { playNote(id, pitch, seconds, loopStart, loopEnd, gain); }
	/** play stop on a channel: its playing note goes out over so many seconds */
	default void stopSound(int channel, double fade) { stopSound(); }
	/** A part of a voice beside the queues: the sound from `at` seconds after the voice began (its first part starts it), at
	 *  this pitch; seconds: cut off then (0: to its end), loopStart and loopEnd: a note held longer than the sound; looping:
	 *  over and over until it is stopped; the voice comes in over fade seconds */
	default void voice(int voice, int channel, int sound, double at, double pitch, double seconds, int loopStart, int loopEnd, boolean looping, double gain, double fade) {}
	/** A voice goes out over so many seconds and is over */
	default void voiceStop(int voice, double seconds) { voice3DStop(voice); }
	/** How loud all the sounds of a channel are together, 0 to 1: they glide there (SoundChannels.GLIDE_SECONDS) */
	default void channel(int channel, double level, double muffle, double reverb, double reverbSize) {}
	/** The samples a second the host's sound runs at, when it has to be given the reverb's answer to a click (channelRoom);
	 *  0: it works the reverb out itself (SoundFx), or has none */
	default int roomRate() { return 0; }
	/** The reverb of a channel from now on: what each ear hears of one click (SoundFx.impulse, at roomRate). Told before the
	 *  channel's values that need it */
	default void channelRoom(int channel, float[] left, float[] right) {}
	/** As voice3D below, on a channel and coming in over fade seconds */
	default void voice3D(int voice, int channel, int sound, boolean loop, double left, double right, double fade) { voice3D(voice, sound, loop, left, right); }
	/** A sound played from a 3D node (Scene3DSound): the voice's number (from 1), the sound (as soundData gave it), looping,
	 *  its gains left and right; it plays beside the notes, not after them. */
	default void voice3D(int voice, int sound, boolean loop, double left, double right) {}
	/** a 3D voice's gains as its node and the camera move (a short glide, no clicks) */
	default void voice3DGains(int voice, double left, double right) {}
	/** a 3D voice stopped (a short fade) */
	default void voice3DStop(int voice) {}
	/** where a 3D voice's node is in its scene, its soundVolume (0-100) and soundRange (m): the Apple app plays it from there */
	default void voice3DPlace(int voice, double x, double y, double z, double volume, double range) {}
	/** set the spaceStyle3D: the page asks the Apple app to show the stack that way */
	default void spaceStyleRequest(String style) {}
	/** the stack's space styles (SpaceStyle3D.poll): "allowed\nfirst\nvolume size", to the Apple app */
	default void spaceStyles(String text) {}
	/** The next stretch of a stream of sound (P4: the 68K VM's mix): frames of interleaved 16-bit stereo at rate, played after
	 *  the stretch before without a gap; a gap in the stream (nothing sent for a while) starts it again. */
	default void audio(short[] interleaved, int frames, int rate) {}
	/** What 68K externals drew in the message box (P4: ARGB, width x height, the box's body; transparent where they drew
	 *  nothing), shown over the page's own box; null: nothing any more */
	default void messageOverlay(int[] argb, int width, int height) {}
	/** Whether the page shows HyperCard's palettes as windows of their own over it, where they may leave the card
	 *  (floatingWindows), instead of on the card */
	default boolean floatsPalettes() { return false; }
	/** The page's window in card coordinates {left, top, right, bottom}: where a floating palette may go; null: the card */
	default int[] screenArea() { return null; }
	/** The floating palettes now, back to front: their window ids, {left, top, width, height} each with the frame (card
	 *  coordinates, 4 per window), and their ARGB pixels (null: as last sent). An empty list: none any more. */
	default void floatingWindows(int[] ids, int[] rects, int[][] argb) {}
	/** Whether the page can record from a microphone (the browser has one to offer; it asks the user when it opens) */
	default boolean microphoneAvailable() { return false; }
	/** Opens (asking the user) or closes the microphone; samples come in from the moment it is open */
	default void microphoneOn(boolean on) {}
	/** The samples recorded since the last call, mono 16-bit at microphoneRate(), into the array: how many; -1 when the
	 *  microphone is refused or gone */
	default int microphone(short[] into) { return -1; }
	/** The microphone's sample rate (Hz), 0 until it is open */
	default int microphoneRate() { return 0; }

	/** A stack's _stack.xml to keep for this page (PlayerSaving): its storage name (HeadlessStacks.storageName), the
	 *  fingerprint of the _stack.xml the page gave (what was kept is used again only for that stack), the bytes */
	default void saveStack(String name, String fingerprint, byte[] xml) {}
	/** saveStack with the stack's other files the player wrote (painted pictures, HzPaint), by path: kept with it */
	default void saveStack(String name, String fingerprint, byte[] xml, java.util.Map<String, byte[]> files) { saveStack(name, fingerprint, xml); }
	/** A canvas to draw a page for the printer on (PlayerPrinting): finer than the card where the host can (Gfx.pixelScale) */
	default Gfx printCanvas(int width, int height) { return offscreen(width, height); }
	/** All of a printCanvas as it keeps its pixels (pixelScale times its width and height), ARGB */
	default int[] printedPixels(Gfx canvas) { return canvas.getPixels(0, 0, canvas.width(), canvas.height()); }
	/** The next page of the print job: a picture, opaque ARGB, so many points (1/72 inch) large on the paper */
	default void printPicture(int[] argb, int width, int height, double widthPoints, double heightPoints) {}
	/** As above, a page an external or a classic program drew (PrintDevice68k) */
	default void printPicture(HzImage page, double widthPoints, double heightPoints) {
		int[] px = page.argb.clone();
		for (int i = 0; i < px.length; i++) { int c = page.canvasOrder ? px[i] & 0xFF00FF00 | (px[i] >> 16) & 0xFF | (px[i] & 0xFF) << 16 : px[i]; px[i] = c | 0xFF000000; }
		printPicture(px, page.width, page.height, widthPoints, heightPoints);
	}
	/** The next page of the print job: a text (it may take several sheets), in HzFonts' CSS font whose pixels are points,
	 *  align 0 left, 1 centre, 2 right, margins left, top, right and bottom inside the paper's own (points) */
	default void printText(String text, String cssFont, int lineHeight, int align, int[] margins) {}
	/** The pages since the last one printed: a job for the browser's print dialog; print false: thrown away */
	default void printEnd(boolean print) {}
	/** The stack quit (doMenu "Quit HyperCard"): the page says so and offers to start it again */
	default void quit(String stackName) {}
	/** HyperTalk's speak through the browser's speech engine: after what it is saying; voice a name of voices() or "" for the
	 *  default one of the language ("ja-JP", "ko-KR", "han": the page's Chinese or Japanese, "en": English, "": the page's own);
	 *  rate and pitch 1 as the voice speaks by itself, 2 twice as fast or high */
	default void speak(String text, String voice, String language, double rate, double pitch) {}
	/** stop speech: what is being said, and what waits */
	default void stopSpeaking() {}
	/** Whether something is being said or waits to be */
	default boolean speaking() { return false; }
	/** The engine's voices, a line each: the name, a tab, its language; "" where the browser has none */
	default String voices() { return ""; }
	/** A file for the user to download (File > Save a Copy…) */
	default void download(String fileName, byte[] bytes) {}
	/** The bytes of the file the user picked from the computer in an answer file dialog (its reply named it and its size),
	 *  null when it could not be read */
	default byte[] upload(int size) { return null; }
	/** A file the stack wrote or the user brought in (its path in the player's files, /stacks/…): the page keeps it for its
	 *  next visit (player.js: IndexedDB, given back at the start) */
	default void keepFile(String path, byte[] bytes) {}
	/** A file (or a folder: its path ending in "/") that went from the player's files (deleted, renamed away): the page
	 *  forgets it, and one the page gave at the start stays away on its next visit */
	default void dropFile(String path) {}
}
