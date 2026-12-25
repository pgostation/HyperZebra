import java.io.File;

/** The launcher's per-program System language (AppSettings.language). The U.S. QuarkXPress 3.31 reads itl0, takes
 *  the region from intl0Vers (high byte) and looks for it in its 'UTIL' 14 list (each byte XOR (index+18): regions 0, 11, 18 and 24);
 *  a KanjiTalk System (region 14, verJapan) gets "This version of QuarkXPress can't be run on this System. [4]". With HyperZebra in
 *  Japanese the program can be given a U.S. System. Headless; no program files are read. */
public class SystemLanguageTest {
	private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	/** QuarkXPress 3.31's region check on the itl0 that a program with this encoding gets. */
	private static boolean quarkAccepts(StackTextEncoding encoding){
		ResourceFile68k system=SystemResources68k.build(encoding);
		// IUGetIntl/GetIntlResource(0): the Japanese itl0 for a Japanese program (ResourceManager68k.internationalResource)
		ResourceFile68k.Resource itl0=encoding==StackTextEncoding.JAPANESE?system.get(ResourceFile68k.fourcc("itl0"),SystemResources68k.JAPANESE_ITL):null;
		if(itl0==null)itl0=system.get(ResourceFile68k.fourcc("itl0"),0);
		byte[] d=itl0.data();int region=d[30]&0xff;
		byte[] util14={0x00,0x0b,0x14,0x1e};
		for(int i=util14.length-1;i>=0;i--)if(((util14[i]^(i+18))&0xff)==region)return true;
		return false;
	}
	public static void main(String[] args) throws Exception {
		String oldProperty=System.getProperty("hz68k.language"),oldLanguage=PCARD.language;boolean oldEnabled=LauncherStore.enabled;
		File dir=java.nio.file.Files.createTempDirectory("hz-syslang").toFile();
		try {
			System.clearProperty("hz68k.language");
			PCARD.language="Japanese";
			check(Toolbox68k.applicationEncoding(null,null)==StackTextEncoding.JAPANESE,"standard follows HyperZebra's language (Japanese)");
			check(!quarkAccepts(StackTextEncoding.JAPANESE),"a KanjiTalk System (itl0 region verJapan) is refused, as on a real Mac");
			StackTextEncoding english=Toolbox68k.applicationEncoding(null,"English");
			check(english==StackTextEncoding.ROMAN,"English for this program gives a U.S. System in a Japanese session");
			check(quarkAccepts(english),"QuarkXPress 3.31 accepts the U.S. System's itl0 (region 0)");
			PCARD.language="English";
			check(Toolbox68k.applicationEncoding(null,"Japanese")==StackTextEncoding.JAPANESE,"Japanese for this program in an English session");
			System.setProperty("hz68k.language","Japanese");
			check(Toolbox68k.applicationEncoding(null,"English")==StackTextEncoding.JAPANESE,"-Dhz68k.language still wins (tests, debugging)");
			System.clearProperty("hz68k.language");

			// kept with the program's other settings
			LauncherStore.enabled=true;
			File props=new File(dir,"launcher.properties"),app=new File(dir,"QuarkXPress");
			check(app.createNewFile(),"program file");
			LauncherStore store=new LauncherStore(props);store.load();
			AppSettings s=new AppSettings();
			check(s.isEmpty(),"new settings are empty");
			s.language="English";
			check(!s.isEmpty()&&"English".equals(s.copy().language),"language counts as a setting and is copied");
			store.putSettings(app,s);
			LauncherStore again=new LauncherStore(props);again.load();
			AppSettings got=again.settingsFor(app);
			check(got!=null&&"English".equals(got.language),"System language saved and read back: "+(got==null?null:got.language));
			AppSettings moved=new AppSettings();moved.fillFrom(got);
			check("English".equals(moved.language),"a moved program keeps its System language");
		} finally {
			PCARD.language=oldLanguage;LauncherStore.enabled=oldEnabled;
			if(oldProperty==null)System.clearProperty("hz68k.language");else System.setProperty("hz68k.language",oldProperty);
			File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();
		}
		System.out.println("System language test passed.");
	}
}
