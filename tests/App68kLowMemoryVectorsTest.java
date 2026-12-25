import java.io.File;

/**
 * Low memory 6-$17 at launch: the bus error, address error, illegal instruction and zero divide vectors point into the ROM
 * as on a Mac - Aldus Installer 3.1's cursor spinner, called with no spinner, reads a NIL object's fields there and took the
 * black-and-white ColorTable body once seeded there for every program as an active spinner with an acur Handle of -1. A
 * program carrying ResEdit's bit editor ('PACK' 1, BitEdit) still gets that table: its ICON editor reads one through a NIL
 * Handle. Run with a display.
 */
public class App68kLowMemoryVectorsTest {
	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-lowmem-vectors-test");dir.mkdirs();
		M68kMemory plain=launched(App68kSmokeTest.buildApplication(new File(dir,"PlainApp")));
		int entry=plain.readLong(0x18);
		for(int v=2;v<6;v++)if(plain.readLong(v*4)!=entry)throw new AssertionError("vector "+v+" points at the ROM's entry like vectors 6-63: $"+Integer.toHexString(plain.readLong(v*4)));
		if(plain.readWord(0x10)==1)throw new AssertionError("the word at $10 is a ROM address's high word, not 1");
		if(plain.readByte(0x290)!=0x80)throw new AssertionError("PortAUse: the modem port is free (Master Tracks Pro 6), was $"+Integer.toHexString(plain.readByte(0x290)));
		int fcbs=plain.readLong(0x34e),sysMap=plain.readWord(0xa58);
		if(plain.readLong(fcbs+sysMap+58)==2)throw new AssertionError("the System file's FCB names the System Folder as its parent, not the volume's root (List Open Files)");
		File bitEdit=App68kSmokeTest.buildApplication(new File(dir,"BitEditApp"));
		ResourceFile68k rf=ResourceFile68k.open(bitEdit);rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PACK"),1,"BitEdit",0,new byte[]{0x4e,0x75}));rf.write();
		M68kMemory seeded=launched(bitEdit);
		if(seeded.readLong(0)!=0||seeded.readWord(6)!=1||seeded.readWord(8)!=0||seeded.readWord(0xa)!=0xffff||seeded.readWord(0x10)!=1||seeded.readWord(0x12)!=0)
			throw new AssertionError("a program with BitEdit reads the black-and-white table through a NIL Handle");
		System.out.println("68K low memory vectors test passed");
		System.exit(0);
	}
	static M68kMemory launched(File app) throws Exception {
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+p.exitMessage);
		return p.memory;
	}
}
