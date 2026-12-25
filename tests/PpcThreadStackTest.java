import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thread Manager threads of a PowerPC program that share one Java stack (-Dhz68k.threads=stack, ThreadManager68k.Loop: the
 * browser's player, which has one thread), headless in a Carbon program (PpcCarbonHarness). The threads are small PowerPC
 * routines assembled into guest memory; the main thread is the test's body, deep inside the emulator at each of its yields.
 * Covers: a thread run by the main thread's WaitNextEvent; turns between threads and the main one, results, terminators and
 * switchers; a thread that yields inside a callback while another runs on top of it; that thread disposed there by the one
 * above, which goes on afterwards in another loop and still finds its setjmp; a thread that disposes itself inside a
 * callback; stacks of their own. With -Dhz68k.threads=coroutine the same program gives the same turns (but for the
 * thread under another, which only there can be passed over).
 */
public class PpcThreadStackTest {
	static final int LOG_INDEX=128,LOG=132,LOG_MAX=32,IMPORTS=300,TOC_SIZE=400;
	static final String[] IMPORT_NAMES={"YieldToAnyThread","DisposeThread","CallUniversalProc","ThreadCurrentStackSpace"};
	static final int YIELD=0,DISPOSE=1,CALL=2,SPACE=3,SETJMP=4,LONGJMP=5;
	static int TURNS,CALLER,CALLBACK,SURVIVOR,SUICIDE;

	static int[] routines(){
		PpcMultiprocessingTest.Asm a=new PpcMultiprocessingTest.Asm();
		// turns(S: tag, count, sp, free stack): log the tag and yield, count times; returns $100 + tag
		TURNS=a.here();a.prologue();a.stw(1,8,31);a.li(3,1);a.addi(4,31,12);a.call(SPACE);
		a.label("t_loop");a.lwz(3,0,31);a.log("t_log");a.call(YIELD);
		a.lwz(4,4,31);a.addi(4,4,-1);a.stw(4,4,31);a.cmpwi(4,0);a.bne("t_loop");
		a.lwz(3,0,31);a.addi(3,3,0x100);a.epilogue();
		// caller(S: tag, -, -, -, callback UPP): the callback, through Mixed Mode, then log $20 + tag
		CALLER=a.here();a.prologue();a.lwz(3,16,31);a.li(4,0xc1);a.mr(5,31);a.call(CALL); // C (long)
		a.lwz(3,0,31);a.addi(3,3,0x20);a.log("c_log");a.lwz(3,0,31);a.epilogue();
		// callback(S): log the tag, yield, log $10 + tag
		CALLBACK=a.here();a.prologue();a.lwz(3,0,31);a.log("b_log");a.call(YIELD);a.lwz(3,0,31);a.addi(3,3,0x10);a.log("b_log2");a.li(3,0);a.epilogue();
		// survivor(S: tag, the thread to dispose, its error, -, -, jmp_buf at +32)
		SURVIVOR=a.here();a.prologue();a.addi(3,31,32);a.call(SETJMP);a.cmpwi(3,0);a.bne("s_again");
		a.lwz(3,4,31);a.li(4,0);a.li(5,0);a.call(DISPOSE);a.stw(3,8,31);
		a.lwz(3,0,31);a.log("s_log");a.call(YIELD);
		a.lwz(3,0,31);a.addi(3,3,1);a.log("s_log2");
		a.addi(3,31,32);a.li(4,0x55);a.call(LONGJMP);a.li(3,-1);a.log("s_log3"); // (never)
		a.label("s_again");a.log("s_log4");a.li(3,0x66);a.epilogue();
		// suicide(S): DisposeThread(kCurrentThreadID, $77, false) - as a callback
		SUICIDE=a.here();a.prologue();a.li(3,1);a.li(4,0x77);a.li(5,0);a.call(DISPOSE);a.li(3,-2);a.log("k_log");a.epilogue(); // (never goes on)
		return a.code();
	}

	static String takeLog(PpcCarbonHarness h,int toc) throws Exception {
		StringBuilder b=new StringBuilder();int n=h.readLong(toc+LOG_INDEX);
		for(int i=0;i<n;i++){if(i>0)b.append(',');b.append(Integer.toHexString(h.readLong(toc+LOG+4*i)));}
		h.memory.writeLong(toc+LOG_INDEX,0);return b.toString();
	}
	static void log(PpcCarbonHarness h,int toc,int v) throws Exception {int n=h.readLong(toc+LOG_INDEX);h.memory.writeLong(toc+LOG+4*n,v);h.memory.writeLong(toc+LOG_INDEX,n+1);}
	static int javaThreads(){int n=0;for(Thread t:Thread.getAllStackTraces().keySet())if(t.getName().startsWith("Thread Manager thread")&&t.isAlive())n++;return n;}

	public static void main(String[] args) throws Exception {
		if(System.getProperty("hz68k.threads")==null)System.setProperty("hz68k.threads","stack");
		final boolean stack=System.getProperty("hz68k.threads").equals("stack");
		PpcCarbonHarness.run("ThreadStack",h->{
			int toc=h.alloc(TOC_SIZE);
			for(int i=0;i<IMPORT_NAMES.length;i++)h.memory.writeLong(toc+IMPORTS+4*i,h.tvector(IMPORT_NAMES[i]));
			h.memory.writeLong(toc+IMPORTS+4*SETJMP,h.rt.nativeSymbol("StdCLib","setjmp",Pef.CLASS_TVECTOR,false));
			h.memory.writeLong(toc+IMPORTS+4*LONGJMP,h.rt.nativeSymbol("StdCLib","longjmp",Pef.CLASS_TVECTOR,false));
			int[] code=routines();int at=h.rt.allocate(code.length*4,16);for(int i=0;i<code.length;i++)h.memory.writeLong(at+4*i,code[i]);
			final Map<Integer,Integer> tv=new HashMap<Integer,Integer>();
			for(int entry:new int[]{TURNS,CALLER,CALLBACK,SURVIVOR,SUICIDE}){int p=h.alloc(8);h.memory.writeLong(p,at+entry);h.memory.writeLong(p+4,toc);tv.put(entry,p);}
			int idPtr=h.alloc(4),resultA=h.alloc(4),resultB=h.alloc(4),statePtr=h.alloc(4);

			// 1. before the program ever yields itself, its event calls give the threads their turns
			int a=h.alloc(300),b=h.alloc(300);
			h.memory.writeLong(a,1);h.memory.writeLong(a+4,2);
			h.eq("NewThread",0,h.call("NewThread",1,tv.get(TURNS),a,0,0,resultA,idPtr));int idA=h.readLong(idPtr);
			int event=h.alloc(16);
			log(h,toc,9);h.call("WaitNextEvent",0xffff,event,0,0);log(h,toc,9);
			h.eq("a turn at WaitNextEvent","9,1,9",takeLog(h,toc));

			// 2. turns between two threads and the main one; switchers and a terminator; results
			final List<String> procs=new ArrayList<String>();
			int in=h.rt.nativeVector("switch in",(r,c)->{procs.add("in "+r.arg(0)+"/"+r.arg(1));r.ret(0);}),
				out=h.rt.nativeVector("switch out",(r,c)->{procs.add("out "+r.arg(0)+"/"+r.arg(1));r.ret(0);}),
				end=h.rt.nativeVector("terminator",(r,c)->{procs.add("end "+r.arg(0)+"/"+r.arg(1));r.ret(0);});
			h.memory.writeLong(b,2);h.memory.writeLong(b+4,2);
			h.eq("NewThread B",0,h.call("NewThread",1,tv.get(TURNS),b,40000,0,resultB,idPtr));int idB=h.readLong(idPtr);
			h.eq("SetThreadSwitcher in",0,h.call("SetThreadSwitcher",idB,in,71,1));h.eq("SetThreadSwitcher out",0,h.call("SetThreadSwitcher",idB,out,72,0));
			h.eq("SetThreadTerminator",0,h.call("SetThreadTerminator",idB,end,73));
			for(int i=0;i<4;i++){h.eq("YieldToAnyThread",0,h.call("YieldToAnyThread"));log(h,toc,9);}
			h.eq("turns","1,2,9,2,9,9,9",takeLog(h,toc));
			h.eq("A's result",0x101,h.readLong(resultA));h.eq("B's result",0x102,h.readLong(resultB));
			h.eq("B's procedures","[in "+idB+"/71, out "+idB+"/72, in "+idB+"/71, out "+idB+"/72, in "+idB+"/71, end "+idB+"/73]",procs.toString());
			h.eq("A is gone",-618,h.call("GetThreadState",idA,statePtr));
			h.check("B's stack "+Integer.toHexString(h.readLong(b+8)),Math.abs((long)h.readLong(b+8)-h.rt.cpu.r[1])>64*1024);
			h.check("B's free stack "+h.readLong(b+12),h.readLong(b+12)>=30000);

			// 3. a thread yields inside a callback: another one runs on top of it, and it goes on when that one yields
			int upp=h.call("NewRoutineDescriptor",tv.get(CALLBACK),0xc1,1);
			h.memory.writeLong(a,3);h.memory.writeLong(a+16,upp);h.memory.writeLong(b,4);h.memory.writeLong(b+4,1);
			h.call("NewThread",1,tv.get(CALLER),a,0,0,resultA,idPtr);h.call("NewThread",1,tv.get(TURNS),b,0,0,resultB,idPtr);
			for(int i=0;i<4;i++){h.call("YieldToAnyThread");log(h,toc,9);}
			h.eq("turns through a callback",stack?"3,4,13,23,9,9,9,9":"3,4,9,13,23,9,9,9",takeLog(h,toc));
			h.eq("the caller's result",3,h.readLong(resultA));h.eq("the other's result",0x104,h.readLong(resultB));

			// 4. the thread on top disposes the one below, gives its turn to the main thread and goes on in another loop; its
			//    setjmp was made in the first one
			h.memory.writeLong(a,5);h.call("NewThread",1,tv.get(CALLER),a,0,0,resultA,idPtr);int below=h.readLong(idPtr);
			h.memory.writeLong(b,6);h.memory.writeLong(b+4,below);h.memory.writeLong(resultB,0);h.call("NewThread",1,tv.get(SURVIVOR),b,0,0,resultB,idPtr);
			h.call("YieldToAnyThread");log(h,toc,9);
			h.eq("DisposeThread of the thread below",0,h.readLong(b+8));h.eq("it is gone",-618,h.call("GetThreadState",below,statePtr));
			h.call("YieldToAnyThread");log(h,toc,9);
			h.eq("turns after the disposal","5,6,9,7,55,9",takeLog(h,toc));h.eq("the survivor's result",0x66,h.readLong(resultB));

			// 5. a thread disposes itself inside a callback
			h.memory.writeLong(a,8);h.memory.writeLong(a+16,h.call("NewRoutineDescriptor",tv.get(SUICIDE),0xc1,1));h.memory.writeLong(resultA,0);
			h.call("NewThread",1,tv.get(CALLER),a,0,0,resultA,idPtr);int self=h.readLong(idPtr);
			h.call("YieldToAnyThread");log(h,toc,9);
			h.eq("turns after a thread disposed itself","9",takeLog(h,toc));h.eq("its result",0x77,h.readLong(resultA));
			h.eq("it is gone",-618,h.call("GetThreadState",self,statePtr));
			h.eq("only the main thread is left",false,h.rt.toolbox.threads.active());
			// 6. left behind when the program ends
			h.memory.writeLong(b,7);h.memory.writeLong(b+4,100);h.call("NewThread",1,tv.get(TURNS),b,0,0,0,idPtr);h.call("YieldToAnyThread");
			h.eq("the last thread ran","7",takeLog(h,toc));
			h.eq("Java threads",stack?0:1,javaThreads());
		});
		for(int i=0;i<100&&javaThreads()>0;i++)Thread.sleep(20);
		if(javaThreads()!=0)throw new AssertionError("Java threads left after the program ended");
		System.out.println("PowerPC threads on one Java stack: passed ("+System.getProperty("hz68k.threads")+").");
		System.exit(0);
	}
}
