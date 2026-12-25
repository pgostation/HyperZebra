import java.io.File;
import java.io.ByteArrayOutputStream;

/** Japanese applications select the KanjiTalk text path even when the host UI is English. */
public class App68kJapaneseEncodingTest {
	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	private static ResourceFile68k resources(String text) throws Exception {return resources(text,null);}
	/** A resource file (in memory when {@code file} is null) with one DITL whose static text is {@code text}. */
	private static ResourceFile68k resources(String text,File file) throws Exception {
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		out.write(0);out.write(0); // one DITL item
		for(int i=0;i<12;i++)out.write(0); // handle and rectangle
		byte[] label=StackTextEncoding.JAPANESE.encode(text);
		out.write(8);out.write(label.length);out.write(label);
		ResourceFile68k result=new ResourceFile68k(file);
		result.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,out.toByteArray()));
		return result;
	}
	private static ResourceFile68k with(File file,String type,int id,byte[] data){
		ResourceFile68k result=new ResourceFile68k(file);
		result.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc(type),id,null,0,data));
		return result;
	}
	/** A 'STR#' of Shift-JIS strings. */
	private static byte[] strings(String... texts) throws Exception {
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		out.write(0);out.write(texts.length);
		for(String text:texts){byte[] b=StackTextEncoding.JAPANESE.encode(text);out.write(b.length);out.write(b);}
		return out.toByteArray();
	}
	public static void main(String[] args) throws Exception {
		String old=System.getProperty("hz68k.language");
		String oldUiLanguage=PCARD.language;
		try {
			PCARD.language="English";
			System.setProperty("hz68k.language","English");
			check(Toolbox68k.applicationEncoding(resources("ゲームをつづけますか"))==StackTextEncoding.ROMAN,"explicit English override");
			System.clearProperty("hz68k.language");
			check(Toolbox68k.applicationEncoding(resources("ゲームをつづけますか"))==StackTextEncoding.JAPANESE,"Japanese DITL detection");
			check(Toolbox68k.applicationEncoding(resources("Continue game?"))==StackTextEncoding.ROMAN,"Roman dialog remains Roman");
			// the same read back from a program file's resource fork
			File app=java.nio.file.Files.createTempDirectory("hz68k-jp").resolve("ゲーム").toFile();
			resources("ゲームをつづけますか",app).write();
			check(Toolbox68k.applicationEncoding(ResourceFile68k.open(app))==StackTextEncoding.JAPANESE,"Japanese DITL read from a file's resource fork");
			ResourceFile68k.AppleDouble.deleteWith(app);app.delete();app.getParentFile().delete();
			// programs without Japanese dialogs (REALbasic, applets): vers region, string share, compiled script, file name
			check(Toolbox68k.applicationEncoding(with(null,"vers",1,new byte[]{1,0,0x20,0,0,14,0,0}))==StackTextEncoding.JAPANESE,"vers region Japan");
			check(Toolbox68k.applicationEncoding(with(null,"STR#",128,strings("占いの結果","OK")))==StackTextEncoding.JAPANESE,"Japanese STR#");
			ResourceFile68k multilingual=with(null,"STR#",7088,strings("翻訳は終了しました。"));
			multilingual.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR#"),128,null,0,strings("Open","Save","Quit","Undo")));
			check(Toolbox68k.applicationEncoding(multilingual)==StackTextEncoding.ROMAN,"a few Japanese strings among English ones (localiser)");
			check(Toolbox68k.applicationEncoding(with(null,"STR#",5006,strings("同意します","同意しません")))==StackTextEncoding.ROMAN,"licence STR# 5000+ ignored");
			check(Toolbox68k.applicationEncoding(with(null,"STR#",1009,new byte[]{0,1,6,(byte)0x8c,(byte)0x93,1,(byte)0xe1,(byte)0x80,(byte)0x9f}))==StackTextEncoding.ROMAN,"binary STR# data");
			check(Toolbox68k.applicationEncoding(with(null,"STR ",128,StackTextEncoding.ROMAN.encode("\u0014Préférences générées")))==StackTextEncoding.ROMAN,"accented Roman text");
			byte[] script=StackTextEncoding.JAPANESE.encode("xxマックからの手紙xx何文字ご希望ですか？");
			check(Toolbox68k.applicationEncoding(with(null,"scpt",128,script))==StackTextEncoding.JAPANESE,"kana in an applet's compiled script");
			check(Toolbox68k.applicationEncoding(with(new File("占い"),"vers",2,new byte[8]))==StackTextEncoding.JAPANESE,"Japanese file name");
			check(Toolbox68k.applicationEncoding(with(new File("Juliaﾕs Nightmare"),"vers",2,new byte[8]))==StackTextEncoding.ROMAN,"half-width katakana from a Roman name");
		} finally {PCARD.language=oldUiLanguage;if(old==null)System.clearProperty("hz68k.language");else System.setProperty("hz68k.language",old);}
		System.out.println("68K Japanese application encoding test passed.");
	}
}
