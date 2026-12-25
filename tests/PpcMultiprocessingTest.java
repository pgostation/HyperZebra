import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Multiprocessing Services (PpcMultiprocessing on ThreadManager68k coroutines), headless in a Carbon program
 * (PpcCarbonHarness). The MP tasks are small PowerPC routines assembled into guest memory that call MPWaitOnQueue,
 * MPNotifyQueue, MPDelayUntil ... through transition vectors as compiled code does, so they really park inside those calls
 * while the main task (the test body, itself parked inside its own MP waits) or another task runs. Covers: two tasks
 * ping-ponging messages through two queues and their termination messages, semaphore timeouts (milliseconds, microseconds,
 * immediate), a task's MPDelayUntil waking the blocked main task, MPDelayUntil on the main task, critical region recursion
 * against a task's timed enter, MPTerminateTask of a parked task, MPExit, a deleted queue waking its waiter, timers firing
 * into a queue and a semaphore (kMPPreserveTimerIDMask, delta/duration times, MPCancelTimer), event groups, notifications,
 * MPRemoteCall onto the main task, task storage, MPYield turns, a task running at the main task's WaitNextEvent, memory
 * services and the library-presence symbols; finally that no task carrier thread is left once the program ended.
 */
public class PpcMultiprocessingTest {
	static final int TIMEOUT=-29296,DELETED=-29295,INSUFFICIENT=-29298,INVALID_ID=-29299,FOREVER=0x7FFFFFFF;
	// the shared TOC: the log and the import slots (TVector pointers)
	static final int LOG_INDEX=128,LOG=132,LOG_MAX=32,IMPORTS=300,TOC_SIZE=400;
	static final String[] IMPORT_NAMES={"MPWaitOnQueue","MPNotifyQueue","MPDelayUntil","MPSignalSemaphore","MPEnterCriticalRegion","MPExitCriticalRegion",
		"MPRemoteCall","MPExit","MPYield","MPCurrentTaskID","MPGetTaskStorageValue","MPSetTaskStorageValue"};
	static final int WAIT=0,NOTIFY=1,DELAY=2,SIGNAL=3,ENTER=4,EXIT=5,REMOTE=6,MPEXIT=7,YIELD=8,CURRENT=9,GET_STORAGE=10,SET_STORAGE=11;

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
		void ori(int ra,int rs,int v){w(d(24,rs,ra,v));}
		void mr(int ra,int rs){w(31<<26|rs<<21|ra<<16|rs<<11|444<<1);}
		void add(int rt,int ra,int rb){w(31<<26|rt<<21|ra<<16|rb<<11|266<<1);}
		void slwi(int ra,int rs,int n){w(21<<26|rs<<21|ra<<16|n<<11|(31-n)<<1);}
		void cmpwi(int ra,int v){w(d(11,0,ra,v));}
		void bc(int bo,int bi,String target){fixups.add(new Object[]{here(),target});w(16<<26|bo<<21|bi<<16);}
		void b(String target){fixups.add(new Object[]{here(),target});w(18<<26);}
		void bge(String t){bc(4,0,t);}
		void bne(String t){bc(4,2,t);}
		void beq(String t){bc(12,2,t);}
		void forever(int r){lis(r,0x7fff);ori(r,r,0xffff);}
		void prologue(){w(0x7c0802a6);stw(0,8,1);w(d(37,1,1,-96));stw(31,88,1);stw(30,84,1);w(0x7c7f1b78);} // mflr r0; stw r0,8(r1); stwu r1,-96(r1); ...; mr r31,r3
		void epilogue(){lwz(31,88,1);lwz(30,84,1);addi(1,1,96);lwz(0,8,1);w(0x7c0803a6);w(0x4e800020);} // ...; mtlr r0; blr
		/** A cross-TOC call through the import slot, as the compilers' glue does. */
		void call(int importIndex){lwz(12,IMPORTS+4*importIndex,2);stw(2,20,1);lwz(0,0,12);lwz(2,4,12);w(0x7c0903a6);w(0x4e800421);lwz(2,20,1);}
		/** log[logIndex++] = r3 (up to LOG_MAX entries); uses r4 and r5. */
		void log(String skip){lwz(4,LOG_INDEX,2);cmpwi(4,LOG_MAX);bge(skip);slwi(5,4,2);add(5,5,2);stw(3,LOG,5);addi(4,4,1);stw(4,LOG_INDEX,2);label(skip);}
		int[] code(){
			for(Object[] f:fixups){int at=(Integer)f[0];Integer to=labels.get((String)f[1]);if(to==null)throw new IllegalStateException("no label "+f[1]);int op=words.get(at/4);
				words.set(at/4,(op>>>26)==18?op|((to-at)&0x03fffffc):op|((to-at)&0xfffc));}
			int[] c=new int[words.size()];for(int i=0;i<c.length;i++)c[i]=words.get(i);return c;
		}
	}

	/** Entry points (code offsets) of the task routines; each takes one parameter: a block S (r31). */
	static int PINGPONG,DELAYER,REGION_TRY,BLOCKER,EXITER,REMOTER,STORAGE,SPINNER,NOTIFIER;
	static int[] routines(){
		Asm a=new Asm();
		// pingpong(S: inQ, outQ, count, first, tag, received): receive, log, send received+1, count times
		PINGPONG=a.here();a.prologue();
		a.lwz(4,12,31);a.cmpwi(4,0);a.beq("pp_loop");
		a.lwz(3,4,31);a.lwz(4,16,31);a.li(5,0);a.li(6,0);a.call(NOTIFY);
		a.label("pp_loop");
		a.lwz(3,0,31);a.addi(4,31,20);a.li(5,0);a.li(6,0);a.forever(7);a.call(WAIT);
		a.cmpwi(3,0);a.bne("pp_out");
		a.lwz(3,20,31);a.log("pp_log");
		a.lwz(3,4,31);a.lwz(4,20,31);a.addi(4,4,1);a.li(5,0);a.li(6,0);a.call(NOTIFY);
		a.lwz(4,8,31);a.addi(4,4,-1);a.stw(4,8,31);a.cmpwi(4,0);a.bne("pp_loop");
		a.lwz(3,16,31);
		a.label("pp_out");a.epilogue();
		// delayer(S: semaphore, AbsoluteTime): MPDelayUntil, then signal
		DELAYER=a.here();a.prologue();a.addi(3,31,4);a.call(DELAY);a.lwz(3,0,31);a.call(SIGNAL);a.li(3,0);a.epilogue();
		// regionTry(S: region, timeout, result): enter (and exit again); returns the enter's error
		REGION_TRY=a.here();a.prologue();a.lwz(3,0,31);a.lwz(4,4,31);a.call(ENTER);a.stw(3,8,31);a.cmpwi(3,0);a.bne("rt_out");
		a.lwz(3,0,31);a.call(EXIT);a.lwz(3,8,31);a.label("rt_out");a.epilogue();
		// blocker(S: queue): waits on the queue for good; returns the wait's error
		BLOCKER=a.here();a.prologue();a.li(3,1);a.stw(3,4,31);a.lwz(3,0,31);a.li(4,0);a.li(5,0);a.li(6,0);a.forever(7);a.call(WAIT);a.epilogue();
		// exiter(S: status, reached): MPExit(status); marks S[4] if it came back
		EXITER=a.here();a.prologue();a.lwz(3,0,31);a.call(MPEXIT);a.li(3,1);a.stw(3,4,31);a.li(3,-1);a.epilogue();
		// remoter(S: proc, param, result, taskID): MPRemoteCall(proc, param, kMPAnyRemoteContext)
		REMOTER=a.here();a.prologue();a.lwz(3,0,31);a.lwz(4,4,31);a.li(5,0);a.call(REMOTE);a.stw(3,8,31);a.call(CURRENT);a.stw(3,12,31);a.lwz(3,8,31);a.epilogue();
		// storage(S: index, first, second): get, set 77, get
		STORAGE=a.here();a.prologue();a.lwz(3,0,31);a.call(GET_STORAGE);a.stw(3,4,31);a.lwz(3,0,31);a.li(4,77);a.call(SET_STORAGE);
		a.lwz(3,0,31);a.call(GET_STORAGE);a.stw(3,8,31);a.li(3,0);a.epilogue();
		// spinner(S: counter, turns): counter++ then MPYield, turns times
		SPINNER=a.here();a.prologue();
		a.label("sp_loop");a.lwz(4,0,31);a.addi(4,4,1);a.stw(4,0,31);a.call(YIELD);
		a.lwz(4,4,31);a.addi(4,4,-1);a.stw(4,4,31);a.cmpwi(4,0);a.bne("sp_loop");a.li(3,0);a.epilogue();
		// notifier(S: queue, value): one message and done
		NOTIFIER=a.here();a.prologue();a.lwz(3,0,31);a.lwz(4,4,31);a.li(5,0);a.li(6,0);a.call(NOTIFY);a.li(3,0);a.epilogue();
		return a.code();
	}

	static int carriersAlive(){int n=0;for(Thread t:Thread.getAllStackTraces().keySet())if(t.getName().startsWith("MP task")&&t.isAlive())n++;return n;}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Multiprocessing",h->{
			// the code and the shared TOC in guest memory
			int[] code=routines();int base=h.alloc(code.length*4);for(int i=0;i<code.length;i++)h.memory.writeLong(base+4*i,code[i]);
			int toc=h.alloc(TOC_SIZE);for(int i=0;i<IMPORT_NAMES.length;i++)h.memory.writeLong(toc+IMPORTS+4*i,h.tvector(IMPORT_NAMES[i]));
			Map<Integer,Integer> tv=new HashMap<Integer,Integer>();
			for(int entry:new int[]{PINGPONG,DELAYER,REGION_TRY,BLOCKER,EXITER,REMOTER,STORAGE,SPINNER,NOTIFIER}){int v=h.alloc(8);h.memory.writeLong(v,base+entry);h.memory.writeLong(v+4,toc);tv.put(entry,v);}
			int idPtr=h.alloc(4),p1=h.alloc(4),p2=h.alloc(4),p3=h.alloc(4);
			// library presence
			h.eq("_MPIsFullyInitialized",1,h.call("_MPIsFullyInitialized"));
			int ver=h.alloc(20);h.call("_MPLibraryVersion",ver,ver+4,ver+8,ver+12,ver+16);
			h.eq("version string","2.3",h.readC(h.readLong(ver)));h.eq("major",2,h.readLong(ver+4));h.eq("minor",3,h.readLong(ver+8));
			h.eq("_MPLibraryIsCompatible 2.2",1,h.call("_MPLibraryIsCompatible",0,2,2,0,0));h.eq("_MPLibraryIsCompatible 3.0",0,h.call("_MPLibraryIsCompatible",0,3,0,0,0));
			h.eq("MPProcessors",1,h.call("MPProcessors"));h.eq("MPProcessorsScheduled",1,h.call("MPProcessorsScheduled"));
			int mainTask=h.call("MPCurrentTaskID");h.check("main task ID",mainTask!=0);
			h.eq("MPTaskIsPreemptive(main)",0,h.call("MPTaskIsPreemptive",0));
			h.memory.writeLong(idPtr,0);h.eq("MPGetNextCpuID",0,h.call("MPGetNextCpuID",0,idPtr));h.eq("MPGetNextCpuID end",-29275,h.call("MPGetNextCpuID",0,idPtr));
			// queues for the termination messages
			h.eq("MPCreateQueue",0,h.call("MPCreateQueue",idPtr));int term=h.readLong(idPtr);

			// 1. two tasks ping-pong messages; their termination messages
			h.call("MPCreateQueue",idPtr);int qa=h.readLong(idPtr);h.call("MPCreateQueue",idPtr);int qb=h.readLong(idPtr);
			int sa=h.alloc(24),sb=h.alloc(24);
			h.memory.writeLong(sa,qa);h.memory.writeLong(sa+4,qb);h.memory.writeLong(sa+8,3);h.memory.writeLong(sa+12,1);h.memory.writeLong(sa+16,1);
			h.memory.writeLong(sb,qb);h.memory.writeLong(sb+4,qa);h.memory.writeLong(sb+8,3);h.memory.writeLong(sb+12,0);h.memory.writeLong(sb+16,0xB0B);
			h.eq("MPCreateTask A",0,h.call("MPCreateTask",tv.get(PINGPONG),sa,0,term,0xA1,0xA2,0,idPtr));int taskA=h.readLong(idPtr);
			h.eq("MPCreateTask B",0,h.call("MPCreateTask",tv.get(PINGPONG),sb,65536,term,0xB1,0xB2,0,idPtr));int taskB=h.readLong(idPtr);
			h.check("task IDs",taskA!=0&&taskB!=0&&taskA!=taskB&&taskA!=mainTask);
			int count=0;h.memory.writeLong(idPtr,0);while(h.call("MPGetNextTaskID",0,idPtr)==0)count++;
			h.eq("MPGetNextTaskID: main + 2 tasks",3,count);
			h.eq("termination 1",0,h.call("MPWaitOnQueue",term,p1,p2,p3,5000));
			h.eq("B ends first: param 1",0xB1,h.readLong(p1));h.eq("param 2",0xB2,h.readLong(p2));h.eq("B's result",0xB0B,h.readLong(p3));
			h.eq("termination 2",0,h.call("MPWaitOnQueue",term,p1,p2,p3,5000));
			h.eq("A: param 1",0xA1,h.readLong(p1));h.eq("A's result",1,h.readLong(p3));
			StringBuilder log=new StringBuilder();int n=h.readLong(toc+LOG_INDEX);for(int i=0;i<n;i++){if(i>0)log.append(',');log.append(h.readLong(toc+LOG+4*i));}
			h.eq("ping-pong log","1,2,3,4,5,6",log.toString());
			h.eq("A's last message to B is still queued",0,h.call("MPWaitOnQueue",qb,p1,0,0,0));h.eq("message",7,h.readLong(p1));
			h.eq("terminated task ID is invalid",INVALID_ID,h.call("MPTerminateTask",taskA,0));
			h.memory.writeLong(idPtr,0);count=0;while(h.call("MPGetNextTaskID",0,idPtr)==0)count++;h.eq("tasks after the ends",1,count);

			// 2. semaphores: timeouts, maximum, a task's MPDelayUntil waking the main task
			h.eq("MPCreateSemaphore",0,h.call("MPCreateSemaphore",1,0,idPtr));int sem=h.readLong(idPtr);
			long t0=System.nanoTime();
			h.eq("wait 50 ms",TIMEOUT,h.call("MPWaitOnSemaphore",sem,50));
			long ms=(System.nanoTime()-t0)/1_000_000L;h.check("50 ms timeout took "+ms+" ms",ms>=45&&ms<2000);
			h.eq("wait 2000 us",TIMEOUT,h.call("MPWaitOnSemaphore",sem,-2000));
			h.eq("wait immediate",TIMEOUT,h.call("MPWaitOnSemaphore",sem,0));
			h.eq("signal",0,h.call("MPSignalSemaphore",sem));h.eq("signal at maximum",INSUFFICIENT,h.call("MPSignalSemaphore",sem));
			h.eq("wait signalled",0,h.call("MPWaitOnSemaphore",sem,0));
			h.eq("initial > maximum",-50,h.call("MPCreateSemaphore",1,2,idPtr));
			int sd=h.alloc(12);h.memory.writeLong(sd,sem);long due=System.nanoTime()+80_000_000L;h.memory.writeLong(sd+4,(int)(due>>>32));h.memory.writeLong(sd+8,(int)due);
			t0=System.nanoTime();
			h.eq("MPCreateTask delayer",0,h.call("MPCreateTask",tv.get(DELAYER),sd,0,term,0,0,0,idPtr));
			h.eq("wait for the delayer's signal",0,h.call("MPWaitOnSemaphore",sem,FOREVER));
			ms=(System.nanoTime()-t0)/1_000_000L;h.check("the task's MPDelayUntil(+80 ms) signalled after "+ms+" ms",ms>=75&&ms<3000);
			h.eq("delayer ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,1000));h.eq("delayer result",0,h.readLong(p3));
			// MPDelayUntil on the main task
			int at=h.alloc(8);due=System.nanoTime()+30_000_000L;h.memory.writeLong(at,(int)(due>>>32));h.memory.writeLong(at+4,(int)due);
			t0=System.nanoTime();h.eq("MPDelayUntil",0,h.call("MPDelayUntil",at));ms=(System.nanoTime()-t0)/1_000_000L;
			h.check("MPDelayUntil(+30 ms) took "+ms+" ms",ms>=25&&ms<2000);
			h.eq("MPDeleteSemaphore",0,h.call("MPDeleteSemaphore",sem));h.eq("deleted semaphore",INVALID_ID,h.call("MPSignalSemaphore",sem));

			// 3. critical regions: recursive for the owner, a task times out against it
			h.eq("MPCreateCriticalRegion",0,h.call("MPCreateCriticalRegion",idPtr));int region=h.readLong(idPtr);
			h.eq("exit unowned",INSUFFICIENT,h.call("MPExitCriticalRegion",region));
			h.eq("enter",0,h.call("MPEnterCriticalRegion",region,FOREVER));h.eq("enter again (recursive)",0,h.call("MPEnterCriticalRegion",region,0));
			int sr=h.alloc(12);h.memory.writeLong(sr,region);h.memory.writeLong(sr+4,30);
			h.call("MPCreateTask",tv.get(REGION_TRY),sr,0,term,0,0,0,idPtr);
			h.eq("regionTry ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("task's enter while owned twice",TIMEOUT,h.readLong(p3));
			h.eq("exit once",0,h.call("MPExitCriticalRegion",region));
			h.call("MPCreateTask",tv.get(REGION_TRY),sr,0,term,0,0,0,idPtr);
			h.eq("regionTry 2 ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("task's enter while owned once",TIMEOUT,h.readLong(p3));
			h.eq("exit twice",0,h.call("MPExitCriticalRegion",region));
			h.call("MPCreateTask",tv.get(REGION_TRY),sr,0,term,0,0,0,idPtr);
			h.eq("regionTry 3 ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("task's enter when free",0,h.readLong(p3));
			h.eq("free again",0,h.call("MPEnterCriticalRegion",region,0));h.eq("exit",0,h.call("MPExitCriticalRegion",region));

			// 4. MPTerminateTask of a parked task, MPExit, a deleted queue waking its waiter
			h.call("MPCreateQueue",idPtr);int qx=h.readLong(idPtr);int sx=h.alloc(8);h.memory.writeLong(sx,qx);
			h.eq("MPCreateTask blocker",0,h.call("MPCreateTask",tv.get(BLOCKER),sx,0,term,0x71,0x72,0,idPtr));int blocker=h.readLong(idPtr);
			h.call("MPYield");h.eq("blocker started",1,h.readLong(sx+4));
			int info=h.alloc(84);h.memory.writeLong(info,3);h.eq("MPExtractTaskState info",0,h.call("MPExtractTaskState",blocker,5,info));
			h.eq("blocked task's runState",0,h.readWord(info+12));h.eq("blocked on",qx,h.readLong(info+64));
			h.eq("MPTerminateTask",0,h.call("MPTerminateTask",blocker,1234));
			h.eq("termination message",0,h.call("MPWaitOnQueue",term,p1,p2,p3,0));h.eq("p1",0x71,h.readLong(p1));h.eq("p2",0x72,h.readLong(p2));h.eq("status",1234,h.readLong(p3));
			int se=h.alloc(8);h.memory.writeLong(se,77);
			h.call("MPCreateTask",tv.get(EXITER),se,0,term,0,0,0,idPtr);
			h.eq("exiter ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("MPExit status",77,h.readLong(p3));h.eq("code after MPExit ran",0,h.readLong(se+4));
			h.call("MPCreateTask",tv.get(BLOCKER),sx,0,term,0,0,0,idPtr);h.call("MPYield");
			h.eq("MPDeleteQueue",0,h.call("MPDeleteQueue",qx));
			h.eq("blocker 2 ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("wait on a deleted queue",DELETED,h.readLong(p3));

			// 5. timers: into a queue (gone after firing), into a semaphore (preserved, duration delta), cancel
			h.call("MPCreateQueue",idPtr);int qt=h.readLong(idPtr);
			h.eq("MPCreateTimer",0,h.call("MPCreateTimer",idPtr));int timer=h.readLong(idPtr);
			h.eq("MPSetTimerNotify",0,h.call("MPSetTimerNotify",timer,qt,11,22,33));
			due=System.nanoTime()+40_000_000L;h.memory.writeLong(at,(int)(due>>>32));h.memory.writeLong(at+4,(int)due);
			t0=System.nanoTime();h.eq("MPArmTimer",0,h.call("MPArmTimer",timer,at,0));
			h.eq("timer message",0,h.call("MPWaitOnQueue",qt,p1,p2,p3,2000));ms=(System.nanoTime()-t0)/1_000_000L;
			h.check("timer (+40 ms) fired after "+ms+" ms",ms>=35&&ms<2000);
			h.eq("timer p1",11,h.readLong(p1));h.eq("timer p2",22,h.readLong(p2));h.eq("timer p3",33,h.readLong(p3));
			h.eq("fired timer without kMPPreserveTimerIDMask is gone",INVALID_ID,h.call("MPDeleteTimer",timer));
			h.call("MPCreateSemaphore",10,0,idPtr);int ts=h.readLong(idPtr);
			h.call("MPCreateTimer",idPtr);timer=h.readLong(idPtr);h.eq("notify semaphore",0,h.call("MPSetTimerNotify",timer,ts,0,0,0));
			h.memory.writeLong(at,20);h.memory.writeLong(at+4,0);
			h.eq("arm 20 ms duration delta",0,h.call("MPArmTimer",timer,at,1|2|4));
			h.eq("timer signal",0,h.call("MPWaitOnSemaphore",ts,1000));
			h.eq("cancel a fired timer",INSUFFICIENT,h.call("MPCancelTimer",timer,at));
			h.memory.writeLong(at,10000);h.eq("re-arm 10 s",0,h.call("MPArmTimer",timer,at,1|2|4));
			h.eq("cancel",0,h.call("MPCancelTimer",timer,at));long left=(long)h.readLong(at)<<32|h.readLong(at+4)&0xffffffffL;
			h.check("time remaining "+left,left>5_000_000_000L&&left<=10_000_000_000L);
			h.eq("delete preserved timer",0,h.call("MPDeleteTimer",timer));

			// 6. event groups and notifications
			h.eq("MPCreateEvent",0,h.call("MPCreateEvent",idPtr));int ev=h.readLong(idPtr);
			h.call("MPSetEvent",ev,5);h.call("MPSetEvent",ev,8);
			h.eq("MPWaitForEvent",0,h.call("MPWaitForEvent",ev,p1,0));h.eq("flags",13,h.readLong(p1));
			h.eq("flags cleared",TIMEOUT,h.call("MPWaitForEvent",ev,p1,0));
			h.eq("MPCreateNotification",0,h.call("MPCreateNotification",idPtr));int note=h.readLong(idPtr);
			h.call("MPCreateQueue",idPtr);int qn=h.readLong(idPtr);h.call("MPCreateSemaphore",1,0,idPtr);int sn=h.readLong(idPtr);
			h.eq("notify queue",0,h.call("MPModifyNotification",note,qn,1,2,3));h.eq("notify semaphore",0,h.call("MPModifyNotification",note,sn,0,0,0));
			h.eq("notify event",0,h.call("MPModifyNotification",note,ev,0x40,0,0));h.eq("notify bad ID",INVALID_ID,h.call("MPModifyNotification",note,12345,0,0,0));
			h.eq("parameters",0,h.call("MPModifyNotificationParameters",note,4,4,5,6));
			h.eq("MPCauseNotification",0,h.call("MPCauseNotification",note));
			h.eq("notification message",0,h.call("MPWaitOnQueue",qn,p1,p2,p3,0));h.eq("n p1",4,h.readLong(p1));h.eq("n p3",6,h.readLong(p3));
			h.eq("notification signal",0,h.call("MPWaitOnSemaphore",sn,0));
			h.eq("notification flags",0,h.call("MPWaitForEvent",ev,p1,0));h.eq("n flags",0x40,h.readLong(p1));

			// 7. MPRemoteCall from a task runs on the main task; task storage; MPYield turns; a turn at WaitNextEvent
			final String[] remoteThread={null};final int[] remoteTask={0};
			int proc=h.rt.nativeVector("remoteProc",(r,c)->{remoteThread[0]=Thread.currentThread().getName();int arg=r.arg(0);
				try{remoteTask[0]=h.call("MPCurrentTaskID");}catch(Exception e){throw new RuntimeException(e);}r.ret(arg*2);});
			int sm=h.alloc(16);h.memory.writeLong(sm,proc);h.memory.writeLong(sm+4,21);
			h.call("MPCreateTask",tv.get(REMOTER),sm,0,term,0,0,0,idPtr);int remoter=h.readLong(idPtr);
			h.eq("remoter ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));h.eq("remote result",42,h.readLong(p3));
			h.eq("the remote procedure ran on the main task",mainTask,remoteTask[0]);
			h.check("remote procedure's Java thread "+remoteThread[0],remoteThread[0]!=null&&!remoteThread[0].startsWith("MP task"));
			h.eq("MPCurrentTaskID in the task",remoter,h.readLong(sm+12));
			h.eq("MPRemoteCall on the main task",84,h.call("MPRemoteCall",proc,42,0));
			h.eq("MPAllocateTaskStorageIndex",0,h.call("MPAllocateTaskStorageIndex",idPtr));int index=h.readLong(idPtr);
			h.eq("set main's value",0,h.call("MPSetTaskStorageValue",index,55));
			int ss=h.alloc(12);h.memory.writeLong(ss,index);
			h.call("MPCreateTask",tv.get(STORAGE),ss,0,term,0,0,0,idPtr);h.call("MPWaitOnQueue",term,p1,p2,p3,3000);
			h.eq("task's own value starts at 0",0,h.readLong(ss+4));h.eq("task's value after set",77,h.readLong(ss+8));
			h.eq("main's value kept",55,h.call("MPGetTaskStorageValue",index));
			h.eq("MPDeallocateTaskStorageIndex",0,h.call("MPDeallocateTaskStorageIndex",index));
			int sp=h.alloc(8);h.memory.writeLong(sp+4,3);
			h.call("MPCreateTask",tv.get(SPINNER),sp,0,term,0,0,0,idPtr);
			for(int i=1;i<=3;i++){h.call("MPYield");h.eq("spinner turns after MPYield "+i,i,h.readLong(sp));}
			h.eq("spinner ended",0,h.call("MPWaitOnQueue",term,p1,p2,p3,3000));
			h.call("MPCreateQueue",idPtr);int qw=h.readLong(idPtr);int sw=h.alloc(8);h.memory.writeLong(sw,qw);h.memory.writeLong(sw+4,42);
			h.call("MPCreateTask",tv.get(NOTIFIER),sw,0,0,0,0,0,idPtr);
			int evRec=h.alloc(16);h.call("WaitNextEvent",0xffff,evRec,0,0);
			h.eq("the task ran at WaitNextEvent",0,h.call("MPWaitOnQueue",qw,p1,0,0,0));h.eq("its message",42,h.readLong(p1));

			// 8. memory services
			int m=h.call("MPAllocateAligned",100,12,1);h.check("page-aligned block",m!=0&&(m&4095)==0);
			h.eq("MPGetAllocatedBlockSize",100,h.call("MPGetAllocatedBlockSize",m));
			for(int i=0;i<10;i++)h.memory.writeByte(m+i,i);
			h.call("MPBlockCopy",m,m+2,8);h.eq("overlapping copy",0x00010001,h.readLong(m));
			h.call("MPBlockClear",m,4);h.eq("cleared",0,h.readLong(m));h.eq("not cleared",0x0203,h.readWord(m+4));
			h.call("MPFree",m);
			int m2=h.call("MPAllocate",10);h.check("MPAllocate",m2!=0&&(m2&7)==0);h.call("MPFree",m2);

			// 9. a task terminated before it ever ran; a task left parked when the program ends (its carrier must unwind)
			h.call("MPCreateQueue",idPtr);int qz=h.readLong(idPtr);int sz=h.alloc(8);h.memory.writeLong(sz,qz);h.memory.writeLong(sz+4,9);
			h.call("MPCreateTask",tv.get(NOTIFIER),sz,0,term,0x91,0,0,idPtr);int unstarted=h.readLong(idPtr);
			h.eq("terminate an unstarted task",0,h.call("MPTerminateTask",unstarted,-1));
			h.eq("its termination",0,h.call("MPWaitOnQueue",term,p1,p2,p3,0));h.eq("status",-1,h.readLong(p3));
			h.call("MPYield");h.eq("it never ran",TIMEOUT,h.call("MPWaitOnQueue",qz,p1,0,0,0));
			int sl=h.alloc(8);h.memory.writeLong(sl,qz);h.call("MPCreateTask",tv.get(BLOCKER),sl,0,0,0,0,0,idPtr);h.call("MPYield");
			h.eq("left-behind task started",1,h.readLong(sl+4));h.eq("its carrier is alive (none with the tasks on one Java stack)","stack".equals(System.getProperty("hz68k.threads"))||Boolean.getBoolean("hz.portable68k")?0:1,carriersAlive());
		});
		for(int i=0;i<100&&carriersAlive()>0;i++)Thread.sleep(20);
		if(carriersAlive()!=0)throw new AssertionError(carriersAlive()+" MP task carrier thread(s) left after the program ended");
		System.out.println("Multiprocessing Services test passed.");
		System.exit(0);
	}
}
