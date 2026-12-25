/**
 * The translation settings of the launcher's Translation page (PCARD.setTranslation68k changes them): whether programs'
 * text is translated (VMTranslation), into which language and with which engine; stacks that follow the settings use the
 * language and engine too (StackTranslation, through UiHost). Kept in the user's preferences, in the node PCARD used.
 */
final class TranslationSettings {
	private TranslationSettings(){}
	private static final java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userNodeForPackage(TranslationSettings.class);
	//Macアプリの表示の翻訳(VMTranslation): macOS 26以降に組み込みのオンデバイス翻訳(翻訳フレームワーク/Apple Intelligence)で、
	//メニュー・ダイアログ・ウインドウ名・アプリが描く文章を選んだ言語にする。ユーザーが編集できる文字は訳さない。
	//アプリごとの設定(AppSettings)が優先。デフォルトはオフ。
	static boolean translate68k = prefs.getBoolean("translate68k", false);
	static String translateTo68k = prefs.get("translateTo68k", Translation.defaultTarget());
	static String translateEngine68k = prefs.get("translateEngine68k", Translation.ENGINE_TRANSLATION);

	/** Changed by another space's launcher (StackSpaces): read from the preferences again. False: nothing new. */
	static boolean readAgain(){
		boolean on = prefs.getBoolean("translate68k", false);
		String to = prefs.get("translateTo68k", Translation.defaultTarget()), engine = prefs.get("translateEngine68k", Translation.ENGINE_TRANSLATION);
		if(on==translate68k && to.equals(translateTo68k) && engine.equals(translateEngine68k)) return false;
		translate68k = on; translateTo68k = to; translateEngine68k = engine;
		return true;
	}

	static void set(boolean on, String to, String engine){
		translate68k = on; translateTo68k = to; translateEngine68k = engine;
		prefs.putBoolean("translate68k", on); prefs.put("translateTo68k", to); prefs.put("translateEngine68k", engine);
	}
}
