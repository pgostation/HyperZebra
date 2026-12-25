/**
 * MacTCP as a program sees it: the ".IPP" driver and the Domain Name Resolver code resource ('dnrp') its glue loads. The
 * desktop's are over the host's sockets ({@link MacTCP68k}); the browser's classic player has {@link MacTcpOffline}, a Mac
 * without a network.
 */
abstract class MacTcpCore {
	static final int IN_PROGRESS=1,NO_ERR=0,CONTROL_ERR=-17,IP_BAD_ADDR=-23004,CONNECTION_CLOSING=-23005,INVALID_LENGTH=-23006,CONNECTION_DOESNT_EXIST=-23008,INSUFFICIENT_RESOURCES=-23009,INVALID_STREAM=-23010,STREAM_ALREADY_OPEN=-23011,CONNECTION_TERMINATED=-23012,INVALID_BUF=-23013,OPEN_FAILED=-23015,COMMAND_TIMEOUT=-23016,DUPLICATE_SOCKET=-23017,NAME_SYNTAX_ERR=-23041,CACHE_FAULT=-23042,NO_NAME_SERVER=-23044,AUTH_NAME_ERR=-23045,NO_ANS_ERR=-23046,DNR_ERR=-23047;
	private static final int DRIVER_REF=-32;
	/** Offsets in the parameter block: csCode, the stream, the call's own fields. */
	static final int CS_CODE=26,STREAM=28,CS=32;

	final Toolbox68k tb;
	final M68kMemory memory;
	private int dnrGate;
	volatile boolean shutDown;

	MacTcpCore(Toolbox68k tb){this.tb=tb;memory=tb.memory;}

	int driverRefNum(){return DRIVER_REF;}
	/** The TCP/UDP streams open now (an external that created one keeps its VM: Xcmd68k). */
	abstract int openStreams();
	/** A driver call: trap 4 Control, 5 Status, 6 KillIO. */
	abstract boolean control(M68kCpu cpu,int pb,int trap,boolean async) throws M68kException;
	/** The resolver's entry point: (selector, ...) on the C stack, the result in D0. */
	abstract void dnr(M68kCpu cpu) throws M68kException;
	abstract void shutDown();

	/** Installs the 'dnrp' stub (JMP to the host gate) into the System resource file. */
	void installDnr(ResourceFile68k system){
		if(dnrGate==0)dnrGate=tb.registerGate(new Toolbox68k.Gate(){@Override public void call(M68kCpu cpu) throws M68kException {dnr(cpu);}});
		byte[] stub={0x4e,(byte)0xf9,(byte)(dnrGate>>>24),(byte)(dnrGate>>>16),(byte)(dnrGate>>>8),(byte)dnrGate,0x4e,0x75};
		system.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("dnrp"),1,"MacTCP DNR",0,stub));
	}

	void finish(int pb,int result,boolean async) throws M68kException {
		memory.writeWord(pb+16,result);tb.cpu.d[0]=(tb.cpu.d[0]&0xffff0000)|(result&0xffff);
		if(Mac68kApi.TRACE&&result!=NO_ERR)System.err.println("[tcp] csCode "+(short)memory.readWord(pb+CS_CODE)+" -> "+result);
		if(async)complete(pb);
	}
	/** Runs the ioCompletion routine of an asynchronous call. MacTCP's TCPIOCompletionProc/UDPIOCompletionProc take the
	 *  parameter block as a C stack argument (kCStackBased in MacTCP.h), not only in A0 as other drivers pass it: Netscape
	 *  Navigator 2.02 read a zero from its stack, logged "complete bad", never retired the call and hung at Quit waiting for
	 *  network operations. A0 and D0 are set as well for completion routines written against the Device Manager convention. */
	private int completionDepth;
	void complete(final int pb) throws M68kException {
		int proc=memory.readLong(pb+12);if(proc==0)return;
		// A completion routine that issues the next asynchronous call and gets it back finished at once (a released stream, a datagram
		// already waiting) would recurse without end (Maven 2.0d23 at Quit: StackOverflowError); MacTCP completes such a call after
		// the routine has returned.
		if(completionDepth>0){tb.later(new Runnable(){@Override public void run(){try{complete(pb);}catch(M68kException e){}}});return;}
		M68kCpu cpu=tb.cpu;int[] d=cpu.d.clone(),a=cpu.a.clone();int sr=cpu.sr;
		completionDepth++;
		try{cpu.a[7]-=Toolbox68k.INTERRUPT_STACK_SLACK;cpu.a[0]=pb;cpu.d[0]=(short)memory.readWord(pb+16);cpu.pushLong(pb);cpu.call(proc);}
		finally{completionDepth--;System.arraycopy(d,0,cpu.d,0,8);System.arraycopy(a,0,cpu.a,0,8);cpu.sr=sr;}
	}

	/** A lookup that fails, with its resultProc: cacheFault now, as MacTCP always answers then, and the failure at the program's
	 *  next event call. MacWeb shows its window and draws its toolbar while it waits; failing at once put the "Can't locate
	 *  remote host" alert up before the toolbar's first update. Without a resultProc the failure is the answer. */
	void lookupFails(M68kCpu cpu,final int info,final String name,final int resultProc,final int userData,final int error) throws M68kException {
		writeHostInfo(info,error,name,new int[0]);
		if(resultProc==0){cpu.d[0]=error;return;}
		memory.writeLong(info,CACHE_FAULT);cpu.d[0]=CACHE_FAULT;
		tb.laterAtEvent(new Runnable(){@Override public void run(){try{writeHostInfo(info,error,name,new int[0]);callResult(resultProc,info,userData);}catch(M68kException e){throw Toolbox68k.wrap(e);}}});
	}
	/** Calls a pascal (hostInfo*, userData) result procedure. */
	void callResult(int resultProc,int info,int userData) throws M68kException {
		M68kCpu c=tb.cpu;int[] d=c.d.clone(),a=c.a.clone();c.pushLong(info);c.pushLong(userData);
		try{c.callPascal(resultProc,8);}finally{System.arraycopy(d,0,c.d,0,8);System.arraycopy(a,0,c.a,0,8);}
	}
	void writeHostInfo(int info,int rc,String cname,int[] addresses) throws M68kCpuException {
		memory.writeLong(info,rc);byte[] b=cname.getBytes(java.nio.charset.StandardCharsets.US_ASCII);int n=Math.min(254,b.length);memory.load(info+4,java.util.Arrays.copyOf(b,n));memory.writeByte(info+4+n,0);
		for(int i=0;i<4;i++)memory.writeLong(info+260+i*4,i<addresses.length?addresses[i]:0);
	}
	/** AddrToStr(addr, str): the dotted form. */
	void addressText(int addr,int str) throws M68kCpuException {
		byte[] b=dotted(addr).getBytes(java.nio.charset.StandardCharsets.US_ASCII);memory.load(str,b);memory.writeByte(str+b.length,0);
	}
	String cString(int p) throws M68kCpuException {if(p==0)return "";return new String(memory.readCString(p,255),java.nio.charset.StandardCharsets.US_ASCII);}
	static Integer parseDotted(String s){String[] parts=s.trim().split("\\.");if(parts.length!=4)return null;int v=0;try{for(String p:parts){int n=Integer.parseInt(p);if(n<0||n>255)return null;v=v<<8|n;}}catch(NumberFormatException e){return null;}return v;}
	static String dotted(int a){return ((a>>>24)&255)+"."+((a>>>16)&255)+"."+((a>>>8)&255)+"."+(a&255);}
}
