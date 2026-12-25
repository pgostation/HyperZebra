import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread Manager threads of a PowerPC program (ThreadManager68k coroutines): a hand-built PEF application whose main
 * routine makes two threads (NewThreadEntryUPP + NewThread through the InterfaceLib bridge) that take turns in a ring -
 * main -> A -> B -> main - with YieldToThread. Every yield runs deeper in the emulator than the thread it goes to (a thread
 * is entered through Mixed Mode, its Thread Manager calls go through the Toolbox bridge), which a register swap cannot
 * resume. Then a third thread runs once and is disposed while it is parked inside YieldToThread (its Java stack unwinds).
 * Checks the order of the turns, the results, GetCurrentThread in each thread, a PowerPC stack per thread, and that no
 * carrier Java thread is left once the program has ended. Headless.
 */
public class PpcThreadTest {
	// data section layout (r2 = TOC = the data section)
	static final int TV_MAIN=0,TV_ENTRY=8,CNT=16,ID=28,RESULT=40,SEEN=52,NEXT=64,LIMIT=76,SP=88,CNT_MAIN=100,ERR=104,MARKER=108,UPP=112,
		DISPOSE_ERR=116,STATE_ERR=120,STATE=124,LOG_INDEX=128,LOG=132,LOG_MAX=32,IMPORTS=300,MAIN_SP=324,DATA_SIZE=400;
	static final String[] IMPORT_NAMES={"NewThreadEntryUPP","NewThread","YieldToThread","GetCurrentThread","DisposeThread","GetThreadState"};
	static final int UPP_FN=0,NEW_THREAD=1,YIELD=2,CURRENT=3,DISPOSE=4,GET_STATE=5;

	/** A tiny PowerPC assembler with labels for the conditional branches. */
	static final class Asm {
		final List<Integer> words=new ArrayList<Integer>();final Map<String,Integer> labels=new HashMap<String,Integer>();
		final List<Object[]> fixups=new ArrayList<Object[]>();
		int here(){return words.size()*4;}
		void w(int v){words.add(v);}
		void label(String name){labels.put(name,here());}
		static int d(int op,int rt,int ra,int imm){return op<<26|rt<<21|ra<<16|(imm&0xffff);}
		void lwz(int rt,int disp,int ra){w(d(32,rt,ra,disp));}
		void stw(int rs,int disp,int ra){w(d(36,rs,ra,disp));}
		void addi(int rt,int ra,int v){w(d(14,rt,ra,v));}
		void li(int rt,int v){addi(rt,0,v);}
		void lis(int rt,int v){w(d(15,rt,0,v));}
		void mr(int ra,int rs){w(31<<26|rs<<21|ra<<16|rs<<11|444<<1);}
		void or(int ra,int rs,int rb){w(31<<26|rs<<21|ra<<16|rb<<11|444<<1);}
		void add(int rt,int ra,int rb){w(31<<26|rt<<21|ra<<16|rb<<11|266<<1);}
		void slwi(int ra,int rs,int n){w(21<<26|rs<<21|ra<<16|n<<11|0<<6|(31-n)<<1);}
		void cmpwi(int ra,int v){w(d(11,0,ra,v));}
		void cmpw(int ra,int rb){w(31<<26|ra<<16|rb<<11);}
		void bc(int bo,int bi,String target){fixups.add(new Object[]{here(),target});w(16<<26|bo<<21|bi<<16);}
		void blt(String t){bc(12,0,t);}
		void bge(String t){bc(4,0,t);}
		void bne(String t){bc(4,2,t);}
		void prologue(){w(0x7c0802a6);stw(0,8,1);w(d(37,1,1,-96));stw(31,88,1);stw(30,84,1);} // mflr r0; stw r0,8(r1); stwu r1,-96(r1)
		void epilogue(){lwz(31,88,1);lwz(30,84,1);addi(1,1,96);lwz(0,8,1);w(0x7c0803a6);w(0x4e800020);} // ...; mtlr r0; blr
		/** A cross-TOC call through the import slot (a TVector pointer in the data section), as the compilers' glue does. */
		void call(int importIndex){lwz(12,IMPORTS+4*importIndex,2);stw(2,20,1);lwz(0,0,12);lwz(2,4,12);w(0x7c0903a6);w(0x4e800421);lwz(2,20,1);}
		/** log[logIndex++] = r3 (up to LOG_MAX entries); uses r4 and r5. */
		void log(String skip){lwz(4,LOG_INDEX,2);cmpwi(4,LOG_MAX);bge(skip);slwi(5,4,2);add(5,5,2);stw(3,LOG,5);addi(4,4,1);stw(4,LOG_INDEX,2);label(skip);}
		byte[] bytes(){
			for(Object[] f:fixups){int at=(Integer)f[0];Integer to=labels.get((String)f[1]);if(to==null)throw new IllegalStateException("no label "+f[1]);words.set(at/4,words.get(at/4)|((to-at)&0xfffc));}
			byte[] b=new byte[words.size()*4];for(int i=0;i<words.size();i++)put(b,4*i,words.get(i));return b;
		}
	}

	static void newThread(Asm a,int index){
		a.li(3,1);a.lwz(4,UPP,2);a.li(5,index);a.li(6,0);a.li(7,0);a.addi(8,2,RESULT+4*index);a.addi(9,2,ID+4*index);
		a.call(NEW_THREAD);a.lwz(4,ERR,2);a.or(4,4,3);a.stw(4,ERR,2);
	}

	/** The code section: main at 0, the thread entry after it; returns {code, entry offset}. */
	static Object[] code(){
		Asm a=new Asm();
		// main
		a.prologue();a.stw(1,MAIN_SP,2);
		a.addi(3,2,TV_ENTRY);a.call(UPP_FN);a.stw(3,UPP,2);
		newThread(a,0);newThread(a,1);
		a.lwz(4,ID+4,2);a.stw(4,NEXT,2);                      // A yields to B,
		a.li(4,2);a.stw(4,NEXT+4,2);a.stw(4,NEXT+8,2);         // B and C to the application thread
		a.li(4,5);a.stw(4,LIMIT,2);a.stw(4,LIMIT+4,2);a.lis(4,0x10);a.stw(4,LIMIT+8,2); // C never finishes by itself
		a.li(31,0);
		a.label("loop");
		a.lwz(4,CNT_MAIN,2);a.addi(4,4,1);a.stw(4,CNT_MAIN,2);
		a.li(3,9);a.log("mlog");
		a.lwz(3,ID,2);a.call(YIELD);
		a.addi(31,31,1);a.cmpwi(31,200);a.bge("after");
		a.lwz(4,RESULT,2);a.cmpwi(4,0x5600);a.bne("loop");
		a.lwz(4,RESULT+4,2);a.cmpwi(4,0x5601);a.bne("loop");
		a.label("after");
		newThread(a,2);
		a.lwz(3,ID+8,2);a.call(YIELD);                        // C runs once and yields back from inside its loop
		a.lwz(3,ID+8,2);a.li(4,0);a.li(5,0);a.call(DISPOSE);a.stw(3,DISPOSE_ERR,2);
		a.lwz(3,ID+8,2);a.addi(4,2,STATE);a.call(GET_STATE);a.stw(3,STATE_ERR,2);
		a.lwz(3,ID+8,2);a.call(YIELD);                        // C is gone: nothing to switch to
		a.li(4,0x1234);a.stw(4,MARKER,2);
		a.li(3,0);a.epilogue();
		// pascal void* entry(void* index)
		int entry=a.here();
		a.prologue();
		a.mr(31,3);a.slwi(30,31,2);a.add(30,30,2);            // r30 = TOC + 4*index
		a.stw(1,SP,30);
		a.addi(3,30,SEEN);a.call(CURRENT);
		a.label("tloop");
		a.lwz(4,CNT,30);a.addi(4,4,1);a.stw(4,CNT,30);
		a.addi(3,31,1);a.log("tlog");
		a.lwz(3,NEXT,30);a.call(YIELD);
		a.lwz(4,CNT,30);a.lwz(5,LIMIT,30);a.cmpw(4,5);a.blt("tloop");
		a.addi(3,31,0x5600);
		a.epilogue();
		return new Object[]{a.bytes(),entry};
	}

	/** A PEF container: code, unpacked data (two TVectors, the import slots), a loader importing from InterfaceLib; main = the data's first TVector. */
	static byte[] pef(){
		Object[] c=code();byte[] codeSection=(byte[])c[0];int entry=(Integer)c[1];
		byte[] data=new byte[DATA_SIZE];put(data,TV_MAIN,0);put(data,TV_ENTRY,entry); // code offsets, relocated by sectC; the TOCs by sectD
		ByteArrayOutputStream strings=new ByteArrayOutputStream();
		int libName=strings.size();write(strings,"InterfaceLib\0");
		int[] names=new int[IMPORT_NAMES.length];for(int i=0;i<names.length;i++){names[i]=strings.size();write(strings,IMPORT_NAMES[i]+"\0");}
		// section 1: RelocTVector8 x2 (the TVectors), RelocIncrPosition to the import slots, RelocImportRun x6
		short[] relocs={(short)(0x4000|(3<<9)|(2-1)),(short)(0x8000|(IMPORTS-16-1)),(short)(0x4000|(5<<9)|(IMPORT_NAMES.length-1))};
		int libs=24,syms=4*IMPORT_NAMES.length,relocHeader=12;
		int relocInstrOffset=56+libs+syms+relocHeader,stringsOffset=relocInstrOffset+relocs.length*2,hashOffset=(stringsOffset+strings.size()+3)&~3;
		ByteArrayOutputStream loader=new ByteArrayOutputStream();
		byte[] lh=new byte[56];put(lh,0,1);put(lh,4,TV_MAIN);put(lh,8,-1);put(lh,16,-1); // main: section 1 (data) offset 0; no init/term
		put(lh,24,1);put(lh,28,IMPORT_NAMES.length);put(lh,32,1);put(lh,36,relocInstrOffset);put(lh,40,stringsOffset);put(lh,44,hashOffset);put(lh,48,0);put(lh,52,0);
		loader.write(lh,0,56);
		byte[] lib=new byte[24];put(lib,0,libName);put(lib,12,IMPORT_NAMES.length);put(lib,16,0);loader.write(lib,0,24);
		for(int n:names){byte[] s=new byte[4];put(s,0,(Pef.CLASS_TVECTOR<<24)|n);loader.write(s,0,4);}
		byte[] rh=new byte[12];rh[0]=0;rh[1]=1;put(rh,4,relocs.length);put(rh,8,0);loader.write(rh,0,12);
		for(short r:relocs){loader.write(r>>>8);loader.write(r);}
		loader.write(strings.toByteArray(),0,strings.size());
		while(loader.size()<hashOffset)loader.write(0);
		loader.write(new byte[4],0,4); // one empty hash slot, no exports
		byte[] loaderSection=loader.toByteArray();
		int headers=40+3*28,codeOff=headers,dataOff=(codeOff+codeSection.length+15)&~15,loaderOff=(dataOff+data.length+15)&~15;
		byte[] f=new byte[loaderOff+loaderSection.length];
		put(f,0,0x4a6f7921);put(f,4,0x70656666);put(f,8,0x70777063);put(f,12,1);f[33]=3;f[35]=2;
		int h=40;put(f,h,-1);put(f,h+8,codeSection.length);put(f,h+12,codeSection.length);put(f,h+16,codeSection.length);put(f,h+20,codeOff);f[h+24]=Pef.KIND_CODE;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+8,data.length);put(f,h+12,data.length);put(f,h+16,data.length);put(f,h+20,dataOff);f[h+24]=Pef.KIND_UNPACKED_DATA;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+16,loaderSection.length);put(f,h+20,loaderOff);f[h+24]=Pef.KIND_LOADER;
		System.arraycopy(codeSection,0,f,codeOff,codeSection.length);System.arraycopy(data,0,f,dataOff,data.length);System.arraycopy(loaderSection,0,f,loaderOff,loaderSection.length);
		return f;
	}

	/** 'cfrg' 0 with one member: the PowerPC application in the whole data fork. */
	static byte[] cfrg(){
		String name="ThreadTest";int entrySize=(43+name.length()+3)&~3;
		byte[] b=new byte[32+entrySize];put(b,8,1);b[31]=1;
		int p=32;put(b,p,0x70777063);put(b,p+8,1);put(b,p+12,1);b[p+22]=1;b[p+23]=1; // usage application, in the data fork
		b[p+40]=(byte)(entrySize>>>8);b[p+41]=(byte)entrySize;b[p+42]=(byte)name.length();
		for(int i=0;i<name.length();i++)b[p+43+i]=(byte)name.charAt(i);
		return b;
	}

	static int carriersAlive(){int n=0;for(Thread t:Thread.getAllStackTraces().keySet())if(t.getName().startsWith("Thread Manager thread")&&t.isAlive())n++;return n;}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PpcThreadApp");file.delete();
		java.nio.file.Files.write(file.toPath(),pef());
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cfrg"),0,null,0,cfrg()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,0x40,0,0,0,0x40,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(20000);
		if(!process.finished)throw new AssertionError("the program did not finish: "+process.exitMessage);
		if(process.exitMessage!=null)throw new AssertionError("the program failed: "+process.exitMessage);
		int base=process.ppc.application.instance.sectionAddress[1];
		M68kMemory m=process.memory;
		int logLength=m.readLong(base+LOG_INDEX);StringBuilder log=new StringBuilder();
		for(int i=0;i<Math.min(logLength,LOG_MAX);i++){if(i>0)log.append(',');log.append(m.readLong(base+LOG+4*i));}
		int[] cnt=new int[3],id=new int[3],result=new int[3],seen=new int[3],sp=new int[3];
		for(int i=0;i<3;i++){cnt[i]=m.readLong(base+CNT+4*i);id[i]=m.readLong(base+ID+4*i);result[i]=m.readLong(base+RESULT+4*i);seen[i]=m.readLong(base+SEEN+4*i);sp[i]=m.readLong(base+SP+4*i);}
		int marker=m.readLong(base+MARKER),err=m.readLong(base+ERR),mainTurns=m.readLong(base+CNT_MAIN),disposeErr=m.readLong(base+DISPOSE_ERR),stateErr=m.readLong(base+STATE_ERR),mainSp=m.readLong(base+MAIN_SP);
		System.out.printf("log %s%nturns main %d A %d B %d C %d; ids %d %d %d seen %d %d %d; results $%X $%X; NewThread %d DisposeThread %d GetThreadState %d; r1 main %08X A %08X B %08X C %08X%n",
			log,mainTurns,cnt[0],cnt[1],cnt[2],id[0],id[1],id[2],seen[0],seen[1],seen[2],result[0],result[1],err,disposeErr,stateErr,mainSp,sp[0],sp[1],sp[2]);
		if(marker!=0x1234)throw new AssertionError("main did not reach its end");
		if(err!=0)throw new AssertionError("NewThread failed: "+err);
		if(!log.toString().equals("9,1,2,9,1,2,9,1,2,9,1,2,9,1,2,9,3"))throw new AssertionError("the threads did not take their turns in the ring main -> A -> B: "+log);
		if(cnt[0]!=5||cnt[1]!=5||mainTurns!=6)throw new AssertionError("turns: main "+mainTurns+" A "+cnt[0]+" B "+cnt[1]);
		if(result[0]!=0x5600||result[1]!=0x5601)throw new AssertionError("the threads' results did not reach NewThread's result locations");
		for(int i=0;i<3;i++)if(id[i]<3||seen[i]!=id[i])throw new AssertionError("GetCurrentThread in thread "+i+" answered "+seen[i]+", NewThread made "+id[i]);
		if(cnt[2]!=1)throw new AssertionError("thread C ran "+cnt[2]+" times before it was disposed");
		if(disposeErr!=0)throw new AssertionError("DisposeThread of the parked thread: "+disposeErr);
		if(stateErr!=-618)throw new AssertionError("GetThreadState of the disposed thread answered "+stateErr+" (threadNotFoundErr expected)");
		// threads alive at the same time have PowerPC stacks of their own (C comes after A and B ended and may reuse theirs)
		int[][] together={{mainSp,sp[0]},{mainSp,sp[1]},{sp[0],sp[1]},{mainSp,sp[2]}};
		for(int[] p:together)if(Math.abs((long)p[0]-p[1])<64*1024)throw new AssertionError(String.format("two threads share a PowerPC stack: r1 %08X and %08X",p[0],p[1]));
		for(int i=0;i<50&&carriersAlive()>0;i++)Thread.sleep(20);
		if(carriersAlive()!=0)throw new AssertionError(carriersAlive()+" Thread Manager carrier thread(s) left after the program ended");
		System.out.println("PowerPC Thread Manager test passed ("+process.ppc.cpu.instructions+" PowerPC instructions).");
		System.exit(0);
	}

	static void write(ByteArrayOutputStream out,String s){byte[] b=s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);out.write(b,0,b.length);}
	static void put(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
}
