import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Files only their host permissions keep read-only (UltraHyperDisc's games, Nov 4 2026: the folder copied from the CD kept
 * r--r--r--) are no locked files on macOS: GetFileInfo shows no lock, opening them for writing works, and the first write makes
 * the file writable for its owner (Space Joust and Killer Box Virus stopped with "-45", StarGates with "Please run this program
 * from a Hard-disk." after its fsCurPerm open of its own data fork answered wrPermErr to a write). A file the program only reads
 * keeps its permissions, and the Finder's Locked (uchg) is still a locked file. Headless; the files are made in a temporary folder.
 */
public class App68kReadOnlyCopyTest {
	public static void main(String[] args) throws Exception {
		if(!GMenu.isMacOSX()){TestSkip.whole("macOS only");System.exit(0);}
		File dir=Files.createTempDirectory("hz-readonly-copy").toFile().getCanonicalFile();
		try{
			File game=new File(dir,"game.dat"),scores=new File(dir,"scores.dat"),read=new File(dir,"read.dat"),locked=new File(dir,"locked.dat");
			for(File f:new File[]{game,scores,read,locked}){Files.write(f.toPath(),"Hello".getBytes(StandardCharsets.US_ASCII));check(f.setWritable(false,false),"made read-only: "+f.getName());}
			check(locked.setWritable(true),"locked.dat writable again");check(HostFileAttributes68k.setLocked(locked,true),"locked.dat Locked (uchg)");
			M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
			FileManager68k fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(dir)),new ArrayList<String>(Arrays.asList("Vol")));
			fm.setRequester("ReadOnlyCopy");fm.setDefaultDirectory(dir);

			int pb=block(memory,"Vol:game.dat");cpu.a[0]=pb;fm.handle(cpu,0xa00c); // GetFileInfo
			check((short)memory.readWord(pb+16)==0&&(memory.readByte(pb+30)&1)==0,"a read-only copy shows no lock (ioFlAttrib bit 0)");
			pb=block(memory,"Vol:locked.dat");cpu.a[0]=pb;fm.handle(cpu,0xa00c);
			check((memory.readByte(pb+30)&1)!=0,"the Finder's Locked does");

			int ref=open(memory,cpu,fm,"Vol:game.dat",3); // fsRdWrPerm
			check(ref>0,"fsRdWrPerm open of a read-only copy: "+ref);
			check(io(memory,cpu,fm,0xa002,ref,5)==0&&!game.canWrite(),"reading leaves its permissions alone");
			check(io(memory,cpu,fm,0xa003,ref,3)==0&&game.canWrite(),"the first write makes it writable");
			close(memory,cpu,fm,ref);
			check(new String(Files.readAllBytes(game.toPath()),StandardCharsets.US_ASCII).equals("HelloXYZ"),"the write reached the file");

			ref=open(memory,cpu,fm,"Vol:scores.dat",0); // fsCurPerm (StarGates, its own data fork)
			check(ref>0&&io(memory,cpu,fm,0xa003,ref,3)==0,"fsCurPerm open of a read-only copy is writable");close(memory,cpu,fm,ref);
			ref=open(memory,cpu,fm,"Vol:read.dat",3);check(ref>0,"open read.dat");close(memory,cpu,fm,ref);
			check(!read.canWrite(),"a file opened for writing but never written stays read-only");

			check(open(memory,cpu,fm,"Vol:locked.dat",3)==-54,"fsRdWrPerm open of a Locked file: permErr (measured on System 7.5.3 and Mac OS 9)");
		}finally{for(File f:dir.listFiles()){HostFileAttributes68k.setLocked(f,false);f.setWritable(true);f.delete();}dir.delete();}
		System.out.println("App68kReadOnlyCopyTest passed");
		System.exit(0);
	}

	private static int block(M68kMemory memory,String name) throws Exception {
		int pb=memory.allocate(128,2),n=memory.allocate(256,2);memory.fill(pb,128,0);
		byte[] b=name.getBytes(StandardCharsets.ISO_8859_1);memory.writeByte(n,b.length);memory.load(n+1,b);memory.writeLong(pb+18,n);
		return pb;
	}
	/** PBOpen with ioPermssn {@code permission}: the refNum, or the (negative) result. */
	private static int open(M68kMemory memory,M68kCpu cpu,FileManager68k fm,String name,int permission) throws Exception {
		int pb=block(memory,name);memory.writeByte(pb+27,permission);cpu.a[0]=pb;fm.handle(cpu,0xa000);
		int result=(short)memory.readWord(pb+16);return result!=0?result:(short)memory.readWord(pb+24);
	}
	/** PBRead/PBWrite of {@code count} bytes at the mark ("XYZ" written); the result. */
	private static int io(M68kMemory memory,M68kCpu cpu,FileManager68k fm,int trap,int ref,int count) throws Exception {
		int pb=block(memory,""),buffer=memory.allocate(16,2);memory.load(buffer,"XYZ".getBytes(StandardCharsets.US_ASCII));
		memory.writeWord(pb+24,ref);memory.writeLong(pb+32,buffer);memory.writeLong(pb+36,count);memory.writeWord(pb+44,0);cpu.a[0]=pb;fm.handle(cpu,trap);
		return (short)memory.readWord(pb+16);
	}
	private static void close(M68kMemory memory,M68kCpu cpu,FileManager68k fm,int ref) throws Exception {int pb=block(memory,"");memory.writeWord(pb+24,ref);cpu.a[0]=pb;fm.handle(cpu,0xa001);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
}
