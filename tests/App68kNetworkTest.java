import java.io.File;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CountDownLatch;

/** Exercises the MacTCP driver (TCPCreate/ActiveOpen/Send/Rcv/Close) and the DNR against a local echo server, then plain HTTP to a
 *  web server's port 80 through the web gateway (WebGateway68k), the page fetched over HTTPS. */
public class App68kNetworkTest {
	public static void main(String[] args) throws Exception {
		final ServerSocket server=new ServerSocket(0);
		Thread echo=new Thread(new Runnable(){public void run(){try{Socket s=server.accept();byte[] b=new byte[64];int n=s.getInputStream().read(b);s.getOutputStream().write(b,0,n);s.getOutputStream().flush();s.close();}catch(Exception e){e.printStackTrace();}}});
		echo.setDaemon(true);echo.start();
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final MacApp68k p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];final int port=server.getLocalPort();
		final int web=WebGateway68kTest.startSite();
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;
			int pb=m.allocate(120,4);int name=m.allocate(8,2);m.load(name,new byte[]{4,'.','I','P','P'});
			m.writeLong(pb+18,name);cpu.a[0]=pb;
			if(!tb.handle(cpu,0xa000,0))throw new AssertionError("open driver");
			int ref=(short)m.readWord(pb+24);if(ref==0)throw new AssertionError("driver refnum");
			int buffer=m.allocate(8192,4);
			m.fill(pb,120,0);m.writeWord(pb+24,ref);m.writeWord(pb+26,30);m.writeLong(pb+32,buffer);m.writeLong(pb+36,8192);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPCreate "+(short)m.readWord(pb+16));
			int stream=m.readLong(pb+28);
			m.writeWord(pb+26,32);m.writeLong(pb+36,0x7f000001);m.writeWord(pb+40,port);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPActiveOpen "+(short)m.readWord(pb+16));
			int wds=m.allocate(16,2);int data=m.allocate(8,2);m.load(data,"hello".getBytes());m.writeWord(wds,5);m.writeLong(wds+2,data);m.writeWord(wds+6,0);
			m.fill(pb+32,70,0);m.writeWord(pb+26,34);m.writeLong(pb+38,wds);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPSend "+(short)m.readWord(pb+16));
			int rcv=m.allocate(64,2);m.fill(pb+32,70,0);m.writeWord(pb+26,37);m.writeByte(pb+32,5);m.writeLong(pb+36,rcv);m.writeWord(pb+40,64);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPRcv "+(short)m.readWord(pb+16));
			int n=m.readWord(pb+40);result[0]=new String(m.readBytes(rcv,n));
			m.writeWord(pb+26,38);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			m.writeWord(pb+26,42);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			// plain HTTP to port 80's stand-in: through the web gateway, which fetches the page over HTTPS
			m.fill(pb,120,0);m.writeWord(pb+24,ref);m.writeWord(pb+26,30);m.writeLong(pb+32,buffer);m.writeLong(pb+36,8192);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			m.fill(pb+32,70,0);m.writeWord(pb+26,32);m.writeLong(pb+36,0x7f000001);m.writeWord(pb+40,web);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPActiveOpen to the web server "+(short)m.readWord(pb+16));
			if(m.readLong(pb+36)!=0x7f000001||m.readWord(pb+40)!=web)throw new AssertionError("the program sees the address it asked for: "+Integer.toHexString(m.readLong(pb+36))+":"+m.readWord(pb+40));
			byte[] request="GET /page HTTP/1.0\r\nHost: secure.test\r\n\r\n".getBytes("ISO-8859-1");
			int get=m.allocate(request.length,2);m.load(get,request);m.writeWord(wds,request.length);m.writeLong(wds+2,get);m.writeWord(wds+6,0);
			m.fill(pb+32,70,0);m.writeWord(pb+26,34);m.writeLong(pb+38,wds);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			if(m.readWord(pb+16)!=0)throw new AssertionError("TCPSend the request "+(short)m.readWord(pb+16));
			StringBuilder page=new StringBuilder();int got=m.allocate(4096,2);
			for(int i=0;i<200;i++){
				m.fill(pb+32,70,0);m.writeWord(pb+26,37);m.writeByte(pb+32,5);m.writeLong(pb+36,got);m.writeWord(pb+40,4096);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
				if(m.readWord(pb+16)!=0)break;
				page.append(new String(m.readBytes(got,m.readWord(pb+40)),"ISO-8859-1"));
			}
			if(!page.toString().startsWith("HTTP/1.0 200 OK")||!page.toString().contains("href=\"http://secure.test/next\""))throw new AssertionError("the page through the gateway: "+page);
			m.writeWord(pb+26,38);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			m.writeWord(pb+26,42);cpu.a[0]=pb;tb.handle(cpu,0xa004,0);
			result[0]+=" gateway-ok";
			// DNR: StrToAddr("127.0.0.1") synchronously through the dnrp stub
			ResourceFile68k.Resource dnrp=tb.resources.find(ResourceFile68k.fourcc("dnrp"),1);
			int code=tb.resources.handleFor(dnrp);int entry=m.readLong(code);
			int host=m.allocate(16,2);m.load(host,"127.0.0.1\0".getBytes());int info=m.allocate(276,2);
			int sp=cpu.a[7];cpu.pushLong(0);cpu.pushLong(0);cpu.pushLong(info);cpu.pushLong(host);cpu.pushLong(3);
			cpu.call(entry);cpu.a[7]=sp;
			if(cpu.d[0]!=0||m.readLong(info+260)!=0x7f000001)throw new AssertionError("DNR StrToAddr "+cpu.d[0]+" "+Integer.toHexString(m.readLong(info+260)));
			result[0]+=" dnr-ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		try{if(!done.await(40,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");}finally{WebGateway68kTest.stopSite();}
		if(!"hello gateway-ok dnr-ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K MacTCP test passed: "+result[0]);
		System.exit(0);
	}
}
