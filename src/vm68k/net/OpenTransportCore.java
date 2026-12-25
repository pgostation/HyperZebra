import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The part of Open Transport that needs no network, for both processors (see {@link OpenTransport}, the whole of it over the
 * host's sockets): the client calls, memory, configurations, options, port references, deferred, system and timer tasks, the
 * utilities (strings, time stamps, lists, atomic operations) and the function table the bindings look names up in. A page in
 * the browser has no sockets: {@link OpenTransportOffline} adds what a Macintosh without a network answers.
 */
abstract class OpenTransportCore {
	static final boolean TRACE=Boolean.getBoolean("hz68k.traceot");
	/** Whether programs are told Open Transport is there (Gestalt 'otan'): -Dhz68k.opentransport=off hides it (programs then use MacTCP). */
	static final boolean ENABLED=!"off".equalsIgnoreCase(System.getProperty("hz68k.opentransport","on"));

	// ------------------------------------------------------------------ constants (OpenTransport.h, OpenTransportProviders.h)

	static final int NO_ERR=0,BAD_ADDRESS=-3150,BAD_OPTION=-3151,ACCESS=-3152,BAD_REFERENCE=-3153,NO_ADDRESS=-3154,OUT_STATE=-3155,
		BAD_SEQUENCE=-3156,SYS_ERROR=-3157,LOOK=-3158,BAD_DATA=-3159,BUFFER_OVERFLOW=-3160,FLOW=-3161,NO_DATA=-3162,NO_DISCONNECT=-3163,
		NO_UDERR=-3164,BAD_FLAG=-3165,NO_RELEASE=-3166,NOT_SUPPORTED=-3167,STATE_CHANGE=-3168,NO_STRUCTURE_TYPE=-3169,BAD_NAME=-3170,
		BAD_QLEN=-3171,ADDRESS_BUSY=-3172,INDOUT=-3173,PROVIDER_MISMATCH=-3174,CANCELED=-3180,NOT_FOUND=-3201,OUT_OF_MEMORY=-3211,
		INVALID=-3221,TIMED_OUT=-3259,CLIENT_NOT_INITTED=-3279,BAD_CONFIGURATION=-3282,
		NO_SUCH_DEVICE=-3205 /* kENXIOErr */;
	/** Disconnect reasons (the E error numbers; TDiscon.reason). */
	static final int ECONNRESET=54,ETIMEDOUT=60,ECONNREFUSED=61,EHOSTUNREACH=65;

	static final int T_LISTEN=0x0001,T_CONNECT=0x0002,T_DATA=0x0004,T_EXDATA=0x0008,T_DISCONNECT=0x0010,T_UDERR=0x0040,T_ORDREL=0x0080,
		T_GODATA=0x0100,T_PASSCON=0x1000;
	static final int T_BINDCOMPLETE=0x20000001,T_UNBINDCOMPLETE=0x20000002,T_ACCEPTCOMPLETE=0x20000003,T_DISCONNECTCOMPLETE=0x20000005,
		T_OPTMGMTCOMPLETE=0x20000006,T_OPENCOMPLETE=0x20000007,T_GETPROTADDRCOMPLETE=0x20000008,T_RESOLVEADDRCOMPLETE=0x20000009,
		T_GETINFOCOMPLETE=0x2000000A,T_SYNCCOMPLETE=0x2000000B,T_MEMORYRELEASED=0x2000000C,T_REGNAMECOMPLETE=0x2000000D,
		T_DELNAMECOMPLETE=0x2000000E,T_LKUPNAMECOMPLETE=0x2000000F,SYNC_IDLE=0x20000011,
		T_DNRSTRINGTOADDRCOMPLETE=0x10000001,T_DNRADDRTONAMECOMPLETE=0x10000002,T_DNRSYSINFOCOMPLETE=0x10000003,
		T_DNRMAILEXCHANGECOMPLETE=0x10000004,T_DNRQUERYCOMPLETE=0x10000005;
	static final int T_UNINIT=0,T_UNBND=1,T_IDLE=2,T_OUTCON=3,T_INCON=4,T_DATAXFER=5,T_OUTREL=6,T_INREL=7;
	static final int T_MORE=0x0001,T_EXPEDITED=0x0002;
	static final int T_NEGOTIATE=0x0004,T_CHECK=0x0008,T_DEFAULT=0x0010,T_CURRENT=0x0080,
		T_SUCCESS=0x0020,T_FAILURE=0x0040,T_PARTSUCCESS=0x0100,T_READONLY=0x0200,T_NOTSUPPORT=0x0400;
	static final int T_INFINITE=-1,T_INVALID=-2,T_COTS_ORD=2,T_CLTS=3,T_XPG4_1=0x0002,T_CAN_RESOLVE_ADDR=0x40000000;
	static final int AF_INET=2,AF_DNS=42,AF_8022=0x2008;
	static final int XTI_GENERIC=0xffff,INET_IP=0,INET_TCP=6,INET_UDP=0x11;
	static final int XTI_LINGER=0x0080,XTI_RCVBUF=0x1002,XTI_RCVLOWAT=0x1004,XTI_SNDBUF=0x1001,XTI_SNDLOWAT=0x1003,OPT_KEEPALIVE=0x0008,
		TCP_NODELAY=0x01,TCP_MAXSEG=0x02,IP_REUSEADDR=0x04,IP_BROADCAST=0x20,IP_TTL=0x03,IP_REUSEPORT=0x0200;
	static final int NETBUF_IS_OT_DATA=0xfffffffe,NETBUF_IS_OT_BUFFER_STAR=0xfffffffd;
	static final int CONFIG_INVALID=-1,DEFAULT_INET_SERVICES=-3;
	/** OTAlloc structure types and fields. */
	static final int T_BIND=1,T_OPTMGMT=2,T_CALL=3,T_DIS=4,T_UNITDATA=5,T_UDERROR=6,T_INFO=7,T_ADDR=1,T_OPT=2,T_UDATA=4;
	static final int I_NREAD=('A'<<8)|1;


	final Toolbox68k tb;
	final M68kMemory memory;
	OpenTransportCore(Toolbox68k tb){this.tb=tb;this.memory=tb.memory;define();}

	// ------------------------------------------------------------------ callers

	/** How guest routines are run: a notifier, an OTProcessProcPtr, a list search routine. The 68K binding calls them as
	 *  Pascal routines, the PowerPC one through their TVectors (or Mixed Mode for routine descriptors). */
	interface Guest {
		void notify(int proc,int context,int code,int result,int cookie) throws M68kException;
		void process(int proc,int arg) throws M68kException;
		boolean listSearch(int proc,int ref,int link) throws M68kException;
		/** Processor name for OTInetSysInfo. */
		String cpuType();
	}
	Guest guest;
	void setGuest(Guest g){guest=g;}
	/** The 68K caller, unless a PowerPC program's runtime (made before the 68K low memory is set up) installed its own. */
	void setDefaultGuest(Guest g){if(guest==null)guest=g;}

	/** A client call: arguments in the order of the C prototype, result as the function returns it. */
	interface Impl { int call(int[] a) throws M68kException; }
	/**
	 * A function and how its arguments look to a 68K Pascal caller: {@code result} 'v' (none), '4', '2' or 'B' (Boolean, the
	 * high byte of a word); {@code args} one size per argument ('4', '2', '1' = a byte parameter occupying a word, value in
	 * its high byte). C callers pass every argument as a long.
	 */
	static final class Fn {
		final String name;final char result;final String args;final Impl impl;
		Fn(String name,String sig,Impl impl){this.name=name;int c=sig.indexOf(':');result=sig.charAt(0);args=sig.substring(c+1);this.impl=impl;}
	}
	final Map<String,Fn> functions=new HashMap<String,Fn>();
	/** The function called {@code name} in any capitalization (68K Pascal entry points are upper case), or null. */
	Fn function(String name){return functions.get(name.toUpperCase(Locale.ROOT));}
	void def(String name,String sig,Impl impl){functions.put(name.toUpperCase(Locale.ROOT),new Fn(name,sig,impl));}
	void alias(String name,String existing){Fn f=function(existing);functions.put(name.toUpperCase(Locale.ROOT),new Fn(name,f.result+":"+f.args,f.impl));}

	volatile boolean shutDown;
	final Object lock=new Object();
	/** Wakes synchronous waits (a socket thread changed something). */
	void wake(){synchronized(lock){lock.notifyAll();}}

	// ------------------------------------------------------------------ memory helpers

	String cString(int p) throws M68kCpuException {
		if(p==0)return "";
		return new String(memory.readCString(p,1024),StandardCharsets.ISO_8859_1);
	}
	void writeCString(int p,String s,int max) throws M68kCpuException {
		byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int n=Math.min(b.length,max-1);memory.load(p,b,0,n);memory.writeByte(p+n,0);
	}
	/** Guest memory for the program (OTAllocMem): cleared, 0 when there is none. */
	int allocate(int size){try{int p=memory.allocate(Math.max(4,size),4);memory.fill(p,Math.max(4,size),0);return p;}catch(M68kCpuException e){return 0;}}
	void free(int p){if(p!=0&&memory.isAllocated(p))memory.free(p);}
	static String dotted(int a){return (a>>>24)+"."+(a>>>16&0xff)+"."+(a>>>8&0xff)+"."+(a&0xff);}
	static Integer parseDotted(String s){String[] parts=s.trim().split("\\.");if(parts.length!=4)return null;int v=0;
		try{for(String p:parts){int n=Integer.parseInt(p);if(n<0||n>255)return null;v=v<<8|n;}}catch(NumberFormatException e){return null;}return v;}

	void clearNetbuf(int nb) throws M68kCpuException {if(nb!=0)memory.writeLong(nb+4,0);}
	/** Copies {@code data} into the TNetbuf at {@code nb} (as much as fits); the length that did not fit, 0 when all did. */
	int writeNetbuf(int nb,byte[] data,int off,int n) throws M68kCpuException {
		if(nb==0)return n;int max=memory.readLong(nb),buf=memory.readLong(nb+8);
		int k=buf==0?0:Math.min(n,Math.max(0,max));if(k>0)memory.load(buf,data,off,k);memory.writeLong(nb+4,k);return n-k;
	}
	static void put32(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}

	// ------------------------------------------------------------------ client

	int clientId=0x6f74436c,clientContext; // 'otCl'
	boolean initialized;
	int clientContext() {
		if(clientContext==0){clientContext=allocate(64);try{memory.writeLong(clientContext,0x6f744378);}catch(M68kCpuException ignored){}}
		return clientContext;
	}

	/** Forgets what the program left open (CloseOpenTransport, the program quitting). */
	void closeAll(){synchronized(timers){for(Timer t:timers.values())t.cancelled=true;timers.clear();}}
	void shutDown(){shutDown=true;closeAll();wake();}
	/** Debug aid (the snapshot command "otstate") */
	String describe(){return "";}

	// ------------------------------------------------------------------ configurations

	final Map<Integer,String> configurations=new HashMap<Integer,String>();
	static final int CONFIG_MAGIC=0x6f744366; // 'otCf'
	int createConfiguration(String path) throws M68kCpuException {
		String module=moduleName(path);
		if(module.isEmpty())return CONFIG_INVALID;
		int p=allocate(16);if(p==0)return 0;
		memory.writeLong(p,CONFIG_MAGIC);synchronized(configurations){configurations.put(p,path);}
		if(TRACE)System.err.println("[ot] OTCreateConfiguration(\""+path+"\") -> $"+Integer.toHexString(p));
		return p;
	}
	/** The first module of a configuration string, lower case: "tcp", "udp", "dnr", "Mapper" ... ("tcp(NoDelay=1),ip" gives "tcp"). */
	static String moduleName(String path){
		String s=path.trim();int end=0;while(end<s.length()&&"(,:;= ".indexOf(s.charAt(end))<0)end++;
		return s.substring(0,end).toLowerCase(Locale.ROOT);
	}
	/** The configuration string of {@code cfig} (and forgets it: opening a provider consumes its configuration). */
	String takeConfiguration(int cfig){
		if(cfig==DEFAULT_INET_SERVICES)return "dnr";
		String s;synchronized(configurations){s=configurations.remove(cfig);}
		if(s!=null)free(cfig);
		return s;
	}
	/** OTOpenAppleTalkServices: no provider, kOTNotFoundErr in {@code *err}; the configuration is used up as by any open. */
	int noAppleTalk(int cfig,int errPtr) throws M68kException {
		if(cfig!=0&&cfig!=CONFIG_INVALID)takeConfiguration(cfig);
		if(errPtr!=0)memory.writeLong(errPtr,NOT_FOUND);
		return 0;
	}

	// ------------------------------------------------------------------ tasks and timers

	/** A deferred, system or timer task: a routine and its argument. */
	final class Task { final int proc,arg;boolean scheduled,destroyed;Task(int proc,int arg){this.proc=proc;this.arg=arg;} }
	final Map<Integer,Task> tasks=new HashMap<Integer,Task>();
	int nextTask=0x6f740001;
	int createTask(int proc,int arg){if(proc==0)return 0;int id=nextTask++;synchronized(tasks){tasks.put(id,new Task(proc,arg));}return id;}
	Task task(int id){synchronized(tasks){return tasks.get(id);}}
	/** Schedules a deferred (at the next poll) or system (at the next event call) task; false when it already was. */
	boolean scheduleTask(int id,boolean atEvent){
		final Task t=task(id);if(t==null||t.scheduled)return false;
		t.scheduled=true;
		Runnable run=()->{if(!t.scheduled||t.destroyed)return;t.scheduled=false;try{guest.process(t.proc,t.arg);}catch(M68kException e){throw Toolbox68k.wrap(e);}};
		if(atEvent)tb.laterAtEvent(run);else tb.later(run);
		return true;
	}
	boolean cancelTask(int id){Task t=task(id);if(t==null||!t.scheduled)return false;t.scheduled=false;return true;}
	int destroyTask(int id){Task t;synchronized(tasks){t=tasks.remove(id);}if(t==null)return BAD_REFERENCE;t.destroyed=true;t.scheduled=false;return NO_ERR;}

	final class Timer { final int proc,arg;volatile boolean cancelled;long due;Timer(int proc,int arg){this.proc=proc;this.arg=arg;} }
	final Map<Integer,Timer> timers=new HashMap<Integer,Timer>();
	final Map<Integer,Timer[]> timerHandles=new HashMap<Integer,Timer[]>();
	int createTimer(int proc,int arg){if(proc==0)return 0;int id=nextTask++;synchronized(timers){timerHandles.put(id,new Timer[]{new Timer(proc,arg)});}return id;}
	private Toolbox68kParts.Timer68k timer;
	boolean scheduleTimer(int id,int millis){
		Timer[] h;synchronized(timers){h=timerHandles.get(id);}if(h==null)return false;
		final Timer old=h[0];
		old.cancelled=true;
		final Timer t=new Timer(old.proc,old.arg);h[0]=t;synchronized(timers){timers.put(id,t);}
		if(timer==null)timer=Toolbox68k.PARTS.timer("OT timer");
		timer.schedule(()->{
			if(t.cancelled||shutDown)return;
			tb.later(()->{if(t.cancelled)return;synchronized(timers){if(timers.get(id)==t)timers.remove(id);}try{guest.process(t.proc,t.arg);}catch(M68kException e){throw Toolbox68k.wrap(e);}});
		},Math.max(0,millis),java.util.concurrent.TimeUnit.MILLISECONDS);
		return true;
	}
	boolean cancelTimer(int id){Timer t;synchronized(timers){t=timers.remove(id);}if(t==null)return false;t.cancelled=true;return true;}
	void destroyTimer(int id){cancelTimer(id);synchronized(timers){timerHandles.remove(id);}}

	// ------------------------------------------------------------------ utilities

	final long startNanos=System.nanoTime();
	long microseconds(){return (System.nanoTime()-startNanos)/1000;}
	long readWide(int p) throws M68kCpuException {return ((long)memory.readLong(p)<<32)|(memory.readLong(p+4)&0xffffffffL);}
	void writeWide(int p,long v) throws M68kCpuException {memory.writeLong(p,(int)(v>>>32));memory.writeLong(p+4,(int)v);}
	static int bool(boolean b){return b?1:0;}
	/** OTDelay: the VM's deferred work and timers keep running meanwhile */
	abstract int delay(int seconds) throws M68kException;

	/** OTCreateOptions: an option string ("NoDelay=1 KeepAlive=1") as option buffer entries (the ones we know by name). */
	int createOptions(int endPtName,int strPtr,int netbuf) throws M68kCpuException {
		int s=memory.readLong(strPtr);String text=cString(s);
		java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
		for(String item:text.split("[ ,]+")){
			int eq=item.indexOf('=');if(eq<=0)continue;
			String k=item.substring(0,eq).trim().toLowerCase(Locale.ROOT);int v;try{v=Integer.parseInt(item.substring(eq+1).trim());}catch(NumberFormatException e){v=item.substring(eq+1).trim().equalsIgnoreCase("true")?1:0;}
			int level,name;
			switch(k){case "nodelay":level=INET_TCP;name=TCP_NODELAY;break;case "keepalive":level=INET_TCP;name=OPT_KEEPALIVE;break;case "reuseaddr":level=INET_IP;name=IP_REUSEADDR;break;
				case "broadcast":level=INET_IP;name=IP_BROADCAST;break;case "ttl":level=INET_IP;name=IP_TTL;break;case "rcvbuf":level=XTI_GENERIC;name=XTI_RCVBUF;break;case "sndbuf":level=XTI_GENERIC;name=XTI_SNDBUF;break;default:continue;}
			byte[] o=new byte[20];put32(o,0,20);put32(o,4,level);put32(o,8,name);put32(o,16,v);out.write(o,0,20);
		}
		byte[] b=out.toByteArray();
		memory.writeLong(strPtr,s+text.length());
		return writeNetbuf(netbuf,b,0,b.length)>0?BUFFER_OVERFLOW:NO_ERR;
	}
	int nextOption(int buffer,int buflen,int prevPtr) throws M68kCpuException {
		int prev=memory.readLong(prevPtr);int next;
		if(prev==0)next=buffer;else{int len=memory.readLong(prev);next=prev+((len+3)&~3);}
		if(next+16>buffer+buflen){memory.writeLong(prevPtr,0);return NOT_FOUND;}
		memory.writeLong(prevPtr,next);return NO_ERR;
	}
	int findOption(int buffer,int buflen,int level,int name) throws M68kCpuException {
		for(int o=buffer;o+16<=buffer+buflen;){int len=memory.readLong(o);if(len<16)break;if(memory.readLong(o+4)==level&&memory.readLong(o+8)==name)return o;o+=(len+3)&~3;}
		return 0;
	}
	/** OTPortRef packing: device type (10 bits), bus (4), slot (8), other (10). */
	static int portRef(int bus,int dev,int slot,int other){return (dev&0x3ff)<<22|(bus&0xf)<<18|(slot&0xff)<<10|other&0x3ff;}
	static final int ETHERNET_PORT=portRef(1,10,0,0);
	boolean portRecord(int rec) throws M68kCpuException {
		memory.fill(rec,320,0);
		memory.writeLong(rec,ETHERNET_PORT);memory.writeLong(rec+4,1);memory.writeLong(rec+8,2);
		writeCString(rec+24,"enet",36);writeCString(rec+60,"enet",32);writeCString(rec+92,"Built-in",8);
		return true;
	}

	// ------------------------------------------------------------------ the function table

	void define(){
		// client
		def("InitOpenTransportPriv","4:44",a->{initialized=true;if(a[1]!=0){memory.writeLong(a[1],clientContext());memory.writeLong(a[1]+4,clientId);}return NO_ERR;});
		def("InitOpenTransportInContext","4:44",a->{initialized=true;if(a[1]!=0)memory.writeLong(a[1],clientContext());return NO_ERR;});
		def("InitOpenTransport","4:",a->{initialized=true;return NO_ERR;});
		def("InitOpenTransportUtilities","4:",a->NO_ERR);
		def("CloseOpenTransportPriv","v:4",a->{closeAll();return 0;});
		alias("CloseOpenTransportInContext","CloseOpenTransportPriv");
		def("CloseOpenTransport","v:",a->{closeAll();return 0;});
		def("OTExitPatchPriv","v:4",a->{closeAll();return 0;});
		def("OTRegisterAsClientPriv","4:444",a->NO_ERR);
		alias("OTRegisterAsClientInContext","OTRegisterAsClientPriv");
		def("OTRegisterAsClient","4:44",a->NO_ERR);
		def("OTUnregisterAsClientPriv","4:4",a->NO_ERR);
		alias("OTUnregisterAsClientInContext","OTUnregisterAsClientPriv");
		def("OTUnregisterAsClient","4:",a->NO_ERR);
		def("OTWhoAmI","4:",a->clientId);
		def("OTSetMemoryLimits","4:44",a->NO_ERR);
		def("OTAllocMemPriv","4:44",a->allocate(a[0]));
		alias("OTAllocMemInContext","OTAllocMemPriv");
		def("OTAllocMem","4:4",a->allocate(a[0]));
		def("OTFreeMemPriv","v:44",a->{free(a[0]);return 0;});
		def("OTFreeMem","v:4",a->{free(a[0]);return 0;});
		def("OTEnterInterrupt","v:",a->0);
		def("OTLeaveInterrupt","v:",a->0);
		def("OTIsAtInterruptLevel","B:",a->0);
		def("OTCanLoadLibraries","B:",a->1);
		def("OTCanMakeSyncCall","B:",a->1);
		// tasks
		def("OTCreateDeferredTaskPriv","4:444",a->createTask(a[0],a[1]));
		alias("OTCreateDeferredTaskInContext","OTCreateDeferredTaskPriv");
		def("OTCreateDeferredTask","4:44",a->createTask(a[0],a[1]));
		def("OTScheduleDeferredTask","B:4",a->bool(scheduleTask(a[0],false)));
		alias("OTScheduleInterruptTask","OTScheduleDeferredTask");
		def("OTDestroyDeferredTask","4:4",a->destroyTask(a[0]));
		def("OTCreateSystemTaskPriv","4:444",a->createTask(a[0],a[1]));
		alias("OTCreateSystemTaskInContext","OTCreateSystemTaskPriv");
		def("OTCreateSystemTask","4:44",a->createTask(a[0],a[1]));
		def("OTScheduleSystemTask","B:4",a->bool(scheduleTask(a[0],true)));
		def("OTCancelSystemTask","B:4",a->bool(cancelTask(a[0])));
		def("OTDestroySystemTask","4:4",a->destroyTask(a[0]));
		def("OTCreateTimerTask","4:44",a->createTimer(a[0],a[1]));
		def("OTCreateTimerTaskInContext","4:444",a->createTimer(a[0],a[1]));
		def("OTScheduleTimerTask","B:44",a->bool(scheduleTimer(a[0],a[1])));
		def("OTCancelTimerTask","B:4",a->bool(cancelTimer(a[0])));
		def("OTDestroyTimerTask","v:4",a->{destroyTimer(a[0]);return 0;});
		// configurations and providers
		def("OTCreateConfiguration","4:4",a->createConfiguration(cString(a[0])));
		def("OTCloneConfiguration","4:4",a->{String s;synchronized(configurations){s=configurations.get(a[0]);}return s==null?CONFIG_INVALID:createConfiguration(s);});
		def("OTDestroyConfiguration","v:4",a->{takeConfiguration(a[0]);return 0;});
		// AppleTalk services (OTATalkClientLib, OpenTptAppleTalkLib): there is no AppleTalk stack under Open Transport here, as on a
		// Mac with AppleTalk inactive - the open fails (HP LaserJet Utility jumped to the NIL import and crashed at start-up)
		def("OTOpenAppleTalkServicesPriv","4:4444",a->noAppleTalk(a[0],a[2]));
		alias("OTOpenAppleTalkServicesInContext","OTOpenAppleTalkServicesPriv");
		def("OTOpenAppleTalkServices","4:444",a->noAppleTalk(a[0],a[2]));
		def("OTAsyncOpenAppleTalkServicesPriv","4:44444",a->{noAppleTalk(a[0],0);return NOT_FOUND;});
		alias("OTAsyncOpenAppleTalkServicesInContext","OTAsyncOpenAppleTalkServicesPriv");
		def("OTAsyncOpenAppleTalkServices","4:4444",a->{noAppleTalk(a[0],0);return NOT_FOUND;});
		for(String n:new String[]{"OTATalkGetMyZone","OTATalkGetLocalZones","OTATalkGetZoneList","OTATalkGetInfo"})def(n,"4:44",a->BAD_REFERENCE);
		def("OTOpenProviderPriv","4:4444",a->{takeConfiguration(a[0]);if(a[2]!=0)memory.writeLong(a[2],NOT_SUPPORTED);return 0;});
		alias("OTOpenProviderInContext","OTOpenProviderPriv");
		def("OTOpenProvider","4:444",a->{takeConfiguration(a[0]);if(a[2]!=0)memory.writeLong(a[2],NOT_SUPPORTED);return 0;});
		def("OTAsyncOpenProviderPriv","4:44444",a->{takeConfiguration(a[0]);return NOT_SUPPORTED;});
		alias("OTAsyncOpenProviderInContext","OTAsyncOpenProviderPriv");
		def("OTAsyncOpenProvider","4:4444",a->{takeConfiguration(a[0]);return NOT_SUPPORTED;});
		def("OTCreateOptions","4:444",a->createOptions(a[0],a[1],a[2]));
		def("OTCreateOptionString","4:44444",a->{if(a[3]!=0&&a[4]>0)memory.writeByte(a[3],0);return NO_ERR;});
		def("OTNextOption","4:444",a->nextOption(a[0],a[1],a[2]));
		def("OTFindOption","4:4444",a->findOption(a[0],a[1],a[2],a[3]));
		// Internet
		def("OTInitInetAddress","v:424",a->{memory.writeWord(a[0],AF_INET);memory.writeWord(a[0]+2,a[1]);memory.writeLong(a[0]+4,a[2]);memory.writeLong(a[0]+8,0);memory.writeLong(a[0]+12,0);return 0;});
		def("OTInitDNSAddress","4:44",a->{String s=cString(a[1]);memory.writeWord(a[0],AF_DNS);writeCString(a[0]+2,s,256);return Math.min(s.length(),255)+3;});
		def("OTInetStringToHost","4:44",a->{Integer ip=parseDotted(cString(a[0]));if(ip==null)return BAD_ADDRESS;if(a[1]!=0)memory.writeLong(a[1],ip);return NO_ERR;});
		def("OTInetHostToString","v:44",a->{writeCString(a[1],dotted(a[0]),16);return 0;});
		def("OTInetGetSecondaryAddresses","4:444",a->{if(a[1]!=0)memory.writeLong(a[1],0);return NO_ERR;});
		def("OTInetGetDHCPConfigInfo","4:4444",a->NOT_FOUND);
		def("OTInetQuery","4:442244444",a->NOT_SUPPORTED);
		// ports
		def("OTGetIndexedPort","B:44",a->bool(a[1]==0&&portRecord(a[0])));
		def("OTFindPort","B:44",a->{String n=cString(a[1]);return bool(n.startsWith("enet")&&portRecord(a[0]));});
		def("OTFindPortByRef","B:44",a->bool(a[1]==ETHERNET_PORT&&portRecord(a[0])));
		def("OTCreatePortRef","4:1222",a->portRef(a[0]&0xff,a[1],a[2],a[3]));
		def("OTGetDeviceTypeFromPortRef","2:4",a->a[0]>>>22&0x3ff);
		def("OTGetBusTypeFromPortRef","2:4",a->a[0]>>>18&0xf);
		def("OTGetSlotFromPortRef","2:44",a->{if(a[1]!=0)memory.writeWord(a[1],a[0]&0x3ff);return a[0]>>>10&0xff;});
		def("OTSetDeviceTypeInPortRef","4:42",a->(a[0]&~(0x3ff<<22))|(a[1]&0x3ff)<<22);
		def("OTSetBusTypeInPortRef","4:41",a->(a[0]&~(0xf<<18))|(a[1]&0xf)<<18);
		def("OTRegisterPort","4:44",a->NOT_SUPPORTED);
		def("OTUnregisterPort","4:44",a->NOT_FOUND);
		def("OTChangePortState","4:444",a->NO_ERR);
		// utilities
		def("OTMemcpy","v:444",a->{if(a[2]>0)memory.load(a[0],memory.readBytes(a[1],a[2]));return 0;});
		alias("OTMemmove","OTMemcpy");
		def("OTMemcmp","B:444",a->bool(a[2]<=0||java.util.Arrays.equals(memory.readBytes(a[0],a[2]),memory.readBytes(a[1],a[2]))));
		def("OTMemzero","v:44",a->{if(a[1]>0)memory.fill(a[0],a[1],0);return 0;});
		def("OTMemset","v:444",a->{if(a[2]>0)memory.fill(a[0],a[2],a[1]&0xff);return 0;});
		def("OTStrLength","4:4",a->{int n=0;while(memory.readByte(a[0]+n)!=0&&n<1<<20)n++;return n;});
		def("OTStrCopy","v:44",a->{byte[] b=memory.readCString(a[1],1<<20);memory.load(a[0],b);memory.writeByte(a[0]+b.length,0);return 0;});
		def("OTStrCat","v:44",a->{int n=0;while(memory.readByte(a[0]+n)!=0&&n<1<<20)n++;byte[] b=memory.readCString(a[1],1<<20);memory.load(a[0]+n,b);memory.writeByte(a[0]+n+b.length,0);return 0;});
		def("OTStrEqual","B:44",a->bool(java.util.Arrays.equals(memory.readCString(a[0],1<<20),memory.readCString(a[1],1<<20))));
		def("OTGetTimeStamp","v:4",a->{writeWide(a[0],microseconds());return 0;});
		def("OTSubtractTimeStamps","4:444",a->{writeWide(a[0],readWide(a[2])-readWide(a[1]));return a[0];});
		def("OTTimeStampInMilliseconds","4:4",a->(int)(readWide(a[0])/1000));
		def("OTTimeStampInMicroseconds","4:4",a->(int)readWide(a[0]));
		def("OTElapsedMilliseconds","4:4",a->(int)((microseconds()-readWide(a[0]))/1000));
		def("OTElapsedMicroseconds","4:4",a->(int)(microseconds()-readWide(a[0])));
		def("OTGetClockTimeInSecs","4:",a->(int)(microseconds()/1000000));
		def("OTGetTimerTicks","4:",a->(int)(microseconds()/1000));
		def("OTDelay","v:4",a->delay(a[0]));
		def("OTIdle","v:",a->{tb.runDeferred();tb.runTimers();return 0;});
		def("OTEnterCriticalSection","v:",a->0);
		def("OTLeaveCriticalSection","v:",a->0);
		// lists (OTLink: fNext at 0; OTLIFO/OTList: fHead at 0)
		def("OTLIFOEnqueue","v:44",a->{memory.writeLong(a[1],memory.readLong(a[0]));memory.writeLong(a[0],a[1]);return 0;});
		def("OTLIFODequeue","4:4",a->{int h=memory.readLong(a[0]);if(h!=0)memory.writeLong(a[0],memory.readLong(h));return h;});
		def("OTLIFOStealList","4:4",a->{int h=memory.readLong(a[0]);memory.writeLong(a[0],0);return h;});
		def("OTReverseList","4:4",a->{int prev=0,cur=a[0];for(int guard=0;cur!=0&&guard<1<<20;guard++){int next=memory.readLong(cur);memory.writeLong(cur,prev);prev=cur;cur=next;}return prev;});
		alias("OTAddFirst","OTLIFOEnqueue");
		def("OTAddLast","v:44",a->{memory.writeLong(a[1],0);int at=a[0];for(int guard=0;memory.readLong(at)!=0&&guard<1<<20;guard++)at=memory.readLong(at);memory.writeLong(at,a[1]);return 0;});
		alias("OTRemoveFirst","OTLIFODequeue");
		def("OTRemoveLast","4:4",a->{int at=a[0];int cur=memory.readLong(at);if(cur==0)return 0;for(int guard=0;memory.readLong(cur)!=0&&guard<1<<20;guard++){at=cur;cur=memory.readLong(cur);}memory.writeLong(at,0);return cur;});
		def("OTGetFirst","4:4",a->memory.readLong(a[0]));
		def("OTGetLast","4:4",a->{int cur=memory.readLong(a[0]);if(cur==0)return 0;for(int guard=0;memory.readLong(cur)!=0&&guard<1<<20;guard++)cur=memory.readLong(cur);return cur;});
		def("OTIsInList","B:44",a->{for(int cur=memory.readLong(a[0]),guard=0;cur!=0&&guard<1<<20;guard++,cur=memory.readLong(cur))if(cur==a[1])return 1;return 0;});
		def("OTFindLink","4:444",a->{for(int cur=memory.readLong(a[0]),guard=0;cur!=0&&guard<1<<20;guard++,cur=memory.readLong(cur))if(guest.listSearch(a[1],a[2],cur))return cur;return 0;});
		def("OTRemoveLink","B:44",a->bool(unlink(a[0],a[1])));
		def("OTFindAndRemoveLink","4:444",a->{for(int cur=memory.readLong(a[0]),guard=0;cur!=0&&guard<1<<20;guard++,cur=memory.readLong(cur))if(guest.listSearch(a[1],a[2],cur)){unlink(a[0],cur);return cur;}return 0;});
		def("OTGetIndexedLink","4:44",a->{int cur=memory.readLong(a[0]);for(int i=0;i<a[1]&&cur!=0;i++)cur=memory.readLong(cur);return cur;});
		def("OTEnqueue","v:444",a->{memory.writeLong(a[1]+a[2],memory.readLong(a[0]));memory.writeLong(a[0],a[1]);return 0;});
		def("OTDequeue","4:44",a->{int o=memory.readLong(a[0]);if(o!=0)memory.writeLong(a[0],memory.readLong(o+a[1]));return o;});
		// atomic operations (one thread runs the program: plain reads and writes; bit 0 = least significant)
		def("OTAtomicSetBit","B:44",a->{int b=memory.readByte(a[0]),m=1<<(a[1]&7);memory.writeByte(a[0],b|m);return bool((b&m)!=0);});
		def("OTAtomicClearBit","B:44",a->{int b=memory.readByte(a[0]),m=1<<(a[1]&7);memory.writeByte(a[0],b&~m);return bool((b&m)!=0);});
		def("OTAtomicTestBit","B:44",a->bool((memory.readByte(a[0])&1<<(a[1]&7))!=0));
		def("OTAtomicAdd32","4:44",a->{int v=memory.readLong(a[1])+a[0];memory.writeLong(a[1],v);return v;});
		def("OTAtomicAdd16","2:44",a->{int v=(short)(memory.readWord(a[1])+a[0]);memory.writeWord(a[1],v);return v;});
		def("OTAtomicAdd8","4:44",a->{int v=(byte)(memory.readByte(a[1])+a[0]);memory.writeByte(a[1],v);return v;});
		def("OTCompareAndSwapPtr","B:444",a->{if(memory.readLong(a[2])!=a[0])return 0;memory.writeLong(a[2],a[1]);return 1;});
		alias("OTCompareAndSwap32","OTCompareAndSwapPtr");
		def("OTCompareAndSwap16","B:444",a->{if(memory.readWord(a[2])!=(a[0]&0xffff))return 0;memory.writeWord(a[2],a[1]);return 1;});
		def("OTCompareAndSwap8","B:444",a->{if(memory.readByte(a[2])!=(a[0]&0xff))return 0;memory.writeByte(a[2],a[1]);return 1;});
		// no-copy receive buffers
		def("OTReleaseBuffer","v:4",a->{for(int b=a[0],guard=0;b!=0&&guard<4096;guard++){int next=memory.readLong(b+8);free(b);b=next;}return 0;});
		def("OTBufferDataSize","4:4",a->{int n=0;for(int b=a[0],guard=0;b!=0&&guard<4096;guard++){n+=memory.readLong(b+16);b=memory.readLong(b+8);}return n;});
		def("OTReadBuffer","B:444",a->{ // OTBufferInfo {fBuffer, fOffset, fPad}: copies *len bytes on from the current position
			int info=a[0],buf=memory.readLong(info),off=memory.readLong(info+4),want=memory.readLong(a[2]),got=0;
			while(buf!=0&&got<want){int len=memory.readLong(buf+16);if(off>=len){buf=memory.readLong(buf+8);off=0;continue;}int n=Math.min(len-off,want-got);memory.load(a[1]+got,memory.readBytes(memory.readLong(buf+12)+off,n));got+=n;off+=n;}
			memory.writeLong(info,buf);memory.writeLong(info+4,off);memory.writeLong(a[2],got);return bool(got==want);});
	}
	boolean unlink(int list,int link) throws M68kCpuException {
		int at=list;for(int cur=memory.readLong(at),guard=0;cur!=0&&guard<1<<20;guard++){if(cur==link){memory.writeLong(at,memory.readLong(cur));return true;}at=cur;cur=memory.readLong(cur);}
		return false;
	}

}
