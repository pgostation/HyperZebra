import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Open Transport for 68K programs, called the way the MPW glue (OpenTransport.o) calls it: through Shared Library Manager
 * stub records bound by the dispatcher in the ASLM globals, Pascal convention for the upper-case entry points and C for the
 * *Priv ones. Synchronous TCP against a local echo server (connect, send, receive, orderly release), the DNR, a listening
 * endpoint accepting a host connection, UDP, and an asynchronous endpoint whose 68K notifier logs its events; plain HTTP to a
 * web server's port 80 through the web gateway (WebGateway68k), the page fetched over HTTPS.
 */
public class App68kOpenTransportTest {
	static MacApp68k p;static M68kMemory m;
	static int record,clientRecord;

	/** Runs {@code body} on the emulation thread and waits for it (each step is a separate deferred run, so the notifier events
	 *  a step caused are delivered before the next one starts). */
	interface Step { void run() throws Exception; }
	static void step(String name,Step body) throws Exception {
		final CountDownLatch done=new CountDownLatch(1);final Throwable[] failure={null};
		p.toolbox.later(()->{try{body.run();}catch(Throwable t){failure[0]=t;}finally{done.countDown();}});
		if(!done.await(30,TimeUnit.SECONDS))throw new AssertionError(name+": timeout");
		if(failure[0]!=null)throw new AssertionError(name+": "+failure[0],failure[0]);
	}

	/** An ASLM stub for function {@code index} of the function set {@code set}, as the glue lays it out (record, class ID, stub code). */
	static int stub(String set,int index) throws Exception {
		int cvr=m.allocate(64,4);m.fill(cvr,64,0);m.writeWord(cvr+12,0x0100);m.writeWord(cvr+14,0x0100);m.load(cvr+16,(set+"\0").getBytes("ISO-8859-1"));
		int rec=m.allocate(16,4);m.fill(rec,16,0);m.writeLong(rec+4,cvr);m.writeWord(rec+12,index);
		int code=m.allocate(32,2);
		int[] words={0x41f9,rec>>>16,rec&0xffff, 0x2010, 0x6704, 0x2040, 0x4ed0, 0x2278,0x02b6, 0x2269,0x010c, 0x2269,0x0088, 0x4ed1};
		for(int i=0;i<words.length;i++)m.writeWord(code+2*i,words[i]);
		return code;
	}
	/** A C call (MPW C: every argument a long, pushed right to left, caller pops; result in D0). */
	static int c(String set,int index,int... args) throws Exception {
		M68kCpu cpu=p.cpu;int code=stub(set,index);int sp=cpu.a[7];
		for(int i=args.length-1;i>=0;i--)cpu.pushLong(args[i]);
		cpu.call(code);cpu.a[7]=sp;return cpu.d[0];
	}
	/** A Pascal call with long arguments and a long result (or a word/Boolean one: {@code resultBytes} 2). */
	static int pascal(String set,int index,int resultBytes,int... args) throws Exception {
		M68kCpu cpu=p.cpu;int code=stub(set,index);int sp=cpu.a[7];
		cpu.a[7]-=resultBytes;
		for(int a:args)cpu.pushLong(a);
		cpu.callPascal(code,args.length*4);
		int r=resultBytes==4?m.readLong(cpu.a[7]):resultBytes==2?m.readWord(cpu.a[7]):0;
		cpu.a[7]=sp;return r;
	}
	static final String UTILS="OTClnt$LclUtils",CLIENT="OTClnt$LclClnt",INET="ot:inet$LclInetClnt",SHARED="OTClnt$CmnShared";
	static int cstring(String s) throws Exception {int a=m.allocate(s.length()+2,2);m.load(a,(s+"\0").getBytes("ISO-8859-1"));return a;}
	static int inetAddress(int host,int port) throws Exception {int a=m.allocate(16,4);m.fill(a,16,0);m.writeWord(a,2);m.writeWord(a+2,port);m.writeLong(a+4,host);return a;}
	static int netbuf(int max,int len,int buf) throws Exception {int nb=m.allocate(12,4);m.writeLong(nb,max);m.writeLong(nb+4,len);m.writeLong(nb+8,buf);return nb;}
	/** A TCall (40 bytes) whose addr points at {@code addr} (16 bytes). */
	static int call(int addr) throws Exception {int t=m.allocate(40,4);m.fill(t,40,0);m.writeLong(t,16);m.writeLong(t+4,addr==0?0:16);m.writeLong(t+8,addr==0?m.allocate(16,4):addr);return t;}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

	public static void main(String[] args) throws Exception {
		final ServerSocket echo=new ServerSocket(0);
		Thread echoThread=new Thread(()->{try{Socket s=echo.accept();InputStream in=s.getInputStream();OutputStream out=s.getOutputStream();byte[] b=new byte[64];int n=in.read(b);out.write(b,0,n);out.flush();s.shutdownOutput();while(in.read(b)>=0){}s.close();}catch(Exception e){e.printStackTrace();}});
		echoThread.setDaemon(true);echoThread.start();
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-ot-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"OTApp"));
		p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		m=p.memory;
		final int port=echo.getLocalPort();
		final int[] ep={0},svc={0},listener={0},udp={0},async={0},log={0};

		step("gestalt",()->{
			Integer otan=p.toolbox.gestaltValue(0x6f74616e);
			check(otan!=null&&(otan&0x11)==0x11,"Gestalt otan "+otan);
			clientRecord=m.allocate(36,4);m.fill(clientRecord,36,0);
			check(c(UTILS,3,1,clientRecord)==0,"InitOpenTransportPriv");
		});
		step("tcp connect/send/receive",()->{
			int cfg=pascal(UTILS,16,4,cstring("tcp"));check(cfg!=0&&cfg!=-1,"OTCreateConfiguration "+cfg);
			int info=m.allocate(32,4),err=m.allocate(4,4);
			ep[0]=c(CLIENT,29,cfg,0,info,err,clientRecord);
			check(ep[0]!=0&&m.readLong(err)==0,"OTOpenEndpoint "+m.readLong(err));
			check(m.readLong(info+24)==2,"TEndpointInfo servtype "+m.readLong(info+24));
			check(pascal(CLIENT,34,4,ep[0])==1,"state T_UNBND");
			check(pascal(CLIENT,10,4,ep[0])==0,"a new endpoint is non-blocking");
			check(pascal(CLIENT,11,4,ep[0])==0,"OTSetBlocking");
			check(pascal(CLIENT,41,4,ep[0],0,0)==0,"OTBind");
			check(pascal(CLIENT,34,4,ep[0])==2,"state T_IDLE");
			check(pascal(CLIENT,43,4,ep[0],call(inetAddress(0x7f000001,port)),0)==0,"OTConnect");
			check(pascal(CLIENT,34,4,ep[0])==5,"state T_DATAXFER");
			int data=cstring("hello");
			check(pascal(CLIENT,51,4,ep[0],data,5,0)==5,"OTSnd");
			int buf=m.allocate(64,4),flags=m.allocate(4,4);
			int n=pascal(CLIENT,52,4,ep[0],buf,64,flags);
			check(n==5&&new String(m.readBytes(buf,5)).equals("hello"),"OTRcv "+n);
			// the echo server closes its side: OTRcv reports kOTLookErr, OTLook T_ORDREL
			int r=pascal(CLIENT,52,4,ep[0],buf,64,flags);
			check(r==OpenTransport.LOOK,"OTRcv after the peer's close "+r);
			check(pascal(CLIENT,37,4,ep[0])==OpenTransport.T_ORDREL,"OTLook T_ORDREL");
			check(pascal(CLIENT,50,4,ep[0])==0,"OTRcvOrderlyDisconnect");
			check(pascal(CLIENT,34,4,ep[0])==7,"state T_INREL");
			check(pascal(CLIENT,48,4,ep[0])==0,"OTSndOrderlyDisconnect");
			check(pascal(CLIENT,34,4,ep[0])==2,"state T_IDLE after release");
			check(c(CLIENT,9,ep[0],clientRecord)==0,"OTCloseProvider");
		});
		final int web=WebGateway68kTest.startSite();
		try{
			step("plain HTTP through the web gateway",()->{
				int cfg=pascal(UTILS,16,4,cstring("tcp"));
				int info=m.allocate(32,4),err=m.allocate(4,4);
				int e=c(CLIENT,29,cfg,0,info,err,clientRecord);
				check(e!=0&&m.readLong(err)==0,"OTOpenEndpoint "+m.readLong(err));
				check(pascal(CLIENT,11,4,e)==0&&pascal(CLIENT,41,4,e,0,0)==0,"OTSetBlocking, OTBind");
				int rcv=call(0);
				check(pascal(CLIENT,43,4,e,call(inetAddress(0x7f000001,web)),rcv)==0,"OTConnect to port 80's stand-in");
				int addr=m.readLong(rcv+8);
				check(m.readWord(addr+2)==web&&m.readLong(addr+4)==0x7f000001,"the program sees the address it asked for, not the gateway's");
				String request="GET /page HTTP/1.0\r\nHost: secure.test\r\nUser-Agent: Mozilla/4.7 (Macintosh; I; PPC)\r\n\r\n";
				check(pascal(CLIENT,51,4,e,cstring(request),request.length(),0)==request.length(),"OTSnd the request");
				int buf=m.allocate(8192,4),flags=m.allocate(4,4);
				StringBuilder got=new StringBuilder();
				for(int n;(n=pascal(CLIENT,52,4,e,buf,8192,flags))>0;)got.append(new String(m.readBytes(buf,n),"ISO-8859-1"));
				check(got.toString().startsWith("HTTP/1.0 200 OK")&&got.toString().contains("href=\"http://secure.test/next\""),"the page fetched over HTTPS, links made http://: "+got);
				check(c(CLIENT,9,e,clientRecord)==0,"OTCloseProvider");
			});
		}finally{WebGateway68kTest.stopSite();}
		step("dnr",()->{
			int err=m.allocate(4,4);
			svc[0]=c(INET,2,-3,0,err,clientRecord);
			check(svc[0]!=0&&m.readLong(err)==0,"OTOpenInternetServices "+m.readLong(err));
			int hinfo=m.allocate(296,4);
			check(pascal(INET,3,4,svc[0],cstring("127.0.0.1"),hinfo)==0&&m.readLong(hinfo+256)==0x7f000001,"OTInetStringToAddress dotted");
			check(pascal(INET,3,4,svc[0],cstring("localhost"),hinfo)==0&&(m.readLong(hinfo+256)>>>24)==127,"OTInetStringToAddress localhost $"+Integer.toHexString(m.readLong(hinfo+256)));
			int host=m.allocate(4,4);
			check(pascal(INET,8,4,cstring("10.1.2.3"),host)==0&&m.readLong(host)==0x0a010203,"OTInetStringToHost");
			int str=m.allocate(32,2);
			M68kCpu cpu=p.cpu;int code=stub(INET,9);int sp=cpu.a[7];cpu.pushLong(0xc0a80001);cpu.pushLong(str);cpu.callPascal(code,8);cpu.a[7]=sp;
			check(new String(m.readCString(str,32)).equals("192.168.0.1"),"OTInetHostToString");
			int addr=m.allocate(16,4);
			code=stub(INET,7);sp=cpu.a[7];cpu.pushLong(addr);cpu.pushWord(8080);cpu.pushLong(0x7f000001);cpu.callPascal(code,10);cpu.a[7]=sp; // OTInitInetAddress: the port is a word
			check(m.readWord(addr)==2&&m.readWord(addr+2)==8080&&m.readLong(addr+4)==0x7f000001,"OTInitInetAddress");
			int iface=m.allocate(600,4);
			check(pascal(INET,10,4,iface,-1)==0&&m.readLong(iface)!=0,"OTInetGetInterfaceInfo");
			check(pascal(INET,10,4,iface,1)!=0,"OTInetGetInterfaceInfo index 1");
			check(c(CLIENT,9,svc[0],clientRecord)==0,"close services");
		});
		final int[] listenPort={0};
		step("listen",()->{
			int err=m.allocate(4,4);
			listener[0]=c(CLIENT,29,pascal(UTILS,16,4,cstring("tcp")),0,0,err,clientRecord);
			int req=m.allocate(16,4);m.writeLong(req,16);m.writeLong(req+4,16);m.writeLong(req+8,inetAddress(0,0));m.writeLong(req+12,1);
			int retAddr=m.allocate(16,4);m.writeLong(retAddr,16);m.writeLong(retAddr+8,m.allocate(16,4));
			check(pascal(CLIENT,41,4,listener[0],req,retAddr)==0,"OTBind listener");
			listenPort[0]=m.readWord(m.readLong(retAddr+8)+2);check(listenPort[0]!=0,"bound port");
			check(pascal(CLIENT,11,4,listener[0])==0,"OTSetBlocking");
		});
		final Socket[] client={null};
		Thread connector=new Thread(()->{try{Thread.sleep(300);client[0]=new Socket("127.0.0.1",listenPort[0]);client[0].getOutputStream().write("ping".getBytes());client[0].getOutputStream().flush();}catch(Exception e){e.printStackTrace();}});
		connector.start();
		step("accept",()->{
			int c=call(0);
			check(pascal(CLIENT,45,4,listener[0],c)==0,"OTListen");
			int err=m.allocate(4,4);
			int worker=c(CLIENT,29,pascal(UTILS,16,4,cstring("tcp")),0,0,err,clientRecord);
			check(pascal(CLIENT,46,4,listener[0],worker,c)==0,"OTAccept");
			check(pascal(CLIENT,34,4,worker)==5,"worker T_DATAXFER");
			int buf=m.allocate(16,4),flags=m.allocate(4,4);
			check(pascal(CLIENT,11,4,worker)==0,"OTSetBlocking on the worker (providers open non-blocking)");
			int n=pascal(CLIENT,52,4,worker,buf,16,flags);
			check(n==4&&new String(m.readBytes(buf,4)).equals("ping"),"OTRcv on the worker "+n);
			check(pascal(CLIENT,47,4,worker,0)==0,"OTSndDisconnect");
			c(CLIENT,9,worker,clientRecord);c(CLIENT,9,listener[0],clientRecord);
		});
		final java.net.DatagramSocket peer=new java.net.DatagramSocket(0);
		step("udp",()->{
			int err=m.allocate(4,4);
			udp[0]=c(CLIENT,29,pascal(UTILS,16,4,cstring("udp")),0,0,err,clientRecord);
			check(pascal(CLIENT,41,4,udp[0],0,0)==0,"OTBind udp");
			int ud=m.allocate(36,4);m.fill(ud,36,0);m.writeLong(ud,16);m.writeLong(ud+4,16);m.writeLong(ud+8,inetAddress(0x7f000001,peer.getLocalPort()));
			m.writeLong(ud+28,3);m.writeLong(ud+32,cstring("abc"));
			check(pascal(CLIENT,53,4,udp[0],ud)==0,"OTSndUData");
		});
		byte[] got=new byte[16];java.net.DatagramPacket dp=new java.net.DatagramPacket(got,16);peer.setSoTimeout(5000);peer.receive(dp);
		check(new String(got,0,dp.getLength()).equals("abc"),"datagram at the host");
		peer.send(new java.net.DatagramPacket("xyz!".getBytes(),4,dp.getAddress(),dp.getPort()));
		Thread.sleep(200);
		step("udp receive",()->{
			int ud=m.allocate(36,4);m.fill(ud,36,0);m.writeLong(ud,16);m.writeLong(ud+8,m.allocate(16,4));m.writeLong(ud+24,2);m.writeLong(ud+32,m.allocate(8,4));
			int flags=m.allocate(4,4);
			check(pascal(CLIENT,54,4,udp[0],ud,flags)==0,"OTRcvUData");
			check(m.readLong(ud+28)==2&&(m.readLong(flags)&1)==1,"first part with T_MORE");
			check(pascal(CLIENT,54,4,udp[0],ud,flags)==0&&m.readLong(ud+28)==2&&m.readLong(flags)==0,"rest");
			check(new String(m.readBytes(m.readLong(ud+32),2)).equals("z!"),"datagram contents");
			check(pascal(CLIENT,13,4,udp[0])==0&&pascal(CLIENT,10,4,udp[0])==0,"sync, non-blocking");
			check(pascal(CLIENT,54,4,udp[0],ud,flags)==OpenTransport.NO_DATA,"kOTNoDataErr when empty");
			c(CLIENT,9,udp[0],clientRecord);
		});
		// asynchronous: a 68K notifier appends each event code to a log (count at +0, codes from +4)
		final ServerSocket echo2=new ServerSocket(0);
		Thread echo2Thread=new Thread(()->{try{Socket s=echo2.accept();byte[] b=new byte[64];int n=s.getInputStream().read(b);s.getOutputStream().write(b,0,n);s.getOutputStream().flush();Thread.sleep(500);s.close();}catch(Exception e){e.printStackTrace();}});
		echo2Thread.setDaemon(true);echo2Thread.start();
		final int[] notifier={0};
		step("async open",()->{
			notifier[0]=m.allocate(32,2);
			int[] words={0x206f,0x0010, 0x2010, 0x5280, 0x2080, 0xe588, 0x21af,0x000c,0x0800, 0x205f, 0x4fef,0x0010, 0x4ed0};
			for(int i=0;i<words.length;i++)m.writeWord(notifier[0]+2*i,words[i]);
			log[0]=m.allocate(256,4);m.fill(log[0],256,0);
			check(c(CLIENT,30,pascal(UTILS,16,4,cstring("tcp")),0,0,notifier[0],log[0],clientRecord)==0,"OTAsyncOpenEndpoint");
		});
		Thread.sleep(100);
		step("async bind",()->{
			check(m.readLong(log[0])==1&&m.readLong(log[0]+4)==OpenTransport.T_OPENCOMPLETE,"T_OPENCOMPLETE logged ("+m.readLong(log[0])+")");
			async[0]=findEndpoint();
			check(pascal(CLIENT,15,2,async[0])==0,"OTIsSynchronous false after an asynchronous open");
			check(pascal(CLIENT,41,4,async[0],0,0)==0,"OTBind async");
		});
		Thread.sleep(100);
		step("async connect",()->{
			check(m.readLong(log[0]+8)==OpenTransport.T_BINDCOMPLETE,"T_BINDCOMPLETE logged");
			int r=pascal(CLIENT,43,4,async[0],call(inetAddress(0x7f000001,echo2.getLocalPort())),0);
			check(r==OpenTransport.NO_DATA,"async OTConnect in progress "+r);
		});
		waitForLog(log,3,"T_CONNECT");
		step("async data",()->{
			check(m.readLong(log[0]+12)==OpenTransport.T_CONNECT,"T_CONNECT logged "+Integer.toHexString(m.readLong(log[0]+12)));
			check(pascal(CLIENT,44,4,async[0],0)==0,"OTRcvConnect");
			check(pascal(CLIENT,51,4,async[0],cstring("async"),5,0)==5,"async OTSnd");
		});
		waitForLog(log,4,"T_DATA");
		step("async receive",()->{
			check(m.readLong(log[0]+16)==OpenTransport.T_DATA,"T_DATA logged");
			int buf=m.allocate(16,4),flags=m.allocate(4,4);
			check(pascal(CLIENT,52,4,async[0],buf,16,flags)==5&&new String(m.readBytes(buf,5)).equals("async"),"async OTRcv");
			check(pascal(CLIENT,52,4,async[0],buf,16,flags)==OpenTransport.NO_DATA,"async OTRcv empty");
		});
		waitForLog(log,5,"T_ORDREL");
		step("async release",()->{
			check(m.readLong(log[0]+20)==OpenTransport.T_ORDREL,"T_ORDREL logged "+Integer.toHexString(m.readLong(log[0]+20)));
			check(pascal(CLIENT,50,4,async[0])==0&&pascal(CLIENT,48,4,async[0])==0,"orderly release");
			check(pascal(CLIENT,42,4,async[0])==0,"async OTUnbind");
			// it completes at once, so its notifier ran before it returned (GUSI waits for the flag in a loop that must not yield)
			check(m.readLong(log[0])==6,"T_UNBINDCOMPLETE delivered before OTUnbind returned ("+m.readLong(log[0])+" events)");
		});
		step("async unbound",()->{
			check(m.readLong(log[0])==6&&m.readLong(log[0]+24)==OpenTransport.T_UNBINDCOMPLETE,"T_UNBINDCOMPLETE logged ("+m.readLong(log[0])+")");
			check(pascal(CLIENT,34,4,async[0])==1,"state T_UNBND after unbinding");
			// a call made in the wrong state fails at once, without a completion event: GUSI's close (MacSSH) answers a
			// T_DISCONNECTCOMPLETE by closing again and recursed until it crashed
			check(pascal(CLIENT,47,4,async[0],0)==OpenTransport.OUT_STATE,"async OTSndDisconnect on an unbound endpoint: kOTOutStateErr");
			check(pascal(CLIENT,42,4,async[0])==OpenTransport.OUT_STATE,"async OTUnbind twice: kOTOutStateErr");
		});
		step("async close",()->{
			check(m.readLong(log[0])==6,"no completion event for the calls that failed ("+m.readLong(log[0])+" events)");
			c(CLIENT,9,async[0],clientRecord);
			// utilities through their C entry points
			int list=m.allocate(4,4);m.writeLong(list,0);int l1=m.allocate(4,4),l2=m.allocate(4,4);
			c(SHARED,24,list,l1);c(SHARED,24,list,l2);
			check(c(SHARED,27,list)==l1&&c(SHARED,28,list)==l2,"OTAddLast/OTGetFirst/OTGetLast");
			int bits=m.allocate(4,4);m.writeByte(bits,0);
			check(c(SHARED,7,bits,3)==0&&m.readByte(bits)==8&&(c(SHARED,9,bits,3)&0xff)==1,"OTAtomicSetBit/TestBit");
		});
		System.out.println("68K Open Transport test passed");
		System.exit(0);
	}
	static int findEndpoint() throws Exception {
		// the cookie of T_OPENCOMPLETE is the endpoint; the notifier logged only the codes, so ask OTWhoAmI's provider table instead
		java.lang.reflect.Field f=OpenTransport.class.getDeclaredField("providers");f.setAccessible(true);
		@SuppressWarnings("unchecked") java.util.Map<Integer,?> providers=(java.util.Map<Integer,?>)f.get(p.toolbox.openTransport());
		for(int ref:providers.keySet())if(ref>0)return ref;
		throw new AssertionError("no endpoint");
	}
	static void waitForLog(int[] log,int count,String what) throws Exception {
		long end=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<end){final int[] n={0};step("poll",()->n[0]=m.readLong(log[0]));if(n[0]>=count)return;Thread.sleep(50);}
		throw new AssertionError("no "+what+" event");
	}
}
