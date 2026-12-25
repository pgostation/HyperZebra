/**
 * Open Transport on a Macintosh without a network: the browser's classic player (a page has no sockets). The libraries are
 * there - a program that imports them starts, and its time stamps, lists and tasks work - and whatever needs an interface or a
 * provider fails as it does where TCP/IP has none: no interface, no endpoint, no Internet services, no mapper. Gestalt says
 * that Open Transport is there: many programs ask only to start (REALbasic's end with an exception without it).
 */
final class OpenTransportOffline extends OpenTransportCore {
	OpenTransportOffline(Toolbox68k tb){super(tb);}

	@Override int delay(int seconds) throws M68kException {
		long end=System.currentTimeMillis()+Math.max(1,seconds)*1000L;
		while(!shutDown&&System.currentTimeMillis()<end){
			tb.runDeferred();tb.runTimers();
			if(tb.cpu.abortRequested())throw new M68kAbortException(tb.cpu.pc);
			try{Platform.get().sleep(8);}catch(InterruptedException e){break;}
		}
		return 0;
	}
	/** No such provider: the configuration is used up as by any open, the error in {@code *err} */
	private int none(int cfig,int errPtr) throws M68kException {
		if(cfig!=0&&cfig!=CONFIG_INVALID)takeConfiguration(cfig);
		if(errPtr!=0)memory.writeLong(errPtr,NO_SUCH_DEVICE);
		return 0;
	}
	@Override void define(){
		super.define();
		for(String what:new String[]{"Endpoint:1","InternetServices:0","Mapper:0"}){
			String name=what.substring(0,what.indexOf(':'));boolean info=what.endsWith("1"); // (OTOpenEndpoint has a TEndpointInfo before the error)
			String args=info?"4444":"444";final int err=info?3:2;
			for(String form:new String[]{"","Priv","InContext"}){
				String extra=form.isEmpty()?"":"4"; // (the client context)
				def("OTOpen"+name+form,"4:"+args+extra,a->none(a[0],a[err]));
				def("OTAsyncOpen"+name+form,"4:4"+args+extra,a->{none(a[0],0);return NO_SUCH_DEVICE;});
			}
		}
		// what a program may ask of a provider it does not have
		for(String n:new String[]{"OTCloseProviderPriv:4:44","OTCloseProvider:4:4","OTSetSynchronous:4:4","OTSetAsynchronous:4:4","OTSetBlocking:4:4","OTSetNonBlocking:4:4","OTAckSends:4:4","OTDontAckSends:4:4",
				"OTInstallNotifier:4:444","OTUseSyncIdleEvents:4:41","OTCancelSynchronousCalls:4:44","OTIoctl:4:444","OTGetEndpointInfo:4:44","OTGetEndpointState:4:4","OTLook:4:4","OTSync:4:4","OTCountDataBytes:4:44",
				"OTGetProtAddress:4:444","OTResolveAddress:4:4444","OTOptionManagement:4:444","OTBind:4:444","OTUnbind:4:4","OTConnect:4:444","OTRcvConnect:4:44","OTListen:4:44","OTAccept:4:444","OTSndDisconnect:4:44",
				"OTSndOrderlyDisconnect:4:4","OTRcvDisconnect:4:44","OTRcvOrderlyDisconnect:4:4","OTRcv:4:4444","OTSnd:4:4444","OTSndUData:4:44","OTRcvUData:4:444","OTRcvUDErr:4:44","OTRegisterName:4:444","OTDeleteName:4:44",
				"OTDeleteNameByID:4:44","OTLookupName:4:444","OTInetStringToAddress:4:444","OTInetAddressToName:4:444","OTInetSysInfo:4:444","OTInetMailExchange:4:4444"}){
			String[] s=n.split(":",2);def(s[0],s[1],a->BAD_REFERENCE);}
		def("OTTransferOwnershipPriv","4:4444",a->{if(a[2]!=0)memory.writeLong(a[2],BAD_REFERENCE);return 0;});
		def("OTTransferProviderOwnership","4:444",a->{if(a[2]!=0)memory.writeLong(a[2],BAD_REFERENCE);return 0;});
		def("OTGetProviderPortRef","4:4",a->0);
		for(String n:new String[]{"OTIsSynchronous","OTIsBlocking","OTIsAckingSends","OTEnterNotifier"})def(n,"B:4",a->0);
		for(String n:new String[]{"OTRemoveNotifier","OTLeaveNotifier"})def(n,"v:4",a->0);
		def("OTInetGetInterfaceInfo","4:44",a->NOT_FOUND);
		for(String n:new String[]{"OTAllocPriv:4:44444","OTAllocInContext:4:44444","OTAlloc:4:4444"}){String[] s=n.split(":",2);def(s[0],s[1],a->{if(a[3]!=0)memory.writeLong(a[3],BAD_REFERENCE);return 0;});}
		def("OTFree","4:44",a->{free(a[0]);return NO_ERR;});
		// no port, and none by a name or a reference
		for(String n:new String[]{"OTGetIndexedPort","OTFindPort","OTFindPortByRef"})def(n,"B:44",a->0);
	}
}
