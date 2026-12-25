import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.List;
import java.util.Map;

/**
 * Translation of what a program shows (VMTranslation), with FakeTranslateHelper standing in for the macOS translators:
 * the pieces (text pieces, the standard-term glossary, wrapping, the editor heuristic, the cache file format), then a
 * program with a menu, a WIND window it draws a sentence into, and a modeless dialog with static text, a button and an
 * edit text. Menus, the resource window title, the drawn sentence, the static text and the button come out translated;
 * the edit text (the user's) and the window title the program made up are never even sent to the translator.
 * Run with a display.
 */
public class App68kTranslationTest {
	static final String SENTENCE="The quick brown fox jumps over the lazy dog.",QUESTION="Do you want to save the changes?",TYPED="Hello world";

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e);                        // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);                 // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);                        // _InitDialogs(nil); _InitCursor
		a.w(0x598f,0x3f3c,0x0001);a.peaPc("fileTitle");a.w(0xa931); // NewMenu(1,"File")
		a.w(0x2b5f,0xff50);                               // -> -176(A5)
		a.w(0x2f2d,0xff50);a.peaPc("items");a.w(0xa933);  // AppendMenu
		a.w(0x2f2d,0xff50,0x4267,0xa935,0xa937);          // InsertMenu(menu,0); DrawMenuBar
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa9bd); // GetNewWindow(128,nil,-1)
		a.w(0x2b5f,0xff54);                               // window -> -172(A5)
		a.w(0x598f,0x3f3c,0x0081,0x42a7,0x2f3c,0xffff,0xffff,0xa97c); // GetNewDialog(129,nil,-1): modeless
		a.w(0x2b5f,0xff5c);                               // dialog -> -164(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x548f); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4267,0x486d,0xff60,0xa97f,0x4a17,0x548f);a.branch(0x66,"dialog"); // IsDialogEvent(&event)
		a.w(0x302d,0xff60,0x0c40,0x0006);a.branch(0x66,"loop");      // an update
		a.w(0x202d,0xff62,0xb0ad,0xff54);a.branch(0x66,"loop");      // of the window
		a.w(0x2f2d,0xff54,0xa922,0x2f2d,0xff54,0xa873);              // BeginUpdate; SetPort
		a.w(0x3f3c,10,0x3f3c,30,0xa893);a.peaPc("sentence");a.w(0xa884); // MoveTo(10,30); DrawString
		a.w(0x2f2d,0xff54,0xa923);a.branch(0x60,"loop");             // EndUpdate
		a.label("dialog");
		a.w(0x4267,0x486d,0xff60,0x486d,0xff4c,0x486d,0xff58,0xa980,0x548f);a.branch(0x60,"loop"); // DialogSelect
		a.label("fileTitle");a.pstr("File");
		a.label("items");a.pstr("Open...;Frobnicate the Widgets;Quit/Q");
		a.label("sentence");a.pstr(SENTENCE);
		return a.assemble();
	}

	static final String STORY="Once upon a time there was a small kingdom by the sea.";
	/**
	 * A program that draws its story once into an offscreen world as soon as it starts (before its language is known), copies
	 * the world to its window and then only polls Button() - no event call, no update handling (ウルティメイト・スペル's prologue).
	 */
	static byte[] offscreenCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0000,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, documentProc)
		a.w(0x2b5f,0xff5c,0x2f2d,0xff5c,0xa873);         // window -> -164(A5); SetPort
		a.w(0x4267,0x486d,0xff4c,0x3f3c,0x0020);a.peaPc("wbounds");a.w(0x42a7,0x42a7,0x42a7,0x7000,0xab1d,0x548f); // NewGWorld(&world,32,&wbounds,nil,nil,0)
		a.w(0x2f2d,0xff4c,0x42a7,0x7006,0xab1d);         // SetGWorld(world,nil)
		a.peaPc("wbounds");a.w(0xa8a3);                  // EraseRect
		a.w(0x3f3c,10,0x3f3c,30,0xa893);a.peaPc("story");a.w(0xa884); // MoveTo(10,30); DrawString
		a.w(0x2f2d,0xff5c,0x42a7,0x7006,0xab1d);         // SetGWorld(window,nil)
		a.w(0x202d,0xff4c,0x5480,0x2f00,0x202d,0xff5c,0x5480,0x2f00); // CopyBits(&world->portBits,&window->portBits,
		a.peaPc("wbounds");a.peaPc("wbounds");a.w(0x3f3c,0x0000,0x42a7,0xa8ec); //   &wbounds,&wbounds,srcCopy,nil)
		a.label("wait");
		a.w(0x4267,0xa974,0x548f);a.branch(0x60,"wait"); // Button() for ever
		a.label("bounds");a.w(60,60,160,560);
		a.label("wbounds");a.w(0,0,100,500);
		a.label("title");a.pstr("Story");
		a.label("story");a.pstr(STORY);
		return a.assemble();
	}
	static File buildOffscreenApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,offscreenCode()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}
	/** The window's pixels where the story is. */
	static int[] storyPixels(MacApp68k p,int record) throws Exception {
		int[] out=new int[480*24];
		for(int y=0;y<24;y++)for(int x=0;x<480;x++)out[y*480+x]=TestPixels.rgb(p,record,10+x,14+y);
		return out;
	}

	static byte[] wind(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		for(int v:new int[]{60,40,200,460,0,0x0100,0,0,0})App68kDialogTest.word(o,v);
		byte[] t=App68kDialogTest.pstr("Information");o.write(t,0,t.length);
		return o.toByteArray();
	}
	static byte[] dlog(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		for(int v:new int[]{240,40,400,460,0,0x0100,0,0,0,129})App68kDialogTest.word(o,v);
		byte[] t=App68kDialogTest.pstr("Options");o.write(t,0,t.length);o.write(0);
		return o.toByteArray();
	}
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();App68kDialogTest.word(o,2);
		item(o,10,10,50,400,8+128,QUESTION);
		item(o,60,10,80,90,4,"Cancel");
		item(o,100,10,116,300,16,TYPED);
		return o.toByteArray();
	}
	private static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,String text){
		byte[] p=App68kDialogTest.pstr(text);App68kDialogTest.item(o,top,left,bottom,right,type,java.util.Arrays.copyOfRange(p,1,p.length));
	}

	static File buildApplication(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WIND"),128,null,0,wind()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),129,null,0,dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),129,null,0,ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		return file;
	}

	/** An executable that runs FakeTranslateHelper with this JVM and class path. */
	static File fakeHelper(File dir) throws Exception {
		File script=new File(dir,"fake-hz-translate");
		String javaExe=new File(System.getProperty("java.home"),"bin/java").getPath();
		java.nio.file.Files.writeString(script.toPath(),"#!/bin/sh\nexec '"+javaExe+"' -cp '"+System.getProperty("java.class.path")+"' FakeTranslateHelper\n");
		if(!script.setExecutable(true))throw new AssertionError("cannot make "+script+" executable");
		return script;
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // the AWT threads would keep a failed run alive
		System.exit(0);
	}

	static void pieces(){
		check(Translation.Piece.of("  Open  ").core.equals("Open")&&Translation.Piece.of("  Open  ").wrap("開く").equals("  開く  "),"spaces around a text are kept");
		check(Translation.Piece.of("12:30")==null&&Translation.Piece.of("x")==null&&Translation.Piece.of("Q:")==null,"numbers and single letters are not translated");
		check(Translation.Piece.of("終了")!=null,"two kanji are text");
		check("終了".equals(Translation.Glossary.lookup("en","ja","Quit",Translation.Kind.MENU)),"the glossary has Mac OS's own words (Quit, not 辞める)");
		check("別名で保存...".equals(Translation.Glossary.lookup("en","ja","Save As...",Translation.Kind.MENU)),"three dots stay three dots");
		check("Undo".equals(Translation.Glossary.lookup("ja","en","取り消す",Translation.Kind.MENU)),"the glossary works from Japanese too");
		check("終了".equals(Translation.Glossary.lookup("en","ja","Quit",Translation.Kind.TEXT))&&Translation.Glossary.lookup("en","ja","Quit now",Translation.Kind.TEXT)==null,"a drawn run that is a whole standard word takes it; longer text is not replaced word by word");
		check(Translation.cleanup("Browse Folder…","フォルダを閲覧...").equals("フォルダを閲覧…"),"three dots become the original's ellipsis");
		check("Beenden".equals(Translation.Glossary.lookup("en","de","Quit",Translation.Kind.MENU))&&"Abbrechen".equals(Translation.Glossary.lookup("en","de","Cancel",Translation.Kind.UI)),"German has Mac OS's words (Beenden, Abbrechen)");
		check("Quitter".equals(Translation.Glossary.lookup("de","fr","Beenden",Translation.Kind.MENU))&&"終了".equals(Translation.Glossary.lookup("fr","ja","Quitter",Translation.Kind.MENU)),"the glossary goes between any two of its languages");
		check(Translation.cleanup("Open…","開く").equals("開く…"),"a lost ellipsis comes back");
		check(Translation.cleanup("Lemke Software\nGermany","レムケソフトウェア\n\nドイツ").equals("レムケソフトウェア\nドイツ")&&Translation.cleanup("One.\n\nTwo.","一。\n\n二。").equals("一。\n\n二。"),"no blank lines the original does not have");
		java.awt.Font font=new java.awt.Font(java.awt.Font.SANS_SERIF,java.awt.Font.PLAIN,12);
		List<String> lines=VMTranslation.wrap("この書類を開くのに十分なメモリがありません。",font,80);
		check(lines.size()>1&&!lines.get(1).startsWith("。")&&String.join("",lines).equals("この書類を開くのに十分なメモリがありません。"),"Japanese wraps between characters, never before 。: "+lines);
		lines=VMTranslation.wrap("one two three four five six",font,60);
		check(lines.size()>1&&!lines.get(0).endsWith(" ")&&!lines.get(1).startsWith(" "),"English wraps at spaces: "+lines);

		check("Score: \u0001".equals(Translation.numberTemplate("Score: 1250"))&&Translation.numberTemplate("Score")==null,"a text with numbers has a template");
		String tpl=Translation.numberTemplate("Score: 1250","スコア: 1250");
		check("スコア: \u0001".equals(tpl)&&"スコア: 7".equals(Translation.fillNumbers(tpl,"Score: 7")),"a counter's next value takes the first translation: no new request");
		check(Translation.numberTemplate("3 of 12","12個中3個")==null&&Translation.numberTemplate("Level 2","レベル12")==null,"reordered or changed numbers make no template");
		check(Translation.fillNumbers("\u0001 / \u0001","1 2 3")==null,"a template fills only the same count of numbers");
		check("prologue".equals(Translation.cleanup("プロローグ","a prologue"))&&"a prologue".equals(Translation.cleanup("A prologue","a prologue")),"a heading from Japanese has no article");
		check(Translation.Translator.continues("「おとなりのクレアちゃんのお母さん","　とお父さん。」")&&!Translation.Translator.continues("「ちがう？」","　次"),"a hand-wrapped line goes on after a full-width space until the sentence ends");
		List<String> parts=Translation.Translator.share("I know why Claire's mother and father met.",List.of("「おとなりのクレアちゃんのお母さん","とお父さん。」"));
		check(parts.size()==2&&String.join(" ",parts).equals("I know why Claire's mother and father met.")&&!parts.get(1).isEmpty(),"a joined sentence's translation is shared out at a space: "+parts);
		// a story laid out as running paragraphs: a full line that has not ended goes on in the next unless that starts a paragraph or a speech
		List<String> page=List.of("東部地方は東方異民族の流れを汲むイーハン王国が、そして北部地","方はコルネリアス王国が、それぞれ治めていた。","　長い間、４王国間は友好な関係が続いていた。","「ねぇ、お母さん。」","36「ここまで来れば大丈夫だ。それにしてもレジスタンスがあんなに","02「その必要はない。」","　");
		double widest=Translation.Translator.widest(page);
		check(widest==60&&Translation.Translator.runEnd(page,0,widest)==2,"a full line goes on in the next one: "+widest);
		check(Translation.Translator.runEnd(page,2,widest)==3&&Translation.Translator.runEnd(page,3,widest)==4&&Translation.Translator.runEnd(page,4,widest)==5&&Translation.Translator.runEnd(page,6,widest)==7,"a line that ended, a speech and a speaker's line stand alone; an empty line goes on with nothing");
		check(Translation.Translator.runEnd(List.of("ゴブリン","帝国ナイト","ハイランダー"),0,10)==1,"a list of names is not a paragraph");
		parts=Translation.Translator.share("Fulmoon and Ihan also resisted desperately, but they could barely protect their own territory.",List.of("フルムーンとイーハンも必死で抵抗したが、自分たちの領土を守","るのが精一杯であった。"));
		check(parts.size()==2&&Translation.Translator.columns(parts.get(0))<=60&&Translation.Translator.columns(parts.get(1))<=60,"a paragraph's translation fills its lines as wide as the longest, the short last line too: "+parts);
		parts=Translation.Translator.share("one two three four five six seven eight nine ten eleven twelve thirteen fourteen",3,20);
		check(parts.size()==3&&String.join(" ",parts).equals("one two three four five six seven eight nine ten eleven twelve thirteen fourteen")&&Math.abs(Translation.Translator.columns(parts.get(0))-Translation.Translator.columns(parts.get(1)))<12,"too long for its lines, it takes them all alike, wider: "+parts);
		Translation.Translator t=new Translation.Translator(new Translation.Config(true,"en","ja",Translation.ENGINE_TRANSLATION),null,null);
		t.typed('h');t.typed('e');
		check(t.typedInto("Then hello")&&!t.typedInto("eh?")&&!t.typedInto("Lives: 3"),"an editor's echo is the last two typed characters side by side");
		check(t.markEditable(0x1000)&&!t.markEditable(0x1000)&&t.editable(0x1000),"a port marked once stays an editing port");
	}

	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		System.setProperty("hz.translate.helper",fakeHelper(dir).getPath());
		System.setProperty("hz.translate.nocache","true");
		System.setProperty("hz68k.translate","ja");
		System.setProperty("hz68k.translate.live","true"); // live translation is off unless asked for (programs use their translated resources)
		pieces();

		check(Translation.unavailableReason()==null,"the fake helper makes translation available");
		MacApp68k p=App68kCloseBoxTest.launch(buildApplication(new File(dir,"TranslationApp")));
		long deadline=System.currentTimeMillis()+15000;
		Map<String,String> cache=Translation.cache("en","ja",Translation.ENGINE_TRANSLATION);
		while(System.currentTimeMillis()<deadline&&(!cache.containsKey("T\t"+SENTENCE)||!cache.containsKey("U\t"+QUESTION)||VMTranslation.drawn.get()<2))Thread.sleep(100);
		Thread.sleep(1500); // the redraw after the translations arrived
		check("en".equals(p.translator.from()),"the program's language was found: "+p.translator.from());
		check(("訳:"+SENTENCE).equals(cache.get("T\t"+SENTENCE)),"the drawn sentence was translated: "+cache+" drawn "+VMTranslation.drawn.get());
		check(("訳:"+QUESTION).equals(cache.get("U\t"+QUESTION)),"the static text was translated");
		check(cache.containsKey("U\tInformation"),"the WIND title was translated");
		check(cache.containsKey("M\tFrobnicate the Widgets"),"a menu item outside the glossary was translated");
		check(!cache.containsKey("M\tFile")&&!cache.containsKey("M\tQuit")&&!cache.containsKey("U\tCancel"),"standard words come from the glossary, not the translator");
		for(String k:cache.keySet())check(!k.endsWith(TYPED),"the edit text was never sent: "+k);
		check(VMTranslation.drawn.get()>=2,"translations were drawn into the program's ports: "+VMTranslation.drawn.get());

		// the host shows the translations: the menu bar and the WIND window's title bar
		WindowManager68k.Window info=null;
		synchronized(p.toolbox.windows){for(WindowManager68k.Window w:p.toolbox.windows.order)if("Information".equals(w.title))info=w;}
		check(info!=null&&"訳:Information".equals(info.shownTitle),"the host title bar shows the translated WIND title: "+(info==null?null:info.shownTitle));
		final String[] menu=new String[3];
		final MacAppHost.HostWindow hw=MacAppHost.of(p).window(info.record);
		javax.swing.SwingUtilities.invokeAndWait(()->{
			javax.swing.JMenuBar bar=hw.frame!=null?hw.frame.getJMenuBar():null;
			if(bar==null)return;
			for(int i=0;i<bar.getMenuCount();i++){javax.swing.JMenu m=bar.getMenu(i);if(m!=null&&m.getText().equals("ファイル")){menu[0]=m.getText();menu[1]=m.getItem(0).getText();menu[2]=m.getItem(2).getText();}}
		});
		check("ファイル".equals(menu[0])&&"開く...".equals(menu[1])&&"終了".equals(menu[2]),"the host menu shows the glossary words: "+java.util.Arrays.toString(menu));

		// turned off: the program shows its own texts again
		System.setProperty("hz68k.translate","off");
		p.translationChanged();
		check(p.translator==null,"translation off: no translator");
		Thread.sleep(1200);
		check("Information".equals(info.shownTitle),"translation off: the title is the program's again");

		// A program that never draws its text again: the translation goes into its offscreen world and on to the window.
		// It has no resource strings, so its language is its System's: English here, not HyperZebra's language from the
		// user's preferences (macOS Java Preferences are not isolated by test.sh's scratch home; Japanese made it ja -> ja)
		System.setProperty("hz68k.language","English");
		System.setProperty("hz68k.translate","off");
		MacApp68k plain=App68kCloseBoxTest.launch(buildOffscreenApplication(new File(dir,"OffscreenPlain")));
		int[] original=storyPixels(plain,plain.toolbox.windows.order.get(0).record);
		plain.forceQuit();
		System.setProperty("hz68k.translate","ja");
		int replacedBefore=VMTranslation.replacedInPlace.get(),copiedBefore=VMTranslation.copiedOn.get();
		MacApp68k story=App68kCloseBoxTest.launch(buildOffscreenApplication(new File(dir,"OffscreenStory")));
		deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&VMTranslation.copiedOn.get()==copiedBefore)Thread.sleep(100);
		Thread.sleep(500);
		check(VMTranslation.replacedInPlace.get()>replacedBefore,"the story drawn before the language was known was replaced in the offscreen world");
		check(VMTranslation.copiedOn.get()>copiedBefore,"and copied on to the window the program copied the world to");
		check(!java.util.Arrays.equals(original,storyPixels(story,story.toolbox.windows.order.get(0).record)),"the window shows the translation, not the original");
		System.out.println("68K translation test passed.");
	}
}
