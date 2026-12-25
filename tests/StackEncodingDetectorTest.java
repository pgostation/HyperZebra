import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The text encoding of an imported HyperCard stack is guessed from the stack's own text (StackEncodingDetector) instead of
 * being asked: stacks are made here with HCExport in each encoding, with the kinds of text real stacks hold - Japanese
 * with katakana whose second byte is an ASCII letter, English with curly quotes, bullets, ¬ line continuations, nbsp
 * dashes and decorative ∞∞∞ lines, Chinese, Korean and Russian.
 */
public class StackEncodingDetectorTest {
	static int failures;
	static void check(boolean ok, String what){ if(!ok){ failures++; System.out.println("FAIL: "+what); } }

	public static void main(String[] args) throws Exception {
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on openStack", "  answer \"このスタックへようこそ。\"", "end openStack"),
			"メニュー", "ステージ選択", "オプション");
		// katakana only, all with an ASCII letter as second byte (ス 83 58, ク 83 4E, ッ 83 62): not "accented Latin words"
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on mouseUp", "  set the icon of cd btn \"ダイス\" to 50", "end mouseUp"), "スタック", "ステップ");
		// half-width katakana menus of older Japanese stacks
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on openStack", "  create menu \"ﾌｧｲﾙ\"", "  put \"終了\" into menu \"ﾌｧｲﾙ\"", "end openStack"), "ｶｰﾄﾞ");

		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on mouseUp", "  answer \"Don’t forget: “Save” first.\" ¬", "  with \"OK\"", "  if it ≠ \"OK\" then exit mouseUp",
			"end mouseUp", "-- ∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞∞", "-- • Café résumé for the Société"),
			"Contents — Index", "Lights Off™", "Folder ƒ");
		// a list field's worth of § markers on their own lines
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on openCard", "  put \"§\" & return & \"§\" & return & \"§\" into fld 1", "  -- That’s all", "end openCard"),
			"Most Times  —  List");
		// ≤/≥ glued to one-letter variables (AOL Weird Effects 2.0): not Big5 pairs with the variable as trail byte
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on mouseUp", "  answer \"Click——after the first row——to stop\"", "  if X≥K then put 1 into X",
			"  if X-2≤L then put 2 into X", "  if Y≥L then put 3 into Y", "  if X≥M then put 4 into X", "  if Y≤N then put 5 into Y",
			"  if W≤0 or H≤0 then exit mouseUp", "end mouseUp"), "Effects");
		// half-width katakana words beside a few kanji (AOL JapanEase 1): read as Greek letter runs before
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on openCard", "  put \"1990年 12月 18日 (火)\" into fld 1", "  put \"ﾏｯｷﾝﾄｯｼｭ\" into fld 2",
			"  put \"ﾋﾞｻﾞｶｰﾄﾞ\" into fld 3", "  put \"ｺﾝﾋﾟｭｰﾀｰ\" into fld 4", "  put \"ｽﾀｯｸ\" into fld 5", "end openCard"), "Lesson 1");

		expect(StackTextEncoding.SIMPLIFIED_CHINESE, StackTextEncoding.JAPANESE, Arrays.asList(
			"on openStack", "  answer \"这是一个关于中国古代文学的卡片集，我们可以在这里学习。\"", "end openStack"),
			"起始位置", "地址簿");
		expect(StackTextEncoding.TRADITIONAL_CHINESE, StackTextEncoding.JAPANESE, Arrays.asList(
			"on openStack", "  answer \"這是一個關於中國古代文學的卡片集，我們可以在這裡學習。\"", "end openStack"),
			"起始位置", "說明");
		expect(StackTextEncoding.KOREAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on openStack", "  answer \"이 스택은 한국어로 된 주소록입니다. 사용해 주셔서 감사합니다.\"", "end openStack"),
			"주소록", "도움말");
		expect(StackTextEncoding.CYRILLIC, StackTextEncoding.ROMAN, Arrays.asList(
			"on openStack", "  answer \"Это первая карта нашей стопки. Нажмите на кнопку, чтобы начать работу.\"", "end openStack"),
			"Начало", "Помощь");

		// BlackPictDemo: "GO NEXT→" (81 A8) is all its non-ASCII text, "GO NEXTÅ®" in Mac OS Roman. Clean Shift-JIS too short for
		// Japanese no longer decides for Roman: HyperCard J's Osaka in the font table does
		{
			byte[] arrow = new byte[]{'G', 'O', ' ', 'N', 'E', 'X', 'T', (byte)0x81, (byte)0xA8};
			check(StackEncodingDetector.fromText(Arrays.asList(arrow))==null, "\"GO NEXT→\" alone does not decide");
			OStack s = new OStack(null);
			s.name = "Test"; s.width = 512; s.height = 342; s.legacyTextEncoding = StackTextEncoding.JAPANESE;
			s.scriptList = new ArrayList<String>();
			s.fontList.add(s.new fontClass(16384, "Osaka"));
			OBackground bg = new OBackground(s);
			bg.id = 0x0902; s.bgCacheList.add(bg);
			OCard card = new OCard(s);
			card.id = 0x0801; card.bgid = bg.id; card.name = "GO NEXT→";
			s.cardIdList.add(card.id);
			s.firstCard = 0x0801; s.firstBg = bg.id;
			StackTextEncoding got = StackEncodingDetector.detect(HCExport.exportDataFork(s, StackTextEncoding.JAPANESE), null, "stack", StackTextEncoding.ROMAN);
			check(got==StackTextEncoding.JAPANESE, "\"GO NEXT→\" with Osaka in the font table detected as "+got);
		}

		// Pantechnicon (Oct 23 2026): a little Roman text that does not decide on its own still reads better as Roman than as
		// Japanese - MacHTTP's "WWWΩ" event class (Sample CGI), CreyFile's "ƒmgr" card and "≈" menu line
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on appleEvent class, event", "  if class is \"WWWΩ\" and event is \"sdoc\" then pass appleEvent", "end appleEvent"), "Home");
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on doMenu command", "  if command is \"≈\" or command is empty then exit doMenu", "end doMenu"), "ƒmgr");
		// MagiCards' Mac/Windows character tables read as kanji; its English text decides
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on mouseUp", "  put ReplaceCharSet (zwisch,\"äÄöÖüÜß•’ §¬¥°\",\"‰ƒˆ÷¸‹ﬂÜ'Æ´ªÉÑÅÇß¨•∞\") into zwisch",
			"  answer \"That’s it - really easy.\"", "end mouseUp"), "© Jens Auers, 1998");
		// CreyWord's scrambled strings are no Arabic words
		expect(StackTextEncoding.ROMAN, StackTextEncoding.JAPANESE, Arrays.asList(
			"on openCard", "  if line 1 of it is \"Òˆ˜´ ı‰´Å —— ˆ˜ˆˇˆÅˇ´ ÏØ‰ÂÅˇˇˆ˜˝ ∏‰ØˇØÇØÒ\" then exit openCard",
			"  put \"Opening File…\" into card field 3", "end openCard"), "≈");
		// POO's NetLinker: English scripts and Japanese folder names (kana pairs and kanji read as Cyrillic letter runs)
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on mouseUp", "  put \"Macintosh HD:システムフォルダ:初期設定:Netscape:\" into tPath",
			"  put \"はんちゃんず☆ルーム\" & return & \"QVシリーズ機能比較\" & return & \"製品仕様\" into fld 1", "end mouseUp"),
			"デジタルカメラ", "趣味");
		// ¬ alone says nothing: the caller's language still decides
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.JAPANESE, Arrays.asList(
			"on mouseUp", "  answer \"Quit?\" ¬", "  with \"OK\"", "end mouseUp"), "Home");

		// plain ASCII: the text cannot tell, the caller's language decides
		expect(StackTextEncoding.ROMAN, StackTextEncoding.ROMAN, Arrays.asList("on mouseUp", "  go next", "end mouseUp"), "Home");
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.JAPANESE, Arrays.asList("on mouseUp", "  go next", "end mouseUp"), "Home");

		// ... unless the font table or the file name says
		check(StackEncodingDetector.fromFontNames(Arrays.asList("Chicago", "Osaka"))==StackTextEncoding.JAPANESE, "Osaka is Japanese");
		check(StackEncodingDetector.fromFontNames(Arrays.asList("Geneva", "Seoul"))==StackTextEncoding.KOREAN, "Seoul is Korean");
		check(StackEncodingDetector.fromFontNames(Arrays.asList("Geneva", "Times"))==null, "Geneva and Times say nothing");
		check(StackEncodingDetector.fromFileName("ホバリングワッフル")==StackTextEncoding.JAPANESE, "a katakana file name is Japanese");
		check(StackEncodingDetector.fromFileName("Spy!™ v1.0")==null, "™ in a file name says nothing");
		byte[] ascii = stack(StackTextEncoding.ROMAN, Arrays.asList("on mouseUp", "end mouseUp"), "Home");
		check(StackEncodingDetector.detect(ascii, null, "らくがき帳", StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,
			"an ASCII stack with a Japanese file name is Japanese");
		// a HyperCard 1.x file (format 8) with no version written is English, whatever the caller's language
		byte[] v1 = ascii.clone();
		v1[0x10] = 0; v1[0x11] = 0; v1[0x12] = 0; v1[0x13] = 8;
		Arrays.fill(v1, 0x60, 0x70, (byte)0);
		check(StackEncodingDetector.detect(v1, null, "Inigo Gets Out", StackTextEncoding.JAPANESE)==StackTextEncoding.ROMAN,
			"an ASCII HyperCard 1.x stack without a version is Roman");
		byte[] v2 = ascii.clone();
		Arrays.fill(v2, 0x60, 0x70, (byte)0);
		check(StackEncodingDetector.detect(v2, null, "x", StackTextEncoding.JAPANESE)==StackTextEncoding.JAPANESE,
			"an ASCII 2.x stack without a version still takes the caller's language");
		// a MacBinary header's file name is text in the stack's encoding too
		byte[] name = StackTextEncoding.JAPANESE.encode("ゲーム");
		check(StackEncodingDetector.detect(ascii, Collections.singletonList(name), "game.bin", StackTextEncoding.ROMAN)==StackTextEncoding.JAPANESE,
			"a Japanese MacBinary name makes an ASCII stack Japanese");

		// decorative lines and character tables are cut out before scoring
		byte[] line = StackEncodingDetector.withoutRepeats(new byte[]{'a', (byte)0xB0, (byte)0xB0, (byte)0xB0, (byte)0xB0, 'b'}, 0, 6);
		check(Arrays.equals(line, new byte[]{'a', ' ', 'b'}), "a run of ∞ becomes a space: "+Arrays.toString(line));
		byte[] table = StackEncodingDetector.withoutRepeats(new byte[]{(byte)0x80, (byte)0x81, (byte)0x82, (byte)0x83, 'x'}, 0, 5);
		check(Arrays.equals(table, new byte[]{' ', 'x'}), "a run of consecutive bytes becomes a space: "+Arrays.toString(table));
		// ...but not ャ before another katakana (83 83 83 89): ColorDemo's "--キャラ" was cut to a stray lead byte and read as Roman
		byte[] kana = StackTextEncoding.JAPANESE.encode("--キャラ");
		check(Arrays.equals(StackEncodingDetector.withoutRepeats(kana, 0, kana.length), kana), "キャラ is kept");
		expect(StackTextEncoding.JAPANESE, StackTextEncoding.ROMAN, Arrays.asList(
			"on MAIN", "  PgColorX \"New\", 0, \"512,342\" --画面転送用", "  PgColorX \"New\", 2, \"160,160\" --キャラ", "end MAIN"),
			"MAIN");

		// -Dhz.stackencoding still pins it
		System.setProperty("hz.stackencoding", "greek");
		try {
			check(StackEncodingDetector.detect(ascii, null, "x", StackTextEncoding.ROMAN)==StackTextEncoding.GREEK, "hz.stackencoding pins the encoding");
		} finally {
			System.clearProperty("hz.stackencoding");
		}

		if(failures>0){ System.out.println(failures+" failure(s)"); System.exit(1); }
		System.out.println("StackEncodingDetectorTest passed");
	}

	static void expect(StackTextEncoding expected, StackTextEncoding fallback, List<String> script, String... cardNames) throws Exception {
		byte[] data = stack(expected, script, cardNames);
		StackTextEncoding got = StackEncodingDetector.detect(data, null, "stack", fallback);
		check(got==expected, expected+" stack "+Arrays.toString(cardNames)+" (fallback "+fallback+") detected as "+got);
	}

	/** A data fork in {@code encoding}: the stack script and named cards on one background. */
	static byte[] stack(StackTextEncoding encoding, List<String> script, String... cardNames) throws Exception {
		OStack s = new OStack(null);
		s.name = "Test"; s.width = 512; s.height = 342;
		s.legacyTextEncoding = encoding;
		s.scriptList = new ArrayList<String>(script);
		OBackground bg = new OBackground(s);
		bg.id = 0x0902; s.bgCacheList.add(bg);
		for(int i=0; i<cardNames.length; i++){
			OCard card = new OCard(s);
			card.id = 0x0801+i; card.bgid = bg.id; card.name = cardNames[i];
			s.cardIdList.add(card.id);
		}
		s.firstCard = 0x0801; s.firstBg = bg.id;
		return HCExport.exportDataFork(s, encoding);
	}
}
