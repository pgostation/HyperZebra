import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Translation of a HyperZebra stack (StackTranslation) with FakeTranslateHelper: "Resource Translation…" of a folder stack
 * read from disk puts its button names, pop-up choices and field lines (card fields, shared and per-card background
 * field text) in the cache and nothing else; the stack then shows them translated line by line, with the styles at the
 * lines' starts, clicks mapped back into the same line of the field's own text, texts not translated yet coming later,
 * and the originals again when it is switched off. The stack's own data never changes. A translation that would run out
 * of its field is drawn smaller (painted only with a display).
 */
public class StackTranslationTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void add(OCardBase owner,OObject part){
		owner.partsList.add(part);
		if(part instanceof OButton)owner.btnList.add((OButton)part);else owner.fldList.add((OField)part);
	}

	static int styleAt(List<styleClass> styles,int position){
		int id=-1;
		for(styleClass sc:styles)if(sc.textPosition<=position)id=sc.styleId;
		return id;
	}

	static void run() throws Exception {
		File dir=java.nio.file.Files.createTempDirectory("hz-stack-translate").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		System.setProperty("hz.translate.helper",App68kTranslationTest.fakeHelper(dir).getPath());
		System.setProperty("hz.translate.nocache","true");
		System.setProperty("hz.translate.stack","ja");

		// a stack: a card with a button, a hidden-name button, a pop-up and a styled field; a background with a shared
		// field and a field whose text is the card's own
		File folder=new File(dir,"Tour.hzb");
		check(folder.mkdir(),"stack folder made");
		OStack stack=new OStack(null);
		stack.scriptList=new ArrayList<String>();
		stack.file=new File(folder,"_stack.xml");stack.path=stack.file.getPath();
		OCard card=new OCard(stack);
		card.id=1;
		card.bg=new OBackground(stack);
		card.bg.id=card.bgid=10;
		stack.bgCacheList.add(card.bg);
		stack.AddNewCard(card.id);
		OButton next=new OButton(card,2);next.name="Visit Lighthouse";add(card,next);
		OButton hidden=new OButton(card,3);hidden.name="Secret Spot";hidden.showName=false;add(card,hidden);
		OButton popup=new OButton(card,4);popup.name="Colour";popup.style=8;popup.setText("Red\nDeep Blue");add(card,popup);
		OField body=new OField(card,5);add(card,body);
		body.setText("Hello world\n\nSecond line here");
		body.styleList=new ArrayList<styleClass>();
		body.styleList.add(new styleClass(0,5));
		body.styleList.add(new styleClass(6,7));
		OField shared=new OField(card.bg,6);shared.sharedText=true;add(card.bg,shared);
		shared.setText("Shared heading");
		OField own=new OField(card.bg,7);add(card.bg,own);
		card.bgfldList.add(new OBgFieldData(card,"",7));
		card.bgfldList.get(0).text="Card one notes";
		// the dialogs its scripts open: prompts and button names written out are translated ahead; a prompt put together
		// at run time, ask's default text and answer program are not
		next.scriptList=new ArrayList<String>(List.of(
			"on mouseUp",
			"  answer \"Shall we sail today?\" with \"Not Yet\" or \"Set Sail\" -- asks first",
			"  if x then answer \"Line one here\" & return & \"Line two here\"",
			"  answer \"Score: \" & x",
			"  ask \"What is your name?\" with \"Captain Nemo\"",
			"  answer program \"Pick a partner\"",
			"  answer file \"Choose a chart\" of type \"TEXT\"",
			"  answer \"Long voyage\" && \u00AC",
			"    \"ahead of us\"",
			"  put \"answer\" into y",
			"end mouseUp"));
		XMLwrite.writeOnce(stack);
		check(stack.file.isFile(),"the stack is saved");
		check(StackTranslation.isStackFile(folder),"a folder stack can be translated ahead");

		// translating ahead reads the stack from its folder
		Translation.Ahead ahead=StackTranslation.ahead(folder);
		check("en".equals(ahead.from)&&"ja".equals(ahead.to),"the stack's language was found (en -> ja)");
		long until=System.currentTimeMillis()+60_000;
		while(ahead.translator.waiting()>0&&System.currentTimeMillis()<until)Thread.sleep(50);
		check(ahead.translator.waiting()==0,"every text came back ("+ahead.sent+" sent)");
		Map<String,String> cache=Translation.cache("en","ja",Translation.ENGINE_TRANSLATION);
		check("訳:Visit Lighthouse".equals(cache.get("U\tVisit Lighthouse")),"a button name is in the cache");
		check(!cache.containsKey("U\tSecret Spot"),"a name the button does not show is not translated");
		check("訳:Deep Blue".equals(cache.get("M\tDeep Blue")),"a pop-up choice is in the cache");
		check("訳:Second line here".equals(cache.get("T\tSecond line here")),"a field's line is in the cache");
		check(cache.containsKey("T\tShared heading"),"a shared background field is in the cache");
		check(cache.containsKey("T\tCard one notes"),"the card's own text of a background field is in the cache");
		check(StackTranslation.ahead(folder).sent==0,"a second run has nothing left to send");
		check("訳:Shall we sail today?".equals(cache.get("U\tShall we sail today?")),"an answer prompt of a script is in the cache");
		check(cache.containsKey("U\tNot Yet")&&cache.containsKey("U\tSet Sail"),"answer's button names are in the cache");
		check(cache.containsKey("U\tLine one here")&&cache.containsKey("U\tLine two here"),"a prompt joined with return: each line in the cache");
		check(cache.containsKey("U\tWhat is your name?"),"an ask prompt is in the cache");
		check(cache.containsKey("U\tChoose a chart"),"an answer file prompt is in the cache");
		check(cache.containsKey("U\tLong voyage ahead of us"),"a prompt continued with ¬ is in the cache");
		check(!cache.containsKey("U\tCaptain Nemo"),"ask's default text (typed over) is not translated");
		check(!cache.containsKey("U\tPick a partner"),"answer program is not translated");
		check(!cache.containsKey("U\tScore:")&&!cache.containsKey("U\tScore: "),"a prompt put together at run time is not translated ahead");

		// the dialogs show the translations; the button names (it) and the prompt stay the script's
		StackTranslation.Dialog dialog=new StackTranslation.Dialog(stack);
		check("訳:Shall we sail today?".equals(dialog.prompt("Shall we sail today?")),"answer shows its prompt translated");
		check("訳:Line one here\r訳:Line two here".equals(dialog.prompt("Line one here\rLine two here")),"a prompt is translated line by line, returns kept");
		check("訳:Set Sail".equals(dialog.button("Set Sail")),"answer shows its button's name translated");
		String alive="Ahoy there sailor";
		check(alive.equals(dialog.prompt(alive)),"a prompt not translated yet is shown as it is");
		java.util.concurrent.CountDownLatch came=new java.util.concurrent.CountDownLatch(1);
		javax.swing.Timer following=dialog.follow(()->{if(!dialog.prompt(alive).equals(alive))came.countDown();});
		check(following!=null,"the dialog follows the translations while it is open");
		check(came.await(30,java.util.concurrent.TimeUnit.SECONDS),"the open dialog is told when its prompt's translation arrives");
		following.stop();
		check("訳:Ahoy there sailor".equals(dialog.prompt(alive)),"then it shows the translation");
		check(new StackTranslation.Dialog(null).follow(()->{})==null,"no stack: nothing to follow");

		// shown translated: the names and lines, never the data
		check("訳:Visit Lighthouse".equals(StackTranslation.buttonName(next,next.name)),"the button shows its translation");
		check("Visit Lighthouse".equals(next.name),"the button's name stays as it is");
		check("訳:Red".equals(StackTranslation.popupItem(popup,"Red")),"a pop-up choice shows its translation");
		StackTranslation.Shown shown=StackTranslation.field(body,body.getText());
		check(shown!=null&&"訳:Hello world\n\n訳:Second line here".equals(shown.text),"the field shows each line translated, returns kept: "+(shown==null?null:shown.text));
		check("Hello world\n\nSecond line here".equals(body.getText()),"the field's text stays as it is");
		int third=shown.text.indexOf("訳:Second");
		int at=shown.original(third+5);
		check(at>="Hello world\n\n".length()&&at<body.getText().length(),"a click on the third line shown is in the third line of the text ("+at+")");
		check(shown.original(shown.text.indexOf('\n'))=="Hello world".length(),"a click at a line's end is that line's end");
		check(styleAt(shown.styles,0)==5&&styleAt(shown.styles,third-1)==7&&styleAt(shown.styles,third+4)==7&&shown.styles.size()==2,
			"a translated line takes the style at its start (the first line all style 5, from the empty line on style 7)");
		check(StackTranslation.field(body,body.getText())==shown,"the field's lines are worked out once until translations arrive");

		// a text not translated yet: shown as it is, then translated when it comes
		body.setText("A sentence nobody translated");
		check(StackTranslation.field(body,body.getText())==null,"a new text is shown as it is at first");
		until=System.currentTimeMillis()+30_000;
		StackTranslation.Shown later=null;
		while(later==null&&System.currentTimeMillis()<until){Thread.sleep(50);later=StackTranslation.field(body,body.getText());}
		check(later!=null&&"訳:A sentence nobody translated".equals(later.text),"its translation is shown when it arrives");

		// switched off: the originals
		System.clearProperty("hz.translate.stack");
		TranslationSettings.translateTo68k="ja"; // the target of the settings (the user's own preference otherwise)
		StackTranslation.setOn(folder,false);
		check("Visit Lighthouse".equals(StackTranslation.buttonName(next,next.name)),"switched off, the button shows its name");
		check(StackTranslation.field(body,body.getText())==null,"switched off, the field shows its text");
		StackTranslation.setOn(folder,true);
		check(StackTranslation.isOn(folder)&&StackTranslation.isOn(stack.file),"switched on again, for the folder and its _stack.xml alike");
		until=System.currentTimeMillis()+10_000;
		while(StackTranslation.buttonName(next,next.name).equals("Visit Lighthouse")&&System.currentTimeMillis()<until)Thread.sleep(50);
		check("訳:Visit Lighthouse".equals(StackTranslation.buttonName(next,next.name)),"switched on, the translation is back");

		List<Translation.ProgramText> texts=StackTranslation.stackTexts(stack);
		for(Translation.ProgramText g:texts)if(g.kind==Translation.Kind.TEXT)check(!g.joinWrapped,"field lines are paragraphs: never joined as hand-wrapped lines");

		if(!java.awt.GraphicsEnvironment.isHeadless())fitShrink(stack,card);
	}

	/** A translation that would run out of its field is drawn smaller, as little as makes it fit; only the lines the field's own text shows need to fit. */
	static void fitShrink(OStack stack,OCard card) throws Exception {
		PCARD saved=PCARD.pc;
		PCARD.pc=new PCARD();
		try{
			stack.curCard=card;stack.width=512;stack.height=342;stack.rsrc=new Rsrc(stack);
			HZ.setStack(stack);
			HZ.setIntl(new International("English"));
			PCARD.pc.mainPane=new MyPanel(PCARD.pc);
			String line="Harbour lights tonight";
			java.awt.image.BufferedImage im=new java.awt.image.BufferedImage(300,60,java.awt.image.BufferedImage.TYPE_INT_RGB);
			java.awt.Graphics2D mg=im.createGraphics();
			int width=mg.getFontMetrics(OObject.stackFont("Geneva",0,12)).stringWidth(line)+7+4; // the line fits, "訳:" + it does not
			mg.dispose();
			OField fits=fitField(card,21,width,line);
			OField hides=fitField(card,22,width,line+"\nMore of it below");
			OField wide=fitField(card,23,width,line);wide.dontWrap=true;
			OField tight=fitField(card,24,width-6,line); // the original wraps by a few pixels here: host fonts are wider
			OField deep=fitField(card,25,width,line+"\nMore and more and more and more and more and more"); // its second line runs out after a row
			deep.height=40;deep.fld.setSize(width,40);
			long until=System.currentTimeMillis()+30_000;
			while((StackTranslation.field(fits,fits.getText())==null||StackTranslation.field(hides,hides.getText())==null)&&System.currentTimeMillis()<until)Thread.sleep(50);
			check(StackTranslation.field(fits,fits.getText())!=null&&StackTranslation.field(hides,hides.getText())!=null,"the fields' translations came");
			for(OField f:new OField[]{fits,hides,wide,tight,deep}){
				java.awt.Graphics2D g=im.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,300,60);f.fld.paint(g);g.dispose();
			}
			check(fits.fld.fitShrink>0&&fits.fld.fitShrink<=12-MyTextArea.fitMinSize(12),"a translation that wraps past the bottom is drawn smaller: "+fits.fld.fitShrink+" points less");
			check(wide.fld.fitShrink>0,"a translation wider than a field that does not wrap is drawn smaller: "+wide.fld.fitShrink+" points less");
			check(hides.fld.fitShrink==fits.fld.fitShrink,"a line the field's own text hides below its bottom stays hidden: the lines shown are fitted alone ("+hides.fld.fitShrink+")");
			check(tight.fld.fitShrink>0,"a field whose own text runs out by a few pixels is not taken for one that hides text: "+tight.fld.fitShrink+" points less");
			check(deep.fld.fitShrink>0&&deep.fld.fitShrink<12-MyTextArea.fitMinSize(12),"a line cut after its first row: the translation shows the lines before it and its first row, not all of it ("+deep.fld.fitShrink+")");
			StackTranslation.setOn(new File(stack.path).getParentFile(),false);
			java.awt.Graphics2D g=im.createGraphics();fits.fld.paint(g);g.dispose();
			check(fits.fld.fitShrink==0,"switched off: the field's own size");
			StackTranslation.setOn(new File(stack.path).getParentFile(),true);
		}finally{
			PCARD.pc.mainPane.removeAll();
			PCARD.pc=saved;
		}
	}
	static OField fitField(OCard card,int id,int width,String text){
		OField f=new OField(card,id);f.style=3;f.left=0;f.top=0;f.width=width;f.height=22;f.textFont="Geneva";f.textSize=12;
		add(card,f);f.setTextInternal(text);
		OField.buildOField(f);f.fld.setSize(width,22);
		return f;
	}
}
