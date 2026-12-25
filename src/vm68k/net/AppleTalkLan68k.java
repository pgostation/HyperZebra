import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayDeque;
import java.util.Enumeration;

/**
 * LocalTalk over UDP: the multicast group other HyperZebra processes and emulators on the LAN use as their LocalTalk cable
 * (see {@link AppleTalk68k}; each datagram is a 4-byte sender tag and the LLAP frame). ENQs from the LAN for our nodes are
 * answered with lapACK.
 */
final class AppleTalkLan68k extends AppleTalk68k.Lan {
	private static final boolean TRACE=AppleTalk68k.TRACE;
	private final byte[] tag=new byte[4];
	private DatagramChannel channel;private boolean sendFailed;
	private InetAddress group;
	private AppleTalk68k.Hub hub;
	/** Set by the reader when a frame from the node being probed arrives. */
	private volatile int probing=-1;private volatile boolean probeHit;

	AppleTalkLan68k(){new java.util.Random().nextBytes(tag);}

	/** Opens the multicast channel (IPv4 only: a dual-stack socket cannot send to the group on macOS). */
	@Override boolean join(AppleTalk68k.Hub hub){
		this.hub=hub;
		try{
			group=InetAddress.getByName(AppleTalk68k.Hub.GROUP);
			DatagramChannel c=DatagramChannel.open(StandardProtocolFamily.INET);
			c.setOption(StandardSocketOptions.SO_REUSEADDR,true);
			try{c.setOption(StandardSocketOptions.SO_REUSEPORT,true);}catch(Exception ignored){} // other HyperZebra processes on this computer share the port
			c.bind(new InetSocketAddress(AppleTalk68k.Hub.PORT));
			c.setOption(StandardSocketOptions.IP_MULTICAST_LOOP,true);
			NetworkInterface send=null;int joinedCount=0;
			for(Enumeration<NetworkInterface> e=NetworkInterface.getNetworkInterfaces();e.hasMoreElements();){
				NetworkInterface ni=e.nextElement();
				try{
					if(!ni.isUp()||ni.isLoopback()||!ni.supportsMulticast())continue;
					boolean v4=false;for(Enumeration<InetAddress> a=ni.getInetAddresses();a.hasMoreElements();)if(a.nextElement().getAddress().length==4)v4=true;
					if(!v4)continue;
					c.join(group,ni);joinedCount++;
					if(send==null||ni.getName().equals("en0"))send=ni;
				}catch(Exception ex){if(TRACE)System.err.println("[atalk] "+ni.getName()+": "+ex);}
			}
			if(joinedCount==0){c.close();if(TRACE)System.err.println("[atalk] no multicast interface: AppleTalk stays inside this process");return false;}
			if(send!=null)c.setOption(StandardSocketOptions.IP_MULTICAST_IF,send);
			channel=c;
			Thread reader=new Thread(this::read,"AppleTalk LToUDP");reader.setDaemon(true);reader.start();
			if(TRACE)System.err.println("[atalk] joined "+AppleTalk68k.Hub.GROUP+":"+AppleTalk68k.Hub.PORT+" on "+joinedCount+" interface(s), sending on "+(send==null?"default":send.getName()));
			return true;
		}catch(Exception e){if(TRACE)System.err.println("[atalk] LToUDP unavailable: "+e);channel=null;return false;}
	}
	/** ENQs for the number: another node's answer (or any of its frames) means it is taken. */
	@Override boolean free(int node){
		probeHit=false;probing=node;
		try{for(int i=0;i<4&&!probeHit;i++){transmit(new byte[]{(byte)node,(byte)node,(byte)AppleTalk68k.LAP_ENQ});Thread.sleep(15);}}
		catch(InterruptedException e){Thread.currentThread().interrupt();probing=-1;return true;}
		probing=-1;
		return !probeHit;
	}
	@Override void transmit(byte[] frame){
		DatagramChannel c=channel;if(c==null)return;
		ByteBuffer d=ByteBuffer.allocate(4+frame.length);d.put(tag).put(frame).flip();
		try{c.send(d,new InetSocketAddress(group,AppleTalk68k.Hub.PORT));}
		catch(Exception e){if(TRACE&&!sendFailed)System.err.println("[atalk] send: "+e+" (is HyperZebra allowed to use the local network?)");sendFailed=true;}
	}
	@Override void await(ArrayDeque<byte[]> inbound){
		synchronized(inbound){if(inbound.isEmpty()){try{inbound.wait(5);}catch(InterruptedException e){Thread.currentThread().interrupt();}}}
	}
	private void read(){
		ByteBuffer buf=ByteBuffer.allocate(2048);
		while(true){
			buf.clear();
			try{if(channel.receive(buf)==null)continue;}catch(Exception e){return;}
			int n=buf.position();if(n<4+AppleTalk68k.LAP_HEADER)continue;
			boolean own=true;for(int i=0;i<4;i++)if(buf.get(i)!=tag[i])own=false;
			if(own)continue;
			byte[] frame=new byte[n-4];buf.position(4);buf.get(frame);
			int dst=frame[0]&0xff,src=frame[1]&0xff,type=frame[2]&0xff;
			if(src==probing)probeHit=true;
			if(type==AppleTalk68k.LAP_ENQ){for(AppleTalk68k m:hub.members)if(m.node()==dst){transmit(new byte[]{(byte)src,(byte)dst,(byte)AppleTalk68k.LAP_ACK});break;}continue;}
			if(type==AppleTalk68k.LAP_ACK)continue;
			for(AppleTalk68k m:hub.members)if(dst==255||dst==m.node())m.receive(frame);
		}
	}
}
