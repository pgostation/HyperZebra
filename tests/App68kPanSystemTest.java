import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * System-level fixes from the XCMDs_Pan check (Oct 25 2026): Gestalt 'dbac' (GetDBAccessManager) and 'xttt' (GetExtendedToolbox)
 * defined as System 7.5 defines them, IPCListPorts reading the EntityName's zone at its Str32Field offset (PPCList 1.1), the
 * Finder stand-in's partition size (ListProcesses), DrawJust/MeasureJust/Char2Pixel spreading the slop over the spaces (QuickDraw
 * Utilities), Pack8 $0906 (Apple Event XCMDs' AECreateRecord/AEObjectSpec), HyperCard's program-name coercions to 'targ'/'psn ',
 * the '****'->'****' coercion handler after HyperCard's exact ones, an external's event that HyperCard failed answering in its
 * reply (errn/errs, English on a Roman System), the Sound Manager's channel limit (Sound Playback Demo's Channel Load Test) and a
 * refused SPBRecord completing (Sound Recording Demo) and trace names of Toolbox traps. Headless; every fixture is made in code,
 * and the microphone is never opened (the recording requests are refused by the Sandbox before any line opens).
 */
public class App68kPanSystemTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;
	private static M68kMemory memory;private static Mac68kApi api;private static M68kCpu cpu;
	private static final int TEXT=0x54455854,TARG=0x74617267,PSN=0x70736e20,NULL=0x6e756c6c;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-pan-system").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			vm(stack);
			gestaltSelectors();
			trapNames();
			ppcListPortsZone();
			finderPartition();
			int world=gworld(256,64);
			justifiedText(world);
			createListOfType();
			programNameCoercions();
			wildcardCoercionAfterExact();
			failedEventAnswersInReply(stack);
			channelLimit();
			refusedRecordingCompletes();
		}finally{deleteTree(dir);}
		System.out.println("App68kPanSystemTest passed");
		System.exit(0);
	}

	/** 'dbac' (the built-in Data Access Manager) and 'xttt' (the second half of the toolbox trap table) as a System 7.5 defines them;
	 *  'nlup' (StandardNBP shows no dialog here), 'cpkr' (no Color Picker 2.x) and 'pclk'/'pwky' (not a 68K Mac's) stay undefined. */
	static void gestaltSelectors() throws Exception {
		int[] dbac=gestalt("dbac");check(dbac[0]==0&&(dbac[1]&1)==1,"Gestalt 'dbac' present: "+dbac[0]+"/"+dbac[1]);
		int[] xttt=gestalt("xttt");check(xttt[0]==0&&xttt[1]==M68kCpu.trapTableEntry(0xaa00),"Gestalt 'xttt' = the $AA00 entry: "+Integer.toHexString(xttt[1]));
		for(String undefined:new String[]{"nlup","cpkr","pclk","pwky"})check(gestalt(undefined)[0]==-5551,"Gestalt '"+undefined+"' undefined");
	}

	/** $A830 is Pack14 (the Help Manager), not the OS trap OSEventAvail ($A030); HLock/HUnlock have their names. */
	static void trapNames(){
		check("Pack14".equals(api.name(0xa830)),"$A830: "+api.name(0xa830));
		check("OSEventAvail".equals(api.name(0xa030)),"$A030: "+api.name(0xa030));
		check("HLock".equals(api.name(0xa029))&&"HUnlock".equals(api.name(0xa02a)),"HLock/HUnlock: "+api.name(0xa029)+"/"+api.name(0xa02a));
		check(!api.name(0xa822).equals("NewHandle"),"a Toolbox trap is not named after the OS trap with its low byte: "+api.name(0xa822));
	}

	/** IPCListPorts with a LocationNameRec naming this machine: the EntityName's fields are Str32Fields (34 bytes), the zone at +68
	 *  of the entity. PPCList 1.1 leaves garbage after "PPCToolBox" in the type field; read at +66 it was taken for the zone. */
	static void ppcListPortsZone() throws Exception {
		int location=memory.allocate(2+3*34,2);memory.fill(location,2+3*34,0x55);
		memory.writeWord(location,1);pascal(location+2,Toolbox68k.COMPUTER_NAME);pascal(location+2+34,"PPCToolBox");pascal(location+2+68,"*");
		int buffer=memory.allocate(0x4a*8,2),pb=memory.allocate(64,2);memory.fill(pb,64,0);
		memory.writeWord(pb+42,8);memory.writeLong(pb+50,location);memory.writeLong(pb+54,buffer);
		cpu.a[0]=pb;cpu.d[0]=0x0a;pc+=2;api.handle(cpu,0xa0dd,pc);
		check((short)memory.readWord(pb+16)==0,"IPCListPorts on this machine: "+(short)memory.readWord(pb+16));
		check(memory.readWord(pb+44)>=1&&"HyperCard".equals(pascalAt(buffer+4)),"HyperCard's port listed: "+memory.readWord(pb+44)+" "+pascalAt(buffer+4));
		pascal(location+2,"OtherMac");cpu.a[0]=pb;cpu.d[0]=0x0a;pc+=2;api.handle(cpu,0xa0dd,pc);
		check((short)memory.readWord(pb+16)==-915,"another machine: noResponseErr");
	}

	/** GetProcessInformation of the Finder stand-in: Finder 7.5's partition (360K), not 0 (ListProcesses showed "Finder, 0"). */
	static void finderPartition() throws Exception {
		int psn=memory.allocate(8,2);memory.writeLong(psn,1);memory.writeLong(psn+4,Toolbox68k.FINDER_SERIAL);
		int info=memory.allocate(60,2);memory.fill(info,60,0);memory.writeLong(info,60);int name=memory.allocate(64,2);memory.writeLong(info+4,name);
		int err=(short)trap(2,0xa88f,0,l(psn),l(info),w(0x3a));
		check(err==0&&"Finder".equals(pascalAt(name)),"the Finder stand-in: "+err+" "+pascalAt(name));
		check(memory.readLong(info+32)==0x5a000,"its processSize: "+memory.readLong(info+32));
	}

	/** DrawJust/DrawJustified widen (or narrow) a run by the slop, spread over its spaces; MeasureJust and Char2Pixel see the same
	 *  positions. QuickDraw Utilities' DrawJust "a b c d", 60 ended where DrawText did. */
	static void justifiedText(int world) throws Exception {
		trap(0,0xa887,0,w(3));trap(0,0xa88a,0,w(18)); // Geneva 18
		byte[] s="a b c d".getBytes(StandardCharsets.ISO_8859_1);int text=memory.allocate(16,2);memory.load(text,s);
		trap(0,0xa893,0,w(10),w(30));trap(0,0xa885,0,l(text),w(0),w(s.length)); // DrawText
		int plain=penH(world)-10;
		trap(0,0xa893,0,w(10),w(60));trap(0,0xa8b5,0,l(text),w(s.length),w(60),l(0x8008001e)); // DrawJust(text, 7, 60)
		check(penH(world)-10==plain+60,"DrawJust ends 60 pixels further: "+(penH(world)-10)+" vs "+plain);
		check(memory.readLong(world+76)==0,"the port's spExtra is back to 0");
		trap(0,0xa893,0,w(10),w(90));trap(0,0xa8b5,0,l(text),w(s.length),w(-6),l(0x8008001e));
		check(penH(world)-10==plain-6,"a negative slop narrows it: "+(penH(world)-10));
		trap(0,0xa893,0,w(10),w(120));trap(0,0xa8b5,0,l(text),l(s.length),l(30<<16),w(0),l(0x00010001),l(0x00010001),l(0x80160032)); // DrawJustified(text, 7, 30.0, ...)
		check(penH(world)-10==plain+30,"DrawJustified with a Fixed slop: "+(penH(world)-10));
		int locs=memory.allocate(2*(s.length+1),2);
		trap(0,0xa8b5,0,l(text),w(s.length),w(0),l(locs),l(0x800c0020)); // MeasureJust, no slop
		int[] base=new int[s.length+1];for(int i=0;i<=s.length;i++)base[i]=(short)memory.readWord(locs+2*i);
		trap(0,0xa8b5,0,l(text),w(s.length),w(60),l(locs),l(0x800c0020));
		check((short)memory.readWord(locs+2)==base[1]&&(short)memory.readWord(locs+4)==base[2]+20&&(short)memory.readWord(locs+2*s.length)==base[s.length]+60,
			"MeasureJust adds 20 after each of the three spaces: "+(short)memory.readWord(locs+4)+"/"+base[2]+", "+(short)memory.readWord(locs+2*s.length)+"/"+base[s.length]);
		int x=(short)trap(2,0xa8b5,0,l(text),w(s.length),w(60),w(4),w(0),l(0x820c0016)); // Char2Pixel(text, 7, 60, 4, 0): before "c", two spaces passed
		check(x==base[4]+40,"Char2Pixel with the slop: "+x+" vs "+base[4]);
	}

	/** Pack8 $0906, AECreateList with the new descriptor's type as its last argument (Apple's Apple Event XCMDs build 'reco' and
	 *  'obj ' descriptors with it): a record of that type, which takes keyed parameters. */
	static void createListOfType() throws Exception {
		int desc=memory.allocate(8,2);
		int err=(short)trap(2,0xa816,0x0906,l(0),l(0),w(0x0100),l(desc),l(0x6f626a20));
		check(err==0&&memory.readLong(desc)==0x6f626a20&&memory.readLong(desc+4)!=0,"AECreateList of type 'obj ': "+err+" "+Integer.toHexString(memory.readLong(desc)));
		int data=memory.allocate(4,2);memory.writeLong(data,0x63776f72); // 'cwor'
		check((short)trap(2,0xa816,0x0a0f,l(desc),l(0x77616e74),l(0x74797065),l(data),l(4))==0,"AEPutKeyPtr 'want' into it");
		int count=memory.allocate(4,2);
		check((short)trap(2,0xa816,0x0407,l(desc),l(count))==0&&memory.readLong(count)==1,"one item: "+memory.readLong(count));
	}

	/** HyperCard's coercions of a program's name: "HyperCard" to its TargetID (session = HyperCard's serial) and process serial
	 *  number, a TargetID back to the name; another machine is no coercion; a program running nowhere still makes a TargetID. */
	static void programNameCoercions() throws Exception {
		int[] targ=coercePtr(TEXT,"HyperCard",TARG);
		check(targ[0]==0&&targ[1]==TARG,"TEXT -> targ: "+targ[0]);
		int t=targ[2];
		check(memory.readLong(t)==Toolbox68k.HYPERCARD_SERIAL&&"HyperCard".equals(pascalAt(t+6)),"the TargetID names HyperCard: "+Integer.toHexString(memory.readLong(t))+" "+pascalAt(t+6));
		int[] psn=coercePtr(TEXT,"*:"+Toolbox68k.COMPUTER_NAME+":HyperCard",PSN);
		check(psn[0]==0&&psn[1]==PSN&&memory.readLong(psn[2]+4)==Toolbox68k.HYPERCARD_SERIAL,"zone:machine:program -> psn ");
		check(coercePtr(TEXT,"Elsewhere:HyperCard",TARG)[0]==-1700,"a program of another machine: errAECoercionFail");
		int[] none=coercePtr(TEXT,"NoSuchProgram",TARG);
		check(none[0]==0&&memory.readLong(none[2])==0,"a program running nowhere: a TargetID without a session");
		// psn {0, kCurrentProcess} -> targ: the program itself (Apple Event XCMDs' AESend to the current process got -600 from session 2)
		int[] current=coercePtr(PSN,"\0\0\0\0\0\0\0\2",TARG);
		check(current[0]==0&&memory.readLong(current[2])==Toolbox68k.HYPERCARD_SERIAL,"kCurrentProcess -> targ is HyperCard: "+current[0]+" "+(current[2]==0?0:Integer.toHexString(memory.readLong(current[2]))));
		int back=memory.allocate(8,2);
		check((short)trap(2,0xa816,0x0603,l(targ[3]),l(TEXT),l(back))==0&&"HyperCard".equals(handleText(memory.readLong(back+4))),"targ -> TEXT is the name");
	}

	/** A '****' -> '****' coercion handler is found (Apple Event XCMDs' AEInstallHandler "*"), but only after HyperCard's own exact
	 *  pairs: 'type' -> 'TEXT' does not reach it (its WILD/COER event asks HyperCard, which coerces 'type' to 'TEXT' - recursion). */
	static void wildcardCoercionAfterExact() throws Exception {
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);                // MOVEA.L 4(SP),A0      result
		a.w(0x20af,0x000c);                // MOVE.L 12(SP),(A0)    descriptorType = toType
		a.w(0x216f,0x0008,0x0004);         // MOVE.L 8(SP),4(A0)    dataHandle = refcon
		a.w(0x426f,0x0014);                // CLR.W 20(SP)          noErr
		a.w(0x205f,0x4fef,0x0010,0x4ed0);  // return, popping 16 bytes
		byte[] code=a.assemble();int proc=memory.allocate(code.length,2);memory.load(proc,code);
		int marker=api.createHandle(new byte[]{'w','i','l','d'});
		check((short)trap(2,0xa816,0x0a22,l(0x2a2a2a2a),l(0x2a2a2a2a),l(proc),l(marker),w(0x0100),w(0))==0,"AEInstallCoercionHandler ****->****");
		int[] wild=coercePtr(TEXT,"1,2,3",0x63524742); // 'cRGB'
		check(wild[0]==0&&wild[1]==0x63524742&&"wild".equals(handleText(memory.readLong(wild[3]+4))),"TEXT -> cRGB through the wildcard handler: "+wild[0]);
		int[] exact=coercePtr(0x74797065,"abcd",TEXT); // 'type' -> 'TEXT': HyperCard's
		check(exact[0]==0&&"abcd".equals(handleText(memory.readLong(exact[3]+4))),"type -> TEXT is HyperCard's, not the wildcard's: "+handleText(memory.readLong(exact[3]+4)));
		trap(2,0xa816,0x0723,l(0x2a2a2a2a),l(0x2a2a2a2a),l(proc),w(0x0100)); // AERemoveCoercionHandler
	}

	/** An external's event that HyperCard handled with an error comes back in the reply - keyErrorNumber, the error text as
	 *  keyErrorString (English on a Roman System) - and AESend succeeds (SendAEData's "Event not handled." / "Got reply error
	 *  string"); an event to a 'targ' address from HyperCard's name coercion reaches HyperCard itself. */
	static void failedEventAnswersInReply(OStack stack) throws Exception {
		AppleEvents68k.HyperCardReceiver saved=AppleEvents68k.hyperCardReceiver;
		try{
			AppleEvents68k.hyperCardReceiver=e->{
				if(e.eventId.equals("eval")){e.reply("42",null,false);return 0;}
				e.reply("bazがわかりません",null,true);e.englishError="Can't understand baz.";return -10000;};
			int sign=memory.allocate(4,2);memory.writeLong(sign,0x57494c44); // 'WILD'
			int target=memory.allocate(8,2);trap(2,0xa816,0x0825,l(0x7369676e),l(sign),l(4),l(target));
			int reply=send(target,"dosc","foo bar baz");
			int number=memory.allocate(4,2);memory.writeLong(number,0);
			check(param(reply,0x6572726e,0x6c6f6e67,number,4)==0&&memory.readLong(number)==-10000,"errn -10000 in the reply: "+memory.readLong(number));
			int errs=memory.allocate(64,2),size=memory.allocate(4,2);
			check(trap(2,0xa816,0x0e11,l(reply),l(0x65727273),l(TEXT),l(memory.allocate(4,2)),l(errs),l(64),l(size))==0,"errs in the reply");
			check("Can't understand baz.".equals(new String(memory.readBytes(errs,memory.readLong(size)),StandardCharsets.ISO_8859_1)),"errs in English: "+new String(memory.readBytes(errs,memory.readLong(size)),StandardCharsets.ISO_8859_1));
			int[] targ=coercePtr(TEXT,"HyperCard",TARG);
			int answer=send(targ[3],"eval","6*7");
			int text=memory.allocate(8,2);
			check(trap(2,0xa816,0x0e11,l(answer),l(0x2d2d2d2d),l(TEXT),l(memory.allocate(4,2)),l(text),l(8),l(size))==0&&"42".equals(new String(memory.readBytes(text,memory.readLong(size)),StandardCharsets.ISO_8859_1)),"misc/eval to HyperCard by its TargetID");
		}finally{AppleEvents68k.hyperCardReceiver=saved;}
	}
	/** AESend misc/{id} with a text direct object to {@code target}, waiting for the reply: AESend's result must be noErr; the reply descriptor. */
	private static int send(int target,String id,String data) throws Exception {
		int event=memory.allocate(8,2),reply=memory.allocate(8,2);
		check(trap(2,0xa816,0x0b14,l(0x6d697363),l(fourcc(id)),l(target),w(-1),l(0),l(event))==0,"AECreateAppleEvent");
		byte[] b=data.getBytes(StandardCharsets.ISO_8859_1);int p=memory.allocate(b.length+1,2);memory.load(p,b);
		trap(2,0xa816,0x0a0f,l(event),l(0x2d2d2d2d),l(TEXT),l(p),l(b.length));
		int err=(short)trap(2,0xa816,0x0d17,l(event),l(reply),l(3),w(0),l(300),l(0),l(0));
		check(err==0,"AESend "+id+": "+err);
		return reply;
	}
	private static int param(int event,int keyword,int type,int buffer,int max) throws Exception {
		return (short)trap(2,0xa816,0x0e11,l(event),l(keyword),l(type),l(memory.allocate(4,2)),l(buffer),l(max),l(memory.allocate(4,2)));
	}

	/** SndNewChannel answers notEnoughHardwareErr past the channels a Mac could mix (the Channel Load Test opened them until the
	 *  host had no threads left); disposing of one makes room again. */
	static void channelLimit() throws Exception {
		int chanPtr=memory.allocate(4,2);int[] channels=new int[SoundManager68k.MAX_CHANNELS];
		for(int i=0;i<channels.length;i++){memory.writeLong(chanPtr,0);int err=(short)trap(2,0xa807,0,l(chanPtr),w(5),l(0),l(0));check(err==0,"channel "+(i+1)+": "+err);channels[i]=memory.readLong(chanPtr);}
		memory.writeLong(chanPtr,0);
		check((short)trap(2,0xa807,0,l(chanPtr),w(5),l(0),l(0))==-201,"one channel too many: notEnoughHardwareErr");
		check((short)trap(2,0xa801,0,l(channels[0]),w(0x0100))==0,"SndDisposeChannel");
		memory.writeLong(chanPtr,0);
		check((short)trap(2,0xa807,0,l(chanPtr),w(5),l(0),l(0))==0,"a channel again after one was disposed of");
		for(int i=1;i<channels.length;i++)trap(2,0xa801,0,l(channels[i]),w(0x0100));
		trap(2,0xa801,0,l(memory.readLong(chanPtr)),w(0x0100));
	}

	/** SPBRecord refused (the microphone not allowed): the SPB's error field gets the error, and an asynchronous request completes,
	 *  its completion routine called (SPBRecordToHandleSync ignores SPBRecord's result and waits for that routine). */
	static void refusedRecordingCompletes() throws Exception {
		String requester=api.application().name;
		Sandbox.runsUnattended(requester,true); // every request of this program refused: the microphone is never opened
		try{
			if(Sandbox.allowOther(requester,Sandbox.USE_MICROPHONE,"")){TestSkip.part("the microphone is not refused here: the refused recording is not checked");return;}
			int name=memory.allocate(16,2);pascal(name,"Built-in");int ref=memory.allocate(4,2);
			int err=(short)trap(2,0xa800,0x05180014,l(name),w(1),l(ref));
			if(err!=0){TestSkip.part("no sound input device: the refused recording is not checked");return;}
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.w(0x206f,0x0004,0x217c,0x1234,0x5678,0x001c); // MOVEA.L 4(SP),A0; MOVE.L #$12345678,userLong(A0)
			a.w(0x205f,0x588f,0x4ed0);                      // return, popping the SPB pointer
			byte[] code=a.assemble();int proc=memory.allocate(code.length,2);memory.load(proc,code);
			int buffer=memory.allocate(4096,2),spb=memory.allocate(40,2);
			memory.fill(spb,40,0);memory.writeLong(spb,memory.readLong(ref));memory.writeLong(spb+12,4096);memory.writeLong(spb+16,buffer);memory.writeLong(spb+20,proc);memory.writeWord(spb+32,1);
			check((short)trap(2,0xa800,0x03200014,l(spb),w(0))==-220,"a synchronous SPBRecord answers the refusal");
			check((short)memory.readWord(spb+32)==-220,"and the SPB's error field holds it");
			memory.writeWord(spb+32,1);
			check((short)trap(2,0xa800,0x03200014,l(spb),w(0x0100))==0,"an asynchronous one is accepted");
			api.application().runDeferred();
			check((short)memory.readWord(spb+32)==-220&&memory.readLong(spb+28)==0x12345678,"and completes with the error: "+(short)memory.readWord(spb+32)+" "+Integer.toHexString(memory.readLong(spb+28)));
			trap(2,0xa800,0x021c0014,l(memory.readLong(ref)));
		}finally{Sandbox.runsUnattended(requester,false);}
	}

	// ------------------------------------------------------------------ helpers

	private static void vm(OStack stack) throws Exception {
		memory=new M68kMemory();api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
	}
	private static int[] gestalt(String selector) throws Exception {cpu.d[0]=fourcc(selector);cpu.a[0]=0;pc+=2;api.handle(cpu,0xa1ad,pc);return new int[]{(short)cpu.d[0],cpu.a[0]};}
	/** AECoercePtr: {error, the result's type, its data's address, the result descriptor}. */
	private static int[] coercePtr(int type,String data,int to) throws Exception {
		byte[] b=data.getBytes(StandardCharsets.ISO_8859_1);int p=memory.allocate(b.length+1,2);memory.load(p,b);int result=memory.allocate(8,2);
		int err=(short)trap(2,0xa816,0x0a02,l(type),l(p),l(b.length),l(to),l(result));
		int h=memory.readLong(result+4);
		return new int[]{err,memory.readLong(result),h==0?0:memory.readLong(h),result};
	}
	private static String handleText(int h) throws Exception {byte[] b=api.handleContents(h);return b==null?null:new String(b,StandardCharsets.ISO_8859_1);}
	private static int gworld(int width,int height) throws Exception {
		int out=memory.allocate(4,2);
		int err=(short)trap(2,0xab1d,0,l(out),w(32),l(rect(0,0,height,width)),l(0),l(0),l(0)); // NewGWorld
		check(err==0&&memory.readLong(out)!=0,"NewGWorld: "+err);
		trap(0,0xab1d,6,l(memory.readLong(out)),l(0));return memory.readLong(out);
	}
	private static int penH(int port) throws Exception {return (short)memory.readWord(port+48+2);}
	private static int rect(int top,int left,int bottom,int right) throws Exception {
		int r=memory.allocate(8,2);memory.writeWord(r,top);memory.writeWord(r+2,left);memory.writeWord(r+4,bottom);memory.writeWord(r+6,right);return r;}
	private static int[] l(int v){return new int[]{v,4};}
	private static int[] w(int v){return new int[]{v,2};}
	/** A Pascal-convention trap: {@code args} {value,size} in declaration order, {@code resultSize} bytes of result space (0, 2 or 4). */
	private static int trap(int resultSize,int trap,int d0,int[]... args) throws Exception {
		int total=0;for(int[] a:args)total+=a[1];
		int sp=TOP-1024-total-resultSize,at=sp+total;
		for(int[] a:args){at-=a[1];if(a[1]==2)memory.writeWord(at,a[0]);else memory.writeLong(at,a[0]);}
		if(resultSize>0)memory.writeLong(sp+total,0);
		cpu.a[7]=sp;cpu.d[0]=d0;pc+=2;api.handle(cpu,trap,pc);
		return resultSize==4?memory.readLong(cpu.a[7]):resultSize==2?memory.readWord(cpu.a[7]):0;
	}
	private static int fourcc(String s){return (s.charAt(0)&255)<<24|(s.charAt(1)&255)<<16|(s.charAt(2)&255)<<8|(s.charAt(3)&255);}
	private static void pascal(int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(at,b.length);memory.load(at+1,b);}
	private static String pascalAt(int at) throws Exception {int n=memory.readByte(at);return new String(memory.readBytes(at+1,n),StandardCharsets.ISO_8859_1);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
