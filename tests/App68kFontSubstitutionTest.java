import java.io.File;
import java.util.Arrays;

/**
 * A program's own font substitutions (the launcher's Fonts tab, as the Font Patchin' control panel made them): the English
 * iTunes 2 draws Shift-JIS song titles in its own Lucida Grande, a Roman font, one Roman glyph per byte; with Lucida Grande
 * -> Osaka they read. Here Monaco -> Osaka under a Japanese system: CharWidth($A5) measures Osaka's half-width katakana dot,
 * not Monaco's bullet; FontScript and FontToScript(Monaco) answer Japanese, Times stays Roman; threads the program's thread
 * starts inherit its substitutions, other threads (the test's own) have none; the setting survives the launcher's store.
 * The fonts the program draws text in are recorded ("Fix Garbled Text…" tries them where the user clicked), and the
 * automatic replacement is a Japanese family like the original (Osaka−等幅 for Monaco, 本明朝−Ｍ for Times, else Osaka).
 */
public class App68kFontSubstitutionTest {
	static final int WIDTH_A5=-0x110,FONT_SCRIPT=-0x112,MONACO_SCRIPT=-0x114,TIMES_SCRIPT=-0x116,DONE=-0x142,PORT=-0x1f0;
	static int d(int offset){return offset&0xffff;}

	static byte[] program(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                          // PEA -4(A5); _InitGraf
		a.w(0x486d,d(PORT),0xa86f);                         // PEA PORT(A5); _OpenPort
		a.w(0x3f3c,0x0004,0xa887);                          // MOVE.W #4,-(SP); _TextFont: Monaco
		a.w(0x3f3c,0x000c,0xa88a);                          // MOVE.W #12,-(SP); _TextSize
		a.w(0x4267,0x3f3c,0x00a5,0xa88d);                   // CLR.W -(SP); MOVE.W #$A5,-(SP); _CharWidth
		a.w(0x3b5f,d(WIDTH_A5));                            // MOVE.W (SP)+,WIDTH_A5(A5)
		a.w(0x4267,0x2f3c,0x8200,0x0000,0xa8b5);            // CLR.W -(SP); MOVE.L #$82000000,-(SP); _ScriptUtil: FontScript
		a.w(0x3b5f,d(FONT_SCRIPT));
		a.w(0x4267,0x3f3c,0x0004,0x2f3c,0x8202,0x0006,0xa8b5); // FontToScript(4)
		a.w(0x3b5f,d(MONACO_SCRIPT));
		a.w(0x4267,0x3f3c,0x0014,0x2f3c,0x8202,0x0006,0xa8b5); // FontToScript(20): Times, not substituted
		a.w(0x3b5f,d(TIMES_SCRIPT));
		a.w(0x3f3c,0x0014,0xa887);                          // MOVE.W #20,-(SP); _TextFont: Times
		a.w(0x3f3c,0x0041,0xa883,0x3f3c,0x0042,0xa883);     // DrawChar('A'); DrawChar('B')
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);                  // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.language","Japanese");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		if(System.getProperty("hz.state.dir")==null)System.setProperty("hz.state.dir",new File(dir,"state-fontsubst").getPath());
		File file=new File(dir,"FontSubstitutionTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,program()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();

		LauncherStore.enabled=true;
		AppSettings s=new AppSettings();s.fontSubstitutions.add("Monaco\tOsaka");
		LauncherStore.get().putSettings(file,s);
		File stored=new File(System.getProperty("hz.state.dir"),"launcher.properties");
		LauncherStore again=new LauncherStore(stored);again.load();
		AppSettings got=again.settingsFor(file);
		if(got==null||!got.fontSubstitutions.equals(Arrays.asList("Monaco\tOsaka")))throw new AssertionError("the substitution did not survive the store: "+(got==null?null:got.fontSubstitutions));

		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		Toolbox68k tb=process.toolbox;
		if(tb.encoding()!=StackTextEncoding.JAPANESE)throw new AssertionError("not a Japanese system: "+tb.encoding());

		// this thread is not the program's: no substitution here
		java.awt.Font monaco=Fonts68k.font(4,12,0),osaka=Fonts68k.font(16384,12,0);
		if(Fonts68k.substitute(4)!=4)throw new AssertionError("the test's thread substitutes Monaco");
		int bullet=tb.quickDraw.width(monaco,new byte[]{(byte)0xa5}),dot=tb.quickDraw.width(osaka,new byte[]{(byte)0xa5}),measured=m.readWord(a5+WIDTH_A5);
		check(bullet!=dot,"Monaco's bullet and Osaka's dot are both "+dot+" wide: the check would prove nothing");
		System.out.println("CharWidth($A5) in Monaco 12 -> Osaka: "+measured+" (Osaka's ･ "+dot+", Monaco's • "+bullet+")");
		if(measured!=dot)throw new AssertionError("CharWidth($A5) is "+measured+", Osaka's half-width dot is "+dot);
		check(m.readWord(a5+FONT_SCRIPT)==1,"FontScript of the substituted Monaco: "+m.readWord(a5+FONT_SCRIPT));
		check(m.readWord(a5+MONACO_SCRIPT)==1,"FontToScript(Monaco): "+m.readWord(a5+MONACO_SCRIPT));
		check(m.readWord(a5+TIMES_SCRIPT)==0,"FontToScript(Times): "+m.readWord(a5+TIMES_SCRIPT));
		check(process.fontSubstitution.apply(4)==16384&&process.fontSubstitution.apply(20)==20,"resolution: Monaco "+process.fontSubstitution.apply(4)+", Times "+process.fontSubstitution.apply(20));

		// inherited by the threads the program's thread starts; a program's own thread sets its own (none here)
		final int[] seen=new int[3];
		Thread programThread=new Thread(()->{
			Fonts68k.useSubstitution(process.fontSubstitution);
			seen[0]=Fonts68k.substitute(4);
			Thread started=new Thread(()->{seen[1]=Fonts68k.substitute(4);Thread launched=new Thread(()->{Fonts68k.useSubstitution(null);seen[2]=Fonts68k.substitute(4);});launched.start();try{launched.join();}catch(InterruptedException e){}});
			started.start();try{started.join();}catch(InterruptedException e){}
		});
		programThread.start();programThread.join();
		check(seen[0]==16384&&seen[1]==16384&&seen[2]==4,"per thread: "+Arrays.toString(seen));

		// the fonts it drew text in: Times twice (Monaco was only measured); Times can still be tried, Monaco is substituted already
		java.util.List<Fonts68k.Substitution.Drawn> drawn=process.fontSubstitution.drawnFonts();
		check(drawn.size()==1&&drawn.get(0).id==20&&drawn.get(0).count==2&&drawn.get(0).name.equals("Times"),"fonts drawn: "+drawn.size()+(drawn.isEmpty()?"":" "+drawn.get(0).name+" x"+drawn.get(0).count));
		check(process.fontSubstitution.candidates().size()==1&&process.fontSubstitution.candidates().get(0).id==20,"Times is not the font to try");
		// the automatic replacement ("Fix Garbled Text…" and the Fonts tab's "Automatic")
		check(Fonts68k.automaticReplacement(4)==16436&&Fonts68k.automaticReplacement(20)==16385&&Fonts68k.automaticReplacement(21)==16384,
			"automatic: Monaco "+Fonts68k.automaticReplacement(4)+", Times "+Fonts68k.automaticReplacement(20)+", Helvetica "+Fonts68k.automaticReplacement(21));
		process.fontSubstitutionsChanged(Arrays.asList("Times\t"+Fonts68k.AUTOMATIC));
		check(process.fontSubstitution.apply(20)==16385&&process.fontSubstitution.candidates().isEmpty(),"Times -> automatic: "+process.fontSubstitution.apply(20));
		check(Fonts68k.hasShiftJisPair(new byte[]{'a',(byte)0x8d,(byte)0xf7})&&!Fonts68k.hasShiftJisPair(new byte[]{'C','a','f',(byte)0x8e,' '}),"Shift-JIS pair test");
		process.fontSubstitutionsChanged(java.util.Collections.<String>emptyList()); // the launcher removed it
		check(process.fontSubstitution.apply(4)==4,"still substituted after the change");
		System.out.println("App68kFontSubstitutionTest passed");
		System.exit(0);
	}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
}
