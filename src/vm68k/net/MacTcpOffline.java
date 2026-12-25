import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MacTCP on a Macintosh without a network: the browser's classic player (a page has no sockets). The driver opens and makes
 * streams and the resolver answers, as with a modem that is not connected: the programs start (Anarchie 2.0, Maven and NetPresenz
 * ended at once without the driver or its resolver), and a connection fails when one is asked for.
 */
final class MacTcpOffline extends MacTcpCore {
	private static final class Stream {int buffer,length;final List<Integer> waiting=new ArrayList<Integer>();}
	private final Map<Integer,Stream> streams=new HashMap<Integer,Stream>();
	private int nextStream=0x00fe0000,nextPort=1023;

	MacTcpOffline(Toolbox68k tb){super(tb);}
	@Override int openStreams(){return streams.size();}
	@Override void shutDown(){shutDown=true;streams.clear();}

	@Override boolean control(M68kCpu cpu,int pb,int trap,boolean async) throws M68kException {
		if(trap==0x06){finish(pb,NO_ERR,async);return true;}
		int csCode=(short)memory.readWord(pb+CS_CODE);
		memory.writeWord(pb+16,IN_PROGRESS);cpu.d[0]=NO_ERR;
		if(Mac68kApi.TRACE)System.err.println("[tcp] offline csCode "+csCode+(async?" async":""));
		Stream s=streams.get(memory.readLong(pb+STREAM));
		switch(csCode){
			case 15:memory.writeLong(pb+28,0);memory.writeLong(pb+32,0);finish(pb,NO_ERR,async);return true; // ipctlGetAddr: no address yet
			case 22:case 36:case 43:finish(pb,NO_ERR,async);return true; // UDPBfrReturn, TCPRcvBfrReturn, TCPGlobalInfo
			case 25:memory.writeWord(pb+CS,1500);finish(pb,NO_ERR,async);return true; // UDPMaxMTUSize
			case 20:case 30:{ // UDPCreate, TCPCreate
				s=new Stream();s.buffer=memory.readLong(pb+CS);s.length=memory.readLong(pb+CS+4);
				if(csCode==20&&memory.readWord(pb+CS+12)==0)memory.writeWord(pb+CS+12,++nextPort);
				streams.put(nextStream+=0x10,s);memory.writeLong(pb+STREAM,nextStream);finish(pb,NO_ERR,async);return true;}
			case 21:case 31: // UDPRead, TCPPassiveOpen: nothing comes; an asynchronous one waits until its stream goes
				if(s==null){finish(pb,INVALID_STREAM,async);return true;}
				if(async)s.waiting.add(pb);else finish(pb,COMMAND_TIMEOUT,false);
				return true;
			case 32:finish(pb,s==null?INVALID_STREAM:OPEN_FAILED,async);return true; // TCPActiveOpen
			case 23:finish(pb,s==null?INVALID_STREAM:IP_BAD_ADDR,async);return true; // UDPWrite
			case 34:case 35:case 37:case 40:case 41: // TCPSend, the receives, TCPStatus
				finish(pb,s==null?INVALID_STREAM:CONNECTION_DOESNT_EXIST,async);return true;
			case 38:case 39:if(s!=null)end(s);finish(pb,s==null?INVALID_STREAM:NO_ERR,async);return true; // TCPClose, TCPAbort
			case 24:case 42:{ // UDPRelease, TCPRelease: the buffer goes back to the program
				if(s==null){finish(pb,INVALID_STREAM,async);return true;}
				streams.remove(memory.readLong(pb+STREAM));end(s);
				memory.writeLong(pb+CS,s.buffer);memory.writeLong(pb+CS+4,s.length);finish(pb,NO_ERR,async);return true;}
			default:finish(pb,CONTROL_ERR,async);return true;
		}
	}
	/** The calls still waiting on a stream end. */
	private void end(Stream s) throws M68kException {
		List<Integer> waiting=new ArrayList<Integer>(s.waiting);s.waiting.clear();
		for(int pb:waiting){memory.writeWord(pb+16,CONNECTION_TERMINATED);complete(pb);}
	}

	@Override void dnr(M68kCpu cpu) throws M68kException {
		int sp=cpu.a[7],selector=memory.readLong(sp);
		if(Mac68kApi.TRACE)System.err.println("[tcp] offline DNR selector "+selector);
		switch(selector){
			case 1:case 2:case 5:cpu.d[0]=NO_ERR;return; // OpenResolver, CloseResolver, EnumCache
			case 3:{ // StrToAddr: only an address written as numbers is known (an empty cname: see MacTCP68k)
				String name=cString(memory.readLong(sp+4));int info=memory.readLong(sp+8);Integer address=parseDotted(name);
				if(address!=null){writeHostInfo(info,NO_ERR,"",new int[]{address});cpu.d[0]=NO_ERR;}
				else lookupFails(cpu,info,name,memory.readLong(sp+12),memory.readLong(sp+16),NO_NAME_SERVER);
				return;}
			case 4:addressText(memory.readLong(sp+4),memory.readLong(sp+8));cpu.d[0]=NO_ERR;return;
			case 6:lookupFails(cpu,memory.readLong(sp+8),"",memory.readLong(sp+12),memory.readLong(sp+16),NO_NAME_SERVER);return; // AddrToName
			default:cpu.d[0]=AUTH_NAME_ERR;return;
		}
	}
}
