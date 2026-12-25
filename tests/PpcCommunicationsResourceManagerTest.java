/**
 * The Communications Resource Manager as PowerPC code calls it through InterfaceLib (Newton Toolkit 1.6.4, Oct 28 2026):
 * CRMSearch walks the serial ports CommToolbox68k registers (Modem Port, Printer Port). A stub that always answered
 * "none" made NTK stop at start-up with "Could not start the application because of some unknown error" - it looks for a
 * serial port for its Newton connection before it opens its first window.
 */
public final class PpcCommunicationsResourceManagerTest {
	private PpcCommunicationsResourceManagerTest(){}

	static int lib(PpcCarbonHarness h,String name,int... args) throws Exception {
		int tvector=h.rt.nativeSymbol("InterfaceLib",name,Pef.CLASS_TVECTOR,false);
		h.check(name+" is exported",tvector!=0);
		return h.rt.cpu.call(tvector,args,null);
	}
	/** The name of the serial port a CRMRec describes (crmSerialDevice: the CRMSerialRecord's name handle at +10 of the record at +22). */
	static String portName(PpcCarbonHarness h,int rec) throws Exception {
		int serial=h.memory.readLong(rec+22),p=h.memory.readLong(h.memory.readLong(serial+10)),length=h.memory.readByte(p)&0xff;
		StringBuilder s=new StringBuilder();
		for(int i=0;i<length;i++)s.append((char)(h.memory.readByte(p+1+i)&0xff));
		return s.toString();
	}

	static void serialPorts(PpcCarbonHarness h) throws Exception {
		int search=h.alloc(34);
		h.memory.writeLong(search+14,1); // crmDeviceType: crmSerialDevice
		h.memory.writeLong(search+18,0); // crmDeviceID: start from the beginning
		int first=lib(h,"CRMSearch",search);
		h.check("CRMSearch finds a first serial port",first!=0);
		h.eq("its name","Modem Port",portName(h,first));
		h.memory.writeLong(search+18,h.memory.readLong(first+18));
		int second=lib(h,"CRMSearch",search);
		h.check("then a second one",second!=0&&second!=first);
		h.eq("its name","Printer Port",portName(h,second));
		h.memory.writeLong(search+18,h.memory.readLong(second+18));
		h.eq("and no third",0,lib(h,"CRMSearch",search));
		h.memory.writeLong(search+14,0x12345678); // a device type nothing registered
		h.memory.writeLong(search+18,0);
		h.eq("a device type nobody registered",0,lib(h,"CRMSearch",search));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("CrmSearchSerialPorts",PpcCommunicationsResourceManagerTest::serialPorts);
		System.out.println("PpcCommunicationsResourceManagerTest passed");
		System.exit(0);
	}
}
