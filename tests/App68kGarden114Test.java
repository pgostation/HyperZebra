import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden114-121 sweep (Nov 6 2026):
 * <ul>
 * <li>A BlockMove of a negative count costs nothing: Bartender's Friend's installer LDEF passes -1, and the charge for 2 GB put
 * the program to sleep in the throttle for 70 s, its dialog not on the screen yet.</li>
 * <li>The byte before a new Ptr is not 0, as in a real block header: Before I Go - Final Wishes reads a Ptr as a Pascal string from
 * one byte before it and said "Not enough memory available" when that string came out empty.</li>
 * <li>A resource fork is written without padding, as the Resource Manager does: Black &amp; Bleu checks the fork size of its key file
 * to the byte and renamed the file away, then stopped with "a problem accessing the license key".</li>
 * <li>An Apple II disk is named as one: the Beagle Bros disks were called Disk Copy 6 images HyperZebra could not read yet.</li>
 * </ul>
 * Toolbox68k.throttle leaves MenuManager68k's offscreen MDEF calls unpaced (BBEdit 3.5 started in 6 s instead of over a minute):
 * that needs a hosted program, checked by hand.
 */
public class App68kGarden114Test {
	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hyperzebra-garden114-test").toFile();
		System.setProperty("user.home",root.getPath());System.setProperty("hz.state.dir",new File(root,"state").getPath());
		String only=args.length>0?args[0]:"";
		try{
			if(only.isEmpty()||only.equals("blockmove"))negativeBlockMove();
			if(only.isEmpty()||only.equals("ptrbyte"))byteBeforeAPointer(root);
			if(only.isEmpty()||only.equals("fork"))forkWithoutPadding(root);
			if(only.isEmpty()||only.equals("prodos"))appleTwoDisk(root);
		}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.out.println("App68kGarden114Test passed");
		System.exit(0);
	}

	static void negativeBlockMove() throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.d[0]=-1;
		check(Toolbox68k.trapCost(cpu,0xa02e)<100,"a negative BlockMove is charged for nothing: "+Toolbox68k.trapCost(cpu,0xa02e));
		cpu.d[0]=4000;
		check(Toolbox68k.trapCost(cpu,0xa02e)==1030,"a real one for its long words: "+Toolbox68k.trapCost(cpu,0xa02e));
	}

	static void byteBeforeAPointer(File root) throws Exception {
		OStack stack=new OStack(null);stack.file=new File(root,"_stack.xml");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=0x00fff000;
		cpu.d[0]=64;check(api.handle(cpu,0xa11e,0x4600),"NewPtr is answered");
		int first=cpu.a[0];
		check(memory.readByte(first-1)!=0,"the byte before a Ptr is not 0");
		// a block grown to its full length by reallocate has no spare bytes: the next block's mark must not land on its data
		int full=memory.allocate(8,2),after=memory.allocate(8,2);
		memory.free(after);
		check(memory.reallocate(full,16,false)==full,"the block fills its length");
		memory.writeByte(full+15,0x55);
		int next=memory.allocate(8,2);memory.notePointerBlock(next);
		check(next==full+16,"the next block follows it: $"+Integer.toHexString(next));
		check(memory.readByte(full+15)==0x55,"its last byte stays");
	}

	static void forkWithoutPadding(File root) throws Exception {
		File file=new File(root,"odd sizes");Files.write(file.toPath(),new byte[0]);
		int type=ResourceFile68k.fourcc("TEST");
		ResourceFile68k fork=new ResourceFile68k(file);
		fork.add(new ResourceFile68k.Resource(type,1,null,0,new byte[19]));
		fork.add(new ResourceFile68k.Resource(type,2,null,0,new byte[]{1,2,3}));
		byte[] b=fork.serialize();
		int mapOffset=(b[4]&0xff)<<24|(b[5]&0xff)<<16|(b[6]&0xff)<<8|(b[7]&0xff),dataLength=(b[8]&0xff)<<24|(b[9]&0xff)<<16|(b[10]&0xff)<<8|(b[11]&0xff);
		check(dataLength==(4+19)+(4+3),"the data area has no padding: "+dataLength);
		check(mapOffset==256+dataLength,"the map follows it");
		check(b[256+23+3]==3,"the second resource starts right after the first, at an odd offset");
		fork.write();
		ResourceFile68k back=ResourceFile68k.open(file);
		check(back.get(type,1).data().length==19&&java.util.Arrays.equals(back.get(type,2).data(),new byte[]{1,2,3}),"and reads back");
	}

	static void appleTwoDisk(File root) throws Exception {
		byte[] disk=new byte[800*1024];
		disk[0x402]=3;disk[0x404]=(byte)0xF5;disk[0x405]='T';disk[0x406]='E';disk[0x407]='S';disk[0x408]='T';disk[0x409]='1';disk[0x423]=0x27;disk[0x424]=0x0d;
		File image=new File(root,"apple2.image");Files.write(image.toPath(),disk);
		check("Apple II (ProDOS) disk".equals(DiskImage.unsupportedKind(image)),"a ProDOS volume is named: "+DiskImage.unsupportedKind(image));
		disk[0x423]=0;Files.write(image.toPath(),disk);
		check(!"Apple II (ProDOS) disk".equals(DiskImage.unsupportedKind(image)),"other data is not");
	}

	static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);System.out.println("ok: "+what);}
}
