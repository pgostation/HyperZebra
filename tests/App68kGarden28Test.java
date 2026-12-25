import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden28-47 sweep (Nov 2 2026):
 * <ul>
 * <li>Communications Toolbox tools are known by their Mac names. SITcomm 1.0 asks FTGetProcID for "Aladdin X/YMODEM Tool",
 * whose file is "Aladdin X:YMODEM Tool" on the host; the host name was compared and SITcomm said it "Couldn't find the
 * requested file transfer tool".</li>
 * <li>A movie controller set to play its selection (mcActionSetSelectionBegin/Duration + mcActionSetPlaySelection) plays only
 * that part of the movie, as SetMovieActiveSegment does: playback starts at the segment's start and stops at its end. A Hard
 * Day's Night's Movie XCMD plays its clips so and waits for the rate to drop; the whole movie ran on and the demo never
 * left its first clip card.</li>
 * </ul>
 * Headless.
 */
public class App68kGarden28Test {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		toolNamedByMacName();
		File dir=Files.createTempDirectory("hz-garden28").toFile().getCanonicalFile();
		try{controllerPlaysItsSelection(new File(dir,"S"));}
		finally{deleteTree(dir);}
		System.out.println("App68kGarden28Test passed");
		System.exit(0);
	}

	static void toolNamedByMacName() throws Exception {
		File tool=new File(Extensions68k.folder(),"Garden28 X:Y Tool");
		tool.getParentFile().mkdirs();
		try{
			Files.write(tool.toPath(),new byte[0]);
			ResourceFile68k fork=new ResourceFile68k(tool);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("fbnd"),-32512,null,0,new byte[]{(byte)0xff,(byte)0xff}));
			ResourceFile68k.writeForkBytes(tool,fork.serialize(),ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(tool,new byte[]{'f','b','n','d','G','2','8','f',0,0,0,0,0,0,0,0});
			M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
			int portVar=memory.allocate(4,2);cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],portVar);api.handle(cpu,0xa874,0x40fe); // a first trap gives the toolbox its CPU
			int name=memory.allocate(64,2);byte[] n="Garden28 X/Y Tool".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);memory.writeByte(name,n.length);memory.load(name+1,n);
			int glue=TOP-16;memory.writeWord(glue,0x0207);memory.writeLong(glue+2,name);cpu.a[0]=glue;cpu.a[7]=glue;api.handle(cpu,0xa08b,0x4300); // FTGetProcID(name)
			int procID=(short)cpu.d[0];
			check(procID>0,"FTGetProcID finds the tool by its Mac name ('/' is ':' on the host): "+procID);
			int back=memory.allocate(64,2);memory.writeWord(glue,0x0206);memory.writeLong(glue+2,back);memory.writeWord(glue+6,procID);cpu.a[0]=glue;cpu.a[7]=glue;api.handle(cpu,0xa08b,0x4302); // FTGetToolName(procID, name)
			StringBuilder s=new StringBuilder();for(int i=1;i<=memory.readByte(back);i++)s.append((char)memory.readByte(back+i));
			check(s.toString().equals("Garden28 X/Y Tool"),"FTGetToolName gives the Mac name: "+s);
		}finally{tool.delete();}
	}

	/** A four-second movie (two frames of 2 s, time scale 600) whose controller plays the selection 600..900. */
	static void controllerPlaysItsSelection(File dir) throws Exception {
		OStack stack=App68kRinaldiXcmdTest.stackIn(dir,"S");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox set up
		Toolbox68k tb=api.application();
		int vRef=tb.files.volumeRefNumFor(dir),dirId=tb.files.directoryIdFor(dir);
		int spec=memory.allocate(70,2);memory.writeWord(spec,vRef);memory.writeLong(spec+2,dirId);byte[] n="Clip".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);memory.writeByte(spec+6,n.length);memory.load(spec+7,n);
		check(qt(cpu,memory,api,0x0001,2)==0,"EnterMovies");
		int refPtr=memory.allocate(2,2),moviePtr=memory.allocate(4,2);
		check(qt(cpu,memory,api,0x0191,2,l(spec),l(0x54564f44),w(0),l(0x80000000),l(refPtr),l(moviePtr))==0,"CreateMovieFile");
		int movie=memory.readLong(moviePtr),w=16,h=16;
		int track=qt(cpu,memory,api,0x0188,4,l(movie),l(w<<16),l(h<<16),w(0)); // NewMovieTrack
		int media=qt(cpu,memory,api,0x018e,4,l(track),l(0x76696465),l(600),l(0),l(0)); // NewTrackMedia(track, 'vide', 600, nil, 0)
		check(qt(cpu,memory,api,0x0072,2,l(media))==0,"BeginMediaEdits");
		int timePtr=memory.allocate(4,2);int[] rgb=new int[w*h];java.util.Arrays.fill(rgb,0xffffff);
		for(int i=0;i<2;i++){byte[] data=ImageCodecs68k.encode(ImageCodecs68k.SMC,rgb,w,h,0x200);
			int dataHandle=api.createHandle(data),desc=api.createHandle(ImageCodecs68k.description(ImageCodecs68k.SMC,w,h,0x200,data.length));
			check(qt(cpu,memory,api,0x007c,2,l(media),l(dataHandle),l(0),l(data.length),l(1200),l(desc),l(1),w(0),l(timePtr))==0,"AddMediaSample "+i);}
		check(qt(cpu,memory,api,0x0073,2,l(media))==0,"EndMediaEdits");
		check(qt(cpu,memory,api,0x0183,2,l(track),l(0),l(0),l(2400),l(0x10000))==0,"InsertMediaIntoTrack");
		check(qt(cpu,memory,api,0x002b,4,l(movie))==2400,"GetMovieDuration");
		int box=memory.allocate(8,2);memory.fill(box,8,0);memory.writeWord(box+4,h);memory.writeWord(box+6,w);
		int mc=qt(cpu,memory,api,0x018a,4,l(movie),l(box),l(0)); // NewMovieController(movie, rect, 0)
		check(mc!=0,"NewMovieController");
		int record=memory.allocate(12,2);
		memory.writeLong(record,0);memory.writeLong(record+4,600);memory.writeLong(record+8,600);
		check(doAction(cpu,memory,api,mc,29,record)==0,"mcActionSetSelectionBegin 600");
		memory.writeLong(record+4,300);
		check(doAction(cpu,memory,api,mc,30,record)==0,"mcActionSetSelectionDuration 300");
		int startPtr=memory.allocate(4,2),durationPtr=memory.allocate(4,2);
		qt(cpu,memory,api,0x015d,0,l(movie),l(startPtr),l(durationPtr)); // GetMovieActiveSegment
		check(memory.readLong(startPtr)==-1,"no active segment while the controller does not play its selection");
		check(doAction(cpu,memory,api,mc,34,1)==0,"mcActionSetPlaySelection true");
		qt(cpu,memory,api,0x015d,0,l(movie),l(startPtr),l(durationPtr));
		check(memory.readLong(startPtr)==600&&memory.readLong(durationPtr)==300,"the selection is the active segment: "+memory.readLong(startPtr)+"+"+memory.readLong(durationPtr));
		check(doAction(cpu,memory,api,mc,8,0x10000)==0,"mcActionPlay");
		int time=qt(cpu,memory,api,0x0039,4,l(movie),l(0));
		check(time>=600&&time<750,"play starts at the segment's start: "+time);
		Thread.sleep(900);
		check(qt(cpu,memory,api,0x002c,4,l(movie))==0,"the movie stops at the segment's end (GetMovieRate 0)");
		time=qt(cpu,memory,api,0x0039,4,l(movie),l(0));
		check(time==900,"and stays at its end: "+time);
		check(doAction(cpu,memory,api,mc,34,0)==0,"mcActionSetPlaySelection false");
		qt(cpu,memory,api,0x015d,0,l(movie),l(startPtr),l(durationPtr));
		check(memory.readLong(startPtr)==-1,"the whole movie plays again");
		qt(cpu,memory,api,0x015c,0,l(movie),l(1200),l(600)); // SetMovieActiveSegment(movie, 1200, 600)
		qt(cpu,memory,api,0x015d,0,l(movie),l(startPtr),l(durationPtr));
		check(memory.readLong(startPtr)==1200&&memory.readLong(durationPtr)==600,"SetMovieActiveSegment / GetMovieActiveSegment");
	}

	// ------------------------------------------------------------------ helpers

	private static long[] l(int v){return new long[]{4,v};}
	private static long[] w(int v){return new long[]{2,v};}
	/** A Movie Toolbox call ($AAAA, selector in D0): the arguments pushed in order, a result of {@code resultSize} bytes (0, 2 or 4). */
	private static int qt(M68kCpu cpu,M68kMemory memory,Mac68kApi api,int selector,int resultSize,long[]... arguments) throws Exception {
		int size=0;for(long[] a:arguments)size+=(int)a[0];
		int sp=TOP-resultSize-size;cpu.a[7]=sp;int at=sp+size;
		for(long[] a:arguments){at-=(int)a[0];if(a[0]==4)memory.writeLong(at,(int)a[1]);else memory.writeWord(at,(int)a[1]);}
		cpu.d[0]=selector;api.handle(cpu,0xaaaa,0x2000);
		return resultSize==4?memory.readLong(TOP-4):resultSize==2?(short)memory.readWord(TOP-2):0;
	}
	/** MCDoAction(mc, action, params) through the Component Manager: result, mc, action, params, then the call's header. */
	private static int doAction(M68kCpu cpu,M68kMemory memory,Mac68kApi api,int mc,int action,int params) throws Exception {
		int sp=TOP-4-4-2-4-4;cpu.a[7]=sp;
		memory.writeLong(sp,(6<<16)|9);memory.writeLong(sp+4,params);memory.writeWord(sp+8,action);memory.writeLong(sp+10,mc);memory.writeLong(sp+14,0);
		cpu.d[0]=0;api.handle(cpu,0xa82a,0x2100);
		return memory.readLong(TOP-4);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
