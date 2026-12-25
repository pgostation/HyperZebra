import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * AppleTalk between two 68K programs of one process (AppleTalk68k): the globals the MPW glue reads (PortBUse, SPConfig,
 * ABusVars), NBP register/lookup/confirm/remove, an exactly-once ATP transaction (GetRequest / SendRequest / SendResponse
 * through the .ATP driver), a DDP socket listener in 68K code pulling a writeDDP datagram through ReadRest, and an ADSP
 * connection (Adsp68k: listener, request/accept handshake, a write read back with EOM, an attention message, close advice).
 * A program with HyperCard's creator ('WILD') sees AppleTalk off (no LAN access dialog for HyperCard).
 * Runs with -Dhz68k.appletalk=local so no LAN is involved.
 */
public class App68kAppleTalkTest {
	static final int CONTROL=0xa004,OPEN=0xa000;

	/** One program's VM, driven on its emulation thread. */
	static final class Vm {
		final MacApp68k p;Vm(MacApp68k p){this.p=p;}
		M68kMemory m(){return p.memory;}
		/** Runs {@code r} on the emulation thread and waits for it ({@code seconds} at most). */
		void run(final Step r,int seconds) throws Exception {
			final CountDownLatch done=new CountDownLatch(1);final Throwable[] failure=new Throwable[1];
			p.toolbox.later(new Runnable(){public void run(){try{r.run(Vm.this);}catch(Throwable t){failure[0]=t;}finally{done.countDown();}}});
			if(!done.await(seconds,TimeUnit.SECONDS))throw new AssertionError("timeout");
			if(failure[0]!=null)throw new AssertionError(failure[0].toString(),failure[0]);
		}
		/** Starts {@code r} on the emulation thread without waiting (a call that blocks until the other program answers). */
		CountDownLatch start(final Step r,final Throwable[] failure){
			final CountDownLatch done=new CountDownLatch(1);
			p.toolbox.later(new Runnable(){public void run(){try{r.run(Vm.this);}catch(Throwable t){failure[0]=t;}finally{done.countDown();}}});
			return done;
		}
		int control(int pb,int ref,int csCode) throws Exception {
			M68kMemory m=m();m.writeWord(pb+24,ref);m.writeWord(pb+26,csCode);p.cpu.a[0]=pb;
			if(!p.toolbox.handle(p.cpu,CONTROL,0))throw new AssertionError("Control not handled");
			return (short)m.readWord(pb+16);
		}
		int pb() throws Exception {int pb=m().allocate(128,4);m().fill(pb,128,0);return pb;}
		int pstr(String s) throws Exception {byte[] b=s.getBytes("ISO-8859-1");int p=m().allocate(b.length+2,2);m().writeByte(p,b.length);m().load(p+1,b);return p;}
		/** An EntityName: three packed Pascal strings. */
		int entity(String object,String type,String zone) throws Exception {
			byte[] o=object.getBytes("ISO-8859-1"),t=type.getBytes("ISO-8859-1"),z=zone.getBytes("ISO-8859-1");
			int e=m().allocate(o.length+t.length+z.length+4,2);int q=e;
			for(byte[] s:new byte[][]{o,t,z}){m().writeByte(q,s.length);m().load(q+1,s);q+=1+s.length;}
			return e;
		}
	}
	interface Step {void run(Vm vm) throws Exception;}

	static Vm launch(File app) throws Exception {
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not start: "+p.exitMessage);
		return new Vm(p);
	}

	public static void main(String[] args) throws Exception {
		if(System.getProperty("hz68k.appletalk")==null)System.setProperty("hz68k.appletalk","local");
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final Vm a=launch(app),b=launch(app);
		// --- the globals the glue reads: MPP open with ATP and XPP loaded, port B configured for AppleTalk, distinct nodes
		final int[] nodeA=new int[1],nodeB=new int[1];
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			if(m.readByte(AppleTalk68k.PORT_B_USE)!=0x31)throw new AssertionError("PortBUse "+Integer.toHexString(m.readByte(AppleTalk68k.PORT_B_USE)));
			if((m.readByte(AppleTalk68k.SP_CONFIG)&15)!=1)throw new AssertionError("SPConfig");
			int vars=m.readLong(AppleTalk68k.ABUS_VARS);if(vars==0)throw new AssertionError("ABusVars");
			nodeA[0]=m.readByte(vars);if(nodeA[0]<1||nodeA[0]>127)throw new AssertionError("node "+nodeA[0]);
			if(m.readWord(vars+0x1a)!=0)throw new AssertionError("net");
			if(m.readLong(AppleTalk68k.LAP_MGR_PTR)==0)throw new AssertionError("LAPMgrPtr");
			// Gestalt 'atlk': AppleTalk 58
			vm.p.cpu.d[0]=0x61746c6b;vm.p.toolbox.handle(vm.p.cpu,0xa1ad,0);
			if(vm.p.cpu.d[0]!=0||vm.p.cpu.a[0]!=58)throw new AssertionError("gestaltAppleTalkVersion "+vm.p.cpu.a[0]);
		}},10);
		b.run(new Step(){public void run(Vm vm) throws Exception {int vars=vm.m().readLong(AppleTalk68k.ABUS_VARS);nodeB[0]=vm.m().readByte(vars);}},10);
		if(nodeA[0]==nodeB[0])throw new AssertionError("both programs got node "+nodeA[0]);
		System.out.println("nodes "+nodeA[0]+" and "+nodeB[0]);

		// --- A: an ATP socket and a name on it (registerName with verification)
		final int[] socketA=new int[1];
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();
			int r=vm.control(pb,AppleTalk68k.ATP_REF,254);if(r!=0)throw new AssertionError("openATPSkt "+r);
			socketA[0]=m.readByte(pb+28);if(socketA[0]<128)throw new AssertionError("dynamic socket "+socketA[0]);
			// NamesTableEntry: qNext, address(net,node,socket), enumerator, then the packed entity (NBPSetNTE's layout)
			int nte=m.allocate(120,2);m.fill(nte,120,0);m.writeByte(nte+7,socketA[0]);
			byte[] e=m.readBytes(vm.entity("Zebra Server","HZTest","*"),3+12+6+1);m.load(nte+9,e);
			pb=vm.pb();m.writeByte(pb+28,7);m.writeByte(pb+29,2);m.writeLong(pb+30,nte);m.writeByte(pb+34,1);
			r=vm.control(pb,AppleTalk68k.MPP_REF,253);if(r!=0)throw new AssertionError("registerName "+r);
			if(m.readByte(nte+6)!=nodeA[0])throw new AssertionError("the NTE's node was not filled in");
			// the same name again is a duplicate
			int nte2=m.allocate(120,2);m.load(nte2,m.readBytes(nte,120));pb=vm.pb();m.writeByte(pb+28,7);m.writeByte(pb+29,2);m.writeLong(pb+30,nte2);m.writeByte(pb+34,1);
			r=vm.control(pb,AppleTalk68k.MPP_REF,253);if(r!=AppleTalk68k.NBP_DUPLICATE)throw new AssertionError("duplicate registerName "+r);
		}},15);

		// --- B: lookupName finds it (NBPExtract's tuple layout), confirmName agrees on the socket
		final int[] foundNode=new int[1],foundSocket=new int[1];
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int buffer=m.allocate(512,2);
			m.writeByte(pb+28,2);m.writeByte(pb+29,2);m.writeLong(pb+30,vm.entity("=","HZTest","*"));m.writeLong(pb+34,buffer);m.writeWord(pb+38,512);m.writeWord(pb+40,4);
			int r=vm.control(pb,AppleTalk68k.MPP_REF,251);if(r!=0)throw new AssertionError("lookupName "+r);
			int got=m.readWord(pb+42);if(got!=1)throw new AssertionError("numGotten "+got);
			foundNode[0]=m.readByte(buffer+2);foundSocket[0]=m.readByte(buffer+3);
			String object=new String(m.readBytes(buffer+6,m.readByte(buffer+5)),"ISO-8859-1");
			if(foundNode[0]!=nodeA[0]||foundSocket[0]!=socketA[0]||!object.equals("Zebra Server"))throw new AssertionError("tuple "+foundNode[0]+":"+foundSocket[0]+" "+object);
			pb=vm.pb();m.writeByte(pb+28,2);m.writeByte(pb+29,2);m.writeLong(pb+30,vm.entity("Zebra Server","HZTest","*"));
			m.writeWord(pb+34,0);m.writeByte(pb+36,foundNode[0]);m.writeByte(pb+37,foundSocket[0]);
			r=vm.control(pb,AppleTalk68k.MPP_REF,250);if(r!=0)throw new AssertionError("confirmName "+r);
			m.writeByte(pb+37,5);r=vm.control(pb,AppleTalk68k.MPP_REF,250);
			if(r!=AppleTalk68k.NBP_CONF_DIFF||m.readByte(pb+38)!=socketA[0])throw new AssertionError("confirmName at another socket "+r);
		}},20);
		System.out.println("NBP: found node "+foundNode[0]+" socket "+foundSocket[0]);

		// --- A waits for a request (synchronous GetRequest), answers with SendResponse; B sends an exactly-once request
		final Throwable[] failure=new Throwable[1];final String[] received=new String[1];
		CountDownLatch server=a.start(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int data=m.allocate(64,2);
			m.writeByte(pb+28,socketA[0]);m.writeWord(pb+34,64);m.writeLong(pb+36,data);
			int r=vm.control(pb,AppleTalk68k.ATP_REF,253);if(r!=0)throw new AssertionError("getRequest "+r);
			received[0]=new String(m.readBytes(data,m.readWord(pb+34)),"ISO-8859-1")+" user="+Integer.toHexString(m.readLong(pb+18));
			if((m.readByte(pb+29)&0x20)==0)throw new AssertionError("exactly-once flag not reported");
			// two responses through a BDS; the second carries EOM. A response's length is its buffSize: dataSize is left 0, as
			// Apple's HyperAppleTalk Respond() does (HZ read dataSize and every response arrived empty)
			int bds=m.allocate(24,2);int d1=m.allocate(8,2),d2=m.allocate(8,2);m.load(d1,"po".getBytes());m.load(d2,"ng".getBytes());
			m.writeWord(bds,2);m.writeLong(bds+2,d1);m.writeWord(bds+6,0);m.writeLong(bds+8,0x11111111);
			m.writeWord(bds+12,2);m.writeLong(bds+14,d2);m.writeWord(bds+18,0);m.writeLong(bds+20,0x22222222);
			int rpb=vm.pb();m.writeByte(rpb+28,socketA[0]);m.writeByte(rpb+29,m.readByte(pb+29)|0x10);m.load(rpb+30,m.readBytes(pb+30,4));
			m.writeLong(rpb+40,bds);m.writeByte(rpb+44,2);m.writeByte(rpb+45,2);m.writeWord(rpb+46,m.readWord(pb+46));
			r=vm.control(rpb,AppleTalk68k.ATP_REF,252);if(r!=0)throw new AssertionError("sendResponse "+r); // completes at the requester's release
		}},failure);
		Thread.sleep(300);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int req=m.allocate(8,2);m.load(req,"ping".getBytes());
			int bds=m.allocate(48,2);m.fill(bds,48,0);int b1=m.allocate(16,2),b2=m.allocate(16,2),b3=m.allocate(16,2);
			m.writeWord(bds,16);m.writeLong(bds+2,b1);m.writeWord(bds+12,16);m.writeLong(bds+14,b2);m.writeWord(bds+24,16);m.writeLong(bds+26,b3);
			m.writeLong(pb+18,0xcafe1234);m.writeByte(pb+29,0x20);m.writeWord(pb+30,0);m.writeByte(pb+32,foundNode[0]);m.writeByte(pb+33,foundSocket[0]);
			m.writeWord(pb+34,4);m.writeLong(pb+36,req);m.writeLong(pb+40,bds);m.writeByte(pb+44,3);m.writeByte(pb+45,2);m.writeByte(pb+47,3);
			int r=vm.control(pb,AppleTalk68k.ATP_REF,255);if(r!=0)throw new AssertionError("sendRequest "+r);
			int n=m.readByte(pb+46);if(n!=2)throw new AssertionError("numOfResps "+n);
			String reply=new String(m.readBytes(b1,m.readWord(bds+6)),"ISO-8859-1")+new String(m.readBytes(b2,m.readWord(bds+18)),"ISO-8859-1");
			if(!reply.equals("pong")||m.readLong(bds+8)!=0x11111111||m.readLong(bds+20)!=0x22222222)throw new AssertionError("reply "+reply);
		}},20);
		if(!server.await(10,TimeUnit.SECONDS))throw new AssertionError("the responder did not finish (no TRel?)");
		if(failure[0]!=null)throw new AssertionError(failure[0].toString(),failure[0]);
		if(!"ping user=cafe1234".equals(received[0]))throw new AssertionError("received "+received[0]);
		System.out.println("ATP: "+received[0]+" -> pong");

		// --- a DDP socket listener in 68K on A: MOVE.W #64,D3; MOVEA.L #buffer,A3; JSR 2(A4); MOVE.W D3,left; ADDQ.W #1,calls; RTS
		final int[] listenerSocket=new int[1],buffer=new int[1],counters=new int[1];
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();buffer[0]=m.allocate(64,2);m.fill(buffer[0],64,0);counters[0]=m.allocate(8,2);m.fill(counters[0],8,0);
			int code=m.allocate(32,2);
			m.writeWord(code,0x363c);m.writeWord(code+2,64);m.writeWord(code+4,0x267c);m.writeLong(code+6,buffer[0]);m.writeWord(code+10,0x4eac);m.writeWord(code+12,2);
			m.writeWord(code+14,0x33c3);m.writeLong(code+16,counters[0]);m.writeWord(code+20,0x5279);m.writeLong(code+22,counters[0]+2);m.writeWord(code+26,0x4e75);
			int pb=vm.pb();m.writeByte(pb+28,0);m.writeLong(pb+30,code);
			int r=vm.control(pb,AppleTalk68k.MPP_REF,248);if(r!=0)throw new AssertionError("openSkt "+r);
			listenerSocket[0]=m.readByte(pb+28);
		}},10);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();m.writeByte(pb+28,0);
			int r=vm.control(pb,AppleTalk68k.MPP_REF,248);if(r!=0)throw new AssertionError("openSkt "+r);int s=m.readByte(pb+28);
			// BuildDDPwds: a 17-byte header whose entry points at its second byte, then the data
			int header=m.allocate(18,2);m.fill(header,18,0);int wds=m.allocate(20,2);int data=m.allocate(8,2);m.load(data,"hello".getBytes());
			m.writeWord(wds,0);m.writeLong(wds+2,header+1);m.writeWord(wds+6,5);m.writeLong(wds+8,data);m.writeWord(wds+12,0);
			m.writeWord(header+1+7,0);m.writeByte(header+1+11,foundNode[0]);m.writeByte(header+1+13,listenerSocket[0]);m.writeByte(header+1+15,77);
			pb=vm.pb();m.writeByte(pb+28,s);m.writeLong(pb+30,wds);
			r=vm.control(pb,AppleTalk68k.MPP_REF,246);if(r!=0)throw new AssertionError("writeDDP "+r);
		}},10);
		Thread.sleep(500); // the datagram reaches A's listener as a deferred task of its emulation thread
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			if(m.readWord(counters[0]+2)!=1)throw new AssertionError("listener calls "+m.readWord(counters[0]+2));
			int left=(short)m.readWord(counters[0]);if(left!=64-5)throw new AssertionError("ReadRest left "+left);
			String got=new String(m.readBytes(buffer[0],5),"ISO-8859-1");if(!got.equals("hello"))throw new AssertionError("listener data "+got);
			int vars=m.readLong(AppleTalk68k.ABUS_VARS); // the read-header area holds the LAP header and a long DDP header
			if(m.readByte(vars+1)!=nodeA[0]||m.readByte(vars+2)!=nodeB[0]||m.readByte(vars+3)!=2||m.readByte(vars+4+12)!=77||m.readByte(vars+4+9)!=nodeB[0])throw new AssertionError("RHA");
			// removeName, then the name is gone
			int pb=vm.pb();m.writeLong(pb+30,vm.entity("Zebra Server","HZTest","*"));
			int r=vm.control(pb,AppleTalk68k.MPP_REF,252);if(r!=0)throw new AssertionError("removeName "+r);
			r=vm.control(pb,AppleTalk68k.MPP_REF,252);if(r!=AppleTalk68k.NBP_NOT_FOUND)throw new AssertionError("removeName again "+r);
		}},15);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int buffer=m.allocate(512,2);
			m.writeByte(pb+28,1);m.writeByte(pb+29,1);m.writeLong(pb+30,vm.entity("=","HZTest","*"));m.writeLong(pb+34,buffer);m.writeWord(pb+38,512);m.writeWord(pb+40,4);
			int r=vm.control(pb,AppleTalk68k.MPP_REF,251);if(r!=0||m.readWord(pb+42)!=0)throw new AssertionError("lookup after remove "+r+" "+m.readWord(pb+42));
			// GetZoneList/GetMyZone: no router
			pb=vm.pb();m.writeWord(pb+28,7);m.writeLong(pb+34,m.allocate(578,2));
			r=vm.control(pb,AppleTalk68k.XPP_REF,246);if(r!=AppleTalk68k.NO_BRIDGE_ERR)throw new AssertionError("GetMyZone "+r);
		}},10);
		// --- ADSP: A listens (dspCLInit/dspCLListen), B connects (dspInit/dspOpen ocRequest), A accepts (ocAccept); data, attention, close
		final int[] listenerSocketA=new int[1],ccbA=new int[1],ccbB=new int[1],endA=new int[1],endB=new int[1];
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int ccb=m.allocate(242,2);m.fill(ccb,242,0);
			m.writeLong(pb+34,ccb);m.writeByte(pb+58,0);
			int r=vm.control(pb,AppleTalk68k.DSP_REF,251);if(r!=0)throw new AssertionError("dspCLInit "+r);
			listenerSocketA[0]=m.readByte(pb+58);if(m.readWord(ccb+6)!=1)throw new AssertionError("listener state");
			m.writeWord(pb+26,0);m.writeWord(pb+32,m.readWord(pb+32)); // keep refNum
		}},10);
		final Throwable[] adspFailure=new Throwable[1];
		CountDownLatch acceptor=a.start(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();
			// the listener's refNum is 1 (the first ADSP object of this VM)
			m.writeWord(pb+32,1);
			int r=vm.control(pb,AppleTalk68k.DSP_REF,249);if(r!=0)throw new AssertionError("dspCLListen "+r);
			int remoteCid=m.readWord(pb+36),remoteNode=m.readByte(pb+40),remoteSocket=m.readByte(pb+41);
			if(remoteNode!=nodeB[0]||remoteCid==0)throw new AssertionError("listen result "+remoteNode+" cid "+remoteCid);
			int ipb=vm.pb();ccbA[0]=m.allocate(242,2);m.fill(ccbA[0],242,0);int attn=m.allocate(570,2);
			m.writeLong(ipb+34,ccbA[0]);m.writeWord(ipb+42,600);m.writeLong(ipb+44,m.allocate(600,2));m.writeWord(ipb+48,600);m.writeLong(ipb+50,m.allocate(600,2));m.writeLong(ipb+54,attn);m.writeByte(ipb+58,0);
			r=vm.control(ipb,AppleTalk68k.DSP_REF,255);if(r!=0)throw new AssertionError("dspInit "+r);
			endA[0]=m.readWord(ipb+32);
			int opb=vm.pb();m.writeWord(opb+32,endA[0]);m.load(opb+36,m.readBytes(pb+36,6));m.writeLong(opb+46,m.readLong(pb+46));m.writeWord(opb+50,m.readWord(pb+50));m.writeLong(opb+56,m.readLong(pb+56));m.writeByte(opb+64,3);
			r=vm.control(opb,AppleTalk68k.DSP_REF,253);if(r!=0)throw new AssertionError("dspOpen accept "+r);
			if(m.readWord(ccbA[0]+6)!=4)throw new AssertionError("state after accept "+m.readWord(ccbA[0]+6));
		}},adspFailure);
		Thread.sleep(300);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int ipb=vm.pb();ccbB[0]=m.allocate(242,2);m.fill(ccbB[0],242,0);int attn=m.allocate(570,2);
			m.writeLong(ipb+34,ccbB[0]);m.writeWord(ipb+42,600);m.writeLong(ipb+44,m.allocate(600,2));m.writeWord(ipb+48,600);m.writeLong(ipb+50,m.allocate(600,2));m.writeLong(ipb+54,attn);m.writeByte(ipb+58,0);
			int r=vm.control(ipb,AppleTalk68k.DSP_REF,255);if(r!=0)throw new AssertionError("dspInit "+r);
			endB[0]=m.readWord(ipb+32);
			int opb=vm.pb();m.writeWord(opb+32,endB[0]);m.writeWord(opb+38,0);m.writeByte(opb+40,nodeA[0]);m.writeByte(opb+41,listenerSocketA[0]);m.writeByte(opb+64,1);
			r=vm.control(opb,AppleTalk68k.DSP_REF,253);if(r!=0)throw new AssertionError("dspOpen request "+r);
			if(m.readWord(ccbB[0]+6)!=4||m.readByte(ccbB[0]+12)!=nodeA[0]||m.readByte(ccbB[0]+13)==listenerSocketA[0])throw new AssertionError("requester's CCB: state "+m.readWord(ccbB[0]+6)+" remote "+m.readByte(ccbB[0]+12)+":"+m.readByte(ccbB[0]+13));
		}},20);
		if(!acceptor.await(10,TimeUnit.SECONDS))throw new AssertionError("the acceptor did not finish");
		if(adspFailure[0]!=null)throw new AssertionError(adspFailure[0].toString(),adspFailure[0]);
		System.out.println("ADSP: connection open (A end "+endA[0]+", B end "+endB[0]+")");
		final String[] text=new String[1];
		CountDownLatch reader=a.start(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int buf=m.allocate(64,2);m.writeWord(pb+32,endA[0]);m.writeWord(pb+34,64);m.writeLong(pb+38,buf);
			int r=vm.control(pb,AppleTalk68k.DSP_REF,246);if(r!=0)throw new AssertionError("dspRead "+r);
			text[0]=new String(m.readBytes(buf,m.readWord(pb+36)),"ISO-8859-1")+(m.readByte(pb+42)!=0?" eom":"");
			// an attention message back to B (acknowledged by B's driver)
			int apb=vm.pb();int adata=m.allocate(8,2);m.load(adata,"hey".getBytes());m.writeWord(apb+32,endA[0]);m.writeWord(apb+34,7);m.writeWord(apb+36,3);m.writeLong(apb+38,adata);
			r=vm.control(apb,AppleTalk68k.DSP_REF,244);if(r!=0)throw new AssertionError("dspAttention "+r);
		}},adspFailure);
		Thread.sleep(300);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();int data=m.allocate(16,2);m.load(data,"hello adsp".getBytes());
			m.writeWord(pb+32,endB[0]);m.writeWord(pb+34,10);m.writeLong(pb+38,data);m.writeByte(pb+42,1);m.writeByte(pb+43,1);
			int r=vm.control(pb,AppleTalk68k.DSP_REF,245);if(r!=0||m.readWord(pb+36)!=10)throw new AssertionError("dspWrite "+r);
		}},10);
		if(!reader.await(10,TimeUnit.SECONDS))throw new AssertionError("the reader did not finish");
		if(adspFailure[0]!=null)throw new AssertionError(adspFailure[0].toString(),adspFailure[0]);
		if(!"hello adsp eom".equals(text[0]))throw new AssertionError("read "+text[0]);
		Thread.sleep(300);
		b.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			if((m.readByte(ccbB[0]+8)&0x20)==0||m.readWord(ccbB[0]+14)!=7||m.readWord(ccbB[0]+16)!=3)throw new AssertionError("attention: flags "+m.readByte(ccbB[0]+8)+" code "+m.readWord(ccbB[0]+14));
			int attn=m.readLong(ccbB[0]+18);if(!"hey".equals(new String(m.readBytes(attn,3),"ISO-8859-1")))throw new AssertionError("attention data");
			int spb=vm.pb();m.writeWord(spb+32,endB[0]);int r=vm.control(spb,AppleTalk68k.DSP_REF,247);if(r!=0||m.readLong(spb+34)!=ccbB[0]||m.readWord(spb+38)!=0)throw new AssertionError("dspStatus "+r+" pending "+m.readWord(spb+38));
			int cpb=vm.pb();m.writeWord(cpb+32,endB[0]);m.writeByte(cpb+34,0);r=vm.control(cpb,AppleTalk68k.DSP_REF,252);if(r!=0)throw new AssertionError("dspClose "+r);
			if(m.readWord(ccbB[0]+6)!=6)throw new AssertionError("state after close");
			int rpb=vm.pb();m.writeWord(rpb+32,endB[0]);r=vm.control(rpb,AppleTalk68k.DSP_REF,254);if(r!=0)throw new AssertionError("dspRemove "+r);
		}},10);
		Thread.sleep(500);
		a.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			if(m.readWord(ccbA[0]+6)!=6||(m.readByte(ccbA[0]+8)&0x80)==0)throw new AssertionError("close advice: state "+m.readWord(ccbA[0]+6)+" flags "+m.readByte(ccbA[0]+8));
			int pb=vm.pb();m.writeWord(pb+32,endA[0]);int r=vm.control(pb,AppleTalk68k.DSP_REF,254);if(r!=0)throw new AssertionError("dspRemove "+r);
			pb=vm.pb();m.writeWord(pb+32,1);r=vm.control(pb,AppleTalk68k.DSP_REF,250);if(r!=0)throw new AssertionError("dspCLRemove "+r);
		}},10);
		System.out.println("ADSP: "+text[0]+", attention and close advice delivered");
		// --- HyperCard (creator 'WILD') sees AppleTalk off: port B unconfigured, no ABusVars, .MPP open refused (no access dialog)
		File card=App68kSmokeTest.buildApplication(new File(dir,"HelloCard"));
		byte[] info=new byte[16];System.arraycopy("APPLWILD".getBytes("ISO-8859-1"),0,info,0,8);FinderInfo68k.write(card,info);
		if(FinderInfo68k.creator(card)!=Toolbox68k.HYPERCARD_CREATOR)throw new AssertionError("creator not written");
		final Vm hc=launch(card);
		hc.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			if(m.readByte(AppleTalk68k.PORT_B_USE)!=0x80||(m.readByte(AppleTalk68k.SP_CONFIG)&15)==1||m.readLong(AppleTalk68k.ABUS_VARS)!=0)throw new AssertionError("HyperCard sees AppleTalk on");
			int pb=vm.pb();int name=vm.pstr(".MPP");m.writeLong(pb+18,name);vm.p.cpu.a[0]=pb;
			if(!vm.p.toolbox.handle(vm.p.cpu,OPEN,0))throw new AssertionError("Open not handled");
			if((short)m.readWord(pb+16)==0)throw new AssertionError("HyperCard opened .MPP");
		}},10);
		System.out.println("HyperCard: AppleTalk off");
		System.out.println("68K AppleTalk test passed");
		System.exit(0);
	}
}
