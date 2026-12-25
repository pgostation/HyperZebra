import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.sound.midi.ShortMessage;

/**
 * The native QuickTime for externals (XCMDs_basilisk2 round, Oct 23 2026): the QuickTime Music Architecture's Note Allocator
 * and Tune Player (UDI's UxPlayMIDI / UxGetInst / UxPickInst answered "Can't open component"), and Movie Toolbox gaps the
 * UxMovie externals hit (GetMoviePreviewTime for Apple's movieInfo XFCN, ConvertFileToMovieFile errors in GetMoviesError).
 * Externals are assembled here: one opens 'tune', sets a one-part header, queues a one-second sequence (short and extended
 * notes, a pitch bend) and polls TuneGetStatus until queueTime is 0, as UxPlayMIDI's "do" mode does; the notes must reach the
 * MIDI output (a test receiver) in order and in time. Others stop a tune (TuneStop silences it), leave one playing when the
 * stack closes (the VM shutdown silences it), and name/pick instruments through the Note Allocator. Headless.
 */
public class App68kBasilisk2QuickTimeTest {
	static final List<long[]> sent=new ArrayList<long[]>(); // {nanos, status, data1, data2}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-b2qt").toFile().getCanonicalFile();
		PCARD saved=PCARD.pc;
		QuickTimeMusic68k.testOutput=(status,channel,data1,data2)->{synchronized(sent){sent.add(new long[]{System.nanoTime(),status|channel,data1,data2});}};
		try{
			initializeScriptEngine();
			decodesQuickTimeMusicEvents();
			tunePlaysInTime(dir);
			tuneStopSilences(dir);
			stackCloseSilences(dir);
			noteAllocatorNamesAndPlays(dir);
			moviePreviewAndConvertErrors(dir);
		}finally{QuickTimeMusic68k.testOutput=null;QuickTimeMusic68k.scriptedPick=null;PCARD.pc=saved;Xcmd68k.stackClosing(null);deleteTree(dir);}
		System.out.println("App68kBasilisk2QuickTimeTest passed");
		System.exit(0);
	}

	/** QTMusicConverter's decoder (shared by 'musi' movies and the Tune Player): short/extended notes and controllers, rests, the end marker. */
	static void decodesQuickTimeMusicEvents(){
		byte[] seq=longs(TUNE);
		long[] end=new long[2];
		List<QTMusicConverter.MusicEvent> events=QTMusicConverter.decodeEvents(seq,0,seq.length,end);
		check(events.size()==4,"4 events decoded: "+events.size());
		QTMusicConverter.MusicEvent c=events.get(0),e=events.get(1),g=events.get(2),bend=events.get(3);
		check(c.kind==QTMusicConverter.MusicEvent.NOTE&&c.pitch==60&&c.velocity==100&&c.duration==150&&c.time==0&&c.part==1,"short note C4");
		check(e.pitch==64&&e.time==150,"second note after the rest: "+e.pitch+"@"+e.time);
		check(g.pitch==67&&g.velocity==100&&g.duration==150&&g.time==300&&g.part==1,"extended note with an 8.8 pitch: "+g.pitch+" v"+g.velocity+" d"+g.duration+"@"+g.time);
		check(bend.kind==QTMusicConverter.MusicEvent.CONTROL&&bend.controller==32&&bend.value==0x100,"extended controller (pitch bend +1)");
		check(end[0]==600&&end[1]==seq.length-4,"the end marker at 600: "+end[0]);
		int[][] m=QTMusicConverter.controlMessages(32,0x100);
		check(m.length==1&&m[0][0]==ShortMessage.PITCH_BEND&&(m[0][1]|m[0][2]<<7)==12288,"+1 semitone = bend 12288");
		List<QTMusicConverter.NoteRequest> parts=QTMusicConverter.noteRequests(longs(HEADER),0,HEADER.length*4);
		check(parts.size()==1&&parts.get(0).part==1&&parts.get(0).gmNumber==41,"the header's note request: part 1, GM 41");
	}

	/** One part (GM 41, violin) and a 600-unit sequence at 600 units/s: notes on time, then queueTime 0 (the external's "done"). */
	static void tunePlaysInTime(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"Tune"),"Tune");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		openDefault(a,0x74756e65,6);                                       // D6 = OpenDefaultComponent('tune', 0)
		a.w(0x7e00);                                                       // MOVEQ #0,D7 (errors)
		call(a,6,0x00040004,()->a.peaPc("header"));                        // TuneSetHeader(tp, header)
		call(a,6,0x00040006,()->a.w(0x2f3c).l(600));                       // TuneSetTimeScale(tp, 600)
		call(a,6,0x001c000a,()->{a.peaPc("tune");a.w(0x2f3c).l(0x10000).w(0x42a7,0x2f3c).l(0x7fffffff).w(0x42a7,0x42a7,0x42a7);}); // TuneQueue(tp, tune, 1.0, 0, max, 0, nil, 0)
		a.w(0x42a7,0xa975,0x281f);                                         // TickCount -> D4
		a.w(0x363c,0x02ff);                                                // MOVE.W #767,D3
		a.label("poll");
		call(a,6,0x0004000c,()->a.peaPc("status"));                        // TuneGetStatus(tp, &status)
		a.leaPc("status",0);a.w(0x4aa8,0x0010);a.branch(0x67,"done");      // TST.L 16(A0) (queueTime); BEQ done
		a.w(0x307c,0x0001,0xa03b);                                         // Delay 1 tick
		a.dbra(3,"poll");
		a.w(0x7eff);                                                       // timed out: D7 = -1
		a.label("done");
		a.w(0x42a7,0xa975,0x201f,0x9084);                                  // TickCount - start
		a.w(0x4a87);a.branch(0x67,"ok");a.w(0x70ff);a.label("ok");         // an error: -1
		a.w(0x2a00);closeComponent(a,6);a.w(0x2005);
		returnD0(a);
		data(a,"header",HEADER);data(a,"tune",TUNE);a.label("status");for(int i=0;i<16;i++)a.w(0);
		synchronized(sent){sent.clear();}
		String ticks=run(stack,"b2_tune",a.assemble());
		long t=Long.parseLong(ticks);
		check(t>=50&&t<=150,"the one-second tune is done after about 60 ticks: "+ticks);
		List<long[]> m;synchronized(sent){m=new ArrayList<long[]>(sent);}
		int channel=-1;long start=0;
		for(long[] s:m)if((s[1]&0xf0)==0xc0&&s[2]==40){channel=(int)(s[1]&15);break;}
		check(channel>=0&&channel!=9,"the part's channel got the violin (program 40)");
		List<long[]> notes=new ArrayList<long[]>();
		for(long[] s:m)if((s[1]&15)==channel&&((s[1]&0xf0)==0x90||(s[1]&0xf0)==0x80||(s[1]&0xf0)==0xe0))notes.add(s);
		String order="";for(long[] s:notes)order+=((s[1]&0xf0)==0x90&&s[3]>0?"+":(s[1]&0xf0)==0xe0?"b":"-")+((s[1]&0xf0)==0xe0?(s[2]|s[3]<<7):s[2])+" ";
		check(order.equals("+60 -60 +64 -64 +67 b12288 -67 ")||order.equals("+60 -60 +64 -64 b12288 +67 -67 "),"notes in order: "+order);
		start=notes.get(0)[0];
		long e=(notes.get(2)[0]-start)/1_000_000,g=(notes.get(4)[0]-start)/1_000_000;
		check(e>=200&&e<=400,"E4 a quarter second in: "+e+" ms");
		check(g>=420&&g<=650,"G4 half a second in: "+g+" ms");
		Xcmd68k.stackClosing(stack);
	}

	/** TuneStop while a long tune plays: its sounding note is released and nothing more is played. */
	static void tuneStopSilences(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"Stop"),"Stop");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		openDefault(a,0x74756e65,6);
		call(a,6,0x00040004,()->a.peaPc("header"));
		call(a,6,0x001c000a,()->{a.peaPc("tune");a.w(0x2f3c).l(0x10000).w(0x42a7,0x2f3c).l(0x7fffffff).w(0x42a7,0x42a7,0x42a7);});
		a.w(0x307c,0x0014,0xa03b);                                         // Delay 20 ticks (the long note sounds)
		call(a,6,0x0004000d,()->a.w(0x42a7));                              // TuneStop(tp, 0)
		call(a,6,0x0004000c,()->a.peaPc("status"));
		a.leaPc("status",0);a.w(0x2028,0x0010);                            // MOVE.L 16(A0),D0: queueTime after the stop
		a.w(0x2a00);closeComponent(a,6);a.w(0x2005);
		returnD0(a);
		data(a,"header",HEADER);data(a,"tune",LONG_TUNE);a.label("status");for(int i=0;i<16;i++)a.w(0);
		synchronized(sent){sent.clear();}
		String queueTime=run(stack,"b2_stop",a.assemble());
		check("0".equals(queueTime),"nothing queued after TuneStop: "+queueTime);
		Thread.sleep(400);
		checkSilent("TuneStop");
		Xcmd68k.stackClosing(stack);
	}

	/** An external queues a long tune and returns (its Handle keeps the VM); closing the stack ends the VM and the tune. */
	static void stackCloseSilences(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"Close"),"Close");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x7010,0xa122);                                                // NewHandle(16): state left, so the VM stays
		openDefault(a,0x74756e65,6);
		call(a,6,0x00040004,()->a.peaPc("header"));
		call(a,6,0x001c000a,()->{a.peaPc("tune");a.w(0x2f3c).l(0x10000).w(0x42a7,0x2f3c).l(0x7fffffff).w(0x42a7,0x42a7,0x42a7);});
		a.w(0x7000);returnD0(a);
		data(a,"header",HEADER);data(a,"tune",LONG_TUNE);
		synchronized(sent){sent.clear();}
		run(stack,"b2_close",a.assemble());
		Thread.sleep(300);
		boolean on=false;synchronized(sent){for(long[] s:sent)on|=(s[1]&0xf0)==0x90&&s[3]>0;}
		check(on,"the tune plays on after the external returned");
		Xcmd68k.stackClosing(stack);
		Thread.sleep(400);
		checkSilent("stack close");
	}

	/** NAStuffToneDescription names GM instruments (UxGetInst), NANewNoteChannel/NAPlayNote sound, NAPickInstrument answers. */
	static void noteAllocatorNamesAndPlays(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"NA"),"NA");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		openDefault(a,0x6e6f7461,5);                                       // D5 = OpenDefaultComponent('nota', 0)
		call(a,5,0x0008001b,()->{a.w(0x4878,0x0029);a.peaPc("tone");});    // NAStuffToneDescription(na, 41, &tone)
		call(a,5,0x0008001b,()->{a.w(0x4878,0x004a);a.peaPc("request2");}); // the flute (74) into a note request's tone
		call(a,5,0x00080004,()->{a.peaPc("request");a.peaPc("channel");}); // NANewNoteChannel(na, &request, &nc)
		a.leaPc("channel",1);a.w(0x2c11);                                  // MOVE.L (A1),D6
		call(a,5,0x000c000d,()->a.w(0x2f06,0x4878,0x003c,0x4878,0x0064)); // NAPlayNote(na, nc, 60, 100)
		call(a,5,0x000c000d,()->a.w(0x2f06,0x4878,0x003c,0x42a7));        // NAPlayNote(na, nc, 60, 0)
		call(a,5,0x00040005,()->a.w(0x2f06));                              // NADisposeNoteChannel
		closeComponent(a,5);
		a.w(0x206f,0x0004);a.leaPc("tone",1);a.w(0x43e9,0x0024,0x2149,0x0050); // param: tone.instrumentName
		a.w(0x317c,0x0007,0x004c,0x2268,0x0048,0x4e91);                    // PasToZero
		a.w(0x206f,0x0004,0x2168,0x0070,0x0042,0x4e75);                    // returnValue = outArgs[0]
		a.label("tone");for(int i=0;i<38;i++)a.w(0);
		a.label("request");a.w(0,2).l(0x10000);a.label("request2");for(int i=0;i<38;i++)a.w(0);
		a.label("channel");a.l(0);
		synchronized(sent){sent.clear();}
		String name=run(stack,"b2_na",a.assemble());
		check("Violin".equals(name),"NAStuffToneDescription(41) names the violin: "+name);
		int channel=-1;boolean on=false,off=false;
		synchronized(sent){
			for(long[] s:sent)if((s[1]&0xf0)==0xc0&&s[2]==73)channel=(int)(s[1]&15);
			for(long[] s:sent)if((s[1]&15)==channel){on|=(s[1]&0xf0)==0x90&&s[2]==60&&s[3]==100;off|=((s[1]&0xf0)==0x80||(s[1]&0xf0)==0x90&&s[3]==0)&&s[2]==60;}
		}
		check(channel>=0,"the note channel got the flute (program 73)");
		check(on&&off,"NAPlayNote reaches the channel: on "+on+" off "+off);
		Xcmd68k.stackClosing(stack);

		// NAPickInstrument (UxPickInst answers "instrumentNumber,instrumentName"; Cancel is a negative result)
		Mini68kAssembler p=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		openDefault(p,0x6e6f7461,5);
		call(p,5,0x0008001b,()->{p.w(0x4878,0x0001);p.peaPc("tone");});
		call(p,5,0x001c0012,()->{p.w(0x42a7);p.peaPc("prompt");p.peaPc("tone");p.w(0x42a7,0x42a7,0x42a7,0x42a7);}); // NAPickInstrument(na, nil, prompt, &tone, 0, 0, 0, 0)
		p.w(0x2e00);closeComponent(p,5);
		p.w(0x4a87);p.branch(0x6d,"cancel");
		p.leaPc("tone",0);p.w(0x2028,0x0044);p.branch(0x60,"ret");         // MOVE.L 68(A0),D0: instrumentNumber
		p.label("cancel");p.w(0x2007);
		p.label("ret");returnD0(p);
		p.label("tone");for(int i=0;i<38;i++)p.w(0);
		p.label("prompt");p.pstr("Choose");
		byte[] pick=p.assemble();
		QuickTimeMusic68k.scriptedPick=74;
		check("74".equals(run(stack,"b2_pick",pick)),"the picked instrument comes back");
		Xcmd68k.stackClosing(stack);
		QuickTimeMusic68k.scriptedPick=-1;
		check(Long.toString(0xffffffffL&-128).equals(run(stack,"b2_pick",pick)),"Cancel answers userCanceledErr");
		Xcmd68k.stackClosing(stack);
		QuickTimeMusic68k.scriptedPick=null;
	}

	/** GetMoviePreviewTime/SetMoviePreviewTime on a new movie; a failing ConvertFileToMovieFile sets GetMoviesError. */
	static void moviePreviewAndConvertErrors(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"Movie"),"Movie");
		Mini68kAssembler a=new Mini68kAssembler(Xcmd68k.CODE_BASE);
		a.w(0x4267,0x7001,0xaaaa,0x548f);                                  // EnterMovies
		a.w(0x42a7,0x42a7,0x303c,0x0187,0xaaaa,0x2c1f);                    // D6 = NewMovie(0)
		a.w(0x2f06,0x4878,0x000a,0x4878,0x0014,0x7034,0xaaaa);             // SetMoviePreviewTime(m, 10, 20)
		a.w(0x2f06);a.peaPc("time");a.peaPc("dur");a.w(0x7033,0xaaaa);    // GetMoviePreviewTime(m, &time, &dur)
		a.leaPc("time",0);a.w(0x2a10,0xcafc,0x0064);a.leaPc("dur",0);a.w(0xdaa8,0x0000); // D5 = time*100 + dur
		// FSMakeFSSpec(0, 0, ":missing.txt", &in) and (0, 0, ":out.mov", &out) (the default directory is the stack's folder; an input
		// that cannot be read fails before any import is tried, so no converter runs here)
		a.w(0x4267,0x4267,0x42a7);a.peaPc("inName");a.peaPc("in");a.w(0x7001,0xaa52,0x548f);
		a.w(0x4267,0x4267,0x42a7);a.peaPc("outName");a.peaPc("out");a.w(0x7001,0xaa52,0x548f);
		a.w(0x4267);a.peaPc("in");a.peaPc("out");a.w(0x2f3c).l(0x54564f44).w(0x4267,0x42a7,0x42a7,0x42a7,0x42a7,0x42a7); // ConvertFileToMovieFile(in, out, 'TVOD', 0, nil, 0, nil, nil, 0)
		a.w(0x303c,0x01cb,0xaaaa,0x548f);
		a.w(0x4267,0x7003,0xaaaa,0x301f,0x48c0,0x2800);                    // GetMoviesError -> D4.L
		a.w(0x2f06,0x7023,0xaaaa);                                         // DisposeMovie
		a.w(0x2004,0x4840,0x3005);                                         // MOVE.L D4,D0; SWAP D0; MOVE.W D5,D0: error<<16 | preview
		returnD0(a);
		a.label("time");a.l(0);a.label("dur");a.l(0);
		a.label("inName");a.pstr(":missing.txt");a.label("outName");a.pstr(":out.mov");
		a.label("in");for(int i=0;i<36;i++)a.w(0);a.label("out");for(int i=0;i<36;i++)a.w(0);
		long v=Long.parseLong(run(stack,"b2_movie",a.assemble()));
		check((v&0xffff)==1020,"the preview time and duration come back: "+(v&0xffff));
		check((short)(v>>>16)==-43,"GetMoviesError after a failed ConvertFileToMovieFile: "+(short)(v>>>16));
		Xcmd68k.stackClosing(stack);
	}

	// ------------------------------------------------------------------ fixtures

	/** A tune header: one note request for part 1, General MIDI 41 (violin), then the end marker. */
	static final int[] HEADER=header(41);
	static int[] header(int gm){
		int[] h=new int[25];h[0]=0xF0010017;h[1]=0x00000002;h[2]=0x00010000; // NoteRequestInfo: polyphony 2, typical 1.0
		h[20]=0;h[21]=gm;                                                  // ToneDescription.instrumentNumber 0, gmNumber
		h[22]=0xC0010017;h[23]=0x60000000;return java.util.Arrays.copyOf(h,24);
	}
	/** C4 (150 units), rest, E4, rest, G4 as an extended note with an 8.8 pitch, a pitch bend of +1, a rest to 600, the end. */
	static final int[] TUNE={0x21732096,0x00000096,0x21832096,0x00000096,0x90014300,0x99000096,0xA0010100,0x80000020,0x0000012C,0x60000000};
	/** One note of 20 seconds. */
	static final int[] LONG_TUNE={0x21730000|0x7ff,0x00002EE0,0x60000000};

	static byte[] longs(int[] v){byte[] b=new byte[v.length*4];for(int i=0;i<v.length;i++){b[4*i]=(byte)(v[i]>>24);b[4*i+1]=(byte)(v[i]>>16);b[4*i+2]=(byte)(v[i]>>8);b[4*i+3]=(byte)v[i];}return b;}
	static void data(Mini68kAssembler a,String label,int[] v){a.label(label);for(int x:v)a.l(x);}
	/** D{reg} = OpenDefaultComponent(type, 0). */
	static void openDefault(Mini68kAssembler a,int type,int reg){a.w(0x42a7,0x2f3c).l(type).w(0x42a7,0x7021,0xa82a,0x201f|(reg<<9));}
	/** A component call on the instance in D{reg}: result slot, instance, the arguments, the header; D0 = the result, OR'ed into D7. */
	static void call(Mini68kAssembler a,int reg,int header,Runnable arguments){
		a.w(0x42a7,0x2f00|reg);arguments.run();a.w(0x2f3c).l(header).w(0x7000,0xa82a,0x201f,0x8e80);
	}
	static void closeComponent(Mini68kAssembler a,int reg){a.w(0x4267,0x2f00|reg,0x7008,0xa82a,0x544f);}
	/** Every note that was struck is released, and nothing sounds after the stop. */
	static void checkSilent(String what){
		List<long[]> m;synchronized(sent){m=new ArrayList<long[]>(sent);}
		int[][] on=new int[16][128];long lastOn=0,lastOff=0;
		for(long[] s:m){int c=(int)(s[1]&15),cmd=(int)(s[1]&0xf0);
			if(cmd==0x90&&s[3]>0){on[c][(int)s[2]]++;lastOn=s[0];}
			else if(cmd==0x80||cmd==0x90){if(on[c][(int)s[2]]>0)on[c][(int)s[2]]--;lastOff=s[0];}}
		for(int c=0;c<16;c++)for(int p=0;p<128;p++)check(on[c][p]==0,what+": note "+p+" on channel "+c+" left sounding");
		check(lastOn>0&&lastOff>=lastOn,what+": the note was struck and then released");
		int before=m.size();try{Thread.sleep(300);}catch(InterruptedException e){}
		synchronized(sent){for(int i=before;i<sent.size();i++)check((sent.get(i)[1]&0xf0)!=0x90||sent.get(i)[3]==0,what+": a note after the stop");}
	}

	// ------------------------------------------------------------------ the XCMD harness (as App68kMyssdBridgeTest)

	private static void initializeScriptEngine() throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);
		TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		TTalk.errorDialogForTest=()->0;TTalk.lockErrorDialogs=true;
	}
	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	/** Returns D0 as an unsigned decimal string (LongToStr + PasToZero callbacks). */
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004);
		a.w(0x2140,0x0050);
		a.leaPc("buf",1);a.w(0x2149,0x0054);
		a.w(0x317c,0x000d,0x004c);
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);
		a.leaPc("buf",1);a.w(0x2149,0x0050);
		a.w(0x317c,0x0007,0x004c);
		a.w(0x2268,0x0048,0x4e91);
		a.w(0x206f,0x0004);a.w(0x2168,0x0070,0x0042);
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
