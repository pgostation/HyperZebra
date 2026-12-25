/**
 * The command line's host (CliUiHost) with the desktop's services: HyperZebra's folders, URLs and images as the app has them,
 * paths as the 68K File Manager names them, the Home guard and the picture cache around saving. CliUiHost.make finds it by
 * name, so the windowless core does not depend on the app.
 */
final class CliDesktopHost extends CliUiHost {
	@Override Platform realTimePlatform() { return new JdkPlatform(); }
	@Override void installDesktop() {
		WasmVm.install();
		ExtensionStore.install(ExtensionStore::approveUnattended); // (third-party extensions: the stack's own and HyperZebra HD's)
	}
	@Override void edtTraceFileCheck(long nanos) { EdtTrace.fileCheck(nanos); }
	@Override void homeGuardInstalled() { HomeGuard.installed(); }
	@Override void sandboxForgetBuiltInFolders() { Sandbox.forgetBuiltInFolders(); }

	/** HyperZebra's own state folder, as the app has it (the core's default is the browser player's path) */
	@Override java.io.File appPathsStateDirectory() { return AppPaths.stateDirectory(); }
	@Override java.io.File appPathsDistributionDirectory() { return AppPaths.distributionDirectory(); }
	/** A stack's name in the state folder as the app has it (a .hzb by its file, not its working folder; canonical): hz mcp's
	 *  saves go into the Script Editor history the user sees in the app (ScriptHistory) */
	@Override String launcherStoreIdentity(java.io.File f) { return LauncherStore.identity(f); }

	// ---- a third-party extension's permissions (EXTENSIONS-ja.md): while its handler runs, only what its manifest declares and
	// the run allowed (ExtensionStore.approveUnattended), as in the app, whatever the sandbox options say. Before, open file, delete
	// file and the script of a stack were free to it here. The stack's own scripts are as before.
	private static boolean extensionMay(String permission) {
		Boolean capped = StackExtensions.permits(permission, null);
		return capped == null || capped;
	}
	@Override boolean allowScriptFile(java.io.File f, String access) {
		return extensionMay(Sandbox.Access.valueOf(access).level() == Sandbox.Level.READ ? "files.read" : "files.write") && super.allowScriptFile(f, access);
	}
	/** (a bare open file opens for reading when writing is not allowed) */
	@Override boolean scriptFileWriteAllowedWithoutAsking(java.io.File f) { return extensionMay("files.write") && super.scriptFileWriteAllowedWithoutAsking(f); }
	@Override boolean stackGuardAllowsSet(OObject obj, String property, String value) {
		StackExtensions.Loaded l = StackExtensions.running();
		return l == null || !StackGuard.guards(property) || TTalk.stackOf(obj) == l.library || extensionMay("stacks");
	}
	/** Calls and network play (RTC-ja.md): the network is free to a run as it is to its get URL; the microphone never is (nobody
	 *  there to ask) */
	@Override RtcBackend rtcBackend() { return new RtcDesktop((verb, detail) -> !verb.equals(RtcDesktop.MICROPHONE) && extensionMay("network")); }
	@Override boolean sandboxAllowOther(String requester, String verb, String detail) {
		return extensionMay(verb.equals(SANDBOX_OPEN_URL) ? "browser" : "programs") && super.sandboxAllowOther(requester, verb, detail);
	}

	/** URL "file:…", "binfile:…" and http(s), read and written as the app does (the base host had none: OpenXTalk stacks
	 *  that keep their state in a file, 2048's best score, stopped at preOpenCard); the sandbox decides as for open file */
	@Override String scriptWebFetch(String address) throws xTalkException { return ScriptWeb.fetch(address); }
	@Override WebRequest.Answer scriptWebRequest(WebRequest request) throws xTalkException { return ScriptWeb.request(request); }
	@Override void scriptWebStore(String address, String value, boolean append) throws xTalkException { ScriptWeb.store(address, value, append); }

	/** imageCreate, imageFilter, imageCombine, imageSize, imageToArray and arrayToImage as the app has them: Java's images need
	 *  no screen (the base host had none: "Images are not available here", so hz test could not check an image script) */
	@Override String talkImage(String function, String[] params) throws xTalkException { return TalkImage.function(function, params); }
	@Override Gfx exportCanvas(int width, int height) { return new SwingMediaGfx(new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB)); }
	@Override String imageToArray(String data) throws xTalkException { return EditorsUI.imageToArray(data); }
	@Override String arrayToImage(String array, String format) throws xTalkException { return EditorsUI.arrayToImage(array, format); }

	/** Paths as the app names them (FileSystem68k.macPathOf: "Macintosh HD:…", "Home:…"), and back. The base host has none, so
	 *  the long name of a stack was its host path with colons (":var:folders:…:Game"): a partial path to HyperTalk, so "open
	 *  file" of a file beside the stack named from it looked under the stack's folder for that whole path and made no file. */
	@Override String fileSystem68kMacPathOf(java.io.File f) { return FileSystem68k.macPathOf(f); }
	@Override java.io.File fileSystem68kHostVolumeNamed(String name) { return FileSystem68k.namedVolume(name); }

	@Override void homeGuardBeforeSave(java.io.File file) { HomeGuard.beforeSave(file); }
	@Override void homeGuardSaved(java.io.File file) { HomeGuard.saved(file); }
	@Override void pictureSaverFlush() { PictureSaver.flush(); }
	@Override void pictureCacheInvalidate(java.io.File file) { PictureCache.invalidate(file); }
	@Override void sandboxStackOpened(java.io.File file) { Sandbox.stackOpened(file); }
	@Override void externalsApplicationOpened(OStack stack) { TXcmd.applicationOpened(stack); }
	@Override String translationTarget() { return TranslationSettings.translateTo68k; }
	@Override String translationEngine() { return TranslationSettings.translateEngine68k; }
	@Override java.util.List<Translation.ProgramText> pictureTranslationAheadTexts(OStack stack, java.io.File file, String from, Translation.PictureProgress progress) { return PictureTranslation.aheadTexts(stack, file, from, progress); }
	@Override java.awt.image.BufferedImage pictureCacheRead(java.io.File file, String kind, ImageLoader loader) throws java.io.IOException { return PictureCache.read(file, kind, loader::load); }
	@Override void stackFileIconApply(java.io.File folder, java.io.File file) { StackFileIcon.apply(folder, file); }
	@Override boolean stackFileIconApplyIfMissing(java.io.File folder, java.io.File file) { return StackFileIcon.applyIfMissing(folder, file); }
	@Override java.awt.image.BufferedImage pictureCacheReadShared(java.io.File file, String kind, ImageLoader loader) throws java.io.IOException { return PictureCache.readShared(file, kind, loader::load); }
	@Override int fonts68kDrawPictureText(java.awt.Graphics2D g, int id, int size, int style, String text, int x, int y) { return Fonts68k.drawPictureText(g, id, size, style, text, x, y); }

	/** A stack with a password (its _stack.xml sealed, StackSeal) opened as the desktop opens it: one without Private Access with
	 *  HyperZebra's own key, asking nothing; one with Private Access with the password given (stackPassword: hz mcp's open_stack),
	 *  else locked out (XMLRead.lockedOut: the caller says a password is needed). The base host opened none: the sealed bytes
	 *  were read as XML ("Cannot open the stack"). */
	@Override byte[] unsealStack(byte[] data, String xmlfile, OStack inStack) {
		if (!StackSeal.isSealed(data)) return data;
		try {
			if (!StackSeal.needsPassword(data)) return StackSeal.unseal(data, null);
			String password = inStack.unlockedPassword != null ? inStack.unlockedPassword : stackPassword;
			if (password == null) { XMLRead.lockedOut = true; return null; }
			byte[] plain = StackSeal.unseal(data, password);
			inStack.unlockedPassword = password; // (sealed again with it when saved: XMLwrite)
			return plain;
		} catch (java.security.GeneralSecurityException e) {
			XMLRead.lockedOut = true; // (a wrong password, or a damaged file)
			return null;
		}
	}
	/** Its sealed pictures read with the key the sealed XML holds, as on the desktop (SwingUiHost) */
	@Override void registerStackContentKey(OStack inStack, String xmlfile) {
		if (inStack.contentKey != null && StackSeal.sealsXml(inStack))
			StackProtection.registerContentKey(new java.io.File(xmlfile).getAbsoluteFile().getParentFile(), inStack.contentKey);
	}
	/** The key of the sealed pictures written only into a sealed XML, as on the desktop */
	@Override boolean writesContentKey(OStack s) { return StackSeal.sealsXml(s); }
	@Override Object fonts68kTextAntialiasHint() { return Fonts68k.textAntialiasHint(); }
}
