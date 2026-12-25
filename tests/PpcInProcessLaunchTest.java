import java.io.File;

/**
 * A PowerPC program's helper run in the program's own process (ThreadManager68k.newProgramTask, PpcRuntime.launchInProcess):
 * Ray Dream Studio 4 launches its extensions - 'RDEX' files that are PowerPC applications - with LaunchApplication and hands
 * them pointers into its own memory, which separate VMs cannot follow. A Carbon test program (PpcCarbonHarness) writes the
 * harness's own PEF next to itself as a helper of type 'RDEX' and launches it; the helper's main calls HZSelfTest too, and
 * the body tells the two apart by the task it runs on. Covers: GetDiskFragment of an FSSpec whose name is a partial pathname
 * (":Helper" in the folder's dirID, as Ray Dream loads its extensions), LaunchApplication answering a serial number of the
 * helper's own, the helper running at the program's WaitNextEvent with its own file as CurResFile and the program's map back
 * afterwards, an Apple event handler table of its own (the program's 'quit' handler kept), and an Apple event sent to the
 * helper's serial number reaching the helper's WaitNextEvent rather than the program's queue; the helper's task ends with its
 * main routine.
 */
public class PpcInProcessLaunchTest {
	static final int AEVT=0x61657674,QUIT=0x71756974,PSN=0x70736e20,RDEX=0x52444558;
	static volatile boolean helperRan,helperQuit,helperDone;
	static volatile int helperResFile,helperSerial,helperRefcon,helperEventClass;
	static volatile String helperFailure;

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("in-process launch",h->{
			if(h.rt.toolbox.threads.inProgramTask()){helper(h);return;}
			File helperFile=new File(h.rt.app.file.getParentFile(),"Helper");
			java.nio.file.Files.write(helperFile.toPath(),PpcCarbonHarness.pef());
			ResourceFile68k rf=new ResourceFile68k(helperFile);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"),0,null,0,PpcCarbonHarness.cfrg()));
			rf.write();
			byte[] info=new byte[16];PpcCarbonHarness.put(info,0,RDEX);PpcCarbonHarness.put(info,4,0x485a7474);FinderInfo68k.write(helperFile,info);
			h.check("the helper runs in the launcher",PpcRuntime.runsInLauncher(helperFile));
			int spec=h.alloc(70);h.rt.libraries.makeFSSpec(helperFile,spec);

			// GetDiskFragment of (vRefNum, the folder's dirID, ":Helper")
			int partial=h.alloc(70);h.memory.writeWord(partial,h.readWord(spec));h.memory.writeLong(partial+2,h.readLong(spec+2));
			h.rt.toolbox.writePascal(partial+6,":Helper",63);
			int conn=h.alloc(4),mainAddr=h.alloc(4),err=h.alloc(256);
			h.eq("GetDiskFragment of a partial pathname",0,h.call("GetDiskFragment",partial,0,0,h.pstr("Helper"),5,conn,mainAddr,err));

			int quitProc=h.tvector("TickCount"); // never called: only the table entries are compared
			h.eq("AEInstallEventHandler (program)",0,h.call("AEInstallEventHandler",AEVT,QUIT,quitProc,1,0));
			int ownMap=h.call("CurResFile");

			// LaunchApplication: extended LaunchParamBlockRec, launchContinue|launchNoFileFlags
			int block=h.alloc(44);h.memory.writeWord(block+6,0x4c43);h.memory.writeLong(block+8,32);h.memory.writeWord(block+14,0x4200);h.memory.writeLong(block+16,spec);
			h.eq("LaunchApplication",0,h.call("LaunchApplication",block));
			int serial=h.readLong(block+24);
			h.check("the helper has a serial number of its own",serial!=0&&serial!=h.rt.app.serialNumber);
			int event=h.alloc(16);
			for(int i=0;i<50&&!helperRan;i++)h.call("WaitNextEvent",0xffff,event,1,0);
			if(helperFailure!=null)throw new AssertionError(helperFailure);
			h.check("the helper ran at the program's WaitNextEvent",helperRan);
			h.eq("the helper's serial number",serial,helperSerial);
			h.check("the helper's CurResFile is its own file",helperResFile!=ownMap&&helperResFile>0);
			h.eq("the program's CurResFile after the helper's turn",ownMap,h.call("CurResFile"));
			h.eq("the helper's own 'quit' handler (refcon)",2,helperRefcon);
			int handler=h.alloc(4),refcon=h.alloc(4);
			h.eq("AEGetEventHandler (program)",0,h.call("AEGetEventHandler",AEVT,QUIT,handler,refcon,0));
			h.eq("the program's 'quit' handler is still its own",1,h.readLong(refcon));

			// 'quit' to the helper's serial number: its WaitNextEvent gets it, the program's queue does not
			int address=h.alloc(8),ae=h.alloc(8),reply=h.alloc(8);
			h.eq("AECreateDesc",0,h.call("AECreateDesc",PSN,block+20,8,address)); // the ProcessSerialNumber LaunchApplication answered
			h.eq("AECreateAppleEvent",0,h.call("AECreateAppleEvent",AEVT,QUIT,address,-1,0,ae));
			h.eq("AESend to the helper",0,h.call("AESend",ae,reply,1,0,-1,0,0));
			for(int i=0;i<50&&!helperDone;i++){
				int got=h.call("WaitNextEvent",0xffff,event,1,0);
				if((got&0xff)!=0&&h.readWord(event)==23)throw new AssertionError("the helper's Apple event came to the program");}
			if(helperFailure!=null)throw new AssertionError(helperFailure);
			h.check("the helper got its 'quit'",helperQuit);
			h.eq("the helper's high-level event class",AEVT,helperEventClass);
			h.check("the helper's main routine returned",helperDone);
			for(int i=0;i<5;i++)h.call("WaitNextEvent",0xffff,event,1,0);
			h.check("the helper's task ended",!h.rt.toolbox.threads.isProgram(serial));
			helperFile.delete();
		});
	}

	/** The helper's main (on its own task): its file, its handler, then its event loop until 'quit' comes. */
	static void helper(PpcCarbonHarness h) throws Exception {
		try{
			helperRan=true;
			helperResFile=h.call("CurResFile");
			int quitProc=h.tvector("TickCount");
			h.eq("AEInstallEventHandler (helper)",0,h.call("AEInstallEventHandler",AEVT,QUIT,quitProc,2,0));
			int handler=h.alloc(4),refcon=h.alloc(4);
			h.eq("AEGetEventHandler (helper)",0,h.call("AEGetEventHandler",AEVT,QUIT,handler,refcon,0));
			helperRefcon=h.readLong(refcon);
			helperSerial=serialOfHelper(h);
			int event=h.alloc(16);
			for(int i=0;i<200&&!helperQuit;i++){
				int got=h.call("WaitNextEvent",0xffff,event,0x7fffffff,0);
				if((got&0xff)!=0&&h.readWord(event)==23){helperQuit=true;helperEventClass=h.readLong(event+2);}
			}
		}catch(Throwable t){helperFailure="helper: "+t;}
		helperDone=true;
	}
	/** The serial number the running program task has (what LaunchApplication answered for it). */
	static int serialOfHelper(PpcCarbonHarness h){
		for(int s=1;s<10000;s++)if(h.rt.toolbox.threads.isProgram(s))return s;
		return 0;
	}
}
