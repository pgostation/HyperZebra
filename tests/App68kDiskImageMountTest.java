import java.io.File;
import java.nio.file.Files;

/**
 * A disk image mounted for Mac programs ({@link DiskImages}): one mounted before a program starts is among its volumes; one
 * mounted while it runs arrives as a disk-inserted event (the drive number in the message) and a VCB at the end of the queue.
 * The CD's VCB is locked and the raw disk's is writable. Unmounted, extracted files stay while the program runs and go when it quits.
 */
public class App68kDiskImageMountTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x42ad,0xff4c);                   // CLR.L -180(A5)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860,0x4a5f); // WaitNextEvent(everyEvent, -160(A5), 10, nil)
		a.w(0x0c6d,0x0007,0xff60,0x6606);     // CMPI.W #diskEvt,what; BNE.S +6
		a.w(0x2b6d,0xff62,0xff4c);            // MOVE.L message,-180(A5)
		a.branch(0x60,"loop");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz68k-diskimage").toFile();
		File first=new File(dir,"first.toast"),second=new File(dir,"second.dsk");
		byte[] hfs=DiskImageTest.hfsVolume();
		Files.write(first.toPath(),hfs);Files.write(second.toPath(),hfs);
		DiskImages.Mounted before=DiskImages.mount(first,null);
		File file=new File(dir,"DiskImageApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);
		App68kSmokeTest.waitForProgramCode(p,20000); // past the extensions' INITs
		Thread.sleep(1000);                          // into its event loop
		long deadline;
		if(p.finished)throw new AssertionError("the application stopped: "+p.exitMessage);
		M68kMemory m=p.memory;
		int[] vcb=find(p,before.name);
		if(vcb==null)throw new AssertionError("the disk mounted before launch is a volume: "+before.name);
		if(vcb[1]!=0x0080)throw new AssertionError("vcbAtrb of a disk image: locked by hardware, was $"+Integer.toHexString(vcb[1]));
		FileManager68k fm=p.toolbox.files.fileManager;
		int cdIndex=fm.volumeNames.indexOf(before.name);
		if(!before.optical||fm.driverRefOf(cdIndex)!=FileManager68k.CD_DRIVER_REF)throw new AssertionError("Toast image must use the CD driver");
		checkVolumeDriver(p,before.name,FileManager68k.CD_DRIVER_REF,2);
		checkDriver(p,FileManager68k.CD_DRIVER_REF,0xb01,0x6364726d);
		checkCdAudio(p);

		DiskImages.Mounted during=DiskImages.mount(second,null);
		if(during.name.equals(before.name))throw new AssertionError("a second disk with the same name gets its own name");
		deadline=System.currentTimeMillis()+10000;int a5=p.a5,message=0;
		while(System.currentTimeMillis()<deadline&&(message=m.readLong(a5-180))==0)Thread.sleep(50);
		vcb=find(p,during.name);
		if(vcb==null)throw new AssertionError("the disk mounted while running joins the VCB queue: "+during.name);
		if(message!=vcb[0])throw new AssertionError("diskEvt message is the new drive ("+vcb[0]+"), was $"+Integer.toHexString(message));
		// drives 1-4 are the floppy and HD20 drives: Apple Installer 3.4 takes the inserted drive number for its dialog's item, 4 = Stop
		if(message<5)throw new AssertionError("a disk image mounted while running gets a drive number from 5 up, was "+message);
		if(!p.toolbox.files.fileManager.namedVolume(message).equals(during.folder.getCanonicalFile()))throw new AssertionError("GetVolInfo by the new drive number names the new disk");
		if((vcb[1]&0x0080)!=0)throw new AssertionError("the new VCB is writable");
		int index=p.toolbox.files.fileManager.volumeNames.indexOf(during.name);
		if(index<0||fm.volumeLocked(index))throw new AssertionError("the File Manager has the new volume, writable");
		if(during.optical||fm.driverRefOf(index)!=FileManager68k.DISK_DRIVER_REF)throw new AssertionError("a raw image must use the disk driver");
		File newFile=new File(during.folder,"New Data");
		if(fm.createFile(newFile)!=0||!newFile.isFile())throw new AssertionError("the File Manager can create a file in the working copy");
		if(!java.util.Arrays.equals(hfs,Files.readAllBytes(second.toPath())))throw new AssertionError("the source image retained its bytes");
		checkVolumeDriver(p,during.name,FileManager68k.DISK_DRIVER_REF,8);
		checkDriver(p,FileManager68k.DISK_DRIVER_REF,0x601,0x6469736b);
		System.out.println("disk images: \""+before.name+"\" at launch, \""+during.name+"\" as drive "+message+" while running");
		// unmounting a disk the program still has keeps its files until the program quits
		File slot=during.folder.getParentFile();
		DiskImages.unmount(during);
		if(!slot.isDirectory())throw new AssertionError("a disk a running program uses is not deleted at once");
		DiskImages.unmount(before);
		if(fm.driverRefOf(cdIndex)!=FileManager68k.CD_DRIVER_REF)throw new AssertionError("retained CD volume must retain its driver");
		p.forceQuit();
		deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(slot.exists()||before.folder.exists()))Thread.sleep(100);
		if(slot.exists()||before.folder.exists())throw new AssertionError("the extracted files go when the program quits");
		System.out.println("68K disk image mount test passed.");
		DiskImages.deleteTree(dir);
		System.exit(0);
	}
	static void checkDriver(MacApp68k p,int ref,int driveInfo,int deviceType) throws Exception {
		M68kMemory m=p.memory;int pb=m.allocate(64,2);
		M68kCpu cpu=new M68kCpu(m,0,p.toolbox.api);cpu.a[7]=m.allocate(256,2)+256;cpu.a[0]=pb;
		m.writeWord(pb+24,ref);m.writeWord(pb+26,23);
		p.toolbox.files.handle(cpu,0xa004);
		if(cpu.d[0]!=0||m.readLong(pb+28)!=driveInfo)throw new AssertionError("incorrect drive type for "+ref);
		m.writeWord(pb+26,43);m.writeLong(pb+28,0x64657674);
		p.toolbox.files.handle(cpu,0xa005);
		if(cpu.d[0]!=0||m.readLong(pb+32)!=deviceType)throw new AssertionError("incorrect DriverGestalt device type for "+ref);
		m.writeWord(pb+26,8);p.toolbox.files.handle(cpu,0xa005);
		boolean cd=ref==FileManager68k.CD_DRIVER_REF;
		if(cpu.d[0]!=0||m.readByte(pb+31)!=(cd?2:8)||(short)m.readWord(pb+42)!=ref||(m.readByte(pb+30)&0xff)!=(cd?0x80:0))throw new AssertionError("incorrect drive status for "+ref);
	}
	/** The Apple CD-ROM driver's audio calls: a mounted image is a data disc of one track; a drive with no disc answers offLinErr
	 *  (Audion took noErr with csParam untouched for an audio CD with tracks). */
	static void checkCdAudio(MacApp68k p) throws Exception {
		M68kMemory m=p.memory;int pb=m.allocate(64,2);
		M68kCpu cpu=new M68kCpu(m,0,p.toolbox.api);cpu.a[7]=m.allocate(256,2)+256;cpu.a[0]=pb;
		m.writeWord(pb+22,0);m.writeWord(pb+24,FileManager68k.CD_DRIVER_REF);m.writeWord(pb+26,100);m.writeWord(pb+28,1);
		p.toolbox.files.handle(cpu,0xa004);
		if((short)cpu.d[0]!=0||m.readByte(pb+28)!=1||m.readByte(pb+29)!=1)throw new AssertionError("ReadTOC of a CD image: tracks 1..1");
		m.writeWord(pb+26,107);p.toolbox.files.handle(cpu,0xa004);
		if((short)cpu.d[0]!=0||m.readByte(pb+28)!=5||m.readByte(pb+30)!=4)throw new AssertionError("AudioStatus of a data disc: no audio play, data track");
		m.writeWord(pb+22,99);m.writeWord(pb+26,100);m.writeWord(pb+28,1);p.toolbox.files.handle(cpu,0xa004);
		if((short)cpu.d[0]!=-65)throw new AssertionError("ReadTOC with no disc in the drive: offLinErr, was "+(short)cpu.d[0]);
	}
	static void checkVolumeDriver(MacApp68k p,String name,int ref,int diskInPlace) throws Exception {
		M68kMemory m=p.memory;int drive=0;
		for(int vcb=m.readLong(0x358),guard=0;vcb!=0&&guard<64;vcb=m.readLong(vcb),guard++){
			String n=p.toolbox.encoding.decode(m.readBytes(vcb+45,m.readByte(vcb+44)&0xff));
			if(n.equals(name)){if((short)m.readWord(vcb+74)!=ref)throw new AssertionError("VCB driver for "+name);drive=m.readWord(vcb+72);break;}
		}
		for(int q=m.readLong(0x30a),guard=0;q!=0&&guard<64;q=m.readLong(q),guard++)if(m.readWord(q+6)==drive){
			if((short)m.readWord(q+8)!=ref||m.readByte(q-3)!=diskInPlace)throw new AssertionError("drive queue identity for "+name);
			return;
		}
		throw new AssertionError("missing drive queue entry for "+name);
	}
	/** {vcbDrvNum, vcbAtrb} of the VCB named {@code name}, walking VCBQHdr, or null. */
	static int[] find(MacApp68k p,String name) throws Exception {
		M68kMemory m=p.memory;
		for(int vcb=m.readLong(0x358),guard=0;vcb!=0&&guard<64;vcb=m.readLong(vcb),guard++){
			String n=p.toolbox.encoding.decode(m.readBytes(vcb+45,m.readByte(vcb+44)&0xff));
			if(n.equals(name))return new int[]{m.readWord(vcb+72),m.readWord(vcb+18)};
		}
		return null;
	}
}
