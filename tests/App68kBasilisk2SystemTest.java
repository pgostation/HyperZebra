import java.nio.charset.StandardCharsets;

/**
 * System services the XCMDs_basilisk2 externals (XTernal Collection, SetVolume XCMD) rely on, in an external's VM (no program):
 * Internet Config's component ('PREF'/'ICAp', the IC glue opens it before reading the preferences file itself) with the
 * built-in defaults PowerPC programs get, ICLaunchURL only through the Sandbox; one output volume for every VM that the
 * Sound Driver's SetSoundVol, SdVolume and SetDefaultOutputVolume set together; SetDateTime moving the VM clock only;
 * Gestalt 'fndr' and a machine identity (mach/proc/cput/fpu/mmu, CPUFlag, SysEnvirons) of one real 68030 Mac; the Finder
 * stand-in taking ShutdownMac's 'fndr'/'shut' from an external without ending anything.
 */
public class App68kBasilisk2SystemTest {
	static int failures;
	static void check(boolean ok,String what){if(ok)System.out.println("ok   "+what);else{failures++;System.out.println("FAIL "+what);}}

	/** A bare VM as an external gets it (no program, no stack). */
	static final class Vm {
		final M68kMemory m=new M68kMemory();final Mac68kApi api=new Mac68kApi(m);final M68kCpu cpu=new M68kCpu(m,0x1000,api);final int top=0x00fff000;
		Toolbox68k tb(){return api.application();}
		void trap(int trap) throws Exception {api.handle(cpu,trap,0x2a00);}
		/** Gestalt: {D0 result, A0 response}. */
		int[] gestalt(String selector) throws Exception {cpu.d[0]=ResourceFile68k.fourcc(selector);trap(0xa1ad);return new int[]{cpu.d[0],cpu.a[0]};}
		int pstr(String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int q=m.allocate(b.length+2,2);m.writeByte(q,b.length);m.load(q+1,b);return q;}
		int longVar(int value) throws Exception {int p=m.allocate(4,2);m.writeLong(p,value);return p;}
		/** _SoundDispatch with D0 = selector code; the arguments (declaration order, longs) pushed left to right, the OSErr read back. */
		int soundDispatch(int d0,int... args) throws Exception {cpu.a[7]=top-2-4*args.length;for(int i=0;i<args.length;i++)m.writeLong(top-2-4*(i+1),args[i]);cpu.d[0]=d0;trap(0xa800);return (short)m.readWord(top-2);}
	}

	public static void main(String[] args){
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		if(failures>0){System.out.println(failures+" FAILED");System.exit(1);}
		System.out.println("App68kBasilisk2SystemTest passed");System.exit(0);
	}

	static void run() throws Exception {
		internetConfig();
		volume();
		clock();
		machine();
		finderEvents();
	}

	// --- Internet Config: the component the IC glue opens first, the shared defaults, ICLaunchURL through the Sandbox only
	static void internetConfig() throws Exception {
		Vm vm=new Vm();M68kMemory m=vm.m;
		// OpenDefaultComponent('PREF', 'ICAp'): subtype at the stack pointer, type above, the instance in the result long
		m.writeLong(vm.top-12,ResourceFile68k.fourcc("ICAp"));m.writeLong(vm.top-8,ResourceFile68k.fourcc("PREF"));vm.cpu.a[7]=vm.top-12;vm.cpu.d[0]=0x21;vm.trap(0xa82a);
		int ci=m.readLong(vm.cpu.a[7]);
		check(ci!=0,"OpenDefaultComponent('PREF','ICAp') finds Internet Config (XTernal's GetEMail glue fell back to the empty preferences file)");
		if(ci==0)return;
		Components68k cm=vm.tb().components;
		check(cm.call(ci,0,new int[]{ResourceFile68k.fourcc("WILD"),4})==0,"ICCStart(inst, 'WILD')");
		int folders=m.allocate(8,2);m.writeWord(folders,-1);m.writeLong(folders+2,2);
		check(cm.call(ci,2,new int[]{1,2},new int[]{folders,4})==0,"ICCFindConfigFile(inst, 1, folders)");
		check(cm.call(ci,5,new int[]{0x0100,2})==0,"ICCBegin(inst, icReadOnlyPerm)");
		int attr=vm.longVar(-1),buf=m.allocate(256,2),size=vm.longVar(256);
		check(cm.call(ci,6,new int[]{vm.pstr("Email"),4},new int[]{attr,4},new int[]{buf,4},new int[]{size,4})==0,"ICCGetPref(\"Email\"): set, as in a fresh Internet Config (PowerPC's defaults)");
		check(m.readLong(size)==1&&m.readByte(buf)==0,"the Email value is an empty Str255");
		m.writeLong(size,256);
		check(cm.call(ci,6,new int[]{vm.pstr("SMTPHost"),4},new int[]{attr,4},new int[]{buf,4},new int[]{size,4})==InternetConfig68k.PREF_NOT_FOUND,"a key never set is icPrefNotFoundErr");
		m.writeLong(size,0);
		check(cm.call(ci,6,new int[]{vm.pstr("Helper•http".replace('•',(char)0xa5)),4},new int[]{attr,4},new int[]{0,4},new int[]{size,4})==0&&m.readLong(size)==68,"\"Helper•http\" (MacRoman bullet) names the host's browser: an ICAppSpec");
		int value=vm.pstr("x");
		check(cm.call(ci,7,new int[]{vm.pstr("Email"),4},new int[]{0,4},new int[]{value+1,4},new int[]{1,4})==InternetConfig68k.PERM_ERR,"ICCSetPref under icReadOnlyPerm is icPermErr");
		check(cm.call(ci,10)==0,"ICCEnd");
		// ICCGetConfigReference/ICCSetConfigReference: Cyberdog 2.0 asks at start-up and refuses to run ("requires Internet Config 1.2") on an error
		int ref=vm.api.createHandle(new byte[4]);
		check(cm.call(ci,31,new int[]{ref,4})==0,"ICCGetConfigReference(inst, ref): no badComponentSelector (Cyberdog's start-up check)");
		check(vm.api.handleContents(ref).length>=4&&m.readLong(m.readLong(ref))==InternetConfig68k.JPQE,"the reference starts with this component's manufacturer");
		check(cm.call(ci,32,new int[]{ref,4},new int[]{0,4})==0,"ICCSetConfigReference(inst, ref, flags)");
		// ICCParseURL: the bracketed URL around the insertion point, the selection set to it
		byte[] text="see <URL:http://example.invalid/x> now".getBytes(StandardCharsets.ISO_8859_1);int data=m.allocate(text.length,2);m.load(data,text);
		int s=vm.longVar(8),e=vm.longVar(8),url=vm.api.createHandle(new byte[0]);
		check(cm.call(ci,16,new int[]{vm.pstr(""),4},new int[]{data,4},new int[]{text.length,4},new int[]{s,4},new int[]{e,4},new int[]{url,4})==0,"ICCParseURL finds the URL");
		check("http://example.invalid/x".equals(new String(vm.api.handleContents(url),StandardCharsets.ISO_8859_1))&&m.readLong(s)==4&&m.readLong(e)==34,"ICCParseURL: the URL without <URL:...>, selection 4..34: "+new String(vm.api.handleContents(url),StandardCharsets.ISO_8859_1)+" "+m.readLong(s)+".."+m.readLong(e));
		// ICCLaunchURL goes through the Sandbox's "open in the web browser" question: refused here (never a real browser in a test)
		String policy=System.getProperty("hz.sandbox");boolean enabled=Sandbox.enabled;
		System.setProperty("hz.sandbox","deny");Sandbox.enabled=true;
		try{
			byte[] u="http://127.0.0.1:9/x.html".getBytes(StandardCharsets.ISO_8859_1);int ud=m.allocate(u.length,2);m.load(ud,u);m.writeLong(s,0);m.writeLong(e,u.length);
			check(cm.call(ci,17,new int[]{vm.pstr(""),4},new int[]{ud,4},new int[]{u.length,4},new int[]{s,4},new int[]{e,4})==InternetConfig68k.PREF_NOT_FOUND,"ICCLaunchURL asks the Sandbox; denied, no helper opens it (XTernal's LaunchURL said \"Couldn't launch URL\" before any question)");
			byte[] w="plain words".getBytes(StandardCharsets.ISO_8859_1);int wd=m.allocate(w.length,2);m.load(wd,w);m.writeLong(s,0);m.writeLong(e,w.length);
			check(cm.call(ci,17,new int[]{vm.pstr(""),4},new int[]{wd,4},new int[]{w.length,4},new int[]{s,4},new int[]{e,4})==InternetConfig68k.NO_URL,"text without a URL is icNoURLErr");
		}finally{if(policy==null)System.clearProperty("hz.sandbox");else System.setProperty("hz.sandbox",policy);Sandbox.enabled=enabled;}
		// read-write: a preference set goes into System Folder:Preferences:Internet Preferences (the file PowerPC programs read) and back out
		check(cm.call(ci,5,new int[]{0x0200,2})==0,"ICCBegin(inst, icReadWritePerm)");
		byte[] mail={10,'a','@','b','.','i','n','v','a','l','i'};int mv=m.allocate(mail.length,2);m.load(mv,mail);
		check(cm.call(ci,7,new int[]{vm.pstr("Email"),4},new int[]{0,4},new int[]{mv,4},new int[]{mail.length,4})==0,"ICCSetPref(\"Email\")");
		m.writeLong(size,256);
		check(cm.call(ci,6,new int[]{vm.pstr("email"),4},new int[]{attr,4},new int[]{buf,4},new int[]{size,4})==0&&m.readLong(size)==mail.length&&m.readByte(buf+1)=='a',"ICCGetPref reads it back (keys compare without case)");
		check(cm.call(ci,12,new int[]{vm.pstr("Email"),4})==0,"ICCDeletePref");
		java.io.File prefs=new java.io.File(vm.tb().files.specialFolder(0x70726566,false),"Internet Preferences");
		check(prefs.isFile(),"the preferences file is the shared one: "+prefs.getName());
		check(cm.call(ci,10)==0&&cm.call(ci,1)==0,"ICCEnd, ICCStop");
	}

	// --- one output volume: SetSoundVol (.Sound csCode 2), SdVolume, Get/SetDefaultOutputVolume, across VMs
	static void volume() throws Exception {
		try{
			Vm a=new Vm();a.gestalt("sysv"); // the first trap binds the CPU and sets up low memory, as for an external
			check((a.m.readByte(0x260)&7)==7&&SoundMixer68k.soundVol()==7,"SdVolume starts at 7 = full output volume");
			int pb=a.m.allocate(64,2);a.m.fill(pb,64,0);a.m.writeWord(pb+24,-4);a.m.writeWord(pb+26,2);a.m.writeWord(pb+28,3);a.cpu.a[0]=pb;a.trap(0xa004); // PBControl(.Sound, 2, 3): SetSoundVol(3)
			check((a.m.readByte(0x260)&7)==3,"SetSoundVol(3) through the Sound Driver: SdVolume 3 (GetSoundVol)");
			check(SoundMixer68k.soundVol()==3&&SoundMixer68k.outputVolume()==(110<<16|110),"... and the output volume all sound plays at: "+Integer.toHexString(SoundMixer68k.outputVolume()));
			Vm b=new Vm();b.gestalt("sysv"); // the first trap binds the CPU and sets up low memory, as for an external
			check((b.m.readByte(0x260)&7)==3,"another external's VM made afterwards reads SdVolume 3 (SetVolume sets in one call, GetVolume reads in another)");
			int level=b.longVar(0);
			check(b.soundDispatch(0x022c0018,level)==0&&b.m.readLong(level)==(110<<16|110),"GetDefaultOutputVolume follows SetSoundVol (was always full)");
			check(b.soundDispatch(0x02300018,0x01000100)==0&&SoundMixer68k.soundVol()==7&&(b.m.readByte(0x260)&7)==7,"SetDefaultOutputVolume(full): SdVolume 7");
			check(b.soundDispatch(0x02300018,0)==0&&(b.m.readByte(0x260)&7)==0&&!SoundMixer68k.beep(),"volume 0: SdVolume 0, SysBeep is silent (a Mac flashes the menu bar)");
			a.tb().api.soundManager().syncSdVolume();
			check((a.m.readByte(0x260)&7)==0,"the first VM's SdVolume follows at its next Sound Manager call or external call");
			a.m.writeByte(0x260,5);a.cpu.a[7]=a.top-4;a.cpu.d[0]=0x000c0008;a.trap(0xa800); // a program pokes SdVolume, then SndSoundManagerVersion
			check(SoundMixer68k.soundVol()==5,"a level poked into SdVolume (PowerPC's SetSoundVol) becomes the output volume at the next Sound Manager trap");
			for(int i=0;i<=7;i++){SoundMixer68k.setSoundVol(i);check(SoundMixer68k.soundVol()==i,"setSoundVol("+i+") reads back");}
			SoundMixer68k.setSoundVol(3);
			check(SoundMixer68k.beep(),"SysBeep below full volume plays HyperZebra's own tone through the mixer");
			short[] tone=SoundMixer68k.beepTone();check(tone.length>1000&&Math.abs(tone[tone.length-1])<200,"the alert tone is short and decays");
		}finally{SoundMixer68k.resetOutputVolume();SoundMixer68k.setSysBeepVolume(0x01000100);}
	}

	// --- SetDateTime: the VM clock (every VM), never the host's; host file dates convert as before
	static void clock() throws Exception {
		Vm vm=new Vm();
		long file=System.currentTimeMillis()-86400_000L*3,fileDate=Toolbox68k.macSeconds(file);
		try{
			long now=Toolbox68k.macNow();
			vm.cpu.d[0]=(int)(now+86400);vm.trap(0xa03a);
			check(vm.cpu.d[0]==0,"SetDateTime answers noErr");
			int secs=vm.m.allocate(4,2);vm.cpu.a[0]=secs;vm.trap(0xa039);long read=Integer.toUnsignedLong(vm.m.readLong(secs));
			check(read>=now+86400&&read<=now+86402,"GetDateTime (ReadDateTime) goes on from the date set: "+(read-now));
			check(Math.abs(Integer.toUnsignedLong(vm.m.readLong(0x20c))-read)<=1,"Time ($20C) too");
			check(Math.abs(Toolbox68k.programClockSeconds()-86400)<=1,"programClockSeconds for HyperTalk's dates: "+Toolbox68k.programClockSeconds());
			check(Toolbox68k.macSeconds(file)==fileDate,"a host file's date converts unchanged");
			Vm other=new Vm();int s2=other.m.allocate(4,2);other.cpu.a[0]=s2;other.trap(0xa039);
			check(Math.abs(Integer.toUnsignedLong(other.m.readLong(s2))-read)<=1,"another VM reads the same clock (one Mac, one clock)");
		}finally{Toolbox68k.setProgramClock(Toolbox68k.macSeconds(System.currentTimeMillis()));}
		check(Math.abs(Toolbox68k.programClockSeconds())<=1,"the clock set back");
	}

	// --- one real machine: a 68030 Mac IIvx with a 68882 and its MMU; Gestalt 'fndr'
	static void machine() throws Exception {
		Vm vm=new Vm();vm.gestalt("sysv"); // the first trap binds the CPU and sets up low memory, as for an external
		check(vm.gestalt("mach")[1]==48,"Gestalt 'mach' = gestaltMacIIvx (a 68030 Mac; 26 was the 68040 Quadra 950): "+vm.gestalt("mach")[1]);
		check(vm.gestalt("proc")[1]==4&&vm.gestalt("cput")[1]==3,"'proc' gestalt68030, 'cput' gestaltCPU68030");
		int[] teat=vm.gestalt("teat");
		check(teat[0]==0&&(teat[1]&1)!=0,"Gestalt 'teat' has gestaltTEHasGetHiliteRgn: SimpleText drags text only with it: "+teat[0]+"/"+teat[1]);
		int[] micn=vm.gestalt("micn");
		check(micn[0]==0&&micn[1]!=0,"Gestalt 'micn' (gestaltMachineIcon) defined: About 1.0.1 stopped with -5551 at start-up without it: "+micn[0]);
		// a synchronous .Sound Write never runs ioCompletion (the field is unused then): Reversi left garbage there, the driver called it and the VM ran off into low memory
		int spb=vm.m.allocate(64,2);vm.m.fill(spb,64,0);int ffrec=vm.m.allocate(16,2);vm.m.fill(ffrec,16,0);vm.m.writeWord(ffrec,0xffff);
		vm.m.writeLong(spb+12,0xfffffff0);vm.m.writeWord(spb+24,(short)-4);vm.m.writeLong(spb+32,ffrec);vm.m.writeLong(spb+36,8);vm.cpu.a[0]=spb;vm.cpu.d[0]=0;vm.trap(0xa003);
		check((short)vm.m.readWord(spb+16)<=0&&vm.cpu.pc!=0xfffffff0,"a synchronous .Sound Write does not call its ioCompletion field: ioResult "+(short)vm.m.readWord(spb+16));
		// Icon Utilities' icon caches (About 1.0.1: MakeIconCache -4): MakeIconCache(VAR cache, method, data) then Get/SetIconCacheData/Proc
		int cachePtr=vm.longVar(0),sp=vm.top-16;
		vm.cpu.a[7]=sp;vm.m.writeLong(sp,0x1234);vm.m.writeLong(sp+4,0x5678);vm.m.writeLong(sp+8,cachePtr);vm.cpu.d[0]=0x0604;vm.trap(0xabc9);
		int cache=vm.m.readLong(cachePtr);
		check((short)vm.m.readWord(vm.cpu.a[7])==0&&cache!=0,"MakeIconCache makes a cache handle (noErr, not unimpErr -4)");
		int outPtr=vm.longVar(0);vm.cpu.a[7]=sp;vm.m.writeLong(sp,outPtr);vm.m.writeLong(sp+4,cache);vm.cpu.d[0]=0x0419;vm.trap(0xabc9);
		check(vm.m.readLong(outPtr)==0x1234,"GetIconCacheData gives yourDataPtr back: "+Integer.toHexString(vm.m.readLong(outPtr)));
		vm.cpu.a[7]=sp;vm.m.writeLong(sp,outPtr);vm.m.writeLong(sp+4,cache);vm.cpu.d[0]=0x041b;vm.trap(0xabc9);
		check(vm.m.readLong(outPtr)==0x5678,"GetIconCacheProc gives the makeIcon method back");
		vm.cpu.a[7]=sp;vm.m.writeLong(sp,0x4321);vm.m.writeLong(sp+4,cache);vm.cpu.d[0]=0x041a;vm.trap(0xabc9);
		vm.cpu.a[7]=sp;vm.m.writeLong(sp,outPtr);vm.m.writeLong(sp+4,cache);vm.cpu.d[0]=0x0419;vm.trap(0xabc9);
		check(vm.m.readLong(outPtr)==0x4321,"SetIconCacheData replaces the data");
		check(vm.gestalt("fpu ")[1]==(M68kFpu.ENABLED?2:0),"'fpu ' 68882");
		check(vm.gestalt("mmu ")[1]==3,"'mmu ' gestalt68030MMU (XTernal's MMUType said \"No MMU\")");
		check(vm.m.readByte(0x12f)==3&&vm.m.readByte(0xcb2)==1,"CPUFlag 68030, MMU32Bit on");
		int rec=vm.m.allocate(16,2);vm.cpu.a[0]=rec;vm.cpu.d[0]=2;vm.trap(0xa090);
		check(vm.m.readWord(rec+2)==46&&vm.m.readWord(rec+6)==4,"SysEnvirons: machineType 'mach' - 2, processor env68030");
		int[] fndr=vm.gestalt("fndr");
		check(fndr[0]==0&&(fndr[1]&0x0f)==0x0f,"Gestalt 'fndr' defined, gestaltOSLCompliantFinder set (RestartMac: \"Finder Suite not available\"): "+Integer.toHexString(fndr[1]));
	}

	/** AESend(kAENoReply) of 'fndr'/{@code id} to the Finder by its signature 'MACS': the result, or null when the sender was ended. */
	static Integer sendToFinder(M68kMemory m,Mac68kApi api,M68kCpu cpu,int top,String id) throws Exception {
		int sign=m.allocate(4,2),target=m.allocate(8,2),event=m.allocate(8,2),reply=m.allocate(8,2);m.writeLong(sign,0x4d414353); // 'MACS'
		cpu.a[7]=top-18;m.writeLong(cpu.a[7],target);m.writeLong(cpu.a[7]+4,4);m.writeLong(cpu.a[7]+8,sign);m.writeLong(cpu.a[7]+12,0x7369676e);cpu.d[0]=0x0825;api.handle(cpu,0xa816,0x2c00);
		cpu.a[7]=top-24;m.writeLong(cpu.a[7],event);m.writeLong(cpu.a[7]+4,0);m.writeWord(cpu.a[7]+8,-1);m.writeLong(cpu.a[7]+10,target);m.writeLong(cpu.a[7]+14,ResourceFile68k.fourcc(id));m.writeLong(cpu.a[7]+18,0x666e6472); // kAEFinderSuite 'fndr'
		cpu.d[0]=0x0b14;api.handle(cpu,0xa816,0x2c02);
		cpu.a[7]=top-28;m.writeLong(cpu.a[7],0);m.writeLong(cpu.a[7]+4,0);m.writeLong(cpu.a[7]+8,0);m.writeWord(cpu.a[7]+12,0);m.writeLong(cpu.a[7]+14,1);m.writeLong(cpu.a[7]+18,reply);m.writeLong(cpu.a[7]+22,event);cpu.d[0]=0x0d17;
		try{api.handle(cpu,0xa816,0x2c04);}catch(Toolbox68k.ExitToShell x){return null;}
		return (int)(short)m.readWord(top-2);
	}
	// --- 'fndr'/'shut' from an external to the Finder stand-in: accepted, nothing ends; a program asking is told to quit
	static void finderEvents() throws Exception {
		Vm vm=new Vm();M68kMemory m=vm.m;M68kCpu cpu=vm.cpu;int top=vm.top;
		for(String id:new String[]{"shut","rest","slep"}){Integer r=sendToFinder(m,vm.api,cpu,top,id);
			check(r!=null&&r==0,"AESend fndr/"+id+" from an external: noErr from the Finder stand-in, nothing restarts, shuts down or quits");}
		java.io.File dir=new java.io.File(System.getProperty("java.io.tmpdir"),"hz68k-basilisk2-"+System.nanoTime());dir.mkdirs();
		final MacApp68k p=MacApp68k.launch(App68kSmokeTest.buildApplication(new java.io.File(dir,"Restarter")),null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty()){check(false,"the application started: "+p.exitMessage);return;}
		final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);final Object[] out=new Object[3];
		p.toolbox.later(new Runnable(){public void run(){try{int t=p.cpu.a[7]-0x400;
			out[0]=sendToFinder(p.memory,p.api,p.cpu,t,"slep");out[1]=p.toolbox.events.quitRequested();
			out[2]=sendToFinder(p.memory,p.api,p.cpu,t,"rest");p.cpu.a[7]=t+0x400;}catch(Throwable x){out[0]=x;}finally{done.countDown();}}});
		if(!done.await(10,java.util.concurrent.TimeUnit.SECONDS)){check(false,"the program's step ran");return;}
		check(Integer.valueOf(0).equals(out[0])&&Boolean.FALSE.equals(out[1]),"a program's fndr/slep: noErr, nothing else ("+out[0]+")");
		check(Integer.valueOf(0).equals(out[2])&&p.toolbox.events.quitRequested(),"a program's fndr/rest: noErr, and it is told to quit like its own Quit item (the host never restarts)");
	}
}
