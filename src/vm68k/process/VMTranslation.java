import java.io.*;
import java.util.*;

/**
 * Translating what 68K and PowerPC programs show (menus, dialogs, alerts, window titles, controls and the text they draw)
 * with Translation (the translators macOS has): the settings of a program (its own over the global ones), the texts a
 * program carries in its resources and their encoding, translating a program ahead and writing its translated resources
 * (ResourceTranslation), and breaking a translation into lines in a program's fonts. Text the user can edit is never
 * translated (VMTranslationHooks decides what is editable).
 */
class VMTranslation {
	private VMTranslation(){}

	/**
	 * Translating what a running program shows, as it draws it: off - programs are translated only through their translated
	 * resources (ResourceTranslation, made by "Resource Translation…"). -Dhz68k.translate.live=true turns it on (tests, checks).
	 */
	static boolean live(){return Boolean.getBoolean("hz68k.translate.live");}

	static Translation.Config configFor(File program){
		Translation.Config c=settingsFor(program);
		return new Translation.Config(c.on&&Translation.unavailableReason()==null,c.from,c.to,c.engine);
	}
	/** The same whether or not this computer can translate (a program's translated resources need no translator to run). */
	static Translation.Config settingsFor(File program){
		AppSettings s=AppSettings.of(program);
		boolean on=s!=null&&s.translate!=null?s.translate:TranslationSettings.translate68k;
		String to=s!=null&&s.translateTo!=null?s.translateTo:TranslationSettings.translateTo68k;
		String from=s!=null&&s.translateFrom!=null?s.translateFrom:Translation.AUTO;
		String engine=s!=null&&s.translateEngine!=null?s.translateEngine:TranslationSettings.translateEngine68k;
		String forced=System.getProperty("hz68k.translate"); // -Dhz68k.translate=ja (on, to Japanese) or =off
		if(forced!=null){if(forced.equals("off"))on=false;else{on=true;to=forced;}}
		String forcedEngine=System.getProperty("hz68k.translateengine"); // -Dhz68k.translateengine=translation|mixed|llm
		if(forcedEngine!=null&&Arrays.asList(Translation.ENGINES).contains(forcedEngine))engine=forcedEngine;
		return new Translation.Config(on,from,to,engine);
	}

	/**
	 * The texts a program carries in its resources (menus, strings, dialog and alert items, window and control titles),
	 * decoded in its System's encoding: what its language is found from.
	 */
	static List<String> programStrings(ResourceFile68k rf,StackTextEncoding encoding,int limit){
		List<String> out=new ArrayList<String>();
		if(rf==null)return out;
		for(ResourceFile68k.Resource r:rf.all()){
			if(out.size()>=limit)break;
			resourceStrings(r,encoding,out);
		}
		out.removeIf(t->Translation.Piece.of(t)==null);
		return out;
	}
	/**
	 * The script a program's own texts are written in, read from them (StackEncodingDetector), not the System it runs under:
	 * an English program under the Japanese System of a Japanese HyperZebra has Mac OS Roman "©", "…" and curly quotes,
	 * which read as half-width katakana in Shift-JIS (Compact Pro's "Copying…" went to the translator as "Copyingﾉ").
	 * Texts that do not decide (plain ASCII) keep {@code system}.
	 */
	static StackTextEncoding programTextEncoding(ResourceFile68k rf,StackTextEncoding system){
		List<byte[]> samples=new ArrayList<byte[]>();
		for(String s:programStrings(rf,StackTextEncoding.ROMAN,4000)){
			byte[] b;try{b=StackTextEncoding.ROMAN.encode(s);}catch(java.nio.charset.CharacterCodingException e){continue;} // its bytes again
			for(byte c:b)if(c<0){samples.add(b);break;}
		}
		StackTextEncoding found=StackEncodingDetector.fromText(samples);
		return found==StackTextEncoding.JAPANESE||found==StackTextEncoding.ROMAN?found:system;
	}
	/** The texts of one resource (MENU, STR#, STR, WIND, DLOG, CNTL, DITL), in order; nothing for other types. */
	static void resourceStrings(ResourceFile68k.Resource r,StackTextEncoding encoding,List<String> out){
		byte[] d;
		try{d=r.originalData();}catch(RuntimeException e){return;} // under a translation (ResourceTranslation): the program's own texts
		if(d==null||(r.attributes&ResourceFile68k.RES_COMPRESSED)!=0)return;
		try{
			switch(ResourceFile68k.typeName(r.type)){
				case "MENU":case "cmnu":{ // MacApp's 'cmnu' is a MENU with a command number after each item
					int at=14,extra=r.type==ResourceFile68k.fourcc("cmnu")?8:4;at=pascal(d,at,encoding,out);
					while(at<d.length&&d[at]!=0){at=pascal(d,at,encoding,out);at+=extra;}
					break;}
				case "STR#":{int n=(d[0]&255)<<8|d[1]&255,at=2;for(int i=0;i<n&&at<d.length;i++)at=pascal(d,at,encoding,out);break;}
				case "STR ":pascal(d,0,encoding,out);break;
				case "WIND":if(d.length>18)pascal(d,18,encoding,out);break;
				case "DLOG":if(d.length>20)pascal(d,20,encoding,out);break;
				case "CNTL":if(d.length>22)pascal(d,22,encoding,out);break;
				case "DITL":{
					int n=((d[0]&255)<<8|d[1]&255)+1,at=2;
					for(int i=0;i<n&&at+14<=d.length;i++){
						int kind=d[at+12]&0x7f,len=d[at+13]&255;
						if((kind>=4&&kind<=6||kind==8)&&at+14+len<=d.length&&len>0)out.add(encoding.decode(d,at+14,len));
						at+=14+len+(len&1);
					}
					break;}
				default:break;
			}
		}catch(RuntimeException ignored){}
	}
	private static int pascal(byte[] d,int at,StackTextEncoding encoding,List<String> out){
		if(at>=d.length)return d.length;
		int n=Math.min(d[at]&255,d.length-at-1);
		if(n>0)out.add(encoding.decode(d,at+1,n));
		return at+1+n;
	}

	/** The kind a resource's texts are translated as (Ahead and ResourceTranslation must agree): menus, string lists, the rest UI. */
	static Translation.Kind kindOf(int type){String t=ResourceFile68k.typeName(type);return t.equals("MENU")||t.equals("cmnu")?Translation.Kind.MENU:t.startsWith("STR")?Translation.Kind.TEXT:Translation.Kind.UI;}

	/** The program's resource strings grouped for prefetching: dialogs and alerts first, then menus, then string lists. */
	static List<Translation.ProgramText> programTexts(ResourceFile68k rf,StackTextEncoding encoding){
		List<Translation.ProgramText> ui=new ArrayList<Translation.ProgramText>(),menus=new ArrayList<Translation.ProgramText>(),text=new ArrayList<Translation.ProgramText>();
		if(rf==null)return ui;
		for(ResourceFile68k.Resource r:rf.all()){
			String type=ResourceFile68k.typeName(r.type);
			List<String> lines=new ArrayList<String>();
			resourceStrings(r,encoding,lines); // a string list keeps its empty entries: a hand-wrapped line follows the one before it
			if(lines.isEmpty())continue;
			boolean menu=type.equals("MENU")||type.equals("cmnu");
			(menu?menus:type.startsWith("STR")?text:ui).add(new Translation.ProgramText(menu?Translation.Kind.MENU:type.startsWith("STR")?Translation.Kind.TEXT:Translation.Kind.UI,lines));
		}
		ui.addAll(menus);ui.addAll(text);
		return ui;
	}

	/**
	 * Translating a program's resource strings before it runs (the launcher's "Resource Translation…", Translation.Ahead),
	 * into the language and with the engine of its settings, whether its translation is on or not.
	 */
	static Translation.Ahead ahead(File program) throws IOException{return ahead(program,false,false,null);}
	static Translation.Ahead ahead(File program,Translation.PictureProgress pictures) throws IOException{return ahead(program,false,false,pictures);}
	/**
	 * @param collect the texts are not sent but collected (Translator.collecting) for an AI chat (LlmTranslation)
	 * @param again texts translated already go again too
	 * @param pictures told how far reading the text in its PICT resources is (PictTranslation), or null
	 */
	static Translation.Ahead ahead(File program,boolean collect,boolean again,Translation.PictureProgress pictures) throws IOException{
		ResourceFile68k rf=ResourceFile68k.open(program);
		AppSettings settings=AppSettings.of(program);
		StackTextEncoding encoding=programTextEncoding(rf,Toolbox68k.applicationEncoding(rf,settings!=null?settings.language:null));
		Translation.Config c=configFor(program);
		List<String> strings=programStrings(rf,encoding,4000);
		String from=Translation.AUTO.equals(c.from)?Translation.programLanguage(strings,encoding):c.from;
		Translation.Translator t=new Translation.Translator(new Translation.Config(true,from,c.to,c.engine),from,null);
		t.maxInFlight=Integer.getInteger("hz.translate.ahead.batches",Translation.Ahead.AHEAD_BATCHES);
		t.splitOnFailure=true;
		if(collect)t.collecting=new ArrayList<Object[]>();
		t.again=again;
		List<Translation.ProgramText> texts=programTexts(rf,encoding);
		Set<String> inPictures=new HashSet<String>();
		if(ResourceTranslation.supports(c.to)&&UiHost.get().pictureTranslationEnabledFor(program))texts.addAll(PictTranslation.texts(rf,from,encoding,pictures,inPictures)); // the text in its PICT resources
		int count=0;for(Translation.ProgramText g:texts)for(String line:g.lines)if(Translation.Piece.of(line)!=null)count++;
		int sent=t.prefetchProgram(texts,Integer.MAX_VALUE);
		Translation.Ahead a=new Translation.Ahead(t,from,c.to,c.engine,count,sent);
		a.pictureTexts=inPictures;
		a.program=program;a.resources=rf;a.encoding=encoding;
		return a;
	}
	/** Writes the program's translated resources from what is translated now (ResourceTranslation). */
	static ResourceTranslation.Built makeResources(Translation.Ahead a) throws IOException{return ResourceTranslation.build(a.program,a.resources,a.translator,a.encoding);}

	/**
	 * A translation broken into lines of at most {@code width} pixels in {@code font} (a 68K host font): Translation.wrap.
	 */
	static List<String> wrap(String text,java.awt.Font font,int width){return Translation.wrap(text,t->Fonts68k.width(font,t),width);}

	/** How many translated runs and boxes were drawn into programs' ports (tests and tracing). */
	static final java.util.concurrent.atomic.AtomicInteger drawn=new java.util.concurrent.atomic.AtomicInteger();
	/** Runs replaced in place after their translations came, and offscreen areas copied on to windows for them (tests and tracing). */
	static final java.util.concurrent.atomic.AtomicInteger replacedInPlace=new java.util.concurrent.atomic.AtomicInteger(),copiedOn=new java.util.concurrent.atomic.AtomicInteger();
}
