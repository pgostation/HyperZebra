import java.io.File;

/**
 * A stack's name is its file's (OStack.buildStackFile; "Diary" is Diary.hzb), so the name typed into Stack Info renames the
 * file: kept in memory alone it was the old one again the next time the stack opened. The stack stays open; its working
 * folder, the launcher's history, dock and settings, the script history and the cards pushed go with it.
 */
final class StackRename {
	private StackRename() {}

	/** Gives the open stack this name, its file with it. Null when done (or there was nothing to do), else why not. */
	static String rename(OStack stack, String typed) {
		if(stack==null) return null;
		String name = typed==null ? "" : java.text.Normalizer.normalize(typed.trim(), java.text.Normalizer.Form.NFC);
		//(a name from the disk may have its accents and が as two characters: the same name)
		if(stack.name!=null && name.equals(java.text.Normalizer.normalize(stack.name, java.text.Normalizer.Form.NFC))) return null;
		if(name.isEmpty() || name.startsWith(".") || name.endsWith(".") || !name.matches("[^/\\\\:*?\"<>|\\p{Cntrl}]+"))
			return International.t("A stack name can't be empty, start or end with a period, or contain any of these characters: {0}", "/ \\ : * ? \" < > |");
		if(!StackSaving.canSaveElsewhere(stack)){ stack.setName(name); return null; } //(no file yet)
		if(HomeStack.isHomeFile(stack.path)) return International.t("The Home stack can't be renamed.");
		File from = StackBundle.host(stack.file.getParentFile()).getAbsoluteFile();
		String ext = StackBundle.hasHzbExtension(from) ? from.getName().substring(from.getName().length()-4) : "";
		File to = new File(from.getParentFile(), name+ext);
		if(to.exists() && !sameFile(from, to)) return International.t("“{0}” is already used by another file in the same folder.", to.getName());
		if(SaveData.usedBy(stack)) SaveData.saveId(stack); //its saved games are found by an id made of the first name

		String was = LauncherStore.identity(stack.file);
		XMLwrite writer = stack.saveXML;
		synchronized(writer!=null ? writer : new Object()){
			String xml = stack.file.getName();
			if(StackBundle.packedOf(stack.file)!=null){
				PictureSaver.flush();
				File folder = StackBundle.rename(from, to);
				if(folder==null) return failed(from);
				stack.file = new File(folder, xml);
			}
			else{
				PictureSaver.flush();
				if(!from.renameTo(to)) return failed(from);
				stack.file = new File(to, xml);
			}
			stack.path = stack.file.getPath();
		}
		String now = LauncherStore.identity(stack.file);
		Sandbox.trust(to);
		Sandbox.stackOpened(stack.file);
		if(LauncherStore.enabled) LauncherStore.get().relocate(new File(was), to);
		ScriptHistory.stackMoved(was, now);
		StackTranslation.stackMoved(was, now);
		StackSettings.apply(stack);
		TTalk.stackMoved(was, now);
		stack.setName(name);
		if(PCARD.pc!=null && PCARD.pc.stack==stack) PCARD.pc.setTitle(stack.getWindowTitle());
		GLauncher.stackRenamed();
		return null;
	}

	/**
	 * Undo or Redo put another name into the open stack ({@code was}: the name before): its file follows. When it can't,
	 * the stack keeps the name its file has and the user is told.
	 */
	static void follow(OStack stack, String was) {
		String wanted = stack.name;
		stack.name = was;
		String problem = rename(stack, wanted);
		if(problem!=null) new GDialog(PCARD.pc, problem, null, "OK", null, null);
	}

	private static boolean sameFile(File a, File b) {
		try{ return java.nio.file.Files.isSameFile(a.toPath(), b.toPath()); }catch(java.io.IOException e){ return false; }
	}
	private static String failed(File file) { return International.t("“{0}” could not be renamed.", file.getName()); }
}
