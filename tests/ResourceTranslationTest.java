import java.awt.Font;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A program's translated resources (ResourceTranslation) made by translating it ahead with FakeTranslateHelper ("訳:" +
 * the text): menus, string lists, window and dialog titles and dialog items rewritten in Shift-JIS, a button widened and
 * a static text made taller with the dialog around it; file-name strings, edit text and placeholders kept; the program
 * file untouched; laid over the program's resources in memory at launch, written back to its file as the originals,
 * skipped where the program changed a resource since; and a launched program runs under a Japanese System with them,
 * its live translation leaving the translated texts alone.
 */
public class ResourceTranslationTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static final int MENU=ResourceFile68k.fourcc("MENU"),STRS=ResourceFile68k.fourcc("STR#"),DITL=ResourceFile68k.fourcc("DITL"),DLOG=ResourceFile68k.fourcc("DLOG"),WIND=ResourceFile68k.fourcc("WIND");
	static final String SENTENCE="Do you want to proceed with all of the changes now?",GO="Proceed",STOP="Hold Off";

	static void run() throws Exception {
		File dir=java.nio.file.Files.createTempDirectory("hz-restrans").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		System.setProperty("hz.translate.helper",App68kTranslationTest.fakeHelper(dir).getPath());
		System.setProperty("hz.translate.nocache","true");
		System.setProperty("hz68k.translate","ja");
		System.setProperty("hz68k.language","English"); // the program's own System: a U.S. one (the translation needs a Japanese one)
		File folder=new File(dir,"Program");folder.mkdirs();
		File app=App68kTranslationTest.buildApplication(new File(folder,"Resource App"));
		java.nio.file.Files.write(new File(folder,"Data File").toPath(),new byte[0]); // a file the program finds by a name in its strings
		java.nio.file.Files.write(new File(folder,"Notes…1").toPath(),new byte[0]); // ... one with a character of Mac OS Roman ($C9)

		Font font=Fonts68k.systemFont(true);
		int lineHeight;{int[] fi=Fonts68k.fontInfo(font);lineHeight=fi[0]+fi[1]+fi[3];}
		ResourceFile68k rf=ResourceFile68k.open(app);
		rf.add(new ResourceFile68k.Resource(MENU,128,null,0,menu("File","Frobnicate the Widgets","Quit")));
		rf.add(new ResourceFile68k.Resource(STRS,128,null,0,strings("Message number one for the user.","Prefs.dat","Data File","Save “^0” before closing?","Show %d items",":Folder:Data","Notes…1")));
		// an alert-like dialog: a static text exactly as wide as its sentence (one line), buttons just under it as wide as their titles
		int textRight=60+Fonts68k.width(font,SENTENCE)+6;
		int goWidth=Fonts68k.width(font,GO)+16,stopWidth=Fonts68k.width(font,STOP)+16;
		int width=Math.max(textRight,200+goWidth)+10;
		ByteArrayOutputStream d=new ByteArrayOutputStream();App68kDialogTest.word(d,3);
		item(d,30,width-10-goWidth,50,width-10,4,GO);
		item(d,30,width-20-goWidth-stopWidth,50,width-20-goWidth,4,STOP);
		item(d,10,60,10+lineHeight,textRight,8,SENTENCE);
		App68kDialogTest.item(d,26,width-14-goWidth,54,width-6,0,new byte[0]); // the default button's outline, drawn by the program around it
		rf.add(new ResourceFile68k.Resource(DITL,130,null,0,d.toByteArray()));
		ByteArrayOutputStream g=new ByteArrayOutputStream();
		for(int v:new int[]{100,100,160,100+width,1,0x0100,0,0,0,130})App68kDialogTest.word(g,v);
		byte[] t=App68kDialogTest.pstr("");g.write(t,0,t.length);g.write(0);App68kDialogTest.word(g,0x300a); // centred on the main screen
		rf.add(new ResourceFile68k.Resource(DLOG,130,null,0,g.toByteArray()));
		rf.write();
		byte[] fork=ResourceFile68k.readForkBytes(app,null);

		// translated ahead, then written as resources
		Translation.Ahead ahead=VMTranslation.ahead(app);
		long until=System.currentTimeMillis()+60_000;
		while(ahead.translator.waiting()>0&&System.currentTimeMillis()<until)Thread.sleep(50);
		check(ahead.translator.waiting()==0,"every text came back");
		ResourceTranslation.Built built=VMTranslation.makeResources(ahead);
		check(built.file!=null&&built.file.isFile()&&built.file.getParentFile().equals(ResourceTranslation.directory()),"the translated resources are a file of their own: "+built.file);
		check(Arrays.equals(fork,ResourceFile68k.readForkBytes(app,null)),"the program file is not changed");
		check(built.grown==1,"one dialog was made larger ("+built.grown+")");
		check(ResourceTranslation.languages(app).equals(List.of("ja")),"the program has translated resources in Japanese: "+ResourceTranslation.languages(app));

		ResourceFile68k tr=ResourceFile68k.openDataFork(built.file);
		StackTextEncoding sj=StackTextEncoding.JAPANESE;
		List<String> menu=texts(tr.get(MENU,128),sj);
		check(menu.equals(List.of("ファイル","訳:Frobnicate the Widgets","終了")),"the menu is in Japanese, standard words from the glossary: "+menu);
		List<String> list=texts(tr.get(STRS,128),sj);
		check(list.get(0).equals("訳:Message number one for the user."),"a string list's message is translated");
		check(list.get(1).equals("Prefs.dat")&&list.get(2).equals("Data File")&&list.get(5).equals(":Folder:Data"),"file names and paths stay as they are: "+list);
		check(list.get(6).equals("Notes…1"),"a name left as it is is written in the Japanese System's script ($C9 is ﾉ there): "+list.get(6));
		check(list.get(3).equals("訳:Save “^0” before closing?")&&list.get(4).equals("訳:Show %d items"),"texts with placeholders are translated when they keep them: "+list);
		check(texts(tr.get(WIND,128),sj).equals(List.of("訳:Information")),"the window title is translated");
		check(tr.get(DITL,129)!=null&&texts(tr.get(DITL,129),sj).equals(List.of("訳:"+App68kTranslationTest.QUESTION,"キャンセル")),"a dialog's static text and button are translated, its edit text not: "+texts(tr.get(DITL,129),sj));
		check(new String(tr.get(DITL,129).data(),"ISO-8859-1").contains(App68kTranslationTest.TYPED),"the edit text is the program's own");

		// the dialog laid out again: the button as wide as its title, the text as tall as its lines, the dialog with them
		ResourceTranslation.Ditl ditl=ResourceTranslation.Ditl.parse(tr.get(DITL,130).data());
		ResourceTranslation.Item go=ditl.items.get(0),stop=ditl.items.get(1),text=ditl.items.get(2);
		check(go.right-go.left>=Fonts68k.width(font,"訳:"+GO)+16,"the button is as wide as its translated title: "+(go.right-go.left));
		check(text.bottom-text.top>=2*lineHeight,"the static text is two lines tall: "+(text.bottom-text.top)+" for lines of "+lineHeight);
		check(go.top>=text.bottom&&stop.top>=text.bottom,"the buttons moved down below it");
		check(stop.right<=go.left&&stop.left>=0,"the buttons do not overlap");
		ResourceTranslation.Item frame=ditl.items.get(3);
		check(frame.left==go.left-4&&frame.right==go.right+4&&frame.top==go.top-4&&frame.bottom==go.bottom+4,"the user item framing the button goes with it");
		byte[] dl=tr.get(DLOG,130).data();
		int top=(short)((dl[0]&255)<<8|dl[1]&255),left=(short)((dl[2]&255)<<8|dl[3]&255),bottom=(short)((dl[4]&255)<<8|dl[5]&255),right=(short)((dl[6]&255)<<8|dl[7]&255);
		check(bottom-top>60&&go.bottom<=bottom-top&&right-left>=go.right,"the dialog grew with its items: "+(right-left)+"x"+(bottom-top));
		check((dl[dl.length-2]&255)==0x30&&(dl[dl.length-1]&255)==0x0a,"its positioning word is kept");

		// laid over the program's resources when it starts
		ResourceFile68k running=ResourceFile68k.open(app);
		byte[] menuOriginal=running.get(MENU,128).data();
		ResourceTranslation.Overlay overlay=ResourceTranslation.forLaunch(app,running,null);
		check(overlay==null,"a program whose System language is English does not use Japanese resources");
		System.clearProperty("hz68k.language");
		overlay=ResourceTranslation.forLaunch(app,running,null);
		check(overlay!=null&&"Japanese".equals(overlay.systemLanguage()),"the program runs under a Japanese System with them");
		check(overlay.texts.contains("訳:Frobnicate the Widgets")&&!overlay.texts.contains("Prefs.dat"),"the translated texts are known (the live translation leaves them alone)");
		check(texts(running.get(MENU,128),sj).get(1).equals("訳:Frobnicate the Widgets")&&Arrays.equals(running.get(MENU,128).originalData(),menuOriginal),"the program sees the translation, the original is kept beside it");
		Translation.Translator live=new Translation.Translator(VMTranslation.configFor(app),"en",null);
		live.setTranslatedAlready(overlay.texts);
		check(live.lookup(Translation.Kind.MENU,"訳:Frobnicate the Widgets")==null&&!live.awaiting(Translation.Kind.MENU,"訳:Frobnicate the Widgets"),"a translated text is not sent to the translator again");
		AppSettings off=new AppSettings();off.translatedResources=Boolean.FALSE;
		check(ResourceTranslation.forLaunch(app,ResourceFile68k.open(app),off)==null,"turned off in its settings, it runs with its own resources");

		// the program writes its file: the originals go there
		running.dirty=true;running.write();
		ResourceFile68k written=ResourceFile68k.open(app);
		int laid=0;
		for(ResourceFile68k.Resource r:written.all()){ResourceFile68k.Resource m=running.get(r.type,r.id);if(m.original!=null){laid++;check(Arrays.equals(r.data(),m.original),"written back as the original: "+ResourceFile68k.typeName(r.type)+" "+r.id);}}
		check(laid==overlay.resources&&Arrays.equals(written.get(MENU,128).data(),menuOriginal),"every translated resource went to the file as the original ("+laid+")");
		// ... unless it changed a translated resource itself: that is its own change, and its file is backed up first
		ResourceFile68k.Resource own=running.get(STRS,128);
		byte[] changed=strings("A setting the program saved");
		own.setData(changed);own.changed=true;running.dirty=true;running.write();
		check(Arrays.equals(ResourceFile68k.open(app).get(STRS,128).data(),changed),"a translated resource the program changed is written as it changed it");
		File[] backups=new File(ResourceTranslation.directory(),"Backups").listFiles();
		check(backups!=null&&backups.length==1,"the program's resources were backed up before that");
		ResourceFile68k next=ResourceFile68k.open(app);
		ResourceTranslation.Overlay later=ResourceTranslation.forLaunch(app,next,null);
		check(later!=null&&Arrays.equals(next.get(STRS,128).data(),changed)&&texts(next.get(MENU,128),sj).get(1).startsWith("訳:"),"a resource changed since it was translated is left as it is; the others are still translated");

		// launched: a Japanese System, the window title from the translated resources
		if(!java.awt.GraphicsEnvironment.isHeadless()){
			MacApp68k p=App68kCloseBoxTest.launch(app);
			check(p.translatedResources!=null&&"Japanese".equals(p.languageOverride)&&p.toolbox.encoding==StackTextEncoding.JAPANESE,"the launched program runs under a Japanese System with its translated resources");
			String title=null;
			synchronized(p.toolbox.windows){for(WindowManager68k.Window w:p.toolbox.windows.order)if(w.title!=null&&w.title.contains("Information"))title=w.title;}
			check("訳:Information".equals(title),"its window title comes from the translated WIND: "+title);
			Thread.sleep(1500);
			List<String> again=new ArrayList<String>();
			for(String k:Translation.cache("en","ja",Translation.ENGINE_TRANSLATION).keySet())if(k.contains("訳:"))again.add(k);
			check(again.isEmpty(),"no translated text was sent to the translator again: "+again);
		}
		ResourceTranslation.delete(app);
		check(ResourceTranslation.languages(app).isEmpty(),"deleted, the program has no translated resources");
		storyPage(folder);
		selfCheckedProgram(folder);
	}

	/**
	 * An English program translated by a Japanese HyperZebra (Compact Pro 1.32): its texts are read as Mac OS Roman, not in the
	 * System's Shift-JIS; font names and a month table it reads by position stay; and what it checks itself against
	 * tampering (a CRC of DLOG/DITL 301 and STR# 128 entries 6-11, keyed by its 'CPCT' signature) stays byte for byte.
	 */
	static void selfCheckedProgram(File folder) throws Exception {
		System.setProperty("hz68k.language","Japanese");
		try{
			File app=App68kTranslationTest.buildApplication(new File(folder,"Archiver App"));
			ResourceFile68k rf=ResourceFile68k.open(app);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CPCT"),0,null,0,"Archiver 1.0".getBytes("ISO-8859-1")));
			byte[] list=strings("MONACO","Copying…","JanFebMarAprMayJunJulAugSepOctNovDec","The volume “","” is full","Archiver™ 1.0","Copyright © 1991 Someone","All Rights Reserved","*","This is an UNREGISTERED copy","This copy is registered to ","Extract the files.");
			rf.add(new ResourceFile68k.Resource(STRS,128,null,0,list));
			ByteArrayOutputStream d=new ByteArrayOutputStream();App68kDialogTest.word(d,0);
			item(d,10,10,30,200,8,"Please register your copy.");
			rf.add(new ResourceFile68k.Resource(DITL,301,null,0,d.toByteArray()));
			rf.write();
			Translation.Ahead ahead=VMTranslation.ahead(app);
			check(ahead.encoding==StackTextEncoding.ROMAN,"an English program's texts are read as Mac OS Roman under a Japanese System: "+ahead.encoding);
			long until=System.currentTimeMillis()+60_000;
			while(ahead.translator.waiting()>0&&System.currentTimeMillis()<until)Thread.sleep(50);
			ResourceTranslation.Built built=VMTranslation.makeResources(ahead);
			ResourceFile68k tr=ResourceFile68k.openDataFork(built.file);
			List<String> texts=texts(tr.get(STRS,128),StackTextEncoding.JAPANESE);
			check(texts.get(1).equals("訳:Copying…")&&texts.get(3).equals("訳:The volume “"),"its ellipsis and quotes reached the translator as they are: "+texts);
			check(texts.get(0).equals("MONACO")&&texts.get(2).equals("JanFebMarAprMayJunJulAugSepOctNovDec"),"a font name and a table read by position stay: "+texts);
			check(texts.get(11).equals("訳:Extract the files."),"its other texts are translated");
			List<byte[]> before=entries(list),after=entries(tr.get(STRS,128).data());
			for(int i=5;i<=10;i++)check(Arrays.equals(before.get(i),after.get(i)),"entry "+(i+1)+", which it checks itself, keeps its bytes");
			check(tr.get(DITL,301)==null,"a dialog it checks itself is not translated");
			check(ResourceTranslation.forLaunch(app,ResourceFile68k.open(app),null)!=null,"the translated resources are used");
			Translation.Translator t=new Translation.Translator(new Translation.Config(true,"en","ja",Translation.ENGINE_TRANSLATION),"en",null);
			ResourceTranslation.Built old=ResourceTranslation.build(app,ResourceFile68k.open(app),t,StackTextEncoding.JAPANESE); // as made before: its texts read as Shift-JIS
			check(old.file!=null&&ResourceTranslation.forLaunch(app,ResourceFile68k.open(app),null)==null,"translated resources made reading its texts in the wrong script are not used");
		}finally{System.setProperty("hz68k.language","English");}
	}

	/** A Japanese story page translated into English: its paragraph laid out again over its lines and the empty ones after them. */
	static void storyPage(File folder) throws Exception {
		File story=App68kTranslationTest.buildApplication(new File(folder,"Story App"));
		String l1="　かつて、その大陸には四つの王国があり、西部地方は勇敢な騎士達の",l2="国が治めていた。",l3="36「待ってくれ。」";
		ResourceFile68k rf=ResourceFile68k.open(story);
		StackTextEncoding sj=StackTextEncoding.JAPANESE;
		rf.add(new ResourceFile68k.Resource(STRS,300,null,0,strings(sj,l1,l2,l3,"　","　")));
		rf.write();
		String paragraph="Long ago there were four kingdoms on that continent, and the western region was ruled by the country of brave knights, who were proud of their long history.";
		java.util.Map<String,String> cache=Translation.cache("ja","en",Translation.ENGINE_TRANSLATION);
		cache.put("T\t"+l1.substring(1)+l2,paragraph);
		cache.put("T\t"+l3,"36 \"Wait, please.\"");
		Translation.Translator t=new Translation.Translator(new Translation.Config(true,"ja","en",Translation.ENGINE_TRANSLATION),"ja",null);
		ResourceTranslation.Built built=ResourceTranslation.build(story,ResourceFile68k.open(story),t,sj);
		List<String> page=texts(ResourceFile68k.openDataFork(built.file).get(STRS,300),sj);
		double widest=Translation.Translator.columns(l1);
		check(page.size()==5&&page.get(0).startsWith("　Long ago")&&page.get(3).equals("36 \"Wait, please.\"")&&page.get(4).equals("　"),"the paragraph took an empty line, the speech moved down after it: "+page);
		check((page.get(0).substring(1)+" "+page.get(1)+" "+page.get(2)).equals(paragraph),"the paragraph's text is all there, in order");
		for(int i=0;i<3;i++)check(Translation.Translator.columns(page.get(i))<=widest,"its line "+i+" is no wider than the page's: "+page.get(i));
		ResourceTranslation.Overlay overlay=new ResourceTranslation.Overlay(built.file,"en",sj);
		overlay.addPage(List.of(l1,l2,l3,"　","　"),page);
		check(l1.equals(overlay.lineBox(page.get(1)))&&l1.equals(overlay.lineBox(" \"Wait, please.\"")),"a line drawn (also without its speaker's number) knows the width of the page's lines");
		check(overlay.lineBox("Something else")==null,"other texts are not lines of a page");
	}
	static byte[] strings(StackTextEncoding e,String... texts) throws Exception {
		ByteArrayOutputStream o=new ByteArrayOutputStream();App68kDialogTest.word(o,texts.length);
		for(String s:texts){byte[] b=e.encode(s);o.write(b.length);o.write(b,0,b.length);}
		return o.toByteArray();
	}

	static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,String text){
		byte[] p=App68kDialogTest.pstr(text);App68kDialogTest.item(o,top,left,bottom,right,type,Arrays.copyOfRange(p,1,p.length));
	}
	static byte[] menu(String title,String... items){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		for(int v:new int[]{128,0,0,0,0,-1,-1})App68kDialogTest.word(o,v);
		byte[] t=App68kDialogTest.pstr(title);o.write(t,0,t.length);
		for(String i:items){byte[] p=App68kDialogTest.pstr(i);o.write(p,0,p.length);o.write(new byte[4],0,4);}
		o.write(0);
		return o.toByteArray();
	}
	static byte[] strings(String... list){
		ByteArrayOutputStream o=new ByteArrayOutputStream();App68kDialogTest.word(o,list.length);
		for(String s:list){byte[] p=StackTextEncoding.ROMAN.encodeReplacing(s);o.write(p.length);o.write(p,0,p.length);}
		return o.toByteArray();
	}
	static List<byte[]> entries(byte[] d){
		List<byte[]> out=new ArrayList<byte[]>();
		int n=(d[0]&255)<<8|d[1]&255;
		for(int i=0,p=2;i<n;i++){out.add(Arrays.copyOfRange(d,p+1,p+1+(d[p]&255)));p+=1+(d[p]&255);}
		return out;
	}
	static List<String> texts(ResourceFile68k.Resource r,StackTextEncoding e){
		List<String> out=new ArrayList<String>();
		VMTranslation.resourceStrings(new ResourceFile68k.Resource(r.type,r.id,null,0,r.data()),e,out); // as the program sees it (under a translation too)
		return out;
	}
}
